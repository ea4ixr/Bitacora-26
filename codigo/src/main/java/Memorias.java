// 2.49: «Memorias de frecuencia» (idea aprobada por Javier, 25-dic-2026).
import java.awt.*;
import java.awt.event.*;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import javax.swing.*;

/** Las frecuencias de cada uno, con su nombre y su modo. Valen para todas las emisoras y también sin CAT. Se guardan en la configuración (viajan a mis otros ordenadores). */
final class Memorias extends JDialog {
    private static final String CLAVE = "MEMORIAS";
    private static final Color VERDE_CLARO = new Color(75, 227, 106), NARANJA = new Color(255, 170, 90), CLARO = new Color(230, 238, 252), RAYA = new Color(43, 57, 80);
    private static final int[] MODOS = {ControlEmisora.MODO_LSB, ControlEmisora.MODO_USB, ControlEmisora.MODO_CW, ControlEmisora.MODO_AM, ControlEmisora.MODO_FM, ControlEmisora.MODO_DATOS};

    static final class Memoria {
        String nombre;
        long hz;
        int modo;
        String rep = "";      // repetidor y subtono (YaesuTodoModo), si lo lleva
        Memoria(String nombre, long hz, int modo) { this.nombre = nombre; this.hz = hz; this.modo = modo; }
    }

    static List<Memoria> leer() {
        List<Memoria> r = new ArrayList<>();
        String t = LibroGuardiaUI.ConfigApp.get(CLAVE, null);
        if (t == null) return new ArrayList<>(List.of(new Memoria("CANAL 19 DE CB", 27_185_000, ControlEmisora.MODO_AM), new Memoria("CANAL 9 DE CB (EMERGENCIAS)", 27_065_000, ControlEmisora.MODO_AM),
                new Memoria("FT8 EN 20 METROS", 14_074_000, ControlEmisora.MODO_DATOS), new Memoria("BALIZAS EN 20 METROS", 14_100_000, ControlEmisora.MODO_CW),
                new Memoria("EMERGENCIAS EN 40 METROS", 7_110_000, ControlEmisora.MODO_LSB)));
        for (String l : t.split("\\|")) {
            String[] c = l.split(";", -1);
            try {
                if (c.length < 3) continue;
                Memoria m = new Memoria(URLDecoder.decode(c[0], StandardCharsets.UTF_8), Long.parseLong(c[1]), Integer.parseInt(c[2]));
                if (c.length > 3) m.rep = URLDecoder.decode(c[3], StandardCharsets.UTF_8);
                r.add(m);
            }
            catch (IllegalArgumentException estropeada) { System.err.println("[Memorias] una no se entiende: " + estropeada); }
        }
        return r;
    }
    static void guardar(List<Memoria> l) {
        StringBuilder sb = new StringBuilder();
        for (Memoria m : l) sb.append(sb.isEmpty() ? "" : "|").append(URLEncoder.encode(m.nombre, StandardCharsets.UTF_8)).append(';').append(m.hz).append(';').append(m.modo)
                .append(m.rep.isEmpty() ? "" : ";" + URLEncoder.encode(m.rep, StandardCharsets.UTF_8));
        LibroGuardiaUI.ConfigApp.put(CLAVE, sb.toString());
    }

    // ------------------------------------------------------------------ la ventana
    private static Memorias abierta;
    private final LibroGuardiaUI app;
    private final ControlEmisora cat;
    private final List<Memoria> lista = leer();
    private final List<Fila> filas = new ArrayList<>();
    private final PantallaVfo.Cifras cifras = new PantallaVfo.Cifras();
    private final JLabel modo = new JLabel(" ", SwingConstants.CENTER), estado = new JLabel(" ");
    private final JPanel cuerpo = new JPanel();
    private final JScrollPane barra;
    private final javax.swing.Timer repaso;

    static void abrir(LibroGuardiaUI app) {
        if (abierta == null || !abierta.isDisplayable()) abierta = new Memorias(app);
        abierta.setVisible(true);
        abierta.toFront();
    }

