// 2.58: mensajes de voz grabados en el ordenador, para «Repetir CQ» con las emisoras que no tienen memorias de voz (pedido por Javier, 27-dic-2026).
import digitales.EmisorDigitales;
import digitales.MotorDigitales;
import digitales.PttSerie;

import javax.sound.sampled.*;
import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Se graban con el micrófono del ordenador (CH 1 a CH 5, en Documentos\Libro de Guardia\voz) y salen por la tarjeta de sonido de la emisora, con el PTT
 * que tengan puesto los ajustes de DIGITALES. Vale para todas las emisoras: el camino del sonido es el mismo que el de FT8.
 * Las «todo modo» (FT-857…) solo cogen el sonido del conector DATA en el modo DIG, y otras Yaesu en DATA: se pasa a él para llamar y se vuelve al de
 * antes para escuchar y contestar con el micro. En la FT-857 y la 897, lo que hace el DIG depende de sus menús 036, 038 y 039, que aquí solo se leen.
 */
final class VozPc extends JDialog {
    static final int FS = MotorDigitales.FS, SEGUNDOS = 20;
    private static final int PM_SSB_U = RigDirecto.PM_SSB_U, PM_SSB_L = RigDirecto.PM_SSB_L;

    // ------------------------------------------------------------------ los archivos
    static File archivo(int n) {
        File d = new File(System.getProperty("user.home"), "Documents" + File.separator + CarpetaDatos.NOMBRE + File.separator + "voz");
        d.mkdirs();
        return new File(d, "cq" + n + ".wav");
    }
    static boolean grabado(int n) { return archivo(n).length() > 1000; }

    private static void guardar(int n, float[] x) throws Exception {
        byte[] b = new byte[x.length * 2];
        for (int i = 0; i < x.length; i++) { int v = Math.round(Math.max(-1, Math.min(1, x[i])) * 32767); b[2 * i] = (byte) v; b[2 * i + 1] = (byte) (v >> 8); }
        AudioSystem.write(new AudioInputStream(new ByteArrayInputStream(b), new AudioFormat(FS, 16, 1, true, false), x.length), AudioFileFormat.Type.WAVE, archivo(n));
    }
    static float[] leer(int n) throws Exception {
        try (AudioInputStream a = AudioSystem.getAudioInputStream(archivo(n))) {
            byte[] b = a.readAllBytes();
            float[] x = new float[b.length / 2];
            for (int i = 0; i < x.length; i++) x[i] = (short) ((b[2 * i] & 0xFF) | (b[2 * i + 1] << 8)) / 32767f;
            return x;
        }
    }

    /** Quita el silencio de delante y de detrás y deja el pico al 90 %. null = no se ha oído nada. */
    static float[] arreglar(float[] x) {
        double media = 0;
        for (float v : x) media += v;
        media /= Math.max(1, x.length);
        float pico = 0;
        for (int i = 0; i < x.length; i++) { x[i] -= (float) media; pico = Math.max(pico, Math.abs(x[i])); }
        if (pico < 200 / 32767f) return null;
        int a = 0, b = x.length - 1;
        while (a < b && Math.abs(x[a]) < pico * 0.06f) a++;
        while (b > a && Math.abs(x[b]) < pico * 0.06f) b--;
        a = Math.max(0, a - FS / 8);
        b = Math.min(x.length, b + FS / 5);
        if (b - a < FS / 2) return null;
        float[] y = new float[b - a];
        for (int i = 0; i < y.length; i++) y[i] = x[a + i] * 0.9f / pico;
        return y;
    }

