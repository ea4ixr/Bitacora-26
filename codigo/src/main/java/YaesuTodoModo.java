// 2.49: pestaña de las Yaesu todo modo (pedida por Javier, 25-dic-2026).
import java.awt.*;
import java.awt.event.ItemEvent;
import java.util.*;
import java.util.List;
import javax.swing.*;

/**
 * FT-817, 818, 857 y 897, con conexión directa. Por su cable solo pasa lo que dice su manual CAT (bloques de 5 bytes): frecuencia, modo, VFO, SPLIT, RIT, PTT,
 * repetidores, subtonos, bloqueo del dial y leer la señal, la potencia y el aviso de ROE alta. El volumen, la potencia, el micrófono y los filtros no pasan.
 * Formatos contrastados con el manual de la FT-857, con Hamlib y con la biblioteca de stdevPavelmc para la FT-817. La memoria interna de la emisora no se toca nunca.
 *
 * La emisora no dice si tiene puesto un repetidor o un subtono: aquí se enseña lo que se le ha mandado y, al cambiar de banda o de VFO, nada (ella pone lo suyo).
 */
final class YaesuTodoModo {
    static boolean vale(ControlEmisora.EmisoraConfig e) { return e != null && e.directa() && !e.red() && RigDirecto.todoModo(e.modelo); }

    /** Tonos CTCSS en décimas de Hz y códigos DCS: los que admiten (las mismas listas que en Hamlib). */
    static final int[] CTCSS = {670, 693, 719, 744, 770, 797, 825, 854, 885, 915, 948, 974, 1000, 1035, 1072, 1109, 1148, 1188, 1230, 1273, 1318, 1365, 1413, 1462, 1514,
            1567, 1598, 1622, 1655, 1679, 1713, 1738, 1773, 1799, 1835, 1862, 1899, 1928, 1966, 1995, 2035, 2065, 2107, 2181, 2257, 2291, 2336, 2418, 2503, 2541};
    static final int[] DCS = {23, 25, 26, 31, 32, 36, 43, 47, 51, 53, 54, 65, 71, 72, 73, 74, 114, 115, 116, 122, 125, 131, 132, 134, 143, 145, 152, 155, 156, 162, 165, 172, 174, 205,
            212, 223, 225, 226, 243, 244, 245, 246, 251, 252, 255, 261, 263, 265, 266, 271, 274, 306, 311, 315, 325, 331, 332, 343, 346, 351, 356, 364, 365, 371, 411, 412, 413, 423, 431, 432,
            445, 446, 452, 454, 455, 462, 464, 465, 466, 503, 506, 516, 523, 526, 532, 546, 565, 606, 612, 624, 627, 631, 632, 654, 662, 664, 703, 712, 723, 731, 732, 734, 743, 754};
    private static final int[] SEPARACIONES = {100, 500, 600, 1600, 5000, 7600, 9400};      // kHz

    /** Las ocho rayas de potencia → vatios, a plena potencia (tablas de Hamlib). En 2 m y 70 cm, las FT-857 y 897 dan 50 y 20 W. */
    private static final double[] W857 = {0, 10, 15, 20, 34, 50, 66, 82, 100}, W817 = {0, .5, .75, 1, 1.7, 2.5, 3.3, 4.1, 5};
    static double vatios(String modelo, int rayas, long hz) {
        int r = Math.min(8, rayas & 15);
        if (modelo.contains("817")) return W817[r];
        return W857[r] * (hz >= 420_000_000L ? .2 : hz >= 140_000_000L ? .5 : 1);
    }

    private final ControlEmisora cat;
    private final JToggleButton[] rep = new JToggleButton[3], tono = new JToggleButton[4];
    private final JToggleButton[] modos = new JToggleButton[4];
    private static final int[] MODO = {0x88, 0x0A, 0x0C, 0x03};      // FM estrecha, DIG, PKT, CW-R
    private JToggleButton bloqueo;
    private JComboBox<String> separacion, ctcss, dcs;
    private JLabel aviso;
    private boolean cargando = false, ultimaRoeAlta = false;
    private int modoVisto = -2;
    private volatile String sitio = "";      // banda y VFO: al cambiar, lo del repetidor y el subtono ya no se sabe
    private String modelo = "";

    YaesuTodoModo(ControlEmisora cat) { this.cat = cat; }

    /** ¿Es la que está en uso, conectada y con su pestaña hecha? */
    boolean enUso() { return separacion != null && cat.catConectado() && vale(ControlEmisora.emisoraActiva()) && RigDirecto.actual != null; }

