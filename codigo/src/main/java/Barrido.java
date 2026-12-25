// 2.49: «BARRER 40m»: toda la banda de una pasada, en el sitio de la cascada (idea aprobada por Javier, 25-dic-2026).
import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import javax.swing.*;

/**
 * La emisora pasa por toda la banda en unos segundos y se apunta la señal de cada frecuencia con su medidor S; luego vuelve a donde estaba.
 * No hace falta RTL-SDR ni audio, pero sí la conexión directa por USB (por OmniRig sería muy lento). Mientras barre no se puede escuchar a nadie.
 */
final class Barrido {
    private final ControlEmisora cat;
    Barrido(ControlEmisora cat) { this.cat = cat; }

    private volatile boolean enMarcha, seVe;
    private volatile String banda = "";
    private volatile long[] hz = {};
    private volatile double[] s = {};
    private volatile int hechos;
    private long desde, hasta;
    private final List<int[]> senales = new ArrayList<>();        // {índice}
    private final List<Object[]> cajas = new ArrayList<>();       // {Rectangle, Long hz} de lo último pintado
    private JButton boton, otra;

    boolean enMarcha() { return enMarcha; }
    /** ¿Se está viendo el barrido en vez de la cascada? */
    boolean seVe() { return seVe; }

    // ------------------------------------------------------------------ por dónde se pasa
    private static final Object[][] BANDAS = {   // banda, desde, hasta y pasos, en kHz (Región 1; con el dial más arriba, hasta donde llega en las demás)
            {"160m", 1810, 2000, 1.0, 2000}, {"80m", 3500, 3800, 1.0, 4000}, {"60m", 5350, 5367, 0.5, 5410}, {"40m", 7000, 7200, 1.0, 7300}, {"30m", 10100, 10150, 0.5, 10150},
            {"20m", 14000, 14350, 1.0, 14350}, {"17m", 18068, 18168, 0.5, 18168}, {"15m", 21000, 21450, 1.5, 21450}, {"12m", 24890, 24990, 0.5, 24990}, {"10m", 28000, 29700, 5.0, 29700},
            {"6m", 50000, 50500, 2.0, 54000}, {"2m", 144000, 146000, 12.5, 148000}, {"70cm", 430000, 440000, 25.0, 440000}};

    /** Las frecuencias por las que pasa en esa banda; vacío = no se sabe barrer ahí. En CB, los 40 canales. */
    static long[] plan(String banda, long dial) {
        if ("CB".equals(banda)) {
            long[] c = ControlEmisora.canalesCb();
            Arrays.sort(c);
            return c;
        }
        for (Object[] b : BANDAS) {
            if (!b[0].equals(banda)) continue;
            double a = ((Number) b[1]).doubleValue(), z = ((Number) b[2]).doubleValue(), paso = (Double) b[3];
            if (dial > z * 1000 + 500) z = ((Number) b[4]).doubleValue();
            if (dial < a * 1000) a = Math.floor(dial / 1000.0);
            if ((z - a) / paso > 460) { z = Math.min(z, Math.max(a, dial / 1000.0 - 230 * paso) + 460 * paso); a = z - 460 * paso; }      // 6 m y 2 m de América: alrededor del dial
            long[] r = new long[(int) Math.round((z - a) / paso) + 1];
            for (int i = 0; i < r.length; i++) r[i] = Math.round((a + i * paso) * 1000);
            return r;
        }
        return new long[0];
    }

