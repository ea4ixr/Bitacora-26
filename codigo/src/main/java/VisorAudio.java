import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;

/**
 * 2.46 (dibujo de Javier, 24-dic-2026): lo que se oye en la emisora, siempre a la vista: una cascada pequeña y un ecualizador.
 * En la pantalla grande van a la derecha del VFO B, una encima del otro; en las demás, debajo del mapa, uno al lado del otro.
 * Solo dibuja: el sonido lo prepara CascadaAudio, y cuándo se escucha lo decide ControlEmisora (vigilarAudio).
 */
final class VisorAudio extends JPanel {
    private static final Color LINEA = LibroGuardiaUI.TEMA_LINEA, LINEA_APAGADA = new Color(52, 66, 90), NUMEROS = new Color(150, 164, 188);
    private final Cascada cascada = new Cascada();
    private final Ecualizador ecualizador = new Ecualizador();
    private boolean encendido = false;
    private String aviso = "";
    private Runnable alPulsar;

    VisorAudio() {
        super(null);
        setOpaque(false);
        add(cascada);
        add(ecualizador);
        cascada.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (alPulsar != null && SwingUtilities.isLeftMouseButton(e)) alPulsar.run(); }
        });
        poner("", null);
    }

    /** Funcionando (aviso = null) o apagado, con lo que haya que decir ("" = nada). alPulsar: qué hace al pinchar en el aviso. */
    void poner(String aviso, Runnable alPulsar) {
        boolean si = aviso == null;
        String t = si ? "" : aviso;
        if (si == encendido && t.equals(this.aviso) && (alPulsar == null) == (this.alPulsar == null)) return;
        this.aviso = t;
        this.alPulsar = alPulsar;
        cascada.setCursor(alPulsar == null ? null : Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        cascada.setToolTipText(alPulsar != null ? "Pulsa para elegir por dónde entra el sonido de la emisora" : "Lo que se oye en la emisora, colocado en su frecuencia (la raya roja es la del dial)");
        if (si != encendido) {
            encendido = si;
            cascada.vaciar();
            ecualizador.vaciar();
        }
        repaint();
    }

    void linea(float[] db, float ruido, String modo, long dial) { if (encendido && isShowing()) cascada.linea(db, ruido, modo, dial); }
    void barras(float[] db) { if (encendido && isShowing()) ecualizador.barras(db); }

    @Override public Dimension getPreferredSize() { return new Dimension(280, LibroGuardiaUI.PANTALLA_PEQUENA ? 58 : 66); }   // debajo del mapa
    @Override public Dimension getMinimumSize() { return new Dimension(200, getPreferredSize().height); }

    @Override public void doLayout() {
        int w = getWidth(), h = getHeight();
        if (h >= 110) {   // una encima del otro
            int hueco = h >= 130 ? 8 : 5, a = (int) Math.round((h - hueco) * .485);
            cascada.setBounds(0, 0, w, a);
            ecualizador.setBounds(0, a + hueco, w, h - a - hueco);
        } else {
            int hueco = 6, m = (w - hueco) / 2;
            cascada.setBounds(0, 0, m, h);
            ecualizador.setBounds(m + hueco, 0, w - m - hueco, h);
        }
    }

    /** Fondo y marco como los de la pantalla de los VFO. */
    private static RoundRectangle2D caja(Graphics2D g, int w, int h) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0, 0, new Color(15, 23, 36), 0, h, new Color(9, 15, 25)));
        g.fillRoundRect(0, 0, w - 1, h - 1, 10, 10);
        return new RoundRectangle2D.Float(0, 0, w - 1, h - 1, 10, 10);
    }

    // ------------------------------------------------------------------ cascada
    private final class Cascada extends JComponent {
        private static final int ESCALA = 10;
        private BufferedImage img;
        private double ancho = 0, centro = 0;   // Hz que caben y frecuencia del centro de lo dibujado
        private float[] espectro;
        private long dial = 0;
        private double desde = 0;               // Hz del borde izquierdo, desde el dial

        private int altoEspectro() { return getHeight() >= 62 ? 17 : 13; }
        void vaciar() { img = null; espectro = null; }

        void linea(float[] db, float ruido, String modo, long nuevoDial) {
            int w = getWidth() - 2, h = getHeight() - 2 - altoEspectro() - ESCALA;
            if (w < 20 || h < 4) return;
            double[] v = ControlEmisora.ventanaAudio(modo, nuevoDial);
            double an = v[1] - v[0], c = nuevoDial + (v[0] + v[1]) / 2;
            if (img == null || img.getWidth() != w || img.getHeight() != h || an != ancho) {
                img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                Arrays.fill(puntos(), LibroGuardiaUI.PanelCascada.color(0));
                ancho = an;
                centro = c;
                espectro = null;
            }
            // Lo de antes baja una fila y, si se ha movido el dial, se corre a su sitio (cada señal se queda en su frecuencia)
            int dx = (int) Math.round((c - centro) * w / an);
            centro = Math.abs(dx) >= w ? c : centro + dx * an / w;
            int[] p = puntos();
            int fondo = LibroGuardiaUI.PanelCascada.color(0);
            for (int y = h - 1; y > 0; y--) {
                int a = y * w, de = a - w, quedan = w - Math.min(w, Math.abs(dx));
                if (quedan > 0) System.arraycopy(p, de + Math.max(0, dx), p, a + Math.max(0, -dx), quedan);
                if (dx > 0) Arrays.fill(p, a + quedan, a + w, fondo);
                else if (dx < 0) Arrays.fill(p, a, a + w - quedan, fondo);
            }
            float[] l = ControlEmisora.audioEnBanda(db, w, v, modo, nuevoDial);
            for (int x = 0; x < w; x++) p[x] = LibroGuardiaUI.PanelCascada.colorAudio(l[x], ruido);
            if (espectro == null || dx != 0) espectro = new float[w];
            for (int x = 0; x < w; x++) {
                float q = Math.max(0, Math.min(1, (l[x] - ruido + 9) / 36f));
                espectro[x] += (q - espectro[x]) * (espectro[x] == 0 ? 1 : .35f);
            }
            dial = nuevoDial;
            desde = v[0];
            repaint();
        }
        private int[] puntos() { return ((DataBufferInt) img.getRaster().getDataBuffer()).getData(); }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            int w = getWidth(), h = getHeight();
            RoundRectangle2D marco = caja(g, w, h);
            if (encendido && img != null) {
                Shape antes = g.getClip();
                g.clip(marco);
                int an = img.getWidth(), esp = altoEspectro(), y1 = 1 + esp;
                if (espectro != null && espectro.length == an) {
                    Path2D.Float raya = new Path2D.Float(), relleno = new Path2D.Float();
                    relleno.moveTo(1, y1);
                    for (int x = 0; x < an; x++) {
                        float y = y1 - espectro[x] * (esp - 2);
                        if (x == 0) raya.moveTo(1, y); else raya.lineTo(1 + x, y);
                        relleno.lineTo(1 + x, y);
                    }
                    relleno.lineTo(an, y1);
                    relleno.closePath();
                    g.setColor(new Color(28, 104, 70));
                    g.fill(relleno);
                    g.setColor(new Color(74, 190, 118));
                    g.draw(raya);
                }
                g.setColor(new Color(22, 32, 48));
                g.fillRect(1, y1, an, ESCALA);
                if (g.getTransform().getScaleX() != 1) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);   // Windows con la pantalla ampliada
                g.drawImage(img, 1, y1 + ESCALA, null);
                g.setFont(new Font("Arial", Font.PLAIN, 8));
                FontMetrics fm = g.getFontMetrics();
                g.setColor(new Color(200, 215, 235));
                double izq = dial + desde;
                int paso = ancho > 2000 ? 1000 : 500;
                for (double f = Math.ceil(izq / paso) * paso; f <= izq + ancho; f += paso) {
                    int x = 1 + (int) Math.round((f - izq) * an / ancho);
                    String t = String.format(java.util.Locale.GERMANY, paso < 1000 ? "%,.1f" : "%,.0f", f / 1000);
                    int tw = fm.stringWidth(t);
                    if (x - tw / 2 < 3 || x + tw / 2 > w - 3) continue;
                    g.drawString(t, x - tw / 2, y1 + ESCALA - 2);
                }
                int xd = 1 + (int) Math.round(-desde * an / ancho);
                g.setColor(new Color(255, 36, 36));
                g.fillRect(xd - 1, 1, 2, h - 2);
                g.setClip(antes);
            }
            g.setColor(encendido ? LINEA : LINEA_APAGADA);
            g.draw(marco);
            if (!aviso.isEmpty()) texto(g, w, h);
            g.dispose();
        }

        /** El aviso, en el centro y en las líneas que haga falta (más claro si se puede pulsar; sin llamar la atención: hay quien no usa el sonido). */
        private void texto(Graphics2D g, int w, int h) {
            g.setFont(new Font("Arial", Font.BOLD, w < 200 ? 10 : 11));
            FontMetrics fm = g.getFontMetrics();
            java.util.List<String> lineas = new java.util.ArrayList<>();
            StringBuilder l = new StringBuilder();
            for (String pal : aviso.split(" ")) {
                if (l.length() > 0 && fm.stringWidth(l + " " + pal) > w - 14) { lineas.add(l.toString()); l.setLength(0); }
                l.append(l.length() > 0 ? " " : "").append(pal);
            }
            lineas.add(l.toString());
            int y = (h - lineas.size() * fm.getHeight()) / 2 + fm.getAscent();
            g.setColor(alPulsar != null ? new Color(170, 185, 210) : new Color(110, 122, 142));
            for (String t : lineas) { g.drawString(t, (w - fm.stringWidth(t)) / 2, y); y += fm.getHeight(); }
        }
    }

    // ------------------------------------------------------------------ ecualizador
    private final class Ecualizador extends JComponent {
        private static final int N = CascadaAudio.BARRAS;
        private final Color verde = new Color(38, 150, 92), ambar = new Color(226, 150, 46), rojo = new Color(232, 62, 52), nada = new Color(26, 34, 47);
        private final float[] nivel = new float[N], pico = new float[N];
        private final int[] espera = new int[N];

        Ecualizador() { setToolTipText("El sonido de la emisora por frecuencias, de graves (izquierda) a agudos"); }
        void vaciar() { Arrays.fill(nivel, 0); Arrays.fill(pico, 0); }

        void barras(float[] db) {   // unas 23 veces por segundo: suben deprisa y bajan despacio; el pico se queda un momento
            for (int b = 0; b < N; b++) {
                float q = Math.max(0, Math.min(1, (db[b] + 80) / 80));
                nivel[b] = q > nivel[b] ? nivel[b] + (q - nivel[b]) * .6f : Math.max(q, nivel[b] - .035f);
                if (nivel[b] >= pico[b]) { pico[b] = nivel[b]; espera[b] = 16; }
                else if (--espera[b] < 0) pico[b] = Math.max(nivel[b], pico[b] - .02f);
            }
            repaint();
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            int w = getWidth(), h = getHeight();
            RoundRectangle2D marco = caja(g, w, h);
            boolean ancho = w >= 200;
            int x0 = ancho ? 28 : 8, x1 = w - (ancho ? 12 : 8), y0 = 6, y1 = h - 13, filas = Math.max(4, (y1 - y0 + 1) / 3);
            y0 = y1 - filas * 3 + 1;
            double paso = (x1 - x0) / (double) N;
            for (int b = 0; b < N; b++) {
                int xa = (int) Math.round(x0 + b * paso), an = Math.max(2, (int) Math.round(x0 + (b + 1) * paso) - xa - (paso >= 7 ? 2 : 1));
                int hasta = Math.round(filas * nivel[b]), punta = Math.round(filas * pico[b]) - 1;
                for (int f = 0; f < filas; f++) {
                    float dB = -80 + 80 * (f + .5f) / filas;
                    g.setColor(!encendido || f >= hasta && f != punta ? nada : dB > -10 ? rojo : dB > -30 ? ambar : verde);
                    g.fillRect(xa, y1 - 1 - f * 3, an, 2);
                }
            }
            g.setFont(new Font("Arial", Font.PLAIN, 8));
            FontMetrics fm = g.getFontMetrics();
            g.setColor(encendido ? NUMEROS : new Color(84, 95, 114));
            if (ancho) for (int d = 0; d >= -80; d -= 20) {
                String t = String.valueOf(d);
                g.drawString(t, x0 - 5 - fm.stringWidth(t), Math.round(y0 + (y1 - y0) * -d / 80f) + 3);
            }
            for (int f = 0; f <= 4000; f += w >= 250 ? 500 : 1000) {
                String t = f == 4000 ? "4 kHz" : f == 0 ? "0" : f < 1000 ? "500" : f % 1000 == 0 ? f / 1000 + "k" : f / 1000 + ".5k";
                double cx = x0 + (x1 - x0) * f / 4000.0, tw = fm.stringWidth(t);
                g.drawString(t, (float) Math.max(3, Math.min(w - 4 - tw, cx - tw / 2)), h - 4);
            }
            g.setColor(encendido ? LINEA : LINEA_APAGADA);
            g.draw(marco);
            g.dispose();
        }
    }
}
