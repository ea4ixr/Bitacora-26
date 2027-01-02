import javax.swing.*;
import javax.swing.table.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;

/**
 * 2.75: AVIONES: el mapa con los aviones que hay ahora, los datos de cada uno al elegirlo y, a la derecha, las torres y los pilotos de cada aeropuerto,
 * para oírlos con el RTL-SDR (o con la emisora, si recibe la banda aérea). Con su cascada, para buscar a mano.
 */
final class VentanaAviones extends JFrame {
    private static VentanaAviones abierta;
    private static final Color CLARO = new Color(220, 228, 240), VERDE = new Color(120, 220, 130), NARANJA = new Color(255, 170, 60), TABLA = new Color(17, 24, 36), ROJO = new Color(255, 110, 95);
    private static final String C_FUENTE = "AVIONES_FUENTE", C_HZ = "AVIONES_HZ", C_AEROPUERTO = "AVIONES_AEROPUERTO", C_VOLUMEN = "AVIONES_VOLUMEN", C_SILENCIO = "AVIONES_SILENCIO", C_CON = "AVIONES_CON";
    private static final int[] ANCHOS = {10, 20, 50, 100, 200, 400, 800, 1200, 2000, CascadaPropia.ENTERA};
    private static final long DE = 108_000_000L, HASTA = 137_000_000L;
    /** Emisoras que, según su manual, reciben la banda aérea en AM. */
    private static final String OYEN = ".*(FT-991|FTX-1|FT-817|FT-857|FT-897|IC-705|IC-7100|IC-7000|IC-706).*";

    private final LibroGuardiaUI app;
    private final MapaAviones mapa = new MapaAviones();
    private final Trafico trafico = new Trafico(this::alCambiar);
    private final javax.swing.Timer reloj = new javax.swing.Timer(100, e -> latido());

    // ---- arriba
    private final JComboBox<String> fuente = new JComboBox<>(new String[]{"por internet", "con mi antena (RTL-SDR)"});
    private final JTextField busca = new JTextField(10);
    private final JLabel cuenta = nota(" ");
    // ---- la ficha
    private Avion elegido;
    private FichaAvion ficha;
    private final JPanel panelFicha = new JPanel(new BorderLayout(0, 6));
    /** Una letra que no empuja: si no cabe, se corta con «…» y se lee entera al poner el ratón encima. */
    private static final class Cabe extends JLabel {
        Cabe() { super(" "); }
        @Override public Dimension getPreferredSize() { return new Dimension(20, super.getPreferredSize().height); }
        @Override public Dimension getMinimumSize() { return getPreferredSize(); }
    }
    private final JLabel fVuelo = new JLabel(" "), fBillete = nota(" "), fCompania = new Cabe(), fFoto = new JLabel(), fAutor = letra(new Cabe(), Font.PLAIN, 11, EstiloB26.NOTA), fDe = new JLabel(" "), fA = new JLabel(" "), fDeDonde = nota(" "), fADonde = nota(" "), fRuta = letra(new Cabe(), Font.PLAIN, 13, EstiloB26.NOTA), fLlega = letra(new Cabe(), Font.PLAIN, 13, CLARO);
    private final Linea fLinea = new Linea();
    private final JPanel fDatos = new JPanel(new GridBagLayout());
    private final Map<String, JLabel[]> filas = new LinkedHashMap<>();
    private final JCheckBox seguir = new JCheckBox("Seguirlo en el mapa");
    // ---- torres y pilotos
    private final JComboBox<DatosAviones.Aeropuerto> aeropuertos = new JComboBox<>();
    private final JComboBox<String> con = new JComboBox<>();
    private final JPanel filaCon = new JPanel(new BorderLayout(8, 0));
    private final List<DatosAviones.Frecuencia> frecuencias = new ArrayList<>();
    private final AbstractTableModel modelo = new AbstractTableModel() {
        @Override public int getRowCount() { return frecuencias.size(); }
        @Override public int getColumnCount() { return 2; }
        @Override public String getColumnName(int c) { return c == 0 ? "MHz" : "Quién habla"; }
        @Override public Object getValueAt(int f, int c) { return f >= frecuencias.size() ? "" : c == 0 ? canal(frecuencias.get(f)) : frecuencias.get(f).nombre(); }
    };
    private final JTable tabla = new JTable(modelo);
    private final JTextField otra = new JTextField(7);
    private final JLabel numero = new JLabel("—"), quien = new JLabel(" "), habla = nota(" "), estado = new JLabel(" ") { @Override public Dimension getPreferredSize() { return new Dimension(300, super.getPreferredSize().height); } };
    private final JButton oir = new JButton("OÍR"), oirTodas = new JButton("OÍR TODAS"), oirOtra = new JButton("OÍR"), otraVez = new JButton("Probar otra vez"), ajustes = new JButton("RTL-SDR…");
    private final JSlider volumen = new JSlider(0, 100, Math.max(0, Math.min(100, LibroGuardiaUI.ConfigApp.getInt(C_VOLUMEN, 80)))), silencio = new JSlider(0, 25, Math.max(0, Math.min(25, LibroGuardiaUI.ConfigApp.getInt(C_SILENCIO, 8))));
    private final CascadaPropia cascada = new CascadaPropia(ANCHOS, this::pinchar, this::rueda);
    private final BarraBanda barra = new BarraBanda(DE, HASTA, this::otroTrozo);
    private final JPanel zonaCascada = hueco(new BorderLayout(0, 4));
    private EscuchaRtl rtl;
    private boolean conEmisora = false, poniendo = false;
    private long hz = ultima();
    private String nombre = "", fallo = "";
    // ---- oírlas todas
    private boolean barre = false;
    private int va = 0;
    private long llegoMs = 0, hablaMs = 0;

    static void abrir(LibroGuardiaUI app) {
        if (abierta == null) abierta = new VentanaAviones(app);
        if ((abierta.getExtendedState() & Frame.ICONIFIED) != 0) abierta.setExtendedState(Frame.NORMAL);
        abierta.setVisible(true);
        abierta.toFront();
    }

