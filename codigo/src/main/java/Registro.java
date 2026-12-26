import javax.swing.*;
import java.awt.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Registro de lo que hace el programa (2.22, 17-dic-2026, pedido por Javier).
 *  - Un archivo por día en Documentos\Libro de Guardia\registros\registro-AAAA-MM-DD.txt; se guardan 7 días.
 *  - Como mucho 2 MB por día: si se llena, se deja de escribir hasta el día siguiente.
 *  - Apunta todo lo que el programa ya escribía por consola (System.out y System.err) y los fallos sin controlar,
 *    con su detalle (dónde falló), más abrir y cerrar el programa.
 *  - 2.42: también qué se pulsa, qué ventanas y avisos salen y cómo está el programa (CAT, emisora, vista…).
 *  - Nunca apunta contraseñas, claves ni fichas (se tapan si aparecen). Tampoco lo que se escribe, ni contactos:
 *    los indicativos de otros, los nombres y la carpeta personal de Windows se tapan.
 *  - Si hay un fallo y está activado (por defecto sí; se quita en Ayuda → Tengo un problema…), manda lo último
 *    del registro al servidor de Bitácora 26 para poder ver la causa. Como mucho 1 vez por hora y 5 al día.
 * Nada de esto puede romper el programa: cualquier problema del registro se ignora.
 */
final class Registro {
    private Registro() { }

    static final String URL = System.getProperty("bitacora26.informefallos", "https://bitacora26.es/api/cuentas/informe_fallos");
    static final String CLAVE_AUTO = "INFORME_FALLOS_AUTO";
    static final String CLAVE_ID = "INFORME_FALLOS_ID";
    private static final long MAX_DIA = 2L * 1024 * 1024;
    private static final int DIAS = 7;
    private static final int MAX_ENVIO = 500 * 1024;

    private static File carpeta;
    private static final Object CANDADO = new Object();
    private static final ThreadLocal<Boolean> DENTRO = ThreadLocal.withInitial(() -> false);
    private static String diaLleno = "";
    private static volatile long ultimoEnvio = 0;
    private static volatile int enviosHoy = 0;
    private static volatile String diaEnvios = "";
    private static volatile boolean envioPendiente = false;
    private static volatile String motivoPendiente = "";

    // Lo que nunca debe quedar escrito: «clave=…», «password: …», «"token":"…"», etc.
    private static final Pattern SECRETO = Pattern.compile(
            "(?i)((?:pass(?:word)?|passwd|clave|contrase(?:ñ|n)a|pin|token|secret|api[_-]?key|session|cookie|authorization|llave_priv|priv(?:ada)?)\"?\\s*[:=]\\s*\"?)[^\\s\",;&]+");

    static File carpeta() { return carpeta; }

