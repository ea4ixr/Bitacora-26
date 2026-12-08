import javax.net.ssl.SSLSocketFactory;
import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Utilidades → Propagación (versión 2.01, idea de Javier, 8-dic-2026).
 *
 * Qué bandas están abiertas AHORA desde (y hacia) el país del operador:
 *  - Digital y CW: las recepciones de PSK Reporter en directo, por su servicio MQTT (mqtt.pskreporter.info). Normas que
 *    se cumplen: una sola conexión, solo mientras la ventana está abierta y filtrada al país del operador; nombre de
 *    conexión «Bitacora26-INDICATIVO-xxxx»; keepalive 60 s; si se corta, se vuelve a probar esperando cada vez más
 *    (hasta 2 minutos); crédito «Datos de PSK Reporter, de Philip Gladstone».
 *  - Fonía: no hay receptores automáticos de voz. Se cuentan los anuncios en SSB del clúster (los que el programa ya
 *    recibe) y se estima con la fuerza de las señales de FT8/FT4 (SSB necesita unos 30 dB más que FT8).
 *  - Previsión: N0NBH (hamqsl.com), como mucho una vez por hora, con su crédito.
 * El mapa MUF de KC2G no tiene condiciones de uso ni datos publicados para otros programas: solo un botón que abre su web.
 * La Reverse Beacon Network pide que los usuarios entren por los clústeres, no por sus servidores: su CW llega por PSK
 * Reporter y por el clúster (pestaña RBN de la ventana Cluster, si el usuario la activa).
 */
final class Propagacion {
    private Propagacion() { }

    static final String[] BANDAS = {"160m", "80m", "60m", "40m", "30m", "20m", "17m", "15m", "12m", "10m", "6m", "4m", "2m"};
    static final Color[] COLORES = {new Color(0x9575cd), new Color(0xb39ddb), new Color(0x90a4ae), new Color(0x64b5f6), new Color(0x4dd0e1),
            new Color(0x5fd38a), new Color(0xc5e1a5), new Color(0xffd54f), new Color(0xffb74d), new Color(0xff8a65), new Color(0xf06292),
            new Color(0xce93d8), new Color(0xe0e0e0)};

    /** Una recepción: quién transmite, quién oye, banda, modo y la señal (dB). salen = la transmite alguien de mi país. */
    record Senal(long ms, String banda, String modo, int snr, String tx, String txLoc, String rx, String rxLoc, boolean salen, boolean oyen) { }

    // ================================================================== cálculo (sin ventana: se puede probar)

    /** Estado de una banda en la tabla. */
    record Fila(String banda, int digital, String estadoDigital, int cw, String estadoCw, String fonia, String notaFonia,
                String prevision, String masLejos, double kmMax) { }

    static String estado(int n, int minutos) {
        double f = Math.max(0.34, minutos / 15.0);   // los umbrales son para 15 minutos
        if (n <= 0) return "Cerrada";
        if (n <= Math.round(5 * f)) return "Floja";
        if (n <= Math.round(20 * f)) return "Abierta";
        return "Muy abierta";
    }

    /**
     * Fonía estimada con la mejor señal de FT8/FT4 en la banda (dB en 2500 Hz, como da WSJT-X): SSB necesita
     * unos +10 dB y FT8 se descifra a −21 dB. Los que hacen FT8 suelen usar poca potencia, así que es orientativo.
     */
    static String foniaPorSnr(Integer mejorSnr) {
        if (mejorSnr == null) return null;
        if (mejorSnr >= 0) return "Posible";
        if (mejorSnr >= -12) return "Difícil";
        return "Solo digitales";
    }

