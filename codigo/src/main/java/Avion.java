import java.util.ArrayList;
import java.util.List;

/** 2.75: un avión y lo que se sabe de él: lo que manda (posición, altura, velocidad…) y lo que se busca (matrícula, tipo). */
final class Avion {
    static final int NO_SE = Integer.MIN_VALUE;
    final int hex;
    String vuelo = "", matricula = "", tipo = "", modelo = "", fabricado = "", squawk = "", categoria = "", emergencia = "";
    double lat = Double.NaN, lon = Double.NaN, velocidad = Double.NaN, rumbo = Double.NaN, senal = Double.NaN;
    int altura = NO_SE, sube = NO_SE;
    boolean suelo = false, militar = false;
    /** Cuándo se ha sabido algo de él, y su posición, por la antena y por internet. */
    long visto = 0, vistoPos = 0, antenaMs = 0;
    final long primero = System.currentTimeMillis();
    long mensajes = 0;
    /** Por dónde ha pasado desde que se ve: {lat, lon, altura en pies, ms}. */
    final List<double[]> rastro = new ArrayList<>();

    Avion(int hex) { this.hex = hex; }
    String codigo() { return String.format("%06X", hex & 0xFFFFFF); }
    boolean hayPosicion() { return !Double.isNaN(lat); }
    boolean porAntena(long ahora) { return ahora - antenaMs < 60_000; }
    /** Cómo se le llama en el mapa: su vuelo; si no lo dice, su matrícula; si no, su número. */
    String nombre() { return !vuelo.isEmpty() ? vuelo : !matricula.isEmpty() ? matricula : codigo(); }
    boolean helicoptero() { return categoria.equals("A7") || DatosAviones.especie(tipo).equals("H"); }

    void enSitio(double la, double lo, long ms) {
        lat = la;
        lon = lo;
        vistoPos = visto = Math.max(visto, ms);
        double[] u = rastro.isEmpty() ? null : rastro.get(rastro.size() - 1);
        if (u == null || distancia(u[0], u[1], la, lo) > 0.4) { rastro.add(new double[]{la, lo, altura == NO_SE ? 0 : altura, ms}); if (rastro.size() > 2000) rastro.remove(0); }
    }

