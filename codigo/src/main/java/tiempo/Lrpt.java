package tiempo;

/**
 * 2.69: de los bits de la señal a los trozos de foto de los METEOR.
 * Los pasos son los de la norma de los datos espaciales (CCSDS): código convolucional, marca de trama, mezcla, Reed-Solomon, tramas, paquetes y, dentro, trozos de JPEG.
 * Los satélites pueden mandar de varias maneras (con los bits repartidos o sin repartir, con el signo relativo o no) y las cambian: se prueba cuál es y no hay que elegir nada.
 * Escrito de nuevo siguiendo los pasos y las tablas de meteor_decode, de dbdexter-dev (licencia MIT).
 */
final class Lrpt {
    interface Salida {
        /** Un trozo de foto: 14 cuadros de 8 x 8 puntos (112 x 8). «canal», de 1 a 6; «sitio», de 0 a 13; «cuenta», el número del paquete; «ms», la hora de a bordo (la de Moscú). */
        void trozo(int canal, int sitio, int cuenta, int dia, long ms, byte[] puntos);
    }
    private static final int MARCA = 0x1ACFFC1D, TROZO = 512, PRUEBA = 2048, RAMAS = 36, RETRASO = 2048, SALTO = RAMAS * RETRASO, TARDA = (RAMAS - 1) * SALTO;

    private final Salida salida;
    /** 2.73: cada trama buena, ya sin mezclar y arreglada: 1020 bytes. */
    private final java.util.function.Consumer<byte[]> alTrama;
    private volatile int buenas, malas, arreglados, trozos;
    private volatile boolean enganchado;

    Lrpt(Salida s, java.util.function.Consumer<byte[]> t) { salida = s; alTrama = t; }
    int tramasBuenas() { return buenas; }
    int tramasMalas() { return malas; }
    int trozos() { return trozos; }
    boolean enganchado() { return enganchado; }

    // ------------------------------------------------------------------ 1: ¿están repartidos? Una marca de 8 bits (0x27) cada 72 lo delata
    private final byte[] cola = new byte[1 << 16];
    private int hay = 0;
    private int reparto = 0;      // 0: por mirar; 1: no; 2: sí
    private final int[] signos = {1, 1};
    private int porMirar = 0;

    /** Bits blandos, en su orden: positivo = 0. */
    void bits(byte[] b, int n) {
        System.arraycopy(b, 0, cola, hay, n);
        hay += n;
        int de = 0;
        while (hay - de >= 80 * 128) {
            // cada dos segundos se vuelve a mirar, por si ha cambiado o se ha escapado un bit
            if (reparto == 0 || --porMirar <= 0) {
                int s = marcas(de);
                porMirar = 16;
                if (s >= 0) { if (reparto != 2) { reparto = 2; vaciar(); } de += s; if (hay - de < 80 * 128) break; }
                else if (reparto != 1 && ++sinMarcas > (reparto == 2 ? 4 : 0)) { reparto = 1; reiniciar(); }
            }
            if (reparto == 2) for (int k = 0; k < 128; k++, de += 80) for (int j = 8; j < 80; j++) repartido((byte) (cola[de + j] * signos[j & 1]));
            else { pasar(cola, de, 80 * 128); de += 80 * 128; }
        }
        System.arraycopy(cola, de, cola, 0, hay -= de);
    }
    private int sinMarcas = 0;
    /** Dónde empieza la primera marca; -1 = no hay. Deja apuntado si la señal viene con el signo cambiado en los bits pares o en los impares. */
    private int marcas(int de) {
        int[] s = new int[80];
        long fuerza = 0;
        for (int k = 0; k < 127 * 80; k++) { s[k % 80] += cola[de + k]; fuerza += Math.abs(cola[de + k]); }
        double media = fuerza / 80.0;
        int mejor = 0, donde = 0, a = 1, b = 1;
        for (int d = 0; d < 80; d++) for (int g = 0; g < 4; g++) {
            int x = (g & 1) == 0 ? 1 : -1, y = (g & 2) == 0 ? 1 : -1, v = 0;
            for (int j = 0; j < 8; j++) v += s[(d + j) % 80] * ((0x27 >> 7 - j & 1) == 0 ? 1 : -1) * ((j & 1) == 0 ? x : y);
            if (v > mejor) { mejor = v; donde = d; a = x; b = y; }
        }
        if (mejor < 8 * media * 0.45) return -1;
        sinMarcas = 0;
        signos[0] = a;
        signos[1] = b;
        return donde;
    }
    private byte[] junta;
    private long nj;
    private final byte[] junto = new byte[4096];
    private int nju = 0;
    private void vaciar() { junta = new byte[TARDA + SALTO]; nj = 0; nju = 0; reiniciar(); }
    /** Cada bit, a su sitio: la rama 0 espera lo que tardan las otras 35. */
    private void repartido(byte v) {
        int rama = (int) (nj % RAMAS);
        // sale el que hace TARDA que tendría que estar completo
        long sitio = nj - (long) rama * SALTO, sale = nj - TARDA;
        if (sitio >= 0) junta[(int) (sitio % junta.length)] = v;
        if (sale >= 0) { junto[nju++] = junta[(int) (sale % junta.length)]; if (nju == junto.length) { pasar(junto, 0, nju); nju = 0; } }
        nj++;
    }

