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
 *  - Nunca apunta contraseñas, claves ni fichas (se tapan si aparecen).
 *  - Si hay un fallo y está activado (por defecto sí; Ayuda → Enviar los fallos automáticamente), manda lo último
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

    static String tapar(String t) { return SECRETO.matcher(t).replaceAll("$1***"); }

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
            if (t.isBlank()) return;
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

    /** Manda el registro. Devuelve el código HTTP (200 = bien) o -1 si no hay conexión. */
    static int enviar(String motivo) {
        try {
            String texto = ultimo();
            if (texto.isBlank()) return 0;
            String op = LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual;
            String equipo = System.getenv().getOrDefault("COMPUTERNAME", "");
            String cuerpo = "{\"i\":\"" + idEquipo() + "\",\"p\":\"PC\",\"v\":\"" + LibroGuardiaUI.jsonTexto(LibroGuardiaUI.VERSION_APP)
                    + "\",\"s\":\"" + LibroGuardiaUI.jsonTexto(System.getProperty("os.name", "") + " " + System.getProperty("os.version", "") + " · Java " + System.getProperty("java.version", ""))
                    + "\",\"o\":\"" + LibroGuardiaUI.jsonTexto(op) + "\",\"e\":\"" + LibroGuardiaUI.jsonTexto(equipo)
                    + "\",\"n\":\"" + LibroGuardiaUI.jsonTexto(motivo == null ? "" : motivo) + "\",\"t\":\"" + LibroGuardiaUI.jsonTexto(texto) + "\"}";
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

    /** Ayuda → Enviar el registro de fallos: enseña lo que se va a mandar y lo manda si el usuario quiere. */
    static void enviarAMano(Component padre) {
        String texto = ultimo();
        if (texto.isBlank()) {
            JOptionPane.showMessageDialog(padre, "Todavía no hay nada en el registro.", "Enviar el registro de fallos", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JTextArea ver = new JTextArea(texto, 16, 80);
        ver.setEditable(false);
        ver.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        ver.setCaretPosition(ver.getDocument().getLength());
        JTextField nota = new JTextField(50);
        JPanel p = new JPanel(new BorderLayout(6, 6));
        p.add(new JLabel("<html><div style='width:600px'>Si algo no funciona como esperas, envía este registro y lo revisamos para corregirlo."
                + "<br>Se envía lo que ves abajo (lo que ha hecho el programa hoy), la versión, el sistema y tu indicativo de operador. "
                + "Las contraseñas y claves nunca se apuntan.</div></html>"), BorderLayout.NORTH);
        p.add(new JScrollPane(ver), BorderLayout.CENTER);
        JPanel abajo = new JPanel(new BorderLayout(6, 0));
        abajo.add(new JLabel("¿Qué ha pasado? (opcional):"), BorderLayout.WEST);
        abajo.add(nota, BorderLayout.CENTER);
        p.add(abajo, BorderLayout.SOUTH);
        Object[] op = {"Enviar", "Cancelar"};
        if (JOptionPane.showOptionDialog(padre, p, "Enviar el registro de fallos", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[0]) != 0) return;
        String motivo = "A mano: " + nota.getText().trim();
        new Thread(() -> {
            int c = enviar(motivo);
            String msg = c == 200 ? "Registro enviado. ¡Gracias!\n\nNúmero de equipo: " + idEquipo().toUpperCase()
                    : c == 429 ? "Ya se han enviado muchos registros. Prueba otra vez dentro de un rato."
                    : c < 0 ? "No se ha podido enviar: ¿hay conexión a Internet?" : "No se ha podido enviar (el servidor contesta " + c + ").";
            SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(padre, msg, "Enviar el registro de fallos",
                    c == 200 ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE));
        }, "EnvioRegistroManual").start();
    }
}
