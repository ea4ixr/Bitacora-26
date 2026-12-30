import digitales.MotorDigitales;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 2.72: Mi Estación → RTL-SDR: si está enchufado, si funciona, a qué va enchufado, sus ajustes y el programa que lo maneja.
 * Antes eran tres ajustes sueltos y no había manera de saber si funcionaba ni dónde estaba el programa.
 * Lo que se cambia se nota al momento (en la prueba o en la cascada); con Cancelar vuelve lo de antes.
 */
final class VentanaRtl extends JDialog {
    private static final Color VERDE = new Color(96, 214, 128), NARANJA = new Color(255, 170, 70), CLARO = new Color(226, 232, 242);
    private static final String DE_WINDOWS = "Los altavoces de Windows", C_RUTA = "RTL_TCP_RUTA";
    private static final String[] SUYOS = {ReceptorRtl.C_GANANCIA, ReceptorRtl.C_PPM, ReceptorRtl.C_BIAS, AudioRtl.C_SALIDA, C_RUTA};
    private static VentanaRtl abierta;

    private final LibroGuardiaUI app;
    private final Map<String, String> antes = new HashMap<>();
    private final JLabel hay = letrero(), hayAyuda = nota(" "), va = letrero(), vaAyuda = nota(" "), fiTexto = nota(" "), esta = letrero();
    private final JButton probar = new JButton("PROBAR"), driver = new JButton("Cómo se pone"), fiCambiar = new JButton("Cambiar la FI…"), carpeta = new JButton("Abrir la carpeta"), cambiar = new JButton("Cambiar…");
    private final ControlEmisora.TarjetaFuente antena = new ControlEmisora.TarjetaFuente(1, "A su antena", "Cascada, satélites e imágenes"), enFi = new ControlEmisora.TarjetaFuente(0, "A la emisora (salida FI)", "La cascada de la emisora");
    private final JCheckBox sinEmisora = new JCheckBox("Ver con él la cascada cuando la emisora no esté conectada"), bias = new JCheckBox("Dar corriente al amplificador de la antena (Bias-T)");
    private final JComboBox<String> ganancia = new JComboBox<>(), salida = new JComboBox<>();
    private final JSpinner ppm;
    private final JTextField ruta = new JTextField(30);
    private final Mini mini = new Mini();
    private final javax.swing.Timer reloj = new javax.swing.Timer(300, e -> pintar());
    private volatile boolean viva = true;
    private volatile Enchufado visto;
    private volatile int miradas = 0;
    private EscuchaRtl prueba;
    private Busca busca;
    private String fallo = "";
    private long empezo = 0;

    static void abrir(LibroGuardiaUI app, Component padre) {
        if (abierta != null) { abierta.toFront(); return; }
        abierta = new VentanaRtl(app, padre instanceof Window w ? w : SwingUtilities.getWindowAncestor(padre));
        try { abierta.setVisible(true); } finally { abierta = null; }
    }

