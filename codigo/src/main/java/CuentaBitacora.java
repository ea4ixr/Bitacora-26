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

/** Cuenta Bitácora 26: confirmaciones entre usuarios y QSL */
class CuentaBitacora {
    final LibroGuardiaUI app;   // la ventana principal

    CuentaBitacora(LibroGuardiaUI app) {
        this.app = app;
    }

    // ==================================================================================================================
    // CUENTA BITÁCORA 26: CONFIRMACIONES ENTRE USUARIOS Y QSL
    // - Alta de cada indicativo (radioaficionado o CB) con correo verificado; después todo va firmado con la llave
    //   de este ordenador, así nadie puede usar ese indicativo desde otro ordenador sin el código del correo.
    // - Al servidor solo va lo justo para cruzar cada contacto: indicativo, fecha y hora UTC, banda y modo.
    //   Nunca el nombre, QTH, comentarios, RST ni nada más.
    // - Dos contactos se confirman si los indicativos se cruzan, coinciden banda y modo, y la hora difiere 30 minutos como mucho.
    // - La QSL (14x9 cm a 72 ppp, JPEG lo más pequeño posible) llega a la cuenta del otro operador, no a su correo.
    // ==================================================================================================================
    private static final String CUENTAS_URL = System.getProperty("bitacora26.cuentas", "https://bitacora26.es/api/cuentas");
    private static final HttpClient httpCuentas = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(8)).build();
    static final int QSL_ANCHO = 397, QSL_ALTO = 255;   // 14 x 9 cm medidos a 72 ppp: son las medidas del diseño
    static final int QSL_PPP = 150;                     // la QSL se guarda a 150 ppp (827 x 531 píxeles): letras nítidas y poco peso
    static final double QSL_ESCALA = QSL_PPP / 72.0;
    private static final int QSL_OBJETIVO_BYTES = 90 * 1024;
    private long ultimoTCuentas = 0;
    private volatile int qslSinLeer = 0;
    private JMenu menuQsl;
    JMenu menuActividades;
    JMenuItem itemDiplomasRecibidos;
    private java.util.concurrent.ScheduledExecutorService hiloCuentas;
    private final java.util.concurrent.atomic.AtomicBoolean syncCuentasEnMarcha = new java.util.concurrent.atomic.AtomicBoolean(false);
    private volatile String ultimoProblemaCuentas = null;

    /** Indicativos con cuenta de Bitácora 26 dados de alta en este ordenador. */
    static List<String> cuentasB26() {
        List<String> l = new ArrayList<>();
        for (String s : LibroGuardiaUI.ConfigApp.get("B26_CUENTAS", "").split(",")) {
            String t = s.trim().toUpperCase();
            if (!t.isEmpty() && !l.contains(t)) l.add(t);
        }
        return l;
    }

    private static void guardarCuentasB26(List<String> l) {
        LibroGuardiaUI.ConfigApp.put("B26_CUENTAS", String.join(",", l));
    }

    /**
     * Forma para comparar indicativos (igual que en el servidor): EA4IXR/P -> EA4IXR, "Apósitos" -> APOSITOS,
     * "Lobo Solitario" -> LOBOSOLITARIO. En CB cada operador pone lo que quiere: se quitan tildes, espacios y signos.
     */
    static String baseIndicativo(String ind) {
        String r = "";
        if (ind == null) return r;
        String t = java.text.Normalizer.normalize(ind, java.text.Normalizer.Form.NFD).replaceAll("[^\\p{ASCII}]", "").toUpperCase()
                .replaceAll("[^A-Z0-9/]", "");
        for (String p : t.split("/")) if (p.length() > r.length()) r = p;
        return r;
    }

    /** Indicativo (forma para comparar) de una cuenta. En CB el id lleva un número: APOSITOS-12 -> APOSITOS. */
    static String indDeCuenta(String id) {
        String i = LibroGuardiaUI.ConfigApp.get("B26_CUENTA_" + id + "_IND", "");
        return i.isEmpty() ? id.replaceAll("-[0-9]+$", "") : i;
    }

    /** La cuenta (id) de este ordenador que tiene ese indicativo (y de ese tipo, si se dice). "" si no hay. */
    static String cuentaDeIndicativo(String base, String tipo) {
        if (base == null || base.isEmpty()) return "";
        for (String id : cuentasB26()) {
            if (!indDeCuenta(id).equals(base)) continue;
            if (tipo == null || tipo.equals(LibroGuardiaUI.ConfigApp.get("B26_CUENTA_" + id + "_TIPO", "HAM"))) return id;
        }
        return "";
    }

    /** El indicativo tal como lo escribió el operador (con tildes, espacios...), para enseñarlo. */
    private String indicativoParaMostrar(String cuenta) {
        String base = indDeCuenta(cuenta);
        for (String op : app.obtenerListaOperadores()) {
            String[] d = app.leerDatosOperador(op);
            for (String i : new String[]{d[0], d[1]}) if (!i.isBlank() && base.equals(baseIndicativo(i))) return i.trim().toUpperCase();
        }
        return base;
    }

    private synchronized long tCuentas() {
        long t = Math.max(System.currentTimeMillis(), ultimoTCuentas + 1);
        ultimoTCuentas = t;
        return t;
    }

    /** POST al servidor de cuentas. Devuelve {código, cuerpo}; código 0 = sin conexión. */
    static String[] postCuentas(String ruta, String json) {
        try {
            HttpRequest req = HttpRequest.newBuilder().uri(URI.create(CUENTAS_URL + ruta)).timeout(java.time.Duration.ofSeconds(25))
                    .header("Content-Type", "application/json; charset=utf-8").header("User-Agent", "Bitacora26/" + LibroGuardiaUI.VERSION_APP)
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8)).build();
            HttpResponse<String> r = httpCuentas.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new String[]{String.valueOf(r.statusCode()), r.body()};
        } catch (Exception e) {
            return new String[]{"0", "{\"error\":\"" + motivoSinConexion(e).replace("\"", "'") + "\"}"};
        }
    }

    /** Explica en cristiano por qué no se ha podido hablar con el servidor, en vez de decir siempre lo mismo. */
    private static String motivoSinConexion(Throwable e) {
        String base = "No hay conexión con bitacora26.es";
        for (Throwable t = e; t != null; t = t.getCause()) {
            String n = t.getClass().getSimpleName(), m = t.getMessage() == null ? "" : t.getMessage();
            if (t instanceof java.net.UnknownHostException)
                return base + ": este ordenador no encuentra la dirección. Mira si tienes internet.";
            if (t instanceof java.net.http.HttpTimeoutException || n.contains("Timeout"))
                return base + ": el servidor ha tardado demasiado en contestar. Vuelve a intentarlo en un minuto.";
            if (t instanceof java.net.ConnectException)
                return base + ": no se ha podido conectar. Puede ser tu red (un cortafuegos o el wifi del móvil).";
            if (n.contains("CertPath") || n.contains("Validator") || m.contains("certificate") || m.contains("PKIX"))
                return base + ": falla la comprobación de seguridad. Suele ser la FECHA Y LA HORA del ordenador mal puestas, o un antivirus que se mete por medio.";
            if (t instanceof javax.net.ssl.SSLException)
                return base + ": la conexión segura ha fallado. Suele ser un antivirus que revisa las conexiones.";
            if (t instanceof java.io.IOException && m.contains("GOAWAY"))
                return base + ": el servidor ha cortado la conexión. Vuelve a intentarlo.";
        }
        String m = e.getMessage();
        return base + (m == null || m.isBlank() ? "." : ": " + m);
    }

    private String miPubCuentas() throws Exception {
        return java.util.Base64.getEncoder().encodeToString(app.radioclub.llaveDispositivo().getPublic().getEncoded());
    }

    /** Petición firmada con la llave de este ordenador. */
    String[] firmadoB26(String ind, String accion, String datos) {
        try {
            java.security.KeyPair kp = app.radioclub.llaveDispositivo();
            long t = tCuentas();
            String s = app.radioclub.firmar(kp.getPrivate(), "B26\n" + accion + "\n" + ind + "\n" + t + "\n" + datos);
            String cuerpo = "{\"ind\":\"" + app.jsonTexto(ind) + "\",\"pub\":\"" + app.jsonTexto(miPubCuentas()) + "\",\"t\":" + t
                    + ",\"accion\":\"" + app.jsonTexto(accion) + "\",\"datos\":\"" + app.jsonTexto(datos) + "\",\"s\":\"" + s + "\"}";
            String[] r = postCuentas("/firmado", cuerpo);
            if ("403".equals(r[0]) && r[1].contains("no está vinculado")) cuentaYaNoVinculada(ind);
            return r;
        } catch (Exception e) {
            return new String[]{"0", "{\"error\":\"" + app.jsonTexto(String.valueOf(e.getMessage())) + "\"}"};
        }
    }

    private static boolean verdadJson(String o, String k) {
        return Pattern.compile("\"" + k + "\"\\s*:\\s*true").matcher(o).find();
    }

    static String errorJson(String[] r) {
        String e = LibroGuardiaUI.campoJson(r[1], "error");
        return e.isEmpty() ? "respuesta " + r[0] : e;
    }

    /** Minutos desde 1970 (UTC) de una fecha dd/MM/yyyy y hora HH:mm guardadas en UTC. */
    private static long minutoUtc(String fecha, String hora) {
        try {
            java.time.LocalDateTime t = java.time.LocalDateTime.of(LocalDate.parse(fecha.trim(), LibroGuardiaUI.FMT_FECHA_UI),
                    LocalTime.parse(hora.trim().length() > 5 ? hora.trim().substring(0, 5) : hora.trim(), LibroGuardiaUI.FMT_HORA_UI));
            return t.toEpochSecond(ZoneOffset.UTC) / 60;
        } catch (Exception e) {
            return 0;
        }
    }

    /** Indicativo propio con el que se hizo un contacto: el de la estación (radioclub) o el del operador (HF o CB según la banda). */
    /** La cuenta (id) con la que se hizo un contacto: la de la estación (radioclub) o la del operador (HF o CB según la banda). */
    private String miIndicativoDelQso(Map<String, String[]> cacheOps, String operador, String estacion, String banda) {
        boolean cb = "CB".equalsIgnoreCase(banda == null ? "" : banda.trim());
        if (estacion != null && !estacion.isBlank()) return cuentaDeIndicativo(baseIndicativo(estacion), null);
        String op = operador == null ? "" : operador.trim().toUpperCase();
        String[] d = cacheOps.computeIfAbsent(op, app::leerDatosOperador);
        return cuentaDeIndicativo(baseIndicativo(cb ? d[1] : d[0]), cb ? "CB" : "HAM");
    }

    /** Arranca la comprobación en segundo plano (cada 5 minutos, si hay alguna cuenta en este ordenador). */
    private void arrancarCuentasB26() {
        if (hiloCuentas != null) return;
        hiloCuentas = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "CuentasB26");
            t.setDaemon(true);
            return t;
        });
        hiloCuentas.scheduleWithFixedDelay(() -> sincronizarCuentasB26(false), 30, 300, java.util.concurrent.TimeUnit.SECONDS);
    }

    /** Pide una comprobación ya (sin esperar a los 5 minutos). */
    /** Al guardar un contacto: si alguna cuenta manda la QSL sola, se sube y se manda enseguida (sin esperar los 5 minutos). */
    void contactoGuardado() {
        for (String c : cuentasB26()) if ("1".equals(LibroGuardiaUI.ConfigApp.get("QSL_" + c + "_AUTO", "0"))) { comprobarCuentasPronto(); return; }
    }

    private void comprobarCuentasPronto() {
        if (hiloCuentas == null) arrancarCuentasB26();
        hiloCuentas.schedule(() -> sincronizarCuentasB26(false), 2, java.util.concurrent.TimeUnit.SECONDS);
    }

    /** Sube los contactos nuevos o cambiados, recoge las confirmaciones, manda las QSL automáticas y mira el buzón. */
    /** Con «avisar» (a mano) devuelve cómo ha ido, para enseñarlo. */
    private String sincronizarCuentasB26(boolean avisar) {
        List<String> cuentas = cuentasB26();
        if (cuentas.isEmpty() || !syncCuentasEnMarcha.compareAndSet(false, true)) return "ya se está comprobando en este momento.";
        String problema = null;
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
            Map<String, String[]> cacheOps = new HashMap<>();
            // 1) Contactos nuevos o cambiados (y los que se han borrado)
            Map<String, List<String>> subir = new LinkedHashMap<>(), borrar = new LinkedHashMap<>();
            Map<String, List<Integer>> idsSubidos = new LinkedHashMap<>();
            Map<Integer, String> cuentaDeId = new HashMap<>();
            List<Integer> noMios = new ArrayList<>();
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery("SELECT id, COALESCE(uuid,''), COALESCE(operador,''), COALESCE(estacion,''), COALESCE(indicativo,''), "
                         + "COALESCE(fecha,''), COALESCE(hora,''), COALESCE(banda,''), COALESCE(modo,''), COALESCE(b26_cuenta,'') "
                         + "FROM qsos WHERE COALESCE(b26_sub,0) = 0 LIMIT 5000")) {
                while (rs.next()) {
                    int id = rs.getInt(1);
                    String uuid = rs.getString(2);
                    String cuenta = miIndicativoDelQso(cacheOps, rs.getString(3), rs.getString(4), rs.getString(8));
                    String antes = rs.getString(10);
                    if (!antes.isEmpty() && !antes.equals(cuenta) && cuentas.contains(antes) && !uuid.isEmpty()) {
                        borrar.computeIfAbsent(antes, k -> new ArrayList<>()).add(uuid);   // antes era de otra cuenta
                    }
                    long minuto = minutoUtc(rs.getString(6), rs.getString(7));
                    if (!cuentas.contains(cuenta) || minuto <= 0 || rs.getString(5).isBlank()) { noMios.add(id); continue; }
                    if (uuid.isEmpty()) {
                        uuid = java.util.UUID.randomUUID().toString();
                        try (PreparedStatement ps = conn.prepareStatement("UPDATE qsos SET uuid = ? WHERE id = ?")) {
                            ps.setString(1, uuid); ps.setInt(2, id); ps.executeUpdate();
                        }
                    }
                    subir.computeIfAbsent(cuenta, k -> new ArrayList<>()).add("{\"id\":\"" + app.jsonTexto(uuid) + "\",\"call\":\"" + app.jsonTexto(rs.getString(5).trim())
                            + "\",\"minuto\":" + minuto + ",\"banda\":\"" + app.jsonTexto(rs.getString(8).trim()) + "\",\"modo\":\"" + app.jsonTexto(rs.getString(9).trim()) + "\"}");
                    idsSubidos.computeIfAbsent(cuenta, k -> new ArrayList<>()).add(id);
                    cuentaDeId.put(id, cuenta);
                }
            }
            List<String> borradosVistos = new ArrayList<>();
            try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT uuid, COALESCE(cuenta,'') FROM b26_borrados")) {
                while (rs.next()) {
                    borradosVistos.add(rs.getString(1));
                    if (cuentas.contains(rs.getString(2))) borrar.computeIfAbsent(rs.getString(2), k -> new ArrayList<>()).add(rs.getString(1));
                }
            }
            if (!noMios.isEmpty()) {
                // Todo de una vez (una sola escritura en el disco): si no, con miles de contactos la base de datos
                // quedaba ocupada varios segundos y guardar un contacto a la vez podía fallar
                conn.setAutoCommit(false);
                try (PreparedStatement ps = conn.prepareStatement("UPDATE qsos SET b26_sub = 2 WHERE id = ?")) {
                    for (int id : noMios) { ps.setInt(1, id); ps.addBatch(); }
                    ps.executeBatch();
                    conn.commit();
                } catch (Exception ex) {
                    conn.rollback();
                    throw ex;
                } finally {
                    conn.setAutoCommit(true);
                }
            }
            Set<String> todas = new java.util.LinkedHashSet<>(subir.keySet());
            todas.addAll(borrar.keySet());
            boolean borradosBien = true;
            for (String cuenta : todas) {
                List<String> s = subir.getOrDefault(cuenta, List.of()), b = borrar.getOrDefault(cuenta, List.of());
                List<Integer> ids = idsSubidos.getOrDefault(cuenta, List.of());
                // Los borrados van primero y en trozos de 1000 (el servidor admite como mucho 2000 por envío:
                // juntos con 1000 contactos nuevos, muchos borrados hacían que el envío fallara siempre)
                boolean okCuenta = true;
                for (int j = 0; j < b.size() && okCuenta; j += 1000) {
                    StringBuilder bb = new StringBuilder();
                    for (String u : b.subList(j, Math.min(b.size(), j + 1000))) bb.append(bb.length() == 0 ? "" : ",").append('"').append(LibroGuardiaUI.jsonTexto(u)).append('"');
                    String[] r = firmadoB26(cuenta, "subir", "{\"qsos\":[],\"borrar\":[" + bb + "]}");
                    if (!"200".equals(r[0])) { problema = cuenta + ": " + errorJson(r); borradosBien = false; okCuenta = false; }
                }
                if (!okCuenta) continue;   // como antes: si falla una cuenta, se sigue con las demás
                for (int i = 0; i < s.size(); i += 1000) {
                    List<String> trozo = s.subList(i, Math.min(s.size(), i + 1000));
                    String[] r = firmadoB26(cuenta, "subir", "{\"qsos\":[" + String.join(",", trozo) + "],\"borrar\":[]}");
                    if (!"200".equals(r[0])) { problema = cuenta + ": " + errorJson(r); borradosBien = false; break; }
                    conn.setAutoCommit(false);   // los 1000 de una vez
                    try (PreparedStatement ps = conn.prepareStatement("UPDATE qsos SET b26_sub = 1, b26_cuenta = ? WHERE id = ?")) {
                        for (int id : ids.subList(Math.min(i, ids.size()), Math.min(ids.size(), i + 1000))) { ps.setString(1, cuentaDeId.get(id)); ps.setInt(2, id); ps.addBatch(); }
                        ps.executeBatch();
                        conn.commit();
                    } catch (Exception ex) {
                        conn.rollback();
                        throw ex;
                    } finally {
                        conn.setAutoCommit(true);
                    }
                }
            }
            if (borradosBien && !borradosVistos.isEmpty()) {
                conn.setAutoCommit(false);
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM b26_borrados WHERE uuid = ?")) {
                    for (String u : borradosVistos) { ps.setString(1, u); ps.addBatch(); }
                    ps.executeBatch();
                    conn.commit();
                } catch (Exception ex) {
                    conn.rollback();
                    throw ex;
                } finally {
                    conn.setAutoCommit(true);
                }
            }
            // 2) Confirmaciones (y QSL de cada contacto)
            if (problema == null) {
                Map<String, String[]> conf = new HashMap<>();   // uuid -> {cuenta, con, envio, recibo}
                boolean todoBien = true;
                for (String cuenta : cuentas) {
                    String[] r = firmadoB26(cuenta, "confirmados", "{}");
                    if (!"200".equals(r[0])) { problema = cuenta + ": " + errorJson(r); todoBien = false; break; }
                    Matcher m = Pattern.compile("\\{[^{}]*\\}").matcher(r[1].substring(Math.max(0, r[1].indexOf('['))));
                    while (m.find()) {
                        String o = m.group();
                        conf.put(app.campoJson(o, "id"), new String[]{cuenta, app.campoJson(o, "con"), verdadJson(o, "qsl_enviada") ? "1" : "0", verdadJson(o, "qsl_recibida") ? "1" : "0"});
                    }
                }
                if (todoBien) {
                    conn.setAutoCommit(false);
                    try (Statement st = conn.createStatement();
                         PreparedStatement ps = conn.prepareStatement("UPDATE qsos SET b26_conf = ?, b26_qsl = (COALESCE(b26_qsl,0) & ~3) | ? WHERE uuid = ?")) {
                        st.executeUpdate("UPDATE qsos SET b26_conf = '', b26_qsl = COALESCE(b26_qsl,0) & ~3 WHERE COALESCE(b26_conf,'') <> ''");
                        for (Map.Entry<String, String[]> e : conf.entrySet()) {
                            ps.setString(1, e.getValue()[1]);
                            ps.setInt(2, ("1".equals(e.getValue()[2]) ? 1 : 0) | ("1".equals(e.getValue()[3]) ? 2 : 0));
                            ps.setString(3, e.getKey());
                            ps.executeUpdate();
                        }
                        // Las QSL que me han llegado (aunque el contacto no esté confirmado en el servidor) siguen contando
                        st.executeUpdate("UPDATE qsos SET b26_qsl = COALESCE(b26_qsl,0) | 2 WHERE uuid IN "
                                + "(SELECT uuid_contacto FROM qsl_recibidas WHERE COALESCE(uuid_contacto,'') <> '' AND COALESCE(origen,'') = '')");
                        conn.commit();
                    } catch (Exception ex) {
                        conn.rollback();
                        throw ex;
                    } finally {
                        conn.setAutoCommit(true);
                    }
                    // 3) QSL automáticas: a los contactos confirmados a los que aún no se ha mandado
                    for (Map.Entry<String, String[]> e : conf.entrySet()) {
                        String cuenta = e.getValue()[0];
                        if (!"0".equals(e.getValue()[2]) || !"1".equals(LibroGuardiaUI.ConfigApp.get("QSL_" + cuenta + "_AUTO", "0"))) continue;
                        String err = enviarQslDeContacto(conn, e.getKey());
                        if (err != null) { problema = "QSL a " + e.getValue()[1] + ": " + err; break; }
                    }
                    // 3b) ... y a los contactos recién guardados (de los 3 últimos días), aunque aún no estén confirmados,
                    //     si la otra estación usa Bitácora 26. Si no la usa, se vuelve a probar al día siguiente.
                    if (problema == null) enviarQslAlGuardar(conn, cuentas, conf.keySet());
                }
            }
            // 4) QSL que han llegado: se guardan en Documentos\Libro de Guardia\QSL y se borran del servidor
            int qslNuevas = descargarQslNuevas(conn, cuentas);
            enlazarQslSueltas(conn);
            asociarImagenesDeCarpeta(conn);
            int diplomasNuevos = descargarDiplomasNuevos(cuentas);
            if (qslNuevas + diplomasNuevos > 0) avisarLlegadas(qslNuevas, diplomasNuevos);
            java.util.List<String> sinCondiciones = new java.util.ArrayList<>();
            Radioclub.reintentarCambiosDeCuentaPendientes(this);   // contraseñas cambiadas sin conexión (1.93)
            for (String cuenta : cuentas) {
                String[] r = firmadoB26(cuenta, "estado", "{}");
                if ("200".equals(r[0]) && r[1].contains("\"condiciones_al_dia\"") && !verdadJson(r[1], "condiciones_al_dia")) sinCondiciones.add(cuenta);
                if ("200".equals(r[0])) {
                    LibroGuardiaUI.ConfigApp.put("B26_CUENTA_" + cuenta + "_VERIF", verdadJson(r[1], "verificado") ? "1" : "0");
                    long cambio = app.numeroJson(r[1], "clave_cambio");
                    long sabido = Long.parseLong(LibroGuardiaUI.ConfigApp.get("B26_CLAVE_CAMBIO_" + cuenta, "0").replaceAll("[^0-9]", "0"));
                    if (cambio > sabido) {   // la contraseña se ha cambiado en la web (o en otro ordenador)
                        for (String op : app.obtenerListaOperadores()) if (cuenta.equals(cuentaB26DeOperador(op))) LibroGuardiaUI.ConfigApp.put("OPERADOR_FICHA_" + op + "_CLAVE_OBSOLETA", "1");
                        LibroGuardiaUI.ConfigApp.put("B26_CLAVE_CAMBIO_" + cuenta, String.valueOf(cambio));
                    }
                }
            }
            qslSinLeer = contarQslSinVer();
            if (!sinCondiciones.isEmpty()) SwingUtilities.invokeLater(() -> pedirCondiciones(sinCondiciones));
        } catch (Exception ex) {
            problema = String.valueOf(ex.getMessage());
        } finally {
            syncCuentasEnMarcha.set(false);
        }
        ultimoProblemaCuentas = problema;
        final String p = problema;
        SwingUtilities.invokeLater(() -> {
            actualizarMenuQsl();
            if (app.tablaQSOs != null && !app.mostrandoVistaPuntos && !app.mostrandoVistaCB) app.cargarQSOsDesdeBaseDatos();
        });
        return p == null ? "contactos subidos, confirmaciones al día y QSL descargadas."
                + (qslSinLeer > 0 ? " Tienes " + qslSinLeer + " sin ver en «QSL recibidas»." : "")
                : "no se ha podido completar: " + p;
    }

    /** Cuentas a las que ya se les ha preguntado en esta sesión por las condiciones nuevas. */
    private final java.util.Set<String> condicionesPreguntadas = new java.util.HashSet<>();

    /**
     * Las condiciones de uso han cambiado (o la cuenta es de antes de que existieran): hasta aceptarlas,
     * la ficha de esa cuenta no la ven los demás. Se pregunta una vez por sesión.
     */
    private void pedirCondiciones(java.util.List<String> cuentas) {
        for (String cuenta : cuentas) {
            if (!condicionesPreguntadas.add(cuenta)) continue;
            JCheckBox chk = new JCheckBox("<html>He leído y acepto las <b>condiciones de uso</b> y la <b>política de privacidad</b>.</html>");
            JButton bCond = new JButton("Leer las condiciones de uso");
            bCond.addActionListener(e -> { try { Desktop.getDesktop().browse(new URI("https://bitacora26.es/condiciones.html")); } catch (Exception ignored) { } });
            JButton bPriv = new JButton("Leer la política de privacidad");
            bPriv.addActionListener(e -> { try { Desktop.getDesktop().browse(new URI("https://bitacora26.es/privacidad.html")); } catch (Exception ignored) { } });
            JPanel leer = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            leer.add(bCond);
            leer.add(bPriv);
            Object[] form = {"<html>Las condiciones de uso de la cuenta Bitácora 26 de <b>" + indicativoParaMostrar(cuenta) + "</b> son nuevas.<br><br>"
                    + "<b>Novedad:</b> tu LOG completo se guarda en bitacora26.es como copia de seguridad y lo puedes ver,<br>"
                    + "cambiar, importar y exportar desde la web (lo que cambies allí llega a la aplicación y al revés).<br>"
                    + "Los demás usuarios de Bitácora 26 verán tu nombre, QTH y Grid cuando anoten un contacto contigo.<br>"
                    + "Tu correo no se enseña nunca. <b>Hasta que las aceptes no tendrás LOG en la web, Cluster ni el resto de servicios.</b></html>", leer, chk};
            Object[] botones = {"Aceptar", "Ahora no"};
            while (true) {
                int r = JOptionPane.showOptionDialog(app, form, "Condiciones de uso", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, botones, botones[0]);
                if (r != 0) break;
                if (!chk.isSelected()) {
                    JOptionPane.showMessageDialog(app, "Marca la casilla después de leerlas.", "Condiciones de uso", JOptionPane.INFORMATION_MESSAGE);
                    continue;
                }
                String[] res = firmadoB26(cuenta, "condiciones_aceptar", "{\"acepto\":true}");
                if (!"200".equals(res[0]))
                    JOptionPane.showMessageDialog(app, "0".equals(res[0]) ? "No hay conexión con bitacora26.es; se volverá a preguntar." : errorJson(res),
                            "Condiciones de uso", JOptionPane.WARNING_MESSAGE);
                break;
            }
        }
    }

    /** Desde la ventana de actualizar: las condiciones aceptadas allí se apuntan en todas mis cuentas. */
    void aceptarCondicionesEnTodas() {
        Thread t = new Thread(() -> {
            for (String cuenta : cuentasB26()) firmadoB26(cuenta, "condiciones_aceptar", "{\"acepto\":true}");
        }, "AceptarCondiciones");
        t.setDaemon(true);
        t.start();
    }

    void actualizarMenuQsl() {
        if (menuQsl == null) return;
        int n = qslSinLeer;
        menuQsl.setText(n > 0 ? "QSL (" + n + ")" : "QSL");
        menuQsl.setForeground(n > 0 ? app.TEMA_AMBAR : null);
        // Los diplomas no son QSL: se avisan en Actividades → Diplomas recibidos
        int d = diplomasSinVer();
        if (menuActividades != null) {
            menuActividades.setText(d > 0 ? "Actividades (" + d + ")" : "Actividades");
            menuActividades.setForeground(d > 0 ? app.TEMA_AMBAR : null);
        }
        if (itemDiplomasRecibidos != null) itemDiplomasRecibidos.setText(d > 0 ? "Diplomas recibidos (" + d + ")" : "Diplomas recibidos");
    }

    /** Texto de la columna "Confirmación". */
    /**
     * 2.58: QSL en papel (en b26_qsl). TOCADO: quien lo usa ha marcado o quitado algo; entonces, al sincronizar entre mis ordenadores, vale lo último
     * (las demás confirmaciones solo se suman, y una marca puesta por error no se podría quitar).
     */
    static final int PAPEL_ENV = 64, PAPEL_REC = 128, PAPEL_TOCADO = 256;

    static String textoConfirmacion(String conf, int qsl) {
        String t = sinPapel(conf, qsl), p = switch (qsl & (PAPEL_ENV | PAPEL_REC)) {
            case PAPEL_ENV -> "PAPEL ENV."; case PAPEL_REC -> "PAPEL REC."; case PAPEL_ENV | PAPEL_REC -> "PAPEL ENV. Y REC."; default -> ""; };
        if (p.isEmpty()) return t;
        if (t.isEmpty()) return ((qsl & PAPEL_REC) != 0 ? "★ " : "") + p;      // con su tarjeta en la mano, está confirmado
        return ((qsl & PAPEL_REC) != 0 && !t.startsWith("★") ? "★ " : "") + t + " · " + p;
    }

    private static String sinPapel(String conf, int qsl) {
        // Bits de b26_qsl: 1 = mandé mi QSL, 2 = me llegó su QSL (Bitácora 26), 4 = eQSL, 8 = LoTW, 16 = QRZ.com,
        // 32 = QSL que he puesto yo en la carpeta (papel escaneado, correo…) y está asociada al contacto
        StringBuilder online = new StringBuilder();
        if ((qsl & 8) != 0) online.append("LoTW");
        if ((qsl & 4) != 0) online.append(online.length() > 0 ? " · " : "").append("eQSL");
        if ((qsl & 16) != 0) online.append(online.length() > 0 ? " · " : "").append("QRZ");
        String b26;
        if (conf == null || conf.isEmpty()) {
            if ((qsl & 2) != 0 || (qsl & 32) != 0) b26 = (qsl & 1) != 0 ? "QSL ENV. Y REC." : "QSL RECIBIDA";   // me ha llegado su QSL: cuenta como confirmado
            else if (online.length() == 0) return (qsl & 1) != 0 ? "QSL ENVIADA" : "";   // QSL mandada sin estar confirmado
            else b26 = (qsl & 1) != 0 ? "QSL ENVIADA" : "";
        } else {
            b26 = switch ((qsl & 3) | ((qsl & 32) != 0 ? 2 : 0)) {
                case 1 -> "QSL ENVIADA";
                case 2 -> "QSL RECIBIDA";
                case 3 -> "QSL ENV. Y REC.";
                default -> "CONFIRMADO";
            };
        }
        return "★ " + b26 + (b26.isEmpty() || online.length() == 0 ? "" : " · ") + online;
    }

    // ---------------------------------------------------------------- QSL: diseño y creación de la imagen
    /** Datos propios para la QSL: {nombre, QTH, locator} del operador (o del radioclub) que tiene ese indicativo. */
    private String[] datosPropiosQsl(String cuentaId) {
        String cuenta = indDeCuenta(cuentaId);
        for (String op : app.obtenerListaOperadores()) {
            String[] d = app.leerDatosOperador(op);
            if (cuenta.equals(baseIndicativo(d[0])) || cuenta.equals(baseIndicativo(d[1]))) return new String[]{d[2], d[3], d[4]};
        }
        for (String k : new String[]{"RADIOCLUB_IND_HF", "RADIOCLUB_IND_CB", "RADIOCLUB_IND_ESP"}) {
            for (String i : LibroGuardiaUI.ConfigApp.get(k, "").split("[,;]")) {
                if (cuenta.equals(baseIndicativo(i))) return new String[]{LibroGuardiaUI.ConfigApp.get("RADIOCLUB_NOMBRE", ""), LibroGuardiaUI.ConfigApp.get("RADIOCLUB_QTH", ""), LibroGuardiaUI.ConfigApp.get("RADIOCLUB_GRID", "")};
            }
        }
        return new String[]{"", "", ""};
    }

    /** JPEG lo más pequeño posible (calidad bajando hasta quedar por debajo de 40 KB), marcado a 72 ppp. */
    static byte[] qslAJpeg(BufferedImage img) throws Exception {
        javax.imageio.ImageWriter w = ImageIO.getImageWritersByFormatName("jpeg").next();
        byte[] mejor = null;
        for (float q = 0.80f; q >= 0.35f; q -= 0.05f) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            try (javax.imageio.stream.ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
                w.setOutput(ios);
                javax.imageio.ImageWriteParam p = w.getDefaultWriteParam();
                p.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
                p.setCompressionQuality(q);
                javax.imageio.metadata.IIOMetadata md = w.getDefaultImageMetadata(new javax.imageio.ImageTypeSpecifier(img), p);
                try {   // 72 ppp
                    org.w3c.dom.Element arbol = (org.w3c.dom.Element) md.getAsTree("javax_imageio_jpeg_image_1.0");
                    org.w3c.dom.Element jfif = (org.w3c.dom.Element) arbol.getElementsByTagName("app0JFIF").item(0);
                    jfif.setAttribute("resUnits", "1");
                    jfif.setAttribute("Xdensity", String.valueOf(QSL_PPP));
                    jfif.setAttribute("Ydensity", String.valueOf(QSL_PPP));
                    md.setFromTree("javax_imageio_jpeg_image_1.0", arbol);
                } catch (Exception ignored) { }
                w.write(null, new javax.imageio.IIOImage(img, null, md), p);
            }
            mejor = out.toByteArray();
            if (mejor.length <= QSL_OBJETIVO_BYTES) break;
        }
        w.dispose();
        return mejor;
    }

    /** Manda la QSL de un contacto (por su uuid), esté confirmado o no. Devuelve null si ha ido bien, o el motivo. */
    private void enviarQslAlGuardar(Connection conn, List<String> cuentas, java.util.Set<String> confirmados) {
        java.util.Set<String> auto = new java.util.HashSet<>();
        for (String c : cuentas) if ("1".equals(LibroGuardiaUI.ConfigApp.get("QSL_" + c + "_AUTO", "0"))) auto.add(c);
        if (auto.isEmpty()) return;
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS qsl_auto_intentos (uuid TEXT PRIMARY KEY, proximo INTEGER)");
        } catch (Exception e) { return; }
        long ahoraMin = System.currentTimeMillis() / 60000;
        List<String[]> pendientes = new ArrayList<>();
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT q.uuid, COALESCE(q.indicativo,''), COALESCE(q.fecha,''), COALESCE(q.hora,''), "
                + "COALESCE(q.b26_cuenta,'') FROM qsos q LEFT JOIN qsl_auto_intentos i ON i.uuid = q.uuid "
                + "WHERE COALESCE(q.b26_sub,0) = 1 AND (COALESCE(q.b26_qsl,0) & 1) = 0 AND COALESCE(q.uuid,'') <> '' "
                + "AND (i.proximo IS NULL OR i.proximo < " + System.currentTimeMillis() + ") ORDER BY q.id DESC LIMIT 200")) {
            while (rs.next()) {
                if (confirmados.contains(rs.getString(1)) || !auto.contains(rs.getString(5))) continue;
                long m = minutoUtc(rs.getString(3), rs.getString(4));
                if (m <= 0 || ahoraMin - m > 3 * 24 * 60) continue;   // solo los de los 3 últimos días (no se manda a los antiguos de golpe)
                pendientes.add(new String[]{rs.getString(1), rs.getString(2)});
            }
        } catch (Exception e) { return; }
        int mandadas = 0;
        for (String[] p : pendientes) {
            if (mandadas >= 20) break;
            String err = enviarQslDeContacto(conn, p[0]);
            if (err == null) { mandadas++; continue; }
            // no usa Bitácora 26, hay varios con ese indicativo o aún no está subido: se vuelve a probar más tarde
            long espera = err.contains("aún no se ha subido") ? 2 * 60_000L : 24 * 3_600_000L;
            try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO qsl_auto_intentos (uuid, proximo) VALUES (?, ?)")) {
                ps.setString(1, p[0]); ps.setLong(2, System.currentTimeMillis() + espera); ps.executeUpdate();
            } catch (Exception ignored) { }
        }
    }

    private String enviarQslDeContacto(Connection conn, String uuid) {
        try {
            String[] c = null;   // 2.50: se lee y se cierra; luego, con calma, se dibuja y se manda (con la lectura abierta nadie más podía guardar)
            try (PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(indicativo,''), COALESCE(fecha,''), COALESCE(hora,''), COALESCE(banda,''), "
                    + "COALESCE(modo,''), COALESCE(rst_sent,''), COALESCE(b26_cuenta,''), COALESCE(b26_conf,''), COALESCE(freq_tx,'') FROM qsos WHERE uuid = ?")) {
                ps.setString(1, uuid);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) { c = new String[9]; for (int i = 0; i < 9; i++) c[i] = rs.getString(i + 1); }
                }
            }
            if (c == null) return "no está el contacto";
            String cuenta = c[6], hora = c[2];
            if (!cuentasB26().contains(cuenta)) return "no tienes la cuenta de ese indicativo en este ordenador";
            byte[] jpg = qslAJpeg(dibujarQsl(cuenta, new String[]{c[0], c[1], hora.length() > 5 ? hora.substring(0, 5) : hora,
                    c[3], c[4], c[5], c[8], c[7].isEmpty() ? "0" : "1"}));
            String[] r = firmadoB26(cuenta, "qsl_enviar", "{\"id\":\"" + app.jsonTexto(uuid) + "\",\"img\":\"" + java.util.Base64.getEncoder().encodeToString(jpg) + "\"}");
            if (!"200".equals(r[0])) return errorJson(r);
            try (PreparedStatement up = conn.prepareStatement("UPDATE qsos SET b26_qsl = b26_qsl | 1 WHERE uuid = ?")) {
                up.setString(1, uuid);
                up.executeUpdate();
            }
            return null;
        } catch (Exception e) {
            return String.valueOf(e.getMessage());
        }
    }

    // ---------------------------------------------------------------- Ventanas
    /** Menú "QSL" de la barra de arriba. */
    JMenu crearMenuQsl() {
        instanciaB26 = app;
        menuQsl = new JMenu("QSL");
        JMenuItem iDiseno = new JMenuItem("Diseñar mi QSL…");
        iDiseno.addActionListener(e -> abrirDisenoQsl());
        JMenuItem iBuzon = new JMenuItem("QSL recibidas…");
        qslSinLeer = contarQslSinVer();
        SwingUtilities.invokeLater(this::actualizarMenuQsl);
        iBuzon.addActionListener(e -> abrirBuzonQsl(null));
        JMenuItem iYa = new JMenuItem("Comprobar confirmaciones");   // 2.42: Bitácora 26, eQSL, LoTW y QRZ, de una vez
        iYa.setToolTipText("Mira y baja lo nuevo de Bitácora 26, eQSL, LoTW y QRZ.com");
        iYa.addActionListener(e -> comprobarConfirmaciones(null));
        JMenuItem iDiplomas = new JMenuItem("Diplomas recibidos…");
        iDiplomas.addActionListener(e -> abrirDiplomasRecibidos());
        menuQsl.add(iDiseno);
        menuQsl.add(iBuzon);
        menuQsl.addSeparator();
        menuQsl.add(iYa);
        arrancarCuentasB26();
        return menuQsl;
    }


    private JDialog ventanaConfirmaciones;

    /**
     * 2.42: QSL → Comprobar confirmaciones. Primero Bitácora 26 y luego eQSL, LoTW y QRZ.com (los que tengan «Bajar…» marcado).
     * Sin fechas pide solo lo nuevo; con «Elegir fechas…» se piden las de los contactos de esas fechas. No bloquea el programa.
     */
    private void comprobarConfirmaciones(ConfirmacionesOnline.Rango rango) {
        if (ventanaConfirmaciones != null && ventanaConfirmaciones.isShowing()) { ventanaConfirmaciones.toFront(); return; }
        JDialog d = new JDialog(app, "Comprobar confirmaciones", false);
        ventanaConfirmaciones = d;
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JTextArea t = new JTextArea(8, 50);
        t.setEditable(false);
        t.setFocusable(false);
        t.setLineWrap(true);
        t.setWrapStyleWord(true);
        t.setOpaque(false);
        t.setFont(new Font("Arial", Font.PLAIN, 13));
        JLabel estado = new JLabel("Comprobando… puedes seguir usando el programa.");
        estado.setFont(estado.getFont().deriveFont(Font.BOLD));
        estado.setForeground(app.TEMA_AMBAR);
        JButton bFechas = new JButton("Elegir fechas…"), bCerrar = new JButton("Cerrar");
        bFechas.setToolTipText("Para pedir otra vez a eQSL, LoTW y QRZ.com las confirmaciones de unas fechas concretas");
        bFechas.setEnabled(false);
        bFechas.addActionListener(e -> {
            ConfirmacionesOnline.Rango r = ConfirmacionesOnline.pedirFechas(app);
            if (r == null) return;
            d.dispose();
            comprobarConfirmaciones(r);
        });
        bCerrar.addActionListener(e -> d.dispose());
        JPanel p = new JPanel(new BorderLayout(0, 10)), bot = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        p.setBorder(BorderFactory.createEmptyBorder(12, 16, 10, 16));
        bot.add(bFechas);
        bot.add(bCerrar);
        p.add(estado, BorderLayout.NORTH);
        p.add(t, BorderLayout.CENTER);
        p.add(bot, BorderLayout.SOUTH);
        d.setContentPane(p);
        d.pack();
        d.setLocationRelativeTo(app);
        d.setVisible(true);
        t.setForeground(app.TEMA_TEXTO);   // después de abrir: el tema del programa pinta los textos en ámbar
        Thread h = new Thread(() -> {
            String b26 = cuentasB26().isEmpty() ? "sin cuenta conectada (se conecta en Mi Estación → Operador)." : sincronizarCuentasB26(true);
            SwingUtilities.invokeLater(() -> t.setText("Bitácora 26: " + b26 + "\n\neQSL, LoTW y QRZ.com: comprobando… (las imágenes de eQSL van despacio, puede tardar unos minutos)"));
            String online = ConfirmacionesOnline.comprobar(app, rango);
            SwingUtilities.invokeLater(() -> {
                t.setText("Bitácora 26: " + b26 + "\n\n" + online);
                estado.setText("Terminado");
                bFechas.setEnabled(true);
            });
        }, "ComprobarConfirmaciones");
        h.setDaemon(true);
        h.start();
    }

    private void avisoSinCuentaB26() {
        JOptionPane.showMessageDialog(app, "Para confirmar contactos y mandar QSL, conecta tu indicativo a tu cuenta Bitácora 26 en\n"
                + "\"Mi Estación → Operador\". Si aún no tienes cuenta, allí mismo hay un botón para crearla (es gratis).",
                "Cuenta Bitácora 26", JOptionPane.INFORMATION_MESSAGE);
    }

    /** La ventana principal (para las comprobaciones de contraseña, que son estáticas). */
    static volatile LibroGuardiaUI instanciaB26;

    /** Indicativo con cuenta Bitácora 26 vinculada en este ordenador de un operador ("" si no tiene). */
    static String cuentaB26DeOperador(String id) {
        String k = "OPERADOR_FICHA_" + id + "_";
        String hf = LibroGuardiaUI.ConfigApp.get(k + "HF", ""), cb = LibroGuardiaUI.ConfigApp.get(k + "CB", "");
        if (hf.isEmpty() && cb.isEmpty()) hf = id;
        String r = cuentaDeIndicativo(baseIndicativo(hf), "HAM");
        return r.isEmpty() ? cuentaDeIndicativo(baseIndicativo(cb), "CB") : r;
    }

    /** Fichas ya consultadas en esta sesión (para no gastar consultas: el servidor tiene un límite al día). */
    private final Map<String, List<String[]>> fichasB26 = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Ficha de un indicativo en la base de datos de Bitácora 26: lista de {nombre, qth, grid} (en CB puede haber
     * varios con el mismo indicativo). Lista vacía si no hay; null si no se puede (sin cuenta o sin conexión).
     * Se pide con la cuenta del operador (o la primera de este ordenador). Llamar fuera del hilo de Swing.
     */
    List<String[]> buscarFichasB26(String call, boolean cb) {
        String ind = baseIndicativo(call == null ? "" : call);
        if (ind.length() < 3) return null;
        if (!cb && !ind.matches(".*[0-9][A-Z]+")) return null;   // radioaficionado: solo indicativos completos (prefijo, número y letras)
        String clave = ind + "|" + (cb ? "CB" : "HAM");
        List<String[]> ya = fichasB26.get(clave);
        if (ya != null) return ya;
        String cuenta = LibroGuardiaUI.operadorActual == null ? "" : cuentaB26DeOperador(LibroGuardiaUI.operadorActual);
        if (cuenta.isEmpty()) {
            List<String> l = cuentasB26();
            if (l.isEmpty()) return null;
            cuenta = l.getFirst();
        }
        String[] r = firmadoB26(cuenta, "buscar", "{\"ind\":\"" + app.jsonTexto(ind) + "\"}");
        if (!"200".equals(r[0])) return null;
        List<String[]> lista = new ArrayList<>();
        Matcher m = Pattern.compile("\\{[^{}]*\\}").matcher(r[1].substring(Math.max(0, r[1].indexOf("\"fichas\""))));
        while (m.find()) {
            String f = m.group();
            if (cb != "CB".equals(app.campoJson(f, "tipo"))) continue;   // en CB, las fichas de CB; si no, las de radioaficionado
            String[] d = {app.campoJson(f, "nombre").trim().toUpperCase(), app.campoJson(f, "qth").trim().toUpperCase(), app.campoJson(f, "grid").trim().toUpperCase()};
            if (!(d[0] + d[1] + d[2]).isEmpty()) lista.add(d);
        }
        fichasB26.put(clave, lista);
        return lista;
    }

    /** ¿Es esta la contraseña de la cuenta? true/false, o null si no hay conexión. */
    Boolean comprobarClaveEnServidor(String cuenta, String clave) {
        String[] r = firmadoB26(cuenta, "clave_comprobar", "{\"clave\":\"" + app.jsonTexto(clave) + "\"}");
        if ("200".equals(r[0])) return true;
        if ("403".equals(r[0]) && r[1].contains("contraseña")) return false;
        return null;
    }

    /** Después de vincular o crear la cuenta: sus indicativos quedan en este ordenador. */
    private void guardarPerfilVinculado(String perfil) {
        List<String> l = cuentasB26();
        for (String[] par : new String[][]{{app.campoJson(perfil, "hf"), app.campoJson(perfil, "hf_id"), "HAM"}, {app.campoJson(perfil, "cb"), app.campoJson(perfil, "cb_id"), "CB"}}) {
            String ind = par[0], i = par[1].isEmpty() ? par[0] : par[1];   // i = id de la cuenta (en CB lleva un número)
            if (i.isEmpty()) continue;
            if (!l.contains(i)) l.add(i);
            LibroGuardiaUI.ConfigApp.put("B26_CUENTA_" + i + "_IND", baseIndicativo(ind));   // (el perfil lo trae tal como se escribió)
            LibroGuardiaUI.ConfigApp.put("B26_CUENTA_" + i + "_TIPO", par[2]);
            LibroGuardiaUI.ConfigApp.put("B26_CLAVE_CAMBIO_" + i, String.valueOf(app.numeroJson(perfil, "clave_cambio")));
            LibroGuardiaUI.ConfigApp.put("B26_CUENTA_" + i + "_PID", String.valueOf(app.campoJson(perfil, "correo").hashCode()));   // los indicativos de la misma cuenta
        }
        guardarCuentasB26(l);
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement()) {
            st.executeUpdate("UPDATE qsos SET b26_sub = 0 WHERE COALESCE(b26_sub,0) = 2");   // ahora sí pueden ser de una cuenta
        } catch (Exception ignored) { }
        comprobarCuentasPronto();
    }

    private static String nombreDeEsteOrdenador() {
        String n = System.getenv("COMPUTERNAME");
        if (n == null || n.isBlank()) n = System.getenv("HOSTNAME");
        return n == null ? "" : n.trim();
    }

    /** Pide el código que ha llegado al correo. null si se cancela. */
    private static String pedirCodigoCorreo(Component padre, String aQuien, String pruebas) {
        String cod = JOptionPane.showInputDialog(padre, "Te hemos mandado un código de 6 cifras a " + aQuien + ".\n"
                + "(Si no llega en unos minutos, mira en correo no deseado.)\n\nEscribe el código:", pruebas == null || pruebas.isEmpty() ? "" : pruebas);
        return cod == null ? null : cod.trim();
    }

    /**
     * "Ya tengo cuenta": indicativo + contraseña + código del correo. Este ordenador queda vinculado.
     * Devuelve {perfil JSON, contraseña} o null.
     */
    private String[] vincularCuentaB26(Component padre, String indInicial) {
        JTextField txtInd = new JTextField(baseIndicativo(indInicial == null ? "" : indInicial), 14);
        app.aplicarFiltroMayusculas(txtInd);
        JPasswordField pf = new JPasswordField(16);
        if (JOptionPane.showConfirmDialog(padre, new Object[]{"Indicativo de tu cuenta (de radioaficionado o de CB):", txtInd,
                        "Contraseña de tu cuenta:", pf}, "Ya tengo cuenta Bitácora 26", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                != JOptionPane.OK_OPTION) return null;
        String ind = baseIndicativo(txtInd.getText());
        String clave = new String(pf.getPassword());
        if (!ind.matches("[A-Z0-9]{2,30}") || clave.isEmpty()) {
            JOptionPane.showMessageDialog(padre, "Escribe el indicativo de tu cuenta y su contraseña.", "Cuenta Bitácora 26", JOptionPane.INFORMATION_MESSAGE);
            return null;
        }
        try {
            java.security.KeyPair kp = app.radioclub.llaveDispositivo();
            long t = tCuentas();
            String[] r = postCuentas("/vincular", "{\"ind\":\"" + app.jsonTexto(ind) + "\",\"clave\":\"" + app.jsonTexto(clave) + "\",\"pub\":\"" + app.jsonTexto(miPubCuentas())
                    + "\",\"equipo\":\"" + app.jsonTexto(nombreDeEsteOrdenador()) + "\",\"t\":" + t + ",\"s\":\"" + app.radioclub.firmar(kp.getPrivate(), "VINCULAR\n" + ind + "\n" + t) + "\"}");
            if (!"200".equals(r[0])) { JOptionPane.showMessageDialog(padre, errorJson(r), "Cuenta Bitácora 26", JOptionPane.WARNING_MESSAGE); return null; }
            for (int intento = 0; intento < 5; intento++) {
                String cod = pedirCodigoCorreo(padre, app.campoJson(r[1], "correo"), app.campoJson(r[1], "codigo_pruebas"));
                if (cod == null) return null;
                long t2 = tCuentas();
                String[] v = postCuentas("/vincular_codigo", "{\"ind\":\"" + app.jsonTexto(ind) + "\",\"pub\":\"" + app.jsonTexto(miPubCuentas()) + "\",\"codigo\":\""
                        + app.jsonTexto(cod) + "\",\"t\":" + t2 + ",\"s\":\"" + app.radioclub.firmar(kp.getPrivate(), "VINCULAR_CODIGO\n" + ind + "\n" + cod + "\n" + t2) + "\"}");
                if ("200".equals(v[0])) {
                    String perfil = v[1].substring(Math.max(0, v[1].indexOf("\"perfil\"")));
                    guardarPerfilVinculado(perfil);
                    return new String[]{perfil, clave};
                }
                JOptionPane.showMessageDialog(padre, errorJson(v), "Código", JOptionPane.WARNING_MESSAGE);
                if (v[1].contains("caducado") || v[1].contains("Demasiados")) return null;
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(padre, "No se ha podido: " + ex.getMessage(), "Cuenta Bitácora 26", JOptionPane.WARNING_MESSAGE);
        }
        return null;
    }

    /** Botón «Crear cuenta» siempre en ámbar, como en la ficha del operador. */
    static void pintarCrearCuenta(JButton b) {
        b.setFont(b.getFont().deriveFont(Font.BOLD));
        b.setBackground(LibroGuardiaUI.TEMA_AMBAR);
        b.setForeground(new Color(27, 20, 4));
    }

    /** Ventana de opciones en la que el botón «Crear cuenta» sale en ámbar. Devuelve el número del botón pulsado (o -1). */
    static int opcionesCuenta(Component padre, Object mensaje, String titulo, int tipo, String... textos) {
        // Los botones se crean ANTES que la ventana: con botones vacíos Java da un error y la ventana no sale
        JButton[] bs = new JButton[textos.length];
        for (int i = 0; i < textos.length; i++) {
            bs[i] = new JButton(textos[i]);
            if ("Crear cuenta".equals(textos[i])) pintarCrearCuenta(bs[i]);
        }
        JOptionPane pane = new JOptionPane(mensaje, tipo, JOptionPane.DEFAULT_OPTION, null, bs);
        for (JButton b : bs) b.addActionListener(e -> pane.setValue(b));
        pane.setInitialValue(bs[0]);
        JDialog d = pane.createDialog(padre, titulo);
        d.setVisible(true);
        d.dispose();
        for (int i = 0; i < bs.length; i++) if (bs[i] == pane.getValue()) return i;
        return -1;
    }

    /** ¿Hay alguna cuenta Bitácora 26 conectada en este ordenador? */
    boolean hayCuenta() { return !cuentasB26().isEmpty(); }

    /** «Ya tengo cuenta» desde la bienvenida (sin ficha de operador todavía). Devuelve {perfil JSON, contraseña} o null. */
    String[] vincularDesdeBienvenida(Component padre) { return vincularCuentaB26(padre, ""); }

    static final int DIAS_SIN_CUENTA = 5;

    /**
     * Sincronizar (ordenadores o radioclub) necesita cuenta. Quien ya sincronizaba sin cuenta tiene 5 días desde el primer aviso.
     * Devuelve true si se puede sincronizar ahora.
     */
    boolean sincronizarPermitido() {
        // 7-dic-2026: sincronizar (mis ordenadores por Drive, radioclub por Drive o FTP) ya NO depende de tener cuenta
        // ni del servidor: si bitacora26.es falta, la aplicación sigue sincronizando igual.
        return true;
    }

    /** Días que le quedan a quien sincronizaba sin cuenta (empieza a contar en el primer aviso). */
    int diasSinCuentaRestantes() {
        long desde = 0;
        try { desde = Long.parseLong(LibroGuardiaUI.ConfigApp.get("SIN_CUENTA_AVISO_DESDE", "0")); } catch (Exception ignored) { }
        if (desde <= 0) { desde = System.currentTimeMillis(); LibroGuardiaUI.ConfigApp.put("SIN_CUENTA_AVISO_DESDE", String.valueOf(desde)); }
        long quedan = DIAS_SIN_CUENTA * 86_400_000L - (System.currentTimeMillis() - desde);
        return quedan <= 0 ? 0 : (int) Math.ceil(quedan / 86_400_000.0);
    }

    /**
     * Para lo que solo se puede hacer con cuenta. Si no hay, lo explica y ofrece crearla o entrar.
     * Devuelve true si (ya) hay cuenta.
     */
    boolean exigirCuenta(Component padre, String que) {
        if (hayCuenta()) return true;
        int r = opcionesCuenta(padre, "<html>Para <b>" + que + "</b> hace falta una cuenta de Bitácora 26.<br><br>"
                        + "La cuenta es <b>gratuita</b> y se crea en un momento con tus datos.</html>",
                "Hace falta una cuenta", JOptionPane.INFORMATION_MESSAGE, "Crear cuenta", "Ya tengo cuenta", "Cancelar");
        if (r == 1) {
            vincularCuentaB26(padre, app.operadorActual);
        } else if (r == 0) {
            crearCuentaConMiFicha(padre);
        }
        return hayCuenta();
    }

    /** Crea la cuenta con la ficha del operador actual (pide solo la contraseña). */
    private void crearCuentaConMiFicha(Component padre) {
        String[] d = app.leerDatosOperador(app.operadorActual == null ? "" : app.operadorActual);
        if (d[2].isBlank() || d[3].isBlank() || !d[4].trim().toUpperCase().matches("[A-R]{2}[0-9]{2}([A-X]{2})?")) {
            JOptionPane.showMessageDialog(padre, "Para crear la cuenta hacen falta tu nombre, tu QTH y tu Grid.\n\n"
                    + "Rellénalos en Mi Estación → Operador (mis datos y mi cuenta) y pulsa allí «Crear cuenta».", "Crear cuenta", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JPasswordField p1 = new JPasswordField(16), p2 = new JPasswordField(16);
        while (true) {
            if (JOptionPane.showConfirmDialog(padre, new Object[]{"<html>Se creará la cuenta de <b>" + (d[0].isBlank() ? d[1] : d[0]) + "</b> con tus datos.<br><br>"
                            + "Contraseña de la cuenta (al menos 8 caracteres):</html>", p1, "Repítela:", p2},
                    "Crear cuenta", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            char[] c1 = p1.getPassword(), c2 = p2.getPassword();
            if (c1.length < 8) { JOptionPane.showMessageDialog(padre, "La contraseña tiene que tener al menos 8 caracteres.", "Crear cuenta", JOptionPane.WARNING_MESSAGE); continue; }
            if (!java.util.Arrays.equals(c1, c2)) { JOptionPane.showMessageDialog(padre, "Las dos contraseñas no coinciden.", "Crear cuenta", JOptionPane.WARNING_MESSAGE); continue; }
            if (crearCuentaB26(padre, d[0], d[1], d[2], d[3], d[4], c1) != null)
                JOptionPane.showMessageDialog(padre, "¡Cuenta creada! Este ordenador ya está conectado.", "Crear cuenta", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
    }

    /** Al abrir: a quien ya sincronizaba sin cuenta se le avisa de los días que le quedan (y luego de que está parado). */
    void avisarSincronizarSinCuenta() {
        if (sincronizarPermitido()) return;   // ya no hace falta cuenta para sincronizar (7-dic-2026)
        if (hayCuenta() || !(app.radioclub.syncActivo() || app.radioclub.syncOpActivo())) return;
        int dias = diasSinCuentaRestantes();
        String txt = dias > 0
                ? "<html>Ahora, para <b>sincronizar tus ordenadores y con el radioclub</b> hace falta una cuenta de Bitácora 26 (es gratuita).<br><br>"
                + "De momento te sigue funcionando: tienes <b>" + dias + (dias == 1 ? " día" : " días") + "</b> para crearla.<br>"
                + "Pasado ese tiempo, la sincronización se parará hasta que la crees.</html>"
                : "<html><b>La sincronización está parada</b> porque no tienes cuenta de Bitácora 26.<br><br>"
                + "Crea tu cuenta (es gratuita) o entra con la que tengas y volverá a funcionar.</html>";
        int r = opcionesCuenta(app, txt, "Cuenta de Bitácora 26", dias > 0 ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE,
                "Crear cuenta", "Ya tengo cuenta", dias > 0 ? "Más tarde" : "Cancelar");
        if (r == 1) vincularCuentaB26(app, app.operadorActual);
        else if (r == 0) crearCuentaConMiFicha(app);
    }

    /** Añade a mi cuenta el otro indicativo (el de CB o el de radioaficionado). */
    private boolean anadirIndicativoB26(Component padre, String con, String ind, String tipo) {
        // "con" es un indicativo que ya está en la cuenta (en este ordenador puede haber cuentas de varios operadores)
        if (con == null || !cuentasB26().contains(con)) return false;
        String[] r = firmadoB26(con, "indicativo_anadir", "{\"ind\":\"" + app.jsonTexto(baseIndicativo(ind)) + "\",\"tipo\":\"" + tipo + "\"}");
        if (!"200".equals(r[0])) {
            JOptionPane.showMessageDialog(padre, "0".equals(r[0]) ? "No hay conexión con bitacora26.es." : errorJson(r), "Cuenta Bitácora 26", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        guardarPerfilVinculado(r[1].substring(Math.max(0, r[1].indexOf("\"perfil\""))));
        JOptionPane.showMessageDialog(padre, "Hecho: " + ind.trim().toUpperCase() + " está ya en tu cuenta (y en la web).", "Cuenta Bitácora 26", JOptionPane.INFORMATION_MESSAGE);
        return true;
    }

    /** "Crear mi cuenta" con los datos de la ficha del operador. Devuelve el perfil JSON o null. */
    private String crearCuentaB26(Component padre, String hf, String cb, String nombre, String qth, String grid, char[] clave) {
        JTextField txtCorreo = new JTextField(24);
        JCheckBox chkAcepto = new JCheckBox("<html>He leído y acepto las <b>condiciones de uso</b> y la <b>política de privacidad</b><br>"
                + "(qué datos se guardan, quién los ve y para qué se usan).</html>");
        JButton bLeerCond = new JButton("Leer las condiciones de uso");
        bLeerCond.addActionListener(e -> {
            try { Desktop.getDesktop().browse(new URI("https://bitacora26.es/condiciones.html")); } catch (Exception ignored) { }
        });
        JButton bLeer = new JButton("Leer la política de privacidad");
        bLeer.addActionListener(e -> {
            try { Desktop.getDesktop().browse(new URI("https://bitacora26.es/privacidad.html")); } catch (Exception ignored) { }
        });
        JPanel leer = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        leer.add(bLeerCond);
        leer.add(bLeer);
        // Nombre y apellidos, QTH y locator son obligatorios para todos (como en la web)
        java.util.List<String> faltan = new java.util.ArrayList<>();
        if (nombre == null || nombre.isBlank()) faltan.add("nombre y apellidos");
        if (qth == null || qth.isBlank()) faltan.add("QTH");
        if (grid == null || grid.isBlank()) faltan.add("locator (Grid)");
        if (!faltan.isEmpty()) {
            JOptionPane.showMessageDialog(padre, "Para crear la cuenta hace falta rellenar antes en la ficha del operador: " + String.join(", ", faltan) + ".\n"
                    + "Si no sabes tu locator, búscalo en el mapa con el botón que hay junto al Grid.", "Crear cuenta Bitácora 26", JOptionPane.INFORMATION_MESSAGE);
            return null;
        }
        JPanel filaCorreo = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filaCorreo.add(new JLabel("Tu correo:"));
        filaCorreo.add(txtCorreo);
        java.util.List<Object> partes = new java.util.ArrayList<>(java.util.List.of(
                "<html>Se creará con <b>" + String.join(" · ", app.radioclub.textosNoVacios(hf.toUpperCase(), cb.toUpperCase())) + "</b> y la contraseña de la ficha.</html>",
                filaCorreo));
        partes.add("<html><font size='2'>Los demás usuarios de Bitácora 26 verán tu indicativo, nombre y apellidos, QTH y locator cuando anoten un contacto contigo<br>"
                + "y, si pulsas ON AIR, en el Cluster.<br>"
                + "Tu correo no se enseña nunca.</font></html>");
        partes.add(chkAcepto);
        partes.add(leer);
        Object[] form = partes.toArray();
        Object[] botones = {"Mandarme el código", "Cancelar"};
        String correo;
        while (true) {
            if (JOptionPane.showOptionDialog(padre, form, "Crear cuenta Bitácora 26", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, botones, botones[0]) != 0) return null;
            correo = txtCorreo.getText().trim();
            String falta = !correo.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+") ? "Escribe tu correo: te llegará un código."
                    : !chkAcepto.isSelected() ? "Para crear la cuenta tienes que aceptar las condiciones de uso y la política de privacidad." : null;
            if (falta == null) break;
            JOptionPane.showMessageDialog(padre, falta, "Crear cuenta", JOptionPane.INFORMATION_MESSAGE);
        }
        try {
            java.security.KeyPair kp = app.radioclub.llaveDispositivo();
            long t = tCuentas();
            String c = correo.trim().toLowerCase();
            String[] r = postCuentas("/registro", "{\"hf\":\"" + app.jsonTexto(hf) + "\",\"cb\":\"" + app.jsonTexto(cb) + "\",\"nombre\":\"" + app.jsonTexto(nombre)
                    + "\",\"qth\":\"" + app.jsonTexto(qth) + "\",\"grid\":\"" + app.jsonTexto(grid) + "\",\"correo\":\"" + app.jsonTexto(c) + "\",\"clave\":\""
                    + app.jsonTexto(new String(clave)) + "\",\"acepto\":true,\"condiciones\":true,\"pub\":\"" + app.jsonTexto(miPubCuentas()) + "\",\"equipo\":\"" + app.jsonTexto(nombreDeEsteOrdenador())
                    + "\",\"t\":" + t + ",\"s\":\"" + app.radioclub.firmar(kp.getPrivate(), "REGISTRO\n" + c + "\n" + t) + "\"}");
            if (!"200".equals(r[0])) { JOptionPane.showMessageDialog(padre, errorJson(r), "Crear mi cuenta", JOptionPane.WARNING_MESSAGE); return null; }
            for (int intento = 0; intento < 5; intento++) {
                String cod = pedirCodigoCorreo(padre, c, app.campoJson(r[1], "codigo_pruebas"));
                if (cod == null) return null;
                String[] v = postCuentas("/registro_verificar", "{\"correo\":\"" + app.jsonTexto(c) + "\",\"codigo\":\"" + app.jsonTexto(cod) + "\"}");
                if ("200".equals(v[0])) {
                    String perfil = v[1].substring(Math.max(0, v[1].indexOf("\"perfil\"")));
                    guardarPerfilVinculado(perfil);
                    return perfil;
                }
                JOptionPane.showMessageDialog(padre, errorJson(v), "Código", JOptionPane.WARNING_MESSAGE);
                if (v[1].contains("caducado") || v[1].contains("Demasiados")) return null;
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(padre, "No se ha podido: " + ex.getMessage(), "Crear mi cuenta", JOptionPane.WARNING_MESSAGE);
        }
        return null;
    }


    /** El servidor ya no reconoce este ordenador en esa cuenta (se quitó desde la web, o la cuenta ya no existe). */
    private void cuentaYaNoVinculada(String ind) {
        List<String> l = cuentasB26();
        if (!l.remove(ind)) return;
        guardarCuentasB26(l);
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); PreparedStatement ps = conn.prepareStatement(
                "UPDATE qsos SET b26_sub = 0, b26_conf = '', b26_qsl = COALESCE(b26_qsl,0) & ~3, b26_cuenta = '' WHERE b26_cuenta = ?")) {
            ps.setString(1, ind); ps.executeUpdate();
        } catch (Exception ignored) { }
        SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(app, "Este ordenador ya no está vinculado a la cuenta de " + ind + ".\n"
                + "(Se quitó desde la web o la cuenta ya no existe.)\n\n"
                + "Para volver a usarla: Mi Estación → Operador → «Ya tengo cuenta» (o «Crear mi cuenta»).",
                "Cuenta Bitácora 26", JOptionPane.INFORMATION_MESSAGE));
    }

    /** Recuadro "Cuenta Bitácora 26" de la ficha del operador (opcional). campos = HF, CB, nombre, QTH, grid. */
    JPanel panelCuentaB26Operador(JTextField[] campos, JPasswordField pf1, JPasswordField pf2, JLabel notaClave, String notaBase) {
        JPanel caja = new JPanel(new BorderLayout(6, 6));
        caja.setOpaque(false);
        javax.swing.border.TitledBorder borde = BorderFactory.createTitledBorder("Cuenta Bitácora 26 (opcional)");
        caja.setBorder(borde);
        JLabel lbl = new JLabel();
        JButton bCrear = new JButton("Crear cuenta"), bTengo = new JButton("Ya tengo cuenta"), bGestionar = new JButton("Gestionar mi cuenta…");
        pintarCrearCuenta(bCrear);
        // Aviso solo cuando hace falta: un indicativo de la ficha que no está en la cuenta
        JPanel aviso = new JPanel(new BorderLayout(8, 0));
        aviso.setBackground(new Color(70, 58, 30));
        aviso.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(200, 150, 50)), BorderFactory.createEmptyBorder(4, 8, 4, 4)));
        JLabel lblAviso = new JLabel();
        lblAviso.setForeground(Color.WHITE);
        JButton bAnadir = new JButton("Añadir");
        aviso.add(lblAviso, BorderLayout.CENTER);
        aviso.add(bAnadir, BorderLayout.EAST);
        final String[] queAnadir = {"", "", ""};   // indicativo como se escribió, tipo, cuenta con la que se pide
        Runnable pintar = () -> {
            String hfTxt = campos[0].getText().trim().toUpperCase(), cbTxt = campos[1].getText().trim().toUpperCase();
            String hf = baseIndicativo(hfTxt), cb = baseIndicativo(cbTxt);
            String cuentaHf = cuentaDeIndicativo(hf, "HAM"), cuentaCb = cuentaDeIndicativo(cb, "CB");
            boolean conectada = !cuentaHf.isEmpty() || !cuentaCb.isEmpty();
            borde.setTitle(conectada ? "Cuenta Bitácora 26" : "Cuenta Bitácora 26 (opcional)");
            if (conectada) {
                lbl.setText("<html><font color='#4cd07d'><b>✓ Conectada:</b></font> "
                        + String.join(" · ", app.radioclub.textosNoVacios(cuentaHf.isEmpty() ? "" : hfTxt, cuentaCb.isEmpty() ? "" : cbTxt)) + "</html>");
            } else {
                lbl.setText("<html><font color='#8796ad'>Sin cuenta: confirmaciones y QSL desactivadas</font></html>");
            }
            bCrear.setVisible(!conectada);
            bTengo.setVisible(!conectada);
            bGestionar.setVisible(conectada);
            // ¿Falta en la cuenta alguno de los indicativos de la ficha?
            queAnadir[0] = !conectada ? "" : !hf.isEmpty() && cuentaHf.isEmpty() ? hfTxt : !cb.isEmpty() && cuentaCb.isEmpty() ? cbTxt : "";
            queAnadir[1] = !queAnadir[0].isEmpty() && queAnadir[0].equals(cbTxt) && cuentaCb.isEmpty() ? "CB" : "HAM";
            queAnadir[2] = cuentaHf.isEmpty() ? cuentaCb : cuentaHf;
            lblAviso.setText("«" + queAnadir[0] + "» no está en tu cuenta");
            boolean antes = aviso.isVisible();
            aviso.setVisible(!queAnadir[0].isEmpty());
            if (notaClave != null) notaClave.setText("<html><font size='2'>" + notaBase + "<br>"
                    + (conectada ? "Es también la de tu cuenta Bitácora 26 y la de la web." : "Si creas cuenta, será también la de la web.") + "</font></html>");
            caja.revalidate();
            caja.repaint();
            if (antes != aviso.isVisible()) {
                Window w = SwingUtilities.getWindowAncestor(caja);
                if (w != null) w.pack();
            }
        };
        bCrear.addActionListener(e -> {
            String hfTxt = campos[0].getText().trim(), cbTxt = campos[1].getText().trim();
            if (!pf1.isVisible() && pf1.getClientProperty("mostrar") instanceof Runnable mostrar) mostrar.run();
            char[] c1 = pf1.getPassword(), c2 = pf2.getPassword();
            String nomTxt = campos[2].getText().trim(), qthTxt = campos[3].getText().trim(), gridTxt = campos[4].getText().trim().toUpperCase();
            String falta = hfTxt.isEmpty() && cbTxt.isEmpty() ? "Escribe primero tu indicativo."
                    : !gridTxt.matches("[A-R]{2}[0-9]{2}([A-X]{2})?") ? "Pon tu Grid (locator). Si no lo sabes, pulsa «Elegir en el mapa…» y pincha donde vives."
                    : nomTxt.isEmpty() || qthTxt.isEmpty() ? "Para crear la cuenta pon tu nombre y apellidos y tu QTH."
                    : c1.length < 8 ? "Escribe arriba la contraseña dos veces (al menos 8 caracteres): será la de tu cuenta."
                    : !java.util.Arrays.equals(c1, c2) ? "Las dos contraseñas no coinciden." : null;
            if (falta != null) { JOptionPane.showMessageDialog(caja, falta, "Crear cuenta", JOptionPane.INFORMATION_MESSAGE); return; }
            String perfil = crearCuentaB26(caja, hfTxt, cbTxt, campos[2].getText().trim(), campos[3].getText().trim(), campos[4].getText().trim(), c1);
            pintar.run();
            if (perfil != null) JOptionPane.showMessageDialog(caja, "¡Cuenta creada! Este ordenador ya está conectado.\nPulsa Aceptar para guardar el operador.",
                    "Crear cuenta", JOptionPane.INFORMATION_MESSAGE);
        });
        bTengo.addActionListener(e -> {
            String[] r = vincularCuentaB26(caja, campos[0].getText().isBlank() ? campos[1].getText() : campos[0].getText());
            if (r == null) { pintar.run(); return; }
            // La ficha se rellena con los datos de la cuenta y la contraseña del operador pasa a ser la de la cuenta
            String[] k = {"hf", "cb", "nombre", "qth", "grid"};
            for (int i = 0; i < 5; i++) {
                String v = app.campoJson(r[0], k[i]);
                if (!v.isBlank()) campos[i].setText(v.toUpperCase());
            }
            pf1.setText(r[1]);
            pf2.setText(r[1]);
            pintar.run();
            // La clave del radioclub: si está guardada en la cuenta, no hace falta pedirla en este ordenador
            String cuentaId = app.campoJson(r[0], "hf_id");
            if (cuentaId.isBlank()) cuentaId = app.campoJson(r[0], "cb_id");
            String unirse = "";
            if (!cuentaId.isBlank()) {
                String soc = campos[0].getText().isBlank() ? campos[1].getText().trim().toUpperCase() : campos[0].getText().trim().toUpperCase();
                if (app.radioclub.syncActivo()) {
                    app.radioclub.guardarClaveRCEnCuenta(cuentaId, soc);
                } else if (app.invitacionInicial == null) {
                    java.util.SortedMap<String, String> inv = app.radioclub.leerClaveRCDeCuenta(cuentaId);
                    if (inv != null) {
                        String hf = campos[0].getText().trim(), cb = campos[1].getText().trim(), ind = inv.getOrDefault("ind", "");
                        if (ind.equalsIgnoreCase(hf) || ind.equalsIgnoreCase(cb) || inv.getOrDefault("shf", "").equalsIgnoreCase(hf)
                                || inv.getOrDefault("scb", "").equalsIgnoreCase(cb)) {
                            app.invitacionInicial = inv;
                            unirse = "\n\nAdemás, al guardar te unirás al radioclub " + inv.getOrDefault("n", "") + ".";
                        }
                    }
                }
            }
            JOptionPane.showMessageDialog(caja, "Hecho: este ordenador está conectado a tu cuenta y la ficha se ha rellenado.\nPulsa Aceptar para guardar el operador." + unirse,
                    "Cuenta Bitácora 26", JOptionPane.INFORMATION_MESSAGE);
        });
        bGestionar.addActionListener(e -> {
            String hf = baseIndicativo(campos[0].getText()), cb = baseIndicativo(campos[1].getText());
            String id = cuentaDeIndicativo(hf, "HAM");
            gestionarCuentaB26(caja, id.isEmpty() ? cuentaDeIndicativo(cb, "CB") : id);
            pintar.run();
        });
        bAnadir.addActionListener(e -> {
            if (queAnadir[0].isEmpty() || queAnadir[2].isEmpty()) return;
            anadirIndicativoB26(caja, queAnadir[2], queAnadir[0], queAnadir[1]);
            pintar.run();
        });
        javax.swing.event.DocumentListener dl = new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { SwingUtilities.invokeLater(pintar); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { SwingUtilities.invokeLater(pintar); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { }
        };
        campos[0].getDocument().addDocumentListener(dl);
        campos[1].getDocument().addDocumentListener(dl);
        JPanel botones = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        botones.setOpaque(false);
        botones.add(bCrear); botones.add(bTengo); botones.add(bGestionar);
        JPanel arriba = new JPanel(new BorderLayout(0, 6));
        arriba.setOpaque(false);
        arriba.add(lbl, BorderLayout.NORTH);
        arriba.add(botones, BorderLayout.CENTER);
        caja.add(arriba, BorderLayout.CENTER);
        caja.add(aviso, BorderLayout.SOUTH);
        aviso.setVisible(false);
        pintar.run();
        return caja;
    }

    /** Ventana "Mi cuenta Bitácora 26": indicativos, ordenadores, la web, desconectar este ordenador y borrar la cuenta. */
    private void gestionarCuentaB26(Component padre, String cuenta) {
        if (cuenta == null || cuenta.isEmpty()) return;
        // Lo que dice el servidor (si hay conexión)
        String[] rp = firmadoB26(cuenta, "perfil", "{}");
        String[] ro = firmadoB26(cuenta, "ordenadores", "{}");
        if (!cuentasB26().contains(cuenta)) return;   // el servidor dijo que ya no está conectado (ya se ha avisado)
        boolean conexion = "200".equals(rp[0]);
        JDialog d = new JDialog(SwingUtilities.getWindowAncestor(padre), "Mi cuenta Bitácora 26", Dialog.ModalityType.APPLICATION_MODAL);
        JPanel c = new JPanel();
        c.setLayout(new BoxLayout(c, BoxLayout.Y_AXIS));
        c.setBorder(BorderFactory.createEmptyBorder(10, 14, 6, 14));
        java.util.function.Function<String, JLabel> titulo = t -> {
            JLabel l = new JLabel(t);
            l.setFont(l.getFont().deriveFont(Font.BOLD, 14f));
            l.setForeground(app.TEMA_AMBAR);
            l.setBorder(BorderFactory.createEmptyBorder(10, 0, 4, 0));
            return l;
        };
        java.util.function.Consumer<JComponent> poner = comp -> { comp.setAlignmentX(Component.LEFT_ALIGNMENT); c.add(comp); };
        if (!conexion) {
            JLabel sin = new JLabel("<html><font color='#ff7a6b'>Sin conexión con bitacora26.es: solo se ven los datos de este ordenador.</font></html>");
            poner.accept(sin);
        }
        // Mis indicativos
        poner.accept(titulo.apply("Mis indicativos"));
        JPanel inds = new JPanel(new GridLayout(0, 2, 10, 4));
        if (conexion) {
            Matcher m = Pattern.compile("\\{[^{}]*\\}").matcher(rp[1].substring(Math.max(0, rp[1].indexOf("\"indicativos\""))));
            while (m.find()) {
                JLabel a = new JLabel(app.campoJson(m.group(), "ind"));
                a.setFont(a.getFont().deriveFont(Font.BOLD));
                inds.add(a);
                inds.add(new JLabel("CB".equals(app.campoJson(m.group(), "tipo")) ? "Banda Ciudadana" : "Radioaficionado"));
            }
        } else {
            for (String id : cuentasB26()) {
                if (!LibroGuardiaUI.ConfigApp.get("B26_CUENTA_" + id + "_PID", "-").equals(LibroGuardiaUI.ConfigApp.get("B26_CUENTA_" + cuenta + "_PID", "+")) && !id.equals(cuenta)) continue;
                JLabel a = new JLabel(indicativoParaMostrar(id));
                a.setFont(a.getFont().deriveFont(Font.BOLD));
                inds.add(a);
                inds.add(new JLabel("CB".equals(LibroGuardiaUI.ConfigApp.get("B26_CUENTA_" + id + "_TIPO", "HAM")) ? "Banda Ciudadana" : "Radioaficionado"));
            }
        }
        poner.accept(inds);
        // Número de usuario: con él (y el indicativo) el radioclub le añade como socio, sin claves que pegar
        String[] rn = conexion ? firmadoB26(cuenta, "mi_numero", "{}") : new String[]{"0", ""};
        String miNumero = "200".equals(rn[0]) ? String.valueOf(LibroGuardiaUI.numeroJson(rn[1], "num")) : "";
        if (!miNumero.isBlank() && !"0".equals(miNumero)) {
            JLabel num = new JLabel("<html>Mi número de usuario: <b><font color='#ffcf5a'>" + miNumero + "</font></b>"
                    + "<br><font color='#9aa5b5'>Dáselo a tu radioclub junto con tu indicativo: con eso te añade como socio y entras solo.</font></html>");
            num.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
            poner.accept(num);
        }
        // Mis ordenadores
        if ("200".equals(ro[0])) {
            poner.accept(titulo.apply("Mis ordenadores"));
            JPanel ords = new JPanel(new GridBagLayout());
            GridBagConstraints g = new GridBagConstraints();
            g.anchor = GridBagConstraints.WEST;
            g.insets = new Insets(2, 0, 2, 12);
            int fila = 0;
            Matcher m = Pattern.compile("\\{[^{}]*\\}").matcher(ro[1].substring(Math.max(0, ro[1].indexOf('['))));
            java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("dd/MM/yyyy");
            while (m.find()) {
                String o = m.group(), idOrd = app.campoJson(o, "id");
                boolean este = verdadJson(o, "este");
                String nombre = app.campoJson(o, "equipo").isBlank() ? "Ordenador sin nombre" : app.campoJson(o, "equipo");
                g.gridy = fila++;
                g.gridx = 0; g.weightx = 1;
                ords.add(new JLabel("<html>" + nombre + (este ? " <font color='#4cd07d'>(este)</font>" : "") + "</html>"), g);
                g.gridx = 1; g.weightx = 0;
                ords.add(new JLabel(fmt.format(new java.util.Date(app.numeroJson(o, "alta") * 1000))), g);
                g.gridx = 2;
                JButton bQ = new JButton("Quitar");
                bQ.addActionListener(e -> {
                    if (JOptionPane.showConfirmDialog(d, "¿Quitar «" + nombre + "» de tu cuenta?" + (este ? "\n(Es este ordenador: se desconectará.)" : ""),
                            "Mis ordenadores", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
                    String[] r = firmadoB26(cuenta, "quitar_ordenador", "{\"id\":\"" + app.jsonTexto(idOrd) + "\"}");
                    if (!"200".equals(r[0])) { JOptionPane.showMessageDialog(d, "No se ha podido: " + errorJson(r), "Mis ordenadores", JOptionPane.WARNING_MESSAGE); return; }
                    if (este) { olvidarPersonaLocal(cuenta); d.dispose(); return; }
                    bQ.setEnabled(false);
                    bQ.setText("Quitado");
                });
                ords.add(bQ, g);
            }
            poner.accept(ords);
        }
        // Más
        poner.accept(titulo.apply("Más"));
        JButton bWeb = new JButton("Abrir mi cuenta en la web"), bDesv = new JButton("Desconectar este ordenador"), bBorrar = new JButton("Borrar mi cuenta…");
        bBorrar.setBackground(new Color(90, 31, 26));
        bBorrar.setForeground(new Color(255, 217, 212));
        bWeb.addActionListener(e -> {
            try { Desktop.getDesktop().browse(new URI("https://bitacora26.es/cuenta.html")); } catch (Exception ex) {
                JOptionPane.showMessageDialog(d, "Abre en tu navegador: https://bitacora26.es/cuenta.html", "Mi cuenta", JOptionPane.INFORMATION_MESSAGE);
            }
        });
        bDesv.addActionListener(e -> {
            if (JOptionPane.showConfirmDialog(d, "¿Desconectar este ordenador de tu cuenta?\n\nTu cuenta, tus contactos y tus QSL siguen igual.\n"
                    + "Para volver a conectarlo: «Ya tengo cuenta».", "Desconectar este ordenador", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            String[] r = firmadoB26(cuenta, "quitar_ordenador", "{}");
            if (!"200".equals(r[0]) && !"403".equals(r[0])) { JOptionPane.showMessageDialog(d, "No se ha podido: " + errorJson(r), "Desconectar", JOptionPane.WARNING_MESSAGE); return; }
            olvidarPersonaLocal(cuenta);
            d.dispose();
        });
        bBorrar.addActionListener(e -> {
            if (JOptionPane.showConfirmDialog(d, "¿BORRAR tu cuenta Bitácora 26?\n\nSe borran para siempre: la cuenta, tus indicativos, tus ordenadores,\n"
                    + "los contactos subidos para confirmar y tus QSL pendientes.\nTu log NO se toca.", "Borrar mi cuenta", JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
            JPasswordField pfB = new JPasswordField(16);
            if (JOptionPane.showConfirmDialog(d, new Object[]{"Para confirmarlo, escribe tu contraseña:", pfB}, "Borrar mi cuenta",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) return;
            String[] r = firmadoB26(cuenta, "borrar_cuenta", "{\"clave\":\"" + app.jsonTexto(new String(pfB.getPassword())) + "\"}");
            if (!"200".equals(r[0])) { JOptionPane.showMessageDialog(d, "No se ha podido: " + errorJson(r), "Borrar mi cuenta", JOptionPane.WARNING_MESSAGE); return; }
            olvidarPersonaLocal(cuenta);
            JOptionPane.showMessageDialog(d, "Tu cuenta se ha borrado.", "Borrar mi cuenta", JOptionPane.INFORMATION_MESSAGE);
            d.dispose();
        });
        JPanel fWeb = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 3)); fWeb.add(bWeb); poner.accept(fWeb);
        JPanel fDesv = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 3)); fDesv.add(bDesv); poner.accept(fDesv);
        JPanel fBorrar = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 3));
        fBorrar.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        fBorrar.add(bBorrar);
        poner.accept(fBorrar);
        JLabel nb = new JLabel("<html><font size='2' color='#8796ad'>Borra la cuenta y lo subido al servidor. Tu log no se toca.</font></html>");
        poner.accept(nb);
        JButton bCerrar = new JButton("Cerrar");
        bCerrar.addActionListener(e -> d.dispose());
        JPanel abajo = new JPanel(new FlowLayout(FlowLayout.CENTER));
        abajo.add(bCerrar);
        d.setLayout(new BorderLayout());
        d.add(c, BorderLayout.CENTER);
        d.add(abajo, BorderLayout.SOUTH);
        d.pack();
        d.setSize(Math.max(d.getWidth(), 430), d.getHeight());
        d.setLocationRelativeTo(padre);
        d.setVisible(true);
    }

    /** Quita de este ordenador todos los indicativos de la misma cuenta (persona). */
    private void olvidarPersonaLocal(String cuenta) {
        String grupo = LibroGuardiaUI.ConfigApp.get("B26_CUENTA_" + cuenta + "_PID", "+");
        for (String otra : cuentasB26()) if (!otra.equals(cuenta) && LibroGuardiaUI.ConfigApp.get("B26_CUENTA_" + otra + "_PID", "-").equals(grupo)) olvidarCuentaLocal(otra);
        olvidarCuentaLocal(cuenta);
    }

    /** Quita la cuenta de este ordenador (no toca el log). */
    private void olvidarCuentaLocal(String c) {
        List<String> l = cuentasB26();
        l.remove(c);
        guardarCuentasB26(l);
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); PreparedStatement ps = conn.prepareStatement(
                "UPDATE qsos SET b26_sub = 0, b26_conf = '', b26_qsl = COALESCE(b26_qsl,0) & ~3, b26_cuenta = '' WHERE b26_cuenta = ?");
             PreparedStatement ps2 = conn.prepareStatement("DELETE FROM b26_borrados WHERE cuenta = ?")) {
            ps.setString(1, c); ps.executeUpdate();
            ps2.setString(1, c); ps2.executeUpdate();
        } catch (Exception ignored) { }
        app.cargarQSOsDesdeBaseDatos();
    }


    // ---------------------------------------------------------------- QSL: diseño libre (como el generador de diplomas)
    /** Un elemento de la QSL: un texto (con datos del contacto entre llaves) o una imagen. Medidas en píxeles de la QSL. */
    static class ElementoQsl {
        String tipo = "TEXTO";          // TEXTO o IMAGEN
        String texto = "";              // p. ej. "QSO con {INDICATIVO}" (puede tener varias líneas)
        String imagen = "";             // fichero en la carpeta del diseño
        int x = 20, y = 20, w = 160, h = 30;
        String fuente = "Arial";
        int estilo = Font.BOLD, tam = 14, color = 0xFFFFFF;
        int alinear = 0;                // 0 izquierda, 1 centro, 2 derecha
        boolean sombra = true;
        int fondo = 0x000000, fondoOpacidad = 0, radio = 0;   // opacidad 0 = sin fondo, 100 = fondo opaco
        int giro = 0;                   // grados
        int opacidad = 100;             // de todo el elemento
        boolean proporcion = true;      // imágenes: al cambiar el tamaño se mantiene la proporción

        ElementoQsl copia() {
            ElementoQsl e = new ElementoQsl();
            e.tipo = tipo; e.texto = texto; e.imagen = imagen; e.x = x + 8; e.y = y + 8; e.w = w; e.h = h; e.fuente = fuente; e.estilo = estilo;
            e.tam = tam; e.color = color; e.alinear = alinear; e.sombra = sombra; e.fondo = fondo; e.fondoOpacidad = fondoOpacidad; e.radio = radio;
            e.giro = giro; e.opacidad = opacidad; e.proporcion = proporcion;
            return e;
        }
    }

    /** El diseño completo de la QSL de un indicativo. */
    static class DisenoQsl {
        boolean vertical = false;
        int fondoColor = new Color(20, 60, 110).getRGB() & 0xFFFFFF;
        String fondoImagen = "";
        List<ElementoQsl> elementos = new ArrayList<>();

        int ancho() { return vertical ? QSL_ALTO : QSL_ANCHO; }
        int alto() { return vertical ? QSL_ANCHO : QSL_ALTO; }

        String guardar() {
            java.util.Properties p = new java.util.Properties();
            p.setProperty("vertical", String.valueOf(vertical));
            p.setProperty("fondoColor", String.valueOf(fondoColor));
            p.setProperty("fondoImagen", fondoImagen);
            p.setProperty("n", String.valueOf(elementos.size()));
            for (int i = 0; i < elementos.size(); i++) {
                ElementoQsl e = elementos.get(i);
                String k = "e" + i + ".";
                p.setProperty(k + "tipo", e.tipo); p.setProperty(k + "texto", e.texto); p.setProperty(k + "imagen", e.imagen);
                p.setProperty(k + "x", "" + e.x); p.setProperty(k + "y", "" + e.y); p.setProperty(k + "w", "" + e.w); p.setProperty(k + "h", "" + e.h);
                p.setProperty(k + "fuente", e.fuente); p.setProperty(k + "estilo", "" + e.estilo); p.setProperty(k + "tam", "" + e.tam);
                p.setProperty(k + "color", "" + e.color); p.setProperty(k + "alinear", "" + e.alinear); p.setProperty(k + "sombra", "" + e.sombra);
                p.setProperty(k + "fondo", "" + e.fondo); p.setProperty(k + "fondoOpacidad", "" + e.fondoOpacidad); p.setProperty(k + "radio", "" + e.radio);
                p.setProperty(k + "giro", "" + e.giro); p.setProperty(k + "opacidad", "" + e.opacidad); p.setProperty(k + "proporcion", "" + e.proporcion);
            }
            try {
                java.io.StringWriter sw = new java.io.StringWriter();
                p.store(sw, null);
                return java.util.Base64.getEncoder().encodeToString(sw.toString().getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                return "";
            }
        }

        static DisenoQsl cargar(String b64) {
            DisenoQsl d = new DisenoQsl();
            try {
                java.util.Properties p = new java.util.Properties();
                p.load(new java.io.StringReader(new String(java.util.Base64.getDecoder().decode(b64), StandardCharsets.UTF_8)));
                d.vertical = Boolean.parseBoolean(p.getProperty("vertical", "false"));
                d.fondoColor = Integer.parseInt(p.getProperty("fondoColor", "" + d.fondoColor));
                d.fondoImagen = p.getProperty("fondoImagen", "");
                int n = Integer.parseInt(p.getProperty("n", "0"));
                for (int i = 0; i < n; i++) {
                    String k = "e" + i + ".";
                    ElementoQsl e = new ElementoQsl();
                    e.tipo = p.getProperty(k + "tipo", "TEXTO"); e.texto = p.getProperty(k + "texto", ""); e.imagen = p.getProperty(k + "imagen", "");
                    e.x = Integer.parseInt(p.getProperty(k + "x", "20")); e.y = Integer.parseInt(p.getProperty(k + "y", "20"));
                    e.w = Integer.parseInt(p.getProperty(k + "w", "160")); e.h = Integer.parseInt(p.getProperty(k + "h", "30"));
                    e.fuente = p.getProperty(k + "fuente", "Arial"); e.estilo = Integer.parseInt(p.getProperty(k + "estilo", "1"));
                    e.tam = Integer.parseInt(p.getProperty(k + "tam", "14")); e.color = Integer.parseInt(p.getProperty(k + "color", "16777215"));
                    e.alinear = Integer.parseInt(p.getProperty(k + "alinear", "0")); e.sombra = Boolean.parseBoolean(p.getProperty(k + "sombra", "true"));
                    e.fondo = Integer.parseInt(p.getProperty(k + "fondo", "0")); e.fondoOpacidad = Integer.parseInt(p.getProperty(k + "fondoOpacidad", "0"));
                    e.radio = Integer.parseInt(p.getProperty(k + "radio", "0")); e.giro = Integer.parseInt(p.getProperty(k + "giro", "0"));
                    e.opacidad = Integer.parseInt(p.getProperty(k + "opacidad", "100")); e.proporcion = Boolean.parseBoolean(p.getProperty(k + "proporcion", "true"));
                    d.elementos.add(e);
                }
            } catch (Exception ignored) { }
            return d;
        }

        /** Diseño de partida (el operador lo cambia todo a su gusto). */
        static DisenoQsl porDefecto(boolean cb) {
            DisenoQsl d = new DisenoQsl();
            ElementoQsl e = new ElementoQsl();
            e.texto = "{MI_INDICATIVO}"; e.x = 12; e.y = 8; e.w = 300; e.h = 50; e.tam = 40;
            d.elementos.add(e);
            e = new ElementoQsl();
            e.texto = "{MI_NOMBRE}\n{MI_QTH} · Locator {MI_LOCATOR}"; e.x = 13; e.y = 56; e.w = 300; e.h = 34; e.tam = 12;
            d.elementos.add(e);
            if (cb) {
                e = new ElementoQsl();
                e.texto = "{CB}"; e.x = 268; e.y = 10; e.w = 118; e.h = 18; e.tam = 10; e.color = 0x1E1E1E; e.sombra = false; e.alinear = 1;
                e.fondo = 0xFFBE3C; e.fondoOpacidad = 100; e.radio = 9;
                d.elementos.add(e);
            }
            e = new ElementoQsl();   // recuadro (un texto vacío con fondo), a todo lo ancho
            e.texto = ""; e.x = 10; e.y = 140; e.w = 377; e.h = 105; e.fondo = 0; e.fondoOpacidad = 65; e.radio = 12; e.sombra = false;
            d.elementos.add(e);
            e = new ElementoQsl();
            e.texto = "QSO con {INDICATIVO}"; e.x = 22; e.y = 146; e.w = 353; e.h = 22; e.tam = 15; e.sombra = false;
            d.elementos.add(e);
            // Datos del contacto en columnas: el título pequeño arriba y el dato debajo (cada uno se puede mover por separado)
            String[][] col = {{"FECHA", "{FECHA}"}, {"HORA UTC", "{HORA}"}, {"BANDA", "{BANDA}"}, {"MODO", "{MODO}"},
                    {"FRECUENCIA", "{FRECUENCIA}"}, {"RST", "{RST}"}};
            int[][] sitio = {{22, 70}, {92, 54}, {146, 50}, {196, 46}, {242, 90}, {332, 43}};   // x y ancho de cada columna
            for (int k = 0; k < col.length; k++) {
                e = new ElementoQsl();
                e.texto = col[k][0]; e.x = sitio[k][0]; e.y = 172; e.w = sitio[k][1]; e.h = 11; e.tam = 7; e.estilo = Font.PLAIN;
                e.color = 0xBFD4EE; e.alinear = 1; e.sombra = false;
                d.elementos.add(e);
                e = new ElementoQsl();
                e.texto = col[k][1]; e.x = sitio[k][0]; e.y = 183; e.w = sitio[k][1]; e.h = 16; e.tam = 11; e.alinear = 1; e.sombra = false;
                d.elementos.add(e);
            }
            e = new ElementoQsl();
            e.texto = "73 y gracias por el contacto"; e.x = 22; e.y = 206; e.w = 353; e.h = 16; e.tam = 11; e.estilo = Font.ITALIC; e.sombra = false;
            d.elementos.add(e);
            e = new ElementoQsl();
            e.texto = "{CONFIRMADO}"; e.x = 22; e.y = 226; e.w = 353; e.h = 14; e.tam = 9; e.estilo = Font.PLAIN; e.color = 0xFFD278; e.sombra = false;
            d.elementos.add(e);
            return d;
        }
    }

    /** Datos que se pueden poner en la QSL (entre llaves). */
    static final String[][] DATOS_QSL = {
            {"{MI_INDICATIVO}", "Mi indicativo"}, {"{MI_NOMBRE}", "Mi nombre"}, {"{MI_QTH}", "Mi QTH"}, {"{MI_LOCATOR}", "Mi locator"},
            {"{INDICATIVO}", "Indicativo del otro"}, {"{FECHA}", "Fecha del contacto"}, {"{HORA}", "Hora (UTC)"}, {"{BANDA}", "Banda"},
            {"{MODO}", "Modo"}, {"{RST}", "RST enviado"}, {"{FRECUENCIA}", "Frecuencia (MHz)"},
            {"{CB}", "\"BANDA CIUDADANA\" (solo en CB)"}, {"{CONFIRMADO}", "\"Confirmado en Bitácora 26\" (solo si lo está)"}};

    static File carpetaDisenoQsl(String cuenta) {
        File f = new File(carpetaDisenosQsl(), cuenta.replaceAll("[^A-Z0-9]", "_"));
        f.mkdirs();
        return f;
    }

    /** La carpeta con los diseños de QSL de todas las cuentas (una subcarpeta por cuenta). */
    static File carpetaDisenosQsl() {
        return new File(System.getProperty("user.home"), "Documents" + File.separator + CarpetaDatos.NOMBRE + File.separator + "QSL_diseno");
    }

    private DisenoQsl disenoQsl(String cuenta) {
        String b = LibroGuardiaUI.ConfigApp.get("QSL_" + cuenta + "_DISENO", "");
        return b.isEmpty() ? DisenoQsl.porDefecto("CB".equals(LibroGuardiaUI.ConfigApp.get("B26_CUENTA_" + cuenta + "_TIPO", "HAM"))) : DisenoQsl.cargar(b);
    }

    /** c = {indicativo del otro, fecha, hora (UTC), banda, modo, RST enviado, frecuencia, confirmado (1/0)}. */
    private Map<String, String> valoresQsl(String cuenta, String[] c) {
        String[] yo = datosPropiosQsl(cuenta);
        Map<String, String> v = new HashMap<>();
        boolean cb = "CB".equalsIgnoreCase(c[3] == null ? "" : c[3].trim());
        v.put("{MI_INDICATIVO}", indicativoParaMostrar(cuenta)); v.put("{MI_NOMBRE}", yo[0]); v.put("{MI_QTH}", yo[1]); v.put("{MI_LOCATOR}", yo[2]);
        v.put("{INDICATIVO}", c[0] == null ? "" : c[0].toUpperCase()); v.put("{FECHA}", c[1]); v.put("{HORA}", c[2]);
        v.put("{BANDA}", cb ? "CB" : c[3]); v.put("{MODO}", c[4]); v.put("{RST}", c[5]);
        v.put("{FRECUENCIA}", c.length > 6 ? app.frecuenciaParaMostrar(c[6]) : "");
        v.put("{CB}", cb ? "BANDA CIUDADANA" : "");
        v.put("{CONFIRMADO}", c.length > 7 && "1".equals(c[7]) ? "Confirmado en Bitácora 26 · bitacora26.es" : "");
        return v;
    }

    static String resolverTextoQsl(String plantilla, Map<String, String> v) {
        String t = plantilla == null ? "" : plantilla;
        for (Map.Entry<String, String> e : v.entrySet()) t = t.replace(e.getKey(), e.getValue() == null ? "" : e.getValue());
        // Si una línea solo tenía datos vacíos, sobran los separadores que quedan sueltos
        StringBuilder r = new StringBuilder();
        for (String l : t.split("\n", -1)) {
            String limpia = l.replaceAll("^[\\s·,\\-|]+|[\\s·,\\-|]+$", "");
            if (r.length() > 0) r.append('\n');
            r.append(limpia.isEmpty() && !l.isBlank() ? "" : l.replaceAll("\\s*·\\s*$", "").replaceAll("^\\s*·\\s*", ""));
        }
        return r.toString();
    }

    /** Pinta la QSL. escala = píxeles de pantalla por píxel de QSL. Las imágenes se buscan en carpeta (con una caché opcional). */
    static void pintarQsl(Graphics2D g, DisenoQsl d, Map<String, String> v, File carpeta, double escala, Map<String, BufferedImage> cache) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        java.awt.geom.AffineTransform base = g.getTransform();
        g.scale(escala, escala);
        g.setColor(new Color(d.fondoColor));
        g.fillRect(0, 0, d.ancho(), d.alto());
        BufferedImage fondo = imagenQsl(carpeta, d.fondoImagen, cache);
        if (fondo != null) g.drawImage(fondo, 0, 0, d.ancho(), d.alto(), null);
        for (ElementoQsl e : d.elementos) {
            java.awt.geom.AffineTransform antes = g.getTransform();
            Composite compAntes = g.getComposite();
            if (e.opacidad < 100) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.max(0, e.opacidad) / 100f));
            if (e.giro != 0) g.rotate(Math.toRadians(e.giro), e.x + e.w / 2.0, e.y + e.h / 2.0);
            if ("IMAGEN".equals(e.tipo)) {
                BufferedImage im = imagenQsl(carpeta, e.imagen, cache);
                if (im != null) {
                    if (e.radio > 0) {   // esquinas redondeadas: la imagen se recorta con esa forma
                        Shape clipAntes = g.getClip();
                        g.clip(new java.awt.geom.RoundRectangle2D.Float(e.x, e.y, e.w, e.h, e.radio * 2f, e.radio * 2f));
                        g.drawImage(im, e.x, e.y, e.w, e.h, null);
                        g.setClip(clipAntes);
                    } else {
                        g.drawImage(im, e.x, e.y, e.w, e.h, null);
                    }
                }
            } else {
                String texto = resolverTextoQsl(e.texto, v);
                boolean soloDatosVacios = !e.texto.isBlank() && texto.isBlank();   // p. ej. {CB} fuera de CB: no se pinta nada
                if (!soloDatosVacios) {
                    if (e.fondoOpacidad > 0) {
                        Color f = new Color(e.fondo);
                        g.setColor(new Color(f.getRed(), f.getGreen(), f.getBlue(), (int) Math.round(255 * Math.min(100, e.fondoOpacidad) / 100.0)));
                        g.fill(new java.awt.geom.RoundRectangle2D.Float(e.x, e.y, e.w, e.h, e.radio * 2f, e.radio * 2f));
                    }
                    if (!texto.isEmpty()) {
                        g.setFont(new Font(e.fuente, e.estilo, Math.max(1, e.tam)));
                        FontMetrics fm = g.getFontMetrics();
                        int yy = e.y + fm.getAscent() + 1;
                        for (String l : texto.split("\n", -1)) {
                            int ancho = fm.stringWidth(l);
                            int xx = e.alinear == 1 ? e.x + (e.w - ancho) / 2 : e.alinear == 2 ? e.x + e.w - ancho - 2 : e.x + 2;
                            if (e.sombra) {
                                g.setColor(new Color(0, 0, 0, 150));
                                g.drawString(l, xx + Math.max(1, e.tam / 20f), yy + Math.max(1, e.tam / 20f));
                            }
                            g.setColor(new Color(e.color));
                            g.drawString(l, xx, yy);
                            yy += fm.getHeight();
                        }
                    }
                }
            }
            g.setComposite(compAntes);
            g.setTransform(antes);
        }
        g.setTransform(base);
    }

    static BufferedImage imagenQsl(File carpeta, String nombre, Map<String, BufferedImage> cache) {
        if (nombre == null || nombre.isEmpty()) return null;
        if (cache != null && cache.containsKey(nombre)) return cache.get(nombre);
        BufferedImage im = null;
        try { im = ImageIO.read(new File(carpeta, nombre)); } catch (Exception ignored) { }
        if (cache != null) cache.put(nombre, im);
        return im;
    }

    /** La QSL de un contacto, ya dibujada a su tamaño real (14x9 cm a 150 ppp). */
    BufferedImage dibujarQsl(String cuenta, String[] c) {
        DisenoQsl d = disenoQsl(cuenta);
        BufferedImage img = new BufferedImage((int) Math.round(d.ancho() * QSL_ESCALA), (int) Math.round(d.alto() * QSL_ESCALA), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        pintarQsl(g, d, valoresQsl(cuenta, c), carpetaDisenoQsl(cuenta), QSL_ESCALA, null);
        g.dispose();
        return img;
    }

    /** Guarda una imagen elegida por el operador en la carpeta del diseño, reducida (nunca más del doble de la QSL). */
    private static String guardarImagenDisenoQsl(String cuenta, BufferedImage o, String prefijo) throws Exception {
        int max = QSL_ANCHO * 2;
        double e = Math.min(1.0, (double) max / Math.max(o.getWidth(), o.getHeight()));
        int w = Math.max(1, (int) Math.round(o.getWidth() * e)), h = Math.max(1, (int) Math.round(o.getHeight() * e));
        BufferedImage r = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = r.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(o, 0, 0, w, h, null);
        g.dispose();
        String nombre = prefijo + "_" + Long.toString(System.currentTimeMillis(), 36) + ".png";
        ImageIO.write(r, "png", new File(carpetaDisenoQsl(cuenta), nombre));
        return nombre;
    }

    /** Ventana "Diseñar mi QSL": editor libre, como el generador de diplomas. */
    private void abrirDisenoQsl() {
        List<String> cuentas = cuentasB26();
        if (cuentas.isEmpty()) {
            avisoSinCuentaB26();
            return;
        }
        new EditorQsl(cuentas).setVisible(true);
    }

    private class EditorQsl extends JDialog {
        private final JComboBox<String> cbCuenta;
        private String cuenta;
        private DisenoQsl d;
        private ElementoQsl sel;
        private final Map<String, BufferedImage> cache = new HashMap<>();
        private double escala = 2.0;
        private boolean cargando = false;
        private boolean cambiado = false;
        private final JPanel lienzo;
        private final JLabel lblTam = new JLabel(" ");
        // Propiedades
        private final JTextArea txtTexto = new JTextArea(3, 22);
        private final JComboBox<String> cbDato = new JComboBox<>();
        private final JComboBox<String> cbFuente = new JComboBox<>(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
        private final JComboBox<String> cbEstilo = new JComboBox<>(new String[]{"Normal", "Negrita", "Cursiva", "Negrita y cursiva"});
        private final JSpinner spTam = new JSpinner(new SpinnerNumberModel(14, 4, 160, 1));
        private final JComboBox<String> cbAlinear = new JComboBox<>(new String[]{"Izquierda", "Centro", "Derecha"});
        private final JCheckBox chkSombra = new JCheckBox("Sombra");
        private final JButton bColor = new JButton("Color del texto…"), bColorFondoEl = new JButton("Color del fondo…");
        private final JSpinner spFondoOp = new JSpinner(new SpinnerNumberModel(0, 0, 100, 5)), spRadio = new JSpinner(new SpinnerNumberModel(0, 0, 100, 1));
        private final JSpinner spGiro = new JSpinner(new SpinnerNumberModel(0, -180, 180, 1)), spOpacidad = new JSpinner(new SpinnerNumberModel(100, 5, 100, 5));
        private final JSpinner spX = new JSpinner(new SpinnerNumberModel(0, -500, 1000, 1)), spY = new JSpinner(new SpinnerNumberModel(0, -500, 1000, 1));
        private final JSpinner spW = new JSpinner(new SpinnerNumberModel(10, 4, 1000, 1)), spH = new JSpinner(new SpinnerNumberModel(10, 4, 1000, 1));
        private final JCheckBox chkProporcion = new JCheckBox("Mantener la proporción");
        private final JPanel panelTexto = new JPanel(new GridBagLayout()), panelComun = new JPanel(new GridBagLayout());
        private final JLabel lblSel = new JLabel("Pincha en un elemento de la QSL para cambiarlo");
        private final JCheckBox chkAuto = new JCheckBox("Enviar mi QSL automáticamente al guardar cada contacto en el LOG");
        private final JComboBox<String> cbOrientacion = new JComboBox<>(new String[]{"Horizontal (14 × 9 cm)", "Vertical (9 × 14 cm)"});
        // Arrastrar
        private int modoArrastre = 0;   // 0 nada, 1 mover, 2 cambiar tamaño
        private Point inicioRaton;
        private Rectangle inicioCaja;

        EditorQsl(List<String> cuentas) {
            super(app, "Diseñar mi QSL", true);
            setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            addWindowListener(new java.awt.event.WindowAdapter() {
                @Override public void windowClosing(java.awt.event.WindowEvent e) { cerrar(); }
            });
            cbCuenta = new JComboBox<>(cuentas.toArray(new String[0]));
            cbCuenta.setRenderer(new DefaultListCellRenderer() {
                @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                    return super.getListCellRendererComponent(l, v == null ? "" : indicativoParaMostrar(v.toString()), i, s, f);
                }
            });
            for (String[] dato : DATOS_QSL) cbDato.addItem(dato[1] + "  " + dato[0]);
            lienzo = new JPanel() {
                @Override protected void paintComponent(Graphics g0) {
                    super.paintComponent(g0);
                    Graphics2D g = (Graphics2D) g0.create();
                    pintarQsl(g, d, valoresVista(), carpetaDisenoQsl(cuenta), escala, cache);
                    // Marco del elemento elegido y su tirador para cambiar el tamaño (no salen en la QSL)
                    for (ElementoQsl e : d.elementos) {
                        boolean elegido = e == sel;
                        if (!elegido && !"TEXTO".equals(e.tipo)) continue;
                        Rectangle r = new Rectangle((int) Math.round(e.x * escala), (int) Math.round(e.y * escala), (int) Math.round(e.w * escala), (int) Math.round(e.h * escala));
                        Graphics2D g2 = (Graphics2D) g.create();
                        if (e.giro != 0) g2.rotate(Math.toRadians(e.giro), r.getCenterX(), r.getCenterY());
                        if (elegido) {
                            g2.setColor(new Color(255, 190, 60));
                            g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1f, new float[]{5f, 4f}, 0f));
                            g2.drawRect(r.x, r.y, r.width, r.height);
                            g2.setStroke(new BasicStroke(1f));
                            g2.fillRect(r.x + r.width - 5, r.y + r.height - 5, 10, 10);
                        } else {
                            g2.setColor(new Color(255, 255, 255, 50));
                            g2.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1f, new float[]{2f, 3f}, 0f));
                            g2.drawRect(r.x, r.y, r.width, r.height);
                        }
                        g2.dispose();
                    }
                    g.dispose();
                }
                @Override public Dimension getPreferredSize() {
                    if (d == null) return new Dimension(800, 520);   // mientras se monta la ventana
                    return new Dimension((int) Math.round(d.ancho() * escala), (int) Math.round(d.alto() * escala));
                }
            };
            lienzo.setFocusable(true);
            configurarRaton();
            configurarTeclado();

            // ---- Barra de arriba
            JButton bFondo = new JButton("Imagen de fondo…"), bQuitarFondo = new JButton("Quitar fondo"), bColorFondo = new JButton("Color de fondo…");
            JButton bPorDefecto = new JButton("Empezar de nuevo");
            JComboBox<String> cbZoom = new JComboBox<>(new String[]{"Zoom 100%", "Zoom 150%", "Zoom 200%", "Zoom 300%"});
            cbZoom.setSelectedIndex(2);
            // ======== Diseño de la ventana: 3 pasos a la izquierda, la tarjeta en el centro y los botones abajo ========
            bFondo.setText("Elegir imagen…"); bColorFondo.setText("Color…"); bQuitarFondo.setText("Quitar");
            JButton bAddTexto = new JButton("+ Añadir texto"), bAddDato = new JButton("+ Dato del contacto"), bAddImagen = new JButton("+ Añadir imagen");
            JButton bDuplicar = new JButton("Duplicar"), bBorrar = new JButton("Borrar"), bFrente = new JButton("Al frente"), bFondoCapa = new JButton("Al fondo");
            JComboBox<String> cbAddDato = new JComboBox<>();
            for (String[] dato : DATOS_QSL) cbAddDato.addItem(dato[1]);
            // Arriba: solo el indicativo, la forma y el zoom
            JPanel arriba = new JPanel(new BorderLayout());
            JPanel arribaIzq = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
            arribaIzq.add(new JLabel("QSL de:")); arribaIzq.add(cbCuenta); arribaIzq.add(cbOrientacion);
            JPanel arribaDer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
            arribaDer.add(bPorDefecto); arribaDer.add(cbZoom);
            arriba.add(arribaIzq, BorderLayout.WEST); arriba.add(arribaDer, BorderLayout.EAST);

            // Paso 3 (propiedades del elegido)
            txtTexto.setLineWrap(false);
            JButton bInsertar = new JButton("Insertar");
            cbFuente.setPrototypeDisplayValue("Arial Rounded MT Bold");
            cbDato.setPrototypeDisplayValue("Frecuencia (MHz)");
            JScrollPane spTexto = new JScrollPane(txtTexto);
            spTexto.setPreferredSize(new Dimension(250, 60));
            spTexto.setMaximumSize(new Dimension(250, 60));
            panelTexto.setLayout(new BoxLayout(panelTexto, BoxLayout.Y_AXIS));
            panelComun.setLayout(new BoxLayout(panelComun, BoxLayout.Y_AXIS));
            panelTexto.setOpaque(false); panelComun.setOpaque(false);
            // Paso 3, como en el boceto: solo Letra · Tamaño · Color (lo demás, en «Más ajustes»)
            cbFuente.setPrototypeDisplayValue("Arial Black");
            bColor.setText("Color…");
            bColor.setMargin(new Insets(2, 8, 2, 8));
            JPanel filaLTC = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
            filaLTC.setOpaque(false);
            filaLTC.add(cbFuente); filaLTC.add(spTam); filaLTC.add(bColor);
            filaLTC.setAlignmentX(Component.LEFT_ALIGNMENT);
            panelTexto.add(filaLTC);
            JPanel masTexto = new JPanel();
            masTexto.setOpaque(false);
            masTexto.setLayout(new BoxLayout(masTexto, BoxLayout.Y_AXIS));
            // Solo para textos (el texto en sí se cambia con el lápiz de la lista)
            for (JComponent c : new JComponent[]{
                    fila(cbAlinear, cbEstilo),
                    fila(bColorFondoEl, chkSombra),
                    fila(new JLabel("Opacidad del fondo %:"), spFondoOp)}) {
                c.setAlignmentX(Component.LEFT_ALIGNMENT);
                masTexto.add(c);
            }
            for (JComponent c : new JComponent[]{
                    fila(new JLabel("X:"), spX, new JLabel("Y:"), spY),
                    fila(new JLabel("Ancho:"), spW, new JLabel("Alto:"), spH),
                    fila(new JLabel("Giro:"), spGiro, new JLabel("Opacidad %:"), spOpacidad),
                    fila(new JLabel("Esquinas redondeadas:"), spRadio),
                    fila(chkProporcion)}) {
                c.setAlignmentX(Component.LEFT_ALIGNMENT);
                panelComun.add(c);
            }
            JToggleButton bMas = new JToggleButton("Más ajustes ▾");
            JPanel masAjustes = new JPanel();
            masAjustes.setOpaque(false);
            masAjustes.setLayout(new BoxLayout(masAjustes, BoxLayout.Y_AXIS));
            panelComun.setAlignmentX(Component.LEFT_ALIGNMENT);
            masTexto.setAlignmentX(Component.LEFT_ALIGNMENT);
            masAjustes.add(masTexto);
            masAjustes.add(panelComun);
            this.masTextoRef = masTexto;
            masAjustes.setVisible(true);   // ya no se esconde: se ve lo que toca (texto o imagen)
            bMas.addActionListener(e -> { masAjustes.setVisible(bMas.isSelected()); bMas.setText(bMas.isSelected() ? "Menos ajustes ▴" : "Más ajustes ▾"); });

            spGiro.setToolTipText("Grados");
            for (JSpinner s : new JSpinner[]{spTam, spFondoOp, spRadio, spGiro, spOpacidad, spX, spY, spW, spH}) {   // 2.48: redondeadas
                ((JSpinner.DefaultEditor) s.getEditor()).getTextField().setColumns(3);
                EstiloB26.numero(s);
            }
            // Paso 2: lista de lo que sale en la QSL
            listaModelo = new DefaultListModel<>();
            listaEl = new JList<>(listaModelo) {
                @Override public boolean getScrollableTracksViewportWidth() { return true; }   // un nombre largo se corta: el lápiz y la papelera siempre se ven
            };
            listaEl.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            listaEl.setVisibleRowCount(6);
            listaEl.setFixedCellHeight(24);
            listaEl.setCellRenderer(new DefaultListCellRenderer() {
                @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                    JPanel fila = new JPanel(new BorderLayout(4, 0)) {
                        @Override protected void paintComponent(Graphics g0) {
                            super.paintComponent(g0);
                            if (!s) return;
                            Graphics2D g = (Graphics2D) g0.create();
                            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                            g.setColor(LibroGuardiaUI.TEMA_AMBAR);
                            g.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
                            g.dispose();
                        }
                    };
                    fila.setBackground(EstiloB26.CAMPO);
                    fila.setBorder(BorderFactory.createEmptyBorder(0, 7, 0, 0));
                    Color fg = s ? new Color(27, 38, 56) : new Color(232, 238, 248);
                    JLabel nom = new JLabel(nombreElemento((ElementoQsl) v));
                    nom.setForeground(fg);
                    nom.setFont(new Font("Arial", Font.PLAIN, 13));
                    JPanel botones = new JPanel(new GridLayout(1, 2));   // 2.48: lápiz y papelera, cada uno en su mitad
                    botones.setOpaque(false);
                    botones.setPreferredSize(new Dimension(2 * BOTONCITO, 10));
                    botones.add(new JLabel(new EstiloB26.Icono(EstiloB26.Dibujo.LAPIZ, fg)));
                    botones.add(new JLabel(new EstiloB26.Icono(EstiloB26.Dibujo.PAPELERA, fg)));
                    fila.add(nom, BorderLayout.CENTER); fila.add(botones, BorderLayout.EAST);
                    return fila;
                }
            });
            listaEl.addListSelectionListener(e -> {
                if (e.getValueIsAdjusting() || cargandoLista) return;
                ElementoQsl el = listaEl.getSelectedValue();
                if (el != sel) elegir(el);
            });
            MouseAdapter ratonLista = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) { enPapelera = SwingUtilities.isLeftMouseButton(e) ? botoncitoEn(e) == 2 ? listaModelo.get(listaEl.locationToIndex(e.getPoint())) : null : null; }
                @Override public void mouseClicked(MouseEvent e) {
                    int i = listaEl.locationToIndex(e.getPoint()), b = botoncitoEn(e);
                    if (i < 0 || b < 0) return;
                    if (b == 2) {   // 2.48: papelera (sin preguntar: se recupera con Ctrl+Z)
                        if (enPapelera == null || enPapelera != listaModelo.get(i)) return;
                        elegir(enPapelera);
                        borrarElegido();
                    } else if (e.getClickCount() == 2 || b == 1) editarTexto(listaModelo.get(i));
                }
                @Override public void mouseMoved(MouseEvent e) {
                    int b = botoncitoEn(e);
                    listaEl.setCursor(Cursor.getPredefinedCursor(b > 0 ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
                    listaEl.setToolTipText(b == 2 ? "Borrar de la QSL (Ctrl+Z lo recupera)" : b == 1 ? "Cambiar el texto" : "Pincha para elegir · doble clic: cambiar el texto");
                }
            };
            listaEl.addMouseListener(ratonLista);
            listaEl.addMouseMotionListener(ratonLista);
            JScrollPane spLista = new JScrollPane(listaEl);
            spLista.setPreferredSize(new Dimension(ANCHO_PASOS - 28, 160));
            spLista.setMaximumSize(new Dimension(ANCHO_PASOS - 28, 160));
            EstiloB26.marco(spLista);

            JPanel paso1 = paso("1 · Fondo", fila(bFondo, bColorFondo, bQuitarFondo));
            JPanel paso2 = paso("2 · Qué sale en la QSL", spLista, fila(bAddTexto, bAddImagen));
            bColorFondoEl.setText("Color del fondo…");
            chkSombra.setOpaque(false);
            chkProporcion.setOpaque(false);
            JPanel paso3 = paso("3 · El elemento elegido", lblSel, panelTexto, masAjustes, fila(bFrente, bFondoCapa, bBorrar));
            lblSel.setFont(lblSel.getFont().deriveFont(Font.PLAIN, 11f));
            JPanel izquierda = new JPanel();
            izquierda.setLayout(new BoxLayout(izquierda, BoxLayout.Y_AXIS));
            izquierda.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 6));
            for (JPanel p : new JPanel[]{paso1, paso2, paso3}) { p.setAlignmentX(Component.LEFT_ALIGNMENT); izquierda.add(p); izquierda.add(Box.createVerticalStrut(8)); }
            for (JButton b : new JButton[]{bFondo, bColorFondo, bQuitarFondo, bAddTexto, bAddImagen, bFrente, bFondoCapa, bBorrar, bDuplicar}) b.setMargin(new Insets(2, 8, 2, 8));
            bMas.setMargin(new Insets(2, 8, 2, 8));
            JPanel izqArriba = new JPanel(new BorderLayout());   // los pasos pegados arriba, cada uno de su tamaño
            izqArriba.add(izquierda, BorderLayout.NORTH);
            JScrollPane spIzq = new JScrollPane(izqArriba, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            spIzq.setBorder(null);
            spIzq.getVerticalScrollBar().setUnitIncrement(16);
            spIzq.setPreferredSize(new Dimension(ANCHO_PASOS + 22, 500));

            // Centro: la tarjeta y una línea de ayuda
            JPanel centroLienzo = new JPanel(new GridBagLayout());
            centroLienzo.setBackground(new Color(45, 52, 64));
            centroLienzo.add(lienzo);
            JLabel ayuda = new JLabel("Pincha en la tarjeta para elegir · arrastra para mover · rueda del ratón para el tamaño · Supr para borrar");
            ayuda.setForeground(new Color(169, 186, 211));
            ayuda.setFont(ayuda.getFont().deriveFont(11f));
            ayuda.setToolTipText(ayuda.getText());
            JPanel centro = new JPanel(new BorderLayout());
            JScrollPane spCentro = new JScrollPane(centroLienzo);
            EstiloB26.marco(spCentro, new Color(20, 28, 42));
            centro.add(spCentro, BorderLayout.CENTER);
            lblTam.setForeground(new Color(169, 186, 211));
            lblTam.setFont(lblTam.getFont().deriveFont(11f));
            JPanel textosPie = new JPanel(new GridLayout(2, 1));   // la ayuda y el tamaño, uno debajo de otro; a la derecha, deshacer y rehacer
            textosPie.add(ayuda); textosPie.add(lblTam);
            textosPie.setMinimumSize(new Dimension(10, 30));
            historial = new Deshacer(getRootPane(), () -> Deshacer.aTexto(d.guardar()), this::ponerDiseno, () -> modoArrastre != 0);   // 2.48
            JPanel botonesPie = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            botonesPie.add(historial.bDeshacer); botonesPie.add(historial.bRehacer);
            JPanel pieCentro = new JPanel(new BorderLayout(10, 0));
            pieCentro.setBorder(BorderFactory.createEmptyBorder(6, 2, 0, 0));
            pieCentro.add(textosPie, BorderLayout.CENTER);
            pieCentro.add(botonesPie, BorderLayout.EAST);
            centro.add(pieCentro, BorderLayout.SOUTH);
            centro.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 0));

            // Abajo
            JButton bGuardar = new JButton("Guardar"), bCancelar = new JButton("Cancelar");
            bVistaReal = new JButton("Vista previa con un contacto real");
            bVistaReal.addActionListener(e -> {
                vistaReal = !vistaReal;
                if (vistaReal && valoresContactoReal() == null) {
                    vistaReal = false;
                    JOptionPane.showMessageDialog(this, "Todavía no hay ningún contacto en el LOG para la vista previa.", "Diseñar mi QSL", JOptionPane.INFORMATION_MESSAGE);
                }
                bVistaReal.setText(vistaReal ? "Volver al ejemplo" : "Vista previa con un contacto real");
                lienzo.repaint();
            });
            JPanel abajo = new JPanel(new BorderLayout());
            chkAuto.setText("Enviar mi QSL al guardar cada contacto");
            JPanel izq = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 8));
            izq.add(chkAuto);
            JPanel der = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 6));
            der.add(bVistaReal); der.add(bGuardar); der.add(bCancelar);
            abajo.add(izq, BorderLayout.CENTER); abajo.add(der, BorderLayout.EAST);

            // Todo en oscuro, como en el boceto
            Color oscuro = new Color(27, 38, 56), texto = new Color(232, 238, 248);
            getContentPane().setBackground(oscuro);
            for (JComponent c : new JComponent[]{arriba, arribaIzq, arribaDer, izquierda, izqArriba, centro, pieCentro, textosPie, botonesPie, abajo, izq, der}) { c.setOpaque(true); c.setBackground(oscuro); }
            spIzq.getViewport().setBackground(oscuro);
            ((JComponent) getContentPane()).setBorder(BorderFactory.createEmptyBorder(6, 14, 4, 14));
            chkAuto.setOpaque(false); chkAuto.setForeground(texto);
            centroLienzo.setBackground(new Color(20, 28, 42));
            setLayout(new BorderLayout());
            add(arriba, BorderLayout.NORTH);
            add(spIzq, BorderLayout.WEST);
            add(centro, BorderLayout.CENTER);
            add(abajo, BorderLayout.SOUTH);

            // ---- Acciones
            cbCuenta.addActionListener(e -> { if (!cargando && preguntarSiGuardar()) cargarCuenta(); });
            cbOrientacion.addActionListener(e -> {
                if (cargando) return;
                boolean v = cbOrientacion.getSelectedIndex() == 1;
                if (v != d.vertical) { d.vertical = v; cambio(); lienzo.revalidate(); }
            });
            cbZoom.addActionListener(e -> {
                escala = new double[]{1.0, 1.5, 2.0, 3.0}[cbZoom.getSelectedIndex()];
                lienzo.revalidate(); lienzo.repaint();
            });
            bFondo.addActionListener(e -> {
                File f = elegirImagen("Imagen de fondo de la QSL");
                if (f == null) return;
                try {
                    BufferedImage o = ImageIO.read(f);
                    if (o == null) throw new Exception("no es una imagen");
                    // Se recorta a la forma de la QSL
                    double objetivo = (double) d.ancho() / d.alto();
                    int w = o.getWidth(), h = o.getHeight(), cw = w, ch = h;
                    if ((double) w / h > objetivo) cw = (int) Math.round(h * objetivo); else ch = (int) Math.round(w / objetivo);
                    BufferedImage r = o.getSubimage((w - cw) / 2, (h - ch) / 2, cw, ch);
                    d.fondoImagen = guardarImagenDisenoQsl(cuenta, r, "fondo");
                    cambio();
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(this, "No se ha podido usar esa imagen: " + ex.getMessage(), "Imagen de fondo", JOptionPane.WARNING_MESSAGE);
                }
            });
            bQuitarFondo.addActionListener(e -> { d.fondoImagen = ""; cambio(); });
            bColorFondo.addActionListener(e -> {
                Color c = app.elegirColor(this, "Color de fondo", new Color(d.fondoColor));
                if (c != null) { d.fondoColor = c.getRGB() & 0xFFFFFF; cambio(); }
            });
            bPorDefecto.addActionListener(e -> {
                if (JOptionPane.showConfirmDialog(this, "¿Empezar de nuevo con el diseño de partida? Se quita lo que has hecho en esta QSL.\n(Si te arrepientes, Ctrl+Z lo recupera mientras no cierres esta ventana.)",
                        "Diseñar mi QSL", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
                historial.ya();
                boolean v = d.vertical;
                d = DisenoQsl.porDefecto("CB".equals(LibroGuardiaUI.ConfigApp.get("B26_CUENTA_" + cuenta + "_TIPO", "HAM")));
                d.vertical = v;
                elegir(null);
                cambio();
            });
            bAddTexto.addActionListener(e -> {
                historial.ya();
                ElementoQsl el = new ElementoQsl();
                el.texto = "Texto nuevo"; el.x = 30; el.y = 30;
                d.elementos.add(el); elegir(el); cambio();
                editarTexto(el);
            });
            bAddDato.addActionListener(e -> {
                historial.ya();
                ElementoQsl el = new ElementoQsl();
                el.texto = DATOS_QSL[cbAddDato.getSelectedIndex()][0]; el.x = 30; el.y = 30;
                d.elementos.add(el); elegir(el); cambio();
            });
            bAddImagen.addActionListener(e -> {
                File f = elegirImagen("Imagen o logo para la QSL");
                if (f == null) return;
                try {
                    BufferedImage o = ImageIO.read(f);
                    if (o == null) throw new Exception("no es una imagen");
                    ElementoQsl el = new ElementoQsl();
                    el.tipo = "IMAGEN";
                    el.imagen = guardarImagenDisenoQsl(cuenta, o, "img");
                    double esc = Math.min(1.0, Math.min(150.0 / o.getWidth(), 120.0 / o.getHeight()));
                    el.w = Math.max(8, (int) Math.round(o.getWidth() * esc)); el.h = Math.max(8, (int) Math.round(o.getHeight() * esc));
                    el.x = 20; el.y = 20; el.sombra = false;
                    d.elementos.add(el); elegir(el); cambio();
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(this, "No se ha podido usar esa imagen: " + ex.getMessage(), "Imagen", JOptionPane.WARNING_MESSAGE);
                }
            });
            bDuplicar.addActionListener(e -> { if (sel != null) { ElementoQsl c = sel.copia(); d.elementos.add(c); elegir(c); cambio(); } });
            bBorrar.addActionListener(e -> borrarElegido());
            bFrente.addActionListener(e -> { if (sel != null) { historial.ya(); d.elementos.remove(sel); d.elementos.add(sel); cambio(); } });
            bFondoCapa.addActionListener(e -> { if (sel != null) { historial.ya(); d.elementos.remove(sel); d.elementos.add(0, sel); cambio(); } });
            bInsertar.addActionListener(e -> {
                txtTexto.insert(DATOS_QSL[cbDato.getSelectedIndex()][0], txtTexto.getCaretPosition());
                txtTexto.requestFocusInWindow();
            });
            txtTexto.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent e) { leerPropiedades(); }
                public void removeUpdate(javax.swing.event.DocumentEvent e) { leerPropiedades(); }
                public void changedUpdate(javax.swing.event.DocumentEvent e) { }
            });
            for (JComboBox<?> c : new JComboBox<?>[]{cbFuente, cbEstilo, cbAlinear}) c.addActionListener(e -> leerPropiedades());
            for (JSpinner s : new JSpinner[]{spTam, spFondoOp, spRadio, spGiro, spOpacidad, spX, spY, spW, spH}) s.addChangeListener(e -> leerPropiedades());
            chkSombra.addActionListener(e -> leerPropiedades());
            chkProporcion.addActionListener(e -> leerPropiedades());
            bColor.addActionListener(e -> {
                if (sel == null) return;
                Color c = app.elegirColor(this, "Color del texto", new Color(sel.color));
                if (c != null) { sel.color = c.getRGB() & 0xFFFFFF; cambio(); }
            });
            bColorFondoEl.addActionListener(e -> {
                if (sel == null) return;
                Color c = app.elegirColor(this, "Color del fondo", new Color(sel.fondo));
                if (c != null) { sel.fondo = c.getRGB() & 0xFFFFFF; if (sel.fondoOpacidad == 0) sel.fondoOpacidad = 100; elegir(sel); cambio(); }
            });
            chkAuto.addActionListener(e -> cambiado = true);
            bGuardar.addActionListener(e -> { guardar(); dispose(); });
            bCancelar.addActionListener(e -> cerrar());

            cargarCuenta();
            addWindowListener(new java.awt.event.WindowAdapter() { @Override public void windowClosed(java.awt.event.WindowEvent e) { historial.parar(); } });
            pack();
            Rectangle pantalla = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            setSize(Math.min(Math.max(getWidth(), 1280), pantalla.width - 20), Math.min(Math.max(getHeight(), 900), pantalla.height - 20));
            setLocationRelativeTo(app);
            // 2.48: en las pantallas pequeñas se abre con el zoom con el que la tarjeta cabe entera
            int libre = getWidth() - ANCHO_PASOS - 90;
            if (d.ancho() * 2.0 > libre) cbZoom.setSelectedIndex(d.ancho() * 1.5 > libre ? 0 : 1);
        }

        private JPanel masTextoRef;
        private static final int ANCHO_PASOS = 306, BOTONCITO = 25;

        // ---- 2.48: deshacer y rehacer (Ctrl+Z y Ctrl+Y), y la papelera de la lista
        private Deshacer historial;
        private ElementoQsl enPapelera;

        /** Qué hay en ese punto de la lista: 2 la papelera, 1 el lápiz, 0 el nombre, -1 fuera de las filas. */
        private int botoncitoEn(MouseEvent e) {
            int i = listaEl.locationToIndex(e.getPoint());
            if (i < 0 || !listaEl.getCellBounds(i, i).contains(e.getPoint())) return -1;
            int desdeElFinal = listaEl.getWidth() - e.getX();
            return desdeElFinal <= BOTONCITO ? 2 : desdeElFinal <= 2 * BOTONCITO ? 1 : 0;
        }

        /** Deja la QSL como estaba en ese paso. Sigue elegido lo mismo o, si vuelve algo borrado, lo que vuelve. */
        private void ponerDiseno(String texto) {
            int eraEl = sel == null ? -1 : d.elementos.indexOf(sel);
            List<ElementoQsl> antes = d.elementos;
            d = DisenoQsl.cargar(Deshacer.aBase64(texto));
            ElementoQsl elegido = null;
            if (d.elementos.size() > antes.size()) {
                java.util.Set<String> habia = new java.util.HashSet<>();
                for (ElementoQsl e : antes) habia.add(huella(e));
                for (ElementoQsl e : d.elementos) if (!habia.contains(huella(e))) elegido = e;
            } else if (d.elementos.size() == antes.size() && eraEl >= 0) elegido = d.elementos.get(eraEl);
            cargando = true;
            cbOrientacion.setSelectedIndex(d.vertical ? 1 : 0);
            cargando = false;
            elegir(elegido);
            cambio();
            lienzo.revalidate();
        }
        private static String huella(ElementoQsl e) { return e.tipo + "|" + e.texto + "|" + e.imagen + "|" + e.x + "|" + e.y + "|" + e.w + "|" + e.h; }

        /** Lápiz de la lista: cambiar el texto del elemento (con los datos del contacto entre llaves). */
        private void editarTexto(ElementoQsl e) {
            if (e == null) return;
            elegir(e);
            if (!"TEXTO".equals(e.tipo)) return;
            JTextArea ta = new JTextArea(e.texto, 4, 30);
            JComboBox<String> cb = new JComboBox<>();
            for (String[] dato : DATOS_QSL) cb.addItem(dato[1]);
            JButton ins = new JButton("Insertar dato");
            ins.addActionListener(x -> { ta.insert(DATOS_QSL[cb.getSelectedIndex()][0], ta.getCaretPosition()); ta.requestFocusInWindow(); });
            JPanel p = new JPanel(new BorderLayout(4, 6));
            p.add(new JLabel("Texto (Intro = otra línea):"), BorderLayout.NORTH);
            p.add(new JScrollPane(ta), BorderLayout.CENTER);
            JPanel f = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            f.add(cb); f.add(ins);
            p.add(f, BorderLayout.SOUTH);
            if (JOptionPane.showConfirmDialog(this, p, "Cambiar el texto", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            e.texto = ta.getText();
            elegir(e);
            cambio();
        }

        private DefaultListModel<ElementoQsl> listaModelo;
        private JList<ElementoQsl> listaEl;
        private boolean cargandoLista = false;
        private boolean vistaReal = false;
        private JButton bVistaReal;

        /** Un paso de la izquierda: recuadro con su título en ámbar, como en las demás ventanas (2.48). */
        private JPanel paso(String titulo, JComponent... cs) {
            JPanel p = new JPanel();
            p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
            p.setOpaque(false);
            p.setBorder(new EstiloB26.Recuadro(titulo));
            for (JComponent c : cs) { c.setAlignmentX(Component.LEFT_ALIGNMENT); if (c instanceof JPanel jp) jp.setOpaque(false); p.add(c); }
            p.setMaximumSize(new Dimension(ANCHO_PASOS, Integer.MAX_VALUE));
            return p;
        }

        /** Nombre de un elemento para la lista: los datos entre llaves se ven con su nombre. */
        private String nombreElemento(ElementoQsl e) {
            if (e == null) return "";
            if ("IMAGEN".equals(e.tipo)) return "Imagen";
            String t = e.texto == null ? "" : e.texto.replace("\n", " ").trim();
            for (String[] dato : DATOS_QSL) t = t.replace(dato[0], dato[1].replace("\"", ""));
            if (t.isEmpty()) t = "Recuadro";
            return t.length() > 30 ? t.substring(0, 29) + "…" : t;
        }

        /** Vuelve a rellenar la lista de elementos (de delante a atrás) y marca el elegido. */
        private void rellenarLista() {
            if (listaModelo == null) return;
            cargandoLista = true;
            listaModelo.clear();
            for (int i = d.elementos.size() - 1; i >= 0; i--) listaModelo.addElement(d.elementos.get(i));
            if (sel != null) listaEl.setSelectedValue(sel, true); else listaEl.clearSelection();
            cargandoLista = false;
        }

        /** Datos del último contacto del LOG, para la vista previa real (null si no hay ninguno). */
        private Map<String, String> valoresContactoReal() {
            try (Connection c = LibroGuardiaUI.DatabaseManager.conectar();
                 PreparedStatement ps = c.prepareStatement("SELECT indicativo, fecha, hora, banda, modo, rst_sent, freq_tx FROM qsos ORDER BY id DESC LIMIT 1");
                 ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                String f = rs.getString(7) == null ? "" : rs.getString(7);
                return valoresQsl(cuenta, new String[]{rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), f, "1"});
            } catch (Exception e) {
                return null;
            }
        }

        private Map<String, String> valoresVista() {
            Map<String, String> r = vistaReal ? valoresContactoReal() : null;
            return r != null ? r : valoresEjemplo();
        }

        private JPanel fila(JComponent... cs) {
            JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
            p.setOpaque(false);   // se ve el fondo del paso
            for (JComponent c : cs) p.add(c);
            p.setMaximumSize(new Dimension(Integer.MAX_VALUE, p.getPreferredSize().height));
            return p;
        }

        private Map<String, String> valoresEjemplo() {
            boolean cb = "CB".equals(LibroGuardiaUI.ConfigApp.get("B26_CUENTA_" + cuenta + "_TIPO", "HAM"));
            return valoresQsl(cuenta, new String[]{cb ? "30DEMO1" : "EA9ABC", LocalDate.now(ZoneOffset.UTC).format(app.FMT_FECHA_UI), "18:30",
                    cb ? "CB" : "20m", cb ? "AM" : "USB", "59", cb ? "27.185" : "14.205", "1"});
        }

        private File elegirImagen(String titulo) {
            JFileChooser fc = new JFileChooser();
            fc.setDialogTitle(titulo);
            fc.setFileFilter(new FileNameExtensionFilter("Imágenes (JPG, PNG, GIF, BMP)", "jpg", "jpeg", "png", "gif", "bmp"));
            return fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION ? fc.getSelectedFile() : null;
        }

        private void cargarCuenta() {
            cargando = true;
            cuenta = String.valueOf(cbCuenta.getSelectedItem());
            d = disenoQsl(cuenta);
            cache.clear();
            cbOrientacion.setSelectedIndex(d.vertical ? 1 : 0);
            chkAuto.setSelected("1".equals(LibroGuardiaUI.ConfigApp.get("QSL_" + cuenta + "_AUTO", "0")));
            cargando = false;
            cambiado = false;
            elegir(null);
            lienzo.revalidate();
            actualizarVista();
            historial.empezar();
        }

        private void guardar() {
            LibroGuardiaUI.ConfigApp.put("QSL_" + cuenta + "_DISENO", d.guardar());
            LibroGuardiaUI.ConfigApp.put("QSL_" + cuenta + "_AUTO", chkAuto.isSelected() ? "1" : "0");
            cambiado = false;
            if (chkAuto.isSelected()) comprobarCuentasPronto();
        }

        private boolean preguntarSiGuardar() {
            if (!cambiado) return true;
            String antes = cuenta;
            int r = JOptionPane.showConfirmDialog(this, "¿Guardar los cambios de la QSL de " + antes + "?", "Diseñar mi QSL", JOptionPane.YES_NO_CANCEL_OPTION);
            if (r == JOptionPane.CANCEL_OPTION || r == JOptionPane.CLOSED_OPTION) {
                cargando = true; cbCuenta.setSelectedItem(antes); cargando = false;
                return false;
            }
            if (r == JOptionPane.YES_OPTION) guardar();
            return true;
        }

        private void cerrar() {
            if (cambiado) {
                int r = JOptionPane.showConfirmDialog(this, "¿Guardar los cambios de tu QSL?", "Diseñar mi QSL", JOptionPane.YES_NO_CANCEL_OPTION);
                if (r == JOptionPane.CANCEL_OPTION || r == JOptionPane.CLOSED_OPTION) return;
                if (r == JOptionPane.YES_OPTION) guardar();
            }
            dispose();
        }

        private void cambio() {
            cambiado = true;
            rellenarLista();
            lienzo.repaint();
            actualizarVista();
        }

        /** Tamaño real del fichero que se mandará. */
        private void actualizarVista() {
            try {
                BufferedImage img = new BufferedImage((int) Math.round(d.ancho() * QSL_ESCALA), (int) Math.round(d.alto() * QSL_ESCALA), BufferedImage.TYPE_INT_RGB);
                Graphics2D g = img.createGraphics();
                pintarQsl(g, d, valoresEjemplo(), carpetaDisenoQsl(cuenta), QSL_ESCALA, cache);
                g.dispose();
                byte[] jpg = qslAJpeg(img);
                lblTam.setText("Tamaño real: " + (d.vertical ? "9 × 14" : "14 × 9") + " cm a " + QSL_PPP + " ppp (" + img.getWidth() + " × " + img.getHeight() + " píxeles) · "
                        + Math.max(1, jpg.length / 1024) + " KB al enviarla");
            } catch (Exception ex) {
                lblTam.setText(ex.getMessage());
            }
        }

        private void elegir(ElementoQsl e) {
            sel = e;
            cargando = true;
            boolean hay = e != null, texto = hay && "TEXTO".equals(e.tipo);
            lblSel.setText(!hay ? "Elige algo en la lista o pincha en la tarjeta" : texto ? "Texto elegido" : "Imagen elegida");
            panelTexto.setVisible(texto);
            panelComun.setVisible(hay);
            if (masTextoRef != null) masTextoRef.setVisible(texto);
            lblSel.setVisible(!hay || !texto);   // con un texto elegido ya se ve «Letra · Tamaño · Color»
            rellenarLista();
            chkProporcion.setVisible(hay && !texto);
            if (hay) {
                if (texto) {
                    txtTexto.setText(e.texto);
                    cbFuente.setSelectedItem(e.fuente);
                    cbEstilo.setSelectedIndex(e.estilo == Font.BOLD ? 1 : e.estilo == Font.ITALIC ? 2 : e.estilo == (Font.BOLD | Font.ITALIC) ? 3 : 0);
                    spTam.setValue(e.tam);
                    cbAlinear.setSelectedIndex(e.alinear);
                    chkSombra.setSelected(e.sombra);
                    spFondoOp.setValue(e.fondoOpacidad);
                }
                spRadio.setValue(e.radio);
                spX.setValue(e.x); spY.setValue(e.y); spW.setValue(e.w); spH.setValue(e.h);
                spGiro.setValue(e.giro); spOpacidad.setValue(e.opacidad);
                chkProporcion.setSelected(e.proporcion);
            }
            cargando = false;
            lienzo.repaint();
        }

        private void leerPropiedades() {
            if (cargando || sel == null) return;
            if ("TEXTO".equals(sel.tipo)) {
                sel.texto = txtTexto.getText();
                if (cbFuente.getSelectedItem() != null) sel.fuente = String.valueOf(cbFuente.getSelectedItem());
                sel.estilo = new int[]{Font.PLAIN, Font.BOLD, Font.ITALIC, Font.BOLD | Font.ITALIC}[cbEstilo.getSelectedIndex()];
                sel.tam = (Integer) spTam.getValue();
                sel.alinear = cbAlinear.getSelectedIndex();
                sel.sombra = chkSombra.isSelected();
                sel.fondoOpacidad = (Integer) spFondoOp.getValue();
            }
            sel.radio = (Integer) spRadio.getValue();   // textos e imágenes
            int nw = (Integer) spW.getValue(), nh = (Integer) spH.getValue();
            sel.proporcion = chkProporcion.isSelected();
            if ("IMAGEN".equals(sel.tipo) && sel.proporcion && sel.w > 0 && sel.h > 0) {
                if (nw != sel.w) nh = Math.max(4, (int) Math.round(nw * (double) sel.h / sel.w));
                else if (nh != sel.h) nw = Math.max(4, (int) Math.round(nh * (double) sel.w / sel.h));
            }
            sel.x = (Integer) spX.getValue(); sel.y = (Integer) spY.getValue(); sel.w = nw; sel.h = nh;
            sel.giro = (Integer) spGiro.getValue(); sel.opacidad = (Integer) spOpacidad.getValue();
            if (nw != (Integer) spW.getValue() || nh != (Integer) spH.getValue()) {
                cargando = true; spW.setValue(nw); spH.setValue(nh); cargando = false;
            }
            cambio();
        }

        private void borrarElegido() {
            if (sel == null) return;
            historial.ya();
            d.elementos.remove(sel);
            elegir(null);
            cambio();
            historial.ya();
        }

        private ElementoQsl elementoEn(Point p) {
            double qx = p.x / escala, qy = p.y / escala;
            for (int i = d.elementos.size() - 1; i >= 0; i--) {
                ElementoQsl e = d.elementos.get(i);
                double[] q = {qx, qy};
                if (e.giro != 0) {   // se deshace el giro para saber si se ha pinchado dentro
                    java.awt.geom.AffineTransform t = java.awt.geom.AffineTransform.getRotateInstance(-Math.toRadians(e.giro), e.x + e.w / 2.0, e.y + e.h / 2.0);
                    t.transform(q, 0, q, 0, 1);
                }
                if (q[0] >= e.x - 2 && q[0] <= e.x + e.w + 2 && q[1] >= e.y - 2 && q[1] <= e.y + e.h + 2) return e;
            }
            return null;
        }

        private boolean enTirador(Point p) {
            if (sel == null) return false;
            double[] q = {p.x / escala, p.y / escala};
            if (sel.giro != 0) {
                java.awt.geom.AffineTransform t = java.awt.geom.AffineTransform.getRotateInstance(-Math.toRadians(sel.giro), sel.x + sel.w / 2.0, sel.y + sel.h / 2.0);
                t.transform(q, 0, q, 0, 1);
            }
            double margen = 7 / escala;
            return Math.abs(q[0] - (sel.x + sel.w)) <= margen && Math.abs(q[1] - (sel.y + sel.h)) <= margen;
        }

        private void configurarRaton() {
            MouseAdapter m = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    lienzo.requestFocusInWindow();
                    historial.ya();
                    if (enTirador(e.getPoint())) {
                        modoArrastre = 2;
                    } else {
                        ElementoQsl el = elementoEn(e.getPoint());
                        if (el != sel) elegir(el);
                        modoArrastre = el == null ? 0 : 1;
                    }
                    if (sel != null) { inicioRaton = e.getPoint(); inicioCaja = new Rectangle(sel.x, sel.y, sel.w, sel.h); }
                }
                @Override public void mouseDragged(MouseEvent e) {
                    if (sel == null || modoArrastre == 0) return;
                    int dx = (int) Math.round((e.getX() - inicioRaton.x) / escala), dy = (int) Math.round((e.getY() - inicioRaton.y) / escala);
                    if (modoArrastre == 1) {
                        sel.x = inicioCaja.x + dx; sel.y = inicioCaja.y + dy;
                    } else {
                        int nw = Math.max(4, inicioCaja.width + dx), nh = Math.max(4, inicioCaja.height + dy);
                        if ("IMAGEN".equals(sel.tipo) && sel.proporcion) nh = Math.max(4, (int) Math.round(nw * (double) inicioCaja.height / inicioCaja.width));
                        sel.w = nw; sel.h = nh;
                    }
                    cargando = true;
                    spX.setValue(sel.x); spY.setValue(sel.y); spW.setValue(sel.w); spH.setValue(sel.h);
                    cargando = false;
                    cambiado = true;
                    lienzo.repaint();
                }
                @Override public void mouseReleased(MouseEvent e) {
                    if (modoArrastre != 0) actualizarVista();
                    modoArrastre = 0;
                    historial.ya();   // todo el arrastre es un solo paso
                }
                @Override public void mouseMoved(MouseEvent e) {
                    lienzo.setCursor(Cursor.getPredefinedCursor(enTirador(e.getPoint()) ? Cursor.SE_RESIZE_CURSOR
                            : elementoEn(e.getPoint()) != null ? Cursor.MOVE_CURSOR : Cursor.DEFAULT_CURSOR));
                }
            };
            lienzo.addMouseListener(m);
            lienzo.addMouseMotionListener(m);
            // Rueda del ratón sobre el elemento elegido: más grande o más pequeño
            lienzo.addMouseWheelListener(e -> {
                if (sel == null) return;
                int paso = e.getWheelRotation() < 0 ? 1 : -1;
                if ("TEXTO".equals(sel.tipo)) {
                    sel.tam = Math.max(4, Math.min(160, sel.tam + paso));
                } else {
                    double f = paso > 0 ? 1.05 : 1 / 1.05;
                    sel.w = Math.max(8, (int) Math.round(sel.w * f));
                    sel.h = Math.max(8, (int) Math.round(sel.h * f));
                }
                elegir(sel);
                cambio();
            });
        }

        private void configurarTeclado() {
            lienzo.addKeyListener(new KeyAdapter() {
                @Override public void keyPressed(KeyEvent e) {
                    if (sel == null) return;
                    int paso = e.isShiftDown() ? 10 : 1;
                    switch (e.getKeyCode()) {
                        case KeyEvent.VK_LEFT -> sel.x -= paso;
                        case KeyEvent.VK_RIGHT -> sel.x += paso;
                        case KeyEvent.VK_UP -> sel.y -= paso;
                        case KeyEvent.VK_DOWN -> sel.y += paso;
                        case KeyEvent.VK_DELETE -> { borrarElegido(); return; }
                        default -> { return; }
                    }
                    e.consume();
                    elegir(sel);
                    cambio();
                }
            });
        }
    }

    /** Carpeta donde se guardan las QSL que llegan: Documentos\Libro de Guardia\QSL */
    /**
     * El fichero de una QSL recibida. En la base de datos va solo el nombre; hasta la 2.01, las que llegaban de mis otros
     * ordenadores se apuntaban con la ruta entera (C:\\Users\\...): así también se encuentran, y si la ruta era la de otro
     * ordenador (otro usuario de Windows), se busca el mismo nombre en la carpeta QSL de este.
     */
    static File ficheroQsl(String fichero) {
        String f = fichero == null ? "" : fichero.trim();
        File tal = new File(f);
        if (tal.isAbsolute() && tal.isFile()) return tal;
        return new File(carpetaQslRecibidas(), soloNombre(f));
    }

    /** El nombre del fichero sin la carpeta (vale para rutas de Windows aunque se mire desde otro sistema). */
    static String soloNombre(String ruta) {
        String r = ruta == null ? "" : ruta;
        int k = Math.max(r.lastIndexOf('\\'), r.lastIndexOf('/'));
        return k >= 0 ? r.substring(k + 1) : r;
    }

    /**
     * Arreglo de la 2.01 (al abrir el programa, no borra nada): las QSL que llegaron de mis otros ordenadores se apuntaron
     * con la ruta entera y no se veían; se dejan con solo el nombre. Y las de eQSL que llegaron así se marcan como eQSL,
     * para no volver a bajarlas (de ahí venían las repetidas «_2», «_3»).
     */
    static void arreglarQslApuntadas(Connection conn) {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT id, fichero FROM qsl_recibidas WHERE fichero LIKE '%\\%' OR fichero LIKE '%/%'");
             PreparedStatement up = conn.prepareStatement("UPDATE qsl_recibidas SET fichero = ? WHERE id = ?")) {
            List<Object[]> l = new ArrayList<>();
            while (rs.next()) l.add(new Object[]{rs.getInt(1), soloNombre(rs.getString(2))});
            for (Object[] x : l) { up.setString(1, (String) x[1]); up.setInt(2, (Integer) x[0]); up.executeUpdate(); }
        } catch (Exception ignored) { }
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("UPDATE qsl_recibidas SET origen = 'eQSL' WHERE COALESCE(origen,'') = '' AND fichero LIKE 'eQSL\\_%' ESCAPE '\\'");
        } catch (Exception ignored) { }
    }

    static File carpetaQslRecibidas() {
        File f = new File(System.getProperty("user.home"), "Documents" + File.separator + CarpetaDatos.NOMBRE + File.separator + "QSL");
        f.mkdirs();
        return f;
    }

    /** Indicativo que hay en el nombre de una imagen («EA7KAU.jpg», «F4NBH_P.jpg» → F4NBH), o "" si no lo parece. */
    static String indicativoDeFichero(String nombre) {
        String base = nombre.replaceFirst("\\.[^.]+$", "").toUpperCase(java.util.Locale.ROOT).split("[_\\s-]")[0];
        return base.matches("[A-Z0-9]{1,3}[0-9][A-Z0-9]*[A-Z]") ? base : "";
    }

    /**
     * Imágenes que he puesto yo en la carpeta QSL: si en el LOG hay un solo contacto con ese indicativo, se asocian solas
     * (y el contacto se marca con la ★). Si hay varios, se elige con «Asociar al contacto…» en «QSL recibidas».
     */
    static void asociarImagenesDeCarpeta(Connection conn) {
        java.util.Set<String> conocidas = new java.util.HashSet<>();
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT LOWER(fichero) FROM qsl_recibidas")) {
            while (rs.next()) conocidas.add(rs.getString(1));
        } catch (Exception e) { return; }
        File[] fs = carpetaQslRecibidas().listFiles((dir, n) -> {
            String x = n.toLowerCase(java.util.Locale.ROOT);
            return (x.endsWith(".jpg") || x.endsWith(".jpeg") || x.endsWith(".png") || x.endsWith(".gif") || x.endsWith(".pdf")) && !conocidas.contains(x);
        });
        if (fs == null) return;
        for (File f : fs) {
            String ind = indicativoDeFichero(f.getName());
            if (ind.isEmpty()) ind = baseIndicativo(f.getName().replaceFirst("\\.[^.]+$", "").split("_")[0]);   // CB: «CALDERA.jpg»
            if (ind.length() < 3) continue;
            List<String[]> qs = contactosDe(conn, ind);
            if (qs.size() == 1) asociarFichero(conn, f, ind, qs.get(0));
        }
    }

    /** Contactos del LOG con ese indicativo: {uuid, fecha, hora, banda, modo, id}. */
    static List<String[]> contactosDe(Connection conn, String ind) {
        List<String[]> r = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(uuid,''), COALESCE(fecha,''), COALESCE(hora,''), COALESCE(banda,''), COALESCE(modo,''), id, "
                + "COALESCE(indicativo,'') FROM qsos WHERE UPPER(indicativo) LIKE ? ORDER BY id DESC")) {
            ps.setString(1, "%" + ind + "%");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) if (baseIndicativo(rs.getString(7)).equals(ind) && !rs.getString(1).isEmpty())
                    r.add(new String[]{rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), String.valueOf(rs.getInt(6))});
            }
        } catch (Exception ignored) { }
        return r;
    }

    /** Une una imagen de la carpeta con un contacto {uuid, fecha, hora, banda, modo} y le pone la ★. */
    static void asociarFichero(Connection conn, File f, String ind, String[] q) {
        String banda = q[3].equalsIgnoreCase("CB") ? "CB" : q[3].toLowerCase();
        try (PreparedStatement del = conn.prepareStatement("DELETE FROM qsl_recibidas WHERE LOWER(fichero) = ? AND COALESCE(origen,'') = 'Carpeta'");
             PreparedStatement ps = conn.prepareStatement("INSERT INTO qsl_recibidas (fichero, de, cuenta, minuto, banda, modo, uuid_contacto, llegada, vista, origen) "
                     + "VALUES (?, ?, '', ?, ?, ?, ?, ?, 1, 'Carpeta')");
             PreparedStatement up = conn.prepareStatement("UPDATE qsos SET b26_qsl = COALESCE(b26_qsl,0) | 32 WHERE uuid = ?")) {
            del.setString(1, f.getName().toLowerCase(java.util.Locale.ROOT));
            del.executeUpdate();
            ps.setString(1, f.getName()); ps.setString(2, ind); ps.setLong(3, minutoUtc(q[1], q[2])); ps.setString(4, banda);
            ps.setString(5, q[4]); ps.setString(6, q[0]); ps.setLong(7, f.lastModified());
            ps.executeUpdate();
            up.setString(1, q[0]);
            up.executeUpdate();
        } catch (Exception ignored) { }
    }

    /** QSL ya recibidas que no estaban unidas a ningún contacto (llegaron sin confirmar): se buscan en el LOG y se marcan. */
    private static void enlazarQslSueltas(Connection conn) {
        List<Object[]> sueltas = new ArrayList<>();
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(
                "SELECT id, de, banda, minuto FROM qsl_recibidas WHERE COALESCE(uuid_contacto,'') = '' AND COALESCE(origen,'') = ''")) {
            while (rs.next()) sueltas.add(new Object[]{rs.getInt(1), rs.getString(2), rs.getString(3), rs.getLong(4)});
        } catch (Exception e) { return; }
        for (Object[] q : sueltas) {
            String u = buscarContactoDeQsl(conn, (String) q[1], (String) q[2], (Long) q[3]);
            if (u.isEmpty()) continue;
            try (PreparedStatement ps = conn.prepareStatement("UPDATE qsl_recibidas SET uuid_contacto = ? WHERE id = ?");
                 PreparedStatement ps2 = conn.prepareStatement("UPDATE qsos SET b26_qsl = COALESCE(b26_qsl,0) | 2 WHERE uuid = ?")) {
                ps.setString(1, u); ps.setInt(2, (Integer) q[0]); ps.executeUpdate();
                ps2.setString(1, u); ps2.executeUpdate();
            } catch (Exception ignored) { }
        }
    }

    /** uuid del contacto de mi LOG con ese indicativo y banda a ±30 minutos (o "" si no hay ninguno). */
    static String buscarContactoDeQsl(Connection conn, String de, String banda, long minuto) {
        String mejor = "";
        long dif = 31;
        try (PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(uuid,''), COALESCE(indicativo,''), COALESCE(fecha,''), COALESCE(hora,''), "
                + "COALESCE(banda,'') FROM qsos WHERE UPPER(indicativo) LIKE ?")) {
            ps.setString(1, "%" + de.toUpperCase(java.util.Locale.ROOT) + "%");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (!baseIndicativo(rs.getString(2)).equals(de) || !rs.getString(5).equalsIgnoreCase(banda)) continue;
                    long d = Math.abs(minutoUtc(rs.getString(3), rs.getString(4)) - minuto);
                    if (d < dif) { dif = d; mejor = rs.getString(1); }
                }
            }
        } catch (Exception ignored) { }
        return mejor;
    }

    /** Descarga las QSL que han llegado a mis cuentas, las guarda en la carpeta QSL y las borra del servidor. Devuelve las nuevas. */
    private int descargarQslNuevas(Connection conn, List<String> cuentas) throws Exception {
        int nuevas = 0;
        for (String cuenta : cuentas) {
            String[] r = firmadoB26(cuenta, "buzon", "{}");
            if (!"200".equals(r[0])) continue;
            Matcher m = Pattern.compile("\\{[^{}]*\\}").matcher(listaJson(r[1], "qsl"));
            while (m.find()) {
                String o = m.group(), qid = app.campoJson(o, "qid"), de = app.campoJson(o, "de"), idMio = app.campoJson(o, "id");
                long minuto = app.numeroJson(o, "minuto");
                String banda = app.campoJson(o, "banda"), modo = app.campoJson(o, "modo");
                banda = banda.equalsIgnoreCase("CB") ? "CB" : banda.toLowerCase();
                String[] b = firmadoB26(cuenta, "qsl_bajar", "{\"qid\":\"" + app.jsonTexto(qid) + "\"}");
                if (!"200".equals(b[0])) continue;
                byte[] img;
                try {   // la imagen va entera en "img" (sin expresiones regulares: es un texto largo)
                    int i = b[1].indexOf("\"img\""), a = b[1].indexOf('"', b[1].indexOf(':', i) + 1), z = b[1].indexOf('"', a + 1);
                    img = java.util.Base64.getDecoder().decode(b[1].substring(a + 1, z));
                } catch (Exception e) {
                    continue;
                }
                java.time.LocalDateTime f = java.time.LocalDateTime.ofEpochSecond(minuto * 60, 0, ZoneOffset.UTC);
                String nombre = "QSL_" + de.replaceAll("[^A-Z0-9]", "_") + "_" + f.format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm")) + "_"
                        + banda.replaceAll("[^A-Za-z0-9]", "") + "_" + modo.replaceAll("[^A-Za-z0-9]", "");
                File destino = new File(carpetaQslRecibidas(), nombre + ".jpg");
                for (int k = 2; destino.exists(); k++) destino = new File(carpetaQslRecibidas(), nombre + "_" + k + ".jpg");
                java.nio.file.Files.write(destino.toPath(), img);
                // Sin confirmar en el servidor: se busca en mi LOG el contacto (mismo indicativo y banda, ±30 minutos)
                if (idMio.isEmpty()) idMio = buscarContactoDeQsl(conn, de, banda, minuto);
                try (PreparedStatement ps = conn.prepareStatement("INSERT INTO qsl_recibidas (fichero, de, cuenta, minuto, banda, modo, uuid_contacto, llegada, vista) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0)")) {
                    ps.setString(1, destino.getName()); ps.setString(2, de); ps.setString(3, cuenta); ps.setLong(4, minuto);
                    ps.setString(5, banda); ps.setString(6, modo); ps.setString(7, idMio); ps.setLong(8, System.currentTimeMillis());
                    ps.executeUpdate();
                }
                if (!idMio.isEmpty()) {
                    try (PreparedStatement ps = conn.prepareStatement("UPDATE qsos SET b26_qsl = COALESCE(b26_qsl,0) | 2 WHERE uuid = ?")) {
                        ps.setString(1, idMio); ps.executeUpdate();
                    }
                }
                // Ya está en este ordenador: se borra del servidor
                firmadoB26(cuenta, "qsl_recibida", "{\"qid\":\"" + app.jsonTexto(qid) + "\"}");
                nuevas++;
            }
        }
        return nuevas;
    }

    // ---------------------------------------------------------------- Diplomas entre usuarios de Bitácora 26
    /** Tamaño máximo de un diploma para mandarlo por Bitácora 26 (el servidor tiene el mismo límite). */
    static final long DIPLOMA_MAX_BYTES = 2L * 1024 * 1024;
    /** Lo que no se descarga en este tiempo se borra del servidor. */
    static final int DIAS_EN_SERVIDOR = 2;
    private static final java.util.concurrent.ExecutorService colaDiplomas = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "EnvioDiplomas"); t.setDaemon(true); return t;
    });
    private volatile boolean avisoDiplomaGrande = false;

    /** La parte [ ... ] de una lista del JSON (o "" si no está). */
    private static String listaJson(String json, String clave) {
        int i = json.indexOf("\"" + clave + "\"");
        if (i < 0) return "";
        int a = json.indexOf('[', i);
        if (a < 0) return "";
        int nivel = 0;
        for (int k = a; k < json.length(); k++) {
            char c = json.charAt(k);
            if (c == '[') nivel++;
            else if (c == ']' && --nivel == 0) return json.substring(a, k + 1);
        }
        return json.substring(a);
    }

    /** Carpeta donde se guardan los diplomas que llegan: Documentos\Libro de Guardia\Diplomas recibidos */
    static File carpetaDiplomasRecibidos() {
        File f = new File(System.getProperty("user.home"), "Documents" + File.separator + CarpetaDatos.NOMBRE + File.separator + "Diplomas recibidos");
        f.mkdirs();
        return f;
    }

    private static int diplomasSinVer() {
        try { return Integer.parseInt(LibroGuardiaUI.ConfigApp.get("DIPLOMAS_SIN_VER", "0")); } catch (Exception e) { return 0; }
    }

    /**
     * Acaba de crearse un diploma en la carpeta del usuario: si el contacto usa Bitácora 26, se le manda también por aquí
     * (en segundo plano, de uno en uno). Si ocupa más de 2 MB no se manda y se avisa. log recibe cada resultado.
     */
    void enviarDiploma(String call, String banda, String nombreActividad, File pdf, java.util.function.Consumer<String> log) {
        if (call == null || call.isBlank() || pdf == null || !pdf.isFile() || cuentasB26().isEmpty()) return;
        boolean cb = "CB".equalsIgnoreCase(banda == null ? "" : banda.trim());
        String op = LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual;
        String k = "OPERADOR_FICHA_" + op + "_";
        String cuenta = cb ? cuentaDeIndicativo(baseIndicativo(LibroGuardiaUI.ConfigApp.get(k + "CB", "")), "CB")
                : cuentaDeIndicativo(baseIndicativo(LibroGuardiaUI.ConfigApp.get(k + "HF", op)), "HAM");
        if (cuenta.isEmpty()) cuenta = cuentaB26DeOperador(op);
        if (cuenta.isEmpty()) return;
        final String miCuenta = cuenta;
        if (pdf.length() > DIPLOMA_MAX_BYTES) {
            String txt = String.format(java.util.Locale.ROOT, "%.1f", pdf.length() / 1048576.0).replace('.', ',');
            log.accept("Diploma de " + call + " NO enviado por Bitácora 26: ocupa demasiado (" + txt + " MB; máximo 2 MB). Envíalo por otros medios.");
            if (!avisoDiplomaGrande) {
                avisoDiplomaGrande = true;
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(app,
                        "El diploma de " + call + " ocupa demasiado (" + txt + " MB) para mandarlo por Bitácora 26 (máximo 2 MB).\n\n"
                                + "Se ha guardado igualmente en tu carpeta, pero tendrás que enviarlo por otros medios.\n"
                                + "Consejo: usa una imagen de fondo más ligera en «Configurar Diploma».",
                        "Diploma demasiado grande", JOptionPane.WARNING_MESSAGE));
            }
            return;
        }
        colaDiplomas.submit(() -> {
            try {
                String b64 = java.util.Base64.getEncoder().encodeToString(java.nio.file.Files.readAllBytes(pdf.toPath()));
                String[] r = firmadoB26(miCuenta, "diploma_enviar", "{\"ind\":\"" + app.jsonTexto(baseIndicativo(call)) + "\",\"nombre\":\""
                        + app.jsonTexto(nombreActividad == null ? "" : nombreActividad) + "\",\"pdf\":\"" + b64 + "\"}");
                if ("200".equals(r[0])) log.accept("Diploma de " + call + " enviado por Bitácora 26 (le llegará al abrir el programa; si no lo abre en "
                        + DIAS_EN_SERVIDOR + " días, se borrará).");
                else if ("404".equals(r[0])) { /* no usa Bitácora 26: solo se queda en la carpeta */ }
                else log.accept("Diploma de " + call + " no enviado por Bitácora 26: " + errorJson(r));
            } catch (Exception e) {
                log.accept("Diploma de " + call + " no enviado por Bitácora 26: " + e.getMessage());
            }
        });
    }

    /** Descarga los diplomas que me han mandado, los guarda en "Diplomas recibidos" y los borra del servidor. Devuelve cuántos. */
    private int descargarDiplomasNuevos(List<String> cuentas) {
        int nuevos = 0;
        for (String cuenta : cuentas) {
            String[] r = firmadoB26(cuenta, "buzon", "{}");
            if (!"200".equals(r[0])) continue;
            Matcher m = Pattern.compile("\\{[^{}]*\\}").matcher(listaJson(r[1], "diplomas"));
            while (m.find()) {
                String o = m.group(), did = app.campoJson(o, "did"), de = app.campoJson(o, "de"), nombre = app.campoJson(o, "nombre");
                if (did.isEmpty()) continue;
                String[] b = firmadoB26(cuenta, "diploma_bajar", "{\"did\":\"" + app.jsonTexto(did) + "\"}");
                if (!"200".equals(b[0])) continue;
                byte[] pdf;
                try {
                    int i = b[1].indexOf("\"pdf\""), a = b[1].indexOf('"', b[1].indexOf(':', i) + 1), z = b[1].indexOf('"', a + 1);
                    pdf = java.util.Base64.getDecoder().decode(b[1].substring(a + 1, z));
                } catch (Exception e) {
                    continue;
                }
                if (pdf.length < 5 || pdf[0] != '%' || pdf[1] != 'P') continue;
                String base = "Diploma_" + de.replaceAll("[^A-Za-z0-9]", "_") + (nombre.isBlank() ? "" : "_" + java.text.Normalizer.normalize(nombre, java.text.Normalizer.Form.NFD)
                        .replaceAll("\\p{M}", "").replaceAll("[^A-Za-z0-9 ._-]", "_").trim())
                        + "_" + java.time.LocalDate.now(ZoneOffset.UTC);
                File destino = new File(carpetaDiplomasRecibidos(), base + ".pdf");
                for (int k = 2; destino.exists(); k++) destino = new File(carpetaDiplomasRecibidos(), base + "_" + k + ".pdf");
                try {
                    java.nio.file.Files.write(destino.toPath(), pdf);
                } catch (Exception e) {
                    continue;
                }
                firmadoB26(cuenta, "diploma_recibido", "{\"did\":\"" + app.jsonTexto(did) + "\"}");
                nuevos++;
            }
        }
        if (nuevos > 0) LibroGuardiaUI.ConfigApp.put("DIPLOMAS_SIN_VER", String.valueOf(diplomasSinVer() + nuevos));
        return nuevos;
    }

    /** Aviso de lo que acaba de llegar (sin parar el programa). */
    private void avisarLlegadas(int qsl, int diplomas) {
        StringBuilder t = new StringBuilder("Te ha llegado ");
        if (qsl > 0) t.append(qsl == 1 ? "una QSL nueva" : qsl + " QSL nuevas");
        if (qsl > 0 && diplomas > 0) t.append(" y ");
        if (diplomas > 0) t.append(diplomas == 1 ? "un diploma nuevo" : diplomas + " diplomas nuevos");
        t.append(".\n\n");
        if (qsl > 0) t.append("QSL: menú QSL → QSL recibidas.\n");
        if (diplomas > 0) t.append("Diplomas: menú Actividades → Diplomas recibidos (carpeta ").append(carpetaDiplomasRecibidos().getAbsolutePath()).append(").\n");
        t.append("\nLo que te mandan solo se guarda ").append(DIAS_EN_SERVIDOR).append(" días en el servidor: abre Bitácora 26 a menudo para no perder nada.");
        SwingUtilities.invokeLater(() -> {
            JOptionPane p = new JOptionPane(t.toString(), JOptionPane.INFORMATION_MESSAGE);
            JDialog d = p.createDialog(app, "QSL y diplomas");
            d.setModal(false);
            d.setVisible(true);
        });
    }

    /** Ventana "Diplomas recibidos": lista de la carpeta, con abrir y abrir la carpeta. */
    void abrirDiplomasRecibidos() {
        LibroGuardiaUI.ConfigApp.put("DIPLOMAS_SIN_VER", "0");
        actualizarMenuQsl();
        File[] fs = carpetaDiplomasRecibidos().listFiles((dir, n) -> { String x = n.toLowerCase(java.util.Locale.ROOT); return x.endsWith(".pdf") || x.endsWith(".jpg") || x.endsWith(".jpeg") || x.endsWith(".png"); });
        java.util.List<File> lista = new ArrayList<>(fs == null ? java.util.List.of() : java.util.Arrays.asList(fs));
        lista.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        JDialog d = new JDialog(app, "Diplomas recibidos", true);
        DefaultListModel<File> m = new DefaultListModel<>();
        for (File f : lista) m.addElement(f);
        JList<File> l = new JList<>(m);
        l.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        l.setFixedCellHeight(56);
        l.setCellRenderer(new TarjetaDiploma());   // 2.48: como las tarjetas de «Mis emisoras»
        JButton bAbrir = new JButton("Abrir"), bCarpeta = new JButton("Abrir la carpeta"), bCerrar = new JButton("Cerrar");
        Runnable abrir = () -> {
            int i = l.getSelectedIndex();
            if (i < 0) { JOptionPane.showMessageDialog(d, "Elige primero un diploma de la lista.", "Diplomas recibidos", JOptionPane.INFORMATION_MESSAGE); return; }
            try { Desktop.getDesktop().open(lista.get(i)); } catch (Exception ex) {
                JOptionPane.showMessageDialog(d, "No se ha podido abrir:\n" + lista.get(i).getAbsolutePath(), "Diplomas recibidos", JOptionPane.WARNING_MESSAGE);
            }
        };
        bAbrir.addActionListener(e -> abrir.run());
        l.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) abrir.run(); }
        });
        bCarpeta.addActionListener(e -> {
            try { Desktop.getDesktop().open(carpetaDiplomasRecibidos()); } catch (Exception ex) {
                JOptionPane.showMessageDialog(d, "La carpeta es:\n" + carpetaDiplomasRecibidos().getAbsolutePath(), "Diplomas recibidos", JOptionPane.INFORMATION_MESSAGE);
            }
        });
        bCerrar.addActionListener(e -> d.dispose());
        JPanel abajo = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        abajo.add(bAbrir); abajo.add(bCarpeta); abajo.add(bCerrar);
        JLabel nota = new JLabel("<html>&nbsp;" + (lista.isEmpty() ? "Todavía no te ha llegado ningún diploma." : "Doble clic para abrir un diploma.")
                + " Los diplomas que te mandan otros usuarios de Bitácora 26 llegan solos y se guardan en <b>"
                + carpetaDiplomasRecibidos().getAbsolutePath().replace("&", "&amp;") + "</b> (en el servidor solo están " + DIAS_EN_SERVIDOR + " días).</html>");
        d.setLayout(new BorderLayout(4, 4));
        d.add(nota, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(l);
        sp.setPreferredSize(new Dimension(460, 430));
        EstiloB26.marco(sp);
        // Vista previa del diploma elegido (a la derecha)
        JLabel vista = new JLabel("Elige un diploma para verlo aquí", SwingConstants.CENTER);
        vista.setForeground(EstiloB26.NOTA);
        JScrollPane spVista = new JScrollPane(vista);
        spVista.setPreferredSize(new Dimension(660, 430));
        EstiloB26.marco(spVista);
        final int[] pedido = {0};
        l.addListSelectionListener(ev -> {
            if (ev.getValueIsAdjusting()) return;
            int i = l.getSelectedIndex();
            if (i < 0) return;
            File f = lista.get(i);
            int yo = ++pedido[0];
            vista.setIcon(null);
            vista.setText("Cargando…");
            new Thread(() -> {
                Image img = vistaPreviaDiploma(f, Math.max(300, spVista.getViewport().getWidth() - 12), Math.max(200, spVista.getViewport().getHeight() - 12));   // 2.48: a lo que mida la ventana
                SwingUtilities.invokeLater(() -> {
                    if (yo != pedido[0]) return;
                    if (img == null) { vista.setIcon(null); vista.setText("No se puede mostrar la vista previa"); }
                    else { vista.setText(null); vista.setIcon(new ImageIcon(img)); }
                });
            }, "VistaDiploma").start();
        });
        JSplitPane partes = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sp, spVista);
        partes.setResizeWeight(0.2);
        d.add(partes, BorderLayout.CENTER);
        d.add(abajo, BorderLayout.SOUTH);
        d.pack();
        queQuepa(d, partes, 460);
        d.setLocationRelativeTo(app);
        if (!lista.isEmpty()) SwingUtilities.invokeLater(() -> l.setSelectedIndex(0));   // como en «QSL recibidas»: se ve ya el último
        d.setVisible(true);
    }

    /** 2.48: en las pantallas pequeñas la ventana no se sale, y lo que se estrecha es la vista previa (la lista, solo si hace falta). */
    private static void queQuepa(JDialog d, JSplitPane partes, int anchoLista) {
        Rectangle p = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        if (d.getWidth() > p.width - 10 || d.getHeight() > p.height - 10) d.setSize(Math.min(d.getWidth(), p.width - 10), Math.min(d.getHeight(), p.height - 10));
        partes.setDividerLocation(Math.min(anchoLista, d.getWidth() - 40 - partes.getDividerSize() - 320));
    }

    /** 2.48: una fila de «Diplomas recibidos»: tarjeta con de quién es, la actividad y cuándo llegó. */
    private static final class TarjetaDiploma extends JComponent implements ListCellRenderer<File> {
        private static final Pattern NOMBRE = Pattern.compile("(?i)^Diploma_([^_]+)(?:_(.*?))?(?:_\\d{4}-\\d{2}-\\d{2})?(?:_\\d+)?$");
        private final java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm");
        private String titulo = "", debajo = "";
        private boolean elegida;
        @Override public Component getListCellRendererComponent(JList<? extends File> l, File f, int i, boolean sel, boolean foco) {
            String n = f.getName(), sin = n.replaceFirst("\\.[^.]+$", "");
            Matcher k = NOMBRE.matcher(sin);
            titulo = !k.matches() ? sin : k.group(1) + (k.group(2) == null || k.group(2).isBlank() ? "" : "  ·  " + k.group(2).replace('_', ' ').trim());
            debajo = "Llegó el " + fmt.format(new java.util.Date(f.lastModified())) + "  ·  " + n.substring(n.lastIndexOf('.') + 1).toUpperCase(java.util.Locale.ROOT);
            elegida = sel;
            setToolTipText(n);
            return this;
        }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            g.setColor(EstiloB26.CAMPO);
            g.fillRect(0, 0, w, h);
            g.setColor(elegida ? new Color(36, 54, 82) : new Color(27, 38, 56));
            g.fillRoundRect(2, 3, w - 5, h - 7, 14, 14);
            g.setColor(elegida ? EstiloB26.AMBAR : EstiloB26.LINEA);
            g.setStroke(new BasicStroke(elegida ? 2f : 1f));
            g.drawRoundRect(2, 3, w - 5, h - 7, 14, 14);
            // el dibujo de un diploma, con su sello
            int x = 14, y = h / 2 - 11;
            g.setColor(elegida ? EstiloB26.AMBAR : EstiloB26.NOTA);
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawRoundRect(x, y, 25, 18, 4, 4);
            g.drawLine(x + 5, y + 5, x + 20, y + 5);
            g.drawLine(x + 5, y + 9, x + 13, y + 9);
            g.fillOval(x + 15, y + 10, 8, 8);
            g.fillPolygon(new int[]{x + 16, x + 22, x + 23, x + 19, x + 15}, new int[]{y + 15, y + 15, y + 24, y + 21, y + 24}, 5);
            Shape antes = g.getClip();
            g.clipRect(50, 0, w - 62, h);
            g.setFont(new Font("Arial", Font.BOLD, 14));
            g.setColor(new Color(232, 238, 248));
            g.drawString(recorta(g, titulo, w - 62), 50, h / 2 - 3);
            g.setFont(new Font("Arial", Font.PLAIN, 12));
            g.setColor(EstiloB26.NOTA);
            g.drawString(recorta(g, debajo, w - 62), 50, h / 2 + 14);
            g.setClip(antes);
            g.dispose();
        }
        private static String recorta(Graphics2D g, String t, int ancho) {
            FontMetrics f = g.getFontMetrics();
            if (f.stringWidth(t) <= ancho) return t;
            while (t.length() > 1 && f.stringWidth(t + "…") > ancho) t = t.substring(0, t.length() - 1);
            return t.trim() + "…";
        }
    }

    /** Imagen reducida de un diploma (la primera página si es PDF), para la vista previa. */
    static Image vistaPreviaDiploma(File f, int maxAncho, int maxAlto) {
        try {
            java.awt.image.BufferedImage img;
            if (f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) {
                try (org.apache.pdfbox.pdmodel.PDDocument doc = org.apache.pdfbox.Loader.loadPDF(f)) {
                    img = new org.apache.pdfbox.rendering.PDFRenderer(doc).renderImageWithDPI(0, 60);
                }
            } else {
                img = javax.imageio.ImageIO.read(f);
            }
            if (img == null) return null;
            double k = Math.min((double) maxAncho / img.getWidth(), (double) maxAlto / img.getHeight());
            if (k > 1) k = 1;
            return img.getScaledInstance(Math.max(1, (int) (img.getWidth() * k)), Math.max(1, (int) (img.getHeight() * k)), Image.SCALE_SMOOTH);
        } catch (Throwable e) {
            return null;
        }
    }

    /** Después de bajar QSL de eQSL: el menú «QSL (n)» se pone al día. */
    void refrescarQslSinLeer() {
        qslSinLeer = contarQslSinVer();
        SwingUtilities.invokeLater(this::actualizarMenuQsl);
    }

    /** QSL recibidas que aún no se han mirado en la ventana. */
    private static int contarQslSinVer() {
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM qsl_recibidas WHERE vista = 0")) {
            return rs.next() ? rs.getInt(1) : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    /** Ventana "QSL recibidas" (las que están en la carpeta QSL). Si soloDe (uuid de un contacto) no es null, abre directamente esa QSL. */
    void abrirBuzonQsl(String soloDe) {
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) { asociarImagenesDeCarpeta(conn); } catch (Exception ignored) { }
        // 2.44: el indicativo de cada cuenta se busca una sola vez (cada búsqueda lee del disco la configuración entera,
        // y se hacía dos veces por cada QSL: con cientos de ellas la ventana tardaba varios segundos en abrirse)
        Map<String, String> indicativos = new HashMap<>();
        List<String[]> filas = new ArrayList<>();   // {id, fichero, de, contacto, banda, modo, mi indicativo, llegada, nueva, uuid}
        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm");
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT id, fichero, de, minuto, banda, modo, cuenta, llegada, vista, COALESCE(uuid_contacto,''), COALESCE(origen,'') FROM qsl_recibidas ORDER BY llegada DESC")) {
            while (rs.next()) {
                java.time.LocalDateTime f = java.time.LocalDateTime.ofEpochSecond(rs.getLong(4) * 60, 0, ZoneOffset.UTC);
                filas.add(new String[]{String.valueOf(rs.getInt(1)), rs.getString(2), rs.getString(3), f.format(app.FMT_FECHA_UI) + " " + f.format(app.FMT_HORA_UI) + " UTC",
                        rs.getString(5), rs.getString(6), indicativos.computeIfAbsent(rs.getString(7) == null ? "" : rs.getString(7), this::indicativoParaMostrar), fmt.format(new java.util.Date(rs.getLong(8))), rs.getInt(9) == 0 ? "NUEVA" : "",
                        rs.getString(10), String.valueOf(rs.getLong(4)), rs.getString(11)});
            }
        } catch (Exception ignored) { }
        // 2.01: la misma QSL repetida (misma estación, minuto, banda y origen, por ejemplo «_2» y «_3» de eQSL) sale una
        // sola vez: la primera cuyo fichero se puede abrir. No se borra nada: los ficheros siguen en la carpeta.
        java.util.Set<String> todasConocidas = new java.util.HashSet<>();
        for (String[] f : filas) todasConocidas.add(soloNombre(f[1]).toLowerCase(java.util.Locale.ROOT));
        {
            Map<String, String[]> una = new java.util.LinkedHashMap<>();
            List<String[]> sinClave = new ArrayList<>();
            for (String[] f : filas) {
                if (f[10] == null || "0".equals(f[10])) { sinClave.add(f); continue; }
                String k = f[2] + "|" + f[10] + "|" + String.valueOf(f[4]).toLowerCase(java.util.Locale.ROOT) + "|" + (f.length > 11 ? f[11] : "");
                String[] ya = una.get(k);
                if (ya == null || (!ficheroQsl(ya[1]).isFile() && ficheroQsl(f[1]).isFile())) una.put(k, f);
            }
            java.util.Set<String[]> quedan = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            quedan.addAll(una.values());
            quedan.addAll(sinClave);
            List<String[]> ordenadas = new ArrayList<>();
            for (String[] f : filas) if (quedan.contains(f)) ordenadas.add(f);   // mismo orden (las más nuevas arriba)
            filas.clear();
            filas.addAll(ordenadas);
        }
        if (soloDe != null) {
            String[] encontrada = null;
            for (String[] f : filas) if (f[9].equals(soloDe)) { encontrada = f; break; }
            if (encontrada == null) {   // llegó antes de confirmarse: se busca por indicativo, banda y hora (±30 min)
                try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); PreparedStatement ps = conn.prepareStatement(
                        "SELECT COALESCE(b26_conf,''), COALESCE(fecha,''), COALESCE(hora,''), COALESCE(banda,''), COALESCE(indicativo,'') FROM qsos WHERE uuid = ?")) {
                    ps.setString(1, soloDe);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            String otro = rs.getString(1).isEmpty() ? baseIndicativo(rs.getString(5)) : rs.getString(1).replaceAll("-[0-9]+$", "");
                            long minuto = minutoUtc(rs.getString(2), rs.getString(3));
                            String banda = rs.getString(4).equalsIgnoreCase("CB") ? "CB" : rs.getString(4).toLowerCase();
                            for (String[] f : filas) {
                                if (f[2].equals(otro) && f[4].equalsIgnoreCase(banda) && Math.abs(Long.parseLong(f[10]) - minuto) <= 30) { encontrada = f; break; }
                            }
                        }
                    }
                } catch (Exception ignored) { }
            }
            if (encontrada != null) verQslRecibida(app, encontrada);
            else JOptionPane.showMessageDialog(app, "Esa QSL todavía no ha llegado a este ordenador (se descargan solas cada pocos minutos).",
                    "QSL recibida", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        // Además de las que llegan por Bitácora 26, cualquier imagen que pongas tú en la carpeta (por ejemplo las de eQSL)
        java.util.Set<String> conocidas = new java.util.HashSet<>();
        conocidas.addAll(todasConocidas);
        File[] sueltas = carpetaQslRecibidas().listFiles((dir, n) -> {
            String x = n.toLowerCase(java.util.Locale.ROOT);
            return (x.endsWith(".jpg") || x.endsWith(".jpeg") || x.endsWith(".png") || x.endsWith(".gif") || x.endsWith(".pdf")) && !conocidas.contains(x);
        });
        if (sueltas != null) {
            java.util.Arrays.sort(sueltas, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            for (File f : sueltas) {
                String de = f.getName().replaceFirst("\\.[^.]+$", "").toUpperCase(java.util.Locale.ROOT);
                filas.add(new String[]{"-1", f.getName(), de, "", "", "", "", fmt.format(new java.util.Date(f.lastModified())), "", "", "0"});
            }
        }
        JDialog d = new JDialog(app, "QSL recibidas", true);
        DefaultTableModel m = new DefaultTableModel(new Object[]{"De", "Contacto", "Banda", "Modo", "Mi indicativo", "Llegó", ""}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        for (String[] f : filas) m.addRow(new Object[]{f[2], f[3], f[4], f[5], f[6], f[7], f[8]});
        JTable t = new JTable(m);
        t.setRowHeight(22);
        t.setAutoCreateRowSorter(true);
        int[] anchosQsl = {105, 150, 55, 55, 100, 125, 55};   // 2.48: que se lean enteras la fecha y la hora
        for (int i = 0; i < anchosQsl.length; i++) t.getColumnModel().getColumn(i).setPreferredWidth(anchosQsl[i]);
        t.setDefaultRenderer(Object.class, new javax.swing.table.DefaultTableCellRenderer() {   // un poco de aire a la izquierda
            @Override public Component getTableCellRendererComponent(JTable tb, Object v, boolean sel, boolean foco, int f, int col) {
                super.getTableCellRendererComponent(tb, v, sel, false, f, col);
                setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 4));
                return this;
            }
        });
        JButton bVer = new JButton("Ver en grande"), bCarpeta = new JButton("Abrir la carpeta QSL"), bBorrar = new JButton("Borrar"), bCerrar = new JButton("Cerrar");
        JButton bAsociar = new JButton("Asociar al contacto…");
        bAsociar.setToolTipText("Elige a qué contacto de tu LOG corresponde esta QSL (se le pone la ★)");
        java.util.function.Supplier<String[]> elegida = () -> {
            int f = t.getSelectedRow();
            if (f < 0) { JOptionPane.showMessageDialog(d, "Elige primero una QSL de la lista.", "QSL recibidas", JOptionPane.INFORMATION_MESSAGE); return null; }
            return filas.get(t.convertRowIndexToModel(f));
        };
        bVer.addActionListener(e -> {
            String[] f = elegida.get();
            if (f == null) return;
            File fich = ficheroQsl(f[1]);
            try { Desktop.getDesktop().open(fich); } catch (Exception ex) { verQslRecibida(d, f); }
        });
        t.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) bVer.doClick(); }
        });
        bCarpeta.addActionListener(e -> {
            try { Desktop.getDesktop().open(carpetaQslRecibidas()); } catch (Exception ex) {
                JOptionPane.showMessageDialog(d, "La carpeta es:\n" + carpetaQslRecibidas().getAbsolutePath(), "QSL recibidas", JOptionPane.INFORMATION_MESSAGE);
            }
        });
        // Vista previa de la QSL elegida (a la derecha), como en «Diplomas recibidos»
        JLabel vista = new JLabel("Elige una QSL para verla aquí", SwingConstants.CENTER);
        vista.setForeground(EstiloB26.NOTA);
        JScrollPane spVista = new JScrollPane(vista);
        spVista.setPreferredSize(new Dimension(620, 440));
        EstiloB26.marco(spVista);   // 2.48
        final int[] pedido = {0};
        t.getSelectionModel().addListSelectionListener(ev -> {
            if (ev.getValueIsAdjusting() || t.getSelectedRow() < 0) return;
            String[] f = filas.get(t.convertRowIndexToModel(t.getSelectedRow()));
            File fich = ficheroQsl(f[1]);
            int yo = ++pedido[0];
            vista.setIcon(null);
            vista.setText("Cargando…");
            new Thread(() -> {
                Image img = vistaPreviaDiploma(fich, Math.max(300, spVista.getViewport().getWidth() - 12), Math.max(200, spVista.getViewport().getHeight() - 12));
                SwingUtilities.invokeLater(() -> {
                    if (yo != pedido[0]) return;
                    if (img == null) { vista.setIcon(null); vista.setText("No se puede mostrar esta QSL"); }
                    else { vista.setText(null); vista.setIcon(new ImageIcon(img)); }
                });
            }, "VistaQsl").start();
        });
        bBorrar.addActionListener(e -> {
            String[] f = elegida.get();
            if (f == null || JOptionPane.showConfirmDialog(d, "¿Borrar de tu ordenador la QSL de " + f[2] + "?", "QSL recibidas", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            ficheroQsl(f[1]).delete();
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); PreparedStatement ps = conn.prepareStatement("DELETE FROM qsl_recibidas WHERE LOWER(fichero) = ?")) {
                ps.setString(1, f[1].toLowerCase(java.util.Locale.ROOT)); ps.executeUpdate();
            } catch (Exception ignored) { }
            int fila = t.convertRowIndexToModel(t.getSelectedRow());
            filas.remove(fila);
            m.removeRow(fila);
            vista.setIcon(null);
            vista.setText("Elige una QSL para verla aquí");
        });
        bCerrar.addActionListener(e -> d.dispose());
        JPanel abajo = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        bAsociar.addActionListener(e -> {
            String[] f = elegida.get();
            if (f == null) return;
            if (!"-1".equals(f[0]) && !f[9].isEmpty() && !"Carpeta".equals(f.length > 11 ? f[11] : "")) {
                JOptionPane.showMessageDialog(d, "Esta QSL ya está unida a su contacto.", "QSL recibidas", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            String ind = f[2].isEmpty() ? indicativoDeFichero(f[1]) : f[2];
            if (ind.isEmpty() || !ind.matches("[A-Z0-9/]+")) ind = indicativoDeFichero(f[1]);
            ind = (String) JOptionPane.showInputDialog(d, "Indicativo de la QSL:", "Asociar al contacto", JOptionPane.QUESTION_MESSAGE, null, null, ind);
            if (ind == null || ind.isBlank()) return;
            ind = baseIndicativo(ind);
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) {
                List<String[]> qs = contactosDe(conn, ind);
                if (qs.isEmpty()) { JOptionPane.showMessageDialog(d, "No tienes ningún contacto con " + ind + " en el LOG.", "Asociar al contacto", JOptionPane.INFORMATION_MESSAGE); return; }
                String[] opciones = new String[qs.size()];
                for (int i = 0; i < qs.size(); i++) opciones[i] = qs.get(i)[1] + "  " + qs.get(i)[2] + " UTC  ·  " + qs.get(i)[3] + "  ·  " + qs.get(i)[4];
                Object el = JOptionPane.showInputDialog(d, "¿Qué contacto con " + ind + " confirma esta QSL?\n(mira la fecha y la hora en la tarjeta de la derecha)",
                        "Asociar al contacto", JOptionPane.QUESTION_MESSAGE, null, opciones, opciones[0]);
                if (el == null) return;
                int k = java.util.Arrays.asList(opciones).indexOf(el);
                asociarFichero(conn, ficheroQsl(f[1]), ind, qs.get(k));
                if (!"-1".equals(f[0]) && !"Carpeta".equals(f.length > 11 ? f[11] : "")) {   // una de Bitácora 26 o eQSL sin contacto: se une sin duplicarla
                    try (PreparedStatement ps = conn.prepareStatement("DELETE FROM qsl_recibidas WHERE LOWER(fichero) = ? AND origen = 'Carpeta'");
                         PreparedStatement up = conn.prepareStatement("UPDATE qsl_recibidas SET uuid_contacto = ? WHERE id = ?")) {
                        ps.setString(1, f[1].toLowerCase(java.util.Locale.ROOT)); ps.executeUpdate();
                        up.setString(1, qs.get(k)[0]); up.setInt(2, Integer.parseInt(f[0])); up.executeUpdate();
                    }
                }
                int fila = t.convertRowIndexToModel(t.getSelectedRow());
                f[2] = ind;
                f[3] = qs.get(k)[1] + " " + qs.get(k)[2] + " UTC";
                f[4] = qs.get(k)[3];
                f[5] = qs.get(k)[4];
                f[9] = qs.get(k)[0];
                m.setValueAt(f[2], fila, 0); m.setValueAt(f[3], fila, 1); m.setValueAt(f[4], fila, 2); m.setValueAt(f[5], fila, 3);
                if (app.tablaQSOs != null && !app.mostrandoVistaPuntos && !app.mostrandoVistaCB) app.cargarQSOsDesdeBaseDatos();
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(d, "No se ha podido asociar: " + ex.getMessage(), "Asociar al contacto", JOptionPane.WARNING_MESSAGE);
            }
        });
        abajo.add(bAsociar); abajo.add(bVer); abajo.add(bCarpeta); abajo.add(bBorrar); abajo.add(bCerrar);
        JLabel nota = new JLabel("<html>&nbsp;" + (filas.isEmpty() ? "Todavía no te ha llegado ninguna QSL." : "Doble clic para verla en grande.")
                + " Las QSL de Bitácora 26 llegan solas; también salen las imágenes que pongas tú en <b>" + carpetaQslRecibidas().getAbsolutePath().replace("&", "&amp;") + "</b>.</html>");
        d.setLayout(new BorderLayout(4, 4));
        d.add(nota, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(t);
        sp.setPreferredSize(new Dimension(660, 440));
        EstiloB26.marco(sp);   // 2.48
        JSplitPane partes = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sp, spVista);
        partes.setResizeWeight(0.2);
        d.add(partes, BorderLayout.CENTER);
        d.add(abajo, BorderLayout.SOUTH);
        // Al abrir la ventana, las nuevas pasan a vistas
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); Statement st = conn.createStatement()) {
            st.executeUpdate("UPDATE qsl_recibidas SET vista = 1 WHERE vista = 0");
        } catch (Exception ignored) { }
        qslSinLeer = 0;
        actualizarMenuQsl();
        d.pack();
        queQuepa(d, partes, 660);
        d.setLocationRelativeTo(app);
        if (!filas.isEmpty()) SwingUtilities.invokeLater(() -> t.setRowSelectionInterval(0, 0));   // ya con su tamaño, para que la vista previa lo ocupe
        d.setVisible(true);
    }

    private void verQslRecibida(Component padre, String[] f) {
        try {
            BufferedImage b = ImageIO.read(ficheroQsl(f[1]));
            if (b == null) throw new Exception();
            int factor = b.getWidth() < 500 ? 2 : 1;   // las de 72 ppp (pequeñas) se ven al doble
            JLabel l = new JLabel(new ImageIcon(b.getScaledInstance(b.getWidth() * factor, b.getHeight() * factor, Image.SCALE_SMOOTH)));
            JOptionPane.showMessageDialog(padre, new Object[]{"QSL de " + f[2] + " · " + f[3] + " · " + f[4] + " " + f[5], l}, "QSL de " + f[2], JOptionPane.PLAIN_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(padre, "No se encuentra el fichero de esa QSL en la carpeta:\n" + carpetaQslRecibidas().getAbsolutePath(), "QSL", JOptionPane.WARNING_MESSAGE);
        }
    }

    /** Botón derecho → "Enviar mi QSL" sobre un contacto (confirmado o no; la otra estación tiene que usar Bitácora 26). */
    /**
     * Botón derecho → "Descargar mi QSL de …": la QSL de ese contacto (con tu diseño) se guarda como imagen JPG,
     * por ejemplo para mandarla por correo a quien no usa Bitácora 26.
     */
    void descargarQslPorId(int id) {
        String[] c = null;
        String cuenta = "";
        try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(indicativo,''), COALESCE(fecha,''), "
                + "COALESCE(hora,''), COALESCE(banda,''), COALESCE(modo,''), COALESCE(rst_sent,''), COALESCE(b26_cuenta,''), COALESCE(b26_conf,''), COALESCE(freq_tx,'') FROM qsos WHERE id = ?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String hora = rs.getString(3);
                    c = new String[]{rs.getString(1), rs.getString(2), hora.length() > 5 ? hora.substring(0, 5) : hora, rs.getString(4), rs.getString(5),
                            rs.getString(6), rs.getString(9), rs.getString(8).isEmpty() ? "0" : "1"};
                    cuenta = rs.getString(7);
                }
            }
        } catch (Exception ignored) { }
        if (c == null) return;
        if (cuenta.isEmpty()) {   // contacto que no se ha subido: el diseño del indicativo que corresponde (CB u otro)
            boolean cb = "CB".equalsIgnoreCase(c[3].trim());
            String op = LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual;
            String k = "OPERADOR_FICHA_" + op + "_";
            cuenta = cb ? cuentaDeIndicativo(baseIndicativo(LibroGuardiaUI.ConfigApp.get(k + "CB", "")), "CB")
                    : cuentaDeIndicativo(baseIndicativo(LibroGuardiaUI.ConfigApp.get(k + "HF", op)), "HAM");
            if (cuenta.isEmpty()) cuenta = cuentaB26DeOperador(op);
        }
        byte[] jpg;
        try {
            jpg = qslAJpeg(dibujarQsl(cuenta, c));
        } catch (Exception e) {
            JOptionPane.showMessageDialog(app, "No se ha podido crear la QSL: " + e.getMessage(), "Descargar QSL", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String nombre = ("QSL " + c[0] + " " + c[1].replace("/", "-")).replaceAll("[\\\\/:*?\"<>|]", "_") + ".jpg";
        File carpeta = new File(System.getProperty("user.home"), "Documents" + File.separator + CarpetaDatos.NOMBRE + File.separator + "QSL");
        carpeta.mkdirs();
        JFileChooser fc = new JFileChooser(carpeta);
        fc.setDialogTitle("Guardar la QSL de " + c[0]);
        fc.setSelectedFile(new File(carpeta, nombre));
        if (fc.showSaveDialog(app) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        if (!f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".jpg")) f = new File(f.getParentFile(), f.getName() + ".jpg");
        try {
            java.nio.file.Files.write(f.toPath(), jpg);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(app, "No se ha podido guardar: " + e.getMessage(), "Descargar QSL", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (JOptionPane.showConfirmDialog(app, "QSL guardada en:\n" + f.getAbsolutePath() + "\n\n¿Quieres abrir la carpeta?", "Descargar QSL",
                JOptionPane.YES_NO_OPTION, JOptionPane.INFORMATION_MESSAGE) == JOptionPane.YES_OPTION) {
            try { Desktop.getDesktop().open(f.getParentFile()); } catch (Exception ignored) { }
        }
    }

    void enviarQslPorId(int id) {
        new Thread(() -> {
            String uuid = null;
            int sub = 0;
            try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); PreparedStatement ps = conn.prepareStatement("SELECT uuid, COALESCE(b26_sub,0) FROM qsos WHERE id = ?")) {
                ps.setInt(1, id);
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) { uuid = rs.getString(1); sub = rs.getInt(2); } }
            } catch (Exception ignored) { }
            if (sub != 1) {   // aún no estaba subido: se sube ahora
                sincronizarCuentasB26(false);
                try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar(); PreparedStatement ps = conn.prepareStatement("SELECT uuid, COALESCE(b26_sub,0) FROM qsos WHERE id = ?")) {
                    ps.setInt(1, id);
                    try (ResultSet rs = ps.executeQuery()) { if (rs.next()) { uuid = rs.getString(1); sub = rs.getInt(2); } }
                } catch (Exception ignored) { }
            }
            String err;
            if (sub == 2) err = "ese contacto no es de ningún indicativo vinculado a este ordenador (Mi Estación → Operador)";
            else if (sub != 1 || uuid == null) err = "no se ha podido subir el contacto" + (ultimoProblemaCuentas == null ? "" : ": " + ultimoProblemaCuentas);
            else {
                try (Connection conn = LibroGuardiaUI.DatabaseManager.conectar()) { err = enviarQslDeContacto(conn, uuid); } catch (Exception e) { err = e.getMessage(); }
            }
            final String e2 = err;
            SwingUtilities.invokeLater(() -> {
                JOptionPane.showMessageDialog(app, e2 == null ? "QSL enviada." : "No se ha podido enviar la QSL: " + e2, "Enviar QSL",
                        e2 == null ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
                app.cargarQSOsDesdeBaseDatos();
            });
        }, "EnviarQSL").start();
    }
}
