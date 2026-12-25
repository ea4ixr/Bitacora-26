// 2.49: «Exportar contactos»: por días y marcando los que se quieran (pedido por Javier, 25-dic-2026).
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.*;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.sql.*;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import java.util.List;
import java.util.function.IntPredicate;

/**
 * A la izquierda, los días; a la derecha, los contactos de esos días, cada uno con su casilla. Al archivo van los que tengan marca.
 * Al elegir un día, sus contactos salen marcados; luego se le quita la marca al que no se quiera.
 * Al abrirse está todo marcado: pulsar «Exportar» sin tocar nada saca lo mismo que antes (el log entero del operador o la actividad entera).
 * Las fechas se ven como en el LOG (UTC o LOCAL); en el archivo van siempre en UTC. Aquí no se cambia ningún contacto.
 */
final class VentanaExportar extends JDialog {
    private static final String[] SEMANA = {"lun", "mar", "mié", "jue", "vie", "sáb", "dom"};
    static final String[] CUALES = {"Todos los días", "Hoy", "Ayer", "Últimos 7 días", "Este mes", "Este año", "Entre dos fechas", "Los que yo marque"};
    private static final int ENTRE = 6, A_MANO = 7;
    private static final String TODOS = "Todos";
    private static final Color APAGADO = new Color(118, 130, 150), FILA = new Color(34, 48, 74);

    private static final class Qso {
        int id;
        LocalDate dia;      // el que se ve (UTC o LOCAL); null si la fecha no se entiende
        String fecha, hora, indicativo, banda, modo, nombre, qth, operador, orden, buscar;
        boolean va = true;
    }

    private final LibroGuardiaUI app;
    private final String donde;
    private final List<Object> parametros;
    private final boolean varios, local;            // varios: puede haber contactos de más de un operador (actividad o radioclub)
    private final List<Qso> todos = new ArrayList<>(), vista = new ArrayList<>();
    private final Map<LocalDate, Integer> porDia = new LinkedHashMap<>();      // los días que hay, el último primero
    private final List<LocalDate> filasDia = new ArrayList<>();
    private final Set<LocalDate> dias = new HashSet<>();                       // los que tienen marca
    private final Set<String> bandasQuitadas = new HashSet<>();
    private final List<String> bandas = new ArrayList<>();

    private final JComboBox<String> cbOperador = new JComboBox<>(), cbDias = new JComboBox<>(CUALES);
    private final Varias btnBandas = new Varias();
    private final JTextField buscar = new JTextField(12), desde = new JTextField(6), hasta = new JTextField(6);
    private final JPanel entre = new JPanel(new GridBagLayout());
    private final JLabel dice = new JLabel(" "), nada = new JLabel(" ", SwingConstants.CENTER);
    private final JButton exportar = new JButton("Exportar…");
    private final JTable tDias, tQsos;
    private final AbstractTableModel mDias, mQsos;
    private final CardLayout cartas = new CardLayout();
    private final JPanel hueco = new JPanel(cartas);
    private boolean solo;                            // se está cambiando desde el programa, no a mano

    /**
     * @param que        lo que se está viendo («LOG Principal», una actividad…), para el título
     * @param donde      condición de la base de datos de lo que se está viendo, con sus parametros
     * @param varios     true en las actividades y en el LOG Radioclub: de entrada, los contactos de todos los operadores
     * @param soloEstos  los contactos elegidos en la tabla con el botón derecho (null = todos)
     */
    static void abrir(LibroGuardiaUI app, String que, String donde, List<Object> parametros, boolean varios, Set<Integer> soloEstos) {
        VentanaExportar v = new VentanaExportar(app, que, donde, parametros, varios, soloEstos);
        v.setVisible(true);
    }

