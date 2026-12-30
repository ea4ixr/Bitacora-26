import digitales.MotorDigitales;
import sstv.Lector;

import javax.imageio.*;
import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;

/**
 * 2.68: SSTV: recibe las imágenes que mandan por radio la Estación Espacial, los satélites y la gente en HF y en CB. Es la parte de abajo de DIGITALES cuando se
 * elige SSTV y, desde la 2.70, también una pestaña de Satélites, más recogida. Vale cualquier sonido que entre en el ordenador: el de la emisora o el del micrófono, con un walkie al lado. Desde la 2.69, también con un RTL-SDR, sin emisora.
 * Escucha sola: cuando llega una imagen se va viendo según llega y, al acabar, se guarda en Documentos\Libro de Guardia\SSTV.
 */
final class VentanaSstv extends JPanel {
    private static final Color FONDO = VentanaDigitales.FONDO, CAMPO = VentanaDigitales.CAMPO, LINEA = VentanaDigitales.LINEA, TEXTO = VentanaDigitales.TEXTO, GRIS = VentanaDigitales.GRIS,
            AMBAR = VentanaDigitales.AMBAR, VERDE = VentanaDigitales.VERDE;
    private static final String C_ENTRADA = "SSTV_ENTRADA", C_MODO = "SSTV_MODO", C_GUARDAR = "SSTV_GUARDAR", AUTO = "Automático", LA_DE_LA_EMISORA = "El de la emisora", EL_RTL = "RTL-SDR, sin emisora", RTL = "RTL", C_SAT_ENTRADA = "SAT_SONIDO", C_RTL_HZ = "SSTV_RTL_HZ";
    private static final DateTimeFormatter CUANDO = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    private final LibroGuardiaUI app;
    /** Una de las dos es null: dónde está puesta. */
    private final VentanaDigitales dig;
    private final VentanaSatelites sat;
    /** El sonido de la emisora (o del micro) solo lo escucha una: si las dos recibieran lo mismo, cada imagen se guardaría dos veces. */
    private static VentanaSstv laQueEscucha;
    private boolean cedida = false;
    private final Lector lector = new Lector(new Lector.Oyente() {
        @Override public void empieza(String modo, boolean cabecera) { sitio = dondeEstoy(); SwingUtilities.invokeLater(() -> { mirando = null; lista.clearSelection(); }); }
        @Override public void acaba(Lector.Imagen i) { VentanaSstv.this.acaba(i); }
    });

    // recibir
    private volatile MotorDigitales.Fuente fuente;
    private volatile boolean escuchando;
    private volatile double nivel = 0;
    private volatile long sonidoMs = 0;
    private volatile String[] sitio = {"", ""};      // de dónde viene la que se está recibiendo: satélite o banda, y los MHz

    // pantalla
    private final Lienzo lienzo = new Lienzo();
    private final JButton bEscuchar = VentanaDigitales.boton("PARAR"), bYa = VentanaDigitales.boton("EMPEZAR YA"), bAcabar = VentanaDigitales.boton("ACABAR");
    private final JComboBox<String> cbModo = new JComboBox<>(), cbEntrada = new JComboBox<>();
    private final JCheckBox chkGuardar = new JCheckBox("Guardar solas las que lleguen", !"NO".equals(LibroGuardiaUI.ConfigApp.get(C_GUARDAR, "SI")));
    private final VentanaDigitales.Medidor medidor = new VentanaDigitales.Medidor();
    private final JLabel lblQue = VentanaDigitales.lbl(" ", VentanaDigitales.f(Font.BOLD, 15), TEXTO), lblAyuda = VentanaDigitales.lbl(" ", VentanaDigitales.f(Font.PLAIN, 13), GRIS);
    private final JProgressBar barra = new JProgressBar(0, 1000);
    private final DefaultListModel<File> modelo = new DefaultListModel<>();
    private final JList<File> lista = new JList<>(modelo);
    private final JButton bCarpeta = VentanaDigitales.boton("CARPETA"), bCopiar = VentanaDigitales.boton("COPIAR"), bBorrar = VentanaDigitales.boton("BORRAR");
    private final JCheckBox chkAltavoz = new JCheckBox("Oírlo por los altavoces", "SI".equals(LibroGuardiaUI.ConfigApp.get(EscuchaRtl.C_ALTAVOZ, "NO")));
    private final JButton bRtl = VentanaDigitales.boton("AJUSTES");
    private final JPanel filaRtl = new JPanel(new BorderLayout(6, 0));
    private JPanel cajaLista;
    private final JLabel lblCuantas = VentanaDigitales.lbl("RECIBIDAS", VentanaDigitales.f(Font.BOLD, 12), AMBAR);
    private final JPanel filaSonido = new JPanel(new CardLayout());
    private boolean poniendo = false;

