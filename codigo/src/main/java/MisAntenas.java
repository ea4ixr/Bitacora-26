import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;
import java.awt.*;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Mi Estación → Mis antenas (versión 2.00, idea de Javier, 8-dic-2026).
 *
 * Cada antena: nombre, tipo, altura, notas y, si tiene, su acoplador (nombre, manual o automático). Con un acoplador
 * manual se apuntan los ajustes por frecuencia (selector de antena, transmitter matching, inductor y antenna matching),
 * como el papel que tenía Javier junto a su MFJ-949E. La antena de cada emisora se elige en «Mis emisoras → Editar
 * emisora». En la pantalla principal, debajo de «CAT conectado», sale el ajuste guardado más cercano a la frecuencia.
 *
 * Se guarda en la configuración (ANTENAS y EMISORA_ANTENA_*), así que viaja sola a mis otros ordenadores.
 */
final class MisAntenas {
    private MisAntenas() { }

    static final String CLAVE = "ANTENAS";
    static final String PREFIJO_EMISORA = "EMISORA_ANTENA_";

    /** Un ajuste del acoplador manual en una frecuencia. */
    static final class Ajuste {
        long hz;
        String selector = "", tx = "", inductor = "", antena = "";
    }

    static final class Antena {
        String id = "", nombre = "", tipo = "", altura = "", notas = "";
        boolean acoplador = false, manual = true, enPantalla = true;
        String acopladorNombre = "";
        final List<Ajuste> ajustes = new ArrayList<>();

        Antena copia() {
            Antena a = new Antena();
            a.id = id; a.nombre = nombre; a.tipo = tipo; a.altura = altura; a.notas = notas;
            a.acoplador = acoplador; a.manual = manual; a.enPantalla = enPantalla; a.acopladorNombre = acopladorNombre;
            for (Ajuste x : ajustes) {
                Ajuste y = new Ajuste();
                y.hz = x.hz; y.selector = x.selector; y.tx = x.tx; y.inductor = x.inductor; y.antena = x.antena;
                a.ajustes.add(y);
            }
            return a;
        }

        @Override public String toString() { return nombre.isBlank() ? "(SIN NOMBRE)" : nombre; }
    }

    // ------------------------------------------------------------------ guardar y leer

