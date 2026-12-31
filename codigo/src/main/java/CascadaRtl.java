import java.util.function.Consumer;
import java.util.function.DoubleSupplier;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * 2.72: la cascada con el RTL-SDR sin tener conectada la emisora, y oír lo que se ve.
 * - Con el RTL-SDR en su antena, se sintoniza él: la frecuencia de Bitácora es la suya.
 * - En la salida de FI de la emisora, lo que llega es lo que ella tiene sintonizado. Sin el CAT no se sabe dónde está, así que la frecuencia
 *   es la que se ponga en Bitácora; al pinchar una señal cercana se mueve el RTL-SDR, no la emisora.
 */
final class CascadaRtl {
    /** Dónde va enchufado: ANTENA, FI o «» (sin decir); y si se usa cuando no hay emisora conectada. */
    static final String C_DONDE = "RTL_DONDE", C_SIN_EMISORA = "RTL_SIN_EMISORA", C_HZ = "RTL_CASCADA_HZ", ANTENA = "ANTENA", FI = "FI";
    /** Lo más lejos de la frecuencia de la emisora que se puede ir dentro de su FI. */
    private static final int CERCA = 90_000;

    /** La salida de FI de una emisora. «hz» = 0: no se sabe cuál es. */
    record Fi(String emisora, long hz, boolean alReves) { }

    private final IntSupplier puntos;
    private final DoubleSupplier ancho;
    private final Consumer<float[]> sale;
    private final Supplier<Fi> cualFi;
    private EscuchaRtl mia;
    private String fallo = "", modo = "", suena = "";
    private long dial = 0, emisora = 0;
    private int ajuste = 0;
    /** 2.74: lo que se haya elegido con el botón; null = sin tocar: suena sola, salvo en la salida de FI, porque lo mismo ya se oye por la emisora. */
    private Boolean oir = null;
    private Fi fi;
    private volatile boolean alReves = false;

    CascadaRtl(IntSupplier puntos, DoubleSupplier ancho, Supplier<Fi> cualFi, Consumer<float[]> sale) {
        this.puntos = puntos; this.ancho = ancho; this.cualFi = cualFi; this.sale = sale;
    }

    static String donde() { return LibroGuardiaUI.ConfigApp.get(C_DONDE, ""); }

    boolean activa() { return mia != null && mia.activa(); }
    /** Por qué no se puede ver; «» = no ha fallado nada. */
    String fallo() { return fallo; }
    void olvidarFallo() { fallo = ""; }
    /** «Conectando con el RTL-SDR…»; «» = ya está recibiendo. */
    String texto() { return mia == null ? "" : mia.texto(); }
    boolean enFi() { return fi != null; }
    Fi fi() { return fi; }
    /** Lo que sobresale la señal sintonizada, en dB. */
    double senal() { return activa() ? mia.senal() : 0; }
    boolean oir() { return oir != null ? oir : fi == null; }
    void oir(boolean si) { oir = si; if (activa()) mia.audio.altavoz(si); }
    /** 2.74: al cerrarla o al cambiar los ajustes: la próxima vez, como si no se hubiera tocado. */
    void olvidarOir() { oir = null; }
    /** Se quiere oír, pero los altavoces no se han podido abrir. */
    boolean mudo() { return activa() && mia.audio.sinAltavoces(); }

    void arrancar(long hz, String modo, int ajuste) {
        fallo = "";
        fi = FI.equals(donde()) ? cualFi.get() : null;
        if (fi != null && fi.hz() <= 0) { fallo = "Falta la FI de la emisora: ponla en Mi Estación → RTL-SDR"; return; }
        alReves = fi != null && fi.alReves();
        dial = emisora = hz;
        this.modo = modo;
        this.ajuste = ajuste;
        suena = sonido(modo, hz);
        Lineas l = new Lineas(puntos, ancho, () -> LibroGuardiaUI.PanelCascada.vistaHz, sale);
        Anchas la = new Anchas(puntos, ancho, () -> LibroGuardiaUI.PanelCascada.vistaHz, sale);
        EscuchaRtl[] x = {null};
        x[0] = mia = EscuchaRtl.propia(EscuchaRtl.CASCADA, sitio(), suena, new EscuchaRtl.Senal() {
            @Override public void iq(float[] iq, int n) {
                if (alReves) for (int i = 1; i < 2 * n; i += 2) iq[i] = -iq[i];      // la FI sale al revés: se le da la vuelta
                if (ancho.getAsDouble() <= Anchas.DESDE) l.muestras(iq, n);
            }
            @Override public void ancha(float[] i, float[] q, int desde, int n, int muestras, double corrido) {      // 2.75
                if (muestras > ReceptorRtl.CAPTURA && ancho.getAsDouble() > Anchas.DESDE) la.muestras(i, q, desde, n, muestras, corrido, alReves);
            }
        }, () -> { if (x[0] != null && !x[0].activa() && x[0] == mia) fallo = x[0].fin(); });
        mia.ancha(ancho.getAsDouble() > Anchas.DESDE);
        mia.audio.altavoz(oir());
    }
    /** 2.75: se ha acercado o alejado la cascada. */
    void otroAncho() { if (activa()) mia.ancha(ancho.getAsDouble() > Anchas.DESDE); }
    /** Devuelve si estaba en marcha. */
    boolean parar() {
        boolean estaba = activa();
        EscuchaRtl e = mia;
        mia = null;
        if (estaba && EscuchaRtl.actual() == e) EscuchaRtl.parar("");
        return estaba;
    }

