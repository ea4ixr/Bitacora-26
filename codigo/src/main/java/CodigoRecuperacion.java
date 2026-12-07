import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Código de recuperación de la contraseña del operador (7-dic-2026, versión 1.93).
 *
 * Sirve para poner una contraseña nueva si se olvida la de siempre, SIN necesitar el servidor y sin perder las
 * claves de los servicios online. Cómo funciona:
 *  - Al crearlo se hace una pareja de llaves (RSA). La llave privada se guarda cifrada con el código (que solo
 *    conoce la persona: se le enseña una vez y, si tiene cuenta, el servidor se lo manda al correo sin guardarlo).
 *  - Cada vez que se pone (o se escribe bien) una contraseña, se guarda también «cerrada» con la llave pública, junto
 *    con la llave de las claves de los servicios. Para abrirlas hace falta la privada, es decir, el código.
 *  - 1.94: el código se puede crear sin pedir la contraseña, con la llave de los servicios que este ordenador ya
 *    recuerda; la contraseña se cierra después, la próxima vez que se escriba (formato R2; el R1 de la 1.93 sigue valiendo).
 *  - Todo va en un solo dato de la configuración (OPERADOR_FICHA_<op>_RECUPERAR), que viaja a «mis ordenadores»
 *    como el resto de la ficha del operador. Así el código vale en todos sus ordenadores.
 * Con el código se abre la contraseña anterior: con ella se recuperan las claves de los servicios (y se cambia
 * también la de la cuenta de Bitácora 26 si hay conexión).
 */
final class CodigoRecuperacion {
    private CodigoRecuperacion() { }

