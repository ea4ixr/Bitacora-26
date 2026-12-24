import com.jacob.activeX.ActiveXComponent;
import com.jacob.com.Dispatch;
import com.jacob.com.ComThread;
import com.jacob.com.Variant;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.TitledBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.ItemEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class GeneradorDiplomaUI extends JFrame {

    private final JTextField txtActivacion;
    private final JComboBox<String> cbHoraDiploma = new JComboBox<>(new String[]{"UTC", "LOCAL"});
    private final JTextField txtAdi;
    private final JTextField txtImagen;
    private final JTextField txtDestino;
    private final JTextArea txtLog;
    private final PanelDiseno panelDiseno;
    private final JLabel lblCampoSeleccionado;
    private final JComboBox<String> cbFuente;
    private final JComboBox<String> cbEstilo;
    private final JSpinner spinTamano;
    private final JButton btnColorTexto;
    private final JButton btnColorFondo;
    private final JSpinner spinTransparencia;
    private final JSpinner spinRadio;
    private final JSpinner spinPosX;
    private final JSpinner spinPosY;
    private final JSpinner spinAnchoCaja;
    private final JSpinner spinAltoCaja;
    private final JCheckBox chkColoresAutomaticos;
    private final JButton btnConfigurarColores;
    private final Map<String, Color> coloresBanda = new LinkedHashMap<>();
    private final Map<String, Color> coloresModo = new LinkedHashMap<>();

    public void usarHoraLocalPorDefecto() {
        cbHoraDiploma.setSelectedItem("LOCAL");
    }

    private static class PropiedadesCampo {
        JLabel label;
        JCheckBox chkVisible;
        String familiaFuente = "Helvetica";
        String estiloFuente = "Negrita";
        int tamanoFuente = 16;
        Color colorTexto = Color.RED;
        int posXOriginal = 50;
        int posYOriginal = 50;
        int anchoCaja = 200;
        int altoCaja = 40;
        boolean visible = true;
        // Fondo del campo: color, transparencia (100 = sin fondo) y radio de las esquinas (en píxeles de la plantilla)
        Color colorFondo = Color.WHITE;
        int transparenciaFondo = 100;
        int radioEsquinas = 0;
        // Elementos nuevos del diploma: CAMPO (los de siempre), TEXTO (escrito por ti), DATO (un dato del contacto
        // puesto otra vez), IMAGEN (logo, sello, firma…) y RECUADRO (caja de color)
        String tipo = "CAMPO";
        String texto = "";          // TEXTO
        String campoDato = "CALL";  // DATO: qué dato del contacto
        String imagen = "";         // IMAGEN: ruta del archivo
        BufferedImage img;          // IMAGEN: ya leída
        boolean sombra = false;
        int opacidad = 100;
        BufferedImage sombraImg, sombraDe;   // 2.21: sombra con la forma de una imagen transparente (vista previa)
    }

    /** Etiqueta de un campo en la vista previa: pinta el fondo (color, transparencia y esquinas redondeadas) como saldrá en el PDF. */
    private class EtiquetaCampo extends JLabel {
        PropiedadesCampo prop;
        EtiquetaCampo(String texto) { super(texto, SwingConstants.CENTER); setOpaque(false); }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (prop != null && prop.opacidad < 100) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.max(0.05f, prop.opacidad / 100f)));
            float radE = prop == null ? 0 : (float) (prop.radioEsquinas * panelDiseno.getEscala()) * 2f;
            // Sombra de imágenes y recuadros
            if (prop != null && prop.sombra && "IMAGEN".equals(prop.tipo) && ImagenesDiploma.tieneTransparencia(prop.img)) {
                // 2.21: imagen con transparencia: la sombra tiene la forma del dibujo
                if (prop.sombraDe != prop.img) { prop.sombraImg = ImagenesDiploma.silueta(prop.img, 90 / 255f); prop.sombraDe = prop.img; }
                Shape antes = g.getClip();
                g.clip(new java.awt.geom.RoundRectangle2D.Float(4, 4, getWidth() - 4, getHeight() - 4, radE, radE));
                g.drawImage(prop.sombraImg, 4, 4, getWidth() - 4, getHeight() - 4, null);
                g.setClip(antes);
            } else if (prop != null && prop.sombra && ("IMAGEN".equals(prop.tipo) || "RECUADRO".equals(prop.tipo))) {
                g.setColor(new Color(0, 0, 0, 90));
                g.fill(new java.awt.geom.RoundRectangle2D.Float(4, 4, getWidth() - 4, getHeight() - 4, radE, radE));
            }
            // Imagen (con esquinas redondeadas si se pide)
            if (prop != null && "IMAGEN".equals(prop.tipo)) {
                if (prop.img != null) {
                    Shape antes = g.getClip();
                    int sw = prop.sombra ? 4 : 0;
                    g.clip(new java.awt.geom.RoundRectangle2D.Float(0, 0, getWidth() - sw, getHeight() - sw, radE, radE));
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    g.drawImage(prop.img, 0, 0, getWidth() - sw, getHeight() - sw, null);
                    g.setClip(antes);
                } else {
                    g.setColor(new Color(120, 120, 120, 120));
                    g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
                }
                g.dispose();
                return;
            }
            // Sombra del texto
            if (prop != null && prop.sombra && !"RECUADRO".equals(prop.tipo) && getText() != null && !getText().isEmpty()) {
                Graphics2D gs = (Graphics2D) g.create();
                gs.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                gs.setFont(getFont());
                FontMetrics fm = gs.getFontMetrics();
                int tx = (getWidth() - fm.stringWidth(getText())) / 2, ty = (getHeight() + fm.getAscent() - fm.getDescent()) / 2;
                int d = Math.max(1, (int) Math.round(getFont().getSize() / 18.0));
                gs.setColor(new Color(0, 0, 0, 110));
                gs.drawString(getText(), tx + d, ty + d);
                gs.dispose();
            }
            int b = BordeConNodos.NODO / 2;
            if (prop != null && prop.transparenciaFondo < 100) {
                int alfa = (int) Math.round(255 * (100 - prop.transparenciaFondo) / 100.0);
                Color c = prop.colorFondo;
                g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), alfa));
                float rad = (float) (prop.radioEsquinas * panelDiseno.getEscala()) * 2f;
                g.fill(new java.awt.geom.RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), rad, rad));
            } else if (prop != null && !prop.equals(camposMap.get(idCampoSeleccionado))) {
                // Sin fondo: un contorno muy suave para saber dónde está la caja (no sale en el PDF)
                g.setColor(new Color(120, 120, 120, 90));
                g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1f, new float[]{3f, 3f}, 0f));
                g.drawRect(b, b, getWidth() - 2 * b - 1, getHeight() - 2 * b - 1);
            }
            g.dispose();
            if (prop != null && prop.opacidad < 100) {
                Graphics2D gt = (Graphics2D) g0.create();
                gt.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.max(0.05f, prop.opacidad / 100f)));
                super.paintComponent(gt);
                gt.dispose();
            } else {
                super.paintComponent(g0);
            }
        }
    }

    private final Map<String, PropiedadesCampo> camposMap = new HashMap<>();
    private final Map<String, JLabel> nombresCampo = new HashMap<>();
    private String idCampoSeleccionado = null;
    private boolean actualizandoUI = false;

    public GeneradorDiplomaUI(String activacionPredefinida, File archivoAdiPredefinido) {
        coloresBanda.put("160M", new Color(139, 0, 0));
        coloresBanda.put("80M", new Color(255, 140, 0));
        coloresBanda.put("40M", new Color(255, 200, 0));
        coloresBanda.put("20M", new Color(144, 238, 144));
        coloresBanda.put("15M", new Color(50, 205, 50));
        coloresBanda.put("10M", new Color(0, 206, 209));
        coloresBanda.put("6M", new Color(30, 144, 255));
        coloresBanda.put("2M", new Color(138, 43, 226));
        coloresBanda.put("70CM", new Color(255, 0, 255));

        coloresModo.put("SSB", new Color(220, 20, 60));
        coloresModo.put("LSB", new Color(50, 200, 187));
        coloresModo.put("USB", new Color(180, 0, 100));
        coloresModo.put("FM", new Color(255, 140, 0));
        coloresModo.put("AM", new Color(211, 181, 0));
        coloresModo.put("CW", new Color(34, 139, 34));

        setTitle("Generador de Diplomas QSO - Editor Visual Interactivo [created by EA4IXR Apósitos]");
        setSize(1350, 900);
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout(0, 0));

        // ======== Ventana nueva: arriba una línea, a la izquierda 3 pasos, en el centro el diploma y abajo los botones ========
        txtActivacion = new JTextField(activacionPredefinida != null ? activacionPredefinida : "", 22);
        ((AbstractDocument) txtActivacion.getDocument()).setDocumentFilter(new DocumentFilter() {
            @Override
            public void insertString(FilterBypass fb, int offset, String string, AttributeSet attr) throws BadLocationException {
                if (string != null) super.insertString(fb, offset, string.toUpperCase(), attr);
            }
            @Override
            public void replace(FilterBypass fb, int offset, int length, String text, AttributeSet attrs) throws BadLocationException {
                if (text != null) super.replace(fb, offset, length, text.toUpperCase(), attrs);
            }
        });
        txtAdi = new JTextField(archivoAdiPredefinido != null ? archivoAdiPredefinido.getAbsolutePath() : "", 22);
        txtImagen = new JTextField();
        txtDestino = new JTextField(archivoAdiPredefinido != null && archivoAdiPredefinido.getParent() != null ? archivoAdiPredefinido.getParent() : "", 22);
        JButton btnBuscarAdi = new JButton("Examinar…");
        JButton btnBuscarDestino = new JButton("Examinar…");
        btnBuscarAdi.addActionListener(ignored -> seleccionarArchivoLog(txtAdi));
        btnBuscarDestino.addActionListener(ignored -> seleccionarCarpeta(txtDestino));
        // 2.48: la fila se reparte el ancho que haya (antes, en las pantallas pequeñas, el final se cortaba)
        JPanel arriba = new JPanel(new GridBagLayout());
        arriba.setBorder(BorderFactory.createEmptyBorder(10, 14, 2, 14));
        GridBagConstraints ga = new GridBagConstraints();
        ga.gridy = 0;
        ga.fill = GridBagConstraints.HORIZONTAL;
        Object[][] filaArriba = {{new JLabel("Actividad:"), 0}, {txtActivacion, 6}, {new JLabel("LOG:"), 16}, {txtAdi, 6}, {btnBuscarAdi, 6},
                {new JLabel("Guardar en:"), 16}, {txtDestino, 6}, {btnBuscarDestino, 6}};
        for (Object[] x : filaArriba) {
            ga.insets = new Insets(0, (Integer) x[1], 0, 0);
            ga.weightx = x[0] instanceof JTextField ? 1 : 0;
            if (x[0] instanceof JTextField t) t.setColumns(8);   // lo mínimo: crecen con la ventana
            arriba.add((Component) x[0], ga);
        }
        txtActivacion.setToolTipText("Nombre de la actividad: sale en el nombre de los archivos");
        txtActivacion.setCaretPosition(0);   // si no cabe entero, que se vea el principio
        add(arriba, BorderLayout.NORTH);

        panelDiseno = new PanelDiseno();
        panelDiseno.setLayout(null);
        panelDiseno.setBorder(EstiloB26.esquinas());
        EstiloB26.noTocar(panelDiseno);   // las letras y los colores del diploma son los del diseño

        // Los campos de siempre (sus casillas ya no se ven: se ocultan con el ojo de la lista)
        JPanel panelVisibilidad = new JPanel(new GridBagLayout());
        crearCampoConVisibilidad(panelVisibilidad, "CALL", "QRZ (indicativo)", "EA1DEMO", 50, 50, "Negrita", 28, new Color(0, 0, 255), 0, 0);
        crearCampoConVisibilidad(panelVisibilidad, "QRA", "QRA (nombre)", "JUAN EJEMPLO", 350, 50, "Negrita", 16, new Color(0, 0, 255), 0, 1);
        crearCampoConVisibilidad(panelVisibilidad, "DATE", "Fecha", "10/01/1985", 50, 100, "Negrita", 16, new Color(0, 0, 255), 0, 2);
        crearCampoConVisibilidad(panelVisibilidad, "TIME", "Hora", "14:02 UTC", 200, 100, "Negrita", 16, new Color(0, 0, 255), 0, 3);
        crearCampoConVisibilidad(panelVisibilidad, "BAND", "Banda", "40M", 350, 100, "Negrita", 16, new Color(0, 0, 255), 0, 4);
        crearCampoConVisibilidad(panelVisibilidad, "MODE", "Modo", "SSB", 50, 140, "Negrita", 16, new Color(0, 0, 255), 1, 1);
        crearCampoConVisibilidad(panelVisibilidad, "RST_SENT", "RST enviado", "59", 200, 140, "Negrita", 16, new Color(0, 0, 255), 1, 2);
        crearCampoConVisibilidad(panelVisibilidad, "RST_RCVD", "RST recibido", "59", 350, 140, "Negrita", 16, new Color(0, 0, 255), 1, 3);
        crearCampoConVisibilidad(panelVisibilidad, "FREQ", "Frecuencia", "7.150 MHz", 500, 100, "Negrita", 16, new Color(0, 0, 255), 1, 4);
        crearCampoConVisibilidad(panelVisibilidad, "QTH", "QTH", "QTH", 500, 140, "Negrita", 16, new Color(0, 0, 255), 1, 0);
        {   // La frecuencia es nueva: sale oculta, para no descolocar los diplomas que ya estaban configurados
            PropiedadesCampo pf = camposMap.get("FREQ");
            pf.visible = false;
            pf.chkVisible.setSelected(false);
            pf.label.setVisible(false);
        }
        SwingUtilities.invokeLater(this::cargarPlantillaPorDefecto);

        // ---- Paso 3: propiedades del elegido
        lblCampoSeleccionado = new JLabel("Elige algo en la lista o pincha en el diploma");
        lblCampoSeleccionado.setFont(new Font("Arial", Font.PLAIN, 11));
        lblCampoSeleccionado.setForeground(new Color(169, 186, 211));
        cbFuente = new JComboBox<>(new String[]{"Helvetica", "Times-Roman", "Courier"});
        cbFuente.setPrototypeDisplayValue("Times-Roman XX");
        cbEstilo = new JComboBox<>(new String[]{"Normal", "Negrita", "Cursiva", "Negrita-Cursiva"});
        spinTamano = new JSpinner(new SpinnerNumberModel(16, 6, 400, 1));
        btnColorTexto = new JButton("Color…");
        btnColorTexto.setFocusPainted(false);
        btnColorFondo = new JButton("Fondo…");
        btnColorFondo.setFocusPainted(false);
        spinTransparencia = new JSpinner(new SpinnerNumberModel(100, 0, 100, 5));
        spinTransparencia.setToolTipText("0 = fondo sólido · 100 = sin fondo");
        spinRadio = new JSpinner(new SpinnerNumberModel(0, 0, 1000, 1));
        spinRadio.setToolTipText("0 = esquinas rectas. Cuanto más grande, más redondeadas");
        spinPosX = new JSpinner(new SpinnerNumberModel(0, -5000, 10000, 1));
        spinPosY = new JSpinner(new SpinnerNumberModel(0, -5000, 10000, 1));
        spinAnchoCaja = new JSpinner(new SpinnerNumberModel(200, 10, 10000, 1));
        spinAltoCaja = new JSpinner(new SpinnerNumberModel(40, 10, 10000, 1));
        for (JSpinner sp : new JSpinner[]{spinTamano, spinTransparencia, spinRadio, spinPosX, spinPosY, spinAnchoCaja, spinAltoCaja, spinOpacidad}) {
            ((JSpinner.DefaultEditor) sp.getEditor()).getTextField().setColumns(4);
            EstiloB26.numero(sp);
        }
        chkSombra.setOpaque(false);
        txtTextoEl.getDocument().addDocumentListener(new DocumentListener() {
            private void cambio() { aplicarTextoElegido(); }
            public void insertUpdate(DocumentEvent e) { cambio(); }
            public void removeUpdate(DocumentEvent e) { cambio(); }
            public void changedUpdate(DocumentEvent e) { }
        });
        filaTextoEl = filaPaso(new JLabel("Texto:"), txtTextoEl);
        // Letra y tamaño en una fila y el color del texto en otra: con las tipografías del sistema la lista de letras
        // es más ancha y, todo en una fila, el botón «Color…» bajaba a una segunda línea que no se veía.
        filaLetra = new JPanel();
        filaLetra.setLayout(new BoxLayout(filaLetra, BoxLayout.Y_AXIS));
        filaLetra.setOpaque(false);
        filaLetra.add(filaPaso(cbFuente, spinTamano));
        filaLetra.add(filaPaso(new JLabel("Color del texto:"), btnColorTexto));
        filaLetra.setAlignmentX(Component.LEFT_ALIGNMENT);
        filaLetra.setMaximumSize(new Dimension(ANCHO_PASOS, filaLetra.getPreferredSize().height));
        filaEstilo = filaPaso(cbEstilo, chkSombra);
        filaFondoEl = filaPaso(btnColorFondo, new JLabel("Transparencia %:"), spinTransparencia);
        filaSombraImg = filaPaso(chkSombraImg);
        chkSombraImg.setOpaque(false);
        JPanel filaBotonesEl = filaPaso(btnFrente, btnAlFondo, btnBorrarEl);
        for (JButton b : new JButton[]{btnFrente, btnAlFondo, btnBorrarEl, btnColorTexto, btnColorFondo}) b.setMargin(new Insets(2, 8, 2, 8));
        JPanel paso3 = paso("3 · El elemento elegido", lblCampoSeleccionado, filaTextoEl, filaLetra, filaEstilo, filaFondoEl, filaSombraImg,
                filaPaso(new JLabel("X:"), spinPosX, new JLabel("Y:"), spinPosY),
                filaPaso(new JLabel("Ancho:"), spinAnchoCaja, new JLabel("Alto:"), spinAltoCaja),
                filaPaso(new JLabel("Esquinas:"), spinRadio, new JLabel("Opacidad %:"), spinOpacidad),
                filaBotonesEl);

        // ---- Paso 2: qué sale en el diploma
        listaElementos.setLayout(new BoxLayout(listaElementos, BoxLayout.Y_AXIS));
        listaElementos.setOpaque(false);
        JButton bAddTexto = new JButton("+ Texto"), bAddImagen = new JButton("+ Imagen"), bAddRecuadro = new JButton("+ Recuadro"), bAddDato = new JButton("+ Dato");
        JComboBox<String> cbDato = new JComboBox<>();
        for (String[] dt : DATOS_DIPLOMA) cbDato.addItem(dt[1]);
        for (JButton b : new JButton[]{bAddTexto, bAddImagen, bAddRecuadro, bAddDato}) b.setMargin(new Insets(2, 8, 2, 8));
        bAddTexto.addActionListener(e -> anadirElemento("TEXTO", null));
        bAddRecuadro.addActionListener(e -> anadirElemento("RECUADRO", null));
        bAddDato.addActionListener(e -> anadirElemento("DATO", DATOS_DIPLOMA[cbDato.getSelectedIndex()][0]));
        bAddImagen.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            fc.setFileFilter(new FileNameExtensionFilter("Imágenes (PNG, JPG, TIFF, SVG, GIF, BMP)", ImagenesDiploma.EXTENSIONES));
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) anadirElemento("IMAGEN", fc.getSelectedFile().getAbsolutePath());
        });
        chkColoresAutomaticos = new JCheckBox("Colores por banda y modo", false);
        chkColoresAutomaticos.setOpaque(false);
        btnConfigurarColores = new JButton("Configurar…");
        btnConfigurarColores.setMargin(new Insets(2, 8, 2, 8));
        btnConfigurarColores.addActionListener(e -> mostrarDialogoColores());
        JPanel paso2 = paso("2 · Qué sale en el diploma", listaElementos,
                filaPaso(bAddTexto, bAddImagen, bAddRecuadro), filaPaso(cbDato, bAddDato),
                filaPaso(chkColoresAutomaticos, btnConfigurarColores));

        // ---- Paso 1: fondo
        JButton bFondoImg = new JButton("Elegir imagen…"), bFondoColor = new JButton("Color…"), bFondoQuitar = new JButton("Quitar");
        for (JButton b : new JButton[]{bFondoImg, bFondoColor, bFondoQuitar}) b.setMargin(new Insets(2, 8, 2, 8));
        bFondoImg.addActionListener(ignored -> cargarImagenSeleccionada());
        bFondoColor.addActionListener(ignored -> {
            Color c = LibroGuardiaUI.elegirColor(this, "Color de fondo del diploma", new Color(243, 234, 210));
            if (c != null) ponerFondoDeColor(c);
        });
        bFondoQuitar.addActionListener(ignored -> ponerFondoDeColor(Color.WHITE));
        JPanel paso1 = paso("1 · Fondo", filaPaso(bFondoImg, bFondoColor, bFondoQuitar));

        JPanel izquierda = new JPanel();
        izquierda.setLayout(new BoxLayout(izquierda, BoxLayout.Y_AXIS));
        izquierda.setBorder(BorderFactory.createEmptyBorder(8, 14, 2, 6));
        for (JPanel pp : new JPanel[]{paso1, paso2, paso3}) { pp.setAlignmentX(Component.LEFT_ALIGNMENT); if (pp != paso1) izquierda.add(Box.createVerticalStrut(6)); izquierda.add(pp); }
        JPanel izqArriba = new JPanel(new BorderLayout());
        izqArriba.add(izquierda, BorderLayout.NORTH);
        JScrollPane spIzq = new JScrollPane(izqArriba, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        spIzq.setBorder(null);
        spIzq.getVerticalScrollBar().setUnitIncrement(16);
        spIzq.setPreferredSize(new Dimension(ANCHO_PASOS + 36, 500));
        add(spIzq, BorderLayout.WEST);

        // ---- Centro: el diploma, y debajo la ayuda y la hora
        JPanel centro = new JPanel(new BorderLayout());
        centro.setBorder(BorderFactory.createEmptyBorder(8, 4, 4, 14));
        centro.add(panelDiseno, BorderLayout.CENTER);
        JPanel pie = new JPanel(new BorderLayout(10, 0));
        pie.setBorder(BorderFactory.createEmptyBorder(6, 2, 2, 0));
        JLabel ayuda = new JLabel("Pincha para elegir · arrastra con el botón izquierdo para mover · nodos o rueda para el tamaño · doble clic en un texto para escribir");
        ayuda.setFont(ayuda.getFont().deriveFont(11f));
        ayuda.setForeground(new Color(169, 186, 211));
        ayuda.setToolTipText(ayuda.getText());   // en las pantallas pequeñas no cabe entero
        ayuda.setMinimumSize(new Dimension(10, 16));
        pie.add(ayuda, BorderLayout.CENTER);
        historial = new Deshacer(getRootPane(), () -> Deshacer.aTexto(exportarConfiguracion()), this::ponerDiseno, () -> arrastrandoAhora || editorAbierto != null);   // 2.48
        JPanel pieDer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        pieDer.add(historial.bDeshacer);
        pieDer.add(historial.bRehacer);
        pieDer.add(new JLabel("  Hora:"));
        cbHoraDiploma.setToolTipText("Hora que se imprime en el diploma: UTC o LOCAL");
        pieDer.add(cbHoraDiploma);
        pie.add(pieDer, BorderLayout.EAST);
        centro.add(pie, BorderLayout.SOUTH);
        add(centro, BorderLayout.CENTER);

        // ---- Abajo: la consola y los botones
        JButton btnGenerar = new JButton("Generar diplomas PDF");
        btnGenerar.setFont(new Font("Arial", Font.BOLD, 13));
        btnGenerar.setBackground(new Color(34, 139, 34));
        btnGenerar.setForeground(Color.WHITE);
        btnGenerar.addActionListener(ignored -> procesarDiplomas());
        JButton btnAceptarDip = new JButton("Guardar");
        btnAceptarDip.setFont(new Font("Arial", Font.BOLD, 13));
        btnAceptarDip.setToolTipText("Guarda la configuración del diploma de esta actividad (si es del radioclub, también la sube al radioclub)");
        btnAceptarDip.addActionListener(ignored -> aceptarConfiguracion());
        btnSubirRC.addActionListener(ignored -> subirConfiguracionRadioclub());
        btnSubirRC.setVisible(false);
        btnVistaReal.addActionListener(e -> cambiarVistaReal());
        txtLog = new JTextArea(2, 50);
        txtLog.setEditable(false);
        txtLog.setLineWrap(true);
        txtLog.setWrapStyleWord(true);
        JScrollPane scrollLog = new JScrollPane(txtLog, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        EstiloB26.marco(scrollLog);
        txtLog.setToolTipText("Consola: lo que va haciendo el programa");
        JLabel lblConsola = new JLabel("Consola");
        lblConsola.setForeground(new Color(159, 176, 201));
        JPanel abajo = new JPanel(new BorderLayout(8, 0));
        abajo.setBorder(BorderFactory.createEmptyBorder(4, 14, 8, 8));
        abajo.add(lblConsola, BorderLayout.WEST);
        // De alto, dos líneas justas (si no, se ve un trozo de la de arriba)
        scrollLog.setPreferredSize(new Dimension(300, 2 * txtLog.getFontMetrics(txtLog.getFont()).getHeight() + 10));
        scrollLog.setMinimumSize(scrollLog.getPreferredSize());
        JPanel cajaLog = new JPanel(new GridBagLayout());
        GridBagConstraints gl = new GridBagConstraints();
        gl.weightx = 1;
        gl.fill = GridBagConstraints.HORIZONTAL;
        cajaLog.add(scrollLog, gl);
        abajo.add(cajaLog, BorderLayout.CENTER);
        JPanel botonesAbajo = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 8));
        botonesAbajo.add(btnVistaReal); botonesAbajo.add(btnAceptarDip); botonesAbajo.add(btnGenerar);
        abajo.add(botonesAbajo, BorderLayout.EAST);
        add(abajo, BorderLayout.SOUTH);

        // ---- Acciones del paso 3
        cbFuente.addActionListener(ignored -> {
            if (actualizandoUI) return;
            String antes = (String) cbEstilo.getSelectedItem();
            String familia = (String) cbFuente.getSelectedItem();
            rellenarEstilos(familia, antes);
            String ahora = (String) cbEstilo.getSelectedItem();
            if (antes != null && !antes.equals(ahora))
                log("La tipografía «" + familia + "» no tiene «" + antes + "»: se usa «" + ahora + "».");
            aplicarCambiosDesdeUI();
        });
        cbEstilo.addActionListener(ignored -> aplicarCambiosDesdeUI());
        spinTamano.addChangeListener(ignored -> aplicarCambiosDesdeUI());
        spinPosX.addChangeListener(ignored -> aplicarCambiosDesdeUI());
        spinPosY.addChangeListener(ignored -> aplicarCambiosDesdeUI());
        spinAnchoCaja.addChangeListener(ignored -> aplicarCambiosDesdeUI());
        spinAltoCaja.addChangeListener(ignored -> aplicarCambiosDesdeUI());
        spinOpacidad.addChangeListener(ignored -> aplicarCambiosDesdeUI());
        chkSombra.addActionListener(ignored -> aplicarCambiosDesdeUI());
        chkSombraImg.addActionListener(ignored -> { chkSombra.setSelected(chkSombraImg.isSelected()); aplicarCambiosDesdeUI(); });
        btnColorTexto.addActionListener(ignored -> seleccionarColorTexto());
        btnColorFondo.addActionListener(ignored -> seleccionarColorFondo());
        spinTransparencia.addChangeListener(ignored -> aplicarCambiosDesdeUI());
        spinRadio.addChangeListener(ignored -> aplicarCambiosDesdeUI());
        btnFrente.addActionListener(e -> moverCapa(true));
        btnAlFondo.addActionListener(e -> moverCapa(false));
        btnBorrarEl.addActionListener(e -> borrarElegido());
        cargarFuentesDelSistemaEnSegundoPlano();

        panelDiseno.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                panelDiseno.recalcularEscala();
            }
        });

        rellenarLista();
        seleccionarCampo("CALL");
        EstiloB26.ventana(this, "Generador de diplomas");   // 2.48: la franja, los campos y las listas, como en las demás ventanas
        btnBorrarEl.setBackground(EstiloB26.ROJO);
        btnBorrarEl.setForeground(new Color(255, 217, 212));
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowOpened(java.awt.event.WindowEvent e) { SwingUtilities.invokeLater(historial::empezar); }   // con el diseño ya cargado
            @Override public void windowClosed(java.awt.event.WindowEvent e) { historial.parar(); }
        });
        ajustarTamanoVentana();
    }

    // ===================== 2.48: DESHACER Y REHACER (Ctrl+Z y Ctrl+Y) =====================
    private Deshacer historial;
    private boolean arrastrandoAhora = false;
    private Runnable editorAbierto = null;   // cierra, sin cambiar nada, el campo donde se escribe dentro del diploma

    /** Deja el diploma como estaba en ese paso, y elige lo que haya vuelto. */
    private void ponerDiseno(String texto) {
        java.util.Set<String> antes = new HashSet<>(camposMap.keySet());
        aplicarConfiguracion(Deshacer.aBase64(texto), false);
        String vuelve = null;
        for (String id : orden) if (!antes.contains(id)) vuelve = id;
        if (vuelve != null) seleccionarCampo(vuelve);
        else if (idCampoSeleccionado == null || !camposMap.containsKey(idCampoSeleccionado)) ningunoElegido();
        panelDiseno.repaint();
    }

    private void ningunoElegido() {
        idCampoSeleccionado = null;
        rellenarLista();
        lblCampoSeleccionado.setText("Elige algo en la lista o pincha en el diploma");
        panelDiseno.repaint();
    }

    /** La ventana se abre con el tamaño que necesita para que no se corte nada; si no cabe en la pantalla, maximizada. */
    private void ajustarTamanoVentana() {
        Rectangle pantalla = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        pack();
        Dimension pref = getSize();
        int w = Math.max(1600, pref.width + 20), h = Math.max(1036, pref.height + 20);   // con esto se ve todo el panel de propiedades
        if (w <= pantalla.width && h <= pantalla.height) {
            setSize(w, h);
            setLocationRelativeTo(null);
        } else {
            setBounds(pantalla);
            setExtendedState(getExtendedState() | MAXIMIZED_BOTH);
        }
    }

    // ===================== CONFIGURACIÓN GUARDADA DEL DIPLOMA (por actividad) =====================
    private int numeralConfig = 0;
    private String disenoAlAbrir = null;   // 2.33: el diseño tal como estaba al abrir (sin fecha)

    /** El diseño sin la línea de la fecha que pone Properties.store, y en orden: para comparar dos diseños. */
    private static String firmaDiseno(String cfg) {
        try {
            String t = new String(java.util.Base64.getDecoder().decode(cfg), StandardCharsets.UTF_8);
            java.util.List<String> l = new ArrayList<>();
            for (String x : t.split("\\R")) if (!x.startsWith("#") && !x.isBlank()) l.add(x);
            java.util.Collections.sort(l);
            return String.join("\n", l);
        } catch (Exception e) { return ""; }
    }

    /** Al abrir "Configurar Diploma": se recuerda la actividad y, si ya estaba configurado, se carga como se dejó. */
    public void prepararConfiguracion(int numeral) {
        numeralConfig = numeral;
        if (numeral <= 0) return;
        String cfg = LibroGuardiaUI.ConfigApp.get("DIPLOMA_CFG_" + numeral, "");
        if (!cfg.isEmpty()) aplicarConfiguracion(cfg);
        String sub = subcarpetaRadioclub(numeral);
        btnSubirRC.setVisible(false);   // ya no hace falta: «Guardar» también lo sube al radioclub
        String subDis = carpetaDisenoRadioclub(numeral);
        // 2.19: se baja por detrás (antes se bajaba aquí y, si el FTP iba lento, la ventana se quedaba congelada)
        if (subDis != null) {
            // 2.36: la foto se hace DESPUÉS de lo que la ventana pone sola al abrirse (la plantilla de ejemplo va en un
            // invokeLater del constructor). En la 2.33-2.35 se hacía antes: en un ordenador sin diseño guardado, la plantilla
            // de ejemplo contaba como «has hecho cambios» y el diseño del radioclub no se ponía nunca.
            disenoAlAbrir = null;
            SwingUtilities.invokeLater(() -> disenoAlAbrir = firmaDiseno(exportarConfiguracion()));
            log("Cargando el diseño del diploma del radioclub…");
            String miDestino = txtDestino.getText().trim();
            Thread t = new Thread(() -> cargarConfiguracionRadioclub(subDis, miDestino), "DisenoDiplomaRC");
            t.setDaemon(true);
            t.start();
        }
        String modo = LibroGuardiaUI.ConfigApp.get("DIPLOMA_MODO_" + numeral, "");
        if ("AUTO".equals(modo)) log("Este diploma se crea automáticamente al añadir cada contacto (se guarda en: " + txtDestino.getText().trim() + ").");
        else if ("LOTE".equals(modo)) log("Este diploma se crea con el botón \"Generar Diplomas PDF\" (todos a la vez).");
    }

    private final JButton btnSubirRC = new JButton("Subir configuración al radioclub");

    /** Subcarpeta de la actividad si es del radioclub y se comparte con el radioclub; si no, null. */
    private static String subcarpetaRadioclub(int numeral) {
        if (numeral <= 0) return null;
        try (java.sql.Connection c = LibroGuardiaUI.DatabaseManager.conectar();
             java.sql.PreparedStatement ps = c.prepareStatement("SELECT nombre FROM actividades WHERE numeral = ? AND COALESCE(radioclub,0) = 1")) {
            ps.setInt(1, numeral);
            try (java.sql.ResultSet rs = ps.executeQuery()) { return rs.next() ? subcarpetaWeb(rs.getString(1)) : null; }
        } catch (Exception e) { return null; }
    }

    /** Carpeta del diseño de una actividad del radioclub: por su identificador (el mismo en todos los ordenadores). */
    private static String carpetaDisenoRadioclub(int numeral) {
        try (java.sql.Connection c = LibroGuardiaUI.DatabaseManager.conectar();
             java.sql.PreparedStatement ps = c.prepareStatement("SELECT COALESCE(uuid,'') FROM actividades WHERE numeral = ? AND COALESCE(radioclub,0) = 1")) {
            ps.setInt(1, numeral);
            try (java.sql.ResultSet rs = ps.executeQuery()) { if (rs.next() && !rs.getString(1).isEmpty()) return "diseno_" + rs.getString(1); }
        } catch (Exception ignored) { }
        return null;
    }

    /** Botón "Subir configuración al radioclub": el diseño y la imagen de fondo, al FTP y/o Drive del radioclub. */
    private void subirConfiguracionRadioclub() { subirConfiguracionRadioclub(false); }

    /** Sube el diseño y el fondo al radioclub. Con «silencioso», solo se avisa si algo falla. */
    private void subirConfiguracionRadioclub(boolean silencioso) {
        String sub = carpetaDisenoRadioclub(numeralConfig);
        if (silencioso && (sub == null || (!Radioclub.dipEnFtp() && !Radioclub.dipEnDrive()))) return;
        if (sub == null) { JOptionPane.showMessageDialog(this, "Esta actividad del radioclub aún no se ha compartido: sincroniza con el radioclub y vuelve a probar.", "Subir configuración", JOptionPane.WARNING_MESSAGE); return; }
        File fondo = new File(txtImagen.getText().trim());
        if (!fondo.isFile()) { JOptionPane.showMessageDialog(this, "Elige primero la plantilla (imagen de fondo).", "Subir configuración", JOptionPane.WARNING_MESSAGE); return; }
        LibroGuardiaUI.ConfigApp.put("DIPLOMA_CFG_" + numeralConfig, exportarConfiguracion());
        String n = fondo.getName().toLowerCase();
        String nombreFondo = "fondo" + (n.contains(".") ? n.substring(n.lastIndexOf('.')) : ".jpg");
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        String err;
        java.util.List<String> avisosLetras = new ArrayList<>();
        try {
            byte[] img = java.nio.file.Files.readAllBytes(fondo.toPath());
            String quien = LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual;
            String txt = nombreFondo + "\n" + quien + "\n" + System.currentTimeMillis() + "\n" + exportarConfiguracion();
            err = Radioclub.guardarArchivoDiplomaRC(sub, nombreFondo, img);
            // letras.pdf (para la app del móvil): antes que diseno.cfg, para que el diseño nuevo no llegue sin sus letras
            if (err == null) err = Radioclub.guardarArchivoDiplomaRC(sub, "letras.pdf", pdfLetrasDiseno(avisosLetras));
            // Las imágenes del diseño (logo, sello, firma…): para que la app del móvil las ponga también («img_<id>.<ext>»)
            if (err == null) {
                for (Map.Entry<String, PropiedadesCampo> e : camposMap.entrySet()) {
                    PropiedadesCampo pc = e.getValue();
                    if (!"IMAGEN".equals(pc.tipo) || !pc.visible || pc.imagen == null || pc.imagen.isEmpty()) continue;
                    File fi = new File(pc.imagen);
                    if (!fi.isFile()) continue;
                    String ni = fi.getName().toLowerCase(java.util.Locale.ROOT);
                    String ext = ni.contains(".") ? ni.substring(ni.lastIndexOf('.')) : ".png";
                    err = Radioclub.guardarArchivoDiplomaRC(sub, "img_" + e.getKey() + ext, java.nio.file.Files.readAllBytes(fi.toPath()));
                    if (err != null) break;
                }
            }
            if (err == null) err = Radioclub.guardarArchivoDiplomaRC(sub, "diseno.cfg", txt.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) { err = e.getMessage(); }
        setCursor(Cursor.getDefaultCursor());
        if (err == null) log("Configuración subida al radioclub (" + (Radioclub.dipEnFtp() ? "FTP" : "") + (Radioclub.dipEnFtp() && Radioclub.dipEnDrive() ? " y " : "") + (Radioclub.dipEnDrive() ? "Drive" : "") + "): los demás socios verán este diseño al configurar el diploma de esta actividad.");
        else JOptionPane.showMessageDialog(this, "No se ha podido subir: " + err, "Subir configuración al radioclub", JOptionPane.WARNING_MESSAGE);
        if (err == null && !avisosLetras.isEmpty()) {
            String aviso = "Estas letras no se han metido en el PDF de letras para el móvil:\n- " + String.join("\n- ", avisosLetras)
                    + "\n\nEn el móvil, los diplomas no podrán salir con esas letras. En el PC no cambia nada.";
            if (silencioso) log(aviso.replace("\n", " "));
            else JOptionPane.showMessageDialog(this, aviso, "Subir configuración al radioclub", JOptionPane.WARNING_MESSAGE);
        }
    }

    /**
     * «letras.pdf» para la app del móvil: las letras del diseño metidas ENTERAS (sin recortar), para que el móvil haga
     * los diplomas iguales que el PC. Una página por archivo de letra. En la información del PDF:
     * «B26Letras» = cuántas páginas llevan letra; «B26Letra<n>» = «familia|estilo» de la página n (1, 2…), separadas
     * por «;» si varias usan el mismo archivo. En los recursos de la página n la letra se llama «B26L<n>».
     * Las letras de siempre (Helvetica, Times-Roman, Courier) no van. En «avisos» quedan las que no se han podido meter.
     */
    private final Map<String, byte[]> letrasRCDiseno = new HashMap<>();   // 2.37
    private String letrasPdfActual = "";   // 2.37: el letras.pdf del radioclub de este diseño (en diplomas_radioclub)
    private byte[] pdfLetrasDiseno(java.util.List<String> avisos) throws IOException {
        java.util.List<String> estandar = java.util.List.of("Helvetica", "Times-Roman", "Courier");
        Map<String, java.util.List<String>> porArchivo = new LinkedHashMap<>();
        Map<String, File> archivos = new HashMap<>();
        for (PropiedadesCampo prop : new java.util.TreeMap<>(camposMap).values()) {
            if (!prop.visible || prop.familiaFuente == null || estandar.contains(prop.familiaFuente)) continue;
            String clave = prop.familiaFuente + "|" + prop.estiloFuente;
            File f = LibroGuardiaUI.FuentesSistema.archivo(prop.familiaFuente, prop.estiloFuente, true);   // la misma que usa al generar
            if (f == null) {
                byte[] b = LibroGuardiaUI.FuentesSistema.bytesRC(prop.familiaFuente, prop.estiloFuente, true);   // 2.37: la del radioclub
                if (b != null) {
                    String k = "rc:" + java.util.Arrays.hashCode(b);
                    java.util.List<String> l = porArchivo.computeIfAbsent(k, x -> new ArrayList<>());
                    if (!l.contains(clave)) l.add(clave);
                    letrasRCDiseno.put(k, b);
                    continue;
                }
                String a = "«" + prop.familiaFuente + "» (" + prop.estiloFuente + "): no se encuentra en este ordenador.";
                if (!avisos.contains(a)) avisos.add(a);
                continue;
            }
            java.util.List<String> l = porArchivo.computeIfAbsent(f.getAbsolutePath(), k -> new ArrayList<>());
            if (!l.contains(clave)) l.add(clave);
            archivos.put(f.getAbsolutePath(), f);
        }
        try (PDDocument doc = new PDDocument()) {
            int n = 0;
            for (Map.Entry<String, java.util.List<String>> en : porArchivo.entrySet()) {
                PDFont pf;
                try {
                    byte[] brc = letrasRCDiseno.get(en.getKey());
                    pf = org.apache.pdfbox.pdmodel.font.PDType0Font.load(doc,   // ENTERA, sin recortar (embedSubset = false)
                            brc != null ? new org.apache.pdfbox.io.RandomAccessReadBuffer(brc)
                                    : new org.apache.pdfbox.io.RandomAccessReadBufferedFile(archivos.get(en.getKey())), false, false);
                } catch (Exception ex) {
                    String a = "«" + String.join("», «", en.getValue()).replace("|", " ") + "»: " + motivoFuente(ex);
                    if (!avisos.contains(a)) avisos.add(a);
                    continue;
                }
                n++;
                PDPage pag = new PDPage(PDRectangle.A4);
                doc.addPage(pag);
                org.apache.pdfbox.pdmodel.PDResources res = new org.apache.pdfbox.pdmodel.PDResources();
                res.put(org.apache.pdfbox.cos.COSName.getPDFName("B26L" + n), pf);
                pag.setResources(res);
                StringBuilder muestra = new StringBuilder();   // una muestra con las letras que tenga esa fuente
                for (char c : (String.join("  ", en.getValue()).replace("|", " ") + "  ABCDEFGHIJKLMNOPQRSTUVWXYZ 0123456789 ÁÉÍÓÚÑ").toCharArray()) {
                    try { pf.encode(String.valueOf(c)); muestra.append(c); } catch (Exception sinLetra) { /* esa letra no está */ }
                }
                if (muestra.length() > 0) {
                    try (PDPageContentStream cs = new PDPageContentStream(doc, pag)) {
                        cs.beginText();
                        cs.setFont(pf, 20);
                        cs.newLineAtOffset(40, 780);
                        cs.showText(muestra.toString());
                        cs.endText();
                    }
                }
                doc.getDocumentInformation().setCustomMetadataValue("B26Letra" + n, String.join(";", en.getValue()));
            }
            if (n == 0) {   // el diseño solo usa letras de siempre: el PDF va igual, con una página que lo dice
                PDPage pag = new PDPage(PDRectangle.A4);
                doc.addPage(pag);
                try (PDPageContentStream cs = new PDPageContentStream(doc, pag)) {
                    cs.beginText();
                    cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 14);
                    cs.newLineAtOffset(40, 780);
                    cs.showText("Este diseno solo usa las letras de siempre (Helvetica, Times-Roman, Courier).");
                    cs.endText();
                }
            }
            doc.getDocumentInformation().setTitle("Bitacora 26 - letras del diploma");
            doc.getDocumentInformation().setCustomMetadataValue("B26Letras", String.valueOf(n));
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        }
    }

    /** Al configurar el diploma de una actividad del radioclub: se carga el diseño y el fondo que haya subido un socio. */
    /** Fuera de la ventana: baja el diseño; lo que toca la ventana se hace en la ventana (SwingUtilities). */
    private void cargarConfiguracionRadioclub(String sub, String miDestino) {
        java.util.function.Consumer<String> logEnVentana = t -> SwingUtilities.invokeLater(() -> log(t));
        try {
            if (!Radioclub.dipEnFtp() && !Radioclub.dipEnDrive()) { logEnVentana.accept("Radioclub: no está configurado dónde se guardan los diplomas (Gestión del radioclub)."); return; }
            byte[] b = Radioclub.leerArchivoDiplomaRC(sub, "diseno.cfg");
            if (b == null) { String err = Radioclub.ultimoErrorDiplomaRC; logEnVentana.accept(err != null ? "No se ha podido leer el diseño del radioclub (" + err + ")." : "Todavía no hay un diseño de este diploma subido al radioclub."); return; }
            String[] partes = new String(b, StandardCharsets.UTF_8).split("\n", 4);
            if (partes.length < 4) return;
            byte[] img = Radioclub.leerArchivoDiplomaRC(sub, partes[0].trim());
            if (img == null) return;
            File dir = new File(new File(new File(LibroGuardiaUI.DatabaseManager.obtenerRutaActiva()).getParentFile(), "diplomas_radioclub"), sub);
            java.nio.file.Files.createDirectories(dir.toPath());
            File fondo = new File(dir, partes[0].trim());
            java.nio.file.Files.write(fondo.toPath(), img);
            java.util.Properties p = new java.util.Properties();
            p.load(new java.io.StringReader(new String(java.util.Base64.getDecoder().decode(partes[3].trim()), StandardCharsets.UTF_8)));
            p.setProperty("img", fondo.getAbsolutePath());
            // 2.37: las letras del diseño (dentro de letras.pdf; no se sacan como archivo de letra suelto)
            byte[] letras = Radioclub.leerArchivoDiplomaRC(sub, "letras.pdf");
            if (letras != null && letras.length > 0) {
                File fl = new File(dir, "letras.pdf");
                java.nio.file.Files.write(fl.toPath(), letras);
                p.setProperty("letras", fl.getAbsolutePath());
                LibroGuardiaUI.FuentesSistema.cargarLetrasPdf(fl);
            }
            if (!miDestino.isEmpty()) p.setProperty("dest", miDestino);   // la carpeta de guardado es la de este ordenador
            // 2.33: imágenes añadidas (logo, sello…) que no están en este ordenador (el diseño se hizo en otro):
            // se bajan las que subió el otro ordenador («img_<id>.<ext>»)
            for (String key : p.stringPropertyNames()) {
                if (!key.startsWith("f.X") || !key.endsWith(".tipo") || !"IMAGEN".equals(p.getProperty(key))) continue;
                String id = key.substring(2, key.length() - 5);
                String ruta = p.getProperty("f." + id + ".img", "");
                if (ruta.isEmpty() || new File(ruta).isFile()) continue;
                String ni = new File(ruta.replace('\\', '/')).getName().toLowerCase(java.util.Locale.ROOT);
                String ext = ni.contains(".") ? ni.substring(ni.lastIndexOf('.')) : ".png";
                byte[] bi = Radioclub.leerArchivoDiplomaRC(sub, "img_" + id + ext);
                if (bi == null) continue;
                File fi = new File(dir, "img_" + id + ext);
                java.nio.file.Files.write(fi.toPath(), bi);
                p.setProperty("f." + id + ".img", fi.getAbsolutePath());
            }
            java.io.StringWriter sw = new java.io.StringWriter();
            p.store(sw, null);
            String cfg = java.util.Base64.getEncoder().encodeToString(sw.toString().getBytes(StandardCharsets.UTF_8));
            String cuando = "";
            try { cuando = new java.text.SimpleDateFormat("dd/MM HH:mm").format(new java.util.Date(Long.parseLong(partes[2].trim()))); } catch (Exception ignored) { }
            String aviso = "Configuración del radioclub cargada" + (partes[1].isBlank() ? "" : " (subida por " + partes[1].trim() + (cuando.isEmpty() ? "" : ", " + cuando) + ")") + ".";
            SwingUtilities.invokeLater(() -> {
                // 2.33: si mientras se bajaba has añadido o movido algo, no se pisa (antes se perdían las imágenes recién puestas)
                String ahora = firmaDiseno(exportarConfiguracion());
                if (disenoAlAbrir != null && !ahora.equals(disenoAlAbrir)) {
                    if (!firmaDiseno(cfg).equals(ahora))
                        log("Hay un diseño del radioclub, pero no lo pongo porque ya has hecho cambios. Al pulsar Guardar se sube el tuyo.");
                    return;
                }
                LibroGuardiaUI.ConfigApp.put("DIPLOMA_CFG_" + numeralConfig, cfg);
                aplicarConfiguracion(cfg);
                log(aviso);
            });
        } catch (Exception e) {
            logEnVentana.accept("No se ha podido cargar la configuración del radioclub: " + e.getMessage());
        }
    }


    // ======================= ELEMENTOS NUEVOS DEL DIPLOMA (texto, imagen, recuadro, dato) =======================
    /** Datos del contacto que se pueden poner con «+ Dato» (código, nombre). */
    static final String[][] DATOS_DIPLOMA = {{"CALL", "QRZ (indicativo)"}, {"QRA", "QRA (nombre)"}, {"QTH", "QTH"}, {"DATE", "Fecha"},
            {"TIME", "Hora"}, {"BAND", "Banda"}, {"MODE", "Modo"}, {"RST_SENT", "RST enviado"}, {"RST_RCVD", "RST recibido"}, {"FREQ", "Frecuencia"}};
    private static final Map<String, String> MUESTRA = Map.of("CALL", "EA1DEMO", "QRA", "JUAN EJEMPLO", "QTH", "QTH", "DATE", "10/01/1985",
            "TIME", "14:02 UTC", "BAND", "40M", "MODE", "SSB", "RST_SENT", "59", "RST_RCVD", "59", "FREQ", "7.150 MHz");
    /** Orden de dibujo: el primero, al fondo; el último, delante. */
    private final java.util.List<String> orden = new ArrayList<>();
    private int contadorExtras = 0;
    private Map<String, String> textosVista = null;   // datos del contacto real de la vista previa (null = de ejemplo)
    private final JPanel listaElementos = new JPanel();
    private final JCheckBox chkSombra = new JCheckBox("Sombra"), chkSombraImg = new JCheckBox("Sombra");
    private final JSpinner spinOpacidad = new JSpinner(new SpinnerNumberModel(100, 5, 100, 5));
    private final JTextField txtTextoEl = new JTextField(16);
    private JPanel filaTextoEl, filaLetra, filaEstilo, filaFondoEl, filaSombraImg;
    private final JButton btnFrente = new JButton("Al frente"), btnAlFondo = new JButton("Al fondo"), btnBorrarEl = new JButton("Borrar");
    private final JButton btnVistaReal = new JButton("Vista previa con un contacto real");

    /** Un paso de la izquierda: recuadro con su título en ámbar, como en las demás ventanas (2.48). */
    private static final int ANCHO_PASOS = 330;
    private JPanel paso(String titulo, JComponent... cs) {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setOpaque(false);
        p.setBorder(new EstiloB26.Recuadro(titulo));
        for (JComponent c : cs) { c.setAlignmentX(Component.LEFT_ALIGNMENT); p.add(c); }
        p.setMaximumSize(new Dimension(ANCHO_PASOS, Integer.MAX_VALUE));
        return p;
    }

    private JPanel filaPaso(JComponent... cs) {
        JPanel f = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        f.setOpaque(false);
        for (JComponent c : cs) f.add(c);
        f.setAlignmentX(Component.LEFT_ALIGNMENT);
        f.setMaximumSize(new Dimension(ANCHO_PASOS, f.getPreferredSize().height));
        return f;
    }

    private String nombreElemento(String id) {
        PropiedadesCampo p = camposMap.get(id);
        if (p == null) return id;
        switch (p.tipo) {
            case "TEXTO": { String t = p.texto.replace("\n", " "); return "Texto: «" + (t.length() > 16 ? t.substring(0, 15) + "…" : t) + "»"; }
            case "IMAGEN": return "Imagen: " + new File(p.imagen).getName();
            case "RECUADRO": return "Recuadro";
            case "DATO": for (String[] d : DATOS_DIPLOMA) if (d[0].equals(p.campoDato)) return "Dato: " + d[1]; return "Dato";
            default: { JLabel n = nombresCampo.get(id); return n == null ? id : n.getText(); }
        }
    }

    /** Un botoncito de una fila de la lista (ojo, lápiz o papelera). */
    private static JLabel botoncito(EstiloB26.Dibujo d, Color c, String ayuda, Runnable que) {
        JLabel l = new JLabel(new EstiloB26.Icono(d, c));
        l.setToolTipText(ayuda);
        l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        l.setBorder(BorderFactory.createEmptyBorder(0, 3, 0, 3));
        l.addMouseListener(new MouseAdapter() { @Override public void mousePressed(MouseEvent e) { if (SwingUtilities.isLeftMouseButton(e)) que.run(); } });
        return l;
    }

    /** Lista del paso 2: «Datos del contacto» y «Añadido por ti», con el ojo (ver / ocultar), el lápiz y la papelera. */
    private void rellenarLista() {
        listaElementos.removeAll();
        for (int g = 0; g < 2; g++) {
            boolean campos = g == 0;
            java.util.List<String> ids = new ArrayList<>();
            for (String id : orden) { PropiedadesCampo p = camposMap.get(id); if (p != null && "CAMPO".equals(p.tipo) == campos) ids.add(id); }
            if (campos) ids.sort(java.util.Comparator.comparingInt(id -> java.util.Arrays.asList("CALL", "QRA", "DATE", "TIME", "BAND", "MODE", "RST_SENT", "RST_RCVD", "FREQ", "QTH").indexOf(id)));
            if (ids.isEmpty()) continue;
            JLabel h = new JLabel(campos ? "Datos del contacto" : "Añadido por ti");
            h.setFont(h.getFont().deriveFont(10.5f));
            h.setForeground(new Color(169, 186, 211));
            h.setBorder(BorderFactory.createEmptyBorder(4, 2, 2, 0));
            h.setAlignmentX(Component.LEFT_ALIGNMENT);
            listaElementos.add(h);
            for (String id : ids) {
                PropiedadesCampo p = camposMap.get(id);
                boolean sel = id.equals(idCampoSeleccionado);
                JPanel fila = new JPanel(new BorderLayout()) {
                    @Override protected void paintComponent(Graphics g0) {
                        if (!sel) return;
                        Graphics2D g = (Graphics2D) g0.create();
                        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        g.setColor(LibroGuardiaUI.TEMA_AMBAR);
                        g.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
                        g.dispose();
                    }
                };
                fila.setOpaque(false);
                fila.setBorder(BorderFactory.createEmptyBorder(1, 7, 1, 3));
                fila.setMaximumSize(new Dimension(ANCHO_PASOS, 24));
                fila.setAlignmentX(Component.LEFT_ALIGNMENT);
                Color fg = sel ? new Color(27, 38, 56) : new Color(232, 238, 248);
                JLabel nom = new JLabel(nombreElemento(id));
                nom.setForeground(fg);
                if (!p.visible) nom.setText("<html><s>" + nom.getText() + "</s></html>");
                boolean suyo = !"CAMPO".equals(p.tipo);
                JPanel der = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
                der.setOpaque(false);
                der.add(botoncito(p.visible ? EstiloB26.Dibujo.OJO : EstiloB26.Dibujo.OCULTO, fg, "Ver u ocultar en el diploma", () -> {
                    historial.ya();
                    p.visible = !p.visible;
                    if (p.chkVisible != null) p.chkVisible.setSelected(p.visible);
                    p.label.setVisible(p.visible);
                    seleccionarCampo(id);
                    panelDiseno.repaint();
                }));
                der.add(botoncito(EstiloB26.Dibujo.LAPIZ, fg, "TEXTO".equals(p.tipo) ? "Escribir el texto" : "Elegir", () -> {
                    seleccionarCampo(id);
                    if ("TEXTO".equals(p.tipo)) editarEnLinea(id);
                }));
                // 2.33: papelera para quitar lo añadido (imagen, texto, recuadro, dato). 2.48: en todos, y sin preguntar: se recupera con Ctrl+Z.
                // Los datos del contacto (indicativo, fecha…) no se borran: se quitan del diploma y vuelven con el ojo.
                der.add(botoncito(EstiloB26.Dibujo.PAPELERA, fg, suyo ? "Borrar del diploma (Ctrl+Z lo recupera)" : "Quitar del diploma (vuelve con el ojo o con Ctrl+Z)", () -> {
                    String nombre = nombreElemento(id);
                    seleccionarCampo(id);
                    borrarElegido();
                    log((suyo ? "Borrado: " : "Quitado: ") + nombre + ". Si te arrepientes, Ctrl+Z o «Deshacer».");
                }));
                fila.add(nom, BorderLayout.CENTER);
                fila.add(der, BorderLayout.EAST);
                fila.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                MouseAdapter elegir = new MouseAdapter() { @Override public void mousePressed(MouseEvent e) { seleccionarCampo(id); } };
                fila.addMouseListener(elegir);
                nom.addMouseListener(elegir);
                listaElementos.add(fila);
            }
        }
        listaElementos.revalidate();
        listaElementos.repaint();
    }

    /** Crea un elemento nuevo (TEXTO, IMAGEN, RECUADRO o DATO) en el centro del diploma. */
    private void anadirElemento(String tipo, String valor) {
        historial.ya();
        String id = "X" + (++contadorExtras);
        while (camposMap.containsKey(id)) id = "X" + (++contadorExtras);
        PropiedadesCampo p = crearElemento(id, tipo);
        int w = panelDiseno.imagenAncho(), h = panelDiseno.imagenAlto();
        if (w <= 0) { w = 2480; h = 1754; }
        switch (tipo) {
            case "TEXTO" -> { p.texto = "Texto nuevo"; p.anchoCaja = w / 4; p.altoCaja = h / 18; p.tamanoFuente = Math.max(16, h / 40); p.estiloFuente = "Normal"; }
            case "RECUADRO" -> { p.anchoCaja = w / 4; p.altoCaja = h / 8; p.colorFondo = new Color(27, 58, 107); p.transparenciaFondo = 70; p.radioEsquinas = Math.max(4, h / 80); }
            case "DATO" -> { p.campoDato = valor; p.anchoCaja = w / 5; p.altoCaja = h / 18; p.tamanoFuente = Math.max(16, h / 40); }
            case "IMAGEN" -> {
                p.imagen = valor;
                p.img = leerImagen(new File(valor));   // 2.21: también TIFF y SVG, con transparencia
                int lado = h / 6;
                if (p.img != null) { p.anchoCaja = lado * p.img.getWidth() / Math.max(1, p.img.getHeight()); p.altoCaja = lado; }
                else { p.anchoCaja = lado; p.altoCaja = lado; }
            }
        }
        p.posXOriginal = (w - p.anchoCaja) / 2;
        p.posYOriginal = (h - p.altoCaja) / 2;
        actualizarTextoMuestra(id);
        recalcularPosicionEtiquetaVisual(p);
        aplicarOrden();
        rellenarLista();
        seleccionarCampo(id);
        final String idF = id;
        if ("TEXTO".equals(tipo)) SwingUtilities.invokeLater(() -> editarEnLinea(idF)); else historial.ya();
    }

    /** Pone en marcha un elemento (su dibujo en la vista previa y el ratón). */
    private PropiedadesCampo crearElemento(String id, String tipo) {
        EtiquetaCampo label = new EtiquetaCampo("");
        PropiedadesCampo prop = new PropiedadesCampo();
        prop.tipo = tipo;
        prop.label = label;
        label.prop = prop;
        prop.familiaFuente = "Helvetica";
        prop.estiloFuente = "Negrita";
        prop.colorTexto = new Color(27, 58, 107);
        ControladorArrastre cd = new ControladorArrastre(id);
        label.addMouseListener(cd);
        label.addMouseMotionListener(cd);
        label.addMouseWheelListener(cd);
        camposMap.put(id, prop);
        orden.add(id);
        panelDiseno.add(label);
        return prop;
    }

    /** Texto que se ve en la vista previa (ejemplo o contacto real). */
    private void actualizarTextoMuestra(String id) {
        PropiedadesCampo p = camposMap.get(id);
        if (p == null || p.label == null) return;
        String clave = "DATO".equals(p.tipo) ? p.campoDato : "CAMPO".equals(p.tipo) ? id : null;
        String t;
        if ("TEXTO".equals(p.tipo)) t = p.texto;
        else if (clave != null) t = textosVista != null ? textosVista.getOrDefault(clave, "") : MUESTRA.getOrDefault(clave, "");
        else t = "";
        p.label.setText(t);
    }

    private void actualizarTodasLasMuestras() { for (String id : orden) actualizarTextoMuestra(id); panelDiseno.repaint(); }

    /** Vista previa con el último contacto de la actividad (o vuelve al ejemplo). */
    private void cambiarVistaReal() {
        if (textosVista != null) {
            textosVista = null;
            btnVistaReal.setText("Vista previa con un contacto real");
            actualizarTodasLasMuestras();
            return;
        }
        Map<String, String> q = new HashMap<>();
        try (java.sql.Connection c = LibroGuardiaUI.DatabaseManager.conectar();
             java.sql.PreparedStatement ps = c.prepareStatement("SELECT indicativo, fecha, hora, banda, modo, rst_sent, rst_rcvd, qth, nombre, freq_tx FROM qsos "
                     + (numeralConfig > 0 ? "WHERE actividad_numeral = ? " : "") + "ORDER BY id DESC LIMIT 1")) {
            if (numeralConfig > 0) ps.setInt(1, numeralConfig);
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) { JOptionPane.showMessageDialog(this, "Esta actividad todavía no tiene contactos.", "Vista previa", JOptionPane.INFORMATION_MESSAGE); return; }
                q.put("CALL", rs.getString(1));
                String f = rs.getString(2) == null ? "" : rs.getString(2);
                String[] fp = f.split("/");
                q.put("QSO_DATE", fp.length == 3 ? fp[2] + fp[1] + fp[0] : f.replace("-", ""));
                q.put("TIME_ON", rs.getString(3) == null ? "" : rs.getString(3).replace(":", ""));
                q.put("BAND", rs.getString(4)); q.put("MODE", rs.getString(5));
                q.put("RST_SENT", rs.getString(6)); q.put("RST_RCVD", rs.getString(7));
                q.put("QTH", rs.getString(8)); q.put("NAME", rs.getString(9)); q.put("FREQ", rs.getString(10));
            }
        } catch (Exception ex) {
            log("No se ha podido leer el contacto: " + ex.getMessage());
            return;
        }
        q.replaceAll((k, v) -> v == null ? "" : v);
        textosVista = textosDiploma(q);
        btnVistaReal.setText("Volver al ejemplo");
        actualizarTodasLasMuestras();
    }

    /** Doble clic (o lápiz) en un texto propio: se escribe directamente dentro del recuadro. */
    private void editarEnLinea(String id) {
        PropiedadesCampo p = camposMap.get(id);
        if (p == null || !"TEXTO".equals(p.tipo) || editorAbierto != null) return;
        JTextField ed = new JTextField(p.texto);
        ed.setFont(p.label.getFont());
        ed.setHorizontalAlignment(JTextField.CENTER);
        ed.setBorder(BorderFactory.createLineBorder(LibroGuardiaUI.TEMA_AMBAR, 2));
        ed.setBounds(p.label.getBounds());
        panelDiseno.add(ed, 0);
        panelDiseno.revalidate();
        panelDiseno.repaint();
        ed.requestFocusInWindow();
        ed.selectAll();
        boolean[] hecho = {false};
        Runnable terminar = () -> {
            if (hecho[0]) return;
            hecho[0] = true;
            editorAbierto = null;
            p.texto = ed.getText();
            panelDiseno.remove(ed);
            actualizarTextoMuestra(id);
            rellenarLista();
            seleccionarCampo(id);
            panelDiseno.repaint();
        };
        ed.addActionListener(e -> terminar.run());
        ed.addFocusListener(new FocusAdapter() { @Override public void focusLost(FocusEvent e) { terminar.run(); } });
        editorAbierto = () -> { ed.setText(p.texto); terminar.run(); };
        ed.addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) {
                // Escape o Ctrl+Z mientras se escribe: se deja el texto como estaba
                if (e.getKeyCode() != KeyEvent.VK_ESCAPE && !(e.getKeyCode() == KeyEvent.VK_Z && e.isControlDown())) return;
                e.consume();
                if (editorAbierto != null) editorAbierto.run();
            }
        });
    }

    private void aplicarTextoElegido() {
        if (actualizandoUI || idCampoSeleccionado == null) return;
        PropiedadesCampo p = camposMap.get(idCampoSeleccionado);
        if (p == null || !"TEXTO".equals(p.tipo)) return;
        p.texto = txtTextoEl.getText();
        actualizarTextoMuestra(idCampoSeleccionado);
        rellenarLista();
    }

    /** Al frente / al fondo: cambia el orden de dibujo (en la vista previa y en el PDF). */
    private void moverCapa(boolean alFrente) {
        if (idCampoSeleccionado == null) return;
        historial.ya();
        orden.remove(idCampoSeleccionado);
        if (alFrente) orden.add(idCampoSeleccionado); else orden.add(0, idCampoSeleccionado);
        aplicarOrden();
    }

    private void aplicarOrden() {
        int n = orden.size();
        for (int i = 0; i < n; i++) {
            PropiedadesCampo p = camposMap.get(orden.get(i));
            if (p != null && p.label != null && p.label.getParent() == panelDiseno) {
                try { panelDiseno.setComponentZOrder(p.label, Math.max(0, panelDiseno.getComponentCount() - 1 - i)); } catch (Exception ignored) { }
            }
        }
        panelDiseno.repaint();
    }

    /** Borrar: los añadidos se quitan; los datos del contacto solo se ocultan (salen del LOG). */
    private void borrarElegido() {
        String id = idCampoSeleccionado;
        PropiedadesCampo p = id == null ? null : camposMap.get(id);
        if (p == null) return;
        historial.ya();   // 2.48
        if ("CAMPO".equals(p.tipo)) {
            p.visible = false;
            if (p.chkVisible != null) p.chkVisible.setSelected(false);
            p.label.setVisible(false);
        } else {
            panelDiseno.remove(p.label);
            camposMap.remove(id);
            orden.remove(id);
            idCampoSeleccionado = null;
        }
        if (idCampoSeleccionado != null) seleccionarCampo(idCampoSeleccionado);
        else ningunoElegido();
        historial.ya();
    }

    /** Fondo de un solo color (o blanco al quitar la imagen): se guarda como imagen para el PDF. */
    private void ponerFondoDeColor(Color c) {
        historial.ya();
        try {
            int w = panelDiseno.imagenAncho() > 0 ? panelDiseno.imagenAncho() : 2480, h = panelDiseno.imagenAlto() > 0 ? panelDiseno.imagenAlto() : 1754;
            BufferedImage im = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = im.createGraphics();
            g.setColor(c);
            g.fillRect(0, 0, w, h);
            g.dispose();
            File carpeta = new File(System.getProperty("user.home"), "Documents" + File.separator + CarpetaDatos.NOMBRE + File.separator + "diplomas_fondos");
            carpeta.mkdirs();
            File f = new File(carpeta, "fondo_" + String.format("%06X", c.getRGB() & 0xFFFFFF) + "_" + w + "x" + h + ".png");
            ImageIO.write(im, "png", f);
            txtImagen.setText(f.getAbsolutePath());
            panelDiseno.setImagenFondo(im);
            log("Fondo de color puesto.");
        } catch (Exception e) {
            log("No se ha podido poner el color de fondo: " + e.getMessage());
        }
    }

    private static String rgb(Color c) { return String.valueOf(c.getRGB()); }
    private static Color color(String v, Color def) {
        try { return v == null || v.isEmpty() ? def : new Color(Integer.parseInt(v), true); } catch (Exception e) { return def; }
    }
    private static int num(String v, int def) {
        try { return v == null || v.isEmpty() ? def : Integer.parseInt(v.trim()); } catch (Exception e) { return def; }
    }

    /** Todo lo que se ha dejado configurado (plantilla, carpeta, campos, colores...) en un texto para guardarlo. */
    private String exportarConfiguracion() {
        java.util.Properties p = new java.util.Properties();
        p.setProperty("img", txtImagen.getText().trim());
        if (!letrasPdfActual.isEmpty()) p.setProperty("letras", letrasPdfActual);   // 2.37
        p.setProperty("dest", txtDestino.getText().trim());
        p.setProperty("act", txtActivacion.getText().trim());
        p.setProperty("hora", String.valueOf(cbHoraDiploma.getSelectedItem()));
        p.setProperty("colAuto", chkColoresAutomaticos.isSelected() ? "1" : "0");
        for (Map.Entry<String, Color> e : coloresBanda.entrySet()) p.setProperty("colB." + e.getKey(), rgb(e.getValue()));
        for (Map.Entry<String, Color> e : coloresModo.entrySet()) p.setProperty("colM." + e.getKey(), rgb(e.getValue()));
        for (Map.Entry<String, PropiedadesCampo> e : camposMap.entrySet()) {
            String k = "f." + e.getKey() + ".";
            PropiedadesCampo c = e.getValue();
            p.setProperty(k + "vis", c.visible ? "1" : "0");
            p.setProperty(k + "fam", c.familiaFuente);
            p.setProperty(k + "est", c.estiloFuente);
            p.setProperty(k + "tam", String.valueOf(c.tamanoFuente));
            p.setProperty(k + "ct", rgb(c.colorTexto));
            p.setProperty(k + "x", String.valueOf(c.posXOriginal));
            p.setProperty(k + "y", String.valueOf(c.posYOriginal));
            p.setProperty(k + "w", String.valueOf(c.anchoCaja));
            p.setProperty(k + "h", String.valueOf(c.altoCaja));
            p.setProperty(k + "cf", rgb(c.colorFondo));
            p.setProperty(k + "tr", String.valueOf(c.transparenciaFondo));
            p.setProperty(k + "rad", String.valueOf(c.radioEsquinas));
            p.setProperty(k + "tipo", c.tipo);
            p.setProperty(k + "txt", c.texto == null ? "" : c.texto);
            p.setProperty(k + "dat", c.campoDato == null ? "" : c.campoDato);
            p.setProperty(k + "img", c.imagen == null ? "" : c.imagen);
            p.setProperty(k + "som", c.sombra ? "1" : "0");
            p.setProperty(k + "op", String.valueOf(c.opacidad));
        }
        p.setProperty("orden", String.join(",", orden));
        try {
            java.io.StringWriter sw = new java.io.StringWriter();
            p.store(sw, null);
            return java.util.Base64.getEncoder().encodeToString(sw.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return "";
        }
    }

    /** 2.48: las imágenes ya leídas, para que deshacer sea al momento (Java las suelta solo si le falta memoria). */
    private final Map<String, java.lang.ref.SoftReference<BufferedImage>> imagenesLeidas = new HashMap<>();
    private BufferedImage leerImagen(File f) {
        String k = f.getAbsolutePath() + "|" + f.lastModified() + "|" + f.length();
        java.lang.ref.SoftReference<BufferedImage> r = imagenesLeidas.get(k);
        BufferedImage b = r == null ? null : r.get();
        if (b == null) {
            b = ImagenesDiploma.leer(f);
            if (b != null) imagenesLeidas.put(k, new java.lang.ref.SoftReference<>(b));
        }
        return b;
    }

    /** Deja la ventana como estaba configurada (lo contrario de exportarConfiguracion). */
    private void aplicarConfiguracion(String cfg) {
        aplicarConfiguracion(cfg, true);
        if (historial != null) historial.empezar();   // un diseño cargado es un punto de partida: no se «deshace»
    }

    /** alAbrir: un diseño guardado (la plantilla de Bitácora 26 se pone al día). Si no, es un paso de «Deshacer»: se deja tal cual estaba. */
    private void aplicarConfiguracion(String cfg, boolean alAbrir) {
        java.util.Properties p = new java.util.Properties();
        try {
            p.load(new java.io.StringReader(new String(java.util.Base64.getDecoder().decode(cfg), StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return;
        }
        String letrasPdf = p.getProperty("letras", "");   // 2.37: letras del diseño del radioclub
        letrasPdfActual = new File(letrasPdf).isFile() ? letrasPdf : "";
        if (!letrasPdfActual.isEmpty()) LibroGuardiaUI.FuentesSistema.cargarLetrasPdf(new File(letrasPdfActual));
        String act = p.getProperty("act", "");
        if (!act.isEmpty() && !act.equals(txtActivacion.getText())) { txtActivacion.setText(act); txtActivacion.setCaretPosition(0); }
        String dest = p.getProperty("dest", "");
        if (!dest.isEmpty()) txtDestino.setText(dest);
        String hora = p.getProperty("hora", "");
        if (!hora.isEmpty()) cbHoraDiploma.setSelectedItem(hora);
        chkColoresAutomaticos.setSelected("1".equals(p.getProperty("colAuto", "0")));
        for (String k : new ArrayList<>(coloresBanda.keySet())) coloresBanda.put(k, color(p.getProperty("colB." + k), coloresBanda.get(k)));
        for (String k : new ArrayList<>(coloresModo.keySet())) coloresModo.put(k, color(p.getProperty("colM." + k), coloresModo.get(k)));
        // Quitar los añadidos que hubiera y crear los guardados
        for (String id : new ArrayList<>(camposMap.keySet())) {
            PropiedadesCampo c = camposMap.get(id);
            if (!"CAMPO".equals(c.tipo)) { panelDiseno.remove(c.label); camposMap.remove(id); orden.remove(id); }
        }
        for (String key : p.stringPropertyNames()) {
            if (!key.startsWith("f.X") || !key.endsWith(".x")) continue;
            String id = key.substring(2, key.length() - 2);
            if (camposMap.containsKey(id)) continue;
            String tipo = p.getProperty("f." + id + ".tipo", "TEXTO");
            PropiedadesCampo c = crearElemento(id, tipo);
            c.imagen = p.getProperty("f." + id + ".img", "");
            if ("IMAGEN".equals(tipo) && !c.imagen.isEmpty()) c.img = leerImagen(new File(c.imagen));
            try { contadorExtras = Math.max(contadorExtras, Integer.parseInt(id.substring(1))); } catch (Exception ignored) { }
        }
        String ord = p.getProperty("orden", "");
        if (!ord.isEmpty()) {
            java.util.List<String> nuevo = new ArrayList<>();
            for (String id : ord.split(",")) if (camposMap.containsKey(id) && !nuevo.contains(id)) nuevo.add(id);
            for (String id : orden) if (!nuevo.contains(id)) nuevo.add(id);
            orden.clear(); orden.addAll(nuevo);
        }
        for (Map.Entry<String, PropiedadesCampo> e : camposMap.entrySet()) {
            String k = "f." + e.getKey() + ".";
            if (p.getProperty(k + "x") == null) continue;
            PropiedadesCampo cx = e.getValue();
            cx.texto = p.getProperty(k + "txt", cx.texto);
            String dat = p.getProperty(k + "dat", "");
            if (!dat.isEmpty()) cx.campoDato = dat;
            cx.sombra = "1".equals(p.getProperty(k + "som", "0"));
            cx.opacidad = num(p.getProperty(k + "op"), 100);
            PropiedadesCampo c = e.getValue();
            c.visible = !"0".equals(p.getProperty(k + "vis", "1"));
            c.familiaFuente = p.getProperty(k + "fam", c.familiaFuente);
            c.estiloFuente = p.getProperty(k + "est", c.estiloFuente);
            c.tamanoFuente = num(p.getProperty(k + "tam"), c.tamanoFuente);
            c.colorTexto = color(p.getProperty(k + "ct"), c.colorTexto);
            c.posXOriginal = num(p.getProperty(k + "x"), c.posXOriginal);
            c.posYOriginal = num(p.getProperty(k + "y"), c.posYOriginal);
            c.anchoCaja = num(p.getProperty(k + "w"), c.anchoCaja);
            c.altoCaja = num(p.getProperty(k + "h"), c.altoCaja);
            c.colorFondo = color(p.getProperty(k + "cf"), c.colorFondo);
            c.transparenciaFondo = num(p.getProperty(k + "tr"), c.transparenciaFondo);
            c.radioEsquinas = num(p.getProperty(k + "rad"), c.radioEsquinas);
            if (c.chkVisible != null) c.chkVisible.setSelected(c.visible);
            if (c.label != null) c.label.setVisible(c.visible);
        }
        String img = p.getProperty("img", "");
        // Si es la plantilla de Bitácora 26, se pone al día (la nueva trae FRECUENCIA) y se coloca la frecuencia en su hueco
        boolean deBitacora = alAbrir && new File(img).getName().equals("plantilla_diploma_bitacora26.jpg");
        if (deBitacora) plantillaBitacoraAlDia();
        if (!img.isEmpty() && new File(img).isFile()) {
            try {
                BufferedImage bi = leerImagen(new File(img));
                if (bi != null) {
                    txtImagen.setText(img);   // así no se pone encima la plantilla de ejemplo
                    panelDiseno.setImagenFondo(bi);
                    if (deBitacora && bi.getWidth() == 2480 && bi.getHeight() == 1754) ponerFrecuenciaEnPlantillaBitacora();
                }
            } catch (Exception ignored) { }
        }
        actualizarTodasLasMuestras();
        recalcularTodasLasEtiquetas();
        aplicarOrden();
        rellenarLista();
        if (idCampoSeleccionado != null && camposMap.containsKey(idCampoSeleccionado)) seleccionarCampo(idCampoSeleccionado);
    }

    /** Botón Aceptar: guarda el diploma de la actividad y pregunta cómo se quieren crear los diplomas. */
    private void aceptarConfiguracion() {
        if (numeralConfig <= 0) {
            JOptionPane.showMessageDialog(this, "Abre esta ventana desde una actividad (botón Configurar Diploma) para poder guardarla.",
                    "Configurar Diploma", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (txtImagen.getText().trim().isEmpty() || txtDestino.getText().trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Elige la plantilla y la carpeta donde se guardarán los diplomas.", "Atención", JOptionPane.WARNING_MESSAGE);
            return;
        }
        LibroGuardiaUI.ConfigApp.put("DIPLOMA_CFG_" + numeralConfig, exportarConfiguracion());
        // Actividad del radioclub con FTP o Drive configurado: el diseño se sube también al radioclub
        if (subcarpetaRadioclub(numeralConfig) != null) subirConfiguracionRadioclub(true);
        Object[] opciones = {"Automáticamente al añadir cada contacto", "Todos a la vez (Generar Diplomas PDF)"};
        String actual = LibroGuardiaUI.ConfigApp.get("DIPLOMA_MODO_" + numeralConfig, "");
        int r = JOptionPane.showOptionDialog(this,
                "El diploma de esta actividad ha quedado configurado.\n\n"
                        + "¿Cómo quieres crear los diplomas?\n\n"
                        + "• Automáticamente: al guardar un contacto en esta actividad se crea su diploma en PDF\n"
                        + "   (uno por indicativo: si ya tiene diploma, no se repite).\n"
                        + "• Todos a la vez: cuando quieras, con el botón \"Generar Diplomas PDF\" de esta ventana.",
                "Configurar Diploma", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, opciones,
                "AUTO".equals(actual) ? opciones[0] : opciones[1]);
        if (r < 0) return;   // cerrada sin elegir: la configuración sí queda guardada
        boolean auto = r == 0;
        LibroGuardiaUI.ConfigApp.put("DIPLOMA_MODO_" + numeralConfig, auto ? "AUTO" : "LOTE");
        if (auto) {
            int g = JOptionPane.showConfirmDialog(this, "A partir de ahora el diploma se creará al añadir cada contacto.\n\n"
                            + "¿Quieres crear también ahora los diplomas de los contactos que ya tiene la actividad?",
                    "Configurar Diploma", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (g == JOptionPane.YES_OPTION) { procesarDiplomas(); return; }
        } else {
            JOptionPane.showMessageDialog(this, "Configuración guardada. Cuando quieras crear los diplomas, abre Configurar Diploma\n"
                    + "y pulsa \"Generar Diplomas PDF\".", "Configurar Diploma", JOptionPane.INFORMATION_MESSAGE);
        }
        dispose();
    }

    /**
     * Crea el diploma de un contacto recién añadido, con la configuración guardada de la actividad (sin abrir ventanas).
     * Uno por indicativo: si ya existe el PDF de ese indicativo, no se hace otra vez.
     */
    public static void generarAutomatico(int numeral, String actividadVisible, Map<String, String> qso, java.util.function.Consumer<String> aviso) {
        generarAutomatico(numeral, actividadVisible, qso, aviso, false);
    }

    /**
     * Crea el diploma de un contacto. Con rehacer = true se vuelve a crear aunque el PDF ya exista
     * (se usa al corregir un contacto y con la opción «Rehacer diploma» del botón derecho).
     */
    public static void generarAutomatico(int numeral, String actividadVisible, Map<String, String> qso,
                                         java.util.function.Consumer<String> aviso, boolean rehacer) {
        String cfg = LibroGuardiaUI.ConfigApp.get("DIPLOMA_CFG_" + numeral, "");
        if (cfg.isEmpty() || qso.getOrDefault("CALL", "").isEmpty()) return;
        SwingUtilities.invokeLater(() -> {
            GeneradorDiplomaUI g;
            try {
                g = new GeneradorDiplomaUI(actividadVisible, null);
                g.numeralConfig = numeral;
                g.aplicarConfiguracion(cfg);
            } catch (Exception ex) {
                aviso.accept("No se pudo preparar el diploma: " + ex.getMessage());
                return;
            }
            final GeneradorDiplomaUI gen = g;
            String activacion = gen.txtActivacion.getText().trim();
            String rutaImagen = gen.txtImagen.getText().trim();
            String destino = gen.txtDestino.getText().trim();
            String call = qso.get("CALL");
            Thread t = new Thread(() -> {
                try {
                    if (rutaImagen.isEmpty() || !new File(rutaImagen).isFile() || destino.isEmpty()) {
                        aviso.accept("Diploma de " + call + " no creado: falta la plantilla o la carpeta (Configurar Diploma).");
                        return;
                    }
                    new File(destino).mkdirs();
                    String actL = activacion.replaceAll("[\\\\/:*?\"<>|]", "_");
                    String callL = call.replaceAll("[\\\\/:*?\"<>|]", "_");
                    File pdf = new File(destino, !actL.isEmpty() ? callL + " - " + actL + ".pdf" : callL + ".pdf");
                    if (pdf.exists() && !rehacer) return;   // ese indicativo ya tiene su diploma
                    String problema = gen.comprobarTipografias(java.util.List.of(qso));
                    if (problema != null) {
                        aviso.accept("Diploma de " + call + " no creado: " + problema.replace("\n", " "));
                        return;
                    }
                    gen.generarPdfDiploma(qso, activacion, rutaImagen, destino);
                    aviso.accept("Diploma de " + call + " creado en " + destino);
                } catch (Exception ex) {
                    aviso.accept("No se pudo crear el diploma de " + call + ": " + ex.getMessage());
                } finally {
                    SwingUtilities.invokeLater(gen::dispose);
                }
            }, "DiplomaAutomatico");
            t.setDaemon(true);
            t.start();
        });
    }

    /**
     * Botón derecho en el log de una actividad → "Descargar el diploma de …": se crea el diploma de ese contacto
     * con la configuración guardada de la actividad (en una carpeta aparte, sin tocar los de siempre) y se guarda donde se elija.
     */
    public static void descargar(Component padre, int numeral, String actividadVisible, Map<String, String> qso) {
        String cfg = LibroGuardiaUI.ConfigApp.get("DIPLOMA_CFG_" + numeral, "");
        String call = qso.getOrDefault("CALL", "");
        if (cfg.isEmpty()) {
            JOptionPane.showMessageDialog(padre, "Esta actividad todavía no tiene diploma.\nPrepáralo antes en «Configurar Diploma».",
                    "Descargar diploma", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        GeneradorDiplomaUI gen;
        try {
            gen = new GeneradorDiplomaUI(actividadVisible, null);
            gen.numeralConfig = numeral;
            gen.aplicarConfiguracion(cfg);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(padre, "No se ha podido preparar el diploma: " + ex.getMessage(), "Descargar diploma", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String activacion = gen.txtActivacion.getText().trim(), rutaImagen = gen.txtImagen.getText().trim();
        if (rutaImagen.isEmpty() || !new File(rutaImagen).isFile()) {
            gen.dispose();
            JOptionPane.showMessageDialog(padre, "Falta la plantilla del diploma (Configurar Diploma).", "Descargar diploma", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String problema = gen.comprobarTipografias(java.util.List.of(qso));
        if (problema != null) {
            gen.dispose();
            JOptionPane.showMessageDialog(padre, problema, "Descargar diploma", JOptionPane.WARNING_MESSAGE);
            return;
        }
        File tmp;
        File pdf;
        try {
            tmp = java.nio.file.Files.createTempDirectory("diploma").toFile();
            gen.enviarPorBitacora = false;
            gen.generarPdfDiploma(qso, activacion, rutaImagen, tmp.getAbsolutePath());
            File[] fs = tmp.listFiles((d, n) -> n.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf"));
            if (fs == null || fs.length == 0) throw new IOException("no se ha creado el PDF");
            pdf = fs[0];
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(padre, "No se ha podido crear el diploma de " + call + ": " + ex.getMessage(), "Descargar diploma", JOptionPane.WARNING_MESSAGE);
            return;
        } finally {
            gen.dispose();
        }
        File carpeta = new File(System.getProperty("user.home"), "Documents");
        JFileChooser fc = new JFileChooser(carpeta);
        fc.setDialogTitle("Guardar el diploma de " + call);
        fc.setSelectedFile(new File(carpeta, pdf.getName()));
        if (fc.showSaveDialog(padre) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        if (!f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) f = new File(f.getParentFile(), f.getName() + ".pdf");
        try {
            java.nio.file.Files.copy(pdf.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            pdf.delete();
            tmp.delete();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(padre, "No se ha podido guardar: " + ex.getMessage(), "Descargar diploma", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (JOptionPane.showConfirmDialog(padre, "Diploma guardado en:\n" + f.getAbsolutePath() + "\n\n¿Quieres abrir la carpeta?", "Descargar diploma",
                JOptionPane.YES_NO_OPTION, JOptionPane.INFORMATION_MESSAGE) == JOptionPane.YES_OPTION) {
            try { Desktop.getDesktop().open(f.getParentFile()); } catch (Exception ignored) { }
        }
    }

    private void mostrarDialogoColores() {
        JDialog dialog = new JDialog(this, "Configurar colores de Banda y Modo", true);
        dialog.setSize(480, 520);
        dialog.setLocationRelativeTo(this);
        dialog.setLayout(new BorderLayout(10, 10));

        JTabbedPane tabs = new JTabbedPane();
        LibroGuardiaUI.estiloPestanas(tabs);

        JPanel panelBandas = new JPanel(new GridBagLayout());
        panelBandas.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 8, 4, 8);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        Map<String, JButton> botonesBanda = new LinkedHashMap<>();
        int row = 0;
        for (Map.Entry<String, Color> entry : coloresBanda.entrySet()) {
            String clave = entry.getKey();
            Color color = entry.getValue();
            gbc.gridx = 0;
            gbc.gridy = row;
            gbc.weightx = 0.4;
            panelBandas.add(new JLabel(clave), gbc);

            JButton btn = new JButton("  ");
            btn.setBackground(color);
            btn.setOpaque(true);
            btn.setBorderPainted(false);
            btn.setPreferredSize(new Dimension(80, 26));
            btn.addActionListener(e -> {
                Color nuevo = LibroGuardiaUI.elegirColor(dialog, "Color para " + clave, btn.getBackground());
                if (nuevo != null) btn.setBackground(nuevo);
            });
            botonesBanda.put(clave, btn);
            gbc.gridx = 1;
            gbc.weightx = 0.6;
            panelBandas.add(btn, gbc);
            row++;
        }

        JPanel panelModos = new JPanel(new GridBagLayout());
        panelModos.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 8, 4, 8);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        Map<String, JButton> botonesModo = new LinkedHashMap<>();
        row = 0;
        for (Map.Entry<String, Color> entry : coloresModo.entrySet()) {
            String clave = entry.getKey();
            Color color = entry.getValue();
            gbc.gridx = 0;
            gbc.gridy = row;
            gbc.weightx = 0.4;
            panelModos.add(new JLabel(clave), gbc);

            JButton btn = new JButton("  ");
            btn.setBackground(color);
            btn.setOpaque(true);
            btn.setBorderPainted(false);
            btn.setPreferredSize(new Dimension(80, 26));
            btn.addActionListener(e -> {
                Color nuevo = LibroGuardiaUI.elegirColor(dialog, "Color para " + clave, btn.getBackground());
                if (nuevo != null) btn.setBackground(nuevo);
            });
            botonesModo.put(clave, btn);
            gbc.gridx = 1;
            gbc.weightx = 0.6;
            panelModos.add(btn, gbc);
            row++;
        }

        tabs.addTab("Bandas", panelBandas);
        tabs.addTab("Modos", panelModos);
        dialog.add(tabs, BorderLayout.CENTER);

        JPanel panelBotones = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton btnAceptar = new JButton("Aceptar");
        JButton btnCancelar = new JButton("Cancelar");
        JButton btnRestablecer = new JButton("Restablecer valores por defecto");

        btnAceptar.addActionListener(e -> {
            for (Map.Entry<String, JButton> entry : botonesBanda.entrySet()) {
                coloresBanda.put(entry.getKey(), entry.getValue().getBackground());
            }
            for (Map.Entry<String, JButton> entry : botonesModo.entrySet()) {
                coloresModo.put(entry.getKey(), entry.getValue().getBackground());
            }
            dialog.dispose();
            log("Colores de Banda y Modo actualizados.");
        });

        btnCancelar.addActionListener(e -> dialog.dispose());
        panelBotones.add(btnRestablecer);
        panelBotones.add(btnCancelar);
        panelBotones.add(btnAceptar);
        dialog.add(panelBotones, BorderLayout.SOUTH);
        dialog.setVisible(true);
    }

    private void crearCampoConVisibilidad(JPanel panelVisibilidad, String id, String etiquetaCheck, String textoMuestra,
                                          int x, int y, String estilo, int tamano, Color color, int columnaGrid, int filaGrid) {
        EtiquetaCampo label = new EtiquetaCampo(textoMuestra);

        PropiedadesCampo prop = new PropiedadesCampo();
        label.prop = prop;
        prop.label = label;
        prop.familiaFuente = "Helvetica";
        prop.estiloFuente = estilo;
        prop.tamanoFuente = tamano;
        prop.colorTexto = color;
        prop.posXOriginal = x;
        prop.posYOriginal = y;
        prop.visible = true;

        switch (id) {
            case "CALL" -> { prop.anchoCaja = 260; prop.altoCaja = 50; }
            case "QRA" -> { prop.anchoCaja = 260; prop.altoCaja = 40; }
            case "DATE" -> { prop.anchoCaja = 180; prop.altoCaja = 40; }
            case "TIME" -> { prop.anchoCaja = 180; prop.altoCaja = 40; }
            case "BAND" -> { prop.anchoCaja = 120; prop.altoCaja = 40; }
            case "MODE" -> { prop.anchoCaja = 120; prop.altoCaja = 40; }
            case "QTH" -> { prop.anchoCaja = 260; prop.altoCaja = 40; }
            case "RST_SENT" -> { prop.anchoCaja = 100; prop.altoCaja = 40; }
            case "RST_RCVD" -> { prop.anchoCaja = 100; prop.altoCaja = 40; }
            case "FREQ" -> { prop.anchoCaja = 160; prop.altoCaja = 40; }
            default -> { prop.anchoCaja = 200; prop.altoCaja = 40; }
        }

        ControladorArrastre cd = new ControladorArrastre(id);
        label.addMouseListener(cd);
        label.addMouseMotionListener(cd);
        label.addMouseWheelListener(cd);

        camposMap.put(id, prop);
        orden.add(id);
        panelDiseno.add(label);

        // Casilla = se ve o no en el diploma.  Nombre = pinchar para seleccionar el campo en la vista previa
        JCheckBox chk = new JCheckBox("", true);
        chk.setFocusPainted(false);
        chk.setToolTipText("Mostrar u ocultar " + etiquetaCheck + " en el diploma");
        prop.chkVisible = chk;
        JLabel nombre = new JLabel(etiquetaCheck);
        nombre.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        nombre.setToolTipText("Pincha para seleccionar " + etiquetaCheck + " en la vista previa");
        nombresCampo.put(id, nombre);
        nombre.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { seleccionarCampo(id); }
        });

        chk.addActionListener(e -> {
            prop.visible = chk.isSelected();
            label.setVisible(prop.visible);
            seleccionarCampo(id);
            panelDiseno.repaint();
        });

        JPanel fila = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        fila.setOpaque(false);
        fila.add(chk);
        fila.add(nombre);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = columnaGrid;
        gbc.gridy = filaGrid;
        gbc.anchor = GridBagConstraints.WEST;
        gbc.insets = new Insets(3, 8, 3, 8);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        panelVisibilidad.add(fila, gbc);
    }

    private void seleccionarCampo(String id) {
        this.idCampoSeleccionado = id;
        PropiedadesCampo prop = camposMap.get(id);
        if (prop == null) return;

        actualizandoUI = true;
        boolean esImagen = "IMAGEN".equals(prop.tipo), esRecuadro = "RECUADRO".equals(prop.tipo), conTexto = !esImagen && !esRecuadro;
        lblCampoSeleccionado.setText(nombreElemento(id));
        lblCampoSeleccionado.setVisible(true);
        if (filaTextoEl != null) {
            filaTextoEl.setVisible("TEXTO".equals(prop.tipo));
            filaLetra.setVisible(conTexto);
            filaEstilo.setVisible(conTexto);
            filaFondoEl.setVisible(!esImagen);
            filaSombraImg.setVisible(!conTexto);
            btnBorrarEl.setText("CAMPO".equals(prop.tipo) ? "Ocultar" : "Borrar");
        }
        txtTextoEl.setText(prop.texto);
        chkSombra.setSelected(prop.sombra);
        chkSombraImg.setSelected(prop.sombra);
        spinOpacidad.setValue(prop.opacidad);
        if (prop.familiaFuente != null && ((DefaultComboBoxModel<String>) cbFuente.getModel()).getIndexOf(prop.familiaFuente) < 0
                && LibroGuardiaUI.FuentesSistema.fuenteAwt(prop.familiaFuente, "Normal") != null) cbFuente.addItem(prop.familiaFuente);   // 2.37
        cbFuente.setSelectedItem(prop.familiaFuente);
        rellenarEstilos(prop.familiaFuente, prop.estiloFuente);
        if (!prop.estiloFuente.equals(cbEstilo.getSelectedItem())) prop.estiloFuente = (String) cbEstilo.getSelectedItem();
        spinTamano.setValue(prop.tamanoFuente);
        btnColorTexto.setBackground(prop.colorTexto);
        btnColorTexto.setForeground(obtenerColorTextoContraste(prop.colorTexto));
        btnColorFondo.setBackground(prop.colorFondo);
        btnColorFondo.setForeground(obtenerColorTextoContraste(prop.colorFondo));
        spinTransparencia.setValue(prop.transparenciaFondo);
        spinRadio.setValue(prop.radioEsquinas);
        spinPosX.setValue(prop.posXOriginal);
        spinPosY.setValue(prop.posYOriginal);
        if (spinAnchoCaja != null) spinAnchoCaja.setValue(prop.anchoCaja);
        if (spinAltoCaja != null) spinAltoCaja.setValue(prop.altoCaja);
        actualizandoUI = false;

        panelDiseno.repaint();
        for (Map.Entry<String, PropiedadesCampo> entry : camposMap.entrySet()) {
            boolean esSeleccionado = entry.getKey().equals(id);
            if (esSeleccionado) {
                entry.getValue().label.setBorder(new BordeConNodos());
            } else {
                entry.getValue().label.setBorder(BorderFactory.createEmptyBorder());
            }
            JLabel n = nombresCampo.get(entry.getKey());
            if (n != null) {
                n.setForeground(esSeleccionado ? LibroGuardiaUI.TEMA_AMBAR : UIManager.getColor("CheckBox.foreground"));
                n.setFont(n.getFont().deriveFont(esSeleccionado ? Font.BOLD : Font.PLAIN));
            }
        }
        if (filaTextoEl != null) rellenarLista();
    }

    private void seleccionarColorTextoLista() { rellenarLista(); }

    private void seleccionarColorTexto() {
        if (idCampoSeleccionado == null) return;
        PropiedadesCampo prop = camposMap.get(idCampoSeleccionado);
        if (prop == null) return;

        Color nuevoColor = LibroGuardiaUI.elegirColor(this, "Selecciona el Color del Texto", prop.colorTexto);
        if (nuevoColor != null) {
            prop.colorTexto = nuevoColor;
            btnColorTexto.setBackground(nuevoColor);
            btnColorTexto.setForeground(obtenerColorTextoContraste(nuevoColor));
            aplicarCambiosDesdeUI();
        }
    }

    /** En "Modo" solo salen los estilos que tiene la tipografía (las tres de siempre los tienen todos). */
    private void rellenarEstilos(String familia, String preferido) {
        String[] todos = {"Normal", "Negrita", "Cursiva", "Negrita-Cursiva"};
        java.util.List<String> hay = new ArrayList<>();
        for (String e : todos) {
            boolean estandar = familia == null || familia.equals("Helvetica") || familia.equals("Times-Roman") || familia.equals("Courier");
            if (estandar || LibroGuardiaUI.FuentesSistema.fuenteAwt(familia, "Normal") == null || LibroGuardiaUI.FuentesSistema.archivo(familia, e, false) != null
                    || LibroGuardiaUI.FuentesSistema.bytesRC(familia, e, false) != null) hay.add(e);
        }
        if (hay.isEmpty()) hay.add("Normal");
        boolean antes = actualizandoUI;
        actualizandoUI = true;
        cbEstilo.setModel(new DefaultComboBoxModel<>(hay.toArray(new String[0])));
        cbEstilo.setSelectedItem(hay.contains(preferido) ? preferido : hay.get(0));
        cbEstilo.setToolTipText(hay.size() < 4 ? "La tipografía «" + familia + "» solo tiene: " + String.join(", ", hay) : null);
        actualizandoUI = antes;
    }

    private void seleccionarColorFondo() {
        if (idCampoSeleccionado == null) return;
        PropiedadesCampo prop = camposMap.get(idCampoSeleccionado);
        if (prop == null) return;
        Color nuevoColor = LibroGuardiaUI.elegirColor(this, "Selecciona el Color del Fondo", prop.colorFondo);
        if (nuevoColor != null) {
            prop.colorFondo = nuevoColor;
            btnColorFondo.setBackground(nuevoColor);
            btnColorFondo.setForeground(obtenerColorTextoContraste(nuevoColor));
            // Si el fondo estaba invisible, se pone medio transparente para que se vea el cambio
            if (prop.transparenciaFondo >= 100) spinTransparencia.setValue(30);
            aplicarCambiosDesdeUI();
        }
    }

    private Color obtenerColorTextoContraste(Color bg) {
        double brillo = (bg.getRed() * 0.299 + bg.getGreen() * 0.587 + bg.getBlue() * 0.114);
        return brillo > 128 ? Color.BLACK : Color.WHITE;
    }

    private void aplicarCambiosDesdeUI() {
        if (actualizandoUI || idCampoSeleccionado == null) return;
        PropiedadesCampo prop = camposMap.get(idCampoSeleccionado);
        if (prop == null) return;

        prop.familiaFuente = (String) cbFuente.getSelectedItem();
        prop.estiloFuente = (String) cbEstilo.getSelectedItem();
        prop.tamanoFuente = (Integer) spinTamano.getValue();
        prop.posXOriginal = (Integer) spinPosX.getValue();
        prop.posYOriginal = (Integer) spinPosY.getValue();
        if (spinAnchoCaja != null) prop.anchoCaja = (Integer) spinAnchoCaja.getValue();
        if (spinAltoCaja != null) prop.altoCaja = (Integer) spinAltoCaja.getValue();
        prop.transparenciaFondo = (Integer) spinTransparencia.getValue();
        prop.radioEsquinas = (Integer) spinRadio.getValue();
        prop.sombra = chkSombra.isSelected();
        prop.opacidad = (Integer) spinOpacidad.getValue();

        actualizarEstiloVisualEtiqueta(prop);
        recalcularPosicionEtiquetaVisual(prop);
    }

    private void recalcularPosicionEtiquetaVisual(PropiedadesCampo prop) {
        double escala = panelDiseno.getEscala();
        int imgX = panelDiseno.getImgX();
        int imgY = panelDiseno.getImgY();

        actualizarEstiloVisualEtiqueta(prop);

        int posX = imgX + (int) Math.round(prop.posXOriginal * escala);
        int posY = imgY + (int) Math.round(prop.posYOriginal * escala);
        int ancho = (int) Math.round(prop.anchoCaja * escala);
        int alto = (int) Math.round(prop.altoCaja * escala);

        prop.label.setHorizontalAlignment(SwingConstants.CENTER);
        prop.label.setVerticalAlignment(SwingConstants.CENTER);
        prop.label.setBounds(posX, posY, ancho, alto);

        panelDiseno.repaint();
    }

    public void recalcularTodasLasEtiquetas() {
        for (PropiedadesCampo prop : camposMap.values()) {
            recalcularPosicionEtiquetaVisual(prop);
        }
    }

    private void actualizarEstiloVisualEtiqueta(PropiedadesCampo prop) {
        int fontStyle = Font.PLAIN;
        if ("Negrita".equals(prop.estiloFuente)) fontStyle = Font.BOLD;
        else if ("Cursiva".equals(prop.estiloFuente)) fontStyle = Font.ITALIC;
        else if ("Negrita-Cursiva".equals(prop.estiloFuente)) fontStyle = Font.BOLD | Font.ITALIC;

        String fontName = switch (prop.familiaFuente) {
            case "Times-Roman" -> "Serif";
            case "Courier" -> "Monospaced";
            default -> "SansSerif";
        };

        double escala = panelDiseno.getEscala();
        int tamanoEscalado = Math.max(8, (int) Math.round(prop.tamanoFuente * escala));

        Font delSistema = LibroGuardiaUI.FuentesSistema.fuenteAwt(prop.familiaFuente, prop.estiloFuente);
        if (delSistema != null) {
            // Fuente instalada en el ordenador: si no tiene ese estilo, Java la imita (en el PDF se usa la normal)
            boolean tieneEstilo = LibroGuardiaUI.FuentesSistema.archivo(prop.familiaFuente, prop.estiloFuente, false) != null
                    || LibroGuardiaUI.FuentesSistema.bytesRC(prop.familiaFuente, prop.estiloFuente, false) != null;
            prop.label.setFont(delSistema.deriveFont(tieneEstilo ? Font.PLAIN : fontStyle, (float) tamanoEscalado));
        } else {
            prop.label.setFont(new Font(fontName, fontStyle, tamanoEscalado));
        }
        prop.label.setForeground(prop.colorTexto);
        prop.label.setHorizontalAlignment(SwingConstants.CENTER);
        prop.label.setVerticalAlignment(SwingConstants.CENTER);
    }

    private Color obtenerColorBanda(String band) {
        if (band == null || !chkColoresAutomaticos.isSelected()) return null;
        String b = band.trim().toUpperCase().replace(" ", "");
        if (b.equals("160") || b.equals("160M")) return coloresBanda.getOrDefault("160M", Color.DARK_GRAY);
        if (b.equals("80") || b.equals("80M")) return coloresBanda.getOrDefault("80M", Color.DARK_GRAY);
        if (b.equals("40") || b.equals("40M")) return coloresBanda.getOrDefault("40M", Color.DARK_GRAY);
        if (b.equals("20") || b.equals("20M")) return coloresBanda.getOrDefault("20M", Color.DARK_GRAY);
        if (b.equals("15") || b.equals("15M")) return coloresBanda.getOrDefault("15M", Color.DARK_GRAY);
        if (b.equals("10") || b.equals("10M")) return coloresBanda.getOrDefault("10M", Color.DARK_GRAY);
        if (b.equals("6") || b.equals("6M")) return coloresBanda.getOrDefault("6M", Color.DARK_GRAY);
        if (b.equals("2") || b.equals("2M")) return coloresBanda.getOrDefault("2M", Color.DARK_GRAY);
        if (b.contains("70")) return coloresBanda.getOrDefault("70CM", Color.DARK_GRAY);
        return Color.DARK_GRAY;
    }

    private Color obtenerColorModo(String mode) {
        if (mode == null || !chkColoresAutomaticos.isSelected()) return null;
        String m = mode.trim().toUpperCase();
        if (m.equals("SSB") || m.equals("USB") || m.equals("LSB"))
            return coloresModo.getOrDefault("SSB", Color.DARK_GRAY);
        if (m.equals("FM")) return coloresModo.getOrDefault("FM", Color.DARK_GRAY);
        if (m.equals("AM")) return coloresModo.getOrDefault("AM", Color.DARK_GRAY);
        if (m.equals("CW")) return coloresModo.getOrDefault("CW", Color.DARK_GRAY);
        return Color.DARK_GRAY;
    }

    /**
     * Plantilla de diploma que trae el programa (recurso plantilla_diploma.jpg). Se copia a Documentos\\Libro de Guardia
     * para poder generar los PDF con ella, se pone de fondo y se colocan los campos en su sitio. Solo si no hay otra elegida.
     */
    /** Busca las fuentes del ordenador (en segundo plano) y las añade al desplegable "Tipografía". */
    private void cargarFuentesDelSistemaEnSegundoPlano() {
        Thread t = new Thread(() -> {
            java.util.List<String> familias = LibroGuardiaUI.FuentesSistema.familias();
            SwingUtilities.invokeLater(() -> {
                boolean antes = actualizandoUI;
                actualizandoUI = true;
                Object sel = cbFuente.getSelectedItem();
                for (String fam : familias) if (((DefaultComboBoxModel<String>) cbFuente.getModel()).getIndexOf(fam) < 0) cbFuente.addItem(fam);
                cbFuente.setSelectedItem(sel);
                actualizandoUI = antes;
                if (!familias.isEmpty()) log("Tipografías: " + familias.size() + " fuentes del ordenador disponibles.");
            });
        }, "FuentesSistema");
        t.setDaemon(true);
        t.start();
        cbFuente.setMaximumRowCount(20);
        cbFuente.setPrototypeDisplayValue("Times-Roman Bold XX");   // nombres largos no ensanchan el panel
        cbFuente.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (index >= 0 && value != null) {   // en la lista, cada fuente se ve con su propia letra
                    Font f = LibroGuardiaUI.FuentesSistema.fuenteAwt(value.toString(), "Normal");
                    if (f != null) l.setFont(f.deriveFont(Font.PLAIN, 15f));
                }
                return l;
            }
        });
    }

    /** La plantilla de Bitácora 26 en Mis documentos, siempre la última versión (la nueva trae el hueco de FRECUENCIA). */
    private static File plantillaBitacoraAlDia() {
        try {
            File destino = new File(new File(LibroGuardiaUI.DatabaseManager.obtenerRutaActiva()).getParentFile(), "plantilla_diploma_bitacora26.jpg");
            byte[] buena;
            try (java.io.InputStream is = LibroGuardiaUI.class.getResourceAsStream("/plantilla_diploma.jpg")) {
                if (is == null) return destino.isFile() ? destino : null;
                buena = is.readAllBytes();
            }
            if (!destino.isFile() || destino.length() != buena.length) java.nio.file.Files.write(destino.toPath(), buena);
            return destino;
        } catch (Exception e) {
            return null;
        }
    }

    /** Diplomas ya configurados con la plantilla de Bitácora 26: el QTH pasa a la derecha y la frecuencia ocupa su hueco. */
    private void ponerFrecuenciaEnPlantillaBitacora() {
        PropiedadesCampo q = camposMap.get("QTH"), f = camposMap.get("FREQ");
        if (q == null || f == null) return;
        if (q.posXOriginal == 700 && q.posYOriginal == 1222 && q.anchoCaja == 1080) {   // el QTH estaba en su sitio de antes
            q.posXOriginal = 1240; q.anchoCaja = 640;
        }
        if (f.posYOriginal < 300) {   // la frecuencia seguía arriba, donde salía al principio
            f.posXOriginal = 660; f.posYOriginal = 1222; f.anchoCaja = 480; f.altoCaja = 62; f.tamanoFuente = 46;
            f.colorTexto = new Color(0, 51, 102);
            f.visible = true;
            if (f.chkVisible != null) f.chkVisible.setSelected(true);
            if (f.label != null) f.label.setVisible(true);
        }
    }

    private void cargarPlantillaPorDefecto() {
        if (!txtImagen.getText().trim().isEmpty()) return;
        try {
            File destino = plantillaBitacoraAlDia();
            if (destino == null) return;
            BufferedImage img = ImageIO.read(destino);
            if (img == null) return;
            txtImagen.setText(destino.getAbsolutePath());
            // Campos colocados sobre las líneas de la plantilla (en píxeles de la imagen: 2480 × 1754)
            Color azul = new Color(0, 51, 102);
            Object[][] sitio = {
                    {"CALL", 120, 740, 750, 1000, 150}, {"QRA", 60, 820, 915, 840, 80},
                    {"DATE", 46, 320, 1062, 270, 62}, {"TIME", 46, 680, 1062, 270, 62}, {"BAND", 46, 1000, 1062, 270, 62},
                    {"MODE", 46, 1260, 1062, 250, 62}, {"RST_SENT", 46, 1490, 1062, 270, 62}, {"RST_RCVD", 46, 1780, 1062, 270, 62},
                    {"FREQ", 46, 660, 1222, 480, 62}, {"QTH", 46, 1240, 1222, 640, 62}};
            if (img.getWidth() == 2480 && img.getHeight() == 1754) {
                for (Object[] c : sitio) {
                    PropiedadesCampo p = camposMap.get((String) c[0]);
                    if (p == null) continue;
                    if ("FREQ".equals(c[0])) {   // la plantilla ya tiene su hueco: se enseña
                        p.visible = true;
                        if (p.chkVisible != null) p.chkVisible.setSelected(true);
                        if (p.label != null) p.label.setVisible(true);
                    }
                    p.tamanoFuente = (Integer) c[1];
                    p.posXOriginal = (Integer) c[2];
                    p.posYOriginal = (Integer) c[3];
                    p.anchoCaja = (Integer) c[4];
                    p.altoCaja = (Integer) c[5];
                    p.colorTexto = azul;
                }
            }
            panelDiseno.setImagenFondo(img);
            if (idCampoSeleccionado != null) seleccionarCampo(idCampoSeleccionado);   // que se vean los valores nuevos
            log("Plantilla de Bitácora 26 cargada. Puedes elegir otra con \"Examinar...\".");
        } catch (Exception e) {
            System.err.println("No se pudo cargar la plantilla de diploma por defecto: " + e.getMessage());
        }
    }

    private void cargarImagenSeleccionada() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new FileNameExtensionFilter("Imágenes (PNG, JPG, TIFF, SVG, GIF, BMP)", ImagenesDiploma.EXTENSIONES));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;

        String ruta = chooser.getSelectedFile().getAbsolutePath();

        BufferedImage img;
        try {
            img = ImagenesDiploma.leer(new File(ruta));
            if (img == null && !new File(ruta).isFile()) throw new IOException("no se encuentra el archivo");
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this,
                    "No se pudo leer la imagen:\n" + e.getMessage(),
                    "Error de imagen", JOptionPane.ERROR_MESSAGE);
            return;
        }

        if (img == null) {
            JOptionPane.showMessageDialog(this,
                    "El archivo seleccionado no es una imagen válida.",
                    "Error de imagen", JOptionPane.ERROR_MESSAGE);
            return;
        }

        int anchoPx = img.getWidth();
        int altoPx = img.getHeight();
        boolean horizontal = anchoPx >= altoPx;

        final double MM_LARGO = 297.0;

        double anchoMm, altoMm;
        if (horizontal) {
            anchoMm = MM_LARGO;
            altoMm = (double) altoPx * MM_LARGO / anchoPx;
        } else {
            altoMm = MM_LARGO;
            anchoMm = (double) anchoPx * MM_LARGO / altoPx;
        }

        double ladoLargoPx = horizontal ? anchoPx : altoPx;
        double pppEstimados = ladoLargoPx / (MM_LARGO / 25.4);

        String orientacion = horizontal ? "HORIZONTAL (A4 apaisado)" : "VERTICAL (A4 vertical)";
        String mensaje = String.format(java.util.Locale.US,
                "<html><b>Plantilla seleccionada:</b><br><br>" +
                        "• Píxeles: <b>%d × %d px</b><br>" +
                        "• Orientación: <b>%s</b><br>" +
                        "• Tamaño impreso: <b>%.1f × %.1f mm</b><br>" +
                        "• Resolución estimada: <b>%.0f ppp</b><br><br>" +
                        "<i>La imagen se ajustará al lado largo de un A4 (297 mm).<br>" +
                        "Si los ppp son muy bajos, podría verse borrosa al imprimir.</i><br><br>" +
                        "¿Cargar esta plantilla?</html>",
                anchoPx, altoPx, orientacion, anchoMm, altoMm, pppEstimados);

        int resp = JOptionPane.showConfirmDialog(this, mensaje,
                "Confirmar plantilla",
                JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.INFORMATION_MESSAGE);

        if (resp != JOptionPane.OK_OPTION) {
            return;
        }

        txtImagen.setText(ruta);
        panelDiseno.setImagenFondo(img);
        log("Plantilla cargada: " + anchoPx + "x" + altoPx + " px | " +
                orientacion + " | " + String.format(java.util.Locale.US, "%.0f ppp", pppEstimados));
    }

    private void seleccionarArchivoLog(JTextField campo) {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new FileNameExtensionFilter("Archivos ADIF (*.adi)", "adi"));
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            campo.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    private void seleccionarCarpeta(JTextField campo) {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            campo.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    private void log(String msj) {
        txtLog.append(msj + "\n");
        txtLog.setCaretPosition(txtLog.getDocument().getLength());
    }

    /**
     * Carpeta de diplomas para la web (iframe): la del radioclub si la actividad es del radioclub, o la del operador
     * si es suya. Devuelve la subcarpeta de la actividad, o null si no hay carpeta configurada.
     */
    static File carpetaWebDe(int numeral) {
        if (numeral <= 0) return null;
        try (java.sql.Connection c = LibroGuardiaUI.DatabaseManager.conectar();
             java.sql.PreparedStatement ps = c.prepareStatement("SELECT nombre, COALESCE(radioclub,0) FROM actividades WHERE numeral = ?")) {
            ps.setInt(1, numeral);
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                String raiz = rs.getInt(2) == 1 ? LibroGuardiaUI.ConfigApp.get("RC_CARPETA_DIPLOMAS", "")
                        : LibroGuardiaUI.ConfigApp.get("OP_CARPETA_DIPLOMAS_" + (LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual), "");
                if (raiz.isEmpty()) return null;
                return new File(raiz, subcarpetaWeb(rs.getString(1)));
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** Subcarpeta de la web de una actividad (por su nombre), o null si no existe. */
    static String subcarpetaWebDe(int numeral) {
        if (numeral <= 0) return null;
        try (java.sql.Connection c = LibroGuardiaUI.DatabaseManager.conectar();
             java.sql.PreparedStatement ps = c.prepareStatement("SELECT nombre FROM actividades WHERE numeral = ?")) {
            ps.setInt(1, numeral);
            try (java.sql.ResultSet rs = ps.executeQuery()) { return rs.next() ? subcarpetaWeb(rs.getString(1)) : null; }
        } catch (Exception e) {
            return null;
        }
    }

    /** Nombre de la subcarpeta de una actividad (el que se ve, sin número ni caracteres no válidos). */
    static String subcarpetaWeb(String nombre) {
        String n = nombre == null ? "" : nombre;
        int i = n.lastIndexOf(" #");
        if (i > 0) n = n.substring(0, i);
        return n.replaceAll("^\\s*\\d+\\s*-\\s*", "").replaceAll("[\\\\/:*?\"<>|]", "_").trim();
    }

    /** Copia del diploma en la carpeta de la web (Drive), si la actividad la tiene configurada. */
    private void copiarACarpetaWeb(File pdf) {
        if (!enviarPorBitacora) return;   // un diploma descargado a mano no se publica
        // Actividad del radioclub con diplomas en el FTP del radioclub: también se sube allí
        String subRC = subcarpetaRadioclub(numeralConfig);
        // 2.35: antes, si en este ordenador no estaba puesto dónde se guardan los diplomas del radioclub, no se subía y no se decía nada
        if (subRC != null && !Radioclub.dipEnFtp() && !Radioclub.dipEnDrive()) {
            logSeguro("OJO: " + pdf.getName() + " NO se ha subido al radioclub: en este ordenador no está puesto dónde se guardan los diplomas "
                    + "del radioclub (ni FTP ni carpeta de Drive). Se pone en Gestión del radioclub → «Dónde se guarda todo».");
            Registro.info("Diploma sin subir al radioclub (sin FTP ni Drive en este ordenador): " + Registro.sinPersona(pdf.getName()));
            return;
        }
        if (subRC != null && Radioclub.dipEnFtp()) {
            try {
                String e = Radioclub.guardarArchivoDiplomaRC(subRC, pdf.getName(), java.nio.file.Files.readAllBytes(pdf.toPath()));
                if (e != null) { logSeguro("No se ha podido subir el diploma al radioclub: " + e); Registro.info("Diploma sin subir al radioclub: " + e); }
            } catch (Exception ex) { logSeguro("No se ha podido subir el diploma al radioclub: " + ex.getMessage()); }
            return;   // guardarArchivoDiplomaRC ya lo deja también en la carpeta de Drive, si está marcada
        }
        File dir = carpetaWebDe(numeralConfig);
        // Actividad propia: si el operador lo ha elegido, también a su FTP
        String opDip = LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual;
        if (subRC == null && Radioclub.dipOpEnFtp(opDip)) {
            String sub = subcarpetaWebDe(numeralConfig);
            if (sub != null) {
                try {
                    String e = Radioclub.subirDiplomaFtpOperador(opDip, sub, pdf.getName(), java.nio.file.Files.readAllBytes(pdf.toPath()));
                    if (e != null) logSeguro("No se ha podido subir el diploma a tu FTP: " + e);
                } catch (Exception ex) { logSeguro("No se ha podido subir el diploma a tu FTP: " + ex.getMessage()); }
            }
        }
        if (subRC == null && !Radioclub.dipOpEnDrive(opDip)) return;   // no quiere copia en Drive
        if (dir == null) return;
        try {
            dir.mkdirs();
            File destino = new File(dir, pdf.getName());
            if (!destino.getCanonicalPath().equals(pdf.getCanonicalPath()))
                java.nio.file.Files.copy(pdf.toPath(), destino.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            logSeguro("No se ha podido copiar el diploma a la carpeta de la web: " + e.getMessage());
        }
    }

    /** false al descargar un diploma suelto (botón derecho): ese no se manda por Bitácora 26. */
    private boolean enviarPorBitacora = true;

    /** Igual que log, pero se puede llamar desde cualquier hilo (los envíos por Bitácora 26 van en segundo plano). */
    private void logSeguro(String msj) {
        SwingUtilities.invokeLater(() -> log(msj));
    }

    private void procesarDiplomas() {
        if (numeralConfig > 0) LibroGuardiaUI.ConfigApp.put("DIPLOMA_CFG_" + numeralConfig, exportarConfiguracion());
        String activacion = txtActivacion.getText().trim();
        String rutaAdi = txtAdi.getText().trim();
        String rutaImagen = txtImagen.getText().trim();
        String rutaDestino = txtDestino.getText().trim();

        if (rutaAdi.isEmpty() || rutaImagen.isEmpty() || rutaDestino.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Por favor completa los campos de Archivo LOG, Plantilla y Carpeta.", "Atención", JOptionPane.WARNING_MESSAGE);
            return;
        }

        new Thread(() -> {
            try {
                log("Leyendo archivo ADIF...");
                String content = Files.readString(Paths.get(rutaAdi));
                String[] parts = content.split("(?i)<eoh>");
                if (parts.length < 2) {
                    log("ERROR: Estructura ADIF inválida (no se encontró <eoh>).");
                    return;
                }

                String[] qsoRecords = parts[1].split("(?i)<eor>");
                Set<String> indicativosProcesados = new HashSet<>();
                int totalGenerados = 0;
                int totalDescartados = 0;
                java.util.List<Map<String, String>> aGenerar = new ArrayList<>();

                for (String qsoRecord : qsoRecords) {
                    if (qsoRecord.trim().isEmpty()) continue;
                    Map<String, String> datosQso = parseQsoRecord(qsoRecord);
                    String call = datosQso.getOrDefault("CALL", "").trim();
                    if (call.isEmpty()) continue;

                    if (indicativosProcesados.contains(call)) {
                        totalDescartados++;
                        continue;
                    }

                    indicativosProcesados.add(call);
                    aGenerar.add(datosQso);
                }

                // Si alguna tipografía da problemas no se genera ningún diploma y se explica el motivo
                String problema = comprobarTipografias(aGenerar);
                if (problema != null) {
                    log("NO SE HAN GENERADO LOS DIPLOMAS: " + problema.replace("\n", " "));
                    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this,
                            "No se ha generado ningún diploma.\n\n" + problema, "Tipografía", JOptionPane.ERROR_MESSAGE));
                    return;
                }

                for (Map<String, String> datosQso : aGenerar) {
                    generarPdfDiploma(datosQso, activacion, rutaImagen, rutaDestino);
                    totalGenerados++;
                }

                log("--- ¡Proceso finalizado con éxito! ---");
                log("Total diplomas creados: " + totalGenerados);

                JOptionPane.showMessageDialog(this,
                        "Se han generado " + totalGenerados + " diplomas correctamente." +
                                (totalDescartados > 0 ? "\n(" + totalDescartados + " indicativos repetidos descartados)" : ""),
                        "Éxito", JOptionPane.INFORMATION_MESSAGE);
                // Al pulsar Aceptar se abre la carpeta donde se han guardado los diplomas
                try {
                    File carpeta = new File(rutaDestino);
                    if (carpeta.isDirectory() && Desktop.isDesktopSupported()) Desktop.getDesktop().open(carpeta);
                } catch (Exception exCarpeta) {
                    log("No se pudo abrir la carpeta: " + exCarpeta.getMessage());
                }

            } catch (Exception ex) {
                log("ERROR: " + ex.getMessage());
            }
        }).start();
    }

    /**
     * Antes de crear ningún diploma se comprueba que las tipografías del ordenador elegidas se pueden meter en el PDF
     * y que tienen todas las letras que hacen falta. Devuelve el motivo del problema, o null si está todo bien.
     */
    private String comprobarTipografias(java.util.List<Map<String, String>> qsos) {
        java.util.List<String> estandar = java.util.List.of("Helvetica", "Times-Roman", "Courier");
        Map<String, String> nombresCampo = Map.of("CALL", "Indicativo", "QRA", "QRA (Nombre)", "DATE", "Fecha", "TIME", "Hora",
                "BAND", "Banda", "QTH", "QTH", "MODE", "Modo", "RST_SENT", "RST Send", "RST_RCVD", "RST TX", "FREQ", "Frecuencia");
        try (PDDocument prueba = new PDDocument()) {
            Map<String, PDFont> cargadas = new HashMap<>();
            for (Map.Entry<String, PropiedadesCampo> en : camposMap.entrySet()) {
                PropiedadesCampo prop = en.getValue();
                if (!prop.visible || estandar.contains(prop.familiaFuente)) continue;
                String campo = nombresCampo.getOrDefault(en.getKey(), en.getKey());
                File f = LibroGuardiaUI.FuentesSistema.archivo(prop.familiaFuente, prop.estiloFuente, false);
                byte[] brc = f == null ? LibroGuardiaUI.FuentesSistema.bytesRC(prop.familiaFuente, prop.estiloFuente, true) : null;   // 2.37
                if (f == null && brc == null) return "No se encuentra la tipografía «" + prop.familiaFuente + "» (" + prop.estiloFuente
                        + ") del campo " + campo + ".\n¿Se ha desinstalado del ordenador? Elige otra.";
                String claveF = f != null ? f.getAbsolutePath() : "rc:" + java.util.Arrays.hashCode(brc);
                PDFont pf = cargadas.get(claveF);
                if (pf == null) {
                    try {
                        pf = f != null ? org.apache.pdfbox.pdmodel.font.PDType0Font.load(prueba, f)
                                : org.apache.pdfbox.pdmodel.font.PDType0Font.load(prueba, new java.io.ByteArrayInputStream(brc));
                    } catch (Exception ex) {
                        return "La tipografía «" + prop.familiaFuente + "» del campo " + campo + " no se puede meter en el PDF.\n"
                                + "Motivo: " + motivoFuente(ex)
                                + "\n\nElige otra tipografía para ese campo.";
                    }
                    cargadas.put(claveF, pf);
                }
                for (Map<String, String> qso : qsos) {
                    String texto = textosDiploma(qso).get(en.getKey());
                    if (texto == null || texto.isEmpty()) continue;
                    for (int k = 0; k < texto.length(); ) {
                        int cp = texto.codePointAt(k);
                        String letra = new String(Character.toChars(cp));
                        try {
                            pf.encode(letra);
                        } catch (Exception sinLetra) {
                            return "La tipografía «" + prop.familiaFuente + "» del campo " + campo + " no tiene la letra «" + letra
                                    + "», que hace falta en el diploma de " + qso.getOrDefault("CALL", "?") + " («" + texto + "»).\n\n"
                                    + "Elige otra tipografía para ese campo.";
                        }
                        k += Character.charCount(cp);
                    }
                }
            }
        } catch (IOException ex) {
            return "No se pudieron comprobar las tipografías: " + ex.getMessage();
        }
        return null;
    }

    /** Explica en español por qué una fuente no se puede meter en el PDF. */
    private static String motivoFuente(Exception ex) {
        String m = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
        String b = m.toLowerCase();
        if (b.contains("cff")) return "es una fuente OpenType de tipo CFF (.otf), que el generador de PDF no admite. Suele haber versión .ttf de la misma fuente.";
        if (b.contains("embed") || b.contains("permission") || b.contains("license")) return "el autor de la fuente no permite meterla en documentos (licencia).";
        return m;
    }

    private Map<String, String> parseQsoRecord(String record) {
        Map<String, String> fields = new HashMap<>();
        Pattern pattern = Pattern.compile("<(\\w+):(\\d+)(?::\\w+)?>([^<]+)", Pattern.CASE_INSENSITIVE);
        Matcher matcher = pattern.matcher(record);
        while (matcher.find()) {
            fields.put(matcher.group(1).toUpperCase(), matcher.group(3).trim());
        }
        return fields;
    }

    /** Lo que se escribe en cada campo del diploma para un contacto (fecha y hora ya formateadas). */
    private Map<String, String> textosDiploma(Map<String, String> qso) {
        String call = qso.getOrDefault("CALL", "DESCONOCIDO");
        String dateRaw = qso.getOrDefault("QSO_DATE", "");
        String timeRaw = qso.getOrDefault("TIME_ON", "");
        String band = qso.getOrDefault("BAND", "");
        String mode = qso.getOrDefault("MODE", "");
        String rstSent = qso.getOrDefault("RST_SENT", "59");
        String rstRcvd = qso.getOrDefault("RST_RCVD", "59");
        String qth = qso.getOrDefault("QTH", "");
        String qra = qso.getOrDefault("NAME", "");
        String freq = LibroGuardiaUI.frecuenciaParaMostrar(qso.getOrDefault("FREQ", ""));

        String dateFormatted = dateRaw.length() == 8
                ? dateRaw.substring(6, 8) + "/" + dateRaw.substring(4, 6) + "/" + dateRaw.substring(0, 4)
                : dateRaw;

        String timeFormatted = timeRaw.length() >= 4
                ? timeRaw.substring(0, 2) + ":" + timeRaw.substring(2, 4) + " UTC"
                : timeRaw;

        if ("LOCAL".equals(cbHoraDiploma.getSelectedItem()) && dateRaw.length() == 8 && timeRaw.length() >= 4) {
            try {
                java.time.LocalDateTime utc = java.time.LocalDateTime.of(
                        Integer.parseInt(dateRaw.substring(0, 4)), Integer.parseInt(dateRaw.substring(4, 6)),
                        Integer.parseInt(dateRaw.substring(6, 8)), Integer.parseInt(timeRaw.substring(0, 2)),
                        Integer.parseInt(timeRaw.substring(2, 4)));
                java.time.ZonedDateTime loc = utc.atZone(java.time.ZoneOffset.UTC)
                        .withZoneSameInstant(java.time.ZoneId.systemDefault());
                dateFormatted = loc.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
                timeFormatted = loc.format(DateTimeFormatter.ofPattern("HH:mm")) + " LOCAL";
            } catch (Exception ignoredConv) {
                // si la fecha u hora no son válidas se deja el valor UTC original
            }
        }

        Map<String, String> t = new HashMap<>();
        t.put("CALL", call); t.put("DATE", dateFormatted); t.put("TIME", timeFormatted); t.put("BAND", band);
        t.put("MODE", mode); t.put("RST_SENT", rstSent); t.put("RST_RCVD", rstRcvd); t.put("QTH", qth); t.put("QRA", qra);
        t.put("FREQ", freq);
        return t;
    }

    private void generarPdfDiploma(Map<String, String> qso, String activacion, String rutaPlantilla, String carpetaSalida) throws IOException {
        Map<String, String> textos = textosDiploma(qso);
        String call = textos.get("CALL");

        String activacionLimpia = activacion.replaceAll("[\\\\/:*?\"<>|]", "_");
        String callLimpio = call.replaceAll("[\\\\/:*?\"<>|]", "_");

        String nombreArchivo = !activacionLimpia.isEmpty() ? callLimpio + " - " + activacionLimpia + ".pdf" : callLimpio + ".pdf";
        String archivoDestino = carpetaSalida + File.separator + nombreArchivo;

        // 2.22 (Javier): el diploma tiene que caber en 2 MB para mandarlo por Bitácora 26. Si pasa, se vuelve a hacer
        // con las imágenes un poco más ligeras (hasta 3 veces).
        for (int nivel = 0; ; nivel++) {
        ImagenesDiploma.ppp = ImagenesDiploma.PPP_NIVELES[nivel];
        ImagenesDiploma.calidadJpg = ImagenesDiploma.JPG_NIVELES[nivel];
        try (PDDocument document = new PDDocument()) {
            documentoActual = document;
            fuentesCargadas.clear();
            // 2.21: también TIFF y SVG · 2.22: reducida a lo que hace falta para una hoja A4 (para no pasar de 2 MB)
            // 2.48: las medidas, las de la plantilla (no las de la imagen reducida: los textos salían corridos)
            ImagenesDiploma.Hoja hoja = ImagenesDiploma.paraPdfHoja(new File(rutaPlantilla), document);
            PDImageXObject image = hoja.imagen();
            float imgAnchoPx = hoja.ancho();
            float imgAltoPx = hoja.alto();

            boolean horizontal = imgAnchoPx >= imgAltoPx;

            final float MM_A_PT = 72f / 25.4f;
            final float LADO_LARGO_PT = 297f * MM_A_PT;
            final float LADO_CORTO_PT = 210f * MM_A_PT;

            float pageWidth = horizontal ? LADO_LARGO_PT : LADO_CORTO_PT;
            float pageHeight = horizontal ? LADO_CORTO_PT : LADO_LARGO_PT;

            PDPage page = new PDPage(new PDRectangle(pageWidth, pageHeight));
            document.addPage(page);

            float ladoLargoPx = horizontal ? imgAnchoPx : imgAltoPx;
            float escala = LADO_LARGO_PT / ladoLargoPx;

            float imgAnchoPt = imgAnchoPx * escala;
            float imgAltoPt = imgAltoPx * escala;

            float imgX = (pageWidth - imgAnchoPt) / 2f;
            float imgY = (pageHeight - imgAltoPt) / 2f;

            try (PDPageContentStream contentStream = new PDPageContentStream(document, page)) {
                contentStream.drawImage(image, imgX, imgY, imgAnchoPt, imgAltoPt);

                float[] ctx = new float[]{imgX, imgY, imgAltoPx, escala};

                docPdf = document;
                for (String id : new ArrayList<>(orden)) {
                    PropiedadesCampo pe = camposMap.get(id);
                    if (pe == null) continue;
                    switch (pe.tipo) {
                        case "TEXTO" -> escribirCampoPDF(contentStream, pe.texto, id, ctx, null);
                        case "DATO" -> escribirCampoPDF(contentStream, textos.get(pe.campoDato), id, ctx,
                                "BAND".equals(pe.campoDato) ? obtenerColorBanda(textos.get("BAND")) : "MODE".equals(pe.campoDato) ? obtenerColorModo(textos.get("MODE")) : null);
                        case "RECUADRO" -> escribirCampoPDF(contentStream, "", id, ctx, null);
                        case "IMAGEN" -> dibujarImagenPDF(contentStream, pe, ctx);
                        default -> escribirCampoPDF(contentStream, textos.get(id), id, ctx,
                                "BAND".equals(id) ? obtenerColorBanda(textos.get("BAND")) : "MODE".equals(id) ? obtenerColorModo(textos.get("MODE")) : null);
                    }
                }
            }

            document.save(archivoDestino);
        } finally {
            ImagenesDiploma.ppp = ImagenesDiploma.PPP_NIVELES[0];
            ImagenesDiploma.calidadJpg = ImagenesDiploma.JPG_NIVELES[0];
        }
        long tam = new File(archivoDestino).length();
        if (tam <= 1_950_000L || nivel >= ImagenesDiploma.PPP_NIVELES.length - 1) break;
        Registro.info("Diploma " + Registro.sinPersona(nombreArchivo) + ": " + (tam / 1024) + " KB; se vuelve a hacer con imágenes más ligeras");
        }
        copiarACarpetaWeb(new File(archivoDestino));
        log("Generado: " + nombreArchivo);
        // Si el contacto usa Bitácora 26, se le manda también por aquí (en segundo plano)
        LibroGuardiaUI ui = CuentaBitacora.instanciaB26;
        if (ui != null && enviarPorBitacora) ui.cuentaB26.enviarDiploma(call, qso.getOrDefault("BAND", ""), activacion, new File(archivoDestino), this::logSeguro);
    }

    private void escribirCampoPDF(PDPageContentStream stream, String texto, String fieldKey, float[] ctx, Color colorForzado) throws IOException {
        PropiedadesCampo prop = camposMap.get(fieldKey);
        if (prop == null || !prop.visible) return;
        if (texto == null) texto = "";
        if (texto.isEmpty() && !"RECUADRO".equals(prop.tipo)) return;
        float opac = prop.opacidad / 100f;

        float imgX = ctx[0];
        float imgY = ctx[1];
        float imgAltoPx = ctx[2];
        float escala = ctx[3];

        PDFont fuentePDF = obtenerFuentePDF(prop.familiaFuente, prop.estiloFuente);

        float cajaAnchoPt = prop.anchoCaja * escala;
        float cajaAltoPt = prop.altoCaja * escala;

        float cajaX = imgX + prop.posXOriginal * escala;
        float cajaYTop = imgY + (imgAltoPx - prop.posYOriginal) * escala;
        float cajaYBottom = cajaYTop - cajaAltoPt;

        float fontSizeMax = prop.tamanoFuente * escala;
        float fontSize = fontSizeMax;
        float anchoTexto = medirAnchoTexto(fuentePDF, texto, fontSize);

        final float MIN_FONT = 6f;
        while (anchoTexto > cajaAnchoPt && fontSize > MIN_FONT) {
            fontSize -= 0.5f;
            anchoTexto = medirAnchoTexto(fuentePDF, texto, fontSize);
        }

        // Fondo del campo (color, transparencia y esquinas redondeadas)
        if (prop.transparenciaFondo < 100) {
            float alfa = (100 - prop.transparenciaFondo) / 100f * opac;
            org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState gs = new org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState();
            gs.setNonStrokingAlphaConstant(alfa);
            stream.saveGraphicsState();
            stream.setGraphicsStateParameters(gs);
            Color cf = prop.colorFondo;
            float rr = Math.min(prop.radioEsquinas * escala, Math.min(cajaAnchoPt, cajaAltoPt) / 2f);
            if (prop.sombra && "RECUADRO".equals(prop.tipo)) {
                float d = Math.max(1f, Math.min(cajaAnchoPt, cajaAltoPt) * 0.04f);
                stream.setGraphicsStateParameters(alfaPdf(0.35f * opac));
                stream.setNonStrokingColor(0f, 0f, 0f);
                rectanguloRedondeado(stream, cajaX + d, cajaYBottom - d, cajaAnchoPt, cajaAltoPt, rr);
                stream.fill();
                stream.setGraphicsStateParameters(gs);
            }
            stream.setNonStrokingColor(cf.getRed() / 255f, cf.getGreen() / 255f, cf.getBlue() / 255f);
            rectanguloRedondeado(stream, cajaX, cajaYBottom, cajaAnchoPt, cajaAltoPt, rr);
            stream.fill();
            stream.restoreGraphicsState();
        }
        if (texto.isEmpty()) return;

        float inicioX = cajaX + (cajaAnchoPt - anchoTexto) / 2f;
        float capHeight = fuentePDF.getFontDescriptor().getCapHeight() / 1000f * fontSize;
        float centroY = cajaYBottom + cajaAltoPt / 2f;
        float baselineY = centroY - capHeight / 2f;

        stream.saveGraphicsState();
        if (prop.sombra) {
            float d = Math.max(0.6f, fontSize * 0.06f);
            stream.setGraphicsStateParameters(alfaPdf(0.45f * opac));
            stream.beginText();
            stream.setFont(fuentePDF, fontSize);
            stream.setNonStrokingColor(0f, 0f, 0f);
            stream.newLineAtOffset(inicioX + d, baselineY - d);
            try { stream.showText(texto); } catch (IllegalArgumentException ignored) { }
            stream.endText();
        }
        stream.setGraphicsStateParameters(alfaPdf(opac));
        stream.beginText();
        stream.setFont(fuentePDF, fontSize);

        Color c = (colorForzado != null) ? colorForzado : prop.colorTexto;
        stream.setNonStrokingColor(c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f);

        stream.newLineAtOffset(inicioX, baselineY);
        try {
            stream.showText(texto);
        } catch (IllegalArgumentException sinLetra) {
            throw new IOException("la tipografía «" + prop.familiaFuente + "» no puede escribir «" + texto + "» (" + sinLetra.getMessage() + ")");
        }
        stream.endText();
        stream.restoreGraphicsState();
    }

    private PDDocument docPdf;

    private static org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState alfaPdf(float a) {
        org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState g = new org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState();
        g.setNonStrokingAlphaConstant(Math.max(0f, Math.min(1f, a)));
        g.setStrokingAlphaConstant(Math.max(0f, Math.min(1f, a)));
        return g;
    }

    /** Imagen añadida por el usuario: con su opacidad, sombra y esquinas redondeadas. */
    private void dibujarImagenPDF(PDPageContentStream stream, PropiedadesCampo p, float[] ctx) throws IOException {
        if (!p.visible || p.imagen == null || !new File(p.imagen).isFile() || docPdf == null) return;
        float escala = ctx[3];
        float w = p.anchoCaja * escala, h = p.altoCaja * escala;
        float x = ctx[0] + p.posXOriginal * escala;
        float y = ctx[1] + (ctx[2] - p.posYOriginal) * escala - h;
        float opac = p.opacidad / 100f;
        float rr = Math.min(p.radioEsquinas * escala, Math.min(w, h) / 2f);
        // 2.21: PNG, TIFF, SVG… entran con su transparencia (JPG como siempre)
        // 2.22: reducida al tamaño al que se dibuja (para no pasar de 2 MB)
        org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject im = ImagenesDiploma.paraPdf(new File(p.imagen), docPdf, w, h);
        BufferedImage bi = ImagenesDiploma.reducir(p.img != null ? p.img : ImagenesDiploma.leer(new File(p.imagen)), w, h);
        stream.saveGraphicsState();
        if (p.sombra && ImagenesDiploma.tieneTransparencia(bi)) {
            // Con transparencia, la sombra tiene la forma del dibujo (no un rectángulo detrás)
            float d = Math.max(1f, Math.min(w, h) * 0.04f);
            org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject sombra =
                    org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(docPdf, ImagenesDiploma.silueta(bi, 0.35f));
            stream.saveGraphicsState();
            stream.setGraphicsStateParameters(alfaPdf(opac));
            rectanguloRedondeado(stream, x + d, y - d, w, h, rr);
            stream.clip();
            stream.drawImage(sombra, x + d, y - d, w, h);
            stream.restoreGraphicsState();
        } else if (p.sombra) {
            float d = Math.max(1f, Math.min(w, h) * 0.04f);
            stream.setGraphicsStateParameters(alfaPdf(0.35f * opac));
            stream.setNonStrokingColor(0f, 0f, 0f);
            rectanguloRedondeado(stream, x + d, y - d, w, h, rr);
            stream.fill();
        }
        stream.setGraphicsStateParameters(alfaPdf(opac));
        rectanguloRedondeado(stream, x, y, w, h, rr);
        stream.clip();
        stream.drawImage(im, x, y, w, h);
        stream.restoreGraphicsState();
    }

    /** Trazado de un rectángulo con las esquinas redondeadas (radio 0 = rectángulo normal). */
    private static void rectanguloRedondeado(PDPageContentStream s, float x, float y, float w, float h, float r) throws IOException {
        if (r <= 0.1f) { s.addRect(x, y, w, h); return; }
        float k = 0.5523f * r;
        s.moveTo(x + r, y);
        s.lineTo(x + w - r, y);
        s.curveTo(x + w - r + k, y, x + w, y + r - k, x + w, y + r);
        s.lineTo(x + w, y + h - r);
        s.curveTo(x + w, y + h - r + k, x + w - r + k, y + h, x + w - r, y + h);
        s.lineTo(x + r, y + h);
        s.curveTo(x + r - k, y + h, x, y + h - r + k, x, y + h - r);
        s.lineTo(x, y + r);
        s.curveTo(x, y + r - k, x + r - k, y, x + r, y);
        s.closePath();
    }

    private float medirAnchoTexto(PDFont fuente, String texto, float fontSize) {
        try {
            return fuente.getStringWidth(texto) / 1000f * fontSize;
        } catch (Exception ex) {
            return 0f;
        }
    }

    private PDDocument documentoActual;
    private final Map<String, PDFont> fuentesCargadas = new HashMap<>();

    private PDFont obtenerFuentePDF(String familia, String estilo) throws IOException {
        // Fuente instalada en el ordenador: se incrusta en el PDF (solo las letras que se usan)
        File f = LibroGuardiaUI.FuentesSistema.archivo(familia, estilo, true);
        if (f == null && documentoActual != null) {   // 2.37: letra del radioclub (en memoria; en el PDF van solo las letras usadas)
            byte[] b = LibroGuardiaUI.FuentesSistema.bytesRC(familia, estilo, true);
            if (b != null) {
                String clave = "rc:" + java.util.Arrays.hashCode(b);
                if (fuentesCargadas.containsKey(clave)) return fuentesCargadas.get(clave);
                try {
                    PDFont pf = org.apache.pdfbox.pdmodel.font.PDType0Font.load(documentoActual, new java.io.ByteArrayInputStream(b));
                    fuentesCargadas.put(clave, pf);
                    return pf;
                } catch (Exception ex) {
                    throw new IOException("la tipografía «" + familia + "» no se puede meter en el PDF (" + ex.getMessage() + ")");
                }
            }
        }
        if (f != null && documentoActual != null) {
            String clave = f.getAbsolutePath();
            if (fuentesCargadas.containsKey(clave)) return fuentesCargadas.get(clave);
            try {
                PDFont pf = org.apache.pdfbox.pdmodel.font.PDType0Font.load(documentoActual, f);
                fuentesCargadas.put(clave, pf);
                return pf;
            } catch (Exception ex) {
                throw new IOException("la tipografía «" + familia + "» no se puede meter en el PDF (" + ex.getMessage() + ")");
            }
        }
        return switch (familia) {
            case "Times-Roman" -> switch (estilo) {
                case "Negrita" -> new PDType1Font(Standard14Fonts.FontName.TIMES_BOLD);
                case "Cursiva" -> new PDType1Font(Standard14Fonts.FontName.TIMES_ITALIC);
                case "Negrita-Cursiva" -> new PDType1Font(Standard14Fonts.FontName.TIMES_BOLD_ITALIC);
                default -> new PDType1Font(Standard14Fonts.FontName.TIMES_ROMAN);
            };
            case "Courier" -> switch (estilo) {
                case "Negrita" -> new PDType1Font(Standard14Fonts.FontName.COURIER_BOLD);
                case "Cursiva" -> new PDType1Font(Standard14Fonts.FontName.COURIER_OBLIQUE);
                case "Negrita-Cursiva" -> new PDType1Font(Standard14Fonts.FontName.COURIER_BOLD_OBLIQUE);
                default -> new PDType1Font(Standard14Fonts.FontName.COURIER);
            };
            default -> switch (estilo) {
                case "Negrita" -> new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
                case "Cursiva" -> new PDType1Font(Standard14Fonts.FontName.HELVETICA_OBLIQUE);
                case "Negrita-Cursiva" -> new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD_OBLIQUE);
                default -> new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            };
        };
    }

    private static class PanelDiseno extends JPanel {
        private BufferedImage imagenFondo;
        private double escala = 1.0;
        private int imgX = 0, imgY = 0, imgW = 0, imgH = 0;

        public PanelDiseno() {
            setPreferredSize(new Dimension(800, 600));
        }

        public void setImagenFondo(BufferedImage img) {
            this.imagenFondo = img;
            recalcularEscala();
        }

        public double getEscala() { return escala; }
        public int imagenAncho() { return imagenFondo == null ? 0 : imagenFondo.getWidth(); }
        public int imagenAlto() { return imagenFondo == null ? 0 : imagenFondo.getHeight(); }
        public int getImgX() { return imgX; }
        public int getImgY() { return imgY; }

        public void recalcularEscala() {
            int anchoPanel = getWidth();
            int altoPanel = getHeight();
            if (anchoPanel <= 0) anchoPanel = 800;
            if (altoPanel <= 0) altoPanel = 600;

            if (imagenFondo != null) {
                double escalaX = (double) anchoPanel / imagenFondo.getWidth();
                double escalaY = (double) altoPanel / imagenFondo.getHeight();
                escala = Math.min(escalaX, escalaY);
                imgW = (int) (imagenFondo.getWidth() * escala);
                imgH = (int) (imagenFondo.getHeight() * escala);
                imgX = (anchoPanel - imgW) / 2;
                imgY = (altoPanel - imgH) / 2;
            } else {
                escala = 1.0;
                imgW = anchoPanel;
                imgH = altoPanel;
                imgX = 0;
                imgY = 0;
            }
            revalidate();
            repaint();
            recalcularTodasLasEtiquetasExternas();
        }

        private void recalcularTodasLasEtiquetasExternas() {
            Container p = getParent();
            while (p != null && !(p instanceof GeneradorDiplomaUI)) {
                p = p.getParent();
            }
            if (p instanceof GeneradorDiplomaUI ventana) {
                ventana.recalcularTodasLasEtiquetas();
            }
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2d = (Graphics2D) g;
            g2d.setColor(imagenFondo == null ? new Color(240, 240, 240) : new Color(20, 28, 42));   // 2.48: alrededor del diploma, oscuro como la ventana
            g2d.fillRect(0, 0, getWidth(), getHeight());
            if (imagenFondo != null) {
                g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g2d.drawImage(imagenFondo, imgX, imgY, imgW, imgH, this);
            }
        }
    }

    /** Recuadro del campo seleccionado: línea discontinua y 8 nodos para cambiar el tamaño arrastrando. */
    private static class BordeConNodos implements javax.swing.border.Border {
        static final int NODO = 7;
        @Override public void paintBorder(Component c, Graphics g0, int x, int y, int w, int h) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setColor(Color.RED);
            g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1f, new float[]{4f, 2f}, 0f));
            g.drawRect(x + NODO / 2, y + NODO / 2, w - NODO, h - NODO);
            g.setStroke(new BasicStroke(1f));
            int[] xs = {x, x + (w - NODO) / 2, x + w - NODO}, ys = {y, y + (h - NODO) / 2, y + h - NODO};
            for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) {
                if (i == 1 && j == 1) continue;
                g.setColor(Color.WHITE);
                g.fillRect(xs[i], ys[j], NODO, NODO);
                g.setColor(Color.RED);
                g.drawRect(xs[i], ys[j], NODO - 1, NODO - 1);
            }
            g.dispose();
        }
        @Override public Insets getBorderInsets(Component c) { return new Insets(1, 1, 1, 1); }
        @Override public boolean isBorderOpaque() { return false; }
    }

    private class ControladorArrastre extends MouseAdapter {
        private final String idCampo;
        private int pressScreenX, pressScreenY;
        private int originalPosX, originalPosY, originalAncho, originalAlto;
        // Qué se arrastra: bordes izquierdo/derecho (-1/1) y superior/inferior (-1/1). 0,0 = mover el campo
        private int bordeX = 0, bordeY = 0;

        public ControladorArrastre(String idCampo) {
            this.idCampo = idCampo;
        }

        /** Nodo bajo el ratón (solo en el campo seleccionado). */
        private int[] nodoEn(MouseEvent e) {
            if (!idCampo.equals(idCampoSeleccionado)) return new int[]{0, 0};
            Component c = e.getComponent();
            int m = BordeConNodos.NODO + 2;
            int bx = e.getX() < m ? -1 : e.getX() > c.getWidth() - m ? 1 : 0;
            int by = e.getY() < m ? -1 : e.getY() > c.getHeight() - m ? 1 : 0;
            return new int[]{bx, by};
        }

        @Override
        public void mouseMoved(MouseEvent e) {
            int[] n = nodoEn(e);
            int cursor = Cursor.MOVE_CURSOR;
            if (n[0] != 0 && n[1] != 0) cursor = (n[0] == n[1]) ? Cursor.NW_RESIZE_CURSOR : Cursor.NE_RESIZE_CURSOR;
            else if (n[0] != 0) cursor = Cursor.E_RESIZE_CURSOR;
            else if (n[1] != 0) cursor = Cursor.S_RESIZE_CURSOR;
            e.getComponent().setCursor(Cursor.getPredefinedCursor(cursor));
        }

        @Override
        public void mouseClicked(MouseEvent e) {
            if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) editarEnLinea(idCampo);
        }

        @Override
        public void mouseWheelMoved(java.awt.event.MouseWheelEvent e) {
            PropiedadesCampo prop = camposMap.get(idCampo);
            if (prop == null) return;
            if (!idCampo.equals(idCampoSeleccionado)) seleccionarCampo(idCampo);
            int paso = e.getWheelRotation() < 0 ? 1 : -1;
            if ("IMAGEN".equals(prop.tipo) || "RECUADRO".equals(prop.tipo)) {
                double f = paso > 0 ? 1.05 : 1 / 1.05;
                prop.anchoCaja = Math.max(10, (int) Math.round(prop.anchoCaja * f));
                prop.altoCaja = Math.max(10, (int) Math.round(prop.altoCaja * f));
            } else {
                prop.tamanoFuente = Math.max(6, Math.min(400, prop.tamanoFuente + paso * Math.max(1, prop.tamanoFuente / 20)));
            }
            seleccionarCampo(idCampo);
            recalcularPosicionEtiquetaVisual(prop);
        }

        private boolean arrastrando = false;

        @Override
        public void mousePressed(MouseEvent e) {
            arrastrando = SwingUtilities.isLeftMouseButton(e);   // solo se mueve con el botón izquierdo
            if (!arrastrando) return;
            historial.ya();
            arrastrandoAhora = true;   // 2.48: todo el arrastre es un solo paso
            int[] n = nodoEn(e);
            bordeX = n[0];
            bordeY = n[1];
            seleccionarCampo(idCampo);
            pressScreenX = e.getXOnScreen();
            pressScreenY = e.getYOnScreen();
            PropiedadesCampo prop = camposMap.get(idCampo);
            if (prop != null) {
                originalPosX = prop.posXOriginal;
                originalPosY = prop.posYOriginal;
                originalAncho = prop.anchoCaja;
                originalAlto = prop.altoCaja;
            }
        }

        @Override
        public void mouseReleased(MouseEvent e) {
            if (!SwingUtilities.isLeftMouseButton(e)) return;
            arrastrandoAhora = false;
            historial.ya();
        }

        @Override
        public void mouseDragged(MouseEvent e) {
            if (!arrastrando) return;
            PropiedadesCampo prop = camposMap.get(idCampo);
            if (prop == null) return;

            int deltaX = e.getXOnScreen() - pressScreenX;
            int deltaY = e.getYOnScreen() - pressScreenY;

            double escala = panelDiseno.getEscala();
            if (escala <= 0) escala = 1.0;
            int dx = (int) Math.round(deltaX / escala), dy = (int) Math.round(deltaY / escala);

            if (bordeX == 0 && bordeY == 0) {
                prop.posXOriginal = originalPosX + dx;
                prop.posYOriginal = originalPosY + dy;
            } else {
                // Cambiar el tamaño desde el nodo pulsado (mínimo 10 px)
                if (bordeX == 1) prop.anchoCaja = Math.max(10, originalAncho + dx);
                if (bordeX == -1) {
                    int ancho = Math.max(10, originalAncho - dx);
                    prop.posXOriginal = Math.max(0, originalPosX + originalAncho - ancho);
                    prop.anchoCaja = ancho;
                }
                if (bordeY == 1) prop.altoCaja = Math.max(10, originalAlto + dy);
                if (bordeY == -1) {
                    int alto = Math.max(10, originalAlto - dy);
                    prop.posYOriginal = Math.max(0, originalPosY + originalAlto - alto);
                    prop.altoCaja = alto;
                }
            }

            actualizandoUI = true;
            spinPosX.setValue(prop.posXOriginal);
            spinPosY.setValue(prop.posYOriginal);
            if (spinAnchoCaja != null) spinAnchoCaja.setValue(prop.anchoCaja);
            if (spinAltoCaja != null) spinAltoCaja.setValue(prop.altoCaja);
            actualizandoUI = false;

            recalcularPosicionEtiquetaVisual(prop);
        }
    }
}
