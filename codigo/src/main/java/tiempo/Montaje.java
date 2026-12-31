package tiempo;

import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.image.*;
import java.io.File;
import java.util.*;
import java.util.List;

/**
 * 2.77: varias fotos de pases seguidos, juntas en un mapa. De cada punto del mapa se busca en qué sitio de cada foto cae. Donde se pisan, manda la que lo vio más
 * de frente (la que tiene más detalle), pasando de una a otra poco a poco.
 */
public final class Montaje {
    private static final double TIERRA = 6371;
    private static final int LADO = 3800, CUADRO = 16;
    /** El centro del mapa, en radianes; los km de cada punto; y dónde empieza. */
    private double lat0, lon0, sen0, cos0, km, x0, y0;
    private int ancho, alto;
    private Montaje() { }

    /** Las fotos tienen que llevar dentro sus datos. «mapa»: con las costas y las fronteras. */
    public static BufferedImage hacer(List<File> fotos, boolean mapa) throws java.io.IOException {
        List<File> f = new ArrayList<>();
        List<Datos> d = new ArrayList<>();
        for (File x : fotos) { Datos y = Datos.de(x); if (y != null) { f.add(x); d.add(y); } }
        if (f.isEmpty()) throw new java.io.IOException("ninguna lleva sus datos");
        Montaje m = new Montaje();
        List<Lugar> l = new ArrayList<>();
        for (Datos x : d) l.add(x.lugar());
        m.encuadrar(d, l);
        int[] px = new int[m.ancho * m.alto];
        float[] peso = new float[px.length];
        for (int k = 0; k < f.size(); k++) m.poner(f.get(k), d.get(k), l.get(k), px, peso, k > 0);
        BufferedImage b = new BufferedImage(m.ancho, m.alto, BufferedImage.TYPE_INT_RGB);
        System.arraycopy(px, 0, ((DataBufferInt) b.getRaster().getDataBuffer()).getData(), 0, px.length);
        if (mapa) m.lineas(b);
        return b;
    }

    // ------------------------------------------------------------------ el mapa: visto desde encima del centro de todas, con el norte arriba
    private void encuadrar(List<Datos> d, List<Lugar> l) {
        List<double[]> orilla = new ArrayList<>();
        double x = 0, y = 0, z = 0;
        for (int k = 0; k < l.size(); k++) {
            int n = d.get(k).lineas;
            for (int j = 0; j <= 40; j++) for (int i = 0; i <= 8; i++) {
                if (j > 0 && j < 40 && i > 0 && i < 8) continue;
                double[] s = l.get(k).sitio((n - 1) * j / 40.0, 4 + (Foto.PUNTOS - 9) * i / 8.0);
                if (s == null) continue;
                orilla.add(s);
                double f = Math.toRadians(s[0]), g = Math.toRadians(s[1]);
                x += Math.cos(f) * Math.cos(g);
                y += Math.cos(f) * Math.sin(g);
                z += Math.sin(f);
            }
        }
        lat0 = Math.atan2(z, Math.hypot(x, y));
        lon0 = Math.atan2(y, x);
        sen0 = Math.sin(lat0);
        cos0 = Math.cos(lat0);
        double a = 1e9, b = -1e9, c = 1e9, e = -1e9;
        double[] p = new double[2];
        for (double[] s : orilla) {
            if (!alMapa(s[0], s[1], p)) continue;
            a = Math.min(a, p[0]);
            b = Math.max(b, p[0]);
            c = Math.min(c, p[1]);
            e = Math.max(e, p[1]);
        }
        double borde = 0.01 * Math.max(b - a, e - c);
        x0 = a - borde;
        y0 = e + borde;
        km = Math.max(1.2, Math.max(b - a, e - c) * 1.02 / LADO);
        ancho = Math.max(16, (int) Math.ceil((b - a + 2 * borde) / km));
        alto = Math.max(16, (int) Math.ceil((e - c + 2 * borde) / km));
    }
    /** De latitud y longitud, a km desde el centro (estereográfica: no deforma las costas). */
    private boolean alMapa(double lat, double lon, double[] p) {
        double f = Math.toRadians(lat), g = Math.toRadians(lon) - lon0, sf = Math.sin(f), cf = Math.cos(f), cg = Math.cos(g), c = sen0 * sf + cos0 * cf * cg;
        if (c < 0.05) return false;
        double k = 2 * TIERRA / (1 + c);
        p[0] = k * cf * Math.sin(g);
        p[1] = k * (cos0 * sf - sen0 * cf * cg);
        return true;
    }
    private void delMapa(double x, double y, double[] s) {
        double r = Math.hypot(x, y), c = 2 * Math.atan2(r, 2 * TIERRA), sc = Math.sin(c), cc = Math.cos(c);
        s[0] = Math.toDegrees(r < 1e-9 ? lat0 : Math.asin(Math.max(-1, Math.min(1, cc * sen0 + y * sc * cos0 / r))));
        s[1] = Math.toDegrees(r < 1e-9 ? lon0 : lon0 + Math.atan2(x * sc, r * cos0 * cc - y * sen0 * sc));
    }

