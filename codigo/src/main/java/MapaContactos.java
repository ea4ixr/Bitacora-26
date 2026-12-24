import javax.swing.*;
import javax.swing.table.TableModel;
import java.awt.*;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ventana «Mapa de mis contactos» (2.17): los contactos en un mapa grande, un punto de color por banda.
 * 2.48 (Javier): se abre con todos mis contactos y los de todas las actividades, y una casilla deja solo lo que hay elegido en
 * «Actividad» (una actividad, el LOG Radioclub, la lista BANDA CIUDADANA o lo que deja ver el filtro de la tabla). Y siempre dice qué se ve.
 * Como en la app del móvil: la posición sale del Grid; si no hay Grid, del QTH (buscado en OpenStreetMap
 * y guardado en geo_cache, así solo se busca una vez). No cambia nada de los contactos: solo los lee.
 */
class MapaContactos {

    /** Un contacto leído de la tabla. */
    private static final class Contacto {
        String indicativo = "", fecha = "", hora = "", banda = "", modo = "", nombre = "", qth = "", grid = "";
        boolean confirmado;
        boolean enTodos, enVista;      // 2.48: es de «todos mis contactos» · es de lo elegido en «Actividad»
        LocalDate dia;                 // null si la fecha no se entiende
        double[] pos;                  // {lat, lon} o null mientras no se sepa
        boolean buscado;               // ya se intentó buscar su QTH
        LibroGuardiaUI.MapaQso.PuntoMapa punto;
    }

    /** Colores por banda (fáciles de distinguir sobre el mapa). Las bandas que no están aquí van en gris. */
    static final LinkedHashMap<String, Color> COLORES = new LinkedHashMap<>();
    static {
        COLORES.put("160M", new Color(120, 20, 20));
        COLORES.put("80M", new Color(220, 30, 30));
        COLORES.put("60M", new Color(240, 100, 40));
        COLORES.put("40M", new Color(255, 150, 0));
        COLORES.put("30M", new Color(240, 210, 0));
        COLORES.put("20M", new Color(150, 220, 30));
        COLORES.put("17M", new Color(20, 170, 60));
        COLORES.put("15M", new Color(0, 190, 170));
        COLORES.put("12M", new Color(0, 210, 255));
        COLORES.put("10M", new Color(30, 120, 255));
        COLORES.put("6M", new Color(20, 40, 200));
        COLORES.put("4M", new Color(110, 60, 220));
        COLORES.put("2M", new Color(170, 60, 255));
        COLORES.put("70CM", new Color(255, 120, 220));
        COLORES.put("CB", new Color(255, 0, 140));
    }
    static final Color COLOR_OTRA = new Color(160, 160, 160);

    static Color colorBanda(String banda) {
        Color c = COLORES.get(banda == null ? "" : banda.trim().toUpperCase());
        return c == null ? COLOR_OTRA : c;
    }

    private static MapaContactos abierta;

    private final LibroGuardiaUI app;
    private final JFrame ventana;
    private final LibroGuardiaUI.MapaQso mapa = new LibroGuardiaUI.MapaQso();
    private final List<Contacto> todos;
    private final JComboBox<String> cbBanda = new JComboBox<>();
    private final JComboBox<String> cbPeriodo = new JComboBox<>(new String[]{"TODO", "HOY", "ÚLTIMOS 7 DÍAS", "ÚLTIMOS 30 DÍAS", "ESTE AÑO"});
    private final JTextField txtBuscar = new JTextField(10);
    private final DefaultListModel<Contacto> modeloLista = new DefaultListModel<>();
    private final JList<Contacto> lista = new JList<>(modeloLista);
    private final JLabel lblEstado = new JLabel(" ");
    private final JPanel leyenda = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
    private final JCheckBox chkSolo = new JCheckBox();
    private final JLabel lblQueSeVe = new JLabel(" ");
    private final Lectura leido;
    private volatile boolean cerrada = false;
    private boolean cambiandoSeleccion = false;

    /** Lo que se ha leído. vista: cómo se llama lo elegido en «Actividad» («la actividad «X»»…); vacío si es todo el LOG. */
    private record Lectura(List<Contacto> contactos, String vista, boolean hayActividades, boolean empezarSoloConLaVista) { }

