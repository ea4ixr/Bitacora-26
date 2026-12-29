import javax.swing.*;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 2.63 (Javier, 29-dic-2026): banner flotante de la cuadrícula de bandas y modos. Con el ratón encima de una casilla marcada dice cuántas veces se ha
 * hecho contacto con ese indicativo en esa banda, con qué modos y en qué fechas; y debajo, el total con él. No coge el foco ni se puede pulsar.
 */
class BannerTrabajado extends JWindow {

    private static final boolean PEQ = LibroGuardiaUI.PANTALLA_PEQUENA;
    private static final int FILAS = PEQ ? 8 : 12, X = PEQ ? 14 : 16, Y = PEQ ? 11 : 13, HUECO = 16, ARCO = PEQ ? 24 : 30;
    private static final Font TITULO = new Font("Arial", Font.BOLD, PEQ ? 13 : 15), NEGRITA = new Font("Arial", Font.BOLD, PEQ ? 11 : 13),
            NORMAL = new Font("Arial", Font.PLAIN, PEQ ? 11 : 13), PEQUE = new Font("Arial", Font.PLAIN, PEQ ? 10 : 11);

    /** Lo que se pinta: título, resumen, filas de la lista y pie. */
    private String titulo = "", resumen = "", horaDe = "", mas = "", total = "";
    private final List<String[]> filas = new ArrayList<>();      // fecha, hora, modo, veces
    private final Lienzo lienzo = new Lienzo();
    /** Esquinas redondeadas: hace falta que se pueda ver lo de detrás (en Windows 10 y 11, siempre); si no, sale cuadrado. */
    private boolean redondo = false;

