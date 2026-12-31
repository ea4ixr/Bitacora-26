package tiempo;

import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.List;
import java.util.zip.GZIPInputStream;

/**
 * 2.77: las costas y las fronteras, dibujadas encima de la foto.
 * El satélite pone la hora en cada tira de ocho líneas: con eso y su órbita se sabe qué suelo tenía debajo. Si la órbita tiene ya unos días o su reloj va un poco
 * corrido, la raya caería a unos pocos kilómetros de la costa: por eso, cuando hay costa a la vista, se busca además dónde encaja mejor.
 */
public final class Lineas {
    private static final double PASO = 1000 / 6.5;      // ms por línea
    private static final long DIA = 86_400_000L;
    private static final int MAXIMO = 6000;      // líneas: más que un pase entero
    /** Lo que se busca a cada lado: 20 líneas (tres segundos) y 5 puntos (un tercio de grado). */
    private static final int LINEAS = 20, PUNTOS = 5;

    private final Lugar.Satelite sat;
    private final double giro;
    /** «x», de 0 a 1 a lo ancho de la foto enderezada; «y», la línea. */
    private Path2D.Float costas, fronteras;
    /** De cada trocito de costa: línea, punto, y hacia dónde está la tierra. */
    private float[] orilla = new float[0];
    private double puesta = Double.NaN, masLineas = 0, masPuntos = 0, seguro = 0;
    private int miradas = 0;

    /** «giro»: lo que mira torcido hacia un lado, en grados. */
    public Lineas(Lugar.Satelite s, double giro) { sat = s; this.giro = giro; }
    /** Lo que mira torcido cada uno. */
    public static double giroDe(String satelite) { return satelite.endsWith("3") ? 0.33 : 0.45; }

    /** Las coloca, si ya se sabe a qué hora se hizo la foto; false = todavía no, o el satélite no manda una hora que valga. */
    public synchronized boolean colocar(Foto f) {
        double t = hora(f);
        if (Double.isNaN(t)) return false;
        if (Double.isNaN(puesta) || Math.abs(t - puesta) > PASO) { puesta = t; masLineas = masPuntos = seguro = 0; miradas = 0; calcular(true); }
        if (f.lineas() >= miradas + 160) { miradas = f.lineas(); encajar(f); }
        return true;
    }
    /** Cuándo se hizo la primera línea, en ms desde 1970. El satélite lleva la hora de Moscú, tres más que la UTC; el día lo pone el reloj del ordenador. */
    private static double hora(Foto f) {
        double h = f.empezo();
        long llego = f.llego();
        if (Double.isNaN(h)) return h;
        double t = Math.floorDiv(llego, DIA) * (double) DIA + h - 3 * 3_600_000.0;
        t += Math.rint((llego - t) / DIA) * DIA;
        return Math.abs(llego - t) < 600_000 ? t : Double.NaN;      // si no cuadran ni de lejos, uno de los dos relojes está mal
    }

    /** «conOrilla»: se guardan los trocitos de costa para encajarla; solo la primera vez, antes de correrla. */
    private void calcular(boolean conOrilla) {
        Lugar l = new Lugar(sat, puesta - masLineas * PASO, PASO, MAXIMO, giro + masPuntos * Lugar.BARRE / Foto.PUNTOS);
        costas = new Path2D.Float();
        fronteras = new Path2D.Float();
        float[] o = new float[4096];
        int n = 0;
        double[] s = new double[2];
        for (Raya r : mundo()) {
            Path2D.Float p = r.costa ? costas : fronteras;
            boolean antes = false;
            double la = 0, pa = 0;
            for (int k = 0; k < r.lat.length; k++) {
                if (!l.punto(r.lat[k], r.lon[k], s) || s[0] < -300 || s[0] > MAXIMO + 300) { antes = false; continue; }
                float x = (float) Foto.ancho(s[1]), y = (float) s[0];
                double dl = s[0] - la, dp = s[1] - pa, m = Math.hypot(dl, dp);
                if (antes && m < 400) {
                    p.lineTo(x, y);
                    if (conOrilla && r.costa && m > 0.7 && m < 120) {
                        if (n + 4 > o.length) o = Arrays.copyOf(o, 2 * o.length);
                        o[n++] = (float) (la + dl / 2);
                        o[n++] = (float) (pa + dp / 2);
                        o[n++] = (float) (-dp / m * r.lado);
                        o[n++] = (float) (dl / m * r.lado);
                    }
                } else p.moveTo(x, y);
                antes = true;
                la = s[0];
                pa = s[1];
            }
        }
        if (conOrilla) orilla = Arrays.copyOf(o, n);
    }

