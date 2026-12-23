import javax.swing.*;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class Main {

    private static final String DLL_X64 = "jacob-1.21-x64.dll";
    private static final String DLL_X86 = "jacob-1.21-x86.dll";

    // ---- Solo una copia abierta a la vez ----
    private static java.nio.channels.FileChannel canalCandado;
    private static java.nio.channels.FileLock candado;
    private static volatile JFrame ventanaPrincipal;

    /** Carpeta de Bitácora 26 (Documentos\Libro de Guardia). */
    private static File carpetaDatos() {
        return new File(LibroGuardiaUI.DatabaseManager.obtenerRutaActiva()).getParentFile();
    }

    /**
     * Carpeta de este ordenador para el candado de «programa abierto»: %LOCALAPPDATA%\LibroGuardia.
     * No está en Documentos porque Google Drive (u OneDrive) intenta subir el archivo bloqueado y marca la carpeta
     * con una X roja (6-dic-2026). Nada más se guarda aquí: la base de datos y lo demás siguen en Documentos.
     */
    private static File carpetaCandado() {
        String base = System.getenv("LOCALAPPDATA");
        File d = (base != null && !base.isBlank()) ? new File(base, "LibroGuardia")
                : new File(System.getProperty("user.home"), "AppData" + File.separator + "Local" + File.separator + "LibroGuardia");
        if (!d.isDirectory() && !d.mkdirs()) d = new File(System.getProperty("java.io.tmpdir"), "LibroGuardia");
        d.mkdirs();
        return d;
    }

    /**
     * Versiones antiguas dejaban el candado en Documentos\Libro de Guardia. Si una versión antigua sigue abierta,
     * se respeta (devuelve false). Si no, se borran esos dos archivos viejos para que Google Drive deje de quejarse.
     */
    private static boolean candadoAntiguoLibre() {
        File viejo = new File(carpetaDatos(), "abierto.lock"), puertoViejo = new File(carpetaDatos(), "abierto.puerto");
        if (!viejo.exists()) { puertoViejo.delete(); return true; }
        try (java.nio.channels.FileChannel c = java.nio.channels.FileChannel.open(viejo.toPath(), java.nio.file.StandardOpenOption.WRITE)) {
            java.nio.channels.FileLock l = c.tryLock();
            if (l == null) return false;   // una versión antigua está abierta ahora mismo
            l.release();
        } catch (java.nio.channels.OverlappingFileLockException e) {
            return false;
        } catch (Throwable t) {
            return true;   // no se puede mirar: se abre como siempre
        }
        viejo.delete();
        puertoViejo.delete();
        return true;
    }

    /**
     * Echa el candado: devuelve false si ya hay otra copia de Bitácora 26 abierta en este ordenador.
     * Lo que decide es el bloqueo de Windows, no que exista el archivo: un archivo olvidado nunca impide abrir.
     * Windows quita el candado solo al cerrarse el programa (también si se cuelga o se cierra a la fuerza), y al cerrarse
     * bien se borran los dos archivos. Se espera unos segundos por si la otra copia se está cerrando (al actualizar).
     * Si algo raro falla, se abre como siempre.
     */
    private static boolean cogerCandado() {
        try {
            for (int i = 0; i < 12 && !candadoAntiguoLibre(); i++) Thread.sleep(500);
            if (!candadoAntiguoLibre()) return false;
            File f = new File(carpetaCandado(), "abierto.lock");
            canalCandado = java.nio.channels.FileChannel.open(f.toPath(),
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE);
            for (int i = 0; i < 12; i++) {
                try { candado = canalCandado.tryLock(); } catch (java.nio.channels.OverlappingFileLockException e) { candado = null; }
                if (candado != null) {
                    escucharOtrasCopias();
                    // Al cerrar (con la X, desde el menú o al apagar Windows): se suelta el candado y se borran los archivos
                    Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                        try { if (candado != null) candado.release(); } catch (Throwable ignored) { }
                        try { if (canalCandado != null) canalCandado.close(); } catch (Throwable ignored) { }
                        new File(carpetaCandado(), "abierto.puerto").delete();
                        f.delete();
                    }, "SoltarCandado"));
                    return true;
                }
                Thread.sleep(500);
            }
            return false;
        } catch (Throwable t) {
            System.err.println("=== [INIT] Candado de una sola copia: " + t.getMessage());
            return true;
        }
    }

    /** La copia abierta escucha (solo en este ordenador) por si otra copia le pide que se ponga delante. */
    private static void escucharOtrasCopias() {
        try {
            java.net.ServerSocket ss = new java.net.ServerSocket(0, 5, java.net.InetAddress.getLoopbackAddress());
            java.nio.file.Files.writeString(new File(carpetaCandado(), "abierto.puerto").toPath(), String.valueOf(ss.getLocalPort()));
            Thread t = new Thread(() -> {
                while (true) {
                    try (java.net.Socket s = ss.accept()) {
                        s.setSoTimeout(3000);
                        String orden = new java.io.BufferedReader(new java.io.InputStreamReader(s.getInputStream(),
                                java.nio.charset.StandardCharsets.UTF_8)).readLine();
                        if ("MOSTRAR".equals(orden)) SwingUtilities.invokeLater(Main::ponerDelante);
                    } catch (Exception ignored) { }
                }
            }, "UnaSolaCopia");
            t.setDaemon(true);
            t.start();
        } catch (Exception e) {
            System.err.println("=== [INIT] No se puede escuchar a otras copias: " + e.getMessage());
        }
    }

    /** Pone delante la ventana de Bitácora 26 (y la saca de la barra de tareas si estaba minimizada). */
    private static void ponerDelante() {
        JFrame v = ventanaPrincipal;
        if (v == null) return;
        if ((v.getExtendedState() & java.awt.Frame.ICONIFIED) != 0) v.setExtendedState(v.getExtendedState() & ~java.awt.Frame.ICONIFIED);
        v.setVisible(true);
        v.setAlwaysOnTop(true);   // en Windows, así se pone delante de verdad
        v.toFront();
        v.requestFocus();
        v.setAlwaysOnTop(false);
    }

    /** Pide a la copia que ya está abierta que se ponga delante. Devuelve true si ha contestado. */
    private static boolean avisarALaQueEstaAbierta() {
        try {
            File fp = new File(carpetaCandado(), "abierto.puerto");
            if (!fp.isFile()) fp = new File(carpetaDatos(), "abierto.puerto");   // una versión antigua abierta
            int puerto = Integer.parseInt(java.nio.file.Files.readString(fp.toPath()).trim());
            try (java.net.Socket s = new java.net.Socket()) {
                s.connect(new java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), puerto), 2000);
                s.getOutputStream().write("MOSTRAR\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                s.getOutputStream().flush();
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @SuppressWarnings("unused")
    public static void main(String[] args) {
        // === PANTALLAS BAJAS (portátiles): toda la ventana al 70 % para que se vea entera ===
        if (ajustarTamanoPantalla(args)) return;

        // Bitácora 26 solo se abre una vez en cada ordenador: con dos copias abiertas, las dos escriben en la misma
        // base de datos y las dos sincronizan con el radioclub (entraban dos veces al FTP en cada vuelta).
        if (!cogerCandado()) {
            boolean traida = avisarALaQueEstaAbierta();
            JOptionPane.showMessageDialog(null,
                    "Bitácora 26 ya está abierto en este ordenador.\n\n"
                            + (traida ? "Te he traído delante la ventana que ya estaba abierta."
                                      : "Búscalo en la barra de tareas de Windows (abajo)."),
                    "Bitácora 26", JOptionPane.INFORMATION_MESSAGE);
            System.exit(0);
            return;
        }

        // 2.22: registro de lo que hace el programa (un archivo por día, 7 días) y envío de fallos
        Registro.iniciar();

        // === CARGA DE JACOB (busca la DLL junto a la aplicacion y en el directorio de trabajo) ===
        try {
            boolean cargada = false;
            for (File f : obtenerDllsJacob()) {
                if (!f.exists()) continue;
                try {
                    String ruta = f.getAbsolutePath();
                    System.out.println("=== [INIT] Cargando JACOB desde: " + ruta);
                    // JACOB leera esta propiedad y cargara exactamente esta DLL (evita que
                    // intente buscarla por nombre en java.library.path).
                    System.setProperty("jacob.dll.path", ruta);
                    System.load(ruta);
                    System.out.println("=== [INIT] JACOB cargado correctamente ===");
                    cargada = true;
                    break;
                } catch (Throwable t) {
                    System.err.println("=== [INIT] Fallo al cargar " + f + ": " + t.getMessage());
                    System.clearProperty("jacob.dll.path");
                }
            }

            if (!cargada) {
                System.err.println("=== [INIT] No se encontro la DLL de JACOB (" + DLL_X64 + " / " + DLL_X86 + ") en ninguna ruta conocida ===");
            }
        } catch (Throwable t) {
            System.err.println("=== [INIT] Error inesperado cargando JACOB ===");
            System.err.println("Detalle: " + t.getMessage());
        }

        // === INICIALIZACION DE LA BASE DE DATOS ===
        // La ruta es fija y la gestiona DatabaseManager. Solo hay que asegurarse
        // de que las tablas existan con el esquema actual.
        LibroGuardiaUI.DatabaseManager.inicializarBaseDatos();

        // === LANZAR INTERFAZ GRAFICA ===
        // Todas las ventanas con la barra de título y el marco de Bitácora 26 (antes de crear ninguna)
        try { EstiloB26.instalar(); VentanasB26.instalar(); } catch (Throwable t) { System.err.println("Barra propia no disponible: " + t.getMessage()); }
        if (Boolean.getBoolean("b26.diagnostico")) vigilarLentitud();
        javax.swing.SwingUtilities.invokeLater(() -> {
            LibroGuardiaUI ventana = new LibroGuardiaUI();
            ventanaPrincipal = ventana;
            ventana.setVisible(true);
        });
    }

    /**
     * Diagnóstico (solo con -Db26.diagnostico=true, desde diagnostico_lentitud.bat): si la ventana se queda parada
     * más de 80 ms, apunta en Documentos\Libro de Guardia\lentitud.txt qué estaba haciendo en ese momento.
     */
    private static void vigilarLentitud() {
        Thread t = new Thread(() -> {
            java.io.File f = new java.io.File(System.getProperty("user.home"), "Documents" + java.io.File.separator + CarpetaDatos.NOMBRE + java.io.File.separator + "lentitud.txt");
            int apuntes = 0;
            try (java.io.PrintWriter pw = new java.io.PrintWriter(new java.io.FileWriter(f, java.nio.charset.StandardCharsets.UTF_8))) {
                pw.println("Diagnóstico de lentitud · " + java.time.LocalDateTime.now());
                pw.flush();
                while (apuntes < 300) {
                    final long[] hecho = {0};
                    long ini = System.nanoTime();
                    javax.swing.SwingUtilities.invokeLater(() -> hecho[0] = System.nanoTime());
                    Thread.sleep(80);
                    if (hecho[0] == 0) {
                        // La ventana sigue ocupada: qué está haciendo
                        Thread edt = null;
                        for (Thread x : Thread.getAllStackTraces().keySet()) if (x.getName().startsWith("AWT-EventQueue")) edt = x;
                        StringBuilder sb = new StringBuilder();
                        if (edt != null) for (StackTraceElement el : edt.getStackTrace()) { sb.append("    at ").append(el).append('\n'); if (sb.length() > 6000) break; }
                        while (hecho[0] == 0) Thread.sleep(5);
                        long ms = (hecho[0] - ini) / 1_000_000;
                        pw.println("---- " + java.time.LocalTime.now() + " · parada de " + ms + " ms");
                        pw.print(sb);
                        pw.flush();
                        apuntes++;
                    }
                    Thread.sleep(20);
                }
            } catch (Exception ignored) { }
        }, "VigilaLentitud");
        t.setDaemon(true);
        t.start();
    }

    // Por debajo de esta altura útil de pantalla (en puntos reales), todo se dibuja al 70 %
    private static final int ALTO_PANTALLA_BAJA = 900;
    private static final String ESCALA_PANTALLA_BAJA = "0.70";

    /**
     * En pantallas bajas (portátiles de 1366x768, 1600x900...) toda la ventana se dibuja al 70 %; en las demás, como siempre.
     * Lo elegido se guarda en la configuración (ESCALA_PANTALLA). Si la pantalla ha cambiado, se guarda lo nuevo y el
     * programa se vuelve a abrir solo una vez con el tamaño correcto. Devuelve true si esta copia debe terminar.
     */
    private static boolean ajustarTamanoPantalla(String[] args) {
        try {
            String guardada = LibroGuardiaUI.ConfigApp.get("ESCALA_PANTALLA", "").trim();
            // Desde la 1.46 la escala guardada (el 70 % de antes) ya no se aplica: la letra siempre al 100 %
            if (!guardada.isEmpty()) { LibroGuardiaUI.ConfigApp.put("ESCALA_PANTALLA", ""); return false; }
            java.awt.GraphicsConfiguration gc = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
            double escala = gc.getDefaultTransform().getScaleY();
            java.awt.Insets ins = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(gc);
            double altoReal = (gc.getBounds().height - ins.top - ins.bottom) * escala;
            // Desde el diseño para pantallas pequeñas (1.46) ya no se encoge al 70 %: se ve al 100 % con su diseño propio.
            // A quien lo tenía guardado al 70 % se le quita solo (se guarda "" y el programa se vuelve a abrir una vez).
            String quiere = "";
            if (quiere.equals(guardada)) return false;
            LibroGuardiaUI.ConfigApp.put("ESCALA_PANTALLA", quiere);
            System.out.println("=== [INIT] Pantalla: " + Math.round(altoReal) + " puntos de alto -> " + (quiere.isEmpty() ? "tamaño normal" : "al 70 %"));
            // Se vuelve a abrir el programa (solo con el programa empaquetado, y una sola vez)
            if ("1".equals(System.getenv("B26_REINICIO"))) return false;
            String exe = ProcessHandle.current().info().command().orElse("");
            String n = new File(exe).getName().toLowerCase();
            if (exe.isEmpty() || n.equals("java.exe") || n.equals("javaw.exe") || n.equals("java")) return false;
            List<String> orden = new ArrayList<>();
            orden.add(exe);
            for (String a : args) orden.add(a);
            ProcessBuilder pb = new ProcessBuilder(orden);
            pb.environment().put("B26_REINICIO", "1");
            pb.start();
            System.exit(0);
            return true;
        } catch (Throwable t) {
            System.err.println("=== [INIT] Tamaño de pantalla: " + t.getMessage());
            return false;
        }
    }

    /** DLLs candidatas, la que corresponde a la JVM en uso primero. */
    static List<File> obtenerDllsJacob() {
        // En una JVM de 64 bits hay que cargar la DLL x64; en una de 32, la x86.
        boolean jvm64 = !"32".equals(System.getProperty("sun.arch.data.model"));
        String[] nombres = jvm64 ? new String[]{DLL_X64, DLL_X86} : new String[]{DLL_X86, DLL_X64};

        List<File> carpetas = new ArrayList<>();
        try {
            // Carpeta donde esta el JAR (con jpackage: <app>\app)
            File codigo = new File(Main.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI());
            File carpetaApp = codigo.isFile() ? codigo.getParentFile() : codigo;
            carpetas.add(carpetaApp);
            carpetas.add(new File(carpetaApp, "app"));
            if (carpetaApp.getParentFile() != null) {
                carpetas.add(carpetaApp.getParentFile());
            }
        } catch (Throwable ignored) {
        }
        // Directorio de trabajo (al ejecutar desde IntelliJ es la raiz del proyecto)
        File userDir = new File(System.getProperty("user.dir", "."));
        carpetas.add(userDir);
        carpetas.add(new File(userDir, "app"));

        List<File> resultado = new ArrayList<>();
        for (String nombre : nombres) {
            for (File carpeta : carpetas) {
                resultado.add(new File(carpeta, nombre));
            }
        }
        return resultado;
    }
}
