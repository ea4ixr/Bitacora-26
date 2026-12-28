// 2.62: las 100 memorias de la Kenwood TS-870 (Javier, 28-dic-2026: «las memorias, si se puede, también me gustaría poder guardarlas desde el PC»). La ventana, en VentanaMemorias870.
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.SwingUtilities;

/**
 * Lo que tiene guardado la TS-870 en sus memorias. Comprobado con la de Javier el 28-dic-2026:
 *  - «MR0 05;» contesta lo que recibe la memoria 5 y «MR1 05;» lo que transmite (lo mismo, si es una sola frecuencia). Una vacía contesta ceros, y «MR0» a las dos.
 *  - «MW0 05…;» la graba entera; «MW1 05…;» detrás, solo si transmite en otra. Con la frecuencia a ceros, la deja vacía. No contesta nada.
 *  - En la 99 no hay una frecuencia: son los límites por los que se mueve el VFO.
 */
final class Memorias870 {
    static final int CUANTAS = 100, LIMITES = 99;

    /** Media memoria, como va por el cable: frecuencia (11 cifras), modo, si se la salta al buscar, si lleva subtono, cuál (2 cifras) y un espacio. */
    record Mitad(long hz, char modo, boolean salta, boolean conTono, int tono) {
        static final Mitad VACIA = new Mitad(0, '0', false, false, 0);
        boolean vacia() { return hz <= 0; }
        String cable() { return String.format("%011d%c%d%d%02d ", hz, modo, salta ? 1 : 0, conTono ? 1 : 0, tono); }
    }

    record Memoria(int n, Mitad rx, Mitad tx) {
        boolean vacia() { return rx.vacia(); }
        boolean dosFrecuencias() { return n != LIMITES && !vacia() && (tx.hz != rx.hz || tx.modo != rx.modo); }
        /** Lo que se guarda en una copia: «05 00026965000…» y, si transmite en otra, lo de transmitir detrás. */
        String copia() { return String.format("%02d=%s", n, rx.cable().strip()) + (rx.equals(tx) ? "" : "/" + tx.cable().strip()); }
    }

    // ---------------- los modos y los subtonos, con sus números
    static final char[] MODOS = {'1', '2', '3', '7', '4', '5', '6', '9'};
    static String modo(char c) {
        return switch (c) { case '1' -> "LSB"; case '2' -> "USB"; case '3' -> "CW"; case '4' -> "FM"; case '5' -> "AM"; case '6' -> "RTTY"; case '7' -> "CW-R"; case '9' -> "RTTY-R"; default -> ""; };
    }
    static int codigo(char c) {
        return switch (c) {
            case '1' -> RigDirecto.PM_SSB_L; case '2' -> RigDirecto.PM_SSB_U; case '3' -> RigDirecto.PM_CW_U; case '4' -> RigDirecto.PM_FM; case '5' -> RigDirecto.PM_AM;
            case '6' -> RigDirecto.PM_DIG_L; case '7' -> RigDirecto.PM_CW_L; case '9' -> RigDirecto.PM_DIG_U; default -> 0;
        };
    }
    static char letra(int codigo) { for (char c : MODOS) if (codigo(c) == codigo) return c; return 0; }

    private static final Pattern CONTESTA = Pattern.compile("^MR([01]) (\\d\\d)(\\d{11})(\\d)([01])([01])(\\d\\d)\\s*;?$"), CABLE = Pattern.compile("^(\\d{11})(\\d)([01])([01])(\\d\\d)$");
    private static Mitad mitad(Matcher m, int desde) {
        long hz = Long.parseLong(m.group(desde));
        return hz <= 0 ? Mitad.VACIA : new Mitad(hz, m.group(desde + 1).charAt(0), m.group(desde + 2).equals("1"), m.group(desde + 3).equals("1"), Integer.parseInt(m.group(desde + 4)));
    }
    /** Una línea de una copia, o null si no lo es. */
    static Memoria deCopia(String l) {
        String[] c = l.strip().split("\t")[0].split("[=/]");
        if (c.length < 2 || c.length > 3 || !c[0].matches("\\d\\d")) return null;
        Matcher a = CABLE.matcher(c[1]), b = CABLE.matcher(c[c.length - 1]);
        return a.matches() && b.matches() ? new Memoria(Integer.parseInt(c[0]), mitad(a, 1), mitad(b, 1)) : null;
    }

    // ---------------- leerlas: se van preguntando entre las demás cosas, de cuatro en cuatro
    private final Map<String, Mitad> leidas = new ConcurrentHashMap<>();          // «0 05» = lo que recibe la 5; «1 05», lo que transmite
    private final LinkedHashSet<String> cola = new LinkedHashSet<>();
    private final Map<String, Long> preguntadas = new HashMap<>();
    private final Map<String, Integer> intentos = new HashMap<>();
    private final Map<Integer, Memoria> puestas = new ConcurrentHashMap<>();       // lo que se acaba de grabar y aún no se ha vuelto a leer
    private final Set<Integer> noAceptadas = ConcurrentHashMap.newKeySet();
    private volatile boolean muda = false;
    private volatile Runnable oyente = null;
    private final java.util.concurrent.atomic.AtomicBoolean avisado = new java.util.concurrent.atomic.AtomicBoolean();

    static boolean tiene(String modelo) { return modelo != null && modelo.contains("TS-870"); }

    void oir(Runnable r) { oyente = r; }
    private void avisar() {
        Runnable r = oyente;
        if (r == null || !avisado.compareAndSet(false, true)) return;
        SwingUtilities.invokeLater(() -> { avisado.set(false); r.run(); });
    }

