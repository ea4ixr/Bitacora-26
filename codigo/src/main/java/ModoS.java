import java.util.*;

/**
 * 2.75: lo que mandan los aviones en 1090 MHz (ADS-B, Modo S): de la señal del RTL-SDR, sin tocar, a mensajes comprobados.
 * - Cada mensaje dura 64 o 120 millonésimas de segundo: cuatro pulsos de aviso y, detrás, 56 o 112 bits, cada uno con su pulso en la primera
 *   mitad (un 1) o en la segunda (un 0).
 * - A 2,4 millones de muestras por segundo cada medio bit son 1,2 muestras: se suma lo que cae en cada mitad, contando los trozos de muestra, y se
 *   prueba a empezar en cada quinto de muestra.
 * - Al final va una comprobación de 24 bits: lo que no cuadra no se usa.
 */
final class ModoS {
    static final long HZ = 1_090_000_000L;
    static final int FS = 2_400_000;
    /** «hex»: el número del avión, el mismo toda su vida. «db»: lo fuerte que llega (0 = lo más que cabe). */
    interface Oyente { void mensaje(byte[] m, int hex, double db); }

    private static final int COLA = 320;
    private static final int[] AMPLITUD = new int[65536], CRC = new int[256];
    private static final Map<Integer, Integer> UN_BIT = new HashMap<>();
    static {
        for (int i = 0; i < 256; i++) for (int q = 0; q < 256; q++) AMPLITUD[i << 8 | q] = (int) Math.round(64 * Math.hypot(i - 127.5, q - 127.5));
        for (int i = 0; i < 256; i++) { int c = i << 16; for (int k = 0; k < 8; k++) c = (c & 0x800000) != 0 ? c << 1 ^ 0xFFF409 : c << 1; CRC[i] = c & 0xFFFFFF; }
        for (int k = 5; k < 112; k++) { byte[] m = new byte[14]; m[k >> 3] = (byte) (0x80 >> (k & 7)); UN_BIT.put(sobra(m, 14), k); }
    }
    /** Lo que sobra de la comprobación: 0 = está bien. En las respuestas a los radares, el número del avión. */
    static int sobra(byte[] m, int n) {
        int c = 0;
        for (int i = 0; i < n - 3; i++) c = (c << 8 ^ CRC[(c >> 16 ^ m[i]) & 0xFF]) & 0xFFFFFF;
        return c ^ ((m[n - 3] & 0xFF) << 16 | (m[n - 2] & 0xFF) << 8 | m[n - 1] & 0xFF);
    }

    private final Oyente oyente;
    private int[] a = new int[COLA + 40_000];
    private int[] s = new int[a.length + 1];
    private int hay = 0;
    private final byte[] m = new byte[14];
    private final float[] fuerza = new float[112];
    /** Los que se han visto con la comprobación perfecta: solo de esos se aceptan mensajes arreglados o contestaciones a radares. */
    private final Map<Integer, Long> sabidos = new HashMap<>();
    private long ahora = System.currentTimeMillis();
    volatile long buenos = 0, arreglados = 0;

    ModoS(Oyente o) { oyente = o; }

    /** En el hilo del receptor: «n» bytes, I y Q. */
    void bytes(byte[] b, int n) {
        int nuevas = n / 2;
        if (hay + nuevas > a.length) { a = Arrays.copyOf(a, hay + nuevas); s = new int[a.length + 1]; }
        for (int i = 0; i < nuevas; i++) a[hay + i] = AMPLITUD[(b[2 * i] & 0xFF) << 8 | b[2 * i + 1] & 0xFF];
        hay += nuevas;
        for (int i = 0; i < hay; i++) s[i + 1] = s[i] + a[i];
        ahora = System.currentTimeMillis();
        int fin = hay - COLA, p = 0;
        while (p < fin) {
            int s5 = s[p + 5], s8 = s[p + 8], s13 = s[p + 13], alto = s5 - s[p] + s13 - s8, bajo = s8 - s5 + s[p + 19] - s13;      // donde tiene que haber pulsos y donde no
            if (9L * alto <= 15L * bajo || alto < 640) { p++; continue; }
            int van = probar(p);
            p += van > 0 ? van : 1;
        }
        if (fin > 0) { System.arraycopy(a, fin, a, 0, COLA); hay = COLA; }
    }
    /** La suma desde el principio hasta ese punto, aunque caiga dentro de una muestra. */
    private float hasta(float x) { int i = (int) x; return s[i] + a[i] * (x - i); }

