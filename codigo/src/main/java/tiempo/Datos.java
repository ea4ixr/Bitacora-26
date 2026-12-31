package tiempo;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 2.77: lo que hace falta para saber qué sitio de la Tierra es cada punto de una foto ya guardada: a qué hora se hizo y por dónde iba el satélite.
 * Va dentro del propio JPEG, como comentario: así la foto se puede copiar, mandar o cambiar de nombre, y se sigue pudiendo juntar con otras.
 */
public final class Datos {
    private static final String MARCA = "B26MAPA1";
    private static final double CADA = 60_000, GIRA = 7.292115146706979e-5;
    /** Cuándo se hizo la primera línea (ms desde 1970), lo que tarda cada una, cuántas hay, lo que mira torcido y si la foto está puesta cabeza abajo respecto a como llegó. */
    public final double empieza, paso, giro;
    public final int lineas;
    public final boolean girar;
    /** Cada minuto, dónde estaba y hacia dónde iba. */
    private final double desde;
    private final double[][] e;

    Datos(Lugar.Satelite s, double empieza, double paso, int lineas, double giro, boolean girar) {
        this.empieza = empieza;
        this.paso = paso;
        this.lineas = lineas;
        this.giro = giro;
        this.girar = girar;
        desde = Math.rint(empieza) - 5 * CADA;
        e = new double[(int) Math.ceil(lineas * paso / CADA) + 11][];
        for (int k = 0; k < e.length; k++) e[k] = s.en(desde + k * CADA);
    }
    private Datos(String t) {
        String[] c = t.trim().split("\\s+");
        empieza = Double.parseDouble(c[1]);
        paso = Double.parseDouble(c[2]);
        lineas = Integer.parseInt(c[3]);
        giro = Double.parseDouble(c[4]);
        girar = c[5].equals("1");
        desde = Double.parseDouble(c[6]);
        e = new double[Integer.parseInt(c[7])][6];
        if (e.length < 2 || e.length > 200 || lineas < 8 || lineas > 20_000 || !(paso > 1)) throw new IllegalArgumentException("datos que no valen");
        for (int k = 0, i = 8; k < e.length; k++) for (int j = 0; j < 6; j++) e[k][j] = Double.parseDouble(c[i++]);
    }
    private String texto() {
        StringBuilder b = new StringBuilder(String.format(Locale.US, "%s %.1f %.5f %d %.4f %d %.0f %d", MARCA, empieza, paso, lineas, giro, girar ? 1 : 0, desde, e.length));
        for (double[] x : e) b.append(String.format(Locale.US, " %.3f %.3f %.3f %.6f %.6f %.6f", x[0], x[1], x[2], x[3], x[4], x[5]));
        return b.toString();
    }
    Lugar lugar() { return new Lugar(this::en, empieza, paso, lineas, giro); }
    /** Entre minuto y minuto, la curva que pasa por los dos sitios con sus velocidades: se separa menos de un metro de la de verdad. */
    private double[] en(double ms) {
        double u = (ms - desde) / CADA;
        int k = Math.max(0, Math.min(e.length - 2, (int) Math.floor(u)));
        u -= k;
        double[] a = e[k], b = e[k + 1], r = new double[6];
        double h = CADA / 1000, u2 = u * u, u3 = u2 * u;
        for (int j = 0; j < 3; j++) {
            // las velocidades van sin contar el giro de la Tierra, y los sitios, girando con ella: aquí hay que contarlo
            double va = a[j + 3] + (j == 0 ? GIRA * a[1] : j == 1 ? -GIRA * a[0] : 0), vb = b[j + 3] + (j == 0 ? GIRA * b[1] : j == 1 ? -GIRA * b[0] : 0);
            r[j] = (2 * u3 - 3 * u2 + 1) * a[j] + (u3 - 2 * u2 + u) * h * va + (3 * u2 - 2 * u3) * b[j] + (u3 - u2) * h * vb;
            r[j + 3] = a[j + 3] + u * (b[j + 3] - a[j + 3]);
        }
        return r;
    }

    // ------------------------------------------------------------------ dentro del JPEG
    /** Mete los datos en un JPEG ya hecho, detrás de su cabecera. */
    public byte[] meter(byte[] jpg) {
        byte[] t = texto().getBytes(StandardCharsets.US_ASCII);
        int p = 2;
        if (jpg.length > 6 && (jpg[2] & 0xFF) == 0xFF && (jpg[3] & 0xFF) == 0xE0) p = 4 + ((jpg[4] & 0xFF) << 8 | jpg[5] & 0xFF);
        if (t.length > 65_000 || p > jpg.length) return jpg;
        ByteArrayOutputStream o = new ByteArrayOutputStream(jpg.length + t.length + 4);
        o.write(jpg, 0, p);
        o.write(0xFF);
        o.write(0xFE);
        o.write(t.length + 2 >> 8);
        o.write(t.length + 2 & 0xFF);
        o.write(t, 0, t.length);
        o.write(jpg, p, jpg.length - p);
        return o.toByteArray();
    }
    /** null = esa foto no los lleva (es de antes, o no es de aquí). */
    public static Datos de(File f) {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f)))) {
            if (in.readUnsignedShort() != 0xFFD8) return null;
            for (int v = 0; v < 12; v++) {
                int m = in.readUnsignedShort(), n = in.readUnsignedShort() - 2;
                if (m >> 8 != 0xFF || m == 0xFFDA || n < 0) return null;
                byte[] b = in.readNBytes(n);
                if (m == 0xFFFE && n > 8 && new String(b, 0, 8, StandardCharsets.US_ASCII).equals(MARCA)) return new Datos(new String(b, StandardCharsets.US_ASCII));
            }
        } catch (IOException | RuntimeException noVale) { }
        return null;
    }
}
