// 2.62: las 100 memorias de la Kenwood TS-870, en una lista: ir a una, grabarlas desde el PC y guardar una copia (Javier, 28-dic-2026).
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

final class VentanaMemorias870 extends JDialog {
    private static VentanaMemorias870 abierta;
    private static final Color VERDE_CLARO = new Color(75, 227, 106), NARANJA = new Color(255, 170, 90), CLARO = new Color(230, 238, 252), APAGADO = new Color(96, 113, 142);
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"), EN_NOMBRE = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss");
    private static final String[] COLUMNAS = {"Nº", "Frecuencia", "Modo", "Dónde está", "Transmite en", "Subtono", "Al buscar"};

    private final LibroGuardiaUI app;
    private final ControlEmisora cat;
    private final Memorias870 memorias;
    private final String emisora;
    private final JTable tabla = new JTable();
    private final JLabel estado = new JLabel(" ");
    private final JButton bIr = new JButton("Ir"), bAhora = new JButton("Grabar lo de ahora"), bCambiar = new JButton("Cambiar…"), bVaciar = new JButton("Vaciar"), bAnadir = new JButton("Añadir a Bitácora 26"),
            bGuardar = new JButton("Guardar copia"), bRecuperar = new JButton("Recuperar copia…");
    private final Runnable oyente = this::refrescar;
    private final javax.swing.Timer vigila = new javax.swing.Timer(1000, e -> refrescar());
    private String mensaje = "";
    private Color colorMensaje = VERDE_CLARO;
    private boolean completa = false;

    private final AbstractTableModel modelo = new AbstractTableModel() {
        @Override public int getRowCount() { return Memorias870.CUANTAS; }
        @Override public int getColumnCount() { return COLUMNAS.length; }
        @Override public String getColumnName(int c) { return COLUMNAS[c]; }
        @Override public Object getValueAt(int f, int c) {
            Memorias870.Memoria m = memorias.de(f);
            if (c == 0) return String.format("%02d", f);
            if (m == null) return "";
            if (m.vacia()) return c == 1 ? "vacía" : "";
            if (f == Memorias870.LIMITES) return switch (c) { case 1 -> frecuencia(m.rx().hz()); case 3 -> "límites del VFO"; case 4 -> frecuencia(m.tx().hz()); default -> ""; };
            return switch (c) {
                case 1 -> frecuencia(m.rx().hz());
                case 2 -> Memorias870.modo(m.rx().modo());
                case 3 -> donde(m.rx().hz());
                case 4 -> m.dosFrecuencias() ? frecuencia(m.tx().hz()) + (m.tx().modo() == m.rx().modo() ? "" : " " + Memorias870.modo(m.tx().modo())) : "";
                case 5 -> m.tx().conTono() ? subtono(m.tx().tono()) : m.rx().conTono() ? subtono(m.rx().tono()) : "";
                default -> m.rx().salta() ? "se la salta" : "";
            };
        }
    };

    static void abrir(LibroGuardiaUI app) {
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        if (e == null || !Memorias870.tiene(e.modelo)) return;
        if (abierta != null && abierta.isDisplayable()) {
            if (abierta.emisora.equals(e.nombre)) { abierta.setVisible(true); abierta.toFront(); return; }
            abierta.dispose();
        }
        abierta = new VentanaMemorias870(app, e);
        abierta.setVisible(true);
    }

    private static String frecuencia(long hz) { return String.format(Locale.GERMANY, "%,d", hz); }
    private static String donde(long hz) {
        int canal = ControlEmisora.canalCb(hz);
        return canal > 0 ? "CB, canal " + canal : ClustersDX.banda(hz);
    }
    private static String subtono(int n) { String t = MenusEmisora.subtono(n); return t.isEmpty() ? "sí" : t + " Hz"; }

    private VentanaMemorias870(LibroGuardiaUI app, ControlEmisora.EmisoraConfig e) {
        super(app, "Memorias de la " + ControlEmisora.modeloCorto(e.modelo), false);
        this.app = app;
        cat = app.cat;
        memorias = cat.memorias870;
        emisora = e.nombre;
        JPanel todo = new JPanel(new BorderLayout(0, 10));
        todo.setBackground(EstiloB26.FONDO);
        todo.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));

        tabla.setModel(modelo);
        tabla.setFillsViewportHeight(true);
        tabla.setFont(new Font("Arial", Font.PLAIN, 13));
        tabla.setBackground(new Color(17, 24, 36));
        tabla.setForeground(CLARO);
        tabla.getTableHeader().setReorderingAllowed(false);
        tabla.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        int[] an = {40, 104, 66, 128, 128, 80, 90};
        DefaultTableCellRenderer pinta = new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int f, int c) {
                super.getTableCellRendererComponent(t, v, sel, false, f, c);
                Memorias870.Memoria m = memorias.de(f);
                boolean hay = m != null && !m.vacia();
                if (!sel) setForeground(!hay ? APAGADO : c == 1 ? EstiloB26.AMBAR : CLARO);
                setHorizontalAlignment(c == 1 || c == 4 ? RIGHT : c == 0 ? CENTER : LEFT);
                setFont(new Font("Arial", c == 1 && hay ? Font.BOLD : Font.PLAIN, 13));
                setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 8));
                return this;
            }
        };
        for (int i = 0; i < an.length; i++) { tabla.getColumnModel().getColumn(i).setPreferredWidth(an[i]); tabla.getColumnModel().getColumn(i).setCellRenderer(pinta); }
        tabla.getColumnModel().getColumn(0).setMaxWidth(50);
        tabla.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent x) { if (x.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(x)) ir(); } });
        tabla.getSelectionModel().addListSelectionListener(x -> botones());
        JScrollPane sp = new JScrollPane(tabla);
        sp.setPreferredSize(new Dimension(700, 420));
        todo.add(sp, BorderLayout.CENTER);

        JPanel acciones = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        acciones.setOpaque(false);
        bIr.setToolTipText("Va a esa frecuencia y a ese modo (también con doble clic)");
        bAhora.setToolTipText("Graba en la memoria elegida la frecuencia y el modo que tiene ahora la emisora");
        bCambiar.setToolTipText("Escribe la frecuencia, el modo, el subtono… y lo graba en la emisora");
        bVaciar.setToolTipText("Deja vacías las memorias elegidas");
        bAnadir.setToolTipText("Añade las elegidas a las memorias de Bitácora 26, que valen para todas tus emisoras");
        bIr.addActionListener(x -> ir());
        bAhora.addActionListener(x -> grabarAhora());
        bCambiar.addActionListener(x -> cambiar());
        bVaciar.addActionListener(x -> vaciar());
        bAnadir.addActionListener(x -> anadir());
        for (JButton b : new JButton[]{bIr, bAhora, bCambiar, bVaciar, bAnadir}) acciones.add(b);
        estado.setFont(new Font("Arial", Font.BOLD, 13));
        JButton cerrar = new JButton("Cerrar");
        cerrar.addActionListener(x -> dispose());
        bGuardar.putClientProperty(EstiloB26.PRINCIPAL, Boolean.TRUE);
        bGuardar.setToolTipText("Apunta en un archivo las 100 memorias como están ahora");
        bRecuperar.setToolTipText("Vuelve a dejar las memorias como estaban en una copia (antes enseña qué va a cambiar)");
        bGuardar.addActionListener(x -> guardar(false));
        bRecuperar.addActionListener(x -> recuperar());
        JPanel bs = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        bs.setOpaque(false);
        bs.add(bRecuperar);
        bs.add(cerrar);
        bs.add(bGuardar);
        JPanel fila = new JPanel(new BorderLayout(10, 0)), abajo = new JPanel(new BorderLayout(0, 12));
        fila.setOpaque(false);
        abajo.setOpaque(false);
        fila.add(estado, BorderLayout.CENTER);
        fila.add(bs, BorderLayout.EAST);
        abajo.add(acciones, BorderLayout.NORTH);
        abajo.add(fila, BorderLayout.SOUTH);
        todo.add(abajo, BorderLayout.SOUTH);
        setContentPane(todo);
        getRootPane().registerKeyboardAction(x -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        memorias.oir(oyente);
        vigila.start();
        if (cat.catConectado()) memorias.leerTodas();
        refrescar();
        pack();
        setMinimumSize(new Dimension(700, 360));
        setSize(getWidth(), Math.min(getHeight(), EstiloB26.altoPantalla() - 60));
        setLocationRelativeTo(app);
    }

    @Override public void dispose() {
        vigila.stop();
        memorias.oir(null);
        if (abierta == this) abierta = null;
        super.dispose();
    }

    // ------------------------------------------------------------------ lo que se ve
    private void poner(String t, Color c) { estado.setText(t); estado.setForeground(c); estado.setToolTipText(t); }
    private void decir(String t, Color c) {
        mensaje = t;
        colorMensaje = c;
        javax.swing.Timer q = new javax.swing.Timer(8000, x -> { if (mensaje.equals(t)) { mensaje = ""; if (isDisplayable()) refrescar(); } });
        q.setRepeats(false);
        q.start();
        refrescar();
    }

    private boolean estaba = true, guardadaSola = false;
    private void refrescar() {
        boolean con = cat.catConectado();
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        if (con && (e == null || !e.nombre.equals(emisora))) { dispose(); return; }      // se ha conectado otra emisora
        int van = memorias.sabidas();
        if (con && van == 0 && !memorias.leyendo() && !memorias.noContesta()) memorias.leerTodas();      // se ha vuelto a conectar
        completa = van == Memorias870.CUANTAS;
        if (con && completa && !guardadaSola) {
            guardadaSola = true;
            if (copias().isEmpty()) { guardar(true); return; }      // la primera vez, una copia sola: para poder volver a como estaban
        }
        for (int n = 0; n < Memorias870.CUANTAS; n++) if (memorias.noAceptada(n) && poniendo == null) { mensaje = "La emisora no ha aceptado la memoria " + String.format("%02d", n); colorMensaje = NARANJA; }
        int hay = 0;
        for (int n = 0; n < Memorias870.CUANTAS; n++) { Memorias870.Memoria m = memorias.de(n); if (m != null && !m.vacia()) hay++; }
        modelo.fireTableRowsUpdated(0, Memorias870.CUANTAS - 1);
        if (!con) poner("Conecta la emisora (Conectar CAT) para ver sus memorias", NARANJA);
        else if (memorias.noContesta()) poner("La emisora no contesta a las memorias", NARANJA);
        else if (!completa) poner("Leyendo las memorias… " + van + " de " + Memorias870.CUANTAS, EstiloB26.AMBAR);
        else if (!mensaje.isEmpty()) poner(mensaje, colorMensaje);
        else { File u = ultimaCopia(); poner(hay + (hay == 1 ? " memoria" : " memorias") + (u == null ? "" : " · copia del " + fechaDe(u).format(FECHA)), u == null ? EstiloB26.NOTA : VERDE_CLARO); }
        if (con != estaba) { estaba = con; tabla.repaint(); }
        botones();
    }

    private List<Integer> elegidas() { List<Integer> r = new ArrayList<>(); for (int f : tabla.getSelectedRows()) r.add(f); return r; }
    private void botones() {
        List<Integer> l = elegidas();
        boolean con = cat.catConectado() && completa && poniendo == null, una = l.size() == 1 && l.get(0) != Memorias870.LIMITES;
        int llenas = 0;
        for (int n : l) { Memorias870.Memoria m = memorias.de(n); if (n != Memorias870.LIMITES && m != null && !m.vacia()) llenas++; }
        bIr.setEnabled(una && llenas == 1);
        bAhora.setEnabled(con && una);
        bCambiar.setEnabled(con && una);
        bVaciar.setEnabled(con && llenas > 0);
        bAnadir.setEnabled(llenas > 0);
        bGuardar.setEnabled(con);
        bRecuperar.setEnabled(con);
    }

    // ------------------------------------------------------------------ ir, grabar, cambiar y vaciar
    private boolean transmite() {
        if (!cat.transmiteEnPantalla() && !VentanaDigitales.transmite()) return false;
        decir("Está transmitiendo: espera a que acabe", NARANJA);
        return true;
    }

    private void ir() {
        if (!bIr.isEnabled() || transmite()) return;
        Memorias870.Memoria m = memorias.de(elegidas().get(0));
        cat.irAMemoria(m.rx().hz(), Memorias870.codigo(m.rx().modo()), m.dosFrecuencias() ? m.tx().hz() : 0);
        decir("En la " + (cat.catConectado() ? "emisora" : "pantalla") + ": " + frecuencia(m.rx().hz()) + " " + Memorias870.modo(m.rx().modo())
                + (m.dosFrecuencias() ? ", y transmite en " + frecuencia(m.tx().hz()) : "") + (m.tx().conTono() ? ". El subtono se pone en la emisora" : ""), VERDE_CLARO);
    }

    private void grabarAhora() {
        if (!bAhora.isEnabled() || transmite()) return;
        int n = elegidas().get(0);
        long hz = cat.dialParaCq(), tx = cat.txConSplit();
        char modo = Memorias870.letra(cat.modoDeAhora());
        if (hz < 30_000 || hz > 30_000_000 || modo == 0) { decir("No se sabe la frecuencia o el modo de la emisora", NARANJA); return; }
        Memorias870.Mitad a = new Memorias870.Mitad(hz, modo, false, false, 8);
        grabar(new Memorias870.Memoria(n, a, tx > 0 && tx != hz ? new Memorias870.Mitad(tx, modo, false, false, 8) : a));
    }

    /** Si ya tenía algo, pregunta antes. */
    private void grabar(Memorias870.Memoria m) {
        Memorias870.Memoria antes = memorias.de(m.n());
        String nn = String.format("%02d", m.n());
        if (antes != null && !antes.vacia() && !Memorias870.igual(antes, m)) {
            Object[] op = {"Sí, cambiarla", "No"};
            if (JOptionPane.showOptionDialog(this, "La memoria " + nn + " tiene " + frecuencia(antes.rx().hz()) + " " + Memorias870.modo(antes.rx().modo()) + ".\n¿La cambio por "
                    + frecuencia(m.rx().hz()) + " " + Memorias870.modo(m.rx().modo()) + "?", "Grabar en la memoria " + nn, JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[1]) != 0) return;
        }
        if (memorias.grabar(cat, m)) decir("Grabada la memoria " + nn + ": " + frecuencia(m.rx().hz()) + " " + Memorias870.modo(m.rx().modo()), VERDE_CLARO);
        else decir("No se ha podido mandar", NARANJA);
    }

    private void vaciar() {
        if (!bVaciar.isEnabled() || transmite()) return;
        List<Memorias870.Memoria> l = new ArrayList<>();
        for (int n : elegidas()) { Memorias870.Memoria m = memorias.de(n); if (n != Memorias870.LIMITES && m != null && !m.vacia()) l.add(new Memorias870.Memoria(n, Memorias870.Mitad.VACIA, Memorias870.Mitad.VACIA)); }
        Object[] op = {l.size() == 1 ? "Sí, vaciarla" : "Sí, vaciarlas", "No"};
        String que = l.size() == 1 ? "¿Vacío la memoria " + String.format("%02d", l.get(0).n()) + " de la emisora?" : "¿Vacío estas " + l.size() + " memorias de la emisora?";
        if (JOptionPane.showOptionDialog(this, que + "\nLo que tiene se borra. Si quieres poder volver atrás, guarda antes una copia.", "Vaciar memorias", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[1]) != 0) return;
        ponerVarias(l, l.size() == 1 ? "Vaciada" : "Vaciadas");
    }

    private void cambiar() {
        if (!bCambiar.isEnabled()) return;
        int n = elegidas().get(0);
        Memorias870.Memoria m = memorias.de(n);
        boolean nueva = m.vacia();
        long hz = nueva ? cat.dialParaCq() : m.rx().hz();
        char modo = nueva ? Memorias870.letra(cat.modoDeAhora()) : m.rx().modo();
        JTextField frec = campo(hz > 0 ? frecuencia(hz) : ""), otra = campo(!nueva && m.dosFrecuencias() ? frecuencia(m.tx().hz()) : "");
        JComboBox<String> modos = new JComboBox<>(), tonos = new JComboBox<>();
        int cual = 0;
        for (int i = 0; i < Memorias870.MODOS.length; i++) { modos.addItem(Memorias870.modo(Memorias870.MODOS[i])); if (Memorias870.MODOS[i] == modo) cual = i; }
        modos.setSelectedIndex(cual);
        modos.setMaximumRowCount(modos.getItemCount());
        tonos.addItem("no");
        for (int i = 1; !MenusEmisora.subtono(i).isEmpty(); i++) tonos.addItem(MenusEmisora.subtono(i) + " Hz");
        tonos.setSelectedIndex(!nueva && m.tx().conTono() ? Math.min(m.tx().tono(), tonos.getItemCount() - 1) : 0);
        JCheckBox dos = new JCheckBox("Transmitir en otra frecuencia:", !nueva && m.dosFrecuencias()), salta = new JCheckBox("Saltársela al buscar (SCAN)", !nueva && m.rx().salta());
        otra.setEnabled(dos.isSelected());
        dos.addActionListener(x -> { otra.setEnabled(dos.isSelected()); if (dos.isSelected() && otra.getText().isBlank()) otra.setText(frec.getText()); });
        EstiloB26.desplegable(modos);
        EstiloB26.desplegable(tonos);
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 4, 5, 8);
        g.anchor = GridBagConstraints.WEST;
        JComponent[][] f = {{new JLabel("Frecuencia:"), frec}, {new JLabel("Modo:"), modos}, {dos, otra}, {new JLabel("Subtono (solo en FM):"), tonos}};
        for (int i = 0; i < f.length; i++) { g.gridy = i; for (int k = 0; k < 2; k++) { g.gridx = k; p.add(f[i][k], g); } }
        g.gridy = f.length; g.gridx = 0; g.gridwidth = 2;
        p.add(salta, g);
        String titulo = "Memoria " + String.format("%02d", n);
        Object[] op = {"Grabar en la emisora", "Cancelar"};
        while (true) {
            if (JOptionPane.showOptionDialog(this, p, titulo, JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[0]) != 0) return;
            long a = ControlEmisora.herciosDeTexto(frec.getText()), b = dos.isSelected() ? ControlEmisora.herciosDeTexto(otra.getText()) : a;
            if (a < 30_000 || a > 30_000_000 || b < 30_000 || b > 30_000_000) { JOptionPane.showMessageDialog(this, "Escribe la frecuencia entera, por ejemplo 7.100.000.\nLa emisora va de 30 kHz a 30 MHz.", titulo, JOptionPane.PLAIN_MESSAGE); continue; }
            char c = Memorias870.MODOS[modos.getSelectedIndex()];
            int t = c == '4' ? tonos.getSelectedIndex() : 0;
            Memorias870.Mitad rx = new Memorias870.Mitad(a, c, salta.isSelected(), t > 0, t > 0 ? t : 8);
            if (!transmite()) grabarSinPreguntar(new Memorias870.Memoria(n, rx, a == b ? rx : new Memorias870.Mitad(b, c, salta.isSelected(), t > 0, t > 0 ? t : 8)));
            return;
        }
    }
    private void grabarSinPreguntar(Memorias870.Memoria m) {
        if (memorias.grabar(cat, m)) decir("Grabada la memoria " + String.format("%02d", m.n()) + ": " + frecuencia(m.rx().hz()) + " " + Memorias870.modo(m.rx().modo()), VERDE_CLARO);
        else decir("No se ha podido mandar", NARANJA);
    }
    private static JTextField campo(String t) {
        JTextField c = new JTextField(t, 12);
        ((javax.swing.text.AbstractDocument) c.getDocument()).setDocumentFilter(new javax.swing.text.DocumentFilter() {
            @Override public void insertString(FilterBypass fb, int o, String x, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException { replace(fb, o, 0, x, a); }
            @Override public void replace(FilterBypass fb, int o, int n, String x, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException { super.replace(fb, o, n, x == null ? "" : x.replaceAll("[^0-9.,]", ""), a); }
        });
        EstiloB26.campo(c);
        return c;
    }

    private void anadir() {
        List<Memorias.Memoria> l = new ArrayList<>();
        for (int n : elegidas()) {
            Memorias870.Memoria m = memorias.de(n);
            if (n == Memorias870.LIMITES || m == null || m.vacia()) continue;
            int canal = ControlEmisora.canalCb(m.rx().hz());
            l.add(new Memorias.Memoria(canal > 0 ? "CANAL " + canal + " DE CB" : "MEMORIA " + String.format("%02d", n) + " DE LA TS-870", m.rx().hz(), Memorias870.codigo(m.rx().modo())));
        }
        int n = Memorias.anadirVarias(l), ya = l.size() - n;
        decir((n == 0 ? "Ya las tenías todas" : n == 1 ? "Añadida 1 a tus memorias" : "Añadidas " + n + " a tus memorias") + (n > 0 && ya > 0 ? " · " + ya + " ya " + (ya == 1 ? "la" : "las") + " tenías" : ""), VERDE_CLARO);
    }

    // ------------------------------------------------------------------ varias, de una en una: la siguiente, cuando la emisora ha confirmado la anterior
    private javax.swing.Timer poniendo = null;
    private void ponerVarias(List<Memorias870.Memoria> cuales, String hecho) {
        Deque<Memorias870.Memoria> quedan = new ArrayDeque<>(cuales);
        int total = quedan.size();
        List<String> mal = new ArrayList<>();
        Memorias870.Memoria[] puesta = {null};
        poniendo = new javax.swing.Timer(60, null);
        poniendo.addActionListener(x -> {
            if (!isDisplayable()) { poniendo.stop(); return; }
            if (!cat.catConectado() || memorias.noContesta()) { acabar("Se ha cortado la conexión: quedaban " + (quedan.size() + (puesta[0] == null ? 0 : 1)) + " por poner", NARANJA); return; }
            if (cat.transmitiendoAhora()) return;
            if (puesta[0] != null) {
                int n = puesta[0].n();
                if (memorias.enCamino(n)) return;
                if (memorias.noAceptada(n)) mal.add(String.format("%02d", n));
                puesta[0] = null;
            }
            Memorias870.Memoria m = quedan.poll();
            if (m == null) { acabar(mal.isEmpty() ? hecho + " " + (total == 1 ? "1 memoria" : total + " memorias") : "Puestas " + (total - mal.size()) + " de " + total + ". La emisora no ha aceptado: " + String.join(", ", mal), mal.isEmpty() ? VERDE_CLARO : NARANJA); return; }
            puesta[0] = m;
            if (!memorias.grabar(cat, m)) { mal.add(String.format("%02d", m.n())); puesta[0] = null; }
            mensaje = "Poniendo… " + (total - quedan.size()) + " de " + total;
            colorMensaje = EstiloB26.AMBAR;
            refrescar();
        });
        poniendo.start();
        botones();
    }
    private void acabar(String t, Color c) { poniendo.stop(); poniendo = null; decir(t, c); }

    // ------------------------------------------------------------------ copias
    private String prefijo() { return "memorias_" + emisora.replaceAll("[^\\p{L}\\p{N}-]+", "_") + "_"; }
    private List<File> copias() {
        File[] l = VentanaMenus.carpetaCopias().listFiles((d, n) -> n.startsWith(prefijo()) && n.endsWith(".txt"));
        List<File> r = new ArrayList<>(l == null ? List.of() : Arrays.asList(l));
        r.sort(Comparator.comparing(File::getName).reversed());
        return r;
    }
    private File ultimaCopia() { List<File> l = copias(); return l.isEmpty() ? null : l.get(0); }
    private static LocalDateTime fechaDe(File f) {
        java.util.regex.Matcher x = java.util.regex.Pattern.compile("(\\d{4}-\\d{2}-\\d{2}_\\d{6})").matcher(f.getName());
        try { if (x.find()) return LocalDateTime.parse(x.group(1), EN_NOMBRE); } catch (Exception ignored) { }
        return LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(f.lastModified()), java.time.ZoneId.systemDefault());
    }

    private void guardar(boolean sola) {
        if (!completa) return;
        LocalDateTime ya = LocalDateTime.now();
        StringBuilder sb = new StringBuilder("# Bitácora 26 · memorias de la emisora " + emisora + " (Kenwood TS-870)\r\n# Copia del " + ya.format(FECHA) + (sola ? " (la primera, hecha sola)" : "") + "\r\n");
        int n = 0;
        for (int i = 0; i < Memorias870.CUANTAS; i++) {
            Memorias870.Memoria m = memorias.de(i);
            sb.append(m.copia()).append('\t').append(m.vacia() ? "vacía" : frecuencia(m.rx().hz()) + " " + Memorias870.modo(m.rx().modo()) + (m.dosFrecuencias() ? ", transmite en " + frecuencia(m.tx().hz()) : "")).append("\r\n");
            if (!m.vacia()) n++;
        }
        try {
            File d = VentanaMenus.carpetaCopias();
            d.mkdirs();
            java.nio.file.Files.write(new File(d, prefijo() + ya.format(EN_NOMBRE) + ".txt").toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
            decir((sola ? "Primera copia guardada sola: " : "Copia guardada: ") + n + (n == 1 ? " memoria" : " memorias"), VERDE_CLARO);
        } catch (Exception ex) { decir("No se ha podido guardar la copia: " + ex.getMessage(), NARANJA); }
    }

    static Map<Integer, Memorias870.Memoria> leerCopia(File f) throws Exception {
        Map<Integer, Memorias870.Memoria> r = new TreeMap<>();
        for (String l : new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).split("\\R")) { Memorias870.Memoria m = Memorias870.deCopia(l); if (m != null) r.put(m.n(), m); }
        return r;
    }

    private void recuperar() {
        List<File> l = copias();
        JFileChooser[] fc = {null};
        File[] cual = {null};
        if (!l.isEmpty()) {
            JList<File> lista = new JList<>(l.toArray(new File[0]));
            lista.setCellRenderer((x, v, i, sel, foco) -> {
                JLabel t = new JLabel(fechaDe(v).format(FECHA));
                t.setOpaque(true);
                t.setBackground(sel ? EstiloB26.AMBAR : EstiloB26.CAMPO);
                t.setForeground(sel ? EstiloB26.OSCURO : EstiloB26.TEXTO);
                t.setFont(new Font("Arial", Font.BOLD, 13));
                t.setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
                return t;
            });
            lista.setBackground(EstiloB26.CAMPO);
            lista.setSelectedIndex(0);
            JScrollPane sp = new JScrollPane(lista);
            sp.setPreferredSize(new Dimension(260, 200));
            JPanel p = new JPanel(new BorderLayout(0, 8));
            p.add(new JLabel("¿Qué copia quieres recuperar?"), BorderLayout.NORTH);
            p.add(sp, BorderLayout.CENTER);
            Object[] op = {"Seguir", "Elegir otro archivo…", "Cancelar"};
            int r = JOptionPane.showOptionDialog(this, p, "Recuperar una copia de las memorias", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[0]);
            if (r == 0) cual[0] = lista.getSelectedValue();
            else if (r != 1) return;
        }
        if (cual[0] == null) {
            fc[0] = new JFileChooser(VentanaMenus.carpetaCopias().isDirectory() ? VentanaMenus.carpetaCopias() : null);
            fc[0].setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Copias de las memorias (.txt)", "txt"));
            if (fc[0].showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
            cual[0] = fc[0].getSelectedFile();
        }
        List<Memorias870.Memoria> cambian = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        try {
            Map<Integer, Memorias870.Memoria> copia = leerCopia(cual[0]);
            if (copia.isEmpty()) { decir("Ese archivo no es una copia de las memorias", NARANJA); return; }
            for (Memorias870.Memoria m : copia.values()) {
                Memorias870.Memoria ahora = memorias.de(m.n());
                if (ahora == null || Memorias870.igual(ahora, m)) continue;
                cambian.add(m);
                sb.append(String.format("%02d", m.n())).append(":  ").append(corta(ahora)).append("  →  ").append(corta(m)).append('\n');
            }
        } catch (Exception ex) { decir("No se puede leer: " + ex.getMessage(), NARANJA); return; }
        if (cambian.isEmpty()) { decir("La emisora ya tiene las memorias de esa copia", VERDE_CLARO); return; }
        JTextArea que = new JTextArea(sb.toString().stripTrailing(), Math.min(14, cambian.size() + 1), 44);
        que.setEditable(false);
        que.setFont(new Font("Arial", Font.PLAIN, 13));
        que.setBackground(EstiloB26.CAMPO);
        que.setForeground(EstiloB26.TEXTO);
        que.setCaretPosition(0);
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.add(new JLabel(cambian.size() == 1 ? "Va a cambiar una memoria:" : "Van a cambiar " + cambian.size() + " memorias:"), BorderLayout.NORTH);
        p.add(new JScrollPane(que), BorderLayout.CENTER);
        Object[] op = {cambian.size() == 1 ? "Recuperar 1 memoria" : "Recuperar " + cambian.size() + " memorias", "Cancelar"};
        if (JOptionPane.showOptionDialog(this, p, "Recuperar una copia de las memorias", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[1]) != 0 || transmite()) return;
        ponerVarias(cambian, cambian.size() == 1 ? "Recuperada" : "Recuperadas");
    }
    private static String corta(Memorias870.Memoria m) { return m.vacia() ? "vacía" : frecuencia(m.rx().hz()) + " " + Memorias870.modo(m.rx().modo()) + (m.dosFrecuencias() ? " / " + frecuencia(m.tx().hz()) : ""); }
}
