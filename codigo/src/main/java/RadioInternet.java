import javazoom.jl.decoder.*;

import javax.net.ssl.*;
import javax.sound.sampled.*;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.*;
import java.time.Duration;
import java.util.*;
import java.util.regex.*;

/**
 * 2.75: las emisoras de radio por internet, de cualquier país. El directorio es radio-browser.info, que hacen los propios oyentes y es de dominio
 * público. El sonido llega en MP3 y se pasa aquí mismo (JLayer); las que emiten en otro formato se abren en el navegador.
 */
final class RadioInternet {
    record Estacion(String nombre, String url, String iso, String estilo, String codec, int kbps, boolean hls, String web) {
        /** La puede tocar Bitácora. */
        boolean seToca() { return !hls && codec.equals("MP3"); }
        String calidad() { return (codec.isEmpty() || codec.equals("UNKNOWN") ? "" : codec) + (kbps > 0 ? " " + kbps + " k" : ""); }
    }

    // ------------------------------------------------------------------ el directorio
    private static final String PRUEBAS = System.getProperty("b26.radiobrowser", "");
    private static final String[] SITIOS = {"https://all.api.radio-browser.info", "https://de1.api.radio-browser.info", "https://nl1.api.radio-browser.info", "https://at1.api.radio-browser.info"};

    /** Las más oídas primero. «iso» y «estilo», «» = todos. Tarda: no llamarlo desde la pantalla. */
    static List<Estacion> buscar(String nombre, String iso, String estilo) throws Exception {
        String q = "/json/stations/search?limit=400&hidebroken=true&order=clickcount&reverse=true" + campo("name", nombre) + campo("countrycode", iso) + campo("tag", estilo);
        Exception mal = null;
        for (String s : PRUEBAS.isEmpty() ? SITIOS : new String[]{PRUEBAS}) {
            try (HttpClient c = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(8)).build()) {
                HttpResponse<String> r = c.send(HttpRequest.newBuilder(URI.create(s + q)).timeout(Duration.ofSeconds(20)).header("User-Agent", AGENTE).build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (r.statusCode() != 200) throw new IOException("contesta " + r.statusCode());
                return leer(r.body());
            } catch (InterruptedException e) { throw e; }
            catch (Exception e) { mal = e; }
        }
        throw mal;
    }
    private static final String AGENTE = "Bitacora26/" + LibroGuardiaUI.VERSION_APP;
    private static String campo(String n, String v) { return v == null || v.isBlank() ? "" : "&" + n + "=" + URLEncoder.encode(v.trim(), StandardCharsets.UTF_8); }
    static List<Estacion> leer(String json) {
        List<Estacion> l = new ArrayList<>();
        Set<String> hay = new HashSet<>();
        if (!(Satelites.leeJson(json) instanceof List<?> x)) return l;
        for (Object o : x) {
            if (!(o instanceof Map<?, ?> m)) continue;
            String u = txt(m, "url_resolved").isEmpty() ? txt(m, "url") : txt(m, "url_resolved"), n = txt(m, "name").replaceAll("\\s+", " ").trim();
            if (n.isEmpty() || !u.matches("(?i)https?://.+") || !hay.add(n.toLowerCase(Locale.ROOT) + "|" + u)) continue;
            StringJoiner e = new StringJoiner(", ");
            int van = 0;
            for (String t : txt(m, "tags").split(",")) if (!t.isBlank() && van++ < 3) e.add(t.trim());
            l.add(new Estacion(n, u, txt(m, "countrycode").toUpperCase(Locale.ROOT), e.toString(), txt(m, "codec").toUpperCase(Locale.ROOT), num(m, "bitrate"), num(m, "hls") == 1, txt(m, "homepage")));
        }
        return l;
    }
    private static String txt(Map<?, ?> m, String k) { return m.get(k) instanceof String s ? s.trim() : ""; }
    private static int num(Map<?, ?> m, String k) { return m.get(k) instanceof Number n ? n.intValue() : 0; }

    // ------------------------------------------------------------------ oírla
    interface Salida { SourceDataLine abre(AudioFormat f) throws LineUnavailableException; }
    private static RadioInternet actual;
    static RadioInternet actual() { return actual; }

    private final String url;
    private final Runnable alCambiar;
    private volatile boolean activa = true, sono = false;
    private volatile Socket socket;
    private volatile String estado = "Conectando…", suena = "", fin = null;
    volatile float volumen;

    static synchronized RadioInternet tocar(String url, float volumen, Runnable alCambiar) {
        parar();
        RadioInternet r = actual = new RadioInternet(url, volumen, alCambiar);
        Thread t = new Thread(r::bucle, "RadioInternet");
        t.setDaemon(true);
        t.start();
        return r;
    }
    static synchronized void parar() { RadioInternet r = actual; actual = null; if (r != null) { r.activa = false; r.cortar(); } }
    private RadioInternet(String url, float volumen, Runnable alCambiar) { this.url = url; this.volumen = volumen; this.alCambiar = alCambiar; }

