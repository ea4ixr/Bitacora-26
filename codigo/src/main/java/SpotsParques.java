// 2.49: POTA (parques) y SOTA (cimas) en la ventana Cluster (idea aprobada por Javier, 25-dic-2026).
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.regex.*;

/**
 * Los avisos salen de las listas públicas de cada programa (las mismas que se ven en pota.app y en sotawatch), sin cuenta y sin pasar por
 * ningún servidor nuestro. Son servicios de voluntarios: solo se preguntan con la ventana Cluster abierta y, como mucho, una vez por minuto.
 */
final class SpotsParques {
    static final List<ClustersDX.Fuente> FUENTES = List.of(
            new ClustersDX.Fuente("POTA", "POTA", "pota.app", 443, false, true),
            new ClustersDX.Fuente("SOTA", "SOTA", "sota.org.uk", 443, false, true));
    static boolean es(String id) { return id.equals("POTA") || id.equals("SOTA"); }

    private static final int CADA_MS = 60_000;
    /** Solo para las pruebas: otra dirección en vez de las de verdad. */
    private static final String PRUEBAS = System.getProperty("b26.parques", "");
    private static String url(String que) {
        return switch (que) {
            case "POTA" -> PRUEBAS.isEmpty() ? "https://api.pota.app/spot/activator" : PRUEBAS + "/pota";
            case "CIMA" -> PRUEBAS.isEmpty() ? "https://api-db2.sota.org.uk/api/summits/" : PRUEBAS + "/cima/";
            case "SOTA" -> PRUEBAS.isEmpty() ? "https://api-db2.sota.org.uk/api/spots/-1/all/all" : PRUEBAS + "/sota";
            default -> PRUEBAS.isEmpty() ? "https://api-db2.sota.org.uk/api/spots/epoch" : PRUEBAS + "/sota_epoch";      // cambia cuando hay avisos nuevos
        };
    }

    private final ClustersDX.Oyente oyente;
    private final Runnable alCambiar;
    private final Map<String, List<ClustersDX.Aviso>> avisos = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, Long> pedido = new HashMap<>();
    private String marcaSota = "";
    private volatile Thread hilo;
    private HttpClient web;

    SpotsParques(ClustersDX.Oyente oyente, Runnable alCambiar) { this.oyente = oyente; this.alCambiar = alCambiar; }

    List<ClustersDX.Aviso> avisos() {
        List<ClustersDX.Aviso> l = new ArrayList<>();
        for (ClustersDX.Fuente f : FUENTES) if (ClustersDX.activa(f)) l.addAll(avisos.getOrDefault(f.id(), List.of()));
        return l;
    }

    /** Al abrir la ventana Cluster (o al elegir otros clústeres). */
    synchronized void arrancar() {
        if (hilo != null) { hilo.interrupt(); return; }
        Thread t = new Thread(() -> {
            while (hilo == Thread.currentThread()) {
                long falta = CADA_MS;
                for (ClustersDX.Fuente f : FUENTES) {
                    if (hilo != Thread.currentThread()) return;
                    if (!ClustersDX.activa(f)) continue;
                    long van = System.currentTimeMillis() - pedido.getOrDefault(f.id(), 0L);
                    if (van >= CADA_MS) { pedir(f.id()); van = 0; }
                    falta = Math.min(falta, CADA_MS - van);
                }
                try { Thread.sleep(Math.max(1000, falta)); } catch (InterruptedException otraVez) { /* han cambiado los clústeres elegidos, o se ha cerrado */ }
            }
        }, "ParquesYCimas");
        t.setDaemon(true);
        hilo = t;
        t.start();
    }
    synchronized void parar() {
        Thread t = hilo;
        hilo = null;
        if (t != null) t.interrupt();
    }

