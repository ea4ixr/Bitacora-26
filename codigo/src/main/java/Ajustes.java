// 2.49: «Ajustes de un toque»: un botón deja la emisora preparada (idea aprobada por Javier, 25-dic-2026). La ventana está en VentanaAjustes.
import java.awt.*;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import javax.swing.*;

/**
 * Los ajustes guardados de una emisora y cómo se leen y se ponen. Se usan los mismos mandos y botones de su pestaña: así vale para todas
 * las que tienen pestaña, y lo que se manda es lo mismo que si se moviera el mando a mano. Sin mandos (FT-857…), solo frecuencia y modo.
 */
final class Ajustes {
    /** Una cosa de la lista: si se pone o no, cómo se enseña y qué mandos la llevan («s.MIC» → 45). */
    static final class Cosa {
        boolean si;
        String texto = "";
        final LinkedHashMap<String, String> mandos = new LinkedHashMap<>();
    }
    static final class Ajuste {
        String nombre;
        final LinkedHashMap<String, Cosa> cosas = new LinkedHashMap<>();
        Ajuste(String nombre) { this.nombre = nombre; }
        boolean lleva(String clave) { Cosa c = cosas.get(clave); return c != null && c.si && !c.mandos.isEmpty(); }
    }

    /** Lo que puede llevar un ajuste: clave y nombre. Solo sale lo que tiene la emisora. */
    static final String[][] COSAS = {{"FREC", "Frecuencia"}, {"MODO", "Modo"}, {"REP", "Repetidor y subtono"}, {"POT", "Potencia"}, {"FIL", "Filtro"}, {"MIC", "Micrófono"}, {"PROC", "Procesador"},
            {"EQ", "Ecualizador del micro"}, {"NR", "Reductor de ruido"}, {"NB", "NB (chasquidos)"}, {"AGC", "AGC"}, {"PRE", "Preamplificador"}, {"ATT", "Atenuador"}, {"PIT", "Quitar pitidos"}};
    static String nombreDe(String clave) { for (String[] c : COSAS) if (c[0].equals(clave)) return c[1]; return clave; }

    // ------------------------------------------------------------------ guardarlos (uno por emisora, en config.properties)
    private static String clave(String emisora) { return "AJUSTES_" + emisora.replaceAll("[^\\p{L}\\p{N}-]+", "_"); }
    private static String cod(String t) { return URLEncoder.encode(t == null ? "" : t, StandardCharsets.UTF_8); }
    private static String dec(String t) { return URLDecoder.decode(t, StandardCharsets.UTF_8); }

    static List<Ajuste> leer(ControlEmisora.EmisoraConfig e) {
        List<Ajuste> r = new ArrayList<>();
        String t = LibroGuardiaUI.ConfigApp.get(clave(e.nombre), null);
        if (t == null) return deSerie(e);
        for (String a : t.split("\\|")) {
            String[] p = a.split("!");
            if (p[0].isEmpty()) continue;
            try {
                Ajuste x = new Ajuste(dec(p[0]));
                for (int i = 1; i < p.length; i++) {
                    String[] c = p[i].split(";", -1);      // clave;1 o 0;texto;mando:valor,mando:valor
                    Cosa k = new Cosa();
                    k.si = c[1].equals("1");
                    k.texto = dec(c[2]);
                    for (String m : c[3].split(",")) { int j = m.indexOf(':'); if (j > 0) k.mandos.put(dec(m.substring(0, j)), dec(m.substring(j + 1))); }
                    x.cosas.put(c[0], k);
                }
                alDia(x);
                r.add(x);
            } catch (RuntimeException estropeado) { System.err.println("[Ajustes] uno no se entiende: " + estropeado); }
        }
        return r;
    }