    // ------------------------------------------------------------------ 2: Viterbi. De las ocho maneras de emparejar los bits, la que mejor encaja
    private final byte[] pares = new byte[1 << 17], bien = new byte[2 * PRUEBA], bits = new byte[PRUEBA];
    private int np = 0, manera = -1, flojos = 0;
    private Viterbi v = new Viterbi(TROZO);

    private void reiniciar() { np = 0; manera = -1; flojos = 0; enganchado = false; v = new Viterbi(TROZO); nReg = 0; dentro = -1; }
    private void pasar(byte[] b, int de, int n) {
        System.arraycopy(b, de, pares, np, n);
        np += n;
        int i = 0;
        while (true) {
            if (manera < 0) {
                if (np - i < 2 * PRUEBA + 2) break;
                double mejor = 0;
                int cual = 0;
                for (int g = 0; g < 8; g++) {
                    Viterbi x = new Viterbi(PRUEBA);
                    empareja(i, g, PRUEBA);
                    x.descodifica(bien, 0, bits);
                    double e = x.encaja();
                    if (e > mejor) { mejor = e; cual = g; }
                }
                if (mejor < UMBRAL) { i += PRUEBA; continue; }
                manera = cual;
                flojos = 0;
                v = new Viterbi(TROZO);
            }
            if (np - i < 2 * TROZO + 2) break;
            empareja(i, manera, TROZO);
            i += 2 * TROZO;
            int m = v.descodifica(bien, 0, bits);
            for (int k = 0; k < m; k++) bit(bits[k]);
            if (v.encaja() > UMBRAL) flojos = 0;
            else if (++flojos > 12) { manera = -1; enganchado = false; }      // ya no encaja: se ha escapado medio símbolo, o no hay señal
        }
        System.arraycopy(pares, i, pares, 0, np -= i);
    }
    static double UMBRAL = 0.88;
    private void empareja(int i, int g, int n) {
        int o = g & 1, s = (g & 2) == 0 ? 1 : -1, x = (g & 4) == 0 ? 0 : 1;
        for (int k = 0; k < n; k++) { bien[2 * k + x] = pares[i + o + 2 * k]; bien[2 * k + 1 - x] = (byte) (s * pares[i + o + 2 * k + 1]); }
    }

