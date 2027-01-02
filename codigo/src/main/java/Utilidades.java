import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Menú «Utilidades» (versión 2.00, idea de Javier, 8-dic-2026): tabla de canales de CB, bandas de radioaficionado,
 * código Q y RST, alfabeto fonético, calculadora de dipolo, hora en el mundo y convertidor de unidades.
 * Cada ventana se abre una vez y no bloquea el programa.
 */
final class Utilidades {
    private Utilidades() { }

    private static final Map<String, JDialog> abiertas = new HashMap<>();

    static final String RADIO = "Radio FM y Onda Corta", AEREA = "Banda Aérea";      // 2.79

    static JMenu crearMenu(LibroGuardiaUI app) {
        JMenu m = new JMenu("Utilidades");
        Object[][] items = {
                {"Mapa de mis contactos", "Todos tus contactos en el mapa (también con el botón derecho en el mapa pequeño)"},   // 2.42: antes en Archivo
                null,
                {"Canales de CB", "Los 40 canales y las columnas A a F; con un clic se pone la frecuencia"},
                {"Bandas de radioaficionado", "Las bandas de España con sus límites; con un clic el programa se pone en ella"},
                {"Repetir la llamada CQ", "La emisora llama con tu voz grabada, escucha unos segundos y vuelve a llamar. Vale con cualquier emisora que tenga sonido con el ordenador"},   // 2.58
                {"Propagación", "Qué bandas están abiertas ahora: señales en directo de PSK Reporter, clúster y previsión"},
                {"Satélites", "Qué satélites de radioaficionado van a pasar, hacia dónde apuntar la antena y en qué frecuencias. Con una emisora de 2 m y 70 cm, también los sigue"},   // 2.67
                {RADIO, "Las emisoras de radio: la FM, la onda corta y media de otros países y las de internet"},   // 2.75
                {AEREA, "La cascada de la banda aérea, para oír a las torres y a los pilotos, y el mapa con los aviones que tienes cerca"},   // 2.75
                null,
                {"Código Q y RST", "Todo el código Q, cómo se usa, y cómo dar el RST"},
                {"Alfabeto fonético", "Para deletrear indicativos"},
                null,
                {"Calculadora de dipolo", "La medida de un dipolo o una vertical para una frecuencia"},
                {"Hora en el mundo", "La hora UTC, la tuya y la de otros sitios"},
                {"Convertidor de unidades", "Vatios ↔ dBm, frecuencia ↔ longitud de onda, ROE ↔ pérdida de retorno"},
                null,
                {"Aprender CW", "Escuchar letras (método Koch), copiar, practicar con tu manipulador y simulador de QSO"}};   // 2.42: antes en Ayuda
        for (Object[] it : items) {
            if (it == null) { m.addSeparator(); continue; }
            if (it[0] == AEREA && !LibroGuardiaUI.PANTALLA_PEQUENA) continue;      // 2.79: tiene su botón; en las pantallas pequeñas no cabe
            JMenuItem mi = new JMenuItem((String) it[0] + "…");
            mi.setToolTipText((String) it[1]);
            String nombre = (String) it[0];
            if (nombre.equals("Mapa de mis contactos")) mi.addActionListener(e -> MapaContactos.abrir(app));   // 2.42: su propia ventana
            else if (nombre.equals("Repetir la llamada CQ")) mi.addActionListener(e -> app.cat.abrirRepetirCq());
            else if (nombre.equals("Satélites")) mi.addActionListener(e -> VentanaSatelites.abrir(app));
            else if (nombre.equals(RADIO)) mi.addActionListener(e -> VentanaRadio.abrir(app));
            else if (nombre.equals(AEREA)) mi.addActionListener(e -> VentanaAviones.abrir(app));
            else if (nombre.equals("Aprender CW")) mi.addActionListener(e -> AprenderCw.abrir(app));
            else mi.addActionListener(e -> abrir(app, nombre));
            m.add(mi);
        }
        return m;
    }