    static void guardar(String emisora, List<Ajuste> l) {
        StringBuilder sb = new StringBuilder();
        for (Ajuste a : l) {
            sb.append(sb.isEmpty() ? "" : "|").append(cod(a.nombre));
            for (Map.Entry<String, Cosa> e : a.cosas.entrySet()) {
                sb.append('!').append(e.getKey()).append(';').append(e.getValue().si ? '1' : '0').append(';').append(cod(e.getValue().texto)).append(';');
                int n = 0;
                for (Map.Entry<String, String> m : e.getValue().mandos.entrySet()) sb.append(n++ == 0 ? "" : ",").append(cod(m.getKey())).append(':').append(cod(m.getValue()));
            }
        }
        LibroGuardiaUI.ConfigApp.put(clave(emisora), sb.toString());
    }

    /** Los cuatro del principio: solo llevan frecuencia y modo; lo demás se copia de la emisora cuando esté como a cada uno le gusta. */
    private static List<Ajuste> deSerie(ControlEmisora.EmisoraConfig e) {
        List<Ajuste> r = new ArrayList<>();
        Object[][] d = {{"CB", 27185000L, ControlEmisora.MODO_AM, NADA}, {"FT8", 14074000L, ControlEmisora.modoParaDatos(e), "FT8"}, {"FONÍA", 7100000L, ControlEmisora.MODO_LSB, NADA},
                {"CW", 7020000L, ControlEmisora.MODO_CW, "CW"}};
        for (Object[] x : d) {
            Ajuste a = new Ajuste((String) x[0]);
            a.cosas.put("FREC", frecuencia((Long) x[1]));
            a.cosas.put("MODO", modo((Integer) x[2], (String) x[3]));
            for (Cosa c : a.cosas.values()) c.si = true;
            r.add(a);
        }
        return r;
    }

    private static Cosa frecuencia(long hz) { Cosa c = new Cosa(); c.texto = String.format(Locale.GERMANY, "%,d", hz); c.mandos.put("hz", "" + hz); return c; }
    private static Cosa modo(int codigo, String digital) {
        Cosa c = new Cosa();
        c.texto = textoDeModo(codigo, digital);
        c.mandos.put("modo", "" + codigo);
        c.mandos.put("dig", digital);
        return c;
    }

    // ------------------------------------------------------------------ 2.52: los que abren DIGITALES (idea de Javier, 26-dic-2026)
    /** El modo lleva dos cosas: «modo», el de la emisora, y «dig»: en qué modo abre DIGITALES, SOLO (la emisora, sin abrir nada) o NADA (LSB, AM…). */
    static final String SOLO = "NO", NADA = "-";
    /** Los de DIGITALES que van con la emisora en datos (o en USB, las que no los tienen). */
    static final String[] DIGITALES = {"FT8", "FT4", "RTTY", "WSPR"};

    static String textoDeModo(int codigo, String digital) {
        String n = ControlEmisora.nombreModo(codigo);
        if (digital.equals(SOLO)) return n + (n.startsWith("CW") ? " (solo la emisora)" : " (otro programa)");
        return digital.equals(NADA) || digital.equals("CW") && n.startsWith("CW") ? n : digital;
    }
    /** En qué modo abre DIGITALES ese ajuste (o SOLO, o NADA). */
    static String digital(Ajuste a) { Cosa c = a.cosas.get("MODO"); return c == null ? NADA : c.mandos.getOrDefault("dig", NADA); }