    static List<Fila> calcular(List<Senal> todas, long ahoraMs, int minutos, boolean verSalen, String modo, double[] casa,
                               Map<String, Integer> ssbClusterPorBanda, Map<String, Integer> cwClusterPorBanda, Map<String, String> prevision) {
        long desde = ahoraMs - minutos * 60_000L;
        List<Fila> r = new ArrayList<>();
        for (String b : BANDAS) {
            Set<String> parDig = new HashSet<>(), parCw = new HashSet<>();
            Integer mejor = null;
            double kmMax = -1;
            String lejos = "—";
            for (Senal s : todas) {
                if (s.ms() < desde || !b.equals(s.banda()) || !(verSalen ? s.salen() : s.oyen())) continue;
                boolean cw = "CW".equals(s.modo());
                if (!modo.equals("TODOS") && !modo.equals(s.modo())) continue;
                (cw ? parCw : parDig).add(s.tx() + ">" + s.rx());
                if (!cw && ("FT8".equals(s.modo()) || "FT4".equals(s.modo())) && (mejor == null || s.snr() > mejor)) mejor = s.snr();
                String otroLoc = verSalen ? s.rxLoc() : s.txLoc();
                double[] otro = LibroGuardiaUI.gridALatLon(otroLoc);
                if (casa != null && otro != null) {
                    double km = LibroGuardiaUI.MapaQso.distanciaKm(casa, otro);
                    if (km > kmMax) {
                        kmMax = km;
                        String otroCall = verSalen ? s.rx() : s.tx();
                        String[] p = LibroGuardiaUI.paisDeIndicativo(otroCall, b);
                        lejos = String.format(Locale.GERMANY, "%,d km", Math.round(km)) + (p == null ? "" : " · " + p[1]);
                    }
                }
            }
            int cwCluster = cwClusterPorBanda == null ? 0 : cwClusterPorBanda.getOrDefault(b, 0);
            int ssb = ssbClusterPorBanda == null ? 0 : ssbClusterPorBanda.getOrDefault(b, 0);
            int nDig = parDig.size(), nCw = parCw.size() + cwCluster;
            String fonia, nota;
            if (b.equals("30m")) { fonia = "—"; nota = "sin fonía en 30 m"; }
            else {
                String est = foniaPorSnr(mejor);
                if (ssb > 0) { fonia = "Posible"; nota = ssb + (ssb == 1 ? " anuncio" : " anuncios") + " en el clúster"; }
                else if (est != null) { fonia = est; nota = "por la señal de FT8 (" + (mejor > 0 ? "+" : "") + mejor + " dB)"; }
                else if (nDig + nCw > 0) { fonia = "Difícil"; nota = "solo hay señales de CW"; }
                else { fonia = "Cerrada"; nota = ""; }
            }
            r.add(new Fila(b, nDig, estado(nDig, minutos), nCw, estado(nCw, minutos), fonia, nota,
                    prevision == null ? "—" : prevision.getOrDefault(b, "—"), lejos, kmMax));
        }
        return r;
    }

    // ================================================================== PSK Reporter por MQTT

    /** Número ADIF de la entidad DXCC (España = 281), o 0 si no se sabe. */
    static int numeroDxcc(String entidad) {
        if (entidad == null || entidad.isBlank()) return 0;
        try (InputStream is = Propagacion.class.getResourceAsStream("/dxcc_adif.txt")) {
            if (is == null) return 0;
            BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
            for (String l; (l = br.readLine()) != null; ) {
                if (l.startsWith("#")) continue;
                int k = l.lastIndexOf('|');
                if (k > 0 && l.substring(0, k).equalsIgnoreCase(entidad.trim())) return Integer.parseInt(l.substring(k + 1).trim());
            }
        } catch (Exception ignored) { }
        return 0;
    }

    /** Lee un campo de un mensaje JSON sencillo de PSK Reporter: texto ("sl":"IN80") o número ("rp":-12). */
    static String campo(String json, String nombre) {
        Matcher m = Pattern.compile("\"" + nombre + "\"\\s*:\\s*(\"([^\"]*)\"|(-?[0-9.]+))").matcher(json);
        if (!m.find()) return "";
        return m.group(2) != null ? m.group(2) : m.group(3);
    }

    /** Una recepción a partir del tema y el mensaje de PSK Reporter (null si no sirve). miPais = número DXCC. */
    static Senal senalDe(String tema, String json, int miPais) {
        String[] t = tema.split("/");   // pskr/filter/v2/banda/modo/emisor/receptor/gridE/gridR/paisE/paisR
        if (t.length < 11) return null;
        String banda = t[3], modo = t[4];
        boolean salen = t[9].equals(String.valueOf(miPais)), oyen = t[10].equals(String.valueOf(miPais));
        if (!salen && !oyen) return null;
        int snr;
        try { snr = (int) Math.round(Double.parseDouble(campo(json, "rp"))); } catch (Exception e) { snr = -99; }
        long seg;
        try {
            String tt = campo(json, "t_tx");
            seg = (long) Double.parseDouble(tt.isEmpty() ? campo(json, "t") : tt);
        } catch (Exception e) { seg = System.currentTimeMillis() / 1000; }
        String sc = campo(json, "sc"), rc = campo(json, "rc");
        return new Senal(seg * 1000, banda, modo.toUpperCase(Locale.ROOT), snr, sc.isEmpty() ? t[5] : sc, campo(json, "sl"),
                rc.isEmpty() ? t[6] : rc, campo(json, "rl"), salen, oyen);
    }

    /** Cliente MQTT 3.1.1 mínimo, solo para escuchar: CONNECT, SUBSCRIBE, PUBLISH (QoS 0) y PINGREQ. */
    static final class Mqtt extends Thread {
        private final String clientId;
        private final List<String> temas;
        private final java.util.function.BiConsumer<String, String> alMensaje;
        private final java.util.function.Consumer<String> alEstado;
        private volatile boolean seguir = true;
        private volatile Socket socket;
        volatile boolean conectado;
        private final String host;
        private final int puertoPlano, puertoTls;

