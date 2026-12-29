// 2.65: las memorias de la Yaesu FTX-1, en una lista: ir a una, grabarlas desde el PC, pasarlas a Bitácora 26 y guardar una copia (Javier, 29-dic-2026).
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.function.Supplier;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

final class VentanaMemoriasFtx1 extends JDialog {
    private static VentanaMemoriasFtx1 abierta;
    private static final Color VERDE_CLARO = new Color(75, 227, 106), NARANJA = new Color(255, 170, 90), CLARO = new Color(230, 238, 252);
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"), EN_NOMBRE = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss");
    private static final String[] COLUMNAS = {"Nº", "Nombre", "Frecuencia", "Modo", "Dónde está", "Transmite en", "Subtono"};

    private final LibroGuardiaUI app;
    private final ControlEmisora cat;
    private final MemoriasFtx1 memorias;
    private final String emisora;
    private List<MemoriasFtx1.Memoria> lista = new ArrayList<>();
    private final JTable tabla = new JTable();
    private final JLabel estado = new JLabel(" ");
    private final JButton bIr = new JButton("Ir"), bAhora = new JButton("Grabar lo de ahora…"), bCambiar = new JButton("Cambiar…"), bAnadir = new JButton("Añadir a Bitácora 26"),
            bGuardar = new JButton("Guardar copia"), bRecuperar = new JButton("Recuperar copia…");
    private final Runnable oyente = this::refrescar;
    private final javax.swing.Timer vigila = new javax.swing.Timer(1000, e -> refrescar());
    private String mensaje = "";
    private Color colorMensaje = VERDE_CLARO;

    private final AbstractTableModel modelo = new AbstractTableModel() {
        @Override public int getRowCount() { return lista.size(); }
        @Override public int getColumnCount() { return COLUMNAS.length; }
        @Override public String getColumnName(int c) { return COLUMNAS[c]; }
        @Override public Object getValueAt(int f, int c) {
            MemoriasFtx1.Memoria m = lista.get(f);
            return switch (c) {
                case 0 -> nn(m.n());
                case 1 -> m.nombre();
                case 2 -> frecuencia(m.hz());
                case 3 -> MemoriasFtx1.modo(m.modo());
                case 4 -> donde(m.hz());
                case 5 -> otra(m);
                default -> MemoriasFtx1.subtono(m);
            };
        }
    };

    static void abrir(LibroGuardiaUI app) {
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        if (e == null || !MemoriasFtx1.tiene(e.modelo)) return;
        if (!e.directa()) { JOptionPane.showMessageDialog(app, "Para ver sus memorias hace falta la conexión directa, sin OmniRig:\nMi Estación → Mis emisoras → Editar.", "Memorias de la FTX-1", JOptionPane.PLAIN_MESSAGE); return; }
        if (abierta != null && abierta.isDisplayable()) {
            if (abierta.emisora.equals(e.nombre)) { abierta.setVisible(true); abierta.toFront(); return; }
            abierta.dispose();
        }
        abierta = new VentanaMemoriasFtx1(app, e);
        abierta.setVisible(true);
    }

    private static String nn(int n) { return String.format("%03d", n); }
    private static String frecuencia(long hz) { return String.format(Locale.GERMANY, "%,d", hz); }
    private static String donde(long hz) {
        int canal = ControlEmisora.canalCb(hz);
        return canal > 0 ? "CB, canal " + canal : ClustersDX.banda(hz);
    }
    private static String otra(MemoriasFtx1.Memoria m) { return m.tx() > 0 ? frecuencia(m.tx()) : m.rpt() == 1 ? "suma (RPT +)" : m.rpt() == 2 ? "resta (RPT −)" : ""; }
    private static String corta(MemoriasFtx1.Memoria m) {
        if (m == null || m.vacia()) return "vacía";
        String t = MemoriasFtx1.subtono(m), o = otra(m);
        return (m.nombre().isBlank() ? "" : m.nombre() + " · ") + frecuencia(m.hz()) + " " + MemoriasFtx1.modo(m.modo()) + (o.isEmpty() ? "" : " / " + o) + (t.isEmpty() || t.equals("sí") ? "" : " · " + t);
    }

    private VentanaMemoriasFtx1(LibroGuardiaUI app, ControlEmisora.EmisoraConfig e) {
        super(app, "Memorias de la " + ControlEmisora.modeloCorto(e.modelo), false);
        this.app = app;
        cat = app.cat;
        memorias = cat.memoriasFtx1;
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
        int[] an = {44, 124, 108, 78, 100, 116, 110};
        DefaultTableCellRenderer pinta = new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int f, int c) {
                super.getTableCellRendererComponent(t, v, sel, false, f, c);
                if (!sel) setForeground(c == 2 ? EstiloB26.AMBAR : CLARO);
                setHorizontalAlignment(c == 2 || c == 5 ? RIGHT : c == 0 ? CENTER : LEFT);
                setFont(new Font("Arial", c == 2 ? Font.BOLD : Font.PLAIN, 13));
                setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 8));
                return this;
            }
        };
        for (int i = 0; i < an.length; i++) { tabla.getColumnModel().getColumn(i).setPreferredWidth(an[i]); tabla.getColumnModel().getColumn(i).setCellRenderer(pinta); }
        tabla.getColumnModel().getColumn(0).setMaxWidth(54);
        tabla.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent x) { if (x.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(x)) ir(); } });
        tabla.getSelectionModel().addListSelectionListener(x -> botones());
        JScrollPane sp = new JScrollPane(tabla);
        sp.setPreferredSize(new Dimension(720, 400));
        todo.add(sp, BorderLayout.CENTER);

        JPanel acciones = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        acciones.setOpaque(false);
        bIr.setToolTipText("La emisora se pone en esa memoria, en el VFO que estés usando (también con doble clic)");
        bAhora.setToolTipText("Graba en una memoria de la emisora la frecuencia, el modo y el subtono que tiene ahora");
        bCambiar.setToolTipText("Cambia el nombre, la frecuencia, el modo… de la memoria elegida y lo graba en la emisora");
        bAnadir.setToolTipText("Añade las elegidas a las memorias de Bitácora 26, que valen para todas tus emisoras");
        bIr.addActionListener(x -> ir());
        bAhora.addActionListener(x -> grabarAhora());
        bCambiar.addActionListener(x -> cambiar());
        bAnadir.addActionListener(x -> anadir());
        for (JButton b : new JButton[]{bIr, bAhora, bCambiar, bAnadir}) acciones.add(b);
        estado.setFont(new Font("Arial", Font.BOLD, 13));
        JButton cerrar = new JButton("Cerrar");
        cerrar.addActionListener(x -> dispose());
        bGuardar.putClientProperty(EstiloB26.PRINCIPAL, Boolean.TRUE);
        bGuardar.setToolTipText("Apunta en un archivo todas las memorias como están ahora");
        bRecuperar.setToolTipText("Vuelve a dejar las memorias como estaban en una copia (antes enseña qué va a cambiar)");
        bGuardar.addActionListener(x -> guardarConTonos());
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
        setMinimumSize(new Dimension(720, 340));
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
        javax.swing.Timer q = new javax.swing.Timer(9000, x -> { if (mensaje.equals(t)) { mensaje = ""; if (isDisplayable()) refrescar(); } });
        q.setRepeats(false);
        q.start();
        refrescar();
    }

    private boolean guardadaSola = false;
    private void refrescar() {
        boolean con = cat.catConectado();
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        if (con && (e == null || !e.nombre.equals(emisora))) { dispose(); return; }      // se ha conectado otra emisora
        int van = memorias.sabidas();
        if (con && van == 0 && !memorias.leyendo() && !memorias.noContesta()) memorias.leerTodas();      // se ha vuelto a conectar
        List<MemoriasFtx1.Memoria> ya = memorias.llenas();
        if (!ya.equals(lista)) {
            Set<Integer> elegidas = new HashSet<>();
            for (MemoriasFtx1.Memoria m : elegidas()) elegidas.add(m.n());
            lista = ya;
            modelo.fireTableDataChanged();
            for (int i = 0; i < lista.size(); i++) if (elegidas.contains(lista.get(i).n())) tabla.addRowSelectionInterval(i, i);
        }
        if (con && memorias.completa() && !guardadaSola && !lista.isEmpty()) {
            guardadaSola = true;
            if (copias().isEmpty()) { guardar(true); return; }      // la primera vez, una copia sola: para poder volver a como estaban
        }
        if (!con) poner("Conecta la emisora (Conectar CAT) para ver sus memorias", NARANJA);
        else if (memorias.noContesta()) poner("La emisora no contesta a las memorias", NARANJA);
        else if (!mensaje.isEmpty()) poner(mensaje, colorMensaje);
        else if (!memorias.completa()) poner(van < MemoriasFtx1.CUANTAS ? "Leyendo las memorias… " + van + " de " + MemoriasFtx1.CUANTAS : "Mirando si ha cambiado algo en la emisora…", EstiloB26.AMBAR);
        else { File u = ultimaCopia(); poner(lista.isEmpty() ? "La emisora no tiene ninguna memoria grabada" : lista.size() + (lista.size() == 1 ? " memoria" : " memorias") + (u == null ? "" : " · copia del " + fechaDe(u).format(FECHA)), u == null ? EstiloB26.NOTA : VERDE_CLARO); }
        botones();
    }

    private List<MemoriasFtx1.Memoria> elegidas() { List<MemoriasFtx1.Memoria> r = new ArrayList<>(); for (int f : tabla.getSelectedRows()) if (f < lista.size()) r.add(lista.get(f)); return r; }
    private boolean haciendo = false;
    private void botones() {
        int n = tabla.getSelectedRowCount();
        boolean ya = cat.catConectado() && !haciendo, con = ya && memorias.completa();
        bIr.setEnabled(ya && n == 1);
        bAhora.setEnabled(ya && !memorias.noContesta());
        bCambiar.setEnabled(ya && n == 1);
        bAnadir.setEnabled(n > 0 && !haciendo);
        bGuardar.setEnabled(con && !lista.isEmpty());
        bRecuperar.setEnabled(con);
    }

    /** Lo que habla con la emisora va en un hilo aparte: aquí solo se dice cómo ha ido. */
    private void hacer(String mientras, Supplier<String> que, java.util.function.Consumer<String> despues) {
        String no = MemoriasFtx1.pega(cat);
        if (no != null) { decir(no, NARANJA); return; }
        haciendo = true;
        mensaje = mientras;
        colorMensaje = EstiloB26.AMBAR;
        refrescar();
        Thread t = new Thread(() -> {
            String mal;
            try { mal = que.get(); } catch (RuntimeException x) { mal = "No se ha podido: " + x.getMessage(); }
            String m = mal;
            SwingUtilities.invokeLater(() -> { haciendo = false; mensaje = ""; if (isDisplayable()) despues.accept(m); });
        }, "MemoriasFtx1");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------------ ir, grabar y cambiar
    private void ir() {
        if (!bIr.isEnabled()) return;
        String no = MemoriasFtx1.pega(cat);
        if (no != null) { decir(no, NARANJA); return; }
        MemoriasFtx1.Memoria m = elegidas().get(0);
        cat.irAMemoriaFtx1(m.n());
        decir("En la emisora, VFO " + (cat.enVfoB() ? "B" : "A") + ": memoria " + nn(m.n()) + " · " + corta(m), VERDE_CLARO);
    }

    /** La primera vez se explica que esto escribe en la emisora y cómo guardar antes sus memorias en la tarjeta. */
    private boolean sabido() {
        if ("SI".equals(LibroGuardiaUI.ConfigApp.get("MEMORIAS_FTX1_SABIDO", "NO"))) return true;
        JLabel t = new JLabel("<html><div style='width:360px'>Bitácora 26 va a <b>escribir en las memorias de la emisora</b>. Está hecho según el manual y aún <b>en pruebas</b>. Mientras graba, la emisora se mueve un momento y vuelve sola a donde estaba.<br><br>"
                + "Antes de la primera vez, guarda tus memorias en su tarjeta SD: en el menú de la emisora, <b>SD CARD → MEM LIST SAVE</b>. Así podrás volver a dejarlas como estaban.<br><br>"
                + "Y prueba primero con una memoria que esté vacía.</div></html>");
        Object[] op = {"Seguir", "Cancelar"};
        if (JOptionPane.showOptionDialog(this, t, "Grabar en la emisora", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[1]) != 0) return false;
        LibroGuardiaUI.ConfigApp.put("MEMORIAS_FTX1_SABIDO", "SI");
        return true;
    }

    private void grabarAhora() {
        if (!bAhora.isEnabled() || !sabido()) return;
        List<MemoriasFtx1.Memoria> l = elegidas();
        JTextField num = campo(String.valueOf(l.size() == 1 ? l.get(0).n() : Math.max(1, memorias.primeraLibre())), "[^0-9]", 3), nom = campo(l.size() == 1 ? l.get(0).nombre() : "", "[^\\x20-\\x7EáéíóúüñÁÉÍÓÚÜÑ]|;", MemoriasFtx1.LETRAS);
        JLabel que = new JLabel(app.txtFreqRx.getText() + " " + String.valueOf(app.cbModo.getSelectedItem()) + " (VFO " + (cat.enVfoB() ? "B" : "A") + ")");
        JPanel p = ficha(new JComponent[][]{{new JLabel("Se graba:"), que}, {new JLabel("En la memoria (1 a 999):"), num}, {new JLabel("Nombre (12 letras):"), nom}});
        Object[] op = {"Grabar en la emisora", "Cancelar"};
        while (true) {
            if (JOptionPane.showOptionDialog(this, p, "Grabar lo de ahora", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[0]) != 0) return;
            int n = num.getText().isBlank() ? 0 : Integer.parseInt(num.getText());
            if (n >= 1 && n <= MemoriasFtx1.CUANTAS) { if (!machaca(n)) return; MemoriasFtx1.Memoria habia = memorias.de(n); mandarAhora(n, nom.getText(), habia != null && !habia.vacia()); return; }
            JOptionPane.showMessageDialog(this, "El número de memoria va de 1 a 999.", "Grabar lo de ahora", JOptionPane.PLAIN_MESSAGE);
        }
    }
    private void mandarAhora(int n, String nombre, boolean encima) {
        long tx = cat.txConSplit();
        hacer("Grabando la memoria " + nn(n) + "…", () -> memorias.grabarLoDeAhora(n, nombre, tx, encima), mal -> decir(mal == null ? "Grabada la memoria " + nn(n) + ": " + corta(memorias.de(n)) : mal, mal == null ? VERDE_CLARO : NARANJA));
    }

    /** Si ya tenía algo, pregunta antes. */
    private boolean machaca(int n) {
        MemoriasFtx1.Memoria antes = memorias.de(n);
        if (antes == null || antes.vacia()) return true;
        Object[] op = {"Sí, cambiarla", "No"};
        return JOptionPane.showOptionDialog(this, "La memoria " + nn(n) + " ya tiene algo:\n" + corta(antes) + "\n\n¿La cambio?", "Memoria " + nn(n), JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[1]) == 0;
    }

    private void cambiar() {
        if (!bCambiar.isEnabled()) return;
        MemoriasFtx1.Memoria m = elegidas().get(0);
        if (m.faltaElTono()) { hacer("Leyendo el subtono…", () -> memorias.leerTonos(List.of(m.n())), mal -> { if (mal != null) decir(mal, NARANJA); else { refrescar(); fichaDe(memorias.de(m.n())); } }); return; }
        fichaDe(m);
    }
    private void fichaDe(MemoriasFtx1.Memoria m) {
        JTextField nom = campo(m.nombre(), "[^\\x20-\\x7EáéíóúüñÁÉÍÓÚÜÑ]|;", MemoriasFtx1.LETRAS), frec = campo(frecuencia(m.hz()), "[^0-9.,]", 12), otra = campo(m.tx() > 0 ? frecuencia(m.tx()) : "", "[^0-9.,]", 12);
        JComboBox<String> modos = new JComboBox<>(), tipo = new JComboBox<>(new String[]{"no", "al transmitir", "al transmitir y al recibir", "DCS"}), cual = new JComboBox<>();
        int este = 0;
        char modo = m.modo() == 'I' ? 'H' : m.modo();
        for (int i = 0; i < MemoriasFtx1.MODOS.length; i++) { modos.addItem(MemoriasFtx1.modo(MemoriasFtx1.MODOS[i])); if (MemoriasFtx1.MODOS[i] == modo) este = i; }
        modos.setSelectedIndex(este);
        modos.setMaximumRowCount(modos.getItemCount());
        int[] deTono = {0, 2, 1, 3};      // el orden de la lista → el número de la emisora
        for (int i = 0; i < deTono.length; i++) if (deTono[i] == m.tono()) tipo.setSelectedIndex(i);
        Runnable llenar = () -> {
            boolean dcs = tipo.getSelectedIndex() == 3;
            cual.removeAllItems();
            for (int t : dcs ? YaesuTodoModo.DCS : YaesuTodoModo.CTCSS) cual.addItem(dcs ? String.format("%03d", t) : YaesuTodoModo.hz(t) + " Hz");
            cual.setSelectedIndex(dcs ? 0 : 12);
            cual.setEnabled(tipo.getSelectedIndex() > 0);
        };
        llenar.run();
        if (m.cual() >= 0 && m.cual() < cual.getItemCount()) cual.setSelectedIndex(m.cual());
        tipo.addActionListener(x -> llenar.run());
        JCheckBox dos = new JCheckBox("Transmitir en otra frecuencia:", m.tx() > 0);
        otra.setEnabled(dos.isSelected());
        dos.addActionListener(x -> { otra.setEnabled(dos.isSelected()); if (dos.isSelected() && otra.getText().isBlank()) otra.setText(frec.getText()); });
        for (JComboBox<String> c : List.of(modos, tipo, cual)) EstiloB26.desplegable(c);
        JPanel p = ficha(new JComponent[][]{{new JLabel("Nombre (12 letras):"), nom}, {new JLabel("Frecuencia:"), frec}, {new JLabel("Modo:"), modos}, {dos, otra}, {new JLabel("Subtono (solo en FM):"), tipo}, {new JLabel("Cuál:"), cual}});
        JLabel nota = new JLabel("<html><div style='width:300px'>El filtro, el AGC y el preamplificador de esta memoria quedarán como los tenga ahora el VFO B (si solo cambias el nombre, no se tocan).</div></html>");
        nota.setFont(new Font("Arial", Font.PLAIN, 12));
        nota.setForeground(EstiloB26.NOTA);
        GridBagConstraints g = new GridBagConstraints();
        g.gridy = 6;
        g.gridwidth = 2;
        g.anchor = GridBagConstraints.WEST;
        g.insets = new Insets(8, 4, 2, 4);
        p.add(nota, g);
        String titulo = "Memoria " + nn(m.n());
        Object[] op = {"Grabar en la emisora", "Cancelar"};
        while (true) {
            if (JOptionPane.showOptionDialog(this, p, titulo, JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[0]) != 0) return;
            long a = ControlEmisora.herciosDeTexto(frec.getText()), b = dos.isSelected() ? ControlEmisora.herciosDeTexto(otra.getText()) : 0;
            if (a < 30_000 || a > 470_000_000 || dos.isSelected() && (b < 30_000 || b > 470_000_000)) { JOptionPane.showMessageDialog(this, "Escribe la frecuencia entera, por ejemplo 145.600.000.\nLa emisora va de 30 kHz a 470 MHz.", titulo, JOptionPane.PLAIN_MESSAGE); continue; }
            char c = MemoriasFtx1.MODOS[modos.getSelectedIndex()];
            int t = MemoriasFtx1.esFm(c) ? m.tono() > 3 && tipo.getSelectedIndex() == 0 ? m.tono() : deTono[tipo.getSelectedIndex()] : 0;
            MemoriasFtx1.Memoria q = new MemoriasFtx1.Memoria(m.n(), a, c == 'H' && m.modo() == 'I' ? 'I' : c, t, MemoriasFtx1.esFm(c) ? m.rpt() : 0, b == a ? 0 : b, MemoriasFtx1.limpio(nom.getText()), t >= 1 && t <= 3 ? cual.getSelectedIndex() : -1, m.clar());
            if (MemoriasFtx1.igual(q, m)) { decir("No hay nada que cambiar", EstiloB26.NOTA); return; }
            if (!sabido()) return;
            MemoriasFtx1.Memoria conSuNombre = new MemoriasFtx1.Memoria(q.n(), q.hz(), q.modo(), q.tono(), q.rpt(), q.tx(), m.nombre(), q.cual(), q.clar());
            boolean soloNombre = MemoriasFtx1.igual(conSuNombre, m);
            if (t == 3 && !soloNombre) {
                Object[] op2 = {"Grabarla sin DCS", "Cancelar"};
                if (JOptionPane.showOptionDialog(this, "La FTX-1 no deja grabar el DCS desde el ordenador:\nla memoria se quedaría sin él y habría que ponérselo en la emisora.", titulo, JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op2, op2[1]) != 0) return;
            }
            hacer("Grabando la memoria " + nn(m.n()) + "…", () -> soloNombre ? memorias.ponerNombre(m.n(), q.nombre()) : memorias.grabar(q),
                    mal -> decir(mal == null ? "Grabada la memoria " + nn(m.n()) + ": " + corta(memorias.de(m.n())) : mal, mal == null ? VERDE_CLARO : NARANJA));
            return;
        }
    }

    private static JPanel ficha(JComponent[][] f) {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 4, 5, 8);
        g.anchor = GridBagConstraints.WEST;
        for (int i = 0; i < f.length; i++) { g.gridy = i; for (int k = 0; k < 2; k++) { g.gridx = k; p.add(f[i][k], g); } }
        return p;
    }
    private static JTextField campo(String t, String fuera, int letras) {
        JTextField c = new JTextField(12);
        ((javax.swing.text.AbstractDocument) c.getDocument()).setDocumentFilter(new javax.swing.text.DocumentFilter() {
            @Override public void insertString(FilterBypass fb, int o, String x, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException { replace(fb, o, 0, x, a); }
            @Override public void replace(FilterBypass fb, int o, int n, String x, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException {
                String q = x == null ? "" : x.replaceAll(fuera, "");
                int cabe = letras - (fb.getDocument().getLength() - n);
                super.replace(fb, o, n, q.length() > cabe ? q.substring(0, Math.max(0, cabe)) : q, a);
            }
        });
        c.setText(t);
        EstiloB26.campo(c);
        return c;
    }

    // ------------------------------------------------------------------ a las memorias de Bitácora 26
    /** Los subtonos que falten se leen antes (la emisora pasa un momento por esas memorias en el VFO A). */
    private void conTonos(List<MemoriasFtx1.Memoria> l, Runnable luego) {
        List<Integer> faltan = new ArrayList<>();
        for (MemoriasFtx1.Memoria m : l) if (m.faltaElTono()) faltan.add(m.n());
        if (faltan.isEmpty() || MemoriasFtx1.pega(cat) != null) { luego.run(); return; }
        hacer("Leyendo " + (faltan.size() == 1 ? "un subtono…" : faltan.size() + " subtonos…"), () -> memorias.leerTonos(faltan), mal -> { refrescar(); luego.run(); });
    }
    private void anadir() {
        List<MemoriasFtx1.Memoria> cuales = elegidas();
        if (cuales.isEmpty()) return;
        conTonos(cuales, () -> {
            List<Memorias.Memoria> l = new ArrayList<>();
            for (MemoriasFtx1.Memoria e : cuales) {
                MemoriasFtx1.Memoria m = memorias.de(e.n());
                if (m == null || m.vacia()) m = e;
                int canal = ControlEmisora.canalCb(m.hz());
                Memorias.Memoria x = new Memorias.Memoria(!m.nombre().isBlank() ? m.nombre().toUpperCase(Locale.ROOT) : canal > 0 ? "CANAL " + canal + " DE CB" : "MEMORIA " + nn(m.n()) + " DE LA FTX-1", m.hz(), RigDirecto.modoYaesu(m.modo()));
                x.rep = MemoriasFtx1.repetidor(m);
                l.add(x);
            }
            int n = Memorias.anadirVarias(l), ya = l.size() - n;
            decir((n == 0 ? "Ya las tenías todas" : n == 1 ? "Añadida 1 a tus memorias" : "Añadidas " + n + " a tus memorias") + (n > 0 && ya > 0 ? " · " + ya + " ya " + (ya == 1 ? "la" : "las") + " tenías" : ""), VERDE_CLARO);
        });
    }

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

    private void guardarConTonos() { if (bGuardar.isEnabled()) conTonos(lista, () -> guardar(false)); }
    private void guardar(boolean sola) {
        LocalDateTime ya = LocalDateTime.now();
        StringBuilder sb = new StringBuilder("# Bitácora 26 · memorias de la emisora " + emisora + " (Yaesu FTX-1)\r\n# Copia del " + ya.format(FECHA) + (sola ? " (la primera, hecha sola)" : "") + "\r\n");
        List<MemoriasFtx1.Memoria> l = memorias.llenas();
        for (MemoriasFtx1.Memoria m : l) sb.append(m.copia()).append("\r\n");
        try {
            File d = VentanaMenus.carpetaCopias();
            d.mkdirs();
            java.nio.file.Files.write(new File(d, prefijo() + ya.format(EN_NOMBRE) + ".txt").toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
            decir((sola ? "Primera copia guardada sola: " : "Copia guardada: ") + l.size() + (l.size() == 1 ? " memoria" : " memorias"), VERDE_CLARO);
        } catch (Exception ex) { decir("No se ha podido guardar la copia: " + ex.getMessage(), NARANJA); }
    }

    static Map<Integer, MemoriasFtx1.Memoria> leerCopia(File f) throws Exception {
        Map<Integer, MemoriasFtx1.Memoria> r = new TreeMap<>();
        for (String l : new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).split("\\R")) { MemoriasFtx1.Memoria m = MemoriasFtx1.deCopia(l); if (m != null && m.n() >= 1) r.put(m.n(), m); }
        return r;
    }

    private void recuperar() {
        if (!bRecuperar.isEnabled()) return;
        List<File> l = copias();
        File cual = null;
        if (!l.isEmpty()) {
            JList<File> ls = new JList<>(l.toArray(new File[0]));
            ls.setCellRenderer((x, v, i, sel, foco) -> {
                JLabel t = new JLabel(fechaDe(v).format(FECHA));
                t.setOpaque(true);
                t.setBackground(sel ? EstiloB26.AMBAR : EstiloB26.CAMPO);
                t.setForeground(sel ? EstiloB26.OSCURO : EstiloB26.TEXTO);
                t.setFont(new Font("Arial", Font.BOLD, 13));
                t.setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
                return t;
            });
            ls.setBackground(EstiloB26.CAMPO);
            ls.setSelectedIndex(0);
            JScrollPane sp = new JScrollPane(ls);
            sp.setPreferredSize(new Dimension(260, 200));
            JPanel p = new JPanel(new BorderLayout(0, 8));
            p.add(new JLabel("¿Qué copia quieres recuperar?"), BorderLayout.NORTH);
            p.add(sp, BorderLayout.CENTER);
            Object[] op = {"Seguir", "Elegir otro archivo…", "Cancelar"};
            int r = JOptionPane.showOptionDialog(this, p, "Recuperar una copia de las memorias", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[0]);
            if (r == 0) cual = ls.getSelectedValue();
            else if (r != 1) return;
        }
        if (cual == null) {
            JFileChooser fc = new JFileChooser(VentanaMenus.carpetaCopias().isDirectory() ? VentanaMenus.carpetaCopias() : null);
            fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Copias de las memorias (.txt)", "txt"));
            if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
            cual = fc.getSelectedFile();
        }
        List<MemoriasFtx1.Memoria> cambian = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        int deMas = 0;
        try {
            Map<Integer, MemoriasFtx1.Memoria> copia = leerCopia(cual);
            if (copia.isEmpty()) { decir("Ese archivo no es una copia de las memorias", NARANJA); return; }
            for (MemoriasFtx1.Memoria m : copia.values()) {
                MemoriasFtx1.Memoria ahora = memorias.de(m.n());
                if (ahora == null || MemoriasFtx1.igual(ahora, m)) continue;
                cambian.add(m);
                sb.append(nn(m.n())).append(":  ").append(corta(ahora)).append("  →  ").append(corta(m)).append('\n');
            }
            for (MemoriasFtx1.Memoria m : lista) if (!copia.containsKey(m.n())) deMas++;
        } catch (Exception ex) { decir("No se puede leer: " + ex.getMessage(), NARANJA); return; }
        if (cambian.isEmpty()) { decir("La emisora ya tiene las memorias de esa copia", VERDE_CLARO); return; }
        if (!sabido()) return;
        JTextArea que = new JTextArea(sb.toString().stripTrailing(), Math.min(14, cambian.size() + 1), 50);
        que.setEditable(false);
        que.setFont(new Font("Arial", Font.PLAIN, 13));
        que.setBackground(EstiloB26.CAMPO);
        que.setForeground(EstiloB26.TEXTO);
        que.setCaretPosition(0);
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.add(new JLabel(cambian.size() == 1 ? "Va a cambiar una memoria:" : "Van a cambiar " + cambian.size() + " memorias:"), BorderLayout.NORTH);
        p.add(new JScrollPane(que), BorderLayout.CENTER);
        if (deMas > 0) p.add(new JLabel((deMas == 1 ? "Hay una que no estaba" : "Hay " + deMas + " que no estaban") + " en la copia: se queda" + (deMas == 1 ? "" : "n") + " como está" + (deMas == 1 ? "" : "n") + "."), BorderLayout.SOUTH);
        Object[] op = {cambian.size() == 1 ? "Recuperar 1 memoria" : "Recuperar " + cambian.size() + " memorias", "Cancelar"};
        if (JOptionPane.showOptionDialog(this, p, "Recuperar una copia de las memorias", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[1]) != 0) return;
        List<String> mal = new ArrayList<>();
        hacer("Recuperando…", () -> {
            int i = 0;
            for (MemoriasFtx1.Memoria m : cambian) {
                int k = ++i;
                SwingUtilities.invokeLater(() -> { mensaje = "Recuperando… " + k + " de " + cambian.size(); refrescar(); });
                String x = MemoriasFtx1.pega(cat);
                if (x == null) x = memorias.grabar(m);
                if (x == null) continue;
                mal.add(nn(m.n()));
                if (mal.size() >= 3 && mal.size() == k) return "La emisora no las acepta (" + x + ")";      // las tres primeras mal: no se sigue
            }
            return mal.isEmpty() ? null : "Puestas " + (cambian.size() - mal.size()) + " de " + cambian.size() + ". Mira en la emisora: " + String.join(", ", mal);
        }, x -> decir(x == null ? (cambian.size() == 1 ? "Recuperada 1 memoria" : "Recuperadas " + cambian.size() + " memorias") : x, x == null ? VERDE_CLARO : NARANJA));
    }
}
