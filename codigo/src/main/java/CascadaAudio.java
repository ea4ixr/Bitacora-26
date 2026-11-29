/**
 * Cascada de AUDIO: para las emisoras sin salida de FI (como la FT-891), la cascada se pinta con el sonido que
 * sale de la emisora (el que se oye), de 0 a 3.000 Hz. Es lo que deja pasar el filtro de la emisora y se mueve
 * sola con su dial, porque es su propio sonido.
 *
 * Lee la entrada de sonido elegida (12.000 muestras/s), hace una FFT de 2.048 puntos cada 512 muestras
 * (unas 23 líneas por segundo) y entrega una línea de potencias (dB) por píxel, como el lector del RTL-SDR.
 */
final class CascadaAudio {

    static final double MAX_HZ = 3000;
    // FFT de 1.024 puntos (11,7 Hz por casilla) cada 256 muestras; cada línea es la media de 4 (unas 12 líneas/s):
    // así el ruido queda como un fondo liso y las voces y señales destacan
    private static final int N = 1024, SALTO = 256, MEDIA = 4;

    private final java.util.function.IntSupplier anchoUtil;
    private final LibroGuardiaUI.LectorRtlTcp.Receptor receptor;
    private volatile boolean activo = false;
    private volatile Thread hilo;

    CascadaAudio(java.util.function.IntSupplier anchoUtil, LibroGuardiaUI.LectorRtlTcp.Receptor receptor) {
        this.anchoUtil = anchoUtil;
        this.receptor = receptor;
    }

    boolean activo() { return activo; }

    /** Empieza a leer la entrada de sonido («entrada» = nombre; vacío = la de Windows por defecto). */
    synchronized void arrancar(String entrada) {
        parar();
        activo = true;
        Thread h = new Thread(() -> leer(entrada), "CascadaAudio");
        h.setDaemon(true);
        hilo = h;
        h.start();
    }

    synchronized void parar() {
        activo = false;
        Thread h = hilo;
        hilo = null;
        if (h != null) h.interrupt();
    }

    private void leer(String entrada) {
        receptor.estado("Abriendo la entrada de sonido…");
        digitales.MotorDigitales.Fuente f;
        try {
            f = digitales.MotorDigitales.tarjeta(entrada);
        } catch (Exception e) {
            activo = false;
            receptor.estado("No se puede abrir la entrada de sonido" + (entrada == null || entrada.isBlank() ? "" : " «" + entrada + "»"));
            return;
        }
        Thread yo = Thread.currentThread();
        try (f) {
            receptor.estado("Esperando sonido de la emisora…");
            double[] ventana = new double[N];
            for (int i = 0; i < N; i++) ventana[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (N - 1));   // Hann
            digitales.Fft fft = digitales.Fft.de(N);
            float[] anillo = new float[N];
            int pos = 0, nuevas = 0, sumadas = 0;
            float[] buf = new float[2048];
            double[] re = new double[N], im = new double[N];
            int binMax = (int) Math.round(MAX_HZ * N / digitales.MotorDigitales.FS);   // 512 → 3.000 Hz
            double[] pot = new double[binMax];
            double[] suma = new double[binMax];
            while (activo && hilo == yo) {
                int n = f.leer(buf);
                for (int i = 0; i < n; i++) {
                    anillo[pos] = buf[i];
                    pos = (pos + 1) % N;
                    if (++nuevas < SALTO) continue;
                    nuevas = 0;
                    for (int k = 0; k < N; k++) { re[k] = anillo[(pos + k) % N] / 32768.0 * ventana[k]; im[k] = 0; }
                    fft.transformar(re, im, false);
                    for (int k = 0; k < binMax; k++) suma[k] += re[k] * re[k] + im[k] * im[k];
                    if (++sumadas < MEDIA) continue;
                    sumadas = 0;
                    for (int k = 0; k < binMax; k++) { pot[k] = suma[k] / MEDIA; suma[k] = 0; }
                    // Se entrega el espectro del sonido (una casilla cada 11,7 Hz, de 0 a 3.000 Hz): quien lo recibe
                    // lo coloca en su sitio de la banda, alrededor de la frecuencia de la emisora
                    float[] bins = new float[binMax];
                    for (int k = 0; k < binMax; k++) bins[k] = (float) (10 * Math.log10(pot[k] + 1e-12));
                    if (bins.length > 0) { receptor.linea(bins); continue; }
                    int w = Math.max(10, anchoUtil.getAsInt());
                    float[] db = new float[w];
                    for (int px = 0; px < w; px++) {
                        int a = (int) ((long) px * binMax / w), b = (int) ((long) (px + 1) * binMax / w);
                        // pocas casillas para muchos píxeles: se interpola entre las dos más cercanas
                        double m;
                        if (b <= a + 1) {
                            double xk = (px + 0.5) * binMax / (double) w - 0.5;
                            int k0 = Math.max(0, Math.min(binMax - 1, (int) Math.floor(xk))), k1 = Math.min(binMax - 1, k0 + 1);
                            double t = Math.max(0, Math.min(1, xk - k0));
                            m = pot[k0] * (1 - t) + pot[k1] * t;
                        } else {
                            m = pot[a];
                            for (int k = a + 1; k < b && k < binMax; k++) m = Math.max(m, pot[k]);
                        }
                        db[px] = (float) (10 * Math.log10(m + 1e-12));
                    }
                    receptor.linea(db);
                }
            }
        } catch (Exception e) {
            if (activo) receptor.estado("Se ha perdido la entrada de sonido: " + e.getMessage());
        } finally {
            if (hilo == yo || hilo == null) activo = false;
        }
    }
}