    // ------------------------------------------------------------------ la pestaña
    JPanel crear(ControlEmisora.EmisoraConfig e) {
        modelo = e.modelo;
        String corto = ControlEmisora.modeloCorto(modelo);
        boolean es817 = modelo.contains("817");
        modoVisto = -2;
        sitio = "";
        ultimaRoeAlta = false;
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBackground(new Color(15, 24, 38));
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(LibroGuardiaUI.TEMA_LINEA), BorderFactory.createEmptyBorder(8, 10, 8, 10)));

        // Repetidores: hacia dónde se mueve la transmisión y cuánto
        JPanel fRep = rejilla(3);
        String[] tr = {"−", "SIMPLEX", "+"};
        String[] ar = {"Repetidor: al transmitir, la frecuencia BAJA lo que ponga en Separación (lo normal en 2 metros)", "Sin repetidor: se transmite en la misma frecuencia que se escucha",
                "Repetidor: al transmitir, la frecuencia SUBE lo que ponga en Separación"};
        for (int i = 0; i < 3; i++) {
            final int n = i;
            rep[i] = boton(tr[i], ar[i]);
            rep[i].addActionListener(x -> { elegir(rep, n); mandarRepetidor(n); });
            fRep.add(rep[i]);
        }
        rep[0].setFont(new Font("Arial", Font.BOLD, 17));
        rep[2].setFont(new Font("Arial", Font.BOLD, 17));
        separacion = lista(null);
        separacion.addItem(SUYA);
        for (int k : SEPARACIONES) separacion.addItem(k + " kHz");
        separacion.addItem("Otra…");
        separacion.setToolTipText("Cuánto se separa la transmisión. En España, 600 kHz en 2 metros y 7600 kHz en 70 centímetros. Si no se elige ninguna, vale la que ya tenga la emisora");
        separacion.addItemListener(x -> { if (x.getStateChange() == ItemEvent.SELECTED && !cargando) separacionElegida(); });

        // Subtono
        JPanel fTono = rejilla(4);
        String[] tt = {"SIN TONO", "TONO", "TONO + SQL", "DCS"};
        String[] at = {"No manda ningún subtono", "CTCSS: manda el subtono al transmitir (lo que piden casi todos los repetidores)",
                "CTCSS: además, el altavoz solo se abre si el que habla lleva ese mismo subtono", "DCS: subtono digital, al transmitir y al recibir"};
        for (int i = 0; i < 4; i++) {
            final int n = i;
            tono[i] = boton(tt[i], at[i]);
            tono[i].addActionListener(x -> { elegir(tono, n); mandarTono(n); });
            fTono.add(tono[i]);
        }
        ctcss = lista("El subtono CTCSS, en Hz");
        for (int t : CTCSS) ctcss.addItem(hz(t));
        ctcss.setSelectedItem(hz(885));
        ctcss.addItemListener(x -> { if (x.getStateChange() == ItemEvent.SELECTED && !cargando && (puesto(tono) == 1 || puesto(tono) == 2)) mandarTono(puesto(tono)); });
        dcs = lista("El código DCS");
        for (int t : DCS) dcs.addItem(String.format("%03d", t));
        dcs.addItemListener(x -> { if (x.getStateChange() == ItemEvent.SELECTED && !cargando && puesto(tono) == 3) mandarTono(3); });

        // Modos que no están en los botones de la pantalla principal, y el bloqueo
        JPanel fModo = rejilla(5);
        String[] tm = {"FM-N", "DIG", "PKT", "CW-R"};
        String[] am = {"FM estrecha. Otra vez: FM normal", "Digitales (el DIG de la emisora: RTTY, PSK… según su menú)", "Packet", "Telegrafía por el otro lado (CW-R)"};
        for (int i = 0; i < 4; i++) {
            final int n = i;
            modos[i] = boton(tm[i], am[i]);
            modos[i].addActionListener(x -> {
                boolean si = modos[n].isSelected();
                int codigo = si ? MODO[n] : n == 0 ? 0x08 : n == 3 ? 0x02 : 0x01;      // al quitarlo: FM, CW o USB
                mandar(tm[n] + (si ? "" : " fuera"), rd -> rd.ordenTodoModo(codigo, 0, 0, 0, 0x07));
            });
            fModo.add(modos[i]);
        }
        if (es817) { modos[0].setEnabled(false); modos[0].putClientProperty("nunca", true); modos[0].setToolTipText("La FT-817 y la 818 no la aceptan por el cable: se pone en la emisora"); }
        bloqueo = boton("LOCK", "Bloquea el dial de la emisora. Si alguna vez dejara de contestar, quita el bloqueo en la propia emisora");
        bloqueo.addActionListener(x -> { boolean si = bloqueo.isSelected(); mandar(si ? "Dial bloqueado" : "Dial libre", rd -> rd.ordenTodoModo(0, 0, 0, 0, si ? 0x00 : 0x80)); });
        fModo.add(bloqueo);

        aviso = new JLabel(" ", SwingConstants.CENTER);
        aviso.setFont(new Font("Arial", Font.BOLD, 13));
        aviso.setForeground(new Color(255, 84, 66));
        JLabel nota = new JLabel("<html><div style='width:" + (LibroGuardiaUI.PANTALLA_PEQUENA ? 235 : 300) + "px'><b>" + corto + " · EN PRUEBAS.</b> &nbsp;El volumen, la potencia, el micrófono y los filtros no pasan por su cable: se manejan en la emisora.</div></html>");
        nota.setFont(new Font("Arial", Font.PLAIN, 11));
        nota.setForeground(new Color(143, 166, 200));

        for (JComponent c : new JComponent[]{ControlEmisora.rotuloSeccion("REPETIDOR (EN FM)"), hueco(3), fRep, hueco(5), conRotulo("Separación", separacion), hueco(12),
                ControlEmisora.rotuloSeccion("SUBTONO (EN FM)"), hueco(3), fTono, hueco(5), dos(conRotulo("CTCSS", ctcss), conRotulo("DCS", dcs)), hueco(12),
                ControlEmisora.rotuloSeccion("MODO Y DIAL"), hueco(3), fModo, hueco(8), aviso, hueco(4), nota}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
            p.add(c);
        }
        p.add(Box.createVerticalGlue());
        habilitar(cat.catConectado());
        return ControlEmisora.conBarra(p);
    }

    private static final String SUYA = "La que tenga la emisora";
    private static JComponent hueco(int n) { return (JComponent) Box.createVerticalStrut(LibroGuardiaUI.PANTALLA_PEQUENA && n > 3 ? n / 2 : n); }      // en pantallas pequeñas, que quepa sin barra
    private static JPanel rejilla(int columnas) { JPanel q = new JPanel(new GridLayout(1, columnas, 4, 0)); q.setOpaque(false); return q; }
    private static JPanel dos(JComponent a, JComponent b) { JPanel q = new JPanel(new GridLayout(1, 2, 12, 0)); q.setOpaque(false); q.add(a); q.add(b); return q; }
    private static JPanel conRotulo(String t, JComponent c) {
        JPanel q = new JPanel(new BorderLayout(8, 0));
        q.setOpaque(false);
        JLabel l = new JLabel(t);
        l.setFont(new Font("Arial", Font.BOLD, 12));
        l.setForeground(LibroGuardiaUI.TEMA_TEXTO);
        q.add(l, BorderLayout.WEST);
        q.add(c, BorderLayout.CENTER);
        return q;
    }
    private static JComboBox<String> lista(String ayuda) {
        JComboBox<String> c = new JComboBox<>();
        EstiloB26.desplegable(c);
        c.setToolTipText(ayuda);
        c.setMaximumRowCount(14);
        return c;
    }
    private JToggleButton boton(String t, String ayuda) {
        JToggleButton b = cat.botonSeleccion(t);
        b.setFont(new Font("Arial", Font.BOLD, t.length() > 8 ? 10 : 11));
        b.setMargin(new Insets(6, 1, 6, 1));
        b.setPreferredSize(new Dimension(40, 30));
        b.setToolTipText(ayuda);
        return b;
    }
    static String hz(int decimas) { return decimas / 10 + "," + decimas % 10; }

    void habilitar(boolean si) {
        if (separacion == null) return;
        for (JToggleButton[] g : new JToggleButton[][]{rep, tono, modos}) for (JToggleButton b : g) b.setEnabled(si && b.getClientProperty("nunca") == null);
        for (JComponent c : new JComponent[]{bloqueo, separacion, ctcss, dcs}) c.setEnabled(si);
        if (!si) { olvidar(); if (bloqueo != null) bloqueo.setSelected(false); verModo(-1); aviso.setText(" "); }
    }

    private static int puesto(JToggleButton[] g) { for (int i = 0; i < g.length; i++) if (g[i] != null && g[i].isSelected()) return i; return -1; }
    private static void elegir(JToggleButton[] g, int n) { for (int i = 0; i < g.length; i++) if (g[i] != null) g[i].setSelected(i == n); }

    // ------------------------------------------------------------------ lo que se manda
    private interface Orden { void a(RigDirecto r); }
    private void mandar(String que, Orden o) {
        cat.enviarOrden(que, rig -> { if (rig instanceof RigDirecto r) o.a(r); });
    }

    private static final int[] HACIA = {0x09, 0x89, 0x49}, SUBTONO = {0x8A, 0x4A, 0x2A, 0x0A};
    private void mandarRepetidor(int n) {
        mandar(n == 1 ? "Simplex" : "Repetidor " + (n == 0 ? "−" : "+"), r -> r.ordenTodoModo(HACIA[n], 0, 0, 0, 0x09));
    }

    /** kHz de la separación elegida; 0 = la que tenga la emisora. */
    private int separacionKhz() {
        String t = String.valueOf(separacion.getSelectedItem());
        return t.endsWith("kHz") ? Integer.parseInt(t.replaceAll("[^0-9]", "")) : 0;
    }
    private String separacionAntes = SUYA;
    private void separacionElegida() {
        if (String.valueOf(separacion.getSelectedItem()).equals("Otra…")) {
            JTextField campo = new JTextField(6);
            ((javax.swing.text.AbstractDocument) campo.getDocument()).setDocumentFilter(new SoloCifras(5));
            EstiloB26.campo(campo);
            JPanel q = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
            q.add(new JLabel("Separación en kHz:"));
            q.add(campo);
            Object[] op = {"Poner", "Cancelar"};
            int n = JOptionPane.showOptionDialog(cat.app, q, "Separación del repetidor", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[0]) == 0 && !campo.getText().isEmpty() ? Integer.parseInt(campo.getText()) : 0;
            if (n < 10) { ponerSeparacion(separacionAntes); return; }
            ponerSeparacion(n / 10 * 10 + " kHz");      // la emisora la guarda de 10 en 10 kHz
        }
        separacionAntes = String.valueOf(separacion.getSelectedItem());
        mandarSeparacion();
    }
    private void ponerSeparacion(String t) {
        cargando = true;
        if (((DefaultComboBoxModel<String>) separacion.getModel()).getIndexOf(t) < 0) separacion.insertItemAt(t, separacion.getItemCount() - 1);
        separacion.setSelectedItem(t);
        separacionAntes = t;
        cargando = false;
    }
    private void mandarSeparacion() {
        int k = separacionKhz();
        if (k > 0) mandar("Separación " + k + " kHz", r -> r.ordenTodoModo(RigDirecto.dosCifras(k / 1000), RigDirecto.dosCifras(k % 1000 / 10), 0, 0, 0xF9));      // 7600 kHz = 07 60 00 00
    }

    /** Primero qué tono es y luego que lo use (el mismo al transmitir y al recibir). */
    private void mandarTono(int n) {
        int c = CTCSS[Math.max(0, ctcss.getSelectedIndex())], d = DCS[Math.max(0, dcs.getSelectedIndex())];
        String que = switch (n) { case 0 -> "Sin subtono"; case 1 -> "Subtono " + hz(c) + " Hz"; case 2 -> "Subtono " + hz(c) + " Hz y squelch"; default -> "DCS " + String.format("%03d", d); };
        mandar(que, r -> {
            int v = n == 3 ? d : c, a = RigDirecto.dosCifras(v / 100), b = RigDirecto.dosCifras(v % 100);
            if (n > 0) r.ordenTodoModo(a, b, a, b, n == 3 ? 0x0C : 0x0B);
            r.ordenTodoModo(SUBTONO[n], 0, 0, 0, 0x0A);
        });
    }

    // ------------------------------------------------------------------ para «Ajustes» y «Memorias»: {lo que se guarda, cómo se dice}
    /** Lo que se le ha puesto a la emisora («-;600;T;885» → «−600 kHz · 88,5 Hz»), o null si no se sabe nada. */
    String[] ahora() {
        if (!enUso()) return null;
        int r = puesto(rep), t = puesto(tono);
        if (r < 0 && t < 0) return null;
        int k = separacionKhz();
        String cod = (r < 0 ? "" : "-S+".charAt(r)) + ";" + (r == 0 || r == 2 ? k : 0) + ";" + (t < 0 ? "" : "NTQD".charAt(t)) + ";" + (t == 1 || t == 2 ? CTCSS[ctcss.getSelectedIndex()] : t == 3 ? DCS[dcs.getSelectedIndex()] : 0);
        return new String[]{cod, decir(cod)};
    }
    static String decir(String cod) {
        String[] c = cod.split(";", -1);
        if (c.length != 4) return "";
        String r = switch (c[0]) { case "-", "+" -> (c[0].equals("-") ? "−" : "+") + (c[1].equals("0") ? " (la suya)" : c[1] + " kHz"); case "S" -> "simplex"; default -> ""; };
        String t = switch (c[2]) { case "T" -> hz(Integer.parseInt(c[3])) + " Hz"; case "Q" -> hz(Integer.parseInt(c[3])) + " Hz + SQL"; case "D" -> "DCS " + String.format("%03d", Integer.parseInt(c[3])); case "N" -> r.equals("simplex") ? "" : "sin tono"; default -> ""; };
        return r.isEmpty() || t.isEmpty() ? r + t : r + " · " + t;
    }
    /** Pone en la emisora lo guardado (la pestaña lo enseña también). */
    void poner(String cod) {
        String[] c = cod.split(";", -1);
        if (c.length != 4 || !enUso()) return;
        try {
            sitio = donde(RigDirecto.actual);      // en la banda en la que está ahora
            int r = c[0].isEmpty() ? -1 : "-S+".indexOf(c[0]), t = c[2].isEmpty() ? -1 : "NTQD".indexOf(c[2]), k = Integer.parseInt(c[1]), v = Integer.parseInt(c[3]);
            cargando = true;
            if (t == 1 || t == 2) ctcss.setSelectedItem(hz(v));
            if (t == 3) dcs.setSelectedItem(String.format("%03d", v));
            cargando = false;
            if (r >= 0) {
                if (k > 0) { ponerSeparacion(k + " kHz"); mandarSeparacion(); }
                elegir(rep, r);
                mandarRepetidor(r);
            }
            if (t >= 0) { elegir(tono, t); mandarTono(t); }
        } catch (NumberFormatException estropeado) { cargando = false; }
    }

    // ------------------------------------------------------------------ lo que llega (hilo de lectura)
    private long visto = 0;
    /** Señal, potencia y ROE; y si ha cambiado de modo, de banda o de VFO. */
    void medir(RigDirecto r, MedidoresEmisora m, boolean tx) {
        long cuando = r.estadoMs;
        if (cuando != visto) {
            visto = cuando;
            if (tx && r.estadoTx >= 0) {
                int b = r.estadoTx;
                boolean alta = (b & 0x40) != 0;
                m.potenciaAprox(vatios(modelo, b, r.getInt("Freq")));
                m.roeAlta(alta);
                if (alta != ultimaRoeAlta) roe(alta);
            } else if (!tx && r.estadoRx >= 0) {
                int s = r.estadoRx & 15;      // 0 a 9 = S0 a S9; de A a F, de 10 en 10 dB por encima
                m.senal(s);
                cat.ultimaSenal = s;
            }
        }
        if (!tx && ultimaRoeAlta) roe(false);
        int mo = r.modoByte;
        String donde = donde(r);
        if (mo != modoVisto || !donde.equals(sitio)) {
            modoVisto = mo;
            boolean otro = !donde.equals(sitio) && !sitio.isEmpty();
            sitio = donde;
            SwingUtilities.invokeLater(() -> { verModo(mo); if (otro) olvidar(); });
        }
    }
    private static String donde(RigDirecto r) { return r == null ? "" : ClustersDX.banda(r.getInt("Freq")) + r.vfoEsB(); }
    private void roe(boolean alta) {
        ultimaRoeAlta = alta;
        SwingUtilities.invokeLater(() -> {
            if (aviso != null) aviso.setText(alta ? "ROE ALTA: deja de transmitir y mira la antena" : " ");
            if (alta) cat.decirEstado("ROE ALTA: deja de transmitir y mira la antena", false);
        });
    }
    private void verModo(int b) {
        if (modos[0] == null) return;
        for (int i = 0; i < 4; i++) modos[i].setSelected(b >= 0 && (i == 0 ? b == 0x88 : (b & 0x7F) == MODO[i]));      // el bit 7 dice que lleva el filtro estrecho
    }
    /** En otra banda o en el otro VFO la emisora pone lo que tenga guardado: no se sabe. */
    private void olvidar() {
        elegir(rep, -1);
        elegir(tono, -1);
        ponerSeparacion(SUYA);
    }

    /** Solo cifras. */
    private static final class SoloCifras extends javax.swing.text.DocumentFilter {
        private final int maximo;
        SoloCifras(int maximo) { this.maximo = maximo; }
        @Override public void insertString(FilterBypass fb, int o, String t, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException { replace(fb, o, 0, t, a); }
        @Override public void replace(FilterBypass fb, int o, int n, String t, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException {
            String x = t == null ? "" : t.replaceAll("[^0-9]", "");
            int cabe = maximo - (fb.getDocument().getLength() - n);
            super.replace(fb, o, n, x.length() > cabe ? x.substring(0, Math.max(0, cabe)) : x, a);
        }
    }
}