    private static String cod(String s) { return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8); }
    private static String dec(String s) {
        try { return URLDecoder.decode(s, StandardCharsets.UTF_8); } catch (Exception e) { return ""; }
    }

    private static String crudoCache = null;
    private static List<Antena> cache = new ArrayList<>();

    /** Las antenas guardadas (una copia: se puede tocar sin miedo). */
    static synchronized List<Antena> cargar() {
        List<Antena> r = new ArrayList<>();
        for (Antena a : leer()) r.add(a.copia());
        return r;
    }

    /** Lo guardado, leído una sola vez mientras no cambie (la pantalla principal pregunta cada 300 ms). */
    private static synchronized List<Antena> leer() {
        String crudo = LibroGuardiaUI.ConfigApp.get(CLAVE, "");
        if (crudo.equals(crudoCache)) return cache;
        List<Antena> l = new ArrayList<>();
        for (String linea : crudo.split("\n")) {
            String[] c = linea.split("\\|", -1);
            if (c.length < 10 || c[0].isBlank()) continue;
            Antena a = new Antena();
            a.id = dec(c[0]); a.nombre = dec(c[1]); a.tipo = dec(c[2]); a.altura = dec(c[3]); a.notas = dec(c[4]);
            a.acoplador = "1".equals(c[5]); a.acopladorNombre = dec(c[6]); a.manual = !"A".equals(c[7]); a.enPantalla = !"0".equals(c[8]);
            for (String fila : dec(c[9]).split(";")) {
                String[] f = fila.split(",", -1);
                if (f.length < 5) continue;
                try {
                    Ajuste x = new Ajuste();
                    x.hz = Long.parseLong(f[0]);
                    x.selector = dec(f[1]); x.tx = dec(f[2]); x.inductor = dec(f[3]); x.antena = dec(f[4]);
                    a.ajustes.add(x);
                } catch (NumberFormatException ignored) { }
            }
            l.add(a);
        }
        crudoCache = crudo;
        cache = l;
        return l;
    }

    static synchronized void guardar(List<Antena> lista) {
        StringBuilder sb = new StringBuilder();
        for (Antena a : lista) {
            a.ajustes.sort((x, y) -> Long.compare(x.hz, y.hz));
            StringBuilder aj = new StringBuilder();
            for (Ajuste x : a.ajustes) {
                if (aj.length() > 0) aj.append(';');
                aj.append(x.hz).append(',').append(cod(x.selector)).append(',').append(cod(x.tx)).append(',')
                        .append(cod(x.inductor)).append(',').append(cod(x.antena));
            }
            if (sb.length() > 0) sb.append('\n');
            sb.append(cod(a.id)).append('|').append(cod(a.nombre)).append('|').append(cod(a.tipo)).append('|').append(cod(a.altura))
                    .append('|').append(cod(a.notas)).append('|').append(a.acoplador ? "1" : "0").append('|').append(cod(a.acopladorNombre))
                    .append('|').append(a.manual ? "M" : "A").append('|').append(a.enPantalla ? "1" : "0").append('|').append(cod(aj.toString()));
        }
        LibroGuardiaUI.ConfigApp.put(CLAVE, sb.toString());
    }

    static Antena porId(String id) {
        if (id == null || id.isBlank()) return null;
        for (Antena a : leer()) if (a.id.equals(id)) return a;
        return null;
    }

    // ------------------------------------------------------------------ la antena de cada emisora

    static String claveEmisora(String nombreEmisora) {
        return PREFIJO_EMISORA + (nombreEmisora == null ? "" : nombreEmisora.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "_"));
    }

    /** El id de la antena puesta a esa emisora ("" si ninguna). */
    static String antenaDeEmisora(String nombreEmisora) {
        return LibroGuardiaUI.ConfigApp.get(claveEmisora(nombreEmisora), "");
    }

    static void ponerAntenaDeEmisora(String nombreEmisora, String id) {
        String k = claveEmisora(nombreEmisora);
        String v = id == null ? "" : id;
        if (!v.equals(LibroGuardiaUI.ConfigApp.get(k, ""))) LibroGuardiaUI.ConfigApp.put(k, v);
    }

    /** Las emisoras que tienen puesta esta antena. */
    static List<String> emisorasConAntena(String id) {
        List<String> r = new ArrayList<>();
        for (String e : ControlEmisora.nombresEmisoras()) if (!id.isBlank() && id.equals(antenaDeEmisora(e))) r.add(e);
        return r;
    }

    /**
     * La antena que se está usando: la de la emisora en uso. Sin ninguna emisora elegida en «Mis emisoras»
     * (o sin antena puesta) y con una sola antena guardada, esa.
     */
    static Antena antenaEnUso() {
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        if (e != null) {
            Antena a = porId(antenaDeEmisora(e.nombre));
            if (a != null) return a;
            if (!antenaDeEmisora(e.nombre).isBlank()) return null;
        }
        List<Antena> l = leer();
        return l.size() == 1 && (e == null || antenaDeEmisora(e.nombre).isBlank()) ? l.get(0) : null;
    }

    /** El ajuste guardado más cercano a esa frecuencia, dentro de la misma banda (null si no hay). */
    static Ajuste ajusteMasCercano(LibroGuardiaUI app, Antena a, long hz) {
        if (a == null || !a.acoplador || !a.manual || hz <= 0) return null;
        String banda = app.bandaPorFrecuencia(hz);
        if (banda.isEmpty()) return null;
        Ajuste mejor = null;
        for (Ajuste x : a.ajustes) {
            if (!banda.equals(app.bandaPorFrecuencia(x.hz))) continue;
            if (mejor == null || Math.abs(x.hz - hz) < Math.abs(mejor.hz - hz)) mejor = x;
        }
        return mejor;
    }

    static String mhz(long hz) {
        String s = String.format(Locale.ROOT, "%.4f", hz / 1e6);
        s = s.replaceAll("0+$", "");
        if (s.endsWith(".")) s += "0";
        int punto = s.indexOf('.');
        while (s.length() - punto - 1 < 3) s += "0";   // siempre al menos tres decimales: 14.175, 7.000
        return s;
    }

    /** "14.175", "14,175", "14175" (kHz) o "14175000" (Hz) a hercios; -1 si no se entiende. */
    static long herciosDeTexto(String t) {
        String s = t == null ? "" : t.trim().replace(',', '.');
        if (s.isEmpty()) return -1;
        try {
            if (s.indexOf('.') != s.lastIndexOf('.')) return ControlEmisora.herciosDeTexto(s);   // 14.175.000
            double v = Double.parseDouble(s);
            long hz = v < 1000 ? Math.round(v * 1_000_000) : v < 1_000_000 ? Math.round(v * 1000) : Math.round(v);
            return hz < 100_000 || hz > 470_000_000 ? -1 : hz;
        } catch (NumberFormatException e) { return -1; }
    }

    // ------------------------------------------------------------------ la línea de la pantalla principal

    /**
     * Texto de la línea del acoplador para la pantalla principal, o null si no hay que enseñar nada.
     * {texto, ayuda (al pasar el ratón)}. En pantalla pequeña, más corto.
     */
    static String[] lineaPantalla(LibroGuardiaUI app, long hz) {
        Antena a = antenaEnUso();
        if (a == null || !a.enPantalla) return null;
        Ajuste x = ajusteMasCercano(app, a, hz);
        if (x == null) return null;
        String acop = a.acopladorNombre.isBlank() ? "ACOPLADOR" : a.acopladorNombre.trim();
        String valores = (x.tx.isBlank() ? "—" : x.tx) + " · " + (x.inductor.isBlank() ? "—" : x.inductor) + " · " + (x.antena.isBlank() ? "—" : x.antena);
        String texto;
        if (LibroGuardiaUI.PANTALLA_PEQUENA) {
            String corto = acop.split("\\s+")[0];
            if (corto.length() > 9) corto = corto.substring(0, 9);
            texto = corto + ": " + valores;
        } else {
            texto = acop.split("\\s+")[0] + (x.selector.isBlank() ? "" : " · " + x.selector) + " · TX " + (x.tx.isBlank() ? "—" : x.tx)
                    + " · IND " + (x.inductor.isBlank() ? "—" : x.inductor) + " · ANT " + (x.antena.isBlank() ? "—" : x.antena);
        }
        String ayuda = "<html><b>" + esc(a.nombre) + "</b> · acoplador " + esc(acop)
                + "<br>Ajuste guardado más cercano: <b>" + mhz(x.hz) + " MHz</b>"
                + (x.selector.isBlank() ? "" : "<br>Selector: " + esc(x.selector))
                + "<br>Transmitter: " + esc(x.tx) + " · Inductor: " + esc(x.inductor) + " · Antenna: " + esc(x.antena)
                + "<br><i>Pincha para abrir Mis antenas</i></html>";
        return new String[]{texto, ayuda};
    }

    private static String esc(String s) { return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

    // ------------------------------------------------------------------ filtros de escritura

    /** Solo cifras, punto y coma (los campos numéricos solo admiten números). */
    static void soloNumeros(JTextField t) {
        ((AbstractDocument) t.getDocument()).setDocumentFilter(new DocumentFilter() {
            private String f(String s) { return s == null ? "" : s.replaceAll("[^0-9.,]", ""); }
            @Override public void insertString(FilterBypass fb, int o, String s, AttributeSet a) throws BadLocationException { super.insertString(fb, o, f(s), a); }
            @Override public void replace(FilterBypass fb, int o, int l, String s, AttributeSet a) throws BadLocationException { super.replace(fb, o, l, f(s), a); }
        });
    }

    // ------------------------------------------------------------------ la ventana

    private static final String[] COLUMNAS = {"Banda", "Frecuencia (MHz)", "Selector de antena", "Transmitter", "Inductor", "Antenna"};
    private static final String[] SELECTORES = {"", "COAX 1 ACOPLADO", "COAX 2 ACOPLADO", "COAX 1 DIRECTO", "COAX 2 DIRECTO",
            "HILO / BALANCEADA", "CARGA FANTASMA"};

    static void abrir(LibroGuardiaUI app) { abrir(app, app); }

    static void abrir(LibroGuardiaUI app, Window padre) {
        List<Antena> lista = cargar();
        JDialog d = new JDialog(padre, "Mis antenas", Dialog.ModalityType.APPLICATION_MODAL);
        d.setLayout(new BorderLayout(10, 10));
        ((JComponent) d.getContentPane()).setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

        // ---- Izquierda: la lista de antenas
        DefaultListModel<Antena> mLista = new DefaultListModel<>();
        for (Antena a : lista) mLista.addElement(a);
        JList<Antena> jl = new JList<>(mLista);
        jl.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        jl.setFont(new Font("Arial", Font.BOLD, 13));
        jl.setFixedCellHeight(26);
        JScrollPane spLista = new JScrollPane(jl);
        spLista.setPreferredSize(new Dimension(210, 300));
        JButton bAnadir = new JButton("Añadir"), bQuitar = new JButton("Quitar");
        JPanel izq = new JPanel(new BorderLayout(0, 6));
        JLabel tIzq = new JLabel("MIS ANTENAS");
        tIzq.setFont(new Font("Arial", Font.BOLD, 12));
        tIzq.setForeground(LibroGuardiaUI.TEMA_AMBAR);
        izq.add(tIzq, BorderLayout.NORTH);
        izq.add(spLista, BorderLayout.CENTER);
        JPanel botIzq = new JPanel(new BorderLayout(0, 6));
        JPanel filaBot = new JPanel(new GridLayout(1, 2, 6, 0));
        filaBot.add(bAnadir);
        filaBot.add(bQuitar);
        botIzq.add(filaBot, BorderLayout.NORTH);
        JLabel notaIzq = new JLabel("<html><div style='width:190px'>La antena de cada emisora se elige en "
                + "<b>Mis emisoras → Editar emisora</b>. Viaja sola a tus otros ordenadores.</div></html>");
        notaIzq.setFont(new Font("Arial", Font.PLAIN, 11));
        botIzq.add(notaIzq, BorderLayout.CENTER);
        izq.add(botIzq, BorderLayout.SOUTH);

        // ---- Derecha: la ficha de la antena
        JTextField tNombre = new JTextField(18), tTipo = new JTextField(18), tAltura = new JTextField(6), tNotas = new JTextField(30);
        app.aplicarFiltroMayusculas(tNombre);
        app.aplicarFiltroMayusculas(tTipo);
        app.aplicarFiltroMayusculas(tNotas);
        soloNumeros(tAltura);
        JLabel lConectada = new JLabel(" ");
        JCheckBox chkAcop = new JCheckBox("Tiene acoplador");
        JTextField tAcop = new JTextField(22);
        app.aplicarFiltroMayusculas(tAcop);
        JToggleButton tgManual = new JToggleButton("Manual"), tgAuto = new JToggleButton("Automático");
        ButtonGroup gTipo = new ButtonGroup();
        gTipo.add(tgManual);
        gTipo.add(tgAuto);
        JCheckBox chkPantalla = new JCheckBox("Enseñar el ajuste en la pantalla principal (debajo de «CAT conectado»)");

        JPanel ficha = new JPanel(new GridBagLayout());
        ficha.setBorder(BorderFactory.createTitledBorder("Antena"));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 6, 4, 6);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        Object[][] filas = {{"Nombre:", tNombre, "Tipo:", tTipo}, {"Altura (metros):", tAltura, "Conectada a:", lConectada}};
        for (int i = 0; i < filas.length; i++) {
            g.gridy = i;
            for (int j = 0; j < 4; j++) {
                g.gridx = j;
                g.weightx = j % 2 == 1 ? 1 : 0;
                ficha.add(filas[i][j] instanceof String ? new JLabel((String) filas[i][j]) : (Component) filas[i][j], g);
            }
        }
        g.gridy = 2; g.gridx = 0; g.weightx = 0;
        ficha.add(new JLabel("Notas:"), g);
        g.gridx = 1; g.gridwidth = 3; g.weightx = 1;
        ficha.add(tNotas, g);
        g.gridwidth = 1;

        JPanel pAcop = new JPanel(new GridBagLayout());
        pAcop.setBorder(BorderFactory.createTitledBorder("Acoplador"));
        GridBagConstraints ga = new GridBagConstraints();
        ga.insets = new Insets(4, 6, 4, 6);
        ga.anchor = GridBagConstraints.WEST;
        ga.gridy = 0; ga.gridx = 0; ga.gridwidth = 4;
        pAcop.add(chkAcop, ga);
        ga.gridwidth = 1; ga.gridy = 1;
        pAcop.add(new JLabel("Nombre del acoplador:"), ga);
        ga.gridx = 1; ga.fill = GridBagConstraints.HORIZONTAL; ga.weightx = 1;
        pAcop.add(tAcop, ga);
        ga.gridx = 2; ga.fill = GridBagConstraints.NONE; ga.weightx = 0;
        pAcop.add(new JLabel("   Tipo:"), ga);
        JPanel pTg = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        pTg.add(tgManual);
        pTg.add(tgAuto);
        ga.gridx = 3;
        pAcop.add(pTg, ga);
        ga.gridy = 2; ga.gridx = 0; ga.gridwidth = 4;
        pAcop.add(chkPantalla, ga);

        // ---- Los ajustes del acoplador manual
        DefaultTableModel mAj = new DefaultTableModel(COLUMNAS, 0) {
            @Override public boolean isCellEditable(int r, int c) { return c > 0; }
        };
        JTable tabla = new JTable(mAj);
        tabla.setRowHeight(24);
        tabla.getTableHeader().setReorderingAllowed(false);
        tabla.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        tabla.setSurrendersFocusOnKeystroke(true);
        JTextField edFrec = new JTextField(), edTx = new JTextField(), edAnt = new JTextField(), edInd = new JTextField();
        soloNumeros(edFrec);
        soloNumeros(edTx);
        soloNumeros(edAnt);
        app.aplicarFiltroMayusculas(edInd);
        JComboBox<String> edSel = new JComboBox<>(SELECTORES);
        edSel.setEditable(true);
        if (edSel.getEditor().getEditorComponent() instanceof JTextField tf) app.aplicarFiltroMayusculas(tf);
        tabla.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(edFrec));
        tabla.getColumnModel().getColumn(2).setCellEditor(new DefaultCellEditor(edSel));
        tabla.getColumnModel().getColumn(3).setCellEditor(new DefaultCellEditor(edTx));
        tabla.getColumnModel().getColumn(4).setCellEditor(new DefaultCellEditor(edInd));
        tabla.getColumnModel().getColumn(5).setCellEditor(new DefaultCellEditor(edAnt));
        int[] anchos = {60, 120, 190, 95, 80, 85};
        for (int i = 0; i < anchos.length; i++) tabla.getColumnModel().getColumn(i).setPreferredWidth(anchos[i]);
        DefaultTableCellRenderer centro = new DefaultTableCellRenderer();
        centro.setHorizontalAlignment(SwingConstants.CENTER);
        for (int i : new int[]{0, 1, 3, 4, 5}) tabla.getColumnModel().getColumn(i).setCellRenderer(centro);
        DefaultTableCellRenderer banda = new DefaultTableCellRenderer();
        banda.setHorizontalAlignment(SwingConstants.CENTER);
        banda.setForeground(LibroGuardiaUI.TEMA_AMBAR);
        banda.setFont(new Font("Arial", Font.BOLD, 12));
        tabla.getColumnModel().getColumn(0).setCellRenderer(banda);
        // Al escribir la frecuencia se pone la banda sola
        boolean[] cambiando = {false};
        mAj.addTableModelListener(ev -> {
            if (cambiando[0] || ev.getColumn() != 1 || ev.getFirstRow() < 0) return;
            cambiando[0] = true;
            try {
                for (int r = ev.getFirstRow(); r <= Math.min(ev.getLastRow(), mAj.getRowCount() - 1); r++) {
                    long hz = herciosDeTexto(String.valueOf(mAj.getValueAt(r, 1)));
                    mAj.setValueAt(hz > 0 ? app.bandaPorFrecuencia(hz) : "", r, 0);
                    if (hz > 0) mAj.setValueAt(mhz(hz), r, 1);
                }
            } finally { cambiando[0] = false; }
        });
        JScrollPane spTabla = new JScrollPane(tabla);
        spTabla.setPreferredSize(new Dimension(640, 230));
        JButton bFila = new JButton("Añadir fila"), bFilaAqui = new JButton("Añadir en la frecuencia actual"), bQuitarFila = new JButton("Quitar fila");
        JPanel pBotTabla = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        pBotTabla.add(bFila);
        pBotTabla.add(bFilaAqui);
        pBotTabla.add(bQuitarFila);
        JLabel ayudaTabla = new JLabel("<html>Apunta los ajustes al principio, en medio y al final de cada banda. "
                + "En la pantalla principal sale el más cercano a la frecuencia en la que estás.</html>");
        ayudaTabla.setFont(new Font("Arial", Font.PLAIN, 11));
        JPanel pAjustes = new JPanel(new BorderLayout(0, 6));
        pAjustes.setBorder(BorderFactory.createTitledBorder("Ajustes del acoplador manual"));
        pAjustes.add(ayudaTabla, BorderLayout.NORTH);
        pAjustes.add(spTabla, BorderLayout.CENTER);
        pAjustes.add(pBotTabla, BorderLayout.SOUTH);
        JLabel sinTabla = new JLabel("<html><div style='padding:10px'>Con un acoplador automático no hace falta apuntar ajustes.</div></html>");
        JPanel huecoAjustes = new JPanel(new CardLayout());
        huecoAjustes.add(pAjustes, "M");
        huecoAjustes.add(sinTabla, "A");
        huecoAjustes.add(new JPanel(), "N");

        JPanel der = new JPanel(new BorderLayout(0, 8));
        JPanel arriba = new JPanel(new BorderLayout(0, 8));
        arriba.add(ficha, BorderLayout.NORTH);
        arriba.add(pAcop, BorderLayout.SOUTH);
        der.add(arriba, BorderLayout.NORTH);
        der.add(huecoAjustes, BorderLayout.CENTER);
        JLabel vacio = new JLabel("<html><div style='padding:20px'>Pulsa <b>Añadir</b> para apuntar tu primera antena.</div></html>", SwingConstants.CENTER);
        JPanel huecoDer = new JPanel(new CardLayout());
        huecoDer.add(der, "FICHA");
        huecoDer.add(vacio, "VACIO");

        // ---- Pasar de la ficha a la antena y al revés
        Antena[] actual = {null};
        Runnable verTipo = () -> {
            boolean acop = chkAcop.isSelected();
            tAcop.setEnabled(acop);
            tgManual.setEnabled(acop);
            tgAuto.setEnabled(acop);
            chkPantalla.setEnabled(acop && tgManual.isSelected());
            ((CardLayout) huecoAjustes.getLayout()).show(huecoAjustes, !acop ? "N" : tgManual.isSelected() ? "M" : "A");
        };
        Runnable guardarFicha = () -> {
            Antena a = actual[0];
            if (a == null) return;
            if (tabla.isEditing()) tabla.getCellEditor().stopCellEditing();
            a.nombre = tNombre.getText().trim().replace("|", " ");
            a.tipo = tTipo.getText().trim();
            a.altura = tAltura.getText().trim();
            a.notas = tNotas.getText().trim();
            a.acoplador = chkAcop.isSelected();
            a.acopladorNombre = tAcop.getText().trim();
            a.manual = tgManual.isSelected();
            a.enPantalla = chkPantalla.isSelected();
            a.ajustes.clear();
            for (int r = 0; r < mAj.getRowCount(); r++) {
                long hz = herciosDeTexto(String.valueOf(mAj.getValueAt(r, 1)));
                if (hz <= 0) continue;
                Ajuste x = new Ajuste();
                x.hz = hz;
                x.selector = String.valueOf(mAj.getValueAt(r, 2) == null ? "" : mAj.getValueAt(r, 2)).trim().toUpperCase(Locale.ROOT);
                x.tx = String.valueOf(mAj.getValueAt(r, 3) == null ? "" : mAj.getValueAt(r, 3)).trim();
                x.inductor = String.valueOf(mAj.getValueAt(r, 4) == null ? "" : mAj.getValueAt(r, 4)).trim().toUpperCase(Locale.ROOT);
                x.antena = String.valueOf(mAj.getValueAt(r, 5) == null ? "" : mAj.getValueAt(r, 5)).trim();
                a.ajustes.add(x);
            }
            a.ajustes.sort((x, y) -> Long.compare(x.hz, y.hz));
        };
        Runnable verFicha = () -> {
            Antena a = actual[0];
            ((CardLayout) huecoDer.getLayout()).show(huecoDer, a == null ? "VACIO" : "FICHA");
            bQuitar.setEnabled(a != null);
            if (a == null) return;
            tNombre.setText(a.nombre);
            tTipo.setText(a.tipo);
            tAltura.setText(a.altura);
            tNotas.setText(a.notas);
            List<String> em = emisorasConAntena(a.id);
            lConectada.setText(em.isEmpty() ? "(ninguna emisora)" : String.join(", ", em));
            lConectada.setToolTipText("Se elige en Mis emisoras → Editar emisora");
            chkAcop.setSelected(a.acoplador);
            tAcop.setText(a.acopladorNombre);
            (a.manual ? tgManual : tgAuto).setSelected(true);
            chkPantalla.setSelected(a.enPantalla);
            cambiando[0] = true;
            try {
                mAj.setRowCount(0);
                for (Ajuste x : a.ajustes) mAj.addRow(new Object[]{app.bandaPorFrecuencia(x.hz), mhz(x.hz), x.selector, x.tx, x.inductor, x.antena});
            } finally { cambiando[0] = false; }
            verTipo.run();
        };
        jl.addListSelectionListener(ev -> {
            if (ev.getValueIsAdjusting()) return;
            Antena nueva = jl.getSelectedValue();
            if (nueva == actual[0]) return;
            guardarFicha.run();
            jl.repaint();
            actual[0] = nueva;
            verFicha.run();
        });
        chkAcop.addActionListener(ev -> verTipo.run());
        tgManual.addActionListener(ev -> verTipo.run());
        tgAuto.addActionListener(ev -> verTipo.run());
        tNombre.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            private void c() { if (actual[0] != null) { actual[0].nombre = tNombre.getText().trim(); jl.repaint(); } }
            public void insertUpdate(javax.swing.event.DocumentEvent e) { c(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { c(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { c(); }
        });

        bAnadir.addActionListener(ev -> {
            guardarFicha.run();
            Antena a = new Antena();
            a.id = Long.toString(System.currentTimeMillis(), 36) + Integer.toString((int) (Math.random() * 1296), 36);
            a.nombre = "ANTENA " + (mLista.size() + 1);
            mLista.addElement(a);
            jl.setSelectedValue(a, true);
            tNombre.requestFocusInWindow();
            tNombre.selectAll();
        });
        bQuitar.addActionListener(ev -> {
            Antena a = actual[0];
            if (a == null) return;
            if (JOptionPane.showConfirmDialog(d, "¿Quitar la antena " + a + " y todos sus ajustes?", "Mis antenas",
                    JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
            actual[0] = null;
            mLista.removeElement(a);
            if (!mLista.isEmpty()) jl.setSelectedIndex(0);
            else verFicha.run();
        });
        bFila.addActionListener(ev -> {
            if (tabla.isEditing()) tabla.getCellEditor().stopCellEditing();
            mAj.addRow(new Object[]{"", "", "", "", "", ""});
            int r = mAj.getRowCount() - 1;
            tabla.changeSelection(r, 1, false, false);
            tabla.editCellAt(r, 1);
            edFrec.requestFocusInWindow();
        });
        bFilaAqui.addActionListener(ev -> {
            if (tabla.isEditing()) tabla.getCellEditor().stopCellEditing();
            long hz = ControlEmisora.herciosDeTexto(app.txtFreqTx.getText());
            if (hz <= 0) {
                JOptionPane.showMessageDialog(d, "En la pantalla principal no hay ninguna frecuencia puesta.", "Mis antenas", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            mAj.addRow(new Object[]{"", mhz(hz), "", "", "", ""});
            int r = mAj.getRowCount() - 1;
            tabla.changeSelection(r, 3, false, false);
            tabla.editCellAt(r, 3);
            edTx.requestFocusInWindow();
        });
        bQuitarFila.addActionListener(ev -> {
            if (tabla.isEditing()) tabla.getCellEditor().cancelCellEditing();
            int r = tabla.getSelectedRow();
            if (r >= 0) mAj.removeRow(r);
        });

        // ---- Aceptar / Cancelar
        JButton bAceptar = new JButton("Aceptar"), bCancelar = new JButton("Cancelar");
        JPanel pie = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        pie.add(bAceptar);
        pie.add(bCancelar);
        bAceptar.addActionListener(ev -> {
            guardarFicha.run();
            List<Antena> l = new ArrayList<>();
            for (int i = 0; i < mLista.size(); i++) l.add(mLista.get(i));
            for (Antena a : l) if (a.nombre.isBlank()) a.nombre = "ANTENA";
            guardar(l);
            d.dispose();
        });
        bCancelar.addActionListener(ev -> d.dispose());

        JPanel centro2 = new JPanel(new BorderLayout(12, 0));
        centro2.add(izq, BorderLayout.WEST);
        centro2.add(huecoDer, BorderLayout.CENTER);
        d.add(centro2, BorderLayout.CENTER);
        d.add(pie, BorderLayout.SOUTH);
        if (!mLista.isEmpty()) jl.setSelectedIndex(0);
        else verFicha.run();
        d.pack();
        Rectangle pant = padre.getGraphicsConfiguration() != null ? padre.getGraphicsConfiguration().getBounds() : new Rectangle(0, 0, 1366, 768);
        d.setSize(Math.min(d.getWidth(), pant.width - 40), Math.min(d.getHeight(), pant.height - 60));
        d.setLocationRelativeTo(padre);
        d.setVisible(true);
    }
}