    private VentanaRtl(LibroGuardiaUI app, Window padre) {
        super(padre, "RTL-SDR", ModalityType.APPLICATION_MODAL);
        this.app = app;
        for (String c : SUYOS) antes.put(c, LibroGuardiaUI.ConfigApp.get(c, ""));

        // ---- ajustes
        ganancia.addItem("Sola (recomendada)");
        for (int d : ReceptorRtl.ganancias()) ganancia.addItem(String.format(Locale.GERMANY, "%.1f dB", d / 10.0));
        ganancia.setSelectedIndex(Math.max(0, Math.min(ganancia.getItemCount() - 1, LibroGuardiaUI.ConfigApp.getInt(ReceptorRtl.C_GANANCIA, -1) + 1)));
        ppm = new JSpinner(new SpinnerNumberModel(Math.max(-200, Math.min(200, LibroGuardiaUI.ConfigApp.getInt(ReceptorRtl.C_PPM, LibroGuardiaUI.ConfigApp.getInt("CASCADA_PPM", 0)))), -200, 200, 1));
        ppm.setToolTipText("Lo que se desvía tu RTL-SDR. Los buenos, casi nada: déjalo en 0 si las señales caen en su sitio");
        bias.setSelected("SI".equals(LibroGuardiaUI.ConfigApp.get(ReceptorRtl.C_BIAS, "NO")));
        bias.setToolTipText("Solo si tienes un amplificador que se alimenta por el cable de la antena. Con una antena en cortocircuito, no lo marques");
        salida.addItem(DE_WINDOWS);
        for (String s : MotorDigitales.salidas()) salida.addItem(s);
        String suena = LibroGuardiaUI.ConfigApp.get(AudioRtl.C_SALIDA, "");
        if (!suena.isBlank()) salida.setSelectedItem(suena);
        salida.setPrototypeDisplayValue("Altavoces (Realtek High Def");
        salida.setToolTipText("Por dónde suena lo que se oye con el RTL-SDR. No elijas la salida que va a la emisora");
        ganancia.addActionListener(e -> ajustar());
        ppm.addChangeListener(e -> ajustar());
        bias.addActionListener(e -> ajustar());
        salida.addActionListener(e -> {
            LibroGuardiaUI.ConfigApp.put(AudioRtl.C_SALIDA, salida.getSelectedIndex() <= 0 ? "" : String.valueOf(salida.getSelectedItem()));
            EscuchaRtl x = EscuchaRtl.actual();
            if (x != null && x.audio != null) x.audio.otrosAltavoces();
        });

        // ---- a qué va enchufado
        ButtonGroup bg = new ButtonGroup();
        bg.add(antena);
        bg.add(enFi);
        String d = CascadaRtl.donde();
        (CascadaRtl.FI.equals(d) || d.isEmpty() && algunaPorFi() ? enFi : antena).setSelected(true);
        antena.addActionListener(e -> otroSitio());
        enFi.addActionListener(e -> otroSitio());
        sinEmisora.setSelected(ControlEmisora.rtlSinEmisora());
        sinEmisora.setToolTipText("Con el botón Cascada de la ventana principal. Al conectar la emisora, la cascada vuelve a ser la suya");
        fiCambiar.setToolTipText("Mi Estación → Cascada: la salida de FI de cada emisora");
        fiCambiar.addActionListener(e -> { parar(); app.cat.abrirDialogoCascada(); otroSitio(); });

        // ---- el programa
        ruta.setEditable(false);
        carpeta.addActionListener(e -> {
            File f = LibroGuardiaUI.LectorRtlTcp.buscarRtlTcp();
            if (f != null) try { Desktop.getDesktop().open(f.getParentFile()); } catch (Exception ex) { JOptionPane.showMessageDialog(this, "No se ha podido abrir la carpeta:\n" + f.getParent(), "RTL-SDR", JOptionPane.WARNING_MESSAGE); }
        });
        cambiar.setToolTipText("El programa ya trae el suyo: solo si quieres usar otro");
        cambiar.addActionListener(e -> elegirPrograma());

        // ---- la prueba
        EstiloB26.principal(probar);
        probar.addActionListener(e -> { if (probando()) parar(); else probar(); });
        driver.setVisible(false);
        driver.addActionListener(e -> LibroGuardiaUI.abrirEnElNavegador("https://bitacora26.es/guia.html#rtl-driver"));

        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBackground(EstiloB26.FONDO);
        p.setBorder(BorderFactory.createEmptyBorder(10, 14, 4, 14));
        p.add(titulo("¿Está enchufado?"));
        p.add(izquierda(hay));
        p.add(izquierda(hayAyuda));
        p.add(titulo("¿Funciona?"));
        JPanel textos = new JPanel(), pr = new JPanel(new BorderLayout(12, 0)), bp = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        textos.setLayout(new BoxLayout(textos, BoxLayout.Y_AXIS));
        for (JPanel x : new JPanel[]{textos, pr, bp}) x.setOpaque(false);
        bp.add(probar);
        bp.add(Box.createHorizontalStrut(8));
        bp.add(driver);
        for (JComponent x : new JComponent[]{va, vaAyuda, bp}) { x.setAlignmentX(LEFT_ALIGNMENT); textos.add(x); }
        textos.add(Box.createVerticalStrut(1), 2);
        mini.setPreferredSize(new Dimension(250, 78));
        pr.add(mini, BorderLayout.WEST);
        pr.add(textos, BorderLayout.CENTER);
        p.add(izquierda(pr));
        p.add(titulo("¿A qué va enchufado?"));
        JPanel ta = new JPanel(new GridLayout(1, 2, 10, 0)), ff = new JPanel(new BorderLayout(10, 0));
        ta.setOpaque(false);
        ta.add(antena);
        ta.add(enFi);
        p.add(izquierda(ta));
        ff.setOpaque(false);
        ff.add(fiTexto, BorderLayout.CENTER);
        ff.add(fiCambiar, BorderLayout.EAST);
        ff.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        p.add(izquierda(ff));
        p.add(izquierda(sinEmisora));
        p.add(titulo("Ajustes"));
        JPanel aj = new JPanel(new GridBagLayout());
        aj.setOpaque(false);
        GridBagConstraints g = new GridBagConstraints();
        g.anchor = GridBagConstraints.WEST;
        g.insets = new Insets(3, 0, 3, 8);
        EstiloB26.numero(ppm);
        bias.setOpaque(false);
        bias.setForeground(CLARO);
        bias.setFocusable(false);
        g.gridy = 0;
        String[] ts = {"Ganancia", "Corrección (ppm)", "Oírlo por"};
        JComponent[] cs = {ganancia, ppm, salida};
        for (int i = 0; i < 3; i++) {
            g.gridx = 2 * i;
            g.weightx = 0;
            g.insets = new Insets(3, i == 0 ? 0 : 10, 3, 8);
            aj.add(nota(ts[i]), g);
            g.gridx = 2 * i + 1;
            g.weightx = i == 2 ? 1 : 0;
            g.insets = new Insets(3, 0, 3, 0);
            aj.add(cs[i], g);
        }
        g.gridy = 1; g.gridx = 0; g.gridwidth = 6;
        g.insets = new Insets(5, 0, 0, 0);
        aj.add(bias, g);
        p.add(izquierda(aj));
        p.add(titulo("Programa que lo maneja"));
        JPanel pg = new JPanel(new BorderLayout(8, 0)), bg2 = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        pg.setOpaque(false);
        bg2.setOpaque(false);
        bg2.add(esta);
        bg2.add(carpeta);
        bg2.add(cambiar);
        pg.add(ruta, BorderLayout.CENTER);
        pg.add(bg2, BorderLayout.EAST);
        p.add(izquierda(pg));
        EstiloB26.agrupar(p);

        JButton guardar = new JButton("Guardar"), cancelar = new JButton("Cancelar");
        guardar.putClientProperty(EstiloB26.PRINCIPAL, Boolean.TRUE);
        guardar.addActionListener(e -> guardar());
        cancelar.addActionListener(e -> cancelar());
        JPanel bs = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        bs.setBackground(EstiloB26.FONDO);
        bs.setBorder(BorderFactory.createEmptyBorder(0, 6, 4, 6));
        bs.add(cancelar);
        bs.add(guardar);
        JPanel todo = new JPanel(new BorderLayout());
        todo.setBackground(EstiloB26.FONDO);
        JScrollPane sp = new JScrollPane(p, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.getViewport().setBackground(EstiloB26.FONDO);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        todo.add(sp, BorderLayout.CENTER);
        todo.add(bs, BorderLayout.SOUTH);
        setContentPane(todo);
        getRootPane().registerKeyboardAction(e -> cancelar(), KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() { @Override public void windowClosing(WindowEvent e) { cancelar(); } });
        otroSitio();
        pintar();
        pack();
        if (getHeight() > EstiloB26.altoPantalla() - 40) setSize(getWidth() + 18, EstiloB26.altoPantalla() - 40);
        setLocationRelativeTo(padre);
        reloj.start();
        Thread h = new Thread(this::mirar, "RTL-SDR-mirar");
        h.setDaemon(true);
        h.start();
    }

    // ------------------------------------------------------------------ cómo está hecha
    private static JLabel letrero() { JLabel l = new JLabel(" "); l.setFont(new Font("Dialog", Font.BOLD, 14)); l.setForeground(CLARO); return l; }
    private static JLabel nota(String t) { JLabel l = new JLabel(t); l.setFont(new Font("Arial", Font.PLAIN, 12)); l.setForeground(EstiloB26.NOTA); return l; }
    private static JLabel titulo(String t) {
        JLabel l = new JLabel(t);
        l.setFont(new Font("Arial", Font.BOLD, 14));
        l.setForeground(EstiloB26.AMBAR);
        l.setAlignmentX(LEFT_ALIGNMENT);
        l.putClientProperty(EstiloB26.TITULO, Boolean.TRUE);
        return l;
    }
    /** De lado a lado y con el alto justo. */
    private static JComponent izquierda(JComponent c) {
        JPanel p = new JPanel(new BorderLayout()) { @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); } };
        p.setOpaque(false);
        p.setAlignmentX(LEFT_ALIGNMENT);
        if (c instanceof JCheckBox x) { x.setOpaque(false); x.setForeground(CLARO); x.setFocusable(false); p.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0)); }
        p.add(c, BorderLayout.CENTER);
        return p;
    }
    private static void poner(JLabel l, String t, Color c) { if (!t.equals(l.getText())) l.setText(t); l.setForeground(c); }

    // ------------------------------------------------------------------ si está enchufado
    /** Lo que dice el propio rtl_tcp.exe si se le pide uno que no existe: enseña los que hay y se cierra, sin ponerlo en marcha. */
    record Enchufado(int cuantos, String nombre) {
        private static final Pattern CUANTOS = Pattern.compile("Found (\\d+) device"), PRIMERO = Pattern.compile("(?m)^\\s*0:\\s*([^,\\r\\n]*), ([^,\\r\\n]*), SN: ");

        /** Un rtl_tcp antiguo no sabe buscar y se queda en marcha: con ese no se vuelve a mirar, para no tener cogido el RTL-SDR. */
        private static boolean seQueda = false;

        /** null: no se puede saber. */
        static Enchufado mirar() {
            File exe = LibroGuardiaUI.LectorRtlTcp.buscarRtlTcp(), f = null;      // 2.73: antes, rtl_test.exe, que en una instalación antigua puede no estar
            if (exe == null || seQueda) return null;
            Process p = null;
            try {
                f = File.createTempFile("rtl_mira", ".txt");
                p = new ProcessBuilder(exe.getAbsolutePath(), "-d", "ninguno").directory(exe.getParentFile()).redirectErrorStream(true).redirectOutput(f).start();
                if (!p.waitFor(5, TimeUnit.SECONDS)) { seQueda = true; p.destroyForcibly().waitFor(2, TimeUnit.SECONDS); }
                return leer(Files.readString(f.toPath(), StandardCharsets.ISO_8859_1));
            } catch (Exception e) {
                return null;
            } finally {
                if (p != null && p.isAlive()) p.destroyForcibly();
                if (f != null) f.delete();
            }
        }
        static Enchufado leer(String s) {
            if (s.contains("No supported devices")) return new Enchufado(0, "");
            Matcher m = CUANTOS.matcher(s), d = PRIMERO.matcher(s);
            if (!m.find()) return null;
            String n = "";
            if (d.find()) {
                String marca = d.group(1).trim(), modelo = d.group(2).trim();
                n = (marca.equals("RTLSDRBlog") ? "RTL-SDR " : marca.startsWith("Realtek") || marca.startsWith("Generic") ? "" : marca + " ") + modelo;
                if (!n.matches("[\\x20-\\x7E]{2,60}")) n = "";      // si lo tiene cogido otro programa, no sale su nombre
            }
            return new Enchufado(Integer.parseInt(m.group(1)), n);
        }
    }
    /** Mientras la ventana está abierta y no lo usa nadie de aquí: cada tres segundos. */
    private void mirar() {
        while (viva) {
            if (EscuchaRtl.actual() == null && !app.cat.cascadaConRtl()) {
                Enchufado e = Enchufado.mirar();
                visto = e != null && e.cuantos() > 0 && e.nombre().isEmpty() && visto != null && EscuchaRtl.actual() != null ? visto : e;
                miradas++;
            }
            try { Thread.sleep(3000); } catch (InterruptedException e) { return; }
        }
    }

    private void pintar() {
        EscuchaRtl e = EscuchaRtl.actual();
        boolean deLaEmisora = e == null && app.cat.cascadaConRtl(), recibe = e != null ? e.texto().isEmpty() : deLaEmisora && System.currentTimeMillis() - app.cat.panelCascada.ultimaLineaMs < 2500;
        String quien = e == null ? deLaEmisora ? "lo usa la cascada de la emisora" : "" : e.sat != null ? "recibiendo a " + e.sat.nombre() : EscuchaRtl.SSTV.equals(e.para) ? "lo usa DIGITALES → SSTV" : EscuchaRtl.CASCADA.equals(e.para) ? "lo usa la cascada" : "probándolo";
        Enchufado v = visto;
        String nombre = v == null || v.nombre().isEmpty() ? "" : ": " + v.nombre();
        File exe = LibroGuardiaUI.LectorRtlTcp.buscarRtlTcp();
        String ay = " ";
        if (!quien.isEmpty()) poner(hay, (recibe ? "● Enchufado" + nombre : "● Conectando con el RTL-SDR") + " · " + quien, recibe ? VERDE : EstiloB26.NOTA);
        else if (exe == null) { poner(hay, "○ No se puede saber: falta rtl_tcp.exe", NARANJA); ay = "Mira abajo, en «Programa que lo maneja»."; }
        else if (v == null) { boolean ya = miradas > 0 || !fallo.isEmpty(); poner(hay, ya ? "○ No se sabe" : "Mirando…", EstiloB26.NOTA); if (ya) ay = "Pulsa PROBAR para saberlo."; }
        else if (v.cuantos() == 0) { poner(hay, "○ No está enchufado", NARANJA); ay = "Enchúfalo en un puerto USB del ordenador. Esto cambia solo."; }
        else if (nombre.isEmpty()) { poner(hay, "● Enchufado, pero no deja entrar", NARANJA); ay = "Lo usa otro programa o le falta su driver. Pulsa PROBAR para saberlo."; }
        else { poner(hay, "● Enchufado" + nombre + " · libre", VERDE); if (v.cuantos() > 1) ay = "Hay " + v.cuantos() + ": se usa el primero."; }
        poner(hayAyuda, ay, EstiloB26.NOTA);

        String r = exe == null ? "rtl_tcp.exe" : exe.getAbsolutePath();
        if (!r.equals(ruta.getText())) { ruta.setText(r); ruta.setToolTipText(r); ruta.setCaretPosition(r.length()); }
        poner(esta, exe == null ? "No está" : "Encontrado", exe == null ? NARANJA : VERDE);
        carpeta.setEnabled(exe != null);
        pintarPrueba(e, recibe, quien);
    }

    // ------------------------------------------------------------------ si funciona
    private boolean probando() { return prueba != null && prueba.activa(); }

    private void pintarPrueba(EscuchaRtl e, boolean recibe, String quien) {
        boolean otro = !quien.isEmpty() && !probando() && !(e != null && EscuchaRtl.CASCADA.equals(e.para)), fi = enFi.isSelected();
        probar.setText(probando() ? "PARAR" : "PROBAR");
        probar.setEnabled(!otro);
        driver.setVisible(fallo.equals(ReceptorRtl.SIN_DRIVER));
        if (probando()) {
            if (!prueba.texto().isEmpty()) { poner(va, prueba.texto(), EstiloB26.NOTA); poner(vaAyuda, " ", EstiloB26.NOTA); return; }
            if (fi) {
                boolean espera = System.currentTimeMillis() - empezo < 2500, se = mini.hayAlgo();
                poner(va, espera ? "Mirando…" : se ? "✓ Funciona: se ve lo que recibe la emisora" : "✓ Funciona", espera ? EstiloB26.NOTA : VERDE);
                poner(vaAyuda, espera || se ? " " : "No se ven señales claras: ¿está encendida la emisora?", EstiloB26.NOTA);
            } else if (busca != null && !busca.acabada) {
                poner(va, "Buscando una emisora de radio… " + busca.parada / 1_000_000 + " MHz", EstiloB26.NOTA);
                poner(vaAyuda, "Está recibiendo. Unos segundos.", EstiloB26.NOTA);
            } else if (busca != null && busca.cual > 0) {
                poner(va, "✓ Funciona: se oye la radio en " + String.format(Locale.GERMANY, "%.1f", busca.cual / 1e6) + " MHz", VERDE);
                poner(vaAyuda, "¿No suena? Mira el volumen, o elige otro sitio en «Oírlo por».", EstiloB26.NOTA);
            } else {
                poner(va, "Recibe, pero no encuentro ninguna emisora de radio", NARANJA);
                poner(vaAyuda, "Mira si la antena está bien enchufada. Si lleva un filtro, es normal.", EstiloB26.NOTA);
            }
        } else if (!fallo.isEmpty()) {
            poner(va, fallo, NARANJA);
            poner(vaAyuda, fallo.equals(ReceptorRtl.SIN_DRIVER) ? "Se pone una sola vez, en cinco minutos." : " ", EstiloB26.NOTA);
        } else if (otro) {
            poner(va, recibe ? "✓ Funciona: está recibiendo" : "Lo está usando otra parte de Bitácora", recibe ? VERDE : EstiloB26.NOTA);
            poner(vaAyuda, " ", EstiloB26.NOTA);
        } else {
            poner(va, "Pulsa PROBAR para saberlo", CLARO);
            poner(vaAyuda, fi ? "Enseña lo que llega de la emisora: tiene que estar encendida." : "Busca una emisora de radio de FM y la pone por los altavoces.", EstiloB26.NOTA);
        }
    }

    private void probar() {
        fallo = "";
        mini.vaciar();
        empezo = System.currentTimeMillis();
        boolean fi = enFi.isSelected();
        CascadaRtl.Fi f = fi ? ControlEmisora.fiDelRtl() : null;
        if (fi && f.hz() <= 0) { fallo = "Falta la FI de la emisora: pulsa «Cambiar la FI…»"; pintar(); return; }
        CascadaRtl.Lineas l = new CascadaRtl.Lineas(mini::puntos, () -> fi ? 80_000 : 200_000, () -> 0, db -> SwingUtilities.invokeLater(() -> mini.linea(db)));
        busca = fi ? null : new Busca();
        Busca b = busca;
        EscuchaRtl[] x = {null};
        x[0] = prueba = EscuchaRtl.propia(EscuchaRtl.PRUEBA, fi ? f.hz() : b.parada, fi ? "USB" : AudioRtl.RADIO, new EscuchaRtl.Senal() {
            @Override public void iq(float[] iq, int n) {
                if (fi && f.alReves()) for (int i = 1; i < 2 * n; i += 2) iq[i] = -iq[i];
                l.muestras(iq, n);
            }
            @Override public void crudo(float[] i, float[] q, int desde, int n) { if (b != null) b.mirar(i, q, desde, n); }
        }, () -> { if (x[0] != null && !x[0].activa() && x[0] == prueba) { fallo = x[0].fin(); pintar(); } });
        pintar();
    }
    private void parar() {
        EscuchaRtl e = prueba;
        prueba = null;
        busca = null;
        if (e != null && e.activa()) EscuchaRtl.parar("");
        if (viva) pintar();
    }

    /** Busca la emisora de radio que mejor llega, de 88 a 108 MHz: en cada parada mira 1 MHz. */
    private final class Busca {
        private static final int N = 1024, ESPERA = 20, CUENTA = 4;      // ESPERA: 320 ms, para que lo que llegue sea ya de la parada nueva
        private static final double HZ = ReceptorRtl.CAPTURA / (double) N;
        private final double[] re = new double[N], im = new double[N], suma = new double[N];
        private int salta = ESPERA, van = 0;
        private double mejor = 12;      // dB sobre el ruido: con menos no es una emisora
        private long candidata = 0;
        volatile long parada = 88_400_000, cual = 0;
        volatile boolean acabada = false;

        /** En el hilo del receptor. */
        void mirar(float[] i, float[] q, int desde, int n) {
            if (acabada || salta-- > 0) return;
            for (int b = 0; b + N <= n; b += N) {
                for (int k = 0; k < N; k++) { double v = 0.5 - 0.5 * Math.cos(2 * Math.PI * k / (N - 1)); re[k] = i[desde + b + k] * v; im[k] = q[desde + b + k] * v; }
                LibroGuardiaUI.LectorRtlTcp.fft(re, im);
                for (int k = 0; k < N; k++) suma[k] += re[k] * re[k] + im[k] * im[k];
            }
            if (++van < CUENTA) return;
            medir();
            Arrays.fill(suma, 0);
            van = 0;
            salta = ESPERA;
            if (mejor > 25 || parada >= 107_300_000) {
                acabada = true;
                cual = candidata;
                SwingUtilities.invokeLater(() -> { if (busca == this && probando()) { if (cual > 0) { prueba.baja(cual); prueba.audio.altavoz(true); } mini.vaciar(); pintar(); } });
            } else {
                parada += 1_000_000;
                long p = parada;
                SwingUtilities.invokeLater(() -> { if (busca == this && probando()) prueba.baja(p); });
            }
        }
        private void medir() {
            int dc = N / 8;      // el pico que tiene el propio RTL-SDR en su centro
            for (int k = dc - 3; k <= dc + 3; k++) suma[k] = (suma[dc - 5] + suma[dc + 5]) / 2;
            double[] o = suma.clone();
            Arrays.sort(o);
            double ruido = o[N * 15 / 100] + 1e-30;
            int lado = (int) (75_000 / HZ);
            for (long f = (parada - 450_000 + 99_999) / 100_000 * 100_000; f <= parada + 450_000; f += 100_000) {
                int c = (int) Math.round((f - parada) / HZ);
                double s = 0;
                for (int k = c - lado; k <= c + lado; k++) s += suma[(k + N) % N];
                double db = 10 * Math.log10(s / ((2 * lado + 1) * ruido));
                if (db > mejor && f >= 87_600_000 && f <= 108_000_000) { mejor = db; candidata = f; }
            }
        }
    }

    // ------------------------------------------------------------------ cambios
    private void ajustar() {
        LibroGuardiaUI.ConfigApp.put(ReceptorRtl.C_GANANCIA, "" + (ganancia.getSelectedIndex() - 1));
        LibroGuardiaUI.ConfigApp.put(ReceptorRtl.C_PPM, "" + ppm.getValue());
        LibroGuardiaUI.ConfigApp.put(ReceptorRtl.C_BIAS, bias.isSelected() ? "SI" : "NO");
        aplicar();
    }
    private static void aplicar() { EscuchaRtl e = EscuchaRtl.actual(); if (e != null && e.receptor() != null) e.receptor().ajustar(); }
    private static boolean algunaPorFi() { for (ControlEmisora.EmisoraConfig x : ControlEmisora.listaEmisoras()) if ("RTL".equals(ControlEmisora.fuenteElegida(x))) return true; return false; }
    private void otroSitio() {
        if (probando()) parar();
        fallo = "";
        mini.vaciar();
        boolean fi = enFi.isSelected();
        CascadaRtl.Fi f = fi ? ControlEmisora.fiDelRtl() : null;
        fiTexto.setText(!fi ? "No transmitas con una antena pegada a la suya: se puede estropear."
                : f.emisora() + " · " + (f.hz() <= 0 ? "falta su FI" : "FI " + String.format(Locale.GERMANY, "%,d", f.hz()) + " Hz" + (f.alReves() ? ", al revés" : "")));
        fiTexto.setForeground(fi && f.hz() <= 0 ? NARANJA : EstiloB26.NOTA);
        fiCambiar.setVisible(fi);
        if (reloj.isRunning()) pintar();
    }
    private void elegirPrograma() {
        File f = LibroGuardiaUI.LectorRtlTcp.buscarRtlTcp();
        JFileChooser fc = new JFileChooser(f == null ? null : f.getParentFile());
        fc.setAcceptAllFileFilterUsed(false);
        fc.setFileFilter(new javax.swing.filechooser.FileFilter() {
            @Override public boolean accept(File x) { return x.isDirectory() || LibroGuardiaUI.LectorRtlTcp.esRtlTcp(x); }
            @Override public String getDescription() { return "rtl_tcp.exe"; }
        });
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        if (!LibroGuardiaUI.LectorRtlTcp.esRtlTcp(fc.getSelectedFile())) {
            JOptionPane.showMessageDialog(this, "Hay que elegir el archivo rtl_tcp.exe, no HDSDR ni otro programa.", "RTL-SDR", JOptionPane.WARNING_MESSAGE);
            return;
        }
        parar();
        LibroGuardiaUI.ConfigApp.put(C_RUTA, fc.getSelectedFile().getAbsolutePath());
        visto = null;
        pintar();
    }

    private void guardar() {
        boolean verla = sinEmisora.isSelected() && !ControlEmisora.rtlSinEmisora();
        LibroGuardiaUI.ConfigApp.put(CascadaRtl.C_DONDE, enFi.isSelected() ? CascadaRtl.FI : CascadaRtl.ANTENA);
        LibroGuardiaUI.ConfigApp.put(CascadaRtl.C_SIN_EMISORA, sinEmisora.isSelected() ? "SI" : "NO");
        LibroGuardiaUI.ConfigApp.put("CASCADA_PPM", "" + ppm.getValue());      // la corrección es del aparato: la misma en la cascada de la emisora
        long suena = probando() && busca != null && sinEmisora.isSelected() ? busca.cual : 0;
        if (suena > 0) app.cat.seguirOyendo(suena);      // 2.74: la emisora que ha encontrado sigue sonando en la cascada
        cerrar();
        app.cat.ajustesRtlCambiados(verla);
    }
    private void cancelar() {
        for (String c : SUYOS) if (!antes.get(c).equals(LibroGuardiaUI.ConfigApp.get(c, ""))) LibroGuardiaUI.ConfigApp.put(c, antes.get(c));
        aplicar();
        EscuchaRtl e = EscuchaRtl.actual();
        if (e != null && e.audio != null) e.audio.otrosAltavoces();
        cerrar();
    }
    private void cerrar() {
        viva = false;
        reloj.stop();
        parar();
        dispose();
    }

    // ------------------------------------------------------------------ la cascada pequeña
    private static final class Mini extends JComponent {
        private static final int ALTO = 90;
        private BufferedImage dibujo;
        private float suelo = Float.NaN;
        private float[] media;

        int puntos() { return Math.max(10, getWidth() - 2); }
        void vaciar() { dibujo = null; media = null; suelo = Float.NaN; repaint(); }
        void linea(float[] db) {
            int w = db.length;
            if (dibujo == null || dibujo.getWidth() != w) {
                dibujo = new BufferedImage(w, ALTO, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = dibujo.createGraphics();
                g.setColor(new Color(5, 10, 40));
                g.fillRect(0, 0, w, ALTO);
                g.dispose();
                media = db.clone();
                suelo = Float.NaN;
            }
            float[] o = db.clone();
            Arrays.sort(o);
            float s = o[(int) (w * 0.3)];
            suelo = Float.isNaN(suelo) ? s : suelo * 0.9f + s * 0.1f;
            int[] f = new int[w];
            for (int i = 0; i < w; i++) { f[i] = LibroGuardiaUI.PanelCascada.color((db[i] - suelo - 3f) / 35f); media[i] = media[i] * 0.95f + db[i] * 0.05f; }
            Graphics2D g = dibujo.createGraphics();
            g.copyArea(0, 0, w, ALTO - 1, 0, 1);
            g.dispose();
            dibujo.setRGB(0, 0, w, 1, f, 0, w);
            repaint();
        }
        /** ¿Hay algo más que ruido? Lo que ocupa varios puntos seguidos: las rayitas sueltas son del propio RTL-SDR. */
        boolean hayAlgo() {
            float[] m = media;
            if (m == null || m.length < 40) return false;
            float[] o = m.clone(), t = new float[7];
            Arrays.sort(o);
            float bajo = o[m.length / 5], alto = -999;
            for (int i = 3; i < m.length - 3; i++) { System.arraycopy(m, i - 3, t, 0, 7); Arrays.sort(t); alto = Math.max(alto, t[3]); }
            return alto - bajo > 6;
        }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setClip(new java.awt.geom.RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 10, 10));
            g.setColor(new Color(5, 10, 40));
            g.fillRect(0, 0, getWidth(), getHeight());
            if (dibujo != null) g.drawImage(dibujo, 0, 0, getWidth(), getHeight(), null);
            g.setClip(null);
            g.setColor(new Color(58, 71, 96));
            g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
            g.dispose();
        }
    }
}
