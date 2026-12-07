import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import javax.swing.*;
import java.awt.*;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * El móvil por el WiFi de casa (sin servidor): el PC atiende a los móviles emparejados que están en la misma red.
 *
 * - Emparejar: el PC enseña un código; el móvil lo escribe. Con ese código (PBKDF2) se cifra el primer mensaje, y el PC
 *   le da al móvil una clave propia (32 bytes al azar). Desde entonces todo va cifrado con esa clave (AES-GCM) y con hora,
 *   para que nadie pueda repetir un mensaje. Sin emparejar, el PC no contesta nada.
 * - El móvil manda sus líneas (contactos nuevos o borrados, en el mismo formato que entre ordenadores) y recoge:
 *   las líneas que tiene en cola (lo cambiado aquí y lo que ha llegado de mis otros ordenadores), las cuentas de los
 *   servicios online (todas menos LoTW, que firma este PC con TQSL), la lista BANDA CIUDADANA y la ficha del operador.
 * - Lo que llega del móvil se aplica en la sincronización de mis ordenadores, y se escribe también en la carpeta de mis
 *   ordenadores para que lo reciban los demás ordenadores.
 * - El servidor solo arranca si hay algún móvil emparejado o mientras está abierta la ventana de emparejar.
 */
final class SyncWifi {

    static final int PUERTO = 26026, PUERTO_BUSCAR = 26027;
    private static final SecureRandom AZAR = new SecureRandom();
    private static LibroGuardiaUI app;
    private static ServerSocket servidor;   // un servidor web mínimo hecho a mano: solo usa lo básico de Java (lo que trae cualquier versión instalada)
    private static DatagramSocket buscador;
    private static volatile String codigo;          // código de emparejar (solo mientras la ventana está abierta)
    private static volatile int intentos;
    private static volatile Runnable alEmparejar;

    private SyncWifi() { }

    // ------------------------------------------------------------------ móviles emparejados (solo en este PC, no se sincronizan)

    private static String k(String id, String campo) { return "MOVILWIFI_" + id + "_" + campo; }

    static List<String> moviles() {
        List<String> r = new ArrayList<>();
        for (String s : LibroGuardiaUI.ConfigApp.get("MOVILWIFI_LISTA", "").split(",")) if (s.matches("[a-z0-9]{6,40}")) r.add(s);
        return r;
    }

    private static void guardarLista(List<String> l) { LibroGuardiaUI.ConfigApp.put("MOVILWIFI_LISTA", String.join(",", l)); }

