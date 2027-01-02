import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.List;
import java.util.function.LongConsumer;

/** 2.79: la banda aérea entera, en una tira: lo claro es lo que se ve ahora en la cascada. Se pincha o se arrastra para ir a otro trozo. */
final class BarraBanda extends JComponent {
    private final long de, a;
    private final LongConsumer alElegir;
    private long medio = 0, oye = 0, arrastra = 0;
    private double ancho = 0;
    private List<Long> rayas = List.of();

    BarraBanda(long de, long a, LongConsumer alElegir) {
        this.de = de;
        this.a = a;
        this.alElegir = alElegir;
        setPreferredSize(new Dimension(400, 32));
        setMinimumSize(new Dimension(200, 32));
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setToolTipText("La banda aérea entera. Pincha o arrastra para ver otro trozo en la cascada");
        MouseAdapter m = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { mover(e); }
            @Override public void mouseDragged(MouseEvent e) { mover(e); }
            @Override public void mouseReleased(MouseEvent e) { if (arrastra == 0) return; long h = arrastra; arrastra = 0; BarraBanda.this.alElegir.accept(h); repaint(); }
            private void mover(MouseEvent e) { if (!SwingUtilities.isLeftMouseButton(e) || ancho <= 0) return; arrastra = dentro(de + Math.round((e.getX() - 1) * (double) (BarraBanda.this.a - de) / util())); repaint(); }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
    }
    private int util() { return Math.max(1, getWidth() - 2); }
    private long dentro(long h) { long l = Math.round(ancho / 2); return Math.max(de + l, Math.min(a - l, h)); }
    private int x(double h) { return 1 + (int) Math.round((h - de) * util() / (a - de)); }

    void ver(long medio, double ancho, long oye, List<Long> rayas) {
        if (medio == this.medio && ancho == this.ancho && oye == this.oye && rayas.equals(this.rayas)) return;
        this.medio = medio; this.ancho = ancho; this.oye = oye; this.rayas = rayas;
        repaint();
    }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int w = util(), h = getHeight(), alto = h - 15;
        g.setColor(EstiloB26.CAMPO);
        g.fillRect(1, 0, w, alto);
        if (ancho > 0) {
            long m = arrastra != 0 ? arrastra : medio;
            int x0 = Math.max(1, x(m - ancho / 2)), x1 = Math.min(1 + w, x(m + ancho / 2));
            g.setColor(new Color(70, 110, 175));
            g.fillRect(x0, 0, Math.max(3, x1 - x0), alto);
        }
        g.setColor(EstiloB26.AMBAR);
        for (long r : rayas) g.drawLine(x(r), alto / 2, x(r), alto - 1);
        g.setColor(new Color(240, 60, 60));
        if (oye > 0) g.fillRect(x(oye) - 1, 0, 2, alto);
        g.setColor(EstiloB26.LINEA);
        g.drawRect(1, 0, w - 1, alto - 1);
        g.setFont(new Font("Arial", Font.PLAIN, 11));
        g.setColor(EstiloB26.NOTA);
        FontMetrics f = g.getFontMetrics();
        for (long q = de; q <= a; q += 1_000_000) {
            long n = q / 1_000_000;
            g.drawLine(x(q), alto, x(q), alto + 2);
            if (q != de && q != a && (n % 2 != 0 || a - q < 1_500_000)) continue;
            String t = n + (q == a ? " MHz" : "");
            int tw = f.stringWidth(t);
            g.drawString(t, Math.max(1, Math.min(1 + w - tw, x(q) - tw / 2)), h - 2);
        }
        g.dispose();
    }
}
