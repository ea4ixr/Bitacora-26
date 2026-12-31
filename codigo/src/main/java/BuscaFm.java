import java.util.*;
import java.util.concurrent.*;

/**
 * 2.75: busca todas las emisoras de FM que llegan a la antena.
 * 2.76: hecho de nuevo. Antes solo salían las que llegan fuertes, y los nombres se leían de uno en uno.
 * - En cada parada se recogen 1,8 MHz de una vez. Todo lo que sobresale un poco se pasa a FM para ver si lleva el tono de 19 kHz que mandan las
 *   emisoras: así salen también las flojas, y no se cuelan los ruidos.
 * - Después se vuelve a por las que no han dicho cómo se llaman: a la vez, todas las que caben en una parada.
 * Las cuentas van en sus propios hilos: el del receptor solo guarda lo que llega.
 */
final class BuscaFm {
    private static final long DE = 87_500_000, A = 108_000_000, PASO = 1_700_000, LADO = 850_000, RAYA = 100_000;
    private static final int FS = 2 * ReceptorRtl.CAPTURA, N = 2048, LOTE = 8 * 36_864, LOTES = 10, CABEN = 12;      // cada lote, 128 ms
    /** Lo que se espera como mucho a los nombres de una parada, en segundos. */
    private static final double ESPERA = 20;
    /** «nombre»: «» = no se sabe; «pi»: su número, 0 = no se sabe. */
    record Emisora(long hz, double db, int pi, String nombre) { }

    // ---- las grandes cadenas de España: su número es el mismo en todas partes, y se lee mucho antes que el nombre
    private static final Map<Integer, String> CADENAS = Map.ofEntries(Map.entry(0xE211, "RNE 1"), Map.entry(0xE212, "RADIO CLÁSICA"), Map.entry(0xE213, "RADIO 3"), Map.entry(0xE239, "CADENA SER"), Map.entry(0xE237, "CADENA DIAL"),
            Map.entry(0xE235, "LOS40"), Map.entry(0xE230, "LOS40 CLASSIC"), Map.entry(0xE2CA, "COPE"), Map.entry(0xE2CE, "CADENA 100"), Map.entry(0xE2EE, "ONDA CERO"), Map.entry(0xE2ED, "EUROPA FM"), Map.entry(0xE2DA, "MELODÍA FM"),
            Map.entry(0xE2EC, "KISS FM"), Map.entry(0xE2F1, "HIT FM"), Map.entry(0xE287, "ESRADIO"), Map.entry(0xE1CC, "RADIO MARÍA"));
    /** Otros países también usan los que empiezan por E: solo vale estando en España. */
    static volatile boolean enEspana = true;
    static String cadena(int pi) { return !enEspana || pi == 0 ? "" : (pi & 0xF0FF) == 0xE015 ? "RADIO 5" : CADENAS.getOrDefault(pi, ""); }

    // ---- lo que se va recogiendo
    private static final class Lote { final float[] i = new float[LOTE], q = new float[LOTE]; int vez, orden, huecos; long centro; boolean ultimo; }
    private final BlockingQueue<Lote> cola = new ArrayBlockingQueue<>(CABEN);
    private final Queue<Lote> libres = new ConcurrentLinkedQueue<>();
    private Lote ahora;
    private int lleno = 0, orden = 0, huecos = 0;
    volatile long parada = DE + LADO;
    volatile boolean acabada = false, pasar = false;
    private volatile boolean quieto = false, nombres = false, fuera = false;
    private volatile int vez = 0, valeDesde = 0, faltan = 0, cambios = 0;
    private volatile long mirado = DE - RAYA;
    private final TreeMap<Long, Dato> datos = new TreeMap<>();
    private static final class Dato { final long hz; double db; int pi; String ps = ""; Dato(long hz, double db) { this.hz = hz; this.db = db; } }

