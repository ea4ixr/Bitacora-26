import com.jacob.activeX.ActiveXComponent;
import com.jacob.com.Dispatch;
import com.jacob.com.ComThread;
import com.jacob.com.Variant;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.TitledBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.ItemEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Radioclub: compartir, papeles, socios, cargos, contraseñas y ordenadores */
class Radioclub {
    final LibroGuardiaUI app;   // la ventana principal

    Radioclub(LibroGuardiaUI app) {
        this.app = app;
    }

    // ===================== COMPARTIR CON EL RADIOCLUB (sincronización por una carpeta compartida) =====================
    // Cada ordenador escribe SOLO en su propio archivo (disp_xxxx.txt) lo que cambia, firmado con su llave; los demás lo leen.
    // Socios, cuotas, cargos y datos del radioclub llevan además la firma de un administrador: sin ella, se rechazan.
    private static final String CARPETA_SYNC = "Bitacora 26 - radioclub";
    private static final String[] CLAVES_RC_SYNC = {"RADIOCLUB_NOMBRE", "RADIOCLUB_IND_CB", "RADIOCLUB_IND_HF", "RADIOCLUB_IND_ESP", "RADIOCLUB_QTH", "RADIOCLUB_GRID", "RADIOCLUB_WEB", "RC_DIP_FTP", "RC_DIP_DRIVE", "RC_DRIVE_RAIZ"};
    JLabel lblSync;
    private volatile String ultimoProblemaSync;
    // Avisos del FTP: un fallo suelto (la red del móvil, un corte) no debe pintar la barra de rojo.
    // Solo se avisa a partir del tercero seguido, y se dice a qué hora fue la última sincronización buena.
    private boolean avisoCuentaPulsable;
    private volatile int fallosSeguidosFtp;
    private volatile String horaUltimaSyncBuena = "";
    private static final int FALLOS_ANTES_DE_AVISAR = 3;
    private volatile boolean socioNuevoPorSync;
    private volatile java.security.KeyPair llaveDisp;
    /**
     * Candados pequeños propios (6-dic-2026): antes estas partes usaban el mismo candado que la sincronización, y la
     * ventana se quedaba congelada minutos esperando a que terminara la primera sincronización de un ordenador nuevo.
     */
    private final Object candadoLlave = new Object(), candadoArranques = new Object(), candadoPapeles = new Object();
    private final java.util.concurrent.atomic.AtomicBoolean syncEnCola = new java.util.concurrent.atomic.AtomicBoolean(false);

    boolean syncActivo() {
        return "1".equals(LibroGuardiaUI.ConfigApp.get("RC_SYNC_ACTIVO", "0")) && !LibroGuardiaUI.ConfigApp.get("RC_SYNC_CARPETA", "").isEmpty();
    }

    /** Texto de la barra de abajo sin la cuenta atrás (la cuenta atrás se le añade cada segundo). */
    private volatile String textoSyncBase = " ";
    /** Cuándo toca la próxima sincronización automática del radioclub. */
    private volatile long proximaSyncMs = System.currentTimeMillis() + 120_000;
    private javax.swing.Timer relojSync;

    /** Barra de abajo: «Radioclub: sincronizado 22:06 · próxima en 1:45» (solo socios con la sincronización puesta). */
    private void pintarCuentaAtras() {
        if (lblSync == null) return;
        String base = textoSyncBase == null ? " " : textoSyncBase;
        if (!syncActivo() || base.isBlank()) { lblSync.setText(base); return; }
        if (syncEnCola.get()) { lblSync.setText(base + " · sincronizando…"); return; }
        long seg = Math.max(0, (proximaSyncMs - System.currentTimeMillis() + 999) / 1000);
        lblSync.setText(base + " · próxima Sincronización en " + (seg / 60) + ":" + String.format("%02d", seg % 60));
    }

    void actualizarEstadoSync(String texto, Color color) {
        SwingUtilities.invokeLater(() -> {
            if (lblSync == null) return;
            textoSyncBase = texto == null ? " " : texto;
            if (relojSync == null) {
                relojSync = new javax.swing.Timer(1000, e -> pintarCuentaAtras());
                relojSync.start();
            }
            lblSync.setText(texto == null ? " " : texto);
            pintarCuentaAtras();
            lblSync.setForeground(color == null ? app.TEMA_TEXTO : color);
            boolean cuenta = texto != null && texto.contains("pulsa aquí");
            lblSync.setCursor(Cursor.getPredefinedCursor(cuenta ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
            lblSync.setToolTipText(texto != null && texto.contains("rechazados") ? textoRechazos()
                    : cuenta ? "Pulsa para crear tu cuenta de Bitácora 26 o entrar con la que ya tengas" : null);
            if (!avisoCuentaPulsable) {
                avisoCuentaPulsable = true;
                lblSync.addMouseListener(new java.awt.event.MouseAdapter() {
                    @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                        if (lblSync.getText() != null && lblSync.getText().contains("pulsa aquí")) app.cuentaB26.avisarSincronizarSinCuenta();
                    }
                });
            }
        });
    }

    /** Lanza la sincronización en segundo plano (si ya hay una en marcha, no se repite). */
    /**
     * Si se ha elegido la propia subcarpeta "Bitacora 26 - radioclub" (la que crea el programa),
     * se usa la carpeta de encima, que es la compartida de verdad.
     */
    private static String carpetaBaseSync(String carpeta) {
        if (carpeta == null) return "";
        String c = carpeta.trim();
        while (c.endsWith("\\") || c.endsWith("/")) c = c.substring(0, c.length() - 1);
        File f = new File(c);
        if (f.getName().equalsIgnoreCase(CARPETA_SYNC) && f.getParentFile() != null) return f.getParent();
        return c;
    }

    /** Nombre del archivo de este ordenador dentro de la carpeta compartida. */
    private String miFicheroSync() throws Exception {
        String miPub = java.util.Base64.getEncoder().encodeToString(llaveDispositivo().getPublic().getEncoded());
        return "disp_" + java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(miPub.getBytes(StandardCharsets.UTF_8))).substring(0, 16) + ".txt";
    }

    /**
     * Prepara la subcarpeta "Bitacora 26 - radioclub" y el archivo de este ordenador.
     * Devuelve null si se puede escribir, o el motivo (en palabras sencillas) si no.
     */
    private String prepararCarpetaSync(String carpeta) {
        if (carpeta == null || carpeta.isBlank()) return "no se ha elegido ninguna carpeta";
        carpeta = carpetaBaseSync(carpeta);
        File base = new File(carpeta);
        if (esAccesoDirectoDeRed(base))
            return "esa carpeta es un acceso directo de Windows (por ejemplo a un FTP), no una carpeta de verdad: "
                    + "los archivos se quedarían en este ordenador y no llegarían al FTP";
        if (!base.isDirectory()) return "no encuentro la carpeta " + carpeta;
        File dir = new File(base, CARPETA_SYNC);
        try {
            java.nio.file.Files.createDirectories(dir.toPath());
            java.nio.file.Files.write(new File(dir, miFicheroSync()).toPath(), new byte[0],
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
            return null;
        } catch (java.nio.file.AccessDeniedException ex) {
            return "Windows no deja escribir en " + dir.getPath() + " (sin permiso de escritura; si es una carpeta compartida "
                    + "de Drive, el dueño tiene que darte permiso de \"Editor\")";
        } catch (Exception ex) {
            return "no se puede escribir en " + dir.getPath() + " (" + ex.getClass().getSimpleName()
                    + (ex.getMessage() == null ? "" : ": " + ex.getMessage()) + ")";
        }
    }

    /** Las "ubicaciones de red" de Windows (FTP añadido en el Explorador) son carpetas falsas con un acceso directo dentro. */
    private static boolean esAccesoDirectoDeRed(File f) {
        String ruta = f.getAbsolutePath().toLowerCase();
        return ruta.contains("\\network shortcuts\\") || ruta.endsWith("\\network shortcuts")
                || ruta.startsWith("ftp:") || new File(f, "target.lnk").isFile();
    }

    private boolean periodicaArrancada;

    /** Mientras el programa está abierto, el radioclub y (2.43) mis ordenadores se sincronizan solos cada 2 minutos. */
    private void arrancarSyncPeriodica() {
        synchronized (candadoArranques) {
            if (periodicaArrancada) return;
            periodicaArrancada = true;
        }
        Thread t = new Thread(() -> {
            while (true) {
                try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
                // Mis ordenadores, con su propia cuenta: si no, un contacto del radioclub cada minuto lo dejaría siempre para luego
                if (System.currentTimeMillis() >= proximaSyncOpMs) {
                    proximaSyncOpMs = System.currentTimeMillis() + 120_000;
                    try { sincronizarMisOrdenadoresPronto(); } catch (Exception ignored) { }
                }
                if (System.currentTimeMillis() < proximaSyncMs) continue;
                proximaSyncMs = System.currentTimeMillis() + 120_000;
                try { if (syncActivo() && app.cuentaB26.sincronizarPermitido()) sincronizarPronto(); } catch (Exception ignored) { }
            }
        }, "SyncRadioclubCada2min");
        t.setDaemon(true);
        t.start();
    }

    /** Si llega un contacto mientras ya se está sincronizando, al terminar se vuelve a sincronizar para enviarlo. */
    private volatile boolean syncOtraVez;

    void sincronizarPronto() {
        if (!syncActivo()) return;
        if (!syncEnCola.compareAndSet(false, true)) { syncOtraVez = true; return; }
        Thread t = new Thread(() -> {
            try {
                do { syncOtraVez = false; sincronizarRadioclub(); } while (syncOtraVez);
            } finally { syncEnCola.set(false); proximaSyncMs = System.currentTimeMillis() + 120_000; }
        }, "SyncRadioclub");
        t.setDaemon(true);
        t.start();
    }

    boolean sincronizandoAhora() { return syncEnCola.get() || syncOpEnCola.get(); }

    /** 2.43: contacto recién guardado: al radioclub si es suyo y a mis otros ordenadores si está en mi log. En segundo plano. */
    void enviarContactoYa(boolean delRadioclub, int actividadNumeral) {
        if (delRadioclub || (actividadNumeral > 0 && esActividadDelRadioclub(actividadNumeral))) sincronizarPronto();
        if (!delRadioclub) sincronizarMisOrdenadoresPronto();
    }

    /** Cuándo toca la próxima sincronización automática de mis ordenadores. */
    private volatile long proximaSyncOpMs = System.currentTimeMillis() + 120_000;
    private volatile boolean syncOpOtraVez;

    /** Mis ordenadores, sola y sin molestar (con cada contacto y cada 2 minutos): la barra de abajo solo cambia al terminar. */
    void sincronizarMisOrdenadoresPronto() {
        if (!syncOpActivo() || !app.cuentaB26.sincronizarPermitido()) return;
        if (!syncOpEnCola.compareAndSet(false, true)) { syncOpOtraVez = true; return; }
        Thread t = new Thread(() -> {
            try {
                do { syncOpOtraVez = false; sincronizarMisOrdenadores(true); } while (syncOpOtraVez);
            } finally { syncOpEnCola.set(false); proximaSyncOpMs = System.currentTimeMillis() + 120_000; }
        }, "SyncMisOrdenadoresSola");
        t.setDaemon(true);
        t.start();
    }

    // ---- llaves ----
    private static byte[] derivar(char[] clave, String salB64) throws Exception {
        javax.crypto.SecretKeyFactory f = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        return f.generateSecret(new javax.crypto.spec.PBEKeySpec(clave, java.util.Base64.getDecoder().decode(salB64), 120_000, 256)).getEncoded();
    }

    /** Llaves nuevas de un cargo: {pública, privada cifrada con la contraseña, sal, PrivateKey} */
    private static Object[] crearLlavesCargo(char[] clave) {
        try {
            java.security.KeyPair kp = java.security.KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
            String sal2 = nuevaSal();
            byte[] iv = new byte[12];
            new java.security.SecureRandom().nextBytes(iv);
            javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
            c.init(javax.crypto.Cipher.ENCRYPT_MODE, new javax.crypto.spec.SecretKeySpec(derivar(clave, sal2), "AES"), new javax.crypto.spec.GCMParameterSpec(128, iv));
            byte[] ct = c.doFinal(kp.getPrivate().getEncoded());
            byte[] todo = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, todo, 0, iv.length);
            System.arraycopy(ct, 0, todo, iv.length, ct.length);
            java.util.Base64.Encoder b = java.util.Base64.getEncoder();
            return new Object[]{b.encodeToString(kp.getPublic().getEncoded()), b.encodeToString(todo), sal2, kp.getPrivate()};
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static java.security.PrivateKey abrirLlaveCargo(char[] clave, String privCifrada, String sal2) {
        try {
            byte[] todo = java.util.Base64.getDecoder().decode(privCifrada);
            javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
            c.init(javax.crypto.Cipher.DECRYPT_MODE, new javax.crypto.spec.SecretKeySpec(derivar(clave, sal2), "AES"), new javax.crypto.spec.GCMParameterSpec(128, todo, 0, 12));
            byte[] pk = c.doFinal(todo, 12, todo.length - 12);
            return java.security.KeyFactory.getInstance("Ed25519").generatePrivate(new java.security.spec.PKCS8EncodedKeySpec(pk));
        } catch (Exception e) {
            return null;
        }
    }

    /** Llave de este ordenador (se crea la primera vez y no sale de él). */
    java.security.KeyPair llaveDispositivo() throws Exception {
        java.security.KeyPair ya = llaveDisp;
        if (ya != null) return ya;
        synchronized (candadoLlave) { return llaveDispositivoCrear(); }
    }

    private java.security.KeyPair llaveDispositivoCrear() throws Exception {
        if (llaveDisp != null) return llaveDisp;
        java.security.KeyFactory kf = java.security.KeyFactory.getInstance("Ed25519");
        String pr = LibroGuardiaUI.ConfigApp.get("SYNC_DEV_PRIV", ""), pu = LibroGuardiaUI.ConfigApp.get("SYNC_DEV_PUB", "");
        if (pr.isEmpty() || pu.isEmpty()) {
            java.security.KeyPair kp = java.security.KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
            LibroGuardiaUI.ConfigApp.put("SYNC_DEV_PRIV", java.util.Base64.getEncoder().encodeToString(kp.getPrivate().getEncoded()));
            LibroGuardiaUI.ConfigApp.put("SYNC_DEV_PUB", java.util.Base64.getEncoder().encodeToString(kp.getPublic().getEncoded()));
            llaveDisp = kp;
        } else {
            llaveDisp = new java.security.KeyPair(
                    kf.generatePublic(new java.security.spec.X509EncodedKeySpec(java.util.Base64.getDecoder().decode(pu))),
                    kf.generatePrivate(new java.security.spec.PKCS8EncodedKeySpec(java.util.Base64.getDecoder().decode(pr))));
        }
        return llaveDisp;
    }

    static String firmar(java.security.PrivateKey k, String msg) throws Exception {
        java.security.Signature s = java.security.Signature.getInstance("Ed25519");
        s.initSign(k);
        s.update(msg.getBytes(StandardCharsets.UTF_8));
        return java.util.Base64.getEncoder().encodeToString(s.sign());
    }

    private static boolean verificar(String pubB64, String msg, String firmaB64) {
        try {
            if (pubB64 == null || pubB64.isEmpty() || firmaB64 == null || firmaB64.isEmpty()) return false;
            java.security.PublicKey pk = java.security.KeyFactory.getInstance("Ed25519")
                    .generatePublic(new java.security.spec.X509EncodedKeySpec(java.util.Base64.getDecoder().decode(pubB64)));
            java.security.Signature s = java.security.Signature.getInstance("Ed25519");
            s.initVerify(pk);
            s.update(msg.getBytes(StandardCharsets.UTF_8));
            return s.verify(java.util.Base64.getDecoder().decode(firmaB64));
        } catch (Exception e) {
            return false;
        }
    }

    // ---- datos en texto: "clave=valor&clave=valor" (ordenado, para que dos copias iguales den el mismo texto) ----
    static String codificar(java.util.SortedMap<String, String> m) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : m.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8)).append('=')
                    .append(URLEncoder.encode(e.getValue() == null ? "" : e.getValue(), StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    static java.util.SortedMap<String, String> decodificar(String s) {
        java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
        if (s == null || s.isEmpty()) return m;
        for (String par : s.split("&")) {
            int k = par.indexOf('=');
            if (k < 0) continue;
            m.put(java.net.URLDecoder.decode(par.substring(0, k), StandardCharsets.UTF_8), java.net.URLDecoder.decode(par.substring(k + 1), StandardCharsets.UTF_8));
        }
        return m;
    }

    private static String quitarNumeral(String nombreInterno) {
        int i = nombreInterno == null ? -1 : nombreInterno.lastIndexOf(" #");
        return i > 0 ? nombreInterno.substring(0, i) : (nombreInterno == null ? "" : nombreInterno);
    }

    /** Lo que hay ahora en este ordenador de cada tipo que se comparte: tipo -> (clave -> datos en texto). */
    private Map<String, Map<String, String>> estadoCompartido(Connection conn) throws Exception {
        Map<String, Map<String, String>> r = new LinkedHashMap<>();
        for (String t : new String[]{"ADMIN", "RCCLAVE", "PERM", "ROL", "CARGO", "VINC", "CLAVETEMP", "EXPUL", "RC", "LOGO", "SOCIO", "CUOTA", "ACT", "QSO", "OPER", "HOLA", "CB", "LISTACB"}) r.put(t, new LinkedHashMap<>());
        try (Statement st0 = conn.createStatement(); ResultSet rs0 = st0.executeQuery("SELECT op, sal, hash, f FROM rc_claves_temp")) {
            while (rs0.next()) {
                java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
                m.put("sal", rs0.getString(2)); m.put("hash", rs0.getString(3)); m.put("f", String.valueOf(rs0.getLong(4)));
                r.get("CLAVETEMP").put(rs0.getString(1), codificar(m));
            }
        }
        if (!LibroGuardiaUI.ConfigApp.get("RADIOCLUB_CLAVE_VER", "").isEmpty()) {   // huella de la contraseña del radioclub (no la contraseña)
            java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
            m.put("sal", LibroGuardiaUI.ConfigApp.get("RADIOCLUB_CLAVE_SAL", ""));
            m.put("ver", LibroGuardiaUI.ConfigApp.get("RADIOCLUB_CLAVE_VER", ""));
            r.get("RCCLAVE").put("RCCLAVE", codificar(m));
        }
        {   // Permisos de cada papel (solo los envía el PC Radioclub)
            java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
            for (String rol : ROLES_CON_PERMISOS) m.put(rol, permisosDeRol(rol));
            r.get("PERM").put("PERM", codificar(m));
        }
        String miMarcaV = miFicheroSync().substring(5, 21);
        try (Statement st0 = conn.createStatement(); ResultSet rs0 = st0.executeQuery("SELECT uuid, COALESCE(indicativo,''), COALESCE(nombre,''), grado, pub, COALESCE(priv,''), COALESCE(sal2,'') "
                + "FROM rc_cargos WHERE COALESCE(uuid,'') <> '' AND COALESCE(pub,'') <> ''")) {
            while (rs0.next()) {   // Cargos (Super Admin / Admin) de los socios
                java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
                m.put("ind", rs0.getString(2)); m.put("nom", rs0.getString(3)); m.put("grado", String.valueOf(rs0.getInt(4)));
                m.put("pub", rs0.getString(5)); m.put("priv", rs0.getString(6)); m.put("sal2", rs0.getString(7));
                r.get("CARGO").put(rs0.getString(1), codificar(m));
                String vinc = LibroGuardiaUI.ConfigApp.get("RC_VINC_" + rs0.getString(1), "");
                if (!vinc.isEmpty()) {   // este ordenador tiene activado ese cargo
                    java.util.SortedMap<String, String> v = new java.util.TreeMap<>();
                    v.put("cargo", rs0.getString(1)); v.put("s", vinc);
                    r.get("VINC").put(rs0.getString(1) + "/" + miMarcaV, codificar(v));
                }
            }
        }
        try (Statement st0 = conn.createStatement(); ResultSet rs0 = st0.executeQuery("SELECT dev, COALESCE(nota,''), COALESCE(rol,'ADMIN') FROM rc_admins WHERE hasta = 0")) {
            while (rs0.next()) {
                java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
                m.put("rol", rs0.getString(3));
                m.put("nota", rs0.getString(2));
                r.get("ROL").put(rs0.getString(1), codificar(m));
            }
        }
        try (Statement st0 = conn.createStatement(); ResultSet rs0 = st0.executeQuery("SELECT dev, COALESCE(nota,'') FROM rc_expulsados")) {
            while (rs0.next()) {
                java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
                m.put("nota", rs0.getString(2));
                r.get("EXPUL").put(rs0.getString(1), codificar(m));
            }
        }
        // Operadores de este ordenador que son socios del radioclub (para que el ordenador del radioclub los tenga)
        String miMarca = miFicheroSync().substring(5, 21);
        {   // Este ordenador se presenta (nombre del equipo y operador): así sale en "Ordenadores del radioclub"
            java.util.SortedMap<String, String> hola = new java.util.TreeMap<>();
            String eq = System.getenv("COMPUTERNAME");
            hola.put("eq", eq == null ? "" : eq);
            hola.put("op", app.operadorActual == null ? "" : app.operadorActual);
            String socInv = LibroGuardiaUI.ConfigApp.get("RC_SOCIO_INVITADO", "");
            if (!socInv.isEmpty()) {
                hola.put("soc", socInv);   // el socio para el que se hizo la clave de invitación
                // Sus datos (para que el PC Radioclub lo tenga en la lista de socios, tenga HF, CB o los dos)
                try {
                    String g = LibroGuardiaUI.ConfigApp.get("RC_INV_DATOS", "");
                    java.util.SortedMap<String, String> inv = g.isEmpty() ? new java.util.TreeMap<>() : decodificar(g);
                    String[] d = {inv.getOrDefault("shf", ""), inv.getOrDefault("scb", ""), inv.getOrDefault("snom", ""), inv.getOrDefault("sqth", ""), inv.getOrDefault("sgrid", "")};
                    String id = app.idOperador(d);
                    if (!id.isEmpty() && app.obtenerListaOperadores().contains(id)) {
                        String[] f = app.leerDatosOperador(id);
                        for (int k = 0; k < 5; k++) if (f[k] != null && !f[k].isBlank()) d[k] = f[k];
                    }
                    if (!app.idOperador(d).isEmpty()) {
                        hola.put("shf", d[0]); hola.put("scb", d[1]); hola.put("snom", d[2]); hola.put("sqth", d[3]); hola.put("sgrid", d[4]);
                    }
                } catch (Exception ignored) { }
            }
            r.get("HOLA").put(miMarca, codificar(hola));
        }
        for (String op : app.obtenerListaOperadores()) {
            if (!"1".equals(LibroGuardiaUI.ConfigApp.get("OPERADOR_FICHA_" + op + "_SOCIO", "0"))) continue;
            String[] f = app.leerDatosOperador(op);
            java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
            m.put("id", op); m.put("hf", f[0]); m.put("cb", f[1]); m.put("nom", f[2]); m.put("qth", f[3]); m.put("grid", f[4]);
            r.get("OPER").put(miMarca + "/" + op, codificar(m));
        }
        try (Statement st = conn.createStatement()) {
            // El ordenador del radioclub se da a conocer a los demás con su llave
            String admin = LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", "");
            if (!admin.isEmpty()) {
                java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
                m.put("pub", admin);
                r.get("ADMIN").put("ADMIN", codificar(m));
            }
            java.util.SortedMap<String, String> rc = new java.util.TreeMap<>();
            for (String k : CLAVES_RC_SYNC) rc.put(k, LibroGuardiaUI.ConfigApp.get(k, ""));
            r.get("RC").put("RC", codificar(rc));
            File logo = ficheroLogoRadioclub();   // el logo del radioclub también llega a todos
            if (logo.isFile() && logo.length() < 2_000_000) {
                java.util.SortedMap<String, String> lg = new java.util.TreeMap<>();
                lg.put("png", java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(java.nio.file.Files.readAllBytes(logo.toPath())));
                r.get("LOGO").put("LOGO", codificar(lg));
            }
            try (ResultSet rs = st.executeQuery("SELECT uuid, num, ind_hf, ind_cb, nombre, qth, COALESCE(cuenta,'') FROM socios WHERE COALESCE(uuid,'') <> ''")) {
                while (rs.next()) {
                    java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
                    m.put("num", String.valueOf(rs.getInt(2)));
                    m.put("hf", rs.getString(3) == null ? "" : rs.getString(3));
                    m.put("cb", rs.getString(4) == null ? "" : rs.getString(4));
                    m.put("nom", rs.getString(5) == null ? "" : rs.getString(5));
                    m.put("qth", rs.getString(6) == null ? "" : rs.getString(6));
                    if (!rs.getString(7).isBlank()) m.put("cta", rs.getString(7));   // solo si la tiene: así no cambia nada para los demás
                    r.get("SOCIO").put(rs.getString(1), codificar(m));
                }
            }
            try (ResultSet rs = st.executeQuery("SELECT s.uuid, c.anio, c.fecha_pago FROM socios_cuotas c JOIN socios s ON s.id = c.socio_id WHERE COALESCE(s.uuid,'') <> ''")) {
                while (rs.next()) {
                    java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
                    m.put("fecha", rs.getString(3) == null ? "" : rs.getString(3));
                    r.get("CUOTA").put(rs.getString(1) + "/" + rs.getInt(2), codificar(m));
                }
            }
            Map<String, String> puntos = new HashMap<>();
            try (ResultSet rs = st.executeQuery("SELECT actividad, tipo, valor, puntos FROM actividad_puntos ORDER BY actividad, tipo, valor")) {
                while (rs.next()) puntos.merge(rs.getString(1), rs.getString(2) + "\t" + rs.getString(3) + "\t" + rs.getInt(4) + "\n", String::concat);
            }
            try (ResultSet rs = st.executeQuery("SELECT uuid, nombre, tipo, operador_creador, umbral_bronce, umbral_plata, umbral_oro, cat6_nombre, cat6_umbral, "
                    + "fecha_creacion, banda_simple, modo_simple, indicativo_rc, numeral FROM actividades WHERE radioclub = 1 AND COALESCE(uuid,'') <> ''")) {
                while (rs.next()) {
                    java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
                    m.put("nombre", quitarNumeral(rs.getString(2)));
                    String[] n = {"tipo", "creador", "bronce", "plata", "oro", "cat6", "cat6u", "fecha", "banda", "modo", "indrc"};
                    for (int i = 0; i < n.length; i++) m.put(n[i], rs.getString(i + 3) == null ? "" : rs.getString(i + 3));
                    m.put("puntos", puntos.getOrDefault(rs.getString(2), ""));
                    r.get("ACT").put(rs.getString(1), codificar(m));
                }
            }
            try (ResultSet rs = st.executeQuery("SELECT q.uuid, q.operador, q.fecha, q.hora, q.indicativo, q.banda, q.modo, q.freq_tx, q.freq_rx, q.rst_sent, q.rst_rcvd, "
                    + "q.nombre, q.qth, q.grid, q.puntos, q.num_contactos, q.estacion, "
                    + "CASE WHEN a.uuid IS NOT NULL AND a.uuid <> '' THEN a.uuid ELSE COALESCE(q.act_uuid, '') END, COALESCE(q.modificado_por, ''), COALESCE(q.comentario, '') "
                    + "FROM qsos q LEFT JOIN actividades a ON q.actividad_numeral > 0 AND a.numeral = q.actividad_numeral "
                    + "WHERE q.radioclub = 1 AND COALESCE(q.uuid,'') <> ''")) {
                String[] n = {"op", "fecha", "hora", "ind", "banda", "modo", "ftx", "frx", "rsts", "rstr", "nom", "qth", "grid", "puntos", "num", "est", "act"};
                while (rs.next()) {
                    java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
                    for (int i = 0; i < n.length; i++) m.put(n[i], rs.getString(i + 2) == null ? "" : rs.getString(i + 2));
                    String mod = rs.getString(n.length + 2);
                    if (mod != null && !mod.isEmpty()) m.put("mod", mod);   // solo si se ha cambiado (así los demás no cambian)
                    String com = rs.getString(n.length + 3);
                    if (com != null && !com.isEmpty()) m.put("com", com);   // comentario, solo si lo hay
                    r.get("QSO").put(rs.getString(1), codificar(m));
                }
            }
        }
        // Lista BANDA CIUDADANA: se comparte con todos los socios (indicativo, nombre y QTH)
        // El mismo indicativo lo pueden usar varias personas: la primera va en nom/qth (como siempre, para que
        // las versiones antiguas lo sigan entendiendo) y las demás en n2/q2, n3/q3...
        java.util.Map<String, java.util.List<String[]>> porIndicativo = new java.util.LinkedHashMap<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT indicativo, nombre, qth FROM cb_directorio WHERE eliminado = 0 "
                     + "ORDER BY indicativo, nombre, qth")) {
            while (rs.next()) {
                String ind = app.txtCB(rs.getString(1));
                if (ind.isEmpty()) continue;
                porIndicativo.computeIfAbsent(ind, k -> new ArrayList<>())
                        .add(new String[]{app.txtCB(rs.getString(2)), app.txtCB(rs.getString(3))});
            }
        }
        // La lista ENTERA del radioclub, en un solo registro: es la que manda. Cuando cambia algo en el
        // ordenador del radioclub, este registro cambia y a todos los socios se les deja la lista igual que ésta.
        // Un superadministrador solo publica la lista entera si ya ha recibido alguna antes: así un ordenador
        // nuevo (con la lista casi vacía) no borra la de todos al empezar (fallo del 5-dic-2026).
        boolean puedePublicarLista = puedeEnviarListaCB(conn);
        // 12-dic-2026 (Javier): la lista entera SOLO se envía cuando se pulsa «Actualizar base de datos» en la vista
        // BANDA CIUDADANA y se dice que sí al aviso. Si no, se deja la última que se envió desde aquí (no hay nada nuevo
        // que mandar): aunque la lista de este ordenador se vacíe o se quiten fichas, el radioclub no cambia.
        // (El 8-dic un ordenador se quedó con 15 fichas y las mandó solo a todos.)
        if (puedePublicarLista && listaCBPorAceptar) listaCBUsadaEnEsta = true;   // 2.34: una propuesta aceptada manda la lista sola
        if (puedePublicarLista && !enviarListaCBPedido && !listaCBPorAceptar) {
            puedePublicarLista = false;
            try (PreparedStatement ps = conn.prepareStatement("SELECT datos FROM sync_pub WHERE tipo = 'LISTACB' AND clave = 'LISTACB'");
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getString(1) != null) r.get("LISTACB").put("LISTACB", rs.getString(1));
            } catch (Exception ignored) { }
        }
        if (puedePublicarLista) {
            StringBuilder todo = new StringBuilder();
            for (Map.Entry<String, java.util.List<String[]>> e : porIndicativo.entrySet())
                for (String[] g : e.getValue())
                    todo.append(e.getKey()).append('\u0001').append(g[0]).append('\u0001').append(g[1]).append('\n');
            java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
            m.put("n", String.valueOf(porIndicativo.size()));
            m.put("lista", todo.toString());
            r.get("LISTACB").put("LISTACB", codificar(m));
        }

        // 2.34: propuestas de indicativos de este ordenador y lo que ha decidido aquí un admin (aceptar / rechazar)
        Map<String, String[]> propAqui = new LinkedHashMap<>();   // indicativo → {nombre, qth, quien, f, estado, decidi}
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT indicativo, nombre, qth, quien, f, estado, decidi, aqui FROM cb_propuestas ORDER BY indicativo")) {
            while (rs.next()) {
                boolean aqui = rs.getInt(8) == 1, decidi = rs.getInt(7) == 1;
                String est = rs.getString(6);
                if ((aqui && "P".equals(est)) || (decidi && ("A".equals(est) || "R".equals(est))))
                    propAqui.put(app.txtCB(rs.getString(1)), new String[]{app.txtCB(rs.getString(2)), app.txtCB(rs.getString(3)),
                            rs.getString(4) == null ? "" : rs.getString(4), String.valueOf(rs.getLong(5)), est, decidi ? "1" : "0"});
            }
        } catch (Exception ignored) { }   // tabla aún sin crear
        for (Map.Entry<String, java.util.List<String[]>> e : porIndicativo.entrySet()) {
            java.util.List<String[]> gente = e.getValue();
            java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
            String[] pa = propAqui.get(e.getKey());
            if (pa != null && "1".equals(pa[5]) && "A".equals(pa[4])) { m.put("dec", "A"); m.put("op", pa[2]); }
            m.put("nom", gente.get(0)[0]);
            m.put("qth", gente.get(0)[1]);
            for (int i = 1; i < gente.size(); i++) {
                m.put("n" + (i + 1), gente.get(i)[0]);
                m.put("q" + (i + 1), gente.get(i)[1]);
            }
            r.get("CB").put(e.getKey(), codificar(m));
        }
        for (Map.Entry<String, String[]> e : propAqui.entrySet()) {
            if (porIndicativo.containsKey(e.getKey())) continue;   // ya está en la lista
            String[] pa = e.getValue();
            java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
            m.put("nom", pa[0]);
            m.put("qth", pa[1]);
            m.put("op", pa[2]);
            if ("P".equals(pa[4])) { m.put("prop", "1"); m.put("pf", pa[3]); }
            else if ("R".equals(pa[4]) && "1".equals(pa[5])) m.put("dec", "R");
            else continue;
            r.get("CB").put(e.getKey(), codificar(m));
        }
        return r;
    }

    private static String[] versionDe(Connection conn, String tipo, String clave) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement("SELECT f, dev FROM sync_ver WHERE tipo = ? AND clave = ?")) {
            ps.setString(1, tipo); ps.setString(2, clave);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? new String[]{String.valueOf(rs.getLong(1)), rs.getString(2)} : null; }
        }
    }

    private static void guardarVersion(Connection conn, String tipo, String clave, long f, String dev) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement("INSERT INTO sync_ver (tipo, clave, f, dev) VALUES (?, ?, ?, ?) "
                + "ON CONFLICT(tipo, clave) DO UPDATE SET f = excluded.f")) {
            ps.setString(1, tipo); ps.setString(2, clave); ps.setLong(3, f); ps.setString(4, dev);
            ps.executeUpdate();
        }
    }

    private static void guardarPublicado(Connection conn, String tipo, String clave, String datos) throws Exception {
        if (datos == null) {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM sync_pub WHERE tipo = ? AND clave = ?")) {
                ps.setString(1, tipo); ps.setString(2, clave); ps.executeUpdate();
            }
            return;
        }
        try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO sync_pub (tipo, clave, datos) VALUES (?, ?, ?)")) {
            ps.setString(1, tipo); ps.setString(2, clave); ps.setString(3, datos); ps.executeUpdate();
        }
    }

    /**
     * Sincroniza con la carpeta compartida: primero envía lo cambiado aquí y después recoge lo de los demás.
     * Devuelve sin hacer nada si no está activado.
     */
    synchronized void sincronizarRadioclub() {
        proximaSyncMs = System.currentTimeMillis() + 120_000;   // la cuenta atrás vuelve a empezar
        if (!syncActivo()) return;
        if (!app.cuentaB26.sincronizarPermitido()) {
            actualizarEstadoSync("Radioclub: parado. Hace falta una cuenta de Bitácora 26 (gratuita) · pulsa aquí para crearla",
                    new Color(255, 110, 90));
            return;
        }
        // Actualización obligatoria: con una versión más antigua que la mínima no se sincroniza con el radioclub
        if (!SwingUtilities.isEventDispatchThread()) app.comprobarVersionMinima();
        if (app.versionMinimaExigida != null) {
            actualizarEstadoSync("Radioclub: sin sincronizar. Actualiza el programa (hace falta la versión " + app.versionMinimaExigida + ")", new Color(255, 110, 90));
            return;
        }
        // Con una versión nueva sin instalar no se sincroniza: primero hay que actualizar
        String nuevaRc = app.versionNuevaSinInstalar();
        if (nuevaRc != null) {
            actualizarEstadoSync("Radioclub: sin sincronizar. Hay una versión nueva (" + nuevaRc + "): cierra y abre Bitácora 26 y acepta la actualización", new Color(255, 110, 90));
            return;
        }
        prepararCargos();   // quién es Super Admin / Admin: notas firmadas en la carpeta del radioclub (antes, el servidor)
        if (!syncPorFtp()) { sincronizarRadioclubEnCarpeta(); return; }
        // Por FTP: se trae lo nuevo del servidor a una copia en este ordenador, se sincroniza con ella y se sube lo de aquí
        try (LibroGuardiaUI.FtpSimple ftp = abrirFtpRadioclub()) {
            traerDelFtp(ftp);
            syncTerminoBien = false;
            sincronizarRadioclubEnCarpeta();
            if (syncTerminoBien) llevarAlFtp(ftp);
            if (syncTerminoBien) copiarDiplomasADrivePronto();   // 2.35
        } catch (Exception ex) {
            fallosSeguidosFtp++;
            String motivo = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            if (motivo.contains("no eres socio")) comprobarSiSigoSiendoSocio(true);
            if (fallosSeguidosFtp < FALLOS_ANTES_DE_AVISAR) {
                // Puede ser un corte de un momento: se vuelve a intentar en dos minutos y no se asusta a nadie
                System.out.println("[Radioclub FTP] intento fallido " + fallosSeguidosFtp + ": " + motivo);
                return;
            }
            actualizarEstadoSync("Radioclub (FTP): sin conexión desde hace un rato ("
                    + motivo + ")" + (horaUltimaSyncBuena.isEmpty() ? "" : " · última sincronización correcta a las " + horaUltimaSyncBuena),
                    new Color(255, 110, 90));
        }
    }

    private volatile boolean syncTerminoBien;
    private final List<String> rechazadasAhora = new ArrayList<>();
    private final Map<String, Integer> motivosRechazo = new LinkedHashMap<>();
    private String motivoRechazo = "";
    /** Motivos del último rechazo (para el aviso al pasar el ratón por la barra). */
    String textoRechazos() {
        if (motivosRechazo.isEmpty()) return null;
        StringBuilder b = new StringBuilder("<html><b>Rechazados en la última sincronización</b><br>");
        for (Map.Entry<String, Integer> e : motivosRechazo.entrySet()) b.append(e.getValue()).append(" · ").append(e.getKey()).append("<br>");
        return b.append("Se reintentan en 3 sincronizaciones y después se descartan.</html>").toString();
    }

    private static boolean syncPorFtp() { return "FTP".equals(LibroGuardiaUI.ConfigApp.get("RC_SYNC_TIPO", "CARPETA")); }

    /** Copia en este ordenador de lo que hay en el FTP (Documentos\\Libro de Guardia\\radioclub_ftp). */
    private static File carpetaEspejoFtp() {
        return new File(new File(LibroGuardiaUI.DatabaseManager.obtenerRutaActiva()).getParentFile(), "radioclub_ftp");
    }

    private static String origenFtp(String host, String puerto, String usuario, String carpeta) {
        return "ftp://" + usuario.trim() + "@" + host.trim().toLowerCase() + ":" + (puerto.isBlank() ? "21" : puerto.trim()) + "/" + carpeta.trim();
    }

    /**
     * El «FTP» del radioclub: un FTP de verdad o, si el servidor es «https://bitacora26.es», el servidor de Bitácora 26
     * por https (con la cuenta de este ordenador, sin usuario ni contraseña del FTP). El resto funciona igual.
     */
    static LibroGuardiaUI.FtpSimple nuevoAlmacenRC(String host, int puerto, boolean seguro) {
        if (AlmacenB26.es(host)) return new AlmacenB26(cuentaParaRC(), LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", ""));
        return new LibroGuardiaUI.FtpSimple(host, puerto, seguro);
    }

    /** ¿El radioclub se comparte por el servidor de Bitácora 26 (https)? */
    static boolean syncPorServidorB26() {
        return syncPorFtp() && AlmacenB26.es(LibroGuardiaUI.ConfigApp.get("RC_FTP_SERVIDOR", ""));
    }

    private LibroGuardiaUI.FtpSimple abrirFtpRadioclub() throws Exception {
        int puerto = 21;
        try { puerto = Integer.parseInt(LibroGuardiaUI.ConfigApp.get("RC_FTP_PUERTO", "21").trim()); } catch (Exception ignored) { }
        LibroGuardiaUI.FtpSimple f = nuevoAlmacenRC(LibroGuardiaUI.ConfigApp.get("RC_FTP_SERVIDOR", ""), puerto, "1".equals(LibroGuardiaUI.ConfigApp.get("RC_FTP_SEGURO", "0")));
        try {
            f.entrar(LibroGuardiaUI.ConfigApp.get("RC_FTP_USUARIO", ""), LibroGuardiaUI.ConfigApp.get("RC_FTP_CLAVE", ""));
            f.irACarpeta(LibroGuardiaUI.ConfigApp.get("RC_FTP_CARPETA", ""));
            f.irACarpeta(CARPETA_SYNC);
            return f;
        } catch (Exception ex) {
            f.close();
            throw ex;
        }
    }

    /** Baja del FTP la parte nueva de cada archivo (los archivos solo crecen). */
    private void traerDelFtp(LibroGuardiaUI.FtpSimple f) throws Exception {
        File dir = new File(carpetaEspejoFtp(), CARPETA_SYNC);
        java.nio.file.Files.createDirectories(dir.toPath());
        for (Map.Entry<String, Long> e : f.archivos().entrySet()) {
            String n = e.getKey();
            if (!n.startsWith("disp_") || !n.endsWith(".txt") || n.contains("/") || n.contains("\\") || n.contains("..")) continue;
            File local = new File(dir, n);
            long l = local.isFile() ? local.length() : 0;
            long r = e.getValue() == null || e.getValue() < 0 ? f.tamano(n) : e.getValue();
            if (r <= l) continue;
            byte[] b = f.bajar(n, l);
            java.nio.file.Files.write(local.toPath(), b, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        }
    }

    /** Sube al FTP lo que este ordenador ha añadido a su archivo. */
    private void llevarAlFtp(LibroGuardiaUI.FtpSimple f) throws Exception {
        String mio = miFicheroSync();
        File local = new File(new File(carpetaEspejoFtp(), CARPETA_SYNC), mio);
        if (!local.isFile()) return;
        byte[] todo = java.nio.file.Files.readAllBytes(local.toPath());
        long r = f.tamano(mio);
        if (r == todo.length) return;
        if (r > 0 && r < todo.length) f.anadir(mio, java.util.Arrays.copyOfRange(todo, (int) r, todo.length));
        else if (r < 0 || r == 0) f.subir(mio, todo);
    }

    /** Sincroniza con la carpeta (la compartida, o la copia del FTP). */
    private synchronized void sincronizarRadioclubEnCarpeta() {
        File dir = new File(carpetaBaseSync(LibroGuardiaUI.ConfigApp.get("RC_SYNC_CARPETA", "")), CARPETA_SYNC);
        String problema = prepararCarpetaSync(LibroGuardiaUI.ConfigApp.get("RC_SYNC_CARPETA", ""));
        if (problema != null) {
            actualizarEstadoSync("Radioclub: " + problema, new Color(255, 110, 90));
            ultimoProblemaSync = problema;
            return;
        }
        ultimoProblemaSync = null;
        socioNuevoPorSync = false;
        int enviados = 0, pendientes = 0, recibidos = 0, rechazados = 0, deshechos = 0;
        boolean hayCambiosRecibidos = false;
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
            java.security.KeyPair kp = llaveDispositivo();
            String miPub = java.util.Base64.getEncoder().encodeToString(kp.getPublic().getEncoded());
            String miFichero = "disp_" + java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(miPub.getBytes(StandardCharsets.UTF_8))).substring(0, 16) + ".txt";
            // Lo que no tenga identificador único, se le pone
            try (Statement st = conn.createStatement()) {
                st.execute("UPDATE socios SET uuid = lower(hex(randomblob(16))) WHERE uuid IS NULL OR uuid = ''");
                st.execute("UPDATE actividades SET uuid = lower(hex(randomblob(16))) WHERE uuid IS NULL OR uuid = ''");
                st.execute("UPDATE rc_cargos SET uuid = lower(hex(randomblob(16))) WHERE uuid IS NULL OR uuid = ''");
                st.execute("UPDATE qsos SET uuid = lower(hex(randomblob(16))) WHERE uuid IS NULL OR uuid = ''");
            }
            repararListaCB(conn);   // 2.19: si la lista de aquí se ha quedado muy corta, se vuelve a poner la del radioclub
            // La lista BANDA CIUDADANA ya NO se rellena sola aquí: si se hiciera, en cada sincronización
            // volverían a salir las fichas que se acaban de quitar a mano. Las fichas entran al guardar un
            // contacto nuevo de CB, al añadirlas o importarlas, y con el botón «Actualizar base de datos».
            boolean soyRadioclub = miPub.equals(LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", ""));
            String miRolAhora = rolDeOrdenador(conn, miPub, System.currentTimeMillis());
            boolean hayAdmin = !LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", "").isEmpty();

            // ---------- 1. RECOGER primero lo de los demás ----------
            // Siempre se lee antes de escribir (5-dic-2026): así un ordenador que lleva tiempo apagado o es nuevo
            // primero se pone al día con el servidor y solo después manda lo que de verdad ha cambiado aquí.
            progresoSync = 35;
            List<String> lineas = new ArrayList<>();
            try (Statement st = conn.createStatement()) { st.execute("CREATE TABLE IF NOT EXISTS sync_rech (id INTEGER PRIMARY KEY AUTOINCREMENT, linea TEXT)"); }
            try (Statement st = conn.createStatement()) { st.execute("ALTER TABLE sync_rech ADD COLUMN desde INTEGER"); } catch (Exception ignored) { }
            // Lo rechazado se reintenta en 3 sincronizaciones; después se descarta (y deja de avisarse).
            // "desde" guarda cuántas veces se ha intentado (de 1 a 3); los valores antiguos (fechas) cuentan como 3.
            try (Statement st = conn.createStatement()) { st.execute("DELETE FROM sync_rech WHERE COALESCE(desde, 0) >= 2"); }
            Map<String, Long> desdeRech = new HashMap<>();
            // Una sola vez (versión 1.42): se vuelve a leer todo desde el principio, para recuperar lo que antes se rechazó
            // y se daba por leído. Lo que ya está igual o más nuevo aquí no cambia.
            if (!"1".equals(LibroGuardiaUI.ConfigApp.get("RC_RELEER_V1", ""))) {
                try (Statement st = conn.createStatement()) { st.execute("DELETE FROM sync_leido"); }
                LibroGuardiaUI.ConfigApp.put("RC_RELEER_V1", "1");
            }
            // Lo rechazado antes se vuelve a intentar (por ejemplo, si entonces aún no se conocía el papel de quien lo mandó)
            try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT linea, COALESCE(desde, 0) FROM sync_rech ORDER BY id")) {
                while (rs.next()) { lineas.add(rs.getString(1)); desdeRech.put(rs.getString(1), rs.getLong(2)); }
            }
            try (Statement st = conn.createStatement()) { st.execute("DELETE FROM sync_rech"); }
            try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT linea FROM sync_pend ORDER BY id")) {
                while (rs.next()) lineas.add(rs.getString(1));
            }
            try (Statement st = conn.createStatement()) { st.execute("DELETE FROM sync_pend"); }
            File[] otros = dir.listFiles((x, n) -> n.startsWith("disp_") && n.endsWith(".txt") && !n.equals(miFichero));
            Map<String, Long> nuevasPos = new HashMap<>();
            if (otros != null) {
                java.util.Arrays.sort(otros);
                for (File fi : otros) {
                    long pos = 0;
                    try (PreparedStatement ps = conn.prepareStatement("SELECT pos FROM sync_leido WHERE fichero = ?")) {
                        ps.setString(1, fi.getName());
                        try (ResultSet rs = ps.executeQuery()) { if (rs.next()) pos = rs.getLong(1); }
                    }
                    if (fi.length() <= pos) continue;
                    byte[] b;
                    try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(fi, "r")) {
                        raf.seek(pos);
                        b = new byte[(int) (raf.length() - pos)];
                        raf.readFully(b);
                    }
                    int ultimo = -1;
                    for (int i = b.length - 1; i >= 0; i--) if (b[i] == '\n') { ultimo = i; break; }
                    if (ultimo < 0) continue;   // aún no ha llegado una línea completa
                    for (String l : new String(b, 0, ultimo, StandardCharsets.UTF_8).split("\n")) if (!l.isBlank()) lineas.add(l);
                    nuevasPos.put(fi.getName(), pos + ultimo + 1);
                }
            }
            // Todo en el orden en que se hizo (así, por ejemplo, se sabe quién era el ordenador del radioclub en cada momento)
            lineas = new ArrayList<>(lineas);
            lineas.sort(java.util.Comparator.comparingLong(l -> { try { return Long.parseLong(decodificar(l).getOrDefault("f", "0")); } catch (Exception e) { return 0L; } }));
            // Las notas que valen por su propia firma (de quién es cada ordenador, cambio de llave y notario) van primero:
            // así, al leer todo desde el principio, ya se sabe el papel de cada uno al comprobar lo que firmó (8-dic-2026)
            lineas.sort(java.util.Comparator.comparingInt(l -> { String t = ("&" + l + "&"); return t.contains("&t=PERS&") || t.contains("&t=LLAVE&") || t.contains("&t=NOTARIO&") ? 0 : 1; }));
            Set<String> tocados = new HashSet<>();
            boolean algunoAplicado = true;
            List<String> porAplicar = lineas;
            // Se repite mientras se vayan aplicando (por si una cuota llega antes que su socio)
            int totalLineas = Math.max(1, lineas.size()), vistas = 0;
            while (algunoAplicado && !porAplicar.isEmpty()) {
                algunoAplicado = false;
                List<String> esperando = new ArrayList<>();
                rechazadasAhora.clear();
                motivosRechazo.clear();
                conn.setAutoCommit(false);   // de 200 en 200: en un ordenador lento, aplicar todo el radioclub la primera vez es mucho más rápido
                int enTanda = 0;
                for (String l : porAplicar) {
                    vistas++;
                    progresoSync = 35 + Math.min(60, 60 * vistas / totalLineas);
                    boolean listaCB = ("&" + l + "&").contains("&t=LISTACB&");   // la lista CB guarda en su propia tanda (puede deshacerse entera si falla)
                    if (listaCB || ++enTanda >= 200) { conn.commit(); enTanda = 0; }
                    int r = aplicarLinea(conn, l, miPub, tocados);
                    if (listaCB) conn.commit();
                    if (r == 1) { recibidos++; algunoAplicado = true; hayCambiosRecibidos = true; }
                    else if (r == 0) esperando.add(l);
                    else if (r == -1) {
                        rechazados++; rechazadasAhora.add(l);
                        String quien = "";
                        try { String dv = decodificar(l).getOrDefault("dev", ""); quien = dv.length() > 8 ? " (ordenador …" + dv.substring(dv.length() - 8) + ")" : ""; } catch (Exception ignored) { }
                        motivosRechazo.merge(motivoRechazo + quien, 1, Integer::sum);
                    }
                }
                conn.commit();
                conn.setAutoCommit(true);
                porAplicar = esperando;
            }
            try (PreparedStatement ps = conn.prepareStatement("INSERT INTO sync_pend (linea) VALUES (?)")) {
                for (String l : porAplicar) { ps.setString(1, l); ps.executeUpdate(); }
            }
            // Lo rechazado se guarda para volver a intentarlo en la próxima sincronización (como mucho, lo último 5000)
            try (PreparedStatement ps = conn.prepareStatement("INSERT INTO sync_rech (linea, desde) VALUES (?, ?)")) {
                long hoy = System.currentTimeMillis();
                for (String l : rechazadasAhora) { ps.setString(1, l); Long d0 = desdeRech.get(l); ps.setLong(2, d0 == null || d0 <= 0 ? 1 : Math.min(3, d0 + 1)); ps.executeUpdate(); }
            }
            try (Statement st = conn.createStatement()) { st.execute("DELETE FROM sync_rech WHERE id NOT IN (SELECT id FROM sync_rech ORDER BY id DESC LIMIT 5000)"); }
            for (Map.Entry<String, Long> e : nuevasPos.entrySet()) {
                try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO sync_leido (fichero, pos) VALUES (?, ?)")) {
                    ps.setString(1, e.getKey()); ps.setLong(2, e.getValue()); ps.executeUpdate();
                }
            }
            // Contactos que llegaron antes que su actividad: se enganchan ahora
            try (Statement st = conn.createStatement()) {
                st.execute("UPDATE qsos SET actividad_numeral = (SELECT a.numeral FROM actividades a WHERE a.uuid = qsos.act_uuid), "
                        + "actividad = (SELECT a.nombre FROM actividades a WHERE a.uuid = qsos.act_uuid) "
                        + "WHERE COALESCE(act_uuid,'') <> '' AND EXISTS (SELECT 1 FROM actividades a WHERE a.uuid = qsos.act_uuid "
                        + "AND (qsos.actividad_numeral <> a.numeral OR COALESCE(qsos.actividad,'') <> a.nombre))");
            }
            // Lo recibido queda como "ya enviado", para no devolverlo como si fuera un cambio de aquí
            if (!tocados.isEmpty()) {
                Map<String, Map<String, String>> tras = estadoCompartido(conn);
                for (String tc : tocados) {
                    int k = tc.indexOf('|');
                    String tipo = tc.substring(0, k), clave = tc.substring(k + 1);
                    guardarPublicado(conn, tipo, clave, tras.getOrDefault(tipo, Map.of()).get(clave));
                }
            }
            // ---------- 2. ENVIAR lo que ha cambiado aquí (ya con lo de los demás recibido) ----------
            miRolAhora = rolDeOrdenador(conn, miPub, System.currentTimeMillis());   // lo recibido puede cambiar el papel
            progresoSync = 10;
            // Una sola vez: el ordenador del radioclub (o un Super Admin, ya con lo último recibido) vuelve a publicar
            // los datos del radioclub (nombre, indicativos...) para corregir copias antiguas en los socios
            String repub = LibroGuardiaUI.ConfigApp.get("RC_REPUBLICAR_V2", "");
            if ((soyRadioclub && !"1".equals(repub)) || ("SUPER".equals(miRolAhora) && "P".equals(repub))) {
                guardarPublicado(conn, "RC", "RC", null);
                LibroGuardiaUI.ConfigApp.put("RC_REPUBLICAR_V2", "1");
            }
            Map<String, Map<String, String>> ahora = estadoCompartido(conn);
            Map<String, Map<String, String>> antes = new HashMap<>();
            try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT tipo, clave, datos FROM sync_pub")) {
                while (rs.next()) antes.computeIfAbsent(rs.getString(1), x -> new HashMap<>()).put(rs.getString(2), rs.getString(3));
            }
            // Protección: si desde aquí se van a borrar muchos contactos del radioclub de golpe (por ejemplo, al volver a una
            // copia antigua de la base de datos), se pregunta antes. Si se dice que no, se recuperan aquí y no se borran en nadie.
            {
                Map<String, String> qAhora = ahora.getOrDefault("QSO", new HashMap<>()), qAntes = antes.getOrDefault("QSO", new HashMap<>());
                List<String> aBorrar = new ArrayList<>();
                for (String k : qAntes.keySet()) if (!qAhora.containsKey(k)) aBorrar.add(k);
                if (aBorrar.size() > LIMITE_BORRADO_MASIVO && !confirmarBorradoMasivo(aBorrar.size())) {
                    for (String k : aBorrar) {
                        try { aplicarEntidad(conn, "QSO", k, false, decodificar(qAntes.get(k)), miPub); } catch (Exception ignored) { }
                    }
                    hayCambiosRecibidos = true;
                    ahora = estadoCompartido(conn);
                }
            }
            StringBuilder salida = new StringBuilder();
            List<String[]> publicados = new ArrayList<>();   // {tipo, clave, datos o null}
            for (Map.Entry<String, Map<String, String>> t : ahora.entrySet()) {
                String tipo = t.getKey();
                Map<String, String> ant = antes.getOrDefault(tipo, new HashMap<>());
                Set<String> claves = new java.util.LinkedHashSet<>(t.getValue().keySet());
                claves.addAll(ant.keySet());
                for (String clave : claves) {
                    String datos = t.getValue().get(clave);
                    if (java.util.Objects.equals(datos, ant.get(clave))) continue;
                    if (tipo.equals("ADMIN") && !soyRadioclub) continue;   // solo el ordenador del radioclub se da a conocer
                    boolean borrar = datos == null;
                    String[] ver = versionDe(conn, tipo, clave);
                    String permiso = permisoNecesario(conn, tipo, borrar, ver, miPub, borrar ? new java.util.TreeMap<>() : decodificar(datos), clave);
                    if (tipo.equals("CB") && !borrar) permiso = ant.get(clave) != null ? "LISTACB" : null;   // aquí: ¿ya estaba en la lista compartida?
                    if ("?".equals(permiso)) continue;
                    // Lista BANDA CIUDADANA: lo que se quita de la lista en un ordenador sin permiso no se quita en los demás
                    if (tipo.equals("CB") && borrar && !rolTiene(miRolAhora, "LISTACB")) { guardarPublicado(conn, tipo, clave, null); continue; }
                    // 2.20 (16-dic-2026): una ficha de CB cambiada aquí sin permiso LISTACB tampoco se manda. Las fichas sueltas ya
                    // nadie las aplica (manda la lista entera), así que no se queda «pendiente» para siempre: se da por publicada.
                    // (A un socio le salían «7 pendientes» que eran fichas que la lista del radioclub le había corregido.)
                    if (tipo.equals("CB") && "LISTACB".equals(permiso) && !rolTiene(miRolAhora, "LISTACB")) { guardarPublicado(conn, tipo, clave, datos); continue; }
                    // Permisos y papeles de los ordenadores: solo los anuncia el PC Radioclub (los demás los reciben o los calculan)
                    if (tipo.equals("ROL") && !soyRadioclub) { guardarPublicado(conn, tipo, clave, datos); continue; }
                    if (tipo.equals("PERM") && !rolTiene(miRolAhora, "PERMISOS")) { guardarPublicado(conn, tipo, clave, datos); continue; }
                    boolean firmaAdmin = permiso != null;
                    if (tipo.equals("LOGO") && !rolTiene(miRolAhora, permiso)) { guardarPublicado(conn, tipo, clave, datos); continue; }
                    if (firmaAdmin && !rolTiene(miRolAhora, permiso)) {
                        String oficial = ant.get(clave);
                        if (oficial != null && !tipo.equals("RC") && hayAdmin) {
                            // Cambiado aquí sin permiso: se vuelve a dejar como está en el radioclub
                            if (aplicarEntidad(conn, tipo, clave, false, decodificar(oficial), miPub) == 1) { deshechos++; hayCambiosRecibidos = true; continue; }
                        } else if (oficial != null && tipo.equals("RC") && hayAdmin) {
                            aplicarEntidad(conn, tipo, clave, false, decodificar(oficial), miPub);
                            deshechos++; hayCambiosRecibidos = true; continue;
                        }
                        pendientes++;
                        continue;
                    }
                    long f = System.currentTimeMillis();
                    String d = borrar ? "" : datos;
                    String adm = firmaAdmin ? "RADIOCLUB" : "";
                    String msg = tipo + "\n" + clave + "\n" + f + "\n" + (borrar ? 1 : 0) + "\n" + d + "\n" + adm;
                    java.util.SortedMap<String, String> linea = new java.util.TreeMap<>();
                    linea.put("v", "1"); linea.put("t", tipo); linea.put("k", clave); linea.put("f", String.valueOf(f));
                    linea.put("del", borrar ? "1" : "0"); linea.put("d", d); linea.put("dev", miPub); linea.put("adm", adm);
                    linea.put("s", firmar(kp.getPrivate(), msg));
                    salida.append(codificar(linea)).append('\n');
                    publicados.add(new String[]{tipo, clave, datos});
                    guardarVersion(conn, tipo, clave, f, ver == null ? miPub : ver[1]);
                    enviados++;
                }
            }
            // Notas de cargos de este ordenador (ya firmadas y aplicadas aquí): van a la carpeta con lo demás
            long ultimaNota = 0;
            try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT id, linea FROM rc_notas_pend ORDER BY id")) {
                while (rs.next()) { salida.append(rs.getString(2)).append('\n'); ultimaNota = rs.getLong(1); enviados++; }
            }
            if (salida.length() > 0) {
                try (java.io.FileOutputStream fo = new java.io.FileOutputStream(new File(dir, miFichero), true)) {
                    fo.write(salida.toString().getBytes(StandardCharsets.UTF_8));
                }
                for (String[] pb : publicados) guardarPublicado(conn, pb[0], pb[1], pb[2]);
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM rc_notas_pend WHERE id <= ?")) { ps.setLong(1, ultimaNota); ps.executeUpdate(); }
            }

            if (porAplicar.size() > 0) pendientes += porAplicar.size();
            // Super Admin: tras recibir lo último, en la próxima sincronización vuelve a publicar los datos del radioclub
            if ("SUPER".equals(miRolAhora) && LibroGuardiaUI.ConfigApp.get("RC_REPUBLICAR_V2", "").isEmpty())
                LibroGuardiaUI.ConfigApp.put("RC_REPUBLICAR_V2", "P");
        } catch (Exception ex) {
            actualizarEstadoSync("Radioclub: error al sincronizar (" + ex.getMessage() + ")", new Color(255, 110, 90));
            return;
        }
        String hora = new java.text.SimpleDateFormat("HH:mm").format(new java.util.Date());
        if (listaCBUsadaEnEsta) { listaCBPorAceptar = false; listaCBUsadaEnEsta = false; }   // 2.34: la lista ya ha salido
        syncTerminoBien = true;
        fallosSeguidosFtp = 0;          // ha ido bien: el aviso rojo desaparece solo
        horaUltimaSyncBuena = hora;
        // Si todavía no tiene cuenta, se le recuerda con tiempo en vez de pararse de golpe un día
        int diasCuenta = -1;   // ya no hace falta cuenta para sincronizar (7-dic-2026)
        String txt = "Radioclub: sincronizado " + hora
                + (recibidos > 0 ? " · recibidos " + recibidos : "") + (enviados > 0 ? " · enviados " + enviados : "")
                + (pendientes > 0 ? " · " + pendientes + " pendientes" : "") + (rechazados > 0 ? " · " + rechazados + " rechazados" : "")
                + (deshechos > 0 ? " · " + deshechos + " cambios sin permiso deshechos" : "")
                + (diasCuenta > 0 ? " · te quedan " + diasCuenta + (diasCuenta == 1 ? " día" : " días")
                   + " para crear tu cuenta (gratuita) · pulsa aquí" : "");
        actualizarEstadoSync(txt, rechazados > 0 ? new Color(255, 110, 90)
                : (pendientes > 0 || diasCuenta > 0) ? app.TEMA_AMBAR : app.cat.VERDE_ENCENDIDO);
        if (hayCambiosRecibidos) refrescarCuandoNoMoleste();
        SwingUtilities.invokeLater(this::ofrecerActivarCargo);
        subirClaveRCALaCuenta();   // la cuenta lleva el radioclub (para los demás ordenadores de la persona)
        repartirAccesosSocios();   // PC Radioclub: cada socio con cuenta recibe su acceso en el servidor (sin clave de invitación)
        comprobarSiSigoSiendoSocio(false);   // socio: si el radioclub le ha quitado, deja de sincronizar
        if (socioNuevoPorSync) {   // un operador se ha apuntado como socio desde su ordenador: se comparte ya el socio nuevo
            socioNuevoPorSync = false;
            Thread t = new Thread(() -> { try { Thread.sleep(1500); } catch (InterruptedException ignored) { } sincronizarPronto(); }, "SyncSocioNuevo");
            t.setDaemon(true);
            t.start();
        }
    }

    // ===================== SINCRONIZAR MIS ORDENADORES (el log de un operador en varios ordenadores) =====================
    // Igual que con el radioclub: cada ordenador escribe SOLO en su archivo (disp_xxxx.txt) lo que cambia y lee el de los demás,
    // en una carpeta en la nube (Drive, OneDrive...) o en un servidor FTP. Se sincronizan los contactos y actividades del
    // operador que NO son del radioclub (los del radioclub ya van por "Compartir con el radioclub").
    private static final String PREFIJO_CARPETA_SYNC_OP = "Bitacora 26 - operador ";
    JLabel lblSyncOp;

    private static String claveSyncOp(String op, String k) { return "OPERADOR_FICHA_" + op + "_SYNC_" + k; }

    private static boolean syncOpPorFtp(String op) { return "FTP".equals(LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "TIPO"), "CARPETA")); }

    static boolean syncOpActivo(String op) {
        if (op == null || op.isBlank() || !"1".equals(LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "ACTIVO"), "0"))) return false;
        return syncOpPorFtp(op) ? !LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "FTP_SERVIDOR"), "").isBlank()
                : !LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "CARPETA"), "").isBlank();
    }

    boolean syncOpActivo() { return syncOpActivo(app.operadorActual); }

    /** Nombre de la subcarpeta del operador (sin caracteres que Windows no admite). */
    private static String nombreCarpetaSyncOp(String op) {
        return PREFIJO_CARPETA_SYNC_OP + op.replaceAll("[\\\\/:*?\"<>|]", "-");
    }

    /** Si se ha elegido la propia subcarpeta del operador, se usa la de encima. */
    private static String carpetaBaseSyncOp(String carpeta, String op) {
        if (carpeta == null) return "";
        String c = carpeta.trim();
        while (c.endsWith("\\") || c.endsWith("/")) c = c.substring(0, c.length() - 1);
        File f = new File(c);
        if (f.getName().equalsIgnoreCase(nombreCarpetaSyncOp(op)) && f.getParentFile() != null) return f.getParent();
        return c;
    }

    /** Copia en este ordenador de lo que hay en el FTP del operador. */
    private static File carpetaEspejoFtpOp(String op) {
        return new File(new File(new File(LibroGuardiaUI.DatabaseManager.obtenerRutaActiva()).getParentFile(), "operador_ftp"),
                op.replaceAll("[\\\\/:*?\"<>|]", "-"));
    }

    private void actualizarEstadoSyncOp(String texto, Color color) {
        SwingUtilities.invokeLater(() -> {
            if (lblSyncOp == null) return;
            lblSyncOp.setText(texto == null ? " " : texto);
            lblSyncOp.setForeground(color == null ? app.TEMA_TEXTO : color);
        });
    }

    /** Prepara la carpeta del operador y el archivo de este ordenador. Devuelve null si se puede escribir, o el motivo. */
    private String prepararCarpetaSyncOp(File base, File dir) {
        if (esAccesoDirectoDeRed(base))
            return "esa carpeta es un acceso directo de Windows (por ejemplo a un FTP), no una carpeta de verdad";
        if (!base.isDirectory()) return "no encuentro la carpeta " + base.getPath();
        try {
            java.nio.file.Files.createDirectories(dir.toPath());
            java.nio.file.Files.write(new File(dir, miFicheroSync()).toPath(), new byte[0],
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
            return null;
        } catch (java.nio.file.AccessDeniedException ex) {
            return "Windows no deja escribir en " + dir.getPath();
        } catch (Exception ex) {
            return "no se puede escribir en " + dir.getPath() + " (" + ex.getClass().getSimpleName()
                    + (ex.getMessage() == null ? "" : ": " + ex.getMessage()) + ")";
        }
    }

    private LibroGuardiaUI.FtpSimple abrirFtpOp(String op) throws Exception {
        int puerto = 21;
        try { puerto = Integer.parseInt(LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "FTP_PUERTO"), "21").trim()); } catch (Exception ignored) { }
        LibroGuardiaUI.FtpSimple f = new LibroGuardiaUI.FtpSimple(LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "FTP_SERVIDOR"), ""), puerto, "1".equals(LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "FTP_SEGURO"), "0")));
        try {
            f.entrar(LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "FTP_USUARIO"), ""), LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "FTP_CLAVE"), ""));
            f.irACarpeta(LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "FTP_CARPETA"), ""));
            f.irACarpeta(nombreCarpetaSyncOp(op));
            return f;
        } catch (Exception ex) {
            f.close();
            throw ex;
        }
    }

    /** Baja del FTP la parte nueva de cada archivo a la carpeta local indicada (los archivos solo crecen). */
    private static void traerDelFtpA(LibroGuardiaUI.FtpSimple f, File dir) throws Exception {
        java.nio.file.Files.createDirectories(dir.toPath());
        for (Map.Entry<String, Long> e : f.archivos().entrySet()) {
            String n = e.getKey();
            if (!n.startsWith("disp_") || !n.endsWith(".txt") || n.contains("/") || n.contains("\\") || n.contains("..")) continue;
            File local = new File(dir, n);
            long l = local.isFile() ? local.length() : 0;
            long r = e.getValue() == null || e.getValue() < 0 ? f.tamano(n) : e.getValue();
            if (r <= l) continue;
            byte[] b = f.bajar(n, l);
            java.nio.file.Files.write(local.toPath(), b, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        }
    }

    /** Sube al FTP lo que este ordenador ha añadido a su archivo (desde la carpeta local indicada). */
    private void llevarAlFtpDesde(LibroGuardiaUI.FtpSimple f, File dir) throws Exception {
        String mio = miFicheroSync();
        File local = new File(dir, mio);
        if (!local.isFile()) return;
        byte[] todo = java.nio.file.Files.readAllBytes(local.toPath());
        long r = f.tamano(mio);
        if (r == todo.length) return;
        if (r > 0 && r < todo.length) f.anadir(mio, java.util.Arrays.copyOfRange(todo, (int) r, todo.length));
        else if (r <= 0) f.subir(mio, todo);
    }

    // ===================== Sincronizar ordenadores / radioclub con ventana de progreso =====================

    /** Lugar donde se dejan los archivos (QSL y diplomas) para mis otros ordenadores: una carpeta o el FTP. */
    private interface Almacen {
        Map<String, Long> lista() throws Exception;
        byte[] leer(String n) throws Exception;
        void escribir(String n, byte[] b) throws Exception;
    }

    private static final long MAX_ARCHIVO_SYNC = 15L * 1024 * 1024;

    /**
     * Copia entre mis ordenadores las QSL recibidas y los diplomas recibidos (solo añade: nunca borra nada).
     * Devuelve {enviados, recibidos}.
     */
    /** Con una versión nueva sin instalar no se sincroniza: en las ventanas de sincronizar se dice así. */
    private void exigirVersionAlDia() {
        String nv = app.versionNuevaSinInstalar();
        if (nv != null) throw new RuntimeException("no se sincroniza: hay una versión nueva (" + nv + "). Cierra y abre Bitácora 26 y acepta la actualización.");
    }

    private int[] sincronizarArchivosMisOrdenadores(String op, java.util.function.Consumer<String> aviso) throws Exception {
        return sincronizarArchivosMisOrdenadores(op, aviso, false);
    }

    /** soloDisenosQsl: solo las imágenes de «Diseñar mi QSL» (se hace sola en cada sincronización de mis ordenadores). */
    private int[] sincronizarArchivosMisOrdenadores(String op, java.util.function.Consumer<String> aviso, boolean soloDisenosQsl) throws Exception {
        exigirVersionAlDia();
        LibroGuardiaUI.FtpSimple ftp = null;
        try {
            Almacen al;
            if (syncOpPorFtp(op)) {
                final LibroGuardiaUI.FtpSimple f = ftp = abrirFtpOp(op);
                al = new Almacen() {
                    public Map<String, Long> lista() throws Exception { return f.archivos(); }
                    public byte[] leer(String n) throws Exception { return f.bajar(n, 0); }
                    public void escribir(String n, byte[] b) throws Exception { f.subir(n, b); }
                };
            } else {
                File dir = new File(carpetaBaseSyncOp(LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "CARPETA"), ""), op), nombreCarpetaSyncOp(op));
                java.nio.file.Files.createDirectories(dir.toPath());
                al = new Almacen() {
                    public Map<String, Long> lista() {
                        Map<String, Long> m = new HashMap<>();
                        File[] fs = dir.listFiles();
                        if (fs != null) for (File x : fs) if (x.isFile()) m.put(x.getName(), x.length());
                        return m;
                    }
                    public byte[] leer(String n) throws Exception { return java.nio.file.Files.readAllBytes(new File(dir, n).toPath()); }
                    public void escribir(String n, byte[] b) throws Exception { java.nio.file.Files.write(new File(dir, n).toPath(), b); }
                };
            }
            Map<String, Long> remoto = al.lista();
            int env = 0, rec = 0;
            java.util.List<Object[]> carpetas = new ArrayList<>();
            if (!soloDisenosQsl) {
                carpetas.add(new Object[]{"dip", CuentaBitacora.carpetaDiplomasRecibidos(), "diplomas"});
                carpetas.add(new Object[]{"qsl", CuentaBitacora.carpetaQslRecibidas(), "QSL"});
            }
            // Las imágenes de «Diseñar mi QSL» (una subcarpeta por cuenta): el diseño en sí ya viaja con la configuración
            Set<String> subDiseno = new java.util.TreeSet<>();
            File baseDiseno = CuentaBitacora.carpetaDisenosQsl();
            File[] subs = baseDiseno.listFiles(File::isDirectory);
            if (subs != null) for (File x : subs) if (x.getName().matches("[A-Z0-9_]{1,40}")) subDiseno.add(x.getName());
            for (String n : remoto.keySet()) {
                if (!n.startsWith("arch_qsld_")) continue;
                int k = n.indexOf("__", 10);
                if (k > 10 && n.substring(10, k).matches("[A-Z0-9_]{1,40}")) subDiseno.add(n.substring(10, k));
            }
            for (String sub : subDiseno) carpetas.add(new Object[]{"qsld_" + sub, new File(baseDiseno, sub), "diseño de QSL"});
            for (Object[] c : carpetas) {
                String pre = "arch_" + c[0] + "__";
                File loc = (File) c[1];
                if (!loc.isDirectory() && !loc.mkdirs()) continue;
                File[] fs = loc.listFiles(File::isFile);
                Set<String> locales = new HashSet<>();
                if (fs != null) for (File x : fs) locales.add(x.getName());
                // Enviar lo que falta allí
                if (fs != null) for (File x : fs) {
                    String n = pre + x.getName();
                    if (remoto.containsKey(n) || x.length() > MAX_ARCHIVO_SYNC || x.getName().startsWith(".") || x.getName().equalsIgnoreCase("desktop.ini")) continue;
                    aviso.accept("Enviando " + c[2] + ": " + x.getName());
                    try {
                        al.escribir(n, java.nio.file.Files.readAllBytes(x.toPath()));
                        if ("qsl".equals(c[0])) { String m = datosQslRecibida(x.getName()); if (m != null) al.escribir("arch_qslm__" + x.getName() + ".txt", m.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
                        env++;
                    } catch (Exception ignored) { }
                }
                // Recibir lo que falta aquí
                for (String n : remoto.keySet()) {
                    if (!n.startsWith(pre)) continue;
                    String nombre = n.substring(pre.length());
                    if (nombre.isEmpty() || nombre.contains("/") || nombre.contains("\\") || nombre.contains("..") || locales.contains(nombre)) continue;
                    aviso.accept("Recibiendo " + c[2] + ": " + nombre);
                    try {
                        java.nio.file.Files.write(new File(loc, nombre).toPath(), al.leer(n));
                        if ("qsl".equals(c[0]) && remoto.containsKey("arch_qslm__" + nombre + ".txt")) {
                            ponerQslRecibida(nombre, new String(al.leer("arch_qslm__" + nombre + ".txt"), java.nio.charset.StandardCharsets.UTF_8));
                        }
                        rec++;
                    } catch (Exception ignored) { }
                }
            }
            return new int[]{env, rec};
        } finally {
            if (ftp != null) try { ftp.close(); } catch (Exception ignored) { }
        }
    }

    /** Los datos de una QSL recibida (su fila en la base de datos), en texto, para llevarla a otro ordenador. */
    private static String datosQslRecibida(String fichero) {
        try (Connection c = LibroGuardiaUI.DatabaseManager.conectar(); PreparedStatement ps = c.prepareStatement(
                "SELECT de, cuenta, minuto, banda, modo, COALESCE(uuid_contacto,''), llegada, COALESCE(origen,'') FROM qsl_recibidas "
                + "WHERE LOWER(fichero) = LOWER(?) OR fichero LIKE ? OR fichero LIKE ? LIMIT 1")) {
            ps.setString(1, fichero); ps.setString(2, "%\\" + fichero); ps.setString(3, "%/" + fichero);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
                m.put("de", rs.getString(1)); m.put("cuenta", rs.getString(2)); m.put("minuto", String.valueOf(rs.getLong(3)));
                m.put("banda", rs.getString(4)); m.put("modo", rs.getString(5)); m.put("uuid", rs.getString(6)); m.put("llegada", String.valueOf(rs.getLong(7)));
                if (!rs.getString(8).isEmpty()) m.put("origen", rs.getString(8));   // eQSL o Carpeta: que no pase por una de Bitácora 26
                return codificar(m);
            }
        } catch (Exception e) { return null; }
    }

    /**
     * Apunta en la base de datos una QSL que ha llegado de otro ordenador (si no estaba ya). Solo con el nombre del
     * fichero, como todas las demás (2.01: antes se apuntaba la ruta entera y la QSL no se podía ver).
     */
    private static void ponerQslRecibida(String fichero, String datos) {
        try (Connection c = LibroGuardiaUI.DatabaseManager.conectar()) {
            try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM qsl_recibidas WHERE LOWER(fichero) = LOWER(?) OR fichero LIKE ? OR fichero LIKE ?")) {
                ps.setString(1, fichero); ps.setString(2, "%\\" + fichero); ps.setString(3, "%/" + fichero);
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) return; }
            }
            Map<String, String> m = decodificar(datos.trim());
            String origen = m.getOrDefault("origen", "");
            if (origen.isEmpty() && fichero.startsWith("eQSL_")) origen = "eQSL";
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO qsl_recibidas (fichero, de, cuenta, minuto, banda, modo, uuid_contacto, llegada, vista, origen) VALUES (?,?,?,?,?,?,?,?,1,?)")) {
                ps.setString(1, fichero); ps.setString(9, origen); ps.setString(2, m.getOrDefault("de", "")); ps.setString(3, m.getOrDefault("cuenta", ""));
                ps.setLong(4, Long.parseLong(m.getOrDefault("minuto", "0"))); ps.setString(5, m.getOrDefault("banda", "")); ps.setString(6, m.getOrDefault("modo", ""));
                ps.setString(7, m.getOrDefault("uuid", "")); ps.setLong(8, Long.parseLong(m.getOrDefault("llegada", String.valueOf(System.currentTimeMillis()))));
                ps.executeUpdate();
            }
        } catch (Exception ignored) { }
    }

    /** Ventana con barra de progreso. Los pasos se ejecutan en segundo plano, uno detrás de otro. */
    private void ventanaProgreso(String titulo, String[] nombresPasos, java.util.List<java.util.function.Function<java.util.function.Consumer<String>, String>> pasos, Runnable alTerminar) {
        JDialog d = new JDialog(app, titulo, Dialog.ModalityType.MODELESS);
        final double[] avance = {0};
        final boolean[] moviendo = {false};
        final int[] fase = {0};
        // Barra fina ámbar (sin el «100 %» encima)
        JComponent barra = new JComponent() {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int w = getWidth(), h = getHeight();
                g.setColor(new Color(62, 80, 108));
                g.fillRoundRect(0, 0, w, h, h, h);
                g.setColor(LibroGuardiaUI.TEMA_AMBAR);
                int lleno = (int) (w * avance[0]);
                g.fillRoundRect(0, 0, Math.max(h, lleno), h, h, h);
                if (moviendo[0] && lleno < w) {   // trocito que se mueve mientras trabaja el paso
                    int x = lleno + (fase[0] % Math.max(1, w - lleno));
                    g.fillRoundRect(Math.min(x, w - 40), 0, 40, h, h, h);
                }
                g.dispose();
            }
        };
        barra.setPreferredSize(new Dimension(440, 8));
        javax.swing.Timer anim = new javax.swing.Timer(40, e -> { fase[0] += 6; barra.repaint(); });
        anim.start();
        JLabel titulo2 = new JLabel("Sincronizando…");
        titulo2.setFont(new Font("Arial", Font.BOLD, 14));
        titulo2.setForeground(LibroGuardiaUI.TEMA_AMBAR);
        JLabel detalle = new JLabel(" ");
        detalle.setFont(new Font("Arial", Font.PLAIN, 12));
        detalle.setForeground(new Color(169, 186, 211));
        // Una fila por paso: … mientras espera, ✓ verde al terminar, ✗ roja si falla
        JLabel[] iconos = new JLabel[nombresPasos.length], notas = new JLabel[nombresPasos.length];
        JPanel lista = new JPanel(new GridLayout(nombresPasos.length, 1, 0, 2));
        lista.setOpaque(false);
        for (int i = 0; i < nombresPasos.length; i++) {
            JPanel f = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 3));
            f.setOpaque(false);
            iconos[i] = iconoPaso("…", new Color(55, 66, 84), new Color(169, 186, 211));
            JLabel n = new JLabel(nombresPasos[i]);
            n.setForeground(new Color(232, 238, 248));
            notas[i] = new JLabel("");
            notas[i].setFont(new Font("Arial", Font.PLAIN, 12));
            notas[i].setForeground(new Color(169, 186, 211));
            f.add(iconos[i]); f.add(n); f.add(notas[i]);
            lista.add(f);
        }
        JLabel ultima = new JLabel(" ");
        ultima.setFont(new Font("Arial", Font.PLAIN, 12));
        ultima.setForeground(new Color(169, 186, 211));
        JPanel caja = ControlEmisora.pasoEmisoras("");
        caja.remove(((BorderLayout) caja.getLayout()).getLayoutComponent(BorderLayout.NORTH));
        JPanel cuerpo = new JPanel();
        cuerpo.setOpaque(false);
        cuerpo.setLayout(new BoxLayout(cuerpo, BoxLayout.Y_AXIS));
        for (Component c0 : new Component[]{titulo2, Box.createVerticalStrut(8), barra, Box.createVerticalStrut(4), detalle, Box.createVerticalStrut(4), lista, Box.createVerticalStrut(4), ultima}) {
            JComponent c = (JComponent) c0; c.setAlignmentX(Component.LEFT_ALIGNMENT);
            cuerpo.add(c);
        }
        barra.setMaximumSize(new Dimension(Integer.MAX_VALUE, 8));
        caja.add(cuerpo, BorderLayout.CENTER);
        JButton cerrar = new JButton("Cerrar");
        cerrar.setEnabled(false);
        cerrar.setFont(cerrar.getFont().deriveFont(Font.BOLD));
        cerrar.addActionListener(e -> d.dispose());
        d.addWindowListener(new java.awt.event.WindowAdapter() { @Override public void windowClosed(java.awt.event.WindowEvent e) { anim.stop(); } });
        JPanel p = new JPanel(new BorderLayout(0, 0));
        p.setBorder(BorderFactory.createEmptyBorder(10, 12, 6, 12));
        p.add(caja, BorderLayout.CENTER);
        JPanel bot = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 10));
        bot.add(cerrar);
        p.add(bot, BorderLayout.SOUTH);
        d.setContentPane(p);
        d.pack();
        d.setSize(Math.max(480, d.getWidth()), d.getHeight());
        d.setLocationRelativeTo(app);
        d.setVisible(true);
        Thread t = new Thread(() -> {
            boolean algunFallo = false;
            for (int i = 0; i < pasos.size(); i++) {
                final int n = i;
                SwingUtilities.invokeLater(() -> {
                    titulo2.setText("Paso " + (n + 1) + " de " + pasos.size() + ": " + nombresPasos[n]);
                    moviendo[0] = true;
                    ponerIconoPaso(iconos[n], "…", new Color(97, 74, 20), LibroGuardiaUI.TEMA_AMBAR);
                });
                String r;
                try {
                    r = pasos.get(i).apply(txt -> SwingUtilities.invokeLater(() -> detalle.setText(txt)));
                } catch (Exception ex) {
                    r = "Error: " + (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage());
                }
                final String res = r == null ? "" : r;
                final boolean mal = res.toLowerCase().startsWith("error") || res.toLowerCase().startsWith("no ");
                algunFallo |= mal;
                SwingUtilities.invokeLater(() -> {
                    moviendo[0] = false;
                    avance[0] = (n + 1) / (double) pasos.size();
                    if (mal) ponerIconoPaso(iconos[n], "✗", new Color(110, 32, 32), new Color(255, 190, 190));
                    else ponerIconoPaso(iconos[n], "✓", new Color(31, 90, 58), new Color(191, 232, 204));
                    notas[n].setText(res.equalsIgnoreCase("hecho") || res.isEmpty() ? "" : "· " + res);
                    if (mal) notas[n].setForeground(new Color(255, 150, 150));
                    d.pack();
                    d.setSize(Math.max(480, d.getWidth()), d.getHeight());
                });
            }
            final boolean fallo = algunFallo;
            SwingUtilities.invokeLater(() -> {
                titulo2.setText(fallo ? "Sincronización terminada con algún problema" : "Sincronización terminada");
                detalle.setText(" ");
                detalle.setVisible(false);
                ultima.setText("Última: hoy " + java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")));
                anim.stop();
                barra.repaint();
                cerrar.setEnabled(true);
                d.pack();
                d.setSize(Math.max(480, d.getWidth()), d.getHeight());
                if (alTerminar != null) alTerminar.run();
            });
        }, "SyncConVentana");
        t.setDaemon(true);
        t.start();
    }

    private static final String[] PASOS_MIO = {"Contactos y actividades", "QSL y diplomas recibidos"};

    /** Los dos pasos de «lo mío» (mis ordenadores y lo que haya traído el móvil). */
    private void pasosDeLoMio(java.util.List<java.util.function.Function<java.util.function.Consumer<String>, String>> pasos) {
        String op = app.operadorActual == null ? "" : app.operadorActual.trim();
        pasos.add(av -> {
            av.accept("Enviando y recibiendo contactos y actividades…");
            exigirVersionAlDia();
            sincronizarMisOrdenadores();
            return "hecho";
        });
        pasos.add(av -> {
            try {
                int[] r = sincronizarArchivosMisOrdenadores(op, av);
                return r[0] + " enviados, " + r[1] + " recibidos";
            } catch (Exception ex) { throw new RuntimeException(ex.getMessage() == null ? ex.toString() : ex.getMessage(), ex); }
        });
    }

    private void pasoDelRadioclub(java.util.List<java.util.function.Function<java.util.function.Consumer<String>, String>> pasos) {
        pasos.add(av -> {
            av.accept("Datos del radioclub, socios, actividades, contactos y directorio CB…");
            exigirVersionAlDia();
            sincronizarRadioclub();
            return "hecho";
        });
    }

    /** 2.43: Archivo → Sincronizar: todo seguido, con ventana de progreso. Ya no abre después la de elegir actividades. */
    void sincronizarConVentana(boolean mio, boolean rc) {
        java.util.List<java.util.function.Function<java.util.function.Consumer<String>, String>> pasos = new ArrayList<>();
        java.util.List<String> nombres = new ArrayList<>();
        if (mio) { pasosDeLoMio(pasos); nombres.addAll(java.util.List.of(PASOS_MIO)); }
        if (rc) { pasoDelRadioclub(pasos); nombres.add("Todos los datos del radioclub"); }
        if (pasos.isEmpty()) return;
        ventanaProgreso("Sincronizar", nombres.toArray(new String[0]), pasos, this::refrescarTrasSincronizar);
    }

    /** 2.42: {actividades del radioclub que hay, cuántas no se ven en este ordenador}. */
    int[] actividadesRcTotalYOcultas() {
        int total = 0, ocultas = 0;
        inicializarActividadesRcVisibles();
        java.util.Set<String> vis = actividadesRcVisibles();
        try (Connection c = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT uuid FROM actividades WHERE COALESCE(radioclub,0) = 1 AND COALESCE(uuid,'') <> ''")) {
            while (rs.next()) { total++; if (!vis.contains(rs.getString(1))) ocultas++; }
        } catch (Exception ignored) { }
        return new int[]{total, ocultas};
    }

    // ================================================================ actividades del radioclub que se ven en este PC
    // Todas las actividades del radioclub siguen llegando y guardándose (así la sincronización no cambia y no se pierde nada);
    // en este PC solo se MUESTRAN las que el operador marca. En el ordenador del radioclub se ven siempre todas.

    private static final String CFG_ACT_VISIBLES = "RC_ACT_VISIBLES", CFG_ACT_INI = "RC_ACT_VISIBLES_INI";

    private java.util.Set<String> actividadesRcVisibles() {
        java.util.Set<String> r = new java.util.HashSet<>();
        for (String u : LibroGuardiaUI.ConfigApp.get(CFG_ACT_VISIBLES, "").split(",")) if (!u.isBlank()) r.add(u.trim());
        return r;
    }

    /** La primera vez (al actualizar a esta versión) se siguen viendo todas las que ya había. */
    private void inicializarActividadesRcVisibles() {
        if ("1".equals(LibroGuardiaUI.ConfigApp.get(CFG_ACT_INI, ""))) return;
        java.util.Set<String> r = new java.util.LinkedHashSet<>();
        try (Connection c = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT uuid FROM actividades WHERE COALESCE(radioclub,0) = 1 AND COALESCE(uuid,'') <> ''")) {
            while (rs.next()) r.add(rs.getString(1));
        } catch (Exception e) {
            return;
        }
        LibroGuardiaUI.ConfigApp.put(CFG_ACT_VISIBLES, String.join(",", r));
        LibroGuardiaUI.ConfigApp.put(CFG_ACT_INI, "1");
    }

    /** ¿Se muestra en este PC esta actividad? (las propias, siempre). */
    boolean actividadVisible(int radioclub, String uuid) {
        if (radioclub != 1 || uuid == null || uuid.isBlank() || esOrdenadorRadioclub() || soySuperRCRapido()) return true;
        inicializarActividadesRcVisibles();
        return actividadesRcVisibles().contains(uuid);
    }

    /**
     * Desplegable «Actividad» y ventana «Mis actividades»: cada uno ve solo las del radioclub que tiene encendidas, también el
     * PC Radioclub y los Super Admin (8-dic-2026, Javier: «eso lo podía ver y elegir todo el mundo»; y en «Mis actividades»,
     * para que no se borren por error). El buscador de diplomas no cambia.
     */
    boolean actividadEnDesplegable(int radioclub, String uuid) {
        if (radioclub != 1 || uuid == null || uuid.isBlank()) return true;
        inicializarActividadesRcVisibles();
        return actividadesRcVisibles().contains(uuid);
    }

    /** Quita de la vista de este PC una actividad del radioclub (no se borra de ningún sitio). */
    void ocultarActividadRc(String uuid) {
        inicializarActividadesRcVisibles();
        java.util.Set<String> vis = actividadesRcVisibles();
        vis.remove(uuid);
        LibroGuardiaUI.ConfigApp.put(CFG_ACT_VISIBLES, String.join(",", vis));
    }

    boolean soyOrdenadorRadioclub() { return esOrdenadorRadioclub(); }

    /** Al estrenar esta versión: si hay radioclub, se explica y se abre una vez la ventana para elegir actividades. */
    void preguntarActividadesTrasActualizar() {
        if ("1".equals(LibroGuardiaUI.ConfigApp.get("RC_ACT_PREGUNTADO", ""))) return;
        if (!radioclubConfigurado() || esOrdenadorRadioclub() || soySuperRCRapido()) { LibroGuardiaUI.ConfigApp.put("RC_ACT_PREGUNTADO", "1"); return; }
        int n = 0;
        try (Connection c = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM actividades WHERE COALESCE(radioclub,0) = 1 AND COALESCE(uuid,'') <> ''")) {
            if (rs.next()) n = rs.getInt(1);
        } catch (Exception e) {
            return;
        }
        LibroGuardiaUI.ConfigApp.put("RC_ACT_PREGUNTADO", "1");
        if (n == 0) return;
        JOptionPane.showMessageDialog(app, "Novedad: ahora eliges qué actividades del radioclub quieres ver en este ordenador.\n\n"
                        + "Las que desmarques desaparecen solo de aquí: en el ordenador del radioclub siguen\n"
                        + "intactas y puedes volver a marcarlas cuando quieras (Actividades → Gestionar Actividades → Actividades del Radioclub).\n\n"
                        + "No hace falta borrar ninguna actividad del radioclub: basta con desmarcarla.",
                "Actividades del radioclub", JOptionPane.INFORMATION_MESSAGE);
        elegirActividadesRadioclub();
    }

    /** Circulito de un paso (…, ✓ o ✗). */
    private static JLabel iconoPaso(String t, Color fondo, Color letra) {
        JLabel l = new JLabel(t, SwingConstants.CENTER) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor((Color) getClientProperty("fondo"));
                g2.fillOval(0, 0, getWidth() - 1, getHeight() - 1);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        l.setPreferredSize(new Dimension(20, 20));
        l.setFont(new Font("Dialog", Font.BOLD, 12));
        ponerIconoPaso(l, t, fondo, letra);
        return l;
    }

    private static void ponerIconoPaso(JLabel l, String t, Color fondo, Color letra) {
        l.setText(t);
        l.putClientProperty("fondo", fondo);
        l.setForeground(letra);
        l.repaint();
    }

    /** Ventana para marcar qué actividades del radioclub se ven en este PC. */
    void elegirActividadesRadioclub() {   // para todos, también el PC Radioclub y los Super Admin (8-dic-2026)
        inicializarActividadesRcVisibles();
        java.util.List<Object[]> filas = new ArrayList<>();
        try (Connection c = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT a.uuid, a.numeral, a.nombre, (SELECT COUNT(*) FROM qsos q WHERE q.actividad_numeral = a.numeral) "
                     + "FROM actividades a WHERE COALESCE(a.radioclub,0) = 1 AND COALESCE(a.uuid,'') <> '' ORDER BY a.numeral")) {
            java.util.Set<String> vis = actividadesRcVisibles();
            while (rs.next())
                filas.add(new Object[]{vis.contains(rs.getString(1)), rs.getInt(2) + " - " + app.nombreVisibleDeActividad(rs.getString(3)), rs.getInt(4), rs.getString(1)});
        } catch (Exception e) {
            return;
        }
        if (filas.isEmpty()) return;
        // Como en el boceto: una tarjeta por actividad con su interruptor y sus contactos
        JDialog d = new JDialog(app, "Actividades del radioclub en este ordenador", Dialog.ModalityType.APPLICATION_MODAL);
        boolean[] ver = new boolean[filas.size()];
        for (int i = 0; i < ver.length; i++) ver[i] = Boolean.TRUE.equals(filas.get(i)[0]);
        JPanel listaAct = new JPanel();
        listaAct.setOpaque(false);
        listaAct.setLayout(new BoxLayout(listaAct, BoxLayout.Y_AXIS));
        java.util.List<JComponent> tarjetas = new ArrayList<>();
        for (int i = 0; i < filas.size(); i++) {
            final int n = i;
            int cont = (Integer) filas.get(i)[2];
            String nombre = String.valueOf(filas.get(i)[1]).replaceFirst("^(\\d+) - ", "$1 · ");
            JComponent tarj = new JComponent() {
                @Override protected void paintComponent(Graphics g0) {
                    Graphics2D g = (Graphics2D) g0.create();
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    int w = getWidth(), h = getHeight();
                    g.setColor(new Color(27, 38, 56));
                    g.fillRoundRect(0, 2, w - 1, h - 5, 14, 14);
                    g.setColor(ver[n] ? LibroGuardiaUI.TEMA_AMBAR : new Color(62, 80, 108));
                    g.drawRoundRect(0, 2, w - 1, h - 5, 14, 14);
                    // interruptor
                    int sx = 12, sy = h / 2 - 9;
                    g.setColor(ver[n] ? LibroGuardiaUI.TEMA_AMBAR : new Color(62, 80, 108));
                    g.fillRoundRect(sx, sy, 34, 18, 18, 18);
                    g.setColor(new Color(232, 238, 248));
                    g.fillOval(ver[n] ? sx + 18 : sx + 2, sy + 2, 14, 14);
                    // nombre
                    g.setFont(new Font("Arial", Font.PLAIN, 13));
                    FontMetrics fm = g.getFontMetrics();
                    String et = cont + (cont == 1 ? " contacto" : " contactos");
                    Font fe = new Font("Arial", Font.PLAIN, 11);
                    int we = g.getFontMetrics(fe).stringWidth(et) + 16;
                    String nom = nombre;
                    int maxN = w - 60 - we - 16;
                    while (fm.stringWidth(nom) > maxN && nom.length() > 3) nom = nom.substring(0, nom.length() - 2);
                    if (!nom.equals(nombre)) nom = nom + "…";
                    g.setColor(new Color(232, 238, 248));
                    g.drawString(nom, 58, (h + fm.getAscent() - fm.getDescent()) / 2);
                    // etiqueta de contactos
                    g.setFont(fe);
                    FontMetrics fe2 = g.getFontMetrics();
                    int ex = w - we - 10, eh = 18, ey = h / 2 - eh / 2;
                    g.setColor(new Color(42, 58, 85));
                    g.fillRoundRect(ex, ey, we, eh, eh, eh);
                    g.setColor(new Color(169, 186, 211));
                    g.drawString(et, ex + 8, ey + (eh + fe2.getAscent() - fe2.getDescent()) / 2);
                    g.dispose();
                }
            };
            tarj.setPreferredSize(new Dimension(560, 40));
            tarj.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
            tarj.setAlignmentX(Component.LEFT_ALIGNMENT);
            tarj.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            tarj.setToolTipText(String.valueOf(filas.get(i)[1]));
            tarj.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mousePressed(java.awt.event.MouseEvent e) { ver[n] = !ver[n]; tarj.repaint(); }
            });
            tarjetas.add(tarj);
            listaAct.add(tarj);
            listaAct.add(Box.createVerticalStrut(4));
        }
        JPanel caja = ControlEmisora.pasoEmisoras("Qué actividades ves en este PC");
        JLabel ayuda = new JLabel("Las apagadas no se borran: siguen en el radioclub. Las nuevas llegan apagadas.");
        ayuda.setFont(new Font("Arial", Font.PLAIN, 12));
        ayuda.setForeground(new Color(169, 186, 211));
        JScrollPane spAct = new JScrollPane(listaAct);
        spAct.setOpaque(false);
        spAct.getViewport().setOpaque(false);
        spAct.setBorder(null);
        spAct.getVerticalScrollBar().setUnitIncrement(16);
        spAct.setPreferredSize(new Dimension(580, Math.min(8, filas.size()) * 44));
        JButton bTodas = new JButton("Ver todas"), bNinguna = new JButton("Ocultar todas"), bOk = new JButton("Aceptar"), bCancel = new JButton("Cancelar");
        bTodas.addActionListener(e -> { java.util.Arrays.fill(ver, true); listaAct.repaint(); });
        bNinguna.addActionListener(e -> { java.util.Arrays.fill(ver, false); listaAct.repaint(); });
        bCancel.addActionListener(e -> d.dispose());
        bOk.setBackground(new Color(34, 139, 34));
        bOk.setForeground(Color.WHITE);
        bOk.setFont(bOk.getFont().deriveFont(Font.BOLD));
        bOk.addActionListener(e -> {
            java.util.Set<String> vis = new java.util.LinkedHashSet<>();
            for (int i = 0; i < ver.length; i++) if (ver[i]) vis.add((String) filas.get(i)[3]);
            LibroGuardiaUI.ConfigApp.put(CFG_ACT_VISIBLES, String.join(",", vis));
            d.dispose();
            refrescarTrasSincronizar();
        });
        JPanel filaTodas = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filaTodas.setOpaque(false);
        filaTodas.add(bTodas); filaTodas.add(bNinguna);
        JPanel cuerpoAct = new JPanel(new BorderLayout(0, 8));
        cuerpoAct.setOpaque(false);
        cuerpoAct.add(ayuda, BorderLayout.NORTH);
        cuerpoAct.add(spAct, BorderLayout.CENTER);
        cuerpoAct.add(filaTodas, BorderLayout.SOUTH);
        caja.add(cuerpoAct, BorderLayout.CENTER);
        JPanel cont = new JPanel(new BorderLayout());
        cont.setBorder(BorderFactory.createEmptyBorder(10, 12, 0, 12));
        cont.add(caja, BorderLayout.CENTER);
        JPanel botones = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 10));
        botones.setBorder(BorderFactory.createEmptyBorder(0, 6, 4, 6));
        botones.add(bCancel); botones.add(bOk);
        d.add(cont, BorderLayout.CENTER);
        d.add(botones, BorderLayout.SOUTH);
        d.pack();
        d.setLocationRelativeTo(app);
        d.setVisible(true);
    }

    private final java.util.concurrent.atomic.AtomicBoolean syncOpEnCola = new java.util.concurrent.atomic.AtomicBoolean(false);
    JButton btnSincronizarOp;

    /**
     * Repasa las actividades del radioclub y cambia el indicativo que no corresponde a su banda:
     * las de banda ciudadana se quedan con el de CB y las demás con el de radioaficionado.
     * Se hace en segundo plano, y solo cambia las que están mal.
     */
    private void corregirIndicativosDeActividades() {
        if (!radioclubConfigurado()) return;
        Thread t = new Thread(() -> {
            String cb = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_CB", "").trim().toUpperCase();
            String hf = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_HF", "").trim().toUpperCase();
            if (cb.isEmpty() && hf.isEmpty()) return;
            int cambiadas = 0;
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
                java.util.List<Object[]> arreglos = new ArrayList<>();
                try (Statement st = conn.createStatement();
                     ResultSet rs = st.executeQuery("SELECT numeral, COALESCE(banda_simple,''), COALESCE(indicativo_rc,''), COALESCE(tipo,'SIMPLE') "
                             + "FROM actividades WHERE COALESCE(radioclub,0) = 1")) {
                    while (rs.next()) {
                        int num = rs.getInt(1);
                        String banda = rs.getString(2).trim().toUpperCase();
                        String ind = rs.getString(3).trim().toUpperCase();
                        if (banda.isEmpty() || ind.isEmpty()) continue;          // por puntos o sin indicativo: no se toca
                        boolean esCB = "CB".equals(banda);
                        boolean indEsCB = !cb.isEmpty() && ind.equals(cb);
                        if (esCB == indEsCB) continue;                            // ya está bien
                        String bueno = esCB ? cb : hf;                            // el ESPECIAL en HF se respeta (no entra aquí)
                        if (bueno.isEmpty() || bueno.equals(ind)) continue;       // no hay con qué arreglarlo
                        arreglos.add(new Object[]{bueno, num});
                    }
                }
                if (arreglos.isEmpty()) return;
                try (PreparedStatement ps = conn.prepareStatement("UPDATE actividades SET indicativo_rc = ? WHERE numeral = ?")) {
                    for (Object[] a : arreglos) { ps.setString(1, (String) a[0]); ps.setInt(2, (Integer) a[1]); ps.addBatch(); cambiadas++; }
                    ps.executeBatch();
                }
                System.out.println("[RADIOCLUB] actividades con el indicativo corregido segun su banda: " + cambiadas);
                SwingUtilities.invokeLater(this::actualizarModoRadioclubSegunSeleccion);
            } catch (Exception e) {
                System.err.println("No se pudieron repasar los indicativos de las actividades: " + e.getMessage());
            }
        }, "IndicativosActividades");
        t.setDaemon(true);
        t.start();
    }

    /** Cuánto lleva la sincronización que está en marcha (0 a 100), para la ventana del arranque. */
    volatile int progresoSync = 0;

    /**
     * Una sola vez: mete en la lista BANDA CIUDADANA los indicativos CB de los socios y de los operadores
     * que ya estaban guardados. Antes solo entraban al crearlos, así que los de siempre se habían quedado fuera.
     */
    private void completarListaCBUnaVez() {
        if (!LibroGuardiaUI.ConfigApp.get("CB_DIRECTORIO_COMPLETADO", "").isEmpty()) return;
        // Va en segundo plano y de una sola vez: si se hace aquí mismo, con muchos socios la ventana se queda pillada
        Thread t = new Thread(() -> {
            int puestos = 0;
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
                // 2.19 (16-dic-2026): si este ordenador ya ha recibido la lista del radioclub, la lista la manda el radioclub
                // y aquí no se mete nada (a un socio que perdió config.properties le dejó solo los socios, con acentos)
                try (Statement st = conn.createStatement();
                     ResultSet rs = st.executeQuery("SELECT 1 FROM sync_ver WHERE tipo = 'LISTACB' LIMIT 1")) {
                    if (rs.next()) { LibroGuardiaUI.ConfigApp.put("CB_DIRECTORIO_COMPLETADO", "1"); return; }
                } catch (Exception sinTabla) { /* sin sincronización todavía: se sigue */ }
                java.util.List<String[]> pendientes = new ArrayList<>();
                for (String id : app.obtenerListaOperadores()) {
                    String[] d = app.leerDatosOperador(id);
                    if (d != null && d.length >= 4 && !d[1].isBlank()) pendientes.add(d);
                }
                try (Statement st = conn.createStatement();
                     ResultSet rs = st.executeQuery("SELECT ind_hf, ind_cb, nombre, qth FROM socios WHERE ind_cb IS NOT NULL AND TRIM(ind_cb) <> ''")) {
                    while (rs.next()) pendientes.add(new String[]{
                            rs.getString(1) == null ? "" : rs.getString(1), rs.getString(2),
                            rs.getString(3) == null ? "" : rs.getString(3), rs.getString(4) == null ? "" : rs.getString(4)});
                } catch (Exception sinSocios) {
                    // en un ordenador sin radioclub no hay tabla de socios: no pasa nada
                }
                boolean antes = conn.getAutoCommit();
                conn.setAutoCommit(false);
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO cb_directorio (indicativo, nombre, qth, eliminado, corte) VALUES (?, ?, ?, 0, 0) "
                                + "ON CONFLICT(indicativo, nombre, qth) DO UPDATE SET eliminado = 0")) {
                    for (String[] d : pendientes) {
                        String cb = d[1] == null ? "" : d[1].trim().toUpperCase();
                        if (cb.isEmpty()) continue;
                        ps.setString(1, cb);
                        ps.setString(2, d[2] == null ? "" : d[2].trim().toUpperCase());
                        ps.setString(3, d[3] == null ? "" : d[3].trim().toUpperCase());
                        ps.addBatch();
                        puestos++;
                    }
                    ps.executeBatch();
                }
                conn.commit();
                conn.setAutoCommit(antes);
                LibroGuardiaUI.ConfigApp.put("CB_DIRECTORIO_COMPLETADO", "1");
                if (puestos > 0) System.out.println("[BANDA CIUDADANA] indicativos repasados: " + puestos);
            } catch (Exception e) {
                System.err.println("No se pudo completar la lista BANDA CIUDADANA: " + e.getMessage());
            }
        }, "CompletarListaCB");
        t.setDaemon(true);
        t.start();
    }

    /** Al arrancar: primero el radioclub y luego mis ordenadores (una detrás de otra), con una ventanita y una barra ámbar. */
    void sincronizarAlArrancar() {
        SyncWifi.arrancar(app);   // móviles emparejados por el WiFi de casa (solo si hay alguno)
        completarListaCBUnaVez();
        corregirIndicativosDeActividades();
        arrancarSyncPeriodica();
        boolean rc = syncActivo(), op = syncOpActivo();
        if (!rc && !op) return;
        if (!app.cuentaB26.sincronizarPermitido()) {   // sin cuenta: como antes, solo se avisa en la barra de abajo
            if (rc) sincronizarPronto();
            return;
        }
        JDialog d = new JDialog(app, "Bitácora 26", Dialog.ModalityType.MODELESS);
        d.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        JLabel texto = new JLabel("Preparando la sincronización…");
        texto.setFont(texto.getFont().deriveFont(Font.BOLD, 14f));
        texto.setForeground(LibroGuardiaUI.TEMA_AMBAR);
        JLabel detalle = new JLabel("Puedes seguir usando el programa mientras tanto.");
        detalle.setForeground(LibroGuardiaUI.TEMA_TEXTO);
        final int[] pct = {0};
        JComponent barra = new JComponent() {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int w = getWidth(), h = getHeight();
                g.setColor(LibroGuardiaUI.TEMA_CAMPO);
                g.fillRoundRect(0, 0, w, h, 10, 10);
                g.setColor(LibroGuardiaUI.TEMA_AMBAR);
                g.fillRoundRect(0, 0, (int) (w * pct[0] / 100.0), h, 10, 10);
                g.setColor(LibroGuardiaUI.TEMA_LINEA);
                g.drawRoundRect(0, 0, w - 1, h - 1, 10, 10);
                String t = pct[0] + " %";
                g.setFont(getFont().deriveFont(Font.BOLD, 13f));
                FontMetrics fm = g.getFontMetrics();
                g.setColor(pct[0] >= 50 ? new Color(30, 30, 30) : LibroGuardiaUI.TEMA_TEXTO);
                g.drawString(t, (w - fm.stringWidth(t)) / 2, (h + fm.getAscent() - fm.getDescent()) / 2);
                g.dispose();
            }
        };
        barra.setPreferredSize(new Dimension(420, 26));
        JPanel p = new JPanel(new GridLayout(3, 1, 0, 8));
        p.setBackground(LibroGuardiaUI.TEMA_FONDO);
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(LibroGuardiaUI.TEMA_LINEA),
                BorderFactory.createEmptyBorder(16, 18, 16, 18)));
        p.add(texto); p.add(barra); p.add(detalle);
        d.setContentPane(p);
        d.pack();
        d.setResizable(false);
        d.setLocationRelativeTo(app);
        javax.swing.Timer reloj = new javax.swing.Timer(150, e -> { pct[0] = Math.max(0, Math.min(100, progresoSync)); barra.repaint(); });
        d.setVisible(true);
        reloj.start();
        Thread t = new Thread(() -> {
            try {
                if (rc && syncEnCola.compareAndSet(false, true)) {
                    progresoSync = 0;
                    SwingUtilities.invokeLater(() -> texto.setText("Sincronizando datos con el radioclub…"));
                    try { sincronizarRadioclub(); } finally { syncEnCola.set(false); }
                    progresoSync = 100;
                    try { Thread.sleep(400); } catch (InterruptedException ignored) { }
                }
                if (op && syncOpEnCola.compareAndSet(false, true)) {
                    progresoSync = 0;
                    SwingUtilities.invokeLater(() -> {
                        texto.setText("Sincronizando mis ordenadores…");
                        if (btnSincronizarOp != null) { btnSincronizarOp.setEnabled(false); btnSincronizarOp.setText("Sincronizando…"); }
                    });
                    actualizarEstadoSyncOp("Mis ordenadores: sincronizando…", app.TEMA_TEXTO);
                    try { sincronizarMisOrdenadores(); } finally {
                        syncOpEnCola.set(false);
                        SwingUtilities.invokeLater(() -> {
                            if (btnSincronizarOp != null) { btnSincronizarOp.setEnabled(true); btnSincronizarOp.setText("Sincronizar"); }
                        });
                    }
                    progresoSync = 100;
                    try { Thread.sleep(400); } catch (InterruptedException ignored) { }
                }
            } finally {
                SwingUtilities.invokeLater(() -> { reloj.stop(); d.dispose(); });
            }
        }, "SyncAlArrancar");
        t.setDaemon(true);
        t.start();
    }

    /** Sincroniza mis ordenadores en segundo plano (al arrancar, con el botón o al activarlo). */
    void sincronizarMisOrdenadoresEnSegundoPlano() {
        if (!syncOpActivo()) return;
        if (!syncOpEnCola.compareAndSet(false, true)) { syncOpOtraVez = true; return; }
        if (btnSincronizarOp != null) { btnSincronizarOp.setEnabled(false); btnSincronizarOp.setText("Sincronizando…"); }
        actualizarEstadoSyncOp("Mis ordenadores: sincronizando…", app.TEMA_TEXTO);
        Thread t = new Thread(() -> {
            try { sincronizarMisOrdenadores(); } finally {
                syncOpEnCola.set(false);
                SwingUtilities.invokeLater(() -> {
                    if (btnSincronizarOp != null) { btnSincronizarOp.setEnabled(true); btnSincronizarOp.setText("Sincronizar"); }
                });
            }
        }, "SyncMisOrdenadores");
        t.setDaemon(true);
        t.start();
    }

    /** Tras sincronizar «mis ordenadores» (ya han llegado los datos de los otros ordenadores): el código de recuperación. */
    private void revisarCodigoRecuperacionEnUnRato() {
        SwingUtilities.invokeLater(() -> {
            javax.swing.Timer t = new javax.swing.Timer(4000, e -> revisarCodigoRecuperacion(true));
            t.setRepeats(false);
            t.start();
        });
    }

    /** Sincroniza el log del operador actual con sus otros ordenadores (si lo tiene activado). */
    void sincronizarMisOrdenadores() { sincronizarMisOrdenadores(false); }

    /** Fallos seguidos con el FTP en las automáticas: un corte de un momento no pone la barra en rojo (como en el radioclub). */
    private int fallosSeguidosOp;
    private boolean opHaIdoBien;

    /** sola = la automática, a mitad de sesión: no enseña avisos ni cambia la configuración que se está usando. */
    private synchronized void sincronizarMisOrdenadores(boolean sola) {
        String op = app.operadorActual;
        if (!syncOpActivo(op)) return;
        if (!app.cuentaB26.sincronizarPermitido()) return;   // sin cuenta (pasados los días de margen) no se sincroniza
        // Con una versión nueva sin instalar no se sincroniza: primero hay que actualizar
        String nuevaOp = app.versionNuevaSinInstalar();
        if (nuevaOp != null) {
            actualizarEstadoSyncOp("Mis ordenadores: sin sincronizar. Hay una versión nueva (" + nuevaOp + "): cierra y abre Bitácora 26 y acepta la actualización", new Color(255, 110, 90));
            return;
        }
        if (!syncOpPorFtp(op)) {
            if (sincronizarMisOrdenadoresEnCarpeta(op, new File(carpetaBaseSyncOp(LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "CARPETA"), ""), op)), sola)) {
                if (!sola) revisarCodigoRecuperacionEnUnRato();
                disenosQslAMisOrdenadores(op);
            }
            return;
        }
        boolean bien = false;
        try (LibroGuardiaUI.FtpSimple ftp = abrirFtpOp(op)) {
            File espejo = carpetaEspejoFtpOp(op);
            File dir = new File(espejo, nombreCarpetaSyncOp(op));
            traerDelFtpA(ftp, dir);
            if (sincronizarMisOrdenadoresEnCarpeta(op, espejo, sola)) {
                llevarAlFtpDesde(ftp, dir);
                if (!sola) revisarCodigoRecuperacionEnUnRato();
                bien = true;
                fallosSeguidosOp = 0;
                opHaIdoBien = true;
            }
        } catch (Exception ex) {
            if (sola && opHaIdoBien && ++fallosSeguidosOp < FALLOS_ANTES_DE_AVISAR) {
                System.out.println("[Mis ordenadores FTP] intento fallido " + fallosSeguidosOp + ": " + ex.getMessage());
                return;   // se vuelve a intentar en 2 minutos; en la barra se queda la hora de la última buena
            }
            actualizarEstadoSyncOp("Mis ordenadores (FTP): " + (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage()), new Color(255, 110, 90));
        }
        if (bien) disenosQslAMisOrdenadores(op);
    }

    private static long ultimosDisenosQslMs = 0;
    private static long ultimaFechaDisenosQsl = -1;

    /**
     * Los archivos van solos a mis otros ordenadores: las imágenes de «Diseñar mi QSL» (2.00) y, desde la 2.01, también
     * las QSL y los diplomas recibidos (antes solo con Archivo → Sincronizar, y si no se pulsaba, una QSL
     * de Bitácora 26 solo estaba en el ordenador que la bajó). Solo añade, nunca borra. Se mira como mucho cada
     * 10 minutos, o en seguida si en este ordenador ha cambiado algo de esas carpetas. Si falla, no molesta.
     */
    private void disenosQslAMisOrdenadores(String op) {
        long fecha = 0;
        java.util.List<File> carpetas = new ArrayList<>();
        File[] subs = CuentaBitacora.carpetaDisenosQsl().listFiles(File::isDirectory);
        if (subs != null) carpetas.addAll(java.util.Arrays.asList(subs));
        carpetas.add(CuentaBitacora.carpetaQslRecibidas());
        carpetas.add(CuentaBitacora.carpetaDiplomasRecibidos());
        for (File d : carpetas) {
            fecha = Math.max(fecha, d.lastModified());
            File[] fs = d.listFiles(File::isFile);
            if (fs != null) for (File x : fs) fecha = Math.max(fecha, x.lastModified() + x.length());
        }
        long ahora = System.currentTimeMillis();
        if (fecha == ultimaFechaDisenosQsl && ahora - ultimosDisenosQslMs < 10 * 60_000L) return;
        try {
            int[] r = sincronizarArchivosMisOrdenadores(op, t -> { }, false);
            ultimosDisenosQslMs = ahora;
            ultimaFechaDisenosQsl = fecha;
            if (r[1] > 0) System.out.println("Mis ordenadores: " + r[1] + " archivos recibidos (QSL, diplomas, diseños de QSL)");
        } catch (Exception ex) {
            System.err.println("Mis ordenadores: archivos: " + ex.getMessage());
        }
    }

    /** Lo que hay ahora en este ordenador del operador: tipo -> (uuid -> datos en texto). Primero las actividades. */
    static Map<String, Map<String, String>> estadoMisOrdenadores(Connection conn, String op) throws Exception {
        Map<String, Map<String, String>> r = new LinkedHashMap<>();
        r.put("ACT", new LinkedHashMap<>());
        r.put("QSO", new LinkedHashMap<>());
        // La configuración de este usuario (servicios online, operadores, emisoras, digitales...): ver ConfigSincronizada
        r.put("CFG", new LinkedHashMap<>(ConfigSincronizada.estado()));
        Map<String, String> puntos = new HashMap<>();
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT actividad, tipo, valor, puntos FROM actividad_puntos ORDER BY actividad, tipo, valor")) {
            while (rs.next()) puntos.merge(rs.getString(1), rs.getString(2) + "\t" + rs.getString(3) + "\t" + rs.getInt(4) + "\n", String::concat);
        }
        try (PreparedStatement ps = conn.prepareStatement("SELECT uuid, nombre, tipo, operador_creador, umbral_bronce, umbral_plata, umbral_oro, cat6_nombre, cat6_umbral, "
                + "fecha_creacion, banda_simple, modo_simple, indicativo_rc FROM actividades WHERE COALESCE(radioclub,0) = 0 AND COALESCE(uuid,'') <> '' "
                + "AND (operador_creador = ? OR COALESCE(operador_creador,'') = '')")) {
            ps.setString(1, op);
            try (ResultSet rs = ps.executeQuery()) {
                String[] n = {"tipo", "creador", "bronce", "plata", "oro", "cat6", "cat6u", "fecha", "banda", "modo", "indrc"};
                while (rs.next()) {
                    java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
                    m.put("nombre", quitarNumeral(rs.getString(2)));
                    for (int i = 0; i < n.length; i++) m.put(n[i], rs.getString(i + 3) == null ? "" : rs.getString(i + 3));
                    m.put("puntos", puntos.getOrDefault(rs.getString(2), ""));
                    r.get("ACT").put(rs.getString(1), codificar(m));
                }
            }
        }
        try (PreparedStatement ps = conn.prepareStatement("SELECT q.uuid, q.fecha, q.hora, q.indicativo, q.banda, q.modo, q.freq_tx, q.freq_rx, q.rst_sent, q.rst_rcvd, "
                + "q.nombre, q.qth, q.grid, q.puntos, q.num_contactos, q.estacion, COALESCE(a.uuid, ''), COALESCE(q.subido, 0), COALESCE(q.comentario, ''), "
                + "COALESCE(q.b26_qsl, 0), COALESCE(q.b26_conf, ''), COALESCE(q.modificado_por, '') "
                + "FROM qsos q LEFT JOIN actividades a ON q.actividad_numeral > 0 AND a.numeral = q.actividad_numeral "
                + "WHERE q.operador = ? AND COALESCE(q.radioclub,0) = 0 AND COALESCE(q.uuid,'') <> ''")) {
            ps.setString(1, op);
            try (ResultSet rs = ps.executeQuery()) {
                String[] n = {"fecha", "hora", "ind", "banda", "modo", "ftx", "frx", "rsts", "rstr", "nom", "qth", "grid", "puntos", "num", "est", "act", "sub"};
                while (rs.next()) {
                    java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
                    for (int i = 0; i < n.length; i++) m.put(n[i], rs.getString(i + 2) == null ? "" : rs.getString(i + 2));
                    String com = rs.getString(n.length + 2);
                    if (com != null && !com.isEmpty()) m.put("com", com);   // comentario, solo si lo hay
                    int qsl = rs.getInt(n.length + 3);   // confirmaciones (QSL de Bitácora 26, eQSL, LoTW, QRZ.com), solo si las hay
                    if (qsl != 0) m.put("qsl", String.valueOf(qsl));
                    String conf = rs.getString(n.length + 4), mod = rs.getString(n.length + 5);
                    if (conf != null && !conf.isEmpty()) m.put("conf", conf);   // con quién está confirmado en Bitácora 26
                    if (mod != null && !mod.isEmpty()) m.put("mod", mod);       // columna «Modificado»
                    r.get("QSO").put(rs.getString(1), codificar(m));
                }
            }
        }
        return r;
    }

    static Long versionOp(Connection conn, String op, String tipo, String clave) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement("SELECT f FROM sync_op_ver WHERE op = ? AND tipo = ? AND clave = ?")) {
            ps.setString(1, op); ps.setString(2, tipo); ps.setString(3, clave);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getLong(1) : null; }
        }
    }

    private static void guardarVersionOp(Connection conn, String op, String tipo, String clave, long f) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO sync_op_ver (op, tipo, clave, f) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, op); ps.setString(2, tipo); ps.setString(3, clave); ps.setLong(4, f); ps.executeUpdate();
        }
    }

    private static void guardarPublicadoOp(Connection conn, String op, String tipo, String clave, String datos) throws Exception {
        if (datos == null) {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM sync_op_pub WHERE op = ? AND tipo = ? AND clave = ?")) {
                ps.setString(1, op); ps.setString(2, tipo); ps.setString(3, clave); ps.executeUpdate();
            }
            return;
        }
        try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO sync_op_pub (op, tipo, clave, datos) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, op); ps.setString(2, tipo); ps.setString(3, clave); ps.setString(4, datos); ps.executeUpdate();
        }
    }

    /** Contacto o actividad que ya estaba en los dos ordenadores (por ejemplo, pasado antes con un ADI): uuid de aquí. */
    private static String aliasOp(Connection conn, String op, String tipo, String remoto) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement("SELECT local FROM sync_op_alias WHERE op = ? AND tipo = ? AND remoto = ?")) {
            ps.setString(1, op); ps.setString(2, tipo); ps.setString(3, remoto);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getString(1) : null; }
        }
    }

    private static void guardarAliasOp(Connection conn, String op, String tipo, String remoto, String local) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO sync_op_alias (op, tipo, remoto, local) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, op); ps.setString(2, tipo); ps.setString(3, remoto); ps.setString(4, local); ps.executeUpdate();
        }
    }

    /** Uuid de una actividad de otro ordenador en este (puede ser la misma o una que ya estaba aquí). */
    private static String actividadLocalOp(Connection conn, String op, String remoto) throws Exception {
        if (remoto == null || remoto.isEmpty()) return "";
        String a = aliasOp(conn, op, "ACT", remoto);
        return a != null ? a : remoto;
    }

    /**
     * Decide a qué fila de aquí corresponde lo recibido. Devuelve su uuid, o null si no se debe tocar
     * (por ejemplo, porque aquí es un contacto del radioclub o de otro operador).
     */
    private static String resolverLocalOp(Connection conn, String op, String tipo, String remoto, boolean borrar,
                                          java.util.SortedMap<String, String> x) throws Exception {
        String alias = aliasOp(conn, op, tipo, remoto);
        if (alias != null) return alias;
        if (tipo.equals("QSO")) {
            try (PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(operador,''), COALESCE(radioclub,0) FROM qsos WHERE uuid = ?")) {
                ps.setString(1, remoto);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) return rs.getString(1).equals(op) && rs.getInt(2) == 0 ? remoto : null;
                }
            }
            if (borrar) return remoto;
            // ¿Ya estaba aquí el mismo contacto (misma fecha, hora, indicativo, banda y modo)?
            try (PreparedStatement ps = conn.prepareStatement("SELECT uuid FROM qsos WHERE operador = ? AND COALESCE(radioclub,0) = 0 "
                    + "AND COALESCE(uuid,'') <> '' AND fecha = ? AND substr(COALESCE(hora,''), 1, 5) = substr(?, 1, 5) "
                    + "AND upper(COALESCE(indicativo,'')) = upper(?) AND upper(COALESCE(banda,'')) = upper(?) AND upper(COALESCE(modo,'')) = upper(?) "
                    + "AND uuid NOT IN (SELECT local FROM sync_op_alias WHERE op = ? AND tipo = 'QSO') LIMIT 1")) {
                ps.setString(1, op); ps.setString(2, x.getOrDefault("fecha", "")); ps.setString(3, x.getOrDefault("hora", ""));
                ps.setString(4, x.getOrDefault("ind", "")); ps.setString(5, x.getOrDefault("banda", "")); ps.setString(6, x.getOrDefault("modo", ""));
                ps.setString(7, op);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        guardarAliasOp(conn, op, tipo, remoto, rs.getString(1));
                        return rs.getString(1);
                    }
                }
            }
            return remoto;
        }
        // ACT
        try (PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(radioclub,0) FROM actividades WHERE uuid = ?")) {
            ps.setString(1, remoto);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1) == 0 ? remoto : null;
            }
        }
        if (borrar) return remoto;
        // ¿Ya estaba aquí una actividad con el mismo nombre y tipo?
        String nombre = x.getOrDefault("nombre", "");
        try (PreparedStatement ps = conn.prepareStatement("SELECT uuid, nombre FROM actividades WHERE COALESCE(radioclub,0) = 0 AND COALESCE(uuid,'') <> '' "
                + "AND COALESCE(tipo,'SIMPLE') = ? AND uuid NOT IN (SELECT local FROM sync_op_alias WHERE op = ? AND tipo = 'ACT')")) {
            ps.setString(1, x.getOrDefault("tipo", "SIMPLE").isEmpty() ? "SIMPLE" : x.getOrDefault("tipo", "SIMPLE"));
            ps.setString(2, op);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (quitarNumeral(rs.getString(2)).equalsIgnoreCase(nombre)) {
                        guardarAliasOp(conn, op, tipo, remoto, rs.getString(1));
                        return rs.getString(1);
                    }
                }
            }
        }
        return remoto;
    }

    /** Deja aquí un contacto recibido de otro ordenador del operador. */
    private static void aplicarQsoOp(Connection conn, String op, String uuid, boolean borrar, java.util.SortedMap<String, String> x) throws Exception {
        if (borrar) {
            guardarEnPapelera(conn, uuid, "Otro ordenador mío");
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM qsos WHERE uuid = ? AND operador = ? AND COALESCE(radioclub,0) = 0")) {
                ps.setString(1, uuid); ps.setString(2, op); ps.executeUpdate();
            }
            return;
        }
        String actUuid = actividadLocalOp(conn, op, x.getOrDefault("act", ""));
        int numeral = 0;
        String actNombre = "";
        if (!actUuid.isEmpty()) {
            try (PreparedStatement ps = conn.prepareStatement("SELECT numeral, nombre FROM actividades WHERE uuid = ?")) {
                ps.setString(1, actUuid);
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) { numeral = rs.getInt(1); actNombre = rs.getString(2); } }
            }
        }
        boolean existe;
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM qsos WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) { existe = rs.next(); }
        }
        if (existe && "1".equals(x.get("corr"))) {
            // Contacto corregido en el móvil: solo se cambia lo que el móvil deja corregir. Lo demás (fecha, banda,
            // frecuencias, puntos de la actividad, confirmaciones, subido...) se queda como está aquí.
            try (PreparedStatement ps = conn.prepareStatement("UPDATE qsos SET indicativo = ?, nombre = ?, qth = ?, grid = ?, "
                    + "rst_sent = ?, rst_rcvd = ?, comentario = ? WHERE uuid = ?")) {
                ps.setString(1, x.getOrDefault("ind", "")); ps.setString(2, x.getOrDefault("nom", "")); ps.setString(3, x.getOrDefault("qth", ""));
                ps.setString(4, x.getOrDefault("grid", "")); ps.setString(5, x.getOrDefault("rsts", "")); ps.setString(6, x.getOrDefault("rstr", ""));
                ps.setString(7, x.getOrDefault("com", "")); ps.setString(8, uuid);
                ps.executeUpdate();
            }
            return;
        }
        String[] n = {"fecha", "hora", "ind", "banda", "modo", "ftx", "frx", "rsts", "rstr", "nom", "qth", "grid", "puntos", "num", "est"};
        String sql = existe
                ? "UPDATE qsos SET fecha = ?, hora = ?, indicativo = ?, banda = ?, modo = ?, freq_tx = ?, freq_rx = ?, rst_sent = ?, rst_rcvd = ?, "
                + "nombre = ?, qth = ?, grid = ?, puntos = ?, num_contactos = ?, estacion = ?, act_uuid = ?, actividad_numeral = ?, actividad = ?, subido = ?, "
                + "operador = ? WHERE uuid = ?"
                : "INSERT INTO qsos (fecha, hora, indicativo, banda, modo, freq_tx, freq_rx, rst_sent, rst_rcvd, nombre, qth, grid, puntos, num_contactos, "
                + "estacion, act_uuid, actividad_numeral, actividad, subido, operador, radioclub, uuid) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < n.length; i++) {
                String v = x.getOrDefault(n[i], "");
                if (n[i].equals("puntos") || n[i].equals("num")) {
                    int num;
                    try { num = v.isEmpty() ? (n[i].equals("num") ? 1 : 0) : Integer.parseInt(v.trim()); } catch (NumberFormatException e) { num = 0; }
                    ps.setInt(i + 1, num);
                } else ps.setString(i + 1, v);
            }
            ps.setString(16, numeral > 0 ? "" : actUuid);   // solo si su actividad aún no ha llegado
            ps.setInt(17, numeral);
            ps.setString(18, numeral > 0 ? actNombre : "");
            ps.setInt(19, "1".equals(x.getOrDefault("sub", "0")) ? 1 : 0);
            ps.setString(20, op);
            ps.setString(21, uuid);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement("UPDATE qsos SET comentario = ? WHERE uuid = ?")) {
            ps.setString(1, x.getOrDefault("com", "")); ps.setString(2, uuid); ps.executeUpdate();
        }
        if (!x.getOrDefault("mod", "").isEmpty()) {   // columna «Modificado» (el móvil no la manda: entonces no se toca)
            try (PreparedStatement ps = conn.prepareStatement("UPDATE qsos SET modificado_por = ? WHERE uuid = ?")) {
                ps.setString(1, x.get("mod")); ps.setString(2, uuid); ps.executeUpdate();
            }
        }
        if (!x.getOrDefault("conf", "").isEmpty()) {   // confirmado en Bitácora 26: si aquí aún no lo sabe, se apunta
            try (PreparedStatement ps = conn.prepareStatement("UPDATE qsos SET b26_conf = ? WHERE uuid = ? AND COALESCE(b26_conf,'') = ''")) {
                ps.setString(1, x.get("conf")); ps.setString(2, uuid); ps.executeUpdate();
            }
        }
        // Confirmaciones: se suman a las de aquí, nunca se quitan. Si aquí hay alguna que el otro no tiene,
        // el contacto se le devuelve en esta misma sincronización, para que los dos acaben con todas.
        int llega;
        try { llega = Integer.parseInt(x.getOrDefault("qsl", "0").trim()); } catch (NumberFormatException e) { llega = 0; }
        try (PreparedStatement ps = conn.prepareStatement("UPDATE qsos SET b26_qsl = COALESCE(b26_qsl,0) | ? WHERE uuid = ?")) {
            ps.setInt(1, llega); ps.setString(2, uuid); ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(b26_qsl,0) FROM qsos WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getInt(1) != llega) synchronized (QSO_CON_MAS_CONFIRMACIONES) { QSO_CON_MAS_CONFIRMACIONES.add(uuid); }
            }
        }
    }

    /** Contactos recibidos a los que aquí se les han sumado confirmaciones que el otro ordenador no tenía: hay que devolvérselos. */
    private static final Set<String> QSO_CON_MAS_CONFIRMACIONES = new java.util.HashSet<>();

    /** Deja aquí una actividad recibida de otro ordenador del operador (como actividad propia, no del radioclub). */
    private static void aplicarActividadOp(Connection conn, String uuid, boolean borrar, java.util.SortedMap<String, String> x) throws Exception {
        int numeral = -1;
        String nombreAnt = null;
        try (PreparedStatement ps = conn.prepareStatement("SELECT numeral, nombre FROM actividades WHERE uuid = ? AND COALESCE(radioclub,0) = 0")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) { numeral = rs.getInt(1); nombreAnt = rs.getString(2); } }
        }
        if (borrar) {
            if (nombreAnt == null) return;
            try (PreparedStatement p1 = conn.prepareStatement("DELETE FROM actividad_puntos WHERE actividad = ?");
                 PreparedStatement p2 = conn.prepareStatement("DELETE FROM actividades WHERE uuid = ?")) {
                p1.setString(1, nombreAnt); p1.executeUpdate(); p2.setString(1, uuid); p2.executeUpdate();
            }
            LibroGuardiaUI.soltarContactosHuerfanos(conn, numeral);
            return;
        }
        if (nombreAnt == null) {
            try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT COALESCE(MAX(numeral), 0) + 1 FROM actividades")) {
                numeral = rs.next() ? rs.getInt(1) : 1;
            }
        }
        String nombre = x.getOrDefault("nombre", "ACTIVIDAD") + " #" + numeral;
        String[] campos = {"tipo", "creador", "bronce", "plata", "oro", "cat6", "cat6u", "fecha", "banda", "modo", "indrc"};
        if (nombreAnt == null) {
            try (PreparedStatement ps = conn.prepareStatement("INSERT INTO actividades (nombre, tipo, operador_creador, umbral_bronce, umbral_plata, umbral_oro, "
                    + "cat6_nombre, cat6_umbral, fecha_creacion, banda_simple, modo_simple, indicativo_rc, numeral, radioclub, uuid) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?)")) {
                ps.setString(1, nombre);
                for (int i = 0; i < campos.length; i++) ps.setString(i + 2, x.getOrDefault(campos[i], ""));
                ps.setInt(13, numeral);
                ps.setString(14, uuid);
                ps.executeUpdate();
            }
        } else {
            try (PreparedStatement ps = conn.prepareStatement("UPDATE actividades SET nombre = ?, tipo = ?, operador_creador = ?, umbral_bronce = ?, umbral_plata = ?, "
                    + "umbral_oro = ?, cat6_nombre = ?, cat6_umbral = ?, fecha_creacion = ?, banda_simple = ?, modo_simple = ?, indicativo_rc = ? WHERE uuid = ?")) {
                ps.setString(1, nombre);
                for (int i = 0; i < campos.length; i++) ps.setString(i + 2, x.getOrDefault(campos[i], ""));
                ps.setString(13, uuid);
                ps.executeUpdate();
            }
            if (!nombre.equals(nombreAnt)) {
                try (PreparedStatement ps = conn.prepareStatement("UPDATE qsos SET actividad = ? WHERE actividad_numeral = ?")) {
                    ps.setString(1, nombre); ps.setInt(2, numeral); ps.executeUpdate();
                }
            }
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM actividad_puntos WHERE actividad = ?")) { ps.setString(1, nombreAnt); ps.executeUpdate(); }
        }
        String puntos = x.getOrDefault("puntos", "");
        if (!puntos.isEmpty()) {
            try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO actividad_puntos (actividad, tipo, valor, puntos) VALUES (?, ?, ?, ?)")) {
                for (String fila : puntos.split("\n")) {
                    String[] c = fila.split("\t");
                    if (c.length < 3) continue;
                    ps.setString(1, nombre); ps.setString(2, c[0]); ps.setString(3, c[1]); ps.setInt(4, Integer.parseInt(c[2].trim()));
                    ps.executeUpdate();
                }
            }
        }
    }

    /** Aplica una línea recibida. Devuelve el uuid tocado aquí ("tipo|uuid"), o null si no se ha aplicado. */
    static String aplicarLineaOp(Connection conn, String op, String linea, String miMarca) {
        try {
            java.util.SortedMap<String, String> m = decodificar(linea);
            if (!op.equals(m.getOrDefault("op", ""))) return null;          // de otro operador
            if (miMarca.equals(m.getOrDefault("dev", ""))) return null;     // es mía
            String tipo = m.getOrDefault("t", ""), remoto = m.getOrDefault("k", ""), d = m.getOrDefault("d", "");
            boolean borrar = "1".equals(m.get("del"));
            long f = Long.parseLong(m.getOrDefault("f", "0"));
            if (tipo.equals("CFG")) {   // una opción de la configuración: gana el cambio más reciente
                if (!ConfigSincronizada.aplicar(remoto, borrar ? null : d, f)) return null;
                if (remoto.equals("EMISORAS") || remoto.equals("EMISORA_ACTIVA")) ControlEmisora.emisorasCambiadasFuera();
                return tipo + "|" + remoto;
            }
            if (!tipo.equals("QSO") && !tipo.equals("ACT") || remoto.isEmpty()) return null;
            java.util.SortedMap<String, String> x = decodificar(d);
            String local = resolverLocalOp(conn, op, tipo, remoto, borrar, x);
            if (local == null) return null;
            Long ver = versionOp(conn, op, tipo, local);
            if (ver != null && ver > f) return null;   // aquí hay algo más nuevo
            if (tipo.equals("QSO")) aplicarQsoOp(conn, op, local, borrar, x);
            else aplicarActividadOp(conn, local, borrar, x);
            guardarVersionOp(conn, op, tipo, local, f);
            return tipo + "|" + local;
        } catch (Exception ex) {
            System.err.println("Mis ordenadores: línea no aplicada: " + ex.getMessage());
            return null;
        }
    }

    // ================================================================ buzón con el móvil (bitacora26.es)
    // El móvil no puede usar la carpeta de Google Drive ni el FTP: lo que se cruza con él pasa por un buzón del servidor,
    // con las mismas líneas que se escriben en la carpeta. El servidor lo borra en cuanto se recoge (o a los 30 días).

    /** Cuenta de Bitácora 26 de este operador en este ordenador ("" si no tiene). */
    private static String cuentaBuzon(String op) {
        return "";   // 7-dic-2026: el móvil va por el Wi-Fi de casa (SyncWifi); el buzón del servidor ya no se usa
    }

    static String comprimirB64(String s) throws Exception {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        try (java.util.zip.GZIPOutputStream gz = new java.util.zip.GZIPOutputStream(bo)) { gz.write(s.getBytes(StandardCharsets.UTF_8)); }
        return java.util.Base64.getEncoder().encodeToString(bo.toByteArray());
    }

    static String descomprimirB64(String b64) throws Exception {
        try (java.util.zip.GZIPInputStream gz = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(java.util.Base64.getDecoder().decode(b64)))) {
            return new String(gz.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Recoge lo que han dejado los móviles. info[0] = móviles de la cuenta, info[1] = móviles que piden el LOG entero. */
    private List<String> buzonRecoger(String cuenta, List<Long> ids, int[] info) {
        List<String> lineas = new ArrayList<>();
        for (int vuelta = 0; vuelta < 10; vuelta++) {
            String[] r = app.cuentaB26.firmadoB26(cuenta, "buzon_recoger", "{}");
            if (!"200".equals(r[0])) return lineas;
            java.util.regex.Matcher mm = java.util.regex.Pattern.compile("\"moviles\"\\s*:\\s*(\\d+)").matcher(r[1]);
            if (mm.find()) info[0] = Integer.parseInt(mm.group(1));
            mm = java.util.regex.Pattern.compile("\"piden_completo\"\\s*:\\s*(\\d+)").matcher(r[1]);
            if (mm.find()) info[1] = Integer.parseInt(mm.group(1));
            java.util.regex.Matcher ml = java.util.regex.Pattern.compile("\"lotes\"\\s*:\\s*\\[(.*?)\\]", java.util.regex.Pattern.DOTALL).matcher(r[1]);
            java.util.regex.Matcher mi = java.util.regex.Pattern.compile("\"ids\"\\s*:\\s*\\[(.*?)\\]").matcher(r[1]);
            if (!ml.find() || !mi.find()) return lineas;
            List<Long> estos = new ArrayList<>();
            java.util.regex.Matcher n = java.util.regex.Pattern.compile("\\d+").matcher(mi.group(1));
            while (n.find()) estos.add(Long.parseLong(n.group()));
            java.util.regex.Matcher s = java.util.regex.Pattern.compile("\"([A-Za-z0-9+/=]*)\"").matcher(ml.group(1));
            while (s.find()) {
                try {
                    for (String l : descomprimirB64(s.group(1)).split("\n")) if (!l.isBlank()) lineas.add(l);
                } catch (Exception ignored) { }
            }
            ids.addAll(estos);
            java.util.regex.Matcher q = java.util.regex.Pattern.compile("\"quedan\"\\s*:\\s*(\\d+)").matcher(r[1]);
            if (estos.isEmpty() || !q.find() || Integer.parseInt(q.group(1)) <= 0) break;
            buzonBorrar(cuenta, estos);   // para que la siguiente vuelta traiga los siguientes
            ids.removeAll(estos);
        }
        return lineas;
    }

    private void buzonBorrar(String cuenta, List<Long> ids) {
        for (int i = 0; i < ids.size(); i += 50) {
            StringBuilder sb = new StringBuilder("{\"ids\":[");
            for (int k = i; k < Math.min(ids.size(), i + 50); k++) sb.append(k > i ? "," : "").append(ids.get(k));
            app.cuentaB26.firmadoB26(cuenta, "buzon_borrar", sb.append("]}").toString());
        }
    }

    private boolean buzonEnviar(String cuenta, String texto, String a, boolean ultimo) {
        try {
            String datos = "{\"lote\":\"" + comprimirB64(texto) + "\"" + (a.isEmpty() ? "" : ",\"a\":\"" + a + "\",\"ultimo\":" + ultimo) + "}";
            return "200".equals(app.cuentaB26.firmadoB26(cuenta, "buzon_enviar", datos)[0]);
        } catch (Exception e) {
            return false;
        }
    }

    /** Manda al buzón lo que esté pendiente (en orden). Lo que no se puede mandar se queda para la próxima vez. */
    private void buzonMandarPendientes(Connection conn, String op, String cuenta) throws Exception {
        List<Object[]> pend = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT id, texto FROM sync_buzon_pend WHERE op = ? ORDER BY id")) {
            ps.setString(1, op);
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) pend.add(new Object[]{rs.getLong(1), rs.getString(2)}); }
        }
        for (Object[] p : pend) {
            if (!buzonEnviar(cuenta, (String) p[1], "", false)) return;
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM sync_buzon_pend WHERE id = ?")) { ps.setLong(1, (Long) p[0]); ps.executeUpdate(); }
        }
    }

    /** Un móvil nuevo ha pedido el LOG entero: se le manda todo lo de este operador, en trozos. */
    private void buzonMandarCompleto(Connection conn, String op, String cuenta, String miMarca) throws Exception {
        Map<String, Map<String, String>> todo = estadoMisOrdenadores(conn, op);
        List<String> lineas = new ArrayList<>();
        long f = System.currentTimeMillis();
        for (Map.Entry<String, Map<String, String>> t : todo.entrySet())   // primero las actividades, luego los contactos
            if (!t.getKey().equals("CFG"))   // la configuración solo va por la carpeta de mis ordenadores, nunca al servidor
            for (Map.Entry<String, String> e : t.getValue().entrySet()) {
                Long ver = versionOp(conn, op, t.getKey(), e.getKey());
                java.util.SortedMap<String, String> linea = new java.util.TreeMap<>();
                linea.put("v", "1"); linea.put("t", t.getKey()); linea.put("k", e.getKey()); linea.put("f", String.valueOf(ver == null ? f : ver));
                linea.put("del", "0"); linea.put("d", e.getValue()); linea.put("dev", miMarca); linea.put("op", op);
                lineas.add(codificar(linea));
            }
        int trozo = 3000;
        for (int i = 0; i < lineas.size() || i == 0; i += trozo) {
            boolean ultimo = i + trozo >= lineas.size();
            String texto = String.join("\n", lineas.subList(Math.min(i, lineas.size()), Math.min(lineas.size(), i + trozo))) + "\n";
            if (!buzonEnviar(cuenta, texto, "PIDEN", ultimo)) return;
            if (ultimo) break;
        }
    }

    /** Sincroniza con la carpeta del operador (la de la nube, o la copia del FTP). Devuelve true si ha ido bien. */
    private boolean sincronizarMisOrdenadoresEnCarpeta(String op, File base, boolean sola) {
        File dir = new File(base, nombreCarpetaSyncOp(op));
        String problema = prepararCarpetaSyncOp(base, dir);
        if (problema != null) {
            actualizarEstadoSyncOp("Mis ordenadores: " + problema, new Color(255, 110, 90));
            return false;
        }
        int enviados = 0, recibidos = 0, recibidosBz = 0;
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
            String miFichero = miFicheroSync();
            String miMarca = miFichero.substring(5, 21);
            try (Statement st = conn.createStatement()) {
                st.execute("UPDATE actividades SET uuid = lower(hex(randomblob(16))) WHERE uuid IS NULL OR uuid = ''");
                st.execute("UPDATE qsos SET uuid = lower(hex(randomblob(16))) WHERE uuid IS NULL OR uuid = ''");
            }
            // ---------- 0. BUZÓN del móvil: ver qué ha dejado (si este operador tiene cuenta de Bitácora 26) ----------
            String cuentaBz = "";
            int[] infoBz = {0, 0};
            List<Long> idsBz = new ArrayList<>();
            List<String> lineasBz = new ArrayList<>();
            try {
                cuentaBz = cuentaBuzon(op);
                if (!cuentaBz.isEmpty()) lineasBz = buzonRecoger(cuentaBz, idsBz, infoBz);
            } catch (Exception ignored) { }

            // ---------- 1. RECOGER primero lo de mis otros ordenadores (siempre se lee antes de escribir) ----------
            progresoSync = 35;
            // Si en esta versión cambia lo que viaja o cómo se aplica, se vuelve a leer todo desde el principio: lo que llegó
            // antes y no se aplicó ya se había dado por leído (fallo de la 1.80 con los servicios online del portátil).
            // Lo que ya está igual o más nuevo aquí no cambia.
            String marcaLista = ConfigSincronizada.marcaLista();
            if (!marcaLista.equals(LibroGuardiaUI.ConfigApp.get("OP_RELEER_CFG_" + op, ""))) {
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM sync_op_leido WHERE op = ? AND fichero NOT LIKE '#%'")) {
                    ps.setString(1, op); ps.executeUpdate();
                }
                LibroGuardiaUI.ConfigApp.put("OP_RELEER_CFG_" + op, marcaLista);
            }
            List<String> lineas = new ArrayList<>();
            Map<String, Long> nuevasPos = new HashMap<>();
            File[] otros = dir.listFiles((x, n) -> n.startsWith("disp_") && n.endsWith(".txt") && !n.equals(miFichero));
            if (otros != null) {
                java.util.Arrays.sort(otros);
                for (File fi : otros) {
                    long pos = 0;
                    try (PreparedStatement ps = conn.prepareStatement("SELECT pos FROM sync_op_leido WHERE op = ? AND fichero = ?")) {
                        ps.setString(1, op); ps.setString(2, fi.getName());
                        try (ResultSet rs = ps.executeQuery()) { if (rs.next()) pos = rs.getLong(1); }
                    }
                    if (fi.length() <= pos) continue;
                    byte[] b;
                    try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(fi, "r")) {
                        raf.seek(pos);
                        b = new byte[(int) (raf.length() - pos)];
                        raf.readFully(b);
                    }
                    int ultimo = -1;
                    for (int i = b.length - 1; i >= 0; i--) if (b[i] == '\n') { ultimo = i; break; }
                    if (ultimo < 0) continue;   // aún no ha llegado una línea completa
                    for (String l : new String(b, 0, ultimo, StandardCharsets.UTF_8).split("\n")) if (!l.isBlank()) lineas.add(l);
                    nuevasPos.put(fi.getName(), pos + ultimo + 1);
                }
            }
            // La configuración que llega a mitad de sesión (la emisora en uso, por ejemplo) no se cambia mientras se trabaja:
            // se guarda y se aplica al abrir, al cerrar o con Archivo → Sincronizar (2.43)
            File cfgLuego = new File(new File(LibroGuardiaUI.DatabaseManager.obtenerRutaActiva()).getParentFile(),
                    "config_recibida_" + nombreCarpetaSyncOp(op) + ".txt");
            if (sola) {
                StringBuilder luego = new StringBuilder();
                for (java.util.Iterator<String> it = lineas.iterator(); it.hasNext(); ) {
                    String l = it.next();
                    if (!"CFG".equals(decodificar(l).get("t"))) continue;
                    luego.append(l).append('\n');
                    it.remove();
                }
                if (luego.length() > 0) java.nio.file.Files.writeString(cfgLuego.toPath(), luego.toString(), StandardCharsets.UTF_8,
                        java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
            } else if (cfgLuego.isFile()) {
                for (String l : java.nio.file.Files.readAllLines(cfgLuego.toPath(), StandardCharsets.UTF_8)) if (!l.isBlank()) lineas.add(l);
            }
            List<String> deOtrosPc = new ArrayList<>(lineas);   // para pasárselo también a los móviles por WiFi
            lineas.addAll(lineasBz);   // y lo que ha llegado del móvil
            // Lo que ha traído el móvil por el WiFi de casa (SyncWifi)
            List<Object[]> entWifi = SyncWifi.entradas(conn, op);
            List<String> lineasWifi = new ArrayList<>();
            List<Long> idsWifi = new ArrayList<>();
            for (Object[] e : entWifi) { idsWifi.add((Long) e[0]); lineasWifi.add((String) e[1]); }
            lineas.addAll(lineasWifi);
            // En el orden en que se hicieron (las actividades antes que sus contactos, si son del mismo momento)
            lineas.sort(java.util.Comparator.comparingLong(l -> { try { return Long.parseLong(decodificar(l).getOrDefault("f", "0")); } catch (Exception e) { return 0L; } }));
            Set<String> tocados = new java.util.LinkedHashSet<>();
            int totalOp = Math.max(1, lineas.size()), vistasOp = 0;
            conn.setAutoCommit(false);   // de 200 en 200, mucho más rápido en un ordenador lento
            int enTandaOp = 0;
            for (String l : lineas) {
                vistasOp++;
                progresoSync = 35 + Math.min(60, 60 * vistasOp / totalOp);
                String t = aplicarLineaOp(conn, op, l, miMarca);
                if (t != null) { tocados.add(t); recibidos++; }
                if (++enTandaOp >= 200) { conn.commit(); enTandaOp = 0; }
            }
            conn.commit();
            conn.setAutoCommit(true);
            if (!sola) java.nio.file.Files.deleteIfExists(cfgLuego.toPath());   // ya aplicada
            recibidosBz = lineasBz.size() + lineasWifi.size();
            if (!lineasWifi.isEmpty()) {
                // A mis otros ordenadores también: se escriben tal cual en mi archivo de la carpeta (con su fecha y su móvil)
                StringBuilder sw = new StringBuilder();
                for (String l : lineasWifi) sw.append(l).append('\n');
                try (java.io.FileOutputStream fo = new java.io.FileOutputStream(new File(dir, miFichero), true)) {
                    fo.write(sw.toString().getBytes(StandardCharsets.UTF_8));
                }
                SyncWifi.borrarEntradas(conn, idsWifi);
                // Los que el móvil ya ha subido a sus servicios: aquí solo falta LoTW (lo firma TQSL en este PC)
                List<String> yaSubidos = new ArrayList<>();
                for (String l : lineasWifi) {
                    Map<String, String> m = decodificar(l);
                    if (!"QSO".equals(m.get("t")) || "1".equals(m.get("del"))) continue;
                    if (!decodificar(m.getOrDefault("d", "")).getOrDefault("subm", "").isEmpty()) yaSubidos.add(m.get("k"));
                }
                if (!yaSubidos.isEmpty()) app.subirSoloLotwDelMovil(yaSubidos);
            }
            if (!idsBz.isEmpty()) buzonBorrar(cuentaBz, idsBz);   // ya está guardado aquí: fuera del servidor
            for (Map.Entry<String, Long> e : nuevasPos.entrySet()) {
                try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO sync_op_leido (op, fichero, pos) VALUES (?, ?, ?)")) {
                    ps.setString(1, op); ps.setString(2, e.getKey()); ps.setLong(3, e.getValue()); ps.executeUpdate();
                }
            }
            if (!tocados.isEmpty()) {
                // Contactos que llegaron antes que su actividad: se enganchan ahora
                try (PreparedStatement ps = conn.prepareStatement("UPDATE qsos SET act_uuid = (SELECT s.local FROM sync_op_alias s WHERE s.op = ? AND s.tipo = 'ACT' AND s.remoto = qsos.act_uuid) "
                        + "WHERE operador = ? AND COALESCE(radioclub,0) = 0 AND act_uuid IN (SELECT remoto FROM sync_op_alias WHERE op = ? AND tipo = 'ACT')")) {
                    ps.setString(1, op); ps.setString(2, op); ps.setString(3, op); ps.executeUpdate();
                }
                try (PreparedStatement ps = conn.prepareStatement("UPDATE qsos SET actividad_numeral = (SELECT a.numeral FROM actividades a WHERE a.uuid = qsos.act_uuid), "
                        + "actividad = (SELECT a.nombre FROM actividades a WHERE a.uuid = qsos.act_uuid), act_uuid = '' "
                        + "WHERE operador = ? AND COALESCE(radioclub,0) = 0 AND COALESCE(act_uuid,'') <> '' AND actividad_numeral = 0 "
                        + "AND EXISTS (SELECT 1 FROM actividades a WHERE a.uuid = qsos.act_uuid)")) {
                    ps.setString(1, op); ps.executeUpdate();
                }
                // Lo recibido queda como "ya enviado", para no devolverlo como si fuera un cambio de aquí
                Map<String, Map<String, String>> tras = estadoMisOrdenadores(conn, op);
                Set<String> devolver;
                synchronized (QSO_CON_MAS_CONFIRMACIONES) { devolver = new java.util.HashSet<>(QSO_CON_MAS_CONFIRMACIONES); QSO_CON_MAS_CONFIRMACIONES.clear(); }
                for (String tc : tocados) {
                    int k = tc.indexOf('|');
                    String tipo = tc.substring(0, k), clave = tc.substring(k + 1);
                    if (tipo.equals("QSO") && devolver.contains(clave)) continue;   // tiene más confirmaciones aquí: se envía abajo
                    guardarPublicadoOp(conn, op, tipo, clave, tras.getOrDefault(tipo, Map.of()).get(clave));
                }
            }
            // ---------- 2. ENVIAR lo que ha cambiado aquí (ya con lo de los demás recibido) ----------
            progresoSync = 10;
            // Si hay un ordenador mío que aún no ha recibido todo lo de este (uno nuevo, o que empezó a sincronizar
            // después), se le manda TODO otra vez (con su fecha de siempre, así no pisa nada más nuevo)
            List<String> otrosAhora = new ArrayList<>();
            File[] otrosFich = dir.listFiles((x, n) -> n.startsWith("disp_") && n.endsWith(".txt") && !n.equals(miFichero));
            if (otrosFich != null) for (File fi : otrosFich) otrosAhora.add(fi.getName());
            boolean reenviarTodo = false;
            for (String n : otrosAhora) {
                try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM sync_op_leido WHERE op = ? AND fichero = ?")) {
                    ps.setString(1, op); ps.setString(2, "#todo:" + n);
                    try (ResultSet rs = ps.executeQuery()) { if (!rs.next()) reenviarTodo = true; }
                }
            }
            Map<String, Map<String, String>> ahora = estadoMisOrdenadores(conn, op);
            Map<String, Map<String, String>> antes = new HashMap<>();
            if (!reenviarTodo) try (PreparedStatement ps = conn.prepareStatement("SELECT tipo, clave, datos FROM sync_op_pub WHERE op = ?")) {
                ps.setString(1, op);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) antes.computeIfAbsent(rs.getString(1), k -> new HashMap<>()).put(rs.getString(2), rs.getString(3));
                }
            }
            StringBuilder salida = new StringBuilder();
            List<String[]> publicados = new ArrayList<>();
            for (Map.Entry<String, Map<String, String>> t : ahora.entrySet()) {
                String tipo = t.getKey();
                Map<String, String> ant = antes.getOrDefault(tipo, new HashMap<>());
                Set<String> claves = new java.util.LinkedHashSet<>(t.getValue().keySet());
                claves.addAll(ant.keySet());
                for (String clave : claves) {
                    String datos = t.getValue().get(clave);
                    if (java.util.Objects.equals(datos, ant.get(clave))) continue;
                    boolean borrar = datos == null;
                    long f = System.currentTimeMillis();
                    if (tipo.equals("CFG")) f = ConfigSincronizada.fecha(clave);   // la fecha en que se cambió de verdad
                    else if (reenviarTodo) {   // si no ha cambiado desde la última vez, se reenvía con la fecha que ya tenía
                        String yaPub = null;
                        try (PreparedStatement ps = conn.prepareStatement("SELECT datos FROM sync_op_pub WHERE op = ? AND tipo = ? AND clave = ?")) {
                            ps.setString(1, op); ps.setString(2, tipo); ps.setString(3, clave);
                            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) yaPub = rs.getString(1); }
                        }
                        Long fv = versionOp(conn, op, tipo, clave);
                        if (fv != null && java.util.Objects.equals(yaPub, datos)) f = fv;
                    }
                    java.util.SortedMap<String, String> linea = new java.util.TreeMap<>();
                    linea.put("v", "1"); linea.put("t", tipo); linea.put("k", clave); linea.put("f", String.valueOf(f));
                    linea.put("del", borrar ? "1" : "0"); linea.put("d", borrar ? "" : datos); linea.put("dev", miMarca); linea.put("op", op);
                    salida.append(codificar(linea)).append('\n');
                    publicados.add(new String[]{tipo, clave, datos, String.valueOf(f)});
                    enviados++;
                }
            }
            if (salida.length() > 0) {
                try (java.io.FileOutputStream fo = new java.io.FileOutputStream(new File(dir, miFichero), true)) {
                    fo.write(salida.toString().getBytes(StandardCharsets.UTF_8));
                }
                for (String[] pb : publicados) {
                    guardarPublicadoOp(conn, op, pb[0], pb[1], pb[2]);
                    guardarVersionOp(conn, op, pb[0], pb[1], Long.parseLong(pb[3]));
                }
                // Lo mismo, al buzón de los móviles (si hay alguno; el reenvío completo es solo para los ordenadores)
                if (!reenviarTodo && !cuentaBz.isEmpty() && infoBz[0] > 0) {
                    try (PreparedStatement ps = conn.prepareStatement("INSERT INTO sync_buzon_pend (op, texto) VALUES (?, ?)")) {
                        StringBuilder alMovil = new StringBuilder();   // sin la configuración: esa solo va por la carpeta de mis ordenadores
                        for (String l : salida.toString().split("\n"))
                            if (!l.isBlank() && !"CFG".equals(decodificar(l).get("t"))) alMovil.append(l).append('\n');
                        ps.setString(1, op); ps.setString(2, alMovil.toString());
                        if (alMovil.length() > 0) ps.executeUpdate();
                    }
                }
            }
            // A los móviles emparejados por WiFi: lo cambiado aquí y lo que ha llegado de mis otros ordenadores
            List<String> alWifi = new ArrayList<>(deOtrosPc);
            for (String l : salida.toString().split("\n")) if (!l.isBlank()) alWifi.add(l);
            SyncWifi.encolar(conn, op, alWifi);
            // Apuntado: estos ordenadores ya tienen todo lo de este
            for (String n : otrosAhora) {
                try (PreparedStatement ps = conn.prepareStatement("INSERT OR IGNORE INTO sync_op_leido (op, fichero, pos) VALUES (?, ?, 0)")) {
                    ps.setString(1, op); ps.setString(2, "#todo:" + n); ps.executeUpdate();
                }
            }
            if (!cuentaBz.isEmpty()) {
                try { buzonMandarPendientes(conn, op, cuentaBz); } catch (Exception ignored) { }
            }

            // Un móvil nuevo ha pedido el LOG entero
            if (!cuentaBz.isEmpty() && infoBz[1] > 0) {
                try { buzonMandarCompleto(conn, op, cuentaBz, miMarca); } catch (Exception ignored) { }
            }
        } catch (Exception ex) {
            actualizarEstadoSyncOp("Mis ordenadores: error al sincronizar (" + ex.getMessage() + ")", new Color(255, 110, 90));
            return false;
        }
        String hora = new java.text.SimpleDateFormat("HH:mm").format(new java.util.Date());
        actualizarEstadoSyncOp("Mis ordenadores: sincronizado " + hora
                + (recibidos > 0 ? " · recibidos " + recibidos : "") + (enviados > 0 ? " · enviados " + enviados : "")
                + (recibidosBz > 0 ? " · del móvil " + recibidosBz : ""), app.cat.VERDE_ENCENDIDO);
        if (recibidos > 0) refrescarCuandoNoMoleste();
        return true;
    }

    /** Ventana "Sincronizar mis ordenadores" del operador (desde Editar operador). */
    void configurarSyncMisOrdenadores(Component padre, String op) {
        JCheckBox chk = new JCheckBox("Sincronizar los contactos y actividades de " + op + " entre mis ordenadores",
                "1".equals(LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "ACTIVO"), "0")));
        JTextField txtCarpeta = new JTextField(LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "CARPETA"), ""), 26);
        JButton btnCarpeta = new JButton("Elegir carpeta…");
        btnCarpeta.addActionListener(ev -> {
            JFileChooser fc = new JFileChooser(txtCarpeta.getText().isEmpty() ? null : new File(txtCarpeta.getText()));
            fc.setDialogTitle("Carpeta de Google Drive para mis ordenadores");
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (fc.showOpenDialog(btnCarpeta) == JFileChooser.APPROVE_OPTION) txtCarpeta.setText(fc.getSelectedFile().getAbsolutePath());
        });
        JPanel filaDisco = new JPanel(new BorderLayout(6, 0));
        filaDisco.add(txtCarpeta, BorderLayout.CENTER);
        filaDisco.add(btnCarpeta, BorderLayout.EAST);
        String[] ftpDatos = {LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "FTP_SERVIDOR"), ""), LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "FTP_PUERTO"), "21"),
                LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "FTP_USUARIO"), ""), LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "FTP_CLAVE"), ""),
                LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "FTP_CARPETA"), ""), LibroGuardiaUI.ConfigApp.get(claveSyncOp(op, "FTP_SEGURO"), "0")};
        JLabel lblFtp = new JLabel();
        Runnable pintarFtp = () -> lblFtp.setText(ftpDatos[0].isBlank() ? "(sin configurar)"
                : (("1".equals(ftpDatos[5]) ? "ftps://" : "ftp://") + ftpDatos[2] + "@" + ftpDatos[0] + (ftpDatos[4].isBlank() ? "" : "/" + ftpDatos[4].replaceFirst("^/+", ""))));
        pintarFtp.run();
        JButton btnFtp = new JButton("Datos del FTP…");
        btnFtp.addActionListener(ev -> {
            String[] r = pedirDatosFtp(btnFtp, ftpDatos, nombreCarpetaSyncOp(op), "Datos del FTP para mis ordenadores",
                    "<html>En todos tus ordenadores pones los mismos datos. En la carpeta del servidor se crea<br>"
                            + "\"" + nombreCarpetaSyncOp(op) + "\". Ejemplo de servidor: ftp.miservidor.es (sin \"ftp://\").</html>");
            if (r != null) { System.arraycopy(r, 0, ftpDatos, 0, r.length); pintarFtp.run(); }
        });
        JPanel filaFtp = new JPanel(new BorderLayout(6, 0));
        filaFtp.add(lblFtp, BorderLayout.CENTER);
        filaFtp.add(btnFtp, BorderLayout.EAST);
        CardLayout tarjetas = new CardLayout();
        JPanel donde = new JPanel(tarjetas);
        donde.add(filaDisco, "CARPETA");
        donde.add(filaFtp, "FTP");
        JComboBox<String> cbDonde = new JComboBox<>(new String[]{"Carpeta de Google Drive", "Servidor FTP"});
        cbDonde.setSelectedIndex(syncOpPorFtp(op) ? 1 : 0);
        cbDonde.addActionListener(ev -> tarjetas.show(donde, cbDonde.getSelectedIndex() == 1 ? "FTP" : "CARPETA"));
        tarjetas.show(donde, cbDonde.getSelectedIndex() == 1 ? "FTP" : "CARPETA");

        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 4, 5, 4);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.gridx = 0; g.gridy = 0; g.gridwidth = 2;
        p.add(chk, g);
        g.gridy = 1; g.gridwidth = 1; g.weightx = 0;
        p.add(cbDonde, g);
        g.gridx = 1; g.weightx = 1;
        p.add(donde, g);
        g.gridx = 0; g.gridy = 2; g.gridwidth = 2;
        JLabel nota = new JLabel("<html><div style='width:470px'>"
                + "En cada uno de tus ordenadores: entra con el operador <b>" + op + "</b>, abre esta ventana y elige la misma carpeta "
                + "de la nube (o los mismos datos del FTP). Usa una carpeta tuya, que no compartas con nadie.<br><br>"
                + "Se sincronizan tus contactos y tus actividades (los del radioclub ya van por \"Compartir con el radioclub\"). "
                + "Se hace sola al abrir el programa y al cerrarlo, y cuando quieras con el botón \"Sincronizar\" del LOG Principal. "
                + "Funciona sin internet y se envía al volver a tenerlo. "
                + "Si un contacto ya estaba en los dos ordenadores (por ejemplo, porque lo pasaste con un ADI), no se duplica."
                + "</div></html>");
        nota.setFont(nota.getFont().deriveFont(11f));
        p.add(nota, g);
        g.gridy = 3;
        JButton btnMovil = new JButton("Móvil por WiFi…");
        btnMovil.setToolTipText("Emparejar el móvil (app Bitácora 26) para sincronizar por el WiFi de casa, sin servidor");
        btnMovil.addActionListener(e -> SyncWifi.ventana(p));
        JPanel filaMovil = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 4));
        filaMovil.add(btnMovil);
        p.add(filaMovil, g);

        while (true) {
            int r = JOptionPane.showConfirmDialog(padre, p, "Sincronizar mis ordenadores", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (r != JOptionPane.OK_OPTION) return;
            boolean porFtp = cbDonde.getSelectedIndex() == 1;
            String carpeta = carpetaBaseSyncOp(txtCarpeta.getText(), op);
            if (chk.isSelected()) {
                if (porFtp && (ftpDatos[0].isBlank() || ftpDatos[2].isBlank())) {
                    JOptionPane.showMessageDialog(padre, "Pulsa \"Datos del FTP…\" y escribe el servidor y el usuario.", "Sincronizar mis ordenadores", JOptionPane.WARNING_MESSAGE);
                    continue;
                }
                if (!porFtp) {
                    if (carpeta.isEmpty()) {
                        JOptionPane.showMessageDialog(padre, "Elige la carpeta de Google Drive.", "Sincronizar mis ordenadores", JOptionPane.WARNING_MESSAGE);
                        continue;
                    }
                    String problema = prepararCarpetaSyncOp(new File(carpeta), new File(carpeta, nombreCarpetaSyncOp(op)));
                    if (problema != null) {
                        JOptionPane.showMessageDialog(padre, "No se puede usar esa carpeta: " + problema + ".", "Sincronizar mis ordenadores", JOptionPane.WARNING_MESSAGE);
                        continue;
                    }
                }
            }
            LibroGuardiaUI.ConfigApp.put(claveSyncOp(op, "ACTIVO"), chk.isSelected() ? "1" : "0");
            LibroGuardiaUI.ConfigApp.put(claveSyncOp(op, "TIPO"), porFtp ? "FTP" : "CARPETA");
            LibroGuardiaUI.ConfigApp.put(claveSyncOp(op, "CARPETA"), carpeta);
            String[] k = {"FTP_SERVIDOR", "FTP_PUERTO", "FTP_USUARIO", "FTP_CLAVE", "FTP_CARPETA", "FTP_SEGURO"};
            for (int i = 0; i < k.length; i++) LibroGuardiaUI.ConfigApp.put(claveSyncOp(op, k[i]), ftpDatos[i]);
            if (!chk.isSelected()) {
                if (op.equals(app.operadorActual)) actualizarEstadoSyncOp(" ", null);
            } else if (op.equals(app.operadorActual)) {
                sincronizarMisOrdenadoresEnSegundoPlano();
            }
            SwingUtilities.invokeLater(app::actualizarVisibilidadBotonDiploma);
            return;
        }
    }

    private javax.swing.Timer relojRefrescar;

    /** 2.43: han llegado datos de fuera: la tabla se recarga cuando no se esté escribiendo en ella ni haya un menú o una ventana abiertos. */
    void refrescarCuandoNoMoleste() {
        SwingUtilities.invokeLater(() -> {
            if (relojRefrescar != null) return;   // ya está esperando
            if (!ocupadoConLaTabla()) { refrescarSinPerderElSitio(); return; }
            relojRefrescar = new javax.swing.Timer(700, e -> {
                if (ocupadoConLaTabla()) return;
                relojRefrescar.stop();
                relojRefrescar = null;
                refrescarSinPerderElSitio();
            });
            relojRefrescar.start();
        });
    }

    private boolean ocupadoConLaTabla() {
        if (app.tablaQSOs != null && app.tablaQSOs.isEditing()) return true;
        if (app.cbSelectorActividad != null && app.cbSelectorActividad.isPopupVisible()) return true;
        if (MenuSelectionManager.defaultManager().getSelectedPath().length > 0) return true;
        for (Window w : Window.getWindows()) if (w instanceof Dialog d && d.isShowing() && d.isModal()) return true;
        return false;
    }

    /** Recarga la tabla y deja las mismas filas marcadas y el mismo sitio de la lista. */
    private void refrescarSinPerderElSitio() {
        JTable t = app.tablaQSOs;
        Set<String> marcados = clavesMarcadas(t);
        Point sitio = t != null && t.getParent() instanceof JViewport v ? v.getViewPosition() : null;
        refrescarTrasSincronizar();
        if (t == null) return;
        int col = columnaClave(t);
        if (!marcados.isEmpty() && col >= 0) {
            t.clearSelection();
            for (int f = 0; f < t.getRowCount(); f++) {
                if (marcados.contains(String.valueOf(t.getModel().getValueAt(t.convertRowIndexToModel(f), col)))) t.addRowSelectionInterval(f, f);
            }
        }
        if (sitio != null && sitio.y > 0) SwingUtilities.invokeLater(() -> {
            if (t.getParent() instanceof JViewport v)
                v.setViewPosition(new Point(sitio.x, Math.max(0, Math.min(sitio.y, t.getHeight() - v.getHeight()))));
        });
    }

    private static int columnaClave(JTable t) {
        for (int c = 0; c < t.getModel().getColumnCount(); c++) if ("ID".equals(t.getModel().getColumnName(c))) return c;
        return -1;
    }

    private static Set<String> clavesMarcadas(JTable t) {
        Set<String> r = new java.util.HashSet<>();
        int col = t == null ? -1 : columnaClave(t);
        if (col >= 0) for (int f : t.getSelectedRows()) r.add(String.valueOf(t.getModel().getValueAt(t.convertRowIndexToModel(f), col)));
        return r;
    }

    void refrescarTrasSincronizar() {
        cargarLogoRadioclub();
        if (app.cbSelectorActividad == null) return;
        recargarDesplegableIndicativoRC();
        actualizarControlesRadioclub();
        Object selPrevia = app.cbSelectorActividad.getSelectedItem();
        app.actualizarDesplegableActividades();
        app.rehaciendoDesplegableActividades = true;
        try {
            if (selPrevia != null) app.cbSelectorActividad.setSelectedItem(selPrevia);
        } finally {
            app.rehaciendoDesplegableActividades = false;
        }
        app.cargarQSOsDesdeBaseDatos();
    }

    /** Aplica una línea recibida. 1 = aplicada, 0 = falta algo (se reintenta), -1 = rechazada (firma no válida), 2 = ya estaba o es antigua. */
    // ===================== PAPELES Y PERMISOS DEL RADIOCLUB =====================
    // Papeles: PC Radioclub (el maestro, lo puede todo), Super Admin, Admin y Socio.
    // El PC Radioclub decide qué puede hacer cada papel (Gestionar permisos); se comparte firmado con todos.
    // Los papeles van con el socio (por su indicativo): en cada ordenador suyo se activan una vez con la contraseña del cargo.
    static final String[][] PERMISOS_RC = {
            {"SOCIOS", "Dar de alta, cambiar y dar de baja socios"},
            {"CUOTAS", "Apuntar las cuotas de los socios"},
            {"DATOS", "Cambiar los datos del radioclub (nombre, indicativos, QTH, web)"},
            {"ACTIVIDADES", "Cambiar y borrar actividades del radioclub creadas por otros"},
            {"CONTACTOS", "Cambiar y borrar contactos de otros socios en el LOG Radioclub"},
            {"LISTACB", "Quitar y modificar indicativos de la lista BANDA CIUDADANA para todos"},
            {"ADMINS", "Nombrar y quitar Admins"},
            {"EXPULSAR", "Expulsar y readmitir socios"},
            {"CLAVETEMP", "Poner contraseñas temporales a los operadores"},
            {"REGISTRO", "Ver el registro de cambios y deshacerlos"}};
    static final String[] ROLES_CON_PERMISOS = {"SUPER", "ADMIN", "SOCIO"};
    static final String PERM_DEF_SUPER = "SOCIOS,CUOTAS,DATOS,ACTIVIDADES,CONTACTOS,LISTACB,INVITAR,ADMINS,EXPULSAR,CLAVETEMP,REGISTRO";
    static final String PERM_DEF_ADMIN = "SOCIOS,CUOTAS,DATOS,ACTIVIDADES,INVITAR,EXPULSAR,REGISTRO";
    static final String PERM_DEF_SOCIO = "";

    static String permisosDeRol(String rol) {
        String def = switch (rol) { case "SUPER" -> PERM_DEF_SUPER; case "ADMIN" -> PERM_DEF_ADMIN; default -> PERM_DEF_SOCIO; };
        return LibroGuardiaUI.ConfigApp.get("RC_PERM_" + rol, def);
    }

    static boolean rolTiene(String rol, String permiso) {
        if ("RC".equals(rol)) return true;
        if (permiso == null) return true;
        if (permiso.equals("RC")) return false;   // cosas que solo hace el PC Radioclub (ser el PC Radioclub, cederlo)
        if ("SUPER".equals(rol)) return true;     // el Super Admin tiene el mismo nivel que el PC Radioclub (7-dic-2026)
        if (permiso.equals("PERMISOS")) return false;   // gestionar permisos: el PC Radioclub y los Super Admin
        for (String p : permisosDeRol(rol).split(",")) if (p.trim().equals(permiso)) return true;
        return false;
    }

    /** Papel de un ordenador en un momento dado: RC, SUPER, ADMIN o SOCIO. */
    private static String rolDeOrdenador(Connection conn, String dev, long f) {
        String admin = LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", "");
        if ((!admin.isEmpty() && admin.equals(dev)) || fueAdminEn(dev, f)) return "RC";
        if (esSuperRol(conn, dev, f)) return "SUPER";
        if (esAdminRol(conn, dev, f)) return "ADMIN";
        return "SOCIO";
    }

    private String miPubB64() throws Exception {
        return java.util.Base64.getEncoder().encodeToString(llaveDispositivo().getPublic().getEncoded());
    }

    /** Papel de este ordenador ahora mismo. */
    private String miRol() {
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
            return rolDeOrdenador(conn, miPubB64(), System.currentTimeMillis());
        } catch (Exception e) {
            return "SOCIO";
        }
    }

    /** ¿Puede este ordenador hacer eso en el radioclub? Sin compartir con el radioclub, todo vale. */
    boolean tengoPermiso(String permiso) {
        if (!syncActivo()) return true;
        return rolTiene(miRol(), permiso);
    }

    boolean pedirPermisoRC(Component padre, String permiso, String paraQue) {
        if (tengoPermiso(permiso)) return true;
        JOptionPane.showMessageDialog(padre, "Para " + paraQue + " hace falta un permiso que tu papel en el radioclub no tiene.\n\n"
                        + "Lo que puede hacer cada papel lo decide el PC Radioclub (Socios del radioclub → Gestionar permisos).",
                "Permisos del radioclub", JOptionPane.INFORMATION_MESSAGE);
        return false;
    }

    /** Permiso que hace falta para un cambio compartido (null = cualquiera; "RC" = solo el PC Radioclub; "?" = tipo desconocido). */
    private static String permisoNecesario(Connection conn, String tipo, boolean borrar, String[] ver, String dev, java.util.SortedMap<String, String> x, String clave) throws Exception {
        boolean deOtro = ver != null && ver[1] != null && !ver[1].equals(dev);
        switch (tipo) {
            case "PERM": return "PERMISOS";
            case "RCCLAVE": return "PERMISOS";   // la contraseña del radioclub: el PC Radioclub y los Super Admin
            case "ROL", "ADMIN": return "RC";
            case "CARGO": {
                boolean esSuper = "1".equals(x.getOrDefault("grado", ""));
                try (PreparedStatement ps = conn.prepareStatement("SELECT grado FROM rc_cargos WHERE uuid = ?")) {
                    ps.setString(1, clave);
                    try (ResultSet rs = ps.executeQuery()) { if (rs.next() && rs.getInt(1) == 1) esSuper = true; }
                }
                return esSuper ? "PERMISOS" : "ADMINS";   // Super Admin: el PC Radioclub y los Super Admin
            }
            case "CLAVETEMP": return "CLAVETEMP";
            case "EXPUL": return "EXPULSAR";
            case "RC", "LOGO": return "DATOS";
            case "SOCIO": return "SOCIOS";
            case "CUOTA": return "CUOTAS";
            // Borrar una actividad del radioclub (aunque la creara uno mismo) necesita el permiso ACTIVIDADES:
            // así el ordenador del radioclub nunca pierde una actividad porque un socio la quite de su PC
            case "ACT": return borrar ? "PERMISOS" : deOtro ? "ACTIVIDADES" : null;   // borrar: solo el PC Radioclub y los Super Admin
            case "QSO": return deOtro ? "CONTACTOS" : null;
            case "CB": {
                if (borrar) return "LISTACB";
                // Añadir un indicativo nuevo lo puede cualquiera; cambiar uno que ya está en la lista, solo con permiso
                try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM cb_directorio WHERE indicativo = ? AND eliminado = 0")) {
                    ps.setString(1, LibroGuardiaUI.txtCB(clave));
                    try (ResultSet rs = ps.executeQuery()) { return rs.next() ? "LISTACB" : null; }
                }
            }
            case "LISTACB": return "LISTACB";
            case "OPER", "HOLA", "VINC": return null;
            case "PERS", "LLAVE", "NOTARIO": return null;   // valen por su propia firma (la llave personal o el notario)
            case "PAPEL": {   // Super Admin: el PC Radioclub y los Super Admin; Admin: además, un Admin con permiso ADMINS
                boolean tocaSuper = "SUPER".equals(x.getOrDefault("papel", "")) || "SUPER".equals(papelDeLlave(conn, clave, 0));
                return tocaSuper ? "PERMISOS" : "ADMINS";
            }
            default: return "?";
        }
    }

    // ===================== PAPELES DEL RADIOCLUB POR PERSONA (lo manda el servidor) · 6-dic-2026 =====================
    // Super Admin y Admin son de la PERSONA (su cuenta de Bitácora 26), no del ordenador. El servidor guarda quién es qué
    // y desde cuándo, y qué ordenadores tiene cada persona. Cada ordenador se lo pide al servidor al sincronizar y lo usa
    // para saber si un cambio que llega lo ha hecho alguien con permiso. El PC Radioclub sigue siendo su ordenador.

    /** ¿Este radioclub ya tiene los papeles en el servidor? (si no, se sigue con el sistema antiguo de cargos por ordenador) */
    static boolean papelesDelServidor() {
        return "1".equals(LibroGuardiaUI.ConfigApp.get("RC_PAPELES_SRV", ""));
    }

    // ===================== CARGOS EN LA CARPETA DEL RADIOCLUB (sin servidor) · 8-dic-2026 =====================
    // Super Admin y Admin siguen siendo de la PERSONA, pero ya no los guarda el servidor: van en la carpeta del radioclub
    // (Drive o FTP) como notas firmadas, igual que el resto de datos, y cada ordenador las comprueba él solo.
    //  - Llave personal: una por persona. Sale de la llave de su contraseña, así es la misma en todos sus ordenadores sin
    //    tener que llevarla de uno a otro (y se recupera con el código de recuperación). Sin contraseña: una al azar aquí.
    //  - PERS: «este ordenador es de la persona con la llave P» (firmado por el ordenador y por la llave personal).
    //  - LLAVE: «la llave P1 pasa a ser P2» (por ejemplo, al cambiar la contraseña), firmado con P1: P2 sigue con los cargos.
    //  - PAPEL: «la llave P es SUPER / ADMIN / SOCIO desde ahora», firmado por un ordenador con derecho (el PC Radioclub,
    //    un Super Admin, o un Admin con permiso ADMINS para los Admins). Mismas reglas que antes.
    //  - NOTARIO: los cargos que ya tenía el servidor, firmados por él (su llave pública va dentro del programa). Vale para
    //    siempre aunque el servidor desaparezca.

    /** Llave pública del notario (la del servidor de Bitácora 26). */
    static final String NOTARIO_PUB = "MCowBQYDK2VwAyEAUyG7dzCOMNBuXKcwdBuwI3UbX9n1yY/v/XU5/gDqatE=";
    private static final Set<String> TIPOS_CARGOS = Set.of("PERS", "LLAVE", "PAPEL", "NOTARIO");

    /**
     * Decisión de Javier (8-dic-2026): CHARLIE SIERRA 26 (y cualquier radioclub cuya carpeta está en bitacora26.es, el
     * servidor que él paga) sigue con los cargos en el servidor, como siempre: va mejor. Los cargos en la carpeta son para
     * los DEMÁS radioclubs, que no deben depender del servidor.
     */
    static boolean cargosPorServidorB26() {
        if (!syncPorFtp()) return false;
        return LibroGuardiaUI.ConfigApp.get("RC_FTP_SERVIDOR", "").trim().toLowerCase().contains("bitacora26.es");
    }

    /** ¿Los cargos de este radioclub ya van en su carpeta (y no en el servidor)? */
    static boolean papelesEnCarpeta() {
        return !cargosPorServidorB26() && "1".equals(LibroGuardiaUI.ConfigApp.get("RC_PAPELES_CARPETA", ""));
    }

    private static long desdeCargosEnCarpeta() {
        try { return Long.parseLong(LibroGuardiaUI.ConfigApp.get("RC_PAPELES_CARPETA_DESDE", "0")); } catch (Exception e) { return 0; }
    }

    private static void pasarACargosEnCarpeta() {
        if (papelesEnCarpeta() || cargosPorServidorB26()) return;
        LibroGuardiaUI.ConfigApp.put("RC_PAPELES_CARPETA_DESDE", String.valueOf(System.currentTimeMillis()));
        LibroGuardiaUI.ConfigApp.put("RC_PAPELES_CARPETA", "1");
        System.out.println("[Radioclub] los cargos ya van en la carpeta del radioclub (sin servidor)");
    }

    private static String b64(java.security.PublicKey k) {
        return java.util.Base64.getEncoder().encodeToString(k.getEncoded());
    }

    /** Una llave Ed25519 sacada siempre igual de una semilla de 32 bytes. */
    static java.security.KeyPair llaveDesdeSemilla(byte[] semilla) throws Exception {
        java.security.KeyPairGenerator g = java.security.KeyPairGenerator.getInstance("Ed25519");
        g.initialize(java.security.spec.NamedParameterSpec.ED25519, new java.security.SecureRandom() {
            @Override public void nextBytes(byte[] b) { System.arraycopy(semilla, 0, b, 0, Math.min(b.length, semilla.length)); }
        });
        return g.generateKeyPair();
    }

    /** La persona de este ordenador en el radioclub: su operador. */
    private static String personaRC() {
        return LibroGuardiaUI.ConfigApp.get("OPERADOR_ACTUAL", "").trim().toUpperCase();
    }

    private final Object candadoPersonal = new Object();

    /**
     * Llave personal de la persona de este ordenador (null si no hay operador). Si cambia (por ejemplo, al cambiar la
     * contraseña), la anterior firma que la nueva sigue con sus cargos.
     */
    java.security.KeyPair llavePersonal() {
        String op = personaRC();
        if (op.isEmpty()) return null;
        synchronized (candadoPersonal) {
            try {
                java.security.KeyFactory kf = java.security.KeyFactory.getInstance("Ed25519");
                java.security.KeyPair guardada = null;
                String pr = LibroGuardiaUI.ConfigApp.get("RC_PERS_PRIV_" + op, ""), pu = LibroGuardiaUI.ConfigApp.get("RC_PERS_PUB_" + op, "");
                if (!pr.isEmpty() && !pu.isEmpty()) {
                    guardada = new java.security.KeyPair(
                            kf.generatePublic(new java.security.spec.X509EncodedKeySpec(java.util.Base64.getDecoder().decode(pu))),
                            kf.generatePrivate(new java.security.spec.PKCS8EncodedKeySpec(java.util.Base64.getDecoder().decode(pr))));
                }
                java.security.KeyPair kp = guardada;
                javax.crypto.SecretKey k = ClavesServicios.llaveValida(op);
                if (k != null) {   // con su contraseña: la misma llave en todos sus ordenadores
                    javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
                    mac.init(new javax.crypto.spec.SecretKeySpec(k.getEncoded(), "HmacSHA256"));
                    kp = llaveDesdeSemilla(mac.doFinal(("B26-LLAVE-PERSONAL-1\n" + op).getBytes(StandardCharsets.UTF_8)));
                } else if (kp == null) {
                    kp = java.security.KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
                }
                if (guardada == null || !b64(guardada.getPublic()).equals(b64(kp.getPublic()))) {
                    if (guardada != null) {   // la anterior pasa sus cargos a la nueva
                        java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
                        m.put("nueva", b64(kp.getPublic()));
                        m.put("ps", firmar(guardada.getPrivate(), "B26-LLAVE\n" + b64(guardada.getPublic()) + "\n" + b64(kp.getPublic())));
                        publicarNotaCargos("LLAVE", b64(guardada.getPublic()), m);
                    }
                    LibroGuardiaUI.ConfigApp.put("RC_PERS_PRIV_" + op, java.util.Base64.getEncoder().encodeToString(kp.getPrivate().getEncoded()));
                    LibroGuardiaUI.ConfigApp.put("RC_PERS_PUB_" + op, b64(kp.getPublic()));
                }
                return kp;
            } catch (Exception e) {
                System.out.println("[Radioclub] llave personal: " + e.getMessage());
                return null;
            }
        }
    }

    /**
     * Escribe una nota de cargos firmada por este ordenador: se aplica aquí y queda lista para la carpeta del radioclub
     * (se escribe en la próxima sincronización). Devuelve true si se ha hecho.
     */
    private boolean publicarNotaCargos(String tipo, String clave, java.util.SortedMap<String, String> datos) {
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
            java.security.KeyPair kp = llaveDispositivo();
            String miPub = b64(kp.getPublic());
            long f = System.currentTimeMillis();
            String d = codificar(datos);
            String adm = tipo.equals("PAPEL") ? "RADIOCLUB" : "";
            java.util.SortedMap<String, String> linea = new java.util.TreeMap<>();
            linea.put("v", "1"); linea.put("t", tipo); linea.put("k", clave); linea.put("f", String.valueOf(f));
            linea.put("del", "0"); linea.put("d", d); linea.put("dev", miPub); linea.put("adm", adm);
            linea.put("s", firmar(kp.getPrivate(), tipo + "\n" + clave + "\n" + f + "\n0\n" + d + "\n" + adm));
            int r = aplicarNotaCargos(conn, tipo, clave, datos, miPub, f);
            if (r != 1) {
                System.out.println("[Radioclub] nota de cargos " + tipo + " no válida aquí (" + r + ")");
                return false;
            }
            guardarVersion(conn, tipo, clave, f, miPub);
            try (PreparedStatement ps = conn.prepareStatement("INSERT INTO rc_notas_pend (linea) VALUES (?)")) {
                ps.setString(1, codificar(linea)); ps.executeUpdate();
            }
            return true;
        } catch (Exception ex) {
            System.out.println("[Radioclub] nota de cargos " + tipo + ": " + ex.getMessage());
            return false;
        }
    }

    /** Lo que llega de la carpeta: notas de cargos. 1 = aplicada, 0 = falta algo, -1 = no vale, 2 = ya estaba. */
    private int aplicarLineaCargos(Connection conn, String tipo, String clave, boolean borrar, String d, String dev, long f) throws Exception {
        if (borrar || cargosPorServidorB26()) return 2;   // en CHARLIE SIERRA 26 los cargos los dice el servidor: estas notas no cuentan
        java.util.SortedMap<String, String> x = decodificar(d);
        if (tipo.equals("PAPEL")) {
            if (LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", "").isEmpty()) return 0;   // aún no sé cuál es el PC Radioclub
            String permiso = permisoNecesario(conn, tipo, false, null, dev, x, clave);
            if (!rolTiene(rolDeOrdenador(conn, dev, f), permiso)) { motivoRechazo = "quien lo mandó no tiene el permiso «" + permiso + "»"; return -1; }
        }
        int r = aplicarNotaCargos(conn, tipo, clave, x, dev, f);
        if (r == -1) motivoRechazo = "nota de cargos con la firma mal";
        if (r == 1) guardarVersion(conn, tipo, clave, f, dev);
        return r;
    }

    /** Deja una nota de cargos en este ordenador (sin mirar quién la firmó: eso se mira antes). */
    private static int aplicarNotaCargos(Connection conn, String tipo, String clave, java.util.SortedMap<String, String> x, String dev, long f) throws Exception {
        switch (tipo) {
            case "PERS" -> {
                String k = x.getOrDefault("k", ""), id = x.getOrDefault("id", "");
                if (!clave.equals(dev) || !verificar(k, "B26-PERS\n" + dev + "\n" + k + "\n" + id, x.get("ps"))) return -1;
                try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO rc_pers (dev, llave, id, desde) VALUES (?, ?, ?, ?)")) {
                    ps.setString(1, dev); ps.setString(2, k); ps.setString(3, id.trim().toUpperCase()); ps.setLong(4, f); ps.executeUpdate();
                }
                return 1;
            }
            case "LLAVE" -> {
                String nueva = x.getOrDefault("nueva", "");
                if (nueva.isEmpty() || !verificar(clave, "B26-LLAVE\n" + clave + "\n" + nueva, x.get("ps"))) return -1;
                // La nueva sigue con los cargos que tenía la anterior en ese momento
                List<String[]> tenia = new ArrayList<>();
                try (PreparedStatement ps = conn.prepareStatement("SELECT papel, COALESCE(cuenta,'') FROM rc_papel_llave WHERE llave = ? AND desde <= ? AND (hasta = 0 OR hasta >= ?)")) {
                    ps.setString(1, clave); ps.setLong(2, f); ps.setLong(3, f);
                    try (ResultSet rs = ps.executeQuery()) { while (rs.next()) tenia.add(new String[]{rs.getString(1), rs.getString(2)}); }
                }
                try (PreparedStatement ps = conn.prepareStatement("INSERT OR IGNORE INTO rc_papel_llave (llave, papel, desde, hasta, cuenta, origen) VALUES (?, ?, ?, 0, ?, 'LLAVE')")) {
                    for (String[] t : tenia) { ps.setString(1, nueva); ps.setString(2, t[0]); ps.setLong(3, f); ps.setString(4, t[1]); ps.executeUpdate(); }
                }
                return 1;
            }
            case "PAPEL" -> {
                String papel = x.getOrDefault("papel", "");
                if (!papel.equals("SUPER") && !papel.equals("ADMIN") && !papel.equals("SOCIO")) return -1;
                try (PreparedStatement ps = conn.prepareStatement("UPDATE rc_papel_llave SET hasta = ? WHERE llave = ? AND hasta = 0 AND desde <= ?")) {
                    ps.setLong(1, Math.max(f, 1)); ps.setString(2, clave); ps.setLong(3, f); ps.executeUpdate();
                }
                if (!papel.equals("SOCIO")) {
                    try (PreparedStatement ps = conn.prepareStatement("INSERT OR IGNORE INTO rc_papel_llave (llave, papel, desde, hasta, cuenta, origen) VALUES (?, ?, ?, 0, ?, 'PAPEL')")) {
                        ps.setString(1, clave); ps.setString(2, papel); ps.setLong(3, f); ps.setString(4, x.getOrDefault("id", "").trim().toUpperCase()); ps.executeUpdate();
                    }
                }
                pasarACargosEnCarpeta();
                return 1;
            }
            case "NOTARIO" -> {
                String texto;
                try { texto = new String(java.util.Base64.getDecoder().decode(x.getOrDefault("texto", "")), StandardCharsets.UTF_8); } catch (Exception e) { return -1; }
                if (NOTARIO_PUB.isEmpty() || !verificar(NOTARIO_PUB, texto, x.get("s"))) return -1;
                String[] p = texto.split("\n", -1);
                if (p.length < 4 || !p[0].equals("B26-NOTARIO-1")) return -1;
                String club = LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", "");
                if (club.isEmpty()) return 0;          // aún no sé cuál es el radioclub: se reintenta
                if (!p[1].equals(club)) return 2;      // es de otro radioclub: aquí no cuenta
                try (PreparedStatement ins = conn.prepareStatement("INSERT OR IGNORE INTO rc_papel_llave (llave, papel, desde, hasta, cuenta, origen) VALUES (?, ?, ?, ?, ?, 'NOTARIO')");
                     PreparedStatement fin = conn.prepareStatement("UPDATE rc_papel_llave SET hasta = ? WHERE llave = ? AND papel = ? AND desde = ? AND hasta = 0")) {
                    for (String fila : p[3].split(";")) {
                        String[] c = fila.split(",", -1);
                        if (c.length != 5 || c[0].isEmpty() || !(c[1].equals("SUPER") || c[1].equals("ADMIN"))) continue;
                        long desde, hasta;
                        try { desde = Long.parseLong(c[2]); hasta = Long.parseLong(c[3]); } catch (Exception e) { continue; }
                        ins.setString(1, c[0]); ins.setString(2, c[1]); ins.setLong(3, desde); ins.setLong(4, hasta); ins.setString(5, c[4].trim().toUpperCase());
                        ins.executeUpdate();
                        if (hasta > 0) { fin.setLong(1, hasta); fin.setString(2, c[0]); fin.setString(3, c[1]); fin.setLong(4, desde); fin.executeUpdate(); }
                    }
                }
                pasarACargosEnCarpeta();
                return 1;
            }
            default -> { return -1; }
        }
    }

    /** La llave personal de la persona dueña de ese ordenador en ese momento (null si no se sabe). */
    private static String llaveDeOrdenador(Connection conn, String dev, long f) {
        try (PreparedStatement ps = conn.prepareStatement("SELECT llave FROM rc_pers WHERE dev = ? AND desde <= ? ORDER BY desde DESC LIMIT 1")) {
            ps.setString(1, dev); ps.setLong(2, f);
            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) return rs.getString(1); }
        } catch (Exception ignored) { }
        // Lo que firmó antes de su primera nota «este ordenador es de…» también es suyo
        try (PreparedStatement ps = conn.prepareStatement("SELECT llave FROM rc_pers WHERE dev = ? ORDER BY desde LIMIT 1")) {
            ps.setString(1, dev);
            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) return rs.getString(1); }
        } catch (Exception ignored) { }
        return null;
    }

    /** Papel de una llave personal en un momento dado (SUPER, ADMIN o SOCIO). f = 0: el de ahora. */
    private static String papelDeLlave(Connection conn, String llave, long f) {
        if (llave == null || llave.isEmpty()) return "SOCIO";
        String r = "SOCIO";
        String sql = f == 0 ? "SELECT papel FROM rc_papel_llave WHERE llave = ? AND hasta = 0"
                : "SELECT papel FROM rc_papel_llave WHERE llave = ? AND desde <= ? AND (hasta = 0 OR hasta >= ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, llave);
            if (f != 0) { ps.setLong(2, f); ps.setLong(3, f); }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if ("SUPER".equals(rs.getString(1))) return "SUPER";
                    if ("ADMIN".equals(rs.getString(1))) r = "ADMIN";
                }
            }
        } catch (Exception ignored) { }
        return r;
    }

    /** Papel del dueño de ese ordenador en ese momento, según las notas de la carpeta. */
    private static String papelEnCarpeta(Connection conn, String dev, long f) {
        String p = papelDeLlave(conn, llaveDeOrdenador(conn, dev, f), f);
        // Lo firmado antes de pasar a la carpeta sigue valiendo como lo decía el servidor (copia guardada aquí)
        if ("SOCIO".equals(p) && f < desdeCargosEnCarpeta()) p = papelesDelServidor() ? papelEnServidor(conn, dev, f) : papelAntiguo(conn, dev, f);
        return p;
    }

    /** Papel con los cargos antiguos por ordenador (los de la contraseña del cargo), para lo firmado antes de pasar a la carpeta. */
    private static String papelAntiguo(Connection conn, String dev, long f) {
        String r = "SOCIO";
        try (PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(rol,'ADMIN') FROM rc_admins WHERE dev = ? AND desde <= ? AND (hasta = 0 OR hasta >= ?)")) {
            ps.setString(1, dev); ps.setLong(2, f); ps.setLong(3, f);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) { if ("SUPER".equals(rs.getString(1))) return "SUPER"; r = "ADMIN"; }
            }
        } catch (Exception ignored) { }
        return r;
    }

    /** Papel actual de cada persona según la carpeta: indicativo o cuenta (sin el «-número» de CB) -> SUPER / ADMIN. */
    private static Map<String, String> papelesEnCarpetaPorIndicativo() {
        Map<String, String> r = new HashMap<>();
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT p.papel, COALESCE(p.cuenta,''), COALESCE(s.id,'') FROM rc_papel_llave p "
                     + "LEFT JOIN rc_pers s ON s.llave = p.llave WHERE p.hasta = 0")) {
            while (rs.next()) {
                for (String n : new String[]{rs.getString(2), rs.getString(3)}) {
                    String ind = n.toUpperCase().replaceAll("-\\d+$", "");
                    if (!ind.isEmpty() && !"SUPER".equals(r.get(ind))) r.put(ind, rs.getString(1));
                }
            }
        } catch (Exception ignored) { }
        return r;
    }

    /** Las llaves personales de un socio (las de sus ordenadores y las que ya tienen cargo a su nombre). */
    private static Set<String> llavesDeSocio(String socio) {
        Set<String> nombres = new HashSet<>();
        String s = socio == null ? "" : socio.trim().toUpperCase();
        if (s.isEmpty()) return new HashSet<>();
        nombres.add(s.replaceAll("-\\d+$", ""));
        nombres.add(cuentaDeSocio(s).toUpperCase().replaceAll("-\\d+$", ""));
        Set<String> r = new java.util.LinkedHashSet<>();
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT llave, COALESCE(id,'') FROM rc_pers")) {
                while (rs.next()) if (nombres.contains(rs.getString(2).toUpperCase().replaceAll("-\\d+$", ""))) r.add(rs.getString(1));
            }
            try (ResultSet rs = st.executeQuery("SELECT llave, COALESCE(cuenta,'') FROM rc_papel_llave")) {
                while (rs.next()) if (nombres.contains(rs.getString(2).toUpperCase().replaceAll("-\\d+$", ""))) r.add(rs.getString(1));
            }
        } catch (Exception ignored) { }
        return r;
    }

    /** PC Radioclub, Super Admin (o Admin con permiso): cambia el papel de un socio en la carpeta. null si va bien, o el motivo. */
    String ponerPapelEnCarpeta(String socio, String papel) {
        Set<String> llaves = llavesDeSocio(socio);
        if (llaves.isEmpty()) return "todavía no se conoce su llave personal: tiene que abrir la versión nueva del programa\n"
                + "y sincronizar con el radioclub al menos una vez. Después vuelve a probar.";
        String id = cuentaDeSocio(socio).toUpperCase();
        int hechas = 0;
        for (String k : llaves) {
            java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
            m.put("papel", papel); m.put("id", id);
            if (publicarNotaCargos("PAPEL", k, m)) hechas++;
        }
        return hechas == 0 ? "no se ha podido guardar el cambio" : null;
    }

    /**
     * Antes de cada sincronización: este ordenador dice en la carpeta de quién es (su llave personal) y, si el radioclub
     * tenía los cargos en el servidor, le pide UNA vez la nota de notario con los cargos que ya había. Mientras no se ha
     * pasado a la carpeta, los cargos se siguen pidiendo al servidor como hasta ahora.
     */
    void prepararCargos() {
        synchronized (candadoPapeles) {
            // CHARLIE SIERRA 26 (carpeta en bitacora26.es): los cargos, por el servidor, como siempre
            if (cargosPorServidorB26()) { traerPapelesDelServidorAhora(); return; }
            // Los demás radioclubs: sin servidor. Si ya tenían cargos en el servidor, se siguen pidiendo hasta tener la nota
            // de notario; si no, van directamente en la carpeta (los nombra el PC Radioclub)
            if (!papelesEnCarpeta()) {
                if (papelesDelServidor()) traerPapelesDelServidorAhora();
                else pasarACargosEnCarpeta();
            }
            if (!syncActivo() || esOrdenadorRadioclub()) return;   // el PC Radioclub es la raíz: no necesita cargo
            java.security.KeyPair pk = llavePersonal();
            if (pk == null) return;
            String llave = b64(pk.getPublic());
            try {
                String miPub = miPubB64(), id = cuentaParaRC().isEmpty() ? personaRC() : cuentaParaRC().toUpperCase();
                if (!(llave + "\n" + id).equals(LibroGuardiaUI.ConfigApp.get("RC_PERS_PUBLICADA", ""))) {
                    java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
                    m.put("k", llave); m.put("id", id);
                    m.put("ps", firmar(pk.getPrivate(), "B26-PERS\n" + miPub + "\n" + llave + "\n" + id));
                    if (publicarNotaCargos("PERS", miPub, m)) LibroGuardiaUI.ConfigApp.put("RC_PERS_PUBLICADA", llave + "\n" + id);
                }
            } catch (Exception ex) {
                System.out.println("[Radioclub] nota de este ordenador: " + ex.getMessage());
            }
            pedirNotario(pk);
        }
    }

    /** Una sola vez por persona: el servidor firma los cargos que ya tenía, y la nota va a la carpeta del radioclub. */
    private void pedirNotario(java.security.KeyPair pk) {
        try {
            if (!papelesDelServidor() || NOTARIO_PUB.isEmpty() || !app.cuentaB26.hayCuenta()) return;
            String cuenta = cuentaParaRC(), club = LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", "");
            if (cuenta.isEmpty() || club.isEmpty()) return;
            String llave = b64(pk.getPublic());
            String marca = "RC_NOTARIO_" + huella(club + "\n" + cuenta + "\n" + llave);
            if ("1".equals(LibroGuardiaUI.ConfigApp.get(marca, ""))) return;
            String prueba = firmar(pk.getPrivate(), "B26-PERSONAL\n" + club + "\n" + cuenta + "\n" + miPubB64());
            String[] r = app.cuentaB26.firmadoB26(cuenta, "rc_notario", "{\"club\":\"" + app.jsonTexto(club) + "\",\"llave\":\""
                    + app.jsonTexto(llave) + "\",\"prueba\":\"" + app.jsonTexto(prueba) + "\"}");
            if (!"200".equals(r[0])) {
                System.out.println("[Radioclub] notario: " + CuentaBitacora.errorJson(r));
                return;
            }
            String texto64 = LibroGuardiaUI.campoJson(r[1], "texto64"), s = LibroGuardiaUI.campoJson(r[1], "s");
            String texto = new String(java.util.Base64.getDecoder().decode(texto64), StandardCharsets.UTF_8);
            java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
            m.put("texto", texto64); m.put("s", s);
            if (publicarNotaCargos("NOTARIO", huella(texto), m)) {
                LibroGuardiaUI.ConfigApp.put(marca, "1");
                System.out.println("[Radioclub] nota de notario guardada para la carpeta del radioclub");
            }
        } catch (Exception ex) {
            System.out.println("[Radioclub] notario: " + ex.getMessage());
        }
    }

    /** Papel (SUPER, ADMIN o SOCIO) de la persona dueña de ese ordenador en ese momento, según el servidor. */
    private static String papelEnServidor(Connection conn, String dev, long f) {
        String r = "SOCIO";
        try (PreparedStatement ps = conn.prepareStatement("SELECT p.papel FROM rc_papeles_srv p JOIN rc_disp_srv d ON d.pid = p.pid "
                + "WHERE d.pub = ? AND p.desde <= ? AND (p.hasta = 0 OR p.hasta >= ?)")) {
            ps.setString(1, dev); ps.setLong(2, f); ps.setLong(3, f);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String p = rs.getString(1);
                    if ("SUPER".equals(p)) return "SUPER";
                    if ("ADMIN".equals(p)) r = "ADMIN";
                }
            }
        } catch (Exception ignored) { }
        return r;
    }

    /** Papel actual de cada persona según el servidor: indicativo (sin el «-número» de las cuentas de CB) -> SUPER / ADMIN. */
    static Map<String, String> papelesActualesPorIndicativo() {
        Map<String, String> r = new HashMap<>();
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT cuenta, papel FROM rc_papeles_srv WHERE hasta = 0")) {
            while (rs.next()) {
                String ind = rs.getString(1).toUpperCase().replaceAll("-\\d+$", "");
                if (!"SUPER".equals(r.get(ind))) r.put(ind, rs.getString(2));
            }
        } catch (Exception ignored) { }
        return r;
    }

    /** La cuenta de Bitácora 26 de un socio (la de su ficha de socio; si no tiene, su indicativo). */
    private static String cuentaDeSocio(String socio) {
        String s = socio == null ? "" : socio.trim().toUpperCase();
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar();
             PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(cuenta,'') FROM socios WHERE (UPPER(TRIM(ind_hf)) = ? OR UPPER(TRIM(ind_cb)) = ?) "
                     + "AND COALESCE(cuenta,'') <> '' LIMIT 1")) {
            ps.setString(1, s); ps.setString(2, s);
            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) { String c = cuentaValida(rs.getString(1)); if (!c.isEmpty()) return c; } }
        } catch (Exception ignored) { }
        return s;
    }

    /**
     * Trae del servidor los papeles del radioclub y los ordenadores de cada persona. Si el radioclub aún no los tiene en el
     * servidor, el PC Radioclub sube los que ya había (una sola vez). La primera vez que este ordenador pasa a usarlos,
     * vuelve a leer todo desde el principio: así se recupera lo que antes se rechazó por el fallo de los cargos por ordenador.
     */
    void traerPapelesDelServidor() {
        synchronized (candadoPapeles) { traerPapelesDelServidorAhora(); }
    }

    private void traerPapelesDelServidorAhora() {
        try {
            if (!syncActivo() || !app.cuentaB26.hayCuenta()) return;
            String cuenta = cuentaParaRC(), club = LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", "");
            if (cuenta.isEmpty() || club.isEmpty()) return;
            String pedir = "{\"club\":\"" + app.jsonTexto(club) + "\"}";
            String[] r = app.cuentaB26.firmadoB26(cuenta, "rc_papeles", pedir);
            if (!"200".equals(r[0])) {
                System.out.println("[Radioclub] papeles del servidor: " + CuentaBitacora.errorJson(r));
                return;
            }
            boolean iniciado = java.util.regex.Pattern.compile("\"iniciado\"\\s*:\\s*true").matcher(r[1]).find();
            if (!iniciado) {
                // La primera vez: el PC Radioclub sube los cargos que tiene; cualquier otro ordenador sube las notas de los
                // cargos FIRMADAS por el PC Radioclub, y el servidor comprueba cada firma (no hace falta el PC Radioclub)
                if (esOrdenadorRadioclub()) subirPapelesIniciales(cuenta, club);
                else probarPapelesConNotasFirmadas(cuenta, club);
                r = app.cuentaB26.firmadoB26(cuenta, "rc_papeles", pedir);
                if (!"200".equals(r[0])) return;
                iniciado = java.util.regex.Pattern.compile("\"iniciado\"\\s*:\\s*true").matcher(r[1]).find();
            }
            String texto = LibroGuardiaUI.campoJson(r[1], "texto");
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
                boolean antesAuto = conn.getAutoCommit();
                conn.setAutoCommit(false);
                try {
                    try (Statement st = conn.createStatement()) {
                        st.execute("DELETE FROM rc_papeles_srv");
                        st.execute("DELETE FROM rc_disp_srv");
                    }
                    try (PreparedStatement pp = conn.prepareStatement("INSERT INTO rc_papeles_srv (pid, cuenta, papel, desde, hasta) VALUES (?, ?, ?, ?, ?)");
                         PreparedStatement pd = conn.prepareStatement("INSERT OR IGNORE INTO rc_disp_srv (pub, pid) VALUES (?, ?)")) {
                        for (String reg : texto.split(";")) {
                            String[] c = reg.split(",", -1);
                            if (c.length == 6 && c[0].equals("P")) {
                                pp.setLong(1, Long.parseLong(c[1])); pp.setString(2, c[2]); pp.setString(3, c[3]);
                                pp.setLong(4, Long.parseLong(c[4])); pp.setLong(5, Long.parseLong(c[5])); pp.executeUpdate();
                            } else if (c.length == 3 && c[0].equals("D")) {
                                pd.setString(1, c[1]); pd.setLong(2, Long.parseLong(c[2])); pd.executeUpdate();
                            }
                        }
                    }
                    if (iniciado && !papelesDelServidor()) {
                        // Primera vez con los papeles del servidor: se vuelve a leer todo (lo ya aplicado no cambia)
                        try (Statement st = conn.createStatement()) { st.execute("DELETE FROM sync_leido"); st.execute("DELETE FROM sync_rech"); }
                        System.out.println("[Radioclub] papeles del servidor activados: se vuelve a leer todo el radioclub");
                    }
                    conn.commit();
                } catch (Exception ex) {
                    conn.rollback();
                    throw ex;
                } finally {
                    conn.setAutoCommit(antesAuto);
                }
            }
            LibroGuardiaUI.ConfigApp.put("RC_PAPELES_SRV", iniciado ? "1" : "0");
            String miPapel = LibroGuardiaUI.campoJson(r[1], "mi_papel");
            if (iniciado && (esOrdenadorRadioclub() || "SUPER".equals(miPapel))) {
                subirPermisosSiCambian(cuenta, club);
                completarCargosEnServidor(cuenta, club);
            }
        } catch (Exception ex) {
            System.out.println("[Radioclub] papeles del servidor: " + ex.getMessage());
        }
    }

    /** Las notas de los cargos firmadas por el PC Radioclub (las tiene cualquier socio en la carpeta del radioclub). */
    private java.util.List<String> notasDeCargosFirmadasPorElRadioclub(String club) {
        java.util.List<String> r = new ArrayList<>();
        File dir = new File(carpetaBaseSync(LibroGuardiaUI.ConfigApp.get("RC_SYNC_CARPETA", "")), CARPETA_SYNC);
        File[] fs = dir.listFiles((x, n) -> n.startsWith("disp_") && n.endsWith(".txt"));
        if (fs == null) return r;
        for (File fi : fs) {
            try (java.io.BufferedReader br = java.nio.file.Files.newBufferedReader(fi.toPath(), StandardCharsets.UTF_8)) {
                String l;
                while ((l = br.readLine()) != null && r.size() < 2000) {
                    if (!l.contains("t=CARGO")) continue;
                    java.util.SortedMap<String, String> m = decodificar(l);
                    if ("CARGO".equals(m.get("t")) && club.equals(m.get("dev")) && "RADIOCLUB".equals(m.get("adm"))) r.add(l.trim());
                }
            } catch (Exception ignored) { }
        }
        return r;
    }

    /** Socio (no PC Radioclub), la primera vez: el servidor aprende los cargos con las notas firmadas por el PC Radioclub. */
    private void probarPapelesConNotasFirmadas(String cuenta, String club) {
        java.util.List<String> notas = notasDeCargosFirmadasPorElRadioclub(club);
        if (notas.isEmpty()) return;
        StringBuilder sb = new StringBuilder();
        for (String n : notas) { if (sb.length() > 0) sb.append(','); sb.append('"').append(app.jsonTexto(n)).append('"'); }
        String[] r = app.cuentaB26.firmadoB26(cuenta, "rc_papeles_probar", "{\"club\":\"" + app.jsonTexto(club) + "\",\"lineas\":[" + sb + "]}");
        System.out.println("[Radioclub] cargos comprobados en el servidor con las notas del PC Radioclub: " + r[0] + " " + r[1]);
    }

    /** PC Radioclub o Super Admin: lo que puede hacer cada papel también lo sabe el servidor (para que lo haga cumplir). */
    private void subirPermisosSiCambian(String cuenta, String club) {
        String json = "{\"club\":\"" + app.jsonTexto(club) + "\",\"permisos\":{\"SUPER\":\"" + app.jsonTexto(permisosDeRol("SUPER"))
                + "\",\"ADMIN\":\"" + app.jsonTexto(permisosDeRol("ADMIN")) + "\",\"SOCIO\":\"" + app.jsonTexto(permisosDeRol("SOCIO")) + "\"}}";
        String h = huella(json);
        if (h.equals(LibroGuardiaUI.ConfigApp.get("RC_PERM_SRV_HUELLA", ""))) return;
        String[] r = app.cuentaB26.firmadoB26(cuenta, "rc_permisos_poner", json);
        if ("200".equals(r[0])) LibroGuardiaUI.ConfigApp.put("RC_PERM_SRV_HUELLA", h);
    }

    /**
     * PC Radioclub o Super Admin, una sola vez: los cargos que este ordenador conoce y el servidor aún no (por ejemplo, los
     * que nombró un Super Admin y no el PC Radioclub) se apuntan en el servidor. No quita ninguno.
     */
    private void completarCargosEnServidor(String cuenta, String club) {
        String marca = "RC_PAPELES_COMPLETOS_" + huella(club);
        if ("1".equals(LibroGuardiaUI.ConfigApp.get(marca, ""))) return;
        Map<String, String> enServidor = papelesActualesPorIndicativo();
        boolean todoBien = true;
        for (Map.Entry<String, String[]> e : cargosPorSocio().entrySet()) {
            String papel = "1".equals(e.getValue()[1]) ? "SUPER" : "2".equals(e.getValue()[1]) ? "ADMIN" : "";
            if (papel.isEmpty() || enServidor.containsKey(e.getKey())) continue;
            String cta = cuentaDeSocio(e.getKey());
            if (cuentaValida(cta).isEmpty()) continue;
            String[] r = app.cuentaB26.firmadoB26(cuenta, "rc_papel_poner", "{\"club\":\"" + app.jsonTexto(club) + "\",\"cuenta\":\""
                    + app.jsonTexto(cta) + "\",\"papel\":\"" + papel + "\"}");
            if (!"200".equals(r[0]) && !"404".equals(r[0])) todoBien = false;   // 404: esa persona no tiene cuenta
            System.out.println("[Radioclub] cargo de un socio apuntado en el servidor: " + r[0] + " " + r[1]);
        }
        if (todoBien) LibroGuardiaUI.ConfigApp.put(marca, "1");
    }

    /** PC Radioclub, una sola vez: sube al servidor los cargos que ya había (Super Admin y Admin) para que mande el servidor. */
    private void subirPapelesIniciales(String cuenta, String club) {
        StringBuilder lista = new StringBuilder();
        for (Map.Entry<String, String[]> e : cargosPorSocio().entrySet()) {
            String papel = "1".equals(e.getValue()[1]) ? "SUPER" : "2".equals(e.getValue()[1]) ? "ADMIN" : "";
            String cta = cuentaDeSocio(e.getKey());
            if (papel.isEmpty() || cuentaValida(cta).isEmpty()) continue;
            if (lista.length() > 0) lista.append(',');
            lista.append("{\"cuenta\":\"").append(app.jsonTexto(cta)).append("\",\"papel\":\"").append(papel).append("\"}");
        }
        String[] r = app.cuentaB26.firmadoB26(cuenta, "rc_papeles_iniciar", "{\"club\":\"" + app.jsonTexto(club) + "\",\"papeles\":[" + lista + "]}");
        System.out.println("[Radioclub] papeles subidos al servidor la primera vez: " + r[0] + " " + r[1]);
    }

    /** PC Radioclub o Super Admin: cambia el papel de una persona en el servidor. Devuelve null si va bien, o el motivo. */
    String ponerPapelEnServidor(String socio, String papel) {
        String cuenta = cuentaParaRC(), club = LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", "");
        if (cuenta.isEmpty() || club.isEmpty()) return "este ordenador no tiene cuenta de Bitácora 26 conectada";
        String[] r = app.cuentaB26.firmadoB26(cuenta, "rc_papel_poner", "{\"club\":\"" + app.jsonTexto(club) + "\",\"cuenta\":\""
                + app.jsonTexto(cuentaDeSocio(socio)) + "\",\"papel\":\"" + papel + "\"}");
        if (!"200".equals(r[0])) return CuentaBitacora.errorJson(r);
        traerPapelesDelServidor();
        return null;
    }

    /** Cargos del radioclub por socio: indicativo -> {uuid, grado, pub, priv, sal2}. */
    private static Map<String, String[]> cargosPorSocio() {
        Map<String, String[]> r = new HashMap<>();
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT UPPER(TRIM(indicativo)), uuid, grado, COALESCE(pub,''), COALESCE(priv,''), COALESCE(sal2,'') FROM rc_cargos "
                     + "WHERE COALESCE(uuid,'') <> '' AND COALESCE(pub,'') <> ''")) {
            while (rs.next()) r.put(rs.getString(1), new String[]{rs.getString(2), String.valueOf(rs.getInt(3)), rs.getString(4), rs.getString(5), rs.getString(6)});
        } catch (Exception ignored) { }
        return r;
    }

    /** En cuántos ordenadores está activado un cargo. */
    private static int cargoActivadoEn(String uuid) {
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar();
             PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM rc_admins WHERE nota = ? AND hasta = 0")) {
            ps.setString(1, "CARGO:" + uuid);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getInt(1) : 0; }
        } catch (Exception e) {
            return 0;
        }
    }

    /** Cargo del operador que está usando este ordenador (por su operador o sus indicativos HF/CB), o null. */
    private String[] miCargo() {
        if (app.operadorActual == null || app.operadorActual.isBlank()) return null;
        Map<String, String[]> cargos = cargosPorSocio();
        List<String> ids = new ArrayList<>();
        ids.add(app.operadorActual.trim().toUpperCase());
        String[] d = app.leerDatosOperador(app.operadorActual);
        if (d != null) for (int i = 0; i < 2 && i < d.length; i++) if (d[i] != null && !d[i].isBlank()) ids.add(d[i].trim().toUpperCase());
        for (String id : ids) if (cargos.containsKey(id)) return cargos.get(id);
        return null;
    }

    private final Set<String> cargosOfrecidos = new HashSet<>();

    /** Tras sincronizar: si el operador tiene un cargo sin activar en este ordenador, se le ofrece activarlo (una vez por sesión). */
    private void ofrecerActivarCargo() {
        if (esOrdenadorRadioclub() || papelesDelServidor() || papelesEnCarpeta()) return;
        String[] c = miCargo();
        if (c == null || !LibroGuardiaUI.ConfigApp.get("RC_VINC_" + c[0], "").isEmpty() || !cargosOfrecidos.add(c[0])) return;
        activarMiCargo(app, false);
    }

    /** Activa en este ordenador el cargo del operador (con la contraseña del cargo que le dio el radioclub). */
    private void activarMiCargo(Component padre, boolean avisarSiNoHay) {
        if (papelesDelServidor() || papelesEnCarpeta()) {
            if (avisarSiNoHay) JOptionPane.showMessageDialog(padre, "Ya no hace falta activar el cargo en cada ordenador.\n\n"
                    + "Tu papel en el radioclub va con tu cuenta de Bitácora 26: vale en cualquier ordenador\n"
                    + "en el que entres con tu cuenta.", "Activar mi cargo", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String[] c = miCargo();
        if (c == null) {
            if (avisarSiNoHay) JOptionPane.showMessageDialog(padre, "El operador " + app.operadorActual + " no tiene ningún cargo en el radioclub.", "Activar mi cargo", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String papel = "1".equals(c[1]) ? "Super Admin" : "Admin";
        if (!LibroGuardiaUI.ConfigApp.get("RC_VINC_" + c[0], "").isEmpty()) {
            if (avisarSiNoHay) JOptionPane.showMessageDialog(padre, "Tu cargo de " + papel + " ya está activado en este ordenador.", "Activar mi cargo", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        for (int intento = 0; intento < 3; intento++) {
            JPasswordField pf = new JPasswordField(16);
            int r = JOptionPane.showConfirmDialog(padre, new Object[]{"<html>" + app.operadorActual + ": en el radioclub eres <b>" + papel + "</b>.<br>"
                            + "Para activarlo en este ordenador, escribe la contraseña del cargo<br>(te la dio el PC Radioclub). Solo se pide una vez en cada ordenador.</html>", pf},
                    "Activar mi cargo", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (r != JOptionPane.OK_OPTION) return;
            java.security.PrivateKey llave = abrirLlaveCargo(pf.getPassword(), c[3], c[4]);
            if (llave == null) {
                JOptionPane.showMessageDialog(padre, "Contraseña del cargo incorrecta.", "Activar mi cargo", JOptionPane.WARNING_MESSAGE);
                continue;
            }
            try {
                String miPub = miPubB64();
                String firma = firmar(llave, "VINC\n" + miPub + "\n" + c[0]);
                LibroGuardiaUI.ConfigApp.put("RC_VINC_" + c[0], firma);
                try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar();
                     PreparedStatement ps = conn.prepareStatement("INSERT INTO rc_admins (dev, nota, desde, hasta, rol) VALUES (?, ?, ?, 0, ?) "
                             + "ON CONFLICT(dev) DO UPDATE SET nota = excluded.nota, rol = excluded.rol, desde = excluded.desde, hasta = 0")) {
                    ps.setString(1, miPub); ps.setString(2, "CARGO:" + c[0]); ps.setLong(3, System.currentTimeMillis());
                    ps.setString(4, "1".equals(c[1]) ? "SUPER" : "ADMIN");
                    ps.executeUpdate();
                }
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(padre, "No se ha podido activar: " + ex.getMessage(), "Activar mi cargo", JOptionPane.ERROR_MESSAGE);
                return;
            }
            JOptionPane.showMessageDialog(padre, "Hecho: tu cargo de " + papel + " está activado en este ordenador.\nLos demás lo sabrán al sincronizar.",
                    "Activar mi cargo", JOptionPane.INFORMATION_MESSAGE);
            sincronizarPronto();
            return;
        }
    }

    /** Un ordenador activa un cargo (firmado con la llave del cargo, que solo se abre con su contraseña). */
    private int aplicarVinculo(Connection conn, String clave, boolean borrar, java.util.SortedMap<String, String> x, String dev, long f, String[] ver, Set<String> tocados) throws Exception {
        // Papeles por persona (los manda el servidor): activar o quitar un cargo en un ordenador ya no cambia nada.
        // Así, abrir una copia nueva del programa nunca le quita el cargo a nadie (fallo del 3-dic-2026).
        if (papelesDelServidor() || papelesEnCarpeta()) return 2;
        String cu = borrar ? (clave.contains("/") ? clave.substring(0, clave.indexOf('/')) : "") : x.getOrDefault("cargo", "");
        if (cu.isEmpty()) return -1;
        if (borrar) {
            try (PreparedStatement ps = conn.prepareStatement("UPDATE rc_admins SET hasta = ? WHERE dev = ? AND nota = ? AND hasta = 0")) {
                ps.setLong(1, f); ps.setString(2, dev); ps.setString(3, "CARGO:" + cu); ps.executeUpdate();
            }
        } else {
            String pub = null;
            int grado = 2;
            try (PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(pub,''), grado FROM rc_cargos WHERE uuid = ?")) {
                ps.setString(1, cu);
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) { pub = rs.getString(1); grado = rs.getInt(2); } }
            }
            if (pub == null || pub.isEmpty()) return 0;   // aún no ha llegado el cargo: se reintenta
            if (!verificar(pub, "VINC\n" + dev + "\n" + cu, x.get("s"))) return -1;   // no sabe la contraseña del cargo
            try (PreparedStatement ps = conn.prepareStatement("INSERT INTO rc_admins (dev, nota, desde, hasta, rol) VALUES (?, ?, ?, 0, ?) "
                    + "ON CONFLICT(dev) DO UPDATE SET nota = excluded.nota, rol = excluded.rol, "
                    + "desde = CASE WHEN rc_admins.hasta = 0 AND rc_admins.nota = excluded.nota THEN rc_admins.desde ELSE excluded.desde END, hasta = 0")) {
                ps.setString(1, dev); ps.setString(2, "CARGO:" + cu); ps.setLong(3, f); ps.setString(4, grado == 1 ? "SUPER" : "ADMIN");
                ps.executeUpdate();
            }
        }
        guardarVersion(conn, "VINC", clave, f, ver == null ? dev : ver[1]);
        tocados.add("VINC|" + clave);
        return 1;
    }

    /** Ventana "Gestionar permisos" (PC Radioclub y Super Admin): qué puede hacer cada papel. El Super Admin lo puede todo. */
    private void abrirGestionPermisos(Component padre) {
        if (!esOrdenadorRadioclub() && !"SUPER".equals(miRol())) {
            JOptionPane.showMessageDialog(padre, "Los permisos solo los gestionan el PC Radioclub y los Super Admin.", "Gestionar permisos", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        DefaultTableModel m = new DefaultTableModel(new Object[]{"Permiso", "Super Admin", "Admin", "Socio"}, 0) {
            @Override public Class<?> getColumnClass(int c) { return c == 0 ? String.class : Boolean.class; }
            @Override public boolean isCellEditable(int r, int c) { return c > 1; }   // el Super Admin lo puede todo: no se toca
        };
        for (String[] p : PERMISOS_RC) m.addRow(new Object[]{p[1], rolTiene("SUPER", p[0]), rolTiene("ADMIN", p[0]), rolTiene("SOCIO", p[0])});
        JTable t = new JTable(m);
        t.setRowHeight(22);
        t.getColumnModel().getColumn(0).setPreferredWidth(420);
        JScrollPane sp = new JScrollPane(t);
        sp.setPreferredSize(new Dimension(700, 300));
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.add(new JLabel("<html>Marca lo que puede hacer cada papel. El <b>PC Radioclub</b> y los <b>Super Admin</b> lo pueden todo: nombrar Super Admin y Admin,<br>"
                + "gestionar los permisos y cambiar la contraseña del radioclub (un Super Admin tiene que saber la actual). Los permisos marcados aquí son para los Admin y los socios.<br>"
                + "Los permisos llegan a todos los ordenadores al sincronizar, y cada uno los comprueba.</html>"), BorderLayout.NORTH);
        p.add(sp, BorderLayout.CENTER);
        if (JOptionPane.showConfirmDialog(padre, p, "Gestionar permisos", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        if (t.isEditing()) t.getCellEditor().stopCellEditing();
        for (int c = 0; c < ROLES_CON_PERMISOS.length; c++) {
            List<String> l = new ArrayList<>();
            for (int r = 0; r < PERMISOS_RC.length; r++) if (Boolean.TRUE.equals(m.getValueAt(r, c + 1))) l.add(PERMISOS_RC[r][0]);
            LibroGuardiaUI.ConfigApp.put("RC_PERM_" + ROLES_CON_PERMISOS[c], String.join(",", l));
        }
        registrarCambio("Cambió los permisos de los papeles del radioclub", "", "");
        sincronizarPronto();
    }

    /**
     * Deja aquí la lista BANDA CIUDADANA entera del radioclub (1 = puesta, 2 = no se pone). proteger: si la que llega es
     * mucho más corta que la de aquí, no se pone. 2.19: la última lista puesta se guarda en la base de datos
     * (rc_listacb_ultima), para volver a ponerla si un día aquí se queda mucho más corta.
     */
    private int aplicarListaCB(Connection conn, String lista, boolean proteger, long f) throws Exception {
                    java.util.List<String[]> fichas = new ArrayList<>();
                    for (String linea : lista.split("\n")) {
                        if (linea.isBlank()) continue;
                        String[] p = linea.split("\u0001", -1);
                        if (p.length < 3) continue;
                        String ind = app.txtCB(p[0]);
                        if (!ind.isEmpty()) fichas.add(new String[]{ind, app.txtCB(p[1]), app.txtCB(p[2])});
                    }
                    if (fichas.isEmpty()) return 2;   // por si llega vacía por un fallo: no se borra la lista
                    // Si la que llega es mucho más corta que la de aquí, no se aplica sola (protección: el 5-dic-2026
                    // un ordenador nuevo publicó 11 fichas y borró 245 en los demás).
                    int aqui = 0;
                    try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM cb_directorio WHERE eliminado = 0")) {
                        if (rs.next()) aqui = rs.getInt(1);
                    }
                    if (proteger && aqui >= 30 && fichas.size() < aqui / 2) {
                        System.out.println("[BANDA CIUDADANA] lista recibida con " + fichas.size() + " fichas y aquí hay " + aqui + ": NO se aplica");
                        return 2;
                    }
                    boolean antesAuto = conn.getAutoCommit();
                    conn.setAutoCommit(false);
                    try {
                        try (Statement st = conn.createStatement()) { st.execute("DELETE FROM cb_directorio"); }
                        try (PreparedStatement ps = conn.prepareStatement(
                                "INSERT OR IGNORE INTO cb_directorio (indicativo, nombre, qth, eliminado, corte) VALUES (?, ?, ?, 0, 0)")) {
                            for (String[] fch : fichas) {
                                ps.setString(1, fch[0]); ps.setString(2, fch[1]); ps.setString(3, fch[2]);
                                ps.addBatch();
                            }
                            ps.executeBatch();
                        }
                        conn.commit();
                    } catch (Exception ex) {
                        conn.rollback();
                        throw ex;
                    } finally {
                        conn.setAutoCommit(antesAuto);
                    }
                    // A partir de aquí solo los contactos NUEVOS pueden añadir fichas: si no, los contactos
                    // antiguos volverían a meter lo que el radioclub acaba de quitar.
                    LibroGuardiaUI.ConfigApp.put("CB_DESDE_QSO", String.valueOf(app.maxIdQsos(conn)));
                    System.out.println("[BANDA CIUDADANA] lista del radioclub recibida: " + fichas.size() + " fichas");
                    SwingUtilities.invokeLater(() -> { if (app.estaEnVistaBandaCiudadana()) app.cargarVistaBandaCiudadana(); });
                    try (Statement st = conn.createStatement()) {
                        st.execute("CREATE TABLE IF NOT EXISTS rc_listacb_ultima (id INTEGER PRIMARY KEY, f INTEGER, n INTEGER, lista TEXT)");
                    }
                    try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO rc_listacb_ultima (id, f, n, lista) VALUES (1, ?, ?, ?)")) {
                        ps.setLong(1, f); ps.setInt(2, fichas.size()); ps.setString(3, lista); ps.executeUpdate();
                    }
                    return 1;
    }

    /**
     * 2.19 (16-dic-2026): si la lista BANDA CIUDADANA de aquí se ha quedado en mucho menos que la última que llegó del
     * radioclub (por ejemplo porque se perdió config.properties y el programa la vació), se vuelve a poner sola.
     * Si es de antes de la 2.19 (no hay copia guardada) y aquí hay muy pocas fichas, se vuelve a leer todo una vez.
     */
    private void repararListaCB(Connection conn) {
        try {
            // Los ordenadores que mandan la lista (PC Radioclub o Super Admin) no: allí quitar fichas es a propósito
            if (puedeEnviarListaCB(conn)) return;
            int aqui = 0;
            try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM cb_directorio WHERE eliminado = 0")) {
                if (rs.next()) aqui = rs.getInt(1);
            }
            try (Statement st = conn.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS rc_listacb_ultima (id INTEGER PRIMARY KEY, f INTEGER, n INTEGER, lista TEXT)");
            }
            String lista = null; int n = 0; long f = 0;
            try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT f, n, lista FROM rc_listacb_ultima WHERE id = 1")) {
                if (rs.next()) { f = rs.getLong(1); n = rs.getInt(2); lista = rs.getString(3); }
            }
            if (lista != null) {
                if (n >= 30 && aqui < n / 2) {
                    int r = aplicarListaCB(conn, lista, false, f);
                    System.out.println("[BANDA CIUDADANA] aquí había " + aqui + " fichas y la última lista del radioclub tiene " + n
                            + ": " + (r == 1 ? "vuelta a poner" : "no se ha podido poner"));
                    if (r == 1) SwingUtilities.invokeLater(() -> { if (app.estaEnVistaBandaCiudadana()) app.cargarVistaBandaCiudadana(); });
                }
                return;
            }
            boolean recibida;
            try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT 1 FROM sync_ver WHERE tipo = 'LISTACB' LIMIT 1")) {
                recibida = rs.next();
            }
            if (recibida && aqui < 30 && LibroGuardiaUI.ConfigApp.get("RC_LISTACB_RELEER_219", "").isEmpty()) {
                try (Statement st = conn.createStatement()) { st.execute("DELETE FROM sync_leido"); }
                LibroGuardiaUI.ConfigApp.put("RC_LISTACB_RELEER_219", "1");
                System.out.println("[BANDA CIUDADANA] solo hay " + aqui + " fichas: se vuelve a leer todo el radioclub una vez para recuperar la lista");
            }
        } catch (Exception e) {
            System.err.println("[BANDA CIUDADANA] no se pudo revisar la lista: " + e.getMessage());
        }
    }

    private int aplicarLinea(Connection conn, String linea, String miPub, Set<String> tocados) {
        try {
            java.util.SortedMap<String, String> m = decodificar(linea);
            String tipo = m.getOrDefault("t", ""), clave = m.getOrDefault("k", ""), d = m.getOrDefault("d", ""), dev = m.getOrDefault("dev", ""), adm = m.getOrDefault("adm", "");
            boolean borrar = "1".equals(m.get("del"));
            long f = Long.parseLong(m.getOrDefault("f", "0"));
            String msg = tipo + "\n" + clave + "\n" + f + "\n" + (borrar ? 1 : 0) + "\n" + d + "\n" + adm;
            if (!verificar(dev, msg, m.get("s"))) { motivoRechazo = "la firma no cuadra (programa reinstalado o copiado de otro ordenador)"; return -1; }   // no viene de quien dice
            if (dev.equals(miPub)) return 2;
            if (estaExpulsado(conn, dev)) { motivoRechazo = "viene de un ordenador expulsado del radioclub"; return -1; }   // ordenador expulsado del radioclub
            String[] ver = versionDe(conn, tipo, clave);
            // Datos del radioclub: lo que manda el PC Radioclub o un Super Admin se aplica aunque aquí haya una versión
            // "más nueva" de otro ordenador; entre ellos, gana lo más reciente
            boolean rcAutoridad = false;
            if (tipo.equals("RC") && !dev.isEmpty()) {
                String papel = rolDeOrdenador(conn, dev, f);
                if (papel.equals("RC") || papel.equals("SUPER")) {
                    long ultimaAut = 0;
                    try { ultimaAut = Long.parseLong(LibroGuardiaUI.ConfigApp.get("RC_F_AUTORIDAD", "0")); } catch (Exception ignored) { }
                    if (f < ultimaAut) return 2;
                    LibroGuardiaUI.ConfigApp.put("RC_F_AUTORIDAD", String.valueOf(f));
                    rcAutoridad = true;
                }
            }
            if (ver != null && Long.parseLong(ver[0]) > f && !rcAutoridad) return 2;   // ya tengo algo más nuevo (si es la misma versión se vuelve a dejar igual)
            // Firma de administrador, si hace falta
            String admin = LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", "");
            if (tipo.equals("ADMIN")) {
                // El primero que se da a conocer como ordenador del radioclub es el que vale (firmado con su propia llave)
                // Después, el ordenador del radioclub puede ceder ese papel a otro (firmado por él)
                String pub = decodificar(d).getOrDefault("pub", "");
                if (borrar || pub.isEmpty()) return -1;
                if (admin.isEmpty()) {
                    if (!pub.equals(dev)) return -1;
                    LibroGuardiaUI.ConfigApp.put("RC_ADMIN_PUB", pub);
                    return 1;
                }
                if (admin.equals(pub)) return 2;                 // ya es ese
                String prueba = decodificar(d).getOrDefault("prueba", "");
                if (!admin.equals(dev) && !prueba.isEmpty()) {
                    // Un administrador se queda con el ordenador del radioclub: tiene que saber la contraseña del radioclub
                    if (!pruebaClaveRadioclubValida(prueba)) return -1;
                    if (!esSuperRol(conn, dev, f)) return 0;     // aún no sé que es Super Admin: se reintenta
                }
                if (admin.equals(dev) || (!prueba.isEmpty() && esSuperRol(conn, dev, f))) {   // el ordenador del radioclub lo cede (o un administrador se queda con él)
                    anotarAdminAnterior(admin, f);
                    LibroGuardiaUI.ConfigApp.put("RC_ADMIN_PUB", pub);
                    guardarVersion(conn, tipo, clave, f, dev);
                    return 1;
                }
                return 2;                                         // un cambio antiguo: no vale, pero no es una falsificación
            }
            if (tipo.equals("VINC")) return aplicarVinculo(conn, clave, borrar, decodificar(d), dev, f, ver, tocados);
            if (TIPOS_CARGOS.contains(tipo)) return aplicarLineaCargos(conn, tipo, clave, borrar, d, dev, f);   // cargos en la carpeta (8-dic-2026)
            if (tipo.equals("CB") && !borrar) {   // 2.34: propuestas de socios y lo que decide un admin
                try { atenderPropuestaCB(conn, clave, decodificar(d), dev, f); } catch (Exception ex) { System.err.println("Propuesta CB: " + ex.getMessage()); }
            }
            String permiso = permisoNecesario(conn, tipo, borrar, ver, dev, decodificar(d), clave);
            if ("?".equals(permiso)) { motivoRechazo = "tipo de dato desconocido (versión antigua o más nueva)"; return -1; }
            if (permiso != null) {
                if (admin.isEmpty()) return 0;              // aún no sé cuál es el PC Radioclub: se reintenta
                // Vale según el papel que tenía ese ordenador en ese momento y lo que el PC Radioclub permite a ese papel
                if (!rolTiene(rolDeOrdenador(conn, dev, f), permiso)) { motivoRechazo = "quien lo mandó no tiene el permiso «" + permiso + "»"; return tipo.equals("CB") ? 2 : -1; }
            }
            versionActualRol = f;
            int r = aplicarEntidad(conn, tipo, clave, borrar, decodificar(d), miPub);
            if (r == -1) motivoRechazo = "datos no válidos";
            if (r != 1) return r;
            guardarVersion(conn, tipo, clave, f, ver == null ? dev : ver[1]);
            tocados.add(tipo + "|" + clave);
            return 1;
        } catch (Exception ex) {
            System.err.println("Sincronización: línea no aplicada: " + ex.getMessage());
            return 0;
        }
    }


    /** Deja en este ordenador un elemento compartido con los datos dados (1 = hecho, 0 = falta algo, -1 = tipo desconocido). */
    private int aplicarEntidad(Connection conn, String tipo, String clave, boolean borrar, java.util.SortedMap<String, String> x, String miPub) throws Exception {
            switch (tipo) {
                case "LOGO" -> {
                    File logo = ficheroLogoRadioclub();
                    if (borrar) {
                        if (logo.isFile() && !logo.delete()) System.err.println("No se pudo borrar el logo");
                    } else {
                        byte[] b = java.util.Base64.getUrlDecoder().decode(x.getOrDefault("png", ""));
                        BufferedImage img = ImageIO.read(new java.io.ByteArrayInputStream(b));
                        if (img == null || img.getWidth() > LOGO_MAX_PIXELES || img.getHeight() > LOGO_MAX_PIXELES) return -1;   // no es un logo válido
                        java.nio.file.Files.write(logo.toPath(), b);
                    }
                }
                case "PERM" -> {
                    if (!borrar) for (String rol : ROLES_CON_PERMISOS) if (x.containsKey(rol)) LibroGuardiaUI.ConfigApp.put("RC_PERM_" + rol, x.get(rol));
                }
                case "CARGO" -> {
                    if (borrar) {
                        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM rc_cargos WHERE uuid = ?")) { ps.setString(1, clave); ps.executeUpdate(); }
                        try (PreparedStatement ps = conn.prepareStatement("UPDATE rc_admins SET hasta = ? WHERE nota = ? AND hasta = 0")) {
                            ps.setLong(1, versionActualRol > 0 ? versionActualRol : System.currentTimeMillis()); ps.setString(2, "CARGO:" + clave); ps.executeUpdate();
                        }
                    } else {
                        try (PreparedStatement ps = conn.prepareStatement("UPDATE rc_admins SET rol = ? WHERE nota = ? AND hasta = 0")) {
                            ps.setString(1, "1".equals(x.getOrDefault("grado", "2")) ? "SUPER" : "ADMIN"); ps.setString(2, "CARGO:" + clave); ps.executeUpdate();
                        }
                        int id = -1;
                        try (PreparedStatement ps = conn.prepareStatement("SELECT id FROM rc_cargos WHERE uuid = ?")) {
                            ps.setString(1, clave);
                            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) id = rs.getInt(1); }
                        }
                        String sql = id < 0 ? "INSERT INTO rc_cargos (indicativo, nombre, grado, sal, clave, pub, priv, sal2, uuid) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)"
                                : "UPDATE rc_cargos SET indicativo = ?, nombre = ?, grado = ?, sal = ?, clave = ?, pub = ?, priv = ?, sal2 = ? WHERE uuid = ?";
                        try (PreparedStatement ps = conn.prepareStatement(sql)) {
                            ps.setString(1, x.getOrDefault("ind", "")); ps.setString(2, x.getOrDefault("nom", ""));
                            ps.setInt(3, Integer.parseInt(x.getOrDefault("grado", "2"))); ps.setString(4, x.getOrDefault("sal", ""));
                            ps.setString(5, x.getOrDefault("clave", "")); ps.setString(6, x.getOrDefault("pub", ""));
                            ps.setString(7, x.getOrDefault("priv", "")); ps.setString(8, x.getOrDefault("sal2", "")); ps.setString(9, clave);
                            ps.executeUpdate();
                        }
                    }
                }
                case "RC" -> {
                    if (!borrar) for (String k : CLAVES_RC_SYNC) if (x.containsKey(k)) LibroGuardiaUI.ConfigApp.put(k, x.get(k));
                }
                case "SOCIO" -> {
                    if (borrar) {
                        try (PreparedStatement p1 = conn.prepareStatement("DELETE FROM socios_cuotas WHERE socio_id IN (SELECT id FROM socios WHERE uuid = ?)");
                             PreparedStatement p2 = conn.prepareStatement("DELETE FROM socios WHERE uuid = ?")) {
                            p1.setString(1, clave); p1.executeUpdate(); p2.setString(1, clave); p2.executeUpdate();
                        }
                    } else {
                        boolean existe;
                        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM socios WHERE uuid = ?")) {
                            ps.setString(1, clave);
                            try (ResultSet rs = ps.executeQuery()) { existe = rs.next(); }
                        }
                        // Ya fusionado con otro (el mismo socio dado de alta en dos ordenadores): no se vuelve a meter
                        if (!existe && socioFusionadoEn(conn, clave) != null) return 2;
                        // Un solo socio por indicativo de radioaficionado. Si llega otro con el mismo, se quedan en uno:
                        // todos los ordenadores eligen el mismo (el de «uuid» más bajo) y se pasan a él las cuotas y la cuenta.
                        // Si no tiene indicativo de radioaficionado, vale el de CB (con los que tampoco lo tienen)
                        String hfNuevo = x.getOrDefault("hf", "").trim().toUpperCase();
                        String cbNuevo = x.getOrDefault("cb", "").trim().toUpperCase();
                        if (!existe && (!hfNuevo.isEmpty() || !cbNuevo.isEmpty())) {
                            String otro = null;
                            String q = !hfNuevo.isEmpty()
                                    ? "SELECT uuid FROM socios WHERE UPPER(TRIM(ind_hf)) = ? AND COALESCE(uuid,'') <> '' AND uuid <> ? LIMIT 1"
                                    : "SELECT uuid FROM socios WHERE TRIM(COALESCE(ind_hf,'')) = '' AND UPPER(TRIM(ind_cb)) = ? AND COALESCE(uuid,'') <> '' AND uuid <> ? LIMIT 1";
                            try (PreparedStatement ps = conn.prepareStatement(q)) {
                                ps.setString(1, hfNuevo.isEmpty() ? cbNuevo : hfNuevo); ps.setString(2, clave);
                                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) otro = rs.getString(1); }
                            }
                            if (otro != null) {
                                if (otro.compareTo(clave) < 0) {   // se queda el que ya estaba: este no entra
                                    apuntarSocioFusionado(conn, clave, otro);
                                    if (x.containsKey("cta")) {
                                        try (PreparedStatement ps = conn.prepareStatement("UPDATE socios SET cuenta = ? WHERE uuid = ? AND COALESCE(cuenta,'') IN ('', '-')")) {
                                            ps.setString(1, x.get("cta").trim().toUpperCase()); ps.setString(2, otro); ps.executeUpdate();
                                        }
                                    }
                                    return 2;
                                }
                                // Se queda el que llega: el que estaba pasa sus cuotas y su cuenta al nuevo y se quita
                                fusionarSocioEn(conn, otro, clave, x);
                                return 1;
                            }
                        }
                        String sql = existe ? "UPDATE socios SET num = ?, ind_hf = ?, ind_cb = ?, nombre = ?, qth = ? WHERE uuid = ?"
                                : "INSERT INTO socios (num, ind_hf, ind_cb, nombre, qth, uuid) VALUES (?, ?, ?, ?, ?, ?)";
                        try (PreparedStatement ps = conn.prepareStatement(sql)) {
                            ps.setInt(1, Integer.parseInt(x.getOrDefault("num", "0"))); ps.setString(2, x.getOrDefault("hf", ""));
                            ps.setString(3, x.getOrDefault("cb", "")); ps.setString(4, x.getOrDefault("nom", ""));
                            ps.setString(5, x.getOrDefault("qth", "")); ps.setString(6, clave);
                            ps.executeUpdate();
                        }
                        // La cuenta de Bitácora 26 del socio (las versiones antiguas no la mandan: entonces no se toca)
                        if (x.containsKey("cta")) {
                            try (PreparedStatement ps = conn.prepareStatement("UPDATE socios SET cuenta = ? WHERE uuid = ?")) {
                                ps.setString(1, x.get("cta").trim().toUpperCase()); ps.setString(2, clave); ps.executeUpdate();
                            }
                        }
                    }
                }
                case "CUOTA" -> {
                    int k = clave.lastIndexOf('/');
                    String socioUuid = clave.substring(0, k);
                    int anio = Integer.parseInt(clave.substring(k + 1));
                    int socioId = -1;
                    try (PreparedStatement ps = conn.prepareStatement("SELECT id FROM socios WHERE uuid = ?")) {
                        ps.setString(1, socioUuid);
                        try (ResultSet rs = ps.executeQuery()) { if (rs.next()) socioId = rs.getInt(1); }
                    }
                    if (socioId < 0) {   // ¿era un socio repetido que se fusionó con otro?
                        String queda = socioFusionadoEn(conn, socioUuid);
                        if (queda != null) {
                            try (PreparedStatement ps = conn.prepareStatement("SELECT id FROM socios WHERE uuid = ?")) {
                                ps.setString(1, queda);
                                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) socioId = rs.getInt(1); }
                            }
                            if (socioId >= 0 && borrar) return 2;   // la cuota del que se quedó no se toca por el repetido
                        }
                    }
                    if (socioId < 0) return borrar ? 2 : 0;   // aún no ha llegado el socio
                    try (PreparedStatement ps = conn.prepareStatement(borrar ? "DELETE FROM socios_cuotas WHERE socio_id = ? AND anio = ?"
                            : "INSERT OR REPLACE INTO socios_cuotas (socio_id, anio, fecha_pago) VALUES (?, ?, ?)")) {
                        ps.setInt(1, socioId); ps.setInt(2, anio);
                        if (!borrar) ps.setString(3, x.getOrDefault("fecha", ""));
                        ps.executeUpdate();
                    }
                }
                case "EXPUL" -> {
                    if (borrar) {
                        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM rc_expulsados WHERE dev = ?")) { ps.setString(1, clave); ps.executeUpdate(); }
                    } else {
                        try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO rc_expulsados (dev, nota) VALUES (?, ?)")) {
                            ps.setString(1, clave); ps.setString(2, x.getOrDefault("nota", "")); ps.executeUpdate();
                        }
                    }
                }
                case "HOLA" -> {   // sirve para saber qué ordenadores hay; el PC Radioclub apunta como socio al de la clave de invitación
                    if (!borrar && esOrdenadorRadioclub() && !x.getOrDefault("soc", "").isBlank()) {
                        String[] d = {x.getOrDefault("shf", ""), x.getOrDefault("scb", ""), x.getOrDefault("snom", ""), x.getOrDefault("sqth", ""), x.getOrDefault("sgrid", "")};
                        if (!app.idOperador(d).isEmpty()) apuntarOperadorDelRadioclub(conn, d);
                    }
                }
                case "LISTACB" -> {
                    // La lista ENTERA del radioclub: aquí se deja igual que allí (se quita lo que allí ya no está)
                    if (borrar) return 2;
                    if (aplicarListaCB(conn, x.getOrDefault("lista", ""), true, versionActualRol) != 1) return 2;
                }
                case "CB" -> {
                    // Fichas sueltas que publican otros ordenadores. YA NO SE APLICAN: la lista que vale es la
                    // entera (LISTACB) que publica el ordenador del radioclub o un superadministrador. Si se
                    // aplicaran, un ordenador con la lista vieja volvería a meter aquí lo que ya se limpió.
                    // Se siguen publicando para que las versiones antiguas sigan recibiendo algo.
                    String ind = app.txtCB(clave);
                    if (true) return 2;
                    if (ind.isEmpty()) return 2;
                    if (borrar) {   // lo ha quitado de la lista el ordenador del radioclub o un superadministrador
                        // Si el operador de este ordenador tiene contactos con ese indicativo en su log, aquí se queda
                        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM qsos WHERE UPPER(TRIM(indicativo)) = ? AND operador = ? LIMIT 1")) {
                            ps.setString(1, ind); ps.setString(2, app.operadorActual == null ? "" : app.operadorActual);
                            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) return 2; }
                        }
                        try (PreparedStatement ps = conn.prepareStatement("UPDATE cb_directorio SET eliminado = 1, corte = ? WHERE indicativo = ? AND eliminado = 0")) {
                            ps.setLong(1, app.maxIdQsos(conn)); ps.setString(2, ind);
                            if (ps.executeUpdate() == 0) return 2;
                        }
                        return 1;
                    }
                    // Cada persona del registro es una ficha: nom/qth y, si las hay, n2/q2, n3/q3...
                    java.util.List<String[]> gente = new ArrayList<>();
                    gente.add(new String[]{app.txtCB(x.getOrDefault("nom", "")), app.txtCB(x.getOrDefault("qth", ""))});
                    for (int i = 2; x.containsKey("n" + i) || x.containsKey("q" + i); i++)
                        gente.add(new String[]{app.txtCB(x.getOrDefault("n" + i, "")), app.txtCB(x.getOrDefault("q" + i, ""))});
                    boolean algunaPuesta = false;
                    for (String[] g : gente) {
                        Integer eliminado = null;
                        try (PreparedStatement ps = conn.prepareStatement(
                                "SELECT eliminado FROM cb_directorio WHERE indicativo = ? AND nombre = ? AND qth = ?")) {
                            ps.setString(1, ind); ps.setString(2, g[0]); ps.setString(3, g[1]);
                            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) eliminado = rs.getInt(1); }
                        }
                        if (eliminado != null && eliminado == 1) continue;   // quitada a mano en este ordenador
                        if (eliminado == null) {
                            try (PreparedStatement ps = conn.prepareStatement(
                                    "INSERT INTO cb_directorio (indicativo, nombre, qth, eliminado, corte) VALUES (?, ?, ?, 0, 0)")) {
                                ps.setString(1, ind); ps.setString(2, g[0]); ps.setString(3, g[1]); ps.executeUpdate();
                            }
                        }
                        algunaPuesta = true;
                    }
                    if (!algunaPuesta) return 2;
                }
                case "RCCLAVE" -> {
                    if (!borrar) {
                        LibroGuardiaUI.ConfigApp.put("RADIOCLUB_CLAVE_SAL", x.getOrDefault("sal", ""));
                        LibroGuardiaUI.ConfigApp.put("RADIOCLUB_CLAVE_VER", x.getOrDefault("ver", ""));
                    }
                }
                case "CLAVETEMP" -> {
                    if (!borrar) {
                        try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO rc_claves_temp (op, sal, hash, f) VALUES (?, ?, ?, ?)")) {
                            ps.setString(1, clave); ps.setString(2, x.getOrDefault("sal", "")); ps.setString(3, x.getOrDefault("hash", ""));
                            ps.setLong(4, Long.parseLong(x.getOrDefault("f", "0"))); ps.executeUpdate();
                        }
                        ponerClaveTemporalLocal(clave, x.getOrDefault("sal", ""), x.getOrDefault("hash", ""), Long.parseLong(x.getOrDefault("f", "0")));
                    }
                }
                case "ROL" -> {
                    long f = versionActualRol;
                    if (borrar) {
                        try (PreparedStatement ps = conn.prepareStatement("UPDATE rc_admins SET hasta = ? WHERE dev = ? AND hasta = 0")) {
                            ps.setLong(1, f); ps.setString(2, clave); ps.executeUpdate();
                        }
                    } else {
                        try (PreparedStatement ps = conn.prepareStatement("INSERT INTO rc_admins (dev, nota, desde, hasta, rol) VALUES (?, ?, ?, 0, ?) "
                                + "ON CONFLICT(dev) DO UPDATE SET nota = excluded.nota, rol = excluded.rol, hasta = 0, desde = CASE WHEN rc_admins.hasta = 0 THEN rc_admins.desde ELSE excluded.desde END")) {
                            ps.setString(1, clave); ps.setString(2, x.getOrDefault("nota", "")); ps.setLong(3, f); ps.setString(4, x.getOrDefault("rol", "ADMIN")); ps.executeUpdate();
                        }
                    }
                }
                case "ACT" -> aplicarActividad(conn, clave, borrar, x);
                case "QSO" -> aplicarQso(conn, clave, borrar, x, miPub);
                case "OPER" -> {
                    // Solo le interesa al ordenador del radioclub: lo apunta como operador y como socio (si no lo era)
                    if (borrar || !esOrdenadorRadioclub()) return 2;   // en los demás ordenadores no se añaden operadores de otros
                    String[] d = {x.getOrDefault("hf", ""), x.getOrDefault("cb", ""), x.getOrDefault("nom", ""), x.getOrDefault("qth", ""), x.getOrDefault("grid", "")};
                    apuntarOperadorDelRadioclub(conn, d);
                }
                default -> { return -1; }
            }
            return 1;
    }

    /** Si en la carpeta compartida ya hay un ordenador del radioclub (distinto de este), devuelve su llave. */
    private String adminEnCarpeta(File dir) {
        File[] fs = dir.listFiles((x, n) -> n.startsWith("disp_") && n.endsWith(".txt"));
        if (fs == null) return null;
        String miPub;
        try { miPub = java.util.Base64.getEncoder().encodeToString(llaveDispositivo().getPublic().getEncoded()); } catch (Exception e) { return null; }
        for (File f : fs) {
            try {
                for (String l : java.nio.file.Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                    if (!l.contains("t=ADMIN")) continue;
                    java.util.SortedMap<String, String> m = decodificar(l);
                    if (!"ADMIN".equals(m.get("t"))) continue;
                    String dev = m.getOrDefault("dev", "");
                    if (!dev.isEmpty() && !dev.equals(miPub)) return dev;
                }
            } catch (Exception ignored) { }
        }
        return null;
    }

    private void aplicarActividad(Connection conn, String uuid, boolean borrar, java.util.SortedMap<String, String> x) throws Exception {
        int numeral = -1;
        String nombreAnt = null;
        try (PreparedStatement ps = conn.prepareStatement("SELECT numeral, nombre FROM actividades WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) { numeral = rs.getInt(1); nombreAnt = rs.getString(2); } }
        }
        if (borrar) {
            if (numeral < 0) return;
            try (PreparedStatement p1 = conn.prepareStatement("DELETE FROM actividad_puntos WHERE actividad = ?");
                 PreparedStatement p2 = conn.prepareStatement("DELETE FROM actividades WHERE uuid = ?")) {
                p1.setString(1, nombreAnt); p1.executeUpdate(); p2.setString(1, uuid); p2.executeUpdate();
            }
            app.soltarContactosHuerfanos(conn, numeral);
            return;
        }
        if (numeral < 0) {
            try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT COALESCE(MAX(numeral), 0) + 1 FROM actividades")) {
                numeral = rs.next() ? rs.getInt(1) : 1;
            }
        }
        String nombre = x.getOrDefault("nombre", "ACTIVIDAD") + " #" + numeral;
        String[] campos = {"tipo", "creador", "bronce", "plata", "oro", "cat6", "cat6u", "fecha", "banda", "modo", "indrc"};
        if (nombreAnt == null) {
            try (PreparedStatement ps = conn.prepareStatement("INSERT INTO actividades (nombre, tipo, operador_creador, umbral_bronce, umbral_plata, umbral_oro, "
                    + "cat6_nombre, cat6_umbral, fecha_creacion, banda_simple, modo_simple, indicativo_rc, numeral, radioclub, uuid) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?)")) {
                ps.setString(1, nombre);
                for (int i = 0; i < campos.length; i++) ps.setString(i + 2, x.getOrDefault(campos[i], ""));
                ps.setInt(13, numeral);
                ps.setString(14, uuid);
                ps.executeUpdate();
            }
        } else {
            try (PreparedStatement ps = conn.prepareStatement("UPDATE actividades SET nombre = ?, tipo = ?, operador_creador = ?, umbral_bronce = ?, umbral_plata = ?, "
                    + "umbral_oro = ?, cat6_nombre = ?, cat6_umbral = ?, fecha_creacion = ?, banda_simple = ?, modo_simple = ?, indicativo_rc = ?, radioclub = 1 WHERE uuid = ?")) {
                ps.setString(1, nombre);
                for (int i = 0; i < campos.length; i++) ps.setString(i + 2, x.getOrDefault(campos[i], ""));
                ps.setString(13, uuid);
                ps.executeUpdate();
            }
            if (!nombre.equals(nombreAnt)) {
                try (PreparedStatement ps = conn.prepareStatement("UPDATE qsos SET actividad = ? WHERE actividad_numeral = ?")) {
                    ps.setString(1, nombre); ps.setInt(2, numeral); ps.executeUpdate();
                }
            }
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM actividad_puntos WHERE actividad = ?")) { ps.setString(1, nombreAnt); ps.executeUpdate(); }
        }
        String puntos = x.getOrDefault("puntos", "");
        if (!puntos.isEmpty()) {
            try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO actividad_puntos (actividad, tipo, valor, puntos) VALUES (?, ?, ?, ?)")) {
                for (String fila : puntos.split("\n")) {
                    String[] c = fila.split("\t");
                    if (c.length < 3) continue;
                    ps.setString(1, nombre); ps.setString(2, c[0]); ps.setString(3, c[1]); ps.setInt(4, Integer.parseInt(c[2]));
                    ps.executeUpdate();
                }
            }
        }
    }

    /** Fecha de la línea que se está aplicando (para saber desde cuándo es administrador). */
    private long versionActualRol = 0;

    /** ¿Ese ordenador era administrador del radioclub en ese momento? */
    private static boolean esAdminRol(Connection conn, String dev, long f) {
        if (papelesEnCarpeta()) return !"SOCIO".equals(papelEnCarpeta(conn, dev, f));
        if (papelesDelServidor()) return !"SOCIO".equals(papelEnServidor(conn, dev, f));
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM rc_admins WHERE dev = ? AND desde <= ? AND (hasta = 0 OR hasta >= ?)")) {
            ps.setString(1, dev); ps.setLong(2, f); ps.setLong(3, f);
            try (ResultSet rs = ps.executeQuery()) { return rs.next(); }
        } catch (Exception e) {
            return false;
        }
    }

    /** ¿Ese ordenador era superadministrador en ese momento? (tiene los mismos poderes que el ordenador del radioclub) */
    private static boolean esSuperRol(Connection conn, String dev, long f) {
        if (papelesEnCarpeta()) return "SUPER".equals(papelEnCarpeta(conn, dev, f));
        if (papelesDelServidor()) return "SUPER".equals(papelEnServidor(conn, dev, f));
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM rc_admins WHERE dev = ? AND rol = 'SUPER' AND desde <= ? AND (hasta = 0 OR hasta >= ?)")) {
            ps.setString(1, dev); ps.setLong(2, f); ps.setLong(3, f);
            try (ResultSet rs = ps.executeQuery()) { return rs.next(); }
        } catch (Exception e) {
            return false;
        }
    }

    /** Lo mismo que soySuperRC, pero se recuerda 30 segundos (para usarlo en cada fila de una tabla). */
    private boolean soySuperRCRapido() {
        long ahora = System.currentTimeMillis();
        if (ahora - superRapidoMs > 30_000) { superRapido = soySuperRC(); superRapidoMs = ahora; }
        return superRapido;
    }
    private volatile boolean superRapido = false;
    private volatile long superRapidoMs = 0;

    private boolean soySuperRC() {
        if (!syncActivo()) return false;
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
            return esSuperRol(conn, java.util.Base64.getEncoder().encodeToString(llaveDispositivo().getPublic().getEncoded()), System.currentTimeMillis());
        } catch (Exception e) {
            return false;
        }
    }

    /** Poderes del ordenador del radioclub: él mismo o un superadministrador. */
    private boolean tienePoderRadioclub() { return esOrdenadorRadioclub() || soySuperRC(); }

    /** Una contraseña temporal para un operador de este ordenador (la ha puesto el radioclub o un superadministrador). */
    private static void ponerClaveTemporalLocal(String op, String sal, String hash, long f) {
        String id = op == null ? "" : op.trim().toUpperCase();
        if (id.isEmpty() || sal.isEmpty() || hash.isEmpty()) return;
        boolean esDeAqui = false;
        for (String o : LibroGuardiaUI.ConfigApp.get("OPERADORES_GUARDADOS", "").split(",")) if (o.trim().equalsIgnoreCase(id)) esDeAqui = true;
        if (!esDeAqui) return;
        long usada = 0;
        try { usada = Long.parseLong(LibroGuardiaUI.ConfigApp.get("OPERADOR_FICHA_" + id + "_TEMP_USADA", "0")); } catch (Exception ignored) { }
        if (f <= usada) return;   // ya se usó
        LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + id + "_TEMP_SAL", sal);
        LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + id + "_TEMP_HASH", hash);
        LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + id + "_TEMP_F", String.valueOf(f));
    }

    /** ¿Es uno de los indicativos del propio radioclub (amateur, CB o especial)? */
    private static boolean esIndicativoDelRadioclub(String ind) {
        if (ind == null || ind.isBlank()) return false;
        String i = ind.trim().toUpperCase();
        for (String k : new String[]{"RADIOCLUB_IND_HF", "RADIOCLUB_IND_CB", "RADIOCLUB_IND_ESP"})
            if (i.equals(LibroGuardiaUI.ConfigApp.get(k, "").trim().toUpperCase())) return true;
        return false;
    }

    private static boolean estaExpulsado(Connection conn, String dev) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM rc_expulsados WHERE dev = ?")) {
            ps.setString(1, dev);
            try (ResultSet rs = ps.executeQuery()) { return rs.next(); }
        }
    }

    /** A partir de cuántos contactos borrados de golpe se pide confirmación antes de borrarlos en el radioclub. */
    static final int LIMITE_BORRADO_MASIVO = 5;

    /** Pregunta si de verdad se quieren borrar muchos contactos del radioclub. Devuelve true si se confirma. */
    private boolean confirmarBorradoMasivo(int n) {
        final boolean[] si = {false};
        Runnable r = () -> {
            Object[] op = {"No, recuperarlos", "Sí, borrarlos en todos"};
            int e = JOptionPane.showOptionDialog(app,
                    "Se van a borrar " + n + " contactos del radioclub de golpe.\n"
                    + "Si se borran, desaparecerán también en los ordenadores de todos los socios.\n\n"
                    + "Si no lo has hecho tú a propósito (por ejemplo, has vuelto a una copia antigua),\n"
                    + "pulsa «No, recuperarlos».",
                    "¿Borrar " + n + " contactos del radioclub?", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, op, op[0]);
            si[0] = e == 1;
        };
        try {
            if (SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeAndWait(r);
        } catch (Exception ex) { return false; }
        return si[0];
    }

    /** Ventana «Recuperar contactos borrados»: lo que otros ordenadores borraron del radioclub, para devolverlo. */
    void abrirPapelera() {
        // Cada contacto borrado: {id, borrado_en, quien, donde, tipo (MILOG / ACT / RC), fecha, hora, indicativo, banda, modo, operador}
        List<String[]> todos = new ArrayList<>();
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement()) {
            try { st.execute("SELECT 1 FROM qsos_papelera LIMIT 1"); } catch (Exception e) { guardarEnPapelera(conn, "", ""); }
            try (Statement st2 = conn.createStatement()) { st2.execute("ALTER TABLE qsos_papelera ADD COLUMN radioclub INTEGER"); } catch (Exception ignored) { }
            try (ResultSet rs = st.executeQuery("SELECT id, borrado_en, COALESCE(borrado_por,''), COALESCE(radioclub,1), COALESCE(actividad,''), COALESCE(actividad_numeral,0), "
                    + "fecha, hora, indicativo, banda, modo, operador FROM qsos_papelera ORDER BY id DESC")) {
                while (rs.next()) {
                    String quien = rs.getString(3).isEmpty() ? "Otro ordenador del radioclub" : rs.getString(3);
                    boolean rc = rs.getInt(4) == 1, act = rs.getInt(6) > 0 && !rs.getString(5).isEmpty();
                    String donde = (rc ? "LOG Radioclub" : "Mi LOG") + (act ? " · " + rs.getString(5) : "");
                    String tipo = rc ? "RC" : act ? "ACT" : "MILOG";
                    todos.add(new String[]{String.valueOf(rs.getInt(1)), nz(rs.getString(2)), quien, donde, tipo, nz(rs.getString(7)), nz(rs.getString(8)),
                            nz(rs.getString(9)), nz(rs.getString(10)), nz(rs.getString(11)), nz(rs.getString(12))});
                }
            }
        } catch (Exception e) {
            JOptionPane.showMessageDialog(app, "No se ha podido abrir la papelera: " + e.getMessage(), "Recuperar contactos borrados", JOptionPane.ERROR_MESSAGE);
            return;
        }
        JDialog d = new JDialog(app, "Recuperar contactos borrados", Dialog.ModalityType.APPLICATION_MODAL);
        final Color SUAVE = new Color(169, 186, 211), TEXTO = new Color(232, 238, 248), FONDO = new Color(27, 38, 56), LINEA = new Color(62, 80, 108);
        java.util.Set<String> marcados = new java.util.HashSet<>();
        String[] filtro = {"TODO"};
        JTextField buscar = new JTextField(14);
        buscar.setToolTipText("Buscar indicativo");
        JPanel lista = new JPanel();
        lista.setOpaque(false);
        lista.setLayout(new BoxLayout(lista, BoxLayout.Y_AXIS));
        JButton recuperar = new JButton("Recuperar"), cerrar = new JButton("Cerrar");
        recuperar.setBackground(new Color(34, 139, 34));
        recuperar.setForeground(Color.WHITE);
        recuperar.setFont(recuperar.getFont().deriveFont(Font.BOLD));
        JLabel cuenta = new JLabel(" ");
        cuenta.setForeground(SUAVE);
        Runnable[] pintar = new Runnable[1];
        Runnable verCuenta = () -> {
            int n = marcados.size();
            cuenta.setText(n == 0 ? "Ninguno marcado" : n == 1 ? "1 marcado" : n + " marcados");
            recuperar.setText(n == 0 ? "Recuperar" : n == 1 ? "Recuperar 1 contacto" : "Recuperar " + n + " contactos");
        };
        pintar[0] = () -> {
            lista.removeAll();
            String q = buscar.getText().trim().toUpperCase();
            String grupoAnt = null;
            JButton[] bGrupo = {null};
            List<String> idsGrupo = new ArrayList<>();
            int vistos = 0;
            for (String[] r : todos) {
                if (!"TODO".equals(filtro[0]) && !filtro[0].equals(r[4])) continue;
                if (!q.isEmpty() && !r[7].toUpperCase().contains(q)) continue;
                vistos++;
                String minuto = r[1].length() >= 16 ? r[1].substring(0, 16) : r[1];
                String clave = minuto + "|" + r[3];
                if (!clave.equals(grupoAnt)) {
                    grupoAnt = clave;
                    long enGrupo = todos.stream().filter(x -> (x[1].length() >= 16 ? x[1].substring(0, 16) : x[1]).equals(minuto) && x[3].equals(r[3])
                            && ("TODO".equals(filtro[0]) || filtro[0].equals(x[4])) && (q.isEmpty() || x[7].toUpperCase().contains(q))).count();
                    String cuando = minuto;
                    try {
                        java.time.LocalDateTime t = java.time.LocalDateTime.parse(minuto.replace(' ', 'T'));
                        cuando = (t.toLocalDate().equals(java.time.LocalDate.now(java.time.ZoneOffset.UTC)) ? "Hoy · " : "")
                                + t.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM HH:mm")) + " UTC";
                    } catch (Exception ignored) { }
                    JPanel cab = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
                    cab.setOpaque(false);
                    cab.setAlignmentX(Component.LEFT_ALIGNMENT);
                    cab.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
                    JLabel tg = new JLabel(cuando + " · " + r[3] + " · " + enGrupo + (enGrupo == 1 ? " contacto" : " contactos"));
                    tg.setFont(new Font("Arial", Font.BOLD, 13));
                    tg.setForeground(LibroGuardiaUI.TEMA_AMBAR);
                    JButton bg = new JButton("Marcar el grupo");
                    bg.setMargin(new Insets(1, 8, 1, 8));
                    final List<String> ids = new ArrayList<>();
                    for (String[] x : todos) if ((x[1].length() >= 16 ? x[1].substring(0, 16) : x[1]).equals(minuto) && x[3].equals(r[3])
                            && ("TODO".equals(filtro[0]) || filtro[0].equals(x[4])) && (q.isEmpty() || x[7].toUpperCase().contains(q))) ids.add(x[0]);
                    bg.addActionListener(e -> {
                        if (marcados.containsAll(ids)) ids.forEach(marcados::remove); else marcados.addAll(ids);
                        pintar[0].run();
                    });
                    cab.add(tg); cab.add(bg);
                    if (lista.getComponentCount() > 0) lista.add(Box.createVerticalStrut(8));
                    lista.add(cab);
                }
                boolean sel = marcados.contains(r[0]);
                JPanel fila = new JPanel(new GridBagLayout()) {
                    @Override protected void paintComponent(Graphics g0) {
                        Graphics2D g = (Graphics2D) g0.create();
                        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        g.setColor(FONDO);
                        g.fillRoundRect(0, 1, getWidth() - 1, getHeight() - 3, 12, 12);
                        g.setColor(marcados.contains(r[0]) ? LibroGuardiaUI.TEMA_AMBAR : LINEA);
                        g.drawRoundRect(0, 1, getWidth() - 1, getHeight() - 3, 12, 12);
                        g.dispose();
                    }
                };
                fila.setOpaque(false);
                fila.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 10));
                fila.setAlignmentX(Component.LEFT_ALIGNMENT);
                fila.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
                fila.setPreferredSize(new Dimension(760, 34));
                JCheckBox ck = new JCheckBox();
                ck.setOpaque(false);
                ck.setSelected(sel);
                ck.addActionListener(e -> { if (ck.isSelected()) marcados.add(r[0]); else marcados.remove(r[0]); verCuenta.run(); fila.repaint(); });
                JLabel ind = new JLabel(r[7]);
                ind.setFont(new Font("Arial", Font.BOLD, 13));
                ind.setForeground(TEXTO);
                JLabel cuandoQso = new JLabel(r[5] + " " + r[6]);
                cuandoQso.setForeground(SUAVE);
                JLabel banda = new JLabel(r[8]), modo = new JLabel(r[9]);
                banda.setForeground(TEXTO); modo.setForeground(TEXTO);
                JLabel quien = ControlEmisoraEtiqueta(r[2], r[2].equals("Yo") ? SUAVE : LibroGuardiaUI.TEMA_AMBAR);
                JLabel op = new JLabel(r[10]);
                op.setForeground(SUAVE);
                GridBagConstraints g = new GridBagConstraints();
                g.anchor = GridBagConstraints.WEST;
                g.insets = new Insets(0, 0, 0, 10);
                Object[][] cols = {{ck, 26}, {ind, 120}, {cuandoQso, 130}, {banda, 55}, {modo, 55}, {quien, 170}, {op, 90}};
                for (int i = 0; i < cols.length; i++) {
                    JComponent c = (JComponent) cols[i][0];
                    c.setPreferredSize(new Dimension((Integer) cols[i][1], 22));
                    g.gridx = i; g.weightx = i == cols.length - 1 ? 1 : 0;
                    fila.add(c, g);
                }
                fila.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                fila.addMouseListener(new java.awt.event.MouseAdapter() {
                    @Override public void mousePressed(java.awt.event.MouseEvent e) { ck.doClick(); }
                });
                lista.add(fila);
            }
            if (vistos == 0) {
                JLabel vacio = new JLabel(todos.isEmpty() ? "La papelera está vacía." : "No hay contactos borrados con ese filtro.");
                vacio.setForeground(SUAVE);
                vacio.setBorder(BorderFactory.createEmptyBorder(20, 4, 20, 4));
                lista.add(vacio);
            }
            verCuenta.run();
            lista.revalidate();
            lista.repaint();
        };
        // Paso 1: filtro y buscador
        JPanel paso1 = ControlEmisora.pasoEmisoras("1 · Busca lo que quieres recuperar");
        JPanel filaFiltro = new JPanel(new BorderLayout(10, 0));
        filaFiltro.setOpaque(false);
        JPanel chips = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        chips.setOpaque(false);
        String[][] opciones = {{"TODO", "Todo"}, {"MILOG", "Mi LOG"}, {"ACT", "Actividades"}, {"RC", "LOG Radioclub"}};
        java.util.List<JToggleButton> botonesChip = new ArrayList<>();
        ButtonGroup grupoChips = new ButtonGroup();
        for (String[] o : opciones) {
            JToggleButton tb = new JToggleButton(o[1], o[0].equals(filtro[0])) {
                @Override protected void paintComponent(Graphics g0) {
                    Graphics2D g = (Graphics2D) g0.create();
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    boolean on = isSelected();
                    g.setColor(on ? LibroGuardiaUI.TEMA_AMBAR : new Color(42, 58, 85));
                    g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, getHeight(), getHeight());
                    g.setColor(on ? LibroGuardiaUI.TEMA_AMBAR : LINEA);
                    g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, getHeight(), getHeight());
                    g.setFont(getFont());
                    FontMetrics fm = g.getFontMetrics();
                    g.setColor(on ? new Color(27, 38, 56) : TEXTO);
                    g.drawString(getText(), (getWidth() - fm.stringWidth(getText())) / 2, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
                    g.dispose();
                }
            };
            tb.setFont(new Font("Arial", Font.PLAIN, 12));
            tb.setFocusPainted(false);
            tb.setBorderPainted(false);
            tb.setContentAreaFilled(false);
            tb.setPreferredSize(new Dimension(tb.getFontMetrics(tb.getFont()).stringWidth(o[1]) + 26, 24));
            tb.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            tb.addActionListener(e -> { filtro[0] = o[0]; pintar[0].run(); chips.repaint(); });
            grupoChips.add(tb);
            botonesChip.add(tb);
            chips.add(tb);
        }
        JPanel busc = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        busc.setOpaque(false);
        JLabel lb = new JLabel("Buscar indicativo:");
        lb.setForeground(SUAVE);
        busc.add(lb); busc.add(buscar);
        buscar.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { pintar[0].run(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { pintar[0].run(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { }
        });
        filaFiltro.add(chips, BorderLayout.WEST);
        filaFiltro.add(busc, BorderLayout.EAST);
        paso1.add(filaFiltro, BorderLayout.CENTER);
        // Paso 2: la lista agrupada
        JPanel paso2 = ControlEmisora.pasoEmisoras("2 · Marca los contactos");
        JLabel nota = new JLabel("Vuelven a donde estaban. Los del radioclub, también a los demás socios.");
        nota.setFont(new Font("Arial", Font.PLAIN, 12));
        nota.setForeground(SUAVE);
        JPanel envoltura = new JPanel(new BorderLayout());
        envoltura.setOpaque(false);
        envoltura.add(lista, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(envoltura);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.setBorder(null);
        sp.getVerticalScrollBar().setUnitIncrement(18);
        sp.setPreferredSize(new Dimension(800, 380));
        JPanel c2 = new JPanel(new BorderLayout(0, 6));
        c2.setOpaque(false);
        c2.add(nota, BorderLayout.NORTH);
        c2.add(sp, BorderLayout.CENTER);
        paso2.add(c2, BorderLayout.CENTER);
        recuperar.addActionListener(e -> {
            if (marcados.isEmpty()) { JOptionPane.showMessageDialog(d, "Marca primero los contactos que quieres recuperar."); return; }
            int hechos = 0;
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
                for (String id : new ArrayList<>(marcados)) {
                    if (recuperarDePapelera(conn, Integer.parseInt(id))) { hechos++; marcados.remove(id); todos.removeIf(x -> x[0].equals(id)); }
                }
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(d, "No se ha podido recuperar: " + ex.getMessage());
            }
            pintar[0].run();
            refrescarTrasSincronizar();
            sincronizarPronto();
            JOptionPane.showMessageDialog(d, hechos == 1 ? "Recuperado 1 contacto." : "Recuperados " + hechos + " contactos.");
        });
        cerrar.addActionListener(e -> d.dispose());
        JPanel pasos = new JPanel(new BorderLayout(0, 10));
        pasos.setBorder(BorderFactory.createEmptyBorder(10, 12, 0, 12));
        pasos.add(paso1, BorderLayout.NORTH);
        pasos.add(paso2, BorderLayout.CENTER);
        JPanel bot = new JPanel(new BorderLayout());
        bot.setBorder(BorderFactory.createEmptyBorder(8, 14, 10, 12));
        JPanel bder = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        bder.add(cerrar); bder.add(recuperar);
        bot.add(cuenta, BorderLayout.WEST);
        bot.add(bder, BorderLayout.EAST);
        JPanel todo = new JPanel(new BorderLayout());
        todo.add(pasos, BorderLayout.CENTER);
        todo.add(bot, BorderLayout.SOUTH);
        pintar[0].run();
        d.setContentPane(todo);
        d.pack();
        d.setLocationRelativeTo(app);
        d.setVisible(true);
    }

    private static String nz(String s) { return s == null ? "" : s; }

    /** Etiqueta redondeada para «Yo» / «Otro ordenador mío». */
    private static JLabel ControlEmisoraEtiqueta(String texto, Color letra) {
        JLabel l = new JLabel(texto) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                FontMetrics fm = g2.getFontMetrics(getFont());
                int w = Math.min(getWidth(), fm.stringWidth(getText()) + 16);
                g2.setColor(new Color(42, 58, 85));
                g2.fillRoundRect(0, 2, w, getHeight() - 4, getHeight() - 4, getHeight() - 4);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        l.setFont(new Font("Arial", Font.PLAIN, 11));
        l.setForeground(letra);
        l.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 0));
        return l;
    }

    /** Devuelve un contacto de la papelera a donde estaba (su LOG, su actividad, el radioclub). Si era del radioclub, se comparte en la próxima sincronización. */
    private static boolean recuperarDePapelera(Connection conn, int id) throws Exception {
        String uuid = null;
        try (PreparedStatement ps = conn.prepareStatement("SELECT uuid FROM qsos_papelera WHERE id = ?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) uuid = rs.getString(1); }
        }
        if (uuid == null) uuid = "";
        boolean existe = false;
        if (!uuid.isEmpty()) try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM qsos WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) { existe = rs.next(); }
        }
        if (!existe) {
            try (PreparedStatement ps = conn.prepareStatement("INSERT INTO qsos (uuid, operador, fecha, hora, indicativo, banda, modo, freq_tx, freq_rx, "
                    + "rst_sent, rst_rcvd, nombre, qth, grid, act_uuid, puntos, num_contactos, estacion, comentario, actividad_numeral, actividad, radioclub, subido) "
                    + "SELECT p.uuid, p.operador, p.fecha, p.hora, p.indicativo, p.banda, p.modo, p.freq_tx, p.freq_rx, p.rst_sent, p.rst_rcvd, p.nombre, p.qth, "
                    + "p.grid, p.act_uuid, p.puntos, p.num_contactos, p.estacion, p.comentario, "
                    + "COALESCE((SELECT a.numeral FROM actividades a WHERE a.uuid = p.act_uuid AND COALESCE(p.act_uuid,'') <> ''), "
                    + "(SELECT a.numeral FROM actividades a WHERE a.numeral = p.actividad_numeral AND p.actividad_numeral > 0), 0), "
                    + "COALESCE((SELECT a.nombre FROM actividades a WHERE a.uuid = p.act_uuid AND COALESCE(p.act_uuid,'') <> ''), "
                    + "(SELECT p.actividad FROM actividades a WHERE a.numeral = p.actividad_numeral AND p.actividad_numeral > 0), ''), COALESCE(p.radioclub, 1), 0 "
                    + "FROM qsos_papelera p WHERE p.id = ?")) {
                ps.setInt(1, id); ps.executeUpdate();
            }
        }
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM sync_pub WHERE tipo = 'QSO' AND clave = ?")) { ps.setString(1, uuid); ps.executeUpdate(); }
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM qsos_papelera WHERE id = ? OR (uuid = ? AND ? <> '')")) {
            ps.setInt(1, id); ps.setString(2, uuid); ps.setString(3, uuid); ps.executeUpdate();
        }
        return true;
    }

    /**
     * Papelera del radioclub: cuando otro ordenador borra un contacto, aquí se guarda una copia completa antes de
     * quitarlo (fecha del borrado y quién lo pidió). Así, si se borra algo por error, se puede recuperar.
     */
    static void guardarEnPapelera(Connection conn, String uuid, String quien) {
        guardarEnPapeleraDonde(conn, "uuid = ?", uuid, quien);
    }

    /** Igual, buscando el contacto por su número (id) en la base de datos: para lo que borra uno mismo. */
    static void guardarEnPapeleraPorId(Connection conn, int id, String quien) {
        guardarEnPapeleraDonde(conn, "id = ?", String.valueOf(id), quien);
    }

    private static void guardarEnPapeleraDonde(Connection conn, String donde, String valor, String quien) {
        try (Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS qsos_papelera (id INTEGER PRIMARY KEY AUTOINCREMENT, borrado_en TEXT, borrado_por TEXT, "
                    + "uuid TEXT, operador TEXT, fecha TEXT, hora TEXT, indicativo TEXT, banda TEXT, modo TEXT, freq_tx TEXT, freq_rx TEXT, "
                    + "rst_sent TEXT, rst_rcvd TEXT, nombre TEXT, qth TEXT, grid TEXT, actividad TEXT, actividad_numeral INTEGER, act_uuid TEXT, "
                    + "puntos INTEGER, num_contactos INTEGER, estacion TEXT, comentario TEXT)");
        } catch (Exception ignored) { }
        try (Statement st = conn.createStatement()) { st.execute("ALTER TABLE qsos_papelera ADD COLUMN radioclub INTEGER"); } catch (Exception ignored) { }
        try (PreparedStatement ps = conn.prepareStatement("INSERT INTO qsos_papelera (borrado_en, borrado_por, uuid, operador, fecha, hora, indicativo, "
                + "banda, modo, freq_tx, freq_rx, rst_sent, rst_rcvd, nombre, qth, grid, actividad, actividad_numeral, act_uuid, puntos, num_contactos, "
                + "estacion, comentario, radioclub) SELECT datetime('now'), ?, uuid, operador, fecha, hora, indicativo, banda, modo, freq_tx, freq_rx, rst_sent, "
                + "rst_rcvd, nombre, qth, grid, actividad, actividad_numeral, act_uuid, puntos, num_contactos, estacion, comentario, COALESCE(radioclub,0) FROM qsos WHERE " + donde)) {
            ps.setString(1, quien == null ? "" : quien);
            if (donde.startsWith("id")) ps.setInt(2, Integer.parseInt(valor)); else ps.setString(2, valor);
            ps.executeUpdate();
        } catch (Exception ignored) { }
    }

    private void aplicarQso(Connection conn, String uuid, boolean borrar, java.util.SortedMap<String, String> x, String miPub) throws Exception {
        if (borrar) {
            String[] ver = versionDe(conn, "QSO", uuid);
            boolean esMio = ver != null && miPub.equals(ver[1]);
            String indQuitado = null;
            try (PreparedStatement ps = conn.prepareStatement("SELECT indicativo FROM qsos WHERE uuid = ? AND UPPER(banda) = 'CB'")) {
                ps.setString(1, uuid);
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) indQuitado = rs.getString(1); }
            }
            if (!esMio) guardarEnPapelera(conn, uuid, "Otro ordenador del radioclub");   // antes de borrarlo, se guarda por si hay que recuperarlo
            try (PreparedStatement ps = conn.prepareStatement(esMio ? "UPDATE qsos SET radioclub = 0 WHERE uuid = ?" : "DELETE FROM qsos WHERE uuid = ?")) {
                ps.setString(1, uuid); ps.executeUpdate();
            }
            if (indQuitado != null) app.quitarDeListaCBSiNoQuedaEnRadioclub(conn, indQuitado);
            return;
        }
        String actUuid = x.getOrDefault("act", "");
        int numeral = 0;
        String actNombre = "";
        if (!actUuid.isEmpty()) {
            try (PreparedStatement ps = conn.prepareStatement("SELECT numeral, nombre FROM actividades WHERE uuid = ?")) {
                ps.setString(1, actUuid);
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) { numeral = rs.getInt(1); actNombre = rs.getString(2); } }
            }
        }
        boolean existe;
        String indAntes = null, bandaAntes = null, indicativoCBCambiado = null;
        try (PreparedStatement ps = conn.prepareStatement("SELECT indicativo, banda FROM qsos WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) { existe = rs.next(); if (existe) { indAntes = rs.getString(1); bandaAntes = rs.getString(2); } }
        }
        if (existe && indAntes != null && "CB".equalsIgnoreCase(bandaAntes) && !app.txtCB(indAntes).equals(app.txtCB(x.getOrDefault("ind", "")))) {
            indicativoCBCambiado = indAntes;   // al terminar, el antiguo se quita de la lista si ya no queda en el radioclub
        }
        String[] n = {"op", "fecha", "hora", "ind", "banda", "modo", "ftx", "frx", "rsts", "rstr", "nom", "qth", "grid", "puntos", "num", "est"};
        String sql = existe
                ? "UPDATE qsos SET operador = ?, fecha = ?, hora = ?, indicativo = ?, banda = ?, modo = ?, freq_tx = ?, freq_rx = ?, rst_sent = ?, rst_rcvd = ?, "
                + "nombre = ?, qth = ?, grid = ?, puntos = ?, num_contactos = ?, estacion = ?, act_uuid = ?, actividad_numeral = ?, actividad = ?, modificado_por = ?, radioclub = 1 WHERE uuid = ?"
                : "INSERT INTO qsos (operador, fecha, hora, indicativo, banda, modo, freq_tx, freq_rx, rst_sent, rst_rcvd, nombre, qth, grid, puntos, num_contactos, "
                + "estacion, act_uuid, actividad_numeral, actividad, modificado_por, radioclub, subido, uuid) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, 1, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < n.length; i++) {
                String v = x.getOrDefault(n[i], "");
                if (n[i].equals("puntos") || n[i].equals("num")) ps.setInt(i + 1, v.isEmpty() ? 0 : Integer.parseInt(v));
                else ps.setString(i + 1, v);
            }
            ps.setString(17, actUuid);
            ps.setInt(18, numeral);
            ps.setString(19, actNombre);
            ps.setString(20, x.getOrDefault("mod", ""));
            ps.setString(21, uuid);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement("UPDATE qsos SET comentario = ? WHERE uuid = ?")) {
            ps.setString(1, x.getOrDefault("com", "")); ps.setString(2, uuid); ps.executeUpdate();
        }
        if (indicativoCBCambiado != null) app.quitarDeListaCBSiNoQuedaEnRadioclub(conn, indicativoCBCambiado);
    }

    /**
     * LOG Radioclub: cualquier socio puede cambiar los datos de un contacto (queda apuntado quién);
     * quitar o borrar contactos de otro operador solo se hace en el ordenador del radioclub.
     */
    /** Pasa los contactos seleccionados (de cualquier log o actividad) a otra actividad, o los saca de la actividad. */
    void pasarSeleccionadosAActividad() {
        int[] filasSel = app.tablaQSOs.getSelectedRows();
        List<Integer> ids = new ArrayList<>();
        for (int f : filasSel) {
            Object idObj = app.modeloTabla.getValueAt(app.tablaQSOs.convertRowIndexToModel(f), app.COL_ESTANDAR_ID);
            if (idObj instanceof Integer) ids.add((Integer) idObj);
        }
        if (ids.isEmpty()) return;
        int numeralActual = app.obtenerNumeralDeActividadDesdeSeleccion();

        // Destinos: "ninguna" (solo si se está en una actividad) y todas las actividades menos la actual
        List<Integer> numerales = new ArrayList<>();
        List<String> internos = new ArrayList<>(), tipos = new ArrayList<>(), indsRc = new ArrayList<>();
        List<Boolean> esRc = new ArrayList<>();
        List<String> etiquetas = new ArrayList<>();
        if (numeralActual > 0) {
            numerales.add(0); internos.add(""); tipos.add(""); esRc.add(false); indsRc.add("");
            etiquetas.add("(Ninguna: sacarlos de esta actividad y dejarlos solo en el log)");
        }
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT numeral, nombre, COALESCE(tipo,'SIMPLE'), COALESCE(radioclub,0), COALESCE(indicativo_rc,'') "
                     + "FROM actividades WHERE numeral > 0 ORDER BY numeral DESC")) {
            while (rs.next()) {
                if (rs.getInt(1) == numeralActual) continue;
                boolean rc = rs.getInt(4) == 1;
                numerales.add(rs.getInt(1));
                internos.add(rs.getString(2));
                tipos.add(rs.getString(3));
                esRc.add(rc);
                indsRc.add(rs.getString(5));
                etiquetas.add(app.nombreVisibleDeActividad(rs.getString(2)) + (rc ? "  (radioclub)" : ""));
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(app, "Error al leer las actividades: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
            return;
        }
        if (numerales.isEmpty()) {
            JOptionPane.showMessageDialog(app, "No hay ninguna otra actividad. Créala primero con Nueva Actividad.", "Pasar a otra actividad", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        // ¿Alguno de los seleccionados está en el LOG Radioclub?
        boolean hayDelRc = false;
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar();
             PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(radioclub,0) FROM qsos WHERE id = ?")) {
            for (int id : ids) {
                ps.setInt(1, id);
                try (ResultSet rs = ps.executeQuery()) { if (rs.next() && rs.getInt(1) == 1) { hayDelRc = true; break; } }
            }
        } catch (Exception ignored) { }

        JComboBox<String> cbAct = new JComboBox<>(etiquetas.toArray(new String[0]));
        JCheckBox chkQuitarRc = new JCheckBox("Quitarlos también del LOG Radioclub (no eran del radioclub)");
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.add(new JLabel("<html>¿A qué actividad pasas " + (ids.size() == 1 ? "este contacto" : "estos " + ids.size() + " contactos") + "?<br>"
                + "No se duplican: cada contacto se queda en su log y cambia de actividad.</html>"), BorderLayout.NORTH);
        p.add(cbAct, BorderLayout.CENTER);
        p.add(chkQuitarRc, BorderLayout.SOUTH);
        final boolean hayDelRcF = hayDelRc;
        Runnable verCasilla = () -> {
            int k = cbAct.getSelectedIndex();
            boolean destinoRc = k >= 0 && esRc.get(k);
            chkQuitarRc.setVisible(hayDelRcF && !destinoRc && numerales.get(Math.max(k, 0)) > 0);
            if (!chkQuitarRc.isVisible()) chkQuitarRc.setSelected(false);
            Window w = SwingUtilities.getWindowAncestor(p);
            if (w != null) w.pack();
        };
        cbAct.addActionListener(e -> verCasilla.run());
        verCasilla.run();
        int r = JOptionPane.showConfirmDialog(app, p, "Pasar a otra actividad", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (r != JOptionPane.OK_OPTION || cbAct.getSelectedIndex() < 0) return;
        int i = cbAct.getSelectedIndex();
        int numeral = numerales.get(i);
        String interno = internos.get(i);
        boolean actRc = esRc.get(i);
        String indRc = indsRc.get(i);
        boolean quitarRc = chkQuitarRc.isVisible() && chkQuitarRc.isSelected();
        if ("PUNTOS".equalsIgnoreCase(tipos.get(i))) {
            int rp = JOptionPane.showConfirmDialog(app, "Es una actividad por puntos: los contactos pasan con 0 puntos\n"
                    + "(luego puedes ajustarlos en la tabla). ¿Continuar?", "Pasar a otra actividad", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (rp != JOptionPane.YES_OPTION) return;
        }

        boolean permisoOtros = !syncActivo() || tengoPermiso("CONTACTOS");
        String yo = app.operadorActual == null ? "" : app.operadorActual;
        int pasados = 0, sinPermiso = 0;
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
            conn.setAutoCommit(false);
            try (PreparedStatement psOp = conn.prepareStatement("SELECT COALESCE(operador,'') FROM qsos WHERE id = ?");
                 PreparedStatement psUpd = conn.prepareStatement("UPDATE qsos SET actividad_numeral = ?, actividad = ?, modificado_por = ?, "
                         + "act_uuid = COALESCE((SELECT uuid FROM actividades WHERE numeral = ? AND numeral > 0), '') WHERE id = ?");
                 PreparedStatement psRc = conn.prepareStatement("UPDATE qsos SET radioclub = 1, "
                         + "estacion = CASE WHEN COALESCE(estacion,'') = '' THEN ? ELSE estacion END WHERE id = ?");
                 PreparedStatement psSinRc = conn.prepareStatement("UPDATE qsos SET radioclub = 0 WHERE id = ?")) {
                for (int id : ids) {
                    String op = "";
                    psOp.setInt(1, id);
                    try (ResultSet rs = psOp.executeQuery()) { if (rs.next()) op = rs.getString(1); }
                    if (!(op.isEmpty() || op.equalsIgnoreCase(yo) || permisoOtros)) { sinPermiso++; continue; }
                    psUpd.setInt(1, numeral);
                    psUpd.setString(2, interno);
                    psUpd.setString(3, yo);
                    psUpd.setInt(4, numeral);
                    psUpd.setInt(5, id);
                    psUpd.executeUpdate();
                    if (actRc) {
                        // En una actividad del radioclub, el contacto también va al LOG Radioclub
                        psRc.setString(1, indRc);
                        psRc.setInt(2, id);
                        psRc.executeUpdate();
                    } else if (quitarRc) {
                        psSinRc.setInt(1, id);
                        psSinRc.executeUpdate();
                    }
                    pasados++;
                }
                conn.commit();
            } catch (Exception exTx) {
                conn.rollback();
                throw exTx;
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(app, "No se han podido pasar los contactos: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
            return;
        }
        String msg = numeral > 0
                ? pasados + (pasados == 1 ? " contacto pasado" : " contactos pasados") + " a la actividad " + app.nombreVisibleDeActividad(interno) + "."
                : pasados + (pasados == 1 ? " contacto sacado" : " contactos sacados") + " de la actividad (siguen en el log).";
        if (sinPermiso > 0) msg += "\n\n" + sinPermiso + " son de otros operadores y tu papel no tiene permiso para cambiarlos.\n"
                + "Hazlo desde el PC Radioclub.";
        if (syncActivo() && pasados > 0 && (actRc || hayDelRc)) msg += "\n\nEl cambio llegará solo a los demás en un par de minutos.";
        JOptionPane.showMessageDialog(app, msg, "Pasar a otra actividad", JOptionPane.INFORMATION_MESSAGE);
        app.cargarQSOsDesdeBaseDatos();
    }

    boolean puedeTocarQso(int idQso, boolean borrar) {
        // Los contactos de un operador solo los cambia ese operador (que ha entrado con su contraseña) o el ordenador del radioclub
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar();
             PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(operador,'') FROM qsos WHERE id = ?")) {
            ps.setInt(1, idQso);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return true;
                String op = rs.getString(1);
                if (op.isEmpty() || op.equalsIgnoreCase(app.operadorActual == null ? "" : app.operadorActual)) return true;
                if (syncActivo() && tengoPermiso("CONTACTOS")) return true;
                JOptionPane.showMessageDialog(app, "Este contacto es de " + op + ".\n\n"
                                + "Solo lo puede " + (borrar ? "quitar o borrar" : "cambiar") + " " + op + " (entrando con su contraseña), el PC Radioclub o quien tenga ese permiso en el radioclub.",
                        "Contacto de otro operador", JOptionPane.INFORMATION_MESSAGE);
                return false;
            }
        } catch (Exception e) {
            return true;
        }
    }

    // ===================== CARGOS DEL RADIOCLUB, CONTRASEÑAS Y REGISTRO DE CAMBIOS =====================
    private static final String SEP_REG = "\u001F";   // separa los datos guardados para deshacer

    /**
     * Contraseña maestra: es la contraseña del radioclub y solo vale EN EL PC RADIOCLUB, para entrar en cualquier usuario
     * de ese ordenador (por ejemplo, si un socio olvida la suya allí). En los ordenadores de los socios no abre nada.
     */
    private static boolean esClaveMaestra(char[] c) {
        if (c == null || c.length == 0) return false;
        String admin = LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", ""), yo = LibroGuardiaUI.ConfigApp.get("SYNC_DEV_PUB", "");
        if (admin.isEmpty() || !admin.equals(yo)) return false;
        String sal = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_CLAVE_SAL", ""), ver = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_CLAVE_VER", "");
        if (sal.isEmpty() || ver.isEmpty()) return false;
        return sha256B64(cifrarClave(c, sal)).equals(ver);
    }

    /** Sal fija para comprobar la contraseña maestra cuando el radioclub todavía no ha puesto la suya. */
    private static final String SAL_SIN_CLAVE_RC = java.util.Base64.getEncoder().encodeToString("Bitacora26-radioclub".getBytes(StandardCharsets.UTF_8));

    private static String sha256B64(String b64) {
        try {
            return java.util.Base64.getEncoder().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(java.util.Base64.getDecoder().decode(b64)));
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * Prueba de que se sabe la contraseña del radioclub (sirve para que un administrador se quede con el ordenador del radioclub).
     * Los demás ordenadores solo guardan una "huella" de esa prueba, así que viéndola no se puede sacar.
     */
    private static boolean pruebaClaveRadioclubValida(String prueba) {
        if (prueba == null || prueba.isEmpty()) return false;
        String sal = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_CLAVE_SAL", ""), ver = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_CLAVE_VER", "");
        return !ver.isEmpty() && sha256B64(prueba).equals(ver);
    }

    /** Pide la contraseña del radioclub. Devuelve la prueba (para mandarla) o null si se cancela o no es correcta. */
    private String pedirClaveRadioclub(Component padre, String para) {
        String sal = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_CLAVE_SAL", "");
        if (sal.isEmpty() && LibroGuardiaUI.ConfigApp.get("RADIOCLUB_CLAVE_VER", "").isEmpty()) sal = "";
        for (int intento = 0; intento < 3; intento++) {
            JPasswordField pf = new JPasswordField(16);
            int r = JOptionPane.showConfirmDialog(padre, new Object[]{"Contraseña del radioclub para " + para + ":", pf},
                    "Contraseña del radioclub", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (r != JOptionPane.OK_OPTION) return null;
            char[] c = pf.getPassword();
            String prueba = cifrarClave(c, sal.isEmpty() ? SAL_SIN_CLAVE_RC : sal);
            if (pruebaClaveRadioclubValida(prueba)) return prueba;
            JOptionPane.showMessageDialog(padre, sal.isEmpty() ? "El ordenador del radioclub todavía no ha puesto contraseña." : "Contraseña incorrecta.",
                    "Contraseña del radioclub", JOptionPane.WARNING_MESSAGE);
        }
        return null;
    }

    // ---- Contraseña de cada operador (se guarda cifrada en este ordenador) ----
    static boolean operadorTieneClave(String id) {
        return !LibroGuardiaUI.ConfigApp.get("OPERADOR_FICHA_" + id + "_CLAVE", "").isEmpty() || !LibroGuardiaUI.ConfigApp.get("OPERADOR_FICHA_" + id + "_TEMP_HASH", "").isEmpty();
    }

    /** Tras entrar con la contraseña temporal: hay que poner una nueva (y la temporal deja de valer). */
    static boolean cambiarTemporalSiHaceFalta(Component padre, String id) {
        if (!entroConTemporal) return true;
        entroConTemporal = false;
        char[] nueva = pedirClaveNueva(padre, "Contraseña nueva de " + id, "<html>Has entrado con una contraseña temporal.<br>Pon ahora tu contraseña nueva:</html>");
        if (nueva == null) return false;
        guardarClaveOperador(id, nueva);
        LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + id + "_TEMP_USADA", LibroGuardiaUI.ConfigApp.get("OPERADOR_FICHA_" + id + "_TEMP_F", "0"));
        LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + id + "_TEMP_SAL", "");
        LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + id + "_TEMP_HASH", "");
        return true;
    }

    static void guardarClaveOperador(String id, char[] clave) {
        String sal = nuevaSal();
        LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + id + "_SAL", sal);
        LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + id + "_CLAVE", cifrarClave(clave, sal));
        ClavesServicios.cambioDeClave(id, clave);   // las claves de sus servicios, cifradas con la contraseña nueva
        CodigoRecuperacion.claveConocida(id, clave);   // para poder recuperarla con el código de recuperación (1.93)
    }

    static boolean claveOperadorCorrecta(String id, char[] clave) {
        entroConTemporal = false;
        if (esClaveMaestra(clave)) return true;   // contraseña del radioclub, solo en el PC Radioclub
        // Contraseña temporal (la ha puesto el radioclub o un superadministrador): vale una vez
        String ts = LibroGuardiaUI.ConfigApp.get("OPERADOR_FICHA_" + id + "_TEMP_SAL", ""), th = LibroGuardiaUI.ConfigApp.get("OPERADOR_FICHA_" + id + "_TEMP_HASH", "");
        String limpia = new String(clave).trim().toUpperCase();
        if (!ts.isEmpty() && !th.isEmpty() && cifrarClave(limpia.toCharArray(), ts).equals(th)) {
            entroConTemporal = true;
            return true;
        }
        String sal = LibroGuardiaUI.ConfigApp.get("OPERADOR_FICHA_" + id + "_SAL", ""), h = LibroGuardiaUI.ConfigApp.get("OPERADOR_FICHA_" + id + "_CLAVE", "");
        boolean aqui = !sal.isEmpty() && !h.isEmpty() && cifrarClave(clave, sal).equals(h);
        // Con cuenta Bitácora 26 la contraseña es la de la cuenta: si no coincide con la de aquí, o se ha cambiado en la web,
        // se pregunta a la cuenta (si hay internet) y se apunta la buena
        String cuenta = CuentaBitacora.cuentaB26DeOperador(id);
        boolean obsoleta = "1".equals(LibroGuardiaUI.ConfigApp.get("OPERADOR_FICHA_" + id + "_CLAVE_OBSOLETA", "0"));
        if (!cuenta.isEmpty() && CuentaBitacora.instanciaB26 != null && (!aqui || obsoleta)) {
            Boolean srv = CuentaBitacora.instanciaB26.cuentaB26.comprobarClaveEnServidor(cuenta, new String(clave));
            if (Boolean.TRUE.equals(srv)) {
                guardarClaveOperador(id, clave);
                LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + id + "_CLAVE_OBSOLETA", "0");
                return true;
            }
            if (Boolean.FALSE.equals(srv)) return false;
        }
        if (aqui) {
            ClavesServicios.aprender(id, clave);   // este ordenador recuerda la llave de sus claves de servicios
            CodigoRecuperacion.claveConocida(id, clave);   // el código de recuperación la guarda (cerrada) si aún no la tenía
        }
        return aqui;
    }

    /** Contraseña temporal fácil de dictar (sin letras que se confunden). */
    private static String claveTemporalAleatoria() {
        String letras = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        java.security.SecureRandom r = new java.security.SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 8; i++) sb.append(letras.charAt(r.nextInt(letras.length())));
        return sb.toString();
    }

    /** La última contraseña aceptada era la temporal: hay que poner una nueva. */
    private static volatile boolean entroConTemporal = false;

    /** Pide dos veces una contraseña nueva. Devuelve null si se cancela. */
    static char[] pedirClaveNueva(Component padre, String titulo, String texto) {
        while (true) {
            JPasswordField p1 = new JPasswordField(16), p2 = new JPasswordField(16);
            int r = JOptionPane.showConfirmDialog(padre, new Object[]{texto, "Contraseña:", p1, "Repítela:", p2}, titulo,
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (r != JOptionPane.OK_OPTION) return null;
            if (p1.getPassword().length < 4) { JOptionPane.showMessageDialog(padre, "Pon como mínimo 4 caracteres.", titulo, JOptionPane.WARNING_MESSAGE); continue; }
            if (!java.util.Arrays.equals(p1.getPassword(), p2.getPassword())) { JOptionPane.showMessageDialog(padre, "Las dos contraseñas no coinciden.", titulo, JOptionPane.WARNING_MESSAGE); continue; }
            return p1.getPassword();
        }
    }

    /**
     * Comprueba la contraseña del operador. Si todavía no tiene, se le pide que ponga una.
     * Devuelve true si se puede seguir.
     */
    boolean comprobarClaveOperador(Component padre, String id, String para) {
        if (id == null || id.isBlank()) return false;
        if (!operadorTieneClave(id)) {
            // 2.27: sin cuenta Bitácora 26 la contraseña es opcional: si no tiene, se sigue sin pedir nada
            if (app.cuentaB26.cuentaB26DeOperador(id).isEmpty()) return true;
            char[] nueva = pedirClaveNueva(padre, "Contraseña de " + id, "<html>El operador <b>" + id + "</b> todavía no tiene contraseña.<br>"
                    + "Ponle una: se pedirá al elegirlo, para que nadie use un operador que no es el suyo.</html>");
            if (nueva == null) return false;
            guardarClaveOperador(id, nueva);
            return true;
        }
        for (int intento = 0; intento < 3; intento++) {
            JPasswordField pf = new JPasswordField(16);
            Object[] opciones = {"Aceptar", "He olvidado mi contraseña", "Cancelar"};
            JOptionPane op = new JOptionPane(new Object[]{"Contraseña de " + id + (para == null ? "" : " para " + para) + ":", pf},
                    JOptionPane.QUESTION_MESSAGE, JOptionPane.DEFAULT_OPTION, null, opciones, opciones[0]);
            JDialog dlg = op.createDialog(padre, "Contraseña del operador");
            dlg.addWindowFocusListener(new java.awt.event.WindowAdapter() {
                @Override public void windowGainedFocus(java.awt.event.WindowEvent e) { pf.requestFocusInWindow(); }
            });
            pf.addActionListener(e -> op.setValue(opciones[0]));   // Intro = Aceptar
            dlg.setVisible(true);
            dlg.dispose();
            Object r = op.getValue();
            if (opciones[1].equals(r)) {
                if (recuperarClaveOperador(padre, id)) return true;
                continue;
            }
            if (!opciones[0].equals(r)) return false;
            if (claveOperadorCorrecta(id, pf.getPassword())) return cambiarTemporalSiHaceFalta(padre, id);
            JOptionPane.showMessageDialog(padre, "Contraseña incorrecta.", "Contraseña del operador", JOptionPane.WARNING_MESSAGE);
        }
        return false;
    }

    /**
     * «He olvidado mi contraseña»: con cuenta Bitácora 26, un código al correo de la cuenta y se pone una nueva
     * (aquí y en la cuenta, que es la misma). Sin cuenta: la contraseña temporal del radioclub.
     */
    /**
     * «He olvidado mi contraseña» (1.95, 8-dic-2026): solo con el código de recuperación que se guardó en un archivo.
     * Sin correo ni servidor: así funciona igual aunque un día no haya servidor.
     */
    private boolean recuperarClaveOperador(Component padre, String id) {
        String cuenta = app.cuentaB26.cuentaB26DeOperador(id);
        if (CodigoRecuperacion.tiene(id)) {
            // 2.02: primero se busca solo el archivo del código en el ordenador
            String[] hallado = buscarCodigoGuardado(id);
            if (hallado != null) {
                JOptionPane.showMessageDialog(padre, "He encontrado tu código de recuperación en:\n" + hallado[1] + "\n\nAhora pon tu contraseña nueva.",
                        "He olvidado mi contraseña", JOptionPane.INFORMATION_MESSAGE);
                return recuperarConCodigo(padre, id, cuenta, hallado[0]);
            }
            Object[] opc = {"Escribir mi código", "No tengo el código: crear uno nuevo", "Cancelar"};
            int r = JOptionPane.showOptionDialog(padre, "<html>No he encontrado en este ordenador el archivo de tu código de recuperación<br>"
                            + "(«Codigo de recuperacion Bitacora 26 - " + id + ".txt»).<br><br>"
                            + "Si lo tienes en otro sitio (un pendrive, el móvil, otro ordenador…), pulsa <b>Escribir mi código</b>.<br>"
                            + "Si lo has perdido, pulsa <b>No tengo el código</b>: pondrás una contraseña nueva y te daré un código nuevo.</html>",
                    "He olvidado mi contraseña", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, opc, opc[0]);
            if (r == 0) return recuperarConCodigo(padre, id, cuenta, null);
            if (r == 1) return codigoNuevoSinAnterior(padre, id, cuenta);
            return false;
        }
        // Todavía sin código (no se ha llegado a crear en ningún ordenador suyo)
        if (esIndicativoDelRadioclub(id)) {
            JOptionPane.showMessageDialog(padre,
                    "El indicativo " + id + " es el del propio radioclub y todavía no tiene código de recuperación.\n\n"
                  + "Si eres superadministrador, entra con tu indicativo de operador y cambia ahí la contraseña\n"
                  + "del radioclub: Mi Estación → Radioclub → Datos del radioclub.",
                    "He olvidado mi contraseña", JOptionPane.INFORMATION_MESSAGE);
            return false;
        }
        // 2.02 (decisión de Javier): sin código, se pone una contraseña nueva y se crea un código nuevo
        return codigoNuevoSinAnterior(padre, id, cuenta);
    }

    /**
     * Busca el archivo «Codigo de recuperacion Bitacora 26 - <op>.txt» (y copias como «… (1).txt») en las carpetas de
     * siempre: Documentos, Escritorio, Descargas (también las de OneDrive) y sus subcarpetas (hasta 3 niveles). Devuelve
     * {código, ruta} del más reciente que de verdad abre el código de este operador, o null.
     */
    static String[] buscarCodigoGuardado(String id) {
        String base = "codigo de recuperacion bitacora 26 - " + id.replaceAll("[^A-Za-z0-9]", "-").toLowerCase(java.util.Locale.ROOT);
        File casa = new File(System.getProperty("user.home"));
        java.util.List<File> raices = new ArrayList<>();
        for (String n : new String[]{"Documents", "Documentos", "Desktop", "Escritorio", "Downloads", "Descargas"}) {
            raices.add(new File(casa, n));
            raices.add(new File(new File(casa, "OneDrive"), n));
        }
        java.util.List<File> hallados = new ArrayList<>();
        java.util.Set<String> vistas = new HashSet<>();
        for (File r : raices) buscarArchivos(r, base, 0, hallados, vistas);
        hallados.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        Pattern pc = Pattern.compile("\\b([A-Z2-9]{4})-?([A-Z2-9]{4})-?([A-Z2-9]{4})\\b");
        for (File f : hallados) {
            try {
                String t = new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).toUpperCase(java.util.Locale.ROOT);
                Matcher m = pc.matcher(t);
                while (m.find()) {
                    String cod = m.group(1) + "-" + m.group(2) + "-" + m.group(3);
                    if (CodigoRecuperacion.abrir(id, cod) != null) return new String[]{cod, f.getAbsolutePath()};
                }
            } catch (Exception ignored) { }
        }
        return null;
    }

    private static void buscarArchivos(File dir, String base, int nivel, java.util.List<File> hallados, java.util.Set<String> vistas) {
        if (dir == null || !dir.isDirectory() || nivel > 3) return;
        try { if (!vistas.add(dir.getCanonicalPath())) return; } catch (Exception e) { return; }
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            String n = f.getName().toLowerCase(java.util.Locale.ROOT);
            // El nombre de siempre, o uno cambiado al guardarlo que se parezca («codigo», «recuperacion», «bitacora»)
            String sin = java.text.Normalizer.normalize(n, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "");
            boolean parecido = n.startsWith(base) || sin.contains("recuperac") || sin.contains("bitacora") || sin.contains("codigo");
            if (f.isFile() && parecido && n.endsWith(".txt") && f.length() < 20_000) hallados.add(f);
            else if (f.isDirectory() && !n.startsWith(".") && !n.equals("node_modules") && !n.equals("appdata")) buscarArchivos(f, base, nivel + 1, hallados, vistas);
        }
    }

    /**
     * «No tengo el código» (2.02, decisión de Javier: es la única salida si se ha perdido): contraseña nueva y código
     * nuevo; el anterior deja de valer. Las claves de los servicios se conservan si este ordenador recuerda su llave.
     * La contraseña de la cuenta Bitácora 26 (la web) no se puede cambiar sin la anterior: se cambia en la web.
     */
    private boolean codigoNuevoSinAnterior(Component padre, String id, String cuenta) {
        boolean conCuenta = !cuenta.isEmpty();
        if (JOptionPane.showConfirmDialog(padre, "<html>Vas a poner una contraseña nueva a <b>" + id + "</b> y te daré un <b>código de recuperación nuevo</b>.<br>"
                        + "El código anterior dejará de valer.<br><br>Guarda bien el nuevo: el programa no te dejará seguir hasta guardarlo en un archivo.</html>",
                "No tengo el código", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) return false;
        char[] nueva;
        while (true) {
            nueva = pedirClaveNueva(padre, "Contraseña nueva de " + id, "<html>Pon tu contraseña nueva"
                    + (conCuenta ? " (al menos 8 caracteres)" : "") + ":</html>");
            if (nueva == null) return false;
            if (conCuenta && nueva.length < 8) {
                JOptionPane.showMessageDialog(padre, "Este operador tiene cuenta Bitácora 26: la contraseña tiene que tener al menos 8 caracteres.",
                        "Contraseña nueva", JOptionPane.WARNING_MESSAGE);
                continue;
            }
            break;
        }
        boolean llaveAqui = ClavesServicios.llaveValida(id) != null;
        guardarClaveOperador(id, nueva);   // las claves de los servicios pasan a la nueva si este ordenador recuerda su llave
        LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + id + "_CLAVE_OBSOLETA", "0");
        LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + id + "_TEMP_SAL", "");
        LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + id + "_TEMP_HASH", "");
        System.out.println("[Recuperación] " + id + ": contraseña nueva y código nuevo sin el código anterior");
        String extra = (llaveAqui ? "" : "\n\nSi tenías puestas claves de servicios online (QRZ, eQSL…) que no se pueden leer, el programa te dirá cuáles volver a escribir.")
                + (conCuenta ? "\n\nLa contraseña de tu cuenta Bitácora 26 (la de la web) sigue siendo la anterior.\n"
                        + "Para cambiarla: bitacora26.es → Mi cuenta → «He olvidado la contraseña» (te llega un código al correo)." : "");
        JOptionPane.showMessageDialog(padre, "Hecho: ya tienes tu contraseña nueva. Ahora te doy tu código de recuperación nuevo." + extra,
                "Contraseña nueva", JOptionPane.INFORMATION_MESSAGE);
        crearYEnsenarCodigo(padre, id, nueva.clone(), null, () -> { });
        java.util.Arrays.fill(nueva, ' ');
        return true;
    }

    // ===================== CÓDIGO DE RECUPERACIÓN (7-dic-2026, versión 1.93) =====================

    /** Contraseña nueva con el código de recuperación: sin servidor y sin perder las claves de los servicios online. */
    private boolean recuperarConCodigo(Component padre, String id, String cuenta, String codigoEncontrado) {
        JTextField txt = new JTextField(16);
        CodigoRecuperacion.Abierto ab = codigoEncontrado == null ? null : CodigoRecuperacion.abrir(id, codigoEncontrado);
        while (ab == null) {
            Object[] form = {"<html>Escribe tu <b>código de recuperación</b> de " + id + ":</html>", txt,
                    "<html><font size='2' color='#8796ad'>Está en el archivo «Codigo de recuperacion Bitacora 26 - " + id.replaceAll("[^A-Za-z0-9]", "-")
                            + ".txt» que guardaste<br>(por ejemplo en Documentos). Es como ABCD-EFGH-JKLM; da igual con o sin guiones.</font></html>"};
            if (JOptionPane.showConfirmDialog(padre, form, "Código de recuperación", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return false;
            ab = CodigoRecuperacion.abrir(id, txt.getText());
            if (ab == null) JOptionPane.showMessageDialog(padre, "Ese no es el código de recuperación de " + id + ".\n\n"
                    + "Mira que esté completo (12 letras y números). Si tienes más de un archivo, vale el más reciente (mira la fecha «Creado»).",
                    "Código de recuperación", JOptionPane.WARNING_MESSAGE);
        }
        boolean conCuenta = !cuenta.isEmpty();
        char[] nueva;
        while (true) {
            nueva = pedirClaveNueva(padre, "Contraseña nueva de " + id, "<html>Código correcto. Pon ahora tu contraseña nueva"
                    + (conCuenta ? " (al menos 8 caracteres:<br>será también la de tu cuenta Bitácora 26 y la de la web)" : "") + ":</html>");
            if (nueva == null) return false;
            if (conCuenta && nueva.length < 8) {
                JOptionPane.showMessageDialog(padre, "Este operador tiene cuenta Bitácora 26: la contraseña tiene que tener al menos 8 caracteres.",
                        "Contraseña nueva", JOptionPane.WARNING_MESSAGE);
                continue;
            }
            break;
        }
        char[] vieja = ab.clave;
        // La llave de la contraseña anterior: así no se pierden las claves de los servicios
        if (vieja != null) ClavesServicios.aprender(id, vieja);
        else if (ab.llave != null) ClavesServicios.usarLlave(id, ab.llave);
        guardarClaveOperador(id, nueva);       // aquí y en «mis ordenadores»; las claves de los servicios pasan a la nueva
        LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + id + "_CLAVE_OBSOLETA", "0");
        String extra = "";
        if (conCuenta && vieja != null) {
            String r = cambiarClaveDeCuenta(cuenta, id, vieja, nueva);
            extra = r == null ? "\nTambién en tu cuenta Bitácora 26 y en la web."
                    : "PENDIENTE".equals(r) ? "\n\nTu cuenta Bitácora 26 (la web) se cambiará sola cuando haya conexión con bitacora26.es."
                    : "\n\nLa contraseña de tu cuenta Bitácora 26 (la web) no se ha podido cambiar (" + r + ").\n"
                      + "Cámbiala en la web con «He olvidado mi contraseña».";
        } else if (conCuenta) {
            extra = "\n\nLa contraseña de tu cuenta Bitácora 26 (la web) sigue siendo la anterior.\n"
                    + "Si quieres cambiarla también, hazlo en la web con «He olvidado mi contraseña».";
        }
        if (vieja != null) java.util.Arrays.fill(vieja, ' ');
        if (ab.llave != null) java.util.Arrays.fill(ab.llave, (byte) 0);
        JOptionPane.showMessageDialog(padre, "Hecho: ya tienes tu contraseña nueva." + extra, "Contraseña nueva", JOptionPane.INFORMATION_MESSAGE);
        return true;
    }

    /**
     * Cambia la contraseña de la cuenta Bitácora 26 (es la misma que la del operador). null si se ha cambiado;
     * "PENDIENTE" si no hay conexión (se vuelve a probar sola, en segundo plano); o el texto del error.
     */
    String cambiarClaveDeCuenta(String cuenta, String id, char[] vieja, char[] nueva) {
        String[] r = app.cuentaB26.firmadoB26(cuenta, "clave_cambiar", "{\"actual\":\"" + app.jsonTexto(new String(vieja))
                + "\",\"nueva\":\"" + app.jsonTexto(new String(nueva)) + "\"}");
        if ("200".equals(r[0])) {
            LibroGuardiaUI.ConfigApp.put("B26_CLAVE_CAMBIO_" + cuenta, String.valueOf(System.currentTimeMillis() / 1000 + 5));
            LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + id + "_CUENTA_PEND", "");
            return null;
        }
        if ("0".equals(r[0]) || r[0].startsWith("5") || "429".equals(r[0])) {
            dejarCambioDeCuentaPendiente(id, vieja, nueva);
            return "PENDIENTE";
        }
        return app.cuentaB26.errorJson(r);
    }

    /**
     * Sin conexión: el cambio de la contraseña de la cuenta se deja apuntado, cifrado con la llave de la contraseña nueva
     * (solo la saben los ordenadores donde se ha entrado con ella), y se vuelve a probar cada vez que se revisa la cuenta.
     */
    static void dejarCambioDeCuentaPendiente(String id, char[] vieja, char[] nueva) {
        String c = ClavesServicios.cifrarConLlave(id, new String(vieja) + "\u0000" + new String(nueva));
        if (c != null) LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + id + "_CUENTA_PEND", c);
    }

    /** En segundo plano (revisión de la cuenta): los cambios de contraseña de la cuenta que quedaron sin hacer por falta de conexión. */
    static void reintentarCambiosDeCuentaPendientes(CuentaBitacora cb) {
        if (cb == null) return;
        for (String op : cb.app.obtenerListaOperadores()) {
            try {
                String pend = LibroGuardiaUI.ConfigApp.get("OPERADOR_FICHA_" + op + "_CUENTA_PEND", "");
                if (pend == null || pend.isEmpty()) continue;
                String cuenta = CuentaBitacora.cuentaB26DeOperador(op);
                if (cuenta.isEmpty()) { LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + op + "_CUENTA_PEND", ""); continue; }
                String t = ClavesServicios.descifrarConLlave(op, pend);
                if (t == null || !t.contains("\u0000")) continue;   // este ordenador no sabe la contraseña nueva: lo hará otro (o al entrar)
                String vieja = t.substring(0, t.indexOf('\u0000')), nueva = t.substring(t.indexOf('\u0000') + 1);
                String[] r = cb.firmadoB26(cuenta, "clave_cambiar", "{\"actual\":\"" + LibroGuardiaUI.jsonTexto(vieja) + "\",\"nueva\":\"" + LibroGuardiaUI.jsonTexto(nueva) + "\"}");
                if ("0".equals(r[0]) || r[0].startsWith("5") || "429".equals(r[0])) continue;   // sigue sin conexión: otra vez más tarde
                LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + op + "_CUENTA_PEND", "");
                if ("200".equals(r[0])) {
                    LibroGuardiaUI.ConfigApp.put("B26_CLAVE_CAMBIO_" + cuenta, String.valueOf(System.currentTimeMillis() / 1000 + 5));
                    System.out.println("[Recuperación] contraseña de la cuenta de " + op + " cambiada (estaba pendiente)");
                    continue;
                }
                // ¿Ya la había cambiado otro ordenador suyo? Entonces no hay nada que avisar
                String[] c = cb.firmadoB26(cuenta, "clave_comprobar", "{\"clave\":\"" + LibroGuardiaUI.jsonTexto(nueva) + "\"}");
                if ("200".equals(c[0])) continue;
                String error = cb.errorJson(r);
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(cb.app, "La contraseña de la cuenta Bitácora 26 de " + op + " (la de la web)\n"
                        + "no se ha podido cambiar a la nueva (" + error + ").\n\nEn este programa vale la nueva. Para la web, cámbiala allí con «He olvidado mi contraseña».",
                        "Contraseña de la cuenta", JOptionPane.WARNING_MESSAGE));
            } catch (Exception ignored) { }
        }
    }

    private final java.util.concurrent.atomic.AtomicBoolean revisandoRecuperacion = new java.util.concurrent.atomic.AtomicBoolean();

    /**
     * Si el operador actual tiene contraseña y aún no tiene código de recuperación, se crea y sale directamente la ventana
     * «GUARDA ESTE CÓDIGO…», que no se cierra hasta guardarlo en un archivo. Con «mis ordenadores», después de sincronizar (puede que otro
     * ordenador suyo ya lo haya creado: entonces vale el mismo y no se hace otro).
     */
    void revisarCodigoRecuperacion(boolean trasSincronizar) {
        if (!SwingUtilities.isEventDispatchThread()) { SwingUtilities.invokeLater(() -> revisarCodigoRecuperacion(trasSincronizar)); return; }
        String op = app.operadorActual == null ? "" : app.operadorActual.trim().toUpperCase();
        if (op.isEmpty() || !app.isVisible() || !operadorTieneClave(op) || CodigoRecuperacion.tiene(op)) return;
        if (syncOpActivo(op) && !trasSincronizar) return;
        // Sin preguntar nada: con la contraseña de esta sesión o con la llave de los servicios que este ordenador ya recuerda.
        // Si no tiene ninguna de las dos, se crea la próxima vez que escriba su contraseña (al abrir, se vuelve a mirar).
        char[] clave = CodigoRecuperacion.claveDeSesion(op);
        javax.crypto.SecretKey llave = clave == null ? ClavesServicios.llaveValida(op) : null;
        if (clave == null && llave == null) return;
        if (!revisandoRecuperacion.compareAndSet(false, true)) return;
        crearYEnsenarCodigo(app, op, clave, llave, () -> revisandoRecuperacion.set(false));
    }

    /** Desde la ficha del operador: un código nuevo (el anterior deja de valer). */
    void codigoRecuperacionNuevo(Component padre, String op) {
        if (op == null || op.isBlank()) return;
        String id = op.trim().toUpperCase();
        if (JOptionPane.showConfirmDialog(padre, "Se va a crear un código de recuperación nuevo para " + id + ".\nEl anterior dejará de valer. ¿Seguimos?",
                "Código de recuperación nuevo", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) return;
        char[] clave = CodigoRecuperacion.claveDeSesion(id);
        if (clave == null) {
            if (!comprobarClaveOperador(padre, id, "crear un código de recuperación nuevo")) return;
            clave = CodigoRecuperacion.claveDeSesion(id);
            if (clave == null) {
                JOptionPane.showMessageDialog(padre, "Para crear el código hace falta entrar con tu contraseña de siempre.", "Código de recuperación nuevo", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
        }
        crearYEnsenarCodigo(padre, id, clave, null, () -> { });
    }

    /** Crea el código (en segundo plano) y lo enseña para guardarlo en un archivo. No va al servidor. */
    private void crearYEnsenarCodigo(Component padre, String op, char[] clave, javax.crypto.SecretKey llave, Runnable alTerminar) {
        Cursor antes = app.getCursor();
        app.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new Thread(() -> {
            String codigo = null;
            try {
                codigo = CodigoRecuperacion.crear(op, clave, llave);
            } catch (Exception e) {
                System.out.println("[Recuperación] no se ha podido crear el código: " + e);
            } finally {
                if (clave != null) java.util.Arrays.fill(clave, ' ');
            }
            final String cod = codigo;
            SwingUtilities.invokeLater(() -> {
                app.setCursor(antes);
                try {
                    if (cod == null) {
                        JOptionPane.showMessageDialog(padre, "No se ha podido crear el código de recuperación. Se volverá a intentar otro día.",
                                "Código de recuperación", JOptionPane.WARNING_MESSAGE);
                        return;
                    }
                    ventanaGuardarCodigo(padre, op, cod);
                } finally {
                    alTerminar.run();
                }
            });
        }, "CodigoRecuperacion").start();
    }

    /**
     * Ventana del código de recuperación (8-dic-2026, idea de Javier): no se puede cerrar con la X; solo se cierra
     * cuando el código se ha guardado en un archivo de texto en el ordenador (así nadie se queda sin él).
     */
    private void ventanaGuardarCodigo(Component padre, String op, String cod) {
        Window w = padre instanceof Window ? (Window) padre : SwingUtilities.getWindowAncestor(padre);
        if (w == null) w = app;
        JDialog d = new JDialog(w, "Código de recuperación de " + op, Dialog.ModalityType.APPLICATION_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);   // no se cierra con la X ni con Alt+F4
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(BorderFactory.createEmptyBorder(16, 22, 16, 22));
        JLabel titulo = new JLabel("<html><div style='width:460px;text-align:center'>GUARDA ESTE CÓDIGO DE RECUPERACIÓN<br>"
                + "<font size='4'>Si se te olvida la contraseña, con él podrás ponerte una nueva</font></div></html>");
        titulo.setFont(titulo.getFont().deriveFont(Font.BOLD, 17f));
        titulo.setForeground(new Color(230, 90, 60));
        JTextField t = new JTextField(cod);
        t.setEditable(false);
        t.setHorizontalAlignment(JTextField.CENTER);
        t.setFont(new Font(Font.MONOSPACED, Font.BOLD, 26));
        t.setMaximumSize(new Dimension(420, 52));
        JLabel texto = new JLabel("<html><div style='width:460px'>Operador: <b>" + op + "</b><br><br>"
                + "Pulsa el botón de abajo y guarda el archivo en tu ordenador (por ejemplo, en Documentos). "
                + "Si un día olvidas tu contraseña: «He olvidado mi contraseña» → «Tengo mi código de recuperación». "
                + "Funciona también sin conexión con bitacora26.es y no se pierden las claves de tus servicios online.<br><br>"
                + "Vale en todos tus ordenadores. Si lo pierdes, saca otro en la ficha del operador (botón «Código de recuperación nuevo»).</div></html>");
        JButton guardar = new JButton("Guardar el código en un archivo…");
        guardar.setFont(guardar.getFont().deriveFont(Font.BOLD, 15f));
        JLabel nota = new JLabel("<html><font size='2' color='#8796ad'>Esta ventana se cerrará cuando hayas guardado el archivo.</font></html>");
        for (JComponent c : new JComponent[]{titulo, t, texto, guardar, nota}) c.setAlignmentX(Component.CENTER_ALIGNMENT);
        p.add(titulo);
        p.add(Box.createVerticalStrut(14));
        p.add(t);
        p.add(Box.createVerticalStrut(14));
        p.add(texto);
        p.add(Box.createVerticalStrut(16));
        p.add(guardar);
        p.add(Box.createVerticalStrut(6));
        p.add(nota);
        guardar.addActionListener(e -> {
            File f = elegirArchivoCodigo(d, op);
            if (f == null) return;   // ha cancelado: la ventana sigue abierta
            String hecho = guardarArchivoCodigo(f, op, cod);
            if (hecho != null) {
                JOptionPane.showMessageDialog(d, "No se ha podido guardar ahí (" + hecho + ").\nElige otra carpeta, por ejemplo Documentos o el Escritorio.",
                        "Guardar el código", JOptionPane.WARNING_MESSAGE);
                return;
            }
            JOptionPane.showMessageDialog(d, "Guardado en:\n" + f.getAbsolutePath() + "\n\nNo lo borres. Si puedes, guarda también una copia fuera del ordenador\n"
                    + "(en un pendrive, en tu correo o impreso en papel).", "Código guardado", JOptionPane.INFORMATION_MESSAGE);
            d.dispose();
        });
        d.setContentPane(p);
        d.getRootPane().setDefaultButton(guardar);
        d.pack();
        d.setResizable(false);
        d.setLocationRelativeTo(w);
        d.setVisible(true);
    }

    /** El usuario elige dónde guardar el archivo (por defecto, Documentos). null si cancela. */
    private static File elegirArchivoCodigo(Component padre, String op) {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Guardar el código de recuperación");
        fc.setFileFilter(new FileNameExtensionFilter("Archivo de texto (*.txt)", "txt"));
        fc.setSelectedFile(new File(fc.getCurrentDirectory(), "Codigo de recuperacion Bitacora 26 - " + op.replaceAll("[^A-Za-z0-9]", "-") + ".txt"));
        while (true) {
            if (fc.showSaveDialog(padre) != JFileChooser.APPROVE_OPTION) return null;
            File f = fc.getSelectedFile();
            if (f == null) return null;
            if (!f.getName().toLowerCase().endsWith(".txt")) f = new File(f.getParentFile(), f.getName() + ".txt");
            if (f.exists() && JOptionPane.showConfirmDialog(padre, "Ya hay un archivo con ese nombre:\n" + f.getName() + "\n\n¿Lo cambio por el código nuevo?",
                    "Guardar el código", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) continue;
            return f;
        }
    }

    /** Escribe el archivo y comprueba que se ha guardado de verdad. null si todo bien, o el motivo del fallo. */
    private static String guardarArchivoCodigo(File f, String op, String cod) {
        String fecha = new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm").format(new java.util.Date());
        String txt = String.join("\r\n",
                "BITÁCORA 26 - CÓDIGO DE RECUPERACIÓN DE LA CONTRASEÑA",
                "",
                "Operador: " + op,
                "Código:   " + cod,
                "Creado:   " + fecha,
                "",
                "Si se te olvida la contraseña de este operador:",
                "  1. En la ventana de la contraseña, pulsa «He olvidado mi contraseña».",
                "  2. Pulsa «Tengo mi código de recuperación».",
                "  3. Escribe este código y pon una contraseña nueva.",
                "",
                "Funciona también sin conexión con bitacora26.es y no se pierden las claves de tus servicios online.",
                "Vale en todos tus ordenadores. Si sacas un código nuevo, este deja de valer.",
                "Guarda este archivo en un sitio seguro y no se lo des a nadie.", "");
        try {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            b.write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});   // para que el Bloc de notas vea bien las tildes
            b.write(txt.getBytes(StandardCharsets.UTF_8));
            java.nio.file.Files.write(f.toPath(), b.toByteArray());
            String leido = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            return leido.contains(cod) ? null : "el archivo no ha quedado bien";
        } catch (Exception ex) {
            return ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
        }
    }

    /** Contraseña cifrada (PBKDF2, no se puede leer). */
    private static String cifrarClave(char[] clave, String sal) {
        try {
            javax.crypto.SecretKeyFactory f = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] h = f.generateSecret(new javax.crypto.spec.PBEKeySpec(clave, java.util.Base64.getDecoder().decode(sal), 120_000, 256)).getEncoded();
            return java.util.Base64.getEncoder().encodeToString(h);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static String nuevaSal() {
        byte[] b = new byte[16];
        new java.security.SecureRandom().nextBytes(b);
        return java.util.Base64.getEncoder().encodeToString(b);
    }

    /**
     * Un operador que es socio del radioclub: en el ordenador del radioclub se añade a la lista de operadores
     * (sin cambiar su ficha si ya estaba) y a la lista de socios (si no estaba ya, por su indicativo HF o CB).
     */
    private void apuntarOperadorDelRadioclub(Connection conn, String[] d) throws Exception {
        String id = app.idOperador(d);
        if (id.isEmpty()) return;
        if (esIndicativoDelRadioclub(d[0]) || esIndicativoDelRadioclub(d[1])) return;   // el radioclub no es un socio
        List<String> lista = app.obtenerListaOperadores();
        if (!lista.contains(id)) {
            lista.add(id);
            app.guardarListaOperadores(lista);
            String k = "OPERADOR_FICHA_" + id + "_";
            LibroGuardiaUI.ConfigApp.put(k + "HF", d[0]); LibroGuardiaUI.ConfigApp.put(k + "CB", d[1]); LibroGuardiaUI.ConfigApp.put(k + "NOMBRE", d[2]);
            LibroGuardiaUI.ConfigApp.put(k + "QTH", d[3]); LibroGuardiaUI.ConfigApp.put(k + "GRID", d[4]);
        }
        // El indicativo CB del socio va SIEMPRE a la lista BANDA CIUDADANA, no solo la primera vez
        // (antes, si el operador ya estaba, su CB nunca llegaba a la lista)
        app.anadirOperadorCBAlDirectorio(d);
        LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + id + "_SOCIO", "1");
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM socios WHERE (? <> '' AND UPPER(ind_hf) = ?) OR (? <> '' AND UPPER(ind_cb) = ?)")) {
            ps.setString(1, d[0]); ps.setString(2, d[0]); ps.setString(3, d[1]); ps.setString(4, d[1]);
            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) return; }   // ya es socio
        }
        int num = 1;
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT COALESCE(MAX(num), 0) + 1 FROM socios")) { if (rs.next()) num = rs.getInt(1); }
        try (PreparedStatement ps = conn.prepareStatement("INSERT INTO socios (num, ind_hf, ind_cb, nombre, qth, uuid) VALUES (?, ?, ?, ?, ?, lower(hex(randomblob(16))))")) {
            ps.setInt(1, num); ps.setString(2, d[0]); ps.setString(3, d[1]); ps.setString(4, d[2]); ps.setString(5, d[3]);
            ps.executeUpdate();
        }
        socioNuevoPorSync = true;
    }

    /** Guarda si el operador es socio del radioclub y, si lo es, hace que llegue al radioclub. */
    void marcarOperadorSocio(String id, String[] datos, boolean socio) {
        if (id == null || id.isEmpty()) return;
        LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + id + "_SOCIO", socio ? "1" : "0");
        if (socio && syncActivo() && tengoPermiso("SOCIOS")) {
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
                apuntarOperadorDelRadioclub(conn, datos);
            } catch (Exception ex) {
                System.err.println("No se pudo apuntar el socio: " + ex.getMessage());
            }
            socioNuevoPorSync = false;
        }
        sincronizarPronto();   // en los demás ordenadores, se envía al del radioclub
    }

    /** ¿Este ordenador es el del radioclub? */
    boolean esteEsElOrdenadorDelRadioclub() {
        return esOrdenadorRadioclub();
    }

    /**
     * ¿Manda este ordenador sobre la lista BANDA CIUDADANA? Mandan el ordenador del radioclub y los
     * superadministradores: son los que publican la lista entera y los que la alimentan con los contactos.
     */
    /** 12-dic-2026: se pone a true solo mientras dura la sincronización del botón «Actualizar base de datos» (tras el «sí»). */
    static volatile boolean enviarListaCBPedido = false;

    // ===================== 2.34: PROPUESTAS DE INDICATIVOS PARA LA LISTA BANDA CIUDADANA =====================
    // Un socio que guarda un contacto de CB del radioclub con un indicativo que no está en la lista lo propone.
    // Viaja como ficha «CB» con prop=1 (las versiones antiguas no aplican fichas CB sueltas: no les afecta).
    // Lo acepta o rechaza quien tenga el permiso LISTACB (Admin o Super Admin con permiso, o el PC Radioclub);
    // la decisión viaja como ficha «CB» con dec=A/R. Al aceptar, el PC Radioclub y los Super Admin lo meten en la
    // lista y la mandan a todos sin preguntar (el «sí» es aceptar).
    /** La lista entera se manda en la próxima sincronización porque se ha aceptado un indicativo. */
    static volatile boolean listaCBPorAceptar = false;
    private volatile boolean listaCBUsadaEnEsta = false;
    /** Propuestas nuevas llegadas (para el aviso). */
    static volatile int propuestasCBNuevas = 0;
    private static final long PROPUESTA_CB_CADUCA_MS = 60L * 24 * 3600 * 1000;

    /** Desde aquí se propone un indicativo (al guardar un contacto de CB del radioclub que no está en la lista). */
    void proponerIndicativoCB(Connection conn, String ind, String nombre, String qth) {
        String i = app.txtCB(ind);
        if (i.isEmpty() || !syncActivo()) return;
        try (PreparedStatement ps = conn.prepareStatement("INSERT INTO cb_propuestas (indicativo, nombre, qth, quien, dev, f, estado, aqui, decidi) "
                + "VALUES (?, ?, ?, ?, '', ?, 'P', 1, 0) ON CONFLICT(indicativo) DO NOTHING")) {
            ps.setString(1, i); ps.setString(2, app.txtCB(nombre)); ps.setString(3, app.txtCB(qth));
            ps.setString(4, LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual.trim().toUpperCase());
            ps.setLong(5, System.currentTimeMillis());
            ps.executeUpdate();
        } catch (Exception ex) {
            System.err.println("No se pudo proponer " + i + " para la lista BANDA CIUDADANA: " + ex.getMessage());
        }
    }

    private void atenderPropuestaCB(Connection conn, String clave, java.util.SortedMap<String, String> x, String dev, long f) throws Exception {
        String ind = app.txtCB(clave);
        if (ind.isEmpty()) return;
        boolean enLista;
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM cb_directorio WHERE indicativo = ? AND eliminado = 0 LIMIT 1")) {
            ps.setString(1, ind);
            try (ResultSet rs = ps.executeQuery()) { enLista = rs.next(); }
        }
        String nom = app.txtCB(x.getOrDefault("nom", "")), qth = app.txtCB(x.getOrDefault("qth", "")), op = x.getOrDefault("op", "");
        if ("1".equals(x.get("prop"))) {
            long pf = f;
            try { pf = Long.parseLong(x.getOrDefault("pf", String.valueOf(f))); } catch (NumberFormatException ignored) { }
            if (enLista || pf < System.currentTimeMillis() - PROPUESTA_CB_CADUCA_MS) return;
            try (PreparedStatement ps = conn.prepareStatement("INSERT INTO cb_propuestas (indicativo, nombre, qth, quien, dev, f, estado, aqui, decidi) "
                    + "VALUES (?, ?, ?, ?, ?, ?, 'P', 0, 0) ON CONFLICT(indicativo) DO NOTHING")) {
                ps.setString(1, ind); ps.setString(2, nom); ps.setString(3, qth); ps.setString(4, op); ps.setString(5, dev); ps.setLong(6, pf);
                if (ps.executeUpdate() > 0) propuestasCBNuevas++;
            }
            return;
        }
        String dec = x.getOrDefault("dec", "");
        if (!dec.equals("A") && !dec.equals("R")) return;
        if (!rolTiene(rolDeOrdenador(conn, dev, f), "LISTACB")) return;   // solo vale lo que decide quien tiene el permiso
        // Se apunta la decisión (si no había propuesta, también: así no vuelve a salir)
        int n;
        try (PreparedStatement ps = conn.prepareStatement("UPDATE cb_propuestas SET estado = ?, decidi = 0 WHERE indicativo = ? AND estado = 'P'")) {
            ps.setString(1, dec); ps.setString(2, ind); n = ps.executeUpdate();
        }
        if (n == 0) {
            try (PreparedStatement ps = conn.prepareStatement("INSERT INTO cb_propuestas (indicativo, nombre, qth, quien, dev, f, estado, aqui, decidi) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, 0, 0) ON CONFLICT(indicativo) DO NOTHING")) {
                ps.setString(1, ind); ps.setString(2, nom); ps.setString(3, qth); ps.setString(4, op); ps.setString(5, dev); ps.setLong(6, f); ps.setString(7, dec);
                ps.executeUpdate();
            }
        }
        // Aceptado por un Admin: el PC Radioclub y los Super Admin lo meten en la lista y la mandan.
        // Solo si es más nuevo que la última lista entera recibida (si no, esa lista ya lo decidió).
        if (dec.equals("A") && !enLista && mandaEnLaListaCB()) {
            String[] vl = versionDe(conn, "LISTACB", "LISTACB");
            if (vl != null && Long.parseLong(vl[0]) >= f) return;
            meterEnListaCB(conn, ind, nom, qth);
            listaCBPorAceptar = true;
        }
    }

    private void meterEnListaCB(Connection conn, String ind, String nom, String qth) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM cb_directorio WHERE indicativo = ? AND nombre = ? AND qth = ? AND eliminado = 1")) {
            ps.setString(1, ind); ps.setString(2, nom); ps.setString(3, qth); ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement("INSERT INTO cb_directorio (indicativo, nombre, qth, eliminado, corte) VALUES (?, ?, ?, 0, 0) "
                + "ON CONFLICT(indicativo, nombre, qth) DO UPDATE SET eliminado = 0, corte = 0")) {
            ps.setString(1, ind); ps.setString(2, nom); ps.setString(3, qth); ps.executeUpdate();
        }
    }

    /** ¿Puede este ordenador aceptar o rechazar propuestas? (permiso LISTACB) */
    boolean puedeDecidirPropuestasCB() { return syncActivo() && tengoPermiso("LISTACB"); }

    /** Propuestas pendientes: {indicativo, nombre, qth, quién, fecha (ms)}. Las que ya están en la lista no salen. */
    java.util.List<String[]> propuestasCBPendientes() {
        java.util.List<String[]> l = new ArrayList<>();
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT p.indicativo, p.nombre, p.qth, p.quien, p.f FROM cb_propuestas p WHERE p.estado = 'P' "
                     + "AND NOT EXISTS (SELECT 1 FROM cb_directorio d WHERE d.indicativo = p.indicativo AND d.eliminado = 0) ORDER BY p.f")) {
            while (rs.next()) l.add(new String[]{rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), String.valueOf(rs.getLong(5))});
        } catch (Exception ignored) { }
        // 2.37 (Javier): también los indicativos de contactos de CB en actividades que no están en la lista
        // (los ya aceptados o rechazados no vuelven a salir)
        java.util.Set<String> ya = new java.util.HashSet<>();
        for (String[] x : l) ya.add(x[0]);
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT indicativo FROM cb_directorio WHERE eliminado = 0 UNION SELECT indicativo FROM cb_propuestas")) {
            while (rs.next()) ya.add(app.txtCB(rs.getString(1)));   // así también cuentan los escritos con acento
        } catch (Exception ignored) { }
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT UPPER(TRIM(q.indicativo)) AS ind, MAX(COALESCE(q.nombre,'')), MAX(COALESCE(q.qth,'')), MAX(COALESCE(q.actividad,'')) "
                     + "FROM qsos q WHERE UPPER(TRIM(COALESCE(q.banda,''))) = 'CB' AND q.actividad_numeral > 0 AND TRIM(COALESCE(q.indicativo,'')) <> '' "
                     + "AND NOT EXISTS (SELECT 1 FROM cb_directorio d WHERE d.indicativo = UPPER(TRIM(q.indicativo)) AND d.eliminado = 0) "
                     + "AND NOT EXISTS (SELECT 1 FROM cb_propuestas p WHERE p.indicativo = UPPER(TRIM(q.indicativo))) "
                     + "GROUP BY UPPER(TRIM(q.indicativo)) ORDER BY ind")) {
            while (rs.next()) {
                String ind = app.txtCB(rs.getString(1));
                if (ind.isEmpty() || !ya.add(ind)) continue;
                String act = app.nombreVisibleDeActividad(rs.getString(4));
                l.add(new String[]{ind, app.txtCB(rs.getString(2)), app.txtCB(rs.getString(3)), "ACTIVIDAD: " + act, "0"});
            }
        } catch (Exception ignored) { }
        return l;
    }

    /** Aceptar (true) o rechazar (false), con nombre y QTH quizá corregidos por el admin. */
    String decidirPropuestaCB(String ind, String nom, String qth, boolean aceptar) {
        if (!puedeDecidirPropuestasCB()) return "Tu papel en el radioclub no tiene el permiso para cambiar la lista BANDA CIUDADANA.";
        String i = app.txtCB(ind), n = app.txtCB(nom), q = app.txtCB(qth);
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
            int filas;
            try (PreparedStatement ps = conn.prepareStatement("UPDATE cb_propuestas SET estado = ?, decidi = 1, nombre = ?, qth = ?, f = ? WHERE indicativo = ?")) {
                ps.setString(1, aceptar ? "A" : "R"); ps.setString(2, n); ps.setString(3, q); ps.setLong(4, System.currentTimeMillis()); ps.setString(5, i);
                filas = ps.executeUpdate();
            }
            if (filas == 0) {   // 2.37: sugerencia sacada de un contacto de actividad (no había propuesta)
                try (PreparedStatement ps = conn.prepareStatement("INSERT INTO cb_propuestas (indicativo, nombre, qth, quien, dev, f, estado, aqui, decidi) "
                        + "VALUES (?, ?, ?, ?, '', ?, ?, 0, 1)")) {
                    ps.setString(1, i); ps.setString(2, n); ps.setString(3, q);
                    ps.setString(4, LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual.trim().toUpperCase());
                    ps.setLong(5, System.currentTimeMillis()); ps.setString(6, aceptar ? "A" : "R");
                    ps.executeUpdate();
                }
            }
            if (aceptar) {
                meterEnListaCB(conn, i, n, q);
                if (mandaEnLaListaCB()) listaCBPorAceptar = true;   // la lista sale sola en la próxima sincronización
            }
        } catch (Exception ex) {
            return "No se ha podido guardar: " + ex.getMessage();
        }
        sincronizarPronto();
        return null;
    }

    /**
     * ¿Puede este ordenador enviar la lista BANDA CIUDADANA entera? El PC Radioclub, o un Super Admin que ya ha recibido
     * alguna antes (así un ordenador nuevo, con la lista casi vacía, no borra la de todos: fallo del 5-dic-2026).
     */
    boolean puedeEnviarListaCB(Connection conn) {
        if (esOrdenadorRadioclub()) return true;
        if (!mandaEnLaListaCB()) return false;
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT 1 FROM sync_ver WHERE tipo = 'LISTACB' LIMIT 1")) {
            return rs.next();
        } catch (Exception e) {
            return false;
        }
    }

    /** {fichas, indicativos} de la última lista entera enviada desde este ordenador, o null si nunca se ha enviado. */
    int[] ultimaListaCBEnviada(Connection conn) {
        try (PreparedStatement ps = conn.prepareStatement("SELECT datos FROM sync_pub WHERE tipo = 'LISTACB' AND clave = 'LISTACB'");
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next() || rs.getString(1) == null) return null;
            java.util.SortedMap<String, String> m = decodificar(rs.getString(1));
            int fichas = 0;
            for (String l : m.getOrDefault("lista", "").split("\n")) if (!l.isBlank()) fichas++;
            int n = 0;
            try { n = Integer.parseInt(m.getOrDefault("n", "0")); } catch (NumberFormatException ignored) { }
            return new int[]{fichas, n};
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Botón «Actualizar base de datos»: si este ordenador manda en la lista, avisa de lo que se va a enviar al radioclub
     * (fichas de aquí y las de la última vez) y pregunta. Devuelve true solo si se dice que sí.
     */
    boolean preguntarEnviarListaCB() {
        int fichasAqui = 0, indicativosAqui = 0;
        int[] antes;
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
            if (!puedeEnviarListaCB(conn)) return false;
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery("SELECT COUNT(*), COUNT(DISTINCT indicativo) FROM cb_directorio WHERE eliminado = 0")) {
                if (rs.next()) { fichasAqui = rs.getInt(1); indicativosAqui = rs.getInt(2); }
            }
            antes = ultimaListaCBEnviada(conn);
        } catch (Exception e) {
            return false;
        }
        String texto = "Se va a enviar la lista BANDA CIUDADANA de este ordenador al radioclub.\n\n"
                + "Lista que se va a enviar: " + fichasAqui + " fichas (" + indicativosAqui + " indicativos).\n"
                + (antes == null ? "Es la primera vez que se envía desde este ordenador.\n"
                                 : "Lista que hay ahora en el radioclub: " + antes[0] + " fichas (" + antes[1] + " indicativos).\n")
                + "\nEn cuanto sincronicen, todos los socios tendrán esta lista.\n";
        boolean muchoMenos = antes != null && antes[0] >= 30 && fichasAqui < antes[0] / 2;
        if (fichasAqui == 0 || muchoMenos)
            texto += "\n¡OJO! La lista de este ordenador tiene muchas menos fichas que la del radioclub.\n"
                    + "Si no las has quitado tú a propósito, pulsa «No enviar».\n";
        texto += "\n¿Enviar la lista?";
        final String msg = texto;
        final boolean ojo = fichasAqui == 0 || muchoMenos;
        final boolean[] si = {false};
        Runnable r = () -> {
            Object[] op = {"No enviar", "Sí, enviarla"};
            int e = JOptionPane.showOptionDialog(app, msg, "Enviar la lista BANDA CIUDADANA al radioclub",
                    JOptionPane.DEFAULT_OPTION, ojo ? JOptionPane.WARNING_MESSAGE : JOptionPane.QUESTION_MESSAGE,
                    null, op, op[0]);
            si[0] = e == 1;
        };
        try {
            if (SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeAndWait(r);
        } catch (Exception ex) { return false; }
        return si[0];
    }

    boolean mandaEnLaListaCB() {
        return esOrdenadorRadioclub() || "SUPER".equals(miRol());
    }

    private boolean esOrdenadorRadioclub() {
        try {
            String admin = LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", "");
            return !admin.isEmpty() && admin.equals(java.util.Base64.getEncoder().encodeToString(llaveDispositivo().getPublic().getEncoded()));
        } catch (Exception e) {
            return false;
        }
    }

    /** Apunta un cambio del radioclub: quién, qué, cuándo, y lo necesario para deshacerlo. */
    private void registrarCambio(String accion, String tipo, String datos) {
        String quien = app.operadorActual == null ? "" : app.operadorActual;
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar();
             PreparedStatement ps = conn.prepareStatement("INSERT INTO rc_registro (fecha, quien, accion, tipo, datos) VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")) + " UTC");
            ps.setString(2, quien);
            ps.setString(3, accion);
            ps.setString(4, tipo);
            ps.setString(5, datos == null ? "" : datos);
            ps.executeUpdate();
        } catch (Exception ex) {
            System.err.println("No se pudo apuntar el cambio: " + ex.getMessage());
        }
    }

    /** Copia de un socio y sus cuotas (para deshacer): id, num, hf, cb, nombre, qth, "año:fecha;año:fecha" */
    private static String copiaSocio(Connection conn, int id) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (PreparedStatement ps = conn.prepareStatement("SELECT num, ind_hf, ind_cb, nombre, qth FROM socios WHERE id = ?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return "";
                sb.append(id).append(SEP_REG).append(rs.getInt(1));
                for (int i = 2; i <= 5; i++) sb.append(SEP_REG).append(rs.getString(i) == null ? "" : rs.getString(i));
            }
        }
        StringBuilder cuotas = new StringBuilder();
        try (PreparedStatement ps = conn.prepareStatement("SELECT anio, fecha_pago FROM socios_cuotas WHERE socio_id = ?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) cuotas.append(rs.getInt(1)).append(':').append(rs.getString(2)).append(';');
            }
        }
        return sb.append(SEP_REG).append(cuotas).toString();
    }

    private static String descripcionSocio(String copia) {
        if (copia == null || copia.isEmpty()) return "";
        String[] c = copia.split(SEP_REG, -1);
        String ind = !c[2].isEmpty() ? c[2] : c[3];
        return "nº " + c[1] + (ind.isEmpty() ? "" : " " + ind) + (c[4].isEmpty() ? "" : " (" + c[4] + ")");
    }

    private static String fechaCuota(Connection conn, int id, int anio) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement("SELECT fecha_pago FROM socios_cuotas WHERE socio_id = ? AND anio = ?")) {
            ps.setInt(1, id); ps.setInt(2, anio);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getString(1) : null; }
        }
    }

    /** Vuelve a dejar un socio como estaba en la copia (con sus cuotas). */
    private static void restaurarSocio(Connection conn, String copia) throws Exception {
        if (copia == null || copia.isEmpty()) return;
        String[] c = copia.split(SEP_REG, -1);
        int id = Integer.parseInt(c[0]);
        try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO socios (id, num, ind_hf, ind_cb, nombre, qth) VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setInt(1, id); ps.setInt(2, Integer.parseInt(c[1]));
            for (int i = 2; i <= 5; i++) ps.setString(i + 1, c[i]);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM socios_cuotas WHERE socio_id = ?")) { ps.setInt(1, id); ps.executeUpdate(); }
        if (c.length > 6 && !c[6].isEmpty()) {
            try (PreparedStatement ps = conn.prepareStatement("INSERT INTO socios_cuotas (socio_id, anio, fecha_pago) VALUES (?, ?, ?)")) {
                for (String q : c[6].split(";")) {
                    if (q.isEmpty()) continue;
                    int k = q.indexOf(':');
                    ps.setInt(1, id); ps.setInt(2, Integer.parseInt(q.substring(0, k))); ps.setString(3, q.substring(k + 1));
                    ps.executeUpdate();
                }
            }
        }
    }

    /** Ventana con el registro de cambios; un administrador puede deshacer el que elija. */
    private void abrirRegistroCambios(Component padre) {
        Window w = SwingUtilities.getWindowAncestor(padre instanceof Component ? padre : app);
        JDialog d = new JDialog(w, "Registro de cambios del radioclub", Dialog.ModalityType.APPLICATION_MODAL);
        DefaultTableModel m = new DefaultTableModel(new Object[]{"Fecha", "Quién", "Cambio", "id", "tipo", "datos", "deshecho"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        JTable t = new JTable(m);
        t.setRowHeight(22);
        for (int k = 0; k < 4; k++) t.removeColumn(t.getColumnModel().getColumn(3));
        t.getColumnModel().getColumn(0).setPreferredWidth(140);
        t.getColumnModel().getColumn(1).setPreferredWidth(90);
        t.getColumnModel().getColumn(2).setPreferredWidth(560);
        Runnable cargar = () -> {
            m.setRowCount(0);
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery("SELECT fecha, quien, accion, id, tipo, datos, deshecho FROM rc_registro ORDER BY id DESC")) {
                while (rs.next()) m.addRow(new Object[]{rs.getString(1), rs.getString(2),
                        (rs.getInt(7) == 1 ? "[DESHECHO] " : "") + rs.getString(3), rs.getInt(4), rs.getString(5), rs.getString(6), rs.getInt(7)});
            } catch (Exception ignored) { }
        };
        cargar.run();
        JButton bDeshacer = app.cat.botonCtrl("Deshacer el cambio elegido"), bCerrar = app.cat.botonCtrl("Cerrar");
        bDeshacer.setMargin(new Insets(5, 10, 5, 10));
        bCerrar.setMargin(new Insets(5, 10, 5, 10));
        bCerrar.addActionListener(e -> d.dispose());
        bDeshacer.addActionListener(e -> {
            int f = t.getSelectedRow();
            if (f < 0) { JOptionPane.showMessageDialog(d, "Elige en la lista el cambio que quieres deshacer.", "Deshacer", JOptionPane.INFORMATION_MESSAGE); return; }
            int fm = t.convertRowIndexToModel(f);
            if ((Integer) m.getValueAt(fm, 6) == 1) { JOptionPane.showMessageDialog(d, "Ese cambio ya está deshecho.", "Deshacer", JOptionPane.INFORMATION_MESSAGE); return; }
            String tipo = String.valueOf(m.getValueAt(fm, 4));
            if (tipo.isEmpty() || tipo.equals("null")) { JOptionPane.showMessageDialog(d, "Ese cambio no se puede deshacer.", "Deshacer", JOptionPane.INFORMATION_MESSAGE); return; }
            if (!pedirPermisoRC(d, "REGISTRO", "deshacer cambios")) return;
            String accion = String.valueOf(m.getValueAt(fm, 2));
            if (JOptionPane.showConfirmDialog(d, "¿Deshacer este cambio?\n\n" + accion, "Deshacer", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            String datos = String.valueOf(m.getValueAt(fm, 5));
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
                switch (tipo) {
                    case "SOCIO_ALTA" -> {
                        int id = Integer.parseInt(datos);
                        try (PreparedStatement p1 = conn.prepareStatement("DELETE FROM socios WHERE id = ?");
                             PreparedStatement p2 = conn.prepareStatement("DELETE FROM socios_cuotas WHERE socio_id = ?")) {
                            p1.setInt(1, id); p1.executeUpdate(); p2.setInt(1, id); p2.executeUpdate();
                        }
                    }
                    case "SOCIO_EDIT", "SOCIO_BAJA" -> restaurarSocio(conn, datos);
                    case "CUOTA_PAGO" -> {
                        String[] c = datos.split(SEP_REG, -1);
                        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM socios_cuotas WHERE socio_id = ? AND anio = ?")) {
                            ps.setInt(1, Integer.parseInt(c[0])); ps.setInt(2, Integer.parseInt(c[1])); ps.executeUpdate();
                        }
                    }
                    case "CUOTA_QUITA" -> {
                        String[] c = datos.split(SEP_REG, -1);
                        try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO socios_cuotas (socio_id, anio, fecha_pago) VALUES (?, ?, ?)")) {
                            ps.setInt(1, Integer.parseInt(c[0])); ps.setInt(2, Integer.parseInt(c[1])); ps.setString(3, c.length > 2 ? c[2] : "");
                            ps.executeUpdate();
                        }
                    }
                    case "RC_DATOS" -> {
                        for (String kv : datos.split(SEP_REG)) {
                            int k = kv.indexOf('=');
                            if (k > 0) LibroGuardiaUI.ConfigApp.put(kv.substring(0, k), kv.substring(k + 1));
                        }
                        SwingUtilities.invokeLater(() -> {
                            cargarLogoRadioclub();
                            if (app.cbSelectorActividad != null) { recargarDesplegableIndicativoRC(); actualizarControlesRadioclub(); }
                        });
                    }
                    default -> { }
                }
                try (PreparedStatement ps = conn.prepareStatement("UPDATE rc_registro SET deshecho = 1 WHERE id = ?")) {
                    ps.setInt(1, (Integer) m.getValueAt(fm, 3)); ps.executeUpdate();
                }
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(d, "No se pudo deshacer: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                return;
            }
            registrarCambio("Deshizo: " + accion, "", "");
            cargar.run();
        });
        JPanel abajo = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        abajo.add(bDeshacer);
        abajo.add(bCerrar);
        d.setLayout(new BorderLayout());
        JScrollPane sp = new JScrollPane(t);
        sp.setBorder(BorderFactory.createEmptyBorder(10, 10, 0, 10));
        d.add(sp, BorderLayout.CENTER);
        d.add(abajo, BorderLayout.SOUTH);
        d.setSize(900, 480);
        d.setLocationRelativeTo(w);
        d.setVisible(true);
    }

    // ===================== GESTIÓN DE SOCIOS DEL RADIOCLUB =====================

    /** Solo cifras (para el Nº de socio). */
    private static void soloCifras(JTextField campo) {
        ((AbstractDocument) campo.getDocument()).setDocumentFilter(new DocumentFilter() {
            @Override public void insertString(FilterBypass fb, int o, String t, AttributeSet a) throws BadLocationException {
                if (t != null) super.insertString(fb, o, t.replaceAll("[^0-9]", ""), a);
            }
            @Override public void replace(FilterBypass fb, int o, int l, String t, AttributeSet a) throws BadLocationException {
                super.replace(fb, o, l, t == null ? "" : t.replaceAll("[^0-9]", ""), a);
            }
        });
    }

    private void abrirGestionSocios() {
        String nombreRC = nombreRadioclub();
        boolean privado = !(syncActivo() && (tengoPermiso("SOCIOS") || tengoPermiso("CUOTAS")));   // socio: ve a todos los socios, pero solo su propia cuota
        java.util.Set<String> misIndicativos = new java.util.HashSet<>();
        for (String op : app.obtenerListaOperadores()) {
            String[] f = app.leerDatosOperador(op);
            if (!f[0].isBlank()) misIndicativos.add(f[0].trim().toUpperCase());
            if (!f[1].isBlank()) misIndicativos.add(f[1].trim().toUpperCase());
        }
        JDialog d = new JDialog(app, (privado ? "Socios de " : "Gestión de ") + nombreRC, true);
        d.setLayout(new BorderLayout(0, 6));
        int anioActual = java.time.LocalDate.now().getYear();

        // Cabecera: logo, nombre e indicativos del radioclub
        JPanel cab = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 8));
        cab.setBackground(app.TEMA_FONDO);
        JLabel logo = new JLabel();
        File fLogo = ficheroLogoRadioclub();
        if (fLogo.isFile()) {
            try {
                BufferedImage img = ImageIO.read(fLogo);
                if (img != null) {
                    double e = Math.min(56.0 / img.getWidth(), 56.0 / img.getHeight());
                    logo.setIcon(new ImageIcon(img.getScaledInstance(Math.max(1, (int) (img.getWidth() * e)),
                            Math.max(1, (int) (img.getHeight() * e)), Image.SCALE_SMOOTH)));
                }
            } catch (Exception ignored) { }
        }
        cab.add(logo);
        JPanel textos = new JPanel(new GridLayout(2, 1));
        textos.setOpaque(false);
        JLabel lblNom = new JLabel(nombreRC);
        lblNom.setFont(new Font("Arial", Font.BOLD, 20));
        lblNom.setForeground(Color.WHITE);
        List<String> partes = new ArrayList<>();
        String hfRC = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_HF", "").trim(), cbRC = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_CB", "").trim();
        String qthRC = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_QTH", "").trim(), gridRC = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_GRID", "").trim();
        if (!hfRC.isEmpty()) partes.add("Amateur: " + hfRC);
        if (!cbRC.isEmpty()) partes.add("CB: " + cbRC);
        if (!qthRC.isEmpty()) partes.add("QTH: " + qthRC + (gridRC.isEmpty() ? "" : " (" + gridRC + ")"));
        JLabel lblSub = new JLabel(String.join("  ·  ", partes));
        lblSub.setFont(new Font("Arial", Font.BOLD, 12));
        lblSub.setForeground(app.TEMA_AMBAR);
        textos.add(lblNom);
        textos.add(lblSub);
        cab.add(textos);

        // Barra: buscador, año de la cuota, filtro y botones
        JTextField txtBuscar = new JTextField(16);
        app.aplicarFiltroMayusculas(txtBuscar);
        java.util.TreeSet<Integer> anios = new java.util.TreeSet<>();
        for (int a = anioActual - 2; a <= anioActual + 1; a++) anios.add(a);
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT DISTINCT anio FROM socios_cuotas")) {
            while (rs.next()) anios.add(rs.getInt(1));
        } catch (Exception ignored) { }
        JComboBox<Integer> cbAnio = new JComboBox<>(anios.descendingSet().toArray(new Integer[0]));
        cbAnio.setSelectedItem(anioActual);
        JComboBox<String> cbVer = new JComboBox<>(new String[]{"Todos los socios", "Cuota pagada", "Cuota pendiente"});
        JButton bAnadir = app.cat.botonCtrl("Añadir socio"), bEditar = app.cat.botonCtrl("Editar"), bQuitar = app.cat.botonCtrl("Quitar");
        JButton bPagar = app.cat.botonCtrl("Marcar cuota pagada"), bExportar = app.cat.botonCtrl("Exportar lista");
        bPagar.setForeground(app.cat.VERDE_ENCENDIDO);
        for (JButton b : new JButton[]{bAnadir, bEditar, bQuitar, bPagar, bExportar}) b.setMargin(new Insets(5, 10, 5, 10));
        JPanel barra = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        barra.setOpaque(false);
        barra.add(new JLabel("Buscar:"));
        barra.add(txtBuscar);
        barra.add(new JLabel("  Cuota del año:"));
        barra.add(cbAnio);
        barra.add(new JLabel("  Ver:"));
        barra.add(cbVer);
        barra.add(Box.createHorizontalStrut(16));
        barra.add(bAnadir);
        barra.add(bEditar);
        barra.add(bQuitar);
        barra.add(bPagar);
        barra.add(bExportar);
        if (privado) {
            for (JButton b : new JButton[]{bAnadir, bEditar, bQuitar, bPagar, bExportar}) b.setVisible(false);
            cbVer.setVisible(false);
            JLabel soloVer = new JLabel("Solo lectura. Solo ves tu cuota; los socios y las cuotas se cambian en el ordenador del radioclub");
            soloVer.setForeground(app.TEMA_AMBAR);
            barra.add(soloVer);
        }
        JButton bRegistro = app.cat.botonCtrl("Registro de cambios");
        bRegistro.setMargin(new Insets(5, 10, 5, 10));
        if (!privado) barra.add(bRegistro);
        // Registro del radioclub: todo lo hecho por todos (quién, qué y cuándo), con las firmas comprobadas
        JButton bRegistroRC = app.cat.botonCtrl("Registro");
        bRegistroRC.setMargin(new Insets(5, 10, 5, 10));
        bRegistroRC.addActionListener(e -> abrirRegistroRadioclub(d));
        JPanel arriba = new JPanel(new BorderLayout());
        arriba.setBackground(app.TEMA_FONDO);
        arriba.add(cab, BorderLayout.NORTH);
        arriba.add(barra, BorderLayout.CENTER);

        // Tabla (columna 7 oculta: id del socio)
        DefaultTableModel modelo = new DefaultTableModel(new Object[]{"Nº socio", "Indicativo Amateur", "Indicativo CB",
                "Nombre y apellidos", "QTH", "Cuota " + anioActual, "Fecha de pago", "id"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
            @Override public Class<?> getColumnClass(int c) { return c == 0 || c == 7 ? Integer.class : String.class; }
        };
        JTable tabla = new JTable(modelo);
        tabla.setRowHeight(24);
        tabla.setAutoCreateRowSorter(true);
        tabla.removeColumn(tabla.getColumnModel().getColumn(7));
        javax.swing.table.DefaultTableCellRenderer centro = new javax.swing.table.DefaultTableCellRenderer();
        centro.setHorizontalAlignment(SwingConstants.CENTER);
        tabla.getColumnModel().getColumn(0).setCellRenderer(centro);
        tabla.getColumnModel().getColumn(6).setCellRenderer(centro);
        tabla.getColumnModel().getColumn(5).setCellRenderer(new javax.swing.table.DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foc, int r, int c) {
                super.getTableCellRendererComponent(t, v, sel, foc, r, c);
                setHorizontalAlignment(SwingConstants.CENTER);
                setFont(getFont().deriveFont(Font.BOLD));
                if (!sel) setForeground(String.valueOf(v).startsWith("✓") ? app.cat.VERDE_ENCENDIDO : new Color(255, 107, 90));
                return this;
            }
        });
        int[] anchos = {70, 140, 120, 280, 160, 110, 110};
        for (int i = 0; i < anchos.length; i++) tabla.getColumnModel().getColumn(i).setPreferredWidth(anchos[i]);
        JLabel pie = new JLabel(" ");
        pie.setFont(new Font("Arial", Font.BOLD, 13));
        pie.setBorder(BorderFactory.createEmptyBorder(4, 12, 8, 12));

        Runnable cargar = () -> {
            int anio = (Integer) cbAnio.getSelectedItem();
            tabla.getColumnModel().getColumn(5).setHeaderValue("Cuota " + anio);
            tabla.getTableHeader().repaint();
            String buscado = app.sinTildes(txtBuscar.getText().trim());
            int ver = cbVer.getSelectedIndex();
            modelo.setRowCount(0);
            int total = 0, pagados = 0;
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar();
                 PreparedStatement ps = conn.prepareStatement("SELECT s.id, s.num, s.ind_hf, s.ind_cb, s.nombre, s.qth, c.fecha_pago "
                         + "FROM socios s LEFT JOIN socios_cuotas c ON c.socio_id = s.id AND c.anio = ? ORDER BY s.num, s.nombre")) {
                ps.setInt(1, anio);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String fecha = rs.getString(7);
                        boolean pagado = fecha != null;
                        String[] t = {rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6)};
                        for (int i = 0; i < t.length; i++) if (t[i] == null) t[i] = "";
                        if (esIndicativoDelRadioclub(t[0]) || esIndicativoDelRadioclub(t[1])) continue;   // el radioclub va arriba, aparte (no es un socio)
                        total++;
                        if (pagado) pagados++;
                        if (ver == 1 && !pagado || ver == 2 && pagado) continue;
                        if (!buscado.isEmpty() && !app.sinTildes(String.join(" ", t) + " " + rs.getInt(2)).contains(buscado)) continue;
                        boolean mia = misIndicativos.contains(t[0].trim().toUpperCase()) || misIndicativos.contains(t[1].trim().toUpperCase());
                        if (privado && !mia) {   // la cuota de los demás no se enseña
                            modelo.addRow(new Object[]{rs.getInt(2), t[0], t[1], t[2], t[3], "", "", rs.getInt(1)});
                            continue;
                        }
                        modelo.addRow(new Object[]{rs.getInt(2), t[0], t[1], t[2], t[3],
                                pagado ? "✓ PAGADA" : "✗ PENDIENTE", pagado ? fecha : "", rs.getInt(1)});
                    }
                }
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(d, "Error al leer los socios: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
            }
            if (privado) pie.setText("<html>Socios: <font color='#ffbe3c'>" + total + "</font></html>");
            else pie.setText("<html>Socios: <font color='#ffbe3c'>" + total + "</font>  ·  Cuota " + anio + " pagada: <font color='#3ddc5a'>"
                    + pagados + "</font>  ·  Pendiente: <font color='#ff6b5a'>" + (total - pagados) + "</font></html>");
        };

        java.util.function.Supplier<List<Integer>> elegidos = () -> {
            List<Integer> ids = new ArrayList<>();
            for (int f : tabla.getSelectedRows()) ids.add((Integer) modelo.getValueAt(tabla.convertRowIndexToModel(f), 7));
            return ids;
        };

        bAnadir.addActionListener(e -> {
            if (!pedirPermisoRC(d, "SOCIOS", "añadir socios")) return;
            if (editarSocio(d, -1, (Integer) cbAnio.getSelectedItem())) cargar.run();
        });
        Runnable editar = () -> {
            List<Integer> ids = elegidos.get();
            if (ids.size() != 1) {
                JOptionPane.showMessageDialog(d, "Elige un socio de la tabla.", "Editar socio", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            if (!pedirPermisoRC(d, "SOCIOS", "editar socios")) return;
            if (editarSocio(d, ids.get(0), (Integer) cbAnio.getSelectedItem())) cargar.run();
        };
        bEditar.addActionListener(e -> editar.run());
        tabla.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2 && tabla.getSelectedRow() >= 0) editar.run(); }
        });
        bQuitar.addActionListener(e -> {
            List<Integer> ids = elegidos.get();
            if (ids.isEmpty()) return;
            if (!pedirPermisoRC(d, "SOCIOS", "quitar socios")) return;
            if (JOptionPane.showConfirmDialog(d, "¿Quitar " + (ids.size() == 1 ? "este socio" : ids.size() + " socios")
                            + " de la lista?\n(Sus cuotas también se borran. Los contactos del log no se tocan.)",
                    "Quitar socio", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar();
                 PreparedStatement p1 = conn.prepareStatement("DELETE FROM socios WHERE id = ?");
                 PreparedStatement p2 = conn.prepareStatement("DELETE FROM socios_cuotas WHERE socio_id = ?")) {
                for (int id : ids) {
                    String copia = copiaSocio(conn, id);   // para poder deshacerlo
                    p1.setInt(1, id); p1.executeUpdate(); p2.setInt(1, id); p2.executeUpdate();
                    registrarCambio("Quitó al socio " + descripcionSocio(copia), "SOCIO_BAJA", copia);
                }
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(d, "Error al quitar: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
            }
            cargar.run();
        });
        bPagar.addActionListener(e -> {
            List<Integer> ids = elegidos.get();
            if (ids.isEmpty()) {
                JOptionPane.showMessageDialog(d, "Elige en la tabla el socio o los socios que han pagado.", "Cuota", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            if (!pedirPermisoRC(d, "CUOTAS", "cambiar las cuotas")) return;
            int anio = (Integer) cbAnio.getSelectedItem();
            // Si todos los elegidos ya habían pagado, se pregunta si se quita el pago (por si fue un error)
            boolean todosPagados = true;
            for (int f : tabla.getSelectedRows()) if (!String.valueOf(modelo.getValueAt(tabla.convertRowIndexToModel(f), 5)).startsWith("✓")) todosPagados = false;
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
                if (todosPagados) {
                    if (JOptionPane.showConfirmDialog(d, "La cuota " + anio + " ya está pagada.\n¿Quieres marcarla como PENDIENTE?",
                            "Cuota", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
                    try (PreparedStatement ps = conn.prepareStatement("DELETE FROM socios_cuotas WHERE socio_id = ? AND anio = ?")) {
                        for (int id : ids) {
                            String fechaAnt = fechaCuota(conn, id, anio);
                            ps.setInt(1, id); ps.setInt(2, anio); ps.executeUpdate();
                            registrarCambio("Puso PENDIENTE la cuota " + anio + " del socio " + descripcionSocio(copiaSocio(conn, id)),
                                    "CUOTA_QUITA", id + SEP_REG + anio + SEP_REG + (fechaAnt == null ? "" : fechaAnt));
                        }
                    }
                } else {
                    String hoy = new java.text.SimpleDateFormat("dd/MM/yyyy").format(new java.util.Date());
                    try (PreparedStatement ps = conn.prepareStatement("INSERT OR IGNORE INTO socios_cuotas (socio_id, anio, fecha_pago) VALUES (?, ?, ?)")) {
                        for (int id : ids) {
                            ps.setInt(1, id); ps.setInt(2, anio); ps.setString(3, hoy);
                            if (ps.executeUpdate() > 0)
                                registrarCambio("Marcó PAGADA la cuota " + anio + " del socio " + descripcionSocio(copiaSocio(conn, id)),
                                        "CUOTA_PAGO", id + SEP_REG + anio);
                        }
                    }
                }
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(d, "Error al guardar la cuota: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
            }
            cargar.run();
        });
        bExportar.addActionListener(e -> exportarSocios(d, modelo, (Integer) cbAnio.getSelectedItem()));
        bRegistro.addActionListener(e -> { abrirRegistroCambios(d); cargar.run(); });
        // Cuando se cierra la ventana de socios, lo cambiado se comparte con el radioclub
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) { sincronizarPronto(); }
        });
        cbAnio.addActionListener(e -> cargar.run());
        cbVer.addActionListener(e -> cargar.run());
        txtBuscar.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { cargar.run(); }
            @Override public void removeUpdate(DocumentEvent e) { cargar.run(); }
            @Override public void changedUpdate(DocumentEvent e) { }
        });

        JPanel abajo = new JPanel(new BorderLayout());
        abajo.add(pie, BorderLayout.WEST);
        JLabel ayuda = new JLabel("Doble clic en un socio para editarlo");
        ayuda.setBorder(BorderFactory.createEmptyBorder(4, 12, 8, 12));
        abajo.add(ayuda, BorderLayout.EAST);
        if (!privado && syncActivo()) {   // abajo, para que se vea también en pantallas pequeñas
            JPanel centroAbajo = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 2));
            centroAbajo.setOpaque(false);
            centroAbajo.add(bRegistroRC);
            abajo.add(centroAbajo, BorderLayout.CENTER);
        }
        d.add(arriba, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(tabla);
        sp.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 12));
        d.add(sp, BorderLayout.CENTER);
        d.add(abajo, BorderLayout.SOUTH);
        cargar.run();
        d.setSize(1200, 620);
        d.setLocationRelativeTo(app);
        d.setVisible(true);
    }

    /** Ventana para añadir (id = -1) o editar un socio. Devuelve true si se ha guardado. */
    private boolean editarSocio(Component padre, int id, int anio) {
        JTextField tNum = new JTextField(6), tHf = new JTextField(14), tCb = new JTextField(14), tNom = new JTextField(26), tQth = new JTextField(20);
        soloCifras(tNum);
        // Cuenta de Bitácora 26 del socio: con su indicativo y su número de usuario, el socio entra solo en el radioclub
        JTextField tUsuarioB26 = new JTextField(7);
        soloCifras(tUsuarioB26);
        JLabel lblCuentaB26 = new JLabel(" ");
        String[] cuentaSocio = {""};
        for (JTextField t : new JTextField[]{tHf, tCb, tNom, tQth}) app.aplicarFiltroMayusculas(t);
        JCheckBox chkPagada = new JCheckBox("Cuota " + anio + " pagada");
        JTextField tFecha = new JTextField(10);
        String fechaAntes = null;
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
            if (id < 0) {
                try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT COALESCE(MAX(num), 0) + 1 FROM socios")) {
                    tNum.setText(rs.next() ? String.valueOf(rs.getInt(1)) : "1");
                }
            } else {
                try (PreparedStatement ps = conn.prepareStatement("SELECT num, ind_hf, ind_cb, nombre, qth, COALESCE(cuenta,'') FROM socios WHERE id = ?")) {
                    ps.setInt(1, id);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            tNum.setText(String.valueOf(rs.getInt(1)));
                            tHf.setText(rs.getString(2)); tCb.setText(rs.getString(3));
                            tNom.setText(rs.getString(4)); tQth.setText(rs.getString(5));
                            cuentaSocio[0] = cuentaValida(rs.getString(6));
                        }
                    }
                }
                try (PreparedStatement ps = conn.prepareStatement("SELECT fecha_pago FROM socios_cuotas WHERE socio_id = ? AND anio = ?")) {
                    ps.setInt(1, id); ps.setInt(2, anio);
                    try (ResultSet rs = ps.executeQuery()) { if (rs.next()) fechaAntes = rs.getString(1); }
                }
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(padre, "Error: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
            return false;
        }
        String hoy = new java.text.SimpleDateFormat("dd/MM/yyyy").format(new java.util.Date());
        chkPagada.setSelected(fechaAntes != null);
        tFecha.setText(fechaAntes != null ? fechaAntes : hoy);
        tFecha.setEnabled(chkPagada.isSelected());
        chkPagada.addActionListener(e -> tFecha.setEnabled(chkPagada.isSelected()));
        JPanel filaCuota = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filaCuota.add(chkPagada);
        filaCuota.add(new JLabel("  Fecha de pago:"));
        filaCuota.add(tFecha);

        JPanel panel = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        if (!cuentaSocio[0].isEmpty()) {
            String n = cuentaSocio[0].replaceFirst("^.*-(\\d+)$", "$1");
            if (!n.equals(cuentaSocio[0])) tUsuarioB26.setText(n);
        }
        lblCuentaB26.setText(cuentaSocio[0].isEmpty() ? "<html><font color='#9aa5b5'>sin cuenta enlazada</font></html>"
                : "<html><font color='#7CFC9A'>✓ cuenta " + cuentaSocio[0] + "</font></html>");
        JButton bComprobar = new JButton("Comprobar");
        bComprobar.addActionListener(ev -> {
            String[] r = buscarCuentaSocio(tHf.getText(), tCb.getText(), tUsuarioB26.getText());
            if (r[0] != null) {
                cuentaSocio[0] = r[0];
                lblCuentaB26.setText("<html><font color='#7CFC9A'>✓ " + r[0] + " · " + r[1] + "</font></html>");
            } else {
                lblCuentaB26.setText("<html><font color='#ff7a6b'>" + r[1] + "</font></html>");
            }
            // La ventana se ajusta al texto nuevo (antes la respuesta quedaba escondida: 8-dic-2026)
            Window w = SwingUtilities.getWindowAncestor(lblCuentaB26);
            if (w != null) w.pack();
        });
        JPanel filaB26 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filaB26.add(tUsuarioB26);
        filaB26.add(bComprobar);
        // La respuesta va en su propia línea, debajo: así se ve siempre
        String[] et = {"Nº socio:", "Indicativo Amateur:", "Indicativo CB:", "Nombre y apellidos:", "QTH:", "Nº usuario Bitácora 26:", "Cuenta Bitácora 26:", "Cuota:"};
        JComponent[] cs = {tNum, tHf, tCb, tNom, tQth, filaB26, lblCuentaB26, filaCuota};
        for (int i = 0; i < et.length; i++) {
            g.gridy = i; g.gridx = 0; panel.add(new JLabel(et[i]), g);
            g.gridx = 1; panel.add(cs[i], g);
        }
        while (true) {
            int r = JOptionPane.showConfirmDialog(padre, panel, id < 0 ? "Añadir socio" : "Editar socio",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (r != JOptionPane.OK_OPTION) return false;
            String hf = tHf.getText().trim().toUpperCase(), cb = tCb.getText().trim().toUpperCase();
            String nom = tNom.getText().trim().toUpperCase(), qth = tQth.getText().trim().toUpperCase();
            if (hf.isEmpty() && cb.isEmpty() && nom.isEmpty()) {
                JOptionPane.showMessageDialog(padre, "Escribe como mínimo un indicativo o el nombre.", "Falta información", JOptionPane.WARNING_MESSAGE);
                continue;
            }
            String fecha = tFecha.getText().trim();
            if (chkPagada.isSelected() && !fecha.matches("\\d{2}/\\d{2}/\\d{4}")) {
                JOptionPane.showMessageDialog(padre, "La fecha de pago tiene que ser así: 15/01/" + anio, "Fecha", JOptionPane.WARNING_MESSAGE);
                continue;
            }
            int num = tNum.getText().trim().isEmpty() ? 0 : Integer.parseInt(tNum.getText().trim());
            // Un solo socio por indicativo (y por número de socio)
            String repetido = socioQueYaTiene(id, hf, cb, num);
            if (repetido != null) {
                JOptionPane.showMessageDialog(padre, repetido + "\n\nSolo puede haber un socio por indicativo. Si es el mismo, edita su ficha en vez de añadir otra.",
                        id < 0 ? "Añadir socio" : "Editar socio", JOptionPane.WARNING_MESSAGE);
                continue;
            }
            // La cuenta de Bitácora 26: se busca con su indicativo y su número de usuario (en CB el número es imprescindible,
            // porque varias personas pueden tener el mismo indicativo). Sin internet se deja la que tenía.
            String cuentaAntes = cuentaSocio[0];
            String[] rc = buscarCuentaSocio(hf, cb, tUsuarioB26.getText());
            String cuentaNueva = rc[0] != null ? rc[0] : (rc[2] != null ? cuentaAntes : "");
            if (rc[0] == null && rc[2] == null && !tUsuarioB26.getText().isBlank()) {
                Object[] op = {"Corregir", "Guardar sin cuenta"};
                int q = JOptionPane.showOptionDialog(padre, rc[1] + "\n\nSin cuenta enlazada, el socio no entra solo en el radioclub.",
                        "Cuenta de Bitácora 26", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, op, op[0]);
                if (q != 1) continue;
            }
            String cuentaGuardar = cuentaNueva.isEmpty() ? (cuentaAntes.isEmpty() ? "" : "-") : cuentaNueva;   // «-» = se le ha quitado
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
                int idSocio = id;
                String copiaAntes = id < 0 ? null : copiaSocio(conn, id);   // para poder deshacerlo
                if (id < 0) {
                    try (PreparedStatement ps = conn.prepareStatement(
                            "INSERT INTO socios (num, ind_hf, ind_cb, nombre, qth) VALUES (?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS)) {
                        ps.setInt(1, num); ps.setString(2, hf); ps.setString(3, cb); ps.setString(4, nom); ps.setString(5, qth);
                        ps.executeUpdate();
                        try (ResultSet k = ps.getGeneratedKeys()) { if (k.next()) idSocio = k.getInt(1); }
                    }
                } else {
                    try (PreparedStatement ps = conn.prepareStatement(
                            "UPDATE socios SET num = ?, ind_hf = ?, ind_cb = ?, nombre = ?, qth = ? WHERE id = ?")) {
                        ps.setInt(1, num); ps.setString(2, hf); ps.setString(3, cb); ps.setString(4, nom); ps.setString(5, qth); ps.setInt(6, id);
                        ps.executeUpdate();
                    }
                }
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM socios_cuotas WHERE socio_id = ? AND anio = ?")) {
                    ps.setInt(1, idSocio); ps.setInt(2, anio); ps.executeUpdate();
                }
                if (chkPagada.isSelected()) {
                    try (PreparedStatement ps = conn.prepareStatement("INSERT INTO socios_cuotas (socio_id, anio, fecha_pago) VALUES (?, ?, ?)")) {
                        ps.setInt(1, idSocio); ps.setInt(2, anio); ps.setString(3, fecha); ps.executeUpdate();
                    }
                }
                if (!cuentaGuardar.equals(cuentaAntes)) {
                    try (PreparedStatement ps = conn.prepareStatement("UPDATE socios SET cuenta = ? WHERE id = ?")) {
                        ps.setString(1, cuentaGuardar); ps.setInt(2, idSocio); ps.executeUpdate();
                    }
                }
                if (id < 0) registrarCambio("Añadió al socio " + descripcionSocio(copiaSocio(conn, idSocio)), "SOCIO_ALTA", String.valueOf(idSocio));
                else registrarCambio("Editó al socio " + descripcionSocio(copiaAntes), "SOCIO_EDIT", copiaAntes);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(padre, "Error al guardar el socio: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                return false;
            }
            // El indicativo CB del socio también va a la lista BANDA CIUDADANA
            if (!cb.isEmpty()) app.anadirOperadorCBAlDirectorio(new String[]{hf, cb, nom, qth});
            return true;
        }
    }

    /** Si otro socio ya tiene ese indicativo (HF o CB) o ese número de socio, el aviso; si no, null. */
    private String socioQueYaTiene(int idEditando, String hf, String cb, int num) {
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar();
             PreparedStatement ps = conn.prepareStatement("SELECT num, COALESCE(ind_hf,''), COALESCE(ind_cb,''), COALESCE(nombre,'') FROM socios WHERE id <> ? AND ("
                     + "(? <> '' AND UPPER(TRIM(ind_hf)) = ?) OR (? <> '' AND UPPER(TRIM(ind_cb)) = ?) OR (? > 0 AND num = ?)) LIMIT 1")) {
            ps.setInt(1, idEditando);
            ps.setString(2, hf); ps.setString(3, hf); ps.setString(4, cb); ps.setString(5, cb); ps.setInt(6, num); ps.setInt(7, num);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                String quien = "nº " + rs.getInt(1) + " · " + (rs.getString(2).isEmpty() ? rs.getString(3) : rs.getString(2)) + " · " + rs.getString(4);
                if (!hf.isEmpty() && hf.equalsIgnoreCase(rs.getString(2).trim())) return "El indicativo " + hf + " ya es de otro socio (" + quien + ").";
                if (!cb.isEmpty() && cb.equalsIgnoreCase(rs.getString(3).trim())) return "El indicativo CB " + cb + " ya es de otro socio (" + quien + ").";
                return "El número de socio " + num + " ya lo tiene otro socio (" + quien + ").";
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** El socio repetido «uuid» se fusionó con «queda» (o null si no). */
    private static String socioFusionadoEn(Connection conn, String uuid) throws java.sql.SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT queda FROM socios_fusionados WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getString(1) : null; }
        }
    }

    private static void apuntarSocioFusionado(Connection conn, String uuid, String queda) throws java.sql.SQLException {
        try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO socios_fusionados (uuid, queda) VALUES (?, ?)")) {
            ps.setString(1, uuid); ps.setString(2, queda); ps.executeUpdate();
        }
        // Lo que ya estuviera apuntado como fusionado con el que se va, pasa al que queda
        try (PreparedStatement ps = conn.prepareStatement("UPDATE socios_fusionados SET queda = ? WHERE queda = ?")) {
            ps.setString(1, queda); ps.setString(2, uuid); ps.executeUpdate();
        }
    }

    /** El socio «sale» (repetido) se quita; el que llega («queda», con los datos x) ocupa su sitio con sus cuotas y su cuenta. */
    private void fusionarSocioEn(Connection conn, String sale, String queda, java.util.Map<String, String> x) throws java.sql.SQLException {
        int idViejo = -1;
        String cuentaVieja = "";
        try (PreparedStatement ps = conn.prepareStatement("SELECT id, COALESCE(cuenta,'') FROM socios WHERE uuid = ?")) {
            ps.setString(1, sale);
            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) { idViejo = rs.getInt(1); cuentaVieja = rs.getString(2); } }
        }
        if (idViejo < 0) return;
        // La misma fila pasa a ser la del socio que se queda (así sus cuotas siguen con él)
        try (PreparedStatement ps = conn.prepareStatement("UPDATE socios SET uuid = ?, num = ?, ind_hf = ?, ind_cb = ?, nombre = ?, qth = ? WHERE id = ?")) {
            ps.setString(1, queda); ps.setInt(2, Integer.parseInt(x.getOrDefault("num", "0")));
            ps.setString(3, x.getOrDefault("hf", "")); ps.setString(4, x.getOrDefault("cb", ""));
            ps.setString(5, x.getOrDefault("nom", "")); ps.setString(6, x.getOrDefault("qth", "")); ps.setInt(7, idViejo);
            ps.executeUpdate();
        }
        String cta = x.containsKey("cta") ? x.get("cta").trim().toUpperCase() : cuentaVieja;
        try (PreparedStatement ps = conn.prepareStatement("UPDATE socios SET cuenta = ? WHERE id = ?")) {
            ps.setString(1, cta); ps.setInt(2, idViejo); ps.executeUpdate();
        }
        apuntarSocioFusionado(conn, sale, queda);
    }

    /** Cuenta de Bitácora 26 guardada de un socio («-» o nada = ninguna). */
    static String cuentaValida(String c) {
        String t = c == null ? "" : c.trim().toUpperCase();
        return t.equals("-") ? "" : t;
    }

    /**
     * Busca en el servidor la cuenta de Bitácora 26 de un socio por su indicativo (HF o CB) y su número de usuario.
     * Devuelve {cuenta, texto} si la encuentra, {null, motivo, null} si no existe y {null, motivo, "sin conexión"} si no se puede saber.
     * Sin número: solo vale el indicativo amateur (es único); en CB hace falta el número.
     */
    String[] buscarCuentaSocio(String hf, String cb, String numero) {
        String h = hf == null ? "" : hf.trim().toUpperCase(), c = cb == null ? "" : cb.trim().toUpperCase();
        String n = numero == null ? "" : numero.trim();
        if (h.isEmpty() && (c.isEmpty() || n.isEmpty())) {
            return new String[]{null, c.isEmpty() ? "Sin indicativo amateur no se puede buscar la cuenta." : "En CB hace falta su número de usuario de Bitácora 26.", null};
        }
        String yo = cuentaParaRC();
        if (yo.isEmpty() || !app.cuentaB26.hayCuenta()) return new String[]{null, "Este ordenador no tiene cuenta de Bitácora 26 conectada.", "sin conexión"};
        for (String ind : h.isEmpty() ? new String[]{c} : n.isEmpty() ? new String[]{h} : new String[]{h, c}) {
            if (ind.isEmpty()) continue;
            String[] r = app.cuentaB26.firmadoB26(yo, "rc_buscar_cuenta", "{\"ind\":\"" + app.jsonTexto(ind) + "\",\"num\":\"" + app.jsonTexto(n) + "\"}");
            if ("0".equals(r[0])) return new String[]{null, "No hay conexión con bitacora26.es.", "sin conexión"};
            if (!"200".equals(r[0])) return new String[]{null, CuentaBitacora.errorJson(r), "sin conexión"};
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\{[^{}]*\"cuenta\"[^{}]*\\}").matcher(r[1]);
            List<String[]> hay = new ArrayList<>();
            while (m.find()) {
                String o = m.group();
                String tipo = LibroGuardiaUI.campoJson(o, "tipo");
                if (n.isEmpty() && !"HAM".equals(tipo)) continue;   // sin número, solo la cuenta de radioaficionado
                hay.add(new String[]{LibroGuardiaUI.campoJson(o, "cuenta"), LibroGuardiaUI.campoJson(o, "nombre") + " · " + LibroGuardiaUI.campoJson(o, "qth")});
            }
            if (hay.size() == 1) return new String[]{hay.get(0)[0], hay.get(0)[1], null};
            if (hay.size() > 1) return new String[]{null, "Hay varias cuentas con " + ind + ": escribe su número de usuario.", null};
        }
        return new String[]{null, "No hay ninguna cuenta de Bitácora 26 con " + (h.isEmpty() ? c : h) + (n.isEmpty() ? "" : " y el número " + n) + ".", null};
    }

    /** Guarda la lista que se ve en la tabla en un archivo CSV (se abre con Excel). */
    private void exportarSocios(Component padre, DefaultTableModel modelo, int anio) {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Exportar lista de socios");
        fc.setSelectedFile(new File("Socios " + nombreRadioclub() + " " + anio + ".csv"));
        if (fc.showSaveDialog(padre) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        if (!f.getName().toLowerCase().endsWith(".csv")) f = new File(f.getParentFile(), f.getName() + ".csv");
        try (java.io.Writer w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(f), StandardCharsets.UTF_8)) {
            w.write('\uFEFF');   // para que Excel lea bien las tildes
            w.write("Nº socio;Indicativo Amateur;Indicativo CB;Nombre y apellidos;QTH;Cuota " + anio + ";Fecha de pago\r\n");
            for (int r = 0; r < modelo.getRowCount(); r++) {
                StringBuilder sb = new StringBuilder();
                for (int c = 0; c < 7; c++) {
                    String v = String.valueOf(modelo.getValueAt(r, c)).replace("✓ ", "").replace("✗ ", "").replace(";", ",");
                    if (c > 0) sb.append(';');
                    sb.append(v);
                }
                w.write(sb + "\r\n");
            }
            JOptionPane.showMessageDialog(padre, "Lista guardada en:\n" + f.getAbsolutePath(), "Exportar", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(padre, "No se pudo guardar: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    // ===================== RADIOCLUB =====================

    String nombreRadioclub() {
        String n = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_NOMBRE", "").trim().toUpperCase();
        return n.isEmpty() ? "RADIOCLUB" : n;
    }

    /** Indicativos del radioclub que están rellenos, en el orden CB, HF, Especial ("CB: XXX"). */
    List<String> opcionesIndicativoRadioclub() {
        List<String> lista = new ArrayList<>();
        String cb = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_CB", "").trim().toUpperCase();
        String hf = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_HF", "").trim().toUpperCase();
        String esp = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_ESP", "").trim().toUpperCase();
        if (!cb.isEmpty()) lista.add("CB: " + cb);
        if (!hf.isEmpty()) lista.add("HF: " + hf);
        if (!esp.isEmpty()) lista.add("ESPECIAL: " + esp);
        return lista;
    }

    /**
     * ¿Este operador es del radioclub? Sí si está en la lista de socios (por su indicativo HF o CB), si es el socio
     * invitado de este ordenador, si se marcó como socio o si es el propio radioclub. Si no se puede saber, sí.
     */
    boolean operadorEnRadioclub(String op) {
        if (op == null || op.isBlank()) return true;
        if ("1".equals(LibroGuardiaUI.ConfigApp.get("OPERADOR_FICHA_" + op + "_SOCIO", "0"))) return true;
        String[] d = app.leerDatosOperador(op);
        String hf = d[0].trim().toUpperCase(), cb = d[1].trim().toUpperCase();
        String inv = LibroGuardiaUI.ConfigApp.get("RC_SOCIO_INVITADO", "").trim().toUpperCase();
        if (!inv.isEmpty() && (inv.equals(hf) || inv.equals(cb) || inv.equals(op.toUpperCase()))) return true;
        if (esIndicativoDelRadioclub(hf) || esIndicativoDelRadioclub(cb)) return true;
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
            try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM socios")) {
                if (!rs.next() || rs.getInt(1) == 0) return true;   // sin lista de socios todavía: como antes
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT 1 FROM socios WHERE (? <> '' AND UPPER(TRIM(ind_hf)) = ?) OR (? <> '' AND UPPER(TRIM(ind_cb)) = ?) LIMIT 1")) {
                ps.setString(1, hf); ps.setString(2, hf); ps.setString(3, cb); ps.setString(4, cb);
                try (ResultSet rs = ps.executeQuery()) { return rs.next(); }
            }
        } catch (Exception e) {
            return true;
        }
    }

    boolean radioclubConfigurado() {
        return !opcionesIndicativoRadioclub().isEmpty();
    }

    /** Indicativo del radioclub elegido en el desplegable (solo el indicativo, sin "CB: "). */
    String indicativoRadioclubElegido() {
        if (!app.modoRadioclub || app.cbIndicativoRC == null) return "";
        Object sel = app.cbIndicativoRC.getSelectedItem();
        if (sel == null) return "";
        String s = sel.toString();
        int pos = s.indexOf(": ");
        return (pos >= 0 ? s.substring(pos + 2) : s).trim().toUpperCase();
    }

    void recargarDesplegableIndicativoRC() {
        if (app.cbIndicativoRC == null) return;
        String previo = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_ELEGIDO", "");
        app.cbIndicativoRC.removeAllItems();
        for (String op : opcionesIndicativoRadioclub()) app.cbIndicativoRC.addItem(op);
        for (int i = 0; i < app.cbIndicativoRC.getItemCount(); i++) {
            if (app.cbIndicativoRC.getItemAt(i).startsWith(previo + ":")) {
                app.cbIndicativoRC.setSelectedIndex(i);
                break;
            }
        }
    }

    /**
     * Deja en el desplegable solo los indicativos que valen para esa banda: en banda ciudadana el de CB,
     * y en las demás el de HF o el ESPECIAL. Devuelve falso si el radioclub no tiene ninguno para esa banda.
     * Con banda vacía (actividades por puntos, que no tienen una sola banda) se dejan todos.
     */
    boolean filtrarIndicativosPorBanda(JComboBox<String> combo, String banda) {
        if (combo == null) return true;
        java.util.List<String> todos = opcionesIndicativoRadioclub();
        boolean cb = "CB".equalsIgnoreCase(banda == null ? "" : banda.trim());
        boolean sinBanda = banda == null || banda.isBlank();
        Object antes = combo.getSelectedItem();
        java.util.List<String> valen = new ArrayList<>();
        for (String o : todos) {
            if (sinBanda) valen.add(o);
            else if (cb && o.startsWith("CB:")) valen.add(o);
            else if (!cb && !o.startsWith("CB:")) valen.add(o);
        }
        combo.removeAllItems();
        for (String o : valen) combo.addItem(o);
        if (valen.isEmpty()) return false;
        // Si el que estaba sigue valiendo, se respeta
        if (antes != null && valen.contains(antes.toString())) combo.setSelectedItem(antes.toString());
        else combo.setSelectedIndex(0);
        return true;
    }

    /** Lo que se le dice al usuario cuando el radioclub no tiene indicativo para esa banda. */
    String faltaIndicativoPara(String banda) {
        boolean cb = "CB".equalsIgnoreCase(banda == null ? "" : banda.trim());
        return cb
                ? "Esta actividad es de banda ciudadana, pero " + nombreRadioclub() + " no tiene indicativo de CB.\n\n"
                  + "Ponlo en Mi Estación → Radioclub → Datos del radioclub y vuelve a intentarlo."
                : "Esta actividad no es de banda ciudadana, pero " + nombreRadioclub() + " no tiene indicativo de radioaficionado.\n\n"
                  + "Ponlo en Mi Estación → Radioclub → Datos del radioclub y vuelve a intentarlo.";
    }

    /**
     * Pone solo el indicativo que toca a la banda: en banda ciudadana el de CB, y en las demás el de HF.
     * Si el que está puesto ya vale para esa banda (por ejemplo el ESPECIAL en HF), no se toca.
     */
    void ajustarIndicativoALaBanda() {
        if (!app.modoRadioclub || app.cbIndicativoRC == null || app.cbIndicativoRC.getItemCount() == 0) return;
        boolean cb = app.cat != null && app.cat.esBandaCB();
        Object sel = app.cbIndicativoRC.getSelectedItem();
        String actual = sel == null ? "" : sel.toString();
        if (cb ? actual.startsWith("CB:") : !actual.startsWith("CB:")) return;   // el que hay ya vale
        String[] quiero = cb ? new String[]{"CB:"} : new String[]{"HF:", "ESPECIAL:"};
        for (String pre : quiero) {
            for (int i = 0; i < app.cbIndicativoRC.getItemCount(); i++) {
                if (app.cbIndicativoRC.getItemAt(i).startsWith(pre)) {
                    app.cbIndicativoRC.setSelectedIndex(i);
                    return;
                }
            }
        }
        // Si el radioclub no tiene indicativo para esa banda, se queda el que estaba
    }

    /** Muestra u oculta los controles del modo radioclub según el estado actual. */
    void actualizarControlesRadioclub() {
        if (app.chkModoRadioclub == null) return;
        boolean configurado = radioclubConfigurado();
        if (!configurado && app.modoRadioclub) {
            app.modoRadioclub = false;
            LibroGuardiaUI.ConfigApp.put("MODO_RADIOCLUB", "0");
        }
        // Un operador que no es socio del radioclub (por ejemplo uno nuevo) no ve nada del radioclub
        boolean miRadioclub = configurado && operadorEnRadioclub(LibroGuardiaUI.operadorActual);
        app.chkModoRadioclub.setText(nombreRadioclub());
        app.chkModoRadioclub.setVisible(miRadioclub);
        app.chkModoRadioclub.setSelected(app.modoRadioclub && miRadioclub);
        app.lblIndicativoRC.setVisible(app.modoRadioclub && miRadioclub);
        app.cbIndicativoRC.setVisible(app.modoRadioclub && miRadioclub);
        if (app.lblNombreRC != null) {
            app.lblNombreRC.setText(nombreRadioclub());
            app.lblNombreRC.setVisible(miRadioclub);
            String ind = indicativoRadioclubElegido();
            Object vistaSel = app.cbSelectorActividad == null ? null : app.cbSelectorActividad.getSelectedItem();
            // En el LOG Principal y en el LOG Radioclub se ven los indicativos del radioclub
            boolean enLogRadioclub = vistaSel == null || app.NOMBRE_VISTA_RC.equals(vistaSel.toString())
                    || "LOG Principal".equals(vistaSel.toString());
            String hf = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_HF", "").trim().toUpperCase();
            String cb = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_CB", "").trim().toUpperCase();
            String linea1, linea2 = " ";
            if (enLogRadioclub && configurado) {
                // LOG Principal y LOG Radioclub: primero el indicativo de radioaficionado (si lo tiene) y debajo el de CB
                if (!hf.isEmpty()) {
                    linea1 = "Amateur: " + hf;
                    if (!cb.isEmpty()) linea2 = "CB: " + cb;
                } else {
                    linea1 = cb.isEmpty() ? "" : "CB: " + cb;
                }
            } else {
                linea1 = app.modoRadioclub && !ind.isEmpty() ? "Indicativo: " + ind : "";
            }
            app.lblIndicativoActivoRC.setText(linea1.isEmpty() ? " " : linea1);
            app.lblIndicativoActivoRC.setVisible(true);   // siempre ocupa su sitio: así no se mueve nada
            if (app.lblIndicativoActivoRC2 != null) app.lblIndicativoActivoRC2.setText(linea2);
            app.lblIndicativoActivoRC.setToolTipText(app.modoRadioclub
                    ? "Los contactos se apuntan con este indicativo y van también al " + app.NOMBRE_VISTA_RC : null);
        }
        app.revalidate();
        app.repaint();
    }

    void alternarModoRadioclub() {
        app.modoRadioclub = app.chkModoRadioclub.isSelected();
        LibroGuardiaUI.ConfigApp.put("MODO_RADIOCLUB", app.modoRadioclub ? "1" : "0");
        actualizarControlesRadioclub();
        app.lblEstado.setText(app.modoRadioclub
                ? "Modo " + nombreRadioclub() + " activado. Los contactos irán también al " + app.NOMBRE_VISTA_RC + "."
                : "Modo " + nombreRadioclub() + " desactivado.");
    }

    /**
     * El modo radioclub ya no se marca a mano: va con la actividad. En una actividad del radioclub
     * (o en el LOG Radioclub) los contactos se apuntan con el indicativo del radioclub elegido al crearla.
     */
    void actualizarModoRadioclubSegunSeleccion() {
        if (app.cbIndicativoRC == null) return;
        int num = app.obtenerNumeralDeActividadDesdeSeleccion();
        boolean vistaRC = esVistaRadioclubSeleccionada();
        boolean actRC = esActividadDelRadioclub(num);
        app.modoRadioclub = radioclubConfigurado() && (vistaRC || actRC);
        String deLaActividad = actRC ? indicativoRcDeActividad(num) : "";
        String buscado = deLaActividad.isEmpty() ? LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_ELEGIDO", "") : deLaActividad;
        recargarDesplegableIndicativoRC();
        for (int i = 0; i < app.cbIndicativoRC.getItemCount(); i++) {
            String it = app.cbIndicativoRC.getItemAt(i);
            if (it.equals(buscado) || it.startsWith(buscado + ":")) { app.cbIndicativoRC.setSelectedIndex(i); break; }
        }
        // Si la actividad no dice con qué indicativo se hace, lo pone la banda (CB o HF)
        if (deLaActividad.isEmpty()) ajustarIndicativoALaBanda();
        actualizarControlesRadioclub();
    }

    /** Indicativo del radioclub con el que se está operando ahora (el del desplegable, sin «HF: »), o "" si no hay. */
    String indicativoRcEnUso() {
        Object it = app.cbIndicativoRC == null ? null : app.cbIndicativoRC.getSelectedItem();
        String s = it == null ? "" : it.toString().replaceFirst("^[^:]*:\\s*", "").trim().toUpperCase();
        if (s.isEmpty()) s = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_HF", "").trim().toUpperCase();
        return s;
    }

    /** Nombre de una actividad por su numeral ("" si no existe). */
    String nombreDeActividad(int numeral) {
        if (numeral <= 0) return "";
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar();
             PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(nombre, '') FROM actividades WHERE numeral = ? LIMIT 1")) {
            ps.setInt(1, numeral);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getString(1) : ""; }
        } catch (Exception e) {
            return "";
        }
    }

    /** Indicativo del radioclub con el que se creó la actividad (por ejemplo "HF: EA4RCS"), o "" si no tiene. */
    private String indicativoRcDeActividad(int numeral) {
        if (numeral <= 0) return "";
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COALESCE(indicativo_rc, '') FROM actividades WHERE numeral = ? LIMIT 1")) {
            ps.setInt(1, numeral);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getString(1) : ""; }
        } catch (Exception e) {
            return "";
        }
    }

    boolean esVistaRadioclubSeleccionada() {
        return app.cbSelectorActividad != null && app.NOMBRE_VISTA_RC.equals(app.cbSelectorActividad.getSelectedItem());
    }

    boolean esActividadDelRadioclub(int numeralActividad) {
        if (numeralActividad <= 0) return false;
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COALESCE(radioclub, 0) FROM actividades WHERE numeral = ? LIMIT 1")) {
            ps.setInt(1, numeralActividad);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) == 1;
            }
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * "Generar iframe para la web…": se vincula la carpeta de Google Drive de una actividad y se da el código
     * para pegar en cualquier web. Los diplomas se descargan del Drive del radioclub (no pasan por bitacora26.es).
     */
    /** false: el código del iframe está hecho, pero no se enseña (se da solo el enlace a la página). */
    private static final boolean MOSTRAR_CODIGO_IFRAME = false;

    void generarIframeDiplomas(Component padre) { generarIframeDiplomas(padre, true); }

    /** Mi Estación → "Diplomas en la web…": lo mismo para las actividades propias del operador (no del radioclub). */
    // ===================== Diplomas del radioclub en el FTP y/o en la carpeta de Drive =====================

    /** ¿Se guardan los diplomas del radioclub (diseño, fondo y PDF) en el FTP? Lo decide el admin en Gestión. */
    static boolean dipEnFtp() {
        String v = LibroGuardiaUI.ConfigApp.get("RC_DIP_FTP", "");
        boolean hayFtp = !LibroGuardiaUI.ConfigApp.get("RC_FTP_SERVIDOR", "").isBlank();
        if (!hayFtp) return false;
        if (v.isEmpty() ? syncPorFtp() : "1".equals(v)) return true;
        // 2.35: el radioclub guarda los diplomas en Drive, pero este ordenador (un socio) no tiene esa carpeta: no podría
        // dejarlos en ningún sitio (antes se los saltaba sin avisar). Van al servidor/FTP del radioclub, y el PC Radioclub
        // los copia a su Drive (copiarDiplomasADrive).
        boolean driveElegido = !"0".equals(LibroGuardiaUI.ConfigApp.get("RC_DIP_DRIVE", ""));
        return syncPorFtp() && driveElegido && LibroGuardiaUI.ConfigApp.get("RC_CARPETA_DIPLOMAS", "").isBlank();
    }

    /** ¿Se guardan en la carpeta de Drive del radioclub (la de este ordenador)? */
    static boolean dipEnDrive() {
        String v = LibroGuardiaUI.ConfigApp.get("RC_DIP_DRIVE", "");
        boolean hayCarpeta = !LibroGuardiaUI.ConfigApp.get("RC_CARPETA_DIPLOMAS", "").isBlank();
        return hayCarpeta && (v.isEmpty() || "1".equals(v));
    }

    // 2.35: el PC Radioclub copia a su carpeta de Drive los diplomas que los socios han subido al servidor/FTP
    private static final java.util.concurrent.atomic.AtomicBoolean copiandoDiplomas = new java.util.concurrent.atomic.AtomicBoolean(false);
    private static volatile long ultimaCopiaDiplomasMs = 0;

    void copiarDiplomasADrivePronto() {
        if (!esOrdenadorRadioclub() || !syncPorFtp() || LibroGuardiaUI.ConfigApp.get("RC_FTP_SERVIDOR", "").isBlank()) return;
        if ("0".equals(LibroGuardiaUI.ConfigApp.get("RC_DIP_DRIVE", ""))) return;
        String raiz = LibroGuardiaUI.ConfigApp.get("RC_CARPETA_DIPLOMAS", "");
        if (raiz.isBlank() || System.currentTimeMillis() - ultimaCopiaDiplomasMs < 15 * 60_000L) return;
        if (!copiandoDiplomas.compareAndSet(false, true)) return;
        ultimaCopiaDiplomasMs = System.currentTimeMillis();
        Thread t = new Thread(() -> {
            int copiados = 0;
            try {
                java.util.List<String> subs = new ArrayList<>();
                try (Connection c = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = c.createStatement();
                     ResultSet rs = st.executeQuery("SELECT nombre FROM actividades WHERE COALESCE(radioclub,0) = 1 AND numeral > 0")) {
                    while (rs.next()) { String sb = GeneradorDiplomaUI.subcarpetaWeb(rs.getString(1)); if (!sb.isEmpty() && !subs.contains(sb)) subs.add(sb); }
                }
                for (String sb : subs) {
                    File dir = new File(raiz, sb);
                    try (LibroGuardiaUI.FtpSimple f = abrirFtpDiplomas(sb)) {
                        for (Map.Entry<String, Long> e : f.archivos().entrySet()) {
                            String n = e.getKey();
                            if (!n.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) continue;
                            File destino = new File(dir, n);
                            if (destino.isFile() && (e.getValue() == null || e.getValue() <= 0 || destino.length() == e.getValue())) continue;
                            byte[] b = f.bajar(n, 0);
                            if (b == null || b.length == 0) continue;
                            java.nio.file.Files.createDirectories(dir.toPath());
                            java.nio.file.Files.write(destino.toPath(), b);
                            copiados++;
                        }
                    } catch (Exception ex) {
                        Registro.info("Diplomas a Drive (" + sb + "): " + ex.getMessage());
                    }
                }
                if (copiados > 0) Registro.info("Diplomas de los socios copiados a la carpeta de Drive del radioclub: " + copiados);
            } catch (Exception ex) {
                Registro.info("Diplomas a Drive: " + ex.getMessage());
            } finally { copiandoDiplomas.set(false); }
        }, "DiplomasADrive");
        t.setDaemon(true);
        t.start();
    }

    private static LibroGuardiaUI.FtpSimple abrirFtpDiplomas(String sub) throws Exception {
        int puerto = 21;
        try { puerto = Integer.parseInt(LibroGuardiaUI.ConfigApp.get("RC_FTP_PUERTO", "21").trim()); } catch (Exception ignored) { }
        LibroGuardiaUI.FtpSimple f = nuevoAlmacenRC(LibroGuardiaUI.ConfigApp.get("RC_FTP_SERVIDOR", ""), puerto, "1".equals(LibroGuardiaUI.ConfigApp.get("RC_FTP_SEGURO", "0")));
        try {
            f.entrar(LibroGuardiaUI.ConfigApp.get("RC_FTP_USUARIO", ""), LibroGuardiaUI.ConfigApp.get("RC_FTP_CLAVE", ""));
            f.irACarpeta(LibroGuardiaUI.ConfigApp.get("RC_FTP_CARPETA", ""));
            f.irACarpeta("diplomas");
            f.irACarpeta(sub);
            return f;
        } catch (Exception ex) { f.close(); throw ex; }
    }

    /** Guarda un archivo de diplomas de una actividad del radioclub donde diga Gestión (FTP y/o Drive). Devuelve el error o null. */

    // ======================= COPIA DE SEGURIDAD DEL RADIOCLUB =======================

    /** Pone el panel pegado arriba de su pestaña (si la otra pestaña es más alta, no se queda en medio). */
    private static JPanel arriba(JPanel p) {
        JPanel envoltura = new JPanel(new BorderLayout());
        envoltura.setOpaque(false);
        envoltura.add(p, BorderLayout.NORTH);
        return envoltura;
    }

    /** Carpeta de Google Drive del radioclub: la elegida, o la de encima de su carpeta «Diplomas» (como estaba antes). */
    static String carpetaDriveRadioclub() {
        String c = LibroGuardiaUI.ConfigApp.get("RC_DRIVE_CARPETA", "").trim();
        if (!c.isEmpty()) return c;
        String dip = LibroGuardiaUI.ConfigApp.get("RC_CARPETA_DIPLOMAS", "").trim();
        if (dip.isEmpty()) return "";
        File f = new File(dip);
        return f.getName().equalsIgnoreCase("Diplomas") && f.getParent() != null ? f.getParent() : "";
    }

    /** La copia de seguridad la hacen y la restablecen solo el ordenador del radioclub y un Super Admin. */
    boolean puedeCopiaSeguridad() { return !syncActivo() || esOrdenadorRadioclub() || soySuperRC(); }

    private static final String CARPETA_COPIAS = "copias_seguridad";

    /** Carpeta de Drive para las copias (dentro de la carpeta de Drive del radioclub). */
    private static File carpetaCopiasDrive(String carpetaDrive) {
        String c = carpetaDrive == null || carpetaDrive.isBlank() ? LibroGuardiaUI.ConfigApp.get("RC_DRIVE_CARPETA", "") : carpetaDrive.trim();
        if (c.isBlank() && !syncPorFtp()) c = carpetaBaseSync(LibroGuardiaUI.ConfigApp.get("RC_SYNC_CARPETA", ""));
        return c.isBlank() ? null : new File(c, CARPETA_COPIAS);
    }

    private static LibroGuardiaUI.FtpSimple abrirFtpCopias() throws Exception {
        int puerto = 21;
        try { puerto = Integer.parseInt(LibroGuardiaUI.ConfigApp.get("RC_FTP_PUERTO", "21").trim()); } catch (Exception ignored) { }
        LibroGuardiaUI.FtpSimple f = nuevoAlmacenRC(LibroGuardiaUI.ConfigApp.get("RC_FTP_SERVIDOR", ""), puerto, "1".equals(LibroGuardiaUI.ConfigApp.get("RC_FTP_SEGURO", "0")));
        try {
            f.entrar(LibroGuardiaUI.ConfigApp.get("RC_FTP_USUARIO", ""), LibroGuardiaUI.ConfigApp.get("RC_FTP_CLAVE", ""));
            f.irACarpeta(LibroGuardiaUI.ConfigApp.get("RC_FTP_CARPETA", ""));
            f.irACarpeta(CARPETA_COPIAS);
            return f;
        } catch (Exception ex) { f.close(); throw ex; }
    }

    /** Pide la contraseña de la copia (dos veces si es nueva). null = cancelado. */
    private static char[] pedirClaveCopia(Component padre, boolean nueva) {
        JPasswordField p1 = new JPasswordField(16), p2 = new JPasswordField(16);
        JPanel pn = new JPanel(new GridLayout(0, 1, 4, 4));
        pn.add(new JLabel(nueva ? "Contraseña para proteger la copia (apúntala: sin ella no se puede restablecer):" : "Contraseña de la copia:"));
        pn.add(p1);
        if (nueva) { pn.add(new JLabel("Repítela:")); pn.add(p2); }
        while (true) {
            if (JOptionPane.showConfirmDialog(padre, pn, "Copia de seguridad", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return null;
            char[] a = p1.getPassword();
            if (a.length < 6) { JOptionPane.showMessageDialog(padre, "La contraseña debe tener al menos 6 caracteres.", "Copia de seguridad", JOptionPane.WARNING_MESSAGE); continue; }
            if (nueva && !java.util.Arrays.equals(a, p2.getPassword())) { JOptionPane.showMessageDialog(padre, "Las dos contraseñas no coinciden.", "Copia de seguridad", JOptionPane.WARNING_MESSAGE); continue; }
            return a;
        }
    }

    /** Cifra (o descifra) los datos de la copia con la contraseña: AES-GCM, clave sacada con PBKDF2. */
    private static byte[] cifrarCopia(byte[] datos, char[] clave) throws Exception {
        byte[] sal = new byte[16], iv = new byte[12];
        java.security.SecureRandom r = new java.security.SecureRandom();
        r.nextBytes(sal); r.nextBytes(iv);
        javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
        c.init(javax.crypto.Cipher.ENCRYPT_MODE, new javax.crypto.spec.SecretKeySpec(derivar(clave, java.util.Base64.getEncoder().encodeToString(sal)), "AES"),
                new javax.crypto.spec.GCMParameterSpec(128, iv));
        byte[] ct = c.doFinal(datos);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.write("B26COPIA1".getBytes(StandardCharsets.US_ASCII));
        out.write(sal); out.write(iv); out.write(ct);
        return out.toByteArray();
    }

    /** 2.44: la copia de mis datos va sin contraseña (Javier). La del radioclub sigue cifrada: la carpeta la ven los socios. */
    private static final byte[] CABECERA_SIN_CLAVE = "B26COPIA0".getBytes(StandardCharsets.US_ASCII);

    private static byte[] copiaSinClave(byte[] datos) {
        byte[] r = java.util.Arrays.copyOf(CABECERA_SIN_CLAVE, CABECERA_SIN_CLAVE.length + datos.length);
        System.arraycopy(datos, 0, r, CABECERA_SIN_CLAVE.length, datos.length);
        return r;
    }

    private static boolean esCopiaSinClave(byte[] todo) {
        return todo.length > CABECERA_SIN_CLAVE.length && java.util.Arrays.equals(java.util.Arrays.copyOf(todo, CABECERA_SIN_CLAVE.length), CABECERA_SIN_CLAVE);
    }

    private static byte[] descifrarCopia(byte[] todo, char[] clave) throws Exception {
        byte[] cab = "B26COPIA1".getBytes(StandardCharsets.US_ASCII);
        if (todo.length < cab.length + 28 || !java.util.Arrays.equals(java.util.Arrays.copyOf(todo, cab.length), cab)) throw new Exception("no es una copia de Bitácora 26");
        byte[] sal = java.util.Arrays.copyOfRange(todo, cab.length, cab.length + 16);
        byte[] iv = java.util.Arrays.copyOfRange(todo, cab.length + 16, cab.length + 28);
        javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
        c.init(javax.crypto.Cipher.DECRYPT_MODE, new javax.crypto.spec.SecretKeySpec(derivar(clave, java.util.Base64.getEncoder().encodeToString(sal)), "AES"),
                new javax.crypto.spec.GCMParameterSpec(128, iv));
        try { return c.doFinal(todo, cab.length + 28, todo.length - cab.length - 28); }
        catch (javax.crypto.AEADBadTagException e) { throw new Exception("la contraseña no es correcta"); }
    }

    /** «Hacer copia ahora» del radioclub. */
    void hacerCopiaSeguridad(Component padre, String carpetaDrive) {
        boolean aFtp = "1".equals(LibroGuardiaUI.ConfigApp.get("RC_COPIA_FTP", "0")), aDrive = "1".equals(LibroGuardiaUI.ConfigApp.get("RC_COPIA_DRIVE", "0"));
        if (aFtp && LibroGuardiaUI.ConfigApp.get("RC_FTP_SERVIDOR", "").isBlank()) { JOptionPane.showMessageDialog(padre, "Falta poner los datos del FTP (arriba, en «Dónde se guarda todo»).\nSi los acabas de poner, pulsa Aceptar y vuelve a abrir esta ventana.", "Copia de seguridad", JOptionPane.WARNING_MESSAGE); return; }
        String ind = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_HF", "").trim();
        if (ind.isEmpty()) ind = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_CB", "").trim();
        hacerCopia(padre, aFtp, aDrive, carpetaCopiasDrive(carpetaDrive), Radioclub::abrirFtpCopias, ind.isEmpty() ? "radioclub" : ind, true);
    }

    interface AbrirFtp { LibroGuardiaUI.FtpSimple abrir() throws Exception; }

    private static LibroGuardiaUI.FtpSimple abrirFtpCopiasOperador(String op) throws Exception {
        int puerto = 21;
        try { puerto = Integer.parseInt(LibroGuardiaUI.ConfigApp.get("OP_FTP_PUERTO_" + op, "21").trim()); } catch (Exception ignored) { }
        LibroGuardiaUI.FtpSimple f = new LibroGuardiaUI.FtpSimple(LibroGuardiaUI.ConfigApp.get("OP_FTP_SERVIDOR_" + op, ""), puerto, "1".equals(LibroGuardiaUI.ConfigApp.get("OP_FTP_SEGURO_" + op, "0")));
        try {
            f.entrar(LibroGuardiaUI.ConfigApp.get("OP_FTP_USUARIO_" + op, ""), LibroGuardiaUI.ConfigApp.get("OP_FTP_CLAVE_" + op, ""));
            f.irACarpeta(LibroGuardiaUI.ConfigApp.get("OP_FTP_CARPETA_" + op, ""));
            f.irACarpeta(CARPETA_COPIAS);
            return f;
        } catch (Exception ex) { f.close(); throw ex; }
    }

    /** Copia de toda la base de datos, comprimida (y cifrada, si conClave), al FTP y/o a una carpeta de Drive. */
    void hacerCopia(Component padre, boolean aFtp, boolean aDrive, File dirDrive, AbrirFtp ftp, String indNombre, boolean conClave) {
        if (!aFtp && !aDrive) { JOptionPane.showMessageDialog(padre, "Marca dónde guardar la copia: Servidor FTP y/o Google Drive.", "Copia de seguridad", JOptionPane.INFORMATION_MESSAGE); return; }
        if (aDrive && dirDrive == null) { JOptionPane.showMessageDialog(padre, "Falta elegir la carpeta de Google Drive (arriba, en la misma ventana).", "Copia de seguridad", JOptionPane.WARNING_MESSAGE); return; }
        char[] clave = conClave ? pedirClaveCopia(padre, true) : null;
        if (conClave && clave == null) return;
        padre.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        StringBuilder hecho = new StringBuilder(), err = new StringBuilder();
        File tmp = null;
        try {
            tmp = File.createTempFile("b26copia", ".db");
            tmp.delete();
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement()) {
                st.execute("VACUUM INTO '" + tmp.getAbsolutePath().replace("'", "''") + "'");
            }
            java.io.ByteArrayOutputStream bz = new java.io.ByteArrayOutputStream();
            try (java.util.zip.GZIPOutputStream gz = new java.util.zip.GZIPOutputStream(bz)) { gz.write(java.nio.file.Files.readAllBytes(tmp.toPath())); }
            byte[] cifrado = conClave ? cifrarCopia(bz.toByteArray(), clave) : copiaSinClave(bz.toByteArray());
            String nombre = "copia_" + indNombre.toLowerCase().replaceAll("[^a-z0-9]+", "_") + "_"
                    + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmm")) + ".b26copia";
            if (aFtp) {
                try (LibroGuardiaUI.FtpSimple f = ftp.abrir()) { f.subir(nombre, cifrado); hecho.append("• Servidor FTP\n"); }
                catch (Exception e) { err.append("FTP: ").append(e.getMessage()).append("\n"); }
            }
            if (aDrive) {
                try {
                    java.nio.file.Files.createDirectories(dirDrive.toPath());
                    java.nio.file.Files.write(new File(dirDrive, nombre).toPath(), cifrado);
                    hecho.append("• Google Drive (").append(dirDrive.getPath()).append(")\n");
                } catch (Exception e) { err.append("Drive: ").append(e.getMessage()).append("\n"); }
            }
            padre.setCursor(Cursor.getDefaultCursor());
            JOptionPane.showMessageDialog(padre, (hecho.length() > 0 ? "Copia guardada (" + nombre + ") en:\n" + hecho : "")
                            + (err.length() > 0 ? "\nNo se ha podido guardar en:\n" + err : ""),
                    "Copia de seguridad", err.length() > 0 ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception e) {
            padre.setCursor(Cursor.getDefaultCursor());
            JOptionPane.showMessageDialog(padre, "No se ha podido hacer la copia: " + e.getMessage(), "Copia de seguridad", JOptionPane.ERROR_MESSAGE);
        } finally {
            if (tmp != null) tmp.delete();
            if (clave != null) java.util.Arrays.fill(clave, '\0');
        }
    }

    /** «Restablecer…»: elige una copia del FTP o de Drive, la descifra y sustituye los datos de este ordenador. */
    void restablecerCopiaSeguridad(Component padre, String carpetaDrive) {
        restablecerCopia(padre, carpetaCopiasDrive(carpetaDrive), LibroGuardiaUI.ConfigApp.get("RC_FTP_SERVIDOR", "").isBlank() ? null : Radioclub::abrirFtpCopias);
    }

    /** Restablece una copia del FTP (si ftp no es null) o de la carpeta de Drive (si no es null). */
    void restablecerCopia(Component padre, File dirDrive, AbrirFtp ftp) {
        // Lista de copias: {sitio, nombre}
        List<String[]> copias = new ArrayList<>();
        String aviso = "";
        if (ftp != null) {
            try (LibroGuardiaUI.FtpSimple f = ftp.abrir()) {
                for (String n : f.archivos().keySet()) if (n.endsWith(".b26copia")) copias.add(new String[]{"FTP", n});
            } catch (Exception e) { aviso += "No se puede leer el FTP: " + e.getMessage() + "\n"; }
        }
        if (dirDrive != null) {
            File[] fs = dirDrive.listFiles((d, n) -> n.endsWith(".b26copia"));
            if (fs != null) for (File fi : fs) copias.add(new String[]{"Drive", fi.getName()});
        }
        if (copias.isEmpty()) { JOptionPane.showMessageDialog(padre, aviso + "No hay ninguna copia de seguridad guardada.", "Restablecer copia", JOptionPane.INFORMATION_MESSAGE); return; }
        copias.sort((x, y) -> y[1].compareTo(x[1]));   // la más reciente primero
        String[] opciones = new String[copias.size()];
        for (int i = 0; i < opciones.length; i++) opciones[i] = copias.get(i)[1] + "   (" + (copias.get(i)[0].equals("FTP") ? "Servidor FTP" : "Google Drive") + ")";
        Object elegida = JOptionPane.showInputDialog(padre, "Elige la copia que quieres restablecer:", "Restablecer copia", JOptionPane.QUESTION_MESSAGE, null, opciones, opciones[0]);
        if (elegida == null) return;
        String[] c = copias.get(java.util.Arrays.asList(opciones).indexOf(elegida.toString()));
        if (JOptionPane.showConfirmDialog(padre, "<html><b>Atención:</b> los datos de este ordenador (LOG, actividades, socios, cuotas…)<br>"
                        + "se sustituirán por los de la copia <b>" + c[1] + "</b>.<br><br>"
                        + "Antes se guarda una copia de los datos de ahora en Documentos\\Libro de Guardia, por si acaso.<br><br>¿Seguir?</html>",
                "Restablecer copia", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
        char[] clave = null;
        padre.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            byte[] cifrado;
            if (c[0].equals("FTP")) { try (LibroGuardiaUI.FtpSimple f = ftp.abrir()) { cifrado = f.bajar(c[1], 0); } }
            else cifrado = java.nio.file.Files.readAllBytes(new File(dirDrive, c[1]).toPath());
            byte[] datos;
            if (esCopiaSinClave(cifrado)) datos = java.util.Arrays.copyOfRange(cifrado, CABECERA_SIN_CLAVE.length, cifrado.length);
            else {   // las del radioclub, y las mías hechas antes de la 2.44
                clave = pedirClaveCopia(padre, false);
                if (clave == null) { padre.setCursor(Cursor.getDefaultCursor()); return; }
                datos = descifrarCopia(cifrado, clave);
            }
            byte[] db;
            try (java.util.zip.GZIPInputStream gz = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(datos))) { db = gz.readAllBytes(); }
            if (db.length < 16 || !new String(db, 0, 15, StandardCharsets.US_ASCII).equals("SQLite format 3")) throw new Exception("la copia está dañada");
            File actual = new File(LibroGuardiaUI.DatabaseManager.obtenerRutaActiva());
            File antes = new File(actual.getParentFile(), "antes_de_restablecer_" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmm")) + ".db");
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement()) {
                st.execute("VACUUM INTO '" + antes.getAbsolutePath().replace("'", "''") + "'");
            }
            java.nio.file.Files.write(actual.toPath(), db);
            padre.setCursor(Cursor.getDefaultCursor());
            JOptionPane.showMessageDialog(padre, "Copia restablecida.\n\nLos datos de antes están en:\n" + antes.getPath()
                    + "\n\nBitácora 26 se cerrará ahora: vuelve a abrirlo.", "Restablecer copia", JOptionPane.INFORMATION_MESSAGE);
            System.exit(0);
        } catch (Exception e) {
            padre.setCursor(Cursor.getDefaultCursor());
            JOptionPane.showMessageDialog(padre, "No se ha podido restablecer: " + e.getMessage() + "\n\nLos datos de este ordenador no se han tocado.", "Restablecer copia", JOptionPane.ERROR_MESSAGE);
        } finally {
            if (clave != null) java.util.Arrays.fill(clave, '\0');
        }
    }

    /** ¿El operador guarda sus diplomas en Drive / en su FTP? (actividades que no son del radioclub) */
    static boolean dipOpEnDrive(String op) { return !"0".equals(LibroGuardiaUI.ConfigApp.get("OP_DIP_DRIVE_" + op, "1")); }
    static boolean dipOpEnFtp(String op) { return "1".equals(LibroGuardiaUI.ConfigApp.get("OP_DIP_FTP_" + op, "0")) && !LibroGuardiaUI.ConfigApp.get("OP_FTP_SERVIDOR_" + op, "").isBlank(); }

    /** Sube un diploma de una actividad del operador a su propio FTP (carpeta diplomas/subcarpeta). null = bien. */
    static String subirDiplomaFtpOperador(String op, String sub, String nombre, byte[] datos) {
        int puerto = 21;
        try { puerto = Integer.parseInt(LibroGuardiaUI.ConfigApp.get("OP_FTP_PUERTO_" + op, "21").trim()); } catch (Exception ignored) { }
        try (LibroGuardiaUI.FtpSimple f = new LibroGuardiaUI.FtpSimple(LibroGuardiaUI.ConfigApp.get("OP_FTP_SERVIDOR_" + op, ""), puerto,
                "1".equals(LibroGuardiaUI.ConfigApp.get("OP_FTP_SEGURO_" + op, "0")))) {
            f.entrar(LibroGuardiaUI.ConfigApp.get("OP_FTP_USUARIO_" + op, ""), LibroGuardiaUI.ConfigApp.get("OP_FTP_CLAVE_" + op, ""));
            f.irACarpeta(LibroGuardiaUI.ConfigApp.get("OP_FTP_CARPETA_" + op, ""));
            f.irACarpeta("diplomas");
            f.irACarpeta(sub);
            f.subir(nombre, datos);
            return null;
        } catch (Exception e) {
            return e.getMessage();
        }
    }

    static String guardarArchivoDiplomaRC(String sub, String nombre, byte[] datos) {
        if (!dipEnFtp() && !dipEnDrive()) return "el radioclub no tiene configurado dónde guardar los diplomas (Gestión del radioclub)";
        StringBuilder err = new StringBuilder();
        if (dipEnFtp()) {
            try (LibroGuardiaUI.FtpSimple f = abrirFtpDiplomas(sub)) { f.subir(nombre, datos); }
            catch (Exception e) { err.append("FTP: ").append(e.getMessage()).append(". "); }
        }
        if (dipEnDrive()) {
            try {
                File dir = new File(LibroGuardiaUI.ConfigApp.get("RC_CARPETA_DIPLOMAS", ""), sub);
                java.nio.file.Files.createDirectories(dir.toPath());
                java.nio.file.Files.write(new File(dir, nombre).toPath(), datos);
            } catch (Exception e) { err.append("Drive: ").append(e.getMessage()).append(". "); }
        }
        return err.length() == 0 ? null : err.toString().trim();
    }

    /** Lee un archivo de diplomas de una actividad del radioclub (primero el FTP, luego Drive), o null si no está. */
    static volatile String ultimoErrorDiplomaRC = null;

    static byte[] leerArchivoDiplomaRC(String sub, String nombre) {
        ultimoErrorDiplomaRC = null;
        if (dipEnFtp()) {
            try (LibroGuardiaUI.FtpSimple f = abrirFtpDiplomas(sub)) {
                if (f.archivos().containsKey(nombre)) return f.bajar(nombre, 0);
            } catch (Exception e) { ultimoErrorDiplomaRC = "FTP: " + e.getMessage(); }
        }
        if (dipEnDrive()) {
            File fi = new File(new File(LibroGuardiaUI.ConfigApp.get("RC_CARPETA_DIPLOMAS", ""), sub), nombre);
            try { if (fi.isFile()) return java.nio.file.Files.readAllBytes(fi.toPath()); } catch (Exception ignored) { }
        }
        return null;
    }

    void diplomasWebOperador() { diplomasWebOperador(false); }

    /** Archivo → Copia de seguridad (hasta la 2.43 estaba también en «Subir Diplomas»). */
    void copiaSeguridadOperador() { diplomasWebOperador(true); }

    private void diplomasWebOperador(boolean soloCopia) {
        String op = LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual;
        // ---- Mis datos: dónde se guarda todo (Google Drive y mi FTP)
        JTextField txt = new JTextField(LibroGuardiaUI.ConfigApp.get("OP_CARPETA_DIPLOMAS_" + op, ""), 30);
        txt.setEditable(false);
        JButton elegir = new JButton("Elegir carpeta…");
        elegir.addActionListener(ev -> {
            JFileChooser fc = new JFileChooser(txt.getText().isEmpty() ? null : new File(txt.getText()));
            fc.setDialogTitle("Mi carpeta de Google Drive (dentro de «Mi unidad»)");
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (fc.showOpenDialog(elegir) == JFileChooser.APPROVE_OPTION) {
                txt.setText(fc.getSelectedFile().getAbsolutePath());
                LibroGuardiaUI.ConfigApp.put("OP_CARPETA_DIPLOMAS_" + op, txt.getText());
            }
        });
        String[] ftpOp = {LibroGuardiaUI.ConfigApp.get("OP_FTP_SERVIDOR_" + op, ""), LibroGuardiaUI.ConfigApp.get("OP_FTP_PUERTO_" + op, "21"),
                LibroGuardiaUI.ConfigApp.get("OP_FTP_USUARIO_" + op, ""), LibroGuardiaUI.ConfigApp.get("OP_FTP_CLAVE_" + op, ""),
                LibroGuardiaUI.ConfigApp.get("OP_FTP_CARPETA_" + op, ""), LibroGuardiaUI.ConfigApp.get("OP_FTP_SEGURO_" + op, "0")};
        JLabel lblFtpOp = new JLabel();
        Runnable pintarFtpOp = () -> lblFtpOp.setText(ftpOp[0].isBlank() ? "(sin configurar)"
                : (("1".equals(ftpOp[5]) ? "ftps://" : "ftp://") + ftpOp[2] + "@" + ftpOp[0] + (ftpOp[4].isBlank() ? "" : "/" + ftpOp[4].replaceFirst("^/+", ""))));
        pintarFtpOp.run();
        JButton bFtpOp = new JButton("Datos del FTP…");
        bFtpOp.addActionListener(ev -> {
            String[] r = pedirDatosFtp(bFtpOp, ftpOp, "diplomas", "Datos de mi FTP",
                    "<html>Los diplomas se guardan en la carpeta «diplomas» de tu servidor (una subcarpeta por actividad)<br>"
                            + "y las copias de seguridad en «copias_seguridad». Estos datos se guardan solo en este ordenador.</html>");
            if (r == null) return;
            System.arraycopy(r, 0, ftpOp, 0, r.length);
            String[] k = {"SERVIDOR", "PUERTO", "USUARIO", "CLAVE", "CARPETA", "SEGURO"};
            for (int i = 0; i < k.length; i++) LibroGuardiaUI.ConfigApp.put("OP_FTP_" + k[i] + "_" + op, i == 1 && ftpOp[i].isBlank() ? "21" : ftpOp[i].trim());
            pintarFtpOp.run();
        });
        JCheckBox chkDrive = new JCheckBox("Google Drive", !"0".equals(LibroGuardiaUI.ConfigApp.get("OP_DIP_DRIVE_" + op, "1")));
        JCheckBox chkFtp = new JCheckBox("Servidor FTP", "1".equals(LibroGuardiaUI.ConfigApp.get("OP_DIP_FTP_" + op, "0")));
        java.awt.event.ActionListener guardarDondeOp = ev -> {
            LibroGuardiaUI.ConfigApp.put("OP_DIP_DRIVE_" + op, chkDrive.isSelected() ? "1" : "0");
            LibroGuardiaUI.ConfigApp.put("OP_DIP_FTP_" + op, chkFtp.isSelected() ? "1" : "0");
        };
        chkDrive.addActionListener(guardarDondeOp);
        chkFtp.addActionListener(guardarDondeOp);
        JButton iframe = new JButton("Generar Buscador de Diplomas…");
        iframe.addActionListener(ev -> generarIframeDiplomas(iframe, false));
        JCheckBox chkCopiaFtp = new JCheckBox("Servidor FTP", "1".equals(LibroGuardiaUI.ConfigApp.get("OP_COPIA_FTP_" + op, "0")));
        JCheckBox chkCopiaDrive = new JCheckBox("Google Drive", "1".equals(LibroGuardiaUI.ConfigApp.get("OP_COPIA_DRIVE_" + op, "0")));
        java.awt.event.ActionListener guardarCopiaOp = ev -> {
            LibroGuardiaUI.ConfigApp.put("OP_COPIA_FTP_" + op, chkCopiaFtp.isSelected() ? "1" : "0");
            LibroGuardiaUI.ConfigApp.put("OP_COPIA_DRIVE_" + op, chkCopiaDrive.isSelected() ? "1" : "0");
        };
        chkCopiaFtp.addActionListener(guardarCopiaOp);
        chkCopiaDrive.addActionListener(guardarCopiaOp);
        JButton bCopia = new JButton("Hacer copia ahora");
        bCopia.addActionListener(ev -> hacerCopia(bCopia, chkCopiaFtp.isSelected(), chkCopiaDrive.isSelected(),
                txt.getText().isBlank() ? null : new File(txt.getText(), CARPETA_COPIAS), () -> abrirFtpCopiasOperador(op), op, false));
        JButton bRestablecer = new JButton("Restablecer…");
        bRestablecer.addActionListener(ev -> restablecerCopia(bRestablecer,
                txt.getText().isBlank() ? null : new File(txt.getText(), CARPETA_COPIAS), ftpOp[0].isBlank() ? null : () -> abrirFtpCopiasOperador(op)));

        // ---- Montaje, con el mismo dibujo que la Gestión del radioclub
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        java.util.function.Function<String, JLabel> titulo = t -> {
            JLabel l = new JLabel(t);
            l.setFont(l.getFont().deriveFont(Font.BOLD, 14f));
            l.setForeground(app.TEMA_AMBAR);
            l.setBorder(BorderFactory.createEmptyBorder(12, 0, 4, 0));
            l.putClientProperty(EstiloB26.TITULO, true);
            return l;
        };
        // Franja ámbar con las esquinas redondeadas y texto negro: separa «lo mío» de «lo del radioclub».
        // Las dos iguales: mismo alto, mismo ancho (de lado a lado) y el mismo hueco debajo.
        java.util.function.Function<String, JComponent> franja = t -> {
            JLabel l = new JLabel(t) {
                @Override protected void paintComponent(Graphics g0) {
                    Graphics2D g = (Graphics2D) g0.create();
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setColor(app.TEMA_AMBAR);
                    g.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                    g.dispose();
                    super.paintComponent(g0);
                }
            };
            l.setOpaque(false);
            l.setFont(l.getFont().deriveFont(Font.BOLD, 15f));
            l.setForeground(Color.BLACK);
            l.setBorder(BorderFactory.createEmptyBorder(7, 14, 7, 14));
            l.setMaximumSize(new Dimension(Integer.MAX_VALUE, l.getPreferredSize().height));
            JPanel caja = new JPanel(new BorderLayout());
            caja.setOpaque(false);
            caja.setBorder(BorderFactory.createEmptyBorder(0, 0, 6, 0));   // el mismo hueco debajo de las dos
            caja.add(l, BorderLayout.CENTER);
            caja.setMaximumSize(new Dimension(Integer.MAX_VALUE, l.getPreferredSize().height + 6));
            caja.putClientProperty(EstiloB26.SIN_FRANJA, true);   // esta ventana ya pone las suyas
            return caja;
        };
        java.util.function.Function<JComponent[], JPanel> fila = cs -> {
            JPanel f = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
            f.setOpaque(false);
            f.setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 0));
            for (JComponent c : cs) { if (c instanceof JCheckBox ch) ch.setOpaque(false); f.add(c); }
            return f;
        };
        java.util.function.Function<String, JLabel> nota = t -> {
            JLabel l = new JLabel("<html>" + t + "</html>");
            l.setFont(l.getFont().deriveFont(11f));
            l.setForeground(new Color(150, 170, 200));
            l.setBorder(BorderFactory.createEmptyBorder(2, 22, 0, 0));
            return l;
        };
        java.util.function.Consumer<JComponent> poner = c -> { c.setAlignmentX(Component.LEFT_ALIGNMENT); p.add(c); };
        JLabel lDrive = new JLabel("Google Drive:"), lFtp = new JLabel("Servidor FTP:");
        lDrive.setPreferredSize(new Dimension(95, lDrive.getPreferredSize().height));
        lFtp.setPreferredSize(lDrive.getPreferredSize());
        poner.accept(franja.apply((soloCopia ? "COPIA DE SEGURIDAD (" : "MIS DIPLOMAS (") + (op.isEmpty() ? "operador" : op) + ")"));
        poner.accept(titulo.apply(soloCopia ? "Dónde se guarda" : "Dónde se guardan"));
        poner.accept(fila.apply(new JComponent[]{lDrive, txt, elegir}));
        poner.accept(fila.apply(new JComponent[]{lFtp, lblFtpOp, bFtpOp}));
        poner.accept(nota.apply("Google Drive: instala antes <b>Google Drive para ordenador</b> y elige una carpeta <b>dentro de «Mi unidad»</b>, mejor con tu indicativo."));
        if (!soloCopia) {
        poner.accept(titulo.apply("Diplomas de mis actividades"));
        poner.accept(fila.apply(new JComponent[]{new JLabel("Guardar en:"), chkFtp, chkDrive, iframe}));
        poner.accept(nota.apply("Para tus actividades (las que no son del radioclub). Al crear un diploma, además de en su carpeta de siempre,<br>"
                + "se guarda una copia en la subcarpeta de la actividad. La gente lo busca en la página de Bitácora 26."));
        } else {
        poner.accept(titulo.apply("Hacer o recuperar la copia"));
        poner.accept(fila.apply(new JComponent[]{new JLabel("Guardar en:"), chkCopiaFtp, chkCopiaDrive, bCopia, bRestablecer}));
        poner.accept(nota.apply("Copia del LOG, las actividades y las listas de este ordenador. No lleva contraseña: no compartas la carpeta<br>«copias_seguridad» con nadie. Las copias antiguas, hechas con contraseña, la siguen pidiendo al restablecer."));
        }
        if (syncActivo() && !soloCopia) {
            // Los diplomas del radioclub se guardan donde lo ha configurado el radioclub: aquí no se elige nada
            JPanel hueco = new JPanel();
            hueco.setOpaque(false);
            hueco.setPreferredSize(new Dimension(1, 18));
            hueco.setMaximumSize(new Dimension(Integer.MAX_VALUE, 18));
            poner.accept(hueco);
            poner.accept(franja.apply("DIPLOMAS DEL RADIOCLUB (" + nombreRadioclub() + ")"));
            poner.accept(titulo.apply("Diplomas de las actividades del radioclub"));   // igual que en lo mío: título y debajo su botón
            JButton rc = new JButton("Generar Buscador de una actividad del radioclub…");
            rc.addActionListener(ev -> generarIframeDiplomas(rc, true));
            poner.accept(fila.apply(new JComponent[]{rc}));
            poner.accept(nota.apply("Se guardan donde lo ha configurado el ordenador del radioclub: aquí no hay que poner ninguna carpeta."));
        }
        EstiloB26.agrupar(p);
        JOptionPane.showMessageDialog(app, p, soloCopia ? "Copia de seguridad" : "Subir Diplomas", JOptionPane.PLAIN_MESSAGE);
    }

    void generarIframeDiplomas(Component padre, boolean delRadioclub) {
        String op = LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual;
        String claveRaizLocal = delRadioclub ? "RC_CARPETA_DIPLOMAS" : "OP_CARPETA_DIPLOMAS_" + op;
        String claveDrive = delRadioclub ? "RC_DRIVE_RAIZ" : "OP_DRIVE_RAIZ_" + op;
        String cuenta = CuentaBitacora.cuentaB26DeOperador(LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual);
        if (cuenta.isEmpty()) {
            JOptionPane.showMessageDialog(padre, "Para crear el buscador hace falta una cuenta de Bitácora 26\n(Mi Estación → Operador).",
                    "Generador de Buscador de Diplomas", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JComboBox<String> cbAct = new JComboBox<>();
        Map<String, String> subDe = new HashMap<>();
        try (java.sql.Connection c = LibroGuardiaUI.DatabaseManager.conectar();
             java.sql.PreparedStatement ps = c.prepareStatement("SELECT numeral, nombre, COALESCE(uuid,'') FROM actividades WHERE COALESCE(radioclub,0) = ? AND numeral > 0 ORDER BY numeral")) {
            ps.setInt(1, delRadioclub ? 1 : 0);
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (!actividadVisible(delRadioclub ? 1 : 0, rs.getString(3))) continue;
                    String t = rs.getInt(1) + " - " + app.nombreVisibleDeActividad(rs.getString(2));
                    cbAct.addItem(t);
                    subDe.put(t, GeneradorDiplomaUI.subcarpetaWeb(rs.getString(2)));
                }
            }
        } catch (Exception ignored) { }
        if (!delRadioclub && LibroGuardiaUI.ConfigApp.get(claveRaizLocal, "").isEmpty() && !dipOpEnFtp(op)
                && LibroGuardiaUI.ConfigApp.get("OP_DIP_WEB_" + op, "").isEmpty()) {
            JOptionPane.showMessageDialog(padre, "Elige primero la carpeta de los diplomas (botón «Elegir carpeta…»).", "Generador de Buscador de Diplomas", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (cbAct.getItemCount() == 0) {
            JOptionPane.showMessageDialog(padre, "No hay ninguna actividad.", "Generador de Buscador de Diplomas", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JTextField txtEnlace = new JTextField(40), txtTitulo = new JTextField(40), txtAlto = new JTextField("420", 5);
        JComboBox<String> cbTema = new JComboBox<>(new String[]{"Automático", "Claro", "Oscuro"});
        Runnable ponerTitulo = () -> {
            String a = String.valueOf(cbAct.getSelectedItem()).replaceAll("^\\s*\\d+\\s*-\\s*", "");
            txtTitulo.setText("Descarga tu diploma · " + a);
        };
        txtEnlace.setText(LibroGuardiaUI.ConfigApp.get(claveDrive, ""));
        // 2.38: si el radioclub no tiene aún el enlace de Drive y su FTP lo trae (drive.txt en «diplomas», lo deja el servidor
        // de bitacora26.es que copia los diplomas a Drive), se pone solo. Es el enlace público de solo lectura.
        if (delRadioclub && txtEnlace.getText().isBlank() && !LibroGuardiaUI.ConfigApp.get("RC_FTP_SERVIDOR", "").isBlank()) {
            new Thread(() -> {
                String e = "";
                try (LibroGuardiaUI.FtpSimple f = abrirFtpDiplomas("")) {
                    if (f.archivos().containsKey("drive.txt")) e = new String(f.bajar("drive.txt", 0), java.nio.charset.StandardCharsets.UTF_8).trim();
                } catch (Exception ignored) { }
                if (!e.matches("https://drive\\.google\\.com/[^\\s]{10,300}")) return;
                String enl = e;
                SwingUtilities.invokeLater(() -> { if (txtEnlace.getText().isBlank()) txtEnlace.setText(enl); });
            }, "EnlaceDriveRC").start();
        }
        String raizLocal = LibroGuardiaUI.ConfigApp.get(claveRaizLocal, "");
        String nombreRaiz = raizLocal.isEmpty() ? "la carpeta de actividades" : "«" + new File(raizLocal).getName() + "»";
        cbAct.addActionListener(e -> ponerTitulo.run());
        ponerTitulo.run();
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        // ¿Dónde están los diplomas? Google Drive, el FTP o una dirección web. El buscador es siempre el de bitacora26.es
        String pre = delRadioclub ? "RC_" : "OP_";
        String suf = delRadioclub ? "" : "_" + op;
        String[] ftpO = delRadioclub
                ? new String[]{LibroGuardiaUI.ConfigApp.get("RC_FTP_SERVIDOR", ""), LibroGuardiaUI.ConfigApp.get("RC_FTP_PUERTO", "21"), LibroGuardiaUI.ConfigApp.get("RC_FTP_USUARIO", ""),
                        LibroGuardiaUI.ConfigApp.get("RC_FTP_CLAVE", ""), LibroGuardiaUI.ConfigApp.get("RC_FTP_CARPETA", ""), LibroGuardiaUI.ConfigApp.get("RC_FTP_SEGURO", "0")}
                : new String[]{LibroGuardiaUI.ConfigApp.get("OP_FTP_SERVIDOR_" + op, ""), LibroGuardiaUI.ConfigApp.get("OP_FTP_PUERTO_" + op, "21"), LibroGuardiaUI.ConfigApp.get("OP_FTP_USUARIO_" + op, ""),
                        LibroGuardiaUI.ConfigApp.get("OP_FTP_CLAVE_" + op, ""), LibroGuardiaUI.ConfigApp.get("OP_FTP_CARPETA_" + op, ""), LibroGuardiaUI.ConfigApp.get("OP_FTP_SEGURO_" + op, "0")};
        JComboBox<String> cbOrigen = new JComboBox<>(new String[]{"Google Drive", delRadioclub ? "Servidor FTP del radioclub" : "Mi servidor FTP", "Dirección web"});
        String origenGuardado = LibroGuardiaUI.ConfigApp.get(pre + "DIP_ORIGEN" + suf, "");
        boolean ftpPorDefecto = delRadioclub ? (dipEnFtp() && !dipEnDrive()) : (dipOpEnFtp(op) && !dipOpEnDrive(op));
        cbOrigen.setSelectedIndex("FTP".equals(origenGuardado) ? 1 : "WEB".equals(origenGuardado) ? 2 : "DRIVE".equals(origenGuardado) ? 0 : ftpPorDefecto ? 1 : 0);
        JLabel lblFtpO = new JLabel(ftpO[0].isBlank() ? "(sin configurar: ponlo en «Datos del FTP…»)"
                : (("1".equals(ftpO[5]) ? "ftps://" : "ftp://") + (delRadioclub && !esOrdenadorRadioclub() && !soySuperRC() ? "" : ftpO[2] + "@") + ftpO[0]
                        + (ftpO[4].isBlank() ? "" : "/" + ftpO[4].replaceFirst("^/+", "")) + "/diplomas"));
        JTextField txtWeb = new JTextField(LibroGuardiaUI.ConfigApp.get(pre + "DIP_WEB" + suf, ""), 40);
        txtWeb.putClientProperty("JTextField.placeholderText", "https://miradioclub.es/diplomas");
        CardLayout cartasO = new CardLayout();
        JPanel dondeO = new JPanel(cartasO);
        dondeO.add(txtEnlace, "0");
        dondeO.add(lblFtpO, "1");
        dondeO.add(txtWeb, "2");
        JLabel lblDondeO = new JLabel();
        Runnable verOrigen = () -> {
            int i = cbOrigen.getSelectedIndex();
            cartasO.show(dondeO, String.valueOf(i));
            lblDondeO.setText(i == 0 ? "Enlace de " + nombreRaiz + " en Drive:" : i == 1 ? "Carpeta de los diplomas:" : "Dirección web de la carpeta:");
        };
        cbOrigen.addActionListener(e -> verOrigen.run());
        verOrigen.run();
        // Origen elegido, en JSON para el servidor (sin la subcarpeta: la pone el servidor con la de la actividad)
        java.util.function.Supplier<String> jsonOrigen = () -> {
            int i = cbOrigen.getSelectedIndex();
            if (i == 1) return "\"tipo\":\"FTP\",\"ftp\":{\"h\":\"" + app.jsonTexto(ftpO[0].trim()) + "\",\"p\":\"" + app.jsonTexto(ftpO[1].trim()) + "\",\"u\":\""
                    + app.jsonTexto(ftpO[2].trim()) + "\",\"c\":\"" + app.jsonTexto(ftpO[3]) + "\",\"d\":\"" + app.jsonTexto(ftpO[4].trim()) + "\",\"s\":\"" + app.jsonTexto(ftpO[5]) + "\"},";
            if (i == 2) return "\"tipo\":\"WEB\",\"url\":\"" + app.jsonTexto(txtWeb.getText().trim()) + "\",";
            return "";
        };
        JButton bProbar = new JButton("Probar desde internet");
        bProbar.setToolTipText("El servidor de Bitácora 26 intenta leer los diplomas de esta actividad, igual que hará el buscador");
        bProbar.addActionListener(ev -> {
            if (cbOrigen.getSelectedIndex() == 0) { JOptionPane.showMessageDialog(bProbar, "Con Google Drive se prueba al pulsar Aceptar.", "Probar", JOptionPane.INFORMATION_MESSAGE); return; }
            String subP = subDe.getOrDefault(String.valueOf(cbAct.getSelectedItem()), "");
            bProbar.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            String[] rp = app.cuentaB26.firmadoB26(cuenta, "diplomas_probar", "{" + jsonOrigen.get() + "\"subcarpeta\":\"" + app.jsonTexto(subP) + "\"}");
            bProbar.setCursor(Cursor.getDefaultCursor());
            if ("200".equals(rp[0])) {
                String n = LibroGuardiaUI.campoJson(rp[1], "pdfs");
                JOptionPane.showMessageDialog(bProbar, "✅ Funciona: el buscador de Bitácora 26 ve tus diplomas" + (n.isEmpty() ? "." : " (" + n + " en esta actividad)."),
                        "Probar desde internet", JOptionPane.INFORMATION_MESSAGE);
            } else {
                JOptionPane.showMessageDialog(bProbar, "❌ " + CuentaBitacora.errorJson(rp), "Probar desde internet", JOptionPane.WARNING_MESSAGE);
            }
        });
        JPanel filaOrigen = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filaOrigen.add(cbOrigen);
        filaOrigen.add(bProbar);
        Object[][] filas = {{"Actividad:", cbAct}, {"Los diplomas están en:", filaOrigen}, {lblDondeO, dondeO}, {"Título:", txtTitulo}};   // el buscador está siempre en bitacora26.es
        for (int i = 0; i < filas.length; i++) {
            g.gridy = i; g.gridx = 0; g.weightx = 0; p.add(filas[i][0] instanceof JLabel jl ? jl : new JLabel((String) filas[i][0]), g);
            g.gridx = 1; g.weightx = 1; p.add((Component) filas[i][1], g);
        }
        g.gridy = filas.length; g.gridx = 0; g.gridwidth = 2;
        JLabel nota = new JLabel("<html><span style='color:#9fb0c9'>Solo hace falta <b>una vez</b>: el enlace de la carpeta de actividades entera (" + nombreRaiz + "), no el de cada actividad.<br>"
                + "<b style='color:#ffb733'>El enlace hay que copiarlo desde la web de Google Drive (drive.google.com)</b>, no desde la carpeta del ordenador.<br>"
                + "En drive.google.com: botón derecho en " + nombreRaiz + " → Compartir → «Cualquiera con el enlace» → Copiar enlace.<br>"
                + "Al elegir la actividad se usa su subcarpeta. Los diplomas se descargan de vuestro Drive: no se guardan en bitacora26.es.</span><br><br>"
                + "<b>Aviso:</b> el buscador lleva el aviso «Hecho con Bitácora 26». Según la licencia y las condiciones de uso de Bitácora 26,<br>"
                + "es obligatorio mantenerlo visible: no se puede quitar, tapar ni ocultar.</html>");
        p.add(nota, g);
        JLabel guia = new JLabel("<html><u>¿Dudas? Abre la guía paso a paso con imágenes</u></html>");
        guia.setForeground(new Color(111, 168, 255));
        guia.setFont(guia.getFont().deriveFont(Font.BOLD));
        guia.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        guia.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                try { Desktop.getDesktop().browse(new java.net.URI("https://bitacora26.es/guia.html#buscador-diplomas")); } catch (Exception ignored) { }
            }
        });
        g.gridy = filas.length + 1;
        p.add(guia, g);
        if (JOptionPane.showConfirmDialog(padre, p, "Generador de Buscador de Diplomas", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        LibroGuardiaUI.ConfigApp.put(claveDrive, txtEnlace.getText().trim());
        LibroGuardiaUI.ConfigApp.put(pre + "DIP_ORIGEN" + suf, cbOrigen.getSelectedIndex() == 1 ? "FTP" : cbOrigen.getSelectedIndex() == 2 ? "WEB" : "DRIVE");
        LibroGuardiaUI.ConfigApp.put(pre + "DIP_WEB" + suf, txtWeb.getText().trim());
        if (delRadioclub) sincronizarPronto();   // el enlace de Drive del radioclub llega a todos los socios
        // La subcarpeta de la actividad (donde se copian sus diplomas al crearlos)
        String sub = subDe.getOrDefault(String.valueOf(cbAct.getSelectedItem()), "");
        String[] r = app.cuentaB26.firmadoB26(cuenta, "diplomas_web", "{" + jsonOrigen.get() + "\"carpeta\":\"" + app.jsonTexto(txtEnlace.getText().trim()) + "\",\"titulo\":\""
                + app.jsonTexto(txtTitulo.getText().trim()) + "\",\"actividad\":\"" + app.jsonTexto(String.valueOf(cbAct.getSelectedItem())) + "\",\"subcarpeta\":\"" + app.jsonTexto(sub) + "\"}");
        if (!"200".equals(r[0])) {
            JOptionPane.showMessageDialog(padre, "No se ha podido crear el buscador: " + CuentaBitacora.errorJson(r), "Generador de Buscador de Diplomas", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String token = LibroGuardiaUI.campoJson(r[1], "token");
        int alto;
        try { alto = Math.max(250, Math.min(2000, Integer.parseInt(txtAlto.getText().trim()))); } catch (Exception e) { alto = 420; }
        String tema = cbTema.getSelectedIndex() == 1 ? "&tema=claro" : cbTema.getSelectedIndex() == 2 ? "&tema=oscuro" : "";
        String codigo = "<iframe src=\"https://bitacora26.es/diplomas.html?c=" + token + tema + "\"\n  width=\"100%\" height=\"" + alto
                + "\" style=\"border:0\" title=\"Buscador de diplomas · Bitácora 26\"></iframe>";
        String enlace = "https://bitacora26.es/?c=" + token;   // la portada de Bitácora 26, con «Buscar diploma» arriba
        java.util.regex.Matcher mp = java.util.regex.Pattern.compile("\"pdfs\"\\s*:\\s*(\\d+)").matcher(r[1]);
        String cuantos = mp.find() ? mp.group(1) : "?";
        JPanel q = new JPanel(new BorderLayout(4, 8));
        q.add(new JLabel("<html>Buscador creado (" + cuantos + " diplomas en la carpeta). La gente buscará su diploma en Bitácora 26.<br><br>"
                + "Pon este enlace en un botón o texto de tu web, QRZ.com, redes…:</html>"), BorderLayout.NORTH);
        JTextField txtEnlaceWeb = new JTextField(enlace, 45);
        txtEnlaceWeb.setEditable(false);
        txtEnlaceWeb.addFocusListener(new FocusAdapter() { @Override public void focusGained(FocusEvent e) { txtEnlaceWeb.selectAll(); } });
        JButton copiar = new JButton("Copiar enlace");
        copiar.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(enlace), null);
            copiar.setText("✓ Copiado");
        });
        JPanel filaEnlace = new JPanel(new BorderLayout(6, 0));
        filaEnlace.add(txtEnlaceWeb, BorderLayout.CENTER);
        filaEnlace.add(copiar, BorderLayout.EAST);
        q.add(filaEnlace, BorderLayout.CENTER);
        q.add(new JLabel("<html><b>Recuerda:</b> el aviso «Hecho con Bitácora 26» tiene que quedar visible (licencia y condiciones de uso de Bitácora 26).</html>"), BorderLayout.SOUTH);
        // Opción del iframe (código para meter el buscador dentro de otra web): hecha, pero oculta de momento
        if (MOSTRAR_CODIGO_IFRAME) {
            JTextArea ta = new JTextArea(codigo, 3, 60);
            ta.setEditable(false);
            ta.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            JButton copiarCodigo = new JButton("Copiar código (iframe)");
            copiarCodigo.addActionListener(e -> {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(codigo), null);
                copiarCodigo.setText("✓ Copiado");
            });
            JPanel pIframe = new JPanel(new BorderLayout(4, 4));
            pIframe.add(new JScrollPane(ta), BorderLayout.CENTER);
            pIframe.add(copiarCodigo, BorderLayout.EAST);
            JPanel todo = new JPanel(new BorderLayout(4, 10));
            todo.add(q, BorderLayout.NORTH);
            todo.add(pIframe, BorderLayout.CENTER);
            q = todo;
        }
        JOptionPane.showMessageDialog(padre, q, "Buscador de diplomas", JOptionPane.INFORMATION_MESSAGE);
    }

    private java.util.SortedMap<String, String> invitacionElegida;

    /** Aún no hay radioclub en este ordenador (ni creado aquí ni unido con clave). */
    boolean hayQueCrearRadioclub() {
        return LibroGuardiaUI.ConfigApp.get("RADIOCLUB_NOMBRE", "").trim().isEmpty()
                && LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", "").isEmpty() && !syncActivo();
    }

    /** Ventana para crear el radioclub: sus datos, «Crear Radioclub» y, para los socios, «Soy socio de un radioclub». */
    private int dialogoCrearRadioclub(JPanel datos, JTextField txtNombre,
                                      java.util.function.BiConsumer<java.util.SortedMap<String, String>, Boolean> usarInvitacion) {
        JDialog d = new JDialog(app, "Radioclub", Dialog.ModalityType.APPLICATION_MODAL);
        final int[] r = {JOptionPane.CANCEL_OPTION};
        JLabel intro = new JLabel("<html><b>Todavía no perteneces a ningún radioclub.</b><br>"
                + "Si eres <b>socio</b> de un radioclub, no tienes que hacer nada: tu radioclub te añadirá por tu indicativo.<br>"
                + "Si quieres <b>crear</b> el radioclub en este ordenador, rellena sus datos y pulsa «Crear Radioclub».</html>");
        intro.setBorder(BorderFactory.createEmptyBorder(10, 12, 6, 12));
        JButton bCrear = new JButton("Crear Radioclub"), bClave = new JButton("Soy socio de un radioclub…"), bCancelar = new JButton("Cancelar");
        bCrear.setFont(bCrear.getFont().deriveFont(Font.BOLD));
        bCrear.setBackground(app.TEMA_AMBAR);
        bCrear.setForeground(new Color(27, 20, 4));
        bCrear.addActionListener(e -> {
            if (txtNombre.getText().trim().isEmpty()) {
                JOptionPane.showMessageDialog(d, "Escribe primero el nombre del radioclub.", "Crear Radioclub", JOptionPane.WARNING_MESSAGE);
                return;
            }
            if (JOptionPane.showConfirmDialog(d, "Al crear el radioclub, ESTE ordenador pasará a ser el ordenador del radioclub:\n"
                            + "el que guarda los datos y añade o quita socios.\n\n"
                            + "Hazlo en el ordenador que vaya a llevar el radioclub.\n\n¿Crear el radioclub en este ordenador?",
                    "Crear Radioclub", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
            r[0] = JOptionPane.OK_OPTION;
            d.dispose();
        });
        bClave.setEnabled(usarInvitacion != null);
        bClave.addActionListener(e -> {
            java.util.SortedMap<String, String> inv = app.cuentaB26.hayCuenta() ? claveRCDesdeMiCuenta(d) : null;   // el acceso que el radioclub ha dejado en su cuenta
            if (inv == null) inv = unirseConClaveOExplicar(d);   // sin cuenta o sin servidor: con la clave de invitación
            if (inv == null) return;
            invitacionElegida = inv;
            r[0] = 2;
            d.dispose();
        });
        bCancelar.addActionListener(e -> d.dispose());
        JPanel bot = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        // (sin «Soy socio de un radioclub»: el socio no hace nada, su radioclub le añade y se une solo)
        bot.add(bCrear);
        bot.add(bCancelar);
        JPanel todo = new JPanel(new BorderLayout());
        todo.add(intro, BorderLayout.NORTH);
        todo.add(datos, BorderLayout.CENTER);
        todo.add(bot, BorderLayout.SOUTH);
        d.setContentPane(todo);
        d.pack();
        d.setLocationRelativeTo(app);
        d.setVisible(true);
        return r[0];
    }

    void abrirDialogoConfigRadioclub() {
        boolean crear = hayQueCrearRadioclub();
        configurarRadioclubInterno();
        // Recién creado: se vuelve a abrir, ya con la pestaña «Gestión de …» para configurar el resto
        // (solo en el PC que ha creado el radioclub; un socio que se acaba de unir no tiene nada más que configurar)
        if (crear && !LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", "").isEmpty() && esOrdenadorRadioclub()) SwingUtilities.invokeLater(this::abrirDialogoConfigRadioclub);
    }

    private void configurarRadioclubInterno() {
        // Compartiendo, los datos del radioclub solo se cambian en el ordenador del radioclub (en los demás se ven, sin poder cambiarlos)
        boolean puedeCambiarRC = app.cbSelectorActividad == null || tengoPermiso("DATOS");
        String[] clavesRC = {"RADIOCLUB_NOMBRE", "RADIOCLUB_IND_CB", "RADIOCLUB_IND_HF", "RADIOCLUB_IND_ESP", "RADIOCLUB_QTH", "RADIOCLUB_GRID", "RADIOCLUB_WEB"};
        StringBuilder antesRC = new StringBuilder();
        for (String k : clavesRC) antesRC.append(k).append('=').append(LibroGuardiaUI.ConfigApp.get(k, "")).append(SEP_REG);
        JTextField txtNombreRC = new JTextField(LibroGuardiaUI.ConfigApp.get("RADIOCLUB_NOMBRE", ""), 20);
        JTextField txtCB = new JTextField(LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_CB", ""), 12);
        JTextField txtHF = new JTextField(LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_HF", ""), 12);
        JTextField txtEsp = new JTextField(LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_ESP", ""), 12);
        JTextField txtQthRC = new JTextField(LibroGuardiaUI.ConfigApp.get("RADIOCLUB_QTH", ""), 20);
        JTextField txtGridRC = new JTextField(LibroGuardiaUI.ConfigApp.get("RADIOCLUB_GRID", ""), 8);
        JTextField txtWebRC = new JTextField(LibroGuardiaUI.ConfigApp.get("RADIOCLUB_WEB", ""), 20);   // la web va tal cual (sin mayúsculas)
        txtWebRC.setToolTipText("Página web del radioclub. Pinchando en el logo, el nombre o los indicativos del radioclub se abre");
        app.aplicarFiltroMayusculas(txtNombreRC);
        app.aplicarFiltroMayusculas(txtCB);
        app.aplicarFiltroMayusculas(txtHF);
        app.aplicarFiltroMayusculas(txtEsp);
        app.aplicarFiltroMayusculas(txtQthRC);
        app.aplicarFiltroMayusculas(txtGridRC);

        JPanel panel = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        String[] etiquetas = {"Nombre del radioclub:", "Indicativo CB:", "Indicativo HF:", "Indicativo especial:", "QTH:", "Grid:", "Página web:"};
        JTextField[] campos = {txtNombreRC, txtCB, txtHF, txtEsp, txtQthRC, txtGridRC, txtWebRC};
        for (int i = 0; i < etiquetas.length; i++) {
            gbc.gridy = i;
            gbc.gridx = 0;
            panel.add(new JLabel(etiquetas[i]), gbc);
            gbc.gridx = 1;
            panel.add(campos[i], gbc);
        }
        // Grid del radioclub: también se puede elegir pinchando en el mapa
        JButton btnMapaGridRC = new JButton("Elegir en el mapa…");
        btnMapaGridRC.setToolTipText("Abre un mapa con la cuadrícula de locators: pincha en el QTH del radioclub");
        btnMapaGridRC.addActionListener(e -> {
            String elegido = app.elegirGridEnMapa(panel, txtGridRC.getText().trim(), txtQthRC.getText().trim());
            if (elegido != null) txtGridRC.setText(elegido);
        });
        gbc.gridy = 5;
        gbc.gridx = 2;
        gbc.fill = GridBagConstraints.NONE;
        panel.add(btnMapaGridRC, gbc);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        // Logo del radioclub: se elige una imagen y se guarda una copia en Documentos\\Libro de Guardia
        final File[] logoElegido = {null};
        final boolean[] quitarLogo = {false};
        JLabel vistaLogo = new JLabel();
        vistaLogo.setPreferredSize(new Dimension(60, 60));
        vistaLogo.setHorizontalAlignment(SwingConstants.CENTER);
        vistaLogo.setBorder(BorderFactory.createLineBorder(Color.GRAY));
        java.util.function.Consumer<File> verLogo = f -> {
            vistaLogo.setIcon(null);
            vistaLogo.setText(f == null ? "sin logo" : "");
            if (f == null) return;
            try {
                BufferedImage img = ImageIO.read(f);
                if (img == null) { vistaLogo.setText("?"); return; }
                double e = Math.min(56.0 / img.getWidth(), 56.0 / img.getHeight());
                vistaLogo.setIcon(new ImageIcon(img.getScaledInstance(
                        Math.max(1, (int) (img.getWidth() * e)), Math.max(1, (int) (img.getHeight() * e)), Image.SCALE_SMOOTH)));
            } catch (Exception ex) {
                vistaLogo.setText("?");
            }
        };
        verLogo.accept(ficheroLogoRadioclub().isFile() ? ficheroLogoRadioclub() : null);
        vistaLogo.setFont(vistaLogo.getFont().deriveFont(10f));
        JButton btnElegirLogo = new JButton("Elegir imagen...");
        JButton btnQuitarLogo = new JButton("Quitar");
        btnElegirLogo.addActionListener(ev -> {
            JFileChooser fc = new JFileChooser();
            fc.setDialogTitle("Elige el logo del radioclub");
            fc.setFileFilter(new FileNameExtensionFilter("Imágenes PNG o JPG (*.png, *.jpg)", "png", "jpg", "jpeg"));
            fc.setAcceptAllFileFilterUsed(false);
            if (fc.showOpenDialog(btnElegirLogo) == JFileChooser.APPROVE_OPTION) {
                File elegido = fc.getSelectedFile();
                String motivo = comprobarLogoRadioclub(elegido);
                if (motivo != null) {
                    JOptionPane.showMessageDialog(btnElegirLogo,
                            "No se puede usar esta imagen como logo:\n\n" + motivo + "\n\n" + TEXTO_REQUISITOS_LOGO,
                            "Logo del radioclub", JOptionPane.WARNING_MESSAGE);
                    return;
                }
                logoElegido[0] = elegido;
                quitarLogo[0] = false;
                verLogo.accept(logoElegido[0]);
            }
        });
        btnQuitarLogo.addActionListener(ev -> {
            logoElegido[0] = null;
            quitarLogo[0] = true;
            verLogo.accept(null);
        });
        JPanel filaLogo = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filaLogo.add(vistaLogo);
        filaLogo.add(btnElegirLogo);
        filaLogo.add(btnQuitarLogo);
        gbc.gridy = etiquetas.length;
        gbc.gridx = 0;
        panel.add(new JLabel("Logo:"), gbc);
        gbc.gridx = 1;
        panel.add(filaLogo, gbc);

        gbc.gridy = etiquetas.length + 1;
        gbc.gridx = 1;
        JLabel notaLogo = new JLabel("<html>El logo debe ser <b>PNG o JPG</b>, como máximo <b>300 × 300 píxeles</b>.<br>"
                + "Con 72 ppp es suficiente. Mejor cuadrado (en PNG puede llevar fondo transparente).</html>");
        notaLogo.setFont(notaLogo.getFont().deriveFont(11f));
        notaLogo.setForeground(new Color(255, 120, 120));
        panel.add(notaLogo, gbc);

        gbc.gridy = etiquetas.length + 2;
        gbc.gridx = 0;
        gbc.gridwidth = 2;
        JLabel nota = new JLabel("<html>Rellena solo los indicativos que tenga el radioclub.<br>"
                + "Si los dejas todos vacíos, no podrás crear actividades del radioclub<br>"
                + "(en Nueva Actividad no saldrá la casilla del radioclub).</html>");
        nota.setForeground(new Color(150, 170, 200));
        panel.add(nota, gbc);

        // COMPARTIR con el radioclub: carpeta compartida (Google Drive, OneDrive, Dropbox...)
        if (!puedeCambiarRC) {
            for (JTextField t : campos) t.setEditable(false);
            btnMapaGridRC.setEnabled(false);
        }
        JCheckBox chkCompartir = new JCheckBox("Compartir con el radioclub", "1".equals(LibroGuardiaUI.ConfigApp.get("RC_SYNC_ACTIVO", "0")));
        JCheckBox chkEsRC = new JCheckBox("Este es el ordenador del radioclub (el que administra socios, cuotas y datos)", esOrdenadorRadioclub());
        chkEsRC.setEnabled(!esOrdenadorRadioclub() && LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", "").isEmpty());   // el PC Radioclub es fijo
        JTextField txtCarpeta = new JTextField(syncPorFtp() ? carpetaDriveRadioclub() : LibroGuardiaUI.ConfigApp.get("RC_SYNC_CARPETA", ""), 24);
        final String carpetaDriveAntes = txtCarpeta.getText().trim();
        JButton btnCarpeta = new JButton("Elegir carpeta…");
        btnCarpeta.addActionListener(ev -> {
            JFileChooser fc = new JFileChooser(txtCarpeta.getText().isEmpty() ? null : new File(txtCarpeta.getText()));
            fc.setDialogTitle("Carpeta compartida del radioclub (Google Drive)");
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (fc.showOpenDialog(btnCarpeta) == JFileChooser.APPROVE_OPTION) txtCarpeta.setText(fc.getSelectedFile().getAbsolutePath());
        });
        JPanel filaDisco = new JPanel(new BorderLayout(6, 0));
        filaDisco.add(txtCarpeta, BorderLayout.CENTER);
        filaDisco.add(btnCarpeta, BorderLayout.EAST);
        // ...o un servidor FTP
        String[] ftpDatos = {LibroGuardiaUI.ConfigApp.get("RC_FTP_SERVIDOR", ""), LibroGuardiaUI.ConfigApp.get("RC_FTP_PUERTO", "21"), LibroGuardiaUI.ConfigApp.get("RC_FTP_USUARIO", ""),
                LibroGuardiaUI.ConfigApp.get("RC_FTP_CLAVE", ""), LibroGuardiaUI.ConfigApp.get("RC_FTP_CARPETA", ""), LibroGuardiaUI.ConfigApp.get("RC_FTP_SEGURO", "0")};
        JLabel lblFtp = new JLabel();
        Runnable pintarFtp = () -> lblFtp.setText(ftpDatos[0].isBlank() ? "(sin configurar)"
                : (("1".equals(ftpDatos[5]) ? "ftps://" : "ftp://") + ftpDatos[2] + "@" + ftpDatos[0] + (ftpDatos[4].isBlank() ? "" : "/" + ftpDatos[4].replaceFirst("^/+", ""))));
        pintarFtp.run();
        JButton btnFtp = new JButton("Datos del FTP…");
        if (syncActivo() && !esOrdenadorRadioclub() && !soySuperRC()) {
            // Un socio nunca ve los datos del FTP del radioclub (van dentro de su clave de invitación)
            lblFtp.setText(ftpDatos[0].isBlank() ? "(sin configurar)" : "configurado por el radioclub");
            btnFtp.setVisible(false);
        }
        btnFtp.addActionListener(ev -> {
            String[] r = pedirDatosFtp(btnFtp, ftpDatos);
            if (r != null) { System.arraycopy(r, 0, ftpDatos, 0, r.length); pintarFtp.run(); }
        });
        JPanel filaFtp = new JPanel(new BorderLayout(6, 0));
        filaFtp.add(lblFtp, BorderLayout.CENTER);
        filaFtp.add(btnFtp, BorderLayout.EAST);
        CardLayout tarjetas = new CardLayout();
        JPanel donde = new JPanel(tarjetas);
        donde.add(filaDisco, "CARPETA");
        donde.add(filaFtp, "FTP");
        JComboBox<String> cbDonde = new JComboBox<>(new String[]{"Carpeta de Google Drive", "Servidor FTP"});
        cbDonde.setSelectedIndex(syncPorFtp() ? 1 : 0);
        cbDonde.addActionListener(ev -> tarjetas.show(donde, cbDonde.getSelectedIndex() == 1 ? "FTP" : "CARPETA"));
        tarjetas.show(donde, cbDonde.getSelectedIndex() == 1 ? "FTP" : "CARPETA");
        JPanel filaCarpeta = new JPanel(new BorderLayout(6, 0));
        filaCarpeta.add(cbDonde, BorderLayout.WEST);
        filaCarpeta.add(donde, BorderLayout.CENTER);
        // Dos pestañas: «Datos» (panel) y «Gestión de <radioclub>» (compartir, socios, contraseña…)
        // (la pestaña de gestión se monta más abajo, por apartados: Compartir · Socios · Ordenador del radioclub · Contraseña)
        JPanel pGestion = new JPanel();
        pGestion.setLayout(new BoxLayout(pGestion, BoxLayout.Y_AXIS));
        pGestion.setBorder(BorderFactory.createEmptyBorder(4, 16, 10, 16));
        panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        JLabel notaCompartir = new JLabel("<html>Se comparten el LOG Radioclub, sus actividades, los socios, estos datos y el logo. Cada socio cambia sus propios contactos.<br>"
                + "Lo demás (socios, cuotas, datos, contactos de otros…) lo cambia el PC Radioclub o quien tenga permiso (Socios del radioclub → Gestionar permisos).<br>"
                + "Quien no tiene permiso para las cuotas ve solo la suya. Funciona sin internet y se envía al volver a tenerlo.</html>");
        notaCompartir.setFont(notaCompartir.getFont().deriveFont(11f));
        notaCompartir.setForeground(new Color(150, 170, 200));
        // Clave de invitación (radioclub) / unirse con una clave (socios) y lista de ordenadores (radioclub)
        final String[] pubInvitacion = {null};
        final java.util.SortedMap<String, String>[] invitacion = new java.util.SortedMap[]{null};
        final java.util.function.BiConsumer<java.util.SortedMap<String, String>, Boolean>[] usarInvitacion = new java.util.function.BiConsumer[]{null};
        JPanel filaClave = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filaClave.setOpaque(false);
        JPanel filaSociosRC = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filaSociosRC.setOpaque(false);
        JPanel filaOrdenadorRC = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filaOrdenadorRC.setOpaque(false);
        {   // Socios y cuotas (antes en el menú Mi Estación): quien tiene permiso los gestiona; los demás solo los ven (y su propia cuota)
            boolean gestionaSocios = syncActivo() && (tengoPermiso("SOCIOS") || tengoPermiso("CUOTAS"));
            if (gestionaSocios || (syncActivo() && radioclubConfigurado())) {
                JButton bSociosCuotas = new JButton((gestionaSocios ? "Gestión de " : "Socios de ") + nombreRadioclub() + "…");
                bSociosCuotas.setToolTipText("Lista de socios y cuotas");
                bSociosCuotas.addActionListener(ev -> abrirGestionSocios());
                filaSociosRC.add(bSociosCuotas);
            }
        }
        if (!esOrdenadorRadioclub() && soySuperRC()) {
            // Super Admin: si el ordenador del radioclub se estropea, este puede pasar a serlo
            JButton bQuedar = new JButton("Hacer este el ordenador del radioclub…");
            bQuedar.addActionListener(ev -> {
                if (JOptionPane.showConfirmDialog(panel, "¿Convertir ESTE ordenador en el del radioclub?\n\n"
                                + "Hazlo solo si el ordenador del radioclub se ha estropeado o ya no se va a usar.\n"
                                + "El anterior pasará a ser uno más.", "Ordenador del radioclub", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE)
                        != JOptionPane.YES_OPTION) return;
                String prueba = pedirClaveRadioclub(panel, "hacer este el ordenador del radioclub");
                if (prueba == null) return;
                try {
                    String error = cederRadioclub(java.util.Base64.getEncoder().encodeToString(llaveDispositivo().getPublic().getEncoded()), prueba);
                    JOptionPane.showMessageDialog(panel, error == null ? "Hecho: este es ahora el ordenador del radioclub.\nCierra Configurar Radioclub con \"Cancelar\" y vuelve a abrirlo."
                            : "No se ha podido: " + error, "Ordenador del radioclub", error == null ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.ERROR_MESSAGE);
                    if (error == null) registrarCambio("Pasó a ser el ordenador del radioclub", "", "");
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(panel, "No se ha podido: " + ex.getMessage(), "Ordenador del radioclub", JOptionPane.ERROR_MESSAGE);
                }
            });
            filaOrdenadorRC.add(bQuedar);
        }
        if (syncActivo()) {
            JButton bOrdenadores = new JButton("Socios del radioclub…");
            bOrdenadores.addActionListener(ev -> abrirOrdenadoresRadioclub(panel));
            filaSociosRC.add(bOrdenadores);
        }
        // En los ordenadores de los socios: con la clave no hace falta ver carpetas ni FTP
        final boolean[] porClave = {"1".equals(LibroGuardiaUI.ConfigApp.get("RC_SYNC_POR_CLAVE", "0")) && syncActivo() && !esOrdenadorRadioclub()};
        final boolean[] verAMano = {false};      // los detalles (carpeta, FTP...) solo si se pide "Configurar a mano…"
        final boolean[] dejarPulsado = {false};
        JLabel lblClaveInfo = new JLabel();
        lblClaveInfo.setFont(lblClaveInfo.getFont().deriveFont(Font.BOLD, 12f));
        JButton bAMano = new JButton("Configurar a mano…");
        bAMano.setToolTipText("Solo para el ordenador del radioclub");
        JButton bDejar = new JButton("Dejar de compartir");
        Runnable aplicarModo = () -> {
            boolean esRC = esOrdenadorRadioclub();
            boolean completo = esRC || verAMano[0];
            // «Compartir con el radioclub» (y dónde: carpeta o FTP) se ve siempre, aunque ya esté configurado:
            // si el FTP se cae o el radioclub cambia de carpeta, se cambia aquí
            chkCompartir.setVisible(false);   // ya no se ve: se comparte marcando FTP o Google Drive
            chkEsRC.setVisible(completo);
            notaCompartir.setVisible(completo);
            cbDonde.setVisible(false);        // en su lugar, las dos casillas
            filaCarpeta.setVisible(true);
            lblClaveInfo.setVisible(!esRC && !completo);
            if (chkCompartir.isSelected()) {
                lblClaveInfo.setForeground(app.cat.VERDE_ENCENDIDO);
                lblClaveInfo.setText("✓ Compartiendo con " + nombreRadioclub()
                        + (porClave[0] && cbDonde.getSelectedIndex() == 0 ? ": elige arriba la carpeta que te ha compartido el radioclub" : ""));
            } else if (dejarPulsado[0]) {
                lblClaveInfo.setForeground(app.TEMA_AMBAR);
                lblClaveInfo.setText("Al pulsar Aceptar se dejará de compartir con el radioclub");
            } else {
                lblClaveInfo.setForeground(app.TEMA_AMBAR);
                lblClaveInfo.setText("Para compartir con tu radioclub, el responsable te tiene que añadir como socio por tu indicativo; te unirás solo");
            }
            bAMano.setVisible(!esRC && !completo);
            bDejar.setVisible(!esRC && !completo && chkCompartir.isSelected());
            Window w = SwingUtilities.getWindowAncestor(panel);
            if (w != null) w.pack();
        };
        bAMano.addActionListener(ev -> { verAMano[0] = true; aplicarModo.run(); });
        bDejar.addActionListener(ev -> { chkCompartir.setSelected(false); pubInvitacion[0] = null; dejarPulsado[0] = true; aplicarModo.run(); });
        if (!esOrdenadorRadioclub()) {
            JButton bUnirme = new JButton("Soy socio de un radioclub…");
            bUnirme.setToolTipText("Comprueba si tu radioclub ya te ha añadido como socio");
            bUnirme.setVisible(false);   // el socio no hace nada: su radioclub le añade y se une solo
            usarInvitacion[0] = (inv, avisar) -> {
                pubInvitacion[0] = inv.get("pub");
                invitacion[0] = inv;
                // Los datos del radioclub vienen en la clave: se rellenan los que estén vacíos
                JTextField[] camposRC = {txtNombreRC, txtCB, txtHF, txtEsp, txtQthRC, txtGridRC, txtWebRC};
                String[] clavesCampos = {"RADIOCLUB_NOMBRE", "RADIOCLUB_IND_CB", "RADIOCLUB_IND_HF", "RADIOCLUB_IND_ESP", "RADIOCLUB_QTH", "RADIOCLUB_GRID", "RADIOCLUB_WEB"};
                for (int ci = 0; ci < camposRC.length; ci++) {
                    int k = java.util.Arrays.asList(CLAVES_RC_SYNC).indexOf(clavesCampos[ci]);
                    String v = k < 0 ? "" : inv.getOrDefault("r" + k, "");
                    if (camposRC[ci].getText().isBlank() && !v.isBlank()) camposRC[ci].setText(v);
                }
                chkCompartir.setSelected(true);
                chkEsRC.setSelected(false);
                porClave[0] = true;
                verAMano[0] = false;
                dejarPulsado[0] = false;
                if ("FTP".equals(inv.get("tipo"))) {
                    ftpDatos[0] = inv.getOrDefault("h", ""); ftpDatos[1] = inv.getOrDefault("p", "21"); ftpDatos[2] = inv.getOrDefault("u", "");
                    ftpDatos[3] = inv.getOrDefault("c", ""); ftpDatos[4] = inv.getOrDefault("d", ""); ftpDatos[5] = inv.getOrDefault("s", "0");
                    pintarFtp.run();
                    cbDonde.setSelectedIndex(1);
                    aplicarModo.run();
                    if (avisar) JOptionPane.showMessageDialog(panel, "Tu radioclub ya te ha añadido (" + inv.getOrDefault("n", "radioclub") + ").\n\nPulsa Aceptar para empezar a compartir.",
                            "Unirme al radioclub", JOptionPane.INFORMATION_MESSAGE);
                } else {
                    cbDonde.setSelectedIndex(0);
                    aplicarModo.run();
                    if (avisar) JOptionPane.showMessageDialog(panel, "Tu radioclub ya te ha añadido (" + inv.getOrDefault("n", "radioclub") + ").\n\n"
                                    + "El radioclub comparte con una carpeta de Google Drive: pulsa \"Elegir carpeta…\",\n"
                                    + "elige la carpeta que el radioclub te ha compartido y después pulsa Aceptar.",
                            "Unirme al radioclub", JOptionPane.INFORMATION_MESSAGE);
                }
            };
            bUnirme.addActionListener(ev -> {
                java.util.SortedMap<String, String> guardada = app.cuentaB26.hayCuenta() ? claveRCDesdeMiCuenta(panel) : null;
                if (guardada == null) guardada = unirseConClaveOExplicar(panel);   // sin cuenta o sin servidor: con la clave
                if (guardada != null) { LibroGuardiaUI.ConfigApp.put("RC_DEJADO_PUB", ""); usarInvitacion[0].accept(guardada, true); }
            });
            filaClave.add(bUnirme);
            filaClave.add(bDejar);
            filaClave.add(bAMano);
        }

        // Contraseña del radioclub (solo en el ordenador del radioclub): la piden los administradores para quedarse con él
        JPasswordField pfRc = new JPasswordField(12), pfRc2 = new JPasswordField(12);
        JPanel filaClaveRC = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filaClaveRC.setOpaque(false);
        boolean hayClaveRC = !LibroGuardiaUI.ConfigApp.get("RADIOCLUB_CLAVE_VER", "").isEmpty();
        filaClaveRC.add(new JLabel(hayClaveRC ? "Nueva contraseña:" : "Contraseña:"));
        filaClaveRC.add(pfRc);
        filaClaveRC.add(new JLabel("Repítela:"));
        filaClaveRC.add(pfRc2);
        JLabel notaClaveRC = new JLabel(hayClaveRC ? "(ya tiene; déjala vacía para no cambiarla)" : "(sin poner: los administradores no podrán quedarse con el ordenador del radioclub)");
        notaClaveRC.setFont(notaClaveRC.getFont().deriveFont(11f));
        notaClaveRC.setForeground(hayClaveRC ? new Color(150, 170, 200) : app.TEMA_AMBAR);
        JPanel zonaClaveRC = new JPanel();
        zonaClaveRC.setOpaque(false);
        zonaClaveRC.setLayout(new BoxLayout(zonaClaveRC, BoxLayout.Y_AXIS));
        // Como en la ficha del operador: si ya tiene contraseña, los campos solo salen al pulsar «Cambiar contraseña»
        JButton bCambiarClaveRC = new JButton("Cambiar contraseña");
        JPanel filaCambiarRC = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filaCambiarRC.setOpaque(false);
        filaCambiarRC.add(bCambiarClaveRC);
        notaClaveRC.setBorder(BorderFactory.createEmptyBorder(2, 6, 0, 0));
        for (JComponent x : new JComponent[]{filaCambiarRC, filaClaveRC, notaClaveRC}) { x.setAlignmentX(Component.LEFT_ALIGNMENT); zonaClaveRC.add(x); }
        filaCambiarRC.setVisible(hayClaveRC);
        filaClaveRC.setVisible(!hayClaveRC);
        notaClaveRC.setVisible(!hayClaveRC);
        if (hayClaveRC) notaClaveRC.setText("(déjala vacía para no cambiarla)");
        bCambiarClaveRC.addActionListener(ev -> {
            filaCambiarRC.setVisible(false);
            filaClaveRC.setVisible(true);
            notaClaveRC.setVisible(true);
            zonaClaveRC.setMaximumSize(new Dimension(Integer.MAX_VALUE, zonaClaveRC.getPreferredSize().height));
            zonaClaveRC.revalidate();
            Window w = SwingUtilities.getWindowAncestor(zonaClaveRC);
            if (w != null) w.pack();
            pfRc.requestFocusInWindow();
        });
        // ---- Pestaña de gestión, por apartados (cada uno con su título, uno debajo de otro)
        {
            java.util.function.Function<String, JLabel> tituloRC = t -> {
                JLabel l = new JLabel(t);
                l.setFont(l.getFont().deriveFont(Font.BOLD, 14f));
                l.setForeground(app.TEMA_AMBAR);
                l.setBorder(BorderFactory.createEmptyBorder(14, 0, 4, 0));
                l.putClientProperty(EstiloB26.TITULO, true);
                return l;
            };
            java.util.function.Consumer<JComponent> poner = comp -> {
                comp.setAlignmentX(Component.LEFT_ALIGNMENT);
                if (comp instanceof JPanel f && f.getLayout() instanceof FlowLayout) f.setMaximumSize(new Dimension(Integer.MAX_VALUE, f.getPreferredSize().height));
                pGestion.add(comp);
                pGestion.add(Box.createVerticalStrut(4));
            };
            // Un título que solo se ve si se ve lo que tiene debajo
            java.util.function.BiConsumer<JLabel, JComponent> seguir = (titulo, comp) -> {
                titulo.setVisible(comp.isVisible());
                comp.addComponentListener(new ComponentAdapter() {
                    @Override public void componentShown(ComponentEvent e) { titulo.setVisible(true); }
                    @Override public void componentHidden(ComponentEvent e) { titulo.setVisible(false); }
                });
            };
            // ---- Arriba: dónde se guarda todo (la carpeta de Drive y el FTP del radioclub)
            java.util.function.Function<JComponent, JPanel> sangria = c -> {
                JPanel p = new JPanel(new BorderLayout());
                p.setOpaque(false);
                p.setBorder(BorderFactory.createEmptyBorder(0, 22, 0, 0));
                p.add(c, BorderLayout.CENTER);
                p.setMaximumSize(new Dimension(760, c.getPreferredSize().height + 4));
                return p;
            };
            poner.accept(tituloRC.apply("Dónde se guarda todo"));
            JPanel filaDriveTodo = new JPanel(new BorderLayout(8, 0));
            filaDriveTodo.setOpaque(false);
            JLabel lDriveTodo = new JLabel("Google Drive:");
            lDriveTodo.setPreferredSize(new Dimension(95, lDriveTodo.getPreferredSize().height));
            filaDriveTodo.add(lDriveTodo, BorderLayout.WEST);
            filaDriveTodo.add(filaDisco, BorderLayout.CENTER);
            filaDisco.setVisible(true);   // antes iban en fichas (o Drive o FTP); ahora se ven las dos
            filaFtp.setVisible(true);
            poner.accept(sangria.apply(filaDriveTodo));
            JPanel filaFtpTodo = new JPanel(new BorderLayout(8, 0));
            filaFtpTodo.setOpaque(false);
            JLabel lFtpTodo = new JLabel("Servidor FTP:");
            lFtpTodo.setPreferredSize(lDriveTodo.getPreferredSize());
            filaFtpTodo.add(lFtpTodo, BorderLayout.WEST);
            filaFtpTodo.add(filaFtp, BorderLayout.CENTER);
            poner.accept(sangria.apply(filaFtpTodo));

            // ---- Bloque 1: datos del radioclub (LOG, actividades, socios, lista CB) por un solo sitio
            poner.accept(tituloRC.apply("1 · Datos del radioclub"));
            JPanel filaB1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            filaB1.setOpaque(false);
            // «Compartir con el radioclub por: ☐ Servidor FTP ☐ Google Drive» (uno de los dos; ninguno = no se comparte)
            JCheckBox chkPorFtp = new JCheckBox("Servidor FTP"), chkPorDrive = new JCheckBox("Google Drive");
            for (JCheckBox ch : new JCheckBox[]{chkPorFtp, chkPorDrive}) ch.setOpaque(false);
            boolean[] pintando = {false};
            Runnable pintarPor = () -> {
                pintando[0] = true;
                chkPorFtp.setSelected(chkCompartir.isSelected() && cbDonde.getSelectedIndex() == 1);
                chkPorDrive.setSelected(chkCompartir.isSelected() && cbDonde.getSelectedIndex() == 0);
                pintando[0] = false;
            };
            pintarPor.run();
            chkCompartir.addItemListener(ev -> pintarPor.run());
            cbDonde.addActionListener(ev -> pintarPor.run());
            java.util.function.BiConsumer<JCheckBox, Integer> alMarcar = (ch, indice) -> ch.addActionListener(ev -> {
                if (pintando[0]) return;
                if (ch.isSelected()) {
                    cbDonde.setSelectedIndex(indice);
                    if (!chkCompartir.isSelected()) chkCompartir.doClick();   // pide la cuenta si hace falta
                    dejarPulsado[0] = false;
                } else {
                    // Sin ninguna marcada: igual que «Dejar de compartir» (con su aviso)
                    chkCompartir.setSelected(false);
                    pubInvitacion[0] = null;
                    dejarPulsado[0] = true;
                }
                pintarPor.run();
                aplicarModo.run();
            });
            alMarcar.accept(chkPorFtp, 1);
            alMarcar.accept(chkPorDrive, 0);
            filaB1.add(new JLabel("Compartir con el radioclub por:"));
            filaB1.add(chkPorFtp);
            filaB1.add(chkPorDrive);
            filaB1.add(chkCompartir);
            filaB1.add(cbDonde);
            poner.accept(filaB1);
            JPanel filaInfo = new JPanel(new FlowLayout(FlowLayout.LEFT, 22, 2));
            filaInfo.setOpaque(false);
            filaInfo.add(lblClaveInfo);
            poner.accept(filaInfo);
            filaClave.setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 0));
            poner.accept(filaClave);
            notaCompartir.setBorder(BorderFactory.createEmptyBorder(4, 22, 0, 0));
            poner.accept(notaCompartir);

            // ---- Bloque 2: diplomas (diseño y fondo, PDF y buscador de la web)
            poner.accept(tituloRC.apply("2 · Diplomas"));
            JPanel filaDip = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            filaDip.setOpaque(false);
            filaDip.setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 0));
            JTextField txtDip = new JTextField(LibroGuardiaUI.ConfigApp.get("RC_CARPETA_DIPLOMAS", ""), 34);
            txtDip.setEditable(false);
            JButton bDip = new JButton("Elegir carpeta…");
            bDip.addActionListener(ev -> {
                JFileChooser fc = new JFileChooser(txtDip.getText().isEmpty() ? null : new File(txtDip.getText()));
                fc.setDialogTitle("Carpeta de los diplomas de las actividades (por ejemplo, en Google Drive)");
                fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
                if (fc.showOpenDialog(bDip) == JFileChooser.APPROVE_OPTION) {
                    txtDip.setText(fc.getSelectedFile().getAbsolutePath());
                    LibroGuardiaUI.ConfigApp.put("RC_CARPETA_DIPLOMAS", txtDip.getText());
                }
            });
            JButton bIframe = new JButton("Generar Buscador de Diplomas…");
            bIframe.addActionListener(ev -> generarIframeDiplomas(bIframe));
            filaDip.add(txtDip);
            filaDip.add(bDip);
            JPanel filaDipDonde = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            filaDipDonde.setOpaque(false);
            filaDipDonde.setBorder(BorderFactory.createEmptyBorder(4, 16, 0, 0));
            JLabel lDonde = new JLabel("Diseño de diplomas, fondo y PDF del radioclub en:");
            String vf = LibroGuardiaUI.ConfigApp.get("RC_DIP_FTP", "");
            JCheckBox chkDipFtp = new JCheckBox("Servidor FTP del radioclub", vf.isEmpty() ? syncPorFtp() : "1".equals(vf));
            JCheckBox chkDipDrive = new JCheckBox("Carpeta de Drive", !"0".equals(LibroGuardiaUI.ConfigApp.get("RC_DIP_DRIVE", "")));
            for (JCheckBox ch : new JCheckBox[]{chkDipFtp, chkDipDrive}) { ch.setOpaque(false); ch.setForeground(lDonde.getForeground()); }
            java.awt.event.ActionListener guardarDonde = ev -> {
                LibroGuardiaUI.ConfigApp.put("RC_DIP_FTP", chkDipFtp.isSelected() ? "1" : "0");
                LibroGuardiaUI.ConfigApp.put("RC_DIP_DRIVE", chkDipDrive.isSelected() ? "1" : "0");
                sincronizarPronto();   // llega a todos los socios
            };
            chkDipFtp.addActionListener(guardarDonde);
            chkDipDrive.addActionListener(guardarDonde);
            filaDipDonde.add(lDonde); filaDipDonde.add(chkDipFtp); filaDipDonde.add(chkDipDrive);
            JLabel notaDip = new JLabel("<html>Al crear un diploma de una actividad del radioclub, además de en su carpeta de siempre, se guarda una copia aquí (subcarpeta de la actividad).<br>"
                    + "<b>Importante:</b> instala antes <b>Google Drive para ordenador</b> y elige una carpeta <b>dentro de «Mi unidad»</b> (mejor con el indicativo del radioclub).<br>"
                    + "Si otros socios también generan diplomas, compárteles esa carpeta como Editor. Para el buscador de la web, compártela con «cualquiera con el enlace».<br>"
                    + "El enlace para el buscador se copia desde la web de Google Drive (drive.google.com), no desde la carpeta del ordenador.</html>");
            notaDip.setFont(notaDip.getFont().deriveFont(11f));
            notaDip.setForeground(new Color(150, 170, 200));
            notaDip.setBorder(BorderFactory.createEmptyBorder(4, 22, 0, 0));
            JLabel guiaDip = new JLabel("<html><u>¿Cómo se configura? Abre la guía paso a paso con imágenes</u></html>");
            guiaDip.setForeground(new Color(111, 168, 255));
            guiaDip.setFont(guiaDip.getFont().deriveFont(Font.BOLD, 11f));
            guiaDip.setBorder(BorderFactory.createEmptyBorder(4, 22, 0, 0));
            guiaDip.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            guiaDip.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                    try { Desktop.getDesktop().browse(new java.net.URI("https://bitacora26.es/guia.html#buscador-diplomas")); } catch (Exception ignored) { }
                }
            });
            lDonde.setText("Guardar en:");
            chkDipFtp.setText("Servidor FTP");
            chkDipDrive.setText("Google Drive");
            filaDipDonde.add(bIframe);
            poner.accept(filaDipDonde);
            // La carpeta de Drive de los diplomas ya no se elige aquí: es «Diplomas» dentro de la de Google Drive de arriba
            notaDip.setText("<html>Los diplomas de las actividades del radioclub se guardan en la carpeta <b>Diplomas</b> de la carpeta de Google Drive de arriba<br>"
                    + "(una subcarpeta por actividad) y/o en la carpeta <b>diplomas</b> del FTP. Para el buscador de la web, comparte la carpeta Diplomas<br>"
                    + "de Drive con «cualquiera con el enlace» (el enlace se copia desde drive.google.com, no desde la carpeta del ordenador).</html>");
            poner.accept(notaDip);
            poner.accept(guiaDip);

            // ---- Bloque 3: copia de seguridad del radioclub
            if (puedeCopiaSeguridad()) {
                poner.accept(tituloRC.apply("3 · Copia de seguridad del radioclub"));
                JPanel filaB3 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
                filaB3.setOpaque(false);
                filaB3.setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 0));
                JCheckBox chkCopiaFtp = new JCheckBox("Servidor FTP", "1".equals(LibroGuardiaUI.ConfigApp.get("RC_COPIA_FTP", "0")));
                JCheckBox chkCopiaDrive = new JCheckBox("Google Drive", "1".equals(LibroGuardiaUI.ConfigApp.get("RC_COPIA_DRIVE", "0")));
                for (JCheckBox ch : new JCheckBox[]{chkCopiaFtp, chkCopiaDrive}) {
                    ch.setOpaque(false);
                    ch.addActionListener(ev -> {
                        LibroGuardiaUI.ConfigApp.put("RC_COPIA_FTP", chkCopiaFtp.isSelected() ? "1" : "0");
                        LibroGuardiaUI.ConfigApp.put("RC_COPIA_DRIVE", chkCopiaDrive.isSelected() ? "1" : "0");
                    });
                }
                JButton bCopia = new JButton("Hacer copia ahora");
                bCopia.addActionListener(ev -> hacerCopiaSeguridad(bCopia, txtCarpeta.getText()));
                JButton bRestablecer = new JButton("Restablecer…");
                bRestablecer.addActionListener(ev -> restablecerCopiaSeguridad(bRestablecer, txtCarpeta.getText()));
                filaB3.add(new JLabel("Guardar en:"));
                filaB3.add(chkCopiaFtp);
                filaB3.add(chkCopiaDrive);
                filaB3.add(bCopia);
                filaB3.add(bRestablecer);
                poner.accept(filaB3);
                JLabel notaCopia = new JLabel("<html>Guarda una copia de todos los datos de este ordenador (LOG, actividades, socios, cuotas…), protegida con una contraseña que eliges tú.<br>"
                        + "Sin esa contraseña nadie puede abrirla, ni siquiera los socios que entran en el FTP o en la carpeta de Drive.</html>");
                notaCopia.setFont(notaCopia.getFont().deriveFont(11f));
                notaCopia.setForeground(new Color(150, 170, 200));
                notaCopia.setBorder(BorderFactory.createEmptyBorder(4, 22, 0, 0));
                poner.accept(notaCopia);
            }
            // Socios
            if (filaSociosRC.getComponentCount() > 0) {
                poner.accept(tituloRC.apply("Socios"));
                poner.accept(filaSociosRC);
            }
            // Ordenador del radioclub
            JLabel tOrd = tituloRC.apply("Ordenador del radioclub");
            poner.accept(tOrd);
            JPanel filaEsRC = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            filaEsRC.setOpaque(false);
            filaEsRC.add(chkEsRC);
            poner.accept(filaEsRC);
            if (filaOrdenadorRC.getComponentCount() > 0) poner.accept(filaOrdenadorRC);
            if (filaOrdenadorRC.getComponentCount() == 0) seguir.accept(tOrd, chkEsRC);
            // Contraseña del radioclub
            JLabel tClave = tituloRC.apply("Contraseña del radioclub");
            poner.accept(tClave);
            zonaClaveRC.setMaximumSize(new Dimension(Integer.MAX_VALUE, zonaClaveRC.getPreferredSize().height + 14));
            poner.accept(zonaClaveRC);
            seguir.accept(tClave, zonaClaveRC);
            pGestion.add(Box.createVerticalGlue());
            EstiloB26.agrupar(pGestion);
        }
        final boolean poderRC = tienePoderRadioclub();   // el PC Radioclub o un Super Admin
        zonaClaveRC.setVisible(poderRC || chkEsRC.isSelected());
        chkEsRC.addActionListener(ev -> { zonaClaveRC.setVisible(poderRC || chkEsRC.isSelected()); Window w = SwingUtilities.getWindowAncestor(panel); if (w != null) w.pack(); });
        gbc.gridwidth = 1;
        aplicarModo.run();
        app.guardarOpcionCompartir = () -> {
            boolean porFtp = cbDonde.getSelectedIndex() == 1;
            // Con clave de invitación: se sabe desde el principio cuál es el ordenador del radioclub
            if (pubInvitacion[0] != null && !pubInvitacion[0].isEmpty()) {
                if (!pubInvitacion[0].equals(LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", ""))) {
                    try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement()) {
                        st.execute("DELETE FROM sync_pub");
                        st.execute("DELETE FROM sync_leido");
                        st.execute("DELETE FROM sync_pend");
                    } catch (Exception ignored) { }
                    LibroGuardiaUI.ConfigApp.put("RC_ADMIN_PUB", pubInvitacion[0]);
                }
            }
            // Clave personal: este ordenador es de ese socio; se crea (o completa) su operador con sus datos
            if (invitacion[0] != null && chkCompartir.isSelected()) {
                java.util.SortedMap<String, String> inv = invitacion[0];
                invitacion[0] = null;
                LibroGuardiaUI.ConfigApp.put("RC_SOCIO_INVITADO", inv.getOrDefault("ind", "").trim().toUpperCase());
                java.util.SortedMap<String, String> guardar = new java.util.TreeMap<>();
                for (String kk : new String[]{"shf", "scb", "snom", "sqth", "sgrid"}) guardar.put(kk, inv.getOrDefault(kk, ""));
                LibroGuardiaUI.ConfigApp.put("RC_INV_DATOS", codificar(guardar));
                String opNuevo = crearOperadorDesdeInvitacion(inv);
                if (opNuevo != null && !opNuevo.equals(app.operadorActual)) JOptionPane.showMessageDialog(app, "Tu operador " + opNuevo + " ya está en este ordenador con tus datos del radioclub.\n"
                        + "Si aún no tiene contraseña, se te pedirá al elegirlo.", "Unirme al radioclub", JOptionPane.INFORMATION_MESSAGE);
            }
            String carpeta = porFtp ? carpetaEspejoFtp().getPath() : carpetaBaseSync(txtCarpeta.getText());
            boolean activar = chkCompartir.isSelected() && (porFtp ? !ftpDatos[0].isBlank() : !carpeta.isEmpty());
            String origenAntes = LibroGuardiaUI.ConfigApp.get("RC_SYNC_ORIGEN", carpetaBaseSync(LibroGuardiaUI.ConfigApp.get("RC_SYNC_CARPETA", "")));
            String origenNuevo = porFtp ? origenFtp(ftpDatos[0], ftpDatos[1], ftpDatos[2], ftpDatos[4]) : carpeta;
            boolean cambiaOrigen = !origenNuevo.equalsIgnoreCase(origenAntes);
            LibroGuardiaUI.ConfigApp.put("RC_DRIVE_CARPETA", txtCarpeta.getText().trim());   // la carpeta de Drive (también para las copias)
            // Si se ha cambiado la carpeta de Drive, los diplomas pasan a su carpeta «Diplomas»
            if (!txtCarpeta.getText().trim().isEmpty() && !txtCarpeta.getText().trim().equalsIgnoreCase(carpetaDriveAntes)) {
                LibroGuardiaUI.ConfigApp.put("RC_CARPETA_DIPLOMAS", new File(txtCarpeta.getText().trim(), "Diplomas").getPath());
                sincronizarPronto();
            }
            if (porFtp || !ftpDatos[0].isBlank()) {   // el FTP también sirve para diplomas y copias de seguridad
                LibroGuardiaUI.ConfigApp.put("RC_FTP_SERVIDOR", ftpDatos[0].trim());
                LibroGuardiaUI.ConfigApp.put("RC_FTP_PUERTO", ftpDatos[1].trim().isEmpty() ? "21" : ftpDatos[1].trim());
                LibroGuardiaUI.ConfigApp.put("RC_FTP_USUARIO", ftpDatos[2].trim());
                LibroGuardiaUI.ConfigApp.put("RC_FTP_CLAVE", ftpDatos[3]);
                LibroGuardiaUI.ConfigApp.put("RC_FTP_CARPETA", ftpDatos[4].trim());
                LibroGuardiaUI.ConfigApp.put("RC_FTP_SEGURO", ftpDatos[5]);
            }
            if (activar && porFtp) {
                // Otro servidor u otra carpeta: la copia de aquí se empieza de nuevo
                if (cambiaOrigen) {
                    File[] viejos = new File(carpetaEspejoFtp(), CARPETA_SYNC).listFiles();
                    if (viejos != null) for (File v : viejos) v.delete();
                }
                app.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
                try (LibroGuardiaUI.FtpSimple f = abrirFtpRadioclub()) {
                    traerDelFtp(f);
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(app, "No se puede usar el FTP:\n\n" + (ex.getMessage() == null ? ex.toString() : ex.getMessage()),
                            "Compartir con el radioclub", JOptionPane.WARNING_MESSAGE);
                    activar = false;
                } finally {
                    app.setCursor(Cursor.getDefaultCursor());
                }
            }
            String dondeTxt = porFtp ? "En el FTP" : "En esa carpeta";
            if (activar) {
                File dir = new File(carpeta, CARPETA_SYNC);
                File[] ficheros = dir.listFiles((x, n) -> n.startsWith("disp_") && n.endsWith(".txt") && n.length() > 0);
                boolean hayDatos = false;
                if (ficheros != null) for (File fi : ficheros) if (fi.length() > 0) hayDatos = true;
                if (esAccesoDirectoDeRed(new File(carpeta))) {
                    JOptionPane.showMessageDialog(app, "Esa carpeta es un acceso directo de Windows (por ejemplo a un FTP), no una carpeta de verdad:\n"
                            + carpeta + "\n\nLo que se guarde ahí se queda en este ordenador y no llega a los demás.\n\n"
                            + "Usad una carpeta de Google Drive (Google Drive para ordenador instalado),\n"
                            + "o una carpeta de red que tenga letra de unidad (por ejemplo Z:).", "Compartir con el radioclub", JOptionPane.WARNING_MESSAGE);
                    activar = false;
                } else if (!new File(carpeta).isDirectory()) {
                    JOptionPane.showMessageDialog(app, "No encuentro la carpeta:\n" + carpeta, "Compartir con el radioclub", JOptionPane.WARNING_MESSAGE);
                    activar = false;
                } else if (chkEsRC.isSelected() && !esOrdenadorRadioclub() && !radioclubCedido && (adminEnCarpeta(dir) != null || !LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", "").isEmpty())) {
                    JOptionPane.showMessageDialog(app, dondeTxt + " ya hay otro ordenador que es el del radioclub.\n"
                            + "Solo puede haber uno.", "Compartir con el radioclub", JOptionPane.WARNING_MESSAGE);
                    activar = false;
                } else if (chkEsRC.isSelected() && !esOrdenadorRadioclub() && !radioclubCedido) {
                    {
                        try {
                            LibroGuardiaUI.ConfigApp.put("RC_ADMIN_PUB", java.util.Base64.getEncoder().encodeToString(llaveDispositivo().getPublic().getEncoded()));
                        } catch (Exception ex) {
                            activar = false;
                        }
                    }
                } else if (!chkEsRC.isSelected() && !esOrdenadorRadioclub() && !hayDatos) {
                    JOptionPane.showMessageDialog(app, dondeTxt + " todavía no hay datos del radioclub:\n" + (porFtp ? origenNuevo : carpeta) + "\n\n"
                            + "Primero tiene que activar \"Compartir\" el ordenador del radioclub (marcando la casilla\n"
                            + "\"Este es el ordenador del radioclub\"). Después, los demás eligen la misma carpeta.\n\n"
                            + (porFtp ? "Comprobad que todos tenéis puestos el mismo servidor y la misma carpeta del FTP."
                            : "Si el radioclub ya lo ha hecho, espera un par de minutos a que Google Drive\n"
                            + "traiga sus archivos a este ordenador y vuelve a intentarlo."),
                            "Compartir con el radioclub", JOptionPane.INFORMATION_MESSAGE);
                    activar = false;
                }
            }
            if (activar) {
                // Se comprueba ya que se puede escribir en ella (por FTP, en la copia de aquí: al servidor se sube al sincronizar)
                String problema = prepararCarpetaSync(carpeta);
                if (problema != null) {
                    JOptionPane.showMessageDialog(app, "No se puede compartir con esa carpeta:\n\n" + problema,
                            "Compartir con el radioclub", JOptionPane.WARNING_MESSAGE);
                    activar = false;
                }
            }
            // Sin compartir también se puede marcar como ordenador del radioclub
            if (!radioclubCedido && !activar && !chkCompartir.isSelected() && chkEsRC.isSelected() && !esOrdenadorRadioclub()) {
                try {
                    LibroGuardiaUI.ConfigApp.put("RC_ADMIN_PUB", java.util.Base64.getEncoder().encodeToString(llaveDispositivo().getPublic().getEncoded()));
                } catch (Exception ignored) { }
            }
            // Si cambia la carpeta, en la nueva se vuelve a dejar todo y se lee todo desde el principio
            if (activar && cambiaOrigen) {
                try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement()) {
                    st.execute("DELETE FROM sync_pub");
                    st.execute("DELETE FROM sync_leido");
                    st.execute("DELETE FROM sync_pend");
                } catch (Exception ignored) { }
            }
            LibroGuardiaUI.ConfigApp.put("RC_SYNC_CARPETA", carpeta);
            LibroGuardiaUI.ConfigApp.put("RC_SYNC_TIPO", porFtp ? "FTP" : "CARPETA");
            LibroGuardiaUI.ConfigApp.put("RC_SYNC_POR_CLAVE", activar && porClave[0] && !esOrdenadorRadioclub() ? "1" : "0");
            if (activar) LibroGuardiaUI.ConfigApp.put("RC_SYNC_ORIGEN", origenNuevo);
            LibroGuardiaUI.ConfigApp.put("RC_SYNC_ACTIVO", activar ? "1" : "0");
            if (!activar && dejarPulsado[0]) {
                borrarClaveRCDeCuenta();   // deja el radioclub: la cuenta ya no lo lleva
                // y no se vuelve a unir solo aunque el radioclub le tenga en su lista (se puede volver a unir a mano)
                LibroGuardiaUI.ConfigApp.put("RC_DEJADO_PUB", LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", ""));
            }
            if (activar) LibroGuardiaUI.ConfigApp.put("RC_DEJADO_PUB", "");
            actualizarEstadoSync(activar ? "Compartiendo con el radioclub…" : null, null);
            if (activar) sincronizarPronto();
        };
        boolean sinVentana = false;
        if (app.invitacionInicial != null && usarInvitacion[0] != null) {
            java.util.SortedMap<String, String> inv = app.invitacionInicial;
            app.invitacionInicial = null;
            sinVentana = "FTP".equals(inv.get("tipo"));   // por FTP ya está todo: no hace falta la ventana
            usarInvitacion[0].accept(inv, !sinVentana);
        }
        JTabbedPane pestanasRC = new JTabbedPane();
        LibroGuardiaUI.estiloPestanas(pestanasRC);
        // Quien no puede cambiar los datos del radioclub solo ve la pestaña de gestión
        pestanasRC.addTab("Datos", arriba(panel));   // los socios también los ven (sin poder cambiarlos)
        String nomRc = LibroGuardiaUI.ConfigApp.get("RADIOCLUB_NOMBRE", "").trim();
        // La pestaña de gestión solo para quien puede cambiar algo del radioclub (un socio sin permisos solo ve los datos)
        boolean puedeGestionar = !syncActivo() || esOrdenadorRadioclub() || soySuperRC();
        for (String perm : new String[]{"DATOS", "ADMINS", "CLAVETEMP", "CUOTAS", "EXPULSAR", "INVITAR", "SOCIOS"}) if (tengoPermiso(perm)) puedeGestionar = true;
        if (puedeGestionar) pestanasRC.addTab("Gestión de " + (nomRc.isEmpty() ? "el radioclub" : nomRc), pGestion);
        int resp;
        if (!sinVentana && hayQueCrearRadioclub()) {
            // Todavía no hay radioclub: solo los datos y el botón «Crear Radioclub» (o unirse con la clave de invitación)
            resp = dialogoCrearRadioclub(panel, txtNombreRC, usarInvitacion[0]);
            if (resp == JOptionPane.OK_OPTION) chkEsRC.setSelected(true);
            if (resp == 2 && usarInvitacion[0] != null && invitacionElegida != null) {
                // Socio con clave: se rellena todo y se enseña la pestaña de gestión para terminar (Aceptar)
                usarInvitacion[0].accept(invitacionElegida, true);
                invitacionElegida = null;
                pestanasRC.setComponentAt(0, arriba(panel));   // el panel de datos estuvo en la otra ventana: vuelve a su pestaña
                if (pestanasRC.getTabCount() < 2) pestanasRC.addTab("Gestión del radioclub", pGestion);   // para terminar de unirse
                pestanasRC.setSelectedIndex(1);
                resp = JOptionPane.showConfirmDialog(app, pestanasRC, "Configurar Radioclub", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            }
        } else {
            resp = sinVentana ? JOptionPane.OK_OPTION : JOptionPane.showConfirmDialog(app, pestanasRC, "Configurar Radioclub",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        }
        if (resp != JOptionPane.OK_OPTION) return;

        if (!puedeCambiarRC) {   // en un ordenador que no es el del radioclub solo se guarda lo de compartir y el logo
            app.guardarOpcionCompartir.run();
            app.guardarLogoRadioclub(quitarLogo[0], logoElegido[0]);
            return;
        }
        String[] indsAntes = {LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_CB", "").trim().toUpperCase(),
                LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_HF", "").trim().toUpperCase(), LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_ESP", "").trim().toUpperCase()};
        LibroGuardiaUI.ConfigApp.put("RADIOCLUB_NOMBRE", txtNombreRC.getText().trim().toUpperCase());
        LibroGuardiaUI.ConfigApp.put("RADIOCLUB_IND_CB", txtCB.getText().trim().toUpperCase());
        LibroGuardiaUI.ConfigApp.put("RADIOCLUB_IND_HF", txtHF.getText().trim().toUpperCase());
        LibroGuardiaUI.ConfigApp.put("RADIOCLUB_IND_ESP", txtEsp.getText().trim().toUpperCase());
        LibroGuardiaUI.ConfigApp.put("RADIOCLUB_QTH", txtQthRC.getText().trim().toUpperCase());
        LibroGuardiaUI.ConfigApp.put("RADIOCLUB_GRID", txtGridRC.getText().trim().toUpperCase());
        LibroGuardiaUI.ConfigApp.put("RADIOCLUB_WEB", txtWebRC.getText().trim());
        StringBuilder despuesRC = new StringBuilder();
        for (String k : clavesRC) despuesRC.append(k).append('=').append(LibroGuardiaUI.ConfigApp.get(k, "")).append(SEP_REG);
        if (!despuesRC.toString().equals(antesRC.toString())) registrarCambio("Cambió los datos del radioclub", "RC_DATOS", antesRC.toString());
        // Un indicativo del radioclub corregido: se corrige también en sus contactos y actividades
        String[] indsDespues = {txtCB.getText().trim().toUpperCase(), txtHF.getText().trim().toUpperCase(), txtEsp.getText().trim().toUpperCase()};
        String[] queInd = {"CB", "HF", "especial"};
        for (int i = 0; i < 3; i++) {
            if (indsAntes[i].isEmpty() || indsDespues[i].isEmpty() || indsAntes[i].equals(indsDespues[i])) continue;
            int n = contarConIndicativo(indsAntes[i]);
            if (n == 0) continue;
            if (JOptionPane.showConfirmDialog(app, "Has cambiado el indicativo " + queInd[i] + " del radioclub de " + indsAntes[i] + " a " + indsDespues[i] + ".\n\n"
                            + "Hay " + n + " contactos y actividades con " + indsAntes[i] + ". ¿Cambiarlos también a " + indsDespues[i] + "?\n"
                            + "(Se corregirán en todos los ordenadores del radioclub al sincronizar.)",
                    "Indicativo del radioclub", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION) {
                int c = renombrarIndicativoRC(indsAntes[i], indsDespues[i]);
                JOptionPane.showMessageDialog(app, "Hecho: " + c + " cambios de " + indsAntes[i] + " a " + indsDespues[i] + ".", "Indicativo del radioclub", JOptionPane.INFORMATION_MESSAGE);
            }
        }
        app.guardarOpcionCompartir.run();
        // Contraseña del radioclub: se guarda solo su huella (los demás ordenadores no pueden sacarla)
        if (tienePoderRadioclub() && pfRc.getPassword().length > 0) {
            // Un Super Admin solo puede cambiarla si sabe la que hay ahora
            boolean sabeLaActual = esOrdenadorRadioclub() || LibroGuardiaUI.ConfigApp.get("RADIOCLUB_CLAVE_VER", "").isEmpty()
                    || pedirClaveRadioclub(app, "cambiarla (escribe la que hay AHORA)") != null;
            if (!sabeLaActual) {
                JOptionPane.showMessageDialog(app, "Sin la contraseña actual del radioclub no se puede cambiar: no se ha cambiado.",
                        "Contraseña del radioclub", JOptionPane.WARNING_MESSAGE);
            } else if (pfRc.getPassword().length < 4 || !java.util.Arrays.equals(pfRc.getPassword(), pfRc2.getPassword())) {
                JOptionPane.showMessageDialog(app, pfRc.getPassword().length < 4 ? "La contraseña del radioclub tiene que tener como mínimo 4 caracteres: no se ha cambiado."
                        : "Las dos contraseñas del radioclub no coinciden: no se ha cambiado.", "Contraseña del radioclub", JOptionPane.WARNING_MESSAGE);
            } else {
                String sal = nuevaSal();
                LibroGuardiaUI.ConfigApp.put("RADIOCLUB_CLAVE_SAL", sal);
                LibroGuardiaUI.ConfigApp.put("RADIOCLUB_CLAVE_VER", sha256B64(cifrarClave(pfRc.getPassword(), sal)));
                registrarCambio("Cambió la contraseña del radioclub", "", "");
                sincronizarPronto();
            }
        }
        // El indicativo CB del radioclub también va a la lista BANDA CIUDADANA (con su nombre y QTH)
        app.anadirOperadorCBAlDirectorio(new String[]{"", txtCB.getText(), txtNombreRC.getText(), txtQthRC.getText()});

        app.guardarLogoRadioclub(quitarLogo[0], logoElegido[0]);
        cargarLogoRadioclub();

        // Al primer arranque la ventana aún no tiene sus controles: se crearán ya con estos datos
        if (app.cbSelectorActividad == null) return;
        recargarDesplegableIndicativoRC();
        actualizarControlesRadioclub();
        Object selPrevia = app.cbSelectorActividad.getSelectedItem();
        app.actualizarDesplegableActividades();
        app.rehaciendoDesplegableActividades = true;   // se vuelve a la misma actividad: no se toca la banda
        try {
            if (selPrevia != null) app.cbSelectorActividad.setSelectedItem(selPrevia);
        } finally {
            app.rehaciendoDesplegableActividades = false;
        }
    }

    // ===================== CLAVE DE INVITACIÓN Y ORDENADORES DEL RADIOCLUB =====================
    private static final String PREFIJO_CLAVE = "B26-";

    // ================================================================ indicativo del radioclub corregido

    /** Contactos y actividades que usan ese indicativo como estación, operador o indicativo de la actividad. */
    private static int contarConIndicativo(String ind) {
        try (Connection c = LibroGuardiaUI.DatabaseManager.conectar();
             PreparedStatement ps = c.prepareStatement("SELECT (SELECT COUNT(*) FROM qsos WHERE UPPER(TRIM(COALESCE(estacion,''))) = ? OR UPPER(TRIM(COALESCE(operador,''))) = ?)"
                     + " + (SELECT COUNT(*) FROM actividades WHERE UPPER(TRIM(COALESCE(indicativo_rc,''))) = ?)")) {
            ps.setString(1, ind); ps.setString(2, ind); ps.setString(3, ind);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getInt(1) : 0; }
        } catch (Exception e) {
            return 0;
        }
    }

    /** Cambia un indicativo del radioclub (mal escrito) por el bueno. Los cambios se mandan a los demás al sincronizar. */
    int renombrarIndicativoRC(String viejo, String nuevo) {
        int n = 0;
        try (Connection c = LibroGuardiaUI.DatabaseManager.conectar()) {
            String[][] sqls = {{"UPDATE qsos SET estacion = ? WHERE UPPER(TRIM(COALESCE(estacion,''))) = ?"},
                    {"UPDATE qsos SET operador = ? WHERE UPPER(TRIM(COALESCE(operador,''))) = ?"},
                    {"UPDATE actividades SET indicativo_rc = ? WHERE UPPER(TRIM(COALESCE(indicativo_rc,''))) = ?"}};
            for (String[] q : sqls) {
                try (PreparedStatement ps = c.prepareStatement(q[0])) { ps.setString(1, nuevo); ps.setString(2, viejo); n += ps.executeUpdate(); }
            }
        } catch (Exception ignored) { }
        refrescarTrasSincronizar();
        sincronizarPronto();
        return n;
    }

    /**
     * Al abrir (en el ordenador del radioclub o con permiso para cambiar sus datos): actividades del radioclub con un indicativo
     * que ya no es del radioclub (estaba mal escrito y se corrigió antes de que esto existiera). Se pregunta una vez por cada uno.
     */
    void revisarIndicativosAntiguosRC() {
        try {
            if (!radioclubConfigurado() || !(esOrdenadorRadioclub() || (syncActivo() && tengoPermiso("DATOS")))) return;
            List<String> actuales = new ArrayList<>();
            for (String k : new String[]{"RADIOCLUB_IND_CB", "RADIOCLUB_IND_HF", "RADIOCLUB_IND_ESP"}) {
                String v = LibroGuardiaUI.ConfigApp.get(k, "").trim().toUpperCase();
                if (!v.isEmpty()) actuales.add(v);
            }
            if (actuales.isEmpty()) return;
            List<String> viejos = new ArrayList<>();
            try (Connection c = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT DISTINCT UPPER(TRIM(indicativo_rc)) FROM actividades WHERE COALESCE(radioclub,0) = 1 AND TRIM(COALESCE(indicativo_rc,'')) <> ''"
                         // y también los contactos del radioclub hechos con un indicativo del radioclub que ya no existe
                         + " UNION SELECT DISTINCT UPPER(TRIM(estacion)) FROM qsos WHERE COALESCE(radioclub,0) = 1 AND TRIM(COALESCE(estacion,'')) <> ''")) {
                while (rs.next()) { String v = rs.getString(1); if (!actuales.contains(v)) viejos.add(v); }
            }
            for (String v : viejos) {
                if ("1".equals(LibroGuardiaUI.ConfigApp.get("RC_IND_ANTIGUO_NO_" + v, ""))) continue;
                int n = contarConIndicativo(v);
                if (n == 0) continue;
                JComboBox<String> cb = new JComboBox<>(actuales.toArray(new String[0]));
                // Se propone el más parecido (mismo largo y casi las mismas letras)
                int mejor = 0, menos = Integer.MAX_VALUE;
                for (int i = 0; i < actuales.size(); i++) { int d = distancia(v, actuales.get(i)); if (d < menos) { menos = d; mejor = i; } }
                cb.setSelectedIndex(mejor);
                Object[] op = {"Cambiarlo", "No, está bien así"};
                int r = JOptionPane.showOptionDialog(app, new Object[]{"<html>Hay <b>" + n + "</b> contactos y actividades del radioclub con el indicativo <b>" + v + "</b>,<br>"
                                + "que ya no es un indicativo del radioclub (¿estaba mal escrito?).<br><br>Cambiarlo por:</html>", cb},
                        "Indicativo del radioclub", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, op, op[0]);
                if (r == 0) {
                    String nuevo = (String) cb.getSelectedItem();
                    int c = renombrarIndicativoRC(v, nuevo);
                    JOptionPane.showMessageDialog(app, "Hecho: " + c + " cambios de " + v + " a " + nuevo + ".\nSe corregirán en los demás ordenadores al sincronizar.",
                            "Indicativo del radioclub", JOptionPane.INFORMATION_MESSAGE);
                } else if (r == 1) {
                    LibroGuardiaUI.ConfigApp.put("RC_IND_ANTIGUO_NO_" + v, "1");
                }
            }
        } catch (Exception ignored) { }
    }

    private static int distancia(String a, String b) {
        int[] p = new int[b.length() + 1], q = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) p[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            q[0] = i;
            for (int j = 1; j <= b.length(); j++) q[j] = Math.min(Math.min(q[j - 1] + 1, p[j] + 1), p[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            int[] t = p; p = q; q = t;
        }
        return p[b.length()];
    }

    // ================================================================ clave del radioclub en la cuenta Bitácora 26
    // La pertenencia al radioclub va con la cuenta: cualquier ordenador de la persona, al entrar con su cuenta, se une solo.
    // El servidor la guarda cifrada y solo la entrega a ordenadores conectados (con firma) a esa misma cuenta.

    /** Comprueba una clave de invitación (texto «B26-…»). Devuelve sus datos o null. */
    private static java.util.SortedMap<String, String> invitacionValida(String txt) {
        try {
            txt = txt.replaceAll("\\s+", "");
            if (!txt.startsWith(PREFIJO_CLAVE)) return null;
            java.util.SortedMap<String, String> m = decodificar(new String(java.util.Base64.getUrlDecoder().decode(txt.substring(PREFIJO_CLAVE.length())), StandardCharsets.UTF_8));
            java.security.KeyFactory.getInstance("Ed25519").generatePublic(new java.security.spec.X509EncodedKeySpec(java.util.Base64.getDecoder().decode(m.getOrDefault("pub", ""))));
            if (!"FTP".equals(m.get("tipo")) && !"CARPETA".equals(m.get("tipo"))) return null;
            if (m.getOrDefault("ind", "").isEmpty()) return null;
            return m;
        } catch (Exception e) {
            return null;
        }
    }

    private static String huella(String s) {
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(h, 0, 8);
        } catch (Exception e) {
            return "";
        }
    }

    /** Cuenta de Bitácora 26 que va con el radioclub en este ordenador (la del operador; si no, la única que haya). */
    private static String cuentaParaRC() {
        String op = LibroGuardiaUI.ConfigApp.get("OPERADOR_ACTUAL", "").trim().toUpperCase();
        String c = op.isEmpty() ? "" : CuentaBitacora.cuentaB26DeOperador(op);
        if (c.isEmpty()) { List<String> cs = CuentaBitacora.cuentasB26(); if (cs.size() == 1) c = cs.get(0); }
        return c;
    }

    /** Guarda en la cuenta la clave del radioclub de este socio (solo si ha cambiado). Sin preguntar nada. */
    boolean guardarClaveRCEnCuenta(String cuenta, String socio) {
        if (cuenta == null || cuenta.isEmpty() || !syncActivo()) return false;
        if (socio == null || socio.isBlank() || esIndicativoDelRadioclub(socio)) return false;
        try {
            String inv = generarClaveInvitacion(socio.trim().toUpperCase());
            if (huella(inv).equals(LibroGuardiaUI.ConfigApp.get("RC_EN_CUENTA_" + cuenta, ""))) return true;   // ya está
            String[] r = app.cuentaB26.firmadoB26(cuenta, "rc_guardar", "{\"inv\":\"" + inv + "\"}");
            if (!"200".equals(r[0])) return false;
            LibroGuardiaUI.ConfigApp.put("RC_EN_CUENTA_" + cuenta, huella(inv));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** En segundo plano, tras sincronizar con el radioclub: que la cuenta tenga la clave (por si es un ordenador nuevo de la persona). */
    void subirClaveRCALaCuenta() {
        try {
            if (!syncActivo()) return;
            String op = app.operadorActual == null ? "" : app.operadorActual.trim().toUpperCase();
            String cuenta = cuentaParaRC();
            if (op.isEmpty() || cuenta.isEmpty()) return;
            guardarClaveRCEnCuenta(cuenta, op);
        } catch (Exception ignored) { }
    }

    /** La clave del radioclub que va con la cuenta (o null si no tiene). */
    java.util.SortedMap<String, String> leerClaveRCDeCuenta(String cuenta) {
        try {
            if (cuenta == null || cuenta.isEmpty()) return null;
            String[] r = app.cuentaB26.firmadoB26(cuenta, "rc_leer", "{}");
            if (!"200".equals(r[0])) return null;
            String inv = app.campoJson(r[1], "inv");
            return inv.isEmpty() ? null : invitacionValida(inv);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * «Soy socio de un radioclub»: si el radioclub ya le ha añadido (va en su cuenta), se une ahora mismo;
     * si no, se le explica qué darle al radioclub. Devuelve true si ha quedado unido.
     */
    boolean unirmeComoSocio(Component padre) {
        java.util.SortedMap<String, String> inv = app.cuentaB26.hayCuenta() ? claveRCDesdeMiCuenta(padre) : null;
        if (inv == null) inv = unirseConClaveOExplicar(padre);
        if (inv == null) return false;
        LibroGuardiaUI.ConfigApp.put("RC_DEJADO_PUB", "");
        app.invitacionInicial = inv;
        abrirDialogoConfigRadioclub();
        return syncActivo();
    }

    /**
     * Unirse sin servidor (7-dic-2026): si el radioclub no le ha añadido por su cuenta, o no hay cuenta o el servidor no
     * contesta, se une con la clave de invitación que le pasa su radioclub (va por WhatsApp, correo...).
     */
    java.util.SortedMap<String, String> unirseConClaveOExplicar(Component padre) {
        Object[] op = {"Pegar la clave de invitación…", "¿Cómo me añade mi radioclub?", "Cancelar"};
        int r = JOptionPane.showOptionDialog(padre, "<html>Tu radioclub todavía no te ha añadido por tu cuenta de Bitácora 26<br>"
                        + "(o ahora no hay conexión con el servidor).<br><br>"
                        + "Si tu radioclub te ha pasado una <b>clave de invitación</b>, pégala y te unes ahora mismo.</html>",
                "Unirme a mi radioclub", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, op, op[0]);
        if (r == 0) return pedirClaveInvitacion(padre);
        if (r == 1) explicarComoUnirse(padre);
        return null;
    }

    /** Lo que el socio tiene que darle a su radioclub para que le añada (o la clave de invitación, sin cuenta). */
    void explicarComoUnirse(Component padre) {
        String num = "";
        String cuenta = cuentaParaRC();
        if (!cuenta.isEmpty()) {
            String[] r = app.cuentaB26.firmadoB26(cuenta, "mi_numero", "{}");
            if ("200".equals(r[0])) num = String.valueOf(LibroGuardiaUI.numeroJson(r[1], "num"));
            if ("0".equals(num)) num = "";
        }
        JOptionPane.showMessageDialog(padre,
                "Tu radioclub todavía no te ha añadido como socio.\n\n"
                        + "Dale al responsable de tu radioclub:\n"
                        + "   • tu indicativo de radioaficionado, o\n"
                        + "   • si solo tienes indicativo de CB: tu indicativo de CB y tu número de usuario de Bitácora 26"
                        + (num.isEmpty() ? " (lo ves en Mi cuenta Bitácora 26)." : ": " + num + ".") + "\n\n"
                        + "Cuando te añada, Bitácora 26 se unirá solo: al abrir el programa, o en unos minutos si ya está abierto.\n\n"
                        + "Sin cuenta, o si el servidor no funciona: pídele al radioclub tu clave de invitación\n"
                        + "(Socios del radioclub → elige tu indicativo → «Clave de invitación…») y pégala al unirte.",
                "Soy socio de un radioclub", JOptionPane.INFORMATION_MESSAGE);
    }

    /** Lo que el radioclub ha dejado en la cuenta (o la que guardó la propia persona desde otro ordenador suyo). */
    java.util.SortedMap<String, String> claveRCDesdeMiCuenta(Component padre) {
        return leerClaveRCDeCuenta(cuentaParaRC());
    }

    /** Al dejar el radioclub: la cuenta deja de llevarlo (si no, los demás ordenadores se volverían a unir). */
    void borrarClaveRCDeCuenta() {
        String cuenta = cuentaParaRC();
        if (cuenta.isEmpty()) return;
        new Thread(() -> {
            try {
                app.cuentaB26.firmadoB26(cuenta, "rc_borrar", "{}");
                LibroGuardiaUI.ConfigApp.put("RC_EN_CUENTA_" + cuenta, "");
            } catch (Exception ignored) { }
        }, "ClaveRC").start();
    }

    /**
     * Al abrir: si este ordenador tiene cuenta pero no está en el radioclub, y la cuenta lleva un radioclub, se une solo
     * (por FTP sin ventanas; por Google Drive se abre la ventana para elegir la carpeta compartida).
     */
    void unirseSiLaCuentaLoLleva() { unirseSiLaCuentaLoLleva(false); }

    /** @param soloSinVentana true en la revisión de cada 10 minutos: con Google Drive (hay que elegir la carpeta) no se abre ninguna ventana. */
    void unirseSiLaCuentaLoLleva(boolean soloSinVentana) {
        arrancarRevisionDeSocio();
        if (syncActivo() || esOrdenadorRadioclub() || !app.cuentaB26.hayCuenta()) return;
        new Thread(() -> {
            java.util.SortedMap<String, String> inv = leerClaveRCDeCuenta(cuentaParaRC());
            if (inv == null) return;
            if (soloSinVentana && !"FTP".equals(inv.get("tipo"))) return;
            // Si dejó ese radioclub a propósito, no se le vuelve a meter solo
            String dejado = LibroGuardiaUI.ConfigApp.get("RC_DEJADO_PUB", "");
            if (!dejado.isEmpty() && dejado.equals(inv.getOrDefault("pub", ""))) return;
            SwingUtilities.invokeLater(() -> {
                if (syncActivo() || app.invitacionInicial != null) return;
                app.invitacionInicial = inv;
                abrirDialogoConfigRadioclub();
            });
        }, "ClaveRC").start();
    }

    // ===================== RADIOCLUB POR CUENTA (sin clave de invitación) =====================
    private volatile long ultimoRepartoMs;
    /** Cuándo se buscó por última vez la cuenta de cada socio sin cuenta (para no preguntar al servidor en cada sincronización). */
    private final Map<String, Long> cuentaBuscadaMs = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * PC Radioclub o Super Admin (8-dic-2026): los socios con indicativo de radioaficionado que aún no tienen su cuenta de
     * Bitácora 26 apuntada (por ejemplo, la crearon después de darles de alta) se buscan solos en el servidor, como mucho
     * cada 30 minutos cada uno. Si se encuentra, se apunta y el socio entra solo en el radioclub. Los que se dejaron «sin
     * cuenta» a propósito («-») no se tocan, y los de solo CB necesitan su número de usuario (en CB el indicativo se repite).
     */
    private void completarCuentasDeSocios() {
        List<Object[]> sinCuenta = new ArrayList<>();
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT id, UPPER(TRIM(COALESCE(ind_hf,''))) FROM socios WHERE TRIM(COALESCE(cuenta,'')) = '' AND TRIM(COALESCE(ind_hf,'')) <> ''")) {
            while (rs.next()) sinCuenta.add(new Object[]{rs.getInt(1), rs.getString(2)});
        } catch (Exception e) {
            return;
        }
        long ahora = System.currentTimeMillis();
        boolean alguna = false;
        for (Object[] s : sinCuenta) {
            String hf = (String) s[1];
            if (esIndicativoDelRadioclub(hf) || ahora - cuentaBuscadaMs.getOrDefault(hf, 0L) < 30 * 60_000L) continue;
            cuentaBuscadaMs.put(hf, ahora);
            String[] r = buscarCuentaSocio(hf, "", "");
            if (r[0] == null) continue;   // aún no tiene cuenta (o no hay conexión): se vuelve a mirar más tarde
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar();
                 PreparedStatement ps = conn.prepareStatement("UPDATE socios SET cuenta = ? WHERE id = ? AND TRIM(COALESCE(cuenta,'')) = ''")) {
                ps.setString(1, r[0]); ps.setInt(2, (Integer) s[0]);
                if (ps.executeUpdate() > 0) {
                    alguna = true;
                    System.out.println("[Radioclub] cuenta de Bitácora 26 encontrada para un socio: " + r[0]);
                }
            } catch (Exception ignored) { }
        }
        if (alguna) sincronizarPronto();   // así los demás ordenadores también la tienen
    }
    private volatile long ultimaRevisionSocioMs;
    private volatile boolean revisionDeSocioArrancada;

    /**
     * PC Radioclub: manda al servidor la lista de socios con su cuenta de Bitácora 26. Cada uno recibe ahí su acceso
     * (la misma invitación personal de siempre), y su ordenador se une solo al abrir el programa. Al quitar a un socio
     * de la lista (o su cuenta), deja de tener acceso. Solo se manda si ha cambiado algo (o cada 6 horas).
     */
    void repartirAccesosSocios() {
        try {
            // El PC Radioclub o un Super Admin (mismo nivel, 7-dic-2026; el servidor comprueba que lo es)
            boolean soyPc = esOrdenadorRadioclub();
            if (!syncActivo() || !app.cuentaB26.hayCuenta() || !(soyPc || ((papelesDelServidor() || papelesEnCarpeta()) && soySuperRC()))) return;
            String yo = cuentaParaRC();
            if (yo.isEmpty()) return;
            completarCuentasDeSocios();
            StringBuilder lista = new StringBuilder();
            int n = 0;
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery("SELECT COALESCE(ind_hf,''), COALESCE(ind_cb,''), COALESCE(cuenta,'') FROM socios ORDER BY id")) {
                while (rs.next()) {
                    String cta = cuentaValida(rs.getString(3));
                    if (cta.isEmpty()) continue;
                    String hf = rs.getString(1).trim().toUpperCase(), cb = rs.getString(2).trim().toUpperCase();
                    String ind = hf.isEmpty() ? cb : hf;
                    if (ind.isEmpty() || esIndicativoDelRadioclub(ind)) continue;
                    if (n++ > 0) lista.append(',');
                    lista.append("{\"cuenta\":\"").append(app.jsonTexto(cta)).append("\",\"inv\":\"")
                            .append(generarClaveInvitacion(ind, hf.isEmpty())).append("\"}");
                }
            }
            String json = "{\"nombre\":\"" + app.jsonTexto(nombreRadioclub()) + "\""
                    + (soyPc ? "" : ",\"club\":\"" + app.jsonTexto(LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", "")) + "\"")
                    + ",\"socios\":[" + lista + "]}";
            String h = huella(json);
            long ahora = System.currentTimeMillis();
            if (h.equals(LibroGuardiaUI.ConfigApp.get("RC_REPARTO_HUELLA", "")) && ahora - ultimoRepartoMs < 6 * 3600_000L) return;
            String[] r = app.cuentaB26.firmadoB26(yo, "rc_asignar", json);
            if ("200".equals(r[0])) {
                LibroGuardiaUI.ConfigApp.put("RC_REPARTO_HUELLA", h);
                // El servidor dice si este radioclub está autorizado a compartir por https (para enseñar o no ese botón)
                LibroGuardiaUI.ConfigApp.put("RC_HTTPS_OK", r[1].replace(" ", "").contains("\"https\":true") ? "1" : "0");
                ultimoRepartoMs = ahora;
                System.out.println("[Radioclub] accesos de los socios con cuenta: " + n);
            } else {
                System.out.println("[Radioclub] no se han podido repartir los accesos: " + CuentaBitacora.errorJson(r));
            }
        } catch (Exception ex) {
            System.out.println("[Radioclub] reparto de accesos: " + ex.getMessage());
        }
    }

    /**
     * Socio: ¿le han quitado del radioclub? Si es así, este ordenador deja de sincronizar con él (sus contactos y su LOG
     * se quedan). Se mira cada 10 minutos (o enseguida si el servidor le ha cerrado la puerta).
     */
    void comprobarSiSigoSiendoSocio(boolean yaMismo) {
        try {
            if (esOrdenadorRadioclub() || !syncActivo() || !app.cuentaB26.hayCuenta()) return;
            long ahora = System.currentTimeMillis();
            if (!yaMismo && ahora - ultimaRevisionSocioMs < 10 * 60_000L) return;
            ultimaRevisionSocioMs = ahora;
            String cuenta = cuentaParaRC();
            if (cuenta.isEmpty()) return;
            String[] r = app.cuentaB26.firmadoB26(cuenta, "rc_leer", "{}");
            if (!"200".equals(r[0])) return;
            boolean quitado = java.util.regex.Pattern.compile("\"quitado\"\\s*:\\s*true").matcher(r[1]).find();
            String miClub = LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", "");
            // El radioclub ha cambiado dónde se comparte (por ejemplo, de su FTP al servidor de Bitácora 26): este ordenador se cambia solo
            if (!quitado && java.util.regex.Pattern.compile("\"por_radioclub\"\\s*:\\s*true").matcher(r[1]).find()) {
                java.util.SortedMap<String, String> inv = invitacionValida(LibroGuardiaUI.campoJson(r[1], "inv"));
                if (inv != null && miClub.equals(inv.getOrDefault("pub", "")) && "FTP".equals(inv.get("tipo")) && cambiaDondeSeComparte(inv)) {
                    System.out.println("[Radioclub] el radioclub ha cambiado dónde se comparte: este ordenador se cambia solo");
                    SwingUtilities.invokeLater(() -> {
                        if (app.invitacionInicial != null) return;
                        app.invitacionInicial = inv;
                        abrirDialogoConfigRadioclub();
                    });
                }
                return;
            }
            if (!quitado || miClub.isEmpty() || !miClub.equals(LibroGuardiaUI.campoJson(r[1], "pub"))) return;
            LibroGuardiaUI.ConfigApp.put("RC_SYNC_ACTIVO", "0");
            String nombre = nombreRadioclub();
            actualizarEstadoSync("Radioclub: " + nombre + " te ha quitado de socio; este ordenador ya no se sincroniza con él", new Color(255, 110, 90));
            SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(app,
                    "El radioclub " + nombre + " te ha quitado de su lista de socios.\n\n"
                            + "Este ordenador deja de sincronizar con el radioclub.\nTus contactos y tu LOG siguen aquí, sin cambios.",
                    "Radioclub", JOptionPane.INFORMATION_MESSAGE));
        } catch (Exception ignored) { }
    }

    /** ¿La invitación dice otro sitio para compartir que el que usa este ordenador? (solo FTP / servidor de Bitácora 26) */
    private static boolean cambiaDondeSeComparte(java.util.SortedMap<String, String> inv) {
        String[][] pares = {{"h", "RC_FTP_SERVIDOR"}, {"u", "RC_FTP_USUARIO"}, {"d", "RC_FTP_CARPETA"}, {"p", "RC_FTP_PUERTO"}};
        if (!syncPorFtp()) return true;
        for (String[] k : pares) {
            String a = inv.getOrDefault(k[0], "").trim(), b = LibroGuardiaUI.ConfigApp.get(k[1], "").trim();
            if (!a.equalsIgnoreCase(b)) return true;
        }
        return false;
    }

    /** Cada 10 minutos: si el radioclub le ha añadido, se une solo; si le ha quitado, deja de sincronizar. */
    private void arrancarRevisionDeSocio() {
        synchronized (candadoArranques) {
            if (revisionDeSocioArrancada) return;
            revisionDeSocioArrancada = true;
        }
        Thread t = new Thread(() -> {
            while (true) {
                try { Thread.sleep(10 * 60_000L); } catch (InterruptedException e) { return; }
                try {
                    if (syncActivo()) comprobarSiSigoSiendoSocio(false);
                    else SwingUtilities.invokeLater(() -> unirseSiLaCuentaLoLleva(true));
                } catch (Exception ignored) { }
            }
        }, "RevisionSocioRC");
        t.setDaemon(true);
        t.start();
    }

    /** Datos conocidos de un socio por su indicativo (HF o CB): {HF, CB, Nombre, QTH, Grid}, o null. */
    String[] datosSocioConocido(String ind) {
        String i = ind == null ? "" : ind.trim().toUpperCase();
        if (i.isEmpty()) return null;
        String[] r = null;
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar();
             PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(ind_hf,''), COALESCE(ind_cb,''), COALESCE(nombre,''), COALESCE(qth,'') FROM socios "
                     + "WHERE UPPER(TRIM(ind_hf)) = ? OR UPPER(TRIM(ind_cb)) = ? LIMIT 1")) {
            ps.setString(1, i); ps.setString(2, i);
            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) r = new String[]{rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), ""}; }
        } catch (Exception ignored) { }
        // Lo que venía en la clave de invitación de este ordenador
        java.util.SortedMap<String, String> inv = null;
        try { String g = LibroGuardiaUI.ConfigApp.get("RC_INV_DATOS", ""); if (!g.isEmpty()) inv = decodificar(g); } catch (Exception ignored) { }
        if (inv != null && (i.equalsIgnoreCase(inv.getOrDefault("shf", "")) || i.equalsIgnoreCase(inv.getOrDefault("scb", "")))) {
            String[] d = {inv.getOrDefault("shf", ""), inv.getOrDefault("scb", ""), inv.getOrDefault("snom", ""), inv.getOrDefault("sqth", ""), inv.getOrDefault("sgrid", "")};
            if (r == null) r = d; else for (int k = 0; k < 5; k++) if (r[k].isBlank()) r[k] = d[k];
        }
        if (r == null) return null;
        // El grid (y lo que falte) de la ficha de operador, si este ordenador la tiene
        String id = r[0].isBlank() ? r[1].trim().toUpperCase() : r[0].trim().toUpperCase();
        if (app.obtenerListaOperadores().contains(id)) {
            String[] f = app.leerDatosOperador(id);
            for (int k = 0; k < 5; k++) if (r[k].isBlank() && f[k] != null) r[k] = f[k];
        }
        return r;
    }

    /** Texto que el radioclub pasa a UN socio: dónde se comparte, cuál es el PC Radioclub, los datos del radioclub y los del socio. */
    private String generarClaveInvitacion(String socio) { return generarClaveInvitacion(socio, false); }

    private String generarClaveInvitacion(String socio, boolean esCB) {
        java.util.SortedMap<String, String> m = new java.util.TreeMap<>();
        m.put("v", "2");
        m.put("n", nombreRadioclub());
        m.put("pub", LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", ""));
        if (syncPorFtp()) {
            m.put("tipo", "FTP");
            m.put("h", LibroGuardiaUI.ConfigApp.get("RC_FTP_SERVIDOR", ""));
            m.put("p", LibroGuardiaUI.ConfigApp.get("RC_FTP_PUERTO", "21"));
            m.put("u", LibroGuardiaUI.ConfigApp.get("RC_FTP_USUARIO", ""));
            m.put("c", LibroGuardiaUI.ConfigApp.get("RC_FTP_CLAVE", ""));
            m.put("d", LibroGuardiaUI.ConfigApp.get("RC_FTP_CARPETA", ""));
            m.put("s", LibroGuardiaUI.ConfigApp.get("RC_FTP_SEGURO", "0"));
        } else {
            m.put("tipo", "CARPETA");
        }
        for (int k = 0; k < CLAVES_RC_SYNC.length; k++) m.put("r" + k, LibroGuardiaUI.ConfigApp.get(CLAVES_RC_SYNC[k], ""));
        String ind = socio.trim().toUpperCase();
        m.put("ind", ind);
        String[] d = datosSocioConocido(ind);
        if (d == null) d = esCB ? new String[]{"", ind, "", "", ""} : new String[]{ind, "", "", "", ""};
        m.put("shf", d[0]); m.put("scb", d[1]); m.put("snom", d[2]); m.put("sqth", d[3]); m.put("sgrid", d[4]);
        return PREFIJO_CLAVE + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(codificar(m).getBytes(StandardCharsets.UTF_8));
    }

    private void mostrarClaveInvitacion(Component padre) { mostrarClaveInvitacion(padre, null); }

    /** Clave de invitación de un socio: cada socio tiene la suya, que solo vale con su indicativo. Siempre sale la misma para el mismo socio. */
    private void mostrarClaveInvitacion(Component padre, String socioElegido) {
        if (!syncActivo()) {
            JOptionPane.showMessageDialog(padre, "Primero activa \"Compartir con el radioclub\" (marca la casilla, elige dónde y pulsa Aceptar).\n"
                    + "Después vuelve aquí para sacar la clave.", "Clave de invitación", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String socio = socioElegido;
        if (socio == null || socio.isBlank()) {
            java.util.TreeSet<String> lista = new java.util.TreeSet<>();
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery("SELECT COALESCE(ind_hf,''), COALESCE(ind_cb,'') FROM socios")) {
                while (rs.next()) { String i = rs.getString(1).isBlank() ? rs.getString(2) : rs.getString(1); if (!i.isBlank() && !esIndicativoDelRadioclub(i)) lista.add(i.trim().toUpperCase()); }
            } catch (Exception ignored) { }
            JComboBox<String> cb = new JComboBox<>(lista.toArray(new String[0]));
            cb.setEditable(true);
            cb.setSelectedItem("");
            if (JOptionPane.showConfirmDialog(padre, new Object[]{"<html>Cada socio tiene su propia clave, que solo vale con su indicativo.<br>"
                            + "Elige el socio o escribe su indicativo (HF o, si no tiene, CB):</html>", cb},
                    "Clave de invitación", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) return;
            Object o = cb.getEditor().getItem();
            socio = o == null ? "" : o.toString().trim().toUpperCase();
            if (socio.isEmpty()) return;
        }
        if (esIndicativoDelRadioclub(socio)) {
            JOptionPane.showMessageDialog(padre, "Ese es un indicativo del radioclub, no de un socio.", "Clave de invitación", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        final String socioF = socio.trim().toUpperCase();
        boolean esCB = false;
        if (datosSocioConocido(socioF) == null) {   // no está en la lista de socios: ¿qué indicativo es?
            Object[] op = {"Amateur (HF)", "Banda Ciudadana (CB)"};
            int r = JOptionPane.showOptionDialog(padre, socioF + " no está todavía en la lista de socios.\n¿Es un indicativo amateur (HF) o de Banda Ciudadana (CB)?",
                    "Clave de invitación", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, op, op[0]);
            if (r < 0) return;
            esCB = r == 1;
        }
        String clave = generarClaveInvitacion(socioF, esCB);
        JTextArea t = new JTextArea(clave, 6, 50);
        t.setLineWrap(true);
        t.setEditable(false);
        JButton copiar = new JButton("Copiar");
        copiar.addActionListener(e -> {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(clave), null);
            copiar.setText("Copiada ✓");
        });
        JPanel p = new JPanel(new BorderLayout(6, 6));
        p.add(new JLabel("<html>Clave de invitación de <b>" + socioF + "</b> (solo vale con ese indicativo; para otro socio, saca otra).<br>"
                + "Pásasela (WhatsApp, correo…). La pega en Mi Estación → Radioclub → <b>Soy socio de un radioclub…</b> → <b>Pegar la clave de invitación…</b><br>"
                + "Sirve para todos sus ordenadores, y se le rellenan solos sus datos y los del radioclub.<br><br>"
                + (syncPorFtp() ? "<font color='#ff9a8a'>Lleva dentro la contraseña del FTP: no la publiques.</font>"
                : "Además, comparte con este socio la carpeta de Google Drive (permiso de Editor).") + "</html>"), BorderLayout.NORTH);
        p.add(new JScrollPane(t), BorderLayout.CENTER);
        JPanel abajo = new JPanel(new FlowLayout(FlowLayout.LEFT));
        abajo.add(copiar);
        p.add(abajo, BorderLayout.SOUTH);
        JOptionPane.showMessageDialog(padre, p, "Clave de invitación de " + socioF, JOptionPane.PLAIN_MESSAGE);
    }

    /** Al unirse con una clave: se crea (o se completa) el operador del socio y se apunta como socio. */
    private String crearOperadorDesdeInvitacion(java.util.SortedMap<String, String> inv) {
        String[] d = {inv.getOrDefault("shf", ""), inv.getOrDefault("scb", ""), inv.getOrDefault("snom", ""), inv.getOrDefault("sqth", ""), inv.getOrDefault("sgrid", "")};
        String id = app.idOperador(d);
        if (id.isEmpty()) id = inv.getOrDefault("ind", "").trim().toUpperCase();
        if (id.isEmpty()) return null;
        List<String> lista = app.obtenerListaOperadores();
        String k = "OPERADOR_FICHA_" + id + "_";
        String[] campos = {"HF", "CB", "NOMBRE", "QTH", "GRID"};
        if (!lista.contains(id)) { lista.add(id); app.guardarListaOperadores(lista); }
        for (int i = 0; i < 5; i++) if (LibroGuardiaUI.ConfigApp.get(k + campos[i], "").isBlank() && !d[i].isBlank()) LibroGuardiaUI.ConfigApp.put(k + campos[i], d[i].trim().toUpperCase());
        LibroGuardiaUI.ConfigApp.put(k + "SOCIO", "1");
        app.anadirOperadorCBAlDirectorio(app.leerDatosOperador(id));
        return id;
    }

    /** Pide la clave al socio y la comprueba. Devuelve sus datos o null. */
    java.util.SortedMap<String, String> pedirClaveInvitacion(Component padre) { return pedirClaveInvitacion(padre, null); }

    java.util.SortedMap<String, String> pedirClaveInvitacion(Component padre, String indicativoYaEscrito) {
        JTextArea t = new JTextArea(4, 50);
        t.setLineWrap(true);
        while (true) {
            int r = JOptionPane.showConfirmDialog(padre, new Object[]{"Pega aquí la clave de invitación del radioclub:", new JScrollPane(t)},
                    "Unirme con una clave", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (r != JOptionPane.OK_OPTION) return null;
            String txt = t.getText().replaceAll("\\s+", "");
            try {
                if (!txt.startsWith(PREFIJO_CLAVE)) throw new Exception();
                java.util.SortedMap<String, String> m = decodificar(new String(java.util.Base64.getUrlDecoder().decode(txt.substring(PREFIJO_CLAVE.length())), StandardCharsets.UTF_8));
                String pub = m.getOrDefault("pub", "");
                java.security.KeyFactory.getInstance("Ed25519").generatePublic(new java.security.spec.X509EncodedKeySpec(java.util.Base64.getDecoder().decode(pub)));
                if (!"FTP".equals(m.get("tipo")) && !"CARPETA".equals(m.get("tipo"))) throw new Exception();
                String ind = m.getOrDefault("ind", "");
                if (ind.isEmpty()) {
                    JOptionPane.showMessageDialog(padre, "Esa clave es de las antiguas (igual para todos).\n\n"
                            + "Ahora cada socio tiene su propia clave: pídele al radioclub la tuya.", "Unirme con una clave", JOptionPane.WARNING_MESSAGE);
                    return null;
                }
                Object tuInd = indicativoYaEscrito != null && !indicativoYaEscrito.isBlank() ? indicativoYaEscrito
                        : JOptionPane.showInputDialog(padre, "Esta clave es personal. Escribe tu indicativo (HF o CB):", "Unirme con una clave", JOptionPane.QUESTION_MESSAGE);
                if (tuInd == null) return null;
                String ti = tuInd.toString().trim().toUpperCase();
                if (ti.isEmpty() || !(ti.equals(ind) || ti.equalsIgnoreCase(m.getOrDefault("shf", "")) || ti.equalsIgnoreCase(m.getOrDefault("scb", "")))) {
                    JOptionPane.showMessageDialog(padre, "Esta clave no es para ese indicativo.\n\nCada socio tiene su propia clave: pídele al radioclub la tuya.",
                            "Unirme con una clave", JOptionPane.WARNING_MESSAGE);
                    return null;
                }
                return m;
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(padre, "Esa clave no es válida. Cópiala entera, desde \"" + PREFIJO_CLAVE + "\" hasta el final.",
                        "Unirme con una clave", JOptionPane.WARNING_MESSAGE);
            }
        }
    }

    /** Ordenadores que comparten con el radioclub (vistos en la carpeta), con la opción de expulsar o readmitir. */
    /**
     * Registro del radioclub: todo lo que se ha hecho en el radioclub, quién lo hizo, desde qué ordenador y cuándo.
     * Se saca de los ficheros firmados de la carpeta del radioclub, así que es el mismo en todos los ordenadores
     * y nadie puede borrarlo ni cambiarlo sin que se note: cada línea lleva la firma de su ordenador y aquí se comprueba.
     */
    private void abrirRegistroRadioclub(Component padre) {
        if (!syncActivo()) {
            JOptionPane.showMessageDialog(padre, "Primero activa \"Compartir con el radioclub\".", "Registro del radioclub", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String miPub;
        try { miPub = miPubB64(); } catch (Exception e) { return; }
        String rcPub = LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", "");
        // 1) Leer todas las líneas
        List<java.util.SortedMap<String, String>> lineas = new ArrayList<>();
        File[] fs = new File(carpetaBaseSync(LibroGuardiaUI.ConfigApp.get("RC_SYNC_CARPETA", "")), CARPETA_SYNC).listFiles((x, n) -> n.startsWith("disp_") && n.endsWith(".txt"));
        if (fs != null) for (File f : fs) {
            try {
                for (String l : java.nio.file.Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                    if (l.isBlank()) continue;
                    java.util.SortedMap<String, String> m = decodificar(l);
                    if (m.getOrDefault("t", "").isEmpty()) continue;
                    lineas.add(m);
                }
            } catch (Exception ignored) { }
        }
        lineas.sort((a, b) -> Long.compare(numeroLargo(a.get("f")), numeroLargo(b.get("f"))));
        // 2) Quién es cada ordenador (por su aviso de conexión) y nombres de los socios
        Map<String, String> personaDe = new HashMap<>(), equipoDe = new HashMap<>(), socioPorUuid = new HashMap<>();
        for (java.util.SortedMap<String, String> m : lineas) {
            java.util.SortedMap<String, String> d = decodificar(m.getOrDefault("d", ""));
            String dev = m.getOrDefault("dev", "");
            if ("HOLA".equals(m.get("t"))) {
                if (!d.getOrDefault("eq", "").isBlank()) equipoDe.put(dev, d.get("eq").trim().toUpperCase());
                String p = !d.getOrDefault("soc", "").isBlank() ? d.get("soc") : d.getOrDefault("op", "");
                if (!p.isBlank()) personaDe.put(dev, p.trim().toUpperCase());
            }
            if ("SOCIO".equals(m.get("t")) && !"1".equals(m.get("del"))) {
                String n = !d.getOrDefault("hf", "").isBlank() ? d.get("hf") : !d.getOrDefault("cb", "").isBlank() ? d.get("cb") : d.getOrDefault("nom", "");
                if (!n.isBlank()) socioPorUuid.put(m.getOrDefault("k", ""), n.trim().toUpperCase());
            }
        }
        if (System.getenv("COMPUTERNAME") != null && !System.getenv("COMPUTERNAME").isBlank()) equipoDe.putIfAbsent(miPub, System.getenv("COMPUTERNAME").trim().toUpperCase());
        if (app.operadorActual != null && !app.operadorActual.isBlank()) personaDe.putIfAbsent(miPub, app.operadorActual.trim().toUpperCase());
        Set<String> expulsados = new HashSet<>();
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT dev FROM rc_expulsados")) {
            while (rs.next()) expulsados.add(rs.getString(1));
        } catch (Exception ignored) { }
        // 3) Cada línea en palabras (de la más antigua a la más nueva, para saber si algo es nuevo o un cambio)
        Set<String> vistos = new HashSet<>();
        Set<String> rutinarios = Set.of("QSO", "CB", "HOLA", "OPER", "ACT");
        List<Object[]> filas = new ArrayList<>();   // fecha, quién, ordenador, qué, firma, tipo, f
        for (java.util.SortedMap<String, String> m : lineas) {
            String tipo = m.getOrDefault("t", ""), clave = m.getOrDefault("k", ""), dTxt = m.getOrDefault("d", ""), dev = m.getOrDefault("dev", "");
            boolean borrar = "1".equals(m.get("del"));
            long f = numeroLargo(m.get("f"));
            String msg = tipo + "\n" + clave + "\n" + f + "\n" + (borrar ? 1 : 0) + "\n" + dTxt + "\n" + m.getOrDefault("adm", "");
            boolean firmaBien = verificar(dev, msg, m.get("s"));
            boolean nuevo = vistos.add(tipo + "|" + clave);
            java.util.SortedMap<String, String> d = decodificar(dTxt);
            String que;
            switch (tipo) {
                case "SOCIO" -> que = borrar ? "Quitó al socio " + socioPorUuid.getOrDefault(clave, "")
                        : (nuevo ? "Añadió al socio " : "Cambió los datos del socio ") + String.join(" · ", textosNoVacios(
                        d.getOrDefault("num", "").equals("0") ? "" : "Nº " + d.getOrDefault("num", ""), d.getOrDefault("hf", ""), d.getOrDefault("cb", ""), d.getOrDefault("nom", "")));
                case "CUOTA" -> {
                    int b = clave.lastIndexOf('/');
                    String socio = b > 0 ? socioPorUuid.getOrDefault(clave.substring(0, b), "?") : "?", anio = b > 0 ? clave.substring(b + 1) : "";
                    que = borrar ? "Quitó la cuota " + anio + " de " + socio : "Marcó pagada la cuota " + anio + " de " + socio
                            + (d.getOrDefault("fecha", "").isBlank() ? "" : " (" + d.get("fecha") + ")");
                }
                case "CARGO" -> que = borrar ? "Quitó el cargo de " + d.getOrDefault("ind", "")
                        : "Puso a " + String.join(" ", textosNoVacios(d.getOrDefault("ind", ""), d.getOrDefault("nom", "").isBlank() ? "" : "(" + d.get("nom") + ")"))
                        + " como " + ("1".equals(d.getOrDefault("grado", "")) ? "Super Admin" : "0".equals(d.getOrDefault("grado", "")) ? "socio" : "Admin");
                case "VINC" -> que = borrar ? "Desactivó su cargo en un ordenador" : "Activó su cargo en este ordenador";
                case "EXPUL" -> que = (borrar ? "Volvió a admitir un ordenador de " : "Expulsó un ordenador de ") + personaDe.getOrDefault(clave, equipoDe.getOrDefault(clave, "?"))
                        + (d.getOrDefault("nota", "").isBlank() ? "" : " (" + d.get("nota") + ")");
                case "ROL" -> que = borrar ? "Quitó un papel" : "Cambió un papel" + (d.getOrDefault("rol", "").isBlank() ? "" : ": " + d.get("rol"));
                case "PERM" -> que = "Cambió lo que puede hacer cada papel (permisos)";
                case "CLAVETEMP" -> que = "Puso una contraseña temporal a " + clave;
                case "RCCLAVE" -> que = nuevo ? "Puso la contraseña del radioclub" : "Cambió la contraseña del radioclub";
                case "ADMIN" -> {
                    String pub = d.getOrDefault("pub", "");
                    String aQuien = personaDe.getOrDefault(pub, "") + (equipoDe.containsKey(pub) ? " (" + equipoDe.get(pub) + ")" : "");
                    que = nuevo ? "Se dio a conocer como PC Radioclub"
                            : !d.getOrDefault("prueba", "").isEmpty() ? "Se quedó con el PC Radioclub (con la contraseña del radioclub)"
                            : "Cedió el PC Radioclub a " + (aQuien.isBlank() ? "otro ordenador" : aQuien.trim());
                }
                case "RC" -> que = nuevo ? "Puso los datos del radioclub" : "Cambió los datos del radioclub";
                case "LOGO" -> que = borrar ? "Quitó el logo del radioclub" : nuevo ? "Puso el logo del radioclub" : "Cambió el logo del radioclub";
                case "ACT" -> que = (borrar ? "Borró la actividad " : nuevo ? "Creó la actividad " : "Cambió la actividad ") + d.getOrDefault("nombre", "");
                case "QSO" -> que = (borrar ? "Borró el contacto con " : nuevo ? "Anotó un contacto con " : "Cambió el contacto con ") + d.getOrDefault("ind", "")
                        + (d.getOrDefault("fecha", "").isBlank() ? "" : " (" + d.get("fecha") + " " + d.getOrDefault("hora", "") + ")");
                case "OPER" -> que = "Datos del operador " + clave;
                case "CB" -> que = (borrar ? "Quitó de BANDA CIUDADANA a " : "BANDA CIUDADANA: ") + clave;
                case "HOLA" -> que = "Se conectó";
                default -> que = tipo;
            }
            String quien;
            if (!rcPub.isEmpty() && rcPub.equals(dev)) quien = "PC Radioclub";
            else if (fueAdminEn(dev, f)) quien = "PC Radioclub (el anterior)";
            else quien = personaDe.getOrDefault(dev, "Desconocido");
            if (dev.equals(miPub)) quien += "  (este ordenador)";
            if (expulsados.contains(dev)) quien += "  [EXPULSADO]";
            filas.add(new Object[]{f, quien, equipoDe.getOrDefault(dev, ""), que, firmaBien ? "Correcta" : "NO VÁLIDA", tipo});
        }
        java.util.Collections.reverse(filas);   // lo más nuevo arriba

        // 4) Ventana
        JDialog d = new JDialog(SwingUtilities.getWindowAncestor(padre), "Registro del radioclub", Dialog.ModalityType.APPLICATION_MODAL);
        d.setLayout(new BorderLayout(0, 6));
        DefaultTableModel modelo = new DefaultTableModel(new Object[]{"Fecha y hora", "Quién", "Ordenador", "Qué hizo", "Firma"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        JTable tabla = new JTable(modelo);
        tabla.setRowHeight(22);
        tabla.setAutoCreateRowSorter(true);
        tabla.getColumnModel().getColumn(0).setPreferredWidth(130);
        tabla.getColumnModel().getColumn(1).setPreferredWidth(170);
        tabla.getColumnModel().getColumn(2).setPreferredWidth(120);
        tabla.getColumnModel().getColumn(3).setPreferredWidth(520);
        tabla.getColumnModel().getColumn(4).setPreferredWidth(80);
        tabla.setDefaultRenderer(Object.class, new javax.swing.table.DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, sel, foco, r, c);
                boolean mala = "NO VÁLIDA".equals(t.getValueAt(r, 4));
                if (!sel) comp.setForeground(mala ? new Color(255, 110, 90) : t.getForeground());
                return comp;
            }
        });
        JTextField txtBuscar = new JTextField(18);
        JCheckBox chkTodo = new JCheckBox("Ver también contactos, actividades y conexiones");
        chkTodo.setOpaque(false);
        JLabel lblCuenta = new JLabel();
        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm:ss");
        Runnable rellenar = () -> {
            modelo.setRowCount(0);
            String b = txtBuscar.getText().trim().toUpperCase();
            int malas = 0;
            for (Object[] x : filas) {
                if (!chkTodo.isSelected() && rutinarios.contains((String) x[5])) continue;
                String fecha = fmt.format(new java.util.Date((Long) x[0]));
                if (!b.isEmpty() && !(fecha + " " + x[1] + " " + x[2] + " " + x[3]).toUpperCase().contains(b)) continue;
                if ("NO VÁLIDA".equals(x[4])) malas++;
                modelo.addRow(new Object[]{fecha, x[1], x[2], x[3], x[4]});
            }
            lblCuenta.setText(modelo.getRowCount() + " anotaciones" + (malas > 0 ? "  ·  " + malas + " con la firma NO VÁLIDA (no se han aplicado)" : ""));
            lblCuenta.setForeground(malas > 0 ? new Color(255, 110, 90) : app.TEMA_AMBAR);
        };
        txtBuscar.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { rellenar.run(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { rellenar.run(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { rellenar.run(); }
        });
        chkTodo.addActionListener(e -> rellenar.run());
        rellenar.run();
        JPanel barra = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        barra.setBackground(app.TEMA_FONDO);
        barra.add(new JLabel("Buscar:"));
        barra.add(txtBuscar);
        barra.add(chkTodo);
        barra.add(lblCuenta);
        JLabel nota = new JLabel("<html>Todo lo que se ha hecho en el radioclub, sacado de los ficheros firmados de cada ordenador. "
                + "Es igual en todos los ordenadores y no se puede borrar ni cambiar: si alguien tocase un fichero, su firma saldría como NO VÁLIDA.</html>");
        nota.setFont(nota.getFont().deriveFont(11f));
        nota.setForeground(new Color(150, 170, 200));
        nota.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
        JPanel arriba = new JPanel(new BorderLayout());
        arriba.setBackground(app.TEMA_FONDO);
        arriba.add(barra, BorderLayout.NORTH);
        arriba.add(nota, BorderLayout.SOUTH);
        JButton bCerrar = app.cat.botonCtrl("Cerrar");
        bCerrar.addActionListener(e -> d.dispose());
        JPanel abajo = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        abajo.setBackground(app.TEMA_FONDO);
        abajo.add(bCerrar);
        d.add(arriba, BorderLayout.NORTH);
        d.add(new JScrollPane(tabla), BorderLayout.CENTER);
        d.add(abajo, BorderLayout.SOUTH);
        d.getContentPane().setBackground(app.TEMA_FONDO);
        Rectangle pantalla = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        d.setSize(Math.min(1100, pantalla.width - 20), Math.min(650, pantalla.height - 20));
        d.setLocationRelativeTo(padre);
        d.setVisible(true);
    }

    private static long numeroLargo(String s) {
        try { return Long.parseLong(s == null ? "0" : s.trim()); } catch (Exception e) { return 0; }
    }

    static List<String> textosNoVacios(String... t) {
        List<String> r = new ArrayList<>();
        for (String x : t) if (x != null && !x.isBlank()) r.add(x.trim());
        return r;
    }

    private void abrirOrdenadoresRadioclub(Component padre) {
        if (!syncActivo()) {
            JOptionPane.showMessageDialog(padre, "Primero activa \"Compartir con el radioclub\".", "Socios del radioclub", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String miPub;
        try { miPub = miPubB64(); } catch (Exception e) { return; }
        String rcPub = LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", "");
        // Ordenadores que hay en la carpeta del radioclub: dev -> operadores, último cambio y el operador que lo usa
        Map<String, java.util.TreeSet<String>> ops = new LinkedHashMap<>();
        Map<String, Long> ultimo = new HashMap<>();
        Map<String, String> operadorDe = new HashMap<>();
        Map<String, String> equipoDe = new HashMap<>();   // nombre del ordenador (Windows): así un ordenador reinstalado no cuenta como otro
        File[] fs = new File(carpetaBaseSync(LibroGuardiaUI.ConfigApp.get("RC_SYNC_CARPETA", "")), CARPETA_SYNC).listFiles((x, n) -> n.startsWith("disp_") && n.endsWith(".txt"));
        if (fs != null) for (File f : fs) {
            try {
                for (String l : java.nio.file.Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                    if (l.isBlank()) continue;
                    java.util.SortedMap<String, String> m = decodificar(l);
                    String dev = m.getOrDefault("dev", "");
                    if (dev.isEmpty()) continue;
                    ops.computeIfAbsent(dev, k -> new java.util.TreeSet<>());
                    try { ultimo.merge(dev, Long.parseLong(m.getOrDefault("f", "0")), Math::max); } catch (Exception ignored) { }
                    java.util.SortedMap<String, String> d = decodificar(m.getOrDefault("d", ""));
                    for (String k : new String[]{"op", "id"}) { String v = d.getOrDefault(k, ""); if (!v.isBlank()) ops.get(dev).add(v.trim().toUpperCase()); }
                    if ("HOLA".equals(m.get("t")) && !d.getOrDefault("eq", "").isBlank()) equipoDe.put(dev, d.get("eq").trim().toUpperCase());
                    if ("HOLA".equals(m.get("t")) && !d.getOrDefault("soc", "").isBlank()) operadorDe.put(dev, d.get("soc").trim().toUpperCase());
                    else if ("HOLA".equals(m.get("t")) && !d.getOrDefault("op", "").isBlank()) operadorDe.put(dev, d.get("op").trim().toUpperCase());
                }
            } catch (Exception ignored) { }
        }
        // Este ordenador también cuenta (con su operador actual)
        ops.computeIfAbsent(miPub, k -> new java.util.TreeSet<>());
        if (System.getenv("COMPUTERNAME") != null && !System.getenv("COMPUTERNAME").isBlank()) equipoDe.put(miPub, System.getenv("COMPUTERNAME").trim().toUpperCase());
        if (!LibroGuardiaUI.ConfigApp.get("RC_SOCIO_INVITADO", "").isEmpty()) operadorDe.put(miPub, LibroGuardiaUI.ConfigApp.get("RC_SOCIO_INVITADO", ""));
        else if (app.operadorActual != null && !app.operadorActual.isBlank()) operadorDe.put(miPub, app.operadorActual.trim().toUpperCase());
        Set<String> expulsados = new HashSet<>();
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT dev FROM rc_expulsados")) {
            while (rs.next()) expulsados.add(rs.getString(1));
        } catch (Exception ignored) { }
        // Socio -> sus ordenadores (un socio es una sola fila aunque tenga el programa en varios ordenadores)
        Map<String, List<String>> ordenadoresDe = new java.util.TreeMap<>();
        Runnable agrupar = () -> {
            ordenadoresDe.clear();
            for (Map.Entry<String, java.util.TreeSet<String>> e : ops.entrySet()) {
                String dev = e.getKey();
                if (dev.equals(rcPub)) continue;   // el PC Radioclub va arriba, aparte
                String socio = operadorDe.getOrDefault(dev, e.getValue().isEmpty() ? "" : e.getValue().first());
                if (socio.isEmpty() || esIndicativoDelRadioclub(socio)) continue;
                ordenadoresDe.computeIfAbsent(socio, k -> new ArrayList<>()).add(dev);
            }
        };
        agrupar.run();
        DefaultTableModel modelo = new DefaultTableModel(new Object[]{"Socio", "Ordenadores", "Último cambio", "Papel"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm");
        Runnable rellenar = () -> {
            modelo.setRowCount(0);
            Map<String, String[]> cargos = cargosPorSocio();
            Map<String, String> papelesSrv = papelesEnCarpeta() ? papelesEnCarpetaPorIndicativo() : papelesDelServidor() ? papelesActualesPorIndicativo() : null;
            for (Map.Entry<String, List<String>> e : ordenadoresDe.entrySet()) {
                String socio = e.getKey();
                long u = 0;
                boolean todosExpulsados = true;
                for (String dev : e.getValue()) { u = Math.max(u, ultimo.getOrDefault(dev, 0L)); if (!expulsados.contains(dev)) todosExpulsados = false; }
                String[] c = cargos.get(socio);
                String papel = todosExpulsados ? "EXPULSADO" : c == null ? "Socio" : ("1".equals(c[1]) ? "Super Admin" : "Admin")
                        + (cargoActivadoEn(c[0]) == 0 ? "  (sin activar)" : "");
                if (papelesSrv != null && !todosExpulsados) {   // papeles por persona: los dice el servidor
                    String ps = papelesSrv.getOrDefault(socio.toUpperCase(), "SOCIO");
                    papel = "SUPER".equals(ps) ? "Super Admin" : "ADMIN".equals(ps) ? "Admin" : "Socio";
                }
                Set<String> equipos = new HashSet<>();   // el mismo ordenador instalado otra vez cuenta una sola vez
                for (String dev : e.getValue()) equipos.add(equipoDe.getOrDefault(dev, dev));
                modelo.addRow(new Object[]{socio + (socio.equalsIgnoreCase(app.operadorActual) ? "  (tú)" : ""), equipos.size(), u == 0 ? "" : fmt.format(new java.util.Date(u)), papel});
            }
        };
        rellenar.run();
        JTable tabla = new JTable(modelo);
        tabla.setRowHeight(22);
        java.util.function.Supplier<String> socioElegido = () -> {
            int f = tabla.getSelectedRow();
            if (f < 0) {
                JOptionPane.showMessageDialog(tabla, "Elige primero un socio de la lista.", "Socios del radioclub", JOptionPane.INFORMATION_MESSAGE);
                return null;
            }
            return String.valueOf(modelo.getValueAt(tabla.convertRowIndexToModel(f), 0)).replace("  (tú)", "").trim();
        };

        // ---- Papeles: Super Admin (lo ponen el PC Radioclub y los Super Admin), Admin y Socio ----
        java.util.function.BiConsumer<String, Integer> ponerPapel = (socio, grado) -> {   // grado 1 = Super Admin, 2 = Admin, 0 = socio
            if (papelesDelServidor() || papelesEnCarpeta()) {
                // Papeles por persona: se cambian en la carpeta del radioclub (antes, en el servidor) y valen en todos los ordenadores de esa persona, sin contraseñas
                String nombreP = grado == 1 ? "Super Admin" : grado == 2 ? "Admin" : "socio";
                boolean tocaSuperSrv = grado == 1 || "SUPER".equals((papelesEnCarpeta() ? papelesEnCarpetaPorIndicativo() : papelesActualesPorIndicativo()).get(socio.toUpperCase()));
                if (tocaSuperSrv ? !tienePoderRadioclub() : !tengoPermiso("ADMINS")) {
                    JOptionPane.showMessageDialog(tabla, tocaSuperSrv ? "Los Super Admin solo los nombran y los quitan el PC Radioclub y otro Super Admin."
                            : "Tu papel en el radioclub no tiene permiso para nombrar o quitar Admins.", "Papeles", JOptionPane.INFORMATION_MESSAGE);
                    return;
                }
                if (JOptionPane.showConfirmDialog(tabla, "¿Poner a " + socio + " como " + nombreP + "?\n\n"
                                + (grado == 0 ? "Volverá a ser un socio normal (lo que hizo con su cargo sigue valiendo)."
                                : "El papel va con su cuenta de Bitácora 26: vale en cualquier ordenador en el que entre con ella.\n"
                                + "Lo que puede hacer un " + nombreP + " se decide en \"Gestionar permisos\"."),
                        "Papeles", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
                String nuevoP = grado == 1 ? "SUPER" : grado == 2 ? "ADMIN" : "SOCIO";
                String error = papelesEnCarpeta() ? ponerPapelEnCarpeta(socio, nuevoP) : ponerPapelEnServidor(socio, nuevoP);
                if (error != null) {
                    JOptionPane.showMessageDialog(tabla, "No se ha podido cambiar el papel de " + socio + ":\n" + error, "Papeles", JOptionPane.WARNING_MESSAGE);
                    return;
                }
                registrarCambio("Puso a " + socio + " como " + nombreP, "", "");
                rellenar.run();
                sincronizarPronto();
                return;
            }
            Map<String, String[]> cargos = cargosPorSocio();
            String[] actual = cargos.get(socio);
            boolean tocaSuper = grado == 1 || (actual != null && "1".equals(actual[1]));
            if (tocaSuper ? !tienePoderRadioclub() : !tengoPermiso("ADMINS")) {
                JOptionPane.showMessageDialog(tabla, tocaSuper ? "Los Super Admin solo los nombran y los quitan el PC Radioclub y otro Super Admin."
                        : "Tu papel en el radioclub no tiene permiso para nombrar o quitar Admins.", "Papeles", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            String nombrePapel = grado == 1 ? "Super Admin" : grado == 2 ? "Admin" : "socio";
            if (JOptionPane.showConfirmDialog(tabla, "¿Poner a " + socio + " como " + nombrePapel + "?\n\n"
                            + (grado == 0 ? "Volverá a ser un socio normal (lo que hizo con su cargo sigue valiendo)."
                            : "Lo que puede hacer un " + nombrePapel + " lo decide el PC Radioclub en \"Gestionar permisos\".\n"
                            + "El papel vale en todos sus ordenadores: en cada uno lo activará una vez con la contraseña del cargo."),
                    "Papeles", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
                if (grado == 0) {
                    if (actual == null) return;
                    try (PreparedStatement ps = conn.prepareStatement("DELETE FROM rc_cargos WHERE uuid = ?")) { ps.setString(1, actual[0]); ps.executeUpdate(); }
                    try (PreparedStatement ps = conn.prepareStatement("UPDATE rc_admins SET hasta = ? WHERE nota = ? AND hasta = 0")) {
                        ps.setLong(1, System.currentTimeMillis()); ps.setString(2, "CARGO:" + actual[0]); ps.executeUpdate();
                    }
                } else if (actual != null) {   // ya tenía cargo: solo cambia el papel (la contraseña del cargo sigue igual)
                    try (PreparedStatement ps = conn.prepareStatement("UPDATE rc_cargos SET grado = ? WHERE uuid = ?")) { ps.setInt(1, grado); ps.setString(2, actual[0]); ps.executeUpdate(); }
                    try (PreparedStatement ps = conn.prepareStatement("UPDATE rc_admins SET rol = ? WHERE nota = ? AND hasta = 0")) {
                        ps.setString(1, grado == 1 ? "SUPER" : "ADMIN"); ps.setString(2, "CARGO:" + actual[0]); ps.executeUpdate();
                    }
                } else {
                    char[] clave = pedirClaveNueva(tabla, "Contraseña del cargo de " + socio,
                            "<html>Pon una contraseña para el cargo de <b>" + socio + "</b>.<br>"
                                    + "Dásela a " + socio + ": la escribirá una sola vez en cada ordenador suyo para activar el cargo.</html>");
                    if (clave == null) return;
                    Object[] llaves = crearLlavesCargo(clave);
                    try (PreparedStatement ps = conn.prepareStatement("INSERT INTO rc_cargos (indicativo, nombre, grado, sal, clave, uuid, pub, priv, sal2) VALUES (?, ?, ?, '', '', ?, ?, ?, ?)")) {
                        ps.setString(1, socio); ps.setString(2, ""); ps.setInt(3, grado);
                        ps.setString(4, java.util.UUID.randomUUID().toString().replace("-", ""));
                        ps.setString(5, (String) llaves[0]); ps.setString(6, (String) llaves[1]); ps.setString(7, (String) llaves[2]);
                        ps.executeUpdate();
                    }
                }
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(tabla, "Error: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                return;
            }
            registrarCambio("Puso a " + socio + " como " + nombrePapel, "", "");
            rellenar.run();
            sincronizarPronto();
            if (grado != 0 && actual == null)
                JOptionPane.showMessageDialog(tabla, socio + " ya es " + nombrePapel + ".\n\nDale la contraseña del cargo. En cada uno de sus ordenadores, al entrar con su operador,\n"
                        + "el programa se la pedirá una vez (o desde \"Socios del radioclub…\" → \"Activar mi cargo…\").", "Papeles", JOptionPane.INFORMATION_MESSAGE);
        };
        JButton bSuper = new JButton("Hacer Super Admin"), bAdmin = new JButton("Hacer Admin"), bSocio = new JButton("Dejar en socio");
        bSuper.addActionListener(e -> { String s = socioElegido.get(); if (s != null) ponerPapel.accept(s, 1); });
        bAdmin.addActionListener(e -> { String s = socioElegido.get(); if (s != null) ponerPapel.accept(s, 2); });
        bSocio.addActionListener(e -> { String s = socioElegido.get(); if (s != null) ponerPapel.accept(s, 0); });

        // ---- Expulsar / readmitir: todos los ordenadores del socio ----
        java.util.function.Consumer<Boolean> cambiar = expulsar -> {
            String socio = socioElegido.get();
            if (socio == null) return;
            if (!tengoPermiso("EXPULSAR")) {
                JOptionPane.showMessageDialog(tabla, "Tu papel en el radioclub no tiene permiso para expulsar o readmitir socios.", "Expulsar", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            List<String> devs = ordenadoresDe.getOrDefault(socio, List.of());
            if (expulsar && devs.contains(miPub)) {
                JOptionPane.showMessageDialog(tabla, "No te puedes expulsar a ti mismo.", "Expulsar", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            if (expulsar && JOptionPane.showConfirmDialog(tabla, "¿Expulsar a " + socio + " (" + devs.size() + (devs.size() == 1 ? " ordenador" : " ordenadores") + ")?\n\n"
                            + "Desde ahora nadie aceptará sus cambios. Lo que ya hizo se queda.\n"
                            + "Si lo hacéis por seguridad, cambiad también la contraseña del FTP y pasad una clave nueva.",
                    "Expulsar", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar();
                 PreparedStatement ps = conn.prepareStatement(expulsar ? "INSERT OR REPLACE INTO rc_expulsados (dev, nota) VALUES (?, ?)" : "DELETE FROM rc_expulsados WHERE dev = ?")) {
                for (String dev : devs) {
                    ps.setString(1, dev);
                    if (expulsar) ps.setString(2, socio);
                    ps.executeUpdate();
                    if (expulsar) expulsados.add(dev); else expulsados.remove(dev);
                }
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(tabla, "Error: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                return;
            }
            registrarCambio((expulsar ? "Expulsó a " : "Readmitió a ") + socio, "", "");
            rellenar.run();
            sincronizarPronto();
        };
        JButton bExpulsar = new JButton("Expulsar"), bReadmitir = new JButton("Readmitir");
        bExpulsar.addActionListener(e -> cambiar.accept(true));
        bReadmitir.addActionListener(e -> cambiar.accept(false));

        // ---- Contraseña temporal para un operador que ha olvidado la suya ----
        JButton bTemp = new JButton("Contraseña temporal…");
        bTemp.addActionListener(e -> {
            if (!tengoPermiso("CLAVETEMP")) {
                JOptionPane.showMessageDialog(tabla, "Tu papel en el radioclub no tiene permiso para poner contraseñas temporales.", "Contraseña temporal", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            int f = tabla.getSelectedRow();
            String sugerido = f < 0 ? "" : String.valueOf(modelo.getValueAt(tabla.convertRowIndexToModel(f), 0)).replace("  (tú)", "").trim();
            Object op = JOptionPane.showInputDialog(tabla, "Indicativo del operador que ha olvidado su contraseña:", "Contraseña temporal",
                    JOptionPane.QUESTION_MESSAGE, null, null, sugerido);
            if (op == null || op.toString().isBlank()) return;
            String id = op.toString().trim().toUpperCase();
            String temporal = claveTemporalAleatoria();
            String sal = nuevaSal();
            long ahora = System.currentTimeMillis();
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar();
                 PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO rc_claves_temp (op, sal, hash, f) VALUES (?, ?, ?, ?)")) {
                ps.setString(1, id); ps.setString(2, sal); ps.setString(3, cifrarClave(temporal.toCharArray(), sal)); ps.setLong(4, ahora);
                ps.executeUpdate();
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(tabla, "Error: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                return;
            }
            ponerClaveTemporalLocal(id, sal, cifrarClave(temporal.toCharArray(), sal), ahora);   // por si el operador también está en este ordenador
            registrarCambio("Puso una contraseña temporal a " + id, "", "");
            sincronizarPronto();
            JTextField t = new JTextField(temporal, 12);
            t.setEditable(false);
            t.setFont(new Font(Font.MONOSPACED, Font.BOLD, 18));
            JOptionPane.showMessageDialog(tabla, new Object[]{"Contraseña temporal de " + id + ":", t,
                            "<html>Dásela a " + id + ". Le llegará a su ordenador al sincronizar.<br>"
                                    + "Al entrar con ella tendrá que poner una contraseña nueva. Solo vale una vez.</html>"},
                    "Contraseña temporal", JOptionPane.INFORMATION_MESSAGE);
        });

        // ---- Ceder el PC Radioclub a otro ordenador (solo si el actual se va a dejar de usar) ----
        JButton bCeder = new JButton("Ceder el PC Radioclub…");
        bCeder.addActionListener(e -> {
            String socio = socioElegido.get();
            if (socio == null) return;
            if (LibroGuardiaUI.ConfigApp.get("RADIOCLUB_CLAVE_VER", "").isEmpty()) {
                JOptionPane.showMessageDialog(tabla, "Antes de ceder el PC Radioclub hay que poner la contraseña del radioclub\n(en Configurar Radioclub).",
                        "Ceder el PC Radioclub", JOptionPane.WARNING_MESSAGE);
                return;
            }
            String dev = null;
            long mejor = -1;
            for (String dv : ordenadoresDe.getOrDefault(socio, List.of())) {
                if (expulsados.contains(dv) || dv.equals(miPub)) continue;
                long u = ultimo.getOrDefault(dv, 0L);
                if (u > mejor) { mejor = u; dev = dv; }
            }
            if (dev == null) {
                JOptionPane.showMessageDialog(tabla, socio + " no tiene ningún otro ordenador que pueda ser el PC Radioclub.", "Ceder el PC Radioclub", JOptionPane.WARNING_MESSAGE);
                return;
            }
            if (JOptionPane.showConfirmDialog(tabla, "¿Ceder el PC Radioclub al ordenador de " + socio + " (el último que ha usado)?\n\n"
                            + "• Ese ordenador pasará a ser el PC Radioclub (el maestro): lo podrá todo.\n"
                            + "• ESTE ordenador pasará a ser uno más.\n"
                            + "• Hazlo SOLO si este ordenador se va a dejar de usar. Cambiar el PC Radioclub a menudo\n"
                            + "  hace que los ordenadores de los socios no se pongan de acuerdo.\n\n"
                            + "Esto no se puede deshacer desde aquí.",
                    "Ceder el PC Radioclub", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
            if (pedirClaveRadioclub(tabla, "ceder el PC Radioclub") == null) return;
            String error = cederRadioclub(dev);
            if (error != null) {
                JOptionPane.showMessageDialog(tabla, "No se ha podido ceder: " + error, "Ceder el PC Radioclub", JOptionPane.ERROR_MESSAGE);
                return;
            }
            registrarCambio("Cedió el PC Radioclub al ordenador de " + socio, "", "");
            JOptionPane.showMessageDialog(tabla, "Hecho. Al sincronizar, ese ordenador será el PC Radioclub.\n\n"
                    + "Cierra ahora la ventana Configurar Radioclub con \"Cancelar\".", "Ceder el PC Radioclub", JOptionPane.INFORMATION_MESSAGE);
            Window w = SwingUtilities.getWindowAncestor(tabla);
            if (w != null) w.dispose();
        });
        // ---- Clave de invitación (es la misma para todos los socios): por si un socio la pierde y quiere otro ordenador ----
        JButton bClave = new JButton("Clave de invitación…");
        bClave.addActionListener(e -> {
            int f = tabla.getSelectedRow();
            mostrarClaveInvitacion(tabla, f < 0 ? null : String.valueOf(modelo.getValueAt(tabla.convertRowIndexToModel(f), 0)).replace("  (tú)", "").trim());
        });
        if (false) {   // (la clave de invitación ya no existe: el radioclub añade al socio por su cuenta)
            JPopupMenu menuSocio = new JPopupMenu();
            JMenuItem itClave = new JMenuItem("Ver la clave de invitación para este socio…");
            itClave.addActionListener(e -> { String s = socioElegido.get(); if (s != null) mostrarClaveInvitacion(tabla, s); });
            menuSocio.add(itClave);
            tabla.addMouseListener(new java.awt.event.MouseAdapter() {
                private void menu(java.awt.event.MouseEvent ev) {
                    if (!ev.isPopupTrigger()) return;
                    int f = tabla.rowAtPoint(ev.getPoint());
                    if (f < 0) return;
                    tabla.setRowSelectionInterval(f, f);
                    menuSocio.show(tabla, ev.getX(), ev.getY());
                }
                @Override public void mousePressed(java.awt.event.MouseEvent ev) { menu(ev); }
                @Override public void mouseReleased(java.awt.event.MouseEvent ev) { menu(ev); }
            });
        }
        JButton bPermisos = new JButton("Gestionar permisos…");
        bPermisos.addActionListener(e -> abrirGestionPermisos(tabla));
        JButton bActivar = new JButton("Activar mi cargo…");
        bActivar.addActionListener(e -> { activarMiCargo(tabla, true); rellenar.run(); });

        JPanel p = new JPanel(new BorderLayout(6, 6));
        boolean soyRC = esOrdenadorRadioclub();
        JPanel cajaRC = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        cajaRC.setBorder(BorderFactory.createTitledBorder("PC Radioclub (el maestro)" + (soyRC ? ": este ordenador" : "")));
        JTextField tHf = new JTextField(LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_HF", ""), 10), tCb = new JTextField(LibroGuardiaUI.ConfigApp.get("RADIOCLUB_IND_CB", ""), 10);
        tHf.setEditable(false);
        tCb.setEditable(false);
        cajaRC.add(new JLabel("Indicativo amateur:"));
        cajaRC.add(tHf);
        cajaRC.add(Box.createHorizontalStrut(12));
        cajaRC.add(new JLabel("Indicativo CB:"));
        cajaRC.add(tCb);
        String miPapel = soyRC ? "PC Radioclub" : switch (miRol()) { case "SUPER" -> "Super Admin"; case "ADMIN" -> "Admin"; default -> "Socio"; };
        JLabel explica = new JLabel("<html>Cada socio sale una sola vez, aunque tenga el programa en varios ordenadores. Tu papel aquí: <b>" + miPapel + "</b>.<br>"
                + "Lo que puede hacer cada papel (Super Admin, Admin y Socio) lo decide el PC Radioclub en <b>Gestionar permisos</b>.<br>"
                + "Si alguien deja el radioclub o hace cambios que no debe, expúlsalo.</html>");
        JPanel arribaOrd = new JPanel(new BorderLayout(0, 8));
        arribaOrd.add(cajaRC, BorderLayout.NORTH);
        arribaOrd.add(explica, BorderLayout.CENTER);
        p.add(arribaOrd, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(tabla);
        sp.setPreferredSize(new Dimension(640, 240));
        p.add(sp, BorderLayout.CENTER);
        JPanel bot = new JPanel(new GridLayout(0, 1, 0, 2));
        JPanel bot1 = new JPanel(new FlowLayout(FlowLayout.LEFT)), bot2 = new JPanel(new FlowLayout(FlowLayout.LEFT)), bot3 = new JPanel(new FlowLayout(FlowLayout.LEFT));
        if (soyRC || "SUPER".equals(miRol())) bot1.add(bSuper);   // Super Admin: los nombran el PC Radioclub y los Super Admin
        if (tengoPermiso("ADMINS")) { bot1.add(bAdmin); bot1.add(bSocio); }
        if (tengoPermiso("CLAVETEMP")) bot2.add(bTemp);
        if (tengoPermiso("EXPULSAR")) { bot2.add(bExpulsar); bot2.add(bReadmitir); }
        if (soyRC || "SUPER".equals(miRol())) bot3.add(bPermisos);
        if (tengoPermiso("INVITAR")) bot3.add(bClave);   // para unirse sin cuenta o sin servidor (7-dic-2026)
        if (soyRC) bot3.add(bCeder);
        if (!soyRC && miCargo() != null) bot3.add(bActivar);
        for (JPanel b : new JPanel[]{bot1, bot2, bot3}) if (b.getComponentCount() > 0) bot.add(b);
        p.add(bot, BorderLayout.SOUTH);
        JOptionPane.showMessageDialog(padre, p, "Socios del radioclub", JOptionPane.PLAIN_MESSAGE);
    }

    /** Ordenadores que fueron el del radioclub y hasta cuándo ("llave@fecha;..."): sus cambios de entonces siguen valiendo. */
    private static void anotarAdminAnterior(String pub, long hasta) {
        String lista = LibroGuardiaUI.ConfigApp.get("RC_ADMIN_ANTERIORES", "");
        for (String e : lista.split(";")) if (e.startsWith(pub + "@")) return;
        LibroGuardiaUI.ConfigApp.put("RC_ADMIN_ANTERIORES", (lista.isEmpty() ? "" : lista + ";") + pub + "@" + hasta);
    }

    private static boolean fueAdminEn(String pub, long f) {
        for (String e : LibroGuardiaUI.ConfigApp.get("RC_ADMIN_ANTERIORES", "").split(";")) {
            int k = e.lastIndexOf('@');
            if (k > 0 && e.substring(0, k).equals(pub)) {
                try { return f <= Long.parseLong(e.substring(k + 1)); } catch (Exception ignored) { }
            }
        }
        return false;
    }

    /** Se ha cedido el radioclub en esta sesión: la casilla "Este es el ordenador del radioclub" ya no vale. */
    private volatile boolean radioclubCedido = false;

    /**
     * Cede el papel de ordenador del radioclub a otro ordenador: se deja en la carpeta compartida una línea firmada
     * por este (el actual) diciendo cuál es el nuevo. Devuelve null si va bien, o el motivo.
     */
    private synchronized String cederRadioclub(String nuevoPub) { return cederRadioclub(nuevoPub, null); }

    private synchronized String cederRadioclub(String nuevoPub, String prueba) {
        try {
            java.security.KeyPair kp = llaveDispositivo();
            String miPub = java.util.Base64.getEncoder().encodeToString(kp.getPublic().getEncoded());
            boolean tomarlo = miPub.equals(nuevoPub);   // un administrador se queda con el papel (el del radioclub se ha estropeado)
            if (tomarlo ? !soySuperRC() : !esOrdenadorRadioclub()) return "este ordenador no puede hacerlo";
            if (tomarlo && esOrdenadorRadioclub()) return "este ya es el ordenador del radioclub";
            String adminAnterior = LibroGuardiaUI.ConfigApp.get("RC_ADMIN_PUB", "");
            String problema = prepararCarpetaSync(LibroGuardiaUI.ConfigApp.get("RC_SYNC_CARPETA", ""));
            if (problema != null) return problema;
            java.util.SortedMap<String, String> dm = new java.util.TreeMap<>();
            dm.put("pub", nuevoPub);
            if (tomarlo) {
                if (prueba == null) return "falta la contraseña del radioclub";
                dm.put("prueba", prueba);
            }
            String d = codificar(dm);
            long f = System.currentTimeMillis();
            String msg = "ADMIN\nADMIN\n" + f + "\n0\n" + d + "\nRADIOCLUB";
            java.util.SortedMap<String, String> linea = new java.util.TreeMap<>();
            linea.put("v", "1"); linea.put("t", "ADMIN"); linea.put("k", "ADMIN"); linea.put("f", String.valueOf(f));
            linea.put("del", "0"); linea.put("d", d); linea.put("dev", miPub); linea.put("adm", "RADIOCLUB");
            linea.put("s", firmar(kp.getPrivate(), msg));
            File fichero = new File(new File(carpetaBaseSync(LibroGuardiaUI.ConfigApp.get("RC_SYNC_CARPETA", "")), CARPETA_SYNC), miFicheroSync());
            java.nio.file.Files.write(fichero.toPath(), (codificar(linea) + "\n").getBytes(StandardCharsets.UTF_8),
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
                guardarVersion(conn, "ADMIN", "ADMIN", f, miPub);
                guardarPublicado(conn, "ADMIN", "ADMIN", d);
            }
            anotarAdminAnterior(adminAnterior, f);
            LibroGuardiaUI.ConfigApp.put("RC_ADMIN_PUB", nuevoPub);
            radioclubCedido = !tomarlo;
            sincronizarPronto();   // por FTP, así se sube ya
            return null;
        } catch (Exception ex) {
            return ex.getMessage() == null ? ex.toString() : ex.getMessage();
        }
    }

    /** Ventana con los datos del FTP del radioclub y un botón para probar la conexión. Devuelve null si se cancela. */
    private String[] pedirDatosFtp(Component padre, String[] actual) {
        return pedirDatosFtp(padre, actual, CARPETA_SYNC, "Datos del FTP del radioclub",
                "<html>Todos los del radioclub ponen los mismos datos. En la carpeta del servidor se crea<br>"
                        + "\"" + CARPETA_SYNC + "\". Ejemplo de servidor: ftp.miradioclub.es (sin \"ftp://\").</html>");
    }

    private String[] pedirDatosFtp(Component padre, String[] actual, String subcarpeta, String titulo, String textoNota) {
        JTextField txtServidor = new JTextField(actual[0], 22);
        JTextField txtPuerto = new JTextField(actual[1].isBlank() ? "21" : actual[1], 5);
        ((AbstractDocument) txtPuerto.getDocument()).setDocumentFilter(new DocumentFilter() {   // solo números
            @Override public void insertString(FilterBypass fb, int o, String t, AttributeSet a) throws BadLocationException { if (t != null && t.matches("\\d*")) super.insertString(fb, o, t, a); }
            @Override public void replace(FilterBypass fb, int o, int l, String t, AttributeSet a) throws BadLocationException { if (t == null || t.matches("\\d*")) super.replace(fb, o, l, t, a); }
        });
        JTextField txtUsuario = new JTextField(actual[2], 16);
        JPasswordField txtClave = new JPasswordField(actual[3], 16);
        JTextField txtCarpetaFtp = new JTextField(actual[4], 22);
        JCheckBox chkSeguro = new JCheckBox("Conexión segura (FTPS) — recomendable si el servidor la admite", "1".equals(actual[5]));
        JLabel lblPrueba = new JLabel(" ");
        JButton btnProbar = new JButton("Probar conexión");

        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        Object[][] filas = {{"Servidor:", txtServidor}, {"Puerto:", txtPuerto}, {"Usuario:", txtUsuario}, {"Contraseña:", txtClave}, {"Carpeta en el servidor:", txtCarpetaFtp}};
        int y = 0;
        for (Object[] f : filas) {
            g.gridy = y++; g.gridx = 0; g.weightx = 0;
            p.add(new JLabel((String) f[0]), g);
            g.gridx = 1; g.weightx = 1;
            p.add((Component) f[1], g);
        }
        g.gridy = y++; g.gridx = 0; g.gridwidth = 2;
        p.add(chkSeguro, g);
        JLabel nota = new JLabel(textoNota);
        nota.setFont(nota.getFont().deriveFont(11f));
        g.gridy = y++;
        p.add(nota, g);
        JPanel filaProbar = new JPanel(new BorderLayout(8, 0));
        filaProbar.add(btnProbar, BorderLayout.WEST);
        filaProbar.add(lblPrueba, BorderLayout.CENTER);
        g.gridy = y++;
        p.add(filaProbar, g);
        // Radioclubes autorizados: en vez de un FTP, el servidor de Bitácora 26 por https (con la cuenta de cada uno).
        // El botón SOLO lo ven los radioclubes que ya lo usan o que el servidor ha dicho que están autorizados
        // (Javier, 10-dic-2026: los demás no deben saber que existe esta opción).
        boolean autorizadoHttps = AlmacenB26.es(LibroGuardiaUI.ConfigApp.get("RC_FTP_SERVIDOR", ""))
                || "1".equals(LibroGuardiaUI.ConfigApp.get("RC_HTTPS_OK", "0"));
        if (CARPETA_SYNC.equals(subcarpeta) && autorizadoHttps) {
            JButton btnB26 = new JButton("Usar el servidor de Bitácora 26 (https)");
            btnB26.setToolTipText("<html>Solo para radioclubes autorizados por Bitácora 26.<br>Va cifrado, sin usuario ni contraseña del FTP:"
                    + "<br>cada socio entra con su cuenta de Bitácora 26.</html>");
            btnB26.addActionListener(ev -> {
                txtServidor.setText(AlmacenB26.SERVIDOR);
                txtPuerto.setText("443");
                txtUsuario.setText(AlmacenB26.USUARIO);
                txtClave.setText("");
                if (txtCarpetaFtp.getText().isBlank()) txtCarpetaFtp.setText("radioclub");
                chkSeguro.setSelected(true);
                lblPrueba.setForeground(app.TEMA_TEXTO);
                lblPrueba.setText("Pulsa «Probar conexión».");
            });
            g.gridy = y;
            p.add(btnB26, g);
        }

        java.util.function.Supplier<String[]> leer = () -> new String[]{
                txtServidor.getText().trim().replaceFirst("(?i)^ftps?://", "").replaceAll("/+$", ""),
                txtPuerto.getText().trim().isEmpty() ? "21" : txtPuerto.getText().trim(),
                txtUsuario.getText().trim(), new String(txtClave.getPassword()), txtCarpetaFtp.getText().trim(), chkSeguro.isSelected() ? "1" : "0"};
        btnProbar.addActionListener(ev -> {
            String[] d = leer.get();
            if (d[0].isEmpty()) { lblPrueba.setForeground(new Color(255, 110, 90)); lblPrueba.setText("Falta el servidor."); return; }
            btnProbar.setEnabled(false);
            lblPrueba.setForeground(app.TEMA_TEXTO);
            lblPrueba.setText("Conectando…");
            new Thread(() -> {
                String res;
                try (LibroGuardiaUI.FtpSimple f = CARPETA_SYNC.equals(subcarpeta) ? nuevoAlmacenRC(d[0], Integer.parseInt(d[1]), "1".equals(d[5]))
                        : new LibroGuardiaUI.FtpSimple(d[0], Integer.parseInt(d[1]), "1".equals(d[5]))) {
                    f.entrar(d[2], d[3]);
                    f.irACarpeta(d[4]);
                    f.irACarpeta(subcarpeta);
                    f.archivos();
                    res = null;
                } catch (Exception ex) {
                    res = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                }
                String fres = res;
                SwingUtilities.invokeLater(() -> {
                    btnProbar.setEnabled(true);
                    lblPrueba.setForeground(fres == null ? app.cat.VERDE_ENCENDIDO : new Color(255, 110, 90));
                    lblPrueba.setText(fres == null ? "Conexión correcta." : "<html><div style='width:280px'>" + fres + "</div></html>");
                });
            }, "ProbarFTP").start();
        });
        while (true) {
            int r = JOptionPane.showConfirmDialog(padre, p, titulo, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (r != JOptionPane.OK_OPTION) return null;
            String[] d = leer.get();
            if (d[0].isEmpty() || d[2].isEmpty()) {
                JOptionPane.showMessageDialog(padre, "Escribe como mínimo el servidor y el usuario.", "Datos del FTP", JOptionPane.WARNING_MESSAGE);
                continue;
            }
            return d;
        }
    }

    /** Archivo donde se guarda la copia del logo del radioclub (Documentos\\Libro de Guardia). */
    static File ficheroLogoRadioclub() {
        return new File(new File(LibroGuardiaUI.DatabaseManager.obtenerRutaActiva()).getParentFile(), "logo_radioclub.png");
    }

    private static final int LOGO_MAX_PIXELES = 300;
    private static final String TEXTO_REQUISITOS_LOGO =
            "Requisitos del logo:\n" +
            "• Formato PNG o JPG.\n" +
            "• Como máximo 300 × 300 píxeles.\n" +
            "• Con 72 ppp es suficiente (los ppp solo importan al imprimir).";

    /** Comprueba que el logo es PNG o JPG y no pasa de 300 x 300 píxeles. Devuelve el motivo del rechazo o null si vale. */
    private static String comprobarLogoRadioclub(File f) {
        if (f == null || !f.isFile()) return "• No se encuentra el archivo.";
        String nombreMin = f.getName().toLowerCase();
        if (!nombreMin.endsWith(".png") && !nombreMin.endsWith(".jpg") && !nombreMin.endsWith(".jpeg")) {
            return "• El archivo no es PNG ni JPG.";
        }
        try (javax.imageio.stream.ImageInputStream iis = ImageIO.createImageInputStream(f)) {
            java.util.Iterator<javax.imageio.ImageReader> lectores = ImageIO.getImageReaders(iis);
            if (iis == null || !lectores.hasNext()) return "• El archivo no es una imagen válida.";
            javax.imageio.ImageReader lector = lectores.next();
            try {
                String formato = lector.getFormatName();
                if (!"png".equalsIgnoreCase(formato) && !"jpeg".equalsIgnoreCase(formato) && !"jpg".equalsIgnoreCase(formato)) {
                    return "• El archivo no es PNG ni JPG de verdad (solo tiene el nombre).";
                }
                lector.setInput(iis);
                int an = lector.getWidth(0), al = lector.getHeight(0);
                if (an > LOGO_MAX_PIXELES || al > LOGO_MAX_PIXELES) {
                    return "• La imagen mide " + an + " × " + al + " píxeles y el máximo es "
                            + LOGO_MAX_PIXELES + " × " + LOGO_MAX_PIXELES + ".";
                }
            } finally {
                lector.dispose();
            }
        } catch (Exception e) {
            return "• No se pudo leer la imagen (" + e.getMessage() + ").";
        }
        return null;
    }

    /** Muestra el logo del radioclub en la cabecera (si hay radioclub y logo). El hueco se mantiene siempre. */
    void cargarLogoRadioclub() {
        if (app.lblLogoRC == null) return;
        app.lblLogoRC.setIcon(null);
        File f = ficheroLogoRadioclub();
        if (!radioclubConfigurado() || !f.isFile()) return;
        try {
            BufferedImage img = ImageIO.read(f);
            if (img == null) return;
            Dimension caja = PantallaVfo.CAJA_LOGO;   // 2.46: apaisada (los logotipos ovalados o anchos se ven más grandes)
            double escala = Math.min(caja.getWidth() / img.getWidth(), caja.getHeight() / img.getHeight());
            int an = Math.max(1, (int) Math.round(img.getWidth() * escala));
            int al = Math.max(1, (int) Math.round(img.getHeight() * escala));
            app.lblLogoRC.setIcon(new ImageIcon(img.getScaledInstance(an, al, Image.SCALE_SMOOTH)));
        } catch (Exception e) {
            System.err.println("No se pudo cargar el logo del radioclub: " + e.getMessage());
        }
    }

    // =================== FIN RADIOCLUB ===================
}
