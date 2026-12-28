// 2.49: «Repetir CQ»: la emisora transmite uno de sus mensajes de voz, escucha unos segundos y vuelve a llamar (idea aprobada por Javier, 25-dic-2026).
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;

/**
 * Llama con un mensaje grabado en la emisora (CH 1 a CH 5), escucha 3, 6, 9 o 15 segundos y repite.
 * Se para sola si se pulsa el PTT, se mueve el dial, se cambia de modo, se corta la conexión, se cierra la ventana o pasan 10 minutos.
 */
final class RepetirCq extends JDialog {
    static final int[] PAUSAS = {3, 6, 9, 15};
    static final int MAXIMO_MS = 10 * 60_000;
    private static final int ANCHO_ESTADO = 376;
    private static RepetirCq abierta;

    private enum Fase { PARADO, LLAMANDO, ESCUCHANDO }

    private final ControlEmisora cat;
    private final int canales;
    private final java.util.List<JToggleButton> bCanales = new java.util.ArrayList<>(), bPausas = new java.util.ArrayList<>();
    private final JLabel lEstado = new JLabel("Parado");
    private final JButton bLlamar = new JButton("EMPEZAR A LLAMAR");
    private final JComponent aire = new Aire(), linea = new Linea();
    private final javax.swing.Timer reloj = new javax.swing.Timer(60, e -> tic());

    private Fase fase = Fase.PARADO;
    private long empezo, desde, inicioTx;
    private int duraMs = 5000, llamadas;      // lo que dura el mensaje: se mide en cada llamada
    private boolean visto;                    // ¿ha llegado a transmitir en esta llamada?
    private long dial;
    private String modo = "";
    private Runnable alAcabar = () -> { };

    static int canal() { return numero("CQ_CANAL", 1, 1, 5); }
    static int pausa() { int p = numero("CQ_PAUSA", 6, 3, 15); for (int x : PAUSAS) if (x == p) return p; return 6; }
    private static int numero(String clave, int serie, int min, int max) {
        try { int v = Integer.parseInt(LibroGuardiaUI.ConfigApp.get(clave, "" + serie)); return v < min || v > max ? serie : v; } catch (NumberFormatException e) { return serie; }
    }

    static boolean llamando() { return abierta != null && abierta.fase != Fase.PARADO; }
    static void pararDesdeFuera() { if (abierta != null) abierta.parar("Parado", false); }
    /** Al pulsar CH, SEND o DIGITALES mientras se repite, o al cambiar de emisora. */
    static void cerrar() { if (abierta != null) abierta.dispose(); }

    static void abrir(LibroGuardiaUI app, int canales) {
        if (abierta != null && abierta.isDisplayable()) { abierta.setVisible(true); abierta.toFront(); return; }
        abierta = new RepetirCq(app, canales);
        abierta.setVisible(true);
    }

