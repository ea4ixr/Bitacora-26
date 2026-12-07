import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Claves de los servicios online cifradas con la contraseña del operador (7-dic-2026, versión 1.91).
 *
 * Las contraseñas y claves de QRZ.com, LoTW, eQSL, Club Log, HRDLog, HamQTH y los clusters de cada operador se
 * guardan cifradas (AES-GCM) en config.properties. Así viajan cifradas a «mis ordenadores» por Google Drive.
 * La llave sale de la contraseña del operador (PBKDF2). Cada ordenador la recuerda en una carpeta de Windows que
 * no se sincroniza (%LOCALAPPDATA%\LibroGuardia), así que la contraseña solo se pide al cambiar de operador o la
 * primera vez en un ordenador. Si se olvida la contraseña y se pone una nueva sin saber la anterior, las claves
 * cifradas no se pueden recuperar: se avisa de qué servicios hay que volver a rellenar.
 */
final class ClavesServicios {
    private ClavesServicios() { }

    static final String PREFIJO = "B26C1:";
    private static final String SAL = "B26-SERVICIOS-1";

    /** Datos secretos de cada operador (SERVICIOS_<operador>_<dato>) y el servicio al que pertenecen. */
    private static final Map<String, String> SECRETAS = new LinkedHashMap<>();
    static {
        SECRETAS.put("QRZ_API_KEY", "QRZ.com (clave API)");
        SECRETAS.put("EQSL_PWD", "eQSL (contraseña)");
        SECRETAS.put("CLUBLOG_PWD", "Club Log (contraseña de aplicación)");
        SECRETAS.put("HRDLOG_CODE", "HRDLog (código)");
        SECRETAS.put("HAMQTH_PWD", "HamQTH (contraseña)");
        SECRETAS.put("LOTW_PWD", "LoTW (contraseña)");
        SECRETAS.put("CLUSTER_URE_PWD", "Cluster URE (contraseña)");
        SECRETAS.put("CLUSTER_DXFUN_PWD", "Cluster DXFun (contraseña)");
    }

    private static final Map<String, SecretKey> enMemoria = new ConcurrentHashMap<>();

    static boolean esSecreta(String dato) { return dato != null && SECRETAS.containsKey(dato); }

    static boolean cifrado(String v) { return v != null && v.startsWith(PREFIJO); }

    private static String nombre(String op, String dato) { return "SERVICIOS_" + op.trim().toUpperCase() + "_" + dato; }

    // ------------------------------------------------------------------ la llave de cada operador en este ordenador

    private static File ficheroLlaves() {
        String base = System.getenv("LOCALAPPDATA");
        File d = (base != null && !base.isBlank()) ? new File(base, "LibroGuardia")
                : new File(System.getProperty("user.home"), "AppData" + File.separator + "Local" + File.separator + "LibroGuardia");
        d.mkdirs();
        return new File(d, "claves_servicios.properties");
    }

    private static synchronized Properties llavesGuardadas() {
        Properties p = new Properties();
        File f = ficheroLlaves();
        if (f.isFile()) try (java.io.FileInputStream i = new java.io.FileInputStream(f)) { p.load(i); } catch (Exception ignored) { }
        return p;
    }