    private VentanaExportar(LibroGuardiaUI app, String que, String donde, List<Object> parametros, boolean varios, Set<Integer> soloEstos) {
        super(app, "Exportar contactos · " + que, true);
        this.app = app;
        this.donde = donde;
        this.parametros = parametros;
        this.varios = varios;
        local = app.horaLocal();
        try { leer(soloEstos); }
        catch (Exception ex) { JOptionPane.showMessageDialog(app, "No se pueden leer los contactos: " + ex.getMessage(), "Exportar contactos", JOptionPane.ERROR_MESSAGE); }

        // ---- arriba: operador, bandas y buscar
        if (varios) {
            cbOperador.addItem(TODOS);
            Set<String> hay = new TreeSet<>();
            for (Qso q : todos) if (!q.operador.isEmpty()) hay.add(q.operador);
            hay.forEach(cbOperador::addItem);
        } else {
            List<String> ops = app.obtenerListaOperadores();
            String yo = app.operadorActual;
            if (yo != null && !yo.isEmpty() && !ops.contains(yo)) ops.add(0, yo);
            ops.forEach(cbOperador::addItem);
            if (yo != null && !yo.isEmpty()) cbOperador.setSelectedItem(yo);
        }
        Set<String> hayBandas = new HashSet<>();
        for (Qso q : todos) hayBandas.add(q.banda.toUpperCase(Locale.ROOT));
        for (String b : LibroGuardiaUI.BANDAS) if (hayBandas.remove(b.toUpperCase(Locale.ROOT)) && !b.isEmpty()) bandas.add(b);
        for (String b : new TreeSet<>(hayBandas)) if (!b.isEmpty()) bandas.add(b);
        btnBandas.setText("Todas");
        btnBandas.setToolTipText("Se pueden marcar varias");
        btnBandas.addActionListener(e -> abrirBandas());
        EstiloB26.desplegable(cbOperador);
        EstiloB26.desplegable(cbDias);
        for (JTextField x : new JTextField[]{buscar, desde, hasta}) EstiloB26.campo(x);
        btnBandas.setPreferredSize(new Dimension(134, cbOperador.getPreferredSize().height));
        cbOperador.setPreferredSize(new Dimension(Math.max(120, cbOperador.getPreferredSize().width), cbOperador.getPreferredSize().height));
        buscar.setToolTipText("Por indicativo, nombre, QTH o modo. Solo cambia lo que se ve en la lista: las marcas se quedan como estén");

        JPanel arriba = new JPanel(new GridBagLayout());
        arriba.setOpaque(false);
        GridBagConstraints g = new GridBagConstraints();
        g.gridy = 0;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(0, 0, 0, 7);
        arriba.add(new JLabel("Operador"), g);
        g.insets = new Insets(0, 0, 0, 18);
        arriba.add(cbOperador, g);
        g.insets = new Insets(0, 0, 0, 7);
        arriba.add(new JLabel("Bandas"), g);
        g.insets = new Insets(0, 0, 0, 18);
        arriba.add(btnBandas, g);
        g.insets = new Insets(0, 0, 0, 7);
        arriba.add(new JLabel("Buscar"), g);
        g.insets = new Insets(0, 0, 0, 0);
        g.weightx = 1;
        arriba.add(buscar, g);

        // ---- izquierda: los días
        mDias = new AbstractTableModel() {
            @Override public int getRowCount() { return filasDia.size(); }
            @Override public int getColumnCount() { return 3; }
            @Override public String getColumnName(int c) { return c == 0 ? "" : c == 1 ? "Día" : "Contactos"; }
            @Override public Object getValueAt(int f, int c) { LocalDate d = filasDia.get(f); return c == 0 ? (Object) dias.contains(d) : c == 1 ? nombreDia(d) : porDia.get(d); }
        };
        tDias = new JTable(mDias);
        columnas(tDias, 34, 118, 74);
        pintar(tDias, f -> dias.contains(filasDia.get(f)), 2);
        marcable(tDias, f -> dias.contains(filasDia.get(f)), (f, si) -> { LocalDate d = filasDia.get(f); if (!si) dias.remove(d); else if (dias.add(d)) marcarLosDe(Set.of(d == null ? LocalDate.MIN : d)); }, () -> { aMano(); verContactos(); });
        entre.setOpaque(false);
        for (JTextField t : new JTextField[]{desde, hasta}) {
            ((javax.swing.text.AbstractDocument) t.getDocument()).setDocumentFilter(new FiltroFecha());
            t.setToolTipText("Solo los números: 25122026 es el 25/12/2026");
            alEscribir(t, () -> { if (cbDias.getSelectedIndex() == ENTRE) elegirDias(true); });
        }
        GridBagConstraints ge = new GridBagConstraints();
        ge.gridy = 0;
        ge.insets = new Insets(0, 0, 0, 6);
        entre.add(new JLabel("Del"), ge);
        ge.weightx = 1;
        ge.fill = GridBagConstraints.HORIZONTAL;
        entre.add(desde, ge);
        ge.weightx = 0;
        entre.add(new JLabel("al"), ge);
        ge.weightx = 1;
        ge.insets = new Insets(0, 0, 0, 0);
        entre.add(hasta, ge);
        entre.setVisible(false);
        JPanel cab = new JPanel(new BorderLayout(0, 8));
        cab.setOpaque(false);
        cab.add(cbDias, BorderLayout.NORTH);
        cab.add(entre, BorderLayout.CENTER);
        JPanel izq = new JPanel(new BorderLayout(0, 8));
        izq.setOpaque(false);
        izq.setBorder(new EstiloB26.Recuadro("1 · Los días"));
        izq.add(cab, BorderLayout.NORTH);
        izq.add(lista(tDias), BorderLayout.CENTER);
        izq.add(dosBotones("Marca todos los días", e -> cbDias.setSelectedIndex(0), "Quita la marca a todos, para marcar solo los días que quieras", e -> { cbDias.setSelectedIndex(A_MANO); elegirDias(true); }), BorderLayout.SOUTH);
        izq.setPreferredSize(new Dimension(272, 420));

        // ---- derecha: los contactos de esos días
        String hora = local ? "Hora local" : "Hora UTC";
        String[] nombres = varios ? new String[]{"", "Fecha", hora, "Indicativo", "Banda", "Modo", "Nombre", "QTH", "Operador"} : new String[]{"", "Fecha", hora, "Indicativo", "Banda", "Modo", "Nombre", "QTH"};
        mQsos = new AbstractTableModel() {
            @Override public int getRowCount() { return vista.size(); }
            @Override public int getColumnCount() { return nombres.length; }
            @Override public String getColumnName(int c) { return nombres[c]; }
            @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : String.class; }
            @Override public Object getValueAt(int f, int c) {
                Qso q = vista.get(f);
                return switch (c) { case 0 -> q.va; case 1 -> q.fecha; case 2 -> q.hora; case 3 -> q.indicativo; case 4 -> q.banda; case 5 -> q.modo; case 6 -> q.nombre; case 7 -> q.qth; default -> q.operador; };
            }
        };
        tQsos = new JTable(mQsos);
        columnas(tQsos, 34, 88, 78, 104, 56, 62, 150, 150, 96);
        TableRowSorter<TableModel> orden = new TableRowSorter<>(mQsos) {      // la fecha se ordena por año, mes, día y hora; y la primera vez, de la última a la primera
            @Override public void toggleSortOrder(int c) {
                List<? extends SortKey> k = getSortKeys();
                if (c == 1 && (k.isEmpty() || k.get(0).getColumn() != 1)) setSortKeys(List.of(new SortKey(1, SortOrder.DESCENDING))); else super.toggleSortOrder(c);
            }
        };
        orden.setComparator(1, Comparator.comparing((String f) -> f.length() == 10 ? f.substring(6) + f.substring(3, 5) + f.substring(0, 2) : f));
        orden.setMaxSortKeys(2);
        tQsos.setRowSorter(orden);      // sin pinchar en ninguna cabecera salen como en «vista»: el último contacto, arriba
        pintar(tQsos, f -> vista.get(f).va, 99);
        marcable(tQsos, f -> vista.get(f).va, (f, si) -> vista.get(f).va = si, this::cuenta);
        nada.setForeground(EstiloB26.NOTA);
        hueco.setOpaque(false);
        hueco.add(lista(tQsos), "lista");
        hueco.add(nada, "nada");
        JPanel der = new JPanel(new BorderLayout(0, 8));
        der.setOpaque(false);
        der.setBorder(new EstiloB26.Recuadro("2 · Los contactos de esos días"));
        der.add(hueco, BorderLayout.CENTER);
        der.add(dosBotones("Marca todos los que se ven en la lista", e -> todosLosQueSeVen(true), "Quita la marca a todos los que se ven en la lista, para marcar solo los que quieras", e -> todosLosQueSeVen(false)), BorderLayout.SOUTH);