    /** Kilómetros entre dos sitios. */
    static double distancia(double a1, double o1, double a2, double o2) {
        double p1 = Math.toRadians(a1), p2 = Math.toRadians(a2), d = Math.toRadians(o2 - o1), h = Math.sin((p2 - p1) / 2) * Math.sin((p2 - p1) / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(d / 2) * Math.sin(d / 2);
        return 2 * 6371 * Math.asin(Math.min(1, Math.sqrt(h)));
    }
    /** Hacia dónde queda el segundo desde el primero, en grados. */
    static double hacia(double a1, double o1, double a2, double o2) {
        double p1 = Math.toRadians(a1), p2 = Math.toRadians(a2), d = Math.toRadians(o2 - o1);
        return (Math.toDegrees(Math.atan2(Math.sin(d) * Math.cos(p2), Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(d))) + 360) % 360;
    }

    // ------------------------------------------------------------------ entender sus mensajes
    private final int[] cprLat = {-1, -1}, cprLon = {-1, -1};
    private final long[] cprMs = {0, 0};
    private final boolean[] cprSuelo = {false, false};
    private int dudas = 0;

    private static int bits(byte[] m, int de, int n) { int v = 0; for (int k = 0; k < n; k++) v = v << 1 | m[de + k >> 3] >> 7 - (de + k & 7) & 1; return v; }      // «de» = 0 es el primero
    private static final String LETRAS = "#ABCDEFGHIJKLMNOPQRSTUVWXYZ##### ###############0123456789######";

    /** «yo»: dónde está la antena, {lat, lon}; null = no se sabe. */
    void mensaje(byte[] m, double db, long ms, double[] yo) {
        visto = antenaMs = ms;
        mensajes++;
        senal = Double.isNaN(senal) ? db : senal * 0.9 + db * 0.1;
        int df = (m[0] & 0xFF) >> 3;
        if (df == 0 || df == 4 || df == 16 || df == 20) { int h = altura13(bits(m, 19, 13)); if (h != NO_SE && !suelo) altura = h; }
        else if (df == 5 || df == 21) squawk = squawk(bits(m, 19, 13));
        else if (df == 17 || df == 18 && (m[0] & 7) <= 1) adsb(m, ms, yo);
    }

    private void adsb(byte[] m, long ms, double[] yo) {
        int tc = bits(m, 32, 5), sub = bits(m, 37, 3);
        if (tc >= 1 && tc <= 4) {
            StringBuilder s = new StringBuilder();
            for (int k = 0; k < 8; k++) s.append(LETRAS.charAt(bits(m, 40 + 6 * k, 6)));
            String v = s.toString().trim();
            if (!v.contains("#") && !v.isEmpty()) vuelo = v;
            if (sub > 0) categoria = "" + "DCBA".charAt(tc - 1) + sub;
        } else if (tc >= 5 && tc <= 8) {
            suelo = true;
            altura = 0;
            sube = NO_SE;
            double v = enTierra(bits(m, 37, 7));
            if (!Double.isNaN(v)) velocidad = v;
            if (bits(m, 44, 1) == 1) rumbo = bits(m, 45, 7) * 360 / 128.0;
            posicion(m, ms, yo, true);
        } else if (tc >= 9 && tc <= 18 || tc >= 20 && tc <= 22) {
            suelo = false;
            if (tc <= 18) { int h = altura12(bits(m, 40, 12)); if (h != NO_SE) altura = h; }
            posicion(m, ms, yo, false);
        } else if (tc == 19 && (sub == 1 || sub == 2)) {
            int vx = bits(m, 46, 10), vy = bits(m, 57, 10);
            if (vx > 0 && vy > 0) {
                double x = (vx - 1) * (sub == 2 ? 4 : 1) * (bits(m, 45, 1) == 1 ? -1 : 1), y = (vy - 1) * (sub == 2 ? 4 : 1) * (bits(m, 56, 1) == 1 ? -1 : 1);
                velocidad = Math.hypot(x, y);
                if (velocidad > 1) rumbo = (Math.toDegrees(Math.atan2(x, y)) + 360) % 360;
            }
            vertical(m);
        } else if (tc == 19 && (sub == 3 || sub == 4)) {
            if (bits(m, 45, 1) == 1) rumbo = bits(m, 46, 10) * 360 / 1024.0;
            int v = bits(m, 57, 10);
            if (v > 0) velocidad = (v - 1) * (sub == 4 ? 4 : 1);
            vertical(m);
        } else if (tc == 28 && sub == 1) {
            int e = bits(m, 40, 3);
            emergencia = e == 0 ? "" : EMERGENCIAS[e];
            int id = bits(m, 43, 13);
            if (id != 0) squawk = squawk(id);
        }
    }
    static final String[] EMERGENCIAS = {"", "Emergencia", "Emergencia médica", "Poco combustible", "Sin radio", "Interferencia ilícita", "Avión derribado", ""};
    private void vertical(byte[] m) { int v = bits(m, 69, 9); if (v > 0) sube = (v - 1) * 64 * (bits(m, 68, 1) == 1 ? -1 : 1); }

    /** Velocidad por el suelo, en nudos: va a saltos cada vez mayores. */
    private static double enTierra(int v) {
        if (v == 0 || v > 124) return Double.NaN;
        if (v == 1) return 0;
        double[][] t = {{2, 0.125, 0.125}, {9, 1, 0.25}, {13, 2, 0.5}, {39, 15, 1}, {94, 70, 2}, {109, 100, 5}, {124, 175, 0}};
        for (int k = t.length - 1; k >= 0; k--) if (v >= t[k][0]) return t[k][1] + (v - t[k][0]) * t[k][2];
        return Double.NaN;
    }
    private static int altura12(int h) { return h == 0 ? NO_SE : (h & 16) != 0 ? ((h & 0xFE0) >> 1 | h & 15) * 25 - 1000 : NO_SE; }
    private static int altura13(int h) { return h == 0 || (h & 64) != 0 || (h & 16) == 0 ? NO_SE : ((h & 0x1F80) >> 2 | (h & 0x20) >> 1 | h & 15) * 25 - 1000; }
    /** C1 A1 C2 A2 C4 A4 · B1 D1 B2 D2 B4 D4. */
    private static String squawk(int id) {
        int a = (id >> 11 & 1) + (id >> 9 & 1) * 2 + (id >> 7 & 1) * 4, b = (id >> 5 & 1) + (id >> 3 & 1) * 2 + (id >> 1 & 1) * 4, c = (id >> 12 & 1) + (id >> 10 & 1) * 2 + (id >> 8 & 1) * 4, d = (id >> 4 & 1) + (id >> 2 & 1) * 2 + (id & 1) * 4;
        return "" + a + b + c + d;
    }

    // La posición va repartida en dos mensajes, uno «par» y otro «impar»: hacen falta los dos para la primera vez; después basta con uno
    private void posicion(byte[] m, long ms, double[] yo, boolean enSuelo) {
        int i = bits(m, 53, 1);
        cprLat[i] = bits(m, 54, 17);
        cprLon[i] = bits(m, 71, 17);
        cprMs[i] = ms;
        cprSuelo[i] = enSuelo;
        double[] p = null;
        if (hayPosicion() && ms - vistoPos < 60_000) p = cerca(lat, lon, cprLat[i], cprLon[i], i, enSuelo);
        if (p != null && !posible(p, ms)) {      // ha dado un salto imposible: a la tercera se empieza de nuevo
            if (++dudas < 3) return;
            p = null;
            lat = lon = Double.NaN;
            rastro.clear();
        }
        if (p == null) {
            int o = 1 - i;
            if (cprLat[o] < 0 || cprSuelo[o] != enSuelo || Math.abs(ms - cprMs[o]) > (enSuelo ? 25_000 : 10_000)) return;
            p = enSuelo ? yo == null ? null : dosEnSuelo(cprLat[0], cprLon[0], cprLat[1], cprLon[1], i, yo) : dos(cprLat[0], cprLon[0], cprLat[1], cprLon[1], i);
            if (p == null || Math.abs(p[0]) > 90 || yo != null && distancia(yo[0], yo[1], p[0], p[1]) > 700) return;
        }
        dudas = 0;
        enSitio(p[0], p[1], ms);
    }
    private boolean posible(double[] p, long ms) { return distancia(lat, lon, p[0], p[1]) < 3 + (ms - vistoPos) / 1000.0 * 0.6; }      // más de 2000 km/h, no

    private static double resto(double a, double b) { double r = a % b; return r < 0 ? r + b : r; }
    /** En cuántas zonas de longitud se parte el mundo a esa latitud. */
    static int zonas(double lat) {
        double l = Math.abs(lat);
        if (l < 1e-9) return 59;
        if (l > 87) return 1;
        if (l == 87) return 2;
        double c = Math.cos(Math.toRadians(l));
        return (int) Math.floor(2 * Math.PI / Math.acos(1 - (1 - Math.cos(Math.PI / 30)) / (c * c)));
    }
    static double[] dos(int la0, int lo0, int la1, int lo1, int ultimo) {
        double a0 = la0 / 131072.0, a1 = la1 / 131072.0, o0 = lo0 / 131072.0, o1 = lo1 / 131072.0, j = Math.floor(59 * a0 - 60 * a1 + 0.5), r0 = 6 * (resto(j, 60) + a0), r1 = 360 / 59.0 * (resto(j, 59) + a1);
        if (r0 >= 270) r0 -= 360;
        if (r1 >= 270) r1 -= 360;
        if (Math.abs(r0) > 90 || Math.abs(r1) > 90 || zonas(r0) != zonas(r1)) return null;
        double la = ultimo == 0 ? r0 : r1;
        int nl = zonas(la), ni = Math.max(nl - ultimo, 1);
        double n = Math.floor(o0 * (nl - 1) - o1 * nl + 0.5), lo = 360.0 / ni * (resto(n, ni) + (ultimo == 0 ? o0 : o1));
        return new double[]{la, resto(lo + 180, 360) - 180};
    }
    /** Por el suelo la misma cuenta da cuatro sitios del mundo: es el que está cerca de la antena. */
    static double[] dosEnSuelo(int la0, int lo0, int la1, int lo1, int ultimo, double[] yo) {
        double a0 = la0 / 131072.0, a1 = la1 / 131072.0, o0 = lo0 / 131072.0, o1 = lo1 / 131072.0, j = Math.floor(59 * a0 - 60 * a1 + 0.5), r0 = 1.5 * (resto(j, 60) + a0), r1 = 90 / 59.0 * (resto(j, 59) + a1);
        if (yo[0] < 0) { r0 -= 90; r1 -= 90; }
        if (zonas(r0) != zonas(r1)) return null;
        double la = ultimo == 0 ? r0 : r1;
        int nl = zonas(la), ni = Math.max(nl - ultimo, 1);
        double n = Math.floor(o0 * (nl - 1) - o1 * nl + 0.5), lo = 90.0 / ni * (resto(n, ni) + (ultimo == 0 ? o0 : o1)), mejor = 0, dm = 1e9;
        for (int k = 0; k < 4; k++) { double x = resto(lo + 90 * k + 180, 360) - 180, d = distancia(yo[0], yo[1], la, x); if (d < dm) { dm = d; mejor = x; } }
        return dm > 400 ? null : new double[]{la, mejor};
    }
    static double[] cerca(double lat0, double lon0, int la, int lo, int i, boolean enSuelo) {
        double vuelta = enSuelo ? 90 : 360, a = la / 131072.0, o = lo / 131072.0, dla = vuelta / (60 - i), j = Math.floor(lat0 / dla) + Math.floor(resto(lat0, dla) / dla - a + 0.5), r = dla * (j + a);
        if (Math.abs(r) > 90) return null;
        double dlo = vuelta / Math.max(zonas(r) - i, 1), n = Math.floor(lon0 / dlo) + Math.floor(resto(lon0, dlo) / dlo - o + 0.5);
        return new double[]{r, resto(dlo * (n + o) + 180, 360) - 180};
    }
}
