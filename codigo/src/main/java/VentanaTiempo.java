import tiempo.Datos;
import tiempo.Foto;
import tiempo.Lineas;
import tiempo.Meteor;
import tiempo.Montaje;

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
 * 2.70: es una pestaña de Satélites: a la derecha se sigue viendo hacia dónde apuntar.
 * 2.77: con las costas y las fronteras dibujadas encima, y un botón para juntar en un mapa las de varios pases.
 */
final class VentanaTiempo extends JPanel {
    private static final Color CLARO = new Color(226, 232, 242), VERDE = new Color(96, 214, 128), NARANJA = new Color(255, 170, 70), OSCURO = new Color(10, 14, 22), LINEA = VentanaDigitales.LINEA;
    private static final DateTimeFormatter CUANDO = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);
    private static final int MINIMO = 160;      // líneas: con menos no se guarda nada

    private final JLabel lblQue = VentanaDigitales.lbl(" ", VentanaDigitales.f(Font.BOLD, 15), CLARO), lblAyuda = VentanaDigitales.lbl(" ", VentanaDigitales.f(Font.PLAIN, 13), VentanaDigitales.GRIS);
    private final JComboBox<String> vista = new JComboBox<>();
    private final JButton bCarpeta = VentanaDigitales.boton("CARPETA"), bBorrar = VentanaDigitales.boton("BORRAR"), volver = VentanaDigitales.boton("VER LA QUE LLEGA");
    /** Mirando una guardada, en vez de «Ver» sale el botón para volver a la del pase. */
    private final JPanel elegir = new JPanel(new CardLayout());
    /** 2.73: además de las fotos, los datos del satélite tal cual, para abrirlos con otros programas. */
    private static final String C_CADU = "TIEMPO_CADU";
    private final JCheckBox chkCadu = new JCheckBox("Guardar también el CADU", "SI".equals(LibroGuardiaUI.ConfigApp.get(C_CADU, "NO")));
    /** 2.77: las costas y las fronteras, encima de la foto. */
    private static final String C_MAPA = "TIEMPO_MAPA", CON_MAPA = " con mapa", MONTAJE = "Montaje";
    private final JCheckBox chkMapa = new JCheckBox("Dibujar costas y fronteras", !"NO".equals(LibroGuardiaUI.ConfigApp.get(C_MAPA, "SI")));
    private final JButton bJuntar = VentanaDigitales.boton("JUNTAR FOTOS");
    private Lineas lineas;
    private final JLabel lblCuantas = VentanaDigitales.lbl("GUARDADAS", VentanaDigitales.f(Font.BOLD, 12), VentanaDigitales.AMBAR);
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
    private String ultimoFin = "", consejo = "";

    VentanaTiempo() {
        super(new BorderLayout(8, 0));
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(8, 0, 0, 0));
        rollo.setPreferredSize(new Dimension(400, 300));
        rollo.setBorder(BorderFactory.createLineBorder(LINEA));
        rollo.getViewport().setBackground(OSCURO);
        rollo.getVerticalScrollBar().setUnitIncrement(40);
        rollo.getViewport().addComponentListener(new ComponentAdapter() { @Override public void componentResized(ComponentEvent e) { pintadas = -1; lienzo.medir(); } });
        JPanel izq = new JPanel(new BorderLayout(0, 6)), pie = new JPanel(new BorderLayout(0, 3));
        izq.setOpaque(false);
        pie.setOpaque(false);
        pie.add(lblQue, BorderLayout.NORTH);
        pie.add(lblAyuda, BorderLayout.SOUTH);
        izq.add(rollo, BorderLayout.CENTER);
        izq.add(pie, BorderLayout.SOUTH);
        add(izq, BorderLayout.CENTER);

        JPanel der = new JPanel(new BorderLayout(0, 6)), n = new JPanel(new BorderLayout(0, 6)), v = new JPanel(new BorderLayout()), b = new JPanel(new GridLayout(1, 2, 6, 0));
        for (JPanel x : new JPanel[]{der, n, v, b, elegir}) x.setOpaque(false);
        der.setPreferredSize(new Dimension(216, 100));
        JLabel ver = VentanaDigitales.lbl("Ver", VentanaDigitales.f(Font.BOLD, 12), VentanaDigitales.GRIS); ver.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 6));
        v.add(ver, BorderLayout.WEST);
        v.add(vista, BorderLayout.CENTER);
        vista.setToolTipText("De día, en color; de noche, el infrarrojo. También cada canal por separado");
        vista.addActionListener(e -> { if (!poniendo) { pintadas = -1; latido(); } });
        volver.setToolTipText("Deja de mirar la guardada");
        volver.addActionListener(e -> lista.clearSelection());
        elegir.add(v, "ver");
        elegir.add(volver, "volver");
        n.add(elegir, BorderLayout.NORTH);
        n.add(lblCuantas, BorderLayout.SOUTH);
        der.add(n, BorderLayout.NORTH);
        lista.setBackground(VentanaDigitales.CAMPO);
        lista.setFixedCellHeight(86);
        lista.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        lista.setCellRenderer(new Pinta());
        lista.setToolTipText("Un clic para verla aquí; dos, para abrirla");
        lista.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) mirar(lista.getSelectedValue()); });
        lista.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2 && lista.getSelectedValue() != null) abrirArchivo(lista.getSelectedValue()); } });
        JScrollPane sl = new JScrollPane(lista, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        sl.setBorder(BorderFactory.createLineBorder(LINEA));
        sl.getVerticalScrollBar().setUnitIncrement(24);
        der.add(sl, BorderLayout.CENTER);
        for (JButton x : new JButton[]{bCarpeta, bBorrar, volver, bJuntar}) { x.setFont(VentanaDigitales.f(Font.BOLD, 12)); x.setMargin(new Insets(2, 2, 2, 2)); }
        bCarpeta.addActionListener(e -> abrirArchivo(carpeta()));
        bCarpeta.setToolTipText("Abre la carpeta donde se guardan: Documentos → Libro de Guardia → Fotos del tiempo");
        bBorrar.addActionListener(e -> borrar());
        b.add(bCarpeta);
        b.add(bBorrar);
        for (JCheckBox x : new JCheckBox[]{chkMapa, chkCadu}) {
            x.setOpaque(false);
            x.setFont(VentanaDigitales.f(Font.PLAIN, 12));
            x.setForeground(CLARO);
            x.setFocusable(false);
        }
        chkMapa.setToolTipText("Encima de la foto, las costas en verde y las fronteras en amarillo. Al acabar se guardan las dos: con ellas y sin ellas");
        chkMapa.addActionListener(e -> { LibroGuardiaUI.ConfigApp.put(C_MAPA, chkMapa.isSelected() ? "SI" : "NO"); pintadas = -1; otraMs = 0; latido(); });
        bJuntar.setToolTipText("Junta en un solo mapa las fotos de varios pases");
        bJuntar.addActionListener(e -> elegirParaJuntar());
        chkCadu.setToolTipText("Los datos del satélite tal cual llegan, para abrirlos con otros programas (SatDump). Se guarda con las fotos y ocupa unos 5 MB por pase");
        chkCadu.addActionListener(e -> LibroGuardiaUI.ConfigApp.put(C_CADU, chkCadu.isSelected() ? "SI" : "NO"));
        JPanel sur = new JPanel(new BorderLayout(0, 4)), casillas = new JPanel(new GridLayout(2, 1, 0, 0)), botones = new JPanel(new GridLayout(2, 1, 0, 6));
        for (JPanel x : new JPanel[]{sur, casillas, botones}) x.setOpaque(false);
        casillas.add(chkMapa);
        casillas.add(chkCadu);
        botones.add(bJuntar);
        botones.add(b);
        sur.add(casillas, BorderLayout.NORTH);
        sur.add(botones, BorderLayout.CENTER);
        der.add(sur, BorderLayout.SOUTH);
        add(der, BorderLayout.EAST);
        reloj.start();
    }
    /** Al ir a la pestaña. */
    void activar() { leerCarpeta(); latido(); }
    /** Al cerrar Satélites: si estaba llegando una, se guarda lo que haya. */
    void cerrar() { reloj.stop(); if (recibiendo()) EscuchaRtl.parar(""); }

    // ------------------------------------------------------------------ recibir
    void recibir(Satelites.Satelite s, Satelites.Canal c, Orbita.Sitio donde, Orbita.Pase p) {
        if (recibiendo()) EscuchaRtl.parar("");
        lista.clearSelection();
        sat = s;
        sitio = donde;
        pase = p;
        ultimoFin = consejo = "";
        alNorte = haciaElNorte(s.orbita(), p);
        Meteor m = meteor = new Meteor();
        lineas = new Lineas(porDonde(s.orbita()), Lineas.giroDe(s.nombre()));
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
    /** Por dónde va, con los ejes girando con la Tierra. Hacia dónde va, sin contar ese giro: es a lo que se atraviesa su espejo. */
    static tiempo.Lugar.Satelite porDonde(Orbita o) {
        return ms -> {
            double[] p = o.posicion((ms - o.epocaMs) / 60_000);
            if (p == null) return null;
            double g = Orbita.giro(ms), c = Math.cos(g), s = Math.sin(g);
            return new double[]{c * p[0] + s * p[1], -s * p[0] + c * p[1], p[2], c * p[3] + s * p[4], -s * p[3] + c * p[4], p[5]};
        };
    }
    boolean recibiendo() { return escucha != null && escucha.activa(); }

    private void acabar(String motivo) {
        Foto f = meteor.foto();
        String de = motivo.isEmpty() || motivo.startsWith("El satélite") ? "" : motivo + ". ";
        String mhz = String.format(Locale.US, "%.3f", escucha.baja() / 1e6), quien = sat.nombre();
        escucha = null;
        lienzo.repaint();
        if (f.lineas() < MINIMO) {
            ultimoFin = de + (f.lineas() > 0 ? "Han llegado muy pocas líneas: no se guarda." : vistoMs >= empezoMs ? "Se ha oído, pero no han salido datos." : "No se ha oído el satélite.");
            consejo = "Hace falta una antena para 137 MHz que vea el cielo.";
            return;
        }
        ultimoFin = de + "Guardando la foto…";
        boolean girar = alNorte, conCadu = chkCadu.isSelected(), conMapa = chkMapa.isSelected();
        Lineas ln = lineas;
        Meteor m = meteor;
        long cuandoMs = empezoMs;
        new Thread(() -> {
            String t, q = "";
            List<File> hechas = new ArrayList<>();
            try {
                List<String> v = f.vistas(), van = new ArrayList<>(v.subList(0, 1));
                for (String x : new String[]{Foto.COLOR, Foto.CALOR}) if (v.contains(x) && !van.contains(x)) van.add(x);
                boolean sitio = false;      // ¿se sabe qué suelo hay debajo?
                Datos d = null;
                try {
                    sitio = ln.colocar(f);
                    if (sitio) d = ln.datos(f, girar);
                    System.out.println("[Fotos del tiempo] " + quien + ", " + f.lineas() + " líneas: " + (sitio ? ln.como() : "no manda una hora que valga: sin mapa"));
                } catch (RuntimeException e) { sitio = false; System.err.println("[Fotos del tiempo] el mapa: " + e); }      // la foto se guarda igual
                for (String x : van) {
                    BufferedImage im = f.imagen(x, Foto.ANCHO, girar);
                    hechas.add(guardar(im, cuandoMs, quien, mhz, x, d));
                    if (sitio && conMapa) { ln.pintar(im, girar); hechas.add(guardar(im, cuandoMs, quien, mhz, x + CON_MAPA, d)); }
                }
                if (conCadu) java.nio.file.Files.write(new File(carpeta(), nombre(cuandoMs, quien, mhz) + ".cadu").toPath(), m.cadu());
                t = de + (hechas.size() == 1 ? "Foto guardada" : "Guardadas " + hechas.size() + " fotos del pase") + (conCadu ? " y su CADU." : ".");
                if (conMapa && !sitio) q = "Sin mapa: el satélite no manda bien la hora.";
            } catch (Exception | OutOfMemoryError e) { System.err.println("[Fotos del tiempo] " + e); t = de + "No se ha podido guardar la foto."; }
            String u = t, w = q;
            SwingUtilities.invokeLater(() -> { ultimoFin = u; if (!recibiendo()) consejo = w; for (File x : hechas) if (!modelo.contains(x)) modelo.add(0, x); contar(); latido(); });
        }, "Fotos del tiempo").start();
    }
    static File carpeta() {
        File f = new File(System.getProperty("user.home"), "Documents" + File.separator + CarpetaDatos.NOMBRE + File.separator + "Fotos del tiempo");
        f.mkdirs();
        return f;
    }
    private static String nombre(long ms, String quien, String mhz) { return CUANDO.format(Instant.ofEpochMilli(ms)) + "_" + quien.replaceAll("[^\\p{L}\\p{N} -]", "-") + "_" + mhz; }
    /** «d»: dónde está cada punto, para poder juntarla después; va dentro del JPEG. null = no se sabe. */
    private static File guardar(BufferedImage b, long ms, String quien, String mhz, String vista, Datos d) throws java.io.IOException {
        File f = new File(carpeta(), nombre(ms, quien, mhz) + "_" + vista + ".jpg");
        ImageWriter w = ImageIO.getImageWritersByFormatName("jpg").next();
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream(1 << 22);
        try (var o = ImageIO.createImageOutputStream(bytes)) {
            ImageWriteParam p = w.getDefaultWriteParam();
            p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            p.setCompressionQuality(0.86f);
            w.setOutput(o);
            w.write(null, new IIOImage(b, null, null), p);
        } finally { w.dispose(); }
        java.nio.file.Files.write(f.toPath(), d == null ? bytes.toByteArray() : d.meter(bytes.toByteArray()));
        return f;
    }

    // ------------------------------------------------------------------ lo que se ve
    private void latido() {
        if (!isDisplayable()) return;
        long ahora = System.currentTimeMillis();
        boolean r = recibiendo();
        Foto f = meteor == null ? null : meteor.foto();
        File mirada = lista.getSelectedValue();
        bBorrar.setEnabled(mirada != null);
        bJuntar.setEnabled(!juntando);
        bJuntar.setText(juntando ? "JUNTANDO…" : "JUNTAR FOTOS");
        volver.setText(r ? "VER LA QUE LLEGA" : "VER LA DEL PASE");
        ((CardLayout) elegir.getLayout()).show(elegir, mirada != null && f != null && (r || f.lineas() > 0) ? "volver" : "ver");
        if (r && meteor.oye()) vistoMs = ahora;
        String van = f == null || f.lineas() == 0 ? "" : String.format(Locale.GERMANY, " · %,d líneas", f.lineas());
        if (mirada != null) { String[] d = VentanaSstv.datos(mirada); lblAyuda.setText(d[1] + " · " + d[0] + " · " + d[3]); }
        else if (r && meteor.oye()) lblAyuda.setText(String.format(Locale.GERMANY, "Señal %.0f dB · datos %s", Math.max(0, meteor.senal()), meteor.datos() ? "bien" : "flojos") + van);
        else lblAyuda.setText(r ? "Hace falta una antena para 137 MHz que vea el cielo." + van : !consejo.isEmpty() ? consejo : van.isEmpty() ? " " : van.substring(3));
        lblAyuda.setToolTipText("Con 4 dB o más ya sale la foto. Un pase entero tiene unas 4.000 líneas");
        ponerVistas(f);
        if (r) {
            String hz = String.format(Locale.US, "%.3f", escucha.baja() / 1e6);
            Orbita.Vista v = sat.orbita().desde(sitio, ahora);
            double alto = v == null ? 0 : v.altura();
            if (!escucha.texto().isEmpty()) decir(escucha.texto(), EstiloB26.AMBAR);
            else if (ahora < pase.sale()) decir("Preparado en " + hz + " MHz. Empieza solo cuando salga el satélite.", CLARO);
            else if (meteor.datos()) decir("Recibiendo la foto en " + hz + " MHz. EN PRUEBAS.", VERDE);
            else if (meteor.oye()) decir("Se oye en " + hz + " MHz, pero todavía flojo.", EstiloB26.AMBAR);
            else if (f.lineas() > 0) decir("Señal perdida. Se sigue buscando en " + hz + " MHz.", NARANJA);
            else decir("Buscando la señal en " + hz + " MHz…", EstiloB26.AMBAR);
            // si en esta no hay nada, se prueba la otra que usan
            if (!meteor.oye() && f.lineas() == 0 && alto > 6 && ahora - Math.max(cambioMs, pase.sale()) > 12_000 && escucha.texto().isEmpty()) {
                cambioMs = ahora;
                List<Long> l = new ArrayList<>();
                for (Satelites.Canal c : sat.canales()) if (c.que().equals(Satelites.TIEMPO)) l.add(c.bajaDe());
                if (l.size() > 1) escucha.baja(l.get((l.indexOf(escucha.baja()) + 1) % l.size()));
            } else if (meteor.oye()) cambioMs = ahora;
        } else decir(ultimoFin.isEmpty() ? "Elige un pase y recíbelo con el RTL-SDR." : ultimoFin, CLARO);
        if (mirada == null && !montando && f != null && f.lineas() > 0 && f.lineas() != pintadas && (pintadas < 0 || ahora > otraMs) && vista.getSelectedItem() != null) montar(f, vista.getSelectedItem().toString());
    }
    /** Se vuelve a montar cada par de segundos y solo si ha llegado algo; aparte, y sin gastar nunca más de un poco: con una foto muy larga, más de tarde en tarde. */
    private void montar(Foto f, String que) {
        montando = true;
        pintadas = f.lineas();
        int ancho = Math.max(200, rollo.getViewport().getWidth());
        boolean girar = alNorte;
        Lineas ln = chkMapa.isSelected() ? lineas : null;
        aparte.execute(() -> {
            long t = System.nanoTime();
            BufferedImage b = null;
            try { b = f.imagen(que, ancho, girar); if (b != null && ln != null && ln.colocar(f)) ln.pintar(b, girar); } catch (RuntimeException e) { System.err.println("[Fotos del tiempo] " + e); }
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
    private void decir(String t, Color c) { lblQue.setText(t); lblQue.setForeground(c); lblQue.setToolTipText(t.isBlank() ? null : t); }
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
                g.setFont(VentanaDigitales.f(Font.PLAIN, 13));
                g.setColor(VentanaDigitales.GRIS);
                String[] t = recibiendo() ? new String[]{"La foto se irá viendo aquí según llegue."} : new String[]{"Aquí se ven las fotos de los satélites del tiempo.", "Hacen falta un RTL-SDR y una antena para 137 MHz."};
                FontMetrics m = g.getFontMetrics();
                for (int i = 0; i < t.length; i++) g.drawString(t[i], (getWidth() - m.stringWidth(t[i])) / 2, getHeight() / 2 + i * 24);
            }
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ juntar varias en un mapa
    private boolean juntando = false;
    /** Las guardadas que llevan dentro dónde está cada punto (de la 2.77 en adelante), sin repetir las que ya tienen el mapa pintado. */
    private static List<File> juntables() {
        List<File> l = new ArrayList<>();
        File[] t = carpeta().listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".jpg") && !n.contains(CON_MAPA) && !n.contains("_" + MONTAJE));
        if (t != null) for (File f : t) if (Datos.de(f) != null) l.add(f);
        l.sort(Comparator.comparing(File::getName).reversed());
        return l;
    }
    private void elegirParaJuntar() {
        List<File> l = juntables();
        if (l.size() < 2) {
            JOptionPane.showMessageDialog(this, "Para juntar hacen falta al menos dos fotos recibidas con la versión 2.77 o posterior" + (l.isEmpty() ? "." : ", y hay una.")
                    + "\nLas de antes no llevan apuntado qué sitio de la Tierra se ve en ellas.", "Juntar fotos", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JDialog d = new JDialog(SwingUtilities.getWindowAncestor(this), "Juntar fotos", Dialog.ModalityType.APPLICATION_MODAL);
        JPanel p = new JPanel(new BorderLayout(0, 10)), filas = new JPanel(new GridLayout(0, 1, 0, 4));
        p.setBackground(VentanaDigitales.FONDO);
        p.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));
        filas.setBackground(VentanaDigitales.FONDO);
        p.add(VentanaDigitales.lbl("Marca las que quieras juntar. Quedan mejor las de pases seguidos.", VentanaDigitales.f(Font.PLAIN, 14), CLARO), BorderLayout.NORTH);
        // marcadas de entrada: la última y las del mismo tipo de los pases de alrededor
        String tipo = VentanaSstv.datos(l.get(0))[3];
        double ultima = Datos.de(l.get(0)).empieza;
        List<JCheckBox> c = new ArrayList<>();
        JButton hacer = VentanaDigitales.boton("JUNTAR"), nada = VentanaDigitales.boton("CANCELAR");
        Runnable cuantas = () -> { int n = 0; for (JCheckBox x : c) if (x.isSelected()) n++; hacer.setText(n < 2 ? "JUNTAR" : "JUNTAR " + n + " FOTOS"); hacer.setEnabled(n > 1 && n <= 8); };
        for (File f : l) {
            String[] t = VentanaSstv.datos(f);
            JCheckBox x = new JCheckBox(t[0] + "   " + t[1] + "   " + t[3], t[3].equals(tipo) && Math.abs(Datos.de(f).empieza - ultima) < 7 * 3_600_000.0);
            x.setOpaque(false);
            x.setFont(VentanaDigitales.f(Font.PLAIN, 14));
            x.setForeground(CLARO);
            x.setFocusable(false);
            x.addActionListener(e -> cuantas.run());
            c.add(x);
            filas.add(x);
        }
        JPanel arriba = new JPanel(new BorderLayout());
        arriba.setBackground(VentanaDigitales.FONDO);
        arriba.add(filas, BorderLayout.NORTH);
        JScrollPane r = new JScrollPane(arriba, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        r.setBorder(BorderFactory.createLineBorder(LINEA));
        r.getViewport().setBackground(VentanaDigitales.FONDO);
        r.getVerticalScrollBar().setUnitIncrement(24);
        r.setPreferredSize(new Dimension(520, Math.min(360, 14 + 32 * l.size())));
        p.add(r, BorderLayout.CENTER);
        JPanel pie = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        pie.setOpaque(false);
        nada.addActionListener(e -> d.dispose());
        hacer.addActionListener(e -> {
            List<File> van = new ArrayList<>();
            for (int k = 0; k < c.size(); k++) if (c.get(k).isSelected()) van.add(l.get(k));
            d.dispose();
            juntar(van);
        });
        pie.add(nada);
        pie.add(hacer);
        p.add(pie, BorderLayout.SOUTH);
        cuantas.run();
        d.setContentPane(p);
        d.pack();
        d.setLocationRelativeTo(this);
        d.setVisible(true);
    }
    private void juntar(List<File> van) {
        juntando = true;
        boolean mapa = chkMapa.isSelected();
        latido();
        List<File> l = new ArrayList<>(van);
        l.sort(Comparator.comparing(File::getName));
        new Thread(() -> {
            File h = null;
            String fallo = "";
            try {
                String[] t = VentanaSstv.datos(l.get(l.size() - 1));
                long cuando = CUANDO.parse(l.get(l.size() - 1).getName().substring(0, 15), Instant::from).toEpochMilli();
                h = guardar(Montaje.hacer(l, mapa), cuando, "Varios pases", l.size() + " fotos", MONTAJE + " " + t[3].toLowerCase(Locale.ROOT), null);
            } catch (Exception | OutOfMemoryError e) { System.err.println("[Fotos del tiempo] juntando: " + e); fallo = e instanceof OutOfMemoryError ? "No hay memoria para juntar tantas: prueba con menos." : "No se han podido juntar."; }
            File hecho = h;
            String mal = fallo;
            SwingUtilities.invokeLater(() -> {
                juntando = false;
                if (hecho == null) { ultimoFin = mal; consejo = ""; latido(); return; }
                leerCarpeta();
                minis.remove(hecho);
                lista.setSelectedValue(hecho, true);
                if (hecho.equals(lista.getSelectedValue())) mirar(hecho);
            });
        }, "Fotos del tiempo: juntar").start();
    }

    // ------------------------------------------------------------------ las guardadas
    private void leerCarpeta() {
        File[] l = carpeta().listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".jpg"));
        if (l == null) l = new File[0];
        Arrays.sort(l, Comparator.comparing(File::getName).reversed());
        if (Collections.list(modelo.elements()).equals(Arrays.asList(l))) return;
        modelo.clear();
        for (File f : l) modelo.addElement(f);
        contar();
    }
    private void contar() { lblCuantas.setText("GUARDADAS" + (modelo.isEmpty() ? "" : ": " + modelo.size())); }
    /** Son grandes: se leen ya reducidas al ancho en que se van a ver. */
    private static BufferedImage leer(File f, int ancho) throws java.io.IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(f)) {
            ImageReader r = ImageIO.getImageReadersByFormatName("jpg").next();
            try {
                r.setInput(in);
                ImageReadParam p = r.getDefaultReadParam();
                int k = Math.max(1, r.getWidth(0) / Math.max(1, 2 * ancho));      // al doble, y luego se suaviza: las líneas del mapa son finas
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
        if (papelera ? Desktop.getDesktop().moveToTrash(f) : f.delete()) { modelo.removeElement(f); contar(); } else decir("No se ha podido borrar.", NARANJA);
    }
    private final Map<File, Icon> minis = new LinkedHashMap<>(16, 0.75f, true) { @Override protected boolean removeEldestEntry(Map.Entry<File, Icon> e) { return size() > 40; } };
    private final ExecutorService aparte = new ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> { Thread t = new Thread(r, "Tiempo-miniaturas"); t.setDaemon(true); return t; });
    private final class Pinta extends DefaultListCellRenderer {
        @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean foco) {
            File f = (File) v;
            String[] d = VentanaSstv.datos(f);
            super.getListCellRendererComponent(l, "<html><b>" + d[1] + "</b><br>" + d[0].replaceFirst(" (\\d\\d:)", "<br>$1") + "<br>" + d[3].replace(CON_MAPA, "<br>con mapa").replace(MONTAJE + " ", MONTAJE + "<br>") + "</html>", i, sel, false);
            setFont(new Font("Arial", Font.PLAIN, 12));
            setBackground(sel ? new Color(48, 70, 104) : VentanaDigitales.CAMPO);
            setForeground(CLARO);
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
}
