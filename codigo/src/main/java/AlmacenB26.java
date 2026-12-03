import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Los archivos del radioclub en el servidor de Bitácora 26, por https, como si fuera un FTP más.
 *
 * Se usa cuando en «Datos del FTP del radioclub» el servidor es «https://bitacora26.es». Así toda la sincronización
 * (traer lo nuevo, subir lo de este ordenador, diplomas y copias) sigue igual que con un FTP, pero:
 *  - todo va cifrado (https) y por el puerto de las páginas web, que no se bloquea en ningún sitio;
 *  - no hay usuario ni contraseña del FTP: cada petición va firmada con la llave de este ordenador y su cuenta,
 *    y el servidor comprueba en cada una que es el PC Radioclub o un socio de alta;
 *  - si al socio le quitan del radioclub, deja de poder leer y escribir al momento.
 * Solo lo pueden usar los radioclubes autorizados en el servidor (el servidor lo paga EA4IXR).
 */
class AlmacenB26 extends LibroGuardiaUI.FtpSimple {

    /** Lo que se escribe como «servidor» en los datos del FTP para usar el servidor de Bitácora 26. */
    static final String SERVIDOR = "https://bitacora26.es";
    /** Usuario que se pone solo (el de verdad es la cuenta de Bitácora 26 de este ordenador). */
    static final String USUARIO = "cuenta-bitacora26";
    private static final int TROZO_SUBIDA = 1_400_000;   // en base64 son menos de 2 MB por petición

    private final String cuenta;
    private final String club;
    private final StringBuilder carpeta = new StringBuilder();

    /** ¿Ese «servidor» es el de Bitácora 26 (https://bitacora26.es) y no un FTP? Cualquier otra dirección se trata como FTP. */
    static boolean es(String host) {
        if (host == null) return false;
        String h = host.trim().toLowerCase();
        while (h.endsWith("/")) h = h.substring(0, h.length() - 1);
        return h.equals("https://bitacora26.es") || h.equals("https://www.bitacora26.es");
    }

    /**
     * @param cuenta la cuenta de Bitácora 26 conectada en este ordenador (la que firma)
     * @param club   la llave pública del radioclub (la del PC Radioclub)
     */
    AlmacenB26(String cuenta, String club) {
        super("bitacora26.es", 443, true);
        this.cuenta = cuenta == null ? "" : cuenta.trim().toUpperCase();
        this.club = club == null ? "" : club.trim();
    }

    @Override
    public void entrar(String usuario, String clave) throws Exception {
        if (cuenta.isEmpty())
            throw new Exception("para usar el servidor de Bitácora 26, este ordenador tiene que tener la cuenta de Bitácora 26 conectada (Mi Estación → Operador)");
        if (club.isEmpty()) throw new Exception("todavía no se sabe cuál es el PC Radioclub");
        if (CuentaBitacora.instanciaB26 == null || CuentaBitacora.instanciaB26.cuentaB26 == null)
            throw new Exception("el programa todavía no está listo");
    }

    @Override
    public void irACarpeta(String ruta) {
        String r = ruta == null ? "" : ruta.trim().replace('\\', '/');
        for (String parte : r.split("/")) {
            if (parte.isBlank()) continue;
            if (carpeta.length() > 0) carpeta.append('/');
            carpeta.append(parte.trim());
        }
    }

    /** Petición firmada al servidor. Si el servidor dice «petición repetida» (dos peticiones a la vez), se repite una vez. */
    private String pedir(String accion, String json) throws Exception {
        String[] r = null;
        for (int intento = 0; intento < 2; intento++) {
            r = CuentaBitacora.instanciaB26.cuentaB26.firmadoB26(cuenta, accion, json);
            if (!"409".equals(r[0])) break;
        }
        if ("200".equals(r[0])) return r[1];
        if ("404".equals(r[0])) throw new java.io.FileNotFoundException(CuentaBitacora.errorJson(r));
        throw new Exception("servidor de Bitácora 26: " + ("0".equals(r[0]) ? LibroGuardiaUI.campoJson(r[1], "error") : CuentaBitacora.errorJson(r)));
    }