    /** 2.64: el locator de una cima («HB/BE-123»): el aviso no lo trae. «» si no se sabe. Fuera del hilo de la ventana. */
    static String locatorDeCima(String ref) {
        if (!ref.matches("[A-Z0-9]{1,4}/[A-Z0-9]{2}-[0-9]{3}")) return "";
        String g = CIMAS.get(ref);
        if (g != null) return g;
        try {
            String o = new SpotsParques(null, null).leerDe(url("CIMA") + ref);
            double la = numero(o, "latitude"), lo = numero(o, "longitude");
            g = campo(o, "locator");
            if (!g.matches("(?i)[A-R]{2}[0-9]{2}[A-X]{2}")) g = Double.isNaN(la) || Double.isNaN(lo) || Math.abs(la) >= 90 || Math.abs(lo) >= 180 ? "" : LibroGuardiaUI.latLonAGrid(la, lo);
            CIMAS.put(ref, g.toUpperCase(Locale.ROOT));
            return CIMAS.get(ref);
        } catch (Exception e) { return ""; }
    }
    private static final Map<String, String> CIMAS = new java.util.concurrent.ConcurrentHashMap<>();

    private String leer(String que) throws Exception { return leerDe(url(que)); }
    private String leerDe(String donde) throws Exception {
        if (web == null) web = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(12)).build();
        HttpResponse<String> r = web.send(HttpRequest.newBuilder(URI.create(donde)).timeout(Duration.ofSeconds(25)).header("Accept", "application/json")
                .header("User-Agent", "Bitacora26/" + LibroGuardiaUI.VERSION_APP + " (+https://bitacora26.es)").build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (r.statusCode() != 200) throw new java.io.IOException("contesta " + r.statusCode());
        return r.body();
    }