    BannerTrabajado(Window duena) {
        super(duena);
        setFocusableWindowState(false);
        setType(Type.POPUP);
        EstiloB26.noTocar(lienzo);
        setContentPane(lienzo);
        getRootPane().setBorder(BorderFactory.createEmptyBorder());      // solo su línea ámbar, sin el marco de las ventanas
        try {
            if (getGraphicsConfiguration().getDevice().isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT)) {
                setBackground(new Color(0, 0, 0, 0));
                getRootPane().setOpaque(false);
                redondo = true;
            }
        } catch (Exception e) { System.err.println("[Banner] sale cuadrado: " + e); }
    }

    private static String contactos(int n) { return n + (n == 1 ? " contacto" : " contactos"); }

    /** "FT8 4 · LSB 1": los modos, del que más al que menos. */
    private static String porModos(List<PanelTrabajado.Hecho> l) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (PanelTrabajado.Hecho h : l) m.merge(h.modo(), h.veces(), Integer::sum);
        StringBuilder b = new StringBuilder();
        m.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).forEach(e -> b.append(b.length() == 0 ? "" : " · ").append(e.getKey()).append(' ').append(e.getValue()));
        return b.toString();
    }

    private static int veces(List<PanelTrabajado.Hecho> l) { int n = 0; for (PanelTrabajado.Hecho h : l) n += h.veces(); return n; }

    void poner(LibroGuardiaUI app, String indicativo, String banda, String grupo, List<PanelTrabajado.Hecho> todos) {
        List<PanelTrabajado.Hecho> aqui = new ArrayList<>();
        for (PanelTrabajado.Hecho h : todos) if (h.banda().equals(banda) && h.grupo().equals(grupo)) aqui.add(h);
        titulo = indicativo;
        resumen = banda + " · " + PanelTrabajado.nombreGrupo(grupo) + ": " + contactos(veces(aqui));
        boolean local = app.horaLocal();      // la hora, como la enseña la tabla
        horaDe = local ? "Hora local" : "Hora UTC";
        filas.clear();
        int caben = aqui.size() <= FILAS + 1 ? aqui.size() : FILAS;      // «y 1 más» ocupa lo mismo que ponerlo
        for (int i = 0; i < caben; i++) {
            PanelTrabajado.Hecho h = aqui.get(i);
            String[] f = local ? app.convertirFechaHora(h.fecha(), h.hora(), true) : new String[]{h.fecha(), h.hora()};
            filas.add(new String[]{f[0], f[1], h.modo(), h.veces() > 1 ? "×" + h.veces() : ""});
        }
        mas = aqui.size() > caben ? "y " + (aqui.size() - caben) + " más antiguos" : "";
        total = todos.size() > aqui.size() ? "En total con " + indicativo + ": " + contactos(veces(todos)) + "  (" + porModos(todos) + ")"
                : porModos(aqui).contains(" · ") ? porModos(aqui) : "";      // todos aquí y con el mismo modo: no hay nada que resumir
        lienzo.medir();
        lienzo.invalidate();      // sin esto, la ventana se queda con la medida del banner anterior
        pack();
        lienzo.repaint();
    }

    /** Debajo de la cuadrícula y centrado en la casilla; si no cabe, encima. Sin salirse de la pantalla. */
    void colocar(Rectangle casilla, GraphicsConfiguration gc) {
        Rectangle p = gc == null ? GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds() : gc.getBounds();
        if (gc != null) { Insets i = Toolkit.getDefaultToolkit().getScreenInsets(gc); p = new Rectangle(p.x + i.left, p.y + i.top, p.width - i.left - i.right, p.height - i.top - i.bottom); }
        int x = casilla.x + casilla.width / 2 - getWidth() / 2, y = casilla.y + casilla.height + 6;
        if (y + getHeight() > p.y + p.height) y = casilla.y - getHeight() - 6;
        x = Math.max(p.x + 4, Math.min(x, p.x + p.width - getWidth() - 4));
        setLocation(x, Math.max(p.y, y));
    }

    private final class Lienzo extends JComponent {
        private int anchoFecha, anchoHora, anchoModo;

        void medir() {
            FontMetrics t = getFontMetrics(TITULO), n = getFontMetrics(NEGRITA), f = getFontMetrics(NORMAL), q = getFontMetrics(PEQUE);
            anchoFecha = q.stringWidth("Fecha"); anchoHora = q.stringWidth(horaDe); anchoModo = q.stringWidth("Modo");
            int anchoVeces = 0;
            for (String[] x : filas) {
                anchoFecha = Math.max(anchoFecha, f.stringWidth(x[0]));
                anchoHora = Math.max(anchoHora, f.stringWidth(x[1]));
                anchoModo = Math.max(anchoModo, n.stringWidth(x[2]));
                if (!x[3].isEmpty()) anchoVeces = Math.max(anchoVeces, 8 + n.stringWidth(x[3]));
            }
            int w = Math.max(t.stringWidth(titulo), Math.max(n.stringWidth(resumen), Math.max(f.stringWidth(mas), f.stringWidth(total))));
            w = Math.max(w, anchoFecha + HUECO + anchoHora + HUECO + anchoModo + anchoVeces);
            int h = Y + t.getHeight() + 2 + n.getHeight() + 13 + q.getHeight() + 2 + filas.size() * (f.getHeight() + 2) + (mas.isEmpty() ? 0 : f.getHeight() + 2) + (total.isEmpty() ? 0 : 11 + f.getHeight()) + Y;
            setPreferredSize(new Dimension(w + X * 2, h));
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            if (redondo) {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                Shape forma = new RoundRectangle2D.Float(0.75f, 0.75f, w - 1.5f, h - 1.5f, ARCO, ARCO);
                g.setColor(EstiloB26.CAMPO);
                g.fill(forma);
                g.setColor(EstiloB26.AMBAR);
                g.setStroke(new BasicStroke(1.5f));
                g.draw(forma);
                g.setStroke(new BasicStroke(1f));
            } else {
                g.setColor(EstiloB26.CAMPO);
                g.fillRect(0, 0, w, h);
                g.setColor(EstiloB26.AMBAR);
                g.drawRect(0, 0, w - 1, h - 1);
            }
            int y = Y;
            y = linea(g, titulo, TITULO, EstiloB26.AMBAR, X, y) + 2;
            y = linea(g, resumen, NEGRITA, EstiloB26.TEXTO, X, y) + 6;
            g.setColor(EstiloB26.LINEA);
            g.drawLine(X, y, w - X, y);
            y += 7;
            int xh = X + anchoFecha + HUECO, xm = xh + anchoHora + HUECO, xv = xm + anchoModo + 8;
            linea(g, "Fecha", PEQUE, EstiloB26.NOTA, X, y);
            linea(g, horaDe, PEQUE, EstiloB26.NOTA, xh, y);
            y = linea(g, "Modo", PEQUE, EstiloB26.NOTA, xm, y) + 2;
            for (String[] f : filas) {
                linea(g, f[2], NEGRITA, EstiloB26.AMBAR, xm, y);
                if (!f[3].isEmpty()) linea(g, f[3], NEGRITA, EstiloB26.TEXTO, xv, y);
                linea(g, f[1], NORMAL, EstiloB26.TEXTO, xh, y);
                y = linea(g, f[0], NORMAL, EstiloB26.TEXTO, X, y) + 2;
            }
            if (!mas.isEmpty()) y = linea(g, mas, NORMAL, EstiloB26.NOTA, X, y) + 2;
            if (!total.isEmpty()) {
                g.setColor(EstiloB26.LINEA);
                g.drawLine(X, y + 3, w - X, y + 3);
                linea(g, total, NORMAL, EstiloB26.TEXTO, X, y + 11);
            }
            g.dispose();
        }

        /** Pinta un texto con su parte de arriba en y; devuelve dónde acaba. */
        private int linea(Graphics2D g, String s, Font f, Color c, int x, int y) {
            FontMetrics m = getFontMetrics(f);
            g.setFont(f);
            g.setColor(c);
            g.drawString(s, x, y + m.getAscent());
            return y + m.getHeight();
        }
    }
}
