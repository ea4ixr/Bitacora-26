package tiempo;

import java.util.Arrays;

/**
 * 2.69: de la señal de radio de los METEOR (LRPT, OQPSK a 72.000 u 80.000 símbolos por segundo) a sus bits, cada uno con lo seguro que es.
 * Primero busca: al cuadrado, esta señal deja dos rayas en el espectro, y su sitio dice en qué frecuencia está y a qué velocidad va. Luego la sigue con dos lazos,
 * uno para la fase y otro para el reloj. Si la pierde (el satélite gira, o pasa algo por delante), vuelve a buscar.
 */
final class Demodulador {
    interface Salida { void bits(byte[] blandos, int n); }
    static final int FS = 288_000;
    private static final int N = 8192, VECES = 10, FASES = 32, LADO = 6;
    private static final double ALFA = 0.6;

    private final Salida salida;
    // buscar
    private final double[] re = new double[N], im = new double[N], suma = new double[N];
    private int van = 0, sumadas = 0;
    private boolean siguiendo = false;
    private volatile double hz = 0, senal = 0;
    private volatile int velocidad = 0;
    // seguir
    private float[][] filtro;
    private int taps;
    private float[] xi = new float[1 << 15], xq = new float[1 << 15];
    private int hay;
    private double p, medio, fase, giro, adelanto, amplitud, enganche, varianza;
    private boolean par;
    private double iAntes, qAntes, midI, midQ;
    private long simbolos, perdidos;
    private final byte[] sal = new byte[4096];
    private int ns = 0;

    Demodulador(Salida s) { salida = s; }

    boolean siguiendo() { return siguiendo; }
    /** Lo que está corrida la señal respecto al centro, en hercios. */
    double corrida() { return hz; }
    /** Señal/ruido (Es/N0), en dB. */
    double senal() { return siguiendo ? senal : 0; }
    int velocidad() { return velocidad; }

    void muestras(float[] iq, int n) {
        int i = 0;
        if (!siguiendo) {
            for (; i < n && !siguiendo; i++) {
                double a = iq[2 * i], b = iq[2 * i + 1];
                re[van] = a * a - b * b;
                im[van] = 2 * a * b;
                if (++van == N) { van = 0; buscar(); }
            }
            if (!siguiendo) return;
        }
        seguir(iq, i, n);
    }

    // ------------------------------------------------------------------ buscar
    private void buscar() {
        for (int k = 0; k < N; k++) { double v = 0.5 - 0.5 * Math.cos(2 * Math.PI * k / (N - 1)); re[k] *= v; im[k] *= v; }
        fft(re, im);
        for (int k = 0; k < N; k++) suma[k] += re[k] * re[k] + im[k] * im[k];
        if (++sumadas < VECES) return;
        sumadas = 0;
        double[] o = suma.clone();
        Arrays.sort(o);
        double fondo = o[N / 2] + 1e-300, bin = (double) FS / N, mejor = 0, donde = 0;
        int cual = 0;
        for (int rs : new int[]{72_000, 80_000}) for (int d = (int) (-30_000 / bin); d <= 30_000 / bin; d++) {      // hasta 15 kHz a cada lado
            int a = (int) Math.round(rs / bin);
            double x = Math.min(pico(d + a), pico(d - a)) / fondo;
            if (x > mejor) { mejor = x; cual = rs; donde = (centro(d + a) + centro(d - a)) / 2 * bin / 2; }
        }
        Arrays.fill(suma, 0);
        if (mejor < 9) { velocidad = 0; return; }
        velocidad = cual;
        empezar(donde);
    }
    private double pico(int k) { return suma[k & N - 1]; }
    /** El sitio justo de una raya, entre las casillas de al lado. */
    private double centro(int k) {
        int c = k;
        for (int j = k - 1; j <= k + 1; j++) if (pico(j) > pico(c)) c = j;
        double a = pico(c - 1), b = pico(c), d = pico(c + 1);
        return (a * (c - 1) + b * c + d * (c + 1)) / (a + b + d);
    }

    // ------------------------------------------------------------------ seguir
    private void empezar(double f) {
        siguiendo = true;
        hz = f;
        medio = FS / (double) velocidad / 2;
        taps = 2 * (int) Math.ceil(LADO * 2 * medio) + 1;
        filtro = new float[FASES + 1][taps];
        for (int j = 0; j <= FASES; j++) {
            double s = 0;
            for (int k = 0; k < taps; k++) { double v = raiz((k - taps / 2 - j / (double) FASES) / (2 * medio)); filtro[j][k] = (float) v; s += v * v; }
            for (int k = 0; k < taps; k++) filtro[j][k] /= (float) Math.sqrt(s);
        }
        hay = 0;
        p = taps;
        fase = 0;
        giro = 2 * Math.PI * f / FS;
        adelanto = 0;
        amplitud = 0;
        enganche = 0;
        varianza = 1;
        par = true;
        iAntes = qAntes = midI = midQ = 0;
        simbolos = perdidos = 0;
    }
    /** El filtro de los símbolos: raíz de coseno alzado, 0,6. */
    private static double raiz(double t) {
        double a = ALFA, x = 4 * a * t;
        if (Math.abs(t) < 1e-9) return 1 - a + 4 * a / Math.PI;
        if (Math.abs(Math.abs(x) - 1) < 1e-6) return a / Math.sqrt(2) * ((1 + 2 / Math.PI) * Math.sin(Math.PI / 4 / a) + (1 - 2 / Math.PI) * Math.cos(Math.PI / 4 / a));
        return (Math.sin(Math.PI * t * (1 - a)) + x * Math.cos(Math.PI * t * (1 + a))) / (Math.PI * t * (1 - x * x));
    }

