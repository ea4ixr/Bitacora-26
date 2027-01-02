import javax.swing.*;
import javax.swing.table.*;
import java.awt.*;
import java.awt.event.*;
import java.time.*;
import java.util.*;
import java.util.List;

/**
 * 2.75: RADIO: las emisoras de radio. Se elige qué oír (la FM de aquí, la onda corta y media de otros países, o cualquier emisora del mundo por
 * internet) y cómo (con el RTL-SDR, con la emisora o por el ordenador). Con el RTL-SDR, además, su cascada, para buscar a mano.
 */
final class VentanaRadio extends JFrame {
    private static VentanaRadio abierta;
    private static final Color CLARO = new Color(220, 228, 240), VERDE = new Color(120, 220, 130), NARANJA = new Color(255, 170, 60), TABLA = new Color(17, 24, 36);
    private static final String C_PESTANA = "RADIO_PESTANA", C_FM = "RADIO_FM_HZ", C_OC = "RADIO_OC_HZ", C_VOLUMEN = "RADIO_VOLUMEN", C_CON = "RADIO_OC_CON", C_IDIOMA = "RADIO_IDIOMA", C_PAIS = "RADIO_PAIS", C_CERCA = "RADIO_CERCA",
            C_ANCHO_OC = "RADIO_ANCHO_OC";
    private static final int P_FM = 0, P_OC = 1, P_NET = 2, P_MIAS = 3;
    private static final int[] ANCHOS = {10, 20, 50, 100, 200, 400, 800, 1200, 2000};

    private final LibroGuardiaUI app;
    private final JTabbedPane pestanas = new JTabbedPane();
    private final CascadaPropia cascada = new CascadaPropia(ANCHOS, this::pinchar, this::rueda);
    private final javax.swing.Timer reloj = new javax.swing.Timer(100, e -> latido());

    // ---- lo que suena
    private String tipo = "";      // FM, OC, NET o «» = nada
    private long hz = 0;
    private String nombre = "", url = "", iso = "", fallo = "";
    private EscuchaRtl rtl;
    private boolean conEmisora = false;
    private final JLabel numero = new JLabel("—"), unidad = nota(" "), titulo = new JLabel(" "), detalle = nota(" "), estado = new JLabel(" ") { @Override public Dimension getPreferredSize() { return new Dimension(300, super.getPreferredSize().height); } };
    private final JTextArea texto = new JTextArea(3, 20);
    private final JButton menos = new JButton("◄"), mas = new JButton("►"), oir = new JButton("OÍR"), guardarla = new JButton("GUARDAR EN MIS EMISORAS"), otraVez = new JButton("Probar otra vez"), ajustes = new JButton("RTL-SDR…");
    private final JSlider volumen = new JSlider(0, 100, Math.max(0, Math.min(100, LibroGuardiaUI.ConfigApp.getInt(C_VOLUMEN, 80))));

    /** 2.76: la frecuencia, escrita: «89,9» en la FM; «9690», «9.690» o «9,69» en onda corta. */
    private final JTextField dial = new JTextField(7);
    private final JLabel dialUnidad = nota("MHz");
    private final JButton ponerDial = new JButton("PONER");

    // ---- FM
    private final List<MisRadios.EnFm> fm = new ArrayList<>(MisRadios.fm());
    private final AbstractTableModel mFm;
    private final JTable tFm;
    private final JButton buscarFm = new JButton("BUSCAR EMISORAS");
    private final JLabel notaFm = nota(" ");
    private BuscaFm busca;
    private long antesDeBuscar = 0;
    private int cambiosFm = 0;
    /** 2.76: el nombre de la que suena, puesto a mano. */
    private final JButton nombrar = new JButton("PONERLE NOMBRE");

    // ---- onda corta y media
    private final List<OndaCorta.Emision> enOc = new ArrayList<>();
    private final AbstractTableModel mOc;
    private final JTable tOc;
    private final JCheckBox ahora = new JCheckBox("Solo las que emiten ahora", true), cerca = new JCheckBox("Dirigidas hacia aquí", !"NO".equals(LibroGuardiaUI.ConfigApp.get(C_CERCA, "SI")));
    private final JComboBox<String> idioma = new JComboBox<>(), banda = new JComboBox<>(), con = new JComboBox<>();
    private final JTextField buscaOc = new JTextField(12);
    private final JLabel notaOc = nota(" ");
    private long filtradoMs = 0;
    private boolean poniendo = false;

    // ---- por internet
    private List<RadioInternet.Estacion> encontradas = List.of(), enNet = List.of();
    private final AbstractTableModel mNet;
    private final JTable tNet;
    private final JTextField buscaNet = new JTextField(14);
    private final JComboBox<String> pais = new JComboBox<>(), estilo = new JComboBox<>();
    private final JCheckBox todas = new JCheckBox("También las que se abren en el navegador");
    private final JButton buscarNet = new JButton("BUSCAR");
    private final JLabel notaNet = nota(" ");
    private final List<String[]> paises = OndaCorta.paises();
    private static final String[][] ESTILOS = {{"Todos", ""}, {"Noticias", "news"}, {"Pop", "pop"}, {"Rock", "rock"}, {"Clásica", "classical"}, {"Jazz", "jazz"}, {"Flamenco", "flamenco"}, {"Latina", "latin"}, {"Electrónica", "electronic"},
            {"Deportes", "sport"}, {"Años 80", "80s"}, {"Infantil", "kids"}};
    private int vezNet = 0;

    // ---- las mías
    private final List<MisRadios.Radio> mias = new ArrayList<>(MisRadios.mias());
    private final AbstractTableModel mMias;
    private final JTable tMias;
    private final JButton quitar = new JButton("QUITAR DE LA LISTA");

    static void abrir(LibroGuardiaUI app) {
        if (abierta == null) abierta = new VentanaRadio(app);
        if ((abierta.getExtendedState() & Frame.ICONIFIED) != 0) abierta.setExtendedState(Frame.NORMAL);
        abierta.setVisible(true);
        abierta.toFront();
    }

