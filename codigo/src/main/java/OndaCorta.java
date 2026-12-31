import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.regex.*;

/**
 * 2.75: quién emite en onda corta y media, a qué hora, en qué idioma y hacia dónde. Sale de la lista EiBi, de Eike Bierwirth (eibispace.de), que
 * se puede usar y repartir libremente. Cambia dos veces al año, con la hora de verano y la de invierno.
 */
final class OndaCorta {
    /** «de» y «a», en minutos del día (UTC). «sabido»: false = emite a ratos o de prueba. */
    record Emision(double khz, int de, int a, String dias, String itu, String nombre, String idioma, String hacia, int persiste, LocalDate desde, LocalDate hasta) {
        String pais() { return codigo("P", itu); }
        String iso() { return ISO.getOrDefault(itu, ""); }
        String enQue() {
            StringJoiner j = new StringJoiner(", ");
            for (String i : idioma.split(",")) if (!i.isBlank()) j.add(codigo("I", i.trim()));
            return j.toString();
        }
        String aDonde() { String z = CODIGOS.get("Z;" + hacia); return z != null ? z : hacia.isEmpty() ? "" : codigo("P", hacia); }
    }

    private static final Map<String, String> CODIGOS = new HashMap<>(), ISO = new HashMap<>();
    static {
        try (InputStream is = OndaCorta.class.getResourceAsStream("/radio_codigos.txt")) {
            for (String l : new String(is.readAllBytes(), StandardCharsets.UTF_8).split("\r?\n")) {      // 2.76: en Windows cada línea acaba en dos letras; sobraba una y «Español» no salía el primero
                String[] c = l.split(";", -1);
                if (l.startsWith("#") || c.length < 3) continue;
                CODIGOS.put(c[0] + ";" + c[1], c[c.length - 1]);
                if (c[0].equals("P")) ISO.put(c[1], c[2]);
            }
        } catch (Exception e) { System.err.println("[Radio] " + e); }
    }
    private static String codigo(String tipo, String c) { return c.isEmpty() ? "" : CODIGOS.getOrDefault(tipo + ";" + c, c); }
    /** El nombre en español de un país por su código de dos letras. */
    static String pais(String iso) { return iso == null || iso.isEmpty() ? "" : CODIGOS.getOrDefault("N;" + iso.toUpperCase(Locale.ROOT), iso); }
    /** Los países, por su nombre: {código, nombre}. */
    static List<String[]> paises() {
        List<String[]> l = new ArrayList<>();
        for (Map.Entry<String, String> e : CODIGOS.entrySet()) if (e.getKey().startsWith("N;")) l.add(new String[]{e.getKey().substring(2), e.getValue()});
        java.text.Collator c = java.text.Collator.getInstance(Locale.of("es"));
        l.sort((a, b) -> c.compare(a[1], b[1]));
        return l;
    }

    /** Las bandas de radiodifusión, en kHz. */
    record Banda(String nombre, int de, int a) { }
    static final List<Banda> BANDAS = List.of(new Banda("Onda media", 520, 1620), new Banda("120 y 90 m", 2300, 3400), new Banda("75 y 60 m", 3900, 5060), new Banda("49 m", 5800, 6300), new Banda("41 m", 7200, 7600),
            new Banda("31 m", 9250, 9990), new Banda("25 m", 11500, 12160), new Banda("22 m", 13570, 13870), new Banda("19 m", 15030, 15830), new Banda("16 m", 17480, 17900), new Banda("15 y 13 m", 18900, 21950), new Banda("11 m", 25600, 26100));
    /** ¿Es una emisora de radio? En la lista hay también barcos, aviones, señales horarias y Morse. */
    static boolean deRadio(Emision e) {
        if (e.idioma().startsWith("-") && !e.idioma().equals("-MX")) return false;
        for (Banda b : BANDAS) if (e.khz() >= b.de() && e.khz() <= b.a()) return !NO_ES_RADIO.matcher(e.nombre()).find();
        return false;
    }
    /** Marinas, partes del tiempo por fax, balizas…: están en la lista, pero no hay nada que oír. */
    private static final java.util.regex.Pattern NO_ES_RADIO = java.util.regex.Pattern.compile("STANAG|RTTY|\\bFax\\b|\\bNavy\\b|Marker|[Jj]ammer|Propag\\.|MRCC|MRSC|V[Oo][Ll][Mm][Ee][Tt]|\\bAero\\b|Coast ?[Gg]uard|\\bUSCG\\b");

