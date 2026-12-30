import java.io.File;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/**
 * 2.67: los satélites de radioaficionado: por dónde van, en qué frecuencias trabajan y quién los está oyendo.
 * Los datos son públicos y cada ordenador los baja de quien los hace, sin pasar por ningún servidor nuestro:
 * - Órbitas (dos veces al día) y quién se oye: AMSAT.
 * - Frecuencias: SatNOGS DB, con licencia CC BY-SA 4.0: hay que nombrarla donde se enseñen.
 * Lo último que se ha bajado se guarda en Documentos\Libro de Guardia\satelites, para cuando no hay internet.
 */
final class Satelites {
    /** Una pareja de frecuencias de un satélite, en Hz. Los de una sola frecuencia tienen «hasta» igual que «desde». Sin subida (0): solo se escucha. */
    record Canal(int norad, long subeDe, long subeA, long bajaDe, long bajaA, boolean alReves, boolean fm, double tono, String nota) {
        boolean soloEscuchar() { return subeDe <= 0; }
        /** Un trozo de banda, para banda lateral y CW: cada uno se pone donde haya hueco. */
        boolean ancho() { return bajaA - bajaDe >= 3000; }
        long centro() { return (bajaDe + bajaA) / 2; }
        /** Por dónde hay que subir para bajar en «baja» (las dos, como las ve el satélite). */
        long subidaDe(long baja) {
            if (soloEscuchar()) return 0;
            if (!ancho()) return (subeDe + subeA) / 2;
            return alReves ? subeA - (baja - bajaDe) : subeDe + (baja - bajaDe);
        }
        String modoBaja() { return fm ? "FM" : "USB"; }
        String modoSube() { return fm ? "FM" : alReves ? "LSB" : "USB"; }      // si da la vuelta a la banda, también al modo
    }

    record Satelite(int norad, String nombre, Orbita orbita, List<Canal> canales) {
        boolean fm() { return canales.stream().anyMatch(Canal::fm); }
        boolean lateral() { return canales.stream().anyMatch(c -> !c.fm()); }
    }

    private static final String ORBITAS = "https://orbdata.amsat.org/gpdata/AMSAT-GeneralPerturbations.json",
            FRECUENCIAS = "https://db.satnogs.org/api/transmitters/?format=json&status=active&type=", OIDOS = "https://status.amsat.org/api/v1/summary.php?hours=24";
    /** Solo para las pruebas: otra dirección en vez de las de verdad. */
    private static final String PRUEBAS = System.getProperty("b26.satelites", "");
    private static final long HORA = 3600_000L, CADA_ORBITAS = 12 * HORA, CADA_FRECUENCIAS = 7 * 24 * HORA, CADA_OIDOS = 15 * 60_000L;
    /** Con datos de hace más de un mes no se sabe bien por dónde va: no se enseña. */
    private static final long VIEJA = 30 * 24 * HORA;

    /** Las frecuencias que van con el programa, por si no hay internet la primera vez (SatNOGS DB, diciembre de 2026). */
    private static final Canal[] DE_CASA = {
            fm(27607, 145_850_000, 436_795_000, 67), fm(25544, 145_990_000, 437_800_000, 67), fm(61781, 145_850_000, 435_400_000, 67),
            banda(44909, 145_935_000, 145_995_000, 435_610_000, 435_670_000, true), banda(7530, 432_125_000, 432_175_000, 145_925_000, 145_975_000, true),
            banda(7530, 145_850_000, 145_950_000, 29_400_000, 29_500_000, false), banda(43803, 435_100_000, 435_120_000, 145_855_000, 145_875_000, true),
            banda(39444, 435_130_000, 435_150_000, 145_950_000, 145_970_000, true), banda(24278, 145_900_000, 146_000_000, 435_800_000, 435_900_000, true),
            banda(44881, 435_270_000, 435_290_000, 145_915_000, 145_935_000, true), fm(43017, 435_250_000, 145_960_000, 67), fm(43678, 437_500_000, 145_900_000, 0),
            fm(40931, 145_880_000, 435_880_000, 88.5), fm(22825, 145_850_000, 436_795_000, 0), fm(101101, 145_925_000, 436_888_000, 0), fm(67291, 145_920_000, 436_950_000, 67)};
    /** La Estación Espacial también habla y manda imágenes aquí, y eso no sale en las listas de repetidores. */
    private static final Canal ISS_ESCUCHAR = new Canal(25544, 0, 0, 145_800_000, 145_800_000, false, true, 0, "voz de los astronautas e imágenes (SSTV)");
    private static Canal fm(int n, long sube, long baja, double tono) { return new Canal(n, sube, sube, baja, baja, false, true, tono, ""); }
    private static Canal banda(int n, long s1, long s2, long b1, long b2, boolean alReves) { return new Canal(n, s1, s2, b1, b2, alReves, false, 0, ""); }