    static void abrir(LibroGuardiaUI app, String nombre) {
        JDialog d = abiertas.get(nombre);
        if (d != null && d.isDisplayable()) { d.setVisible(true); d.toFront(); return; }
        JComponent c = switch (nombre) {
            case "Canales de CB" -> canalesCB(app);
            case "Bandas de radioaficionado" -> bandas(app);
            case "Propagación" -> Propagacion.crear(app);
            case "Código Q y RST" -> codigoQ(app);
            case "Alfabeto fonético" -> alfabeto(app);
            case "Calculadora de dipolo" -> dipolo(app);
            case "Hora en el mundo" -> horaMundo();
            default -> convertidor();
        };
        d = new JDialog(app, nombre, false);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        c.setBorder(BorderFactory.createEmptyBorder(10, 14, 4, 14));
        final JDialog ventana = d;
        JButton cerrar = new JButton("Cerrar");   // 2.45: como en todas las ventanas
        cerrar.addActionListener(e -> ventana.dispose());
        JPanel abajo = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 5));
        abajo.setBorder(BorderFactory.createEmptyBorder(0, 9, 7, 9));
        abajo.add(cerrar);
        JPanel todo = new JPanel(new BorderLayout());
        todo.add(c, BorderLayout.CENTER);
        todo.add(abajo, BorderLayout.SOUTH);
        d.setContentPane(todo);
        d.pack();
        Rectangle pant = app.getGraphicsConfiguration() != null ? app.getGraphicsConfiguration().getBounds() : new Rectangle(0, 0, 1366, 768);
        d.setSize(Math.min(d.getWidth(), pant.width - 40), Math.min(d.getHeight(), pant.height - 60));
        d.setLocationRelativeTo(app);
        abiertas.put(nombre, d);
        d.setVisible(true);
    }

    /**
     * Lo que hay que parar cuando se cierra la ventana (relojes, conexiones). Solo cuando deja de verse de verdad:
     * hasta la 2.01 también saltaba al montar la ventana y los relojes se paraban nada más abrirla.
     */
    static void alCerrar(JComponent p, Runnable r) {
        // Al abrir, el tema del programa vuelve a montar la ventana (deja de «existir» un instante): por eso se espera a
        // que se cierre la ventana de verdad (windowClosed), y solo una vez.
        boolean[] puesto = {false}, hecho = {false};
        p.addHierarchyListener(e -> {
            if (puesto[0] || !p.isShowing()) return;
            Window w = SwingUtilities.getWindowAncestor(p);
            if (w == null) return;
            puesto[0] = true;
            w.addWindowListener(new java.awt.event.WindowAdapter() {
                @Override public void windowClosed(java.awt.event.WindowEvent ev) { if (!hecho[0]) { hecho[0] = true; r.run(); } }
            });
        });
    }

    private static JLabel nota(String html) {
        JLabel l = new JLabel("<html>" + html + "</html>");
        l.setFont(new Font("Arial", Font.PLAIN, 12));
        return l;
    }

    private static JTable tablaFija(DefaultTableModel m) {
        JTable t = new JTable(m) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        t.setRowHeight(22);
        t.getTableHeader().setReorderingAllowed(false);
        t.setFillsViewportHeight(true);
        return t;
    }

    private static String mhz3(long hz) { return String.format(Locale.ROOT, "%.3f", hz / 1e6); }

    // ================================================================== canales de CB

    /** Los 40 canales y los «+10» (canales alfa: 3A, 7A, 11A, 15A, 19A), en kHz de la columna D. */
    private static final String[] CANALES = {"1", "2", "3", "3+10", "4", "5", "6", "7", "7+10", "8", "9", "10", "11", "11+10", "12", "13", "14",
            "15", "15+10", "16", "17", "18", "19", "19+10", "20", "21", "22", "23", "24", "25", "26", "27", "28", "29", "30", "31", "32",
            "33", "34", "35", "36", "37", "38", "39", "40"};
    private static final int[] D_KHZ = {26965, 26975, 26985, 26995, 27005, 27015, 27025, 27035, 27045, 27055, 27065, 27075, 27085, 27095,
            27105, 27115, 27125, 27135, 27145, 27155, 27165, 27175, 27185, 27195, 27205, 27215, 27225, 27255, 27235, 27245, 27265, 27275,
            27285, 27295, 27305, 27315, 27325, 27335, 27345, 27355, 27365, 27375, 27385, 27395, 27405};
    private static final int[] COLUMNAS_KHZ = {-1350, -900, -450, 0, 450, 900};

    private static JComponent canalesCB(LibroGuardiaUI app) {
        String[] cab = {"Canal", "A", "B", "C", "D · CB", "E", "F", "Canal"};
        DefaultTableModel m = new DefaultTableModel(cab, 0);
        for (int i = 0; i < CANALES.length; i++) {
            Object[] f = new Object[8];
            f[0] = CANALES[i];
            f[7] = CANALES[i];
            for (int k = 0; k < 6; k++) f[k + 1] = mhz3((D_KHZ[i] + COLUMNAS_KHZ[k]) * 1000L);
            m.addRow(f);
        }
        JTable t = tablaFija(m);
        long[] hzActual = {-1};
        Color verde = new Color(95, 211, 138), naranja = new Color(255, 138, 101), azul = new Color(127, 176, 255);
        DefaultTableCellRenderer r = new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable tb, Object v, boolean sel, boolean foco, int fila, int col) {
                super.getTableCellRendererComponent(tb, v, sel, foco, fila, col);
                setHorizontalAlignment(CENTER);
                setFont(new Font(col == 0 || col == 7 ? "Arial" : "Consolas", Font.BOLD, 13));
                long hz = col >= 1 && col <= 6 ? (D_KHZ[fila] + COLUMNAS_KHZ[col - 1]) * 1000L : -1;
                boolean aqui = hz > 0 && Math.abs(hz - hzActual[0]) <= 1000;
                if (!sel) {
                    setBackground(aqui ? new Color(90, 70, 20) : fila % 2 == 1 ? LibroGuardiaUI.TEMA_FONDO_2 : LibroGuardiaUI.TEMA_FONDO);
                    if (col == 0 || col == 7) setForeground(LibroGuardiaUI.TEMA_TEXTO);
                    else if (hz == 27_555_000) setForeground(LibroGuardiaUI.TEMA_AMBAR);
                    else if (col == 4) setForeground(verde);
                    else if (hz >= 28_000_000) setForeground(naranja);
                    else setForeground(azul);
                }
                if ((CANALES[fila].equals("9") || CANALES[fila].equals("19")) && col == 0) setToolTipText(CANALES[fila].equals("9") ? "Emergencias" : "Carretera");
                else setToolTipText(hz > 0 ? "Pincha para poner " + mhz3(hz) + " MHz" : null);
                return this;
            }
        };
        for (int i = 0; i < 8; i++) t.getColumnModel().getColumn(i).setCellRenderer(r);
        t.setCellSelectionEnabled(true);
        t.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        t.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int fila = t.rowAtPoint(e.getPoint()), col = t.columnAtPoint(e.getPoint());
                if (fila < 0 || col < 1 || col > 6) return;
                app.cat.irAFrecuencia((D_KHZ[fila] + COLUMNAS_KHZ[col - 1]) * 1000L);
            }
        });
        JLabel donde = new JLabel(" ");
        donde.setFont(new Font("Arial", Font.BOLD, 13));
        donde.setForeground(LibroGuardiaUI.TEMA_AMBAR);
        Timer tm = new Timer(500, e -> {
            long hz = ControlEmisora.herciosDeTexto(app.txtFreqTx.getText());
            if (hz == hzActual[0]) return;
            hzActual[0] = hz;
            String txt = " ";
            for (int i = 0; i < CANALES.length && hz > 0; i++)
                for (int k = 0; k < 6; k++)
                    if (Math.abs((D_KHZ[i] + COLUMNAS_KHZ[k]) * 1000L - hz) <= 1000)
                        txt = "Estás en: canal " + CANALES[i] + " · columna " + "ABCDEF".charAt(k) + " (" + mhz3(hz) + " MHz)";
            donde.setText(txt);
            t.repaint();
        });
        tm.start();
        JScrollPane sp = new JScrollPane(t);
        sp.setPreferredSize(new Dimension(700, 560));
        JPanel p = new JPanel(new BorderLayout(0, 8));
        JPanel arriba = new JPanel(new BorderLayout());
        arriba.add(nota("<font color='#5fd38a'><b>■</b></font> D: Banda Ciudadana (40 canales) &nbsp; "
                + "<font color='#ff8a65'><b>■</b></font> 28.000 y más: banda de 10 m &nbsp; "
                + "<font color='#ffbe3c'><b>■</b></font> 27.555: llamada &nbsp; "
                + "<font color='#7fb0ff'><b>■</b></font> el resto: 11 metros, fuera de la CB"), BorderLayout.CENTER);
        arriba.add(donde, BorderLayout.SOUTH);
        p.add(arriba, BorderLayout.NORTH);
        p.add(sp, BorderLayout.CENTER);
        p.add(nota("Canal 9: emergencias · canal 19: carretera. Pincha una frecuencia y se pone en el contacto (y con CAT, en la emisora).<br>"
                + "Transmite solo en las frecuencias que te permita tu licencia."), BorderLayout.SOUTH);
        alCerrar(p, tm::stop);
        return p;
    }

    // ================================================================== bandas

    /** Banda, tramo, desde y hasta (Hz), nombre en el programa y nota. Límites de España (IARU Región 1). */
    private static final Object[][] BANDAS = {
            {"160 m", "MF", 1_810_000L, 2_000_000L, "160m", ""},
            {"80 m", "HF", 3_500_000L, 3_800_000L, "80m", ""},
            {"60 m", "HF", 5_351_500L, 5_366_500L, "60m", "secundaria, potencia limitada"},
            {"40 m", "HF", 7_000_000L, 7_200_000L, "40m", ""},
            {"30 m", "HF", 10_100_000L, 10_150_000L, "30m", "sin fonía"},
            {"20 m", "HF", 14_000_000L, 14_350_000L, "20m", ""},
            {"17 m", "HF", 18_068_000L, 18_168_000L, "17m", ""},
            {"15 m", "HF", 21_000_000L, 21_450_000L, "15m", ""},
            {"12 m", "HF", 24_890_000L, 24_990_000L, "12m", ""},
            {"CB (11 m)", "HF", 26_965_000L, 27_405_000L, "CB", "Banda Ciudadana: 40 canales"},
            {"10 m", "HF", 28_000_000L, 29_700_000L, "10m", ""},
            {"6 m", "VHF", 50_000_000L, 52_000_000L, "6m", ""},
            {"4 m", "VHF", 70_150_000L, 70_200_000L, "4m", "secundaria, 10 W PRA"},
            {"2 m", "VHF", 144_000_000L, 146_000_000L, "2m", ""},
            {"70 cm", "UHF", 430_000_000L, 440_000_000L, "70cm", ""},
            {"23 cm", "UHF", 1_240_000_000L, 1_300_000_000L, "23cm", ""}};

    private static String mhzCorto(long hz) {
        String s = String.format(Locale.ROOT, "%.4f", hz / 1e6).replaceAll("0+$", "");
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        if (!s.contains(".") && hz < 30_000_000) s += ".000";
        else if (s.contains(".") && s.length() - s.indexOf('.') - 1 < 3) while (s.length() - s.indexOf('.') - 1 < 3) s += "0";
        return s + " MHz";
    }

    private static JComponent bandas(LibroGuardiaUI app) {
        DefaultTableModel m = new DefaultTableModel(new String[]{"Banda", "Tramo", "Desde", "Hasta", "Nota"}, 0);
        for (Object[] b : BANDAS) m.addRow(new Object[]{b[0], b[1], mhzCorto((Long) b[2]), mhzCorto((Long) b[3]), b[5]});
        JTable t = tablaFija(m);
        t.setRowHeight(25);
        String[] bandaActual = {""};
        DefaultTableCellRenderer r = new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable tb, Object v, boolean sel, boolean foco, int fila, int col) {
                super.getTableCellRendererComponent(tb, v, sel, foco, fila, col);
                boolean aqui = BANDAS[fila][4].equals(bandaActual[0]);
                if (!sel) {
                    setBackground(aqui ? new Color(90, 70, 20) : fila % 2 == 1 ? LibroGuardiaUI.TEMA_FONDO_2 : LibroGuardiaUI.TEMA_FONDO);
                    setForeground(col == 0 ? LibroGuardiaUI.TEMA_AMBAR : col == 4 || col == 1 ? new Color(154, 165, 181) : LibroGuardiaUI.TEMA_TEXTO);
                }
                setFont(new Font("Arial", col == 0 ? Font.BOLD : Font.PLAIN, 13));
                boolean hay = ControlEmisora.comboContiene(app.cbBanda, (String) BANDAS[fila][4]);
                setToolTipText(hay ? "Pincha para poner el programa en " + BANDAS[fila][0] : null);
                return this;
            }
        };
        for (int i = 0; i < 5; i++) t.getColumnModel().getColumn(i).setCellRenderer(r);
        int[] anchos = {90, 55, 110, 110, 220};
        for (int i = 0; i < anchos.length; i++) t.getColumnModel().getColumn(i).setPreferredWidth(anchos[i]);
        t.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int fila = t.rowAtPoint(e.getPoint());
                if (fila < 0) return;
                String b = (String) BANDAS[fila][4];
                if (ControlEmisora.comboContiene(app.cbBanda, b)) app.cbBanda.setSelectedItem(b);
            }
        });
        Timer tm = new Timer(500, e -> {
            String b = app.cbBanda.getSelectedItem() == null ? "" : app.cbBanda.getSelectedItem().toString();
            if (!b.equals(bandaActual[0])) { bandaActual[0] = b; t.repaint(); }
        });
        tm.start();
        JScrollPane sp = new JScrollPane(t);
        sp.setPreferredSize(new Dimension(620, 430));
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.add(nota("La fila amarilla es la banda donde estás. Pincha una banda y el programa se pone en ella."), BorderLayout.NORTH);
        p.add(sp, BorderLayout.CENTER);
        p.add(nota("Límites de España (IARU Región 1, CNAF). Son orientativos: lo que vale es la normativa vigente y tu licencia."), BorderLayout.SOUTH);
        alCerrar(p, tm::stop);
        return p;
    }

    // ================================================================== código Q y RST

    static final String[][] CODIGO_Q = {
            {"QRA", "¿Cuál es el nombre de su estación?", "El nombre de mi estación (o mi nombre) es…"},
            {"QRB", "¿A qué distancia está de mi estación?", "La distancia entre nosotros es de … km"},
            {"QRG", "¿Cuál es mi frecuencia exacta?", "Su frecuencia exacta es … kHz"},
            {"QRH", "¿Varía mi frecuencia?", "Su frecuencia varía"},
            {"QRI", "¿Cómo es el tono de mi señal?", "El tono es 1 bueno · 2 variable · 3 malo"},
            {"QRK", "¿Cómo es la legibilidad de mi señal?", "Su legibilidad es de 1 a 5 (5 = perfecta)"},
            {"QRL", "¿Está ocupada la frecuencia?", "Estoy ocupado, no interfiera (se pregunta antes de llamar)"},
            {"QRM", "¿Le interfieren otras estaciones?", "Hay interferencias, de 1 (nada) a 5 (muchas)"},
            {"QRN", "¿Le molesta el ruido atmosférico?", "Hay ruido (estática, tormentas), de 1 a 5"},
            {"QRO", "¿Aumento la potencia?", "Aumente la potencia · también: alta potencia"},
            {"QRP", "¿Bajo la potencia?", "Baje la potencia · también: baja potencia (5 W o menos)"},
            {"QRQ", "¿Transmito más rápido?", "Transmita más rápido (CW)"},
            {"QRS", "¿Transmito más despacio?", "Transmita más despacio (CW)"},
            {"QRT", "¿Dejo de transmitir?", "Dejo de transmitir, cierro la estación"},
            {"QRU", "¿Tiene algo para mí?", "No tengo nada para usted"},
            {"QRV", "¿Está preparado?", "Estoy preparado, a la escucha"},
            {"QRX", "¿Cuándo volverá a llamarme?", "Espere, le llamo a las … (o «un momento»)"},
            {"QRZ", "¿Quién me llama?", "Le llama … (también para pedir que repitan el indicativo)"},
            {"QSA", "¿Qué fuerza tiene mi señal?", "Su señal tiene fuerza de 1 a 5"},
            {"QSB", "¿Varía la fuerza de mi señal?", "Su señal sube y baja (desvanecimiento, «fading»)"},
            {"QSD", "¿Es defectuosa mi manipulación?", "Su manipulación es defectuosa (CW)"},
            {"QSK", "¿Puede oírme entre sus señales?", "Le oigo entre mis señales (escucha entre puntos, CW)"},
            {"QSL", "¿Me confirma la recepción?", "Confirmo, recibido · también: la tarjeta QSL"},
            {"QSM", "¿Repito el último mensaje?", "Repita el último mensaje"},
            {"QSN", "¿Me ha oído en … kHz?", "Le he oído en … kHz"},
            {"QSO", "¿Puede comunicar con …?", "Puedo comunicar con … · también: el contacto (comunicado)"},
            {"QSP", "¿Puede retransmitir a …?", "Retransmito a … (hacer de puente)"},
            {"QST", "—", "Aviso general a todos los radioaficionados"},
            {"QSU", "¿Respondo en esta frecuencia?", "Responda en esta frecuencia (o en … kHz)"},
            {"QSV", "¿Envío una serie de V?", "Envíe una serie de V para ajustar (CW)"},
            {"QSW", "¿Transmitirá en esta frecuencia?", "Transmitiré en esta frecuencia (o en … kHz)"},
            {"QSX", "¿Escuchará en …?", "Escucho en … kHz (trabajo en «split»)"},
            {"QSY", "¿Cambio de frecuencia?", "Cambie a … kHz · «hacemos QSY a…»"},
            {"QSZ", "¿Envío cada palabra dos veces?", "Envíe cada palabra dos veces"},
            {"QTA", "¿Anulo el mensaje?", "Anule el mensaje número …"},
            {"QTC", "¿Cuántos mensajes tiene?", "Tengo … mensajes para usted"},
            {"QTH", "¿Dónde está su estación?", "Mi estación está en … (localidad o locator)"},
            {"QTR", "¿Qué hora es exactamente?", "La hora exacta es … UTC"}};

    private static JComponent codigoQ(LibroGuardiaUI app) {
        DefaultTableModel m = new DefaultTableModel(new String[]{"Código", "Como pregunta (con «?»)", "Como respuesta o aviso"}, 0);
        for (String[] q : CODIGO_Q) m.addRow(q);
        JTable t = tablaFija(m);
        TableRowSorter<DefaultTableModel> orden = new TableRowSorter<>(m);
        t.setRowSorter(orden);
        DefaultTableCellRenderer cod = new DefaultTableCellRenderer();
        cod.setForeground(LibroGuardiaUI.TEMA_AMBAR);
        cod.setFont(new Font("Consolas", Font.BOLD, 13));
        cod.setHorizontalAlignment(SwingConstants.CENTER);
        t.getColumnModel().getColumn(0).setCellRenderer(cod);
        DefaultTableCellRenderer conAyuda = new DefaultTableCellRenderer() {   // el texto entero al pasar el ratón
            @Override public Component getTableCellRendererComponent(JTable tb, Object v, boolean sel, boolean foco, int fila, int col) {
                super.getTableCellRendererComponent(tb, v, sel, foco, fila, col);
                setToolTipText(v == null ? null : v.toString());
                return this;
            }
        };
        t.getColumnModel().getColumn(1).setCellRenderer(conAyuda);
        t.getColumnModel().getColumn(2).setCellRenderer(conAyuda);
        int[] anchos = {60, 280, 360};
        for (int i = 0; i < anchos.length; i++) t.getColumnModel().getColumn(i).setPreferredWidth(anchos[i]);
        JTextField buscar = new JTextField(18);
        app.aplicarFiltroMayusculas(buscar);
        buscar.setToolTipText("Escribe el código (QTH) o una palabra (RUIDO, POTENCIA…)");
        buscar.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            private void f() {
                String s = LibroGuardiaUI.sinAcentos(buscar.getText().trim().toUpperCase(Locale.ROOT));
                orden.setRowFilter(s.isEmpty() ? null : new RowFilter<>() {
                    @Override public boolean include(Entry<? extends DefaultTableModel, ? extends Integer> e) {
                        for (int i = 0; i < 3; i++) if (LibroGuardiaUI.sinAcentos(e.getStringValue(i).toUpperCase(Locale.ROOT)).contains(s)) return true;
                        return false;
                    }
                });
            }
            public void insertUpdate(javax.swing.event.DocumentEvent e) { f(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { f(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { f(); }
        });
        JScrollPane sp = new JScrollPane(t);
        sp.setPreferredSize(new Dimension(640, 520));
        JPanel fb = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        fb.add(new JLabel("Buscar:"));
        fb.add(buscar);

        JLabel ayuda = nota("<div style='width:235px'>"
                + "<b><font color='#ffbe3c'>Cómo se usa</font></b><br>"
                + "• <b>Con «?» es una pregunta:</b> QTH? = ¿dónde está su estación?<br>"
                + "• <b>Sin «?» es la respuesta:</b> QTH MADRID = mi estación está en Madrid.<br>"
                + "• Nacieron para la telegrafía (CW), pero en fonía se dicen como palabras: «mi QTH es Madrid», «hay mucho QRM».<br>"
                + "• Algunos llevan un número del 1 al 5 (QRK, QRM, QRN, QSA): 1 = nada o casi nada, 5 = muchísimo o perfecto.<br>"
                + "• En CB se usan casi todos igual (QRZ, QTH, QSL, QRT, QRX…).<br><br>"
                + "<b><font color='#ffbe3c'>RST: cómo dar el control</font></b><br>"
                + "<b>R</b> legibilidad, de 1 a 5 (5 = se entiende todo)<br>"
                + "<b>S</b> fuerza de la señal, de 1 a 9 (lo que marca el S-meter)<br>"
                + "<b>T</b> tono, de 1 a 9: <b>solo en CW y digitales</b><br>"
                + "Fonía: «le paso 59» · CW: 599 · señal muy fuerte: 59+20 dB<br><br>"
                + "<b><font color='#ffbe3c'>Ejemplo de QSO</font></b><br>"
                + "— CQ CQ de EA4IXR<br>— EA4IXR de EA1ABC<br>"
                + "— EA1ABC, gracias por la llamada. Le paso 59, mi QRA es Javier y mi QTH Madrid. ¿QSL?<br>"
                + "— QSL, Javier. Le paso 57, algo de QSB. QTH León. Mando QSL por eQSL.<br>— QSL. 73 y QRT.<br><br>"
                + "<b><font color='#ffbe3c'>Otras palabras de la radio</font></b><br>"
                + "73 saludos · 88 besos y abrazos · CQ llamada general · DX contacto lejano · OM radioaficionado · YL radioaficionada"
                + "</div>");
        ayuda.setVerticalAlignment(SwingConstants.TOP);
        JScrollPane spAyuda = new JScrollPane(ayuda, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        spAyuda.setBorder(BorderFactory.createEmptyBorder());
        spAyuda.getVerticalScrollBar().setUnitIncrement(16);
        spAyuda.setPreferredSize(new Dimension(335, 520));
        JPanel izq = new JPanel(new BorderLayout(0, 8));
        izq.add(fb, BorderLayout.NORTH);
        izq.add(sp, BorderLayout.CENTER);
        JPanel p = new JPanel(new BorderLayout(14, 0));
        p.add(izq, BorderLayout.CENTER);
        p.add(spAyuda, BorderLayout.EAST);
        return p;
    }

    // ================================================================== alfabeto fonético

    private static final String[] FONETICO = {"ALFA", "BRAVO", "CHARLIE", "DELTA", "ECHO", "FOXTROT", "GOLF", "HOTEL", "INDIA", "JULIETT",
            "KILO", "LIMA", "MIKE", "NOVEMBER", "OSCAR", "PAPA", "QUEBEC", "ROMEO", "SIERRA", "TANGO", "UNIFORM", "VICTOR", "WHISKEY",
            "X-RAY", "YANKEE", "ZULU"};
    private static final String[] NUMEROS = {"CERO", "UNO", "DOS", "TRES", "CUATRO", "CINCO", "SEIS", "SIETE", "OCHO", "NUEVE"};

    static String deletrear(String texto) {
        StringBuilder sb = new StringBuilder();
        for (char c : LibroGuardiaUI.sinAcentos(texto.toUpperCase(Locale.ROOT)).toCharArray()) {
            String w = c >= 'A' && c <= 'Z' ? FONETICO[c - 'A'] : c >= '0' && c <= '9' ? NUMEROS[c - '0'] : c == '/' ? "BARRA" : null;
            if (w == null) { if (c == ' ' && sb.length() > 0) sb.append("  ·  "); continue; }
            if (sb.length() > 0 && !sb.toString().endsWith("·  ")) sb.append(" ");
            sb.append(w);
        }
        return sb.toString();
    }

    private static JComponent alfabeto(LibroGuardiaUI app) {
        JTextField txt = new JTextField(16);
        app.aplicarFiltroMayusculas(txt);
        String[] ops = app.obtenerListaOperadores().toArray(new String[0]);
        txt.setText(LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual);
        JTextArea sal = new JTextArea(3, 40);
        sal.setEditable(false);
        sal.setLineWrap(true);
        sal.setWrapStyleWord(true);
        sal.setFont(new Font("Arial", Font.BOLD, 18));
        sal.setForeground(LibroGuardiaUI.TEMA_AMBAR);
        Runnable act = () -> sal.setText(deletrear(txt.getText()));
        txt.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { act.run(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { act.run(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { act.run(); }
        });
        act.run();
        DefaultTableModel m = new DefaultTableModel(new String[]{"", "", "", "", "", ""}, 0);
        String[] celdas = new String[36];
        for (int i = 0; i < 26; i++) celdas[i] = (char) ('A' + i) + "  " + FONETICO[i];
        for (int i = 0; i < 10; i++) celdas[26 + i] = i + "  " + NUMEROS[i];
        for (int f = 0; f < 6; f++) {
            Object[] fila = new Object[6];
            for (int c = 0; c < 6; c++) fila[c] = celdas[c * 6 + f];
            m.addRow(fila);
        }
        JTable t = tablaFija(m);
        t.setTableHeader(null);
        t.setRowHeight(26);
        t.setFont(new Font("Arial", Font.BOLD, 13));
        JPanel arriba = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        arriba.add(new JLabel("Escribe un indicativo o una palabra:"));
        arriba.add(txt);
        if (ops.length > 0) arriba.add(new JLabel("  (" + ops.length + (ops.length == 1 ? " operador" : " operadores") + " guardados)"));
        JPanel p = new JPanel(new BorderLayout(0, 10));
        JPanel n = new JPanel(new BorderLayout(0, 6));
        n.add(arriba, BorderLayout.NORTH);
        n.add(new JScrollPane(sal), BorderLayout.CENTER);
        p.add(n, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(t);
        sp.setPreferredSize(new Dimension(700, 6 * 26 + 4));
        p.add(sp, BorderLayout.CENTER);
        p.add(nota("Alfabeto internacional (OACI / UIT). Los números se dicen en español."), BorderLayout.SOUTH);
        return p;
    }

    // ================================================================== calculadora de dipolo

    private static JComponent dipolo(LibroGuardiaUI app) {
        JTextField f = new JTextField(10);
        MisAntenas.soloNumeros(f);
        long hz0 = ControlEmisora.herciosDeTexto(app.txtFreqTx.getText());
        f.setText(hz0 > 0 ? MisAntenas.mhz(hz0) : "14.175");
        JLabel res = new JLabel(" ");
        res.setFont(new Font("Arial", Font.PLAIN, 14));
        Runnable calc = () -> {
            long hz = MisAntenas.herciosDeTexto(f.getText());
            if (hz <= 0) { res.setText("<html>Escribe la frecuencia en MHz, por ejemplo 14.175</html>"); return; }
            double mhz = hz / 1e6;
            double total = 142.5 / mhz, cuarto = 71.25 / mhz, onda = 299.792458 / mhz;
            res.setText(String.format(Locale.GERMANY, "<html><table cellpadding=4>"
                    + "<tr><td>Dipolo de media onda, total:</td><td><b><font color='#ffbe3c'>%.2f m</font></b></td></tr>"
                    + "<tr><td>Cada brazo del dipolo:</td><td><b><font color='#ffbe3c'>%.2f m</font></b></td></tr>"
                    + "<tr><td>Vertical de cuarto de onda:</td><td><b>%.2f m</b></td></tr>"
                    + "<tr><td>Longitud de onda (en el aire):</td><td><b>%.2f m</b></td></tr>"
                    + "<tr><td>Banda:</td><td><b>%s</b></td></tr></table></html>",
                    total, total / 2, cuarto, onda, app.bandaPorFrecuencia(hz).isEmpty() ? "—" : app.bandaPorFrecuencia(hz)));
        };
        f.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { calc.run(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { calc.run(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { calc.run(); }
        });
        calc.run();
        JPanel arriba = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        arriba.add(new JLabel("Frecuencia (MHz):"));
        arriba.add(f);
        JPanel p = new JPanel(new BorderLayout(0, 10));
        p.add(arriba, BorderLayout.NORTH);
        p.add(res, BorderLayout.CENTER);
        p.add(nota("<div style='width:380px'>Fórmula habitual para hilo: 142,5 ÷ MHz (media onda) y 71,25 ÷ MHz (cuarto de onda). "
                + "Córtalo un poco largo y ajústalo con el medidor de ROE.</div>"), BorderLayout.SOUTH);
        return p;
    }

    // ================================================================== hora en el mundo

    private static final String[][] ZONAS = {
            {"UTC", "UTC"}, {"Madrid", "Europe/Madrid"}, {"Canarias", "Atlantic/Canary"}, {"Londres", "Europe/London"},
            {"Moscú", "Europe/Moscow"}, {"Nueva York", "America/New_York"}, {"Los Ángeles", "America/Los_Angeles"},
            {"Ciudad de México", "America/Mexico_City"}, {"Buenos Aires", "America/Argentina/Buenos_Aires"},
            {"Pekín", "Asia/Shanghai"}, {"Tokio", "Asia/Tokyo"}, {"Sídney", "Australia/Sydney"}};

    private static JComponent horaMundo() {
        DefaultTableModel m = new DefaultTableModel(new String[]{"Sitio", "Hora", "Fecha", "Diferencia con UTC"}, 0);
        ZoneId local = ZoneId.systemDefault();
        m.addRow(new Object[]{"Mi ordenador", "", "", ""});
        for (String[] z : ZONAS) m.addRow(new Object[]{z[0], "", "", ""});
        JTable t = tablaFija(m);
        t.setRowHeight(26);
        DefaultTableCellRenderer r = new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable tb, Object v, boolean sel, boolean foco, int fila, int col) {
                super.getTableCellRendererComponent(tb, v, sel, foco, fila, col);
                setFont(new Font(col == 1 ? "Consolas" : "Arial", col <= 1 ? Font.BOLD : Font.PLAIN, col == 1 ? 15 : 13));
                if (!sel) setForeground(fila == 1 || col == 1 ? LibroGuardiaUI.TEMA_AMBAR : LibroGuardiaUI.TEMA_TEXTO);
                return this;
            }
        };
        for (int i = 0; i < 4; i++) t.getColumnModel().getColumn(i).setCellRenderer(r);
        DateTimeFormatter h = DateTimeFormatter.ofPattern("HH:mm:ss"), fch = DateTimeFormatter.ofPattern("EEE dd/MM", new Locale("es", "ES"));
        Runnable act = () -> {
            ZonedDateTime ahora = ZonedDateTime.now(ZoneId.of("UTC"));
            for (int i = 0; i < m.getRowCount(); i++) {
                ZoneId z = i == 0 ? local : ZoneId.of(ZONAS[i - 1][1]);
                ZonedDateTime x = ahora.withZoneSameInstant(z);
                int seg = x.getOffset().getTotalSeconds();
                String dif = seg == 0 ? "—" : String.format(Locale.ROOT, "%+d h%s", seg / 3600, seg % 3600 != 0 ? " " + Math.abs(seg % 3600 / 60) + " min" : "");
                m.setValueAt(x.format(h), i, 1);
                m.setValueAt(x.format(fch), i, 2);
                m.setValueAt(dif, i, 3);
            }
        };
        act.run();
        Timer tm = new Timer(1000, e -> act.run());
        tm.start();
        JScrollPane sp = new JScrollPane(t);
        sp.setPreferredSize(new Dimension(520, 26 * (ZONAS.length + 1) + 30));
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.add(sp, BorderLayout.CENTER);
        p.add(nota("Los contactos se apuntan siempre en UTC. El cambio de hora de verano se tiene en cuenta solo."), BorderLayout.SOUTH);
        alCerrar(p, tm::stop);
        return p;
    }

    // ================================================================== convertidor de unidades

    static double parse(String s) {
        try { return Double.parseDouble(s.trim().replace(',', '.')); } catch (Exception e) { return Double.NaN; }
    }

    private static JComponent convertidor() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        // Vatios <-> dBm
        p.add(filaConversion("Potencia", "Vatios (W)", "dBm", "100",
                w -> w > 0 ? String.format(Locale.GERMANY, "%.1f dBm · %.1f dBW", 10 * Math.log10(w * 1000), 10 * Math.log10(w)) : null,
                dbm -> String.format(Locale.GERMANY, "%s W", fmtW(Math.pow(10, dbm / 10) / 1000))));
        p.add(Box.createVerticalStrut(10));
        p.add(filaConversion("Frecuencia y longitud de onda", "MHz", "metros", "7.1",
                f -> f > 0 ? String.format(Locale.GERMANY, "%.2f m", 299.792458 / f) : null,
                l -> l > 0 ? String.format(Locale.GERMANY, "%.3f MHz", 299.792458 / l) : null));
        p.add(Box.createVerticalStrut(10));
        p.add(filaConversion("ROE y pérdida de retorno", "ROE (1,5 = 1,5:1)", "pérdida de retorno (dB)", "1.5",
                s -> s >= 1 ? (s == 1 ? "perfecta: no vuelve nada" : String.format(Locale.GERMANY, "%.1f dB · vuelve el %.1f %% de la potencia",
                        -20 * Math.log10((s - 1) / (s + 1)), 100 * Math.pow((s - 1) / (s + 1), 2))) : null,
                rl -> rl > 0 ? String.format(Locale.GERMANY, "ROE %.2f:1", (1 + Math.pow(10, -rl / 20)) / (1 - Math.pow(10, -rl / 20))) : null));
        p.add(Box.createVerticalStrut(8));
        p.add(nota("Escribe en cualquiera de los dos lados: el otro se calcula solo."));
        return p;
    }

    private static String fmtW(double w) {
        if (w >= 10) return String.format(Locale.GERMANY, "%.0f", w);
        if (w >= 1) return String.format(Locale.GERMANY, "%.2f", w);
        if (w >= 0.001) return String.format(Locale.GERMANY, "%.4f", w);
        return String.format(Locale.GERMANY, "%.2e", w);
    }

    private static JComponent filaConversion(String titulo, String izq, String der, String inicial,
                                             java.util.function.DoubleFunction<String> deIzq, java.util.function.DoubleFunction<String> deDer) {
        JPanel caja = new JPanel(new GridBagLayout());
        caja.setBorder(BorderFactory.createTitledBorder(titulo));
        caja.setAlignmentX(Component.LEFT_ALIGNMENT);
        JTextField a = new JTextField(inicial, 8), b = new JTextField(8);
        MisAntenas.soloNumeros(a);
        ((javax.swing.text.AbstractDocument) b.getDocument()).setDocumentFilter(new javax.swing.text.DocumentFilter() {   // dBm puede ser negativo
            private String f(String s) { return s == null ? "" : s.replaceAll("[^0-9.,-]", ""); }
            @Override public void insertString(FilterBypass fb, int o, String s, javax.swing.text.AttributeSet at) throws javax.swing.text.BadLocationException { super.insertString(fb, o, f(s), at); }
            @Override public void replace(FilterBypass fb, int o, int l, String s, javax.swing.text.AttributeSet at) throws javax.swing.text.BadLocationException { super.replace(fb, o, l, f(s), at); }
        });
        JLabel ra = new JLabel(" "), rb = new JLabel(" ");
        for (JLabel l : new JLabel[]{ra, rb}) { l.setForeground(LibroGuardiaUI.TEMA_AMBAR); l.setFont(new Font("Arial", Font.BOLD, 13)); }
        Runnable ca = () -> { double v = parse(a.getText()); String r = Double.isNaN(v) ? null : deIzq.apply(v); ra.setText(r == null ? " " : "= " + r); };
        Runnable cb = () -> { double v = parse(b.getText()); String r = Double.isNaN(v) ? null : deDer.apply(v); rb.setText(r == null ? " " : "= " + r); };
        for (Object[] x : new Object[][]{{a, ca}, {b, cb}}) {
            Runnable rr = (Runnable) x[1];
            ((JTextField) x[0]).getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent e) { rr.run(); }
                public void removeUpdate(javax.swing.event.DocumentEvent e) { rr.run(); }
                public void changedUpdate(javax.swing.event.DocumentEvent e) { rr.run(); }
            });
        }
        ca.run();
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 6, 3, 6);
        g.anchor = GridBagConstraints.WEST;
        g.gridy = 0; g.gridx = 0; caja.add(new JLabel(izq + ":"), g);
        g.gridx = 1; caja.add(a, g);
        g.gridx = 2; g.weightx = 1; caja.add(ra, g);
        g.gridy = 1; g.gridx = 0; g.weightx = 0; caja.add(new JLabel(der + ":"), g);
        g.gridx = 1; caja.add(b, g);
        g.gridx = 2; g.weightx = 1; caja.add(rb, g);
        caja.setPreferredSize(new Dimension(560, caja.getPreferredSize().height));
        caja.setMaximumSize(new Dimension(Integer.MAX_VALUE, caja.getPreferredSize().height));
        return caja;
    }
}
