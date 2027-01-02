import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;

/**
 * 2.69: el RTL-SDR como receptor, sin emisora: para los satélites que solo se escuchan, las imágenes (SSTV) y las fotos del tiempo.
 * - Se lee con rtl_tcp.exe, el mismo que ya lleva el programa para la cascada, pero en otro puerto y con su propio proceso.
 * - Se sintoniza a un lado de la frecuencia (en el centro, el RTL-SDR siempre tiene un pico suyo) y se corre aquí, con cuentas: así se puede
 *   ir corrigiendo durante el pase sin que se note nada en la señal.
 * - La ganancia se pone sola: toda la que se pueda sin que las señales fuertes lo saturen.
 * - Da la señal (I y Q, una detrás de otra) a 288.000 muestras por segundo, con la frecuencia pedida en el centro.
 */
final class ReceptorRtl {
    static final int CAPTURA = 1_152_000, DIEZMADO = 4, FS = CAPTURA / DIEZMADO;
    private static final int FUERA = CAPTURA / 8, PUERTO = 1235, MUESTRAS = 18432;      // 16 ms de señal en cada vuelta
    /** Ganancias de los RTL-SDR de ahora (R820T y R828D), en décimas de dB. */
    private static final int[] GANANCIAS = {0, 9, 14, 27, 37, 77, 87, 125, 144, 157, 166, 197, 207, 229, 254, 280, 297, 328, 338, 364, 372, 386, 402, 421, 434, 439, 445, 480, 496};
    static final String C_PPM = "RTL_PPM", C_GANANCIA = "RTL_GANANCIA", C_BIAS = "RTL_BIAS";

    interface Oyente {
        /** «n» parejas I, Q. En el hilo del receptor. */
        void muestras(float[] iq, int n);
        /** «mal»: se ha parado y no sigue. */
        void estado(String texto, boolean mal);
        /** 2.72: todo lo que recoge de una vez (captura() muestras por segundo, «n» desde «desde»), con frecuencia() en el centro, a falta de corrido(): para buscar. */
        default void crudo(float[] i, float[] q, int desde, int n) { }
        /** 2.75: con abrirBytes, lo que manda el RTL-SDR sin tocar: «n» bytes, I y Q de 0 a 255. */
        default void bytes(byte[] b, int n) { }
        /** 2.76: aquí faltan «n» parejas, de las de captura(): el ordenador no daba abasto y se han tirado. */
        default void hueco(long n) { }
    }

    private static ReceptorRtl actual;
    private final Oyente oyente;
    private volatile boolean activo = true;
    private volatile double hz;
    private volatile long centro;
    private volatile Socket socket;
    private volatile Process proceso;
    private volatile OutputStream salida;
    private int sintonizador, cuantas = GANANCIAS.length, ganancia = 20, directo = 0;
    private volatile double nivel = 0, saturado = 0;

    /** Para el que hubiera y empieza en esa frecuencia. */
    static synchronized ReceptorRtl abrir(double hz, Oyente o) {
        cerrar();
        ReceptorRtl r = actual = new ReceptorRtl(hz, o);
        Thread h = new Thread(r::bucle, "RTL-SDR");
        h.setDaemon(true);
        h.start();
        return r;
    }
    static synchronized void cerrar() { if (actual != null) { actual.parar(); actual = null; } }
    static { Runtime.getRuntime().addShutdownHook(new Thread(ReceptorRtl::cerrar)); }

    /** 2.75: la señal tal como sale, sin filtrar ni correr nada: para los aviones, que van a golpes de una millonésima de segundo. */
    static synchronized ReceptorRtl abrirBytes(long hz, int muestras, Oyente o) {
        cerrar();
        ReceptorRtl r = actual = new ReceptorRtl(hz, o);
        r.sinTocar = muestras;
        r.centro = hz;
        Thread h = new Thread(r::bucle, "RTL-SDR");
        h.setDaemon(true);
        h.start();
        return r;
    }
    private int sinTocar = 0;