    /**
     * Los ajustes hechos antes de la 2.52 no lo decían: el de CW abre DIGITALES en CW, y los de datos, en el modo que diga su nombre o su frecuencia. Una
     * vez cambiado a mano ya lo lleva escrito, y se respeta.
     */
    private static void alDia(Ajuste a) {
        Cosa c = a.cosas.get("MODO");
        if (c == null || !c.mandos.containsKey("modo") || c.mandos.containsKey("dig")) return;
        int m = Integer.parseInt(c.mandos.get("modo"));
        Cosa f = a.cosas.get("FREC");
        String d = digitalQueToca(a.nombre, f == null || !f.mandos.containsKey("hz") ? 0 : Long.parseLong(f.mandos.get("hz")), m);
        c.mandos.put("dig", d);
        c.texto = textoDeModo(m, d);
    }
    /** El modo de DIGITALES que le toca a un ajuste o a una memoria que no lo dice: CW, o el de su nombre o su frecuencia (o SOLO, o NADA). */
    static String digitalQueToca(String nombre, long hz, int modo) {
        String n = ControlEmisora.nombreModo(modo), d = n.startsWith("DATA") ? SOLO : NADA;
        if (n.startsWith("CW")) d = "CW";
        else if (n.startsWith("DATA") || n.equals("USB")) {
            for (String x : DIGITALES) if (VentanaDigitales.esLlamada(x, hz)) { d = x; break; }
            for (String x : DIGITALES) if (nombre.toUpperCase(Locale.ROOT).contains(x)) { d = x; break; }
        }
        return d;
    }

    private static Cosa repetidor(String cod) { Cosa c = new Cosa(); c.texto = YaesuTodoModo.decir(cod); c.mandos.put("rep", cod); return c; }

    /** Para una memoria con repetidor: frecuencia, modo y, cuando la emisora ya está ahí, la separación y el subtono. */
    static Ajuste deMemoria(String nombre, long hz, int modo, String digital, String rep) {
        Ajuste a = new Ajuste(nombre);
        a.cosas.put("FREC", frecuencia(hz));
        a.cosas.put("MODO", modo(modo, digital));
        a.cosas.put("REP", repetidor(rep));
        for (Cosa c : a.cosas.values()) c.si = true;
        return a;
    }

    // ------------------------------------------------------------------ cómo está ahora la emisora
    /** Los mandos y botones de la pestaña: «s.MIC» (barra), «b.PROC» (encender y apagar) y «c.AGC OFF» (los que dan vueltas). */
    private static LinkedHashMap<String, JComponent> mandos(ControlEmisora cat) {
        LinkedHashMap<String, JComponent> r = new LinkedHashMap<>();
        Set<String> dobles = new HashSet<>();
        JPanel p = cat.pestanaActual();
        if (p != null) recorrer(p, cat, r, dobles);
        for (String d : dobles) r.remove(d);      // dos con el mismo nombre (los dos receptores de la FTX-1): no se sabe cuál es
        return r;
    }

    private static void recorrer(Container c, ControlEmisora cat, Map<String, JComponent> r, Set<String> dobles) {
        for (Component h : c.getComponents()) {
            String id = null;
            if (h instanceof JSlider s) id = cat.esFiltroLo(s) ? "f.LO" : cat.esFiltroHi(s) ? "f.HI" : c.getLayout() instanceof BorderLayout b && b.getLayoutComponent(BorderLayout.WEST) instanceof JLabel l ? "s." + l.getText() : null;
            else if (h instanceof JToggleButton t && t.getText() != null) id = "b." + t.getText();
            else if (h instanceof JButton b && b.getClientProperty(TEXTOS) instanceof String[] t) id = "c." + t[0];
            if (id != null) { if (r.putIfAbsent(id, (JComponent) h) != null) dobles.add(id); }
            else if (h instanceof Container x) recorrer(x, cat, r, dobles);
        }
    }
    /** En los botones que dan vueltas (AGC, ATT…): todos sus textos, y cómo se enseña uno sin mandarlo. */
    static final String TEXTOS = "b26.textos", MOSTRAR = "b26.mostrar";

    private static String valor(JComponent c) {
        if (c instanceof JSlider s) return "" + s.getValue();
        if (c instanceof JToggleButton t) return t.isSelected() ? "1" : "0";
        return ((JButton) c).getText();
    }
    /** Lo que pone al lado de una barra («45», «2,4 kHz»). */
    private static String letrero(JComponent c) {
        return c instanceof JSlider && c.getParent() != null && c.getParent().getLayout() instanceof BorderLayout b && b.getLayoutComponent(BorderLayout.EAST) instanceof JLabel l ? l.getText() : "";
    }

