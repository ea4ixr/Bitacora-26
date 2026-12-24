import javax.swing.*;
import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.function.Supplier;

/**
 * 2.47 (idea de Javier, 24-dic-2026): el filtro de la emisora, dibujado. Sale encima del mando mientras se mueve WIDTH, SHIFT, CONT., NOTCH,
 * APF, LO o HI, y al soltarlo desaparece. En azul, lo que deja pasar la emisora; en gris, lo que se está oyendo ahora (si llega su sonido).
 * Solo dibuja: los datos los da ControlEmisora y el sonido, CascadaAudio.
 */
final class GraficoFiltro extends JComponent {
    /** Todo en hercios de sonido. notch, contorno y apf: 0 = esa emisora no lo tiene (o no toca en este modo). */
    record Datos(String mando, String valor, boolean apagado, boolean cw, double lo, double hi, String izquierda, String derecha,
                 double notch, boolean notchOn, double contorno, boolean contornoOn, double apf, boolean apfOn, boolean dnf) { }

    private static final Color AZUL = new Color(92, 156, 255), DENTRO = new Color(46, 98, 200, 60), SONIDO = new Color(202, 212, 230),
            SONIDO_FUERA = new Color(74, 86, 108), AMBAR = LibroGuardiaUI.TEMA_AMBAR, VERDE = new Color(58, 200, 112), NUMEROS = new Color(140, 156, 184),
            TEXTO = new Color(196, 208, 230), APAGADO = new Color(150, 160, 178);
    private static final int CORTO_MS = 900, DESPUES_MS = 250;   // un clic suelto se ve casi un segundo; al soltar, se va enseguida

    private final Timer reloj = new Timer(45, e -> tic());
    private Supplier<Datos> datos;
    private CascadaAudio sonido;
    private long puestoMs = 0, soltadoMs = 0;
    private double techo = -20;      // el sonido más fuerte de los últimos momentos (dB): llena el dibujo
    private float[] suave = null;
    // Si se cambia de programa a medias, el ratón se suelta en otra ventana y aquí no llega el aviso
    private Window ventana;
    private final java.awt.event.WindowAdapter alIrse = new java.awt.event.WindowAdapter() {
        @Override public void windowDeactivated(java.awt.event.WindowEvent e) { soltar(); }
    };

    GraficoFiltro() { setOpaque(false); }

    /** Sale encima (o debajo, si no cabe) del bloque de mandos del filtro. */
    void mostrar(JSlider sl, Supplier<Datos> datos, CascadaAudio sonido) {
        JRootPane raiz = SwingUtilities.getRootPane(sl);
        Container fila = sl.getParent(), bloque = fila == null ? null : fila.getParent();
        if (raiz == null || bloque == null || !sl.isShowing()) return;
        JLayeredPane capa = raiz.getLayeredPane();
        Rectangle b = SwingUtilities.convertRectangle(bloque.getParent(), bloque.getBounds(), capa);
        int arriba = b.y;   // si justo encima va el rótulo («FILTRO DSP»), por encima de él
        for (Component c : bloque.getParent().getComponents()) if (c instanceof JLabel && c.isVisible()) {
            int cy = b.y - bloque.getY() + c.getY();
            if (cy < b.y && b.y - cy < 26) arriba = Math.min(arriba, cy);
        }
        int w = Math.min(440, b.width), h = w < 340 ? 128 : 150, x = b.x + (b.width - w) / 2, y = arriba - h - 5;
        if (y < 4) y = Math.min(capa.getHeight() - h - 4, b.y + b.height + 5);
        quitar();
        this.datos = datos;
        this.sonido = sonido;
        techo = -20;
        suave = null;
        if (sonido != null) sonido.conDetalle = true;
        setBounds(x, y, w, h);
        capa.add(this, JLayeredPane.POPUP_LAYER);
        capa.moveToFront(this);
        ventana = SwingUtilities.getWindowAncestor(sl);
        if (ventana != null) ventana.addWindowListener(alIrse);
        puestoMs = System.currentTimeMillis();
        soltadoMs = 0;
        reloj.start();
        repaint();
    }

    void soltar() { if (getParent() != null && soltadoMs == 0) soltadoMs = System.currentTimeMillis(); }

    private void quitar() {
        reloj.stop();
        if (ventana != null) ventana.removeWindowListener(alIrse);
        ventana = null;
        if (sonido != null) sonido.conDetalle = false;
        Container capa = getParent();
        if (capa == null) return;
        Rectangle r = getBounds();
        capa.remove(this);
        capa.repaint(r.x, r.y, r.width, r.height);
    }

    private void tic() {
        long t = System.currentTimeMillis();
        if (soltadoMs > 0 && t - soltadoMs >= DESPUES_MS && t - puestoMs >= CORTO_MS) { quitar(); return; }
        repaint();
    }

