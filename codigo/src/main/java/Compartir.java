// 2.49: compartir la emisora con WSJT-X y otros programas (idea aprobada por Javier, 25-dic-2026). La ventana está en VentanaCompartir.
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/**
 * El cable de la emisora solo lo puede usar un programa a la vez. Bitácora 26 lo tiene y los demás le hablan a ella, en este mismo ordenador
 * (127.0.0.1, puerto 4532), con el idioma de red de Hamlib («Hamlib NET rigctl», el que ya llevan WSJT-X, JTDX, JS8Call, fldigi…).
 * No sale nada fuera del ordenador. Todo lo que piden va por la misma cola que los botones del programa.
 */
final class Compartir {
    private Compartir() { }

    static final int PUERTO = 4532;
    private static final int MAXIMO_TX_MS = 10 * 60_000;      // lo más que puede estar transmitiendo un programa de una vez
    private static final int BIEN = 0, NO_VALE = -1, NO_CONTESTA = -5, SIN_EMISORA = -6, NO_DEJA = -9, NO_HAY = -11;      // los códigos de Hamlib

    private static LibroGuardiaUI app;
    private static ServerSocket servidor;
    private static volatile String fallo = "";
    private static final List<Cliente> clientes = new CopyOnWriteArrayList<>();
    private static volatile Cliente transmite;
    private static volatile long desdeTx, finTx;
    static volatile Runnable alCambiar = () -> { };

    static boolean encendido() { return "SI".equals(LibroGuardiaUI.ConfigApp.get("COMPARTIR_EMISORA", "NO")); }
    static boolean puedenTransmitir() { return !"NO".equals(LibroGuardiaUI.ConfigApp.get("COMPARTIR_TX", "SI")); }
    static boolean hayAlguien() { return !clientes.isEmpty(); }
    static int puerto() { ServerSocket s = servidor; return s == null ? PUERTO : s.getLocalPort(); }
    static String fallo() { return fallo; }

    /** Los programas conectados, por su nombre y sin repetir. */
    static List<String> quienes() {
        LinkedHashSet<String> r = new LinkedHashSet<>();
        for (Cliente c : clientes) r.add(c.nombre);
        return new ArrayList<>(r);
    }

    static void alEmpezar(LibroGuardiaUI a) {
        app = a;
        if (encendido()) arrancar();
    }
    static void encender(LibroGuardiaUI a, boolean si) {
        app = a;
        LibroGuardiaUI.ConfigApp.put("COMPARTIR_EMISORA", si ? "SI" : "NO");
        if (si) arrancar(); else parar();
        avisar();
    }