    // ------------------------------------------------------------------ transmitir
    private static volatile boolean ocupada = false, cortar = false;
    private static volatile boolean hablando = false;
    private static volatile String fallo = null;
    static String modelo() { ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva(); return e == null ? "" : e.modelo; }
    private static String claveDatos() { ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva(); return "VOZ_PC_DATA" + (e == null ? "" : "_" + AudioEmisora.clave(e)); }
    /** ¿Hay que pasar a DIG o DATA para llamar? En las «todo modo», sí; en las demás Yaesu, si FT8 lo hace; en el resto el sonido entra en LSB y USB. */
    static boolean porDatos() {
        String m = modelo();
        if (!sePuedeDatos()) return false;
        String deFabrica = RigDirecto.todoModo(m) || "DATOS".equals(LibroGuardiaUI.ConfigApp.get("DIGITALES_MODO_TX", "USB")) ? "1" : "0";
        return "1".equals(LibroGuardiaUI.ConfigApp.get(claveDatos(), deFabrica));
    }
    private static boolean sePuedeDatos() { return modelo().startsWith("Yaesu"); }
    /** Desde que se pide transmitir hasta que la emisora suelta. */
    static boolean hablando() { return hablando; }

    // el PTT: el de DIGITALES (CAT, VOX, o RTS o DTR de un puerto)
    private static PttSerie serie;
    private static synchronized void ptt(ControlEmisora cat, boolean si) throws Exception {
        String metodo = LibroGuardiaUI.ConfigApp.get("DIGITALES_PTT", "CAT"), puerto = LibroGuardiaUI.ConfigApp.get("DIGITALES_PTT_PUERTO", "");
        if ("VOX".equals(metodo)) return;
        if (!"RTS".equals(metodo) && !"DTR".equals(metodo)) { cat.pttDigitales(si); return; }
        boolean rts = "RTS".equals(metodo);
        if (serie == null || !serie.es(puerto, rts)) {
            if (serie != null) serie.close();
            serie = null;
            if (!si) return;
            serie = new PttSerie(puerto, rts);
        }
        serie.poner(si);
    }
    static synchronized void cerrarPtt() { if (serie != null) { serie.close(); serie = null; } }
    /** Mientras llama (y hasta que la emisora ha vuelto a su modo) ni el modo ni el dial que se leen son los del operador. */
    static boolean ocupada() { return ocupada; }
    static String fallo() { return fallo; }
    static void cortar() { cortar = true; }

    /** Por qué no se puede llamar con ese mensaje, o null. */
    static String porQueNo(ControlEmisora cat, int n) {
        if (ocupada) return "Todavía está acabando la llamada de antes";
        if (!grabado(n)) return "CH " + n + " está sin grabar. Pulsa «Grabar…»";
        if (AudioEmisora.salida().isEmpty()) return "Elige la salida de sonido de la emisora en Mi Estación → Audio";
        if (!porDatos()) return null;
        int mo = modoAhora(cat);
        if (mo != PM_SSB_L && mo != PM_SSB_U) return "Pon la emisora en LSB o en USB";
        if (!Memoria857.vale(modelo()) || !(RigDirecto.actual instanceof RigDirecto rd)) return null;
        int dig = rd.dentro.bits(0x78, 5, 3);      // menú 038: 2 PSK31-L, 3 PSK31-U, 4 USER-L, 5 USER-U
        if (dig >= 0 && dig != (mo == PM_SSB_L ? 4 : 5) && dig != (mo == PM_SSB_L ? 2 : 3))
            return "En la emisora, pon el menú 038 (DIG MODE) en " + (mo == PM_SSB_L ? "USER-L" : "USER-U") + " y guárdalo";
        for (int[] m : new int[][]{{0x82, 36}, {0x80, 39}}) {
            Integer v = rd.dentro.dieces(m[0], 2);
            if (v != null && v != 0) return "En la emisora, pon a 0 el menú 0" + m[1] + (m[1] == 36 ? " (DIG DISP)" : " (DIG SHIFT)") + " y guárdalo";
        }
        return null;
    }

    static void mirarMenus() { if (RigDirecto.actual instanceof RigDirecto rd && rd.leeDentro()) rd.pedirDentro(0x78, 0x80, 0x82); }