    /** Por qué no se puede barrer ahora, o null. */
    private String porQueNo() {
        if (!cat.catConectado()) return "Conecta la emisora (Conectar CAT) para barrer la banda";
        RigDirecto r = RigDirecto.actual;
        if (r == null) return "Para barrer la banda hace falta la conexión directa, sin OmniRig (Mi Estación → Mis emisoras)";
        if (!r.puedeBarrer()) return "Esta emisora no dice la señal por el cable";
        if (cat.transmiteEnPantalla()) return "Está transmitiendo: espera a que acabe";
        if (FiltrosBanda.conDigitales()) return "Cierra antes la ventana DIGITALES";
        if (RepetirCq.llamando()) return "Para antes la llamada CQ";
        if (Compartir.hayAlguien()) return "Cierra antes " + String.join(" y ", Compartir.quienes()) + ": está usando la emisora";
        if (plan(cat.bandaDe(cat.dialParaCq()), cat.dialParaCq()).length == 0) return "Ponte antes en una banda de radioaficionado o de CB";
        return null;
    }

    // ------------------------------------------------------------------ empezar y parar
    private void empezar() {
        String no = porQueNo();
        if (no != null) { cat.decirEstado(no, false); JOptionPane.showMessageDialog(SwingUtilities.getWindowAncestor(cat.panelCascada), no, "Barrer la banda", JOptionPane.PLAIN_MESSAGE); return; }
        final RigDirecto r = RigDirecto.actual;
        banda = cat.bandaDe(cat.dialParaCq());
        hz = plan(banda, cat.dialParaCq());
        s = new double[hz.length];
        Arrays.fill(s, Double.NaN);
        long margen = hz.length > 1 ? (hz[hz.length - 1] - hz[0]) / (hz.length - 1) / 2 : 1000;
        desde = hz[0] - margen;
        hasta = hz[hz.length - 1] + margen;
        hechos = 0;
        senales.clear();
        imagen = null;
        enMarcha = seVe = true;
        cat.panelCascada.alTapar();
        alDia();
        final long[] por = hz;
        final double[] a = s;
        final String que = banda;
        Thread t = new Thread(() -> {
            long t0 = System.currentTimeMillis();
            String fin;
            long[] visto = {0};
            try {
                fin = r.barrer(por, (i, v) -> {
                    a[i] = v;
                    hechos = i + 1;
                    long ya = System.currentTimeMillis();
                    if (ya - visto[0] > 45) { visto[0] = ya; SwingUtilities.invokeLater(() -> { buscarSenales(); cat.panelCascada.repaint(); }); }
                });
            } catch (InterruptedException e) { fin = "Parado"; }
            catch (RuntimeException e) { fin = "Se ha cortado la conexión con la emisora"; }
            final String motivo = fin;
            long ms = System.currentTimeMillis() - t0;
            ControlEmisora.registroCat("Barrido de " + que + ": " + hechos + " de " + por.length + " puntos en " + ms + " ms" + (motivo == null ? "" : " · " + motivo));
            enMarcha = false;
            SwingUtilities.invokeLater(() -> {
                buscarSenales();
                if (hechos < Math.min(12, por.length)) quitar();      // parado nada más empezar: no hay nada que enseñar
                alDia();
                cat.panelCascada.repaint();
                if (motivo == null) cat.decirEstado("Barrido de " + que + ": " + (senales.isEmpty() ? "sin señales" : senales.size() == 1 ? "1 señal" : senales.size() + " señales"), true);
                else if (!motivo.equals("Parado")) cat.decirEstado("Barrido parado: " + motivo.substring(0, 1).toLowerCase(Locale.ROOT) + motivo.substring(1), false);
            });
        }, "BarridoBanda");
        t.setDaemon(true);
        t.start();
    }

    private void parar() { RigDirecto r = RigDirecto.actual; if (r != null) r.pararBarrido(); }

