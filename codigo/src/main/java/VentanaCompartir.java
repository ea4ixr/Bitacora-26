// 2.49: ventana «Compartir la emisora» (Mi Estación → Compartir la emisora).
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.KeyEvent;
import java.util.List;
import javax.swing.*;

final class VentanaCompartir extends JDialog {
    private static VentanaCompartir abierta;
    private static final Color VERDE_CLARO = new Color(75, 227, 106), NARANJA = new Color(255, 170, 90), CLARO = new Color(230, 238, 252), OSCURO = new Color(11, 16, 24), RAYA = new Color(70, 90, 120);
    /** Lo que se pone en cada programa: {nombre, {casilla, valor}…, dónde, qué va primero}. SERVIDOR se cambia por «localhost:4532». */
    private static final Object[][] PROGRAMAS = {
            {"WSJT-X", new String[][]{{"Rig", "Hamlib NET rigctl"}, {"Network Server", "SERVIDOR"}, {"PTT Method", "CAT"}, {"Mode", "Data/Pkt"}, {"Split Operation", "Fake It"}}, "File → Settings → Radio. Luego pulsa «Test CAT»: tiene que ponerse verde.",
                    "Elige primero el Rig: hasta entonces no sale la casilla «Network Server»."},
            {"JTDX", new String[][]{{"Rig", "Hamlib NET rigctl"}, {"Network Server", "SERVIDOR"}, {"PTT Method", "CAT"}, {"Mode", "Data/Pkt"}, {"Split Operation", "Fake It"}}, "File → Settings → Radio. Luego pulsa «Test CAT»: tiene que ponerse verde.",
                    "Elige primero el Rig: hasta entonces no sale la casilla «Network Server»."},
            {"fldigi", new String[][]{{"Rig", "Hamlib NET rigctl"}, {"Device", "SERVIDOR"}, {"PTT", "PTT via Hamlib command"}}, "Configure → Rig Control → Hamlib. Marca «Use Hamlib» y pulsa «Initialize».", " "}};

    private final LibroGuardiaUI app;
    private final JCheckBox si = new JCheckBox("Dejar que otros programas usen la emisora"), tx = new JCheckBox("También para transmitir");
    private final JLabel estado = new JLabel(" "), tituloDe = new JLabel(), primero = new JLabel(), ayuda = new JLabel();
    private final JPanel datos = new JPanel(new GridBagLayout());
    private final Dibujo dibujo = new Dibujo();
    private int elegido;

    static void abrir(LibroGuardiaUI app) {
        if (abierta == null || !abierta.isDisplayable()) abierta = new VentanaCompartir(app);
        abierta.setVisible(true);
        abierta.toFront();
    }