    private static int modoAhora(ControlEmisora cat) { return RigDirecto.actual instanceof RigDirecto rd ? rd.getInt("Mode") : cat.modoCrudo; }

    static void transmitir(ControlEmisora cat, int n) {
        ocupada = true;
        cortar = false;
        fallo = null;
        int antes = modoAhora(cat);
        boolean seSabe = RigDirecto.todoModo(modelo());      // estas dicen siempre si transmiten: si no se las ve, es que no ha entrado
        boolean datos = porDatos();
        String salida = AudioEmisora.salida(), canal = AudioEmisora.canalSalida();
        double amp = Math.pow(10, (AudioEmisora.nivelTx() - 100) * 0.4 / 20) * 32000;
        Thread t = new Thread(() -> {
            EmisorDigitales.Altavoz sale = null;
            boolean ptt = false;
            try {
                float[] x = leer(n);
                sale = EmisorDigitales.abrirAltavoz(salida);
                int fs = sale.tasa(), canales = sale.canales();
                x = EmisorDigitales.remuestrear(x, fs);
                if (datos) { cat.modoParaVoz(RigDirecto.todoModo(modelo()) || antes == PM_SSB_U ? RigDirecto.PM_DIG_U : RigDirecto.PM_DIG_L); Thread.sleep(200); }
                if (cortar) return;
                ptt(cat, true);
                ptt = hablando = true;
                long desde = System.currentTimeMillis(), callada = 0;
                boolean visto = false;
                while (!cortar && !(visto = cat.seLeVeTransmitir()) && System.currentTimeMillis() - desde < 1200) Thread.sleep(20);
                if (!visto && !cortar && seSabe) { fallo = "La emisora no transmite"; return; }
                Thread.sleep(150);
                int trozo = fs / 20;
                byte[] b = new byte[trozo * canales * 2];
                for (int i = 0; i < x.length && !cortar; i += trozo) {
                    if (!visto) visto = cat.seLeVeTransmitir();
                    else if (cat.seLeVeTransmitir()) callada = 0;      // la han cortado en la emisora o con SEND: no se sigue hablando sola
                    else if (callada == 0) callada = System.currentTimeMillis();
                    else if (System.currentTimeMillis() - callada > 700) break;
                    int k = Math.min(trozo, x.length - i);
                    for (int j = 0; j < k; j++) {
                        int v = (int) Math.round(Math.max(-1, Math.min(1, x[i + j])) * amp);
                        for (int c = 0; c < canales; c++) {
                            int s = canales == 2 && ("IZQ".equals(canal) && c == 1 || "DCHA".equals(canal) && c == 0) ? 0 : v, o = (j * canales + c) * 2;
                            b[o] = (byte) s;
                            b[o + 1] = (byte) (s >> 8);
                        }
                    }
                    sale.escribir(b, k * canales * 2);
                }
                sale.terminar(!cortar);
                sale = null;
            } catch (Exception e) {
                fallo = "No se puede mandar el sonido: " + e.getMessage();
            } finally {
                if (sale != null) try { sale.terminar(false); } catch (Exception ignored) { }
                if (ptt) try {
                    ptt(cat, false);
                    long t0 = System.currentTimeMillis();      // hasta que se ve que ha soltado
                    do Thread.sleep(60); while (cat.catConectado() && System.currentTimeMillis() - t0 < 4000 && (System.currentTimeMillis() - t0 < 300 || cat.seLeVeTransmitir()));
                } catch (Exception ignored) { }
                hablando = false;
                cat.finDeVoz();
                if (datos) volver(cat, antes);
                ocupada = false;
            }
        }, "VozPc");
        t.setDaemon(true);
        t.start();
    }