    /**
     * La frecuencia y el modo que hay ahora en Bitácora. «raton»: se ha movido pinchando en la cascada o con el dial; en la FI, eso mueve el
     * RTL-SDR; escribir otra frecuencia o cambiar de banda es decir dónde está la emisora.
     */
    void poner(long hz, String modo, int ajuste, boolean raton) {
        if (!activa()) return;
        if (hz != dial || ajuste != this.ajuste) {
            if (hz != dial && fi != null && (!raton || Math.abs(hz - emisora) > CERCA)) emisora = hz;
            dial = hz;
            this.ajuste = ajuste;
            mia.baja(sitio());
        }
        String s = sonido(modo, hz);
        if (!s.equals(suena)) { suena = s; mia.otroModo(s); }
        this.modo = modo;
    }
    /** Dónde se pone el RTL-SDR para tener esa frecuencia en el centro. */
    private long sitio() {
        if (fi == null) return dial;
        long d = dial - emisora + ajuste;
        return fi.alReves() ? fi.hz() - d : fi.hz() + d;
    }
    /** Cómo se oye cada modo de Bitácora. 2.74: entre 87,5 y 108 MHz solo hay emisoras de radio, sea cual sea el modo. */
    private String sonido(String modo, long hz) {
        if (fi == null && AudioRtl.deRadio(hz)) return AudioRtl.RADIO;
        return switch (modo == null ? "" : modo.toUpperCase(java.util.Locale.ROOT)) {
            case "LSB", "USB", "AM", "FM" -> modo.toUpperCase(java.util.Locale.ROOT);
            case "CW" -> AudioRtl.CW;
            case "SSB" -> hz < 10_000_000 ? "LSB" : "USB";
            case "C4FM" -> "FM";
            default -> "USB";
        };
    }

    /** De la señal (ReceptorRtl.FS parejas I, Q por segundo) a líneas de cascada, con el mismo detalle y a la misma velocidad que las de la emisora. */
    static final class Lineas {
        private static final int N = LibroGuardiaUI.LectorRtlTcp.N;
        private static final int SALTO = (int) Math.round(ReceptorRtl.FS / (LibroGuardiaUI.LectorRtlTcp.MUESTREO / (double) LibroGuardiaUI.LectorRtlTcp.SALTO));
        private static final double HZ = ReceptorRtl.FS / (double) N;
        private final IntSupplier puntos;
        private final DoubleSupplier ancho, vista;
        private final Consumer<float[]> sale;
        private final float[] ci = new float[N], cq = new float[N], ventana = new float[N];
        private final double[] re = new double[N], im = new double[N], suma = new double[N];
        private int pos = 0, nuevas = 0, sumadas = 0;

        Lineas(IntSupplier puntos, DoubleSupplier ancho, DoubleSupplier vista, Consumer<float[]> sale) {
            this.puntos = puntos; this.ancho = ancho; this.vista = vista; this.sale = sale;
            for (int i = 0; i < N; i++) ventana[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / (N - 1)));
        }