    // ------------------------------------------------------------------ la lista
    private static volatile List<Emision> lista = List.of();
    private static volatile String estado = "";
    private static volatile long de = 0;
    private static volatile boolean bajando = false;
    static List<Emision> lista() { return lista; }
    /** «Bajando la lista…», «sin conexión…»; «» = todo bien. */
    static String estado() { return estado; }
    /** De qué día es la lista guardada; 0 = no hay. */
    static long deCuando() { return de; }

    /** «b26»: el invierno de 2026 a 2027. */
    static String temporada(LocalDate d) {
        LocalDate marzo = LocalDate.of(d.getYear(), 3, 1).with(TemporalAdjusters.lastInMonth(DayOfWeek.SUNDAY)), octubre = LocalDate.of(d.getYear(), 10, 1).with(TemporalAdjusters.lastInMonth(DayOfWeek.SUNDAY));
        return d.isBefore(marzo) ? String.format("b%02d", (d.getYear() - 1) % 100) : d.isBefore(octubre) ? String.format("a%02d", d.getYear() % 100) : String.format("b%02d", d.getYear() % 100);
    }
    static File carpeta() {
        File d = new File(System.getProperty("user.home"), "Documents" + File.separator + CarpetaDatos.NOMBRE + File.separator + "radio");
        d.mkdirs();
        return d;
    }
    private static final String PRUEBAS = System.getProperty("b26.radio", "");
    private static File fichero(String temporada) { return new File(carpeta(), "onda-corta-" + temporada + ".csv"); }

