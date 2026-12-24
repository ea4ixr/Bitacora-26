// 2.48: deshacer y rehacer en los diseños (Javier, 24-dic-2026: «un control Z, para deshacer por ejemplo 10 pasos atrás»).
import javax.swing.*;
import java.awt.event.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.*;

/**
 * Los pasos de un diseño (el del diploma o el de la QSL). No hace falta avisarle de cada cambio: mira cada poco si el diseño es distinto
 * y, cuando deja de cambiar, apunta cómo estaba antes. Así, arrastrar, escribir una frase o girar la rueda del ratón cuentan como un solo paso.
 * Va con Ctrl+Z (deshacer) y Ctrl+Y (rehacer), y con sus dos botones. No guarda nada en el disco: al cerrar la ventana se olvida.
 */
final class Deshacer {
    static final int PASOS = 50;

    private final JRootPane ventana;
    private final Supplier<String> leer;         // el diseño, en un texto
    private final Consumer<String> poner;        // deja el diseño como dice ese texto
    private final BooleanSupplier ocupado;       // a medias de algo (el ratón pulsado, escribiendo dentro del dibujo…): todavía no se apunta
    private final Deque<String> atras = new ArrayDeque<>(), adelante = new ArrayDeque<>();
    private String apuntado, visto;
    private final javax.swing.Timer reloj = new javax.swing.Timer(250, e -> mirar());
    final JButton bDeshacer = new JButton("Deshacer"), bRehacer = new JButton("Rehacer");

    Deshacer(JRootPane ventana, Supplier<String> leer, Consumer<String> poner, BooleanSupplier ocupado) {
        this.ventana = ventana;
        this.leer = leer;
        this.poner = poner;
        this.ocupado = ocupado;
        java.awt.Color c = new java.awt.Color(0x333333);
        bDeshacer.setIcon(new EstiloB26.Icono(EstiloB26.Dibujo.DESHACER, c));
        bRehacer.setIcon(new EstiloB26.Icono(EstiloB26.Dibujo.REHACER, c));
        bDeshacer.setToolTipText("Vuelve atrás el último cambio (Ctrl+Z). Puedes volver hasta " + PASOS + " pasos.");
        bRehacer.setToolTipText("Vuelve a poner lo que has deshecho (Ctrl+Y)");
        bDeshacer.addActionListener(e -> deshacer());
        bRehacer.addActionListener(e -> rehacer());
        for (JButton b : new JButton[]{bDeshacer, bRehacer}) { b.setMargin(new java.awt.Insets(2, 8, 2, 8)); b.setFocusable(false); b.setIconTextGap(5); }
        tecla(ventana, KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK), "b26.deshacer", this::deshacer);
        tecla(ventana, KeyStroke.getKeyStroke(KeyEvent.VK_Y, InputEvent.CTRL_DOWN_MASK), "b26.rehacer", this::rehacer);
        tecla(ventana, KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), "b26.rehacer", this::rehacer);
        botones();
    }

    private static void tecla(JRootPane r, KeyStroke k, String nombre, Runnable que) {
        r.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(k, nombre);
        r.getActionMap().put(nombre, new AbstractAction() { @Override public void actionPerformed(ActionEvent e) { que.run(); } });
    }

    /** Empieza de cero: el diseño que hay ahora es el de partida (al abrir la ventana o al cargar otro diseño). */
    void empezar() {
        atras.clear();
        adelante.clear();
        apuntado = visto = leer.get();
        botones();
        reloj.start();
    }

    void parar() { reloj.stop(); }

    private void mirar() {
        if (!ventana.isDisplayable()) { reloj.stop(); return; }   // la ventana ya está cerrada
        if (apuntado == null || ocupado.getAsBoolean()) return;
        String ahora = leer.get();
        if (ahora.equals(apuntado)) { visto = ahora; return; }
        if (!ahora.equals(visto)) { visto = ahora; return; }   // aún está cambiando
        apuntar(ahora);
    }

    /** Apunta ya lo que haya cambiado, sin esperar (antes y después de añadir, borrar…: cada cosa es un paso aparte). */
    void ya() {
        if (apuntado == null) return;
        String ahora = leer.get();
        if (!ahora.equals(apuntado)) apuntar(ahora);
    }

    private void apuntar(String ahora) {
        atras.push(apuntado);
        while (atras.size() > PASOS) atras.removeLast();
        adelante.clear();
        apuntado = visto = ahora;
        botones();
    }

    void deshacer() {
        if (apuntado == null || ocupado.getAsBoolean()) return;
        ya();
        if (!atras.isEmpty()) ir(atras, adelante);
    }

    void rehacer() {
        if (apuntado == null || ocupado.getAsBoolean()) return;
        ya();
        if (!adelante.isEmpty()) ir(adelante, atras);
    }

    private void ir(Deque<String> de, Deque<String> a) {
        a.push(apuntado);
        poner.accept(de.pop());
        apuntado = visto = leer.get();   // tal como ha quedado: si algo no se puede dejar igual, no cuenta como otro cambio
        botones();
    }

    private void botones() {
        bDeshacer.setEnabled(!atras.isEmpty());
        bRehacer.setEnabled(!adelante.isEmpty());
    }

    // ---- El diseño se guarda como un texto de Properties en base64, con la fecha. Para comparar: sin la fecha y en orden.
    static String aTexto(String b64) {
        try {
            List<String> l = new ArrayList<>();
            for (String x : new String(Base64.getDecoder().decode(b64), StandardCharsets.UTF_8).split("\\R")) if (!x.startsWith("#") && !x.isBlank()) l.add(x);
            Collections.sort(l);
            return String.join("\n", l);
        } catch (Exception e) { return ""; }
    }

    static String aBase64(String texto) { return Base64.getEncoder().encodeToString(texto.getBytes(StandardCharsets.UTF_8)); }
}