    /** La barra de potencia: la única que hay o, en la FT-891, la del modo puesto. */
    private static JComponent potencia(Map<String, JComponent> m, int modo) {
        if (m.containsKey("s.PWR")) return m.get("s.PWR");
        List<String> l = new ArrayList<>();
        for (String k : m.keySet()) if (k.startsWith("s.P.") && !k.equals("s.P.IN") && !k.equals("s.P.OUT")) l.add(k);
        if (l.size() == 1) return m.get(l.get(0));
        String n = ControlEmisora.nombreModo(modo);
        return m.get(n.equals("LSB") || n.equals("USB") ? "s.P.SSB" : n.equals("AM") ? "s.P.AM" : "s.P.DAT");
    }

    /** De qué barras y de qué botones de la pestaña sale cada cosa. */
    private static String[][] deQue(String clave, Map<String, JComponent> m) {
        return switch (clave) {
            case "FIL" -> new String[][]{{"f.LO", "f.HI", "s.WIDTH", "s.SHIFT", "s.PBT1", "s.PBT2"}, {}};
            case "MIC" -> new String[][]{{"s.MIC"}, {}};
            case "PROC" -> new String[][]{{"s.PROC", "s.P.IN", "s.P.OUT", "s.COMP"}, {"b.PROC", "b.COMP"}};
            case "EQ" -> new String[][]{{}, {"b.MIC EQ", "b.TX EQ"}};
            case "NR" -> new String[][]{{"s.N.R."}, {"b.N.R.", "c.N.R."}};
            case "NB" -> new String[][]{{"s.NB"}, {"b.NB"}};
            case "AGC" -> m.containsKey("s.AGC") ? new String[][]{{"s.AGC"}, {}}      // TS-870: 0 = automático o apagado
                    : new String[][]{{}, {"c.AGC OFF", "c.AGC A/OFF", "c.AGC F", "c.AGC"}};
            case "PRE" -> new String[][]{{}, {"b.AMP", "b.PRE", "b.AIP", "c.IPO", "c.PRE"}};
            case "ATT" -> new String[][]{{}, {"b.ATT", "c.ATT"}};
            case "PIT" -> new String[][]{{}, {"b.DNF", "b.A.NOTCH", "b.BEAT C."}};
            default -> new String[][]{{}, {}};
        };
    }

    /** Todo lo que se sabe de cómo está la emisora ahora mismo. */
    static LinkedHashMap<String, Cosa> ahora(ControlEmisora cat) {
        LinkedHashMap<String, Cosa> r = new LinkedHashMap<>();
        long hz = cat.dialParaCq();
        int modo = cat.modoDeAhora();
        if (hz > 0) r.put("FREC", frecuencia(hz));
        if (modo != 0) r.put("MODO", modo(modo, digitalDeAhora(modo)));
        if (!cat.catConectado()) return r;
        String[] rep = cat.todoModo.ahora();      // FT-817, 857 y 897
        if (rep != null) r.put("REP", repetidor(rep[0]));
        LinkedHashMap<String, JComponent> m = mandos(cat);
        JComponent pot = potencia(m, modo);
        if (pot != null && cat.seSabe(pot) && !letrero(pot).equals("—")) { Cosa c = new Cosa(); c.mandos.put("pot", valor(pot)); c.texto = letrero(pot); r.put("POT", c); }
        Cosa fil = new Cosa();
        List<String> anchos = new ArrayList<>();
        for (String k : deQue("FIL", m)[0]) {
            JComponent c = m.get(k);
            if (c == null || !c.isEnabled() || letrero(c).equals("—") || !cat.seSabe(c)) continue;
            fil.mandos.put(k, valor(c));
            anchos.add(letrero(c));
        }
        fil.texto = textoDeFiltro(anchos, cat.filtroDeCortes());
        if (!fil.mandos.isEmpty()) r.put("FIL", fil);
        for (String k : new String[]{"MIC", "PROC", "EQ", "NR", "NB", "AGC", "PRE", "ATT", "PIT"}) juntar(cat, r, k, m);
        return r;
    }