    /** Lee la guardada y, si es vieja o no hay, la baja. «alCambiar», en otro hilo. */
    static void ponerAlDia(boolean aLaFuerza, Runnable alCambiar) {
        if (bajando) return;
        bajando = true;
        Thread t = new Thread(() -> {
            try {
                LocalDate hoy = LocalDate.now(ZoneOffset.UTC);
                String ahora = temporada(hoy), antes = temporada(hoy.minusMonths(6));
                File f = fichero(ahora);
                if (lista.isEmpty()) { if (f.isFile()) leerFichero(f, ahora); else if (fichero(antes).isFile()) leerFichero(fichero(antes), antes); alCambiar.run(); }
                if (!aLaFuerza && f.isFile() && System.currentTimeMillis() - f.lastModified() < 10 * 24 * 3600_000L) { estado = ""; return; }
                estado = "Bajando la lista de emisoras…";
                alCambiar.run();
                Exception mal = null;
                for (String cual : new String[]{ahora, antes}) try {      // al cambiar la hora, la nueva tarda unos días en salir: mientras, la de antes
                    if (cual.equals(antes) && !lista.isEmpty()) break;
                    bajar(cual);
                    leerFichero(fichero(cual), cual);
                    mal = null;
                    break;
                } catch (Exception e) { if (mal == null) mal = e; }
                if (mal != null) throw mal;
                estado = "";
            } catch (Exception e) {
                estado = lista.isEmpty() ? "No se ha podido bajar la lista de emisoras (" + porque(e) + ")" : "";
                System.err.println("[Radio] lista de onda corta: " + e);
            } finally { bajando = false; alCambiar.run(); }
        }, "OndaCorta");
        t.setDaemon(true);
        t.start();
    }
    static String porque(Exception e) { return e instanceof java.net.ConnectException || e instanceof java.net.UnknownHostException || e instanceof HttpTimeoutException || e.getMessage() == null ? "sin conexión" : e.getMessage(); }
    private static void bajar(String temporada) throws Exception {
        String url = (PRUEBAS.isEmpty() ? "http://www.eibispace.de/dx" : PRUEBAS) + "/sked-" + temporada + ".csv";
        try (HttpClient c = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(12)).build()) {
            HttpResponse<byte[]> r = c.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60)).header("User-Agent", "Bitacora26/" + LibroGuardiaUI.VERSION_APP + " (+https://bitacora26.es)").build(), HttpResponse.BodyHandlers.ofByteArray());
            if (r.statusCode() != 200) throw new IOException("contesta " + r.statusCode());
            if (leer(texto(r.body()), temporada).size() < 500) throw new IOException("ha llegado otra cosa");      // no se guarda encima de la buena
            File d = fichero(temporada), tmp = new File(d.getPath() + ".bajando");
            Files.write(tmp.toPath(), r.body());
            Files.move(tmp.toPath(), d.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }
    private static void leerFichero(File f, String temporada) throws IOException {
        List<Emision> l = leer(texto(Files.readAllBytes(f.toPath())), temporada);
        if (l.isEmpty()) return;
        lista = l;
        de = f.lastModified();
    }
    /** Unos años viene en UTF-8 y otros no. */
    private static String texto(byte[] b) {
        try { return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(b)).toString(); }
        catch (CharacterCodingException e) { return new String(b, StandardCharsets.ISO_8859_1); }
    }

    static List<Emision> leer(String csv, String temporada) {
        List<Emision> l = new ArrayList<>();
        boolean invierno = temporada.startsWith("b");
        int ano = 2000 + Integer.parseInt(temporada.substring(1));
        for (String s : csv.split("\r?\n")) {
            String[] c = s.split(";", -1);
            if (c.length < 11 || !c[0].matches("\\d+(\\.\\d+)?") || !c[1].matches("\\d{4}-\\d{4}")) continue;
            int p = c[8].matches("\\d+") ? Integer.parseInt(c[8]) % 10 : 1;
            if (p == 8 || p == 4 && !invierno || p == 5 && invierno) continue;      // las que están paradas, y las de la otra mitad del año
            int d = Integer.parseInt(c[1].substring(0, 4)), a = Integer.parseInt(c[1].substring(5));
            l.add(new Emision(Double.parseDouble(c[0]), d / 100 * 60 + d % 100, a / 100 * 60 + a % 100, c[2].trim(), c[3].trim(), c[4].trim(), c[5].trim(), c[6].trim(), p, fecha(c[9], ano, invierno), fecha(c[10], ano, invierno)));
        }
        return List.copyOf(l);
    }
    /** «0401» es el 4 de enero; entre corchetes no es una fecha de emisión. */
    private static LocalDate fecha(String t, int ano, boolean invierno) {
        if (!t.trim().matches("\\d{4}")) return null;
        int d = Integer.parseInt(t.trim().substring(0, 2)), m = Integer.parseInt(t.trim().substring(2));
        try { return LocalDate.of(invierno && m < 7 ? ano + 1 : ano, m, d); } catch (DateTimeException noEsFecha) { return null; }
    }

    // ------------------------------------------------------------------ quién emite ahora
    static final int NO = 0, SI = 1, A_RATOS = 2;
    /** ¿Emite en ese momento? A_RATOS: no hay un horario fijo. */
    static int emite(Emision e, ZonedDateTime cuando) {
        ZonedDateTime u = cuando.withZoneSameInstant(ZoneOffset.UTC);
        int m = u.getHour() * 60 + u.getMinute();
        LocalDate dia = u.toLocalDate();
        if (e.a() > e.de()) { if (m < e.de() || m >= e.a()) return NO; }
        else if (m >= e.a() && m < e.de()) return NO;
        else if (m < e.a()) dia = dia.minusDays(1);      // empezó ayer
        if (e.desde() != null && e.persiste() == 6 && dia.isBefore(e.desde()) || e.hasta() != null && e.persiste() == 6 && dia.isAfter(e.hasta())) return NO;
        return toca(e.dias(), dia);
    }
    private static final List<String> DIAS = List.of("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su");
    private static final Pattern NUMERADO = Pattern.compile("(\\d)\\.?((?:Mo|Tu|We|Th|Fr|Sa|Su)+)"), FECHA = Pattern.compile("(\\d{1,2})([A-Z][a-z]{2})");
    private static final Map<String, Integer> MESES = Map.ofEntries(Map.entry("Jan", 1), Map.entry("Feb", 2), Map.entry("Mar", 3), Map.entry("Apr", 4), Map.entry("May", 5), Map.entry("Jun", 6), Map.entry("Jul", 7), Map.entry("Aug", 8),
            Map.entry("Sep", 9), Map.entry("Oct", 10), Map.entry("Nov", 11), Map.entry("Dec", 12));
    static int toca(String t, LocalDate dia) {
        int hoy = dia.getDayOfWeek().getValue() - 1;
        if (t.isEmpty() || t.equals("LSB") || t.equals("USB")) return SI;
        if (t.matches("[1-7]+")) return t.indexOf('1' + hoy) >= 0 ? SI : NO;
        Matcher n = NUMERADO.matcher(t), f = FECHA.matcher(t);
        if (n.matches()) {      // «1.Sa»: el primer sábado del mes; «1WeFr»: el primer miércoles y el viernes siguiente
            int primero = DIAS.indexOf(n.group(2).substring(0, 2)), veces = Integer.parseInt(n.group(1));
            LocalDate d = dia.withDayOfMonth(1).with(TemporalAdjusters.nextOrSame(DayOfWeek.of(primero + 1))).plusWeeks(veces - 1L);
            for (int k = 0; k < n.group(2).length(); k += 2) if (d.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(DIAS.indexOf(n.group(2).substring(k, k + 2)) + 1))).equals(dia)) return SI;
            return NO;
        }
        if (f.matches() && MESES.containsKey(f.group(2))) return dia.getMonthValue() == MESES.get(f.group(2)) && dia.getDayOfMonth() == Integer.parseInt(f.group(1)) ? SI : NO;
        int si = 0;
        String s = t;
        while (!s.isEmpty()) {
            if (s.startsWith(",")) { s = s.substring(1); continue; }
            if (s.length() < 2 || !DIAS.contains(s.substring(0, 2))) return A_RATOS;      // irr, alt, Ram, test…
            int a = DIAS.indexOf(s.substring(0, 2)), b = a;
            s = s.substring(2);
            if (s.startsWith("-") && s.length() >= 3 && DIAS.contains(s.substring(1, 3))) { b = DIAS.indexOf(s.substring(1, 3)); s = s.substring(3); }
            for (int k = a; ; k = (k + 1) % 7) { si |= 1 << k; if (k == b) break; }
        }
        return (si >> hoy & 1) != 0 ? SI : NO;
    }

    /** Quién está emitiendo en esa frecuencia, el más probable primero: los que emiten hacia aquí y los que no son «a ratos». */
    static List<Emision> en(long hz, ZonedDateTime cuando) {
        List<Emision> l = new ArrayList<>();
        for (Emision e : lista) if (Math.abs(e.khz() * 1000 - hz) <= 1_500 && deRadio(e) && emite(e, cuando) != NO) l.add(e);
        l.sort(Comparator.comparingInt((Emision e) -> emite(e, cuando)).thenComparingInt(e -> -cerca(e)));
        return l;
    }
    /** Lo que tiene de probable oírla desde España, por la zona a la que dirige la antena: de 0 a 3. */
    static int cerca(Emision e) {
        return switch (e.hacia()) {
            case "Eu", "WEu", "SEu", "E", "POR", "NAf", "F" -> 3;
            case "CEu", "NEu", "EEu", "SEE", "I", "G", "D", "MRC", "ALG", "Glo", "Af", "ME", "WAf", "RUS" -> 2;
            case "NAO", "ENA", "NAm", "LAm", "Am", "SAm", "Car", "CAf", "As", "" -> 1;
            default -> 0;
        };
    }
}