    boolean activa() { return activa; }
    /** «Conectando…»; «» = sonando. */
    String estado() { return estado; }
    /** La canción o el programa, si lo dice. */
    String suena() { return suena; }
    /** Por qué se ha parado; null = no se ha parado. */
    String fin() { return fin; }
    private void cortar() { Socket s = socket; if (s != null) try { s.close(); } catch (IOException ignored) { } }
    private void decir(String t) { estado = t; alCambiar.run(); }

    private void bucle() {
        int fallos = 0;
        String porque = "";
        while (activa && fallos < 5) {
            long empieza = System.currentTimeMillis();
            try (InputStream in = abrir(url, 0)) {
                sonar(in);
                porque = "se ha acabado";
            } catch (OtroFormato e) { fallos = 9; porque = "emite en un formato que Bitácora no sabe tocar"; }
            catch (UnknownHostException | ConnectException e) { porque = "no contesta"; }
            catch (SocketTimeoutException e) { porque = "ha dejado de mandar"; }
            catch (LineUnavailableException | IllegalArgumentException e) { fallos = 9; porque = "no se pueden abrir los altavoces"; }
            catch (Exception e) { porque = e.getMessage() == null ? "se ha cortado" : e.getMessage(); }
            if (!activa) return;
            fallos = System.currentTimeMillis() - empieza > 60_000 ? 1 : fallos + 1;
            if (fallos < 5) { decir(sono ? "Se ha cortado. Volviendo a conectar…" : "No contesta. Probando otra vez…"); try { Thread.sleep(1500); } catch (InterruptedException e) { return; } }
        }
        activa = false;
        fin = "No se puede oír: " + porque;
        System.out.println("[Radio] " + url + ": " + porque);
        decir("");
    }

    private static final class OtroFormato extends IOException { }

    /** Abre la emisión: sigue las direcciones que mandan a otra y las listas (.m3u, .pls), y quita del sonido el título de lo que suena. */
    private InputStream abrir(String u, int saltos) throws IOException {
        if (saltos > 8) throw new IOException("da vueltas sin llegar a la emisora");
        URI d = URI.create(u.trim().replace(" ", "%20"));
        boolean segura = "https".equalsIgnoreCase(d.getScheme());
        int puerto = d.getPort() > 0 ? d.getPort() : segura ? 443 : 80;
        cortar();
        Socket s = new Socket();
        socket = s;
        s.connect(new InetSocketAddress(d.getHost(), puerto), 10_000);
        s.setSoTimeout(15_000);
        if (segura) {
            SSLSocket x = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(s, d.getHost(), puerto, true);
            SSLParameters p = x.getSSLParameters();
            p.setEndpointIdentificationAlgorithm("HTTPS");
            x.setSSLParameters(p);
            x.startHandshake();
            socket = s = x;
        }
        if (!activa) { s.close(); throw new IOException("parada"); }
        String camino = (d.getRawPath() == null || d.getRawPath().isEmpty() ? "/" : d.getRawPath()) + (d.getRawQuery() == null ? "" : "?" + d.getRawQuery());
        s.getOutputStream().write(("GET " + camino + " HTTP/1.1\r\nHost: " + d.getHost() + (d.getPort() > 0 ? ":" + d.getPort() : "") + "\r\nUser-Agent: " + AGENTE + "\r\nAccept: */*\r\nIcy-MetaData: 1\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
        InputStream in = new BufferedInputStream(s.getInputStream(), 1 << 15);
        String primera = linea(in);
        Matcher m = Pattern.compile("(?:HTTP/1\\.\\d|ICY) (\\d{3}).*").matcher(primera);      // las antiguas contestan «ICY 200 OK»
        if (!m.matches()) throw new IOException("contesta otra cosa");
        int codigo = Integer.parseInt(m.group(1));
        Map<String, String> cab = new HashMap<>();
        for (String l = linea(in); !l.isEmpty(); l = linea(in)) { int k = l.indexOf(':'); if (k > 0) cab.put(l.substring(0, k).trim().toLowerCase(Locale.ROOT), l.substring(k + 1).trim()); }
        if (codigo >= 300 && codigo < 400 && cab.containsKey("location")) return abrir(d.resolve(cab.get("location").replace(" ", "%20")).toString(), saltos + 1);
        if (codigo != 200) throw new IOException("contesta " + codigo);
        if ("chunked".equalsIgnoreCase(cab.get("transfer-encoding"))) in = new ATrozos(in);
        String tipo = cab.getOrDefault("content-type", "").toLowerCase(Locale.ROOT), cola = d.getPath() == null ? "" : d.getPath().toLowerCase(Locale.ROOT);
        if (tipo.contains("mpegurl") || tipo.contains("scpls") || cola.endsWith(".m3u") || cola.endsWith(".pls") || cola.endsWith(".m3u8")) {
            String t = new String(in.readNBytes(60_000), StandardCharsets.UTF_8);
            if (t.contains("#EXT-X-")) throw new OtroFormato();
            Matcher x = Pattern.compile("(?im)(?:^|=)\\s*(https?://\\S+)").matcher(t);
            if (!x.find()) throw new IOException("la lista está vacía");
            return abrir(x.group(1), saltos + 1);
        }
        if (tipo.contains("aac") || tipo.contains("ogg") || tipo.contains("mp4") || tipo.contains("text/html")) throw new OtroFormato();
        String cada = cab.getOrDefault("icy-metaint", "0");
        return cada.matches("[1-9]\\d{0,7}") ? new ConTitulo(in, Integer.parseInt(cada)) : in;
    }
    private static String linea(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int c = in.read(); c != '\n'; c = in.read()) { if (c < 0 || b.length() > 8000) throw new IOException("contesta a medias"); if (c != '\r') b.append((char) c); }
        return b.toString();
    }

    /** Lo que llega partido en trozos, cada uno con su medida delante. */
    private static final class ATrozos extends InputStream {
        private final InputStream in;
        private int queda = 0;
        private boolean fin = false, primero = true;
        ATrozos(InputStream in) { this.in = in; }
        private boolean hay() throws IOException {
            if (queda > 0) return true;
            if (fin) return false;
            if (!primero) linea(in);
            primero = false;
            queda = Integer.parseInt(linea(in).split(";")[0].trim(), 16);
            if (queda == 0) fin = true;
            return queda > 0;
        }
        @Override public int read() throws IOException { if (!hay()) return -1; queda--; return in.read(); }
        @Override public int read(byte[] b, int d, int n) throws IOException { if (n == 0) return 0; if (!hay()) return -1; int l = in.read(b, d, Math.min(n, queda)); if (l > 0) queda -= l; return l; }
        @Override public void close() throws IOException { in.close(); }
    }
    /** Cada tantos bytes de sonido va metido el título de lo que suena. */
    private final class ConTitulo extends InputStream {
        private final InputStream in;
        private final int cada;
        private int queda;
        ConTitulo(InputStream in, int cada) { this.in = in; this.cada = queda = cada; }
        private boolean hay() throws IOException {
            if (queda > 0) return true;
            int n = in.read();
            if (n < 0) return false;
            byte[] b = in.readNBytes(n * 16);
            queda = cada;
            if (n > 0) titulo(b);
            return true;
        }
        @Override public int read() throws IOException { if (!hay()) return -1; queda--; return in.read(); }
        @Override public int read(byte[] b, int d, int n) throws IOException { if (n == 0) return 0; if (!hay()) return -1; int l = in.read(b, d, Math.min(n, queda)); if (l > 0) queda -= l; return l; }
        @Override public void close() throws IOException { in.close(); }
    }
    private void titulo(byte[] b) {
        String t;
        try { t = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(b)).toString(); } catch (CharacterCodingException e) { t = new String(b, StandardCharsets.ISO_8859_1); }
        Matcher m = Pattern.compile("StreamTitle='(.*?)';", Pattern.DOTALL).matcher(t);
        if (!m.find()) return;
        String n = m.group(1).replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
        if (n.equals("-")) n = "";
        if (n.equals(suena)) return;
        suena = n.length() > 200 ? n.substring(0, 200) : n;
        alCambiar.run();
    }