    private void pedir(String id) {
        pedido.put(id, System.currentTimeMillis());
        try {
            if (id.equals("SOTA")) {
                String marca = "";
                try { marca = leer("marca").trim(); } catch (java.io.IOException noHay) { /* sin ella se piden los avisos, y ya está */ }
                if (!marca.isEmpty() && marca.length() < 200 && marca.equals(marcaSota) && avisos.containsKey(id)) { oyente.estado(id, true, "sin avisos nuevos"); return; }
                List<ClustersDX.Aviso> l = deSota(leer(id));
                avisos.put(id, l);
                marcaSota = marca;
                oyente.estado(id, true, l.size() + " cimas en la última hora");
            } else {
                List<ClustersDX.Aviso> l = dePota(leer(id));
                avisos.put(id, l);
                oyente.estado(id, true, l.size() + " parques en el aire");
            }
            alCambiar.run();
        } catch (InterruptedException cerrada) { pedido.remove(id); Thread.currentThread().interrupt(); }
        catch (Exception e) {
            oyente.estado(id, false, "sin conexión (" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()) + ") · se vuelve a probar en un minuto");
        }
    }

    // ------------------------------------------------------------------ leer cada lista
    private static final Pattern OBJETO = Pattern.compile("\\{[^{}]*\\}");
    private static String campo(String o, String k) { return LibroGuardiaUI.campoJson(o, k).replaceAll("\\s+", " ").trim(); }
    /** Un número con o sin decimales, venga entre comillas o no; NaN = no está. */
    private static double numero(String o, String k) {
        Matcher m = Pattern.compile("\"" + k + "\"\\s*:\\s*\"?\\s*(-?\\d+(?:[.,]\\d+)?)").matcher(o);
        return m.find() ? Double.parseDouble(m.group(1).replace(',', '.')) : Double.NaN;
    }
    private static long hora(String t) {
        try { return OffsetDateTime.parse(t).toInstant().toEpochMilli(); } catch (Exception sinZona) {
            try { return LocalDateTime.parse(t).toInstant(ZoneOffset.UTC).toEpochMilli(); } catch (Exception e) { return 0; }
        }
    }

    static List<ClustersDX.Aviso> dePota(String json) {
        List<ClustersDX.Aviso> l = new ArrayList<>();
        for (Matcher m = OBJETO.matcher(json); m.find(); ) {
            String o = m.group();
            String nombre = campo(o, "name").isEmpty() ? campo(o, "parkName") : campo(o, "name");
            nuevo(l, campo(o, "activator"), numero(o, "frequency") * 1000, campo(o, "mode"), campo(o, "comments"), campo(o, "spotter"), "POTA", hora(campo(o, "spotTime")), campo(o, "reference"), nombre,
                    campo(o, "grid6").isEmpty() ? campo(o, "grid4") : campo(o, "grid6"));
        }
        return limpiar(l);
    }
    static List<ClustersDX.Aviso> deSota(String json) {
        List<ClustersDX.Aviso> l = new ArrayList<>();
        for (Matcher m = OBJETO.matcher(json); m.find(); ) {
            String o = m.group(), ref = campo(o, "summitCode"), as = campo(o, "associationCode");
            if (!ref.contains("/") && !as.isEmpty()) ref = as + "/" + ref;      // hay listas que lo dan en dos trozos
            nuevo(l, campo(o, "activatorCallsign"), numero(o, "frequency") * 1_000_000, campo(o, "mode"), campo(o, "comments"), campo(o, "callsign"), "SOTA", hora(campo(o, "timeStamp")), ref,
                    campo(o, "summitName").isEmpty() ? campo(o, "summitDetails") : campo(o, "summitName"), "");
        }
        return limpiar(l);
    }

    private static void nuevo(List<ClustersDX.Aviso> l, String dx, double hz, String modo, String comentario, String avisa, String fuente, long ms, String ref, String lugar, String grid) {
        dx = dx.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9/]", "");
        if (dx.length() < 3 || ref.isEmpty() || ms <= 0) return;
        long f = Double.isNaN(hz) || hz < 100_000 ? 0 : Math.round(hz / 10) * 10;
        String banda = ClustersDX.banda(f);
        String[] pais = LibroGuardiaUI.paisDeIndicativo(dx, banda);
        String entidad = pais == null ? "" : pais[1];
        l.add(new ClustersDX.Aviso(ms, f, dx, modo(modo, f, comentario), comentario, avisa.toUpperCase(Locale.ROOT), fuente, pais == null ? "" : pais[0], entidad, ClustersDX.continente(entidad), banda,
                ref.toUpperCase(Locale.ROOT), lugar, grid.matches("(?i)[A-R]{2}[0-9]{2}([A-X]{2})?") ? grid.toUpperCase(Locale.ROOT) : ""));
    }

    private static String modo(String m, long hz, String comentario) {
        m = m.toUpperCase(Locale.ROOT).trim();
        return switch (m) {
            case "SSB", "USB", "LSB", "PHONE" -> "SSB";
            case "CW", "FT8", "FT4", "RTTY", "FM", "AM" -> m;
            case "", "OTHER", "DATA", "DIGITAL" -> ClustersDX.modo(hz, comentario);
            default -> "Otros digitales";      // PSK31, JS8, DV…
        };
    }

    private static final Pattern QRT = Pattern.compile("(?i)\\bqrt\\b");
    /** De cada estación en cada banda, lo último; y si lo último es que ha acabado (QRT), nada. */
    private static List<ClustersDX.Aviso> limpiar(List<ClustersDX.Aviso> l) {
        l.sort((x, y) -> Long.compare(y.ms(), x.ms()));
        Map<String, ClustersDX.Aviso> uno = new LinkedHashMap<>();
        Map<String, Long> acaba = new HashMap<>();
        for (ClustersDX.Aviso a : l) if (QRT.matcher(a.comentario()).find()) acaba.merge(a.dx() + "|" + a.ref(), a.ms(), Math::max);
        for (ClustersDX.Aviso a : l) if (a.hz() > 0 && a.ms() > acaba.getOrDefault(a.dx() + "|" + a.ref(), 0L)) uno.putIfAbsent(a.dx() + "|" + a.banda(), a);
        return new ArrayList<>(uno.values());
    }
}
