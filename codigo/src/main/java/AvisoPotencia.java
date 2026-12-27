// 2.57 (Javier, 27-dic-2026): «como no podemos modificar la potencia, antes de transmitir, un aviso con la potencia a la que está la emisora».
import java.awt.*;
import javax.swing.*;

/**
 * En las emisoras que dejan leer la potencia pero no cambiarla (FT-857 y 897): antes de transmitir desde el programa dice a cuánto está puesta y pregunta.
 * La primera vez en cada banda (y otra vez al cambiar), al empezar en digitales o con la baliza de WSPR, y si alguien sube la potencia después de decir que sí.
 * El botón del micrófono es de la emisora: ahí el programa no puede preguntar nada.
 */
final class AvisoPotencia {
    private AvisoPotencia() { }

    static final int HABLANDO = 0, DIGITALES = 1, WSPR = 2;
    /** A qué se ha dicho que sí en cada caso: en qué banda y hasta cuántos vatios. */
    private static final String[] dicho = {"", "", ""};
    private static final int[] hasta = new int[3];
    private static volatile String banda = "";

    static void olvidar(int uso) { dicho[uso] = ""; }
    /** Lo llama la lectura de la emisora: al cambiar de banda (o de conexión) se vuelve a preguntar. */
    static void enBanda(RigDirecto r) {
        String b = zona(hz(r));
        if (b.equals(banda)) return;
        banda = b;
        for (int i = 0; i < dicho.length; i++) dicho[i] = "";
    }

    private static RigDirecto suya(ControlEmisora cat) {
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        RigDirecto r = RigDirecto.actual;
        return r != null && cat.catConectado() && YaesuTodoModo.vale(e) && Memoria857.vale(e.modelo) ? r : null;
    }
    /** Donde va a transmitir: con SPLIT, el otro VFO, que puede estar en otra banda y con otra potencia. */
    private static long hz(RigDirecto r) {
        int t = r.getInt("Split") == RigDirecto.PM_SPLITON ? r.getInt("FreqTx") : 0;
        return t > 0 ? t : r.getInt("Freq");
    }
    private static String donde(ControlEmisora cat, RigDirecto r) { return cat.sesionCat + "|" + zona(hz(r)); }
    private static String zona(long hz) { String b = ClustersDX.banda(hz); return b.isEmpty() ? hz / 1_000_000 + " MHz" : b; }

    /** ¿Hay que preguntar antes de transmitir? */
    static boolean toca(ControlEmisora cat, int uso) {
        RigDirecto r = suya(cat);
        return r != null && (!dicho[uso].equals(donde(cat, r)) || r.dentro.vatios(hz(r)) > hasta[uso]);
    }

    /** La potencia puesta, si es de las que solo se pueden leer; -1 = no es de esas o no se sabe. */
    static int vatios(ControlEmisora cat) {
        RigDirecto r = suya(cat);
        return r == null || !r.leeDentro() ? -1 : r.dentro.vatios(hz(r));
    }

    /** ¿Se puede transmitir? Si hace falta, lo pregunta. En el hilo de la pantalla. */
    static boolean dejar(ControlEmisora cat, Component padre, int uso) {
        if (!toca(cat, uso)) return true;
        RigDirecto r = suya(cat);
        String corto = Memoria857.nombre(ControlEmisora.emisoraActiva().modelo), pintado[] = {""};
        JLabel grande = new JLabel(" ", SwingConstants.CENTER), texto = new JLabel();
        grande.setFont(new Font("Arial", Font.BOLD, 40));
        grande.setForeground(LibroGuardiaUI.TEMA_AMBAR);
        texto.setFont(new Font("Arial", Font.PLAIN, 14));
        Runnable pinta = () -> {
            int w = vatios(cat);
            String b = nombre(cat.app.bandaPorFrecuencia(hz(r))), g = w > 0 ? w + " W" : r.seLee >= 0 ? "…" : "¿? W";
            if ((g + b).equals(pintado[0])) return;
            pintado[0] = g + b;
            grande.setText(g);
            texto.setText("<html><div style='width:330px'>" + (w > 0 ? "La <b>" + corto + "</b> está puesta a <b>" + w + " W</b>" + b + " y va a transmitir a esa potencia."
                    : r.seLee >= 0 ? "Leyendo a qué potencia está la <b>" + corto + "</b>" + b + "…"
                    : "No he podido leer a qué potencia está la <b>" + corto + "</b>. Mírala en la emisora, en su menú 075.")
                    + "<br><br>Desde aquí no se puede cambiar. En la emisora:<br><b>1.</b> Mantén <b>FUNC</b> un segundo.<br><b>2.</b> Gira <b>SELECT</b> hasta el <b>075</b>."
                    + "<br><b>3.</b> Pon los vatios con la rueda grande.<br><b>4.</b> Mantén <b>FUNC</b> un segundo para guardarlo." + (w > 0 ? " Aquí se verá al momento." : "") + (uso == HABLANDO ? "" : "<br><br>Para cortar cuando quieras, el botón PARAR.")
                    + "<br><br><b>¿Seguro que quieres transmitir" + (w > 0 ? " a " + w + " W" : "") + "?</b></div></html>");
            texto.setPreferredSize(null);
            Dimension t = texto.getPreferredSize();
            texto.setPreferredSize(new Dimension(t.width + 24, t.height));      // con holgura: si le falta un punto de ancho, baja una palabra de línea y tapa los botones
            if (SwingUtilities.getWindowAncestor(texto) instanceof Window v && v.isShowing()) v.pack();
        };
        pinta.run();
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.setOpaque(false);
        p.add(grande, BorderLayout.NORTH);
        p.add(texto, BorderLayout.CENTER);
        Timer vivo = new Timer(300, e -> pinta.run());      // si baja la potencia con el aviso abierto, se ve
        vivo.start();
        Object[] op = {"Sí, transmitir", "No"};
        int n;
        try { n = JOptionPane.showOptionDialog(padre, p, "Potencia de la emisora", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, op, op[1]); }
        finally { vivo.stop(); }
        if (n != 0 || suya(cat) != r) return false;
        int w = vatios(cat);
        dicho[uso] = donde(cat, r);
        hasta[uso] = w > 0 ? w : 1000;
        return true;
    }

    private static String nombre(String b) { return b == null || b.isEmpty() ? "" : " en " + b.replaceAll("^(\\d+)(c?m)$", "$1 $2"); }
}