    /** Se llama al arrancar, lo primero. */
    static void iniciar() {
        try {
            carpeta = new File(System.getProperty("user.home"), "Documents" + File.separator + CarpetaDatos.NOMBRE + File.separator + "registros");
            carpeta.mkdirs();
            limpiarViejos();
            System.setOut(new PrintStream(new Copia(System.out, false), true, StandardCharsets.UTF_8));
            System.setErr(new PrintStream(new Copia(System.err, true), true, StandardCharsets.UTF_8));
            Thread.UncaughtExceptionHandler antes = Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
                error("Fallo sin controlar en «" + t.getName() + "»", e);
                if (antes != null) try { antes.uncaughtException(t, e); } catch (Throwable ignored) { }
            });
            info("=== Se abre Bitácora 26 " + LibroGuardiaUI.VERSION_APP + " · " + System.getProperty("os.name", "") + " "
                    + System.getProperty("os.version", "") + " · Java " + System.getProperty("java.version", "") + " ===");
            Runtime.getRuntime().addShutdownHook(new Thread(() -> info("=== Se cierra Bitácora 26 ===")));
        } catch (Throwable ignored) { }
    }

    static void info(String t) { linea("INFO", t); }

    static void aviso(String t) { linea("AVISO", t); }

    static void error(String t, Throwable e) {
        StringWriter sw = new StringWriter();
        if (e != null) e.printStackTrace(new PrintWriter(sw));
        linea("ERROR", t + (e == null ? "" : "\n" + sw.toString().stripTrailing()));
        hayFallo(t + (e == null ? "" : ": " + e));
    }

    private static File archivoDe(String dia) { return new File(carpeta, "registro-" + dia + ".txt"); }

    private static String hoy() { return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date()); }

    private static void limpiarViejos() {
        File[] fs = carpeta.listFiles((d, n) -> n.startsWith("registro-") && n.endsWith(".txt"));
        if (fs == null) return;
        long limite = System.currentTimeMillis() - DIAS * 86400_000L;
        for (File f : fs) if (f.lastModified() < limite) f.delete();
    }

    // Indicativos de radioaficionado (EA4ABC), de CB (30CS26) y locators: letras-número-letras o número-letras-número
    private static final Pattern INDICATIVO = Pattern.compile("(?<![\\p{L}\\p{N}_\\\\/.-])(?:[A-Z]{1,2}\\d{1,4}[A-Z]{1,5}|\\d[A-Z]{1,2}\\d{1,3}[A-Z]{1,5}|\\d{1,3}[A-Z]{1,5}\\d{1,4})(?![\\p{L}\\p{N}_])");
    private static final Pattern CARPETA_USUARIO = Pattern.compile("(?i)([\\\\/](?:Users|home)[\\\\/])[^\\\\/\\n\"»]+");
    // Palabras en mayúsculas que son del programa y no de una persona
    private static final java.util.Set<String> DEL_PROGRAMA = java.util.Set.of("CAT", "QSL", "QSO", "QSOS", "LOG", "ADI", "PDF", "FTP", "USB", "LSB", "SSB", "FM", "AM", "CW",
            "FT", "RTTY", "WSPR", "SSTV", "PTT", "COM", "VFO", "SPLIT", "RIT", "XIT", "SEND", "DOWN", "UP", "HF", "CB", "UTC", "LOCAL", "TODOS", "CONFIRMADOS", "DIGITALES", "VOZ",
            "DIGITAL", "RTL", "SDR", "FI", "OUT", "IF", "QRZ", "TQSL", "RST", "TX", "RX", "ON", "AIR", "PC", "NO", "ESTE", "OK", "PNG", "JPG", "KB", "MB", "HZ", "DX", "RBN", "URE",
            "BANDA", "CIUDADANA", "RADIOCLUB", "PRINCIPAL", "MAPA", "CLUSTER", "MIC", "PWR", "AGC", "NB", "NR", "ATT", "IPO", "AMP", "DNF", "CTCSS", "FOX", "OJO", "API", "KEY", "IP", "CI", "REMOTE", "JACOB", "QTH", "QRA");
    private static final Pattern MAYUSCULAS = Pattern.compile("(?<![\\p{L}\\p{N}])\\p{Lu}[\\p{Lu}'’]+(?![\\p{L}\\p{N}])");

    /** Lo que nunca sale en el registro: claves, la carpeta personal y los indicativos (menos el del operador). */
    static String tapar(String t) {
        String r = SECRETO.matcher(t).replaceAll("$1***");
        r = CARPETA_USUARIO.matcher(r).replaceAll("$1***");
        String mio = LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual.trim();
        return INDICATIVO.matcher(r).replaceAll(m -> m.group().equals(mio) ? java.util.regex.Matcher.quoteReplacement(mio) : "***");
    }

    /**
     * Para los textos de botones, títulos y avisos: además tapa lo que va entre comillas y las palabras en MAYÚSCULAS que
     * no son del programa (los nombres y los indicativos de CB se guardan siempre en mayúsculas).
     */
    static String sinDatos(String t) {
        if (t == null) return "";
        String r = t.replaceAll("(?s)<style.*?</style>", " ").replaceAll("<[^>]{0,200}>", " ").replace("&nbsp;", " ").replaceAll("\\s+", " ").trim();
        r = tapar(r).replaceAll("'[^']{1,80}'", "'***'").replaceAll("\"[^\"]{1,80}\"", "\"***\"").replaceAll("[\\w.+-]+@[\\w.-]+", "***");
        r = r.replaceAll("(?<=QSL (?:a|de) |diploma de ).*", "***");
        r = MAYUSCULAS.matcher(r).replaceAll(m -> DEL_PROGRAMA.contains(m.group()) ? java.util.regex.Matcher.quoteReplacement(m.group()) : "***");
        return r.length() > 220 ? r.substring(0, 220) + "…" : r;
    }

    /** «INDICATIVO - 11 - ACTIVIDAD.pdf» sin el indicativo de la persona. */
    static String sinPersona(String archivo) {
        int i = archivo == null ? -1 : archivo.indexOf(" - ");
        return i < 0 ? "***" : "***" + archivo.substring(i);
    }

    private static boolean vigilando = false;

    /** 2.42: apunta qué se pulsa y qué ventanas y avisos salen. Se llama una vez, al montar los menús. */
    static synchronized void vigilarVentanas() {
        if (vigilando) return;
        vigilando = true;
        try {
            Toolkit.getDefaultToolkit().addAWTEventListener(ev -> {
                try { mirar(ev); } catch (Throwable ignored) { }
            }, AWTEvent.MOUSE_EVENT_MASK | AWTEvent.WINDOW_EVENT_MASK);
        } catch (Throwable ignored) { }
    }

    private static void mirar(AWTEvent ev) {
        if (ev instanceof java.awt.event.MouseEvent m && m.getID() == java.awt.event.MouseEvent.MOUSE_RELEASED) {
            if (!(m.getSource() instanceof AbstractButton b) || !b.isEnabled() || !b.contains(m.getPoint())) return;
            String t = sinDatos(b.getText());
            if (t.isBlank()) t = sinDatos(b.getToolTipText());
            if (t.isBlank()) return;
            String que = b instanceof JMenuItem ? "Menú" : b instanceof JCheckBox || b instanceof JRadioButton || b instanceof JToggleButton ? "Marca" : "Botón";
            info("[Pulsa] " + que + " «" + t + "»" + (que.equals("Marca") ? b.isSelected() ? " (puesto)" : " (quitado)" : ""));
        } else if (ev.getSource() instanceof JDialog d) {
            if (ev.getID() == java.awt.event.WindowEvent.WINDOW_OPENED) {
                JOptionPane op = buscarAviso(d.getContentPane());
                String txt = op == null ? "" : op.getMessage() instanceof String s ? sinDatos(s) : op.getMessage() instanceof JLabel l ? sinDatos(l.getText()) : "";
                info((op != null && !txt.isEmpty() ? "[Aviso] «" : "[Ventana] Se abre «") + sinDatos(d.getTitle()) + "»" + (txt.isEmpty() ? "" : ": " + txt));
            } else if (ev.getID() == java.awt.event.WindowEvent.WINDOW_CLOSED) info("[Ventana] Se cierra «" + sinDatos(d.getTitle()) + "»");
        }
    }

    private static JOptionPane buscarAviso(Container c) {
        for (Component x : c.getComponents()) {
            if (x instanceof JOptionPane o) return o;
            if (x instanceof Container k) { JOptionPane o = buscarAviso(k); if (o != null) return o; }
        }
        return null;
    }

    private static void linea(String nivel, String texto) {
        if (carpeta == null || texto == null || DENTRO.get()) return;
        DENTRO.set(true);
        try {
            synchronized (CANDADO) {
                String dia = hoy();
                if (dia.equals(diaLleno)) return;
                File f = archivoDe(dia);
                boolean nuevo = !f.exists();
                if (f.length() > MAX_DIA) {
                    diaLleno = dia;
                    try (Writer w = new OutputStreamWriter(new FileOutputStream(f, true), StandardCharsets.UTF_8)) {
                        w.write(hora() + " AVISO Registro lleno (2 MB): no se apunta nada más hasta mañana.\n");
                    }
                    return;
                }
                try (Writer w = new OutputStreamWriter(new FileOutputStream(f, true), StandardCharsets.UTF_8)) {
                    w.write(hora() + " " + nivel + " " + tapar(texto) + "\n");
                }
                if (nuevo) limpiarViejos();
            }
        } catch (Throwable ignored) {
        } finally {
            DENTRO.set(false);
        }
    }

    private static String hora() { return new SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(new Date()); }

    /** Copia a la consola de siempre y, línea a línea, al registro. */
    private static final class Copia extends OutputStream {
        private final PrintStream original;
        private final boolean errores;
        private final ByteArrayOutputStream buf = new ByteArrayOutputStream();

        Copia(PrintStream original, boolean errores) { this.original = original; this.errores = errores; }

        @Override public synchronized void write(int b) {
            try { original.write(b); } catch (Throwable ignored) { }
            if (b == '\n') soltar(); else if (b != '\r') buf.write(b);
            if (buf.size() > 16_000) soltar();
        }

        @Override public synchronized void write(byte[] b, int off, int len) {
            for (int i = off; i < off + len; i++) write(b[i]);
        }

        @Override public synchronized void flush() { try { original.flush(); } catch (Throwable ignored) { } }

        private void soltar() {
            String t = buf.toString(StandardCharsets.UTF_8);
            buf.reset();
            if (t.isBlank() || t.startsWith("SLF4J:")) return;   // 2.42: salía en cada arranque y no dice nada
            linea(errores ? "ERR" : "OUT", t);
            // Un fallo con su detalle (Exception / Error y las líneas «at …»): se avisa para mandarlo
            if (errores && !DENTRO.get() && (t.contains("Exception") || t.startsWith("\tat ") || t.contains("Error:")))
                hayFallo(t.length() > 200 ? t.substring(0, 200) : t);
        }
    }

    // ------------------------------------------------------------------ envío al servidor

    static boolean autoActivado() {
        try { return !"0".equals(LibroGuardiaUI.ConfigApp.get(CLAVE_AUTO, "1")); } catch (Throwable t) { return false; }
    }

    static String idEquipo() {
        try {
            String id = LibroGuardiaUI.ConfigApp.get(CLAVE_ID, "");
            if (!id.matches("[0-9a-f]{8}")) {
                id = String.format("%08x", new java.security.SecureRandom().nextInt());
                LibroGuardiaUI.ConfigApp.put(CLAVE_ID, id);
            }
            return id;
        } catch (Throwable t) {
            return "00000000";
        }
    }

    /** Ha habido un fallo: si está activado, se manda el registro dentro de un minuto (para que llegue todo el detalle). */
    private static void hayFallo(String motivo) {
        if (envioPendiente || DENTRO.get()) return;
        DENTRO.set(true);
        try {
            if (!autoActivado()) return;
            long ahora = System.currentTimeMillis();
            String d = hoy();
            if (!d.equals(diaEnvios)) { diaEnvios = d; enviosHoy = 0; }
            if (ahora - ultimoEnvio < 3600_000L || enviosHoy >= 5) return;
            envioPendiente = true;
            motivoPendiente = "Automático: " + motivo;
            Thread t = new Thread(() -> {
                try { Thread.sleep(60_000); } catch (InterruptedException ignored) { }
                ultimoEnvio = System.currentTimeMillis();
                enviosHoy++;
                enviar(motivoPendiente);
                envioPendiente = false;
            }, "EnvioRegistro");
            t.setDaemon(true);
            t.start();
        } catch (Throwable ignored) {
            envioPendiente = false;
        } finally {
            DENTRO.set(false);
        }
    }

    /** Lo último del registro (hoy y, si hoy hay poco, también ayer). */
    static String ultimo() {
        StringBuilder sb = new StringBuilder();
        try {
            synchronized (CANDADO) {
                String d = hoy();
                File h = archivoDe(d);
                if (h.length() < MAX_ENVIO / 2) {
                    String ayer = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date(System.currentTimeMillis() - 86400_000L));
                    File a = archivoDe(ayer);
                    if (a.isFile()) sb.append("---- ").append(ayer).append(" ----\n").append(leerFinal(a, MAX_ENVIO / 2));
                }
                if (h.isFile()) sb.append("---- ").append(d).append(" ----\n").append(leerFinal(h, MAX_ENVIO));
            }
        } catch (Throwable ignored) { }
        String t = sb.toString();
        return t.length() > MAX_ENVIO ? t.substring(t.length() - MAX_ENVIO) : t;
    }

    private static String leerFinal(File f, int max) throws IOException {
        byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
        int desde = Math.max(0, b.length - max);
        return new String(b, desde, b.length - desde, StandardCharsets.UTF_8);
    }

    /** 2.42: como jsonTexto, pero guardando los saltos de línea (antes llegaba todo en una sola línea). */
    static String jsonConLineas(String t) {
        StringBuilder sb = new StringBuilder(t.length() + 256);
        for (String l : t.replace("\r", "").split("\n", -1)) sb.append(sb.length() == 0 ? "" : "\\n").append(LibroGuardiaUI.jsonTexto(l));
        return sb.toString();
    }

    /** Manda el registro. Devuelve el código HTTP (200 = bien) o -1 si no hay conexión. */
    static int enviar(String motivo) {
        info("[Estado] " + LibroGuardiaUI.estadoParaRegistro());   // 2.42: cómo está todo al mandarlo
        return enviar(motivo, tapar(ultimo()));   // también lo apuntado antes de la 2.42
    }

    private static int enviar(String motivo, String texto) {
        try {
            if (texto.isBlank()) return 0;
            String op = LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual;
            String equipo = System.getenv().getOrDefault("COMPUTERNAME", "");
            String cuerpo = "{\"i\":\"" + idEquipo() + "\",\"p\":\"PC\",\"v\":\"" + LibroGuardiaUI.jsonTexto(LibroGuardiaUI.VERSION_APP)
                    + "\",\"s\":\"" + LibroGuardiaUI.jsonTexto(System.getProperty("os.name", "") + " " + System.getProperty("os.version", "") + " · Java " + System.getProperty("java.version", ""))
                    + "\",\"o\":\"" + LibroGuardiaUI.jsonTexto(op) + "\",\"e\":\"" + LibroGuardiaUI.jsonTexto(equipo)
                    + "\",\"n\":\"" + LibroGuardiaUI.jsonTexto(motivo == null ? "" : motivo) + "\",\"t\":\"" + jsonConLineas(texto) + "\"}";
            java.net.http.HttpClient cli = java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(15)).build();
            java.net.http.HttpResponse<String> r = cli.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(URL))
                    .timeout(java.time.Duration.ofSeconds(40)).header("Content-Type", "application/json")
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString(cuerpo, StandardCharsets.UTF_8)).build(),
                    java.net.http.HttpResponse.BodyHandlers.ofString());
            info("Registro enviado a Bitácora 26 (" + r.statusCode() + "): " + motivo);
            return r.statusCode();
        } catch (Throwable e) {
            info("No se ha podido enviar el registro: " + e.getMessage());
            return -1;
        }
    }

    // ------------------------------------------------------------------ Ayuda → Tengo un problema… (2.42) y Mis emisoras → Mi emisora no funciona
    // 2.52: un solo informe, con todo (Javier, 26-dic-2026: «¿por qué hay 2 informes distintos si no sirven para resolver el problema?»).
    private static final int MAX_CONEXION = 70 * 1024;

    /** Cómo está la emisora, lo último que ha contestado y cómo se conectó. */
    private static String deLaEmisora() {
        StringBuilder sb = new StringBuilder("======== LA EMISORA ========\n");
        try { if (CuentaBitacora.instanciaB26 != null) sb.append(CuentaBitacora.instanciaB26.cat.paraInforme()).append("\n\n"); }
        catch (Throwable t) { sb.append("(no se sabe cómo está: ").append(t).append(")\n\n"); }
        sb.append(CharlaEmisora.todo());
        try {
            File f = new File(System.getProperty("user.dir"), "registro_cat.txt");
            if (f.isFile()) sb.append("\n======== CÓMO SE CONECTÓ (registro_cat.txt) ========\n").append(leerFinal(f, MAX_CONEXION));
        } catch (Throwable ignored) { }
        return sb.toString();
    }

    /** El informe entero, tal como sale. */
    private static String informe(String nota, String emisora) {
        String delante = "======== LO QUE CUENTA ========\n" + nota + "\n\n" + emisora + "\n======== LO QUE HA HECHO EL PROGRAMA ========\n", hecho = tapar(ultimo());
        int cabe = Math.max(50 * 1024, MAX_ENVIO - delante.length());
        return delante + (hecho.length() > cabe ? hecho.substring(hecho.length() - cabe) : hecho);
    }

    static void enviarAMano(Component padre) { enviarAMano(padre, ""); }

    /** «escrito»: lo que ya se sabe del fallo (por ejemplo, que la emisora no contesta), para que no haya que escribirlo. */
    static void enviarAMano(Component padre, String escrito) {
        info("[Estado] " + LibroGuardiaUI.estadoParaRegistro());
        final String emisora = deLaEmisora();      // se guarda al abrir: mientras se escribe, lo de la emisora se perdería
        ControlEmisora.EmisoraConfig em = ControlEmisora.emisoraActiva();
        boolean conectada = em != null && LibroGuardiaUI.catConectado;
        JTextArea nota = new JTextArea(escrito, 6, 46);
        nota.setLineWrap(true);
        nota.setWrapStyleWord(true);
        nota.setFont(new Font("Arial", Font.PLAIN, 13));
        nota.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        JLabel que = new JLabel("Cuéntanos qué ha pasado y qué estabas haciendo:");
        que.setFont(que.getFont().deriveFont(Font.BOLD, 13f));
        JLabel falta = new JLabel(" ");
        falta.setForeground(new Color(255, 150, 150));
        JLabel dela = new JLabel("<html><div style='width:400px'>" + (em == null ? "" : conectada
                ? "Va también lo que ha contestado tu <b>" + em.modelo + "</b> en los 2 últimos minutos y en sus 3 últimas transmisiones."
                : "¿Es de la emisora? Pulsa antes <b>Conectar CAT</b>, haz que pase el fallo y vuelve a abrir esta ventana: así se ve lo que contesta.") + "</div></html>");
        dela.setFont(new Font("Arial", Font.PLAIN, 13));
        dela.setForeground(conectada ? new Color(140, 230, 140) : new Color(255, 200, 110));
        JLabel linea = new JLabel("<html><div style='width:400px'>Se envía tu indicativo, el nombre del equipo, lo que ha hecho el programa y lo que ha contestado la emisora. "
                + "Nunca tus contactos ni tus contraseñas.</div></html>");
        linea.setFont(new Font("Arial", Font.PLAIN, 12));
        linea.setForeground(new Color(169, 186, 211));
        JCheckBox auto = new JCheckBox("Enviar los fallos automáticamente", autoActivado());
        auto.setToolTipText("Si el programa tiene un fallo, manda solo lo último del registro a Bitácora 26 (como mucho una vez por hora)");
        auto.addActionListener(e -> LibroGuardiaUI.ConfigApp.put(CLAVE_AUTO, auto.isSelected() ? "1" : "0"));
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        JScrollPane sp = new JScrollPane(nota);
        for (JComponent c : em == null ? new JComponent[]{que, sp, falta, linea, auto} : new JComponent[]{que, sp, falta, dela, linea, auto}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            p.add(c);
            p.add(Box.createVerticalStrut(c == falta ? 2 : 8));
        }
        Object[] op = {"Enviar", "Ver lo que se envía", "Cancelar"};
        while (true) {
            int q = JOptionPane.showOptionDialog(padre, p, "Tengo un problema", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[0]);
            if (q == 1) { ver(padre, informe(nota.getText().trim(), emisora)); continue; }
            if (q != 0) return;
            if (!nota.getText().isBlank()) break;
            falta.setText("Escribe antes qué ha pasado: así se encuentra mucho mejor.");
        }
        String cuenta = nota.getText().trim(), motivo = "A mano: " + cuenta;
        new Thread(() -> {
            int c = enviar(motivo, informe(cuenta, emisora));
            String msg = c == 200 ? "Enviado. ¡Gracias!\n\nNúmero de equipo: " + idEquipo().toUpperCase()
                    : c == 429 ? "Ya se han enviado muchos registros. Prueba otra vez dentro de un rato."
                    : c < 0 ? "No se ha podido enviar: ¿hay conexión a Internet?" : "No se ha podido enviar (el servidor contesta " + c + ").";
            SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(padre, msg, "Tengo un problema",
                    c == 200 ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE));
        }, "EnvioRegistroManual").start();
    }

    private static void ver(Component padre, String texto) {
        JTextArea t = new JTextArea(texto, 26, 96);
        t.setEditable(false);
        t.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        t.setCaretPosition(0);
        JOptionPane.showMessageDialog(padre, new JScrollPane(t), "Lo que se envía", JOptionPane.PLAIN_MESSAGE);
    }
}