    /** Se va a mandar otra cosa a la emisora: se para y se espera a que vuelva a su frecuencia. Lo llama el hilo del CAT. */
    boolean pararYEsperar() {
        parar();
        try { for (int i = 0; i < 100 && enMarcha; i++) Thread.sleep(15); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        return !enMarcha;
    }

    private void quitar() {
        seVe = false;
        cat.panelCascada.alTapar();
        alDia();
    }

    /** Los botones, según lo que toque. Cinco veces por segundo, y al cambiar algo. */
    void alDia() {
        LibroGuardiaUI.PanelCascada p = cat.panelCascada;
        if (p == null) return;
        if (boton == null) {
            boton = cat.botonCtrl("BARRER");
            otra = cat.botonCtrl("BARRER OTRA VEZ");
            for (JButton b : new JButton[]{boton, otra}) { b.setFont(new Font("Arial", Font.BOLD, 11)); b.setMargin(new Insets(1, 8, 1, 8)); b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)); p.setLayout(null); p.add(b); }
            boton.addActionListener(e -> { if (enMarcha) parar(); else if (seVe) quitar(); else empezar(); });
            otra.addActionListener(e -> empezar());
            otra.setToolTipText("Vuelve a pasar por toda la banda");
        }
        String b = cat.bandaDe(cat.dialParaCq());
        if (seVe && !enMarcha && (!cat.catConectado() || !b.equals(banda) && !b.isEmpty())) { quitar(); return; }      // otra banda, o sin emisora: la cascada de siempre
        String t = enMarcha ? "PARAR" : seVe ? "VER LA CASCADA" : "BARRER " + (b.isEmpty() ? "LA BANDA" : b);
        if (!t.equals(boton.getText())) {
            boton.setText(t);
            boton.setToolTipText(enMarcha ? "Parar y volver a la frecuencia de antes" : seVe ? "Quita el barrido y deja la cascada de siempre"
                    : "La emisora pasa por toda la banda en unos segundos, dice dónde hay señales y vuelve a donde estaba");
            boton.putClientProperty(ControlEmisora.BotonEmisoraUI.EN_USO, enMarcha ? Boolean.TRUE : null);
        }
        boolean cat1 = cat.catConectado();
        if (boton.isVisible() != cat1) boton.setVisible(cat1);
        boolean o = seVe && !enMarcha;
        if (otra.isVisible() != o) otra.setVisible(o);
        int w = boton.getPreferredSize().width + 8;
        Rectangle r = new Rectangle(7, 5, w, 23);
        if (!r.equals(boton.getBounds())) boton.setBounds(r);
        Rectangle r2 = new Rectangle(7 + w + 6, 5, otra.getPreferredSize().width + 8, 23);
        if (!r2.equals(otra.getBounds())) otra.setBounds(r2);
    }

    // ------------------------------------------------------------------ dónde hay señales
    private static double db(double u) { return u <= 9 ? u * 6 : 54 + (u - 9) * 10; }      // S0 a S9, de 6 en 6 dB; de ahí para arriba, de 10 en 10

    private double suelo;
    private void buscarSenales() {
        senales.clear();
        double[] v = s;
        long[] f = hz;
        List<Double> l = new ArrayList<>();
        for (double x : v) if (!Double.isNaN(x)) l.add(db(x));
        if (l.size() < 5) { suelo = l.isEmpty() ? 0 : Collections.min(l); return; }
        Collections.sort(l);
        suelo = l.get((int) (l.size() * 0.3));
        double umbral = suelo + Math.max(9, 3 * (l.get(l.size() / 2) - l.get((int) (l.size() * 0.15))));
        boolean cb = "CB".equals(banda);
        for (int i = 0; i < v.length; i++) {
            if (Double.isNaN(v[i]) || db(v[i]) < umbral) continue;
            int z = i;
            while (z + 1 < v.length && v[z + 1] == v[i]) z++;      // igual de fuerte en varios pasos seguidos: el del medio
            boolean pico = true;
            for (int k = i - 1; k >= 0 && pico && (cb ? k >= i - 1 : f[i] - f[k] <= 2600); k--) if (v[k] >= v[i]) pico = false;
            for (int k = z + 1; k < v.length && pico && (cb ? k <= z + 1 : f[k] - f[z] <= 2600); k++) if (Double.isNaN(v[k]) && enMarcha || v[k] > v[i]) pico = false;
            if (pico) senales.add(new int[]{(i + z) / 2});
            i = z;
        }
        senales.sort((x, y) -> Double.compare(v[y[0]], v[x[0]]));      // primero, las más fuertes
    }

    // ------------------------------------------------------------------ pintarlo, en el sitio de la cascada
    private BufferedImage imagen;
    private int imagenHasta, imagenSuelo;

    private double x(long f, int w) { return (f - desde) * (double) w / (hasta - desde); }
    private long hzEn(int px, int w) { return desde + Math.round((px - 1) * (double) (hasta - desde) / w); }

    /** El nivel (dB sobre S0) en esa frecuencia, entre un paso y el siguiente; NaN si aún no se ha pasado. */
    private double nivel(double f) {
        long[] h = hz;
        double[] v = s;
        int i = Arrays.binarySearch(h, (long) f);
        if (i < 0) i = -i - 2;
        if ("CB".equals(banda)) { if (i < h.length - 1 && (i < 0 || h[i + 1] - f < f - h[i])) i++; return Double.isNaN(v[i]) ? Double.NaN : db(v[i]); }      // cada canal, lo suyo
        int a = Math.max(0, i), b = Math.min(h.length - 1, i + 1);
        double x = Double.isNaN(v[a]) ? v[b] : v[a], y = Double.isNaN(v[b]) ? v[a] : v[b];
        if (Double.isNaN(x) || b >= hechos && a >= hechos) return Double.NaN;
        double t = h[b] == h[a] ? 0 : Math.max(0, Math.min(1, (f - h[a]) / (h[b] - h[a])));
        return db(x) * (1 - t) + db(y) * t;
    }

    private static String texto(long f, String banda) {
        if ("CB".equals(banda)) { int c = ControlEmisora.canalCb(f); if (c > 0) return "CH " + c; }
        return String.format(Locale.GERMANY, f % 1000 == 0 ? "%,.0f" : "%,.1f", f / 1000.0);
    }
    private static String textoS(double u) { return Double.isNaN(u) ? "" : u < 9.5 ? "S" + Math.round(u) : "S9+" + Math.round((u - 9) * 10); }

    void pintar(Graphics2D g, int x0, int w, int ySp, int yEsc, int yCas, int yPie, Point raton) {
        int altoEsp = yEsc - ySp, altoCas = yPie - yCas, alto = LibroGuardiaUI.PanelCascada.ALTO_ESCALA;
        long[] f = hz;
        // La señal: arriba la línea y abajo, en colores
        if (imagen == null || imagen.getWidth() != w || imagenHasta != hechos || imagenSuelo != (int) suelo) {
            imagen = new BufferedImage(w, 1, BufferedImage.TYPE_INT_RGB);
            imagenHasta = hechos;
            imagenSuelo = (int) suelo;
            for (int i = 0; i < w; i++) {
                double n = nivel(hzEn(i + 1, w));
                imagen.setRGB(i, 0, Double.isNaN(n) ? 0x050A28 : LibroGuardiaUI.PanelCascada.color((float) ((n - suelo + 1) / 42)));
            }
        }
        g.drawImage(imagen, x0, yCas, x0 + w, yPie, 0, 0, w, 1, null);
        g.setColor(new Color(30, 42, 62));
        for (int k = 1; k < 4; k++) g.drawLine(x0, ySp + k * altoEsp / 4, x0 + w, ySp + k * altoEsp / 4);
        Path2D.Float linea = new Path2D.Float(), relleno = new Path2D.Float();
        int ult = -1;
        relleno.moveTo(x0, yEsc);
        for (int i = 0; i < w; i++) {
            double n = nivel(hzEn(i + 1, w));
            if (Double.isNaN(n)) break;
            float y = (float) (yEsc - Math.max(0, Math.min(1, (n - suelo + 4) / 58)) * (altoEsp - 2));
            if (i == 0) linea.moveTo(x0, y); else linea.lineTo(x0 + i, y);
            relleno.lineTo(x0 + i, y);
            ult = i;
        }
        if (ult > 0) {
            relleno.lineTo(x0 + ult, yEsc);
            relleno.closePath();
            g.setColor(new Color(20, 90, 40));
            g.fill(relleno);
            g.setColor(new Color(80, 230, 80));
            g.draw(linea);
        }
        // Por dónde va
        if (enMarcha && hechos < f.length) {
            int xc = x0 + (int) Math.round(x(f[Math.max(0, hechos - 1)], w));
            g.setColor(new Color(4, 10, 40, 200));
            g.fillRect(xc, yCas, x0 + w - xc, altoCas);
            g.setColor(EstiloB26.AMBAR);
            g.fillRect(xc, ySp, 3, yPie - ySp);
        }
        escala(g, x0, w, yEsc, alto);
        // El dial
        long dial = cat.dialParaCq();
        if (dial >= desde && dial <= hasta) {
            int xd = x0 + (int) Math.round(x(dial, w));
            g.setColor(new Color(230, 40, 40));
            g.drawLine(xd, ySp, xd, yEsc);
            g.drawLine(xd, yCas, xd, yPie);
        }
        // Las señales, con su frecuencia
        cajas.clear();
        g.setFont(new Font("Arial", Font.BOLD, 12));
        FontMetrics fm = g.getFontMetrics();
        int altoCaja = Math.min(22, altoCas - 6), yCaja = yCas + Math.min(6, (altoCas - altoCaja) / 2);
        for (int[] q : new ArrayList<>(senales)) {
            String t = texto(f[q[0]], banda);
            int ancho = fm.stringWidth(t) + 14, cx = x0 + (int) Math.round(x(f[q[0]], w));
            Rectangle r = new Rectangle(Math.max(x0 + 2, Math.min(x0 + w - ancho - 2, cx - ancho / 2)), yCaja, ancho, altoCaja);
            boolean cabe = true;
            for (Object[] c : cajas) if (((Rectangle) c[0]).x < r.x + r.width + 3 && r.x < ((Rectangle) c[0]).x + ((Rectangle) c[0]).width + 3) cabe = false;
            if (!cabe) continue;
            boolean encima = raton != null && r.contains(raton);
            g.setColor(encima ? EstiloB26.AMBAR : new Color(11, 16, 24, 235));
            g.fillRoundRect(r.x, r.y, r.width, r.height, 8, 8);
            g.setColor(encima ? EstiloB26.AMBAR : Color.WHITE);
            g.drawRoundRect(r.x, r.y, r.width, r.height, 8, 8);
            g.setColor(encima ? new Color(26, 20, 8) : Color.WHITE);
            g.drawString(t, r.x + 7, r.y + (r.height + fm.getAscent() - fm.getDescent()) / 2);
            cajas.add(new Object[]{r, f[q[0]]});
        }
        // Debajo del ratón: la frecuencia y su señal
        if (raton != null && raton.y < yPie) {
            long h = elegir(raton, w);
            g.setColor(new Color(255, 255, 255, 110));
            int xr = x0 + (int) Math.round(x(h, w));
            g.drawLine(xr, ySp, xr, yPie);
            int i = cerca(h);
            String t = texto(h, banda) + (i < hechos ? "  " + textoS(s[i]) : "");
            g.setFont(new Font("Arial", Font.BOLD, 11));
            int tw = g.getFontMetrics().stringWidth(t), tx = Math.min(raton.x + 8, x0 + w - tw - 8);
            g.setColor(new Color(0, 0, 0, 180));
            g.fillRoundRect(tx - 4, ySp + 2, tw + 8, 15, 6, 6);
            g.setColor(EstiloB26.AMBAR);
            g.drawString(t, tx, ySp + 13);
        }
        // Pie
        g.setColor(new Color(22, 32, 48));
        g.fillRect(x0, yPie, w, LibroGuardiaUI.PanelCascada.ALTO_PIE);
        g.setFont(new Font("Arial", Font.PLAIN, 9));
        g.setColor(new Color(170, 185, 210));
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        String izq = (e == null ? "" : e.nombre + " · ") + ("CB".equals(banda) ? "los 40 canales de CB" : "toda la banda de " + banda.replace("m", " m").replace("c m", " cm")) + ", en una pasada, con el medidor S de la emisora";
        String der = enMarcha ? "Pasando por la banda… mientras tanto no se puede escuchar" : cajas.isEmpty() ? "No hay señales fuertes. Pulsa en cualquier sitio para ir a él" : "Pulsa una señal para ir a ella";
        g.drawString(izq, x0 + 5, yPie + LibroGuardiaUI.PanelCascada.ALTO_PIE - 3);
        g.drawString(der, x0 + w - g.getFontMetrics().stringWidth(der) - 6, yPie + LibroGuardiaUI.PanelCascada.ALTO_PIE - 3);
    }

    private void escala(Graphics2D g, int x0, int w, int yEsc, int alto) {
        g.setColor(new Color(22, 32, 48));
        g.fillRect(x0, yEsc, w, alto);
        g.setFont(new Font("Arial", Font.PLAIN, 9));
        FontMetrics fm = g.getFontMetrics();
        if ("CB".equals(banda)) {
            int ult = -99;
            for (long c : hz) {
                String t = "" + ControlEmisora.canalCb(c);
                int xc = x0 + (int) Math.round(x(c, w)), tw = fm.stringWidth(t);
                if (xc - tw / 2 < ult + 4) continue;
                g.setColor(new Color(200, 215, 235));
                g.drawString(t, xc - tw / 2, yEsc + alto - 3);
                ult = xc + tw / 2;
            }
            return;
        }
        double ancho = hasta - desde;
        long paso = 1000;
        for (long p : new long[]{1000, 2000, 5000, 10_000, 20_000, 50_000, 100_000, 200_000, 500_000, 1_000_000, 2_000_000}) { paso = p; if (ancho / p * 58 <= w) break; }
        for (long f = (desde + paso - 1) / paso * paso; f <= hasta; f += paso) {
            int xc = x0 + (int) Math.round(x(f, w));
            String t = String.format(Locale.GERMANY, "%,d", f / 1000);
            int tw = fm.stringWidth(t);
            g.setColor(new Color(143, 166, 200));
            g.drawLine(xc, yEsc, xc, yEsc + 3);
            if (xc - tw / 2 <= x0 + 2 || xc + tw / 2 >= x0 + w - 2) continue;
            g.setColor(new Color(200, 215, 235));
            g.drawString(t, xc - tw / 2, yEsc + alto - 3);
        }
    }

    // ------------------------------------------------------------------ ir a una señal
    private int cerca(long f) {
        int i = Arrays.binarySearch(hz, f);
        if (i >= 0) return i;
        i = -i - 1;
        return i >= hz.length ? hz.length - 1 : i > 0 && f - hz[i - 1] < hz[i] - f ? i - 1 : i;
    }
    /** La frecuencia que hay ahí: la de la señal si se pulsa en ella; si no, de 500 en 500 Hz (en CB, el canal). */
    private long elegir(Point p, int w) {
        for (Object[] c : cajas) if (((Rectangle) c[0]).contains(p)) return (Long) c[1];
        long f = Math.max(hz[0], Math.min(hz[hz.length - 1], hzEn(p.x, w)));
        return "CB".equals(banda) ? hz[cerca(f)] : Math.round(f / 500.0) * 500;
    }
    void pinchar(Point p, int w) {
        if (hz.length == 0) return;
        long f = elegir(p, w);
        if (enMarcha && cerca(f) >= hechos) return;      // por ahí aún no ha pasado
        quitar();
        cat.irAFrecuencia(f);
    }
}
