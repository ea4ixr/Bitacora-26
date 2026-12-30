package tiempo;

/** 2.69: deshace el código de protección de la señal (convolucional 1/2, de 7 bits, 171 y 133 en octal): de cada dos bits dudosos saca uno, el que mejor encaja con todos los de alrededor. */
final class Viterbi {
    private static final int S = 64, ATRAS = 96;
    /** Los dos bits que saldrían desde cada estado con un 0; con un 1 salen los contrarios. */
    private static final int[] SALE = new int[S];
    static { for (int s = 0; s < S; s++) SALE[s] = Integer.bitCount(s & 0x39) % 2 << 1 | Integer.bitCount(s & 0x1B) % 2; }
    // el estado son los seis últimos bits, el más nuevo delante: 0x79 y 0x5B sin el bit que entra

    private int[] m = new int[S], nueva = new int[S];
    private final long[] viene;
    private final int trozo;
    private int puestos = 0, llenos = 0;
    private long posible = 0, sacado = 0;

    Viterbi(int trozo) { this.trozo = trozo; viene = new long[trozo + ATRAS]; }

    /** De 0 a 1: lo bien que ha encajado lo último (con ruido solo, unos 0,8). */
    double encaja() { double r = posible == 0 ? 0 : sacado / (double) posible; posible = sacado = 0; return r; }

    /** «trozo» parejas (a, b); positivo = 0. Devuelve los bits que salen, que van ATRAS por detrás; al empezar, ninguno. */
    int descodifica(byte[] x, int de, byte[] bits) {
        int antes = mejor(), base = m[antes];
        for (int k = 0; k < trozo; k++) {
            int a = x[de + 2 * k], b = x[de + 2 * k + 1];
            posible += Math.abs(a) + Math.abs(b);
            int m0 = a + b, m1 = a - b;
            long d = 0;
            for (int s = 0; s < S / 2; s++) {
                // al estado s (entra un 0) y al s+32 (entra un 1) se llega desde 2s y desde 2s+1
                int p = 2 * s, q = p + 1, op = SALE[p], oq = SALE[q];
                int gp = op == 0 ? m0 : op == 3 ? -m0 : op == 1 ? m1 : -m1, gq = oq == 0 ? m0 : oq == 3 ? -m0 : oq == 1 ? m1 : -m1;
                int x0 = m[p] + gp, y0 = m[q] + gq, x1 = m[p] - gp, y1 = m[q] - gq;
                if (y0 > x0) { nueva[s] = y0; d |= 1L << s; } else nueva[s] = x0;
                if (y1 > x1) { nueva[s + 32] = y1; d |= 1L << s + 32; } else nueva[s + 32] = x1;
            }
            int[] t = m; m = nueva; nueva = t;
            viene[puestos] = d;
            if (++puestos == viene.length) puestos = 0;
        }
        int s = mejor(), alto = m[s];
        sacado += alto - base;
        for (int k = 0; k < S; k++) m[k] -= alto;
        llenos = Math.min(viene.length, llenos + trozo);
        int j = puestos, salen = Math.max(0, llenos - ATRAS), n = salen;
        for (int k = 0; k < llenos; k++) {
            if (--j < 0) j = viene.length - 1;
            if (k >= ATRAS) bits[--n] = (byte) (s >> 5);
            s = (s & 31) << 1 | (int) (viene[j] >>> s & 1);
        }
        return salen;
    }
    private int mejor() { int s = 0; for (int k = 1; k < S; k++) if (m[k] > m[s]) s = k; return s; }
}
