// 2.45: un solo estilo para todas las ventanas (Javier, 23-dic-2026): franja ámbar, recuadros, botón principal verde y botones a la derecha.
import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;

/**
 * Viste las ventanas justo antes de que se vean. Solo cambia el aspecto: no toca lo que hace cada botón ni cada campo.
 * No se aplica a la pantalla principal ni a los paneles de trabajo (DIGITALES, CW, RTTY, Cluster, Aprender CW).
 * 2.48: también Diseñar mi QSL y, con ventana(), el generador de diplomas y el mapa de mis contactos (que no son JDialog).
 */
final class EstiloB26 {
    private EstiloB26() { }

    static final Color FONDO = LibroGuardiaUI.TEMA_FONDO, CAMPO = new Color(15, 22, 34), LINEA = new Color(58, 71, 96),
            AMBAR = LibroGuardiaUI.TEMA_AMBAR, TEXTO = LibroGuardiaUI.TEMA_TEXTO, NOTA = new Color(159, 176, 201),
            VERDE = new Color(34, 139, 34), ROJO = new Color(90, 31, 26), OSCURO = new Color(20, 28, 40);
    /** Ventana o panel que ya lleva su franja, o que no la quiere. */
    static final String SIN_FRANJA = "b26.sinFranja";
    /** Botón que manda en su ventana (sale en verde), si no se ve solo. */
    static final String PRINCIPAL = "b26.principal";
    private static final String VESTIDO = "b26.vestido";

    static void instalar() { UIManager.put("RootPaneUI", RaizUI.class.getName()); UIManager.put(RaizUI.class.getName(), RaizUI.class); }

    /** Se entera de que una ventana va a salir antes de que se mida y se vea. */
    public static final class RaizUI extends javax.swing.plaf.metal.MetalRootPaneUI {
        private final HierarchyListener avisar = e -> {
            if ((e.getChangeFlags() & HierarchyEvent.DISPLAYABILITY_CHANGED) == 0 || !(e.getComponent() instanceof JRootPane rp) || !rp.isDisplayable()) return;
            try { vestir(rp); } catch (Throwable t) { System.err.println("[Estilo] " + t); }   // si algo falla, la ventana sale como siempre
        };
        public static javax.swing.plaf.ComponentUI createUI(JComponent c) { return new RaizUI(); }
        @Override public void installUI(JComponent c) { super.installUI(c); c.addHierarchyListener(avisar); }
        @Override public void uninstallUI(JComponent c) { c.removeHierarchyListener(avisar); super.uninstallUI(c); }
    }

    private static boolean seViste(Window w) {
        if (!(w instanceof JDialog)) return false;
        return !(w instanceof AprenderCw);
    }

    /** 2.48: el alto que queda libre en la pantalla. En las pequeñas (portátiles) las ventanas grandes van sin franja. */
    static int altoPantalla() { return GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().height; }

    /** 2.48: una ventana que no es un cuadro de diálogo (el generador de diplomas, el mapa): los mismos campos y listas, y su franja si cabe. */
    static void ventana(JFrame f, String titulo) {
        Container cp = f.getContentPane();
        f.getRootPane().putClientProperty(VESTIDO, true);
        aplicar(cp);
        if (altoPantalla() < 860) return;
        JPanel arriba = new JPanel(new BorderLayout());
        arriba.setOpaque(false);
        arriba.setBorder(BorderFactory.createEmptyBorder(12, 14, 0, 14));
        arriba.add(franja(titulo.toUpperCase()), BorderLayout.CENTER);
        JPanel todo = new JPanel(new BorderLayout());
        todo.setBackground(FONDO);
        f.setContentPane(todo);
        todo.add(arriba, BorderLayout.NORTH);
        todo.add(cp, BorderLayout.CENTER);
    }

    /** 2.48: lo que no se debe vestir (el lienzo de un diploma: sus letras y colores son del diseño). */
    static void noTocar(JComponent c) { c.putClientProperty(VESTIDO, true); }

    private static void vestir(JRootPane rp) {
        Window w = SwingUtilities.getWindowAncestor(rp);
        if (w == null || !seViste(w) || rp.getClientProperty(VESTIDO) != null) return;
        if (Boolean.TRUE.equals(rp.getClientProperty("b26.noVestir"))) return;
        rp.putClientProperty(VESTIDO, true);
        Container cp = rp.getContentPane();
        JOptionPane op = buscar(cp, JOptionPane.class);
        if (buscar(cp, JFileChooser.class) == null) botones(rp, cp, op);
        if (op != null) recuadrarFormulario(op);
        margen(cp);
        aplicar(cp);
        ponerFranja(rp, (JDialog) w, op);
        if (op != null) queQuepa(rp, op);
    }

