import digitales.MotorDigitales;

/**
 * El SONIDO de la emisora (el que se oye por su salida de audio), convertido en dibujo: líneas para la cascada y barras para el ecualizador.
 * Es lo que deja pasar el filtro de la emisora y se mueve solo con su dial, porque es su propio sonido.
 *
 * Lee la entrada de sonido (12.000 muestras/s) y hace una FFT de 1.024 puntos (11,7 Hz por casilla) cada 256 muestras.
 * 2.46: lo usan la cascada pequeña y el ecualizador de la pantalla principal (siempre) y la cascada grande (si va por audio).
 * Si otra ventana (DIGITALES, CW, RTTY, WSPR…) necesita la entrada, se la deja libre y sigue con una copia de lo que ella oye.
 */
final class CascadaAudio {

    /** Lo que se enseña: la cascada, hasta 3.000 Hz; el ecualizador, hasta 4.000 Hz en 25 barras de 160 Hz. */
    static final double MAX_HZ = 3000, MAX_BARRAS_HZ = 4000;
    static final int BARRAS = 25;
    private static final int N = 1024, SALTO = 256;
    /** Ancho de cada casilla de la línea, en Hz (11,7). */
    static final double HZ_CASILLA = MotorDigitales.FS / (double) N;
    // Cada línea de la cascada es la media de 4 FFT (unas 12 líneas/s): el ruido queda liso y las voces destacan. Las barras, de 2 (unas 23/s)
    private static final int MEDIA_LINEA = 4, MEDIA_BARRAS = 2;

    /** Quien dibuja (se le llama desde el hilo del sonido). */
    interface Receptor {
        /** Una línea: potencia (dB) cada HZ_CASILLA Hz, desde 0 hasta MAX_HZ, y el nivel del ruido dentro del filtro de la emisora. */
        void linea(float[] db, float ruido);
        /** Las barras: potencia de cada una en dB (0 = lo máximo que admite la tarjeta). */
        void barras(float[] db);
        void estado(String texto);
    }

    /** Cómo se abre la entrada (las pruebas ponen aquí un sonido inventado). */
    interface Abridor { MotorDigitales.Fuente abrir(String entrada, boolean porDefecto) throws Exception; }
    static Abridor abridor = MotorDigitales::tarjetaPantalla;

    private final Receptor receptor;
    private volatile Thread hilo;

    CascadaAudio(Receptor receptor) { this.receptor = receptor; }

    boolean activo() { Thread h = hilo; return h != null && h.isAlive(); }

    /** Empieza a leer la entrada de sonido («entrada» = nombre; vacío = la de Windows). porDefecto: si no está conectada, usa la de Windows. */
    synchronized void arrancar(String entrada, boolean porDefecto) {
        Thread antes = hilo;
        Thread h = new Thread(() -> {
            esperar(antes, 1500);   // la misma entrada no se puede abrir dos veces: primero se cierra la de antes
            leer(entrada, porDefecto);
        }, "SonidoEmisora");
        h.setDaemon(true);
        hilo = h;
        h.start();
    }

    synchronized void parar() { hilo = null; }

    /** Deja libre la entrada y espera a que esté cerrada. */
    void soltar() {
        Thread h = hilo;
        parar();
        esperar(h, 800);
    }

