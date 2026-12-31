package tiempo;

/**
 * 2.77: qué sitio de la Tierra es cada punto de la foto, y al revés. Sale de por dónde iba el satélite en cada línea y de hacia dónde miraba su espejo,
 * que barre 110 grados de lado a lado, justo atravesado a la marcha. Con eso se dibujan encima las costas y las fronteras.
 */
public final class Lugar {
    /** Dónde está el satélite (km) y hacia dónde va (km/s) en ese momento (ms desde 1970), con los ejes girando con la Tierra: {x, y, z, vx, vy, vz}. La velocidad, sin contar ese giro. */
    public interface Satelite { double[] en(double ms); }
    private static final double A = 6378.137, E2 = 0.00669437999014, CADA = 2000;
    /** Lo que barre el espejo, en grados. */
    static final double BARRE = 110.1;

    private final double t0, paso, desde, giro;
    private final int n;
    /** De cada par de segundos: el sitio, hacia delante, hacia abajo y hacia la derecha. */
    private final double[][] e;

    /** «t0»: la hora de la primera línea; «paso»: ms entre líneas; «giro»: lo que mira torcido hacia un lado, en grados. */
    public Lugar(Satelite s, double t0, double paso, int lineas, double giro) {
        this.t0 = t0;
        this.paso = paso;
        this.giro = giro;
        desde = t0 - 240_000;      // las costas de los bordes se buscan un poco antes y un poco después
        n = (int) Math.ceil((lineas * paso + 480_000) / CADA) + 2;
        e = new double[n][];
        for (int k = 0; k < n; k++) {
            double[] p = s.en(desde + k * CADA);
            if (p == null) { e[k] = new double[12]; continue; }
            double lon = Math.atan2(p[1], p[0]), q = Math.hypot(p[0], p[1]), lat = Math.atan2(p[2], q * (1 - E2));
            for (int v = 0; v < 5; v++) { double sl = Math.sin(lat), nn = A / Math.sqrt(1 - E2 * sl * sl); lat = Math.atan2(p[2] + E2 * nn * sl, q); }
            double ux = Math.cos(lat) * Math.cos(lon), uy = Math.cos(lat) * Math.sin(lon), uz = Math.sin(lat), u = p[3] * ux + p[4] * uy + p[5] * uz;
            double ax = p[3] - u * ux, ay = p[4] - u * uy, az = p[5] - u * uz, m = Math.sqrt(ax * ax + ay * ay + az * az);
            ax /= m; ay /= m; az /= m;
            e[k] = new double[]{p[0], p[1], p[2], ax, ay, az, -ux, -uy, -uz, ay * uz - az * uy, az * ux - ax * uz, ax * uy - ay * ux};
        }
    }

    /** En qué línea y en qué punto de los 1568 sale ese sitio; false = no sale. Sin mirar si cae antes o después de lo que ha llegado. */
    public boolean punto(double lat, double lon, double[] sale) {
        double f = Math.toRadians(lat), l = Math.toRadians(lon), cf = Math.cos(f), ux = cf * Math.cos(l), uy = cf * Math.sin(l), uz = Math.sin(f), c = A / Math.sqrt(1 - E2 * uz * uz);
        return punto(c * ux, c * uy, c * (1 - E2) * uz, ux, uy, uz, sale);
    }
    /** Latitud y longitud de ese punto de la foto; null = mira al espacio. */
    double[] sitio(double linea, double punto) {
        double k = (t0 + linea * paso - desde) / CADA;
        int i = Math.max(0, Math.min(n - 2, (int) k));
        double w = k - i, g = Math.toRadians((0.5 - punto / Foto.PUNTOS) * BARRE + giro), cg = Math.cos(g), sg = Math.sin(g), z = 1 / (1 - E2);
        double[] s = new double[12];
        for (int j = 0; j < 12; j++) s[j] = e[i][j] + w * (e[i + 1][j] - e[i][j]);
        double dx = cg * s[6] + sg * s[9], dy = cg * s[7] + sg * s[10], dz = cg * s[8] + sg * s[11];
        // dónde corta esa mirada al suelo
        double a = dx * dx + dy * dy + z * dz * dz, b = s[0] * dx + s[1] * dy + z * s[2] * dz, c = s[0] * s[0] + s[1] * s[1] + z * s[2] * s[2] - A * A, q = b * b - a * c;
        if (q < 0) return null;
        double t = (-b - Math.sqrt(q)) / a, x = s[0] + t * dx, y = s[1] + t * dy;
        return new double[]{Math.toDegrees(Math.atan2(z * (s[2] + t * dz), Math.hypot(x, y))), Math.toDegrees(Math.atan2(y, x))};
    }
    private boolean punto(double x, double y, double z, double ux, double uy, double uz, double[] sale) {
        double k = n / 2.0, bien = 0;
        for (int v = 0; v < 12; v++) {
            int i = Math.max(0, Math.min(n - 2, (int) k));
            double w = k - i, delante = 0;
            double[] a = e[i], b = e[i + 1];
            double dx = x - (a[0] + w * (b[0] - a[0])), dy = y - (a[1] + w * (b[1] - a[1])), dz = z - (a[2] + w * (b[2] - a[2]));
            delante = dx * (a[3] + w * (b[3] - a[3])) + dy * (a[4] + w * (b[4] - a[4])) + dz * (a[5] + w * (b[5] - a[5]));
            if (Math.abs(delante) < 0.05) { bien = 1; break; }
            k += delante / 6.6 * 1000 / CADA;      // el suelo pasa por debajo a unos 6,6 km por segundo
            if (k < -60 || k > n + 60) return false;
        }
        if (bien == 0 || k < 0 || k > n - 1) return false;
        int i = Math.min(n - 2, (int) k);
        double w = k - i;
        double[] a = e[i], b = e[i + 1];
        double dx = x - (a[0] + w * (b[0] - a[0])), dy = y - (a[1] + w * (b[1] - a[1])), dz = z - (a[2] + w * (b[2] - a[2]));
        if (dx * ux + dy * uy + dz * uz > 0) return false;      // está detrás del horizonte
        double abajo = dx * (a[6] + w * (b[6] - a[6])) + dy * (a[7] + w * (b[7] - a[7])) + dz * (a[8] + w * (b[8] - a[8]));
        double derecha = dx * (a[9] + w * (b[9] - a[9])) + dy * (a[10] + w * (b[10] - a[10])) + dz * (a[11] + w * (b[11] - a[11]));
        double g = Math.toDegrees(Math.atan2(derecha, abajo)) - giro;
        if (Math.abs(g) > BARRE / 2 + 1) return false;
        sale[0] = (desde + k * CADA - t0) / paso;
        sale[1] = (0.5 - g / BARRE) * Foto.PUNTOS;
        return true;
    }
}