    private String base(String nombre) {
        StringBuilder sb = new StringBuilder("{\"club\":\"").append(LibroGuardiaUI.jsonTexto(club))
                .append("\",\"carpeta\":\"").append(LibroGuardiaUI.jsonTexto(carpeta.toString())).append('"');
        if (nombre != null) sb.append(",\"nombre\":\"").append(LibroGuardiaUI.jsonTexto(nombre)).append('"');
        return sb.toString();
    }

    @Override
    public Map<String, Long> archivos() throws Exception {
        String r = pedir("rc_archivos", base(null) + "}");
        Map<String, Long> m = new LinkedHashMap<>();
        int i = r.indexOf("\"archivos\"");
        if (i < 0) return m;
        int a = r.indexOf('{', i), b = r.indexOf('}', a);
        if (a < 0 || b < 0) return m;
        Matcher x = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"\\s*:\\s*(\\d+)").matcher(r.substring(a, b + 1));
        while (x.find()) m.put(desescapar(x.group(1)), Long.parseLong(x.group(2)));
        return m;
    }

    @Override
    public long tamano(String nombre) throws Exception {
        Long t = archivos().get(nombre);
        return t == null ? -1 : t;
    }

    @Override
    public byte[] bajar(String nombre, long desde) throws Exception {
        java.io.ByteArrayOutputStream todo = new java.io.ByteArrayOutputStream();
        long pos = Math.max(0, desde);
        while (true) {
            String r = pedir("rc_bajar", base(nombre) + ",\"desde\":" + pos + "}");
            byte[] trozo = java.util.Base64.getDecoder().decode(textoLargoJson(r, "datos"));
            todo.write(trozo);
            pos += trozo.length;
            long tam;
            try { tam = Long.parseLong(numeroJson(r, "tam")); } catch (Exception e) { tam = pos; }
            if (trozo.length == 0 || pos >= tam) break;
        }
        return todo.toByteArray();
    }

    @Override
    public void anadir(String nombre, byte[] datos) throws Exception {
        for (int i = 0; i < datos.length || i == 0; i += TROZO_SUBIDA) {
            byte[] t = java.util.Arrays.copyOfRange(datos, i, Math.min(datos.length, i + TROZO_SUBIDA));
            pedir("rc_anadir", base(nombre) + ",\"datos\":\"" + java.util.Base64.getEncoder().encodeToString(t) + "\"}");
            if (datos.length == 0) break;
        }
    }

    @Override
    public void subir(String nombre, byte[] datos) throws Exception {
        byte[] primero = java.util.Arrays.copyOfRange(datos, 0, Math.min(datos.length, TROZO_SUBIDA));
        pedir("rc_subir", base(nombre) + ",\"datos\":\"" + java.util.Base64.getEncoder().encodeToString(primero) + "\"}");
        if (datos.length > TROZO_SUBIDA) anadir(nombre, java.util.Arrays.copyOfRange(datos, TROZO_SUBIDA, datos.length));
    }

    @Override
    public void close() { }

    /** Un texto largo de la respuesta (base64: sin comillas ni escapes), sin expresiones regulares (con 1 MB se atascan). */
    private static String textoLargoJson(String json, String k) {
        String clave = "\"" + k + "\"";
        int i = json.indexOf(clave);
        if (i < 0) return "";
        int a = json.indexOf('"', json.indexOf(':', i + clave.length()) + 1);
        int b = a < 0 ? -1 : json.indexOf('"', a + 1);
        return a < 0 || b < 0 ? "" : json.substring(a + 1, b).replace("\\/", "/");
    }

    private static String numeroJson(String json, String k) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(k) + "\"\\s*:\\s*(\\d+)").matcher(json);
        return m.find() ? m.group(1) : "";
    }

    private static String desescapar(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                if (n == 'u' && i + 4 < s.length()) { b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16)); i += 4; }
                else if (n == 'n') b.append('\n');
                else b.append(n);
            } else b.append(c);
        }
        return b.toString();
    }

    /** Texto para avisos: «servidor de Bitácora 26» en vez de «ftp://...». */
    static String descripcion() { return "servidor de Bitácora 26 (https)"; }
}
