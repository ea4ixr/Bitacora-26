import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Cuadrícula pequeña de "bandas y modos trabajados" que va debajo del mapa (2.46; antes, encima de la tabla).
 * Al escribir un indicativo en el contacto, o al seleccionar un contacto del log, marca en verde
 * las bandas y modos (PH = fonía, CW, DIG = digitales) en los que ya se ha hecho contacto con ese indicativo.
 * Solo lee la base de datos: no cambia nada.
 * 2.63: con el ratón encima de una casilla marcada sale un banner con las veces, los modos y las fechas (BannerTrabajado).
 */
class PanelTrabajado extends JComponent {

    static final String[] BANDAS = {"160m", "80m", "60m", "40m", "30m", "20m", "17m", "15m", "12m", "10m", "6m", "2m", "70cm", "CB"};
    static final String[] ETIQ_BANDAS = {"160", "80", "60", "40", "30", "20", "17", "15", "12", "10", "6", "2", "70", "CB"};
    static final String[] MODOS = {"PH", "CW", "DIG"};

    // En pantallas pequeñas (portátiles) la cuadrícula es más baja, para que la tabla de contactos suba
    private static final boolean PEQ = LibroGuardiaUI.PANTALLA_PEQUENA;
    private static final int ANCHO_ETIQ = PEQ ? 30 : 29, CELDA_H = PEQ ? 10 : 14, HUECO = PEQ ? 2 : 3,
            ALTO_CABECERA = PEQ ? 12 : 16, MARGEN = 1;
    private static final Color VERDE = new Color(20, 200, 20);
    // Fonía: un color por tipo (si hay varios, la casilla se reparte en franjas)
    static final String[] TIPOS_FONIA = {"SSB", "AM", "FM", "DV"};
    static final String[] NOMBRES_FONIA = {"SSB", "AM", "FM", "Voz digital"};
    static final Color[] COLORES_FONIA = {VERDE, new Color(255, 150, 30), new Color(60, 150, 255), new Color(190, 110, 255)};
    private static final Color CELDA_VACIA = new Color(52, 60, 76);
    private static final Color BORDE_CELDA = new Color(125, 140, 165);

    private final LibroGuardiaUI app;
    private String indicativo = "";
    private Map<String, Integer> trabajados = new HashMap<>();   // "40m|PH" -> nº de contactos
    private List<Hecho> hechos = new ArrayList<>();   // 2.63: esos contactos, del más nuevo al más antiguo
    private BannerTrabajado banner;
    private String enBanner = "";   // casilla que se está enseñando ("" = ninguna)

    /** Un contacto con el indicativo que se mira (fecha y hora, en UTC, como están guardadas). En las actividades de PUNTOS puede valer por varios. */
    record Hecho(String banda, String grupo, String modo, String fecha, String hora, int veces) {
        long orden() {
            try { return LocalDateTime.of(LocalDate.parse(fecha.trim(), DIA), LocalTime.parse(hora.trim().length() > 5 ? hora.trim().substring(0, 5) : hora.trim())).toEpochSecond(ZoneOffset.UTC); }
            catch (Exception e) { return Long.MIN_VALUE; }
        }
    }
    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private final Timer espera;
    private String pendiente = "";
    private int peticion = 0;

    PanelTrabajado(LibroGuardiaUI app) {
        this.app = app;
        setOpaque(false);
        int h = MARGEN * 2 + ALTO_CABECERA + MODOS.length * (CELDA_H + HUECO);
        setPreferredSize(new Dimension(300, h));   // el ancho lo da el mapa: las casillas se reparten el sitio
        setMinimumSize(new Dimension(200, h));
        setToolTipText("");   // activa los avisos por casilla
        // Pequeña espera para no consultar la base de datos a cada letra que se escribe
        espera = new Timer(250, e -> buscarAhora(pendiente));
        espera.setRepeats(false);
        MouseAdapter raton = new MouseAdapter() {      // 2.63: el banner
            @Override public void mouseMoved(MouseEvent e) { verBanner(e.getPoint()); }
            @Override public void mouseDragged(MouseEvent e) { verBanner(e.getPoint()); }
            @Override public void mouseEntered(MouseEvent e) { verBanner(e.getPoint()); }
            @Override public void mouseExited(MouseEvent e) { verBanner(null); }
        };
        addMouseListener(raton);
        addMouseMotionListener(raton);
        addHierarchyListener(e -> { if (!isShowing()) verBanner(null); });
    }

    /** Casilla marcada que hay en ese punto: "40m|DIG" ("" = ninguna). */
    private String marcadaEn(Point p) {
        if (p == null || indicativo.isEmpty()) return "";
        for (int f = 0; f < MODOS.length; f++)
            for (int c = 0; c < BANDAS.length; c++)
                if (celda(c, f).contains(p)) { String k = BANDAS[c] + "|" + MODOS[f]; return trabajados.containsKey(k) ? k : ""; }
        return "";
    }

