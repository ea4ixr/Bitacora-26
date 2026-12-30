import digitales.MotorDigitales;

import javax.sound.sampled.*;
import java.util.concurrent.*;

/**
 * 2.69: pasa a sonido lo que llega del RTL-SDR (FM, USB o LSB): a 12.000 muestras por segundo, como cualquier otra entrada de DIGITALES, y, si se quiere, por los altavoces.
 * En FM busca la señal un poco alrededor: los RTL-SDR baratos, en 435 MHz, pueden ir corridos 20 kHz.
 */
final class AudioRtl implements MotorDigitales.Fuente {
    private static final int FS = ReceptorRtl.FS / 6;      // 48 kHz
    private final boolean fm;
    private final int lado;
    private final BlockingQueue<float[]> cola = new ArrayBlockingQueue<>(400);
    private float[] resto;
    private int puesto;
    private volatile boolean cerrado = false, altavoz = false;
    private SourceDataLine linea;

    // de 288 a 48 kHz, el filtro del canal y, para el sonido, de 48 a 12 kHz
    private static final int T1 = 48, T2 = 97, T3 = 64;
    private final float[] h1 = ReceptorRtl.pasoBajo(T1, 17_000.0 / ReceptorRtl.FS), h3 = ReceptorRtl.pasoBajo(T3, 4_500.0 / FS), hr = new float[T2], hi = new float[T2];
    private final float[] ai = new float[T1 + 40_000], aq = new float[T1 + 40_000], bi = new float[T2 + 8_000], bq = new float[T2 + 8_000], ca = new float[T3 + 8_000];
    private int na = 0, nc = 0;
    private float pi = 0, pq = 0, grave = 0;
    private double agc = 1e-3, media = 0;

    // buscar la señal
    private final double[] er = new double[2048], ei = new double[2048], suma = new double[2048];
    private int ne = 0, sumadas = 0;
    private volatile double corrido = 0, senal = 0;
    private double fase = 0;

    AudioRtl(String modo) {
        fm = modo.equals("FM");
        lado = modo.equals("LSB") ? -1 : 1;
        // en banda lateral, solo su lado: de 200 a 2900 Hz; en FM, 7,5 kHz a cada lado
        float[] h = ReceptorRtl.pasoBajo(T2, (fm ? 7_500.0 : 1_350.0) / FS);
        double w = fm ? 0 : lado * 2 * Math.PI * 1_550 / FS;
        for (int k = 0; k < T2; k++) { hr[k] = (float) (h[k] * Math.cos(w * (k - T2 / 2))); hi[k] = (float) (h[k] * Math.sin(w * (k - T2 / 2))); }
    }

    /** Lo que sobresale la señal del ruido, en dB (0 = no hay). */
    double senal() { return senal; }
    /** Lo que está corrida respecto a donde debería, en hercios (solo en FM). */
    double corrido() { return corrido; }
    void altavoz(boolean si) { altavoz = si; }

    /** En el hilo del receptor: «n» parejas a 288 kHz. */
    void muestras(float[] iq, int n) {
        if (cerrado) return;
        double paso = -2 * Math.PI * corrido / ReceptorRtl.FS, cr = Math.cos(paso), ci = Math.sin(paso), r = Math.cos(fase), g = Math.sin(fase);
        for (int i = 0; i < n; i++) {
            float a = iq[2 * i], q = iq[2 * i + 1];
            ai[T1 + na] = (float) (a * r - q * g);
            aq[T1 + na++] = (float) (a * g + q * r);
            double t = r * cr - g * ci;
            g = r * ci + g * cr;
            r = t;
        }
        fase = Math.IEEEremainder(fase + paso * n, 2 * Math.PI);
        int m = na / 6;
        for (int i = 0; i < m; i++) {
            float a = 0, q = 0;
            int p = 6 * i + 1;
            for (int k = 0; k < T1; k++) { a += h1[k] * ai[p + k]; q += h1[k] * aq[p + k]; }
            bi[T2 + i] = a;
            bq[T2 + i] = q;
        }
        System.arraycopy(ai, 6 * m, ai, 0, T1 + na - 6 * m);
        System.arraycopy(aq, 6 * m, aq, 0, T1 + na - 6 * m);
        na -= 6 * m;
        buscar(iq, n);
        byte[] alto = altavoz ? new byte[2 * m] : null;
        for (int i = 0; i < m; i++) {
            float a = 0, q = 0, v;
            int p = i + 1;
            if (fm) {
                for (int k = 0; k < T2; k++) { a += hr[k] * bi[p + k]; q += hr[k] * bq[p + k]; }
                double d = Math.atan2(q * pi - a * pq, a * pi + q * pq) * FS / (2 * Math.PI);      // hercios que se separa en este momento
                pi = a;
                pq = q;
                media += (d - media) * 0.0002;
                v = (float) Math.max(-30_000, Math.min(30_000, d * 3));
            } else {
                for (int k = 0; k < T2; k++) a += hr[k] * bi[p + k] + hi[k] * bq[p + k];      // la parte real de lo que deja pasar
                double x = Math.abs(a);
                agc = Math.max(agc + (x - agc) * (x > agc ? 0.01 : 0.00004), 1e-6);
                v = (float) Math.max(-30_000, Math.min(30_000, a / agc * 6_000));
            }
            ca[T3 + nc++] = v;
            if (alto != null) {
                if (fm) { grave += (v - grave) * 0.10f; v = grave * 1.6f; }      // en FM los agudos llegan realzados
                int e = (int) Math.max(-32_000, Math.min(32_000, v));
                alto[2 * i] = (byte) e;
                alto[2 * i + 1] = (byte) (e >> 8);
            }
        }
        System.arraycopy(bi, m, bi, 0, T2);
        System.arraycopy(bq, m, bq, 0, T2);
        float[] o = new float[nc / 4];
        for (int i = 0; i < o.length; i++) {
            float a = 0;
            int p = 4 * i + 1;
            for (int k = 0; k < T3; k++) a += h3[k] * ca[p + k];
            o[i] = a;
        }
        System.arraycopy(ca, 4 * o.length, ca, 0, T3 + nc - 4 * o.length);
        nc -= 4 * o.length;
        if (!cola.offer(o)) { cola.poll(); cola.offer(o); }
        sonar(alto);
    }