    /** Otra vez en LSB o USB, para escuchar y contestar con el micro. Si la emisora no lo coge a la primera (mientras transmite no hace caso), se repite. */
    private static void volver(ControlEmisora cat, int antes) {
        try {
            for (int i = 0; i < 4 && cat.catConectado(); i++) {
                cat.modoParaVoz(antes);
                for (int k = 0; k < 15; k++) { Thread.sleep(100); if (k > 3 && !cat.seLeVeTransmitir() && modoAhora(cat) == antes) return; }
            }
            if (cat.catConectado()) fallo = "La emisora se ha quedado en datos: vuelve a ponerla en su modo";
        } catch (InterruptedException ignored) { }
    }

    // ------------------------------------------------------------------ la ventana de grabar
    private static VozPc abierta;
    private final JComboBox<String> cbMicro = new JComboBox<>();
    private final JLabel lEstado = new JLabel(" ");
    private final JProgressBar nivel = new JProgressBar(0, 100);
    private final JButton bGrabar = new JButton("GRABAR"), bOir = new JButton("Oír"), bCerrar = new JButton("Cerrar");
    private final List<JToggleButton> bCanales = new ArrayList<>();
    private int canal = RepetirCq.canal();
    private volatile boolean grabando = false, oyendo = false;

    static void abrir(LibroGuardiaUI app) {
        if (RepetirCq.llamando()) RepetirCq.pararDesdeFuera();
        if (abierta == null || !abierta.isDisplayable()) abierta = new VozPc(app);
        abierta.setVisible(true);
        abierta.toFront();
    }