    private VentanaRadio(LibroGuardiaUI app) {
        super(Utilidades.RADIO);
        this.app = app;
        try { setIconImages(app.getIconImages()); } catch (Exception ignored) { }
        // ---- las tablas
        mFm = modelo(new String[]{"MHz", "Emisora", "Señal"}, fm::size, (f, c) -> { MisRadios.EnFm e = fm.get(f); return c == 0 ? mhz(e.hz) : c == 1 ? e.nombre.isEmpty() ? "—" : e.nombre : e.db < 1 ? "—" : Math.round(e.db) + " dB"; });
        tFm = tabla(mFm, new int[]{70, 260, 70}, f -> { MisRadios.EnFm e = fm.get(f); oirFm(e.hz, e.nombre); }, f -> MisRadios.FM.equals(tipo) && fm.get(f).hz == hz);
        mOc = modelo(new String[]{"kHz", "Emisora", "Idioma", "País", "Hacia", "Horario"}, enOc::size, (f, c) -> { OndaCorta.Emision e = enOc.get(f); return switch (c) { case 0 -> khz(Math.round(e.khz() * 1000)); case 1 -> e.nombre(); case 2 -> e.enQue(); case 3 -> e.pais(); case 4 -> e.aDonde(); default -> horario(e); }; });
        tOc = tabla(mOc, new int[]{62, 190, 100, 100, 110, 96}, f -> { OndaCorta.Emision e = enOc.get(f); oirOc(Math.round(e.khz() * 1000), e.nombre()); }, f -> MisRadios.OC.equals(tipo) && Math.round(enOc.get(f).khz() * 1000) == hz && enOc.get(f).nombre().equals(nombre));
        mNet = modelo(new String[]{"Emisora", "País", "Estilo", "Calidad"}, () -> enNet.size(), (f, c) -> { RadioInternet.Estacion e = enNet.get(f); return switch (c) { case 0 -> e.nombre(); case 1 -> OndaCorta.pais(e.iso()); case 2 -> e.estilo(); default -> e.seToca() ? e.calidad() : "en el navegador"; }; });
        tNet = tabla(mNet, new int[]{250, 100, 170, 100}, f -> oirNet(enNet.get(f)), f -> MisRadios.NET.equals(tipo) && enNet.get(f).url().equals(url));
        mMias = modelo(new String[]{"Emisora", "Dónde"}, mias::size, (f, c) -> { MisRadios.Radio r = mias.get(f); return c == 0 ? r.nombre() : switch (r.tipo()) { case MisRadios.FM -> "FM · " + mhz(r.hz()) + " MHz"; case MisRadios.OC -> (r.hz() < 1_620_000 ? "Onda media · " : "Onda corta · ") + khz(r.hz()) + " kHz"; default -> "Internet" + (r.iso().isEmpty() ? "" : " · " + OndaCorta.pais(r.iso())); }; });
        tMias = tabla(mMias, new int[]{280, 220}, f -> oirMia(mias.get(f)), f -> mias.get(f).tipo().equals(tipo) && (MisRadios.NET.equals(tipo) ? mias.get(f).donde().equals(url) : mias.get(f).hz() == hz));

        LibroGuardiaUI.estiloPestanas(pestanas);
        pestanas.setOpaque(false);
        pestanas.setFocusable(false);
        pestanas.addTab("FM", pagina(filaFm(), tFm));
        pestanas.addTab("ONDA CORTA Y MEDIA", pagina(filaOc(), tOc));
        pestanas.addTab("POR INTERNET", pagina(filaNet(), tNet));
        pestanas.addTab("MIS EMISORAS", pagina(filaMias(), tMias));

        JPanel todo = new JPanel(new BorderLayout(0, 8));
        todo.setBackground(EstiloB26.FONDO);
        todo.setBorder(BorderFactory.createEmptyBorder(10, 14, 10, 14));
        JPanel medio = new JPanel(new BorderLayout(12, 0));
        medio.setOpaque(false);
        medio.add(pestanas, BorderLayout.CENTER);
        medio.add(suena(), BorderLayout.EAST);
        todo.add(medio, BorderLayout.CENTER);
        JPanel sur = new JPanel(new BorderLayout(0, 6));
        sur.setOpaque(false);
        cascada.panel.setPreferredSize(new Dimension(900, EstiloB26.altoPantalla() < 800 ? 140 : 200));
        sur.add(cascada.panel, BorderLayout.CENTER);
        JPanel pie = new JPanel(new BorderLayout(10, 0)), bs = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        pie.setOpaque(false);
        bs.setOpaque(false);
        estado.setFont(new Font("Arial", Font.BOLD, 13));
        estado.setForeground(CLARO);
        JButton cerrar = new JButton("Cerrar");
        cerrar.addActionListener(e -> cerrar());
        otraVez.addActionListener(e -> { fallo = ""; empezarRtl(); });
        ajustes.setToolTipText("Si está enchufado, si funciona, a qué va enchufado y por dónde suena");
        ajustes.addActionListener(e -> { VentanaRtl.abrir(app, this); if (rtl == null && !fallo.isEmpty()) { fallo = ""; empezarRtl(); } });
        for (JButton b : new JButton[]{otraVez, ajustes, cerrar}) bs.add(b);
        pie.add(estado, BorderLayout.CENTER);
        pie.add(bs, BorderLayout.EAST);
        sur.add(pie, BorderLayout.SOUTH);
        todo.add(sur, BorderLayout.SOUTH);
        setContentPane(todo);
        EstiloB26.ventana(this, Utilidades.RADIO);
        getRootPane().registerKeyboardAction(e -> cerrar(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() { @Override public void windowClosing(WindowEvent e) { cerrar(); } });
        int alto = EstiloB26.altoPantalla(), ancho = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().width;
        setMinimumSize(new Dimension(Math.min(980, ancho - 10), Math.min(600, alto - 20)));
        setSize(Math.min(1180, ancho - 20), Math.min(820, alto - 30));
        setLocationRelativeTo(app);
        pestanas.setSelectedIndex(Math.max(0, Math.min(P_MIAS, LibroGuardiaUI.ConfigApp.getInt(C_PESTANA, P_FM))));
        pestanas.addChangeListener(e -> otraPestana());
        OndaCorta.ponerAlDia(false, () -> SwingUtilities.invokeLater(() -> { idiomas(); filtrarOc(); }));
        idiomas();
        filtrarOc();
        BuscaFm.enEspana = enEspana();
        reloj.start();
        otraPestana();
        latido();
    }

    // ------------------------------------------------------------------ cómo está hecha
    private static JLabel nota(String t) { JLabel l = new JLabel(t); l.setFont(new Font("Arial", Font.PLAIN, 13)); l.setForeground(EstiloB26.NOTA); return l; }
    private static JCheckBox casilla(JCheckBox c) { c.setOpaque(false); c.setForeground(CLARO); c.setFocusable(false); return c; }
    private interface Celda { Object en(int f, int c); }
    private static AbstractTableModel modelo(String[] cab, java.util.function.IntSupplier filas, Celda celda) {
        return new AbstractTableModel() {
            @Override public int getRowCount() { return filas.getAsInt(); }
            @Override public int getColumnCount() { return cab.length; }
            @Override public String getColumnName(int c) { return cab[c]; }
            @Override public Object getValueAt(int f, int c) { return f < filas.getAsInt() ? celda.en(f, c) : ""; }
        };
    }
    /** Se pincha una vez y suena. La que está sonando, en verde. */
    private JTable tabla(AbstractTableModel m, int[] anchos, java.util.function.IntConsumer elegir, java.util.function.IntPredicate suena) {
        JTable t = new JTable(m);
        t.setRowHeight(26);
        t.setFont(new Font("Arial", Font.PLAIN, 13));
        t.setBackground(TABLA);
        t.setForeground(CLARO);
        t.setFillsViewportHeight(true);
        t.setShowVerticalLines(false);
        t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        t.getTableHeader().setReorderingAllowed(false);
        DefaultTableCellRenderer pinta = new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable x, Object v, boolean sel, boolean foco, int f, int c) {
                super.getTableCellRendererComponent(x, v, sel, false, f, c);
                boolean esta = f < m.getRowCount() && suena.test(f), primera = c == 0 || c == 1 && (x == tFm || x == tOc);
                if (!sel) { setBackground(TABLA); setForeground(esta ? VERDE : c == 0 ? EstiloB26.AMBAR : CLARO); }
                setFont(new Font("Arial", esta || primera ? Font.BOLD : Font.PLAIN, 13));
                setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 6));
                setToolTipText(v == null || v.toString().length() < 14 ? null : v.toString());
                return this;
            }
        };
        for (int i = 0; i < anchos.length; i++) { t.getColumnModel().getColumn(i).setPreferredWidth(anchos[i]); t.getColumnModel().getColumn(i).setCellRenderer(pinta); }
        t.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { int f = t.rowAtPoint(e.getPoint()); if (SwingUtilities.isLeftMouseButton(e) && f >= 0 && f < m.getRowCount()) elegir.accept(f); }
        });
        t.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "oir");
        t.getActionMap().put("oir", new AbstractAction() { @Override public void actionPerformed(ActionEvent e) { int f = t.getSelectedRow(); if (f >= 0 && f < m.getRowCount()) elegir.accept(f); } });
        return t;
    }
    private static JPanel pagina(JComponent filtros, JTable t) {
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.setOpaque(false);
        p.setBorder(BorderFactory.createEmptyBorder(8, 0, 0, 0));
        p.add(filtros, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(t);
        sp.setPreferredSize(new Dimension(640, 220));
        p.add(sp, BorderLayout.CENTER);
        return p;
    }
    private static JPanel fila(JComponent... cs) {
        JPanel f = new JPanel(new LibroGuardiaUI.FilaQueSeParte(FlowLayout.LEFT, 8, 3));
        f.setOpaque(false);
        for (JComponent c : cs) f.add(c);
        return f;
    }
    private static JPanel dos(JComponent a, JComponent b) { JPanel p = new JPanel(new BorderLayout()); p.setOpaque(false); p.add(a, BorderLayout.NORTH); JPanel q = fila(b); p.add(q, BorderLayout.SOUTH); return p; }

    private JComponent filaFm() {
        EstiloB26.principal(buscarFm);
        buscarFm.setToolTipText("Recorre la FM y apunta todas las que llegan a tu antena, con su nombre. Tarda uno o dos minutos");
        buscarFm.addActionListener(e -> { if (buscando()) pararBusqueda(); else buscar(); });
        nombrar.setToolTipText("Escribe tú el nombre de la emisora que suena. Se queda guardado");
        nombrar.addActionListener(e -> nombrarla());
        return fila(buscarFm, nombrar, notaFm);
    }
    private JComponent filaOc() {
        casilla(ahora).addActionListener(e -> filtrarOc());
        casilla(cerca).addActionListener(e -> { LibroGuardiaUI.ConfigApp.put(C_CERCA, cerca.isSelected() ? "SI" : "NO"); filtrarOc(); });
        cerca.setToolTipText("Las que apuntan su antena hacia Europa y alrededores: son las que mejor se oyen aquí");
        idioma.addActionListener(e -> { if (!poniendo) { LibroGuardiaUI.ConfigApp.put(C_IDIOMA, String.valueOf(idioma.getSelectedItem())); filtrarOc(); } });
        banda.addItem("Todas las bandas");
        for (OndaCorta.Banda b : OndaCorta.BANDAS) banda.addItem(b.nombre());
        banda.setMaximumRowCount(14);
        banda.addActionListener(e -> filtrarOc());
        escribir(buscaOc, this::filtrarOc);
        buscaOc.setToolTipText("Por el nombre, el país o la frecuencia");
        ponerCon();
        con.setToolTipText("Con qué se oye: el RTL-SDR, o tu emisora, que tiene que estar conectada");
        con.addActionListener(e -> {
            if (poniendo) return;
            LibroGuardiaUI.ConfigApp.put(C_CON, con.getSelectedIndex() == 1 ? "EMISORA" : "RTL");
            fallo = "";
            if (MisRadios.OC.equals(tipo)) { String n = nombre; long h = hz; parar(); if (con.getSelectedIndex() == 0) oirOc(h, n); } else otraPestana();
        });
        return dos(fila(nota("Oír con"), con, idioma, banda, nota("Buscar"), buscaOc), fila(ahora, cerca, notaOc));
    }
    private void ponerCon() {
        poniendo = true;
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        con.removeAllItems();
        con.addItem("el RTL-SDR");
        if (e != null) con.addItem("la emisora: " + e.nombre);
        if (e != null && "EMISORA".equals(LibroGuardiaUI.ConfigApp.get(C_CON, CascadaRtl.FI.equals(CascadaRtl.donde()) ? "EMISORA" : "RTL"))) con.setSelectedIndex(1);
        poniendo = false;
    }
    private JComponent filaNet() {
        poniendo = true;
        pais.addItem("Todos los países");
        for (String[] p : paises) pais.addItem(p[1]);
        String i = LibroGuardiaUI.ConfigApp.get(C_PAIS, "ES");
        for (int k = 0; k < paises.size(); k++) if (paises.get(k)[0].equals(i)) pais.setSelectedIndex(k + 1);
        pais.setMaximumRowCount(16);
        for (String[] s : ESTILOS) estilo.addItem(s[0]);
        estilo.setMaximumRowCount(ESTILOS.length);
        poniendo = false;
        pais.addActionListener(e -> { if (!poniendo) { LibroGuardiaUI.ConfigApp.put(C_PAIS, isoElegido()); buscarNet(); } });
        estilo.addActionListener(e -> { if (!poniendo) buscarNet(); });
        EstiloB26.principal(buscarNet);
        buscarNet.addActionListener(e -> buscarNet());
        buscaNet.addActionListener(e -> buscarNet());
        casilla(todas).addActionListener(e -> filtrarNet());
        todas.setToolTipText("Bitácora toca las que emiten en MP3. Las demás se pueden oír en el navegador de internet");
        return dos(fila(nota("Nombre"), buscaNet, nota("País"), pais, nota("Estilo"), estilo, buscarNet), fila(todas, notaNet));
    }
    private String isoElegido() { return pais.getSelectedIndex() <= 0 ? "" : paises.get(pais.getSelectedIndex() - 1)[0]; }
    private JComponent filaMias() {
        quitar.addActionListener(e -> {
            int f = tMias.getSelectedRow();
            if (f < 0 || f >= mias.size()) { decir("Elige en la lista la que quieres quitar", NARANJA); return; }
            mias.remove(f);
            MisRadios.mias(mias);
            mMias.fireTableDataChanged();
        });
        return fila(quitar, nota("Para añadir una, óyela y pulsa «GUARDAR EN MIS EMISORAS»"));
    }
    private static void escribir(JTextField t, Runnable r) {
        javax.swing.Timer espera = new javax.swing.Timer(300, e -> r.run());
        espera.setRepeats(false);
        t.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { espera.restart(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { espera.restart(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { }
        });
    }

    private JComponent suena() {
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.setOpaque(false);
        p.setPreferredSize(new Dimension(316, 300));
        JPanel caja = new JPanel(new BorderLayout(0, 4)), arriba = new JPanel(new BorderLayout(8, 0)), t = new JPanel(new BorderLayout(0, 2));
        caja.setOpaque(false);
        caja.setBorder(new EstiloB26.Recuadro("LO QUE SUENA"));
        arriba.setOpaque(false);
        t.setOpaque(false);
        numero.setFont(new Font("Arial", Font.BOLD, 40));
        numero.setForeground(EstiloB26.AMBAR);
        unidad.setVerticalAlignment(SwingConstants.BOTTOM);
        unidad.setBorder(BorderFactory.createEmptyBorder(0, 0, 8, 0));
        arriba.add(numero, BorderLayout.WEST);
        arriba.add(unidad, BorderLayout.CENTER);
        titulo.setFont(new Font("Arial", Font.BOLD, 20));
        titulo.setForeground(CLARO);
        texto.setEditable(false);
        texto.setFocusable(false);
        texto.setLineWrap(true);
        texto.setWrapStyleWord(true);
        texto.setOpaque(false);
        texto.setBorder(BorderFactory.createEmptyBorder());
        texto.setFont(new Font("Arial", Font.PLAIN, 14));
        texto.setForeground(CLARO);
        t.add(titulo, BorderLayout.NORTH);
        t.add(texto, BorderLayout.CENTER);
        t.add(detalle, BorderLayout.SOUTH);
        caja.add(arriba, BorderLayout.NORTH);
        caja.add(t, BorderLayout.CENTER);
        p.add(caja, BorderLayout.CENTER);
        JPanel m = new JPanel(new GridBagLayout());
        m.setOpaque(false);
        GridBagConstraints g = new GridBagConstraints();
        g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(0, 0, 6, 6);
        // 2.76: poner uno mismo la frecuencia
        JPanel d = new JPanel(new BorderLayout(8, 0)), du = new JPanel(new BorderLayout(6, 0));
        d.setOpaque(false);
        du.setOpaque(false);
        du.add(dial, BorderLayout.CENTER);
        du.add(dialUnidad, BorderLayout.EAST);
        dial.setHorizontalAlignment(SwingConstants.RIGHT);
        dial.addActionListener(e -> ponerDial());
        ponerDial.setMargin(new Insets(2, 10, 2, 10));
        ponerDial.addActionListener(e -> ponerDial());
        d.add(nota("Frecuencia"), BorderLayout.WEST);
        d.add(du, BorderLayout.CENTER);
        d.add(ponerDial, BorderLayout.EAST);
        g.gridx = 0; g.gridwidth = 3; g.weightx = 1; g.insets = new Insets(0, 0, 8, 0); m.add(d, g);
        g.gridy = 1; g.gridwidth = 1; g.weightx = 0; g.insets = new Insets(0, 0, 6, 6);
        for (JButton b : new JButton[]{menos, mas}) { b.setPreferredSize(new Dimension(54, 38)); b.setFont(new Font("Dialog", Font.BOLD, 14)); }
        menos.addActionListener(e -> rueda(-1));
        mas.addActionListener(e -> rueda(1));
        oir.setPreferredSize(new Dimension(150, 38));
        oir.setFont(new Font("Arial", Font.BOLD, 15));
        oir.addActionListener(e -> { if (sonando()) parar(); else volver(); });
        g.gridx = 0; m.add(menos, g);
        g.gridx = 1; g.weightx = 1; m.add(oir, g);
        g.gridx = 2; g.weightx = 0; g.insets = new Insets(0, 0, 6, 0); m.add(mas, g);
        JPanel v = new JPanel(new BorderLayout(8, 0));
        v.setOpaque(false);
        v.add(nota("Volumen"), BorderLayout.WEST);
        v.add(volumen, BorderLayout.CENTER);
        volumen.setOpaque(false);
        volumen.addChangeListener(e -> { ponerVolumen(); if (!volumen.getValueIsAdjusting()) LibroGuardiaUI.ConfigApp.putInt(C_VOLUMEN, volumen.getValue()); });
        g.gridy = 2; g.gridx = 0; g.gridwidth = 3; m.add(v, g);
        guardarla.addActionListener(e -> guardarla());
        g.gridy = 3; m.add(guardarla, g);
        p.add(m, BorderLayout.SOUTH);
        return p;
    }

    // ------------------------------------------------------------------ oír
    /** Lo escrito, en Hz; 0 = no vale. «corta»: está en la pestaña de onda corta y media. */
    static long leerDial(String t, boolean corta) {
        String s = t.trim().toLowerCase(Locale.ROOT).replaceAll("\\s*(mhz|khz)$", "").replace(" ", "").replace(',', '.');
        if (!s.matches("\\d{1,6}(\\.\\d{0,3})?")) return 0;
        double n = Double.parseDouble(s);
        boolean punto = s.contains(".");
        if (!punto && !corta && n >= 875 && n <= 1080) n /= 10;      // «899» es 89,9
        if (!punto && n >= 87_500 && n <= 108_000) n /= 1000;
        if (n >= 87.5 && n <= 108 && !(corta && !punto)) return Math.round(n * 10) * 100_000;
        if (punto && n >= 0.5 && n <= 30) return Math.round(n * 1000) * 1000;
        if (n >= 500 && n <= 30_000) return Math.round(n * 1000);
        return 0;
    }
    private void ponerDial() {
        int p = pestanas.getSelectedIndex();
        boolean corta = p == P_OC || p != P_FM && MisRadios.OC.equals(tipo);
        long f = leerDial(dial.getText(), corta);
        if (f == 0) { decir(corta ? "Escribe los kHz, de 500 a 30.000. Por ejemplo, 9690" : "Escribe los MHz, de 87,5 a 108. Por ejemplo, 89,9", NARANJA); return; }
        dial.selectAll();
        poner(estado, " ");
        if (f > 80_000_000) oirFm(f, nombreFm(f)); else oirOc(f, "");
        if (p == P_NET || p == (f > 80_000_000 ? P_OC : P_FM)) pestanas.setSelectedIndex(f > 80_000_000 ? P_FM : P_OC);
    }
    private static String mhz(long hz) { return String.format(Locale.ROOT, "%.1f", hz / 1e6).replace('.', ','); }
    private static String khz(long hz) { String s = String.valueOf(hz / 1000); if (s.length() > 3) s = s.substring(0, s.length() - 3) + "." + s.substring(s.length() - 3); return hz % 1000 == 0 ? s : s + "," + hz % 1000 / 100; }
    private boolean sonando() { return rtl != null && rtl.activa() || conEmisora || RadioInternet.actual() != null && RadioInternet.actual().activa(); }
    /** El volumen de la rueda sube como lo nota el oído. */
    private float volumenDe() { float v = volumen.getValue() / 100f; return v * v; }
    private void ponerVolumen() {
        if (rtl != null && rtl.audio != null) rtl.audio.volumen = volumenDe();
        RadioInternet r = RadioInternet.actual();
        if (r != null) r.volumen = volumenDe();
    }

    private void oirFm(long f, String n) {
        if (buscando()) pararBusqueda();
        dejarLoDemas(MisRadios.FM);
        tipo = MisRadios.FM;
        hz = f;
        nombre = n == null ? "" : n;
        iso = url = fallo = "";
        LibroGuardiaUI.ConfigApp.put(C_FM, "" + f);
        empezarRtl();
        latido();
    }
    private void oirOc(long f, String n) {
        if (buscando()) pararBusqueda();
        boolean emi = con.getSelectedIndex() == 1;
        dejarLoDemas(emi ? "" : MisRadios.OC);
        tipo = MisRadios.OC;
        hz = f;
        nombre = n == null ? "" : n;
        iso = url = fallo = "";
        LibroGuardiaUI.ConfigApp.put(C_OC, "" + f);
        if (emi) conLaEmisora(); else empezarRtl();
        latido();
    }
    private void conLaEmisora() {
        if (!app.catConectado) { conEmisora = false; fallo = "Conecta la emisora: botón «Conectar CAT» de la ventana principal"; return; }
        if (app.cat.transmiteEnPantalla() || VentanaDigitales.transmite()) { conEmisora = false; fallo = "Está transmitiendo: espera a que acabe"; return; }
        app.cat.irA(hz, ControlEmisora.MODO_AM);
        conEmisora = true;
    }
    private void oirNet(RadioInternet.Estacion e) {
        if (!e.seToca()) {
            LibroGuardiaUI.abrirEnElNavegador(e.web().matches("(?i)https?://.+") ? e.web() : e.url());
            decir(e.nombre() + ": se abre en el navegador", CLARO);
            return;
        }
        oirNet(e.url(), e.nombre(), e.iso());
    }
    private void oirNet(String u, String n, String i) {
        if (buscando()) pararBusqueda();
        dejarLoDemas(MisRadios.NET);
        tipo = MisRadios.NET;
        url = u;
        nombre = n;
        iso = i;
        hz = 0;
        fallo = "";
        RadioInternet.tocar(u, volumenDe(), () -> SwingUtilities.invokeLater(this::latido));
        latido();
    }
    private void oirMia(MisRadios.Radio r) {
        switch (r.tipo()) { case MisRadios.FM -> oirFm(r.hz(), r.nombre()); case MisRadios.OC -> oirOc(r.hz(), r.nombre()); default -> oirNet(r.donde(), r.nombre(), r.iso()); }
    }
    /** Lo que estuviera sonando de otra manera se calla. */
    private void dejarLoDemas(String queda) {
        if (!MisRadios.NET.equals(queda)) RadioInternet.parar();
        if (!MisRadios.FM.equals(queda) && !MisRadios.OC.equals(queda)) soltarRtl();
        conEmisora = false;
    }
    private void soltarRtl() {
        EscuchaRtl e = rtl;
        rtl = null;
        cascada.de(null);
        if (e != null && e.activa() && EscuchaRtl.actual() == e) EscuchaRtl.parar("");
    }
    private void parar() {
        if (buscando()) pararBusqueda();
        dejarLoDemas("");
        latido();
    }
    /** El botón OÍR: lo último que sonaba, o lo de esta pestaña. */
    private void volver() {
        fallo = "";
        if (MisRadios.NET.equals(tipo) && !url.isEmpty()) { oirNet(url, nombre, iso); return; }
        if (tipo.isEmpty()) { if (pestanas.getSelectedIndex() == P_OC) oirOc(ultima(C_OC, 9_690_000), ""); else oirFm(ultima(C_FM, 98_000_000), ""); return; }
        if (MisRadios.OC.equals(tipo)) oirOc(hz, nombre); else oirFm(hz, nombre);
    }
    private static long ultima(String clave, long fabrica) { try { return Long.parseLong(LibroGuardiaUI.ConfigApp.get(clave, "" + fabrica)); } catch (NumberFormatException e) { return fabrica; } }

    /** Pone el RTL-SDR en la frecuencia elegida; si ya lo tenía, solo lo mueve. */
    private void empezarRtl() {
        if (!MisRadios.FM.equals(tipo) && !MisRadios.OC.equals(tipo)) return;
        String modo = MisRadios.FM.equals(tipo) ? AudioRtl.RADIO : "AM";
        anchoDeAhora();
        if (rtl != null && rtl.activa()) {
            if (!modo.equals(modoRtl)) { rtl.otroModo(modo); modoRtl = modo; }
            rtl.audio.rds.olvidar();
            rtl.audio.altavoz(true);
            rtl.baja(hz);
        } else {
            String no = EscuchaRtl.pega();
            if (no != null) { fallo = no; return; }
            EscuchaRtl.Senal ve = cascada.senal();
            EscuchaRtl[] x = {null};
            rtl = x[0] = EscuchaRtl.propia(EscuchaRtl.RADIO, hz, modo, new EscuchaRtl.Senal() {
                @Override public void iq(float[] iq, int n) { ve.iq(iq, n); }
                @Override public void hueco(long n) { BuscaFm b = busca; if (b != null) b.hueco(n); }
                @Override public void ancha(float[] i, float[] q, int desde, int n, int muestras, double corrido) { BuscaFm b = busca; if (b != null && x[0] != null) b.mirar(i, q, desde, n, muestras, corrido, x[0].alDia()); ve.ancha(i, q, desde, n, muestras, corrido); }
            }, () -> { if (x[0] != null && !x[0].activa() && x[0] == rtl) { fallo = x[0].fin(); rtl = null; dejarDeBuscar(); cascada.de(null); latido(); } });
            modoRtl = modo;
            rtl.audio.altavoz(true);
            cascada.de(rtl);
        }
        ponerVolumen();
        cascada.centro(hz);
        cascada.panel.centrar();
    }
    private String modoRtl = "", anchoPuesto = "";
    private void anchoDeAhora() {
        String t = MisRadios.OC.equals(tipo) ? C_ANCHO_OC : ControlEmisora.C_ANCHO_FM;
        if (t.equals(anchoPuesto)) return;
        anchoPuesto = t;
        cascada.anchoDe(t, t.equals(C_ANCHO_OC) ? 400 : 2000);
        cascada.panel.setSoloVer(false, t.equals(C_ANCHO_OC) ? 0 : 1.5f);
        cascada.panel.setModo(t.equals(C_ANCHO_OC) ? "AM" : AudioRtl.RADIO);
        if (rtl != null) rtl.ancha(cascada.panel.anchoHz() > CascadaRtl.Anchas.DESDE);
    }

    /** Las emisoras de onda corta van de 5 en 5 kHz, y las de onda media, de 9 en 9. */
    private static long paso(long f) { return f < 1_620_000 ? 9_000 : 5_000; }
    private static long raya(long f) { return f < 1_620_000 ? 531_000 + Math.round((f - 531_000) / 9_000.0) * 9_000 : Math.round(f / 5_000.0) * 5_000; }
    /** Pinchar en la cascada. */
    private void pinchar(long f) {
        if (MisRadios.FM.equals(tipo)) { long r = Math.round(f / 100_000.0) * 100_000; if (r >= 87_500_000 && r <= 108_000_000) oirFm(r, nombreFm(r)); }
        else if (MisRadios.OC.equals(tipo) && !conEmisora) { long r = cascada.panel.anchoHz() > 100_000 ? raya(f) : Math.round(f / 1000.0) * 1000; if (r >= 500_000 && r <= 30_000_000) oirOc(r, ""); }
    }
    private void rueda(int giro) {
        if (buscando()) return;
        if (MisRadios.FM.equals(tipo)) { long r = Math.round(hz / 100_000.0) * 100_000 + giro * 100_000L; if (r < 87_500_000) r = 108_000_000; if (r > 108_000_000) r = 87_500_000; oirFm(r, nombreFm(r)); }
        else if (MisRadios.OC.equals(tipo)) { long r = raya(hz); r = r != hz && (giro > 0) == (r > hz) ? r : r + giro * paso(hz); if (r >= 500_000 && r <= 30_000_000) oirOc(r, ""); }
    }
    private String nombreFm(long f) { for (MisRadios.EnFm e : fm) if (e.hz == f) return e.nombre; return ""; }
    /** Lo está usando otra ventana para algo suyo: no se le quita sin que lo pida. */
    private static String ocupado() { EscuchaRtl e = EscuchaRtl.actual(); return e != null && (e.sat != null || EscuchaRtl.SSTV.equals(e.para) || EscuchaRtl.AVIONES.equals(e.para)) ? e.quien() : null; }

    private void otraPestana() {
        int p = pestanas.getSelectedIndex();
        LibroGuardiaUI.ConfigApp.putInt(C_PESTANA, p);
        if (rtl == null && ocupado() != null && (p == P_FM || p == P_OC && con.getSelectedIndex() == 0)) { decir("El RTL-SDR lo está usando " + ocupado() + ". Elige una emisora o pulsa OÍR para cogerlo", CLARO); latido(); return; }
        if (p == P_OC) ponerCon();
        if (p == P_NET && encontradas.isEmpty() && vezNet == 0) buscarNet();
        if (p == P_FM && !MisRadios.FM.equals(tipo)) { if (!sonando() || MisRadios.OC.equals(tipo) && !conEmisora) { long f = ultima(C_FM, fm.isEmpty() ? 98_000_000 : fm.get(0).hz); oirFm(f, nombreFm(f)); } }
        if (p == P_OC && !MisRadios.OC.equals(tipo) && con.getSelectedIndex() == 0 && (!sonando() || MisRadios.FM.equals(tipo))) oirOc(ultima(C_OC, 9_690_000), "");
        latido();
    }

    private void guardarla() {
        if (tipo.isEmpty()) return;
        MisRadios.Radio r = new MisRadios.Radio(tipo, MisRadios.NET.equals(tipo) ? url : "" + hz, comoSeLlama(), iso);
        for (MisRadios.Radio x : mias) if (x.misma(r)) { decir("Ya la tienes en «Mis emisoras»", CLARO); return; }
        mias.add(r);
        MisRadios.mias(mias);
        mMias.fireTableDataChanged();
        decir("Guardada en «Mis emisoras»: " + r.nombre(), VERDE);
    }
    private String comoSeLlama() {
        String n = MisRadios.FM.equals(tipo) && rtl != null && !rtl.audio.rds.nombre().isEmpty() ? rtl.audio.rds.nombre() : nombre;
        if (!n.isEmpty()) return n;
        if (MisRadios.OC.equals(tipo)) { List<OndaCorta.Emision> l = OndaCorta.en(hz, ZonedDateTime.now()); return l.isEmpty() ? khz(hz) + " kHz" : l.get(0).nombre(); }
        return mhz(hz) + " MHz";
    }

    // ------------------------------------------------------------------ buscar en la FM
    private boolean buscando() { return busca != null; }
    private void buscar() {
        antesDeBuscar = MisRadios.FM.equals(tipo) ? hz : ultima(C_FM, 98_000_000);
        dejarLoDemas(MisRadios.FM);
        BuscaFm.enEspana = enEspana();
        BuscaFm b = new BuscaFm();
        tipo = MisRadios.FM;
        hz = b.parada;
        nombre = iso = url = fallo = "";
        empezarRtl();
        if (rtl == null) { b.parar(); hz = antesDeBuscar; latido(); return; }
        cambiosFm = 0;
        busca = b;
        rtl.ancha(true);
        rtl.audio.altavoz(false);
        latido();
    }
    private void dejarDeBuscar() { BuscaFm b = busca; busca = null; if (b != null) b.parar(); }
    private void pararBusqueda() {
        boolean estaba = buscando();
        dejarDeBuscar();
        if (!estaba || rtl == null) return;
        MisRadios.fm(fm);
        rtl.ancha(cascada.panel.anchoHz() > CascadaRtl.Anchas.DESDE);
        long f = antesDeBuscar;
        if (deFm(f) == null && !fm.isEmpty()) { MisRadios.EnFm mejor = fm.get(0); for (MisRadios.EnFm e : fm) if (e.db > mejor.db) mejor = e; f = mejor.hz; }      // donde estaba no hay nada: la que mejor llega
        oirFm(f, nombreFm(f));
    }
    /** Cada 100 ms mientras busca. */
    private void seguirBuscando() {
        BuscaFm b = busca;
        if (b.pasar) { hz = b.parada; rtl.baja(hz); cascada.centro(hz); b.seguir(); }
        if (b.cambios() != cambiosFm) { cambiosFm = b.cambios(); apuntarFm(b); }
        if (!b.acabada) return;
        int n = fm.size(), con = 0;
        for (MisRadios.EnFm e : fm) if (!e.nombre.isEmpty()) con++;
        pararBusqueda();
        decir(n == 0 ? "No llega ninguna emisora de FM: mira la antena" : (n == 1 ? "Se oye una emisora de FM" : "Se oyen " + n + " emisoras de FM") + (con == n ? "" : con == 0 ? ", sin nombre: puedes ponérselo tú" : ", " + con + " con su nombre. A las demás puedes ponérselo tú"), n == 0 ? NARANJA : VERDE);
    }
    /** Lo que va encontrando pasa a la lista. Se quitan las de antes que ya no están, menos las que tienen el nombre puesto por él. */
    private void apuntarFm(BuscaFm b) {
        Map<Long, BuscaFm.Emisora> hay = new TreeMap<>();
        for (BuscaFm.Emisora e : b.emisoras()) hay.put(e.hz(), e);
        fm.removeIf(e -> e.hz <= b.mirado() && !e.mio && !hay.containsKey(e.hz));
        for (BuscaFm.Emisora e : hay.values()) {
            MisRadios.EnFm x = deFm(e.hz());
            if (x == null) { x = new MisRadios.EnFm(e.hz(), e.db(), ""); fm.add(x); }
            x.db = e.db();
            if (e.pi() != 0 && e.pi() != x.pi) { if (x.pi != 0 && !x.mio) x.nombre = ""; x.pi = e.pi(); }      // ahí hay otra
            if (!x.mio && !e.nombre().isEmpty()) x.nombre = e.nombre();
        }
        fm.sort(Comparator.comparingLong(e -> e.hz));
        mFm.fireTableDataChanged();
    }
    private MisRadios.EnFm deFm(long f) { for (MisRadios.EnFm e : fm) if (e.hz == f) return e; return null; }
    /** Los números de las cadenas de España solo valen aquí. Sin locator puesto, se da por hecho. */
    private boolean enEspana() {
        double[] p = LibroGuardiaUI.gridALatLon(app.leerDatosOperador(LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual)[4]);
        return p == null || p[0] > 27 && p[0] < 44.5 && p[1] > -18.5 && p[1] < 5;
    }
    /** El nombre de la que suena, escrito por él. Vacío: vuelve a valer el que mande la emisora. */
    private void nombrarla() {
        if (!MisRadios.FM.equals(tipo) || buscando()) return;
        long f = hz;
        MisRadios.EnFm e = deFm(f);
        Object r = JOptionPane.showInputDialog(this, "Nombre de la emisora de " + mhz(f) + " MHz:", "Ponerle nombre", JOptionPane.PLAIN_MESSAGE, null, null, e != null && !e.nombre.isEmpty() ? e.nombre : nombre);
        if (r == null) return;
        String n = r.toString().replaceAll("\\s+", " ").trim();
        if (n.length() > 40) n = n.substring(0, 40).trim();
        if (e == null) { if (n.isEmpty()) return; e = new MisRadios.EnFm(f, 0, ""); fm.add(e); fm.sort(Comparator.comparingLong(x -> x.hz)); }
        e.nombre = n;
        e.mio = !n.isEmpty();
        MisRadios.fm(fm);
        mFm.fireTableDataChanged();
        for (int k = 0; k < mias.size(); k++) { MisRadios.Radio m = mias.get(k); if (e.mio && m.tipo().equals(MisRadios.FM) && m.hz() == f) { mias.set(k, new MisRadios.Radio(m.tipo(), m.donde(), n, m.iso())); MisRadios.mias(mias); mMias.fireTableRowsUpdated(k, k); } }
        if (hz == f && MisRadios.FM.equals(tipo)) nombre = n;
        decir(e.mio ? "Guardado: " + mhz(f) + " MHz es " + n : "Vuelve a valer el nombre que mande la emisora", VERDE);
        latido();
    }

    // ------------------------------------------------------------------ onda corta: filtrar
    private void idiomas() {
        String era = idioma.getItemCount() == 0 ? LibroGuardiaUI.ConfigApp.get(C_IDIOMA, "Todos los idiomas") : String.valueOf(idioma.getSelectedItem());
        Set<String> s = new TreeSet<>(java.text.Collator.getInstance(Locale.of("es")));
        for (OndaCorta.Emision e : OndaCorta.lista()) if (OndaCorta.deRadio(e)) for (String i : e.enQue().split(", ")) if (!i.isBlank()) s.add(i);
        poniendo = true;
        idioma.removeAllItems();
        idioma.addItem("Todos los idiomas");
        for (String i : new String[]{"Español", "Inglés", "Francés", "Portugués", "Italiano", "Alemán"}) if (s.remove(i)) idioma.addItem(i);
        for (String i : s) idioma.addItem(i);
        idioma.setSelectedItem(era);
        if (idioma.getSelectedIndex() < 0) idioma.setSelectedIndex(0);
        idioma.setMaximumRowCount(16);
        poniendo = false;
    }
    private void filtrarOc() {
        filtradoMs = System.currentTimeMillis();
        ZonedDateTime ya = ZonedDateTime.now(ZoneOffset.UTC);
        String i = idioma.getSelectedIndex() <= 0 ? "" : String.valueOf(idioma.getSelectedItem()), b = llano(buscaOc.getText().trim()), num = b.replaceAll("[.,]", "");
        OndaCorta.Banda ba = banda.getSelectedIndex() <= 0 ? null : OndaCorta.BANDAS.get(banda.getSelectedIndex() - 1);
        List<OndaCorta.Emision> l = new ArrayList<>();
        for (OndaCorta.Emision e : OndaCorta.lista()) {
            if (!OndaCorta.deRadio(e) || ahora.isSelected() && OndaCorta.emite(e, ya) != OndaCorta.SI || cerca.isSelected() && OndaCorta.cerca(e) < 2) continue;
            if (!i.isEmpty() && !Arrays.asList(e.enQue().split(", ")).contains(i) || ba != null && (e.khz() < ba.de() || e.khz() > ba.a())) continue;
            if (!b.isEmpty() && !llano(e.nombre()).contains(b) && !llano(e.pais()).contains(b) && !(num.matches("\\d{2,5}") && String.valueOf((long) e.khz()).startsWith(num))) continue;
            l.add(e);
        }
        l.sort(Comparator.comparingDouble(OndaCorta.Emision::khz).thenComparingInt(OndaCorta.Emision::de));
        if (l.equals(enOc)) { notasOc(); return; }
        int sel = tOc.getSelectedRow();
        OndaCorta.Emision era = sel >= 0 && sel < enOc.size() ? enOc.get(sel) : null;
        enOc.clear();
        enOc.addAll(l);
        mOc.fireTableDataChanged();
        if (era != null && enOc.contains(era)) tOc.setRowSelectionInterval(enOc.indexOf(era), enOc.indexOf(era));
        notasOc();
    }
    /** Para buscar igual con tildes que sin ellas. */
    private static String llano(String s) { return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT); }
    private static String cuantas(int n) { return n + (n == 1 ? " emisora" : " emisoras"); }
    private void notasOc() {
        String e = OndaCorta.estado();
        long d = OndaCorta.deCuando();
        notaOc.setText(!e.isEmpty() ? e : enOc.isEmpty() ? OndaCorta.lista().isEmpty() ? "" : "Ninguna con esos filtros" : cuantas(enOc.size()) + " · lista EiBi, bajada el " + java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy").format(Instant.ofEpochMilli(d).atZone(ZoneId.systemDefault())));
        notaOc.setForeground(e.startsWith("No se") ? NARANJA : EstiloB26.NOTA);
    }
    /** En la hora que tenga puesta la ventana principal. */
    private String horario(OndaCorta.Emision e) {
        int corre = app.horaLocal() ? ZonedDateTime.now().getOffset().getTotalSeconds() / 60 : 0;
        if (e.de() == 0 && e.a() == 1440) return "todo el día";
        int d = Math.floorMod(e.de() + corre, 1440), a = Math.floorMod(e.a() + corre, 1440);
        return String.format("%02d:%02d a %02d:%02d", d / 60, d % 60, a / 60, a % 60);
    }

    // ------------------------------------------------------------------ por internet: buscar
    private void buscarNet() {
        int vez = ++vezNet;
        String n = buscaNet.getText().trim(), i = isoElegido(), e = ESTILOS[Math.max(0, estilo.getSelectedIndex())][1];
        notaNet.setText("Buscando…");
        notaNet.setForeground(EstiloB26.NOTA);
        Thread t = new Thread(() -> {
            List<RadioInternet.Estacion> l = null;
            String mal = "";
            try { l = RadioInternet.buscar(n, i, e); } catch (Exception x) { mal = OndaCorta.porque(x); System.err.println("[Radio] directorio: " + x); }
            List<RadioInternet.Estacion> r = l;
            String m = mal;
            SwingUtilities.invokeLater(() -> {
                if (vez != vezNet) return;
                if (r == null) { notaNet.setText("No se ha podido buscar (" + m + ")"); notaNet.setForeground(NARANJA); return; }
                encontradas = r;
                filtrarNet();
            });
        }, "RadioBuscar");
        t.setDaemon(true);
        t.start();
    }
    private void filtrarNet() {
        List<RadioInternet.Estacion> l = new ArrayList<>();
        int no = 0;
        for (RadioInternet.Estacion e : encontradas) if (e.seToca()) l.add(e); else { no++; if (todas.isSelected()) l.add(e); }
        enNet = l;
        mNet.fireTableDataChanged();
        notaNet.setForeground(EstiloB26.NOTA);
        notaNet.setText(encontradas.isEmpty() ? "No hay ninguna con eso" : cuantas(l.size()) + (no > 0 && !todas.isSelected() ? " · y " + no + " que se oyen en el navegador" : ""));
    }

    // ------------------------------------------------------------------ cada décima de segundo
    private long dichoMs = 0;
    private boolean eraFallo = false;      // lo que se lee abajo era un fallo: al arreglarse, se quita
    private void decir(String t, Color c) { estado.setText(t); estado.setToolTipText(t); estado.setForeground(c); dichoMs = System.currentTimeMillis(); }

    private void latido() {
        if (!isDisplayable() && isVisible()) return;
        if (rtl != null && !rtl.activa()) { rtl = null; cascada.de(null); }
        if (buscando()) { if (rtl == null) dejarDeBuscar(); else seguirBuscando(); }
        boolean s = sonando(), esFm = MisRadios.FM.equals(tipo), esOc = MisRadios.OC.equals(tipo), esNet = MisRadios.NET.equals(tipo), b = buscando();
        RadioInternet net = RadioInternet.actual();
        if (esNet && net == null && fallo.isEmpty() || esNet && net != null && !net.activa() && net.fin() != null) { if (net != null) fallo = net.fin(); }
        String letras = "", det = "";
        if (esFm && !b && rtl != null && rtl.audio != null && rtl.alDia()) {      // el nombre que manda ella, si él no le ha puesto otro
            int pi = rtl.audio.rds.pi(), k = fm.indexOf(deFm(hz));
            MisRadios.EnFm e = k < 0 ? null : fm.get(k);
            String suyo = BuscaFm.cadena(pi);
            if (suyo.isEmpty()) suyo = rtl.audio.rds.nombre();
            if (e != null && e.mio) nombre = e.nombre;
            else if (!suyo.isEmpty() && !suyo.equals(nombre)) nombre = suyo;
            if (e != null && !e.mio && !suyo.isEmpty() && !e.nombre.equals(suyo)) { e.nombre = suyo; e.pi = pi; mFm.fireTableRowsUpdated(k, k); MisRadios.fm(fm); }
        }
        String num = "—", uni = " ", tit = nombre;
        double db = rtl == null ? 0 : esFm ? senalFm() : rtl.senal();
        if (esFm) {
            num = mhz(hz);
            uni = "MHz · FM";
            if (b) tit = "Buscando…";
            else if (tit.isEmpty()) tit = rtl != null && rtl.audio.rds.pi() != 0 && rtl.audio.rds.lleva() < 40 ? "Leyendo su nombre…" : "Sin nombre";
            if (rtl != null && !b) { letras = rtl.audio.rds.texto(); det = Rds.clase(rtl.audio.rds.tipo()); }
        } else if (esOc) {
            num = khz(hz);
            uni = "kHz · " + (hz < 1_620_000 ? "onda media" : "onda corta" + metros(hz));
            List<OndaCorta.Emision> l = OndaCorta.en(hz, ZonedDateTime.now());
            if (tit.isEmpty()) tit = l.isEmpty() ? "No está en la lista" : l.get(0).nombre();
            StringJoiner j = new StringJoiner("\n");
            for (OndaCorta.Emision e : l) { if (j.length() > 120) break; j.add((e.nombre().equals(tit) ? "" : "O " + e.nombre() + ": ") + e.enQue() + (e.aDonde().isEmpty() ? "" : ", hacia " + e.aDonde()) + (OndaCorta.emite(e, ZonedDateTime.now()) == OndaCorta.A_RATOS ? " (a ratos)" : "")); }
            letras = j.toString();
        } else if (esNet) {
            num = "";
            uni = "Por internet" + (iso.isEmpty() ? "" : " · " + OndaCorta.pais(iso));
            if (net != null && net.activa()) letras = net.estado().isEmpty() ? net.suena() : net.estado();
        }
        if (rtl != null && db > 5 && !b) det += (det.isEmpty() ? "" : " · ") + "señal " + Math.round(db) + " dB";
        poner(numero, num);
        poner(unidad, uni);
        poner(titulo, tit.isEmpty() ? " " : tit);
        titulo.setToolTipText(tit);
        poner(detalle, det.isEmpty() ? " " : det);
        if (!texto.getText().equals(letras)) texto.setText(letras);
        oir.setText(s ? "PARAR" : "OÍR");
        if (s) { oir.setBackground(new Color(170, 60, 50)); oir.setForeground(Color.WHITE); } else EstiloB26.principal(oir);
        menos.setEnabled((esFm || esOc) && !b);
        mas.setEnabled(menos.isEnabled());
        guardarla.setEnabled(!tipo.isEmpty() && !b);
        volumen.setEnabled(!conEmisora);
        // la fila de FM
        buscarFm.setText(b ? "PARAR DE BUSCAR" : "BUSCAR EMISORAS");
        nombrar.setEnabled(esFm && !b);
        poner(notaFm, busca != null ? busca.estado() : fm.isEmpty() ? "Pulsa para encontrar las que llegan a tu antena" : cuantas(fm.size()));
        // la cascada
        if (rtl != null) {
            cascada.centro(hz);
            if (!rtl.texto().isEmpty()) cascada.panel.setAviso(rtl.texto());
            cascada.panel.setPie("RTL-SDR · " + cascada.panel.mitad() + (rtl.audio.sinAltavoces() ? " · no se pueden abrir los altavoces: elige otros en «RTL-SDR…»" : ""));
            if (System.currentTimeMillis() - marcadoMs > 1000) marcar();
        } else {
            if (!cascada.panel.marcas.isEmpty()) cascada.marcas(List.of());
            cascada.panel.setPie("");
            cascada.panel.setAviso(!fallo.isEmpty() && !esNet ? "Sin cascada" : conEmisora ? "La cascada de la emisora se ve en la ventana principal" : esNet ? "Por internet no hay cascada" : "Pulsa OÍR para ver la cascada");
        }
        boolean malRtl = rtl == null && !fallo.isEmpty() && (esFm || esOc && con.getSelectedIndex() == 0);
        otraVez.setVisible(malRtl);
        ajustes.setVisible(!esNet);
        poner(dialUnidad, pestanas.getSelectedIndex() == P_OC || pestanas.getSelectedIndex() != P_FM && esOc ? "kHz" : "MHz");
        if (!fallo.isEmpty()) { decir(fallo, NARANJA); eraFallo = true; }
        else if (eraFallo && NARANJA.equals(estado.getForeground()) || System.currentTimeMillis() - dichoMs > 6000) { poner(estado, " "); eraFallo = false; }
        if (pestanas.getSelectedIndex() == P_OC && System.currentTimeMillis() - filtradoMs > 30_000) filtrarOc();      // van empezando y acabando
        String q = tipo + hz + url + nombre;
        if (!q.equals(pintado)) { pintado = q; for (JTable t : new JTable[]{tFm, tOc, tNet, tMias}) t.repaint(); }
    }
    private String pintado = "";
    private static void poner(JLabel l, String t) { if (!t.equals(l.getText())) l.setText(t); }
    private static String metros(long hz) { for (OndaCorta.Banda b : OndaCorta.BANDAS) if (hz / 1000 >= b.de() && hz / 1000 <= b.a()) return " de " + b.nombre(); return ""; }
    /** Lo que sobresale la emisora de FM: se mira en la propia cascada. */
    private double senalFm() { for (MisRadios.EnFm e : fm) if (e.hz == hz) return e.db; return 0; }
    private long marcadoMs = 0;
    private void marcar() {
        marcadoMs = System.currentTimeMillis();
        List<Object[]> m = new ArrayList<>();
        double lado = cascada.panel.anchoHz() / 2 + Math.abs(cascada.panel.vista());
        if (MisRadios.FM.equals(tipo)) { for (MisRadios.EnFm e : fm) if (Math.abs(e.hz - hz) < lado) m.add(new Object[]{e.hz, e.nombre.isEmpty() ? mhz(e.hz) : e.nombre}); }
        else if (MisRadios.OC.equals(tipo)) {
            ZonedDateTime ya = ZonedDateTime.now(ZoneOffset.UTC);
            TreeMap<Long, OndaCorta.Emision> t = new TreeMap<>();
            for (OndaCorta.Emision e : OndaCorta.lista()) {
                long f = Math.round(e.khz() * 1000);
                if (Math.abs(f - hz) >= lado || !OndaCorta.deRadio(e) || OndaCorta.cerca(e) < 1 || OndaCorta.emite(e, ya) != OndaCorta.SI) continue;
                t.merge(f, e, (a, b) -> OndaCorta.cerca(b) > OndaCorta.cerca(a) ? b : a);
            }
            t.forEach((f, e) -> m.add(new Object[]{f, e.nombre()}));
        }
        cascada.marcas(m);
    }

    private void cerrar() {
        reloj.stop();
        dejarDeBuscar();
        dejarLoDemas("");
        cascada.cerrar();
        abierta = null;
        dispose();
    }

}
