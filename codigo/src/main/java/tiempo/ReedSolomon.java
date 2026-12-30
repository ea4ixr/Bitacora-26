package tiempo;

/** 2.69: arregla los bytes que aún hayan llegado mal: hasta 16 de cada 255 (el código de las tramas espaciales, CCSDS). */
final class ReedSolomon {
    private static final int[] EXP = new int[510], LOG = new int[256];
    static { int v = 1; for (int i = 0; i < 255; i++) { EXP[i] = EXP[i + 255] = v; LOG[v] = i; v <<= 1; if (v > 255) v ^= 0x187; } }
    private static int por(int a, int b) { return a == 0 || b == 0 ? 0 : EXP[LOG[a] + LOG[b]]; }
    private static int beta(int e) { return EXP[Math.floorMod(e, 255) * 11 % 255]; }      // las raíces van de once en once

    /** Uno de cada cuatro bytes de «d» desde «de»: 255. Los arregla en su sitio y devuelve cuántos eran; -1 = demasiados. */
    static int arregla(byte[] d, int de) {
        int[] s = new int[32];
        boolean mal = false;
        for (int j = 0; j < 32; j++) {
            int r = beta(112 + j), v = 0;
            for (int i = 0; i < 255; i++) v = por(v, r) ^ d[de + 4 * i] & 0xFF;
            s[j] = v;
            mal |= v != 0;
        }
        if (!mal) return 0;
        // Berlekamp-Massey: el polinomio que señala los sitios
        int[] c = new int[33], b = new int[33];
        c[0] = b[0] = 1;
        int l = 0, m = 1, bb = 1;
        for (int n = 0; n < 32; n++) {
            int e = s[n];
            for (int i = 1; i <= l; i++) e ^= por(c[i], s[n - i]);
            if (e == 0) { m++; continue; }
            int[] t = c.clone();
            int f = por(e, EXP[255 - LOG[bb]]);
            for (int i = m; i < 33; i++) c[i] ^= por(f, b[i - m]);
            if (2 * l <= n) { l = n + 1 - l; b = t; bb = e; m = 1; } else m++;
        }
        if (l > 16) return -1;
        int[] o = new int[32];
        for (int i = 0; i < 32; i++) for (int j = 0; j <= Math.min(i, l); j++) o[i] ^= por(c[j], s[i - j]);
        int[] sitios = new int[16], valor = new int[16];
        int van = 0;
        for (int i = 0; i < 255; i++) {      // i = la potencia: el último byte es la 0
            int x = beta(-i), v = 0, dv = 0, pot = 1;
            for (int j = 0; j <= l; j++) { v ^= por(c[j], pot); if ((j & 1) == 0 && j < l) dv ^= por(c[j + 1], pot); pot = por(pot, x); }
            if (v != 0) continue;
            if (van == l || dv == 0) return -1;
            int w = 0;
            pot = 1;
            for (int j = 0; j < 32; j++) { w ^= por(o[j], pot); pot = por(pot, x); }
            sitios[van] = 254 - i;
            valor[van++] = por(por(w, EXP[255 - LOG[dv]]), beta(i * (1 - 112)));
        }
        if (van != l) return -1;
        for (int k = 0; k < van; k++) d[de + 4 * sitios[k]] ^= (byte) valor[k];
        return van;
    }
}