    private static void esperar(Thread h, long ms) {
        if (h == null || h == Thread.currentThread()) return;
        try { h.join(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    private void leer(String entrada, boolean porDefecto) {
        Thread yo = Thread.currentThread();
        if (hilo != yo) return;
        String cual = entrada == null || entrada.isBlank() ? "" : " «" + entrada + "»";
        receptor.estado("Abriendo la entrada de sonido…");
        MotorDigitales.Fuente f;
        try {
            f = abridor.abrir(entrada, porDefecto);
        } catch (java.io.FileNotFoundException e) {
            if (hilo == yo) receptor.estado("No encuentro la entrada de sonido" + cual);
            return;
        } catch (Exception e) {
            if (hilo == yo) receptor.estado("No se puede abrir la entrada de sonido" + cual);
            return;
        }
        try (f) {
            if (hilo == yo) receptor.estado("Esperando sonido de la emisora…");
            float[] buf = new float[2048];
            int nada = 0;
            while (hilo == yo) {
                int n = f.leer(buf);
                if (n > 0) { nada = 0; if (hilo == yo) muestras(buf, n); continue; }
                if (++nada > 100) throw new java.io.IOException("no llega sonido");   // 2 s sin nada: se ha desenchufado
                Thread.sleep(20);
            }
        } catch (Exception e) {
            if (hilo == yo) receptor.estado("Se ha perdido la entrada de sonido: " + e.getMessage());
        }
    }

    // ---------------- del sonido al dibujo
    private static final double[] VENTANA = new double[N];   // Hann
    static { for (int i = 0; i < N; i++) VENTANA[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (N - 1)); }
    private static final int CASILLAS = (int) Math.round(MAX_HZ / HZ_CASILLA), CASILLAS_BARRAS = (int) Math.round(MAX_BARRAS_HZ / HZ_CASILLA);
    private final float[] anillo = new float[N];
    private final double[] re = new double[N], im = new double[N], sumaLinea = new double[CASILLAS], sumaBarras = new double[CASILLAS_BARRAS];
    private int pos = 0, nuevas = 0, enLinea = 0, enBarras = 0;

    /** Sonido de la emisora (12.000 muestras/s): el leído aquí o la copia del que lee otra ventana. */
    synchronized void muestras(float[] buf, int n) {
        for (int i = 0; i < n; i++) {
            anillo[pos] = buf[i];
            pos = (pos + 1) % N;
            if (++nuevas < SALTO) continue;
            nuevas = 0;
            for (int k = 0; k < N; k++) { re[k] = anillo[(pos + k) % N] / 32768.0 * VENTANA[k]; im[k] = 0; }
            digitales.Fft.de(N).transformar(re, im, false);
            for (int k = 0; k < CASILLAS_BARRAS; k++) {
                double p = re[k] * re[k] + im[k] * im[k];
                sumaBarras[k] += p;
                if (k < CASILLAS) sumaLinea[k] += p;
            }
            if (++enBarras == MEDIA_BARRAS) { enBarras = 0; receptor.barras(barras()); }
            if (++enLinea == MEDIA_LINEA) {
                enLinea = 0;
                float[] db = new float[CASILLAS];
                for (int k = 0; k < CASILLAS; k++) { db[k] = (float) (10 * Math.log10(sumaLinea[k] / MEDIA_LINEA + 1e-12)); sumaLinea[k] = 0; }
                receptor.linea(db, ruido(db));
            }
        }
    }

    /** 2.47: para el dibujo del filtro, mientras se ve: el sonido de ahora, en dB, cada HZ_CASILLA Hz y hasta MAX_BARRAS_HZ (null = no llega). */
    volatile boolean conDetalle = false;
    private volatile float[] detalle = null;
    private volatile long detalleMs = 0;
    float[] detalle() { return System.currentTimeMillis() - detalleMs < 500 ? detalle : null; }

    /** Potencia de cada barra. 0 dB = un tono al máximo de la tarjeta (|X| = N/4 con esta ventana, que reparte cada tono en 1,5 casillas). */
    private float[] barras() {
        if (conDetalle) {
            float[] v = new float[CASILLAS_BARRAS];
            for (int k = 0; k < v.length; k++) v[k] = (float) (10 * Math.log10(sumaBarras[k] / MEDIA_BARRAS / (N / 4.0 * N / 4.0) + 1e-12));
            detalle = v;
            detalleMs = System.currentTimeMillis();
        }
        double[] p = new double[BARRAS];
        for (int k = 0; k < CASILLAS_BARRAS; k++) {
            p[Math.min(BARRAS - 1, (int) (k * HZ_CASILLA * BARRAS / MAX_BARRAS_HZ))] += sumaBarras[k] / MEDIA_BARRAS;
            sumaBarras[k] = 0;
        }
        float[] db = new float[BARRAS];
        double tope = 1.5 * (N / 4.0) * (N / 4.0);
        for (int b = 0; b < BARRAS; b++) db[b] = (float) (10 * Math.log10(p[b] / tope + 1e-12));
        return db;
    }

    // Lo que deja pasar el filtro de la emisora se averigua solo: las casillas que, de media, no están muy por debajo de las más fuertes
    private final float[] media = new float[CASILLAS];
    private boolean hayMedia = false;

    /** Por debajo de esto no hay sonido (la emisora transmite, está el silenciador cerrado o el cable suelto): se ve oscuro, no como si fuera ruido. */
    private static final float SILENCIO = -45;

    /** Nivel del ruido dentro del filtro (sin contar lo que el filtro no deja pasar, que siempre está callado). */
    private float ruido(float[] db) {
        float suave = hayMedia ? .03f : 1f;   // unos 3 segundos
        hayMedia = true;
        for (int k = 0; k < CASILLAS; k++) media[k] += (db[k] - media[k]) * suave;
        float[] orden = media.clone();
        java.util.Arrays.sort(orden);
        float corte = orden[(int) (CASILLAS * .93)] - 18;
        float[] dentro = new float[CASILLAS];
        int n = 0;
        for (int k = 0; k < CASILLAS; k++) if (media[k] > corte) dentro[n++] = db[k];
        java.util.Arrays.sort(dentro, 0, n);
        return Math.max(SILENCIO, n == 0 ? db[0] : dentro[(int) (n * .3)]);
    }
}