    // ------------------------------------------------------------------ encajar: a un lado de la costa hay tierra, más clara, y al otro mar
    private void encajar(Foto f) {
        Foto.Canal c = f.paraEncajar();
        if (c == null) return;
        int a = 2 * LINEAS + 1, b = 2 * PUNTOS + 1, mejor = 0;
        double[] nota = new double[a * b];
        for (int dl = -LINEAS; dl <= LINEAS; dl++) for (int dp = -PUNTOS; dp <= PUNTOS; dp++) {
            int si = 0, no = 0;
            for (int k = 0; k < orilla.length; k += 4) {
                double y = orilla[k] + dl, x = orilla[k + 1] + dp;
                int t = c.en(y + 3 * orilla[k + 2], x + 3 * orilla[k + 3]), m = t < 0 ? -1 : c.en(y - 3 * orilla[k + 2], x - 3 * orilla[k + 3]);
                if (m < 0 || t > 190 || m > 190 || t > 75 && m > 75) continue;      // no ha llegado, o hay nubes
                if (t - m > 10) si++; else if (m - t > 10) no++;
            }
            int i = (dl + LINEAS) * b + dp + PUNTOS;
            nota[i] = (si - no) / Math.sqrt(si + no + 20);
            if (nota[i] > nota[mejor]) mejor = i;
        }
        // en una foto de verdad, donde encaja da 13 o más; en un sitio que no es, no pasa de 4 por casualidad
        int dl = mejor / b - LINEAS, dp = mejor % b - PUNTOS;
        ultima = nota[mejor];
        if (ultima < 7 || ultima < 0.8 * seguro || Math.abs(dl) == LINEAS || Math.abs(dp) == PUNTOS) return;
        seguro = Math.max(seguro, ultima);
        masLineas = dl + pico(nota[mejor - b], ultima, nota[mejor + b]);
        masPuntos = dp + pico(nota[mejor - 1], ultima, nota[mejor + 1]);
        calcular(false);
    }
    private double ultima = 0;
    private static double pico(double a, double b, double c) { double d = a - 2 * b + c; return d < 0 ? Math.max(-0.5, Math.min(0.5, 0.5 * (a - c) / d)) : 0; }
    /** Para el registro. */
    public synchronized String como() { return String.format(Locale.US, "hora %s, %s", java.time.Instant.ofEpochMilli((long) (Double.isNaN(puesta) ? 0 : puesta)), seguro > 0 ? String.format(Locale.US, "encaja con la costa a %+.1f líneas y %+.1f puntos (seguro %.1f)", masLineas, masPuntos, seguro) : String.format(Locale.US, "sin costa clara para encajar (%.1f)", ultima)); }

    /** Lo que hay que guardar con la foto para volver a saber dónde está cada punto. null = no se sabe. */
    public synchronized Datos datos(Foto f, boolean girar) { return costas == null ? null : new Datos(sat, puesta - masLineas * PASO, PASO, f.lineas(), giro + masPuntos * Lugar.BARRE / Foto.PUNTOS, girar); }

    // ------------------------------------------------------------------ pintar
    public static final Color COSTA = new Color(0, 255, 70), FRONTERA = new Color(255, 214, 0);
    /** Encima de esa foto entera, tenga el ancho que tenga. «girar»: está puesta cabeza abajo respecto a como llegó. */
    public synchronized void pintar(BufferedImage b, boolean girar) {
        if (costas == null) return;
        double w = b.getWidth(), k = w / Foto.ANCHO;
        java.awt.geom.AffineTransform t = girar ? new java.awt.geom.AffineTransform(-w, 0, 0, -k, w - 1, b.getHeight() - 1) : new java.awt.geom.AffineTransform(w, 0, 0, k, 0, 0);
        trazar(b, t.createTransformedShape(costas), t.createTransformedShape(fronteras), Math.max(1.2, 3 * k));
    }
    /** Con un borde oscuro, para que se vean igual sobre las nubes que sobre el mar. */
    static void trazar(BufferedImage b, Shape co, Shape fr, double grueso) {
        Graphics2D g = b.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setColor(new Color(0, 0, 0, 110));
        g.setStroke(raya(grueso * 1.7));
        g.draw(co);
        g.setStroke(raya(grueso * 1.45));
        g.draw(fr);
        g.setColor(COSTA);
        g.setStroke(raya(grueso));
        g.draw(co);
        g.setColor(FRONTERA);
        g.setStroke(raya(grueso * 0.8));
        g.draw(fr);
        g.dispose();
    }
    private static Stroke raya(double g) { return new BasicStroke((float) g, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); }

    // ------------------------------------------------------------------ el mapa que ya lleva el programa
    static final class Raya { boolean costa; int lado; float[] lat, lon; }
    private static java.lang.ref.SoftReference<List<Raya>> mundo;
    static synchronized List<Raya> mundo() {
        List<Raya> l = mundo == null ? null : mundo.get();
        if (l != null) return l;
        l = new ArrayList<>();
        try (InputStream in = Lineas.class.getResourceAsStream("/mapa_mundo.dat.gz"); BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(in), "US-ASCII"))) {
            for (String s; (s = r.readLine()) != null; ) {
                if (s.length() < 3) continue;
                String[] q = s.substring(2).trim().split(" ");
                Raya y = new Raya();
                y.costa = s.charAt(0) == 'T';
                y.lat = new float[q.length];
                y.lon = new float[q.length];
                double area = 0;
                for (int k = 0; k < q.length; k++) {
                    int c = q[k].indexOf(',');
                    y.lon[k] = Integer.parseInt(q[k].substring(0, c)) / 100f;
                    y.lat[k] = Integer.parseInt(q[k].substring(c + 1)) / 100f;
                    if (k > 0) area += y.lon[k - 1] * y.lat[k] - y.lon[k] * y.lat[k - 1];
                }
                y.lado = area > 0 ? 1 : -1;      // hacia qué lado queda la tierra
                l.add(y);
            }
        } catch (Exception e) { System.err.println("[Fotos del tiempo] el mapa: " + e); }
        mundo = new java.lang.ref.SoftReference<>(l);
        return l;
    }
}