    private RepetirCq(LibroGuardiaUI app, int canales) {
        super(app, "Repetir la llamada CQ", false);
        cat = app.cat;
        this.canales = canales;
        JPanel todo = new JPanel(new GridBagLayout());
        todo.setBackground(EstiloB26.FONDO);
        todo.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.weightx = 1;
        int canal = Math.min(canal(), canales);

        // 2.59: siempre cinco botones, aunque la emisora solo guarde cuatro mensajes: la ventana y los botones miden lo mismo en las dos opciones de VOZ
        String[] ch = new String[5];
        for (int i = 0; i < ch.length; i++) ch[i] = "CH " + (i + 1);
        todo.add(fila("Mensaje", ch, canal - 1, bCanales, i -> { LibroGuardiaUI.ConfigApp.put("CQ_CANAL", "" + (i + 1)); duraMs = 5000; }), g);
        for (int i = canales; i < bCanales.size(); i++) { bCanales.get(i).setEnabled(false); bCanales.get(i).setToolTipText("Tu emisora solo guarda " + canales + " mensajes"); }
        String[] pa = new String[PAUSAS.length];
        int cual = 1;
        for (int i = 0; i < pa.length; i++) { pa[i] = PAUSAS[i] + " s"; if (PAUSAS[i] == pausa()) cual = i; }
        g.insets = new Insets(10, 0, 0, 0);
        if (cat.vozEnLaEmisora())      // 2.58
            todo.add(fila("Voz", new String[]{"GRABADA EN LA EMISORA", "GRABADA EN EL ORDENADOR"}, cat.vozDelPc() ? 1 : 0, new java.util.ArrayList<>(), i -> {
                if (cat.vozDelPc() == (i == 1)) return;
                cat.elegirVoz(i == 1);
                Point p = getLocation();
                dispose();
                cat.abrirRepetirCq();      // cambian los mensajes que hay y el botón de grabar
                abierta.setLocation(p);
            }), g);
        todo.add(fila("Escuchar", pa, cual, bPausas, i -> { LibroGuardiaUI.ConfigApp.put("CQ_PAUSA", "" + PAUSAS[i]); cat.pausaCqCambiada(); }), g);

        JPanel visor = new JPanel(new BorderLayout(0, 12));
        visor.setBackground(new Color(11, 16, 24));
        visor.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(70, 90, 120)), BorderFactory.createEmptyBorder(14, 16, 14, 16)));
        JPanel arriba = new JPanel(new BorderLayout(14, 0));
        arriba.setOpaque(false);
        arriba.add(aire, BorderLayout.WEST);
        lEstado.setFont(new Font("Arial", Font.BOLD, 15));
        lEstado.setForeground(new Color(230, 238, 252));
        lEstado.setPreferredSize(new Dimension(ANCHO_ESTADO, 40));   // 2.50: siempre el mismo sitio (dos líneas): un aviso largo descolocaba la ventana
        arriba.add(lEstado, BorderLayout.CENTER);
        visor.add(arriba, BorderLayout.NORTH);
        visor.add(linea, BorderLayout.CENTER);
        g.insets = new Insets(14, 0, 0, 0);
        todo.add(visor, g);

        bLlamar.setFont(new Font("Arial", Font.BOLD, 18));
        bLlamar.setPreferredSize(new Dimension(520, 50));
        bLlamar.setFocusable(false);
        bLlamar.setForeground(Color.WHITE);
        bLlamar.setBackground(EstiloB26.VERDE);
        bLlamar.addActionListener(e -> { if (fase == Fase.PARADO) empezar(); else parar("Parado", false); });
        todo.add(bLlamar, g);

        JLabel nota = new JLabel("Se para sola si pulsas el PTT, mueves el dial o pasan 10 minutos.");
        nota.setFont(new Font("Arial", Font.PLAIN, 13));
        nota.setForeground(EstiloB26.NOTA);
        JButton cerrar = new JButton("Cerrar");
        cerrar.addActionListener(e -> dispose());
        JPanel abajo = new JPanel(new BorderLayout(12, 0));
        abajo.setOpaque(false);
        abajo.add(nota, BorderLayout.CENTER);
        boolean seGraba = cat.grabaMensajes() || cat.vozDelPc();   // 2.55; 2.58: en la FT-857 y la 897, con el micro del ordenador
        if (seGraba || cat.vozEnLaEmisora()) {
            JButton grabar = new JButton("Grabar…");
            grabar.setVisible(seGraba);      // 2.59: si aquí no se graba, su hueco se queda: la ventana no cambia de ancho
            grabar.setToolTipText(cat.vozDelPc() ? "Grabar tu voz en el ordenador: CH 1 a CH 5" : "Grabar en la emisora los mensajes CH 1 a CH 5");
            grabar.addActionListener(e -> { if (cat.vozDelPc()) VozPc.abrir(app); else GrabarMensaje.abrir(app); });
            JPanel dos = new JPanel(new GridLayout(1, 2, 8, 0));
            dos.setOpaque(false);
            dos.add(grabar);
            dos.add(cerrar);
            abajo.add(dos, BorderLayout.EAST);
        } else abajo.add(cerrar, BorderLayout.EAST);
        todo.add(abajo, g);

        if (cat.vozDelPc()) {      // 2.58: los menús del DIG, siempre al día: así, si se cambian en la emisora, se sabe al momento
            if (Memoria857.vale(VozPc.modelo())) VozPc.mirarMenus();
            javax.swing.Timer t = new javax.swing.Timer(1000, null);
            t.addActionListener(e -> { if (!isDisplayable()) t.stop(); else if (fase == Fase.PARADO) VozPc.mirarMenus(); });
            t.start();
        }
        setContentPane(todo);
        getRootPane().registerKeyboardAction(e -> { if (fase != Fase.PARADO) parar("Parado", false); else dispose(); },
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setResizable(false);
        pack();
        setLocationRelativeTo(app);
    }

    @Override public void dispose() {
        parar("Parado", false);
        reloj.stop();
        VozPc.cerrarPtt();
        if (abierta == this) abierta = null;
        super.dispose();
    }

    /** Un rótulo y sus botones, con uno elegido en ámbar. Cambiar algo mientras llama la para. */
    private JPanel fila(String rotulo, String[] textos, int elegido, java.util.List<JToggleButton> l, java.util.function.IntConsumer alElegir) {
        JPanel f = new JPanel(new BorderLayout(12, 0));
        f.setOpaque(false);
        JLabel r = new JLabel(rotulo);
        r.setFont(new Font("Arial", Font.BOLD, 14));
        r.setForeground(EstiloB26.TEXTO);
        r.setPreferredSize(new Dimension(76, 36));
        f.add(r, BorderLayout.WEST);
        JPanel bs = new JPanel(new GridLayout(1, textos.length, 8, 0));
        bs.setOpaque(false);
        ButtonGroup g = new ButtonGroup();
        for (int i = 0; i < textos.length; i++) {
            int n = i;
            JToggleButton b = new JToggleButton(textos[i], i == elegido);
            b.setUI(new ControlEmisora.BotonEmisoraUI());
            b.setFont(new Font("Arial", Font.BOLD, 14));
            b.setMargin(new Insets(2, 4, 2, 4));
            b.setPreferredSize(new Dimension(Math.max(80, b.getFontMetrics(b.getFont()).stringWidth(textos[i]) + 40), 38));      // 2.59: que quepa el texto entero
            b.setFocusable(false);
            b.addActionListener(e -> { parar("Parado", false); alElegir.accept(n); linea.repaint(); });
            g.add(b);
            l.add(b);
            bs.add(b);
        }
        f.add(bs, BorderLayout.CENTER);
        return f;
    }

    /** La pausa se ha cambiado con el botón de la pantalla principal. */
    static void ponerPausa() {
        if (abierta == null) return;
        for (int i = 0; i < PAUSAS.length; i++) if (PAUSAS[i] == pausa()) abierta.bPausas.get(i).setSelected(true);
        abierta.linea.repaint();
    }

    // ------------------------------------------------------------------ llamar, escuchar, llamar…
    private void empezar() {
        String no = cat.porQueNoSePuedeLlamar();
        if (no != null) { decir(no, true); return; }
        if (!cat.mensajesDeVozSabidos(canal())) return;   // la primera vez explica que TRANSMITE, y pregunta
        dial = cat.dialParaCq();
        modo = cat.modoParaCq();
        empezo = System.currentTimeMillis();
        llamadas = 0;
        alAcabar = cat.prepararLlamadas();
        llamar();
        if (fase == Fase.PARADO) return;
        bLlamar.setText("PARAR");
        bLlamar.setBackground(new Color(179, 38, 30));
        cat.cqCambiado(true);
        reloj.start();
    }

    private void llamar() {
        if (!cat.mandarMensajeCq(Math.min(canal(), canales))) { parar("Ya está transmitiendo: no se ha llamado", true); return; }
        fase = Fase.LLAMANDO;
        desde = System.currentTimeMillis();
        inicioTx = 0;
        visto = false;
        llamadas++;
        pintar();
    }

    private void tic() {
        if (fase == Fase.PARADO) return;
        long ya = System.currentTimeMillis();
        boolean pc = cat.vozDelPc(), tx = pc && fase == Fase.LLAMANDO ? VozPc.hablando() : cat.transmitiendoAhora();
        if (!cat.catConectado()) { parar("Se ha cortado la conexión con la emisora", true); return; }
        if (!modo.equals(cat.modoParaCq())) { parar("Has cambiado de modo", true); return; }
        long ahoraDial = cat.dialParaCq();
        if (dial > 0 && ahoraDial > 0 && Math.abs(ahoraDial - dial) >= 50) { parar("Has movido el dial", true); return; }
        if (fase == Fase.LLAMANDO) {
            if (pc && VozPc.fallo() != null) { parar(VozPc.fallo(), true); return; }   // 2.58
            if (cat.mensajeCortado()) { parar("Parado", false); return; }   // el botón PARAR de la pestaña
            if (tx && !visto) { visto = true; inicioTx = ya; }
            if (!visto && ya - desde > (pc ? 8000 : 4000)) { parar("No transmite: ¿está grabado el mensaje CH " + canal() + "?" + (cat.pideListaRec() ? " Mira «VOZ ?»" : ""), true); return; }
            if (visto && ya - inicioTx > 30_000) { parar("El mensaje dura demasiado", true); return; }
            if (visto && !tx) {
                duraMs = (int) Math.max(800, ya - inicioTx);
                cat.mensajeCqAcabado();
                if (ya - empezo >= MAXIMO_MS) { parar("Han pasado 10 minutos", false); return; }
                fase = Fase.ESCUCHANDO;
                desde = ya;
            }
        } else {
            if (pc && VozPc.fallo() != null) { parar(VozPc.fallo(), true); return; }   // 2.58
            if (tx) { parar("Has pulsado el PTT", false); return; }
            if (ya - empezo >= MAXIMO_MS) { parar("Han pasado 10 minutos", false); return; }
            if (ya - desde >= pausa() * 1000L && !VozPc.ocupada()) { llamar(); return; }
        }
        pintar();
    }

    private void parar(String por, boolean aviso) {
        if (fase == Fase.PARADO) return;
        boolean sonando = fase == Fase.LLAMANDO;
        fase = Fase.PARADO;
        reloj.stop();
        if (sonando) cat.cortarMensajeCq();
        alAcabar.run();
        alAcabar = () -> { };
        bLlamar.setText("EMPEZAR A LLAMAR");
        bLlamar.setBackground(EstiloB26.VERDE);
        cat.cqCambiado(false);
        decir(por, aviso);
    }

    private void decir(String t, boolean aviso) {
        lEstado.setText(enDosLineas(t));
        lEstado.setForeground(aviso ? new Color(255, 170, 90) : new Color(230, 238, 252));
        lEstado.setToolTipText(t);
        aire.repaint();
        linea.repaint();
    }

    /** Lo que no cabe en una línea se parte por una palabra. */
    private String enDosLineas(String t) {
        FontMetrics m = lEstado.getFontMetrics(lEstado.getFont());
        if (m.stringWidth(t) <= ANCHO_ESTADO) return t;
        int corte = t.length();
        while (corte > 0 && m.stringWidth(t.substring(0, corte)) > ANCHO_ESTADO) corte = t.lastIndexOf(' ', corte - 1);
        return corte <= 0 ? t : "<html>" + t.substring(0, corte) + "<br>" + t.substring(corte + 1) + "</html>";
    }

    private void pintar() {
        if (fase == Fase.LLAMANDO) decir("Transmitiendo CH " + Math.min(canal(), canales) + (llamadas > 1 ? " · llamada " + llamadas : ""), false);
        else decir("Escuchando · vuelve a llamar en " + Math.max(1, (int) Math.ceil(pausa() - (System.currentTimeMillis() - desde) / 1000.0)) + " s", false);
    }

    /** ON AIR: en rojo mientras transmite. */
    private final class Aire extends JComponent {
        Aire() { setPreferredSize(new Dimension(92, 34)); }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            boolean on = fase == Fase.LLAMANDO && visto;
            if (on) { g.setColor(new Color(179, 38, 30)); g.fillRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 12, 12); }
            g.setStroke(new BasicStroke(2f));
            g.setColor(on ? new Color(255, 90, 74) : new Color(74, 42, 42));
            g.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 12, 12);
            g.setFont(new Font("Arial", Font.BOLD, 15));
            g.setColor(on ? Color.WHITE : new Color(168, 124, 120));
            FontMetrics m = g.getFontMetrics();
            g.drawString("ON AIR", (getWidth() - m.stringWidth("ON AIR")) / 2, (getHeight() + m.getAscent() - m.getDescent()) / 2);
            g.dispose();
        }
    }

    /** Tres vueltas dibujadas: en rojo lo que transmite, en verde lo que escucha, y una raya por donde va. */
    private final class Linea extends JComponent {
        Linea() { setPreferredSize(new Dimension(480, 42)); }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            g.clip(new java.awt.geom.RoundRectangle2D.Float(0, 0, w, h, 12, 12));
            g.setColor(new Color(18, 51, 28));
            g.fillRect(0, 0, w, h);
            double pausa = pausa() * 1000, vuelta = duraMs + pausa, total = 3 * vuelta;
            g.setFont(new Font("Arial", Font.BOLD, 13));
            for (int i = 0; i < 3; i++) {
                int x = (int) Math.round(i * vuelta / total * w), xt = (int) Math.round((i * vuelta + duraMs) / total * w), xf = (int) Math.round((i + 1) * vuelta / total * w);
                g.setColor(new Color(179, 38, 30));
                g.fillRect(x, 0, xt - x, h);
                texto(g, "CH " + Math.min(canal(), canales), x, xt, h, Color.WHITE);
                texto(g, pausa() + " s", xt, xf, h, new Color(168, 240, 187));
            }
            if (fase != Fase.PARADO) {
                long ya = System.currentTimeMillis();
                double en = fase == Fase.LLAMANDO ? visto ? Math.min(duraMs, ya - inicioTx) : 0 : duraMs + Math.min(pausa, ya - desde);
                int x = (int) Math.round(((llamadas - 1) % 3 * vuelta + en) / total * w);
                g.setColor(LibroGuardiaUI.TEMA_AMBAR);
                g.fillRect(Math.min(w - 4, x), 0, 4, h);
            }
            g.dispose();
        }
        private void texto(Graphics2D g, String t, int a, int b, int h, Color c) {
            FontMetrics m = g.getFontMetrics();
            if (m.stringWidth(t) > b - a - 4) return;
            g.setColor(c);
            g.drawString(t, a + (b - a - m.stringWidth(t)) / 2, (h + m.getAscent() - m.getDescent()) / 2);
        }
    }
}
