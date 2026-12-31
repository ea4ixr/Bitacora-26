import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

/**
 * 2.75: el mapa de los aviones: cada uno en su sitio, mirando hacia donde va, sobre el mapa de OpenStreetMap (sin internet, el contorno del mundo).
 * Se arrastra, se acerca con la rueda y, al pinchar en un avión, se elige. Entre dato y dato, cada avión sigue avanzando con su velocidad.
 */
final class MapaAviones extends JPanel {
    private static final Color AMARILLO = new Color(255, 205, 45), ROJO = new Color(232, 58, 45), BORDE = new Color(45, 40, 25), RASTRO = new Color(170, 60, 200), RUTA = new Color(40, 90, 200);
    private static final int MIN = 3, MAX = 14;
    private static final Path2D.Double AVION = figura(new double[][]{{0, -12}, {1.3, -10.6}, {1.7, -8}, {1.7, -3.6}, {11.5, 3.2}, {11.5, 5}, {1.7, 2.2}, {1.4, 7.4}, {4.6, 10}, {4.6, 11.4}, {0, 10.3}}),
            AVIONETA = figura(new double[][]{{0, -8.5}, {1.2, -7.6}, {1.3, -4.6}, {9.5, -4.2}, {9.5, -1.8}, {1.3, -1.6}, {0.8, 5}, {3.6, 5.6}, {3.6, 7.2}, {0, 7}}),
            CUERPO = figura(new double[][]{{0, -7}, {2, -5.8}, {2.6, -3}, {2.2, 0}, {0.7, 2}, {0.6, 9}, {2.4, 9.4}, {2.4, 10.4}, {0, 10.4}});

    /** Media figura, por la derecha; la otra media es igual. */
    private static Path2D.Double figura(double[][] p) {
        Path2D.Double s = new Path2D.Double();
        s.moveTo(p[0][0], p[0][1]);
        for (int i = 1; i < p.length; i++) s.lineTo(p[i][0], p[i][1]);
        for (int i = p.length - 1; i >= 0; i--) s.lineTo(-p[i][0], p[i][1]);
        s.closePath();
        return s;
    }

    Collection<Avion> aviones = List.of();
    Avion elegido;
    /** La ruta del elegido, si se sabe y cuadra. */
    FichaAvion ficha;
    double[] yo;
    String miNombre = "", datos = "", aviso = "";
    Consumer<Avion> alElegir = a -> { };
    Consumer<DatosAviones.Aeropuerto> alAeropuerto = a -> { };
    Runnable alMover = () -> { };
    /** El aeropuerto que se está oyendo. */
    DatosAviones.Aeropuerto aeropuerto;

    private int zoom = 7;
    private double cx, cy;
    private Point desde;
    private boolean arrastrado = false, puesto = false;
    private Avion encima;