    /** La que se está mirando de las guardadas (null = lo que llega), y la última recibida. */
    private BufferedImage mirando, ultima;
    private String quienEsUltima = "";

    VentanaSstv(LibroGuardiaUI app, VentanaDigitales dig) { this(app, dig, null); }
    VentanaSstv(LibroGuardiaUI app, VentanaSatelites sat) { this(app, null, sat); }
    private VentanaSstv(LibroGuardiaUI app, VentanaDigitales dig, VentanaSatelites sat) {
        super(new BorderLayout(8, 0));
        this.app = app;
        this.dig = dig;
        this.sat = sat;
        setBackground(FONDO);
        if (sat != null) setOpaque(false);
        setBorder(sat != null ? BorderFactory.createEmptyBorder(8, 0, 0, 0) : BorderFactory.createEmptyBorder(6, 8, 6, 8));
        JPanel izq = new JPanel(new BorderLayout(0, 6));
        izq.setOpaque(false);
        izq.add(lienzo, BorderLayout.CENTER);
        JPanel pie = new JPanel(new BorderLayout(10, 3));
        pie.setOpaque(false);
        barra.setBorderPainted(false);
        barra.setBackground(CAMPO);
        barra.setForeground(AMBAR);
        barra.setPreferredSize(new Dimension(100, 8));
        pie.add(lblQue, BorderLayout.NORTH);
        pie.add(barra, BorderLayout.CENTER);
        pie.add(lblAyuda, BorderLayout.SOUTH);
        izq.add(pie, BorderLayout.SOUTH);
        add(izq, BorderLayout.CENTER);
        preparar();
        add(sat != null ? columna() : derecha(), BorderLayout.EAST);
        new javax.swing.Timer(250, e -> { if (dig != null ? dig.cerrada() : !sat.isDisplayable()) ((javax.swing.Timer) e.getSource()).stop(); else if (isShowing()) pintar(); }).start();
    }
    private void decir(String t) { if (dig != null) dig.decir(t); else sat.avisar(t); }
    private long frecuencia() { return dig != null ? dig.frecuenciaEmisora() : sat.frecuencia(); }