    private void sonar(InputStream in) throws Exception {
        Bitstream bs = new Bitstream(in);
        javazoom.jl.decoder.Decoder dec = new javazoom.jl.decoder.Decoder();
        SourceDataLine linea = null;
        int fs = 0, ch = 0, seguidos = 0;
        long escrito = 0;
        boolean empezada = false;
        try {
            while (activa) {
                Header h = bs.readFrame();
                if (h == null) return;
                SampleBuffer s;
                try { s = (SampleBuffer) dec.decodeFrame(h, bs); seguidos = 0; }
                catch (DecoderException | ArrayIndexOutOfBoundsException e) {      // un trozo estropeado: se salta
                    if (++seguidos > 60) throw new OtroFormato();
                    bs.closeFrame();
                    continue;
                }
                if (linea == null || s.getSampleFrequency() != fs || s.getChannelCount() != ch) {
                    if (linea != null) { linea.drain(); linea.close(); }
                    fs = s.getSampleFrequency();
                    ch = s.getChannelCount();
                    AudioFormat f = new AudioFormat(fs, 16, ch, true, false);
                    linea = AudioRtl.altavoces(f);
                    linea.open(f, fs * ch * 2 * 2);      // dos segundos de margen
                    escrito = 0;
                    empezada = false;
                }
                short[] x = s.getBuffer();
                int n = s.getBufferLength();
                byte[] b = new byte[2 * n];
                float v = volumen;
                for (int i = 0; i < n; i++) { int e = (int) (x[i] * v); b[2 * i] = (byte) e; b[2 * i + 1] = (byte) (e >> 8); }
                linea.write(b, 0, b.length);
                escrito += b.length;
                if (!empezada && escrito >= fs * ch) { empezada = sono = true; linea.start(); decir(""); }      // con medio segundo guardado, ya se puede
                bs.closeFrame();
            }
        } finally { if (linea != null) { linea.stop(); linea.close(); } }
    }
}