    /** DIGITALES, si está abierta en un modo que va con el que tiene la emisora. */
    static String digitalDeAhora(int modo) {
        String n = ControlEmisora.nombreModo(modo), d = VentanaDigitales.abiertaEn();
        if (d.equals("SSTV")) d = "";      // 2.68: las imágenes van en fonía
        boolean cw = n.startsWith("CW"), datos = n.startsWith("DATA");
        if (d.equals("CW") && (cw || datos) || !d.isEmpty() && !d.equals("CW") && (datos || n.equals("USB"))) return d;
        return cw || datos ? SOLO : NADA;
    }

    /** Al copiar cómo está la emisora con DIGITALES cerrada: si el modo es el que ya llevaba, sigue abriendo lo mismo. */
    static void seguirAbriendo(Cosa era, Cosa es) {
        if (era == null || !es.mandos.get("modo").equals(era.mandos.get("modo")) || !VentanaDigitales.abiertaEn().isEmpty()) return;
        es.mandos.put("dig", era.mandos.getOrDefault("dig", NADA));
        es.texto = era.texto;
    }

    private static void juntar(ControlEmisora cat, Map<String, Cosa> r, String clave, Map<String, JComponent> m) {
        Cosa c = new Cosa();
        List<String> niveles = new ArrayList<>(), puestos = new ArrayList<>();
        String[][] de = deQue(clave, m);
        for (String k : de[0]) { JComponent x = m.get(k); if (x == null || letrero(x).equals("—") || !cat.seSabe(x)) continue; c.mandos.put(k, valor(x)); niveles.add(letrero(x)); }
        for (String k : de[1]) {
            JComponent x = m.get(k);
            if (x == null || !cat.seSabe(x)) continue;
            String v = valor(x);
            c.mandos.put(k, v);
            puestos.add(textoDeBoton(clave, x, v));
        }
        if (c.mandos.isEmpty()) return;
        c.texto = textoDe(clave, m, niveles, puestos);
        r.put(clave, c);
    }

    private static String textoDeBoton(String clave, JComponent x, String v) {
        return x instanceof JToggleButton ? v.equals("1") ? "SÍ" : "NO" : textoVuelta(clave, v, ((String[]) x.getClientProperty(TEXTOS))[0]);
    }

    private static String textoDeFiltro(List<String> anchos, boolean cortes) {
        String r = "";
        for (String t : anchos) {
            boolean cero = t.startsWith("0 ") || t.equals("0");
            if (r.isEmpty()) r = t; else if (!cero) r += (cortes ? " a " : " · ") + t;
        }
        return r;
    }

    private static String textoDe(String clave, Map<String, JComponent> m, List<String> niveles, List<String> puestos) {
        String nivel = String.join(" / ", niveles), puesto = null;
        for (String t : puestos) if (puesto == null || puesto.equals("NO")) puesto = t;
        String r = puesto == null ? nivel : puesto.equals("NO") ? "NO" : puesto.equals("SÍ") && !nivel.isEmpty() ? nivel : nivel.isEmpty() ? puesto : puesto + " · " + nivel;
        if (clave.equals("AGC") && m.containsKey("s.AGC") && r.equals("0")) return "auto o apagado";
        return clave.equals("PRE") && m.containsKey("b.AIP") ? "AIP " + r : r;      // Kenwood: al revés que un preamplificador
    }

    private static String textoVuelta(String clave, String v, String primero) {
        if (clave.equals("AGC")) {
            String t = v.replaceFirst("^AGC ?", "");
            return switch (t) { case "F" -> "rápido"; case "M" -> "medio"; case "S" -> "lento"; case "AUTO" -> "automático"; case "OFF" -> "NO"; case "A/OFF" -> "auto o apagado"; case "" -> "—"; default -> t; };
        }
        if (v.equals(primero)) return v.equals("IPO") ? "IPO" : "NO";
        return v.replaceFirst("^(ATT |PRE |N\\.R\\. ?)", "") + (clave.equals("ATT") ? " dB" : "");
    }