    // ------------------------------------------------------------------ dibujo
    /** Lo que deja pasar la emisora a esa frecuencia, de 0 (nada) a 1. */
    private static double pasa(Datos d, double f) {
        double borde = d.cw() ? 45 : 130, r = Math.max(0, Math.min(1, Math.min((f - d.lo()) / borde + 1, (d.hi() - f) / borde + 1)));
        if (d.notch() > 0 && d.notchOn()) r *= 1 - .94 * campana(f, d.notch(), d.cw() ? 28 : 60);
        if (d.contorno() > 0 && d.contornoOn()) r *= 1 - .45 * campana(f, d.contorno(), d.cw() ? 190 : 380);
        if (d.apf() > 0 && d.apfOn()) r *= .4 + .6 * campana(f, d.apf(), 45);
        return r;
    }
    private static double campana(double f, double centro, double ancho) { double k = (f - centro) / ancho; return Math.exp(-k * k); }

    @Override protected void paintComponent(Graphics g0) {
        Datos d = datos == null ? null : datos.get();
        if (d == null) return;
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        int w = getWidth(), h = getHeight();
        boolean estrecho = w < 340;
        RoundRectangle2D caja = new RoundRectangle2D.Double(1, 1, w - 3, h - 3, 14, 14);
        g.setPaint(new GradientPaint(0, 0, new Color(13, 20, 33), 0, h, new Color(6, 10, 18)));
        g.fill(caja);

        // Escala: en fonía, de 0 a 4 kHz; en CW, de 0 a 2 kHz (los filtros son estrechos), menos para NOTCH y CONT., que llegan más arriba
        double max = d.cw() && !d.mando().equals("NOTCH") && !d.mando().equals("CONT.") ? 2000 : 4000;
        int x0 = 14, x1 = w - 14, y0 = 30, y1 = h - 44;
        java.util.function.DoubleUnaryOperator px = f -> x0 + (x1 - x0) * Math.max(0, Math.min(max, f)) / max;
        java.util.function.DoubleUnaryOperator hz = x -> max * (x - x0) / (x1 - x0);

        // Lo que se oye ahora mismo
        float[] db = sonido == null ? null : sonido.detalle();
        if (db != null) {
            int n = x1 - x0 + 1;
            float[] col = new float[n];
            float fuerte = -200;
            for (int i = 0; i < n; i++) {
                int k0 = (int) Math.floor(hz.applyAsDouble(x0 + i - .5) / CascadaAudio.HZ_CASILLA), k1 = (int) Math.floor(hz.applyAsDouble(x0 + i + .5) / CascadaAudio.HZ_CASILLA);
                float m = -200;
                for (int k = Math.max(0, k0); k <= Math.max(k0, k1) && k < db.length; k++) m = Math.max(m, db[k]);
                col[i] = m;
                fuerte = Math.max(fuerte, m);
            }
            techo = Math.max(fuerte, techo - .35);
            if (suave == null || suave.length != n) suave = new float[n];
            double fondo = techo - 48;
            for (int i = 0; i < n; i++) {
                float q = techo < -92 ? 0 : (float) Math.max(0, Math.min(1, (col[i] - fondo) / 48));   // sin sonido, nada
                suave[i] += (q - suave[i]) * (q > suave[i] ? .7f : .3f);
            }
            for (int pasada = 0; pasada < 2; pasada++) {   // fuera del filtro, apagado; dentro, claro
                Path2D p = new Path2D.Double();
                p.moveTo(x0, y1);
                for (int i = 0; i < n; i++) p.lineTo(x0 + i, y1 - (y1 - y0 - 6) * suave[i]);
                p.lineTo(x1, y1);
                p.closePath();
                Shape antes = g.getClip();
                if (pasada == 1) g.clip(new Rectangle(0, 0, w, h).intersection(new Rectangle((int) px.applyAsDouble(d.lo()), 0, (int) Math.max(1, px.applyAsDouble(d.hi()) - px.applyAsDouble(d.lo())), h)));
                g.setColor(pasada == 0 ? SONIDO_FUERA : SONIDO);
                g.fill(p);
                g.setClip(antes);
            }
        }

        // El filtro: lo que deja pasar, con el hueco del NOTCH, el valle del CONTOUR o el pico del APF
        Path2D linea = new Path2D.Double();
        for (int x = x0; x <= x1; x++) {
            double y = y1 - (y1 - y0) * pasa(d, hz.applyAsDouble(x));
            if (x == x0) linea.moveTo(x, y); else linea.lineTo(x, y);
        }
        Path2D relleno = new Path2D.Double(linea);
        relleno.lineTo(x1, y1);
        relleno.lineTo(x0, y1);
        relleno.closePath();
        g.setColor(DENTRO);
        g.fill(relleno);
        g.setColor(new Color(58, 72, 98));
        g.drawLine(x0, y1, x1, y1);
        double centro = (px.applyAsDouble(d.lo()) + px.applyAsDouble(d.hi())) / 2;
        g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{2, 3}, 0));
        g.setColor(new Color(120, 140, 175));
        g.draw(new java.awt.geom.Line2D.Double(centro, y0 + 2, centro, y1 + 6));
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(AZUL);
        g.draw(linea);

        // Marca de la función que se está moviendo: en ámbar; en gris a rayas si está apagada
        switch (d.mando()) {
            case "NOTCH" -> marca(g, d.notch(), d.notchOn(), px, y0, y1, 6);
            case "CONT." -> marca(g, d.contorno(), d.contornoOn(), px, y0, y1, 18);
            case "APF" -> marca(g, d.apf(), d.apfOn(), px, y0, y1, 6);
            default -> { }
        }

        // El ancho, en verde, con su escala
        g.setColor(VERDE);
        g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new java.awt.geom.Line2D.Double(px.applyAsDouble(d.lo()), y1 + 4, Math.max(px.applyAsDouble(d.lo()) + 1, px.applyAsDouble(d.hi())), y1 + 4));
        g.setStroke(new BasicStroke(1f));
        g.setFont(new Font("Arial", Font.PLAIN, 9));
        FontMetrics fm = g.getFontMetrics();
        double paso = max < 3000 || !estrecho ? 500 : 1000;
        for (double f = 0; f <= max; f += paso) {
            String t = f == max ? (int) (f / 1000) + " kHz" : f == 0 ? "0" : f % 1000 == 0 ? (int) (f / 1000) + "k" : f < 1000 ? "500" : (int) (f / 1000) + ".5k";
            double cx = px.applyAsDouble(f), tw = fm.stringWidth(t);
            g.setColor(new Color(78, 94, 122));
            g.draw(new java.awt.geom.Line2D.Double(cx, y1 + 7, cx, y1 + 10));
            g.setColor(NUMEROS);
            g.drawString(t, (float) Math.max(6, Math.min(w - 8 - tw, cx - tw / 2)), y1 + 19);
        }

        // Textos: arriba, el mando que se mueve; abajo, el ancho y el desplazamiento
        g.setFont(new Font("Arial", Font.BOLD, estrecho ? 13 : 15));
        g.setColor(AMBAR);
        String t = d.mando() + "  " + d.valor();
        g.drawString(t, 14, 20);
        int ancho = g.getFontMetrics().stringWidth(t);
        g.setFont(new Font("Arial", Font.PLAIN, 11));
        if (d.apagado()) {
            String nota = "apagado: pulsa el botón " + d.mando();
            if (14 + ancho + 10 + g.getFontMetrics().stringWidth(nota) > w - (d.dnf() ? 52 : 12)) nota = "apagado";
            g.setColor(APAGADO);
            g.drawString(nota, 14 + ancho + 10, 20);
        }
        if (d.dnf()) {
            g.setColor(new Color(58, 84, 130));
            g.draw(new RoundRectangle2D.Double(w - 46, 8, 34, 15, 5, 5));
            g.setColor(TEXTO);
            g.setFont(new Font("Arial", Font.BOLD, 10));
            g.drawString("DNF", w - 46 + (34 - g.getFontMetrics().stringWidth("DNF")) / 2f + .5f, 19.5f);
        }
        g.setFont(new Font("Arial", Font.BOLD, 11));
        g.setColor(TEXTO);
        g.drawString(d.izquierda(), 14, h - 8);
        g.drawString(d.derecha(), w - 14 - g.getFontMetrics().stringWidth(d.derecha()), h - 8);
        g.setColor(new Color(AMBAR.getRed(), AMBAR.getGreen(), AMBAR.getBlue(), 190));
        g.draw(caja);
        g.dispose();
    }

    /** La «U» que cuelga de arriba en la frecuencia de la función. */
    private static void marca(Graphics2D g, double f, boolean on, java.util.function.DoubleUnaryOperator px, int y0, int y1, int medio) {
        if (f <= 0) return;
        double x = px.applyAsDouble(f), r = Math.min(medio, 7), yf = y0 + (y1 - y0) * .42;
        Path2D u = new Path2D.Double();
        u.moveTo(x - medio, y0);
        u.lineTo(x - medio, yf - r);
        u.quadTo(x - medio, yf, x - medio + r, yf);
        u.lineTo(x + medio - r, yf);
        u.quadTo(x + medio, yf, x + medio, yf - r);
        u.lineTo(x + medio, y0);
        g.setColor(on ? AMBAR : APAGADO);
        g.setStroke(on ? new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                : new BasicStroke(1.6f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10, new float[]{4, 3}, 0));
        g.draw(u);
        // y una raya hasta abajo, para leer la frecuencia en la escala
        g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{3, 3}, 0));
        g.draw(new java.awt.geom.Line2D.Double(x, yf + 2, x, y1 + 8));
    }
}
