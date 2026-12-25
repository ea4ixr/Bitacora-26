// 2.49: ecualizador del micrófono de las Yaesu, con su curva dibujada (idea aprobada por Javier, 25-dic-2026). Son sus menús PRMTRC EQ.
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;

/**
 * Tres zonas (graves, medios y agudos), cada una con su tono, su nivel y su ancho. La emisora tiene dos juegos: uno para cuando el
 * procesador de voz está apagado y otro para cuando está encendido. Lo que se mueve se manda al momento, para oírlo con el MON.
 */
final class EcualizadorMic extends JDialog {
    private static EcualizadorMic abierta;
    private static final Color VERDE_CLARO = new Color(75, 227, 106), NARANJA = new Color(255, 170, 90), GRIS = new Color(127, 145, 174);

    // Tono (Hz), nivel (dB) y ancho de las tres zonas
    private static final String[] LISTOS = {"Plano", "Más claro", "Más grave"};
    private static final int[][][] VALORES = {{{300, 0, 5}, {1000, 0, 5}, {2400, 0, 5}}, {{300, -8, 4}, {1200, 2, 5}, {2400, 6, 7}}, {{200, 6, 6}, {900, 1, 4}, {2600, -4, 5}}};
    private static final String[] ZONAS = {"GRAVES", "MEDIOS", "AGUDOS"};
    private static final int[] DESDE = {100, 700, 1500};      // el tono 01 de cada zona; van de 100 en 100 Hz

    private final ControlEmisora cat;
    private final MenusEmisora menus;
    private final MenusEmisora.Tabla tabla;
    private final String modelo;
    private final String[] nums;                    // los 18 menús: 9 sin procesador y 9 con él
    private final JToggleButton bSin = new JToggleButton("Sin procesador"), bCon = new JToggleButton("Con procesador");
    private final JCheckBox cEq = new JCheckBox("MIC EQ");
    private final JToggleButton[] bListos = new JToggleButton[LISTOS.length];
    private final JSlider[][] barras = new JSlider[3][3];
    private final JLabel[][] valores = new JLabel[3][3];
    private final JLabel estado = new JLabel(" ");
    private final JComponent curva = new Curva();
    private final Runnable oyente = this::refrescar;
    private final javax.swing.Timer envio = new javax.swing.Timer(220, e -> mandar()), repaso;
    private final Set<Integer> movidas = new LinkedHashSet<>();
    private final Map<String, String> alAbrir = new LinkedHashMap<>();      // para poder dejarlo como estaba
    private boolean poniendo, tocado;

    static void abrir(LibroGuardiaUI app) {
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        if (e == null || MenusEmisora.ecualizador(e.modelo) == null) return;
        if (abierta != null && abierta.isDisplayable()) {
            if (abierta.modelo.equals(e.modelo)) { abierta.setVisible(true); abierta.toFront(); return; }
            abierta.dispose();
        }
        abierta = new EcualizadorMic(app, e);
        abierta.setVisible(true);
    }