    private VozPc(LibroGuardiaUI app) {
        super(app, "Grabar tu voz para llamar CQ", false);
        JPanel todo = new JPanel(new GridBagLayout());
        todo.setBackground(EstiloB26.FONDO);
        todo.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.weightx = 1;
        g.fill = GridBagConstraints.HORIZONTAL;

        JPanel bs = new JPanel(new GridLayout(1, 5, 8, 0));
        bs.setOpaque(false);
        ButtonGroup grupo = new ButtonGroup();
        for (int i = 1; i <= 5; i++) {
            int n = i;
            JToggleButton b = new JToggleButton("CH " + i, i == canal);
            b.setUI(new ControlEmisora.BotonEmisoraUI());
            b.setFont(new Font("Arial", Font.BOLD, 14));
            b.setPreferredSize(new Dimension(74, 38));
            b.setFocusable(false);
            b.addActionListener(e -> { canal = n; inicio(); });
            grupo.add(b);
            bCanales.add(b);
            bs.add(b);
        }
        todo.add(conRotulo("Mensaje", bs), g);

        cbMicro.addItem("(el de por defecto de Windows)");
        for (String s : MotorDigitales.entradas()) cbMicro.addItem(s);
        String m = LibroGuardiaUI.ConfigApp.get("VOZ_PC_MICRO", "");
        if (!m.isEmpty()) cbMicro.setSelectedItem(m);
        cbMicro.addActionListener(e -> LibroGuardiaUI.ConfigApp.put("VOZ_PC_MICRO", micro()));
        cbMicro.setPreferredSize(new Dimension(380, 30));
        g.insets = new Insets(10, 0, 0, 0);
        todo.add(conRotulo("Micrófono", cbMicro), g);

        JPanel visor = new JPanel(new BorderLayout(0, 10));
        visor.setBackground(new Color(11, 16, 24));
        visor.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(70, 90, 120)), BorderFactory.createEmptyBorder(12, 14, 12, 14)));
        lEstado.setFont(new Font("Arial", Font.BOLD, 15));
        lEstado.setVerticalAlignment(SwingConstants.TOP);
        lEstado.setPreferredSize(new Dimension(450, 40));
        visor.add(lEstado, BorderLayout.CENTER);
        nivel.setPreferredSize(new Dimension(450, 14));
        nivel.setBorderPainted(false);
        nivel.setBackground(new Color(44, 59, 85));
        nivel.setForeground(new Color(80, 200, 100));
        visor.add(nivel, BorderLayout.SOUTH);
        todo.add(visor, g);

        bGrabar.setFont(new Font("Arial", Font.BOLD, 18));
        bGrabar.setPreferredSize(new Dimension(300, 48));
        bGrabar.setFocusable(false);
        bGrabar.setForeground(Color.WHITE);
        bGrabar.setBackground(new Color(179, 38, 30));
        bGrabar.addActionListener(e -> { if (grabando) grabando = false; else grabar(); });
        bOir.setFocusable(false);
        bOir.setFont(new Font("Arial", Font.BOLD, 15));
        bOir.setToolTipText("Suena por los altavoces del ordenador. No transmite");
        bOir.addActionListener(e -> { if (oyendo) oyendo = false; else oir(); });
        JPanel dos = new JPanel(new BorderLayout(8, 0));
        dos.setOpaque(false);
        dos.add(bGrabar, BorderLayout.CENTER);
        dos.add(bOir, BorderLayout.EAST);
        todo.add(dos, g);

        JSlider vol = new JSlider(0, 100, AudioEmisora.nivelTx());
        vol.setOpaque(false);
        vol.setToolTipText("Lo fuerte que sale hacia la emisora. Es el mismo «Nivel de salida» de DIGITALES");
        vol.addChangeListener(e -> { if (!vol.getValueIsAdjusting()) AudioEmisora.guardarNivelTx(vol.getValue()); });
        todo.add(conRotulo("Volumen", vol), g);

        JCheckBox datos = new JCheckBox("Para llamar, pasar la emisora a " + (RigDirecto.todoModo(modelo()) ? "DIG" : "DATA"), porDatos());
        datos.setOpaque(false);
        datos.setForeground(EstiloB26.TEXTO);
        datos.setFont(new Font("Arial", Font.PLAIN, 14));
        datos.setToolTipText("<html>Marcado: el sonido le entra por el conector DATA o el USB, que solo escucha en ese modo. Luego vuelve a LSB o USB.<br>Sin marcar: no se cambia de modo (el sonido entra por el conector del micro, o la emisora coge el USB en LSB y USB).</html>");
        datos.addActionListener(e -> LibroGuardiaUI.ConfigApp.put(claveDatos(), datos.isSelected() ? "1" : "0"));
        if (sePuedeDatos()) todo.add(datos, g);

        JLabel nota = new JLabel("<html>EN PRUEBAS. Grabar no transmite: se guarda en este ordenador.<br>La salida de sonido hacia la emisora se elige en Mi Estación → Audio.</html>");
        nota.setFont(new Font("Arial", Font.PLAIN, 13));
        nota.setForeground(EstiloB26.NOTA);
        bCerrar.addActionListener(e -> dispose());
        JPanel abajo = new JPanel(new BorderLayout(12, 0));
        abajo.setOpaque(false);
        abajo.add(nota, BorderLayout.CENTER);
        abajo.add(bCerrar, BorderLayout.EAST);
        todo.add(abajo, g);

        setContentPane(todo);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        inicio();
        setResizable(false);
        pack();
        setLocationRelativeTo(app);
    }

    private static JPanel conRotulo(String t, JComponent c) {
        JLabel r = new JLabel(t);
        r.setFont(new Font("Arial", Font.BOLD, 14));
        r.setForeground(EstiloB26.TEXTO);
        r.setPreferredSize(new Dimension(80, 30));
        JPanel p = new JPanel(new BorderLayout(12, 0));
        p.setOpaque(false);
        p.add(r, BorderLayout.WEST);
        p.add(c, BorderLayout.CENTER);
        return p;
    }

    @Override public void dispose() {
        grabando = oyendo = false;
        if (abierta == this) abierta = null;
        super.dispose();
    }

    private String micro() { return cbMicro.getSelectedIndex() <= 0 ? "" : (String) cbMicro.getSelectedItem(); }
    private void inicio() {
        nivel.setValue(0);
        bOir.setEnabled(grabado(canal));
        decir(grabado(canal) ? "CH " + canal + " está grabado. Pulsa Oír, o GRABAR para cambiarlo." : "CH " + canal + " está vacío. Pulsa GRABAR y habla. Caben " + SEGUNDOS + " segundos.", false);
    }
    private void decir(String t, boolean aviso) {
        lEstado.setText("<html>" + t + "</html>");
        lEstado.setForeground(aviso ? new Color(255, 170, 90) : new Color(230, 238, 252));
    }
    private void botones() {
        boolean libre = !grabando && !oyendo;
        for (JToggleButton b : bCanales) b.setEnabled(libre);
        cbMicro.setEnabled(libre);
        bGrabar.setText(grabando ? "PARAR" : "GRABAR");
        bGrabar.setEnabled(!oyendo);
        bOir.setText(oyendo ? "Parar" : "Oír");
        bOir.setEnabled(!grabando && grabado(canal));
    }

    private void grabar() {
        int n = canal;
        String m = micro();
        grabando = true;
        botones();
        decir("Habla ahora…", false);
        Thread t = new Thread(() -> {
            float[] todo = new float[FS * SEGUNDOS], buf = new float[FS];
            int va = 0;
            String mal = null;
            try (MotorDigitales.Fuente f = MotorDigitales.tarjeta(m, "AUTO")) {
                while (grabando && va < todo.length) {
                    int k = Math.min(f.leer(buf), todo.length - va);
                    float pico = 0;
                    for (int i = 0; i < k; i++) { todo[va + i] = buf[i] / 32767f; pico = Math.max(pico, Math.abs(todo[va + i])); }
                    va += Math.max(0, k);
                    int p = (int) Math.min(100, Math.sqrt(pico) * 100), s = va / FS;
                    SwingUtilities.invokeLater(() -> { if (!grabando) return; nivel.setValue(p); decir("Grabando CH " + n + " · " + s + " s de " + SEGUNDOS + ". Habla ahora.", false); });
                }
                float[] x = arreglar(java.util.Arrays.copyOf(todo, va));
                if (x == null) mal = "No se ha oído nada. ¿Es ese el micrófono? No se ha guardado.";
                else guardar(n, x);
            } catch (Exception e) { mal = "No se puede grabar: " + e.getMessage(); }
            String dice = mal;
            SwingUtilities.invokeLater(() -> { grabando = false; nivel.setValue(0); botones(); decir(dice != null ? dice : "Guardado en CH " + n + ". Pulsa Oír para escucharlo.", dice != null); });
        }, "GrabarVoz");
        t.setDaemon(true);
        t.start();
    }

    private void oir() {
        int n = canal;
        oyendo = true;
        botones();
        decir("Suena CH " + n + " en el ordenador.", false);
        Thread t = new Thread(() -> {
            String mal = null;
            try {
                EmisorDigitales.Altavoz a = EmisorDigitales.abrirAltavoz("");
                float[] x = EmisorDigitales.remuestrear(leer(n), a.tasa());
                int ca = a.canales(), trozo = a.tasa() / 20;
                byte[] b = new byte[trozo * ca * 2];
                for (int i = 0; i < x.length && oyendo; i += trozo) {
                    int k = Math.min(trozo, x.length - i);
                    for (int j = 0; j < k; j++) { int v = Math.round(Math.max(-1, Math.min(1, x[i + j])) * 24000); for (int c = 0; c < ca; c++) { int o = (j * ca + c) * 2; b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); } }
                    a.escribir(b, k * ca * 2);
                }
                a.terminar(oyendo);
            } catch (Exception e) { mal = "No se puede oír: " + e.getMessage(); }
            String dice = mal;
            SwingUtilities.invokeLater(() -> { oyendo = false; botones(); if (dice != null) decir(dice, true); else inicio(); });
        }, "OirVoz");
        t.setDaemon(true);
        t.start();
    }
}