    MapaAviones() {
        super(new BorderLayout());
        setBackground(new Color(170, 206, 226));
        setBorder(BorderFactory.createLineBorder(EstiloB26.LINEA));
        setPreferredSize(new Dimension(560, 360));
        JPanel b = new JPanel(new GridLayout(3, 1, 0, 4)), p = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        b.setOpaque(false);
        p.setOpaque(false);
        b.add(boton("+", "Acercar", e -> acercar(1, getWidth() / 2.0, getHeight() / 2.0)));
        b.add(boton("−", "Alejar", e -> acercar(-1, getWidth() / 2.0, getHeight() / 2.0)));
        b.add(boton("⌂", "Volver a tu casa", e -> aCasa()));
        p.add(b);
        add(p, BorderLayout.EAST);
        MouseAdapter r = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { if (SwingUtilities.isLeftMouseButton(e)) { desde = e.getPoint(); arrastrado = false; } }
            @Override public void mouseDragged(MouseEvent e) {
                if (desde == null) return;
                if (!arrastrado && desde.distance(e.getPoint()) < 4) return;
                arrastrado = true;
                setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                cx -= e.getX() - desde.x;
                cy -= e.getY() - desde.y;
                desde = e.getPoint();
                ajustar();
                repaint();
            }
            @Override public void mouseReleased(MouseEvent e) { desde = null; setCursor(Cursor.getDefaultCursor()); if (arrastrado) alMover.run(); }
            @Override public void mouseClicked(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e) || arrastrado) return;
                Avion a = enEl(e.getX(), e.getY());
                if (a == null) { DatosAviones.Aeropuerto p = pista(e.getX(), e.getY()); if (p != null) { alAeropuerto.accept(p); return; } }
                alElegir.accept(a);
            }
            @Override public void mouseWheelMoved(MouseWheelEvent e) { acercar(e.getWheelRotation() < 0 ? 1 : -1, e.getX(), e.getY()); }
            @Override public void mouseMoved(MouseEvent e) {
                Avion a = enEl(e.getX(), e.getY());
                DatosAviones.Aeropuerto p = a == null ? pista(e.getX(), e.getY()) : null;
                setCursor(Cursor.getPredefinedCursor(a == null && p == null ? Cursor.DEFAULT_CURSOR : Cursor.HAND_CURSOR));
                setToolTipText(a != null ? cartel(a) : p != null ? p.oaci() + " · " + p.nombre() + (p.frecuencias().isEmpty() ? "" : ": pincha para oírlo") : null);
                if (a != encima) { encima = a; repaint(); }
            }
        };
        addMouseListener(r);
        addMouseMotionListener(r);
        addMouseWheelListener(r);
    }
    private static JButton boton(String t, String que, ActionListener a) {
        JButton b = new JButton(t);
        b.setFont(new Font("Dialog", Font.BOLD, 17));
        b.setMargin(new Insets(0, 0, 0, 0));
        b.setPreferredSize(new Dimension(34, 32));
        b.setToolTipText(que);
        b.setFocusable(false);
        b.addActionListener(a);
        return b;
    }
    private static String cartel(Avion a) {
        StringJoiner j = new StringJoiner(" · ");
        j.add(a.nombre());
        String m = DatosAviones.modelo(a.tipo).isEmpty() ? a.modelo : DatosAviones.modelo(a.tipo);
        if (!m.isEmpty()) j.add(m);
        if (a.suelo) j.add("en tierra"); else if (a.altura != Avion.NO_SE) j.add(metros(a.altura));
        if (!Double.isNaN(a.velocidad)) j.add(Math.round(a.velocidad * 1.852) + " km/h");
        return j.toString();
    }
    static String metros(int pies) { return miles(Math.round(pies * 0.3048 / 10) * 10) + " m"; }
    static String miles(long n) { return String.format(Locale.of("es"), "%,d", n).replace('\u00a0', '.'); }

    // ------------------------------------------------------------------ la vista
    private static double lado(int z) { return 256.0 * (1 << z); }
    private static double[] punto(double lat, double lon, int z) {
        double s = lado(z), la = Math.toRadians(Math.max(-85, Math.min(85, lat)));
        return new double[]{(lon + 180) / 360 * s, (1 - Math.log(Math.tan(la) + 1 / Math.cos(la)) / Math.PI) / 2 * s};
    }
    private static double[] grados(double x, double y, int z) { double s = lado(z); return new double[]{Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * y / s)))), ((x / s * 360 - 180) % 360 + 540) % 360 - 180}; }
    private Point2D.Double en(double lat, double lon) {
        double[] p = punto(lat, lon, zoom);
        double s = lado(zoom), dx = p[0] - cx;
        dx -= Math.round(dx / s) * s;
        return new Point2D.Double(getWidth() / 2.0 + dx, getHeight() / 2.0 + p[1] - cy);
    }
    void mirar(double lat, double lon, int z) {
        zoom = Math.max(MIN, Math.min(MAX, z));
        double[] p = punto(lat, lon, zoom);
        cx = p[0];
        cy = p[1];
        puesto = true;
        ajustar();
        alMover.run();
        repaint();
    }
    void aCasa() { if (yo != null) mirar(yo[0], yo[1], 8); else mirar(40.2, -3.7, 6); }
    boolean puesto() { return puesto; }
    int zoom() { return zoom; }
    /** El centro y hasta dónde se ve: {lat, lon, km}. */
    double[] vista() {
        double[] c = grados(cx, cy, zoom), e = grados(cx + Math.max(200, getWidth()) / 2.0, cy - Math.max(150, getHeight()) / 2.0, zoom);
        return new double[]{c[0], c[1], Avion.distancia(c[0], c[1], e[0], e[1])};
    }
    private void acercar(int de, double x, double y) {
        int z = Math.max(MIN, Math.min(MAX, zoom + de));
        if (z == zoom) return;
        double k = lado(z) / lado(zoom), mx = x - getWidth() / 2.0, my = y - getHeight() / 2.0;
        cx = (cx + mx) * k - mx;
        cy = (cy + my) * k - my;
        zoom = z;
        ajustar();
        alMover.run();
        repaint();
    }
    private void ajustar() {
        double s = lado(zoom), h = getHeight() / 2.0;
        cx = (cx % s + s) % s;
        cy = s <= 2 * h ? s / 2 : Math.max(h, Math.min(s - h, cy));
    }
    /** Dónde estará ahora, si sigue igual. */
    private Point2D.Double ahora(Avion a, long ya) {
        double s = Math.min(45, Math.max(0, (ya - a.vistoPos) / 1000.0));
        if (Double.isNaN(a.velocidad) || Double.isNaN(a.rumbo) || a.suelo || s < 0.3) return en(a.lat, a.lon);
        double km = a.velocidad * 1.852 / 3600 * s, r = Math.toRadians(a.rumbo);
        return en(a.lat + km / 111.2 * Math.cos(r), a.lon + km / 111.2 * Math.sin(r) / Math.cos(Math.toRadians(a.lat)));
    }
    private Avion enEl(double x, double y) {
        long ya = System.currentTimeMillis();
        Avion m = null;
        double d = 15;
        for (Avion a : aviones) { if (!a.hayPosicion()) continue; double q = ahora(a, ya).distance(x, y) - (a == elegido ? 2 : 0); if (q < d) { d = q; m = a; } }
        return m;
    }
    private boolean seVe(DatosAviones.Aeropuerto a) { return a == aeropuerto || a.grande() == 3 && zoom >= 6 || a.grande() == 2 && zoom >= 8 || zoom >= 10; }
    private DatosAviones.Aeropuerto pista(double x, double y) {
        DatosAviones.Aeropuerto m = null;
        double d = 9;
        for (DatosAviones.Aeropuerto a : DatosAviones.aeropuertos()) { if (!seVe(a)) continue; double q = en(a.lat(), a.lon()).distance(x, y); if (q < d) { d = q; m = a; } }
        return m;
    }

    // ------------------------------------------------------------------ pintar
    @Override protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        if (!puesto) aCasa();
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        int w = getWidth(), h = getHeight();
        fondo(g, w, h);
        long ya = System.currentTimeMillis();
        if (yo != null) circulos(g);
        pistas(g, w, h);
        if (yo != null) casa(g);
        if (elegido != null && elegido.hayPosicion()) recorrido(g, ya);
        int caben = 0;
        for (Avion a : aviones) if (a.hayPosicion()) { Point2D.Double p = ahora(a, ya); if (p.x > 0 && p.y > 0 && p.x < w && p.y < h) caben++; }
        boolean nombres = caben <= 70;
        for (Avion a : aviones) if (a.hayPosicion() && a != elegido && a != encima) avion(g, a, ahora(a, ya), nombres, w, h);
        if (encima != null && encima != elegido && encima.hayPosicion() && aviones.contains(encima)) avion(g, encima, ahora(encima, ya), true, w, h);
        if (elegido != null && elegido.hayPosicion()) avion(g, elegido, ahora(elegido, ya), true, w, h);
        String pie = "Mapa © OpenStreetMap" + (datos.isEmpty() ? "" : " · " + datos);
        letrero(g, pie, w - 6, h - 6, 11, Font.PLAIN, 2, new Color(40, 40, 40), new Color(255, 255, 255, 190));
        if (!aviso.isEmpty()) letrero(g, aviso, w / 2, 26, 14, Font.BOLD, 1, new Color(255, 200, 90), new Color(15, 20, 30, 215));
        g.dispose();
    }
    private static void letrero(Graphics2D g, String t, int x, int y, int cuerpo, int estilo, int lado, Color letra, Color fondo) {
        g.setFont(new Font("Arial", estilo, cuerpo));
        FontMetrics f = g.getFontMetrics();
        int an = f.stringWidth(t), x0 = lado == 0 ? x : lado == 1 ? x - an / 2 : x - an;
        g.setColor(fondo);
        g.fillRoundRect(x0 - 5, y - f.getAscent() - 1, an + 10, f.getHeight() + 2, 6, 6);
        g.setColor(letra);
        g.drawString(t, x0, y);
    }

    private void fondo(Graphics2D g, int w, int h) {
        double s = lado(zoom), ox = w / 2.0 - cx, oy = h / 2.0 - cy;
        int n = 1 << zoom, x0 = (int) Math.floor(-ox / 256), x1 = (int) Math.floor((w - ox) / 256), y0 = Math.max(0, (int) Math.floor(-oy / 256)), y1 = Math.min(n - 1, (int) Math.floor((h - oy) / 256));
        List<int[]> faltan = new ArrayList<>();
        List<BufferedImage> hay = new ArrayList<>();
        List<int[]> donde = new ArrayList<>();
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) {
            int vx = (x % n + n) % n;
            int[] p = {(int) Math.round(ox + x * 256.0), (int) Math.round(oy + y * 256.0), 0, 0, 256};
            BufferedImage im = trozo(zoom, vx, y);
            for (int k = 1; im == null && k <= 4 && zoom - k >= 1; k++) {      // mientras llega, un pedazo del de menos detalle
                im = LibroGuardiaUI.TeselasOsm.guardada(zoom - k, vx >> k, y >> k);
                if (im != null) { int l = 256 >> k; p[2] = (vx - (vx >> k << k)) * l; p[3] = (y - (y >> k << k)) * l; p[4] = l; }
            }
            if (im == null) faltan.add(p); else { hay.add(im); donde.add(p); }
        }
        Path2D.Float t = LibroGuardiaUI.MapaQso.contorno();
        if (!faltan.isEmpty() && t != null) {
            Shape antes = g.getClip();
            Area de = new Area();
            for (int[] p : faltan) de.add(new Area(new Rectangle(p[0], p[1], 256, 256)));
            g.clip(de);
            g.setColor(new Color(214, 218, 196));
            for (int copia = -1; copia <= 1; copia++) g.fill(tierra(t, ox + copia * s, oy, w, h));
            g.setClip(antes);
        }
        for (int i = 0; i < hay.size(); i++) { int[] p = donde.get(i); g.drawImage(hay.get(i), p[0], p[1], p[0] + 256, p[1] + 256, p[2], p[3], p[2] + p[4], p[3] + p[4], null); }
    }
    /** El mapa se vuelve a pintar a menudo: lo que no llega se pide otra vez, pero no más de una vez cada 15 s. */
    private final Map<String, Long> pedidos = new HashMap<>();
    private BufferedImage trozo(int z, int x, int y) {
        BufferedImage im = LibroGuardiaUI.TeselasOsm.guardada(z, x, y);
        if (im != null) return im;
        long ya = System.currentTimeMillis();
        String k = z + "/" + x + "/" + y;
        if (ya - pedidos.getOrDefault(k, 0L) < 15_000) return null;
        if (pedidos.size() > 3000) pedidos.clear();
        pedidos.put(k, ya);
        return LibroGuardiaUI.TeselasOsm.tesela(z, x, y, this);
    }
    private Path2D.Double tierraHecha;
    private int tierraZoom = -1;
    private Shape tierra(Path2D.Float t, double ox, double oy, int w, int h) {
        if (tierraZoom != zoom) {
            Path2D.Double d = new Path2D.Double(Path2D.WIND_EVEN_ODD);
            double[] c = new double[6];
            for (PathIterator it = t.getPathIterator(null); !it.isDone(); it.next()) {
                int q = it.currentSegment(c);
                if (q == PathIterator.SEG_CLOSE) { d.closePath(); continue; }
                double[] p = punto(-c[1], c[0], zoom);
                if (q == PathIterator.SEG_MOVETO) d.moveTo(p[0], p[1]); else d.lineTo(p[0], p[1]);
            }
            tierraHecha = d;
            tierraZoom = zoom;
        }
        return AffineTransform.getTranslateInstance(ox, oy).createTransformedShape(tierraHecha);
    }

    /** Lo lejos que está cada cosa de casa. */
    private void circulos(Graphics2D g) {
        g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1, new float[]{4, 5}, 0));
        double km = 40075 * Math.cos(Math.toRadians(yo[0])) / lado(zoom);      // lo que mide un punto de la pantalla
        int paso = 10;
        for (int p : new int[]{10, 20, 50, 100, 200, 500, 1000}) { paso = p; if (p / km > 70) break; }
        for (int k = 1; k <= 4; k++) {
            Path2D.Double c = new Path2D.Double();
            double d = paso * k / 6371.0, la = Math.toRadians(yo[0]);
            Point2D.Double arriba = null;
            for (int a = 0; a <= 360; a += 6) {
                double r = Math.toRadians(a), b = Math.asin(Math.sin(la) * Math.cos(d) + Math.cos(la) * Math.sin(d) * Math.cos(r)), l = yo[1] + Math.toDegrees(Math.atan2(Math.sin(r) * Math.sin(d) * Math.cos(la), Math.cos(d) - Math.sin(la) * Math.sin(b)));
                Point2D.Double p = en(Math.toDegrees(b), l);
                if (a == 0) { c.moveTo(p.x, p.y); arriba = p; } else c.lineTo(p.x, p.y);
            }
            g.setColor(new Color(40, 60, 110, 150));
            g.draw(c);
            letrero(g, paso * k + " km", (int) arriba.x, (int) arriba.y + 4, 10, Font.PLAIN, 1, new Color(40, 60, 110), new Color(255, 255, 255, 170));
        }
    }
    private void casa(Graphics2D g) {
        Point2D.Double p = en(yo[0], yo[1]);
        g.setColor(Color.WHITE);
        g.fill(new Ellipse2D.Double(p.x - 7, p.y - 7, 14, 14));
        g.setColor(new Color(30, 110, 220));
        g.fill(new Ellipse2D.Double(p.x - 5, p.y - 5, 10, 10));
        if (!miNombre.isEmpty()) letrero(g, miNombre, (int) p.x, (int) p.y + 21, 11, Font.BOLD, 1, Color.WHITE, new Color(30, 90, 190, 215));
    }
    private void pistas(Graphics2D g, int w, int h) {
        for (DatosAviones.Aeropuerto a : DatosAviones.aeropuertos()) {
            if (!seVe(a)) continue;
            Point2D.Double p = en(a.lat(), a.lon());
            if (p.x < -20 || p.y < -20 || p.x > w + 20 || p.y > h + 20) continue;
            boolean este = a == aeropuerto;
            g.setColor(este ? new Color(20, 130, 60) : new Color(60, 80, 120));
            g.fill(new RoundRectangle2D.Double(p.x - 6, p.y - 6, 12, 12, 4, 4));
            g.setColor(Color.WHITE);
            g.setStroke(new BasicStroke(1.4f));
            g.draw(new Line2D.Double(p.x - 3, p.y + 3, p.x + 3, p.y - 3));
            if (este || zoom >= (a.grande() == 3 ? 7 : a.grande() == 2 ? 9 : 11)) letrero(g, a.iata().isEmpty() ? a.oaci() : a.iata(), (int) p.x, (int) p.y - 10, 10, Font.BOLD, 1, Color.WHITE, este ? new Color(20, 120, 55, 220) : new Color(60, 80, 120, 200));
        }
    }

    private void recorrido(Graphics2D g, long ya) {
        Point2D.Double aqui = ahora(elegido, ya);
        FichaAvion f = ficha;
        if (f != null && f.origen != null && f.destino != null && f.cuadra(elegido)) {
            g.setColor(new Color(RUTA.getRed(), RUTA.getGreen(), RUTA.getBlue(), 190));
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1, new float[]{7, 7}, 0));
            if (elegido.rastro.size() < 2 || Avion.distancia(f.origen.lat(), f.origen.lon(), elegido.rastro.get(0)[0], elegido.rastro.get(0)[1]) > 15) { double[] de = elegido.rastro.isEmpty() ? new double[]{elegido.lat, elegido.lon} : elegido.rastro.get(0); g.draw(arco(f.origen.lat(), f.origen.lon(), de[0], de[1])); }
            g.draw(arco(elegido.lat, elegido.lon, f.destino.lat(), f.destino.lon()));
            for (FichaAvion.Lugar l : new FichaAvion.Lugar[]{f.origen, f.destino}) { Point2D.Double p = en(l.lat(), l.lon()); g.setColor(RUTA); g.fill(new Ellipse2D.Double(p.x - 4, p.y - 4, 8, 8)); letrero(g, l.iata().isEmpty() ? l.oaci() : l.iata(), (int) p.x, (int) p.y + 17, 11, Font.BOLD, 1, Color.WHITE, new Color(40, 90, 200, 215)); }
        }
        if (elegido.rastro.size() > 0) {
            Path2D.Double c = new Path2D.Double();
            boolean pri = true;
            for (double[] r : elegido.rastro) { Point2D.Double p = en(r[0], r[1]); if (pri) c.moveTo(p.x, p.y); else c.lineTo(p.x, p.y); pri = false; }
            c.lineTo(aqui.x, aqui.y);
            g.setColor(RASTRO);
            g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(c);
        }
    }
    /** El camino más corto, que en el mapa sale curvado. */
    private Path2D.Double arco(double a1, double o1, double a2, double o2) {
        Path2D.Double c = new Path2D.Double();
        double d = Avion.distancia(a1, o1, a2, o2) / 6371, p1 = Math.toRadians(a1), l1 = Math.toRadians(o1), p2 = Math.toRadians(a2), l2 = Math.toRadians(o2);
        int n = Math.max(1, (int) (d * 6371 / 60));
        Point2D.Double antes = null;
        for (int i = 0; i <= n; i++) {
            double t = i / (double) n, a = d < 1e-6 ? 1 - t : Math.sin((1 - t) * d) / Math.sin(d), b = d < 1e-6 ? t : Math.sin(t * d) / Math.sin(d);
            double x = a * Math.cos(p1) * Math.cos(l1) + b * Math.cos(p2) * Math.cos(l2), y = a * Math.cos(p1) * Math.sin(l1) + b * Math.cos(p2) * Math.sin(l2), z = a * Math.sin(p1) + b * Math.sin(p2);
            Point2D.Double p = en(Math.toDegrees(Math.atan2(z, Math.hypot(x, y))), Math.toDegrees(Math.atan2(y, x)));
            if (antes == null || Math.abs(p.x - antes.x) > lado(zoom) / 2) c.moveTo(p.x, p.y); else c.lineTo(p.x, p.y);
            antes = p;
        }
        return c;
    }

    private void avion(Graphics2D g, Avion a, Point2D.Double p, boolean nombre, int w, int h) {
        if (p.x < -20 || p.y < -20 || p.x > w + 20 || p.y > h + 20) return;
        boolean este = a == elegido, mal = !a.emergencia.isEmpty() || a.squawk.equals("7500") || a.squawk.equals("7600") || a.squawk.equals("7700"), heli = a.helicoptero(), chico = a.categoria.equals("A1") || a.categoria.startsWith("B") || a.categoria.isEmpty() && DatosAviones.estela(a.tipo).equals("L");
        Color c = este ? ROJO : mal && System.currentTimeMillis() / 500 % 2 == 0 ? Color.RED : a.suelo ? new Color(170, 175, 185) : AMARILLO;
        double k = (a.suelo ? 0.72 : DatosAviones.estela(a.tipo).matches("[HJ]") || a.categoria.equals("A5") ? 1.25 : 1) * (este ? 1.2 : 1) * (zoom < 6 ? 0.75 : 1);
        AffineTransform t = AffineTransform.getTranslateInstance(p.x, p.y);
        t.rotate(Math.toRadians(Double.isNaN(a.rumbo) ? 0 : a.rumbo));
        t.scale(k, k);
        Shape s = t.createTransformedShape(heli ? CUERPO : chico ? AVIONETA : AVION);
        g.setColor(c);
        g.fill(s);
        g.setColor(BORDE);
        g.setStroke(new BasicStroke(1.1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(s);
        if (heli) {      // las palas
            g.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (int q = 0; q < 2; q++) { double x = q == 0 ? 7.5 : -7.5; g.draw(t.createTransformedShape(new Line2D.Double(-x, -10, x, 5))); }
        }
        if (nombre) letrero(g, a.nombre(), (int) p.x, (int) (p.y + 24 * k), 11, Font.BOLD, 1, Color.WHITE, este ? new Color(190, 40, 30, 225) : new Color(20, 27, 40, 190));
    }
}