        Mqtt(String host, int puertoPlano, int puertoTls, String clientId, List<String> temas,
             java.util.function.BiConsumer<String, String> alMensaje, java.util.function.Consumer<String> alEstado) {
            super("PropagacionMqtt");
            setDaemon(true);
            this.host = host; this.puertoPlano = puertoPlano; this.puertoTls = puertoTls;
            this.clientId = clientId; this.temas = temas; this.alMensaje = alMensaje; this.alEstado = alEstado;
        }

        void parar() {
            seguir = false;
            Socket s = socket;
            if (s != null) {
                try { if (conectado) { OutputStream o = s.getOutputStream(); o.write(new byte[]{(byte) 0xE0, 0}); o.flush(); } } catch (Exception ignored) { }
                try { s.close(); } catch (Exception ignored) { }
            }
            interrupt();
        }

        @Override public void run() {
            long espera = 5000;
            boolean tls = false;
            while (seguir) {
                try {
                    alEstado.accept("conectando…");
                    Socket s;
                    if (!tls) { s = new Socket(); s.connect(new InetSocketAddress(host, puertoPlano), 10000); }
                    else {
                        Socket base = new Socket();
                        base.connect(new InetSocketAddress(host, puertoTls), 10000);
                        s = ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(base, host, puertoTls, true);
                    }
                    socket = s;
                    s.setSoTimeout(30_000);
                    escuchar(s);
                    espera = 5000;   // se cortó después de funcionar: se vuelve a probar pronto
                } catch (Exception e) {
                    conectado = false;
                    if (!seguir) break;
                    alEstado.accept("sin conexión (" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()) + "); se vuelve a probar");
                    tls = !tls;   // se prueba la otra puerta (sin cifrar / cifrada)
                    try { Thread.sleep(espera); } catch (InterruptedException ie) { break; }
                    espera = Math.min(120_000, espera * 2);
                } finally {
                    conectado = false;
                    Socket s = socket;
                    if (s != null) try { s.close(); } catch (Exception ignored) { }
                }
            }
            alEstado.accept("desconectado");
        }

        private static void longitud(ByteArrayOutputStream o, int n) {
            do {
                int b = n % 128;
                n /= 128;
                if (n > 0) b |= 0x80;
                o.write(b);
            } while (n > 0);
        }

        private static void texto(ByteArrayOutputStream o, String s) throws IOException {
            byte[] b = s.getBytes(StandardCharsets.UTF_8);
            o.write(b.length >> 8);
            o.write(b.length & 0xFF);
            o.write(b);
        }

