import tiempo.Foto;
import tiempo.Meteor;

import javax.imageio.*;
import javax.imageio.stream.ImageInputStream;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;

/**
 * 2.69: las fotos del tiempo de los METEOR, con un RTL-SDR: se van viendo según llegan y, al acabar el pase, se guardan solas en Documentos\Libro de Guardia\Fotos del tiempo.
 * No hay que elegir nada: el programa busca la señal, prueba la otra frecuencia si en una no hay nada, y pone la foto derecha.
 */
final class VentanaTiempo extends JDialog {
    private static final Color CLARO = new Color(226, 232, 242), VERDE = new Color(96, 214, 128), NARANJA = new Color(255, 170, 70), OSCURO = new Color(10, 14, 22);
    private static final DateTimeFormatter CUANDO = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);
    private static final int MINIMO = 160;      // líneas: con menos no se guarda nada
    private static VentanaTiempo abierta;

    private final LibroGuardiaUI app;
    private final JLabel nombre = new JLabel("Fotos del tiempo"), cuando = new JLabel(" "), senal = new JLabel("—"), datos = new JLabel("—"), lineas = new JLabel("—");
    private final JLabel estado = new JLabel(" ") { @Override public Dimension getPreferredSize() { return new Dimension(300, super.getPreferredSize().height); } };
    private final JComboBox<String> vista = new JComboBox<>();
    private final JButton parar = new JButton("PARAR Y GUARDAR"), carpeta = new JButton("Abrir la carpeta"), borrar = new JButton("Borrar"), ajustes = new JButton("Ajustes del RTL-SDR");
    /** Mirando una guardada, en vez de «Ver» sale el botón para volver a la del pase. */
    private final JPanel elegir = new JPanel(new CardLayout());
    private final JButton volver = new JButton("Ver la que está llegando");
    private final DefaultListModel<File> modelo = new DefaultListModel<>();
    private final JList<File> lista = new JList<>(modelo);
    private final Lienzo lienzo = new Lienzo();
    private final JScrollPane rollo = new JScrollPane(lienzo, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
    private final javax.swing.Timer reloj = new javax.swing.Timer(500, e -> latido());

    // el pase que se está recibiendo
    private Meteor meteor;
    private EscuchaRtl escucha;
    private Satelites.Satelite sat;
    private Orbita.Sitio sitio;
    private Orbita.Pase pase;
    private boolean alNorte;
    private long empezoMs, cambioMs, vistoMs, otraMs;
    private int pintadas = -1;
    private boolean montando = false;
    private boolean poniendo = false;
    private String ultimoFin = "";

    static void abrir(LibroGuardiaUI app) {
        if (abierta == null) { abierta = new VentanaTiempo(app); abierta.setVisible(true); }
        abierta.leerCarpeta();
        abierta.toFront();
    }
    static void recibir(LibroGuardiaUI app, Satelites.Satelite s, Satelites.Canal c, Orbita.Sitio sitio, Orbita.Pase p) {
        abrir(app);
        abierta.empezar(s, c, sitio, p);
    }

    private VentanaTiempo(LibroGuardiaUI app) {
        super(app, "Fotos del tiempo", false);
        this.app = app;
        JPanel todo = new JPanel(new BorderLayout(12, 10));
        todo.setBackground(EstiloB26.FONDO);
        todo.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));

        JPanel t = new JPanel(new GridLayout(2, 1, 0, 2));
        t.setOpaque(false);
        nombre.setFont(new Font("Arial", Font.BOLD, 22));
        nombre.setForeground(EstiloB26.AMBAR);
        cuando.setFont(new Font("Arial", Font.BOLD, 14));
        cuando.setForeground(CLARO);
        t.add(nombre);
        t.add(cuando);
        JPanel n = new JPanel(new GridLayout(1, 3, 8, 0));
        n.setOpaque(false);
        n.add(dato("SEÑAL", senal, "Lo que sobresale la señal del ruido. Con 4 dB o más ya sale la foto"));
        n.add(dato("DATOS", datos, "Si lo que llega se entiende sin fallos"));
        n.add(dato("LÍNEAS", lineas, "Las líneas de foto que han llegado. Un pase entero tiene unas 4.000"));
        n.setPreferredSize(new Dimension(420, 62));
        JPanel norte = new JPanel(new BorderLayout(10, 0));
        norte.setOpaque(false);
        norte.add(t, BorderLayout.CENTER);
        norte.add(n, BorderLayout.EAST);
        todo.add(norte, BorderLayout.NORTH);

        rollo.setPreferredSize(new Dimension(760, 520));
        rollo.getViewport().setBackground(OSCURO);
        rollo.getVerticalScrollBar().setUnitIncrement(40);
        rollo.getViewport().addComponentListener(new ComponentAdapter() { @Override public void componentResized(ComponentEvent e) { pintadas = -1; lienzo.medir(); } });
        todo.add(rollo, BorderLayout.CENTER);

        JPanel der = new JPanel(new BorderLayout(0, 8));
        der.setOpaque(false);
        der.setPreferredSize(new Dimension(270, 100));
        JPanel v = new JPanel(new BorderLayout(8, 0));
        v.setOpaque(false);
        v.add(nota("Ver:"), BorderLayout.WEST);
        v.add(vista, BorderLayout.CENTER);
        vista.setToolTipText("De día, en color; de noche, el infrarrojo. También cada canal por separado");
        vista.addActionListener(e -> { if (!poniendo) { pintadas = -1; latido(); } });
        volver.setToolTipText("Deja de mirar la guardada");
        volver.addActionListener(e -> lista.clearSelection());
        elegir.setOpaque(false);
        elegir.add(v, "ver");
        elegir.add(volver, "volver");
        der.add(elegir, BorderLayout.NORTH);
        lista.setFixedCellHeight(86);
        lista.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        lista.setCellRenderer(new Pinta());
        lista.setToolTipText("Un clic para verla aquí; dos, para abrirla");
        lista.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) mirar(lista.getSelectedValue()); });
        lista.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2 && lista.getSelectedValue() != null) abrirArchivo(lista.getSelectedValue()); } });
        JScrollPane sl = new JScrollPane(lista);
        sl.getVerticalScrollBar().setUnitIncrement(24);
        der.add(sl, BorderLayout.CENTER);
        JPanel bl = new JPanel(new GridLayout(1, 2, 8, 0));
        bl.setOpaque(false);
        carpeta.addActionListener(e -> abrirArchivo(carpeta()));
        carpeta.setToolTipText("Documentos → Libro de Guardia → Fotos del tiempo");
        borrar.addActionListener(e -> borrar());
        bl.add(carpeta);
        bl.add(borrar);
        der.add(bl, BorderLayout.SOUTH);
        todo.add(der, BorderLayout.EAST);

        estado.setFont(new Font("Arial", Font.BOLD, 13));
        JButton cerrar = new JButton("Cerrar");
        cerrar.addActionListener(e -> cerrar());
        ajustes.setToolTipText("Ganancia y corrección, y corriente para el amplificador de la antena");
        ajustes.addActionListener(e -> EscuchaRtl.ajustes(this));
        parar.putClientProperty(EstiloB26.PRINCIPAL, Boolean.TRUE);
        parar.setToolTipText("Deja de recibir y guarda lo que haya llegado");
        parar.addActionListener(e -> EscuchaRtl.parar(""));
        JPanel bs = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        bs.setOpaque(false);
        for (JButton b : new JButton[]{ajustes, cerrar, parar}) bs.add(b);
        JPanel sur = new JPanel(new BorderLayout(10, 0));
        sur.setOpaque(false);
        sur.add(estado, BorderLayout.CENTER);
        sur.add(bs, BorderLayout.EAST);
        todo.add(sur, BorderLayout.SOUTH);
        setContentPane(todo);
        getRootPane().registerKeyboardAction(x -> cerrar(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() { @Override public void windowClosing(WindowEvent e) { cerrar(); } });
        pack();
        setMinimumSize(new Dimension(900, Math.min(600, EstiloB26.altoPantalla() - 60)));
        Rectangle r = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(1180, r.width - 20), Math.min(820, r.height - 40));
        setLocationRelativeTo(app);
        latido();
        reloj.start();
    }
    private static JLabel nota(String t) { JLabel l = new JLabel(t); l.setFont(new Font("Arial", Font.PLAIN, 13)); l.setForeground(EstiloB26.NOTA); return l; }
    private static JComponent dato(String titulo, JLabel valor, String ayuda) {
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.setBorder(new EstiloB26.Recuadro(""));
        JLabel l = nota(titulo);
        l.setHorizontalAlignment(SwingConstants.CENTER);
        valor.setHorizontalAlignment(SwingConstants.CENTER);
        valor.setFont(new Font("Arial", Font.BOLD, 18));
        valor.setForeground(CLARO);
        p.add(l, BorderLayout.NORTH);
        p.add(valor, BorderLayout.CENTER);
        p.setToolTipText(ayuda);
        valor.setToolTipText(ayuda);
        return p;
    }

    // ------------------------------------------------------------------ recibir
    private void empezar(Satelites.Satelite s, Satelites.Canal c, Orbita.Sitio donde, Orbita.Pase p) {
        if (recibiendo()) EscuchaRtl.parar("");
        lista.clearSelection();
        sat = s;
        sitio = donde;
        pase = p;
        ultimoFin = "";
        alNorte = haciaElNorte(s.orbita(), p);
        Meteor m = meteor = new Meteor();
        empezoMs = cambioMs = System.currentTimeMillis();
        pintadas = -1;
        lienzo.foto = null;
        lienzo.medir();
        EscuchaRtl[] x = {null};
        x[0] = escucha = EscuchaRtl.satelite(s, c, donde, p, c.bajaDe(), (iq, k) -> m.muestras(iq, k), () -> {
            EscuchaRtl e = x[0];
            if (e != null && !e.activa() && escucha == e) acabar(e.fin());
            latido();
        });
        latido();
    }
    /** ¿Va hacia el norte? Entonces la foto llega cabeza abajo. */
    private static boolean haciaElNorte(Orbita o, Orbita.Pase p) {
        double min = ((p.sale() + p.pone()) / 2.0 - o.epocaMs) / 60_000;
        return o.posicion(min + 0.5)[2] > o.posicion(min - 0.5)[2];
    }
    private boolean recibiendo() { return escucha != null && escucha.activa(); }

    private void acabar(String motivo) {
        Foto f = meteor.foto();
        String de = motivo.isEmpty() ? "" : motivo + ". ";
        String mhz = String.format(Locale.US, "%.3f", escucha.baja() / 1e6), quien = sat.nombre();
        escucha = null;
        lienzo.repaint();
        if (f.lineas() < MINIMO) {
            ultimoFin = de + (f.lineas() > 0 ? "Han llegado muy pocas líneas: no se guarda." : vistoMs >= empezoMs ? "Se ha oído el satélite, pero no han salido datos." : "No se ha oído el satélite.")
                    + (sat.norad() == 57166 ? " Este está averiado desde el 25 de diciembre de 2026: prueba con el METEOR-M2 4." : " Hace falta una antena para 137 MHz (un dipolo en V) y que vea el cielo.");
            return;
        }
        ultimoFin = de + "Guardando la foto…";
        boolean girar = alNorte;
        long cuandoMs = empezoMs;
        new Thread(() -> {
            String t;
            List<File> hechas = new ArrayList<>();
            try {
                List<String> v = f.vistas(), van = new ArrayList<>(v.subList(0, 1));
                for (String x : new String[]{Foto.COLOR, Foto.CALOR}) if (v.contains(x) && !van.contains(x)) van.add(x);
                for (String x : van) hechas.add(guardar(f.imagen(x, Foto.ANCHO, girar), cuandoMs, quien, mhz, x));
                t = de + (hechas.size() == 1 ? "Foto guardada." : "Guardadas " + hechas.size() + " fotos del pase.");
            } catch (Exception | OutOfMemoryError e) { System.err.println("[Fotos del tiempo] " + e); t = de + "No se ha podido guardar la foto."; }
            String u = t;
            SwingUtilities.invokeLater(() -> { ultimoFin = u; for (File x : hechas) if (!modelo.contains(x)) modelo.add(0, x); latido(); });
        }, "Fotos del tiempo").start();
    }
    static File carpeta() {
        File f = new File(System.getProperty("user.home"), "Documents" + File.separator + CarpetaDatos.NOMBRE + File.separator + "Fotos del tiempo");
        f.mkdirs();
        return f;
    }
    private static File guardar(BufferedImage b, long ms, String quien, String mhz, String vista) throws java.io.IOException {
        File f = new File(carpeta(), CUANDO.format(Instant.ofEpochMilli(ms)) + "_" + quien.replaceAll("[^\\p{L}\\p{N} -]", "-") + "_" + mhz + "_" + vista + ".jpg");
        ImageWriter w = ImageIO.getImageWritersByFormatName("jpg").next();
        try (var o = ImageIO.createImageOutputStream(f)) {
            ImageWriteParam p = w.getDefaultWriteParam();
            p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            p.setCompressionQuality(0.86f);
            w.setOutput(o);
            w.write(null, new IIOImage(b, null, null), p);
        } finally { w.dispose(); }
        return f;
    }

    // ------------------------------------------------------------------ lo que se ve
    private void latido() {
        if (!isDisplayable()) return;
        long ahora = System.currentTimeMillis();
        boolean r = recibiendo();
        Foto f = meteor == null ? null : meteor.foto();
        parar.setEnabled(r);
        borrar.setEnabled(lista.getSelectedValue() != null);
        File mirada = lista.getSelectedValue();
        volver.setText(r ? "Ver la que está llegando" : "Ver la del último pase");
        ((CardLayout) elegir.getLayout()).show(elegir, mirada != null && f != null && (r || f.lineas() > 0) ? "volver" : "ver");
        nombre.setText(mirada != null ? VentanaSstv.datos(mirada)[1] : sat != null ? sat.nombre() : "Fotos del tiempo");
        if (mirada != null) cuando.setText(VentanaSstv.datos(mirada)[0] + " · " + VentanaSstv.datos(mirada)[3]);
        else if (r) cuando.setText(ahora < pase.sale() ? "Empieza en " + dura(pase.sale() - ahora) : "Pasando ahora: quedan " + dura(pase.pone() - ahora));
        else cuando.setText(sat == null ? "Para recibir una: Utilidades → Satélites → «Para escuchar: fotos del tiempo»" : " ");
        if (r && meteor.oye()) vistoMs = ahora;
        senal.setText(r && meteor.oye() ? String.format(Locale.GERMANY, "%.0f dB", Math.max(0, meteor.senal())) : "—");
        datos.setText(!r || !meteor.oye() ? "—" : meteor.datos() ? "Bien" : "Flojos");
        datos.setForeground(r && meteor.datos() ? VERDE : CLARO);
        lineas.setText(f == null || f.lineas() == 0 ? "—" : String.format(Locale.GERMANY, "%,d", f.lineas()));
        ponerVistas(f);
        if (r) {
            String hz = String.format(Locale.US, "%.3f", escucha.baja() / 1e6);
            Orbita.Vista v = sat.orbita().desde(sitio, ahora);
            double alto = v == null ? 0 : v.altura();
            if (!escucha.texto().isEmpty()) decir(escucha.texto(), EstiloB26.AMBAR);
            else if (ahora < pase.sale()) decir("Preparado en " + hz + " MHz. Empieza solo cuando salga el satélite.", CLARO);
            else if (meteor.datos()) decir("Recibiendo la foto en " + hz + " MHz. EN PRUEBAS.", VERDE);
            else if (meteor.oye()) decir("Se oye en " + hz + " MHz, pero todavía flojo.", EstiloB26.AMBAR);
            else if (f.lineas() > 0) decir("Se ha perdido la señal. Se sigue buscando en " + hz + " MHz.", NARANJA);
            else decir("Buscando la señal en " + hz + " MHz…", EstiloB26.AMBAR);
            // si en esta no hay nada, se prueba la otra que usan
            if (!meteor.oye() && f.lineas() == 0 && alto > 6 && ahora - Math.max(cambioMs, pase.sale()) > 12_000 && escucha.texto().isEmpty()) {
                cambioMs = ahora;
                List<Long> l = new ArrayList<>();
                for (Satelites.Canal c : sat.canales()) if (c.que().equals(Satelites.TIEMPO)) l.add(c.bajaDe());
                if (l.size() > 1) escucha.baja(l.get((l.indexOf(escucha.baja()) + 1) % l.size()));
            } else if (meteor.oye()) cambioMs = ahora;
        } else decir(ultimoFin.isEmpty() ? modelo.isEmpty() && sat == null ? "Todavía no hay ninguna foto guardada." : " " : ultimoFin, CLARO);
        if (mirada == null && !montando && f != null && f.lineas() > 0 && f.lineas() != pintadas && (pintadas < 0 || ahora > otraMs) && vista.getSelectedItem() != null) montar(f, vista.getSelectedItem().toString());
    }
    /** Se vuelve a montar cada par de segundos y solo si ha llegado algo; aparte, y sin gastar nunca más de un poco: con una foto muy larga, más de tarde en tarde. */
    private void montar(Foto f, String que) {
        montando = true;
        pintadas = f.lineas();
        int ancho = Math.max(200, rollo.getViewport().getWidth());
        boolean girar = alNorte;
        aparte.execute(() -> {
            long t = System.nanoTime();
            BufferedImage b = null;
            try { b = f.imagen(que, ancho, girar); } catch (RuntimeException e) { System.err.println("[Fotos del tiempo] " + e); }
            long tarda = (System.nanoTime() - t) / 1_000_000;
            BufferedImage im = b;
            SwingUtilities.invokeLater(() -> {
                montando = false;
                otraMs = System.currentTimeMillis() + Math.max(2000, 25 * tarda);
                if (im == null || meteor == null || meteor.foto() != f || lista.getSelectedValue() != null) return;
                JScrollBar s = rollo.getVerticalScrollBar();
                boolean alFinal = lienzo.foto == null || (girar ? s.getValue() < 40 : s.getValue() + s.getVisibleAmount() > s.getMaximum() - 40);
                lienzo.foto = im;
                lienzo.medir();
                if (alFinal) SwingUtilities.invokeLater(() -> s.setValue(girar ? 0 : s.getMaximum()));      // a la vista lo último, si no se ha ido a mirar otra parte
            });
        });
    }
    private void ponerVistas(Foto f) {
        List<String> v = f == null ? List.of() : f.vistas();
        List<String> hay = new ArrayList<>();
        for (int i = 0; i < vista.getItemCount(); i++) hay.add(vista.getItemAt(i));
        vista.setEnabled(!v.isEmpty() && lista.getSelectedValue() == null);
        if (new HashSet<>(v).equals(new HashSet<>(hay))) return;
        poniendo = true;
        Object antes = vista.getSelectedItem();
        vista.removeAllItems();
        for (String x : v) vista.addItem(x);
        if (antes != null && v.contains(antes.toString())) vista.setSelectedItem(antes);
        poniendo = false;
        pintadas = -1;
    }
    private void decir(String t, Color c) { estado.setText(t); estado.setForeground(c); estado.setToolTipText(t.isBlank() ? null : t); }
    private static String dura(long ms) { long s = Math.max(0, ms / 1000); return s >= 3600 ? s / 3600 + " h " + s % 3600 / 60 + " min" : s / 60 + " min " + s % 60 + " s"; }

    private final class Lienzo extends JComponent {
        private BufferedImage foto;
        /** Llena el ancho; el alto, el que le toque. */
        void medir() { setPreferredSize(foto == null ? new Dimension(200, 200) : new Dimension(200, foto.getHeight() * Math.max(1, rollo.getViewport().getWidth()) / foto.getWidth())); revalidate(); repaint(); }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setColor(OSCURO);
            g.fillRect(0, 0, getWidth(), getHeight());
            if (foto != null) {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(foto, 0, 0, getWidth(), foto.getHeight() * getWidth() / foto.getWidth(), null);
            } else {
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setFont(new Font("Arial", Font.PLAIN, 15));
                g.setColor(EstiloB26.NOTA);
                String[] t = recibiendo() ? new String[]{"La foto se irá viendo aquí según llegue.", "Hace falta una antena para 137 MHz (un dipolo en V) y que vea el cielo."} : new String[]{"Aquí se ven las fotos de los satélites del tiempo."};
                FontMetrics m = g.getFontMetrics();
                for (int i = 0; i < t.length; i++) g.drawString(t[i], (getWidth() - m.stringWidth(t[i])) / 2, getHeight() / 2 + i * 24);
            }
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ las guardadas
    private void leerCarpeta() {
        File[] l = carpeta().listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".jpg"));
        if (l == null) l = new File[0];
        Arrays.sort(l, Comparator.comparing(File::getName).reversed());
        if (Collections.list(modelo.elements()).equals(Arrays.asList(l))) return;
        modelo.clear();
        for (File f : l) modelo.addElement(f);
        latido();
    }
    /** Son grandes: se leen ya reducidas al ancho en que se van a ver. */
    private static BufferedImage leer(File f, int ancho) throws java.io.IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(f)) {
            ImageReader r = ImageIO.getImageReadersByFormatName("jpg").next();
            try {
                r.setInput(in);
                ImageReadParam p = r.getDefaultReadParam();
                int k = Math.max(1, r.getWidth(0) / Math.max(1, ancho));
                p.setSourceSubsampling(k, k, 0, 0);
                return r.read(0, p);
            } finally { r.dispose(); }
        }
    }
    private void mirar(File f) {
        if (f == null) { pintadas = -1; lienzo.foto = null; lienzo.medir(); latido(); return; }
        try { lienzo.foto = leer(f, rollo.getViewport().getWidth()); } catch (Exception e) { lienzo.foto = null; decir("No se puede abrir esa foto.", NARANJA); }
        lienzo.medir();
        SwingUtilities.invokeLater(() -> rollo.getVerticalScrollBar().setValue(0));
        latido();
    }
    private void abrirArchivo(File f) { try { Desktop.getDesktop().open(f); } catch (Exception e) { decir("No se puede abrir " + f.getName(), NARANJA); } }
    private void borrar() {
        File f = lista.getSelectedValue();
        if (f == null) return;
        boolean papelera = Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH);
        Object[] op = {"Borrar", "No"};
        if (JOptionPane.showOptionDialog(this, papelera ? "¿Borrar esta foto? Irá a la papelera." : "¿Borrar esta foto? No se podrá recuperar.", "Fotos del tiempo", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, op, op[1]) != 0) return;
        if (papelera ? Desktop.getDesktop().moveToTrash(f) : f.delete()) modelo.removeElement(f); else decir("No se ha podido borrar.", NARANJA);
    }
    private final Map<File, Icon> minis = new LinkedHashMap<>(16, 0.75f, true) { @Override protected boolean removeEldestEntry(Map.Entry<File, Icon> e) { return size() > 40; } };
    private final ExecutorService aparte = new ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> { Thread t = new Thread(r, "Tiempo-miniaturas"); t.setDaemon(true); return t; });
    private final class Pinta extends DefaultListCellRenderer {
        @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean foco) {
            File f = (File) v;
            String[] d = VentanaSstv.datos(f);
            super.getListCellRendererComponent(l, "<html><b>" + d[1] + "</b><br>" + d[0].replaceFirst(" (\\d\\d:)", "<br>$1") + "<br>" + d[3] + "</html>", i, sel, false);
            setFont(new Font("Arial", Font.PLAIN, 12));
            if (!sel) setForeground(CLARO);
            setIconTextGap(10);
            setBorder(BorderFactory.createEmptyBorder(3, 5, 3, 5));
            Icon m = minis.get(f);
            if (m == null) { minis.put(f, m = new ImageIcon(new BufferedImage(90, 78, BufferedImage.TYPE_INT_RGB))); aparte.execute(() -> mini(f)); }
            setIcon(m);
            return this;
        }
    }
    private void mini(File f) {
        try {
            BufferedImage b = leer(f, 180), m = new BufferedImage(90, 78, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = m.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            double k = Math.max(90.0 / b.getWidth(), 78.0 / b.getHeight());      // llena el cuadro: son mucho más altas que anchas
            int w = (int) (b.getWidth() * k), h = (int) (b.getHeight() * k);
            g.drawImage(b, (90 - w) / 2, (78 - h) / 2, w, h, null);
            g.dispose();
            SwingUtilities.invokeLater(() -> { minis.put(f, new ImageIcon(m)); lista.repaint(); });
        } catch (Exception noEsImagen) { }
    }

    private void cerrar() {
        if (recibiendo()) {
            Object[] op = {"Parar y cerrar", "Seguir"};
            if (JOptionPane.showOptionDialog(this, "Se está recibiendo la foto de " + sat.nombre() + ".\n¿Parar, guardar lo que haya llegado y cerrar?", "Fotos del tiempo", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, op, op[1]) != 0) return;
            EscuchaRtl.parar("");
        }
        dispose();
    }
    @Override public void dispose() {
        reloj.stop();
        if (abierta == this) abierta = null;
        super.dispose();
    }
}
