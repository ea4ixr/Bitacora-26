import digitales.DescodificadorFt8;
import digitales.EmisorDigitales;
import digitales.Ft8Mensaje;
import digitales.GeneradorFtx;
import digitales.HoraNtp;
import digitales.MotorDigitales;
import digitales.PttSerie;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;

/**
 * Ventana DIGITALES: FT8 y FT4 dentro de Bitácora 26 (sin WSJT-X).
 * Escucha y descodifica; y transmite solo cuando se pulsa ACTIVAR TX (con el PTT por el CAT y varias protecciones:
 * PARAR / Esc cortan al momento, 6 minutos sin tocar nada, 5 CQ sin respuesta, solo en bandas de radioaficionado,
 * reloj desfasado, CAT o sonido perdidos).
 * Todo lo de los modos digitales está en esta ventana y en la carpeta "digitales": para quitarlo basta con
 * borrar ambos y volver a poner en el botón DIGITALES la llamada a abrirProgramaDigitales.
 */
class VentanaDigitales extends JFrame {
    private static VentanaDigitales instancia;

    /** Abre (o trae al frente) la ventana DIGITALES. */
    static void abrir(LibroGuardiaUI app) {
        if (instancia == null || !instancia.isDisplayable()) instancia = new VentanaDigitales(app);
        instancia.setVisible(true);
        instancia.setExtendedState(instancia.getExtendedState() & ~Frame.ICONIFIED);
        instancia.toFront();
    }

    /** 2.53: el botón DIGITALES. Si estaba cerrada, la emisora va a la frecuencia de FT8 (o del modo en que se abra) de su banda; si ya estaba abierta, no se mueve nada. */
    static void abrirConElBoton(LibroGuardiaUI app) {
        boolean cerrada = abiertaEn().isEmpty();
        abrir(app);
        VentanaDigitales d = instancia;
        if (cerrada) SwingUtilities.invokeLater(() -> { if (d.isDisplayable()) d.aSuFrecuencia(d.modoDeAhora(), false); });      // detrás de lo que hace ella al abrirse
    }

    // ------------------------------------------------------------------ 2.52: los ajustes de un toque la abren en su modo (idea de Javier, 26-dic-2026)
    /** En qué modo está abierta («» = cerrada). */
    static String abiertaEn() {
        if (instancia == null || !instancia.isDisplayable()) return "";
        return Boolean.TRUE.equals(wspr("estaAbierta")) ? "WSPR" : instancia.modoDeAhora();
    }
    /** La frecuencia de llamada de un modo de DIGITALES en esa banda (0 = no tiene). El de CW y los que no son de DIGITALES, ninguna. */
    static long llamada(String modo, String banda) {
        if (modo.equals("WSPR")) return wspr("llamada", banda == null ? "" : banda) instanceof Long l ? l : 0;
        String[][] t = switch (modo) { case "FT8" -> FREC_FT8; case "FT4" -> FREC_FT4; case "RTTY" -> FREC_RTTY; case "SSTV" -> FREC_SSTV; default -> new String[0][]; };
        for (String[] b : t) if (b[0].equals(banda)) return Long.parseLong(b[1]);
        return 0;
    }
    static boolean esLlamada(String modo, long hz) {
        for (String b : BANDAS_BOTONES) if (hz > 0 && llamada(modo, b) == hz) return true;
        return false;
    }

    /**
     * Se ha pulsado un ajuste que pone un modo. Con «FT8», «CW»… se abre (o se pasa) a ese modo, ya escuchando; con los demás se cierra, si no está
     * transmitiendo. La emisora ya la ha puesto el ajuste: aquí no se le manda nada.
     */
    static void porAjuste(LibroGuardiaUI app, String modo, long hz) {
        if (!modo.equals("WSPR")) wspr("cerrar");
        if (modo.equals(Ajustes.SOLO) || modo.equals(Ajustes.NADA)) {
            if (instancia != null && instancia.isDisplayable() && !instancia.transmiteAhora()) instancia.dispose();
            return;
        }
        abrir(app);
        VentanaDigitales d = instancia;
        SwingUtilities.invokeLater(() -> { if (d.isDisplayable()) d.ponerseEn(modo, hz); });      // detrás de lo que hace ella al abrirse (empezar a escuchar)
    }

    private volatile boolean cerrada = false;
    /** Ya se ha cerrado: los relojes de RTTY y de CW se paran (si no, se quedaría en la memoria cada vez que un ajuste la abre y la cierra). */
    boolean cerrada() { return cerrada; }

    /** 2.53: ¿DIGITALES está transmitiendo? */
    static boolean transmite() { return instancia != null && instancia.isDisplayable() && instancia.transmiteAhora() || Boolean.TRUE.equals(wspr("transmite")); }

    private boolean transmiteAhora() { return emisor.transmitiendo() || cw != null && cw.transmite() || rtty != null && rtty.transmite(); }

    private boolean porAjuste = false;      // lo mueve el ajuste (o la memoria): los botones de modo no
    private void ponerseEn(String modo, long hz) {
        JToggleButton b = botonesModo.get(modo);
        if (b == null || !b.isEnabled()) return;
        porAjuste = true;
        try { pasarA(modo, hz, b); } finally { porAjuste = false; }
    }
    private void pasarA(String modo, long hz, JToggleButton b) {
        if (modo.equals("WSPR")) {
            b.doClick(0);      // abre su ventana
            wspr("escucharEn", hz);
        } else {
            if (!b.isSelected()) b.doClick(0);
            if (enCw) cw.activar();
            else if (enRtty) rtty.activar();
            else if (enSstv) sstv.activar();
            else if (!btnEscuchar.isSelected()) btnEscuchar.doClick(0);
        }
        if (ControlEmisora.comboContiene(app.cbModo, modo)) app.cbModo.setSelectedItem(modo);
        app.cat.refrescarFrontal();
        ponerBandaEnLista(hz > 0 ? hz : frecuenciaEmisora());
    }

    /** La ventana de WSPR va en su propia carpeta: si no está, no pasa nada. */
    private static Object wspr(String que, Object... con) {
        try {
            Class<?>[] t = new Class<?>[con.length];
            for (int i = 0; i < con.length; i++) t[i] = con[i] instanceof Long ? long.class : con[i].getClass();
            return Class.forName("digitales.wspr.VentanaWspr").getMethod(que, t).invoke(null, con);
        } catch (Throwable e) { return null; }
    }

    // ------------------------------------------------------------------ 2.58: dos VFO a la vez (pedido por Javier, 27-dic-2026)
    /*
     * Emisoras con dos receptores: por USB mandan el VFO A (MAIN) por el canal izquierdo y el B (SUB) por el derecho. Dos motores, uno por canal.
     * Se trabaja con uno de los dos (enB), que es siempre el que está en uso en la emisora: por él se transmite. Al elegir una estación del
     * otro, se cambia, y no se transmite nada hasta que la emisora confirma que está en ese VFO, que transmite por él y que no hay SPLIT.
     */
    private long hzDe(char vfo) { return RigDirecto.actual instanceof RigDirecto rd ? rd.hzVfo(vfo == 'B') : 0; }
    private String bandaDe(char vfo) { long hz = hzDe(vfo); String b = hz > 0 ? app.bandaPorFrecuencia(hz) : null; return b == null ? "" : b; }

    /** Por qué no se pueden escuchar los dos, o null. */
    private String porQueNoDos() {
        if (!LibroGuardiaUI.catConectado) return "Para escuchar los dos VFO, conecta antes el CAT (botón «Conectar CAT» de la ventana principal).";
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        String m = e == null ? "" : e.modelo;
        if (!(RigDirecto.actual instanceof RigDirecto rd)) return m.contains("FTX-1") || m.contains("FTDX101")
                ? "Para escuchar los dos VFO hace falta la conexión directa: Mis emisoras → Editar." : "Los dos VFO a la vez, solo con la Yaesu FTX-1 o la FTDX101 (tienen dos receptores).";
        if (rd.dosVfo()) return null;
        for (String x : new String[]{"7610", "9700", "TS-990", "K4", "785"}) if (m.contains(x)) return "La " + ControlEmisora.modeloCorto(m) + " tiene dos receptores, pero Bitácora 26 todavía no sabe manejar los dos.";
        return "La " + ControlEmisora.modeloCorto(m) + " tiene un solo receptor: no puede escuchar el VFO A y el B a la vez.";
    }

    private void ponerDos(boolean si, String motivo) {
        if (si == dosVfo) { btnDos.setSelected(dosVfo); return; }
        RigDirecto rd = RigDirecto.actual;
        if (si) {
            String no = porQueNoDos();
            if (no == null && (enRtty || enCw || enSstv)) no = "Los dos VFO a la vez son para FT8 y FT4.";
            if (no != null) { btnDos.setSelected(false); lblEstado.setText("  " + no); return; }
            if (txActivo || emisor.transmitiendo()) desactivarTx(null);
            if (motorB == null) {
                motorB = new MotorDigitales(new MotorDigitales.Oyente() {
                    @Override public void lineaCascada(float[] db, double hz) { cascadaB.anadirLinea(db, hz); }
                    @Override public void nivel(double db) {
                        if (!enB) return;
                        medidor.ponerNivel(db);
                        nivelMin = Math.min(nivelMin, db); nivelMax = Math.max(nivelMax, db); nivelSuma += db; nivelN++;
                    }
                    @Override public void resultados(long inicio, GeneradorFtx.Modo m, List<DescodificadorFt8.Resultado> r, long ms) {
                        SwingUtilities.invokeLater(() -> mostrarResultados(inicio, m, r, ms, 'B'));
                    }
                    @Override public void rapidos(long inicio, GeneradorFtx.Modo m, List<DescodificadorFt8.Resultado> r) {
                        SwingUtilities.invokeLater(() -> { if (!dosVfo || !enB) return; secuencia(inicio, r); emisor.descodificado(inicio); });
                    }
                    @Override public void estado(String t) { SwingUtilities.invokeLater(() -> lblEstado.setText("  VFO B: " + t)); }
                }, System::currentTimeMillis, true);
                ButtonGroup g = new ButtonGroup();
                for (JToggleButton b : new JToggleButton[]{bVfoA, bVfoB}) {
                    g.add(b);
                    b.setToolTipText("Trabajar con este VFO: por él se transmite, y a él van los botones de banda");
                    b.addActionListener(e -> { if (!pasarAlVfo(b == bVfoB)) verDos(); });
                }
            }
            motorB.ponerModo(motor.modo());
            dosVfo = true;
            enB = rd.enB();
            dxVfo = dxIndicativo.isEmpty() ? 0 : enB ? 'B' : 'A';      // la que ya estaba elegida sonaba por el VFO en uso
            actualizarOpciones();
            receptoresAntes = rd.receptores();
            rd.vigilaDos = true;
            app.cat.enviarOrden("Escuchar los dos VFO", rig -> { if (rig instanceof RigDirecto x) x.ponerReceptores("00"); });
            btnDos.setSelected(true);
            colocarCascadas();
            if (btnEscuchar.isSelected()) escuchar(true);
            if (dosVfo) lblEstado.setText("  Escuchando el VFO A (izquierdo) y el VFO B (derecho). Doble clic en una estación: la emisora pasa a su VFO.");
            return;
        }
        if (txActivo || emisor.transmitiendo()) desactivarTx(null);
        dosVfo = false;
        cambioHasta = 0;
        seguirTx = false;
        dxVfo = 0;
        btnDos.setSelected(false);
        motorB.parar();
        if (rd != null) {
            rd.vigilaDos = false;
            String antes = receptoresAntes;
            if (LibroGuardiaUI.catConectado && antes.length() == 2 && !antes.equals("00"))      // se dejan los receptores como estaban
                app.cat.enviarOrden("Los receptores, como estaban", rig -> { if (rig instanceof RigDirecto x) x.ponerReceptores(antes); });
        }
        if (cerrada) return;
        colocarCascadas();
        if (btnEscuchar.isSelected()) escuchar(true);
        if (motivo != null) lblEstado.setText("  " + motivo);
    }

    /** Una cascada, o las dos con el botón de su VFO encima. Y la columna VFO en la lista. */
    private void colocarCascadas() {
        panelCascadas.removeAll();
        if (dosVfo) {
            JPanel dos = new JPanel(new GridLayout(1, 2, 8, 0));
            dos.setOpaque(false);
            JToggleButton[] bs = {bVfoA, bVfoB};
            Cascada[] cs = {cascada, cascadaB};
            for (int i = 0; i < 2; i++) {
                JPanel p = new JPanel(new BorderLayout(0, 2));
                p.setOpaque(false);
                bs[i].setPreferredSize(new Dimension(100, 22));
                p.add(bs[i], BorderLayout.NORTH);
                p.add(cs[i]);
                dos.add(p);
            }
            panelCascadas.add(dos);
        } else panelCascadas.add(cascada);
        boolean esta = false;
        for (int i = 0; i < tablaActividad.getColumnCount(); i++) if (tablaActividad.getColumnModel().getColumn(i) == colVfo) esta = true;
        if (dosVfo && !esta) { tablaActividad.addColumn(colVfo); tablaActividad.moveColumn(tablaActividad.getColumnCount() - 1, 0); }
        else if (!dosVfo && esta) tablaActividad.removeColumn(colVfo);
        int[] an = dosVfo ? new int[]{74, 34, 40, 42, 160, 72, 84} : new int[]{74, 34, 40, 42, 170, 100, 104};      // sitio para la columna de más
        for (int i = 0; i < tablaActividad.getColumnCount(); i++) {
            javax.swing.table.TableColumn c = tablaActividad.getColumnModel().getColumn(i);
            if (c.getModelIndex() < 7) { c.setMinWidth(an[c.getModelIndex()] - 6); c.setPreferredWidth(an[c.getModelIndex()]); }
        }
        cascada.ponerEtiquetas(List.of());
        cascadaB.ponerEtiquetas(List.of());
        panelCascadas.revalidate();
        panelCascadas.repaint();
        verDos();
    }

    /** Lo que ponen los dos botones: su frecuencia, y si ese receptor no está escuchando. */
    private void verDos() {
        if (!dosVfo || !(RigDirecto.actual instanceof RigDirecto rd)) return;
        for (char v : new char[]{'A', 'B'}) {
            JToggleButton b = v == 'B' ? bVfoB : bVfoA;
            boolean uso = (v == 'B') == enB, mudo = !uso && rd.dosReceptores() && !rd.dobleEscucha();
            String t = "VFO " + v + "  ·  " + bandaDe(v) + "  ·  " + String.format(Locale.GERMANY, "%,d", hzDe(v))
                    + (uso ? "  ·  EN USO" : mudo ? rd.dosEnHf() ? "  ·  NO ESCUCHA: la FTX-1 no puede con dos bandas de HF" : "  ·  NO ESCUCHA" : "");
            if (!t.equals(b.getText())) b.setText(t);
            if (b.isSelected() != uso && uso) b.setSelected(true);
        }
    }

    /** Pasar a trabajar con un VFO (botón o cascada). Transmitiendo, no. */
    private boolean pasarAlVfo(boolean b) {
        if (!dosVfo || b == enB) return true;
        if (txActivo || emisor.transmitiendo()) { lblEstado.setText("  Para antes la transmisión (PARAR) y luego cambia de VFO."); return false; }
        cambiarVfo(b);
        return true;
    }

    private void cambiarVfo(boolean b) {
        seguirTx = txActivo;
        txActivo = false;
        emisor.ponerPlan(null);
        if (emisor.transmitiendo()) emisor.parar();      // lo que salía iba por el otro VFO
        enB = b;
        cambioHasta = System.currentTimeMillis() + 4000;
        if (RigDirecto.actual instanceof RigDirecto rd) rd.vaACambiar();
        app.cat.enviarOrden("VFO " + (b ? "B" : "A"), rig -> { if (rig instanceof RigDirecto x) x.usarVfo(b); });
        verDos();
        cascada.repaint();
        cascadaB.repaint();
    }

    private void vigilarDos(long ahora) {
        if (!dosVfo) return;
        if (!LibroGuardiaUI.catConectado || !(RigDirecto.actual instanceof RigDirecto rd) || !rd.dosVfo()) { ponerDos(false, "Se ha perdido el CAT, o has cambiado de emisora: vuelve a escuchar un solo VFO."); return; }
        if (cambioHasta > 0) {
            if (rd.listoEn(enB)) {
                cambioHasta = 0;
                boolean seguir = seguirTx;
                seguirTx = false;
                if (seguir) activarTx(true);
            } else if (ahora > cambioHasta) {
                cambioHasta = 0;
                seguirTx = false;
                String t = "La emisora no ha pasado al VFO " + (enB ? "B" : "A") + ": no se transmite.";
                enB = rd.enB();
                desactivarTx(t);
            }
        } else if (rd.enB() != enB) {      // lo han cambiado en la emisora o en la ventana principal
            if (txActivo || emisor.transmitiendo()) desactivarTx("Se ha cambiado de VFO en la emisora: transmisión parada.");
            enB = rd.enB();
            cascada.repaint();
            cascadaB.repaint();
        }
        verDos();
    }

    /** Si por los dos canales llega lo mismo, o por el derecho nada, los dos VFO no se pueden separar. */
    private String avisoDeSonido() {
        if (MotorDigitales.PARECIDO > 0.97) return "Por los dos canales llega el mismo sonido. En Windows, quita las «mejoras de audio» de la entrada de la emisora.";
        if (MotorDigitales.NIVEL_DERECHO >= 0 && MotorDigitales.NIVEL_DERECHO < 1.5 && MotorDigitales.NIVEL_IZQUIERDO > 15)
            return "Por el canal derecho (VFO B) no llega nada. Enciende los dos receptores y, en Windows, quita las «mejoras de audio» de la entrada.";
        return null;
    }

    // ------------------------------------------------------------------ colores (los de Bitácora 26)
    static final Color FONDO = LibroGuardiaUI.TEMA_FONDO, FONDO2 = LibroGuardiaUI.TEMA_FONDO_2, CAMPO = LibroGuardiaUI.TEMA_CAMPO,
            AMBAR = LibroGuardiaUI.TEMA_AMBAR, TEXTO = LibroGuardiaUI.TEMA_TEXTO, LINEA = LibroGuardiaUI.TEMA_LINEA,
            VERDE = new Color(80, 230, 80), ROJO = new Color(235, 60, 60), GRIS = new Color(120, 135, 160),
            ROSA = new Color(255, 110, 230), CELESTE = new Color(90, 190, 255);
    private static final Font MONO = new Font("Monospaced", Font.PLAIN, 13), MONO_N = new Font("Monospaced", Font.BOLD, 13);

    // Frecuencias de llamada (dial, USB) de FT8 y FT4 en cada banda
    private static final String[][] FREC_FT8 = {{"160m", "1840000"}, {"80m", "3573000"}, {"60m", "5357000"}, {"40m", "7074000"},
            {"30m", "10136000"}, {"20m", "14074000"}, {"17m", "18100000"}, {"15m", "21074000"}, {"12m", "24915000"},
            {"10m", "28074000"}, {"6m", "50313000"}, {"2m", "144174000"}, {"70cm", "432174000"}, {"CB", "27265000"}};
    private static final String[][] FREC_FT4 = {{"80m", "3575000"}, {"40m", "7047500"}, {"30m", "10140000"}, {"20m", "14080000"},
            {"17m", "18104000"}, {"15m", "21140000"}, {"12m", "24919000"}, {"10m", "28180000"}, {"6m", "50318000"}, {"2m", "144170000"}};

