import javax.swing.*;
import javax.swing.text.*;
import java.awt.*;
import java.util.*;
import java.util.List;

/**
 * 2.79: DMR, D-STAR y C4FM, en la lista «Vía» (antes, en el botón VOZ DIGITAL). Al elegir uno se pregunta lo que hay que apuntar de ese contacto
 * y se escribe solo en el Comentario. La vía que se guarda es la de siempre: REPETIDOR, WIRES-X (la sala), INTERNET (la red) o nada si fue directo;
 * así la entienden los demás ordenadores, el móvil y los ADI, y se sigue sabiendo si el país cuenta como trabajado.
 */
final class VozDigital {
    static final String DMR = "DMR", DSTAR = "D-STAR", C4FM = "C4FM", DV = "DIGITAL VOICE";
    private static final String REP = "Por un repetidor", MIO = "Por mi punto de acceso (hotspot)", PDN = "Por internet, sin radio (PDN)", DIRECTO = "Directo, sin repetidor", NINGUNA = "NINGUNA";

    /** «comentario»: entero; «siguiente»: lo que vale también para el contacto que viene después (sin lo que es solo de este corresponsal). */
    record Datos(String tipo, String modo, String via, String comentario, String siguiente, Map<String, String> puesto) { }

    /** El modo con el que se guarda cada uno; null = no es de estos. */
    static String modo(String tipo) { return switch (tipo) { case DMR -> "DMR"; case DSTAR -> "DSTAR"; case C4FM -> "C4FM"; case DV -> "DIGITALVOICE"; default -> null; }; }
    static boolean es(String tipo) { return modo(tipo) != null; }

    // ------------------------------------------------------------------ lo que se escribe
    private static String m(Map<String, String> x, String k) { return x.getOrDefault(k, "").trim().toUpperCase(); }
    private static void mas(List<String> l, String delante, String v) { if (!v.isEmpty()) l.add(delante + v); }

    static Datos datos(String tipo, Map<String, String> x) {
        if (tipo.equals(DV)) return new Datos(DV, modo(DV), "", "", "", Map.of());
        String como = x.getOrDefault("COMO", REP), rep = m(x, "REP"), red = m(x, "RED"), modo = modo(tipo);
        boolean directo = como.equals(DIRECTO), repetidor = como.startsWith("Por un repetidor");
        if (directo || red.equals(NINGUNA)) red = "";
        List<String> fijo = new ArrayList<>(), suyo = new ArrayList<>();
        String lugar = red;      // lo que se apunta en la vía si se ha entrado por internet
        switch (tipo) {
            case DMR -> {
                boolean privada = "PRIVADA".equals(x.get("LLAMADA"));
                fijo.add("DMR");
                mas(fijo, "", red);
                if (repetidor) mas(fijo, "REP. ", rep);
                if (!privada) mas(fijo, "TG ", m(x, "TG"));
                if (repetidor) { mas(fijo, "", m(x, "TS")); mas(fijo, "CC", m(x, "CC")); }
                suyo.addAll(fijo);
                mas(suyo, "ID ", m(x, "ID"));
                suyo.add(privada ? "LLAMADA PRIVADA" : "LLAMADA DE GRUPO");
                if (!privada) fijo.add("LLAMADA DE GRUPO");
            }
            case DSTAR -> {
                String ref = directo ? "" : m(x, "REF");
                if (!ref.isEmpty()) ref = (ref + " " + m(x, "MODULO")).trim();
                lugar = ref;
                fijo.add("D-STAR");
                mas(fijo, "", ref);
                if (repetidor) mas(fijo, "REP. ", rep);
                suyo.addAll(fijo);
                if ("DIRECTA".equals(x.get("LLAMADA"))) suyo.add("LLAMADA DIRECTA");
                mas(suyo, "MENSAJE: ", m(x, "MENSAJE"));
            }
            default -> {
                String sala = red.isEmpty() ? "" : m(x, "SALA"), em = x.getOrDefault("EMISORA", "DN"), dg = m(x, "DG");
                boolean fm = em.equals("FM") && !como.equals(PDN);
                if (fm) modo = "FM";
                if (!fm) fijo.add("C4FM");
                mas(fijo, "", red);
                mas(fijo, "SALA ", sala);
                if (repetidor) mas(fijo, "REP. ", rep);
                if (como.equals(PDN)) fijo.add("PDN");
                if (fm) fijo.add("FM ANALÓGICO"); else if (!em.isEmpty() && !como.equals(PDN)) fijo.add(em);
                if (!fm && !dg.isEmpty() && !dg.matches("0+")) fijo.add("DG-ID " + dg);
                lugar = red.equals(Via.WIRES) ? sala : (red + " " + sala).trim();
                suyo.addAll(fijo);
            }
        }
        String via = directo ? "" : repetidor ? Via.REPETIDOR + " " + rep : tipo.equals(C4FM) && red.equals(Via.WIRES) ? Via.WIRES + " " + lugar : "INTERNET " + lugar;
        return new Datos(tipo, modo, Via.limpia(via), String.join(" ", suyo), String.join(" ", fijo), Map.copyOf(x));
    }

