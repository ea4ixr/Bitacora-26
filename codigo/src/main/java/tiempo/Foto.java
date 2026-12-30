package tiempo;

import java.awt.image.BufferedImage;
import java.util.*;

/**
 * 2.69: monta la foto de un pase con los trozos que van llegando, cada uno en su sitio aunque falten otros.
 * El satélite barre el suelo de lado a lado: 1568 puntos en cada línea, y 6 líneas y media por segundo. Va mandando tres de sus seis canales:
 * 1 y 2 (lo que se ve de día), 3 (nieve y hielo) y 4, 5 y 6 (el calor: también de noche).
 */
public final class Foto {
    public static final int PUNTOS = 1568;
    /** El suelo que barre, en km, la altura a la que va y lo que avanza en cada línea. */
    private static final double SUELO = 2800, ALTURA = 830, TIERRA = 6371, LINEA = 1.013;
    /** El ancho de la foto enderezada: a los lados, cada punto del satélite coge mucho más suelo que en el centro. */
    public static final int ANCHO = (int) Math.round(SUELO / LINEA);
    private static final int CICLO = 43;      // paquetes por cada 8 líneas: 14 de cada uno de los tres canales y 1 de datos

    private record Trozo(int canal, int sitio, int cuenta, byte[] puntos) { }
    private final List<Trozo> primeros = new ArrayList<>();
    /** De cada canal, sus tiras de 8 líneas; null = no ha llegado. */
    private final TreeMap<Integer, ArrayList<byte[]>> canales = new TreeMap<>();
    private boolean colocando = false;
    private int primero, ultima = -1;
    private long vuelta = -1;
    private final Map<Integer, Integer> orden = new HashMap<>();

    /** Desde el lector. */
    public synchronized void trozo(int canal, int sitio, int cuenta, byte[] puntos) {
        if (colocando) { colocar(new Trozo(canal, sitio, cuenta, puntos)); return; }
        primeros.add(new Trozo(canal, sitio, cuenta, puntos));
        if (primeros.size() < 3 * CICLO) return;
        // con unos cuantos ya se sabe qué canales manda, y en qué orden van dentro de cada ciclo
        TreeSet<Integer> c = new TreeSet<>();
        for (Trozo t : primeros) c.add(t.canal());
        for (int x : c) orden.put(x, orden.size());
        colocando = true;
        for (Trozo t : primeros) colocar(t);
        primeros.clear();
    }
    private void colocar(Trozo t) {
        Integer o = orden.get(t.canal());
        if (o == null) return;      // ha cambiado de canales a mitad del pase: los nuevos no se saben colocar
        int base = t.cuenta() - t.sitio() - 14 * o;      // el número del primer paquete de su ciclo
        if (vuelta < 0) { vuelta = base; primero = base; }
        long d = Math.floorMod(base - vuelta + 8192, 16384) - 8192;      // la cuenta da la vuelta en 16384
        vuelta += d;
        long fila = Math.round((vuelta - primero) / (double) CICLO);
        if (fila < 0 || fila > 900) return;      // más de un cuarto de hora: no puede ser
        ArrayList<byte[]> l = canales.computeIfAbsent(t.canal(), k -> new ArrayList<>());
        while (l.size() <= fila) l.add(null);
        byte[] f = l.get((int) fila);
        if (f == null) l.set((int) fila, f = new byte[PUNTOS * 8]);
        for (int y = 0; y < 8; y++) for (int x = 0; x < 112; x++) { byte v = t.puntos()[y * 112 + x]; f[y * PUNTOS + t.sitio() * 112 + x] = v == 0 ? 1 : v; }      // el 0 es que no ha llegado
        ultima = Math.max(ultima, (int) fila);
    }

    public synchronized int lineas() { return (ultima + 1) * 8; }
    public synchronized List<Integer> canales() { return new ArrayList<>(canales.keySet()); }
    /** De cada cien tiras, cuántas han llegado (enteras o casi). */
    public synchronized int completa() {
        if (ultima < 0) return 0;
        int hay = 0, todas = 0;
        for (ArrayList<byte[]> l : canales.values()) { todas += ultima + 1; for (byte[] f : l) if (f != null) hay++; }
        return 100 * hay / Math.max(1, todas);
    }

    /** Lo que se puede ver con los canales que han llegado, y lo que mejor queda, lo primero. */
    public synchronized List<String> vistas() {
        List<String> v = new ArrayList<>();
        boolean dia = canales.containsKey(1) && canales.containsKey(2), calor = canales.containsKey(4) || canales.containsKey(5) || canales.containsKey(6);
        if (dia) v.add(COLOR);
        if (dia && canales.containsKey(3)) v.add(NIEVE);
        if (calor) v.add(CALOR);
        if (dia && calor && oscura()) Collections.swap(v, 0, v.indexOf(CALOR));
        for (int c : canales.keySet()) v.add("Canal " + c);
        return v;
    }
    public static final String COLOR = "Color", NIEVE = "Color con nieve", CALOR = "Infrarrojo";
    /** De noche: en lo que se ve no hay casi nada. */
    private boolean oscura() { int[] m = margen(2); return m[1] < 45; }

