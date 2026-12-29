// 2.49: «Menús de la emisora»: verlos, buscarlos y cambiarlos desde el ordenador, y guardar copias (idea aprobada por Javier, 25-dic-2026).
import javax.swing.*;
import javax.swing.event.*;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;

final class VentanaMenus extends JDialog {
    private static VentanaMenus abierta;

    private final LibroGuardiaUI app;
    private final ControlEmisora cat;
    private final MenusEmisora menus;
    private final String emisora;                 // nombre que le ha puesto el usuario
    private final MenusEmisora.Tabla tabla;       // los menús de su modelo
    private final String clave;                   // para guardar los favoritos y el último grupo de cada modelo
    private final Set<String> favoritos = new LinkedHashSet<>();

    private final JTextField buscar = new JTextField();
    private final JToggleButton bGrupos = pestana("Por grupos"), bCambiados = pestana("Cambiados"), bFavoritos = pestana("Favoritos");
    private final DefaultListModel<Integer> grupos = new DefaultListModel<>();
    private final JList<Integer> listaGrupos = new JList<>(grupos);
    private final JPanel filas = new JPanel();
    private final JLabel estado = new JLabel(" ");
    private final JButton bGuardar = new JButton("Guardar copia"), bRecuperar = new JButton("Recuperar copia…");
    private final Map<String, Fila> pintadas = new LinkedHashMap<>();
    private final Runnable oyente = this::refrescar;
    private final javax.swing.Timer vigila;
    private boolean completa;                     // ya se han leído todos una vez
    private String mensaje = "";                  // lo último que hay que decir (abajo a la izquierda)
    private Color colorMensaje = VERDE_CLARO;
    private static final Color VERDE_CLARO = new Color(75, 227, 106), NARANJA = new Color(255, 170, 90), NOTA = EstiloB26.NOTA;
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"), EN_NOMBRE = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss");

    static void abrir(LibroGuardiaUI app) {
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        if (e == null || !MenusEmisora.tiene(e.modelo)) return;
        if (abierta != null && abierta.isDisplayable()) {
            if (abierta.emisora.equals(e.nombre)) { abierta.setVisible(true); abierta.toFront(); return; }
            abierta.dispose();
        }
        abierta = new VentanaMenus(app, e);
        abierta.setVisible(true);
    }

    private VentanaMenus(LibroGuardiaUI app, ControlEmisora.EmisoraConfig e) {
        super(app, "Menús de la " + ControlEmisora.modeloCorto(e.modelo), false);
        this.app = app;
        cat = app.cat;
        menus = cat.menus;
        emisora = e.nombre;
        tabla = MenusEmisora.tablaDe(e.modelo);
        clave = tabla.emisora.replaceAll("[^A-Z0-9]", "");
        for (String n : LibroGuardiaUI.ConfigApp.get("MENUS_FAVORITOS_" + clave, tabla.favoritos).split(",")) if (tabla.de(n) != null) favoritos.add(n);

        JPanel todo = new JPanel(new BorderLayout(0, 10));
        todo.setBackground(EstiloB26.FONDO);
        todo.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));

        // Arriba: buscar, y qué se ve
        JPanel arriba = new JPanel(new BorderLayout(10, 0));
        arriba.setOpaque(false);
        JLabel lb = new JLabel("Buscar:");
        lb.setFont(new Font("Arial", Font.BOLD, 13));
        lb.setForeground(EstiloB26.TEXTO);
        String ejemplo = tabla.soloElDeLaPantalla ? "24" : "16-01";
        buscar.putClientProperty("JTextField.placeholderText", sinNumero() ? "potencia, micro, AGC, USB…" : tabla.soloElDeLaPantalla ? "brillo, pitido, 24…" : "potencia, micro, 16-01…");
        buscar.setToolTipText(sinNumero() ? "Busca por su nombre en castellano o por el que sale en la emisora" : "Busca por su nombre en castellano, por el que sale en la emisora o por su número (" + ejemplo + ")");
        buscar.setFont(new Font("Arial", Font.PLAIN, 14));
        buscar.setForeground(EstiloB26.TEXTO);
        buscar.setCaretColor(EstiloB26.TEXTO);
        EstiloB26.campo(buscar);
        buscar.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent x) { montar(); }
            @Override public void removeUpdate(DocumentEvent x) { montar(); }
            @Override public void changedUpdate(DocumentEvent x) { montar(); }
        });
        JPanel vistas = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        vistas.setOpaque(false);
        ButtonGroup g = new ButtonGroup();
        for (JToggleButton b : new JToggleButton[]{bGrupos, bCambiados, bFavoritos}) { g.add(b); vistas.add(b); b.addActionListener(x -> { buscar.setText(""); montar(); }); }
        bGrupos.setSelected(true);
        arriba.add(lb, BorderLayout.WEST);
        arriba.add(buscar, BorderLayout.CENTER);
        arriba.add(vistas, BorderLayout.EAST);
        todo.add(arriba, BorderLayout.NORTH);

        // A la izquierda, los grupos (como en la emisora); a la derecha, los menús
        for (int i = 1; i < tabla.grupos.length; i++) if (!tabla.grupos[i].isEmpty()) grupos.addElement(i);
        listaGrupos.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        listaGrupos.setFixedCellHeight(28);
        listaGrupos.setCellRenderer((l, v, i, sel, foco) -> {
            JLabel t = new JLabel((tabla.gruposDeLaEmisora ? String.format("%02d", v) + "  " : "") + tabla.grupos[v]) {
                @Override protected void paintComponent(Graphics g0) {
                    if (sel && bGrupos.isSelected() && buscar.getText().isBlank()) {
                        Graphics2D g2 = (Graphics2D) g0.create();
                        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        g2.setColor(EstiloB26.AMBAR);
                        g2.fillRoundRect(0, 1, getWidth(), getHeight() - 2, 10, 10);
                        g2.dispose();
                    }
                    super.paintComponent(g0);
                }
            };
            boolean este = sel && bGrupos.isSelected() && buscar.getText().isBlank();
            t.setFont(new Font("Arial", Font.BOLD, 13));
            t.setForeground(este ? EstiloB26.OSCURO : EstiloB26.TEXTO);
            t.setBorder(BorderFactory.createEmptyBorder(0, 9, 0, 6));
            return t;
        });
        int ultimo = tabla.grupoAlEmpezar;
        try { ultimo = Integer.parseInt(LibroGuardiaUI.ConfigApp.get("MENUS_GRUPO_" + clave, "" + ultimo)); } catch (NumberFormatException ignored) { }
        listaGrupos.setSelectedValue(grupos.contains(ultimo) ? ultimo : tabla.grupoAlEmpezar, true);
        listaGrupos.addListSelectionListener(x -> {
            if (x.getValueIsAdjusting() || listaGrupos.getSelectedValue() == null) return;
            bGrupos.setSelected(true);
            if (!buscar.getText().isEmpty()) buscar.setText("");
            montar();
            LibroGuardiaUI.ConfigApp.put("MENUS_GRUPO_" + clave, String.valueOf(listaGrupos.getSelectedValue()));
        });
        listaGrupos.addMouseListener(new MouseAdapter() {   // volver al grupo que ya estaba elegido, desde Cambiados o Favoritos
            @Override public void mousePressed(MouseEvent x) { if (!bGrupos.isSelected() || !buscar.getText().isBlank()) { bGrupos.setSelected(true); buscar.setText(""); montar(); } }
        });
        JScrollPane spG = new JScrollPane(listaGrupos, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        EstiloB26.marco(spG, EstiloB26.FONDO);
        spG.setPreferredSize(new Dimension(178, 100));
        filas.setLayout(new BoxLayout(filas, BoxLayout.Y_AXIS));
        filas.setBackground(EstiloB26.FONDO);
        JPanel arribaDelTodo = new ControlEmisora.PanelAnchoVentana();   // tan ancho como el hueco: nunca se corta por la derecha
        arribaDelTodo.setLayout(new BorderLayout());
        arribaDelTodo.setBackground(EstiloB26.FONDO);
        arribaDelTodo.add(filas, BorderLayout.NORTH);
        JScrollPane spF = new JScrollPane(arribaDelTodo, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        EstiloB26.marco(spF, EstiloB26.FONDO);
        spF.getVerticalScrollBar().setUnitIncrement(24);
        spF.setPreferredSize(new Dimension(760, 480));   // si no, la ventana crecería hasta que cupiesen todos los de un grupo
        JPanel centro = new JPanel(new BorderLayout(10, 0));
        centro.setOpaque(false);
        centro.add(spG, BorderLayout.WEST);
        centro.add(spF, BorderLayout.CENTER);
        todo.add(centro, BorderLayout.CENTER);

        // Abajo: qué pasa, y los botones a la derecha
        estado.setFont(new Font("Arial", Font.BOLD, 13));
        JPanel botones = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        botones.setOpaque(false);
        JButton cerrar = new JButton("Cerrar");
        cerrar.addActionListener(x -> dispose());
        bGuardar.putClientProperty(EstiloB26.PRINCIPAL, Boolean.TRUE);
        bGuardar.setToolTipText("Apunta en un archivo todos los menús como están ahora");
        bRecuperar.setToolTipText("Vuelve a dejar los menús como estaban en una copia (antes enseña qué va a cambiar)");
        bGuardar.addActionListener(x -> guardar(false));
        bRecuperar.addActionListener(x -> recuperar());
        botones.add(bRecuperar);
        botones.add(cerrar);
        botones.add(bGuardar);
        JPanel abajo = new JPanel(new BorderLayout(10, 0));
        abajo.setOpaque(false);
        abajo.add(estado, BorderLayout.CENTER);
        abajo.add(botones, BorderLayout.EAST);
        todo.add(abajo, BorderLayout.SOUTH);
        setContentPane(todo);
        getRootPane().registerKeyboardAction(x -> { if (buscar.getText().isEmpty()) dispose(); else buscar.setText(""); },
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);

        Rectangle p = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setMinimumSize(new Dimension(760, 420));
        setSize(Math.min(1010, p.width - 30), Math.min(620, p.height - 60));
        setLocationRelativeTo(app);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        menus.oir(oyente);
        // Lo que se ve se vuelve a leer cada poco: si se cambia en la propia emisora, aquí también
        vigila = new javax.swing.Timer(3000, x -> {
            if (!cat.catConectado()) { completa = false; refrescar(); return; }
            if (tabla.soloElDeLaPantalla) { refrescar(); return; }   // 2.62: se le pregunta sin parar qué menú enseña
            if (menus.faltan() > 0) return;
            if (menus.leidos() < tabla.todos.size() / 4) { completa = false; menus.pedirTodos(); } else menus.pedir(new ArrayList<>(pintadas.keySet()));
        });
        vigila.setInitialDelay(3000);
        vigila.start();
        if (cat.catConectado()) menus.pedirTodos();
        montar();
    }

    // ---- 2.62: TS-870: la ventana va al menú que se está viendo en la pantalla de la emisora
    private String visto = null;                  // el que enseñaba la última vez que se miró
    private final javax.swing.Timer irAlQueSeVe = new javax.swing.Timer(450, x -> irAlQueSeVe());
    { irAlQueSeVe.setRepeats(false); }

    /** El que se ve en la emisora desde hace poco, o «» si hace rato que no se toca. */
    private String recienVisto() { return tabla.soloElDeLaPantalla && System.currentTimeMillis() - menus.enPantallaMs() < 6000 && menus.enPantallaMs() != alAbrirMs ? menus.enPantalla() : ""; }

    private void mirarElQueSeVe() {
        String ahora = menus.enPantalla();
        if (ahora.isEmpty() || ahora.equals(visto)) return;
        boolean alAbrir = visto == null;          // el último que enseñó: nadie lo está mirando ahora
        visto = ahora;
        if (alAbrir) alAbrirMs = menus.enPantallaMs(); else irAlQueSeVe.restart();
    }
    private long alAbrirMs = 0;

    private void irAlQueSeVe() {
        MenusEmisora.Menu m = tabla.de(menus.enPantalla());
        if (m == null || !isDisplayable() || !buscar.getText().isBlank() || !bGrupos.isSelected()) return;
        if (!Integer.valueOf(m.grupo()).equals(listaGrupos.getSelectedValue())) listaGrupos.setSelectedValue(m.grupo(), true);
        SwingUtilities.invokeLater(() -> { Fila f = pintadas.get(m.num); if (f != null) filas.scrollRectToVisible(f.getBounds()); });
    }

    /** Lo que se dice abajo en la TS-870. */
    private String comoVa(int leidos, int total) {
        List<MenusEmisora.Menu> l = menus.sinVer();
        if (leidos < 3) return "Pulsa MENU en la emisora y gira M.CH hasta pasar por todos: se van apuntando solos";
        if (l.size() > 5) return "Sigue girando M.CH en la emisora: van " + leidos + " de " + total;
        StringBuilder sb = new StringBuilder(l.size() == 1 ? "Solo falta el menú " : "Faltan los menús ");
        for (int i = 0; i < l.size(); i++) sb.append(i == 0 ? "" : i == l.size() - 1 ? " y " : ", ").append(l.get(i).numero());
        return sb.append(": pasa por ").append(l.size() == 1 ? "él" : "ellos").append(" en la emisora con M.CH").toString();
    }

    @Override public void dispose() {
        irAlQueSeVe.stop();
        if (vigila != null) vigila.stop();
        menus.dejarDeOir(oyente);
        if (abierta == this) abierta = null;
        super.dispose();
    }

    // ------------------------------------------------------------------ qué menús se ven
    private static JToggleButton pestana(String t) {
        JToggleButton b = new JToggleButton(t);
        b.setUI(new LibroGuardiaUI.BotonRedondoUI());
        b.setFont(new Font("Arial", Font.BOLD, 13));
        b.setFocusable(false);
        return b;
    }

    /** 2.65: los menús de la FTX-1 no llevan número en la emisora: se dice de qué grupo es. */
    private boolean sinNumero() { return tabla.cifras == 6; }
    private String cual(MenusEmisora.Menu m) { return sinNumero() ? tabla.grupos[m.grupo()] + ", " + m.nombre : m.numero(); }
    private String cualYQue(MenusEmisora.Menu m) { return sinNumero() ? cual(m) : m.numero() + " " + m.nombre; }

    private static String llano(String t) { return Normalizer.normalize(t, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT); }

    private boolean cambiado(MenusEmisora.Menu m) { String v = menus.valor(m.num); return v != null && !m.deFabrica(v); }

    private List<MenusEmisora.Menu> elegidos() {
        List<MenusEmisora.Menu> r = new ArrayList<>();
        String q = llano(buscar.getText().trim());
        Integer grupo = listaGrupos.getSelectedValue();
        for (MenusEmisora.Menu m : tabla.todos) {
            boolean si;
            if (!q.isEmpty()) {
                String donde = llano(m.nombre + " " + m.yaesu + " " + (sinNumero() ? MenusFtx1.sitio(m.num) : m.numero() + " " + m.num) + " " + tabla.grupos[m.grupo()]);
                si = true;
                for (String pal : q.split("\\s+")) si &= donde.contains(pal);
            } else if (bCambiados.isSelected()) si = cambiado(m);
            else if (bFavoritos.isSelected()) si = favoritos.contains(m.num);
            else si = grupo != null && m.grupo() == grupo;
            if (si) r.add(m);
        }
        return r;
    }

    private void montar() {
        filas.removeAll();
        pintadas.clear();
        boolean conGrupo = !buscar.getText().isBlank() || !bGrupos.isSelected();   // si se mezclan grupos, se dice de cuál es cada uno
        List<MenusEmisora.Menu> l = elegidos();
        for (MenusEmisora.Menu m : l) {
            Fila f = new Fila(m, conGrupo);
            pintadas.put(m.num, f);
            filas.add(f);
        }
        if (l.isEmpty()) {
            JLabel nada = new JLabel(!buscar.getText().isBlank() ? "No hay ningún menú con «" + buscar.getText().trim() + "»"
                    : bFavoritos.isSelected() ? "Marca la estrella de los que más uses y los tendrás aquí"
                    : menus.leidos() == 0 ? "Aquí salen los que no están como vienen de fábrica" : "Están todos como vienen de fábrica");
            nada.setFont(new Font("Arial", Font.PLAIN, 14));
            nada.setForeground(NOTA);
            nada.setBorder(BorderFactory.createEmptyBorder(18, 16, 18, 16));
            filas.add(nada);
        } else if (!conGrupo && tabla.aviso != null && l.get(0).grupo() == tabla.grupos.length - 1) {
            JLabel nota = new JLabel(tabla.aviso);
            nota.setFont(new Font("Arial", Font.PLAIN, 13));
            nota.setForeground(NOTA);
            nota.setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 16));
            filas.add(nota);
        }
        filas.revalidate();
        filas.repaint();
        listaGrupos.repaint();
        refrescar();
        if (cat.catConectado() && menus.faltan() == 0) menus.pedir(new ArrayList<>(pintadas.keySet()));
    }

    /** Ha llegado algo de la emisora (o se ha mandado): pone al día lo que se ve. */
    private void refrescar() {
        boolean con = cat.catConectado();
        int total = tabla.todos.size(), leidos = menus.leidos(), faltan = menus.faltan();
        if (con && menus.tabla() != tabla) { dispose(); return; }   // se ha conectado otra emisora
        if (con && tabla.soloElDeLaPantalla) {   // 2.62
            mirarElQueSeVe();
            if (faltan > 0) completa = false;      // al pasar del juego de menús A al B, que lleva los suyos
        }
        if (con && !completa && faltan == 0 && leidos > total * 2 / 3) {
            completa = true;
            if (copias().isEmpty()) guardar(true);   // la primera vez, una copia sola: para poder volver a como estaba
            if (bCambiados.isSelected()) { montar(); return; }
        }
        if (!menus.noAceptados.isEmpty()) {
            String n = menus.noAceptados.keySet().iterator().next();
            MenusEmisora.Menu m = tabla.de(n);
            decir("La emisora no ha aceptado el cambio de " + cual(m) + ": sigue en " + m.texto(menus.noAceptados.remove(n)), NARANJA);
        }
        for (Fila f : pintadas.values()) f.ponerse(con);
        int cambiados = 0, fav = 0;
        for (MenusEmisora.Menu m : tabla.todos) { if (cambiado(m)) cambiados++; if (favoritos.contains(m.num)) fav++; }
        bCambiados.setText(leidos == 0 ? "Cambiados" : "Cambiados " + cambiados);
        bFavoritos.setText("Favoritos " + fav);
        bGuardar.setEnabled(con && completa);
        bRecuperar.setEnabled(con && completa);
        if (!con) poner("Conecta la emisora (Conectar CAT) para ver sus menús", NARANJA);
        else if (tabla.soloElDeLaPantalla && menus.noContesta(tabla.primero)) poner("La emisora no dice sus menús ahora", NARANJA);
        else if (menus.noContesta(tabla.primero) && leidos < total * 2 / 3) poner("Esta emisora no contesta a los menús. Puede que tenga un programa interno antiguo", NARANJA);
        else if (!completa) poner(tabla.soloElDeLaPantalla ? comoVa(leidos, total) : "Leyendo los menús de la emisora… " + leidos + " de " + total, EstiloB26.AMBAR);
        else if (!mensaje.isEmpty() && (recienVisto().isEmpty() || colorMensaje == NARANJA)) poner(mensaje, colorMensaje);
        else if (!recienVisto().isEmpty()) { MenusEmisora.Menu m = tabla.de(recienVisto()); poner("En la emisora: " + m.numero() + " · " + m.nombre + ": " + m.texto(menus.valor(m.num)), EstiloB26.AMBAR); }
        else if (tabla.soloElDeLaPantalla) poner("Apuntados el " + LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(menus.sabidosMs()), java.time.ZoneId.systemDefault()).format(FECHA)
                + ". Si cambias alguno en la emisora, aquí se ve al pasar por él", VERDE_CLARO);
        else { File u = ultimaCopia(); poner(u == null ? "Todavía no hay ninguna copia" : "Copia guardada: " + fechaDe(u).format(FECHA), u == null ? NOTA : VERDE_CLARO); }
    }

    private void poner(String t, Color c) { estado.setText(t); estado.setForeground(c); estado.setToolTipText(t); }

    /** Un aviso abajo; a los 8 segundos vuelve lo de siempre. */
    private void decir(String t, Color c) {
        mensaje = t;
        colorMensaje = c;
        javax.swing.Timer q = new javax.swing.Timer(8000, x -> { if (mensaje.equals(t)) { mensaje = ""; if (isDisplayable()) refrescar(); } });
        q.setRepeats(false);
        q.start();
    }

    /** Cambia un menú, si se puede ahora. */
    private void cambiar(MenusEmisora.Menu m, String crudo) {
        if (crudo.equals(menus.valor(m.num))) return;
        if (cat.transmitiendoAhora()) decir("Está transmitiendo: espera a que acabe para cambiar un menú", NARANJA);
        else if (!menus.cambiar(cat, m, crudo)) decir("No se ha podido mandar", NARANJA);
        else decir(cualYQue(m) + ": " + m.texto(crudo), VERDE_CLARO);
        refrescar();
    }

    // ------------------------------------------------------------------ una fila: ★ | nombre | mando | valor | de fábrica
    private final class Fila extends JPanel {
        final MenusEmisora.Menu m;
        private final JLabel nombre = new JLabel(), sub = new JLabel(), deFabrica = new JLabel(), valorTexto = new JLabel("—");
        private final JSlider barra;
        private final JTextField numero;
        private final JComboBox<String> lista;
        private final JButton volver = new JButton(new EstiloB26.Icono(EstiloB26.Dibujo.DESHACER, new Color(205, 220, 245)));
        private final javax.swing.Timer envio;
        private boolean poniendo;

        Fila(MenusEmisora.Menu m, boolean conGrupo) {
            this.m = m;
            setLayout(new GridBagLayout());
            setOpaque(false);
            setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(43, 57, 80)), BorderFactory.createEmptyBorder(6, 8, 6, 14)));
            GridBagConstraints c = new GridBagConstraints();
            c.gridy = 0;
            c.insets = new Insets(0, 0, 0, 10);
            add(new Estrella(m.num), c);
            JPanel textos = new JPanel(new GridLayout(2, 1, 0, 1));
            textos.setOpaque(false);
            nombre.setText(m.nombre);
            nombre.setFont(new Font("Arial", Font.BOLD, 13));
            nombre.setForeground(EstiloB26.TEXTO);
            sub.setText(sinNumero() ? MenusFtx1.sitio(m.num).replaceFirst("^.* → ", "") + " → " + m.yaesu : "menú " + m.numero() + " · " + m.yaesu + (conGrupo ? " · " + tabla.grupos[m.grupo()] : ""));
            if (sinNumero()) for (JLabel t : new JLabel[]{nombre, sub}) t.setToolTipText("En la emisora: " + MenusFtx1.sitio(m.num) + " → " + m.yaesu);
            sub.setFont(new Font("Arial", Font.PLAIN, 11));
            sub.setForeground(NOTA);
            textos.add(nombre);
            textos.add(sub);
            textos.setPreferredSize(new Dimension(256, 34));
            textos.setMinimumSize(new Dimension(150, 34));
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            add(textos, c);
            c.weightx = 0;
            c.fill = GridBagConstraints.NONE;
            envio = new javax.swing.Timer(250, x -> mandarBarra());
            envio.setRepeats(false);
            JPanel mando = new JPanel(new BorderLayout(8, 0));
            mando.setOpaque(false);
            mando.setPreferredSize(new Dimension(250, 30));
            mando.setMinimumSize(new Dimension(240, 30));
            JSlider sl = null;
            JTextField tf = null;
            JComboBox<String> cb = null;
            if (m.soloLeer) {
                valorTexto.setFont(new Font("Arial", Font.BOLD, 13));
                valorTexto.setForeground(EstiloB26.TEXTO);
                valorTexto.setHorizontalAlignment(SwingConstants.RIGHT);
                mando.add(valorTexto, BorderLayout.CENTER);
                if (!m.fabrica.isEmpty()) setToolTipText("Solo se cambia en la emisora: si se cambiara desde aquí, se cortaría la conexión");
            } else if (m.tipo == 'L') {
                cb = new JComboBox<>(m.opciones);
                cb.setSelectedIndex(-1);
                cb.setMaximumRowCount(14);
                cb.setFont(new Font("Arial", Font.BOLD, 13));
                EstiloB26.desplegable(cb);
                JComboBox<String> este = cb;
                cb.addActionListener(x -> { if (!poniendo && este.getSelectedIndex() >= 0) cambiar(m, m.crudo(este.getSelectedIndex())); });
                mando.add(cb, BorderLayout.CENTER);
            } else {
                sl = new JSlider(0, (m.max - m.min) / m.paso, 0);
                sl.setOpaque(false);
                sl.setFocusable(false);
                sl.setUI(new ControlEmisora.DeslizadorEmisoraUI(sl));
                JSlider este = sl;
                sl.addChangeListener(x -> {
                    if (poniendo) return;
                    este.putClientProperty("tocado", Boolean.TRUE);
                    ponerNumero(m.min + este.getValue() * m.paso);
                    envio.restart();
                });
                tf = new JTextField();
                tf.setHorizontalAlignment(SwingConstants.RIGHT);
                tf.setFont(new Font("Arial", Font.BOLD, 13));
                tf.setForeground(EstiloB26.AMBAR);
                tf.setCaretColor(EstiloB26.AMBAR);
                tf.setPreferredSize(new Dimension(94, 28));
                tf.setToolTipText("Mueve la barra o escribe el número y pulsa Intro (de " + m.texto(m.min) + " a " + m.texto(m.max) + ")");
                EstiloB26.campo(tf);
                JTextField campo = tf;
                tf.addActionListener(x -> mandarEscrito());
                tf.addFocusListener(new FocusAdapter() {
                    @Override public void focusGained(FocusEvent x) { campo.selectAll(); }
                    @Override public void focusLost(FocusEvent x) { if (!x.isTemporary()) mandarEscrito(); }
                });
                mando.add(sl, BorderLayout.CENTER);
                mando.add(tf, BorderLayout.EAST);
            }
            barra = sl;
            numero = tf;
            lista = cb;
            add(mando, c);
            deFabrica.setFont(new Font("Arial", Font.PLAIN, 12));
            deFabrica.setForeground(NOTA);
            deFabrica.setHorizontalAlignment(SwingConstants.RIGHT);
            deFabrica.setPreferredSize(new Dimension(140, 32));
            deFabrica.setMinimumSize(new Dimension(110, 32));
            add(deFabrica, c);
            volver.setPreferredSize(new Dimension(30, 28));
            volver.setMinimumSize(new Dimension(30, 28));
            volver.setMargin(new Insets(0, 0, 0, 0));
            volver.setFocusable(false);
            volver.setBackground(new Color(44, 59, 85));
            volver.setToolTipText("Dejarlo como viene de fábrica" + (m.soloLeer ? "" : ": " + m.texto(m.valorFabrica())));
            volver.addActionListener(x -> cambiar(m, m.valorFabrica()));
            JPanel hueco = new JPanel(new BorderLayout());   // el sitio del botón está siempre: así no bailan las columnas
            hueco.setOpaque(false);
            hueco.setPreferredSize(new Dimension(30, 28));
            hueco.setMinimumSize(new Dimension(30, 28));
            hueco.add(volver);
            c.insets = new Insets(0, 0, 0, 0);
            add(hueco, c);
        }

        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }

        private boolean enLaEmisora;      // 2.62: es el que se está viendo en la pantalla de la emisora
        @Override protected void paintComponent(Graphics g) {
            if (enLaEmisora) {
                g.setColor(new Color(58, 46, 18));
                g.fillRect(0, 0, getWidth(), getHeight());
                g.setColor(EstiloB26.AMBAR);
                g.fillRect(0, 0, 4, getHeight());
            }
            super.paintComponent(g);
        }

        private void ponerNumero(int v) { numero.setText(m.texto(v)); }

        private void mandarBarra() {
            if (barra.getValueIsAdjusting()) { envio.restart(); return; }
            cambiar(m, m.crudo(m.min + barra.getValue() * m.paso));
        }

        /** Lo escrito a mano: se ajusta a lo que admite la emisora. */
        private void mandarEscrito() {
            String v = menus.valor(m.num);
            Integer antes = m.valor(v);
            String t = numero.getText().trim();
            if (v == null || t.equals(m.texto(v))) return;
            java.util.regex.Matcher x = java.util.regex.Pattern.compile("[+\\-−]?\\d+(?:[.,]\\d+)?").matcher(t);
            if (!x.find()) { if (antes == null) numero.setText(v); else ponerNumero(antes); return; }
            double d = Double.parseDouble(x.group().replace('−', '-').replace(',', '.')) * Math.pow(10, m.decimales) / m.factor;
            int n = (int) Math.round((Math.max(m.min, Math.min(m.max, d)) - m.min) / m.paso) * m.paso + m.min;
            ponerNumero(n);
            cambiar(m, m.crudo(n));
        }

        void ponerse(boolean conectada) {
            boolean ahi = conectada && m.num.equals(recienVisto());
            if (ahi != enLaEmisora) { enLaEmisora = ahi; repaint(); }
            String v = menus.valor(m.num);
            Integer n = m.valor(v);
            boolean se = conectada && v != null;   // si dice un valor que no conocemos, se enseña tal cual y se puede poner otro
            poniendo = true;
            try {
                if (m.soloLeer) valorTexto.setText(v == null ? "—" : m.fabrica.isEmpty() && v.matches("\\d{4}") ? "V" + v.substring(0, 2) + "-" + v.substring(2) : m.texto(v));
                if (lista != null) {
                    if (!lista.isPopupVisible()) lista.setSelectedIndex(n == null ? -1 : n);
                    lista.setEnabled(se);
                    lista.setToolTipText(v != null && n == null ? "La emisora dice «" + v + "»" : null);
                }
                if (barra != null) {
                    barra.setEnabled(se);
                    numero.setEnabled(se);
                    if (n != null && !barra.getValueIsAdjusting() && !envio.isRunning()) {
                        barra.putClientProperty("tocado", Boolean.TRUE);
                        barra.setValue((n - m.min) / m.paso);
                        if (!numero.hasFocus() || numero.getText().isBlank()) ponerNumero(n);
                    }
                    if (n == null && !numero.hasFocus()) numero.setText(menus.noContesta(m.num) ? "no la dice" : v == null ? "" : v);
                }
            } finally { poniendo = false; }
            boolean cambio = n != null && !m.deFabrica(v);
            Color c = n == null ? NOTA : cambio ? EstiloB26.AMBAR : EstiloB26.TEXTO;   // en ámbar, lo que no está como viene de fábrica
            if (numero != null) numero.setForeground(c);
            if (lista != null) lista.setForeground(c);
            String fab = cambio ? "de fábrica: " + m.texto(m.valorFabrica()) : "";
            boolean corta = deFabrica.getFontMetrics(deFabrica.getFont()).stringWidth(fab) <= 138;
            deFabrica.setText(corta ? fab : "<html><div style='text-align:right'>de fábrica:<br>" + m.texto(m.valorFabrica()) + "</div></html>");
            deFabrica.setToolTipText(cambio ? fab : null);
            volver.setVisible(cambio && !m.soloLeer);
            volver.setEnabled(se);
        }
    }

    /** Estrella de favoritos: dibujada (en algunos Windows la letra ★ no sale). */
    private final class Estrella extends JComponent {
        private final String num;
        private boolean encima;
        Estrella(String num) {
            this.num = num;
            setPreferredSize(new Dimension(22, 22));
            setMinimumSize(getPreferredSize());
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText("Favorito: lo tendrás a mano en «Favoritos»");
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { encima = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { encima = false; repaint(); }
                @Override public void mousePressed(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) return;
                    if (!favoritos.remove(num)) favoritos.add(num);
                    LibroGuardiaUI.ConfigApp.put("MENUS_FAVORITOS_" + clave, favoritos.isEmpty() ? "-" : String.join(",", favoritos));
                    repaint();
                    refrescar();
                }
            });
        }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            java.awt.geom.Path2D.Double p = new java.awt.geom.Path2D.Double();
            for (int i = 0; i < 10; i++) {
                double r = i % 2 == 0 ? 8.6 : 3.7, a = -Math.PI / 2 + i * Math.PI / 5, x = 11 + r * Math.cos(a), y = 11.6 + r * Math.sin(a);
                if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
            }
            p.closePath();
            boolean si = favoritos.contains(num);
            g.setColor(si ? EstiloB26.AMBAR : encima ? new Color(150, 170, 200) : new Color(84, 101, 134));
            if (si) g.fill(p); else { g.setStroke(new BasicStroke(1.4f)); g.draw(p); }
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ copias
    static File carpetaCopias() { return new File(System.getProperty("user.home"), "Documents" + File.separator + CarpetaDatos.NOMBRE + File.separator + "copias_emisora"); }
    private String prefijo() { return "menus_" + emisora.replaceAll("[^\\p{L}\\p{N}-]+", "_") + "_"; }

    private List<File> copias() {
        File[] l = carpetaCopias().listFiles((d, n) -> n.startsWith(prefijo()) && n.endsWith(".txt"));
        List<File> r = new ArrayList<>(l == null ? List.of() : Arrays.asList(l));
        r.sort(Comparator.comparing(File::getName).reversed());
        return r;
    }
    private File ultimaCopia() { List<File> l = copias(); return l.isEmpty() ? null : l.get(0); }

    private static LocalDateTime fechaDe(File f) {
        java.util.regex.Matcher x = java.util.regex.Pattern.compile("(\\d{4}-\\d{2}-\\d{2}_\\d{6})").matcher(f.getName());
        try { if (x.find()) return LocalDateTime.parse(x.group(1), EN_NOMBRE); } catch (Exception ignored) { }
        return LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(f.lastModified()), java.time.ZoneId.systemDefault());
    }

    private void guardar(boolean sola) {
        LocalDateTime ya = LocalDateTime.now();
        StringBuilder sb = new StringBuilder("# Bitácora 26 · menús de la emisora " + emisora + " (" + tabla.emisora + ")\r\n# Copia del " + ya.format(FECHA)
                + (sola ? " (la primera, hecha sola)" : "") + "\r\n");
        int n = 0;
        for (MenusEmisora.Menu m : tabla.todos) {
            String v = menus.valor(m.num);
            if (m.valor(v) == null) continue;
            sb.append(m.num).append('=').append(v.trim()).append("\t").append(m.yaesu).append("\t").append(m.nombre).append(": ").append(m.texto(v)).append("\r\n");
            n++;
        }
        try {
            File d = carpetaCopias();
            d.mkdirs();
            java.nio.file.Files.write(new File(d, prefijo() + ya.format(EN_NOMBRE) + ".txt").toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
            decir((sola ? "Primera copia guardada sola" : "Copia guardada") + ": " + n + " menús, " + ya.format(FECHA), VERDE_CLARO);
        } catch (Exception ex) {
            decir("No se ha podido guardar la copia: " + ex.getMessage(), NARANJA);
        }
        refrescar();
    }

    /** Lo que dice una copia: menú → valor. Lo que no se entienda (o no se pueda cambiar) se deja fuera. */
    static Map<String, String> leerCopia(File f, MenusEmisora.Tabla tabla) throws Exception {
        Map<String, String> r = new LinkedHashMap<>();
        for (String l : new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).split("\\R")) {
            java.util.regex.Matcher x = java.util.regex.Pattern.compile("^(\\d{" + tabla.cifras + "})=([+-]?\\d+)(\\s.*)?$").matcher(l);
            if (!x.matches()) continue;
            MenusEmisora.Menu m = tabla.de(x.group(1));
            if (m != null && !m.soloLeer && m.valor(x.group(2)) != null) r.put(m.num, x.group(2));
        }
        return r;
    }

    private Map<String, String> diferencias(Map<String, String> copia) {
        Map<String, String> r = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : copia.entrySet()) {
            MenusEmisora.Menu m = tabla.de(e.getKey());
            Integer ahora = m.valor(menus.valor(m.num));
            if (ahora != null && !ahora.equals(m.valor(e.getValue()))) r.put(e.getKey(), e.getValue());
        }
        return r;
    }

    private void recuperar() {
        List<File> l = copias();
        DefaultListModel<Object> mod = new DefaultListModel<>();
        for (File f : l) mod.addElement(f);
        JList<Object> lista = new JList<>(mod);
        lista.setBackground(EstiloB26.CAMPO);
        lista.setFixedCellHeight(26);
        lista.setCellRenderer((x, v, i, sel, foco) -> {
            JLabel t = new JLabel(fechaDe((File) v).format(FECHA));
            t.setOpaque(true);
            t.setBackground(sel ? EstiloB26.AMBAR : EstiloB26.CAMPO);
            t.setForeground(sel ? EstiloB26.OSCURO : EstiloB26.TEXTO);
            t.setFont(new Font("Arial", Font.BOLD, 13));
            t.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));
            return t;
        });
        JTextArea que = new JTextArea();
        que.setEditable(false);
        que.setBackground(EstiloB26.CAMPO);
        que.setForeground(EstiloB26.TEXTO);
        que.setFont(new Font("Arial", Font.PLAIN, 13));
        que.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        JScrollPane sl = new JScrollPane(lista), sq = new JScrollPane(que);
        EstiloB26.marco(sl);
        EstiloB26.marco(sq);
        sl.setPreferredSize(new Dimension(180, 260));
        sq.setPreferredSize(new Dimension(430, 260));
        JLabel titulo = new JLabel(" ");
        titulo.setFont(new Font("Arial", Font.BOLD, 13));
        titulo.setForeground(EstiloB26.AMBAR);
        JButton otro = new JButton("Elegir otro archivo…");
        JPanel der = new JPanel(new BorderLayout(0, 6));
        der.setOpaque(false);
        der.add(titulo, BorderLayout.NORTH);
        der.add(sq, BorderLayout.CENTER);
        JPanel izq = new JPanel(new BorderLayout(0, 6));
        izq.setOpaque(false);
        JLabel tc = new JLabel("Copias guardadas");
        tc.setFont(new Font("Arial", Font.BOLD, 13));
        tc.setForeground(EstiloB26.AMBAR);
        izq.add(tc, BorderLayout.NORTH);
        izq.add(sl, BorderLayout.CENTER);
        izq.add(otro, BorderLayout.SOUTH);
        JPanel cuerpo = new JPanel(new BorderLayout(12, 0));
        cuerpo.setOpaque(false);
        cuerpo.add(izq, BorderLayout.WEST);
        cuerpo.add(der, BorderLayout.CENTER);

        JDialog d = new JDialog(this, "Recuperar una copia de los menús", true);
        JButton cancelar = new JButton("Cancelar"), ya = new JButton("Recuperar");
        ya.putClientProperty(EstiloB26.PRINCIPAL, Boolean.TRUE);
        ya.setEnabled(false);
        Map<String, String> cambios = new LinkedHashMap<>();
        Runnable ver = () -> {
            cambios.clear();
            que.setText("");
            File f = (File) lista.getSelectedValue();
            if (f == null) { titulo.setText(mod.isEmpty() ? "No hay ninguna copia" : " "); ya.setEnabled(false); return; }
            try {
                Map<String, String> copia = leerCopia(f, tabla);
                if (copia.isEmpty()) { titulo.setText("Ese archivo no es una copia de los menús"); ya.setEnabled(false); return; }
                cambios.putAll(diferencias(copia));
                titulo.setText(cambios.isEmpty() ? "La emisora ya está igual que en esa copia" : cambios.size() == 1 ? "Va a cambiar un menú:" : "Van a cambiar " + cambios.size() + " menús:");
                StringBuilder sb = new StringBuilder();
                for (Map.Entry<String, String> e : cambios.entrySet()) {
                    MenusEmisora.Menu m = tabla.de(e.getKey());
                    sb.append(sinNumero() ? cual(m) : m.numero() + "  " + m.nombre).append(":  ").append(m.texto(menus.valor(m.num))).append("  →  ").append(m.texto(e.getValue())).append('\n');
                }
                que.setText(sb.toString().stripTrailing());
                que.setCaretPosition(0);
                ya.setText(cambios.isEmpty() ? "Recuperar" : cambios.size() == 1 ? "Recuperar 1 menú" : "Recuperar " + cambios.size() + " menús");
                ya.setEnabled(!cambios.isEmpty());
            } catch (Exception ex) { titulo.setText("No se puede leer: " + ex.getMessage()); ya.setEnabled(false); }
        };
        lista.addListSelectionListener(x -> { if (!x.getValueIsAdjusting()) ver.run(); });
        otro.addActionListener(x -> {
            JFileChooser fc = new JFileChooser(carpetaCopias().isDirectory() ? carpetaCopias() : null);
            fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Copias de los menús (.txt)", "txt"));
            if (fc.showOpenDialog(d) != JFileChooser.APPROVE_OPTION) return;
            if (!mod.contains(fc.getSelectedFile())) mod.add(0, fc.getSelectedFile());
            lista.setSelectedValue(fc.getSelectedFile(), true);
        });
        cancelar.addActionListener(x -> d.dispose());
        ya.addActionListener(x -> { d.dispose(); poner(cambios); });
        JPanel bs = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        bs.setOpaque(false);
        bs.add(cancelar);
        bs.add(ya);
        JPanel todo = new JPanel(new BorderLayout(0, 12));
        todo.setBackground(EstiloB26.FONDO);
        todo.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        todo.add(cuerpo, BorderLayout.CENTER);
        todo.add(bs, BorderLayout.SOUTH);
        d.setContentPane(todo);
        d.getRootPane().registerKeyboardAction(x -> d.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        d.pack();
        d.setLocationRelativeTo(this);
        if (!mod.isEmpty()) lista.setSelectedIndex(0);
        ver.run();
        d.setVisible(true);
    }

    /** Pone esos menús, de uno en uno: el siguiente, cuando la emisora ha confirmado el anterior. */
    private void poner(Map<String, String> cambios) {
        Deque<Map.Entry<String, String>> quedan = new ArrayDeque<>(new LinkedHashMap<>(cambios).entrySet());
        int total = quedan.size();
        List<String> mal = new ArrayList<>();
        String[] puesto = {null, null};
        javax.swing.Timer t = new javax.swing.Timer(60, null);      // la TS-870 tarda más: hay que ver que no conteste «?;» (MenusEmisora.enCamino)
        t.addActionListener(x -> {
            if (!isDisplayable()) { t.stop(); return; }
            if (!cat.catConectado()) { t.stop(); decir("Se ha cortado la conexión: quedaban " + (quedan.size() + (puesto[0] == null ? 0 : 1)) + " menús por poner", NARANJA); refrescar(); return; }
            if (cat.transmitiendoAhora()) return;
            if (puesto[0] != null) {
                if (menus.enCamino(puesto[0])) return;   // aún no ha contestado
                MenusEmisora.Menu m = tabla.de(puesto[0]);
                if (!Objects.equals(m.valor(puesto[1]), m.valor(menus.valor(m.num)))) mal.add(cual(m));
                menus.noAceptados.remove(m.num);
                puesto[0] = null;
            }
            Map.Entry<String, String> e = quedan.poll();
            if (e == null) {
                t.stop();
                if (mal.isEmpty()) decir("Copia recuperada: " + total + (total == 1 ? " menú" : " menús"), VERDE_CLARO);
                else decir("Recuperados " + (total - mal.size()) + " de " + total + ". La emisora no ha aceptado: " + String.join(", ", mal), NARANJA);
                refrescar();
                return;
            }
            puesto[0] = e.getKey();
            puesto[1] = e.getValue();
            if (!menus.cambiar(cat, tabla.de(e.getKey()), e.getValue())) { mal.add(cual(tabla.de(e.getKey()))); puesto[0] = null; }
            decir("Recuperando… " + (total - quedan.size()) + " de " + total, EstiloB26.AMBAR);
            refrescar();
        });
        t.start();
    }
}