    // ------------------------------------------------------------------ la ventanita
    private static final String[] MODULOS = new String[27];
    static { MODULOS[0] = ""; for (int i = 0; i < 26; i++) MODULOS[i + 1] = "" + (char) ('A' + i); }

    /** Una lista que enseña un texto y guarda otro. */
    private record Opcion(String vale, String dice) { @Override public String toString() { return dice; } }

    private final String tipo;
    private final Map<String, JComponent> campos = new LinkedHashMap<>();
    private final Map<String, Component[]> filas = new HashMap<>();
    private final JPanel panel = new JPanel(new GridBagLayout());
    private final Map<String, String> antes;
    private Window ventana;
    private int y = 0;

    private VozDigital(String tipo, Map<String, String> puesto) {
        this.tipo = tipo;
        antes = new HashMap<>(puesto == null ? Map.of() : puesto);
    }

    /** null = cancelar. «puesto»: lo que ya se había escrito para este mismo contacto; si no, se ofrece lo de la última vez. */
    static Datos pedir(Window padre, String tipo, Map<String, String> puesto) {
        if (tipo.equals(DV)) return datos(DV, Map.of());
        VozDigital v = new VozDigital(tipo, puesto);
        v.montar();
        JOptionPane op = new JOptionPane(v.panel, JOptionPane.PLAIN_MESSAGE, JOptionPane.OK_CANCEL_OPTION);
        JDialog d = op.createDialog(padre, "Vía: " + tipo);
        v.ventana = d;
        v.ver();
        d.setVisible(true);
        d.dispose();
        if (!Integer.valueOf(JOptionPane.OK_OPTION).equals(op.getValue())) return null;
        Map<String, String> x = v.leer();
        for (String k : x.keySet()) if (!SOLO_DE_ESTE.contains(k)) LibroGuardiaUI.ConfigApp.put(clave(tipo, k), x.get(k));
        return datos(tipo, x);
    }
    /** Lo que es de cada corresponsal: no se recuerda para el siguiente. */
    private static final Set<String> SOLO_DE_ESTE = Set.of("ID", "MENSAJE", "LLAMADA");
    private static String clave(String tipo, String k) { return "VOZDIG_" + tipo.replace("-", "") + "_" + k; }

    private String valor(String k, String fabrica) {
        String v = antes.get(k);
        return v != null ? v : SOLO_DE_ESTE.contains(k) ? fabrica : LibroGuardiaUI.ConfigApp.get(clave(tipo, k), fabrica);
    }