    // ------------------------------------------------------------------ 2.51: cambiar un valor a mano, sin mover la emisora (idea de Javier, 26-dic-2026)
    /** Un mando de una cosa del ajuste: una barra, un encendido o apagado, o uno de varios (AGC…). */
    static final class Parte {
        String id, nombre;
        ControlEmisora.Escala barra;
        boolean siNo;
        String[] varios, textos;      // lo que se guarda y cómo se lee
    }

    /** El modo que lleva el ajuste o, si no lleva, el que tiene ahora la emisora. */
    static int modoDe(ControlEmisora cat, Ajuste a) {
        Cosa c = a.cosas.get("MODO");
        return c == null || c.mandos.isEmpty() ? cat.modoDeAhora() : Integer.parseInt(c.mandos.get("modo"));
    }

    /** Los mandos de una cosa, tal como son en ese modo. Sin emisora con pestaña, o si en ese modo no se usan, ninguno. */
    static List<Parte> partes(ControlEmisora cat, String clave, int modo) {
        LinkedHashMap<String, JComponent> m = mandos(cat);
        List<Parte> r = new ArrayList<>();
        LinkedHashMap<String, JComponent> suyos = new LinkedHashMap<>();
        if (clave.equals("POT")) suyos.put("pot", potencia(m, modo));
        else for (String[] ids : deQue(clave, m)) for (String id : ids) suyos.put(id, m.get(id));
        for (Map.Entry<String, JComponent> e : suyos.entrySet()) {
            JComponent x = e.getValue();
            if (x == null) continue;
            Parte p = new Parte();
            p.id = e.getKey();
            if (x instanceof JSlider s) {
                p.barra = cat.escalaDe(s, modo);
                if (p.barra == null) continue;
                p.nombre = clave.equals("POT") ? "Potencia" : cat.nombreDeBarra(s, modo);
            } else if (x instanceof JToggleButton t) {
                p.siNo = true;
                p.nombre = t.getText();
            } else {
                p.varios = (String[]) x.getClientProperty(TEXTOS);
                p.textos = new String[p.varios.length];
                for (int i = 0; i < p.varios.length; i++) p.textos[i] = textoVuelta(clave, p.varios[i], p.varios[0]);
                p.nombre = nombreDe(clave);
            }
            r.add(p);
        }
        if (clave.equals("FIL") && m.get("s.WIDTH") instanceof JSlider w && cat.escalaDe(w, modo) == null) r.clear();      // en AM y FM, tampoco el SHIFT
        return r;
    }

    /** Lo que falte por saber en esa cosa: lo que enseña la pestaña o, si es de otro modo, uno corriente. */
    static void completar(ControlEmisora cat, String clave, Cosa c, List<Parte> partes, int modo) {
        LinkedHashMap<String, JComponent> m = mandos(cat);
        boolean otroModo = clave.equals("FIL") && modo != cat.modoDeAhora();
        for (Parte p : partes) {
            JComponent x = p.id.equals("pot") ? potencia(m, modo) : m.get(p.id);
            String v = c.mandos.get(p.id);
            if (v == null) v = p.barra != null && otroModo ? "" + corriente(p.barra, modo) : valor(x);
            if (p.barra != null) v = "" + Math.max(p.barra.min(), Math.min(p.barra.max(), Integer.parseInt(v)));
            c.mandos.put(p.id, v);
        }
    }
    private static int corriente(ControlEmisora.Escala e, int modo) {
        String n = ControlEmisora.nombreModo(modo);
        return e.hz() == null ? (e.min() + e.max()) / 2 : masCerca(e.hz(), n.startsWith("CW") ? 500 : n.startsWith("DATA") ? 3000 : 2400);
    }
    private static int masCerca(int[] hz, int quiero) {
        int r = 0;
        for (int i = 1; i < hz.length; i++) if (Math.abs(hz[i] - quiero) < Math.abs(hz[r] - quiero)) r = i;
        return r;
    }