    /** En FM: cada medio segundo mira dónde está la señal, hasta 25 kHz a cada lado, y se pone encima. Con la señal ya centrada, solo se retoca. */
    private void buscar(float[] iq, int n) {
        for (int i = 0; i < n; i++) {
            double v = 0.5 - 0.5 * Math.cos(2 * Math.PI * ne / 2047);
            er[ne] = iq[2 * i] * v;
            ei[ne++] = iq[2 * i + 1] * v;
            if (ne < 2048) continue;
            ne = 0;
            LibroGuardiaUI.LectorRtlTcp.fft(er, ei);
            for (int k = 0; k < 2048; k++) suma[k] += er[k] * er[k] + ei[k] * ei[k];
            if (++sumadas < 70) continue;
            sumadas = 0;
            double hz = ReceptorRtl.FS / 2048.0;
            int ancho = (int) Math.round((fm ? 11_000 : 2_700) / hz), tope = (int) (25_000 / hz), centro = fm ? 0 : (int) Math.round(lado * 1_550 / hz);
            // el ruido de fondo: lo que hay entre 40 y 90 kHz a los lados, sin contar otras señales
            double[] f = new double[2 * (int) (50_000 / hz)];
            for (int k = 0, a = (int) (40_000 / hz); k < f.length / 2; k++) { f[2 * k] = suma[a + k]; f[2 * k + 1] = suma[2048 - a - k]; }
            java.util.Arrays.sort(f);
            double piso = f[f.length / 2] + 1e-30, ruido = piso * ancho, mejor = 0;
            int donde = 0;
            if (fm) for (int k = -tope - ancho; k <= tope + ancho; k++) {      // los pitidos propios del RTL-SDR: una raya sola, sin nada alrededor
                double raya = suma[k - 1 & 2047] + suma[k & 2047] + suma[k + 1 & 2047], s = 0;
                if (raya < piso * 30 || suma[k & 2047] < suma[k - 1 & 2047] || suma[k & 2047] < suma[k + 1 & 2047]) continue;
                for (int j = 0; j < ancho; j++) s += suma[k - ancho / 2 + j & 2047];
                if (raya > 0.7 * (s - ruido)) for (int j = -3; j <= 3; j++) suma[k + j & 2047] = piso;
            }
            for (int d = fm ? -tope : 0; d <= (fm ? tope : 0); d++) {
                double s = 0;
                for (int k = 0; k < ancho; k++) s += suma[centro + d - ancho / 2 + k & 2047];
                s *= 1 - 0.15 * Math.abs(d * hz - corrido) / 25_000;      // en caso de duda, donde ya se estaba
                if (s > mejor) { mejor = s; donde = d; }
            }
            java.util.Arrays.fill(suma, 0);
            double db = 10 * Math.log10(mejor / ruido);
            senal = Math.max(0, db);
            if (!fm) continue;
            double hay = donde * hz;
            if (db > 5 && Math.abs(hay - corrido) > 5_000) { corrido = hay; media = 0; }
            else if (db > 5) { corrido += Math.max(-150, Math.min(150, media * 0.3)); }
        }
    }

    private void sonar(byte[] b) {
        try {
            if (b == null) { if (linea != null) { linea.close(); linea = null; } return; }
            if (linea == null) {
                AudioFormat f = new AudioFormat(FS, 16, 1, true, false);
                SourceDataLine l = AudioSystem.getSourceDataLine(f);
                l.open(f, FS);      // medio segundo de margen
                l.start();
                linea = l;
            }
            if (linea.available() >= b.length) linea.write(b, 0, b.length);      // si no cabe, se tira: el receptor no espera a nadie
        } catch (Exception sinAltavoces) { altavoz = false; linea = null; }
    }

    @Override public int leer(float[] buf) throws Exception {
        while (resto == null || puesto >= resto.length) {
            if (cerrado) return 0;
            resto = cola.poll(200, TimeUnit.MILLISECONDS);
            puesto = 0;
            if (resto == null) return 0;
        }
        int n = Math.min(buf.length, resto.length - puesto);
        System.arraycopy(resto, puesto, buf, 0, n);
        puesto += n;
        return n;
    }
    /** Ya no se lee más; el receptor lo cierra quien lo haya abierto. */
    @Override public void close() { cerrado = true; SourceDataLine l = linea; linea = null; if (l != null) try { l.close(); } catch (Exception ignored) { } }
}
