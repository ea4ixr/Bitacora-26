// 2.49: pestaña de las Yaesu todo modo (pedida por Javier, 25-dic-2026).
import java.awt.*;
import java.awt.event.ItemEvent;
import java.util.*;
import java.util.List;
import javax.swing.*;

/**
 * FT-817, 818, 857 y 897, con conexión directa. Por su cable solo se manda lo que dice su manual CAT (bloques de 5 bytes): frecuencia, modo, VFO, SPLIT, RIT, PTT,
 * repetidores, subtonos, bloqueo del dial y leer la señal, la potencia y el aviso de ROE alta. El volumen, la potencia, el micrófono y los filtros no se pueden cambiar.
 * Formatos contrastados con el manual de la FT-857, con Hamlib y con la biblioteca de stdevPavelmc para la FT-817. En la memoria interna de la emisora no se escribe nunca.
 *
 * La emisora no dice si tiene puesto un repetidor o un subtono: aquí se enseña lo que se le ha mandado y, al cambiar de banda o de VFO, nada (ella pone lo suyo).
 *
 * 2.57 (Javier): la FT-857 y la 897 sí dejan leer su memoria (Memoria857): se enseña lo que tienen puesto, sus menús y sus memorias. Solo leer: lo que no
 * sale en el manual se cambia en la emisora.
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
        nota = new JLabel("<html><div style='width:" + (LibroGuardiaUI.PANTALLA_PEQUENA ? 235 : 300) + "px'><b>" + corto + " · EN PRUEBAS.</b> &nbsp;El volumen, la potencia, el micrófono y los filtros no pasan por su cable: se manejan en la emisora.</div></html>");
        nota.setFont(new Font("Arial", Font.PLAIN, 11));
        nota.setForeground(new Color(143, 166, 200));

        JComponent[] repetidores = {ControlEmisora.rotuloSeccion("REPETIDOR (EN FM)"), hueco(3), fRep, hueco(5), conRotulo("Separación", separacion), hueco(12),
                ControlEmisora.rotuloSeccion("SUBTONO (EN FM)"), hueco(3), fTono, hueco(5), dos(conRotulo("CTCSS", ctcss), conRotulo("DCS", dcs))};
        chivatos.clear();
        abren.clear();
        potencia = micro = compresor = null;
        if (Memoria857.vale(modelo)) {      // 2.57: dos hojas: lo que tiene puesto, y lo de FM
            corto = Memoria857.nombre(modelo);
            String ab = "<html><div style='width:" + (LibroGuardiaUI.PANTALLA_PEQUENA ? 235 : 300) + "px'><b>" + corto + (RigDirecto.probada(modelo) ? "." : " · EN PRUEBAS.") + "</b> &nbsp;";
            notas = new String[]{ab + "Los números y las luces solo se ven: se cambian en la emisora. Deja el ratón encima y te digo cómo.</div></html>",
                    ab + "Esto sí se cambia desde aquí. Si lo cambias en la emisora, aquí se ve a los pocos segundos.</div></html>",
                    ab + "Esta emisora no deja leer lo que tiene puesto: míralo en ella.</div></html>"};
            JPanel uno = columna(datos(), hueco(8), ControlEmisora.rotuloSeccion("ENCENDIDO Y APAGADO"), hueco(3), chivatos(), hueco(9), ControlEmisora.rotuloSeccion("MODO Y DIAL"), hueco(3), fModo,
                    hueco(9), ventanas(corto), hueco(5), repetirCq());
            JPanel dosHojas = new JPanel(hojas), arriba = rejilla(2);
            dosHojas.setOpaque(false);
            dosHojas.add(uno, "0");
            dosHojas.add(columna(repetidores), "1");
            String[] t = {"LO QUE TIENE PUESTO", "REPETIDOR Y SUBTONO"};
            for (int i = 0; i < 2; i++) {
                final int n = i;
                hoja[i] = boton(t[i], i == 0 ? "Lo que tiene puesto la emisora ahora" : "Para los repetidores, en FM");
                hoja[i].setPreferredSize(new Dimension(40, 26));
                hoja[i].addActionListener(x -> { LibroGuardiaUI.ConfigApp.putInt("FT857_HOJA", n); verHoja(dosHojas, n); });
                arriba.add(hoja[i]);
            }
            verHoja(dosHojas, LibroGuardiaUI.ConfigApp.getInt("FT857_HOJA", 0) == 1 ? 1 : 0);
            apilar(p, arriba, hueco(9), dosHojas, hueco(4), aviso, hueco(3), nota);
        } else {
            apilar(p, repetidores);
            apilar(p, hueco(12), ControlEmisora.rotuloSeccion("MODO Y DIAL"), hueco(3), fModo, hueco(8), aviso, hueco(4), nota);
        }
        p.add(Box.createVerticalGlue());
        habilitar(cat.catConectado());
        return ControlEmisora.conBarra(p);
    }

    // ------------------------------------------------------------------ 2.57: lo que tienen puesto la FT-857 y la 897
    private final CardLayout hojas = new CardLayout();
    private final JToggleButton[] hoja = new JToggleButton[2];
    private JLabel potencia, micro, compresor;
    private final Map<String, Chivato> chivatos = new LinkedHashMap<>();
    private JLabel nota;
    private String[] notas;
    private void verHoja(JPanel p, int n) { elegir(hoja, n); hojas.show(p, String.valueOf(n)); ponerNota(); }
    private void ponerNota() {
        RigDirecto r = RigDirecto.actual;
        nota.setText(notas[hoja[1].isSelected() ? 1 : r != null && r.seLee < 0 ? 2 : 0]);
        nota.setMaximumSize(new Dimension(Integer.MAX_VALUE, nota.getPreferredSize().height));
    }

    private static void apilar(JPanel p, JComponent... cs) {
        for (JComponent c : cs) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
            p.add(c);
        }
    }
    private static JPanel columna(JComponent... cs) {
        JPanel q = new JPanel();
        q.setLayout(new BoxLayout(q, BoxLayout.Y_AXIS));
        q.setOpaque(false);
        apilar(q, cs);
        q.add(Box.createVerticalGlue());
        return q;
    }

    private JPanel datos() {
        JPanel q = rejilla(3);
        q.add(dato("POTENCIA", potencia = new JLabel("–"), menu(75, "Los vatios a los que transmite en esta banda")));
        q.add(dato("MICRÓFONO", micro = new JLabel("–"), "<html>La ganancia del micrófono en este modo, de 0 a 100.<br>Se cambia en la emisora con sus menús: 081 en SSB, 005 en AM, 051 en FM y 037 en DIG.</html>"));
        q.add(dato("COMPRESOR", compresor = new JLabel("–"), "<html>El compresor de voz (PROC) y su fuerza, de 0 a 100. " + fila("C", "STO · RCL · PROC") + "<br>La fuerza, en el menú 074.</html>"));
        return q;
    }
    private static JPanel dato(String nombre, JLabel valor, String ayuda) {
        JPanel q = new JPanel(new BorderLayout(0, 0));
        q.setBackground(new Color(11, 16, 24));
        q.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(43, 57, 80)), BorderFactory.createEmptyBorder(3, 8, 3, 8)));
        JLabel t = new JLabel(nombre);
        t.setFont(new Font("Arial", Font.BOLD, 9));
        t.setForeground(new Color(111, 134, 171));
        valor.setFont(new Font("Arial", Font.BOLD, 17));
        valor.setForeground(LibroGuardiaUI.TEMA_AMBAR);
        q.add(t, BorderLayout.NORTH);
        q.add(valor, BorderLayout.CENTER);
        for (JComponent c : new JComponent[]{q, t, valor}) c.setToolTipText(ayuda);
        return q;
    }
    private static String menu(int n, String que) { return "<html>" + que + ".<br>Se cambia en la emisora: mantén FUNC un segundo, SELECT hasta el " + String.format("%03d", n) + ", rueda grande, y mantén FUNC un segundo para guardarlo.</html>"; }
    private static String fila(String tecla, String cual) { return "Se cambia en la emisora:<br>pulsa FUNC, gira SELECT hasta la fila <b>" + cual + "</b> y pulsa <b>" + tecla + "</b>."; }

    private JPanel chivatos() {
        String[][] t = {{"AGC", "Iguala el volumen de las señales fuertes y las flojas", "B", "NB · AGC"}, {"NB", "Quita los chasquidos de motores y chispas", "A", "NB · AGC"},
                {"DNR", "Quitarruidos del DSP", "A", "DNR · DNF · DBF"}, {"DNF", "Quita los pitidos (notch automático del DSP)", "B", "DNR · DNF · DBF"}, {"DBF", "Filtro estrecho del DSP para CW", "C", "DNR · DNF · DBF"},
                {"IPO", "Quita el amplificador de entrada, para señales muy fuertes", "A", "IPO · ATT · NAR"}, {"ATT", "Atenuador: baja todo lo que entra", "B", "IPO · ATT · NAR"},
                {"VOX", "Transmite solo al hablar", "C", "RPT · REV · VOX"}, {"BK", "En CW, transmite al tocar la llave", "B", "SPOT · BK · KYR"}, {"KYR", "Manipulador electrónico de CW", "C", "SPOT · BK · KYR"}};
        JPanel q = new JPanel(new GridLayout(2, 5, 4, 4));
        q.setOpaque(false);
        for (String[] x : t) {
            Chivato ch = new Chivato(x[0], "<html><b>" + x[0] + "</b>: " + x[1] + ".<br>" + fila(x[2], x[3]) + "</html>");
            chivatos.put(x[0], ch);
            q.add(ch);
        }
        return q;
    }
    /** Una lucecita con su nombre: encendida, apagada o sin saberse. No es un botón. */
    private static final class Chivato extends JLabel {
        private int esta = -1;
        Chivato(String t, String ayuda) {
            super(t, SwingConstants.CENTER);
            setFont(new Font("Arial", Font.BOLD, 11));
            setPreferredSize(new Dimension(40, 21));
            setToolTipText(ayuda);
            ver(-2);
        }
        void ver(int n) {
            if (n == esta) return;
            esta = n;
            setForeground(n == 1 ? new Color(20, 24, 32) : new Color(96, 113, 142));
            repaint();
        }
        boolean encendido() { return esta == 1; }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(esta == 1 ? LibroGuardiaUI.TEMA_AMBAR : new Color(17, 24, 36));
            g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 8, 8);
            g.setColor(esta == 1 ? LibroGuardiaUI.TEMA_AMBAR : new Color(43, 57, 80));
            g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 8, 8);
            g.dispose();
            super.paintComponent(g0);
        }
    }

    private JPanel ventanas(String corto) {
        JPanel q = rejilla(2);
        JButton a = cat.botonCtrl("Sus menús…"), b = cat.botonCtrl("Sus memorias…");
        a.setToolTipText("Los 91 menús de la " + corto + ", en castellano, con lo que tiene puesto. Solo se ven");
        b.setToolTipText("Las memorias guardadas en la " + corto + ", para añadirlas a las de Bitácora 26");
        a.addActionListener(e -> VentanasFt857.menus(cat.app));
        b.addActionListener(e -> VentanasFt857.memorias(cat.app));
        for (JButton x : new JButton[]{a, b}) { x.setFont(new Font("Arial", Font.BOLD, 12)); x.setPreferredSize(new Dimension(40, 28)); abren.add(x); q.add(x); }
        return q;
    }
    private final List<JButton> abren = new ArrayList<>();
    /** 2.58: llamar CQ con la voz grabada en el ordenador: estas emisoras no tienen memorias de voz. */
    private JPanel repetirCq() {
        JButton g = cat.botonCtrl("GRABAR VOZ…");
        g.setToolTipText("Grabar tu voz con el micrófono del ordenador, para repetir CQ. No transmite");
        g.addActionListener(e -> VozPc.abrir(cat.app));
        JPanel f = cat.filaExtras(true, g);
        for (Component c : f.getComponents()) if (c instanceof JButton b && b.getText().equals("REPETIR CQ")) { b.setToolTipText("Llama con tu voz grabada en el ordenador, escucha unos segundos y vuelve a llamar"); abren.add(b); }
        return f;
    }

    private int versionVista = -1;
    private String repVisto = null;      // lo último que se ha leído del repetidor: si no cambia, se respeta lo que haya elegido el usuario
    private volatile long tocadoMs = 0;
    /** Pinta lo que la emisora tiene puesto. En el hilo de la pantalla. */
    private void verDentro(RigDirecto r) {
        if (potencia == null || r == null || !cat.catConectado()) return;
        Memoria857 x = r.dentro;
        boolean si = r.leeDentro();
        int w = si ? x.vatios(r.getInt("Freq")) : -1, mi = si ? x.micro(r.modoByte) : -1, pr = si ? x.bits(0xA9, 1, 1) : -1, fu = si ? x.bits(0x9A, 0, 7) : -1;
        potencia.setText(w < 0 ? "–" : w + " W");
        micro.setText(mi < 0 ? "–" : String.valueOf(mi));
        compresor.setText(pr < 0 ? "–" : pr == 0 ? "NO" : fu < 0 ? "SÍ" : String.valueOf(fu));
        int s = si && x.enVfo() ? x.sitio(r.vfoEsB()) : -1;
        if (!Memoria857.cuadra(s, r.getInt("Freq"))) s = -1;
        int[] v = !si ? null : new int[]{x.bits(0xA8, 5, 1), x.bits(0x6A, 5, 1), x.bits(0xA8, 1, 1), x.bits(0xA8, 0, 1), x.bits(0xA8, 2, 2) < 0 ? -1 : x.bits(0xA8, 2, 2) == 0 ? 0 : 1,
                s < 0 ? -1 : x.bits(s + 2, 5, 1), s < 0 ? -1 : x.bits(s + 2, 4, 1), x.bits(0x6B, 7, 1), x.bits(0x6B, 5, 1), x.bits(0x6B, 4, 1)};
        int i = 0;
        for (Chivato ch : chivatos.values()) { ch.ver(v == null ? -1 : v[i]); i++; }
        ponerNota();
        if (!si) return;
        int lock = x.bits(0x6A, 6, 1);      // al revés: 0 es bloqueado
        if (lock >= 0 && System.currentTimeMillis() - tocadoMs > 2500) bloqueo.setSelected(lock == 0);
        // El repetidor y el subtono: solo en FM, y solo cuando cambian en la emisora
        int mo = r.modoByte & 0x7F;
        String rep = mo == 0x08 || mo == 0x0C ? x.repetidor(s) : null;
        if (rep == null || rep.equals(repVisto) || System.currentTimeMillis() - tocadoMs < 2500) return;
        repVisto = rep;
        ensenar(rep);
    }
    /** Lo pone en los botones, sin mandar nada a la emisora. */
    private void ensenar(String cod) {
        String[] c = cod.split(";", -1);
        int rp = c[0].isEmpty() ? -1 : "-S+".indexOf(c[0]), t = c[2].isEmpty() ? -1 : "NTQD".indexOf(c[2]), k = Integer.parseInt(c[1]), v = Integer.parseInt(c[3]);
        cargando = true;
        if (t == 1 || t == 2) ctcss.setSelectedItem(hz(v));
        if (t == 3) dcs.setSelectedItem(String.format("%03d", v));
        cargando = false;
        ponerSeparacion(k > 0 ? k + " kHz" : SUYA);
        elegir(rep, rp);
        elegir(tono, t);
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
        for (JButton b : abren) b.setEnabled(si);
        if (!si && potencia != null) { for (JLabel l : new JLabel[]{potencia, micro, compresor}) l.setText("–"); for (Chivato ch : chivatos.values()) ch.ver(-1); versionVista = -1; }
        if (!si) { olvidar(); if (bloqueo != null) bloqueo.setSelected(false); verModo(-1); aviso.setText(" "); }
    }

    private static int puesto(JToggleButton[] g) { for (int i = 0; i < g.length; i++) if (g[i] != null && g[i].isSelected()) return i; return -1; }
    private static void elegir(JToggleButton[] g, int n) { for (int i = 0; i < g.length; i++) if (g[i] != null) g[i].setSelected(i == n); }

    // ------------------------------------------------------------------ lo que se manda
    private interface Orden { void a(RigDirecto r); }
    private void mandar(String que, Orden o) {
        tocadoMs = System.currentTimeMillis();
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
    private int roeVista = -1;
    private boolean atascada = false;
    /** 2.57: se le ha dicho que deje de transmitir y no lo ha hecho. */
    private void atascada(boolean si) {
        atascada = si;
        String t = "SIGUE TRANSMITIENDO: suelta el micro";
        SwingUtilities.invokeLater(() -> {
            if (aviso != null) aviso.setText(si ? t : " ");
            if (si) cat.decirEstado(t + " o apaga la emisora", false);
        });
    }
    /** Señal, potencia y ROE; y si ha cambiado de modo, de banda o de VFO. */
    void medir(RigDirecto r, MedidoresEmisora m, boolean tx) {
        long cuando = r.estadoMs;
        if (cuando != visto) {
            visto = cuando;
            if (tx && r.estadoTx >= 0) {
                int b = r.estadoTx, d = r.medidasTx, rayas = d < 0 ? b & 15 : d >> 12 & 15;
                boolean alta = (b & 0x40) != 0;
                m.potenciaAprox(vatios(modelo, rayas, r.getInt("Freq")));
                if (d >= 0) {      // 2.57: FT-857 y 897: además, la ROE, el ALC y la modulación
                    if (rayas > 0) roeVista = d >> 4 & 15;      // callado, en banda lateral, no sale potencia y no hay ROE que medir: se queda la última
                    m.alcRayas(d >> 8 & 15);
                    m.modRayas(d & 15);
                }
                if (alta || d < 0) m.roeAlta(alta);
                else if (roeVista >= 0) m.roeSaltos(roeVista);
                if (alta != ultimaRoeAlta) roe(alta);
            } else if (!tx && r.estadoRx >= 0) {
                int s = r.estadoRx & 15;      // 0 a 9 = S0 a S9; de A a F, de 10 en 10 dB por encima
                m.senal(s);
                cat.ultimaSenal = s;
            }
        }
        if (!tx && ultimaRoeAlta) roe(false);
        if (!tx) roeVista = -1;
        if (r.noSuelta() != atascada) atascada(!atascada);
        if (!tx) AvisoPotencia.enBanda(r);      // 2.57
        int ve = r.dentro.version * 31 + r.modoByte + r.seLee * 7 + (int) r.getInt("Freq") / 1_000_000 * 1009;
        if (potencia != null && ve != versionVista) { versionVista = ve; SwingUtilities.invokeLater(() -> verDentro(r)); }
        int mo = r.modoByte;
        String donde = donde(r);
        if (mo != modoVisto || !donde.equals(sitio)) {
            modoVisto = mo;
            boolean otro = !donde.equals(sitio) && !sitio.isEmpty();
            sitio = donde;
            SwingUtilities.invokeLater(() -> { verModo(mo); if (otro) { olvidar(); verDentro(r); } });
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
        repVisto = null;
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