    /** Vuelve a escribir cómo se lee una cosa, con lo que lleva guardado. */
    static void escribirTexto(ControlEmisora cat, String clave, Cosa c, List<Parte> partes, int modo) {
        LinkedHashMap<String, JComponent> m = mandos(cat);
        List<String> niveles = new ArrayList<>(), puestos = new ArrayList<>();
        for (Parte p : partes) {
            String v = c.mandos.get(p.id);
            if (v == null) continue;
            if (p.barra != null) niveles.add(p.barra.texto().apply(Integer.parseInt(v)));
            else puestos.add(p.siNo ? v.equals("1") ? "SÍ" : "NO" : textoVuelta(clave, v, p.varios[0]));
        }
        c.texto = clave.equals("FIL") ? textoDeFiltro(niveles, cat.filtroDeCortes(modo)) : textoDe(clave, m, niveles, puestos);
    }

    static void cambiarFrecuencia(Ajuste a, long hz) { Cosa c = frecuencia(hz); c.si = true; a.cosas.put("FREC", c); }

    /** Cambia el modo, y deja la potencia y el filtro como se leían, pero con los mandos del modo nuevo. */
    static void cambiarModo(ControlEmisora cat, Ajuste a, int modo, String digital) {
        int antes = modoDe(cat, a);
        Cosa c = modo(modo, digital);
        c.si = true;
        a.cosas.put("MODO", c);
        for (String clave : new String[]{"POT", "FIL"}) {
            Cosa k = a.cosas.get(clave);
            if (k == null || k.mandos.isEmpty()) continue;
            List<Parte> eran = partes(cat, clave, antes), son = partes(cat, clave, modo);
            if (eran.isEmpty() && son.isEmpty()) continue;      // sin la pestaña de la emisora no se sabe
            if (son.isEmpty() || clave.equals("FIL") && cat.filtrosDistintos(antes, modo)) { a.cosas.remove(clave); continue; }      // en AM y FM no se cambia el ancho
            for (Parte p : son) for (Parte q : eran) if (p.id.equals(q.id) && p.barra != null && p.barra.hz() != null && q.barra.hz() != null && k.mandos.containsKey(p.id)) {
                int v = Integer.parseInt(k.mandos.get(p.id));
                if (v >= 0 && v < q.barra.hz().length) k.mandos.put(p.id, "" + (q.barra.hz()[v] == 0 ? v : masCerca(p.barra.hz(), q.barra.hz()[v])));
            }
            completar(cat, clave, k, son, modo);
            escribirTexto(cat, clave, k, son, modo);
        }
    }

    // ------------------------------------------------------------------ ponerlos
    private static javax.swing.Timer enMarcha;