    private EcualizadorMic(LibroGuardiaUI app, ControlEmisora.EmisoraConfig e) {
        super(app, "Ecualizador del micro · " + ControlEmisora.modeloCorto(e.modelo), false);
        cat = app.cat;
        menus = cat.menus;
        modelo = e.modelo;
        nums = MenusEmisora.ecualizador(modelo);
        tabla = MenusEmisora.tablaEq(modelo);
        envio.setRepeats(false);

        JPanel todo = new JPanel(new GridBagLayout());
        todo.setBackground(EstiloB26.FONDO);
        todo.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.weightx = 1;
        g.fill = GridBagConstraints.HORIZONTAL;

        // Arriba: MIC EQ, qué juego se ve, y tres ya hechos
        JPanel arriba = new JPanel(new GridBagLayout());
        arriba.setOpaque(false);
        cEq.setOpaque(false);
        cEq.setFocusable(false);
        cEq.setFont(new Font("Arial", Font.BOLD, 15));
        cEq.setForeground(new Color(230, 238, 252));
        cEq.setToolTipText("Enciende o apaga el ecualizador (lo mismo que el botón MIC EQ de la pestaña)");
        cEq.addActionListener(x -> { cat.pulsarFuncion("MIC EQ"); refrescar(); });
        GridBagConstraints a = new GridBagConstraints();
        a.gridy = 0;
        a.insets = new Insets(0, 0, 0, 12);
        arriba.add(cEq, a);
        ButtonGroup gp = new ButtonGroup();
        for (JToggleButton b : new JToggleButton[]{bSin, bCon}) {
            gp.add(b);
            boton(b);
            b.addActionListener(x -> refrescar());
            a.insets = new Insets(0, 0, 0, b == bSin ? 4 : 10);
            arriba.add(b, a);
        }
        bSin.setToolTipText("El que usa la emisora con el procesador de voz (PROC) apagado");
        bCon.setToolTipText("El que usa la emisora con el procesador de voz (PROC) encendido");
        (cat.funcionEncendida("PROC") ? bCon : bSin).setSelected(true);
        a.weightx = 1;
        arriba.add(Box.createHorizontalStrut(4), a);
        a.weightx = 0;
        for (int i = 0; i < LISTOS.length; i++) {
            int n = i;
            JToggleButton b = bListos[i] = new JToggleButton(LISTOS[i]);
            boton(b);
            b.addActionListener(x -> ponerListo(n));
            a.insets = new Insets(0, i == 0 ? 0 : 4, 0, 0);
            arriba.add(b, a);
        }
        todo.add(arriba, g);
        g.insets = new Insets(12, 0, 0, 0);
        todo.add(curva, g);

        JPanel zonas = new JPanel(new GridLayout(1, 3, 12, 0));
        zonas.setOpaque(false);
        for (int z = 0; z < 3; z++) zonas.add(zona(z));
        todo.add(zonas, g);

        estado.setFont(new Font("Arial", Font.BOLD, 13));
        JPanel bs = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        bs.setOpaque(false);
        JButton cerrar = new JButton("Cerrar"), guardar = new JButton("Guardar");
        guardar.putClientProperty(EstiloB26.PRINCIPAL, Boolean.TRUE);
        cerrar.addActionListener(x -> salir());
        guardar.addActionListener(x -> { enviarYa(); alAbrir.clear(); apuntar(); tocado = false; decir("Guardado en la emisora", VERDE_CLARO); });
        bs.add(cerrar);
        bs.add(guardar);
        JPanel abajo = new JPanel(new BorderLayout(10, 0));
        abajo.setOpaque(false);
        abajo.add(estado, BorderLayout.CENTER);
        abajo.add(bs, BorderLayout.EAST);
        g.insets = new Insets(14, 0, 0, 0);
        todo.add(abajo, g);
        setContentPane(todo);
        getRootPane().registerKeyboardAction(x -> salir(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() { @Override public void windowClosing(WindowEvent x) { salir(); } });
        setResizable(false);
        pack();
        setLocationRelativeTo(app);

        menus.oir(oyente);
        repaso = new javax.swing.Timer(3000, x -> { if (cat.catConectado() && menus.faltan() == 0) menus.pedir(Arrays.asList(nums)); refrescar(); });
        repaso.start();
        if (cat.catConectado()) menus.pedir(Arrays.asList(nums));
        refrescar();
    }

    private static void boton(JToggleButton b) {
        b.setUI(new ControlEmisora.BotonEmisoraUI());
        b.setFont(new Font("Arial", Font.BOLD, 12));
        b.setMargin(new Insets(7, 8, 7, 8));
        b.setFocusable(false);
    }

    @Override public void dispose() {
        envio.stop();
        if (repaso != null) repaso.stop();
        menus.dejarDeOir(oyente);
        if (abierta == this) abierta = null;
        super.dispose();
    }

    private void salir() {
        if (tocado && cat.catConectado()) {
            Object[] op = {"Guardar los cambios", "Dejarlo como estaba"};
            int r = JOptionPane.showOptionDialog(this, "Has cambiado el ecualizador. ¿Qué hago?", "Ecualizador del micro", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[0]);
            if (r < 0) return;
            if (r == 0) enviarYa();
            else {
                envio.stop();
                movidas.clear();
                for (Map.Entry<String, String> e : alAbrir.entrySet()) if (!e.getValue().equals(menus.valor(e.getKey()))) menus.cambiar(cat, tabla.de(e.getKey()), e.getValue(), true);
            }
        }
        dispose();
    }

    // ------------------------------------------------------------------ una zona: tono, nivel y ancho
    private JPanel zona(int z) {
        JPanel p = new JPanel(new GridBagLayout());
        p.setOpaque(false);
        p.setBorder(new EstiloB26.Recuadro(ZONAS[z]));
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.weightx = 1;
        g.fill = GridBagConstraints.HORIZONTAL;
        String[] nombre = {"Tono", "Nivel", "Ancho"};
        for (int k = 0; k < 3; k++) {
            int cual = k;
            MenusEmisora.Menu m = tabla.de(nums[z * 3 + k]);
            JPanel f = new JPanel(new BorderLayout());
            f.setOpaque(false);
            JLabel l = new JLabel(nombre[k]);
            l.setFont(new Font("Arial", Font.BOLD, 13));
            l.setForeground(EstiloB26.TEXTO);
            JLabel v = valores[z][k] = new JLabel("—", SwingConstants.RIGHT);
            v.setFont(new Font("Arial", Font.BOLD, 13));
            v.setForeground(EstiloB26.AMBAR);
            f.add(l, BorderLayout.WEST);
            f.add(v, BorderLayout.EAST);
            int min = k == 0 ? 0 : m.min, max = k == 0 ? m.opciones.length - 1 : m.max;
            JSlider s = barras[z][k] = new JSlider(min, max, min);
            s.setOpaque(false);
            s.setFocusable(false);
            s.setUI(new ControlEmisora.DeslizadorEmisoraUI(s));
            s.putClientProperty("tocado", Boolean.TRUE);
            s.setPreferredSize(new Dimension(170, 22));
            s.addChangeListener(x -> {
                if (poniendo) return;
                escribir(z, cual);
                movidas.add(z * 3 + cual);
                tocado = true;
                curva.repaint();
                marcarListo();
                envio.restart();
            });
            g.insets = new Insets(k == 0 ? 0 : 8, 0, 0, 0);
            p.add(f, g);
            g.insets = new Insets(2, 0, 0, 0);
            p.add(s, g);
        }
        return p;
    }

    private String num(int i) { return nums[i + (bCon.isSelected() ? 9 : 0)]; }
    private int hz(int z) { int v = barras[z][0].getValue(); return v == 0 ? 0 : DESDE[z] + (v - 1) * 100; }
    private void escribir(int z, int k) { valores[z][k].setText(tabla.de(num(z * 3 + k)).texto(barras[z][k].getValue())); }

    private void ponerListo(int n) {
        poniendo = true;
        try {
            for (int z = 0; z < 3; z++) {
                int[] v = VALORES[n][z];
                barras[z][0].setValue((v[0] - DESDE[z]) / 100 + 1);
                barras[z][1].setValue(v[1]);
                barras[z][2].setValue(v[2]);
                for (int k = 0; k < 3; k++) { escribir(z, k); movidas.add(z * 3 + k); }
            }
        } finally { poniendo = false; }
        tocado = true;
        marcarListo();
        curva.repaint();
        envio.restart();
    }

    private void marcarListo() {
        for (int n = 0; n < LISTOS.length; n++) {
            boolean si = true;
            for (int z = 0; z < 3; z++) si &= hz(z) == VALORES[n][z][0] && barras[z][1].getValue() == VALORES[n][z][1] && barras[z][2].getValue() == VALORES[n][z][2];
            bListos[n].setSelected(si);
        }
    }

    // ------------------------------------------------------------------ a la emisora
    private void mandar() {
        for (JSlider[] z : barras) for (JSlider s : z) if (s.getValueIsAdjusting()) { envio.restart(); return; }
        if (movidas.isEmpty()) return;
        boolean bien = true;
        for (int i : movidas) {
            MenusEmisora.Menu m = tabla.de(num(i));
            String crudo = m.crudo(barras[i / 3][i % 3].getValue());
            if (!crudo.equals(menus.valor(m.num))) bien &= menus.cambiar(cat, m, crudo, true);   // también transmitiendo: así se oye con el MON
        }
        movidas.clear();
        if (bien) decir("Puesto en la emisora", VERDE_CLARO); else decir("No se ha podido mandar a la emisora", NARANJA);
    }

    private void enviarYa() { if (envio.isRunning()) { envio.stop(); mandar(); } }

    private void apuntar() { for (String n : nums) if (menus.valor(n) != null) alAbrir.putIfAbsent(n, menus.valor(n)); }

    /** Lo que tiene puesto la emisora. */
    private void refrescar() {
        boolean con = cat.catConectado(), todos = con;
        if (con && menus.tabla() != tabla) { dispose(); return; }      // se ha conectado otra emisora
        cEq.setEnabled(con);
        cEq.setSelected(cat.funcionEncendida("MIC EQ"));
        for (int i = 0; i < 9; i++) {
            MenusEmisora.Menu m = tabla.de(num(i));
            Integer v = m.valor(menus.valor(m.num));
            todos &= v != null;
        }
        if (!tocado) apuntar();
        String no = null;
        for (int i = 0; i < 9; i++) { String x = menus.noAceptados.remove(num(i)); if (x != null) no = tabla.de(num(i)).numero(); }
        poniendo = true;
        try {
            for (int i = 0; i < 9; i++) {
                int z = i / 3, k = i % 3;
                JSlider s = barras[z][k];
                s.setEnabled(todos);
                if (movidas.contains(i) || s.getValueIsAdjusting()) continue;
                MenusEmisora.Menu m = tabla.de(num(i));
                Integer v = m.valor(menus.valor(m.num));
                if (v == null) { valores[z][k].setText("—"); continue; }
                s.setValue(v);
                escribir(z, k);
            }
        } finally { poniendo = false; }
        for (JToggleButton b : bListos) b.setEnabled(todos);
        if (todos) marcarListo();
        curva.repaint();
        if (!con) decir("Conecta la emisora (Conectar CAT) para ver su ecualizador", NARANJA);
        else if (no != null) decir("La emisora no ha aceptado el cambio", NARANJA);
        else if (!todos) decir(menus.noContesta(num(0)) ? "Esta emisora no contesta a sus menús" : "Leyendo el ecualizador…", menus.noContesta(num(0)) ? NARANJA : EstiloB26.AMBAR);
        else if (!cEq.isSelected()) decir("Está apagado: enciende MIC EQ para que se note", EstiloB26.NOTA);
        else if (!estado.getText().startsWith("Puesto") && !estado.getText().startsWith("Guardado")) decir(" ", VERDE_CLARO);
    }

    private void decir(String t, Color c) { estado.setText(t); estado.setForeground(c); estado.setToolTipText(t.isBlank() ? null : t); }

    // ------------------------------------------------------------------ el dibujo
    /** La curva es orientativa: enseña qué se realza y qué se baja. */
    private final class Curva extends JComponent {
        Curva() { setPreferredSize(new Dimension(650, 170)); }
        private double db(double f) {
            double t = 0;
            for (int z = 0; z < 3; z++) if (hz(z) > 0) t += barras[z][1].getValue() * Math.exp(-Math.pow((f - hz(z)) / (70 + barras[z][2].getValue() * 55.0), 2));
            return Math.max(-20, Math.min(10, t));
        }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight() - 16;
            g.setColor(new Color(11, 16, 24));
            g.fillRoundRect(0, 0, w, getHeight(), 14, 14);
            boolean on = cEq.isSelected() && cEq.isEnabled();
            Color tono = on ? LibroGuardiaUI.TEMA_AMBAR : GRIS;
            java.util.function.DoubleUnaryOperator X = f -> f / 3300 * w, Y = n -> 14 + (10 - n) / 30 * (h - 26);
            g.setFont(new Font("Arial", Font.PLAIN, 10));
            for (int f = 500; f <= 3000; f += 500) {
                int x = (int) X.applyAsDouble(f);
                g.setColor(new Color(34, 46, 70));
                g.drawLine(x, 4, x, h);
                g.setColor(new Color(127, 145, 174));
                String t = f % 1000 == 0 ? f / 1000 + " kHz" : f + "";
                g.drawString(t, x - g.getFontMetrics().stringWidth(t) / 2, getHeight() - 5);
            }
            g.setColor(new Color(60, 78, 110));
            int cero = (int) Y.applyAsDouble(0);
            g.drawLine(0, cero, w, cero);
            g.setColor(new Color(127, 145, 174));
            g.drawString("0 dB", 6, cero - 4);
            java.awt.geom.Path2D.Double p = new java.awt.geom.Path2D.Double();
            for (int f = 0; f <= 3300; f += 25) { double x = X.applyAsDouble(f), y = Y.applyAsDouble(on ? db(f) : 0); if (f == 0) p.moveTo(x, y); else p.lineTo(x, y); }
            java.awt.geom.Path2D.Double lleno = new java.awt.geom.Path2D.Double(p);
            lleno.lineTo(w, h);
            lleno.lineTo(0, h);
            lleno.closePath();
            g.setColor(new Color(tono.getRed(), tono.getGreen(), tono.getBlue(), 50));
            g.fill(lleno);
            g.setColor(tono);
            g.setStroke(new BasicStroke(2.6f));
            g.draw(p);
            for (int z = 0; z < 3; z++) if (hz(z) > 0) { double x = X.applyAsDouble(hz(z)), y = Y.applyAsDouble(on ? db(hz(z)) : 0); g.fill(new java.awt.geom.Ellipse2D.Double(x - 7, y - 7, 14, 14)); }
            g.dispose();
        }
    }
}