    private static synchronized void guardarLlaves(Properties p) {
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(ficheroLlaves())) {
            p.store(o, "Llaves de las claves de los servicios de cada operador en este ordenador (no se sincroniza)");
        } catch (Exception ignored) { }
    }

    private static SecretKey llave(String op) {
        String k = op.trim().toUpperCase();
        SecretKey s = enMemoria.get(k);
        if (s != null) return s;
        String b = llavesGuardadas().getProperty(k);
        if (b == null || b.isEmpty()) return null;
        try {
            s = new SecretKeySpec(Base64.getDecoder().decode(b), "AES");
            enMemoria.put(k, s);
            return s;
        } catch (Exception e) {
            return null;
        }
    }

    private static void recordar(String op, SecretKey s) {
        String k = op.trim().toUpperCase();
        enMemoria.put(k, s);
        Properties p = llavesGuardadas();
        p.setProperty(k, Base64.getEncoder().encodeToString(s.getEncoded()));
        guardarLlaves(p);
    }

    private static void olvidar(String op) {
        String k = op.trim().toUpperCase();
        enMemoria.remove(k);
        Properties p = llavesGuardadas();
        if (p.remove(k) != null) guardarLlaves(p);
    }

    static SecretKey derivar(char[] clave) {
        try {
            PBEKeySpec spec = new PBEKeySpec(clave, SAL.getBytes(StandardCharsets.UTF_8), 120_000, 256);
            byte[] b = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            spec.clearPassword();
            return new SecretKeySpec(b, "AES");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ cifrar y descifrar

    static String cifrar(SecretKey k, String texto) {
        try {
            byte[] iv = new byte[12];
            new java.security.SecureRandom().nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, k, new GCMParameterSpec(128, iv));
            byte[] ct = c.doFinal(texto.getBytes(StandardCharsets.UTF_8));
            byte[] todo = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, todo, 0, iv.length);
            System.arraycopy(ct, 0, todo, iv.length, ct.length);
            return PREFIJO + Base64.getEncoder().encodeToString(todo);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** null si no se puede descifrar con esa llave. */
    static String descifrar(SecretKey k, String v) {
        if (k == null || !cifrado(v)) return null;
        try {
            byte[] todo = Base64.getDecoder().decode(v.substring(PREFIJO.length()));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, k, new GCMParameterSpec(128, todo, 0, 12));
            return new String(c.doFinal(todo, 12, todo.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * La llave que este ordenador recuerda para el operador, si todavía vale (abre todas sus claves cifradas).
     * null si no la recuerda o es de una contraseña anterior. (Para crear el código de recuperación sin pedir la contraseña.)
     */
    static SecretKey llaveValida(String op) {
        if (op == null || op.isBlank()) return null;
        SecretKey k = llave(op);
        if (k == null) return null;
        for (String d : SECRETAS.keySet()) {
            String v = LibroGuardiaUI.ConfigApp.get(nombre(op, d), "");
            if (cifrado(v) && descifrar(k, v) == null) return null;
        }
        return k;
    }

    /** Recuperación con el código: se usa esta llave si abre todas las claves cifradas (y este ordenador la recuerda). */
    static boolean usarLlave(String op, byte[] b) {
        if (op == null || op.isBlank() || b == null || b.length != 32) return false;
        SecretKey k = new SecretKeySpec(b.clone(), "AES");
        for (String d : SECRETAS.keySet()) {
            String v = LibroGuardiaUI.ConfigApp.get(nombre(op, d), "");
            if (cifrado(v) && descifrar(k, v) == null) return false;
        }
        recordar(op, k);
        return true;
    }

    /** Algo cifrado con la llave del operador (la de su contraseña). null si este ordenador no la tiene. */
    static String cifrarConLlave(String op, String texto) {
        SecretKey k = op == null || op.isBlank() ? null : llave(op);
        return k == null ? null : cifrar(k, texto);
    }

    /** Lo contrario: null si este ordenador no tiene la llave del operador o no es la buena. */
    static String descifrarConLlave(String op, String v) {
        return op == null || op.isBlank() ? null : descifrar(llave(op), v);
    }

    // ------------------------------------------------------------------ lo que usa el programa

    /** El valor que se usa de verdad: si está cifrado se descifra (sin la llave de este operador, vacío). */
    static String leer(String op, String dato, String v) {
        if (!cifrado(v)) return v;
        if (op == null || op.isBlank()) return "";
        SecretKey k = llave(op);
        String r = descifrar(k, v);
        if (r == null && k != null) olvidar(op);   // la llave de aquí ya no vale (se cambió la contraseña en otro ordenador)
        return r == null ? "" : r;
    }

    /** Lo que se guarda en la configuración: los datos secretos, cifrados si este ordenador tiene la llave del operador. */
    static String paraGuardar(String op, String dato, String v) {
        if (!esSecreta(dato) || v == null || v.isEmpty() || cifrado(v) || op == null || op.isBlank()) return v;
        SecretKey k = llave(op);
        return k == null ? v : cifrar(k, v);
    }

    /** ¿Este operador tiene claves de servicios y este ordenador aún no tiene su llave (o ya no vale)? */
    static boolean faltaLlave(String op) {
        if (op == null || op.isBlank()) return false;
        boolean hay = false;
        for (String d : SECRETAS.keySet()) {
            String v = LibroGuardiaUI.ConfigApp.get(nombre(op, d), "");
            if (v == null || v.isEmpty()) continue;
            hay = true;
            if (cifrado(v)) {
                SecretKey k = llave(op);
                if (k == null || descifrar(k, v) == null) return true;
            }
        }
        return hay && llave(op) == null;
    }

    /**
     * El operador ha entrado con su contraseña buena: se recuerda la llave en este ordenador y se cifran las claves que
     * aún estuvieran sin cifrar. Si alguna clave está cifrada con otra contraseña (por ejemplo, se cambió en otro
     * ordenador y aquí todavía no ha llegado la nueva), NO se toca nada ni se borra: se volverá a pedir más adelante.
     * Las claves solo se dan por perdidas al poner una contraseña nueva sin saber la anterior (cambioDeClave).
     */
    static void aprender(String op, char[] clave) {
        if (op == null || op.isBlank() || clave == null || clave.length == 0) return;
        SecretKey k = derivar(clave);
        for (String d : SECRETAS.keySet()) {
            String v = LibroGuardiaUI.ConfigApp.get(nombre(op, d), "");
            if (cifrado(v) && descifrar(k, v) == null) return;   // esta contraseña no es la de las claves: no se recuerda
        }
        for (String d : SECRETAS.keySet()) {
            String n = nombre(op, d), v = LibroGuardiaUI.ConfigApp.get(n, "");
            if (v != null && !v.isEmpty() && !cifrado(v)) LibroGuardiaUI.ConfigApp.put(n, cifrar(k, v));
        }
        recordar(op, k);
    }

    /**
     * Se ha puesto una contraseña nueva al operador: las claves se vuelven a cifrar con ella. Si este ordenador no
     * sabía la anterior (contraseña olvidada) y había claves cifradas con ella, se pierden y se avisa.
     */
    static void cambioDeClave(String op, char[] nueva) {
        if (op == null || op.isBlank() || nueva == null || nueva.length == 0) return;
        SecretKey vieja = llave(op), k = derivar(nueva);
        List<String> perdidas = new ArrayList<>();
        for (Map.Entry<String, String> e : SECRETAS.entrySet()) {
            String n = nombre(op, e.getKey()), v = LibroGuardiaUI.ConfigApp.get(n, "");
            if (v == null || v.isEmpty()) continue;
            String claro = cifrado(v) ? descifrar(vieja, v) : v;
            if (claro == null && cifrado(v)) claro = descifrar(k, v);   // ya estaba con la nueva (llegó de otro ordenador)
            if (claro == null) { perdidas.add(e.getValue()); LibroGuardiaUI.ConfigApp.put(n, ""); continue; }
            String nuevo = cifrar(k, claro);
            if (!cifrado(v) || descifrar(k, v) == null) LibroGuardiaUI.ConfigApp.put(n, nuevo);
        }
        recordar(op, k);
        avisar(op, perdidas);
    }

    private static void avisar(String op, List<String> perdidas) {
        if (perdidas.isEmpty()) return;
        String texto = "Las claves de estos servicios de " + op.trim().toUpperCase() + " estaban protegidas con una contraseña anterior\n"
                + "que ya no se sabe, así que no se han podido recuperar:\n\n  • " + String.join("\n  • ", perdidas)
                + "\n\nVuelve a escribirlas en Mi Estación → Servicios online.";
        SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(null, texto, "Claves de los servicios online", JOptionPane.WARNING_MESSAGE));
    }
}