    private VentanaCompartir(LibroGuardiaUI app) {
        super(app, "Compartir la emisora", false);
        this.app = app;
        JPanel todo = new JPanel(new BorderLayout(0, 12));
        todo.setBackground(EstiloB26.FONDO);
        todo.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));

        for (JCheckBox c : new JCheckBox[]{si, tx}) { c.setOpaque(false); c.setFocusable(false); c.setForeground(CLARO); }
        si.setFont(new Font("Arial", Font.BOLD, 15));
        tx.setFont(new Font("Arial", Font.PLAIN, 13));
        si.setSelected(Compartir.encendido());
        tx.setSelected(Compartir.puedenTransmitir());
        si.setToolTipText("Bitácora 26 sigue con el cable, y los demás programas le hablan a ella. Solo en este ordenador");
        tx.setToolTipText("Si se quita, los demás programas pueden ver y cambiar la frecuencia, pero no transmitir");
        si.addActionListener(e -> { Compartir.encender(app, si.isSelected()); alDia(); });
        tx.addActionListener(e -> LibroGuardiaUI.ConfigApp.put("COMPARTIR_TX", tx.isSelected() ? "SI" : "NO"));
        JPanel marcas = new JPanel();
        marcas.setOpaque(false);
        marcas.setLayout(new BoxLayout(marcas, BoxLayout.Y_AXIS));
        marcas.add(si);
        JPanel dentro = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        dentro.setOpaque(false);
        dentro.setBorder(BorderFactory.createEmptyBorder(4, 24, 0, 0));
        dentro.add(tx);
        si.setAlignmentX(0f);
        dentro.setAlignmentX(0f);
        marcas.add(dentro);
        todo.add(marcas, BorderLayout.NORTH);

        JPanel medio = new JPanel(new BorderLayout(0, 12));
        medio.setOpaque(false);
        medio.add(dibujo, BorderLayout.NORTH);
        JPanel que = new JPanel(new BorderLayout(0, 8));
        que.setOpaque(false);
        que.setBorder(new EstiloB26.Recuadro(null));
        tituloDe.setFont(new Font("Arial", Font.BOLD, 14));
        tituloDe.setForeground(EstiloB26.AMBAR);
        primero.setFont(new Font("Arial", Font.BOLD, 13));
        primero.setForeground(CLARO);
        JPanel arriba = new JPanel(new BorderLayout(0, 6));
        arriba.setOpaque(false);
        arriba.add(tituloDe, BorderLayout.NORTH);
        arriba.add(primero, BorderLayout.CENTER);
        que.add(arriba, BorderLayout.NORTH);
        datos.setOpaque(false);
        que.add(datos, BorderLayout.CENTER);
        ayuda.setFont(new Font("Arial", Font.PLAIN, 13));
        ayuda.setForeground(EstiloB26.NOTA);
        que.add(ayuda, BorderLayout.SOUTH);
        medio.add(que, BorderLayout.CENTER);
        todo.add(medio, BorderLayout.CENTER);

        estado.setFont(new Font("Arial", Font.BOLD, 13));
        JButton cerrar = new JButton("Cerrar");
        cerrar.addActionListener(e -> dispose());
        JPanel abajo = new JPanel(new BorderLayout(10, 0));
        abajo.setOpaque(false);
        abajo.add(estado, BorderLayout.CENTER);
        abajo.add(cerrar, BorderLayout.EAST);
        todo.add(abajo, BorderLayout.SOUTH);
        setContentPane(todo);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setResizable(false);
        List<String> q = Compartir.quienes();
        for (int i = 0; i < PROGRAMAS.length; i++) if (q.contains(PROGRAMAS[i][0])) elegido = i;
        montarDatos();
        Compartir.alCambiar = this::alDia;
        alDia();
        pack();
        setLocationRelativeTo(app);
    }

    @Override public void dispose() {
        Compartir.alCambiar = () -> { };
        if (abierta == this) abierta = null;
        super.dispose();
    }

    private void montarDatos() {
        datos.removeAll();
        Object[] p = PROGRAMAS[elegido];
        tituloDe.setText("Qué se pone en " + p[0]);
        ayuda.setText((String) p[2]);
        primero.setText((String) p[3]);
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 0, 3, 12);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        String[][] l = (String[][]) p[1];
        for (int i = 0; i < 5; i++) {
            g.gridy = i;
            g.gridx = 0;
            g.weightx = 0;
            boolean hay = i < l.length;
            JLabel n = new JLabel(hay ? l[i][0] : " ");
            n.setFont(new Font("Arial", Font.BOLD, 13));
            n.setPreferredSize(new Dimension(118, 28));
            datos.add(n, g);
            g.gridx = 1;
            g.weightx = 1;
            if (!hay) { datos.add(Box.createVerticalStrut(28), g); continue; }
            String v = l[i][1].equals("SERVIDOR") ? "localhost:" + Compartir.puerto() : l[i][1];
            JTextField c = new JTextField(v);
            c.setEditable(false);
            c.setFocusable(false);
            EstiloB26.campo(c);
            c.setFont(new Font("Arial", Font.BOLD, 13));
            c.setForeground(EstiloB26.AMBAR);
            c.setPreferredSize(new Dimension(300, 28));
            datos.add(c, g);
            if (l[i][1].equals("SERVIDOR")) {      // es lo único que hay que escribir: con un botón para copiarlo
                JButton k = new JButton("Copiar");
                k.setFocusable(false);
                k.addActionListener(e -> { try { Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(v), null); decir("Copiado: pégalo en " + p[0], VERDE_CLARO); } catch (RuntimeException ignored) { } });
                GridBagConstraints h = (GridBagConstraints) g.clone();
                h.gridx = 2;
                h.weightx = 0;
                h.insets = new Insets(3, 0, 3, 0);
                datos.add(k, h);
            }
        }
        datos.revalidate();
        datos.repaint();
    }

    private void decir(String t, Color c) { estado.setText(t); estado.setForeground(c); estado.setToolTipText(t); }

    private void alDia() {
        List<String> q = Compartir.quienes();
        boolean on = Compartir.encendido();
        tx.setEnabled(on);
        if (on && !Compartir.fallo().isEmpty()) decir(Compartir.fallo(), NARANJA);
        else if (!on) decir("Solo la usa Bitácora 26", EstiloB26.NOTA);
        else if (!app.cat.catConectado()) decir("Conecta la emisora en Bitácora 26 (Conectar CAT)", NARANJA);
        else decir(q.isEmpty() ? "Esperando a que se conecte algún programa" : "Compartida con " + String.join(", ", q), q.isEmpty() ? EstiloB26.NOTA : VERDE_CLARO);
        dibujo.repaint();
    }

    /** La emisora → Bitácora 26 → los programas (se pulsa en uno para ver qué hay que ponerle). */
    private final class Dibujo extends JComponent {
        private final Rectangle[] cajas = new Rectangle[PROGRAMAS.length];
        Dibujo() {
            setPreferredSize(new Dimension(590, 156));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mousePressed(java.awt.event.MouseEvent e) {
                    for (int i = 0; i < cajas.length; i++) if (cajas[i] != null && cajas[i].contains(e.getPoint())) { elegido = i; montarDatos(); repaint(); }
                }
            });
        }
        private void caja(Graphics2D g, Rectangle r, Color borde, float grueso) {
            g.setColor(OSCURO);
            g.fillRoundRect(r.x, r.y, r.width, r.height, 14, 14);
            g.setColor(borde);
            g.setStroke(new BasicStroke(grueso));
            g.drawRoundRect(r.x, r.y, r.width, r.height, 14, 14);
        }
        private void texto(Graphics2D g, String t, Font f, Color c, int cx, int y) { g.setFont(f); g.setColor(c); g.drawString(t, cx - g.getFontMetrics().stringWidth(t) / 2, y); }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int alto = getHeight() - 2, w = getWidth() - 2, m = alto / 2;
            boolean on = Compartir.encendido(), cat = app.cat.catConectado();
            List<String> q = Compartir.quienes();
            Rectangle emi = new Rectangle(1, m - 44, 122, 88), b26 = new Rectangle(172, m - 44, 136, 88);
            g.setColor(cat ? VERDE_CLARO : RAYA);
            g.fillRect(emi.x + emi.width, m - 2, b26.x - emi.x - emi.width, 4);
            int xp = 366, altoP = (alto - 2 * 8) / 3;
            for (int i = 0; i < PROGRAMAS.length; i++) {
                String n = (String) PROGRAMAS[i][0];
                boolean con = on && q.contains(n);
                Rectangle r = cajas[i] = new Rectangle(xp, 1 + i * (altoP + 8), w - xp, altoP);
                int y = r.y + r.height / 2;
                g.setColor(con ? VERDE_CLARO : RAYA);
                g.setStroke(new BasicStroke(3, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
                java.awt.geom.Path2D.Float p = new java.awt.geom.Path2D.Float();
                p.moveTo(b26.x + b26.width, m);
                p.lineTo(337, m);
                p.lineTo(337, y);
                p.lineTo(r.x, y);
                g.draw(p);
            }
            for (int i = 0; i < PROGRAMAS.length; i++) {      // las cajas, encima de las líneas
                String n = (String) PROGRAMAS[i][0];
                boolean con = on && q.contains(n);
                Rectangle r = cajas[i];
                caja(g, r, i == elegido ? EstiloB26.AMBAR : RAYA, i == elegido ? 2f : 1f);
                g.setFont(new Font("Arial", Font.BOLD, 15));
                g.setColor(CLARO);
                int y = r.y + r.height / 2 + 5;
                g.drawString(n, r.x + 14, y);
                String e = con ? "Conectado" : on ? "Sin usar" : "Apagado";
                g.setFont(new Font("Arial", Font.BOLD, 12));
                g.setColor(con ? VERDE_CLARO : EstiloB26.NOTA);
                g.drawString(e, r.x + r.width - 14 - g.getFontMetrics().stringWidth(e), y);
            }
            ControlEmisora.EmisoraConfig em = ControlEmisora.emisoraActiva();
            caja(g, emi, RAYA, 1f);
            String ne = em == null ? "Emisora" : em.nombre;
            Font f = new Font("Arial", Font.BOLD, 16);
            while (f.getSize() > 10 && g.getFontMetrics(f).stringWidth(ne) > emi.width - 12) f = f.deriveFont(f.getSize2D() - 1f);
            texto(g, ne, f, EstiloB26.AMBAR, emi.x + emi.width / 2, m);
            texto(g, cat ? "conectada" : "sin conectar", new Font("Arial", Font.PLAIN, 12), cat ? VERDE_CLARO : EstiloB26.NOTA, emi.x + emi.width / 2, m + 19);
            caja(g, b26, EstiloB26.AMBAR, 2f);
            texto(g, "Bitácora 26", new Font("Arial", Font.BOLD, 17), CLARO, b26.x + b26.width / 2, m + 6);
            g.dispose();
        }
    }
}
