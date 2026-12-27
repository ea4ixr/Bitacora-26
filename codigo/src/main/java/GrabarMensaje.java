// 2.55: grabar desde aquí los mensajes de voz de la FT-891 (pedido por Javier, 27-dic-2026: «en la emisora es un poco incómodo»).
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;

/**
 * Graba CH 1 a CH 5 en la memoria de la emisora, con el micrófono de la emisora. Orden LM del manual CAT de la FT-891 (1909-C):
 * LM01; a LM05; empiezan (y mandadas otra vez, paran), LM00; para y LM0; pregunta. No transmite.
 * Ventana modal: mientras se graba no se puede pulsar SEND, un CH ni DIGITALES.
 */
final class GrabarMensaje extends JDialog {
    static final int SEGUNDOS = 20;      // lo que cabe en cada mensaje: al llegar, la emisora para sola
    private static final int SIN_NOTICIAS = 2500, ESPERA_MAX = 30_000, TOPE = 45_000, TX_SEGUIDA = 1500;
    private static GrabarMensaje abierta;

    /** ESPERANDO: la orden se ha mandado, pero la emisora no ha dicho todavía que esté grabando. */
    private enum Fase { PARADO, ESPERANDO, GRABANDO }

    private final ControlEmisora cat;
    private final java.util.List<JToggleButton> bCanales = new java.util.ArrayList<>();
    private final JLabel lEstado = new JLabel();
    private final JButton bGrabar = new JButton("GRABAR"), bCerrar = new JButton("Cerrar");
    private final JProgressBar barra = new JProgressBar(0, SEGUNDOS * 10);
    private final javax.swing.Timer reloj = new javax.swing.Timer(100, e -> tic());

    private Fase fase = Fase.PARADO;
    private int canal, vuelta;
    private long desde, txDesde;

    static void abrir(LibroGuardiaUI app) {
        if (abierta != null) { abierta.toFront(); return; }
        if (RepetirCq.llamando()) RepetirCq.pararDesdeFuera();
        abierta = new GrabarMensaje(app);
        abierta.setVisible(true);
    }

    /** Lo que contesta la emisora a «LM0;»: «0» y el canal que está grabando (0 = ninguno). Llega en el hilo de lectura. */
    static void contesta(String carga) {
        if (carga.length() < 2 || carga.charAt(0) != '0') return;
        int cual = carga.charAt(1) - '0';
        SwingUtilities.invokeLater(() -> { if (abierta != null) abierta.dice(cual); });
    }

