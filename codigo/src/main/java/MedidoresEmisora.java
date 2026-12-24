import javax.swing.*;
import java.awt.*;
import java.awt.geom.Arc2D;
import java.awt.geom.Line2D;

/**
 * 2.46 (Javier, 24-dic-2026): S-meter de aguja y, al lado, todos los medidores a la vez (S, potencia, ROE, ALC y compresión).
 * La emisora da un dato unas pocas veces por segundo; entre dato y dato la aguja y las barras se mueven solas, poco a poco,
 * hasta el valor nuevo: por eso se ve fluido. Solo dibuja: quien pregunta a la emisora es ControlEmisora.
 */
class MedidoresEmisora extends JComponent {
    private static final boolean PEQ = LibroGuardiaUI.PANTALLA_PEQUENA;
    private static final Color FONDO = new Color(12, 19, 30), BORDE = new Color(47, 65, 95), APAGADO = new Color(27, 39, 58),
            TEXTO = new Color(205, 220, 245), GRIS = new Color(143, 166, 200), AMBAR = new Color(255, 190, 60),
            VERDE = new Color(20, 200, 20), ROJO = new Color(255, 90, 74);
    private static final String[] NOMBRES = {"S", "PO", "ROE", "ALC", "COMP"};
    private static final int ANCHO_AGUJA = PEQ ? 0 : 196;

    private final ControlEmisora cat;
    private final double[] quiere = new double[5], muestra = new double[5];   // 0..1
    private final String[] texto = {"–", "–", "–", "–", "–"};
    private final Color[] color = {VERDE, AMBAR, VERDE, VERDE, VERDE};
    private final long[] cuando = new long[5];
    private double aguja = 0, pico = 0;
    private long picoMs = 0;
    private boolean tx = false, conDatos = false;
    private final Timer reloj = new Timer(33, e -> paso());   // unas 30 veces por segundo

    MedidoresEmisora(ControlEmisora cat) {
        this.cat = cat;
        Dimension d = PEQ ? new Dimension(470, 50) : new Dimension(690, 92);
        setPreferredSize(d);
        setMinimumSize(d);
        setMaximumSize(d);
        setToolTipText("Lo que marca la emisora: señal al recibir; potencia, ROE, ALC y compresión al transmitir");
        Timer sitio = new Timer(500, e -> { boolean v = ControlEmisora.tipoMedidores(cat.emisoraActiva()) > 0; if (v != isVisible()) setVisible(v); });
        sitio.setInitialDelay(0);
        sitio.start();
        setVisible(ControlEmisora.tipoMedidores(cat.emisoraActiva()) > 0);
    }

    // ---------------- lo que llega de la emisora (desde cualquier hilo)
    /** Señal: 0..9 = S0..S9 y luego 1 más por cada 10 dB (15 = S9+60). */
    void senal(double s) {
        String t = s < 9.05 ? "S" + Math.round(s) : "S9+" + Math.round((s - 9) * 10);
        poner(0, s <= 9 ? s / 9 * .6 : .6 + (s - 9) / 6 * .4, t, s > 9 ? AMBAR : VERDE);
    }
    void potencia(double x, String t) { poner(1, x, t, AMBAR); }
    void roe(double x, String t, int aviso) { poner(2, Math.max(.03, x), t, aviso == 2 ? ROJO : aviso == 1 ? AMBAR : VERDE); }
    void alc(double x, String t) { poner(3, x, t, VERDE); }
    void comp(double x, String t) { poner(4, x, t, VERDE); }

    private void poner(int i, double x, String t, Color c) {
        SwingUtilities.invokeLater(() -> {
            if ((i == 0) == tx) return;   // llegó tarde: ya se ha cambiado de recibir a transmitir
            quiere[i] = Math.max(0, Math.min(1, x));
            texto[i] = t;
            color[i] = c;
            cuando[i] = System.currentTimeMillis();
            conDatos = true;
            if (!reloj.isRunning()) reloj.start();
        });
    }

    void transmite(boolean si) {
        if (si == tx) return;
        SwingUtilities.invokeLater(() -> {
            if (si == tx) return;
            tx = si;
            for (int i = 0; i < 5; i++) if ((i == 0) == si) borrar(i);
            pico = 0;
            if (!reloj.isRunning()) reloj.start();
            repaint();
        });
    }

    private void borrar(int i) { quiere[i] = 0; texto[i] = "–"; }

    void vaciar() {
        tx = false;
        conDatos = false;
        for (int i = 0; i < 5; i++) { borrar(i); muestra[i] = 0; }
        aguja = pico = 0;
        reloj.stop();
        repaint();
    }

    private void paso() {
        long ahora = System.currentTimeMillis();
        boolean mueve = false;
        for (int i = 0; i < 5; i++) {
            if (quiere[i] > 0 && ahora - cuando[i] > 2500) borrar(i);   // la emisora ha dejado de contestar
            muestra[i] = acercar(muestra[i], quiere[i]);
            mueve |= muestra[i] != quiere[i];
        }
        double q = quiere[tx ? 1 : 0];
        aguja = acercar(aguja, q);
        if (aguja >= pico) { pico = aguja; picoMs = ahora; }
        else if (ahora - picoMs > 1200) pico = Math.max(aguja, pico - .012);
        mueve |= aguja != q || pico > aguja;
        for (double x : quiere) mueve |= x > 0;   // para darse cuenta de que deja de contestar
        repaint();
        if (!mueve) reloj.stop();
    }

    /** Sube deprisa y baja despacio, como una aguja de verdad. */
    private static double acercar(double de, double a) {
        double d = a - de;
        return Math.abs(d) < .002 ? a : de + d * (d > 0 ? .38 : .16);
    }