    private volatile List<Satelite> lista = List.of();
    private volatile Map<String, Integer> oidos = Map.of();
    private volatile long oidosMs = 0;
    private volatile String fallo = "";
    private volatile boolean bajando = false;
    private long intento = 0;

    List<Satelite> lista() { return lista; }
    boolean bajando() { return bajando; }
    /** «» = todo bien. */
    String fallo() { return fallo; }
    /** Cuántos avisos de que se oye hay en las últimas 24 horas; -1 = no se sabe. */
    int oidos(Satelite s) { return oidosMs == 0 ? -1 : oidos.getOrDefault(clave(s.nombre()), 0); }
    /** De cuándo son las órbitas que se están usando: cuándo se bajaron. 0 = no hay. */
    long orbitasDe() { File f = fichero("orbitas.json"); return f.isFile() ? f.lastModified() : 0; }

    static File carpeta() {
        File d = new File(System.getProperty("user.home"), "Documents" + File.separator + CarpetaDatos.NOMBRE + File.separator + "satelites");
        if (!d.exists()) d.mkdirs();
        return d;
    }
    private static File fichero(String n) { return new File(carpeta(), n); }

    // ------------------------------------------------------------------ bajar
    /** Lee lo guardado y, si le toca, baja lo nuevo. En un hilo aparte: «alCambiar» se llama desde ese hilo cada vez que hay algo que enseñar. */
    void ponerAlDia(boolean yaMismo, Runnable alCambiar) {
        synchronized (this) {
            if (bajando) return;
            if (!yaMismo && System.currentTimeMillis() - intento < 60_000) return;      // si algo falla, no se insiste
            intento = System.currentTimeMillis();
            bajando = true;
        }
        Thread t = new Thread(() -> {
            try {
                if (lista.isEmpty()) { leerGuardado(); alCambiar.run(); }
                List<String> mal = new ArrayList<>();
                boolean nuevas = false;
                if (vieja("orbitas.json", CADA_ORBITAS)) try { bajar(ORBITAS, "orbitas", "orbitas.json", "[");  nuevas = true; } catch (Exception e) { mal.add("las órbitas (" + porque(e) + ")"); }
                if (vieja("frecuencias.json", CADA_FRECUENCIAS)) try {
                    bajar(FRECUENCIAS + "Transponder", "transponder", "frecuencias.json", "[");
                    bajar(FRECUENCIAS + "Transceiver", "transceiver", "frecuencias2.json", "[");
                    nuevas = true;
                } catch (Exception e) { mal.add("las frecuencias (" + porque(e) + ")"); }
                if (nuevas) { leerGuardado(); alCambiar.run(); }
                if (System.currentTimeMillis() - oidosMs > CADA_OIDOS) try { bajar(OIDOS, "oidos", "oidos.json", "{"); leerOidos(); } catch (Exception e) { mal.add("quién se oye (" + porque(e) + ")"); }
                fallo = mal.isEmpty() ? "" : mal.stream().allMatch(x -> x.endsWith("(sin conexión)")) ? "Sin internet: no se han podido bajar los datos" : "No se han podido bajar " + String.join(" ni ", mal);
            } catch (RuntimeException e) {
                fallo = "Los datos de los satélites no se entienden: " + e.getMessage();
            } finally {
                bajando = false;
                alCambiar.run();
            }
        }, "Satelites");
        t.setDaemon(true);
        t.start();
    }

    private static String porque(Exception e) { return e instanceof java.net.ConnectException || e instanceof java.net.UnknownHostException || e.getMessage() == null ? "sin conexión" : e.getMessage(); }
    private static boolean vieja(String n, long cada) { File f = fichero(n); return !f.isFile() || System.currentTimeMillis() - f.lastModified() > cada; }

