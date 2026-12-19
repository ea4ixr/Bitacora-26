import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 2.27: conexión POR RED (WiFi o cable) con las emisoras que hablan el «idioma de red» de Icom:
 * Icom IC-705, IC-7610, IC-9700, IC-7760, IC-7851, IC-905, IC-7300MK2… y la Xiegu X6100 (su WFSERVER).
 *
 * Hecho siguiendo el código de wfview (GPL v3, como Bitácora 26: src/radio/icomudpbase.cpp, icomudphandler.cpp,
 * icomudpcivdata.cpp e include/packettypes.h). Por UDP hay tres «flujos» con la emisora:
 *   - CONTROL (puerto 50001 de fábrica): ¿estás ahí? / aquí estoy / ¿lista? → entrar (usuario y contraseña, codificados)
 *     → ficha (token) → qué emisora hay → pedir los flujos de CI-V y de audio → la emisora dice sus puertos.
 *   - CI-V (puerto que da la emisora, normalmente 50002): las mismas tramas FE FE … FD que por el cable USB.
 *   - AUDIO (normalmente 50003): se abre (la emisora lo pide), pero de momento el sonido no se usa.
 * Todos mandan «ping» cada 500 ms y contestan los de la emisora; los paquetes con número se guardan por si la emisora
 * pide que se repitan. Para el resto de Bitácora 26 es como un puerto COM: escribir bytes CI-V y recibirlos.
 * La X6100 se entra con usuario y contraseña vacíos.
 */
final class IcomRed extends PuertoSerie {

    static final int PUERTO_DE_FABRICA = 50001;

    private static final int PING_MS = 500, IDLE_MS = 100, AYT_MS = 500, TOKEN_MS = 60000;

    private final InetAddress ip;
    private final String usuario, clave;
    private final String miNombre = "Bitacora26";
    private final Flujo control, civ, audio;
    private final ScheduledExecutorService reloj = Executors.newScheduledThreadPool(1, r -> {
        Thread t = new Thread(r, "IcomRed-reloj");
        t.setDaemon(true);
        return t;
    });
    private volatile boolean cerrado = false;
    private volatile String error = null;
    private volatile boolean civAbierto = false, autenticado = false, flujoPedido = false;
    private volatile String estado = "Buscando la emisora…";
    private Consumer<String> avance = s -> { };

    // Datos de la sesión
    private int authSeq = 0x30;
    private short tokPeticion;
    private int token;
    private byte[] ficha = null;          // guid (16) o, si commoncap = 0x8010, mac (6)
    private boolean conMac = false;
    private String nombreEmisora = "";
    private volatile long ultimoCivMs = 0;
    private int civSeqB = 0;

    private IcomRed(InetAddress ip, int puerto, String usuario, String clave) throws IOException {
        super(true);
        this.ip = ip;
        this.usuario = usuario == null ? "" : usuario;
        this.clave = clave == null ? "" : clave;
        control = new Flujo("control", puerto);
        civ = new Flujo("civ", 0);
        audio = new Flujo("audio", 0);
    }

