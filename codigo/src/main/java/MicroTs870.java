// 2.64: el sonido del micro de la Kenwood TS-870, todo en una ventana y con su dibujo, como el ecualizador de la FT-891 (Javier, 29-dic-2026).
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.*;

/**
 * La TS-870 no tiene un ecualizador de tres zonas: lleva la tecla TX EQ (con tres curvas), los graves y los agudos del procesador, el ancho y el
 * comienzo de la voz al transmitir y el AGC del micro, repartidos en los menús 22, 25, 26, 29, 30 y 31. Aquí van juntos con la ganancia, la
 * compresión y el MON, que son los mismos mandos de la pestaña. La emisora no deja preguntarle un menú (MenusEmisora, 2.62): se enseña lo último
 * apuntado, y los que aún no se saben no se tocan. «Guardar» los manda todos otra vez.
 */
final class MicroTs870 extends JDialog {
    private static MicroTs870 abierta;
    private static final Color VERDE_CLARO = new Color(75, 227, 106), NARANJA = new Color(255, 170, 90), GRIS = new Color(127, 145, 174);
    private static final String AGC = "022", GRAVES = "025", AGUDOS = "026", ANCHO = "029", EMPIEZA = "030", CURVA = "031";
    private static final String[] MENUS = {AGC, GRAVES, AGUDOS, ANCHO, EMPIEZA, CURVA};
    private static final int[] ANCHOS = {1800, 2000, 2300, 2600, 3000};

    // Tres ya hechos: TX EQ (−1 = apagado), graves y agudos del procesador, dónde empieza y ancho
    private static final String[] LISTOS = {"Plano", "Más claro", "Más grave"};
    private static final int[][] VALORES = {{-1, 2, 2, 2, 3}, {0, 1, 3, 3, 3}, {2, 3, 2, 1, 3}};

    private final ControlEmisora cat;
    private final MenusEmisora menus;
    private final MenusEmisora.Tabla tabla;
    private final JCheckBox cEq = new JCheckBox("TX EQ"), cProc = new JCheckBox("PROC"), cMon = new JCheckBox("Oírme (MON)");
    private final JToggleButton[] bCurva = {new JToggleButton("Agudos"), new JToggleButton("Comb"), new JToggleButton("Graves")}, bListos = new JToggleButton[LISTOS.length];
    private final Map<String, JSlider> barras = new LinkedHashMap<>();
    private final Map<String, JLabel> valores = new LinkedHashMap<>();
    private final Map<JSlider, JSlider> gemelas = new LinkedHashMap<>();      // las de aquí → las de la pestaña (el mismo mando)
    private final Map<JSlider, JLabel> numeros = new LinkedHashMap<>();
    private final JLabel deA = new JLabel(" "), estado = new JLabel(" ");
    private final JComponent curva = new Curva();
    private final Runnable oyente = this::refrescar;
    private final LinkedHashMap<String, String> porMandar = new LinkedHashMap<>();
    private String mandado;                       // el que se está mandando
    private int esperas = 0;
    private final javax.swing.Timer envio = new javax.swing.Timer(60, e -> mandar()), repaso = new javax.swing.Timer(400, e -> refrescar());
    private final Map<String, String> alAbrir = new LinkedHashMap<>();      // para poder dejarlo como estaba
    private Boolean eqAlAbrir;
    private boolean poniendo, tocado, guardando, noVale;

    static void abrir(LibroGuardiaUI app) {
        if (abierta != null && abierta.isDisplayable()) { abierta.setVisible(true); abierta.toFront(); return; }
        abierta = new MicroTs870(app);
        abierta.setVisible(true);
    }