    /** Conexión nueva (u otra emisora): lo leído ya no vale. */
    void olvidar() {
        synchronized (cola) { cola.clear(); preguntadas.clear(); intentos.clear(); }
        leidas.clear();
        puestas.clear();
        noAceptadas.clear();
        muda = false;
        avisar();
    }

    void leerTodas() {
        synchronized (cola) {
            if (!cola.isEmpty() || !preguntadas.isEmpty()) return;
            muda = false;
            leidas.clear();
            intentos.clear();
            for (int n = 0; n < CUANTAS; n++) cola.add(clave(0, n));
        }
        avisar();
    }

    private static String clave(int lado, int n) { return String.format("%d %02d", lado, n); }

    /** La memoria n, o null si aún no se ha leído. */
    Memoria de(int n) {
        Memoria p = puestas.get(n);
        if (p != null) return p;
        Mitad a = leidas.get(clave(0, n)), b = leidas.get(clave(1, n));
        return a == null ? null : a.vacia() ? new Memoria(n, a, a) : b == null ? null : new Memoria(n, a, b);
    }
    int sabidas() { int k = 0; for (int n = 0; n < CUANTAS; n++) if (de(n) != null) k++; return k; }
    boolean leyendo() { synchronized (cola) { return !cola.isEmpty() || !preguntadas.isEmpty(); } }
    boolean noContesta() { return muda; }
    boolean enCamino(int n) { return puestas.containsKey(n); }
    /** ¿No se quedó como se pidió? (se dice una vez) */
    boolean noAceptada(int n) { return noAceptadas.remove(n); }

    /** El hilo del CAT: la siguiente pregunta, o null si no hay nada que preguntar. */
    String siguiente(int cuantas, long ahora) {
        synchronized (cola) {
            if (cola.isEmpty() && preguntadas.isEmpty()) return null;
            for (Iterator<Map.Entry<String, Long>> i = preguntadas.entrySet().iterator(); i.hasNext(); ) {      // las que no han contestado
                Map.Entry<String, Long> e = i.next();
                if (ahora - e.getValue() < 900) continue;
                i.remove();
                if (intentos.merge(e.getKey(), 1, Integer::sum) < 3) cola.add(e.getKey());
                else { muda = true; puestas.remove(Integer.parseInt(e.getKey().substring(2))); }
            }
            if (muda) { cola.clear(); preguntadas.clear(); avisar(); return null; }
            StringBuilder sb = new StringBuilder();
            for (Iterator<String> i = cola.iterator(); i.hasNext() && preguntadas.size() < cuantas; ) {
                String c = i.next();
                i.remove();
                preguntadas.put(c, ahora);
                sb.append("MR").append(c).append(';');
            }
            return sb.isEmpty() ? null : sb.toString();
        }
    }

    /** Ha contestado: «MR0 0500026965000200 08 ». */
    void llega(String r) {
        Matcher m = CONTESTA.matcher(r);
        if (!m.matches()) return;
        int lado = m.group(1).charAt(0) - '0', n = Integer.parseInt(m.group(2));
        Mitad x = mitad(m, 3);
        synchronized (cola) {
            if (x.vacia()) {      // vacía: contesta «MR0» también cuando se le pregunta por MR1
                for (int k = 0; k < 2; k++) { preguntadas.remove(clave(k, n)); cola.remove(clave(k, n)); intentos.remove(clave(k, n)); leidas.put(clave(k, n), x); }
            } else {
                preguntadas.remove(clave(lado, n));
                intentos.remove(clave(lado, n));
                leidas.put(clave(lado, n), x);
                if (lado == 0) { leidas.remove(clave(1, n)); if (!preguntadas.containsKey(clave(1, n))) delante(clave(1, n)); }
            }
            if (!cola.contains(clave(0, n)) && !cola.contains(clave(1, n)) && !preguntadas.containsKey(clave(0, n)) && !preguntadas.containsKey(clave(1, n))) {
                Memoria p = puestas.remove(n), ya = de(n);
                if (p != null && ya != null && !igual(p, ya)) noAceptadas.add(n);
            }
        }
        avisar();
    }

    private void delante(String c) {
        List<String> resto = new ArrayList<>(cola);
        cola.clear();
        cola.add(c);
        cola.addAll(resto);
    }

    static boolean igual(Memoria a, Memoria b) { return a.vacia() && b.vacia() || a.rx.equals(b.rx) && a.tx.equals(b.tx); }

    // ---------------- grabarlas
    /** Graba una memoria (o la deja vacía) y la vuelve a leer para comprobarlo. false = ahora no se puede. */
    boolean grabar(ControlEmisora ce, Memoria m) {
        if (m.n < 0 || m.n >= CUANTAS || !ce.catConectado() || ce.transmitiendoAhora()) return false;
        String nn = String.format("%02d", m.n), orden;
        if (m.vacia()) orden = "MW0 " + nn + Mitad.VACIA.cable() + ";";
        else orden = "MW0 " + nn + m.rx.cable() + ";" + (m.tx.equals(m.rx) ? "" : "MW1 " + nn + m.tx.cable() + ";");
        noAceptadas.remove(m.n);
        puestas.put(m.n, m);
        synchronized (cola) { preguntadas.put(clave(0, m.n), Long.MAX_VALUE); }      // en camino: se vuelve a leer en cuanto salga
        ce.ordenMenu(m.vacia() ? "Memoria " + nn + " vacía" : "Memoria " + nn + " grabada", orden, () -> {
            try { Thread.sleep(40); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            synchronized (cola) { preguntadas.remove(clave(0, m.n)); preguntadas.remove(clave(1, m.n)); intentos.remove(clave(0, m.n)); delante(clave(0, m.n)); }
        });
        avisar();
        return true;
    }
}