    private static void bajar(String url, String prueba, String nombre, String empieza) throws Exception {
        try (HttpClient c = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(12)).build()) {
            HttpResponse<String> r = c.send(HttpRequest.newBuilder(URI.create(PRUEBAS.isEmpty() ? url : PRUEBAS + "/" + prueba)).timeout(Duration.ofSeconds(40)).header("Accept", "application/json")
                    .header("User-Agent", "Bitacora26/" + LibroGuardiaUI.VERSION_APP + " (+https://bitacora26.es)").build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (r.statusCode() != 200) throw new java.io.IOException("contesta " + r.statusCode());
            String t = r.body().trim();
            if (!t.startsWith(empieza) || t.length() < 60) throw new java.io.IOException("ha llegado otra cosa");
            leeJson(t);      // si está a medias o estropeado, no se guarda encima del bueno
            File d = fichero(nombre), tmp = fichero(nombre + ".bajando");
            Files.writeString(tmp.toPath(), t, StandardCharsets.UTF_8);
            Files.move(tmp.toPath(), d.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    // ------------------------------------------------------------------ entenderlo
    private void leerGuardado() {
        Map<Integer, List<Canal>> can = new LinkedHashMap<>();
        for (String n : new String[]{"frecuencias.json", "frecuencias2.json"}) try {
            if (fichero(n).isFile()) for (Canal c : canales(Files.readString(fichero(n).toPath(), StandardCharsets.UTF_8))) can.computeIfAbsent(c.norad(), k -> new ArrayList<>()).add(c);
        } catch (Exception e) { System.err.println("[Satélites] " + n + ": " + e); }
        if (can.isEmpty()) for (Canal c : DE_CASA) can.computeIfAbsent(c.norad(), k -> new ArrayList<>()).add(c);
        if (can.containsKey(25544)) can.get(25544).add(ISS_ESCUCHAR);
        try {
            if (fichero("orbitas.json").isFile()) lista = satelites(Files.readString(fichero("orbitas.json").toPath(), StandardCharsets.UTF_8), can, System.currentTimeMillis());
        } catch (Exception e) { System.err.println("[Satélites] orbitas.json: " + e); }
        if (oidosMs == 0 && fichero("oidos.json").isFile() && !vieja("oidos.json", 6 * HORA)) try { leerOidos(); oidosMs = fichero("oidos.json").lastModified(); } catch (Exception e) { oidosMs = 0; }
    }

    /** Los que tienen frecuencias que sirven para hablar y una órbita medida hace poco, por orden de nombre. */
    static List<Satelite> satelites(String json, Map<Integer, List<Canal>> canales, long ahora) {
        List<Satelite> l = new ArrayList<>();
        Set<Integer> ya = new HashSet<>();
        for (Object o : (List<?>) leeJson(json)) {
            if (!(o instanceof Map<?, ?> m) || numero(m, "NORAD_CAT_ID") <= 0) continue;
            int n = numero(m, "NORAD_CAT_ID");
            List<Canal> c = canales.get(n);
            String nombre = txt(m, "AMSAT_NAME").isEmpty() ? txt(m, "OBJECT_NAME") : txt(m, "AMSAT_NAME");
            if (c == null || nombre.isEmpty() || !ya.add(n)) continue;
            try {
                LocalDateTime t = LocalDateTime.parse(txt(m, "EPOCH").replace("Z", ""));
                double ms = t.toEpochSecond(ZoneOffset.UTC) * 1000.0 + t.getNano() / 1e6;
                if (Math.abs(ahora - ms) > VIEJA) continue;
                l.add(new Satelite(n, bonito(nombre), new Orbita(ms, num(m, "MEAN_MOTION"), num(m, "ECCENTRICITY"), num(m, "INCLINATION"), num(m, "RA_OF_ASC_NODE"), num(m, "ARG_OF_PERICENTER"),
                        num(m, "MEAN_ANOMALY"), num(m, "BSTAR")), List.copyOf(c)));
            } catch (Exception sinDatos) { ya.remove(n); }      // los hay sin datos, y alguno de órbita alta
        }
        l.sort(Comparator.comparing(Satelite::nombre));
        return l;
    }

    /** «AO-07» → «AO-7», que es como lo llama todo el mundo. */
    static String bonito(String n) { return n.trim().replaceFirst("^([A-Z]{2,})-0+(\\d)", "$1-$2"); }
    /** Para juntar los nombres de las dos listas: «AO-7_[V/a]», «AO-07»… */
    static String clave(String n) { return bonito(n.toUpperCase(Locale.ROOT).replaceFirst("[_ ]?\\[.*$", "")).replaceAll("[^A-Z0-9]", ""); }

    /** De la lista de frecuencias, las que sirven para hablar: FM y banda lateral, y en bandas de radioaficionado que se pueden usar con una emisora normal. */
    static List<Canal> canales(String json) {
        List<Canal> l = new ArrayList<>();
        for (Object o : (List<?>) leeJson(json)) {
            if (!(o instanceof Map<?, ?> m) || Boolean.FALSE.equals(m.get("alive")) ) continue;
            int n = numero(m, "norad_cat_id");
            long s1 = hz(m, "uplink_low"), s2 = hz(m, "uplink_high"), b1 = hz(m, "downlink_low"), b2 = hz(m, "downlink_high");
            if (n <= 0 || !sirve(s1) || !sirve(b1)) continue;
            if (s2 < s1) s2 = s1;
            if (b2 < b1) b2 = b1;
            String d = txt(m, "description"), modo = txt(m, "mode").toUpperCase(Locale.ROOT), junto = (d + " " + modo).toUpperCase(Locale.ROOT);
            if (num(m, "baud") > 0 || junto.matches("(?s).*(APRS|AFSK|PACKET|DIGIPEAT|TELEMETR|TELECOMMAND|LORA|GMSK|BPSK|GFSK|FSK|DSTAR|D-STAR|DMR|C4FM|M17|FREEDV|CODEC|SSTV|DATV|DVB|BBS).*")) continue;
            boolean fm = modo.matches("(N?FMN?|FM-N)"), ancho = b2 - b1 >= 3000 && s2 - s1 >= 3000;
            if (!fm && !(ancho && (modo.matches("USB|LSB|SSB|CW|LINEAR|") || junto.contains("LINEAR")))) continue;
            if (fm && ancho) continue;
            java.util.regex.Matcher t = java.util.regex.Pattern.compile("(?i)(?:CTCSS|PL|TONE|TONO)\\D{0,6}(\\d{2,3}(?:\\.\\d)?)|(\\d{2,3}\\.\\d)\\s*(?:HZ)?\\s*(?:CTCSS|PL|TONE)").matcher(d);
            double tono = t.find() ? Double.parseDouble(t.group(1) != null ? t.group(1) : t.group(2)) : 0;
            Canal c = new Canal(n, s1, s2, b1, b2, Boolean.TRUE.equals(m.get("invert")), fm, fm ? subtono(tono) : 0, "");
            if (l.stream().noneMatch(x -> x.norad() == n && x.bajaDe() == c.bajaDe() && x.subeDe() == c.subeDe())) l.add(c);
        }
        return l;
    }
    private static boolean sirve(long hz) { return hz >= 28_000_000 && hz <= 29_700_000 || hz >= 50_000_000 && hz <= 54_000_000 || hz >= 144_000_000 && hz <= 148_000_000 || hz >= 420_000_000 && hz <= 450_000_000; }
    /** El de la lista de subtonos que más se le parece («67» → 67,0); 0 = ninguno. */
    static double subtono(double hz) { for (int c : YaesuTodoModo.CTCSS) if (Math.abs(c / 10.0 - hz) < 0.35) return c / 10.0; return 0; }

    private void leerOidos() throws Exception {
        oidos = oidos(Files.readString(fichero("oidos.json").toPath(), StandardCharsets.UTF_8));
        oidosMs = System.currentTimeMillis();
    }
    static Map<String, Integer> oidos(String json) {
        Map<String, Integer> r = new HashMap<>();
        Object d = leeJson(json) instanceof Map<?, ?> m ? m.get("data") : null;
        if (!(d instanceof List<?> l)) throw new IllegalArgumentException("la lista de quién se oye ha cambiado");
        for (Object o : l) if (o instanceof Map<?, ?> m && txt(m, "report").equalsIgnoreCase("Heard")) r.merge(clave(txt(m, "name").isEmpty() ? txt(m, "satellite_display_name") : txt(m, "name")), (int) num(m, "report_count"), Integer::sum);
        return r;
    }

    private static String txt(Map<?, ?> m, String k) { Object o = m.get(k); return o == null ? "" : o.toString().trim(); }
    private static double num(Map<?, ?> m, String k) {
        Object o = m.get(k);
        if (o instanceof Double d) return d;
        if (o == null && !k.equals(k.toUpperCase(Locale.ROOT))) return 0;      // en las frecuencias y los avisos, lo que no viene es 0; en una órbita no puede faltar nada
        if (o == null) throw new IllegalArgumentException("falta " + k);
        return Double.parseDouble(o.toString().trim());
    }
    /** El número de catálogo, venga como número o como texto; 0 = no viene. */
    private static int numero(Map<?, ?> m, String k) { try { return (int) Double.parseDouble(txt(m, k)); } catch (NumberFormatException e) { return 0; } }
    private static long hz(Map<?, ?> m, String k) { return Math.round(num(m, k)); }

    /** Lector de JSON: objetos (Map), listas (List), textos, números (Double), true, false y null. */
    static Object leeJson(String s) {
        int[] i = {0};
        Object o = valor(s, i, 0);
        salta(s, i);
        if (i[0] < s.length()) throw new IllegalArgumentException("sobra algo en la posición " + i[0]);
        return o;
    }
    private static void salta(String s, int[] i) { while (i[0] < s.length() && Character.isWhitespace(s.charAt(i[0]))) i[0]++; }
    private static char ve(String s, int[] i) { salta(s, i); if (i[0] >= s.length()) throw new IllegalArgumentException("está cortado"); return s.charAt(i[0]); }
    private static Object valor(String s, int[] i, int hondo) {
        if (hondo > 60) throw new IllegalArgumentException("demasiado hondo");
        char c = ve(s, i);
        if (c == '{') {
            Map<String, Object> m = new LinkedHashMap<>();
            i[0]++;
            if (ve(s, i) == '}') { i[0]++; return m; }
            while (true) {
                if (ve(s, i) != '"') throw new IllegalArgumentException("se esperaba un nombre en la posición " + i[0]);
                String k = texto(s, i);
                if (ve(s, i) != ':') throw new IllegalArgumentException("faltan los dos puntos en la posición " + i[0]);
                i[0]++;
                m.put(k, valor(s, i, hondo + 1));
                char f = ve(s, i);
                i[0]++;
                if (f == '}') return m;
                if (f != ',') throw new IllegalArgumentException("falta una coma en la posición " + (i[0] - 1));
            }
        }
        if (c == '[') {
            List<Object> l = new ArrayList<>();
            i[0]++;
            if (ve(s, i) == ']') { i[0]++; return l; }
            while (true) {
                l.add(valor(s, i, hondo + 1));
                char f = ve(s, i);
                i[0]++;
                if (f == ']') return l;
                if (f != ',') throw new IllegalArgumentException("falta una coma en la posición " + (i[0] - 1));
            }
        }
        if (c == '"') return texto(s, i);
        int a = i[0];
        while (i[0] < s.length() && ",]} \t\r\n".indexOf(s.charAt(i[0])) < 0) i[0]++;
        String t = s.substring(a, i[0]);
        return switch (t) {
            case "true" -> Boolean.TRUE;
            case "false" -> Boolean.FALSE;
            case "null" -> null;
            default -> { try { yield Double.valueOf(t); } catch (NumberFormatException e) { throw new IllegalArgumentException("no se entiende «" + (t.length() > 20 ? t.substring(0, 20) : t) + "»"); } }
        };
    }
    private static String texto(String s, int[] i) {
        StringBuilder b = new StringBuilder();
        for (i[0]++; i[0] < s.length(); i[0]++) {
            char c = s.charAt(i[0]);
            if (c == '"') { i[0]++; return b.toString(); }
            if (c != '\\') { b.append(c); continue; }
            if (++i[0] >= s.length()) break;
            char e = s.charAt(i[0]);
            switch (e) {
                case 'n' -> b.append('\n');
                case 't' -> b.append('\t');
                case 'r' -> b.append('\r');
                case 'b', 'f' -> { }
                case 'u' -> {
                    if (i[0] + 4 >= s.length()) throw new IllegalArgumentException("está cortado");
                    b.append((char) Integer.parseInt(s.substring(i[0] + 1, i[0] + 5), 16));
                    i[0] += 4;
                }
                default -> b.append(e);
            }
        }
        throw new IllegalArgumentException("está cortado");
    }
}
