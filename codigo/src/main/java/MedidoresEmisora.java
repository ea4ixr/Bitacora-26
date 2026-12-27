import javax.swing.*;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;

/**
 * 2.46 (Javier, 24-dic-2026): S-meter de aguja y, al lado, todos los medidores a la vez (S, potencia, ROE, ALC y compresión).
 * Hay uno encima de cada VFO: el del VFO en uso se ve encendido (ámbar, con una luz azul por debajo y la aguja roja) y el del otro, apagado (gris).
 * La emisora da un dato unas pocas veces por segundo; entre dato y dato la aguja y las barras se mueven solas, poco a poco,
 * hasta el valor nuevo: por eso se ve fluido. Solo dibuja: quien pregunta a la emisora es ControlEmisora.
 */
class MedidoresEmisora extends JComponent {
    private static final boolean PEQ = LibroGuardiaUI.PANTALLA_PEQUENA;
    static final int ALTO = PEQ ? 56 : 72;
    private static final String[] NOMBRES = {"S", "PO", "ROE", "ALC", "COMP"};
    private static final Color ROJO = new Color(255, 84, 66), NARANJA = new Color(255, 140, 40);

    /** Los colores de un medidor encendido y de uno apagado. Sin fondo propio: se dibuja sobre la pantalla del VFO, como las cifras. */
    private record Paleta(Color marca, Color fuerte, Color rotulo, Color valor, Color segOn, Color segOff, Color aguja) { }
    private static final Color AMB = LibroGuardiaUI.TEMA_AMBAR;
    private static Color alfa(Color c, int a) { return new Color(c.getRed(), c.getGreen(), c.getBlue(), a); }
    /** Encendido: todo en ámbar, como las cifras de la frecuencia, y la aguja roja. */
    private static final Paleta AMBAR = new Paleta(new Color(226, 172, 66), AMB, new Color(196, 150, 60), AMB, AMB, alfa(AMB, 34), new Color(255, 52, 40));
    private Paleta paleta() { return encendido ? AMBAR : APAGADO; }
    private static final Paleta APAGADO = new Paleta(new Color(118, 126, 140), new Color(118, 126, 140), new Color(96, 106, 122), new Color(118, 126, 140),
            new Color(150, 156, 166), new Color(30, 37, 49), new Color(112, 119, 132));

    private final double[] quiere = new double[5], muestra = new double[5];   // 0..1
    private final String[] texto = {"–", "–", "–", "–", "–"};
    private final int[] aviso = new int[5];   // 0 normal, 1 ojo, 2 mal (solo la ROE)
    private final long[] cuando = new long[5];
    private double aguja = 0, pico = 0, picoQuiere = 0;
    private String textoPico = "";
    private long picoMs = 0;
    private boolean tx = false, encendido = false, enTantoPorCiento = false;
    private boolean conMod = false;      // 2.57: FT-857 y 897: en vez de la compresión dan la modulación, y el ALC y la modulación, en rayas de 0 a 9
    private final Timer reloj = new Timer(33, e -> paso());   // unas 30 veces por segundo
    // Lo que no se mueve (escalas, rótulos, luz del fondo) se dibuja una sola vez y se guarda
    private BufferedImage fijo;
    private String firmaFijo = "";

    MedidoresEmisora() {
        setPreferredSize(new Dimension(PEQ ? 440 : 520, ALTO));
        setMinimumSize(new Dimension(200, ALTO));
        setToolTipText(AYUDA);
    }

    /** Encendido = el del VFO en uso, con la emisora conectada. Apagado = gris y con la aguja en reposo. */
    void setEncendido(boolean si) {
        if (si == encendido) return;
        encendido = si;
        if (!si) vaciar();
        repaint();
    }

    /** La TS-870 no dice vatios ni dB, solo cuánto marca su medidor: las escalas salen en tanto por ciento. */
    void setEnTantoPorCiento(boolean si) {
        if (si == enTantoPorCiento) return;
        enTantoPorCiento = si;
        repaint();
    }

    void setConModulacion(boolean si) {
        if (si == conMod) return;
        conMod = si;
        repaint();
    }

