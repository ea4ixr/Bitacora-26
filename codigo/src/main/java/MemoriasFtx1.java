// 2.65: las memorias de la Yaesu FTX-1 (Javier, 29-dic-2026). La ventana, en VentanaMemoriasFtx1.
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.SwingUtilities;

/**
 * Lo que tiene guardado la FTX-1 en sus 999 memorias. Visto en la lectura de una de verdad (29-dic-2026) y en su manual CAT (2508-C):
 *  - «MR00002;» contesta la frecuencia de recibir, el modo y si lleva subtono (no dice cuál). A una vacía contesta «?;», sin decir a cuál.
 *  - «MT00002;» contesta el nombre (12 letras) y «MZ00002;», si transmite en otra frecuencia y en cuál.
 * Para grabar, su orden MW no funciona (Hamlib, probado con una de verdad: contesta siempre «?;»). Se hace como ellos: se deja el VFO B como tiene que
 * quedar, se guarda con BM en la última memoria elegida en ese lado (MC1) y se devuelve el VFO B a como estaba.
 */
final class MemoriasFtx1 {
    static final int CUANTAS = 999, LETRAS = 12;
    static final String SIN_CLAR = "+000000";
    private static final int TANDA = 10;

    /** clar: el clarificador guardado: signo, cuatro cifras, RX y TX («+000000» = nada). tono: 0 no, 1 TX y RX, 2 TX, 3 DCS, 4 PR FREQ, 5 REV TONE. rpt: 0 simplex, 1 suma, 2 resta. tx: dónde transmite, si está guardada con dos frecuencias (si no, 0). cual: su número (CTCSS o DCS); -1 = no se sabe. */
    record Memoria(int n, long hz, char modo, int tono, int rpt, long tx, String nombre, int cual, String clar) {
        boolean vacia() { return hz <= 0; }
        Memoria conTono(int k) { return new Memoria(n, hz, modo, tono, rpt, tx, nombre, k, clar); }
        Memoria en(int otra) { return new Memoria(otra, hz, modo, tono, rpt, tx, nombre, cual, clar); }
        boolean faltaElTono() { return !vacia() && tono >= 1 && tono <= 3 && cual < 0; }
        /** Lo que se guarda en una copia. */
        String copia() { return String.format("%03d=%09d;%c;%d;%d;%09d;%d;%s;%s", n, hz, modo, tono, rpt, tx, cual, clar, nombre.strip()); }
    }
    static Memoria vacia(int n) { return new Memoria(n, 0, '0', 0, 0, 0, "", -1, SIN_CLAR); }
    static Memoria deCopia(String l) {
        Matcher m = Pattern.compile("^(\\d{3})=(\\d{9});(.);(\\d);(\\d);(\\d{9});(-?\\d+);([+-]\\d{4}[01]{2});(.{0,12})$").matcher(l.stripTrailing());
        if (!m.matches()) return null;
        return new Memoria(Integer.parseInt(m.group(1)), Long.parseLong(m.group(2)), m.group(3).charAt(0), Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)), Long.parseLong(m.group(6)), m.group(9), Integer.parseInt(m.group(7)), m.group(8));
    }
    /** ¿Lo mismo, sin contar un subtono que en una de las dos no se sabe? */
    static boolean igual(Memoria a, Memoria b) {
        return a.vacia() && b.vacia() || a.hz == b.hz && a.modo == b.modo && a.tono == b.tono && a.rpt == b.rpt && a.tx == b.tx && a.nombre.strip().equals(b.nombre.strip()) && a.clar.equals(b.clar) && (a.cual == b.cual || a.cual < 0 || b.cual < 0);
    }

    // ---------------- los modos, con las letras de la emisora
    static final char[] MODOS = {'1', '2', '3', '7', '4', 'B', '5', 'D', 'C', '8', 'A', 'F', '9', '6', 'E', 'H'};
    static String modo(char c) {
        return switch (c) { case '1' -> "LSB"; case '2' -> "USB"; case '3' -> "CW"; case '7' -> "CW-R"; case '4' -> "FM"; case 'B' -> "FM-N"; case '5' -> "AM"; case 'D' -> "AM-N"; case 'C' -> "DATA"; case '8' -> "DATA-L";
            case 'A' -> "DATA-FM"; case 'F' -> "DATA-FM-N"; case '9' -> "RTTY-U"; case '6' -> "RTTY-L"; case 'E' -> "PSK"; case 'H', 'I' -> "C4FM"; default -> ""; };
    }
    static boolean esFm(char c) { return c == '4' || c == 'B' || c == 'A' || c == 'F'; }
    static String subtono(Memoria m) {
        return switch (m.tono) {
            case 1, 2 -> (m.cual >= 0 && m.cual < YaesuTodoModo.CTCSS.length ? YaesuTodoModo.hz(YaesuTodoModo.CTCSS[m.cual]) + " Hz" : "sí") + (m.tono == 1 ? " + SQL" : "");
            case 3 -> "DCS" + (m.cual >= 0 && m.cual < YaesuTodoModo.DCS.length ? String.format(" %03d", YaesuTodoModo.DCS[m.cual]) : "");
            case 4 -> "PR FREQ"; case 5 -> "REV TONE"; default -> ""; };
    }
    /** Como lo guardan las memorias de Bitácora 26 («-;600;T;885»), o «» si no lleva ni repetidor ni subtono. */
    static String repetidor(Memoria m) {
        if (!esFm(m.modo)) return "";
        long d = m.tx > 0 ? (m.tx - m.hz) / 1000 : 0;
        String r = d != 0 ? (d < 0 ? "-;" : "+;") + Math.abs(d) : m.rpt == 1 ? "+;0" : m.rpt == 2 ? "-;0" : "S;0";
        String t = m.cual < 0 || m.tono < 1 || m.tono > 3 ? "N;0" : m.tono == 3 ? "D;" + YaesuTodoModo.DCS[m.cual] : (m.tono == 1 ? "Q;" : "T;") + YaesuTodoModo.CTCSS[m.cual];
        return r.startsWith("S") && t.startsWith("N") ? "" : r + ";" + t;
    }

    // ---------------- leerlas: por tandas, entre las demás cosas. Una vacía contesta «?;» sin decir cuál es: por eso cada tanda acaba con otra pregunta
    // (VM0). La emisora contesta por orden: cuando llega esa, las de la tanda que no han contestado están vacías.
    private static final Pattern MR = Pattern.compile("^MR(\\d{5})(\\d{9})([+-]\\d{4}[01][01])(.)\\d(\\d)\\d\\d(\\d);?$"), MZ = Pattern.compile("^MZ(\\d{5})([01])(\\d{9});?$");
    private final Map<Integer, Memoria> leidas = new ConcurrentHashMap<>();
    private final Map<Integer, String> nombres = new ConcurrentHashMap<>();
    private final Map<Integer, Long> otras = new ConcurrentHashMap<>();
    private final Map<Integer, Integer> tonos = new ConcurrentHashMap<>();      // el número del subtono, cuando se ha leído o se ha grabado desde aquí
    private final Deque<Integer> cola = new ArrayDeque<>(), detalle = new ArrayDeque<>();
    private final List<Integer> tanda = new ArrayList<>();
    private final Set<Integer> llenasDeLaTanda = ConcurrentHashMap.newKeySet();
    private boolean tandaDetalle = false;
    private long tandaMs = 0;
    private int intentos = 0;
    private volatile boolean muda = false, trabajando = false;
    private volatile Runnable oyente = null;
    private final java.util.concurrent.atomic.AtomicBoolean avisado = new java.util.concurrent.atomic.AtomicBoolean();

    static boolean tiene(String modelo) { return modelo != null && modelo.contains("FTX-1"); }
    void oir(Runnable r) { oyente = r; }
    private void avisar() {
        Runnable r = oyente;
        if (r == null || !avisado.compareAndSet(false, true)) return;
        SwingUtilities.invokeLater(() -> { avisado.set(false); r.run(); });
    }
    /** Conexión nueva (u otra emisora): lo leído ya no vale. */
    void olvidar() {
        synchronized (cola) { cola.clear(); detalle.clear(); tanda.clear(); intentos = 0; }
        leidas.clear(); nombres.clear(); otras.clear(); tonos.clear();
        muda = false;
        avisar();
    }
    void leerTodas() {
        synchronized (cola) {
            if (!cola.isEmpty() || !detalle.isEmpty() || !tanda.isEmpty()) return;
            muda = false;
            intentos = 0;
            for (int n = 1; n <= CUANTAS; n++) cola.add(n);
        }
        avisar();
    }

    /** La memoria n, o null si aún no se ha leído. */
    Memoria de(int n) {
        Memoria m = leidas.get(n);
        if (m == null || m.vacia()) return m;
        return new Memoria(n, m.hz, m.modo, m.tono, m.rpt, otras.getOrDefault(n, 0L), nombres.getOrDefault(n, ""), tonos.getOrDefault(n, -1), m.clar);
    }
    int sabidas() { return leidas.size(); }
    List<Memoria> llenas() { List<Memoria> r = new ArrayList<>(); for (int n = 1; n <= CUANTAS; n++) { Memoria m = de(n); if (m != null && !m.vacia()) r.add(m); } return r; }
    int primeraLibre() { for (int n = 1; n <= CUANTAS; n++) { Memoria m = leidas.get(n); if (m != null && m.vacia()) return n; } return 0; }
    boolean leyendo() { synchronized (cola) { return !cola.isEmpty() || !detalle.isEmpty() || !tanda.isEmpty(); } }
    boolean completa() { return leidas.size() == CUANTAS && !leyendo(); }
    boolean sabidasTodas() { return leidas.size() == CUANTAS; }
    boolean noContesta() { return muda; }
    boolean trabajando() { return trabajando; }

    /** El hilo del CAT: la siguiente tanda, o null si no hay nada que preguntar. */
    String siguiente(long ahora) {
        synchronized (cola) {
            if (!tanda.isEmpty()) {
                if (ahora - tandaMs < 1500) return null;
                if (++intentos >= 4) { muda = true; cola.clear(); detalle.clear(); tanda.clear(); avisar(); return null; }      // no contesta
            } else {
                Deque<Integer> de = !cola.isEmpty() ? cola : detalle;
                if (de.isEmpty()) return null;
                tandaDetalle = de == detalle;
                for (int k = tandaDetalle ? TANDA / 2 : TANDA; k > 0 && !de.isEmpty(); k--) tanda.add(de.poll());
            }
            tandaMs = ahora;
            llenasDeLaTanda.clear();
            StringBuilder sb = new StringBuilder();
            for (int n : tanda) sb.append(tandaDetalle ? String.format("MT%05d;MZ%05d;", n, n) : String.format("MR%05d;", n));
            return sb.append("VM0;").toString();
        }
    }

    /** Ha contestado MR, MT, MZ o VM0. */
    void llega(String r) {
        if (r.startsWith("VM0")) {
            synchronized (cola) {
                if (tanda.isEmpty()) return;
                if (!tandaDetalle) for (int n : tanda) if (!llenasDeLaTanda.contains(n)) { leidas.put(n, vacia(n)); nombres.remove(n); otras.remove(n); tonos.remove(n); }
                tanda.clear();
                intentos = 0;
            }
        } else if (!apunta(r)) return;
        avisar();
    }
    private boolean apunta(String r) {
        Matcher m;
        if (r.startsWith("MT") && r.length() > 7 && r.substring(2, 7).matches("\\d{5}")) { nombres.put(Integer.parseInt(r.substring(2, 7)), r.substring(7).replace(";", "").strip()); return true; }
        if ((m = MZ.matcher(r)).matches()) { otras.put(Integer.parseInt(m.group(1)), m.group(2).equals("1") ? Long.parseLong(m.group(3)) : 0L); return true; }
        if (!(m = MR.matcher(r)).matches()) return false;
        int n = Integer.parseInt(m.group(1));
        llenasDeLaTanda.add(n);
        Memoria antes = leidas.get(n);
        if (antes != null && (antes.tono != Integer.parseInt(m.group(5)) || antes.hz != Long.parseLong(m.group(2)))) tonos.remove(n);      // la han cambiado en la emisora: el subtono puede ser otro
        leidas.put(n, new Memoria(n, Long.parseLong(m.group(2)), m.group(4).charAt(0), Integer.parseInt(m.group(5)), Integer.parseInt(m.group(6)), 0, "", -1, m.group(3)));
        synchronized (cola) { if (!detalle.contains(n)) detalle.add(n); }
        return true;
    }

    // ---------------- lo que necesita el cable para él solo: leer los subtonos, cambiar el nombre y grabar. Siempre en un hilo aparte.
    /** Por qué no se puede ahora, o null. */
    static String pega(ControlEmisora ce) {
        if (!ce.catConectado() || !(RigDirecto.actual instanceof RigDirecto)) return "Conecta la emisora (Conectar CAT)";
        return ce.transmitiendoAhora() || VentanaDigitales.transmite() ? "Está transmitiendo: espera a que acabe" : null;
    }

    /** Para saber qué subtono lleva una memoria hay que ponerla un momento en el VFO A (MC0) y volver (VM000). Devuelve lo que ha salido mal, o null. */
    String leerTonos(List<Integer> cuales) {
        RigDirecto rd = RigDirecto.actual;
        if (cuales.isEmpty()) return null;
        if (rd == null || !rd.ocupar()) return "Ahora no se puede: prueba otra vez";
        trabajando = true;
        try {
            Thread.sleep(150);
            String vm = rd.pide("VM0;", "VM0", 600), mc = rd.pide("MC0;", "MC0", 600);
            if (vm == null || mc == null) return "La emisora no contesta";
            try {
                for (int n : cuales) {
                    Memoria m = leidas.get(n);
                    if (m == null || m.vacia() || m.tono < 1 || m.tono > 3) continue;
                    String clave = m.tono == 3 ? "CN01" : "CN00", cur = String.format("MC0%05d;", n);
                    rd.manda(cur);
                    Thread.sleep(60);
                    if (!cur.equals(rd.pide("MC0;", "MC0", 600))) continue;
                    String c = rd.pide(clave + ";", clave, 600);
                    if (c != null && c.matches(clave + "\\d{3};")) tonos.put(n, Integer.parseInt(c.substring(4, 7)));
                }
            } finally { rd.manda(vm.startsWith("VM000") ? "VM000;" : mc); Thread.sleep(80); }
            return null;
        } catch (Exception e) { return "Se ha cortado la conexión";
        } finally { trabajando = false; rd.desocupar(); avisar(); }
    }

    /** Solo el nombre. Devuelve lo que ha salido mal, o null. */
    String ponerNombre(int n, String nombre) {
        RigDirecto rd = RigDirecto.actual;
        if (rd == null || !rd.ocupar()) return "Ahora no se puede: prueba otra vez";
        trabajando = true;
        try { Thread.sleep(120); return nombrar(rd, n, nombre); }
        catch (Exception e) { return "Se ha cortado la conexión"; }
        finally { trabajando = false; rd.desocupar(); avisar(); }
    }
    private String nombrar(RigDirecto rd, int n, String nombre) throws Exception {
        String t = limpio(nombre), k = String.format("MT%05d", n);
        rd.manda(k + String.format("%-" + LETRAS + "s;", t));
        Thread.sleep(70);
        String c = rd.pide(k + ";", k, 600);
        if (c != null) apunta(c);
        return c != null && c.substring(7).replace(";", "").strip().equals(t.strip()) ? null : "La emisora no ha guardado el nombre";
    }
    /** Lo que admite: letras sin tilde, números y signos corrientes, 12 como mucho. */
    static String limpio(String t) {
        String x = java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").replaceAll("[^\\x20-\\x7E]|;", "");
        return x.length() > LETRAS ? x.substring(0, LETRAS) : x;
    }

    /**
     * Graba una memoria entera, con lo que se le dice (al cambiarla o al recuperar una copia). Lo que no dice MR (el filtro, el AGC, el preamplificador)
     * queda como lo tenga el VFO B. No escribe nada si la emisora no confirma antes que va a ir a esa memoria y que el VFO B está como tiene que quedar.
     * Devuelve lo que ha salido mal, o null.
     */
    String grabar(Memoria m) {
        RigDirecto rd = RigDirecto.actual;
        if (m.n < 1 || m.n > CUANTAS || m.vacia()) return "Esa memoria no vale";
        if (rd == null || !rd.ocupar()) return "Ahora no se puede: prueba otra vez";
        trabajando = true;
        CharlaEmisora.nota("Grabar la memoria " + m.copia().replaceFirst(";[^;]*$", ""));
        List<String> volver = new ArrayList<>();
        try {
            Thread.sleep(150);
            String mc1 = rd.pide("MC1;", "MC1", 600), mc0 = rd.pide("MC0;", "MC0", 600), vm0 = rd.pide("VM0;", "VM0", 600), vm1 = rd.pide("VM1;", "VM1", 600);
            if (mc1 == null || mc0 == null || vm0 == null || vm1 == null) return "La emisora no contesta: no se ha tocado nada";
            if (transmite(rd)) return "Está transmitiendo: no se ha tocado nada";
            // a qué memoria va a ir: la última elegida en el lado B. Si no lo confirma, no se sigue
            String cur = String.format("MC1%05d;", m.n);
            rd.manda(cur);
            Thread.sleep(80);
            String donde = rd.pide("MC1;", "MC1", 600);
            volver.add(vm1.startsWith("VM100") ? "VM100;" : mc1);      // y cada lado, en VFO o en la memoria en la que estaba
            if (!vm0.startsWith("VM000")) volver.add(mc0);
            if (!cur.equals(donde)) return "La emisora no ha ido a la memoria " + String.format("%03d", m.n) + ": no se ha grabado nada";
            rd.manda("VM100;VM000;");
            Thread.sleep(80);
            if (!"VM100;".equals(rd.pide("VM1;", "VM1", 600))) return "El VFO B no ha salido de las memorias: no se ha grabado nada";
            // el VFO B: cómo está, para dejarlo igual al acabar, y cómo tiene que quedar
            String fb = rd.pide("FB;", "FB", 600), md = rd.pide("MD1;", "MD1", 600), cf = rd.pide("CF100;", "CF100", 600), cl = rd.pide("CF101;", "CF101", 600);
            if (fb == null || md == null) return "La emisora no contesta: no se ha grabado nada";
            boolean fm = esFm(m.modo), eraFm = FM_DE.matcher(md).matches();
            String suTono = "";
            if (eraFm) for (String q : new String[]{"CN11", "CN10", "OS1", "CT1"}) { String x = rd.pide(q + ";", q, 400); suTono += x == null ? "" : x; }
            volver.add(0, fb + md + suTono + (cl == null ? "" : cl) + (cf == null ? "" : cf));
            StringBuilder sb = new StringBuilder(String.format("FB%09d;MD1%c;", m.hz, m.modo));
            if (fm) {
                sb.append("CT1").append(ctDe(m.tono)).append(';');
                if (m.cual >= 0 && m.tono >= 1 && m.tono <= 3) sb.append(String.format("CN1%d%03d;", m.tono == 3 ? 1 : 0, m.cual));
                sb.append("OS1").append(m.tx > 0 ? 0 : m.rpt).append(';');
            }
            sb.append("CF100").append(m.clar.substring(5)).append("000;CF101").append(m.clar, 0, 5).append(';');
            rd.manda(sb.toString());
            Thread.sleep(180);
            String f2 = rd.pide("FB;", "FB", 600), m2 = rd.pide("MD1;", "MD1", 600);
            if (!String.format("FB%09d;", m.hz).equals(f2) || !("MD1" + m.modo + ";").equals(m2)) return "La emisora no acepta esa frecuencia o ese modo: no se ha grabado nada";
            if (transmite(rd)) return "Has pulsado el PTT: no se ha grabado nada";
            rd.manda("BM;");
            Thread.sleep(200);
            Long antes = otras.get(m.n);
            if (m.tx > 0 && m.tx != m.hz) rd.manda(String.format("MZ%05d1%09d;", m.n, m.tx));
            else if (antes != null && antes > 0) rd.manda(String.format("MZ%05d0%09d;", m.n, m.hz));
            Thread.sleep(80);
            String mal = nombrar(rd, m.n, m.nombre);
            // cómo ha quedado
            if (releer(rd, m.n) == null) return "La emisora no ha guardado la memoria";
            if (m.cual >= 0) tonos.put(m.n, m.cual); else tonos.remove(m.n);
            Memoria q = de(m.n);
            if (q.hz != m.hz || q.modo != m.modo) return "La memoria no ha quedado como se pedía: mírala en la emisora";
            if (q.tx != (m.tx == m.hz ? 0 : m.tx)) return "Grabada, pero sin la frecuencia de transmitir";
            if (fm && q.tono != m.tono) return m.tono == 3 ? "Grabada, pero sin el DCS: la FTX-1 no deja ponerlo por el cable" : "Grabada, pero sin el subtono";
            return mal == null ? null : "Grabada, pero sin el nombre";
        } catch (Exception e) { return "Se ha cortado la conexión";
        } finally {
            try { for (String v : volver) if (!v.isEmpty()) rd.manda(v); Thread.sleep(120); } catch (Exception ignored) { }
            trabajando = false;
            rd.desocupar();
            avisar();
        }
    }
    /**
     * Lo que tiene ahora el VFO que se usa, tal cual, en la memoria n: también su filtro, su AGC y lo demás (AM guarda el MAIN y BM el SUB en la última
     * memoria elegida en ese lado). El VFO no se toca. «encima»: ya ha dicho que sí a cambiar la que hay; si no, se mira antes que esté vacía. No se escribe nada si la emisora no confirma la memoria o el VFO no está como estaba.
     */
    String grabarLoDeAhora(int n, String nombre, long tx, boolean encima) {
        RigDirecto rd = RigDirecto.actual;
        if (n < 1 || n > CUANTAS) return "Esa memoria no vale";
        if (rd == null || !rd.ocupar()) return "Ahora no se puede: prueba otra vez";
        trabajando = true;
        try {
            Thread.sleep(150);
            boolean b = rd.enB();
            String l = b ? "1" : "0", qf = b ? "FB" : "FA", vfo = "VM" + l + "00;";
            if (!vfo.equals(rd.pide("VM" + l + ";", "VM" + l, 600))) return "La emisora está en una memoria: pásala al VFO (tecla V/M) y prueba otra vez";
            String f = rd.pide(qf + ";", qf, 600), m = rd.pide("MD" + l + ";", "MD" + l, 600);
            if (f == null || m == null || f.length() != 12 || m.length() != 5) return "La emisora no contesta: no se ha tocado nada";
            if (transmite(rd)) return "Está transmitiendo: no se ha tocado nada";
            if (!encima && releer(rd, n) != null) return "La memoria " + String.format("%03d", n) + " no está vacía: no se ha grabado nada";
            long hz = Long.parseLong(f.substring(2, 11));
            char modo = m.charAt(3);
            CharlaEmisora.nota("Grabar lo de ahora en la memoria " + n);
            String cur = String.format("MC%s%05d;", l, n);
            rd.manda(cur);
            Thread.sleep(80);
            String donde = rd.pide("MC" + l + ";", "MC" + l, 600);
            rd.manda(vfo);
            Thread.sleep(80);
            if (!cur.equals(donde)) return "La emisora no ha ido a la memoria " + String.format("%03d", n) + ": no se ha grabado nada";
            if (!vfo.equals(rd.pide("VM" + l + ";", "VM" + l, 600)) || !f.equals(rd.pide(qf + ";", qf, 600)) || !m.equals(rd.pide("MD" + l + ";", "MD" + l, 600))) return "El VFO no ha vuelto a como estaba: no se ha grabado nada";
            if (transmite(rd)) return "Has pulsado el PTT: no se ha grabado nada";
            int cual = -1;
            if (esFm(modo)) {
                String ct = rd.pide("CT" + l + ";", "CT" + l, 500);
                char t = ct != null && ct.length() == 5 ? ct.charAt(3) : '0';
                if (t >= '1' && t <= '3') { String k = "CN" + l + (t == '3' ? 1 : 0), c = rd.pide(k + ";", k, 500); if (c != null && c.matches(k + "\\d{3};")) cual = Integer.parseInt(c.substring(4, 7)); }
            }
            rd.manda(b ? "BM;" : "AM;");
            Thread.sleep(200);
            Long antes = otras.get(n);
            if (tx > 0 && tx != hz) rd.manda(String.format("MZ%05d1%09d;", n, tx));
            else if (antes != null && antes > 0) rd.manda(String.format("MZ%05d0%09d;", n, hz));
            Thread.sleep(80);
            String mal = nombrar(rd, n, nombre);
            Memoria q = releer(rd, n);
            if (q == null) return "La emisora no ha guardado la memoria";
            if (cual >= 0 && q.tono >= 1 && q.tono <= 3) tonos.put(n, cual); else tonos.remove(n);
            if (q.hz != hz || q.modo != modo) return "La memoria no ha quedado como se pedía: mírala en la emisora";
            if (q.tx != (tx == hz ? 0 : tx)) return "Grabada, pero sin la frecuencia de transmitir";
            return mal == null ? null : "Grabada, pero sin el nombre";
        } catch (Exception e) { return "Se ha cortado la conexión";
        } finally { trabajando = false; rd.desocupar(); avisar(); }
    }
    /** Cómo ha quedado, preguntándosela. */
    private Memoria releer(RigDirecto rd, int n) throws InterruptedException {
        String kr = String.format("MR%05d", n), kz = String.format("MZ%05d", n), a = rd.pide(kr + ";", kr, 700), z = rd.pide(kz + ";", kz, 700);
        if (a == null || !apunta(a)) return null;
        if (z != null) apunta(z);
        return de(n);
    }

    /** Va a esa memoria en el VFO que se usa: la emisora la pone entera, con su repetidor y su subtono. */
    static String ordenIr(int n, boolean enB) { return String.format("MC%d%05d;", enB ? 1 : 0, n); }

    private static boolean transmite(RigDirecto rd) throws InterruptedException { String t = rd.pide("TX;", "TX", 400); return t != null && t.length() == 4 && t.charAt(2) != '0'; }
    private static final Pattern FM_DE = Pattern.compile("^MD1[4BAF];$");
    /** En las memorias el 1 es «TX y RX» y el 2 «TX»; en la orden CT van al revés. */
    static int ctDe(int tono) { return tono == 1 ? 2 : tono == 2 ? 1 : tono; }
    static int tonoDe(int ct) { return ct == 1 ? 2 : ct == 2 ? 1 : ct; }
}
