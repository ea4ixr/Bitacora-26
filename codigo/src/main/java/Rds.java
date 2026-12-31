import java.util.Arrays;

/**
 * 2.75: el nombre y el texto que mandan las emisoras de radio de FM (RDS), sacados de la señal que recibe el RTL-SDR.
 * - Van en una portadora de 57 kHz que no se oye, a 1187,5 bits por segundo, en grupos de cuatro bloques de 26 bits, cada uno con su comprobación.
 * - Cada bit va dicho como «cambia» o «no cambia» respecto al anterior, así que basta con comparar cada uno con el de antes: no hace falta
 *   saber la fase exacta de la portadora.
 */
final class Rds {
    private static final int FS = ReceptorRtl.FS, D = 24, T = 480, PERIODO = 96;      // 57 kHz son 19 vueltas cada 96 muestras; queda a 12.000 por segundo
    private static final double POR_BIT = FS / (double) D / 1187.5;
    private static final int[] OFFSET = {0x0FC, 0x198, 0x168, 0x350, 0x1B4};      // A, B, C, C', D
    private static final float[] H = ReceptorRtl.pasoBajo(T, 3_200.0 / FS), COS = new float[PERIODO], SEN = new float[PERIODO], PULSO = pulso();
    private static final int[] ARREGLO = new int[1024];
    static {
        for (int k = 0; k < PERIODO; k++) { COS[k] = (float) Math.cos(2 * Math.PI * 19 * k / PERIODO); SEN[k] = (float) -Math.sin(2 * Math.PI * 19 * k / PERIODO); }
        for (int b = 0; b < 26; b++) { ARREGLO[sindrome(1 << b)] = 1 << b; if (b < 25) ARREGLO[sindrome(3 << b)] = 3 << b; }      // un bit mal, o dos seguidos
    }

    private final float[] mi = new float[T + 40_000], mq = new float[T + 40_000];
    private int fase = 0, hay = 0, sobra = 0;
    // a 12 kHz
    private final float[] ci = new float[PULSO.length], cq = new float[PULSO.length];
    private int pc = 0;
    private float ai = 0, aq = 0;      // lo que salía en la muestra anterior
    private double reloj = 0, punto = 0, nuevoPunto = -1;
    private final double[] energia = new double[20];
    private int cuenta = 0;
    private float ui = 0, uq = 0;      // el bit anterior
    // los bits
    private int bits = 0, faltan = 0, bloque = 0, malos = 0, buenos = 0;
    private long nBit = 0;
    private boolean junto = false;
    private final long[] vistoEn = {-1, -1, -1, -1, -1};
    private final int[] grupo = new int[4];
    private int validos = 0;
    // lo que dice
    private volatile int pi = 0, pty = 0;
    private volatile String nombre = "", texto = "";
    private final char[] ps = new char[8], psAntes = new char[8], rt = new char[64];
    private int psTiene = 0, rtTiene = 0, rtBandera = -1;

    /** El pulso con el que se manda cada bit: sube y baja, y es el mismo filtro con el que hay que buscarlo. */
    private static float[] pulso() {
        int m = 13;
        float[] p = new float[2 * m + 1];
        double tb = 1 / 1187.5;
        for (int k = -m; k <= m; k++) {
            double t = k * D / (double) FS;
            p[k + m] = (float) (forma(t + tb / 4) - forma(t - tb / 4));
        }
        double e = 0;
        for (float v : p) e += v * v;
        for (int k = 0; k < p.length; k++) p[k] /= (float) Math.sqrt(e);
        return p;
    }
    private static double forma(double t) {
        double s = 0, tb = 1 / 1187.5, df = 2 / tb / 200;
        for (int k = -200; k <= 200; k++) { double f = k * df; s += Math.cos(Math.PI * f * tb / 4) * Math.cos(2 * Math.PI * f * t) * df; }
        return s;
    }
    /** Los 10 bits de comprobación que tocan a esos 16. */
    static int comprobacion(int datos) {
        int r = datos << 10;
        for (int b = 25; b >= 10; b--) if ((r >> b & 1) != 0) r ^= 0x5B9 << b - 10;
        return r & 0x3FF;
    }
    private static int sindrome(int b26) { return comprobacion(b26 >> 10 & 0xFFFF) ^ b26 & 0x3FF; }

    /** Lo que se llama la emisora, como lo manda ella; «» = todavía no se sabe. */
    String nombre() { return nombre; }
    /** El texto que manda (la canción, el programa…). */
    String texto() { return texto; }
    /** Su número: el mismo en todas las frecuencias por las que emite. */
    int pi() { return pi; }
    int tipo() { return pty; }
    /** Está llegando bien. */
    boolean llega() { return junto && buenos > 8; }

    /** Otra emisora: a empezar. */
    void olvidar() { quiereOlvidar = true; pi = pty = 0; nombre = texto = ""; }
    private volatile boolean quiereOlvidar = false;
    private void limpiar() {
        quiereOlvidar = false;
        Arrays.fill(energia, 0);
        cuenta = 0;
        junto = false;
        validos = malos = buenos = psTiene = rtTiene = 0;
        rtBandera = -1;
        Arrays.fill(vistoEn, -1);
        Arrays.fill(ps, ' ');
        Arrays.fill(psAntes, '\0');
        Arrays.fill(rt, ' ');
        pi = pty = 0;
        nombre = texto = "";
    }