    BuscaFm() {
        Thread h = new Thread(this::trabajar, "BuscaFm");
        h.setDaemon(true);
        h.start();
    }
    void parar() { fuera = true; acabada = true; }
    /** Ya se le ha dicho al receptor que vaya a la parada nueva. */
    void seguir() { pasar = false; }
    /** Sube cada vez que hay algo nuevo. */
    int cambios() { return cambios; }
    /** Hasta dónde se ha mirado ya. */
    long mirado() { return mirado; }
    String estado() {
        int n;
        synchronized (datos) { n = datos.size(); }
        String s = n == 1 ? "1 emisora" : n + " emisoras";
        return nombres ? s + " · leyendo los nombres que faltan: " + faltan : "Mirando toda la FM: " + Math.min(100, Math.max(0, 100 * (parada - LADO - DE) / (A - DE))) + " %" + (n == 0 ? "" : " · " + s);
    }
    /** Las que hay, de menos a más frecuencia. */
    List<Emisora> emisoras() {
        List<Emisora> l = new ArrayList<>();
        synchronized (datos) { for (Dato d : datos.values()) l.add(new Emisora(d.hz, d.db, d.pi, comoSeLlama(d))); }
        return l;
    }
    /** Si es de una cadena, el de la cadena; si no, el que manda ella; o el de otra con su mismo número. */
    private String comoSeLlama(Dato d) {
        String n = cadena(d.pi);
        if (!n.isEmpty()) return n;
        if (!d.ps.isEmpty() || d.pi == 0) return d.ps;
        for (Dato x : datos.values()) if (x.pi == d.pi && !x.ps.isEmpty()) return x.ps;
        return "";
    }

    /** En el hilo del receptor, con la señal ancha. «alDia»: lo que llega es ya de esta parada. */
    void mirar(float[] i, float[] q, int desde, int n, int fs, double corrido, boolean alDia) {
        if (acabada || pasar || quieto || !alDia || fs != FS || Math.abs(corrido) > 1) { lleno = 0; falta = 0; return; }
        for (; falta > 0 && !pasar && !quieto; falta -= LOTE) meter(null, null, 0, (int) Math.min(falta, LOTE));
        falta = 0;
        meter(i, q, desde, n);
    }
    /** Lo mismo, si el ordenador no ha dado abasto y faltan «n» muestras: van en blanco, para no perder la cuenta de los bits. */
    void hueco(long n) { falta += Math.min(n, 10L * LOTE); }
    private long falta = 0;
    /** «i» a null: en blanco. */
    private void meter(float[] i, float[] q, int desde, int n) {
        for (int va = 0; va < n && !pasar && !quieto; ) {
            if (lleno == 0) {
                if (ahora == null) { ahora = libres.poll(); if (ahora == null) ahora = new Lote(); }
                if (ahora.vez != vez || orden == 0) { orden = 0; huecos = 0; }
                ahora.vez = vez;
                ahora.centro = parada;
            }
            int k = Math.min(n - va, LOTE - lleno);
            if (i == null) { Arrays.fill(ahora.i, lleno, lleno + k, 0); Arrays.fill(ahora.q, lleno, lleno + k, 0); }
            else { System.arraycopy(i, desde + va, ahora.i, lleno, k); System.arraycopy(q, desde + va, ahora.q, lleno, k); }
            va += k;
            lleno += k;
            if (lleno < LOTE) return;
            lleno = 0;
            ahora.orden = orden++;
            ahora.huecos = huecos;
            ahora.ultimo = !nombres && orden >= LOTES;
            boolean cabe;
            try { cabe = ahora.ultimo ? cola.offer(ahora, 5, TimeUnit.SECONDS) : cola.offer(ahora); } catch (InterruptedException e) { return; }
            if (cabe) { huecos = 0; boolean u = ahora.ultimo; ahora = null; if (!u) continue; } else { huecos++; if (orden < LOTES || nombres) continue; }      // las cuentas no dan abasto: se salta un lote, sabiendo cuánto falta
            orden = 0;
            if (parada + LADO >= A) { quieto = true; return; }      // la última: a esperar las cuentas
            parada += PASO;
            vez++;
            pasar = true;
            return;
        }
    }