    /** Abre la ventana (si ya estaba abierta, la cierra y la abre de nuevo). */
    static void abrir(LibroGuardiaUI app) {
        if (abierta != null) abierta.ventana.dispose();
        Lectura leido = leer(app);
        if (leido.contactos().isEmpty()) {
            JOptionPane.showMessageDialog(app, "Todavía no tienes contactos para ver en el mapa.",
                    "Mapa de mis contactos", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        abierta = new MapaContactos(app, leido);
    }

    /** 2.48: todos mis contactos, los de las actividades del desplegable «Actividad» y, marcados, los de lo que hay elegido ahora. */
    private static Lectura leer(LibroGuardiaUI app) {
        StringBuilder numeros = new StringBuilder();
        for (int i = 0; i < app.cbSelectorActividad.getItemCount(); i++) {
            Matcher m = Pattern.compile("^(\\d+) - ").matcher(String.valueOf(app.cbSelectorActividad.getItemAt(i)));
            if (m.find()) numeros.append(numeros.isEmpty() ? "" : ",").append(m.group(1));
        }
        String operador = LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual;
        Map<Integer, Contacto> porId = leerBase(app, "operador = ?" + (numeros.isEmpty() ? "" : " OR actividad_numeral IN (" + numeros + ")"), operador);
        for (Contacto c : porId.values()) c.enTodos = true;

        // Lo que hay elegido en «Actividad» (y, si la tabla tiene un filtro puesto, solo lo que deja ver)
        JTable tabla = app.tablaQSOs;
        String elegido = String.valueOf(app.cbSelectorActividad.getSelectedItem());
        int numeral = app.obtenerNumeralDeActividadDesdeSeleccion();
        boolean lista = app.mostrandoVistaCB, club = !lista && numeral <= 0 && app.radioclub.esVistaRadioclubSeleccionada();
        boolean filtro = tabla.getRowCount() < tabla.getModel().getRowCount();
        String vista = lista ? "la lista BANDA CIUDADANA" : club ? "el LOG Radioclub" : numeral > 0 ? "la actividad «" + elegido.substring(elegido.indexOf(" - ") + 3) + "»"
                : filtro ? "lo que sale en la tabla" : "";
        List<Contacto> todos = new ArrayList<>();
        if (lista) {
            for (Contacto c : leerTabla(tabla)) { c.enVista = true; todos.add(c); }
        } else if (!vista.isEmpty()) {
            Map<Integer, Contacto> suyos = numeral > 0 ? leerBase(app, "actividad_numeral = ?", numeral) : club ? leerBase(app, "radioclub = 1", null) : new LinkedHashMap<>(porId);
            if (filtro) {
                Set<Object> seVen = new HashSet<>();   // por su número; en las actividades de PUNTOS (una fila por indicativo), por el indicativo
                boolean puntos = app.mostrandoVistaPuntos;
                for (int f = 0; f < tabla.getRowCount(); f++) seVen.add(tabla.getModel().getValueAt(tabla.convertRowIndexToModel(f), puntos ? 1 : LibroGuardiaUI.COL_ESTANDAR_ID));
                suyos.entrySet().removeIf(e -> !seVen.contains(puntos ? e.getValue().indicativo : e.getKey()));
                if (club || numeral > 0) vista += ", con el filtro de la tabla";
            }
            for (Map.Entry<Integer, Contacto> e : suyos.entrySet()) porId.computeIfAbsent(e.getKey(), k -> e.getValue()).enVista = true;
        }
        todos.addAll(porId.values());
        todos.sort(Comparator.comparing((Contacto c) -> c.dia == null ? LocalDate.MIN : c.dia).thenComparing(c -> c.hora));
        boolean hayMios = todos.stream().anyMatch(c -> c.enTodos);
        // El LOG Radioclub y la lista BANDA CIUDADANA no son «mis contactos»: si es lo que se está mirando, se abre con ellos
        return new Lectura(todos, vista, !numeros.isEmpty(), !vista.isEmpty() && (lista || club || !hayMios));
    }

    private static Map<Integer, Contacto> leerBase(LibroGuardiaUI app, String donde, Object dato) {
        Map<Integer, Contacto> res = new LinkedHashMap<>();
        try (java.sql.Connection con = LibroGuardiaUI.DatabaseManager.conectar();
             java.sql.PreparedStatement ps = con.prepareStatement("SELECT id, indicativo, fecha, hora, banda, modo, nombre, qth, grid, COALESCE(b26_conf,''), COALESCE(b26_qsl,0) FROM qsos WHERE " + donde)) {
            if (dato != null) ps.setObject(1, dato);
            boolean local = app.horaLocal();
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Contacto c = new Contacto();
                    c.indicativo = limpio(rs.getString(2)).toUpperCase();
                    if (c.indicativo.isEmpty()) continue;
                    c.fecha = limpio(rs.getString(3));
                    c.hora = limpio(rs.getString(4));
                    if (local) { String[] l = app.convertirFechaHora(c.fecha, c.hora, true); c.fecha = l[0]; c.hora = l[1]; }
                    c.banda = limpio(rs.getString(5)).toUpperCase();
                    c.modo = limpio(rs.getString(6));
                    c.nombre = limpio(rs.getString(7));
                    c.qth = limpio(rs.getString(8));
                    c.grid = limpio(rs.getString(9));
                    c.confirmado = CuentaBitacora.textoConfirmacion(rs.getString(10), rs.getInt(11)).startsWith("★");
                    ponerDia(c);
                    c.pos = LibroGuardiaUI.gridALatLon(c.grid);
                    res.put(rs.getInt(1), c);
                }
            }
        } catch (Exception e) {
            System.err.println("[MAPA] No se han podido leer los contactos: " + e);
        }
        return res;
    }