    /** En el hilo del receptor: la señal ya pasada de FM, a 288.000 muestras por segundo. */
    void mpx(float[] x, int desde, int n) {
        if (quiereOlvidar) limpiar();
        for (int k = 0; k < n; k++) {
            mi[T + hay] = x[desde + k] * COS[fase];
            mq[T + hay++] = x[desde + k] * SEN[fase];
            if (++fase == PERIODO) fase = 0;
        }
        int m = hay / D;
        for (int k = 0; k < m; k++) {
            float a = 0, b = 0;
            int p = k * D + 1;
            for (int j = 0; j < T; j++) { a += H[j] * mi[p + j]; b += H[j] * mq[p + j]; }
            muestra(a, b);
        }
        System.arraycopy(mi, m * D, mi, 0, T + hay - m * D);
        System.arraycopy(mq, m * D, mq, 0, T + hay - m * D);
        hay -= m * D;
    }

    private void muestra(float i, float q) {
        ci[pc] = i;
        cq[pc] = q;
        if (++pc == PULSO.length) pc = 0;
        float a = 0, b = 0;
        for (int j = 0, k = pc; j < PULSO.length; j++) { a += PULSO[j] * ci[k]; b += PULSO[j] * cq[k]; if (++k == PULSO.length) k = 0; }
        // en qué momento de cada bit sale con más fuerza
        double antes = reloj;
        reloj += 1 / POR_BIT;
        int c = (int) (reloj * energia.length) % energia.length;
        energia[c] += a * a + b * b;
        double r1 = reloj;
        if (r1 >= 1) reloj -= 1;
        for (double p = punto; p < r1; p++) if (p >= antes) {      // el momento bueno cae entre la muestra anterior y esta
            float t = (float) ((p - antes) * POR_BIT);
            bit(ai + (a - ai) * t, aq + (b - aq) * t);
            if (nuevoPunto >= 0) { punto = nuevoPunto; nuevoPunto = -1; break; }      // se corrige recién cogido un bit: así no se pierde ni se repite ninguno
        }
        ai = a;
        aq = b;
        if (++cuenta < 600) return;      // cada 60 bits: 50 milésimas
        cuenta = 0;
        int mejor = 0;
        double me = 0;
        int n = energia.length;
        for (int k = 0; k < n; k++) { double e = energia[(k + n - 1) % n] + 2 * energia[k] + energia[(k + 1) % n]; if (e > me) { me = e; mejor = k; } }
        double l = energia[(mejor + n - 1) % n], m = energia[mejor], h = energia[(mejor + 1) % n], den = l - 2 * m + h, corre = den < 0 ? 0.5 * (l - h) / den : 0;
        double nuevo = ((mejor + 0.5 + Math.max(-0.5, Math.min(0.5, corre))) / n) % 1, dif = Math.IEEEremainder(nuevo - punto, 1);
        nuevoPunto = (punto + (Math.abs(dif) > 0.15 ? dif : dif * 0.3) + 1) % 1;
        for (int k = 0; k < n; k++) energia[k] *= 0.8;
    }

    private void bit(float i, float q) {
        int v = i * ui + q * uq < 0 ? 1 : 0;
        ui = i;
        uq = q;
        bits = (bits << 1 | v) & 0x3FFFFFF;
        nBit++;
        if (!junto) { buscar(); return; }
        if (--faltan > 0) return;
        faltan = 26;
        int espera = OFFSET[bloque == 3 ? 4 : bloque], s = sindrome(bits) ^ espera, dato = bits >> 10 & 0xFFFF;
        if (bloque == 2 && s != 0 && (sindrome(bits) ^ OFFSET[3]) == 0) s = 0;      // C'
        boolean bien = s == 0;
        if (!bien && ARREGLO[s] != 0 && buenos > 8) { dato = (bits ^ ARREGLO[s]) >> 10 & 0xFFFF; bien = true; malos++; }
        if (s == 0) { malos = Math.max(0, malos - 1); buenos = Math.min(40, buenos + 1); } else if (!bien) { malos += 3; buenos = Math.max(0, buenos - 1); }
        if (bloque == 0) validos = 0;
        grupo[bloque] = dato;
        if (bien) validos |= 1 << bloque;
        if (s == 0) validos |= 16 << bloque;      // sin arreglar nada
        if (++bloque == 4) { bloque = 0; if ((validos & 2) != 0) grupo(); }
        if (malos > 45) { junto = false; Arrays.fill(vistoEn, -1); }
    }
    /** Hasta que dos bloques seguidos cuadran, no se sabe dónde empieza cada uno. */
    private void buscar() {
        int s = sindrome(bits);
        for (int k = 0; k < 5; k++) {
            if (s != OFFSET[k]) continue;
            int cual = k < 3 ? k : k == 3 ? 2 : 3;
            for (int j = 0; j < 5; j++) {
                if (vistoEn[j] < 0) continue;
                int otro = j < 3 ? j : j == 3 ? 2 : 3;
                long van = nBit - vistoEn[j];
                if (van > 0 && van % 26 == 0 && van <= 26 * 8 && (otro + van / 26) % 4 == cual) {
                    junto = true;
                    bloque = (cual + 1) % 4;
                    faltan = 26;
                    malos = buenos = validos = 0;
                    return;
                }
            }
            vistoEn[k] = nBit;
        }
    }