    // ------------------------------------------------------------------ cómo está hecha
    /** 2.70: en Satélites: el sonido, las recibidas y sus botones. El modo, siempre automático. */
    private JComponent columna() {
        JPanel p = new JPanel(new BorderLayout(0, 6)), n = new JPanel(new BorderLayout(0, 6)), s = new JPanel(new BorderLayout());
        for (JPanel x : new JPanel[]{p, n, s, filaSonido}) x.setOpaque(false);
        p.setPreferredSize(new Dimension(216, 100));
        JLabel so = VentanaDigitales.lbl("Sonido", VentanaDigitales.f(Font.BOLD, 12), GRIS); so.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 6));   // el hueco, en el letrero: con la letra al 125 % no se corta
        s.add(so, BorderLayout.WEST);
        s.add(cbEntrada, BorderLayout.CENTER);
        filaSonido.add(s, "SONIDO");
        filaSonido.add(chkAltavoz, "RTL");
        n.add(filaSonido, BorderLayout.NORTH);
        n.add(lblCuantas, BorderLayout.SOUTH);
        p.add(n, BorderLayout.NORTH);
        p.add(recibidas(), BorderLayout.CENTER);
        return p;
    }
    private JComponent derecha() {
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.setOpaque(false);
        p.setPreferredSize(new Dimension(376, 100));
        JPanel r = new JPanel(new GridBagLayout());
        r.setOpaque(false);
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 3, 3, 3);
        g.fill = GridBagConstraints.HORIZONTAL;
        g.gridy = 0;
        g.gridx = 0; g.weightx = 0; r.add(VentanaDigitales.lbl("Sonido", VentanaDigitales.f(Font.BOLD, 12), GRIS), g);
        g.gridx = 1; g.weightx = 1; g.gridwidth = 2; r.add(cbEntrada, g);
        g.gridy = 1; g.gridwidth = 1;
        g.gridx = 0; g.weightx = 0; r.add(VentanaDigitales.lbl("Modo", VentanaDigitales.f(Font.BOLD, 12), GRIS), g);
        g.gridx = 1; g.weightx = 1; g.gridwidth = 2; r.add(cbModo, g);
        g.gridy = 2; g.gridx = 0; g.gridwidth = 3;
        JPanel bs = new JPanel(new GridLayout(1, 3, 6, 0));
        bs.setOpaque(false);
        for (JButton b : new JButton[]{bEscuchar, bYa, bAcabar}) { b.setFont(VentanaDigitales.f(Font.BOLD, 12)); b.setMargin(new Insets(2, 2, 2, 2)); bs.add(b); }
        r.add(bs, g);
        g.gridy = 3;
        chkGuardar.setOpaque(false);
        chkGuardar.setForeground(TEXTO);
        chkGuardar.setFocusable(false);
        r.add(chkGuardar, g);
        g.gridy = 4;
        filaRtl.setOpaque(false);
        bRtl.setFont(VentanaDigitales.f(Font.BOLD, 12));
        bRtl.setMargin(new Insets(2, 6, 2, 6));
        bRtl.setToolTipText("Del RTL-SDR: si está enchufado, si funciona, el programa que lo maneja y sus ajustes");
        bRtl.addActionListener(e -> VentanaRtl.abrir(app, this));
        filaRtl.add(chkAltavoz, BorderLayout.CENTER);
        filaRtl.add(bRtl, BorderLayout.EAST);
        filaRtl.setVisible(false);
        r.add(filaRtl, g);
        JPanel con = new JPanel(new BorderLayout(8, 0));
        con.setOpaque(false);
        con.add(r, BorderLayout.CENTER);
        JPanel m = new JPanel(new BorderLayout(0, 2));
        m.setOpaque(false);
        medidor.setPreferredSize(new Dimension(16, 60));
        JPanel mc = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0)) { @Override public void doLayout() { medidor.setBounds((getWidth() - 16) / 2, 0, 16, getHeight()); } };
        mc.setOpaque(false);
        mc.add(medidor);
        m.add(mc, BorderLayout.CENTER);
        m.add(medidor.etiqueta, BorderLayout.SOUTH);
        m.setPreferredSize(new Dimension(44, 100));
        con.add(m, BorderLayout.EAST);
        p.add(VentanaDigitales.caja("RECIBIR", con), BorderLayout.NORTH);
        cajaLista = VentanaDigitales.caja("RECIBIDAS", recibidas());
        p.add(cajaLista, BorderLayout.CENTER);
        return p;
    }
    /** Lo que hace cada cosa, esté donde esté. */
    private void preparar() {
        chkAltavoz.setOpaque(false);
        chkAltavoz.setForeground(TEXTO);
        chkAltavoz.setFocusable(false);
        chkAltavoz.addActionListener(e -> {
            LibroGuardiaUI.ConfigApp.put(EscuchaRtl.C_ALTAVOZ, chkAltavoz.isSelected() ? "SI" : "NO");
            if (EscuchaRtl.actual() != null && EscuchaRtl.actual().audio != null) EscuchaRtl.actual().audio.altavoz(chkAltavoz.isSelected());
        });
        cbModo.addItem(AUTO);
        if (sat == null) for (String x : Lector.modos()) cbModo.addItem(x);
        cbModo.setSelectedItem(LibroGuardiaUI.ConfigApp.get(C_MODO, AUTO));
        cbModo.setMaximumRowCount(16);
        cbModo.setToolTipText("Casi siempre, automático: lo dice la propia imagen al empezar");
        cbModo.addActionListener(e -> { LibroGuardiaUI.ConfigApp.put(C_MODO, modo()); lector.soloModo(modo().equals(AUTO) ? null : modo()); });
        lector.soloModo(modo().equals(AUTO) ? null : modo());
        cbEntrada.setToolTipText("De dónde llega el sonido. Con un walkie, ponlo junto al micrófono y elige aquí el micrófono");
        cbEntrada.addActionListener(e -> {
            if (poniendo || cbEntrada.getSelectedIndex() < 0) return;
            if (sat == null || !conRtl()) LibroGuardiaUI.ConfigApp.put(sat == null ? C_ENTRADA : C_SAT_ENTRADA, cbEntrada.getSelectedIndex() == 0 ? "" : conRtl() ? RTL : String.valueOf(cbEntrada.getSelectedItem()));
            if (escuchando) { parar(); arrancar(); }
        });
        cbEntrada.setPreferredSize(new Dimension(120, cbEntrada.getPreferredSize().height));      // los nombres de las tarjetas son largos: no ensanchan la caja
        bEscuchar.addActionListener(e -> { if (escuchando) parar(); else arrancar(); });
        bYa.setToolTipText("Empieza a dibujar ahora mismo, sin esperar al principio de la imagen. Para señales muy flojas. Con el modo en automático, en Robot 36");
        bYa.addActionListener(e -> { if (!escuchando) arrancar(); lector.empezarYa(modo().equals(AUTO) ? "Robot 36" : modo()); });
        bAcabar.setToolTipText("Da por acabada la que se está recibiendo y se queda con lo que haya");
        bAcabar.addActionListener(e -> lector.parar());
        chkGuardar.addActionListener(e -> LibroGuardiaUI.ConfigApp.put(C_GUARDAR, chkGuardar.isSelected() ? "SI" : "NO"));
    }
    private JComponent recibidas() {
        lista.setBackground(CAMPO);
        lista.setForeground(TEXTO);
        lista.setFixedCellHeight(78);
        lista.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        lista.setCellRenderer(new Pinta());
        lista.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) mirar(lista.getSelectedValue()); });
        lista.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) abrir(lista.getSelectedValue()); } });
        lista.setToolTipText("Un clic para verla aquí; dos, para abrirla");
        JScrollPane sp = new JScrollPane(lista);
        sp.setBorder(BorderFactory.createLineBorder(LINEA));
        sp.getVerticalScrollBar().setUnitIncrement(24);
        JPanel l = new JPanel(new BorderLayout(0, 6));
        l.setOpaque(false);
        l.add(sp, BorderLayout.CENTER);
        JPanel bl = new JPanel(new GridLayout(1, 3, 6, 0));
        bl.setOpaque(false);
        for (JButton b : new JButton[]{bCarpeta, bCopiar, bBorrar}) { b.setFont(VentanaDigitales.f(Font.BOLD, 12)); b.setMargin(new Insets(2, 2, 2, 2)); bl.add(b); }
        bCarpeta.setToolTipText("Abre la carpeta donde se guardan: Documentos → Libro de Guardia → SSTV");
        bCarpeta.addActionListener(e -> abrir(carpeta()));
        bCopiar.setToolTipText("Copia la imagen que se ve, para pegarla en un mensaje");
        bCopiar.addActionListener(e -> copiar());
        bBorrar.addActionListener(e -> borrar());
        l.add(bl, BorderLayout.SOUTH);
        return l;
    }
    private String modo() { return String.valueOf(cbModo.getSelectedItem()); }

    private void llenarEntradas() {
        poniendo = true;
        // la primera vez, la guardada; luego, la que se está viendo elegida
        String g = cbEntrada.getItemCount() == 0 || sat != null ? LibroGuardiaUI.ConfigApp.get(sat == null ? C_ENTRADA : C_SAT_ENTRADA, "") : cbEntrada.getSelectedIndex() <= 0 ? "" : conRtl() ? RTL : String.valueOf(cbEntrada.getSelectedItem());
        boolean ya = suyo() != null;
        cbEntrada.removeAllItems();
        cbEntrada.addItem(LA_DE_LA_EMISORA);
        if (sat == null || ya) cbEntrada.addItem(EL_RTL);
        for (String x : MotorDigitales.entradas()) cbEntrada.addItem(x);
        cbEntrada.setSelectedIndex(0);
        if (ya || g.equals(RTL)) cbEntrada.setSelectedItem(EL_RTL);
        else if (!g.isEmpty()) cbEntrada.setSelectedItem(g);      // si esa entrada ya no está, la de la emisora
        poniendo = false;
        filaRtl.setVisible(conRtl());
        if (sat != null) ((CardLayout) filaSonido.getLayout()).show(filaSonido, ya ? "RTL" : "SONIDO");
    }

    // ------------------------------------------------------------------ 2.69: con el RTL-SDR
    boolean conRtl() { return EL_RTL.equals(cbEntrada.getSelectedItem()); }
    /** El RTL-SDR, si está recibiendo para esta: en Satélites, a un satélite; en DIGITALES, una frecuencia fija. */
    private EscuchaRtl suyo() { EscuchaRtl e = EscuchaRtl.actual(); return e != null && e.audio != null && (sat != null ? e.sat != null : EscuchaRtl.SSTV.equals(e.para)) ? e : null; }
    private String porQueRtl = "";
    /** El que ya esté en marcha (lo ha abierto la ventana de los satélites) o, si no, en la última frecuencia. */
    private MotorDigitales.Fuente abrirRtl() throws Exception {
        EscuchaRtl e = suyo();
        porQueRtl = "";
        if (e == null) {
            String no = EscuchaRtl.actual() != null && EscuchaRtl.actual().sat != null ? "El RTL-SDR está recibiendo a " + EscuchaRtl.actual().sat.nombre() + " en la ventana Satélites." : EscuchaRtl.pega(app);
            if (no != null) { porQueRtl = no; throw new Exception(no); }
            long hz = Long.parseLong(LibroGuardiaUI.ConfigApp.get(C_RTL_HZ, "14230000"));
            e = fija(hz);
        }
        return e.audio;
    }
    private EscuchaRtl fija(long hz) {
        EscuchaRtl[] x = {null};
        x[0] = EscuchaRtl.fija(hz, VentanaDigitales.modoSstv(hz), () -> { if (x[0] != null && !x[0].activa()) porQueRtl = x[0].fin(); pintar(); });
        x[0].audio.altavoz(chkAltavoz.isSelected());
        return x[0];
    }
    /** Los botones de las bandas, con el RTL-SDR: se mueve él y no la emisora. */
    void sintonizar(long hz) {
        LibroGuardiaUI.ConfigApp.put(C_RTL_HZ, "" + hz);
        parar();
        arrancar();
    }

    // ------------------------------------------------------------------ escuchar
    void activar() {
        EscuchaRtl e = suyo();
        MotorDigitales.Fuente f = fuente;
        if (escuchando && e != null && f != e.audio) {      // se acaba de abrir: se deja lo que se estuviera oyendo
            fuente = null;
            parar();
            if (f != null) f.close();
        }
        if (!escuchando) arrancar();
        leerCarpeta();
    }
    void desactivar() { lector.parar(); parar(); if (laQueEscucha == this) laQueEscucha = null; }

    private void arrancar() {
        cedida = false;
        llenarEntradas();
        if (!conRtl()) {
            if (laQueEscucha != null && laQueEscucha != this) { laQueEscucha.lector.parar(); laQueEscucha.parar(); laQueEscucha.cedida = true; }
            laQueEscucha = this;
        } else if (laQueEscucha == this) laQueEscucha = null;
        String e = cbEntrada.getSelectedIndex() <= 0 ? null : String.valueOf(cbEntrada.getSelectedItem());
        if (conRtl()) try { fuente = abrirRtl(); } catch (Exception ex) { pintar(); return; }
        else try {
            fuente = e == null ? MotorDigitales.tarjeta(AudioEmisora.entrada(), VentanaDigitales.canalEntrada()) : MotorDigitales.tarjeta(e, "AUTO");
        } catch (Exception ex) {
            fuente = MotorDigitales.audioDeDigitales();   // la tarjeta la está usando otra parte de DIGITALES: se usa su mismo audio
        }
        escuchando = true;
        sonidoMs = System.currentTimeMillis();
        bEscuchar.setText("PARAR");
        MotorDigitales.Fuente f = fuente;
        Thread h = new Thread(() -> bucle(f), "SSTV-RX");
        h.setDaemon(true);
        h.start();
        pintar();
    }
    private void parar() {
        escuchando = false;
        bEscuchar.setText("ESCUCHAR");
        MotorDigitales.Fuente f = fuente;
        fuente = null;
        if (f != null) try { f.close(); } catch (Exception ignored) { }
        if (f instanceof AudioRtl) EscuchaRtl.parar("");
        medidor.ponerNivel(nivel = 0);
        pintar();
    }
    private void bucle(MotorDigitales.Fuente f) {
        float[] b = new float[600];
        double suma = 0;
        int van = 0;
        while (escuchando && fuente == f) {
            int n;
            try { n = f.leer(b); } catch (Exception e) { break; }
            if (n <= 0) continue;
            lector.procesa(b, n);
            for (int i = 0; i < n; i++) suma += b[i] * (double) b[i];
            if ((van += n) >= Lector.FS / 4) {
                double db = 10 * Math.log10(suma / van + 1e-9);
                medidor.ponerNivel(nivel = Math.max(0, db));
                if (db > 3) sonidoMs = System.currentTimeMillis();
                suma = van = 0;
            }
        }
    }

    // ------------------------------------------------------------------ lo que llega
    /** De dónde viene: el satélite que se está siguiendo o, si no, la banda; y la frecuencia, si se sabe. */
    private String[] dondeEstoy() {
        SeguirSatelite s = SeguirSatelite.actual();
        EscuchaRtl e = conRtl() ? suyo() : null;
        if (e != null) return new String[]{e.sat != null ? e.sat.nombre() : String.valueOf(app.bandaPorFrecuencia(e.baja())), mhz(e.baja())};
        if (s != null && s.enMarcha()) return new String[]{s.sat.nombre(), mhz(s.baja())};
        if (sat != null) return sat.pasando();      // con un walkie al lado, o moviendo la emisora a mano
        if (cbEntrada.getSelectedIndex() > 0) return new String[]{"", ""};      // no viene de la emisora: no se sabe
        long hz = LibroGuardiaUI.catConectado ? dig.frecuenciaEmisora() : 0;
        String b = hz > 0 ? app.bandaPorFrecuencia(hz) : null;
        return new String[]{b == null ? "" : b, hz > 0 ? mhz(hz) : ""};
    }
    private static String mhz(long hz) { return String.format(Locale.US, "%.3f", hz / 1e6); }

    /** En el hilo del sonido. */
    private void acaba(Lector.Imagen i) {
        if (i == null) return;
        BufferedImage b = new BufferedImage(i.ancho(), i.alto(), BufferedImage.TYPE_INT_RGB);
        b.setRGB(0, 0, i.ancho(), i.alto(), i.pixeles(), 0, i.ancho());
        String[] s = sitio;
        File f = null;
        if (chkGuardar.isSelected()) try { f = guardar(b, i, s); } catch (Exception e) { System.err.println("[SSTV] No se puede guardar: " + e); }
        File g = f;
        SwingUtilities.invokeLater(() -> {
            ultima = b;
            quienEsUltima = i.modo() + (s[0].isEmpty() ? "" : " · " + s[0]) + (i.entera() ? "" : " · incompleta") + (g != null ? " · guardada" : chkGuardar.isSelected() ? " · no se ha podido guardar" : " · sin guardar");
            if (g != null) { modelo.add(0, g); contar(); }
            pintar();
        });
        System.out.println("[SSTV] " + i.modo() + ": " + i.lineas() + " de " + i.alto() + " líneas, limpia " + i.limpia() + " %" + (i.cabecera() ? "" : ", empezada a medias"));
    }

    static File carpeta() {
        File f = new File(System.getProperty("user.home"), "Documents" + File.separator + CarpetaDatos.NOMBRE + File.separator + "SSTV");
        f.mkdirs();
        return f;
    }
    /** «20261230-211402_UMKA-1_437.625_Robot 36.jpg»: la fecha (UTC), de dónde venía, los MHz y el modo. */
    private static File guardar(BufferedImage b, Lector.Imagen i, String[] s) throws java.io.IOException {
        File f = new File(carpeta(), CUANDO.format(Instant.ofEpochMilli(i.empieza())) + "_" + s[0].replaceAll("[^\\p{L}\\p{N} -]", "-") + "_" + s[1] + "_" + i.modo() + ".jpg");
        ImageWriter w = ImageIO.getImageWritersByFormatName("jpg").next();
        try (var o = ImageIO.createImageOutputStream(f)) {
            ImageWriteParam p = w.getDefaultWriteParam();
            p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            p.setCompressionQuality(0.93f);
            w.setOutput(o);
            w.write(null, new IIOImage(b, null, null), p);
        } finally { w.dispose(); }
        return f;
    }

    // ------------------------------------------------------------------ las recibidas
    private void leerCarpeta() {
        File[] l = carpeta().listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".jpg"));
        if (l == null) l = new File[0];
        Arrays.sort(l, Comparator.comparing(File::getName).reversed());
        List<File> hay = Collections.list(modelo.elements());
        if (hay.equals(Arrays.asList(l))) return;
        modelo.clear();
        for (File f : l) modelo.addElement(f);
        contar();
    }
    private void contar() {
        lblCuantas.setText("RECIBIDAS" + (modelo.isEmpty() ? "" : ": " + modelo.size()));
        if (cajaLista == null) return;
        ((javax.swing.border.TitledBorder) ((javax.swing.border.CompoundBorder) cajaLista.getBorder()).getOutsideBorder()).setTitle(" RECIBIDAS" + (modelo.isEmpty() ? "" : ": " + modelo.size()) + " ");
        cajaLista.repaint();
    }
    private void mirar(File f) {
        if (f == null) { mirando = null; pintar(); return; }
        try { mirando = ImageIO.read(f); } catch (Exception e) { mirando = null; }
        pintar();
    }
    private void abrir(File f) {
        if (f == null) return;
        try { Desktop.getDesktop().open(f); } catch (Exception e) { decir("No se puede abrir " + f.getName()); }
    }
    private void copiar() {
        BufferedImage b = loQueSeVe();
        if (b == null) return;
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new Transferable() {
            @Override public DataFlavor[] getTransferDataFlavors() { return new DataFlavor[]{DataFlavor.imageFlavor}; }
            @Override public boolean isDataFlavorSupported(DataFlavor x) { return x.equals(DataFlavor.imageFlavor); }
            @Override public Object getTransferData(DataFlavor x) { return b; }
        }, null);
        decir("Imagen copiada: pégala donde quieras con Ctrl + V.");
    }
    private void borrar() {
        File f = lista.getSelectedValue();
        if (f == null) return;
        boolean papelera = Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH);
        Object[] op = {"Borrar", "No"};
        if (JOptionPane.showOptionDialog(this, papelera ? "¿Borrar esta imagen? Irá a la papelera." : "¿Borrar esta imagen? No se podrá recuperar.", "SSTV", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, op, op[1]) != 0) return;
        if (!(papelera ? Desktop.getDesktop().moveToTrash(f) : f.delete())) { decir("No se ha podido borrar."); return; }
        modelo.removeElement(f);
        contar();
    }

    /** Lo que hay en el nombre: cuándo, dónde, los MHz y el modo. */
    static String[] datos(File f) {
        String[] p = f.getName().replaceFirst("\\.[^.]+$", "").split("_", -1);
        if (p.length != 4) return new String[]{f.getName(), "", "", ""};
        try { p[0] = LocalDateTime.parse(p[0], DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")).format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")) + " UTC"; } catch (RuntimeException otroNombre) { return new String[]{f.getName(), "", "", ""}; }
        return p;
    }
    /** Las miniaturas se hacen aparte, según se van viendo, y solo se quedan las últimas. */
    private final Map<File, Icon> minis = new LinkedHashMap<>(16, 0.75f, true) { @Override protected boolean removeEldestEntry(Map.Entry<File, Icon> e) { return size() > 60; } };
    private final ExecutorService aparte = new ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> { Thread t = new Thread(r, "SSTV-miniaturas"); t.setDaemon(true); return t; }) ;
    private final class Pinta extends DefaultListCellRenderer {
        @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean foco) {
            File f = (File) v;
            String[] d = datos(f);
            String s = d[1] + (d[2].isEmpty() ? "" : (d[1].isEmpty() ? "" : " · ") + d[2] + " MHz");
            String t = sat != null ? "<b>" + d[0].replaceFirst(" (\\d\\d:)", "</b><br>$1") + "<br>" + (d[1].isEmpty() ? "" : d[1] + "<br>") + d[3] : "<b>" + d[0] + "</b><br>" + (s.isEmpty() ? "" : s + "<br>") + d[3];      // en Satélites hay menos sitio a lo ancho
            super.getListCellRendererComponent(l, "<html>" + t + "</html>", i, sel, false);
            setBackground(sel ? new Color(48, 70, 104) : CAMPO);
            setForeground(TEXTO);
            setFont(VentanaDigitales.f(Font.PLAIN, 12));
            setIconTextGap(10);
            setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, LINEA), BorderFactory.createEmptyBorder(3, 5, 3, 5)));
            Icon m = minis.get(f);
            if (m == null) { minis.put(f, m = new ImageIcon(new BufferedImage(90, 68, BufferedImage.TYPE_INT_RGB))); aparte.execute(() -> mini(f)); }
            setIcon(m);
            return this;
        }
    }
    private void mini(File f) {
        try {
            BufferedImage b = ImageIO.read(f), m = new BufferedImage(90, 68, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = m.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            double k = Math.min(90.0 / b.getWidth(), 68.0 / b.getHeight());
            int w = (int) (b.getWidth() * k), h = (int) (b.getHeight() * k);
            g.drawImage(b, (90 - w) / 2, (68 - h) / 2, w, h, null);
            g.dispose();
            SwingUtilities.invokeLater(() -> { minis.put(f, new ImageIcon(m)); lista.repaint(); });
        } catch (Exception noEsImagen) { }
    }

    // ------------------------------------------------------------------ lo que se ve
    private BufferedImage viva;
    /** La que se está recibiendo, hasta donde ha llegado. */
    private BufferedImage recibiendo() {
        int w = lector.ancho(), h = lector.alto(), n = Math.min(lector.linea(), h);
        int[] p = lector.pixeles();
        if (p == null || w <= 0 || h <= 0 || p.length < w * h) return null;
        if (viva == null || viva.getWidth() != w || viva.getHeight() != h) viva = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        if (n < h) viva.setRGB(0, n, w, h - n, new int[w * (h - n)], 0, w);
        if (n > 0) viva.setRGB(0, 0, w, n, p, 0, w);
        return viva;
    }
    private BufferedImage loQueSeVe() { return mirando != null ? mirando : lector.recibiendo() ? recibiendo() : ultima; }

    private boolean volviendo = false;
    private void pintar() {
        if (sat != null && conRtl() && suyo() == null && !volviendo) {      // se ha acabado con el RTL-SDR: otra vez el sonido de siempre
            volviendo = true;      // parar y arrancar también pintan
            try { lector.parar(); parar(); arrancar(); } finally { volviendo = false; }
            return;
        }
        boolean r = lector.recibiendo();
        int l = lector.linea(), h = Math.max(1, lector.alto());
        bAcabar.setEnabled(r);
        bCopiar.setEnabled(mirando != null || r || ultima != null);
        bBorrar.setEnabled(lista.getSelectedValue() != null);
        barra.setValue(r ? 1000 * Math.min(l, h) / h : 0);
        if (r) {
            int limpia = lector.limpia(), c = lector.corrida();
            lblQue.setText("Recibiendo " + lector.modo() + ": " + 100 * Math.min(l, h) / h + " % · señal " + (l < 10 ? "…" : limpia >= 80 ? "buena" : limpia >= 45 ? "regular" : "floja") + (mirando != null ? " (estás viendo otra)" : ""));
            lblQue.setForeground(VERDE);
            boolean lsb = (LibroGuardiaUI.catConectado || conRtl()) && frecuencia() < 10_000_000, fm = frecuencia() >= 100_000_000;
            lblAyuda.setText(Math.abs(c) < 45 || fm ? " " : "Estás un poco fuera de sintonía: " + (c > 0 != lsb ? "sube" : "baja") + " el dial unos " + Math.round(Math.abs(c) / 10.0) * 10 + " Hz.");
        } else {
            lblQue.setForeground(TEXTO);
            EscuchaRtl e = conRtl() ? suyo() : null;
            String como = sat != null ? "Elige un pase y recíbelo con los botones de abajo." : "Pulsa ESCUCHAR para recibir imágenes.";
            if (cedida) { lblQue.setText("Parado."); lblAyuda.setText(sat != null ? "Las imágenes se están recibiendo en DIGITALES." : "Las imágenes se están recibiendo en Satélites. Con ESCUCHAR se reciben aquí."); }
            else if (conRtl() && (e == null || !escuchando)) { lblQue.setText("El RTL-SDR está parado."); lblAyuda.setText(!porQueRtl.isEmpty() ? porQueRtl : como); if (escuchando) parar(); }
            else if (e != null) {
                lblQue.setText(e.texto().isEmpty() ? "Esperando una imagen…" : e.texto());
                lblAyuda.setText("RTL-SDR en " + mhz(e.baja()) + " MHz (" + (e.sat != null ? e.sat.nombre() + ", " : "") + e.modo + ") · " + (e.senal() > 5 ? "señal " + Math.round(e.senal()) + " dB" : "todavía no se oye nada") + (ultima == null ? "" : " · la última: " + quienEsUltima));
            }
            else if (!escuchando) { lblQue.setText("Parado."); lblAyuda.setText(como); }
            else if (System.currentTimeMillis() - sonidoMs > 5000) { lblQue.setText("No llega sonido."); lblAyuda.setText(sat != null ? ultima != null ? "La última: " + quienEsUltima : como : "Mira de dónde viene el sonido (arriba a la derecha) y que la emisora no esté en silencio."); }
            else { lblQue.setText("Esperando una imagen…"); lblAyuda.setText(ultima == null ? "Cuando llegue, se irá dibujando sola. No hace falta tocar nada." : "La última: " + quienEsUltima); }
        }
        // la imagen solo se vuelve a dibujar si ha cambiado algo
        Object que = mirando != null ? mirando : r ? "llega" : ultima;
        int linea = mirando == null && r ? l : -1;
        if (que != visto || linea != lineaVista) { visto = que; lineaVista = linea; lienzo.repaint(); }
    }
    private Object visto = this;
    private int lineaVista = -1;

    private final class Lienzo extends JComponent {
        Lienzo() { setPreferredSize(new Dimension(400, 300)); }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setColor(new Color(10, 14, 22));
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setColor(LINEA);
            g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
            BufferedImage b = loQueSeVe();
            if (b != null) {
                double k = Math.min((getWidth() - 2.0) / b.getWidth(), (getHeight() - 2.0) / b.getHeight());
                int w = (int) (b.getWidth() * k), h = (int) (b.getHeight() * k), x = (getWidth() - w) / 2, y = (getHeight() - h) / 2;
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(b, x, y, w, h, null);
                if (mirando == null && lector.recibiendo()) { int yl = y + (int) (Math.min(lector.linea(), b.getHeight()) * k); g.setColor(AMBAR); g.drawLine(x, yl, x + w, yl); }
            } else {
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setFont(VentanaDigitales.f(Font.PLAIN, sat != null ? 13 : 15));
                g.setColor(GRIS);
                String[] t = sat != null ? new String[]{"Aquí se ven las imágenes según llegan.", "Con el RTL-SDR o con la emisora: los botones de abajo.", "Con un walkie: junto al micrófono, y elígelo en «Sonido»."}
                        : new String[]{"Aquí se ven las imágenes que llegan por radio.", "Estación Espacial y satélites: en SATÉLITES, pestaña IMÁGENES.", "HF y CB: elige la banda arriba."};
                FontMetrics fm = g.getFontMetrics();
                for (int i = 0; i < t.length; i++) g.drawString(t[i], (getWidth() - fm.stringWidth(t[i])) / 2, getHeight() / 2 + (i - 1) * 24);
            }
            g.dispose();
        }
    }
}