    // ---------------- lo que llega de la emisora (desde cualquier hilo)
    /** Señal: 0..9 = S0..S9 y luego 1 más por cada 10 dB (15 = S9+60). */
    void senal(double s) { poner(0, s <= 9 ? s / 18 : .5 + (s - 9) / 12, s < 9.05 ? "S" + Math.round(s) : "S9+" + Math.round((s - 9) * 10), 0); }
    void potenciaW(double w) { poner(1, sitioVatios(w), (w < 9.95 ? coma(w) : String.valueOf(Math.round(w))) + " W", 0); }
    void potenciaPorCiento(double x) { poner(1, x, Math.round(x * 100) + " %", 0); }
    void roe(double x) { poner(2, Math.max(.02, sitioRoe(x)), x >= 9.9 ? "∞" : x > 5 ? "> 5" : coma(x), x >= 3 ? 2 : x >= 2 ? 1 : 0); }
    /** 2.49: FT-817, 857 y 897: la potencia, a saltos (ocho rayas), y de la ROE solo dicen si es alta o no. */
    void potenciaAprox(double w) { poner(1, sitioVatios(w), "≈" + (w < 9.95 ? coma(w) : String.valueOf(Math.round(w))) + " W", 0); }
    void roeAlta(boolean si) { poner(2, si ? 1 : .05, si ? "ALTA" : "BIEN", si ? 2 : 0); }
    // 2.57: lo que dice la orden BD de la FT-857, a saltos. La ROE de cada salto es la de la FT-817 (Hamlib): en la 857 está sin contrastar
    private static final double[] ROE_SALTOS = {1, 1.4, 1.8, 2.1, 2.3, 3.7, 6, 7, 8, 9, 10};
    void roeSaltos(int n) {
        double x = ROE_SALTOS[Math.min(n, ROE_SALTOS.length - 1)];
        poner(2, n == 0 ? .05 : sitioRoe(x), n == 0 ? "< 1,4" : x > 5 ? "> 5" : "≈" + coma(x), x >= 3 ? 2 : x >= 2 ? 1 : 0);
    }
    void alcRayas(int n) { poner(3, n / 9.0, String.valueOf(n), 0); }
    void modRayas(int n) { poner(4, n / 9.0, String.valueOf(n), 0); }
    void alc(double x) { poner(3, x, Math.round(x * 100) + " %", 0); }
    void compDb(double db) { poner(4, db / 20, Math.round(db) + " dB", 0); }
    void compPorCiento(double x) { poner(4, x, Math.round(x * 100) + " %", 0); }

    // 2.47 (Javier): el voltaje al que trabaja la emisora, abajo a la izquierda de la aguja. Solo en las que lo dicen
    private static final String AYUDA = "Lo que marca la emisora: señal al recibir; potencia, ROE, ALC y compresión al transmitir";
    private String voltios = "";
    private int avisoVoltios = 0;       // 0 normal, 1 cerca del límite, 2 fuera de lo que admite la emisora
    private long voltiosMs = 0;

    /** Voltaje de alimentación. Con «de13» (las de 13,8 V) avisa: el fabricante admite un 15 % arriba o abajo, de 11,7 a 15,9 V. */
    void voltaje(double v, boolean de13) {
        int av = !de13 ? 0 : v < 11.7 || v > 15.9 ? 2 : v < 12.4 || v > 15.2 ? 1 : 0;
        String t = coma(v) + " V";
        SwingUtilities.invokeLater(() -> {
            if (!encendido) return;
            voltiosMs = System.currentTimeMillis();
            if (!reloj.isRunning()) reloj.start();
            if (t.equals(voltios) && av == avisoVoltios) return;
            voltios = t;
            avisoVoltios = av;
            setToolTipText("<html>" + AYUDA + "<br>Voltaje al que trabaja la emisora: <b>" + t + "</b>"
                    + (!de13 ? "" : av == 2 ? " · <b>FUERA DE LO NORMAL</b>: revisa la fuente y el cable (admite de 11,7 a 15,9 V)" : " (admite de 11,7 a 15,9 V)") + "</html>");
            repaint();
        });
    }
    private void sinVoltaje() { voltios = ""; avisoVoltios = 0; setToolTipText(AYUDA); }

    private static String coma(double x) { return String.format(java.util.Locale.GERMANY, "%.1f", x); }
    /** Los vatios bajos necesitan más sitio en la escala que los altos (como en el medidor de una emisora). */
    private static double sitioVatios(double w) { return Math.sqrt(Math.max(0, w) / 120); }
    /** 1 a la izquierda, 2 en el centro y 5 o más al final. */
    private static double sitioRoe(double x) {
        double[][] t = {{1, 0}, {1.5, .25}, {2, .5}, {3, .75}, {5, 1}};
        return ControlEmisora.tabla(t, x);
    }