    private void grupo() {
        int b = grupo[1], tipo = b >> 12, vb = b >> 11 & 1;
        if ((validos & 16) != 0) {
            if (pi != 0 && grupo[0] != pi && piOtro != grupo[0]) { piOtro = grupo[0]; return; }
            if (grupo[0] != pi) { int p = grupo[0]; boolean habia = pi != 0; if (habia) limpiar2(); pi = p; }
            piOtro = 0;
        }
        if ((validos & 32) != 0) pty = b >> 5 & 31;
        if (tipo == 0 && (validos & 8) != 0) {
            int k = 2 * (b & 3);
            char c1 = letra(grupo[3] >> 8), c2 = letra(grupo[3] & 255);
            boolean limpio = (validos & 128) != 0 && (validos & 32) != 0;
            boolean repite = psAntes[k] == c1 && psAntes[k + 1] == c2;
            psAntes[k] = c1;
            psAntes[k + 1] = c2;
            if (!limpio && !repite) return;
            if (ps[k] != c1 || ps[k + 1] != c2) psTiene = 0;      // ha cambiado: se espera a tenerlo entero otra vez
            ps[k] = c1;
            ps[k + 1] = c2;
            psTiene |= 1 << (b & 3);
            if (psTiene == 15) nombre = new String(ps).trim();
        } else if (tipo == 2 && (validos & 32) != 0) {
            int f = b >> 4 & 1, k = b & 15;
            if (f != rtBandera) { rtBandera = f; Arrays.fill(rt, ' '); rtTiene = 0; }
            if (vb == 0 && (validos & 64) != 0) { rt[4 * k] = letra(grupo[2] >> 8); rt[4 * k + 1] = letra(grupo[2] & 255); rtTiene |= 1 << 2 * k; }
            if (vb == 0 && (validos & 128) != 0) { rt[4 * k + 2] = letra(grupo[3] >> 8); rt[4 * k + 3] = letra(grupo[3] & 255); rtTiene |= 2 << 2 * k; }
            if (vb == 1 && (validos & 128) != 0) { rt[2 * k] = letra(grupo[3] >> 8); rt[2 * k + 1] = letra(grupo[3] & 255); rtTiene |= 1 << k; }
            // entero: hasta el final que marca la emisora, o las 64 letras
            int fin = -1;
            for (int j = 0; j < 64 && fin < 0; j++) if (rt[j] == '\r') fin = j;
            int hasta = fin < 0 ? vb == 0 ? 64 : 32 : fin, trozos = vb == 0 ? (hasta + 1) / 2 : (hasta + 1) / 2;
            boolean todo = true;
            for (int j = 0; j < trozos; j++) if ((rtTiene >> j & 1) == 0) todo = false;
            if (todo) texto = new String(rt, 0, hasta).trim().replaceAll("\\s+", " ");
        }
    }
    private int piOtro = 0;
    private void limpiar2() { psTiene = rtTiene = 0; rtBandera = -1; Arrays.fill(ps, ' '); Arrays.fill(psAntes, '\0'); nombre = texto = ""; }

    /** Las letras del RDS que no son las de siempre. */
    private static final String ALTAS = "áàéèíìóòúùÑÇŞß¡Ĳâäêëîïôöûüñçşğıĳªα©‰Ǧěňőπ€£$←↑→↓º¹²³±İńűµ¿÷°¼½¾§ÁÀÉÈÍÌÓÒÚÙŘČŠŽÐĿÂÄÊËÎÏÔÖÛÜřčšžđŀÃÅÆŒŷÝÕØÞŊŔĆŚŹŦðãåæœŵýõøþŋŕćśźŧ ";
    private static char letra(int c) {
        if (c == 13) return '\r';
        if (c < 32) return ' ';
        if (c == 0x24) return '¤';
        if (c == 0x5E) return '―';
        if (c == 0x60) return '‖';
        if (c == 0x7E) return '¯';
        if (c < 127) return (char) c;
        return c - 128 >= 0 && c - 128 < ALTAS.length() ? ALTAS.charAt(c - 128) : ' ';
    }

    /** Qué clase de emisora dice que es. */
    static String clase(int pty) {
        String[] t = {"", "Noticias", "Actualidad", "Información", "Deportes", "Educación", "Teatro", "Cultura", "Ciencia", "Variedades", "Música pop", "Música rock", "Música ligera", "Clásica ligera", "Música clásica",
                "Música", "El tiempo", "Economía", "Infantil", "Sociedad", "Religión", "Llamadas de oyentes", "Viajes", "Ocio", "Jazz", "Country", "Música del país", "Éxitos de siempre", "Folk", "Documentales", "", ""};
        return t[pty & 31];
    }
}