    // ------------------------------------------------------------------ cada foto, a su sitio
    private void poner(File archivo, Datos d, Lugar l, int[] px, float[] peso, boolean igualar) throws java.io.IOException {
        BufferedImage im = javax.imageio.ImageIO.read(archivo);
        if (im == null) throw new java.io.IOException("no se puede leer " + archivo.getName());
        int w = im.getWidth(), h = im.getHeight();
        // cada 16 puntos del mapa, en qué línea y punto de la foto cae; entre medias, en proporción
        int gw = ancho / CUADRO + 2, gh = alto / CUADRO + 2;
        float[] gx = new float[gw * gh], gy = new float[gw * gh];
        double[] s = new double[2], q = new double[2];
        for (int j = 0; j < gh; j++) for (int i = 0; i < gw; i++) {
            delMapa(x0 + i * CUADRO * km, y0 - j * CUADRO * km, s);
            boolean si = l.punto(s[0], s[1], q);
            gx[j * gw + i] = si ? (float) q[1] : Float.NaN;
            gy[j * gw + i] = (float) q[0];
        }
        float[] dex = new float[Foto.PUNTOS + 1];      // de los 1568 puntos a la foto enderezada
        for (int i = 0; i <= Foto.PUNTOS; i++) dex[i] = (float) (Foto.ancho(i) * w);
        double porLinea = h / (double) d.lineas;
        boolean gris = true;
        for (int k = 0; k < 400 && gris; k++) { int c = im.getRGB((k * 7919) % w, (int) ((k * 104729L) % h)); gris = Math.abs((c >> 16 & 255) - (c & 255)) < 8; }
        double sube = 1, mas = 0;
        for (int vez = igualar ? 0 : 1; vez < 2; vez++) {      // la primera vuelta solo mide, donde se pisan, cuánto más clara o más oscura es
            double[] m = new double[5];
            int salto = vez == 0 ? 5 : 1;
            for (int y = 0; y < alto; y += salto) {
                int gj = y / CUADRO;
                float v = (y % CUADRO) / (float) CUADRO;
                for (int x = 0; x < ancho; x += salto) {
                    int gi = x / CUADRO, g = gj * gw + gi;
                    float u = (x % CUADRO) / (float) CUADRO, p = (1 - v) * ((1 - u) * gx[g] + u * gx[g + 1]) + v * ((1 - u) * gx[g + gw] + u * gx[g + gw + 1]);
                    if (!(p >= 2 && p < Foto.PUNTOS - 2)) continue;      // también si es NaN
                    float n = (1 - v) * ((1 - u) * gy[g] + u * gy[g + 1]) + v * ((1 - u) * gy[g + gw] + u * gy[g + gw + 1]);
                    if (n < 0 || n >= d.lineas - 1) continue;
                    int ip = (int) p;
                    double fx = dex[ip] + (p - ip) * (dex[ip + 1] - dex[ip]), fy = n * porLinea;
                    if (d.girar) { fx = w - 1 - fx; fy = h - 1 - fy; }
                    int c = color(im, fx, fy, w, h);
                    if (c == 0) continue;      // ahí no llegó nada
                    int o = y * ancho + x;
                    float cerca = Math.min(1 - Math.abs(2 * p / Foto.PUNTOS - 1), 0.02f + Math.min(n, d.lineas - 1 - n) / 200f), viejo = peso[o];
                    if (vez == 0) {
                        if (viejo > 0) { double a = luz(px[o]), b = luz(c); m[0]++; m[1] += a; m[2] += b; m[3] += a * a; m[4] += b * b; }
                        continue;
                    }
                    if (sube != 1 || mas != 0) c = tono(c, sube, mas);
                    if (viejo == 0) px[o] = c;
                    else {
                        double a = Math.pow(cerca, 10), b = Math.pow(viejo, 10);
                        px[o] = mezcla(px[o], c, a / (a + b));
                    }
                    peso[o] = Math.max(viejo, Math.max(0.01f, cerca));
                }
            }
            if (vez == 0 && m[0] > 500) {
                double a = m[1] / m[0], b = m[2] / m[0], sa = Math.sqrt(Math.max(1, m[3] / m[0] - a * a)), sb = Math.sqrt(Math.max(1, m[4] / m[0] - b * b));
                if (gris) { sube = Math.max(0.7, Math.min(1.4, sa / sb)); mas = Math.max(-40, Math.min(40, a - b * sube)); }
                else sube = Math.max(0.8, Math.min(1.25, (a + 10) / (b + 10)));      // en color, solo más o menos clara: así el mar no se pone gris
            }
        }
    }
    private static double luz(int c) { return (3 * (c >> 16 & 255) + 6 * (c >> 8 & 255) + (c & 255)) / 10.0; }
    private static int tono(int c, double k, double m) { int r = 0; for (int s = 16; s >= 0; s -= 8) r = r << 8 | Math.max(1, Math.min(255, (int) Math.round((c >> s & 255) * k + m))); return r; }
    private static int mezcla(int a, int b, double t) { int r = 0; for (int s = 16; s >= 0; s -= 8) r = r << 8 | (int) Math.round((a >> s & 255) * (1 - t) + (b >> s & 255) * t); return r; }
    /** Entre los cuatro puntos de alrededor; 0 = alguno es negro del todo: es un trozo que no llegó. */
    private static int color(BufferedImage im, double x, double y, int w, int h) {
        int i = (int) x, j = (int) y;
        if (x < 0 || y < 0 || i >= w - 1 || j >= h - 1) return 0;
        int a = im.getRGB(i, j), b = im.getRGB(i + 1, j), c = im.getRGB(i, j + 1), e = im.getRGB(i + 1, j + 1);
        if (negro(a) || negro(b) || negro(c) || negro(e)) return 0;
        double u = x - i, v = y - j;
        int r = 0;
        for (int s = 16; s >= 0; s -= 8) r = r << 8 | Math.max(1, (int) Math.round((1 - v) * ((1 - u) * (a >> s & 255) + u * (b >> s & 255)) + v * ((1 - u) * (c >> s & 255) + u * (e >> s & 255))));
        return r;
    }
    /** En un JPEG el negro de lo que falta no queda siempre a cero justo. */
    private static boolean negro(int c) { return (c >> 16 & 255) + (c >> 8 & 255) + (c & 255) < 7; }

    private void lineas(BufferedImage b) {
        Path2D.Float co = new Path2D.Float(), fr = new Path2D.Float();
        double[] p = new double[2];
        for (Lineas.Raya r : Lineas.mundo()) {
            Path2D.Float t = r.costa ? co : fr;
            boolean antes = false;
            for (int k = 0; k < r.lat.length; k++) {
                if (!alMapa(r.lat[k], r.lon[k], p)) { antes = false; continue; }
                double x = (p[0] - x0) / km, y = (y0 - p[1]) / km;
                if (x < -2000 || y < -2000 || x > ancho + 2000 || y > alto + 2000) { antes = false; continue; }
                if (antes) t.lineTo(x, y); else t.moveTo(x, y);
                antes = true;
            }
        }
        Lineas.trazar(b, co, fr, Math.max(1.6, 3 * Math.max(ancho, alto) / 4400.0));
    }
}