    static void quitar(String id) {
        List<String> l = moviles();
        l.remove(id);
        guardarLista(l);
        for (String c : new String[]{"CLAVE", "NOMBRE", "OP", "T"}) LibroGuardiaUI.ConfigApp.put(k(id, c), "");
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); PreparedStatement ps = conn.prepareStatement("DELETE FROM sync_wifi_pend WHERE movil = ?")) {
            ps.setString(1, id); ps.executeUpdate();
        } catch (Exception ignored) { }
    }

    /** Al arrancar el programa: solo se abre la puerta si hay algún móvil emparejado. */
    static void arrancar(LibroGuardiaUI a) {
        app = a;
        crearTablas();
        if (!moviles().isEmpty()) encender();
    }

    private static void crearTablas() {
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS sync_wifi_pend (id INTEGER PRIMARY KEY AUTOINCREMENT, movil TEXT NOT NULL, texto TEXT NOT NULL)");
            st.execute("CREATE TABLE IF NOT EXISTS sync_wifi_entrada (id INTEGER PRIMARY KEY AUTOINCREMENT, op TEXT NOT NULL, movil TEXT NOT NULL, texto TEXT NOT NULL)");
        } catch (Exception e) {
            System.err.println("Móvil por WiFi: " + e.getMessage());
        }
    }

    static synchronized boolean encendido() { return servidor != null; }

    /** Abre la puerta (puerto 26026) y contesta a los móviles que buscan el PC (26027). Devuelve el error o null. */
    static synchronized String encender() {
        if (servidor != null) return null;
        try {
            ServerSocket ss = new ServerSocket();
            ss.setReuseAddress(true);
            ss.bind(new InetSocketAddress(PUERTO), 8);
            servidor = ss;
        } catch (Throwable e) {
            return "no se puede abrir el puerto " + PUERTO + " (" + e.getMessage() + ")";
        }
        java.util.concurrent.ExecutorService hilos = java.util.concurrent.Executors.newFixedThreadPool(2, r -> { Thread t = new Thread(r, "MovilWifi"); t.setDaemon(true); return t; });
        ServerSocket ss = servidor;
        Thread puerta = new Thread(() -> {
            while (!ss.isClosed()) {
                try {
                    Socket so = ss.accept();
                    hilos.execute(() -> atender(so));
                } catch (Throwable e) {
                    if (ss.isClosed()) break;
                }
            }
            hilos.shutdownNow();
        }, "MovilWifiPuerta");
        puerta.setDaemon(true);
        puerta.start();
        Thread t = new Thread(SyncWifi::atenderBusquedas, "MovilWifiBuscar");
        t.setDaemon(true);
        t.start();
        return null;
    }

    /** Una petición del móvil: «POST /b26/... HTTP/1.1», cabeceras, y el cuerpo (Content-Length). Se contesta y se cierra. */
    private static void atender(Socket so) {
        try (Socket s = so) {
            s.setSoTimeout(60_000);
            InputStream in = s.getInputStream();
            String primera = leerLinea(in);
            if (primera == null) return;
            String[] partes = primera.split(" ");
            String ruta = partes.length > 1 ? partes[1] : "";
            int largo = 0;
            String l;
            while ((l = leerLinea(in)) != null && !l.isEmpty()) {
                int dp = l.indexOf(':');
                if (dp > 0 && l.substring(0, dp).trim().equalsIgnoreCase("Content-Length")) largo = Integer.parseInt(l.substring(dp + 1).trim());
            }
            if (largo < 0 || largo > 32 * 1024 * 1024) largo = 0;
            String cuerpo = new String(in.readNBytes(largo), StandardCharsets.UTF_8);
            Object[] r;
            switch (ruta) {
                case "/b26/hola": r = hola(); break;
                case "/b26/emparejar": r = emparejar(cuerpo); break;
                case "/b26/sync": r = sync(cuerpo); break;
                default: r = new Object[]{404, "{\"error\":\"no existe\"}"};
            }
            byte[] b = ((String) r[1]).getBytes(StandardCharsets.UTF_8);
            int cod = (Integer) r[0];
            String texto = cod == 200 ? "OK" : cod == 403 ? "Forbidden" : cod == 409 ? "Conflict" : cod == 429 ? "Too Many Requests" : cod == 404 ? "Not Found" : "Error";
            OutputStream o = s.getOutputStream();
            o.write(("HTTP/1.1 " + cod + " " + texto + "\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: " + b.length
                    + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            o.write(b);
            o.flush();
        } catch (Throwable ignored) { }
    }

    private static String leerLinea(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 8192) return null;
        }
        if (c < 0 && b.size() == 0) return null;
        return b.toString(StandardCharsets.ISO_8859_1);
    }

    private static void atenderBusquedas() {
        try (DatagramSocket ds = new DatagramSocket(null)) {
            ds.setReuseAddress(true);
            ds.bind(new InetSocketAddress(PUERTO_BUSCAR));
            buscador = ds;
            byte[] buf = new byte[256];
            while (servidor != null) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                ds.receive(p);
                String m = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                if (!m.startsWith("B26?")) continue;
                byte[] r = ("B26!" + PUERTO + "|" + equipo()).getBytes(StandardCharsets.UTF_8);
                ds.send(new DatagramPacket(r, r.length, p.getAddress(), p.getPort()));
            }
        } catch (Exception ignored) { }
    }

    static String equipo() {
        String e = System.getenv("COMPUTERNAME");
        return e == null || e.isBlank() ? "PC" : e.trim().toUpperCase();
    }

    /** Direcciones de este PC en la red de casa (para enseñarlas si el móvil no lo encuentra solo). */
    static List<String> direcciones() {
        List<String> r = new ArrayList<>();
        try {
            for (NetworkInterface ni : java.util.Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                for (InetAddress a : java.util.Collections.list(ni.getInetAddresses()))
                    if (a instanceof java.net.Inet4Address && a.isSiteLocalAddress()) r.add(a.getHostAddress());
            }
        } catch (Exception ignored) { }
        return r;
    }

    // ------------------------------------------------------------------ cifrado

    private static byte[] claveDeCodigo(String cod, byte[] sal) throws Exception {
        String c = cod.toUpperCase().replaceAll("[^A-Z0-9]", "");
        SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        return f.generateSecret(new PBEKeySpec(c.toCharArray(), sal, 120_000, 256)).getEncoded();
    }

    static String cifrar(byte[] clave, String texto) throws Exception {
        byte[] iv = new byte[12];
        AZAR.nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(clave, "AES"), new GCMParameterSpec(128, iv));
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(bo)) { gz.write(texto.getBytes(StandardCharsets.UTF_8)); }
        byte[] ct = c.doFinal(bo.toByteArray());
        byte[] todo = new byte[12 + ct.length];
        System.arraycopy(iv, 0, todo, 0, 12);
        System.arraycopy(ct, 0, todo, 12, ct.length);
        return Base64.getEncoder().encodeToString(todo);
    }

    static String descifrar(byte[] clave, String b64) throws Exception {
        byte[] todo = Base64.getDecoder().decode(b64);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(clave, "AES"), new GCMParameterSpec(128, todo, 0, 12));
        byte[] gz = c.doFinal(todo, 12, todo.length - 12);
        try (GZIPInputStream in = new GZIPInputStream(new java.io.ByteArrayInputStream(gz))) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    // ------------------------------------------------------------------ JSON mínimo (sin librerías)

    static String js(String s) {
        if (s == null) return "\"\"";
        StringBuilder b = new StringBuilder("\"");
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default: if (ch < 0x20) b.append(String.format("\\u%04x", (int) ch)); else b.append(ch);
            }
        }
        return b.append('"').toString();
    }

    /** Lee un JSON sencillo (objetos, listas, textos, números, true/false/null). */
    static Object leerJson(String s) { return new Lector(s).valor(); }

    private static final class Lector {
        private final String s;
        private int i;
        Lector(String s) { this.s = s; }
        private void blancos() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }
        Object valor() {
            blancos();
            char c = s.charAt(i);
            if (c == '{') {
                Map<String, Object> m = new LinkedHashMap<>();
                i++; blancos();
                if (s.charAt(i) == '}') { i++; return m; }
                while (true) {
                    blancos(); String k = texto(); blancos(); i++;   // ':'
                    m.put(k, valor()); blancos();
                    if (s.charAt(i++) == '}') return m;
                }
            }
            if (c == '[') {
                List<Object> l = new ArrayList<>();
                i++; blancos();
                if (s.charAt(i) == ']') { i++; return l; }
                while (true) {
                    l.add(valor()); blancos();
                    if (s.charAt(i++) == ']') return l;
                }
            }
            if (c == '"') return texto();
            int j = i;
            while (i < s.length() && ",}] \n\r\t".indexOf(s.charAt(i)) < 0) i++;
            String t = s.substring(j, i);
            if (t.equals("true")) return Boolean.TRUE;
            if (t.equals("false")) return Boolean.FALSE;
            if (t.equals("null")) return null;
            return t.contains(".") ? (Object) Double.parseDouble(t) : (Object) Long.parseLong(t);
        }
        private String texto() {
            StringBuilder b = new StringBuilder();
            i++;   // comilla
            while (true) {
                char c = s.charAt(i++);
                if (c == '"') return b.toString();
                if (c != '\\') { b.append(c); continue; }
                char e = s.charAt(i++);
                switch (e) {
                    case 'n': b.append('\n'); break;
                    case 'r': b.append('\r'); break;
                    case 't': b.append('\t'); break;
                    case 'b': b.append('\b'); break;
                    case 'f': b.append('\f'); break;
                    case 'u': b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
                    default: b.append(e);
                }
            }
        }
    }

    /** Lo que se puede cambiar desde el móvil: las cuentas de los servicios de cada operador (sin LoTW)... */
    private static final java.util.Set<String> CAMBIABLES_OPERADOR = java.util.Set.of(
            "QRZ_API_KEY", "QRZ_FORZAR_INDICATIVO", "QRZ_SUBIR_AUTO", "EQSL_USER", "EQSL_PWD", "EQSL_QTH_NICK", "EQSL_SUBIR_AUTO",
            "CLUBLOG_EMAIL", "CLUBLOG_PWD", "CLUBLOG_CALL", "CLUBLOG_SUBIR_AUTO", "HRDLOG_USER", "HRDLOG_CODE", "HRDLOG_SUBIR_AUTO",
            "HAMQTH_USER", "HAMQTH_PWD", "HAMQTH_CALL", "HAMQTH_SUBIR_AUTO");
    /** ...y la cuenta general de QRZ.com con la que se buscan los indicativos. */
    private static final Map<String, String> CAMBIABLES_GENERAL = Map.of("BUSCAR_QRZ_USER", "QRZ_USER", "BUSCAR_QRZ_PWD", "QRZ_PWD");

    // ------------------------------------------------------------------ peticiones del móvil

    /** Para que el móvil compruebe que al otro lado hay un Bitácora 26 (no da ningún dato). */
    private static Object[] hola() {
        return new Object[]{200, "{\"b26\":1,\"equipo\":" + js(equipo()) + ",\"emparejando\":" + (codigo != null) + "}"};
    }

    private static Object[] emparejar(String cuerpo) {
        try {
            String cod = codigo;
            if (cod == null) { return new Object[]{403, "{\"error\":\"Abre en el PC: Sincronizar mis ordenadores → Móvil por WiFi\"}"}; }
            if (++intentos > 10) { codigo = null; return new Object[]{429, "{\"error\":\"Demasiados intentos: cierra y vuelve a abrir la ventana en el PC\"}"}; }
            @SuppressWarnings("unchecked") Map<String, Object> p = (Map<String, Object>) leerJson(cuerpo);
            String id = String.valueOf(p.get("id"));
            if (!id.matches("[a-z0-9]{6,40}")) { return new Object[]{400, "{\"error\":\"datos no válidos\"}"}; }
            byte[] sal = Base64.getDecoder().decode(String.valueOf(p.get("sal")));
            byte[] kc = claveDeCodigo(cod, sal);
            String dentro;
            try { dentro = descifrar(kc, String.valueOf(p.get("c"))); } catch (Exception e) {
                return new Object[]{403, "{\"error\":\"El código no es correcto\"}"};
            }
            @SuppressWarnings("unchecked") Map<String, Object> d = (Map<String, Object>) leerJson(dentro);
            String nombre = String.valueOf(d.getOrDefault("nombre", "MÓVIL"));
            byte[] secreto = new byte[32];
            AZAR.nextBytes(secreto);
            String op = LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual;
            List<String> l = moviles();
            if (!l.contains(id)) l.add(id);
            guardarLista(l);
            LibroGuardiaUI.ConfigApp.put(k(id, "CLAVE"), Base64.getEncoder().encodeToString(secreto));
            LibroGuardiaUI.ConfigApp.put(k(id, "NOMBRE"), nombre.length() > 60 ? nombre.substring(0, 60) : nombre);
            LibroGuardiaUI.ConfigApp.put(k(id, "OP"), op);
            LibroGuardiaUI.ConfigApp.put(k(id, "T"), "0");
            codigo = null;   // un código, un móvil
            String r = "{\"secreto\":" + js(Base64.getEncoder().encodeToString(secreto)) + ",\"op\":" + js(op) + ",\"equipo\":" + js(equipo()) + "}";
            Runnable av = alEmparejar;
            if (av != null) SwingUtilities.invokeLater(av);
            return new Object[]{200, "{\"c\":" + js(cifrar(kc, r)) + "}"};
        } catch (Exception e) {
            return new Object[]{400, "{\"error\":\"datos no válidos\"}"};
        }
    }

    private static Object[] sync(String cuerpo) {
        try {
            @SuppressWarnings("unchecked") Map<String, Object> p = (Map<String, Object>) leerJson(cuerpo);
            String id = String.valueOf(p.get("id"));
            if (!moviles().contains(id)) { return new Object[]{403, "{\"error\":\"Este móvil no está emparejado con este PC\",\"desemparejado\":true}"}; }
            byte[] clave = Base64.getDecoder().decode(LibroGuardiaUI.ConfigApp.get(k(id, "CLAVE"), ""));
            String dentro;
            try { dentro = descifrar(clave, String.valueOf(p.get("c"))); } catch (Exception e) { return new Object[]{403, "{\"error\":\"no válido\"}"}; }
            @SuppressWarnings("unchecked") Map<String, Object> d = (Map<String, Object>) leerJson(dentro);
            long t = ((Number) d.getOrDefault("t", 0L)).longValue();
            long ultimo;
            try { ultimo = Long.parseLong(LibroGuardiaUI.ConfigApp.get(k(id, "T"), "0")); } catch (Exception e) { ultimo = 0; }
            if (t <= ultimo) { return new Object[]{409, "{\"error\":\"petición repetida\"}"}; }
            LibroGuardiaUI.ConfigApp.put(k(id, "T"), String.valueOf(t));
            String op = LibroGuardiaUI.ConfigApp.get(k(id, "OP"), "");
            String respuesta = atender(id, op, d);
            return new Object[]{200, "{\"c\":" + js(cifrar(clave, respuesta)) + "}"};
        } catch (Exception e) {
            return new Object[]{500, "{\"error\":" + js(String.valueOf(e.getMessage())) + "}"};
        }
    }

    @SuppressWarnings("unchecked")
    private static String atender(String id, String op, Map<String, Object> d) throws Exception {
        int llegadas = 0;
        StringBuilder r = new StringBuilder("{");
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
            // 1. Lo que ya recibió el móvil la otra vez: fuera de la cola
            long ack = d.get("ack") instanceof Number ? ((Number) d.get("ack")).longValue() : 0;
            if (ack > 0) try (PreparedStatement ps = conn.prepareStatement("DELETE FROM sync_wifi_pend WHERE movil = ? AND id <= ?")) {
                ps.setString(1, id); ps.setLong(2, ack); ps.executeUpdate();
            }
            // 2. Lo que trae el móvil: se guarda para aplicarlo en la sincronización (y que llegue a mis otros ordenadores)
            Object ls = d.get("lineas");
            if (ls instanceof List && !((List<Object>) ls).isEmpty()) {
                try (PreparedStatement ps = conn.prepareStatement("INSERT INTO sync_wifi_entrada (op, movil, texto) VALUES (?, ?, ?)")) {
                    for (Object o : (List<Object>) ls) {
                        String l = String.valueOf(o);
                        if (l.isBlank()) continue;
                        Map<String, String> m = Radioclub.decodificar(l);
                        if (!op.equalsIgnoreCase(m.getOrDefault("op", ""))) continue;          // de otro operador: no
                        String tipo = m.getOrDefault("t", "");
                        if (!tipo.equals("QSO") && !tipo.equals("ACT")) continue;             // el móvil solo manda contactos y actividades
                        ps.setString(1, op); ps.setString(2, id); ps.setString(3, l); ps.executeUpdate();
                        llegadas++;
                    }
                }
            }
            // 2b. Cuentas de los servicios cambiadas en el móvil o la tablet (menos LoTW): aquí, y de aquí a mis otros ordenadores
            Object cam = d.get("cambios");
            if (cam instanceof Map) {
                String preOp = "SERVICIOS_" + op.toUpperCase() + "_";
                for (Map.Entry<String, Object> e : ((Map<String, Object>) cam).entrySet()) {
                    String clave = e.getKey(), valor = e.getValue() == null ? "" : String.valueOf(e.getValue());
                    String destino = CAMBIABLES_GENERAL.get(clave);
                    if (destino == null && CAMBIABLES_OPERADOR.contains(clave)) destino = preOp + clave;
                    if (destino == null) continue;   // lo demás (LoTW incluido) no se toca desde el móvil
                    if (destino.startsWith(preOp)) {   // las claves de los servicios del operador van cifradas
                        if (ClavesServicios.leer(op, clave, LibroGuardiaUI.ConfigApp.get(destino, "")).equals(valor)) continue;
                        valor = ClavesServicios.paraGuardar(op, clave, valor);
                    }
                    LibroGuardiaUI.ConfigApp.put(destino, valor);
                    ConfigSincronizada.apuntarCambio(destino);
                }
            }
            // 3. Lo que tiene que llevarse el móvil
            List<String> salida = new ArrayList<>();
            long cursor = 0;
            if (Boolean.TRUE.equals(d.get("completo"))) {
                salida.addAll(lineasCompletas(conn, op));
                try (PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(MAX(id),0) FROM sync_wifi_pend WHERE movil = ?")) {
                    ps.setString(1, id);
                    try (ResultSet rs = ps.executeQuery()) { if (rs.next()) cursor = rs.getLong(1); }
                }
            } else {
                try (PreparedStatement ps = conn.prepareStatement("SELECT id, texto FROM sync_wifi_pend WHERE movil = ? ORDER BY id LIMIT 400")) {
                    ps.setString(1, id);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            cursor = rs.getLong(1);
                            for (String l : rs.getString(2).split("\n")) if (!l.isBlank()) salida.add(l);
                        }
                    }
                }
            }
            r.append("\"cursor\":").append(cursor).append(",\"lineas\":[");
            for (int i = 0; i < salida.size(); i++) { if (i > 0) r.append(','); r.append(js(salida.get(i))); }
            r.append("],\"quedan\":");
            try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM sync_wifi_pend WHERE movil = ? AND id > ?")) {
                ps.setString(1, id); ps.setLong(2, cursor);
                try (ResultSet rs = ps.executeQuery()) { r.append(rs.next() ? rs.getLong(1) : 0); }
            }
            // 4. Las cuentas de los servicios online de este operador (todas menos LoTW: esa la firma este PC con TQSL)
            r.append(",\"servicios\":{");
            String pre = "SERVICIOS_" + op.toUpperCase() + "_";
            boolean primero = true;
            for (Map.Entry<String, String> e : ConfigSincronizada.estado().entrySet()) {
                if (!e.getKey().startsWith(pre) || e.getKey().contains("LOTW")) continue;
                if (!primero) r.append(',');
                String dato = e.getKey().substring(pre.length());
                r.append(js(dato)).append(':').append(js(ClavesServicios.leer(op, dato, e.getValue())));   // al móvil, descifrada (el Wi-Fi ya va cifrado)
                primero = false;
            }
            // La cuenta de QRZ.com con la que el PC busca los indicativos (es la general, no la de cada operador) y la de HamQTH
            for (String[] g : new String[][]{{"QRZ_USER", "BUSCAR_QRZ_USER"}, {"QRZ_PWD", "BUSCAR_QRZ_PWD"}}) {
                String v = LibroGuardiaUI.ConfigApp.get(g[0], "");
                if (v.isEmpty()) continue;
                if (!primero) r.append(',');
                r.append(js(g[1])).append(':').append(js(v));
                primero = false;
            }
            // 5. La ficha del operador (indicativos, nombre, QTH y locator)
            String[] f = app == null ? new String[]{op, "", "", "", ""} : app.leerDatosOperador(op);
            r.append("},\"operador\":{\"hf\":").append(js(f[0])).append(",\"cb\":").append(js(f[1])).append(",\"nombre\":").append(js(f[2]))
                    .append(",\"qth\":").append(js(f[3])).append(",\"grid\":").append(js(f[4])).append('}');
            // 6. La lista BANDA CIUDADANA, solo si ha cambiado desde la última vez
            StringBuilder cb = new StringBuilder("[");
            int n = 0;
            try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(
                    "SELECT indicativo, COALESCE(nombre,''), COALESCE(qth,'') FROM cb_directorio WHERE COALESCE(eliminado,0) = 0 ORDER BY indicativo")) {
                while (rs.next()) {
                    if (n++ > 0) cb.append(',');
                    cb.append('[').append(js(rs.getString(1))).append(',').append(js(rs.getString(2))).append(',').append(js(rs.getString(3))).append(']');
                }
            } catch (Exception ignored) { }
            cb.append(']');
            String hash = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(cb.toString().getBytes(StandardCharsets.UTF_8))).substring(0, 16);
            r.append(",\"hashcb\":").append(js(hash));
            if (!hash.equals(String.valueOf(d.get("hashcb")))) r.append(",\"listacb\":").append(cb);
            r.append(",\"equipo\":").append(js(equipo())).append('}');
        }
        // Lo del móvil se aplica ya (en segundo plano), como al pulsar «Sincronizar»
        if (llegadas > 0 && app != null) app.radioclub.sincronizarMisOrdenadoresEnSegundoPlano();
        return r.toString();
    }

    /** Todo el LOG (contactos y actividades) de este operador, como cuando un ordenador nuevo pide todo (sin la configuración). */
    private static List<String> lineasCompletas(Connection conn, String op) throws Exception {
        Map<String, Map<String, String>> todo = Radioclub.estadoMisOrdenadores(conn, op);
        List<String> lineas = new ArrayList<>();
        long f = System.currentTimeMillis();
        String marca = "pc" + equipo().toLowerCase().replaceAll("[^a-z0-9]", "");
        for (Map.Entry<String, Map<String, String>> t : todo.entrySet()) {
            if (t.getKey().equals("CFG")) continue;
            for (Map.Entry<String, String> e : t.getValue().entrySet()) {
                Long ver = Radioclub.versionOp(conn, op, t.getKey(), e.getKey());
                java.util.SortedMap<String, String> l = new java.util.TreeMap<>();
                l.put("v", "1"); l.put("t", t.getKey()); l.put("k", e.getKey()); l.put("f", String.valueOf(ver == null ? f : ver));
                l.put("del", "0"); l.put("d", e.getValue()); l.put("dev", marca); l.put("op", op);
                lineas.add(Radioclub.codificar(l));
            }
        }
        return lineas;
    }

    // ------------------------------------------------------------------ lo que hace la sincronización de mis ordenadores

    /** Lo que ha traído el móvil para este operador (se borra cuando ya se ha aplicado y guardado en la carpeta). */
    static List<Object[]> entradas(Connection conn, String op) {
        List<Object[]> r = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT id, texto FROM sync_wifi_entrada WHERE op = ? ORDER BY id")) {
            ps.setString(1, op);
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) r.add(new Object[]{rs.getLong(1), rs.getString(2)}); }
        } catch (Exception ignored) { }
        return r;
    }

    static void borrarEntradas(Connection conn, List<Long> ids) {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM sync_wifi_entrada WHERE id = ?")) {
            for (Long id : ids) { ps.setLong(1, id); ps.executeUpdate(); }
        } catch (Exception ignored) { }
    }

    /** Pone en la cola de cada móvil emparejado de este operador estas líneas (sin la configuración, que va aparte). */
    static void encolar(Connection conn, String op, List<String> lineas) {
        if (lineas.isEmpty()) return;
        for (String id : moviles()) {
            if (!op.equalsIgnoreCase(LibroGuardiaUI.ConfigApp.get(k(id, "OP"), ""))) continue;
            StringBuilder sb = new StringBuilder();
            for (String l : lineas) {
                Map<String, String> m = Radioclub.decodificar(l);
                if ("CFG".equals(m.get("t"))) continue;
                if (id.equals(m.get("dev"))) continue;   // lo hizo ese mismo móvil
                sb.append(l).append('\n');
            }
            if (sb.length() == 0) continue;
            try (PreparedStatement ps = conn.prepareStatement("INSERT INTO sync_wifi_pend (movil, texto) VALUES (?, ?)")) {
                ps.setString(1, id); ps.setString(2, sb.toString()); ps.executeUpdate();
            } catch (Exception ignored) { }
        }
    }

    // ------------------------------------------------------------------ ventana para emparejar

    private static String nuevoCodigo() {
        String letras = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";   // sin 0/O ni 1/I, que se confunden
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 8; i++) { if (i == 4) b.append('-'); b.append(letras.charAt(AZAR.nextInt(letras.length()))); }
        return b.toString();
    }

    static void ventana(Component padre) {
        String error = encender();
        JPanel p = new JPanel(new BorderLayout(0, 12));
        JLabel cod = new JLabel("", SwingConstants.CENTER);
        cod.setFont(new Font(Font.MONOSPACED, Font.BOLD, 40));
        codigo = nuevoCodigo();
        intentos = 0;
        cod.setText(codigo);
        List<String> ips = direcciones();
        JLabel arriba = new JLabel("<html><div style='width:430px'>"
                + (error != null ? "<b>No se puede atender al móvil: " + error + ".</b><br><br>" : "")
                + "En el móvil: <b>Bitácora 26 → Más → Emparejar con el PC por WiFi</b>, y escribe este código.<br>"
                + "El móvil y este PC tienen que estar en la <b>misma red</b> (el mismo WiFi).</div></html>");
        p.add(arriba, BorderLayout.NORTH);
        p.add(cod, BorderLayout.CENTER);
        JLabel abajo = new JLabel();
        Runnable pintar = () -> {
            StringBuilder s = new StringBuilder("<html><div style='width:430px'>");
            s.append("Si el móvil no encuentra el PC solo, escribe en el móvil esta dirección: <b>")
                    .append(ips.isEmpty() ? "(este PC no está en ninguna red)" : String.join("</b> o <b>", ips)).append("</b><br>");
            s.append("Si Windows pregunta si deja a Bitácora 26 usar la red, di que <b>sí</b> (redes privadas).<br><br>");
            List<String> l = moviles();
            s.append("<b>Móviles emparejados con este PC:</b> ");
            if (l.isEmpty()) s.append("ninguno");
            else for (String id : l) s.append("<br>· ").append(LibroGuardiaUI.ConfigApp.get(k(id, "NOMBRE"), id))
                    .append(" (operador ").append(LibroGuardiaUI.ConfigApp.get(k(id, "OP"), "")).append(')');
            s.append("</div></html>");
            abajo.setText(s.toString());
        };
        pintar.run();
        p.add(abajo, BorderLayout.SOUTH);
        alEmparejar = () -> { cod.setText("¡Emparejado!"); pintar.run(); };
        String[] botones = moviles().isEmpty() ? new String[]{"Cerrar"} : new String[]{"Cerrar", "Quitar un móvil…"};
        int r = JOptionPane.showOptionDialog(padre, p, "Móvil por WiFi", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, botones, botones[0]);
        codigo = null;
        alEmparejar = null;
        if (r == 1) {
            List<String> l = moviles();
            String[] nombres = new String[l.size()];
            for (int i = 0; i < l.size(); i++) nombres[i] = LibroGuardiaUI.ConfigApp.get(k(l.get(i), "NOMBRE"), l.get(i));
            Object el = JOptionPane.showInputDialog(padre, "¿Qué móvil dejará de sincronizar con este PC?", "Quitar un móvil",
                    JOptionPane.PLAIN_MESSAGE, null, nombres, nombres.length > 0 ? nombres[0] : null);
            for (int i = 0; i < nombres.length; i++) if (nombres[i].equals(el)) quitar(l.get(i));
        }
        if (moviles().isEmpty()) apagar();
    }

    static synchronized void apagar() {
        if (servidor != null) { try { servidor.close(); } catch (Exception ignored) { } servidor = null; }
        if (buscador != null) { buscador.close(); buscador = null; }
    }
}