        // ---- abajo
        dice.setFont(new Font("Arial", Font.BOLD, 13));
        JButton cancelar = new JButton("Cancelar");
        cancelar.addActionListener(e -> dispose());
        exportar.putClientProperty(EstiloB26.PRINCIPAL, Boolean.TRUE);
        exportar.addActionListener(e -> exportar());
        JPanel bs = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        bs.setOpaque(false);
        bs.add(cancelar);
        bs.add(exportar);
        JPanel abajo = new JPanel(new BorderLayout(10, 0));
        abajo.setOpaque(false);
        abajo.add(dice, BorderLayout.CENTER);
        abajo.add(bs, BorderLayout.EAST);

        JPanel medio = new JPanel(new BorderLayout(10, 0));
        medio.setOpaque(false);
        medio.add(izq, BorderLayout.WEST);
        medio.add(der, BorderLayout.CENTER);
        JPanel todo = new JPanel(new BorderLayout(0, 10));
        todo.setBackground(EstiloB26.FONDO);
        todo.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        todo.add(arriba, BorderLayout.NORTH);
        todo.add(medio, BorderLayout.CENTER);
        todo.add(abajo, BorderLayout.SOUTH);
        setContentPane(todo);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        cbOperador.addActionListener(e -> recontar());
        cbDias.addActionListener(e -> { if (!solo) elegirDias(true); });
        cbDias.setMaximumRowCount(CUALES.length);
        alEscribir(buscar, this::verContactos);
        recontar();
        LocalDate primero = null, ultimo = null;
        for (LocalDate d : filasDia) if (d != null) { if (ultimo == null) ultimo = d; primero = d; }
        solo = true;
        if (primero != null) { desde.setText(primero.format(LibroGuardiaUI.FMT_FECHA_UI)); hasta.setText(ultimo.format(LibroGuardiaUI.FMT_FECHA_UI)); }
        solo = false;