    /** 2.63: el banner de la casilla marcada que está debajo del ratón; se queda mientras el ratón siga en ella. */
    private void verBanner(Point p) {
        String k = isShowing() ? marcadaEn(p) : "";
        if (k.equals(enBanner)) return;
        enBanner = k;
        if (k.isEmpty()) { if (banner != null) banner.setVisible(false); return; }
        if (banner == null || banner.getOwner() != SwingUtilities.getWindowAncestor(this)) {
            if (banner != null) banner.dispose();
            banner = new BannerTrabajado(SwingUtilities.getWindowAncestor(this));
        }
        String[] w = k.split("\\|");
        Rectangle r = null;
        for (int c = 0; c < BANDAS.length; c++) if (BANDAS[c].equals(w[0])) r = celda(c, MODOS.length - 1);
        banner.poner(app, indicativo, w[0], w[1], hechos);
        Point a = getLocationOnScreen();
        // debajo de toda la cuadrícula (si no cabe, encima): así no tapa las otras casillas
        banner.colocar(new Rectangle(a.x + r.x, a.y + MARGEN, r.width, r.y + r.height - MARGEN), getGraphicsConfiguration());
        banner.setVisible(true);
    }

    /** Han cambiado los datos: si el ratón sigue encima, el banner se pone al día. */
    private void repasarBanner() {
        enBanner = "";
        if (banner != null) banner.setVisible(false);
        verBanner(getMousePosition());
    }

    /** Muestra lo trabajado con este indicativo (vacío = cuadrícula limpia). */
    void mostrar(String ind) {
        pendiente = ind == null ? "" : ind.trim().toUpperCase();
        espera.restart();
    }