    /** ¿Empieza aquí un mensaje? Devuelve las muestras que ocupa; 0 = no. */
    private int probar(int p) {
        int mejor = -1;
        float mas = 0, pulso = 0;
        for (int f = 0; f < 5; f++) {
            float t = p + 0.2f * f, x0 = hasta(t), x1 = hasta(t + 1.2f), x2 = hasta(t + 2.4f), x3 = hasta(t + 3.6f), x4 = hasta(t + 4.8f), x7 = hasta(t + 7.2f), x8 = hasta(t + 8.4f), x9 = hasta(t + 9.6f), x10 = hasta(t + 10.8f),
                    x12 = hasta(t + 12), p1 = x1 - x0, p2 = x3 - x2, p3 = x9 - x8, p4 = x12 - x10, si = p1 + p2 + p3 + p4, no = x2 - x1 + (x4 - x3) + (x8 - x7) + (x10 - x9);
            if (si < 1.35f * no || Math.min(Math.min(p1, p2), Math.min(p3, p4)) * 3.2f < no) continue;
            if (si - no > mas) { mas = si - no; mejor = f; pulso = si; }
        }
        if (mejor < 0) return 0;
        for (int d : new int[]{0, 1, -1}) {
            int l = leer(p + 0.2f * (mejor + d) + 19.2f, 20 * Math.log10(pulso / 4.8 / 64 / 180), d == 0);
            if (l > 0) return l;
        }
        return 0;
    }

    private int leer(float t, double db, boolean arregla) {
        if (t < 0) return 0;
        int df = 0;
        float x = hasta(t);
        for (int k = 0; k < 5; k++) { float y = hasta(t + 2.4f * k + 1.2f), z = hasta(t + 2.4f * (k + 1)); df = df << 1 | (y - x > z - y ? 1 : 0); x = z; }
        if (df != 17 && df != 18 && df != 11 && df != 4 && df != 5 && df != 20 && df != 21 && df != 0 && df != 16) return 0;
        int n = df >= 16 ? 112 : 56;
        Arrays.fill(m, (byte) 0);
        x = hasta(t);
        for (int k = 0; k < n; k++) {
            float y = hasta(t + 2.4f * k + 1.2f), z = hasta(t + 2.4f * (k + 1)), d = y - x - (z - y);
            if (d > 0) m[k >> 3] |= (byte) (0x80 >> (k & 7));
            fuerza[k] = Math.abs(d);
            x = z;
        }
        int bytes = n / 8, r = sobra(m, bytes), hex = (m[1] & 0xFF) << 16 | (m[2] & 0xFF) << 8 | m[3] & 0xFF;
        boolean bien = false;
        if (df == 17 || df == 18) {
            if (r == 0) { bien = hex != 0; if (bien) saber(hex); }
            else if (arregla) {      // un bit mal, si es de los que han salido más flojos y el avión ya se conoce
                Integer k = UN_BIT.get(r);
                if (k != null && flojo(k, n)) {
                    m[k >> 3] ^= (byte) (0x80 >> (k & 7));
                    hex = (m[1] & 0xFF) << 16 | (m[2] & 0xFF) << 8 | m[3] & 0xFF;
                    bien = conocido(hex);
                    if (bien) arreglados++;
                }
            }
        } else if (df == 11) {
            if (r == 0) { bien = hex != 0 && (conocido(hex) || dosVeces(hex)); if (bien) saber(hex); } else bien = r < 80 && conocido(hex);
        } else { hex = r; bien = conocido(hex); }
        if (!bien) return 0;
        buenos++;
        oyente.mensaje(Arrays.copyOf(m, bytes), hex, db);
        return 19 + (int) (n * 2.4);
    }
    /** Está entre los diez bits que han salido menos claros. */
    private boolean flojo(int k, int n) { int menos = 0; for (int j = 0; j < n; j++) if (fuerza[j] < fuerza[k]) menos++; return menos < 10; }
    private boolean conocido(int hex) { Long v = sabidos.get(hex); return v != null && ahora - v < 60_000; }
    private void saber(int hex) { sabidos.put(hex, ahora); if (sabidos.size() > 5000) sabidos.values().removeIf(v -> ahora - v > 60_000); }
    // Un mensaje corto que cuadra por casualidad: se espera a verlo dos veces
    private final Map<Integer, Long> unaVez = new HashMap<>();
    private boolean dosVeces(int hex) { Long v = unaVez.put(hex, ahora); if (unaVez.size() > 5000) unaVez.values().removeIf(t -> ahora - t > 20_000); return v != null && ahora - v < 20_000; }
}