    private static synchronized void arrancar() {
        if (servidor != null) return;
        fallo = "";
        for (int p = PUERTO; p < PUERTO + 5 && servidor == null; p++) {      // 4532 o, si lo tiene otro programa, el siguiente
            try { ServerSocket s = new ServerSocket(); s.setReuseAddress(!System.getProperty("os.name", "").startsWith("Windows")); s.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), p), 8); servidor = s; }
            catch (IOException ocupado) { fallo = "El puerto " + p + " lo está usando otro programa"; }
        }
        final ServerSocket s = servidor;
        if (s == null) { ControlEmisora.registroCat("Compartir: no hay ningún puerto libre (" + fallo + ")"); return; }
        fallo = "";
        ControlEmisora.registroCat("Compartir la emisora: escuchando en 127.0.0.1:" + s.getLocalPort());
        Thread t = new Thread(() -> {
            while (!s.isClosed()) {
                try {
                    Socket c = s.accept();
                    c.setTcpNoDelay(true);
                    new Cliente(c).empezar();
                } catch (IOException cerrado) { if (!s.isClosed()) try { Thread.sleep(300); } catch (InterruptedException e) { return; } }
            }
        }, "CompartirEmisora");
        t.setDaemon(true);
        t.start();
        Thread v = new Thread(() -> {      // por si un programa se queda transmitiendo
            while (!s.isClosed()) {
                try { Thread.sleep(500); } catch (InterruptedException e) { return; }
                Cliente c = transmite;
                if (c != null && System.currentTimeMillis() - desdeTx > MAXIMO_TX_MS) { ControlEmisora.registroCat("Compartir: " + c.nombre + " llevaba 10 minutos transmitiendo: a recepción"); recepcion(c); }
            }
        }, "CompartirVigila");
        v.setDaemon(true);
        v.start();
    }

    static synchronized void parar() {
        ServerSocket s = servidor;
        servidor = null;
        if (s != null) try { s.close(); } catch (IOException ignored) { }
        for (Cliente c : clientes) c.cerrar();
    }

    private static void avisar() {
        SwingUtilities.invokeLater(() -> {
            if (app != null) app.verCompartida();
            alCambiar.run();
        });
    }

    // ------------------------------------------------------------------ transmitir
    private static synchronized int transmitir(Cliente c) {
        if (!puedenTransmitir()) return NO_DEJA;
        if (!app.cat.catConectado()) return SIN_EMISORA;
        if (transmite == c) return BIEN;
        if (transmite != null || app.cat.txDigitales || app.cat.txPedidoSend) return NO_DEJA;      // ya transmite otro, o Bitácora 26
        CountDownLatch hecho = new CountDownLatch(1);
        try { app.cat.pttDigitales(true); } catch (Exception e) { return SIN_EMISORA; }
        app.cat.ordenesCat.add(rig -> hecho.countDown());
        transmite = c;
        desdeTx = System.currentTimeMillis();
        try { if (!hecho.await(2500, TimeUnit.MILLISECONDS)) { recepcion(c); return NO_CONTESTA; } } catch (InterruptedException e) { recepcion(c); return NO_CONTESTA; }
        return BIEN;
    }
    private static synchronized int recepcion(Cliente c) {
        if (transmite != c) return BIEN;      // no estaba transmitiendo él: no se toca nada
        transmite = null;
        finTx = System.currentTimeMillis();
        try { app.cat.pttDigitales(false); } catch (Exception sinCat) { app.cat.txDigitales = false; }
        return BIEN;
    }

    // ------------------------------------------------------------------ cada programa conectado
    private static final class Cliente {
        private final Socket s;
        private volatile String nombre = "otro programa";
        private String modoPedido = "";      // «PKTUSB» pedido a una emisora que no tiene modo de datos: se pone USB, pero se le contesta lo que pidió

        Cliente(Socket s) { this.s = s; }

        void empezar() {
            clientes.add(this);
            ControlEmisora.registroCat("Compartir: se conecta un programa (" + s.getPort() + ")");
            avisar();
            Thread n = new Thread(() -> { String q = programaDe(s.getPort()); if (q != null) { nombre = q; ControlEmisora.registroCat("Compartir: es " + q); avisar(); } }, "CompartirQuien");
            n.setDaemon(true);
            n.start();
            Thread t = new Thread(this::atender, "CompartirCliente");
            t.setDaemon(true);
            t.start();
        }
        void cerrar() { try { s.close(); } catch (IOException ignored) { } }

        private void atender() {
            try (BufferedReader e = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII)); OutputStream o = s.getOutputStream()) {
                for (String l; (l = e.readLine()) != null; ) {
                    String r = contestar(l.trim());
                    if (r == null) break;
                    if (!r.isEmpty()) { o.write(r.getBytes(StandardCharsets.US_ASCII)); o.flush(); }
                }
            } catch (IOException cortado) { /* se ha ido */
            } catch (RuntimeException ex) { ControlEmisora.registroCat("Compartir: error con " + nombre + ": " + ex); }
            finally {
                clientes.remove(this);
                recepcion(this);      // si se cierra transmitiendo, a recepción
                cerrar();
                ControlEmisora.registroCat("Compartir: se desconecta " + nombre);
                avisar();
            }
        }

        /** Lo que se contesta a una línea: «» = nada, null = se despide. */
        private String contestar(String l) {
            if (l.isEmpty() || l.startsWith("#")) return "";
            boolean largo = l.startsWith("+");      // respuesta «larga», con el nombre de cada cosa
            if (largo) l = l.substring(1).trim();
            String orden, resto;
            if (l.startsWith("\\")) { int i = l.indexOf(' '); orden = l.substring(1, i < 0 ? l.length() : i); resto = i < 0 ? "" : l.substring(i + 1).trim(); }
            else { orden = CORTAS.getOrDefault(l.charAt(0), "" + l.charAt(0)); resto = l.substring(1).trim(); }
            String[] a = resto.isEmpty() ? new String[0] : resto.split("\\s+");
            if (orden.equals("quit")) return null;
            Object r;
            try { r = hacer(orden, a); } catch (NumberFormatException | ArrayIndexOutOfBoundsException mal) { r = NO_VALE; }
            if (r instanceof Integer n) return (largo ? orden + ":" + (resto.isEmpty() ? "" : " " + resto) + "\n" : "") + "RPRT " + n + "\n";
            String t = (String) r;
            if (!largo || t.contains("RPRT")) return t;
            String[] n = NOMBRES.getOrDefault(orden, new String[0]), v = t.split("\n");
            StringBuilder sb = new StringBuilder(orden + ":" + (resto.isEmpty() ? "" : " " + resto) + "\n");
            for (int i = 0; i < v.length; i++) sb.append(i < n.length ? n[i] + ": " : "").append(v[i]).append('\n');
            return sb.append("RPRT 0\n").toString();
        }

        /** Un número = el código de «RPRT»; un texto = lo que se pregunta. */
        private Object hacer(String orden, String[] a) {
            ControlEmisora cat = app.cat;
            switch (orden) {
                case "chk_vfo" -> { return "0\n"; }
                case "dump_state" -> { return ESTADO; }
                case "get_powerstat" -> { return "1\n"; }
                case "get_lock_mode" -> { return "0\nRPRT 0\n"; }      // rigctld contesta las dos líneas; si falta la segunda, el programa se queda 20 s esperándola
                case "get_info" -> { ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva(); return "Bitacora 26" + (e == null ? "" : " - " + e.modelo.replaceAll("[^\\x20-\\x7E]", "")) + "\n"; }
                default -> { }
            }
            if (!cat.catConectado()) return SIN_EMISORA;
            switch (orden) {
                case "get_freq" -> { return cat.ultimaFreqCatHz <= 0 ? (Object) SIN_EMISORA : cat.ultimaFreqCatHz + "\n"; }
                case "set_freq" -> { return ponerFrecuencia(Math.round(Double.parseDouble(a[0]))); }
                case "get_mode" -> { String m = modoAhora(); return m.isEmpty() ? (Object) SIN_EMISORA : m + "\n" + ancho(m) + "\n"; }
                case "set_mode" -> { return ponerModo(a[0]); }
                case "get_vfo" -> { return cat.enVfoB() ? "VFOB\n" : "VFOA\n"; }
                case "set_vfo" -> { return a[0].equalsIgnoreCase(cat.enVfoB() ? "VFOB" : "VFOA") || a[0].equalsIgnoreCase("currVFO") || a[0].equalsIgnoreCase("VFO") ? BIEN : NO_HAY; }
                case "get_ptt" -> {
                    if (transmite != null) return "1\n";
                    return System.currentTimeMillis() - finTx > 700 && cat.transmiteEnPantalla() ? "1\n" : "0\n";      // recién soltado, la emisora aún no lo ha dicho
                }
                case "set_ptt" -> { return Integer.parseInt(a[0]) != 0 ? transmitir(this) : recepcion(this); }
                // SPLIT: solo se puede quitar. Ponerlo, no: el modo del otro VFO no se puede asegurar en todas, y saldría a transmitir en él. Para eso está «Fake It»
                case "get_split_vfo" -> { boolean si = cat.splitPuesto(); return (si ? 1 : 0) + "\n" + (si == cat.enVfoB() ? "VFOA" : "VFOB") + "\n"; }
                case "set_split_vfo" -> {
                    if (Integer.parseInt(a[0]) != 0) return NO_HAY;
                    return !cat.splitPuesto() || pedir(rig -> rig.put("Split", RigDirecto.PM_SPLITOFF)) ? BIEN : NO_HAY;
                }
                case "get_level" -> {
                    if (a[0].equals("?")) return "STRENGTH\n";
                    if (!a[0].equals("STRENGTH")) return NO_HAY;
                    double s = cat.ultimaSenal;
                    return Double.isNaN(s) ? (Object) NO_HAY : Math.round(s <= 9 ? (s - 9) * 6 : (s - 9) * 10) + "\n";
                }
                default -> { return NO_HAY; }
            }
        }

        /** Por la misma cola que los botones; espera a que se haya mandado. */
        private boolean pedir(Consumer<RigCat> o) {
            CountDownLatch l = new CountDownLatch(1);
            boolean[] mal = {false};
            app.cat.ordenesCat.add(rig -> { try { o.accept(rig); } catch (RuntimeException e) { mal[0] = true; ControlEmisora.registroCat("Compartir: " + e.getMessage()); } finally { l.countDown(); } });
            try { return l.await(2500, TimeUnit.MILLISECONDS) && !mal[0]; } catch (InterruptedException e) { return false; }
        }

        private int ponerFrecuencia(long hz) {
            if (hz < 30_000 || hz > 1_300_000_000L) return NO_VALE;
            if (!pedir(rig -> ControlEmisora.ponerFrecuenciaEmisora(rig, (int) hz))) return NO_CONTESTA;
            RigDirecto d = RigDirecto.actual;
            if (d != null) d.preguntarYa();
            // Se espera a que la emisora diga que ya está ahí: el programa lo comprueba enseguida
            for (long fin = System.currentTimeMillis() + (d != null ? 900 : 1800); System.currentTimeMillis() < fin && Math.abs(app.cat.ultimaFreqCatHz - hz) > 10; )
                try { Thread.sleep(15); } catch (InterruptedException e) { return NO_CONTESTA; }
            return BIEN;
        }

        private int ponerModo(String m) {
            m = m.toUpperCase(Locale.ROOT);
            Integer pm = MODOS.get(m);
            if (pm == null) return NO_VALE;
            boolean datos = m.startsWith("PKT");
            int pongo = datos && ControlEmisora.modoParaDatos(ControlEmisora.emisoraActiva()) != ControlEmisora.MODO_DATOS ? m.equals("PKTLSB") ? ControlEmisora.MODO_LSB : ControlEmisora.MODO_USB : pm;
            modoPedido = pongo == pm ? "" : m;
            if (app.cat.modoCrudo == pongo) return BIEN;
            if (!pedir(rig -> VentanaDigitales.ponerModoEmisora(rig, pongo))) return NO_CONTESTA;
            RigDirecto d = RigDirecto.actual;
            if (d != null) d.preguntarYa();
            for (long fin = System.currentTimeMillis() + (d != null ? 700 : 1500); System.currentTimeMillis() < fin && !app.cat.modoPuesto(pongo); )
                try { Thread.sleep(15); } catch (InterruptedException e) { return NO_CONTESTA; }
            return BIEN;
        }

        private String modoAhora() {
            int x = app.cat.modoCrudo;
            if (!modoPedido.isEmpty() && x == (modoPedido.equals("PKTLSB") ? ControlEmisora.MODO_LSB : ControlEmisora.MODO_USB)) return modoPedido;
            for (Map.Entry<String, Integer> e : MODOS.entrySet()) if (e.getValue() == x) return e.getKey();
            if (x == RigDirecto.PM_C4FM) return "C4FM";   // 2.65
            return "";
        }
        private static int ancho(String m) { return switch (m) { case "CW", "CWR" -> 500; case "AM" -> 6000; case "FM" -> 15000; case "PKTUSB", "PKTLSB" -> 3000; default -> 2400; }; }
    }

    // ------------------------------------------------------------------ el idioma (según el manual de rigctld, de Hamlib)
    private static final Map<Character, String> CORTAS = Map.ofEntries(Map.entry('f', "get_freq"), Map.entry('F', "set_freq"), Map.entry('m', "get_mode"), Map.entry('M', "set_mode"),
            Map.entry('v', "get_vfo"), Map.entry('V', "set_vfo"), Map.entry('t', "get_ptt"), Map.entry('T', "set_ptt"), Map.entry('s', "get_split_vfo"), Map.entry('S', "set_split_vfo"),
            Map.entry('l', "get_level"), Map.entry('_', "get_info"), Map.entry('q', "quit"), Map.entry('Q', "quit"));
    private static final Map<String, String[]> NOMBRES = Map.of("get_freq", new String[]{"Frequency"}, "get_mode", new String[]{"Mode", "Passband"}, "get_vfo", new String[]{"VFO"}, "get_ptt", new String[]{"PTT"},
            "get_split_vfo", new String[]{"Split", "TX VFO"}, "get_info", new String[]{"Info"},
            "get_powerstat", new String[]{"Power Status"}, "chk_vfo", new String[]{"ChkVFO"});
    private static final Map<String, Integer> MODOS = new LinkedHashMap<>();
    static {
        MODOS.put("USB", ControlEmisora.MODO_USB);
        MODOS.put("LSB", ControlEmisora.MODO_LSB);
        MODOS.put("CW", ControlEmisora.MODO_CW);
        MODOS.put("CWR", RigDirecto.PM_CW_L);
        MODOS.put("AM", ControlEmisora.MODO_AM);
        MODOS.put("FM", ControlEmisora.MODO_FM);
        MODOS.put("PKTUSB", RigDirecto.PM_DIG_U);
        MODOS.put("PKTLSB", RigDirecto.PM_DIG_L);
    }
    /** Lo que sabe hacer: versión 0 del diálogo, modelo 2 (NET rigctl), región 1, de 30 kHz a 1,3 GHz, los ocho modos de arriba (0xcaf), VFO A y B, y como medidor, la señal. */
    private static final String ESTADO = String.join("\n", "0", "2", "1", "30000.000000 1300000000.000000 0xcaf -1 -1 0x3 0x1", "0 0 0 0 0 0 0", "1800000.000000 1300000000.000000 0xcaf 5000 100000 0x3 0x1", "0 0 0 0 0 0 0",
            "0xcaf 10", "0 0", "0xc 2400", "0x82 500", "0x1 6000", "0x20 15000", "0xc00 3000", "0 0", "9999", "9999", "0", "0", "0", "0", "0x0", "0x0", "0x40000000", "0x0", "0x0", "0x0") + "\n";

    // ------------------------------------------------------------------ qué programa es
    /** El programa que está al otro lado de ese puerto (solo en Windows), o null si no se sabe. */
    private static String programaDe(int puerto) {
        if (!System.getProperty("os.name", "").startsWith("Windows")) return null;
        try {
            Process p = new ProcessBuilder("netstat", "-ano", "-p", "TCP").redirectErrorStream(true).start();
            p.getOutputStream().close();
            String pid = null;
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                for (String l; (l = r.readLine()) != null; ) {
                    String[] c = l.trim().split("\\s+");
                    if (c.length >= 5 && c[1].equals("127.0.0.1:" + puerto)) pid = c[c.length - 1];
                }
            }
            if (pid == null) return null;
            return ProcessHandle.of(Long.parseLong(pid)).flatMap(h -> h.info().command()).map(Compartir::bonito).orElse(null);
        } catch (IOException | RuntimeException e) { return null; }
    }
    static String bonito(String ruta) {
        String n = new File(ruta.replace('\\', '/')).getName().replaceFirst("(?i)\\.exe$", "");
        String m = n.toLowerCase(Locale.ROOT);
        for (String[] x : new String[][]{{"wsjtx", "WSJT-X"}, {"jtdx", "JTDX"}, {"js8call", "JS8Call"}, {"mshv", "MSHV"}, {"fldigi", "fldigi"}, {"log4om", "Log4OM"}, {"gpredict", "Gpredict"}, {"gridtracker", "GridTracker"}, {"rigctl", "rigctl"}})
            if (m.startsWith(x[0])) return x[1];
        return n;
    }
}