    private void buscarAhora(String ind) {
        final int miPeticion = ++peticion;
        if (ind.isEmpty()) {
            indicativo = "";
            trabajados = new HashMap<>();
            hechos = new ArrayList<>();
            repaint();
            repasarBanner();
            return;
        }
        final boolean vistaRC = app.radioclub != null && app.radioclub.esVistaRadioclubSeleccionada();
        final String operador = LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual;
        List<Hecho> lista = new ArrayList<>();
        new SwingWorker<Map<String, Integer>, Void>() {
            @Override protected Map<String, Integer> doInBackground() throws Exception {
                Map<String, Integer> r = new HashMap<>();
                String sql = "SELECT COALESCE(banda,''), COALESCE(modo,''), COALESCE(fecha,''), COALESCE(hora,''), COALESCE(num_contactos,1) FROM qsos WHERE UPPER(indicativo) = ? AND "
                        + (vistaRC ? "radioclub = 1" : "operador = ?");
                try (Connection c = LibroGuardiaUI.DatabaseManager.conectar();
                     PreparedStatement ps = c.prepareStatement(sql)) {
                    ps.setString(1, ind);
                    if (!vistaRC) ps.setString(2, operador);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            String b = normalizarBanda(rs.getString(1));
                            String m = grupoModo(rs.getString(2));
                            if (b == null || m == null) continue;
                            r.merge(b + "|" + m, 1, Integer::sum);
                            lista.add(new Hecho(b, m, rs.getString(2).trim().toUpperCase(), rs.getString(3), rs.getString(4), Math.max(1, rs.getInt(5))));
                            if (m.equals("PH")) r.merge(b + "|PH|" + tipoFonia(rs.getString(2)), 1, Integer::sum);
                        }
                    }
                }
                lista.sort((x, y) -> Long.compare(y.orden(), x.orden()));
                return r;
            }
            @Override protected void done() {
                if (miPeticion != peticion) return;   // ya se pidió otro indicativo después
                try { trabajados = get(); hechos = lista; } catch (Exception ex) { trabajados = new HashMap<>(); hechos = new ArrayList<>(); }
                indicativo = ind;
                repaint();
                repasarBanner();
            }
        }.execute();
    }

    /** "40m", "40", "40M" -> "40m"; "70cm" -> "70cm"; "CB" o "11m" -> "CB". Otra banda -> null. */
    static String normalizarBanda(String banda) {
        if (banda == null) return null;
        String b = banda.trim().toLowerCase();
        if (b.isEmpty()) return null;
        if (b.equals("cb") || b.equals("11m") || b.equals("11")) return "CB";
        if (!b.endsWith("m")) b = b + "m";
        for (String x : BANDAS) if (x.equalsIgnoreCase(b)) return x;
        return null;
    }

    static String nombreGrupo(String g) { return g.equals("PH") ? "Fonía" : g.equals("DIG") ? "Digitales" : "CW"; }

    /** Fonía (PH), CW o digitales (DIG). */
    static String grupoModo(String modo) {
        if (modo == null) return null;
        String m = modo.trim().toUpperCase();
        if (m.isEmpty()) return null;
        if (m.startsWith("CW")) return "CW";
        switch (m) {
            case "LSB": case "USB": case "SSB": case "AM": case "FM": case "PH": case "PHONE":
            case "DV": case "DMR": case "C4FM": case "DSTAR": case "DIGITALVOICE":
                return "PH";
            default:
                return "DIG";
        }
    }

    /** SSB (LSB/USB/SSB/PH), AM, FM o DV (voz digital: DMR, C4FM, D-STAR...). */
    static String tipoFonia(String modo) {
        String m = modo == null ? "" : modo.trim().toUpperCase();
        if (m.equals("AM")) return "AM";
        if (m.equals("FM")) return "FM";
        if (m.equals("DV") || m.equals("DMR") || m.equals("C4FM") || m.equals("DSTAR") || m.equals("DIGITALVOICE")) return "DV";
        return "SSB";
    }

    private Rectangle celda(int col, int fila) {
        Insets m = getInsets();   // 2.46: el margen de los lados
        int libre = getWidth() - m.left - m.right - MARGEN * 2 - ANCHO_ETIQ + HUECO, n = BANDAS.length;
        int x = libre * col / n, sig = libre * (col + 1) / n;
        int y = MARGEN + ALTO_CABECERA + fila * (CELDA_H + HUECO);
        return new Rectangle(m.left + MARGEN + ANCHO_ETIQ + x, y, sig - x - HUECO, CELDA_H);
    }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Color texto = UIManager.getColor("Label.foreground");
        if (texto == null) texto = Color.LIGHT_GRAY;

        // Cabecera: bandas
        g.setFont(new Font("Arial", Font.BOLD, PEQ ? 10 : 11));
        FontMetrics fm = g.getFontMetrics();
        g.setColor(texto);
        for (int i = 0; i < ETIQ_BANDAS.length; i++) {
            Rectangle r = celda(i, 0);
            String s = ETIQ_BANDAS[i];
            g.drawString(s, r.x + (r.width - fm.stringWidth(s)) / 2, MARGEN + ALTO_CABECERA - 4);
        }
        // Filas: PH / CW / DIG
        g.setFont(new Font("Arial", Font.BOLD, PEQ ? 10 : 12));
        fm = g.getFontMetrics();
        for (int f = 0; f < MODOS.length; f++) {
            Rectangle r0 = celda(0, f);
            g.setColor(texto);
            g.drawString(MODOS[f], getInsets().left + MARGEN + 1, r0.y + (CELDA_H + fm.getAscent()) / 2 - 1);
            for (int c = 0; c < BANDAS.length; c++) {
                Rectangle r = celda(c, f);
                boolean hecho = trabajados.containsKey(BANDAS[c] + "|" + MODOS[f]);
                g.setColor(hecho ? VERDE : CELDA_VACIA);
                g.fillRect(r.x, r.y, r.width, r.height);
                if (hecho && MODOS[f].equals("PH")) {
                    java.util.List<Color> cs = new java.util.ArrayList<>();
                    for (int t = 0; t < TIPOS_FONIA.length; t++)
                        if (trabajados.containsKey(BANDAS[c] + "|PH|" + TIPOS_FONIA[t])) cs.add(COLORES_FONIA[t]);
                    for (int k = 0; k < cs.size(); k++) {
                        int x0 = r.x + r.width * k / cs.size(), x1 = r.x + r.width * (k + 1) / cs.size();
                        g.setColor(cs.get(k));
                        g.fillRect(x0, r.y, x1 - x0, r.height);
                    }
                }
                g.setColor(hecho ? new Color(20, 30, 40) : BORDE_CELDA);
                g.drawRect(r.x, r.y, r.width - 1, r.height - 1);
            }
        }
        g.dispose();
    }

    @Override public String getToolTipText(MouseEvent e) {
        if (indicativo.isEmpty())
            return "Bandas y modos trabajados: escribe un indicativo o selecciona un contacto del log";
        for (int f = 0; f < MODOS.length; f++)
            for (int c = 0; c < BANDAS.length; c++)
                if (celda(c, f).contains(e.getPoint())) {
                    if (trabajados.containsKey(BANDAS[c] + "|" + MODOS[f])) return null;      // 2.63: lo cuenta el banner
                    return indicativo + "  ·  " + BANDAS[c] + "  ·  " + nombreGrupo(MODOS[f]) + ":  sin contacto";
                }
        return trabajados.isEmpty() ? indicativo + ": sin contactos en este log"
                : "<html>" + indicativo + ": casillas de color = bandas y modos ya trabajados.<br>"
                + "Fonía (PH): <font color='#14c814'>■</font> SSB · <font color='#ff961e'>■</font> AM · "
                + "<font color='#3c96ff'>■</font> FM · <font color='#be6eff'>■</font> voz digital</html>";
    }
}