    private static <T> T buscar(Component c, Class<T> k) {
        if (k.isInstance(c)) return k.cast(c);
        if (c instanceof Container x) for (Component h : x.getComponents()) { T r = buscar(h, k); if (r != null) return r; }
        return null;
    }

    private static void todos(Container c, List<Component> r) { for (Component h : c.getComponents()) { r.add(h); if (h instanceof Container x) todos(x, r); } }

    // ------------------------------------------------------------------ franja y recuadros
    /** Franja ámbar redondeada con texto negro: el nombre de la ventana (o de un bloque dentro de ella). */
    static JComponent franja(String texto) {
        JLabel l = new JLabel(texto) {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(AMBAR);
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                g.dispose();
                super.paintComponent(g0);
            }
        };
        l.setFont(new Font("Arial", Font.BOLD, 14));
        l.setForeground(OSCURO);
        l.setBorder(BorderFactory.createEmptyBorder(7, 14, 7, 14));
        l.putClientProperty(VESTIDO, true);
        return l;
    }

    private static void ponerFranja(JRootPane rp, JDialog d, JOptionPane op) {
        Container cp = rp.getContentPane();
        String t = d.getTitle() == null ? "" : d.getTitle().replace(" · Bitácora 26", "").trim();
        if (t.isEmpty() || tieneMarca(cp) || buscar(cp, JFileChooser.class) != null || buscar(cp, JColorChooser.class) != null) return;
        if (op != null && !esFormulario(op)) return;   // los avisos cortos, sin franja
        // En pantallas pequeñas, si la ventana ya las llena, la franja no cabe: se queda sin ella
        int alto = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().height;
        if (Math.max(d.getHeight(), cp.getPreferredSize().height) + 90 > alto) return;
        JPanel arriba = new JPanel(new BorderLayout());
        arriba.setOpaque(false);
        arriba.setBorder(BorderFactory.createEmptyBorder(12, 14, 0, 14));
        JLabel f = (JLabel) franja(t.toUpperCase());
        arriba.add(f, BorderLayout.CENTER);
        JPanel todo = new JPanel(new BorderLayout());
        todo.setBackground(FONDO);
        rp.setContentPane(todo);
        todo.add(arriba, BorderLayout.NORTH);
        todo.add(cp, BorderLayout.CENTER);
        if (d.getHeight() > 60) d.setSize(d.getWidth(), d.getHeight() + arriba.getPreferredSize().height);   // las de tamaño fijo crecen lo que ocupa
        d.addPropertyChangeListener("title", e -> f.setText(String.valueOf(d.getTitle()).toUpperCase()));
    }

    /** Lo que va pegado al borde de la ventana (tablas, listas, textos) se separa un poco. */
    private static void margen(Container cp) {
        if (!(cp instanceof JPanel p) || !(p.getLayout() instanceof BorderLayout) || (p.getBorder() != null && p.getBorder().getBorderInsets(p).left > 0)) return;
        for (Component h : p.getComponents()) {
            if (!(h instanceof JScrollPane || h instanceof JSplitPane || h instanceof JLabel)) continue;
            if (h instanceof JLabel l && l.getInsets().left > 5) continue;
            p.setBorder(BorderFactory.createEmptyBorder(10, 14, 10, 14));
            return;
        }
        Component sur = ((BorderLayout) p.getLayout()).getLayoutComponent(BorderLayout.SOUTH);   // la fila de botones, tampoco pegada
        if (sur instanceof JPanel s && s.getLayout() instanceof FlowLayout && s.getInsets().right < 5) s.setBorder(BorderFactory.createEmptyBorder(4, 9, 7, 9));
    }

    /** Si no cabe en la pantalla (portátiles), lo de dentro se desplaza con su barra y los botones se quedan siempre a la vista. */
    private static void queQuepa(JRootPane rp, JOptionPane op) {
        if (!(op.getMessage() instanceof JComponent m)) return;
        int alto = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().height;
        int sobra = rp.getContentPane().getPreferredSize().height + 34 + 6 + 14 - alto;
        if (sobra <= 0) return;
        if (m instanceof JTabbedPane tp) {
            int mayor = 0;
            for (int i = 0; i < tp.getTabCount(); i++) mayor = Math.max(mayor, tp.getComponentAt(i).getPreferredSize().height);
            for (int i = 0; i < tp.getTabCount(); i++) {
                Component c = tp.getComponentAt(i);
                if (c.getPreferredSize().height <= mayor - sobra) continue;
                boolean seVe = tp.getSelectedIndex() == i;
                tp.setComponentAt(i, new JPanel());   // un hueco mientras tanto: si no, al cambiarla de sitio se perdería la pestaña
                c.setVisible(true);
                JScrollPane sp = conBarra(c, mayor - sobra);
                tp.setComponentAt(i, sp);
                sp.setVisible(seVe);
            }
        } else if (m.getParent() != null) {
            Container padre = m.getParent();
            Object donde = padre.getLayout() instanceof GridBagLayout g ? g.getConstraints(m) : padre.getLayout() instanceof BorderLayout b ? b.getConstraints(m) : null;
            int pos = Arrays.asList(padre.getComponents()).indexOf(m);
            int h = m.getPreferredSize().height - sobra;
            if (h < 150) return;
            padre.remove(m);
            padre.add(conBarra(m, h), donde, pos);
        }
    }

    private static JScrollPane conBarra(Component c, int alto) {
        int ancho = c.getPreferredSize().width;
        JScrollPane sp = new JScrollPane(c, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.getVerticalScrollBar().setUnitIncrement(20);
        sp.setPreferredSize(new Dimension(ancho + 18, alto));
        aplicar(sp);
        return sp;
    }

    /** Los formularios de una sola pieza llevan su recuadro (los que ya tienen apartados, no). */
    private static void recuadrarFormulario(JOptionPane op) {
        if (!esFormulario(op) || op.getMessage() instanceof JComponent j && (tieneMarca(j) || j instanceof JTabbedPane || buscar(j, JTabbedPane.class) != null || tieneTitulos(j))) return;
        if (!(op.getMessage() instanceof JPanel p)) return;
        Border b = p.getBorder();
        p.setBorder(b == null ? new Recuadro("") : BorderFactory.createCompoundBorder(new Recuadro(""), b));
    }

    private static boolean tieneTitulos(Component c) {
        if (c instanceof JComponent j && (j.getBorder() instanceof TitledBorder || j.getBorder() instanceof Recuadro)) return true;
        if (c instanceof Container x) for (Component h : x.getComponents()) if (tieneTitulos(h)) return true;
        return false;
    }

    /** Título ámbar de un apartado: con agrupar(), lo que va debajo queda dentro de su recuadro. */
    static final String TITULO = "b26.titulo";

    /** En un panel de arriba abajo: cada título (TITULO) y lo que tiene debajo, hasta el siguiente título o franja, en un recuadro. */
    static void agrupar(JPanel p) {
        Component[] cs = p.getComponents();
        p.removeAll();
        JPanel caja = null;
        for (Component c : cs) {
            JComponent j = c instanceof JComponent x ? x : null;
            if (j != null && j.getClientProperty(TITULO) != null) {
                if (p.getComponentCount() > 0 && caja != null) p.add(Box.createVerticalStrut(10));
                caja = new JPanel();
                caja.setLayout(new BoxLayout(caja, BoxLayout.Y_AXIS));
                caja.setOpaque(false);
                caja.setAlignmentX(Component.LEFT_ALIGNMENT);
                caja.setBorder(new Recuadro(""));
                j.setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));
                final JPanel suya = caja;
                suya.setVisible(j.isVisible());
                j.addComponentListener(new ComponentAdapter() {   // si el título se esconde, el recuadro también
                    @Override public void componentShown(ComponentEvent e) { suya.setVisible(true); }
                    @Override public void componentHidden(ComponentEvent e) { suya.setVisible(false); }
                });
                p.add(caja);
            } else if (j != null && j.getClientProperty(SIN_FRANJA) != null) {
                if (caja != null) p.add(Box.createVerticalStrut(12));
                caja = null;
            }
            if (caja != null && !(c instanceof Box.Filler f && f.getMaximumSize().height > 1000)) caja.add(c); else p.add(c);
        }
    }

    private static boolean tieneMarca(Component c) {
        if (c instanceof JComponent j && j.getClientProperty(SIN_FRANJA) != null) return true;
        if (c instanceof Container x) for (Component h : x.getComponents()) if (tieneMarca(h)) return true;
        return false;
    }

    private static boolean esFormulario(JOptionPane op) {
        List<Component> l = new ArrayList<>();
        todos(op, l);
        for (Component c : l) if (c instanceof javax.swing.text.JTextComponent t && t.isEditable() || c instanceof JComboBox || c instanceof JCheckBox || c instanceof JRadioButton || c instanceof JTable || c instanceof JList) return true;
        return false;
    }

    /** Recuadro fino redondeado con su título ámbar dentro. */
    static final class Recuadro extends AbstractBorder {
        private final String titulo;
        Recuadro(String titulo) { this.titulo = titulo == null ? "" : titulo.trim(); }
        private static final Font LETRA = new Font("Arial", Font.BOLD, 14);
        @Override public Insets getBorderInsets(Component c) { return new Insets(titulo.isEmpty() ? 10 : 34, 14, 12, 14); }
        @Override public Insets getBorderInsets(Component c, Insets i) { Insets x = getBorderInsets(c); i.set(x.top, x.left, x.bottom, x.right); return i; }
        @Override public void paintBorder(Component c, Graphics g0, int x, int y, int w, int h) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(LINEA);
            g.drawRoundRect(x, y, w - 1, h - 1, 14, 14);
            g.setFont(LETRA);
            g.setColor(AMBAR);
            if (!titulo.isEmpty()) g.drawString(titulo, x + 14, y + 22);
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ campos, listas y tablas
    private static final class BordeCampo extends AbstractBorder {
        private final Insets m;
        private final int curva;
        BordeCampo() { this(new Insets(4, 9, 4, 9), 10); }
        BordeCampo(Insets m, int curva) { this.m = m; this.curva = curva; }
        @Override public Insets getBorderInsets(Component c) { return (Insets) m.clone(); }
        @Override public Insets getBorderInsets(Component c, Insets i) { i.set(m.top, m.left, m.bottom, m.right); return i; }
        @Override public void paintBorder(Component c, Graphics g0, int x, int y, int w, int h) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            java.awt.geom.Area fuera = new java.awt.geom.Area(new Rectangle(x, y, w, h));
            fuera.subtract(new java.awt.geom.Area(new java.awt.geom.RoundRectangle2D.Double(x, y, w, h, curva, curva)));
            Container p = c.getParent();
            while (p != null && !p.isOpaque()) p = p.getParent();
            g.setColor(p == null ? FONDO : p.getBackground());
            g.fill(fuera);
            boolean aqui = c.hasFocus() || c instanceof JSpinner s && s.getEditor() instanceof JSpinner.DefaultEditor ed && ed.getTextField().hasFocus();
            g.setColor(aqui ? new Color(120, 140, 175) : LINEA);
            g.drawRoundRect(x, y, w - 1, h - 1, curva, curva);
            g.dispose();
        }
    }

    /** 2.48: una casilla numérica, redondeada como los demás campos y con dos flechitas finas. */
    static void numero(JSpinner s) {
        s.putClientProperty(VESTIDO, true);
        s.setUI(new javax.swing.plaf.basic.BasicSpinnerUI() {
            private JButton flecha(boolean arriba) {
                JButton b = new JButton() {
                    @Override protected void paintComponent(Graphics g0) {
                        Graphics2D g = (Graphics2D) g0.create();
                        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        g.setColor(!s.isEnabled() ? LINEA : getModel().isRollover() ? Color.WHITE : NOTA);
                        g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                        int cx = getWidth() / 2, cy = getHeight() / 2, d = arriba ? 1 : -1;
                        g.drawPolyline(new int[]{cx - 3, cx, cx + 3}, new int[]{cy + d + (arriba ? 1 : 0), cy - 2 * d + (arriba ? 1 : 0), cy + d + (arriba ? 1 : 0)}, 3);
                        g.dispose();
                    }
                };
                b.setBorder(BorderFactory.createEmptyBorder());
                b.setContentAreaFilled(false);
                b.setFocusable(false);
                b.setRolloverEnabled(true);
                b.setPreferredSize(new Dimension(15, 9));
                b.putClientProperty(VESTIDO, true);
                return b;
            }
            @Override protected Component createNextButton() { JButton b = flecha(true); b.setName("Spinner.nextButton"); installNextButtonListeners(b); return b; }
            @Override protected Component createPreviousButton() { JButton b = flecha(false); b.setName("Spinner.previousButton"); installPreviousButtonListeners(b); return b; }
        });
        s.setBorder(new BordeCampo(new Insets(3, 6, 3, 3), 10));
        s.setOpaque(true);
        s.setBackground(CAMPO);
        if (s.getEditor() instanceof JSpinner.DefaultEditor ed) {
            ed.setOpaque(false);
            JTextField t = ed.getTextField();
            t.setBorder(BorderFactory.createEmptyBorder(1, 0, 1, 3));
            t.setBackground(CAMPO);
            t.addFocusListener(new FocusListener() {
                @Override public void focusGained(FocusEvent e) { s.repaint(); }
                @Override public void focusLost(FocusEvent e) { s.repaint(); }
            });
        }
    }

    /** 2.48: marco redondeado para una lista, una tabla, un texto o una vista previa, con sus barras finas. */
    static void marco(JScrollPane sp) { marco(sp, CAMPO); }

    static void marco(JScrollPane sp, Color fondo) {
        sp.putClientProperty(VESTIDO, true);
        sp.setBorder(new BordeCampo(new Insets(5, 5, 5, 5), 16));
        sp.setViewportBorder(null);
        sp.setOpaque(true);
        sp.setBackground(fondo);
        sp.getViewport().setBackground(fondo);
        barra(sp.getVerticalScrollBar());
        barra(sp.getHorizontalScrollBar());
        Component v = sp.getViewport().getView();
        if (v == null) return;
        aplicar(v);
        v.setBackground(fondo);
        if (v instanceof JTable t) {
            JPanel esquina = new JPanel();   // encima de la barra, del color de la cabecera
            esquina.setBackground(t.getTableHeader() == null ? CAMPO : t.getTableHeader().getBackground());
            sp.setCorner(ScrollPaneConstants.UPPER_RIGHT_CORNER, esquina);
            t.setIntercellSpacing(new Dimension(0, 1));
            t.setShowVerticalLines(false);
            if (sp.getColumnHeader() != null) sp.getColumnHeader().setBackground(CAMPO);
        }
    }

    /** 2.48: marco redondeado encima de algo que pinta toda su superficie (el mapa, el lienzo de un diploma): solo redondea sus esquinas. */
    static Border esquinas() { return new BordeCampo(new Insets(0, 0, 0, 0), 18); }

    /** 2.48: dibujos de los botoncitos: ojo, oculto, lápiz, papelera, deshacer y rehacer. Dibujados (no son letras: en algunos Windows no salían). */
    enum Dibujo { OJO, OCULTO, LAPIZ, PAPELERA, DESHACER, REHACER }

    record Icono(Dibujo que, Color color) implements Icon {
        @Override public int getIconWidth() { return 16; }
        @Override public int getIconHeight() { return 16; }
        @Override public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.translate(x, y);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setColor(c != null && !c.isEnabled() ? new Color(color.getRed(), color.getGreen(), color.getBlue(), 90) : color);
            g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            java.awt.geom.Path2D.Double p = new java.awt.geom.Path2D.Double();
            switch (que) {
                case OJO, OCULTO -> {
                    p.moveTo(1.4, 8); p.curveTo(4, 3.4, 12, 3.4, 14.6, 8); p.curveTo(12, 12.6, 4, 12.6, 1.4, 8);
                    g.draw(p);
                    g.fill(new java.awt.geom.Ellipse2D.Double(5.9, 5.9, 4.2, 4.2));
                    if (que == Dibujo.OCULTO) g.draw(new java.awt.geom.Line2D.Double(3, 13.4, 13, 2.6));
                }
                case LAPIZ -> {
                    p.moveTo(2.8, 13.2); p.lineTo(3.6, 9.9); p.lineTo(10.7, 2.8); p.lineTo(13.2, 5.3); p.lineTo(6.1, 12.4); p.closePath();
                    p.moveTo(9.1, 4.4); p.lineTo(11.6, 6.9);
                    g.draw(p);
                }
                case PAPELERA -> {
                    p.moveTo(2.6, 4.4); p.lineTo(13.4, 4.4);
                    p.moveTo(6, 4.2); p.lineTo(6, 2.5); p.lineTo(10, 2.5); p.lineTo(10, 4.2);
                    p.moveTo(3.9, 4.6); p.lineTo(4.6, 13.6); p.lineTo(11.4, 13.6); p.lineTo(12.1, 4.6);
                    p.moveTo(6.7, 7); p.lineTo(6.9, 11.2);
                    p.moveTo(9.3, 7); p.lineTo(9.1, 11.2);
                    g.draw(p);
                }
                default -> {
                    if (que == Dibujo.REHACER) { g.translate(16, 0); g.scale(-1, 1); }
                    p.moveTo(5.4, 2.4); p.lineTo(2.3, 5.5); p.lineTo(5.4, 8.6);
                    p.moveTo(2.6, 5.5); p.lineTo(9.4, 5.5); p.curveTo(12.3, 5.5, 13.7, 7.4, 13.7, 9.4); p.curveTo(13.7, 11.6, 12, 13.2, 9.6, 13.2); p.lineTo(5.6, 13.2);
                    g.draw(p);
                }
            }
            g.dispose();
        }
    }

    // ---- 2.46 (Javier): la pantalla principal lleva los mismos campos y listas redondeados que las ventanas
    static Border bordeCampo() { return new BordeCampo(); }

    static void campo(JTextField t) {
        t.putClientProperty(VESTIDO, true);
        t.setBorder(new BordeCampo());
        t.setBackground(CAMPO);
        t.addFocusListener(new FocusListener() {   // el borde se aclara donde se está escribiendo
            @Override public void focusGained(FocusEvent e) { t.repaint(); }
            @Override public void focusLost(FocusEvent e) { t.repaint(); }
        });
    }

    static void desplegable(JComboBox<?> cb) {
        cb.putClientProperty(VESTIDO, true);
        lista(cb);
        JScrollPane sp = cb.getUI().getAccessibleChild(cb, 0) instanceof JPopupMenu m ? buscar(m, JScrollPane.class) : null;
        if (sp != null) barra(sp.getVerticalScrollBar());   // y la barra de la lista abierta, fina y oscura
    }

    /** 2.70: con menos aire a los lados, donde el sitio es muy justo. */
    static void apretar(JComboBox<?> cb) { cb.setBorder(new BordeCampo(new Insets(3, 7, 3, 2), 10)); }

    private static void lista(JComboBox<?> cb) {
        cb.setUI(new javax.swing.plaf.basic.BasicComboBoxUI() {
            @Override protected JButton createArrowButton() {
                JButton b = new JButton() {
                    @Override protected void paintComponent(Graphics g0) {
                        Graphics2D g = (Graphics2D) g0.create();
                        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        g.setColor(cb.isEnabled() ? NOTA : LINEA);
                        g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                        int cx = getWidth() / 2, cy = getHeight() / 2;
                        g.drawPolyline(new int[]{cx - 4, cx, cx + 4}, new int[]{cy - 2, cy + 2, cy - 2}, 3);
                        g.dispose();
                    }
                };
                b.setBorder(BorderFactory.createEmptyBorder());
                b.setContentAreaFilled(false);
                b.setFocusable(false);
                b.setPreferredSize(new Dimension(24, 10));
                b.putClientProperty(VESTIDO, true);
                return b;
            }
            @Override public void paintCurrentValueBackground(Graphics g, Rectangle r, boolean f) { }
            @Override public void paintCurrentValue(Graphics g, Rectangle r, boolean f) { super.paintCurrentValue(g, r, false); }
        });
        cb.setBackground(CAMPO);
        cb.setForeground(AMBAR);
        cb.setOpaque(true);
        cb.setBorder(new BordeCampo());
    }

    /** Barra de desplazamiento fina y oscura, sin flechas. */
    static void barra(JScrollBar b) {
        b.setUI(new javax.swing.plaf.basic.BasicScrollBarUI() {
            private JButton nada() { JButton x = new JButton(); x.setPreferredSize(new Dimension(0, 0)); x.setMinimumSize(new Dimension(0, 0)); x.setMaximumSize(new Dimension(0, 0)); return x; }
            @Override protected JButton createDecreaseButton(int o) { return nada(); }
            @Override protected JButton createIncreaseButton(int o) { return nada(); }
            @Override protected void paintTrack(Graphics g, JComponent c, Rectangle r) { g.setColor(CAMPO); g.fillRect(r.x, r.y, r.width, r.height); }
            @Override protected void paintThumb(Graphics g0, JComponent c, Rectangle r) {
                if (r.isEmpty()) return;
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(isDragging || isThumbRollover() ? new Color(120, 140, 175) : new Color(80, 98, 130));
                g.fillRoundRect(r.x + 2, r.y + 2, r.width - 4, r.height - 4, 8, 8);
                g.dispose();
            }
        });
        b.setPreferredSize(b.getOrientation() == JScrollBar.VERTICAL ? new Dimension(14, 0) : new Dimension(0, 14));
    }

    private static void tabla(JTable t) {
        t.setGridColor(new Color(43, 57, 80));
        if (t.getRowHeight() < 24) t.setRowHeight(24);
        javax.swing.table.JTableHeader h = t.getTableHeader();
        if (h == null || !(h.getDefaultRenderer() instanceof javax.swing.plaf.UIResource)) return;
        javax.swing.table.TableCellRenderer antes = h.getDefaultRenderer();   // el de siempre: conserva la flecha de ordenar
        h.setDefaultRenderer((tb, v, s, f, fila, col) -> {
            Component c = antes.getTableCellRendererComponent(tb, v, s, f, fila, col);
            if (c instanceof JLabel l) {
                l.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, LINEA), BorderFactory.createEmptyBorder(4, 4, 4, 4)));
                int al = SwingConstants.LEFT;   // la cabecera, alineada como lo que tiene debajo
                if (tb != null && tb.getRowCount() > 0 && col >= 0 && tb.prepareRenderer(tb.getCellRenderer(0, col), 0, col) instanceof JLabel d) al = d.getHorizontalAlignment();
                l.setHorizontalAlignment(al == SwingConstants.LEADING ? SwingConstants.LEFT : al);
                l.setFont(new Font("Arial", Font.BOLD, 12));
            }
            return c;
        });
    }

    private static final Set<Integer> GRISES = Set.of(0x8796ad, 0x7887a0, 0x808080, 0x8fa6c8, 0x96aac8, 0x6f86ab, 0x96a5b9, 0xa9bad3, 0x9fb0c9);

    private static boolean deSerie(Border b, String clave) { return b == null || b instanceof javax.swing.plaf.UIResource || b == UIManager.get(clave); }

    private static int natural(JComponent j) {
        if (j.getLayout() == null || j instanceof JViewport) return 0;
        Dimension d = j.getLayout().preferredLayoutSize(j);
        return d == null ? 0 : d.height;
    }

    /** Un componente y todo lo que lleva dentro; lo que se añada más tarde se viste al llegar. */
    static void aplicar(Component c) {
        if (!(c instanceof JComponent j) || j.getClientProperty(VESTIDO) != null) return;
        j.putClientProperty(VESTIDO, true);
        if (c instanceof JTextField t && deSerie(t.getBorder(), "TextField.border")) {
            if (!(t.getParent() instanceof JComboBox) && SwingUtilities.getAncestorOfClass(JSpinner.class, t) == null) {
                t.setBorder(new BordeCampo());
                if (t.isEditable()) t.setBackground(CAMPO);
            }
        } else if (c instanceof JComboBox<?> cb) { lista(cb); return; }
        else if (c instanceof JTable t) { tabla(t); return; }
        else if (c instanceof JLabel l) {
            if (l.getFont() instanceof javax.swing.plaf.UIResource) l.setFont(new Font("Arial", Font.PLAIN, 13));
            Color f = l.getForeground();
            if (f != null && GRISES.contains(f.getRGB() & 0xffffff)) l.setForeground(NOTA);
            // Un texto de varias líneas no se puede estrechar: si no, al abrir se medía un instante en una columna mínima y la
            // ventana salía con un hueco enorme (pasaba en «Bajar confirmaciones»)
            if (l.getParent() != null && l.getParent().getLayout() instanceof GridBagLayout && l.getClientProperty("html") != null && !l.isMinimumSizeSet()) l.setMinimumSize(l.getPreferredSize());
        } else if ((c instanceof JCheckBox || c instanceof JRadioButton) && c.getFont() instanceof javax.swing.plaf.UIResource) c.setFont(new Font("Arial", Font.PLAIN, 13));
        else if (c instanceof JSlider s && s.getUI() instanceof javax.swing.plaf.metal.MetalSliderUI) { s.setUI(new ControlEmisora.DeslizadorEmisoraUI(s)); s.setOpaque(false); }
        else if (c instanceof JSplitPane s) {
            s.setUI(new javax.swing.plaf.basic.BasicSplitPaneUI() {
                @Override public javax.swing.plaf.basic.BasicSplitPaneDivider createDefaultDivider() {
                    return new javax.swing.plaf.basic.BasicSplitPaneDivider(this) { @Override public void paint(Graphics g) { g.setColor(FONDO); g.fillRect(0, 0, getWidth(), getHeight()); } };
                }
            });
            s.setBorder(BorderFactory.createEmptyBorder());
        }
        int antes = c.getParent() == null ? -1 : natural(j);
        if (j.getBorder() instanceof TitledBorder tb) j.setBorder(new Recuadro(tb.getTitle()));
        if (c instanceof JScrollBar b) { barra(b); return; }
        if (c instanceof JTree || c instanceof JList || c instanceof JSpinner) return;
        if (c instanceof Container x) {
            for (Component h : x.getComponents()) aplicar(h);
            // Los que tenían un alto fijado a mano crecen lo mismo que lo que llevan dentro (si no, los campos salen aplastados)
            int mas = antes < 0 ? 0 : natural(j) - antes;
            if (j.isPreferredSizeSet() && j.getLayout() instanceof GridBagLayout) {   // y de ancho, si ya no cabe
                Dimension n = j.getLayout().preferredLayoutSize(j);
                if (n.width > j.getPreferredSize().width) j.setPreferredSize(new Dimension(n.width, j.getPreferredSize().height));
            }
            if (mas > 0 && !(j instanceof JScrollPane)) {
                if (j.isPreferredSizeSet()) j.setPreferredSize(new Dimension(j.getPreferredSize().width, j.getPreferredSize().height + mas));
                if (j.isMaximumSizeSet() && j.getMaximumSize().height < 5000) j.setMaximumSize(new Dimension(j.getMaximumSize().width, j.getMaximumSize().height + mas));
            }
            if (antes >= 0 && j.isMaximumSizeSet() && j.getLayout() instanceof BoxLayout && j.getMaximumSize().height < natural(j)) j.setMaximumSize(new Dimension(j.getMaximumSize().width, natural(j)));
            x.addContainerListener(new ContainerAdapter() { @Override public void componentAdded(ContainerEvent e) { aplicar(e.getChild()); } });
        }
    }

    // ------------------------------------------------------------------ botones
    private static final java.util.regex.Pattern MANDA = java.util.regex.Pattern.compile("(?i)(aceptar|guardar|crear|enviar|siguiente|recuperar|publicar|usar este|bajar|anunciar|entrar|continuar|sí\\b).*");
    private static final java.util.regex.Pattern SALE = java.util.regex.Pattern.compile("(?i)(cancelar|cerrar|ahora no|no\\b|atrás).*");
    private static final java.util.regex.Pattern BORRA = java.util.regex.Pattern.compile("(?i)(borrar|eliminar)\\b.*");

    static void principal(AbstractButton b) { b.setBackground(VERDE); b.setForeground(Color.WHITE); }

    private static void normal(AbstractButton b) { b.setBackground(null); b.setForeground(new Color(0x333333)); }

    private static String txt(AbstractButton b) { return b.getText() == null ? "" : b.getText().trim(); }

    private static void botones(JRootPane rp, Container cp, JOptionPane op) {
        List<Component> l = new ArrayList<>();
        todos(cp, l);
        for (Component c : l) if (c instanceof JButton b && BORRA.matcher(txt(b)).matches()) { b.setBackground(ROJO); b.setForeground(new Color(255, 217, 212)); }
        Container abajo = null;
        if (op != null) for (Component c : l) if (c instanceof Container x && "OptionPane.buttonArea".equals(c.getName())) abajo = x;
        if (abajo != null) {
            Component[] bs = abajo.getComponents();
            abajo.setLayout(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            abajo.removeAll();
            for (int i = bs.length - 1; i >= 0; i--) abajo.add(bs[i]);   // el que manda, el último de la derecha
            JButton manda = rp.getDefaultButton();
            if (manda == null) for (Component c : bs) if (c instanceof JButton b) { manda = b; break; }
            // «Transmitir CH 1 / Cancelar»: el verde va en Transmitir, aunque con Intro se cancele (por seguridad)
            if (manda != null && SALE.matcher(txt(manda)).matches()) for (Component c : bs) if (c instanceof JButton b && txt(b).startsWith("Transmitir")) manda = b;
            if (manda != null && SwingUtilities.getWindowAncestor(rp) instanceof JDialog d && d.getTitle() != null && BORRA.matcher(d.getTitle().trim()).matches() && txt(manda).startsWith("S")) {
                manda.setBackground(ROJO); manda.setForeground(new Color(255, 217, 212));   // «¿Borrar…?»: el Sí, en rojo
            } else if (manda != null && !BORRA.matcher(txt(manda)).matches()) principal(manda);
            return;
        }
        for (Component c : l) if (c instanceof Container x && esFilaDeAbajo(x)) abajo = x;   // la última es la de más abajo
        if (abajo == null) return;
        List<JButton> bs = new ArrayList<>();
        for (Component c : abajo.getComponents()) if (c instanceof JButton b) bs.add(b);
        JButton manda = null;
        for (JButton b : bs) if (b.getClientProperty(PRINCIPAL) != null) manda = b;
        if (manda == null && bs.contains(rp.getDefaultButton())) manda = rp.getDefaultButton();
        if (manda == null) for (JButton b : bs) if (MANDA.matcher(txt(b)).matches()) manda = b;
        if (manda == null) for (JButton b : bs) if (VERDE.equals(b.getBackground()) && !SALE.matcher(txt(b)).matches()) manda = b;   // el que ya iba en verde
        for (JButton b : bs) if (b != manda && VERDE.equals(b.getBackground())) normal(b);
        if (manda != null && SALE.matcher(txt(manda)).matches()) { normal(manda); manda = null; }
        if (manda != null && !BORRA.matcher(txt(manda)).matches()) principal(manda);
        if (!(abajo.getLayout() instanceof FlowLayout fl)) return;
        fl.setAlignment(FlowLayout.RIGHT);
        // Primero lo demás, luego Cancelar o Cerrar y, al final, el que manda
        List<Component> orden = new ArrayList<>();
        for (Component c : abajo.getComponents()) if (c != manda && !(c instanceof JButton b && SALE.matcher(txt(b)).matches())) orden.add(c);
        for (JButton b : bs) if (b != manda && SALE.matcher(txt(b)).matches()) orden.add(b);
        if (manda != null) orden.add(manda);
        abajo.removeAll();
        for (Component c : orden) abajo.add(c);
    }

    private static boolean esFilaDeAbajo(Container x) {
        boolean sale = false, hay = false;
        for (Component c : x.getComponents()) {
            if (c instanceof JButton b) { hay = true; if (SALE.matcher(txt(b)).matches() || MANDA.matcher(txt(b)).matches()) sale = true; }
            else if (!(c instanceof JLabel) && !(c instanceof Box.Filler)) return false;
        }
        return hay && sale;
    }
}