    private VentanaAviones(LibroGuardiaUI app) {
        super(Utilidades.AEREA);
        this.app = app;
        try { setIconImages(app.getIconImages()); } catch (Exception ignored) { }
        String[] mia = app.leerDatosOperador(LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual);
        double[] yo = LibroGuardiaUI.gridALatLon(mia[4]);
        trafico.yo = mapa.yo = yo;
        mapa.miNombre = LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual;
        mapa.alElegir = this::elegir;
        mapa.alAeropuerto = this::otroAeropuerto;
        mapa.alMover = this::zona;

        JPanel todo = new JPanel(new BorderLayout(0, 8));
        todo.setBackground(EstiloB26.FONDO);
        todo.setBorder(BorderFactory.createEmptyBorder(8, 14, 10, 14));
        todo.add(arriba(), BorderLayout.NORTH);
        JPanel medio = new JPanel(new BorderLayout(10, 0));
        medio.setOpaque(false);
        medio.add(laFicha(), BorderLayout.WEST);
        medio.add(mapa, BorderLayout.CENTER);
        medio.add(torres(), BorderLayout.EAST);
        todo.add(medio, BorderLayout.CENTER);
        JPanel sur = new JPanel(new BorderLayout(0, 6)), pie = new JPanel(new BorderLayout(10, 0)), bs = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        for (JPanel p : new JPanel[]{sur, pie, bs}) p.setOpaque(false);
        cascada.panel.setPreferredSize(new Dimension(900, EstiloB26.altoPantalla() < 800 ? 124 : 180));
        cascada.panel.setModo("AM");
        cascada.panel.setSoloVer(false, 0);
        cascada.entera(DE, HASTA);      // 2.79: siempre se abre con todo lo que el RTL-SDR recibe de una vez
        cascada.panel.ayudaPie = "Pincha en una señal para oírla · Rueda: mover · Ctrl + rueda: acercar o alejar · En la tira de arriba, a otro trozo de la banda";
        zonaCascada.add(barra, BorderLayout.NORTH);
        zonaCascada.add(cascada.panel, BorderLayout.CENTER);
        zonaCascada.setVisible(false);
        sur.add(zonaCascada, BorderLayout.CENTER);
        estado.setFont(new Font("Arial", Font.BOLD, 13));
        estado.setForeground(CLARO);
        JButton cerrar = new JButton("Cerrar");
        cerrar.addActionListener(e -> cerrar());
        otraVez.addActionListener(e -> { fallo = ""; if (hz > 0 && queriaOir) oir(hz, nombre); else { trafico.poner(""); ponerFuente(); } });
        otraVez.setVisible(false);
        ajustes.setToolTipText("Si está enchufado, si funciona, a qué va enchufado y por dónde suena");
        ajustes.addActionListener(e -> VentanaRtl.abrir(app, this));
        for (JButton b : new JButton[]{otraVez, ajustes, cerrar}) bs.add(b);
        pie.add(estado, BorderLayout.CENTER);
        pie.add(bs, BorderLayout.EAST);
        sur.add(pie, BorderLayout.SOUTH);
        todo.add(sur, BorderLayout.SOUTH);
        setContentPane(todo);
        EstiloB26.ventana(this, Utilidades.AEREA);
        getRootPane().registerKeyboardAction(e -> { if (elegido != null) elegir(null); else cerrar(); }, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() { @Override public void windowClosing(WindowEvent e) { cerrar(); } });
        int alto = EstiloB26.altoPantalla(), ancho = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().width;
        setMinimumSize(new Dimension(Math.min(1000, ancho - 10), Math.min(600, alto - 20)));
        setSize(Math.min(1500, ancho - 20), Math.min(980, alto - 30));      // 2.79: más alta, que ahora la cascada sale siempre
        setLocationRelativeTo(app);
        losCercanos(yo);
        ponerFuente();
        reloj.start();
        latido();
        alAbrir();
    }

    /** 2.79: la cascada, oyendo ya, sin tener que pulsar nada. Con la antena para ver aviones u oyendo con la emisora, se respeta lo elegido. */
    private void alAbrir() {
        if (con.getSelectedIndex() == 1 || conAntena() || ocupado() != null || hz <= 0) return;
        String no = EscuchaRtl.pega();
        if (no != null) { decir(no, CLARO); return; }
        sola = true;
        oir(hz, nombre);
    }
    /** Se ha puesto sola: si no hay RTL-SDR, se dice sin dar la alarma y no se deja el hueco de la cascada. */
    private boolean sola = false;
    private void noHay(String porQue) {
        sola = false;
        queriaOir = false;
        if (porQue.contains("No encuentro")) decir("Para ver la cascada y oír a las torres hace falta un RTL-SDR enchufado", CLARO); else fallo = porQue;
        verCascada(false);
    }
    private void verCascada(boolean si) { if (zonaCascada.isVisible() != si) { zonaCascada.setVisible(si); getContentPane().validate(); } }
    /** Otro trozo de la banda: se sigue oyendo lo mismo si cae dentro; si no, la frecuencia de la lista que esté más cerca del centro. */
    private void otroTrozo(long medio) {
        if (rtl == null) return;
        barre = false;
        if (cascada.panel.quieta() && rtl.medio() > 0) {
            long f = hz;
            if (Math.abs(f - medio) > ReceptorRtl.ALCANCE - 20_000) {
                f = Math.round(medio / 25_000.0) * 25_000;
                long d = ReceptorRtl.ALCANCE - 100_000;
                for (DatosAviones.Frecuencia x : frecuencias) if (Math.abs(x.hz() - medio) < d) { d = Math.abs(x.hz() - medio); f = x.hz(); }
            }
            hz = f;
            nombre = nombreDe(f);
            LibroGuardiaUI.ConfigApp.put(C_HZ, "" + f);
            rtl.mover(medio, f);
            cascada.centro(hz);
            marcar();
            tabla.repaint();
            latido();
        } else { long f = cercana(medio); oir(f, nombreDe(f)); }
    }

    // ------------------------------------------------------------------ cómo está hecha
    private static JLabel nota(String t) { JLabel l = new JLabel(t); l.setFont(new Font("Arial", Font.PLAIN, 13)); l.setForeground(EstiloB26.NOTA); return l; }
    private static JLabel letra(JLabel l, int estilo, int cuerpo, Color c) { l.setFont(new Font("Arial", estilo, cuerpo)); l.setForeground(c); return l; }
    private static JPanel hueco(LayoutManager l) { JPanel p = new JPanel(l); p.setOpaque(false); return p; }

    private JComponent arriba() {
        fuente.setSelectedIndex(Trafico.ANTENA.equals(LibroGuardiaUI.ConfigApp.get(C_FUENTE, Trafico.INTERNET)) ? 1 : 0);
        fuente.setToolTipText("Por internet se ven los de cualquier sitio; con tu antena, los que le llegan a ella, sin internet");
        fuente.addActionListener(e -> { LibroGuardiaUI.ConfigApp.put(C_FUENTE, conAntena() ? Trafico.ANTENA : Trafico.INTERNET); fallo = ""; ponerFuente(); });
        busca.setToolTipText("El vuelo o la matrícula, y pulsa Intro");
        busca.addActionListener(e -> buscar());
        JPanel p = hueco(new BorderLayout(10, 0)), i = hueco(new FlowLayout(FlowLayout.LEFT, 8, 0));
        i.add(nota("Ver los aviones"));
        i.add(fuente);
        i.add(nota("   Buscar"));
        i.add(busca);
        p.add(i, BorderLayout.WEST);
        cuenta.setHorizontalAlignment(SwingConstants.RIGHT);
        p.add(cuenta, BorderLayout.CENTER);
        return p;
    }