    private void montar() {
        switch (tipo) {
            case DMR -> {
                lista("COMO", "Cómo has salido", REP, op(REP), op(MIO), op(DIRECTO));
                texto("REP", "Repetidor", "", 12, null, "Su indicativo. Si no lo sabes, déjalo en blanco.");
                red("Red", "BRANDMEISTER", "BRANDMEISTER", "ADN SYSTEMS", "DMR+", "FREEDMR", "TGIF", "DMR-MARC", NINGUNA);
                lista("LLAMADA", "Tipo de llamada", "GRUPO", new Opcion("GRUPO", "A un grupo (Group Call)"), new Opcion("PRIVADA", "Privada (Private Call)"));
                texto("TG", "Talkgroup (TG)", "", 8, "\\d{0,8}", "El número del grupo. El de España es el 214.");
                lista("TS", "Time Slot", "TS2", new Opcion("TS1", "TS1"), new Opcion("TS2", "TS2"), new Opcion("", "No lo sé"));
                Opcion[] cc = new Opcion[17];
                cc[16] = new Opcion("", "No lo sé");
                for (int i = 0; i < 16; i++) cc[i] = new Opcion("" + i, "CC" + i);
                lista("CC", "Código de color", "1", cc);
                texto("ID", "ID DMR del corresponsal", "", 9, "\\d{0,9}", null);
            }
            case DSTAR -> {
                lista("COMO", "Cómo has salido", REP, op(REP), op(MIO), op(DIRECTO));
                texto("REP", "Repetidor", "", 12, null, "Su indicativo. Si no lo sabes, déjalo en blanco.");
                texto("REF", "Reflector", "", 10, null, "Es la sala donde se junta la gente. Por ejemplo: REF001, DCS018 o XRF005.");
                Opcion[] o = new Opcion[27];
                for (int i = 0; i < 27; i++) o[i] = new Opcion(MODULOS[i], i == 0 ? "No lo sé" : MODULOS[i]);
                lista("MODULO", "Módulo", "", o);
                nota("Es la letra que va detrás del reflector: REF001 C.");
                lista("LLAMADA", "Tipo de llamada", "CQ", new Opcion("CQ", "General, a todos (CQCQCQ)"), new Opcion("DIRECTA", "Directa a su indicativo"));
                texto("MENSAJE", "Mensaje de su pantalla", "", 16, null, "El texto corto que te sale al recibirle. No hace falta.");
            }
            default -> {
                lista("COMO", "Cómo has salido", REP, new Opcion(REP, "Por un repetidor o un nodo"), op(MIO), op(PDN), op(DIRECTO));
                texto("REP", "Repetidor o nodo", "", 12, null, "Su indicativo o su número. Si no lo sabes, déjalo en blanco.");
                red("Red", Via.WIRES, Via.WIRES, "YSF", "FCS", NINGUNA);
                texto("SALA", "Sala (Room)", "", 18, null, "Su nombre o su número. Por ejemplo: AMERICA-LINK o 21080.");
                lista("EMISORA", "La emisora va en", "DN", new Opcion("DN", "DN (lo normal)"), new Opcion("VW", "VW"), new Opcion("FM", "FM analógico (nodo antiguo)"), new Opcion("", "No lo sé"));
                texto("DG", "DG-ID", "00", 4, "\\d{0,2}", "Si no lo has cambiado, es el 00.");
            }
        }
        nota("Se escribe solo en el Comentario del contacto. Lo que dejes en blanco no se pone.");
    }
    private static Opcion op(String t) { return new Opcion(t, t); }

