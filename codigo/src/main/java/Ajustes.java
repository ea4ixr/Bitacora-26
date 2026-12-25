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
        Object[][] d = {{"CB", 27185000L, ControlEmisora.MODO_AM}, {"FT8", 14074000L, ControlEmisora.modoParaDatos(e)}, {"FONÍA", 7100000L, ControlEmisora.MODO_LSB}, {"CW", 7020000L, ControlEmisora.MODO_CW}};
        for (Object[] x : d) {
            Ajuste a = new Ajuste((String) x[0]);
            a.cosas.put("FREC", frecuencia((Long) x[1]));
            a.cosas.put("MODO", modo((Integer) x[2]));
            for (Cosa c : a.cosas.values()) c.si = true;
            r.add(a);
        }
        return r;
    }

    private static Cosa frecuencia(long hz) { Cosa c = new Cosa(); c.texto = String.format(Locale.GERMANY, "%,d", hz); c.mandos.put("hz", "" + hz); return c; }
    private static Cosa modo(int codigo) { Cosa c = new Cosa(); c.texto = ControlEmisora.nombreModo(codigo); c.mandos.put("modo", "" + codigo); return c; }

    private static Cosa repetidor(String cod) { Cosa c = new Cosa(); c.texto = YaesuTodoModo.decir(cod); c.mandos.put("rep", cod); return c; }

    /** Para una memoria con repetidor: frecuencia, modo y, cuando la emisora ya está ahí, la separación y el subtono. */
    static Ajuste deMemoria(String nombre, long hz, int modo, String rep) {
        Ajuste a = new Ajuste(nombre);
        a.cosas.put("FREC", frecuencia(hz));
        a.cosas.put("MODO", modo(modo));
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

    /** Todo lo que se sabe de cómo está la emisora ahora mismo. */
    static LinkedHashMap<String, Cosa> ahora(ControlEmisora cat) {
        LinkedHashMap<String, Cosa> r = new LinkedHashMap<>();
        long hz = cat.dialParaCq();
        int modo = cat.modoDeAhora();
        if (hz > 0) r.put("FREC", frecuencia(hz));
        if (modo != 0) r.put("MODO", modo(modo));
        if (!cat.catConectado()) return r;
        String[] rep = cat.todoModo.ahora();      // FT-817, 857 y 897
        if (rep != null) r.put("REP", repetidor(rep[0]));
        LinkedHashMap<String, JComponent> m = mandos(cat);
        JComponent pot = potencia(m, modo);
        if (pot != null && cat.seSabe(pot) && !letrero(pot).equals("—")) { Cosa c = new Cosa(); c.mandos.put("pot", valor(pot)); c.texto = letrero(pot); r.put("POT", c); }
        Cosa fil = new Cosa();
        for (String k : new String[]{"f.LO", "f.HI", "s.WIDTH", "s.SHIFT", "s.PBT1", "s.PBT2"}) {
            JComponent c = m.get(k);
            if (c == null || !c.isEnabled() || letrero(c).equals("—") || !cat.seSabe(c)) continue;
            fil.mandos.put(k, valor(c));
            String t = letrero(c);
            boolean cero = t.startsWith("0 ") || t.equals("0");
            if (fil.texto.isEmpty()) fil.texto = t; else if (!cero) fil.texto += (cat.filtroDeCortes() ? " a " : " · ") + t;
        }
        if (!fil.mandos.isEmpty()) r.put("FIL", fil);
        juntar(cat, r, "MIC", m, new String[]{"s.MIC"}, new String[]{});
        juntar(cat, r, "PROC", m, new String[]{"s.PROC", "s.P.IN", "s.P.OUT", "s.COMP"}, new String[]{"b.PROC", "b.COMP"});
        juntar(cat, r, "EQ", m, new String[]{}, new String[]{"b.MIC EQ", "b.TX EQ"});
        juntar(cat, r, "NR", m, new String[]{"s.N.R."}, new String[]{"b.N.R.", "c.N.R."});
        juntar(cat, r, "NB", m, new String[]{"s.NB"}, new String[]{"b.NB"});
        if (m.containsKey("s.AGC")) {      // TS-870: 0 = automático o apagado
            juntar(cat, r, "AGC", m, new String[]{"s.AGC"}, new String[]{});
            if (r.containsKey("AGC") && r.get("AGC").texto.equals("0")) r.get("AGC").texto = "auto o apagado";
        }
        else juntar(cat, r, "AGC", m, new String[]{}, new String[]{"c.AGC OFF", "c.AGC A/OFF", "c.AGC F", "c.AGC"});
        juntar(cat, r, "PRE", m, new String[]{}, new String[]{"b.AMP", "b.PRE", "b.AIP", "c.IPO", "c.PRE"});
        if (m.containsKey("b.AIP") && r.containsKey("PRE")) r.get("PRE").texto = "AIP " + r.get("PRE").texto;      // Kenwood: al revés que un preamplificador
        juntar(cat, r, "ATT", m, new String[]{}, new String[]{"b.ATT", "c.ATT"});
        juntar(cat, r, "PIT", m, new String[]{}, new String[]{"b.DNF", "b.A.NOTCH", "b.BEAT C."});
        return r;
    }

    private static void juntar(ControlEmisora cat, Map<String, Cosa> r, String clave, Map<String, JComponent> m, String[] barras, String[] botones) {
        Cosa c = new Cosa();
        String nivel = "", puesto = null;
        for (String k : barras) { JComponent x = m.get(k); if (x == null || letrero(x).equals("—") || !cat.seSabe(x)) continue; c.mandos.put(k, valor(x)); nivel += (nivel.isEmpty() ? "" : " / ") + letrero(x); }
        for (String k : botones) {
            JComponent x = m.get(k);
            if (x == null || !cat.seSabe(x)) continue;
            String v = valor(x);
            c.mandos.put(k, v);
            String t = x instanceof JToggleButton ? v.equals("1") ? "SÍ" : "NO" : textoVuelta(clave, v, ((String[]) x.getClientProperty(TEXTOS))[0]);
            if (puesto == null || puesto.equals("NO")) puesto = t;
        }
        if (c.mandos.isEmpty()) return;
        c.texto = puesto == null ? nivel : puesto.equals("NO") ? "NO" : puesto.equals("SÍ") && !nivel.isEmpty() ? nivel : nivel.isEmpty() ? puesto : puesto + " · " + nivel;
        r.put(clave, c);
    }

    private static String textoVuelta(String clave, String v, String primero) {
        if (clave.equals("AGC")) {
            String t = v.replaceFirst("^AGC ?", "");
            return switch (t) { case "F" -> "rápido"; case "M" -> "medio"; case "S" -> "lento"; case "AUTO" -> "automático"; case "OFF" -> "NO"; case "A/OFF" -> "auto o apagado"; case "" -> "—"; default -> t; };
        }
        if (v.equals(primero)) return v.equals("IPO") ? "IPO" : "NO";
        return v.replaceFirst("^(ATT |PRE |N\\.R\\. ?)", "") + (clave.equals("ATT") ? " dB" : "");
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
        if (a.lleva("FIL") || a.lleva("NR")) cat.filtrosBanda.valeLoDeAhora(4000);      // los filtros de este ajuste mandan sobre los que se recordaban de la banda
        cat.irA(hz, modo);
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
                    if (x.getKey().equals("rep")) { cat.todoModo.poner(x.getValue()); cuantos++; continue; }
                    JComponent donde = x.getKey().equals("pot") ? potencia(m, cat.modoDeAhora()) : m.get(x.getKey());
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
                if (i < 0) return;
                mostrar.accept((i + l.length - 1) % l.length);      // el de antes: al pulsar pasa al que se quiere, y solo se manda ese
                ((JButton) c).doClick(0);
            }
        } catch (NumberFormatException ignored) { }
    }
}