    private static final String VERSION = "R2", VERSION_ANTIGUA = "R1";
    /** Letras y números que no se confunden al leerlos o dictarlos (sin O/0 ni I/1). */
    private static final String LETRAS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final String RSA = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding";
    private static final OAEPParameterSpec OAEP = new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT);

    /** La contraseña con la que se ha entrado en esta sesión (solo en memoria, nunca en disco). */
    private static final Map<String, char[]> sesion = new ConcurrentHashMap<>();

    private static String id(String op) { return op == null ? "" : op.trim().toUpperCase(); }

    private static String nombre(String op) { return "OPERADOR_FICHA_" + id(op) + "_RECUPERAR"; }

    /** ¿Este operador ya tiene código de recuperación? */
    static boolean tiene(String op) { return partes(op) != null; }

    /** Lo que se saca con el código: la contraseña anterior y/o la llave de las claves de los servicios (cualquiera puede faltar). */
    static final class Abierto {
        final char[] clave;
        final byte[] llave;
        Abierto(char[] clave, byte[] llave) { this.clave = clave; this.llave = llave; }
    }

    // ------------------------------------------------------------------ contraseña de la sesión

    /** Se ha entrado (o se ha puesto) esta contraseña: se recuerda mientras el programa esté abierto. */
    static void sesion(String op, char[] clave) {
        if (id(op).isEmpty() || clave == null || clave.length == 0) return;
        sesion.put(id(op), clave.clone());
    }

    /** La contraseña de esta sesión, o null si en esta sesión no se ha escrito. */
    static char[] claveDeSesion(String op) {
        char[] c = sesion.get(id(op));
        return c == null ? null : c.clone();
    }

    // ------------------------------------------------------------------ crear y mantener

    /**
     * Crea un código nuevo para el operador (el anterior deja de valer) y guarda dentro la contraseña actual (si se sabe)
     * y la llave de las claves de los servicios (si se sabe). Devuelve el código, como ABCD-EFGH-JKLM.
     */
    static String crear(String op, char[] claveActual, SecretKey llaveServicios) throws Exception {
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            if (i > 0 && i % 4 == 0) sb.append('-');
            sb.append(LETRAS.charAt(r.nextInt(LETRAS.length())));
        }
        String codigo = sb.toString();
        byte[] sal = new byte[16];
        r.nextBytes(sal);
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048, r);
        KeyPair par = g.generateKeyPair();
        String privada = cifrarAes(llaveDelCodigo(codigo, sal), par.getPrivate().getEncoded());
        String pub = Base64.getEncoder().encodeToString(par.getPublic().getEncoded());
        String cerrada = "", llave = "", marca = "";
        if (claveActual != null && claveActual.length > 0) {
            cerrada = cerrar(par.getPublic(), bytes(claveActual));
            llave = cerrar(par.getPublic(), ClavesServicios.derivar(claveActual).getEncoded());
            marca = marcaDeClave(op);
        } else if (llaveServicios != null) {
            llave = cerrar(par.getPublic(), llaveServicios.getEncoded());
        }
        LibroGuardiaUI.ConfigApp.put(nombre(op), String.join("|", VERSION, Base64.getEncoder().encodeToString(sal), pub, privada, cerrada, llave, marca));
        return codigo;
    }

    /**
     * Se ha puesto una contraseña nueva, o se ha escrito bien: se recuerda en la sesión y, si el código no la tiene
     * (o tiene otra anterior), se guarda cerrada con la llave pública junto con la llave de los servicios.
     */
    static void claveConocida(String op, char[] clave) {
        if (clave == null || clave.length == 0) return;
        sesion(op, clave);
        try {
            String[] p = partes(op);
            if (p == null) return;
            String marca = marcaDeClave(op);
            if (!p[4].isEmpty() && !marca.isEmpty() && marca.equals(p[6])) return;   // ya tiene esta misma contraseña
            PublicKey pub = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(p[2])));
            p[0] = VERSION;
            p[4] = cerrar(pub, bytes(clave));
            p[5] = cerrar(pub, ClavesServicios.derivar(clave).getEncoded());
            p[6] = marca;
            LibroGuardiaUI.ConfigApp.put(nombre(op), String.join("|", p));
        } catch (Exception e) {
            System.out.println("[Recuperación] no se ha podido guardar la contraseña: " + e);
        }
    }

    /** Qué contraseña tiene ahora el operador (su huella guardada, que ya está en la configuración): para no repetir. */
    private static String marcaDeClave(String op) {
        String h = LibroGuardiaUI.ConfigApp.get("OPERADOR_FICHA_" + id(op) + "_CLAVE", "");
        return h == null ? "" : h.replace("|", "");
    }

    // ------------------------------------------------------------------ usar el código

    /** Con el código: lo que guarda (contraseña anterior y/o llave de los servicios). null si el código no es el bueno. */
    static Abierto abrir(String op, String codigoEscrito) {
        try {
            String[] p = partes(op);
            if (p == null) return null;
            String codigo = normalizar(codigoEscrito);
            if (codigo == null) return null;
            byte[] priv = descifrarAes(llaveDelCodigo(codigo, Base64.getDecoder().decode(p[1])), p[3]);
            if (priv == null) return null;
            PrivateKey k = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(priv));
            Arrays.fill(priv, (byte) 0);
            char[] clave = null;
            byte[] llave = null;
            if (!p[4].isEmpty()) {
                byte[] b = abrirRsa(k, p[4]);
                CharBuffer cb = StandardCharsets.UTF_8.decode(ByteBuffer.wrap(b));
                clave = Arrays.copyOf(cb.array(), cb.limit());
                Arrays.fill(b, (byte) 0);
            }
            if (!p[5].isEmpty()) llave = abrirRsa(k, p[5]);
            return new Abierto(clave, llave);
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] abrirRsa(PrivateKey k, String v) throws Exception {
        Cipher c = Cipher.getInstance(RSA);
        c.init(Cipher.DECRYPT_MODE, k, OAEP);
        return c.doFinal(Base64.getDecoder().decode(v));
    }

    /** El código tal como lo escribe la persona (con o sin guiones, en minúsculas…) → ABCD-EFGH-JKLM, o null. */
    static String normalizar(String escrito) {
        if (escrito == null) return null;
        String s = escrito.toUpperCase().replaceAll("[^A-Z0-9]", "");
        if (s.length() != 12) return null;
        for (char ch : s.toCharArray()) if (LETRAS.indexOf(ch) < 0) return null;
        return s.substring(0, 4) + "-" + s.substring(4, 8) + "-" + s.substring(8);
    }

    // ------------------------------------------------------------------ por dentro

    /** Siempre 7 partes: versión | sal | pública | privada cifrada | contraseña cerrada | llave cerrada | marca. */
    private static String[] partes(String op) {
        String v = LibroGuardiaUI.ConfigApp.get(nombre(op), "");
        if (v == null) return null;
        String[] p = v.split("\\|", -1);
        if (v.startsWith(VERSION + "|") && p.length == 7) return p;
        if (v.startsWith(VERSION_ANTIGUA + "|") && p.length == 5) return new String[]{VERSION_ANTIGUA, p[1], p[2], p[3], p[4], "", ""};   // de la 1.93
        return null;
    }

    private static byte[] bytes(char[] clave) {
        ByteBuffer bb = StandardCharsets.UTF_8.encode(CharBuffer.wrap(clave));
        return Arrays.copyOf(bb.array(), bb.limit());
    }

    private static String cerrar(PublicKey pub, byte[] b) throws Exception {
        Cipher c = Cipher.getInstance(RSA);
        c.init(Cipher.ENCRYPT_MODE, pub, OAEP);
        String r = Base64.getEncoder().encodeToString(c.doFinal(b));
        Arrays.fill(b, (byte) 0);
        return r;
    }

    private static SecretKey llaveDelCodigo(String codigo, byte[] sal) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(codigo.toCharArray(), sal, 120_000, 256);
        byte[] b = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        spec.clearPassword();
        return new SecretKeySpec(b, "AES");
    }

    private static String cifrarAes(SecretKey k, byte[] datos) throws Exception {
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, k, new GCMParameterSpec(128, iv));
        byte[] ct = c.doFinal(datos);
        byte[] todo = new byte[iv.length + ct.length];
        System.arraycopy(iv, 0, todo, 0, iv.length);
        System.arraycopy(ct, 0, todo, iv.length, ct.length);
        return Base64.getEncoder().encodeToString(todo);
    }

    /** null si la llave no es la buena (código equivocado). */
    private static byte[] descifrarAes(SecretKey k, String v) {
        try {
            byte[] todo = Base64.getDecoder().decode(v);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, k, new GCMParameterSpec(128, todo, 0, 12));
            return c.doFinal(todo, 12, todo.length - 12);
        } catch (Exception e) {
            return null;
        }
    }
}