    /** Deja la emisora como dice ese ajuste. Primero la frecuencia y el modo; cuando la emisora ya está en ellos, lo demás. */
    static void poner(ControlEmisora cat, Ajuste a, Consumer<String> bien, Consumer<String> mal) {
        if (!cat.catConectado()) { mal.accept("Conecta la emisora (Conectar CAT) para usar los ajustes"); return; }
        if (cat.transmiteEnPantalla()) { mal.accept("Está transmitiendo: espera a que acabe"); return; }
        if (enMarcha != null) enMarcha.stop();
        long hz = a.lleva("FREC") ? Long.parseLong(a.cosas.get("FREC").mandos.get("hz")) : 0;
        int modo = a.lleva("MODO") ? Integer.parseInt(a.cosas.get("MODO").mandos.get("modo")) : 0;
        if (a.lleva("FIL") || a.lleva("NR")) cat.filtrosBanda.valeLoDeAhora(4000, a.lleva("FIL"));      // los filtros de este ajuste mandan sobre los que se recordaban de la banda
        cat.irA(hz, modo);
        if (modo != 0) VentanaDigitales.porAjuste(cat.app, digital(a), hz);      // 2.52: abre DIGITALES en su modo, o la cierra
        long desde = System.currentTimeMillis();
        javax.swing.Timer t = enMarcha = new javax.swing.Timer(80, null);
        t.addActionListener(e -> {
            long van = System.currentTimeMillis() - desde;
            boolean ya = (hz == 0 || Math.abs(cat.dialParaCq() - hz) < 50 && Math.abs(cat.ultimaFreqCatHz - hz) < 50) && (modo == 0 || cat.modoPuesto(modo));
            if (van < 250 || !ya && van < 3000) return;
            t.stop();
            if (!cat.catConectado()) { mal.accept("Se ha cortado la conexión con la emisora"); return; }
            int cuantos = 0;
            LinkedHashMap<String, JComponent> m = mandos(cat);
            for (Map.Entry<String, Cosa> c : a.cosas.entrySet()) {
                if (!c.getValue().si || c.getKey().equals("FREC") || c.getKey().equals("MODO")) continue;
                for (Map.Entry<String, String> x : c.getValue().mandos.entrySet()) {
                    if (x.getKey().equals("rep")) { if (cat.esFtx1()) cat.ponerRepetidorFtx1(x.getValue()); else cat.todoModo.poner(x.getValue()); cuantos++; continue; }
                    JComponent donde = x.getKey().equals("pot") ? potencia(m, cat.modoDeAhora()) : m.get(x.getKey());
                    if (donde == null && x.getKey().equals("b.PRE") && m.containsKey("c.IPO")) {      // 2.65: guardado en una FTX-1 cuando solo se podía encender y apagar
                        ponerUno(m.get("c.IPO"), x.getValue().equals("1") ? "AMP 1" : "IPO");
                        cuantos++;
                        continue;
                    }
                    if (donde != null && donde.isEnabled()) { ponerUno(donde, x.getValue()); cuantos++; }
                }
            }
            if (ya) {      // los mandos salen un cuarto de segundo después de moverlos: se dice cuando ya han salido todos
                javax.swing.Timer fin = enMarcha = new javax.swing.Timer(cuantos == 0 ? 1 : 450, x -> bien.accept("«" + a.nombre + "» puesto en la emisora"));
                fin.setRepeats(false);
                fin.start();
            } else mal.accept("«" + a.nombre + "»: la emisora no ha cambiado de " + (modo != 0 && !cat.modoPuesto(modo) ? "modo" : "frecuencia"));
        });
        t.start();
    }

    /** Como si se moviera a mano. Se manda siempre, aunque la pestaña ya enseñe ese valor (puede no estar al día). */
    private static void ponerUno(JComponent c, String v) {
        try {
            if (c instanceof JSlider s) {
                int n = Integer.parseInt(v);
                if (n < s.getMinimum() || n > s.getMaximum()) return;
                if (s.getValue() == n) s.setValue(n > s.getMinimum() ? n - 1 : n + 1);
                s.setValue(n);
            } else if (c instanceof JToggleButton t) {
                boolean si = v.equals("1");
                if (t.isSelected() == si) t.setSelected(!si);
                t.doClick(0);
            } else if (c.getClientProperty(TEXTOS) instanceof String[] l && c.getClientProperty(MOSTRAR) instanceof IntConsumer mostrar) {
                int i = Arrays.asList(l).indexOf(v);
                if (i < 0 && v.equals("AGC M")) i = Arrays.asList(l).indexOf("AGC S");      // 2.56: guardado en una FT-450, que no tiene medio
                if (i < 0) return;
                mostrar.accept((i + l.length - 1) % l.length);      // el de antes: al pulsar pasa al que se quiere, y solo se manda ese
                ((JButton) c).doClick(0);
            }
        } catch (NumberFormatException ignored) { }
    }
}