        private static byte[] paquete(int tipo, byte[] cuerpo) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            o.write(tipo);
            longitud(o, cuerpo.length);
            o.write(cuerpo, 0, cuerpo.length);
            return o.toByteArray();
        }

        private void escuchar(Socket s) throws IOException {
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
            OutputStream out = s.getOutputStream();
            ByteArrayOutputStream c = new ByteArrayOutputStream();
            texto(c, "MQTT");
            c.write(4);          // MQTT 3.1.1
            c.write(0x02);       // sesión limpia
            c.write(0); c.write(60);   // keepalive 60 s
            texto(c, clientId);
            out.write(paquete(0x10, c.toByteArray()));
            out.flush();
            int[] cab = leerCabecera(in);
            byte[] r = new byte[cab[1]];
            in.readFully(r);
            if (cab[0] >> 4 != 2 || r.length < 2 || r[1] != 0) throw new IOException("el servidor no ha aceptado la conexión");
            ByteArrayOutputStream sub = new ByteArrayOutputStream();
            sub.write(0); sub.write(1);   // número de paquete
            for (String t : temas) { texto(sub, t); sub.write(0); }
            out.write(paquete(0x82, sub.toByteArray()));
            out.flush();
            conectado = true;
            alEstado.accept("conectado");
            long ultimoPing = System.currentTimeMillis();
            while (seguir) {
                if (System.currentTimeMillis() - ultimoPing > 45_000) {
                    synchronized (this) { out.write(new byte[]{(byte) 0xC0, 0}); out.flush(); }
                    ultimoPing = System.currentTimeMillis();
                }
                int[] h;
                try { h = leerCabecera(in); } catch (java.net.SocketTimeoutException te) { continue; }
                byte[] cuerpo = new byte[h[1]];
                in.readFully(cuerpo);
                if (h[0] >> 4 == 3) {   // PUBLISH
                    int qos = (h[0] >> 1) & 3;
                    int lt = ((cuerpo[0] & 0xFF) << 8) | (cuerpo[1] & 0xFF);
                    String tema = new String(cuerpo, 2, lt, StandardCharsets.UTF_8);
                    int ini = 2 + lt + (qos > 0 ? 2 : 0);
                    String msg = new String(cuerpo, ini, cuerpo.length - ini, StandardCharsets.UTF_8);
                    try { alMensaje.accept(tema, msg); } catch (Exception ignored) { }
                }
            }
        }

        private static int[] leerCabecera(DataInputStream in) throws IOException {
            int tipo = in.readUnsignedByte();
            int mult = 1, valor = 0, b;
            do {
                b = in.readUnsignedByte();
                valor += (b & 0x7F) * mult;
                mult *= 128;
                if (mult > 128 * 128 * 128 * 128) throw new IOException("paquete MQTT mal formado");
            } while ((b & 0x80) != 0);
            return new int[]{tipo, valor};
        }
    }

    // ================================================================== previsión N0NBH (hamqsl.com)

    private static volatile Map<String, String> previsionCache;
    private static volatile long previsionMs;
    private static volatile String previsionResumen = "";

    private static String traducir(String c) {
        String x = c == null ? "" : c.trim();
        return switch (x.toLowerCase(Locale.ROOT)) {
            case "good" -> "Buena";
            case "fair" -> "Regular";
            case "poor" -> "Mala";
            case "band closed" -> "Cerrada";
            default -> x.isEmpty() ? "—" : x;
        };
    }

    /** Lee la previsión de N0NBH (como mucho una vez por hora, como pide su autor). día = si ahora es de día aquí. */
    static void leerPrevision(boolean dia) {
        if (previsionCache != null && System.currentTimeMillis() - previsionMs < 60 * 60_000L) return;
        try {
            java.net.http.HttpClient cl = java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(10)).build();
            String xml = cl.send(java.net.http.HttpRequest.newBuilder(URI.create("https://www.hamqsl.com/solarxml.php"))
                            .timeout(java.time.Duration.ofSeconds(15)).header("User-Agent", "Bitacora26").build(),
                    java.net.http.HttpResponse.BodyHandlers.ofString()).body();
            previsionCache = interpretarPrevision(xml, dia);
            previsionMs = System.currentTimeMillis();
            previsionResumen = "Flujo solar " + etiqueta(xml, "solarflux") + " · índice K " + etiqueta(xml, "kindex") + " · índice A " + etiqueta(xml, "aindex")
                    + " · " + etiqueta(xml, "updated").trim();
        } catch (Exception e) {
            previsionMs = System.currentTimeMillis() - 50 * 60_000L;   // se vuelve a probar en 10 minutos
        }
    }

    static String etiqueta(String xml, String nombre) {
        Matcher m = Pattern.compile("<" + nombre + ">\\s*([^<]*)</" + nombre + ">").matcher(xml);
        return m.find() ? m.group(1).trim() : "";
    }

    /** Previsión por banda: los grupos de N0NBH (80m-40m, 30m-20m, 17m-15m, 12m-10m) y la apertura esporádica en 6 y 4 m. */
    static Map<String, String> interpretarPrevision(String xml, boolean dia) {
        Map<String, String> grupos = new HashMap<>();
        Matcher m = Pattern.compile("<band name=\"([^\"]+)\" time=\"(day|night)\">([^<]*)</band>").matcher(xml);
        while (m.find()) if (m.group(2).equals(dia ? "day" : "night")) grupos.put(m.group(1), traducir(m.group(3)));
        Map<String, String> r = new HashMap<>();
        for (String b : new String[]{"80m", "60m", "40m"}) r.put(b, grupos.getOrDefault("80m-40m", "—"));
        for (String b : new String[]{"30m", "20m"}) r.put(b, grupos.getOrDefault("30m-20m", "—"));
        for (String b : new String[]{"17m", "15m"}) r.put(b, grupos.getOrDefault("17m-15m", "—"));
        for (String b : new String[]{"12m", "10m"}) r.put(b, grupos.getOrDefault("12m-10m", "—"));
        Matcher v = Pattern.compile("<phenomenon name=\"E-Skip\" location=\"europe_(6m|4m)\">([^<]*)</phenomenon>").matcher(xml);
        while (v.find()) r.put(v.group(1), traducir(v.group(2)).equals("Cerrada") ? "Cerrada" : "Esporádica abierta");
        return r;
    }

    /** ¿Es de día en ese sitio? (hora solar aproximada: de 7 a 19). */
    static boolean esDeDia(double[] casa) {
        double lon = casa == null ? 0 : casa[1];
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        double h = c.get(Calendar.HOUR_OF_DAY) + c.get(Calendar.MINUTE) / 60.0 + lon / 15.0;
        h = ((h % 24) + 24) % 24;
        return h >= 7 && h < 19;
    }

    // ================================================================== la ventana

    static JComponent crear(LibroGuardiaUI app) {
        String op = LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual;
        String[] d = app.leerDatosOperador(op);
        String hf = d == null || d[0] == null ? "" : d[0].trim().toUpperCase(Locale.ROOT);
        String grid = d == null || d.length < 5 || d[4] == null ? "" : d[4].trim();
        double[] casa = LibroGuardiaUI.gridALatLon(grid);
        String[] pais = hf.isEmpty() ? null : LibroGuardiaUI.paisDeIndicativo(hf, "20m");
        int miPais = pais == null ? 0 : numeroDxcc(pais[1]);
        String miContinente = pais == null ? "" : ClustersDX.continente(pais[1]);

        final List<Senal> senales = Collections.synchronizedList(new ArrayList<>());
        final Set<String> vistas = Collections.synchronizedSet(new LinkedHashSet<>());
        final int[] recibidas = {0};
        JLabel lPsk = new JLabel("○ PSK Reporter"), lClu = new JLabel(" "), lPrev = new JLabel(" ");
        for (JLabel l : new JLabel[]{lPsk, lClu, lPrev}) l.setFont(new Font("Arial", Font.BOLD, 12));

        // ---- Botones
        String[] ver = {"Señales que salen de " + (pais == null ? "mi país" : nombrePais(pais[1])), "Señales que se oyen aquí"};
        String[] tiempos = {"5 min", "15 min", "30 min", "1 hora"};
        int[] mins = {5, 15, 30, 60};
        String[] modos = {"Todos", "FT8", "FT4", "CW", "WSPR"};
        int[] sel = {0, 1, 0};   // ver, tiempo, modo
        JPanel botones = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        Runnable[] refrescar = {null};
        java.util.function.BiConsumer<String[], Integer> grupo = (nombres, cual) -> {
            ButtonGroup g = new ButtonGroup();
            for (int i = 0; i < nombres.length; i++) {
                JToggleButton b = new JToggleButton(nombres[i], i == sel[cual]);
                b.setFont(new Font("Arial", Font.BOLD, 11));
                b.setMargin(new Insets(2, 8, 2, 8));
                int k = i;
                b.addActionListener(e -> { sel[cual] = k; if (refrescar[0] != null) refrescar[0].run(); });
                g.add(b);
                botones.add(b);
            }
            botones.add(Box.createHorizontalStrut(12));
        };
        grupo.accept(ver, 0);
        grupo.accept(tiempos, 1);
        grupo.accept(modos, 2);
        JButton bMuf = new JButton("Mapa MUF (KC2G) ↗");
        bMuf.setFont(new Font("Arial", Font.BOLD, 11));
        bMuf.setToolTipText("Abre en el navegador el mapa de la frecuencia más alta que rebota ahora en cada zona (prop.kc2g.com)");
        bMuf.addActionListener(e -> { try { Desktop.getDesktop().browse(URI.create("https://prop.kc2g.com/")); } catch (Exception ignored) { } });
        botones.add(bMuf);

        // ---- Tabla
        String[] cab = {"Banda", "Digital", "CW", "Fonía (SSB)", "Previsión", "Más lejos"};
        DefaultTableModel m = new DefaultTableModel(cab, 0) { @Override public boolean isCellEditable(int r, int c) { return false; } };
        JTable t = new JTable(m);
        t.setRowHeight(34);
        t.getTableHeader().setReorderingAllowed(false);
        int[] anchos = {50, 105, 95, 140, 90, 170};
        for (int i = 0; i < anchos.length; i++) t.getColumnModel().getColumn(i).setPreferredWidth(anchos[i]);
        String[] elegida = {null};
        DefaultTableCellRenderer rend = new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable tb, Object v, boolean s, boolean f, int fila, int col) {
                super.getTableCellRendererComponent(tb, v, s, f, fila, col);
                String txt = v == null ? "" : v.toString();
                String banda = String.valueOf(tb.getValueAt(fila, 0));
                if (!s) setBackground(banda.equals(elegida[0]) ? new Color(58, 47, 18) : fila % 2 == 1 ? LibroGuardiaUI.TEMA_FONDO_2 : LibroGuardiaUI.TEMA_FONDO);
                setFont(new Font("Arial", col == 0 ? Font.BOLD : Font.PLAIN, 12));
                Color c = LibroGuardiaUI.TEMA_TEXTO;
                if (col == 0) { int k = Arrays.asList(BANDAS).indexOf(banda); if (k >= 0) c = COLORES[k]; }
                else if (txt.contains("Muy abierta") || txt.startsWith("Posible") || txt.startsWith("Buena") || txt.startsWith("Esporádica")) c = new Color(95, 211, 138);
                else if (txt.contains("Abierta") || txt.startsWith("Regular")) c = new Color(255, 213, 79);
                else if (txt.contains("Floja") || txt.startsWith("Difícil") || txt.startsWith("Mala")) c = new Color(255, 138, 101);
                else if (txt.startsWith("Solo digitales")) c = new Color(127, 176, 255);
                else if (txt.contains("Cerrada") || txt.equals("—")) c = new Color(122, 134, 152);
                if (!s) setForeground(c);
                setToolTipText(txt.contains("<br>") ? txt : null);
                return this;
            }
        };
        for (int i = 0; i < cab.length; i++) t.getColumnModel().getColumn(i).setCellRenderer(rend);
        JScrollPane spT = new JScrollPane(t);
        spT.setPreferredSize(new Dimension(LibroGuardiaUI.PANTALLA_PEQUENA ? 560 : 650, 13 * 34 + 26));

        // ---- Mapa
        MapaPropagacion mapa = new MapaPropagacion(casa);
        mapa.setPreferredSize(new Dimension(LibroGuardiaUI.PANTALLA_PEQUENA ? 520 : 760, LibroGuardiaUI.PANTALLA_PEQUENA ? 260 : 380));
        t.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int f = t.rowAtPoint(e.getPoint());
                if (f < 0) return;
                String b = String.valueOf(t.getValueAt(f, 0));
                elegida[0] = b.equals(elegida[0]) ? null : b;
                if (refrescar[0] != null) refrescar[0].run();
            }
        });
        JLabel ayuda = new JLabel("<html>Pincha una banda para verla sola en el mapa. El número es cuántas señales hay.<br>"
                + "<b>Fonía</b>: los anuncios en SSB del clúster y un cálculo con la fuerza de las señales de FT8 "
                + "(si llegan fuertes, la voz también pasa). Es orientativo.</html>");
        ayuda.setFont(new Font("Arial", Font.PLAIN, 11));
        JLabel creditos = new JLabel("<html>Datos de PSK Reporter, de Philip Gladstone · previsión de N0NBH (hamqsl.com) · anuncios de los clústeres · mapa MUF de KC2G en su web.</html>");
        creditos.setFont(new Font("Arial", Font.PLAIN, 11));

        JPanel izq = new JPanel(new BorderLayout(0, 6));
        izq.add(spT, BorderLayout.CENTER);
        izq.add(ayuda, BorderLayout.SOUTH);
        JPanel der = new JPanel(new BorderLayout(0, 6));
        der.add(mapa, BorderLayout.CENTER);
        der.add(lPrev, BorderLayout.SOUTH);
        JPanel estado = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
        estado.add(lPsk);
        estado.add(lClu);
        JPanel arriba = new JPanel(new BorderLayout(0, 6));
        arriba.add(estado, BorderLayout.NORTH);
        arriba.add(botones, BorderLayout.CENTER);
        JPanel centro = new JPanel(new BorderLayout(12, 0));
        centro.add(izq, BorderLayout.WEST);
        centro.add(der, BorderLayout.CENTER);
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.add(arriba, BorderLayout.NORTH);
        p.add(centro, BorderLayout.CENTER);
        p.add(creditos, BorderLayout.SOUTH);

        // ---- Conexión a PSK Reporter (solo mientras la ventana está abierta)
        Mqtt[] mqtt = {null};
        if (miPais > 0) {
            String id = "Bitacora26-" + (hf.isEmpty() ? "SWL" : hf.replaceAll("[^A-Z0-9]", "")) + "-" + Integer.toHexString(new Random().nextInt(0x10000));
            List<String> temas = List.of("pskr/filter/v2/+/+/+/+/+/+/" + miPais + "/+", "pskr/filter/v2/+/+/+/+/+/+/+/" + miPais);
            mqtt[0] = new Mqtt(System.getProperty("b26.mqtt", "mqtt.pskreporter.info"), 1883, 1884, id, temas, (tema, json) -> {
                String sq = campo(json, "sq");
                if (!sq.isEmpty() && !vistas.add(sq)) return;   // repetida (si encaja en los dos temas)
                if (vistas.size() > 200_000) synchronized (vistas) { Iterator<String> it = vistas.iterator(); for (int i = 0; i < 50_000 && it.hasNext(); i++) { it.next(); it.remove(); } }
                Senal s = senalDe(tema, json, miPais);
                if (s == null) return;
                synchronized (senales) {
                    senales.add(s);
                    recibidas[0]++;
                    if (senales.size() > 150_000) senales.subList(0, 30_000).clear();
                }
            }, txt -> SwingUtilities.invokeLater(() -> {
                boolean ok = txt.equals("conectado");
                lPsk.setText((ok ? "● " : "○ ") + "PSK Reporter: " + txt);
                lPsk.setForeground(ok ? new Color(95, 211, 138) : new Color(255, 138, 101));
            }));
            mqtt[0].start();
        } else {
            lPsk.setText("○ PSK Reporter: pon tu indicativo en Mi Estación → Operador");
            lPsk.setForeground(new Color(255, 138, 101));
        }
        if (casa == null) lPrev.setText("Pon tu locator en Mi Estación → Operador para ver las distancias y tu sitio en el mapa.");

        // ---- Refresco cada 3 segundos
        Thread[] prevHilo = {null};
        refrescar[0] = () -> {
            long ahora = System.currentTimeMillis();
            int minutos = mins[sel[1]];
            String modo = sel[2] == 0 ? "TODOS" : modos[sel[2]];
            boolean salen = sel[0] == 0;
            // Anuncios de los clústeres (los que el programa ya recibe), oídos desde mi continente
            Map<String, Integer> ssb = new HashMap<>(), cw = new HashMap<>();
            List<ClustersDX.Aviso> avisos = new ArrayList<>();
            try { avisos = app.cluster.avisosRecientes(); } catch (Exception ignored) { }
            for (ClustersDX.Aviso a : avisos) {
                if (a.ms() < ahora - minutos * 60_000L || a.banda() == null) continue;
                String[] pa = LibroGuardiaUI.paisDeIndicativo(a.avisa(), a.banda());
                if (!miContinente.isEmpty() && (pa == null || !miContinente.equals(ClustersDX.continente(pa[1])))) continue;
                String md = a.modo() == null ? "" : a.modo().toUpperCase(Locale.ROOT);
                if (md.equals("SSB") || md.equals("LSB") || md.equals("USB")) ssb.merge(a.banda(), 1, Integer::sum);
                else if (md.equals("CW") && (modo.equals("TODOS") || modo.equals("CW"))) cw.merge(a.banda(), 1, Integer::sum);
            }
            lClu.setText(avisos.isEmpty() ? "○ Clúster: abre el Cluster (botón CLUSTER) para contar los anuncios de fonía"
                    : "● Clúster: " + avisos.size() + " anuncios en los últimos 30 min");
            lClu.setForeground(avisos.isEmpty() ? new Color(154, 165, 181) : new Color(95, 211, 138));
            List<Senal> copia;
            synchronized (senales) { copia = new ArrayList<>(senales); }
            List<Fila> filas = calcular(copia, ahora, minutos, salen, modo, casa, ssb, cw, previsionCache);
            m.setRowCount(0);
            for (Fila f : filas) {
                m.addRow(new Object[]{f.banda(), f.estadoDigital() + (f.digital() > 0 ? "  " + f.digital() : ""),
                        f.estadoCw() + (f.cw() > 0 ? "  " + f.cw() : ""),
                        f.notaFonia().isEmpty() ? f.fonia() : "<html>" + f.fonia() + "<br><font size=-2 color='#9aa5b5'>" + f.notaFonia() + "</font></html>",
                        f.prevision(), f.masLejos()});
            }
            if (mqtt[0] != null && mqtt[0].conectado) lPsk.setText("● PSK Reporter: conectado · " + recibidas[0] + " señales recibidas");
            // Mapa: líneas de las señales de la ventana de tiempo elegida
            List<double[]> lineas = new ArrayList<>();
            List<Color> colores = new ArrayList<>();
            int max = 1500;
            for (int i = copia.size() - 1; i >= 0 && lineas.size() < max; i--) {
                Senal s = copia.get(i);
                if (s.ms() < ahora - minutos * 60_000L) break;
                if (!(salen ? s.salen() : s.oyen())) continue;
                if (!modo.equals("TODOS") && !modo.equals(s.modo())) continue;
                if (elegida[0] != null && !elegida[0].equals(s.banda())) continue;
                double[] a = LibroGuardiaUI.gridALatLon(s.txLoc()), b = LibroGuardiaUI.gridALatLon(s.rxLoc());
                if (a == null || b == null) continue;
                int k = Arrays.asList(BANDAS).indexOf(s.banda());
                lineas.add(new double[]{a[0], a[1], b[0], b[1]});
                colores.add(k >= 0 ? COLORES[k] : Color.LIGHT_GRAY);
            }
            mapa.poner(lineas, colores, elegida[0]);
            if (casa != null) {
                String r = previsionResumen;
                lPrev.setText(r.isEmpty() ? "Previsión de N0NBH: cargando…" : "Previsión de N0NBH (" + (esDeDia(casa) ? "de día" : "de noche") + "): " + r);
            }
            t.repaint();
            if ((prevHilo[0] == null || !prevHilo[0].isAlive()) && (previsionCache == null || ahora - previsionMs > 60 * 60_000L)) {
                prevHilo[0] = new Thread(() -> leerPrevision(esDeDia(casa)), "PrevisionN0NBH");
                prevHilo[0].setDaemon(true);
                prevHilo[0].start();
            }
        };
        refrescar[0].run();
        javax.swing.Timer tm = new javax.swing.Timer(3000, e -> refrescar[0].run());
        tm.start();
        Utilidades.alCerrar(p, () -> {   // al cerrar la ventana se deja de escuchar a PSK Reporter
            tm.stop();
            if (mqtt[0] != null) mqtt[0].parar();
        });
        return p;
    }

    private static String nombrePais(String entidad) {
        return switch (entidad) {
            case "Spain" -> "España";
            case "Canary Islands" -> "Canarias";
            case "Balearic Islands" -> "Baleares";
            case "Ceuta & Melilla", "Ceuta and Melilla" -> "Ceuta y Melilla";
            default -> entidad;
        };
    }

    /** Mapamundi (los mismos contornos que el mapa del programa) con una línea por señal. */
    static final class MapaPropagacion extends JPanel {
        private static Path2D.Float tierra;
        private final double[] casa;
        private List<double[]> lineas = List.of();
        private List<Color> colores = List.of();
        private String banda;

        MapaPropagacion(double[] casa) {
            this.casa = casa;
            setBackground(new Color(11, 26, 46));
            cargar();
        }

        void poner(List<double[]> l, List<Color> c, String banda) {
            this.lineas = l; this.colores = c; this.banda = banda;
            repaint();
        }

        private static synchronized void cargar() {
            if (tierra != null) return;
            tierra = new Path2D.Float(Path2D.WIND_EVEN_ODD);
            try (InputStream is = Propagacion.class.getResourceAsStream("/mapa_mundo.dat.gz")) {
                if (is == null) return;
                BufferedReader br = new BufferedReader(new InputStreamReader(new java.util.zip.GZIPInputStream(is), StandardCharsets.US_ASCII));
                for (String l; (l = br.readLine()) != null; ) {
                    if (l.length() < 3 || l.charAt(0) != 'T') continue;
                    String[] pts = l.substring(2).split(" ");
                    for (int i = 0; i < pts.length; i++) {
                        int coma = pts[i].indexOf(',');
                        if (coma < 0) continue;
                        float lon = Integer.parseInt(pts[i].substring(0, coma)) / 100f, lat = Integer.parseInt(pts[i].substring(coma + 1)) / 100f;
                        if (i == 0) tierra.moveTo(lon, -lat); else tierra.lineTo(lon, -lat);
                    }
                    tierra.closePath();
                }
            } catch (Exception ignored) { }
        }

        @Override protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            // Proyección sencilla: longitud -180..180, latitud 82..-58
            double sx = w / 360.0, sy = h / 140.0;
            java.awt.geom.AffineTransform at = new java.awt.geom.AffineTransform();
            at.translate(0, 0);
            at.scale(sx, sy);
            at.translate(180, 82);
            g.setColor(new Color(34, 50, 74));
            Shape s = at.createTransformedShape(tierra);
            g.fill(s);
            g.setColor(new Color(52, 73, 106));
            g.draw(s);
            g.setStroke(new BasicStroke(1.1f));
            for (int i = 0; i < lineas.size(); i++) {
                double[] l = lineas.get(i);
                int x1 = (int) ((l[1] + 180) * sx), y1 = (int) ((82 - l[0]) * sy), x2 = (int) ((l[3] + 180) * sx), y2 = (int) ((82 - l[2]) * sy);
                Color c = colores.get(i);
                g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 150));
                g.drawLine(x1, y1, x2, y2);
                g.fillOval(x2 - 2, y2 - 2, 5, 5);
            }
            if (casa != null) {
                int x = (int) ((casa[1] + 180) * sx), y = (int) ((82 - casa[0]) * sy);
                g.setColor(LibroGuardiaUI.TEMA_AMBAR);
                g.fillOval(x - 5, y - 5, 10, 10);
                g.setColor(Color.BLACK);
                g.drawOval(x - 5, y - 5, 10, 10);
            }
            g.setFont(new Font("Arial", Font.BOLD, 11));
            g.setColor(new Color(154, 165, 181));
            g.drawString(banda == null ? "Todas las bandas · " + lineas.size() + " señales" : "Solo " + banda + " · " + lineas.size() + " señales", 8, h - 8);
            g.dispose();
        }
    }
}
