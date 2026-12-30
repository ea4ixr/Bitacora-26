import javax.swing.*;
import javax.swing.table.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;

/**
 * 2.67: Utilidades → Satélites: los pases de las próximas 24 horas por encima del QTH, hacia dónde apuntar la antena, las frecuencias
 * (con lo que se corren al acercarse y al alejarse) y, con una emisora de 2 m y 70 cm, seguirlos.
 * 2.68: también los que solo se escuchan: los que mandan imágenes, los del tiempo y las balizas en CW.
 * 2.70: las imágenes y las fotos del tiempo se ven aquí mismo, en su pestaña, sin perder de vista hacia dónde apuntar.
 */
final class VentanaSatelites extends JDialog {
    private static VentanaSatelites abierta;
    private static final Satelites datos = new Satelites();
    private static final Color CLARO = new Color(220, 228, 240), NARANJA = new Color(255, 170, 60), VERDE = new Color(120, 220, 130), TABLA = new Color(17, 24, 36);
    private static final long DIA = 24 * 3600_000L;
    private static final String C_ALTURA = "SAT_ALTURA", C_TIPO = "SAT_TIPO", C_OIDOS = "SAT_SOLO_OIDOS", C_AJUSTE = "SAT_AJUSTE_";

    private record Fila(Satelites.Satelite sat, Orbita.Pase pase) { }

    private final LibroGuardiaUI app;
    private Orbita.Sitio sitio;
    private String grid = "";
    private List<Fila> filas = List.of();
    private Fila elegida;
    private Satelites.Canal canal;
    private long baja = 0;
    private boolean poniendo = false;
    private long calculadoMs = 0;

    private final JComboBox<String> altura = new JComboBox<>(new String[]{"todas", "más de 10°", "más de 20°", "más de 30°", "más de 45°"});
    private final JComboBox<String> tipo = new JComboBox<>(new String[]{"Para hablar", "Para hablar: solo FM", "Para hablar: solo banda lateral", "Para escuchar: imágenes (SSTV)", "Para escuchar: fotos del tiempo",
            "Para escuchar: balizas en CW", "Todos"});
    private static final int IMAGENES = 3, TIEMPO = 4, BALIZAS = 5, TODOS = 6;
    private final JCheckBox soloOidos = new JCheckBox("Solo los que se están oyendo");
    private final JLabel deCuando = new JLabel(" "), nombre = new JLabel(" "), cuando = new JLabel(" "), rumbo = new JLabel("—"), alto = new JLabel("—");
    private final JLabel sube = new JLabel("—"), bajaTxt = new JLabel("—"), subeNota = new JLabel(" "), bajaNota = new JLabel(" "), subeAhora = new JLabel("—"), bajaAhora = new JLabel("—");
    /** Un aviso largo no ensancha la ventana: lo que no quepa sale entero al poner el ratón encima. */
    private final JLabel estado = new JLabel(" ") { @Override public Dimension getPreferredSize() { return new Dimension(300, super.getPreferredSize().height); } };
    private final JComboBox<String> canales = new JComboBox<>();
    private final JSlider donde = new JSlider(0, 100, 50);
    private final JLabel desdeB = nota(""), hastaB = nota(""), ajusteT = nota("Ajuste de la subida (Hz)");
    private final JSpinner ajuste = new JSpinner(new SpinnerNumberModel(0, -9000, 9000, 50));
    /** Siempre ocupa lo mismo, haya o no haya algo dentro: así la ventana no da saltos al pasar de un satélite a otro. */
    private final JPanel filaBanda = new JPanel() {
        @Override public Dimension getPreferredSize() { return new Dimension(super.getPreferredSize().width, 30); }
        @Override public Dimension getMinimumSize() { return new Dimension(0, 30); }
        @Override public Dimension getMaximumSize() { return new Dimension(Short.MAX_VALUE, 30); }
    };
    private final JButton seguir = new JButton("SEGUIR CON LA EMISORA"), apuntar = new JButton("Apuntar contacto"), avisosIss = new JButton("Cuándo manda la Estación Espacial"),
            conRtl = new JButton("RECIBIR CON EL RTL-SDR");
    private final JLabel quienManda = nota(" ");
    private final JPanel filaImagenes = new JPanel(new BorderLayout(10, 0));
    private final Cielo cielo = new Cielo();
    private final JTabbedPane pestanas = new JTabbedPane();
    private static final int P_PASES = 0, P_IMAGENES = 1, P_TIEMPO = 2;
    private final JButton ajustes = new JButton("Ajustes del RTL-SDR");
    private final VentanaSstv sstv;
    private final VentanaTiempo fotos;
    private final JTable tabla;
    private final AbstractTableModel modelo;
    private final javax.swing.Timer reloj = new javax.swing.Timer(500, e -> latido());

    static void abrir(LibroGuardiaUI app) {
        if (abierta != null) { abierta.setVisible(true); abierta.toFront(); return; }
        abierta = new VentanaSatelites(app);
        abierta.setVisible(true);
    }

