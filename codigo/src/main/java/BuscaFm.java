import java.util.*;

/**
 * 2.75: busca todas las emisoras de FM que llegan a la antena. Primero mira la banda entera, de 87,5 a 108 MHz, en unos cinco segundos; después
 * se para un momento en cada una para leer cómo se llama.
 */
final class BuscaFm {
    private static final int N = 2048, ESPERA = 16, CUENTA = 10;      // ESPERA: un cuarto de segundo, para que lo que llegue sea ya de la parada nueva
    private static final long DE = 87_500_000, A = 108_000_000, PASO = 1_700_000, RAYA = 100_000;
    record Emisora(long hz, double db) { }

    private final double[] re = new double[N], im = new double[N], suma = new double[N];
    private final double[] db = new double[(int) ((A - DE) / RAYA) + 1];
    private volatile int salta = ESPERA * 2;
    private int van = 0;
    volatile long parada = DE + 850_000;
    volatile boolean acabada = false, pasar = false;

    BuscaFm() { Arrays.fill(db, -99); }
    /** Cuánto lleva, de 0 a 100. */
    int lleva() { return (int) Math.min(100, 100 * (parada - DE) / (A - DE)); }
    /** El receptor ya está en la parada nueva (o casi). */
    void seguir() { salta = ESPERA; pasar = false; }

    /** En el hilo del receptor, con la señal ancha. */
    void mirar(float[] i, float[] q, int desde, int n, int fs, double corrido) {
        if (acabada || pasar || fs <= ReceptorRtl.CAPTURA || salta-- > 0) return;
        for (int b = 0; b + N <= n; b += N) {
            for (int k = 0; k < N; k++) { double v = 0.5 - 0.5 * Math.cos(2 * Math.PI * k / (N - 1)); re[k] = i[desde + b + k] * v; im[k] = q[desde + b + k] * v; }
            LibroGuardiaUI.LectorRtlTcp.fft(re, im);
            for (int k = 0; k < N; k++) suma[k] += re[k] * re[k] + im[k] * im[k];
        }
        if (++van < CUENTA) return;
        medir(fs, corrido);
        Arrays.fill(suma, 0);
        van = 0;
        if (parada + 850_000 >= A) { acabada = true; return; }
        parada += PASO;
        pasar = true;
    }
    private void medir(int fs, double corrido) {
        double hz = fs / (double) N;
        double[] o = suma.clone();
        Arrays.sort(o);
        double ruido = o[N / 10] + 1e-30;
        int lado = (int) (60_000 / hz);
        for (int r = 0; r < db.length; r++) {
            double lejos = DE + r * RAYA - parada;
            if (Math.abs(lejos) > 950_000) continue;
            int c = (int) Math.round((lejos + corrido) / hz);
            double s = 0;
            for (int k = c - lado; k <= c + lado; k++) s += suma[(k % N + N) % N];
            db[r] = Math.max(db[r], 10 * Math.log10(s / ((2 * lado + 1) * ruido)));
        }
    }
    /** Las que hay, de menos a más frecuencia: las que sobresalen de lo que tienen a los lados. */
    List<Emisora> emisoras() {
        List<Emisora> l = new ArrayList<>();
        for (int r = 0; r < db.length; r++) {
            double a = r > 0 ? db[r - 1] : -99, b = r < db.length - 1 ? db[r + 1] : -99;
            if (db[r] > 12 && db[r] >= a && db[r] > b) l.add(new Emisora(DE + r * RAYA, db[r]));
        }
        return l;
    }
}
