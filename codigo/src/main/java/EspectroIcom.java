/**
 * 2.24: cascada con el espectro de la propia emisora Icom (IC-7300, IC-705, IC-9700, IC-7610…), por el CAT directo.
 *
 * La emisora manda su pantalla de espectro con la orden CI-V 27 00, partida en varias tramas:
 *   FE FE E0 dir 27 00 | principal(00) · nº de trama (BCD) · total de tramas (BCD) · …datos… | FD
 * La 1.ª trama lleva el modo (00 centrado, 01 fijo, 02/03 scroll), dos frecuencias de 5 bytes en BCD
 * (centrado: centro y medio ancho; fijo: borde de abajo y de arriba) y si está fuera de rango.
 * Las demás llevan los puntos del espectro (0 a 160 en la IC-7300). Por LAN todo va en una sola trama.
 * Para que la mande hay que encenderla con 27 10 01 (espectro encendido) y 27 11 01 (sacar los datos).
 */
final class EspectroIcom {
    private EspectroIcom() { }

    /** Un espectro completo: de «desde» a «hasta» Hz, con sus puntos (0 = abajo). */
    static final class Espectro {
        final long desde, hasta;
        final int[] valores;
        final boolean fueraDeRango;
        final boolean centrado;   // 2.25: modo CENTER de la emisora (el SPAN solo vale en ese modo)
        Espectro(long desde, long hasta, int[] valores, boolean fuera, boolean centrado) {
            this.desde = desde; this.hasta = hasta; this.valores = valores; this.fueraDeRango = fuera; this.centrado = centrado;
        }
    }

    /** A quién se le pasa cada espectro completo (la cascada). null = nadie lo quiere. */
    static volatile java.util.function.Consumer<Espectro> oyente = null;
    /** Cuándo llegó la última trama de espectro (para saber si la emisora lo está mandando). */
    static volatile long ultimaTramaMs = 0;
    static volatile int tramasRecibidas = 0;

    private static long desde, hasta;
    private static boolean centrado, fuera;
    private static int esperada = 0, total = 0;
    private static int secuencia = 0;          // 2.27: MAIN (0) o SUB (1) de la serie de tramas que se está juntando
    private static long ultimoMainMs = 0;
    private static final java.io.ByteArrayOutputStream puntos = new java.io.ByteArrayOutputStream();

    private static int bcd(int b) { return ((b >> 4) & 0x0F) * 10 + (b & 0x0F); }

    /** 5 bytes BCD, el de las unidades primero (como las frecuencias de Icom). */
    private static long frecuencia(byte[] t, int i) {
        long f = 0, mult = 1;
        for (int k = 0; k < 5; k++) {
            int b = t[i + k] & 0xFF;
            f += (b & 0x0F) * mult; mult *= 10;
            f += ((b >> 4) & 0x0F) * mult; mult *= 10;
        }
        return f;
    }

    /** Una trama CI-V completa (FE FE a de 27 00 … FD) que manda la emisora. */
    static synchronized void trama(byte[] t) {
        ultimaTramaMs = System.currentTimeMillis();
        tramasRecibidas++;
        // FE FE a de 27 00 | [6] principal/secundario · [7] nº · [8] total …  FD
        if (t.length < 10) return;
        int n = bcd(t[7] & 0xFF), tot = bcd(t[8] & 0xFF);
        int fin = t.length - 1;   // sin el FD
        int i = 9;
        // 2.27: las de dos receptores (IC-7610, IC-9700, IC-7851, IC-7760) pueden mandar el espectro MAIN (00) y el SUB (01).
        // Se junta solo el de una (el MAIN si llega; el SUB solo si no llega el MAIN), para no mezclar trozos de las dos.
        int cual = t[6] & 0xFF;
        long ahoraMs = ultimaTramaMs;
        if (cual == 0) ultimoMainMs = ahoraMs;
        else if (ahoraMs - ultimoMainMs < 2000) return;
        if (n == 1) secuencia = cual;
        else if (cual != secuencia) return;
        if (n == 1) {
            if (fin - i < 12) { esperada = 0; return; }
            int modo = t[i] & 0xFF;
            long f1 = frecuencia(t, i + 1), f2 = frecuencia(t, i + 6);
            fuera = (t[i + 11] & 0xFF) != 0;
            centrado = modo == 0x00 || modo == 0x02;
            if (centrado) { desde = f1 - f2; hasta = f1 + f2; } else { desde = f1; hasta = f2; }
            i += 12;
            puntos.reset();
            total = tot;
            esperada = 2;
        } else {
            if (n != esperada || tot != total) { esperada = 0; return; }   // se ha perdido alguna: se espera a la siguiente
            esperada++;
        }
        if (i < fin) puntos.write(t, i, fin - i);
        if (n == total) {
            esperada = 0;
            byte[] p = puntos.toByteArray();
            int[] v = new int[p.length];
            for (int k = 0; k < p.length; k++) v[k] = p[k] & 0xFF;
            java.util.function.Consumer<Espectro> o = oyente;
            if (o != null && hasta > desde && (v.length > 0 || fuera)) {
                try { o.accept(new Espectro(desde, hasta, v, fuera, centrado)); } catch (Throwable ex) { System.err.println("[Espectro Icom] " + ex); }
            }
        }
    }

    private static byte[] civ(int dir, int... datos) {
        byte[] t = new byte[datos.length + 5];
        t[0] = (byte) 0xFE; t[1] = (byte) 0xFE; t[2] = (byte) dir; t[3] = (byte) 0xE0;
        for (int k = 0; k < datos.length; k++) t[4 + k] = (byte) datos[k];
        t[t.length - 1] = (byte) 0xFD;
        return t;
    }

    /** Tramas para que la emisora encienda su espectro y lo mande por el cable. */
    static byte[][] encender(int dir) { return new byte[][]{civ(dir, 0x27, 0x10, 0x01), civ(dir, 0x27, 0x11, 0x01)}; }

    /** 2.25: los SPAN (medio ancho, en Hz) que tienen las Icom con pantalla de espectro. */
    static final long[] SPANS = {2500, 5000, 10000, 25000, 50000, 100000, 250000, 500000};

    /** 2.25: el SPAN más pequeño que llena un medio ancho de la cascada. */
    static long spanPara(double medioAnchoHz) {
        for (long sp : SPANS) if (sp >= medioAnchoHz - 1) return sp;
        return SPANS[SPANS.length - 1];
    }

    /** 2.25: trama para poner el SPAN (27 15: principal + 5 bytes BCD, las unidades primero). */
    static byte[] span(int dir, long hz) {
        int[] d = new int[8];
        d[0] = 0x27; d[1] = 0x15; d[2] = 0x00;
        long f = hz;
        for (int k = 0; k < 5; k++) { int u = (int) (f % 10); f /= 10; int dd = (int) (f % 10); f /= 10; d[3 + k] = (dd << 4) | u; }
        return civ(dir, d);
    }

    /** Trama para que deje de mandarlo (el espectro de su pantalla sigue). */
    static byte[] apagar(int dir) { return civ(dir, 0x27, 0x11, 0x00); }
}