    private VentanaSatelites(LibroGuardiaUI app) {
        super(app, "Satélites", false);
        this.app = app;
        modelo = new AbstractTableModel() {
            @Override public int getRowCount() { return filas.size(); }
            @Override public int getColumnCount() { return 7; }
            @Override public String getColumnName(int c) { return new String[]{"Satélite", "Empieza", "Dura", "Altura", "Por dónde", "Modo", "Oído hoy"}[c]; }      // en «Empieza» se dice además si es UTC o la hora local: ver cabecera()
            @Override public Object getValueAt(int f, int c) { return celda(filas.get(f), c); }
        };
        tabla = new JTable(modelo);
        tabla.setRowHeight(26);
        tabla.setFont(new Font("Arial", Font.PLAIN, 13));
        tabla.setBackground(TABLA);
        tabla.setForeground(CLARO);
        tabla.setFillsViewportHeight(true);
        tabla.setShowVerticalLines(false);
        tabla.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tabla.getTableHeader().setReorderingAllowed(false);
        tabla.getTableHeader().setToolTipText("La altura es la máxima del pase: 0° es el horizonte y 90°, justo encima de ti. Cuanto más alto, mejor se oye.");
        int[] an = {118, 118, 58, 58, 104, 92, 78};
        DefaultTableCellRenderer pinta = new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int f, int c) {
                super.getTableCellRendererComponent(t, v, sel, false, f, c);
                Fila x = f < filas.size() ? filas.get(f) : null;
                boolean ya = x != null && x.pase().sale() <= System.currentTimeMillis();
                if (!sel) { setBackground(TABLA); setForeground(c == 1 && ya ? VERDE : c == 0 ? EstiloB26.AMBAR : c == 6 && x != null && veces(x.sat()) == 0 ? EstiloB26.NOTA : CLARO); }
                setFont(new Font("Arial", c == 0 || c == 1 && ya ? Font.BOLD : Font.PLAIN, 13));
                setHorizontalAlignment(c == 2 || c == 3 || c == 6 ? CENTER : LEFT);
                setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 6));
                return this;
            }
        };
        for (int i = 0; i < an.length; i++) { tabla.getColumnModel().getColumn(i).setPreferredWidth(an[i]); tabla.getColumnModel().getColumn(i).setCellRenderer(pinta); }
        tabla.getSelectionModel().addListSelectionListener(e -> { if (poniendo || e.getValueIsAdjusting() || tabla.getSelectedRow() < 0) return; ultimoFin = ""; elegir(filas.get(tabla.getSelectedRow())); });

        JPanel todo = new JPanel(new BorderLayout(0, 10));
        todo.setBackground(EstiloB26.FONDO);
        todo.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        JPanel norte = new JPanel(new BorderLayout(0, 6));
        norte.setOpaque(false);
        norte.add(filtros(), BorderLayout.CENTER);
        norte.add(imagenes(), BorderLayout.SOUTH);
        todo.add(norte, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(tabla);
        sp.setPreferredSize(new Dimension(640, 380));
        JPanel pases = new JPanel(new BorderLayout());
        pases.setOpaque(false);
        pases.setBorder(BorderFactory.createEmptyBorder(8, 0, 0, 0));
        pases.add(sp, BorderLayout.CENTER);
        sstv = new VentanaSstv(app, this);
        fotos = new VentanaTiempo();
        LibroGuardiaUI.estiloPestanas(pestanas);
        pestanas.setOpaque(false);
        pestanas.setFocusable(false);
        pestanas.addTab("PASES", pases);
        pestanas.addTab("IMÁGENES", sstv);
        pestanas.addTab("FOTOS DEL TIEMPO", fotos);
        pestanas.addChangeListener(e -> cambiarPestana());
        JPanel medio = new JPanel(new BorderLayout(12, 0));
        medio.setOpaque(false);
        medio.add(pestanas, BorderLayout.CENTER);
        medio.add(derecha(), BorderLayout.EAST);
        todo.add(medio, BorderLayout.CENTER);
        todo.add(abajo(), BorderLayout.SOUTH);
        setContentPane(todo);
        getRootPane().registerKeyboardAction(x -> cerrar(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() { @Override public void windowClosing(WindowEvent e) { cerrar(); } });
        verDondeEstoy();
        if (sitio != null) datos.ponerAlDia(false, () -> SwingUtilities.invokeLater(this::calcular));
        calcular();
        pack();
        setMinimumSize(new Dimension(940, Math.min(620, EstiloB26.altoPantalla() - 60)));
        setSize(Math.min(getWidth(), GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().width - 20), Math.min(getHeight(), EstiloB26.altoPantalla() - 60));
        setLocationRelativeTo(app);
        reloj.start();
    }

    // ------------------------------------------------------------------ cómo está hecha
    private static JLabel nota(String t) { JLabel l = new JLabel(t); l.setFont(new Font("Arial", Font.PLAIN, 13)); l.setForeground(EstiloB26.NOTA); return l; }

    private JPanel filtros() {
        JPanel f = new JPanel(new LibroGuardiaUI.FilaQueSeParte(FlowLayout.LEFT, 8, 4));
        f.setOpaque(false);
        f.add(nota("Pases"));
        f.add(altura);
        f.add(tipo);
        soloOidos.setOpaque(false);
        soloOidos.setForeground(CLARO);
        soloOidos.setFocusable(false);
        soloOidos.setToolTipText("Los que alguien ha dicho en AMSAT que ha oído en las últimas 24 horas");
        f.add(soloOidos);
        altura.setSelectedIndex(Math.max(0, Math.min(4, LibroGuardiaUI.ConfigApp.getInt(C_ALTURA, 1))));
        tipo.setSelectedIndex(Math.max(0, Math.min(TODOS, LibroGuardiaUI.ConfigApp.getInt(C_TIPO, 0))));
        tipo.setMaximumRowCount(10);
        soloOidos.setSelected(!"NO".equals(LibroGuardiaUI.ConfigApp.get(C_OIDOS, "SI")));
        ActionListener cambia = e -> {
            LibroGuardiaUI.ConfigApp.put(C_ALTURA, "" + altura.getSelectedIndex());
            LibroGuardiaUI.ConfigApp.put(C_TIPO, "" + tipo.getSelectedIndex());
            LibroGuardiaUI.ConfigApp.put(C_OIDOS, soloOidos.isSelected() ? "SI" : "NO");
            if (e.getSource() == tipo) canal = null;      // el mismo satélite puede servir para hablar y para ver imágenes, en otra frecuencia
            calcular();
        };
        altura.addActionListener(cambia);
        tipo.addActionListener(cambia);
        soloOidos.addActionListener(cambia);
        deCuando.setFont(new Font("Arial", Font.PLAIN, 12));
        deCuando.setForeground(EstiloB26.NOTA);
        f.add(deCuando);
        return f;
    }

    /** 2.68: solo con el filtro de las imágenes: quién las está mandando y dónde avisa la Estación Espacial. */
    private JComponent imagenes() {
        filaImagenes.setOpaque(false);
        filaImagenes.add(quienManda, BorderLayout.CENTER);
        avisosIss.setToolTipText("La Estación Espacial solo manda imágenes algunos días. Se abre la página donde los anuncian (ARISS, en inglés)");
        avisosIss.addActionListener(e -> LibroGuardiaUI.abrirEnElNavegador("https://www.ariss.org/upcoming-sstv-events.html"));
        filaImagenes.add(avisosIss, BorderLayout.EAST);
        filaImagenes.setVisible(false);
        return filaImagenes;
    }
    private void decirQuienManda() {
        boolean si = tipo.getSelectedIndex() == IMAGENES;
        filaImagenes.setVisible(si);
        soloOidos.setEnabled(tipo.getSelectedIndex() != TIEMPO && tipo.getSelectedIndex() != BALIZAS);      // de esos no lleva nadie la cuenta
        if (!si) return;
        List<Satelites.Satelite> l = new ArrayList<>(datos.lista());
        l.removeIf(s -> datos.oidosImagenes(s) <= 0);
        l.sort(Comparator.comparingInt((Satelites.Satelite s) -> -datos.oidosImagenes(s)));
        StringJoiner j = new StringJoiner(", ");
        for (Satelites.Satelite s : l) j.add(s.nombre());
        String t = l.isEmpty() ? "Hoy nadie ha avisado de haber recibido imágenes." : "Hoy están mandando imágenes: " + j + ".";
        quienManda.setText(t);
        quienManda.setToolTipText(t);
    }

    private JComponent derecha() {
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.setOpaque(false);
        p.setPreferredSize(new Dimension(300, 380));
        JPanel t = new JPanel(new GridLayout(2, 1, 0, 2));
        t.setOpaque(false);
        nombre.setFont(new Font("Arial", Font.BOLD, 22));
        nombre.setForeground(EstiloB26.AMBAR);
        cuando.setFont(new Font("Arial", Font.BOLD, 14));
        cuando.setForeground(CLARO);
        t.add(nombre);
        t.add(cuando);
        p.add(t, BorderLayout.NORTH);
        p.add(cielo, BorderLayout.CENTER);
        JPanel n = new JPanel(new GridLayout(1, 2, 8, 0));
        n.setOpaque(false);
        n.add(dato("APUNTA A", rumbo, "Hacia dónde hay que dirigir la antena: 0° es el norte, 90° el este, 180° el sur y 270° el oeste"));
        n.add(dato("ALTURA", alto, "Cuánto hay que levantar la antena: 0° es el horizonte y 90°, justo encima"));
        p.add(n, BorderLayout.SOUTH);
        return p;
    }
    private JComponent dato(String titulo, JLabel valor, String ayuda) {
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.setBorder(new EstiloB26.Recuadro(""));
        JLabel l = nota(titulo);
        l.setHorizontalAlignment(SwingConstants.CENTER);
        valor.setHorizontalAlignment(SwingConstants.CENTER);
        valor.setFont(new Font("Arial", Font.BOLD, 20));
        valor.setForeground(CLARO);
        p.add(l, BorderLayout.NORTH);
        p.add(valor, BorderLayout.CENTER);
        p.setToolTipText(ayuda);
        valor.setToolTipText(ayuda);
        return p;
    }

    private JPanel frecuencia(String titulo, JLabel ahora, JLabel fija, JLabel n) {
        JPanel p = new JPanel(new BorderLayout(0, 2));
        p.setOpaque(false);
        p.setBorder(new EstiloB26.Recuadro(titulo));
        ahora.setFont(new Font("Arial", Font.BOLD, 24));
        ahora.setForeground(EstiloB26.AMBAR);
        fija.setFont(new Font("Arial", Font.PLAIN, 13));
        fija.setForeground(CLARO);
        n.setFont(new Font("Arial", Font.PLAIN, 13));
        n.setForeground(EstiloB26.NOTA);
        JPanel d = new JPanel(new GridLayout(2, 1));
        d.setOpaque(false);
        d.add(fija);
        d.add(n);
        p.add(ahora, BorderLayout.CENTER);
        p.add(d, BorderLayout.SOUTH);
        return p;
    }

    private JPanel abajo() {
        JPanel dos = new JPanel(new GridLayout(1, 2, 12, 0));
        dos.setOpaque(false);
        dos.add(frecuencia("TRANSMITES EN", subeAhora, sube, subeNota));
        dos.add(frecuencia("ESCUCHAS EN", bajaAhora, bajaTxt, bajaNota));
        String mov = "Lo que hay que poner ahora mismo en la emisora: como el satélite se acerca o se aleja muy deprisa, la frecuencia se corre";
        subeAhora.setToolTipText(mov);
        bajaAhora.setToolTipText(mov);

        filaBanda.setOpaque(false);
        filaBanda.setLayout(new BoxLayout(filaBanda, BoxLayout.X_AXIS));
        canales.addActionListener(e -> { if (!poniendo && canales.getSelectedIndex() >= 0 && elegida != null) ponerCanal(elegida.sat().canales().get(canales.getSelectedIndex())); });
        donde.setOpaque(false);
        donde.setToolTipText("En qué sitio de la banda del satélite quieres hablar. Siguiéndolo con la emisora, también con su dial.");
        donde.addChangeListener(e -> {
            if (poniendo || canal == null || !canal.ancho()) return;
            baja = canal.bajaDe() + (canal.bajaA() - canal.bajaDe()) * donde.getValue() / 100;
            SeguirSatelite s = suyo();
            if (s != null) s.irA(baja);
            if (rtlSuyo() != null) rtlSuyo().baja(baja);
            pintar();
        });
        ajuste.setToolTipText("Si te oyes un poco corrido, corrige aquí la subida. Se guarda para cada satélite.");
        ajuste.setPreferredSize(new Dimension(84, 28));
        ajuste.addChangeListener(e -> {
            if (poniendo || canal == null) return;
            int v = (Integer) ajuste.getValue();
            LibroGuardiaUI.ConfigApp.put(C_AJUSTE + canal.norad(), "" + v);
            SeguirSatelite s = suyo();
            if (s != null) s.ajustar(v);
            pintar();
        });
        ajuste.setMaximumSize(new Dimension(96, 30));
        EstiloB26.numero(ajuste);
        for (JComponent c : new JComponent[]{canales, desdeB, donde, hastaB, ajusteT, ajuste}) {
            c.setAlignmentY(CENTER_ALIGNMENT);
            if (c == ajusteT) filaBanda.add(Box.createHorizontalStrut(14));
            else if (filaBanda.getComponentCount() > 0) filaBanda.add(Box.createHorizontalStrut(8));
            filaBanda.add(c);
        }
        filaBanda.add(Box.createHorizontalGlue());

        estado.setFont(new Font("Arial", Font.BOLD, 13));
        estado.setForeground(CLARO);
        JButton cerrar = new JButton("Cerrar");
        cerrar.addActionListener(e -> cerrar());
        apuntar.setToolTipText("Prepara el contacto en la ventana principal: banda, modo, las dos frecuencias y la vía");
        apuntar.addActionListener(e -> apuntar());
        seguir.putClientProperty(EstiloB26.PRINCIPAL, Boolean.TRUE);
        seguir.addActionListener(e -> seguir());
        JPanel bs = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        bs.setOpaque(false);
        ajustes.setToolTipText("Si está enchufado, si funciona, el programa que lo maneja y sus ajustes");
        ajustes.addActionListener(e -> VentanaRtl.abrir(app, this));
        bs.add(ajustes);
        bs.add(apuntar);
        bs.add(cerrar);
        conRtl.putClientProperty(EstiloB26.PRINCIPAL, Boolean.TRUE);
        conRtl.addActionListener(e -> conRtl());
        bs.add(conRtl);
        bs.add(seguir);
        JPanel fila = new JPanel(new BorderLayout(10, 6));
        fila.setOpaque(false);
        fila.add(estado, BorderLayout.NORTH);      // 2.69: en su línea: con otro botón más ya no cabía al lado
        fila.add(bs, BorderLayout.EAST);
        JLabel de2 = nota("Órbitas y quién se oye: AMSAT · Frecuencias: SatNOGS DB (CC BY-SA 4.0)");
        de2.setFont(new Font("Arial", Font.PLAIN, 11));
        de2.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 12));      // con la pantalla ampliada, la última letra no se corta
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setOpaque(false);
        for (JComponent c : new JComponent[]{dos, filaBanda, fila, de2}) { c.setAlignmentX(LEFT_ALIGNMENT); if (p.getComponentCount() > 0) p.add(Box.createVerticalStrut(c == de2 ? 4 : 10)); p.add(c); }
        return p;
    }

    // ------------------------------------------------------------------ dónde estoy y qué pasa
    private void verDondeEstoy() {
        String[] ficha = app.leerDatosOperador(LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual);
        double[] p = LibroGuardiaUI.gridALatLon(ficha[4]);
        String g = ficha[4].trim().toUpperCase();
        if (g.equals(grid) && (p == null) == (sitio == null)) return;
        grid = g;
        sitio = p == null ? null : Orbita.Sitio.de(p[0], p[1]);
        calculadoMs = 0;
    }

    private void calcular() {
        verDondeEstoy();
        calculadoMs = System.currentTimeMillis();
        List<Fila> l = new ArrayList<>();
        int minima = new int[]{0, 10, 20, 30, 45}[altura.getSelectedIndex()], que = tipo.getSelectedIndex();
        if (sitio != null) for (Satelites.Satelite s : datos.lista()) {
            if (!entra(s, que) || soloOidos.isSelected() && s.norad() != Satelites.ISS && veces(s) == 0) continue;      // la ISS sale siempre: también manda voz e imágenes
            for (Orbita.Pase p : s.orbita().pases(sitio, calculadoMs, calculadoMs + DIA)) if (p.altura() >= minima || SeguirSatelite.actual() != null && SeguirSatelite.actual().sat.norad() == s.norad() && p.sale() <= calculadoMs) l.add(new Fila(s, p));
        }
        l.sort(Comparator.comparingLong((Fila f) -> f.pase().sale()));
        Fila antes = elegida;
        poniendo = true;
        filas = l;
        modelo.fireTableDataChanged();
        int cual = -1;
        for (int i = 0; antes != null && i < l.size() && cual < 0; i++) if (l.get(i).sat().norad() == antes.sat().norad() && Math.abs(l.get(i).pase().alto() - antes.pase().alto()) < 120_000) cual = i;
        if (cual < 0 && !l.isEmpty()) cual = 0;
        if (cual >= 0) tabla.setRowSelectionInterval(cual, cual);
        poniendo = false;
        cabecera();
        decirQuienManda();
        elegir(cual < 0 ? null : l.get(cual));
        decirDeCuando();
    }

    private static boolean entra(Satelites.Satelite s, int que) {
        return switch (que) {
            case 0 -> s.habla() || s.norad() == Satelites.ISS;
            case 1 -> s.fm();
            case 2 -> s.lateral();
            case IMAGENES -> s.tiene(Satelites.SSTV) || s.norad() == Satelites.ISS;
            case TIEMPO -> s.tiene(Satelites.TIEMPO);
            case BALIZAS -> s.tiene(Satelites.CW);
            default -> true;
        };
    }
    /** Cuántas veces se ha oído hoy haciendo eso; -1 = no se sabe (de los del tiempo y de las balizas no lleva nadie la cuenta). */
    private int veces(Satelites.Satelite s) {
        int que = tipo.getSelectedIndex();
        return que == IMAGENES || que == TODOS && !s.habla() && s.tiene(Satelites.SSTV) ? datos.oidosImagenes(s) : que == TIEMPO || que == BALIZAS || !s.habla() ? -1 : datos.oidos(s);
    }
    private String queHace(Satelites.Satelite s) {
        int que = tipo.getSelectedIndex();
        if (que == IMAGENES || que == TODOS && !s.habla() && s.tiene(Satelites.SSTV)) return "Imágenes";
        if (que == TIEMPO || que == TODOS && !s.habla() && s.tiene(Satelites.TIEMPO)) return "Del tiempo";
        if (que == BALIZAS || !s.habla()) return "CW";
        return s.fm() ? s.lateral() ? "FM y SSB" : "FM" : "SSB y CW";
    }

    private boolean local = false;
    private void cabecera() {
        local = app.horaLocal();
        TableColumn c = tabla.getColumnModel().getColumn(1);
        String t = app.horaLocal() ? "Empieza (local)" : "Empieza (UTC)";
        if (!t.equals(c.getHeaderValue())) { c.setHeaderValue(t); tabla.getTableHeader().repaint(); }
    }

    private void decirDeCuando() {
        long de = datos.orbitasDe();
        String t = grid.isEmpty() ? "" : "Desde " + grid;
        if (de > 0) t += " · órbitas de " + hace(System.currentTimeMillis() - de);
        deCuando.setText(t);
        deCuando.setToolTipText(datos.fallo().isEmpty() ? null : datos.fallo());
    }
    private static String hace(long ms) { long h = ms / 3600_000; return h < 1 ? "ahora mismo" : h < 48 ? "hace " + h + (h == 1 ? " hora" : " horas") : "hace " + h / 24 + " días"; }

    private ZoneId zona() { return app.horaLocal() ? ZoneId.systemDefault() : ZoneOffset.UTC; }
    private String hora(long ms, String f) { return Instant.ofEpochMilli(ms).atZone(zona()).format(DateTimeFormatter.ofPattern(f)); }
    private static String dura(long ms) { long s = Math.max(0, ms / 1000); return s < 60 ? s + " s" : s < 3600 ? s / 60 + " min " + String.format("%02d", s % 60) + " s" : s / 3600 + " h " + s % 3600 / 60 + " min"; }

    private Object celda(Fila f, int c) {
        Orbita.Pase p = f.pase();
        return switch (c) {
            case 0 -> f.sat().nombre();
            case 1 -> p.sale() <= System.currentTimeMillis() ? "AHORA" : (Instant.ofEpochMilli(p.sale()).atZone(zona()).toLocalDate().equals(LocalDate.now(zona())) ? "" : "mañana ") + hora(p.sale(), "HH:mm");
            case 2 -> Math.round(p.duraMs() / 60_000.0) + " min";
            case 3 -> Math.round(p.altura()) + "°";
            case 4 -> Orbita.hacia(p.rumboSale()) + " → " + Orbita.hacia(p.rumboPone());
            case 5 -> queHace(f.sat());
            default -> { int n = veces(f.sat()); yield n < 0 ? "—" : n == 0 ? "no" : n == 1 ? "1 vez" : n + " veces"; }
        };
    }

    // ------------------------------------------------------------------ el elegido
    private SeguirSatelite suyo() { SeguirSatelite s = SeguirSatelite.actual(); return s != null && s.enMarcha() && elegida != null && s.sat.norad() == elegida.sat().norad() ? s : null; }

    private void elegir(Fila f) {
        boolean otro = f == null || elegida == null || elegida.sat().norad() != f.sat().norad();
        elegida = f;
        if (f == null) { canal = null; pintar(); return; }
        if (otro || canal == null || !f.sat().canales().contains(canal)) {
            poniendo = true;
            canales.removeAllItems();
            for (Satelites.Canal c : f.sat().canales()) canales.addItem(resumen(c));
            canales.setVisible(canales.getItemCount() > 1);
            canales.setMaximumSize(canales.getPreferredSize());
            SeguirSatelite s = suyo();
            int cual = s == null ? elDelFiltro(f.sat()) : Math.max(0, f.sat().canales().indexOf(s.canal));
            canales.setSelectedIndex(cual);
            poniendo = false;
            ponerCanal(f.sat().canales().get(cual));
        } else pintar();
    }
    private static String mhz(long hz, int cifras) { return String.format(Locale.US, "%." + cifras + "f", hz / 1e6); }
    /** El mismo satélite puede tener varias cosas: primero, la que se está buscando. */
    private int elDelFiltro(Satelites.Satelite s) {
        String q = switch (tipo.getSelectedIndex()) { case IMAGENES -> Satelites.SSTV; case TIEMPO -> Satelites.TIEMPO; case BALIZAS -> Satelites.CW; default -> ""; };
        for (int i = 0; i < s.canales().size(); i++) if (s.canales().get(i).que().equals(q)) return i;
        return 0;
    }
    private static String resumen(Satelites.Canal c) {
        if (c.soloEscuchar()) return switch (c.que()) { case Satelites.SSTV -> "Imágenes"; case Satelites.TIEMPO -> "Fotos del tiempo"; case Satelites.CW -> "Baliza en CW"; default -> "Voz e imágenes"; } + " · " + mhz(c.bajaDe(), 3);
        return (c.fm() ? "FM · " : "SSB y CW · ") + mhz(c.subeDe(), 3) + " → " + mhz(c.bajaDe(), 3);
    }

    private void ponerCanal(Satelites.Canal c) {
        canal = c;
        SeguirSatelite s = suyo();
        baja = s != null && s.canal.equals(c) ? s.baja() : c.centro();
        poniendo = true;
        for (JComponent x : new JComponent[]{desdeB, donde, hastaB, ajusteT, ajuste}) x.setVisible(c.ancho());
        desdeB.setText(mhz(c.bajaDe(), 3));
        hastaB.setText(mhz(c.bajaA(), 3));
        donde.setValue(c.ancho() ? (int) Math.round((baja - c.bajaDe()) * 100.0 / (c.bajaA() - c.bajaDe())) : 50);
        ajuste.setValue(Math.max(-9000, Math.min(9000, LibroGuardiaUI.ConfigApp.getInt(C_AJUSTE + c.norad(), 0))));
        poniendo = false;
        if (c.que().equals(Satelites.TIEMPO) && rtlSuyo() != null) rtlSuyo().baja(baja);      // recibiendo una foto y cambiando a mano a la otra frecuencia
        pintar();
    }

    /** Dos veces por segundo. */
    private void latido() {
        if (!isShowing()) return;
        long ahora = System.currentTimeMillis();
        if (ahora - calculadoMs > 60_000) {
            if (sitio != null) datos.ponerAlDia(false, () -> SwingUtilities.invokeLater(this::calcular));
            calcular();
            return;
        }
        if (!filas.isEmpty() && filas.get(0).pase().pone() < ahora || local != app.horaLocal()) { calcular(); return; }
        pintar();
    }

    /** 2.70: lo que dicen las pestañas (imagen copiada…), unos segundos. */
    void avisar(String t) { aviso = t; avisoHasta = System.currentTimeMillis() + 5000; pintar(); }
    private String aviso = "";
    private long avisoHasta = 0;
    long frecuencia() { return baja; }
    /** El satélite que está pasando ahora y sus MHz: es de quien viene la imagen si se escucha con un walkie o moviendo la emisora a mano. */
    String[] pasando() {
        long t = System.currentTimeMillis();
        return elegida != null && canal != null && elegida.pase().sale() <= t && t < elegida.pase().pone() ? new String[]{elegida.sat().nombre(), mhz(baja, 3)} : new String[]{"", ""};
    }
    /** Al ir a las imágenes o a las fotos se enseña el próximo pase de los que las mandan; si hay algo en marcha, no se toca nada. */
    private void cambiarPestana() {
        int i = pestanas.getSelectedIndex(), que = i == P_IMAGENES ? IMAGENES : TIEMPO;
        boolean ocupado = SeguirSatelite.actual() != null && SeguirSatelite.actual().enMarcha() || EscuchaRtl.actual() != null && EscuchaRtl.actual().sat != null;
        if (i != P_PASES && !ocupado && tipo.getSelectedIndex() != que) tipo.setSelectedIndex(que);
        if (i == P_IMAGENES) sstv.activar();
        else if (i == P_TIEMPO) fotos.activar();
    }

    private void decir(String t, Color c) { estado.setText(t); estado.setForeground(c); estado.setToolTipText(t.isBlank() ? null : t); }

    private void pintar() {
        long ahora = System.currentTimeMillis();
        SeguirSatelite s = suyo();
        if (elegida == null || canal == null) {
            nombre.setText(" ");
            cuando.setText(" ");
            for (JLabel l : new JLabel[]{rumbo, alto, sube, bajaTxt, subeAhora, bajaAhora}) l.setText("—");
            subeNota.setText(" ");
            bajaNota.setText(" ");
            for (JComponent x : new JComponent[]{canales, desdeB, donde, hastaB, ajusteT, ajuste}) x.setVisible(false);
            seguir.setEnabled(false);
            conRtl.setEnabled(false);
            apuntar.setEnabled(false);
            cielo.pon(null, null);
            if (sitio == null) decir("Falta tu locator: ponlo en Mi Estación → Operador.", NARANJA);
            else if (datos.bajando() && datos.lista().isEmpty()) decir("Bajando los datos de los satélites…", EstiloB26.AMBAR);
            else if (datos.lista().isEmpty()) decir(datos.fallo().isEmpty() ? "No hay datos de los satélites." : datos.fallo() + ". Se vuelve a probar solo.", NARANJA);
            else decir("No pasa ninguno en 24 horas con esos filtros.", CLARO);
            return;
        }
        Orbita.Pase p = elegida.pase();
        Orbita.Vista v = elegida.sat().orbita().desde(sitio, ahora);
        boolean ya = p.sale() <= ahora && ahora < p.pone();
        String como = elegida.sat().enTitulo();
        nombre.setFont(new Font("Arial", Font.BOLD, como.length() > 16 ? 17 : 22));
        nombre.setText(como);
        cuando.setText(ya ? "Pasando ahora: quedan " + dura(p.pone() - ahora) : ahora < p.sale() ? "Empieza en " + dura(p.sale() - ahora) : "Ya se ha puesto");
        cuando.setForeground(ya ? VERDE : CLARO);
        double r = ya && v != null ? v.rumbo() : p.rumboSale();
        rumbo.setText(Math.round(r) % 360 + "° " + Orbita.hacia(r));
        alto.setText(ya && v != null ? Math.round(Math.max(0, v.altura())) + "°" : "0°");
        cielo.pon(elegida, ya ? v : null);
        if (s != null && s.canal.equals(canal) && s.baja() != baja) {      // ha movido el dial
            baja = s.baja();
            poniendo = true;
            if (canal.ancho()) donde.setValue((int) Math.round((baja - canal.bajaDe()) * 100.0 / (canal.bajaA() - canal.bajaDe())));
            poniendo = false;
        }
        EscuchaRtl t = canal.que().equals(Satelites.TIEMPO) ? rtlSuyo() : null;
        if (t != null && t.baja() != baja) for (int i = 0; i < elegida.sat().canales().size(); i++) {      // la foto del tiempo no estaba en esta frecuencia y se ha ido a la otra
            Satelites.Canal c = elegida.sat().canales().get(i);
            if (!c.que().equals(Satelites.TIEMPO) || c.bajaDe() != t.baja()) continue;
            canal = c;
            baja = t.baja();
            poniendo = true;
            canales.setSelectedIndex(i);
            poniendo = false;
            break;
        }
        long b = baja, u = canal.subidaDe(Math.max(canal.bajaDe(), Math.min(canal.bajaA(), b)));
        int aj = canal.ancho() ? (Integer) ajuste.getValue() : 0;
        boolean lejos = v == null || v.altura() < -8;      // antes de que salga, lo que habrá que poner al empezar
        Orbita.Vista w = lejos ? elegida.sat().orbita().desde(sitio, p.sale()) : v;
        bajaAhora.setText(w == null ? "—" : mhz(s != null && s.escucha() > 0 ? s.escucha() : w.seOye(b) + canal.corre(), 4));
        subeAhora.setText(u <= 0 ? "solo escuchar" : w == null ? "—" : mhz(s != null && s.transmite() > 0 ? s.transmite() : w.hayQueTransmitir(u + aj), 4));
        subeAhora.setFont(subeAhora.getFont().deriveFont(u <= 0 ? 16f : 24f));
        bajaTxt.setText("La del satélite: " + mhz(b, 3));
        sube.setText(u <= 0 ? " " : "La del satélite: " + mhz(u, 3) + (aj == 0 ? "" : aj > 0 ? " + " + aj + " Hz" : " − " + -aj + " Hz"));
        bajaNota.setText(canal.que().equals(Satelites.TIEMPO) ? "Fotos del tiempo · con un RTL-SDR" : canal.modoBaja() + (canal.nota().isEmpty() ? "" : " · " + canal.nota()) + (canal.corre() != 0 ? " (sonará a 700 Hz)" : ""));
        subeNota.setText(u <= 0 ? "No transmitas aquí: es la frecuencia del satélite" : canal.modoSube() + (canal.fm() ? canal.tono() > 0 ? " · subtono " + String.format(Locale.GERMANY, "%.1f", canal.tono()) + " Hz" : " · sin subtono" : canal.alReves() ? " · va al revés que la bajada" : ""));
        boolean delTiempo = canal.que().equals(Satelites.TIEMPO);
        apuntar.setVisible(u > 0);      // a los que solo se escuchan no se les contesta
        apuntar.setEnabled(true);
        String pega = SeguirSatelite.pega(app, canal);
        if (s != null) {
            seguir.setText("DEJAR DE SEGUIRLO");
            seguir.setEnabled(true);
            seguir.setToolTipText("La emisora vuelve a como estaba");
            decir("Siguiendo a " + s.sat.nombre() + " con la emisora. EN PRUEBAS." + (s.canal.soloEscuchar() ? "" : " Transmite tú con el micro."), VERDE);
        } else {
            boolean pronto = p.sale() - ahora < 15 * 60_000L;
            SeguirSatelite otro = SeguirSatelite.actual();
            seguir.setText("SEGUIR CON LA EMISORA");
            seguir.setEnabled(pega == null && pronto);
            seguir.setToolTipText(pega != null ? pega : !pronto ? "Se puede desde 15 minutos antes del pase" : u <= 0 ? "Pone la frecuencia y el modo, y la va corrigiendo durante el pase. No transmite"
                    : "Pone las dos frecuencias, los modos y el subtono, y los va corrigiendo durante el pase. No transmite");
            if (otro != null && otro.enMarcha()) decir("La emisora está siguiendo a " + otro.sat.nombre() + ".", VERDE);
            else decir(!ultimoFin.isEmpty() ? ultimoFin : !pronto ? "Se podrá seguir con la emisora o recibir con el RTL-SDR desde 15 minutos antes." : pega != null ? pega : " ", ultimoFin.isEmpty() ? EstiloB26.NOTA : NARANJA);
        }
        // 2.69: con el RTL-SDR, sin emisora
        EscuchaRtl e = EscuchaRtl.actual(), mio = rtlSuyo();
        String no = mio != null ? null : EscuchaRtl.pega(app);
        boolean yaMismo = p.sale() - ahora < 15 * 60_000L;
        conRtl.setText(mio == null ? "RECIBIR CON EL RTL-SDR" : delTiempo ? "PARAR Y GUARDAR LA FOTO" : "PARAR EL RTL-SDR");
        conRtl.setEnabled(mio != null || no == null && yaMismo);
        conRtl.setToolTipText(mio != null ? "Deja de recibir" : no != null ? no : !yaMismo ? "Se puede desde 15 minutos antes del pase" : delTiempo ? "La foto de este pase se va viendo aquí mismo y se guarda sola"
                : canal.que().equals(Satelites.SSTV) ? "Las imágenes se van viendo aquí mismo, sin emisora, y se guardan solas" : "Se oye por los altavoces del ordenador, sin emisora");
        if (mio != null && s == null) decir(!mio.texto().isEmpty() ? mio.texto() : "Recibiendo a " + mio.sat.nombre() + " con el RTL-SDR" + (mio.audio == null ? "." : mio.senal() > 5 ? ": señal " + Math.round(mio.senal()) + " dB." : ": todavía no se oye."), VERDE);
        else if (e != null && e.sat != null && mio == null && s == null && ultimoFin.isEmpty()) decir("El RTL-SDR está recibiendo a " + e.sat.nombre() + ".", VERDE);
        if (ahora < avisoHasta) decir(aviso, CLARO);
    }
    private String ultimoFin = "";
    private EscuchaRtl rtlSuyo() { EscuchaRtl e = EscuchaRtl.actual(); return e != null && e.sat != null && elegida != null && canal != null && e.sat.norad() == elegida.sat().norad() && (e.canal.equals(canal) || e.canal.que().equals(Satelites.TIEMPO) && canal.que().equals(Satelites.TIEMPO)) ? e : null; }

    // ------------------------------------------------------------------ los botones
    private void seguir() {
        if (suyo() != null) { SeguirSatelite.dejar(""); return; }
        if (elegida == null || canal == null || SeguirSatelite.pega(app, canal) != null) return;
        ultimoFin = "";
        SeguirSatelite[] x = {null};
        x[0] = SeguirSatelite.empezar(app, elegida.sat(), canal, sitio, elegida.pase(), baja, canal.ancho() ? (Integer) ajuste.getValue() : 0, () -> {
            SeguirSatelite s = x[0];
            if (s != null && !s.enMarcha() && s.fin() != null && !s.fin().isEmpty()) ultimoFin = s.fin() + ". Se ha dejado de seguir.";
            if (isDisplayable()) pintar();
        });
        if (canal.que().equals(Satelites.SSTV) && suyo() != null) irA(P_IMAGENES);
        pintar();
    }
    private void irA(int p) { if (pestanas.getSelectedIndex() != p) pestanas.setSelectedIndex(p); else cambiarPestana(); }

    /** 2.69 */
    private void conRtl() {
        if (rtlSuyo() != null) { EscuchaRtl.parar(""); pintar(); return; }
        if (elegida == null || canal == null) return;
        String no = EscuchaRtl.pega(app);
        if (no != null) { ultimoFin = no; pintar(); return; }
        ultimoFin = "";
        if (canal.que().equals(Satelites.TIEMPO)) { fotos.recibir(elegida.sat(), canal, sitio, elegida.pase()); irA(P_TIEMPO); pintar(); return; }
        EscuchaRtl[] x = {null};
        x[0] = EscuchaRtl.satelite(elegida.sat(), canal, sitio, elegida.pase(), baja, null, () -> {
            EscuchaRtl e = x[0];
            if (e != null && !e.activa() && !e.fin().isEmpty()) ultimoFin = e.fin() + ".";
            if (isDisplayable()) pintar();
        });
        boolean imagenes = canal.que().equals(Satelites.SSTV);
        x[0].audio.altavoz(!imagenes || "SI".equals(LibroGuardiaUI.ConfigApp.get(EscuchaRtl.C_ALTAVOZ, "NO")));
        if (imagenes) irA(P_IMAGENES);
        pintar();
    }

    private void apuntar() {
        if (canal == null || canal.soloEscuchar()) return;
        long u = canal.subidaDe(baja);
        if (suyo() == null) {
            LibroGuardiaUI.PorSatelite p = new LibroGuardiaUI.PorSatelite(Via.SATELITE + " " + elegida.sat().nombre(), canal.fm() ? "FM" : "SSB", u, baja, false, elegida.pase().pone() + 120_000);
            app.apuntarPorSatelite(p);
        }
        app.toFront();
        app.txtIndicativo.requestFocusInWindow();
    }

    private void cerrar() {
        if (SeguirSatelite.actual() != null && SeguirSatelite.actual().enMarcha()) {
            Object[] op = {"Dejar de seguirlo", "Seguir"};
            int r = JOptionPane.showOptionDialog(this, "Estás siguiendo a " + SeguirSatelite.actual().sat.nombre() + " con la emisora.\n¿Dejar de seguirlo y cerrar?", "Satélites", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, op, op[1]);
            if (r != 0) return;
            SeguirSatelite.dejar("");
        }
        EscuchaRtl e = EscuchaRtl.actual();
        if (e != null && e.sat != null) {
            Object[] op = {"Parar y cerrar", "Seguir"};
            if (JOptionPane.showOptionDialog(this, "Se está recibiendo a " + e.sat.nombre() + " con el RTL-SDR.\n" + (fotos.recibiendo() ? "¿Parar, guardar lo que haya llegado de la foto y cerrar?" : "¿Parar y cerrar?"), "Satélites",
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, op, op[1]) != 0) return;
        }
        dispose();
    }

    @Override public void dispose() {
        reloj.stop();
        fotos.cerrar();
        sstv.desactivar();
        if (EscuchaRtl.actual() != null && EscuchaRtl.actual().sat != null) EscuchaRtl.parar("");
        if (abierta == this) abierta = null;
        super.dispose();
    }

    // ------------------------------------------------------------------ el cielo
    /** El cielo visto desde aquí: el borde es el horizonte y el centro, encima de la cabeza. El norte, arriba. */
    private final class Cielo extends JComponent {
        private Fila fila;
        private Orbita.Vista ahora;
        private final List<Orbita.Vista> camino = new ArrayList<>();
        Cielo() { setPreferredSize(new Dimension(280, 250)); setToolTipText("El cielo desde tu casa: el borde es el horizonte y el centro, justo encima. El norte está arriba."); }
        void pon(Fila f, Orbita.Vista v) {
            if (f != fila) {
                fila = f;
                camino.clear();
                if (f != null) for (int i = 0; i <= 60; i++) { Orbita.Vista x = f.sat().orbita().desde(sitio, f.pase().sale() + f.pase().duraMs() * i / 60.0); if (x != null) camino.add(x); }
            }
            ahora = v;
            repaint();
        }
        private Point2D.Double punto(double cx, double cy, double r, Orbita.Vista v) {
            double d = r * (90 - Math.max(0, v.altura())) / 90, a = Math.toRadians(v.rumbo());
            return new Point2D.Double(cx + d * Math.sin(a), cy - d * Math.cos(a));
        }
        @Override protected void paintComponent(Graphics g0) {
            double r = Math.min(getWidth(), getHeight()) / 2.0 - 24, cx = getWidth() / 2.0, cy = getHeight() / 2.0;
            if (r < 24) return;      // en una pantalla muy baja no cabe: quedan los números
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(TABLA);
            g.fill(new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r));
            g.setColor(EstiloB26.LINEA);
            for (int k = 1; k <= 3; k++) g.draw(new Ellipse2D.Double(cx - r * k / 3, cy - r * k / 3, 2 * r * k / 3, 2 * r * k / 3));
            g.draw(new Line2D.Double(cx - r, cy, cx + r, cy));
            g.draw(new Line2D.Double(cx, cy - r, cx, cy + r));
            g.setFont(new Font("Arial", Font.BOLD, 13));
            g.setColor(EstiloB26.NOTA);
            FontMetrics fm = g.getFontMetrics();
            String[] l = {"N", "E", "S", "O"};
            for (int k = 0; k < 4; k++) { double a = Math.PI / 2 * k, x = cx + (r + 15) * Math.sin(a), y = cy - (r + 15) * Math.cos(a); g.drawString(l[k], (float) (x - fm.stringWidth(l[k]) / 2.0), (float) (y + fm.getAscent() / 2.0 - 2)); }
            g.setFont(new Font("Arial", Font.PLAIN, 10));
            g.drawString("30°", (float) cx + 3, (float) (cy - r * 2 / 3 + 11));
            g.drawString("60°", (float) cx + 3, (float) (cy - r / 3 + 11));
            if (camino.size() > 1) {
                Path2D p = new Path2D.Double();
                for (int i = 0; i < camino.size(); i++) { Point2D.Double q = punto(cx, cy, r, camino.get(i)); if (i == 0) p.moveTo(q.x, q.y); else p.lineTo(q.x, q.y); }
                g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.setColor(new Color(88, 150, 230));
                g.draw(p);
                Point2D.Double a = punto(cx, cy, r, camino.get(camino.size() - 4)), b = punto(cx, cy, r, camino.get(camino.size() - 1));      // una flecha donde se pone
                double an = Math.atan2(b.y - a.y, b.x - a.x);
                Path2D f = new Path2D.Double();
                f.moveTo(b.x - 11 * Math.cos(an - 0.45), b.y - 11 * Math.sin(an - 0.45));
                f.lineTo(b.x, b.y);
                f.lineTo(b.x - 11 * Math.cos(an + 0.45), b.y - 11 * Math.sin(an + 0.45));
                g.draw(f);
                Point2D.Double q = punto(cx, cy, r, ahora != null ? ahora : camino.get(0));
                g.setColor(ahora != null ? EstiloB26.AMBAR : TABLA);
                g.fill(new Ellipse2D.Double(q.x - 7, q.y - 7, 14, 14));
                g.setColor(ahora != null ? Color.WHITE : new Color(88, 150, 230));
                g.setStroke(new BasicStroke(2f));
                g.draw(new Ellipse2D.Double(q.x - 7, q.y - 7, 14, 14));
            }
            g.dispose();
        }
    }
}