    private static String limpio(String t) { return t == null ? "" : t.trim(); }

    private static final Pattern FECHA = Pattern.compile("(\\d{1,2})\\D(\\d{1,2})\\D(\\d{4})");
    private static void ponerDia(Contacto c) {
        Matcher m = FECHA.matcher(c.fecha);
        if (m.find()) try {
            c.dia = LocalDate.of(Integer.parseInt(m.group(3)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(1)));
        } catch (Exception ignored) { }
    }

    /** Lee las filas visibles de la tabla (respeta el buscador de la tabla), por el nombre de cada columna. */
    private static List<Contacto> leerTabla(JTable tabla) {
        TableModel m = tabla.getModel();
        Map<String, Integer> col = new HashMap<>();
        for (int i = 0; i < m.getColumnCount(); i++) col.put(m.getColumnName(i).trim().toUpperCase(), i);
        Integer cInd = col.containsKey("INDICATIVO") ? col.get("INDICATIVO") : col.get("QRZ");
        if (cInd == null) return new ArrayList<>();
        boolean directorioCb = !col.containsKey("INDICATIVO") && col.containsKey("QRZ");
        Integer cFecha = col.get("FECHA"), cHora = col.get("HORA"), cBanda = col.get("BANDA"), cModo = col.get("MODO");
        Integer cNombre = col.containsKey("NOMBRE") ? col.get("NOMBRE") : col.get("QRA");
        Integer cQth = col.get("QTH"), cGrid = col.get("GRID"), cConf = col.get("CONFIRMACIÓN");
        List<Contacto> res = new ArrayList<>();
        for (int fila = 0; fila < tabla.getRowCount(); fila++) {
            int r = tabla.convertRowIndexToModel(fila);
            Contacto c = new Contacto();
            c.indicativo = texto(m, r, cInd).toUpperCase();
            if (c.indicativo.isEmpty()) continue;
            c.fecha = texto(m, r, cFecha);
            c.hora = texto(m, r, cHora);
            c.banda = directorioCb ? "CB" : texto(m, r, cBanda).toUpperCase();
            c.modo = texto(m, r, cModo);
            c.nombre = texto(m, r, cNombre);
            c.qth = texto(m, r, cQth);
            c.grid = texto(m, r, cGrid);
            c.confirmado = texto(m, r, cConf).startsWith("★");
            ponerDia(c);
            c.pos = LibroGuardiaUI.gridALatLon(c.grid);
            res.add(c);
        }
        return res;
    }

    private static String texto(TableModel m, int fila, Integer col) {
        if (col == null) return "";
        Object v = m.getValueAt(fila, col);
        return v == null ? "" : v.toString().trim();
    }