    private ReceptorRtl(double hz, Oyente o) { this.hz = hz; oyente = o; centro = Math.round(hz) + FUERA; }

    boolean activo() { return activo; }
    double frecuencia() { return hz; }
    /** Cambia de frecuencia. Si cae cerca (la corrección de un pase), solo con cuentas: no se corta la señal. */
    void frecuencia(double nueva) {
        synchronized (sitio) {
            hz = nueva;
            if (quieta()) {      // 2.79: si cae dentro de lo que ya se recoge, no se mueve nada
                if (Math.abs(nueva - centro) > ALCANCE || Math.abs(nueva - centro) < JUSTO) { centro = medioPara(nueva); cambiada = true; }
                else { pasos = pasosPara(nueva); return; }
                pasos = pasosPara(nueva);
            } else
            if (Math.abs(nueva + (sinTocar > 0 ? 0 : fuera()) - centro) <= (sinTocar > 0 ? 0 : 40_000)) return;
            if (!quieta()) {
                centro = Math.round(nueva) + (sinTocar > 0 ? 0 : fuera());
                cambiada = true;
            }
        }
        sintonizar();
    }
    private final Object sitio = new Object();
    /** 2.75: después de cambiar de frecuencia, lo que ya venía de camino es todavía de la de antes: en un ordenador justo, hasta medio segundo. */
    private volatile boolean cambiada = false;
    private volatile long viejas = 0;
    boolean alDia() { return !cambiada && viejas <= 0; }

    // ---- 2.75: recoger el doble de ancho (2,3 MHz de una vez), para la cascada que enseña muchas frecuencias. Gasta más: solo mientras se ve así.
    private volatile boolean quiereAncha = false, ancha = false;
    void ancha(boolean si) { quiereAncha = si; }
    int captura() { return ancha ? 2 * CAPTURA : CAPTURA; }
    private int fuera() { return ancha ? pasos * PASO : FUERA; }

