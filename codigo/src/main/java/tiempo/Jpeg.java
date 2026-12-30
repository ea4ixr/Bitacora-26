package tiempo;

/** 2.69: cada paquete trae 14 cuadros de 8 x 8 puntos, comprimidos como en un JPEG en blanco y negro con las tablas de siempre. */
final class Jpeg {
    private static final int[] CUANTO = {16, 11, 10, 16, 24, 40, 51, 61, 12, 12, 14, 19, 26, 58, 60, 55, 14, 13, 16, 24, 40, 57, 69, 56, 14, 17, 22, 29, 51, 87, 80, 62,
            18, 22, 37, 56, 68, 109, 103, 77, 24, 35, 55, 64, 81, 104, 113, 92, 49, 64, 78, 87, 103, 121, 120, 101, 72, 92, 95, 98, 112, 100, 103, 99};
    private static final int[] ORDEN = {0, 1, 8, 16, 9, 2, 3, 10, 17, 24, 32, 25, 18, 11, 4, 5, 12, 19, 26, 33, 40, 48, 41, 34, 27, 20, 13, 6, 7, 14, 21, 28,
            35, 42, 49, 56, 57, 50, 43, 36, 29, 22, 15, 23, 30, 37, 44, 51, 58, 59, 52, 45, 38, 31, 39, 46, 53, 60, 61, 54, 47, 55, 62, 63};
    private static final int[] DC_N = {0, 1, 5, 1, 1, 1, 1, 1, 1, 0, 0, 0, 0, 0, 0, 0}, AC_N = {0, 2, 1, 3, 3, 2, 4, 3, 5, 5, 4, 4, 0, 0, 1, 125};
    private static final int[] DC_V = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11}, AC_V = {1, 2, 3, 0, 4, 17, 5, 18, 33, 49, 65, 6, 19, 81, 97, 7, 34, 113, 20, 50, 129, 145, 161, 8, 35, 66, 177, 193, 21, 82, 209, 240,
            36, 51, 98, 114, 130, 9, 10, 22, 23, 24, 25, 26, 37, 38, 39, 40, 41, 42, 52, 53, 54, 55, 56, 57, 58, 67, 68, 69, 70, 71, 72, 73, 74, 83, 84, 85, 86, 87, 88, 89, 90, 99, 100, 101, 102, 103, 104, 105, 106,
            115, 116, 117, 118, 119, 120, 121, 122, 131, 132, 133, 134, 135, 136, 137, 138, 146, 147, 148, 149, 150, 151, 152, 153, 154, 162, 163, 164, 165, 166, 167, 168, 169, 170, 178, 179, 180, 181, 182, 183,
            184, 185, 186, 194, 195, 196, 197, 198, 199, 200, 201, 202, 210, 211, 212, 213, 214, 215, 216, 217, 218, 225, 226, 227, 228, 229, 230, 231, 232, 233, 234, 241, 242, 243, 244, 245, 246, 247, 248, 249, 250};
    private static final float[][] COS = new float[8][8];
    static { for (int u = 0; u < 8; u++) for (int i = 0; i < 8; i++) COS[u][i] = (float) (Math.sqrt((u == 0 ? 1 : 2) / 8.0) * Math.cos((2 * i + 1) * u * Math.PI / 16)); }

    private final byte[] d;
    private final int fin;
    private int sitio, bit = 0;
    private Jpeg(byte[] d, int de, int fin) { this.d = d; sitio = de; this.fin = fin; }
    private int bit() {
        if (sitio >= fin) return -1;
        int v = d[sitio] >> 7 - bit & 1;
        if (++bit == 8) { bit = 0; sitio++; }
        return v;
    }
    private int codigo(int[] cuantos, int[] valores) {
        int c = 0, primero = 0, i = 0;
        for (int l = 0; l < 16; l++) {
            int b = bit();
            if (b < 0) return -1;
            c = c << 1 | b;
            if (c - primero < cuantos[l]) return valores[i + c - primero];
            i += cuantos[l];
            primero = primero + cuantos[l] << 1;
        }
        return -1;
    }
    private int valor(int n) {
        int v = 0;
        for (int i = 0; i < n; i++) v = v << 1 | Math.max(0, bit());
        return n > 0 && v < 1 << n - 1 ? v - (1 << n) + 1 : v;
    }

    /** 112 x 8 puntos, por filas. Si el paquete se corta, lo que falte se queda en negro. */
    static byte[] trozo(byte[] b, int de, int fin, int calidad) {
        byte[] s = new byte[112 * 8];
        Jpeg j = new Jpeg(b, de, fin);
        float f = calidad < 50 ? 5000f / calidad : 200 - 2 * calidad;
        if (calidad < 50) f = 5000 / calidad;
        int[] q = new int[64];
        for (int i = 0; i < 64; i++) q[i] = Math.max(1, (int) Math.floor(CUANTO[i] * f / 100 + 0.5));
        int dc = 0;
        float[] c = new float[64], t = new float[64];
        for (int k = 0; k < 14; k++) {
            java.util.Arrays.fill(c, 0);
            int n = j.codigo(DC_N, DC_V);
            if (n < 0) return s;
            dc += j.valor(n);
            c[0] = dc * q[0];
            for (int i = 1; i < 64; i++) {
                int v = j.codigo(AC_N, AC_V);
                if (v < 0) return s;
                if (v == 0) break;
                i += v >> 4;
                int x = j.valor(v & 15);
                if (i < 64) c[ORDEN[i]] = x * q[ORDEN[i]];
            }
            for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) { float v = 0; for (int u = 0; u < 8; u++) v += COS[u][x] * c[8 * y + u]; t[8 * y + x] = v; }
            for (int x = 0; x < 8; x++) for (int y = 0; y < 8; y++) {
                float v = 128;
                for (int u = 0; u < 8; u++) v += COS[u][y] * t[8 * u + x];
                s[112 * y + 8 * k + x] = (byte) Math.max(0, Math.min(255, Math.round(v)));
            }
        }
        return s;
    }
}