    private Memorias(LibroGuardiaUI app) {
        super(app, "Memorias de frecuencia", false);
        this.app = app;
        cat = app.cat;
        JPanel todo = new JPanel(new BorderLayout(0, 10));
        todo.setBackground(EstiloB26.FONDO);
        todo.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));

        JPanel lcd = new JPanel(new BorderLayout(12, 0));
        lcd.setBackground(new Color(11, 16, 24));
        lcd.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(70, 90, 120)), BorderFactory.createEmptyBorder(8, 14, 8, 14)));
        cifras.setFont(new Font("Consolas", Font.BOLD, 34));
        cifras.setForeground(EstiloB26.AMBAR);
        cifras.setPreferredSize(new Dimension(230, 42));
        modo.setFont(new Font("Arial", Font.BOLD, 14));
        modo.setForeground(new Color(255, 217, 212));
        modo.setPreferredSize(new Dimension(74, 28));
        modo.setBorder(BorderFactory.createLineBorder(new Color(255, 90, 74), 1, true));
        JPanel m = new JPanel(new GridBagLayout());
        m.setOpaque(false);
        m.add(modo);
        lcd.add(cifras, BorderLayout.WEST);
        lcd.add(m, BorderLayout.EAST);
        todo.add(lcd, BorderLayout.NORTH);

        cuerpo.setLayout(new BoxLayout(cuerpo, BoxLayout.Y_AXIS));
        cuerpo.setBackground(EstiloB26.FONDO);
        JPanel arriba = new ControlEmisora.PanelAnchoVentana();
        arriba.setLayout(new BorderLayout());
        arriba.setBackground(EstiloB26.FONDO);
        arriba.add(cuerpo, BorderLayout.NORTH);
        barra = new JScrollPane(arriba, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        barra.setBorder(BorderFactory.createLineBorder(EstiloB26.LINEA));
        barra.getViewport().setBackground(EstiloB26.FONDO);
        barra.getVerticalScrollBar().setUnitIncrement(18);
        barra.setPreferredSize(new Dimension(620, 330));
        barra.setColumnHeaderView(cabecera());
        todo.add(barra, BorderLayout.CENTER);

        estado.setFont(new Font("Arial", Font.BOLD, 13));
        JButton cerrar = new JButton("Cerrar"), anadir = new JButton("Añadir la de ahora");
        cerrar.addActionListener(e -> dispose());
        anadir.putClientProperty(EstiloB26.PRINCIPAL, Boolean.TRUE);
        anadir.setToolTipText("Guarda la frecuencia y el modo que hay ahora en la pantalla, con el nombre que quieras");
        anadir.addActionListener(e -> anadir());
        JPanel bs = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        bs.setOpaque(false);
        bs.add(cerrar);
        bs.add(anadir);
        JPanel abajo = new JPanel(new BorderLayout(10, 0));
        abajo.setOpaque(false);
        abajo.add(estado, BorderLayout.CENTER);
        abajo.add(bs, BorderLayout.EAST);
        todo.add(abajo, BorderLayout.SOUTH);
        setContentPane(todo);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        montar();
        repaso = new javax.swing.Timer(400, e -> verAhora());
        repaso.start();
        verAhora();
        pack();
        setMinimumSize(new Dimension(470, 320));
        setLocationRelativeTo(app);
    }

    @Override public void dispose() {
        repaso.stop();
        if (abierta == this) abierta = null;
        super.dispose();
    }

    private void decir(String t, Color c) { estado.setText(t); estado.setForeground(c); estado.setToolTipText(t); }

    // ------------------------------------------------------------------ la lista
    /** Nombre (lo que quede), frecuencia, modo y botones: los anchos, iguales en la cabecera y en las filas. */
    private static JPanel columnas(JComponent nombre, JComponent frec, JComponent mod, JComponent botones) {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.BOTH;
        c.weighty = 1;
        c.insets = new Insets(0, 10, 0, 0);
        c.weightx = 1;
        nombre.setPreferredSize(new Dimension(60, 24));
        p.add(nombre, c);
        c.weightx = 0;
        frec.setPreferredSize(new Dimension(98, 24));
        p.add(frec, c);
        mod.setPreferredSize(new Dimension(48, 24));
        p.add(mod, c);
        c.insets = new Insets(0, 6, 0, 6);
        botones.setPreferredSize(new Dimension(156, 30));
        p.add(botones, c);
        return p;
    }

    private JComponent cabecera() {
        JPanel p = columnas(titulo("Nombre"), titulo("Frecuencia"), titulo("Modo"), titulo(""));
        p.setBackground(new Color(34, 48, 74));
        p.setPreferredSize(new Dimension(100, 30));
        return p;
    }
    private static JLabel titulo(String t) {
        JLabel l = new JLabel(t);
        l.setFont(new Font("Arial", Font.BOLD, 13));
        l.setForeground(EstiloB26.AMBAR);
        return l;
    }

    private final class Fila {
        final Memoria m;
        final JLabel n, f, o;
        final JButton ir = new JButton("IR");
        final JPanel panel;
        Fila(Memoria m) {
            this.m = m;
            n = letra(m.rep.isEmpty() ? m.nombre : "<html><nobr>" + m.nombre.replace("&", "&amp;").replace("<", "&lt;") + " &nbsp;<span style='color:#8fa6c8;font-size:9px'>" + YaesuTodoModo.decir(m.rep) + "</span></nobr></html>");
            f = letra(String.format(Locale.GERMANY, "%,d", m.hz));
            o = letra(ControlEmisora.nombreModo(m.modo));
            n.setToolTipText(m.nombre + (m.rep.isEmpty() ? "" : " · repetidor y subtono: " + YaesuTodoModo.decir(m.rep)));
            f.setForeground(EstiloB26.AMBAR);
            ir.setUI(new ControlEmisora.BotonEmisoraUI());
            ir.setFont(new Font("Arial", Font.BOLD, 13));
            ir.setFocusable(false);
            ir.setPreferredSize(new Dimension(48, 26));
            ir.setToolTipText("Ir a " + f.getText() + " en " + o.getText());
            ir.addActionListener(e -> ir(m));
            JPanel b = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 1));
            b.setOpaque(false);
            b.add(ir);
            b.add(VentanaAjustes.icono(EstiloB26.Dibujo.LAPIZ, "Cambiar el nombre, la frecuencia o el modo", e -> cambiar(m)));
            b.add(VentanaAjustes.icono(EstiloB26.Dibujo.PAPELERA, "Borrar esta memoria", e -> borrar(m)));
            panel = columnas(n, f, o, b);
            panel.setBackground(EstiloB26.FONDO);
            panel.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, RAYA));
            panel.setPreferredSize(new Dimension(100, 38));
            panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
            n.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) ir(m); } });
        }
        private JLabel letra(String t) { JLabel l = new JLabel(t); l.setFont(new Font("Arial", Font.BOLD, 13)); l.setForeground(CLARO); return l; }
    }

    private void montar() {
        cuerpo.removeAll();
        filas.clear();
        for (Memoria m : lista) { Fila f = new Fila(m); filas.add(f); cuerpo.add(f.panel); }
        if (lista.isEmpty()) {
            JLabel l = new JLabel("Todavía no hay ninguna. Pon una frecuencia y pulsa «Añadir la de ahora».", SwingConstants.CENTER);
            l.setForeground(EstiloB26.NOTA);
            l.setBorder(BorderFactory.createEmptyBorder(26, 8, 26, 8));
            l.setAlignmentX(0.5f);
            cuerpo.add(l);
        }
        cuerpo.revalidate();
        cuerpo.repaint();
        if (repaso != null) verAhora();
    }

    private static boolean esEsa(Memoria m, long hz, int modo) {
        String a = ControlEmisora.nombreModo(m.modo), b = ControlEmisora.nombreModo(modo);
        return Math.abs(m.hz - hz) < 10 && (a.equals(b) || a.equals("DATA") && modo == ControlEmisora.modoParaDatos(ControlEmisora.emisoraActiva()));
    }

    private void verAhora() {
        long hz = cat.dialParaCq();
        int mo = cat.modoDeAhora();
        cifras.poner(hz);
        String t = ControlEmisora.nombreModo(mo);
        if (!t.equals(modo.getText())) modo.setText(t.isEmpty() ? "—" : t);
        for (Fila f : filas) {
            boolean si = esEsa(f.m, hz, mo);
            if (si == Boolean.TRUE.equals(f.ir.getClientProperty(ControlEmisora.BotonEmisoraUI.EN_USO))) continue;
            f.ir.putClientProperty(ControlEmisora.BotonEmisoraUI.EN_USO, si ? Boolean.TRUE : null);
            f.n.setForeground(si ? EstiloB26.AMBAR : CLARO);
            f.ir.repaint();
        }
    }

    private void ir(Memoria m) {
        if (cat.transmiteEnPantalla()) { decir("Está transmitiendo: espera a que acabe", NARANJA); return; }
        if (!m.rep.isEmpty() && cat.todoModo.enUso()) {
            Ajustes.poner(cat, Ajustes.deMemoria(m.nombre, m.hz, m.modo, m.rep), t -> decir("En la emisora: " + m.nombre + " · " + YaesuTodoModo.decir(m.rep), VERDE_CLARO), t -> decir(t, NARANJA));
            return;
        }
        cat.irA(m.hz, m.modo == ControlEmisora.MODO_DATOS ? ControlEmisora.modoParaDatos(ControlEmisora.emisoraActiva()) : m.modo);
        decir(cat.catConectado() ? "En la emisora: " + m.nombre : "En la pantalla: " + m.nombre + " (sin CAT)", VERDE_CLARO);
        verAhora();
    }

    // ------------------------------------------------------------------ añadir, cambiar y borrar
    private void anadir() {
        long hz = cat.dialParaCq();
        int mo = cat.modoDeAhora();
        String[] rep = cat.todoModo.ahora();
        Memoria n = new Memoria("", hz, mo);
        if (rep != null) n.rep = rep[0];
        for (Memoria m : lista) if (hz > 0 && esEsa(m, hz, mo) && m.rep.equals(n.rep)) { decir("Esa ya la tienes: " + m.nombre, NARANJA); return; }
        if (!ficha(n, "Nueva memoria")) return;
        lista.add(0, n);
        guardar(lista);
        montar();
        barra.getVerticalScrollBar().setValue(0);
        decir("Añadida: " + n.nombre, VERDE_CLARO);
    }

    private void cambiar(Memoria m) {
        if (!ficha(m, "Cambiar la memoria")) return;
        guardar(lista);
        montar();
        decir("Guardada: " + m.nombre, VERDE_CLARO);
    }

    private void borrar(Memoria m) {
        Object[] op = {"Sí, borrarla", "No"};
        if (JOptionPane.showOptionDialog(this, "¿Borro la memoria «" + m.nombre + "»?", "Borrar una memoria", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[1]) != 0) return;
        lista.remove(m);
        guardar(lista);
        montar();
        decir("Borrada: " + m.nombre, VERDE_CLARO);
    }

    /** Nombre, frecuencia y modo. Devuelve false si se cancela. */
    private boolean ficha(Memoria m, String titulo) {
        JTextField nombre = new JTextField(m.nombre, 22), frec = new JTextField(m.hz > 0 ? String.format(Locale.GERMANY, "%,d", m.hz) : "", 12);
        ((javax.swing.text.AbstractDocument) nombre.getDocument()).setDocumentFilter(new Mayusculas(40));
        ((javax.swing.text.AbstractDocument) frec.getDocument()).setDocumentFilter(new javax.swing.text.DocumentFilter() {
            @Override public void insertString(FilterBypass fb, int o, String t, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException { replace(fb, o, 0, t, a); }
            @Override public void replace(FilterBypass fb, int o, int n, String t, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException { super.replace(fb, o, n, t == null ? "" : t.replaceAll("[^0-9.,]", ""), a); }
        });
        JComboBox<String> modos = new JComboBox<>();
        for (int x : MODOS) modos.addItem(ControlEmisora.nombreModo(x));
        String suyo = ControlEmisora.nombreModo(m.modo);
        modos.setSelectedItem(suyo.startsWith("CW") ? "CW" : suyo.startsWith("DATA") ? "DATA" : suyo.isEmpty() ? "USB" : suyo);
        EstiloB26.campo(nombre);
        EstiloB26.campo(frec);
        EstiloB26.desplegable(modos);
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 4, 5, 8);
        g.anchor = GridBagConstraints.WEST;
        String[] que = {"Nombre:", "Frecuencia:", "Modo:"};
        JComponent[] c = {nombre, frec, modos};
        for (int i = 0; i < 3; i++) { g.gridy = i; g.gridx = 0; p.add(new JLabel(que[i]), g); g.gridx = 1; p.add(c[i], g); }
        JCheckBox conRep = new JCheckBox(YaesuTodoModo.decir(m.rep), true);
        if (!m.rep.isEmpty()) { g.gridy = 3; g.gridx = 0; p.add(new JLabel("Repetidor:"), g); g.gridx = 1; p.add(conRep, g); }
        nombre.addAncestorListener(new javax.swing.event.AncestorListener() {      // que se pueda escribir el nombre directamente
            @Override public void ancestorAdded(javax.swing.event.AncestorEvent e) { SwingUtilities.invokeLater(nombre::requestFocusInWindow); }
            @Override public void ancestorRemoved(javax.swing.event.AncestorEvent e) { }
            @Override public void ancestorMoved(javax.swing.event.AncestorEvent e) { }
        });
        Object[] op = {"Guardar", "Cancelar"};
        while (true) {
            if (JOptionPane.showOptionDialog(this, p, titulo, JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[0]) != 0) return false;
            long hz = ControlEmisora.herciosDeTexto(frec.getText());
            String n = nombre.getText().trim();
            if (n.isEmpty()) { JOptionPane.showMessageDialog(this, "Escribe un nombre.", titulo, JOptionPane.PLAIN_MESSAGE); continue; }
            if (hz < 100_000 || hz > 470_000_000) { JOptionPane.showMessageDialog(this, "Escribe la frecuencia, por ejemplo 7.100.000", titulo, JOptionPane.PLAIN_MESSAGE); continue; }
            m.nombre = n;
            m.hz = hz;
            if (!conRep.isSelected()) m.rep = "";
            int elegido = MODOS[modos.getSelectedIndex()];
            if (!ControlEmisora.nombreModo(m.modo).startsWith(ControlEmisora.nombreModo(elegido))) m.modo = elegido;      // CW-R y DATA-L se quedan como estaban
            return true;
        }
    }

    /** Las tablas se escriben en mayúsculas. */
    static final class Mayusculas extends javax.swing.text.DocumentFilter {
        private final int maximo;
        Mayusculas(int maximo) { this.maximo = maximo; }
        @Override public void insertString(FilterBypass fb, int o, String t, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException { replace(fb, o, 0, t, a); }
        @Override public void replace(FilterBypass fb, int o, int n, String t, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException {
            String x = t == null ? "" : t.toUpperCase().replaceAll("[\\r\\n\\t]", " ");
            int cabe = maximo - (fb.getDocument().getLength() - n);
            super.replace(fb, o, n, x.length() > cabe ? x.substring(0, Math.max(0, cabe)) : x, a);
        }
    }
}