    // ---- 2.79: viendo todo lo que recoge (2,3 MHz), el RTL-SDR se queda quieto y la frecuencia que se oye se mueve dentro, sin cortar el sonido.
    private static final int PASO = FUERA / 2, VUELTA = 2 * CAPTURA / PASO;
    /** Hasta dónde se puede oír a cada lado del centro: un poco antes del borde, donde el filtro del RTL-SDR ya quita señal. */
    static final int ALCANCE = 1_100_000;
    private volatile long quietaDe = 0, quietaA = 0;
    /** Cuánto se corre la señal, en pasos de 72 kHz; 1 = como siempre. */
    private volatile int pasos = 1;
    private boolean quieta() { return ancha && quietaA > 0; }
    /** Entre qué frecuencias moverse (lo que se recoge no se sale de ahí); 0 = como siempre, siguiendo a la frecuencia. */
    void quieta(long de, long a) {
        synchronized (sitio) {
            quietaDe = de;
            quietaA = a;
            if (a == 0) pasos = 1;
        }
    }
    private long medioPara(double f) { return medioPara(Math.round(f), f); }
    /** Lo más cerca posible de «medio», sin salirse de la banda ni dejar lo que se oye justo en el centro: ahí el RTL-SDR tiene su raya, y al quitarla se iría la portadora. */
    private long medioPara(long medio, double f) {
        long m = Math.max(quietaDe + ALCANCE, Math.min(quietaA - ALCANCE, medio));
        if (Math.abs(m - f) >= JUSTO) return m;
        m = Math.round(f) + PASO;
        return m <= quietaA - ALCANCE ? m : Math.round(f) - PASO;
    }
    private static final int JUSTO = 20_000;
    private int pasosPara(double f) { return (int) Math.round((centro - f) / PASO); }
    /** La frecuencia del centro de lo que se recoge; 0 = no está quieta. */
    long medio() { return quieta() ? centro : 0; }
    /** Recoger en otro sitio, oyendo «f», que tiene que caer dentro. */
    void mover(long medio, double f) {
        synchronized (sitio) {
            hz = f;
            if (!quieta()) return;
            centro = medioPara(medio, f);
            pasos = pasosPara(f);
            cambiada = true;
        }
        sintonizar();
    }
    /** En la vuelta que se está mirando: a cuánto del centro está lo que se oye y cuánto se ha corrido la señal. */
    private double corridoAhora = 0;
    private int fueraAhora = 0;
    int fueraAhora() { return fueraAhora; }
    /** Lo que le falta a lo recogido (crudo) para tener justo en el centro la frecuencia pedida. */
    double corrido() { return Thread.currentThread() == hilo ? corridoAhora : hz - (centro - fuera()); }
    private volatile Thread hilo;
    /** Lo que ya venía de camino está a la velocidad de antes: se tira (unas dos décimas de segundo). */
    private static final int DE_CAMINO = 2 * 262_144;
    private void cambiarAncho(DataInputStream in) throws IOException {
        synchronized (sitio) {
            ancha = quiereAncha;
            pasos = 1;
            if (quieta()) { centro = medioPara(hz); pasos = pasosPara(hz); } else centro = Math.round(hz) + fuera();
        }
        orden(0x02, captura());
        sintonizar();
        vaciar(in);
        in.skipNBytes(DE_CAMINO);
        cambiada = false;
        viejas = 0;
    }
    /** Al cambiar de frecuencia, tirar lo que quede de la de antes: para RADIO, donde se salta de una emisora a otra. */
    volatile boolean alMomento = false;
    /** Tira todo lo que esté esperando: lo que llega después es ya de ahora mismo. */
    private long vaciar(DataInputStream in) throws IOException {
        long tope = System.nanoTime() + 1_500_000_000L, tiradas = 0;
        for (int seguidas = 0; seguidas < 3 && activo && System.nanoTime() < tope; ) {
            int v = in.available();
            if (v > 60_000) { in.skipNBytes(v - v % 2); tiradas += v / 2; seguidas = 0; } else seguidas++;
            try { Thread.sleep(3); } catch (InterruptedException e) { return tiradas; }
        }
        return tiradas;
    }
    /** De 0 a 1: lo llena que va la entrada del RTL-SDR. */
    double nivel() { return nivel; }
    double gananciaDb() { return sintonizador == 5 || sintonizador == 6 ? GANANCIAS[Math.min(ganancia, GANANCIAS.length - 1)] / 10.0 : ganancia; }