    private GrabarMensaje(LibroGuardiaUI app) {
        super(app, "Grabar un mensaje de voz", true);
        cat = app.cat;
        canal = RepetirCq.canal();
        JPanel todo = new JPanel(new GridBagLayout());
        todo.setBackground(EstiloB26.FONDO);
        todo.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.weightx = 1;
        g.fill = GridBagConstraints.HORIZONTAL;

        JPanel fila = new JPanel(new BorderLayout(12, 0));
        fila.setOpaque(false);
        JLabel r = new JLabel("Mensaje");
        r.setFont(new Font("Arial", Font.BOLD, 14));
        r.setForeground(EstiloB26.TEXTO);
        fila.add(r, BorderLayout.WEST);
        JPanel bs = new JPanel(new GridLayout(1, 5, 8, 0));
        bs.setOpaque(false);
        ButtonGroup grupo = new ButtonGroup();
        for (int i = 1; i <= 5; i++) {
            int n = i;
            JToggleButton b = new JToggleButton("CH " + i, i == canal);
            b.setUI(new ControlEmisora.BotonEmisoraUI());
            b.setFont(new Font("Arial", Font.BOLD, 14));
            b.setPreferredSize(new Dimension(74, 38));
            b.setFocusable(false);
            b.addActionListener(e -> { canal = n; inicio(); });
            grupo.add(b);
            bCanales.add(b);
            bs.add(b);
        }
        fila.add(bs, BorderLayout.CENTER);
        todo.add(fila, g);

        JPanel visor = new JPanel(new BorderLayout(0, 10));
        visor.setBackground(new Color(11, 16, 24));
        visor.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(70, 90, 120)), BorderFactory.createEmptyBorder(12, 14, 12, 14)));
        lEstado.setFont(new Font("Arial", Font.BOLD, 15));
        lEstado.setVerticalAlignment(SwingConstants.TOP);
        lEstado.setPreferredSize(new Dimension(450, 60));      // siempre tres líneas: que la ventana no baile
        visor.add(lEstado, BorderLayout.CENTER);
        barra.setPreferredSize(new Dimension(450, 14));
        barra.setBorderPainted(false);
        barra.setBackground(new Color(44, 59, 85));
        barra.setForeground(new Color(200, 48, 40));
        visor.add(barra, BorderLayout.SOUTH);
        g.insets = new Insets(12, 0, 0, 0);
        todo.add(visor, g);

        bGrabar.setFont(new Font("Arial", Font.BOLD, 18));
        bGrabar.setPreferredSize(new Dimension(480, 50));
        bGrabar.setFocusable(false);
        bGrabar.setForeground(Color.WHITE);
        bGrabar.addActionListener(e -> { if (fase == Fase.PARADO) empezar(); else parar(null, false); });
        todo.add(bGrabar, g);

        JLabel nota = new JLabel("<html>EN PRUEBAS. Se habla por el micro de la emisora.<br>No es transmitir: solo se guarda en ella.</html>");
        nota.setFont(new Font("Arial", Font.PLAIN, 13));
        nota.setForeground(EstiloB26.NOTA);
        bCerrar.addActionListener(e -> dispose());
        JPanel abajo = new JPanel(new BorderLayout(12, 0));
        abajo.setOpaque(false);
        abajo.add(nota, BorderLayout.CENTER);
        abajo.add(bCerrar, BorderLayout.EAST);
        todo.add(abajo, g);

        setContentPane(todo);
        getRootPane().registerKeyboardAction(e -> { if (fase != Fase.PARADO) parar(null, false); else dispose(); },
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        botones(false);
        inicio();
        setResizable(false);
        pack();
        setLocationRelativeTo(app);
    }

    @Override public void dispose() {
        parar(null, false);
        reloj.stop();
        if (abierta == this) abierta = null;
        super.dispose();
    }

    private void inicio() {
        barra.setValue(0);
        decir("Elige el mensaje, pulsa GRABAR y habla. Caben " + SEGUNDOS + " segundos.", false);
    }

    private void empezar() {
        String no = cat.porQueNoSePuedeGrabar();
        if (no != null) { decir(no, true); return; }
        Object[] op = {"Grabar CH " + canal, "Cancelar"};
        if (JOptionPane.showOptionDialog(this, "Se borrará lo que tengas grabado en CH " + canal + ".\n¿Grabar encima?", "Grabar un mensaje de voz",
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, op, op[1]) != 0) return;
        no = cat.porQueNoSePuedeGrabar();      // ha podido cambiar mientras se contestaba
        if (no != null) { decir(no, true); return; }
        fase = Fase.ESPERANDO;
        desde = System.currentTimeMillis();
        txDesde = 0;
        vuelta = 0;
        barra.setValue(0);
        botones(true);
        decir("Preparando la emisora…", false);
        cat.grabarMensaje(canal);
        reloj.start();
    }

    private void dice(int cual) {
        if (fase == Fase.ESPERANDO && cual == canal) {
            fase = Fase.GRABANDO;
            desde = System.currentTimeMillis();
            pintar();
        } else if (fase == Fase.GRABANDO && cual == 0) acabar(guardado(), false);      // ha parado ella: se ha llenado o se ha parado en la emisora
    }

    private void tic() {
        if (fase == Fase.PARADO) return;
        long ya = System.currentTimeMillis();
        if (!cat.catConectado()) { acabar("Se ha cortado la conexión. Mira en la emisora si sigue grabando.", true); return; }
        // Un toque al PTT puede hacer falta para que empiece; si sigue transmitiendo, es que no está grabando
        if (!cat.transmitiendoAhora()) txDesde = 0;
        else if (txDesde == 0) txDesde = ya;
        else if (ya - txDesde > TX_SEGUIDA) { parar("La emisora está TRANSMITIENDO, no grabando. Suelta el PTT.", true); return; }
        if (++vuelta % 5 == 0) cat.preguntarGrabacion();
        if (fase == Fase.ESPERANDO && ya - desde > ESPERA_MAX) { parar("La emisora no ha dicho que esté grabando. Se ha parado. Con «VOZ ?» ves cómo se graba en la emisora.", true); return; }
        if (fase == Fase.GRABANDO && ya - desde > TOPE) { parar(null, false); return; }
        pintar();
    }

    private void pintar() {
        long va = System.currentTimeMillis() - desde;
        if (fase == Fase.GRABANDO) {
            barra.setValue((int) Math.min(SEGUNDOS * 10, va / 100));
            decir("Grabando CH " + canal + " · " + Math.min(SEGUNDOS, va / 1000) + " s de " + SEGUNDOS + "<br>Habla ahora por el micro de la emisora."
                    + "<br><font size='3' color='#A9B8D0'>Si en la emisora parpadea REC, da antes un toque al PTT.</font>", false);
        } else if (va > SIN_NOTICIAS) decir("La emisora no dice si está grabando. Mira su pantalla:<br>si parpadea REC, da un toque al PTT y habla. Si no sale REC, pulsa PARAR.", true);
    }

    private String guardado() {
        return "Guardado en CH " + canal + ".<br><font size='3' color='#A9B8D0'>Para que lo transmita, PB tiene que estar encendido en la emisora: mira «VOZ ?», punto 8.</font>";
    }

    /** Manda parar a la emisora. «por» = null: lo ha parado quien lo usa. */
    private void parar(String por, boolean aviso) {
        if (fase == Fase.PARADO) return;
        boolean grababa = fase == Fase.GRABANDO;
        cat.pararGrabacion();
        acabar(por != null ? por : grababa ? guardado() : "Parado. La emisora no ha dicho que haya grabado: compruébalo en ella.", por != null ? aviso : !grababa);
    }

    private void acabar(String t, boolean aviso) {
        fase = Fase.PARADO;
        reloj.stop();
        botones(false);
        decir(t, aviso);
    }

    private void botones(boolean graba) {
        for (JToggleButton b : bCanales) b.setEnabled(!graba);
        bGrabar.setText(graba ? "PARAR" : "GRABAR");
        bGrabar.setBackground(graba ? new Color(179, 38, 30) : EstiloB26.VERDE);
    }

    private void decir(String t, boolean aviso) {
        lEstado.setText("<html>" + t + "</html>");
        lEstado.setForeground(aviso ? new Color(255, 170, 90) : new Color(230, 238, 252));
    }
}