    private void poner(int i, double x, String t, int av) {
        SwingUtilities.invokeLater(() -> {
            if (!encendido || (i == 0) == tx) return;   // llegó tarde: ya se ha cambiado de recibir a transmitir (o se ha apagado)
            quiere[i] = Math.max(0, Math.min(1, x));
            texto[i] = t;
            aviso[i] = av;
            cuando[i] = System.currentTimeMillis();
            if (i == (tx ? 1 : 0) && (quiere[i] >= picoQuiere || textoPico.isEmpty())) {
                picoQuiere = quiere[i];
                textoPico = t;
                picoMs = cuando[i];
            }
            if (!reloj.isRunning()) reloj.start();
        });
    }

    void transmite(boolean si) {
        if (si == tx) return;
        SwingUtilities.invokeLater(() -> {
            if (si == tx) return;
            tx = si;
            for (int i = 0; i < 5; i++) if ((i == 0) == si) borrar(i);
            pico = picoQuiere = 0;
            textoPico = "";
            if (!reloj.isRunning()) reloj.start();
            repaint();
        });
    }

    /** 2.52: lo que se está viendo, para «Tengo un problema…». */
    String paraInforme() {
        return "S " + texto[0] + " · PO " + texto[1] + " · ROE " + texto[2] + " · ALC " + texto[3] + (conMod ? " · MOD " : " · COMP ") + texto[4] + (textoPico.isEmpty() ? "" : " · pico " + textoPico);
    }

    private void borrar(int i) { quiere[i] = 0; texto[i] = "–"; aviso[i] = 0; }

    void vaciar() {
        tx = false;
        for (int i = 0; i < 5; i++) { borrar(i); muestra[i] = 0; }
        aguja = pico = picoQuiere = 0;
        textoPico = "";
        sinVoltaje();
        reloj.stop();
        repaint();
    }

    private void paso() {
        long ahora = System.currentTimeMillis();
        boolean cambia = false, vivo = false;
        for (int i = 0; i < 5; i++) {
            if (!texto[i].equals("–") && ahora - cuando[i] > 2500) { borrar(i); cambia = true; }   // la emisora ha dejado de contestar
            double m = acercar(muestra[i], quiere[i]);
            cambia |= m != muestra[i];
            muestra[i] = m;
            vivo |= !texto[i].equals("–") || m > 0;
        }
        if (!voltios.isEmpty()) {
            if (ahora - voltiosMs > 6000) { sinVoltaje(); cambia = true; } else vivo = true;
        }
        double q = quiere[tx ? 1 : 0], a = acercar(aguja, q);
        cambia |= a != aguja;
        aguja = a;
        double p = pico;
        if (aguja >= pico) pico = aguja;
        else if (ahora - picoMs > 1500) {   // el pico se queda un momento y luego baja
            pico = Math.max(aguja, pico - .012);
            picoQuiere = Math.min(picoQuiere, pico);
            if (pico <= aguja) textoPico = texto[tx ? 1 : 0];
        }
        cambia |= p != pico;
        if (cambia || vivo && ahora % 200 < 33) repaint();
        if (!vivo && !cambia) reloj.stop();
    }

    /** Sube deprisa y baja despacio, como una aguja de verdad. */
    private static double acercar(double de, double a) {
        double d = a - de;
        return Math.abs(d) < .002 ? a : de + d * (d > 0 ? .38 : .16);
    }

    // ---------------- medidas
    private int anchoAguja() { return Math.max(110, Math.min(PEQ ? 160 : 220, (int) (getWidth() * .39))); }

    private static final int ROTULO = PEQ ? 38 : 46, VALOR = PEQ ? 36 : 44;   // sitio para el nombre y para el valor de cada barra

    /** Dónde va la barra i (sin su rótulo ni su valor). */
    private Rectangle barra(int i) {
        int x0 = anchoAguja() + 4, w = getWidth() - x0, h = getHeight();
        if (h < 66) {   // pantalla pequeña: S a todo lo ancho y debajo los otros cuatro, de dos en dos
            double fila = (h - 4) / 3.0;
            int f = i == 0 ? 0 : i <= 2 ? 1 : 2, m = w / 2;
            int y = (int) Math.round(3 + f * fila + 8);
            if (i == 0) return new Rectangle(x0 + ROTULO, y, w - ROTULO - 44, 5);
            boolean dcha = i == 2 || i == 4;
            return new Rectangle(x0 + (dcha ? m : 0) + ROTULO, y, m - ROTULO - VALOR, 5);
        }
        double fila = (h - 5) / 5.0;
        return new Rectangle(x0 + ROTULO, (int) Math.round(3 + i * fila + 7.5), w - ROTULO - VALOR, 5);
    }

