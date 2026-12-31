import java.util.Arrays;

/**
 * 2.75: el nombre y el texto que mandan las emisoras de radio de FM (RDS), sacados de la señal que recibe el RTL-SDR.
 * Van en una portadora de 57 kHz que no se oye, a 1187,5 bits por segundo, en grupos de cuatro bloques de 26 bits (16 de datos y 10 de comprobación).
 * 2.76: hecho de nuevo, para leerlo con mucha menos señal:
 * - las emisoras mandan un tono de 19 kHz (el «piloto»). La portadora del RDS es justo el triple, y cada bit dura 16 vueltas de ese tono: siguiéndolo
 *   se sabe la fase de todo, aunque el RDS vaya hundido en el ruido;
 * - se guardan los últimos segundos y cada poco se descifran todos juntos: lo que se repite (el número de la emisora, su nombre) se va sumando, y lo
 *   que no llega bien a la primera sale a la cuarta;
 * - de cada bit se sabe lo seguro que es: si un bloque no cuadra, se cambian los más dudosos hasta que cuadra.
 */
final class Rds {
    private static final int FS = ReceptorRtl.FS, D = 24, T = 480, DP = 240, VUELTA = 288, SEGUNDOS = 24, NP = SEGUNDOS * FS / DP, NY = NP * 10;
    private static final double PASO = D * 19_000.0 / FS / 16;      // lo que avanza cada muestra de 12 kHz, en bits
    private static final int A = 0x0FC, B = 0x198, C = 0x168, DD = 0x1B4, ACUM_B = acumulado(B);
    private static final float[] H = ReceptorRtl.pasoBajo(T, 3_200.0 / FS), HP = new float[T], C57 = new float[VUELTA], S57 = new float[VUELTA], C19 = new float[VUELTA], S19 = new float[VUELTA], PULSO = pulso();
    private static final int[] SY = new int[26], UNO = new int[1024], CAMBIA = new int[16], DE_QUIEN = new int[26];
    static {
        for (int k = 0; k < VUELTA; k++) {
            C57[k] = (float) Math.cos(2 * Math.PI * 57 * k / VUELTA);
            S57[k] = (float) -Math.sin(2 * Math.PI * 57 * k / VUELTA);
            C19[k] = (float) Math.cos(2 * Math.PI * 19 * k / VUELTA);
            S19[k] = (float) -Math.sin(2 * Math.PI * 19 * k / VUELTA);
        }
        double s = 0;
        for (int k = 0; k < T; k++) { HP[k] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * (k + 0.5) / T)); s += HP[k]; }
        for (int k = 0; k < T; k++) HP[k] *= 2 / s;      // sale la amplitud del tono
        Arrays.fill(UNO, -1);
        for (int j = 0; j < 26; j++) { SY[j] = sindrome(1 << 25 - j); UNO[SY[j]] = j; }      // «j»: 0 es el primer bit que llega
        for (int k = 0; k < 16; k++) CAMBIA[k] = acumulado(1 << 25 - k | comprobacion(1 << 15 - k));
        for (int j = 0; j < 26; j++) for (int k = 0; k < 10; k++) DE_QUIEN[j] |= (CAMBIA[k < 5 ? k : k + 6] >> 25 - j & 1) << 9 - k;
    }

    /** El pulso con el que se manda cada bit: sube y baja, y es el mismo filtro con el que hay que buscarlo. */
    private static float[] pulso() {
        int m = 13;
        float[] p = new float[2 * m + 1];
        double tb = 1 / 1187.5;
        for (int k = -m; k <= m; k++) {
            double t = k * D / (double) FS;
            p[k + m] = (float) (forma(t + tb / 4) - forma(t - tb / 4));
        }
        double e = 0;
        for (float v : p) e += v * v;
        for (int k = 0; k < p.length; k++) p[k] /= (float) Math.sqrt(e);
        return p;
    }
    private static double forma(double t) {
        double s = 0, tb = 1 / 1187.5, df = 2 / tb / 200;
        for (int k = -200; k <= 200; k++) { double f = k * df; s += Math.cos(Math.PI * f * tb / 4) * Math.cos(2 * Math.PI * f * t) * df; }
        return s;
    }
    /** Los 26 símbolos que salen de esos 26 bits: cada 1 dice que cambia. */
    private static int acumulado(int b26) { int r = 0, a = 0; for (int j = 25; j >= 0; j--) { a ^= b26 >> j & 1; r = r << 1 | a; } return r; }
    /** Los 10 bits de comprobación que tocan a esos 16. */
    static int comprobacion(int datos) {
        int r = datos << 10;
        for (int b = 25; b >= 10; b--) if ((r >> b & 1) != 0) r ^= 0x5B9 << b - 10;
        return r & 0x3FF;
    }
    private static int sindrome(int b26) { return comprobacion(b26 >> 10 & 0xFFFF) ^ b26 & 0x3FF; }

    // ---- lo que va llegando
    private float[] mi = new float[0], mq = mi, ri = mi, rq = mi;      // solo se piden si se oye la radio
    private int fase = 0, hay = 0, pc = 0;
    private final float[] ci = new float[PULSO.length], cq = new float[PULSO.length];
    // ---- los últimos segundos: el RDS a 12.000 muestras por segundo y el piloto a 1.200
    private float[] yi, yq, pi19, pq19;
    private int np = 0, nuevas = 0;
    private double oido = 0;
    // ---- lo que dice
    private volatile int pi = 0, pty = 0;
    private volatile String nombre = "", texto = "";
    private volatile boolean junto = false, quiereOlvidar = false;
    private volatile double piloto = 0, desvio = 0, fuerza = 0, calidad = 0;

    /** Lo que se llama la emisora, como lo manda ella; «» = todavía no se sabe. */
    String nombre() { return nombre; }
    /** Lo que se separa del piloto el RDS de las que lo mandan por su cuenta, en hercios. */
    double suelto() { return corre * 3 * FS / DP / (2 * Math.PI); }
    /** El texto que manda (la canción, el programa…). */
    String texto() { return texto; }
    /** Su número: el mismo en todas las frecuencias por las que emite. */
    int pi() { return pi; }
    int tipo() { return pty; }
    /** Está llegando bien. */
    boolean llega() { return junto; }
    /** De 0 a 1: lo claro que está el tono de 19 kHz que llevan todas las emisoras en estéreo. */
    double piloto() { return piloto; }
    /** Lo que mueve la emisora ese tono, en kHz: suelen ser de 5 a 7,5. */
    double desvio() { return desvio; }
    /** De 0 a 1: si hay RDS, aunque todavía no se lea. */
    double fuerza() { return fuerza; }
    /** Lo limpio que llega cada bit, en dB. */
    double calidad() { return calidad; }
    /** Los segundos que lleva escuchando. */
    double lleva() { return oido; }

    /** Otra emisora: a empezar. */
    void olvidar() { quiereOlvidar = true; pi = pty = 0; nombre = texto = ""; junto = false; }
    private void limpiar() {
        quiereOlvidar = false;
        np = nuevas = hay = pc = fase = 0;
        oido = 0;
        for (float[] x : new float[][]{mi, mq, ri, rq, ci, cq}) Arrays.fill(x, 0);
        pi = pty = 0;
        nombre = texto = "";
        junto = false;
        piloto = desvio = fuerza = calidad = 0;
        tpDeAntes = -1;
        corre = 0;
    }

    /** En el hilo del receptor: la señal ya pasada de FM, a 288.000 muestras por segundo; 1 = 75 kHz. */
    void mpx(float[] x, int desde, int n) {
        if (quiereOlvidar) limpiar();
        if (yi == null) { yi = new float[NY]; yq = new float[NY]; pi19 = new float[NP]; pq19 = new float[NP]; }
        if (T + hay + n > mi.length) { int l = T + hay + n + 4000; mi = Arrays.copyOf(mi, l); mq = Arrays.copyOf(mq, l); ri = Arrays.copyOf(ri, l); rq = Arrays.copyOf(rq, l); }
        for (int k = 0, p = T + hay; k < n; k++, p++) {
            float v = x[desde + k];
            v = v > 1.25f ? 1.25f : v < -1.25f ? -1.25f : v;      // con poca señal hay chasquidos: que hagan el menor daño
            mi[p] = v * C57[fase];
            mq[p] = v * S57[fase];
            ri[p] = v * C19[fase];
            rq[p] = v * S19[fase];
            if (++fase == VUELTA) fase = 0;
        }
        hay += n;
        oido += n / (double) FS;
        int trozos = hay / DP;
        for (int t = 0; t < trozos; t++) {
            if (np >= (calidad > 4 ? NP / 3 : NP)) {      // fuera lo más viejo: si llega bien, con ocho segundos sobra
                int fuera = np - (calidad > 4 ? NP / 4 : NP * 3 / 4);
                System.arraycopy(pi19, fuera, pi19, 0, np - fuera);
                System.arraycopy(pq19, fuera, pq19, 0, np - fuera);
                System.arraycopy(yi, 10 * fuera, yi, 0, 10 * (np - fuera));
                System.arraycopy(yq, 10 * fuera, yq, 0, 10 * (np - fuera));
                np -= fuera;
            }
            float a = 0, b = 0;
            int p = (t + 1) * DP;
            for (int j = 0; j < T; j++) { a += HP[j] * ri[p + j]; b += HP[j] * rq[p + j]; }
            pi19[np] = a;
            pq19[np] = b;
            for (int m = 0; m < 10; m++) {
                p = t * DP + (m + 1) * D;
                a = b = 0;
                for (int j = 0; j < T; j++) { a += H[j] * mi[p + j]; b += H[j] * mq[p + j]; }
                ci[pc] = a;
                cq[pc] = b;
                if (++pc == PULSO.length) pc = 0;
                a = b = 0;
                for (int j = 0, k = pc; j < PULSO.length; j++) { a += PULSO[j] * ci[k]; b += PULSO[j] * cq[k]; if (++k == PULSO.length) k = 0; }
                yi[10 * np + m] = a;
                yq[10 * np + m] = b;
            }
            np++;
            nuevas++;
        }
        int gastadas = trozos * DP, queda = T + hay - gastadas;
        if (gastadas > 0) { System.arraycopy(mi, gastadas, mi, 0, queda); System.arraycopy(mq, gastadas, mq, 0, queda); System.arraycopy(ri, gastadas, ri, 0, queda); System.arraycopy(rq, gastadas, rq, 0, queda); hay -= gastadas; }
        if (nuevas >= (oido < 5 ? 600 : 1200)) repasar();      // cada medio segundo; después, cada segundo
    }
    /** Aquí faltan «n» muestras: se dejan en blanco, para no perder la cuenta de los bits. */
    void hueco(long n) {
        if (yi == null || n <= 0) return;
        if (n > 2L * FS) { quiereOlvidar = true; return; }
        float[] nada = new float[4608];
        for (; n > 0; n -= nada.length) mpx(nada, 0, (int) Math.min(n, nada.length));
    }
    /** Descifra ya lo que haya. */
    void repasar() { nuevas = 0; if (np > 0) descifrar(); }

    // ------------------------------------------------------------------ descifrar todo lo que hay guardado
    /** Lo que hay que girar para quitar lo que corre el reloj del RTL-SDR: la fase del piloto, seguida. */
    private double[] seguirPiloto() {
        int n = np, ancho = 48, bloque = 240;
        double suma = 0, coh = 0;
        int van = 0;
        for (int b = 0; b + bloque <= n; b += bloque) {
            double si = 0, sq = 0, e = 0;
            for (int k = b; k < b + bloque; k++) { si += pi19[k]; sq += pq19[k]; e += pi19[k] * pi19[k] + pq19[k] * pq19[k]; }
            coh += (si * si + sq * sq) / (bloque * e + 1e-20);
            suma += Math.sqrt(si * si + sq * sq) / bloque;
            van++;
        }
        piloto = van == 0 ? 0 : coh / van;
        desvio = van == 0 ? 0 : 75 * suma / van;
        double[] f = new double[n + 1];
        if (piloto < 0.12) return f;      // sin piloto: se confía en el reloj
        double si = 0, sq = 0, antes = 0;
        for (int k = 0; k < Math.min(ancho, n); k++) { si += pi19[k]; sq += pq19[k]; }
        for (int k = 0; k < n; k++) {
            if (k + ancho < n) { si += pi19[k + ancho]; sq += pq19[k + ancho]; }
            if (k - ancho - 1 >= 0) { si -= pi19[k - ancho - 1]; sq -= pq19[k - ancho - 1]; }
            antes += Math.IEEEremainder(Math.atan2(sq, si) - antes, 2 * Math.PI);
            f[k] = antes;
        }
        f[n] = antes;
        return f;
    }

    /** Los símbolos: uno por bit, en su momento justo y sin lo que gira la portadora. «f»: la fase del piloto. */
    private double[] si = new double[0], sq = si;
    private int simbolos(double[] f) {
        int n = 10 * np;
        // en qué momento de cada bit sale con más fuerza
        final int Q = 40;
        double[] e = new double[Q], cu = new double[Q];
        for (int m = 0, k = 0; m < np; m++) {
            double u = k * PASO + f[m] / (32 * Math.PI), du = PASO + (f[m + 1] - f[m]) / (320 * Math.PI);
            for (int j = 0; j < 10; j++, k++, u += du) { int c = (int) ((u - Math.floor(u)) * Q) % Q; e[c] += yi[k] * yi[k] + yq[k] * yq[k]; cu[c]++; }
        }
        for (int k = 0; k < Q; k++) e[k] /= Math.max(1, cu[k]);
        double[] v = new double[Q];
        for (int k = 0; k < Q; k++) for (int d = -2; d <= 2; d++) { int c = (k + d + Q) % Q; v[k] += (3 - Math.abs(d)) * (e[c] + 0.5 * e[(c + Q / 2) % Q] - 0.75 * (e[(c + Q / 4) % Q] + e[(c + 3 * Q / 4) % Q])); }
        int mejor = 0;
        for (int k = 1; k < Q; k++) if (v[k] > v[mejor]) mejor = k;
        double l = v[(mejor + Q - 1) % Q], h = v[(mejor + 1) % Q], den = l - 2 * v[mejor] + h, punto = (mejor + 0.5 + (den < 0 ? Math.max(-0.5, Math.min(0.5, 0.5 * (l - h) / den)) : 0)) / Q;
        int tope = (int) (n * PASO * 1.001) + 4, nb = 0;
        if (si.length < tope) { si = new double[tope]; sq = new double[tope]; }
        double u0 = f[0] / (32 * Math.PI) - punto, t = 0;
        for (double k = Math.ceil(u0 + 2 * PASO); ; k++) {
            t = (k - u0 - (f[Math.min(np, Math.max(0, (int) (t / 10)))] - f[0]) / (32 * Math.PI)) / PASO;
            int m = (int) Math.min(np, Math.max(0, t / 10));
            t = (k + punto - f[m] / (32 * Math.PI)) / PASO;
            int i = (int) Math.floor(t);
            if (i < 1) continue;
            if (i + 2 >= n || nb == tope) break;
            double x = t - i, w0 = -x * (x - 1) * (x - 2) / 6, w1 = (x + 1) * (x - 1) * (x - 2) / 2, w2 = -(x + 1) * x * (x - 2) / 2, w3 = (x + 1) * x * (x - 1) / 6;
            double a = w0 * yi[i - 1] + w1 * yi[i] + w2 * yi[i + 1] + w3 * yi[i + 2], b = w0 * yq[i - 1] + w1 * yq[i] + w2 * yq[i + 1] + w3 * yq[i + 2], g = -3 * f[m], cg = Math.cos(g), sg = Math.sin(g);
            si[nb] = a * cg - b * sg;
            sq[nb++] = a * sg + b * cg;
        }
        return nb;
    }
    /** Hay emisoras (sobre todo pequeñas) con el RDS por su cuenta, sin seguir al piloto: lo que se separa, en hercios. 0 = va con él. */
    private double suelto(int nb) {
        final int M = 4096, J = 16;
        double[] a = new double[M], b = new double[M];
        for (int k = 0; k < nb && k / J < M; k++) { a[k / J] += si[k] * si[k] - sq[k] * sq[k]; b[k / J] += 2 * si[k] * sq[k]; }
        LibroGuardiaUI.LectorRtlTcp.fft(a, b);
        double hz = 1187.5 / J / M, medio = 0;
        int lado = (int) (24 / hz), cual = 0;
        double[] p = new double[2 * lado + 1];
        for (int k = -lado; k <= lado; k++) { int i = k & M - 1; p[k + lado] = a[i] * a[i] + b[i] * b[i]; medio += p[k + lado] / p.length; if (p[k + lado] > p[cual]) cual = k + lado; }
        double f = (cual - lado) * hz, cerca = 1187.5 / nb;      // a menos de una vuelta en todo lo guardado, es el mismo pico
        if (Math.abs(f) < cerca * 0.3 || p[cual] < 1.6 * p[lado] || p[cual] < 6 * medio) return 0;
        return f / 2;
    }
    private double corre = 0;      // lo del RDS suelto, en radianes por muestra del piloto

    private void descifrar() {
        double[] f = seguirPiloto();
        if (np < 480) return;      // menos de 0,4 s
        for (int k = 0; k <= np; k++) f[k] += corre * k;
        int nb;
        for (int vez = 0; ; vez++) {
            nb = simbolos(f);
            if (nb < 200) return;
            double d = vez < 3 ? suelto(nb) : 0;
            if (d == 0) break;
            double c = 2 * Math.PI * d * DP / FS / 3;
            corre += c;
            for (int k = 0; k <= np; k++) f[k] += c * k;
        }
        // la fase que queda, igual para todos (o cambiando muy despacio): la da el cuadrado de cada bit
        double[] s1 = new double[nb + 1], s2 = new double[nb + 1];
        double todo = 0;
        for (int k = 0; k < nb; k++) { s1[k + 1] = s1[k] + si[k] * si[k] - sq[k] * sq[k]; s2[k + 1] = s2[k] + 2 * si[k] * sq[k]; todo += si[k] * si[k] + sq[k] * sq[k]; }
        double[] x = new double[nb];
        double giro = 0, xx = 0, zz = 0, coh = 0;
        final int LADO = 2400;
        for (int k = 0; k < nb; k++) {
            int de = Math.max(0, k - LADO), a = Math.min(nb, k + LADO);
            double p1 = s1[a] - s1[de], p2 = s2[a] - s2[de];
            giro += Math.IEEEremainder(Math.atan2(p2, p1) / 2 - giro, Math.PI);
            coh += Math.sqrt(p1 * p1 + p2 * p2) / (a - de);
            double cg = Math.cos(giro), sg = Math.sin(giro), z = sq[k] * cg - si[k] * sg;
            x[k] = si[k] * cg + sq[k] * sg;
            xx += x[k] * x[k];
            zz += z * z;
        }
        fuerza = coh / (todo + 1e-30);
        double ruido = zz / nb + 1e-30, a2 = Math.max(1e-30, xx / nb - ruido), am = Math.sqrt(a2);
        calidad = 10 * Math.log10(a2 / (2 * ruido));
        if (calidad < -9) { junto = false; return; }      // no hay RDS, o no hay quien lo lea
        // cada bit va dicho como «cambia» o «no cambia»: con signo + si es un 0, y tan grande como de seguro es
        double sigma = Math.sqrt(ruido), am1 = am / sigma;
        double[] s = new double[nb], c = new double[nb];
        for (int k = 0; k < nb; k++) s[k] = x[k] / sigma;
        for (int k = 1; k < nb; k++) c[k] = cambio(lim(2 * am1 * s[k - 1]), lim(2 * am1 * s[k]));
        // dónde empieza cada grupo de 104 bits. El primer bloque (el número de la emisora) es siempre el mismo: sumando todos, sale de debajo del ruido
        int cabe = (nb - 1) / 104 + 1, ini = -1, dato = 0;
        int[] de = new int[cabe];
        double[] t27 = new double[27], sale = new double[104];
        for (int k = 1; k <= 104; k++) sale[k - 1] = juntar(s, de, null, empiezan(de, k - 1, nb, 27), 27, t27, 3);
        double[] orden = sale.clone();
        Arrays.sort(orden);
        for (int v0 = 0; v0 < 6 && ini < 0; v0++) {
            int k = 0;
            for (int j = 1; j < 104; j++) if (sale[j] > sale[k]) k = j;
            if (sale[k] < 1.9 || sale[k] < 1.35 * orden[30]) break;
            sale[k] = 0;
            int g = empiezan(de, k, nb, 27);
            if (g < 3) break;
            juntar(s, de, null, g, 27, t27, 5);
            int w = 0;
            for (int j = 0; j < 26; j++) w = w << 1 | (t27[j] * t27[j + 1] < 0 ? 1 : 0);
            if (sindrome(w) == A && casar(pasos(t27, 0, am1), 0, A) && margen > 6) { ini = k; dato = dato16; }
        }
        if (ini < 0 || dato == 0) { junto = false; return; }
        junto = true;
        if (dato != pi) { if (pi != 0) nombre = texto = ""; pi = dato; }
        // el segundo bloque dice de qué es cada grupo. De él, seis bits no cambian nunca (el tipo de programa)
        int cuantos = 0;
        for (int o = ini + 1; o + 104 <= nb; o += 104) cuantos++;
        if (cuantos == 0) return;
        double[] fijo = new double[6];
        for (int g = 0; g < cuantos; g++) for (int j = 0; j < 6; j++) fijo[j] += c[ini + 1 + 104 * g + 31 + j];
        double flojo = 99;
        int tp = 0;
        for (int j = 0; j < 6; j++) { flojo = Math.min(flojo, Math.abs(fijo[j])); tp = tp << 1 | (fijo[j] < 0 ? 1 : 0); }
        if (flojo < 5) return;
        if (tp != tpDeAntes) { Arrays.fill(previo, 1 / 1024.0); tpDeAntes = tp; }
        pty = tp & 31;
        int queda = ACUM_B;
        for (int j = 0; j < 6; j++) if ((tp >> 5 - j & 1) != 0) queda ^= CAMBIA[5 + j];
        double[] h1 = new double[1024], nuevoPrevio = new double[1024], es = new double[cuantos];
        double[][] ps = new double[4][cuantos], rt = new double[32][cuantos];
        int bandera = -1;
        final boolean bien = calidad > 4;
        for (int g = 0; g < cuantos; g++) {
            int o = ini + 1 + 104 * g;
            double r = 0;
            for (int j = 0; j < 27; j++) r += t27[j] * s[o - 1 + j];
            double lado = r * t27[26] < 0 ? -am1 : am1;
            Arrays.fill(h1, 0);
            for (int j = 0; j < 26; j++) h1[DE_QUIEN[j]] += (queda >> 25 - j & 1) != 0 ? -lado * s[o + 26 + j] : lado * s[o + 26 + j];
            for (int p = 1; p < 1024; p <<= 1) for (int u = 0; u < 1024; u += 2 * p) for (int j = u; j < u + p; j++) { double y = h1[j], z = h1[j + p]; h1[j] = y + z; h1[j + p] = y - z; }
            double mas = -1e9, todos = 0;
            for (double y : h1) mas = Math.max(mas, y);
            if (bien) {      // un chasquido o un corte: ese grupo no vale
                double t = 0;
                for (int j = 0; j < 26; j++) t += Math.abs(s[o + 26 + j]);
                if (mas < 0.85 * am1 * t) continue;
            }
            for (int u = 0; u < 1024; u++) { h1[u] = h1[u] < mas - 25 ? 0 : previo[u] * Math.exp(h1[u] - mas); todos += h1[u]; }
            for (int u = 0; u < 1024; u++) {      // «u»: cuatro bits del tipo, uno de la versión y los cinco últimos
                if (h1[u] == 0) continue;
                double p = h1[u] / todos;
                nuevoPrevio[u] += p;
                int tipo = u >> 5;
                if (tipo <= 1) ps[u & 3][g] += p; else if (tipo == 4) { rt[u & 31][g] += p; if (p > 0.9) bandera = u >> 4 & 1; }
            }
        }
        for (int u = 0; u < 1024; u++) previo[u] = (nuevoPrevio[u] + 2 / 1024.0) / (cuantos + 2);
        String nom = elNombre(s, c, ps, ini + 1, cuantos, am1);
        if (!nom.isEmpty()) nombre = nom;
        if (bandera >= 0) {
            StringBuilder b = new StringBuilder();
            boolean fin = false, vale = true;
            double[] t53 = new double[53];
            for (int k = 0; k < 16 && !fin && vale; k++) {
                int m = escoger(rt[bandera * 16 + k], c, bien ? ini + 1 : -1, 52, ini + 1 + 51, de, es);
                if (m == 0) { vale = false; break; }
                juntar(s, de, es, m, 53, t53, 4);
                int d1 = 0, d2 = 0;
                if (casar(pasos(t53, 0, am1), 0, C) && margen > 6) d1 = dato16; else vale = false;
                if (casar(pasos(t53, 26, am1), 0, DD) && margen > 6) d2 = dato16; else if (vale && ((d1 & 255) == 13 || d1 >> 8 == 13)) d2 = 0x0D0D; else vale = false;
                for (int j = 0; j < 4 && !fin && vale; j++) { int ch = (j < 2 ? d1 : d2) >> (j % 2 == 0 ? 8 : 0) & 255; if (ch == 13) fin = true; else b.append(letra(ch)); }
            }
            if (vale && (fin || b.length() == 64)) texto = b.toString().trim().replaceAll("\\s+", " ");
        }
    }
    private static double lim(double v) { return v > 12 ? 12 : v < -12 ? -12 : v; }
    /** De dos símbolos seguidos, si cambia (−) o no (+), y lo seguro que es. */
    private static double cambio(double a, double b) {
        double p = Math.abs(a), q = Math.abs(b), r = Math.min(p, q) + Math.log1p(Math.exp(-(p + q))) - Math.log1p(Math.exp(-Math.abs(p - q)));
        return Math.signum(a) * Math.signum(b) * Math.max(0, r);
    }
    /** Los 26 bits que hay en 27 símbolos sumados. */
    private static double[] pasos(double[] t, int de, double am1) {
        double[] c = new double[26];
        for (int j = 0; j < 26; j++) c[j] = cambio(2 * am1 * t[de + j], 2 * am1 * t[de + j + 1]);
        return c;
    }
    private static int empiezan(int[] de, int k, int nb, int largo) { int g = 0; for (int o = k; o + largo <= nb && g < de.length; o += 104) de[g++] = o; return g; }
    /** Los grupos que seguramente son de esos; «desde»: dónde empieza lo que se suma en el primero. Con buena señal («grupo» = dónde empiezan), solo los que han llegado bien. */
    private int escoger(double[] p, double[] c, int grupo, int bloque, int desde, int[] de, double[] peso) {
        int m = 0;
        for (int g = 0; g < p.length; g++) {
            if (p[g] < 0.3) continue;
            if (grupo >= 0) {
                int o = grupo + 104 * g;
                if (bloque == 52 && !(casar(c, o + 52, C) && parte < 0.04) || !(casar(c, o + 78, DD) && parte < 0.04)) continue;
            }
            de[m] = desde + 104 * g;
            peso[m++] = p[g];
        }
        return m;
    }
    /** Suma «largo» símbolos desde cada sitio, dándole la vuelta al que haga falta (cada repetición puede llegar entera del revés). Devuelve lo que sobresale de media, en veces el ruido. */
    private static double juntar(double[] s, int[] de, double[] peso, int n, int largo, double[] t, int vueltas) {
        if (n == 0) { Arrays.fill(t, 0, largo, 0); return 0; }
        int m = 0;
        if (peso != null) for (int k = 1; k < n; k++) if (peso[k] > peso[m]) m = k;
        System.arraycopy(s, de[m], t, 0, largo);
        double[] z = new double[largo];
        double medio = 0;
        for (int v = 0; v < vueltas; v++) {
            double nt = 1e-30, sp = 0;
            for (int j = 0; j < largo; j++) nt += t[j] * t[j];
            nt = 1 / Math.sqrt(nt);
            Arrays.fill(z, 0);
            medio = 0;
            for (int k = 0; k < n; k++) {
                int o = de[k];
                double r = 0, p = peso == null ? 1 : peso[k];
                for (int j = 0; j < largo; j++) r += t[j] * s[o + j];
                medio += p * Math.abs(r) * nt;
                sp += p;
                if (r < 0) p = -p;
                for (int j = 0; j < largo; j++) z[j] += p * s[o + j];
            }
            System.arraycopy(z, 0, t, 0, largo);
            medio /= sp;
        }
        return medio;
    }

    /** Casi todas mandan siempre lo mismo: se suma. Las que van cambiando (un texto a trozos), el que salga entero más veces. */
    private String elNombre(double[] s, double[] c, double[][] ps, int ini, int cuantos, double am1) {
        // ¿cambia? Solo se sabe si llega bien
        int cambia = 0, igual = 0, tiene = 0, de0 = 0;
        int[] visto = {-1, -1, -1, -1}, de = new int[cuantos];
        double[] es = new double[cuantos], t = new double[27];
        java.util.Map<String, Integer> m = new java.util.LinkedHashMap<>();
        char[] l = new char[8];
        for (int g = 0; g < cuantos && calidad > 1; g++) for (int k = 0; k < 4; k++) {
            if (ps[k][g] < 0.9 || !casar(c, ini + 104 * g + 78, DD) || margen < 5 || calidad > 4 && parte > 0.04) continue;
            if (visto[k] >= 0) { if (visto[k] == dato16) igual++; else cambia++; }
            visto[k] = dato16;
            if (k == 0 || g - de0 > 14) { tiene = 0; de0 = g; }
            l[2 * k] = letra(dato16 >> 8);
            l[2 * k + 1] = letra(dato16 & 255);
            tiene |= 1 << k;
            if (tiene == 15) { m.merge(new String(l).trim(), 1, Integer::sum); tiene = 0; }
        }
        if (cambia * 3 <= igual) {
            boolean bien = true;
            for (int k = 0; k < 4 && bien; k++) {
                int n = escoger(ps[k], c, calidad > 4 ? ini : -1, 78, ini + 77, de, es);
                if (n == 0) { bien = false; break; }
                juntar(s, de, es, n, 27, t, 5);
                if (!casar(pasos(t, 0, am1), 0, DD) || margen < (calidad > 0 ? 7 : 10) || !vale(dato16 >> 8) || !vale(dato16 & 255)) { bien = false; break; }
                l[2 * k] = letra(dato16 >> 8);
                l[2 * k + 1] = letra(dato16 & 255);
            }
            if (bien) return new String(l).trim();
            if (cambia == 0) return "";
        }
        String mejor = "";
        int mas = 0;
        for (var x : m.entrySet()) if (x.getValue() >= mas && !x.getKey().isBlank()) { mas = x.getValue(); mejor = x.getKey(); }
        return mas >= 2 ? mejor : "";
    }
    private int tpDeAntes = -1;
    private final double[] previo = new double[1024];      // los grupos que manda esta emisora: siempre son los mismos pocos

    // ---- un bloque: lo más parecido a lo que ha llegado que cuadre con su comprobación
    private int dato16 = 0;
    private double margen = 0, parte = 0;      // «parte»: lo que ha habido que cambiar, sobre todo lo que ha llegado (0 = llegó perfecto)
    private final int[] duda = new int[8];
    /** «c» desde «o»: 26 bits, + si es un 0. Deja los 16 de datos y cuánto mejor es que lo siguiente que también cuadra. */
    private boolean casar(double[] c, int o, int offset) {
        int s = offset, pal = 0;
        for (int j = 0; j < 26; j++) if (c[o + j] < 0) { s ^= SY[j]; pal |= 1 << 25 - j; }
        // los ocho más dudosos
        int n = 0;
        for (int j = 0; j < 26; j++) {
            double a = Math.abs(c[o + j]);
            int k = Math.min(n, 8);
            if (k == 8 && a >= Math.abs(c[o + duda[7]])) continue;
            if (k == 8) k = 7;
            while (k > 0 && Math.abs(c[o + duda[k - 1]]) > a) { duda[k] = duda[k - 1]; k--; }
            duda[k] = j;
            if (n < 8) n++;
        }
        double uno = 1e9, dos = 1e9, coste = 0;
        int mejor = 0, puesto = 0;
        for (int g = 0; g < 256; g++) {
            if (g > 0) {      // de cada vez cambia uno solo
                int b = Integer.numberOfTrailingZeros(g), j = duda[b];
                double a = Math.abs(c[o + j]);
                puesto ^= 1 << b;
                s ^= SY[j];
                coste += (puesto >> b & 1) != 0 ? a : -a;
            }
            double t = coste;
            int mas = -1;
            if (s != 0) {
                mas = UNO[s];
                if (mas < 0) continue;
                boolean ya = false;
                for (int b = 0; b < 8; b++) if (duda[b] == mas) ya = true;
                if (ya) continue;      // sale en otra vuelta
                t += Math.abs(c[o + mas]);
            }
            if (t < uno) {
                dos = uno;
                uno = t;
                mejor = pal;
                for (int b = 0; b < 8; b++) if ((puesto >> b & 1) != 0) mejor ^= 1 << 25 - duda[b];
                if (mas >= 0) mejor ^= 1 << 25 - mas;
            } else if (t < dos) dos = t;
        }
        if (uno > 1e8) return false;
        dato16 = mejor >> 10 & 0xFFFF;
        margen = Math.min(99, dos - uno);
        double t = 1e-9;
        for (int j = 0; j < 26; j++) t += Math.abs(c[o + j]);
        parte = uno / t;
        return true;
    }

    /** Las letras del RDS que no son las de siempre. */
    private static final String ALTAS = "áàéèíìóòúùÑÇŞß¡Ĳâäêëîïôöûüñçşğıĳªα©‰Ǧěňőπ€£$←↑→↓º¹²³±İńűµ¿÷°¼½¾§ÁÀÉÈÍÌÓÒÚÙŘČŠŽÐĿÂÄÊËÎÏÔÖÛÜřčšžđŀÃÅÆŒŷÝÕØÞŊŔĆŚŹŦðãåæœŵýõøþŋŕćśźŧ ";
    /** Lo que se usa en los nombres: con la señal muy floja, otra cosa es que se ha leído mal. */
    private boolean vale(int c) { return c >= 32 && (calidad > 0 || c < 127 && Character.isLetterOrDigit(c) || " .-_&+'/()*!:#,".indexOf(c) >= 0 || c >= 0x80 && c <= 0x9F); }
    private static char letra(int c) {
        if (c == 13) return '\r';
        if (c < 32) return ' ';
        if (c == 0x24) return '¤';
        if (c == 0x5E) return '―';
        if (c == 0x60) return '‖';
        if (c == 0x7E) return '¯';
        if (c < 127) return (char) c;
        return c - 128 >= 0 && c - 128 < ALTAS.length() ? ALTAS.charAt(c - 128) : ' ';
    }

    /** Qué clase de emisora dice que es. */
    static String clase(int pty) {
        String[] t = {"", "Noticias", "Actualidad", "Información", "Deportes", "Educación", "Teatro", "Cultura", "Ciencia", "Variedades", "Música pop", "Música rock", "Música ligera", "Clásica ligera", "Música clásica",
                "Música", "El tiempo", "Economía", "Infantil", "Sociedad", "Religión", "Llamadas de oyentes", "Viajes", "Ocio", "Jazz", "Country", "Música del país", "Éxitos de siempre", "Folk", "Documentales", "", ""};
        return t[pty & 31];
    }
}
