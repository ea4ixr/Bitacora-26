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

/** CAT y emisoras: mis emisoras, OmniRig, pestaña Emisora, canales CB, dial y SEND */
public class ControlEmisora {
    final LibroGuardiaUI app;   // la ventana principal

    ControlEmisora(LibroGuardiaUI app) {
        this.app = app;
        actual = this;
    }

    /** 2.27: el control de la emisora del programa (para «Probar el audio»). */
    static volatile ControlEmisora actual;
    boolean catConectado() { return app.catConectado; }
    /** 2.29: «Conectar CAT» desde «Probar el audio» (lo mismo que el botón de la ventana principal). */
    void conectarCat() { if (!app.catConectado && !app.conectandoCat) SwingUtilities.invokeLater(app::alternarConexionCat); }
    boolean transmitiendoAhora() { return emisoraTransmitiendo; }
    boolean bandaCB() { return esBandaCB(); }

    // ======================= EMISORAS CONFIGURADAS (Configuración > Emisoras) =======================
    // Versión 1.49: todas las emisoras, con conexión directa (sin OmniRig). Las que no están probadas con la emisora
    // de verdad (todas menos TS-870, TS-570 y FT-891) se ven en la lista con la marca «EN PRUEBAS».
    private static final String[] MODELOS_EMISORA = {
            // Kenwood
            "Kenwood TS-870", "Kenwood TS-570", "Kenwood TS-590S", "Kenwood TS-590SG", "Kenwood TS-2000", "Kenwood TS-480", "Kenwood TS-890S",
            "Kenwood TS-850", "Kenwood TS-450S", "Kenwood TS-690S", "Kenwood TS-950S / TS-950SDX", "Kenwood TS-50S", "Kenwood TS-140S",
            "Kenwood TS-680S", "Kenwood TS-940S", "Kenwood TS-440S", "Kenwood TS-790",
            // Yaesu de CAT nuevo (texto)
            "Yaesu FT-891", "Yaesu FT-991 / FT-991A", "Yaesu FT-710", "Yaesu FTX-1", "Yaesu FTDX10", "Yaesu FTDX101D", "Yaesu FTDX101MP",
            "Yaesu FT-DX3000", "Yaesu FT-DX1200", "Yaesu FT-DX5000", "Yaesu FT-DX9000", "Yaesu FT-2000", "Yaesu FT-950", "Yaesu FT-450 / FT-450D",
            // Yaesu «todo modo»
            "Yaesu FT-817 / FT-818", "Yaesu FT-857 / FT-857D", "Yaesu FT-897 / FT-897D", "Yaesu FT-847",
            // Yaesu de HF antiguas
            "Yaesu FT-840", "Yaesu FT-890", "Yaesu FT-900", "Yaesu FT-600", "Yaesu FT-920", "Yaesu FT-990 (ROM 1.3)", "Yaesu FT-1000D",
            "Yaesu FT-1000MP / MARK-V", "Yaesu FT-100 / FT-100D",
            // Icom
            "Icom IC-7300", "Icom IC-7300MK2", "Icom IC-705", "Icom IC-9700", "Icom IC-7610", "Icom IC-7100", "Icom IC-905", "Icom IC-7851", "Icom IC-7850",
            "Icom IC-7760", "Icom IC-7000", "Icom IC-7200", "Icom IC-7410", "Icom IC-7600", "Icom IC-7700", "Icom IC-7800", "Icom IC-9100",
            "Icom IC-718", "Icom IC-746", "Icom IC-746PRO", "Icom IC-7400", "Icom IC-756", "Icom IC-756PRO", "Icom IC-756PROII", "Icom IC-756PROIII",
            "Icom IC-703", "Icom IC-706", "Icom IC-706MKII", "Icom IC-706MKIIG", "Icom IC-910", "Icom IC-735", "Icom IC-820H", "Icom IC-821H",
            // 2.49: Icom más antiguas (frecuencia y modo)
            "Icom IC-707", "Icom IC-725", "Icom IC-726", "Icom IC-728", "Icom IC-729", "Icom IC-736", "Icom IC-737", "Icom IC-738", "Icom IC-751", "Icom IC-761",
            "Icom IC-765", "Icom IC-775", "Icom IC-781", "Icom IC-970", "Icom IC-271", "Icom IC-275", "Icom IC-471", "Icom IC-475", "Icom IC-575", "Icom IC-1275",
            // Xiegu (hablan como Icom)
            "Xiegu G90 (CI-V como Icom)", "Xiegu X6100 (CI-V como Icom)", "Xiegu X6200 (CI-V como Icom)", "Xiegu X5105 (CI-V como Icom)",
            "Xiegu X108G (CI-V como Icom)",
            // Elecraft y otras compatibles con Kenwood
            "Elecraft K3 / K3S", "Elecraft KX3", "Elecraft KX2", "Elecraft K4", "Elecraft K2",
            "Lab599 TX-500", "QRP Labs QDX / QMX",
            "Otra (solo frecuencia y modo)"};

    /** Lista de modelos: las que no están probadas con la emisora de verdad llevan detrás «EN PRUEBAS» (en ámbar). */
    private JComboBox<String> comboModelos() {
        JComboBox<String> cb = new JComboBox<>(MODELOS_EMISORA);
        cb.setMaximumRowCount(16);
        cb.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                String m = String.valueOf(value);
                boolean enPruebas = !m.startsWith("Otra") && !RigDirecto.probada(m);
                String color = String.format("#%06X", app.TEMA_AMBAR.getRGB() & 0xFFFFFF);
                Object texto = enPruebas ? "<html>" + m + " &nbsp;<font color='" + color + "'><b>EN PRUEBAS</b></font></html>" : m;
                return super.getListCellRendererComponent(list, texto, index, isSelected, cellHasFocus);
            }
        });
        return cb;
    }

    /** Aviso para las emisoras en pruebas (hechas según el manual, sin probar con la emisora de verdad). */
    static String avisoEnPruebas(String m) {
        if (m == null || m.startsWith("Otra") || RigDirecto.probada(m)) return "";
        return "EN PRUEBAS: hecha según el manual de la emisora, todavía sin probar con una de verdad. Si te funciona (o no), avísanos.";
    }

    /** Elecraft: hablan casi como la Kenwood TS-870 (mismas órdenes de texto), con su propio AGC. */
    static boolean esElecraft(String m) { return m.startsWith("Elecraft"); }

    /** Icom (y Xiegu, que hablan como Icom): órdenes CI-V en bytes, no en texto. */
    static boolean esIcom(String m) { return m.startsWith("Icom") || m.startsWith("Xiegu"); }

    /** Dirección CI-V: la de fábrica de cada modelo (comprobada con Hamlib) o, 2.49, la que se le ha encontrado a la emisora en uso. */
    static int direccionCiv(String m) {
        EmisoraConfig e = emisoraActiva();
        int suya = e != null && e.modelo.equals(m) ? civDe(e.nombre) : 0;
        return suya > 0 ? suya : RigDirecto.direccionCiv(m);
    }
    // 2.49: la dirección de una Icom, si no es la de fábrica. Se apunta aparte (como la antena), así la lista de emisoras no cambia de forma
    private static String claveCiv(String nombre) { return "EMISORA_CIV_" + nombre.toUpperCase().replaceAll("[^A-Z0-9]", "_"); }
    static int civDe(String nombre) {
        try { return Integer.parseInt(LibroGuardiaUI.ConfigApp.get(claveCiv(nombre), "0"), 16); } catch (NumberFormatException e) { return 0; }
    }
    static void guardarCiv(EmisoraConfig e, int civ) {
        String v = !esIcom(e.modelo) || civ <= 0 || civ == RigDirecto.direccionCiv(e.modelo) ? "0" : String.format("%02X", civ);
        if (!v.equals(LibroGuardiaUI.ConfigApp.get(claveCiv(e.nombre), "0"))) LibroGuardiaUI.ConfigApp.put(claveCiv(e.nombre), v);
    }

    /** Yaesu con el CAT «nuevo» (texto que acaba en ";", como la FT-891). Cada modelo con sus órdenes (ver RigDirecto). */
    static boolean esYaesuNuevo(String m) { return RigDirecto.esYaesuTexto(m); }

    /** Kenwood modernas (TS-590, TS-2000, TS-480): como la TS-570, pero AG y SQ llevan un 0 delante del valor. */
    static boolean esKenwoodNuevo(String m) { return m.contains("TS-590") || m.contains("TS-2000") || m.contains("TS-480"); }

    /** Nombre corto del modelo (para los avisos): «TS-590SG», «FT-991A»… */
    static String modeloCorto(String m) { return m.replaceFirst("^(Kenwood|Yaesu|Icom|Elecraft)\\s+", ""); }

    /** Una emisora de la lista: nombre que le pone el usuario, modelo y número de Rig en OmniRig. */
    static class EmisoraConfig {
        String nombre, modelo;
        int rig;
        boolean activa = true;   // activa = tiene su propia pestaña junto al MAPA
        // Conexión: "O" = por OmniRig (como siempre), "D" = directa por su puerto COM (sin OmniRig),
        // "R" = 2.27: por red (WiFi o cable de red; Icom con red y Xiegu X6100). En «puerto» va «IP:puerto».
        String conexion = "O", puerto = "";
        int baudios = 0;
        boolean directa() {
            return ("D".equals(conexion) && RigDirecto.admite(modelo) && !puerto.isBlank() && baudios > 0) || red();
        }
        /** 2.27: va por red (con su IP puesta). Para el resto del programa es como la directa (Bitácora 26 habla con ella). */
        boolean red() { return "R".equals(conexion) && RigDirecto.admiteRed(modelo) && !ipRed().isBlank(); }
        String ipRed() { int i = puerto.lastIndexOf(':'); return (i > 0 ? puerto.substring(0, i) : puerto).trim(); }
        int puertoRed() {
            int i = puerto.lastIndexOf(':');
            try { return i > 0 ? Integer.parseInt(puerto.substring(i + 1).trim()) : IcomRed.PUERTO_DE_FABRICA; } catch (NumberFormatException e) { return IcomRed.PUERTO_DE_FABRICA; }
        }
        /** Cómo se dice dónde está: «COM3 a 19200 baudios» o «la red (192.168.1.50)». */
        String donde() { return red() ? "la red (" + ipRed() + ")" : puerto + " a " + baudios + " baudios"; }
        EmisoraConfig(String nombre, String modelo, int rig) { this.nombre = nombre; this.modelo = modelo; this.rig = rig; }
        boolean es570() { return modelo.contains("570") || esKenwoodNuevo(modelo); }   // las Kenwood modernas usan sus mismos filtros
        boolean es891() { return modelo.contains("FT-891"); }   // solo la FT-891 tiene sus mandos y órdenes propias
        boolean conMandos() {
            return modelo.contains("TS-870") || es570() || es891() || esYaesuNuevo(modelo) || RigDirecto.icomConMandos(modelo)
                    || (esElecraft(modelo) && !modelo.contains("K2"));
        }
    }

    private boolean panelEs570 = false;
    private boolean panelEs891 = false;
    private boolean panelYaesuGen = false;
    /** 2.25: la emisora del panel es una FTX-1 (potencia PC1/PC2, acoplar AC103, ANT por EX030704, ROE con RM6). */
    private volatile boolean panelFtx1 = false;
    /** 2.25: FTX-1: 1 = cabeza Field (0,5-10 W), 2 = con el SPA-1 (5-100 W); 0 = aún no se sabe. */
    private volatile int ftx1Cabeza = 0;   // Yaesu de CAT nuevo que no es la FT-891: panel con las órdenes comprobadas
    private boolean panelKenwoodNuevo = false;   // TS-590 / TS-2000 / TS-480: "AG0xxx;" y "SQ0xxx;"
    private String panelModelo = "";
    // Yaesu FT-891: anchos de filtro (orden SH, la opción 01 es el primer valor) y desplazamiento IF (orden IS)
    private static final int[] FT891_SSB_ANCHO = {200, 400, 600, 850, 1100, 1350, 1500, 1650, 1800, 1950, 2100,
            2200, 2300, 2400, 2500, 2600, 2700, 2800, 2900, 3000, 3200};
    private static final int[] FT891_CW_ANCHO = {50, 100, 150, 200, 250, 300, 350, 400, 450, 500, 800, 1200,
            1400, 1700, 2000, 2400, 3000};
    private static final int[] FT891_SHIFT = java.util.stream.IntStream.rangeClosed(-12, 12).map(i -> i * 100).toArray();
    /** Órdenes de la FT-891 que llevan un "0" detrás para preguntar (por ejemplo "AG0;"). */
    private static final java.util.Set<String> FT891_CON_P1 = java.util.Set.of(
            "AG", "RG", "SQ", "NL", "NB", "NR", "BC", "RA", "PA", "GT", "SH", "IS", "ML", "PR", "NA", "RL");

    /** Con qué se pregunta (y se reconoce la respuesta) de una orden: "AG" o, en la FT-891, "AG0". */
    private String claveLectura(String orden) {
        if (panelKenwoodNuevo && (orden.startsWith("AG0") || orden.startsWith("SQ0"))) return orden.substring(0, 3);
        if (panelFtx1 && (orden.startsWith("OS0") || orden.startsWith("CT0") || orden.startsWith("LM1"))) return orden.substring(0, 3);   // 2.65
        if ((panelEs891 || panelYaesuGen) && orden.length() >= 4 && (orden.startsWith("CO0") || orden.startsWith("BP0"))) return orden.substring(0, 4);
        if ((panelEs891 || panelYaesuGen) && orden.length() >= 3 && Character.isDigit(orden.charAt(2))
                && FT891_CON_P1.contains(orden.substring(0, 2))) return orden.substring(0, 3);
        return orden.substring(0, 2);
    }
    private JPanel panelEmisoraActual;
    private final java.util.List<JComponent> controlesPanelEmisora = new ArrayList<>();

    // ---- 2.27: usuario y contraseña de la conexión por red de cada emisora (solo en este ordenador; no van en «Mis ordenadores»)
    private static String claveRed(EmisoraConfig e) { return "RED_" + e.nombre.toUpperCase().replaceAll("[^A-Z0-9]", "_"); }
    static String usuarioRed(EmisoraConfig e) { return LibroGuardiaUI.ConfigApp.get(claveRed(e) + "_USUARIO", ""); }
    static String contrasenaRed(EmisoraConfig e) { return desordenar(LibroGuardiaUI.ConfigApp.get(claveRed(e) + "_CLAVE", "")); }
    static void guardarAccesoRed(EmisoraConfig e, String usuario, String contrasena) {
        LibroGuardiaUI.ConfigApp.put(claveRed(e) + "_USUARIO", usuario == null ? "" : usuario.trim());
        LibroGuardiaUI.ConfigApp.put(claveRed(e) + "_CLAVE", ordenar(contrasena == null ? "" : contrasena));
    }
    /** La contraseña de la red no se guarda tal cual en config.properties (no es un cifrado fuerte: solo para que no se lea a simple vista). */
    private static String ordenar(String t) {
        if (t.isEmpty()) return "";
        byte[] b = t.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        for (int i = 0; i < b.length; i++) b[i] ^= (byte) (0x5A + 7 * i);
        return "~" + java.util.Base64.getEncoder().encodeToString(b);
    }
    private static String desordenar(String t) {
        if (!t.startsWith("~")) return t;
        try {
            byte[] b = java.util.Base64.getDecoder().decode(t.substring(1));
            for (int i = 0; i < b.length; i++) b[i] ^= (byte) (0x5A + 7 * i);
            return new String(b, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception ex) { return ""; }
    }

    /** 2.27: las emisoras de «Mis emisoras» (para el audio de cada una). */
    static java.util.List<EmisoraConfig> listaEmisoras() { return cargarEmisoras(); }

    private static java.util.List<EmisoraConfig> cargarEmisoras() {
        java.util.List<EmisoraConfig> lista = new ArrayList<>();
        String guardado = LibroGuardiaUI.ConfigApp.get("EMISORAS", "");
        for (String linea : guardado.split("\n")) {
            String[] c = linea.split("\\|");
            if (c.length < 3 || c[0].isBlank()) continue;
            int rig;
            try { rig = Integer.parseInt(c[2].trim()); } catch (NumberFormatException e) { rig = 1; }
            EmisoraConfig e = new EmisoraConfig(c[0], c[1], Math.max(1, Math.min(4, rig)));
            if (c.length >= 4) e.activa = !"0".equals(c[3].trim());
            if (c.length >= 7) {
                e.conexion = "D".equals(c[4].trim()) ? "D" : "R".equals(c[4].trim()) ? "R" : "O";
                e.puerto = c[5].trim();
                try { e.baudios = Integer.parseInt(c[6].trim()); } catch (NumberFormatException ignored) { }
            }
            lista.add(e);
        }
        return lista;
    }

    /** Los nombres de mis emisoras (para «Mis antenas»). */
    static java.util.List<String> nombresEmisoras() {
        java.util.List<String> r = new ArrayList<>();
        for (EmisoraConfig e : cargarEmisoras()) r.add(e.nombre);
        return r;
    }

    private static void guardarEmisoras(java.util.List<EmisoraConfig> lista) {
        StringBuilder sb = new StringBuilder();
        for (EmisoraConfig e : lista) {
            if (sb.length() > 0) sb.append("\n");
            sb.append(e.nombre.replace("|", " ").replace("\n", " ")).append("|").append(e.modelo).append("|").append(e.rig).append("|").append(e.activa ? "1" : "0");
            if ("D".equals(e.conexion) || "R".equals(e.conexion) || !e.puerto.isBlank())
                sb.append("|").append(e.conexion).append("|").append(e.puerto).append("|").append(e.baudios);
        }
        LibroGuardiaUI.ConfigApp.put("EMISORAS", sb.toString());
        emisoraActivaLeida = false;
    }

    /** La emisora que se está usando, o null si no se ha elegido ninguna (entonces todo funciona como antes). */
    static EmisoraConfig emisoraActiva() {
        if (!emisoraActivaLeida) {   // se lee del fichero una sola vez (y otra vez cuando se cambia)
            java.util.List<EmisoraConfig> lista = cargarEmisoras();
            int i = LibroGuardiaUI.ConfigApp.getInt("EMISORA_ACTIVA", -1);
            emisoraActivaCache = (i >= 0 && i < lista.size()) ? lista.get(i) : null;
            emisoraActivaLeida = true;
        }
        return emisoraActivaCache;
    }
    private static volatile EmisoraConfig emisoraActivaCache;
    private static volatile boolean emisoraActivaLeida = false;

    /** Las emisoras han llegado de otro ordenador mío (mis ordenadores): se vuelven a leer. */
    static void emisorasCambiadasFuera() { emisoraActivaLeida = false; }

    private static void guardarEmisoraActiva(int indice) {
        LibroGuardiaUI.ConfigApp.putInt("EMISORA_ACTIVA", indice);
        emisoraActivaLeida = false;
    }

    /** ¿Se leen los mandos (S-meter, filtros...) de la emisora? */
    private boolean leerMandosDeEmisora() {
        EmisoraConfig activa = emisoraActiva();
        if (activa != null) return activa.conMandos() && !esIcom(activa.modelo);   // a las Icom no se les preguntan (CI-V)
        String mod = modeloRig == null ? "" : modeloRig.toUpperCase();
        return mod.contains("870");
    }

    /** Mando que esta emisora no tiene: se ve en gris. */
    private JPanel mandoNoDisponible(String nombre, String motivo) {
        JSlider sl = new JSlider(0, 1, 0);
        sl.setEnabled(false);
        sl.setToolTipText(motivo);
        JPanel fila = filaMando(new JLabel(nombre), sl, new JLabel("—"));
        fila.setToolTipText(motivo);
        return fila;
    }

    /** Vuelve a montar la pestaña EMISORA con los mandos de la emisora elegida. */
    private void reconstruirPanelEmisora() {
        if (contenidoDerecha == null || panelEmisoraActual == null) return;
        boolean seVeia = panelEmisoraActual.isVisible();
        Dimension pref = panelEmisoraActual.getPreferredSize(), min = panelEmisoraActual.getMinimumSize();
        controlesSoloCat.removeAll(controlesPanelEmisora);
        controlesPanelEmisora.clear();
        lectoresEmisora.clear();
        barrasPorNombre.clear();
        prefijosMandos.clear();
        botonFuncionPorTexto.clear();
        java.util.Set<JComponent> antes = new HashSet<>(controlesSoloCat);
        JPanel nuevo = crearPanelEmisora();
        for (JComponent c : controlesSoloCat) if (!antes.contains(c)) controlesPanelEmisora.add(c);
        nuevo.setPreferredSize(pref);
        nuevo.setMinimumSize(min);
        contenidoDerecha.remove(panelEmisoraActual);
        contenidoDerecha.add(nuevo, "EMISORA");
        panelEmisoraActual = nuevo;
        if (seVeia) cartasDerecha.show(contenidoDerecha, "EMISORA");
        contenidoDerecha.revalidate();
        contenidoDerecha.repaint();
    }

    /** Configuración > Emisoras: lista de emisoras para añadir, editar, borrar y elegir la que se usa. */
    // ---- Qué OmniRig se usa: el que diga Windows (como siempre), el 1 (Afreet, el que usa WSJT-X) o el 2 ----
    private static final String CLSID_OMNIRIG_1 = "0839E8C6-ED30-4950-8087-966F970F0CAE";
    private static final String CLSID_OMNIRIG_2 = "74E87CF5-F8CE-4C38-82AE-1673839DB15F";

    static String idOmniRig() {
        return switch (LibroGuardiaUI.ConfigApp.get("OMNIRIG_VERSION", "AUTO")) {
            case "1" -> "clsid:" + CLSID_OMNIRIG_1;
            case "2" -> "clsid:" + CLSID_OMNIRIG_2;
            default -> "OmniRig.OmniRigX";
        };
    }

    void abrirDialogoEmisoras() {
        JDialog dialogo = new JDialog(app, "Mis emisoras", true);
        dialogo.setLayout(new BorderLayout(10, 10));
        java.util.List<EmisoraConfig> lista = cargarEmisoras();
        int[] activa = {LibroGuardiaUI.ConfigApp.getInt("EMISORA_ACTIVA", -1)};
        DefaultListModel<String> modelo = new DefaultListModel<>();
        JList<String> jl = new JList<>(modelo);
        jl.setFont(new Font("Arial", Font.PLAIN, 14));
        jl.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        Runnable pintarLista = () -> {
            int sel = jl.getSelectedIndex();
            modelo.clear();
            for (int i = 0; i < lista.size(); i++) {
                EmisoraConfig e = lista.get(i);
                modelo.addElement((i == activa[0] ? "► " : "    ") + e.nombre + "   ·   " + e.modelo + "   ·   Rig " + e.rig
                        + (e.activa ? "   ·   ACTIVA" : "   ·   no activa") + (i == activa[0] ? "   (EN USO)" : ""));
            }
            if (sel >= 0 && sel < modelo.size()) jl.setSelectedIndex(sel);
        };
        pintarLista.run();
        // Cada emisora como una tarjeta (como en el boceto): antena, nombre, «OmniRig · Rig N», EN USO / ACTIVA y lápiz
        final Color FONDO_PASO = LibroGuardiaUI.TEMA_FONDO, FONDO_TARJ = new Color(27, 38, 56), BORDE = new Color(62, 80, 108), SUAVE = new Color(169, 186, 211);
        jl.setBackground(FONDO_PASO);
        jl.setFixedCellHeight(58);
        jl.setCellRenderer((list, valor, idx, elegida, foco) -> {
            EmisoraConfig em = idx < lista.size() ? lista.get(idx) : null;
            boolean enUso = idx == activa[0];
            JPanel tarj = new JPanel(new BorderLayout(10, 0)) {
                @Override protected void paintComponent(Graphics g) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(FONDO_PASO);
                    g2.fillRect(0, 0, getWidth(), getHeight());
                    g2.setColor(elegida ? new Color(36, 54, 82) : FONDO_TARJ);
                    g2.fillRoundRect(1, 3, getWidth() - 3, getHeight() - 7, 14, 14);
                    g2.setColor(enUso ? LibroGuardiaUI.TEMA_AMBAR : elegida ? SUAVE : BORDE);
                    g2.setStroke(new BasicStroke(enUso ? 2f : 1f));
                    g2.drawRoundRect(1, 3, getWidth() - 3, getHeight() - 7, 14, 14);
                    // antena
                    g2.setColor(enUso ? LibroGuardiaUI.TEMA_AMBAR : SUAVE);
                    g2.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    int cx = 24, cy = getHeight() / 2;
                    g2.drawLine(cx, cy - 6, cx - 6, cy + 11);
                    g2.drawLine(cx, cy - 6, cx + 6, cy + 11);
                    g2.drawLine(cx - 4, cy + 5, cx + 4, cy + 5);
                    g2.fillOval(cx - 2, cy - 9, 5, 5);
                    g2.drawArc(cx - 9, cy - 15, 18, 14, 30, 120);
                    g2.dispose();
                }
            };
            tarj.setOpaque(false);
            tarj.setBorder(BorderFactory.createEmptyBorder(6, 46, 6, 12));
            JPanel textos = new JPanel(new GridLayout(2, 1));
            textos.setOpaque(false);
            JLabel n = new JLabel(em == null ? String.valueOf(valor) : em.nombre);
            n.setFont(new Font("Arial", Font.PLAIN, 14));
            n.setForeground(new Color(232, 238, 248));
            JLabel sub = new JLabel(em == null ? "" : em.red() ? "Por red · " + em.ipRed() : em.directa() ? "Directa · " + em.puerto + " · " + em.baudios : "OmniRig · Rig " + em.rig);
            sub.setFont(new Font("Arial", Font.PLAIN, 12));
            sub.setForeground(SUAVE);
            textos.add(n); textos.add(sub);
            tarj.add(textos, BorderLayout.CENTER);
            JPanel der = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 9));
            der.setOpaque(false);
            if (enUso) der.add(etiquetaEmisora("EN USO", LibroGuardiaUI.TEMA_AMBAR, FONDO_TARJ));
            if (em != null) der.add(em.activa ? etiquetaEmisora("ACTIVA", new Color(31, 90, 58), new Color(191, 232, 204))
                    : etiquetaEmisora("NO ACTIVA", new Color(55, 66, 84), SUAVE));
            JLabel lapiz = new JLabel("  ✎");
            lapiz.setFont(new Font("Dialog", Font.PLAIN, 16));
            lapiz.setForeground(new Color(232, 238, 248));
            der.add(lapiz);
            tarj.add(der, BorderLayout.EAST);
            return tarj;
        });

        JLabel ayuda = new JLabel("Pincha una para usarla. Cada emisora activa tiene su pestaña junto al MAPA.");
        ayuda.setFont(new Font("Arial", Font.PLAIN, 12));
        ayuda.setForeground(SUAVE);

        JButton btnAnadir = new JButton("Añadir"), btnEditar = new JButton("Editar"), btnBorrar = new JButton("Borrar");
        JButton btnUsar = new JButton("Usar esta emisora"), btnCerrar = new JButton("Cerrar");
        JButton btnActivar = new JButton("Activar / Desactivar");
        btnActivar.setToolTipText("Activa: la emisora tiene su propia pestaña junto al MAPA. Desactivada: no sale pestaña.");
        btnActivar.addActionListener(e -> {
            int i = jl.getSelectedIndex();
            if (i < 0) { JOptionPane.showMessageDialog(dialogo, "Elige primero una emisora de la lista."); return; }
            lista.get(i).activa = !lista.get(i).activa;
            guardarEmisoras(lista);
            pintarLista.run();
        });
        btnAnadir.addActionListener(e -> {
            EmisoraConfig nueva = pedirDatosEmisora(dialogo, null);
            if (nueva == null) return;
            lista.add(nueva);
            guardarEmisoras(lista);
            if (lista.size() == 1) {   // la primera que se añade pasa a ser la que se usa
                activa[0] = 0;
                aplicarEmisoraActiva(dialogo, 0, nueva);
            }
            // 2.27: su audio, en el momento (se propone la tarjeta que parece de la emisora)
            try { AudioEmisora.abrir(dialogo, nueva, true); } catch (Throwable ex) { System.err.println("[Audio] " + ex); }
            pintarLista.run();
            jl.setSelectedIndex(lista.size() - 1);
        });
        btnEditar.addActionListener(e -> {
            int i = jl.getSelectedIndex();
            if (i < 0) { JOptionPane.showMessageDialog(dialogo, "Elige primero una emisora de la lista."); return; }
            EmisoraConfig editada = pedirDatosEmisora(dialogo, lista.get(i));
            if (editada == null) return;
            lista.set(i, editada);
            guardarEmisoras(lista);
            if (i == activa[0]) aplicarEmisoraActiva(dialogo, i, editada);
            pintarLista.run();
        });
        btnBorrar.addActionListener(e -> {
            int i = jl.getSelectedIndex();
            if (i < 0) { JOptionPane.showMessageDialog(dialogo, "Elige primero una emisora de la lista."); return; }
            if (JOptionPane.showConfirmDialog(dialogo, "¿Borrar la emisora \"" + lista.get(i).nombre + "\" de la lista?",
                    "Borrar emisora", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            lista.remove(i);
            guardarEmisoras(lista);
            if (i == activa[0]) {
                activa[0] = -1;
                aplicarEmisoraActiva(dialogo, -1, null);
            } else if (i < activa[0]) {
                activa[0]--;
                guardarEmisoraActiva(activa[0]);
            }
            pintarLista.run();
        });
        btnUsar.addActionListener(e -> {
            int i = jl.getSelectedIndex();
            if (i < 0) { JOptionPane.showMessageDialog(dialogo, "Elige primero una emisora de la lista."); return; }
            if (!lista.get(i).activa) { lista.get(i).activa = true; guardarEmisoras(lista); }
            Runnable usar = () -> {
                activa[0] = i;
                aplicarEmisoraActiva(dialogo, i, lista.get(i));
                pintarLista.run();
            };
            if (!sePuedeMirarAntes(i, lista.get(i))) { usar.run(); return; }
            // 2.48: primero se mira si contesta; la de ahora no se suelta hasta entonces
            String antes = btnUsar.getText();
            btnUsar.setEnabled(false);
            btnUsar.setText("Buscando…");
            mirarSiContesta(dialogo, lista.get(i), si -> {
                btnUsar.setEnabled(true);
                btnUsar.setText(antes);
                if (si) usar.run(); else pintarLista.run();
            });
        });
        btnCerrar.addActionListener(e -> dialogo.dispose());
        jl.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int i = jl.locationToIndex(e.getPoint());
                if (i < 0 || !jl.getCellBounds(i, i).contains(e.getPoint())) return;
                if (e.getClickCount() == 2 || e.getX() > jl.getWidth() - 40) { jl.setSelectedIndex(i); btnEditar.doClick(); }   // lápiz o doble clic: editar
            }
        });
        btnAnadir.setText("+ Añadir emisora");
        btnActivar.setText("Activar / desactivar");
        btnUsar.setBackground(new Color(34, 139, 34));
        btnUsar.setForeground(Color.WHITE);
        btnUsar.setFont(btnUsar.getFont().deriveFont(Font.BOLD));
        JPanel botones = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 8));
        JButton btnInforme = new JButton("Mi emisora no funciona");
        btnInforme.setToolTipText("Cuéntanos qué pasa: se envía también lo que ha contestado la emisora, para ver qué falla y corregirlo");
        btnInforme.addActionListener(e -> Registro.enviarAMano(dialogo));
        botones.add(btnInforme);
        botones.add(btnCerrar);
        botones.add(btnUsar);
        // Qué OmniRig usar (si en el ordenador están instalados el 1 y el 2)
        String[] versiones = {"AUTO", "1", "2"};
        JComboBox<String> cbOmni = new JComboBox<>(new String[]{"El que diga Windows (como hasta ahora)",
                "OmniRig 1 (Afreet) — el que usa WSJT-X", "OmniRig 2"});
        cbOmni.setSelectedIndex(Math.max(0, java.util.Arrays.asList(versiones).indexOf(LibroGuardiaUI.ConfigApp.get("OMNIRIG_VERSION", "AUTO"))));
        cbOmni.setToolTipText("<html>Si tienes instalados OmniRig 1 y OmniRig 2, elige aquí cuál usa Bitácora 26.<br>"
                + "Para usarla a la vez que WSJT-X, todos tienen que usar el mismo: OmniRig 1.</html>");
        cbOmni.addActionListener(e -> {
            String antes = LibroGuardiaUI.ConfigApp.get("OMNIRIG_VERSION", "AUTO"), nueva = versiones[cbOmni.getSelectedIndex()];
            if (nueva.equals(antes)) return;
            LibroGuardiaUI.ConfigApp.put("OMNIRIG_VERSION", nueva);
            if (app.catConectado) JOptionPane.showMessageDialog(dialogo, "Desconecta y vuelve a conectar el CAT para usar el OmniRig elegido.",
                    "OmniRig", JOptionPane.INFORMATION_MESSAGE);
        });
        JPanel filaOmni = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filaOmni.setOpaque(false);
        filaOmni.add(new JLabel("OmniRig que usa Bitácora 26:"));
        filaOmni.add(cbOmni);
        // Conectar el CAT solo al abrir el programa (con la emisora en uso), o no
        JCheckBox chkCatAuto = new JCheckBox("Conectar el CAT automáticamente al abrir Bitácora 26",
                !"0".equals(LibroGuardiaUI.ConfigApp.get("CAT_AUTO_ARRANQUE", "1")));
        chkCatAuto.setToolTipText("Marcado: al abrir el programa se conecta solo con la emisora en uso. Sin marcar: pulsa «Conectar CAT» cuando quieras.");
        chkCatAuto.addActionListener(e -> LibroGuardiaUI.ConfigApp.put("CAT_AUTO_ARRANQUE", chkCatAuto.isSelected() ? "1" : "0"));
        chkCatAuto.setOpaque(false);
        JScrollPane spLista = new JScrollPane(jl);
        spLista.setBorder(null);
        spLista.getViewport().setBackground(FONDO_PASO);
        spLista.setPreferredSize(new Dimension(600, Math.max(2, Math.min(5, lista.size())) * 58));
        // Paso 1 · Mis emisoras
        JPanel paso1 = pasoEmisoras("1 · Mis emisoras");
        JPanel filaBot1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filaBot1.setOpaque(false);
        btnEditar.setText("✎ Editar");   // 2.25 (Javier): hay quien no ve el lápiz de la lista
        btnEditar.setToolTipText("Cambia los datos de la emisora elegida en la lista (lo mismo que el lápiz)");
        filaBot1.add(btnAnadir); filaBot1.add(btnEditar); filaBot1.add(btnActivar); filaBot1.add(btnBorrar);
        JPanel c1 = new JPanel(new BorderLayout(0, 6));
        c1.setOpaque(false);
        c1.add(ayuda, BorderLayout.NORTH);
        c1.add(spLista, BorderLayout.CENTER);
        c1.add(filaBot1, BorderLayout.SOUTH);
        paso1.add(c1, BorderLayout.CENTER);
        // Paso 2 · Conexión
        JPanel paso2 = pasoEmisoras("2 · Configuración de OmniRig en Bitácora 26");
        JPanel c2 = new JPanel(new GridLayout(3, 1, 0, 2));
        c2.setOpaque(false);
        JLabel nota570 = new JLabel("Kenwood TS-570: en OmniRig hay que configurarla como TS-2000.");
        nota570.setFont(new Font("Arial", Font.PLAIN, 12));
        nota570.setForeground(SUAVE);
        JPanel filaChk = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        filaChk.setOpaque(false);
        filaChk.add(chkCatAuto);
        c2.add(filaOmni); c2.add(filaChk); c2.add(nota570);
        paso2.add(c2, BorderLayout.CENTER);
        JPanel pasos = new JPanel();
        pasos.setLayout(new BoxLayout(pasos, BoxLayout.Y_AXIS));
        pasos.setBorder(BorderFactory.createEmptyBorder(10, 12, 0, 12));
        pasos.add(paso1);
        pasos.add(Box.createVerticalStrut(10));
        pasos.add(paso2);
        JPanel sp = pasos;
        // Sin ninguna emisora: en vez de la lista vacía, una bienvenida con un solo botón (como en la propuesta)
        JPanel bienvenida = new JPanel(new GridBagLayout());
        GridBagConstraints gb = new GridBagConstraints();
        gb.gridx = 0;
        gb.insets = new Insets(4, 24, 4, 24);
        JLabel lbB1 = new JLabel("Todavía no tienes ninguna emisora");
        lbB1.setFont(new Font("Arial", Font.BOLD, 19));
        lbB1.setForeground(Color.WHITE);
        JLabel lbB2 = new JLabel("Conéctala con su cable al ordenador y pulsa el botón: te guiamos paso a paso.");
        lbB2.setFont(new Font("Arial", Font.PLAIN, 13));
        lbB2.setForeground(new Color(190, 200, 215));
        JButton btnAnadirMia = new JButton("Añadir mi emisora");
        btnAnadirMia.setFont(new Font("Arial", Font.BOLD, 14));
        EstiloB26.principal(btnAnadirMia);
        btnAnadirMia.addActionListener(e -> {
            EmisoraConfig nueva = asistenteEmisora(dialogo, lista);
            if (nueva == null) return;
            lista.add(nueva);
            guardarEmisoras(lista);
            if (lista.size() == 1) {   // la primera que se añade pasa a ser la que se usa
                activa[0] = 0;
                aplicarEmisoraActiva(dialogo, 0, nueva);
            }
            // 2.27: su audio, en el momento (se propone la tarjeta que parece de la emisora)
            try { AudioEmisora.abrir(dialogo, nueva, true); } catch (Throwable ex) { System.err.println("[Audio] " + ex); }
            pintarLista.run();
            jl.setSelectedIndex(lista.size() - 1);
        });
        JLabel lbB3 = new JLabel("<html><div style='width:520px'>Si es Yaesu o Kenwood, el programa encuentra solo el puerto y el modelo. "
                + "Las demás se eligen en tres pasos: modelo, puerto y «Probar».</div></html>");
        lbB3.setFont(new Font("Arial", Font.PLAIN, 12));
        lbB3.setForeground(new Color(150, 165, 185));
        JButton btnCerrarVacia = new JButton("Cerrar");
        btnCerrarVacia.addActionListener(e -> dialogo.dispose());
        gb.gridy = 0; gb.insets = new Insets(26, 24, 4, 24); bienvenida.add(lbB1, gb);
        gb.gridy = 1; gb.insets = new Insets(2, 24, 4, 24); bienvenida.add(lbB2, gb);
        gb.gridy = 2; gb.insets = new Insets(14, 24, 14, 24); bienvenida.add(btnAnadirMia, gb);
        gb.gridy = 3; gb.insets = new Insets(14, 24, 4, 24); gb.anchor = GridBagConstraints.WEST; bienvenida.add(lbB3, gb);
        gb.gridy = 4; gb.insets = new Insets(18, 14, 12, 14); gb.anchor = GridBagConstraints.SOUTHEAST; gb.weightx = 1; gb.weighty = 1; bienvenida.add(btnCerrarVacia, gb);
        CardLayout cartasEm = new CardLayout();
        JPanel centroEm = new JPanel(cartasEm);
        centroEm.add(sp, "LISTA");
        centroEm.add(bienvenida, "VACIA");
        // Con emisoras: la lista con sus botones; sin ninguna: la bienvenida (con su propio «Cerrar»)
        final JPanel[] pie = {null};
        Runnable verVacia = () -> {
            boolean vacia = lista.isEmpty();
            cartasEm.show(centroEm, vacia ? "VACIA" : "LISTA");
            if (pie[0] != null) pie[0].setVisible(!vacia);
            if (pie[0] != null) { if (vacia) dialogo.setSize(new Dimension(720, 390)); else { spLista.setPreferredSize(new Dimension(600, Math.max(2, Math.min(5, lista.size())) * 58)); dialogo.pack(); dialogo.setSize(Math.max(720, dialogo.getWidth()), dialogo.getHeight()); } }
        };
        modelo.addListDataListener(new javax.swing.event.ListDataListener() {
            public void intervalAdded(javax.swing.event.ListDataEvent e) { verVacia.run(); }
            public void intervalRemoved(javax.swing.event.ListDataEvent e) { verVacia.run(); }
            public void contentsChanged(javax.swing.event.ListDataEvent e) { verVacia.run(); }
        });
        verVacia.run();
        dialogo.add(centroEm, BorderLayout.CENTER);
        JPanel pieEmisoras = new JPanel(new BorderLayout());
        pieEmisoras.setBorder(BorderFactory.createEmptyBorder(0, 6, 6, 6));
        pieEmisoras.add(botones, BorderLayout.EAST);
        dialogo.add(pieEmisoras, BorderLayout.SOUTH);
        pie[0] = pieEmisoras;
        verVacia.run();
        dialogo.setLocationRelativeTo(app);
        alCambiarEnUso = () -> { activa[0] = LibroGuardiaUI.ConfigApp.getInt("EMISORA_ACTIVA", -1); pintarLista.run(); };   // 2.48
        dialogo.setVisible(true);
        alCambiarEnUso = null;
        rehacerPestanasEmisora();   // al cerrar: una pestaña por cada emisora activa
    }

    /** Caja de un paso (fondo azul oscuro y título en ámbar), como en el resto del programa. */
    static JPanel pasoEmisoras(String titulo) {
        JPanel p = new JPanel(new BorderLayout(0, 6)) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(EstiloB26.LINEA);   // 2.45: recuadro fino, como en todas las ventanas
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
                g2.dispose();
            }
        };
        p.setOpaque(false);
        p.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        JLabel t = new JLabel(titulo);
        t.setFont(new Font("Arial", Font.BOLD, 14));
        t.setForeground(LibroGuardiaUI.TEMA_AMBAR);
        p.add(t, BorderLayout.NORTH);
        return p;
    }

    /** Un paso de Configurar Cascada: filas «texto | control» y una explicación en gris al final. */
    private static JPanel pasoCascada(String titulo, Object[][] filas, String ayuda) {
        JPanel paso = pasoEmisoras(titulo);
        JPanel cuerpo = new JPanel(new GridBagLayout());
        cuerpo.setOpaque(false);
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 0, 3, 8);
        g.anchor = GridBagConstraints.WEST;
        int y = 0;
        for (Object[] f : filas) {
            g.gridy = y++;
            if (f[0] == null) {
                boolean llenar = f[1] instanceof JComponent jl && Boolean.TRUE.equals(jl.getClientProperty("llenar"));   // 2.30: la mini cascada, a todo lo ancho
                g.gridx = 0; g.gridwidth = 2; g.fill = llenar ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE; g.weightx = llenar ? 1 : 0;
                cuerpo.add((Component) f[1], g);
                g.gridwidth = 1;
                continue;
            }
            g.gridx = 0; g.fill = GridBagConstraints.NONE; g.weightx = 0;
            Component et = f[0] instanceof Component c ? c : new JLabel(String.valueOf(f[0]));
            if (et instanceof JComponent jc) jc.setPreferredSize(new Dimension(220, jc.getPreferredSize().height));
            cuerpo.add(et, g);
            g.gridx = 1; g.fill = GridBagConstraints.HORIZONTAL; g.weightx = 1;
            cuerpo.add((Component) f[1], g);
        }
        JLabel nota = new JLabel(ayuda);
        nota.setFont(new Font("Arial", Font.PLAIN, 12));
        nota.setForeground(new Color(169, 186, 211));
        g.gridy = y; g.gridx = 0; g.gridwidth = 2; g.fill = GridBagConstraints.NONE; g.weightx = 0;
        g.insets = new Insets(6, 0, 0, 0);
        cuerpo.add(nota, g);
        paso.add(cuerpo, BorderLayout.CENTER);
        paso.setAlignmentX(Component.LEFT_ALIGNMENT);
        return paso;
    }

    /** Etiqueta redondeada (EN USO, ACTIVA...). */
    private static JLabel etiquetaEmisora(String texto, Color fondo, Color letra) {
        JLabel l = new JLabel(texto) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(fondo);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
                g2.dispose();
                super.paintComponent(g);
            }
        };
        l.setFont(new Font("Arial", Font.BOLD, 11));
        l.setForeground(letra);
        l.setBorder(BorderFactory.createEmptyBorder(3, 9, 3, 9));
        return l;
    }

    /** Ventanita para escribir el nombre, el modelo y el Rig de una emisora. Devuelve null si se cancela. */
    /** Puertos COM del ordenador (Windows), para el asistente de «Añadir mi emisora». */
    static java.util.List<String> puertosSerie() {
        java.util.List<String> l = new ArrayList<>();
        if (puertosDePrueba != null) { l.addAll(puertosDePrueba.keySet()); return l; }
        try {
            Process pr = new ProcessBuilder("reg", "query", "HKLM\\HARDWARE\\DEVICEMAP\\SERIALCOMM").redirectErrorStream(true).start();
            try (BufferedReader br = new BufferedReader(new java.io.InputStreamReader(pr.getInputStream()))) {
                String ln;
                while ((ln = br.readLine()) != null) {
                    if (!ln.contains("REG_SZ")) continue;
                    String[] t = ln.trim().split("\\s+");
                    String com = t[t.length - 1].toUpperCase();
                    if (com.startsWith("COM") && !l.contains(com)) l.add(com);
                }
            }
            pr.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception ignored) { }
        l.sort(java.util.Comparator.comparingInt(c -> { try { return Integer.parseInt(c.substring(3)); } catch (Exception e) { return 999; } }));
        return l;
    }

    /** Solo para las pruebas: puertos inventados (COM → nombre) en vez de los de Windows. */
    static java.util.Map<String, String> puertosDePrueba = null;

    // ================================================================== 2.47: BUSCAR MI EMISORA (el puerto y el modelo, solos)
    /** Puertos que nunca son el del CAT y no se abren: el «Standard» de las Yaesu y la TS-890S (es el del PTT y el CW) y los de Bluetooth. */
    static boolean puertoQueNoEsCat(String nombre) {
        String n = nombre == null ? "" : nombre.toLowerCase();
        return n.contains("standard") || n.contains("bluetooth");
    }
    static boolean puertoEnhanced(String nombre) { return nombre != null && nombre.toLowerCase().contains("enhanced"); }

    /**
     * Pregunta en los puertos quién hay y devuelve la emisora encontrada (puerto, velocidad y modelo), o null si se cancela o no aparece.
     * Empieza sola por el puerto «Enhanced», que es siempre el del CAT. En los demás solo busca si se le dice, porque podrían ser un cable de PTT.
     * Con «soloModelo» busca esa emisora (para saber en qué puerto está ahora).
     */
    RigDirecto.Encontrada buscarMiEmisora(Window padre, String soloModelo, java.util.List<EmisoraConfig> otras) {
        JDialog d = new JDialog(padre, "Buscar mi emisora", Dialog.ModalityType.APPLICATION_MODAL);
        String ini = "<html><div style='width:380px'>", fin = "</div></html>";
        JLabel txt = new JLabel(ini + "Enciende la emisora y conecta su cable al ordenador. Solo le pregunto quién es: no le cambio nada." + fin);
        JPanel marcas = new JPanel();
        marcas.setLayout(new BoxLayout(marcas, BoxLayout.Y_AXIS));
        JLabel estado = new JLabel(" ");
        estado.setFont(new Font("Dialog", Font.BOLD, 13));
        JButton bBuscar = new JButton("Buscar"), bCancelar = new JButton("Cancelar");
        EstiloB26.principal(bBuscar);
        JPanel pie = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        pie.add(bCancelar);
        pie.add(bBuscar);
        JPanel cuerpo = new JPanel(new BorderLayout(0, 12));
        cuerpo.setBorder(BorderFactory.createEmptyBorder(14, 18, 12, 18));
        cuerpo.add(txt, BorderLayout.NORTH);
        JPanel medio = new JPanel(new BorderLayout(0, 10));
        medio.add(marcas, BorderLayout.NORTH);
        medio.add(estado, BorderLayout.CENTER);
        cuerpo.add(medio, BorderLayout.CENTER);
        cuerpo.add(pie, BorderLayout.SOUTH);
        d.setContentPane(cuerpo);

        RigDirecto.Encontrada[] res = {null};
        java.util.concurrent.atomic.AtomicBoolean seguir = new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.Map<String, JCheckBox> casillas = new java.util.LinkedHashMap<>();
        java.util.function.BiConsumer<String, Color> decir = (t, c) -> SwingUtilities.invokeLater(() -> {
            estado.setForeground(c == null ? app.TEMA_TEXTO : c);
            estado.setText(ini + t + fin);
            d.pack();
        });
        Color rojo = new Color(255, 120, 110);
        java.util.function.Function<String, String> deQuien = com -> {   // ¿ese puerto ya es de otra de mis emisoras?
            for (EmisoraConfig e : otras) if (com.equalsIgnoreCase(e.puerto) && "D".equals(e.conexion)) return e.nombre;
            return null;
        };
        // El trabajo, fuera de la ventana. Con lista vacía: la primera pasada (puertos «Enhanced»)
        java.util.function.Consumer<java.util.List<String>> trabajo = elegidos -> {
            SwingUtilities.invokeLater(() -> { bBuscar.setEnabled(false); for (JCheckBox c : casillas.values()) c.setEnabled(false); });
            java.util.List<String> avisos = new ArrayList<>();
            java.util.List<String> puertos = puertosSerie();
            java.util.Map<String, String> nombres = leerNombresDePuertos();
            String mio = app.catConectado && RigDirecto.actual != null && emisoraActiva() != null ? emisoraActiva().puerto : "";
            java.util.List<String> ahora = new ArrayList<>(), despues = new ArrayList<>();
            for (String c : puertos) {
                String nom = nombres.getOrDefault(c, "");
                if (puertoQueNoEsCat(nom)) continue;
                if (c.equalsIgnoreCase(mio)) { avisos.add("El " + c + " lo está usando tu " + emisoraActiva().nombre + " (CAT conectado)."); continue; }
                if (elegidos.isEmpty() ? puertoEnhanced(nom) && deQuien.apply(c) == null : elegidos.contains(c)) ahora.add(c);
                else despues.add(c);
            }
            RigDirecto.Encontrada hallada = null;
            if (!ahora.isEmpty()) {
                PuertoSerie ps = null;
                try {
                    decir.accept("Buscando…", null);
                    ps = PuertoSerie.nuevo.call();
                    for (String c : ahora) {
                        if (!seguir.get()) return;
                        try {
                            RigDirecto.Encontrada e = RigDirecto.quienHay(ps, c, puertoEnhanced(nombres.get(c)), seguir::get, t -> decir.accept("Buscando en " + t, null));
                            if (e == null) continue;
                            if (soloModelo != null && !soloModelo.equals(e.modelo())) {
                                avisos.add("En el " + c + " hay una " + (e.modelo() == null ? "emisora que no conozco" : modeloCorto(e.modelo())) + ", no la " + modeloCorto(soloModelo) + ".");
                                continue;
                            }
                            hallada = e;
                            break;
                        } catch (Exception ex) { avisos.add(ex.getMessage().replaceFirst("^no se puede abrir (COM\\d+): lo está usando otro programa.*$", "El $1 lo está usando otro programa: ciérralo y vuelve a buscar")
                                .replaceFirst("^no se puede abrir", "No puedo abrir") + "."); }
                    }
                } catch (Exception ex) {
                    avisos.add("No puedo abrir los puertos: " + ex.getMessage() + ".");
                } finally { if (ps != null) ps.close(); }
            }
            if (!seguir.get()) return;
            if (hallada != null) {
                res[0] = hallada;
                SwingUtilities.invokeLater(d::dispose);
                return;
            }
            String que = String.join("<br>", avisos);
            SwingUtilities.invokeLater(() -> {
                casillas.clear();
                marcas.removeAll();
                java.util.List<String> ofrecer = new ArrayList<>(despues);
                if (!elegidos.isEmpty()) for (String c : ahora) if (!ofrecer.contains(c)) ofrecer.add(c);
                if (!ofrecer.isEmpty()) {
                    JLabel l = new JLabel(ini + (puertos.stream().anyMatch(c -> puertoEnhanced(nombres.get(c))) ? "¿Busco también en estos puertos?" : "¿En qué puertos busco?")
                            + " Quita la marca a los cables de <b>PTT</b> o de <b>CW</b>: la emisora podría transmitir un momento." + fin);
                    l.setAlignmentX(Component.LEFT_ALIGNMENT);
                    marcas.add(l);
                    marcas.add(Box.createVerticalStrut(6));
                    for (String c : ofrecer) {
                        String de = deQuien.apply(c);
                        JCheckBox cb = new JCheckBox(puertoConNombre(c) + (de == null ? "" : "  (ya es de tu " + de + ")"), elegidos.isEmpty() ? de == null : elegidos.contains(c));
                        cb.setAlignmentX(Component.LEFT_ALIGNMENT);
                        casillas.put(c, cb);
                        marcas.add(cb);
                    }
                }
                boolean ninguno = puertos.isEmpty();
                bBuscar.setText(ninguno || ofrecer.isEmpty() ? "Buscar otra vez" : "Buscar en los marcados");
                bBuscar.setEnabled(true);
                String t = ninguno ? "No veo ningún puerto. Mira que el cable USB sea de datos y que esté puesto el driver de la emisora (en Yaesu, «Virtual COM Port Driver», de su web)."
                        : ahora.isEmpty() || !que.isEmpty() ? que
                        : "No contesta ninguna emisora. Mira que esté encendida."
                        + (elegidos.isEmpty() ? "" : "<br>Las Yaesu todo modo y las emisoras antiguas no dicen quiénes son: cancela y elige tú el modelo.");
                decir.accept(t.isEmpty() ? "&nbsp;" : t, ninguno || !ahora.isEmpty() || !que.isEmpty() ? rojo : null);
            });
        };
        java.util.function.Consumer<java.util.List<String>> lanzar = l -> {
            Thread t = new Thread(() -> trabajo.accept(l), "BuscarMiEmisora");
            t.setDaemon(true);
            t.start();
        };
        bBuscar.addActionListener(e -> {
            java.util.List<String> l = new ArrayList<>();
            for (var x : casillas.entrySet()) if (x.getValue().isSelected()) l.add(x.getKey());
            if (!casillas.isEmpty() && l.isEmpty()) { decir.accept("Marca al menos un puerto.", rojo); return; }
            lanzar.accept(l);
        });
        bCancelar.addActionListener(e -> d.dispose());
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        d.addWindowListener(new java.awt.event.WindowAdapter() { @Override public void windowClosed(java.awt.event.WindowEvent e) { seguir.set(false); } });
        bBuscar.setEnabled(false);
        estado.setText(ini + "Buscando…" + fin);
        d.pack();
        d.setLocationRelativeTo(padre);
        lanzar.accept(java.util.List.of());
        d.setVisible(true);
        seguir.set(false);
        return res[0];
    }

    /** «Es una Yaesu FT-891, en el COM16 a 38400 baudios · leo 7.100.500 Hz». */
    private static String textoEncontrada(RigDirecto.Encontrada e) {
        return (e.modelo() == null ? "Contesta una emisora que no conozco (ID " + e.id() + ")" : "Es una " + e.modelo()) + ", en el " + e.com() + " a " + e.baudios() + " baudios"
                + (e.frecuencia() > 0 ? " · leo " + String.format(java.util.Locale.GERMANY, "%,d", e.frecuencia()) + " Hz" : "")
                + ("017".equals(e.id()) ? ". Si es una Elecraft, elige tú el modelo" : "")
                + (e.civ() > 0 && e.id().matches("CI-V (88|A4|70)h") ? ". Si es una Xiegu, elige tú el modelo" : "");      // 2.49: comparten número con una Icom
    }

    /** 2.47: mientras no se elija otro, propone el puerto del CAT: en las Yaesu nuevas y la TS-890S, el «Enhanced»; en las demás, uno que no sea de ellas. */
    private static void proponerPuerto(JComboBox<String> cb, String modelo) {
        if (cb.getClientProperty("elegido") != null || modelo == null) return;
        boolean quiereEnhanced = esYaesuNuevo(modelo) || modelo.contains("TS-890");
        for (int i = 0; i < cb.getItemCount(); i++) {
            String n = nombresDePuertos.getOrDefault(cb.getItemAt(i).toUpperCase(), "");
            if (n.isEmpty() || puertoQueNoEsCat(n) || puertoEnhanced(n) != quiereEnhanced) continue;
            cb.putClientProperty("proponiendo", true);
            try { cb.setSelectedIndex(i); } finally { cb.putClientProperty("proponiendo", null); }
            return;
        }
    }
    /** Desde aquí, si se elige un puerto a mano, ya no se propone otro. */
    private static void recordarElegido(JComboBox<String> cb) {
        cb.addActionListener(e -> { if (cb.getClientProperty("proponiendo") == null && cb.isPopupVisible()) cb.putClientProperty("elegido", true); });
    }

    // ================================================================== detectar el puerto (como CHIRP, 2.03)

    /** Nombres de los puertos COM tal como salen en el Administrador de dispositivos (COM5 → «Silicon Labs … Enhanced COM Port»). */
    private static final java.util.Map<String, String> nombresDePuertos = new java.util.concurrent.ConcurrentHashMap<>();

    /** Lee de Windows el nombre de cada puerto COM (tarda 1 o 2 segundos: llamar fuera de la ventana). */
    private static volatile String sinNombres = "";      // 2.54: lo que ha dicho Windows en vez de los nombres
    static java.util.Map<String, String> leerNombresDePuertos() {
        java.util.Map<String, String> r = new java.util.HashMap<>();
        StringBuilder dice = new StringBuilder();
        sinNombres = "";
        if (puertosDePrueba != null) { r.putAll(puertosDePrueba); nombresDePuertos.putAll(r); return r; }
        try {
            Process pr = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command",
                    "Get-CimInstance Win32_PnPEntity -Filter \"Name LIKE '%(COM%'\" | ForEach-Object { $_.Name }").redirectErrorStream(true).start();
            try (BufferedReader br = new BufferedReader(new java.io.InputStreamReader(pr.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
                String ln;
                java.util.regex.Pattern pc = java.util.regex.Pattern.compile("^(.*)\\((COM\\d+)\\)\\s*$");
                while ((ln = br.readLine()) != null) {
                    java.util.regex.Matcher m = pc.matcher(ln.trim());
                    if (m.find()) r.put(m.group(2).toUpperCase(), m.group(1).trim());
                    else if (dice.length() < 300) dice.append(ln.trim()).append(' ');
                }
            }
            pr.waitFor(10, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) { dice.append(e.getMessage()); }
        sinNombres = dice.isEmpty() ? "no contesta nada" : dice.toString().trim();
        nombresDePuertos.putAll(r);
        return r;
    }

    /** «COM5 · Enhanced COM Port» para los desplegables (si se sabe el nombre). */
    static String puertoConNombre(String com) {
        String n = com == null ? null : nombresDePuertos.get(com.toUpperCase());
        if (n == null || n.isBlank()) return com;
        String corto = n.replaceAll("(?i)^Silicon Labs (Dual )?CP210\\w USB to UART Bridge\\s*:?\\s*", "").replaceAll("(?i)^USB-SERIAL CH340", "CH340");
        if (corto.length() > 38) corto = corto.substring(0, 38) + "…";
        return com + " · " + corto;
    }

    /** Desplegable de puertos que enseña el nombre de cada uno (el valor sigue siendo «COM5»). */
    static void conNombresDePuertos(JComboBox<String> cb) { conNombresDePuertos(cb, null); }
    static void conNombresDePuertos(JComboBox<String> cb, java.util.function.Supplier<String> modelo) {
        cb.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                return super.getListCellRendererComponent(l, v == null ? null : puertoConNombre(v.toString()), i, s, f);
            }
        });
        cb.setPrototypeDisplayValue("COM888 · Enhanced COM Port");
        if (modelo != null) recordarElegido(cb);
        Thread t = new Thread(() -> {
            leerNombresDePuertos();
            SwingUtilities.invokeLater(() -> { if (modelo != null) proponerPuerto(cb, modelo.get()); cb.repaint(); });
        }, "NombresPuertos");
        t.setDaemon(true);
        t.start();
    }

    /**
     * De los puertos que acaban de aparecer al enchufar la emisora, cuál es el del CAT. Las Yaesu traen dos (un chip
     * CP2105): «Enhanced COM Port» es el del CAT y «Standard COM Port» el del PTT y el CW. Devuelve {cat, el otro o null}.
     */
    static String[] elegirPuertoCat(java.util.List<String> nuevos, java.util.Map<String, String> nombres) {
        if (nuevos == null || nuevos.isEmpty()) return null;
        java.util.List<String> l = new ArrayList<>(nuevos);
        l.sort(java.util.Comparator.comparingInt(c -> { try { return Integer.parseInt(c.substring(3)); } catch (Exception e) { return 999; } }));
        if (l.size() == 1) return new String[]{l.get(0), null};
        String cat = null;
        for (String c : l) if (nombres.getOrDefault(c, "").toLowerCase().contains("enhanced")) { cat = c; break; }
        if (cat == null) for (String c : l) { String n = nombres.getOrDefault(c, "").toLowerCase(); if (!n.isEmpty() && !n.contains("standard")) { cat = c; break; } }
        if (cat == null) cat = l.get(0);
        String otro = null;
        for (String c : l) if (!c.equals(cat)) { otro = c; break; }
        return new String[]{cat, otro};
    }

    /**
     * Asistente como el de CHIRP: «desenchufa el cable USB», «ahora enchúfalo» y el puerto que aparece es el de la
     * emisora. Devuelve {cat, el otro puerto o null, nombre del puerto del CAT} o null si se cancela o no aparece nada.
     */
    String[] detectarPuertoEmisora(Window padre) {
        Object[] ok = {"Ya está desenchufado", "Cancelar"};
        if (JOptionPane.showOptionDialog(padre, "<html><div style='width:380px'><b>Paso 1 de 2.</b> Desenchufa del ordenador el cable USB de la emisora "
                        + "(déjalo suelto) y pulsa <b>Ya está desenchufado</b>.<br><br>"
                        + "<font color='#9aa5b5'>Así sé qué puertos hay sin la emisora.</font></div></html>",
                "Detectar mi emisora", JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null, ok, ok[0]) != 0) return null;
        java.util.Set<String> antes = new java.util.HashSet<>(puertosSerie());
        JDialog d = new JDialog(padre, "Detectar mi emisora", Dialog.ModalityType.APPLICATION_MODAL);
        JLabel txt = new JLabel("<html><div style='width:380px'><b>Paso 2 de 2.</b> Ahora <b>enchufa el cable USB</b> de la emisora al ordenador "
                + "y enciéndela.<br><br>Estoy esperando a que aparezca…</div></html>");
        JLabel cuenta = new JLabel(" ");
        cuenta.setForeground(new Color(154, 165, 181));
        JButton bCancelar = new JButton("Cancelar");
        JPanel p = new JPanel(new BorderLayout(0, 10));
        p.setBorder(BorderFactory.createEmptyBorder(14, 18, 12, 18));
        p.add(txt, BorderLayout.NORTH);
        p.add(cuenta, BorderLayout.CENTER);
        JPanel pie = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        pie.add(bCancelar);
        p.add(pie, BorderLayout.SOUTH);
        d.setContentPane(p);
        String[][] res = {null};
        boolean[] seguir = {true};
        bCancelar.addActionListener(e -> { seguir[0] = false; d.dispose(); });
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        d.addWindowListener(new java.awt.event.WindowAdapter() { @Override public void windowClosed(java.awt.event.WindowEvent e) { seguir[0] = false; } });
        Thread t = new Thread(() -> {
            long fin = System.currentTimeMillis() + 120_000;
            while (seguir[0] && System.currentTimeMillis() < fin) {
                java.util.List<String> ahora = puertosSerie();
                java.util.List<String> nuevos = new ArrayList<>();
                for (String c : ahora) if (!antes.contains(c)) nuevos.add(c);
                if (!nuevos.isEmpty()) {
                    // Las Yaesu crean dos puertos: se espera un momento por si falta el segundo
                    SwingUtilities.invokeLater(() -> cuenta.setText("¡Ya aparece! Un momento…"));
                    try { Thread.sleep(2500); } catch (InterruptedException ie) { return; }
                    nuevos.clear();
                    for (String c : puertosSerie()) if (!antes.contains(c)) nuevos.add(c);
                    java.util.Map<String, String> nombres = leerNombresDePuertos();
                    String[] el = elegirPuertoCat(nuevos, nombres);
                    StringBuilder que = new StringBuilder("Detectar mi emisora: han aparecido");      // 2.54: para los informes
                    for (String c : nuevos) que.append(' ').append(c).append(" «").append(nombres.getOrDefault(c, "sin nombre")).append('»');
                    registroCat(que + (nombres.isEmpty() ? " · Windows no dice los nombres: " + sinNombres : ""));
                    if (el != null) res[0] = new String[]{el[0], el[1], nombres.getOrDefault(el[0], "")};
                    SwingUtilities.invokeLater(d::dispose);
                    return;
                }
                long quedan = (fin - System.currentTimeMillis()) / 1000;
                SwingUtilities.invokeLater(() -> cuenta.setText("Esperando… (" + quedan + " s)"));
                try { Thread.sleep(700); } catch (InterruptedException ie) { return; }
            }
            if (seguir[0]) SwingUtilities.invokeLater(d::dispose);
        }, "DetectarPuerto");
        t.setDaemon(true);
        t.start();
        d.pack();
        d.setLocationRelativeTo(padre);
        d.setVisible(true);
        seguir[0] = false;
        if (res[0] == null) {
            JOptionPane.showMessageDialog(padre, "<html><div style='width:380px'>No ha aparecido ningún puerto nuevo.<br><br>"
                            + "• Mira que el cable USB sea de datos (algunos solo cargan).<br>"
                            + "• Instala el driver de tu emisora (en Yaesu: «Virtual COM Port Driver», de su web).<br>"
                            + "• Si el cable ya estaba enchufado en el paso 1, vuelve a empezar desenchufándolo.</div></html>",
                    "Detectar mi emisora", JOptionPane.WARNING_MESSAGE);
            return null;
        }
        String extra = res[0][1] == null ? "" : "<br><br><font color='#9aa5b5'>También ha aparecido el <b>" + res[0][1] + "</b>"
                + (nombresDePuertos.getOrDefault(res[0][1], "").toLowerCase().contains("standard") ? " («Standard»): es para el PTT y el CW, no para el CAT." : ". Si con el primero no funciona, pruebo con este.")
                + "</font>";
        JOptionPane.showMessageDialog(padre, "<html><div style='width:380px'>✓ Tu emisora está en el <b>" + res[0][0] + "</b>"
                        + (res[0][2].isEmpty() ? "" : "<br><font color='#9aa5b5'>" + res[0][2] + "</font>") + "<br>Lo dejo elegido." + extra + "</div></html>",
                "Detectar mi emisora", JOptionPane.INFORMATION_MESSAGE);
        return res[0];
    }

    /** Cómo se llama el modelo en la lista de OmniRig («Rig type»). */
    private static String tipoOmniRig(String modelo) {
        if (modelo.contains("570")) return "TS-2000";
        if (modelo.contains("TS-590SG")) return "TS-590SG";
        if (modelo.contains("TS-590")) return "TS-590S";
        if (modelo.contains("Kenwood") || modelo.contains("Yaesu")) return modeloCorto(modelo).replace(" / ", " o ");
        if (modelo.startsWith("Icom")) return modeloCorto(modelo);
        if (esElecraft(modelo)) return modelo.contains("K4") ? "K4" : modelo.contains("KX") ? "KX3" : "K3";
        if (modelo.contains("G90")) return "IC-7000 (la G90 habla como Icom; dirección CI-V 70h)";
        if (modelo.contains("X6100")) return "IC-705 (la X6100 habla como Icom; dirección CI-V 70h)";
        return "el modelo de tu emisora";
    }

    /** Una fila que mide siempre lo que ocupa. 2.47: el estilo de las ventanas (2.45) agranda los campos y la lista de modelos salía cortada. */
    private static final class FilaJusta extends JPanel {
        FilaJusta() { super(new FlowLayout(FlowLayout.LEFT, 8, 0)); }
        @Override public Dimension getMaximumSize() { return getPreferredSize(); }
    }

    /**
     * «Añadir mi emisora» paso a paso: 1) marca y modelo, 2) puerto (se buscan los COM del ordenador y se abre la
     * ventana de OmniRig ya diciendo qué poner), 3) «Probar» (se lee la frecuencia). El Rig de OmniRig se elige solo.
     * Solo se LEE de la emisora: no se le manda nada.
     */
    private EmisoraConfig asistenteEmisora(Window padre, java.util.List<EmisoraConfig> yaHay) {
        JDialog d = new JDialog(padre, "Añadir mi emisora", Dialog.ModalityType.APPLICATION_MODAL);
        CardLayout cartas = new CardLayout();
        JPanel pasos = new JPanel(cartas);
        JLabel titulo = new JLabel();
        titulo.setFont(new Font("Arial", Font.BOLD, 16));
        titulo.setForeground(app.TEMA_AMBAR);
        titulo.setBorder(BorderFactory.createEmptyBorder(14, 18, 4, 18));
        java.util.function.Function<String, JLabel> texto = t -> {
            JLabel l = new JLabel("<html><div style='width:470px'>" + t + "</div></html>");
            l.setFont(new Font("Arial", Font.PLAIN, 13));
            return l;
        };
        // Cada paso: una columna pegada a la izquierda
        java.util.function.Function<JComponent[], JPanel> columna = comps -> {
            JPanel col = new JPanel();
            col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
            col.setBorder(BorderFactory.createEmptyBorder(8, 18, 8, 18));
            for (JComponent x : comps) {
                x.setAlignmentX(Component.LEFT_ALIGNMENT);
                col.add(x);
                col.add(Box.createVerticalStrut(10));
            }
            return col;
        };
        java.util.function.Function<JComponent[], JPanel> filaH = comps -> {
            JPanel f = new FilaJusta();
            for (JComponent x : comps) f.add(x);
            return f;
        };
        // El Rig de OmniRig: el primero que no use otra emisora (OmniRig 1 tiene Rig 1 y Rig 2)
        int rigLibre = 1;
        java.util.Set<Integer> usados = new HashSet<>();
        for (EmisoraConfig e : yaHay) usados.add(e.rig);
        while (usados.contains(rigLibre) && rigLibre < 4) rigLibre++;
        final int rig = rigLibre;

        // ---- Paso 1: marca y modelo
        JComboBox<String> cbModelo = comboModelos();
        JTextField txtNombre = new JTextField(18);
        app.aplicarFiltroMayusculas(txtNombre);
        Runnable nombrePorDefecto = () -> {
            String m = String.valueOf(cbModelo.getSelectedItem());
            txtNombre.setText(m.startsWith("Otra") ? "MI EMISORA" : m.substring(m.indexOf(' ') + 1).toUpperCase());
        };
        JLabel lblEnPruebas = texto.apply(" ");
        lblEnPruebas.setForeground(app.TEMA_AMBAR);
        Runnable verEnPruebas = () -> {
            String aviso = avisoEnPruebas(String.valueOf(cbModelo.getSelectedItem()));
            lblEnPruebas.setText("<html><div style='width:470px'>" + (aviso.isEmpty() ? "&nbsp;" : aviso) + "</div></html>");
        };
        cbModelo.addActionListener(e -> { nombrePorDefecto.run(); verEnPruebas.run(); });
        nombrePorDefecto.run();
        verEnPruebas.run();
        JLabel lMarca = new JLabel("Marca y modelo:"), lNom = new JLabel("Nombre:");
        lNom.setPreferredSize(lMarca.getPreferredSize());
        JButton bBuscarEm = new JButton("Buscar mi emisora");   // 2.47: el puerto y el modelo, solos
        bBuscarEm.setFont(bBuscarEm.getFont().deriveFont(Font.BOLD, 14f));
        bBuscarEm.setBackground(app.TEMA_AMBAR);
        bBuscarEm.setForeground(new Color(27, 20, 4));
        JPanel p1 = columna.apply(new JComponent[]{
                texto.apply("Enciende la emisora, conecta su cable y pulsa el botón: el programa encuentra el puerto y el modelo (Yaesu y Kenwood)."),
                filaH.apply(new JComponent[]{bBuscarEm}),
                texto.apply("O elígela tú. El nombre es el que verás en su pestaña (puedes cambiarlo)."),
                filaH.apply(new JComponent[]{lMarca, cbModelo}), filaH.apply(new JComponent[]{lNom, txtNombre}), lblEnPruebas});
        pasos.add(p1, "1");

        // ---- Paso 2: puerto (se busca solo) y OmniRig
        JLabel lblPuertos = new JLabel();
        lblPuertos.setFont(new Font("Arial", Font.BOLD, 13));
        JLabel lblQuePoner = texto.apply("");
        java.util.concurrent.CountDownLatch soltarOmni = new java.util.concurrent.CountDownLatch(1);
        // Conexión: directa (recomendada, si el modelo ya la tiene) o por OmniRig
        JToggleButton tgDirectaA = new JToggleButton("Directa (recomendada)"), tgOmniA = new JToggleButton("Por OmniRig");
        JToggleButton tgRedA = new JToggleButton("Por red (WiFi o cable)");   // 2.27
        ButtonGroup grupoConA = new ButtonGroup();
        for (JToggleButton t : new JToggleButton[]{tgDirectaA, tgOmniA, tgRedA}) {
            estiloCtrl(t);
            t.setFont(new Font("Arial", Font.BOLD, 12));
            t.setMargin(new Insets(4, 10, 4, 10));
            grupoConA.add(t);
        }
        JComboBox<String> cbPuertoA = new JComboBox<>();
        // El desplegable se llena en el paso 2, cuando la ventana ya está hecha: sin esto se quedaría
        // del ancho que tenía vacío (una rendija) y no se verían los puertos
        cbPuertoA.setPrototypeDisplayValue("COM888");
        conNombresDePuertos(cbPuertoA, () -> String.valueOf(cbModelo.getSelectedItem()));   // 2.03: con el nombre de cada puerto (Enhanced / Standard…)
        final String[] parejaA = {null};   // el otro puerto que apareció al detectar (Yaesu: el «Standard»)
        JLabel lblDirecta = texto.apply("En «Probar» busco yo solo la velocidad: no hace falta abrir OmniRig ni saber los baudios.");
        JPanel filaPuertoA = new FilaJusta();
        filaPuertoA.add(new JLabel("Puerto:"));
        filaPuertoA.add(cbPuertoA);
        JPanel[] filaOmniA = new JPanel[1];
        DatosRed datosRedA = panelRed(null, () -> String.valueOf(cbModelo.getSelectedItem()));   // 2.27: por red
        datosRedA.probar.setVisible(false);   // aquí se prueba en el paso 3
        datosRedA.resultado.setVisible(false);
        JComponent[] soloCable = new JComponent[4];   // lo del puerto COM (se esconde si va por red)
        Runnable verConexion = () -> {
            String mSel = String.valueOf(cbModelo.getSelectedItem());
            boolean puede = RigDirecto.admite(mSel), puedeRed = RigDirecto.admiteRed(mSel);
            tgDirectaA.setEnabled(puede);
            tgDirectaA.setToolTipText(puede ? null : "La conexión directa llegará más adelante para este modelo. De momento, por OmniRig.");
            tgRedA.setVisible(puedeRed);
            if (!puedeRed && tgRedA.isSelected()) (puede ? tgDirectaA : tgOmniA).setSelected(true);
            if (!puede && !tgRedA.isSelected()) tgOmniA.setSelected(true);
            boolean red = tgRedA.isSelected();
            boolean dir = tgDirectaA.isSelected();
            datosRedA.panel.setVisible(red);
            for (JComponent c : soloCable) if (c != null) c.setVisible(!red);
            filaPuertoA.setVisible(dir);
            lblDirecta.setVisible(dir);
            lblQuePoner.setVisible(!dir && !red);
            if (filaOmniA[0] != null) filaOmniA[0].setVisible(!dir && !red);
        };
        tgDirectaA.addActionListener(e -> verConexion.run());
        tgOmniA.addActionListener(e -> verConexion.run());
        tgRedA.addActionListener(e -> verConexion.run());
        Runnable buscarPuertos = () -> {
            java.util.List<String> l = puertosSerie();
            Object antes = cbPuertoA.getSelectedItem();
            cbPuertoA.removeAllItems();
            for (String c : l) cbPuertoA.addItem(c);
            if (antes != null && l.contains(antes.toString())) cbPuertoA.setSelectedItem(antes);
            proponerPuerto(cbPuertoA, String.valueOf(cbModelo.getSelectedItem()));   // 2.47
            cbPuertoA.setEnabled(!l.isEmpty());
            filaPuertoA.revalidate();
            filaPuertoA.repaint();
            lblPuertos.setForeground(l.isEmpty() ? new Color(255, 120, 110) : VERDE_ENCENDIDO);
            lblPuertos.setText("<html><div style='width:440px'>" + (l.isEmpty() ? "No encuentro ningún puerto: revisa el cable USB (y su driver) y pulsa «Buscar otra vez»."
                    : "Puerto encontrado: " + String.join(", ", l) + (l.size() > 1 ? "<br><font size='3'>(si no sabes cuál es: desenchufa el cable, pulsa «Buscar otra vez» y mira cuál desaparece)</font>" : ""))
                    + "</div></html>");
            String com = l.size() == 1 ? l.get(0) : "el COM de tu cable";
            lblQuePoner.setText("<html><div style='width:470px'>Pulsa «Abrir OmniRig». En su ventana, en la pestaña <b>RIG " + rig + "</b>, pon:<br>"
                    + "&nbsp;• <b>Rig type:</b> " + tipoOmniRig(String.valueOf(cbModelo.getSelectedItem())) + "<br>"
                    + "&nbsp;• <b>Port:</b> " + com + "<br>"
                    + "&nbsp;• <b>Baud rate:</b> la misma que tenga la emisora en su menú (CAT RATE)<br>"
                    + "y pulsa <b>OK</b>. Luego pulsa «Siguiente».</div></html>");
        };
        JButton bBuscar = new JButton("Buscar otra vez");
        bBuscar.addActionListener(e -> buscarPuertos.run());
        JButton bDetectar = new JButton("Detectar mi emisora…");
        bDetectar.setFont(bDetectar.getFont().deriveFont(Font.BOLD));
        bDetectar.setToolTipText("Desenchufa y enchufa el cable USB: el puerto que aparece es el de tu emisora");
        bDetectar.addActionListener(e -> {
            String[] r = detectarPuertoEmisora(d);
            if (r == null) return;
            buscarPuertos.run();
            if (((DefaultComboBoxModel<String>) cbPuertoA.getModel()).getIndexOf(r[0]) < 0) cbPuertoA.addItem(r[0]);
            cbPuertoA.setSelectedItem(r[0]);
            cbPuertoA.putClientProperty("elegido", true);
            parejaA[0] = r[1];
            if (RigDirecto.admite(String.valueOf(cbModelo.getSelectedItem()))) { tgDirectaA.setSelected(true); verConexion.run(); }
            lblPuertos.setForeground(VERDE_ENCENDIDO);
            lblPuertos.setText("<html><div style='width:440px'>Tu emisora está en el <b>" + r[0] + "</b>. Pulsa «Siguiente».</div></html>");
        });
        JButton bOmni = new JButton("Abrir OmniRig");
        bOmni.setFont(bOmni.getFont().deriveFont(Font.BOLD));
        JLabel lblOmni = new JLabel(" ");
        lblOmni.setForeground(new Color(255, 120, 110));
        bOmni.addActionListener(e -> {
            lblOmni.setText(" ");
            Thread t = new Thread(() -> {
                ComThread.InitSTA();
                ActiveXComponent omni = null;
                try {
                    omni = new ActiveXComponent(idOmniRig());
                    Dispatch.put(omni, "DialogVisible", new Variant(true));
                    // Mientras el asistente esté abierto se mantiene OmniRig (si no, se cerraría su ventana)
                    soltarOmni.await(30, java.util.concurrent.TimeUnit.MINUTES);
                } catch (Throwable ex) {
                    SwingUtilities.invokeLater(() -> lblOmni.setText("No se ha podido abrir OmniRig: ¿está instalado?"));
                } finally {
                    if (omni != null) try { omni.safeRelease(); } catch (Throwable ignored) { }
                    ComThread.Release();
                }
            }, "AsistenteOmniRig");
            t.setDaemon(true);
            t.start();
        });
        filaOmniA[0] = filaH.apply(new JComponent[]{bOmni, lblOmni});
        soloCable[0] = texto.apply("Conecta la emisora con su cable y enciéndela. Busco el puerto (COM) donde está:");
        soloCable[1] = lblPuertos;
        soloCable[2] = filaH.apply(new JComponent[]{bDetectar, bBuscar});
        soloCable[3] = texto.apply("<font color='#9aa5b5'>Si no sabes cuál es tu puerto, pulsa «Detectar mi emisora…»: te pediré desenchufar y enchufar el cable USB.</font>");
        JPanel p2 = columna.apply(new JComponent[]{
                filaH.apply(new JComponent[]{tgDirectaA, tgOmniA, tgRedA}),
                soloCable[0], soloCable[1], soloCable[2], soloCable[3],
                filaPuertoA, lblDirecta, lblQuePoner, filaOmniA[0], datosRedA.panel});
        pasos.add(p2, "2");

        // ---- Paso 3: Probar (se lee la frecuencia; no se manda nada a la emisora)
        JLabel lblPrueba = new JLabel(" ");
        lblPrueba.setFont(new Font("Dialog", Font.BOLD, 14));   // "Dialog" tiene ✓ y ✗
        JButton bProbar = new JButton("Probar");
        bProbar.setFont(bProbar.getFont().deriveFont(Font.BOLD, 14f));
        bProbar.setBackground(app.TEMA_AMBAR);
        bProbar.setForeground(new Color(27, 20, 4));
        final boolean[] probadaBien = {false};
        final int[] baudiosEncontrados = {0}, civEncontrada = {0};   // 2.49: civEncontrada, la dirección de la Icom
        bProbar.addActionListener(e -> {
            bProbar.setEnabled(false);
            lblPrueba.setForeground(app.TEMA_TEXTO);
            lblPrueba.setText("Leyendo la emisora…");
            if (tgRedA.isSelected() && tgRedA.isVisible()) {   // 2.27: por red
                String mod = String.valueOf(cbModelo.getSelectedItem()), ip = datosRedA.ip.getText().trim(), us = datosRedA.usuario.getText().trim(), cl = datosRedA.clave();
                int pu = datosRedA.puertoNum();
                Thread t = new Thread(() -> {
                    String res;
                    boolean bien = false;
                    try {
                        if (ip.isEmpty()) throw new Exception("escribe la IP de la emisora (paso 2)");
                        if (app.catConectado && RigDirecto.actual != null) throw new Exception("primero desconecta el CAT");
                        long f = RigDirecto.probarRed(mod, ip, pu, us, cl, txt -> SwingUtilities.invokeLater(() -> lblPrueba.setText(txt)));
                        bien = true;
                        res = "✓ Funciona por la red: leo " + String.format(java.util.Locale.GERMANY, "%,d", f) + " Hz (" + ip + ")";
                    } catch (Exception ex) {
                        res = "✗ " + ex.getMessage();
                    }
                    final String fres = res;
                    final boolean fbien = bien;
                    SwingUtilities.invokeLater(() -> {
                        probadaBien[0] = fbien;
                        bProbar.setEnabled(true);
                        lblPrueba.setForeground(fbien ? VERDE_ENCENDIDO : new Color(255, 120, 110));
                        lblPrueba.setText("<html><div style='width:470px'>" + fres + "</div></html>");
                    });
                }, "AsistenteProbarRed");
                t.setDaemon(true);
                t.start();
                return;
            }
            if (tgDirectaA.isSelected()) {
                Object com = cbPuertoA.getSelectedItem();
                String mod = String.valueOf(cbModelo.getSelectedItem());
                Thread t = new Thread(() -> {
                    String res;
                    boolean bien = false;
                    try {
                        if (com == null) throw new Exception("no hay ningún puerto COM: revisa el cable (paso 2)");
                        if (app.catConectado && RigDirecto.actual != null) throw new Exception("primero desconecta el CAT");
                        long[] r;
                        String usado = com.toString();
                        try {
                            r = RigDirecto.buscarVelocidad(mod, usado, txt -> SwingUtilities.invokeLater(() -> lblPrueba.setText(txt)));
                        } catch (Exception primero) {
                            // 2.03: con dos puertos (Yaesu), si no contesta por uno se prueba el otro
                            if (parejaA[0] == null) throw primero;
                            usado = parejaA[0];
                            final String u = usado;
                            SwingUtilities.invokeLater(() -> lblPrueba.setText("Por " + com + " no contesta; pruebo por " + u + "…"));
                            r = RigDirecto.buscarVelocidad(mod, usado, txt -> SwingUtilities.invokeLater(() -> lblPrueba.setText(txt)));
                            final String u2 = usado;
                            SwingUtilities.invokeLater(() -> { cbPuertoA.setSelectedItem(u2); parejaA[0] = com.toString(); });
                        }
                        baudiosEncontrados[0] = (int) r[0];
                        civEncontrada[0] = r.length > 2 ? (int) r[2] : 0;
                        bien = true;
                        res = "✓ Funciona: leo " + String.format(java.util.Locale.GERMANY, "%,d", r[1]) + " Hz (" + usado + " a " + r[0] + " baudios)";
                    } catch (Exception ex) {
                        res = "✗ " + ex.getMessage();
                    }
                    final String fres = res;
                    final boolean fbien = bien;
                    SwingUtilities.invokeLater(() -> {
                        probadaBien[0] = fbien;
                        bProbar.setEnabled(true);
                        lblPrueba.setForeground(fbien ? VERDE_ENCENDIDO : new Color(255, 120, 110));
                        lblPrueba.setText("<html><div style='width:470px'>" + fres + "</div></html>");
                    });
                }, "AsistenteProbarDirecta");
                t.setDaemon(true);
                t.start();
                return;
            }
            Thread t = new Thread(() -> {
                String res;
                boolean bien = false;
                ComThread.InitSTA();
                ActiveXComponent omni = null;
                try {
                    omni = new ActiveXComponent(idOmniRig());
                    Dispatch r = omni.getProperty("Rig" + rig).toDispatch();
                    int estado = 0, freq = 0;
                    String estadoTxt = "";
                    for (int i = 0; i < 24; i++) {   // hasta 6 segundos
                        estado = Dispatch.get(r, "Status").getInt();
                        freq = Dispatch.get(r, "Freq").getInt();
                        estadoTxt = Dispatch.get(r, "StatusStr").getString();
                        if (estado == 4 && freq > 0) break;   // 4 = en línea
                        Thread.sleep(250);
                    }
                    bien = estado == 4 && freq > 0;
                    res = bien ? "✓ Funciona: leo " + String.format(java.util.Locale.GERMANY, "%,d", freq) + " Hz"
                            : "✗ No contesta (OmniRig dice: " + estadoTxt + "). Revisa el puerto y los baudios (paso 2) y que esté encendida.";
                } catch (Throwable ex) {
                    res = "✗ No se puede hablar con OmniRig (¿está instalado?).";
                } finally {
                    if (omni != null) try { omni.safeRelease(); } catch (Throwable ignored) { }
                    ComThread.Release();
                }
                final String fres = res;
                final boolean fbien = bien;
                SwingUtilities.invokeLater(() -> {
                    probadaBien[0] = fbien;
                    bProbar.setEnabled(true);
                    lblPrueba.setForeground(fbien ? VERDE_ENCENDIDO : new Color(255, 120, 110));
                    lblPrueba.setText("<html><div style='width:470px'>" + fres + "</div></html>");
                });
            }, "AsistenteProbar");
            t.setDaemon(true);
            t.start();
        });
        JPanel p3 = columna.apply(new JComponent[]{
                texto.apply("Pulsa «Probar»: el programa lee la frecuencia de la emisora (no le cambia nada)."),
                filaH.apply(new JComponent[]{bProbar}), lblPrueba});
        pasos.add(p3, "3");

        String[] titulos = {"Paso 1 de 3 · Marca y modelo", "Paso 2 de 3 · Conexión", "Paso 3 de 3 · Probar"};
        int[] paso = {1};
        JButton bAtras = new JButton("Atrás"), bSig = new JButton("Siguiente"), bCancelar = new JButton("Cancelar");
        final EmisoraConfig[] resultado = {null};
        Runnable verPaso = () -> {
            cartas.show(pasos, String.valueOf(paso[0]));
            titulo.setText(titulos[paso[0] - 1]);
            bAtras.setEnabled(paso[0] > 1);
            bSig.setText(paso[0] == 3 ? "Terminar" : "Siguiente");
            if (paso[0] == 2) {
                if (tgDirectaA.getSelectedObjects() == null && tgOmniA.getSelectedObjects() == null && tgRedA.getSelectedObjects() == null) tgDirectaA.setSelected(true);
                buscarPuertos.run();
                verConexion.run();
            }
            if (paso[0] == 3) probadaBien[0] = false;
        };
        bAtras.addActionListener(e -> { paso[0]--; verPaso.run(); });
        bBuscarEm.addActionListener(e -> {   // 2.47: si la encuentra, ya está todo: derecho al paso 3
            RigDirecto.Encontrada enc = buscarMiEmisora(d, null, yaHay);
            if (enc == null) return;
            if (enc.modelo() != null) cbModelo.setSelectedItem(enc.modelo());
            tgDirectaA.setSelected(true);
            paso[0] = 2;
            verPaso.run();   // llena la lista de puertos
            if (((DefaultComboBoxModel<String>) cbPuertoA.getModel()).getIndexOf(enc.com()) < 0) cbPuertoA.addItem(enc.com());
            cbPuertoA.setSelectedItem(enc.com());
            cbPuertoA.putClientProperty("elegido", true);
            baudiosEncontrados[0] = enc.baudios();
            civEncontrada[0] = enc.civ();
            if (enc.modelo() == null) {   // no se sabe cuál es: se elige a mano, con el puerto ya puesto
                paso[0] = 1;
                verPaso.run();
                JOptionPane.showMessageDialog(d, "<html><div style='width:360px'>" + textoEncontrada(enc) + ".<br><br>Elige tú la marca y el modelo; el puerto ya lo tengo.</div></html>",
                        "Buscar mi emisora", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            paso[0] = 3;
            verPaso.run();
            probadaBien[0] = true;
            lblPrueba.setForeground(VERDE_ENCENDIDO);
            lblPrueba.setText("<html><div style='width:470px'>✓ " + textoEncontrada(enc) + "</div></html>");
        });
        bSig.addActionListener(e -> {
            if (paso[0] == 1 && txtNombre.getText().trim().isEmpty()) { JOptionPane.showMessageDialog(d, "Escribe un nombre para la emisora."); return; }
            if (paso[0] < 3) { paso[0]++; verPaso.run(); return; }
            if (!probadaBien[0] && JOptionPane.showConfirmDialog(d, "Todavía no se ha leído la frecuencia de la emisora.\n¿Guardarla de todas formas?",
                    "Añadir mi emisora", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            EmisoraConfig nueva = new EmisoraConfig(txtNombre.getText().trim().replace("|", " ").toUpperCase(), String.valueOf(cbModelo.getSelectedItem()), rig);
            nueva.activa = true;
            if (tgRedA.isSelected() && tgRedA.isVisible() && !datosRedA.ip.getText().isBlank()) {   // 2.27: por red
                nueva.conexion = "R";
                nueva.puerto = datosRedA.direccion();
                nueva.baudios = 0;
                guardarAccesoRed(nueva, datosRedA.usuario.getText(), datosRedA.clave());
            } else
            if (tgDirectaA.isSelected() && tgDirectaA.isEnabled() && cbPuertoA.getSelectedItem() != null) {
                nueva.conexion = "D";
                nueva.puerto = cbPuertoA.getSelectedItem().toString();
                nueva.baudios = baudiosEncontrados[0] > 0 ? baudiosEncontrados[0] : RigDirecto.baudiosDeFabrica(nueva.modelo);
                guardarCiv(nueva, civEncontrada[0]);
            }
            resultado[0] = nueva;
            d.dispose();
        });
        bCancelar.addActionListener(e -> d.dispose());
        JPanel nav = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        nav.add(bAtras);
        nav.add(bSig);
        nav.add(bCancelar);
        d.setLayout(new BorderLayout());
        d.add(titulo, BorderLayout.NORTH);
        d.add(pasos, BorderLayout.CENTER);
        d.add(nav, BorderLayout.SOUTH);
        verPaso.run();
        d.setSize(580, 420);
        d.setLocationRelativeTo(padre);
        d.setVisible(true);
        soltarOmni.countDown();   // se suelta OmniRig (si se abrió)
        return resultado[0];
    }

    private EmisoraConfig pedirDatosEmisora(Component padre, EmisoraConfig actual) {
        JTextField txtNombre = new JTextField(actual == null ? "" : actual.nombre, 22);
        JComboBox<String> cbModelo = comboModelos();
        JComboBox<String> cbRigE = new JComboBox<>(new String[]{"Rig 1", "Rig 2", "Rig 3", "Rig 4"});
        if (actual != null) {
            cbModelo.setSelectedItem(actual.modelo);
            cbRigE.setSelectedIndex(actual.rig - 1);
        }
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 5, 5, 5);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        // ---- Conexión: directa (Bitácora 26 habla con la emisora por su cable) u OmniRig
        JToggleButton tgDirecta = new JToggleButton("Directa (sin OmniRig)"), tgOmni = new JToggleButton("OmniRig");
        JToggleButton tgRed = new JToggleButton("Por red (WiFi o cable)");   // 2.27
        ButtonGroup grupoCon = new ButtonGroup();
        for (JToggleButton t : new JToggleButton[]{tgDirecta, tgOmni, tgRed}) {
            estiloCtrl(t);
            t.setFont(new Font("Arial", Font.BOLD, 12));
            t.setMargin(new Insets(4, 10, 4, 10));
            grupoCon.add(t);
        }
        JPanel filaCon = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filaCon.add(tgDirecta);
        filaCon.add(tgOmni);
        filaCon.add(tgRed);
        JComboBox<String> cbPuerto = new JComboBox<>();
        cbPuerto.setPrototypeDisplayValue("COM888");
        for (String c : puertosSerie()) cbPuerto.addItem(c);
        conNombresDePuertos(cbPuerto, () -> String.valueOf(cbModelo.getSelectedItem()));
        if (actual != null && !actual.puerto.isBlank()) cbPuerto.putClientProperty("elegido", true);
        if (actual != null && !actual.puerto.isBlank() && ((DefaultComboBoxModel<String>) cbPuerto.getModel()).getIndexOf(actual.puerto) < 0) cbPuerto.addItem(actual.puerto);
        if (actual != null && !actual.puerto.isBlank()) cbPuerto.setSelectedItem(actual.puerto);
        JComboBox<Integer> cbBaud = new JComboBox<>();
        for (int v : RigDirecto.VELOCIDADES) cbBaud.addItem(v);
        cbBaud.setSelectedItem(actual != null && actual.baudios > 0 ? actual.baudios : RigDirecto.baudiosDeFabrica(String.valueOf(cbModelo.getSelectedItem())));
        int[] civHallada = {-1};      // 2.49: la dirección de la Icom (-1 = no se ha buscado)
        JButton bProbar = new JButton("Buscar velocidad y probar");
        // Resultado de la prueba: dos líneas que se parten por palabras (así el aviso se lee entero)
        JTextArea lblProbar = new JTextArea(" ");
        lblProbar.setFont(new Font("Dialog", Font.BOLD, 12));   // "Dialog" tiene ✓ y ✗
        lblProbar.setLineWrap(true);
        lblProbar.setWrapStyleWord(true);
        lblProbar.setEditable(false);
        lblProbar.setFocusable(false);
        lblProbar.setOpaque(false);
        lblProbar.setBorder(null);
        lblProbar.setPreferredSize(new Dimension(430, 50));   // sitio para tres líneas
        JPanel cartaD = new JPanel(new GridBagLayout());
        GridBagConstraints gd = new GridBagConstraints();
        gd.insets = new Insets(2, 0, 2, 6);
        gd.anchor = GridBagConstraints.WEST;
        gd.gridy = 0;
        cartaD.add(new JLabel("Puerto:"), gd); cartaD.add(cbPuerto, gd);
        cartaD.add(new JLabel("   Velocidad:"), gd); cartaD.add(cbBaud, gd);
        JButton bDetectarE = new JButton("Detectar…");
        bDetectarE.setToolTipText("Desenchufa y enchufa el cable USB: el puerto que aparece es el de tu emisora");
        final String[] pareja = {null, null};      // 2.54: los dos puertos que han aparecido con la emisora, si no se sabe cuál es el del CAT
        bDetectarE.addActionListener(e -> {
            String[] r = detectarPuertoEmisora(SwingUtilities.getWindowAncestor(cbPuerto));
            if (r == null) return;
            pareja[0] = r[0];
            pareja[1] = r[1] == null || puertoQueNoEsCat(nombresDePuertos.get(r[1])) ? null : r[1];
            if (r[1] != null && ((DefaultComboBoxModel<String>) cbPuerto.getModel()).getIndexOf(r[1]) < 0) cbPuerto.addItem(r[1]);
            if (((DefaultComboBoxModel<String>) cbPuerto.getModel()).getIndexOf(r[0]) < 0) cbPuerto.addItem(r[0]);
            cbPuerto.setSelectedItem(r[0]);
            cbPuerto.putClientProperty("elegido", true);
            if (pareja[1] != null && !puertoEnhanced(nombresDePuertos.get(r[0])) && tgDirecta.isSelected()) bProbar.doClick(0);      // 2.54: no se sabe cuál de los dos es: se pregunta en ellos
        });
        cartaD.add(new JLabel(" "), gd); cartaD.add(bDetectarE, gd);
        gd.gridy = 1; gd.gridx = 0; gd.gridwidth = 4;
        JPanel filaProbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        filaProbar.add(bProbar);
        cartaD.add(filaProbar, gd);
        gd.gridy = 2;
        cartaD.add(lblProbar, gd);
        JPanel cartaO = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 2));
        cartaO.add(new JLabel("Rig en OmniRig:  "));
        cartaO.add(cbRigE);
        CardLayout cartasCon = new CardLayout();
        JPanel huecoCon = new JPanel(cartasCon);
        huecoCon.add(cartaD, "D");
        huecoCon.add(cartaO, "O");
        DatosRed datosRed = panelRed(actual, () -> String.valueOf(cbModelo.getSelectedItem()));   // 2.27
        huecoCon.add(datosRed.panel, "R");
        bProbar.addActionListener(ev -> {
            Object com = cbPuerto.getSelectedItem();
            if (com == null) { lblProbar.setForeground(new Color(255, 120, 110)); lblProbar.setText("✗ No hay ningún puerto COM: revisa el cable"); return; }
            if (app.catConectado && RigDirecto.actual != null) {
                lblProbar.setForeground(new Color(255, 120, 110));
                lblProbar.setText("✗ Primero desconecta el CAT");
                return;
            }
            String mod = String.valueOf(cbModelo.getSelectedItem());
            bProbar.setEnabled(false);
            lblProbar.setForeground(app.TEMA_TEXTO);
            lblProbar.setText("Buscando…");
            Thread t = new Thread(() -> {
                String res;
                boolean bien = false;
                long[] r = null;
                String[] usado = {com.toString()};
                String otro = pareja[1] == null ? null : usado[0].equals(pareja[0]) ? pareja[1] : usado[0].equals(pareja[1]) ? pareja[0] : null;
                try {
                    int suya = cbBaud.getSelectedItem() == null ? 0 : (Integer) cbBaud.getSelectedItem();
                    java.util.function.Consumer<String> avance = txt -> SwingUtilities.invokeLater(() -> lblProbar.setText(txt));
                    r = otro == null ? RigDirecto.buscarVelocidad(mod, usado[0], suya, avance) : RigDirecto.buscarEnLosDos(mod, usado[0], otro, suya, usado, avance);
                    bien = true;
                    res = "✓ Contesta: " + String.format(java.util.Locale.GERMANY, "%,d", r[1]) + " Hz (" + (otro == null ? "" : usado[0] + ", ") + r[0] + " baudios"
                            + (r.length > 2 && r[2] != RigDirecto.direccionCiv(mod) ? String.format(", dirección CI-V %02Xh", r[2]) : "") + ")";
                } catch (Exception ex) {
                    res = "✗ " + ex.getMessage();
                }
                final String fres = res;
                final boolean fbien = bien;
                final long[] fr = r;
                SwingUtilities.invokeLater(() -> {
                    bProbar.setEnabled(true);
                    if (fbien && otro != null) cbPuerto.setSelectedItem(usado[0]);
                    if (fbien) cbBaud.setSelectedItem((int) fr[0]);
                    if (fbien) civHallada[0] = fr.length > 2 ? (int) fr[2] : 0;
                    lblProbar.setForeground(fbien ? VERDE_ENCENDIDO : new Color(255, 120, 110));
                    lblProbar.setText(fres);
                    lblProbar.setToolTipText(fbien ? null : fres);
                });
            }, "ProbarEmisoraDirecta");
            t.setDaemon(true);
            t.start();
        });

        // ---- Antena (2.00): la de «Mis antenas» que lleva esta emisora
        JComboBox<Object> cbAntena = new JComboBox<>();
        final String SIN_ANTENA = "(Ninguna)", ABRIR_ANTENAS = "Mis antenas…";
        Runnable llenarAntenas = () -> {
            Object antes = cbAntena.getSelectedItem();
            String idAntes = antes instanceof MisAntenas.Antena a ? a.id : actual == null ? "" : MisAntenas.antenaDeEmisora(actual.nombre);
            cbAntena.removeAllItems();
            cbAntena.addItem(SIN_ANTENA);
            Object elegir = SIN_ANTENA;
            for (MisAntenas.Antena a : MisAntenas.cargar()) {
                cbAntena.addItem(a);
                if (a.id.equals(idAntes)) elegir = a;
            }
            cbAntena.addItem(ABRIR_ANTENAS);
            cbAntena.setSelectedItem(elegir);
        };
        llenarAntenas.run();
        Object[] antenaElegida = {cbAntena.getSelectedItem()};
        cbAntena.addActionListener(ev -> {
            if (ABRIR_ANTENAS.equals(cbAntena.getSelectedItem())) {
                cbAntena.setSelectedItem(antenaElegida[0]);
                SwingUtilities.invokeLater(() -> {
                    MisAntenas.abrir(app, SwingUtilities.getWindowAncestor(cbAntena));
                    llenarAntenas.run();
                    antenaElegida[0] = cbAntena.getSelectedItem();
                });
                return;
            }
            antenaElegida[0] = cbAntena.getSelectedItem();
        });
        cbAntena.setToolTipText("La antena que tienes conectada a esta emisora (Mi Estación → Mis antenas)");

        String[] etiquetas = {"Nombre:", "Modelo:", "Antena:", "Conexión:"};
        JComponent[] campos = {txtNombre, cbModelo, cbAntena, filaCon};
        for (int i = 0; i < 4; i++) {
            g.gridy = i + 1; g.gridx = 0; g.weightx = 0;   // la fila 0 es la de «Buscar mi emisora» (2.47)
            p.add(new JLabel(etiquetas[i]), g);
            g.gridx = 1; g.weightx = 1;
            p.add(campos[i], g);
        }
        g.gridy = 5; g.gridx = 1;
        p.add(huecoCon, g);
        JCheckBox chkActiva = new JCheckBox("Activa (con su propia pestaña junto al MAPA)", actual == null || actual.activa);
        g.gridy = 6; g.gridx = 0; g.gridwidth = 2;
        p.add(chkActiva, g);
        g.gridwidth = 1;
        JLabel nota = new JLabel(" ");
        nota.setFont(new Font("Arial", Font.ITALIC, 12));
        nota.setVerticalAlignment(SwingConstants.TOP);
        nota.setPreferredSize(new Dimension(440, 62));   // sitio fijo para 3 líneas: así no se cortan Aceptar y Cancelar
        Runnable ponerNota = () -> {
            String m = String.valueOf(cbModelo.getSelectedItem());
            boolean puedeDirecta = RigDirecto.admite(m);
            tgDirecta.setEnabled(puedeDirecta);
            tgDirecta.setToolTipText(puedeDirecta ? "Bitácora 26 habla con la emisora por su cable: no hace falta OmniRig"
                    : "La conexión directa llegará más adelante para este modelo. De momento, por OmniRig.");
            boolean puedeRed = RigDirecto.admiteRed(m);   // 2.27
            tgRed.setVisible(puedeRed);
            if (!puedeDirecta && !(puedeRed && tgRed.isSelected())) tgOmni.setSelected(true);
            if (!puedeRed && tgRed.isSelected()) (puedeDirecta ? tgDirecta : tgOmni).setSelected(true);
            cartasCon.show(huecoCon, tgRed.isSelected() ? "R" : tgDirecta.isSelected() ? "D" : "O");
            String ambar = String.format("#%06X", app.TEMA_AMBAR.getRGB() & 0xFFFFFF);
            boolean enPruebas = !m.startsWith("Otra") && !RigDirecto.probada(m);
            String lineaPruebas = enPruebas ? "<br><font color='" + ambar + "'><b>EN PRUEBAS:</b> hecha según el manual, aún sin probar con esta emisora.</font>" : "";
            if (tgRed.isSelected()) {
                nota.setText("<html>Por red: Bitácora 26 habla con la emisora por la WiFi o el cable de red, sin cable USB ni OmniRig."
                        + "<br>Solo un programa puede manejarla por la red a la vez." + lineaPruebas + "</html>");
                return;
            }
            if (tgDirecta.isSelected()) {
                nota.setText("<html>Conexión directa: Bitácora 26 habla con la emisora por su cable, sin OmniRig."
                        + "<br>Ningún otro programa puede tener abierto ese puerto a la vez."
                        + (!RigDirecto.todoModo(m) ? "" : m.contains("817") ? "<br>En la emisora: menú 14 (CAT RATE), con la misma velocidad que aquí."      // 2.49
                        : "<br>En la emisora: menú 019 (CAT RATE), con la misma velocidad que aquí, y menú 020 (CAT/LIN/TUN), en CAT.") + lineaPruebas + "</html>");
                return;
            }
            boolean sinMandos = RigDirecto.esYaesuViejo(m);
            nota.setText(m.startsWith("Otra") ? "Con este modelo solo se controlan la frecuencia y el modo."
                    : "<html>En OmniRig, esta emisora se configura como " + tipoOmniRig(m) + " (o el más parecido de su lista)."
                    + (sinMandos ? "<br>Su CAT solo deja controlar frecuencia y modo (y, según el modelo, VFO, SPLIT y RIT)." : "")
                    + lineaPruebas + "</html>");
        };
        boolean empiezaDirecta = actual == null ? RigDirecto.admite(String.valueOf(cbModelo.getSelectedItem())) : "D".equals(actual.conexion);
        (actual != null && "R".equals(actual.conexion) ? tgRed : empiezaDirecta ? tgDirecta : tgOmni).setSelected(true);
        cbModelo.addActionListener(e -> {
            if (actual == null || actual.baudios <= 0) cbBaud.setSelectedItem(RigDirecto.baudiosDeFabrica(String.valueOf(cbModelo.getSelectedItem())));
            proponerPuerto(cbPuerto, String.valueOf(cbModelo.getSelectedItem()));   // 2.47
            ponerNota.run();
        });
        // 2.47: «Buscar mi emisora»: al añadir, encuentra el puerto y el modelo; al editar, en qué puerto está ahora
        JButton bBuscarE = new JButton("Buscar mi emisora");
        bBuscarE.setFont(bBuscarE.getFont().deriveFont(Font.BOLD));
        JLabel lblBuscarE = new JLabel(actual == null ? "Encuentra el puerto y el modelo (Yaesu y Kenwood)" : "Mira en qué puerto está ahora");
        lblBuscarE.setForeground(new Color(169, 186, 211));
        JPanel filaBuscarE = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        filaBuscarE.add(bBuscarE);
        filaBuscarE.add(Box.createHorizontalStrut(10));
        filaBuscarE.add(lblBuscarE);
        bBuscarE.addActionListener(e -> {
            Color rojo = new Color(255, 120, 110);
            if (actual != null && app.catConectado && RigDirecto.actual != null && emisoraActiva() != null && emisoraActiva().nombre.equals(actual.nombre)) {
                lblProbar.setForeground(rojo);
                lblProbar.setText("✗ Primero desconecta el CAT");
                return;
            }
            java.util.List<EmisoraConfig> otras = cargarEmisoras();
            if (actual != null) otras.removeIf(x -> x.nombre.equals(actual.nombre));
            RigDirecto.Encontrada enc = buscarMiEmisora(SwingUtilities.getWindowAncestor(cbPuerto), actual == null ? null : String.valueOf(cbModelo.getSelectedItem()), otras);
            if (enc == null) return;
            if (enc.modelo() != null) {
                cbModelo.setSelectedItem(enc.modelo());
                if (txtNombre.getText().isBlank()) txtNombre.setText(enc.modelo().substring(enc.modelo().indexOf(' ') + 1).toUpperCase());
            }
            tgDirecta.setSelected(true);
            if (((DefaultComboBoxModel<String>) cbPuerto.getModel()).getIndexOf(enc.com()) < 0) cbPuerto.addItem(enc.com());
            cbPuerto.setSelectedItem(enc.com());
            cbPuerto.putClientProperty("elegido", true);
            cbBaud.setSelectedItem(enc.baudios());
            civHallada[0] = enc.civ();
            ponerNota.run();
            lblProbar.setForeground(enc.modelo() == null ? app.TEMA_AMBAR : VERDE_ENCENDIDO);
            lblProbar.setText((enc.modelo() == null ? "" : "✓ ") + textoEncontrada(enc) + (enc.modelo() == null ? ". Elige tú el modelo." : ""));
        });
        tgDirecta.addActionListener(e -> ponerNota.run());
        tgOmni.addActionListener(e -> ponerNota.run());
        tgRed.addActionListener(e -> ponerNota.run());
        ponerNota.run();
        g.gridy = 7; g.gridx = 0; g.gridwidth = 2;
        p.add(nota, g);
        if (actual == null || RigDirecto.seReconoce(actual.modelo)) { g.gridy = 0; p.add(filaBuscarE, g); }
        while (true) {
            int r = JOptionPane.showConfirmDialog(padre, p, actual == null ? "Añadir emisora" : "Editar emisora",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (r != JOptionPane.OK_OPTION) return null;
            String nombre = txtNombre.getText().trim().replace("|", " ").toUpperCase();
            if (nombre.isEmpty()) {
                JOptionPane.showMessageDialog(padre, "Escribe un nombre para la emisora.");
                continue;
            }
            boolean porRed = tgRed.isSelected() && tgRed.isVisible();   // 2.27
            if (porRed && datosRed.ip.getText().isBlank()) {
                JOptionPane.showMessageDialog(padre, "Escribe la dirección IP de la emisora (o elige otra conexión).");
                continue;
            }
            boolean directa = !porRed && tgDirecta.isSelected() && tgDirecta.isEnabled();
            if (directa && cbPuerto.getSelectedItem() == null) {
                JOptionPane.showMessageDialog(padre, "Elige el puerto COM de la emisora (o la conexión por OmniRig).");
                continue;
            }
            EmisoraConfig nueva = new EmisoraConfig(nombre, String.valueOf(cbModelo.getSelectedItem()), cbRigE.getSelectedIndex() + 1);
            nueva.activa = chkActiva.isSelected();
            nueva.conexion = porRed ? "R" : directa ? "D" : "O";
            nueva.puerto = porRed ? datosRed.direccion() : cbPuerto.getSelectedItem() == null ? "" : cbPuerto.getSelectedItem().toString();
            nueva.baudios = porRed ? 0 : cbBaud.getSelectedItem() == null ? 0 : (Integer) cbBaud.getSelectedItem();
            if (porRed) guardarAccesoRed(nueva, datosRed.usuario.getText(), datosRed.clave());
            guardarCiv(nueva, civHallada[0] >= 0 ? civHallada[0] : actual != null && actual.modelo.equals(nueva.modelo) ? civDe(actual.nombre) : 0);   // 2.49
            // La antena se apunta aparte (EMISORA_ANTENA_<nombre>), así la lista de emisoras no cambia de forma
            Object an = cbAntena.getSelectedItem();
            if (actual != null && !actual.nombre.equals(nombre)) MisAntenas.ponerAntenaDeEmisora(actual.nombre, "");
            MisAntenas.ponerAntenaDeEmisora(nombre, an instanceof MisAntenas.Antena a ? a.id : "");
            return nueva;
        }
    }

    // ---------------------------------------------------------------- 2.27: conexión por red (WiFi o cable de red)
    /** Los datos de la conexión por red y su botón «Probar». */
    final class DatosRed {
        final JTextField ip = new JTextField(14), puerto = new JTextField(String.valueOf(IcomRed.PUERTO_DE_FABRICA), 6), usuario = new JTextField(12);
        final JPasswordField clave = new JPasswordField(12);
        final JButton probar = new JButton("Probar por la red");
        final JTextArea resultado = new JTextArea(" ");
        final JPanel panel = new JPanel(new GridBagLayout());
        volatile boolean bien = false;
        String direccion() { return ip.getText().trim() + ":" + puertoNum(); }
        int puertoNum() { try { return Integer.parseInt(puerto.getText().trim()); } catch (Exception e) { return IcomRed.PUERTO_DE_FABRICA; } }
        String clave() { return new String(clave.getPassword()); }
    }

    /** El panel de la conexión por red. modelo: el modelo elegido en la ventana (para probar). */
    DatosRed panelRed(EmisoraConfig actual, java.util.function.Supplier<String> modelo) {
        DatosRed d = new DatosRed();
        if (actual != null && "R".equals(actual.conexion)) {
            d.ip.setText(actual.ipRed());
            d.puerto.setText(String.valueOf(actual.puertoRed()));
            d.usuario.setText(usuarioRed(actual));
            d.clave.setText(contrasenaRed(actual));
        }
        d.resultado.setFont(new Font("Dialog", Font.BOLD, 12));
        d.resultado.setLineWrap(true);
        d.resultado.setWrapStyleWord(true);
        d.resultado.setEditable(false);
        d.resultado.setFocusable(false);
        d.resultado.setOpaque(false);
        d.resultado.setBorder(null);
        d.resultado.setPreferredSize(new Dimension(430, 50));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(2, 0, 2, 6);
        g.anchor = GridBagConstraints.WEST;
        g.gridy = 0;
        d.panel.add(new JLabel("IP de la emisora:"), g); d.panel.add(d.ip, g); d.panel.add(new JLabel("Puerto:"), g); d.panel.add(d.puerto, g);
        g.gridy = 1;
        d.panel.add(new JLabel("Usuario:"), g); d.panel.add(d.usuario, g); d.panel.add(new JLabel("Contraseña:"), g); d.panel.add(d.clave, g);
        g.gridy = 2; g.gridx = 0; g.gridwidth = 4;
        JLabel ayuda = new JLabel("<html><div style='width:430px'><font color='#9aa5b5'>En la emisora, activa la conexión por red y mira su dirección IP "
                + "(Icom: su menú WLAN / red; Xiegu X6100: SYSTEM SETTING → WFSERVER → START). Usuario y contraseña: los que tenga la emisora "
                + "en su menú de red («Network User»); en la X6100, déjalos vacíos. El puerto normal es " + IcomRed.PUERTO_DE_FABRICA + ".</font></div></html>");
        d.panel.add(ayuda, g);
        g.gridy = 3;
        JPanel filaP = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        filaP.add(d.probar);
        d.panel.add(filaP, g);
        g.gridy = 4;
        d.panel.add(d.resultado, g);
        d.probar.addActionListener(ev -> {
            if (d.ip.getText().isBlank()) { d.resultado.setForeground(new Color(255, 120, 110)); d.resultado.setText("✗ Escribe la IP de la emisora"); return; }
            if (app.catConectado && RigDirecto.actual != null) { d.resultado.setForeground(new Color(255, 120, 110)); d.resultado.setText("✗ Primero desconecta el CAT"); return; }
            String mod = modelo.get(), ip = d.ip.getText().trim(), us = d.usuario.getText().trim(), cl = d.clave();
            int pu = d.puertoNum();
            d.probar.setEnabled(false);
            d.resultado.setForeground(app.TEMA_TEXTO);
            d.resultado.setText("Buscando la emisora en " + ip + "…");
            Thread t = new Thread(() -> {
                String res;
                boolean ok = false;
                try {
                    long f = RigDirecto.probarRed(mod, ip, pu, us, cl, txt -> SwingUtilities.invokeLater(() -> d.resultado.setText(txt)));
                    ok = true;
                    res = "✓ Funciona por la red: leo " + String.format(java.util.Locale.GERMANY, "%,d", f) + " Hz";
                } catch (Exception ex) {
                    res = "✗ " + ex.getMessage();
                }
                final String fr = res;
                final boolean fok = ok;
                SwingUtilities.invokeLater(() -> {
                    d.bien = fok;
                    d.probar.setEnabled(true);
                    d.resultado.setForeground(fok ? VERDE_ENCENDIDO : new Color(255, 120, 110));
                    d.resultado.setText(fr);
                    d.resultado.setToolTipText(fok ? null : fr);
                });
            }, "ProbarEmisoraRed");
            t.setDaemon(true);
            t.start();
        });
        return d;
    }

    /** Guarda cuál es la emisora en uso, pone su Rig y monta los mandos de la pestaña EMISORA para ella. */
    private void aplicarEmisoraActiva(Component padre, int indice, EmisoraConfig e) {
        boolean cambiaRig = e != null && e.rig != app.rigSeleccionado;
        boolean cambiaConexion = e != null && app.catConectado && !firmaConexion(e).equals(firmaCatConectado);
        if (cambiaRig || cambiaConexion) {
            app.rigSeleccionado = e.rig;
            LibroGuardiaUI.ConfigApp.putInt("RIG_SELECCIONADO", e.rig);
            registroCat("Cambio de emisora: " + e.nombre + " (" + e.modelo + ") -> " + (e.directa() ? "directa por " + e.puerto : "Rig " + e.rig));
            // Primero se suelta la emisora anterior (deja de recibir preguntas) y DESPUÉS se montan los
            // mandos de la nueva: así a la anterior nunca le llegan órdenes que no son suyas
            if (app.catConectado) reconectarCat(!e.directa());
        }
        guardarEmisoraActiva(indice);
        reconstruirPanelEmisora();
        if (cambiaRig) app.actualizarEstado();
        if (lblModeloEmisora != null) lblModeloEmisora.setText("");
    }

    /** Desconecta el CAT y, cuando ha terminado, lo vuelve a conectar (al Rig que esté elegido ahora). */
    private void reconectarCat(boolean conOmniRig) {
        if (!app.catConectado) return;
        ordenesCat.clear();   // nada pendiente para la emisora anterior
        reconectandoCat = true;   // las pestañas siguen a la vista mientras se cambia de emisora
        // Mientras se cambia de emisora se mantiene OmniRig abierto. Si no, al soltar la emisora anterior
        // OmniRig se cierra y al volver a abrirse saluda otra vez a TODAS las emisoras (la Kenwood pitaba)
        // y tarda unos segundos en estar listo.
        java.util.concurrent.CountDownLatch omniListo = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch soltarOmni = new java.util.concurrent.CountDownLatch(1);
        Thread mantener = new Thread(() -> {
            if (!conOmniRig) { omniListo.countDown(); return; }   // la nueva va directa: no hace falta OmniRig
            ComThread.InitMTA();
            ActiveXComponent omni = null;
            try {
                omni = new ActiveXComponent(idOmniRig());
                omniListo.countDown();
                soltarOmni.await(20, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Throwable ex) {
                registroCat("No se pudo mantener OmniRig abierto durante el cambio: " + ex);
            } finally {
                omniListo.countDown();
                if (omni != null) try { omni.safeRelease(); } catch (Throwable ignored) { }
                ComThread.Release();
            }
        }, "MantenerOmniRig");
        mantener.setDaemon(true);
        mantener.start();
        try { omniListo.await(3, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        Thread anterior = app.hiloCat;
        app.alternarConexionCat();   // desconectar
        modeloRig = null;
        Thread espera = new Thread(() -> {
            try { if (anterior != null) anterior.join(3000); Thread.sleep(400); } catch (InterruptedException ignored) { }
            SwingUtilities.invokeLater(() -> { if (!app.catConectado && !app.conectandoCat) app.alternarConexionCat(); });   // conectar
            try { Thread.sleep(3000); } catch (InterruptedException ignored) { }
            soltarOmni.countDown();   // la conexión nueva ya tiene OmniRig abierto
            try { Thread.sleep(3000); } catch (InterruptedException ignored) { }
            for (int k = 0; k < 100 && app.conectandoCat; k++) try { Thread.sleep(200); } catch (InterruptedException ignored) { }   // 2.48: si aún está buscando una que conteste
            SwingUtilities.invokeLater(() -> {
                reconectandoCat = false;
                if (!app.catConectado) rehacerPestanasEmisora();   // no se pudo conectar: fuera pestañas
            });
        }, "ReconectarCat");
        espera.setDaemon(true);
        espera.start();
    }

    private volatile boolean reconectandoCat = false;

    // ---- Pestañas de emisora (una por cada emisora activa) ----
    private JPanel pestanasEmisoras;
    private ButtonGroup grupoPestanasDerecha;
    private final java.util.List<JToggleButton> togglesEmisora = new ArrayList<>();

    private void estiloPestana(JToggleButton t) {
        t.setFont(new Font("Arial", Font.BOLD, 13));
        t.setFocusable(false);
        t.setContentAreaFilled(false);
        t.setOpaque(true);
        t.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 1, 0, 1, app.TEMA_LINEA),
                BorderFactory.createEmptyBorder(4, 16, 4, 16)));
        Runnable pintar = () -> {
            t.setBackground(t.isSelected() ? app.TEMA_CAMPO : app.TEMA_FONDO_2);
            t.setForeground(t.isSelected() ? app.TEMA_AMBAR : app.TEMA_TEXTO);
        };
        t.addItemListener(e -> pintar.run());
        pintar.run();
    }

    /** Pone una pestaña por cada emisora activa (o una sola "EMISORA" si no hay ninguna configurada). */
    private void rehacerPestanasEmisora() {
        if (pestanasEmisoras == null || grupoPestanasDerecha == null) return;
        boolean seVeiaEmisora = panelEmisoraActual != null && panelEmisoraActual.isVisible();
        for (JToggleButton t : togglesEmisora) grupoPestanasDerecha.remove(t);
        togglesEmisora.clear();
        pestanasEmisoras.removeAll();
        java.util.List<EmisoraConfig> lista = cargarEmisoras();
        int enUso = LibroGuardiaUI.ConfigApp.getInt("EMISORA_ACTIVA", -1);
        java.util.List<Integer> activas = new ArrayList<>();
        for (int i = 0; i < lista.size(); i++) if (lista.get(i).activa) activas.add(i);
        boolean mostrarPestanas = app.catConectado || reconectandoCat;   // sin CAT no hay pestañas de emisora
        // Si la emisora en uso ya no está activa, se pasa a la primera activa
        if (!activas.isEmpty() && !activas.contains(enUso)) {
            enUso = activas.get(0);
            aplicarEmisoraActiva(app, enUso, lista.get(enUso));
        }
        JToggleButton elegido = null;
        if (activas.isEmpty() || !mostrarPestanas) {
            // Sin emisoras configuradas y activas, o sin CAT, no hay pestaña de emisora
        } else {
            for (int i : activas) {
                EmisoraConfig em = lista.get(i);
                JToggleButton t = new JToggleButton(em.nombre);
                estiloPestana(t);
                t.setToolTipText(em.modelo + (em.directa() ? " · directa por " + em.puerto : " · Rig " + em.rig + " de OmniRig"));
                final int indice = i;
                t.putClientProperty("indice", i);   // 2.48
                t.addActionListener(e -> seleccionarPestanaEmisora(indice));
                togglesEmisora.add(t);
                if (i == enUso) elegido = t;
            }
        }
        for (JToggleButton t : togglesEmisora) {
            grupoPestanasDerecha.add(t);
            t.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(1, 1, 0, 1, app.TEMA_LINEA),
                    BorderFactory.createEmptyBorder(4, 9, 4, 9)));
            Dimension pref = t.getPreferredSize();
            t.setMaximumSize(pref);
            t.setMinimumSize(new Dimension(40, pref.height));
            if (pestanasEmisoras.getComponentCount() > 0) pestanasEmisoras.add(Box.createHorizontalStrut(3));
            pestanasEmisoras.add(t);
        }
        pestanasEmisoras.add(Box.createHorizontalGlue());
        if (seVeiaEmisora && elegido != null && mostrarPestanas) elegido.setSelected(true);
        else if (seVeiaEmisora && tabMapa != null) { tabMapa.setSelected(true); cartasDerecha.show(contenidoDerecha, "MAPA"); }
        pestanasEmisoras.revalidate();
        pestanasEmisoras.repaint();
    }

    /** 2.28: «Usar» en Configurar audio: pasa a usar esta emisora (como al pulsar su pestaña, sin cambiar lo que se ve). alAcabar: true si ha podido ser. */
    void usarEmisora(Component padre, EmisoraConfig e, java.util.function.Consumer<Boolean> alAcabar) {
        java.util.List<EmisoraConfig> lista = cargarEmisoras();
        for (int i = 0; i < lista.size(); i++) {
            if (!lista.get(i).nombre.equals(e.nombre)) continue;
            int n = i;
            if (!sePuedeMirarAntes(n, lista.get(n))) { usarla(n); alAcabar.accept(true); return; }
            mirarSiContesta(padre, lista.get(n), si -> { if (si) usarla(n); alAcabar.accept(si); });   // 2.48
            return;
        }
        alAcabar.accept(false);
    }
    private void usarla(int indice) {
        aplicarEmisoraActiva(app, indice, cargarEmisoras().get(indice));
        rehacerPestanasEmisora();
    }

    /** Al pulsar la pestaña de una emisora: se pasa a comunicar con ella y se ven sus mandos. */
    private void seleccionarPestanaEmisora(int indice) {
        java.util.List<EmisoraConfig> lista = cargarEmisoras();
        if (indice < 0 || indice >= lista.size()) return;
        intentoCambio++;   // 2.48: si se estaba buscando otra, ya no
        EmisoraConfig pulsada = lista.get(indice);
        if (!sePuedeMirarAntes(indice, pulsada)) { cambiarDeEmisora(indice, lista); return; }
        // 2.48: primero se mira si contesta; la de ahora no se suelta hasta entonces
        boolean seVeiaEmisora = panelEmisoraActual != null && panelEmisoraActual.isVisible();
        lblBuscando.setText("<html><div style='text-align:center'>Buscando la <b>" + pulsada.nombre + "</b><br>por " + pulsada.donde() + "…</div></html>");
        cartasDerecha.show(contenidoDerecha, "BUSCANDO");
        mirarSiContesta(app, pulsada, si -> {
            boolean seSigueMirando = lblBuscando.isVisible();   // false si mientras tanto se ha ido al MAPA
            if (!si) { if (seSigueMirando) verPestanaEnUso(seVeiaEmisora); return; }
            cambiarDeEmisora(indice, cargarEmisoras());
            if (!seSigueMirando) { tabMapa.setSelected(true); cartasDerecha.show(contenidoDerecha, "MAPA"); }
        });
    }

    /** Pasa a la emisora de esa pestaña y enseña sus mandos. */
    private void cambiarDeEmisora(int indice, java.util.List<EmisoraConfig> lista) {
        if (indice != LibroGuardiaUI.ConfigApp.getInt("EMISORA_ACTIVA", -1) || lista.get(indice).rig != app.rigSeleccionado) {
            aplicarEmisoraActiva(app, indice, lista.get(indice));
            // 2.29: con la cascada abierta, la primera vez con esta emisora sale Configurar cascada
            EmisoraConfig nueva = lista.get(indice);
            if (panelCascada != null && panelCascada.isVisible() && app.catConectado && !cascadaConfigurada(nueva) && !dialogoCascadaAbierto)   // 2.39
                SwingUtilities.invokeLater(() -> { if (!dialogoCascadaAbierto) abrirDialogoCascada(true); });
        }
        cartasDerecha.show(contenidoDerecha, "EMISORA");
    }

    // ============= 2.48: SE CONECTA A LA EMISORA QUE ESTÁ ENCENDIDA Y CONTESTA =============
    // Javier, 24-dic-2026: al pinchar en la pestaña de la TS-870, que estaba apagada, se perdía la FT-891, que funcionaba, y se quedaba
    // elegida la apagada. Ahora la que funciona no se suelta hasta que la otra contesta; y al conectar, si la elegida no contesta, se
    // prueban las demás emisoras activas (con conexión directa) y se queda la que conteste.

    /** Cómo ha acabado la conexión: la que contesta y de qué emisora es. Si rig es null, por qué no ha podido ser (una línea por emisora probada). */
    record Conexion(EmisoraConfig em, RigDirecto rig, java.util.List<String> fallos) { }

    private volatile int intentoCambio = 0;
    private volatile String ultimaBuena = "";          // la última que ha funcionado: es la primera que se prueba si falla la elegida
    private RigDirecto preparada;                      // conexión ya abierta y contestando, lista para usarla
    private String preparadaDe = "";
    private JLabel lblBuscando;

    private static RigDirecto abrirConexion(EmisoraConfig e, java.util.function.Consumer<String> avance) throws Exception {
        RigDirecto.AVISOS = !"NO".equalsIgnoreCase(LibroGuardiaUI.ConfigApp.get("CAT_AVISOS", "SI"));   // 2.47
        return e.red() ? RigDirecto.abrirRed(e.modelo, e.ipRed(), e.puertoRed(), usuarioRed(e), contrasenaRed(e), t -> avance.accept("Red: " + t), civDe(e.nombre), c -> guardarCiv(e, c))
                : RigDirecto.abrir(e.modelo, e.puerto, e.baudios, civDe(e.nombre), c -> guardarCiv(e, c));
    }

    /** ¿Contesta? Espera como mucho «ms» (una emisora encendida contesta en menos de medio segundo). */
    private static boolean esperar(RigDirecto r, long ms, java.util.function.BooleanSupplier seguir) {
        long fin = System.currentTimeMillis() + ms;
        while (seguir.getAsBoolean()) {
            if (r.contesta()) return true;
            if (System.currentTimeMillis() > fin) return false;
            try { Thread.sleep(40); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
        }
        return false;
    }

    /** Abre la conexión con esta emisora y espera a que conteste. Devuelve la conexión, ya contestando; o null (y suelta el puerto). */
    private static RigDirecto siContesta(EmisoraConfig e, long ms, java.util.function.BooleanSupplier seguir, String[] porque) {
        RigDirecto r = null;
        try {
            r = abrirConexion(e, t -> { });
            if (esperar(r, ms, seguir)) return r;
            porque[0] = "no contesta";
        } catch (Throwable ex) {
            porque[0] = ex.getMessage() == null ? ex.toString() : ex.getMessage();
        }
        if (seguir.getAsBoolean()) registroCat("CAT directo: la " + e.nombre + " (" + e.modelo + ") por " + e.donde() + ": " + porque[0]);
        if (r != null) r.soltar();
        return null;
    }

    private static java.util.List<String> copia(java.util.List<String> l) { synchronized (l) { return new ArrayList<>(l); } }

    private static String lineaDeFallo(EmisoraConfig e, String porque) { return e.nombre + " (" + (e.red() ? "red" : e.puerto) + "): " + porque; }

    /** Las demás emisoras activas con conexión directa; primero, la última que funcionó. */
    private java.util.List<EmisoraConfig> otrasParaProbar(EmisoraConfig pedida) {
        java.util.List<EmisoraConfig> r = new ArrayList<>();
        for (EmisoraConfig e : cargarEmisoras()) if (e.activa && e.directa() && !firmaConexion(e).equals(firmaConexion(pedida))) r.add(e);
        r.sort(java.util.Comparator.comparing(e -> !e.nombre.equals(ultimaBuena)));
        return r;
    }

    /**
     * Conecta con la emisora pedida y, si no contesta (apagada, sin cable…), con la primera de las demás que lo haga. Lo llama el hilo del CAT.
     * Con una sola emisora, todo es como siempre: se la espera 5 segundos (10 al abrir el programa).
     */
    Conexion conectarConLaQueConteste(EmisoraConfig pedida, boolean automatica, java.util.function.BooleanSupplier seguir, java.util.function.Consumer<String> avance) {
        RigDirecto lista = tomarPreparada(pedida);
        if (lista != null) { ultimaBuena = pedida.nombre; return new Conexion(pedida, lista, java.util.List.of()); }
        java.util.List<EmisoraConfig> otras = otrasParaProbar(pedida);
        java.util.List<String> fallos = java.util.Collections.synchronizedList(new ArrayList<>());
        RigDirecto suya = null;
        String porque = "no contesta";
        try {
            suya = abrirConexion(pedida, avance);
        } catch (Throwable ex) {
            porque = ex.getMessage() == null ? ex.toString() : ex.getMessage();
            registroCat("CAT directo: no se pudo conectar con la " + pedida.nombre + " por " + pedida.donde() + ": " + porque);
        }
        long fin = System.currentTimeMillis() + (automatica ? 10_000 : 5_000);
        if (suya != null && esperar(suya, otras.isEmpty() ? fin - System.currentTimeMillis() : 1200, seguir)) {
            ultimaBuena = pedida.nombre;
            return new Conexion(pedida, suya, copia(fallos));
        }
        fallos.add(lineaDeFallo(pedida, porque));
        if (otras.isEmpty() || !seguir.getAsBoolean()) {
            if (suya != null) suya.soltar();
            return new Conexion(pedida, null, copia(fallos));
        }
        // Las demás, todas a la vez (cada puerto por su lado), sin dejar de escuchar a la pedida por si solo iba despacio
        registroCat("CAT directo: la " + pedida.nombre + " no contesta; se prueban las demás: " + otras.stream().map(e -> e.nombre).toList());
        avance.accept("La " + pedida.nombre + " no contesta. Buscando otra emisora encendida…");
        Map<String, java.util.List<EmisoraConfig>> porPuerto = new java.util.LinkedHashMap<>(), luego = new java.util.LinkedHashMap<>();
        for (EmisoraConfig e : otras) (suya != null && e.puerto.equalsIgnoreCase(pedida.puerto) ? luego : porPuerto).computeIfAbsent(e.puerto.toUpperCase(), k -> new ArrayList<>()).add(e);
        Conexion otra = probarALaVez(new ArrayList<>(porPuerto.values()), suya, fin, seguir, fallos);
        if (otra == null && suya != null && suya.contesta()) otra = new Conexion(pedida, suya, copia(fallos));
        if (suya != null && (otra == null || otra.rig() != suya)) suya.soltar();
        if (otra == null && !luego.isEmpty() && seguir.getAsBoolean()) {   // las que van en el mismo cable que la pedida, cuando ya está libre
            try { Thread.sleep(300); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            otra = probarALaVez(new ArrayList<>(luego.values()), null, 0, seguir, fallos);
        }
        if (otra != null) ultimaBuena = otra.em().nombre;
        return otra != null ? otra : new Conexion(pedida, null, copia(fallos));
    }

    /** Prueba varias a la vez (un hilo por puerto). Devuelve la que contesta (si son varias, la que va antes en la lista), «suya» si contesta ella, o null. */
    private static Conexion probarALaVez(java.util.List<java.util.List<EmisoraConfig>> puertos, RigDirecto suya, long finSuya, java.util.function.BooleanSupplier seguir,
                                         java.util.List<String> fallos) {
        java.util.concurrent.atomic.AtomicBoolean basta = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicReferenceArray<Conexion> bien = new java.util.concurrent.atomic.AtomicReferenceArray<>(puertos.size());
        java.util.concurrent.atomic.AtomicIntegerArray hecho = new java.util.concurrent.atomic.AtomicIntegerArray(puertos.size());
        java.util.function.BooleanSupplier sigue = () -> !basta.get() && seguir.getAsBoolean();
        for (int k = 0; k < puertos.size(); k++) {
            int n = k;
            Thread t = new Thread(() -> {
                try {
                    for (EmisoraConfig e : puertos.get(n)) {
                        if (!sigue.getAsBoolean()) return;
                        String[] pq = {""};
                        RigDirecto r = siContesta(e, 2500, sigue, pq);
                        if (r == null) { fallos.add(lineaDeFallo(e, pq[0])); continue; }
                        synchronized (basta) {
                            if (!basta.get()) { bien.set(n, new Conexion(e, r, copia(fallos))); return; }
                        }
                        r.cerrar();   // ya no hacía falta
                        return;
                    }
                } finally { hecho.set(n, 1); }
            }, "ProbarEmisora-" + puertos.get(n).get(0).puerto);
            t.setDaemon(true);
            t.start();
        }
        Conexion elegida = null;
        long primera = 0, tope = System.currentTimeMillis() + 12_000;   // por si alguna se queda sin decir ni que sí ni que no (por red)
        boolean mia = false;
        while (seguir.getAsBoolean() && elegida == null && !mia) {
            if (suya != null && suya.contesta()) { mia = true; break; }
            boolean todas = true;
            for (int k = 0; k < puertos.size() && elegida == null; k++) {
                Conexion c = bien.get(k);
                if (c != null) { if (primera == 0) primera = System.currentTimeMillis(); elegida = c; }
                else if (hecho.get(k) == 0) {
                    todas = false;
                    if (primera == 0 || System.currentTimeMillis() - primera < 700) break;   // una que va antes todavía puede contestar
                }
            }
            if (elegida == null) for (int k = 0; k < puertos.size(); k++) if (bien.get(k) != null && primera == 0) primera = System.currentTimeMillis();
            if (elegida != null || System.currentTimeMillis() > tope || todas && (suya == null || System.currentTimeMillis() > finSuya)) break;
            try { Thread.sleep(40); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
        synchronized (basta) { basta.set(true); }
        for (int k = 0; k < puertos.size(); k++) {   // las que también contestaban, se cierran
            Conexion c = bien.get(k);
            if (c != null && c != elegida) cerrarAparte(c.rig());
        }
        return elegida;
    }

    private static void cerrarAparte(RigDirecto r) {
        Thread t = new Thread(r::cerrar, "CerrarEmisora");
        t.setDaemon(true);
        t.start();
    }

    /** Se va a conectar por OmniRig: la que se había dejado preparada ya no hace falta. */
    synchronized void olvidarPreparada() {
        if (preparada != null) cerrarAparte(preparada);
        preparada = null;
    }
    private synchronized RigDirecto tomarPreparada(EmisoraConfig e) {
        RigDirecto r = preparada;
        preparada = null;
        if (r == null) return null;
        if (preparadaDe.equals(firmaConexion(e)) && r.contesta()) return r;
        cerrarAparte(r);
        return null;
    }
    private synchronized void dejarPreparada(EmisoraConfig e, RigDirecto r) {
        if (preparada != null) cerrarAparte(preparada);
        preparada = r;
        preparadaDe = firmaConexion(e);
    }

    /** ¿Se puede mirar si la otra contesta sin soltar la de ahora? Con el CAT conectado y cada una en su cable. */
    private boolean sePuedeMirarAntes(int indice, EmisoraConfig nueva) {
        EmisoraConfig enUso = emisoraActiva();
        return app.catConectado && indice != LibroGuardiaUI.ConfigApp.getInt("EMISORA_ACTIVA", -1) && enUso != null && enUso.directa() && nueva.directa()
                && !nueva.puerto.equalsIgnoreCase(enUso.puerto);
    }

    /**
     * Mira si la otra emisora contesta, sin soltar la que se usa. Si contesta, su conexión queda preparada (la coge conectarConLaQueConteste).
     * Si no, se dice, y se sigue con la de ahora. Si mientras tanto se pulsa otra pestaña o se desconecta el CAT, no se dice nada.
     */
    private void mirarSiContesta(Component padre, EmisoraConfig nueva, java.util.function.Consumer<Boolean> luego) {
        int intento = ++intentoCambio, sesion = sesionCat;
        EmisoraConfig deAhora = emisoraActiva();
        java.util.function.BooleanSupplier seguir = () -> intento == intentoCambio && sesion == sesionCat && app.catConectado;
        Thread t = new Thread(() -> {
            String[] porque = {""};
            RigDirecto r = siContesta(nueva, 2500, seguir, porque);
            SwingUtilities.invokeLater(() -> {
                if (!seguir.getAsBoolean()) {
                    if (r != null) cerrarAparte(r);
                    if (intento == intentoCambio) luego.accept(false);
                    return;
                }
                if (r != null) { dejarPreparada(nueva, r); luego.accept(true); return; }
                luego.accept(false);
                Object[] op = {"Aceptar", "Enviar informe del fallo"};
                int q = JOptionPane.showOptionDialog(padre, (porque[0].equals("no contesta") ? "La " + nueva.nombre + " no contesta.\n¿Está encendida y con el cable puesto?"
                                : "La " + nueva.nombre + " no contesta:\n" + porque[0] + ".") + "\n\nSigues conectado a la " + (deAhora == null ? "de antes" : deAhora.nombre) + ".",
                        nueva.nombre, JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, op, op[0]);
                if (q == 1) Registro.enviarAMano(padre, "La " + nueva.nombre + " no contesta: " + porque[0] + ".\n");
            });
        }, "ComprobarEmisora");
        t.setDaemon(true);
        t.start();
    }

    /** Vuelve a la pestaña de la emisora que se usa (o al mapa, si es lo que se veía). */
    private void verPestanaEnUso(boolean emisora) {
        int enUso = LibroGuardiaUI.ConfigApp.getInt("EMISORA_ACTIVA", -1);
        for (JToggleButton t : togglesEmisora) if (emisora && Integer.valueOf(enUso).equals(t.getClientProperty("indice"))) {
            t.setSelected(true);
            cartasDerecha.show(contenidoDerecha, "EMISORA");
            return;
        }
        tabMapa.setSelected(true);
        cartasDerecha.show(contenidoDerecha, "MAPA");
    }

    /** Pasa a ser esta la emisora que se usa (la conexión ya está hecha): se guarda y se montan sus mandos y su pestaña. */
    void quedarseCon(EmisoraConfig e) {
        java.util.List<EmisoraConfig> lista = cargarEmisoras();
        for (int i = 0; i < lista.size(); i++) {
            if (!lista.get(i).nombre.equals(e.nombre) || !firmaConexion(lista.get(i)).equals(firmaConexion(e))) continue;
            app.rigSeleccionado = e.rig;
            LibroGuardiaUI.ConfigApp.putInt("RIG_SELECCIONADO", e.rig);
            guardarEmisoraActiva(i);
            reconstruirPanelEmisora();
            rehacerPestanasEmisora();
            if (lblModeloEmisora != null) lblModeloEmisora.setText("");
            if (alCambiarEnUso != null) alCambiarEnUso.run();
            return;
        }
    }
    private Runnable alCambiarEnUso;   // la ventana «Mis emisoras», mientras está abierta

    /** Se ha conectado a otra porque la elegida no contestaba: que se vea también arriba, junto a BANDA. */
    void avisarOtraEmisora(EmisoraConfig pedida, EmisoraConfig conectada) { avisoCtrl("La " + pedida.nombre + " no contesta: conectada la " + conectada.nombre); }

    // ======================= CONTROL DE LA EMISORA (OmniRig) =======================
    // Valores de OmniRig (los mismos en la v1 y en la v2)
    private static final int PM_VFOA = 0x800, PM_VFOB = 0x1000, PM_VFOEQUAL = 0x2000, PM_VFOSWAP = 0x4000;
    private static final int PM_VFOAA = 0x80, PM_VFOAB = 0x100, PM_VFOBA = 0x200, PM_VFOBB = 0x400;
    private static final int PM_SPLITON = 0x8000, PM_SPLITOFF = 0x10000;
    private static final int PM_RITON = 0x20000, PM_RITOFF = 0x40000, PM_XITON = 0x80000, PM_XITOFF = 0x100000;
    private static final int PM_CW_U = 0x800000, PM_SSB_U = 0x2000000, PM_SSB_L = 0x4000000, PM_AM = 0x20000000, PM_FM = 0x40000000;

    /** Órdenes pendientes para la emisora. Se ejecutan dentro del hilo del CAT (el único que habla con OmniRig). */
    final java.util.concurrent.ConcurrentLinkedQueue<java.util.function.Consumer<RigCat>> ordenesCat =
            new java.util.concurrent.ConcurrentLinkedQueue<>();
    JPanel panelControlEmisora;
    private JLabel lblCtrlEstado;

    void procesarOrdenesCat(RigCat rig) {
        if (barrido.enMarcha() && !ordenesCat.isEmpty() && !barrido.pararYEsperar()) return;   // 2.49: primero, que vuelva a su frecuencia
        java.util.function.Consumer<RigCat> orden;
        while ((orden = ordenesCat.poll()) != null) {
            try {
                orden.accept(rig);
            } catch (Exception ex) {
                String msg = ex.getMessage();
                SwingUtilities.invokeLater(() -> {
                    if (lblCtrlEstado != null) { lblCtrlEstado.setForeground(new Color(255, 120, 120)); lblCtrlEstado.setText("No aceptada: " + msg); }
                });
            }
        }
    }

    /** Pone una orden en la cola (solo si el CAT está conectado). */
    void enviarOrden(String descripcion, java.util.function.Consumer<RigCat> orden) {
        if (!app.catConectado) {
            JOptionPane.showMessageDialog(app,
                    "Primero pulsa \"Conectar CAT\".", "CAT desconectado", JOptionPane.WARNING_MESSAGE);
            return;
        }
        ordenesCat.add(orden);
        if (lblCtrlEstado != null) { lblCtrlEstado.setForeground(new Color(140, 230, 140)); lblCtrlEstado.setText("✓ " + descripcion); }
    }

    private void ordenPropiedad(String descripcion, String propiedad, int valor) {
        enviarOrden(descripcion, rig -> rig.put(propiedad, valor));
    }

    /** Modelo de emisora que dice OmniRig (por ejemplo "TS-870"). Se lee una vez al conectar. */
    private volatile String modeloRig = null;
    private volatile String modoActualCtrl = "";
    /** 2.51: el modo con el que se han preparado los mandos del filtro: como modoActualCtrl, pero también «DATA», «DATA-L» y «CW-R». */
    private volatile String modoFiltros = "";
    private JToggleButton tgSplit, tgRit, tgXit;

    /** Lee VFO, split, RIT y XIT para mostrarlos en el panel de control. */
    void leerEstadoParaControl(RigCat rig, double freqHz, int modo) {
        // Al conectar, OmniRig puede decir "NONE" unos instantes: se vuelve a preguntar hasta que da el modelo
        if (modeloRig == null || modeloRig.isEmpty() || "NONE".equalsIgnoreCase(modeloRig.trim())) {
            try { modeloRig = rig.getTexto("RigType"); } catch (Exception ex) { modeloRig = ""; }
        }
        String vfo = "";
        boolean split = false, rit = false, xit = false;
        int off = 0;
        try {
            int v = rig.getInt("Vfo");
            vfo = (v == PM_VFOA || v == PM_VFOAA || v == PM_VFOAB) ? "VFO A" : (v == PM_VFOB || v == PM_VFOBB || v == PM_VFOBA) ? "VFO B" : "";
        } catch (Exception ignored) { }
        try { split = rig.getInt("Split") == PM_SPLITON; } catch (Exception ignored) { }
        try { rit = rig.getInt("Rit") == PM_RITON; } catch (Exception ignored) { }
        try { xit = rig.getInt("Xit") == PM_XITON; } catch (Exception ignored) { }
        try { off = rig.getInt("RitOffset"); } catch (Exception ignored) { }
        String m = app.convertirModoOmniRig(modo);
        leerOtroVfo(rig, vfo, Math.round(freqHz), m);   // 2.46
        final boolean fSplit = split, fRit = rit, fXit = xit;
        final int fOff = off;
        final String fVfo = vfo;
        SwingUtilities.invokeLater(() -> {
            if (!esFt891EnUso()) {   // la FT-891 los lee con sus propias órdenes (ST y CF0)
                if (fVfo.equals("VFO A") || fVfo.equals("VFO B")) marcarVfo(fVfo.equals("VFO B"));
                if (tgSplit != null) tgSplit.setSelected(fSplit);
                if (tgRit != null) tgRit.setSelected(fRit);
                if (tgXit != null) tgXit.setSelected(fXit);
            }
            // La casilla del desplazamiento sigue a la emisora, salvo mientras el usuario la está cambiando
            if (spOffsetRit != null && System.currentTimeMillis() - ultimoCambioOffsetMs > 3000
                    && !Integer.valueOf(fOff).equals(spOffsetRit.getValue())) {
                actualizandoOffsetDesdeEmisora = true;
                spOffsetRit.setValue(fOff);
                actualizandoOffsetDesdeEmisora = false;
            }
            String mf = m.isEmpty() ? nombreModo(modo) : m;   // 2.51
            if (!m.equals(modoActualCtrl) || !mf.equals(modoFiltros)) {
                modoActualCtrl = m;
                modoFiltros = mf;
                cargarFiltrosSegunModo();
            }
        });
    }

    /** Botón pequeño para el panel de control. */
    JButton botonCtrl(String texto) {
        JButton b = new JButton(texto);
        estiloCtrl(b);
        return b;
    }

    private void estiloCtrl(AbstractButton b) {
        b.setUI(new BotonEmisoraUI());
        b.setFont(new Font("Arial", Font.BOLD, 13));
        b.setMargin(new Insets(2, 3, 2, 3));
        b.setFocusable(false);
    }

    /** Botón que se queda pulsado (encendido/apagado). Encendido = letras verdes. */
    private JToggleButton toggleCtrl(String texto) {
        JToggleButton t = new JToggleButton(texto);
        estiloCtrl(t);
        t.addItemListener(e -> t.setForeground(t.isSelected() ? VERDE_ENCENDIDO : UIManager.getColor("Button.foreground")));
        return t;
    }

    /** ¿Tenemos preparadas las órdenes especiales (filtros, NB, NR...) para esta emisora? */
    private boolean emisoraConOrdenesDsp() {
        EmisoraConfig activa = emisoraActiva();
        if (activa != null) {
            if (activa.conMandos()) return true;
            JOptionPane.showMessageDialog(app,
                    "Con la emisora \"" + activa.nombre + "\" (" + activa.modelo + ") solo se controlan la frecuencia y el modo.\n"
                            + "Los mandos de la pestaña EMISORA están preparados para la Kenwood TS-870, la TS-570 y la Yaesu FT-891.",
                    "Control de la emisora", JOptionPane.INFORMATION_MESSAGE);
            return false;
        }
        String mod = modeloRig == null ? "" : modeloRig.toUpperCase();
        if (mod.contains("870")) return true;
        JOptionPane.showMessageDialog(app,
                "DSP, filtros, NB y PWR solo están preparados, de momento, para la Kenwood TS-870.\n"
                        + "OmniRig dice que la emisora conectada es: " + (mod.isEmpty() ? "(desconocida)" : modeloRig),
                "Control de la emisora", JOptionPane.INFORMATION_MESSAGE);
        return false;
    }

    // ======================= ICOM (CI-V) =======================
    /**
     * Envía a una Icom una orden CI-V: FE FE dirección E0 datos FD. Se manda en bytes con OmniRig (SendCustomCommand).
     * Nunca se manda el arranque de la sintonía del acoplador (1C 01 02), porque transmite.
     */
    private void ordenIcom(String descripcion, String modelo, int... datos) {
        if (!app.catConectado) { enviarOrden(descripcion, rig -> { }); return; }
        byte[] trama = new byte[datos.length + 5];
        trama[0] = (byte) 0xFE; trama[1] = (byte) 0xFE; trama[2] = (byte) direccionCiv(modelo); trama[3] = (byte) 0xE0;
        for (int i = 0; i < datos.length; i++) trama[4 + i] = (byte) datos[i];
        trama[trama.length - 1] = (byte) 0xFD;
        StringBuilder hex = new StringBuilder();
        for (byte b : trama) hex.append(String.format("%02X ", b & 0xFF));
        registroCat("Orden CI-V a Rig " + app.rigSeleccionado + ": " + hex.toString().trim() + "  (" + descripcion + ")");
        enviarOrden(descripcion, rig -> rig.ordenBytes(trama));
    }

    /** Nivel 0..255 en BCD de 4 cifras (como lo pide CI-V): 128 → 01 28. */
    private static int[] bcdNivel(int v) {
        v = Math.max(0, Math.min(255, v));
        return new int[]{(v / 1000 % 10) << 4 | (v / 100 % 10), (v / 10 % 10) << 4 | (v % 10)};
    }

    /** Mando deslizante para Icom (orden 14 xx + nivel). La emisora no lo devuelve: marca lo que se envía. */
    private JPanel mandoIcom(String nombre, String ayuda, String modelo, int sub, int inicial, java.util.function.IntFunction<String> texto) {
        JSlider sl = new JSlider(0, 255, inicial);
        sl.putClientProperty(TEXTO_BARRA, texto);   // 2.51
        if ("PWR".equals(nombre)) slPotencia = sl;   // 2.04: ACOPLAR baja y devuelve la potencia
        JLabel valor = new JLabel(texto.apply(inicial));
        sl.setToolTipText(ayuda);
        javax.swing.Timer envio = new javax.swing.Timer(200, e -> {
            int[] n = bcdNivel(sl.getValue());
            ordenIcom(nombre + " " + texto.apply(sl.getValue()), modelo, 0x14, sub, n[0], n[1]);
        });
        envio.setRepeats(false);
        sl.addChangeListener(e -> {
            valor.setText(texto.apply(sl.getValue()));
            if (!actualizandoDesdeEmisora) sl.putClientProperty("usadoMs", System.currentTimeMillis());   // 2.04: la ha puesto el usuario
            if (app.catConectado) envio.restart();
        });
        controlesSoloCat.add(sl);
        return filaMando(new JLabel(nombre), sl, valor);
    }

    /** Botón de función para Icom (encender = datosOn, apagar = datosOff). */
    private JToggleButton funcionIcom(String texto, String ayuda, String modelo, int[] on, int[] off) {
        JToggleButton t = botonSeleccion(texto);
        t.setToolTipText(ayuda);
        t.addActionListener(e -> { t.putClientProperty("usadoMs", System.currentTimeMillis()); ordenIcom(texto + (t.isSelected() ? " ON" : " OFF"), modelo, t.isSelected() ? on : off); });
        controlesSoloCat.add(t);
        return t;
    }

    /** Botón que va pasando por varios estados (AGC F/M/S, PRE…), para Icom. */
    private JButton cicloIcom(String[] textos, int[][] ordenes, String ayuda, String modelo) {
        JButton b = botonCtrl(textos[0]);
        b.setToolTipText(ayuda);
        int[] i = {0};
        java.util.function.IntConsumer mostrar = v -> {
            i[0] = v;
            b.setText(textos[v]);
            b.setForeground(v == 0 ? UIManager.getColor("Button.foreground") : VERDE_ENCENDIDO);
        };
        b.addActionListener(e -> {
            mostrar.accept((i[0] + 1) % textos.length);
            b.putClientProperty("usadoMs", System.currentTimeMillis());
            ordenIcom(textos[i[0]], modelo, ordenes[i[0]]);
        });
        b.putClientProperty(Ajustes.TEXTOS, textos);   // 2.49
        b.putClientProperty(Ajustes.MOSTRAR, mostrar);
        controlesSoloCat.add(b);
        return b;
    }

    /** Pestaña de una Icom (o Xiegu): mandos y funciones por CI-V. Los valores no se leen de la emisora. */
    private JPanel crearPanelIcom(String modelo) {
        String corto = modeloCorto(modelo);
        java.util.function.IntFunction<String> pct = v -> Math.round(v * 100f / 255) + "";
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBackground(new Color(15, 24, 38));
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(app.TEMA_LINEA), BorderFactory.createEmptyBorder(6, 8, 6, 8)));
        JPanel mandos = new JPanel(new GridLayout(5, 2, HUECO_COL, 3));
        mandos.setOpaque(false);
        mandos.add(mandoIcom("AF", "Volumen", modelo, 0x01, 80, pct));
        mandos.add(mandoIcom("PWR", "Potencia de salida", modelo, 0x0A, 255, v -> Math.round(v * 100f / 255) + " %"));
        mandos.add(mandoIcom("RF", "Ganancia de RF", modelo, 0x02, 255, pct));
        mandos.add(mandoIcom("MIC", "Ganancia del micrófono", modelo, 0x0B, 128, pct));
        mandos.add(mandoIcom("SQL", "Squelch", modelo, 0x03, 0, pct));
        mandos.add(mandoIcom("COMP", "Nivel del compresor de voz", modelo, 0x0E, 128, pct));
        mandos.add(mandoIcom("NB", "Nivel del supresor de ruido", modelo, 0x12, 128, pct));
        mandos.add(mandoIcom("N.R.", "Nivel de la reducción de ruido", modelo, 0x06, 128, pct));
        mandos.add(mandoIcom("KEY", "Velocidad del manipulador (CW)", modelo, 0x0C, 80, v -> (6 + Math.round(v * 42f / 255)) + " wpm"));
        mandos.add(mandoIcom("PITCH", "Tono de CW", modelo, 0x09, 128, v -> (300 + Math.round(v * 600f / 255)) + " Hz"));
        JPanel filtro = new JPanel(new GridLayout(1, 2, HUECO_COL, 1));
        filtro.setOpaque(false);
        filtro.add(mandoIcom("PBT1", "Twin PBT interior (centro = 0)", modelo, 0x07, 128, v -> (v - 128) * 10 + " Hz"));
        filtro.add(mandoIcom("PBT2", "Twin PBT exterior (centro = 0)", modelo, 0x08, 128, v -> (v - 128) * 10 + " Hz"));
        JPanel funciones = new JPanel(new GridLayout(2, 7, 3, 4));
        funciones.setOpaque(false);
        funciones.add(cicloIcom(new String[]{"AGC", "AGC F", "AGC M", "AGC S"}, new int[][]{{0x16, 0x12, 0x02}, {0x16, 0x12, 0x01}, {0x16, 0x12, 0x02}, {0x16, 0x12, 0x03}},
                "AGC: rápido (F) → medio (M) → lento (S)", modelo));
        funciones.add(cicloIcom(new String[]{"PRE", "PRE 1", "PRE 2"}, new int[][]{{0x16, 0x02, 0x00}, {0x16, 0x02, 0x01}, {0x16, 0x02, 0x02}},
                "Preamplificador: OFF → 1 → 2", modelo));
        funciones.add(funcionIcom("ATT", "Atenuador (20 dB) ON/OFF", modelo, new int[]{0x11, 0x20}, new int[]{0x11, 0x00}));
        funciones.add(funcionIcom("NB", "Supresor de ruido", modelo, new int[]{0x16, 0x22, 0x01}, new int[]{0x16, 0x22, 0x00}));
        funciones.add(funcionIcom("N.R.", "Reducción de ruido", modelo, new int[]{0x16, 0x40, 0x01}, new int[]{0x16, 0x40, 0x00}));
        funciones.add(funcionIcom("A.NOTCH", "Notch automático", modelo, new int[]{0x16, 0x41, 0x01}, new int[]{0x16, 0x41, 0x00}));
        funciones.add(funcionIcom("NOTCH", "Notch manual", modelo, new int[]{0x16, 0x48, 0x01}, new int[]{0x16, 0x48, 0x00}));
        funciones.add(funcionIcom("COMP", "Compresor de voz", modelo, new int[]{0x16, 0x44, 0x01}, new int[]{0x16, 0x44, 0x00}));
        funciones.add(funcionIcom("VOX", "VOX", modelo, new int[]{0x16, 0x46, 0x01}, new int[]{0x16, 0x46, 0x00}));
        funciones.add(funcionIcom("MON", "Monitor", modelo, new int[]{0x16, 0x45, 0x01}, new int[]{0x16, 0x45, 0x00}));
        funciones.add(cicloIcom(new String[]{"BK-IN", "SEMI", "FULL"}, new int[][]{{0x16, 0x47, 0x00}, {0x16, 0x47, 0x01}, {0x16, 0x47, 0x02}},
                "Break-in de CW: OFF → semi → full", modelo));
        // TUNER: solo mete o quita el acoplador (1C 01 00/01). NUNCA 1C 01 02 (sintonizar), que transmite.
        funciones.add(funcionIcom("TUNER", "Acoplador de antena ON/OFF. Para sintonizar (transmite) usa la tecla TUNER de la emisora.",
                modelo, new int[]{0x1C, 0x01, 0x01}, new int[]{0x1C, 0x01, 0x00}));
        funciones.add(funcionIcom("LOCK", "Bloqueo del dial", modelo, new int[]{0x16, 0x50, 0x01}, new int[]{0x16, 0x50, 0x00}));
        if (acopladorInterno(modelo) != null) funciones.add(botonAcoplar(modelo, "ACOPLAR"));   // 2.04
        else funciones.add(new JLabel());
        for (Component c : funciones.getComponents()) if (c instanceof AbstractButton ab) { ab.setFont(new Font("Arial", Font.BOLD, 10)); ab.setMargin(new Insets(5, 0, 5, 0)); }
        JLabel nota = new JLabel("<html>" + corto + " · CI-V " + String.format("%02Xh", direccionCiv(modelo))
                + " · los mandos marcan lo que se envía (la emisora no los devuelve).</html>");
        nota.setFont(new Font("Arial", Font.PLAIN, 10));
        nota.setForeground(new Color(143, 166, 200));
        for (JComponent c : new JComponent[]{mandos, (JComponent) Box.createVerticalStrut(5), rotuloSeccion("FILTRO (TWIN PBT)"), (JComponent) Box.createVerticalStrut(2), filtro,
                (JComponent) Box.createVerticalStrut(5), rotuloSeccion("FUNCIONES"), (JComponent) Box.createVerticalStrut(2), funciones, (JComponent) Box.createVerticalStrut(4), nota}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
            p.add(c);
        }
        p.add(Box.createVerticalGlue());
        for (JComponent c : controlesSoloCat) c.setEnabled(app.catConectado);
        return p;
    }

    /**
     * Pestaña de una Yaesu de CAT nuevo que no es la FT-891 (FT-991, FT-710, FTDX…, FT-450, FT-950…).
     * Solo lleva las órdenes que Hamlib usa con cada modelo, con su escala (comprobado en su código):
     * AG0/RG0/SQ0 (0-255; SQL 0-100 en FT-991, FTDX10, FTDX101 y FT-710), PC (W), MG (0-100 o 0-255), GT0x (AGC),
     * RA0x (ATT), PA0x (PRE), NB0x, NR0x, BC0x (no en la FT-450), PR0x (solo donde es así), VX, BI, KS, LK.
     * Los filtros, el CONTOUR y el medidor se manejan en la emisora (cada modelo los pide de una forma).
     */
    /**
     * 2.25: potencia de la FTX-1 (según Hamlib, ftx1_audio.c): «PC1nnn;» con la cabeza Field (1-10 W)
     * y «PC2nnn;» con el SPA-1 (5-100 W). Contesta «PC1005;», «PC2050;» o «PC10.5;».
     */
    private JPanel mandoPotenciaFtx1() {
        JPanel fila = mandoEmisora("PWR", "Potencia de salida (FTX-1: 1-10 W con la cabeza Field, 5-100 W con el SPA-1)", 1, 100,
                v -> v + " W", v -> ftx1Cabeza == 2 ? String.format("PC2%03d;", Math.max(5, v)) : String.format("PC1%03d;", Math.min(10, Math.max(1, v))));
        JSlider sl = sliderDe(fila);
        lectoresEmisora.put("PC", carga -> {   // en lugar del lector normal: lleva delante 1 o 2 (la cabeza)
            if (carga.isEmpty() || (carga.charAt(0) != '1' && carga.charAt(0) != '2')) return;
            int cab = carga.charAt(0) - '0';
            double w;
            try { w = Double.parseDouble(carga.substring(1)); } catch (NumberFormatException ex) { return; }
            ftx1Cabeza = cab;
            ultimaPotencia = (int) Math.round(w);
            ultimaPotenciaMs = System.currentTimeMillis();
            if (sl == null || recienUsado(sl)) return;
            ponerDesdeEmisora(sl, () -> {
                int min = cab == 2 ? 5 : 1, max = cab == 2 ? ultimaFreqCatHz > 60_000_000 ? 50 : 100 : 10;   // 2.65: con el SPA-1, 50 W por encima de 50 MHz
                if (sl.getMinimum() != min || sl.getMaximum() != max) { sl.setMinimum(min); sl.setMaximum(max); }
                sl.setValue(Math.max(min, Math.min(max, (int) Math.round(w))));
                sl.putClientProperty("tocado", Boolean.TRUE);
                sl.repaint();
            });
        });
        return fila;
    }

    /**
     * 2.25: FTX-1: ANT 1 / ANT 2 (menú EX030704, solo con el SPA-1), ACOPLAR (AC103: empieza a acoplar; la emisora
     * transmite unos segundos) y la ROE al transmitir (RM6, 0-255, con la tabla de Hamlib). 2.65: se ve cuál está puesta.
     */
    private JPanel filaAntenaFtx1() {
        JToggleButton ant1 = botonSeleccion("ANT 1"), ant2 = botonSeleccion("ANT 2");
        JButton acoplar = botonCtrl("ACOPLAR");
        ant1.setToolTipText("Antena 1 de HF (con el SPA-1: menú HF ANT SELECT)");
        ant2.setToolTipText("Antena 2 de HF (con el SPA-1: menú HF ANT SELECT)");
        acoplar.setToolTipText("Acoplar: la emisora transmite unos segundos con el acoplador elegido en su menú (interno o externo)");
        java.util.function.IntConsumer elegir = n -> {
            JToggleButton este = n == 0 ? ant1 : ant2, otro = n == 0 ? ant2 : ant1;
            if (!emisoraConOrdenesDsp() || !app.catConectado) { este.setSelected(false); if (!app.catConectado) ordenDirecta("ANT " + (n + 1), ""); return; }
            este.setSelected(true);
            otro.setSelected(false);
            ant1.putClientProperty("usadoMs", System.currentTimeMillis());
            ordenDirecta("ANT " + (n + 1), "EX030704" + n + ";");
        };
        ant1.addActionListener(e -> elegir.accept(0));
        ant2.addActionListener(e -> elegir.accept(1));
        lectoresEmisora.put("EX030704", carga -> {   // no avisa de esto: se le pregunta
            if (!carga.equals("0") && !carga.equals("1") || recienUsado(ant1)) return;
            ponerDesdeEmisora(ant1, () -> { ant1.setSelected(carga.equals("0")); ant2.setSelected(carga.equals("1")); });
        });
        acoplar.addActionListener(e -> {
            if (!emisoraConOrdenesDsp()) return;
            int r = JOptionPane.showConfirmDialog(app, "<html><div style='width:320px'>La FTX-1 va a <b>transmitir unos segundos</b> para acoplar.<br><br>"
                    + "Mira que la frecuencia esté libre y baja la potencia si hace falta.</div></html>", "Acoplar", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (r == JOptionPane.OK_OPTION) ordenDirecta("Acoplar", "AC" + cualAcFtx1 + "3;");
        });
        for (AbstractButton b : new AbstractButton[]{ant1, ant2, acoplar}) controlesSoloCat.add(b);
        medidorRoe = new MedidorS(10);
        lblRoe = new JLabel("—", SwingConstants.RIGHT);
        lblRoe.setFont(new Font("Arial", Font.BOLD, 11));
        lblRoe.setForeground(new Color(200, 220, 255));
        lblRoe.setPreferredSize(new Dimension(26, 12));
        JLabel nRoe = new JLabel("ROE");
        nRoe.setFont(new Font("Arial", Font.BOLD, 10));
        nRoe.setForeground(new Color(143, 166, 200));
        JPanel filaRoe = new JPanel(new BorderLayout(6, 0));
        filaRoe.setOpaque(false);
        filaRoe.add(nRoe, BorderLayout.WEST);
        filaRoe.add(medidorRoe, BorderLayout.CENTER);
        filaRoe.add(lblRoe, BorderLayout.EAST);
        filaRoe.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 0));
        filaRoe.setToolTipText("ROE al transmitir (la lee de la emisora mientras transmites)");
        for (AbstractButton b : new AbstractButton[]{ant1, ant2, acoplar}) { b.setFont(new Font("Arial", Font.BOLD, 10)); b.setMargin(margenFuncion()); }
        return filaFtx1(new double[]{0.8, 0.8, 1.2, 2.2}, ant1, ant2, acoplar, filaRoe);
    }

    /** 2.25: ROE de la FTX-1 a partir de RM6 (0-255), con la tabla de Hamlib (ftx1.h, FTX1_SWR_CAL). */
    static double roeFtx1(int v) {
        int[] x = {12, 39, 65, 89, 242};
        double[] y = {1.0, 1.35, 1.5, 2.0, 5.0};
        if (v <= x[0]) return 1.0;
        for (int i = 1; i < x.length; i++) if (v <= x[i]) return y[i - 1] + (y[i] - y[i - 1]) * (v - x[i - 1]) / (double) (x[i] - x[i - 1]);
        return 9.9;
    }

    // ============= 2.48: LA FTX-1, CON SUS DOS RECEPTORES =============
    /** Órdenes de la FTX-1 que dicen a qué receptor van (0 = MAIN, 1 = SUB) y cuyos botones son los del VFO en uso. */
    private static final java.util.Set<String> FTX1_DEL_LADO = java.util.Set.of("GT", "NL", "RL", "BC", "SH", "IS", "BP", "CO", "NA", "OS", "CT", "CN", "ZI");   // 2.65: el filtro y lo de FM
    private JLabel lblFuncionesFtx1, lblFiltroFtx1;
    private volatile String cualAcFtx1 = "10";   // 2.65: qué acoplador dice la emisora que tiene («10» con el SPA-1): va en sus órdenes AC
    private final int[][] nivelFtx1 = {{5, 5}, {8, 8}};   // NB y N.R.: el último nivel de cada receptor (de fábrica, uno medio, como Hamlib)

    /** El preamplificador de la FTX-1 no va por receptor, sino por banda: 0 = HF y 6 m, 1 = 2 m, 2 = 70 cm. */
    private char bandaPreFtx1() { long hz = ultimaFreqCatHz; return hz >= 300_000_000 ? '2' : hz >= 76_000_000 ? '1' : '0'; }

    /** Los botones están escritos para el VFO A (BC01;): si se está en el B, la orden sale para el B (BC11;). */
    private String ordenFtx1(String ordenes) {
        if (!panelFtx1) return ordenes;
        StringBuilder sb = new StringBuilder();
        for (String o : ordenes.split("(?<=;)")) {
            if (o.startsWith("AC10") && o.length() == 6) o = "AC" + cualAcFtx1 + o.substring(4);   // 2.65
            if (o.length() >= 4 && o.charAt(2) == '0') {
                String c = o.substring(0, 2);
                if (c.equals("RA") && o.length() == 4 && bandaPreFtx1() != '0' && ordenes.length() > 4) continue;   // 2.65
                if (c.equals("PA")) o = c + bandaPreFtx1() + o.substring(3);
                else if (enVfoB() && FTX1_DEL_LADO.contains(c)) o = c + '1' + o.substring(3);
            }
            sb.append(o);
        }
        return sb.toString();
    }

    /** Al revés, con lo que contesta: lo del VFO en uso, como si fuera del A; lo del otro receptor, null (no es de estos botones). */
    private String respuestaFtx1(String r) {
        if (!panelFtx1 || r.length() < 4) return r;
        String c = r.substring(0, 2);
        if (c.equals("AC") && r.length() == 5) { cualAcFtx1 = r.substring(2, 4); return "AC10" + r.charAt(4); }   // 2.65: el botón TUNER solo mira si está puesto
        char mio = c.equals("PA") ? bandaPreFtx1() : FTX1_DEL_LADO.contains(c) ? (enVfoB() ? '1' : '0') : 0;
        return mio == 0 ? r : r.charAt(2) == mio ? c + '0' + r.substring(3) : null;
    }

    /** Se ha pasado del VFO A al B (o al revés): los botones de FUNCIONES pasan a ser los del otro receptor. */
    private void cambioDeVfoFtx1() {
        String v = "VFO " + (enVfoB() ? "B" : "A");
        if (lblFuncionesFtx1 != null) lblFuncionesFtx1.setText("FUNCIONES DEL " + v);
        if (lblFiltroFtx1 != null) lblFiltroFtx1.setText("FILTRO DEL " + v);
        for (JComponent c : delVfoFtx1) c.putClientProperty("usadoMs", null);   // lo que se tocó hace un momento era del otro
        if (app.catConectado) consultaExtra = LO_DEL_VFO;
    }
    /** 2.65: lo que es de cada VFO. La FTX-1 avisa sola de casi todo, pero no siempre del ancho, del CONTOUR ni del atenuador. */
    private static final String LO_DEL_VFO = "GT0;NL0;RL0;BC0;PA0;RA0;NA0;SH0;IS0;BP00;BP01;CO00;CO01;CO02;CO03;OS0;CT0;CN00;";
    private final java.util.List<JComponent> delVfoFtx1 = new ArrayList<>();
    private volatile String modoLadoFtx1 = "";
    /** Al cambiar de modo o de banda en el VFO que se usa, la FTX-1 pone otros valores y no avisa de todos: se le preguntan. */
    private void mirarModoFtx1(String r) {
        if (!panelFtx1 || r.length() < 4 || !r.startsWith("MD") || (r.charAt(2) == '1') != enVfoB()) return;
        String ya = r.substring(2) + bandaPreFtx1() + app.bandaPorFrecuencia(ultimaFreqCatHz);
        if (ya.equals(modoLadoFtx1)) return;
        modoLadoFtx1 = ya;
        consultaExtra = "RA0;NA0;SH0;CO00;CO01;CO02;CO03;AC;EX030704;";
    }

    /** NB y N.R. de la FTX-1: no tienen orden de encender y apagar, solo el nivel (0 = apagado, 1 a 10). Al encender vuelve el último que tenía. */
    private JToggleButton botonNivelFtx1(String texto, String orden, int cual, int cifras, String ayuda) {
        String formato = orden + "0%0" + cifras + "d;";
        JToggleButton t = botonFuncion(texto, String.format(formato, 1), String.format(formato, 0), ayuda);
        for (java.awt.event.ActionListener l : t.getActionListeners()) t.removeActionListener(l);
        t.addActionListener(e -> {
            if (!emisoraConOrdenesDsp()) { t.setSelected(!t.isSelected()); return; }
            t.putClientProperty("usadoMs", System.currentTimeMillis());
            ordenDirecta(texto + (t.isSelected() ? " ON" : " OFF"), String.format(formato, t.isSelected() ? nivelFtx1[cual][enVfoB() ? 1 : 0] : 0));
        });
        lectoresEmisora.put(orden + "0", carga -> {
            String d = carga.replaceAll("[^0-9]", "");
            if (d.length() != cifras || recienUsado(t)) return;
            int nivel = Integer.parseInt(d);
            if (nivel > 0) nivelFtx1[cual][enVfoB() ? 1 : 0] = Math.min(10, nivel);
            ponerDesdeEmisora(t, () -> t.setSelected(nivel > 0));
        });
        return t;
    }

    /** 2.65: IPO, AMP 1 y AMP 2 en HF y 50 MHz; por encima, la FTX-1 solo tiene un amplificador (encendido o apagado). */
    private JButton botonIpoFtx1() {
        String[] textos = {"IPO", "AMP 1", "AMP 2"};
        JButton b = botonCtrl(textos[0]);
        b.setToolTipText("Preamplificador: IPO (sin él) → AMP 1 → AMP 2. En 2 m y 70 cm, solo sin él o con él");
        int[] estado = {0};
        java.util.function.IntConsumer mostrar = i -> {
            estado[0] = i;
            b.setText(textos[i]);
            b.setForeground(i > 0 ? VERDE_ENCENDIDO : UIManager.getColor("Button.foreground"));
        };
        b.addActionListener(e -> {
            if (!emisoraConOrdenesDsp()) return;
            int sig = (estado[0] + 1) % (bandaPreFtx1() == '0' ? 3 : 2);
            mostrar.accept(sig);
            b.putClientProperty("usadoMs", System.currentTimeMillis());
            ordenDirecta(textos[sig], "PA0" + sig + ";");
        });
        b.putClientProperty(Ajustes.TEXTOS, textos);
        b.putClientProperty(Ajustes.MOSTRAR, mostrar);
        lectoresEmisora.put("PA0", carga -> {
            if (carga.isEmpty() || carga.charAt(0) < '0' || carga.charAt(0) > '2' || recienUsado(b)) return;
            ponerDesdeEmisora(b, () -> mostrar.accept(carga.charAt(0) - '0'));
        });
        controlesSoloCat.add(b);
        return b;
    }

    /** NB y N.R.: la barra (0 = apagado) y el botón hablan de lo mismo, así que los dos miran la misma respuesta. */
    private JPanel nivelConBoton(String texto, String orden, int cual, int cifras, String ayuda, JPanel botones) {
        JPanel fila = mandoEmisora(texto, ayuda + ": nivel (0 = apagado)", 0, 10, v -> v == 0 ? "NO" : "" + v, v -> String.format(orden + "0%0" + cifras + "d;", v), cifras);
        java.util.function.Consumer<String> barra = lectoresEmisora.get(orden + "0");
        JToggleButton b = botonNivelFtx1(texto, orden, cual, cifras, ayuda);
        java.util.function.Consumer<String> boton = lectoresEmisora.get(orden + "0");
        lectoresEmisora.put(orden + "0", carga -> { boton.accept(carga); barra.accept(carga); });
        JSlider sl = sliderDe(fila);
        sl.addChangeListener(e -> { if (!actualizandoDesdeEmisora) { b.putClientProperty("usadoMs", null); b.setSelected(sl.getValue() > 0); if (sl.getValue() > 0) nivelFtx1[cual][enVfoB() ? 1 : 0] = sl.getValue(); } });
        b.addActionListener(e -> sl.putClientProperty("usadoMs", null));
        delVfoFtx1.add(sl);
        botones.add(b);
        return fila;
    }

    /** 2.65: para repetidores, en FM: la separación, el tipo de subtono y cuál es. Fuera de FM la emisora no los acepta y salen en gris. */
    private final java.util.List<JComponent> soloFmFtx1 = new ArrayList<>();
    private JPanel filaFmFtx1() {
        soloFmFtx1.clear();
        JButton rpt = botonCiclo(new String[]{"SIMPLEX", "RPT +", "RPT −", "RPT ARS"}, new String[]{"OS00;", "OS01;", "OS02;", "OS03;"},
                "Repetidores: sin separación → sumada → restada → ARS (la pone ella según la frecuencia)");
        JButton tono = botonCiclo(new String[]{"SIN TONO", "TONO", "TONO+SQL", "DCS", "PR FREQ", "REV TONE"}, new String[]{"CT00;", "CT01;", "CT02;", "CT03;", "CT04;", "CT05;"},
                "Subtono: ninguno → al transmitir → al transmitir y al recibir → DCS → PR FREQ → REV TONE");
        JButton cual = botonCtrl("—");
        cual.setToolTipText("Qué subtono CTCSS (o qué código DCS)");
        int[] elegido = {-1, -1};   // CTCSS y DCS, por su número
        java.util.function.BooleanSupplier dcs = () -> "DCS".equals(tono.getText());
        Runnable enseña = () -> { int k = elegido[dcs.getAsBoolean() ? 1 : 0]; cual.setText(k < 0 ? "—" : dcs.getAsBoolean() ? String.format("%03d", YaesuTodoModo.DCS[k]) : YaesuTodoModo.hz(YaesuTodoModo.CTCSS[k]) + " Hz"); };
        tono.addPropertyChangeListener("text", e -> enseña.run());
        for (int t = 0; t < 2; t++) {
            int tipo = t;
            lectoresEmisora.put("CN0" + t, carga -> {
                String d = carga.replaceAll("[^0-9]", "");
                if (d.length() != 3 || recienUsado(cual)) return;
                int k = Integer.parseInt(d);
                if (k >= (tipo == 0 ? YaesuTodoModo.CTCSS : YaesuTodoModo.DCS).length) return;
                ponerDesdeEmisora(cual, () -> { elegido[tipo] = k; enseña.run(); });
            });
        }
        cual.addActionListener(e -> {
            if (!emisoraConOrdenesDsp()) return;
            boolean esDcs = dcs.getAsBoolean();
            int[] l = esDcs ? YaesuTodoModo.DCS : YaesuTodoModo.CTCSS;
            JPopupMenu m = new JPopupMenu();
            m.setLayout(new GridLayout(0, esDcs ? 8 : 5));
            for (int i = 0; i < l.length; i++) {
                int k = i;
                JMenuItem x = new JMenuItem(esDcs ? String.format("%03d", l[i]) : YaesuTodoModo.hz(l[i]));
                x.setFont(new Font("Arial", i == elegido[esDcs ? 1 : 0] ? Font.BOLD : Font.PLAIN, 12));
                x.addActionListener(y -> {
                    elegido[esDcs ? 1 : 0] = k;
                    enseña.run();
                    cual.putClientProperty("usadoMs", System.currentTimeMillis());
                    ordenDirecta(esDcs ? "DCS " + x.getText() : "Subtono " + x.getText() + " Hz", String.format("CN0%d%03d;", esDcs ? 1 : 0, k));
                });
                m.add(x);
            }
            m.show(cual, 0, cual.getHeight());
        });
        controlesSoloCat.add(cual);
        JPanel f = new JPanel(new GridLayout(1, 3, 3, 0));
        f.setOpaque(false);
        for (JButton b : new JButton[]{rpt, tono, cual}) { b.setFont(new Font("Arial", Font.BOLD, 10)); b.setMargin(margenFuncion()); f.add(b); soloFmFtx1.add(b); delVfoFtx1.add(b); }
        return f;
    }
    private void refrescarFmFtx1() { boolean si = app.catConectado && "FM".equals(modoActualCtrl); for (JComponent c : soloFmFtx1) c.setEnabled(si); }

    /**
     * Pestaña de la FTX-1. Lleva dos receptores: A (MAIN) y B (SUB), que pueden escuchar a la vez (FR00 = los dos, FR01 = uno).
     * El volumen, la RF y el squelch son de cada uno (AG0/AG1, RG0/RG1, SQ0/SQ1); la potencia, el micro y el manipulador, comunes.
     * 2.65: con la lectura de una de verdad (29-dic-2026), todo lo que se puede manejar por el cable, en dos páginas para que quepa: RECIBIR y TRANSMITIR.
     */
    private JPanel crearPanelFtx1() {   // (los botones del filtro y de FUNCIONES van al VFO en uso: ordenFtx1)
        java.util.function.IntFunction<String> pct = v -> Math.round(v * 100f / 255) + "", tal = v -> v + "";
        final boolean peq = LibroGuardiaUI.PANTALLA_PEQUENA;
        prUnoDos = prSeguro = false;
        delVfoFtx1.clear();
        modoLadoFtx1 = "";
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBackground(new Color(15, 24, 38));
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(app.TEMA_LINEA), BorderFactory.createEmptyBorder(4, 8, 3, 8)));

        // ---- RECIBIR
        JPanel titulos = new JPanel(new GridLayout(1, 2, HUECO_COL, 0)), receptores = new JPanel(new GridLayout(0, 2, HUECO_COL, 0));
        for (JPanel x : new JPanel[]{titulos, receptores}) x.setOpaque(false);
        titulos.add(rotuloSeccion("RECEPTOR A (MAIN)"));
        titulos.add(rotuloSeccion("RECEPTOR B (SUB)"));
        String[][] mandos = {{"AF", "AG", "Volumen"}, {"RF", "RG", "Ganancia de RF"}, {"SQL", "SQ", "Squelch"}};
        for (String[] m : mandos) for (int lado = 0; lado < 2; lado++) {
            String orden = m[1] + lado + "%03d;";
            receptores.add(mandoEmisora(m[0], m[2] + (lado == 0 ? " del receptor A (MAIN)" : " del receptor B (SUB)"), 0, 255, pct, v -> String.format(orden, v)));
        }
        JToggleButton doble = botonFuncion("DOBLE ESCUCHA", "FR00;", "FR01;", "Escuchar a la vez el VFO A y el VFO B.\nLa FTX-1 no puede con dos bandas de HF: una de las dos tiene que ser 2 m o 70 cm");
        doble.addActionListener(e -> {
            if (!doble.isSelected() || !(RigDirecto.actual instanceof RigDirecto rd) || !rd.dosEnHf()) return;
            SwingUtilities.invokeLater(() -> avisoCtrl("La FTX-1 no escucha dos bandas de HF a la vez"));   // después del «✓ DOBLE ESCUCHA ON»
        });
        JPanel filtro = new JPanel(new GridLayout(0, COL_FILTRO, HUECO_COL, 0)), niveles = new JPanel(new GridLayout(0, 2, HUECO_COL, 0)), funciones = new JPanel(new GridLayout(0, columnasFunciones(), 3, 4));
        for (JPanel x : new JPanel[]{filtro, niveles, funciones}) x.setOpaque(false);
        JPanel pAncho = mandoLeido("WIDTH", "Ancho del filtro (depende del modo: SSB o CW/datos)", 0, 23, this::textoAnchoYaesu, v -> String.format("SH00%02d;", v),
                carga -> { String d = carga.replaceAll("[^0-9]", ""); return d.length() < 2 ? null : Integer.valueOf(d.substring(d.length() - 2)); });
        slAnchoYaesu = sliderDe(pAncho);
        JPanel pShift = mandoLeido("SHIFT", "Desplazamiento del filtro (IF SHIFT), de −1200 a +1200 Hz", -60, 60, v -> textoShift(v * 20), v -> String.format("IS00%+05d;", v * 20), carga -> {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("([+-])(\\d{1,4})").matcher(carga);
            return m.find() ? Integer.valueOf(Math.round(Integer.parseInt(m.group(2)) / 20f) * (m.group(1).equals("-") ? -1 : 1)) : null;
        });
        centrar(sliderDe(pShift), 0);
        JPanel pApf = mandoEmisora("APF", "Filtro de pico de audio (CW): desplazamiento", 0, 50, v -> textoShift((v - 25) * 10), v -> String.format("CO03%04d;", v), 4);
        centrar(sliderDe(pApf), 25);
        for (JPanel x : new JPanel[]{pAncho, pShift, mandoEmisora("CONT.", "Frecuencia del CONTOUR", 10, 3200, v -> hzTexto(v), v -> String.format("CO01%04d;", v), 4),
                mandoEmisora("NOTCH", "Frecuencia del filtro NOTCH manual", 1, 320, v -> hzTexto(v * 10), v -> String.format("BP01%03d;", v)), pApf}) { filtro.add(x); delVfoFtx1.add(sliderDe(x)); }
        funciones.add(botonCiclo(new String[]{"AGC OFF", "AGC F", "AGC M", "AGC S", "AGC AUTO"}, new String[]{"GT00;", "GT01;", "GT02;", "GT03;", "GT04;"},
                "AGC: OFF → rápido (F) → medio (M) → lento (S) → automático"));
        JToggleButton att = botonFuncion("ATT", "RA01;", "RA00;", "Atenuador ON/OFF. Solo en HF y 50 MHz");
        for (java.awt.event.ActionListener l : att.getActionListeners()) att.removeActionListener(l);
        att.addActionListener(e -> {
            if (!emisoraConOrdenesDsp()) { att.setSelected(!att.isSelected()); return; }
            if (app.catConectado && bandaPreFtx1() != '0') { att.setSelected(false); avisoCtrl("El atenuador de la FTX-1 es solo para HF y 50 MHz"); return; }
            att.putClientProperty("usadoMs", System.currentTimeMillis());
            ordenDirecta("ATT" + (att.isSelected() ? " ON" : " OFF"), att.isSelected() ? "RA01;" : "RA00;");
        });
        funciones.add(att);
        funciones.add(botonIpoFtx1());
        niveles.add(nivelConBoton("NB", "NL", 0, 3, "Supresor de ruido (Noise Blanker)", funciones));
        niveles.add(nivelConBoton("N.R.", "RL", 1, 2, "Reducción de ruido DSP", funciones));
        funciones.add(botonFuncion("DNF", "BC01;", "BC00;", "DNF: filtro de muesca automático, quita pitidos y portadoras"));
        funciones.add(botonFuncion("NAR", "NA01;", "NA00;", "NARROW: filtro estrecho"));
        funciones.add(botonFuncion("NOTCH", "BP00001;", "BP00000;", "Filtro NOTCH manual (la frecuencia se ajusta arriba)"));
        funciones.add(botonFuncion("CONT.", "CO000001;", "CO000000;", "CONTOUR: realza o atenúa una parte del audio (frecuencia arriba)"));
        funciones.add(botonFuncion("APF", "CO020001;", "CO020000;", "APF: filtro de pico de audio para CW"));
        for (Component c : funciones.getComponents()) if (c instanceof JComponent x) delVfoFtx1.add(x);   // hasta aquí, lo que es de cada VFO
        funciones.add(botonCiclo(new String[]{"FINE", "FINE ON", "FAST"}, new String[]{"FN0;", "FN1;", "FN2;"}, "Paso del dial: normal → FINE (fino) → FAST (rápido)"));
        funciones.add(botonFuncion("LOCK", "LK1;", "LK0;", "Bloqueo del dial"));
        funciones.add(botonFuncion("REC SD", "LM11;", "LM10;", "Grabar en la tarjeta microSD de la emisora lo que se oye.\nSe escucha en ella: FUNC → PLAY"));
        lblFiltroFtx1 = rotuloSeccion("FILTRO DEL VFO " + (enVfoB() ? "B" : "A"));
        lblFuncionesFtx1 = rotuloSeccion("FUNCIONES DEL VFO " + (enVfoB() ? "B" : "A"));
        JPanel recibir = columnaFtx1(titulos, hueco(1), receptores, hueco(3), lblFiltroFtx1, hueco(1), filtro, niveles, hueco(3), lblFuncionesFtx1, hueco(2), funciones, hueco(4), filaFmFtx1());

        // ---- TRANSMITIR
        JPanel comunes = new JPanel(new GridLayout(0, 2, HUECO_COL, 0)), teclas = new JPanel(new GridLayout(0, columnasFunciones(), 3, 4));
        comunes.setOpaque(false);
        teclas.setOpaque(false);
        comunes.add(mandoPotenciaFtx1());
        comunes.add(mandoEmisora("MIC", "Ganancia del micrófono", 0, 100, tal, v -> String.format("MG%03d;", v)));
        comunes.add(mandoEmisora("PROC", "Nivel del procesador de voz", 0, 100, tal, v -> String.format("PL%03d;", v)));
        comunes.add(mandoEmisora("AMC", "AMC: control automático del nivel del micrófono", 1, 100, tal, v -> String.format("AO%03d;", v)));
        comunes.add(mandoEmisora("MON", "Volumen del monitor", 0, 100, tal, v -> String.format("ML1%03d;", v)));
        comunes.add(mandoEmisora("VOX", "Sensibilidad del VOX", 0, 100, tal, v -> String.format("VG%03d;", v)));
        comunes.add(mandoRetardo("V.DLY", "Retardo del VOX", "VD", false));
        comunes.add(mandoRetardo("BK.D", "Retardo de la semi break-in (CW)", "SD", false));
        comunes.add(mandoEmisora("KEY", "Velocidad del manipulador (CW)", 4, 60, v -> v + " wpm", v -> String.format("KS%03d;", v)));
        comunes.add(mandoEmisora("PITCH", "Tono de CW", 0, 75, v -> (300 + v * 10) + " Hz", v -> String.format("KP%02d;", v), 2));
        teclas.add(botonProcesador("PROC", '0', "Procesador de voz"));
        teclas.add(botonProcesador("MIC EQ", '1', "Ecualizador paramétrico del micrófono ON/OFF"));
        teclas.add(botonFuncion("VOX", "VX1;", "VX0;", "VOX"));
        teclas.add(botonFuncion("MON", "ML0001;", "ML0000;", "Monitor: escuchar por el altavoz lo que transmites"));
        teclas.add(botonFuncion("BK-IN", "BI1;", "BI0;", "Break-in de CW (y para que transmita los mensajes de voz)"));
        teclas.add(botonFuncion("KEYER", "KR1;", "KR0;", "Manipulador electrónico interno"));
        teclas.add(botonFuncion("TUNER", "AC101;", "AC100;", "Acoplador de antena ON/OFF.\nPara sintonizar (que transmite) usa el botón ACOPLAR."));
        teclas.add(botonFuncion("TXW", "TS1;", "TS0;", "Con SPLIT: escuchar en la frecuencia en la que vas a transmitir"));
        teclas.add(botonFuncion("SPOT", "CS1;", "CS0;", "SPOT (CW): suena el tono del manipulador, para igualarlo con el de la otra estación"));
        JButton zin = botonCtrl("ZIN");
        zin.setToolTipText("ZIN (CW): la emisora se mueve sola hasta centrar la señal que se oye");
        zin.addActionListener(e -> {
            if (!emisoraConOrdenesDsp()) return;
            if (app.catConectado && !"CW".equals(modoActualCtrl)) { avisoCtrl("ZIN es para CW"); return; }
            ordenDirecta("ZIN", "ZI0;");
        });
        controlesSoloCat.add(zin);
        teclas.add(zin);
        JPanel transmitir = columnaFtx1(rotuloSeccion("TRANSMISIÓN"), hueco(1), comunes, hueco(4), teclas, hueco(6), rotuloSeccion("MENSAJES DE VOZ"), hueco(2), filaMensajes(), hueco(4),
                filaExtras(true, null, new JButton[0]), hueco(6), rotuloSeccion("ANTENA Y ACOPLADOR"), hueco(2), filaAntenaFtx1());

        // ---- arriba, la página y la doble escucha; abajo, lo de las dos páginas
        CardLayout paginas = new CardLayout();
        JPanel centro = new JPanel(paginas) {   // tan alto como la página que se ve
            @Override public Dimension getPreferredSize() { for (Component c : getComponents()) if (c.isVisible()) return new Dimension(super.getPreferredSize().width, c.getPreferredSize().height); return super.getPreferredSize(); }
            @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
        };
        centro.setOpaque(false);
        centro.add(recibir, "RX");
        centro.add(transmitir, "TX");
        JToggleButton bRx = botonSeleccion("RECIBIR"), bTx = botonSeleccion("TRANSMITIR");
        ButtonGroup g = new ButtonGroup();
        g.add(bRx);
        g.add(bTx);
        java.util.function.Consumer<String> ver = x -> { paginas.show(centro, x); (x.equals("TX") ? bTx : bRx).setSelected(true); LibroGuardiaUI.ConfigApp.put("FTX1_PAGINA", x); p.revalidate(); };
        bRx.addActionListener(e -> ver.accept("RX"));
        bTx.addActionListener(e -> ver.accept("TX"));
        bRx.setToolTipText("Los dos receptores, el filtro y las funciones de recibir");
        bTx.setToolTipText("Potencia, micro, procesador, VOX, CW, mensajes de voz y antena");
        for (JToggleButton b : new JToggleButton[]{bRx, bTx, doble}) { b.setFont(new Font("Arial", Font.BOLD, peq ? 10 : 11)); b.setMargin(margenFuncion()); }
        JPanel arriba = filaFtx1(new double[]{0.9, 1.05, 1.25}, bRx, bTx, doble);
        JButton mem = botonCtrl("MEMORIAS…");
        mem.setToolTipText("Las memorias de la emisora: verlas, ir a una, grabarlas y guardar una copia");
        mem.addActionListener(e -> VentanaMemoriasFtx1.abrir(app));
        JPanel abajo = new JPanel(new GridLayout(1, 3, 3, 0));
        abajo.setOpaque(false);
        JLabel nota = new JLabel("EN PRUEBAS", SwingConstants.CENTER);
        nota.setToolTipText("Hecho con lo que contesta una FTX-1 de verdad, pero sin probar aún todos los mandos: si alguno no responde, avísanos");
        nota.setFont(new Font("Arial", Font.PLAIN, 10));
        nota.setForeground(new Color(143, 166, 200));
        JButton men = botonMenus();
        for (JButton b : new JButton[]{mem, men}) { b.setFont(new Font("Arial", Font.BOLD, 10)); b.setMargin(margenFuncion()); }
        abajo.add(mem);
        abajo.add(men);
        abajo.add(nota);
        for (Component c : new Component[]{arriba, hueco(4), centro, hueco(5), abajo}) {
            ((JComponent) c).setAlignmentX(Component.LEFT_ALIGNMENT);
            if (c != centro) ((JComponent) c).setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
            p.add(c);
        }
        ver.accept("TX".equals(LibroGuardiaUI.ConfigApp.get("FTX1_PAGINA", "RX")) ? "TX" : "RX");
        p.add(Box.createVerticalGlue());
        for (JPanel x : new JPanel[]{funciones, teclas}) for (Component c : x.getComponents()) if (c instanceof AbstractButton ab) { ab.setFont(new Font("Arial", Font.BOLD, 10)); ab.setMargin(margenFuncion()); }
        refrescarAnchoYaesu();
        for (JComponent c : controlesSoloCat) c.setEnabled(app.catConectado);
        refrescarFmFtx1();
        return conBarra(p);
    }
    /** Una fila en la que cada cosa tiene el ancho que le toca: así se leen enteros los botones de nombre más largo. */
    private static JPanel filaFtx1(double[] peso, JComponent... l) {
        JPanel f = new JPanel(new GridBagLayout());
        f.setOpaque(false);
        GridBagConstraints g = new GridBagConstraints();
        g.fill = GridBagConstraints.BOTH;
        for (int i = 0; i < l.length; i++) {
            l[i].setPreferredSize(new Dimension(20, l[i].getPreferredSize().height));
            l[i].setMinimumSize(l[i].getPreferredSize());
            g.weightx = peso[i];
            g.insets = new Insets(0, i == 0 ? 0 : 3, 0, 0);
            f.add(l[i], g);
        }
        return f;
    }
    private static JComponent hueco(int alto) { return (JComponent) Box.createVerticalStrut(alto); }
    private static JPanel columnaFtx1(JComponent... l) {
        JPanel p = new JPanel();
        p.setOpaque(false);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        for (JComponent c : l) { c.setAlignmentX(Component.LEFT_ALIGNMENT); c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height)); p.add(c); }
        return p;
    }

    private JPanel crearPanelYaesu(String modelo) {
        String corto = modeloCorto(modelo);
        boolean sq100 = modelo.contains("991") || modelo.contains("FTDX10") || modelo.contains("FTDX101") || modelo.contains("FT-710");
        boolean mg100 = modelo.contains("991") || modelo.contains("DX1200") || modelo.contains("DX3000") || modelo.contains("FTDX10")
                || modelo.contains("FTDX101") || modelo.contains("FT-710");
        // Potencia: solo donde Hamlib la da en vatios (5-100; 5-200 en la FTDX101MP)
        int pwrMax = modelo.contains("FTDX101MP") ? 200
                : (modelo.contains("991") || modelo.contains("FT-950") || modelo.contains("DX1200") || modelo.contains("DX3000")
                || modelo.contains("FTDX10") || modelo.contains("FTDX101D") || modelo.contains("FT-710")) ? 100 : 0;
        boolean pr0 = modelo.contains("991") || modelo.contains("FT-710") || modelo.contains("DX1200") || modelo.contains("DX3000") || modelo.contains("FTDX101");
        boolean lk74 = modelo.contains("DX1200") || modelo.contains("DX3000") || modelo.contains("DX5000") || modelo.contains("FTDX101");
        String noTiene = "La " + corto + " no tiene esta función por el cable (o se maneja en la emisora)";
        java.util.function.IntFunction<String> pct = v -> Math.round(v * 100f / 255) + "";
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBackground(new Color(15, 24, 38));
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(app.TEMA_LINEA), BorderFactory.createEmptyBorder(6, 8, 6, 8)));
        JPanel mandos = new JPanel(new GridLayout(4, 2, HUECO_COL, 3));
        mandos.setOpaque(false);
        mandos.add(mandoEmisora("AF", "Volumen", 0, 255, pct, v -> String.format("AG0%03d;", v)));
        if (pwrMax > 0) {
            JPanel fPwr = mandoEmisora("PWR", "Potencia de salida (la " + corto + " baja hasta 5 W)", 5, pwrMax, v -> v + " W", v -> String.format("PC%03d;", v));
            if (modelo.contains("991") && fPwr.getLayout() instanceof BorderLayout bl
                    && bl.getLayoutComponent(BorderLayout.WEST) instanceof JLabel nl) lblPwr991 = nl;   // 2.33: dice de qué modo es la potencia
            mandos.add(fPwr);
        }
        else mandos.add(mandoNoDisponible("PWR", noTiene));
        mandos.add(mandoEmisora("RF", "Ganancia de RF", 0, 255, pct, v -> String.format("RG0%03d;", v)));
        if (mg100) mandos.add(mandoEmisora("MIC", "Ganancia del micrófono", 0, 100, v -> v + "", v -> String.format("MG%03d;", v)));
        else mandos.add(mandoEmisora("MIC", "Ganancia del micrófono", 0, 255, pct, v -> String.format("MG%03d;", v)));
        if (sq100) mandos.add(mandoEmisora("SQL", "Squelch", 0, 100, v -> v + "", v -> String.format("SQ0%03d;", v)));
        else mandos.add(mandoEmisora("SQL", "Squelch", 0, 255, pct, v -> String.format("SQ0%03d;", v)));
        mandos.add(mandoEmisora("KEY", "Velocidad del manipulador (CW)", 4, 60, v -> v + " wpm", v -> String.format("KS%03d;", v)));
        JPanel funciones = new JPanel(new GridLayout(2, 6, 3, 4));
        funciones.setOpaque(false);
        // 2.56: faltaba AUTO y, con la emisora en automático, ponía «AGC S». La FT-450 no tiene medio: en su manual, 2 y 3 son lento
        if (modelo.contains("FT-450")) funciones.add(botonCiclo(new String[]{"AGC OFF", "AGC F", "AGC S", "AGC AUTO"}, new String[]{"GT00;", "GT01;", "GT03;", "GT04;"},
                "AGC: OFF → rápido (F) → lento (S) → automático"));
        else funciones.add(botonCiclo(new String[]{"AGC OFF", "AGC F", "AGC M", "AGC S", "AGC AUTO"}, new String[]{"GT00;", "GT01;", "GT02;", "GT03;", "GT04;"},
                "AGC: OFF → rápido (F) → medio (M) → lento (S) → automático"));
        funciones.add(botonFuncion("ATT", "RA01;", "RA00;", "Atenuador ON/OFF"));
        funciones.add(botonFuncion("PRE", "PA01;", "PA00;", "Preamplificador ON/OFF (IPO = apagado)"));
        funciones.add(botonFuncion("NB", "NB01;", "NB00;", "Supresor de ruido (Noise Blanker)"));
        funciones.add(botonFuncion("N.R.", "NR01;", "NR00;", "Reducción de ruido DSP"));
        if (modelo.contains("FT-450")) funciones.add(botonNoDisponible("DNF", noTiene));
        else funciones.add(botonFuncion("DNF", "BC01;", "BC00;", "DNF: filtro de muesca automático, quita pitidos y portadoras"));
        if (pr0) funciones.add(botonFuncion("PROC", "PR01;", "PR00;", "Procesador de voz"));
        else funciones.add(botonNoDisponible("PROC", noTiene));
        funciones.add(botonFuncion("VOX", "VX1;", "VX0;", "VOX"));
        funciones.add(botonFuncion("BK-IN", "BI1;", "BI0;", "Break-in de CW"));
        funciones.add(botonFuncion("LOCK", lk74 ? "LK7;" : "LK1;", lk74 ? "LK4;" : "LK0;", "Bloqueo del dial"));
        for (Component c : funciones.getComponents()) if (c instanceof AbstractButton ab) { ab.setFont(new Font("Arial", Font.BOLD, 10)); ab.setMargin(new Insets(5, 0, 5, 0)); }
        if (modelo.contains("991")) lectoresEmisora.put("FA", this::respuestaFaFt891);   // VFO A/B como en la FT-891 (no tiene VS)
        // 2.04: FTDX10 y FT-710: ancho del filtro (SH00xx) y desplazamiento (IS00±xxxx), como Hamlib
        JPanel filtroY = null;
        if (filtrosFtdx10(modelo)) {
            filtroY = new JPanel(new GridLayout(1, 2, HUECO_COL, 3));
            filtroY.setOpaque(false);
            JPanel pAncho = mandoEmisora("WIDTH", "Ancho del filtro (depende del modo: SSB o CW/datos)", 0, 23,
                    this::textoAnchoYaesu, v -> String.format("SH00%02d;", v));
            slAnchoYaesu = sliderDe(pAncho);
            filtroY.add(pAncho);
            JPanel pShift = mandoEmisora("SHIFT", "Desplazamiento del filtro (IF SHIFT), de −1200 a +1200 Hz",
                    -1200, 1200, v -> (v == 0 ? "0" : String.format("%+d", Math.round(v / 20f) * 20)) + " Hz",
                    v -> String.format("IS00%+05d;", Math.round(v / 20f) * 20));
            JSlider slShift = sliderDe(pShift);
            if (slShift != null) {
                slShift.setValue(0);
                lectoresEmisora.put("IS0", carga -> {   // "IS00+0400": se lee con su signo
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("([+-])(\\d{1,4})").matcher(carga);
                    if (!m.find() || recienUsado(slShift)) return;
                    int v = Integer.parseInt(m.group(2)) * (m.group(1).equals("-") ? -1 : 1);
                    ponerDesdeEmisora(slShift, () -> { slShift.setValue(Math.max(-1200, Math.min(1200, v))); slShift.putClientProperty("tocado", Boolean.TRUE); slShift.repaint(); });
                });
            }
            filtroY.add(pShift);
            refrescarAnchoYaesu();
        }
        JLabel nota = new JLabel("<html>" + corto + (filtroY != null ? " · CONTOUR y medidor se manejan en la emisora.</html>"
                : " · filtros, CONTOUR y medidor se manejan en la emisora.</html>"));
        nota.setFont(new Font("Arial", Font.PLAIN, 10));
        nota.setForeground(new Color(143, 166, 200));
        java.util.List<JComponent> bloquesY = new ArrayList<>(java.util.List.of(mandos));
        if (filtroY != null) bloquesY.addAll(java.util.List.of((JComponent) Box.createVerticalStrut(5), rotuloSeccion("FILTRO"), (JComponent) Box.createVerticalStrut(2), filtroY));
        bloquesY.addAll(java.util.List.of((JComponent) Box.createVerticalStrut(5), rotuloSeccion("FUNCIONES"), (JComponent) Box.createVerticalStrut(2),
                funciones));
        bloquesY.addAll(java.util.List.of((JComponent) Box.createVerticalStrut(4), nota));
        for (JComponent c : bloquesY) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
            p.add(c);
        }
        anadirAcoplar(p, modelo);
        p.add(Box.createVerticalGlue());
        for (JComponent c : controlesSoloCat) c.setEnabled(app.catConectado);
        return p;
    }

    // ============= 2.47: PESTAÑA COMPLETA DE LA FTDX10, LA FT-991/991A, LA FT-710 Y LA FTDX101 =============
    /** Yaesu con la pestaña completa: los mandos y botones de la FT-891 más lo propio de cada una. FTDX10 incluye FTDX101. */
    static boolean yaesuCompleta(String m) { return m != null && (m.contains("991") || m.contains("FT-710") || m.contains("FTDX10")); }

    /**
     * Órdenes de sus manuales CAT (FTDX10, FT-991A y FTDX101) contrastadas con Hamlib; las de la FT-710, según Hamlib. En lo que cambia de
     * una a otra: AMP 2 (PA02), atenuador de 6, 12 y 18 dB (la 991, solo ON/OFF), retardos en milisegundos (991) o en clave de 00 a 33,
     * filtro (SH0nn e IS0±nnnn en la 991; SH00nn e IS00±nnnn en las demás) y AMC (AO, todas menos la 991).
     * El medidor que enseña su pantalla se elige en la emisora: aquí se ven todos a la vez encima del VFO.
     */
    private JPanel crearPanelYaesuCompleto(String modelo) {
        final boolean es991 = modelo.contains("991"), es101 = modelo.contains("FTDX101");
        final int pwrMax = modelo.contains("FTDX101MP") ? 200 : 100;
        prUnoDos = prSeguro = false;
        String corto = modeloCorto(modelo);
        java.util.function.IntFunction<String> pct = v -> Math.round(v * 100f / 255) + "", tal = v -> v + "";
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBackground(new Color(15, 24, 38));
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(app.TEMA_LINEA), BorderFactory.createEmptyBorder(3, 8, 2, 8)));

        JPanel mandos = new JPanel(new GridLayout(0, 2, HUECO_COL, 0));
        mandos.setOpaque(false);
        mandos.add(mandoEmisora("AF", "Volumen", 0, 255, pct, v -> String.format("AG0%03d;", v)));
        JPanel fPwr = mandoEmisora("PWR", "Potencia de salida (la " + corto + " baja hasta 5 W)", 5, pwrMax, v -> v + " W", v -> String.format("PC%03d;", v));
        if (es991 && fPwr.getLayout() instanceof BorderLayout bl && bl.getLayoutComponent(BorderLayout.WEST) instanceof JLabel nl) lblPwr991 = nl;   // 2.33: dice de qué modo es
        mandos.add(fPwr);
        mandos.add(mandoEmisora("RF", "Ganancia de RF", 0, 255, pct, v -> String.format("RG0%03d;", v)));
        mandos.add(mandoEmisora("MIC", "Ganancia del micrófono", 0, 100, tal, v -> String.format("MG%03d;", v)));
        mandos.add(mandoEmisora("SQL", "Squelch", 0, 100, tal, v -> String.format("SQ0%03d;", v)));
        mandos.add(mandoEmisora("PROC", "Nivel del procesador de voz", 0, 100, tal, v -> String.format("PL%03d;", v)));
        mandos.add(mandoEmisora("NB", "Nivel del supresor de ruido", 0, 10, tal, v -> String.format("NL0%03d;", v)));
        mandos.add(mandoEmisora("N.R.", "Nivel de la reducción de ruido DSP", 1, 15, tal, v -> String.format("RL0%02d;", v), 2));
        mandos.add(mandoEmisora("MON", "Volumen del monitor", 0, 100, tal, v -> String.format("ML1%03d;", v)));
        mandos.add(mandoEmisora("VOX", "Sensibilidad del VOX", 0, 100, tal, v -> String.format("VG%03d;", v)));
        mandos.add(mandoRetardo("V.DLY", "Retardo del VOX", "VD", es991));
        mandos.add(mandoRetardo("BK.D", "Retardo de la semi break-in (CW)", "SD", es991));
        mandos.add(mandoEmisora("KEY", "Velocidad del manipulador (CW)", 4, 60, v -> v + " wpm", v -> String.format("KS%03d;", v)));
        mandos.add(mandoEmisora("PITCH", "Tono de CW", 0, 75, v -> (300 + v * 10) + " Hz", v -> String.format("KP%02d;", v), 2));

        // Filtro
        JPanel filtro = new JPanel(new GridLayout(0, COL_FILTRO, HUECO_COL, 0));
        filtro.setOpaque(false);
        JPanel pAncho = mandoLeido("WIDTH", "Ancho del filtro (depende del modo: SSB o CW/datos)", 0, 23, this::textoAnchoYaesu,
                v -> !es991 ? String.format("SH00%02d;", v)
                        : v == 0 ? "SH000;" : String.format("NA0%d;SH0%02d;", anchosYaesu()[Math.min(v, anchosYaesu().length - 1)] <= (modoEsSsb() ? 1800 : 500) ? 1 : 0, v),
                carga -> { String d = carga.replaceAll("[^0-9]", ""); return d.length() < 2 ? null : Integer.valueOf(d.substring(d.length() - 2)); });
        slAnchoYaesu = sliderDe(pAncho);
        filtro.add(pAncho);
        JPanel pShift = mandoLeido("SHIFT", "Desplazamiento del filtro (IF SHIFT), de −1200 a +1200 Hz", -60, 60, v -> textoShift(v * 20),
                v -> String.format(es991 ? "IS0%+05d;" : "IS00%+05d;", v * 20),
                carga -> {   // «IS00+0400» o «IS0+0400»: se lee con su signo
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("([+-])(\\d{1,4})").matcher(carga);
                    return m.find() ? Integer.valueOf(Math.round(Integer.parseInt(m.group(2)) / 20f) * (m.group(1).equals("-") ? -1 : 1)) : null;
                });
        centrar(sliderDe(pShift), 0);
        filtro.add(pShift);
        filtro.add(mandoEmisora("CONT.", "Frecuencia del CONTOUR", 10, 3200, v -> hzTexto(v), v -> String.format("CO01%04d;", v), 4));
        filtro.add(mandoEmisora("NOTCH", "Frecuencia del filtro NOTCH manual", 1, 320, v -> hzTexto(v * 10), v -> String.format("BP01%03d;", v)));
        JPanel pApf = mandoEmisora("APF", "Filtro de pico de audio (CW): desplazamiento", 0, 50, v -> textoShift((v - 25) * 10), v -> String.format("CO03%04d;", v), 4);
        centrar(sliderDe(pApf), 25);
        filtro.add(pApf);
        if (!es991) filtro.add(mandoEmisora("AMC", "AMC: control automático del nivel del micrófono", 1, 100, tal, v -> String.format("AO%03d;", v)));   // en el hueco libre

        // Funciones
        JPanel funciones = new JPanel(new GridLayout(0, columnasFunciones(), 3, 4));
        funciones.setOpaque(false);
        funciones.add(botonCiclo(new String[]{"AGC OFF", "AGC F", "AGC M", "AGC S", "AGC AUTO"},
                new String[]{"GT00;", "GT01;", "GT02;", "GT03;", "GT04;"}, "AGC: OFF → rápido (F) → medio (M) → lento (S) → automático"));
        if (es991) funciones.add(botonFuncion("ATT", "RA01;", "RA00;", "Atenuador ON/OFF"));
        else funciones.add(botonCiclo(new String[]{"ATT", "ATT 6", "ATT 12", "ATT 18"}, new String[]{"RA00;", "RA01;", "RA02;", "RA03;"}, "Atenuador: OFF → 6 → 12 → 18 dB"));
        funciones.add(botonCiclo(new String[]{"IPO", "AMP 1", "AMP 2"}, new String[]{"PA00;", "PA01;", "PA02;"},
                "Preamplificador: IPO (sin preamplificador) → AMP 1 → AMP 2"));
        funciones.add(botonFuncion("NB", "NB01;", "NB00;", "Supresor de ruido (Noise Blanker)"));
        funciones.add(botonFuncion("N.R.", "NR01;", "NR00;", "Reducción de ruido DSP (el nivel se ajusta arriba)"));
        funciones.add(botonFuncion("DNF", "BC01;", "BC00;", "DNF: filtro de muesca automático, quita pitidos y portadoras"));
        funciones.add(botonFuncion("NAR", "NA01;", "NA00;", "NARROW: filtro estrecho"));
        funciones.add(botonFuncion("NOTCH", "BP00001;", "BP00000;", "Filtro NOTCH manual (la frecuencia se ajusta arriba)"));
        funciones.add(botonFuncion("CONT.", "CO000001;", "CO000000;", "CONTOUR: realza o atenúa una parte del audio (frecuencia arriba)"));
        funciones.add(botonFuncion("APF", "CO020001;", "CO020000;", "APF: filtro de pico de audio para CW"));
        funciones.add(botonProcesador("PROC", '0', "Procesador de voz"));
        funciones.add(botonProcesador("MIC EQ", '1', "Ecualizador paramétrico del micrófono ON/OFF"));
        funciones.add(botonFuncion("VOX", "VX1;", "VX0;", "VOX"));
        funciones.add(botonFuncion("MON", "ML0001;", "ML0000;", "Monitor: escuchar por el altavoz lo que transmites"));
        funciones.add(botonFuncion("BK-IN", "BI1;", "BI0;", "Break-in de CW"));
        funciones.add(botonFuncion("KEYER", "KR1;", "KR0;", "Manipulador electrónico interno"));
        funciones.add(botonFuncion("LOCK", es101 ? "LK7;" : "LK1;", es101 ? "LK4;" : "LK0;", "Bloqueo del dial"));
        if (es991 || es101) funciones.add(botonFuncion("FAST", "FS1;", "FS0;", "Paso rápido del dial"));
        funciones.add(botonFuncion("TUNER", "AC001;", "AC000;", "Acoplador de antena interno ON/OFF.\nPara sintonizar (que transmite) usa el botón ACOPLAR."));
        for (Component c : funciones.getComponents()) if (c instanceof AbstractButton ab) { ab.setFont(new Font("Arial", Font.BOLD, 10)); ab.setMargin(margenFuncion()); }

        if (es991) lectoresEmisora.put("FA", this::respuestaFaFt891);   // VFO A/B como en la FT-891 (no tiene VS)
        // ACOPLAR y, a su lado, el aviso de que está en pruebas
        JLabel nota = new JLabel("EN PRUEBAS: si algo no responde, avísanos.");
        nota.setToolTipText("Los mandos de la " + corto + " están hechos según el manual de Yaesu, sin haberla probado: si alguno no responde, avísanos");
        nota.setFont(new Font("Arial", Font.PLAIN, 10));
        nota.setForeground(new Color(143, 166, 200));
        JPanel ultima = new JPanel(new BorderLayout());   // 2.49: ACOPLAR va en la fila de REPETIR CQ, y aquí solo el aviso
        ultima.setOpaque(false);
        ultima.add(nota);
        for (JComponent c : new JComponent[]{mandos, (JComponent) Box.createVerticalStrut(3), filtro, (JComponent) Box.createVerticalStrut(4), funciones,
                (JComponent) Box.createVerticalStrut(4), filaMensajes(), (JComponent) Box.createVerticalStrut(4), filaExtras(true, acopladorInterno(modelo) == null ? null : botonAcoplar(modelo, "ACOPLAR")), (JComponent) Box.createVerticalStrut(2), ultima}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
            p.add(c);
        }
        p.add(Box.createVerticalGlue());
        refrescarAnchoYaesu();
        for (JComponent c : controlesSoloCat) c.setEnabled(app.catConectado);
        return conBarra(p);
    }

    /** Botones de funciones por fila: en pantallas pequeñas, menos, para que se lea el nombre entero. */
    private static int columnasFunciones() { return LibroGuardiaUI.PANTALLA_PEQUENA ? 5 : 7; }
    private static Insets margenFuncion() { return LibroGuardiaUI.PANTALLA_PEQUENA ? new Insets(3, -2, 3, -2) : new Insets(2, 0, 2, 0); }   // 2.49: un punto menos, para que quepa la fila nueva

    /** Deja un mando en su punto de reposo hasta que la emisora diga el suyo, sin mandarle nada. */
    private void centrar(JSlider sl, int v) {
        if (sl == null) return;
        boolean antes = actualizandoDesdeEmisora;
        actualizandoDesdeEmisora = true;
        try { sl.setValue(v); } finally { actualizandoDesdeEmisora = antes; }
        for (Component c : sl.getParent().getComponents()) if (c instanceof JLabel l && c == ((BorderLayout) sl.getParent().getLayout()).getLayoutComponent(BorderLayout.EAST)) l.setText("—");
        sl.putClientProperty("tocado", null);
    }

    /** Clave de los retardos de la FTDX10, la FT-710 y la FTDX101: 00 = 30 ms, 01 = 50, 02 = 100, 03 = 150, 04 = 200, 05 = 250, 06 = 300… 33 = 3000. */
    static int msRetardo(int clave) { return clave <= 5 ? new int[]{30, 50, 100, 150, 200, 250}[Math.max(0, clave)] : (Math.min(33, clave) - 3) * 100; }
    static int claveRetardo(int ms) {
        int mejor = 0;
        for (int k = 1; k <= 33; k++) if (Math.abs(msRetardo(k) - ms) < Math.abs(msRetardo(mejor) - ms)) mejor = k;
        return mejor;
    }

    /**
     * Retardo del VOX (VD) o del break-in (SD). La FT-991 los da en milisegundos, con cuatro cifras; la FTDX10, la FT-710 y la FTDX101,
     * con una clave de dos cifras. Si la emisora contesta de la otra forma, se le habla como ella habla.
     */
    private JPanel mandoRetardo(String nombre, String ayuda, String orden, boolean enMilisegundos) {
        boolean[] ms = {enMilisegundos};
        return mandoLeido(nombre, ayuda, 0, 33, v -> msRetardo(v) + " ms", v -> orden + (ms[0] ? String.format("%04d;", msRetardo(v)) : String.format("%02d;", v)), carga -> {
            String d = carga.replaceAll("[^0-9]", "");
            if (d.length() < 2) return null;
            ms[0] = d.length() >= 4;
            return ms[0] ? claveRetardo(Integer.parseInt(d.substring(0, 4))) : Math.min(33, Integer.parseInt(d.substring(0, 2)));
        });
    }

    /**
     * PROC (PR0x) y MIC EQ (PR1x). Los manuales de estas emisoras dicen 1 = apagado y 2 = encendido, pero Hamlib avisa de que es una errata y
     * usa 0 y 1, como la FT-891. Como no se sabe de seguro cuál usa cada una, se aprende de lo que contesta: un 0 o un 2 lo aclaran; y si se
     * apaga con 0 y sigue diciendo 1, es que 1 es «apagado». Los dos botones aprenden a la vez: van igual.
     */
    private volatile boolean prUnoDos = false, prSeguro = false;
    private JToggleButton botonProcesador(String texto, char cual, String ayuda) {
        JToggleButton t = botonSeleccion(texto);
        t.setToolTipText(ayuda);
        long[] apagadoMs = {0};
        t.addActionListener(e -> {
            if (!emisoraConOrdenesDsp()) { t.setSelected(!t.isSelected()); return; }
            boolean on = t.isSelected();
            t.putClientProperty("usadoMs", System.currentTimeMillis());
            apagadoMs[0] = on ? 0 : System.currentTimeMillis();
            // y se le pregunta enseguida cómo ha quedado, para aprenderlo cuanto antes
            ordenDirecta(texto + (on ? " ON" : " OFF"), "PR" + cual + (prUnoDos ? on ? '2' : '1' : on ? '1' : '0') + ";" + (prSeguro ? "" : "PR" + cual + ";"));
        });
        lectoresEmisora.put("PR" + cual, carga -> {
            if (carga.isEmpty()) return;
            char c = carga.charAt(0);
            if (c == '0') { prUnoDos = false; prSeguro = true; }
            else if (c == '2') { prUnoDos = true; prSeguro = true; }
            else if (c == '1' && !prSeguro && apagadoMs[0] > 0 && System.currentTimeMillis() - apagadoMs[0] > 150) { prUnoDos = true; prSeguro = true; }
            if (recienUsado(t)) return;
            boolean on = c == (prUnoDos ? '2' : '1');
            ponerDesdeEmisora(t, () -> t.setSelected(on));
        });
        botonFuncionPorTexto.put(texto, t);
        controlesSoloCat.add(t);
        return t;
    }

    // ============= 2.47: MENSAJES DE VOZ GRABADOS EN LA EMISORA =============
    private volatile int mensajeSonando = 0;      // CH que está sonando (0 = ninguno)

    /**
     * CH 1 a CH 5: la emisora TRANSMITE el mensaje que tiene grabado en esa memoria (orden PB0n de los manuales CAT de Yaesu; PB00 lo corta).
     * Solo al pulsar el botón, nunca solo. No hace falta tarjeta de sonido. La primera vez se explica y se pregunta.
     */
    private JPanel filaMensajes() {
        boolean peq = LibroGuardiaUI.PANTALLA_PEQUENA;
        JPanel f = new JPanel(peq ? new GridBagLayout() : new GridLayout(1, 7, 3, 4));
        f.setOpaque(false);
        JButton ayuda = botonCtrl("VOZ ?");
        ayuda.setToolTipText("Mensajes de voz: qué son y cómo se graban");
        ayuda.addActionListener(e -> explicarMensajes(0));
        f.add(ayuda);
        JButton[] ch = new JButton[5];
        botonesMensaje = ch;   // 2.49: para «Repetir CQ»
        for (int i = 1; i <= 5; i++) {
            int n = i;
            JButton b = ch[i - 1] = botonCtrl("CH " + i);
            b.setToolTipText("La emisora TRANSMITE el mensaje de voz que tienes grabado en su memoria " + i);
            b.addActionListener(e -> ponerMensaje(n, ch));
            controlesSoloCat.add(b);
            f.add(b);
        }
        JButton parar = botonCtrl("PARAR");
        parar.setToolTipText("Corta el mensaje de voz");
        parar.addActionListener(e -> { mensajeSonando = 0; if (emisoraConOrdenesDsp()) ordenDirecta("Mensaje de voz parado", "PB00;"); });
        controlesSoloCat.add(parar);
        f.add(parar);
        for (Component c : f.getComponents()) { c.setFont(new Font("Arial", Font.BOLD, 10)); ((AbstractButton) c).setMargin(new Insets(peq ? 3 : 2, 0, peq ? 3 : 2, 0)); }
        if (peq) {   // en pantallas pequeñas, «VOZ ?» y «PARAR» más anchos que los CH, para que se lean enteros
            GridBagConstraints g = new GridBagConstraints();
            g.fill = GridBagConstraints.BOTH;
            for (int i = 0; i < 7; i++) {
                JComponent c = (JComponent) f.getComponent(i);
                boolean extremo = i == 0 || i == 6;
                c.setPreferredSize(new Dimension(extremo ? 44 : 30, c.getPreferredSize().height));
                c.setMinimumSize(c.getPreferredSize());
                g.weightx = extremo ? 1.5 : 1;
                g.insets = new Insets(0, i == 0 ? 0 : 3, 0, 0);
                ((GridBagLayout) f.getLayout()).setConstraints(c, g);
            }
        }
        return f;
    }

    /** FT-891: ¿se ve en la emisora la lista REC SETTING (menú 05-11)? "1" sí, "0" no (así viene de fábrica), "" aún no se sabe. */
    private volatile String listaRec891 = "";

    private void ponerMensaje(int n, JButton[] ch) {
        if (RepetirCq.llamando()) { RepetirCq.pararDesdeFuera(); return; }   // 2.49
        if (!emisoraConOrdenesDsp()) return;
        if (!app.catConectado) { ordenDirecta("CH " + n, ""); return; }   // sale el aviso de siempre («Primero pulsa Conectar CAT»)
        if (emisoraTransmitiendo || txPedidoSend || txDigitales) { avisoCtrl("Ya está transmitiendo: el mensaje CH " + n + " no se ha enviado"); return; }
        if ("CW".equals(modoActualCtrl)) { avisoCtrl("Los mensajes de voz son para fonía (LSB, USB o AM)"); return; }
        if (!"SI".equals(LibroGuardiaUI.ConfigApp.get("MENSAJES_VOZ_SABIDO", "NO")) && !explicarMensajes(n)) return;
        mensajeSonando = n;
        // Con BK-IN apagado, el mensaje solo se oye por el altavoz de la emisora (manuales de la FTDX10 y la FT-991A): se enciende
        // para este mensaje y luego se deja como estaba. La FT-891 lo lleva en su lista REC SETTING, con el nombre PB: eso se pone allí.
        JToggleButton bk = panelEs891 ? null : botonFuncionPorTexto.get("BK-IN");
        boolean ponerBk = bk != null && !bk.isSelected();
        ordenDirecta("Mensaje de voz CH " + n, (ponerBk ? "BI1;" : "") + "PB0" + n + ";");
        if (ponerBk) bkInQueda(true);
        long desde = System.currentTimeMillis();
        boolean[] visto = {false};
        ch[n - 1].putClientProperty(BotonEmisoraUI.EN_USO, Boolean.TRUE);
        ch[n - 1].repaint();
        javax.swing.Timer vigila = new javax.swing.Timer(200, null);
        vigila.addActionListener(e -> {
            long lleva = System.currentTimeMillis() - desde;
            visto[0] |= emisoraTransmitiendo;
            boolean mudo = !visto[0] && lleva > 4000;
            if (mensajeSonando == n && app.catConectado && !mudo && !(visto[0] && !emisoraTransmitiendo) && lleva < (panelFtx1 ? 100_000 : 30_000)) return;   // 2.65: los de la FTX-1 duran hasta 90 segundos
            if (mudo && mensajeSonando == n) avisoCtrl("No transmite el mensaje CH " + n + (panelEs891 ? ": ¿está grabado, y PB encendido? Mira «VOZ ?»" : ": ¿está grabado? Mira «VOZ ?»"));
            if (mensajeSonando == n) mensajeSonando = 0;
            vigila.stop();
            if (ponerBk && app.catConectado) { ordenDirecta("BK-IN, como estaba", "BI0;"); bkInQueda(false); }
            ch[n - 1].putClientProperty(BotonEmisoraUI.EN_USO, null);
            ch[n - 1].repaint();
        });
        vigila.start();
    }

    private void avisoCtrl(String t) {
        if (lblCtrlEstado == null) return;
        lblCtrlEstado.setForeground(new Color(255, 170, 90));
        lblCtrlEstado.setText(t);
    }

    /** Qué son los mensajes de voz y cómo se graban. Con n > 0 pregunta antes de transmitir el primero; devuelve true si se dice que sí. */
    private boolean explicarMensajes(int n) {
        boolean es891 = panelEs891;
        String ancho = "<html><div style='width:" + (LibroGuardiaUI.PANTALLA_PEQUENA ? 330 : 380) + "px'>";
        JPanel cuerpo = new JPanel();
        cuerpo.setLayout(new BoxLayout(cuerpo, BoxLayout.Y_AXIS));
        java.util.function.Consumer<JComponent> pon = c -> { c.setAlignmentX(Component.LEFT_ALIGNMENT); cuerpo.add(c); cuerpo.add(Box.createVerticalStrut(8)); };
        pon.accept(new JLabel(ancho + "Los botones <b>CH 1 a CH 5</b> hacen que la emisora <b>transmita</b> el mensaje de voz que tengas "
                + "grabado en ella. <b>PARAR</b> lo corta. No hace falta tarjeta de sonido.</div></html>"));
        if (es891) {
            boolean seVe = listaRec891.startsWith("1");
            JButton grabar = new JButton("Grabar desde aquí…");   // 2.55
            grabar.addActionListener(e -> { SwingUtilities.getWindowAncestor(grabar).dispose(); SwingUtilities.invokeLater(() -> GrabarMensaje.abrir(app)); });
            pon.accept(grabar);
            pon.accept(new JLabel(ancho + "<b>Cómo se graban en la propia FT-891</b><br>1. La lista <b>REC SETTING</b> viene escondida de fábrica"
                    + (seVe ? ". En la tuya ya está a la vista." : app.catConectado ? ": pulsa este botón y la emisora la enseñará."
                    : ": conecta el CAT y vuelve aquí, o ponla en su menú 05-11.") + "</div></html>"));
            if (!seVe && app.catConectado) {
                JButton ver = new JButton("Enseñar REC SETTING en la emisora");
                ver.addActionListener(e -> {
                    if (!emisoraConOrdenesDsp()) return;
                    ordenDirecta("Lista REC SETTING a la vista (menú 05-11)", "EX05111;");
                    ver.setEnabled(false);
                    ver.setText("Hecho: ya está en la emisora");
                });
                pon.accept(ver);
            }
            pon.accept(new JLabel(ancho + "2. Pon la emisora en LSB o USB.<br>"
                    + "3. Pulsa la tecla <b>F</b> varias veces, hasta ver <b>REC SETTING</b>.<br>"
                    + "4. Gira el mando <b>MULTI</b> hasta <b>MEM</b> y púlsalo: parpadea REC.<br>"
                    + "5. Gira <b>MULTI</b> para elegir de CH1 a CH5 y púlsalo.<br>"
                    + "6. Pulsa un momento el PTT del micro y habla (20 segundos como mucho).<br>"
                    + "7. Para acabar, gira <b>MULTI</b> hasta <b>MEM</b> y púlsalo.<br>"
                    + "8. Gira <b>MULTI</b> hasta <b>PB</b> y púlsalo, para que lo transmita. Con PB apagado, el mensaje solo se oye en la emisora: sirve para probarlo.<br>"
                    + "9. Deja pulsada la tecla <b>F</b> un segundo para salir.</div></html>"));
        } else if (panelFtx1) {   // 2.65: su manual, «Memoria de voz»
            pon.accept(new JLabel(ancho + "<b>Cómo se graban en la FTX-1</b> (hace falta una tarjeta microSD en la emisora)<br>"
                    + "1. Pon la emisora en LSB, USB, AM o FM.<br>"
                    + "2. Deja pulsado el mando <b>FUNC</b> y toca <b>MESSAGE</b>.<br>"
                    + "3. Toca <b>MEM</b>: parpadea REC.<br>"
                    + "4. Toca el número, del <b>1</b> al <b>5</b>.<br>"
                    + "5. Pulsa un momento el PTT del micro y habla (90 segundos como mucho).<br>"
                    + "6. Para acabar, pulsa otra vez el PTT (o suéltalo, si lo tenías pulsado).</div></html>"));
            pon.accept(new JLabel(ancho + "Para transmitirlos hace falta <b>BK-IN</b>: si está apagado, Bitácora 26 lo enciende y luego lo deja como estaba.</div></html>"));
        } else pon.accept(new JLabel(ancho + "<b>Cómo se graban</b><br>En la propia emisora, con su micrófono: míralo en su manual, en <b>Voice Memory</b>. "
                + "Para transmitirlos hace falta <b>BK-IN</b>: si está apagado, Bitácora 26 lo enciende y luego lo deja como estaba.</div></html>"));
        if (n == 0) {
            JOptionPane.showMessageDialog(app, cuerpo, "Mensajes de voz", JOptionPane.PLAIN_MESSAGE);
            return false;
        }
        JCheckBox nunca = new JCheckBox("No volver a preguntar", true);
        pon.accept(nunca);
        Object[] op = {"Transmitir CH " + n, "Cancelar"};
        if (JOptionPane.showOptionDialog(app, cuerpo, "Mensajes de voz", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[1]) != 0) return false;
        if (nunca.isSelected()) LibroGuardiaUI.ConfigApp.put("MENSAJES_VOZ_SABIDO", "SI");
        return true;
    }

    // ======================= PARA «TENGO UN PROBLEMA…» (2.52: antes había otro informe solo para la emisora) =======================
    /** Lo que marcan ahora los medidores de cada VFO. */
    private String loQueMarcan() {
        String r = (vfoSabido ? "VFO " + (enVfoB() ? "B: " : "A: ") : "") + (medidores == null ? "" : medidores.paraInforme());
        return dobleEscucha && pantallaVfo != null ? r + " | el otro: " + pantallaVfo.lcdOtro.medidores.paraInforme() : r;
    }
    /** Cómo está la emisora: modelo, conexión, frecuencias, modos y medidores. Sin nada personal. */
    String paraInforme() {
        EmisoraConfig e = emisoraActiva();
        if (e == null) return "Ninguna emisora elegida";
        String r = e.modelo + " · " + (e.red() ? "por la red" : e.directa() ? "conexión directa, " + e.puerto + " a " + e.baudios + " baudios" : "por OmniRig, Rig " + e.rig)
                + (app.catConectado ? " · CAT conectado" : " · CAT sin conectar");
        if (!app.catConectado) return r;
        return r + "\nEn uso" + (vfoSabido ? " el VFO " + (enVfoB() ? "B" : "A") : "") + ": " + ultimaFreqCatHz + " Hz " + nombreModo(modoCrudo) + " (" + modoCrudo + ")"
                + (otraHz > 0 ? " · el otro: " + otraHz + " Hz " + otroModo : "") + (txSplitHz > 0 ? " · split, TX en " + txSplitHz : "")
                + (dosReceptores ? " · dos receptores, " + (dobleEscucha ? "escuchan los dos" : "escucha uno") : "") + (emisoraTransmitiendo ? " · TRANSMITIENDO" : "")
                + "\nMedidores: " + loQueMarcan();
    }

    // ============= 2.49: LOS FILTROS DE CADA BANDA Y EL WIDTH CLAVADO DE LA FT-891 =============
    final FiltrosBanda filtrosBanda = new FiltrosBanda(this);
    String bandaDe(long hz) { return app.bandaPorFrecuencia(hz); }
    private static int modoCat(RigCat rig) { try { return rig.getInt("Mode"); } catch (Exception e) { return 0; } }

    void filtrosPuestos(String banda) {
        SwingUtilities.invokeLater(() -> {
            if (lblCtrlEstado == null) return;
            lblCtrlEstado.setForeground(new Color(140, 230, 140));
            lblCtrlEstado.setText("✓ " + banda + ": tus filtros, como los dejaste");
        });
    }

    /** 2.51: en datos, al entrar, el filtro de fábrica (500 Hz) se ha abierto a 3.000 Hz; o no, y queda apuntado. */
    void filtroDeDatosAbierto(boolean si, String tiene) {
        registroCat("Filtro en datos: " + (si ? "abierto a 3.000 Hz" : "no se ha abierto (SH0" + tiene + ")"));
        if (si) SwingUtilities.invokeLater(() -> decirEstado("Datos: filtro abierto a 3.000 Hz", true));
    }

    private boolean avisoAnchoPuesto = false;
    /** El WIDTH no hace caso ni a la segunda: es un fallo de la propia FT-891, y se arregla pulsando A/B dos veces. */
    void anchoClavado(String pedido) {
        registroCat("WIDTH: la emisora no hace caso (se pidió SH0" + pedido + ")");
        SwingUtilities.invokeLater(() -> {
            if (avisoAnchoPuesto || !app.catConectado || modoSinAncho()) return;
            avisoAnchoPuesto = true;
            try {
                Object[] op = {"Arreglarlo", "Ahora no"};
                int r = JOptionPane.showOptionDialog(app, "<html><div style='width:330px'>Es un fallo de la propia emisora: a veces, después de cambiarlo muchas veces seguidas, "
                        + "deja de hacer caso.<br><br>Bitácora 26 puede arreglarlo: pulsa <b>A/B dos veces</b> por ti y se queda donde estaba.</div></html>",
                        "El WIDTH no responde", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[0]);
                if (r != 0 || !app.catConectado) return;
                if (transmiteEnPantalla()) { avisoCtrl("Está transmitiendo: vuelve a mover el WIDTH cuando acabe"); return; }
                enviarOrden("A/B dos veces, para arreglar el WIDTH", rig -> {
                    filtrosBanda.arreglando(pedido);
                    registroCat("WIDTH: SV; dos veces");
                    rig.orden("SV;");
                    dormirUnPoco(350);
                    rig.orden("SV;");
                    dormirUnPoco(350);
                    rig.orden("SH0" + pedido + ";");
                });
            } finally { avisoAnchoPuesto = false; }
        });
    }
    private static void dormirUnPoco(int ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }

    void anchoArreglado(boolean si) {
        registroCat("WIDTH: " + (si ? "arreglado" : "sigue sin hacer caso"));
        SwingUtilities.invokeLater(() -> {
            if (lblCtrlEstado == null) return;
            if (si) { lblCtrlEstado.setForeground(new Color(140, 230, 140)); lblCtrlEstado.setText("✓ Arreglado: el WIDTH vuelve a moverse"); }
            else avisoCtrl("El WIDTH sigue sin hacer caso: apaga la emisora y vuelve a encenderla");
        });
    }

    /** 2.49: los menús de la emisora (FT-891): lo que tiene puesto y lo que falta por preguntar. La ventana es VentanaMenus. */
    final MenusEmisora menus = new MenusEmisora();
    final Memorias870 memorias870 = new Memorias870();   // 2.62
    final MemoriasFtx1 memoriasFtx1 = new MemoriasFtx1();   // 2.65
    /** 2.65: la FTX-1 se pone en esa memoria, en el VFO que se usa. */
    void irAMemoriaFtx1(int n) { ordenDirecta("Memoria " + n, MemoriasFtx1.ordenIr(n, enVfoB())); }
    boolean esFtx1() { return panelFtx1 && app.catConectado; }
    /** 2.65: el repetidor y el subtono de una memoria de Bitácora 26 («-;600;T;885»), en la FTX-1. La separación es un menú suyo, uno por banda. */
    void ponerRepetidorFtx1(String cod) {
        String[] c = cod.split(";", -1);
        if (c.length != 4 || !esFtx1()) return;
        try {
            int kHz = Integer.parseInt(c[1]), v = Integer.parseInt(c[3]);
            long hz = ultimaFreqCatHz;
            StringBuilder sb = new StringBuilder();
            if (kHz > 0) sb.append(hz >= 300_000_000 ? String.format("EX010319%04d;", kHz / 50) : hz >= 76_000_000 ? String.format("EX010318%04d;", kHz / 50) : hz >= 50_000_000 ? String.format("EX010317%04d;", kHz) : String.format("EX010316%04d;", kHz));
            if (!c[0].isEmpty()) sb.append(c[0].equals("+") ? "OS01;" : c[0].equals("-") ? "OS02;" : "OS00;");
            int[] l = c[2].equals("D") ? YaesuTodoModo.DCS : YaesuTodoModo.CTCSS;
            int k = java.util.Arrays.binarySearch(l, v);
            if (!c[2].equals("N") && !c[2].isEmpty() && k >= 0) sb.append(String.format("CN0%d%03d;", c[2].equals("D") ? 1 : 0, k));
            switch (c[2]) { case "N" -> sb.append("CT00;"); case "T" -> sb.append("CT01;"); case "Q" -> sb.append("CT02;"); case "D" -> sb.append("CT03;"); default -> { } }
            ordenDirecta(YaesuTodoModo.decir(cod), sb.toString());
        } catch (NumberFormatException estropeado) { }
    }

    /** 2.49: cambia un menú (orden EX). «despues» corre en cuanto ha salido por el cable, para volver a leerlo. */
    void ordenMenu(String descripcion, String orden, Runnable despues) {
        registroCat("Orden a Rig " + app.rigSeleccionado + ": " + orden + "  (" + descripcion + ")");
        enviarOrden(descripcion, rig -> { rig.orden(orden); despues.run(); });
    }

    /** Envía una orden directa a la emisora (por ejemplo "NB1;"). No espera respuesta. */
    private void ordenDirecta(String descripcion, String comando) {
        if (!app.catConectado) { enviarOrden(descripcion, rig -> { }); return; }
        if (!emisoraConOrdenesDsp()) return;
        String orden = ordenFtx1(comando);   // 2.48: en la FTX-1, la del VFO en uso
        registroCat("Orden a Rig " + app.rigSeleccionado + ": " + orden + "  (" + descripcion + ")");
        enviarOrden(descripcion, rig -> rig.orden(orden));
    }

    // ===================== PESTAÑA "EMISORA" (mandos y filtros, al estilo Ham Radio Deluxe) =====================
    // Órdenes de la Kenwood TS-870. La emisora no devuelve (todavía) sus valores: los mandos marcan lo que se envía.
    private static final int[] SSB_LO = {0, 50, 100, 200, 300, 400, 500, 600, 700, 800, 900, 1000};
    private static final int[] SSB_HI = {1400, 1600, 1800, 2000, 2200, 2400, 2600, 2800, 3000, 3400, 4600, 6000};
    private static final int[] CW_WIDTH = {50, 80, 100, 150, 200, 300, 400, 500, 600, 1000, 2000};
    private static final int[] CW_SHIFT = {400, 450, 500, 550, 600, 650, 700, 750, 800, 850, 900, 950, 1000};

    private JLabel lblModeloEmisora;
    private JSlider slLo, slHi;
    private JLabel lblLoNombre, lblHiNombre, lblLoValor, lblHiValor;
    private int[] valoresLo = new int[0], valoresHi = new int[0];
    private boolean cargandoFiltros = false;

    private static String textoShift(int hz) {
        return hz == 0 ? "0 Hz" : String.format("%+d Hz", hz);
    }

    private static String hzTexto(int hz) {
        return hz >= 1000 ? String.format(java.util.Locale.GERMANY, "%.1f kHz", hz / 1000.0) : hz + " Hz";
    }

    /** Dibujo de los deslizadores como en la propuesta: pista oscura, relleno ámbar y botón claro. */
    static class DeslizadorEmisoraUI extends javax.swing.plaf.basic.BasicSliderUI {
        DeslizadorEmisoraUI(JSlider s) { super(s); }
        @Override protected Dimension getThumbSize() { return new Dimension(LibroGuardiaUI.PANTALLA_PEQUENA ? 9 : 12, 16); }
        @Override public void paintFocus(Graphics g) { }
        @Override public void paintTrack(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int y = trackRect.y + trackRect.height / 2 - 3;
            g2.setColor(new Color(44, 59, 85));
            g2.fillRoundRect(trackRect.x, y, trackRect.width, 6, 6, 6);
            int hasta = thumbRect.x + thumbRect.width / 2;
            boolean activo = slider.isEnabled() && slider.getClientProperty("tocado") != null;
            g2.setColor(activo ? LibroGuardiaUI.TEMA_AMBAR : new Color(110, 100, 70));
            g2.fillRoundRect(trackRect.x, y, Math.max(0, hasta - trackRect.x), 6, 6, 6);
            g2.dispose();
        }
        @Override public void paintThumb(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Rectangle r = thumbRect;
            g2.setPaint(new GradientPaint(0, r.y, new Color(244, 247, 251), 0, r.y + r.height,
                    slider.isEnabled() ? new Color(201, 212, 227) : new Color(140, 150, 165)));
            g2.fillRoundRect(r.x, r.y, r.width - 1, r.height - 1, 4, 4);
            g2.setColor(new Color(125, 142, 168));
            g2.drawRoundRect(r.x, r.y, r.width - 1, r.height - 1, 4, 4);
            g2.dispose();
        }
    }

    /** Medidor S (barra de colores). Sin lectura de la emisora se queda vacío. */
    private static class MedidorS extends JComponent {
        private int nivel = -1;   // 0..100, -1 = sin lectura
        private final int alto;
        MedidorS() { this(18); }
        MedidorS(int alto) { this.alto = alto; }
        void setNivel(int n) { nivel = n; repaint(); }
        @Override public Dimension getPreferredSize() { return new Dimension(100, alto); }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            int w = getWidth(), h = getHeight();
            g2.setColor(new Color(5, 9, 15));
            g2.fillRect(0, 0, w, h);
            if (nivel > 0) {
                int lleno = w * nivel / 100;
                g2.setPaint(new LinearGradientPaint(0, 0, w, 0, new float[]{0f, 0.7f, 1f},
                        new Color[]{new Color(60, 156, 60), new Color(216, 192, 48), new Color(216, 64, 48)}));
                g2.fillRect(0, 0, lleno, h);
            }
            g2.setColor(LibroGuardiaUI.TEMA_LINEA);
            g2.drawRect(0, 0, w - 1, h - 1);
            g2.dispose();
        }
    }

    // ------------------------------------------------------------------ 2.46: S-meter de aguja y medidores a la vez
    /** Los del VFO en uso (los crea PantallaVfo). */
    volatile MedidoresEmisora medidores;
    PantallaVfo pantallaVfo;

    /** Medidores que se pueden leer (solo con conexión directa): 0 ninguno, 1 Yaesu de órdenes de texto, 2 Kenwood TS-870, 3 Yaesu todo modo. */
    static int tipoMedidores(EmisoraConfig e) {
        if (e == null || !e.directa() || e.red()) return 0;
        if (RigDirecto.todoModo(e.modelo)) return 3;   // 2.49
        if (e.modelo.contains("TS-870")) return 2;
        for (String m : new String[]{"FT-891", "991", "FT-710", "FTDX10", "FTX-1"}) if (e.modelo.contains(m)) return 1;   // FTDX10 incluye FTDX101
        return 0;
    }

    /** Qué se pregunta en cada turno. Yaesu: «TX;» solo LEE si transmite (como el sondeo de siempre). A una Kenwood nunca: ahí transmite. */
    static String preguntaMedidor(int tipo, boolean tx, int turno, boolean voltaje, int receptores) {
        if (tipo == 2) return !tx || turno % 2 == 0 ? "SM;" : "RM;";
        if (voltaje) {   // 2.47: el voltaje, una vez por segundo más o menos (transmitiendo algo más: es cuando puede bajar)
            int cada = tx ? 9 : 14;
            if (turno % cada == cada - 1) return "RM8;";
            turno -= turno / cada;
        }
        // 2.48: FTX-1: SM0 es la señal de MAIN y SM1 la de SUB. receptores: 0 = el de siempre, 1 = solo el B, 2 = los dos
        if (!tx && receptores > 0) return new String[]{receptores == 2 ? "SM0;" : "SM1;", "SM1;", "TX;"}[turno % 3];
        String[] q = tx ? new String[]{"RM5;", "RM6;", "RM4;", "TX;", "RM5;", "RM6;", "RM3;", "TX;"} : new String[]{"SM0;", "SM0;", "TX;"};
        return q[turno % q.length];
    }

    /** 2.47: Yaesu que dicen por el cable el voltaje al que trabajan (RM8). La FT-891 no: contesta «?» (visto con la de Javier, 24-dic-2026). */
    static boolean daVoltaje(EmisoraConfig e) { return tipoMedidores(e) == 1 && (yaesuCompleta(e.modelo) || e.modelo.contains("FTX-1")); }

    /** RM8 (0-255) → voltios: FT-991 y FT-710 como en flrig, FTDX10 como en Hamlib y FTDX101 como en flrig (la MP trabaja a 50 V). */
    static double voltios(String modelo, int v) {
        if (modelo.contains("FTX-1")) return v * 13.8 / 210;   // 2.65: dos FTX-1 de verdad contestan 210 y 212 con su fuente
        if (modelo.contains("FTDX101MP")) return v * 50.0 / 196;
        if (modelo.contains("FTDX101")) return v * .066 + .78;
        return v * 13.8 / (modelo.contains("FTDX10") ? 196 : 190);
    }

    private static final double[][] SM_YAESU = {{0, 0}, {12, 1}, {27, 2}, {40, 3}, {55, 4}, {65, 5}, {80, 6}, {95, 7}, {112, 8}, {130, 9},
            {150, 10}, {172, 11}, {190, 12}, {220, 13}, {240, 14}, {255, 15}};   // S0..S9 y de 10 en 10 dB (tabla de Hamlib, FT-891)
    static double senalYaesu(int v) { return tabla(SM_YAESU, v); }
    private static final double[][] PO_YAESU = {{0, 0}, {10, .8}, {50, 8}, {100, 26}, {150, 54}, {200, 92}, {250, 140}};
    /** 2.66: la potencia de la FTX-1 con el SPA-1, medida con una de verdad (29-dic-2026, en FM): a 5 W contesta 57; a 51 W, 138; y a 100 W, 190. Lo de en medio, de la tabla de Hamlib. */
    private static final double[][] PO_FTX1 = {{0, 0}, {20, .6}, {40, 2.5}, {57, 5}, {72, 10}, {95, 20}, {125, 40}, {138, 51}, {190, 100}, {235, 150}, {255, 175}};
    /** RM5 (0-255) → vatios. En la FTX-1 sin el SPA-1 (cabeza 1) la misma escala vale diez veces menos: la de su pantalla llega a 15 W, no a 150 (manual, y así lo hace Hamlib). */
    static double vatios(String modelo, int cabeza, int v) { return !modelo.contains("FTX-1") ? tabla(PO_YAESU, v) : cabeza == 1 ? tabla(PO_FTX1, v) / 10 : tabla(PO_FTX1, v); }
    private static final double[][] ROE_YAESU = {{12, 1}, {39, 1.35}, {65, 1.5}, {89, 2}, {242, 5}, {255, 5.1}};
    private static final double[][] COMP_YAESU = {{0, 0}, {40, 2.5}, {60, 5}, {85, 7.5}, {135, 10}, {150, 12.5}, {175, 15}, {195, 17.5}, {220, 20}};

    static double tabla(double[][] t, double v) {
        if (v <= t[0][0]) return t[0][1];
        for (int i = 1; i < t.length; i++) if (v <= t[i][0]) return t[i - 1][1] + (t[i][1] - t[i - 1][1]) * (v - t[i - 1][0]) / (t[i][0] - t[i - 1][0]);
        return t[t.length - 1][1];
    }

    /** Lo que marca un medidor («RMnvvv»). 2.52: la FTX-1 contesta dos valores seguidos, el de MAIN y el de SUB: vale el del lado que transmite (el otro es 0). */
    private int valorRm(String d) {
        int v = Integer.parseInt(d.substring(1, 4));
        return dosReceptores && d.length() >= 7 ? Math.max(v, Integer.parseInt(d.substring(4, 7))) : v;
    }

    /** 2.49: la última señal del VFO en uso, en unidades S (9 = S9, 10 = S9+10…); NaN = no se sabe. */
    volatile double ultimaSenal = Double.NaN;
    /** Respuesta de un medidor. Devuelve true si ya está atendida. */
    private boolean leerMedidor(String prefijo, String carga) {
        int tipo = tipoMedidores(emisoraActiva());
        if (tipo == 0) return false;
        String d = carga.replaceAll("[^0-9]", "");
        MedidoresEmisora m = medidores;
        if (prefijo.equals("SM") && d.length() >= 4) {
            if (tipo == 1) {
                if (emisoraTransmitiendo) return true;
                double s = tabla(SM_YAESU, Integer.parseInt(d.substring(1, 4)));
                boolean suya = !dosReceptores || (d.charAt(0) == '1') == enVfoB();   // 2.48: ¿es la señal del VFO en uso o la del otro?
                if (suya) { m.senal(s); ultimaSenal = s; }
                else if (dobleEscucha && pantallaVfo != null) pantallaVfo.lcdOtro.medidores.senal(s);
                return true;
            }
            int v = Integer.parseInt(d.substring(0, 4));   // TS-870: 0..30 (15 = S9); al transmitir, la potencia
            if (emisoraTransmitiendo) m.potenciaPorCiento(v / 30.0);
            else m.senal(ultimaSenal = v <= 15 ? v * 9 / 15.0 : 9 + (v - 15) * 6 / 15.0);
            return false;
        }
        if (!prefijo.equals("RM") || d.length() < 4) return false;
        int cual = d.charAt(0) - '0';
        if (tipo == 2) {   // la TS-870 solo da el medidor que tenga elegido con METER
            if (emisoraTransmitiendo && d.length() >= 5) {
                int v = Math.min(30, Integer.parseInt(d.substring(1, 5)));
                if (cual == 1) m.roe(valorRoe(v));
                else if (cual == 2) m.compPorCiento(v / 30.0);
                else if (cual == 3) m.alc(v / 30.0);
            }
            return false;
        }
        int v = valorRm(d);
        if (cual == 8) {   // 2.47: el voltaje se lee también al recibir
            String mod = emisoraActiva().modelo;
            if (v > 0) m.voltaje(voltios(mod, v), !mod.contains("FTDX101MP") && !mod.contains("FTX-1"));   // la FTX-1 puede ir con su batería: sin aviso de voltaje bajo
            return true;
        }
        if (emisoraTransmitiendo) switch (cual) {
            case 3 -> m.compDb(tabla(COMP_YAESU, v));
            case 4 -> m.alc(v / 255.0);
            case 5 -> m.potenciaW(vatios(emisoraActiva().modelo, ftx1Cabeza, v));
            case 6 -> m.roe(tabla(ROE_YAESU, v));
            default -> { }
        }
        return !panelFtx1;   // la FTX-1 sigue enseñando además la ROE en su pestaña
    }

    private MedidorS medidorS;
    private JLabel lblMedidorS;
    private volatile boolean emisoraTransmitiendo = false;
    private static final int PM_TX = 0x400000;

    // Botón METER: como la tecla METER de la emisora (SWR → COMP → ALC)
    private static final String[] TEXTOS_METER = {"SWR", "COMP", "ALC"};
    private static final String ESCALA_S = "S  1 .  3 .  5 .  7 .  9 .  +20 .  +40 .  +60";
    private JLabel txtEscalaMedidor;
    private MedidorS medidorRoe;
    private JLabel lblRoe;

    /** Valor aproximado de ROE a partir de la lectura del medidor (0..30). */
    private static String textoRoe(int v) {
        double x = valorRoe(v);
        return x >= 10 ? "∞" : String.format(java.util.Locale.US, "%.1f", x);
    }
    private static double valorRoe(int v) {
        if (v <= 0) return 1;
        if (v >= 30) return 10;
        double[] puntos = {1.0, 1.5, 2.0, 3.0, 5.0, 10.0};   // cada 6 divisiones aprox.
        int tramo = Math.min(4, v / 6);
        double frac = (v - tramo * 6) / 6.0;
        return puntos[tramo] + (puntos[tramo + 1] - puntos[tramo]) * frac;
    }
    private JButton btnMeter;
    private int meterActual = 0;   // 0 = aún no se sabe, 1 SWR, 2 COMP, 3 ALC

    private static final String[] TEXTOS_METER_891 = {"SWR", "COMP", "ALC", "PO", "ID"};
    private static final String[] ORDENES_METER_891 = {"MS3;", "MS0;", "MS1;", "MS2;", "MS4;"};

    private void mostrarMeter(int cual) {
        meterActual = cual;
        btnMeter.setText((panelEs891 ? TEXTOS_METER_891 : TEXTOS_METER)[cual - 1]);   // el botón muestra el medidor elegido
    }

    private JButton crearBotonMeter() {
        btnMeter = botonCtrl("METER");
        btnMeter.setToolTipText("Medidor de la emisora al transmitir: cada pulsación cambia SWR → COMP → ALC (como la tecla METER)");
        btnMeter.addActionListener(e -> {
            if (!emisoraConOrdenesDsp()) return;
            int sig = meterActual % (panelEs891 ? 5 : 3) + 1;
            mostrarMeter(sig);
            btnMeter.putClientProperty("usadoMs", System.currentTimeMillis());
            ordenDirecta("medidor " + (panelEs891 ? TEXTOS_METER_891 : TEXTOS_METER)[sig - 1],
                    panelEs891 ? ORDENES_METER_891[sig - 1] : "RM" + sig + ";");
        });
        controlesSoloCat.add(btnMeter);
        return btnMeter;
    }

    // ---------------- LECTURA DE LA EMISORA (lo que tiene puesto) ----------------
    /** Para cada orden ("AG", "NB"...), qué hacer con lo que contesta la emisora. */
    private final Map<String, java.util.function.Consumer<String>> lectoresEmisora = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile boolean actualizandoDesdeEmisora = false;
    private volatile long ultimaRespuestaMs = 0;
    /** 1 mientras se espera la respuesta de la emisora a la última pregunta. */
    private volatile int consultasPendientes = 0;
    /** Órdenes de los mandos (AF, PWR, filtros...): se preguntan más a menudo que las teclas. */
    private final java.util.Set<String> prefijosMandos = java.util.concurrent.ConcurrentHashMap.newKeySet();

    // 2.61 (TS-870 con conexión directa): el mando que se está girando en la emisora se pregunta más a menudo, para que su barra lo siga
    private volatile String mandoGirado = "", mandoSinContestar = "";   // el que se gira, y el último preguntado que aún no ha contestado
    private volatile long mandoGiradoMs = 0;
    private final Map<String, int[]> ultimosMandos = new java.util.concurrent.ConcurrentHashMap<>();   // sus dos últimos números

    private void mirarGiro(String r) {
        if (r.length() < 4) return;
        String pf = r.substring(0, 2);
        if (pf.equals(mandoSinContestar)) mandoSinContestar = "";
        String d = prefijosMandos.contains(pf) ? r.replaceAll("[^0-9]", "") : "";
        if (d.isEmpty() || d.length() > 9) return;
        int v = Integer.parseInt(d);
        int[] u = ultimosMandos.computeIfAbsent(pf, k -> new int[]{v, v});
        if (Math.abs(v - u[0]) > 1 && Math.abs(v - u[1]) > 1) { mandoGirado = pf; mandoGiradoMs = System.currentTimeMillis(); }   // un temblor (A, B, A…) no es girar
        if (v != u[0]) { u[1] = u[0]; u[0] = v; }
    }

    /** Si el usuario acaba de tocar un mando, durante 3 segundos no se le pisa con lo que dice la emisora. */
    private static boolean recienUsado(JComponent c) {
        Object t = c.getClientProperty("usadoMs");
        return t instanceof Long && System.currentTimeMillis() - (Long) t < 3000;
    }

    private void ponerDesdeEmisora(Runnable r) {
        SwingUtilities.invokeLater(() -> {
            actualizandoDesdeEmisora = true;
            try { r.run(); } finally { actualizandoDesdeEmisora = false; }
        });
    }

    /**
     * 2.61: lo mismo, mirando otra vez al ir a ponerlo si ese mando se acaba de mover en el programa (a mano o con un ajuste de un toque).
     * Si la respuesta llegaba en ese mismo instante, el mando volvía al valor de antes y ese era el que se le mandaba a la emisora.
     */
    private void ponerDesdeEmisora(JComponent mando, Runnable r) { ponerDesdeEmisora(() -> { if (!recienUsado(mando)) r.run(); }); }

    /** Recibe los avisos de OmniRig. JACOB llama a este método cuando llega una respuesta de la emisora. */
    public class ReceptorOmniRig {
        private final int numeroRig;
        ReceptorOmniRig(int numeroRig) { this.numeroRig = numeroRig; }

        public void CustomReply(Variant[] args) {
            try {
                if (args == null || args.length < 3) return;
                if (args[0] != null && args[0].toString().trim().equals(String.valueOf(numeroRig)) == false)
                    registroCatTrafico("(respuesta de otro Rig " + args[0] + ": " + textoDeVariant(args[2]) + ")");
                if (args[0] != null && args[0].getvt() != Variant.VariantNull) {
                    try { if (args[0].changeType(Variant.VariantInt).getInt() != numeroRig) return; } catch (Exception ignored) { }
                }
                String r = textoDeVariant(args[2]);
                registroCatTrafico("Rig " + (args[0] == null ? "?" : args[0].toString()) + " -> " + r);
                consultasPendientes = 0;
                if (r != null) procesarRespuestaEmisora(r);
            } catch (Throwable ex) {
                System.err.println("[EMISORA] Respuesta no entendida: " + ex);
            }
        }

        /** Avisos de OmniRig sobre el estado de las emisoras (solo se apuntan en registro_cat.txt). */
        public void StatusChange(Variant[] a) {
            registroCat("OmniRig avisa: cambia el estado del Rig " + (a != null && a.length > 0 ? a[0] : "?"));
        }
        public void RigTypeChange(Variant[] a) {
            registroCat("OmniRig avisa: cambia el modelo del Rig " + (a != null && a.length > 0 ? a[0] : "?"));
        }
    }

    private static String textoDeVariant(Variant v) {
        if (v == null) return null;
        try {
            if (v.getvt() == Variant.VariantString) return v.getString();
            if ((v.getvt() & Variant.VariantArray) != 0) {
                byte[] b = v.toSafeArray().toByteArray();
                return new String(b, java.nio.charset.StandardCharsets.US_ASCII);
            }
            return v.toString();
        } catch (Exception ex) {
            return null;
        }
    }

    /** Una o varias respuestas seguidas, por ejemplo "SM0012;" o "AG128;". */
    private void procesarRespuestaEmisora(String texto) {
        for (String r : texto.split(";")) {
            r = respuestaFtx1(r.trim());   // 2.48
            if (r == null || r.length() < 2) continue;
            ultimaRespuestaMs = System.currentTimeMillis();
            String prefijo = r.substring(0, 2).toUpperCase();
            String carga = r.substring(2);
            if (prefijo.equals("AC")) { ultimoAc = carga; ultimoAcMs = System.currentTimeMillis(); }   // 2.04: ACOPLAR
            if (prefijo.equals("EX")) menus.llega(r);   // 2.49
            if (panelFtx1 && prefijo.equals("MD")) mirarModoFtx1(r);   // 2.65
            if (prefijo.equals("MR") && !panelFtx1) { memorias870.llega(r); continue; }   // 2.62
            if (panelFtx1 && (prefijo.equals("MR") || prefijo.equals("MT") || prefijo.equals("MZ") || prefijo.equals("VM"))) { memoriasFtx1.llega(r); continue; }   // 2.65
            if (prefijo.equals("BI") && carga.matches("[01]")) { bkIn = carga.charAt(0) - '0'; bkInMs = System.currentTimeMillis(); }   // 2.52
            java.util.List<String> poner = filtrosBanda.llega(r);   // 2.49: filtros de cada banda
            if (poner != null) for (String o : poner) { registroCat("Filtros de la banda: " + o); ordenesCat.add(rig -> rig.orden(o)); }
            if (prefijo.equals("PC")) {
                String d = carga.replaceAll("[^0-9]", "");
                if (!d.isEmpty() && d.length() <= 3) { ultimaPotencia = Integer.parseInt(d); ultimaPotenciaMs = System.currentTimeMillis(); }
            }
            if (medidores != null && leerMedidor(prefijo, carga)) continue;   // 2.46
            if (prefijo.equals("SM")) {   // en recepción: señal S; al transmitir: potencia de salida
                String d = carga.replaceAll("[^0-9]", "");
                if (d.isEmpty()) continue;
                int v = Integer.parseInt(d);   // TS-870: 0000..0030 (15 = S9)
                int pct = Math.min(100, v * 100 / 30);
                String txt = emisoraTransmitiendo ? "TX"
                        : v <= 15 ? "S" + Math.round(v * 9 / 15.0) : "S9+" + Math.round((v - 15) * 60 / 15.0);
                SwingUtilities.invokeLater(() -> {
                    if (medidorS != null) medidorS.setNivel(pct);
                    if (lblMedidorS != null) lblMedidorS.setText(txt);
                });
                continue;
            }
            if (prefijo.equals("RM")) {   // "RMnvvvv": n = medidor elegido en la emisora (1 SWR, 2 COMP, 3 ALC)
                String d = carga.replaceAll("[^0-9]", "");
                if (d.isEmpty()) continue;
                if (panelFtx1) {
                    if (d.charAt(0) != '6' || d.length() < 4) continue;   // 2.65: COMP (RM3) y las señales (RM1 y RM2) borraban la ROE: parpadeaba con «(ALC)»
                    int v = valorRm(d);   // 2.25: FTX-1, RM6 = ROE (0-255)
                    double roe = roeFtx1(v);
                    SwingUtilities.invokeLater(() -> {
                        if (medidorRoe == null) return;
                        medidorRoe.setNivel(Math.min(100, v * 100 / 255));
                        lblRoe.setText(roe >= 9.9 ? "∞" : String.format(java.util.Locale.US, "%.1f", roe));
                    });
                    continue;
                }
                int cual = d.charAt(0) - '0';
                if (cual >= 1 && cual <= 3 && btnMeter != null && !recienUsado(btnMeter)) {
                    SwingUtilities.invokeLater(() -> mostrarMeter(cual));
                }
                // Barra de ROE: la emisora solo da la ROE cuando su METER está en SWR
                if (emisoraTransmitiendo && d.length() >= 5 && cual >= 1 && cual <= 3) {
                    int v = Integer.parseInt(d.substring(1, 5));   // 0..30
                    SwingUtilities.invokeLater(() -> {
                        if (medidorRoe == null) return;
                        if (cual == 1) {
                            medidorRoe.setNivel(Math.min(100, v * 100 / 30));
                            lblRoe.setText(textoRoe(v));
                            medidorRoe.setToolTipText(null);
                        } else {
                            medidorRoe.setNivel(0);
                            lblRoe.setText("(" + TEXTOS_METER[cual - 1] + ")");
                        }
                    });
                }
                continue;
            }
            if (prefijo.equals("MS") && panelEs891) {   // FT-891: medidor elegido (0 COMP, 1 ALC, 3 SWR)
                String d = carga.replaceAll("[^0-9]", "");
                int cual = d.isEmpty() ? 0 : switch (d.charAt(0)) { case '3' -> 1; case '0' -> 2; case '1' -> 3; case '2' -> 4; case '4' -> 5; default -> 0; };
                if (cual > 0 && btnMeter != null && !recienUsado(btnMeter)) SwingUtilities.invokeLater(() -> mostrarMeter(cual));
                continue;
            }
            if (prefijo.equals("LM") && panelEs891) { GrabarMensaje.contesta(carga); continue; }   // 2.55: ¿está grabando un mensaje de voz?
            java.util.function.Consumer<String> lector = null;
            for (int largo = 8; largo >= 3 && lector == null; largo--) {   // 2.33: hasta 6 (EX1601 de la FT-891); 2.65: hasta 8 (EX030704 de la FTX-1)
                if (r.length() < largo) continue;
                lector = lectoresEmisora.get(r.substring(0, largo).toUpperCase());
                if (lector != null) carga = r.substring(largo);
            }
            if (lector == null) lector = lectoresEmisora.get(prefijo);
            if (lector != null) lector.accept(carga);
        }
    }

    /**
     * Hilo aparte que pregunta a la emisora qué tiene puesto (medidor S cada 0,3 s y el resto cada 2 s).
     * Usa su propia conexión con OmniRig, así no toca el hilo del CAT que ya funciona.
     */
    /** Número de la conexión CAT actual: cada conexión nueva lo sube y los hilos de la anterior terminan. */
    volatile int sesionCat = 0;

    /** Cómo está conectado el CAT ahora: si cambia (otro puerto, otra velocidad, OmniRig ↔ directa) hay que reconectar. */
    volatile String firmaCatConectado = "";
    static String firmaConexion(EmisoraConfig e) {
        if (e == null) return "";
        return e.directa() ? "D|" + e.modelo + "|" + e.puerto + "|" + e.baudios : "O|" + e.rig;
    }

    void iniciarLecturaEmisora(int numeroRig, int miSesion) {
        firmaCatConectado = firmaConexion(emisoraActiva());
        Thread hilo = new Thread(() -> {
            RigDirecto directo = RigDirecto.actual;
            if (directo == null) ComThread.InitMTA();
            com.jacob.com.DispatchEvents eventos = null;
            try {
                RigCat rig;
                if (directo != null) {
                    // Conexión directa: las respuestas llegan del puerto, sin OmniRig
                    boolean es870 = tipoMedidores(emisoraActiva()) == 2;   // 2.61
                    mandoGirado = mandoSinContestar = "";
                    ultimosMandos.clear();
                    directo.alResponder(r -> {
                        registroCatTrafico("Directa -> " + r);
                        consultasPendientes = 0;
                        if (es870) mirarGiro(r);
                        procesarRespuestaEmisora(r);
                    });
                    rig = directo;
                } else {
                    ActiveXComponent omni = new ActiveXComponent(idOmniRig());
                    eventos = new com.jacob.com.DispatchEvents(omni, new ReceptorOmniRig(numeroRig), "OmniRig.OmniRigX");
                    rig = new RigCat.RigOmni(omni.getProperty("Rig" + numeroRig).toDispatch());
                }
                trafico = 0;
                menus.olvidar(emisoraActiva() == null ? "" : emisoraActiva().modelo);   // 2.49: conexión nueva: los menús se vuelven a leer
                memorias870.olvidar();   // 2.62
                memoriasFtx1.olvidar();   // 2.65
                filtrosBanda.empezar(emisoraActiva());
                String tipo = "?", estado = "?";
                try { tipo = rig.getTexto("RigType"); } catch (Exception ignored) { }
                try { estado = rig.getTexto("StatusStr"); } catch (Exception ignored) { }
                registroCat("Lectura de mandos iniciada (conexión " + miSesion + "): Rig " + numeroRig
                        + " · OmniRig dice modelo=" + tipo + " · estado=" + estado
                        + " · emisora en uso=" + (emisoraActiva() == null ? "ninguna" : emisoraActiva().nombre + " / " + emisoraActiva().modelo)
                        + " · mandos=" + lectoresEmisora.size());
                // Se pregunta de una en una: la siguiente pregunta sale cuando la emisora contesta la anterior.
                // Así nunca se acumula una cola de preguntas en OmniRig (eso era lo que hacía que los mandos
                // tardasen en reflejar lo que se toca en la emisora).
                long ultimoEnvio = 0, ultimoTx = 0, ultimoEstado = 0, ultimaPantalla = 0;
                int turno = 0, idxMandos = 0, idxResto = 0, informes = 0;
                // 2.46: los medidores tienen su propio turno, muchas veces por segundo (antes el S-meter era un mando más de la
                // cola: le tocaba cada varios segundos, y al transmitir no se preguntaba nada; por eso iba a tirones)
                final int tipoMed = directo == null ? 0 : tipoMedidores(emisoraActiva());
                final int cadaMed = directo != null && emisoraActiva() != null && emisoraActiva().baudios >= 19200 ? 70 : 110;
                long ultimoMedidor = 0, ultimoTono = 0, esperaMax = 1500, ultimoMando = 0;
                int turnoMed = 0, sinVoltaje = 0, turnoTono = 0;
                boolean voltaje = directo != null && daVoltaje(emisoraActiva()), pedidoVoltaje = false;   // 2.47
                boolean tx = false;
                boolean primeraRonda = directo != null;   // conexión directa: al conectar se preguntan todos los mandos de golpe
                while (app.catConectado && miSesion == sesionCat) {
                    long ahora = System.currentTimeMillis();
                    if (informes < 8 && ahora - ultimoEstado > 3000) {   // cómo ve OmniRig la emisora (para el registro)
                        ultimoEstado = ahora;
                        informes++;
                        String t = "?", e = "?", f = "?";
                        try { t = rig.getTexto("RigType"); } catch (Exception ignored) { }
                        try { e = rig.getTexto("StatusStr"); } catch (Exception ignored) { }
                        try { f = String.valueOf(rig.getDouble("Freq")); } catch (Exception ignored) { }
                        registroCat("Rig " + numeroRig + " según OmniRig: modelo=" + t + " · estado=" + e + " · frecuencia=" + f);
                    }
                    if (directo != null && directo.barriendo()) { consultasPendientes = 0; Thread.sleep(30); continue; }   // 2.49
                    if (tipoMed == 3) {   // 2.49: a las todo modo les pregunta la conexión directa; aquí solo se enseña
                        emisoraTransmitiendo = directo.transmite();
                        medidores.transmite(emisoraTransmitiendo);
                        todoModo.medir(directo, medidores, emisoraTransmitiendo);
                        Thread.sleep(35);
                        continue;
                    }
                    if (!leerMandosDeEmisora()) { Thread.sleep(300); continue; }
                    if ((slPotencias891 != null || lblPwr991 != null) && ahora - ultimoGrupoPotenciaMs > 1000) {   // 2.33
                        ultimoGrupoPotenciaMs = ahora;
                        try { revisarGrupoPotencia(rig.getDouble("Freq"), rig.getInt("Mode")); } catch (Exception ignored) { }
                    }
                    if (ahora - ultimoTx > (tipoMed > 0 ? 60 : 250)) {   // con conexión directa el dato ya está leído: no cuesta nada
                        ultimoTx = ahora;
                        try { tx = rig.getInt("Tx") == PM_TX; } catch (Exception ignored) { tx = false; }
                        if (tx != emisoraTransmitiendo && !tx) {
                            // Fin de la transmisión: la ROE se queda en blanco hasta la próxima
                            SwingUtilities.invokeLater(() -> {
                                if (medidorRoe != null) { medidorRoe.setNivel(0); lblRoe.setText("—"); }
                            });
                        }
                        if (tx != emisoraTransmitiendo) CharlaEmisora.transmite(tx);   // 2.52: para «Tengo un problema…»
                        emisoraTransmitiendo = tx;
                        if (ahora - ultimaPantalla > 400) { ultimaPantalla = ahora; CharlaEmisora.pantalla(loQueMarcan()); }
                        if (tipoMed > 0) medidores.transmite(tx);
                        if (dosReceptores && pantallaVfo != null) pantallaVfo.lcdOtro.medidores.transmite(tx);   // 2.48: mientras se transmite, el otro tampoco escucha
                    }
                    // Conexión directa, al conectar: todos los mandos de una vez (en tandas de 4), así la pestaña
                    // EMISORA se rellena en un momento en vez de ir mando a mando
                    if (leerTodoYa) { leerTodoYa = false; primeraRonda = directo != null; }   // 2.49
                    if (primeraRonda && !tx && panelEmisoraActual != null && (panelEmisoraActual.isShowing() || mandosHacenFalta)) {
                        java.util.List<String> todas;
                        try { todas = new ArrayList<>(lectoresEmisora.keySet()); } catch (RuntimeException cambiando) { Thread.sleep(100); continue; }
                        if (todas.isEmpty()) { Thread.sleep(100); continue; }   // los mandos se están montando
                        primeraRonda = false;
                        java.util.Collections.sort(todas);
                        if (!panelYaesuGen) todas.add(panelEs891 ? "MS" : "RM");
                        registroCat("Directa: primera lectura de " + todas.size() + " mandos de una vez");
                        for (int i = 0; i < todas.size() && app.catConectado && miSesion == sesionCat; i += 4) {
                            StringBuilder tanda = new StringBuilder();
                            for (int j = i; j < Math.min(i + 4, todas.size()); j++) { tanda.append(todas.get(j)).append(';'); mandosLeidos.add(todas.get(j)); }
                            consultarEmisora(rig, ordenFtx1(tanda.toString()));
                            Thread.sleep(90);
                        }
                        consultasPendientes = 0;
                        ultimoEnvio = System.currentTimeMillis();
                        continue;
                    }
                    // Esperar la respuesta anterior (como mucho 1,5 s, por si la emisora no contesta)
                    if (consultasPendientes > 0 && ahora - ultimoEnvio < esperaMax) { Thread.sleep(tipoMed > 0 ? 5 : 15); continue; }
                    if (pedidoVoltaje) {   // 2.47: si no contesta al voltaje, se deja de preguntar (los demás medidores no pueden esperar)
                        pedidoVoltaje = false;
                        sinVoltaje = consultasPendientes > 0 ? sinVoltaje + 1 : 0;
                        if (sinVoltaje >= 3) { voltaje = false; registroCat("Voltaje: la emisora no contesta a RM8; no se pregunta más"); }
                    }
                    if (tipoMed > 0 && consultaExtra == null && medidores.isShowing()
                            && ahora - ultimoMedidor >= (panelCascada != null && panelCascada.isShowing() ? cadaMed * 2 : cadaMed)) {
                        String pregunta = preguntaMedidor(tipoMed, tx, turnoMed, voltaje, !dosReceptores ? 0 : dobleEscucha ? 2 : enVfoB() ? 1 : 0);
                        if (pregunta.startsWith("SM") && directo.faltaLaSenal()) { Thread.sleep(5); continue; }   // 2.52: FTX-1: de una en una, para saber de qué VFO es
                        turnoMed++;
                        ultimoMedidor = ultimoEnvio = ahora;
                        esperaMax = 400;   // si una respuesta se pierde, el medidor no se queda parado
                        consultasPendientes = 1;
                        pedidoVoltaje = pregunta.equals("RM8;");
                        directo.preguntaMedidor(pregunta);
                        continue;
                    }
                    esperaMax = 1500;
                    if (ahora - ultimoEnvio < 50) { Thread.sleep(tipoMed > 0 ? 5 : 15); continue; }   // sin saturar el cable
                    String preguntaFiltros = tx || txPedidoSend ? null : filtrosBanda.siguiente(ahora, ultimaFreqCatHz, modoCat(rig));   // 2.49
                    if (preguntaFiltros != null) {
                        consultasPendientes = 1;
                        ultimoEnvio = ahora;
                        registroCatTrafico("Rig " + numeroRig + " <- " + preguntaFiltros);
                        if (directo != null) consultarEmisora(rig, preguntaFiltros);
                        else for (String una : preguntaFiltros.split("(?<=;)")) { consultarEmisora(rig, una); Thread.sleep(120); }   // por OmniRig, de una en una
                        continue;
                    }
                    String pm = tx ? null : menus.siguiente(directo == null ? 1 : 4, ahora);   // 2.49: con su ventana abierta, los menús (en tandas de 4)
                    if (pm == null && !tx) pm = memorias870.siguiente(directo == null ? 1 : 4, ahora);   // 2.62: con su ventana abierta, las memorias de la TS-870
                    if (panelFtx1 && directo != null) {   // 2.65: y las de la FTX-1
                        directo.leyendoVacias = memoriasFtx1.leyendo();
                        if (pm == null && !tx) pm = memoriasFtx1.siguiente(ahora);
                    }
                    if (pm != null) {
                        consultasPendientes = 1;
                        ultimoEnvio = ahora;
                        if (tipoMed == 2) esperaMax = 400;   // 2.62: si una no contesta, los medidores no se quedan parados
                        registroCatTrafico("Rig " + numeroRig + " <- " + pm);
                        consultarEmisora(rig, pm);
                        continue;
                    }
                    // Los mandos (AF, RF, PWR...) solo se leen mientras se ve la pestaña de la emisora. Y con la cascada
                    // abierta, despacio: si no, el cable va lleno y OmniRig tarda en leer la frecuencia (la cascada iba a tirones).
                    // 2.61 (Javier): donde los medidores tienen su turno (TS-870 y Yaesu con conexión directa), los mandos llevan su propio
                    // reloj. Antes se miraba «ultimoEnvio», que los medidores ponen al día cada 140-220 ms: con la cascada abierta no pasaba
                    // nunca el medio segundo y, al girar un mando o pulsar una tecla en la emisora, en el programa no cambiaba nada.
                    boolean seVenMandos = panelEmisoraActual != null && (panelEmisoraActual.isShowing() || mandosHacenFalta);
                    boolean conCascada = panelCascada != null && panelCascada.isShowing();
                    boolean tocaTono = (preguntarTono || quiereBkIn) && !tx && ahora - ultimoTono > (quiereBkIn ? 1200 : 5000);   // 2.49: en CW, el PITCH, para que la línea roja caiga en la señal
                    if (consultaExtra == null && !tx && !tocaTono) {
                        if (!seVenMandos) { Thread.sleep(tipoMed > 0 ? 10 : 200); continue; }
                        long desdeMando = ahora - ultimoMando;
                        boolean aunNo = tipoMed == 2 ? desdeMando < 100 || !mandoSinContestar.isEmpty() && desdeMando < 400
                                : tipoMed == 0 && conCascada && ahora - ultimoEnvio < 500;
                        if (aunNo) { Thread.sleep(tipoMed > 0 ? 5 : 20); continue; }
                    }
                    String orden;
                    String extra = consultaExtra;
                    if (extra != null && !tx) {   // pregunta puntual (por ejemplo "FA;" para saber en qué VFO está la FT-891)
                        consultaExtra = null;
                        orden = extra;
                    } else if (tx) {
                        if (panelFtx1 && ahora - ultimoEnvio > 300) {   // 2.25: FTX-1: la ROE (RM6) mientras transmite
                            ultimoEnvio = ahora;
                            consultarEmisora(rig, "RM6;");
                        }
                        Thread.sleep(tipoMed > 0 ? 10 : 100);   // al transmitir no se pregunta nada más
                        continue;
                    } else if (tocaTono) {
                        ultimoTono = ahora;
                        orden = quiereBkIn && turnoTono++ % 2 == 0 ? "BI;" : "KP;";   // 2.52: con la llave, también si tiene el BK-IN encendido
                    } else {
                        // Recepción: dos mandos (AF, PWR...), una tecla; y vuelta a empezar
                        int fase = turno++ % 3 + 1;
                        java.util.List<String> mandos = new ArrayList<>(), resto = new ArrayList<>();
                        try {
                            for (String pf : new ArrayList<>(lectoresEmisora.keySet())) if (!panelFtx1 || !pf.equals("RA0") || bandaPreFtx1() == '0') (prefijosMandos.contains(pf) ? mandos : resto).add(pf);   // 2.65: la FTX-1 no tiene atenuador en 2 m y 70 cm
                        } catch (RuntimeException cambiando) { Thread.sleep(100); continue; }   // se están montando los mandos
                        java.util.Collections.sort(mandos);
                        java.util.Collections.sort(resto);
                        if (!panelYaesuGen) resto.add(panelEs891 ? "MS" : "RM");   // qué medidor tiene elegido la emisora (botón METER)
                        if (tipoMed == 2 && !mandos.isEmpty()) {   // 2.61: TS-870: un mando y una tecla en cada turno; y mientras se gira un mando, ese en vez de la tecla (una vez sí y otra no)
                            String segundo = turno % 2 == 0 && ahora - mandoGiradoMs < 1500 && mandos.contains(mandoGirado) ? mandoGirado : resto.get(idxResto++ % resto.size());
                            mandoSinContestar = segundo;
                            orden = mandos.get(idxMandos++ % mandos.size()) + ";" + segundo + ";";
                        }
                        else if (fase != 3 && !mandos.isEmpty()) orden = mandos.get(idxMandos++ % mandos.size()) + ";";
                        else orden = resto.get(idxResto++ % resto.size()) + ";";
                        if (mandosHacenFalta) mandosLeidos.addAll(java.util.Arrays.asList(orden.split(";")));
                        if (tipoMed > 0) {
                            if (!app.catConectado || miSesion != sesionCat) break;   // ya se ha cambiado de emisora
                            ultimoMando = ahora;
                            esperaMax = 400;   // si a un mando no contesta, los medidores no se quedan parados
                            if (tipoMed == 2 || conCascada) {   // sin frenar la lectura de la frecuencia (el dial y la cascada)
                                consultasPendientes = 1;
                                ultimoEnvio = ahora;
                                orden = ordenFtx1(orden);
                                registroCatTrafico("Rig " + numeroRig + " <- " + orden);
                                try { directo.preguntaMedidor(orden); } catch (Exception ex) { registroCat("ERROR al preguntar " + orden + ": " + ex.getMessage()); }
                                continue;
                            }
                        }
                    }
                    if (!app.catConectado || miSesion != sesionCat) break;   // ya se ha cambiado de emisora
                    consultasPendientes = 1;
                    ultimoEnvio = ahora;
                    orden = ordenFtx1(orden);   // 2.48
                    registroCatTrafico("Rig " + numeroRig + " <- " + orden);
                    consultarEmisora(rig, orden);
                }
            } catch (InterruptedException ignored) {
            } catch (Throwable ex) {
                System.err.println("[EMISORA] No se pudo leer la emisora: " + ex);
                registroCat("ERROR en la lectura de mandos (Rig " + numeroRig + "): " + ex);
                String msg = ex.getMessage();
                SwingUtilities.invokeLater(() -> {
                    if (lblMedidorS != null) lblMedidorS.setToolTipText("No se pudo leer la emisora: " + msg);
                });
            } finally {
                registroCat("Lectura de mandos terminada (conexión " + miSesion + ", Rig " + numeroRig + ")");
                if (eventos != null) try { eventos.safeRelease(); } catch (Throwable ignored) { }
                if (directo != null) directo.alResponder(null);
                else ComThread.Release();
                SwingUtilities.invokeLater(() -> {
                    if (medidorS != null) medidorS.setNivel(-1);
                    if (lblMedidorS != null) lblMedidorS.setText("—");
                    if (medidores != null && miSesion == sesionCat) medidores.vaciar();
                });
            }
        }, "LecturaEmisora");
        hilo.setDaemon(true);
        hilo.start();
    }

    // ---- Registro del CAT (registro_cat.txt, junto al programa): para encontrar fallos con varias emisoras ----
    private static volatile int trafico = 0;
    private static final Object CERROJO_REGISTRO = new Object();
    private static boolean registroIniciado = false;

    static void registroCat(String texto) {
        if (!texto.startsWith("   ")) CharlaEmisora.nota(texto);   // 2.52
        synchronized (CERROJO_REGISTRO) {
            try {
                File f = new File(System.getProperty("user.dir"), "registro_cat.txt");
                boolean anadir = registroIniciado && f.length() < 3_000_000;
                registroIniciado = true;
                try (java.io.PrintWriter w = new java.io.PrintWriter(new java.io.OutputStreamWriter(
                        new java.io.FileOutputStream(f, anadir), java.nio.charset.StandardCharsets.UTF_8))) {
                    w.println(java.time.LocalTime.now().withNano(0) + "  " + texto);
                }
            } catch (Exception ignored) { }
        }
    }

    /** Las preguntas y respuestas solo se apuntan las 200 primeras de cada conexión (para no llenar el disco). */
    static void registroCatTrafico(String texto) {
        if (RigDirecto.actual == null) CharlaEmisora.nota(texto);   // 2.52: por OmniRig (con conexión directa ya se apunta en el puerto)
        if (trafico++ < 2400) registroCat("   " + texto);   // 2.13: unos 60 s (antes 200 líneas, unos 5 s)
    }

    private static void consultarEmisora(RigCat rig, String orden) {
        try {
            rig.pregunta(orden);
        } catch (Exception ex) {
            System.err.println("[EMISORA] " + orden + " -> " + ex.getMessage());
            registroCat("ERROR al preguntar " + orden + ": " + ex.getMessage());
        }
    }

    /** Fila de un mando: nombre | deslizador | valor. */
    // 2.47: en pantallas pequeñas los mandos se quedaban casi sin recorrido (en las cuadradas no se podían mover): letra un poco más
    // pequeña, menos huecos y los del filtro (WIDTH, NOTCH…) uno por fila, bien largos
    private static final int HUECO_COL = LibroGuardiaUI.PANTALLA_PEQUENA ? 8 : 14, COL_FILTRO = LibroGuardiaUI.PANTALLA_PEQUENA ? 1 : 2;

    private JPanel filaMando(JLabel nombre, JSlider sl, JLabel valor) {
        boolean peq = LibroGuardiaUI.PANTALLA_PEQUENA;
        JPanel fila = new JPanel(new BorderLayout(peq ? 3 : 6, 0));
        fila.setOpaque(false);
        nombre.setFont(new Font("Arial", Font.BOLD, peq ? 10 : 12));
        nombre.setForeground(app.TEMA_TEXTO);
        nombre.setPreferredSize(new Dimension(peq ? 37 : 44, 18));
        valor.setFont(new Font("Arial", Font.BOLD, peq ? 10 : 12));
        valor.setForeground(app.TEMA_AMBAR);
        valor.setHorizontalAlignment(SwingConstants.RIGHT);
        valor.setPreferredSize(new Dimension(peq ? 44 : 58, 18));
        sl.setOpaque(false);
        sl.setFocusable(false);
        sl.setUI(new DeslizadorEmisoraUI(sl));
        sl.addChangeListener(e -> { if (sl.getValueIsAdjusting() || sl.getClientProperty("cargando") == null) sl.putClientProperty("tocado", Boolean.TRUE); });
        fila.add(nombre, BorderLayout.WEST);
        fila.add(sl, BorderLayout.CENTER);
        fila.add(valor, BorderLayout.EAST);
        barrasPorNombre.put(nombre.getText(), sl);
        return fila;
    }
    private final Map<String, JSlider> barrasPorNombre = new HashMap<>();
    /** 2.64: una barra de la pestaña que se está viendo, por su nombre («MIC», «P.IN», «MON»…), o null. */
    JSlider barra(String nombre) { return barrasPorNombre.get(nombre); }

    /** Mando continuo (volumen, potencia...): al moverlo se envía la orden (un cuarto de segundo después). */
    private JPanel mandoEmisora(String nombre, String ayuda, int min, int max,
                                java.util.function.IntFunction<String> texto,
                                java.util.function.IntFunction<String> orden) {
        return mandoEmisora(nombre, ayuda, min, max, texto, orden, 3);
    }

    /** Igual, indicando cuántas cifras trae la respuesta de la emisora (por ejemplo 2 en "RL008": "RL0" + "08"). */
    private JPanel mandoEmisora(String nombre, String ayuda, int min, int max,
                                java.util.function.IntFunction<String> texto,
                                java.util.function.IntFunction<String> orden, int cifras) {
        return mandoLeido(nombre, ayuda, min, max, texto, orden, carga -> {
            String d = carga.replaceAll("[^0-9]", "");
            return d.length() < cifras ? null : Integer.valueOf(d.substring(0, cifras));
        });
    }

    // ============= 2.47: EL FILTRO, DIBUJADO, MIENTRAS SE MUEVE SU MANDO (idea de Javier) =============
    private final GraficoFiltro graficoFiltro = new GraficoFiltro();
    private final Map<String, JSlider> mandoDelFiltro = new HashMap<>();   // WIDTH, SHIFT, CONT., NOTCH, APF y PITCH

    /** Mientras se mueve este mando sale encima el dibujo del filtro; al soltarlo, desaparece. */
    private void conDibujoDelFiltro(JSlider sl) {
        sl.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (sl.isEnabled() && SwingUtilities.isLeftMouseButton(e)) graficoFiltro.mostrar(sl, () -> datosDelFiltro(sl), cascadaAudio);
            }
            @Override public void mouseReleased(MouseEvent e) { graficoFiltro.soltar(); }
        });
    }

    private static String textoDeFila(JSlider sl, String lado) {
        return sl.getParent() != null && sl.getParent().getLayout() instanceof BorderLayout bl && bl.getLayoutComponent(lado) instanceof JLabel l ? l.getText() : "";
    }
    private boolean encendida(String boton) { JToggleButton t = botonFuncionPorTexto.get(boton); return t != null && t.isSelected(); }

    /** Lo que deja pasar la emisora según los mandos de la pestaña, en hercios de sonido. */
    private GraficoFiltro.Datos datosDelFiltro(JSlider movido) {
        String mando = textoDeFila(movido, BorderLayout.WEST), valor = textoDeFila(movido, BorderLayout.EAST);
        boolean cw = "CW".equals(modoActualCtrl), ssb = modoEsSsb(), datos = modoFiltros.startsWith("DATA");
        double lo = 200, hi = 2900;   // AM y FM: el ancho no se ajusta con estos mandos
        String izq = "", der = "";
        JSlider pitch = mandoDelFiltro.get("PITCH"), ancho = mandoDelFiltro.get("WIDTH"), shift = mandoDelFiltro.get("SHIFT");
        double tono = pitch != null && Boolean.TRUE.equals(pitch.getClientProperty("tocado")) ? 300 + pitch.getValue() * 10 : 700;
        if (panelEs891 || slAnchoYaesu != null) {
            double w = 0, sh = 0;
            if (panelEs891) {
                int a = slLo.getValue(), b = slHi.getValue();
                if (a >= 0 && a < valoresLo.length && Boolean.TRUE.equals(slLo.getClientProperty("tocado"))) w = valoresLo[a];
                if (b >= 0 && b < valoresHi.length && Boolean.TRUE.equals(slHi.getClientProperty("tocado"))) sh = valoresHi[b];
                ancho = slLo;
                shift = slHi;
            } else {
                int[] t = anchosYaesu();
                int a = slAnchoYaesu.getValue();
                if (a >= 0 && a < t.length) w = t[a];
                if (shift != null) sh = shift.getValue() * 20;
            }
            if (cw || ssb || datos) {   // 2.51: en datos, el filtro va alrededor de 1500 Hz
                if (w <= 0) w = cw || datos ? 500 : 2400;   // «normal»: el de fábrica
                double centro = (cw ? tono : 1500) + sh;
                lo = centro - w / 2;
                hi = centro + w / 2;
                izq = "WIDTH " + (ancho == null ? "" : textoDeFila(ancho, BorderLayout.EAST));
                der = "SHIFT " + (shift == null ? "" : textoDeFila(shift, BorderLayout.EAST));
            }
        } else if (slLo != null && valoresLo.length > 0) {   // Kenwood: LO y HI en fonía; WIDTH y SHIFT (el tono) en CW
            double a = valoresLo[Math.min(valoresLo.length - 1, Math.max(0, slLo.getValue()))];
            double b = valoresHi.length == 0 ? 0 : valoresHi[Math.min(valoresHi.length - 1, Math.max(0, slHi.getValue()))];
            if (cw) { double c = b > 0 ? b : 800; lo = c - a / 2; hi = c + a / 2; } else { lo = a; hi = Math.max(a + 50, b); }
            izq = lblLoNombre.getText() + " " + lblLoValor.getText();
            der = valoresHi.length == 0 ? "" : lblHiNombre.getText() + " " + lblHiValor.getText();
        }
        JSlider notch = mandoDelFiltro.get("NOTCH"), cont = mandoDelFiltro.get("CONT."), apf = mandoDelFiltro.get("APF");
        boolean funcion = mando.equals("NOTCH") || mando.equals("CONT.") || mando.equals("APF");
        return new GraficoFiltro.Datos(mando, valor, funcion && !encendida(mando), cw, Math.max(0, lo), Math.max(60, hi), izq, der,
                notch == null ? 0 : notch.getValue() * 10, encendida("NOTCH"), cont == null ? 0 : cont.getValue(), encendida("CONT."),
                apf == null || !cw ? 0 : tono + (apf.getValue() - 25) * 10, encendida("APF"), encendida("DNF"));
    }

    /** 2.47: igual, pero diciendo cómo se saca el valor de lo que contesta la emisora (null = esa respuesta no vale). */
    private JPanel mandoLeido(String nombre, String ayuda, int min, int max,
                              java.util.function.IntFunction<String> texto,
                              java.util.function.IntFunction<String> orden,
                              java.util.function.Function<String, Integer> leer) {
        JSlider sl = new JSlider(min, max, min);
        sl.putClientProperty(TEXTO_BARRA, texto);   // 2.51
        if ("PWR".equals(nombre)) slPotencia = sl;   // 2.04: ACOPLAR baja y devuelve la potencia
        JLabel valor = new JLabel("—");
        sl.setToolTipText(ayuda);
        javax.swing.Timer envio = new javax.swing.Timer(250, e -> {
            int v = sl.getValue();
            ordenDirecta(nombre + " " + texto.apply(v), orden.apply(v));
        });
        envio.setRepeats(false);
        sl.addChangeListener(e -> {
            valor.setText(texto.apply(sl.getValue()));
            if (actualizandoDesdeEmisora) return;   // lo ha movido la emisora: no se reenvía
            sl.putClientProperty("usadoMs", System.currentTimeMillis());
            if (app.catConectado) envio.restart();
        });
        // Lo que contesta la emisora (por ejemplo "AG128;") mueve el mando
        String prefijo = claveLectura(orden.apply(min));
        prefijosMandos.add(prefijo);
        lectoresEmisora.put(prefijo, carga -> {
            if (recienUsado(sl)) return;
            Integer v = leer.apply(carga);
            if (v == null) return;
            ponerDesdeEmisora(sl, () -> {
                sl.setValue(Math.max(sl.getMinimum(), Math.min(sl.getMaximum(), v)));
                valor.setText(texto.apply(sl.getValue()));
                sl.putClientProperty("tocado", Boolean.TRUE);
                sl.repaint();
            });
        });
        controlesSoloCat.add(sl);
        if (panelEs891 || panelFtx1 || yaesuCompleta(panelModelo)) switch (nombre) {   // 2.47; 2.65: y la FTX-1
            case "PITCH" -> mandoDelFiltro.put(nombre, sl);
            case "WIDTH", "SHIFT", "CONT.", "NOTCH", "APF" -> { mandoDelFiltro.put(nombre, sl); conDibujoDelFiltro(sl); }
            default -> { }
        }
        return filaMando(new JLabel(nombre), sl, valor);
    }

    /**
     * TS-870: el procesador de voz tiene dos niveles en la misma orden: «PL» + entrada (000-255) + salida (000-255).
     * La entrada es el mando PROC de la emisora y la salida, el mando CAR. Dos barras: PROC IN y PROC OUT.
     * Al mover una se envían las dos, así que no se envía nada hasta haber leído de la emisora los dos niveles
     * (para no cambiar el otro sin querer). La TS-870 a veces contesta también «PL160;» (sin la salida): se ignora.
     */
    private JPanel[] mandosProcTs870() {
        JSlider in = new JSlider(0, 255, 0), out = new JSlider(0, 255, 0);
        JLabel vIn = new JLabel("—"), vOut = new JLabel("—");
        in.setToolTipText("P.IN: nivel de ENTRADA del procesador de voz (mando PROC de la emisora)");
        out.setToolTipText("P.OUT: nivel de SALIDA del procesador de voz (mando CAR de la emisora)");
        java.util.function.IntFunction<String> pct = v -> Math.round(v * 100f / 255) + "";
        boolean[] leido = {false};
        javax.swing.Timer envio = new javax.swing.Timer(250, e -> {
            if (!leido[0]) return;
            ordenDirecta("PROC IN " + pct.apply(in.getValue()) + " / OUT " + pct.apply(out.getValue()),
                    String.format("PL%03d%03d;", in.getValue(), out.getValue()));
        });
        envio.setRepeats(false);
        for (JSlider sl : new JSlider[]{in, out}) {
            JLabel valor = sl == in ? vIn : vOut;
            sl.putClientProperty(TEXTO_BARRA, pct);   // 2.51
            sl.addChangeListener(e -> {
                valor.setText(pct.apply(sl.getValue()));
                if (actualizandoDesdeEmisora) return;   // lo ha movido la emisora: no se reenvía
                sl.putClientProperty("usadoMs", System.currentTimeMillis());
                if (app.catConectado) envio.restart();
            });
            controlesSoloCat.add(sl);
        }
        prefijosMandos.add("PL");
        lectoresEmisora.put("PL", carga -> {
            String d = carga.replaceAll("[^0-9]", "");
            if (d.length() < 6) return;
            int a = Integer.parseInt(d.substring(0, 3)), b = Integer.parseInt(d.substring(3, 6));
            ponerDesdeEmisora(() -> {
                if (!recienUsado(in)) { in.setValue(Math.min(255, a)); vIn.setText(pct.apply(in.getValue())); in.putClientProperty("tocado", Boolean.TRUE); in.repaint(); }
                if (!recienUsado(out)) { out.setValue(Math.min(255, b)); vOut.setText(pct.apply(out.getValue())); out.putClientProperty("tocado", Boolean.TRUE); out.repaint(); }
                leido[0] = true;
            });
        });
        lectoresEmisora.put("CG", carga -> {   // 2.62: el mando CAR avisa con CG, que es el mismo número que la salida de PL
            String d = carga.replaceAll("[^0-9]", "");
            if (d.length() != 3 || recienUsado(out)) return;
            int v = Math.min(255, Integer.parseInt(d));
            ponerDesdeEmisora(out, () -> { out.setValue(v); vOut.setText(pct.apply(v)); out.putClientProperty("tocado", Boolean.TRUE); out.repaint(); });
        });
        return new JPanel[]{filaMando(new JLabel("P.IN"), in, vIn), filaMando(new JLabel("P.OUT"), out, vOut)};   // nombres cortos: caben en el hueco del nombre
    }

    /**
     * TS-870 (EN PRUEBAS): tecla CH1-CH4 del frontal: reproduce el mensaje grabado en ese canal (tarjeta de mensajes
     * DRS, si la emisora la lleva). Orden «PB» + canal, como en Hamlib para las Kenwood; para la TS-870 Hamlib lo marca
     * «por confirmar». La emisora TRANSMITE el mensaje: solo al pulsar el botón, nunca sola.
     */
    private JButton botonMensajeTs870(int canal) {
        JButton b = botonCtrl("CH " + canal);
        b.setToolTipText("<html>CH" + canal + " (EN PRUEBAS): la emisora reproduce y TRANSMITE el mensaje grabado en el canal " + canal
                + ".<br>Hace falta la tarjeta de mensajes (DRS) en la emisora.</html>");
        b.addActionListener(e -> {
            if (RepetirCq.llamando()) { RepetirCq.pararDesdeFuera(); return; }   // 2.49
            if (!emisoraConOrdenesDsp()) return;
            ordenDirecta("Mensaje CH" + canal, "PB" + canal + ";");
        });
        controlesSoloCat.add(b);
        return b;
    }

    // ============= 2.49: REPETIR CQ Y MENÚS DE LA EMISORA (ideas elegidas por Javier, 25-dic-2026) =============
    private JButton[] botonesMensaje = new JButton[0];
    private JButton btnRepetirCq, btnPausaCq;

    /** Debajo de los mensajes de voz: REPETIR CQ y su pausa y, si tenemos los de su modelo, los menús de la emisora. */
    JPanel filaExtras(boolean voz, JButton otro) { return filaExtras(voz, otro, null); }

    /** @param canales los CH, delante de REPETIR CQ (2.62, TS-870: sus menús van en otra fila); null = no van aquí */
    private JPanel filaExtras(boolean voz, JButton otro, JButton[] canales) {
        java.util.List<JComponent> l = new ArrayList<>();
        java.util.List<Double> peso = new ArrayList<>();
        if (canales != null) for (JButton b : canales) { l.add(b); peso.add(0.75); }
        if (voz) {
            vozPropia = !RigDirecto.todoModo(panelModelo);      // 2.58: los mensajes los guarda la emisora
            btnRepetirCq = botonCtrl("REPETIR CQ");
            btnRepetirCq.setToolTipText("La emisora llama con uno de tus mensajes de voz, escucha unos segundos y vuelve a llamar");
            btnRepetirCq.addActionListener(e -> { if (RepetirCq.llamando()) RepetirCq.pararDesdeFuera(); else abrirRepetirCq(); });
            btnPausaCq = botonCtrl(RepetirCq.pausa() + " s");
            btnPausaCq.setToolTipText("Los segundos que escucha entre una llamada y la siguiente: 3, 6, 9 o 15");
            btnPausaCq.setForeground(app.TEMA_AMBAR);
            btnPausaCq.addActionListener(e -> {
                int i = 0;
                while (i < RepetirCq.PAUSAS.length && RepetirCq.PAUSAS[i] != RepetirCq.pausa()) i++;
                LibroGuardiaUI.ConfigApp.put("CQ_PAUSA", "" + RepetirCq.PAUSAS[(i + 1) % RepetirCq.PAUSAS.length]);
                pausaCqCambiada();
                RepetirCq.ponerPausa();
            });
            l.add(btnRepetirCq); peso.add(1.35);
            l.add(btnPausaCq); peso.add(0.55);
        } else btnRepetirCq = btnPausaCq = null;
        if (MenusEmisora.ecualizador(panelModelo) != null) {
            JButton b = botonCtrl("ECUALIZADOR");
            b.setToolTipText("El ecualizador del micrófono de la emisora, con su curva");
            b.addActionListener(e -> EcualizadorMic.abrir(app));
            l.add(b); peso.add(1.35);
        }
        if (MenusEmisora.tiene(panelModelo) && canales == null) { l.add(botonMenus()); peso.add(1.1); }
        if (otro != null) { l.add(otro); peso.add(1.1); }
        return filaDe(l, peso);
    }

    private JButton botonMenus() {
        JButton b = botonCtrl("MENÚS…");
        b.setToolTipText("Los menús de la emisora: verlos, buscarlos, cambiarlos y guardar una copia");
        b.addActionListener(e -> VentanaMenus.abrir(app));
        return b;
    }

    /** Una fila de botones, cada uno con el ancho que le toca según su peso. */
    private JPanel filaDe(java.util.List<JComponent> l, java.util.List<Double> peso) {
        JPanel f = new JPanel(new GridBagLayout());
        f.setOpaque(false);
        GridBagConstraints g = new GridBagConstraints();
        g.fill = GridBagConstraints.BOTH;
        for (int i = 0; i < l.size(); i++) {
            JComponent c = l.get(i);
            c.setFont(new Font("Arial", Font.BOLD, 10));
            ((AbstractButton) c).setMargin(new Insets(LibroGuardiaUI.PANTALLA_PEQUENA ? 3 : 2, 0, LibroGuardiaUI.PANTALLA_PEQUENA ? 3 : 2, 0));
            c.setPreferredSize(new Dimension(20, c.getPreferredSize().height));
            c.setMinimumSize(c.getPreferredSize());
            g.weightx = peso.get(i);
            g.insets = new Insets(0, i == 0 ? 0 : 3, 0, 0);
            f.add(c, g);
        }
        return f;
    }

    // ============= 2.62: LO QUE FALTABA DEL FRONTAL DE LA TS-870 (Javier, 28-dic-2026: «si se puede controlar absolutamente todo, mejor») =============
    /** Los mensajes de voz (CH 1 a CH 4), REPETIR CQ y su pausa. */
    private JPanel filaVoz870() {
        botonesMensaje = new JButton[4];
        for (int ch = 1; ch <= 4; ch++) botonesMensaje[ch - 1] = botonMensajeTs870(ch);
        if (!LibroGuardiaUI.PANTALLA_PEQUENA) return filaExtras(true, null, botonesMensaje);
        JPanel dos = new JPanel(new GridLayout(2, 1, 0, 4));      // en pantallas pequeñas, los CH en su fila: si no, REPETIR CQ no se lee entero
        dos.setOpaque(false);
        dos.add(filaDe(java.util.List.of(botonesMensaje), java.util.List.of(1.0, 1.0, 1.0, 1.0)));
        dos.add(filaExtras(true, null, new JButton[0]));
        return dos;
    }

    /** Los menús, las memorias, el ecualizador del micro (2.64) y ACOPLAR. */
    private JPanel filaMenus870() {
        JButton acoplar = botonAcoplar(panelModelo, "ACOPLAR  (a " + POTENCIA_ACOPLAR + " W)"), eq = botonCtrl("ECUALIZADOR");
        eq.setToolTipText("El sonido de tu micro, con su dibujo: TX EQ, procesador, ancho de la voz, ganancia…");
        eq.addActionListener(e -> MicroTs870.abrir(app));
        JPanel f;
        if (LibroGuardiaUI.PANTALLA_PEQUENA) {      // en pantallas pequeñas no caben los cuatro enteros
            f = new JPanel(new GridLayout(2, 1, 0, 4));
            f.setOpaque(false);
            f.add(filaDe(java.util.List.of(botonMenus(), botonMemorias870(), eq), java.util.List.of(1.0, 1.15, 1.3)));
            f.add(filaDe(java.util.List.of(acoplar), java.util.List.of(1.0)));
        } else f = filaDe(java.util.List.of(botonMenus(), botonMemorias870(), eq, acoplar), java.util.List.of(0.9, 1.1, 1.3, 1.75));
        acoplar.setFont(new Font("Arial", Font.BOLD, 11));
        return f;
    }

    private JButton botonMemorias870() {
        JButton b = botonCtrl("MEMORIAS…");
        b.setToolTipText("Las 100 memorias de la emisora: verlas, ir a una, grabarlas y guardar una copia");
        b.addActionListener(e -> VentanaMemorias870.abrir(app));
        return b;
    }

    /**
     * FULL/SEMI: en CW, cómo vuelve a recibir entre letra y letra. La emisora solo lo admite en CW y con el VOX puesto; si no, contesta «?;»
     * (comprobado con la de Javier). Orden BI: 0 = no hay, 1 = SEMI, 2 = FULL.
     */
    private JButton botonFullSemi() {
        JButton b = botonCtrl("FULL/SEMI");
        b.setToolTipText("<html>En CW, cómo vuelve a recibir la emisora: FULL, entre letra y letra; SEMI, un poco después de acabar (D.CW).<br>Hay que estar en CW y con el VOX puesto.</html>");
        int[] estado = {0};
        java.util.function.IntConsumer mostrar = v -> {
            estado[0] = v;
            b.setText(v == 1 ? "SEMI" : v == 2 ? "FULL" : "FULL/SEMI");
            b.setForeground(v > 0 ? VERDE_ENCENDIDO : UIManager.getColor("Button.foreground"));
        };
        b.addActionListener(e -> {
            if (!emisoraConOrdenesDsp()) return;
            if (estado[0] == 0) { avisoCtrl("FULL/SEMI: en CW y con el VOX puesto"); return; }
            int otro = estado[0] == 1 ? 2 : 1;
            mostrar.accept(otro);
            b.putClientProperty("usadoMs", System.currentTimeMillis());
            ordenDirecta(otro == 2 ? "FULL" : "SEMI", "BI" + otro + ";");
        });
        lectoresEmisora.put("BI", carga -> {
            if (recienUsado(b) || !carga.matches("[012]")) return;
            int v = carga.charAt(0) - '0';
            ponerDesdeEmisora(b, () -> mostrar.accept(v));
        });
        controlesSoloCat.add(b);
        return b;
    }

    private long megaHz = 0, megaMs = 0;

    /** Como la tecla 1MHz de la emisora: la frecuencia, un megahercio arriba o abajo. */
    private JButton botonMega(int sentido) {
        JButton b = botonCtrl(sentido > 0 ? "+1 MHz" : "−1 MHz");
        b.setToolTipText("La frecuencia, 1 MHz " + (sentido > 0 ? "más arriba" : "más abajo") + " (como la tecla 1MHz de la emisora)");
        b.addActionListener(e -> {
            long ahora = System.currentTimeMillis(), de = ahora - megaMs < 700 ? megaHz : ultimaFreqCatHz, hz = de + sentido * 1_000_000L;   // varios clics seguidos: cada uno suma
            if (de <= 0 || emisoraTransmitiendo) return;
            if (hz < 30_000 || hz > 30_000_000) { avisoCtrl("La emisora va de 30 kHz a 30 MHz"); return; }
            megaHz = hz;
            megaMs = ahora;
            enviarOrden(b.getText(), rig -> ponerFrecuenciaEmisora(rig, (int) hz));
        });
        controlesSoloCat.add(b);
        return b;
    }

    /** Para el ecualizador: un botón de la pestaña de los de encender y apagar (MIC EQ, PROC…). */
    boolean funcionEncendida(String texto) { JToggleButton t = botonFuncionPorTexto.get(texto); return t != null && t.isSelected(); }
    void pulsarFuncion(String texto) { JToggleButton t = botonFuncionPorTexto.get(texto); if (t != null) t.doClick(0); }

    /** Mensajes de voz que tiene: CH 1 a CH 5 en las Yaesu; CH 1 a CH 4 en la TS-870 (con la tarjeta DRS). */
    private int canalesDeVoz() { return panelModelo.contains("TS-870") ? 4 : 5; }
    private String ordenMensaje(int n) { return canalesDeVoz() == 4 ? "PB" + n + ";" : "PB0" + n + ";"; }   // 0 = parar
    void pausaCqCambiada() { if (btnPausaCq != null) btnPausaCq.setText(RepetirCq.pausa() + " s"); }

    // ---- 2.58: repetir CQ con cualquier emisora: con sus memorias de voz, si las tiene, o con la voz grabada en el ordenador (VozPc)
    private boolean vozPropia = false;
    /** ¿Tiene memorias de voz que sabemos manejar? Entonces se puede elegir. */
    boolean vozEnLaEmisora() { return vozPropia; }
    private static String claveVoz() { EmisoraConfig e = emisoraActiva(); return "CQ_VOZ_" + (e == null ? "" : AudioEmisora.clave(e)); }
    boolean vozDelPc() { return !vozPropia || "PC".equals(LibroGuardiaUI.ConfigApp.get(claveVoz(), "EMISORA")); }
    void elegirVoz(boolean pc) { LibroGuardiaUI.ConfigApp.put(claveVoz(), pc ? "PC" : "EMISORA"); }
    void abrirRepetirCq() { RepetirCq.abrir(app, vozDelPc() ? 5 : canalesDeVoz()); }
    /** ¿Se le ve transmitir? (también a las que no se les leen los mandos) */
    boolean seLeVeTransmitir() { return emisoraTransmitiendo || txVisto; }
    /** Al cambiar de modo, algunas mueven la frecuencia: se deja donde estaba. En las «todo modo» basta con el modo. */
    void modoParaVoz(int pm) {
        if (!app.catConectado) return;
        int hz = RigDirecto.todoModo(panelModelo) ? 0 : (int) dialHz();
        ordenesCat.add(rig -> { if (hz > 0) ponerFrecuenciaYModo(rig, hz, pm); else rig.put("Mode", pm); });
    }
    /** Ha acabado de hablar (o la han cortado): el botón deja de estar encendido cuando la emisora suelta. */
    void finDeVoz() { if (!app.catConectado) txDigitales = false; }
    private String modoVozAntes = "";
    private boolean explicarVozPc() {
        if (!"SI".equals(LibroGuardiaUI.ConfigApp.get("VOZ_PC_SABIDO", "NO"))) {
            JPanel cuerpo = new JPanel(new BorderLayout(0, 10));
            cuerpo.add(new JLabel("<html><div style='width:360px'>La emisora va a <b>transmitir</b> tu voz grabada en el ordenador, escuchará unos segundos y volverá a llamar.<br><br>"
                    + "Hace falta <b>sonido</b> del ordenador a la emisora: por su USB, si lleva tarjeta de sonido, o con un cable aparte. El cable CAT no lleva la voz.<br><br>"
                    + "Hace falta un <b>PTT</b>: es el mismo que en los ajustes de DIGITALES.<br><br>"
                    + (VozPc.porDatos() ? "Para llamar, la emisora pasa a su modo de <b>datos</b> (DIG o DATA) y al acabar vuelve a LSB o USB, para que contestes con el micro.<br><br>" : "")
                    + "Para cortar: <b>PARAR</b> o la tecla Esc.</div></html>"));
            JCheckBox nunca = new JCheckBox("No volver a preguntar", true);
            cuerpo.add(nunca, BorderLayout.SOUTH);
            Object[] op = {"Empezar a llamar", "Cancelar"};
            if (JOptionPane.showOptionDialog(app, cuerpo, "Repetir CQ con tu voz", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, op, op[1]) != 0) return false;
            if (nunca.isSelected()) LibroGuardiaUI.ConfigApp.put("VOZ_PC_SABIDO", "SI");
        }
        if (!AvisoPotencia.dejar(this, app, AvisoPotencia.HABLANDO)) return false;
        modoVozAntes = modoActualCtrl;
        return porQueNoSePuedeLlamar() == null;
    }

    /** Por qué no se puede llamar ahora, o null si se puede. */
    String porQueNoSePuedeLlamar() {
        if (!app.catConectado) return "Primero pulsa «Conectar CAT»";
        if (vozDelPc()) {
            if (emisoraTransmitiendo || txPedidoSend || txDigitales) return "Ya está transmitiendo";
            if (!modoEsSsb() && !modoSinAncho()) return "Para llamar con tu voz, pon la emisora en LSB, USB, AM o FM";
            return VozPc.porQueNo(this, RepetirCq.canal());
        }
        if (!emisoraConOrdenesDsp()) return "Esta emisora no tiene mensajes de voz por el cable";
        if (emisoraTransmitiendo || txPedidoSend || txDigitales) return "Ya está transmitiendo";
        if (!modoEsSsb() && !modoSinAncho()) return "Los mensajes de voz son para fonía (LSB, USB, AM o FM)";
        return null;
    }
    // ---- 2.55: grabar los mensajes de voz desde aquí. Solo la FT-891: es la que lo ha pedido y la que se puede probar
    boolean grabaMensajes() { return panelEs891; }
    /** Por qué no se puede grabar ahora, o null si se puede. El manual lo admite en LSB, USB y AM. */
    String porQueNoSePuedeGrabar() {
        if (!app.catConectado) return "Primero pulsa «Conectar CAT»";
        if (!panelEs891) return "Con esta emisora, los mensajes se graban en ella";
        if (emisoraTransmitiendo || txPedidoSend || txDigitales) return "La emisora está transmitiendo";
        if (enDatos() || !modoEsSsb() && !"AM".equals(modoActualCtrl)) return "Pon la emisora en LSB, USB o AM para grabar";
        return null;
    }
    void grabarMensaje(int n) { ordenDirecta("Grabar mensaje de voz CH " + n, "LM0" + n + ";"); }
    void preguntarGrabacion() { if (app.catConectado) enviarOrden("¿Está grabando?", rig -> rig.pregunta("LM0;")); }
    void pararGrabacion() { if (app.catConectado) ordenDirecta("Parar la grabación", "LM00;"); }
    boolean mensajesDeVozSabidos(int n) { return vozDelPc() ? explicarVozPc() : "SI".equals(LibroGuardiaUI.ConfigApp.get("MENSAJES_VOZ_SABIDO", "NO")) || explicarMensajes(n); }
    long dialParaCq() { return VozPc.ocupada() ? 0 : dialHz(); }      // 0 = ahora no se mira

    // ============= 2.49: AJUSTES DE UN TOQUE Y MEMORIAS =============
    static final int MODO_LSB = PM_SSB_L, MODO_USB = PM_SSB_U, MODO_CW = PM_CW_U, MODO_AM = PM_AM, MODO_FM = PM_FM, MODO_DATOS = RigDirecto.PM_DIG_U;
    /** El modo tal como lo dice la emisora (con DATOS y CW-R, que en la pantalla no salen). */
    volatile int modoCrudo = 0;

    static String nombreModo(int codigo) {
        return switch (codigo) {
            case PM_SSB_L -> "LSB"; case PM_SSB_U -> "USB"; case PM_CW_U -> "CW"; case RigDirecto.PM_CW_L -> "CW-R"; case PM_AM -> "AM"; case PM_FM -> "FM"; case RigDirecto.PM_C4FM -> "C4FM";
            case RigDirecto.PM_DIG_U -> "DATA"; case RigDirecto.PM_DIG_L -> "DATA-L"; default -> "";
        };
    }
    /** Modo para FT8: el de datos en las Yaesu que lo tienen (el USB de datos); en las demás, USB. */
    static int modoParaDatos(EmisoraConfig e) { return e != null && (e.es891() || yaesuCompleta(e.modelo) || e.modelo.contains("FTX-1")) ? MODO_DATOS : MODO_USB; }

    // ---- 2.52: para DIGITALES → CW
    /** true = en CW (o CW-R), false = en otro modo, null = sin CAT o no se sabe. */
    Boolean emisoraEnCw() {
        String n = nombreModo(modoCrudo);
        return !app.catConectado || n.isEmpty() ? null : n.startsWith("CW");
    }
    /** El tono en el que se oye en CW la señal del dial: el PITCH de la emisora, si lo dice por el cable (las Yaesu); si no, 650 Hz. */
    int pitchCw() { return tonoCw; }
    boolean pitchSabido() { return pitchSabido && app.catConectado; }
    private volatile boolean pitchSabido = false;
    /** Hacia dónde suben los tonos: 1 en USB y datos, -1 en LSB, 0 en AM y FM. */
    int ladoDelSonido() {
        String n = nombreModo(modoCrudo);
        return n.equals("LSB") || n.equals("DATA-L") ? -1 : n.equals("USB") || n.equals("DATA") ? 1 : 0;
    }
    private volatile boolean quiereBkIn = false;
    private volatile int bkIn = -1;
    private volatile long bkInMs = 0;
    /** Con la llave, la emisora solo transmite si tiene el BK-IN encendido: mientras haga falta, se le pregunta. */
    void preguntarBkIn(boolean si) { quiereBkIn = si && botonFuncionPorTexto.containsKey("BK-IN"); }
    /** 1 = encendido, 0 = apagado, -1 = esta emisora no lo dice (o todavía no ha contestado). */
    int bkIn() { return app.catConectado && System.currentTimeMillis() - bkInMs < 15_000 ? bkIn : -1; }
    void encenderBkIn() { ordenDirecta("BK-IN ON", "BI1;"); }

    private boolean enDatos() { return app.catConectado && (modoCrudo == RigDirecto.PM_DIG_U || modoCrudo == RigDirecto.PM_DIG_L); }

    /**
     * 2.51: lo que pone el rótulo del modo cuando la emisora está en uno que no es del contacto: datos en las Yaesu, FSK en las Kenwood y RTTY en
     * las Icom. «» = vale el del contacto. Antes se quedaba el último de fonía: en FT8 en 40 m ponía «LSB» (visto con la FT-891 de Javier).
     */
    String rotuloDeDatos() {
        if (!enDatos()) return "";
        EmisoraConfig e = emisoraActiva();
        boolean abajo = modoCrudo == RigDirecto.PM_DIG_L;
        if (e != null && esIcom(e.modelo)) return "RTTY";
        if (e != null && e.modelo.contains("Kenwood")) return abajo ? "FSK" : "FSK-R";
        RigDirecto d = RigDirecto.actual;
        return d != null && d.enRtty ? "RTTY" : nombreModo(modoCrudo);
    }

    /** 2.51: el modo que usan las cascadas para colocar cada señal: el del contacto o, con la emisora en datos, USB (en DATA-L, LSB). */
    private String modoDeCascada() {
        if (enDatos()) return modoCrudo == RigDirecto.PM_DIG_L ? "LSB" : "USB";
        return app.cbModo.getSelectedItem() == null ? "" : app.cbModo.getSelectedItem().toString();
    }

    /** 2.62: a una memoria de la emisora: si transmite en otra frecuencia, con SPLIT; si no, sin él. */
    void irAMemoria(long rx, int modo, long tx) {
        irA(rx, modo);
        boolean dos = tx > 0 && tx != rx;
        if (!app.catConectado || !dos && !splitPuesto()) return;
        enviarOrden(dos ? "SPLIT" : "sin SPLIT", rig -> {
            if (dos) {
                boolean enB = false;
                try { int v = rig.getInt("Vfo"); enB = v == PM_VFOB || v == PM_VFOBB || v == PM_VFOBA; } catch (Exception ignored) { }
                rig.put(enB ? "FreqA" : "FreqB", (int) tx);
            }
            rig.put("Split", dos ? PM_SPLITON : PM_SPLITOFF);
        });
    }
    /** Dónde transmite, si está puesto el SPLIT; 0 = donde recibe. */
    long txConSplit() { return splitPuesto() ? txSplitHz : 0; }

    int modoDeAhora() {
        if (app.catConectado && modoCrudo != 0 && !nombreModo(modoCrudo).isEmpty()) return modoCrudo;
        Object m = app.cbModo.getSelectedItem();
        return m == null ? 0 : codigoModoOmniRig(m.toString(), dialHz());
    }
    boolean splitPuesto() { return txSplitHz > 0 || tgSplit != null && tgSplit.isSelected(); }

    /** ¿Está ya la emisora en ese modo, y la pestaña con sus filtros? */
    boolean modoPuesto(int codigo) {
        String n = app.convertirModoOmniRig(codigo);
        if (n.isEmpty()) return (modoCrudo == codigo || app.convertirModoOmniRig(modoCrudo).isEmpty())   // los de datos no se leen igual en todas
                && (!panelEs891 || panelControlEmisora == null || !panelControlEmisora.isShowing() || modoFiltros.equals(nombreModo(modoCrudo)));   // 2.51: con sus filtros
        return n.equals(app.convertirModoOmniRig(modoCrudo)) && (panelControlEmisora == null || !panelControlEmisora.isShowing() || n.equals(modoActualCtrl));
    }

    /** Frecuencia, banda y modo de una vez, en el VFO que se esté usando (0 = no tocar). Sin CAT, solo en la pantalla. */
    void irA(long hz, int modo) {
        if (hz > 0) { irAFrecuenciaDesdeCascada(hz); ajustarBandaYModo(hz, false); }
        if (modo != 0) {
            String n = app.convertirModoOmniRig(modo);
            if (n.isEmpty() && nombreModo(modo).startsWith("CW")) n = "CW";
            if (comboContiene(app.cbModo, n)) app.cbModo.setSelectedItem(n);
            if (app.catConectado) enviarOrden("modo " + nombreModo(modo), rig -> {
                VentanaDigitales.ponerModoEmisora(rig, modo);
                if (hz > 0) ponerFrecuenciaEmisora(rig, (int) hz);   // 2.50: mira ponerFrecuenciaYModo
            });
        }
        refrescarFrontal();
    }

    void decirEstado(String t, boolean bien) {
        if (!bien) { avisoCtrl(t); return; }
        if (lblCtrlEstado == null) return;
        lblCtrlEstado.setForeground(new Color(140, 230, 140));
        lblCtrlEstado.setText("✓ " + t);
    }

    /** La pestaña de la emisora: de ella salen los ajustes, y con sus mandos se ponen. */
    JPanel pestanaActual() { return emisoraActiva() != null && emisoraActiva().conMandos() ? panelEmisoraActual : null; }
    boolean esFiltroLo(JSlider s) { return s == slLo; }
    boolean esFiltroHi(JSlider s) { return s == slHi; }
    /** Kenwood en fonía: LO y HI son los dos cortes («200 Hz a 2.600 Hz»), no ancho y desplazamiento. */
    boolean filtroDeCortes() { return slLo != null && !panelEs891 && !"CW".equals(modoActualCtrl); }
    boolean filtroDeCortes(int modo) { return slLo != null && !panelEs891 && !nombreModo(modo).startsWith("CW"); }   // 2.51
    /** A las Icom no se les preguntan los mandos: solo se sabe lo que se ha movido desde aquí. */
    boolean seSabe(JComponent c) {
        EmisoraConfig e = emisoraActiva();
        return e == null || !esIcom(e.modelo) || c.getClientProperty("usadoMs") != null;
    }

    /** Con la ventana de los ajustes abierta, los mandos se leen aunque no se vea la pestaña de la emisora. */
    private volatile boolean mandosHacenFalta = false, leerTodoYa = false;
    private final Set<String> mandosLeidos = java.util.concurrent.ConcurrentHashMap.newKeySet();
    void leerMandosSiempre(boolean si) {
        mandosLeidos.clear();
        mandosHacenFalta = si;
        leerTodoYa = si;
    }
    /** ¿Falta por leer algún mando desde que se abrió esa ventana? */
    boolean leyendoMandos() { return app.catConectado && mandosHacenFalta && leerMandosDeEmisora() && !mandosLeidos.containsAll(new ArrayList<>(lectoresEmisora.keySet())); }
    String modoParaCq() { return VozPc.ocupada() ? modoVozAntes : modoActualCtrl; }
    boolean pideListaRec() { return panelEs891; }

    /** Antes de la primera llamada: BK-IN, si hace falta (como en los CH). Devuelve lo que hay que hacer al acabar, para dejarlo como estaba. */
    Runnable prepararLlamadas() {
        if (vozDelPc()) return () -> { };      // 2.58
        JToggleButton bk = panelEs891 || canalesDeVoz() == 4 ? null : botonFuncionPorTexto.get("BK-IN");
        if (bk == null || bk.isSelected()) return () -> { };
        ordenDirecta("BK-IN, para que transmita el mensaje", "BI1;");
        bkInQueda(true);
        return () -> { if (app.catConectado) { ordenDirecta("BK-IN, como estaba", "BI0;"); bkInQueda(false); } };
    }
    /** 2.65: el botón BK-IN queda ya como se ha mandado. Si no, hasta que se volvía a leer (varios segundos), al llamar otra vez se creía encendido y el mensaje no salía al aire. */
    private void bkInQueda(boolean si) {
        JToggleButton bk = botonFuncionPorTexto.get("BK-IN");
        if (bk == null) return;
        bk.putClientProperty("usadoMs", System.currentTimeMillis());   // lo que ya venía de camino es de antes
        ponerDesdeEmisora(() -> bk.setSelected(si));
    }
    boolean mandarMensajeCq(int n) {
        if (porQueNoSePuedeLlamar() != null) return false;
        mensajeSonando = n;
        if (vozDelPc()) { VozPc.transmitir(this, n); return true; }
        ordenDirecta("Repetir CQ: mensaje CH " + n, ordenMensaje(n));
        marcarMensaje(n, true);
        return true;
    }
    boolean mensajeCortado() { return mensajeSonando == 0; }
    void mensajeCqAcabado() { int n = mensajeSonando; mensajeSonando = 0; marcarMensaje(n, false); }
    void cortarMensajeCq() { mensajeCqAcabado(); if (vozDelPc()) { VozPc.cortar(); return; } if (app.catConectado) ordenDirecta("Mensaje de voz parado", ordenMensaje(0)); }
    private void marcarMensaje(int n, boolean si) {
        if (n < 1 || n > botonesMensaje.length) return;
        botonesMensaje[n - 1].putClientProperty(BotonEmisoraUI.EN_USO, si ? Boolean.TRUE : null);
        botonesMensaje[n - 1].repaint();
    }
    void cqCambiado(boolean llama) {
        if (btnRepetirCq == null) return;
        btnRepetirCq.setText(llama ? "PARAR CQ" : "REPETIR CQ");
        btnRepetirCq.putClientProperty(BotonEmisoraUI.EN_USO, llama ? Boolean.TRUE : null);
        btnRepetirCq.repaint();
    }

    /** Botón que va pasando por varios estados (por ejemplo ATT: OFF, 6, 12, 18 dB). */
    private JButton botonCiclo(String[] textos, String[] ordenes, String ayuda) {
        JButton b = botonCtrl(textos[0]);
        b.setFont(new Font("Arial", Font.BOLD, 11));
        b.setMargin(new Insets(5, 1, 5, 1));
        b.setToolTipText(ayuda);
        int[] estado = {0};
        java.util.function.IntConsumer mostrar = i -> {
            estado[0] = i;
            b.setText(textos[i]);
            b.setFont(new Font("Arial", Font.BOLD, textos[i].length() > 7 ? 9 : 11));   // "AGC AUTO" cabe entero
            // ATT, N.R. y AGC: encendido = verde. ANT: siempre normal (las dos antenas son "normales")
            boolean verde = i != 0 && !textos[0].equals("ANT") && !ordenes[i].equals(ordenes[0]);
            b.setForeground(verde ? VERDE_ENCENDIDO : UIManager.getColor("Button.foreground"));
        };
        b.addActionListener(e -> {
            if (!emisoraConOrdenesDsp()) return;
            int sig = (estado[0] + 1) % textos.length;
            if (textos[0].equals("ANT") && sig == 0) sig = 1;   // ANT: solo 1 y 2
            mostrar.accept(sig);
            b.putClientProperty("usadoMs", System.currentTimeMillis());
            ordenDirecta(textos[sig], ordenes[sig]);
        });
        b.putClientProperty(Ajustes.TEXTOS, textos);   // 2.49
        b.putClientProperty(Ajustes.MOSTRAR, mostrar);
        // Respuesta de la emisora: se busca qué estado es
        String prefijo = claveLectura(ordenes[0]);
        lectoresEmisora.put(prefijo, carga -> {
            if (recienUsado(b)) return;
            String respuesta = prefijo + carga + ";";
            int encontrado = -1;
            for (int i = ordenes.length - 1; i >= 0; i--) if (ordenes[i].equals(respuesta)) { encontrado = i; break; }
            if (encontrado < 0 && prefijo.equals("GT0")) {   // FT-891: 4, 5 y 6 son AGC automático
                String d = carga.replaceAll("[^0-9]", "");
                if (!d.isEmpty() && Integer.parseInt(d) >= 4) encontrado = ordenes.length - 1;
                else if (d.equals("2")) encontrado = java.util.Arrays.asList(ordenes).indexOf("GT03;");   // 2.56: FT-450, 2 también es lento
            }
            if (encontrado < 0 && prefijo.equals("GT")) {   // AGC: valor libre -> rápido o lento
                String d = carga.replaceAll("[^0-9]", "");
                if (!d.isEmpty()) {
                    int v = Integer.parseInt(d);
                    encontrado = v <= 5 ? 0 : v < 126 ? 1 : v < 210 ? 2 : 3;
                }
            }
            if (encontrado >= 0) {
                int fin = encontrado;
                ponerDesdeEmisora(b, () -> mostrar.accept(fin));
            }
        });
        controlesSoloCat.add(b);
        return b;
    }

    /** Botón de encender/apagar con una orden para cada cosa. */
    private JToggleButton botonFuncion(String texto, String ordenOn, String ordenOff, String ayuda) {
        JToggleButton t = botonSeleccion(texto);
        t.setFont(new Font("Arial", Font.BOLD, 11));
        t.setMargin(new Insets(5, 1, 5, 1));
        t.setToolTipText(ayuda);
        t.addActionListener(e -> {
            if (!emisoraConOrdenesDsp()) { t.setSelected(!t.isSelected()); return; }
            t.putClientProperty("usadoMs", System.currentTimeMillis());
            ordenDirecta(texto + (t.isSelected() ? " ON" : " OFF"), t.isSelected() ? ordenOn : ordenOff);
        });
        String prefijo = claveLectura(ordenOn);
        lectoresEmisora.put(prefijo, carga -> {
            if (recienUsado(t)) return;
            String respuesta = prefijo + carga + ";";
            if (respuesta.equals(ordenOn)) ponerDesdeEmisora(t, () -> t.setSelected(true));
            else if (respuesta.equals(ordenOff)) ponerDesdeEmisora(t, () -> t.setSelected(false));
        });
        botonFuncionPorTexto.put(texto, t);
        controlesSoloCat.add(t);
        return t;
    }

    private final Map<String, JToggleButton> botonFuncionPorTexto = new HashMap<>();

    /** Pone los mandos del filtro según el modo: LO/HI en SSB y AM, WIDTH/SHIFT en CW. */
    private void cargarFiltrosSegunModo() {
        refrescarAnchoYaesu();
        if (panelFtx1) refrescarFmFtx1();   // 2.65
        if (slLo == null) return;
        boolean cw = "CW".equals(modoActualCtrl);
        boolean fonia = "USB".equals(modoActualCtrl) || "LSB".equals(modoActualCtrl) || "AM".equals(modoActualCtrl);
        valoresLo = cw ? CW_WIDTH : fonia ? SSB_LO : new int[0];
        valoresHi = cw ? (panelEs570 ? new int[0] : CW_SHIFT) : fonia ? SSB_HI : new int[0];
        lblLoNombre.setText(cw ? "WIDTH" : "LO");
        lblHiNombre.setText(cw ? "SHIFT" : "HI");
        if (panelEs891) {   // FT-891: ancho (WIDTH) y desplazamiento (SHIFT) en SSB y CW
            boolean ssb = "USB".equals(modoActualCtrl) || "LSB".equals(modoActualCtrl);
            cw |= modoActualCtrl.isEmpty() && !modoFiltros.isEmpty();   // 2.51: en datos, RTTY y CW-R son los mismos anchos que en CW
            valoresLo = cw ? FT891_CW_ANCHO : ssb ? FT891_SSB_ANCHO : new int[0];
            valoresHi = (cw || ssb) ? FT891_SHIFT : new int[0];
            lblLoNombre.setText("WIDTH");
            lblHiNombre.setText("SHIFT");
        }
        cargandoFiltros = true;
        for (JSlider sl : new JSlider[]{slLo, slHi}) sl.putClientProperty("cargando", Boolean.TRUE);
        slLo.setMaximum(Math.max(0, valoresLo.length - 1));
        slHi.setMaximum(Math.max(0, valoresHi.length - 1));
        slLo.setValue(0);
        slHi.setValue(0);
        for (JSlider sl : new JSlider[]{slLo, slHi}) { sl.putClientProperty("cargando", null); sl.putClientProperty("tocado", null); sl.repaint(); }
        cargandoFiltros = false;
        lblLoValor.setText(valoresLo.length == 0 ? "—" : "—");
        lblHiValor.setText(valoresHi.length == 0 ? "—" : "—");
        slLo.setEnabled(app.catConectado && valoresLo.length > 0);
        slHi.setEnabled(app.catConectado && valoresHi.length > 0);
    }

    private JSlider deslizadorFiltro(boolean esLo, JLabel valor) {
        JSlider sl = new JSlider(0, 1, 0);
        javax.swing.Timer envio = new javax.swing.Timer(250, e -> {
            int[] vals = esLo ? valoresLo : valoresHi;
            int idx = sl.getValue();
            if (idx < 0 || idx >= vals.length) return;
            int hz = vals[idx];
            boolean cw = "CW".equals(modoActualCtrl);
            String orden = esLo ? String.format("FW%04d;", hz / 10) : String.format("IS %04d;", hz);
            if (panelEs570) {   // TS-570: SSB/AM con SL/SH (número de opción), CW con FW en hercios
                orden = cw ? (esLo ? String.format("FW%04d;", hz) : null)
                        : String.format(esLo ? "SL%02d;" : "SH%02d;", idx);
                if (orden == null) return;
            }
            if (panelEs891) {
                if (esLo) {
                    // Primero estrecho/ancho (NA) y luego el ancho (SH): como lo hace la propia emisora
                    boolean estrecho = hz <= (vals == FT891_CW_ANCHO ? 500 : 1800);
                    ordenDirecta("WIDTH " + hzTexto(hz), "NA0" + (estrecho ? 1 : 0) + ";");
                    ordenDirecta("WIDTH " + hzTexto(hz), String.format("SH01%02d;", idx + 1));
                    filtrosBanda.anchoMandado(String.format("1%02d", idx + 1));   // 2.49: a ver si hace caso
                } else {
                    ordenDirecta("SHIFT " + textoShift(hz), String.format("IS0%d%s%04d;", hz == 0 ? 0 : 1, hz < 0 ? "-" : "+", Math.abs(hz)));
                }
                return;
            }
            String nombre = esLo ? (cw ? "WIDTH " : "LO ") : (cw ? "SHIFT " : "HI ");
            ordenDirecta(nombre + hzTexto(hz), orden);
        });
        envio.setRepeats(false);
        sl.addChangeListener(e -> {
            if (cargandoFiltros) return;
            int[] vals = esLo ? valoresLo : valoresHi;
            int idx = sl.getValue();
            if (idx >= 0 && idx < vals.length) valor.setText(panelEs891 && !esLo ? textoShift(vals[idx]) : hzTexto(vals[idx]));
            if (actualizandoDesdeEmisora) return;
            sl.putClientProperty("usadoMs", System.currentTimeMillis());
            if (app.catConectado) envio.restart();
        });
        if (panelEs891) {
            // FT-891: SH0 contesta "SH0" + encendido + opción (01..); IS0 contesta "IS0" + encendido + signo + hercios
            String clave = esLo ? "SH0" : "IS0";
            prefijosMandos.add(clave);
            lectoresEmisora.put(clave, carga -> {
                int[] vals = esLo ? valoresLo : valoresHi;
                if (recienUsado(sl) || vals.length == 0 || carga.length() < 3) return;
                int fin;
                if (esLo) {
                    String d = carga.replaceAll("[^0-9]", "");
                    if (d.length() < 3) return;
                    int opcion = Integer.parseInt(d.substring(1, 3));
                    if (opcion < 1 || opcion > vals.length) return;   // 00 = el ancho por defecto de la emisora
                    fin = opcion - 1;
                } else {
                    int signo = carga.contains("-") ? -1 : 1;
                    String d = carga.substring(1).replaceAll("[^0-9]", "");
                    if (d.isEmpty()) return;
                    int hz = carga.charAt(0) == '0' ? 0 : signo * Integer.parseInt(d);
                    int mejor = 0;
                    for (int k = 1; k < vals.length; k++) if (Math.abs(vals[k] - hz) < Math.abs(vals[mejor] - hz)) mejor = k;
                    fin = mejor;
                }
                ponerDesdeEmisora(sl, () -> {
                    sl.setValue(fin);
                    sl.putClientProperty("tocado", Boolean.TRUE);
                    valor.setText(esLo ? hzTexto(vals[fin]) : textoShift(vals[fin]));
                    sl.repaint();
                });
            });
            controlesSoloCat.add(sl);
            return sl;
        }
        prefijosMandos.add(panelEs570 ? (esLo ? "SL" : "SH") : (esLo ? "FW" : "IS"));
        if (panelEs570 && esLo) prefijosMandos.add("FW");
        if (panelEs570) {
            // TS-570: SL y SH contestan el número de opción; FW (CW) contesta el ancho en hercios
            lectoresEmisora.put(esLo ? "SL" : "SH", carga -> {
                String d = carga.replaceAll("[^0-9]", "");
                int[] vals = esLo ? valoresLo : valoresHi;
                if (d.isEmpty() || recienUsado(sl) || "CW".equals(modoActualCtrl) || vals.length == 0) return;
                int fin = Math.max(0, Math.min(vals.length - 1, Integer.parseInt(d)));
                ponerDesdeEmisora(sl, () -> {
                    sl.setValue(fin);
                    sl.putClientProperty("tocado", Boolean.TRUE);
                    valor.setText(hzTexto(vals[fin]));
                    sl.repaint();
                });
            });
            if (esLo) lectoresEmisora.put("FW", carga -> {
                String d = carga.replaceAll("[^0-9]", "");
                if (d.isEmpty() || recienUsado(sl) || !"CW".equals(modoActualCtrl) || valoresLo.length == 0) return;
                int hz = Integer.parseInt(d);
                int mejor = 0;
                for (int k = 1; k < valoresLo.length; k++) if (Math.abs(valoresLo[k] - hz) < Math.abs(valoresLo[mejor] - hz)) mejor = k;
                int fin = mejor;
                ponerDesdeEmisora(sl, () -> {
                    sl.setValue(fin);
                    sl.putClientProperty("tocado", Boolean.TRUE);
                    valor.setText(hzTexto(valoresLo[fin]));
                    sl.repaint();
                });
            });
            controlesSoloCat.add(sl);
            return sl;
        }
        // FW (LO/WIDTH, en decenas de Hz) e IS (HI/SHIFT, en Hz): se pone la opción más cercana
        lectoresEmisora.put(esLo ? "FW" : "IS", carga -> {
            String d = carga.replaceAll("[^0-9]", "");
            if (d.isEmpty() || recienUsado(sl)) return;
            int hz = Integer.parseInt(d) * (esLo ? 10 : 1);
            int[] vals = esLo ? valoresLo : valoresHi;
            if (vals.length == 0) return;
            int mejor = 0;
            for (int k = 1; k < vals.length; k++) if (Math.abs(vals[k] - hz) < Math.abs(vals[mejor] - hz)) mejor = k;
            int fin = mejor;
            ponerDesdeEmisora(sl, () -> {
                sl.setValue(fin);
                sl.putClientProperty("tocado", Boolean.TRUE);
                valor.setText(hzTexto(vals[fin]));
                sl.repaint();
            });
        });
        controlesSoloCat.add(sl);
        return sl;
    }

    // ================================================================== ACOPLAR y filtros FTDX10 / FT-710 (2.04)

    private JSlider slPotencia;                    // el mando PWR de la pestaña (para devolver la potencia)
    // 2.33: potencias por modo. FT-891: tres mandos (menú 16: SSB, AM y DATA/CW/FM/RTTY; HF 16-01..03, 50 MHz 16-04..06).
    // FT-991: un mando (PC, la del modo puesto) con el letrero del modo.
    private volatile JSlider[] slPotencias891;
    private volatile JLabel lblPwr991;
    private volatile boolean potencia891En50 = false;
    private volatile String grupoPwr991 = "";
    private volatile long ultimoGrupoPotenciaMs = 0;
    private final Map<String, java.util.function.Consumer<String>> lectoresPotencia891 = new HashMap<>();

    /** FT-891: los tres mandos de potencia (SSB, AM, DATA/CW/FM). Siguen solos la banda (HF o 50 MHz). */
    private JPanel[] mandosPotencia891() {
        String[] nombres = {"P.SSB", "P.AM", "P.DAT"};
        String[] cortos = {"SSB", "AM", "DATA/CW/FM"};
        String[] ayudas = {
                "Potencia en SSB (LSB y USB). Menú 16-01 de la FT-891 (16-04 en 50 MHz)",
                "Potencia en AM (portadora, hasta 40 W). Menú 16-02 (16-05 en 50 MHz)",
                "Potencia en DATA, CW, FM y RTTY: la de los modos digitales como FT8. Menú 16-03 (16-06 en 50 MHz)"};
        int[] max = {100, 40, 100};
        JSlider[] sls = new JSlider[3];
        JPanel[] filas = new JPanel[3];
        lectoresPotencia891.clear();
        potencia891En50 = false;
        for (int i = 0; i < 3; i++) {
            final int k = i;
            JSlider sl = new JSlider(5, max[i], 5);
            sl.putClientProperty(TEXTO_BARRA, (java.util.function.IntFunction<String>) v -> v + " W");   // 2.51
            sls[i] = sl;
            JLabel valor = new JLabel("—");
            sl.setToolTipText(ayudas[i] + " · ahora: HF");
            javax.swing.Timer envio = new javax.swing.Timer(250, e -> {
                int v = sl.getValue();
                boolean de50 = potencia891En50;
                ordenDirecta("Potencia " + cortos[k] + (de50 ? " (50 MHz) " : " (HF) ") + v + " W",
                        String.format("EX16%02d%03d;", k + 1 + (de50 ? 3 : 0), v));
            });
            envio.setRepeats(false);
            sl.addChangeListener(e -> {
                valor.setText(sl.getValue() + " W");
                if (actualizandoDesdeEmisora) return;   // lo ha movido la emisora: no se reenvía
                sl.putClientProperty("usadoMs", System.currentTimeMillis());
                if (app.catConectado) envio.restart();
            });
            controlesSoloCat.add(sl);
            for (int b = 0; b < 2; b++) {
                final boolean de50 = b == 1;
                lectoresPotencia891.put(String.format("EX16%02d", k + 1 + b * 3), carga -> {
                    String d = carga.replaceAll("[^0-9]", "");
                    if (d.length() < 3 || de50 != potencia891En50 || recienUsado(sl)) return;
                    int v = Integer.parseInt(d.substring(0, 3));
                    ponerDesdeEmisora(sl, () -> {
                        sl.setValue(Math.max(sl.getMinimum(), Math.min(sl.getMaximum(), v)));
                        valor.setText(sl.getValue() + " W");
                        sl.putClientProperty("tocado", Boolean.TRUE);
                        sl.repaint();
                    });
                });
            }
            JLabel nombre = new JLabel(nombres[i]);
            nombre.setToolTipText(ayudas[i]);
            filas[i] = filaMando(nombre, sl, valor);
        }
        slPotencias891 = sls;
        ponerBandaPotencia891(false);
        return filas;
    }

    /** FT-891: pregunta (y escucha) las tres potencias de la banda en uso: HF (16-01..03) o 50 MHz (16-04..06). */
    private void ponerBandaPotencia891(boolean en50) {
        potencia891En50 = en50;
        for (int b = 0; b < 2; b++) {
            boolean activa = (b == 1) == en50;
            for (int k = 1; k <= 3; k++) {
                String clave = String.format("EX16%02d", k + b * 3);
                if (activa) {
                    java.util.function.Consumer<String> l = lectoresPotencia891.get(clave);
                    if (l != null) lectoresEmisora.put(clave, l);
                    prefijosMandos.add(clave);
                } else {
                    lectoresEmisora.remove(clave);
                    prefijosMandos.remove(clave);
                }
            }
        }
        JSlider[] sls = slPotencias891;
        if (sls != null) {
            String banda = en50 ? "50 MHz" : "HF";
            SwingUtilities.invokeLater(() -> {
                for (JSlider sl : sls) {
                    String t = sl.getToolTipText();
                    if (t != null) sl.setToolTipText(t.replaceAll(" · ahora: .*$", "") + " · ahora: " + banda);
                }
            });
        }
    }

    /** Cada segundo, con la frecuencia y el modo de la emisora: FT-891 → banda de las potencias; FT-991 → letrero del modo. */
    private void revisarGrupoPotencia(double hz, int modo) {
        if (slPotencias891 != null && hz > 100_000) {
            boolean en50 = hz >= 30_000_000;
            if (en50 != potencia891En50) {
                ponerBandaPotencia891(en50);
                registroCat("Potencias FT-891: ahora las de " + (en50 ? "50 MHz (menú 16-04..06)" : "HF (menú 16-01..03)"));
            }
        }
        JLabel nl = lblPwr991;
        if (nl != null && modo != 0) {
            String g = (modo == PM_SSB_L || modo == PM_SSB_U) ? "SSB" : modo == PM_AM ? "AM" : "DAT";
            if (!g.equals(grupoPwr991)) {
                grupoPwr991 = g;
                String quien = g.equals("SSB") ? "SSB (LSB y USB)" : g.equals("AM") ? "AM" : "DATA, CW, FM y RTTY";
                SwingUtilities.invokeLater(() -> {
                    nl.setText("P." + g);
                    nl.setToolTipText("La FT-991 guarda una potencia para cada modo: este mando mueve ahora la de " + quien
                            + ". Al cambiar de modo, cambia sola.");
                });
            }
        }
    }
    private JSlider slAnchoYaesu;                  // WIDTH de la FTDX10 / FT-710
    private volatile String ultimoAc = "";         // lo último que ha dicho la emisora del acoplador ("AC…")
    private volatile long ultimoAcMs = 0;
    private volatile int ultimaPotencia = -1;      // lo último que ha dicho la emisora de la potencia ("PC…", en vatios)
    private volatile long ultimaPotenciaMs = 0;
    private volatile boolean acoplando = false;
    private static final int POTENCIA_ACOPLAR = 10;   // vatios mientras se acopla (por si la ROE es muy alta)
    // Anchos de filtro de la FTDX10 y la FT-710 (los de Hamlib, ftdx101.c): posición 1, 2… de la orden SH
    private static final int[] FTDX10_ANCHO_SSB = {0, 300, 400, 600, 850, 1100, 1200, 1500, 1650, 1800, 1950, 2100, 2200, 2300, 2400,
            2500, 2600, 2700, 2800, 2900, 3000, 3200, 3500, 4000};
    private static final int[] FTDX10_ANCHO_CW = {0, 50, 100, 150, 200, 250, 300, 350, 400, 450, 500, 600, 800, 1200, 1400, 1700,
            2000, 2400, 3000, 3200, 3500, 4000};

    /** FTDX10 (no la FTDX101) y FT-710: llevan WIDTH y SHIFT en la pestaña. */
    static boolean filtrosFtdx10(String m) { return m != null && (m.trim().endsWith("FTDX10") || m.contains("FT-710")); }

    private boolean modoEsSsb() { return "USB".equals(modoActualCtrl) || "LSB".equals(modoActualCtrl); }
    private boolean modoSinAncho() { return "AM".equals(modoActualCtrl) || "FM".equals(modoActualCtrl); }

    // Los de la FT-991 y la 991A (Hamlib, ft991.c): los estrechos (hasta 1800 en SSB y 500 en CW) piden además NARROW
    private static final int[] FT991_ANCHO_SSB = {0, 200, 400, 600, 850, 1100, 1350, 1500, 1650, 1800, 1950, 2100, 2200, 2300,
            2400, 2500, 2600, 2700, 2800, 2900, 3000, 3200};
    private static final int[] FT991_ANCHO_CW = {0, 50, 100, 150, 200, 250, 300, 350, 400, 450, 500, 800, 1200, 1400, 1700, 2000, 2400, 3000};

    private int[] anchosYaesu() { return anchosYaesu(modoEsSsb()); }
    /** 2.65: los de la FTX-1 en LSB y USB (manual CAT 2508-C); en CW y datos son los de la FTDX10. */
    private static final int[] FTX1_ANCHO_SSB = {0, 300, 400, 600, 850, 1100, 1200, 1500, 1650, 1800, 1950, 2100, 2250, 2400, 2450,
            2500, 2600, 2700, 2800, 2900, 3000, 3200, 3500, 4000};
    private int[] anchosYaesu(boolean ssb) {
        if (ssb && panelModelo.contains("FTX-1")) return FTX1_ANCHO_SSB;
        if (panelModelo.contains("991")) return ssb ? FT991_ANCHO_SSB : FT991_ANCHO_CW;
        return ssb ? FTDX10_ANCHO_SSB : FTDX10_ANCHO_CW;
    }

    // ============= 2.51: CAMBIAR A MANO UN AJUSTE GUARDADO, SIN MOVER LA EMISORA =============
    private static final String TEXTO_BARRA = "b26.textoBarra";
    /** Hasta dónde llega una barra en un modo, cómo se escribe cada valor y, si es un ancho de filtro, a cuántos hercios equivale. */
    record Escala(int min, int max, java.util.function.IntFunction<String> texto, int[] hz) { }

    /** La escala de esa barra cuando la emisora está en «modo» (los filtros cambian con él), o null si en ese modo no se usa. */
    Escala escalaDe(JSlider s, int modo) {
        String n = nombreModo(modo);
        boolean ssb = n.equals("LSB") || n.equals("USB"), sinAncho = n.equals("AM") || n.equals("FM"), cw = n.startsWith("CW");
        if (s == slLo || s == slHi) {
            boolean lo = s == slLo;
            int[] v;
            if (panelEs891) v = sinAncho ? new int[0] : lo ? ssb ? FT891_SSB_ANCHO : FT891_CW_ANCHO : FT891_SHIFT;
            else if (cw) v = lo ? CW_WIDTH : panelEs570 ? new int[0] : CW_SHIFT;
            else v = ssb || n.equals("AM") ? lo ? SSB_LO : SSB_HI : new int[0];
            return v.length == 0 ? null : new Escala(0, v.length - 1, i -> panelEs891 && !lo ? textoShift(v[i]) : hzTexto(v[i]), panelEs891 && lo ? v : null);
        }
        if (s == slAnchoYaesu) {
            int[] v = anchosYaesu(ssb);
            return sinAncho ? null : new Escala(0, v.length - 1, i -> i == 0 ? "normal" : v[i] + " Hz", v);
        }
        @SuppressWarnings("unchecked")
        java.util.function.IntFunction<String> t = (java.util.function.IntFunction<String>) s.getClientProperty(TEXTO_BARRA);
        return t == null ? null : new Escala(s.getMinimum(), s.getMaximum(), t, null);
    }

    /** Cómo se llama esa barra en un modo (en las Kenwood, LO y HI en fonía y WIDTH y SHIFT en CW). */
    String nombreDeBarra(JSlider s, int modo) {
        if (s != slLo && s != slHi) return textoDeFila(s, BorderLayout.WEST);
        boolean lo = s == slLo;
        return panelEs891 || nombreModo(modo).startsWith("CW") ? lo ? "WIDTH" : "SHIFT" : lo ? "LO" : "HI";
    }

    /** Kenwood: en fonía son dos cortes y en CW, ancho y tono: no se puede pasar de uno a otro. */
    boolean filtrosDistintos(int unModo, int otroModo) { return slLo != null && !panelEs891 && nombreModo(unModo).startsWith("CW") != nombreModo(otroModo).startsWith("CW"); }

    private String textoAnchoYaesu(int i) {
        if (modoSinAncho()) return "—";
        int[] t = anchosYaesu();
        return i == 0 ? "normal" : i < t.length ? t[i] + " Hz" : "—";   // 2.47: 00 = el ancho de fábrica para ese modo
    }

    /** Al cambiar de modo: el WIDTH llega hasta donde llega la tabla de ese modo. */
    private void refrescarAnchoYaesu() {
        JSlider sl = slAnchoYaesu;
        if (sl == null) return;
        int max = anchosYaesu().length - 1;
        ponerDesdeEmisora(() -> {
            if (sl.getMaximum() != max) sl.setMaximum(max);
            sl.setEnabled(app.catConectado && !modoSinAncho());
            sl.repaint();
            if (sl.getParent() != null) for (Component c : sl.getParent().getComponents())
                if (c instanceof JLabel l && l.getText() != null && (l.getText().endsWith("Hz") || l.getText().equals("—") || l.getText().equals("normal")))
                    l.setText(Boolean.TRUE.equals(sl.getClientProperty("tocado")) ? textoAnchoYaesu(sl.getValue()) : "—");
        });
    }

    private static JSlider sliderDe(Container c) {
        for (Component k : c.getComponents()) {
            if (k instanceof JSlider s) return s;
            if (k instanceof Container cc) { JSlider s = sliderDe(cc); if (s != null) return s; }
        }
        return null;
    }

    /**
     * ¿Tiene esta emisora acoplador automático DENTRO y se puede mandar acoplar por el cable?
     * Devuelve "YAESU", "KENWOOD", "KENWOOD570" o "ICOM" (o null si no).
     */
    static String acopladorInterno(String m) {
        if (m == null) return null;
        if (m.contains("FTX-1") || m.contains("FT-891")) return null;   // la FT-891 no lo lleva dentro (el FC-50 es aparte)
        for (String y : new String[]{"FT-991", "FT-710", "FTDX10", "FT-950", "DX1200", "DX3000", "DX5000", "DX9000", "FT-2000", "FT-450"})
            if (m.contains(y)) return "YAESU";
        if (m.contains("TS-570")) return "KENWOOD570";
        for (String k : new String[]{"TS-870", "TS-590", "TS-2000", "TS-480"}) if (m.contains(k)) return "KENWOOD";
        for (String i : new String[]{"IC-7300", "IC-7610", "IC-7600", "IC-7410", "IC-9100", "IC-746", "IC-756", "IC-7700", "IC-7800", "IC-785", "IC-7400"})
            if (m.contains(i)) return "ICOM";
        return null;
    }

    /** Potencia máxima de las Icom con acoplador (para saber qué nivel son 10 W). */
    static int vatiosMaxIcom(String m) {
        return m.contains("IC-7700") || m.contains("IC-7800") || m.contains("IC-785") ? 200 : 100;
    }

    /** La fila con el botón ACOPLAR, debajo de las funciones (solo si la emisora lleva acoplador dentro). */
    private void anadirAcoplar(JPanel p, String modelo) {
        String tipo = acopladorInterno(modelo);
        if (tipo == null) return;
        JButton b = botonAcoplar(modelo, "ACOPLAR  (a " + POTENCIA_ACOPLAR + " W)");
        JPanel fila = new JPanel(new GridLayout(1, 1));
        fila.setOpaque(false);
        fila.add(b);
        for (JComponent c : new JComponent[]{(JComponent) Box.createVerticalStrut(5), fila}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
            p.add(c);
        }
    }

    /** El botón ACOPLAR (en las Icom va en el hueco libre de las funciones, para que quepa en pantallas pequeñas). */
    private JButton botonAcoplar(String modelo, String texto) {
        String tipo = acopladorInterno(modelo);
        JButton b = botonCtrl(texto);
        b.setFont(new Font("Arial", Font.BOLD, 11));
        b.setForeground(app.TEMA_AMBAR);
        b.setMargin(new Insets(4, 4, 4, 4));
        b.setToolTipText("<html>Baja la potencia a " + POTENCIA_ACOPLAR + " W, hace que la emisora acople su acoplador automático<br>"
                + "y, al terminar, vuelve a poner la potencia que tenías. Así una ROE alta no estropea la emisora.</html>");
        b.addActionListener(e -> acoplar(modelo, tipo, b));
        controlesSoloCat.add(b);
        return b;
    }

    /** Manda una orden de texto desde un hilo cualquiera. */
    private void ordenTextoAcoplar(String descripcion, String comando) {
        registroCat("ACOPLAR · orden a Rig " + app.rigSeleccionado + ": " + comando + "  (" + descripcion + ")");
        try { SwingUtilities.invokeAndWait(() -> enviarOrden(descripcion, rig -> rig.orden(comando))); } catch (Exception ignored) { }
    }

    private void ordenIcomAcoplar(String descripcion, String modelo, int... datos) {
        try { SwingUtilities.invokeAndWait(() -> ordenIcom(descripcion, modelo, datos)); } catch (Exception ignored) { }
    }

    /** Pregunta la potencia a la emisora y espera la respuesta (en vatios), o -1. */
    private int leerPotencia() throws InterruptedException {
        long desde = System.currentTimeMillis();
        for (int intento = 0; intento < 3; intento++) {
            consultaExtra = "PC;";
            for (int i = 0; i < 12; i++) {
                Thread.sleep(100);
                if (ultimaPotenciaMs > desde) return ultimaPotencia;
            }
        }
        return -1;
    }

    /**
     * 2.27: «Probar el audio» → bajar la potencia a 10 W para la prueba de transmisión, con las mismas órdenes que ACOPLAR.
     * Devuelve {1 si ha bajado (o ya estaba a 10 W o menos), potencia de antes (-1 = no se sabe)}; {0, -1} si no se ha podido
     * (sin CAT, modelo sin orden de potencia o no se ha podido comprobar): entonces la baja el usuario a mano.
     * Se llama fuera del hilo de Swing.
     */
    int[] bajarPotenciaPrueba() throws InterruptedException {
        EmisoraConfig em = emisoraActiva();
        if (!app.catConectado || em == null) return new int[]{0, -1};
        String m = em.modelo;
        RigDirecto.Familia f = RigDirecto.familia(m);
        if (f == RigDirecto.Familia.ICOM && RigDirecto.icomConMandos(m)) {
            JSlider sp = slPotencia;
            int antes = sp != null && sp.getClientProperty("usadoMs") != null ? sp.getValue() : -1;   // nivel 0-255
            int n10 = Math.round(POTENCIA_ACOPLAR * 255f / vatiosMaxIcom(m));
            if (antes < 0 || antes > n10) {
                int[] n = bcdNivel(n10);
                ordenIcomAcoplar("Potencia " + POTENCIA_ACOPLAR + " W (probar el audio)", m, 0x14, 0x0A, n[0], n[1]);
                Thread.sleep(600);
            }
            return new int[]{1, antes};
        }
        if ((f == RigDirecto.Familia.KENWOOD || f == RigDirecto.Familia.YAESU) && !m.contains("FTX-1")) {
            int antes = leerPotencia();
            if (antes < 0) return new int[]{0, -1};
            if (antes > POTENCIA_ACOPLAR) {
                ordenTextoAcoplar("Potencia " + POTENCIA_ACOPLAR + " W (probar el audio)", String.format("PC%03d;", POTENCIA_ACOPLAR));
                Thread.sleep(400);
                int ahora = leerPotencia();
                if (ahora < 0 || ahora > POTENCIA_ACOPLAR) {
                    ordenTextoAcoplar("Potencia otra vez a " + antes + " W", String.format("PC%03d;", antes));
                    return new int[]{0, -1};
                }
            }
            return new int[]{1, antes};
        }
        return new int[]{0, -1};
    }

    /**
     * 2.31: «Probar el audio» → en las Yaesu de órdenes de texto (FT-891, FT-991, FT-710, FTDX10/101, FTX-1…), en LSB/USB
     * solo se escucha el micrófono de delante (FT-891: menú 11-05 SSB MIC SELECT = MIC de fábrica) y el sonido del ordenador
     * entra por detrás: se pone DATA-L (por debajo de 10 MHz) o DATA-U, que escucha detrás (08-09 DATA IN SELECT = REAR).
     * Devuelve el modo de antes para volver a ponerlo (0 = no se ha cambiado). Fuera del hilo de Swing.
     */
    int ponerModoDatosPrueba() throws InterruptedException {
        EmisoraConfig em = emisoraActiva();
        if (!app.catConectado || em == null || RigDirecto.familia(em.modelo) != RigDirecto.Familia.YAESU) return 0;
        long hz = ultimaFreqCatHz > 0 ? ultimaFreqCatHz : herciosDeTexto(app.txtFreqTx.getText());
        int datos = hz > 0 && hz < 10_000_000 ? RigDirecto.PM_DIG_L : RigDirecto.PM_DIG_U;
        int[] antes = {0};
        java.util.concurrent.CountDownLatch hecho = new java.util.concurrent.CountDownLatch(1);
        ordenesCat.add(rig -> {
            try {
                int m = rig.getInt("Mode");
                if (m != RigDirecto.PM_DIG_L && m != RigDirecto.PM_DIG_U && m != 0) {
                    antes[0] = m;
                    int f = rig.getInt("Freq");
                    rig.put("Mode", datos);
                    if (f > 0) ponerFrecuenciaEmisora(rig, f);   // 2.50: mira ponerFrecuenciaYModo
                    registroCat("Probar el audio: modo " + (datos == RigDirecto.PM_DIG_L ? "DATA-L" : "DATA-U") + " (el sonido del ordenador entra por detrás)");
                }
            } catch (Throwable ex) {
                registroCat("Probar el audio: no se pudo poner el modo DATA: " + ex.getMessage());
            } finally {
                hecho.countDown();
            }
        });
        hecho.await(3, java.util.concurrent.TimeUnit.SECONDS);
        if (antes[0] != 0) Thread.sleep(500);
        return antes[0];
    }

    /** 2.31: después de la prueba, el modo que había. */
    void volverModoPrueba(int antes) {
        if (antes == 0 || !app.catConectado) return;
        ordenesCat.add(rig -> {
            try {
                int f = rig.getInt("Freq");
                rig.put("Mode", antes);
                if (f > 0) ponerFrecuenciaEmisora(rig, f);
                registroCat("Probar el audio: otra vez el modo de antes");
            } catch (Throwable ex) { registroCat("Probar el audio: no se pudo volver al modo de antes: " + ex.getMessage()); }
        });
    }

    /** 2.27: después de la prueba, la potencia que había (si se sabe y se había bajado). */
    void volverPotenciaPrueba(int antes) {
        EmisoraConfig em = emisoraActiva();
        if (!app.catConectado || em == null || antes < 0) return;
        String m = em.modelo;
        RigDirecto.Familia f = RigDirecto.familia(m);
        if (f == RigDirecto.Familia.ICOM && RigDirecto.icomConMandos(m)) {
            if (antes > Math.round(POTENCIA_ACOPLAR * 255f / vatiosMaxIcom(m))) {
                int[] n = bcdNivel(antes);
                ordenIcomAcoplar("Potencia otra vez (probar el audio)", m, 0x14, 0x0A, n[0], n[1]);
            }
        } else if (antes > POTENCIA_ACOPLAR) {
            ordenTextoAcoplar("Potencia otra vez a " + antes + " W", String.format("PC%03d;", antes));
        }
    }

    /** ¿Lo último que dijo la emisora del acoplador es «sintonizando»? */
    private boolean acSintonizando(String tipo, long desde) {
        String c = ultimoAc;
        if (ultimoAcMs <= desde || c == null) return false;
        String d = c.replace(' ', '0');
        if (d.length() < 3) return false;
        char p3 = d.charAt(2);
        return tipo.equals("YAESU") ? (p3 == '2' || p3 == '3') : p3 == '1';   // Kenwood: P3 = 1 mientras sintoniza
    }

    /**
     * ACOPLAR (2.04): baja la potencia a 10 W (y comprueba que ha bajado), manda acoplar, espera a que la emisora
     * deje de transmitir y vuelve a poner la potencia que había.
     */
    private void acoplar(String modelo, String tipo, JButton b) {
        if (!app.catConectado) {
            JOptionPane.showMessageDialog(app, "Primero pulsa «Conectar CAT».", "Acoplar", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (acoplando) return;
        if (emisoraTransmitiendo) {
            JOptionPane.showMessageDialog(app, "La emisora está transmitiendo. Espera a que termine y vuelve a pulsar ACOPLAR.", "Acoplar", JOptionPane.WARNING_MESSAGE);
            return;
        }
        // 2.05: en dos pasos (como pidió Javier con la TS-870, que solo acopla si el acoplador ya está encendido):
        // 1) baja a 10 W y enciende el acoplador; 2) pregunta y, al aceptar, acopla.
        acoplando = true;
        String textoBoton = b.getText();
        b.setEnabled(false);
        b.setText("ACOPLANDO…");
        boolean icom = tipo.equals("ICOM");
        Thread t = new Thread(() -> {
            String aviso = null;
            boolean bien = false;
            try {
                registroCat("ACOPLAR: empieza (" + modelo + ")");
                // 1) Potencia de ahora
                int antes;
                int nivelIcom10 = Math.round(POTENCIA_ACOPLAR * 255f / vatiosMaxIcom(modelo));
                JSlider sp = slPotencia;
                if (icom) antes = sp != null && sp.getClientProperty("usadoMs") != null ? sp.getValue() : -1;   // nivel 0-255
                else antes = leerPotencia();
                registroCat("ACOPLAR: potencia de antes = " + (antes < 0 ? "no se sabe" : antes + (icom ? " (nivel)" : " W")));
                // 2) Bajar a 10 W y comprobarlo (si no se puede comprobar, no se acopla)
                boolean hayQueBajar = icom ? (antes < 0 || antes > nivelIcom10) : (antes < 0 || antes > POTENCIA_ACOPLAR);
                if (hayQueBajar) {
                    if (icom) {
                        int[] n = bcdNivel(nivelIcom10);
                        ordenIcomAcoplar("Potencia " + POTENCIA_ACOPLAR + " W (acoplar)", modelo, 0x14, 0x0A, n[0], n[1]);
                        Thread.sleep(600);
                    } else {
                        ordenTextoAcoplar("Potencia " + POTENCIA_ACOPLAR + " W (acoplar)", String.format("PC%03d;", POTENCIA_ACOPLAR));
                        Thread.sleep(400);
                        int ahora = leerPotencia();
                        if (ahora < 0 || ahora > POTENCIA_ACOPLAR) {
                            aviso = "No he podido comprobar que la potencia ha bajado a " + POTENCIA_ACOPLAR + " W"
                                    + (ahora > 0 ? " (la emisora dice " + ahora + " W)" : "") + ".\n\nPor seguridad NO he mandado acoplar.";
                            registroCat("ACOPLAR: cancelado, la potencia no baja (" + ahora + ")");
                            return;
                        }
                    }
                }
                // 3) Encender el acoplador (algunas emisoras, como la TS-870, no acoplan si está apagado)
                Boolean encendidoAntes = null;
                if (!icom) {
                    long desdeAc = System.currentTimeMillis();
                    for (int i = 0; i < 2 && ultimoAcMs <= desdeAc; i++) {
                        consultaExtra = "AC;";
                        for (int k = 0; k < 10 && ultimoAcMs <= desdeAc; k++) Thread.sleep(100);
                    }
                    if (ultimoAcMs > desdeAc) {
                        String d = ultimoAc.replace(' ', '0');
                        if (d.length() >= 3) encendidoAntes = tipo.equals("YAESU") ? d.charAt(2) != '0' : d.charAt(1) == '1';
                    }
                }
                String ordenOn = switch (tipo) { case "KENWOOD570" -> "AC 10;"; case "KENWOOD" -> "AC110;"; default -> "AC001;"; };
                String ordenOff = switch (tipo) { case "KENWOOD570" -> "AC 00;"; case "KENWOOD" -> "AC000;"; default -> "AC000;"; };
                if (icom) ordenIcomAcoplar("Acoplador en línea", modelo, 0x1C, 0x01, 0x01);
                else if (!Boolean.TRUE.equals(encendidoAntes)) ordenTextoAcoplar("Acoplador en línea", ordenOn);
                Thread.sleep(500);
                registroCat("ACOPLAR: potencia a " + POTENCIA_ACOPLAR + " W y acoplador encendido; se pregunta al usuario");
                // 4) Preguntar: al aceptar, se acopla
                int[] respuesta = {JOptionPane.CANCEL_OPTION};
                SwingUtilities.invokeAndWait(() -> respuesta[0] = JOptionPane.showConfirmDialog(app,
                        "<html><div style='width:340px'>Potencia bajada a <b>" + POTENCIA_ACOPLAR + " W</b> y acoplador encendido.<br><br>"
                                + "Al pulsar <b>Aceptar</b> la emisora <b>transmitirá unos segundos</b> para acoplar. Mira que la frecuencia esté libre.<br><br>"
                                + "Si acopla bien, vuelvo a poner la potencia que tenías.</div></html>",
                        "Acoplar", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE));
                if (respuesta[0] != JOptionPane.OK_OPTION) {
                    // Cancelado: todo como estaba (potencia y acoplador)
                    if (!icom && Boolean.FALSE.equals(encendidoAntes)) ordenTextoAcoplar("Acoplador como estaba", ordenOff);
                    if (hayQueBajar && antes > 0) {
                        if (icom) { int[] n = bcdNivel(antes); ordenIcomAcoplar("Potencia otra vez", modelo, 0x14, 0x0A, n[0], n[1]); }
                        else ordenTextoAcoplar("Potencia otra vez a " + antes + " W", String.format("PC%03d;", antes));
                    } else if (hayQueBajar) aviso = "Cancelado. La potencia se queda en " + POTENCIA_ACOPLAR + " W porque no sé cuál tenías antes.";
                    registroCat("ACOPLAR: cancelado por el usuario");
                    return;
                }
                // 5) Acoplar
                long t0 = System.currentTimeMillis();
                switch (tipo) {
                    case "ICOM" -> ordenIcomAcoplar("Acoplar", modelo, 0x1C, 0x01, 0x02);
                    case "KENWOOD570" -> ordenTextoAcoplar("Acoplar", "AC 11;");
                    case "KENWOOD" -> ordenTextoAcoplar("Acoplar", "AC111;");
                    default -> ordenTextoAcoplar("Acoplar", modelo.contains("FT-710") ? "AC003;" : "AC002;");
                }
                // 6) Esperar a que termine: la emisora transmite mientras acopla
                Thread.sleep(1000);
                boolean vistoTx = false, vistoAc = false, termina = false;
                long rxDesde = -1;
                while (System.currentTimeMillis() - t0 < 30_000) {
                    long ahora = System.currentTimeMillis();
                    boolean tx = emisoraTransmitiendo;
                    if (tx) { vistoTx = true; rxDesde = -1; }
                    else if (rxDesde < 0) rxDesde = ahora;
                    if (!icom && !tx) consultaExtra = "AC;";
                    boolean sintoniza = !icom && acSintonizando(tipo, t0);
                    if (sintoniza) vistoAc = true;
                    boolean quieto = !tx && !sintoniza && rxDesde > 0 && ahora - rxDesde >= 1500;
                    // Si la emisora no avisa de que transmite, se espera más (que no se suba la potencia a mitad)
                    if (quieto && (vistoTx || vistoAc) && ahora - t0 >= 3000) { termina = true; break; }
                    if (quieto && ahora - t0 >= 15_000) { termina = true; break; }
                    Thread.sleep(300);
                }
                registroCat("ACOPLAR: " + (termina ? "terminado" : "sigue al cabo de 30 s") + " (transmitiendo visto=" + vistoTx + ", acoplador visto=" + vistoAc + ")");
                if (!termina) {
                    aviso = "La emisora sigue transmitiendo o acoplando al cabo de 30 segundos.\n\n"
                            + "La potencia se queda en " + POTENCIA_ACOPLAR + " W. Mira la emisora.";
                    return;
                }
                // 7) ¿Ha acoplado? Se pregunta el acoplador: si no está en línea, la emisora no lo ha conseguido.
                //    La potencia solo vuelve si la emisora dice que el acoplador está en línea (Icom: no se puede saber).
                Boolean acoplado = null;
                if (!icom) {
                    long desde = System.currentTimeMillis();
                    for (int i = 0; i < 3 && acoplado == null; i++) {
                        consultaExtra = "AC;";
                        for (int k = 0; k < 10 && ultimoAcMs <= desde; k++) Thread.sleep(100);
                        if (ultimoAcMs > desde) {
                            String d = ultimoAc.replace(' ', '0');
                            if (d.length() >= 3) acoplado = tipo.equals("YAESU") ? d.charAt(2) == '1' : d.charAt(1) == '1';
                        }
                    }
                }
                registroCat("ACOPLAR: acoplador en línea después = " + (acoplado == null ? "no se sabe" : acoplado));
                if (acoplado == null || !acoplado) {
                    aviso = (acoplado == null
                            ? (icom ? "La emisora ha terminado de acoplar, pero una Icom no dice por el cable si lo ha conseguido."
                                    : "La emisora ha terminado, pero no me ha dicho si ha conseguido acoplar.")
                            : "La emisora NO ha conseguido acoplar (el acoplador se ha quedado fuera de línea).\nRevisa la antena o prueba en otra frecuencia.")
                            + "\n\nPor seguridad la potencia se queda en " + POTENCIA_ACOPLAR + " W. Mira la ROE en la emisora y súbela tú.";
                    bien = acoplado == null;
                    return;
                }
                // 8) Volver a la potencia de antes
                if (hayQueBajar && antes > 0) {
                    if (icom) {
                        int[] n = bcdNivel(antes);
                        ordenIcomAcoplar("Potencia otra vez", modelo, 0x14, 0x0A, n[0], n[1]);
                    } else ordenTextoAcoplar("Potencia otra vez a " + antes + " W", String.format("PC%03d;", antes));
                    registroCat("ACOPLAR: potencia devuelta");
                } else if (hayQueBajar) {
                    aviso = "Acoplado. La potencia se queda en " + POTENCIA_ACOPLAR + " W porque no sé cuál tenías antes:\nsúbela con el mando PWR o en la emisora.";
                }
                bien = true;
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            } catch (Exception ex) {
                aviso = "No se ha podido acoplar: " + ex.getMessage();
                registroCat("ACOPLAR: error " + ex);
            } finally {
                acoplando = false;
                final String fa = aviso;
                final boolean fb = bien;
                SwingUtilities.invokeLater(() -> {
                    b.setEnabled(app.catConectado);
                    b.setText(fb && fa == null ? "✓ ACOPLADO" : textoBoton);
                    if (fb && fa == null) {
                        javax.swing.Timer vuelta = new javax.swing.Timer(3000, ev -> b.setText(textoBoton));
                        vuelta.setRepeats(false);
                        vuelta.start();
                    }
                    if (fa != null) JOptionPane.showMessageDialog(app, fa, "Acoplar", fb ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
                });
            }
        }, "Acoplar");
        t.setDaemon(true);
        t.start();
    }

    /** Botón que no se puede usar con esta emisora (se ve en gris y explica por qué). */
    private JButton botonNoDisponible(String texto, String motivo) {
        JButton b = botonCtrl(texto);
        b.setFont(new Font("Arial", Font.BOLD, 11));
        b.setMargin(new Insets(5, 1, 5, 1));
        b.setEnabled(false);
        b.setToolTipText(motivo);
        return b;
    }

    /** Contenido de la pestaña EMISORA (como la propuesta). */
    private JPanel crearPanelEmisora() {
        EmisoraConfig activaPanel = emisoraActiva();
        mandoDelFiltro.clear();   // 2.47
        slLo = slHi = null;
        slPotencia = null;
        slPotencias891 = null;   // 2.33
        lblPwr991 = null;
        grupoPwr991 = "";
        slAnchoYaesu = null;
        panelEs570 = activaPanel != null && activaPanel.es570();
        panelEs891 = activaPanel != null && activaPanel.es891();
        // 2.48: la FTX-1 (EN PRUEBAS) tiene su propia pestaña, con sus dos receptores (crearPanelFtx1); las órdenes, según Hamlib
        panelYaesuGen = activaPanel != null && !panelEs891 && esYaesuNuevo(activaPanel.modelo);
        panelFtx1 = activaPanel != null && activaPanel.modelo.contains("FTX-1");
        panelModelo = activaPanel == null ? "" : activaPanel.modelo;
        vozPropia = false;
        panelKenwoodNuevo = esKenwoodNuevo(panelModelo);
        if (YaesuTodoModo.vale(activaPanel)) return todoModo.crear(activaPanel);   // 2.49
        if (activaPanel != null && !activaPanel.conMandos()) {
            // Emisoras cuyo CAT no tiene órdenes para volumen, filtros... (FT-857 u otras): solo un aviso
            JPanel aviso = new JPanel(new BorderLayout());
            aviso.setBackground(new Color(15, 24, 38));
            aviso.setBorder(BorderFactory.createLineBorder(app.TEMA_LINEA));
            JLabel txt = new JLabel("<html><div style='text-align:center;width:330px'>" + activaPanel.modelo + "<br><br>"
                    + "El CAT de esta emisora solo permite controlar desde el ordenador<br>"
                    + "la frecuencia, el modo, el VFO, el SPLIT y el RIT.<br><br>"
                    + "Volumen, potencia, filtros y demás se manejan en la propia emisora."
                    + (RigDirecto.todoModo(activaPanel.modelo) ? "<br><br>Con la conexión directa (sin OmniRig) tendrás además la señal,<br>los repetidores y los subtonos." : "") + "</div></html>");
            txt.setFont(new Font("Arial", Font.BOLD, 13));
            txt.setForeground(app.TEMA_TEXTO);
            txt.setHorizontalAlignment(SwingConstants.CENTER);
            aviso.add(txt, BorderLayout.CENTER);
            return aviso;
        }
        if (esIcom(panelModelo)) return crearPanelIcom(panelModelo);
        if (panelYaesuGen && yaesuCompleta(panelModelo)) return crearPanelYaesuCompleto(panelModelo);   // 2.47
        if (panelFtx1) return crearPanelFtx1();   // 2.48
        if (panelYaesuGen) return crearPanelYaesu(panelModelo);
        final boolean es570 = panelEs570, es891 = panelEs891, kn = panelKenwoodNuevo;
        final String corto = panelModelo.isEmpty() ? "emisora" : modeloCorto(panelModelo);
        final String noTiene = "La " + corto + " no tiene esta función (o no se puede manejar desde el ordenador)";
        // Yaesu: la FT-891 tiene la RF de 0 a 30; las demás, de 0 a 255. La FTDX101MP llega a 200 W.
        final int rgMax = panelModelo.contains("891") ? 30 : 255;
        final int pwrMax = panelModelo.contains("101MP") ? 200 : 100;
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBackground(new Color(15, 24, 38));
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(app.TEMA_LINEA),
                LibroGuardiaUI.PANTALLA_PEQUENA || es891 ? BorderFactory.createEmptyBorder(3, 8, 2, 8) : BorderFactory.createEmptyBorder(6, 8, 6, 8)));

        // Medidor S
        JPanel escala = new JPanel(new BorderLayout());
        escala.setOpaque(false);
        JLabel txtEscala = new JLabel(ESCALA_S);
        txtEscalaMedidor = txtEscala;
        txtEscala.setFont(new Font("Arial", Font.BOLD, 11));
        txtEscala.setForeground(new Color(143, 166, 200));
        lblMedidorS = new JLabel("—");
        lblMedidorS.setFont(new Font("Arial", Font.BOLD, 10));
        lblMedidorS.setForeground(new Color(200, 220, 255));
        lblMedidorS.setToolTipText("Señal recibida (pendiente de leerla de la emisora)");
        escala.add(txtEscala, BorderLayout.WEST);
        escala.add(lblMedidorS, BorderLayout.EAST);
        medidorS = new MedidorS(16);
        medidorS.setMaximumSize(new Dimension(Integer.MAX_VALUE, 16));
        medidorS.setToolTipText("En recepción: señal (S). Al transmitir: potencia de salida");
        medidorRoe = new MedidorS(10);
        lblRoe = new JLabel("—");
        JPanel filaRoe = new JPanel(new BorderLayout(6, 0));
        filaRoe.setOpaque(false);
        JLabel nRoe = new JLabel("ROE");
        nRoe.setFont(new Font("Arial", Font.BOLD, 10));
        nRoe.setForeground(new Color(143, 166, 200));
        nRoe.setPreferredSize(new Dimension(30, 12));
        lblRoe.setFont(new Font("Arial", Font.BOLD, 10));
        lblRoe.setForeground(new Color(200, 220, 255));
        lblRoe.setHorizontalAlignment(SwingConstants.RIGHT);
        lblRoe.setPreferredSize(new Dimension(48, 12));
        filaRoe.add(nRoe, BorderLayout.WEST);
        filaRoe.add(medidorRoe, BorderLayout.CENTER);
        filaRoe.add(lblRoe, BorderLayout.EAST);
        String ayudaRoe = "ROE al transmitir. La emisora solo la da cuando su METER está en SWR; "
                + "si está en COMP o ALC, aquí sale entre paréntesis y esos valores se ven en la emisora.";
        filaRoe.setToolTipText(ayudaRoe);
        medidorRoe.setToolTipText(ayudaRoe);


        // Mandos (dos columnas, como la propuesta)
        final boolean ts870 = !es891 && !kn && !es570 && panelModelo.contains("TS-870");
        JPanel mandos = new JPanel(new GridLayout(es891 ? 8 : ts870 ? 6 : 4, 2, HUECO_COL, es891 ? 0 : 3));   // FT-891: justo, para que quepa todo sin barra
        @SuppressWarnings("unchecked") java.util.function.Consumer<String>[] lectorBarraAgc = new java.util.function.Consumer[1];   // TS-870: barra AGC
        mandos.setOpaque(false);
        if (es891) {
            // Yaesu FT-891 (manual CAT de Yaesu)
            mandos.add(mandoEmisora("AF", "Volumen", 0, 255, v -> Math.round(v * 100f / 255) + "", v -> String.format("AG0%03d;", v)));
            JPanel[] pot = mandosPotencia891();   // 2.33: SSB, AM y DATA/CW/FM, cada una con su potencia
            mandos.add(pot[0]);
            mandos.add(pot[1]);
            mandos.add(pot[2]);
            mandos.add(mandoEmisora("RF", "Ganancia de RF", 0, rgMax, v -> Math.round(v * 100f / rgMax) + "", v -> String.format("RG0%03d;", v)));
            mandos.add(mandoEmisora("MIC", "Ganancia del micrófono", 0, 100, v -> v + "", v -> String.format("MG%03d;", v)));
            mandos.add(mandoEmisora("SQL", "Squelch", 0, 100, v -> v + "", v -> String.format("SQ0%03d;", v)));
            mandos.add(mandoEmisora("PROC", "Nivel del procesador de voz", 0, 100, v -> v + "", v -> String.format("PL%03d;", v)));
            mandos.add(mandoEmisora("NB", "Nivel del supresor de ruido", 0, 10, v -> v + "", v -> String.format("NL0%03d;", v)));
            mandos.add(mandoEmisora("N.R.", "Nivel de la reducción de ruido DSP", 1, 15, v -> v + "", v -> String.format("RL0%02d;", v), 2));
            mandos.add(mandoEmisora("MON", "Volumen del monitor", 0, 100, v -> v + "", v -> String.format("ML1%03d;", v)));
            mandos.add(mandoEmisora("VOX", "Sensibilidad del VOX", 0, 100, v -> v + "", v -> String.format("VG%03d;", v)));
            mandos.add(mandoEmisora("V.DLY", "Retardo del VOX", 30, 3000, v -> v + " ms", v -> String.format("VD%04d;", v), 4));
            mandos.add(mandoEmisora("BK.D", "Retardo de la semi break-in (CW)", 30, 3000, v -> v + " ms", v -> String.format("SD%04d;", v), 4));
            mandos.add(mandoEmisora("KEY", "Velocidad del manipulador (CW)", 4, 60, v -> v + " wpm", v -> String.format("KS%03d;", v)));
            mandos.add(mandoEmisora("PITCH", "Tono de CW", 0, 75, v -> (300 + v * 10) + " Hz", v -> String.format("KP%02d;", v), 2));
        } else {
        mandos.add(mandoEmisora("AF", "Volumen", 0, 255, v -> Math.round(v * 100f / 255) + "", v -> String.format(kn ? "AG0%03d;" : "AG%03d;", v)));
        if (es570) mandos.add(mandoEmisora("PWR", "Potencia de salida (la " + corto + " baja hasta 5 W)", 5, 100, v -> v + " W", v -> String.format("PC%03d;", v)));
        else mandos.add(mandoEmisora("PWR", "Potencia de salida (la " + corto + ")", esElecraft(panelModelo) ? 0 : 10, 100, v -> v + " W", v -> String.format("PC%03d;", v)));
        mandos.add(mandoEmisora("RF", "Ganancia de RF", 0, 255, v -> Math.round(v * 100f / 255) + "", v -> String.format("RG%03d;", v)));
        if (ts870) mandos.add(mandoEmisora("MIC", "Ganancia del micrófono", 0, 255, v -> Math.round(v * 100f / 255) + "", v -> String.format("MG%03d;", v)));   // TS-870: 000-255
        else mandos.add(mandoEmisora("MIC", "Ganancia del micrófono", 0, 100, v -> v + "", v -> String.format("MG%03d;", v)));
        mandos.add(mandoEmisora("SQL", "Squelch", 0, 255, v -> Math.round(v * 100f / 255) + "", v -> String.format(kn ? "SQ0%03d;" : "SQ%03d;", v)));
        if (kn) {   // TS-590 / TS-2000 / TS-480 sí tienen procesador y nivel del NB
            mandos.add(mandoEmisora("PROC", "Nivel del procesador de voz", 0, 100, v -> v + "", v -> String.format("PL%03d%03d;", v, v)));
            mandos.add(mandoEmisora("NB", "Nivel del supresor de ruido", 1, 10, v -> v + "", v -> String.format("NL%03d;", v)));
        } else if (es570) {
            mandos.add(mandoNoDisponible("PROC", noTiene));
            mandos.add(mandoNoDisponible("NB", noTiene));
        } else if (ts870) {   // TS-870: el procesador tiene dos niveles (PL entrada y salida, 000-255 cada uno): dos barras
            // NB desde 0: la TS-870 contesta NL000 y la barra, si empezaba en 1, enseñaba 1
            mandos.add(mandoEmisora("NB", "Nivel del supresor de ruido", 0, 255, v -> Math.round(v * 100f / 255) + "", v -> String.format("NL%03d;", v)));   // TS-870: 000-255
            for (JPanel m : mandosProcTs870()) mandos.add(m);
        } else {
            mandos.add(mandoEmisora("PROC", "Nivel del procesador de voz", 0, 100, v -> v + "", v -> String.format("PL%03d%03d;", v, v)));
            mandos.add(mandoEmisora("NB", "Nivel del supresor de ruido", 1, 10, v -> v + "", v -> String.format("NL%03d;", v)));
        }
        // TS-870: sin barra KEY. Su orden KS solo es la velocidad del CW que manda el ordenador; el mando KEY SPEED
        // de la emisora no se puede leer ni cambiar por el cable (Javier, 12-dic: «quita el key»)
        if (!ts870) mandos.add(mandoEmisora("KEY", "Velocidad del manipulador (CW)", 10, 60, v -> v + " wpm", v -> String.format("KS%03d;", v)));
        // TS-870: barra AGC (0-255) con el número del mando AGC de la radio (orden GT). En AGC automático o
        // apagado la radio contesta 000 (las dos cosas igual). Su lector se junta luego con el del botón AGC.
        if (ts870) {
            mandos.add(mandoEmisora("AGC", "Constante de tiempo del AGC (mando AGC de la emisora, en AGC manual). "
                    + "0 = AGC automático o apagado", 0, 255, v -> v + "", v -> String.format("GT%03d;", v)));
            lectorBarraAgc[0] = lectoresEmisora.get("GT");
            // MON: nivel del monitor de transmisión (orden ML, 000-255 como los demás niveles de la TS-870)
            mandos.add(mandoEmisora("MON", "Nivel del monitor de transmisión (mando MONITOR de la emisora)", 0, 255,
                    v -> Math.round(v * 100f / 255) + "", v -> String.format("ML%03d;", v)));
            // DELAY: retardo del VOX (orden VD) en milisegundos, de 0150 (mando a 0) a 2700 (mando a 10), cuatro cifras
            // (registro de Javier 12-dic girando el mando DELAY de su TS-870)
            mandos.add(mandoEmisora("DELAY", "Retardo del VOX (mando DELAY de la emisora)", 150, 2700, v -> v + " ms",
                    v -> String.format("VD%04d;", v), 4));
            // 2.62: el mismo mando DELAY lleva también el retardo de CW con SEMI (orden SD, de 50 en 50 ms)
            mandos.add(mandoEmisora("D.CW", "Lo que tarda en volver a recibir en CW, con SEMI (mando DELAY de la emisora)", 50, 800, v -> v + " ms",
                    v -> String.format("SD%04d;", Math.round(v / 50f) * 50), 4));
        }
        }

        // Filtro DSP
        lblLoNombre = new JLabel("LO");
        lblHiNombre = new JLabel("HI");
        lblLoValor = new JLabel("—");
        lblHiValor = new JLabel("—");
        slLo = deslizadorFiltro(true, lblLoValor);
        slHi = deslizadorFiltro(false, lblHiValor);
        slLo.setToolTipText("SSB/AM: corte de graves.  CW: ancho del filtro.");
        slHi.setToolTipText("SSB/AM: corte de agudos.  CW: desplazamiento (tono).");
        JPanel filtro = new JPanel(new GridLayout(0, COL_FILTRO, HUECO_COL, es891 ? 0 : 1));
        filtro.setOpaque(false);
        filtro.add(filaMando(lblLoNombre, slLo, lblLoValor));
        filtro.add(filaMando(lblHiNombre, slHi, lblHiValor));
        conDibujoDelFiltro(slLo);   // 2.47
        conDibujoDelFiltro(slHi);
        if (es891) {
            filtro.add(mandoEmisora("CONT.", "Frecuencia del CONTOUR", 10, 3200, v -> hzTexto(v), v -> String.format("CO01%04d;", v), 4));
            filtro.add(mandoEmisora("NOTCH", "Frecuencia del filtro NOTCH manual", 1, 320, v -> hzTexto(v * 10), v -> String.format("BP01%03d;", v)));
            filtro.add(mandoEmisora("APF", "Filtro de pico de audio (CW): desplazamiento", 0, 50, v -> textoShift((v - 25) * 10), v -> String.format("CO03%04d;", v), 4));
        }

        // Funciones (2 filas de 7)
        JPanel funciones = new JPanel(new GridLayout(0, columnasFunciones(), 3, 4));   // 2.47: en pantallas pequeñas, cinco por fila (se leen enteros)
        funciones.setOpaque(false);
        JPanel funciones870 = null;
        if (es891) {
            // Yaesu FT-891. TUNER solo enciende o apaga el acoplador externo: NUNCA arranca la sintonía (AC002), que transmite
            funciones.add(botonCiclo(new String[]{"AGC OFF", "AGC F", "AGC M", "AGC S", "AGC AUTO"},
                    new String[]{"GT00;", "GT01;", "GT02;", "GT03;", "GT04;"}, "AGC: OFF → rápido (F) → medio (M) → lento (S) → automático"));
            funciones.add(botonFuncion("ATT", "RA01;", "RA00;", "Atenuador ON/OFF"));
            funciones.add(botonFuncion("AMP", "PA01;", "PA00;", "Preamplificador: ON = AMP, OFF = IPO (sin preamplificador)"));
            funciones.add(botonFuncion("NB", "NB01;", "NB00;", "Supresor de ruido (Noise Blanker)"));
            funciones.add(botonFuncion("N.R.", "NR01;", "NR00;", "Reducción de ruido DSP (el nivel se ajusta arriba)"));
            funciones.add(botonFuncion("DNF", "BC01;", "BC00;", "DNF: filtro de muesca automático, quita pitidos y portadoras"));
            funciones.add(botonFuncion("NAR", "NA01;", "NA00;", "NARROW: filtro estrecho"));
            funciones.add(botonFuncion("NOTCH", "BP00001;", "BP00000;", "Filtro NOTCH manual (la frecuencia se ajusta arriba)"));
            funciones.add(botonFuncion("CONT.", "CO000001;", "CO000000;", "CONTOUR: realza o atenúa una parte del audio (frecuencia arriba)"));
            funciones.add(botonFuncion("APF", "CO020001;", "CO020000;", "APF: filtro de pico de audio para CW"));
            funciones.add(botonFuncion("PROC", "PR01;", "PR00;", "Procesador de voz"));
            funciones.add(botonFuncion("MIC EQ", "PR11;", "PR10;", "Ecualizador paramétrico del micrófono ON/OFF"));
            funciones.add(botonFuncion("VOX", "VX1;", "VX0;", "VOX"));
            funciones.add(botonFuncion("MON", "ML0001;", "ML0000;", "Monitor: escuchar por el altavoz lo que transmites"));
            funciones.add(botonFuncion("BK-IN", "BI1;", "BI0;", "Break-in de CW"));
            funciones.add(botonFuncion("KEYER", "KR1;", "KR0;", "Manipulador electrónico interno"));
            funciones.add(botonFuncion("LOCK", "LK1;", "LK0;", "Bloqueo del dial"));
            funciones.add(botonFuncion("FAST", "FS1;", "FS0;", "Paso rápido del dial"));
            funciones.add(botonFuncion("TUNER", "AC001;", "AC000;",
                    "Acoplador de antena externo (por ejemplo FC-50) ON/OFF.\n"
                            + "Para sintonizar (que transmite) usa la tecla TUNE de la emisora."));
            funciones.add(crearBotonMeter());
        } else {
        // TS-870: GT va de 000 a 255. De 000 a 005 el AGC está apagado; cuanto más alto, más lento
        if (panelModelo.contains("TS-590")) funciones.add(botonCiclo(new String[]{"AGC OFF", "AGC F", "AGC M", "AGC S"},
                new String[]{"GT00;", "GT05;", "GT10;", "GT20;"}, "AGC: OFF → rápido (F) → medio (M) → lento (S)"));
        else if (kn) funciones.add(botonCiclo(new String[]{"AGC OFF", "AGC F", "AGC M", "AGC S"},
                new String[]{"GT000;", "GT005;", "GT010;", "GT020;"}, "AGC: OFF → rápido (F) → medio (M) → lento (S)"));
        else if (esElecraft(panelModelo)) funciones.add(botonCiclo(new String[]{"AGC F", "AGC S"},
                new String[]{"GT002;", "GT004;"}, "AGC: rápido (F) → lento (S)"));
        else if (ts870) {
            // TS-870: con 000 no se sabe si está en automático o apagado («A/OFF»). La barra AGC y el botón leen
            // la misma respuesta (GT): se le pasa a los dos.
            funciones.add(botonCiclo(new String[]{"AGC A/OFF", "AGC F", "AGC M", "AGC S"},
                    new String[]{"GT000;", "GT084;", "GT168;", "GT252;"}, "AGC: automático o apagado (A/OFF) → rápido (F) → medio (M) → lento (S)"));
            java.util.function.Consumer<String> lectorBoton = lectoresEmisora.get("GT"), lectorBarra = lectorBarraAgc[0];
            if (lectorBoton != null && lectorBarra != null) lectoresEmisora.put("GT", carga -> { lectorBarra.accept(carga); lectorBoton.accept(carga); });
        }
        else funciones.add(botonCiclo(new String[]{"AGC OFF", "AGC F", "AGC M", "AGC S"},
                new String[]{"GT000;", "GT084;", "GT168;", "GT252;"}, "AGC: OFF → rápido (F) → medio (M) → lento (S)"));
        if (es570) {
            funciones.add(botonFuncion("ATT", "RA01;", "RA00;", "Atenuador ON/OFF"));
            funciones.add(botonFuncion("PRE", "PA1;", "PA0;", "Preamplificador ON/OFF"));
        } else {
            funciones.add(botonCiclo(new String[]{"ATT", "ATT 6", "ATT 12", "ATT 18"},
                    new String[]{"RA00;", "RA01;", "RA02;", "RA03;"}, "Atenuador: OFF → 6 → 12 → 18 dB"));
            funciones.add(botonFuncion("AIP", "MX1;", "MX0;",
                    "AIP: baja la ganancia del receptor para que las señales muy fuertes no lo saturen"));
        }
        funciones.add(botonFuncion("NB", "NB1;", "NB0;", "Supresor de ruido (Noise Blanker)"));
        funciones.add(botonCiclo(new String[]{"N.R.", "N.R.1", "N.R.2"},
                new String[]{"NR0;", "NR1;", "NR2;"}, "Reducción de ruido DSP: OFF → 1 → 2"));
        if (es570 && !kn) funciones.add(botonNoDisponible("A.NOTCH", noTiene));
        else funciones.add(botonFuncion("A.NOTCH", "NT1;", "NT0;", "Auto Notch: quita portadoras fijas"));
        funciones.add(botonFuncion("BEAT C.", "BC1;", "BC0;", "Beat Cancel: quita pitidos"));
        if (es570) funciones.add(botonNoDisponible("TX EQ", noTiene));
        else funciones.add(botonFuncion("TX EQ", "EQ1;", "EQ0;",
                "Ecualizador de transmisión ON/OFF (la curva H, C o B se elige en el menú 31 de la emisora)"));
        funciones.add(botonFuncion("PROC", "PR1;", "PR0;", "Procesador de voz"));
        funciones.add(botonFuncion("VOX", "VX1;", "VX0;", "VOX"));
        if (es570) funciones.add(botonNoDisponible("MON", noTiene));
        else funciones.add(botonFuncion("MON", "MN1;", "MN0;", "Monitor: escuchar por el altavoz lo que transmites"));
        if (panelModelo.contains("TS-590")) funciones.add(botonCiclo(new String[]{"ANT", "ANT 1", "ANT 2"},
                new String[]{"AN199;", "AN199;", "AN299;"}, "Antena 1 / Antena 2"));
        else funciones.add(botonCiclo(new String[]{"ANT", "ANT 1", "ANT 2"},
                new String[]{"AN1;", "AN1;", "AN2;"}, "Antena 1 / Antena 2"));
        // TUNER: solo mete o quita el acoplador (IN-LINE / THRU). NO arranca la sintonía, porque eso hace transmitir.
        funciones.add(botonFuncion("TUNER", es570 && !kn ? "AC 10;" : "AC110;", es570 && !kn ? "AC 00;" : "AC000;",
                "Acoplador de antena interno: ON = en línea (usa la sintonía guardada), OFF = puenteado.\n"
                        + "Para sintonizar (que transmite) usa el botón AT TUNE de la emisora."));
        funciones.add(crearBotonMeter());
        if (ts870) {   // 2.14: el resto de teclas del frontal de la TS-870 que se pueden manejar por el cable
            funciones870 = new JPanel(new GridLayout(0, LibroGuardiaUI.PANTALLA_PEQUENA ? 3 : 6, 3, 4));   // 2.62: esta fila, de seis: caben FULL/SEMI y los saltos de 1 MHz
            funciones870.setOpaque(false);
            funciones870.add(botonFuncion("FINE", "FS1;", "FS0;", "FINE: paso fino del dial"));
            funciones870.add(botonFuncion("F.LOCK", "LK1;", "LK0;", "F.LOCK: bloquea el dial de la emisora"));
            funciones870.add(botonFuncion("SCAN", "SC1;", "SC0;", "SCAN: búsqueda (exploración) de la emisora"));
            funciones870.add(botonFullSemi());
            funciones870.add(botonMega(-1));
            funciones870.add(botonMega(1));
        }
        }
        // Con 7 botones por fila, letra un poco más pequeña para que quepan los nombres largos
        java.util.List<Component> todosLosBotones = new ArrayList<>(java.util.Arrays.asList(funciones.getComponents()));
        if (funciones870 != null) todosLosBotones.addAll(java.util.Arrays.asList(funciones870.getComponents()));
        for (Component c : todosLosBotones) {
            if (c instanceof AbstractButton ab) {
                ab.setFont(new Font("Arial", Font.BOLD, ab.getText() == null || ab.getText().length() <= 8 ? 10 : LibroGuardiaUI.PANTALLA_PEQUENA ? 8 : 9));   // «AGC A/OFF» también cabe
                ab.setMargin(es891 || LibroGuardiaUI.PANTALLA_PEQUENA ? margenFuncion() : new Insets(5, 0, 5, 0));
            }
        }
        if (es891) {
            lectoresEmisora.put("EX0511", carga -> listaRec891 = carga.trim());   // 2.47: ¿se ve en la emisora la lista REC SETTING?
            lectoresEmisora.put("ST", carga -> {
                if (tgSplit == null || recienUsado(tgSplit) || carga.isEmpty()) return;
                boolean on = carga.charAt(0) != '0';
                ponerDesdeEmisora(tgSplit, () -> tgSplit.setSelected(on));
            });
            lectoresEmisora.put("FA", this::respuestaFaFt891);
            lectoresEmisora.put("CF0", carga -> {
                if (tgRit == null || tgXit == null || carga.length() < 2 || recienUsado(tgRit) || recienUsado(tgXit)) return;
                boolean rit = carga.charAt(0) == '1', xit = carga.charAt(1) == '1';
                ponerDesdeEmisora(() -> { tgRit.setSelected(rit); tgXit.setSelected(xit); });
            });
        }
        if (!es891) lectoresEmisora.put("AC", carga -> {   // respuesta "ACxyz": y = 1 si el acoplador está en línea en TX
            JToggleButton t = botonFuncionPorTexto.get("TUNER");
            if (t == null || recienUsado(t) || carga.length() < 2) return;
            boolean enLinea = carga.charAt(1) == '1';
            ponerDesdeEmisora(t, () -> t.setSelected(enLinea));
        });

        // El S-meter y la ROE ya no se muestran (se quitaron para que los mandos vayan más ágiles)
        // La FT-891 tiene más mandos: sin los rótulos de sección para que quepa todo
        JComponent[] bloques = es891
                ? new JComponent[]{mandos, (JComponent) Box.createVerticalStrut(2), filtro, (JComponent) Box.createVerticalStrut(3), funciones,
                (JComponent) Box.createVerticalStrut(3), filaMensajes(),   // 2.47: mensajes de voz
                (JComponent) Box.createVerticalStrut(3), filaExtras(true, null)}   // 2.49
                : ts870 ? new JComponent[]{mandos,
                (JComponent) Box.createVerticalStrut(5), rotuloSeccion("FILTRO DSP"), (JComponent) Box.createVerticalStrut(2), filtro,
                (JComponent) Box.createVerticalStrut(5), rotuloSeccion("FUNCIONES"), (JComponent) Box.createVerticalStrut(2), funciones,
                (JComponent) Box.createVerticalStrut(4), funciones870, (JComponent) Box.createVerticalStrut(4), filaVoz870(),   // 2.62
                (JComponent) Box.createVerticalStrut(4), filaMenus870()}
                : new JComponent[]{mandos,
                (JComponent) Box.createVerticalStrut(5), rotuloSeccion("FILTRO DSP"), (JComponent) Box.createVerticalStrut(2), filtro,
                (JComponent) Box.createVerticalStrut(5), rotuloSeccion("FUNCIONES"), (JComponent) Box.createVerticalStrut(2), funciones};
        for (JComponent c : bloques) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            // Cada bloque con su altura justa (el espacio que sobre queda abajo)
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
            p.add(c);
        }
        if (!es891 && !ts870) anadirAcoplar(p, panelModelo);   // 2.62: en la TS-870 va con MENÚS… y MEMORIAS…
        p.add(Box.createVerticalGlue());
        cargarFiltrosSegunModo();
        for (JComponent c : controlesSoloCat) c.setEnabled(app.catConectado);
        return es891 || LibroGuardiaUI.PANTALLA_PEQUENA ? conBarra(p) : p;   // la FT-891 tiene muchos mandos; en pantallas pequeñas, todas
    }

    /** Pestaña con muchos mandos: si la ventana es baja, se puede desplazar hacia abajo. */
    static JPanel conBarra(JPanel p) {
        JPanel envoltura = new JPanel(new BorderLayout());
        envoltura.setOpaque(false);
        JPanel ajustable = new PanelAnchoVentana();
        ajustable.setLayout(new BorderLayout());
        ajustable.setOpaque(false);
        ajustable.add(p, BorderLayout.CENTER);
        JScrollPane sc = new JScrollPane(ajustable, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sc.setBorder(null);
        sc.setOpaque(false);
        sc.getViewport().setOpaque(false);
        sc.getVerticalScrollBar().setUnitIncrement(16);
        EstiloB26.barra(sc.getVerticalScrollBar());   // 2.47: fina y oscura, como en las ventanas
        envoltura.add(sc, BorderLayout.CENTER);
        return envoltura;
    }

    /**
     * Envuelve un panel para que, si la ventana es más estrecha que lo que necesita, aparezca una barra
     * para desplazarlo de lado en vez de aplastar o esconder sus controles. Si cabe, no se nota nada.
     */
    static class PanelDesplazableAncho extends JScrollPane {
        private final JComponent vista;

        PanelDesplazableAncho(JComponent contenido) {
            super(ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
            JPanel ajustable = new PanelAnchoMinimo();
            ajustable.setLayout(new BorderLayout());
            ajustable.setOpaque(false);
            ajustable.add(contenido, BorderLayout.CENTER);
            vista = ajustable;
            setViewportView(ajustable);
            setBorder(null);
            setOpaque(false);
            getViewport().setOpaque(false);
            getHorizontalScrollBar().setUnitIncrement(24);
            // Al cambiar el tamaño de la ventana se recalcula si hace falta la barra
            addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override public void componentResized(java.awt.event.ComponentEvent e) {
                    SwingUtilities.invokeLater(() -> { revalidate(); repaint(); });
                }
            });
        }

        @Override public Dimension getPreferredSize() {
            Dimension v = vista.getPreferredSize();
            int alto = v.height;
            if (getWidth() > 0 && getWidth() < v.width) alto += getHorizontalScrollBar().getPreferredSize().height;
            return new Dimension(v.width, alto);
        }

        @Override public Dimension getMinimumSize() {
            return new Dimension(100, getPreferredSize().height);
        }

        /** Ocupa todo el ancho si cabe; si no, se queda con su ancho y se desplaza. */
        private static class PanelAnchoMinimo extends JPanel implements Scrollable {
            @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
            @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 24; }
            @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.width; }
            @Override public boolean getScrollableTracksViewportWidth() {
                return getParent() != null && getParent().getWidth() >= getPreferredSize().width;
            }
            @Override public boolean getScrollableTracksViewportHeight() { return true; }
        }
    }

    /** Panel que ocupa siempre el ancho de la ventana (para desplazarse solo hacia abajo). */
    static class PanelAnchoVentana extends JPanel implements Scrollable {
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 16; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() {
            return getParent() != null && getParent().getHeight() > getPreferredSize().height;
        }
    }

    /** Zona derecha: pestañas MAPA y EMISORA. */
    JPanel crearZonaDerecha(JComponent mapa) {
        CardLayout cartas = new CardLayout();
        JPanel contenido = new JPanel(cartas);
        contenido.setOpaque(false);
        contenido.add(mapa, "MAPA");
        java.util.Set<JComponent> antesEmisora = new HashSet<>(controlesSoloCat);
        JPanel emisora = crearPanelEmisora();
        for (JComponent c : controlesSoloCat) if (!antesEmisora.contains(c)) controlesPanelEmisora.add(c);
        panelEmisoraActual = emisora;
        contenido.add(emisora, "EMISORA");
        // La pestaña EMISORA ocupa lo mismo que el mapa (no empuja al panel de la izquierda)
        Dimension tamMapa = mapa.getPreferredSize();
        emisora.setPreferredSize(new Dimension(tamMapa.width, 10));
        emisora.setMinimumSize(new Dimension(tamMapa.width, 10));
        contenido.setPreferredSize(tamMapa);
        JPanel canales = crearPanelCanales();
        canales.setPreferredSize(new Dimension(tamMapa.width, 10));
        contenido.add(canales, "CANALES");
        zonaCanales = canales;
        lblBuscando = new JLabel("", SwingConstants.CENTER);   // 2.48: mientras se mira si la emisora de esa pestaña contesta
        lblBuscando.setOpaque(true);
        lblBuscando.setBackground(new Color(15, 24, 38));
        lblBuscando.setForeground(app.TEMA_TEXTO);
        lblBuscando.setFont(new Font("Arial", Font.PLAIN, 14));
        lblBuscando.setBorder(BorderFactory.createLineBorder(app.TEMA_LINEA));
        contenido.add(lblBuscando, "BUSCANDO");
        cartasDerecha = cartas;
        contenidoDerecha = contenido;

        JToggleButton tMapa = new JToggleButton("MAPA");
        JToggleButton tCanales = new JToggleButton("CANALES CB");
        tabCanales = tCanales;
        tabMapa = tMapa;
        for (JToggleButton t : new JToggleButton[]{tMapa, tCanales}) estiloPestana(t);
        ButtonGroup grupo = new ButtonGroup();
        grupo.add(tMapa);
        grupo.add(tCanales);
        grupoPestanasDerecha = grupo;
        pestanasEmisoras = new JPanel();
        pestanasEmisoras.setLayout(new BoxLayout(pestanasEmisoras, BoxLayout.X_AXIS));
        pestanasEmisoras.setOpaque(false);
        tCanales.addActionListener(e -> verCanalesCB());
        tCanales.setVisible(false);   // solo aparece con la banda CB
        tMapa.setSelected(true);
        tMapa.addActionListener(e -> cartas.show(contenido, "MAPA"));
        lblModeloEmisora = new JLabel("");
        lblModeloEmisora.setFont(new Font("Arial", Font.BOLD, 12));
        lblModeloEmisora.setForeground(new Color(143, 166, 200));

        // Las pestañas de las emisoras se estrechan si no caben (no empujan al resto de la ventana)
        JPanel pestanas = new JPanel(new BorderLayout(3, 0));
        pestanas.setOpaque(false);
        pestanas.add(tMapa, BorderLayout.WEST);
        pestanas.add(pestanasEmisoras, BorderLayout.CENTER);
        pestanas.add(tabCanales, BorderLayout.EAST);
        rehacerPestanasEmisora();
        JPanel cabecera = new JPanel(new BorderLayout()) {
            @Override public Dimension getPreferredSize() {
                Dimension d = super.getPreferredSize();
                return new Dimension(Math.min(d.width, 200), d.height);
            }
        };
        cabecera.setOpaque(false);
        cabecera.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0));
        cabecera.add(pestanas, BorderLayout.CENTER);
        cabecera.add(lblModeloEmisora, BorderLayout.EAST);

        JPanel zona = new JPanel(new BorderLayout());
        zona.setOpaque(false);
        zona.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 0));
        zona.add(cabecera, BorderLayout.NORTH);
        zona.add(contenido, BorderLayout.CENTER);
        return zona;
    }

    /** Convierte lo escrito (7090 / 7090,5 / 7.090,000 / 7.09) a hercios. Devuelve -1 si no vale. */
    private static long textoAHercios(String texto) {
        String t = texto.trim().toLowerCase().replace("khz", "").replace("mhz", "").trim();
        if (t.contains(".") && t.contains(",")) t = t.replace(".", "").replace(',', '.');
        else t = t.replace(',', '.');
        try {
            double v = Double.parseDouble(t);
            long hz = v < 1000 ? Math.round(v * 1_000_000) : Math.round(v * 1000);   // MHz o kHz
            return (hz < 100_000 || hz > 470_000_000) ? -1 : hz;
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    JLabel lblActividadCab;
    private final Map<String, AbstractButton> botonesBanda = new LinkedHashMap<>();
    private final Map<String, AbstractButton> botonesModo = new LinkedHashMap<>();
    private final java.util.List<JComponent> controlesSoloCat = new ArrayList<>();
    // "Encendido": verde, como el botón "Conectar CAT" (un poco más vivo para que se lea bien sobre el fondo oscuro)
    static final Color VERDE_ENCENDIDO = new Color(20, 200, 20);

    /**
     * Aspecto de los botones de la emisora (bandas, modos, VFO y funciones): color del fondo de la aplicación
     * con relieve y texto blanco; lo que está encendido o elegido, con el fondo ámbar y el texto negro (2.46, Javier).
     */
    static class BotonEmisoraUI extends javax.swing.plaf.basic.BasicButtonUI {
        static final Color TEXTO = Color.WHITE, APAGADO = new Color(105, 120, 145);
        /** Para los botones que no se quedan pulsados pero están en uso (el canal de CB): con true, se ven elegidos. */
        static final String EN_USO = "b26.enUso";
        private static boolean elegido(AbstractButton b) {
            return b.isEnabled() && (b.getModel().isSelected() || VERDE_ENCENDIDO.equals(b.getForeground()) || Boolean.TRUE.equals(b.getClientProperty(EN_USO)));
        }
        @Override public void installDefaults(AbstractButton b) {
            super.installDefaults(b);
            b.setOpaque(false);
            b.setBorderPainted(false);
            b.setContentAreaFilled(false);
            b.setRolloverEnabled(true);
        }
        @Override public void paint(Graphics g0, JComponent c) {
            AbstractButton b = (AbstractButton) c;
            ButtonModel m = b.getModel();
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = c.getWidth(), h = c.getHeight();
            boolean hundido = (m.isArmed() && m.isPressed()) || m.isSelected(), ambar = elegido(b);
            if (ambar) hundido = m.isArmed() && m.isPressed();
            Color arriba = ambar ? hundido ? new Color(222, 158, 38) : m.isRollover() ? new Color(255, 214, 120) : new Color(255, 202, 90) : hundido ? new Color(20, 28, 42) : m.isRollover() && b.isEnabled() ? new Color(62, 80, 108) : new Color(50, 66, 92);
            Color abajo = ambar ? hundido ? new Color(240, 176, 52) : new Color(242, 172, 40) : hundido ? new Color(34, 46, 66) : new Color(26, 36, 52);
            g.setPaint(new GradientPaint(0, 0, arriba, 0, h, abajo));
            g.fillRoundRect(0, 0, w - 1, h - 1, 7, 7);
            // relieve: brillo arriba y sombra abajo (al revés si está pulsado)
            g.setColor(hundido ? new Color(0, 0, 0, 120) : new Color(255, 255, 255, 45));
            g.drawLine(3, 1, w - 4, 1);
            g.setColor(hundido ? new Color(255, 255, 255, 30) : new Color(0, 0, 0, 110));
            g.drawLine(3, h - 2, w - 4, h - 2);
            g.setColor(new Color(10, 15, 24));
            g.drawRoundRect(0, 0, w - 1, h - 1, 7, 7);
            g.dispose();
            super.paint(g0, c);
        }
        @Override protected void paintText(Graphics g, AbstractButton b, Rectangle r, String texto) {
            g.setColor(!b.isEnabled() ? APAGADO : elegido(b) ? Color.BLACK : TEXTO);
            g.setFont(b.getFont());
            FontMetrics fm = g.getFontMetrics();
            javax.swing.plaf.basic.BasicGraphicsUtils.drawStringUnderlineCharAt(b, (Graphics2D) g, texto, -1, r.x, r.y + fm.getAscent());
        }
        @Override protected void paintButtonPressed(Graphics g, AbstractButton b) { }
        @Override protected void paintFocus(Graphics g, AbstractButton b, Rectangle vr, Rectangle tr, Rectangle ir) { }
    }

    static JLabel rotuloLcd(String texto) {
        JLabel l = new JLabel(texto);
        l.setFont(new Font("Arial", Font.BOLD, 11));
        l.setForeground(new Color(143, 166, 200));
        return l;
    }

    static JLabel rotuloSeccion(String texto) {
        JLabel l = new JLabel(texto);
        l.setFont(new Font("Arial", Font.BOLD, 10));
        l.setForeground(new Color(111, 134, 171));
        return l;
    }

    /**
     * Campo de frecuencia tipo display de emisora: siempre se ven las 9 casillas ___.___.___
     * (MHz . kHz . Hz). Se pincha en la casilla que se quiera y se escribe la cifra, que sustituye a la
     * que hubiera; el cursor salta solo a la casilla siguiente.
     * Para el resto del programa se comporta como antes: getText() devuelve "7.100.000" (o "" si está vacío).
     */
    static class CampoFrecuencia extends JTextField {
        private static final String VACIO = "   .   .   ";
        private boolean escribiendoInterno = false;

        CampoFrecuencia() {
            super("", 12);
            ((javax.swing.text.AbstractDocument) getDocument()).setDocumentFilter(new javax.swing.text.DocumentFilter() {
                @Override public void insertString(FilterBypass fb, int o, String t, javax.swing.text.AttributeSet a)
                        throws javax.swing.text.BadLocationException { if (escribiendoInterno) fb.insertString(o, t, a); }
                @Override public void replace(FilterBypass fb, int o, int l, String t, javax.swing.text.AttributeSet a)
                        throws javax.swing.text.BadLocationException { if (escribiendoInterno) fb.replace(o, l, t, a); }
                @Override public void remove(FilterBypass fb, int o, int l)
                        throws javax.swing.text.BadLocationException { if (escribiendoInterno) fb.remove(o, l); }
            });
            setText("");
            // Cada cifra va a la casilla donde está el cursor
            addKeyListener(new KeyAdapter() {
                @Override public void keyTyped(KeyEvent e) {
                    char c = e.getKeyChar();
                    if (Character.isDigit(c)) escribirCifra(c);
                    if (c != '\n') e.consume();
                }
            });
            // Retroceso: borra la casilla anterior. Suprimir: borra la casilla del cursor.
            getActionMap().put(javax.swing.text.DefaultEditorKit.deletePrevCharAction, new AbstractAction() {
                @Override public void actionPerformed(java.awt.event.ActionEvent e) { borrarCasilla(true); }
            });
            getActionMap().put(javax.swing.text.DefaultEditorKit.deleteNextCharAction, new AbstractAction() {
                @Override public void actionPerformed(java.awt.event.ActionEvent e) { borrarCasilla(false); }
            });
            addFocusListener(new FocusAdapter() {
                @Override public void focusGained(FocusEvent e) { repaint(); }
                @Override public void focusLost(FocusEvent e) { repaint(); }
            });
            // Al mover el cursor se repinta todo el campo (si no, se quedan restos de la casilla anterior)
            addCaretListener(e -> repaint());
            getCaret().setBlinkRate(0);   // el cursor es la rayita de la casilla; no hace falta que parpadee
        }

        private static boolean esPunto(int pos) { return pos == 3 || pos == 7; }

        private String casillas() { return super.getText(); }

        private void ponerCasillas(String t) {
            // Se conserva la casilla donde está el cursor (si no, saltaría al final cada vez que
            // la emisora actualiza la frecuencia)
            int cursor = getCaretPosition();
            escribiendoInterno = true;
            try { super.setText(t); } finally { escribiendoInterno = false; }
            try { setCaretPosition(Math.min(cursor, getDocument().getLength())); } catch (Exception ignored) { }
        }

        private void escribirCifra(char cifra) {
            String t = casillas();
            int pos = getSelectionStart();
            if (esPunto(pos)) pos++;
            if (pos >= t.length()) return;
            ponerCasillas(t.substring(0, pos) + cifra + t.substring(pos + 1));
            int sig = pos + 1;
            if (esPunto(sig)) sig++;
            setCaretPosition(Math.min(sig, t.length()));
        }

        private void borrarCasilla(boolean anterior) {
            String t = casillas();
            int pos = getCaretPosition() - (anterior ? 1 : 0);
            if (anterior && esPunto(pos)) pos--;
            if (!anterior && esPunto(pos)) pos++;
            if (pos < 0 || pos >= t.length()) return;
            ponerCasillas(t.substring(0, pos) + ' ' + t.substring(pos + 1));
            setCaretPosition(anterior ? pos : Math.min(pos + 1, t.length()));
        }

        /** Devuelve la frecuencia como siempre ("7.100.000"), o "" si no hay ninguna cifra. */
        @Override
        public String getText() {
            String t = casillas();
            if (t == null || t.length() != VACIO.length() || t.replaceAll("[ .]", "").isEmpty()) return "";
            String mhz = t.substring(0, 3).replace(" ", "");
            String khz = t.substring(4, 7).replace(' ', '0');
            String hz = t.substring(8, 11).replace(' ', '0');
            long valor = (mhz.isEmpty() ? 0 : Long.parseLong(mhz)) * 1_000_000L + Long.parseLong(khz) * 1000L + Long.parseLong(hz);
            return valor == 0 ? "" : String.format(java.util.Locale.GERMANY, "%,d", valor);
        }

        /** Acepta la frecuencia en hercios con puntos ("7.116.280") y la coloca en sus casillas. */
        @Override
        public void setText(String texto) {
            String d = texto == null ? "" : texto.replaceAll("[^0-9]", "");
            if (d.isEmpty() || d.length() > 9 || Long.parseLong(d) == 0) {
                ponerCasillas(VACIO);
                return;
            }
            String nueve = String.format("%9s", Long.toString(Long.parseLong(d)));
            ponerCasillas(nueve.substring(0, 3) + "." + nueve.substring(3, 6) + "." + nueve.substring(6, 9));
        }

        /** Pegar: se coloca la frecuencia pegada en las casillas. */
        @Override
        public void paste() {
            try {
                Object o = Toolkit.getDefaultToolkit().getSystemClipboard().getData(java.awt.datatransfer.DataFlavor.stringFlavor);
                long hz = herciosDeTexto(o == null ? "" : o.toString());
                if (hz > 0) setText(String.format(java.util.Locale.GERMANY, "%,d", hz));
            } catch (Exception ignored) { }
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setFont(getFont());
            FontMetrics fm = g2.getFontMetrics();
            int cw = fm.charWidth('0');
            int x0 = getInsets().left;
            int baseY = getInsets().top + (getHeight() - getInsets().top - getInsets().bottom - fm.getHeight()) / 2 + fm.getAscent();
            // Casilla donde se va a escribir, resaltada
            if (isFocusOwner() && isEditable()) {
                int pos = getCaretPosition();
                if (esPunto(pos)) pos++;
                if (pos < VACIO.length()) {
                    g2.setColor(new Color(LibroGuardiaUI.TEMA_AMBAR.getRed(), LibroGuardiaUI.TEMA_AMBAR.getGreen(), LibroGuardiaUI.TEMA_AMBAR.getBlue(), 45));
                    g2.fillRect(x0 + pos * cw, baseY - fm.getAscent() + 4, cw, fm.getAscent() + 4);
                }
            }
            g2.dispose();
            // Cifras de 7 segmentos, como el display de la emisora (los segmentos apagados se ven tenues)
            Graphics2D g3 = (Graphics2D) g.create();
            int altoCifra = fm.getAscent() - 2;
            pintarSieteSegmentos(g3, casillas(), x0, baseY + 2 - altoCifra, cw, altoCifra, getForeground());
            // Cursor fino bajo la casilla donde se va a escribir
            if (isFocusOwner() && isEditable()) {
                int pos = getCaretPosition();
                if (esPunto(pos)) pos++;
                if (pos < VACIO.length()) {
                    g3.setColor(LibroGuardiaUI.TEMA_AMBAR);
                    g3.fillRect(x0 + pos * cw + 2, baseY + 4, cw - 4, 2);
                }
            }
            g3.dispose();
        }
    }

    // Segmentos encendidos de cada cifra: a (arriba), b, c (derecha), d (abajo), e, f (izquierda), g (centro)
    private static final String[] SEGMENTOS = {"abcdef", "bc", "abged", "abgcd", "fgbc", "afgcd", "afgedc", "abc", "abcdefg", "abcdfg"};

    /**
     * Dibuja el texto (cifras, espacios, puntos y guiones) con cifras de 7 segmentos un poco inclinadas,
     * como el display de las emisoras. Cada carácter ocupa "ancho" píxeles; los segmentos apagados se ven tenues.
     */
    static void pintarSieteSegmentos(Graphics2D g0, String texto, int x0, int y0, int ancho, int alto, Color color) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        Color apagado = new Color(color.getRed(), color.getGreen(), color.getBlue(), 28);
        double w = ancho * 0.80, t = Math.max(2.5, ancho * 0.15), h = alto, mitad = h / 2.0;
        double incl = 0.08;   // inclinación (como la letra de las Kenwood)
        for (int i = 0; i < texto.length(); i++) {
            char ch = texto.charAt(i);
            double x = x0 + i * ancho + (ancho - w) / 2.0;
            if (ch == '.') {
                double tam = t * 1.1;
                g.setColor(color);
                g.fill(new java.awt.geom.Rectangle2D.Double(x + w / 2 - tam / 2 - incl * 0, y0 + h - tam, tam, tam));
                continue;
            }
            String on = ch >= '0' && ch <= '9' ? SEGMENTOS[ch - '0'] : ch == '-' ? "g" : "";
            for (char sgm : "abcdefg".toCharArray()) {
                java.awt.geom.Path2D.Double p = segmento(sgm, x, y0, w, h, mitad, t);
                // inclinación: lo de arriba un poco más a la derecha
                java.awt.geom.AffineTransform at = new java.awt.geom.AffineTransform(1, 0, -incl, 1, incl * (y0 + h), 0);
                g.setColor(on.indexOf(sgm) >= 0 ? color : apagado);
                g.fill(at.createTransformedShape(p));
            }
        }
        g.dispose();
    }

    /** Forma de un segmento (hexágono alargado) dentro de la casilla de una cifra. */
    private static java.awt.geom.Path2D.Double segmento(char sgm, double x, double y, double w, double h, double mitad, double t) {
        double hg = 0.6;   // pequeño hueco entre segmentos
        java.awt.geom.Path2D.Double p = new java.awt.geom.Path2D.Double();
        switch (sgm) {
            case 'a', 'd', 'g' -> {
                double yc = sgm == 'a' ? y + t / 2 : sgm == 'd' ? y + h - t / 2 : y + mitad;
                double x1 = x + hg, x2 = x + w - hg;
                p.moveTo(x1, yc);
                p.lineTo(x1 + t / 2, yc - t / 2);
                p.lineTo(x2 - t / 2, yc - t / 2);
                p.lineTo(x2, yc);
                p.lineTo(x2 - t / 2, yc + t / 2);
                p.lineTo(x1 + t / 2, yc + t / 2);
            }
            default -> {
                boolean derecha = sgm == 'b' || sgm == 'c';
                boolean arriba = sgm == 'b' || sgm == 'f';
                double xc = derecha ? x + w - t / 2 : x + t / 2;
                double y1 = (arriba ? y + t / 2 : y + mitad) + hg, y2 = (arriba ? y + mitad : y + h - t / 2) - hg;
                p.moveTo(xc, y1);
                p.lineTo(xc + t / 2, y1 + t / 2);
                p.lineTo(xc + t / 2, y2 - t / 2);
                p.lineTo(xc, y2);
                p.lineTo(xc - t / 2, y2 - t / 2);
                p.lineTo(xc - t / 2, y1 + t / 2);
            }
        }
        p.closePath();
        return p;
    }

    /** Modo habitual según la frecuencia: CW en los tramos de telegrafía y, si no, el de la banda. */
    private static String modoPorFrecuencia(long hz, String banda) {
        double k = hz / 1000.0;
        boolean cw = (k >= 1810 && k < 1838) || (k >= 3500 && k < 3570) || (k >= 7000 && k < 7040)
                || (k >= 10100 && k <= 10150) || (k >= 14000 && k < 14070) || (k >= 18068 && k < 18095)
                || (k >= 21000 && k < 21070) || (k >= 24890 && k < 24915) || (k >= 28000 && k < 28070)
                || (k >= 50000 && k < 50100);
        if (cw) return "CW";
        LibroGuardiaUI.InfoBanda info = LibroGuardiaUI.CONFIG_BANDAS.get(banda);
        return info == null ? "" : info.modo;
    }

    /**
     * Frecuencia escrita a mano (sin CAT): se completa (7 = 7 MHz, 7100 = 7.100 kHz) y se ponen solas
     * la banda y el modo. Devuelve true si ha cambiado algo.
     */
    /** true mientras la banda se cambia porque la ha detectado la frecuencia (no hay que poner la típica). */
    boolean bandaPuestaPorFrecuencia = false;
    /** RX copia a TX mientras se escribe, salvo que el usuario haya puesto una RX distinta. */
    private boolean rxVinculada = true;

    /** Hercios del campo de frecuencia (exactos), o -1 si no es una frecuencia válida. */
    private static long herciosDeCampo(JTextField campo) {
        String d = campo.getText().replaceAll("[^0-9]", "");
        if (d.isEmpty() || d.length() > 9) return -1;
        long hz = Long.parseLong(d);
        return (hz < 100_000 || hz > 470_000_000) ? -1 : hz;
    }

    /** Pone banda y modo según la frecuencia de TX (sin tocar las frecuencias escritas). */
    private boolean ajustarBandaYModo(long hz) { return ajustarBandaYModo(hz, true); }

    /** Igual, pero con cambiarModo = false solo cambia la banda (el dial y UP/DOWN no tocan el modo). */
    private boolean ajustarBandaYModo(long hz, boolean cambiarModo) {
        boolean cambio = false;
        String banda = app.bandaPorFrecuencia(hz);
        String bandaActual = app.cbBanda.getSelectedItem() == null ? "" : app.cbBanda.getSelectedItem().toString();
        String modo = modoPorFrecuencia(hz, banda);
        String modoActual = app.cbModo.getSelectedItem() == null ? "" : app.cbModo.getSelectedItem().toString();
        if (!banda.isEmpty() && !banda.equals(bandaActual) && comboContiene(app.cbBanda, banda)) {
            bandaPuestaPorFrecuencia = true;
            try { app.cbBanda.setSelectedItem(banda); } finally { bandaPuestaPorFrecuencia = false; }
            cambio = true;
        }
        if (cambiarModo && !modo.isEmpty() && !modo.equals(modoActual) && comboContiene(app.cbModo, modo)) {
            // En fonía se respeta lo que ya tenía el usuario (LSB/USB/SSB) dentro de la misma banda
            boolean esFonia = "LSB".equals(modo) || "USB".equals(modo);
            boolean actualFonia = "LSB".equals(modoActual) || "USB".equals(modoActual) || "SSB".equals(modoActual);
            if (!(esFonia && actualFonia && banda.equals(bandaActual))) {
                app.cbModo.setSelectedItem(modo);
                cambio = true;
            }
        }
        refrescarFrontal();
        return cambio;
    }

    /** Mientras se escribe en TX: RX la sigue y se ponen banda y modo al momento. */
    private void alEscribirEnTx() {
        ultimaCifraEscritaMs = System.currentTimeMillis();
        if (rxVinculada) app.txtFreqRx.setText(app.txtFreqTx.getText());
        long hz = herciosDeCampo(app.txtFreqTx);
        if (hz <= 0) return;
        String modoAntes = app.cbModo.getSelectedItem() == null ? "" : app.cbModo.getSelectedItem().toString();
        ajustarBandaYModo(hz);
        if (app.catConectado) {
            // Con CAT, la emisora sigue a lo que escribes (medio segundo después de la última cifra)
            String modoAhora = app.cbModo.getSelectedItem() == null ? "" : app.cbModo.getSelectedItem().toString();
            if (!modoAhora.equals(modoAntes)) modoPendienteEmisora = modoAhora;
            hzPendienteEmisora = hz;
            if (envioFrecuenciaEscrita == null) {
                envioFrecuenciaEscrita = new javax.swing.Timer(500, e -> {
                    final int hzEnvio = (int) hzPendienteEmisora;
                    final String modo = modoPendienteEmisora;
                    modoPendienteEmisora = null;
                    int codigo = modo == null ? 0 : codigoModoOmniRig(modo, hzEnvio);
                    enviarOrden(String.format(java.util.Locale.GERMANY, "QSY %,.3f kHz", hzEnvio / 1000.0), rig -> ponerFrecuenciaYModo(rig, hzEnvio, codigo));
                });
                envioFrecuenciaEscrita.setRepeats(false);
            }
            envioFrecuenciaEscrita.restart();
        }
    }

    javax.swing.Timer envioFrecuenciaEscrita;
    boolean frecuenciaPorPrograma = false;   // la frecuencia la pone el programa (banda, actividad), no la escribe el usuario
    private volatile long ultimaTeclaTxMs = 0;       // última tecla pulsada en la casilla TX
    private volatile long focoTxMs = 0;              // cuándo entró el cursor en la casilla TX
    volatile long ultimaCifraEscritaMs = 0;
    private volatile long hzPendienteEmisora;
    private volatile String modoPendienteEmisora;

    /** Al terminar de escribir (Intro o salir del campo): banda y modo según la frecuencia. */
    private boolean confirmarFrecuenciaManual(JTextField campo) {
        long hz = herciosDeCampo(campo);
        if (hz < 0) return false;
        if (campo == app.txtFreqTx) {
            if (rxVinculada) app.txtFreqRx.setText(app.txtFreqTx.getText());
            return ajustarBandaYModo(hz);
        }
        return false;
    }

    /** Campo de frecuencia con aspecto de pantalla de emisora (se puede escribir en él). */
    private static void estiloCampoLcd(JTextField t, int tamLetra) {
        t.setFont(new Font("Monospaced", Font.BOLD, tamLetra));
        t.setForeground(LibroGuardiaUI.TEMA_AMBAR);
        t.setBackground(LibroGuardiaUI.TEMA_CAMPO);
        t.setCaretColor(LibroGuardiaUI.TEMA_AMBAR);
        t.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0));
        t.setOpaque(false);
    }

    /**
     * Pantalla de la emisora. 2.46 (dibujo de Javier): dos VFO, uno al lado del otro, con sus medidores encima (PantallaVfo).
     * El VFO en uso lleva las casillas de verdad (TX y RX se pueden escribir), ON AIR, el canal de CB y el ajuste del acoplador.
     */
    PantallaVfo crearPantallaLcd() {
        estiloCampoLcd(app.txtFreqTx, 31);   // el tamaño de la letra lo pone PantallaVfo según el sitio que haya
        app.txtFreqTx.setToolTipText("Frecuencia de TX. Escríbela aquí (por ejemplo 14.205.000, 14205 o 14,205). "
                + "Con el CAT conectado, al pulsar Intro la emisora cambia a esa frecuencia.");
        estiloCampoLcd(app.txtFreqRx, 31);
        app.txtFreqRx.setToolTipText("Frecuencia de RX");
        // Con el CAT conectado, Intro en la frecuencia mueve la emisora (sin guardar el contacto)
        app.txtFreqTx.addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) {
                // Solo cifras, borrar o pegar cuentan como "escribir" (las flechas solo mueven el cursor)
                int k = e.getKeyCode();
                boolean escribe = (k >= KeyEvent.VK_0 && k <= KeyEvent.VK_9) || (k >= KeyEvent.VK_NUMPAD0 && k <= KeyEvent.VK_NUMPAD9)
                        || k == KeyEvent.VK_BACK_SPACE || k == KeyEvent.VK_DELETE || (k == KeyEvent.VK_V && e.isControlDown());
                // 2.50: también «ultimaCifraEscritaMs», ya: con la pantalla ocupada, lo que dice la emisora llegaba antes y se perdía la cifra
                if (escribe) ultimaTeclaTxMs = ultimaCifraEscritaMs = System.currentTimeMillis();
                if (e.getKeyCode() != KeyEvent.VK_ENTER) return;
                if (app.catConectado) { qsyDesdeCampo(); return; }
                // Sin CAT: Intro confirma la frecuencia (pone banda y modo). Si aún no hay indicativo, salta a
                // CALLSIGN; si ya lo hay, guarda el contacto como antes.
                confirmarFrecuenciaManual(app.txtFreqTx);
                if (app.txtIndicativo.getText().trim().isEmpty()) app.txtIndicativo.requestFocusInWindow();
                else app.guardarQSO();
            }
        });
        app.txtFreqTx.addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) {
                // RX sigue a TX si estaba vacía o era igual; si el usuario puso otra distinta, se respeta
                String rx = app.txtFreqRx.getText();
                rxVinculada = rx.isEmpty() || rx.equals(app.txtFreqTx.getText());
                focoTxMs = System.currentTimeMillis();
            }
            @Override public void focusLost(FocusEvent e) {
                // Solo si se ha escrito algo con el teclado (no al pulsar un botón de banda y luego otro botón)
                if (!app.catConectado && ultimaTeclaTxMs >= focoTxMs) confirmarFrecuenciaManual(app.txtFreqTx);
            }
        });
        app.txtFreqTx.getDocument().addDocumentListener(new DocumentListener() {
            private void cambio() {
                // Solo si lo escribe el usuario con el teclado (no cuando el programa pone la frecuencia de la emisora o de la banda)
                boolean tecleado = System.currentTimeMillis() - ultimaTeclaTxMs < 500;
                if (app.txtFreqTx.isFocusOwner() && tecleado && !frecuenciaPorPrograma) SwingUtilities.invokeLater(() -> alEscribirEnTx());
            }
            @Override public void insertUpdate(DocumentEvent e) { cambio(); }
            @Override public void removeUpdate(DocumentEvent e) { }
            @Override public void changedUpdate(DocumentEvent e) { }
        });
        app.txtFreqRx.getDocument().addDocumentListener(new DocumentListener() {
            private void cambio() {
                if (app.txtFreqRx.isFocusOwner()) { rxVinculada = false; ultimaCifraEscritaMs = System.currentTimeMillis(); }
            }
            @Override public void insertUpdate(DocumentEvent e) { cambio(); }
            @Override public void removeUpdate(DocumentEvent e) { }
            @Override public void changedUpdate(DocumentEvent e) { }
        });
        app.txtFreqRx.addFocusListener(new FocusAdapter() {
            @Override public void focusLost(FocusEvent e) { if (!app.catConectado) confirmarFrecuenciaManual(app.txtFreqRx); }
        });

        // Mensajes («✓ banda 40m», «No aceptada…») y aviso de la actividad: van a la derecha del título BANDA (ver crearBotoneraEmisora)
        lblCtrlEstado = new JLabel(" ", SwingConstants.RIGHT);
        lblCtrlEstado.setFont(new Font("Dialog", Font.PLAIN, 11));   // "Dialog" tiene el símbolo ✓ (Arial, no)
        lblCtrlEstado.setForeground(new Color(140, 230, 140));
        app.lblAvisoCat.setFont(new Font("Arial", Font.BOLD, 11));
        app.lblAvisoCat.setForeground(new Color(255, 110, 110));
        app.lblAvisoCat.setHorizontalAlignment(SwingConstants.RIGHT);
        // El ajuste del acoplador manual (Mis antenas, 2.00): solo se ve si hay un ajuste guardado para esta banda
        lblAcoplador = new PantallaVfo.LineaAcoplador(app.TEMA_AMBAR);
        lblAcoplador.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        lblAcoplador.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (SwingUtilities.isLeftMouseButton(e)) MisAntenas.abrir(app); }
        });
        lblAcopladorOtro = new PantallaVfo.LineaAcoplador(new Color(120, 126, 138));
        // Cartel ON AIR (cluster): dentro de la pantalla, a la derecha del modo
        app.cluster.cartelOnAir = new Cluster.CartelOnAir(false);
        app.cluster.cartelOnAir.setToolTipText("ON AIR: avisa al Cluster de Bitácora 26 de que estás en el aire");
        app.cluster.cartelOnAir.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (SwingUtilities.isLeftMouseButton(e)) app.cluster.alternarOnAir(); }
        });
        PantallaVfo.Cifras txOtro = new PantallaVfo.Cifras(), rxOtro = new PantallaVfo.Cifras();
        for (JComponent c : new JComponent[]{txOtro, rxOtro}) c.setForeground(PantallaVfo.CIFRAS_GRIS);
        pantallaVfo = new PantallaVfo(this,
                new PantallaVfo.Lcd(false, app.cluster.cartelOnAir, crearRecuadroCanal(), lblAcoplador, app.txtFreqTx, app.txtFreqRx),
                new PantallaVfo.Lcd(true, new Cluster.CartelOnAir(true), null, lblAcopladorOtro, txOtro, rxOtro));
        medidores = pantallaVfo.medidores;
        panelControlEmisora = pantallaVfo;
        return pantallaVfo;
    }

    // ---- 2.46: qué se sabe del otro VFO (el que no se está usando)
    /** Frecuencia del otro VFO (0 = esta emisora no la dice) y su modo ("" = no se sabe). */
    volatile long otraHz = 0;
    volatile String otroModo = "";
    /** 2.48: emisora con dos receptores (FTX-1) y si están escuchando los dos a la vez. */
    volatile boolean dosReceptores = false, dobleEscucha = false;
    /** ¿Se sabe si se está en el A o en el B? (algunas emisoras no lo dicen) */
    volatile boolean vfoSabido = false;
    private volatile boolean txVisto = false;
    private final long[] hzVisto = new long[2];          // lo último que se vio en cada VFO mientras se usaba:
    private final String[] modoVisto = {"", ""};         // sirve para enseñar su modo cuando la emisora no lo dice

    boolean enVfoB() { return vfoB891; }

    /** Para el distintivo TX de la pantalla (vale también para las emisoras a las que no se les leen los mandos). */
    boolean transmiteEnPantalla() { return txPedidoSend || (leerMandosDeEmisora() ? emisoraTransmitiendo : txVisto); }

    /** Hilo del CAT: apunta la frecuencia y el modo del otro VFO. No pregunta nada nuevo: usa lo que ya se ha leído. */
    private void leerOtroVfo(RigCat rig, String vfo, long hz, String modo) {
        boolean sabido = yaesuSinVs() || !vfo.isEmpty();
        boolean enB = yaesuSinVs() ? vfoB891 : vfo.equals("VFO B");
        long otra = 0;
        String suyo = "";
        try {
            if (rig instanceof RigDirecto) {
                otra = rig.getInt("FreqOtro");
                int pm = rig.getInt("ModoOtro");
                suyo = app.convertirModoOmniRig(pm);
                if (suyo.isEmpty() && pm != 0) suyo = pm == RigDirecto.PM_CW_L ? "CW" : "DATA";
            } else if (sabido) {
                otra = rig.getInt(yaesuSinVs() || !enB ? "FreqB" : "FreqA");
            }
        } catch (Exception ignored) { }
        if (otra < 100_000) otra = 0;
        int esta = enB ? 1 : 0;
        if (sabido) {
            if (suyo.isEmpty() && otra > 0) suyo = hzVisto[1 - esta] == otra ? modoVisto[1 - esta] : otra == hz ? modo : "";
            hzVisto[esta] = hz;
            modoVisto[esta] = modo;
        }
        otraHz = otra;
        otroModo = suyo;
        dosReceptores = rig instanceof RigDirecto rd && rd.dosReceptores();   // 2.48
        dobleEscucha = dosReceptores && ((RigDirecto) rig).dobleEscucha();
        vfoSabido = sabido;
        try { txVisto = rig.getInt("Tx") == PM_TX; } catch (Exception ignored) { txVisto = false; }
    }

    static final java.util.concurrent.ExecutorService hiloCluster = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Cluster");
        t.setDaemon(true);
        return t;
    });

    /** Botón de la botonera, con letras verdes cuando está encendido. */
    JToggleButton botonSeleccion(String texto) {
        JToggleButton t = new JToggleButton(texto);
        estiloCtrl(t);
        t.setFont(new Font("Arial", Font.BOLD, 12));
        t.setMargin(new Insets(3, 1, 3, 1));
        t.addItemListener(e -> t.setForeground(t.isSelected() ? VERDE_ENCENDIDO : UIManager.getColor("Button.foreground")));
        return t;
    }

    /**
     * 2.46: título de una fila y, a su derecha, los mensajes de la emisora («✓ banda 40m», «No aceptada…») y el aviso de que la banda o el
     * modo no son los de la actividad. Antes estaban dentro de la pantalla, donde ahora van los dos VFO.
     */
    private JPanel tituloConMensajes(String titulo) {
        JLabel t = rotuloSeccion(titulo), aviso = app.lblAvisoCat, msg = lblCtrlEstado;
        aviso.addPropertyChangeListener("text", e -> aviso.setToolTipText(aviso.getText()));   // si no cabe entero, se lee al pasar el ratón
        JPanel p = new JPanel(null) {
            @Override public Dimension getPreferredSize() { return new Dimension(200, 14); }
            @Override public Dimension getMinimumSize() { return new Dimension(60, 14); }
            @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, 14); }
            @Override public void doLayout() {
                int w = getWidth(), h = getHeight(), x = t.getPreferredSize().width + 14, der = w;
                t.setBounds(0, 0, Math.min(w, t.getPreferredSize().width), h);
                if (aviso.isVisible()) {
                    int a = Math.max(0, Math.min(w - x, aviso.getPreferredSize().width));
                    aviso.setBounds(w - a, 0, a, h);
                    der = w - a - 14;
                }
                int m = Math.max(0, Math.min(der - x, msg.getPreferredSize().width));
                msg.setBounds(der - m, 0, m, h);
            }
        };
        p.setOpaque(false);
        for (JComponent c : new JComponent[]{t, aviso, msg}) p.add(c);
        return p;
    }

    /** Triángulo ▼ dibujado (la letra Arial de algunos Windows no lo tiene y salía un cuadrado). */
    static final Icon FLECHA_ABAJO = new Icon() {
        @Override public int getIconWidth() { return 9; }
        @Override public int getIconHeight() { return 6; }
        @Override public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(c instanceof AbstractButton b && !(b.getUI() instanceof BotonEmisoraUI) ? b.getForeground() : Color.WHITE);   // 2.49: en los botones claros, del color de la letra
            g.fillPolygon(new int[]{x, x + 9, x + 4}, new int[]{y, y, y + 6}, 3);
            g.dispose();
        }
    };

    /** Bandas, modos, VFO, SPLIT, RIT y XIT. Banda y modo sirven siempre (rellenan el contacto); el resto necesita CAT. */
    JPanel crearBotoneraEmisora() {
        JPanel radio = new JPanel();
        radio.setOpaque(false);
        radio.setLayout(new BoxLayout(radio, BoxLayout.Y_AXIS));

        String[] bandas = {"160m", "80m", "60m", "40m", "30m", "20m", "17m", "15m", "12m", "10m", "6m", "2m", "70cm", "CB"};
        JPanel gBandas = new JPanel(new GridLayout(2, 7, 3, 3));
        gBandas.setOpaque(false);
        for (String b : bandas) {
            JToggleButton t = botonSeleccion(b);
            t.addActionListener(e -> elegirBanda(b));
            botonesBanda.put(b, t);
            gBandas.add(t);
        }
        JPanel gModos = new JPanel(new FilaPareja(3));   // 2.46: iguales si caben; si no, cada uno lo que necesita (VOZ DIGITAL es el más largo)
        gModos.setOpaque(false);
        for (String m : new String[]{"LSB", "USB", "CW", "SSB", "AM", "FM"}) {
            JToggleButton t = botonSeleccion(m);
            t.addActionListener(e -> elegirModo(m));
            botonesModo.put(m, t);
            gModos.add(t);
        }
        // DIGITALES: abre el programa de FT8/FT4 (WSJT-X). Con el botón derecho se elige otro programa.
        app.btnDigitales = new JButton("DIGITALES");
        estiloCtrl(app.btnDigitales);
        app.btnDigitales.setFont(new Font("Arial", Font.BOLD, 12));
        app.btnDigitales.setMargin(new Insets(3, 1, 3, 1));
        app.btnDigitales.setToolTipText("Abre la ventana DIGITALES y lleva la emisora a la frecuencia de FT8 de su banda. Botón derecho: usar WSJT-X u otro programa");
        app.btnDigitales.addActionListener(e -> VentanaDigitales.abrirConElBoton(app));
        app.btnDigitales.addMouseListener(new MouseAdapter() {
            @Override public void mouseReleased(MouseEvent e) {
                if (!SwingUtilities.isRightMouseButton(e)) return;
                JPopupMenu menu = new JPopupMenu();
                JMenuItem abrir = new JMenuItem("Abrir WSJT-X (u otro programa de digitales)");
                abrir.addActionListener(x -> app.abrirProgramaDigitales(false));
                JMenuItem elegir = new JMenuItem("Elegir el programa externo…");
                elegir.addActionListener(x -> app.abrirProgramaDigitales(true));
                menu.add(abrir);
                menu.add(elegir);
                menu.show(app.btnDigitales, e.getX(), e.getY());
            }
        });
        gModos.add(app.btnDigitales);
        app.vigilarProgramaDigitales();

        // VOZ DIGITAL: elige Digital Voice, DMR o D-STAR. Solo se guarda en el log; no se envía nada a la emisora.
        JButton btnVozDigital = new JButton("VOZ DIGITAL", FLECHA_ABAJO);
        btnVozDigital.setHorizontalTextPosition(SwingConstants.LEFT);
        btnVozDigital.setIconTextGap(6);
        estiloCtrl(btnVozDigital);
        btnVozDigital.setFont(new Font("Arial", Font.BOLD, 12));
        btnVozDigital.setMargin(new Insets(3, 1, 3, 1));
        btnVozDigital.setToolTipText("Digital Voice, DMR, D-STAR o C4FM: se guarda en el log como modo elegido");
        btnVozDigital.addActionListener(e -> {
            JPopupMenu menu = new JPopupMenu();
            JMenuItem dv = new JMenuItem("Digital Voice");
            dv.addActionListener(x -> elegirModo("DIGITALVOICE"));
            JMenuItem dmr = new JMenuItem("DMR");
            dmr.addActionListener(x -> elegirModo("DMR"));
            JMenuItem ds = new JMenuItem("D-STAR");
            ds.addActionListener(x -> elegirModo("DSTAR"));
            JMenuItem c4 = new JMenuItem("C4FM");   // 2.65
            c4.addActionListener(x -> elegirModo("C4FM"));
            menu.add(dv);
            menu.add(dmr);
            menu.add(ds);
            menu.add(c4);
            menu.show(btnVozDigital, 0, btnVozDigital.getHeight());
        });
        gModos.add(btnVozDigital);
        // 2.70: SATÉLITES, la última de la fila: la misma ventana que en Utilidades
        JButton btnSatelites = new JButton("SATÉLITES");
        estiloCtrl(btnSatelites);
        btnSatelites.setFont(new Font("Arial", Font.BOLD, 12));
        btnSatelites.setMargin(new Insets(3, 1, 3, 1));
        btnSatelites.setToolTipText("Qué satélites pasan por aquí, hacia dónde apuntar y en qué frecuencia, sus imágenes y las fotos del tiempo");
        btnSatelites.addActionListener(e -> VentanaSatelites.abrir(app));
        gModos.add(btnSatelites);
        // 2.75: RADIO y AVIONES. En las pantallas pequeñas no caben en esta fila: están en Utilidades
        JButton btnRadio = new JButton("RADIO"), btnAviones = new JButton("AVIONES");
        btnRadio.setToolTipText("Las emisoras de radio: la FM, la onda corta y media de otros países y las de internet");
        btnAviones.setToolTipText("Los aviones que tienes cerca, en el mapa, con los datos de cada uno; y oír a las torres y a los pilotos");
        btnRadio.addActionListener(e -> VentanaRadio.abrir(app));
        btnAviones.addActionListener(e -> VentanaAviones.abrir(app));
        for (JButton b : new JButton[]{btnRadio, btnAviones}) {
            estiloCtrl(b);
            b.setFont(new Font("Arial", Font.BOLD, 12));
            b.setMargin(new Insets(3, 1, 3, 1));
            gModos.add(b);
        }

        JButton bA = botonCtrl("VFO A"), bB = botonCtrl("VFO B"), bIg = botonCtrl("A=B"), bInt = botonCtrl("A↔B");
        btnVfoA = bA;
        btnVfoB = bB;
        // La FT-891 no tiene "elegir VFO": se cambia con A↔B (como la tecla A/B de la emisora)
        // FT-891: no tiene orden para elegir VFO, solo para cambiar (SV, como la tecla A/B).
        // Se pregunta la frecuencia del VFO A (FA) y, si no es el que se pide, se cambia.
        bA.addActionListener(e -> {
            if (yaesuSinVs()) { pedirVfoFt891('A'); return; }
            ordenPropiedad("VFO A", "Vfo", PM_VFOAA);
        });
        bB.addActionListener(e -> {
            if (yaesuSinVs()) { pedirVfoFt891('B'); return; }
            ordenPropiedad("VFO B", "Vfo", PM_VFOBB);
        });
        bIg.addActionListener(e -> {
            if (esFt891EnUso()) { ordenDirecta("A = B", "AB;"); return; }
            ordenPropiedad("A = B", "Vfo", PM_VFOEQUAL);
        });
        bInt.addActionListener(e -> {
            if (yaesuSinVs()) {
                ordenDirecta("A ↔ B", "SV;");
                marcarVfo(!vfoB891);
                return;
            }
            ordenPropiedad("A ↔ B", "Vfo", PM_VFOSWAP);
        });
        tgSplit = toggleCtrl("SPLIT");
        tgRit = toggleCtrl("RIT");
        tgXit = toggleCtrl("XIT");
        tgSplit.addActionListener(e -> {
            tgSplit.putClientProperty("usadoMs", System.currentTimeMillis());
            if (esFt891EnUso()) { ordenDirecta(tgSplit.isSelected() ? "Split ON" : "Split OFF", tgSplit.isSelected() ? "ST1;" : "ST0;"); return; }
            ordenPropiedad(tgSplit.isSelected() ? "Split ON" : "Split OFF", "Split", tgSplit.isSelected() ? PM_SPLITON : PM_SPLITOFF);
        });
        tgRit.addActionListener(e -> {
            tgRit.putClientProperty("usadoMs", System.currentTimeMillis());
            if (esFt891EnUso()) { ordenClarFt891(tgRit.isSelected() ? "RIT ON" : "RIT OFF"); return; }
            ordenPropiedad(tgRit.isSelected() ? "RIT ON" : "RIT OFF", "Rit", tgRit.isSelected() ? PM_RITON : PM_RITOFF);
        });
        tgXit.addActionListener(e -> {
            tgXit.putClientProperty("usadoMs", System.currentTimeMillis());
            if (esFt891EnUso()) { ordenClarFt891(tgXit.isSelected() ? "XIT ON" : "XIT OFF"); return; }
            ordenPropiedad(tgXit.isSelected() ? "XIT ON" : "XIT OFF", "Xit", tgXit.isSelected() ? PM_XITON : PM_XITOFF);
        });
        JPanel gVfo = new JPanel(new GridLayout(1, 7, 3, 3));
        gVfo.setOpaque(false);
        for (AbstractButton b : new AbstractButton[]{bA, bB, bIg, bInt, tgSplit, tgRit, tgXit}) {
            b.setFont(new Font("Arial", Font.BOLD, 12));
            b.setMargin(new Insets(3, 1, 3, 1));
            gVfo.add(b);
            controlesSoloCat.add(b);
        }

        JSpinner spOffset = new JSpinner(new SpinnerNumberModel(0, -9990, 9990, 10));
        ((JSpinner.DefaultEditor) spOffset.getEditor()).getTextField().setColumns(5);
        spOffset.setToolTipText("Desplazamiento del RIT/XIT en Hz. Al cambiarlo (flechas o escribiendo y pulsando Intro) la emisora cambia sola.");
        spOffsetRit = spOffset;
        // Se envía solo, medio segundo después del último cambio (para no mandar una orden por cada clic)
        javax.swing.Timer envioOffset = new javax.swing.Timer(500, ev -> {
            int hz = (Integer) spOffset.getValue();
            if (panelFtx1) { ordenClarFtx1(hz); return; }   // 2.48
            if (esYaesuTextoEnUso()) {   // Yaesu: a 0 y luego subir o bajar lo que haga falta (RC + RU/RD, como Hamlib)
                ordenDirecta("RIT/XIT " + (hz > 0 ? "+" : "") + hz + " Hz",
                        "RC;" + (hz == 0 ? "" : String.format(hz > 0 ? "RU%04d;" : "RD%04d;", Math.abs(hz))));
                return;
            }
            enviarOrden("RIT/XIT " + (hz > 0 ? "+" : "") + hz + " Hz", rig -> ajustarRitOffset(rig, hz));
        });
        envioOffset.setRepeats(false);
        spOffset.addChangeListener(ev -> {
            if (actualizandoOffsetDesdeEmisora || !app.catConectado) return;
            ultimoCambioOffsetMs = System.currentTimeMillis();
            envioOffset.restart();
        });
        JButton rClear = botonCtrl("A 0");
        rClear.setToolTipText("Pone el desplazamiento del RIT/XIT a 0");
        rClear.addActionListener(e -> {
            if (panelFtx1) { ordenClarFtx1(0); return; }   // 2.48
            if (esYaesuTextoEnUso()) { ordenDirecta("RIT/XIT a 0", "RC;"); return; }
            enviarOrden("RIT/XIT a 0", rig -> rig.borrarRit());
        });
        // Aspecto de display de emisora: sin flechas, cifras grandes en verde sobre fondo oscuro, con − y + a los lados
        spOffset.setUI(new javax.swing.plaf.basic.BasicSpinnerUI() {
            @Override protected Component createNextButton() { return null; }
            @Override protected Component createPreviousButton() { return null; }
        });
        spOffset.setOpaque(false);
        spOffset.setBorder(BorderFactory.createEmptyBorder());
        JFormattedTextField campoOffset = ((JSpinner.DefaultEditor) spOffset.getEditor()).getTextField();
        campoOffset.setColumns(LibroGuardiaUI.PANTALLA_PEQUENA ? 5 : 6);
        campoOffset.setHorizontalAlignment(JTextField.CENTER);
        campoOffset.setFont(new Font(Font.MONOSPACED, Font.BOLD, 15));
        campoOffset.setForeground(VERDE_ENCENDIDO);
        campoOffset.setCaretColor(VERDE_ENCENDIDO);
        EstiloB26.campo(campoOffset);   // 2.46: redondeada, como los demás campos
        JButton rMenos = botonCtrl("−"), rMas = botonCtrl("+");
        rMenos.setToolTipText("Bajar el RIT/XIT 10 Hz");
        rMas.setToolTipText("Subir el RIT/XIT 10 Hz");
        rMenos.addActionListener(e -> spOffset.setValue(Math.max(-9990, (Integer) spOffset.getValue() - 10)));
        rMas.addActionListener(e -> spOffset.setValue(Math.min(9990, (Integer) spOffset.getValue() + 10)));
        JLabel lblHz = rotuloLcd("Hz");
        JLabel lblRitXit = rotuloLcd("RIT / XIT");
        lblRitXit.setFont(new Font("Arial", Font.BOLD, 12));
        JPanel gOffset = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        gOffset.setOpaque(false);
        gOffset.add(lblRitXit);
        gOffset.add(rMenos);
        gOffset.add(spOffset);
        gOffset.add(lblHz);
        gOffset.add(rMas);
        gOffset.add(Box.createHorizontalStrut(6));
        gOffset.add(rClear);
        for (JButton b : new JButton[]{rMenos, rMas, rClear}) b.setPreferredSize(new Dimension(b == rClear ? 46 : 32, 26));
        gOffset.setMaximumSize(new Dimension(Integer.MAX_VALUE, gOffset.getPreferredSize().height));
        controlesSoloCat.addAll(java.util.List.of(spOffset, rClear, rMenos, rMas));

        if (LibroGuardiaUI.PANTALLA_PEQUENA) {
            // Pantalla pequeña: banda y modo en dos desplegables, uno al lado del otro (y DIGITALES al lado)
            cbBandaPeq = new JComboBox<>(bandas);
            cbModoPeq = new JComboBox<>(new String[]{"LSB", "USB", "CW", "SSB", "AM", "FM", "DIGITALVOICE", "DMR", "DSTAR", "C4FM"});
            cbModoPeq.setMaximumRowCount(10);   // los 10 modos a la vez, sin tener que bajar
            cbModoPeq.setRenderer(new DefaultListCellRenderer() {   // VOZ DIGITAL: nombres cortos para que quepan
                @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean foco) {
                    String t = "DIGITALVOICE".equals(v) ? "DIG. VOICE" : "DSTAR".equals(v) ? "D-STAR" : String.valueOf(v);
                    return super.getListCellRendererComponent(l, t, i, sel, foco);
                }
            });
            for (JComboBox<String> cb : java.util.List.of(cbBandaPeq, cbModoPeq)) {
                EstiloB26.desplegable(cb);
                cb.setFont(new Font("Arial", Font.BOLD, 13));
                EstiloB26.apretar(cb);
                cb.setPreferredSize(new Dimension(cb == cbBandaPeq ? 69 : 106, 30));   // 2.49: lo justo, para que quepan MEMORIAS y AJUSTES (crecen si hay sitio); 2.70: y SATÉLITES
            }
            JButton bMem = botonCtrl("MEMORIAS"), bAju = botonCtrl("AJUSTES");
            VentanaAjustes.preparar(app, bMem, bAju);
            cbBandaPeq.addActionListener(e -> { if (!sincronizandoPeq && cbBandaPeq.getSelectedItem() != null) elegirBanda((String) cbBandaPeq.getSelectedItem()); });
            cbModoPeq.addActionListener(e -> { if (!sincronizandoPeq && cbModoPeq.getSelectedItem() != null) elegirModo((String) cbModoPeq.getSelectedItem()); });
            gModos.remove(app.btnDigitales);
            gModos.remove(btnVozDigital);
            gModos.remove(btnSatelites);
            btnSatelites.setPreferredSize(new Dimension(73, 30));
            for (JButton b : new JButton[]{app.btnDigitales, bMem, bAju}) { b.setFont(new Font("Arial", Font.BOLD, 12)); b.setMargin(new Insets(3, 1, 3, 1)); b.setPreferredSize(new Dimension(b == app.btnDigitales ? 70 : b == bMem ? 72 : 77, 30)); }
            JPanel filaBM = new JPanel(new GridBagLayout());
            filaBM.setOpaque(false);
            GridBagConstraints gb = new GridBagConstraints();
            gb.gridy = 0; gb.anchor = GridBagConstraints.WEST; gb.insets = new Insets(0, 0, 2, 5);
            gb.gridx = 0; filaBM.add(rotuloSeccion("BANDA"), gb);
            gb.gridx = 1; filaBM.add(rotuloSeccion("MODO"), gb);
            gb.gridy = 1; gb.fill = GridBagConstraints.HORIZONTAL; gb.weightx = 1;
            gb.gridx = 0; filaBM.add(cbBandaPeq, gb);
            gb.gridx = 1; filaBM.add(cbModoPeq, gb);
            gb.gridx = 2; gb.weightx = 0; gb.insets = new Insets(0, 0, 2, 4); filaBM.add(app.btnDigitales, gb);
            gb.gridx = 3; filaBM.add(bMem, gb);
            gb.gridx = 4; filaBM.add(bAju, gb);
            gb.gridx = 5; gb.insets = new Insets(0, 0, 2, 0); filaBM.add(btnSatelites, gb);
            filaBM.setMaximumSize(new Dimension(Integer.MAX_VALUE, filaBM.getPreferredSize().height));
            gBandas = filaBM;
            gModos = new JPanel();
            gModos.setOpaque(false);
            gModos.setMaximumSize(new Dimension(0, 0));
        }
        if (LibroGuardiaUI.PANTALLA_PEQUENA) gVfo.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        for (JComponent c : LibroGuardiaUI.PANTALLA_PEQUENA
                ? new JComponent[]{gBandas, (JComponent) Box.createVerticalStrut(8),
                grupoVfo = new GrupoVfo(tituloConMensajes("VFO · SPLIT · RIT / XIT"), gVfo), (JComponent) Box.createVerticalStrut(8),
                filaRit = filaRitConBotones(gOffset), (JComponent) Box.createVerticalStrut(8), huecoCuadriculaPeq = hueco()}
                : new JComponent[]{tituloConMensajes("BANDA"), gBandas, (JComponent) Box.createVerticalStrut(5),
                rotuloSeccion("MODO"), gModos, (JComponent) Box.createVerticalStrut(5),
                grupoVfo = new GrupoVfo(rotuloSeccion("VFO · SPLIT · RIT / XIT"), gVfo), (JComponent) Box.createVerticalStrut(10),
                filaRit = filaRitConBotones(gOffset), (JComponent) Box.createVerticalStrut(6)}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            radio.add(c);
        }

        // Refresca lo que se ve: banda/modo encendidos, bandas/modos permitidos y estado del CAT
        new javax.swing.Timer(300, e -> refrescarFrontal()).start();
        refrescarFrontal();
        return radio;
    }

    /**
     * 2.43: VFO, SPLIT, RIT y XIT solo se ven con la emisora conectada (sin CAT no hacen nada). Su sitio se queda reservado:
     * si se quitara de verdad, la pantalla se descolocaría cada vez que se conecta y se desconecta.
     */
    private GrupoVfo grupoVfo;

    // ---- 2.46: en la fila de RIT / XIT, a la derecha, el botón de la actividad; y en la pantalla pequeña, debajo, la cuadrícula PH / CW / DIG
    private GrupoVfo grupoRit;
    private JPanel filaRit, huecoCuadriculaPeq, huecoBotonActividad;

    private static JPanel hueco() {
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        return p;
    }

    private JPanel filaRitConBotones(JComponent rit) {
        JPanel fila = hueco();
        fila.add(grupoRit = new GrupoVfo(rit), BorderLayout.WEST);
        huecoBotonActividad = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        huecoBotonActividad.setOpaque(false);
        fila.add(huecoBotonActividad, BorderLayout.CENTER);
        fila.setPreferredSize(new Dimension(300, 27));
        fila.setMaximumSize(new Dimension(Integer.MAX_VALUE, 27));
        return fila;
    }

    /** «Configurar Diploma» y «Revisar con la lista CB» (solo se ve uno cada vez). */
    void ponerBotonesActividad(JComponent... botones) {
        int ancho = 0;
        for (JComponent b : botones) {
            ancho = Math.max(ancho, b.getPreferredSize().width);
            b.setPreferredSize(new Dimension(b.getPreferredSize().width, 26));
            huecoBotonActividad.add(b);
        }
        filaRit.setPreferredSize(new Dimension(grupoRit.getPreferredSize().width + 8 + ancho, 27));   // que quepan los dos
    }

    /** Pantalla pequeña: la cuadrícula de bandas y modos trabajados. */
    void ponerCuadricula(JComponent cuadricula) {
        huecoCuadriculaPeq.add(cuadricula, BorderLayout.CENTER);
        huecoCuadriculaPeq.setMaximumSize(new Dimension(Integer.MAX_VALUE, cuadricula.getPreferredSize().height));
    }

    /** Una fila de botones: todos iguales si caben; si no, cada uno con lo que necesita y el resto repartido. */
    static final class FilaPareja implements LayoutManager {
        private final int hueco;
        FilaPareja(int hueco) { this.hueco = hueco; }
        @Override public void addLayoutComponent(String n, Component c) { }
        @Override public void removeLayoutComponent(Component c) { }
        private Dimension medir(Container c) {
            int w = 0, h = 0;
            for (Component k : c.getComponents()) { Dimension d = k.getPreferredSize(); w += d.width + hueco; h = Math.max(h, d.height); }
            return new Dimension(Math.max(0, w - hueco), h);
        }
        @Override public Dimension preferredLayoutSize(Container c) { return medir(c); }
        @Override public Dimension minimumLayoutSize(Container c) { return medir(c); }
        @Override public void layoutContainer(Container c) {
            Component[] cs = c.getComponents();
            int n = cs.length, libre = c.getWidth() - hueco * (n - 1), max = 0, suma = 0;
            if (n == 0) return;
            for (Component k : cs) { int w = k.getPreferredSize().width; max = Math.max(max, w); suma += w; }
            boolean iguales = max * n <= libre;
            double x = 0, extra = iguales ? 0 : (libre - suma) / (double) n;
            for (Component k : cs) {
                double w = iguales ? libre / (double) n : k.getPreferredSize().width + extra;
                int a = (int) Math.round(x), b = (int) Math.round(x + w);
                k.setBounds(a, 0, Math.max(1, b - a), c.getHeight());
                x += w + hueco;
            }
        }
    }

    private static final class GrupoVfo extends JPanel {
        private boolean seVe = true;
        GrupoVfo(JComponent... cs) {
            setOpaque(false);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            for (JComponent c : cs) { c.setAlignmentX(Component.LEFT_ALIGNMENT); add(c); }
        }
        void ver(boolean si) {
            if (seVe == si) return;
            seVe = si;
            if (getParent() != null) getParent().repaint();
        }
        @Override public void paint(Graphics g) { if (seVe) super.paint(g); }
        @Override public boolean isOptimizedDrawingEnabled() { return seVe; }
        @Override public boolean contains(int x, int y) { return seVe && super.contains(x, y); }   // escondido: ni clics ni ayudas
    }

    private JComboBox<String> cbBandaPeq, cbModoPeq;
    private boolean sincronizandoPeq = false;
        private boolean ultimoCatVisto = true;
    private JSpinner spOffsetRit;
    private boolean actualizandoOffsetDesdeEmisora = false;
    private volatile long ultimoCambioOffsetMs = 0;

    private PantallaVfo.LineaAcoplador lblAcoplador, lblAcopladorOtro;

    /** La línea del acoplador: el ajuste guardado más cercano a la frecuencia de TX (o nada). 2.46: también la del otro VFO. */
    private void refrescarLineaAcoplador() {
        String[] t = null, t2 = null;
        try { t = MisAntenas.lineaPantalla(app, herciosDeCampo(app.txtFreqTx)); } catch (Exception ignored) { }
        try { if (otraHz > 0) t2 = MisAntenas.lineaPantalla(app, otraHz); } catch (Exception ignored) { }
        if (lblAcoplador != null) lblAcoplador.poner(t);
        if (lblAcopladorOtro != null) lblAcopladorOtro.poner(t2);
    }

    /** Utilidades (canales de CB, bandas): pone esa frecuencia en el contacto y, con CAT, en la emisora. */
    void irAFrecuencia(long hz) {
        irAFrecuenciaDesdeCascada(hz);
        ajustarBandaYModo(hz, true);
    }

    void refrescarFrontal() {
        if (app.cbBanda == null || app.cbModo == null) return;
        refrescarCanalesCB();
        refrescarLineaAcoplador();
        if (lblModeloEmisora != null) {
            String m = !app.catConectado ? "" : (modeloRig == null || modeloRig.isEmpty() || "NONE".equalsIgnoreCase(modeloRig.trim()) ? "" : modeloRig);
            if (m.startsWith("TS") || m.startsWith("TH")) m = "Kenwood " + m;
            else if (m.startsWith("FT")) m = "Yaesu " + m;
            else if (m.startsWith("IC")) m = "Icom " + m;
            EmisoraConfig activaLbl = emisoraActiva();
            if (activaLbl != null) m = "";   // el nombre ya está en la pestaña de la emisora
            if (!m.equals(lblModeloEmisora.getText())) lblModeloEmisora.setText(m);
        }
        String banda = app.cbBanda.getSelectedItem() == null ? "" : app.cbBanda.getSelectedItem().toString();
        String modo = app.cbModo.getSelectedItem() == null ? "" : app.cbModo.getSelectedItem().toString();
        if (cbBandaPeq != null && !cbBandaPeq.isPopupVisible() && !cbModoPeq.isPopupVisible()) {   // pantalla pequeña: los desplegables siguen a la emisora
            sincronizandoPeq = true;
            try {
                if (!banda.equals(cbBandaPeq.getSelectedItem())) cbBandaPeq.setSelectedItem(banda);
                if (!modo.equals(cbModoPeq.getSelectedItem())) cbModoPeq.setSelectedItem(modo);
            } finally { sincronizandoPeq = false; }
        }
        for (Map.Entry<String, AbstractButton> en : botonesBanda.entrySet()) {
            en.getValue().setSelected(en.getKey().equals(banda));
            en.getValue().setEnabled(comboContiene(app.cbBanda, en.getKey()));
        }
        boolean conSuModo = rotuloDeDatos().isEmpty();   // 2.51: en datos no se enciende el último de fonía
        for (Map.Entry<String, AbstractButton> en : botonesModo.entrySet()) {
            en.getValue().setSelected(conSuModo && en.getKey().equals(modo));
            en.getValue().setEnabled(comboContiene(app.cbModo, en.getKey()));
        }
        if (grupoVfo != null) grupoVfo.ver(app.catConectado || reconectandoCat);   // 2.43
        if (grupoRit != null) grupoRit.ver(app.catConectado || reconectandoCat);
        if (ultimoCatVisto != app.catConectado) {
            ultimoCatVisto = app.catConectado;
            if (!reconectandoCat) rehacerPestanasEmisora();   // las pestañas de emisora solo con el CAT conectado
            for (JComponent c : controlesSoloCat) c.setEnabled(app.catConectado);
            if (panelFtx1) refrescarFmFtx1();   // 2.65: el repetidor y el subtono, solo en FM
            todoModo.habilitar(app.catConectado);
            if (!app.catConectado) {
                lblCtrlEstado.setText(" ");
                otraHz = 0;
                otroModo = "";
                vfoSabido = false;
                if (tgSplit != null) tgSplit.setSelected(false);
                if (tgRit != null) tgRit.setSelected(false);
                if (tgXit != null) tgXit.setSelected(false);
                modeloRig = null;
            }
        }
        if (pantallaVfo != null) pantallaVfo.refrescar();   // 2.46
    }

    static boolean comboContiene(JComboBox<String> combo, String valor) {
        for (int k = 0; k < combo.getItemCount(); k++) if (valor.equals(combo.getItemAt(k))) return true;
        return false;
    }

    // ======================= CANALES DE BANDA CIUDADANA =======================
    /** Los 40 canales (CEPT/FCC). Ojo: el 23 va por encima del 24 y el 25. */
    private static final int[] CANALES_CB_HZ = {
            26_965_000, 26_975_000, 26_985_000, 27_005_000, 27_015_000, 27_025_000, 27_035_000, 27_055_000,
            27_065_000, 27_075_000, 27_085_000, 27_105_000, 27_115_000, 27_125_000, 27_135_000, 27_155_000,
            27_165_000, 27_175_000, 27_185_000, 27_205_000, 27_215_000, 27_225_000, 27_255_000, 27_235_000,
            27_245_000, 27_265_000, 27_275_000, 27_285_000, 27_295_000, 27_305_000, 27_315_000, 27_325_000,
            27_335_000, 27_345_000, 27_355_000, 27_365_000, 27_375_000, 27_385_000, 27_395_000, 27_405_000};

    private JPanel panelCanalLcd;
    private JLabel lblCanalLcd;
    private final JButton[] botonesCanal = new JButton[40];
    private JToggleButton tabCanales, tabMapa;
    private CardLayout cartasDerecha;
    private JPanel contenidoDerecha;
    /** Altura de la zona de la derecha (mapa, canales CB) en el LOG: la misma en todas las actividades. */
    int alturaZonaDerecha = leerAlturaZonaDerecha();

    private static int leerAlturaZonaDerecha() {
        try { int h = Integer.parseInt(LibroGuardiaUI.ConfigApp.get("ALTURA_ZONA_DERECHA_246", "0")); return h > 150 && h < 650 ? h : 0; } catch (Exception e) { return 0; }
    }
    private boolean estabaEnCB = false;

    /** Número de canal (1..40) de una frecuencia, o 0 si no es de ningún canal. */
    static int canalCb(long hz) { return canalDeFrecuencia(hz); }
    static long[] canalesCb() { return java.util.Arrays.stream(CANALES_CB_HZ).asLongStream().toArray(); }
    private static int canalDeFrecuencia(long hz) {
        for (int k = 0; k < CANALES_CB_HZ.length; k++) if (Math.abs(CANALES_CB_HZ[k] - hz) <= 1000) return k + 1;
        return 0;
    }

    boolean esBandaCB() {
        return app.cbBanda != null && "CB".equalsIgnoreCase(String.valueOf(app.cbBanda.getSelectedItem()));
    }

    // ---- Cascada: botón, panel y ajustes ----
    LibroGuardiaUI.PanelCascada panelCascada;
    private LibroGuardiaUI.LectorRtlTcp lectorCascada;
    JToggleButton btnCascada;
    private String textoFiCascada;
    private final java.util.concurrent.ConcurrentLinkedQueue<float[]> colaLineasCascada = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private long ultimaLineaNs = 0;
    private long ultimoCentroCascada = 0;
    // ---- Fuente de la cascada según la emisora en uso: RTL-SDR (FI) o audio (emisoras sin FI, como la FT-891) ----
    private CascadaAudio cascadaAudio;
    /** 2.42: para el registro: de dónde sale la cascada ahora mismo. */
    String cascadaParaRegistro() {
        if (panelCascada == null || !panelCascada.isVisible()) return "cerrada";
        return fuenteEnMarcha == null ? "abierta, sin fuente" : fuenteEnMarcha.replaceFirst("\\|.*", "");
    }

    private String fuenteEnMarcha = null;   // qué fuente está funcionando ahora ("SDR" o "AUDIO|entrada")
    private static final Map<String, String> cacheFuente = new java.util.concurrent.ConcurrentHashMap<>();

    private static String claveCascada(EmisoraConfig e) { return e.nombre.toUpperCase().replaceAll("[^A-Z0-9]", "_"); }
    /**
     * Lo que se ha elegido para esta emisora: "AUTO", "RTL" (el RTL-SDR siempre), "AUDIO" o "EMISORA".
     * 2.27: lo de siempre ("SDR", que era lo que venía puesto) pasa a ser AUTOMÁTICO: emisora → SDR → audio.
     */
    static String fuenteElegida(EmisoraConfig e) {
        if (e == null) return "AUTO";
        String prueba = fuentePrueba.get(claveCascada(e));   // 2.29: lo que se está probando en Configurar cascada
        if (prueba != null) return prueba;
        String f = cacheFuente.computeIfAbsent("F" + claveCascada(e), k -> LibroGuardiaUI.ConfigApp.get("CASCADA_FUENTE_" + claveCascada(e), "AUTO"));
        return "SDR".equals(f) ? "AUTO" : f;
    }

    /** 2.29: mientras está abierta Configurar cascada, lo que se elige se ve al momento (si se cancela, vuelve lo de antes). */
    private static final java.util.Map<String, String> fuentePrueba = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<String, String> entradaPrueba = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile String rtlPrueba = null;
    private volatile long ultimaParadaRtlMs = 0;

    /**
     * 2.29: a qué emisora va conectado el RTL-SDR (su FI): "" = sin elegir (como antes: a todas), "-" = a ninguna,
     * o la clave de esa emisora. En automático, el RTL-SDR solo se usa con ella (antes la FT-891 cogía el RTL-SDR de la TS-870).
     */
    static String rtlDe() {
        if (rtlPrueba != null) return rtlPrueba;
        return cacheFuente.computeIfAbsent("RTLDE", k -> LibroGuardiaUI.ConfigApp.get("CASCADA_RTL_EMISORA", ""));
    }

    private static String nombreDeClave(String clave) {
        for (EmisoraConfig x : cargarEmisoras()) if (claveCascada(x).equals(clave)) return x.nombre;
        return "otra emisora";
    }

    /** 2.29: por qué el automático usa el audio de esta emisora. */
    private String motivoAudio(EmisoraConfig e) {
        String rtl = rtlDe();
        String m = !rtl.isEmpty() && !rtl.equals(claveCascada(e)) ? ("-".equals(rtl) ? "sin RTL-SDR" : "el RTL-SDR va a la " + nombreDeClave(rtl))
                : motivoSinSdr.isBlank() ? "no hay RTL-SDR" : motivoSinSdr;
        return (sinEspectro.contains(claveCascada(e)) ? "la emisora no manda su espectro y " : "") + m;
    }

    /** 2.27: emisoras (por su clave) en las que el RTL-SDR no se ha podido abrir desde que se abrió la cascada. */
    private final java.util.Set<String> sinSdr = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** 2.27: emisoras que, en automático, no han mandado su espectro en 12 s (se pasa al RTL-SDR o al audio). */
    private final java.util.Set<String> sinEspectro = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** 2.27: desde cuándo se está pidiendo el espectro con el CAT conectado (0 = no se pide). */
    private volatile long espectroDesdeMs = 0;
    /** 2.27: por qué el automático no usa el RTL-SDR (para el pie de la cascada). */
    private volatile String motivoSinSdr = "";

    /**
     * La fuente que se usa de verdad: "SDR", "AUDIO" o "EMISORA".
     * Automático (2.27): 1) el espectro de la propia emisora, si lo tiene y va por el CAT directo;
     * 2) el RTL-SDR; 3) si no hay RTL-SDR (o no se abre), el audio de la emisora.
     */
    String fuenteCascada(EmisoraConfig e) {
        String f = fuenteElegida(e);
        if ("RTL".equals(f)) return "SDR";
        if (!"AUTO".equals(f)) return f;
        if (e == null) return "SDR";
        if (RigDirecto.tieneEspectro(e.modelo) && e.directa() && !sinEspectro.contains(claveCascada(e))) return "EMISORA";
        String rtl = rtlDe();   // 2.29: el RTL-SDR es de UNA emisora (va a su FI): las demás, su audio
        if (!rtl.isEmpty() && !rtl.equals(claveCascada(e))) return "AUDIO";
        return sinSdr.contains(claveCascada(e)) ? "AUDIO" : "SDR";
    }

    /** 2.27: la entrada de la cascada de audio: la elegida aquí a propósito o, si no, la del audio de la emisora (Mi Estación → Audio). */
    private String entradaUsada(EmisoraConfig e) {
        String ent = e == null ? null : entradaPrueba.get(claveCascada(e));   // 2.29: la que se está probando
        if (ent == null) ent = entradaCascada(e);
        return ent.isBlank() ? AudioEmisora.entradaDe(e) : ent;
    }

    /** 2.27: texto corto para el pie: qué ha elegido el automático y por qué. */
    private String notaAuto(EmisoraConfig e) {
        if (e == null || !"AUTO".equals(fuenteElegida(e))) return "";
        String f = fuenteCascada(e);
        if ("EMISORA".equals(f)) return " · automático";
        if ("AUDIO".equals(f)) return " · automático: " + motivoAudio(e) + ", se usa el audio";
        if (sinEspectro.contains(claveCascada(e))) return " · automático: la " + e.modelo + " no manda su espectro (mira su menú), se usa el RTL-SDR";
        if (RigDirecto.tieneEspectro(e.modelo)) return " · automático (con el CAT directo verías el espectro de la propia " + e.modelo + ")";
        return " · automático";
    }
    /** Entrada de sonido de la cascada de audio de esta emisora ("" = la de Windows por defecto). */
    static String entradaCascada(EmisoraConfig e) {
        if (e == null) return "";
        return cacheFuente.computeIfAbsent("E" + claveCascada(e), k -> LibroGuardiaUI.ConfigApp.get("CASCADA_ENTRADA_" + claveCascada(e), ""));
    }
    /** 2.25: con split (CAT directo), la frecuencia de TX de la emisora; 0 = sin split. La pone la lectura del CAT. */
    volatile long txSplitHz = 0;

    /** 2.25: la frecuencia del dial (la de recepción). Con split, TX y RX son distintas y el dial es la de RX. */
    private long dialHz() {
        return txSplitHz > 0 ? herciosDeCampo(app.txtFreqRx) : herciosDeCampo(app.txtFreqTx);
    }

    /** 2.39: ¿se ha elegido de dónde sale la cascada de esta emisora? (ya no hay «Automático») */
    static boolean cascadaConfigurada(EmisoraConfig e) {
        if (e == null) return true;   // sin emisoras en «Mis emisoras»: como antes
        String f = fuenteElegida(e);
        return "EMISORA".equals(f) || "RTL".equals(f) || "AUDIO".equals(f);
    }

    /** 2.39: FI y si sale invertida, conocidas de fábrica para algunas emisoras (solo datos comprobados). */
    static String[] fiConocida(EmisoraConfig e) {
        String m = e == null || e.modelo == null ? "" : e.modelo.toUpperCase();
        if (m.contains("TS-870") || m.contains("TS870")) return new String[]{"8830000", "1"};   // probado con el RTL-SDR V4
        return null;
    }

    /** 2.39: la FI del RTL-SDR de esta emisora (cada emisora la suya). "" = sin saber. */
    static String fiDe(EmisoraConfig e) {
        if (e == null) return LibroGuardiaUI.ConfigApp.get("CASCADA_FI", "8830000");
        String v = LibroGuardiaUI.ConfigApp.get("CASCADA_FI_" + claveCascada(e), "");
        if (!v.isBlank()) return v;
        String[] c = fiConocida(e);
        if (c != null) return c[0];
        // La que ya estaba puesta (antes había una sola FI) era la de la emisora del RTL-SDR
        String rtl = LibroGuardiaUI.ConfigApp.get("CASCADA_RTL_EMISORA", "");
        return rtl.isEmpty() || rtl.equals(claveCascada(e)) ? LibroGuardiaUI.ConfigApp.get("CASCADA_FI", "") : "";
    }

    static boolean fiInvertidaDe(EmisoraConfig e) {
        if (e == null) return "1".equals(LibroGuardiaUI.ConfigApp.get("CASCADA_INVERTIR", "1"));
        String v = LibroGuardiaUI.ConfigApp.get("CASCADA_INVERTIR_" + claveCascada(e), "");
        if (!v.isBlank()) return "1".equals(v);
        String[] c = fiConocida(e);
        if (c != null) return "1".equals(c[1]);
        return "1".equals(LibroGuardiaUI.ConfigApp.get("CASCADA_INVERTIR", "1"));
    }

    /** 2.39: el lector del RTL-SDR usa CASCADA_FI / CASCADA_INVERTIR: se ponen los de la emisora en uso. */
    private void aplicarFiDeEmisora(EmisoraConfig e) {
        if (e == null) return;
        String fi = fiDe(e).replaceAll("[^0-9]", "");
        if (!fi.isEmpty()) LibroGuardiaUI.ConfigApp.put("CASCADA_FI", fi);
        LibroGuardiaUI.ConfigApp.put("CASCADA_INVERTIR", fiInvertidaDe(e) ? "1" : "0");
        textoFiCascada = null;
    }

    private String firmaFuente(EmisoraConfig e) {
        String f = fuenteSuya(e);
        return recibido() == null || f.startsWith("AUDIO") || "EMISORA".equals(f) ? f : RECIBE;   // 2.73: el RTL-SDR está con un satélite o con SSTV: se ve eso
    }
    private String fuenteSuya(EmisoraConfig e) {
        if (!app.catConectado) return rtlSinEmisora() ? "RTLSOLO" : "NOCAT";   // 2.39: sin CAT no hay cascada (no se sabe la frecuencia); 2.72: o sale del RTL-SDR
        if (!cascadaConfigurada(e)) return "SINCONFIG";   // 2.39: hasta que no se configure, no se enseña nada
        String f = fuenteCascada(e);
        if ("EMISORA".equals(f)) return "EMISORA";   // 2.24: el espectro de la propia emisora (Icom)
        return "AUDIO".equals(f) ? "AUDIO|" + entradaUsada(e) : "SDR";
    }

    // ---- 2.73: lo que recibe el RTL-SDR (un satélite, SSTV) se ve en la cascada, y la de siempre vuelve sola al terminar ----
    private static final String RECIBE = "RECIBE";
    private EscuchaRtl mirada;      // null: la cascada es la de siempre
    private long centroMirada = 0;
    private volatile long miradaMs = 0;
    private java.util.function.Consumer<float[]> lineaRtl;

    /** Lo que está recibiendo el RTL-SDR para Satélites o SSTV; null = nada. */
    private static EscuchaRtl recibido() {
        EscuchaRtl e = EscuchaRtl.actual();
        return e != null && (EscuchaRtl.SATELITE.equals(e.para) || EscuchaRtl.SSTV.equals(e.para)) ? e : null;
    }
    /** Van a usar el RTL-SDR: la cascada de la emisora lo suelta. */
    private void soltarRtl() {
        if (!lectorCascada.activo()) return;
        lectorCascada.parar();
        ultimaParadaRtlMs = System.currentTimeMillis();
        fuenteEnMarcha = "";      // en la próxima vuelta se mira qué toca ver
    }
    /** Cada 60 ms mientras se ve lo que recibe: la frecuencia se va corriendo con el satélite. */
    private void miradaAlDia() {
        EscuchaRtl e = recibido();
        if (e == null) return;      // acaba de terminar: en la próxima vuelta vuelve la de siempre
        boolean foto = e.audio == null;      // las fotos del tiempo: una señal de más de 100 kHz
        miradaMs = System.currentTimeMillis();
        if (e != mirada) {
            mirada = e;
            centroMirada = 0;
            LibroGuardiaUI.PanelCascada.vistaHz = 0;
            panelCascada.setSoloVer(true, foto ? 0.6f : 0);
            panelCascada.setAncho(foto ? 200_000 : Math.max(30_000, LibroGuardiaUI.ConfigApp.getInt("CASCADA_ANCHO", 20) * 1000.0));
            panelCascada.reiniciar();
            CascadaRtl.Lineas l = new CascadaRtl.Lineas(panelCascada::anchoUtil, panelCascada::anchoHz, () -> LibroGuardiaUI.PanelCascada.vistaHz, lineaRtl);
            e.mirar((iq, n) -> { if (System.currentTimeMillis() - miradaMs < 1000) l.muestras(iq, n); });      // sin verse, no gasta
            System.out.println("[Cascada] Enseña lo que recibe el RTL-SDR: " + (e.sat == null ? "SSTV" : e.sat.nombre()));
        }
        double hz = e.ahora();
        if (Math.abs(hz - centroMirada) >= panelCascada.anchoHz() / panelCascada.anchoUtil()) centroMirada = Math.round(hz);      // de punto en punto
        panelCascada.setCentro(centroMirada);
        panelCascada.setModo(foto ? "LRPT" : e.modo);
        if (!e.texto().isEmpty()) panelCascada.setAviso(e.texto());
        panelCascada.setPie("RTL-SDR · " + (e.sat == null ? "SSTV" : e.sat.nombre()) + " · ±" + (int) (panelCascada.anchoHz() / 2000) + " kHz · la cascada de siempre vuelve al terminar");
    }
    /** La cascada vuelve a ser la de siempre, con su ancho. */
    private void dejarDeMirar() {
        if (mirada == null && !enRadio) return;
        if (mirada != null) {
            mirada.mirar(null);
            mirada = null;
            ultimaParadaRtlMs = System.currentTimeMillis();
        }
        enRadio = false;
        panelCascada.setSoloVer(false, 0);
        panelCascada.setAncho(anchoGuardado() * 1000.0);
    }

    // ---- 2.75: con el RTL-SDR la cascada se puede alejar mucho más, hasta 2 MHz; ese ancho se guarda aparte, para no cambiar el de las demás
    static final String C_ANCHO_RTL = "RTL_ANCHO", C_ANCHO_FM = "RTL_ANCHO_FM";
    private static final int[] ANCHOS = {4, 6, 10, 20, 30, 50, 60, 80}, ANCHOS_RTL = {4, 6, 10, 20, 30, 50, 80, 120, 200, 400, 800, 1200, 2000}, ANCHOS_FM = {100, 200, 400, 800, 1200, 2000},
            ANCHOS_RECIBE = {10, 20, 30, 50, 80, 120, 200};
    private boolean conElRtl() { return "SDR".equals(fuenteEnMarcha) || "RTLSOLO".equals(fuenteEnMarcha); }
    /** En kHz. */
    private int anchoGuardado() {
        if (enRadio) return LibroGuardiaUI.ConfigApp.getInt(C_ANCHO_FM, 2000);
        int a = LibroGuardiaUI.ConfigApp.getInt("CASCADA_ANCHO", 20);
        return conElRtl() ? LibroGuardiaUI.ConfigApp.getInt(C_ANCHO_RTL, a) : a;
    }
    private void guardarAncho(int khz) {
        if (enRadio) { LibroGuardiaUI.ConfigApp.putInt(C_ANCHO_FM, khz); return; }
        if (conElRtl()) LibroGuardiaUI.ConfigApp.putInt(C_ANCHO_RTL, khz);
        if (khz <= 80) LibroGuardiaUI.ConfigApp.putInt("CASCADA_ANCHO", khz);
    }

    // ---- 2.72: la cascada con el RTL-SDR sin tener conectada la emisora ----
    private CascadaRtl cascadaRtl;
    private String estadoRtl = "";
    /** 2.74: entre las emisoras de radio de FM (87,5 a 108 MHz): la cascada se ve ancha, para que quepan, y se va de una en una. */
    private boolean enRadio = false;
    /** La última frecuencia puesta con el ratón (pinchando en la cascada, con la rueda o con el dial). */
    private volatile long hzRaton = -1;

    /** ¿Se ha elegido ver la cascada con el RTL-SDR cuando no haya emisora conectada? */
    static boolean rtlSinEmisora() { return "SI".equals(cacheFuente.computeIfAbsent("RTLSOLO", k -> LibroGuardiaUI.ConfigApp.get(CascadaRtl.C_SIN_EMISORA, "NO"))); }

    /** La salida de FI en la que va el RTL-SDR: la de la emisora en uso si su cascada sale de él; si no, la de la emisora que lo tenga puesto. */
    static CascadaRtl.Fi fiDelRtl() {
        EmisoraConfig e = emisoraActiva();
        if (e == null || !"RTL".equals(fuenteElegida(e))) for (EmisoraConfig x : cargarEmisoras()) if ("RTL".equals(fuenteElegida(x))) { e = x; break; }
        String f = fiDe(e).replaceAll("[^0-9]", "");
        return new CascadaRtl.Fi(e == null ? "la emisora" : e.nombre, f.isEmpty() ? 0 : Long.parseLong(f), fiInvertidaDe(e));
    }

    /** Han cambiado los ajustes del RTL-SDR (Mi Estación → RTL-SDR): la cascada, si se está viendo, con lo nuevo. */
    void ajustesRtlCambiados(boolean verla) {
        cacheFuente.clear();
        if (panelCascada == null) return;
        if (cascadaRtl.parar()) ultimaParadaRtlMs = System.currentTimeMillis();
        cascadaRtl.olvidarOir();   // 2.74
        if (verla && !app.catConectado && !panelCascada.isVisible()) { btnCascada.setSelected(true); alternarCascada(true); }
        else if (panelCascada.isVisible() && !app.catConectado) arrancarFuenteCascada();
    }

    /** 2.74: seguir oyendo en la cascada la emisora de radio que se ha encontrado al probar el RTL-SDR; si hay un contacto a medias, no se toca su frecuencia. */
    void seguirOyendo(long hz) { if (!app.catConectado && app.txtIndicativo.getText().isBlank()) ponerFrecuenciaDial(hz); }

    /** Desde el aviso de la cascada: verla con el RTL-SDR. La primera vez hay que decir a qué va enchufado. */
    private void cascadaSinEmisora() {
        if (CascadaRtl.donde().isEmpty()) {
            Object[] op = {"A su antena", "A la emisora (salida FI)", "Cancelar"};
            int r = JOptionPane.showOptionDialog(app, "¿A qué va enchufado el RTL-SDR?", "Cascada con el RTL-SDR", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, op, op[0]);
            if (r != 0 && r != 1) return;
            LibroGuardiaUI.ConfigApp.put(CascadaRtl.C_DONDE, r == 0 ? CascadaRtl.ANTENA : CascadaRtl.FI);
        }
        LibroGuardiaUI.ConfigApp.put(CascadaRtl.C_SIN_EMISORA, "SI");
        ajustesRtlCambiados(true);
    }

    /** Cada 60 ms con la cascada sin emisora: la frecuencia y el modo que haya en Bitácora, y lo que pasa con el RTL-SDR. */
    private void cascadaRtlAlDia() {
        long hz = dialHz();
        if (hz <= 0) {      // sin nada escrito: donde se quedó, o el principio de la banda
            long ultima = 0;
            try { ultima = Long.parseLong(LibroGuardiaUI.ConfigApp.get(CascadaRtl.C_HZ, "0")); } catch (NumberFormatException sinFrecuencia) { }
            Integer inicio = INICIO_BANDA_HZ.get(String.valueOf(app.cbBanda.getSelectedItem()));
            ponerFrecuenciaDial(ultima > 0 ? ultima : inicio != null ? inicio : 7_100_000);
            hz = dialHz();
            if (hz <= 0) return;
        }
        boolean radio = AudioRtl.deRadio(hz) && !cascadaRtl.enFi();
        if (radio != enRadio) {
            enRadio = radio;
            panelCascada.setSoloVer(false, radio ? 1.5f : 0);
            panelCascada.setAncho(anchoGuardado() * 1000.0);
            panelCascada.reiniciar();
            colaLineasCascada.clear();
        }
        if (ultimoCentroCascada > 0 && Math.abs(hz - ultimoCentroCascada) > panelCascada.anchoHz() * 0.10) colaLineasCascada.clear();
        ultimoCentroCascada = hz;
        panelCascada.setCentro(hz);
        String modo = modoDeCascada();
        panelCascada.setModo(radio ? AudioRtl.RADIO : modo);
        int ajuste = cascadaRtl.enFi() ? ajusteCascada(modo) : 0;
        cascadaRtl.otroAncho();
        cascadaRtl.poner(hz, modo, ajuste, hz == hzRaton);
        EscuchaRtl otro = cascadaRtl.activa() ? null : EscuchaRtl.actual();      // 2.73: la prueba de Mi Estación → RTL-SDR; con un satélite o SSTV, se ve lo que reciben
        String ahora = cascadaRtl.activa() ? "SI|" + cascadaRtl.texto() : otro != null ? otro.para : "MAL|" + cascadaRtl.fallo();
        if (!cascadaRtl.activa() && otro == null && cascadaRtl.fallo().isEmpty()) {      // libre: empieza (o vuelve a empezar, si lo ha dejado quien lo tenía)
            cascadaRtl.arrancar(hz, modo, ajusteFi(modo));
            estadoRtl = "";
            return;
        }
        if (!ahora.equals(estadoRtl)) {
            estadoRtl = ahora;
            panelCascada.setOir(cascadaRtl.activa() && cascadaRtl.texto().isEmpty() ? cascadaRtl.oir() : null, cascadaRtl::oir);
            if (cascadaRtl.activa()) { panelCascada.setBotonesAviso(null, null, null, null); if (!cascadaRtl.texto().isEmpty()) panelCascada.setAviso(cascadaRtl.texto()); }
            else if (otro != null) {
                colaLineasCascada.clear();   // las que quedaban por pintar quitarían el aviso
                panelCascada.reiniciar();
                panelCascada.setAviso(loUsa(otro));
                panelCascada.setBotonesAviso(null, null, null, null);
            } else {
                colaLineasCascada.clear();
                panelCascada.reiniciar();
                panelCascada.setAviso(cascadaRtl.fallo());
                panelCascada.setBotonesAviso("Probar otra vez", () -> { cascadaRtl.olvidarFallo(); estadoRtl = ""; }, "RTL-SDR…", () -> VentanaRtl.abrir(app, app));
            }
        }
        if (cascadaRtl.activa() && System.currentTimeMillis() - guardadaRtlMs > 5000 && hz != guardadaRtlHz) {
            guardadaRtlMs = System.currentTimeMillis();
            LibroGuardiaUI.ConfigApp.put(CascadaRtl.C_HZ, "" + (guardadaRtlHz = hz));
        }
        CascadaRtl.Fi fi = cascadaRtl.fi();
        double s = cascadaRtl.senal();
        panelCascada.setPie("RTL-SDR, sin emisora · " + panelCascada.mitad() + (enRadio ? " · emisoras de radio FM" : "")
                + (cascadaRtl.oir() && cascadaRtl.mudo() ? " · no se pueden abrir los altavoces: elige otros en Mi Estación → RTL-SDR" : cascadaRtl.oir() && s > 5 ? " · señal " + Math.round(s) + " dB" : "")
                + (fi == null ? "" : " · FI de la " + fi.emisora() + ": la escala es la de la frecuencia que pongas en Bitácora"));
    }
    /** 2.75: «Se está probando el RTL-SDR», «El RTL-SDR lo está usando RADIO». */
    private static String loUsa(EscuchaRtl e) { return EscuchaRtl.PRUEBA.equals(e.para) ? "Se está probando el RTL-SDR" : "El RTL-SDR lo está usando " + e.quien(); }
    private long guardadaRtlMs = 0, guardadaRtlHz = 0;
    private int ajusteFi(String modo) { return CascadaRtl.FI.equals(CascadaRtl.donde()) ? ajusteCascada(modo) : 0; }

    // ---- 2.24: cascada con el espectro de la propia emisora Icom (CI-V 27 00, por el CAT directo) ----
    private volatile long espectroPedidoMs = 0;
    private volatile EspectroIcom.Espectro ultimoEspectro = null;
    /** 2.25: el SPAN que se ha mandado a la emisora (0 = ninguno todavía: se manda al abrir la cascada y al conectar el CAT). */
    private volatile long spanMandado = 0;

    /** ¿Se puede pedir el espectro a la emisora en uso? (Icom por el CAT directo, ya conectado) */
    private boolean espectroPosible(EmisoraConfig em) {
        return em != null && app.catConectado && em.directa()
                && (RigDirecto.familia(em.modelo) == RigDirecto.Familia.ICOM || esTs890(em));
    }

    /** 2.27: la Kenwood TS-890S manda su bandscope por el CAT (DD0 5 → DD4). */
    private static boolean esTs890(EmisoraConfig em) {
        return em != null && em.modelo.contains("TS-890") && RigDirecto.familia(em.modelo) == RigDirecto.Familia.KENWOOD;
    }

    /** Pide a la emisora que mande su espectro (se repite si deja de llegar). */
    private void pedirEspectroEmisora() {
        EmisoraConfig em = emisoraActiva();
        espectroPedidoMs = System.currentTimeMillis();
        if (!espectroPosible(em)) return;
        if (esTs890(em)) {   // 2.27: «DD05;» = bandscope por COM/USB, sin el AI (unas 3 veces por segundo)
            ordenesCat.add(rig -> rig.orden("DD05;"));
            System.out.println("[Cascada] Espectro de la emisora pedido a " + em.modelo + " (DD05, " + em.baudios + " baudios)");
            return;
        }
        byte[][] tramas = EspectroIcom.encender(direccionCiv(em.modelo));
        ordenesCat.add(rig -> { for (byte[] t : tramas) rig.ordenBytes(t); });
        System.out.println("[Cascada] Espectro de la emisora pedido a " + em.modelo + String.format(" (CI-V %02Xh, %d baudios)", direccionCiv(em.modelo), em.baudios));
    }

    /** Deja de recibir el espectro de la emisora (y le dice que deje de mandarlo). */
    private void pararEspectroEmisora() {
        if (EspectroIcom.oyente == null) return;
        EspectroIcom.oyente = null;
        ultimoEspectro = null;
        EmisoraConfig em = emisoraActiva();
        if (espectroPosible(em)) {
            if (esTs890(em)) ordenesCat.add(rig -> rig.orden("DD00;"));
            else {
                byte[] t = EspectroIcom.apagar(direccionCiv(em.modelo));
                ordenesCat.add(rig -> rig.ordenBytes(t));
            }
        }
        System.out.println("[Cascada] Espectro de la emisora parado (" + EspectroIcom.tramasRecibidas + " tramas recibidas)");
    }

    /** Coloca el espectro de la emisora en su sitio de la cascada, alrededor del dial (como la del RTL-SDR). */
    private float[] lineaEspectroEnBanda(EspectroIcom.Espectro e) {
        int w = panelCascada.anchoUtil();
        float[] linea = new float[w];
        if (e.valores.length == 0) return linea;
        double ancho = panelCascada.anchoHz();
        long dial = dialHz();
        if (dial <= 0) dial = (e.desde + e.hasta) / 2;
        double vista = panelCascada.vista();
        int[] v = e.valores;
        double hzPunto = (e.hasta - e.desde) / (double) v.length;
        int[] orden = v.clone();
        java.util.Arrays.sort(orden);
        float fondo = orden[(int) (orden.length * 0.3)] * e.dbPorPunto - 6f;   // fuera de lo que manda la emisora: por debajo del ruido
        for (int x = 0; x < w; x++) {
            double hz = dial + vista + (x + 0.5 - w / 2.0) * ancho / w;
            double k = (hz - e.desde) / hzPunto - 0.5;
            if (k < -0.5 || k > v.length - 0.5) { linea[x] = fondo; continue; }
            int k0 = Math.max(0, Math.min(v.length - 1, (int) Math.floor(k))), k1 = Math.min(v.length - 1, k0 + 1);
            double t = Math.max(0, Math.min(1, k - k0));
            linea[x] = (float) ((v[k0] * (1 - t) + v[k1] * t) * e.dbPorPunto);
        }
        return linea;
    }
    /** La IC-7300 manda de 0 a 160 por su pantalla: se toma como medio dB por punto. */
    private static final float DB_POR_PUNTO = 0.5f;

    /** Arranca la fuente de la cascada que toca a la emisora en uso (y para la otra). */
    private void arrancarFuenteCascada() {
        EmisoraConfig em = emisoraActiva();
        String firma = firmaFuente(em);
        fuenteEnMarcha = firma;
        colaLineasCascada.clear();
        panelCascada.setOir(null, null);
        dejarDeMirar();   // 2.73
        if (!RECIBE.equals(firma) && panelCascada.anchoHz() != anchoGuardado() * 1000.0) panelCascada.setAncho(anchoGuardado() * 1000.0);   // 2.75: el de esta fuente
        if (!firma.startsWith("AUDIO")) panelCascada.setVentanaAudio(null);   // 2.46: el audio llena todo el ancho; las demás, con el suyo
        if (!"RTLSOLO".equals(firma) && cascadaRtl.parar()) ultimaParadaRtlMs = System.currentTimeMillis();
        if (RECIBE.equals(firma)) {   // 2.73: lo lleva miradaAlDia()
            lectorCascada.parar();
            pararEspectroEmisora();
            panelCascada.setBotonesAviso(null, null, null, null);
            panelCascada.setAviso("Conectando con el RTL-SDR…");
            miradaAlDia();
            return;
        }
        if ("RTLSOLO".equals(firma)) {   // 2.72: sin emisora, con el RTL-SDR: lo lleva cascadaRtlAlDia()
            if (lectorCascada.activo()) lectorCascada.parar();
            pararEspectroEmisora();
            panelCascada.reiniciar();
            panelCascada.setBotonesAviso(null, null, null, null);
            panelCascada.setAviso("Conectando con el RTL-SDR…");
            cascadaRtl.olvidarFallo();
            estadoRtl = "";
            return;
        }
        if ("NOCAT".equals(firma) || "SINCONFIG".equals(firma)) {   // 2.39: no se enseña nada; aviso y botón
            lectorCascada.parar();
            pararEspectroEmisora();
            panelCascada.reiniciar();
            panelCascada.setPie("");
            if ("NOCAT".equals(firma)) {
                panelCascada.setAviso("Conecta la emisora para ver la cascada");
                panelCascada.setBotonesAviso("Conectar CAT", app::pulsarConectarCat, "Verla con un RTL-SDR", this::cascadaSinEmisora);   // 2.72
            } else {
                panelCascada.setAviso("Configura la cascada de la " + (em == null ? "emisora" : em.nombre));
                panelCascada.setBotonAviso("Configurar", () -> abrirDialogoCascada(true));
            }
            return;
        }
        panelCascada.setBotonAviso(null, null);
        if (em != null && "AUTO".equals(fuenteElegida(em))) {   // 2.27: se dice qué ha elegido el automático
            String que = "EMISORA".equals(firma) ? "el espectro de la propia " + em.modelo
                    : firma.startsWith("AUDIO") ? "el audio de la emisora (" + motivoAudio(em) + ")" : "el RTL-SDR";
            app.lblEstado.setText("Cascada automática: " + que);
            System.out.println("[Cascada] Automático (" + em.modelo + "): " + que);
        }
        if (!"EMISORA".equals(firma)) pararEspectroEmisora();
        if (lectorCascada.activo() && !"SDR".equals(firma)) ultimaParadaRtlMs = System.currentTimeMillis();   // 2.29
        if ("EMISORA".equals(firma)) {
            lectorCascada.parar();
            panelCascada.reiniciar();
            spanMandado = 0;
            EspectroIcom.oyente = esp -> {
                ultimoEspectro = esp;
                SwingUtilities.invokeLater(() -> {
                    if (!"EMISORA".equals(fuenteEnMarcha)) return;
                    if (esp.fueraDeRango) { panelCascada.setAviso("La emisora dice que su espectro está fuera de rango"); return; }
                    panelCascada.nuevaLinea(lineaEspectroEnBanda(esp));
                });
            };
            if (!espectroPosible(em)) panelCascada.setAviso(em != null && em.directa()
                    ? "Conecta el CAT para ver el espectro de la " + em.modelo
                    : "El espectro de la emisora necesita el CAT directo (sin OmniRig): Mi Estación → Mis emisoras");
            else panelCascada.setAviso("Esperando el espectro de la " + em.modelo + "…");
            pedirEspectroEmisora();
        } else if (firma.startsWith("AUDIO")) {
            lectorCascada.parar();
            panelCascada.reiniciar();
            panelCascada.setAviso(cascadaAudio.activo() ? "Esperando sonido de la emisora…" : "Abriendo la entrada de sonido…");
            if (!cascadaAudio.activo()) audioAbierto = null;   // si estaba en pausa por un fallo, se vuelve a probar ya
            vigilarAudio();
        } else if (EscuchaRtl.actual() != null) {   // 2.69: lo está usando otro; 2.73: la prueba de Mi Estación → RTL-SDR; 2.75: o RADIO o AVIONES
            panelCascada.reiniciar();
            panelCascada.setAviso(loUsa(EscuchaRtl.actual()));
            panelCascada.setBotonAviso("Pararlo y ver la cascada", () -> {
                EscuchaRtl.parar("");
                ultimaParadaRtlMs = System.currentTimeMillis();
                if (panelCascada.isVisible()) arrancarFuenteCascada();
            });
        } else {
            panelCascada.reiniciar();
            panelCascada.setAviso("Conectando con el RTL-SDR…");
            aplicarFiDeEmisora(em);   // 2.39: la FI de esta emisora
            long espera = 1500 - (System.currentTimeMillis() - ultimaParadaRtlMs);   // 2.29: el RTL-SDR tarda un poco en soltarse
            if (espera > 0) {
                javax.swing.Timer t = new javax.swing.Timer((int) espera, ev -> {
                    ((javax.swing.Timer) ev.getSource()).stop();
                    if (panelCascada.isVisible() && "SDR".equals(fuenteEnMarcha) && !lectorCascada.activo() && EscuchaRtl.actual() == null) lectorCascada.arrancar();
                });
                t.start();
            } else lectorCascada.arrancar();
        }
    }

    /** Crea el panel de la cascada (oculto hasta que se pulsa el botón "Cascada"). */
    final Barrido barrido = new Barrido(this);   // 2.49
    final YaesuTodoModo todoModo = new YaesuTodoModo(this);   // 2.49: la pestaña de las FT-817, 818, 857 y 897
    LibroGuardiaUI.PanelCascada crearCascada() {
        panelCascada = new LibroGuardiaUI.PanelCascada();
        panelCascada.barrido = barrido;
        new javax.swing.Timer(200, e -> { if (panelCascada.isShowing()) barrido.alDia(); }).start();
        panelCascada.setAncho(LibroGuardiaUI.ConfigApp.getInt("CASCADA_ANCHO", 20) * 1000.0);
        panelCascada.alPinchar = this::irAFrecuenciaDesdeCascada;
        panelCascada.alDerecho = this::menuCalibrarCascada;
        // Rueda encima de la cascada: como el dial (cada clic, 10 pasos: 100 Hz en SSB y CW; en CB, un canal)
        panelCascada.alRueda = giro -> moverDial(giro * 10);
        // Ctrl + rueda: acercar o alejar
        panelCascada.alZoom = giro -> {
            // 2.73: lo que recibe el RTL-SDR (un satélite, SSTV) no cambia el ancho de la cascada de siempre; 4 y 6 kHz: para ver de cerca la cascada de audio
            int[] anchos = mirada != null ? ANCHOS_RECIBE : enRadio ? ANCHOS_FM : conElRtl() ? ANCHOS_RTL : ANCHOS;   // 2.75: con el RTL-SDR, hasta 2 MHz
            int act = (int) Math.round(panelCascada.anchoHz() / 1000), i = 0;
            while (i < anchos.length - 1 && anchos[i] < act) i++;
            i = Math.max(0, Math.min(anchos.length - 1, i - giro));   // hacia arriba = acercar (menos kHz)
            if (anchos[i] == act) return;
            panelCascada.setAncho(anchos[i] * 1000.0);
            if (mirada == null) guardarAncho(anchos[i]);
            panelCascada.reiniciar();
        };
        // El reloj que pinta la cascada solo funciona mientras llegan líneas: sin cascada, el programa descansa
        final javax.swing.Timer[] relojCascada = {null};
        lineaRtl = db -> {   // 2.72
            colaLineasCascada.offer(db);
            while (colaLineasCascada.size() > 12) colaLineasCascada.poll();
            javax.swing.Timer r = relojCascada[0];
            if (r != null && !r.isRunning()) SwingUtilities.invokeLater(() -> { if (!r.isRunning()) r.start(); });
        };
        cascadaRtl = new CascadaRtl(panelCascada::anchoUtil, panelCascada::anchoHz, ControlEmisora::fiDelRtl, lineaRtl);
        EscuchaRtl.soltar = this::soltarRtl;   // 2.73
        lectorCascada = new LibroGuardiaUI.LectorRtlTcp(panelCascada::anchoUtil, panelCascada::anchoHz, new LibroGuardiaUI.LectorRtlTcp.Receptor() {
            @Override public void linea(float[] db) {
                // Las líneas se guardan en una cola y se pintan a ritmo constante (aunque lleguen varias juntas)
                colaLineasCascada.offer(db);
                while (colaLineasCascada.size() > 12) colaLineasCascada.poll();   // sin acumular retraso
                javax.swing.Timer r = relojCascada[0];
                if (r != null && !r.isRunning()) SwingUtilities.invokeLater(() -> { if (!r.isRunning()) r.start(); });
            }
            @Override public void estado(String texto) {
                SwingUtilities.invokeLater(() -> {
                    if (RECIBE.equals(fuenteEnMarcha)) return;   // 2.73: ya no se ve la suya
                    // 2.27: en automático, si el RTL-SDR no se puede abrir (no está, no está rtl_tcp o lo usa otro programa),
                    // la cascada pasa sola al audio de la emisora y lo dice en el pie
                    boolean fallo = texto != null && (texto.startsWith("No encuentro") || texto.startsWith("No se pudo") || texto.contains("ocupado"));
                    EmisoraConfig emA = emisoraActiva();
                    if (fallo && "SDR".equals(fuenteEnMarcha) && emA != null && "AUTO".equals(fuenteElegida(emA))) {
                        motivoSinSdr = texto.contains("ocupado") ? "el RTL-SDR lo usa otro programa"
                                : texto.contains("rtl_tcp") ? "falta rtl_tcp.exe" : "no hay RTL-SDR enchufado";
                        sinSdr.add(claveCascada(emA));
                        System.out.println("[Cascada] RTL-SDR: " + texto + " → audio de la emisora");
                        if (panelCascada.isVisible()) arrancarFuenteCascada();
                        return;
                    }
                    panelCascada.setAviso(texto);
                    if (lectorCascada != null && !lectorCascada.activo() && btnCascada != null && texto != null
                            && !texto.startsWith("Conectando") && !texto.startsWith("Esperando")) {
                        app.lblEstado.setText("Cascada: " + texto);
                    }
                });
            }
        });
        cascadaAudio = new CascadaAudio(new CascadaAudio.Receptor() {
            @Override public void linea(float[] db, float ruido) {
                audioLineaMs = System.currentTimeMillis();
                SwingUtilities.invokeLater(() -> {
                    audioFallos = 0;
                    long dial = dialHz();
                    String modo = modoDeCascada().toUpperCase();
                    if (dial > 0) visorAudio.linea(db, ruido, modo, dial);
                    if (!cascadaConAudio()) return;
                    double[] v = ventanaAudio(modo, dial);
                    panelCascada.setVentanaAudio(v);
                    panelCascada.nuevaLinea(audioEnBanda(db, panelCascada.anchoUtil(), v, modo, dial), ruido);
                });
            }
            @Override public void barras(float[] db) { SwingUtilities.invokeLater(() -> visorAudio.barras(db)); }
            @Override public void estado(String texto) {
                audioEstado = texto;
                SwingUtilities.invokeLater(() -> { if (cascadaConAudio()) panelCascada.setAviso(texto); });
            }
        });
        digitales.MotorDigitales.SOLTAR_PANTALLA = cascadaAudio::soltar;
        digitales.MotorDigitales.COPIA_PANTALLA = cascadaAudio::muestras;
        new javax.swing.Timer(250, e -> vigilarAudio()).start();
        final int[] vaciosSeguidos = {0};
        javax.swing.Timer ritmo = new javax.swing.Timer(10, e -> {
            long ahora = System.nanoTime();
            int enCola = colaLineasCascada.size();
            if (enCola == 0) {
                // 2 segundos sin líneas (cascada cerrada o sin receptor): se para hasta que vuelvan a llegar
                if (++vaciosSeguidos[0] > 200) { vaciosSeguidos[0] = 0; ((javax.swing.Timer) e.getSource()).stop(); }
                return;
            }
            vaciosSeguidos[0] = 0;
            // Intervalo entre líneas según la velocidad; si se acumulan, se va un poco más deprisa
            double intervalo = 1e9 / (LibroGuardiaUI.LectorRtlTcp.MUESTREO / (double) LibroGuardiaUI.LectorRtlTcp.SALTO / Math.max(1, LibroGuardiaUI.LectorRtlTcp.mediaCascada));
            if (enCola > 4) intervalo *= 0.6;
            if (ahora - ultimaLineaNs < intervalo) return;
            ultimaLineaNs = ahora;
            float[] db = colaLineasCascada.poll();
            if (db != null) panelCascada.nuevaLinea(db);
        });
        ritmo.setCoalesce(true);
        relojCascada[0] = ritmo;
        ritmo.start();
        // La escala sigue a la frecuencia de la emisora (o a la escrita en el contacto)
        new javax.swing.Timer(60, e -> {
            if (!panelCascada.isShowing()) return;
            // ¿Ha cambiado la emisora en uso (o su fuente)? La cascada pasa sola al RTL-SDR o al audio
            EmisoraConfig emF = emisoraActiva();
            if (fuenteEnMarcha != null && !firmaFuente(emF).equals(fuenteEnMarcha)) arrancarFuenteCascada();
            if ("NOCAT".equals(fuenteEnMarcha) || "SINCONFIG".equals(fuenteEnMarcha)) return;   // 2.39: solo el aviso
            if ("RTLSOLO".equals(fuenteEnMarcha)) { cascadaRtlAlDia(); return; }   // 2.72
            if (RECIBE.equals(fuenteEnMarcha)) { miradaAlDia(); return; }   // 2.73
            if ("EMISORA".equals(fuenteEnMarcha)) {
                long hzE = dialHz();
                panelCascada.setCentro(hzE > 0 ? hzE : 0);
                panelCascada.setModo(modoDeCascada());
                long ahoraMs = System.currentTimeMillis();
                boolean llega = ahoraMs - EspectroIcom.ultimaTramaMs < 3000;
                // No llega nada: se vuelve a pedir cada 4 s (por ejemplo, si el CAT se ha conectado después de abrir la cascada)
                if (!llega && ahoraMs - espectroPedidoMs > 4000) {
                    pedirEspectroEmisora();
                    if (espectroPosible(emF) && EspectroIcom.ultimaTramaMs == 0 && ahoraMs - espectroPedidoMs < 100)
                        panelCascada.setAviso(emF.red()
                                ? "La " + emF.modelo + " no manda su espectro por la red: que se vea su pantalla de espectro (en la X6100, con WFSERVER en marcha)"
                                : esTs890(emF)
                                ? "La TS-890S no manda su espectro. En la emisora: que se vea el bandscope en la pantalla y el menú 7-01 "
                                + "(Baud Rate, Virtual Standard COM) a 115200; y en Bitácora 26, 115200 baudios"
                                : "La " + emF.modelo + " no manda su espectro. En la emisora: MENU → SET → Conectores → "
                                + "CI-V → CI-V USB Port = Unlink from [REMOTE] y CI-V USB Baud Rate = 115200 (y en Bitácora 26, 115200 baudios)");
                }
                // 2.27: en automático, si la emisora no manda nada en 12 s con el CAT conectado, se pasa al RTL-SDR (o al audio)
                if (!espectroPosible(emF)) espectroDesdeMs = 0;
                else if (espectroDesdeMs == 0) espectroDesdeMs = ahoraMs;
                else if (ahoraMs - espectroDesdeMs > 12000 && EspectroIcom.ultimaTramaMs < espectroDesdeMs
                        && "AUTO".equals(fuenteElegida(emF))) {
                    sinEspectro.add(claveCascada(emF));
                    espectroDesdeMs = 0;
                    System.out.println("[Cascada] La " + emF.modelo + " no manda su espectro en 12 s → automático pasa al RTL-SDR o al audio");
                    arrancarFuenteCascada();
                    return;
                }
                // 2.25: el SPAN de la emisora, al ancho de la cascada (al abrirla, al conectar el CAT y al cambiar el ancho)
                if (!espectroPosible(emF)) spanMandado = 0;
                else {
                    long quiero = EspectroIcom.spanPara(panelCascada.anchoHz() / 2);
                    if (esTs890(emF)) quiero = -(long) panelCascada.anchoHz();   // 2.27: la TS-890S, con su BS4 (ancho total)
                    if (quiero != spanMandado) {
                        spanMandado = quiero;
                        if (esTs890(emF)) {
                            String o = EspectroIcom.spanKenwood(panelCascada.anchoHz());
                            ordenesCat.add(rig -> rig.orden(o));
                            System.out.println("[Cascada] SPAN de la TS-890S: " + o + " (cascada de " + (int) (panelCascada.anchoHz() / 1000) + " kHz)");
                        } else {
                            byte[] t = EspectroIcom.span(direccionCiv(emF.modelo), quiero);
                            ordenesCat.add(rig -> rig.ordenBytes(t));
                            System.out.println("[Cascada] SPAN de la emisora: ±" + (quiero / 1000.0) + " kHz (cascada de " + (int) (panelCascada.anchoHz() / 1000) + " kHz)");
                        }
                    }
                }
                EspectroIcom.Espectro esp = ultimoEspectro;
                String fijo = esp != null && !esp.centrado ? (esTs890(emF) ? " · la emisora está en FIXED: pon CENTER en su bandscope para que siga el dial"
                        : " · la emisora está en FIX: pon CENTER en su espectro para que siga el dial") : "";
                String rango = esp == null ? "" : String.format(java.util.Locale.GERMANY, " · la emisora manda %,.3f – %,.3f MHz", esp.desde / 1e6, esp.hasta / 1e6);
                panelCascada.setPie((emF != null ? emF.nombre + " · " : "") + "espectro de la emisora · ±"
                        + (int) (panelCascada.anchoHz() / 2000) + " kHz" + rango + fijo + (app.catConectado ? "" : " · sin CAT") + notaAuto(emF));
                return;
            }
            long hz = dialHz();
            if (hz > 0 && ultimoCentroCascada > 0 && Math.abs(hz - ultimoCentroCascada) > panelCascada.anchoHz() * 0.10)
                colaLineasCascada.clear();   // salto grande: lo de la frecuencia anterior ya no vale (al girar el dial poco a poco, sí)
            ultimoCentroCascada = hz;
            panelCascada.setCentro(hz > 0 ? hz : 0);
            String modoCas = modoDeCascada();
            panelCascada.setModo(modoCas);
            if (cascadaConAudio()) panelCascada.setVentanaAudio(ventanaAudio(modoCas.toUpperCase(), hz));   // 2.46
            LibroGuardiaUI.LectorRtlTcp.ajusteHz = ajusteCascada(modoCas);
            EmisoraConfig em = emisoraActiva();
            if (textoFiCascada == null)   // se lee una vez (leer la configuración del disco cada poco frena)
                textoFiCascada = String.format(java.util.Locale.GERMANY, "%,.3f", Long.parseLong(LibroGuardiaUI.ConfigApp.get("CASCADA_FI", "8830000").trim()) / 1e6);
            String fi = textoFiCascada;
            if (fuenteEnMarcha != null && fuenteEnMarcha.startsWith("AUDIO")) {
                String ent = entradaUsada(em);
                panelCascada.setPie((em != null ? em.nombre + " · " : "") + "audio de la emisora" + (ent.isBlank() ? "" : " (" + ent + ")")
                        + " · lo que deja pasar su filtro" + notaAuto(em));
                return;
            }
            panelCascada.setPie((em != null ? em.nombre + " · " : "") + "FI " + fi + " MHz · " + panelCascada.mitad()
                    + (LibroGuardiaUI.LectorRtlTcp.ajusteHz != 0 ? String.format(java.util.Locale.GERMANY, " · calibrado %s %+,d Hz", modoCas, LibroGuardiaUI.LectorRtlTcp.ajusteHz) : "")
                    + (app.catConectado ? "" : " · sin CAT: la escala es la del contacto") + notaAuto(em));
        }).start();
        panelCascada.setVisible(false);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> { if (lectorCascada != null) lectorCascada.parar(); if (cascadaAudio != null) cascadaAudio.parar(); }));
        // Al cerrar el programa con ON AIR encendido, se avisa al cluster de que ya no se está en el aire
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            app.cluster.apagarAlCerrar();
        }));
        return panelCascada;
    }

    // ---- Calibración de la cascada: dónde cae la portadora en la FI según el modo ----
    private final Map<String, Integer> ajustesCascada = new HashMap<>();

    private int ajusteCascada(String modo) {
        String m = modo == null ? "" : modo.trim().toUpperCase();
        if (m.isEmpty()) return 0;
        return ajustesCascada.computeIfAbsent(m, k -> LibroGuardiaUI.ConfigApp.getInt("CASCADA_AJUSTE_" + k, 0));
    }

    /** Botón derecho en la cascada: "la portadora de esta señal está aquí" (calibrar) o quitar la calibración. */
    private void menuCalibrarCascada(MouseEvent e, long hzRaton) {
        String modo = modoDeCascada().trim().toUpperCase();
        long centro = dialHz();
        if (modo.isEmpty() || centro <= 0) return;
        JPopupMenu menu = new JPopupMenu();
        String donde = switch (modo) {
            case "LSB" -> "el borde DERECHO de la señal";
            case "USB" -> "el borde IZQUIERDO de la señal";
            default -> "el centro de la portadora";
        };
        JMenuItem calibrar = new JMenuItem("Calibrar " + modo + ": la línea roja tiene que estar aquí (" + donde + ")");
        calibrar.addActionListener(a -> {
            int nuevo = ajusteCascada(modo) + (int) (hzRaton - centro);
            if (Math.abs(nuevo) > 5000) {
                JOptionPane.showMessageDialog(app, "Eso son más de 5 kHz de diferencia: seguramente no es la misma señal.\n"
                        + "Sintoniza la señal en la emisora hasta que se oiga bien y vuelve a probar.", "Calibrar la cascada", JOptionPane.WARNING_MESSAGE);
                return;
            }
            ajustesCascada.put(modo, nuevo);
            LibroGuardiaUI.ConfigApp.putInt("CASCADA_AJUSTE_" + modo, nuevo);
            LibroGuardiaUI.LectorRtlTcp.ajusteHz = nuevo;
            panelCascada.reiniciar();
            app.lblEstado.setText(String.format(java.util.Locale.GERMANY, "Cascada calibrada en %s: %+,d Hz", modo, nuevo));
        });
        boolean sinCalibrar = "RTLSOLO".equals(fuenteEnMarcha) && !cascadaRtl.enFi();   // 2.72: el RTL-SDR en su antena no se calibra aquí (Corrección, en Mi Estación → RTL-SDR)
        if (sinCalibrar && Math.abs(LibroGuardiaUI.PanelCascada.vistaHz) < 1) return;
        if (!sinCalibrar) menu.add(calibrar);
        if (Math.abs(LibroGuardiaUI.PanelCascada.vistaHz) >= 1) {
            JMenuItem centrar = new JMenuItem("RTLSOLO".equals(fuenteEnMarcha) ? "Volver a centrar la cascada en tu frecuencia" : "Volver a centrar la cascada en la frecuencia de la emisora");
            centrar.addActionListener(a -> { LibroGuardiaUI.PanelCascada.vistaHz = 0; panelCascada.repaint(); });
            menu.add(centrar);
        }
        if (ajusteCascada(modo) != 0 && !sinCalibrar) {
            JMenuItem quitar = new JMenuItem("Quitar la calibración de " + modo);
            quitar.addActionListener(a -> {
                ajustesCascada.put(modo, 0);
                LibroGuardiaUI.ConfigApp.putInt("CASCADA_AJUSTE_" + modo, 0);
                LibroGuardiaUI.LectorRtlTcp.ajusteHz = 0;
                panelCascada.reiniciar();
                app.lblEstado.setText("Cascada: calibración de " + modo + " quitada");
            });
            menu.add(quitar);
        }
        menu.show(e.getComponent(), e.getX(), e.getY());
    }

    /** Botón "Cascada": la muestra y empieza a recibir, o la oculta y suelta el RTL-SDR. */
    void alternarCascada(boolean ver) {
        if (panelCascada == null) return;
        panelCascada.setVisible(ver);
        LibroGuardiaUI.ConfigApp.put("CASCADA_VISIBLE", ver ? "1" : "0");
        if (ver) {
            // 2.29: la primera vez que se abre la cascada con una emisora, sale Configurar cascada (con su mini cascada)
            EmisoraConfig emPrimera = emisoraActiva();
            if (emPrimera != null && app.catConectado && !cascadaConfigurada(emPrimera) && !dialogoCascadaAbierto)   // 2.39
                SwingUtilities.invokeLater(() -> { if (!dialogoCascadaAbierto) abrirDialogoCascada(true); });
            sinSdr.clear();   // 2.27: al abrir la cascada se vuelve a probar el RTL-SDR (puede que ya esté enchufado)
            sinEspectro.clear();
            espectroDesdeMs = 0;
            motivoSinSdr = "";
            arrancarFuenteCascada();
        } else {
            fuenteEnMarcha = null;
            lectorCascada.parar();
            cascadaRtl.parar();
            cascadaRtl.olvidarOir();   // 2.74: aunque se haya callado, la próxima vez que se abra vuelve a sonar
            dejarDeMirar();   // 2.73
            panelCascada.setOir(null, null);
            pararEspectroEmisora();
        }
        app.cluster.actualizarClusterIncrustado();
        app.revalidate();
        app.repaint();
    }

    // ---- 2.46: el sonido de la emisora: cascada pequeña y ecualizador (siempre) y la cascada grande, si va por audio
    /** 2.49: a qué tono suena en CW una señal bien sintonizada: el PITCH de la emisora, si lo dice; si no, 650 Hz. Ahí cae la línea roja. */
    private static volatile int tonoCw = 650;
    private volatile boolean preguntarTono = false;   // en CW, con el sonido abierto: hay que preguntarle el PITCH de vez en cuando
    /** La cascada pequeña y el ecualizador (a la derecha del VFO B o debajo del mapa). */
    final VisorAudio visorAudio = new VisorAudio();
    private String audioAbierto = null;         // la entrada de sonido que se ha mandado abrir (null = ninguna)
    private long audioIntentoMs = 0;
    private int audioFallos = 0;
    private volatile String audioEstado = "";   // lo último que ha dicho CascadaAudio
    private volatile long audioLineaMs = 0;     // cuándo llegó la última línea de sonido

    /** ¿La cascada grande está abierta y va con el audio de la emisora? */
    /** 2.69: ¿tiene cogido el RTL-SDR? */
    boolean cascadaConRtl() { return lectorCascada != null && lectorCascada.activo(); }
    private boolean cascadaConAudio() { return fuenteEnMarcha != null && fuenteEnMarcha.startsWith("AUDIO"); }

    /** El sonido va por debajo del dial (LSB; y SSB, por debajo de 10 MHz). */
    private static boolean audioHaciaAbajo(String modo, long dial) { return modo.equals("LSB") || modo.equals("SSB") && dial > 0 && dial < 10_000_000; }

    /** Lo que enseña una cascada de audio, {desde, hasta} en Hz desde el dial: justo lo que deja pasar la emisora, para que llene todo el ancho. */
    static double[] ventanaAudio(String modo, long dial) {
        if (modo.equals("CW")) return new double[]{-500, 500};   // la señal sintonizada, en el centro
        return audioHaciaAbajo(modo, dial) ? new double[]{-CascadaAudio.MAX_HZ, 100} : new double[]{-100, CascadaAudio.MAX_HZ};
    }

    /**
     * Coloca el sonido (una casilla cada CascadaAudio.HZ_CASILLA Hz) en su sitio de la banda, en «w» puntos de «v[0]» a «v[1]» Hz desde el dial:
     * en LSB va por debajo del dial; en USB y datos, por encima; en CW, la señal suena a su tono. Donde no hay sonido, lo más oscuro.
     */
    static float[] audioEnBanda(float[] db, int w, double[] v, String modo, long dial) {
        boolean cw = modo.equals("CW"), abajo = audioHaciaAbajo(modo, dial);
        double hz = CascadaAudio.HZ_CASILLA, punto = (v[1] - v[0]) / w;
        float[] linea = new float[w];
        for (int x = 0; x < w; x++) {
            double off = v[0] + (x + 0.5) * punto, fa = cw ? off + tonoCw : abajo ? -off : off;   // Hz de sonido
            if (fa < 0 || fa >= CascadaAudio.MAX_HZ) { linea[x] = -200; continue; }
            if (punto > hz * 1.2) {   // caben varias casillas en cada punto: la más fuerte
                int k0 = Math.max(0, (int) Math.round((fa - punto / 2) / hz)), k1 = Math.min(db.length - 1, (int) Math.round((fa + punto / 2) / hz));
                float m = db[Math.min(k0, db.length - 1)];
                for (int k = k0 + 1; k <= k1; k++) m = Math.max(m, db[k]);
                linea[x] = m;
            } else {
                double k = fa / hz;
                int k0 = Math.min(db.length - 1, (int) k), k1 = Math.min(db.length - 1, k0 + 1);
                linea[x] = (float) (db[k0] + (db[k1] - db[k0]) * (k - (int) k));
            }
        }
        return linea;
    }

    /** ¿Se sabe por dónde llega el sonido de esta emisora? (se ha elegido en «Audio» o en «Configurar Cascada») Si no, no se escucha nada. */
    private boolean entradaElegida(EmisoraConfig e) {
        return "AUDIO".equals(fuenteElegida(e)) || AudioEmisora.tieneAudio(e) || !entradaUsada(e).isBlank();
    }

    /**
     * Cada cuarto de segundo: escucha la emisora mientras el CAT esté conectado y se sepa cuál es su entrada de sonido. Si otra ventana usa
     * la entrada, se la deja (y sigue con una copia de lo que ella oye); si falla, lo vuelve a probar, cada vez más despacio.
     */
    private void vigilarAudio() {
        if (cascadaAudio == null) return;
        EmisoraConfig em = emisoraActiva();
        boolean hay = entradaElegida(em), otra = digitales.MotorDigitales.entradaPedida();
        String quiero = app.catConectado && hay ? entradaUsada(em) : null;
        digitales.MotorDigitales.ENTRADA_PANTALLA = quiero;
        long ahora = System.currentTimeMillis();
        if (quiero == null || otra) {
            if (audioAbierto != null) cascadaAudio.parar();
            audioAbierto = null;
            audioFallos = 0;
        } else if (!quiero.equals(audioAbierto) || !cascadaAudio.activo() && ahora - audioIntentoMs > 1000L << audioFallos) {
            audioFallos = quiero.equals(audioAbierto) ? Math.min(4, audioFallos + 1) : 0;
            audioAbierto = quiero;
            audioIntentoMs = ahora;
            cascadaAudio.arrancar(quiero, cascadaConAudio());
        }
        JSlider pitch = mandoDelFiltro.get("PITCH");   // 2.49
        pitchSabido = pitch != null && Boolean.TRUE.equals(pitch.getClientProperty("tocado"));
        tonoCw = pitchSabido ? 300 + pitch.getValue() * 10 : 650;
        preguntarTono = pitch != null && (quiero != null || VentanaDigitales.abiertaEn().equals("CW")) && "CW".equals(app.cbModo.getSelectedItem());
        Runnable elegir = () -> ConfigAudio.abrir(app);
        if (!app.catConectado) visorAudio.poner("Sin emisora", null);
        else if (!hay) visorAudio.poner("Elige la entrada de sonido de la " + (em == null ? "emisora" : em.nombre), elegir);
        else if (ahora - audioLineaMs < 3000) visorAudio.poner(null, null);
        else if (otra) visorAudio.poner("Otra ventana está usando la entrada de sonido", null);
        else if (audioEstado.startsWith("No encuentro")) visorAudio.poner("No encuentro la entrada de sonido. Pulsa para elegirla", elegir);
        else if (audioEstado.startsWith("No se puede")) visorAudio.poner("No se puede abrir la entrada de sonido. Pulsa para elegirla", elegir);
        else visorAudio.poner(ahora - audioIntentoMs < 2000 ? "" : "Esperando el sonido de la emisora", null);
    }

    /** Pinchar en la cascada: el contacto (y la emisora, con CAT) van a esa frecuencia. */
    private void irAFrecuenciaDesdeCascada(long hz) {
        if (enRadio) hz = Math.round(hz / 100_000.0) * 100_000;   // 2.74
        if (hz < 100_000 || hz > 470_000_000) return;
        hzRaton = hz;
        String f = String.format(java.util.Locale.GERMANY, "%,d", hz);
        boolean rxIgual = app.txtFreqRx.getText().isEmpty() || app.txtFreqRx.getText().equals(app.txtFreqTx.getText());
        ultimaCifraEscritaMs = System.currentTimeMillis();
        app.txtFreqTx.setText(f);
        if (rxIgual) app.txtFreqRx.setText(f);
        if (app.catConectado) {
            final int hzEnvio = (int) hz;
            enviarOrden(String.format(java.util.Locale.GERMANY, "QSY %,.3f kHz", hz / 1000.0), rig -> ponerFrecuenciaEmisora(rig, hzEnvio));
        }
        refrescarFrontal();
    }

    /** Mi Estación → Cascada (RTL-SDR). */
    void abrirDialogoCascada() { abrirDialogoCascada(false); }

    /** primeraVez: se abre sola la primera vez que se abre la cascada con una emisora (2.29). */
    /** 2.39: para no abrir dos veces la configuración (al abrir la cascada sin configurar también se abre). */
    /**
     * 2.40: tarjeta de «¿De dónde sale la cascada?», como en la propuesta: dibujito ámbar, título blanco en negrita y
     * explicación gris debajo. Elegida: borde ámbar. No disponible: todo apagado.
     */
    static final class TarjetaFuente extends JToggleButton {
        private final int dibujo;
        private final String titulo, texto;
        TarjetaFuente(int dibujo, String titulo, String texto) {
            this.dibujo = dibujo; this.titulo = titulo; this.texto = texto;
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(220, 64));
            addItemListener(e -> repaint());
        }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            boolean on = isEnabled(), sel = isSelected() && on;
            Color ambar = new Color(255, 183, 51);
            int w = getWidth(), h = getHeight();
            g.setColor(sel ? new Color(44, 52, 70) : new Color(35, 45, 64));
            g.fillRoundRect(1, 1, w - 2, h - 2, 12, 12);
            g.setStroke(new BasicStroke(sel ? 2f : 1f));
            g.setColor(sel ? ambar : new Color(58, 71, 96));
            g.drawRoundRect(1, 1, w - 3, h - 3, 12, 12);
            if (!on) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.45f));
            // Dibujito
            g.setColor(ambar);
            g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int x = 14, y = 14;
            if (dibujo == 0) {   // espectro
                int[] xs = {x, x + 4, x + 7, x + 10, x + 13, x + 18}, ys = {y + 14, y + 10, y + 3, y + 11, y + 6, y + 14};
                g.drawPolyline(xs, ys, xs.length);
                g.drawLine(x, y + 16, x + 18, y + 16);
            } else if (dibujo == 1) {   // antena
                g.drawLine(x + 9, y + 4, x + 9, y + 16);
                g.drawLine(x + 3, y + 1, x + 9, y + 6); g.drawLine(x + 15, y + 1, x + 9, y + 6);
                g.drawArc(x + 2, y + 6, 14, 10, 200, 140);
            } else {   // onda
                java.awt.geom.Path2D o = new java.awt.geom.Path2D.Double();
                o.moveTo(x, y + 9);
                for (int i = 0; i <= 18; i++) o.lineTo(x + i, y + 9 - 6 * Math.sin(i * Math.PI / 6));
                g.draw(o);
            }
            g.setFont(new Font("Arial", Font.BOLD, 13));
            g.setColor(Color.WHITE);
            g.drawString(titulo, 40, 28);
            g.setFont(new Font("Arial", Font.PLAIN, 11));
            g.setColor(new Color(169, 186, 211));
            g.drawString(texto, 14, 50);
            g.dispose();
        }
    }

    /** 2.41: borde redondeado fino de los campos (como en la propuesta). */
    private static final class BordeCampo extends javax.swing.border.AbstractBorder {
        @Override public void paintBorder(Component c, Graphics g0, int x, int y, int w, int h) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(new Color(58, 71, 96));
            g.drawRoundRect(x, y, w - 1, h - 1, 10, 10);
            g.dispose();
        }
        @Override public Insets getBorderInsets(Component c) { return new Insets(6, 10, 6, 10); }
        @Override public Insets getBorderInsets(Component c, Insets i) { i.set(6, 10, 6, 10); return i; }
    }

    /** 2.41: campo oscuro, redondeado, con el texto ámbar; las listas con una flechita fina (como en la propuesta). */
    private static void estiloCampoCascada(JComponent c) {
        Color fondo = new Color(15, 22, 34), ambar = new Color(255, 183, 51);
        c.setFont(new Font("Arial", Font.PLAIN, 13));
        if (c instanceof JTextField t) {
            t.setBackground(fondo);
            t.setForeground(ambar);
            t.setCaretColor(ambar);
            t.setBorder(new BordeCampo());
            t.setOpaque(true);
        } else if (c instanceof JComboBox<?> cb) {
            cb.setUI(new javax.swing.plaf.basic.BasicComboBoxUI() {
                @Override protected JButton createArrowButton() {
                    JButton b = new JButton() {
                        @Override protected void paintComponent(Graphics g0) {
                            Graphics2D g = (Graphics2D) g0.create();
                            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                            g.setColor(new Color(159, 176, 201));
                            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                            int cx = getWidth() / 2, cy = getHeight() / 2;
                            g.drawPolyline(new int[]{cx - 4, cx, cx + 4}, new int[]{cy - 2, cy + 2, cy - 2}, 3);
                            g.dispose();
                        }
                    };
                    b.setBorder(BorderFactory.createEmptyBorder());
                    b.setContentAreaFilled(false);
                    b.setFocusable(false);
                    b.setPreferredSize(new Dimension(24, 10));
                    return b;
                }
                @Override public void paintCurrentValueBackground(Graphics g, Rectangle r, boolean f) { }
            });
            cb.setBackground(fondo);
            cb.setForeground(ambar);
            cb.setBorder(new BordeCampo());
            cb.setOpaque(true);
            cb.setFocusable(false);
            @SuppressWarnings("unchecked") JComboBox<Object> co = (JComboBox<Object>) cb;
            co.setRenderer(new DefaultListCellRenderer() {
                @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean foco) {
                    JLabel r = (JLabel) super.getListCellRendererComponent(l, v, i, sel, foco);
                    if (i < 0) { r.setOpaque(false); r.setForeground(ambar); r.setBorder(BorderFactory.createEmptyBorder()); }
                    return r;
                }
            });
        }
    }

    /** 2.40: título ámbar de un apartado (como en la propuesta). */
    private static JLabel tituloCascada(String t) {
        JLabel l = new JLabel(t);
        l.setFont(new Font("Arial", Font.BOLD, 14));
        l.setForeground(new Color(255, 183, 51));
        l.setBorder(BorderFactory.createEmptyBorder(10, 0, 6, 0));
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        return l;
    }

    /** 2.40: recuadro fino redondeado con su título ámbar y filas «nombre gris · valor» (como en la propuesta). */
    private static JPanel cajaCascada(String titulo, Object[][] filas, String nota) {
        JPanel caja = new JPanel(new GridBagLayout()) {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(new Color(58, 71, 96));
                g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
                g.dispose();
            }
        };
        caja.setOpaque(false);
        caja.setBorder(BorderFactory.createEmptyBorder(8, 12, 10, 12));
        GridBagConstraints g = new GridBagConstraints();
        g.anchor = GridBagConstraints.WEST;
        g.insets = new Insets(3, 0, 3, 8);
        JLabel t = new JLabel(titulo);
        t.setFont(new Font("Arial", Font.BOLD, 14));
        t.setForeground(new Color(255, 183, 51));
        g.gridx = 0; g.gridy = 0; g.gridwidth = 2; g.fill = GridBagConstraints.NONE;
        g.insets = new Insets(0, 0, 6, 0);
        caja.add(t, g);
        g.insets = new Insets(3, 0, 3, 8);
        int y = 1;
        for (Object[] f : filas) {
            g.gridy = y++;
            if (f[0] == null) {
                g.gridx = 0; g.gridwidth = 2; g.fill = GridBagConstraints.HORIZONTAL; g.weightx = 1;
                caja.add((Component) f[1], g);
                g.gridwidth = 1;
                continue;
            }
            JLabel et = new JLabel(String.valueOf(f[0]));
            et.setFont(new Font("Arial", Font.PLAIN, 12));
            et.setForeground(new Color(159, 176, 201));
            et.setPreferredSize(new Dimension(190, et.getPreferredSize().height));
            g.gridx = 0; g.gridwidth = 1; g.fill = GridBagConstraints.NONE; g.weightx = 0;
            caja.add(et, g);
            g.gridx = 1; g.fill = GridBagConstraints.HORIZONTAL; g.weightx = 1;
            caja.add((Component) f[1], g);
        }
        if (nota != null) {
            JLabel n = new JLabel(nota);
            n.setFont(new Font("Arial", Font.PLAIN, 11));
            n.setForeground(new Color(159, 176, 201));
            g.gridy = y; g.gridx = 0; g.gridwidth = 2; g.fill = GridBagConstraints.NONE; g.weightx = 0;
            g.insets = new Insets(6, 0, 0, 0);
            caja.add(n, g);
        }
        caja.setAlignmentX(Component.LEFT_ALIGNMENT);
        return caja;
    }

    private static volatile boolean dialogoCascadaAbierto = false;
    private static JDialog ventanaCascada = null;   // 2.40: para saber si de verdad está abierta

    void abrirDialogoCascada(boolean primeraVez) { abrirDialogoCascada(primeraVez, null); }

    /** 2.40: se configura cualquier emisora, conectada o no (la prueba solo se ve con la emisora en uso y el CAT conectado). */
    void abrirDialogoCascada(boolean primeraVez, EmisoraConfig emisoraPedida) {
        if (dialogoCascadaAbierto && ventanaCascada != null && ventanaCascada.isShowing()) { ventanaCascada.toFront(); return; }
        java.util.List<EmisoraConfig> todasCas = cargarEmisoras();
        if (todasCas.isEmpty()) {
            JOptionPane.showMessageDialog(app, "Añade antes tu emisora en Mi Estación → Mis emisoras.", "Configurar Cascada", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        EmisoraConfig activa = emisoraActiva();
        EmisoraConfig enUsoCas = emisoraPedida != null ? emisoraPedida : activa != null ? activa : todasCas.get(0);
        final boolean esLaActiva = activa != null && claveCascada(activa).equals(claveCascada(enUsoCas));
        // 2.41: la mini cascada solo con esta emisora en uso y el CAT conectado (se mira siempre: el CAT se conecta desde aquí)
        final String claveElegida = claveCascada(enUsoCas);
        java.util.function.BooleanSupplier hayPrueba = () -> app.catConectado && emisoraActiva() != null && claveCascada(emisoraActiva()).equals(claveElegida);
        final boolean conPrueba = hayPrueba.getAsBoolean();
        dialogoCascadaAbierto = true;
        // 2.29: para ver si funciona, la cascada tiene que estar abierta: la mini cascada de abajo la enseña
        boolean seVeiaCascada = panelCascada != null && panelCascada.isVisible();
        if (!seVeiaCascada && conPrueba) alternarCascada(true);
        JDialog d = new JDialog(app, primeraVez && enUsoCas != null ? "Configurar Cascada · primera vez con la " + enUsoCas.nombre : "Configurar Cascada", true);
        ventanaCascada = d;
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(12, 14, 8, 14));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        JTextField txtFi = new JTextField(fiDe(enUsoCas), 12);   // 2.39: la de esta emisora
        JCheckBox chkInv = new JCheckBox("La FI sale invertida (las señales se mueven al revés)", fiInvertidaDe(enUsoCas));
        JComboBox<String> cbAncho = new JComboBox<>(new String[]{"±5 kHz", "±10 kHz", "±15 kHz", "±25 kHz", "±30 kHz", "±40 kHz", "±100 kHz", "±200 kHz", "±400 kHz", "±1 MHz"});   // 2.75: desde 100 kHz, solo con el RTL-SDR
        int[] anchos = {10, 20, 30, 50, 60, 80, 200, 400, 800, 2000};
        int anchoAct = "RTL".equals(fuenteElegida(enUsoCas)) ? LibroGuardiaUI.ConfigApp.getInt(C_ANCHO_RTL, LibroGuardiaUI.ConfigApp.getInt("CASCADA_ANCHO", 20)) : LibroGuardiaUI.ConfigApp.getInt("CASCADA_ANCHO", 20);
        for (int i = 0; i < anchos.length; i++) if (anchos[i] <= anchoAct) cbAncho.setSelectedIndex(i);
        cbAncho.setToolTipText("Con el RTL-SDR, hasta ±1 MHz. También en la propia cascada, con Ctrl y la rueda del ratón");
        JComboBox<String> cbVel = new JComboBox<>(new String[]{"Rápida", "Normal", "Lenta"});
        int[] medias = {1, 2, 4};
        int mediaAct = LibroGuardiaUI.ConfigApp.getInt("CASCADA_MEDIA", 2);
        for (int i = 0; i < medias.length; i++) if (medias[i] == mediaAct) cbVel.setSelectedIndex(i);
        int ganAct = LibroGuardiaUI.ConfigApp.getInt("CASCADA_GANANCIA", LibroGuardiaUI.LectorRtlTcp.GANANCIA_CASCADA_INICIAL);
        JCheckBox chkAuto = new JCheckBox("Ganancia automática", ganAct < 0);
        JSlider slGan = new JSlider(0, 496, ganAct < 0 ? LibroGuardiaUI.LectorRtlTcp.GANANCIA_CASCADA_INICIAL : ganAct);
        // Contraste: cuánto destacan las señales sobre el ruido (se aplica al momento)
        JSlider slContraste = new JSlider(0, 100, LibroGuardiaUI.PanelCascada.contraste);
        JLabel lblContraste = new JLabel();
        Runnable verContraste = () -> lblContraste.setText(slContraste.getValue() + " %");
        slContraste.addChangeListener(e -> { verContraste.run(); LibroGuardiaUI.PanelCascada.contraste = slContraste.getValue(); });
        verContraste.run();
        final int contrasteAntes = LibroGuardiaUI.PanelCascada.contraste;
        JLabel lblGan = new JLabel();
        Runnable verGan = () -> {
            slGan.setEnabled(!chkAuto.isSelected());
            lblGan.setText(chkAuto.isSelected() ? "auto" : String.format(java.util.Locale.GERMANY, "%.1f dB", slGan.getValue() / 10.0));
        };
        slGan.addChangeListener(e -> verGan.run());
        chkAuto.addActionListener(e -> verGan.run());
        verGan.run();
        JSpinner spPpm = new JSpinner(new SpinnerNumberModel(LibroGuardiaUI.ConfigApp.getInt("CASCADA_PPM", 0), -100, 100, 1));
        File encontrado = LibroGuardiaUI.LectorRtlTcp.buscarRtlTcp();
        JTextField txtRuta = new JTextField(LibroGuardiaUI.ConfigApp.get("RTL_TCP_RUTA", encontrado == null ? "" : encontrado.getAbsolutePath()), 28);
        JButton btnExaminar = new JButton("Examinar…");
        btnExaminar.addActionListener(e -> {
            JFileChooser fc = new JFileChooser(txtRuta.getText().isEmpty() ? null : new File(txtRuta.getText()).getParentFile());
            fc.setAcceptAllFileFilterUsed(false);
            fc.setFileFilter(new javax.swing.filechooser.FileFilter() {   // solo rtl_tcp.exe (no HDSDR ni otros programas)
                @Override public boolean accept(File f) { return f.isDirectory() || LibroGuardiaUI.LectorRtlTcp.esRtlTcp(f); }
                @Override public String getDescription() { return "rtl_tcp.exe"; }
            });
            if (fc.showOpenDialog(d) == JFileChooser.APPROVE_OPTION) {
                if (LibroGuardiaUI.LectorRtlTcp.esRtlTcp(fc.getSelectedFile())) txtRuta.setText(fc.getSelectedFile().getAbsolutePath());
                else JOptionPane.showMessageDialog(d, "Hay que elegir el archivo rtl_tcp.exe (está en la carpeta rtl-sdr del programa),\n"
                        + "no HDSDR ni otro programa.", "Programa rtl_tcp", JOptionPane.WARNING_MESSAGE);
            }
        });
        // Como en el boceto: tres pasos (Emisora, Imagen, RTL-SDR), cada uno con su explicación
        for (JSlider sl : new JSlider[]{slGan, slContraste}) { sl.setUI(new DeslizadorEmisoraUI(sl)); sl.setOpaque(false); }
        for (JCheckBox c : new JCheckBox[]{chkInv, chkAuto}) c.setOpaque(false);
        lblGan.setForeground(LibroGuardiaUI.TEMA_AMBAR);
        lblContraste.setForeground(LibroGuardiaUI.TEMA_AMBAR);
        lblGan.setPreferredSize(new Dimension(64, 18));
        lblContraste.setPreferredSize(new Dimension(64, 18));
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(BorderFactory.createEmptyBorder(10, 12, 0, 12));
        // ---- 2.39: ventana nueva: la emisora conectada, de dónde sale su cascada, prueba, ajustes y RTL-SDR ----
        EmisoraConfig em = enUsoCas;
        String claveEm = claveCascada(em);
        JComboBox<String> cbEmisora = new JComboBox<>();
        for (EmisoraConfig x : todasCas) cbEmisora.addItem(x.nombre);
        int idxEm = 0;
        for (int i = 0; i < todasCas.size(); i++) if (claveCascada(todasCas.get(i)).equals(claveEm)) idxEm = i;
        cbEmisora.setSelectedIndex(idxEm);
        cbEmisora.setFont(new Font("Arial", Font.BOLD, 14));
        JLabel lblEstadoEm = new JLabel(conPrueba ? "● conectada" : esLaActiva ? "○ sin conectar" : "○ no es la emisora en uso");
        lblEstadoEm.setForeground(conPrueba ? new Color(90, 209, 125) : new Color(169, 186, 211));
        JLabel lblCadaUna = new JLabel("cada emisora guarda lo suyo");
        lblCadaUna.setForeground(new Color(169, 186, 211));
        lblCadaUna.setFont(new Font("Arial", Font.PLAIN, 12));
        JPanel filaEm = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 2));
        filaEm.setOpaque(false);
        JLabel lblEm = new JLabel("Emisora:");
        lblEm.setFont(new Font("Arial", Font.BOLD, 13));
        filaEm.add(lblEm); filaEm.add(cbEmisora); filaEm.add(lblEstadoEm); filaEm.add(lblCadaUna);
        filaEm.setAlignmentX(Component.LEFT_ALIGNMENT);
        filaEm.setMaximumSize(new Dimension(Integer.MAX_VALUE, filaEm.getPreferredSize().height));
        JLabel lblEmisoraTit = new JLabel("Emisora");
        lblEmisoraTit.setFont(new Font("Arial", Font.PLAIN, 12));
        lblEmisoraTit.setForeground(new Color(159, 176, 201));
        lblEmisoraTit.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(lblEmisoraTit);
        filaEm.remove(lblEm);
        p.add(filaEm);
        cbEmisora.addActionListener(ev -> {
            int i = cbEmisora.getSelectedIndex();
            if (i < 0 || i >= todasCas.size() || claveCascada(todasCas.get(i)).equals(claveEm)) return;
            EmisoraConfig otra = todasCas.get(i);
            Window w = SwingUtilities.getWindowAncestor(cbEmisora);
            if (w != null) w.dispose();
            SwingUtilities.invokeLater(() -> abrirDialogoCascada(false, otra));
        });
        p.add(Box.createVerticalStrut(8));
        boolean conEspectro = RigDirecto.familia(em.modelo) == RigDirecto.Familia.ICOM || esTs890(em);
        TarjetaFuente tEmi = new TarjetaFuente(0, "Espectro de la emisora", conEspectro ? "La mejor imagen, sin cables" : "Esta emisora no tiene espectro");
        TarjetaFuente tSdr = new TarjetaFuente(1, "RTL-SDR", "Mucho ancho, muy nítida");
        TarjetaFuente tAudio = new TarjetaFuente(2, "Audio de la emisora", "Solo lo que se oye (unos 3 kHz)");
        if (conEspectro) tEmi.setToolTipText("La cascada sale de la pantalla de espectro de la " + em.modelo + ". Necesita el CAT directo; "
                + "en la emisora: CI-V USB Port = Unlink from [REMOTE] y 115200 baudios.");
        tEmi.setEnabled(conEspectro);
        ButtonGroup bgFuente = new ButtonGroup();
        for (JToggleButton t : new JToggleButton[]{tEmi, tSdr, tAudio}) bgFuente.add(t);
        // Lo elegido; si no está configurada, se marca lo que usaba antes el automático
        String elegida = cascadaConfigurada(em) ? fuenteElegida(em) : switch (fuenteCascada(em)) { case "EMISORA" -> "EMISORA"; case "AUDIO" -> "AUDIO"; default -> "RTL"; };
        (("EMISORA".equals(elegida) && conEspectro) ? tEmi : "AUDIO".equals(elegida) ? tAudio : tSdr).setSelected(true);
        JLabel lblAudioNota = new JLabel("Usa la entrada de audio que ya pusiste en Audio. No hay que elegirla otra vez.");
        lblAudioNota.setForeground(new Color(169, 186, 211));
        lblAudioNota.setFont(new Font("Arial", Font.PLAIN, 12));
        Runnable verFuente = () -> {
            if (hayPrueba.getAsBoolean()) fuentePrueba.put(claveEm, tEmi.isSelected() ? "EMISORA" : tAudio.isSelected() ? "AUDIO" : "RTL");   // se ve al momento abajo
            lblAudioNota.setVisible(tAudio.isSelected());
            cbAncho.setEnabled(!tAudio.isSelected());   // 2.46: con el audio se ve siempre entero lo que deja pasar la emisora
            cbAncho.setToolTipText(tAudio.isSelected() ? "Con el audio se ve siempre entero lo que deja pasar la emisora" : null);
            if (tSdr.isSelected() && hayPrueba.getAsBoolean()) {   // la FI que se está escribiendo se prueba al momento
                String fiP = txtFi.getText().replaceAll("[^0-9]", "");
                if (!fiP.isEmpty()) LibroGuardiaUI.ConfigApp.put("CASCADA_FI", fiP);
                LibroGuardiaUI.ConfigApp.put("CASCADA_INVERTIR", chkInv.isSelected() ? "1" : "0");
                textoFiCascada = null;
            }
        };
        for (JToggleButton t : new JToggleButton[]{tEmi, tSdr, tAudio}) t.addActionListener(ev -> verFuente.run());
        JPanel filaTarjetas = new JPanel(new GridLayout(1, 3, 8, 0));
        filaTarjetas.setOpaque(false);
        filaTarjetas.add(tEmi); filaTarjetas.add(tSdr); filaTarjetas.add(tAudio);
        filaTarjetas.putClientProperty("llenar", Boolean.TRUE);
        lblAudioNota.putClientProperty("llenar", Boolean.TRUE);
        p.add(tituloCascada("¿De dónde sale la cascada?"));
        filaTarjetas.setAlignmentX(Component.LEFT_ALIGNMENT);
        filaTarjetas.setMaximumSize(new Dimension(Integer.MAX_VALUE, 66));
        p.add(filaTarjetas);
        lblAudioNota.setAlignmentX(Component.LEFT_ALIGNMENT);
        lblAudioNota.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        p.add(lblAudioNota);
        verFuente.run();
        // 2.29: mini cascada: lo que se ve ahora en la cascada de la emisora en uso, con lo elegido arriba
        JPanel mini = new JPanel() {
            @Override protected void paintComponent(Graphics g0) {
                super.paintComponent(g0);
                Graphics2D g2 = (Graphics2D) g0;
                g2.setColor(new Color(10, 14, 24));
                g2.fillRect(0, 0, getWidth(), getHeight());
                if (!hayPrueba.getAsBoolean() || panelCascada == null || !panelCascada.isShowing() || panelCascada.getWidth() < 10 || panelCascada.getHeight() < 10) {
                    g2.setColor(Color.LIGHT_GRAY);
                    g2.drawString(!hayPrueba.getAsBoolean() ? "La prueba se ve con esta emisora en uso y el CAT conectado. Puedes configurarla igual y guardar."
                            : "Abriendo la cascada…", 12, getHeight() / 2);
                    return;
                }
                java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(panelCascada.getWidth(), panelCascada.getHeight(), java.awt.image.BufferedImage.TYPE_INT_RGB);
                Graphics2D gi = img.createGraphics();
                panelCascada.paint(gi);
                gi.dispose();
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g2.drawImage(img, 0, 0, getWidth(), getHeight(), null);
            }
        };
        mini.setPreferredSize(new Dimension(640, 120));
        mini.setMinimumSize(new Dimension(640, 120));   // 2.30: si no, cuando falta sitio se queda en un puntito
        mini.putClientProperty("llenar", Boolean.TRUE);
        javax.swing.Timer refrescoMini = new javax.swing.Timer(250, ev -> mini.repaint());
        refrescoMini.start();
        JLabel lblMini = new JLabel();
        lblMini.putClientProperty("llenar", Boolean.TRUE);
        JButton btnCatPrueba = new JButton("Conectar CAT");
        btnCatPrueba.setBackground(new Color(34, 139, 34));
        btnCatPrueba.setForeground(Color.WHITE);
        btnCatPrueba.setFont(new Font("Arial", Font.BOLD, 12));
        btnCatPrueba.setFocusable(false);
        btnCatPrueba.addActionListener(ev -> {
            // Si no es la emisora en uso, se pone en uso (como al pulsar su pestaña) y se conecta
            EmisoraConfig act = emisoraActiva();
            if (act == null || !claveCascada(act).equals(claveElegida))
                for (int i = 0; i < todasCas.size(); i++) if (claveCascada(todasCas.get(i)).equals(claveElegida)) { seleccionarPestanaEmisora(i); break; }
            app.pulsarConectarCat();
        });
        boolean[] habiaPrueba = {conPrueba};
        java.awt.event.ActionListener ponerTextoMini = ev -> {
            boolean hay = hayPrueba.getAsBoolean();
            btnCatPrueba.setVisible(!app.catConectado);
            lblEstadoEm.setText(hay ? "● conectada" : claveElegida.equals(emisoraActiva() == null ? "" : claveCascada(emisoraActiva())) ? "○ sin conectar" : "○ no es la emisora en uso");
            lblEstadoEm.setForeground(hay ? new Color(90, 209, 125) : new Color(169, 186, 211));
            if (hay && !habiaPrueba[0]) {   // se acaba de conectar: empieza la prueba
                habiaPrueba[0] = true;
                if (panelCascada != null && !panelCascada.isVisible()) alternarCascada(true);
                verFuente.run();
            } else if (!hay) habiaPrueba[0] = false;
            String que = tEmi.isSelected() ? "el espectro de la emisora" : tAudio.isSelected() ? "el audio de la emisora" : "el RTL-SDR";
            if (!hayPrueba.getAsBoolean()) {
                lblMini.setForeground(new Color(159, 176, 201));
                lblMini.setText("La prueba se ve con esta emisora en uso y el CAT conectado.");
            } else if (panelCascada != null && System.currentTimeMillis() - panelCascada.ultimaLineaMs < 2500) {
                lblMini.setForeground(new Color(90, 209, 125));
                lblMini.setText("\u2713 Se ven señales: funciona (usando " + que + ")");
            } else {
                lblMini.setForeground(new Color(255, 183, 51));
                lblMini.setText("Todavía no llega nada con " + que + ": espera unos segundos o prueba otra opción.");
            }
        };
        ponerTextoMini.actionPerformed(null);   // 2.30: el texto ya puesto ANTES de calcular el tamaño de la ventana
        javax.swing.Timer textoMini = new javax.swing.Timer(500, ponerTextoMini);
        textoMini.start();
        p.add(tituloCascada("¿Funciona?"));
        mini.setAlignmentX(Component.LEFT_ALIGNMENT);
        mini.setMaximumSize(new Dimension(Integer.MAX_VALUE, 110));
        p.add(mini);
        lblMini.setAlignmentX(Component.LEFT_ALIGNMENT);
        lblMini.setBorder(BorderFactory.createEmptyBorder(6, 0, 4, 0));
        lblMini.setFont(new Font("Dialog", Font.BOLD, 13));   // "Dialog" tiene el símbolo ✓ (Arial, no)
        JPanel filaMini = new JPanel(new BorderLayout(10, 0));
        filaMini.setOpaque(false);
        filaMini.add(lblMini, BorderLayout.CENTER);
        JPanel cajaBtnCat = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 4));
        cajaBtnCat.setOpaque(false);
        cajaBtnCat.add(btnCatPrueba);
        filaMini.add(cajaBtnCat, BorderLayout.EAST);
        filaMini.setAlignmentX(Component.LEFT_ALIGNMENT);
        filaMini.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        p.add(filaMini);
        int[] ganancias = {-1, 90, 197, 297, 386, 496};
        JComboBox<String> cbGan = new JComboBox<>(new String[]{"Automática", "9,0 dB", "19,7 dB", "29,7 dB", "38,6 dB", "49,6 dB"});
        int iGan = 0, difGan = Integer.MAX_VALUE;
        if (!chkAuto.isSelected()) for (int i = 1; i < ganancias.length; i++) if (Math.abs(ganancias[i] - slGan.getValue()) < difGan) { difGan = Math.abs(ganancias[i] - slGan.getValue()); iGan = i; }
        cbGan.setSelectedIndex(iGan);
        cbGan.addActionListener(ev -> {
            int i = cbGan.getSelectedIndex();
            chkAuto.setSelected(i == 0);
            if (i > 0) slGan.setValue(ganancias[i]);
        });
        JComboBox<String> cbCon = new JComboBox<>();
        for (int v = 0; v <= 100; v += 10) cbCon.addItem(v + " %");
        cbCon.setSelectedIndex(Math.max(0, Math.min(10, Math.round(slContraste.getValue() / 10f))));
        cbCon.addActionListener(ev -> slContraste.setValue(cbCon.getSelectedIndex() * 10));   // se ve al momento
        JPanel filaGan = new JPanel(new BorderLayout(8, 0));
        filaGan.setOpaque(false);
        filaGan.add(slGan, BorderLayout.CENTER);
        filaGan.add(lblGan, BorderLayout.EAST);
        JPanel filaCon = new JPanel(new BorderLayout(8, 0));
        filaCon.setOpaque(false);
        filaCon.add(slContraste, BorderLayout.CENTER);
        filaCon.add(lblContraste, BorderLayout.EAST);
        p.add(Box.createVerticalStrut(8));
        p.add(cajaCascada("Ajustes de la Cascada", new Object[][]{
                {"Ancho", cbAncho}, {"Velocidad", cbVel}, {"Ganancia", cbGan}, {"Contraste", cbCon}},
                "Señales flojas: sube ganancia o contraste. Todo de color: bájalos."));
        p.add(Box.createVerticalStrut(8));
        JTextField txtPpm = new JTextField(String.valueOf(spPpm.getValue()));   // 2.41: como en la propuesta (solo números y el menos)
        ((javax.swing.text.AbstractDocument) txtPpm.getDocument()).setDocumentFilter(new javax.swing.text.DocumentFilter() {
            @Override public void replace(FilterBypass fb, int o, int l, String t, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException {
                if (t == null || t.matches("[-0-9]*")) super.replace(fb, o, l, t, a);
            }
        });
        txtRuta.setEditable(false);   // 2.41: se elige pulsando en ella (rtl_tcp.exe)
        txtRuta.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        txtRuta.setToolTipText("Pulsa para elegir rtl_tcp.exe (si está vacío, el programa lo busca solo)");
        txtRuta.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) { btnExaminar.doClick(); }
        });
        for (JComponent c : new JComponent[]{cbAncho, cbVel, cbGan, cbCon, txtFi, txtPpm, txtRuta}) estiloCampoCascada(c);
        JComponent filaPpm = txtPpm, filaRuta = txtRuta;
        String[] conocida = fiConocida(em);
        JComponent filaFi = txtFi;

        txtFi.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            void c() { verFuente.run(); }
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { c(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { c(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { c(); }
        });
        chkInv.addActionListener(ev -> verFuente.run());
        chkInv.setText("");   // 2.40: como en la propuesta: «FI invertida» a la izquierda y la casilla a la derecha
        chkInv.setToolTipText("Las señales se mueven al revés");
        JPanel filaInv = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        filaInv.setOpaque(false);
        filaInv.add(chkInv);
        p.add(cajaCascada("Configuración RTL-SDR", new Object[][]{
                {"Frecuencia intermedia (FI), Hz", filaFi}, {"FI invertida", filaInv},
                {"Corrección (ppm)", filaPpm}, {"Programa rtl_tcp.exe", filaRuta}},
                "El RTL-SDR va a la salida de FI (IF OUT) de la emisora. Solo lo puede usar un programa a la vez: cierra HDSDR antes."));
        JButton btnGuardar = new JButton("Guardar"), btnCancelar = new JButton("Cancelar");
        btnCancelar.addActionListener(e -> { LibroGuardiaUI.PanelCascada.contraste = contrasteAntes; d.dispose(); });
        d.addWindowListener(new java.awt.event.WindowAdapter() {   // 2.29: al cerrar, se quita lo que se estaba probando
            @Override public void windowClosed(java.awt.event.WindowEvent ev) {
                refrescoMini.stop();
                textoMini.stop();
                fuentePrueba.clear();
                entradaPrueba.clear();
                rtlPrueba = null;
                dialogoCascadaAbierto = false;
                aplicarFiDeEmisora(emisoraActiva());   // si se canceló, vuelve la FI guardada
            }
        });
        btnGuardar.addActionListener(e -> {
            LibroGuardiaUI.ConfigApp.putInt("CASCADA_CONTRASTE", slContraste.getValue());
            String fi = txtFi.getText().replaceAll("[^0-9]", "");
            boolean fiMal = fi.isEmpty() || fi.length() > 10 || Long.parseLong(fi) < 100_000 || Long.parseLong(fi) > 1_700_000_000L;
            if (tSdr.isSelected() && fiMal) {   // 2.39: la FI solo hace falta con el RTL-SDR
                JOptionPane.showMessageDialog(d, "Con el RTL-SDR hay que escribir la FI de la emisora en Hz, por ejemplo 8830000.", "Aviso", JOptionPane.WARNING_MESSAGE);
                return;
            }
            if (!fiMal) LibroGuardiaUI.ConfigApp.put("CASCADA_FI_" + claveEm, fi);   // 2.39: cada emisora la suya
            LibroGuardiaUI.ConfigApp.put("CASCADA_INVERTIR_" + claveEm, chkInv.isSelected() ? "1" : "0");
            LibroGuardiaUI.ConfigApp.put("CASCADA_FUENTE_" + claveEm, tEmi.isSelected() ? "EMISORA" : tAudio.isSelected() ? "AUDIO" : "RTL");
            int anchoNuevo = tSdr.isSelected() ? anchos[cbAncho.getSelectedIndex()] : Math.min(80, anchos[cbAncho.getSelectedIndex()]);
            LibroGuardiaUI.ConfigApp.putInt(C_ANCHO_RTL, anchos[cbAncho.getSelectedIndex()]);
            if (anchoNuevo <= 80) LibroGuardiaUI.ConfigApp.putInt("CASCADA_ANCHO", anchoNuevo);
            LibroGuardiaUI.ConfigApp.putInt("CASCADA_MEDIA", medias[cbVel.getSelectedIndex()]);
            LibroGuardiaUI.LectorRtlTcp.mediaCascada = medias[cbVel.getSelectedIndex()];   // se aplica al momento
            textoFiCascada = null;
            LibroGuardiaUI.ConfigApp.putInt("CASCADA_GANANCIA", chkAuto.isSelected() ? -1 : slGan.getValue());
            int ppm;
            try { ppm = Math.max(-100, Math.min(100, Integer.parseInt(txtPpm.getText().trim()))); } catch (Exception ex) { ppm = 0; }
            LibroGuardiaUI.ConfigApp.putInt("CASCADA_PPM", ppm);
            String ruta = txtRuta.getText().trim();
            if (!ruta.isEmpty() && !LibroGuardiaUI.LectorRtlTcp.esRtlTcp(new File(ruta))) {
                JOptionPane.showMessageDialog(d, "En \"Programa rtl_tcp.exe\" hay que poner el archivo rtl_tcp.exe\n"
                        + "(está en la carpeta rtl-sdr del programa), no HDSDR ni otro programa.\n\n"
                        + "Si lo dejas vacío, el programa lo busca solo.", "Programa rtl_tcp", JOptionPane.WARNING_MESSAGE);
                return;
            }
            LibroGuardiaUI.ConfigApp.put("RTL_TCP_RUTA", ruta);
            fuentePrueba.clear();
            entradaPrueba.clear();
            rtlPrueba = null;
            cacheFuente.clear();
            sinSdr.clear();
            sinEspectro.clear();
            motivoSinSdr = "";
            panelCascada.setAncho(anchoNuevo * 1000.0);
            d.dispose();
            aplicarFiDeEmisora(emisoraActiva());
            if (panelCascada.isVisible() && !lectorCascada.activo()) arrancarFuenteCascada();   // 2.39: ya configurada: empieza
            // Si estaba funcionando, se vuelve a arrancar con lo nuevo (el RTL-SDR tarda un poco en soltarse)
            if (lectorCascada.activo()) {
                lectorCascada.parar();
                fuenteEnMarcha = firmaFuente(emisoraActiva());
                new javax.swing.Timer(1500, ev -> { ((javax.swing.Timer) ev.getSource()).stop(); if (panelCascada.isVisible()) arrancarFuenteCascada(); }).start();
            }
        });
        btnGuardar.setBackground(new Color(34, 139, 34));
        btnGuardar.setForeground(Color.WHITE);
        btnGuardar.setFont(btnGuardar.getFont().deriveFont(Font.BOLD));
        JPanel botones = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 10));
        botones.setBorder(BorderFactory.createEmptyBorder(0, 6, 4, 6));
        botones.add(btnCancelar);
        botones.add(btnGuardar);
        d.add(p, BorderLayout.CENTER);
        d.add(botones, BorderLayout.SOUTH);
        d.pack();
        // 2.29: con la mini cascada es más alta: en pantallas pequeñas, con barra para bajar
        int altoPantalla = Toolkit.getDefaultToolkit().getScreenSize().height - 60;
        if (d.getHeight() > altoPantalla) {
            d.remove(p);
            JScrollPane sp = new JScrollPane(p);
            sp.setBorder(null);
            sp.getVerticalScrollBar().setUnitIncrement(16);
            d.add(sp, BorderLayout.CENTER);
            d.setSize(d.getWidth() + 20, altoPantalla);
        }
        d.setLocationRelativeTo(app);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);   // 2.40: con la X también se cierra de verdad
        try { d.setVisible(true); } finally { dialogoCascadaAbierto = false; }   // 2.40: nunca se queda «abierta» sin estarlo
    }

    // ===================== MANDO DE SINTONÍA (dial) =====================
    DialEmisora dialSintonia;
    private volatile long hzDialPendiente = -1;
    private javax.swing.Timer envioDial;
    private int pasosCanalDial = 0;

    /** Paso del dial según el modo: 10 Hz en SSB y CW, 100 Hz en AM y 1 kHz en FM. */
    private int pasoDialHz() {
        String modo = app.cbModo.getSelectedItem() == null ? "" : app.cbModo.getSelectedItem().toString();
        if (modo.equals("FM")) return 1000;
        if (modo.equals("AM")) return 100;
        return 10;
    }

    /** El dial ha girado "pasos" (positivo = a la derecha, sube la frecuencia). */
    void moverDial(int pasos) {
        if (pasos == 0) return;
        if (esBandaCB()) {
            // En CB, cada veinteavo de vuelta (o cada clic de la rueda) es un canal
            pasosCanalDial += pasos;
            int umbral = DialEmisora.PASOS_POR_VUELTA / 20;
            while (Math.abs(pasosCanalDial) >= umbral) {
                int s = pasosCanalDial > 0 ? 1 : -1;
                pasosCanalDial -= s * umbral;
                cambiarCanal(s);
            }
            return;
        }
        if (enRadio) {   // 2.74: como los canales de CB: cada clic de la rueda, 0,1 MHz
            pasosCanalDial += pasos;
            int umbral = DialEmisora.PASOS_POR_VUELTA / 20, n = pasosCanalDial / umbral;
            pasosCanalDial -= n * umbral;
            if (n == 0) return;
            hzRaton = Math.round(dialHz() / 100_000.0) * 100_000 + n * 100_000L;
            ponerFrecuenciaDial(hzRaton);
            return;
        }
        pasosCanalDial = 0;
        long hz = dialHz();
        if (hz <= 0) {
            String banda = app.cbBanda.getSelectedItem() == null ? "" : app.cbBanda.getSelectedItem().toString();
            Integer inicio = INICIO_BANDA_HZ.get(banda);
            if (inicio == null) return;
            hz = inicio;
        }
        int paso = pasoDialHz();
        long nuevo = (hz / paso) * paso + (long) pasos * paso;
        if (hz % paso != 0 && pasos < 0) nuevo += paso;   // primero se ajusta al paso redondo
        hzRaton = nuevo;
        ponerFrecuenciaDial(nuevo);
    }

    /** Botón de ajuste fino: un toque mueve 10 Hz; si se deja pulsado, sigue moviendo (cada vez más rápido). */
    // ===================== SEND (transmitir con la emisora) =====================
    static final int PM_RX = 0x200000;
    private static final int SEND_MAX_SEGUNDOS = 180;   // corte automático: 3 minutos
    JButton btnSend;
    volatile boolean txPedidoSend = false;
    private javax.swing.Timer corteSend;
    private long inicioSendMs = 0;

    JButton crearBotonSend() {
        JButton b = new JButton("SEND");
        b.setUI(new BotonEmisoraUI() {
            @Override public void paint(Graphics g0, JComponent c) {
                if (!Boolean.TRUE.equals(c.getClientProperty("tx"))) { super.paint(g0, c); return; }
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int w = c.getWidth(), h = c.getHeight();
                g.setPaint(new GradientPaint(0, 0, new Color(230, 40, 40), 0, h, new Color(150, 10, 10)));
                g.fillRoundRect(0, 0, w - 1, h - 1, 7, 7);
                g.setColor(new Color(60, 0, 0));
                g.drawRoundRect(0, 0, w - 1, h - 1, 7, 7);
                g.setColor(Color.WHITE);
                g.setFont(c.getFont());
                FontMetrics fm = g.getFontMetrics();
                String t = ((AbstractButton) c).getText();
                g.drawString(t, (w - fm.stringWidth(t)) / 2, (h - fm.getHeight()) / 2 + fm.getAscent());
                g.dispose();
            }
        });
        b.setFont(new Font("Arial", Font.BOLD, 13));
        b.setMargin(new Insets(2, 3, 2, 3));
        b.setFocusable(false);
        b.setPreferredSize(new Dimension(122, 28));
        b.setToolTipText("<html>Pone la emisora a <b>transmitir</b> (como su tecla SEND/MOX). Otra pulsación la vuelve a recepción.<br>"
                + "Por seguridad vuelve sola a recepción a los 3 minutos. Necesita el CAT conectado.</html>");
        b.addActionListener(e -> pulsarSend());
        // El botón se pone rojo mientras la emisora transmite (también si se transmite con el micro)
        new javax.swing.Timer(250, e -> {
            boolean tx = app.catConectado && (txPedidoSend || emisoraTransmitiendo);
            if (!Boolean.valueOf(tx).equals(b.getClientProperty("tx"))) {
                b.putClientProperty("tx", tx);
                b.repaint();
            }
            String txt = txPedidoSend && app.catConectado ? "TX " + Math.max(0, SEND_MAX_SEGUNDOS - (System.currentTimeMillis() - inicioSendMs) / 1000) + " s"
                    : tx ? "TX" : "SEND";
            if (!txt.equals(b.getText())) b.setText(txt);
            avisarSiTransmiteEnOtra(tx);
        }).start();
        return b;
    }

    /** 2.78: la FTX-1, transmitiendo por el VFO B, puede decir que está en otra frecuencia. No se sabe si sale por ahí de verdad: que lo mire en su pantalla. */
    private long avisadaOtra = 0;
    private void avisarSiTransmiteEnOtra(boolean tx) {
        long otra = tx && RigDirecto.actual instanceof RigDirecto rd ? rd.transmiteEnOtra() : 0;
        if (!tx) avisadaOtra = 0;
        if (otra == 0 || otra == avisadaOtra) return;
        avisadaOtra = otra;
        String t = String.format(java.util.Locale.GERMANY, "OJO: al transmitir, la emisora dice que está en %,d y no en %,d. Mira su pantalla.", otra, ultimaFreqCatHz);
        app.lblEstado.setText(t);
        VentanaDigitales.avisoDeLaEmisora(t);
    }

    private void pulsarSend() {
        if (vozDelPc() && RepetirCq.llamando()) { RepetirCq.pararDesdeFuera(); return; }      // 2.58
        if (txPedidoSend || emisoraTransmitiendo) {
            pararSend("Recepción");
            return;
        }
        if (!app.catConectado) {
            JOptionPane.showMessageDialog(app, "Primero pulsa \"Conectar CAT\".", "SEND", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (!AvisoPotencia.dejar(this, app, AvisoPotencia.HABLANDO) || !app.catConectado) return;      // 2.57: FT-857 y 897: dice a qué potencia está y pregunta
        txPedidoSend = true;
        inicioSendMs = System.currentTimeMillis();
        enviarOrden("Transmitiendo (SEND)", rig -> rig.put("Tx", PM_TX));
        if (corteSend == null) {
            corteSend = new javax.swing.Timer(SEND_MAX_SEGUNDOS * 1000, e -> {
                if (!txPedidoSend) return;
                pararSend("Corte automático a los 3 minutos");
                app.lblEstado.setText("SEND: la emisora ha vuelto a recepción sola (máximo 3 minutos transmitiendo)");
            });
            corteSend.setRepeats(false);
        }
        corteSend.restart();
        app.lblEstado.setText("SEND: la emisora está transmitiendo. Pulsa otra vez para volver a recepción.");
    }

    /** La ventana DIGITALES ha puesto la emisora a transmitir (si se desconecta el CAT, se vuelve a recepción). */
    volatile boolean txDigitales = false;

    /** PTT de la ventana DIGITALES: la misma orden que el botón SEND, sin su temporizador de 3 minutos. */
    void pttDigitales(boolean transmitir) throws Exception {
        if (!app.catConectado) throw new Exception("el CAT no está conectado");
        txDigitales = transmitir;
        ordenesCat.add(rig -> rig.put("Tx", transmitir ? PM_TX : PM_RX));
    }

    /** Vuelve la emisora a recepción. */
    void pararSend(String motivo) {
        txPedidoSend = false;
        if (corteSend != null) corteSend.stop();
        if (app.catConectado) ordenesCat.add(rig -> rig.put("Tx", PM_RX));
        if (motivo != null && app.lblEstado != null && !motivo.startsWith("Corte")) app.lblEstado.setText("SEND: recepción");
    }

    JButton crearBotonFino(String texto, int signo) {
        JButton b = botonCtrl(texto);   // mismo aspecto que los botones de la emisora
        b.setFont(new Font("Arial", Font.BOLD, 12));
        b.setMargin(new Insets(0, 0, 0, 0));
        b.setPreferredSize(new Dimension(58, 24));
        b.setToolTipText(signo > 0 ? "Subir la frecuencia 10 Hz (déjalo pulsado para seguir subiendo)"
                : "Bajar la frecuencia 10 Hz (déjalo pulsado para seguir bajando)");
        int[] repeticiones = {0};
        javax.swing.Timer repetir = new javax.swing.Timer(80, e -> {
            repeticiones[0]++;
            moverFino(signo);
            if (repeticiones[0] > 25) moverFino(signo);   // tras 2 segundos, al doble de velocidad
        });
        repetir.setInitialDelay(450);
        b.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e) || !b.isEnabled()) return;
                repeticiones[0] = 0;
                moverFino(signo);
                repetir.restart();
            }
            @Override public void mouseReleased(MouseEvent e) { repetir.stop(); }
            @Override public void mouseExited(MouseEvent e) { repetir.stop(); }
        });
        return b;
    }

    /** Botones UP / DOWN: ajuste fino de 10 Hz (también en CB, para afinar el canal). */
    private void moverFino(int signo) {
        long hz = dialHz();
        if (hz <= 0) {
            String banda = app.cbBanda.getSelectedItem() == null ? "" : app.cbBanda.getSelectedItem().toString();
            Integer inicio = INICIO_BANDA_HZ.get(banda);
            if (inicio == null) return;
            hz = inicio;
        }
        ponerFrecuenciaDial(hz + signo * 10L);
    }

    /** Pone la frecuencia que ha dado el dial (o los botones UP / DOWN) y, con CAT, la manda a la emisora. */
    private void ponerFrecuenciaDial(long nuevo) {
        if (nuevo < 100_000 || nuevo > 470_000_000) return;
        String f = String.format(java.util.Locale.GERMANY, "%,d", nuevo);
        boolean rxIgual = app.txtFreqRx.getText().isEmpty() || app.txtFreqRx.getText().equals(app.txtFreqTx.getText());
        ultimaCifraEscritaMs = System.currentTimeMillis();   // que la lectura del CAT no lo pise mientras giras
        app.txtFreqTx.setText(f);
        if (rxIgual) app.txtFreqRx.setText(f);
        ajustarBandaYModo(nuevo, false);   // el dial solo cambia la banda; el modo lo elige el operador
        if (app.catConectado) {
            // A la emisora se le manda la última frecuencia cada décima de segundo mientras se gira
            hzDialPendiente = nuevo;
            if (envioDial == null) {
                envioDial = new javax.swing.Timer(100, e -> {
                    final int hzEnvio = (int) hzDialPendiente;
                    if (hzEnvio <= 0 || !app.catConectado) return;
                    hzDialPendiente = -1;
                    ultimaCifraEscritaMs = System.currentTimeMillis();
                    enviarOrden(String.format(java.util.Locale.GERMANY, "QSY %,.3f kHz", hzEnvio / 1000.0),
                            rig -> ponerFrecuenciaEmisora(rig, hzEnvio));
                });
                envioDial.setRepeats(false);
            }
            if (!envioDial.isRunning()) envioDial.start();
        }
        refrescarFrontal();
    }

    /**
     * Mando redondo de sintonía: se gira pinchando con el botón izquierdo y haciendo círculos con el ratón
     * (o con la rueda del ratón). Avisa de cuántos pasos se ha girado: a la derecha sube, a la izquierda baja.
     */
    static class DialEmisora extends JComponent {
        static final int PASOS_POR_VUELTA = 200;
        private final java.util.function.IntConsumer alGirar;
        private double angulo = -Math.PI / 2;   // posición del hoyuelo (arriba)
        private double anguloRaton, acumulado;
        private long ultimoMovimiento;
        private boolean girando;
        private java.awt.image.BufferedImage metal, resplandor;   // la cara del mando (no gira: solo gira el hoyuelo, como los brillos de verdad) y la luz
        private String firma = "";
        /** 2.49 (elegida por Javier el 25-dic-2026): la luz es azul, está apagada y solo se enciende al girar. */
        static final Color LUZ = new Color(65, 151, 255);
        private static final double BRILLO = .95;
        private float luz;   // de 0 (apagada) a 1
        private long ultimaLuz;
        private final javax.swing.Timer tiempoLuz = new javax.swing.Timer(20, e -> pasoLuz());

        DialEmisora(java.util.function.IntConsumer alGirar) {
            this.alGirar = alGirar;
            int lado = LibroGuardiaUI.PANTALLA_PEQUENA ? 84 : 118;
            setPreferredSize(new Dimension(lado, lado));
            setMinimumSize(new Dimension(lado, lado));
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText("Sintonía: pincha con el botón izquierdo y haz círculos (a la derecha sube). También con la rueda del ratón.");
            MouseAdapter raton = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) return;
                    girando = true;
                    anguloRaton = anguloDe(e);
                    ultimoMovimiento = System.currentTimeMillis();
                    encender();
                    repaint();
                }
                @Override public void mouseDragged(MouseEvent e) {
                    if (!girando) return;
                    double a = anguloDe(e);
                    double d = a - anguloRaton;
                    while (d > Math.PI) d -= 2 * Math.PI;
                    while (d < -Math.PI) d += 2 * Math.PI;
                    double cx = getWidth() / 2.0, cy = getHeight() / 2.0;
                    if (Math.hypot(e.getX() - cx, e.getY() - cy) < 6) return;   // en el mismo centro no se sabe hacia dónde
                    anguloRaton = a;
                    girar(d);
                }
                @Override public void mouseReleased(MouseEvent e) { girando = false; repaint(); }
                @Override public void mouseMoved(MouseEvent e) { girando = false; }   // sin el botón pulsado no se gira (por si se soltó encima de otra ventana)
                @Override public void mouseWheelMoved(java.awt.event.MouseWheelEvent e) {
                    // Cada "clic" de la rueda: 10 pasos (hacia arriba sube)
                    luz = 1;
                    encender();
                    girar(-e.getWheelRotation() * 10 * 2 * Math.PI / PASOS_POR_VUELTA);
                }
            };
            addMouseListener(raton);
            addMouseMotionListener(raton);
            addMouseWheelListener(raton);
        }

        /** Mientras se gira, la luz sube en una décima de segundo; al soltar se apaga poco a poco (unas ocho décimas). */
        private void pasoLuz() {
            long ahora = System.nanoTime();
            float dt = Math.min(.05f, (ahora - ultimaLuz) / 1e9f);
            ultimaLuz = ahora;
            if (!isShowing()) girando = false;
            luz = girando ? Math.min(1, luz + dt * 9) : Math.max(0, luz - dt * 1.3f);
            if (!girando && luz <= 0) tiempoLuz.stop();
            repaint();
        }

        private void encender() {
            if (tiempoLuz.isRunning()) return;
            ultimaLuz = System.nanoTime();
            tiempoLuz.start();
        }

        private double anguloDe(MouseEvent e) {
            return Math.atan2(e.getY() - getHeight() / 2.0, e.getX() - getWidth() / 2.0);
        }

        /** d en radianes; positivo = sentido de las agujas del reloj. Si se gira deprisa, avanza más. */
        private void girar(double d) {
            long ahora = System.currentTimeMillis();
            long dt = Math.max(1, ahora - ultimoMovimiento);
            ultimoMovimiento = ahora;
            double vueltasPorSegundo = Math.abs(d) / (2 * Math.PI) / (dt / 1000.0);
            int multiplicador = vueltasPorSegundo > 2.0 ? 5 : vueltasPorSegundo > 1.0 ? 2 : 1;
            angulo += d;
            acumulado += d * PASOS_POR_VUELTA / (2 * Math.PI);
            int pasos = (int) acumulado;   // se queda con la parte entera (hacia cero)
            acumulado -= pasos;
            repaint();
            if (pasos != 0 && alGirar != null) alGirar.accept(pasos * multiplicador);
        }

        /** 2.46 (dibujo de Javier): mando de metal cepillado. 2.49: con una línea de luz azul que solo se enciende al girarlo. */
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            int lado = Math.min(getWidth(), getHeight());
            double cx = getWidth() / 2.0, cy = getHeight() / 2.0, u = lado / 118.0, esc = Math.max(1, g.getTransform().getScaleX());   // medidas pensadas para 118 puntos
            double linea = Math.max(1.3, 1.5 * u), halo = 7 * u, rl = 58.6 * u - halo - linea / 2, rm = rl - linea / 2 - 2 * u;   // grosor, resplandor, radio de la línea y del mando
            String ahora = lado + "@" + esc;
            if (!ahora.equals(firma)) {
                metal = caraMetal(rm, esc);
                resplandor = resplandor(lado, rl, rm, halo + linea / 2, esc);
                firma = ahora;
            }
            // El hueco oscuro que rodea al mando y la línea apagada
            double f = BRILLO * luz;
            g.setColor(new Color(8, 12, 19));
            g.fill(circulo(cx, cy, rl));
            aro(g, cx, cy, rl, linea, new Color(70, 82, 104), .55 * (1 - f));
            // El resplandor, hacia fuera y dentro del hueco
            if (luz > 0) {
                Composite antes = g.getComposite();
                g.setComposite(AlphaComposite.SrcOver.derive(Math.min(1f, luz)));
                double w = resplandor.getWidth() / esc;
                g.drawImage(resplandor, new java.awt.geom.AffineTransform(1 / esc, 0, 0, 1 / esc, cx - w / 2, cy - w / 2), null);
                g.setComposite(antes);
            }
            // La sombra del mando, hacia abajo a la derecha
            Shape corte = g.getClip();
            g.clip(circulo(cx, cy, rl - linea / 2));
            g.setColor(new Color(0, 0, 0, 71));
            for (int k = 4; k > 0; k--) g.fill(circulo(cx + 1.1 * u, cy + 1.7 * u, rm + k * .8 * u));
            g.setClip(corte);
            // La línea de luz, más clara por el centro
            if (luz > 0) {
                aro(g, cx, cy, rl, linea, LUZ, f);
                aro(g, cx, cy, rl, linea * .45, new Color(170, 208, 255), f * (.45 + .55 * luz));
            }
            // Mando de metal
            g.setPaint(new TexturePaint(metal, new java.awt.geom.Rectangle2D.Double(cx - rm, cy - rm, 2 * rm, 2 * rm)));
            g.fill(circulo(cx, cy, rm));
            aro(g, cx, cy, rm, 1, new Color(20, 24, 32), .75);
            // Hoyuelo para el dedo
            double rd = rm * 0.155, dd = rm * 0.68;
            double hx = cx + Math.cos(angulo) * dd, hy = cy + Math.sin(angulo) * dd;
            g.setPaint(new GradientPaint((float) hx, (float) (hy - rd), new Color(150, 154, 163), (float) hx, (float) (hy + rd), new Color(238, 240, 244)));
            g.fill(new java.awt.geom.Ellipse2D.Double(hx - rd, hy - rd, 2 * rd, 2 * rd));
            g.setColor(new Color(90, 94, 104, 150));
            g.setStroke(new BasicStroke(1f));
            g.draw(new java.awt.geom.Ellipse2D.Double(hx - rd - 1, hy - rd - 1, 2 * rd + 2, 2 * rd + 2));
            g.setColor(Color.WHITE);
            g.setStroke(new BasicStroke(1.7f));
            g.draw(new java.awt.geom.Ellipse2D.Double(hx - rd, hy - rd, 2 * rd, 2 * rd));
            g.dispose();
        }

        private static java.awt.geom.Ellipse2D circulo(double x, double y, double r) { return new java.awt.geom.Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r); }

        private static void aro(Graphics2D g, double x, double y, double r, double grosor, Color c, double alfa) {
            g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) Math.round(255 * Math.max(0, Math.min(1, alfa)))));
            g.setStroke(new BasicStroke((float) grosor));
            g.draw(circulo(x, y, r));
        }

        /** El resplandor, punto a punto: con el degradado redondo de Java se ve una rayita en el centro. */
        private static java.awt.image.BufferedImage resplandor(double lado, double rl, double rm, double halo, double esc) {
            int n = 2 * (int) Math.ceil((lado * esc + 2) / 2);
            java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(n, n, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
                double d = Math.hypot(x + .5 - n / 2.0, y + .5 - n / 2.0) / esc, t = (d - rl) / halo, a = 0;
                if (t >= 0 && t < 1) a = .75 * Math.exp(-3.2 * t * t) * (1 - t);
                else if (t < 0 && d > rm - 1) a = .4 * (d - rm + 1) / (rl - rm + 1);
                im.setRGB(x, y, (int) Math.round(255 * BRILLO * a) << 24 | LUZ.getRGB() & 0xFFFFFF);
            }
            return im;
        }

        /** Un brillo (o una sombra) en abanico, centrado en un ángulo. */
        private static double brillo(double t, double centro, double ancho, double cuanto) {
            double d = Math.abs(t - centro);
            if (d > Math.PI) d = 2 * Math.PI - d;
            return cuanto * Math.exp(-d * d / (ancho * ancho));
        }

        /** Metal cepillado: brillos en abanico desde el centro, rayitas finas en círculo y el canto redondeado. */
        private static java.awt.image.BufferedImage caraMetal(double radio, double esc) {
            int n = (int) Math.ceil(2 * radio * esc);
            java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(n, n, java.awt.image.BufferedImage.TYPE_INT_RGB);
            java.util.Random azar = new java.util.Random(26);
            double[] raya = new double[n + 2];
            for (int k = 0; k < raya.length; k++) raya[k] = (azar.nextDouble() - .5) * .022;
            double c = (n - 1) / 2.0;
            for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
                double suma = 0;
                for (int s = 0; s < 9; s++) suma += luz(x + (s % 3 - 1) / 3.0 - c, y + (s / 3 - 1) / 3.0 - c, radio * esc, raya);   // 9 muestras por punto: sin dientes
                int g = (int) Math.round(suma / 9 * 248);
                im.setRGB(x, y, g << 16 | Math.min(255, g + 1) << 8 | Math.min(255, g + 5));
            }
            return im;
        }

        private static double luz(double dx, double dy, double radio, double[] raya) {
            double d = Math.hypot(dx, dy), t = Math.atan2(dy, dx), q = d / radio;
            double v = .76 + brillo(t, -1.95, .55, .24) + brillo(t, 1.10, .50, .24) + brillo(t, -.45, .42, .15) + brillo(t, 2.75, .40, .16)
                    - brillo(t, -2.85, .36, .34) - brillo(t, .35, .40, .22) - brillo(t, -1.15, .26, .13) - brillo(t, 1.95, .34, .20) + raya[Math.min(raya.length - 1, (int) d)];
            if (q > .90) {   // canto: claro, y más oscuro hacia fuera
                double b = (q - .90) / .10;
                v = v * .35 + .65 * (.93 - .16 * dy / Math.max(1, d)) - b * b * .30;
            } else if (q > .885) v -= .13;   // la línea que separa la cara del canto
            return Math.max(.12, Math.min(1, v));
        }
    }

    /** Pone la frecuencia de un canal en el contacto y, con CAT, en la emisora. */
    private void irACanal(int canal) {
        if (canal < 1 || canal > 40) return;
        int hz = CANALES_CB_HZ[canal - 1];
        if (!esBandaCB() && comboContiene(app.cbBanda, "CB")) {
            bandaPuestaPorFrecuencia = true;
            try { app.cbBanda.setSelectedItem("CB"); } finally { bandaPuestaPorFrecuencia = false; }
        }
        String f = String.format(java.util.Locale.GERMANY, "%,d", hz);
        app.txtFreqTx.setText(f);
        app.txtFreqRx.setText(f);
        if (app.catConectado) {
            ultimaCifraEscritaMs = System.currentTimeMillis();   // que la lectura no lo pise mientras la emisora cambia
            enviarOrden("canal " + canal, rig -> ponerFrecuenciaEmisora(rig, hz));
        }
        refrescarFrontal();
    }

    /** Canal siguiente (+1) o anterior (-1). Si la frecuencia no es de un canal, va al más cercano en ese sentido. */
    private void cambiarCanal(int sentido) {
        long hz = herciosDeCampo(app.txtFreqTx);
        int actual = hz > 0 ? canalDeFrecuencia(hz) : 0;
        int nuevo;
        if (actual > 0) {
            nuevo = actual + sentido;
            if (nuevo < 1) nuevo = 40;
            if (nuevo > 40) nuevo = 1;
        } else {
            // el canal más cercano por encima (subir) o por debajo (bajar)
            nuevo = sentido > 0 ? 1 : 40;
            long mejor = Long.MAX_VALUE;
            for (int k = 0; k < 40 && hz > 0; k++) {
                long d = (CANALES_CB_HZ[k] - hz) * sentido;
                if (d > 0 && d < mejor) { mejor = d; nuevo = k + 1; }
            }
        }
        irACanal(nuevo);
    }

    private JButton botonFlechaCanal(String texto, int sentido) {
        // Pequeñas y con los colores de la pantalla (fondo oscuro, flecha y borde en ámbar)
        JButton b = new JButton(texto);
        b.setFont(new Font("Arial", Font.BOLD, 9));
        b.setMargin(new Insets(0, 0, 0, 0));
        b.setFocusable(false);
        b.setContentAreaFilled(false);
        b.setOpaque(true);
        b.setBackground(app.TEMA_CAMPO);
        b.setForeground(app.TEMA_AMBAR);
        b.setBorder(BorderFactory.createLineBorder(new Color(app.TEMA_AMBAR.getRed(), app.TEMA_AMBAR.getGreen(), app.TEMA_AMBAR.getBlue(), 160), 1, true));
        b.setPreferredSize(new Dimension(20, 16));
        b.setCursor(new Cursor(Cursor.HAND_CURSOR));
        b.addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { b.setBackground(new Color(40, 55, 75)); }
            @Override public void mouseExited(MouseEvent e) { b.setBackground(app.TEMA_CAMPO); }
            @Override public void mousePressed(MouseEvent e) { b.setBackground(new Color(70, 60, 30)); }
            @Override public void mouseReleased(MouseEvent e) { b.setBackground(new Color(40, 55, 75)); }
        });
        b.setToolTipText(sentido > 0 ? "Canal siguiente" : "Canal anterior");
        b.addActionListener(e -> cambiarCanal(sentido));
        return b;
    }

    /** «CANAL nn» con las flechas ▲ ▼, en la fila de arriba de la pantalla (2.46: en una línea). Solo se ve en CB. */
    private JPanel crearRecuadroCanal() {
        boolean peq = LibroGuardiaUI.PANTALLA_PEQUENA;
        JPanel caja = new JPanel(new BorderLayout(4, 0));
        caja.setOpaque(false);
        caja.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(app.TEMA_AMBAR, 1, true),
                BorderFactory.createEmptyBorder(0, 5, 0, 4)));
        JLabel tit = new JLabel("CANAL", SwingConstants.CENTER);
        tit.setFont(new Font("Arial", Font.BOLD, peq ? 9 : 10));
        tit.setForeground(app.TEMA_AMBAR);
        lblCanalLcd = new JLabel("--", SwingConstants.CENTER) {
            @Override protected void paintComponent(Graphics g) {
                // El número del canal también con cifras de 7 segmentos
                FontMetrics fm = getFontMetrics(getFont());
                int cw = fm.charWidth('0'), alto = Math.min(getHeight() - 5, fm.getAscent());
                String t = getText() == null ? "" : getText();
                if (t.length() == 1) t = " " + t;
                int x = (getWidth() - cw * t.length()) / 2, y = (getHeight() - alto) / 2;
                pintarSieteSegmentos((Graphics2D) g, t, x, y, cw, alto, getForeground());
            }
        };
        lblCanalLcd.setFont(new Font("Monospaced", Font.BOLD, peq ? 15 : 17));
        lblCanalLcd.setForeground(app.TEMA_AMBAR);
        lblCanalLcd.setPreferredSize(new Dimension(lblCanalLcd.getFontMetrics(lblCanalLcd.getFont()).stringWidth("40") + 2, 10));
        caja.add(tit, BorderLayout.WEST);
        caja.add(lblCanalLcd, BorderLayout.CENTER);
        JPanel flechas = new JPanel(new GridLayout(1, 2, 3, 0));
        flechas.setOpaque(false);
        flechas.add(botonFlechaCanal("▲", +1));
        flechas.add(botonFlechaCanal("▼", -1));
        panelCanalLcd = new JPanel(new BorderLayout(5, 0));   // separación entre el canal y las flechas
        panelCanalLcd.setOpaque(false);
        panelCanalLcd.add(caja, BorderLayout.CENTER);
        panelCanalLcd.add(flechas, BorderLayout.EAST);
        Dimension d = panelCanalLcd.getPreferredSize();
        panelCanalLcd.setPreferredSize(new Dimension(d.width, peq ? 17 : 20));
        panelCanalLcd.setVisible(false);
        return panelCanalLcd;
    }

    /** Pestaña con los 40 canales (8 x 5). */
    private JPanel crearPanelCanales() {
        final boolean estrecho = LibroGuardiaUI.ANCHO_MAPA < 300;   // 2.49: en las pantallas cuadradas la frecuencia salía cortada
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.setBackground(new Color(15, 24, 38));
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(app.TEMA_LINEA),
                estrecho ? BorderFactory.createEmptyBorder(8, 4, 8, 4) : BorderFactory.createEmptyBorder(8, 8, 8, 8)));
        JLabel tit = rotuloSeccion("40 CANALES  ·  pulsa uno para ir a esa frecuencia");
        JPanel rejilla = new JPanel(new GridLayout(5, 8, estrecho ? 2 : 3, 3));
        rejilla.setOpaque(false);
        for (int k = 0; k < 40; k++) {
            int canal = k + 1;
            JButton b = new JButton("<html><center><b style='font-size:11px'>" + canal + "</b><br>"
                    + "<span style='font-size:" + (estrecho ? 7 : 8) + "px'>" + String.format(java.util.Locale.US, "%.3f", CANALES_CB_HZ[k] / 1e6)
                    + "</span></center></html>");
            b.setUI(new BotonEmisoraUI());   // mismo estilo que bandas y modos: texto blanco, naranja el canal en uso
            b.setForeground(Color.WHITE);
            b.setFocusable(false);
            b.setMargin(new Insets(2, 0, 2, 0));
            if (LibroGuardiaUI.PANTALLA_PEQUENA) b.setBorder(BorderFactory.createEmptyBorder());   // 2.49: todo el ancho para la frecuencia
            b.setToolTipText("Canal " + canal + ": " + String.format(java.util.Locale.US, "%.3f MHz", CANALES_CB_HZ[k] / 1e6)
                    + (canal == 9 ? " (emergencias)" : canal == 19 ? " (carretera)" : ""));
            if (canal == 9 || canal == 19) {
                b.setBorder(BorderFactory.createLineBorder(new Color(216, 160, 48), LibroGuardiaUI.PANTALLA_PEQUENA ? 1 : 2));
                b.setBorderPainted(true);
            }
            b.addActionListener(e -> irACanal(canal));
            botonesCanal[k] = b;
            rejilla.add(b);
        }
        JLabel nota = new JLabel("Borde dorado: canal 9 (emergencias) y 19 (carretera)");
        nota.setFont(new Font("Arial", Font.PLAIN, 10));
        nota.setForeground(new Color(143, 166, 200));
        p.add(tit, BorderLayout.NORTH);
        p.add(rejilla, BorderLayout.CENTER);
        p.add(nota, BorderLayout.SOUTH);
        return p;
    }

    /** Canal en pantalla, canal iluminado en la pestaña, y la pestaña que aparece/desaparece con la banda CB. */
    private void refrescarCanalesCB() {
        if (panelCanalLcd == null) return;
        boolean enCB = esBandaCB();
        long hz = herciosDeCampo(app.txtFreqTx);
        int canal = hz > 0 ? canalDeFrecuencia(hz) : 0;
        if (panelCanalLcd.isVisible() != enCB) panelCanalLcd.setVisible(enCB);
        String t = canal > 0 ? String.valueOf(canal) : "--";
        if (!t.equals(lblCanalLcd.getText())) lblCanalLcd.setText(t);
        for (int k = 0; k < 40; k++) {
            if (botonesCanal[k] == null) continue;
            boolean enUso = k + 1 == canal;
            if (enUso == Boolean.TRUE.equals(botonesCanal[k].getClientProperty(BotonEmisoraUI.EN_USO))) continue;
            botonesCanal[k].putClientProperty(BotonEmisoraUI.EN_USO, enUso);
            botonesCanal[k].setForeground(enUso ? Color.BLACK : Color.WHITE);   // el texto es HTML: sale con el color del botón
        }
        if (tabCanales != null && enCB != estabaEnCB) {
            estabaEnCB = enCB;
            tabCanales.setVisible(enCB);
            if (enCB) {
                tabCanales.setSelected(true);
                verCanalesCB();
            } else if (tabCanales.isSelected()) {
                verPestanaEnUso(emisoraAntesDeCB);   // 2.50: antes iba siempre al MAPA, y había que volver a pinchar en la emisora
            }
        }
    }

    private JPanel zonaCanales;
    private boolean emisoraAntesDeCB;   // 2.50: antes de los CANALES CB, ¿se veían los mandos de la emisora?

    private void verCanalesCB() {
        if (!zonaCanales.isVisible()) emisoraAntesDeCB = panelEmisoraActual != null && panelEmisoraActual.isVisible();
        cartasDerecha.show(contenidoDerecha, "CANALES");
    }

    /** Inicio de cada banda (Región 1). */
    private static final Map<String, Integer> INICIO_BANDA_HZ = Map.ofEntries(
            Map.entry("160m", 1_810_000), Map.entry("80m", 3_500_000), Map.entry("60m", 5_351_500),
            Map.entry("40m", 7_000_000), Map.entry("30m", 10_100_000), Map.entry("20m", 14_000_000),
            Map.entry("17m", 18_068_000), Map.entry("15m", 21_000_000), Map.entry("12m", 24_890_000),
            Map.entry("10m", 28_000_000), Map.entry("6m", 50_000_000), Map.entry("2m", 144_000_000),
            Map.entry("70cm", 430_000_000), Map.entry("CB", 27_265_000));   // CB: canal 26 (en honor al radioclub CS26)

    private static final int PM_PARAM_FREQ = 0x2, PM_PARAM_FREQA = 0x4, PM_PARAM_FREQB = 0x8;

    /**
     * Cambia la frecuencia de la emisora. Algunas emisoras (como la TS-870 en OmniRig) no aceptan la frecuencia
     * "general", solo la del VFO A o B: entonces se escribe en el VFO que esté en uso.
     */
    static void ponerFrecuenciaEmisora(RigCat rig, int hz) {
        boolean general = false;
        try { general = rig.seEscribe(PM_PARAM_FREQ); } catch (Exception ignored) { }
        if (general) {
            rig.put("Freq", hz);
            return;
        }
        boolean enB = false;
        try {
            int v = rig.getInt("Vfo");
            enB = v == PM_VFOB || v == PM_VFOBB || v == PM_VFOBA;
        } catch (Exception ignored) { }
        rig.put(enB ? "FreqB" : "FreqA", hz);
    }

    /**
     * 2.50: a una frecuencia y en un modo. Al cambiar de modo, la FT-891 mueve la frecuencia lo que tenga puesto en PITCH (de 40 m en LSB
     * al canal 19 en AM se quedaba 610 Hz por encima: visto con la de Javier). Por eso, después del modo, la frecuencia otra vez.
     */
    static void ponerFrecuenciaYModo(RigCat rig, int hz, int modo) {
        ponerFrecuenciaEmisora(rig, hz);
        if (modo == 0) return;
        VentanaDigitales.ponerModoEmisora(rig, modo);
        ponerFrecuenciaEmisora(rig, hz);
    }

    /** Botón de banda: la pone en el contacto (inicio de banda y su modo) y, con CAT, en la emisora. */
    private void elegirBanda(String banda) {
        if (!comboContiene(app.cbBanda, banda)) return;
        app.cbBanda.setSelectedItem(banda);
        LibroGuardiaUI.InfoBanda info = app.CONFIG_BANDAS.get(banda);
        // Se va al INICIO de la banda, con el modo habitual de la banda
        Integer inicio = INICIO_BANDA_HZ.get(banda);
        if (info != null && inicio != null) {
            String f = String.format(java.util.Locale.GERMANY, "%,d", inicio);
            frecuenciaPorPrograma = true;
            try { app.txtFreqTx.setText(f); app.txtFreqRx.setText(f); } finally { frecuenciaPorPrograma = false; }
            app.cbModo.setSelectedItem(info.modo);
        }
        if (app.catConectado && info != null && inicio != null) {
            int hz = inicio;
            int modoBanda = codigoModoOmniRig(info.modo, hz);
            EmisoraConfig em = emisoraActiva();
            if (em != null && hz > topeHz(em.modelo)) avisoCtrl("La " + em.nombre + " no llega a " + banda + ": no se le ha mandado nada");
            else enviarOrden("banda " + banda, rig -> ponerFrecuenciaYModo(rig, hz, modoBanda));
        }
        refrescarFrontal();
    }

    /**
     * 2.50: hasta dónde llegan las Yaesu que solo tienen HF y 6 m. Con los botones de 2 m y 70 cm no aceptaban la frecuencia, pero sí el modo:
     * se quedaban en FM en la banda en la que estuvieran (visto con la FT-891 de Javier). De las demás no se sabe: se les manda, como siempre.
     */
    static int topeHz(String modelo) {
        String m = modelo == null ? "" : modelo.toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if (m.contains("FT891")) return 56_000_000;
        if (m.contains("FT710") || m.contains("FTDX10")) return 75_000_000;   // también la FTDX101
        return Integer.MAX_VALUE;
    }

    /** Botón de modo: lo pone en el contacto y, con CAT, en la emisora. */
    private void elegirModo(String modo) {
        if (!comboContiene(app.cbModo, modo)) return;
        app.cbModo.setSelectedItem(modo);
        if (app.catConectado) {
            long hz = herciosDeTexto(app.txtFreqTx.getText());
            int codigo = codigoModoOmniRig(modo, hz);
            if (codigo != 0) ordenPropiedad("modo " + modo, "Mode", codigo);
        }
        refrescarFrontal();
    }

    /** Código de modo de OmniRig. SSB = LSB por debajo de 10 MHz y USB por encima. */
    static int codigoModoOmniRig(String modo, long hz) {
        return switch (modo) {
            case "LSB" -> PM_SSB_L;
            case "USB" -> PM_SSB_U;
            case "SSB" -> (hz > 0 && hz < 10_000_000) ? PM_SSB_L : PM_SSB_U;
            case "CW" -> PM_CW_U;
            case "AM" -> PM_AM;
            case "FM" -> PM_FM;
            case "C4FM" -> emisoraActiva() != null && emisoraActiva().modelo.contains("FTX-1") ? RigDirecto.PM_C4FM : 0;   // 2.65: en las demás, solo para el log
            default -> 0;
        };
    }

    private static final int PM_PARAM_RITOFFSET = 0x20;

    volatile long ultimaFreqCatHz = 0;
    private volatile String consultaExtra = null;
    private volatile char vfoPedido891 = 0;

    /**
     * FT-891: la emisora no tiene orden para elegir VFO A o B ni dice cuál está en uso; su tecla A/B (orden SV)
     * intercambia los dos VFO. El programa recuerda cuál se ha pedido y solo intercambia cuando hace falta.
     */
    private void pedirVfoFt891(char vfo) {
        if (!app.catConectado) { enviarOrden("", rig -> { }); return; }
        boolean quiereB = vfo == 'B';
        if (quiereB != vfoB891) ordenDirecta("VFO " + vfo, "SV;");
        marcarVfo(quiereB);
        if (lblCtrlEstado != null) { lblCtrlEstado.setForeground(new Color(140, 230, 140)); lblCtrlEstado.setText("✓ VFO " + vfo); }
    }

    JButton btnVfoA, btnVfoB;
    private volatile boolean vfoB891 = false;

    /** Enciende en naranja el botón del VFO en uso. */
    void marcarVfo(boolean enB) {
        boolean cambia = panelFtx1 && enB != vfoB891;   // 2.48
        vfoB891 = enB;
        if (cambia) cambioDeVfoFtx1();
        if (btnVfoA != null) btnVfoA.setSelected(!enB);
        if (btnVfoB != null) btnVfoB.setSelected(enB);
        if (btnVfoA != null) btnVfoA.repaint();
        if (btnVfoB != null) btnVfoB.repaint();
        if (pantallaVfo != null) pantallaVfo.refrescar();   // 2.46
    }

    /** Respuesta "FAxxxxxxxxx" de la FT-891: si el VFO en uso no es el pedido, se cambia con SV. */
    private void respuestaFaFt891(String carga) {
        char pedido = vfoPedido891;
        if (pedido == 0) return;
        vfoPedido891 = 0;
        String d = carga.replaceAll("[^0-9]", "");
        if (d.isEmpty()) return;
        long fa = Long.parseLong(d);
        boolean enA = Math.abs(fa - ultimaFreqCatHz) < 5;   // la frecuencia en uso es la del VFO A
        if ((pedido == 'A' && !enA) || (pedido == 'B' && enA)) {
            SwingUtilities.invokeLater(() -> ordenDirecta("VFO " + pedido, "SV;"));
        }
    }

    boolean avisoSinEmisoraHecho = false;

    boolean esFt891EnUso() {
        EmisoraConfig e = emisoraActiva();
        return e != null && e.es891();
    }

    /** Yaesu de CAT nuevo en uso (FT-891, FT-991, FT-710…). */
    boolean esYaesuTextoEnUso() {
        EmisoraConfig e = emisoraActiva();
        return e != null && esYaesuNuevo(e.modelo);
    }

    /** Yaesu sin orden para elegir VFO (FT-891 y FT-991): se cambia con A↔B (SV) mirando la frecuencia del VFO A. */
    boolean yaesuSinVs() {
        EmisoraConfig e = emisoraActiva();
        return e != null && (e.modelo.contains("FT-891") || e.modelo.contains("991"));
    }

    /** 2.48: FTX-1: no tiene RC, RU ni RD; el desplazamiento se manda entero y para el VFO en uso (CF001+0120). */
    private void ordenClarFtx1(int hz) {
        ordenDirecta("RIT/XIT " + (hz > 0 ? "+" : "") + hz + " Hz", String.format("CF%d01%+05d;", enVfoB() ? 1 : 0, hz));
    }

    /** FT-891: el RIT y el XIT son el CLARIFIER (orden CF0 + RX encendido + TX encendido). */
    private void ordenClarFt891(String descripcion) {
        boolean rit = tgRit != null && tgRit.isSelected(), xit = tgXit != null && tgXit.isSelected();
        ordenDirecta(descripcion, "CF0" + (rit ? 1 : 0) + (xit ? 1 : 0) + ";");
    }

    /**
     * Pone el desplazamiento del RIT/XIT. Si OmniRig sabe ponerlo directamente, se usa eso.
     * Si no (como en la TS-870), se sube o baja a pasos con las órdenes RU; / RD; de Kenwood,
     * comprobando después lo que marca la emisora y corrigiendo hasta llegar al valor pedido.
     */
    private void ajustarRitOffset(RigCat rig, int objetivo) {
        boolean directo = false;
        try { directo = rig.seEscribe(PM_PARAM_RITOFFSET); } catch (Exception ignored) { }
        if (directo) {
            rig.put("RitOffset", objetivo);
            return;
        }
        String tipo = "";
        try { tipo = rig.getTexto("RigType").toUpperCase(); } catch (Exception ignored) { }
        if (!tipo.startsWith("TS")) {
            throw new IllegalStateException("esta emisora no deja cambiar el desplazamiento desde el ordenador");
        }
        for (int intento = 0; intento < 5; intento++) {
            int actual = rig.getInt("RitOffset");
            int diferencia = objetivo - actual;
            if (Math.abs(diferencia) < 10) return;
            int pasos = Math.min(250, Math.max(1, Math.round(Math.abs(diferencia) / 10f)));
            String orden = diferencia > 0 ? "RU;" : "RD;";
            // Se mandan en grupos para no saturar el puerto
            while (pasos > 0) {
                int grupo = Math.min(25, pasos);
                rig.orden(orden.repeat(grupo));
                pasos -= grupo;
            }
            try {
                Thread.sleep(700);   // tiempo para que OmniRig vuelva a leer la emisora
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /** Lee la frecuencia escrita: 14.205.000 (Hz), 14205 o 14.205 (kHz), 14,205 (MHz). Devuelve -1 si no vale. */
    static long herciosDeTexto(String texto) {
        String t = texto == null ? "" : texto.trim();
        // Solo cifras (con o sin puntos de miles): se decide por cuántas cifras hay, como en un display
        //   1-3 cifras = MHz (7, 14, 145)   4-6 cifras = kHz (7100, 14205, 145500)   7-9 cifras = Hz (7100000)
        // (Windows sin datos de idioma escribe los miles con coma: 27,125,000 vale igual que 27.125.000)
        if (t.matches("\\d+") || t.matches("\\d{1,3}(\\.\\d{3})+") || t.matches("\\d{1,3}(,\\d{3}){2,}")) {
            String d = t.replace(".", "").replace(",", "");
            long v = Long.parseLong(d);
            long hz = d.length() <= 3 ? v * 1_000_000 : d.length() <= 6 ? v * 1000 : v;
            return (hz < 100_000 || hz > 470_000_000) ? -1 : hz;
        }
        return textoAHercios(t);
    }

    /** Con CAT: manda a la emisora la frecuencia escrita en la pantalla. */
    private void qsyDesdeCampo() {
        long hz = herciosDeTexto(app.txtFreqTx.getText());
        if (hz < 0) {
            JOptionPane.showMessageDialog(app, "Escribe la frecuencia, por ejemplo 14.205.000, 14205 (kHz) o 14,205 (MHz).",
                    "Frecuencia", JOptionPane.WARNING_MESSAGE);
            return;
        }
        final int hzInt = (int) hz;
        app.txtFreqTx.setText(String.format(java.util.Locale.GERMANY, "%,d", hz));
        app.txtFreqRx.setText(app.txtFreqTx.getText());
        enviarOrden(String.format(java.util.Locale.GERMANY, "QSY %,.3f kHz", hz / 1000.0),
                rig -> ponerFrecuenciaEmisora(rig, hzInt));
        app.txtIndicativo.requestFocusInWindow();   // deja de escribir en la frecuencia: la emisora vuelve a mandar
    }

    // ===================== FIN CONTROL DE LA EMISORA =====================
}