    /** Hasta dónde llega el valor de la barra i (va pegado a la derecha). */
    private int finValor(int i) {
        Rectangle b = barra(i);
        return b.x + b.width + (i == 0 ? 44 : VALOR) - 4;
    }

    /** El arco de la aguja: centro, radio y ángulo de cada lado (muy abierto, casi plano). */
    private double[] arco() {
        double w = anchoAguja(), h = getHeight(), x0 = 24, x1 = w - 14, c = x1 - x0, alto = h * (PEQ ? .30 : .29), s = c * .075;
        double r = c * c / (8 * s) + s / 2;
        return new double[]{(x0 + x1) / 2, alto + r, r, Math.toDegrees(Math.asin(c / 2 / r))};
    }

    private static Point2D punto(double[] a, double radio, double t) {
        double g = Math.toRadians(-a[3] + 2 * a[3] * t);
        return new Point2D.Double(a[0] + radio * Math.sin(g), a[1] - radio * Math.cos(g));
    }

    private static final Object[][] RAYAS = {{0.0, "0"}, {1 / 3.0, "3"}, {2 / 3.0, "6"}, {1.0, "9"}};
    private Object[][] escala(int i) {
        boolean estrecho = barra(i).width < 130;
        return switch (i) {
            case 0 -> new Object[][]{{1 / 18.0, "1"}, {3 / 18.0, "3"}, {5 / 18.0, "5"}, {7 / 18.0, "7"}, {.5, "9"}, {2 / 3.0, "+20"}, {5 / 6.0, "+40"}, {1.0, "+60"}};
            case 1 -> enTantoPorCiento ? new Object[][]{{0.0, "0"}, {.5, "50"}, {1.0, "100 %"}}
                    : estrecho ? new Object[][]{{0.0, "0"}, {sitioVatios(10), "10"}, {sitioVatios(50), "50"}, {sitioVatios(100), "100"}}
                    : new Object[][]{{0.0, "0"}, {sitioVatios(5), "5"}, {sitioVatios(10), "10"}, {sitioVatios(25), "25"}, {sitioVatios(50), "50"}, {sitioVatios(100), "100 W"}};
            case 2 -> new Object[][]{{0.0, "1"}, {.25, "1,5"}, {.5, "2"}, {.75, "3"}, {1.0, "∞"}};
            case 3 -> conMod ? RAYAS : new Object[][]{{0.0, "0"}, {.5, "50"}, {1.0, "100 %"}};
            default -> conMod ? RAYAS : enTantoPorCiento ? new Object[][]{{0.0, "0"}, {.5, "50"}, {1.0, "100 %"}} : new Object[][]{{0.0, "0"}, {.5, "10"}, {1.0, "20 dB"}};
        };
    }