        /** En el hilo del receptor. */
        void muestras(float[] iq, int n) {
            for (int i = 0; i < n; i++) {
                ci[pos] = iq[2 * i];
                cq[pos] = iq[2 * i + 1];
                if (++pos == N) pos = 0;
                if (++nuevas == SALTO) { nuevas = 0; linea(); }
            }
        }
        private void linea() {
            for (int i = 0, k = pos; i < N; i++) {
                re[i] = ci[k] * ventana[i];
                im[i] = cq[k] * ventana[i];
                if (++k == N) k = 0;
            }
            LibroGuardiaUI.LectorRtlTcp.fft(re, im);
            for (int i = 0; i < N; i++) suma[i] += re[i] * re[i] + im[i] * im[i];
            if (++sumadas < Math.max(1, LibroGuardiaUI.LectorRtlTcp.mediaCascada)) return;
            int w = Math.max(10, puntos.getAsInt());
            double a = ancho.getAsDouble(), v = vista.getAsDouble();
            float[] db = new float[w];
            for (int x = 0; x < w; x++) {
                int k0 = (int) Math.floor((-a / 2 + a * x / w + v) / HZ), k1 = (int) Math.ceil((-a / 2 + a * (x + 1) / w + v) / HZ);
                double maximo = 1e-20;
                for (int k = k0; k <= Math.max(k0, k1 - 1); k++) maximo = Math.max(maximo, suma[(k % N + N) % N]);
                db[x] = (float) (10 * Math.log10(maximo / sumadas));
            }
            java.util.Arrays.fill(suma, 0);
            sumadas = 0;
            sale.accept(db);
        }
    }

    /**
     * 2.75: lo mismo, viendo de una vez hasta 2 MHz: sale de todo lo que recoge el RTL-SDR, sin filtrar. Con tanto ancho cada punto son más de
     * mil hercios, así que basta con mirar trozos cortos; se juntan varios en cada línea para que el ruido salga liso.
     */
    static final class Anchas {
        /** A partir de este ancho se usa esta; por debajo, la otra, que tiene más detalle. */
        static final double DESDE = 200_000, TOPE = 2_000_000;
        private static final int N = 4096, TROZOS = 8;
        private static final double POR_SEGUNDO = LibroGuardiaUI.LectorRtlTcp.MUESTREO / (double) LibroGuardiaUI.LectorRtlTcp.SALTO;
        private final IntSupplier puntos;
        private final DoubleSupplier ancho, vista;
        private final Consumer<float[]> sale;
        private final float[] ventana = new float[N];
        private final double[] re = new double[N], im = new double[N], suma = new double[N];
        private int llenas = 0, trozos = 0;
        private long van = 0;

        Anchas(IntSupplier puntos, DoubleSupplier ancho, DoubleSupplier vista, Consumer<float[]> sale) {
            this.puntos = puntos; this.ancho = ancho; this.vista = vista; this.sale = sale;
            for (int i = 0; i < N; i++) ventana[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / (N - 1)));
        }

        /** En el hilo del receptor. «corrido»: a cuántos hercios del centro de la señal está la frecuencia elegida. */
        void muestras(float[] i, float[] q, int desde, int n, int fs, double corrido, boolean alReves) {
            long cada = Math.round(fs / POR_SEGUNDO * Math.max(1, LibroGuardiaUI.LectorRtlTcp.mediaCascada));
            for (int k = 0; k < n; ) {
                if (trozos == TROZOS) {      // ya hay bastante para esta línea: el resto se salta
                    long faltan = Math.min(cada - van, n - k);
                    if (faltan > 0) { van += faltan; k += (int) faltan; }
                } else {
                    int m = Math.min(N - llenas, n - k);
                    for (int j = 0; j < m; j++) {
                        re[llenas] = i[desde + k + j] * ventana[llenas];
                        im[llenas] = q[desde + k + j] * ventana[llenas];
                        llenas++;
                    }
                    k += m;
                    van += m;
                    if (llenas == N) {
                        llenas = 0;
                        LibroGuardiaUI.LectorRtlTcp.fft(re, im);
                        for (int j = 0; j < N; j++) suma[j] += re[j] * re[j] + im[j] * im[j];
                        trozos++;
                    }
                }
                if (van >= cada && trozos > 0) linea(fs, corrido, alReves);
            }
        }
        private void linea(int fs, double corrido, boolean alReves) {
            int w = Math.max(10, puntos.getAsInt());
            double a = ancho.getAsDouble(), v = vista.getAsDouble(), hz = fs / (double) N;
            float[] db = new float[w];
            for (int x = 0; x < w; x++) {
                double d0 = -a / 2 + a * x / w + v, d1 = d0 + a / w;
                if (alReves) { double t = -d0; d0 = -d1; d1 = t; }
                int k0 = (int) Math.floor((d0 + corrido) / hz), k1 = (int) Math.ceil((d1 + corrido) / hz);
                double maximo = 1e-20;
                for (int k = k0; k <= Math.max(k0, k1 - 1); k++) maximo = Math.max(maximo, suma[(k % N + N) % N]);
                db[x] = (float) (10 * Math.log10(maximo / trozos));
            }
            java.util.Arrays.fill(suma, 0);
            trozos = 0;
            van = 0;
            sale.accept(db);
        }
    }
}