    void parar() {
        Process p;
        synchronized (this) { activo = false; p = proceso; proceso = null; }      // si estaba arrancando, que no se quede un rtl_tcp suelto
        try { if (socket != null) socket.close(); } catch (Exception ignored) { }
        if (p != null) {
            p.destroy();
            try { if (!p.waitFor(2, TimeUnit.SECONDS)) p.destroyForcibly(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    }

    private void orden(int cual, long valor) {
        OutputStream o = salida;
        if (o == null) return;
        try {
            synchronized (o) { o.write(new byte[]{(byte) cual, (byte) (valor >>> 24), (byte) (valor >>> 16), (byte) (valor >>> 8), (byte) valor}); o.flush(); }
        } catch (IOException seHaIdo) { }
    }
    private void sintonizar() {
        // por debajo de 24 MHz, los que no son el V4 solo oyen metiendo la antena directamente (la rama Q)
        int d = sintonizador != 6 && centro < 24_000_000 ? 2 : 0;
        boolean cambia = d != directo;
        if (cambia) orden(0x09, directo = d);
        orden(0x01, centro);
        if (cambia) { orden(0x03, 1); ponerGanancia(); }      // al pasar de una manera a la otra, el RTL-SDR se olvida de la ganancia
    }
    private void ponerGanancia() { if (sintonizador == 5 || sintonizador == 6) orden(0x04, GANANCIAS[ganancia]); else orden(0x0d, ganancia); }

    /** Solo para las pruebas: la dirección de un rtl_tcp de mentira. */
    private static final String PRUEBA = "b26.rtl";
    private static String[] donde() { String p = System.getProperty(PRUEBA, ""); return p.isEmpty() ? new String[]{"127.0.0.1", "" + PUERTO} : p.split(":"); }
    private Socket conectar(int intentos) {
        String[] d = donde();
        for (int i = 0; i < intentos && activo; i++) {
            try {
                Socket s = new Socket();
                s.setReceiveBufferSize(1 << 20);
                s.connect(new InetSocketAddress(d[0], Integer.parseInt(d[1])), 800);
                return s;
            } catch (IOException e) {
                if (proceso != null && !proceso.isAlive()) return null;
                try { Thread.sleep(300); } catch (InterruptedException x) { return null; }
            }
        }
        return null;
    }
    /** 2.72: el aviso cuando Windows no tiene puesto el driver del RTL-SDR (el error -12 de libusb). */
    static final String SIN_DRIVER = "A Windows le falta el driver del RTL-SDR";
    private static String porQue(String t) {
        return t.contains("no supported devices") ? "No encuentro el RTL-SDR: ¿está enchufado?"
                : t.contains("usb_open error -12") ? SIN_DRIVER
                : t.contains("usb_claim_interface") || t.contains("usb_open error") || t.contains("busy") ? "El RTL-SDR lo está usando otro programa: ciérralo y vuelve a probar" : "No se ha podido abrir el RTL-SDR";
    }
    private void mal(String t) { if (activo) { activo = false; System.out.println("[RTL-SDR] " + t); oyente.estado(t, true); } }

    private void bucle() {
        File registro = null;
        try {
            oyente.estado("Conectando con el RTL-SDR…", false);
            boolean prueba = !System.getProperty(PRUEBA, "").isEmpty();
            File exe = prueba ? null : LibroGuardiaUI.LectorRtlTcp.buscarRtlTcp();
            if (exe == null && !prueba) { mal("No encuentro rtl_tcp.exe: tiene que estar en la carpeta rtl-sdr, junto a Bitacora 26.exe"); return; }
            Socket s = null;
            String t = "";
            for (int vez = 0; vez < 4 && activo && s == null; vez++) {      // recién cerrado (la cascada, el satélite de antes), el RTL-SDR tarda un poco en soltarse
                if (vez > 0) {
                    boolean ocupado = !t.contains("usb_open error -12") && (t.contains("usb_claim_interface") || t.contains("usb_open error") || t.contains("busy"));
                    if (!ocupado) break;
                    Thread.sleep(1000);
                }
                if (!prueba) {
                    if (registro == null) registro = File.createTempFile("rtl_tcp", ".txt");
                    ProcessBuilder pb = new ProcessBuilder(exe.getAbsolutePath(), "-a", "127.0.0.1", "-p", "" + PUERTO, "-s", "" + (sinTocar > 0 ? sinTocar : CAPTURA), "-f", "" + centro);
                    pb.directory(exe.getParentFile());
                    pb.redirectErrorStream(true);
                    pb.redirectOutput(registro);
                    synchronized (this) { if (!activo) return; proceso = pb.start(); }
                }
                s = socket = conectar(25);
                if (s == null && !prueba) try { t = Files.readString(registro.toPath(), StandardCharsets.ISO_8859_1).toLowerCase(); } catch (IOException sinRegistro) { t = ""; }
            }
            if (s == null) {
                mal(porQue(t));
                return;
            }
            s.setSoTimeout(6000);
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream(), 1 << 17));
            byte[] cab = new byte[12];
            in.readFully(cab);      // «RTL0», qué sintonizador lleva y cuántas ganancias tiene
            sintonizador = cab[7];
            if (cab[11] > 0 && sintonizador != 5 && sintonizador != 6) cuantas = cab[11];
            salida = s.getOutputStream();
            orden(0x02, sinTocar > 0 ? sinTocar : CAPTURA);
            sintonizar();
            orden(0x03, 1);
            orden(0x08, 0);
            ajustar();
            oyente.estado("", false);
            if (sinTocar > 0) recibirBytes(in); else recibir(in);
        } catch (SocketTimeoutException e) {
            mal("El RTL-SDR ha dejado de mandar señal: desenchúfalo y vuelve a enchufarlo");
        } catch (IOException e) {
            mal("Se ha perdido la conexión con el RTL-SDR");
        } catch (Exception e) {
            mal("Error del RTL-SDR: " + e);
        } finally {
            if (activo) mal("Se ha parado el RTL-SDR");
            parar();
            if (registro != null) registro.delete();
        }
    }

    static int[] ganancias() { return GANANCIAS.clone(); }
    private volatile boolean sola = true;
    private int ppmPuesto = 0;
    private boolean biasPuesto = false;
    /** Lo que se ha elegido en los ajustes. */
    void ajustar() {
        int fija = LibroGuardiaUI.ConfigApp.getInt(C_GANANCIA, -1), ppm = LibroGuardiaUI.ConfigApp.getInt(C_PPM, LibroGuardiaUI.ConfigApp.getInt("CASCADA_PPM", 0));
        boolean bias = "SI".equals(LibroGuardiaUI.ConfigApp.get(C_BIAS, "NO"));
        if (ppm != ppmPuesto) { orden(0x05, ppm); ppmPuesto = ppm; }
        if (bias != biasPuesto) { orden(0x0e, bias ? 1 : 0); biasPuesto = bias; }
        sola = fija < 0;
        ganancia = Math.min(cuantas - 1, fija >= 0 ? fija : sinTocar > 0 ? cuantas - 1 : cuantas * 3 / 4);      // 2.75: los aviones mandan flojito y muy corto: toda la que haya
        ponerGanancia();
    }

    /** 2.75: tal como llega. La ganancia solo baja si el ruido o las antenas de móvil de al lado lo llenan. */
    private void recibirBytes(DataInputStream in) throws IOException {
        byte[] b = new byte[1 << 16];
        long cuadrados = 0;
        int van = 0;
        while (activo) {
            in.readFully(b);
            for (int i = 0; i < b.length; i += 16) { int a = (b[i] & 0xFF) * 2 - 255; cuadrados += (long) a * a; }
            oyente.bytes(b, b.length);
            if (++van < 64) continue;      // cada segundo, poco más o menos
            nivel = Math.sqrt(cuadrados / (64.0 * b.length / 16)) / 255;
            cuadrados = 0;
            van = 0;
            if (sola && nivel > 0.30 && ganancia > cuantas / 2) { ganancia -= 2; ponerGanancia(); }
        }
    }

    private void recibir(DataInputStream in) throws IOException {
        int cap = 0, D = 0, T = 0, N = 0, P = 0;
        float[] h = null, xi = null, xq = null, y = null, c = null, s = null;
        byte[] b = null;
        double fase = 0, fi = 0, fq = 0;
        long vueltas = 0, desde = 0, ensanchado = 0;
        int corre = 0;
        hilo = Thread.currentThread();
        while (activo) {
            if (quiereAncha != ancha) cambiarAncho(in);
            if (cap != captura()) {      // la primera vez y al cambiar de ancho
                cap = captura();
                ensanchado = vueltas;
                D = cap / FS;
                T = 8 * D;
                N = MUESTRAS / DIEZMADO * D;
                P = ancha ? VUELTA : cap / FUERA;
                corre = 0;
                h = pasoBajo(T, 125_000.0 / cap);
                xi = new float[T + N];
                xq = new float[T + N];
                y = new float[2 * N / D];
                b = new byte[2 * N];
                c = new float[P];
                s = new float[P];
            }
            if (cambiada) { cambiada = false; if (alMomento) vaciar(in); viejas = in.available() + DE_CAMINO; }
            else if (ancha && in.available() > 700_000) oyente.hueco(vaciar(in));      // el ordenador no da abasto: se tira lo viejo, para oír y ver lo de ahora
            in.readFully(b);
            if (viejas > 0) viejas -= b.length;
            synchronized (sitio) { fueraAhora = fuera(); corridoAhora = hz - (centro - fueraAhora); }      // 2.79: los dos a la vez
            int v = ancha ? fueraAhora / PASO : 1;
            if (v != corre || vueltas == 0 || ensanchado == vueltas) {      // 2.79: antes era siempre el mismo
                corre = v;
                for (int k = 0; k < P; k++) { double t = 2 * Math.PI * ((long) v * k % P) / P; c[k] = (float) (Math.cos(t) / 127.5); s[k] = (float) (Math.sin(t) / 127.5); }
            }
            // correr un poco hacia arriba: lo que estaba FUERA por debajo pasa al centro
            long cuadrados = 0, si = 0, sq = 0;
            int topes = 0;
            float qi = ancha ? (float) fi : 0, qq = ancha ? (float) fq : 0;      // viéndolo ancho, sin la raya que tiene siempre el RTL-SDR en su centro
            for (int i = 0, k = 0; i < N; i++) {
                int a = (b[2 * i] & 0xFF) * 2 - 255, q = (b[2 * i + 1] & 0xFF) * 2 - 255;
                cuadrados += a * a + q * q;
                si += a;
                sq += q;
                if (a == 255 || a == -255 || q == 255 || q == -255) topes++;
                xi[T + i] = ((a - qi) * c[k] - (q - qq) * s[k]) * 0.5f;
                xq[T + i] = ((a - qi) * s[k] + (q - qq) * c[k]) * 0.5f;
                if (++k == P) k = 0;
            }
            double pr = Math.max(0.01, 1.0 / (vueltas - ensanchado + 1));      // al principio, deprisa; después, casi quieto, para no comerse nada de la señal
            fi += ((double) si / N - fi) * pr;
            fq += ((double) sq / N - fq) * pr;
            nivel = Math.sqrt(cuadrados / (2.0 * N)) / 255;
            oyente.crudo(xi, xq, T, N);
            saturado = topes / (double) N;
            // filtrar, quedarse con una de cada cuatro (u ocho) y poner en el centro la frecuencia de ahora
            double paso = -2 * Math.PI * corrido() / FS, cr = Math.cos(paso), ci = Math.sin(paso), r = Math.cos(fase), g = Math.sin(fase);
            int n = N / D;
            for (int m = 0; m < n; m++) {
                float a = 0, q = 0;
                int p = m * D + 1;
                for (int k = 0; k < T; k++) { a += h[k] * xi[p + k]; q += h[k] * xq[p + k]; }
                y[2 * m] = (float) (a * r - q * g);
                y[2 * m + 1] = (float) (a * g + q * r);
                double t = r * cr - g * ci;
                g = r * ci + g * cr;
                r = t;
            }
            fase = Math.IEEEremainder(fase + paso * n, 2 * Math.PI);
            System.arraycopy(xi, N, xi, 0, T);
            System.arraycopy(xq, N, xq, 0, T);
            oyente.muestras(y, n);
            // la ganancia: baja enseguida si se satura y sube despacio si va muy vacío
            if (++vueltas < desde || !sola) continue;      // «vueltas» sube siempre
            if ((saturado > 0.002 || nivel > 0.33) && ganancia > 0) { ganancia = Math.max(0, ganancia - 2); ponerGanancia(); desde = vueltas + 12; }
            else if (saturado < 0.0001 && nivel < 0.10 && ganancia < cuantas - 1) { ganancia++; ponerGanancia(); desde = vueltas + (vueltas < 600 ? 12 : 120); }
        }
    }

    /** Filtro paso bajo; «corte», en partes de la velocidad de muestreo. */
    static float[] pasoBajo(int n, double corte) {
        float[] h = new float[n];
        double suma = 0;
        for (int k = 0; k < n; k++) {
            double m = k - (n - 1) / 2.0, v = (m == 0 ? 2 * corte : Math.sin(2 * Math.PI * corte * m) / (Math.PI * m)) * (0.54 - 0.46 * Math.cos(2 * Math.PI * k / (n - 1)));
            h[k] = (float) v;
            suma += v;
        }
        for (int k = 0; k < n; k++) h[k] /= (float) suma;
        return h;
    }
}