    // ---------------- dibujo
    @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        if (!conDatos) { g2.dispose(); return; }   // sin emisora no se ve nada, pero el sitio queda guardado
        int w = getWidth(), h = getHeight();
        if (ANCHO_AGUJA > 0) {
            caja(g2, 0, 0, ANCHO_AGUJA, h);
            pintarAguja(g2, ANCHO_AGUJA, h);
        }
        int x = ANCHO_AGUJA == 0 ? 0 : ANCHO_AGUJA + 8;
        caja(g2, x, 0, w - x, h);
        if (PEQ) {   // S a todo lo ancho y, debajo, los otros cuatro de dos en dos
            int m = (w - 12) / 2;
            barra(g2, 0, 6, 3, w - 12, 15);
            barra(g2, 1, 6, 18, m - 8, 15);
            barra(g2, 2, 6 + m, 18, m, 15);
            barra(g2, 3, 6, 33, m - 8, 15);
            barra(g2, 4, 6 + m, 33, m, 15);
        } else {
            int alto = (h - 8) / 5;
            for (int i = 0; i < 5; i++) barra(g2, i, x + 8, 4 + i * alto, w - x - 16, alto);
        }
        g2.dispose();
    }

    private static void caja(Graphics2D g, int x, int y, int w, int h) {
        g.setColor(FONDO);
        g.fillRoundRect(x, y, w - 1, h - 1, 10, 10);
        g.setColor(BORDE);
        g.drawRoundRect(x, y, w - 1, h - 1, 10, 10);
    }

    private void barra(Graphics2D g, int i, int x, int y, int w, int h) {
        g.setFont(new Font("Arial", Font.BOLD, 11));
        FontMetrics fm = g.getFontMetrics();
        int base = y + (h + fm.getAscent() - fm.getDescent()) / 2;
        g.setColor(TEXTO);
        g.drawString(NOMBRES[i], x, base);
        int ancho = fm.stringWidth("S9+60") + 4, bx = x + 40, bw = w - 40 - ancho - 6, bh = Math.min(10, h - 5), by = y + (h - bh) / 2;
        g.setColor(APAGADO);
        g.fillRoundRect(bx, by, bw, bh, 4, 4);
        int lleno = (int) Math.round(bw * muestra[i]);
        if (lleno > 1) { g.setColor(color[i]); g.fillRoundRect(bx, by, lleno, bh, 4, 4); }
        if (i == 0) {   // rayita del S9
            g.setColor(GRIS);
            g.fillRect(bx + (int) (bw * .6), by, 1, bh);
        }
        g.setColor(texto[i].equals("–") ? GRIS : color[i] == ROJO ? ROJO : AMBAR);
        g.drawString(texto[i], x + w - fm.stringWidth(texto[i]), base);
    }

    private void pintarAguja(Graphics2D g, int w, int h) {
        double cx = w / 2.0, cy = h + 34, r = h + 8;   // el eje queda por debajo de la caja
        double abre = 46;
        g.setStroke(new BasicStroke(1.6f));
        g.setColor(TEXTO);
        g.draw(new Arc2D.Double(cx - r, cy - r, 2 * r, 2 * r, 90 - abre, 2 * abre, Arc2D.OPEN));
        String[] marcas = tx ? new String[]{"0", "25", "50", "75", "100"} : new String[]{"1", "3", "5", "7", "9", "+20", "+40", "+60"};
        double[] sitio = tx ? new double[]{0, .25, .5, .75, 1} : new double[]{.0667, .2, .3333, .4667, .6, .7333, .8667, 1};
        if (!tx) {
            g.setColor(ROJO);
            g.setStroke(new BasicStroke(3f));
            g.draw(new Arc2D.Double(cx - r, cy - r, 2 * r, 2 * r, 90 - abre, 2 * abre * .4, Arc2D.OPEN));
        }
        g.setFont(new Font("Arial", Font.BOLD, 10));
        FontMetrics fm = g.getFontMetrics();
        g.setStroke(new BasicStroke(1.4f));
        for (int i = 0; i < marcas.length; i++) {
            double a = Math.toRadians(-abre + 2 * abre * sitio[i]);
            g.setColor(TEXTO);
            g.draw(new Line2D.Double(cx + (r - 5) * Math.sin(a), cy - (r - 5) * Math.cos(a), cx + r * Math.sin(a), cy - r * Math.cos(a)));
            double tx1 = cx + (r + 9) * Math.sin(a), ty1 = cy - (r + 9) * Math.cos(a);
            g.drawString(marcas[i], (float) (tx1 - fm.stringWidth(marcas[i]) / 2.0), (float) (ty1 + fm.getAscent() / 2.0 - 1));
        }
        Shape antes = g.getClip();
        g.clipRect(2, 2, w - 5, h - 24);
        linea(g, cx, cy, r - 6, pico, abre, new Color(143, 166, 200, 150), 1.2f);
        linea(g, cx, cy, r - 6, aguja, abre, AMBAR, 2.4f);
        g.setClip(antes);
        g.setFont(new Font("Arial", Font.BOLD, 13));
        fm = g.getFontMetrics();
        String t = texto[tx ? 1 : 0];
        int tw = fm.stringWidth(t) + 10;
        g.setColor(FONDO);
        g.fillRoundRect((int) cx - tw / 2, h - 21, tw, 17, 6, 6);
        g.setColor(AMBAR);
        g.drawString(t, (int) cx - fm.stringWidth(t) / 2, h - 7);
    }

    private static void linea(Graphics2D g, double cx, double cy, double r, double x, double abre, Color c, float gordo) {
        double a = Math.toRadians(-abre + 2 * abre * x);
        g.setColor(c);
        g.setStroke(new BasicStroke(gordo, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(cx, cy, cx + r * Math.sin(a), cy - r * Math.cos(a)));
    }
}