    // ------------------------------------------------------------------ 3: las tramas: una marca y 1020 bytes
    private int regD, regB, antes, nReg = 0, dentro = -1, modo = 0;      // modo 0: signo relativo; 1: tal cual; 2: del revés
    private final byte[] trama = new byte[1020];
    private void bit(int b) {
        int d = b ^ antes;
        antes = b;
        regD = regD << 1 | d;
        regB = regB << 1 | b;
        if (dentro >= 0) {
            int u = modo == 0 ? d : modo == 1 ? b : b ^ 1;
            trama[dentro >> 3] = (byte) (trama[dentro >> 3] << 1 | u);
            if (++dentro < 1020 * 8) return;
            boolean ok = trama();
            // detrás viene la marca de la siguiente: si esta era buena, se da por hecho aunque llegue mal
            dentro = -1;
            nReg = ok ? -32 : 0;
            return;
        }
        if (nReg < 0) {
            if (++nReg < 0) return;
            int r = modo == 0 ? regD : modo == 1 ? regB : ~regB;
            if (Integer.bitCount(r ^ MARCA) <= 10) { dentro = 0; return; }
        }
        if (++nReg < 32) return;
        for (int m = 0; m < 3; m++) if (Integer.bitCount((m == 0 ? regD : m == 1 ? regB : ~regB) ^ MARCA) <= 3) { modo = m; dentro = 0; return; }
    }
    private static final byte[] MEZCLA = new byte[1020];
    static {
        int e = 0xFF;
        for (int i = 0; i < 1020 * 8; i++) { MEZCLA[i >> 3] = (byte) (MEZCLA[i >> 3] << 1 | e & 1); e = e >> 1 | ((e >> 7 ^ e >> 5 ^ e >> 3 ^ e) & 1) << 7; }
    }
    private boolean trama() {
        for (int i = 0; i < 1020; i++) trama[i] ^= MEZCLA[i];
        int total = 0;
        for (int j = 0; j < 4; j++) {
            int e = ReedSolomon.arregla(trama, j);
            if (e < 0) { malas++; if (malas > buenas + 3) enganchado = false; return false; }
            total += e;
        }
        buenas++;
        arreglados += total;
        enganchado = true;
        alTrama.accept(trama);
        paquetes();
        return true;
    }

    // ------------------------------------------------------------------ 4: los paquetes que van dentro de las tramas
    private final byte[] pend = new byte[1 << 17];
    private int nPend = 0, cuenta = -1;
    private void paquetes() {
        if ((trama[1] & 0x3F) == 63) return;      // de relleno
        int c = (trama[2] & 0xFF) << 16 | (trama[3] & 0xFF) << 8 | trama[4] & 0xFF, ini = (trama[8] & 7) << 8 | trama[9] & 0xFF;
        boolean sigue = c == (cuenta + 1 & 0xFFFFFF) && nPend > 0;
        cuenta = c;
        if (sigue && ini != 0x7FF) {      // el principio del siguiente tiene que caer donde acaba el que se estaba juntando
            int falta = nPend < 6 ? -1 : largo(0) - nPend;
            if (falta >= 0 && falta != ini) sigue = false;
        }
        if (!sigue) {
            nPend = 0;
            if (ini > 881) return;
            System.arraycopy(trama, 10 + ini, pend, 0, nPend = 882 - ini);
        } else { System.arraycopy(trama, 10, pend, nPend, 882); nPend += 882; }
        int p = 0;
        while (nPend - p >= 6 && nPend - p >= largo(p)) { paquete(p, largo(p)); p += largo(p); }
        System.arraycopy(pend, p, pend, 0, nPend -= p);
        if (nPend > 1 << 16) nPend = 0;
    }
    private int largo(int p) { return 7 + ((pend[p + 4] & 0xFF) << 8 | pend[p + 5] & 0xFF); }
    private void paquete(int p, int n) {
        int ap = (pend[p] & 7) << 8 | pend[p + 1] & 0xFF, sec = (pend[p + 2] & 0x3F) << 8 | pend[p + 3] & 0xFF;
        if (ap < 64 || ap > 69 || n < 22) return;
        int dia = (pend[p + 6] & 0xFF) << 8 | pend[p + 7] & 0xFF, sitio = (pend[p + 14] & 0xFF) / 14, q = pend[p + 19] & 0xFF;
        long ms = (pend[p + 8] & 0xFFL) << 24 | (pend[p + 9] & 0xFF) << 16 | (pend[p + 10] & 0xFF) << 8 | pend[p + 11] & 0xFF;
        if (sitio > 13 || q == 0) return;
        byte[] puntos = Jpeg.trozo(pend, p + 20, p + n, q);
        trozos++;
        salida.trozo(ap - 63, sitio, sec, dia, ms, puntos);
    }
}