        Rectangle pantalla = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        todo.setPreferredSize(new Dimension(Math.min(varios ? 1080 : 1000, pantalla.width - 40), Math.min(620, pantalla.height - 130)));
        pack();
        setMinimumSize(new Dimension(Math.min(820, pantalla.width - 40), 420));
        setLocationRelativeTo(app);
    }

    private static JPanel dosBotones(String ayudaTodos, ActionListener si, String ayudaNinguno, ActionListener no) {
        JButton todos = new JButton("Todos"), ninguno = new JButton("Ninguno");
        todos.setToolTipText(ayudaTodos);
        ninguno.setToolTipText(ayudaNinguno);
        todos.addActionListener(si);
        ninguno.addActionListener(no);
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        p.setOpaque(false);
        p.add(todos);
        p.add(ninguno);
        return p;
    }

    // ------------------------------------------------------------------ los contactos
    private void leer(Set<Integer> soloEstos) throws Exception {
        try (Connection c = LibroGuardiaUI.DatabaseManager.conectar(); PreparedStatement ps = c.prepareStatement(
                "SELECT id, fecha, hora, indicativo, banda, modo, nombre, qth, operador FROM qsos WHERE " + donde
                        + " ORDER BY substr(fecha, 7, 4) DESC, substr(fecha, 4, 2) DESC, substr(fecha, 1, 2) DESC, hora DESC, id DESC")) {
            LibroGuardiaUI.ponerParametros(ps, parametros);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Qso q = new Qso();
                    q.id = rs.getInt(1);
                    if (soloEstos != null && !soloEstos.contains(q.id)) continue;
                    String[] fh = {txt(rs.getString(2)), txt(rs.getString(3))};
                    if (local) fh = app.convertirFechaHora(fh[0], fh[1], true);
                    q.fecha = fh[0];
                    q.hora = fh[1];
                    try { q.dia = LocalDate.parse(q.fecha, LibroGuardiaUI.FMT_FECHA_UI); } catch (Exception e) { q.dia = null; }
                    q.indicativo = txt(rs.getString(4));
                    q.banda = txt(rs.getString(5));
                    q.modo = txt(rs.getString(6));
                    q.nombre = txt(rs.getString(7));
                    q.qth = txt(rs.getString(8));
                    q.operador = txt(rs.getString(9));
                    q.buscar = limpio(q.indicativo + " " + q.nombre + " " + q.qth + " " + q.modo);
                    todos.add(q);
                }
            }
        }
    }

    private static String txt(String t) { return t == null ? "" : t; }
    private static String limpio(String t) { return LibroGuardiaUI.sinAcentos(t.toUpperCase(Locale.ROOT)); }

    /** Los de ese operador y esas bandas, sin mirar los días. */
    private boolean cuenta(Qso q) {
        Object op = cbOperador.getSelectedItem();
        if (op != null && !(varios && TODOS.equals(op)) && !op.equals(q.operador)) return false;
        return bandasQuitadas.isEmpty() || !bandasQuitadas.contains(q.banda.toUpperCase(Locale.ROOT)) && !q.banda.isEmpty();
    }

    /** Ha cambiado el operador o las bandas: qué días hay y con cuántos contactos. */
    private void recontar() {
        porDia.clear();
        filasDia.clear();
        TreeMap<LocalDate, Integer> hay = new TreeMap<>(Comparator.reverseOrder());
        int sinFecha = 0;
        for (Qso q : todos) if (cuenta(q)) { if (q.dia == null) sinFecha++; else hay.merge(q.dia, 1, Integer::sum); }
        porDia.putAll(hay);
        if (sinFecha > 0) porDia.put(null, sinFecha);
        filasDia.addAll(porDia.keySet());
        mDias.fireTableDataChanged();
        if (cbDias.getSelectedIndex() == A_MANO) { dias.retainAll(porDia.keySet()); verContactos(); } else elegirDias(false);
    }

    /** Lo elegido en la lista de arriba: todos, hoy, este mes, entre dos fechas… Si lo ha elegido el usuario, los contactos de esos días salen marcados. */
    private void elegirDias(boolean marcar) {
        int k = cbDias.getSelectedIndex();
        if (entre.isVisible() != (k == ENTRE)) { entre.setVisible(k == ENTRE); entre.getParent().revalidate(); }
        LocalDate hoy = local ? LocalDate.now() : LocalDate.now(ZoneOffset.UTC), a = null, b = hoy;
        switch (k) {
            case 1 -> a = hoy;
            case 2 -> a = b = hoy.minusDays(1);
            case 3 -> a = hoy.minusDays(6);
            case 4 -> a = hoy.withDayOfMonth(1);
            case 5 -> a = hoy.withDayOfYear(1);
            case ENTRE -> {
                a = fecha(desde);
                b = fecha(hasta);
                if (a == null || b == null) return;      // a medio escribir
                if (a.isAfter(b)) { LocalDate x = a; a = b; b = x; }
            }
            default -> { }
        }
        dias.clear();
        if (k == 0) dias.addAll(porDia.keySet());
        else if (k != A_MANO) for (LocalDate d : porDia.keySet()) if (d != null && !d.isBefore(a) && !d.isAfter(b)) dias.add(d);
        if (marcar) { Set<LocalDate> x = new HashSet<>(); for (LocalDate d : dias) x.add(d == null ? LocalDate.MIN : d); marcarLosDe(x); }
        tDias.repaint();
        verContactos();
    }

    /** LocalDate.MIN: los que no tienen fecha. */
    private void marcarLosDe(Set<LocalDate> cuales) { for (Qso q : todos) if (cuales.contains(q.dia == null ? LocalDate.MIN : q.dia)) q.va = true; }

    /** Se ha tocado la casilla de un día: la lista de arriba lo dice. */
    private void aMano() {
        if (cbDias.getSelectedIndex() == A_MANO) return;
        solo = true;
        cbDias.setSelectedIndex(A_MANO);
        solo = false;
        if (entre.isVisible()) { entre.setVisible(false); entre.getParent().revalidate(); }
    }

    private void verContactos() {
        String t = limpio(buscar.getText().trim());
        vista.clear();
        int hay = 0;
        for (Qso q : todos) if (dias.contains(q.dia) && cuenta(q)) { hay++; if (t.isEmpty() || q.buscar.contains(t)) vista.add(q); }
        mQsos.fireTableDataChanged();
        nada.setText(!vista.isEmpty() ? " " : hay > 0 ? "Ninguno con «" + buscar.getText().trim() + "»" : porDia.isEmpty() ? "Aquí no hay contactos"
                : cbDias.getSelectedIndex() == A_MANO ? "Marca a la izquierda los días que quieras" : "No hay contactos de esos días");
        cartas.show(hueco, vista.isEmpty() ? "nada" : "lista");
        cuenta();
    }

    private List<Qso> losQueVan() {
        List<Qso> l = new ArrayList<>();
        for (Qso q : todos) if (q.va && dias.contains(q.dia) && cuenta(q)) l.add(q);
        return l;
    }

    private void cuenta() {
        List<Qso> van = losQueVan();
        Set<LocalDate> d = new HashSet<>();
        for (Qso q : van) d.add(q.dia);
        int n = van.size();
        dice.setText(n == 0 ? "No hay ninguno marcado" : String.format(Locale.GERMANY, "%,d", n) + (n == 1 ? " contacto" : " contactos") + (d.size() == 1 ? " de 1 día" : " de " + d.size() + " días") + (local ? " · en el archivo, la hora va en UTC" : ""));
        dice.setForeground(n == 0 ? new Color(255, 170, 90) : EstiloB26.TEXTO);
        exportar.setText(n == 0 ? "Exportar…" : n == 1 ? "Exportar 1 contacto…" : "Exportar " + String.format(Locale.GERMANY, "%,d", n) + " contactos…");
        exportar.setEnabled(n > 0);
    }

    private void todosLosQueSeVen(boolean si) {
        for (Qso q : vista) q.va = si;
        tQsos.repaint();
        cuenta();
    }

    // ------------------------------------------------------------------ las bandas, con su casilla
    private void abrirBandas() {
        JPopupMenu m = new JPopupMenu();
        JPanel p = new JPanel(new GridLayout(0, bandas.size() > 8 ? 2 : 1, 14, 2));
        p.setBackground(EstiloB26.CAMPO);
        p.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 12));
        for (String b : bandas) {
            JCheckBox c = new JCheckBox(b, !bandasQuitadas.contains(b.toUpperCase(Locale.ROOT)));
            c.setOpaque(false);
            c.setFont(new Font("Arial", Font.BOLD, 13));
            c.addActionListener(e -> {
                if (c.isSelected()) bandasQuitadas.remove(b.toUpperCase(Locale.ROOT)); else bandasQuitadas.add(b.toUpperCase(Locale.ROOT));
                List<String> si = new ArrayList<>();
                for (String x : bandas) if (!bandasQuitadas.contains(x.toUpperCase(Locale.ROOT))) si.add(x);
                btnBandas.setText(si.size() == bandas.size() ? "Todas" : si.isEmpty() ? "Ninguna" : si.size() <= 3 ? String.join(", ", si) : si.size() + " bandas");
                btnBandas.setToolTipText(si.isEmpty() || si.size() == bandas.size() ? "Se pueden marcar varias" : String.join(", ", si));
                recontar();
            });
            p.add(c);
        }
        if (bandas.isEmpty()) p.add(new JLabel("No hay contactos"));
        m.setBorder(BorderFactory.createLineBorder(EstiloB26.LINEA));
        m.setLayout(new BorderLayout());
        m.add(p, BorderLayout.CENTER);
        m.show(btnBandas, 0, btnBandas.getHeight() + 2);
    }

    /** Un botón con el aspecto de las listas desplegables de la aplicación. */
    private static final class Varias extends JButton {
        Varias() {
            EstiloB26.noTocar(this);
            setContentAreaFilled(false);
            setFocusPainted(false);
            setHorizontalAlignment(LEFT);
            setForeground(EstiloB26.AMBAR);
            setBackground(EstiloB26.CAMPO);
            setBorder(BorderFactory.createCompoundBorder(EstiloB26.bordeCampo(), BorderFactory.createEmptyBorder(1, 1, 1, 22)));
        }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setColor(getBackground());
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(EstiloB26.NOTA);
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int cx = getWidth() - 16, cy = getHeight() / 2;
            g.drawPolyline(new int[]{cx - 4, cx, cx + 4}, new int[]{cy - 2, cy + 2, cy - 2}, 3);
            g.dispose();
            super.paintComponent(g0);
        }
    }

    // ------------------------------------------------------------------ las dos listas
    private static JScrollPane lista(JTable t) {
        JScrollPane sp = new JScrollPane(t, JScrollPane.VERTICAL_SCROLLBAR_ALWAYS, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        EstiloB26.marco(sp);
        sp.getVerticalScrollBar().setUnitIncrement(24);
        return sp;
    }

    private static void columnas(JTable t, int... anchos) {
        t.setFont(new Font("Arial", Font.PLAIN, 13));
        t.setRowHeight(25);
        t.setFillsViewportHeight(true);
        t.getTableHeader().setReorderingAllowed(false);
        t.setSelectionBackground(FILA);
        TableColumnModel m = t.getColumnModel();
        for (int i = 0; i < m.getColumnCount(); i++) {
            TableColumn c = m.getColumn(i);
            c.setPreferredWidth(anchos[i]);
            if (i == 0) { c.setMinWidth(anchos[0]); c.setMaxWidth(anchos[0]); }
        }
    }

    /** La casilla en la primera columna; lo que no lleva marca, apagado. */
    private static void pintar(JTable t, IntPredicate marcada, int aLaDerecha) {
        JCheckBox casilla = new JCheckBox();
        casilla.setHorizontalAlignment(SwingConstants.CENTER);
        casilla.setOpaque(true);
        DefaultTableCellRenderer texto = new DefaultTableCellRenderer();
        for (int i = 0; i < t.getColumnCount(); i++) {
            int col = i;
            t.getColumnModel().getColumn(i).setCellRenderer((tb, v, sel, foco, f, c) -> {
                boolean si = marcada.test(tb.convertRowIndexToModel(f));
                Component x;
                if (col == 0) { casilla.setSelected(si); x = casilla; }
                else {
                    x = texto.getTableCellRendererComponent(tb, v, false, false, f, c);
                    texto.setHorizontalAlignment(col == aLaDerecha ? SwingConstants.CENTER : SwingConstants.LEFT);
                    texto.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));
                    texto.setForeground(si ? EstiloB26.TEXTO : APAGADO);
                    texto.setToolTipText(col > 5 && v != null && !v.toString().isEmpty() ? v.toString() : null);
                }
                x.setBackground(sel ? FILA : EstiloB26.CAMPO);
                return x;
            });
        }
    }

    private interface Poner { void a(int fila, boolean si); }

    /** Pinchar en una fila la marca o le quita la marca; arrastrando, o con Mayúsculas, varias seguidas. Con el teclado, la barra espaciadora. */
    private static void marcable(JTable t, IntPredicate esta, Poner poner, Runnable despues) {
        MouseAdapter m = new MouseAdapter() {
            private int primera = -1, ultima = -1;
            private boolean valor;
            private void tramo(int a, int b) {
                for (int i = Math.min(a, b); i <= Math.max(a, b); i++) poner.a(t.convertRowIndexToModel(i), valor);
                t.repaint();
                despues.run();
            }
            @Override public void mousePressed(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                int f = t.rowAtPoint(e.getPoint());
                if (f < 0) return;
                if (e.isShiftDown() && primera >= 0 && primera < t.getRowCount()) tramo(primera, f);
                else { valor = !esta.test(t.convertRowIndexToModel(f)); primera = f; tramo(f, f); }
                ultima = f;
            }
            @Override public void mouseDragged(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e) || ultima < 0) return;
                int f = t.rowAtPoint(new Point(4, e.getY()));
                if (f < 0 || f == ultima) return;
                tramo(ultima, f);
                ultima = f;
            }
        };
        t.addMouseListener(m);
        t.addMouseMotionListener(m);
        t.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "marcar");
        t.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "marcar");
        t.getActionMap().put("marcar", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                int[] fs = t.getSelectedRows();
                if (fs.length == 0) return;
                boolean si = !esta.test(t.convertRowIndexToModel(fs[0]));
                for (int f : fs) poner.a(t.convertRowIndexToModel(f), si);
                t.repaint();
                despues.run();
            }
        });
    }

    private static String nombreDia(LocalDate d) { return d == null ? "Sin fecha" : SEMANA[d.getDayOfWeek().getValue() - 1] + " " + d.format(LibroGuardiaUI.FMT_FECHA_UI); }

    // ------------------------------------------------------------------ las dos fechas
    private static LocalDate fecha(JTextField t) {
        try { return t.getText().length() == 10 ? LocalDate.parse(t.getText(), LibroGuardiaUI.FMT_FECHA_UI) : null; } catch (Exception e) { return null; }
    }

    private static void alEscribir(JTextField t, Runnable r) {
        t.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { SwingUtilities.invokeLater(r); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { SwingUtilities.invokeLater(r); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { }
        });
    }

    /** Solo números; las barras se ponen solas. */
    private static final class FiltroFecha extends javax.swing.text.DocumentFilter {
        @Override public void insertString(FilterBypass fb, int o, String t, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException { replace(fb, o, 0, t, a); }
        @Override public void replace(FilterBypass fb, int o, int n, String t, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException {
            String antes = fb.getDocument().getText(0, fb.getDocument().getLength()), x = t == null ? "" : t.replaceAll("[^0-9/]", "");
            if (o + n < antes.length()) {      // en medio: tal cual, si cabe
                if (antes.length() - n + x.length() <= 10) fb.replace(o, n, x, a);
                return;
            }
            String r = antes.substring(0, o);
            for (char c : x.toCharArray()) {
                if (c != '/') { r += c; continue; }
                int b = r.lastIndexOf('/');
                if (r.length() - b - 1 == 1) r = r.substring(0, b + 1) + "0" + r.substring(b + 1);      // «1/» es «01/»
            }
            String d = r.replace("/", "");
            if (d.length() > 8) d = d.substring(0, 8);
            fb.replace(0, antes.length(), d.length() <= 2 ? d : d.length() <= 4 ? d.substring(0, 2) + "/" + d.substring(2) : d.substring(0, 2) + "/" + d.substring(2, 4) + "/" + d.substring(4), a);
        }
    }

    // ------------------------------------------------------------------ el archivo
    /** El nombre de siempre; si no van todos, con el día (o el primero y el último). */
    private String nombreArchivo(List<Qso> van) {
        String yo = (app.operadorActual == null ? "" : app.operadorActual).toLowerCase().replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
        String n = yo.isEmpty() ? "libro_guardia" : "libro_guardia_" + yo;
        int todosLosSuyos = 0;
        Object op = cbOperador.getSelectedItem();
        for (Qso q : todos) if (varios ? TODOS.equals(op) || q.operador.equals(op) : q.operador.equals(op)) todosLosSuyos++;
        if (van.size() < todosLosSuyos) {
            LocalDate a = null, b = null;
            for (Qso q : van) if (q.dia != null) { if (a == null || q.dia.isBefore(a)) a = q.dia; if (b == null || q.dia.isAfter(b)) b = q.dia; }
            if (a != null) n += "_" + a + (a.equals(b) ? "" : "_a_" + b);
        }
        return n + ".adi";
    }

    private void exportar() {
        List<Qso> van = losQueVan();
        if (van.isEmpty()) return;
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Exportar " + LibroGuardiaUI.NOMBRE_VISIBLE + " a ADIF");
        fc.setFileFilter(new FileNameExtensionFilter("Ficheros ADIF (*.adi)", "adi"));
        fc.setSelectedFile(new File(nombreArchivo(van)));
        while (true) {
            if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
            File f = fc.getSelectedFile();
            if (!f.getName().toLowerCase().endsWith(".adi")) f = new File(f.getAbsolutePath() + ".adi");
            if (f.exists()) {
                Object[] op = {"Sustituirlo", "Elegir otro nombre"};
                if (JOptionPane.showOptionDialog(this, "Ya hay un archivo que se llama así:\n" + f.getName(), "Exportar contactos", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, op, op[1]) != 0) continue;
            }
            Set<Integer> cuales = new HashSet<>();
            for (Qso q : van) cuales.add(q.id);
            try {
                int n = app.exportarQsosAdi(f, donde, parametros, cuales);
                JOptionPane.showMessageDialog(this, (n == 1 ? "Se ha exportado 1 contacto a:\n" : "Se han exportado " + String.format(Locale.GERMANY, "%,d", n) + " contactos a:\n") + f.getAbsolutePath(), "Exportar contactos", JOptionPane.INFORMATION_MESSAGE);
                dispose();
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Error al exportar el fichero ADIF: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
            }
            return;
        }
    }
}