    private MapaContactos(LibroGuardiaUI app, Lectura leido) {
        this.app = app;
        this.leido = leido;
        this.todos = leido.contactos();

        ventana = new JFrame("Mapa de mis contactos");
        ventana.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        ventana.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) {
                cerrada = true;
                if (abierta == MapaContactos.this) abierta = null;
            }
        });
        try { ventana.setIconImages(app.getIconImages()); } catch (Exception ignored) {}

        // ---- Filtros arriba ----
        TreeSet<String> bandas = new TreeSet<>(Comparator.comparingInt(MapaContactos::ordenBanda).thenComparing(b -> b));
        for (Contacto c : todos) if (!c.banda.isEmpty()) bandas.add(c.banda);
        cbBanda.addItem("TODAS");
        for (String b : bandas) cbBanda.addItem(b);
        JPanel arriba = new JPanel(new LibroGuardiaUI.FilaQueSeParte(FlowLayout.LEFT, 8, 4));
        arriba.add(new JLabel("Banda:"));
        arriba.add(cbBanda);
        arriba.add(new JLabel("Fecha:"));
        arriba.add(cbPeriodo);
        arriba.add(new JLabel("Buscar:"));
        txtBuscar.setToolTipText("Indicativo, nombre o QTH");
        arriba.add(txtBuscar);
        JButton btnVerTodos = new JButton("Ver todos los puntos");
        btnVerTodos.setToolTipText("Volver a ver todos los puntos en el mapa (igual que doble clic en el mapa)");
        btnVerTodos.addActionListener(e -> { lista.clearSelection(); mapa.elegirPunto(null); mapa.setPuntos(puntosVisibles(), true); });
        arriba.add(btnVerTodos);

        // 2.48: qué contactos se ven, y la casilla para dejar solo lo elegido en «Actividad»
        JPanel queSeVe = new JPanel(new LibroGuardiaUI.FilaQueSeParte(FlowLayout.LEFT, 8, 2));
        if (!leido.vista().isEmpty()) {
            chkSolo.setText("Solo " + leido.vista());
            chkSolo.setToolTipText("Sin marcar, se ven todos tus contactos. Marcada, solo " + leido.vista() + ".");
            chkSolo.setSelected(leido.empezarSoloConLaVista());
            chkSolo.addActionListener(e -> { lista.clearSelection(); mapa.elegirPunto(null); aplicarFiltros(true); });
            queSeVe.add(chkSolo);
        }
        lblQueSeVe.setFont(new Font("Arial", Font.BOLD, 13));
        lblQueSeVe.setForeground(EstiloB26.AMBAR);
        queSeVe.add(lblQueSeVe);

        cbBanda.addActionListener(e -> aplicarFiltros(true));
        cbPeriodo.addActionListener(e -> aplicarFiltros(true));
        txtBuscar.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { aplicarFiltros(true); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { aplicarFiltros(true); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { aplicarFiltros(true); }
        });

        // ---- Lista a la derecha ----
        lista.setCellRenderer(new FilaContacto());
        lista.setFixedCellHeight(24);
        lista.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        lista.addListSelectionListener(e -> {
            if (e.getValueIsAdjusting() || cambiandoSeleccion) return;
            Contacto c = lista.getSelectedValue();
            if (c != null && c.punto != null) mapa.centrarEn(c.punto);
        });
        JScrollPane scLista = new JScrollPane(lista, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scLista.setPreferredSize(new Dimension(300, 400));
        scLista.setMinimumSize(new Dimension(230, 100));
        EstiloB26.marco(scLista);   // 2.48

        // Al pulsar un punto del mapa se marca en la lista
        mapa.alElegirPunto = p -> {
            cambiandoSeleccion = true;
            try {
                lista.clearSelection();
                if (p == null) return;
                for (int i = 0; i < modeloLista.size(); i++) {
                    if (modeloLista.get(i).punto == p) {
                        lista.setSelectedIndex(i);
                        lista.ensureIndexIsVisible(i);
                        break;
                    }
                }
            } finally {
                cambiandoSeleccion = false;
            }
        };
        // La lista, siempre entera (con su fecha): en las pantallas pequeñas se estrecha el mapa
        mapa.setPreferredSize(new Dimension(Math.min(900, GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().width - 40 - 300 - 10 - 34), 600));
        mapa.setBorder(EstiloB26.esquinas());   // 2.48

        // ---- Abajo: leyenda de colores y estado ----
        JPanel abajo = new JPanel(new BorderLayout());
        abajo.add(leyenda, BorderLayout.CENTER);
        lblEstado.setBorder(BorderFactory.createEmptyBorder(2, 8, 2, 8));
        abajo.add(lblEstado, BorderLayout.SOUTH);

        JSplitPane division = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, mapa, scLista);
        division.setResizeWeight(1.0);
        JPanel cabecera = new JPanel(new BorderLayout());
        cabecera.add(arriba, BorderLayout.NORTH);
        cabecera.add(queSeVe, BorderLayout.SOUTH);
        cabecera.setBorder(BorderFactory.createEmptyBorder(0, 0, 6, 0));
        ((JComponent) ventana.getContentPane()).setBorder(BorderFactory.createEmptyBorder(6, 14, 8, 14));
        ventana.getContentPane().setLayout(new BorderLayout());
        ventana.getContentPane().add(cabecera, BorderLayout.NORTH);
        ventana.getContentPane().add(division, BorderLayout.CENTER);
        ventana.getContentPane().add(abajo, BorderLayout.SOUTH);
        EstiloB26.ventana(ventana, "Mapa de mis contactos");   // 2.48
        ventana.pack();
        Rectangle pantalla = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        ventana.setSize(Math.min(1300, pantalla.width - 40), Math.min(900, pantalla.height - 40));
        ventana.setLocationRelativeTo(app.isShowing() ? app : null);

        aplicarFiltros(true);
        ventana.setVisible(true);
        situarMiQthYBuscar();
    }

    /** Orden de las bandas en la lista desplegable y en la leyenda (de las bajas a las altas, CB al final). */
    private static int ordenBanda(String b) {
        int i = 0;
        for (String k : COLORES.keySet()) {
            if (k.equals(b)) return i;
            i++;
        }
        return 100;
    }

    /** Una fila de la lista: el color de la banda, el indicativo, la banda y la fecha. */
    private static final class FilaContacto extends JComponent implements ListCellRenderer<Contacto> {
        private Contacto c;
        private boolean elegida;
        @Override public Component getListCellRendererComponent(JList<? extends Contacto> l, Contacto v, int i, boolean sel, boolean foco) { c = v; elegida = sel; return this; }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight(), y = h / 2 + 5;
            if (elegida) { g.setColor(EstiloB26.AMBAR); g.fillRoundRect(0, 0, w, h, 10, 10); }
            boolean sin = c.pos == null;
            if (!sin) new IconoPunto(colorBanda(c.banda)).paintIcon(this, g, 6, h / 2 - 7);
            Color fuerte = elegida ? new Color(27, 38, 56) : sin ? Color.GRAY : new Color(232, 238, 248), suave = elegida ? new Color(27, 38, 56) : sin ? Color.GRAY : EstiloB26.NOTA;
            g.setFont(new Font("Arial", Font.BOLD, 13));
            g.setColor(fuerte);
            g.drawString(c.indicativo, 24, y);
            int x = Math.max(112, 24 + g.getFontMetrics().stringWidth(c.indicativo) + 10);
            g.setFont(new Font("Arial", Font.PLAIN, 12));
            g.setColor(suave);
            g.drawString(c.banda, x, y);
            String fin = sin ? (c.buscado || c.qth.isEmpty() && c.grid.isEmpty() ? "sin posición" : "buscando…") : c.fecha;
            int xf = Math.max(x + g.getFontMetrics().stringWidth(c.banda) + 8, w - 8 - g.getFontMetrics().stringWidth(fin));
            g.drawString(fin, xf, y);
            g.dispose();
        }
    }

    private boolean pasaFiltro(Contacto c) {
        if (chkSolo.isSelected() ? !c.enVista : !c.enTodos) return false;   // 2.48
        String banda = (String) cbBanda.getSelectedItem();
        if (banda != null && !"TODAS".equals(banda) && !banda.equals(c.banda)) return false;
        String periodo = (String) cbPeriodo.getSelectedItem();
        if (periodo != null && !"TODO".equals(periodo)) {
            if (c.dia == null) return false;
            LocalDate hoy = LocalDate.now(ZoneOffset.UTC);
            LocalDate desde = switch (periodo) {
                case "HOY" -> hoy;
                case "ÚLTIMOS 7 DÍAS" -> hoy.minusDays(6);
                case "ÚLTIMOS 30 DÍAS" -> hoy.minusDays(29);
                default -> hoy.withDayOfYear(1);
            };
            // Las fechas de la tabla pueden ir en hora local: se deja un día de margen hacia delante
            if (c.dia.isBefore(desde) || c.dia.isAfter(hoy.plusDays(1))) return false;
        }
        String q = txtBuscar.getText().trim().toUpperCase();
        if (!q.isEmpty()) {
            return c.indicativo.contains(q) || c.nombre.toUpperCase().contains(q) || c.qth.toUpperCase().contains(q);
        }
        return true;
    }

    private List<LibroGuardiaUI.MapaQso.PuntoMapa> puntosVisibles() {
        List<LibroGuardiaUI.MapaQso.PuntoMapa> res = new ArrayList<>();
        for (int i = 0; i < modeloLista.size(); i++) {
            Contacto c = modeloLista.get(i);
            if (c.punto != null) res.add(c.punto);
        }
        return res;
    }

    /** Vuelve a hacer la lista y los puntos con los filtros elegidos. */
    private void aplicarFiltros(boolean reencuadrar) {
        Contacto elegido = lista.getSelectedValue();
        cambiandoSeleccion = true;
        try {
            modeloLista.clear();
            // Los más nuevos arriba (la tabla está de más antiguo a más nuevo)
            for (int i = todos.size() - 1; i >= 0; i--) {
                Contacto c = todos.get(i);
                if (c.pos != null && c.punto == null) c.punto = crearPunto(c);
                if (pasaFiltro(c)) modeloLista.addElement(c);
            }
            if (elegido != null && modeloLista.contains(elegido)) lista.setSelectedValue(elegido, false);
        } finally {
            cambiandoSeleccion = false;
        }
        mapa.setPuntos(puntosVisibles(), reencuadrar);
        actualizarLeyenda();
        actualizarEstado();
    }

    private LibroGuardiaUI.MapaQso.PuntoMapa crearPunto(Contacto c) {
        List<String> l = new ArrayList<>();
        l.add(c.indicativo);
        String linea2 = (c.banda + "  " + c.modo).trim();
        if (!c.fecha.isEmpty()) linea2 += "   " + c.fecha + (c.hora.isEmpty() ? "" : " " + c.hora);
        if (!linea2.isBlank()) l.add(linea2.trim());
        String linea3 = (c.nombre + (c.nombre.isEmpty() || c.qth.isEmpty() ? "" : " · ") + c.qth).trim();
        if (!linea3.isEmpty()) l.add(linea3);
        if (c.confirmado) l.add("★ Confirmado");
        return new LibroGuardiaUI.MapaQso.PuntoMapa(c.pos[0], c.pos[1], colorBanda(c.banda), l.toArray(new String[0]));
    }

    private void actualizarLeyenda() {
        leyenda.removeAll();
        Map<String, Integer> cuenta = new TreeMap<>(Comparator.comparingInt(MapaContactos::ordenBanda).thenComparing(b -> b));
        for (int i = 0; i < modeloLista.size(); i++) {
            Contacto c = modeloLista.get(i);
            if (c.punto != null) cuenta.merge(c.banda.isEmpty() ? "SIN BANDA" : c.banda, 1, Integer::sum);
        }
        for (Map.Entry<String, Integer> e : cuenta.entrySet()) {
            JLabel lb = new JLabel(e.getKey() + " (" + e.getValue() + ")", new IconoPunto(colorBanda(e.getKey())), SwingConstants.LEFT);
            leyenda.add(lb);
        }
        JLabel casa = new JLabel("Mi QTH", new IconoCasa(), SwingConstants.LEFT);
        leyenda.add(casa);
        leyenda.revalidate();
        leyenda.repaint();
    }

    private void actualizarEstado() {
        lblQueSeVe.setText(chkSolo.isSelected() ? "Se ve solo " + leido.vista() + "."
                : leido.hayActividades() ? "Se ven todos tus contactos y los de todas las actividades." : "Se ven todos tus contactos.");
        int enMapa = 0, buscando = 0, sinPos = 0;
        for (int i = 0; i < modeloLista.size(); i++) {
            Contacto c = modeloLista.get(i);
            if (c.pos != null) enMapa++;
            else if (!c.buscado && !(c.qth.isEmpty() && c.grid.isEmpty())) buscando++;
            else sinPos++;
        }
        String t = modeloLista.size() + " contactos  ·  " + enMapa + " en el mapa";
        if (buscando > 0) t += "  ·  buscando la posición de " + buscando + " por su QTH (una por segundo; solo la primera vez)";
        if (sinPos > 0) t += "  ·  " + sinPos + " sin posición (sin Grid ni QTH, o QTH no encontrado)";
        lblEstado.setText(t);
        ventana.setTitle("Mapa de mis contactos — " + enMapa + " en el mapa");
    }

    /** Mi QTH (como en el mapa pequeño) y, en segundo plano, la posición de los contactos que solo tienen QTH. */
    private void situarMiQthYBuscar() {
        final String[] ficha = app.leerDatosOperador(LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual);
        Thread hilo = new Thread(() -> {
            double[] casa = LibroGuardiaUI.gridALatLon(ficha[4]);
            String nombreCasa = ficha[4].trim().toUpperCase();
            if (casa == null && !ficha[3].trim().isEmpty()) {
                casa = LibroGuardiaUI.buscarCoordenadasQth(ficha[3]);
                nombreCasa = ficha[3].trim().toUpperCase();
            }
            final double[] fCasa = casa;
            final String fNom = nombreCasa;
            SwingUtilities.invokeLater(() -> {
                if (cerrada) return;
                mapa.setCasa(fCasa, fNom);
                mapa.setPuntos(puntosVisibles(), true);
            });

            // Los mismos QTH se buscan una sola vez
            Map<String, double[]> yaBuscados = new HashMap<>();
            long ultimoRefresco = System.currentTimeMillis();
            boolean hayNuevos = false;
            List<Contacto> cola = new ArrayList<>(todos);
            Collections.reverse(cola);                               // los más nuevos, primero
            cola.sort(Comparator.comparing(c -> !c.enVista));        // y antes que nada, los de lo elegido en «Actividad»
            for (int i = 0; i < cola.size() && !cerrada; i++) {
                Contacto c = cola.get(i);
                if (c.pos != null || c.qth.isEmpty()) {
                    c.buscado = true;
                    continue;
                }
                String[] pais = LibroGuardiaUI.paisDeIndicativo(c.indicativo, c.banda);
                String iso = pais != null ? pais[0] : null;
                String clave = (iso == null ? "" : iso) + "|" + c.qth.toUpperCase();
                double[] p;
                if (yaBuscados.containsKey(clave)) {
                    p = yaBuscados.get(clave);
                } else {
                    LibroGuardiaUI.LugarEncontrado l = LibroGuardiaUI.buscarLugarQth(c.qth, iso, false);
                    p = l == null ? null : new double[]{l.lat(), l.lon()};
                    yaBuscados.put(clave, p);
                }
                final double[] fp = p;
                SwingUtilities.invokeLater(() -> { c.pos = fp; c.buscado = true; });
                if (p != null) hayNuevos = true;
                if (System.currentTimeMillis() - ultimoRefresco > 1500) {
                    ultimoRefresco = System.currentTimeMillis();
                    refrescar(hayNuevos);
                    hayNuevos = false;
                }
            }
            refrescar(true);
        }, "mapa-contactos");
        hilo.setDaemon(true);
        hilo.start();
    }

    /** Pone en el mapa los puntos encontrados hasta ahora, sin mover la vista. */
    private void refrescar(boolean puntosNuevos) {
        SwingUtilities.invokeLater(() -> {
            if (cerrada) return;
            if (puntosNuevos) aplicarFiltros(false);
            else { lista.repaint(); actualizarEstado(); }
        });
    }

    /** Circulito de color para la lista y la leyenda. */
    private record IconoPunto(Color c) implements Icon {
        public void paintIcon(Component comp, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (c.getAlpha() > 0) {
                g.setColor(new Color(20, 20, 20, 170));
                g.fillOval(x, y + 1, 11, 11);
                g.setColor(c);
                g.fillOval(x + 1, y + 2, 9, 9);
            }
            g.dispose();
        }
        public int getIconWidth() { return 12; }
        public int getIconHeight() { return 13; }
    }

    /** Cuadradito de mi QTH (igual que en el mapa). */
    private static final class IconoCasa implements Icon {
        public void paintIcon(Component comp, Graphics g, int x, int y) {
            g.setColor(Color.BLACK);
            g.fillRect(x, y + 1, 12, 12);
            g.setColor(Color.WHITE);
            g.fillRect(x + 2, y + 3, 8, 8);
            g.setColor(Color.BLACK);
            g.fillRect(x + 5, y + 6, 2, 2);
        }
        public int getIconWidth() { return 12; }
        public int getIconHeight() { return 14; }
    }
}
