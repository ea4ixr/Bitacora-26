import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import javax.swing.SwingUtilities;

/**
 * 2.75: los aviones que hay ahora mismo. O los que llegan a la antena, con el RTL-SDR (cada avión va diciendo su posición en 1090 MHz), o los de
 * internet, de la zona del mapa que se está mirando. Por internet, adsb.lol y, si no contesta, adsb.fi: los llenan aficionados con sus receptores.
 * La lista solo se toca en el hilo de la pantalla.
 */
final class Trafico {
    static final String ANTENA = "ANTENA", INTERNET = "INTERNET";
    private static final String PRUEBAS = System.getProperty("b26.aviones", "");
    private static final int CADA = 5000, TOPE_NM = 250;

    final Map<Integer, Avion> aviones = new HashMap<>();
    /** Dónde está la antena, {lat, lon}; null = no se sabe. */
    double[] yo = null;
    /** De dónde vienen ahora: ANTENA, INTERNET o «» (de ninguna parte). */
    private String fuente = "";
    private final Runnable alCambiar;

    Trafico(Runnable alCambiar) { this.alCambiar = alCambiar; }
    String fuente() { return fuente; }
    void poner(String f) {
        if (f.equals(fuente)) return;
        pararAntena();
        vez++;
        fuente = f;
        fallo = "";
        cuando = 0;
        aviones.clear();
        if (f.equals(ANTENA)) empezarAntena();
    }

    // ------------------------------------------------------------------ por la antena
    private record Mensaje(byte[] m, int hex, double db, long ms) { }
    private final ConcurrentLinkedQueue<Mensaje> cola = new ConcurrentLinkedQueue<>();
    private EscuchaRtl rtl;
    long mensajes = 0;
    private void empezarAntena() {
        cola.clear();
        mensajes = 0;
        ModoS s = new ModoS((m, hex, db) -> { if (cola.size() < 20_000) cola.offer(new Mensaje(m.clone(), hex, db, System.currentTimeMillis())); });
        EscuchaRtl[] x = {null};
        rtl = x[0] = EscuchaRtl.bytes(EscuchaRtl.AVIONES, ModoS.HZ, ModoS.FS, (b, n) -> s.bytes(b, n), () -> {
            if (x[0] != null && !x[0].activa() && x[0] == rtl) { fallo = x[0].fin(); rtl = null; }
            alCambiar.run();
        });
    }
    private void pararAntena() {
        EscuchaRtl e = rtl;
        rtl = null;
        if (e != null && e.activa() && EscuchaRtl.actual() == e) EscuchaRtl.parar("");
    }
    /** Lo está recibiendo; si no, por qué está en «fallo()», o se lo ha quedado otra ventana. */
    boolean antenaEnMarcha() { return rtl != null && rtl.activa(); }
    String antenaDice() { return rtl == null ? "" : rtl.texto(); }

    // ------------------------------------------------------------------ por internet
    private int vez = 0;
    private boolean pidiendo = false;
    private long pedidoMs = 0, cuando = 0;
    private int mal = 0;
    private String fallo = "", deQuien = "";
    private double[] zona = null;      // {lat, lon, radio en km}
    String fallo() { return fallo; }
    /** De quién son los datos: «adsb.lol» o «adsb.fi». */
    String deQuien() { return deQuien; }
    /** Cuándo llegaron los últimos. */
    long cuando() { return cuando; }
    /** La zona del mapa que se mira. */
    void zona(double lat, double lon, double km) {
        double nm = Math.max(20, Math.min(TOPE_NM, km / 1.852)), paso = nm > 60 ? 0.1 : 0.05;
        double[] z = {Math.round(lat / paso) * paso, Math.round(lon / paso) * paso, Math.ceil(nm / 5) * 5};      // redondeado: no hace falta decir más
        if (zona == null || Avion.distancia(zona[0], zona[1], z[0], z[1]) > zona[2] * 0.4 || z[2] > zona[2] * 1.3) pedidoMs = Math.min(pedidoMs, System.currentTimeMillis() - CADA + 900);      // ha cambiado de sitio: pronto
        zona = z;
    }