    private void poner(String k, String rotulo, JComponent c, String ayuda) {
        GridBagConstraints g = new GridBagConstraints();
        g.gridy = y++;
        g.anchor = GridBagConstraints.WEST;
        g.insets = new Insets(4, 0, 2, 10);
        JLabel r = new JLabel(rotulo + ":");
        panel.add(r, g);
        g.gridx = 1;
        g.weightx = 1;
        g.fill = c instanceof JComboBox ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
        g.insets = new Insets(4, 0, 2, 0);
        panel.add(c, g);
        campos.put(k, c);
        Component a = ayuda == null ? null : nota(ayuda);
        filas.put(k, a == null ? new Component[]{r, c} : new Component[]{r, c, a});
    }
    private JLabel nota(String t) {
        GridBagConstraints g = new GridBagConstraints();
        g.gridy = y++;
        g.gridx = 0;
        g.gridwidth = 2;
        g.anchor = GridBagConstraints.WEST;
        g.insets = new Insets(0, 0, 4, 0);
        JLabel l = new JLabel(t);
        l.setFont(new Font("Arial", Font.PLAIN, 12));
        l.setForeground(EstiloB26.NOTA);
        panel.add(l, g);
        return l;
    }
    private void texto(String k, String rotulo, String fabrica, int letras, String vale, String ayuda) {
        JTextField t = new JTextField(letras);
        ((AbstractDocument) t.getDocument()).setDocumentFilter(new DocumentFilter() {      // en mayúsculas, y donde va un número, solo números
            @Override public void insertString(FilterBypass f, int o, String s, AttributeSet a) throws BadLocationException { replace(f, o, 0, s, a); }
            @Override public void replace(FilterBypass f, int o, int n, String s, AttributeSet a) throws BadLocationException {
                String antes = f.getDocument().getText(0, f.getDocument().getLength()), x = s == null ? "" : s.toUpperCase().replaceAll("[<>|\\p{Cntrl}]", "");
                if (vale != null) x = x.replaceAll("\\D", "");
                String queda = antes.substring(0, o) + x + antes.substring(o + n);
                if (queda.length() > 30 || vale != null && !queda.matches(vale)) return;
                super.replace(f, o, n, x, a);
            }
        });
        t.setText(valor(k, fabrica));
        poner(k, rotulo, t, ayuda);
    }
    private void lista(String k, String rotulo, String fabrica, Opcion... l) {
        JComboBox<Opcion> c = new JComboBox<>(l);
        String v = valor(k, fabrica);
        for (Opcion o : l) if (o.vale().equals(v)) c.setSelectedItem(o);
        c.setMaximumRowCount(12);
        c.addActionListener(e -> ver());
        poner(k, rotulo, c, null);
    }
    /** Las redes conocidas y, si es otra, se escribe. */
    private void red(String rotulo, String fabrica, String... l) {
        JComboBox<String> c = new JComboBox<>(l);
        c.setEditable(true);
        c.setSelectedItem(valor("RED", fabrica));
        c.addActionListener(e -> ver());
        poner("RED", rotulo, c, tipo.equals(DMR) ? "Si es otra, escríbela encima." : null);
    }

    private Map<String, String> leer() {
        Map<String, String> x = new HashMap<>();
        for (var e : campos.entrySet()) x.put(e.getKey(), e.getValue() instanceof JTextField t ? t.getText().trim()
                : e.getValue() instanceof JComboBox<?> c ? c.isEditable() ? String.valueOf(c.getEditor().getItem()).trim().toUpperCase() : ((Opcion) c.getSelectedItem()).vale() : "");
        return x;
    }

    /** Solo se ve lo que hace falta según cómo se haya salido. */
    private void ver() {
        if (ventana == null) return;
        Map<String, String> x = leer();
        String como = x.get("COMO");
        boolean rep = como.equals(REP), directo = como.equals(DIRECTO), red = !directo && !NINGUNA.equals(x.get("RED"));
        fila("REP", rep);
        fila("RED", !directo);
        fila("TS", rep);
        fila("CC", rep);
        fila("TG", !"PRIVADA".equals(x.get("LLAMADA")));
        fila("REF", !directo);
        fila("MODULO", !directo);
        fila("SALA", red);
        boolean pdn = como.equals(PDN);
        fila("EMISORA", !pdn);
        fila("DG", pdn || !"FM".equals(x.get("EMISORA")));
        Point p = ventana.getLocation();
        ventana.pack();
        if (ventana.isShowing()) ventana.setLocation(p);
        else ventana.setLocationRelativeTo(ventana.getOwner());
    }
    private void fila(String k, boolean si) { Component[] l = filas.get(k); if (l != null) for (Component c : l) c.setVisible(si); }
}