    private MicroTs870(LibroGuardiaUI app) {
        super(app, "Ecualizador del micro · TS-870", false);
        cat = app.cat;
        menus = cat.menus;
        tabla = MenusEmisora.tablaDe("Kenwood TS-870");

        JPanel todo = new JPanel(new GridBagLayout());
        todo.setBackground(EstiloB26.FONDO);
        todo.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.weightx = 1;
        g.fill = GridBagConstraints.HORIZONTAL;

        // Arriba: TX EQ y su curva, y tres ya hechos
        JPanel arriba = new JPanel(new GridBagLayout());
        arriba.setOpaque(false);
        casilla(cEq, 15, "TX EQ", "Enciende o apaga el ecualizador de transmisión (la tecla TX EQ). Solo se nota en LSB y USB");
        GridBagConstraints a = new GridBagConstraints();
        a.gridy = 0;
        a.insets = new Insets(0, 0, 0, 10);
        arriba.add(cEq, a);
        String[] ayuda = {"H: realza los agudos. La voz se entiende mejor", "C: filtro en peine. Quita ruido de fondo", "B: realza los graves. La voz tiene más cuerpo"};
        ButtonGroup gc = new ButtonGroup();
        for (int i = 0; i < 3; i++) {
            int n = i;
            boton(bCurva[i]);
            gc.add(bCurva[i]);
            bCurva[i].setToolTipText(ayuda[i] + " (menú 31)");
            bCurva[i].addActionListener(x -> { pedir(CURVA, n); if (!cat.funcionEncendida("TX EQ")) cat.pulsarFuncion("TX EQ"); refrescar(); });
            a.insets = new Insets(0, 0, 0, 4);
            arriba.add(bCurva[i], a);
        }
        a.weightx = 1;
        arriba.add(Box.createHorizontalStrut(4), a);
        a.weightx = 0;
        String[] para = {"Sin realzar nada, de 200 a 2800 Hz", "Agudos y menos graves, de 300 a 2900 Hz: para que te entiendan de lejos", "Graves y más cuerpo, de 100 a 2700 Hz: para charlar"};
        for (int i = 0; i < LISTOS.length; i++) {
            int n = i;
            JToggleButton b = bListos[i] = new JToggleButton(LISTOS[i]);
            boton(b);
            b.setToolTipText(para[i]);
            b.addActionListener(x -> ponerListo(n));
            a.insets = new Insets(0, i == 0 ? 0 : 4, 0, 0);
            arriba.add(b, a);
        }
        todo.add(arriba, g);
        g.insets = new Insets(12, 0, 0, 0);
        curva.setToolTipText("Orientativo: lo que se realza, lo que se baja y lo que no pasa");
        todo.add(curva, g);

        JPanel zonas = new JPanel(new GridLayout(1, 3, 12, 0));
        zonas.setOpaque(false);
        JPanel micro = zona("MICRÓFONO"), proc = zona("PROCESADOR"), voz = zona("VOZ AL TRANSMITIR");
        gemela(micro, titulo("Ganancia"), "MIC", "La ganancia del micrófono (mando MIC). Hablando, que el ALC no se salga de su zona");
        barra(micro, titulo("AGC"), AGC, "Lo que tarda el AGC del micro en recuperarse (menú 22)");
        casilla(cMon, 13, "MON", "Te oyes mientras transmites, para ir ajustando. Mejor con cascos");
        gemela(micro, cMon, "MON", "El volumen con el que te oyes (mando MONITOR)");
        casilla(cProc, 13, "PROC", "Enciende o apaga el procesador de voz. Con él apagado, sus graves y sus agudos no se notan");
        gemela(proc, cProc, "P.IN", "Cuánto comprime el procesador (mando PROC). En el medidor COMP, 10 dB como mucho");
        barra(proc, titulo("Graves"), GRAVES, "Los graves del procesador de voz (menú 25)");
        barra(proc, titulo("Agudos"), AGUDOS, "Los agudos del procesador de voz (menú 26)");
        barra(voz, titulo("Empieza en"), EMPIEZA, "Dónde empieza tu voz al transmitir en SSB y AM (menú 30)");
        barra(voz, titulo("Ancho"), ANCHO, "El ancho de tu voz al transmitir en SSB y AM (menú 29)");
        deA.setFont(new Font("Arial", Font.BOLD, 13));
        deA.setForeground(EstiloB26.TEXTO);
        fila(voz, deA, null);
        for (JPanel z : new JPanel[]{micro, proc, voz}) zonas.add(z);
        todo.add(zonas, g);

        estado.setFont(new Font("Arial", Font.BOLD, 13));
        estado.setPreferredSize(new Dimension(380, 34));
        JPanel bs = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        bs.setOpaque(false);
        JButton cerrar = new JButton("Cerrar"), guardar = new JButton("Guardar");
        guardar.putClientProperty(EstiloB26.PRINCIPAL, Boolean.TRUE);
        guardar.setToolTipText("Manda a la emisora todo lo que se ve aquí, por si se ha cambiado algo en ella sin que Bitácora lo viera");
        cerrar.addActionListener(x -> salir());
        guardar.addActionListener(x -> guardar());
        bs.add(cerrar);
        bs.add(guardar);
        JPanel abajo = new JPanel(new BorderLayout(10, 0));
        abajo.setOpaque(false);
        abajo.add(estado, BorderLayout.CENTER);
        abajo.add(bs, BorderLayout.EAST);
        g.insets = new Insets(12, 0, 0, 0);
        todo.add(abajo, g);
        setContentPane(todo);
        getRootPane().registerKeyboardAction(x -> salir(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() { @Override public void windowClosing(WindowEvent x) { salir(); } });
        setResizable(false);
        pack();
        setLocationRelativeTo(app);

        menus.oir(oyente);
        repaso.start();
        refrescar();
    }

    // ------------------------------------------------------------------ las piezas
    private static void boton(JToggleButton b) {
        b.setUI(new ControlEmisora.BotonEmisoraUI());
        b.setFont(new Font("Arial", Font.BOLD, 12));
        b.setMargin(new Insets(7, 8, 7, 8));
        b.setFocusable(false);
    }

    private void casilla(JCheckBox c, int letra, String funcion, String ayuda) {
        c.setOpaque(false);
        c.setFocusable(false);
        c.setFont(new Font("Arial", Font.BOLD, letra));
        c.setForeground(new Color(230, 238, 252));
        c.setMargin(new Insets(0, 0, 0, 0));
        c.setBorder(BorderFactory.createEmptyBorder());
        c.setToolTipText(ayuda);
        c.addActionListener(x -> { cat.pulsarFuncion(funcion); if (c == cEq) tocado = true; refrescar(); });
    }

    private static JLabel titulo(String t) {
        JLabel l = new JLabel(t);
        l.setFont(new Font("Arial", Font.BOLD, 13));
        l.setForeground(EstiloB26.TEXTO);
        return l;
    }

    private static JPanel zona(String nombre) {
        JPanel p = new JPanel(new GridBagLayout());
        p.setOpaque(false);
        p.setBorder(new EstiloB26.Recuadro(nombre));
        return p;
    }

    private static void fila(JPanel p, JComponent nombre, JLabel valor) {
        JPanel f = new JPanel(new BorderLayout());
        f.setOpaque(false);
        f.add(nombre, BorderLayout.WEST);
        if (valor != null) {
            valor.setFont(new Font("Arial", Font.BOLD, 13));
            valor.setForeground(EstiloB26.AMBAR);
            f.add(valor, BorderLayout.EAST);
        }
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.weightx = 1;
        g.weighty = valor == null ? 1 : 0;
        g.anchor = GridBagConstraints.NORTH;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(p.getComponentCount() == 0 ? 0 : 8, 0, 0, 0);
        p.add(f, g);
    }

    private static void debajo(JPanel p, JSlider s, String ayuda) {
        s.setOpaque(false);
        s.setFocusable(false);
        s.setUI(new ControlEmisora.DeslizadorEmisoraUI(s));
        s.setPreferredSize(new Dimension(186, 22));
        s.setToolTipText(ayuda);
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.weightx = 1;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(2, 0, 0, 0);
        p.add(s, g);
    }

    /** Un menú de la emisora. */
    private void barra(JPanel p, JComponent nombre, String num, String ayuda) {
        MenusEmisora.Menu m = tabla.de(num);
        JLabel v = new JLabel("—", SwingConstants.RIGHT);
        JSlider s = new JSlider(0, m.opciones.length - 1, 0);
        s.putClientProperty("tocado", Boolean.TRUE);
        s.addChangeListener(x -> {
            if (poniendo) return;
            v.setText(m.texto(s.getValue()));
            pedir(num, s.getValue());
        });
        barras.put(num, s);
        valores.put(num, v);
        fila(p, nombre, v);
        debajo(p, s, ayuda);
    }

    /** Un mando de la pestaña: es el mismo, así que se mueven a la vez. */
    private void gemela(JPanel p, JComponent nombre, String enLaPestana, String ayuda) {
        JSlider suya = cat.barra(enLaPestana);
        JLabel v = new JLabel("—", SwingConstants.RIGHT);
        fila(p, nombre, v);
        if (suya == null) return;
        JSlider s = new JSlider(suya.getModel());
        gemelas.put(s, suya);
        numeros.put(s, v);
        s.addChangeListener(x -> pintarGemela(s));
        debajo(p, s, ayuda);
    }

    @SuppressWarnings("unchecked")
    private void pintarGemela(JSlider s) {
        JSlider suya = gemelas.get(s);
        boolean sabida = suya.getClientProperty("tocado") != null;
        s.putClientProperty("tocado", sabida ? Boolean.TRUE : null);
        s.setEnabled(suya.isEnabled());
        Object t = suya.getClientProperty("b26.textoBarra");
        numeros.get(s).setText(!sabida ? "—" : t == null ? "" + s.getValue() : ((java.util.function.IntFunction<String>) t).apply(s.getValue()));
        s.repaint();
    }

    // ------------------------------------------------------------------ cerrar y guardar
    @Override public void dispose() {
        envio.stop();
        repaso.stop();
        menus.dejarDeOir(oyente);
        if (abierta == this) abierta = null;
        super.dispose();
    }

    private void salir() {
        if (tocado && cat.catConectado()) {
            Object[] op = {"Guardar los cambios", "Dejarlo como estaba"};
            int r = JOptionPane.showOptionDialog(this, "Has cambiado el sonido del micro. ¿Qué hago?", "Ecualizador del micro", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[0]);
            if (r < 0) return;
            if (r == 1) {
                porMandar.clear();
                for (Map.Entry<String, String> e : alAbrir.entrySet()) if (!e.getValue().equals(menus.valor(e.getKey())) || e.getKey().equals(mandado)) porMandar.put(e.getKey(), e.getValue());
                if (eqAlAbrir != null && eqAlAbrir != cat.funcionEncendida("TX EQ")) cat.pulsarFuncion("TX EQ");
            }
            if (!porMandar.isEmpty() || mandado != null) {      // que salga todo antes de cerrar
                envio.start();
                setVisible(false);
                long tope = System.currentTimeMillis() + 5000;
                javax.swing.Timer fin = new javax.swing.Timer(80, null);
                fin.addActionListener(x -> { if (porMandar.isEmpty() && mandado == null || !cat.catConectado() || System.currentTimeMillis() > tope) { fin.stop(); dispose(); } });
                fin.start();
                return;
            }
        }
        dispose();
    }

    private void guardar() {
        if (!cat.catConectado()) return;
        for (String n : MENUS) { String v = porMandar.containsKey(n) ? porMandar.get(n) : menus.valor(n); if (v != null) { porMandar.remove(n); porMandar.put(n, v); } }
        guardando = true;
        noVale = false;
        envio.start();
        decir("Mandándolo a la emisora…", EstiloB26.AMBAR);
    }

    // ------------------------------------------------------------------ a la emisora
    private Integer puesto(String num) { return tabla.de(num).valor(porMandar.containsKey(num) ? porMandar.get(num) : menus.valor(num)); }

    private void pedir(String num, int v) {
        if (menus.valor(num) == null) return;      // no se sabe lo que tiene: no se toca
        porMandar.put(num, tabla.de(num).crudo(v));
        tocado = true;
        guardando = noVale = false;
        curva.repaint();
        marcar();
        envio.start();
    }

    private void ponerListo(int n) {
        int[] v = VALORES[n];
        if (v[0] >= 0 != cat.funcionEncendida("TX EQ")) cat.pulsarFuncion("TX EQ");
        if (v[0] >= 0) pedir(CURVA, v[0]);
        pedir(GRAVES, v[1]);
        pedir(AGUDOS, v[2]);
        pedir(EMPIEZA, v[3]);
        pedir(ANCHO, v[4]);
        refrescar();
    }

    /** De uno en uno: el siguiente, cuando se ha visto que la emisora no rechaza el anterior. */
    private void mandar() {
        for (JSlider s : barras.values()) if (s.getValueIsAdjusting()) return;
        if (!cat.catConectado()) { envio.stop(); porMandar.clear(); mandado = null; refrescar(); return; }
        if (mandado != null) {
            if (menus.enCamino(mandado)) return;
            if (menus.noAceptados.remove(mandado) != null) noVale = true;
            mandado = null;
        }
        if (porMandar.isEmpty()) {
            envio.stop();
            if (guardando) { alAbrir.clear(); eqAlAbrir = null; tocado = false; apuntar(); }
            if (noVale) decir("La emisora no ha aceptado el cambio", NARANJA);
            else if (guardando) decir("Guardado en la emisora", VERDE_CLARO);
            else decir(!cProc.isSelected() && ultimo != null && (ultimo.equals(GRAVES) || ultimo.equals(AGUDOS)) ? "Puesto en la emisora. Para que se note, enciende PROC" : "Puesto en la emisora", VERDE_CLARO);
            guardando = false;
            refrescar();
            return;
        }
        String num = porMandar.keySet().iterator().next(), crudo = porMandar.get(num);
        if (!guardando && crudo.equals(menus.valor(num))) { porMandar.remove(num); return; }
        if (menus.cambiar(cat, tabla.de(num), crudo, true)) { porMandar.remove(num); mandado = ultimo = num; esperas = 0; }   // también transmitiendo: así se oye con el MON
        else if (++esperas > 50) { porMandar.clear(); esperas = 0; noVale = true; }
    }
    private String ultimo;

    private void apuntar() {
        for (String n : MENUS) if (menus.valor(n) != null) alAbrir.putIfAbsent(n, menus.valor(n));
        if (eqAlAbrir == null) eqAlAbrir = cat.funcionEncendida("TX EQ");
    }

    /** Lo que tiene puesto la emisora. */
    private void refrescar() {
        boolean con = cat.catConectado();
        if (con && menus.tabla() != tabla) { dispose(); return; }      // se ha conectado otra emisora
        if (con && !tocado) apuntar();
        poniendo = true;
        try {
            for (Object[] c : new Object[][]{{cEq, "TX EQ"}, {cProc, "PROC"}, {cMon, "MON"}}) { ((JCheckBox) c[0]).setEnabled(con); ((JCheckBox) c[0]).setSelected(cat.funcionEncendida((String) c[1])); }
            for (Map.Entry<String, JSlider> e : barras.entrySet()) {
                JSlider s = e.getValue();
                Integer v = puesto(e.getKey());
                s.setEnabled(con && v != null);
                if (s.getValueIsAdjusting()) continue;
                if (v != null) s.setValue(v);
                valores.get(e.getKey()).setText(v == null ? "—" : tabla.de(e.getKey()).texto(v));
            }
            for (JSlider s : gemelas.keySet()) pintarGemela(s);
        } finally { poniendo = false; }
        java.util.List<String> faltan = new ArrayList<>();
        for (String n : MENUS) if (puesto(n) == null) faltan.add(tabla.de(n).numero());
        for (JToggleButton b : bCurva) b.setEnabled(con && puesto(CURVA) != null);
        for (JToggleButton b : bListos) b.setEnabled(con && faltan.isEmpty());
        marcar();
        curva.repaint();
        if (!con) decir("Conecta la emisora (Conectar CAT) para ajustar el micro", NARANJA);
        else if (!faltan.isEmpty()) decir("En la emisora, pulsa MENU y pasa con M.CH por " + (faltan.size() == 1 ? "el menú " + faltan.get(0) : "los menús " + String.join(", ", faltan.subList(0, faltan.size() - 1)) + " y " + faltan.get(faltan.size() - 1))
                + ": se " + (faltan.size() == 1 ? "apunta solo" : "apuntan solos"), EstiloB26.AMBAR);
        else if (estado.getText().contains("Conecta la") || estado.getText().contains("pulsa MENU")) decir(" ", VERDE_CLARO);
        else if (cProc.isSelected() && estado.getText().contains("enciende PROC")) decir("Puesto en la emisora", VERDE_CLARO);
    }

    private void marcar() {
        Integer c = puesto(CURVA), e = puesto(EMPIEZA), a = puesto(ANCHO);
        boolean eq = cat.funcionEncendida("TX EQ");
        for (int i = 0; i < 3; i++) bCurva[i].setSelected(eq && c != null && c == i);
        if (!eq || c == null) { ButtonGroup g = ((DefaultButtonModel) bCurva[0].getModel()).getGroup(); if (g != null) g.clearSelection(); }
        for (int n = 0; n < LISTOS.length; n++) {
            int[] v = VALORES[n];
            bListos[n].setSelected(eq == v[0] >= 0 && (v[0] < 0 || Objects.equals(c, v[0])) && Objects.equals(puesto(GRAVES), v[1]) && Objects.equals(puesto(AGUDOS), v[2])
                    && Objects.equals(e, v[3]) && Objects.equals(a, v[4]));
        }
        deA.setText(e == null || a == null ? " " : "De " + e * 100 + " a " + (e * 100 + ANCHOS[a]) + " Hz");
    }

    private void decir(String t, Color c) { estado.setText(t.isBlank() ? " " : "<html>" + t + "</html>"); estado.setForeground(c); }

    // ------------------------------------------------------------------ el dibujo
    /** Orientativo (el manual no da los números de las curvas): qué se realza, qué se baja y qué no pasa. */
    private final class Curva extends JComponent {
        private static final double TOPE = 3700;
        Curva() { setPreferredSize(new Dimension(664, 170)); }
        private double db(double f, double lo, double hi) {
            double n = 0;
            Integer c = puesto(CURVA), g = puesto(GRAVES), a = puesto(AGUDOS);
            if (cEq.isSelected() && c != null) {
                double t = Math.max(-1, Math.min(1, (f - 1400) / 1100));
                n += c == 0 ? t * 6 : c == 2 ? -t * 6 : 3.5 * Math.cos(2 * Math.PI * (f - 300) / 500) - 1;
            }
            if (cProc.isSelected()) {
                if (g != null) n += (g - 2) * 3 / (1 + Math.exp((f - 800) / 110));
                if (a != null) n += (a - 2) * 3 / (1 + Math.exp((1700 - f) / 130));
            }
            double fuera = f < lo ? lo - f : f > hi ? f - hi : 0;      // el filtro corta muy en seco
            return Math.max(-22, Math.min(13, n - fuera * 0.16));
        }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight() - 16;
            g.setColor(new Color(11, 16, 24));
            g.fillRoundRect(0, 0, w, getHeight(), 14, 14);
            Integer e = puesto(EMPIEZA), a = puesto(ANCHO);
            boolean on = cat.catConectado() && e != null && a != null;
            Color tono = on ? LibroGuardiaUI.TEMA_AMBAR : GRIS;
            java.util.function.DoubleUnaryOperator X = f -> f / TOPE * w, Y = n -> 10 + (13 - n) / 35 * (h - 16);
            g.setFont(new Font("Arial", Font.PLAIN, 10));
            for (int f = 500; f <= 3500; f += 500) {
                int x = (int) X.applyAsDouble(f);
                g.setColor(new Color(34, 46, 70));
                g.drawLine(x, 4, x, h);
                g.setColor(GRIS);
                String t = f % 1000 == 0 ? f / 1000 + " kHz" : f + "";
                g.drawString(t, x - g.getFontMetrics().stringWidth(t) / 2, getHeight() - 5);
            }
            g.setColor(new Color(60, 78, 110));
            int cero = (int) Y.applyAsDouble(0);
            g.drawLine(0, cero, w, cero);
            g.setColor(GRIS);
            g.drawString("0 dB", 6, cero - 4);
            double lo = on ? e * 100 : 300, hi = lo + (on ? ANCHOS[a] : 2300);
            java.awt.geom.Path2D.Double p = new java.awt.geom.Path2D.Double();
            for (int f = 0; f <= TOPE; f += 20) { double x = X.applyAsDouble(f), y = Y.applyAsDouble(db(f, lo, hi)); if (f == 0) p.moveTo(x, y); else p.lineTo(x, y); }
            java.awt.geom.Path2D.Double lleno = new java.awt.geom.Path2D.Double(p);
            lleno.lineTo(w, h);
            lleno.lineTo(0, h);
            lleno.closePath();
            g.clipRect(0, 0, w, h);
            g.setColor(new Color(tono.getRed(), tono.getGreen(), tono.getBlue(), 50));
            g.fill(lleno);
            g.setColor(tono);
            g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(p);
            g.dispose();
        }
    }
}