    // ------------------------------------------------------------------ las cuentas
    private void trabajar() {
        int hilos = Math.max(1, Math.min(6, Runtime.getRuntime().availableProcessors() - 1));
        ExecutorService gente = Executors.newFixedThreadPool(hilos, r -> { Thread t = new Thread(r, "BuscaFm"); t.setDaemon(true); t.setPriority(Thread.NORM_PRIORITY - 1); return t; });
        List<Canal> canales = List.of();
        Deque<Long> centros = new ArrayDeque<>();
        int de = -1;
        try {
            while (!fuera) {
                Lote l = cola.poll(200, TimeUnit.MILLISECONDS);
                if (l == null) continue;
                if (l.vez >= valeDesde) {
                    if (l.vez != de) { de = l.vez; canales = nombres ? sinNombre(l.centro) : candidatas(l); }
                    List<Callable<Void>> t = new ArrayList<>();
                    for (Canal c : canales) t.add(() -> { c.lote(l); return null; });
                    for (Future<Void> f : gente.invokeAll(t)) f.get();
                    if (nombres) {
                        leer(canales);
                        if (bastante(canales, (l.orden + 1) * (double) LOTE / FS)) otraParada(centros);
                    } else if (l.ultimo) {
                        apuntar(canales, l.centro);
                        if (l.centro + LADO >= A) { planear(centros); nombres = true; otraParada(centros); }
                    }
                }
                libres.offer(l);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            System.err.println("[Radio] buscando en la FM: " + e);
        } finally {
            acabada = true;
            gente.shutdownNow();
        }
    }
    private void otraParada(Deque<Long> centros) {
        Long c = centros.poll();
        if (c == null) { fuera = true; return; }
        parada = c;
        valeDesde = ++vez;
        quieto = false;
        pasar = true;
    }
    /** Las paradas para los nombres: en cada una, todas las que quepan. */
    private void planear(Deque<Long> centros) {
        List<Long> f = new ArrayList<>();
        synchronized (datos) { for (Dato d : datos.values()) if (comoSeLlama(d).isEmpty()) f.add(d.hz); }
        faltan = f.size();
        for (int k = 0, j; k < f.size(); k = j) {
            for (j = k + 1; j < f.size() && f.get(j) - f.get(k) <= 1_800_000; ) j++;
            centros.add((f.get(k) + f.get(j - 1)) / 2 / RAYA * RAYA);
        }
    }

    /** Todo lo que sobresale de lo que tiene a los lados. */
    private List<Canal> candidatas(Lote l) {
        double[] re = new double[N], im = new double[N], s = new double[N];
        for (int b = 0; b + N <= LOTE; b += 2 * N) {
            for (int k = 0; k < N; k++) { double v = 0.5 - 0.5 * Math.cos(2 * Math.PI * k / (N - 1)); re[k] = l.i[b + k] * v; im[k] = l.q[b + k] * v; }
            LibroGuardiaUI.LectorRtlTcp.fft(re, im);
            for (int k = 0; k < N; k++) s[k] += re[k] * re[k] + im[k] * im[k];
        }
        double[] o = s.clone();
        Arrays.sort(o);
        double ruido = o[N / 10] + 1e-30, hz = FS / (double) N;
        int ancho = (int) (60_000 / hz), n = (int) (LADO / RAYA) + 2;
        long c0 = Math.round(l.centro / (double) RAYA) * RAYA;
        double[] db = new double[2 * n + 1];
        for (int r = -n; r <= n; r++) {
            int c = (int) Math.round((c0 + r * RAYA - l.centro) / hz);
            double p = 0;
            for (int k = c - ancho; k <= c + ancho; k++) p += s[(k % N + N) % N];
            db[r + n] = 10 * Math.log10(p / ((2 * ancho + 1) * ruido));
        }
        List<Canal> t = new ArrayList<>();
        for (int r = 1; r < 2 * n; r++) {
            long f = c0 + (r - n) * RAYA;
            if (db[r] > 3.5 && db[r] >= db[r - 1] && db[r] > db[r + 1] && f >= DE && f <= A && Math.abs(f - l.centro) <= LADO) t.add(new Canal(f, f - l.centro, db[r]));
        }
        t.sort(Comparator.comparingDouble(c -> -c.db));
        return t.size() > 12 ? new ArrayList<>(t.subList(0, 12)) : t;
    }
    private List<Canal> sinNombre(long centro) {
        List<Canal> t = new ArrayList<>();
        synchronized (datos) { for (Dato d : datos.values()) if (comoSeLlama(d).isEmpty() && Math.abs(d.hz - centro) <= 950_000) t.add(new Canal(d.hz, d.hz - centro, d.db)); }
        return t;
    }

    /** Son emisoras las que llevan el tono de 19 kHz; sin él (en mono), solo si llegan bien. */
    private void apuntar(List<Canal> canales, long centro) {
        List<Canal> si = new ArrayList<>();
        for (Canal c : canales) {
            c.rds.repasar();
            boolean suya = c.rds.piloto() > 0.3 || c.rds.pi() != 0, sombra = false;
            for (Canal x : canales) if (x != c && Math.abs(x.hz - c.hz) <= 300_000) sombra |= x.db > c.db + (c.rds.pi() != 0 ? 99 : suya ? 25 : 6);      // el borde de una muy fuerte
            if (!sombra && (suya || c.db > 12)) si.add(c);
        }
        synchronized (datos) {
            for (Canal c : si) {
                Dato d = datos.computeIfAbsent(c.hz, k -> new Dato(k, c.db));
                d.db = Math.max(d.db, c.db);
                if (c.rds.pi() != 0) d.pi = c.rds.pi();
                if (!c.rds.nombre().isEmpty()) d.ps = c.rds.nombre();
            }
            // la misma en dos canales seguidos, por caer entre dos paradas: queda la que más sobresale
            for (Dato d : List.copyOf(datos.values())) { Dato v = datos.get(d.hz + RAYA); if (v != null) datos.remove(d.db >= v.db ? v.hz : d.hz); }
        }
        mirado = centro + LADO;
        cambios++;
    }
    private void leer(List<Canal> canales) {
        boolean algo = false;
        synchronized (datos) {
            for (Canal c : canales) {
                Dato d = datos.get(c.hz);
                if (d == null) continue;
                if (c.rds.pi() != 0 && c.rds.pi() != d.pi) { d.pi = c.rds.pi(); algo = true; }
                if (!c.rds.nombre().isEmpty() && !c.rds.nombre().equals(d.ps)) { d.ps = c.rds.nombre(); algo = true; }
            }
            if (algo) { int n = 0; for (Dato d : datos.values()) if (comoSeLlama(d).isEmpty()) n++; faltan = n; }
        }
        if (algo) cambios++;
    }
    /** Ya están todos, o los que faltan no van a llegar. */
    private boolean bastante(List<Canal> canales, double segundos) {
        boolean todas = true, alguna = false;
        synchronized (datos) {
            for (Canal c : canales) {
                Dato d = datos.get(c.hz);
                if (d == null || !comoSeLlama(d).isEmpty()) continue;
                todas = false;
                alguna |= c.rds.calidad() > -7;      // con menos, el nombre tardaría minutos
            }
        }
        return todas || segundos >= ESPERA || segundos > 5 && !alguna;
    }

    /** Una emisora de la parada, pasada a FM por su cuenta, sin mover el RTL-SDR. */
    private static final class Canal {
        private static final int D = FS / ReceptorRtl.FS, T = 8 * D, VUELTA = FS / 2000, TROZO = 4608;      // todo va de 50 en 50 kHz: el giro se repite cada VUELTA muestras
        private static final float[] H = ReceptorRtl.pasoBajo(T, 110_000.0 / FS);
        final long hz;
        final double db;
        final Rds rds = new Rds();
        private final float[] c = new float[VUELTA], s = new float[VUELTA], xi = new float[T + LOTE], xq = new float[T + LOTE], x = new float[LOTE / D];
        private float pi = 0, pq = 0;
        Canal(long hz, long lejos, double db) {
            this.hz = hz;
            this.db = db;
            for (int k = 0; k < VUELTA; k++) { double w = -2 * Math.PI * ((double) lejos * k / FS % 1); c[k] = (float) Math.cos(w); s[k] = (float) Math.sin(w); }
        }
        void lote(Lote l) {
            for (int h = 0; h < Math.min(l.huecos, 40); h++) { Arrays.fill(x, 0); pasar(); }
            for (int b = 0; b < LOTE; b += VUELTA)
                for (int k = 0; k < VUELTA; k++) { xi[T + b + k] = l.i[b + k] * c[k] - l.q[b + k] * s[k]; xq[T + b + k] = l.i[b + k] * s[k] + l.q[b + k] * c[k]; }
            for (int m = 0; m < x.length; m++) {
                float a = 0, q = 0;
                int p = m * D + 1;
                for (int k = 0; k < T; k++) { a += H[k] * xi[p + k]; q += H[k] * xq[p + k]; }
                x[m] = (float) (Math.atan2(q * pi - a * pq, a * pi + q * pq) * ReceptorRtl.FS / (2 * Math.PI * 75_000));
                pi = a;
                pq = q;
            }
            System.arraycopy(xi, LOTE, xi, 0, T);
            System.arraycopy(xq, LOTE, xq, 0, T);
            pasar();
        }
        private void pasar() { for (int m = 0; m < x.length; m += TROZO) rds.mpx(x, m, TROZO); }
    }
}