    private void seguir(float[] iq, int de, int n) {
        while (de < n && siguiendo) {
            int m = Math.min(n - de, Math.min(512, xi.length - hay));      // a trozos: la fase se corrige con lo que se va viendo
            double c = Math.cos(fase), s = Math.sin(fase), cr = Math.cos(giro), ci = Math.sin(giro);
            for (int k = 0; k < m; k++) {
                float a = iq[2 * (de + k)], b = iq[2 * (de + k) + 1];
                xi[hay + k] = (float) (a * c + b * s);
                xq[hay + k] = (float) (b * c - a * s);
                double t = c * cr - s * ci;
                s = c * ci + s * cr;
                c = t;
            }
            fase = Math.IEEEremainder(fase + giro * m, 2 * Math.PI);
            de += m;
            hay += m;
            simbolosDe();
        }
    }

    // los lazos: la fase, unos 150 Hz; el reloj, unos 30 Hz
    private double desfase = 0;
    private void simbolosDe() {
        while (p + taps / 2 + 2 < hay) {
            int e = (int) Math.floor(p), f = (int) Math.round((p - e) * FASES), o = e - taps / 2;
            float[] h = filtro[f];
            float a = 0, b = 0;
            for (int k = 0; k < taps; k++) { a += h[k] * xi[o + k]; b += h[k] * xq[o + k]; }
            // lo que se ha corregido la fase desde que se giró este trozo
            double cd = Math.cos(desfase), sd = Math.sin(desfase), i = a * cd + b * sd, q = b * cd - a * sd;
            if (amplitud == 0) amplitud = Math.hypot(i, q) * 0.8 + 1e-9;
            double error;
            if (par) {
                error = Math.tanh(i / amplitud * 1.5) * q;
                double t = (Math.signum(i) - Math.signum(iAntes)) * midI;
                reloj(t);
                iAntes = i;
                midQ = q;
                blando(i);
                enganche += (Math.abs(i) - Math.abs(q) - enganche) * 0.0005;
            } else {
                error = -Math.tanh(q / amplitud * 1.5) * i;
                double t = (Math.signum(q) - Math.signum(qAntes)) * midQ;
                reloj(t);
                qAntes = q;
                midI = i;
                blando(q);
                enganche += (Math.abs(q) - Math.abs(i) - enganche) * 0.0005;
                simbolos++;
            }
            double v = Math.abs(par ? i : q), rapido = simbolos < 3000 ? 3 : 1;
            amplitud += (v - amplitud) * 0.001 * rapido;
            varianza += ((v - amplitud) * (v - amplitud) - varianza) * 0.0005;
            error /= amplitud;
            desfase += 0.006 * rapido * error;
            giro += 0.000009 * rapido * rapido * error / medio;
            par = !par;
            p += medio + adelanto;
            if ((simbolos & 1023) == 0 && !par) mirar();
        }
        // el trozo que viene ya se gira con todo lo corregido
        fase = Math.IEEEremainder(fase + desfase, 2 * Math.PI);
        double cd = Math.cos(desfase), sd = Math.sin(desfase);
        int tirar = Math.max(0, Math.min(hay, (int) Math.floor(p) - taps));
        for (int k = tirar; k < hay; k++) { float a = xi[k], b = xq[k]; xi[k - tirar] = (float) (a * cd + b * sd); xq[k - tirar] = (float) (b * cd - a * sd); }
        desfase = 0;
        hay -= tirar;
        p -= tirar;
    }
    private void reloj(double t) {
        t = Math.max(-2, Math.min(2, t / amplitud));
        double rapido = simbolos < 3000 ? 4 : 1;
        p -= 0.004 * rapido * medio * t;
        adelanto -= 0.000004 * rapido * medio * t;
        adelanto = Math.max(-medio * 0.0005, Math.min(medio * 0.0005, adelanto));
    }
    private void blando(double v) {
        sal[ns++] = (byte) Math.max(-127, Math.min(127, Math.round(v / amplitud * 48)));
        if (ns == sal.length) { salida.bits(sal, ns); ns = 0; }
    }
    private void mirar() {
        hz = giro * FS / (2 * Math.PI);
        senal = 10 * Math.log10(Math.max(1e-3, amplitud * amplitud / Math.max(1e-12, 2 * varianza)));
        boolean bien = enganche > 0.12 * amplitud && Math.abs(hz) < 18_000;
        perdidos = bien ? 0 : perdidos + 1;
        if (simbolos > 8000 && perdidos > 20) { siguiendo = false; van = sumadas = 0; Arrays.fill(suma, 0); }
    }

    static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int b = n >> 1;
            for (; (j & b) != 0; b >>= 1) j ^= b;
            j ^= b;
            if (i < j) { double t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; }
        }
        for (int l = 2; l <= n; l <<= 1) {
            double a = -2 * Math.PI / l;
            for (int k = 0; k < l / 2; k++) {
                double wr = Math.cos(a * k), wi = Math.sin(a * k);
                for (int i = k; i < n; i += l) {
                    int j = i + l / 2;
                    double tr = re[j] * wr - im[j] * wi, ti = re[j] * wi + im[j] * wr;
                    re[j] = re[i] - tr; im[j] = im[i] - ti;
                    re[i] += tr; im[i] += ti;
                }
            }
        }
    }
}