    private final LibroGuardiaUI app;
    private final MotorDigitales motor;
    /** 2.27: el audio (de la emisora en uso) con el que se está escuchando; si cambia, se coge el nuevo. */
    private volatile String audioEnUso = "";
    private final Cascada cascada = new Cascada('A');
    // 2.58: los dos VFO a la vez (ver «dos VFO», más abajo)
    private final Cascada cascadaB = new Cascada('B');
    private final JPanel panelCascadas = new JPanel(new BorderLayout());
    private final JToggleButton btnDos = conmutador("VFO A + B", false), bVfoA = conmutador("VFO A", true), bVfoB = conmutador("VFO B", false);
    private javax.swing.table.TableColumn colVfo;
    private MotorDigitales motorB;
    private volatile boolean dosVfo = false, enB = false;      // enB: el VFO con el que se trabaja (y por el que se transmite)
    private char dxVfo = 0;                                    // por qué VFO suena la estación elegida
    private long cambioHasta = 0;                              // esperando a que la emisora confirme el cambio de VFO
    private boolean seguirTx = false;                          // al confirmarlo, activar TX
    private String receptoresAntes = "";
    // Parte de abajo según el modo: FT8/FT4 o RTTY (la cabecera de arriba es la misma)
    private final JPanel tarjetas = new JPanel(new CardLayout());
    private VentanaRtty rtty;
    private boolean enRtty = false;
    private VentanaSstv sstv;      // 2.68
    private boolean enSstv = false;
    private VentanaCw cw;
    private boolean enCw = false;
    private static final String[][] FREC_CW = {{"160m", "1830000"}, {"80m", "3530000"}, {"40m", "7030000"}, {"30m", "10120000"},
            {"20m", "14050000"}, {"17m", "18080000"}, {"15m", "21050000"}, {"12m", "24900000"}, {"10m", "28050000"}, {"6m", "50090000"}};
    /** 2.68: donde se mandan imágenes (IARU, región 1); en CB, la que usa la gente. Van en banda lateral normal (LSB por debajo de 10 MHz) y, en 2 m, en FM. */
    private static final String[][] FREC_SSTV = {{"80m", "3735000"}, {"40m", "7165000"}, {"20m", "14230000"}, {"15m", "21340000"}, {"10m", "28680000"}, {"2m", "144500000"}, {"CB", "27700000"}};
    private static final String[][] FREC_RTTY = {{"80m", "3580000"}, {"40m", "7040000"}, {"30m", "10140000"}, {"20m", "14080000"},
            {"17m", "18100000"}, {"15m", "21080000"}, {"12m", "24910000"}, {"10m", "28080000"}};
    private final DefaultTableModel modeloActividad = new DefaultTableModel(new Object[]{"UTC", "dB", "DT", "Hz", "Mensaje", "País", "", "VFO"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final List<Fila> filas = new ArrayList<>();
    private JTable tablaActividad;
    private final JPanel panelMiFrec = new JPanel();
    // ME LLAMAN: las estaciones que me llaman (rojo = sin contestar, ámbar = contestada sin terminar, sin color = hecho)
    private final JPanel panelMeLlaman = new JPanel();
    private static final class Llamada { Fila fl; int estado; Llamada(Fila f) { fl = f; } }
    private final Map<String, Llamada> llamadas = new LinkedHashMap<>();
    private JComponent panelOpciones;   // OPCIONES: ahora dentro de Ajustes
    private final List<Fila> filasMiFrec = new ArrayList<>();
    /** Frecuencia y hora con cifras de 7 segmentos, como el display de la ventana principal. */
    private static final Color VERDE_RELOJ = new Color(60, 220, 90);
    private final Siete lblFrecuencia = new Siete("   .   .   ", 22, 32, AMBAR), lblHora = new Siete("--:--:--", 20, 30, VERDE_RELOJ);
    /** Botones de banda, en el orden en que se ven (dos filas). */
    private static final String[] BANDAS_BOTONES = {"160m", "80m", "60m", "40m", "30m", "20m", "17m", "15m", "12m", "10m", "6m", "2m", "70cm", "CB"};
    private final Map<String, JToggleButton> botonesBanda = new LinkedHashMap<>();
    private final JLabel lblBandaModo = new JLabel(" "), lblReloj = new JLabel(" ");
    private final JLabel lblEstado = new JLabel(" ");
    private final BarraPeriodo barra = new BarraPeriodo();
    private final Medidor medidor = new Medidor();
    private final Map<String, JToggleButton> botonesModo = new LinkedHashMap<>();
    private final JTextField[] txMsg = new JTextField[6];
    private final JRadioButton[] txSel = new JRadioButton[6];
    private final JTextField txtRx = new JTextField(4), txtTx = new JTextField(4);
    private final JComboBox<String> cbProfundidad = new JComboBox<>(new String[]{"Rápido", "Normal", "A fondo"});
    private final JToggleButton btnEscuchar;
    private final JLabel lblMiFrecTitulo = new JLabel();
    private TitledBorder bordeMiFrec;
    // contacto en curso
    private final JLabel cIndicativo = new JLabel(" "), cNombre = new JLabel(" "), cLugar = new JLabel(" "), cInforme = new JLabel(" ");
    private final JPanel cEtiquetas = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
    private final JLabel[] pasos = new JLabel[7];
    private String dxIndicativo = "", dxGrid = "";
    private int dxSnr = -99, dxFrecuencia = 0;
    // lo que se sabe del LOG
    private final Set<String> trabajados = new HashSet<>(), trabajadosBanda = new HashSet<>();
    private final Map<String, String[]> datosLog = new HashMap<>();
    /** Lo trabajado según el LOG, para los colores: "DXCC:EA", "DXCC:EA|40m", "DXCC:EA#FT8"... */
    private final Set<String> hecho = new HashSet<>();
    private long ultimaCargaLog = 0;
    private final javax.swing.Timer reloj;
    private int rxHz, txHz;
    private final List<double[]> dtsUltimo = new ArrayList<>();
    // transmitir
    private final EmisorDigitales emisor;
    private final Ft8Mensaje codificador = new Ft8Mensaje();   // solo para preparar lo que se transmite
    private final JToggleButton btnTx, btnAfinar;
    private final JCheckBox chkAuto = new JCheckBox("Secuencia automática"), chkPrimero = new JCheckBox("Responder al primero que conteste"),
            chkMantener = new JCheckBox("Mantener mi frecuencia de TX"), chkGuardar = new JCheckBox("Guardar solo en el LOG al terminar");
    private final JComboBox<String> cbTurno = new JComboBox<>(new String[]{"1º", "2º"});
    private final JSlider sNivel = new JSlider(0, 100, 60);
    private boolean txActivo = false;
    private long ultimaAccion = System.currentTimeMillis();
    private int cqSeguidos = 0;
    private long qsoInicio = 0;
    private String rstEnviado = "", rstRecibido = "";
    private boolean qsoGuardado = false;
    private Double relojMediana = null;
    private String cacheTexto = null;
    private GeneradorFtx.Modo cacheModo = null;
    private int[] cacheTonos = null;
    private String cacheSale = null;
    private static boolean confirmadoEnEstaSesion = false;
    /** Cómo se pone la emisora en transmisión: CAT, VOX, RTS o DTR (estos dos, por el puerto COM elegido). */
    private volatile String metodoPtt = LibroGuardiaUI.ConfigApp.get("DIGITALES_PTT", "CAT");
    private volatile String puertoPtt = LibroGuardiaUI.ConfigApp.get("DIGITALES_PTT_PUERTO", "");
    /** Modo de la emisora para digitales: NINGUNO (no se toca), USB o DATOS (DATA-U). */
    private volatile String modoTx = LibroGuardiaUI.ConfigApp.get("DIGITALES_MODO_TX", "USB");
    private PttSerie serie;
    private static final int PM_DIG_U = 0x08000000;
    private static final long VIGILANTE_MS = 6 * 60_000;
    /** Protecciones que el usuario puede quitar en AJUSTES (todas puestas de fábrica). */
    static final String PROT_VIGILANTE = "DIGITALES_PROT_6MIN", PROT_CQ = "DIGITALES_PROT_5CQ", PROT_RELOJ = "DIGITALES_PROT_RELOJ",
            PROT_CB = "DIGITALES_PROT_CB", PROT_BANDA = "DIGITALES_PROT_BANDA", PROT_ESC = "DIGITALES_PROT_ESC", PROT_CONFIRMAR = "DIGITALES_PROT_CONFIRMAR";

    /** Protecciones, actividad y nº de señales del FOX, leídos de la configuración al abrir y al aceptar AJUSTES. */
    private final Map<String, Boolean> protCache = new HashMap<>();
    private String actividadCache = null;
    private int foxSenalesCache = 5;

    private void leerAjustesRapidos() {
        protCache.clear();
        for (String k : new String[]{PROT_VIGILANTE, PROT_CQ, PROT_RELOJ, PROT_CB, PROT_BANDA, PROT_ESC, PROT_CONFIRMAR})
            protCache.put(k, LibroGuardiaUI.ConfigApp.getInt(k, 1) == 1);
        actividadCache = LibroGuardiaUI.ConfigApp.get("DIGITALES_ACTIVIDAD", NINGUNO);
        foxSenalesCache = Math.max(1, Math.min(5, LibroGuardiaUI.ConfigApp.getInt("DIGITALES_FOX_SENALES", 5)));
    }

    boolean prot(String clave) {
        if (protCache.isEmpty()) leerAjustesRapidos();
        return protCache.getOrDefault(clave, true);
    }
    private static final int MAX_CQ = 5;
    /** Bandas de radioaficionado en España donde se puede transmitir (Hz). La CB queda fuera (de momento). */
    private static final long[][] BANDAS_TX = {{1810000, 2000000}, {3500000, 3800000}, {5351500, 5366500}, {7000000, 7200000},
            {10100000, 10150000}, {14000000, 14350000}, {18068000, 18168000}, {21000000, 21450000}, {24890000, 24990000},
            {28000000, 29700000}, {50000000, 52000000}, {144000000, 146000000}, {430000000, 440000000}};

    // ------------------------------------------------------------------ modos especiales (concursos y expediciones)
    static final String NINGUNO = "NINGUNO", HOUND = "HOUND", FOX = "FOX", NA_VHF = "NA_VHF", EU_VHF = "EU_VHF", FIELD_DAY = "FIELD_DAY",
            RTTY_RU = "RTTY_RU", WW_DIGI = "WW_DIGI", ARRL_DIGI = "ARRL_DIGI";
    static final String[][] ACTIVIDADES = {{NINGUNO, "Ninguna (FT8 / FT4 normal)"}, {HOUND, "Expedición: llamar a un FOX (Hound)"},
            {FOX, "Expedición: ser el FOX (DXpedition)"}, {NA_VHF, "Concurso NA VHF"}, {EU_VHF, "Concurso EU VHF"},
            {FIELD_DAY, "Concurso ARRL Field Day"}, {RTTY_RU, "Concurso ARRL RTTY Roundup"}, {WW_DIGI, "Concurso WW Digi DX"},
            {ARRL_DIGI, "Concurso ARRL Digi"}};

    /** La actividad elegida en AJUSTES. FOX y HOUND solo existen en FT8 (en FT4 se trabaja normal). */
    String actividad() {
        if (actividadCache == null) leerAjustesRapidos();
        String a = actividadCache;
        if ((FOX.equals(a) || HOUND.equals(a)) && motor != null && motor.modo() == GeneradorFtx.Modo.FT4) return NINGUNO;
        return a;
    }

    static String nombreActividad(String a) {
        for (String[] x : ACTIVIDADES) if (x[0].equals(a)) return x[1];
        return a;
    }

    /** Concursos en los que el intercambio es el locator (4 letras). */
    private static boolean concursoGrid(String a) { return NA_VHF.equals(a) || WW_DIGI.equals(a) || ARRL_DIGI.equals(a); }

    private static boolean concurso(String a) { return concursoGrid(a) || EU_VHF.equals(a) || FIELD_DAY.equals(a) || RTTY_RU.equals(a); }

    /** Lo que va detrás de CQ en cada concurso. */
    private static String palabraCq(String a) {
        return switch (a) {
            case NA_VHF, EU_VHF, ARRL_DIGI -> "TEST ";
            case WW_DIGI -> "WW ";
            case FIELD_DAY -> "FD ";
            case RTTY_RU -> "RU ";
            default -> "";
        };
    }

    /** Siguiente número de serie (EU VHF y RTTY Roundup). */
    private static int serie() { return Math.max(1, LibroGuardiaUI.ConfigApp.getInt("DIGITALES_SERIE", 1)); }

    /** RST de RTTY Roundup (5x9) según cómo se le oye. */
    private static String rstRu(int snr) { return "5" + Math.max(2, Math.min(9, 9 + Math.floorDiv(snr + 6, 4))) + "9"; }

    /** Informe de EU VHF (52..59) según cómo se le oye. */
    private static String rptEu(int snr) { return "5" + Math.max(2, Math.min(9, 9 + Math.floorDiv(snr + 6, 4))); }

    private String miGrid6() {
        String g = misDatos()[4];
        g = g == null ? "" : g.trim().toUpperCase();
        return g.length() >= 6 ? g.substring(0, 6) : g;
    }

    /** Una línea descodificada. */
    /** vfo: 'A' o 'B' con los dos VFO a la vez (2.58); 0 = lo de siempre. */
    private record Fila(long inicio, DescodificadorFt8.Resultado r, String pais, String iso, String estado, String banda, char vfo) { }

    private VentanaDigitales(LibroGuardiaUI app) {
        super("DIGITALES · Bitácora 26");
        this.app = app;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        try { setIconImages(app.getIconImages()); } catch (Exception ignored) { }
        rxHz = LibroGuardiaUI.ConfigApp.getInt("DIGITALES_RX_HZ", 1500);
        txHz = LibroGuardiaUI.ConfigApp.getInt("DIGITALES_TX_HZ", 1500);
        motor = new MotorDigitales(new MotorDigitales.Oyente() {
            @Override public void lineaCascada(float[] db, double hz) { cascada.anadirLinea(db, hz); }
            @Override public void nivel(double db) {
                if (dosVfo && enB) return;      // 2.58: el medidor enseña el VFO en uso
                medidor.ponerNivel(db);
                // 2.25: nivel de lo que llega, para el registro de fallos (mínimo, máximo y media de cada periodo)
                nivelMin = Math.min(nivelMin, db); nivelMax = Math.max(nivelMax, db); nivelSuma += db; nivelN++;
            }
            @Override public void resultados(long inicio, GeneradorFtx.Modo m, List<DescodificadorFt8.Resultado> r, long ms) {
                SwingUtilities.invokeLater(() -> mostrarResultados(inicio, m, r, ms, dosVfo ? 'A' : 0));
            }
            @Override public void rapidos(long inicio, GeneradorFtx.Modo m, List<DescodificadorFt8.Resultado> r) {
                // Lo que me contestan, en cuanto se sabe: así el siguiente mensaje sale en mi turno (como WSJT-X)
                SwingUtilities.invokeLater(() -> { if (dosVfo && enB) return; secuencia(inicio, r); emisor.descodificado(inicio); });
            }
            @Override public void estado(String t) { SwingUtilities.invokeLater(() -> lblEstado.setText("  " + t)); }
        });
        String modoGuardado = LibroGuardiaUI.ConfigApp.get("DIGITALES_MODO", "FT8");
        motor.ponerModo("FT4".equals(modoGuardado) ? GeneradorFtx.Modo.FT4 : GeneradorFtx.Modo.FT8);
        emisor = new EmisorDigitales(this::ponerPtt, new EmisorDigitales.Avisos() {
            @Override public void empieza(long inicio, EmisorDigitales.Plan p) {
                SwingUtilities.invokeLater(() -> lblEstado.setText("  TRANSMITIENDO: " + p.texto() + "   ·   PARAR o Esc para cortar"));
            }
            @Override public void termina(long inicio, EmisorDigitales.Plan p, boolean completo) {
                SwingUtilities.invokeLater(() -> transmitido(inicio, p, completo));
            }
            @Override public void error(String t) {
                SwingUtilities.invokeLater(() -> { desactivarTx(t); btnAfinar.setSelected(false); });
            }
        });
        emisor.ponerSalida(AudioEmisora.salida());   // 2.27: el audio de la emisora en uso
        emisor.ponerCanalSalida(canalSalida());
        sNivel.setValue(AudioEmisora.nivelTx());
        emisor.ponerNivelDb((sNivel.getValue() - 100) * 0.4);
        btnEscuchar = conmutador("ESCUCHAR", false);
        btnEscuchar.setFont(new Font("Arial", Font.BOLD, 14));
        btnTx = conmutador("ACTIVAR TX", false);
        btnTx.setFont(new Font("Arial", Font.BOLD, 14));
        btnAfinar = conmutador("AFINAR", false);
        btnAfinar.setFont(new Font("Arial", Font.BOLD, 13));
        construir();
        actualizarOpciones();
        llenarBandas();
        reloj = new javax.swing.Timer(200, e -> cadaRato());
        reloj.start();
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) { cerrada = true; AvisoPotencia.olvidar(AvisoPotencia.DIGITALES); if (rtty != null) rtty.desactivar(); if (cw != null) cw.desactivar(); if (sstv != null) sstv.desactivar(); emisor.cerrar(); reloj.stop(); ponerDos(false, null); motor.parar(); cerrarSerie(); }
        });
        setSize(1440, 930);
        setMinimumSize(new Dimension(1100, 700));
        setLocationRelativeTo(app);
        // Al abrir: si en la pantalla hay sitio, la ventana crece lo justo para que «Contacto en curso» no necesite barra
        addWindowListener(new WindowAdapter() {
            @Override public void windowOpened(WindowEvent e) { SwingUtilities.invokeLater(VentanaDigitales.this::crecerSinBarras); }
        });
        // empezar a escuchar solo
        SwingUtilities.invokeLater(() -> { btnEscuchar.setSelected(true); escuchar(true); });
        // y comprobar la hora con internet (como pinchar en el reloj); si va mal, se pone en hora sola
        SwingUtilities.invokeLater(() -> comprobarHora(true));
        if (FOX.equals(actividad())) SwingUtilities.invokeLater(this::abrirVentanaFox);
    }

    // ------------------------------------------------------------------ piezas sueltas
    static Font f(int st, int sz) { return new Font("Arial", st, sz); }

    static JLabel lbl(String t, Font fo, Color c) { JLabel l = new JLabel(t); l.setFont(fo); l.setForeground(c); return l; }

    static JButton boton(String t) {
        JButton b = new JButton(t);
        b.setUI(new ControlEmisora.BotonEmisoraUI());
        b.setFont(f(Font.BOLD, 13));
        b.setFocusable(false);
        return b;
    }

    static JToggleButton conmutador(String t, boolean sel) {
        JToggleButton b = new JToggleButton(t, sel);
        b.setUI(new ControlEmisora.BotonEmisoraUI());
        b.setFont(f(Font.BOLD, 12));
        b.setFocusable(false);
        b.setMargin(new Insets(2, 7, 2, 7));
        return b;
    }

    static JPanel caja(String titulo, JComponent dentro) {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(FONDO2);
        TitledBorder tb = BorderFactory.createTitledBorder(BorderFactory.createLineBorder(LINEA), " " + titulo + " ");
        tb.setTitleFont(f(Font.BOLD, 12));
        tb.setTitleColor(AMBAR);
        p.setBorder(BorderFactory.createCompoundBorder(tb, BorderFactory.createEmptyBorder(2, 6, 6, 6)));
        p.add(dentro);
        return p;
    }

    static JLabel etiqueta(String t, Color c) {
        JLabel l = lbl(" " + t + " ", f(Font.BOLD, 11), c);
        l.setBorder(BorderFactory.createLineBorder(c));
        return l;
    }


    // ------------------------------------------------------------------ construir la ventana
    private void construir() {
        JPanel raiz = new JPanel(new BorderLayout(0, 6));
        raiz.setBackground(FONDO);
        raiz.add(cabecera(), BorderLayout.NORTH);
        JPanel cuerpo = new JPanel(new BorderLayout(0, 6));
        cuerpo.setOpaque(false);
        cuerpo.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
        cascada.setPreferredSize(new Dimension(100, 200));
        cascada.setMinimumSize(new Dimension(100, 50));
        panelCascadas.setOpaque(false);
        panelCascadas.add(cascada);
        JPanel cajaCascada = caja("CASCADA  ·  pincha en una señal para escucharla (verde = recibir, rojo = transmitir; botón derecho = transmitir)", panelCascadas);

        JPanel medio = new JPanel(new GridBagLayout());
        medio.setOpaque(false);
        GridBagConstraints g = new GridBagConstraints();
        g.fill = GridBagConstraints.BOTH; g.weighty = 1; g.insets = new Insets(0, 0, 0, 6);
        tablaActividad = tablaActividad();
        JScrollPane sp = new JScrollPane(tablaActividad);
        sp.getViewport().setBackground(CAMPO);
        sp.setBorder(BorderFactory.createEmptyBorder());
        JPanel c1 = caja("ACTIVIDAD EN LA BANDA  ·  doble clic para elegir una estación", sp);
        c1.setPreferredSize(new Dimension(640, 100)); c1.setMinimumSize(new Dimension(500, 100));
        g.gridx = 0; g.weightx = 0.5; medio.add(c1, g);
        panelMiFrec.setLayout(new BoxLayout(panelMiFrec, BoxLayout.Y_AXIS));
        panelMiFrec.setBackground(CAMPO);
        panelMiFrec.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        JScrollPane spMi = new JScrollPane(panelMiFrec);
        spMi.setBorder(BorderFactory.createEmptyBorder());
        spMi.getViewport().setBackground(CAMPO);
        JPanel c2 = caja("MI FRECUENCIA", spMi);
        bordeMiFrec = (TitledBorder) ((javax.swing.border.CompoundBorder) c2.getBorder()).getOutsideBorder();
        c2.setPreferredSize(new Dimension(330, 100)); c2.setMinimumSize(new Dimension(260, 100));
        g.gridx = 1; g.weightx = 0.2; medio.add(c2, g);
        // Si la ventana es baja, el contacto en curso se puede mover con una barra (no se pierde nada)
        JPanel envContacto = new PanelAnchoFijo();
        envContacto.setLayout(new BorderLayout());
        envContacto.setBackground(FONDO2);
        envContacto.add(contacto(), BorderLayout.NORTH);
        spContacto = new JScrollPane(envContacto, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        spContacto.setBorder(BorderFactory.createEmptyBorder());
        spContacto.getViewport().setBackground(FONDO2);
        spContacto.getVerticalScrollBar().setUnitIncrement(16);
        JPanel c3 = caja("CONTACTO EN CURSO", spContacto);
        c3.setPreferredSize(new Dimension(420, 100)); c3.setMinimumSize(new Dimension(330, 100));
        g.gridx = 2; g.weightx = 0.3; g.insets = new Insets(0, 0, 0, 0); medio.add(c3, g);
        // Barra entre la cascada y lo de abajo: se pincha y se arrastra arriba o abajo para hacer la cascada más pequeña o más grande.
        // La altura se recuerda en cada ordenador (no viaja entre ordenadores: cada pantalla es distinta).
        JSplitPane divisor = new JSplitPane(JSplitPane.VERTICAL_SPLIT, cajaCascada, medio);
        divisor.setUI(new javax.swing.plaf.basic.BasicSplitPaneUI() {
            @Override public javax.swing.plaf.basic.BasicSplitPaneDivider createDefaultDivider() {
                return new javax.swing.plaf.basic.BasicSplitPaneDivider(this) {
                    @Override public void paint(Graphics g) {
                        g.setColor(FONDO);
                        g.fillRect(0, 0, getWidth(), getHeight());
                        g.setColor(new Color(110, 130, 160));   // asa: tres rayitas en el centro
                        int cx = getWidth() / 2, cy = getHeight() / 2;
                        for (int i = -1; i <= 1; i++) g.fillRect(cx - 20, cy + i * 3, 40, 1);
                    }
                };
            }
        });
        divisor.setBorder(BorderFactory.createEmptyBorder());
        divisor.setOpaque(false);
        divisor.setDividerSize(9);
        divisor.setContinuousLayout(true);
        divisor.setResizeWeight(0);   // al cambiar el tamaño de la ventana, crece lo de abajo y la cascada se queda como está
        divisor.setToolTipText("Arrastra esta barra arriba o abajo para cambiar el alto de la cascada");
        int altoGuardado = 0;
        try { altoGuardado = Integer.parseInt(LibroGuardiaUI.ConfigApp.get("VENTANA_DIGITALES_CASCADA_ALTO", "0").trim()); } catch (Exception ignored) { }
        if (altoGuardado > 0) divisor.setDividerLocation(altoGuardado);
        javax.swing.Timer guardarAlto = new javax.swing.Timer(600, ev -> {   // se guarda al soltar (no en cada movimiento)
            int v = divisor.getDividerLocation();
            if (v > 0) LibroGuardiaUI.ConfigApp.put("VENTANA_DIGITALES_CASCADA_ALTO", String.valueOf(v));
        });
        guardarAlto.setRepeats(false);
        divisor.addPropertyChangeListener(JSplitPane.DIVIDER_LOCATION_PROPERTY, ev -> { if (divisor.isShowing()) guardarAlto.restart(); });
        cuerpo.add(divisor);

        JPanel abajo = new JPanel(new GridBagLayout());
        abajo.setOpaque(false);
        GridBagConstraints h = new GridBagConstraints();
        h.fill = GridBagConstraints.BOTH; h.weighty = 1; h.insets = new Insets(0, 0, 0, 6);
        h.gridx = 0; h.weightx = 0.42; abajo.add(caja("MENSAJES QUE SE TRANSMITEN", mensajesTx()), h);
        panelOpciones = opciones();
        panelMeLlaman.setLayout(new BoxLayout(panelMeLlaman, BoxLayout.Y_AXIS));
        panelMeLlaman.setBackground(CAMPO);
        panelMeLlaman.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        JScrollPane spLl = new JScrollPane(panelMeLlaman);
        spLl.setBorder(BorderFactory.createEmptyBorder());
        spLl.getViewport().setBackground(CAMPO);
        spLl.setPreferredSize(new Dimension(300, 100));
        h.gridx = 1; h.weightx = 0.33; abajo.add(caja("ME LLAMAN  ·  rojo: sin contestar · ámbar: a medias · doble clic para elegir", spLl), h);
        h.gridx = 2; h.weightx = 0.25; h.insets = new Insets(0, 0, 0, 0); abajo.add(caja("MANDOS", mandos()), h);
        cuerpo.add(abajo, BorderLayout.SOUTH);
        tarjetas.setOpaque(false);
        tarjetas.add(cuerpo, "FT");
        raiz.add(tarjetas);
        lblEstado.setFont(f(Font.BOLD, 12));
        lblEstado.setForeground(TEXTO);
        lblEstado.setOpaque(true);
        lblEstado.setBackground(new Color(16, 23, 35));
        lblEstado.setBorder(BorderFactory.createEmptyBorder(6, 4, 6, 4));
        raiz.add(lblEstado, BorderLayout.SOUTH);
        setContentPane(raiz);
        actualizarTituloMiFrec();
    }

    private JScrollPane spContacto;

    /** Hace la ventana más alta (sin pasarse de la pantalla) hasta que el contacto en curso se vea entero. */
    private void crecerSinBarras() {
        if (spContacto == null || (getExtendedState() & Frame.MAXIMIZED_BOTH) != 0) return;
        validate();
        int falta = spContacto.getViewport().getView().getPreferredSize().height - spContacto.getViewport().getHeight();
        if (falta <= 0) return;
        Rectangle pant = getGraphicsConfiguration() != null ? GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds() : null;
        if (pant == null) return;
        int alto = Math.min(pant.height, getHeight() + falta + 4);
        int y = Math.max(pant.y, Math.min(getY(), pant.y + pant.height - alto));
        setBounds(getX(), y, getWidth(), alto);
        validate();
    }

    /** Panel que siempre ocupa el ancho de su barra de desplazamiento (solo se desplaza hacia abajo). */
    private static class PanelAnchoFijo extends JPanel implements Scrollable {
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 16; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return getParent() != null && getParent().getHeight() > getPreferredSize().height; }
    }

    private static boolean existeClase(String nombre) {
        try { Class.forName(nombre); return true; } catch (Throwable e) { return false; }
    }

    /** Canales propios de DIGITALES (si no se han elegido, los de «Mi Estación → Audio»). */
    static String canalEntrada() { return AudioEmisora.canalEntrada(); }   // 2.27: los de la emisora en uso
    static String canalSalida() { return AudioEmisora.canalSalida(); }

    /** Abre la ventana de un modo que va aparte (WSPR...). Se llama por su nombre: si no está, no pasa nada. */
    private void abrirModoExtra(String clase) {
        try {
            digitales.wspr.VentanaWspr.DEJAR = v -> AvisoPotencia.dejar(app.cat, v, AvisoPotencia.WSPR);      // 2.57: FT-857 y 897: la potencia, antes de la baliza
            digitales.wspr.VentanaWspr.OTRA_VEZ = () -> AvisoPotencia.toca(app.cat, AvisoPotencia.WSPR);
            Class.forName(clase).getMethod("abrir", Window.class, String.class, String.class,
                            java.util.function.BiFunction.class, java.util.function.BiConsumer.class, java.util.function.LongConsumer.class,
                            String.class, EmisorDigitales.Ptt.class, String.class)
                    .invoke(null, this, miGrid6(), AudioEmisora.entrada(),
                            (java.util.function.BiFunction<String, String, String>) LibroGuardiaUI.ConfigApp::get,
                            (java.util.function.BiConsumer<String, String>) LibroGuardiaUI.ConfigApp::put,
                            (java.util.function.LongConsumer) hz -> SwingUtilities.invokeLater(() -> irAFrecuencia(hz)),
                            miIndicativo(), (EmisorDigitales.Ptt) this::ponerPtt, AudioEmisora.salida());
        } catch (Throwable ex) {
            JOptionPane.showMessageDialog(this, "No se ha podido abrir: " + ex, "DIGITALES", JOptionPane.WARNING_MESSAGE);
        }
    }

    private JComponent cabecera() {
        JPanel p = new JPanel(new BorderLayout(14, 0));
        p.setBackground(new Color(16, 23, 35));
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, LINEA), BorderFactory.createEmptyBorder(8, 10, 8, 10)));
        ButtonGroup grupo = new ButtonGroup();
        JPanel izq = new JPanel(new GridLayout(2, 1, 0, 4));
        izq.setOpaque(false);
        String[][] grupos = {{"CONTACTOS", "FT8", "FT4", "RTTY", "CW"}, {"OTROS", "WSPR", "SSTV"}};
        for (String[] gr : grupos) {
            JPanel fila = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            fila.setOpaque(false);
            JLabel t = lbl(gr[0], f(Font.BOLD, 10), GRIS);
            t.setPreferredSize(new Dimension(70, 20));
            fila.add(t);
            for (int k = 1; k < gr.length; k++) {
                String m = gr[k];
                JToggleButton b = conmutador(m, false);
                boolean listo = m.equals("FT8") || m.equals("FT4");
                // Modos que van en su propia carpeta (digitales/wspr...): si la carpeta no está, el botón sigue en gris
                String extra = m.equals("WSPR") ? "digitales.wspr.VentanaWspr" : null;
                boolean hayExtra = extra != null && existeClase(extra);
                if (m.equals("RTTY") || m.equals("CW") || m.equals("SSTV")) {   // RTTY, CW y SSTV tienen su propia parte de abajo
                    b.setToolTipText(m.equals("SSTV") ? "SSTV: recibir imágenes (Estación Espacial, satélites, HF y CB)" : m + ": cambia la parte de abajo a " + m);
                    b.addActionListener(e -> yASuFrecuencia(m, () -> { if (m.equals("CW")) ponerCw(true); else if (m.equals("SSTV")) ponerSstv(true); else ponerRtty(true); }));
                    grupo.add(b);
                    botonesModo.put(m, b);
                    fila.add(b);
                    continue;
                }
                b.setEnabled(listo || hayExtra);
                b.setToolTipText(listo ? "Modo " + m : m + ": abre su ventana (balizas)");
                if (listo) b.addActionListener(e -> yASuFrecuencia(m, () -> cambiarModo(m)));
                if (hayExtra) b.addActionListener(e -> {
                    if (Boolean.TRUE.equals(wspr("estaAbierta"))) abrirModoExtra(extra);      // ya estaba: solo se trae delante
                    else yASuFrecuencia(m, () -> abrirModoExtra(extra));
                    JToggleButton actual = botonesModo.get(motor.modo().name());
                    if (actual != null) actual.setSelected(true);
                });
                grupo.add(b);
                botonesModo.put(m, b);
                fila.add(b);
            }
            if (gr[0].equals("OTROS")) fila.add(btnDos);      // 2.58
            izq.add(fila);
        }
        btnDos.setToolTipText("<html>Escucha y descodifica a la vez el VFO A (canal izquierdo) y el VFO B (canal derecho).<br>Al elegir una estación, la emisora pasa sola a su VFO para contestarle.<br>"
                + "Solo con emisoras de dos receptores: Yaesu FTX-1 y FTDX101.</html>");
        btnDos.addActionListener(e -> ponerDos(btnDos.isSelected(), null));
        botonesModo.get(motor.modo().name()).setSelected(true);
        p.add(izq, BorderLayout.WEST);

        // Frecuencia y botones de banda: si no caben uno al lado del otro, las bandas bajan a otra línea (no se corta nada)
        JPanel centro = new JPanel(new LibroGuardiaUI.FilaQueSeParte(FlowLayout.CENTER, 8, 0));
        centro.setOpaque(false);
        lblBandaModo.setFont(f(Font.BOLD, 13));
        lblBandaModo.setForeground(TEXTO);
        JPanel cf = new JPanel(new BorderLayout());
        cf.setOpaque(false);
        cf.add(lblFrecuencia);
        cf.add(lblBandaModo, BorderLayout.SOUTH);
        centro.add(cf);
        JPanel bandas = new JPanel(new GridLayout(2, 7, 4, 4));
        bandas.setOpaque(false);
        for (String b : BANDAS_BOTONES) {
            JToggleButton x = conmutador(b, false);
            x.setPreferredSize(new Dimension(62, 28));
            x.addActionListener(e -> irABanda(b));
            botonesBanda.put(b, x);
            bandas.add(x);
        }
        centro.add(bandas);
        p.add(centro);

        // Reloj (verde, 7 segmentos) con «UTC» al lado; debajo el aviso del reloj y la barra del periodo,
        // del mismo ancho que el reloj con su «UTC»
        JPanel filaHora = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filaHora.setOpaque(false);
        lblHora.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        lblHora.setToolTipText("Pulsa para comprobar la hora con internet (" + HoraNtp.SERVIDORES[0] + ") y poner en hora el ordenador");
        lblHora.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { comprobarHora(false); }
        });
        filaHora.add(lblHora);
        JLabel utc = lbl("UTC", f(Font.BOLD, 12), TEXTO);
        utc.setVerticalAlignment(SwingConstants.TOP);
        utc.setPreferredSize(new Dimension(utc.getPreferredSize().width, lblHora.getPreferredSize().height));
        filaHora.add(utc);
        int anchoReloj = filaHora.getPreferredSize().width;
        lblReloj.setFont(f(Font.BOLD, 11));
        lblReloj.setForeground(TEXTO);
        lblReloj.setPreferredSize(new Dimension(anchoReloj, 18));
        barra.setPreferredSize(new Dimension(anchoReloj, 18));
        JPanel der = new JPanel(new GridBagLayout());
        der.setOpaque(false);
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0; gc.anchor = GridBagConstraints.WEST; gc.fill = GridBagConstraints.HORIZONTAL;
        gc.gridy = 0; der.add(filaHora, gc);
        gc.gridy = 1; gc.insets = new Insets(0, 2, 2, 0); der.add(lblReloj, gc);
        gc.gridy = 2; gc.insets = new Insets(0, 0, 0, 0); der.add(barra, gc);
        JPanel audio = new JPanel(new BorderLayout(4, 0));
        audio.setOpaque(false);
        medidor.setPreferredSize(new Dimension(12, 50));
        audio.add(medidor, BorderLayout.CENTER);
        audio.add(medidor.etiqueta, BorderLayout.SOUTH);
        JPanel derTodo = new JPanel(new BorderLayout(10, 0));
        derTodo.setOpaque(false);
        derTodo.add(der);
        derTodo.add(audio, BorderLayout.EAST);
        p.add(derTodo, BorderLayout.EAST);
        return p;
    }

    private JTable tablaActividad() {
        JTable t = new JTable(modeloActividad);
        t.setRowHeight(22);
        t.setShowVerticalLines(false);
        t.setGridColor(new Color(40, 54, 76));
        t.setBackground(CAMPO);
        t.setFont(MONO);
        t.getTableHeader().setFont(f(Font.BOLD, 12));
        t.getTableHeader().setReorderingAllowed(false);
        int[] an = {74, 34, 40, 42, 170, 96, 118, 62}, menos = {6, 6, 6, 6, 6, 2, 20, 6};      // 2.66: en la de los avisos cabe «PAÍS NUEVO 160m»
        t.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
        for (int i = 0; i < an.length; i++) { t.getColumnModel().getColumn(i).setPreferredWidth(an[i]); t.getColumnModel().getColumn(i).setMinWidth(an[i] - menos[i]); }
        t.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable tb, Object v, boolean s, boolean fo, int r, int vista) {
                JLabel l = (JLabel) super.getTableCellRendererComponent(tb, v, false, false, r, vista);
                int c = tb.convertColumnIndexToModel(vista);      // 2.58: con dos VFO hay una columna más, la primera
                int mr = tb.convertRowIndexToModel(r);
                Fila fl = mr < filas.size() ? filas.get(mr) : null;
                String msg = fl == null ? "" : fl.r.mensaje();
                String est = fl == null ? "" : fl.estado;
                ColoresDigitales.Estilo tipo = fl == null ? ColoresDigitales.estilo(Set.of(), "") : tipoColor(fl);
                Color fondo = tipo.fondo(), letra = tipo.letra();
                if (s) fondo = tipo.normal() ? fondo.brighter() : fondo.darker();
                l.setBackground(fondo);
                l.setForeground(letra);
                l.setOpaque(true);
                l.setIcon(null);
                l.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 4));
                if (c == 6) {
                    l.setFont(f(Font.BOLD, 11));
                    if (tipo.normal()) {
                        if (est.contains("NUEVO")) l.setForeground(ROSA);
                        else if (est.startsWith("YA") || est.startsWith("OTRA")) l.setForeground(GRIS);
                        else if (est.startsWith("TE")) l.setForeground(AMBAR);
                    }
                } else if (c == 7) {
                    l.setFont(f(Font.BOLD, 11));
                    if (tipo.normal()) l.setForeground(fl != null && fl.vfo == 'B' ? CELESTE : AMBAR);
                } else if (c == 4) l.setFont(MONO_N);
                else if (c == 5) {
                    l.setFont(f(Font.PLAIN, 12));
                    if (fl != null && fl.iso != null) l.setIcon(bandera(fl.iso));
                } else l.setFont(MONO);
                l.setHorizontalAlignment(c >= 1 && c <= 3 ? RIGHT : LEFT);
                return l;
            }
        });
        t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        // pinchando en la cabecera se ordena (ascendente / descendente), como en el LOG
        javax.swing.table.TableRowSorter<DefaultTableModel> ord = new javax.swing.table.TableRowSorter<>(modeloActividad);
        Comparator<Object> numero = (a1, b1) -> {
            double x1, y1;
            try { x1 = Double.parseDouble(String.valueOf(a1)); } catch (Exception e) { x1 = Double.NEGATIVE_INFINITY; }
            try { y1 = Double.parseDouble(String.valueOf(b1)); } catch (Exception e) { y1 = Double.NEGATIVE_INFINITY; }
            return Double.compare(x1, y1);
        };
        for (int c = 1; c <= 3; c++) ord.setComparator(c, numero);
        t.setRowSorter(ord);
        colVfo = t.getColumnModel().getColumn(7);      // 2.58: solo se ve con los dos VFO
        t.removeColumn(colVfo);
        t.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    int r = t.rowAtPoint(e.getPoint());
                    if (r >= 0) elegirEstacion(filas.get(t.convertRowIndexToModel(r)));
                }
            }
        });
        return t;
    }

    private final Map<String, Icon> banderas = new HashMap<>();

    private Icon bandera(String iso) {
        return banderas.computeIfAbsent(iso, k -> {
            try {
                ImageIcon i = LibroGuardiaUI.banderaIso(k);
                if (i == null) return null;
                Image im = i.getImage();
                int h = 14, w = Math.max(1, im.getWidth(null) * h / Math.max(1, im.getHeight(null)));
                return new ImageIcon(im.getScaledInstance(w, h, Image.SCALE_SMOOTH));
            } catch (Exception e) { return null; }
        });
    }

    private JComponent contacto() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBackground(FONDO2);
        cIndicativo.setFont(f(Font.BOLD, 30)); cIndicativo.setForeground(AMBAR);
        cNombre.setFont(f(Font.BOLD, 13)); cNombre.setForeground(TEXTO);
        cLugar.setFont(f(Font.PLAIN, 13)); cLugar.setForeground(TEXTO);
        cInforme.setFont(f(Font.PLAIN, 13)); cInforme.setForeground(TEXTO);
        cEtiquetas.setOpaque(false);
        p.add(cIndicativo); p.add(cNombre); p.add(Box.createVerticalStrut(3)); p.add(cLugar); p.add(cInforme);
        p.add(Box.createVerticalStrut(6)); p.add(cEtiquetas);
        p.add(Box.createVerticalStrut(10));
        p.add(lbl("Cómo va el contacto  ", f(Font.BOLD, 12), AMBAR));
        p.add(Box.createVerticalStrut(4));
        String[] nombres = {"CQ", "Responde", "Informe", "R-Informe", "RR73", "73", "LOG"};
        JPanel cad = new JPanel(new GridLayout(1, nombres.length, 3, 0));
        cad.setOpaque(false);
        for (int i = 0; i < nombres.length; i++) {
            JLabel l = new JLabel(nombres[i], SwingConstants.CENTER);
            l.setOpaque(true);
            l.setFont(f(Font.BOLD, 10));
            l.setBorder(BorderFactory.createEmptyBorder(5, 0, 5, 0));
            l.setBackground(new Color(40, 52, 72));
            l.setForeground(GRIS);
            pasos[i] = l;
            cad.add(l);
        }
        p.add(cad);
        p.add(Box.createVerticalStrut(10));
        JButton rellenar = boton("Pasar al contacto de la ventana principal");
        rellenar.setToolTipText("Pone indicativo, locator, banda, modo, frecuencia e informes en el contacto de Bitácora 26 (no lo guarda)");
        rellenar.addActionListener(e -> rellenarContactoPrincipal());
        JButton responderC = new JButton("Responder");
        CuentaBitacora.pintarCrearCuenta(responderC);
        responderC.setFont(f(Font.BOLD, 13));
        responderC.setToolTipText("Llama a la estación elegida (pone en marcha la transmisión)");
        responderC.addActionListener(e -> {
            if (dxIndicativo.isEmpty()) { lblEstado.setText("  Primero elige una estación con doble clic en la lista."); return; }
            activarTx(true);
        });
        // Los dos botones en una línea; si no caben, en dos
        JPanel filaBot = new JPanel(new LibroGuardiaUI.FilaQueSeParte(FlowLayout.LEFT, 4, 2)) {
            @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
        };
        filaBot.setOpaque(false);
        filaBot.add(rellenar);
        filaBot.add(responderC);
        p.add(filaBot);
        // botón derecho sobre el indicativo o el nombre: ver en QRZ.com
        MouseAdapter qrzMenu = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { if (e.isPopupTrigger()) menu(e); }
            @Override public void mouseReleased(MouseEvent e) { if (e.isPopupTrigger()) menu(e); }
            private void menu(MouseEvent e) {
                if (dxIndicativo.isEmpty()) return;
                JPopupMenu m = new JPopupMenu();
                JMenuItem q = new JMenuItem("Ver " + dxIndicativo + " en QRZ.com");
                q.addActionListener(a -> verEnQrz(dxIndicativo));
                m.add(q);
                m.show(e.getComponent(), e.getX(), e.getY());
            }
        };
        cIndicativo.addMouseListener(qrzMenu);
        cNombre.addMouseListener(qrzMenu);
        p.add(Box.createVerticalStrut(8));
        JTextArea nota = new JTextArea("Doble clic en una estación de la lista para elegirla y luego «Responder». "
                + "Al terminar el contacto se guarda solo en el LOG.");
        nota.setLineWrap(true); nota.setWrapStyleWord(true); nota.setEditable(false); nota.setOpaque(false);
        nota.setForeground(new Color(160, 178, 205)); nota.setFont(f(Font.PLAIN, 12));
        p.add(nota);
        for (Component c : p.getComponents()) if (c instanceof JComponent j) j.setAlignmentX(0);
        return p;
    }

    private JComponent mensajesTx() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBackground(FONDO2);
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(2, 2, 2, 2);
        g.fill = GridBagConstraints.HORIZONTAL;
        ButtonGroup bg = new ButtonGroup();
        for (int i = 0; i < 6; i++) {
            g.gridy = i; g.gridx = 0; g.weightx = 0;
            txSel[i] = new JRadioButton("Tx" + (i + 1), i == 5);
            txSel[i].setFont(f(Font.BOLD, 12));
            txSel[i].setForeground(TEXTO);
            txSel[i].setOpaque(false);
            txSel[i].setToolTipText("El mensaje marcado es el que se transmite en el próximo turno");
            txSel[i].addActionListener(e -> { accionUsuario(); actualizarPlan(); });
            bg.add(txSel[i]);
            p.add(txSel[i], g);
            g.gridx = 1; g.weightx = 1;
            txMsg[i] = new JTextField();
            txMsg[i].setFont(MONO_N);
            mayusculas(txMsg[i]);
            txMsg[i].getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { if (algunoConFoco()) accionUsuario(); }
                @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { if (algunoConFoco()) accionUsuario(); }
                @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { }
            });
            p.add(txMsg[i], g);
        }
        g.gridy = 6; g.gridx = 0; g.gridwidth = 2;
        JPanel b = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        b.setOpaque(false);
        JButton cq = boton("Llamar CQ");
        cq.setToolTipText("Deja la estación elegida y empieza a llamar CQ (pone en marcha la transmisión)");
        cq.addActionListener(e -> llamarCq());
        JButton responder = boton("Responder");
        responder.setToolTipText("Llama a la estación elegida (pone en marcha la transmisión)");
        responder.addActionListener(e -> {
            if (dxIndicativo.isEmpty()) { lblEstado.setText("  Primero elige una estación con doble clic en la lista."); return; }
            activarTx(true);
        });
        JButton libre = boton("Texto libre…");
        libre.setToolTipText("Escribe un mensaje corto (13 letras como mucho) y lo pone en Tx5");
        libre.addActionListener(e -> textoLibre());
        b.add(cq); b.add(responder); b.add(libre);
        p.add(b, g);
        generarMensajes();
        return p;
    }

    private JComponent opciones() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBackground(FONDO2);
        Object[][] casillas = {
                {chkAuto, "DIGITALES_SEC_AUTO", 1, "Cuando la otra estación contesta, se elige solo el siguiente mensaje (como en WSJT-X)"},
                {chkPrimero, "DIGITALES_RESPONDER_PRIMERO", 0, "Al llamar CQ, contesta solo a la primera estación que te responda"},
                {chkMantener, "DIGITALES_MANTENER_TX", 1, "Al elegir una estación, tu frecuencia de transmisión no se mueve (solo la de recepción)"},
                {chkGuardar, "DIGITALES_GUARDAR_LOG", 1, "Al terminar el contacto se guarda solo en el LOG; si no, se pasa al contacto de la ventana principal"}};
        for (Object[] c : casillas) {
            JCheckBox x = (JCheckBox) c[0];
            String clave = (String) c[1];
            x.setSelected(LibroGuardiaUI.ConfigApp.getInt(clave, (Integer) c[2]) == 1);
            x.setFont(f(Font.PLAIN, 13));
            x.setOpaque(false);
            x.setToolTipText((String) c[3]);
            x.setAlignmentX(0);
            x.addActionListener(e -> LibroGuardiaUI.ConfigApp.putInt(clave, x.isSelected() ? 1 : 0));
            p.add(x);
        }
        JPanel tu = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        tu.setOpaque(false);
        tu.setAlignmentX(0);
        tu.add(lbl("Mi turno de transmitir:", f(Font.PLAIN, 13), TEXTO));
        cbTurno.setToolTipText("<html>1º = periodos que empiezan en el segundo 00 y 30 (FT8)<br>2º = los que empiezan en el 15 y 45.<br>"
                + "Al elegir una estación se pone solo el contrario al suyo.</html>");
        cbTurno.addActionListener(e -> { if (cbTurno.hasFocus() || cbTurno.isPopupVisible()) accionUsuario(); actualizarPlan(); });
        tu.add(cbTurno);
        p.add(tu);
        p.add(Box.createVerticalStrut(6));
        JPanel fr = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        fr.setOpaque(false);
        fr.setAlignmentX(0);
        fr.add(lbl("RX", f(Font.BOLD, 13), VERDE));
        txtRx.setText(String.valueOf(rxHz));
        fr.add(txtRx);
        fr.add(lbl("Hz", f(Font.PLAIN, 12), TEXTO));
        fr.add(Box.createHorizontalStrut(8));
        fr.add(lbl("TX", f(Font.BOLD, 13), ROJO));
        txtTx.setText(String.valueOf(txHz));
        fr.add(txtTx);
        fr.add(lbl("Hz", f(Font.PLAIN, 12), TEXTO));
        soloCifras(txtRx);
        soloCifras(txtTx);
        ActionListener aplicar = e -> {
            rxHz = limitarHz(txtRx.getText(), rxHz);
            txHz = limitarHz(txtTx.getText(), txHz);
            txtRx.setText(String.valueOf(rxHz));
            txtTx.setText(String.valueOf(txHz));
            guardarFrecuencias();
        };
        txtRx.addActionListener(aplicar);
        txtTx.addActionListener(aplicar);
        txtRx.addFocusListener(new FocusAdapter() { @Override public void focusLost(FocusEvent e) { aplicar.actionPerformed(null); } });
        txtTx.addFocusListener(new FocusAdapter() { @Override public void focusLost(FocusEvent e) { aplicar.actionPerformed(null); } });
        p.add(fr);
        JPanel pr = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        pr.setOpaque(false);
        pr.setAlignmentX(0);
        pr.add(lbl("Descodificar:", f(Font.PLAIN, 13), TEXTO));
        cbProfundidad.setSelectedIndex(Math.max(0, Math.min(2, LibroGuardiaUI.ConfigApp.getInt("DIGITALES_PROFUNDIDAD", 2) - 1)));
        cbProfundidad.setToolTipText("Rápido gasta poco el ordenador; A fondo saca más señales débiles");
        cbProfundidad.addActionListener(e -> {
            LibroGuardiaUI.ConfigApp.putInt("DIGITALES_PROFUNDIDAD", cbProfundidad.getSelectedIndex() + 1);
            actualizarOpciones();
        });
        pr.add(cbProfundidad);
        p.add(pr);
        p.add(Box.createVerticalStrut(4));
        JPanel po = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 1));
        po.setOpaque(false);
        po.setAlignmentX(0);
        po.add(lbl("Nivel de salida", f(Font.PLAIN, 13), TEXTO));
        sNivel.setOpaque(false);
        sNivel.setToolTipText("<html>Volumen del audio que va a la emisora. Súbelo hasta que dé la potencia que quieres<br>"
                + "sin que se encienda el ALC (si el ALC se mueve, la señal sale sucia).</html>");
        sNivel.setPreferredSize(new Dimension(120, 22));
        JLabel lNivel = lbl(String.format(Locale.GERMANY, "%.0f dB", (sNivel.getValue() - 100) * 0.4), f(Font.PLAIN, 12), TEXTO);
        sNivel.addChangeListener(e -> {
            double db = (sNivel.getValue() - 100) * 0.4;
            emisor.ponerNivelDb(db);
            lNivel.setText(String.format(Locale.GERMANY, "%.0f dB", db));
            if (!sNivel.getValueIsAdjusting()) AudioEmisora.guardarNivelTx(sNivel.getValue());
        });
        po.add(sNivel);
        po.add(lNivel);
        p.add(po);
        return p;
    }

    private JComponent mandos() {
        JPanel p = new JPanel(new GridLayout(0, 2, 6, 6));
        p.setBackground(FONDO2);
        btnEscuchar.setToolTipText("Escuchar la emisora por la tarjeta de sonido y descodificar");
        btnEscuchar.addActionListener(e -> escuchar(btnEscuchar.isSelected()));
        // 2.27: al cambiar de emisora en uso (o su audio), DIGITALES coge su tarjeta y su nivel sin cerrar la ventana.
        // Mientras transmite no se toca nada: se hace al terminar.
        audioEnUso = AudioEmisora.firma();
        new javax.swing.Timer(1500, ev -> {
            if (!isDisplayable()) { ((javax.swing.Timer) ev.getSource()).stop(); return; }
            String ahora = AudioEmisora.firma();
            if (ahora.equals(audioEnUso) || emisor.transmitiendo()) return;
            audioEnUso = ahora;
            emisor.ponerSalida(AudioEmisora.salida());
            emisor.ponerCanalSalida(AudioEmisora.canalSalida());
            sNivel.setValue(AudioEmisora.nivelTx());
            System.out.println("[Digitales] Audio de " + AudioEmisora.nombre() + ": entrada «" + AudioEmisora.entrada() + "», salida «" + AudioEmisora.salida() + "»");
            if (btnEscuchar.isSelected()) { motor.parar(); escuchar(true); }
        }).start();
        btnTx.setToolTipText("<html>Permite transmitir el mensaje marcado (Tx1…Tx6) en tu turno.<br>"
                + "Si lo quitas, termina la transmisión en curso y ya no transmite más. PARAR corta al momento.</html>");
        btnTx.addActionListener(e -> activarTx(btnTx.isSelected()));
        p.add(btnEscuchar); p.add(btnTx);
        btnAfinar.setToolTipText("Transmite un tono fijo en tu frecuencia de TX para ajustar la potencia y el ALC (como mucho 30 s)");
        btnAfinar.addActionListener(e -> afinar(btnAfinar.isSelected()));
        JToggleButton afinar = btnAfinar;
        JButton desc = boton("DESCODIFICAR");
        desc.setToolTipText("Vuelve a descodificar el último periodo (por ejemplo, tras cambiar la profundidad)");
        desc.addActionListener(e -> { if (dosVfo) motorB.repetirUltimo(); if (!motor.repetirUltimo()) lblEstado.setText("  Todavía no hay ningún periodo escuchado."); });
        p.add(afinar); p.add(desc);
        JButton borrar = boton("BORRAR");
        borrar.setToolTipText("Vacía la lista de actividad y la de mi frecuencia");
        borrar.addActionListener(e -> { filas.clear(); modeloActividad.setRowCount(0); filasMiFrec.clear(); pintarMiFrec(); });
        JButton ajustes = boton("AJUSTES…");
        ajustes.addActionListener(e -> abrirAjustes());
        p.add(borrar); p.add(ajustes);
        JPanel todo = new JPanel(new BorderLayout(0, 8));
        todo.setBackground(FONDO2);
        // ¿Quién me oye? (PSK Reporter): lista y mapa de las estaciones que han oído mi indicativo
        JButton oyen = new JButton("¿QUIÉN ME OYE?");
        CuentaBitacora.pintarCrearCuenta(oyen);
        oyen.setFont(f(Font.BOLD, 13));
        oyen.setToolTipText("Qué estaciones te han oído en FT8 / FT4, con mapa (datos de PSK Reporter)");
        oyen.addActionListener(e -> digitales.wspr.VentanaQuienMeOye.abrir(this, miIndicativo(), misDatos()[4], this::elegirPorIndicativo, this::oidosEnBanda));
        JPanel norte = new JPanel(new BorderLayout(0, 6));
        norte.setBackground(FONDO2);
        norte.add(p, BorderLayout.NORTH);
        norte.add(oyen, BorderLayout.SOUTH);
        todo.add(norte, BorderLayout.NORTH);
        JButton parar = new JButton("■  PARAR TX") {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0;
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setPaint(new GradientPaint(0, 0, new Color(205, 40, 40), 0, getHeight(), new Color(140, 20, 20)));
                g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
                g.setColor(new Color(60, 5, 5));
                g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
                g.setColor(Color.WHITE);
                g.setFont(f(Font.BOLD, 20));
                FontMetrics fm = g.getFontMetrics();
                String t = getText();
                g.drawString(t, (getWidth() - fm.stringWidth(t)) / 2, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
            }
        };
        parar.setPreferredSize(new Dimension(100, 58));
        parar.setBorderPainted(false);
        parar.setContentAreaFilled(false);
        parar.setFocusable(false);
        parar.setToolTipText("Corta la transmisión al momento y quita ACTIVAR TX (también la tecla Esc, si no se ha quitado en AJUSTES)");
        parar.addActionListener(e -> {
            boolean estaba = emisor.transmitiendo() || txActivo;
            btnAfinar.setSelected(false);
            desactivarTx(estaba ? "Transmisión cortada (PARAR)." : "No se estaba transmitiendo.");
        });
        getRootPane().registerKeyboardAction(e -> { if (prot(PROT_ESC)) parar.doClick(); }, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        todo.add(parar, BorderLayout.CENTER);
        lblPie.setFont(f(Font.PLAIN, 11));
        lblPie.setForeground(TEXTO);
        actualizarPie();
        todo.add(lblPie, BorderLayout.SOUTH);
        return todo;
    }

    private final JLabel lblPie = new JLabel();

    /** Texto bajo PARAR: cómo se pasa a transmisión y si está la protección de los 6 minutos. */
    private void actualizarPie() {
        String a = actividad();
        lblPie.setText("<html><span style='color:#8fa6c8'>Transmite por " + textoPtt()
                + (prot(PROT_VIGILANTE) ? " · se corta solo a los 6 minutos sin tocar nada" : " · sin corte a los 6 minutos")
                + (NINGUNO.equals(a) ? "" : " · " + nombreActividad(a)) + ".</span></html>");
    }

    // 2.25: para el registro de fallos
    private volatile double nivelMin = 999, nivelMax = -999, nivelSuma = 0;
    private volatile int nivelN = 0;

    // ------------------------------------------------------------------ escuchar
    private void escuchar(boolean si) {
        if (!si) {
            motor.parar();
            if (motorB != null) motorB.parar();
            emisor.ponerEsperarDescodificacion(false);
            lblEstado.setText("  Escucha parada.");
            medidor.ponerNivel(0);
            return;
        }
        String entrada = AudioEmisora.entrada();
        audioEnUso = AudioEmisora.firma();
        if (MotorDigitales.entradas().isEmpty()) {
            btnEscuchar.setSelected(false);
            lblEstado.setText("  No se encuentra ninguna entrada de sonido en este ordenador: conecta el cable de audio de la emisora.");
            return;
        }
        System.out.println("[Digitales] Escuchar " + motor.modo() + " · entrada elegida: " + (entrada.isEmpty() ? "(la de Windows por defecto)" : "«" + entrada + "»")
                + " · canal " + canalEntrada() + " · entradas que hay: " + MotorDigitales.entradas());
        try {
            if (dosVfo) {      // 2.58: izquierdo = VFO A, derecho = VFO B
                motor.parar();
                motorB.parar();
                MotorDigitales.Fuente[] dos = MotorDigitales.dosCanales(entrada);
                motor.arrancar(dos[0]);
                motorB.arrancar(dos[1]);
            } else motor.arrancar(MotorDigitales.tarjeta(entrada, canalEntrada()));
            emisor.ponerEsperarDescodificacion(true);
            nivelMin = 999; nivelMax = -999; nivelSuma = 0; nivelN = 0;
            if (MotorDigitales.ENTRADA_NO_ENCONTRADA)
                lblEstado.setText("  No encuentro la entrada «" + entrada + "»: escucho la de Windows por defecto. Elige la de la emisora en AJUSTES.");
            else
                lblEstado.setText("  Escuchando " + (entrada.isEmpty() ? "la entrada de sonido por defecto" : entrada)
                        + (enFt() ? " · los contactos de FT8/FT4 hechos con WSJT-X siguen llegando solos al LOG" : ""));
        } catch (Exception ex) {
            if (dosVfo) { ponerDos(false, ex.getMessage() + ": no se pueden escuchar los dos VFO."); return; }      // 2.58: se vuelve a lo de siempre
            btnEscuchar.setSelected(false);
            System.out.println("[Digitales] No se pudo escuchar: " + ex.getMessage());
            lblEstado.setText("  " + ex.getMessage() + ". Elige la entrada de la emisora en AJUSTES.");
        }
    }

    /** RTTY: la parte de abajo cambia a la de RTTY (y al volver a FT8/FT4, otra vez a la de siempre). */
    private void ponerRtty(boolean si) {
        if (si == enRtty) return;
        if (si) {
            ponerCw(false);
            ponerSstv(false);
            ponerDos(false, null);
            if (txActivo || emisor.transmitiendo()) desactivarTx("Se ha cambiado a RTTY: transmisión de FT8/FT4 parada.");
            if (rtty == null) { rtty = new VentanaRtty(app, this); tarjetas.add(rtty, "RTTY"); }
            ((CardLayout) tarjetas.getLayout()).show(tarjetas, "RTTY");
            enRtty = true;
            rtty.activar();
            lblEstado.setText("  Modo RTTY: elige la banda arriba para ir a la zona de RTTY.");
        } else {
            if (rtty != null) rtty.desactivar();
            ((CardLayout) tarjetas.getLayout()).show(tarjetas, "FT");
            enRtty = false;
        }
        alCambiarDeModo();
        llenarBandas();
    }

    /** CW: igual que RTTY, la parte de abajo cambia a la de CW. */
    private void ponerCw(boolean si) {
        if (si == enCw) return;
        if (si) {
            ponerRtty(false);
            ponerSstv(false);
            ponerDos(false, null);
            if (txActivo || emisor.transmitiendo()) desactivarTx("Se ha cambiado a CW: transmisión de FT8/FT4 parada.");
            if (cw == null) { cw = new VentanaCw(app, this); tarjetas.add(cw, "CW"); }
            ((CardLayout) tarjetas.getLayout()).show(tarjetas, "CW");
            enCw = true;
            cw.activar();
            lblEstado.setText("  Modo CW: elige la banda arriba para ir a la zona de CW.");
        } else {
            if (cw != null) cw.desactivar();
            ((CardLayout) tarjetas.getLayout()).show(tarjetas, "FT");
            enCw = false;
        }
        alCambiarDeModo();
        llenarBandas();
    }

    /** 2.68: SSTV (imágenes): igual que RTTY y CW. De momento, solo recibe. */
    private void ponerSstv(boolean si) {
        if (si == enSstv) return;
        if (si) {
            ponerRtty(false);
            ponerCw(false);
            ponerDos(false, null);
            if (txActivo || emisor.transmitiendo()) desactivarTx("Se ha cambiado a SSTV: transmisión de FT8/FT4 parada.");
            if (sstv == null) { sstv = new VentanaSstv(app, this); tarjetas.add(sstv, "SSTV"); }
            ((CardLayout) tarjetas.getLayout()).show(tarjetas, "SSTV");
            enSstv = true;
            sstv.activar();
            lblEstado.setText("  Modo SSTV: elige la banda arriba para ir a la frecuencia de las imágenes.");
        } else {
            if (sstv != null) sstv.desactivar();
            ((CardLayout) tarjetas.getLayout()).show(tarjetas, "FT");
            enSstv = false;
        }
        alCambiarDeModo();
        llenarBandas();
    }
    void decir(String t) { lblEstado.setText("  " + t); }
    /** 2.78: algo que dice la emisora mientras transmite. */
    static void avisoDeLaEmisora(String t) { if (instancia != null && instancia.isDisplayable()) instancia.decir(t); }

    private void cambiarModo(String m) {
        ponerRtty(false);
        ponerCw(false);
        ponerSstv(false);
        if (txActivo || emisor.transmitiendo()) desactivarTx("Se ha cambiado de modo: transmisión parada.");
        motor.ponerModo("FT4".equals(m) ? GeneradorFtx.Modo.FT4 : GeneradorFtx.Modo.FT8);
        if (motorB != null) motorB.ponerModo(motor.modo());
        LibroGuardiaUI.ConfigApp.put("DIGITALES_MODO", m);
        llenarBandas();
        generarMensajes();
        lblEstado.setText("  Modo " + m + ": elige la banda arriba para ir a su frecuencia de llamada.");
    }

    // ------------------------------------------------------------------ 2.53: cada modo, a su frecuencia (idea de Javier, 26-dic-2026)
    /**
     * 2.71: lo de FT8 y FT4 (descodificar, la barra de los 15 segundos, el aviso del reloj y la línea de abajo), solo en FT8 y FT4.
     * En SSTV, CW y RTTY se seguía descodificando por detrás, y sus textos salían encima de los del modo.
     */
    private boolean enFt() { return !enCw && !enRtty && !enSstv; }
    private String avisoReloj = " ";
    private void ponerReloj(String t) { avisoReloj = t; lblReloj.setText(enFt() ? t : " "); }
    private void alCambiarDeModo() {
        motor.ponerDescodificar(enFt());
        ponerReloj(avisoReloj);
        if (enFt()) emisor.descodificado(Math.floorDiv(System.currentTimeMillis(), motor.periodoMs()) * motor.periodoMs() - motor.periodoMs());   // el periodo de antes no se va a descodificar: que no se espere por él
    }
    private String modoDeAhora() { return enCw ? "CW" : enRtty ? "RTTY" : enSstv ? "SSTV" : motor.modo().name(); }

    /** Se ha pulsado un modo: se cambia y la emisora va a su frecuencia en la banda en la que está. */
    private void yASuFrecuencia(String modo, Runnable cambiar) {
        boolean transmitia = transmite();      // antes de cambiar: al cambiar de modo se corta
        cambiar.run();
        if (!porAjuste) aSuFrecuencia(modo, transmitia);
    }

    /** Con el CAT, y sin transmitir. Si no se sabe dónde está la emisora, o ese modo no tiene frecuencia en la banda, no se mueve (y se dice). */
    private void aSuFrecuencia(String modo, boolean transmitia) {
        ControlEmisora cat = app.cat;
        if (!LibroGuardiaUI.catConectado) return;
        if (transmitia || transmite() || cat.transmiteEnPantalla()) {
            lblEstado.setText("  Modo " + modo + ": la emisora estaba transmitiendo y no se ha movido. Pulsa la banda arriba.");
            return;
        }
        String banda = cat.ultimaFreqCatHz >= 100_000 ? app.bandaPorFrecuencia(cat.ultimaFreqCatHz) : null;
        long hz = 0;
        if (modo.equals("CW")) { for (String[] b : FREC_CW) if (b[0].equals(banda)) hz = Long.parseLong(b[1]); }
        else hz = llamada(modo, banda);
        if (hz <= 0) {
            lblEstado.setText("  " + modo + " no tiene frecuencia " + (banda == null ? "donde está la emisora" : "en " + banda) + ": no se ha movido. Pulsa otra banda arriba.");
            return;
        }
        irAFrecuencia(hz, modo);
        if (modo.equals("WSPR")) wspr("ponerBanda", hz);
        ponerBandaEnLista(hz);
    }

    private void llenarBandas() {
        String[][] tabla = enCw ? FREC_CW : enRtty ? FREC_RTTY : enSstv ? FREC_SSTV : motor.modo() == GeneradorFtx.Modo.FT8 ? FREC_FT8 : FREC_FT4;
        for (Map.Entry<String, JToggleButton> e : botonesBanda.entrySet()) {
            String hz = null;
            for (String[] b : tabla) if (b[0].equals(e.getKey())) hz = b[1];
            e.getValue().setEnabled(hz != null);
            Object nm = modoDeAhora();
            e.getValue().setToolTipText(hz == null ? e.getKey() + ": no hay frecuencia de " + nm
                    : e.getKey() + ": ir a " + formatoMhz(Long.parseLong(hz)) + " MHz (" + nm + ")"
                    + ("CB".equals(e.getKey()) ? " · en CB solo se escucha" : ""));
        }
        ponerBandaEnLista(frecuenciaEmisora());
    }

    private boolean comprobandoHora = false;

    /**
     * Pinchar en el reloj: se pregunta la hora a internet y, si va mal, se ofrece poner en hora el ordenador.
     * automatico = al abrir DIGITALES: no pregunta nada; si hay diferencia, la corrige (Windows pide el permiso).
     */
    private void comprobarHora(boolean automatico) {
        if (comprobandoHora) return;
        comprobandoHora = true;
        lblEstado.setText("  Comprobando la hora con " + HoraNtp.SERVIDORES[0] + "…");
        Thread t = new Thread(() -> {
            HoraNtp.Medida m;
            try { m = HoraNtp.medir(); }
            catch (Exception ex) {
                SwingUtilities.invokeLater(() -> { comprobandoHora = false; lblEstado.setText("  No se ha podido comprobar la hora: " + ex.getMessage()); });
                return;
            }
            SwingUtilities.invokeLater(() -> { if (automatico) horaAutomatica(m); else resultadoHora(m, false); });
        }, "ComprobarHora");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Al abrir DIGITALES: si el reloj está en hora, solo se dice en la línea de estado; si está desincronizado,
     * sale el aviso con cuánto va desfasado y se pregunta si se quiere sincronizar (igual que al pinchar en el reloj).
     */
    private void horaAutomatica(HoraNtp.Medida m) {
        double s = -m.desfaseMs() / 1000.0;
        if (Math.abs(s) < 0.3) {
            comprobandoHora = false;
            lblEstado.setText("  Reloj comprobado con " + m.servidor() + ": el ordenador está en hora.");
            return;
        }
        resultadoHora(m, false);
    }

    private void resultadoHora(HoraNtp.Medida m, boolean despuesDeCorregir) {
        comprobandoHora = false;
        double s = -m.desfaseMs() / 1000.0;   // positivo = el ordenador va adelantado
        String como = Math.abs(s) < 0.3 ? "está en hora" : String.format(Locale.GERMANY, "va %s %.2f s", s > 0 ? "ADELANTADO" : "ATRASADO", Math.abs(s));
        String txt = "Según " + m.servidor() + ", el reloj del ordenador " + como + ".";
        lblEstado.setText("  " + txt);
        if (despuesDeCorregir) {
            JOptionPane.showMessageDialog(this, "Hecho. " + txt, "Hora del ordenador", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (Math.abs(s) < 0.3) {
            JOptionPane.showMessageDialog(this, txt + "\nNo hace falta hacer nada.", "Hora del ordenador", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String cuanto = String.format(Locale.GERMANY, "%.2f segundos %s", Math.abs(s), s > 0 ? "ADELANTADO" : "ATRASADO");
        int r = JOptionPane.showConfirmDialog(this,
                "El reloj del ordenador está DESINCRONIZADO: va " + cuanto + "\n(comprobado con " + m.servidor() + ").\n\n"
                        + "Para FT8 y FT4 el reloj tiene que ir en hora (menos de 0,3 segundos de diferencia).\n\n"
                        + "¿Quieres sincronizar el reloj ahora?\n\n"
                        + "Aviso: para poner en hora el reloj de Windows se abrirá PowerShell (un programa de Windows)\n"
                        + "y Windows te pedirá permiso de administrador. Es normal: acepta para que se ajuste la hora.",
                "Reloj desincronizado", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (r != JOptionPane.YES_OPTION) return;
        comprobandoHora = true;
        lblEstado.setText("  Poniendo en hora el ordenador (acepta el permiso de Windows)…");
        long ajuste = m.desfaseMs();
        Thread t = new Thread(() -> {
            try {
                HoraNtp.corregirWindows(ajuste);
                HoraNtp.Medida otra = HoraNtp.medir();
                SwingUtilities.invokeLater(() -> resultadoHora(otra, true));
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> { comprobandoHora = false; lblEstado.setText("  No se ha puesto en hora: " + ex.getMessage()); });
            }
        }, "PonerHora");
        t.setDaemon(true);
        t.start();
    }

    /** Se enciende el botón de la banda en la que está la emisora (ninguno si no está en una de ellas). */
    private void ponerBandaEnLista(long hz) {
        String banda = hz > 0 ? app.bandaPorFrecuencia(hz) : null;
        for (Map.Entry<String, JToggleButton> e : botonesBanda.entrySet()) {
            boolean es = banda != null && e.getKey().equalsIgnoreCase(banda);
            if (e.getValue().isSelected() != es) e.getValue().setSelected(es);
        }
    }

    /** Cifras de 7 segmentos (las mismas que el display de la ventana principal); ':' y '.' como puntos. */
    private static final class Siete extends JLabel {
        private final int ancho, alto;
        private final Color color;

        Siete(String t, int ancho, int alto, Color color) {
            super(t);
            this.ancho = ancho;
            this.alto = alto;
            this.color = color;
            setOpaque(false);
        }

        private int anchoDe(char c) { return c == ':' ? ancho / 2 : ancho; }

        @Override public Dimension getPreferredSize() {
            int w = 4;
            for (char c : getText().toCharArray()) w += anchoDe(c);
            return new Dimension(w, alto + 8);
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int x = 2, y = (getHeight() - alto) / 2;
            for (char c : getText().toCharArray()) {
                if (c == ':') {
                    double tam = Math.max(3, ancho * 0.16);
                    g.setColor(color);
                    double cx = x + ancho / 4.0 - tam / 2;
                    g.fill(new java.awt.geom.Rectangle2D.Double(cx, y + alto * 0.28, tam, tam));
                    g.fill(new java.awt.geom.Rectangle2D.Double(cx, y + alto * 0.68, tam, tam));
                } else {
                    ControlEmisora.pintarSieteSegmentos(g, String.valueOf(c), x, y, ancho, alto, color);
                }
                x += anchoDe(c);
            }
            g.dispose();
        }
    }

    private static String formatoMhz(long hz) { return String.format(Locale.US, "%.3f", hz / 1e6); }

    /** Botón de banda: a la frecuencia de llamada de FT8/FT4 de esa banda. */
    private void irABanda(String banda) {
        String[][] tabla = enCw ? FREC_CW : enRtty ? FREC_RTTY : enSstv ? FREC_SSTV : motor.modo() == GeneradorFtx.Modo.FT8 ? FREC_FT8 : FREC_FT4;
        for (String[] b : tabla) if (b[0].equals(banda)) { irAFrecuencia(Long.parseLong(b[1])); break; }
        ponerBandaEnLista(frecuenciaEmisora());
    }

    static String modoSstv(long hz) { return hz >= 144_000_000 ? "FM" : hz < 10_000_000 ? "LSB" : "USB"; }

    /** Pone el contacto (y la emisora, con CAT) en una frecuencia de FT8/FT4: dial en USB. */
    private void irAFrecuencia(long hz) { irAFrecuencia(hz, modoDeAhora()); }
    private void irAFrecuencia(long hz, String m) {
        if (m.equals("SSTV") && enSstv && sstv != null && sstv.conRtl()) { sstv.sintonizar(hz); decir("RTL-SDR en " + String.format(Locale.GERMANY, "%,d", hz) + " Hz " + modoSstv(hz) + ". La emisora no se mueve."); return; }
        ControlEmisora cat = app.cat;
        String banda = app.bandaPorFrecuencia(hz);
        if (banda != null && ControlEmisora.comboContiene(app.cbBanda, banda)) app.cbBanda.setSelectedItem(banda);
        String f = String.format(Locale.GERMANY, "%,d", hz);
        cat.frecuenciaPorPrograma = true;
        try { app.txtFreqTx.setText(f); app.txtFreqRx.setText(f); } finally { cat.frecuenciaPorPrograma = false; }
        if (ControlEmisora.comboContiene(app.cbModo, m)) app.cbModo.setSelectedItem(m);
        boolean conLlave = m.equals("CW") && cw != null && cw.quiereModoCw();
        if (LibroGuardiaUI.catConectado) {
            // CW con la llave o por el puerto COM: la emisora en CW; CW por sonido, FT8/FT4 y RTTY: como diga «Modo al transmitir»
            int codigo = conLlave || m.equals("SSTV") ? ControlEmisora.codigoModoOmniRig(m.equals("SSTV") ? modoSstv(hz) : "CW", hz) : codigoModoTx(hz);
            cat.enviarOrden("DIGITALES " + f, rig -> ControlEmisora.ponerFrecuenciaYModo(rig, (int) hz, codigo));
        }
        cat.refrescarFrontal();
        String nm = "DATOS".equals(modoTx) && !datosEsUsb() ? " (modo DATOS)" : "NINGUNO".equals(modoTx) ? "" : " USB";
        if (conLlave) nm = " (modo CW)";
        if (m.equals("SSTV")) nm = " " + modoSstv(hz);
        lblEstado.setText("  " + m + " en " + formatoMhz(hz) + " MHz" + nm + (LibroGuardiaUI.catConectado ? " (la emisora también)" : " (sin CAT: pon la emisora a mano)"));
    }

    /**
     * 2.52: en CW, deja la emisora en el modo que pide la forma de transmitir, sin perder lo que se está oyendo: en CW, la señal de la raya roja queda en
     * el dial; en USB o datos, el dial baja lo que marca el PITCH y la señal sigue en la raya roja. Devuelve si se le ha mandado algo.
     */
    boolean emisoraParaCw() {
        ControlEmisora cat = app.cat;
        Boolean esta = cat.emisoraEnCw();
        long f = frecuenciaEmisora();
        if (!enCw || cw == null || !LibroGuardiaUI.catConectado || esta == null || f <= 0 || esta == cw.quiereModoCw() || cat.transmiteEnPantalla()) return false;
        if (esta) {
            if (codigoModoTx(f) == 0) return false;      // «Modo al transmitir»: no tocar el modo
            irAFrecuencia(f - cat.pitchCw());
            if (!cat.pitchSabido()) cw.ponerTono(cat.pitchCw());      // sin saber su PITCH, vale la señal del dial
        } else {
            int lado = cat.ladoDelSonido();
            irAFrecuencia(f + lado * Math.round(cw.tono()));
        }
        return true;
    }

    /** Los campos de Hz solo admiten números (regla de Bitácora 26). */
    private static void soloCifras(JTextField t) {
        ((javax.swing.text.AbstractDocument) t.getDocument()).setDocumentFilter(new javax.swing.text.DocumentFilter() {
            @Override public void insertString(FilterBypass fb, int off, String txt, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException {
                replace(fb, off, 0, txt, a);
            }
            @Override public void replace(FilterBypass fb, int off, int len, String txt, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException {
                String limpio = txt == null ? "" : txt.replaceAll("[^0-9]", "");
                if (fb.getDocument().getLength() - len + limpio.length() <= 4) super.replace(fb, off, len, limpio, a);
            }
        });
    }

    private static int limitarHz(String t, int antes) {
        try { int v = Integer.parseInt(t.trim()); return Math.max(100, Math.min(3000, v)); } catch (Exception e) { return antes; }
    }

    private void guardarFrecuencias() {
        LibroGuardiaUI.ConfigApp.putInt("DIGITALES_RX_HZ", rxHz);
        LibroGuardiaUI.ConfigApp.putInt("DIGITALES_TX_HZ", txHz);
        actualizarOpciones();
        actualizarTituloMiFrec();
        cascada.repaint();
    }

    private void actualizarTituloMiFrec() {
        if (bordeMiFrec != null) { bordeMiFrec.setTitle(" MI FRECUENCIA (" + rxHz + " Hz) "); repaint(); }
    }

    private void actualizarOpciones() {
        DescodificadorFt8.Opciones o = new DescodificadorFt8.Opciones();
        o.profundidad = cbProfundidad.getSelectedIndex() + 1;
        o.frecRx = rxHz;
        o.frecTx = txHz;
        o.miIndicativo = miIndicativo();
        o.suIndicativo = dxIndicativo;
        o.fMin = 200;
        o.fMax = 3000;
        motor.ponerOpciones(o);
        if (motorB != null) motorB.ponerOpciones(o);
    }

    // ------------------------------------------------------------------ yo (operador)
    private String[] misDatos() {
        String op = LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual;
        try { return app.leerDatosOperador(op); } catch (Exception e) { return new String[]{op, "", "", "", ""}; }
    }

    String miIndicativo() { String c = misDatos()[0]; return c == null ? "" : c.trim().toUpperCase(); }

    private String miGrid4() {
        String g = misDatos()[4];
        g = g == null ? "" : g.trim().toUpperCase();
        return g.length() >= 4 ? g.substring(0, 4) : g;
    }

    private boolean mencionaMiIndicativo(String msg) {
        String mio = miIndicativo();
        if (mio.length() < 3) return false;
        for (String w : msg.split(" ")) {
            String x = w.replace("<", "").replace(">", "");
            if (x.equals(mio)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ resultados
    private void mostrarResultados(long inicio, GeneradorFtx.Modo m, List<DescodificadorFt8.Resultado> r, long ms, char vfo) {
        if (vfo == 'B' && !dosVfo) return;      // 2.58: ha llegado después de apagarlo
        boolean enUso = vfo == 0 || (vfo == 'B') == enB;
        cargarLogSiHaceFalta();
        String hora = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(inicio));
        String banda = vfo == 0 ? bandaActual() : bandaDe(vfo);
        // las de más arriba en la lista: las de mi frecuencia y las que me llaman primero
        List<DescodificadorFt8.Resultado> orden = new ArrayList<>(r);
        orden.sort(Comparator.comparingDouble(DescodificadorFt8.Resultado::frecuencia));
        dtsUltimo.clear();
        int nuevos = 0;
        boolean meLlaman = false;
        List<Cascada.Etiqueta> etiquetas = new ArrayList<>();
        for (DescodificadorFt8.Resultado x : orden) {
            String quien = emisor(x.mensaje());
            String[] pais = quien.isEmpty() ? null : LibroGuardiaUI.paisDeIndicativo(quien, banda);
            String estado = estado(x.mensaje(), quien, pais, banda);
            Fila fl = new Fila(inicio, x, pais == null ? "" : pais[1], pais == null ? null : pais[0], estado, banda, vfo);
            filas.add(fl);
            modeloActividad.addRow(new Object[]{hora, x.snr(), String.format(Locale.US, "%.1f", x.dt()), (int) Math.round(x.frecuencia()),
                    x.mensaje(), fl.pais, estado, vfo == 0 ? "" : vfo + " · " + banda});
            dtsUltimo.add(new double[]{x.dt()});
            boolean mia = enUso && Math.abs(x.frecuencia() - rxHz) <= 10 || mencionaMiIndicativo(x.mensaje());
            if (mia) { filasMiFrec.add(fl); if (mencionaMiIndicativo(x.mensaje())) meLlaman = true; }
            if (!quien.isEmpty() && !quien.equals(miIndicativo()) && dirigidoAMi(x.mensaje())) {
                Llamada ll = llamadas.computeIfAbsent(quien, k -> new Llamada(fl));
                ll.fl = fl;
                if (ll.estado == 2 && empiezaContacto(x.mensaje())) ll.estado = 0;      // 2.64: estaba HECHO y me llama otra vez (en otra banda, por ejemplo)
                llamadas.remove(quien); llamadas.put(quien, ll);   // la última, abajo
            }
            etiquetas.add(new Cascada.Etiqueta(x.frecuencia(), x.mensaje().startsWith("CQ") ? "CQ " + quien : quien));
            nuevos++;
            if (enUso && !dxIndicativo.isEmpty() && x.mensaje().contains(dxIndicativo)) actualizarPasos(x.mensaje());
        }
        // no dejar que la lista crezca sin fin
        while (filas.size() > 600) { filas.remove(0); modeloActividad.removeRow(0); }
        while (filasMiFrec.size() > 40) filasMiFrec.remove(0);
        (vfo == 'B' ? cascadaB : cascada).ponerEtiquetas(etiquetas);
        pintarMiFrec();
        pintarMeLlaman();
        // bajar al final de la lista
        if (tablaActividad.getRowCount() > 0 && (tablaActividad.getRowSorter() == null || tablaActividad.getRowSorter().getSortKeys().isEmpty()))
            tablaActividad.scrollRectToVisible(tablaActividad.getCellRect(tablaActividad.getRowCount() - 1, 0, true));
        // reloj del ordenador: si las señales llegan con DT parecido y grande, el reloj va mal
        relojSegunDt();
        if (enUso) {      // 2.58: el contacto va por el VFO en uso; lo que me llame por el otro sale en ME LLAMAN
            secuencia(inicio, r);
            emisor.descodificado(inicio);
        }
        if (meLlaman && LibroGuardiaUI.ConfigApp.getInt("DIGITALES_SONIDO_LLAMADA", 1) == 1) Toolkit.getDefaultToolkit().beep();
        // 2.25: cada periodo, al registro de fallos: señales, nivel del sonido y frecuencia de la emisora
        int nn = nivelN;
        System.out.println((vfo == 0 ? "" : "VFO " + vfo + " ") + String.format(java.util.Locale.ROOT, "[Digitales] %s %s · %d señales · %.1f s · nivel %s · %s%s", m, hora, nuevos, ms / 1000.0,
                nn == 0 ? "sin sonido" : String.format(java.util.Locale.ROOT, "%.0f/%.0f/%.0f dB (mín/media/máx)", nivelMin, nivelSuma / nn, nivelMax),
                emisor.transmitiendo() ? "transmitiendo" : "escuchando", txActivo ? " · TX activo" : ""));
        nivelMin = 999; nivelMax = -999; nivelSuma = 0; nivelN = 0;
        if (vfo != 0 && avisoDeSonido() != null) { if (!emisor.transmitiendo()) lblEstado.setText("  " + avisoDeSonido()); return; }
        if (enFt() && !emisor.transmitiendo()) lblEstado.setText((vfo == 0 ? "" : "  VFO " + vfo) + String.format("  %s %s · %d señales · descodificado en %.1f s · %s", m, hora, nuevos, ms / 1000.0,
                motor.enMarcha() ? (txActivo ? "TX activo" : "escuchando") : "parado") + (avisoSecuencia == null ? "" : " · " + avisoSecuencia));
    }

    private void relojSegunDt() {
        relojMediana = null;
        if (dtsUltimo.size() >= 5) {
            double[] d0 = dtsUltimo.stream().mapToDouble(a -> a[0]).sorted().toArray();
            relojMediana = d0[d0.length / 2];
        }
        if (dtsUltimo.size() < 3) { ponerReloj("<html><span style='color:#8fa6c8'>reloj: esperando señales</span></html>"); return; }
        double[] d = dtsUltimo.stream().mapToDouble(a -> a[0]).sorted().toArray();
        double med = d[d.length / 2];
        String txt = String.format(Locale.GERMANY, "%+.1f s", med);
        if (Math.abs(med) <= 0.5) ponerReloj("<html><span style='color:#50e650'>reloj bien " + txt + "</span></html>");
        else ponerReloj("<html><span style='color:#ff8040'>reloj desfasado " + txt + ": ponlo en hora</span></html>");
    }

    /** Quién envía el mensaje (el segundo indicativo; en "CQ ..." el que llama). */
    static String emisor(String msg) {
        String[] w = msg.split(" ");
        if (w.length == 0) return "";
        if (w[0].equals("CQ") || w[0].equals("QRZ")) {
            // CQ [DX|POTA|nnn] INDICATIVO [GRID]
            for (int i = 1; i < w.length; i++) {
                String x = w[i].replace("<", "").replace(">", "");
                if (pareceIndicativo(x)) return x;
            }
            return "";
        }
        if (w.length == 5 && w[1].equals("RR73;")) {   // FOX: "K1ABC RR73; W9XYZ <KH7Z> -12" lo manda KH7Z
            String x = w[3].replace("<", "").replace(">", "");
            return pareceIndicativo(x) ? x : "";
        }
        if (w.length >= 2) {
            String x = w[1].replace("<", "").replace(">", "");
            if (w[0].endsWith(";") && w.length >= 3) x = w[2];   // "TU; A B ..." o "A RR73; B <C> -10"
            return pareceIndicativo(x) ? x : "";
        }
        return "";
    }

    static boolean pareceIndicativo(String x) {
        return x.length() >= 3 && x.matches("[A-Z0-9/]+") && x.matches(".*[0-9].*") && x.matches(".*[A-Z].*") && !x.matches("[A-R]{2}[0-9]{2}");
    }

    /** Grid (4) que aparece en el mensaje, o "". */
    static String gridDe(String msg) {
        String[] w = msg.split(" ");
        String u = w[w.length - 1];
        if (u.matches("[A-R]{2}[0-9]{2}") && !u.equals("RR73")) return u;
        return "";
    }

    /**
     * 2.66: con qué se apunta en «hecho» el país de un indicativo: la entidad DXCC (Canarias, Cerdeña, Hawái… son países aparte), la misma
     * para el aviso y para el color. Sale de cty.dat si está descargado y, si no, de la lista de prefijos de Bitácora 26. null = no se sabe.
     */
    private static String clavePais(String indicativo, String banda, String[] pais) {
        DatosDigitales.Entidad e = "CB".equalsIgnoreCase(banda) ? null : DatosDigitales.buscar(indicativo, ColoresDigitales.wae);
        return e != null ? "DXCC:" + e.prefijo() : pais == null ? null : "PAIS:" + pais[1];
    }

    private String estado(String msg, String quien, String[] pais, String banda) {
        if (!quien.isEmpty() && quien.equals(miIndicativo())) return "TU SEÑAL";   // tu propia transmisión, oída por el audio
        if (mencionaMiIndicativo(msg)) return "TE LLAMA";
        if (quien.isEmpty()) return "";
        boolean avisoPais = LibroGuardiaUI.ConfigApp.getInt("DIGITALES_AVISO_PAIS", 1) == 1;
        boolean avisoGrid = LibroGuardiaUI.ConfigApp.getInt("DIGITALES_AVISO_LOCATOR", 1) == 1;
        boolean avisoTrab = LibroGuardiaUI.ConfigApp.getInt("DIGITALES_AVISO_TRABAJADO", 1) == 1;
        // 2.66 (Javier, 30-dic-2026): si el país o el locator ya se tiene en otra banda, el aviso lo dice: «PAÍS NUEVO 20m»
        String cp = clavePais(quien, banda, pais);
        if (avisoPais && cp != null && !hecho.contains(cp + "|" + banda)) return hecho.contains(cp) ? "PAÍS NUEVO " + banda : "PAÍS NUEVO";
        String g = gridDe(msg);
        if (avisoGrid && !g.isEmpty() && !hecho.contains("GRID:" + g + "|" + banda)) return hecho.contains("GRID:" + g) ? "LOC. NUEVO " + banda : "LOCATOR NUEVO";
        if (avisoTrab && trabajadosBanda.contains(quien + "|" + banda)) return "YA TRABAJADO";
        if (avisoTrab && trabajados.contains(quien)) return "OTRA BANDA";
        return "";
    }

    /** 2.53: en las Kenwood, el modo «datos» del cable es FSK, que solo vale para RTTY con su propio aparato: FT8 y los demás van por sonido, en USB. */
    private static boolean datosEsUsb() {
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        return e != null && e.modelo.startsWith("Kenwood");
    }

    /** Código de modo de OmniRig según «Modo al transmitir» (0 = no tocar el modo). */
    private int codigoModoTx(long hz) {
        return switch (modoTx) {
            case "NINGUNO" -> 0;
            case "DATOS" -> datosEsUsb() ? ControlEmisora.codigoModoOmniRig("USB", hz) : PM_DIG_U;
            default -> ControlEmisora.codigoModoOmniRig("USB", hz);
        };
    }

    /**
     * Pone el modo en la emisora. Para «Datos (DATA-U)» en los Yaesu modernos (FT-891, FT-991, FT-710, FTDX10, FTDX101)
     * se manda la orden directa MD0C; (DATA-USB), porque OmniRig los pone en RTTY con su modo «datos».
     */
    static void ponerModoEmisora(RigCat rig, int codigo) {
        if (codigo == PM_DIG_U) {
            String tipo = "";
            try { tipo = rig.getTexto("RigType").toUpperCase(Locale.ROOT).replace(" ", "").replace("-", ""); } catch (Exception ignored) { }
            if (tipo.contains("FT891") || tipo.contains("FT991") || tipo.contains("FT710") || tipo.contains("FTDX10") || tipo.contains("FTDX101")) {
                rig.orden(rig instanceof RigDirecto rd && rd.dosVfo() && rd.enB() ? "MD1C;" : "MD0C;");      // 2.58: la FTDX101, al VFO en el que está
                return;
            }
        }
        rig.put("Mode", codigo);
    }

    /** Antes de transmitir: modo de la emisora (si se ha pedido) y, con PTT por COM, abrir ya el puerto. */
    private void prepararTransmision() {
        long hz = frecuenciaEmisora();
        int codigo = codigoModoTx(hz);
        if (LibroGuardiaUI.catConectado && codigo != 0) {
            boolean cambia = hz > 0 && app.cat.modoCrudo != codigo;      // 2.50: al cambiar de modo, la FT-891 mueve la frecuencia: se deja donde estaba
            app.cat.enviarOrden("DIGITALES modo", rig -> { ponerModoEmisora(rig, codigo); if (cambia) ControlEmisora.ponerFrecuenciaEmisora(rig, (int) hz); });
        }
        if ("RTS".equals(metodoPtt) || "DTR".equals(metodoPtt)) {
            Thread t = new Thread(() -> {
                try { serie(metodoPtt, puertoPtt); }
                catch (Exception e) { SwingUtilities.invokeLater(() -> desactivarTx("PTT: " + e.getMessage())); }
            }, "AbrirPttSerie");
            t.setDaemon(true);
            t.start();
        }
    }

    /** El PTT, según el ajuste (lo llama el emisor desde su hilo). */
    void ponerPtt(boolean tx) throws Exception { ponerPttCon(metodoPtt, puertoPtt, tx); }

    private void ponerPttCon(String metodo, String puerto, boolean tx) throws Exception {
        switch (metodo) {
            case "VOX" -> { }   // la emisora (o el interfaz) pasa sola a transmisión al llegarle el audio
            case "RTS", "DTR" -> serie(metodo, puerto).poner(tx);
            default -> app.cat.pttDigitales(tx);
        }
    }

    private synchronized PttSerie serie(String metodo, String puerto) throws Exception {
        boolean rts = "RTS".equals(metodo);
        if (serie == null || !serie.es(puerto, rts)) {
            if (serie != null) serie.close();
            serie = null;
            serie = new PttSerie(puerto, rts);
        }
        return serie;
    }

    private synchronized void cerrarSerie() {
        if (serie != null) { serie.close(); serie = null; }
    }

    /**
     * Frecuencia de la emisora en Hz (-1 si no se sabe): con CAT, la que da la emisora; si no, la del display
     * de la ventana principal.
     */
    /** 2.69: en SSTV con el RTL-SDR, la frecuencia es la suya. */
    private boolean conRtl() { return enSstv && sstv != null && sstv.conRtl() && EscuchaRtl.actual() != null && EscuchaRtl.SSTV.equals(EscuchaRtl.actual().para); }
    long frecuenciaEmisora() {
        if (conRtl()) return Math.round(EscuchaRtl.actual().ahora());
        if (dosVfo) { long x = hzDe(enB ? 'B' : 'A'); if (x > 0) return x; }      // 2.58
        if (LibroGuardiaUI.catConectado && app.cat != null) {
            long c = app.cat.ultimaFreqCatHz;
            if (c >= 100_000 && c <= 470_000_000) return c;
        }
        String t = app.txtFreqTx.getText();
        long hz = ControlEmisora.herciosDeTexto(t);
        if (hz > 0) return hz;
        String d = t == null ? "" : t.replaceAll("[^0-9]", "");   // por si viene con otro separador
        if (d.length() >= 6 && d.length() <= 9) {
            long v = Long.parseLong(d);
            if (v >= 100_000 && v <= 470_000_000) return v;
        }
        return -1;
    }

    private String bandaActual() {
        try {
            long hz = frecuenciaEmisora();
            String b = hz > 0 ? app.bandaPorFrecuencia(hz) : null;
            if (b != null && !b.isEmpty()) return b;
        } catch (Exception ignored) { }
        Object b = app.cbBanda.getSelectedItem();
        return b == null ? "" : b.toString();
    }

    /** Lee del LOG qué indicativos, países y locators se han trabajado (cada 5 minutos como mucho). */
    private void cargarLogSiHaceFalta() {
        if (System.currentTimeMillis() - ultimaCargaLog < 5 * 60_000) return;
        ultimaCargaLog = System.currentTimeMillis();
        trabajados.clear(); trabajadosBanda.clear(); datosLog.clear();
        hecho.clear();
        try (Connection c = LibroGuardiaUI.DatabaseManager.conectar(); Statement s = c.createStatement();
             ResultSet r = s.executeQuery("SELECT indicativo, banda, grid, nombre, qth, modo, via FROM qsos ORDER BY id")) {
            while (r.next()) {
                String ind = r.getString(1) == null ? "" : r.getString(1).trim().toUpperCase();
                String banda = r.getString(2) == null ? "" : r.getString(2).trim(), bien = PanelTrabajado.normalizarBanda(banda);
                if (bien != null) banda = bien;      // 2.66: escrita a mano en el LOG puede poner «20M» o «20»: es 20m
                String grid = r.getString(3) == null ? "" : r.getString(3).trim().toUpperCase();
                if (ind.isEmpty()) continue;
                trabajados.add(ind);
                trabajadosBanda.add(ind + "|" + banda);
                String cp = clavePais(ind, banda, LibroGuardiaUI.paisDeIndicativo(ind, banda));
                String modo = r.getString(6) == null ? "" : r.getString(6).trim().toUpperCase();
                boolean cuenta = Via.cuentaElPais(r.getString(7));      // 2.66: por un repetidor o por WiRES-X no cuenta como país (ni locator, ni zona) trabajado
                apuntar("CALL:" + ind, banda, modo);
                if (cuenta && grid.length() >= 4) { apuntar("GRID:" + grid.substring(0, 4), banda, modo); apuntar("CAMPO:" + grid.substring(0, 2), banda, modo); }
                if (cuenta && cp != null) apuntar(cp, banda, modo);
                if (cuenta && !"CB".equalsIgnoreCase(banda)) {
                    DatosDigitales.Entidad e = DatosDigitales.buscar(ind, ColoresDigitales.wae);
                    if (e != null) {
                        apuntar("CONT:" + e.continente(), banda, modo);
                        apuntar("CQZ:" + e.zonaCq(), banda, modo);
                        apuntar("ITU:" + e.zonaItu(), banda, modo);
                    }
                }
                String nombre = r.getString(4) == null ? "" : r.getString(4).trim();
                String qth = r.getString(5) == null ? "" : r.getString(5).trim();
                if (!nombre.isEmpty() || !qth.isEmpty() || !grid.isEmpty()) datosLog.put(ind, new String[]{nombre, qth, grid});
            }
        } catch (Exception e) {
            lblEstado.setText("  No se ha podido leer el LOG: " + e.getMessage());
        }
    }

    /** ME LLAMAN: rojo = aún no le he contestado, ámbar = le he contestado pero no está terminado, sin color = hecho. */
    private void pintarMeLlaman() {
        panelMeLlaman.removeAll();
        while (llamadas.size() > 40) llamadas.remove(llamadas.keySet().iterator().next());
        if (llamadas.isEmpty()) {
            JLabel v = lbl("Nadie te ha llamado todavía.", f(Font.PLAIN, 12), GRIS);
            v.setAlignmentX(0);
            panelMeLlaman.add(v);
        }
        for (Map.Entry<String, Llamada> en : llamadas.entrySet()) {
            Llamada ll = en.getValue();
            Fila fl = ll.fl;
            Color fondo = ll.estado == 0 ? new Color(232, 96, 96) : ll.estado == 1 ? AMBAR : CAMPO;
            Color letra = ll.estado == 2 ? TEXTO : new Color(25, 25, 25);
            JPanel fila = new JPanel(new BorderLayout(8, 0));
            fila.setBackground(fondo);
            fila.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));
            String h = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(fl.inicio));
            fila.add(lbl(h + String.format(" %3d", fl.r.snr()), MONO, letra), BorderLayout.WEST);
            fila.add(lbl(fl.r.mensaje(), MONO_N, letra));
            fila.add(lbl(ll.estado == 2 ? "HECHO" : ll.estado == 1 ? "A MEDIAS" : "TE LLAMA", f(Font.BOLD, 11), letra), BorderLayout.EAST);
            fila.setMaximumSize(new Dimension(Integer.MAX_VALUE, 26));
            fila.setAlignmentX(0);
            fila.setToolTipText("Doble clic: elegir · botón derecho: más opciones");
            String call = en.getKey();
            fila.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) elegirEstacion(fl);
                }
                @Override public void mousePressed(MouseEvent e) { if (e.isPopupTrigger()) menu(e); }
                @Override public void mouseReleased(MouseEvent e) { if (e.isPopupTrigger()) menu(e); }
                private void menu(MouseEvent e) {
                    JPopupMenu m = new JPopupMenu();
                    JMenuItem q = new JMenuItem("Ver " + call + " en QRZ.com");
                    q.addActionListener(a -> verEnQrz(call));
                    JMenuItem sel = new JMenuItem("Seleccionar contacto");
                    sel.addActionListener(a -> elegirEstacion(fl));
                    JMenuItem resp = new JMenuItem("Responder");
                    resp.addActionListener(a -> { elegirEstacion(fl); activarTx(true); });
                    m.add(q); m.add(sel); m.add(resp);
                    m.show(e.getComponent(), e.getX(), e.getY());
                }
            });
            panelMeLlaman.add(fila);
            panelMeLlaman.add(Box.createVerticalStrut(2));
        }
        panelMeLlaman.revalidate();
        panelMeLlaman.repaint();
        SwingUtilities.invokeLater(() -> panelMeLlaman.scrollRectToVisible(new Rectangle(0, panelMeLlaman.getHeight() - 1, 1, 1)));
    }

    /** Indicativos que se han oído transmitir en la banda (para «¿Quién me oye?»). */
    private java.util.Set<String> oidosEnBanda() {
        java.util.Set<String> r = new java.util.HashSet<>();
        for (Fila fl : filas) { String q = emisor(fl.r.mensaje()); if (!q.isEmpty()) r.add(q.toUpperCase()); }
        return r;
    }

    /** Desde «¿Quién me oye?»: elige (y si se pide, responde a) la última vez que se oyó a esa estación en la banda. */
    private boolean elegirPorIndicativo(String call, boolean responder) {
        for (int i = filas.size() - 1; i >= 0; i--) {
            Fila fl = filas.get(i);
            if (call.equalsIgnoreCase(emisor(fl.r.mensaje()))) {
                elegirEstacion(fl);
                if (responder) activarTx(true);
                toFront();
                return true;
            }
        }
        return false;
    }

    private void verEnQrz(String call) {
        if (call == null || call.isBlank()) return;
        try { Desktop.getDesktop().browse(new java.net.URI("https://www.qrz.com/db/" + java.net.URLEncoder.encode(call.trim(), java.nio.charset.StandardCharsets.UTF_8))); }
        catch (Exception ex) { lblEstado.setText("  No se ha podido abrir QRZ.com: " + ex.getMessage()); }
    }

    private void pintarMiFrec() {
        panelMiFrec.removeAll();
        for (Fila fl : filasMiFrec) {
            JPanel fila = new JPanel(new BorderLayout(8, 0));
            boolean yo = "TX".equals(fl.estado);
            ColoresDigitales.Estilo tipo = tipoColor(fl);
            fila.setBackground(tipo.fondo());
            fila.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));
            String h = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(fl.inicio));
            fila.add(lbl(h + (yo ? "  TX" : String.format(" %3d", fl.r.snr())), MONO, tipo.letra()), BorderLayout.WEST);
            fila.add(lbl(fl.r.mensaje(), MONO_N, tipo.letra()));
            fila.setMaximumSize(new Dimension(Integer.MAX_VALUE, 26));
            fila.setAlignmentX(0);
            panelMiFrec.add(fila);
            panelMiFrec.add(Box.createVerticalStrut(2));
        }
        panelMiFrec.revalidate();
        panelMiFrec.repaint();
        SwingUtilities.invokeLater(() -> panelMiFrec.scrollRectToVisible(new Rectangle(0, panelMiFrec.getHeight() - 1, 1, 1)));
    }

    /**
     * Color que le toca a una línea (Ajustes → Colores, como en WSJT-X). Los «nuevo...» (continente, zonas, país,
     * locator, indicativo) solo se miran en los CQ, y en los 73 / RR73 si está marcada esa opción.
     */
    private ColoresDigitales.Estilo tipoColor(Fila fl) {
        String msg = fl.r.mensaje();
        boolean tx = "TX".equals(fl.estado);
        String quien = tx ? "" : emisor(msg);
        Set<String> c = new HashSet<>();
        if (tx) c.add(ColoresDigitales.TX);
        if (!tx && mencionaMiIndicativo(msg) && !quien.equals(miIndicativo())) c.add(ColoresDigitales.MIO);
        boolean cq = msg.startsWith("CQ ");
        if (cq) c.add(ColoresDigitales.CQ);
        String[] w = msg.split(" ");
        String ult = w[w.length - 1];
        boolean es73 = ult.equals("73") || ult.equals("RR73");
        if (!tx && !quien.isEmpty() && !quien.equals(miIndicativo())) {
            if (DatosDigitales.usuarioLotw(quien, ColoresDigitales.lotwDias)) c.add(ColoresDigitales.LOTW);
            if (cq || (ColoresDigitales.tambien73 && es73)) {
                boolean cb = "CB".equalsIgnoreCase(fl.banda);
                String b = fl.banda;
                nuevo(c, "CALL:" + quien, b, ColoresDigitales.CALL, ColoresDigitales.CALL_BANDA);
                String g = gridDe(msg);
                if (g.isEmpty() && cq) g = DatosDigitales.gridCall3(quien).length() >= 4 ? DatosDigitales.gridCall3(quien).substring(0, 4) : "";
                if (!g.isEmpty()) {
                    if (ColoresDigitales.soloCampos) nuevo(c, "CAMPO:" + g.substring(0, 2), b, ColoresDigitales.GRID, ColoresDigitales.GRID_BANDA);
                    else nuevo(c, "GRID:" + g, b, ColoresDigitales.GRID, ColoresDigitales.GRID_BANDA);
                }
                if (!cb) {
                    DatosDigitales.Entidad e = DatosDigitales.buscar(quien, ColoresDigitales.wae);
                    if (e != null) {
                        nuevo(c, "DXCC:" + e.prefijo(), b, ColoresDigitales.DXCC, ColoresDigitales.DXCC_BANDA);
                        nuevo(c, "CONT:" + e.continente(), b, ColoresDigitales.CONT, ColoresDigitales.CONT_BANDA);
                        nuevo(c, "CQZ:" + e.zonaCq(), b, ColoresDigitales.CQZ, ColoresDigitales.CQZ_BANDA);
                        nuevo(c, "ITU:" + e.zonaItu(), b, ColoresDigitales.ITU, ColoresDigitales.ITU_BANDA);
                    } else if (!fl.pais.isEmpty()) {   // sin cty.dat: el país sale de la lista de prefijos de Bitácora 26
                        nuevo(c, "PAIS:" + fl.pais, b, ColoresDigitales.DXCC, ColoresDigitales.DXCC_BANDA);
                    }
                }
            }
        }
        return ColoresDigitales.estilo(c, quien);
    }

    /** Si «clave» no se ha trabajado nunca → tipo «nuevo»; si no se ha trabajado en esta banda → «nuevo en banda». */
    private void nuevo(Set<String> c, String clave, String banda, String tipoNuevo, String tipoBanda) {
        String m = ColoresDigitales.porModo ? "#" + motor.modo().name() : "";
        if (!hecho.contains(clave + m)) c.add(tipoNuevo);
        else if (!hecho.contains(clave + "|" + banda + m)) c.add(tipoBanda);
    }

    /** Apunta en «hecho» lo trabajado (con y sin banda, con y sin modo). */
    private void apuntar(String clave, String banda, String modo) {
        hecho.add(clave);
        hecho.add(clave + "|" + banda);
        hecho.add(clave + "#" + modo);
        hecho.add(clave + "|" + banda + "#" + modo);
    }

    // ------------------------------------------------------------------ elegir estación
    private void elegirEstacion(Fila fl) {
        String quien = emisor(fl.r.mensaje());
        if (quien.isEmpty()) { lblEstado.setText("  En ese mensaje no hay un indicativo al que llamar."); return; }
        if (quien.equals(miIndicativo())) { lblEstado.setText("  Ese mensaje es tuyo."); return; }
        accionUsuario();
        dxVfo = dosVfo ? fl.vfo : 0;
        // 2.64 (Javier, 29-dic-2026): la misma estación otra vez (en otra banda, o más tarde) es otro contacto. Si no se empezaba de cero, el segundo no se guardaba
        String dice = fl.r.mensaje();
        boolean misma = quien.equals(dxIndicativo), aqui = dondeVa().equals(dxDonde);
        if (!misma || (qsoGuardado || !aqui) && empiezaContacto(dice)) {
            boolean detras = misma && qsoGuardado && aqui && !mencionaMiIndicativo(dice);
            nuevoContacto();
            trasOtroIgual = detras;
        }
        dxDonde = dondeVa();
        if (dxVfo != 0 && (dxVfo == 'B') != enB) cambiarVfo(dxVfo == 'B');      // 2.58: a contestarle por donde suena
        dxIndicativo = quien;
        String g = gridDe(fl.r.mensaje());
        String[] dl = datosLog.get(quien);
        dxGrid = !g.isEmpty() ? g : (dl != null && dl[2].length() >= 4 ? dl[2] : DatosDigitales.gridCall3(quien));
        dxSnr = fl.r.snr();
        dxFrecuencia = (int) Math.round(fl.r.frecuencia());
        rxHz = dxFrecuencia;
        txtRx.setText(String.valueOf(rxHz));
        if (!chkMantener.isSelected()) { txHz = Math.max(100, Math.min(2950, dxFrecuencia)); txtTx.setText(String.valueOf(txHz)); }
        guardarFrecuencias();
        // se transmite en el turno contrario al suyo
        cbTurno.setSelectedIndex(esPrimerTurno(fl.inicio) ? 1 : 0);
        cIndicativo.setText(quien);
        String nombre = dl != null ? (dl[0] + (dl[1].isEmpty() ? "" : " · " + dl[1])).trim() : "";
        String pais = fl.pais == null ? "" : fl.pais;
        cNombre.setText((nombre.isEmpty() ? "" : nombre.toUpperCase() + " · ") + pais.toUpperCase() + " ");
        cNombre.setIcon(fl.iso == null ? null : bandera(fl.iso));
        double[] yo = LibroGuardiaUI.gridALatLon(misDatos()[4]), el = LibroGuardiaUI.gridALatLon(dxGrid);
        if (yo != null && el != null) {
            double[] dr = distanciaRumbo(yo, el);
            cLugar.setText(String.format(Locale.GERMANY, "%s · %,d km · rumbo %d°", dxGrid, Math.round(dr[0]), Math.round(dr[1])));
        } else cLugar.setText(dxGrid.isEmpty() ? "Locator desconocido" : dxGrid);
        cInforme.setText(String.format("Se le oye a %+d dB  ·  %d Hz", dxSnr, dxFrecuencia) + (dxVfo == 0 ? "" : "  ·  VFO " + dxVfo));
        completarDatosContacto(quien, fl.banda, pais, fl.iso);
        cEtiquetas.removeAll();
        if (fl.estado.contains("NUEVO")) cEtiquetas.add(etiqueta(fl.estado, ROSA));
        if (trabajadosBanda.contains(quien + "|" + fl.banda)) cEtiquetas.add(etiqueta("Ya trabajado en " + fl.banda, GRIS));
        else if (trabajados.contains(quien)) cEtiquetas.add(etiqueta("Trabajado en otra banda", GRIS));
        else cEtiquetas.add(etiqueta("Nuevo para tu LOG", CELESTE));
        cEtiquetas.revalidate();
        for (JLabel l : pasos) { l.setBackground(new Color(40, 52, 72)); l.setForeground(GRIS); }
        actualizarPasos(fl.r.mensaje());
        generarMensajes();
        // qué mensaje toca: si me está llamando, lo que corresponda; si no, Tx1 (llamarle)
        int paso = mencionaMiIndicativo(fl.r.mensaje()) ? pasoSiguiente(fl.r.mensaje()) : 0;
        if (paso >= 0) txSel[paso].setSelected(true);
        actualizarOpciones();
        actualizarPlan();
        cascada.repaint();
        lblEstado.setText("  Elegido " + quien + ". Pulsa «Responder» para llamarle (transmitirás en el " + cbTurno.getSelectedItem() + " turno).");
    }

    /**
     * Nombre, QTH y locator completo de la estación elegida, como en la ventana principal (datos propios, Bitácora 26,
     * QRZ.com / HamQTH). Se busca en segundo plano y se pinta si sigue siendo la misma estación.
     */
    private void completarDatosContacto(String quien, String banda, String pais, String iso) {
        final boolean cb = "CB".equalsIgnoreCase(banda);
        Thread t = new Thread(() -> {
            String[] d = app.datosCompletosIndicativo(quien, cb);
            SwingUtilities.invokeLater(() -> {
                if (!quien.equals(dxIndicativo)) return;   // ya se ha elegido otra
                String nombre = (d[0] + (d[1].isEmpty() ? "" : " · " + d[1])).trim();
                if (!nombre.isEmpty()) cNombre.setText(nombre.toUpperCase() + " · " + (pais == null ? "" : pais.toUpperCase()) + " ");
                String g = d[2].trim().toUpperCase();
                if (g.length() >= 4 && (dxGrid.isEmpty() || g.startsWith(dxGrid.toUpperCase()))) dxGrid = g;
                double[] yo = LibroGuardiaUI.gridALatLon(misDatos()[4]), el = LibroGuardiaUI.gridALatLon(dxGrid);
                if (yo != null && el != null) {
                    double[] dr = distanciaRumbo(yo, el);
                    cLugar.setText(String.format(Locale.GERMANY, "%s · %,d km · rumbo %d°", dxGrid, Math.round(dr[0]), Math.round(dr[1])));
                } else if (!dxGrid.isEmpty()) cLugar.setText(dxGrid);
                if (!d[0].isEmpty() || !d[1].isEmpty()) datosLog.put(quien, new String[]{d[0], d[1], dxGrid});
            });
        }, "DatosContactoDigital");
        t.setDaemon(true);
        t.start();
    }

    /** Marca en la cadena del contacto lo que se ha visto de esa estación. */
    private void actualizarPasos(String msg) {
        if (qsoGuardado) return;   // contacto ya en el LOG: la cadena se queda toda en verde
        int paso = -1;
        String[] w = msg.split(" ");
        String ult = w[w.length - 1];
        if (msg.startsWith("CQ ")) paso = 0;
        else if (mencionaMiIndicativo(msg)) {
            if (ult.equals("73")) paso = 5;
            else if (ult.equals("RR73") || ult.equals("RRR")) paso = 4;
            else if (ult.startsWith("R+") || ult.startsWith("R-")) paso = 3;
            else if (ult.startsWith("+") || ult.startsWith("-")) paso = 2;
            else paso = 1;
        }
        for (int i = 0; i <= paso && i < pasos.length; i++) {
            pasos[i].setBackground(i == paso ? AMBAR : new Color(20, 90, 40));
            pasos[i].setForeground(i == paso ? new Color(30, 30, 30) : new Color(190, 255, 190));
        }
    }

    static double[] distanciaRumbo(double[] a, double[] b) {
        double la1 = Math.toRadians(a[0]), lo1 = Math.toRadians(a[1]), la2 = Math.toRadians(b[0]), lo2 = Math.toRadians(b[1]);
        double d = 2 * Math.asin(Math.sqrt(Math.pow(Math.sin((la2 - la1) / 2), 2) + Math.cos(la1) * Math.cos(la2) * Math.pow(Math.sin((lo2 - lo1) / 2), 2)));
        double y = Math.sin(lo2 - lo1) * Math.cos(la2), x = Math.cos(la1) * Math.sin(la2) - Math.sin(la1) * Math.cos(la2) * Math.cos(lo2 - lo1);
        double rumbo = (Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
        return new double[]{d * 6371.0, rumbo};
    }

    /** Mensajes Tx1..Tx6 como los de WSJT-X (también los de los concursos). */
    private void generarMensajes() {
        String mio = miIndicativo(), grid = miGrid4();
        String dx = dxIndicativo.isEmpty() ? "" : dxIndicativo;
        String inf = dxSnr <= -99 ? "-10" : String.format("%+03d", Math.max(-30, Math.min(49, dxSnr)));
        String a = actividad();
        rstEnviado = dx.isEmpty() ? "" : inf;
        if (dx.isEmpty()) {
            for (int i = 0; i < 5; i++) txMsg[i].setText("");
        } else {
            String ex = null;   // intercambio del concurso
            if (concursoGrid(a)) ex = grid;
            else if (FIELD_DAY.equals(a))
                ex = LibroGuardiaUI.ConfigApp.get("DIGITALES_FD_CLASE", "1A").toUpperCase() + " " + LibroGuardiaUI.ConfigApp.get("DIGITALES_FD_SECCION", "DX").toUpperCase();
            else if (RTTY_RU.equals(a)) {
                String e = LibroGuardiaUI.ConfigApp.get("DIGITALES_RU_INTERCAMBIO", "").trim().toUpperCase();
                ex = rstRu(dxSnr <= -99 ? -10 : dxSnr) + " " + (e.isEmpty() ? String.format("%04d", Math.min(7999, serie())) : e);
            } else if (EU_VHF.equals(a))
                ex = rptEu(dxSnr <= -99 ? -10 : dxSnr) + String.format("%04d", Math.min(2047, serie())) + " " + miGrid6();
            if (EU_VHF.equals(a)) {
                txMsg[0].setText(primerMensaje(dx, mio, grid));
                txMsg[1].setText("<" + dx + "> <" + mio + "> " + ex);
                txMsg[2].setText("<" + dx + "> <" + mio + "> R " + ex);
                rstEnviado = ex;
            } else if (ex != null) {
                String con = Ft8Mensaje.pareja(dx, mio, true);
                txMsg[0].setText(con + " " + ex);
                txMsg[1].setText(con + " " + ex);
                txMsg[2].setText(con + " R " + ex);
                rstEnviado = ex;
            } else {
                String con = Ft8Mensaje.pareja(dx, mio, true);
                txMsg[0].setText(primerMensaje(dx, mio, grid));
                txMsg[1].setText(con + " " + inf);
                txMsg[2].setText(con + " R" + inf);
            }
            txMsg[3].setText(Ft8Mensaje.pareja(dx, mio, false) + " RR73");
            txMsg[4].setText(Ft8Mensaje.pareja(dx, mio, false) + " 73");
        }
        txMsg[5].setText(mensajeCq(palabraCq(a), mio, grid));
        txSel[dx.isEmpty() ? 5 : 0].setSelected(true);
    }

    /** 2.58: la primera llamada. Si el que no es normal es el mío, va en claro y sin locator: si no, no sabrían quién llama. */
    private static String primerMensaje(String dx, String mio, String grid) {
        boolean yo = Ft8Mensaje.esNormal(mio) && (Ft8Mensaje.esNormal(dx) || !mio.contains("/"));
        return yo ? Ft8Mensaje.pareja(dx, mio, true) + (grid.isEmpty() ? "" : " " + grid) : Ft8Mensaje.pareja(dx, mio, false);
    }

    /** 2.58: el CQ de un indicativo que no es normal solo lleva el indicativo: no cabe nada más. */
    private static String mensajeCq(String palabra, String mio, String grid) {
        return Ft8Mensaje.esNormal(mio) || mio.isEmpty() ? "CQ " + palabra + mio + (grid.isEmpty() ? "" : " " + grid) : "CQ " + mio;
    }

    /** Pone la estación elegida en el contacto de la ventana principal (no lo guarda). */
    private void rellenarContactoPrincipal() {
        if (dxIndicativo.isEmpty()) { lblEstado.setText("  Primero elige una estación con doble clic."); return; }
        app.txtIndicativo.setText(dxIndicativo);
        if (!dxGrid.isEmpty()) app.txtGrid.setText(dxGrid);
        String m = motor.modo().name();
        if (ControlEmisora.comboContiene(app.cbModo, m)) app.cbModo.setSelectedItem(m);
        String inf = String.format("%+03d", Math.max(-30, Math.min(49, dxSnr)));
        for (String campo : new String[]{"txtRstSent"}) {
            try {
                java.lang.reflect.Field fld = LibroGuardiaUI.class.getDeclaredField(campo);
                fld.setAccessible(true);
                ((JTextField) fld.get(app)).setText(inf);
            } catch (Exception ignored) { }
        }
        app.toFront();
        lblEstado.setText("  " + dxIndicativo + " pasado al contacto de la ventana principal (revísalo y guárdalo allí).");
    }

    // ------------------------------------------------------------------ transmitir
    /** Algo que ha hecho el operador (para el vigilante de 6 minutos). */
    private void accionUsuario() { ultimaAccion = System.currentTimeMillis(); }

    private boolean algunoConFoco() {
        for (JTextField t : txMsg) if (t != null && t.hasFocus()) return true;
        return false;
    }

    /** Los mensajes se escriben en mayúsculas (regla de Bitácora 26). */
    private static void mayusculas(JTextField t) {
        ((javax.swing.text.AbstractDocument) t.getDocument()).setDocumentFilter(new javax.swing.text.DocumentFilter() {
            @Override public void insertString(FilterBypass fb, int off, String txt, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException {
                replace(fb, off, 0, txt, a);
            }
            @Override public void replace(FilterBypass fb, int off, int len, String txt, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException {
                super.replace(fb, off, len, txt == null ? null : txt.toUpperCase(Locale.ROOT), a);
            }
        });
    }

    /** ¿El periodo que empieza en inicio (ms UTC) es del 1er turno (en FT8, los que empiezan en el segundo 00 y 30)? */
    private boolean esPrimerTurno(long inicio) { return Math.floorMod(inicio / motor.periodoMs(), 2) == 0; }

    private static String limpio(String w) { return w.replace("<", "").replace(">", ""); }

    /** ¿El mensaje va dirigido a mí (mi indicativo es la primera palabra)? */
    private boolean dirigidoAMi(String msg) {
        String mio = miIndicativo();
        String[] w = msg.split(" ");
        return mio.length() >= 3 && w.length >= 2 && limpio(w[0]).equals(mio);
    }

    /** 2.64: ¿con ese mensaje empieza un contacto? Un CQ, su locator o su informe, sí. Su R-informe, RR73 o 73 son del que ya se estaba haciendo. */
    private boolean empiezaContacto(String msg) {
        if (!mencionaMiIndicativo(msg)) return true;
        java.util.regex.Matcher m = COMPUESTO.matcher(msg);
        if (m.matches()) return m.group(2).equals(miIndicativo());      // del FOX: su informe, sí; su RR73, no
        String[] w = msg.split(" ");
        for (int i = 2; i < w.length; i++) if (w[i].matches("R|RRR|RR73|73|R[+-][0-9]{2}")) return false;
        return true;
    }

    /** 2.64: banda y modo en los que va el contacto con la estación elegida (con los dos VFO, los del suyo), y los que tenía al empezarlo. */
    private String dondeVa() {
        long hz = dosVfo && dxVfo != 0 ? hzDe(dxVfo) : 0;
        String b = hz > 0 ? app.bandaPorFrecuencia(hz) : null;
        return (b != null ? b : bandaActual()) + " " + motor.modo();
    }
    private String dxDonde = "";
    /** 2.64: se llama otra vez a la del contacto de antes, en la misma banda, y aún no ha contestado: si llega un RR73 o un 73 suyo, todavía es el final del de antes. */
    private boolean trasOtroIgual;

    /** Empieza un contacto nuevo: se olvida lo del anterior. */
    private void nuevoContacto() {
        trasOtroIgual = false;
        houndIntentosR = 0;
        houndHzLlamada = 0;
        qsoInicio = 0;
        rstRecibido = "";
        qsoGuardado = false;
        cqSeguidos = 0;
        falta73 = envie73 = false;
        finRepes = 0;
        finHasta = 0;
    }

    /*
     * 2.63 (Javier, 29-dic-2026): «siempre tenemos que acabar con el 73 y lo tiene que mandar automático». Como en el móvil: después de mi RR73
     * se manda mi 73. Y si el contacto ya ha terminado y la otra estación repite, es que no me ha oído: se le repite sola, sin pulsar ACTIVAR TX,
     * tres veces como mucho y solo si nadie ha tocado nada y la emisora sigue en la misma frecuencia. En los concursos (acaban en RR73) y en
     * FOX/HOUND, como siempre.
     */
    private static final int FIN_REPETIR = 3;
    private boolean falta73, envie73;
    private int finRepes;
    private long finHasta, finAccion, finDial;

    private boolean siempre73() {
        String a = actividad();
        return chkAuto.isSelected() && !concurso(a) && !FOX.equals(a) && !HOUND.equals(a);
    }

    /** El contacto terminó solo hace un momento y la otra estación repite: no me ha oído. true = se vuelve a transmitir para contestarle. */
    private boolean repetirElFinal() {
        if (System.currentTimeMillis() > finHasta || finRepes >= FIN_REPETIR || ultimaAccion != finAccion || frecuenciaEmisora() != finDial
                || motivoNoTransmitir() != null) return false;
        finRepes++;
        txActivo = true;
        btnTx.setSelected(true);
        prepararTransmision();
        return true;
    }

    /**
     * Qué mensaje toca enviar después de lo que me ha mandado la otra estación (como la secuencia de WSJT-X):
     * me llama (o con su locator) → Tx2 (informe); me da informe → Tx3 (R+informe); R+informe → Tx4 (RR73);
     * RR73 o RRR → Tx5 (73); 73 → -1 (terminado). Devuelve el índice 0..5.
     */
    private int pasoSiguiente(String msg) {
        String[] w = msg.split(" ");
        String a = actividad();
        if (concurso(a) && w.length >= 3) {
            List<String> resto = Arrays.asList(w).subList(2, w.length);
            String r0 = resto.get(0);
            if (r0.equals("RRR") || r0.equals("RR73")) return 4;
            if (r0.equals("73")) return -1;
            boolean conR = r0.equals("R");
            List<String> ex = conR ? resto.subList(1, resto.size()) : resto;
            String ult = ex.isEmpty() ? "" : ex.get(ex.size() - 1);
            // en EU VHF primero me llaman con el locator (4) y luego llega el intercambio (informe + serie + locator de 6)
            if (EU_VHF.equals(a) && !conR && ex.size() == 1 && ult.matches("[A-R]{2}[0-9]{2}")) {
                if (dxGrid.isEmpty()) dxGrid = ult;
                return 1;
            }
            rstRecibido = String.join(" ", ex);
            if ((concursoGrid(a) || EU_VHF.equals(a)) && ult.matches("[A-R]{2}[0-9]{2}([A-X]{2})?")) dxGrid = ult;
            return conR ? 3 : 2;
        }
        String c = w.length >= 3 ? w[w.length - 1] : "";
        if (c.matches("[+-][0-9]{2}")) { rstRecibido = c; return 2; }
        if (c.matches("R[+-][0-9]{2}")) { rstRecibido = c.substring(1); return 3; }
        if (c.equals("RRR") || c.equals("RR73")) return 4;
        if (c.equals("73")) return -1;
        return 1;
    }

    private String avisoSecuencia;

    /** Lo descodificado en un periodo: si la otra estación me contesta, se elige el siguiente mensaje. */
    private long secuenciaInicio = Long.MIN_VALUE;
    private final Set<String> secuenciaVistos = new HashSet<>();

    private void secuencia(long inicio, List<DescodificadorFt8.Resultado> r) {
        if (inicio != secuenciaInicio) { secuenciaInicio = inicio; secuenciaVistos.clear(); avisoSecuencia = null; }
        if (miIndicativo().length() < 3) return;
        if (FOX.equals(actividad())) { foxRecibido(inicio, r); return; }
        boolean hound = HOUND.equals(actividad());
        for (DescodificadorFt8.Resultado x : r) {
            String msg = x.mensaje();
            if (msg.startsWith("TU; ")) msg = msg.substring(4);   // RTTY Roundup: "TU; " da las gracias al anterior
            if (hound && houndMensaje(inicio, x, msg)) continue;
            if (!dirigidoAMi(msg)) continue;
            if (!secuenciaVistos.add(msg)) continue;   // ya visto en la pasada rápida
            String de = limpio(msg.split(" ")[1]);
            if (!pareceIndicativo(de)) continue;
            if (dxIndicativo.isEmpty()) {
                // llamando CQ: alguien contesta
                if (txActivo && txSel[5].isSelected() && chkPrimero.isSelected()) {
                    long antes = ultimaAccion;
                    String[] pais = LibroGuardiaUI.paisDeIndicativo(de, bandaActual());
                    elegirEstacion(new Fila(inicio, x, pais == null ? "" : pais[1], pais == null ? null : pais[0], "TE LLAMA", bandaActual(), dosVfo ? enB ? 'B' : 'A' : 0));
                    ultimaAccion = antes;   // no cuenta como si lo hubiera hecho el operador
                    qsoInicio = inicio;
                    avisoSecuencia = "contesto a " + de;
                    actualizarPlan();
                    return;
                }
                continue;
            }
            if (!de.equals(dxIndicativo)) continue;
            if (trasOtroIgual) {      // 2.64: lo primero que dice desde que se le llama otra vez. Si es el final del de antes, ese ya está en el LOG: no se guarda dos veces
                trasOtroIgual = false;
                if (!empiezaContacto(msg) && (qsoInicio == 0 || msg.endsWith(" RR73") || msg.endsWith(" RRR") || msg.endsWith(" 73"))) { qsoGuardado = true; pintarTodoVerde(); }
            }
            if (qsoInicio == 0) qsoInicio = inicio;
            if (!chkAuto.isSelected()) continue;
            int paso = pasoSiguiente(msg);
            cbTurno.setSelectedIndex(esPrimerTurno(inicio) ? 1 : 0);
            boolean con73 = siempre73();      // 2.63
            if (con73 && qsoGuardado && paso == 3 && txActivo && ++finRepes > FIN_REPETIR) paso = 4;      // sigue sin oírme: el 73 y se termina
            if (con73 && qsoGuardado && paso >= 3 && !txActivo && repetirElFinal()) avisoSecuencia = de + " no te ha oído: se le repite el " + (paso == 3 ? "RR73" : "73");
            if (paso >= 0) {
                txSel[paso].setSelected(true);
                if (paso == 4 && con73) falta73 = true;
                if (!txActivo) avisoSecuencia = de + " te ha contestado: pulsa ACTIVAR TX para enviarle Tx" + (paso + 1);
            } else if (con73 && txActivo && !envie73) {      // me manda su 73 antes de salir el mío
                if (!qsoGuardado) guardarContacto();
                txSel[4].setSelected(true);
                falta73 = true;
                pintar73();
                avisoSecuencia = "falta mandar tu 73 a " + de;
            } else {
                if (!qsoGuardado) guardarContacto();
                if (txActivo) desactivarTx("Contacto con " + de + " terminado.");
                avisoSecuencia = "contacto con " + de + " terminado";
            }
            actualizarPlan();
        }
    }

    // ------------------------------------------------------------------ HOUND (llamar a una expedición en modo Fox/Hound)
    /** "K1ABC RR73; W9XYZ <KH7Z> -12": RR73 para el primero e informe para el segundo, del FOX (resumido). */
    private static final java.util.regex.Pattern COMPUESTO =
            java.util.regex.Pattern.compile("^([A-Z0-9/]+) RR73; ([A-Z0-9/]+) <([A-Z0-9/.]+)> ([+-]\\d{2})$");
    private int houndHzLlamada = 0, houndFoxHz = 0, houndIntentosR = 0;

    /**
     * Como Hound: lo que el FOX me manda. Si me da el informe, se contesta R+informe en la frecuencia en la que me ha
     * llamado (y si hay que repetirlo, 300 Hz más arriba), como WSJT-X. Si me da RR73, el contacto se guarda y se
     * deja de transmitir (el Hound no manda 73). Devuelve true si el mensaje era para mí del FOX.
     */
    private boolean houndMensaje(long inicio, DescodificadorFt8.Resultado x, String msg) {
        if (dxIndicativo.isEmpty()) return false;
        String mio = miIndicativo(), rpt = null;
        boolean rr73 = false;
        java.util.regex.Matcher m = COMPUESTO.matcher(msg);
        if (m.matches()) {
            String fox = m.group(3);
            if (!fox.equals(dxIndicativo) && !fox.equals("...")) return false;
            if (m.group(1).equals(mio)) rr73 = true;
            else if (m.group(2).equals(mio)) rpt = m.group(4);
            else return false;
        } else {
            String[] w = msg.split(" ");
            if (w.length < 3 || !limpio(w[0]).equals(mio) || !limpio(w[1]).equals(dxIndicativo)) return false;
            String u = w[w.length - 1];
            if (u.equals("RR73") || u.equals("RRR") || u.equals("73")) rr73 = true;
            else if (u.matches("[+-][0-9]{2}")) rpt = u;
            else return false;
        }
        if (!secuenciaVistos.add(msg)) return true;   // ya visto en la pasada rápida
        if (qsoInicio == 0) qsoInicio = inicio;
        if (rr73) {
            if (!qsoGuardado) guardarContacto();
            if (houndHzLlamada > 0) ponerTxHz(houndHzLlamada);
            houndIntentosR = 0;
            if (txActivo) desactivarTx("Contacto con el FOX " + dxIndicativo + " terminado (te ha mandado RR73).");
            avisoSecuencia = "contacto con " + dxIndicativo + " terminado";
            for (int i = 0; i <= 4; i++) { pasos[i].setBackground(new Color(20, 90, 40)); pasos[i].setForeground(new Color(190, 255, 190)); }
            return true;
        }
        rstRecibido = rpt;
        houndFoxHz = (int) Math.round(x.frecuencia());
        if (houndHzLlamada <= 0) houndHzLlamada = txHz;
        if (houndIntentosR == 0) ponerTxHz(houndFoxHz);
        txSel[2].setSelected(true);
        cbTurno.setSelectedIndex(1);   // el FOX transmite en el 1er turno; los hounds, en el 2º
        actualizarPasos(dxIndicativo + " " + mio + " " + rpt);
        avisoSecuencia = "el FOX te ha dado " + rpt + ": le contestas R" + rpt;
        if (!txActivo) activarTx(true);   // como WSJT-X: el R+informe sale aunque se hubiera quitado ACTIVAR TX
        actualizarPlan();
        return true;
    }

    private void ponerTxHz(int hz) {
        txHz = Math.max(100, Math.min(2950, hz));
        txtTx.setText(String.valueOf(txHz));
        guardarFrecuencias();
    }

    // ------------------------------------------------------------------ FOX (ser la expedición)
    /** Un Hound que llama o con el que se está haciendo el contacto. */
    private static final class Perro {
        final String call;
        int snr, hz, envios;
        String grid = "", rstRecibido = "";
        boolean rr73, registrado;
        long inicio;
        Perro(String c) { call = c; }
    }

    private static final int FOX_HZ = 300, FOX_PASO = 60, FOX_REPETIR = 3;
    private final List<Perro> foxLlaman = new ArrayList<>(), foxCola = new ArrayList<>();
    private final Map<String, Integer> foxHechos = new HashMap<>();
    private List<Object[]> foxEnviado = new ArrayList<>();
    private String foxTextoPlan = "";
    private JDialog ventanaFox;
    private DefaultTableModel modeloLlaman, modeloCola;

    private int foxSenales() { if (actividadCache == null) leerAjustesRapidos(); return foxSenalesCache; }

    /** Informe en pasos de 2 dB (lo que cabe en el mensaje doble del FOX). */
    private static String informe2(int snr) {
        int v = Math.max(-30, Math.min(32, 2 * (int) Math.round(snr / 2.0)));
        return String.format("%+03d", v);
    }

    private static Perro buscarPerro(List<Perro> l, String c) {
        for (Perro p : l) if (p.call.equals(c)) return p;
        return null;
    }

    /** Como FOX: lo que han mandado los hounds en este periodo. */
    private void foxRecibido(long inicio, List<DescodificadorFt8.Resultado> r) {
        String mio = miIndicativo();
        for (DescodificadorFt8.Resultado x : r) {
            String[] w = x.mensaje().split(" ");
            if (w.length < 2 || !limpio(w[0]).equals(mio)) continue;
            String de = limpio(w[1]);
            if (!pareceIndicativo(de)) continue;
            String u = w.length >= 3 ? w[w.length - 1] : "";
            Perro enCola = buscarPerro(foxCola, de);
            if (u.matches("R[+-][0-9]{2}")) {   // me devuelve el informe: le toca RR73
                if (enCola != null) { enCola.rr73 = true; enCola.rstRecibido = u.substring(1); enCola.envios = 0; }
                else {
                    int n = foxHechos.getOrDefault(de, 0);
                    if (n > 0 && n < FOX_REPETIR) {   // no ha oído mi RR73: se le repite (ya está en el LOG)
                        Perro p = new Perro(de);
                        p.rr73 = true; p.registrado = true; p.snr = x.snr(); p.rstRecibido = u.substring(1);
                        foxCola.add(0, p);
                    }
                }
                continue;
            }
            if (x.frecuencia() < 1000) continue;   // los hounds tienen que llamar por encima de 1000 Hz
            if (enCola != null || foxHechos.containsKey(de)) continue;
            Perro p = buscarPerro(foxLlaman, de);
            if (p == null) { p = new Perro(de); foxLlaman.add(p); }
            p.snr = x.snr();
            p.hz = (int) Math.round(x.frecuencia());
            p.inicio = inicio;
            if (u.matches("[A-R]{2}[0-9]{2}")) p.grid = u;
        }
        foxLlaman.removeIf(p -> inicio - p.inicio > 120_000);   // los que llevan 2 minutos sin llamar
        if (LibroGuardiaUI.ConfigApp.getInt("DIGITALES_FOX_AUTO", 1) == 1) {
            while (foxCola.size() < 2 * foxSenales() && !foxLlaman.isEmpty()) {
                Perro mejor = Collections.max(foxLlaman, Comparator.comparingInt(q -> q.snr));
                foxLlaman.remove(mejor);
                foxCola.add(mejor);
            }
        }
        refrescarVentanaFox();
        if (txActivo) actualizarPlan();
    }

    /** Mensajes del FOX para el próximo turno: hasta N a la vez (informes, RR73 y, si sobra sitio, CQ). */
    private List<String> foxMensajes(List<Object[]> enviados) {
        String mio = miIndicativo(), grid = miGrid4();
        int n = foxSenales();
        List<String> msgs = new ArrayList<>();
        Set<Perro> usados = new HashSet<>();
        for (Perro p : new ArrayList<>(foxCola)) {
            if (msgs.size() >= n) break;
            if (usados.contains(p)) continue;
            usados.add(p);
            if (p.rr73) {
                Perro sig = null;
                for (Perro q : foxCola) if (!usados.contains(q) && !q.rr73) { sig = q; break; }
                String doble = sig == null ? null : p.call + " RR73; " + sig.call + " <" + mio + "> " + informe2(sig.snr);
                if (doble != null && codificador.aBits(doble) != null) {
                    usados.add(sig);
                    msgs.add(doble);
                    enviados.add(new Object[]{p, true});
                    enviados.add(new Object[]{sig, false});
                } else {
                    msgs.add(Ft8Mensaje.pareja(p.call, mio, false) + " RR73");
                    enviados.add(new Object[]{p, true});
                }
            } else {
                String m = Ft8Mensaje.pareja(p.call, mio, true) + " " + informe2(p.snr);
                if (codificador.aBits(m) == null) { foxCola.remove(p); continue; }
                msgs.add(m);
                enviados.add(new Object[]{p, false});
            }
        }
        if (msgs.size() < n) msgs.add(mensajeCq("", mio, grid));
        return msgs;
    }

    /** Prepara la transmisión del FOX (varias señales a la vez, desde 300 Hz y cada 60 Hz, siempre en el 1er turno). */
    private void actualizarPlanFox() {
        List<Object[]> env = new ArrayList<>();
        List<String> msgs = foxMensajes(env);
        String texto = String.join("  |  ", msgs);
        EmisorDigitales.Plan a = emisor.plan();
        if (a != null && texto.equals(foxTextoPlan) && a.texto().equals(texto)) return;
        List<int[]> tonos = new ArrayList<>();
        for (String m : msgs) {
            int[] t = GeneradorFtx.tonos(codificador, m, GeneradorFtx.Modo.FT8);
            if (t == null) { desactivarTx("El mensaje «" + m + "» no se puede enviar en FT8."); return; }
            tonos.add(t);
        }
        double[] otrosHz = new double[tonos.size() - 1];
        for (int i = 0; i < otrosHz.length; i++) otrosHz[i] = FOX_HZ + FOX_PASO * (i + 1);
        foxEnviado = env;
        foxTextoPlan = texto;
        emisor.ponerPlan(new EmisorDigitales.Plan(texto, tonos.get(0), FOX_HZ, GeneradorFtx.Modo.FT8, true,
                new ArrayList<>(tonos.subList(1, tonos.size())), otrosHz));
    }

    /** El FOX ha terminado de transmitir: se apunta a quién se le ha mandado qué (y se guardan los contactos con RR73). */
    private void foxTransmitido(long inicio) {
        for (Object[] e : foxEnviado) {
            Perro p = (Perro) e[0];
            if ((Boolean) e[1]) {
                if (!p.registrado) {
                    registrar(p.call, p.grid, informe2(p.snr), p.rstRecibido, inicio, null);
                    p.registrado = true;
                }
                foxHechos.merge(p.call, 1, Integer::sum);
                foxCola.remove(p);
            } else if (++p.envios >= FOX_REPETIR && !p.rr73) {
                foxCola.remove(p);   // no contesta
            }
        }
        foxEnviado = new ArrayList<>();
        foxTextoPlan = "";
        refrescarVentanaFox();
    }

    /** Ventana del FOX: los que llaman (izquierda) y con los que se está haciendo el contacto (derecha). */
    private void abrirVentanaFox() {
        if (ventanaFox == null) {
            ventanaFox = new JDialog(this, "FOX · hounds que llaman y cola", false);
            modeloLlaman = new DefaultTableModel(new Object[]{"Indicativo", "dB", "Hz", "Locator"}, 0) {
                @Override public boolean isCellEditable(int r, int c) { return false; }
            };
            modeloCola = new DefaultTableModel(new Object[]{"Indicativo", "dB", "Toca", "Enviado"}, 0) {
                @Override public boolean isCellEditable(int r, int c) { return false; }
            };
            JTable tl = new JTable(modeloLlaman), tc = new JTable(modeloCola);
            for (JTable t : new JTable[]{tl, tc}) { t.setFont(MONO); t.setRowHeight(20); t.getTableHeader().setReorderingAllowed(false); }
            tl.setToolTipText("Doble clic: pasar a la cola");
            tc.setToolTipText("Doble clic: quitar de la cola");
            tl.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    int r = tl.rowAtPoint(e.getPoint());
                    if (e.getClickCount() == 2 && r >= 0 && r < foxLlaman.size()) {
                        Perro p = foxLlaman.remove(r);
                        foxCola.add(p);
                        accionUsuario();
                        refrescarVentanaFox();
                        if (txActivo) actualizarPlan();
                    }
                }
            });
            tc.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    int r = tc.rowAtPoint(e.getPoint());
                    if (e.getClickCount() == 2 && r >= 0 && r < foxCola.size()) {
                        foxCola.remove(r);
                        accionUsuario();
                        refrescarVentanaFox();
                        if (txActivo) actualizarPlan();
                    }
                }
            });
            JCheckBox auto = new JCheckBox("Pasar solos a la cola los que llaman más fuerte", LibroGuardiaUI.ConfigApp.getInt("DIGITALES_FOX_AUTO", 1) == 1);
            auto.addActionListener(e -> LibroGuardiaUI.ConfigApp.putInt("DIGITALES_FOX_AUTO", auto.isSelected() ? 1 : 0));
            JPanel dos = new JPanel(new GridLayout(1, 2, 8, 0));
            JScrollPane s1 = new JScrollPane(tl), s2 = new JScrollPane(tc);
            s1.setBorder(BorderFactory.createTitledBorder("Llaman (por encima de 1000 Hz)"));
            s2.setBorder(BorderFactory.createTitledBorder("En contacto (cola)"));
            dos.add(s1); dos.add(s2);
            JPanel todo = new JPanel(new BorderLayout(0, 6));
            todo.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
            todo.add(dos);
            JPanel abajo = new JPanel(new BorderLayout());
            abajo.add(auto, BorderLayout.NORTH);
            abajo.add(new JLabel("<html>Pulsa ACTIVAR TX para empezar. Se transmiten hasta " + foxSenales() + " señales a la vez desde 300 Hz, "
                    + "siempre en el 1er turno; a cada uno se le manda el informe hasta 3 veces. El contacto se guarda al mandar RR73.</html>"));
            todo.add(abajo, BorderLayout.SOUTH);
            ventanaFox.setContentPane(todo);
            ventanaFox.setSize(640, 420);
            ventanaFox.setLocationRelativeTo(this);
        }
        refrescarVentanaFox();
        ventanaFox.setVisible(true);
    }

    private void refrescarVentanaFox() {
        if (modeloLlaman == null) return;
        modeloLlaman.setRowCount(0);
        for (Perro p : foxLlaman) modeloLlaman.addRow(new Object[]{p.call, p.snr, p.hz, p.grid});
        modeloCola.setRowCount(0);
        for (Perro p : foxCola) modeloCola.addRow(new Object[]{p.call, p.snr, p.rr73 ? "RR73" : "Informe " + informe2(p.snr), p.envios + " veces"});
    }

    private void llamarCq() {
        accionUsuario();
        if (FOX.equals(actividad())) { abrirVentanaFox(); activarTx(true); return; }
        if (!dxIndicativo.isEmpty()) {
            dxIndicativo = ""; dxGrid = ""; dxSnr = -99;
            cIndicativo.setText(" "); cNombre.setText(" "); cNombre.setIcon(null); cLugar.setText(" "); cInforme.setText(" ");
            cEtiquetas.removeAll(); cEtiquetas.revalidate();
            for (JLabel l : pasos) { l.setBackground(new Color(40, 52, 72)); l.setForeground(GRIS); }
            actualizarOpciones();
        }
        nuevoContacto();
        generarMensajes();
        txSel[5].setSelected(true);
        activarTx(true);
    }

    private void textoLibre() {
        accionUsuario();
        String t = JOptionPane.showInputDialog(this, "Mensaje libre (13 letras o números como mucho):", "Texto libre", JOptionPane.PLAIN_MESSAGE);
        if (t == null) return;
        t = t.trim().toUpperCase(Locale.ROOT).replaceAll(" +", " ");
        if (t.length() > 13) { lblEstado.setText("  El texto libre admite como mucho 13 caracteres."); return; }
        if (t.isEmpty()) return;
        txMsg[4].setText(t);
        txSel[4].setSelected(true);
        actualizarPlan();
        lblEstado.setText("  Texto libre puesto en Tx5. Pulsa ACTIVAR TX para enviarlo.");
    }

    /** Por qué no se puede transmitir ahora (null = se puede). */
    private String motivoNoTransmitir() {
        if ("CAT".equals(metodoPtt) && !LibroGuardiaUI.catConectado)
            return "Para transmitir con el PTT por CAT hay que conectar el CAT (botón «Conectar CAT» de la ventana principal).";
        if (("RTS".equals(metodoPtt) || "DTR".equals(metodoPtt)) && puertoPtt.isEmpty())
            return "Elige en AJUSTES el puerto COM del PTT (" + metodoPtt + ").";
        if (miIndicativo().length() < 3) return "Configura tu indicativo de operador antes de transmitir.";
        if (dosVfo && !(RigDirecto.actual instanceof RigDirecto rd && rd.listoEn(enB)))      // 2.58
            return "La emisora no está transmitiendo por el VFO " + (enB ? "B" : "A") + " (¿SPLIT encendido?): no se transmite.";
        long dial = frecuenciaEmisora();
        if (dial <= 0) return "No sé en qué frecuencia está la emisora (el display dice «" + app.txtFreqTx.getText() + "»): no se transmite.";
        String banda = app.bandaPorFrecuencia(dial);
        boolean cb = "CB".equals(banda);
        if (cb && prot(PROT_CB)) return "En CB no se transmite desde DIGITALES (protección: se puede quitar en AJUSTES).";
        long desde = dial + Math.max(0, txHz - 10), hasta = dial + txHz + 100;
        boolean dentro = false;
        for (long[] b : BANDAS_TX) if (desde >= b[0] && hasta <= b[1]) { dentro = true; break; }
        if (!dentro && !cb && prot(PROT_BANDA)) return "La frecuencia " + formatoMhz(dial) + " MHz está fuera de las bandas de radioaficionado: no se transmite.";
        if (FOX.equals(actividad()))
            for (String[] f : FREC_FT8) if (Math.abs(Long.parseLong(f[1]) - dial) < 2000)
                return "Como FOX no se transmite en la frecuencia normal de FT8 (" + formatoMhz(dial) + " MHz): usa otra frecuencia de la banda.";
        if (relojMediana != null && Math.abs(relojMediana) > 1.0 && prot(PROT_RELOJ))
            return String.format(Locale.GERMANY, "El reloj del ordenador va desfasado %+.1f s: ponlo en hora antes de transmitir.", relojMediana);
        return null;
    }

    private void activarTx(boolean si) {
        accionUsuario();
        if (!si) {
            txActivo = false;
            emisor.ponerPlan(null);   // la transmisión en curso termina; ya no se transmite más
            btnTx.setSelected(false);
            lblEstado.setText("  TX desactivado" + (emisor.transmitiendo() ? ": termina la transmisión en curso (PARAR la corta ya)." : "."));
            return;
        }
        if (dosVfo) {      // 2.58: primero, la emisora en el VFO del contacto; al confirmarlo ella, sigue
            if (cambioHasta == 0 && !dxIndicativo.isEmpty() && dxVfo != 0 && (dxVfo == 'B') != enB && selIndex() != 5) cambiarVfo(dxVfo == 'B');
            if (cambioHasta > 0) { seguirTx = true; btnTx.setSelected(false); lblEstado.setText("  Pasando al VFO " + (enB ? "B" : "A") + "…"); return; }
        }
        if (HOUND.equals(actividad()) && selIndex() == 0 && txHz < 1000) {
            ponerTxHz(1000 + new Random().nextInt(1500));   // el FOX no contesta a los que llaman por debajo de 1000 Hz
        }
        String motivo = motivoNoTransmitir();
        if (motivo != null) { btnTx.setSelected(false); txActivo = false; lblEstado.setText("  " + motivo); return; }
        if (!confirmar()) { btnTx.setSelected(false); txActivo = false; return; }
        if (FOX.equals(actividad())) foxTextoPlan = "";
        // 2.64: el anterior con esta estación ya está en el LOG (o se empezó en otra banda), y se le llama o se le contesta de nuevo sin volver a elegirla: es otro contacto
        else if (!txActivo && !dxIndicativo.isEmpty() && selIndex() < (HOUND.equals(actividad()) ? 2 : 3) && (qsoGuardado || !dondeVa().equals(dxDonde))) {
            String suyo = selIndex() == 2 ? rstRecibido : "";      // Tx3: su informe acaba de llegar
            boolean detras = selIndex() == 0 && qsoGuardado && dondeVa().equals(dxDonde);
            nuevoContacto();
            trasOtroIgual = detras;
            rstRecibido = suyo;
            dxDonde = dondeVa();
            for (JLabel l : pasos) { l.setBackground(new Color(40, 52, 72)); l.setForeground(GRIS); }
        }
        txActivo = true;
        cqSeguidos = 0;
        btnTx.setSelected(true);
        prepararTransmision();
        actualizarPlan();
        if (txActivo) lblEstado.setText(FOX.equals(actividad()) ? "  TX activo como FOX (1er turno, hasta " + foxSenales() + " señales a la vez) · PARAR para cortar"
                : "  TX activo: se transmitirá Tx" + (selIndex() + 1) + " en el " + cbTurno.getSelectedItem() + " turno · PARAR para cortar");
    }

    /** La primera vez de cada sesión se pide confirmación antes de transmitir. */
    private boolean confirmar() {
        if (AvisoPotencia.toca(app.cat, AvisoPotencia.DIGITALES)) {      // 2.57: FT-857 y 897: la potencia a la que está; vale también por la confirmación de la primera vez
            if (!AvisoPotencia.dejar(app.cat, this, AvisoPotencia.DIGITALES)) return false;
            confirmadoEnEstaSesion = true;
            return true;
        }
        if (confirmadoEnEstaSesion || !prot(PROT_CONFIRMAR)) return true;
        long dial = frecuenciaEmisora();
        int r = JOptionPane.showConfirmDialog(this,
                "Bitácora 26 va a poner la emisora en TRANSMISIÓN (PTT: " + textoPtt() + ")\n"
                        + "en " + formatoMhz(dial) + " MHz (" + motor.modo() + ", audio a " + txHz + " Hz).\n\n"
                        + "Comprueba antes la antena y la potencia.\n"
                        + "Para cortar en cualquier momento: botón PARAR o tecla Esc.\n\n¿Transmitir?",
                "Transmitir con DIGITALES", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        confirmadoEnEstaSesion = r == JOptionPane.YES_OPTION;
        return confirmadoEnEstaSesion;
    }

    /** Deja de transmitir YA (corta la transmisión en curso) y explica por qué. */
    private void desactivarTx(String motivo) {
        txActivo = false;
        seguirTx = false;
        finHasta = 0;      // 2.63: parado a propósito: ya no se le repite nada a nadie
        emisor.parar();
        btnTx.setSelected(false);
        if (motivo != null) lblEstado.setText("  " + motivo);
    }

    private void afinar(boolean si) {
        accionUsuario();
        if (!si) { emisor.parar(); lblEstado.setText("  Afinar terminado."); return; }
        if (emisor.transmitiendo()) { btnAfinar.setSelected(false); lblEstado.setText("  Se está transmitiendo: espera a que termine o pulsa PARAR."); return; }
        String motivo = motivoNoTransmitir();
        if (motivo != null) { btnAfinar.setSelected(false); lblEstado.setText("  " + motivo); return; }
        if (!confirmar()) { btnAfinar.setSelected(false); return; }
        btnAfinar.setSelected(true);      // 2.57: mientras se preguntaba se quedaba sin marcar, y para acabar había que pulsar PARAR
        txActivo = false;
        emisor.ponerPlan(null);
        prepararTransmision();
        emisor.afinar(txHz);
        lblEstado.setText("  AFINANDO: tono fijo a " + txHz + " Hz (máximo 30 s). Pulsa AFINAR otra vez, PARAR o Esc para terminar.");
    }

    private String textoPtt() {
        return switch (metodoPtt) {
            case "VOX" -> "VOX";
            case "RTS", "DTR" -> metodoPtt + " de " + puertoPtt;
            default -> "CAT";
        };
    }

    private int selIndex() {
        for (int i = 0; i < txSel.length; i++) if (txSel[i].isSelected()) return i;
        return 5;
    }

    /** Prepara lo que el emisor transmitirá en el próximo turno (o nada). */
    private void actualizarPlan() {
        if (emisor == null || btnTx == null) return;
        if (!txActivo || cambioHasta > 0) { emisor.ponerPlan(null); return; }
        String motivo = motivoNoTransmitir();
        if (motivo != null) { desactivarTx(motivo); return; }
        if (AvisoPotencia.toca(app.cat, AvisoPotencia.DIGITALES)) { desactivarTx("Has cambiado de banda o de potencia: pulsa ACTIVAR TX otra vez."); return; }      // 2.57
        if (FOX.equals(actividad())) { actualizarPlanFox(); return; }
        int i = selIndex();
        String texto = txMsg[i].getText().trim().toUpperCase(Locale.ROOT).replaceAll(" +", " ");
        if (texto.isEmpty()) { desactivarTx("El mensaje Tx" + (i + 1) + " está vacío: no se transmite."); return; }
        GeneradorFtx.Modo m = motor.modo();
        if (!texto.equals(cacheTexto) || m != cacheModo) {
            cacheTonos = GeneradorFtx.tonos(codificador, texto, m);
            cacheTexto = texto;
            cacheModo = m;
            cacheSale = null;
            // lo que de verdad saldría (un texto libre de más de 13 letras se recortaría)
            int[] bits = cacheTonos == null ? null : codificador.aBits(texto);
            if (bits != null) {
                String vuelta = codificador.aTexto(bits).mensaje();
                if (vuelta != null && !vuelta.contains("...") && !limpio(vuelta).trim().equals(limpio(texto))) cacheSale = vuelta.trim();
            }
        }
        if (cacheTonos == null) { desactivarTx("El mensaje «" + texto + "» no se puede enviar en " + m + "."); return; }
        if (cacheSale != null) { desactivarTx("El mensaje «" + texto + "» no se puede enviar entero: solo saldría «" + cacheSale + "». Acórtalo."); return; }
        if (HOUND.equals(actividad())) cbTurno.setSelectedIndex(1);   // los hounds transmiten en el 2º turno
        boolean primero = cbTurno.getSelectedIndex() == 0;
        EmisorDigitales.Plan a = emisor.plan();
        if (a == null || !a.texto().equals(texto) || a.hz() != txHz || a.modo() != m || a.primerTurno() != primero)
            emisor.ponerPlan(new EmisorDigitales.Plan(texto, cacheTonos, txHz, m, primero));
    }

    /** El emisor ha terminado una transmisión (o el afinado, con p == null). */
    private void transmitido(long inicio, EmisorDigitales.Plan p, boolean completo) {
        if (p == null) { btnAfinar.setSelected(false); return; }
        filasMiFrec.add(new Fila(inicio, new DescodificadorFt8.Resultado(0, 0, p.hz(), p.texto(), null, 0, 0), "", null, "TX", bandaActual(), (char) 0));
        while (filasMiFrec.size() > 40) filasMiFrec.remove(0);
        pintarMiFrec();
        if (!completo) { lblEstado.setText("  Transmisión cortada."); return; }
        String t = p.texto();
        Llamada contestada = llamadas.get(limpio(t.split(" ")[0]));
        if (contestada != null && contestada.estado == 0) { contestada.estado = 1; pintarMeLlaman(); }
        if (FOX.equals(actividad())) { if (t.equals(foxTextoPlan)) foxTransmitido(inicio); return; }
        if (HOUND.equals(actividad()) && !dxIndicativo.isEmpty() && t.equals(txMsg[2].getText().trim()) && houndFoxHz > 0) {
            houndIntentosR++;   // si hay que repetir el R+informe, se manda 300 Hz más arriba (como WSJT-X)
            ponerTxHz(houndFoxHz + 300);
        }
        if (t.startsWith("CQ ")) {
            cqSeguidos++;
            if (cqSeguidos >= MAX_CQ && txActivo && prot(PROT_CQ) && !FOX.equals(actividad())) {
                desactivarTx("Nadie ha contestado a " + MAX_CQ + " CQ seguidos: transmisión parada (protección).");
                Toolkit.getDefaultToolkit().beep();
                return;
            }
        } else cqSeguidos = 0;
        String mio = miIndicativo();
        boolean era73 = falta73 && t.equals(txMsg[4].getText().trim().toUpperCase(Locale.ROOT).replaceAll(" +", " "));      // 2.63: aunque en Tx5 haya un texto libre
        if (!dxIndicativo.isEmpty() && (era73 || limpio(t).startsWith(dxIndicativo + " " + mio + " "))) {
            if (qsoInicio == 0) qsoInicio = inicio;
            if (era73 || t.endsWith(" RR73") || t.endsWith(" RRR") || t.endsWith(" 73")) {
                if (!qsoGuardado) guardarContacto();
                if (!era73 && !t.endsWith(" 73") && txActivo && siempre73()) {      // 2.63: he mandado el RR73 (o RRR): ahora, el 73
                    txSel[4].setSelected(true);
                    falta73 = true;
                    pintar73();
                    lblEstado.setText("  Contacto con " + dxIndicativo + (chkGuardar.isSelected() ? " guardado en el LOG" : " hecho") + ": falta mandar tu 73.");
                    actualizarPlan();
                    return;
                }
                if (era73 && txActivo && txSel[3].isSelected() && siempre73()) return;      // mientras salía el 73 se ha visto que repite: no ha oído el RR73 y hay que mandárselo otra vez
                if (era73 || t.endsWith(" 73")) { falta73 = false; envie73 = true; pintarTodoVerde(); }
                if (!t.endsWith(" RRR") && txActivo) {
                    if (siempre73()) { finHasta = System.currentTimeMillis() + 5 * motor.periodoMs(); finAccion = ultimaAccion; finDial = frecuenciaEmisora(); }
                    txActivo = false;
                    emisor.ponerPlan(null);
                    btnTx.setSelected(false);
                    lblEstado.setText("  Contacto con " + dxIndicativo + " terminado" + (chkGuardar.isSelected() ? " y guardado en el LOG." : ": revísalo en la ventana principal."));
                }
            }
        }
    }

    private void pintarTodoVerde() { for (JLabel pl : pasos) { pl.setBackground(new Color(20, 90, 40)); pl.setForeground(new Color(190, 255, 190)); } }

    /** 2.63: el contacto ya está guardado, pero falta mandar mi 73: ese paso, en ámbar. */
    private void pintar73() { pasos[5].setBackground(AMBAR); pasos[5].setForeground(new Color(30, 30, 30)); }

    /** Guarda el contacto en curso en el LOG (o lo pasa al contacto de la ventana principal). */
    private void guardarContacto() {
        if (dxIndicativo.isEmpty()) return;
        qsoGuardado = true;
        // Contacto guardado: toda la cadena en verde (ya no hay ningún paso pendiente en ámbar)
        pintarTodoVerde();
        if (!chkGuardar.isSelected()) {
            rellenarContactoPrincipal();
            if (!rstRecibido.isEmpty()) {
                try {
                    java.lang.reflect.Field fld = LibroGuardiaUI.class.getDeclaredField("txtRstRcvd");
                    fld.setAccessible(true);
                    ((JTextField) fld.get(app)).setText(rstRecibido);
                } catch (Exception ignored) { }
            }
            return;
        }
        registrar(dxIndicativo, dxGrid, rstEnviado, rstRecibido, qsoInicio > 0 ? qsoInicio : System.currentTimeMillis(), datosLog.get(dxIndicativo));
        String a0 = actividad();
        if (EU_VHF.equals(a0) || (RTTY_RU.equals(a0) && LibroGuardiaUI.ConfigApp.get("DIGITALES_RU_INTERCAMBIO", "").isBlank())) {
            LibroGuardiaUI.ConfigApp.putInt("DIGITALES_SERIE", serie() + 1);   // el siguiente contacto lleva el número siguiente
        }
        pasos[6].setBackground(new Color(20, 90, 40));
        pasos[6].setForeground(new Color(190, 255, 190));
    }

    /** Guarda un contacto en el LOG (lo usan el contacto normal y el FOX, que guarda muchos seguidos). */
    private void registrar(String call, String grid, String rstS, String rstR, long cuando, String[] dl) {
        Llamada hecha = llamadas.get(call);
        if (hecha != null) { hecha.estado = 2; SwingUtilities.invokeLater(this::pintarMeLlaman); }
        long dial = dosVfo && dxVfo != 0 && call.equals(dxIndicativo) ? hzDe(dxVfo) : frecuenciaEmisora();      // 2.58
        Instant ins = Instant.ofEpochMilli(cuando);
        StringBuilder a = new StringBuilder();
        campoAdi(a, "CALL", call);
        campoAdi(a, "GRIDSQUARE", grid);
        if (motor.modo() == GeneradorFtx.Modo.FT4) { campoAdi(a, "MODE", "MFSK"); campoAdi(a, "SUBMODE", "FT4"); }
        else campoAdi(a, "MODE", "FT8");
        campoAdi(a, "RST_SENT", rstS);
        campoAdi(a, "RST_RCVD", rstR);
        campoAdi(a, "QSO_DATE", DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC).format(ins));
        campoAdi(a, "TIME_ON", DateTimeFormatter.ofPattern("HHmmss").withZone(ZoneOffset.UTC).format(ins));
        if (dial > 0) {
            campoAdi(a, "FREQ", String.format(Locale.US, "%.6f", (dial + txHz) / 1e6));
            String b = app.bandaPorFrecuencia(dial);
            if (b != null) campoAdi(a, "BAND", b);
        }
        if (dl != null) { campoAdi(a, "NAME", dl[0]); campoAdi(a, "QTH", dl[1]); }
        a.append("<EOR>");
        app.registrarQsoDigital(a.toString(), "DIGITALES");
        ultimaCargaLog = 0;   // que se vuelva a leer el LOG (ya trabajado, país, locator)
    }

    private static void campoAdi(StringBuilder a, String et, String v) {
        if (v == null || v.isBlank()) return;
        String x = v.trim();
        a.append('<').append(et).append(':').append(x.length()).append('>').append(x).append(' ');
    }

    // ------------------------------------------------------------------ cada 0,2 s
    private void cadaRato() {
        long ahora = System.currentTimeMillis();
        vigilarDos(ahora);
        lblHora.setText(DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(ahora)));
        long per = motor.periodoMs();
        if (enFt() || emisor.transmitiendo()) barra.ponerProgreso((ahora % per) / (double) per, per, motor.enMarcha(), emisor.transmitiendo());
        else barra.ponerProgreso(0, 0, false, false);
        long hz = frecuenciaEmisora();
        if (hz > 0) {
            String nueve = String.format("%9d", hz);
            lblFrecuencia.setText(nueve.substring(0, 3) + "." + nueve.substring(3, 6) + "." + nueve.substring(6, 9));
        } else lblFrecuencia.setText("   .   .   ");
        ponerBandaEnLista(hz);
        String banda = hz > 0 ? app.bandaPorFrecuencia(hz) : "";
        String act = actividad();
        lblBandaModo.setText((banda == null || banda.isEmpty() ? "" : banda + " · ") + (enCw || enRtty || enSstv ? modoDeAhora() : motor.modo() + (NINGUNO.equals(act) ? "" : " · " + act.replace('_', ' ')))
                + (dosVfo ? " · VFO " + (enB ? "B" : "A") : "") + (conRtl() ? " · RTL-SDR" : LibroGuardiaUI.catConectado ? " · CAT conectado" : " · sin CAT"));
        if (!miIndicativo().equals(motor.mensajes() == null ? "" : ultimoMio)) { ultimoMio = miIndicativo(); actualizarOpciones(); generarMensajes(); }
        // protecciones mientras se transmite
        if (emisor.transmitiendo() && "CAT".equals(metodoPtt) && !LibroGuardiaUI.catConectado) { btnAfinar.setSelected(false); desactivarTx("Se ha perdido el CAT: transmisión cortada."); }
        if (txActivo && ahora - ultimaAccion > VIGILANTE_MS && prot(PROT_VIGILANTE)) {
            desactivarTx("Transmisión parada: 6 minutos sin tocar nada (protección). Pulsa ACTIVAR TX para seguir.");
            Toolkit.getDefaultToolkit().beep();
        }
        if (txActivo) actualizarPlan();
        String t = emisor.transmitiendo() ? (emisor.afinando() ? "AFINANDO" : "TRANSMITIENDO") : txActivo ? "TX ACTIVO" : "ACTIVAR TX";
        if (!t.equals(btnTx.getText())) btnTx.setText(t);
        if (btnTx.isSelected() != txActivo) btnTx.setSelected(txActivo);
        if (!emisor.afinando() && btnAfinar.isSelected() && !emisor.transmitiendo()) btnAfinar.setSelected(false);
    }

    private String ultimoMio = "";

    // ------------------------------------------------------------------ ajustes
    /** 2.60: la ventana de ajustes ya no bloquea DIGITALES (se puede AFINAR con ella abierta): hay una como mucho. */
    private JDialog ajustes;
    private String ajustesDe = "";

    private void abrirAjustes() {
        if (ajustes != null && ajustes.isDisplayable()) { ajustes.setVisible(true); ajustes.toFront(); return; }
        JDialog d = new JDialog(this, "Ajustes de DIGITALES", false);
        ajustes = d;
        ajustesDe = AudioEmisora.nombre();
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        d.getRootPane().putClientProperty("b26.maximizar", true);
        JComboBox<String> entrada = new JComboBox<>();
        entrada.addItem("(la de por defecto de Windows)");
        for (String n : MotorDigitales.entradas()) entrada.addItem(n);
        String actual = AudioEmisora.entrada();
        if (!actual.isEmpty()) entrada.setSelectedItem(actual);
        JComboBox<String> salida = new JComboBox<>();
        salida.addItem("(la de por defecto de Windows)");
        for (String n : EmisorDigitales.salidas()) salida.addItem(n);
        String actualSal = AudioEmisora.salida();
        if (!actualSal.isEmpty()) salida.setSelectedItem(actualSal);
        salida.setToolTipText("Por dónde sale el audio hacia la emisora al transmitir");
        JComboBox<String> canEnt = ConfigAudio.comboCanal(canalEntrada()), canSal = ConfigAudio.comboCanal(canalSalida());
        canEnt.setToolTipText("Canal de la entrada: Mono, Izquierdo, Derecho o Automático (el que más suena)");
        canSal.setToolTipText("Canal de la salida: Mono, Izquierdo, Derecho o Automático (por los dos)");
        // 2.27: «Probar el audio»: escucha todas las entradas a la vez y hace una prueba de transmisión de 5 s
        JButton btnProbarAudio = boton("PROBAR EL AUDIO…");
        btnProbarAudio.setToolTipText("Escucha todas las entradas a la vez (la que se mueve es la de la emisora) y hace una prueba de transmisión de 5 s");
        btnProbarAudio.addActionListener(ev -> {
            String[] r = PruebaAudio.abrir(d, entrada.getSelectedIndex() <= 0 ? "" : (String) entrada.getSelectedItem(),
                    salida.getSelectedIndex() <= 0 ? "" : (String) salida.getSelectedItem());
            if (r == null) return;
            for (Object[] par : new Object[][]{{entrada, r[0]}, {salida, r[1]}}) {
                @SuppressWarnings("unchecked") JComboBox<String> c = (JComboBox<String>) par[0];
                String v = (String) par[1];
                if (v.isEmpty()) c.setSelectedIndex(0);
                else { boolean hay = false; for (int i = 0; i < c.getItemCount(); i++) if (v.equals(c.getItemAt(i))) hay = true; if (!hay) c.addItem(v); c.setSelectedItem(v); }
            }
            try { sNivel.setValue(Integer.parseInt(r[2])); } catch (Exception ignored) { }
        });
        JComponent cSonido = caja("SONIDO (la tarjeta de la emisora)", columna(
                btnProbarAudio,
                fila("Entrada (lo que se oye)", dosCombos(entrada, canEnt)),
                fila("Salida (lo que se transmite)", dosCombos(salida, canSal)),
                lbl("<html><span style='color:#8fa6c8'>Es el audio de la emisora en uso («" + AudioEmisora.nombre() + "»): el mismo que «Mi Estación → Audio».<br>"
                        + "Cada emisora guarda el suyo. Lo usan DIGITALES, CW, WSPR y la cascada de audio.<br>"
                        + "Elige la tarjeta de sonido que va a la emisora: la que lleve<br>"
                        + "la propia emisora o la del interfaz externo (la FT-891 no trae).<br>"
                        + "Entrada: que la barra de audio quede a media altura.<br>"
                        + "Salida: sube el «Nivel de salida» sin que se encienda el ALC.</span></html>", f(Font.PLAIN, 12), TEXTO)));
        long fAhora = frecuenciaEmisora();
        String[][] metodos = {{"CAT", "CAT (como el botón SEND)"}, {"VOX", "VOX"},
                {"RTS", "RTS de un puerto COM"}, {"DTR", "DTR de un puerto COM"}};
        JComboBox<String> cbPtt = new JComboBox<>();
        for (String[] m : metodos) cbPtt.addItem(m[1]);
        for (int i = 0; i < metodos.length; i++) if (metodos[i][0].equals(metodoPtt)) cbPtt.setSelectedIndex(i);
        cbPtt.setToolTipText("<html>CAT: por OmniRig, como el botón SEND.<br>VOX: no se manda nada; transmite al llegarle el audio.<br>"
                + "RTS / DTR: por una línea de un puerto COM (interfaces externos, o el 2º puerto COM de la FT-891).</html>");
        JComboBox<String> cbPuerto = new JComboBox<>();
        List<String> puertosCodigo = new ArrayList<>();
        if (!puertoPtt.isEmpty()) { cbPuerto.addItem(puertoPtt); puertosCodigo.add(puertoPtt); }
        cbPuerto.setToolTipText("El puerto COM por el que va el PTT (no el mismo que usa OmniRig para el CAT)");
        Runnable ajustarPuerto = () -> cbPuerto.setEnabled(cbPtt.getSelectedIndex() >= 2);
        cbPtt.addActionListener(e -> ajustarPuerto.run());
        ajustarPuerto.run();
        // la lista de puertos tarda un poco: se rellena sin esperar
        Thread lp = new Thread(() -> {
            List<String[]> ps = PttSerie.puertos();
            SwingUtilities.invokeLater(() -> {
                String elegido = puertosCodigo.isEmpty() ? null : puertosCodigo.get(cbPuerto.getSelectedIndex() < 0 ? 0 : cbPuerto.getSelectedIndex());
                cbPuerto.removeAllItems();
                puertosCodigo.clear();
                for (String[] x : ps) { cbPuerto.addItem(x[1]); puertosCodigo.add(x[0]); }
                if (elegido != null && !puertosCodigo.contains(elegido)) { cbPuerto.addItem(elegido + " (no está conectado)"); puertosCodigo.add(elegido); }
                if (elegido != null) cbPuerto.setSelectedIndex(puertosCodigo.indexOf(elegido));
                if (puertosCodigo.isEmpty()) cbPuerto.addItem("(no hay puertos COM)");
            });
        }, "PuertosCOM");
        lp.setDaemon(true);
        lp.start();
        String[][] modos = {{"NINGUNO", "Ninguno (no tocar el modo)"}, {"USB", "USB"}, {"DATOS", "Datos (DATA-U)"}};
        JComboBox<String> cbModoTx = new JComboBox<>();
        for (String[] m : modos) cbModoTx.addItem(m[1]);
        for (int i = 0; i < modos.length; i++) if (modos[i][0].equals(modoTx)) cbModoTx.setSelectedIndex(i);
        cbModoTx.setToolTipText("<html>En qué modo se pone la emisora (por el CAT) al elegir banda y al activar TX.<br>"
                + "Datos: el modo DATA de la emisora (en muchas, el audio entra por detrás).</html>");
        JLabel lPrueba = info(" ");
        JButton probar = boton("Probar PTT");
        probar.setToolTipText("Pone la emisora en transmisión 2 segundos (sin audio) para comprobar el PTT");
        probar.addActionListener(e -> {
            String met = metodos[cbPtt.getSelectedIndex()][0];
            int ip = cbPuerto.getSelectedIndex();
            String pu = ip >= 0 && ip < puertosCodigo.size() ? puertosCodigo.get(ip) : "";
            if ("VOX".equals(met)) { lPrueba.setText("Con VOX no hay nada que probar: transmite al llegarle el audio (usa AFINAR)."); return; }
            if ("CAT".equals(met) && !LibroGuardiaUI.catConectado) { lPrueba.setText("Conecta antes el CAT en la ventana principal."); return; }
            if (!"CAT".equals(met) && pu.isEmpty()) { lPrueba.setText("Elige el puerto COM."); return; }
            if (emisor.transmitiendo()) { lPrueba.setText("Se está transmitiendo: espera o pulsa PARAR."); return; }
            int r = JOptionPane.showConfirmDialog(d, "La emisora pasará a TRANSMISIÓN 2 segundos (sin audio).\n¿Seguir?",
                    "Probar PTT", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (r != JOptionPane.YES_OPTION) return;
            probar.setEnabled(false);
            lPrueba.setText("Probando: la emisora debería estar transmitiendo…");
            Thread t = new Thread(() -> {
                String res;
                try {
                    ponerPttCon(met, pu, true);
                    Thread.sleep(2000);
                    res = "Hecho. Si la emisora ha pasado a TX y ha vuelto, el PTT funciona.";
                } catch (Exception ex) {
                    res = "No ha funcionado: " + ex.getMessage();
                } finally {
                    try { ponerPttCon(met, pu, false); } catch (Exception ignored) { }
                }
                String fin = res;
                SwingUtilities.invokeLater(() -> { lPrueba.setText(fin); probar.setEnabled(true); });
            }, "ProbarPtt");
            t.setDaemon(true);
            t.start();
        });
        JPanel pp = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        pp.setOpaque(false);
        pp.setAlignmentX(0);
        pp.add(probar);
        JComponent cPtt = caja("EMISORA Y PTT", columna(
                fila("Pasar a transmisión", cbPtt),
                fila("Puerto (RTS / DTR)", cbPuerto),
                fila("Modo al transmitir", cbModoTx),
                pp, lPrueba,
                info(fAhora > 0 ? "Frecuencia de la emisora: " + formatoMhz(fAhora) + " MHz." : "Ahora no sé en qué frecuencia está la emisora."),
                nota("La frecuencia se lee por el CAT. La fuente del audio (delante o detrás) se elige en el menú de la emisora.")));
        // PROTECCIONES: cada una con su casilla (vienen todas puestas)
        String[][] protecciones = {{PROT_VIGILANTE, "Parar a los 6 minutos sin tocar nada"}, {PROT_CQ, "Parar si nadie contesta a 5 CQ seguidos"},
                {PROT_RELOJ, "No transmitir si el reloj va desfasado más de 1 s"}, {PROT_CB, "No transmitir en CB"},
                {PROT_BANDA, "No transmitir fuera de las bandas de radioaficionado"}, {PROT_ESC, "La tecla Esc corta al momento"},
                {PROT_CONFIRMAR, "Pedir confirmación la primera vez"}};
        List<JCheckBox> cProt = new ArrayList<>();
        JPanel pProt = new JPanel();
        pProt.setLayout(new BoxLayout(pProt, BoxLayout.Y_AXIS));
        pProt.setOpaque(false);
        for (String[] x : protecciones) { JCheckBox c = chk(x[1], x[0]); c.setAlignmentX(0); cProt.add(c); pProt.add(c); }
        pProt.add(nota("Vienen todas puestas. Si quitas alguna, la responsabilidad es tuya. El botón PARAR siempre corta al momento."));
        JComponent cProtecciones = caja("PROTECCIONES", pProt);
        // COLORES (como Ajustes → Colores de WSJT-X), donde antes estaba INTERNET
        Runnable releer = () -> SwingUtilities.invokeLater(() -> {
            ultimaCargaLog = 0;
            cargarLogSiHaceFalta();
            tablaActividad.repaint();
            pintarMiFrec();
        });
        ColoresDigitales.Apartado colores = new ColoresDigitales.Apartado(d, releer);
        JComponent cColores = caja("COLORES", colores.componente);
        // AVISOS de la columna de la derecha de la lista
        JCheckBox cPais = chk("País nuevo, o nuevo en esta banda, en rosa", "DIGITALES_AVISO_PAIS");
        JCheckBox cGrid = chk("Locator nuevo, o nuevo en esta banda, en rosa", "DIGITALES_AVISO_LOCATOR");
        JCheckBox cTrab = chk("Ya trabajado, en gris", "DIGITALES_AVISO_TRABAJADO");
        JCheckBox cSon = chk("Sonido cuando alguien me llama", "DIGITALES_SONIDO_LLAMADA");
        JComponent avisos = caja("AVISOS (columna de la derecha de la lista)", columna(cPais, cGrid, cTrab, cSon,
                lbl("<html><span style='color:#8fa6c8'>Sale de tu propio LOG: no hace falta otro programa.</span></html>", f(Font.PLAIN, 12), TEXTO)));
        // MODOS ESPECIALES: concursos y expediciones (Fox / Hound), como en WSJT-X
        JComboBox<String> cbAct = new JComboBox<>();
        for (String[] x : ACTIVIDADES) cbAct.addItem(x[1]);
        String actGuardada = LibroGuardiaUI.ConfigApp.get("DIGITALES_ACTIVIDAD", NINGUNO);
        for (int i = 0; i < ACTIVIDADES.length; i++) if (ACTIVIDADES[i][0].equals(actGuardada)) cbAct.setSelectedIndex(i);
        JTextField tClase = new JTextField(LibroGuardiaUI.ConfigApp.get("DIGITALES_FD_CLASE", "1A"), 5);
        JTextField tSeccion = new JTextField(LibroGuardiaUI.ConfigApp.get("DIGITALES_FD_SECCION", "DX"), 5);
        JTextField tRu = new JTextField(LibroGuardiaUI.ConfigApp.get("DIGITALES_RU_INTERCAMBIO", ""), 5);
        for (JTextField t : new JTextField[]{tClase, tSeccion, tRu}) mayusculas(t);
        tClase.setToolTipText("Field Day: número de transmisores y clase, por ejemplo 1A o 2B");
        tSeccion.setToolTipText("Field Day: sección ARRL/RAC; fuera de EE. UU. y Canadá, DX");
        tRu.setToolTipText("RTTY Roundup: estado o provincia (EE. UU. / Canadá). Déjalo vacío para mandar el número de serie (resto del mundo)");
        JSpinner sSerie = new JSpinner(new SpinnerNumberModel(serie(), 1, 7999, 1));
        sSerie.setToolTipText("Número de serie que llevará el próximo contacto (EU VHF y RTTY Roundup); sube solo al guardar cada contacto");
        JSpinner sSenales = new JSpinner(new SpinnerNumberModel(foxSenales(), 1, 5, 1));
        EstiloB26.numero(sSerie);      // 2.60: como en las demás ventanas
        EstiloB26.numero(sSenales);
        sSenales.setToolTipText("Como FOX: cuántas señales se transmiten a la vez (cada una con menos potencia)");
        JButton bFox = boton("Ventana FOX…");
        bFox.addActionListener(e -> abrirVentanaFox());
        JLabel nAct = nota(" ");
        Runnable explicar = () -> {
            String a = ACTIVIDADES[Math.max(0, cbAct.getSelectedIndex())][0];
            tClase.setEnabled(FIELD_DAY.equals(a)); tSeccion.setEnabled(FIELD_DAY.equals(a));
            tRu.setEnabled(RTTY_RU.equals(a)); sSerie.setEnabled(EU_VHF.equals(a) || RTTY_RU.equals(a));
            sSenales.setEnabled(FOX.equals(a)); bFox.setEnabled(FOX.equals(a));
            nAct.setText("<html><div style='width:250px'><span style='color:#8fa6c8'>" + switch (a) {
                case HOUND -> "Para llamar a una expedición que trabaja en modo Fox/Hound (solo FT8). Doble clic en el FOX y «Responder»: "
                        + "llamas por encima de 1000 Hz en el 2º turno; cuando te da el informe, le contestas en su frecuencia "
                        + "y al recibir RR73 se guarda el contacto. No uses las frecuencias normales de FT8. "
                        + "(El modo SuperFox no está incluido.)";
                case FOX -> "Para ser la expedición (solo FT8). Transmites en el 1er turno hasta 5 señales a la vez desde 300 Hz; "
                        + "los hounds llaman por encima de 1000 Hz. La ventana FOX muestra quién llama y la cola. "
                        + "No se puede usar en las frecuencias normales de FT8.";
                case NA_VHF, WW_DIGI, ARRL_DIGI -> "Concurso con intercambio de locator: «CQ " + palabraCq(a).trim() + "», tu locator y R + locator.";
                case EU_VHF -> "Concurso EU VHF: informe + número de serie + locator de 6 (ponlo completo en tu operador). "
                        + "Los indicativos van resumidos (<...>).";
                case FIELD_DAY -> "ARRL Field Day: «CQ FD»; el intercambio es la clase (1A, 2B...) y la sección (DX fuera de EE. UU. y Canadá).";
                case RTTY_RU -> "ARRL RTTY Roundup: «CQ RU»; se manda 5x9 y el estado, o el número de serie si estás fuera de EE. UU. y Canadá.";
                default -> "FT8 y FT4 normales.";
            } + "</span></div></html>");
        };
        cbAct.addActionListener(e -> explicar.run());
        explicar.run();
        // cada opción en su propia fila (etiqueta a la izquierda y la casilla a la derecha, que no se aprieten)
        JPanel me = new AlAncho();
        me.setOpaque(false);
        GridBagConstraints mg = new GridBagConstraints();
        mg.insets = new Insets(3, 2, 3, 2);
        mg.anchor = GridBagConstraints.WEST;
        Object[][] filasMe = {{"Actividad", cbAct}, {"Field Day: clase", tClase}, {"Field Day: sección", tSeccion},
                {"RTTY Roundup: estado", tRu}, {"Nº de serie", sSerie}, {"FOX: señales a la vez", sSenales}, {"", bFox}};
        for (Object[] x : filasMe) {
            JComponent c = (JComponent) x[1];
            Dimension pd = c.getPreferredSize();
            c.setMinimumSize(new Dimension(Math.max(70, c == cbAct ? 150 : pd.width), pd.height));
            mg.gridy++;
            mg.gridx = 0; mg.weightx = 0; mg.fill = GridBagConstraints.NONE;
            me.add(lbl((String) x[0], f(Font.PLAIN, 13), TEXTO), mg);
            mg.gridx = 1; mg.weightx = 1; mg.fill = c == bFox || c == sSenales || c == sSerie ? GridBagConstraints.NONE : GridBagConstraints.HORIZONTAL;
            me.add(c, mg);
        }
        mg.gridy++; mg.gridx = 0; mg.gridwidth = 2; mg.fill = GridBagConstraints.HORIZONTAL;
        me.add(nAct, mg);
        mg.gridy++; mg.weighty = 1;
        JPanel relleno = new JPanel();
        relleno.setOpaque(false);
        me.add(relleno, mg);
        JScrollPane scMe = new JScrollPane(me, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scMe.setBorder(null);
        scMe.setOpaque(false);
        scMe.getViewport().setOpaque(false);
        scMe.getVerticalScrollBar().setUnitIncrement(16);
        JComponent modosEsp = caja("MODOS ESPECIALES (concursos y expediciones)", scMe);
        JComponent cOpciones = panelOpciones == null ? null : caja("OPCIONES", panelOpciones);
        PanelAjustes raiz = new PanelAjustes(cSonido, cPtt, cProtecciones, cColores, avisos, modosEsp, cOpciones);
        JScrollPane rueda = new JScrollPane(raiz);
        rueda.setBorder(null);
        rueda.getViewport().setBackground(FONDO);
        rueda.getVerticalScrollBar().setUnitIncrement(20);
        rueda.setPreferredSize(new Dimension(640, 400));      // que la ventana no crezca sola hasta salirse de la pantalla
        rueda.addComponentListener(new ComponentAdapter() { @Override public void componentResized(ComponentEvent e) { raiz.colocar(rueda.getWidth()); } });
        // con el ratón encima de un cuadro que no tiene barra propia, la rueda mueve la ventana
        for (JScrollPane dentro : new JScrollPane[]{scMe, (JScrollPane) colores.componente})
            dentro.addMouseWheelListener(e -> { if (!dentro.getVerticalScrollBar().isVisible()) rueda.dispatchEvent(SwingUtilities.convertMouseEvent(dentro, e, rueda)); });
        JPanel todo = new JPanel(new BorderLayout());
        todo.setBackground(FONDO);
        todo.add(rueda);
        JPanel bot = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        bot.setOpaque(false);
        JButton cancelar = new JButton("Cancelar"), bAplicar = new JButton("Aplicar"), aceptar = new JButton("Aceptar");
        bAplicar.setToolTipText("Guarda los cambios y deja la ventana abierta");
        aceptar.setToolTipText("Guarda los cambios y cierra la ventana");
        JLabel lHecho = lbl(" ", f(Font.BOLD, 13), VERDE);
        lHecho.setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 0));
        javax.swing.Timer borraHecho = new javax.swing.Timer(4000, e -> lHecho.setText(" "));
        borraHecho.setRepeats(false);
        int[] serieAlAbrir = {serie()};
        cancelar.addActionListener(e -> d.dispose());
        Runnable guardar = () -> {
            String e1 = entrada.getSelectedIndex() <= 0 ? "" : (String) entrada.getSelectedItem();
            boolean cambio = !e1.equals(AudioEmisora.entrada());
            String s1 = salida.getSelectedIndex() <= 0 ? "" : (String) salida.getSelectedItem();
            emisor.ponerSalida(s1);
            String ce = ConfigAudio.codigoCanal(canEnt), cs = ConfigAudio.codigoCanal(canSal);
            if (!ce.equals(canalEntrada())) cambio = true;
            AudioEmisora.guardar(ControlEmisora.emisoraActiva(), e1, ce, s1, cs);   // 2.27: el audio de la emisora en uso
            audioEnUso = AudioEmisora.firma();
            emisor.ponerCanalSalida(cs);
            String met = metodos[cbPtt.getSelectedIndex()][0];
            int ip = cbPuerto.getSelectedIndex();
            String pu = ip >= 0 && ip < puertosCodigo.size() ? puertosCodigo.get(ip) : puertoPtt;
            if (!met.equals(metodoPtt) || !pu.equals(puertoPtt)) { if (txActivo || emisor.transmitiendo()) desactivarTx("Se ha cambiado el PTT: transmisión parada."); cerrarSerie(); }
            metodoPtt = met;
            puertoPtt = pu;
            modoTx = modos[cbModoTx.getSelectedIndex()][0];
            LibroGuardiaUI.ConfigApp.put("DIGITALES_PTT", metodoPtt);
            LibroGuardiaUI.ConfigApp.put("DIGITALES_PTT_PUERTO", puertoPtt);
            LibroGuardiaUI.ConfigApp.put("DIGITALES_MODO_TX", modoTx);
            LibroGuardiaUI.ConfigApp.putInt("DIGITALES_AVISO_PAIS", cPais.isSelected() ? 1 : 0);
            LibroGuardiaUI.ConfigApp.putInt("DIGITALES_AVISO_LOCATOR", cGrid.isSelected() ? 1 : 0);
            LibroGuardiaUI.ConfigApp.putInt("DIGITALES_AVISO_TRABAJADO", cTrab.isSelected() ? 1 : 0);
            LibroGuardiaUI.ConfigApp.putInt("DIGITALES_SONIDO_LLAMADA", cSon.isSelected() ? 1 : 0);
            for (int i = 0; i < protecciones.length; i++) LibroGuardiaUI.ConfigApp.putInt(protecciones[i][0], cProt.get(i).isSelected() ? 1 : 0);
            leerAjustesRapidos();
            // modos especiales
            String antes = actividad();
            LibroGuardiaUI.ConfigApp.put("DIGITALES_ACTIVIDAD", ACTIVIDADES[Math.max(0, cbAct.getSelectedIndex())][0]);
            LibroGuardiaUI.ConfigApp.put("DIGITALES_FD_CLASE", tClase.getText().trim().toUpperCase());
            LibroGuardiaUI.ConfigApp.put("DIGITALES_FD_SECCION", tSeccion.getText().trim().toUpperCase());
            LibroGuardiaUI.ConfigApp.put("DIGITALES_RU_INTERCAMBIO", tRu.getText().trim().toUpperCase());
            // el número de serie sube solo con cada contacto: solo se guarda si se ha cambiado aquí
            if ((Integer) sSerie.getValue() != serieAlAbrir[0]) LibroGuardiaUI.ConfigApp.putInt("DIGITALES_SERIE", (Integer) sSerie.getValue());
            serieAlAbrir[0] = (Integer) sSerie.getValue();
            LibroGuardiaUI.ConfigApp.putInt("DIGITALES_FOX_SENALES", (Integer) sSenales.getValue());
            leerAjustesRapidos();
            String ahora = actividad();
            if (!ahora.equals(antes) && (txActivo || emisor.transmitiendo())) desactivarTx("Se ha cambiado la actividad: transmisión parada.");
            if (!ahora.equals(antes)) { foxCola.clear(); foxLlaman.clear(); foxTextoPlan = ""; nuevoContacto(); }
            // colores
            colores.aplicar();
            generarMensajes();
            actualizarPie();
            releer.run();
            if (FOX.equals(ahora)) abrirVentanaFox();
            else if (ventanaFox != null) ventanaFox.setVisible(false);
            if (!actividadCache.equals(ahora))
                lblEstado.setText("  " + nombreActividad(actividadCache) + " solo funciona en FT8: en FT4 se trabaja normal.");
            if (cambio && btnEscuchar.isSelected()) escuchar(true);
        };
        aceptar.addActionListener(e -> { if (!ajustesAlDia()) return; d.dispose(); guardar.run(); });
        bAplicar.addActionListener(e -> { if (!ajustesAlDia()) return; guardar.run(); lHecho.setText("✓ Cambios aplicados"); borraHecho.restart(); });
        bot.add(cancelar);
        bot.add(bAplicar);
        bot.add(aceptar);
        JPanel pie = new JPanel(new BorderLayout());
        pie.setOpaque(false);
        pie.add(lHecho, BorderLayout.WEST);
        pie.add(bot, BorderLayout.CENTER);
        pie.add(new Esquina(d), BorderLayout.EAST);
        todo.add(pie, BorderLayout.SOUTH);
        d.setContentPane(todo);
        Rectangle pantalla = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        d.setMinimumSize(new Dimension(Math.min(600, pantalla.width), Math.min(380, pantalla.height)));
        d.setSize(Math.min(1380, pantalla.width - 20), Math.min(960, pantalla.height - 20));
        d.setLocationRelativeTo(this);
        // como se dejó la última vez, si sigue cabiendo en la pantalla
        String[] m = LibroGuardiaUI.ConfigApp.get("VENTANA_AJUSTES_DIG", "").split(",");
        try {
            Rectangle r = new Rectangle(Integer.parseInt(m[0]), Integer.parseInt(m[1]), Integer.parseInt(m[2]), Integer.parseInt(m[3]));
            boolean cabe = false;
            for (GraphicsDevice g : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
                if (g.getDefaultConfiguration().getBounds().contains(r)) cabe = true;
            if (cabe) d.setBounds(r);
        } catch (Exception ignored) { }
        Rectangle queda = d.getBounds();
        d.addWindowListener(new WindowAdapter() {
            // al ponerle la barra de arriba crecía 2 puntos cada vez que se abría
            @Override public void windowOpened(WindowEvent e) {
                SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> { if (Math.abs(d.getWidth() - queda.width) <= 8) d.setBounds(queda); }));
            }
            @Override public void windowClosed(WindowEvent e) {
                Rectangle r = d.getBounds();
                LibroGuardiaUI.ConfigApp.put("VENTANA_AJUSTES_DIG", r.x + "," + r.y + "," + r.width + "," + r.height);
                if (ajustes == d) ajustes = null;
            }
        });
        d.setVisible(true);
    }

    /** Si con la ventana abierta se ha cambiado de emisora, lo que enseña es de la otra: no se guarda, se cierra. */
    private boolean ajustesAlDia() {
        if (AudioEmisora.nombre().equals(ajustesDe)) return true;
        ajustes.dispose();
        lblEstado.setText("  Has cambiado de emisora: abre otra vez AJUSTES…");
        return false;
    }

    /** Los cuadros de los ajustes, en tres, dos o una columna según lo ancha que sea la ventana. Lo que no cabe, con la barra de al lado. */
    private static final class PanelAjustes extends JPanel implements Scrollable {
        private static final int TRES = 1270, DOS = 880, MINIMO = 520;
        private final JComponent sonido, ptt, protecciones, colores, avisos, especiales, opciones;
        private int columnas;

        PanelAjustes(JComponent sonido, JComponent ptt, JComponent protecciones, JComponent colores, JComponent avisos, JComponent especiales, JComponent opciones) {
            super(new GridBagLayout());
            this.sonido = sonido; this.ptt = ptt; this.protecciones = protecciones; this.colores = colores;
            this.avisos = avisos; this.especiales = especiales; this.opciones = opciones;
            setBackground(FONDO);
            setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
            colocar(TRES);
        }

        void colocar(int ancho) {
            int n = ancho >= TRES ? 3 : ancho >= DOS ? 2 : 1;
            if (n == columnas) return;
            columnas = n;
            removeAll();
            GridBagConstraints g = new GridBagConstraints();
            g.fill = GridBagConstraints.BOTH;
            g.insets = new Insets(4, 4, 4, 4);
            g.weightx = 1;
            g.gridx = 0; g.gridy = 0;
            if (n == 3) {
                add(sonido, g);
                g.gridx = 1; add(ptt, g);
                g.gridx = 2; add(protecciones, g);
                g.gridx = 0; g.gridy = 1; g.gridwidth = 2; g.weighty = 1;
                add(colores, g);
                JPanel derecha = new JPanel(new BorderLayout(0, 8));
                derecha.setOpaque(false);
                derecha.add(avisos, BorderLayout.NORTH);
                derecha.add(especiales);
                if (opciones != null) derecha.add(opciones, BorderLayout.SOUTH);
                g.gridx = 2; g.gridwidth = 1;
                add(derecha, g);
            } else {
                JComponent[][] cs = n == 2 ? new JComponent[][]{{sonido, ptt, opciones}, {protecciones, avisos, especiales}}
                        : new JComponent[][]{{sonido, ptt, opciones, protecciones, avisos, especiales}};
                JPanel lado = new JPanel(new GridLayout(1, n, 8, 0));
                lado.setOpaque(false);
                for (JComponent[] col : cs) {
                    JPanel c = new JPanel(new GridBagLayout());
                    c.setOpaque(false);
                    GridBagConstraints h = new GridBagConstraints();
                    h.fill = GridBagConstraints.BOTH; h.weightx = 1; h.gridx = 0;
                    int queda = 0;
                    for (JComponent x : col) if (x != null) queda++;
                    for (JComponent x : col) if (x != null) { h.insets = new Insets(0, 0, --queda > 0 ? 8 : 0, 0); h.weighty = queda == 0 ? 1 : 0; c.add(new Firme(x), h); }
                    lado.add(c);
                }
                add(new Firme(lado), g);
                g.gridy = 1; g.weighty = 1;
                add(new Firme(colores), g);
            }
            revalidate();
            repaint();
        }

        /** Con tres columnas, lo de COLORES y MODOS ESPECIALES lleva su propia barra: basta con que se vea lo demás. */
        private int altoTres() {
            Insets i = getInsets();
            int arriba = Math.max(sonido.getPreferredSize().height, Math.max(ptt.getPreferredSize().height, protecciones.getPreferredSize().height));
            return i.top + i.bottom + 16 + arriba + avisos.getPreferredSize().height + 16 + 190 + (opciones == null ? 0 : opciones.getPreferredSize().height);
        }
        @Override public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            return columnas == 3 ? new Dimension(d.width, altoTres()) : new Dimension(Math.min(d.width, MINIMO), d.height);
        }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int s) { return 20; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int s) { return Math.max(40, r.height - 40); }
        @Override public boolean getScrollableTracksViewportWidth() { return columnas > 1 || getParent() == null || getParent().getWidth() >= MINIMO; }
        @Override public boolean getScrollableTracksViewportHeight() { return getParent() != null && getParent().getHeight() >= getPreferredSize().height; }
    }

    /** Se puede estrechar, pero no aplastar: su alto es siempre el que necesita. */
    private static final class Firme extends JPanel {
        Firme(JComponent c) { super(new BorderLayout()); setOpaque(false); add(c); }
        @Override public Dimension getMinimumSize() { return new Dimension(40, getPreferredSize().height); }
    }

    /** Un panel que dentro de su barra siempre ocupa el ancho que hay. */
    private static final class AlAncho extends JPanel implements Scrollable {
        AlAncho() { super(new GridBagLayout()); }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int s) { return 16; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int s) { return Math.max(16, r.height - 16); }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    /** La esquina de abajo a la derecha, para estirar la ventana: el borde es muy fino y cuesta cogerlo. */
    private static final class Esquina extends JComponent {
        Esquina(Window w) {
            setPreferredSize(new Dimension(24, 24));
            setCursor(Cursor.getPredefinedCursor(Cursor.SE_RESIZE_CURSOR));
            setToolTipText("Arrastra para cambiar el tamaño");
            MouseAdapter m = new MouseAdapter() {
                private Point p; private Dimension t;
                @Override public void mousePressed(MouseEvent e) { p = e.getLocationOnScreen(); t = w.getSize(); }
                @Override public void mouseDragged(MouseEvent e) {
                    if (p == null) return;
                    Point q = e.getLocationOnScreen();
                    Dimension min = w.getMinimumSize();
                    w.setSize(Math.max(min.width, t.width + q.x - p.x), Math.max(min.height, t.height + q.y - p.y));
                    w.validate();
                }
                @Override public void mouseReleased(MouseEvent e) { p = null; }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
        }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(new Color(143, 166, 200));
            g.setStroke(new BasicStroke(1.6f));
            int x = getWidth() - 7, y = getHeight() - 7;
            for (int k = 4; k <= 12; k += 4) g.drawLine(x - k, y, x, y - k);
            g.dispose();
        }
    }

    /** Una línea informativa (no se puede tocar porque no hay nada que elegir). */
    private static JLabel info(String t) {
        JLabel l = lbl(t, f(Font.PLAIN, 13), TEXTO);
        l.setAlignmentX(0);
        return l;
    }

    private static JLabel nota(String t) {
        JLabel l = lbl("<html><div style='width:250px'><span style='color:#8fa6c8'>" + t + "</span></div></html>", f(Font.PLAIN, 12), TEXTO);
        l.setAlignmentX(0);
        return l;
    }

    private static JCheckBox chk(String t, String clave) {
        JCheckBox c = new JCheckBox(t, LibroGuardiaUI.ConfigApp.getInt(clave, 1) == 1);
        c.setOpaque(false);
        c.setFont(f(Font.PLAIN, 13));
        return c;
    }

    private static JComponent fila(String et, JComponent c) {
        JPanel p = new JPanel(new BorderLayout(8, 0));
        p.setOpaque(false);
        JLabel l = lbl(et, f(Font.PLAIN, 13), TEXTO);
        l.setPreferredSize(new Dimension(170, 24));
        p.add(l, BorderLayout.WEST);
        p.add(c);
        p.setBorder(BorderFactory.createEmptyBorder(3, 0, 3, 0));
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        return p;
    }

    /** Tarjeta de sonido y, a su derecha, el canal (como en «Configurar audio»). */
    private static JComponent dosCombos(JComponent tarjeta, JComponent canal) {
        JPanel p = new JPanel(new BorderLayout(6, 0));
        p.setOpaque(false);
        p.add(tarjeta);
        canal.setPreferredSize(new Dimension(110, tarjeta.getPreferredSize().height));
        p.add(canal, BorderLayout.EAST);
        return p;
    }

    private static JComponent columna(JComponent... cs) {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setOpaque(false);
        for (JComponent c : cs) { c.setAlignmentX(0); p.add(c); }
        p.add(Box.createVerticalGlue());
        return p;
    }

    // ------------------------------------------------------------------ cascada
    /** Cascada de 0 a 3000 Hz: la línea más nueva arriba. Clic = recibir aquí; botón derecho = transmitir aquí. */
    class Cascada extends JPanel {
        record Etiqueta(double hz, String texto) { }
        private BufferedImage img;
        private List<Etiqueta> etiquetas = new ArrayList<>();
        private float suelo = Float.NaN;
        private static final int ESCALA = 18;
        private static final double FMAX = 3000;
        private final char vfo;      // 2.58
        private boolean enUso() { return !dosVfo || (vfo == 'B') == enB; }

        Cascada(char vfo) {
            this.vfo = vfo;
            setBackground(new Color(8, 14, 26));
            setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    int hz = (int) Math.round(e.getX() * FMAX / Math.max(1, getWidth()));
                    hz = Math.max(100, Math.min(2950, hz));
                    if (!enUso() && !pasarAlVfo(vfo == 'B')) return;      // 2.58: pinchar en la cascada del otro VFO pasa a él
                    if (SwingUtilities.isRightMouseButton(e) || e.isShiftDown()) { txHz = hz; txtTx.setText(String.valueOf(hz)); }
                    else { rxHz = hz; txtRx.setText(String.valueOf(hz)); }
                    guardarFrecuencias();
                }
            });
        }

        void ponerEtiquetas(List<Etiqueta> l) { etiquetas = l; repaint(); }

        /** Se llama desde el hilo de captura. */
        void anadirLinea(float[] db, double hzCasilla) {
            int w = getWidth(), h = getHeight() - ESCALA;
            if (w <= 0 || h <= 0) return;
            // nivel de ruido: mediana suavizada
            float[] copia = db.clone();
            Arrays.sort(copia);
            float med = copia[copia.length / 2];
            suelo = Float.isNaN(suelo) ? med : suelo * 0.95f + med * 0.05f;
            int[] fila = new int[w];
            for (int x = 0; x < w; x++) {
                double hz = x * FMAX / w;
                int i = (int) (hz / hzCasilla);
                float v = i < db.length ? db[i] : suelo;
                if (i + 1 < db.length) v = Math.max(v, db[i + 1]);
                fila[x] = color((v - suelo - 2f) / 28f);
            }
            SwingUtilities.invokeLater(() -> {
                if (img == null || img.getWidth() != w || img.getHeight() != h) {
                    BufferedImage n = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                    Graphics2D g = n.createGraphics();
                    g.setColor(new Color(4, 10, 60));
                    g.fillRect(0, 0, w, h);
                    if (img != null) g.drawImage(img, 0, 0, w, h, null);
                    g.dispose();
                    img = n;
                }
                // bajar todo una línea y poner la nueva arriba
                Graphics2D g = img.createGraphics();
                g.copyArea(0, 0, w, h - 1, 0, 1);
                g.dispose();
                img.setRGB(0, 0, w, 1, fila, 0, w);
                repaint();
            });
        }

        private int color(float v) {
            v = Math.max(0, Math.min(1, v));
            float[][] p = {{0f, 4, 10, 60}, {0.2f, 15, 50, 175}, {0.4f, 40, 140, 235}, {0.6f, 245, 225, 70}, {0.8f, 255, 250, 185}, {1f, 255, 255, 255}};
            for (int k = 0; k < p.length - 1; k++) if (v <= p[k + 1][0]) {
                float t = (v - p[k][0]) / (p[k + 1][0] - p[k][0]);
                return ((int) (p[k][1] + t * (p[k + 1][1] - p[k][1])) << 16) | ((int) (p[k][2] + t * (p[k + 1][2] - p[k][2])) << 8) | (int) (p[k][3] + t * (p[k + 1][3] - p[k][3]));
            }
            return 0xFFFFFF;
        }

        @Override protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            g.setColor(new Color(22, 32, 48));
            g.fillRect(0, 0, w, ESCALA);
            g.setFont(f(Font.PLAIN, 11));
            for (int hz = 0; hz <= 3000; hz += 100) {
                int x = (int) (hz / FMAX * w);
                g.setColor(new Color(143, 166, 200));
                g.drawLine(x, ESCALA - (hz % 500 == 0 ? 7 : 3), x, ESCALA);
                if (hz % 500 == 0 && hz > 0 && hz < 3000) { g.setColor(new Color(200, 215, 235)); g.drawString(hz + " Hz", x + 3, 11); }
            }
            if (img != null) g.drawImage(img, 0, ESCALA, null);
            else {
                g.setColor(new Color(4, 10, 60));
                g.fillRect(0, ESCALA, w, h - ESCALA);
                g.setColor(TEXTO);
                g.drawString("Esperando audio de la emisora…", 20, ESCALA + 30);
            }
            double ancho = motor.modo() == GeneradorFtx.Modo.FT8 ? 50 : 83;   // ancho de la señal en Hz
            int an = Math.max(3, (int) (ancho / FMAX * w));
            int xr = (int) (rxHz / FMAX * w), xt = (int) (txHz / FMAX * w);
            if (enUso()) {
                g.setColor(VERDE);
                g.fillRect(xr, 13, an, 3);
                g.setColor(new Color(80, 230, 80, 140));
                g.drawRect(xr, ESCALA, an, h - ESCALA - 1);
                g.setColor(ROJO);
                g.fillRect(xt, 13, an, 3);
                g.setColor(new Color(235, 60, 60, 150));
                g.drawRect(xt, ESCALA, an, h - ESCALA - 1);
            }
            g.setFont(f(Font.BOLD, 11));
            int ultimoX = -1000;
            for (Etiqueta e : etiquetas) {
                int x = (int) (e.hz / FMAX * w);
                int tw = g.getFontMetrics().stringWidth(e.texto);
                int y = ESCALA + 4 + (x - ultimoX < tw + 10 ? 17 : 0);
                g.setColor(new Color(0, 0, 0, 170));
                g.fillRoundRect(x - 2, y, tw + 8, 15, 6, 6);
                g.setColor(AMBAR);
                g.drawString(e.texto, x + 2, y + 11);
                if (y == ESCALA + 4) ultimoX = x;
            }
        }
    }

    // ------------------------------------------------------------------ barra del periodo y medidor
    static class BarraPeriodo extends JComponent {
        private double prog;
        private long per;
        private boolean escuchando, transmitiendo;

        void ponerProgreso(double p, long per, boolean escuchando, boolean transmitiendo) {
            this.prog = p; this.per = per; this.escuchando = escuchando; this.transmitiendo = transmitiendo; repaint();
        }

        @Override protected void paintComponent(Graphics g0) {
            if (per <= 0) return;      // 2.71: en SSTV, CW y RTTY no hay periodos
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            g.setColor(CAMPO);
            g.fillRoundRect(0, 0, w, h, 8, 8);
            g.setColor(transmitiendo ? new Color(205, 40, 40) : escuchando ? new Color(40, 160, 70) : new Color(80, 90, 110));
            g.fillRoundRect(0, 0, (int) (w * prog), h, 8, 8);
            g.setColor(Color.WHITE);
            g.setFont(f(Font.BOLD, 11));
            String t = (transmitiendo ? "TRANSMITIENDO " : escuchando ? "RECIBIENDO " : "PARADO ") + String.format(Locale.GERMANY, "%.1f", prog * per / 1000.0) + " de " + (per / 1000.0 == 15 ? "15" : "7,5") + " s";
            g.drawString(t, 8, h - 5);
        }
    }

    static class Medidor extends JComponent {
        private double nivel;
        final JLabel etiqueta = new JLabel("<html><center>Audio<br>—</center></html>");

        Medidor() { etiqueta.setFont(f(Font.BOLD, 10)); etiqueta.setForeground(TEXTO); }

        void ponerNivel(double db) {
            nivel = db;
            SwingUtilities.invokeLater(() -> {
                etiqueta.setText("<html><center>Audio<br>" + (db <= 0 ? "—" : Math.round(db) + " dB") + "</center></html>");
                repaint();
            });
        }

        @Override protected void paintComponent(Graphics g) {
            int h = getHeight(), lleno = (int) (h * Math.max(0, Math.min(1, nivel / 90.0)));
            g.setColor(CAMPO);
            g.fillRect(0, 0, getWidth(), h);
            g.setColor(nivel > 80 ? ROJO : nivel < 15 ? new Color(200, 160, 40) : new Color(60, 200, 90));
            g.fillRect(0, h - lleno, getWidth(), lleno);
        }
    }
}