    private int[] receta(String v) {
        if (v.equals(COLOR)) return new int[]{2, 2, 1};
        if (v.equals(NIEVE)) return new int[]{3, 2, 1};
        int c = v.equals(CALOR) ? canales.containsKey(5) ? 5 : canales.containsKey(6) ? 6 : 4 : Integer.parseInt(v.substring(6));
        return new int[]{c, c, c};
    }
    /** Lo más oscuro y lo más claro que hay de verdad, sin contar cuatro puntos sueltos: entre eso se reparten los tonos. */
    private int[] margen(int canal) {
        int[] h = new int[256];
        int n = 0;
        ArrayList<byte[]> l = canales.get(canal);
        if (l != null) for (byte[] f : l) if (f != null) for (int i = 3; i < f.length; i += 29) { int v = f[i] & 0xFF; if (v > 0) { h[v]++; n++; } }
        if (n < 50) return new int[]{0, 255};
        int a = 0, b = 255;
        for (int s = 0; a < 255 && (s += h[a]) < n / 200; ) a++;
        for (int s = 0; b > 0 && (s += h[b]) < n / 200; ) b--;
        return b - a < 12 ? new int[]{Math.max(0, a - 6), Math.min(255, b + 6)} : new int[]{a, b};
    }

    /** La foto, enderezada, con ese ancho. «girar»: el satélite iba hacia el norte y la foto llega cabeza abajo. */
    public synchronized BufferedImage imagen(String vista, int ancho, boolean girar) {
        int lin = lineas();
        if (lin == 0 || !vistas().contains(vista)) return null;
        double escala = ANCHO / (double) ancho;
        int alto = Math.max(1, (int) (lin / escala));
        BufferedImage im = new BufferedImage(ancho, alto, BufferedImage.TYPE_INT_RGB);
        int[] px = ((java.awt.image.DataBufferInt) im.getRaster().getDataBuffer()).getData(), r = receta(vista);
        boolean calor = vista.equals(CALOR);
        // de qué puntos del satélite sale cada punto de la foto
        int[] de = new int[ancho + 1];
        double tope = angulo(SUELO / 2);
        for (int x = 0; x <= ancho; x++) {
            double s = (x / (double) ancho - 0.5) * SUELO;
            de[x] = (int) Math.round((Math.signum(s) * angulo(Math.abs(s)) / tope + 1) / 2 * PUNTOS);
        }
        int[][] tono = new int[3][256];
        for (int k = 0; k < 3; k++) {
            int[] m = margen(r[k]);
            for (int v = 1; v < 256; v++) { int t = Math.max(0, Math.min(255, 255 * (v - m[0]) / (m[1] - m[0]))); tono[k][v] = calor ? 255 - t : t; }      // en el infrarrojo, lo frío (las nubes) en blanco
            tono[k][0] = 0;
        }
        List<ArrayList<byte[]>> l = new ArrayList<>();
        for (int c : r) l.add(canales.get(c));
        boolean gris = r[0] == r[1] && r[1] == r[2];
        for (int y = 0; y < alto; y++) {
            int y0 = (int) (y * escala), y1 = Math.max(y0 + 1, Math.min(lin, (int) ((y + 1) * escala)));
            for (int x = 0; x < ancho; x++) {
                int c = 0;
                for (int k = 0; k < (gris ? 1 : 3); k++) {
                    int suma = 0, n = 0;
                    int x1 = Math.max(de[x] + 1, de[x + 1]);
                    for (int j = y0; j < y1; j++) {
                        ArrayList<byte[]> t = l.get(k);
                        byte[] f = t == null || j >> 3 >= t.size() ? null : t.get(j >> 3);
                        if (f == null) continue;
                        for (int i = de[x]; i < x1 && i < PUNTOS; i++) { int v = f[(j & 7) * PUNTOS + i] & 0xFF; if (v > 0) { suma += v; n++; } }
                    }
                    int v = n == 0 ? 0 : tono[k][suma / n];
                    c = c << 8 | v;
                }
                if (gris) c = c << 16 | c << 8 | c;
                px[girar ? px.length - 1 - (y * ancho + x) : y * ancho + x] = c;
            }
        }
        return im;
    }
    /** Hacia dónde mira el satélite para ver el suelo que está a esa distancia de su vertical. */
    private static double angulo(double km) { double g = km / TIERRA; return Math.atan2(TIERRA * Math.sin(g), TIERRA + ALTURA - TIERRA * Math.cos(g)); }
}