    /** De dónde a dónde va, y por dónde anda. */
    private static final class Linea extends JComponent {
        double hecho = 0;
        Linea() { setPreferredSize(new Dimension(100, 18)); }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth() - 16, y = getHeight() / 2, x = 8 + (int) (w * Math.max(0, Math.min(1, hecho)));
            g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(EstiloB26.LINEA);
            g.drawLine(8, y, 8 + w, y);
            g.setColor(EstiloB26.AMBAR);
            g.drawLine(8, y, x, y);
            g.fillPolygon(new int[]{x - 5, x + 8, x - 5}, new int[]{y - 7, y, y + 7}, 3);
            g.dispose();
        }
    }
    private JComponent laFicha() {
        panelFicha.setOpaque(false);
        panelFicha.setPreferredSize(new Dimension(296, 300));
        JPanel dentro = new Ancha();
        dentro.setBackground(EstiloB26.FONDO);
        dentro.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 5));
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.weightx = 1;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(0, 0, 4, 0);
        JPanel cab = hueco(new BorderLayout(6, 0)), vu = hueco(new FlowLayout(FlowLayout.LEFT, 0, 0));
        letra(fVuelo, Font.BOLD, 22, EstiloB26.AMBAR);
        fBillete.setBorder(BorderFactory.createEmptyBorder(6, 8, 0, 0));
        vu.add(fVuelo);
        vu.add(fBillete);
        cab.add(vu, BorderLayout.CENTER);
        JButton x = new JButton("✕");
        x.setMargin(new Insets(1, 6, 1, 6));
        x.setToolTipText("Cerrar la ficha");
        x.addActionListener(e -> elegir(null));
        cab.add(x, BorderLayout.EAST);
        dentro.add(cab, g);
        dentro.add(letra(fCompania, Font.BOLD, 14, CLARO), g);
        fFoto.setHorizontalAlignment(SwingConstants.CENTER);
        dentro.add(fFoto, g);
        fAutor.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        fAutor.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { if (ficha != null && ficha.enlace.matches("(?i)https?://.+")) LibroGuardiaUI.abrirEnElNavegador(ficha.enlace); } });
        dentro.add(fAutor, g);
        JPanel r = hueco(new BorderLayout(4, 0)), a = hueco(new BorderLayout()), b = hueco(new BorderLayout());
        letra(fDe, Font.BOLD, 24, CLARO);
        letra(fA, Font.BOLD, 24, CLARO).setHorizontalAlignment(SwingConstants.RIGHT);
        fADonde.setHorizontalAlignment(SwingConstants.RIGHT);
        for (JLabel l : new JLabel[]{fDeDonde, fADonde}) l.setFont(new Font("Arial", Font.PLAIN, 12));
        a.add(fDe, BorderLayout.WEST);
        a.add(fLinea, BorderLayout.CENTER);
        a.add(fA, BorderLayout.EAST);
        b.add(fDeDonde, BorderLayout.WEST);
        b.add(fADonde, BorderLayout.EAST);
        r.add(a, BorderLayout.NORTH);
        r.add(b, BorderLayout.SOUTH);
        rutaPuesta = r;
        dentro.add(r, g);
        dentro.add(fRuta, g);
        dentro.add(fLlega, g);
        fDatos.setOpaque(false);
        for (String n : new String[]{"Avión", "Matrícula", "Fabricado", "Nº de serie", "Dueño", "Altura", "Velocidad", "Va hacia", "Sube o baja", "Código radar", "Está", "Tu antena"}) fila(n);
        g.insets = new Insets(4, 0, 4, 0);
        dentro.add(fDatos, g);
        seguir.setOpaque(false);
        seguir.setForeground(CLARO);
        seguir.setFocusable(false);
        dentro.add(seguir, g);
        g.weighty = 1;
        dentro.add(hueco(new BorderLayout()), g);
        JScrollPane sp = new JScrollPane(dentro, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.getVerticalScrollBar().setUnitIncrement(18);
        EstiloB26.marco(sp, EstiloB26.FONDO);
        panelFicha.add(sp, BorderLayout.CENTER);
        panelFicha.setVisible(false);
        return panelFicha;
    }
    /** Tan ancha como el hueco que tiene, ni más ni menos. */
    private static final class Ancha extends JPanel implements Scrollable {
        Ancha() { super(new GridBagLayout()); }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 18; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height - 30; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return getParent() != null && getParent().getHeight() > getPreferredSize().height; }
    }
    private JPanel rutaPuesta;
    private void fila(String n) {
        GridBagConstraints g = new GridBagConstraints();
        g.gridy = filas.size();
        g.anchor = GridBagConstraints.WEST;
        g.insets = new Insets(2, 0, 2, 5);
        JLabel a = nota(n), b = letra(new Cabe(), Font.BOLD, 13, CLARO);
        a.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 5));      // con la pantalla de Windows ampliada, las letras salen un poco más anchas
        fDatos.add(a, g);
        g.gridx = 1;
        g.weightx = 1;
        g.insets = new Insets(2, 0, 2, 0);
        g.fill = GridBagConstraints.HORIZONTAL;
        fDatos.add(b, g);
        filas.put(n, new JLabel[]{a, b});
    }
    private void dato(String n, String v) { dato(n, v, CLARO); }
    private void dato(String n, String v, Color c) {
        JLabel[] l = filas.get(n);
        boolean si = v != null && !v.isEmpty();
        l[0].setVisible(si);
        l[1].setVisible(si);
        if (!si) return;
        poner(l[1], v);
        l[1].setToolTipText(v);
        l[1].setForeground(c);
    }

    private JComponent torres() {
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.setOpaque(false);
        p.setBorder(new EstiloB26.Recuadro("TORRES Y PILOTOS"));
        p.setPreferredSize(new Dimension(EstiloB26.altoPantalla() < 800 ? 300 : 320, 300));
        aeropuertos.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                super.getListCellRendererComponent(l, v, i, s, f);
                if (v instanceof DatosAviones.Aeropuerto a) { String t = (a.iata().isEmpty() ? a.oaci() : a.iata()) + " · " + a.corto(); setText(t); setToolTipText(a.nombre() + (mapa.yo == null ? "" : ", a " + Math.round(Avion.distancia(mapa.yo[0], mapa.yo[1], a.lat(), a.lon())) + " km")); }
                return this;
            }
        });
        aeropuertos.setMaximumRowCount(18);
        aeropuertos.setPrototypeDisplayValue(null);
        aeropuertos.setToolTipText("Los más cercanos a ti, primero. También puedes pinchar en uno en el mapa");
        aeropuertos.addActionListener(e -> { if (!poniendo) susFrecuencias(); });
        con.addActionListener(e -> { if (poniendo) return; LibroGuardiaUI.ConfigApp.put(C_CON, con.getSelectedIndex() == 1 ? "EMISORA" : "RTL"); boolean s = sonando(); parar(); fallo = ""; if (s) oir(hz, nombre); });
        filaCon.setOpaque(false);
        filaCon.add(nota("Oír con"), BorderLayout.WEST);
        filaCon.add(con, BorderLayout.CENTER);
        JPanel n = hueco(new BorderLayout(0, 6));
        n.add(filaCon, BorderLayout.NORTH);
        n.add(aeropuertos, BorderLayout.CENTER);
        p.add(n, BorderLayout.NORTH);
        tabla.setRowHeight(26);
        tabla.setBackground(TABLA);
        tabla.setForeground(CLARO);
        tabla.setFillsViewportHeight(true);
        tabla.setShowVerticalLines(false);
        tabla.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tabla.getTableHeader().setReorderingAllowed(false);
        DefaultTableCellRenderer pinta = new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable x, Object v, boolean s, boolean fo, int f, int c) {
                super.getTableCellRendererComponent(x, v, s, false, f, c);
                boolean esta = f < frecuencias.size() && sonando() && frecuencias.get(f).hz() == hz;
                if (!s) { setBackground(TABLA); setForeground(esta ? VERDE : c == 0 ? EstiloB26.AMBAR : CLARO); }
                setFont(new Font("Arial", esta || c == 0 ? Font.BOLD : Font.PLAIN, 13));
                setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 4));
                setToolTipText(v == null || v.toString().length() < 18 ? null : v.toString());
                return this;
            }
        };
        for (int i = 0; i < 2; i++) { tabla.getColumnModel().getColumn(i).setPreferredWidth(i == 0 ? 66 : 200); tabla.getColumnModel().getColumn(i).setCellRenderer(pinta); }
        tabla.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { int f = tabla.rowAtPoint(e.getPoint()); if (SwingUtilities.isLeftMouseButton(e) && f >= 0 && f < frecuencias.size()) { barre = false; oir(frecuencias.get(f).hz(), frecuencias.get(f).nombre()); } } });
        JScrollPane sp = new JScrollPane(tabla);
        sp.setPreferredSize(new Dimension(260, 120));
        p.add(sp, BorderLayout.CENTER);

        JPanel s = hueco(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.weightx = 1;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(0, 0, 5, 0);
        JPanel o = hueco(new BorderLayout(6, 0)), oo = hueco(new FlowLayout(FlowLayout.LEFT, 6, 0));
        otra.setToolTipText("Una frecuencia de 108 a 137 MHz, por ejemplo 121,500");
        otra.addActionListener(e -> laOtra());
        oirOtra.addActionListener(e -> laOtra());
        oo.add(nota("Otra (MHz)"));
        oo.add(otra);
        o.add(oo, BorderLayout.WEST);
        o.add(oirOtra, BorderLayout.CENTER);
        s.add(o, g);
        JPanel q = hueco(new BorderLayout(10, 0)), qq = hueco(new GridLayout(2, 1));
        letra(numero, Font.BOLD, 28, EstiloB26.AMBAR);
        qq.add(letra(quien, Font.BOLD, 13, CLARO));
        qq.add(habla);
        q.add(numero, BorderLayout.WEST);
        q.add(qq, BorderLayout.CENTER);
        s.add(q, g);
        JPanel bs = hueco(new GridLayout(1, 2, 6, 0));
        for (JButton b : new JButton[]{oir, oirTodas}) { b.setPreferredSize(new Dimension(120, 34)); b.setFont(new Font("Arial", Font.BOLD, 13)); b.setMargin(new Insets(2, 4, 2, 4)); }
        oir.addActionListener(e -> { if (sonando()) parar(); else { barre = false; oir(hz, nombre); } });
        oirTodas.setToolTipText("Va pasando por todas las de este aeropuerto y se queda en la que hablen");
        oirTodas.addActionListener(e -> todas());
        bs.add(oir);
        bs.add(oirTodas);
        s.add(bs, g);
        JPanel v = hueco(new GridBagLayout());
        GridBagConstraints h = new GridBagConstraints();
        h.fill = GridBagConstraints.HORIZONTAL;
        h.insets = new Insets(0, 0, 2, 8);
        v.add(nota("Volumen"), h);
        h.gridx = 1; h.weightx = 1; v.add(volumen, h);
        h.gridy = 1; h.gridx = 0; h.weightx = 0; v.add(nota("Silenciador"), h);
        h.gridx = 1; h.weightx = 1; v.add(silencio, h);
        silencio.setToolTipText("Calla el ruido mientras no habla nadie. Si corta a los que llegan flojos, bájalo; al mínimo, se oye todo");
        for (JSlider x : new JSlider[]{volumen, silencio}) { x.setOpaque(false); x.setPreferredSize(new Dimension(120, 22)); }
        volumen.addChangeListener(e -> { ponerSonido(); if (!volumen.getValueIsAdjusting()) LibroGuardiaUI.ConfigApp.putInt(C_VOLUMEN, volumen.getValue()); });
        silencio.addChangeListener(e -> { ponerSonido(); if (!silencio.getValueIsAdjusting()) LibroGuardiaUI.ConfigApp.putInt(C_SILENCIO, silencio.getValue()); });
        s.add(v, g);
        g.insets = new Insets(0, 0, 0, 0);
        for (String t : new String[]{"Es solo para escuchar: no cuentes ni publiques", "lo que oigas. Bitácora 26 no lo graba."}) { JLabel l = nota(t); l.setFont(new Font("Arial", Font.PLAIN, 11)); s.add(l, g); }
        p.add(s, BorderLayout.SOUTH);
        ponerCon();
        return p;
    }
    private void ponerCon() {
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        boolean puede = e != null && e.modelo != null && e.modelo.matches(OYEN);
        String t = puede ? "la emisora: " + e.nombre : "";
        if (filaCon.isVisible() == puede && (!puede || con.getItemCount() == 2 && t.equals(con.getItemAt(1)))) return;
        poniendo = true;
        con.removeAllItems();
        con.addItem("el RTL-SDR");
        if (puede) { con.addItem(t); if ("EMISORA".equals(LibroGuardiaUI.ConfigApp.get(C_CON, "RTL"))) con.setSelectedIndex(1); }
        filaCon.setVisible(puede);
        poniendo = false;
    }

    // ------------------------------------------------------------------ los aeropuertos y sus frecuencias
    /** Algunas listas las traen cortadas («118,07» es 118,075). */
    private static String canal(DatosAviones.Frecuencia f) { return (f.canal().matches(".*[257]0") && !f.canal().endsWith("50") ? DatosAviones.hzACanal(f.hz()) : f.canal()).replace('.', ','); }
    private void losCercanos(double[] yo) {
        double la = yo == null ? 40.4 : yo[0], lo = yo == null ? -3.7 : yo[1];
        String era = LibroGuardiaUI.ConfigApp.get(C_AEROPUERTO, "");
        poniendo = true;
        for (DatosAviones.Aeropuerto a : DatosAviones.cercanos(la, lo, 60)) aeropuertos.addItem(a);
        DatosAviones.Aeropuerto a = era.isEmpty() ? null : DatosAviones.aeropuerto(era);
        poniendo = false;
        if (a != null && !a.frecuencias().isEmpty()) otroAeropuerto(a); else susFrecuencias();
    }
    /** El que se elige en el mapa: si no está en la lista, se añade. */
    private void otroAeropuerto(DatosAviones.Aeropuerto a) {
        if (a.frecuencias().isEmpty()) { decir(a.nombre() + ": no tengo sus frecuencias", NARANJA); return; }
        poniendo = true;
        boolean esta = false;
        for (int i = 0; i < aeropuertos.getItemCount(); i++) esta |= aeropuertos.getItemAt(i) == a;
        if (!esta) aeropuertos.insertItemAt(a, 0);
        aeropuertos.setSelectedItem(a);
        poniendo = false;
        susFrecuencias();
    }
    private void susFrecuencias() {
        DatosAviones.Aeropuerto a = (DatosAviones.Aeropuerto) aeropuertos.getSelectedItem();
        frecuencias.clear();
        if (a != null) {
            Set<Long> hay = new HashSet<>();
            for (DatosAviones.Frecuencia f : a.frecuencias()) if (f.hz() >= DE && f.hz() <= HASTA && hay.add(f.hz())) frecuencias.add(f);
            LibroGuardiaUI.ConfigApp.put(C_AEROPUERTO, a.oaci());
        }
        frecuencias.add(new DatosAviones.Frecuencia("Emergencias, en todas partes", "", 121_500_000, "121.500"));
        frecuencias.add(new DatosAviones.Frecuencia("Pilotos entre ellos, en ruta", "", 123_450_000, "123.450"));
        modelo.fireTableDataChanged();
        mapa.aeropuerto = a;
        mapa.repaint();
        if (barre) todas();
        if (hz == 0 && !frecuencias.isEmpty()) { hz = frecuencias.get(0).hz(); }
        nombre = nombreDe(hz);
        marcar();
    }
    private String nombreDe(long f) { for (DatosAviones.Frecuencia x : frecuencias) if (x.hz() == f) return x.nombre(); return ""; }
    private static long ultima() { try { return Long.parseLong(LibroGuardiaUI.ConfigApp.get(C_HZ, "0")); } catch (NumberFormatException e) { return 0; } }

    // ------------------------------------------------------------------ oír
    private boolean queriaOir = false;
    private boolean sonando() { return rtl != null && rtl.activa() || conEmisora; }
    private float volumenDe() { float v = volumen.getValue() / 100f; return v * v; }
    private void ponerSonido() { if (rtl != null && rtl.audio != null) { rtl.audio.volumen = volumenDe(); rtl.audio.silencio = barre ? Math.max(6, silencio.getValue()) : silencio.getValue(); } }
    private void laOtra() {
        String t = otra.getText().trim().replace(',', '.');
        if (t.matches("1[0-3]\\d{4}")) t = t.substring(0, 3) + "." + t.substring(3);
        if (!t.matches("1[0-3]\\d(\\.\\d{0,3})?") || DatosAviones.canalAHz(t) < DE || DatosAviones.canalAHz(t) > HASTA) { decir("Escribe una frecuencia de 108 a 137 MHz, por ejemplo 121,500", NARANJA); return; }
        barre = false;
        long f = DatosAviones.canalAHz(t);
        oir(f, nombreDe(f));
    }
    private void oir(long f, String n) {
        queriaOir = true;
        hz = f;
        nombre = n;
        fallo = "";
        if (!barre) LibroGuardiaUI.ConfigApp.put(C_HZ, "" + f);
        if (con.getSelectedIndex() == 1) conLaEmisora(); else conElRtl();
        tabla.repaint();
        latido();
    }
    private void conLaEmisora() {
        if (!app.catConectado) { conEmisora = false; fallo = "Conecta la emisora: botón «Conectar CAT» de la ventana principal"; return; }
        if (app.cat.transmiteEnPantalla() || VentanaDigitales.transmite()) { conEmisora = false; fallo = "Está transmitiendo: espera a que acabe"; return; }
        app.cat.irA(hz, ControlEmisora.MODO_AM);
        conEmisora = true;
    }
    private void conElRtl() {
        if (rtl != null && rtl.activa()) rtl.baja(hz);
        else {
            String no = EscuchaRtl.pega();
            if (no != null) { fallo = no; barre = false; return; }
            if (trafico.fuente().equals(Trafico.ANTENA)) trafico.poner(Trafico.INTERNET);      // un solo RTL-SDR no puede con las dos cosas a la vez
            EscuchaRtl[] x = {null};
            rtl = x[0] = EscuchaRtl.propia(EscuchaRtl.AVIONES, hz, "AM", cascada.senal(), () -> {
                if (x[0] != null && !x[0].activa() && x[0] == rtl) { fallo = x[0].fin(); rtl = null; barre = false; cascada.de(null); if (sola) { String q = fallo; fallo = ""; noHay(q); } latido(); }
                else if (x[0] == rtl && rtl != null && rtl.texto().isEmpty()) sola = false;
            });
            rtl.audio.altavoz(true);
            cascada.de(rtl);
            ponerFuente();
            llegoMs = System.currentTimeMillis();
            verCascada(true);
        }
        ponerSonido();
        cascada.centro(hz);
        cascada.panel.centrar();
        marcar();
    }
    private void soltar() {
        EscuchaRtl e = rtl;
        rtl = null;
        cascada.de(null);
        if (e != null && e.activa() && EscuchaRtl.actual() == e) EscuchaRtl.parar("");
    }
    private void parar() {
        barre = false;
        queriaOir = false;
        conEmisora = false;
        soltar();
        verCascada(false);
        ponerFuente();
        tabla.repaint();
        latido();
    }
    /** Se redondea al canal: de 8,33 en 8,33 kHz, o de 25 en 25 si se está mirando de lejos. */
    private void pinchar(long f) {
        if (rtl == null) return;
        long r = cascada.panel.anchoHz() > 400_000 ? cercana(f) : Math.round(f * 3 / 25_000.0) * 25_000 / 3;
        if (r < DE || r > HASTA) return;
        barre = false;
        oir(r, nombreDe(r));
    }
    /** De lejos no se atina: si cerca hay una de la lista, esa. */
    private long cercana(long f) {
        long m = Math.round(f / 25_000.0) * 25_000, d = (long) (cascada.panel.anchoHz() / 150);
        for (DatosAviones.Frecuencia x : frecuencias) if (Math.abs(x.hz() - f) < d) { d = Math.abs(x.hz() - f); m = x.hz(); }
        return m;
    }
    private void rueda(int giro) {
        long r = Math.round(hz / 25_000.0) * 25_000 + giro * 25_000L;
        if (r < DE || r > HASTA || conEmisora) return;
        barre = false;
        oir(r, nombreDe(r));
    }
    private void marcar() {
        List<Object[]> m = new ArrayList<>();
        double lado = cascada.panel.anchoHz() / 2 + Math.abs(cascada.panel.vista());
        for (DatosAviones.Frecuencia f : frecuencias) if (Math.abs(f.hz() - hz) < lado) m.add(new Object[]{f.hz(), !f.nota().isEmpty() && f.nota().length() < 15 ? f.nota() : f.nombre().replaceFirst("( \\(| · |,).*", "")});
        cascada.marcas(m);
        List<Long> r = new ArrayList<>();
        for (DatosAviones.Frecuencia f : frecuencias) r.add(f.hz());
        barra.ver(hz + Math.round(cascada.panel.vista()), cascada.panel.anchoHz(), hz, r);
    }

    // ---- todas, una detrás de otra
    private List<DatosAviones.Frecuencia> lasQueHablan() { List<DatosAviones.Frecuencia> l = new ArrayList<>(); for (DatosAviones.Frecuencia f : frecuencias) if (!f.quien().toUpperCase(Locale.ROOT).startsWith("ATIS") && !f.nombre().contains("ATIS")) l.add(f); return l; }
    private void todas() {
        if (con.getSelectedIndex() == 1) { decir("Oírlas todas, solo con el RTL-SDR: la emisora tarda demasiado en cambiar", NARANJA); barre = false; return; }
        List<DatosAviones.Frecuencia> l = lasQueHablan();
        if (l.isEmpty()) return;
        barre = true;
        va = 0;
        hablaMs = 0;
        oir(l.get(0).hz(), l.get(0).nombre());
    }
    private void siguiente(long ya) {
        if (rtl == null || !rtl.activa() || !rtl.texto().isEmpty() || !rtl.alDia()) { llegoMs = ya; return; }
        if (rtl.audio.abierto()) { if (ya - llegoMs > 80) hablaMs = ya; return; }
        if (ya - hablaMs < 2500 || ya - llegoMs < 260) return;      // por si le contestan
        List<DatosAviones.Frecuencia> l = lasQueHablan();
        if (l.size() < 2) return;
        va = (va + 1) % l.size();
        hz = l.get(va).hz();
        nombre = l.get(va).nombre();
        llegoMs = ya;
        rtl.baja(hz);
        cascada.centro(hz);
        tabla.repaint();
    }

    // ------------------------------------------------------------------ los aviones
    private boolean conAntena() { return fuente.getSelectedIndex() == 1; }
    /** Lo está usando otra ventana para algo suyo: no se le quita. */
    private static String ocupado() { EscuchaRtl e = EscuchaRtl.actual(); return e != null && !EscuchaRtl.CASCADA.equals(e.para) && !EscuchaRtl.AVIONES.equals(e.para) ? e.quien() : null; }
    private String mientras = "";      // por qué vienen de internet si ha pedido la antena
    private void ponerFuente() {
        mientras = "";
        String f = Trafico.INTERNET;
        if (conAntena()) {
            if (rtl != null) mientras = "Mientras oyes, los aviones vienen de internet: un solo RTL-SDR no puede con las dos cosas";
            else if (EscuchaRtl.pega() != null) { f = ""; fallo = EscuchaRtl.pega(); }
            else if (ocupado() != null) mientras = "El RTL-SDR lo está usando " + ocupado() + ": mientras, los aviones vienen de internet";
            else f = Trafico.ANTENA;
            if (!mientras.isEmpty()) dichoMs = 0;
        }
        trafico.poner(f);
        zona();
    }
    private void zona() { if (!mapa.puesto()) return; double[] v = mapa.vista(); trafico.zona(v[0], v[1], v[2]); }
    private void alCambiar() { mapa.repaint(); }

    private void elegir(Avion a) {
        elegido = a;
        mapa.elegido = a;
        seguir.setSelected(false);
        ficha = a == null ? null : FichaAvion.de(a, this::pintarFicha);
        mapa.ficha = ficha;
        fotoPuesta = null;
        fFoto.setIcon(null);
        panelFicha.setVisible(a != null);
        getContentPane().validate();
        pintarFicha();
        mapa.repaint();
    }
    private void buscar() {
        String b = busca.getText().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if (b.isEmpty()) return;
        Avion m = null;
        int mejor = 0;
        for (Avion a : trafico.aviones.values()) {
            if (!a.hayPosicion()) continue;
            for (String s : new String[]{a.vuelo, a.matricula.replace("-", ""), DatosAviones.deBillete(a.vuelo), a.codigo()}) { int v = s.equals(b) ? 3 : s.startsWith(b) ? 2 : s.contains(b) && b.length() > 2 ? 1 : 0; if (v > mejor) { mejor = v; m = a; } }
        }
        if (m == null) { decir("«" + busca.getText().trim() + "» no está entre los aviones que se ven ahora en el mapa", NARANJA); return; }
        elegir(m);
        mapa.mirar(m.lat, m.lon, Math.max(8, mapa.zoom()));
    }

    // ------------------------------------------------------------------ la ficha
    private BufferedImage fotoPuesta;
    private static final String[] VIENTOS = {"norte", "nordeste", "este", "sureste", "sur", "suroeste", "oeste", "noroeste"};
    private static String viento(double g) { return VIENTOS[(int) Math.round(g / 45) % 8]; }
    private String hora(long ms) { return DateTimeFormatter.ofPattern("HH:mm").withZone(app.horaLocal() ? ZoneId.systemDefault() : ZoneOffset.UTC).format(Instant.ofEpochMilli(ms)) + (app.horaLocal() ? "" : " UTC"); }
    private void pintarFicha() {
        Avion a = elegido;
        if (a == null) return;
        if (!a.vuelo.isEmpty() && (ficha == null || !ficha.vuelo.equals(a.vuelo))) mapa.ficha = ficha = FichaAvion.de(a, this::pintarFicha);      // con la antena, el vuelo se sabe algo después
        FichaAvion f = ficha;
        String[] pais = DatosAviones.pais(a.hex);
        String billete = !f.vueloIata.isEmpty() ? f.vueloIata : DatosAviones.deBillete(a.vuelo), comp = !f.compania.isEmpty() ? f.compania : DatosAviones.compania(a.vuelo), mat = !a.matricula.isEmpty() ? a.matricula : f.matricula;
        poner(fVuelo, a.nombre());
        poner(fBillete, billete.isEmpty() || billete.equals(a.vuelo) ? " " : "vuelo " + billete);
        poner(fCompania, !comp.isEmpty() ? comp : a.militar || !pais[1].isEmpty() ? "Militar" : a.helicoptero() ? "Helicóptero" : f.buscando ? "Buscando sus datos…" : f.mal ? "Sin internet no se sabe la ruta" : " ");
        if (f.foto != fotoPuesta) { fotoPuesta = f.foto; fFoto.setIcon(fotoPuesta == null ? null : aMedida(fotoPuesta)); }
        fFoto.setVisible(fotoPuesta != null);
        fAutor.setVisible(fotoPuesta != null);
        poner(fAutor, f.autor.isEmpty() ? "airport-data.com" : "Foto: © " + f.autor + " · airport-data.com");
        fAutor.setToolTipText(f.enlace.isEmpty() ? null : "Verla en airport-data.com");
        boolean hay = f.origen != null && f.destino != null, vale = hay && f.cuadra(a);
        rutaPuesta.setVisible(vale);
        fRuta.setVisible(hay);
        fLlega.setVisible(vale);
        if (hay) {
            double hechos = Avion.distancia(f.origen.lat(), f.origen.lon(), a.lat, a.lon), faltan = Avion.distancia(a.lat, a.lon, f.destino.lat(), f.destino.lon());
            poner(fDe, codigo(f.origen));
            poner(fA, codigo(f.destino));
            poner(fDeDonde, corta(f.origen.ciudad()));
            poner(fADonde, corta(f.destino.ciudad()));
            fDeDonde.setToolTipText(f.origen.nombre());
            fADonde.setToolTipText(f.destino.nombre());
            fLinea.hecho = hechos / Math.max(1, hechos + faltan);
            fLinea.repaint();
            poner(fRuta, vale ? MapaAviones.miles(Math.round(hechos)) + " km hechos · le faltan " + MapaAviones.miles(Math.round(faltan)) + " km" : "Consta " + codigo(f.origen) + " → " + codigo(f.destino) + ", pero no cuadra");
            fRuta.setToolTipText(vale ? null : "Es la ruta que consta para ese número de vuelo, pero no pasa por donde está el avión");
            boolean vuela = !a.suelo && a.velocidad > 60;
            poner(fLlega, !vuela ? "En tierra" : "Llega hacia las " + hora(System.currentTimeMillis() + (long) (faltan / Math.max(a.velocidad * 1.852, faltan > 300 ? 700 : 450) * 3600_000) + 600_000) + " (aproximado)");
        }
        dato("Avión", !f.modelo.isEmpty() && f.modelo.length() < 34 ? f.modelo : !DatosAviones.modelo(a.tipo).isEmpty() ? DatosAviones.modelo(a.tipo) : a.modelo);      // «Boeing 737-8U3» dice más que «Boeing 737-800»
        String iso = pais[0], nPais = iso.isEmpty() ? "" : OndaCorta.pais(iso);
        dato("Matrícula", (mat.isEmpty() ? "código " + a.codigo() : mat) + (nPais.isEmpty() ? "" : " · " + nPais));
        Icon ban = iso.isEmpty() ? null : LibroGuardiaUI.banderaIso(iso);
        if (filas.get("Matrícula")[1].getIcon() != ban) filas.get("Matrícula")[1].setIcon(ban);
        dato("Fabricado", a.fabricado.isEmpty() ? "" : a.fabricado);
        dato("Nº de serie", f.serie);
        dato("Dueño", f.dueno.equalsIgnoreCase(comp) ? "" : f.dueno);
        dato("Altura", a.suelo ? "En tierra" : a.altura == Avion.NO_SE ? "" : MapaAviones.metros(a.altura) + " (" + MapaAviones.miles(a.altura) + " pies)");
        dato("Velocidad", Double.isNaN(a.velocidad) ? "" : Math.round(a.velocidad * 1.852) + " km/h (" + Math.round(a.velocidad) + " nudos)");
        dato("Va hacia", Double.isNaN(a.rumbo) ? "" : "el " + viento(a.rumbo) + " (" + Math.round(a.rumbo) % 360 + "°)");
        dato("Sube o baja", a.sube == Avion.NO_SE || a.suelo ? "" : Math.abs(a.sube) < 200 ? "va nivelado" : (a.sube > 0 ? "sube " : "baja ") + Math.round(Math.abs(a.sube) * 0.00508) + " m/s");
        String sq = a.squawk.equals("7700") ? " · EMERGENCIA" : a.squawk.equals("7600") ? " · SIN RADIO" : a.squawk.equals("7500") ? " · SECUESTRO" : a.emergencia.isEmpty() ? "" : " · " + a.emergencia;
        dato("Código radar", a.squawk.isEmpty() && sq.isEmpty() ? "" : a.squawk + sq, sq.isEmpty() ? CLARO : ROJO);
        dato("Está", mapa.yo == null || !a.hayPosicion() ? "" : "a " + MapaAviones.miles(Math.round(Avion.distancia(mapa.yo[0], mapa.yo[1], a.lat, a.lon))) + " km de ti, al " + viento(Avion.hacia(mapa.yo[0], mapa.yo[1], a.lat, a.lon)));
        dato("Tu antena", trafico.fuente().equals(Trafico.ANTENA) ? Math.round(a.senal) + " dB · " + a.mensajes + " mensajes" : "");
    }
    private static String codigo(FichaAvion.Lugar l) { return l.iata().isEmpty() ? l.oaci() : l.iata(); }
    private static String corta(String s) { return s.length() > 19 ? s.substring(0, 18) + "…" : s; }
    private static ImageIcon aMedida(BufferedImage b) {
        int w = 268, h = Math.max(1, b.getHeight() * w / Math.max(1, b.getWidth()));
        if (h > 178) { w = w * 178 / h; h = 178; }
        BufferedImage r = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = r.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(b, 0, 0, w, h, null);
        g.dispose();
        return new ImageIcon(r);
    }

    // ------------------------------------------------------------------ cada décima de segundo
    private long dichoMs = 0, segundoMs = 0, medioMs = 0, mensajesAntes = 0;
    private double porSegundo = 0;
    private boolean eraFallo = false;
    private void decir(String t, Color c) { estado.setText(t); estado.setToolTipText(t); estado.setForeground(c); dichoMs = System.currentTimeMillis(); }
    private static void poner(JLabel l, String t) { if (!t.equals(l.getText())) l.setText(t); }

    private void latido() {
        if (!isDisplayable() && isVisible()) return;
        long ya = System.currentTimeMillis();
        boolean encogida = (getExtendedState() & Frame.ICONIFIED) != 0;
        if (rtl != null && !rtl.activa()) { rtl = null; cascada.de(null); barre = false; }
        if (barre) siguiente(ya);
        if (!encogida || trafico.fuente().equals(Trafico.ANTENA)) trafico.latido();
        if (elegido != null && trafico.aviones.get(elegido.hex) != elegido) {
            Avion otro = trafico.aviones.get(elegido.hex);
            if (otro != null) { otro.rastro.addAll(0, elegido.rastro); elegido = mapa.elegido = otro; } else if (ya - elegido.visto > 90_000) { decir(elegido.nombre() + " ya no se ve", CLARO); elegir(null); }
        }
        mapa.aviones = trafico.aviones.values();
        if (!encogida && ya - medioMs > 480) {
            medioMs = ya;
            if (seguir.isSelected() && elegido != null && elegido.hayPosicion()) mapa.mirar(elegido.lat, elegido.lon, mapa.zoom());
            mapa.repaint();
        }
        // lo que se oye
        boolean s = sonando();
        if (conEmisora && !app.catConectado) { conEmisora = s = false; fallo = "La emisora se ha desconectado"; }
        poner(numero, hz == 0 ? "—" : DatosAviones.hzACanal(hz).replace('.', ','));
        poner(quien, nombre.isEmpty() ? hz == 0 ? " " : "Otra frecuencia" : nombre);
        quien.setToolTipText(nombre);
        boolean abierto = rtl != null && rtl.alDia() && rtl.audio.abierto();
        poner(habla, conEmisora ? "Suena por la emisora" : rtl == null ? " " : !rtl.texto().isEmpty() ? rtl.texto() : silencio.getValue() == 0 && !barre ? "Se oye todo" : abierto ? "HABLANDO" : barre ? "Buscando quién habla…" : "En silencio");
        habla.setForeground(abierto ? VERDE : EstiloB26.NOTA);
        poner2(oir, s ? "PARAR" : "OÍR");
        if (s) { oir.setBackground(new Color(170, 60, 50)); oir.setForeground(Color.WHITE); } else EstiloB26.principal(oir);
        poner2(oirTodas, barre ? "BUSCANDO…" : "OÍR TODAS");
        oirTodas.setEnabled(!barre);
        oir.setEnabled(s || hz > 0);
        volumen.setEnabled(!conEmisora);
        silencio.setEnabled(!conEmisora);
        if (rtl != null) {
            cascada.centro(hz);
            if (!rtl.texto().isEmpty()) cascada.panel.setAviso(rtl.texto());
            cascada.panel.setPie("RTL-SDR · " + (cascada.panel.quieta() ? "2,3 MHz, lo más que recibe de una vez" : cascada.panel.mitad()) + (rtl.audio.sinAltavoces() ? " · no se pueden abrir los altavoces: elige otros en «RTL-SDR…»" : ""));
        }
        if (ya - segundoMs > 1000) segundo(ya);
        // lo que hay que decir
        String mal = !fallo.isEmpty() ? fallo : trafico.fallo();
        otraVez.setVisible(!mal.isEmpty() && !trafico.fuente().equals(Trafico.INTERNET) && rtl == null && !trafico.antenaEnMarcha() || !fallo.isEmpty() && queriaOir && rtl == null);
        if (!mal.isEmpty()) { decir(mal, NARANJA); eraFallo = true; }
        else if (eraFallo && NARANJA.equals(estado.getForeground()) || ya - dichoMs > 6000) { eraFallo = false; if (mientras.isEmpty()) poner(estado, " "); else { poner(estado, mientras); estado.setForeground(CLARO); } }
    }
    private static void poner2(JButton b, String t) { if (!t.equals(b.getText())) b.setText(t); }
    private final Set<String> avisados = new HashSet<>();      // de cada avería se avisa una vez; en el mapa, el avión parpadea en rojo
    private void segundo(long ya) {
        ponerCon();
        porSegundo = (trafico.mensajes - mensajesAntes) * 1000.0 / Math.max(1, ya - segundoMs);
        mensajesAntes = trafico.mensajes;
        segundoMs = ya;
        if (rtl != null) marcar();
        // de dónde tienen que venir: al acabar de oír, o si otra ventana suelta el RTL-SDR, vuelve la antena
        if (conAntena() && fallo.isEmpty() && (trafico.fuente().equals(Trafico.INTERNET) && rtl == null && ocupado() == null || trafico.fuente().equals(Trafico.ANTENA) && !trafico.antenaEnMarcha() && trafico.fallo().isEmpty())) ponerFuente();
        else if (conAntena() && trafico.fuente().equals(Trafico.INTERNET) && !mientras.isEmpty() && rtl == null && ocupado() != null) mientras = "El RTL-SDR lo está usando " + ocupado() + ": mientras, los aviones vienen de internet";
        int n = 0, sin = 0;
        double lejos = 0;
        Avion mal = null;
        for (Avion a : trafico.aviones.values()) {
            if (!a.hayPosicion()) { sin++; continue; }
            n++;
            if (mapa.yo != null) lejos = Math.max(lejos, Avion.distancia(mapa.yo[0], mapa.yo[1], a.lat, a.lon));
            if (a.squawk.equals("7700") || a.squawk.equals("7500") || a.squawk.equals("7600")) mal = a;
        }
        boolean ant = trafico.fuente().equals(Trafico.ANTENA);
        String c = n + (n == 1 ? " avión" : " aviones");
        if (ant) c += (sin > 0 ? " y " + sin + " sin posición" : "") + " · " + Math.round(porSegundo) + " mensajes por segundo" + (lejos > 0 ? " · el más lejano, a " + Math.round(lejos) + " km" : "");
        else if (trafico.cuando() > 0) c += " · " + trafico.deQuien() + (ya - trafico.cuando() > 20_000 ? " · de hace " + (ya - trafico.cuando()) / 1000 + " s" : "");
        poner(cuenta, trafico.fuente().isEmpty() ? " " : c);
        mapa.datos = ant ? "aviones: tu antena" : trafico.deQuien().isEmpty() ? "" : "aviones: " + trafico.deQuien() + (trafico.deQuien().equals("adsb.lol") ? " (ODbL)" : "");
        mapa.aviso = ant ? !trafico.antenaDice().isEmpty() ? trafico.antenaDice() : n == 0 && sin == 0 && trafico.antenaEnMarcha() ? "Esperando a que llegue algún avión a tu antena…" : "" : trafico.fuente().equals(Trafico.INTERNET) && trafico.cuando() == 0 && trafico.fallo().isEmpty() ? "Buscando aviones…" : "";
        if (mal != null && mientras.isEmpty() && estado.getText().isBlank() && avisados.add(mal.hex + mal.squawk)) decir(mal.nombre() + " avisa por su código de radar: " + (mal.squawk.equals("7700") ? "emergencia" : mal.squawk.equals("7600") ? "se ha quedado sin radio" : "secuestro") + " (" + mal.squawk + ")", ROJO);
        pintarFicha();
    }

    private void cerrar() {
        reloj.stop();
        conEmisora = false;
        soltar();
        trafico.poner("");
        cascada.cerrar();
        abierta = null;
        dispose();
    }
}