    /** Cada poco, mientras se ve la ventana. */
    void latido() {
        long ya = System.currentTimeMillis();
        for (Mensaje m = cola.poll(); m != null; m = cola.poll()) {
            if (!fuente.equals(ANTENA)) continue;
            Avion a = aviones.computeIfAbsent(m.hex, Avion::new);
            a.mensaje(m.m, m.db, m.ms, yo);
            mensajes++;
            cuando = m.ms;
        }
        aviones.values().removeIf(a -> ya - a.visto > 60_000 || a.mensajes == 1 && a.antenaMs > 0 && ya - a.visto > 10_000);
        if (fuente.equals(INTERNET) && zona != null && !pidiendo && ya - pedidoMs > (mal > 2 ? 20_000 : CADA)) pedir(ya);
    }
    private void pedir(long ya) {
        pidiendo = true;
        pedidoMs = ya;
        int v = vez;
        boolean primera = mal == 0;      // en el registro, cada avería una vez
        double[] z = zona;
        Thread t = new Thread(() -> {
            List<Map<?, ?>> l = null;
            String por = "", quien = "";
            for (String[] s : PRUEBAS.isEmpty() ? new String[][]{{"adsb.lol", "https://api.adsb.lol/v2/lat/%s/lon/%s/dist/%d"}, {"adsb.fi", "https://opendata.adsb.fi/api/v3/lat/%s/lon/%s/dist/%d"}} : new String[][]{{"adsb.lol", PRUEBAS + "/v2/lat/%s/lon/%s/dist/%d"}, {"adsb.fi", PRUEBAS + "/fi/lat/%s/lon/%s/dist/%d"}}) {
                try {
                    l = lista(bajar(String.format(Locale.ROOT, s[1], String.format(Locale.ROOT, "%.2f", z[0]), String.format(Locale.ROOT, "%.2f", z[1]), (int) z[2])));
                    quien = s[0];
                    break;
                } catch (Exception e) { por = OndaCorta.porque(e); if (primera) System.err.println("[Aviones] " + s[0] + ": " + e); }
            }
            List<Map<?, ?>> r = l;
            String p = por, q = quien;
            SwingUtilities.invokeLater(() -> {
                pidiendo = false;
                if (v != vez) return;
                if (r == null) { mal++; fallo = "No llegan los aviones por internet (" + p + ")"; }
                else { mal = 0; fallo = ""; deQuien = q; cuando = System.currentTimeMillis(); for (Map<?, ?> m : r) poner(m, cuando); }
                alCambiar.run();
            });
        }, "Aviones");
        t.setDaemon(true);
        t.start();
    }
    private static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(6)).build();
    static final String AGENTE = "Bitacora26/" + LibroGuardiaUI.VERSION_APP + " (https://bitacora26.es)";
    /** Va comprimido: se gastan muchos menos datos. */
    static String bajar(String url) throws Exception {
        HttpResponse<InputStream> r = HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(12)).header("User-Agent", AGENTE).header("Accept-Encoding", "gzip").build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream de = r.body(); InputStream is = r.headers().firstValue("Content-Encoding").orElse("").contains("gzip") ? new java.util.zip.GZIPInputStream(de) : de) {
            byte[] b = is.readNBytes(30_000_000);
            if (r.statusCode() != 200) throw new Contesta(r.statusCode(), new String(b, 0, Math.min(200, b.length), StandardCharsets.UTF_8));
            return new String(b, StandardCharsets.UTF_8);
        }
    }
    /** Contesta, pero que no. */
    static final class Contesta extends IOException { final int codigo; Contesta(int c, String t) { super("contesta " + c); codigo = c; } }
    private static List<Map<?, ?>> lista(String json) throws IOException {
        if (!(Satelites.leeJson(json) instanceof Map<?, ?> m)) throw new IOException("no se entiende");
        if (!((m.get("ac") != null ? m.get("ac") : m.get("aircraft")) instanceof List<?> l)) { if (m.containsKey("msg") || m.containsKey("total")) return List.of(); throw new IOException("no se entiende"); }      // no hay ninguno
        List<Map<?, ?>> r = new ArrayList<>();
        for (Object o : l) if (o instanceof Map<?, ?> a) r.add(a);
        return r;
    }

    static String txt(Map<?, ?> m, String k) { return m.get(k) instanceof String s ? s.trim() : ""; }
    static double num(Map<?, ?> m, String k) { return m.get(k) instanceof Number n ? n.doubleValue() : Double.NaN; }
    private void poner(Map<?, ?> m, long ya) {
        String h = txt(m, "hex");
        boolean raro = h.startsWith("~");      // un número que se ha inventado una estación de tierra
        if (raro) h = h.substring(1);
        if (!h.matches("[0-9a-fA-F]{6}")) return;
        double la = num(m, "lat"), lo = num(m, "lon"), hace = Math.max(0, num(m, "seen_pos"));
        if (Double.isNaN(la) || Double.isNaN(lo) || Double.isNaN(hace) || hace > 60) return;
        Avion a = aviones.computeIfAbsent(Integer.parseInt(h, 16) + (raro ? 1 << 24 : 0), Avion::new);
        if (!txt(m, "flight").isEmpty()) a.vuelo = txt(m, "flight");
        if (!txt(m, "r").isEmpty()) a.matricula = txt(m, "r");
        if (!txt(m, "t").isEmpty()) a.tipo = txt(m, "t");
        if (!txt(m, "desc").isEmpty()) a.modelo = txt(m, "desc");
        if (txt(m, "year").matches("(19|20)\\d\\d")) a.fabricado = txt(m, "year");
        a.squawk = txt(m, "squawk");
        a.categoria = txt(m, "category");
        a.emergencia = switch (txt(m, "emergency")) { case "general" -> Avion.EMERGENCIAS[1]; case "lifeguard" -> Avion.EMERGENCIAS[2]; case "minfuel" -> Avion.EMERGENCIAS[3]; case "nordo" -> Avion.EMERGENCIAS[4]; case "unlawful" -> Avion.EMERGENCIAS[5]; case "downed" -> Avion.EMERGENCIAS[6]; default -> ""; };
        a.suelo = "ground".equals(m.get("alt_baro"));
        double al = Double.isNaN(num(m, "alt_baro")) ? num(m, "alt_geom") : num(m, "alt_baro"), v = num(m, "gs"), r = num(m, "track"), s = Double.isNaN(num(m, "baro_rate")) ? num(m, "geom_rate") : num(m, "baro_rate");
        a.altura = a.suelo ? 0 : Double.isNaN(al) ? Avion.NO_SE : (int) Math.round(al);
        a.velocidad = v;
        if (Double.isNaN(r)) r = num(m, "true_heading");
        if (!Double.isNaN(r)) a.rumbo = (r % 360 + 360) % 360;
        a.sube = Double.isNaN(s) || a.suelo ? Avion.NO_SE : (int) Math.round(s);
        a.militar = !Double.isNaN(num(m, "dbFlags")) && ((int) num(m, "dbFlags") & 1) != 0;
        if (!Double.isNaN(num(m, "rssi"))) a.senal = num(m, "rssi");
        a.visto = ya;
        long ms = ya - Math.round(hace * 1000);
        if (ms > a.vistoPos) a.enSitio(la, lo, ms);
    }
}