    /**
     * Se conecta con la emisora y espera (hasta 15 s) a que el flujo de CI-V esté abierto.
     * Lanza una excepción con el motivo, en palabras sencillas, si no se puede.
     */
    static IcomRed conectar(String direccion, int puerto, String usuario, String clave, Consumer<String> avance) throws Exception {
        if (direccion == null || direccion.isBlank()) throw new Exception("falta la dirección IP de la emisora");
        InetAddress ip;
        try { ip = InetAddress.getByName(direccion.trim()); } catch (Exception e) { throw new Exception("la dirección «" + direccion + "» no es válida"); }
        IcomRed r = new IcomRed(ip, puerto <= 0 ? PUERTO_DE_FABRICA : puerto, usuario, clave);
        if (avance != null) r.avance = avance;
        r.arrancar();
        long fin = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < fin && r.error == null && !r.civAbierto) Thread.sleep(50);
        if (r.error != null || !r.civAbierto) {
            String motivo = r.error != null ? r.error
                    : r.control.remoto == 0 ? "la emisora no contesta en " + direccion + ":" + (puerto <= 0 ? PUERTO_DE_FABRICA : puerto)
                    + " (¿está encendida, en la misma red y con la conexión por red activada? En la X6100: SYSTEM SETTING → WFSERVER → START)"
                    : !r.autenticado ? "la emisora no ha dejado entrar (" + r.estado + ")"
                    : "la emisora no abre el CI-V por la red (" + r.estado + ")";
            r.close();
            throw new Exception(motivo);
        }
        ControlEmisora.registroCat("Red: conectado con " + (r.nombreEmisora.isBlank() ? "la emisora" : r.nombreEmisora) + " en " + direccion);
        return r;
    }

    private void paso(String s) {
        estado = s;
        try { avance.accept(s); } catch (Throwable ignored) { }
        ControlEmisora.registroCat("Red: " + s);
    }

    private void arrancar() {
        control.arrancar();
        // CONTROL: «¿estás ahí?» cada 500 ms hasta que conteste
        reloj.scheduleAtFixedRate(() -> { if (control.remoto == 0 && !cerrado) control.enviarControl(false, 0x03, 0); }, 0, AYT_MS, TimeUnit.MILLISECONDS);
        reloj.scheduleAtFixedRate(() -> { if (!cerrado) for (Flujo f : new Flujo[]{control, civ, audio}) if (f.conPing) f.enviarPing(); }, PING_MS, PING_MS, TimeUnit.MILLISECONDS);
        reloj.scheduleAtFixedRate(() -> {
            if (cerrado) return;
            long ahora = System.currentTimeMillis();
            for (Flujo f : new Flujo[]{control, civ}) if (f.conIdle && ahora - f.ultimoEnvioMs >= IDLE_MS) f.enviarControl(true, 0x00, 0);
        }, IDLE_MS, IDLE_MS, TimeUnit.MILLISECONDS);
        reloj.scheduleAtFixedRate(() -> { if (autenticado && !cerrado) enviarToken(0x05); }, TOKEN_MS, TOKEN_MS, TimeUnit.MILLISECONDS);
        // CI-V: si no llega nada en 2 s, se vuelve a pedir que lo abra
        reloj.scheduleAtFixedRate(() -> {
            if (cerrado || !civ.activo || civ.remoto == 0) return;
            if (System.currentTimeMillis() - ultimoCivMs > 2000) enviarAbrirCerrar(false);
        }, 1000, 500, TimeUnit.MILLISECONDS);
        // CI-V y AUDIO: «¿estás ahí?» hasta que contesten (cuando la emisora ya ha dado sus puertos)
        reloj.scheduleAtFixedRate(() -> {
            if (cerrado) return;
            for (Flujo f : new Flujo[]{civ, audio}) if (f.activo && f.remoto == 0) f.enviarControl(false, 0x03, 0);
        }, 0, AYT_MS, TimeUnit.MILLISECONDS);
    }

    // ------------------------------------------------------------------ lo que llega por cada flujo
    private void recibido(Flujo f, byte[] r, int n) {
        if (n < 0x10) return;
        ByteBuffer b = ByteBuffer.wrap(r, 0, n).order(ByteOrder.LITTLE_ENDIAN);
        int tipo = b.getShort(4) & 0xFFFF;
        // ---- lo de los tres flujos (como icomUdpBase)
        if (n == 0x10) {
            if (tipo == 0x01) f.repetir(b.getShort(6) & 0xFFFF);           // la emisora pide que repitamos un paquete
            if (tipo == 0x04 && f.remoto == 0) {                            // «aquí estoy»
                f.remoto = b.getInt(8);
                f.enviarControl(false, 0x06, 1);                            // «¿estás lista?»
                f.conPing = true;
                if (f != audio) f.conIdle = true;
                if (f == control) paso("La emisora contesta: entrando…");
            }
        } else if (n == 0x15 && tipo == 0x07) {                             // ping
            if (r[0x10] == 0x00) f.contestarPing(b.getShort(6), b.getInt(0x11));
        } else if (tipo == 0x01) {                                           // lista de paquetes que repetir
            for (int i = 0x10; i + 1 < n; i += 2) f.repetir(b.getShort(i) & 0xFFFF);
        }
        if (f == control) recibidoControl(b, r, n, tipo);
        else if (f == civ) recibidoCiv(b, r, n, tipo);
    }

    private void recibidoControl(ByteBuffer b, byte[] r, int n, int tipo) {
        if (n == 0x10 && tipo == 0x06) { enviarEntrar(); return; }          // lista: se entra con usuario y contraseña
        if (tipo == 0x01) return;
        switch (n) {
            case 0x60 -> {                                                   // respuesta a entrar
                int err = b.getInt(0x30);
                if (err == 0xFEFFFFFF) { error = "el usuario o la contraseña no son los de la emisora (mira su menú de red)"; return; }
                if (!autenticado && b.getShort(0x1A) == tokPeticion) {
                    token = b.getInt(0x1C);
                    autenticado = true;
                    paso("Dentro de la emisora");
                    enviarToken(0x02);
                }
            }
            case 0x40 -> {                                                   // respuesta a la ficha (token)
                if ((r[0x15] & 0xFF) == 0x05 && (r[0x14] & 0xFF) == 0x02) {
                    int resp = b.getInt(0x30);
                    if (resp == 0 && !flujoPedido && ficha != null) pedirFlujos();
                    else if (resp == 0xFFFFFFFF) { flujoPedido = false; if (ficha != null) pedirFlujos(); }
                }
            }
            case 0x50 -> {                                                   // estado: los puertos de CI-V y audio
                int err = b.getInt(0x30);
                int civPuerto = ((r[0x42] & 0xFF) << 8) | (r[0x43] & 0xFF), audioPuerto = ((r[0x46] & 0xFF) << 8) | (r[0x47] & 0xFF);
                if (err == 0xFFFFFFFF && !civ.activo) { error = "la emisora ha rechazado la conexión (prueba a apagarla y encenderla)"; return; }
                if (err == 0 && r[0x40] == 0x01) { paso("La emisora ha cortado la conexión"); if (civAbierto) close(); return; }
                if (err != 0 || civPuerto == 0) { paso("La emisora no da sus puertos todavía; se vuelve a pedir"); flujoPedido = false; return; }
                if (!civ.activo) {
                    paso("Abriendo el CI-V por la red (puerto " + civPuerto + ")…");
                    civ.destino(civPuerto);
                    if (audioPuerto != 0) audio.destino(audioPuerto);
                }
            }
            case 0x90 -> {                                                   // información de la conexión
                int ocupada = b.getInt(0x60);
                String ordenador = texto(r, 0x64, 16);
                if (ficha != null && !flujoPedido) {
                    if (ocupada != 0 && b.getInt(0x84) != 0 && !ordenador.isBlank() && !ordenador.equals(miNombre)) {
                        error = "la emisora la está usando otro ordenador («" + ordenador + "»): ciérralo allí y vuelve a probar";
                        return;
                    }
                    pedirFlujos();
                }
            }
            default -> {
                if (n > 0x42 && (n - 0x42) % 0x66 == 0) {                    // qué emisoras hay (se usa la primera)
                    int o = 0x42;
                    int comun = (r[o + 7] & 0xFF) | ((r[o + 8] & 0xFF) << 8);
                    conMac = comun == 0x8010;
                    ficha = new byte[16];
                    System.arraycopy(r, o, ficha, 0, 16);
                    nombreEmisora = texto(r, o + 0x10, 32);
                    paso("Emisora encontrada: " + nombreEmisora + String.format(" (CI-V %02Xh)", r[o + 0x52] & 0xFF));
                }
            }
        }
    }

    private void recibidoCiv(ByteBuffer b, byte[] r, int n, int tipo) {
        if (n == 0x10 && tipo == 0x06) {                                     // CI-V lista: se abre
            enviarAbrirCerrar(false);
            civAbierto = true;
            paso("CI-V abierto por la red");
            return;
        }
        if (n > 0x15 && tipo != 0x01) {
            int largo = b.getShort(0x11) & 0xFFFF;
            if (largo + 0x15 != n) return;
            ultimoCivMs = System.currentTimeMillis();
            byte[] d = new byte[largo];
            System.arraycopy(r, 0x15, d, 0, largo);
            entregar(d);                                                     // las tramas FE FE … FD, como por el cable
        }
    }

    // ------------------------------------------------------------------ paquetes del control
    private ByteBuffer paquete(Flujo f, int largo) {
        ByteBuffer p = ByteBuffer.allocate(largo).order(ByteOrder.LITTLE_ENDIAN);
        p.putInt(0, largo);
        p.putInt(8, f.mio);
        p.putInt(0x0C, f.remoto);
        return p;
    }

    private synchronized void enviarEntrar() {
        if (autenticado) return;
        tokPeticion = (short) (new java.util.Random().nextInt(0xFFFF));
        ByteBuffer p = paquete(control, 0x80);
        p.order(ByteOrder.BIG_ENDIAN).putInt(0x10, 0x80 - 0x10).order(ByteOrder.LITTLE_ENDIAN);
        p.put(0x14, (byte) 0x01);
        p.put(0x15, (byte) 0x00);
        p.order(ByteOrder.BIG_ENDIAN).putShort(0x16, (short) authSeq++).order(ByteOrder.LITTLE_ENDIAN);
        p.putShort(0x1A, tokPeticion);
        poner(p, 0x40, codificar(usuario), 16);
        poner(p, 0x50, codificar(clave), 16);
        poner(p, 0x60, miNombre.getBytes(StandardCharsets.US_ASCII), 16);
        paso("Entrando en la emisora" + (usuario.isBlank() ? " (sin usuario)" : " como «" + usuario + "»") + "…");
        control.enviarConNumero(p.array());
    }

    private synchronized void enviarToken(int tipo) {
        ByteBuffer p = paquete(control, 0x40);
        p.order(ByteOrder.BIG_ENDIAN).putInt(0x10, 0x40 - 0x10).order(ByteOrder.LITTLE_ENDIAN);
        p.put(0x14, (byte) 0x01);
        p.put(0x15, (byte) tipo);
        p.order(ByteOrder.BIG_ENDIAN).putShort(0x16, (short) authSeq++).order(ByteOrder.LITTLE_ENDIAN);
        p.putShort(0x1A, tokPeticion);
        p.putInt(0x1C, token);
        p.order(ByteOrder.BIG_ENDIAN).putShort(0x24, (short) 0x0798).order(ByteOrder.LITTLE_ENDIAN);
        control.enviarConNumero(p.array());
    }

    /** Pide los flujos de CI-V y de audio (con los puertos de este ordenador donde se esperan). */
    private synchronized void pedirFlujos() {
        if (flujoPedido || !autenticado || ficha == null) return;
        flujoPedido = true;
        ByteBuffer p = paquete(control, 0x90);
        p.order(ByteOrder.BIG_ENDIAN).putInt(0x10, 0x90 - 0x10).order(ByteOrder.LITTLE_ENDIAN);
        p.put(0x14, (byte) 0x01);
        p.put(0x15, (byte) 0x03);
        p.order(ByteOrder.BIG_ENDIAN).putShort(0x16, (short) authSeq++).order(ByteOrder.LITTLE_ENDIAN);
        p.putShort(0x1A, tokPeticion);
        p.putInt(0x1C, token);
        if (conMac) {
            p.putShort(0x27, (short) 0x8010);
            for (int i = 0; i < 6; i++) p.put(0x2A + i, ficha[0x0A + i]);
        } else {
            for (int i = 0; i < 16; i++) p.put(0x20 + i, ficha[i]);
        }
        poner(p, 0x40, nombreEmisora.getBytes(StandardCharsets.US_ASCII), 32);
        poner(p, 0x60, codificar(usuario), 16);
        p.put(0x70, (byte) 1);       // recibir audio (lo pide la emisora; de momento no se usa)
        p.put(0x71, (byte) 0);       // sin audio de transmisión
        p.put(0x72, (byte) 0x01);    // µ-law 8 bits, mono: lo que menos ocupa
        p.put(0x73, (byte) 0);
        p.order(ByteOrder.BIG_ENDIAN);
        p.putInt(0x74, 8000);
        p.putInt(0x78, 0);
        p.putInt(0x7C, civ.puertoLocal());
        p.putInt(0x80, audio.puertoLocal());
        p.putInt(0x84, 150);
        p.order(ByteOrder.LITTLE_ENDIAN);
        p.put(0x88, (byte) 1);
        paso("Pidiendo el CI-V a " + (nombreEmisora.isBlank() ? "la emisora" : nombreEmisora) + "…");
        control.enviarConNumero(p.array());
    }

    private synchronized void enviarAbrirCerrar(boolean cerrar) {
        ByteBuffer p = paquete(civ, 0x16);
        p.putShort(0x10, (short) 0x01C0);
        p.order(ByteOrder.BIG_ENDIAN).putShort(0x13, (short) civSeqB++).order(ByteOrder.LITTLE_ENDIAN);
        p.put(0x15, (byte) (cerrar ? 0x00 : 0x04));
        civ.enviarConNumero(p.array());
    }

    // ------------------------------------------------------------------ como un puerto COM
    @Override
    synchronized void escribir(byte[] d) throws IOException {
        if (cerrado) throw new IOException("la conexión por red está cerrada");
        if (!civAbierto) throw new IOException("el CI-V por la red aún no está abierto");
        ByteBuffer p = paquete(civ, 0x15 + d.length);
        p.put(0x10, (byte) 0xC1);
        p.putShort(0x11, (short) d.length);
        p.order(ByteOrder.BIG_ENDIAN).putShort(0x13, (short) civSeqB++).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < d.length; i++) p.put(0x15 + i, d[i]);
        civ.enviarConNumero(p.array());
    }

    @Override
    boolean vivo() { return !cerrado && error == null; }

    @Override
    public synchronized void close() {
        if (cerrado) return;
        try {
            if (civAbierto) enviarAbrirCerrar(true);
            if (autenticado) enviarToken(0x01);   // se suelta la ficha
            for (int k = 0; k < 3; k++) {         // «adiós», 3 veces
                for (Flujo f : new Flujo[]{civ, audio, control}) if (f.remoto != 0) f.enviarControl(false, 0x05, 0);
                try { Thread.sleep(80); } catch (InterruptedException ignored) { }
            }
        } catch (Throwable ignored) { }
        cerrado = true;
        reloj.shutdownNow();
        for (Flujo f : new Flujo[]{control, civ, audio}) f.cerrar();
        ControlEmisora.registroCat("Red: desconectado de " + ip.getHostAddress());
    }

    // ------------------------------------------------------------------ utilidades
    /** El usuario y la contraseña van «codificados» con la tabla de Icom (como hace wfview). */
    static byte[] codificar(String s) {
        final int[] t = {
                0x47, 0x5d, 0x4c, 0x42, 0x66, 0x20, 0x23, 0x46, 0x4e, 0x57, 0x45, 0x3d, 0x67, 0x76, 0x60, 0x41, 0x62, 0x39, 0x59, 0x2d, 0x68, 0x7e,
                0x7c, 0x65, 0x7d, 0x49, 0x29, 0x72, 0x73, 0x78, 0x21, 0x6e, 0x5a, 0x5e, 0x4a, 0x3e, 0x71, 0x2c, 0x2a, 0x54, 0x3c, 0x3a, 0x63, 0x4f,
                0x43, 0x75, 0x27, 0x79, 0x5b, 0x35, 0x70, 0x48, 0x6b, 0x56, 0x6f, 0x34, 0x32, 0x6c, 0x30, 0x61, 0x6d, 0x7b, 0x2f, 0x4b, 0x64, 0x38,
                0x2b, 0x2e, 0x50, 0x40, 0x3f, 0x55, 0x33, 0x37, 0x25, 0x77, 0x24, 0x26, 0x74, 0x6a, 0x28, 0x53, 0x4d, 0x69, 0x22, 0x5c, 0x44, 0x31,
                0x36, 0x58, 0x3b, 0x7a, 0x51, 0x5f, 0x52};   // posiciones 32 a 126
        byte[] a = s.getBytes(StandardCharsets.ISO_8859_1);
        int n = Math.min(a.length, 16);
        byte[] r = new byte[n];
        for (int i = 0; i < n; i++) {
            int p = (a[i] & 0xFF) + i;
            if (p > 126) p = 32 + p % 127;
            r[i] = (byte) (p >= 32 && p <= 126 ? t[p - 32] : 0);
        }
        return r;
    }

    private static void poner(ByteBuffer p, int en, byte[] d, int max) {
        for (int i = 0; i < Math.min(d.length, max); i++) p.put(en + i, d[i]);
    }

    private static String texto(byte[] r, int desde, int max) {
        int fin = desde;
        while (fin < desde + max && fin < r.length && r[fin] != 0) fin++;
        return new String(r, desde, fin - desde, StandardCharsets.ISO_8859_1).trim();
    }

    // ------------------------------------------------------------------ un flujo UDP (control, CI-V o audio)
    private final class Flujo {
        final String nombre;
        final DatagramSocket sock;
        volatile int puertoRemoto;
        volatile boolean activo;
        volatile int mio = 0, remoto = 0;
        volatile boolean conPing = false, conIdle = false;
        volatile long ultimoEnvioMs = 0;
        private int seq = 0;
        private short pingSeq = 0;
        private final Map<Integer, byte[]> enviados = new LinkedHashMap<>() {
            @Override protected boolean removeEldestEntry(Map.Entry<Integer, byte[]> e) { return size() > 500; }
        };

        Flujo(String nombre, int puertoRemoto) throws IOException {
            this.nombre = nombre;
            this.sock = new DatagramSocket(0);   // un puerto libre de este ordenador
            this.puertoRemoto = puertoRemoto;
            this.activo = puertoRemoto > 0;
        }

        int puertoLocal() { return sock.getLocalPort(); }

        /** La emisora ya ha dicho a qué puerto suyo va este flujo. */
        void destino(int puerto) {
            puertoRemoto = puerto;
            calcularMio();
            arrancar();
            activo = true;
        }

        private void calcularMio() {
            try {
                // la dirección de este ordenador hacia la emisora (como endpointId de wfview)
                java.net.DatagramSocket prueba = new java.net.DatagramSocket();
                prueba.connect(new InetSocketAddress(ip, puertoRemoto));
                byte[] a = prueba.getLocalAddress().getAddress();
                prueba.close();
                int lp = sock.getLocalPort();
                if (a.length == 4) mio = ((a[2] & 0xFF) << 24) | ((a[3] & 0xFF) << 16) | (lp & 0xFFFF);
                else mio = lp;
            } catch (Exception e) {
                mio = sock.getLocalPort();
            }
        }

        void arrancar() {
            if (mio == 0) calcularMio();
            Thread t = new Thread(() -> {
                byte[] buf = new byte[4096];
                while (!cerrado && !sock.isClosed()) {
                    try {
                        DatagramPacket dp = new DatagramPacket(buf, buf.length);
                        sock.receive(dp);
                        if (!dp.getAddress().equals(ip)) continue;
                        recibido(this, dp.getData(), dp.getLength());
                    } catch (IOException e) {
                        if (!cerrado) System.err.println("[Red " + nombre + "] " + e.getMessage());
                    } catch (Throwable e) {
                        System.err.println("[Red " + nombre + "] " + e);
                    }
                }
            }, "IcomRed-" + nombre);
            t.setDaemon(true);
            t.start();
        }

        private void mandar(byte[] d) {
            if (puertoRemoto <= 0 || sock.isClosed()) return;
            try { sock.send(new DatagramPacket(d, d.length, ip, puertoRemoto)); } catch (IOException ignored) { }
        }

        synchronized void enviarControl(boolean conNumero, int tipo, int numero) {
            ByteBuffer p = ByteBuffer.allocate(0x10).order(ByteOrder.LITTLE_ENDIAN);
            p.putInt(0, 0x10);
            p.putShort(4, (short) tipo);
            p.putShort(6, (short) numero);
            p.putInt(8, mio);
            p.putInt(0x0C, remoto);
            if (conNumero) enviarConNumero(p.array());
            else mandar(p.array());
        }

        /** Paquete con número (la emisora puede pedir que se repita). */
        synchronized void enviarConNumero(byte[] d) {
            d[6] = (byte) seq;
            d[7] = (byte) (seq >> 8);
            ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN).putInt(8, mio).putInt(0x0C, remoto);
            if (seq == 0) enviados.clear();
            enviados.put(seq, d.clone());
            seq = (seq + 1) & 0xFFFF;
            ultimoEnvioMs = System.currentTimeMillis();
            mandar(d);
        }

        synchronized void repetir(int numero) {
            byte[] d = enviados.get(numero);
            if (d != null) mandar(d);
            else enviarControl(false, 0x00, numero);   // ya no lo tenemos: un «nada» con ese número
        }

        synchronized void enviarPing() {
            ByteBuffer p = ByteBuffer.allocate(0x15).order(ByteOrder.LITTLE_ENDIAN);
            p.putInt(0, 0x15);
            p.putShort(4, (short) 0x07);
            p.putShort(6, pingSeq++);
            p.putInt(8, mio);
            p.putInt(0x0C, remoto);
            p.put(0x10, (byte) 0x00);
            p.putInt(0x11, (int) (System.currentTimeMillis() % 86400000L));
            mandar(p.array());
        }

        synchronized void contestarPing(short numero, int hora) {
            ByteBuffer p = ByteBuffer.allocate(0x15).order(ByteOrder.LITTLE_ENDIAN);
            p.putInt(0, 0x15);
            p.putShort(4, (short) 0x07);
            p.putShort(6, numero);
            p.putInt(8, mio);
            p.putInt(0x0C, remoto);
            p.put(0x10, (byte) 0x01);
            p.putInt(0x11, hora);
            mandar(p.array());
        }

        void cerrar() { sock.close(); }
    }
}