    // ---------------- dibujo
    private static void suave(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    @Override protected void paintComponent(Graphics g0) {
        int w = getWidth(), h = getHeight();
        if (w < 60 || h < 20) return;
        Graphics2D g = (Graphics2D) g0.create();
        double esc = Math.max(1, g.getTransform().getScaleX());
        String firma = w + "x" + h + "@" + esc + encendido + enTantoPorCiento + conMod;
        if (fijo == null || !firma.equals(firmaFijo)) { fijo = dibujarFijo(w, h, esc); firmaFijo = firma; }
        AffineTransform antes = g.getTransform();
        g.scale(1 / esc, 1 / esc);
        g.drawImage(fijo, 0, 0, null);
        g.setTransform(antes);
        suave(g);
        Paleta p = paleta();
        // Barras: segmentos encendidos y valor
        g.setFont(new Font("Arial", Font.BOLD, PEQ ? 10 : 11));
        FontMetrics fm = g.getFontMetrics();
        for (int i = 0; i < 5; i++) {
            Rectangle b = barra(i);
            Color c = aviso[i] == 2 ? ROJO : aviso[i] == 1 ? NARANJA : p.segOn();
            segmentos(g, b, muestra[i], c);
            g.setColor(aviso[i] == 2 ? ROJO : aviso[i] == 1 ? NARANJA : texto[i].equals("–") ? p.rotulo() : p.valor());
            g.drawString(texto[i], finValor(i) - fm.stringWidth(texto[i]), b.y + 5);
        }
        // Aguja
        double[] a = arco();
        int wa = anchoAguja();
        double px = a[0], py = h + (PEQ ? 18 : 24);   // el eje queda por debajo del cristal
        g.clipRect(0, 0, wa, h);
        if (encendido) {
            if (pico > aguja + .004) linea(g, px, py, punto(a, a[2] + 2, pico), alfa(p.aguja(), 120), 1.1f, h);
            linea(g, px, py, punto(a, a[2] + 2, aguja), alfa(p.aguja(), 60), 5f, h);   // su resplandor
        }
        linea(g, px, py, punto(a, a[2] + 2, aguja), p.aguja(), 2.2f, h);
        if (encendido) {   // el valor, en grande: se lee de un vistazo
            String t = texto[tx ? 1 : 0];
            if (!t.equals("–")) {
                g.setFont(new Font("Arial", Font.BOLD, PEQ ? 11 : 15));
                g.setColor(p.valor());
                g.drawString(t, wa - 4 - g.getFontMetrics().stringWidth(t), h - (PEQ ? 2 : 4));
            }
            if (!voltios.isEmpty()) {
                g.setFont(new Font("Arial", Font.BOLD, PEQ ? 10 : 12));
                int an = g.getFontMetrics().stringWidth(voltios), y = h - (PEQ ? 2 : 5);
                if (avisoVoltios == 2) {   // fuera de lo que admite: en una placa roja, para que se vea a la primera
                    g.setColor(new Color(214, 32, 24));
                    g.fillRoundRect(2, y - (PEQ ? 10 : 12), an + 8, PEQ ? 12 : 15, 6, 6);
                    g.setColor(Color.WHITE);
                } else g.setColor(avisoVoltios == 1 ? NARANJA : p.valor());
                g.drawString(voltios, 6, y);
            }
            if (wa >= 190 && !textoPico.isEmpty() && !textoPico.equals("–")) {
                g.setFont(new Font("Arial", Font.PLAIN, 8));
                String k = "PICO " + textoPico;
                g.setColor(p.rotulo());
                g.drawString(k, wa - 4 - g.getFontMetrics().stringWidth(k), 9);
            }
        }
        g.dispose();
    }

    /** La aguja nace de la nada: arriba se ve entera y hacia abajo se desvanece (así no la corta ningún borde). */
    private static void linea(Graphics2D g, double x, double y, Point2D fin, Color c, float gordo, int h) {
        g.setPaint(new GradientPaint(0, h * .72f, c, 0, h + 1, alfa(c, 0)));
        g.setStroke(new BasicStroke(gordo, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(x, y, fin.getX(), fin.getY()));
    }

    /** Barra de rayitas; «hasta» va de 0 a 1. */
    private static void segmentos(Graphics2D g, Rectangle b, double hasta, Color c) {
        int n = (b.width + 1) / 3, on = (int) Math.round(n * hasta);
        g.setColor(c);
        for (int k = 0; k < on; k++) g.fillRect(b.x + k * 3, b.y, 2, b.height);
    }

    private static final Color LUZ = new Color(20, 34, 245);

    /** Como si una bombilla azul lo alumbrase desde abajo. */
    private static void luz(Graphics2D g, double cx, int h, double rx, double ry) {
        Graphics2D b = (Graphics2D) g.create();
        b.translate(cx, h);
        b.scale(rx / 100, ry / 100);
        b.setPaint(new RadialGradientPaint(0, 0, 100, new float[]{0f, .22f, .55f, .8f, 1f},
                new Color[]{new Color(96, 134, 255, 255), new Color(38, 60, 255, 245), alfa(LUZ, 175), alfa(LUZ, 62), alfa(LUZ, 0)}));
        b.fill(new java.awt.geom.Rectangle2D.Double(-100, -100, 200, 100));
        b.dispose();
    }

    private BufferedImage dibujarFijo(int w, int h, double esc) {
        BufferedImage im = new BufferedImage((int) Math.ceil(w * esc), (int) Math.ceil(h * esc), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = im.createGraphics();
        g.scale(esc, esc);
        suave(g);
        Paleta p = paleta();
        int wa = anchoAguja();
        double[] a = arco();
        double r = a[2], r2 = r - 6;
        if (encendido) luz(g, a[0], h, Math.min(a[0], wa - a[0]) + 6, h);
        g.setStroke(new BasicStroke(1.5f));
        g.setColor(p.marca());
        g.draw(new Arc2D.Double(a[0] - r, a[1] - r, 2 * r, 2 * r, 90 - a[3], 2 * a[3], Arc2D.OPEN));
        g.draw(new Arc2D.Double(a[0] - r2, a[1] - r2, 2 * r2, 2 * r2, 90 - a[3], 2 * a[3], Arc2D.OPEN));
        g.setColor(p.fuerte());   // de S9 para arriba
        g.setStroke(new BasicStroke(2f));
        g.draw(new Arc2D.Double(a[0] - r, a[1] - r, 2 * r, 2 * r, 90 - a[3], a[3], Arc2D.OPEN));
        Font numeros = new Font("Arial", Font.BOLD, PEQ ? 8 : 9);
        g.setFont(numeros);
        FontMetrics fm = g.getFontMetrics();
        for (int k = 1; k <= 15; k++) {   // S1..S9, +10..+60
            double t = k <= 9 ? k / 18.0 : .5 + (k - 9) / 12.0;
            boolean larga = k <= 9 ? k % 2 == 1 : k % 2 == 1;
            g.setColor(k > 9 ? p.fuerte() : p.marca());
            g.setStroke(new BasicStroke(larga ? 1.4f : 1f));
            g.draw(new Line2D.Double(punto(a, r, t), punto(a, r + (larga ? 4 : 2.5), t)));
            if (!larga) continue;
            String s = k <= 9 ? String.valueOf(k) : "+" + (k - 9) * 10;
            Point2D q = punto(a, r + 5.5, t);
            double x = Math.min(q.getX() - fm.stringWidth(s) / 2.0, wa - 3 - fm.stringWidth(s));
            g.drawString(s, (float) x, (float) q.getY());
        }
        Object[][] po = enTantoPorCiento ? new Object[][]{{0.0, "0"}, {.25, "25"}, {.5, "50"}, {.75, "75"}, {1.0, "100"}}
                : new Object[][]{{0.0, "0"}, {sitioVatios(5), "5"}, {sitioVatios(10), "10"}, {sitioVatios(25), "25"}, {sitioVatios(50), "50"}, {sitioVatios(100), "100"}};
        g.setColor(p.marca());
        g.setFont(new Font("Arial", Font.PLAIN, 8));
        fm = g.getFontMetrics();
        for (Object[] e : po) {
            double t = (Double) e[0];
            g.setStroke(new BasicStroke(1.2f));
            g.draw(new Line2D.Double(punto(a, r2, t), punto(a, r2 - 3.5, t)));
            Point2D q = punto(a, r2 - 5, t);
            String s = (String) e[1];
            g.drawString(s, (float) (q.getX() - fm.stringWidth(s) / 2.0), (float) (q.getY() + fm.getAscent() - 1));
        }
        g.setFont(new Font("Arial", Font.BOLD, 8));
        fm = g.getFontMetrics();
        g.setColor(p.rotulo());
        Point2D ini = punto(a, r, 0), ini2 = punto(a, r2, 0);
        g.drawString("S", (float) (ini.getX() - 4 - fm.stringWidth("S")), (float) ini.getY() + 1);
        g.drawString("PO", (float) (ini2.getX() - 5 - fm.stringWidth("PO")), (float) ini2.getY() + 6);
        // ---- Barras: rótulo, escala y rayitas apagadas
        for (int i = 0; i < 5; i++) {
            Rectangle b = barra(i);
            segmentos(g, b, 1, p.segOff());
            g.setColor(p.rotulo());
            g.setFont(new Font("Arial", Font.BOLD, 10));
            g.drawString(i == 4 && conMod ? "MOD" : NOMBRES[i], b.x - ROTULO + 5, b.y + 5);
            g.setFont(new Font("Arial", Font.PLAIN, 8));
            fm = g.getFontMetrics();
            double fin = -99;
            for (Object[] e : escala(i)) {
                String s = (String) e[1];
                double t = (Double) e[0], cx = b.x + b.width * t, an = fm.stringWidth(s);
                double x = Math.max(b.x - 2, Math.min(cx - an / 2, b.x + b.width + 6 - an));
                if (x < fin + 3) continue;   // no cabe: se salta
                g.drawString(s, (float) x, b.y - 1.5f);
                fin = x + an;
            }
        }
        g.dispose();
        return im;
    }
}
