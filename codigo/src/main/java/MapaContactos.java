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
 * Ventana «Mapa de mis contactos» (2.17): todos los contactos de la vista abierta (LOG principal, actividad,
 * LOG Radioclub o directorio de BANDA CIUDADANA) en un mapa grande, un punto de color por banda.
 * Como en la app del móvil: la posición sale del Grid; si no hay Grid, del QTH (buscado en OpenStreetMap
 * y guardado en geo_cache, así solo se busca una vez). No cambia nada de los contactos: solo los lee.
 */
class MapaContactos {

    /** Un contacto leído de la tabla. */
    private static final class Contacto {
        String indicativo = "", fecha = "", hora = "", banda = "", modo = "", nombre = "", qth = "", grid = "";
        boolean confirmado;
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
    private volatile boolean cerrada = false;
    private boolean cambiandoSeleccion = false;

    /** Abre la ventana con los contactos que se ven ahora en la tabla (si ya estaba abierta, la cierra y la abre de nuevo). */
    static void abrir(LibroGuardiaUI app) {
        if (abierta != null) abierta.ventana.dispose();
        List<Contacto> leidos = leerTabla(app.tablaQSOs);
        if (leidos.isEmpty()) {
            JOptionPane.showMessageDialog(app, "No hay contactos en la vista abierta.\n"
                    + "Abre el LOG, una actividad o el LOG Radioclub y vuelve a pulsar «Mapa de mis contactos».",
                    "Mapa de mis contactos", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        abierta = new MapaContactos(app, leidos);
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
        Pattern pf = Pattern.compile("(\\d{1,2})\\D(\\d{1,2})\\D(\\d{4})");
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
            Matcher mf = pf.matcher(c.fecha);
            if (mf.find()) {
                try {
                    c.dia = LocalDate.of(Integer.parseInt(mf.group(3)), Integer.parseInt(mf.group(2)), Integer.parseInt(mf.group(1)));
                } catch (Exception ignored) {
                }
            }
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

    private MapaContactos(LibroGuardiaUI app, List<Contacto> leidos) {
        this.app = app;
        this.todos = leidos;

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
        JPanel arriba = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        arriba.add(new JLabel("Banda:"));
        arriba.add(cbBanda);
        arriba.add(new JLabel("Fecha:"));
        arriba.add(cbPeriodo);
        arriba.add(new JLabel("Buscar:"));
        txtBuscar.setToolTipText("Indicativo, nombre o QTH");
        arriba.add(txtBuscar);
        JButton btnVerTodos = new JButton("Ver todos");
        btnVerTodos.setToolTipText("Volver a ver todos los puntos en el mapa (igual que doble clic en el mapa)");
        btnVerTodos.addActionListener(e -> { lista.clearSelection(); mapa.elegirPunto(null); mapa.setPuntos(puntosVisibles(), true); });
        arriba.add(btnVerTodos);

        cbBanda.addActionListener(e -> aplicarFiltros(true));
        cbPeriodo.addActionListener(e -> aplicarFiltros(true));
        txtBuscar.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { aplicarFiltros(true); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { aplicarFiltros(true); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { aplicarFiltros(true); }
        });

        // ---- Lista a la derecha ----
        lista.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean foco) {
                Contacto c = (Contacto) v;
                String t = c.indicativo + "   " + c.banda + (c.fecha.isEmpty() ? "" : "   " + c.fecha);
                if (c.pos == null) t += c.buscado || (c.qth.isEmpty() && c.grid.isEmpty()) ? "   (sin posición)" : "   (buscando…)";
                JLabel lb = (JLabel) super.getListCellRendererComponent(l, t, i, sel, foco);
                lb.setIcon(new IconoPunto(c.pos == null ? new Color(0, 0, 0, 0) : colorBanda(c.banda)));
                if (!sel && c.pos == null) lb.setForeground(Color.GRAY);
                return lb;
            }
        });
        lista.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        lista.addListSelectionListener(e -> {
            if (e.getValueIsAdjusting() || cambiandoSeleccion) return;
            Contacto c = lista.getSelectedValue();
            if (c != null && c.punto != null) mapa.centrarEn(c.punto);
        });
        JScrollPane scLista = new JScrollPane(lista);
        scLista.setPreferredSize(new Dimension(300, 400));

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
        mapa.setPreferredSize(new Dimension(900, 600));

        // ---- Abajo: leyenda de colores y estado ----
        JPanel abajo = new JPanel(new BorderLayout());
        abajo.add(leyenda, BorderLayout.CENTER);
        lblEstado.setBorder(BorderFactory.createEmptyBorder(2, 8, 4, 8));
        abajo.add(lblEstado, BorderLayout.SOUTH);

        JSplitPane division = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, mapa, scLista);
        division.setResizeWeight(1.0);
        ventana.getContentPane().setLayout(new BorderLayout());
        ventana.getContentPane().add(arriba, BorderLayout.NORTH);
        ventana.getContentPane().add(division, BorderLayout.CENTER);
        ventana.getContentPane().add(abajo, BorderLayout.SOUTH);
        ventana.pack();
        Rectangle pantalla = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        ventana.setSize(Math.min(1300, pantalla.width - 40), Math.min(820, pantalla.height - 40));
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

    private boolean pasaFiltro(Contacto c) {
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
            for (int i = todos.size() - 1; i >= 0 && !cerrada; i--) {
                Contacto c = todos.get(i);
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
