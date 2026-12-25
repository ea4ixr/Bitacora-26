// 2.49: ventana «Ajustes de un toque» y el menú del botón «Ajustes» de la pantalla principal.
import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import javax.swing.*;

final class VentanaAjustes extends JDialog {
    private static VentanaAjustes abierta;
    private static final Color VERDE_CLARO = new Color(75, 227, 106), NARANJA = new Color(255, 170, 90), APAGADO = new Color(127, 145, 174), CLARO = new Color(230, 238, 252);
    private static final int MAXIMO = 15;

    private final ControlEmisora cat;
    private final String emisora;
    private final List<Ajustes.Ajuste> lista;
    private Ajustes.Ajuste elegido;

    private final PantallaVfo.Cifras cifras = new PantallaVfo.Cifras();
    private final JPanel fichas = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4)), botones = new JPanel(new GridLayout(0, 5, 10, 8)), cosas = new JPanel(new GridLayout(0, 2, 34, 0));
    private final JLabel titulo = new JLabel(), estado = new JLabel(" ");
    private final javax.swing.Timer repaso;

    /** Los dos botones de la pantalla principal. */
    static void preparar(LibroGuardiaUI app, JButton memorias, JButton ajustes) {
        memorias.setToolTipText("Tus frecuencias, con su nombre: con un clic la emisora va a ellas");
        memorias.addActionListener(e -> Memorias.abrir(app));
        ajustes.setToolTipText("Ajustes de un toque: frecuencia, modo, potencia, filtro, micrófono… a la vez");
        ajustes.setIcon(ControlEmisora.FLECHA_ABAJO);
        ajustes.setHorizontalTextPosition(SwingConstants.LEFT);
        ajustes.setIconTextGap(6);
        ajustes.addActionListener(e -> menu(app, ajustes));
    }

    /** El menú del botón «Ajustes»: los ajustes, a un toque, y al final la ventana para prepararlos. */
    static void menu(LibroGuardiaUI app, JComponent boton) {
        ControlEmisora cat = app.cat;
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        JPopupMenu m = new JPopupMenu();
        if (e != null) for (Ajustes.Ajuste a : Ajustes.leer(e)) {
            JMenuItem i = new JMenuItem(a.nombre);
            i.setFont(new Font("Arial", Font.BOLD, 14));
            i.setToolTipText(resumen(a));
            i.addActionListener(x -> Ajustes.poner(cat, a, t -> cat.decirEstado(t, true), t -> cat.decirEstado(t, false)));
            m.add(i);
        }
        if (m.getComponentCount() > 0) m.addSeparator();
        JMenuItem editar = new JMenuItem("Preparar los ajustes…");
        editar.addActionListener(x -> abrir(app));
        m.add(editar);
        if (e != null && FiltrosBanda.vale(e.modelo)) {
            JCheckBoxMenuItem f = new JCheckBoxMenuItem("Recordar los filtros de cada banda", FiltrosBanda.encendido());
            f.setToolTipText("La FT-891 cambia el WIDTH y otros filtros al cambiar de banda: Bitácora 26 los vuelve a poner como los dejaste");
            f.addActionListener(x -> LibroGuardiaUI.ConfigApp.put(FiltrosBanda.CLAVE, f.isSelected() ? "SI" : "NO"));
            m.add(f);
        }
        m.show(boton, 0, boton.getHeight() + 2);
    }

    private static String resumen(Ajustes.Ajuste a) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Ajustes.Cosa> c : a.cosas.entrySet()) if (c.getValue().si) sb.append(sb.isEmpty() ? "" : " · ").append(c.getKey().equals("FREC") || c.getKey().equals("MODO") ? "" : Ajustes.nombreDe(c.getKey()) + " ").append(c.getValue().texto);
        return sb.isEmpty() ? "Este ajuste no pone nada todavía" : sb.toString();
    }

    static void abrir(LibroGuardiaUI app) {
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        if (e == null) { app.cat.abrirDialogoEmisoras(); return; }
        if (abierta != null && abierta.isDisplayable()) {
            if (abierta.emisora.equals(e.nombre)) { abierta.setVisible(true); abierta.toFront(); return; }
            abierta.dispose();
        }
        abierta = new VentanaAjustes(app, e);
        abierta.setVisible(true);
    }

    private VentanaAjustes(LibroGuardiaUI app, ControlEmisora.EmisoraConfig e) {
        super(app, "Ajustes de un toque · " + e.nombre, false);
        cat = app.cat;
        emisora = e.nombre;
        lista = Ajustes.leer(e);
        elegido = lista.isEmpty() ? null : lista.get(0);

        JPanel todo = new JPanel(new BorderLayout(0, 12));
        todo.setBackground(EstiloB26.FONDO);
        todo.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));

        // Cómo está ahora la emisora
        JPanel ahora = new JPanel(new BorderLayout(18, 0));
        ahora.setBackground(new Color(11, 16, 24));
        ahora.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(70, 90, 120)), BorderFactory.createEmptyBorder(8, 14, 8, 10)));
        cifras.setFont(new Font("Consolas", Font.BOLD, 34));
        cifras.setForeground(EstiloB26.AMBAR);
        cifras.setPreferredSize(new Dimension(230, 44));
        fichas.setOpaque(false);
        ahora.add(cifras, BorderLayout.WEST);
        ahora.add(fichas, BorderLayout.CENTER);
        ahora.setPreferredSize(new Dimension(790, 76));

        botones.setOpaque(false);
        JPanel arriba = new JPanel(new BorderLayout(0, 12));
        arriba.setOpaque(false);
        arriba.add(ahora, BorderLayout.NORTH);
        arriba.add(botones, BorderLayout.CENTER);
        todo.add(arriba, BorderLayout.NORTH);

        // Qué pone el elegido
        JPanel que = new JPanel(new BorderLayout(0, 6));
        que.setOpaque(false);
        que.setBorder(new EstiloB26.Recuadro(null));
        titulo.setFont(new Font("Arial", Font.BOLD, 14));
        titulo.setForeground(EstiloB26.AMBAR);
        JPanel iconos = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        iconos.setOpaque(false);
        iconos.add(icono(EstiloB26.Dibujo.LAPIZ, "Cambiarle el nombre", x -> renombrar()));
        iconos.add(icono(EstiloB26.Dibujo.PAPELERA, "Borrar este ajuste", x -> borrar()));
        JPanel cab = new JPanel(new BorderLayout());
        cab.setOpaque(false);
        cab.add(titulo, BorderLayout.CENTER);
        cab.add(iconos, BorderLayout.EAST);
        que.add(cab, BorderLayout.NORTH);
        cosas.setOpaque(false);
        JPanel pegado = new JPanel(new BorderLayout());
        pegado.setOpaque(false);
        pegado.add(cosas, BorderLayout.NORTH);
        que.add(pegado, BorderLayout.CENTER);
        JLabel nota = new JLabel("Lo que no lleva marca se queda como esté en la emisora." + (ControlEmisora.esIcom(e.modelo) ? " De una Icom solo se sabe lo que muevas desde aquí." : ""));
        nota.setFont(new Font("Arial", Font.PLAIN, 13));
        nota.setForeground(EstiloB26.NOTA);
        que.add(nota, BorderLayout.SOUTH);
        todo.add(que, BorderLayout.CENTER);

        estado.setFont(new Font("Arial", Font.BOLD, 13));
        JButton copiar = new JButton("Copiar cómo está ahora"), cerrar = new JButton("Cerrar"), guardar = new JButton("Guardar");
        copiar.setToolTipText("Apunta en este ajuste lo que tiene puesto ahora mismo la emisora");
        copiar.addActionListener(x -> copiar());
        cerrar.addActionListener(x -> dispose());
        guardar.putClientProperty(EstiloB26.PRINCIPAL, Boolean.TRUE);
        guardar.addActionListener(x -> { guardar(); decir("Guardado", VERDE_CLARO); });
        JPanel bs = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        bs.setOpaque(false);
        bs.add(copiar);
        bs.add(cerrar);
        bs.add(guardar);
        JPanel abajo = new JPanel(new BorderLayout(10, 0));
        abajo.setOpaque(false);
        abajo.add(estado, BorderLayout.CENTER);
        abajo.add(bs, BorderLayout.EAST);
        todo.add(abajo, BorderLayout.SOUTH);
        setContentPane(todo);
        getRootPane().registerKeyboardAction(x -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setResizable(false);

        montarBotones();
        montarCosas();
        repaso = new javax.swing.Timer(700, x -> enseñarAhora());
        repaso.start();
        cat.leerMandosSiempre(true);
        enseñarAhora();
        pack();
        setLocationRelativeTo(app);
    }

    @Override public void dispose() {
        if (repaso != null) repaso.stop();
        cat.leerMandosSiempre(false);
        guardar();
        if (abierta == this) abierta = null;
        super.dispose();
    }

    static JButton icono(EstiloB26.Dibujo d, String ayuda, ActionListener al) {
        JButton b = new JButton(new EstiloB26.Icono(d, d == EstiloB26.Dibujo.PAPELERA ? new Color(255, 160, 150) : new Color(205, 220, 245)));
        b.setBackground(new Color(44, 59, 85));
        b.setMargin(new Insets(3, 6, 3, 6));
        b.setFocusable(false);
        b.setToolTipText(ayuda);
        b.addActionListener(al);
        return b;
    }

    private void guardar() { Ajustes.guardar(emisora, lista); }
    private void decir(String t, Color c) { estado.setText(t); estado.setForeground(c); estado.setToolTipText(t); }

    // ------------------------------------------------------------------ arriba: cómo está ahora
    private void enseñarAhora() {
        LinkedHashMap<String, Ajustes.Cosa> a = Ajustes.ahora(cat);
        cifras.poner(cat.dialParaCq());
        fichas.removeAll();
        for (Map.Entry<String, Ajustes.Cosa> c : a.entrySet()) {
            String k = c.getKey(), t = c.getValue().texto;
            if (k.equals("FREC") || t.isEmpty() || t.equals("—")) continue;
            String antes = switch (k) { case "MODO", "POT", "FIL" -> ""; case "MIC" -> "MIC "; case "PROC" -> "PROC "; case "EQ" -> "EQ "; case "NR" -> "N.R. "; case "NB" -> "NB "; case "AGC" -> "AGC "; case "PRE" -> t.equals("IPO") || t.startsWith("AMP") || t.startsWith("AIP") ? "" : "PRE "; case "ATT" -> "ATT "; default -> "DNF "; };
            if ((t.equals("NO") || t.equals("AIP NO")) && !k.equals("PROC") && !k.equals("NR")) continue;      // lo apagado, solo lo importante
            fichas.add(new Ficha(antes + t, k.equals("MODO")));
        }
        fichas.revalidate();
        fichas.repaint();
        if (!cat.catConectado() && estado.getText().isBlank()) decir("Conecta la emisora (Conectar CAT) para usarlos y para copiar cómo está", NARANJA);
        else if (cat.catConectado() && estado.getText().startsWith("Conecta la emisora")) decir(" ", VERDE_CLARO);
    }

    private static final class Ficha extends JLabel {
        private final boolean roja;
        Ficha(String t, boolean roja) {
            super(t);
            this.roja = roja;
            setFont(new Font("Arial", Font.BOLD, 12));
            setForeground(roja ? new Color(255, 217, 212) : EstiloB26.TEXTO);
            setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(roja ? new Color(255, 90, 74) : new Color(70, 90, 120));
            g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 9, 9);
            g.dispose();
            super.paintComponent(g0);
        }
    }

    // ------------------------------------------------------------------ los botones de los ajustes
    private void montarBotones() {
        botones.removeAll();
        ButtonGroup g = new ButtonGroup();
        for (Ajustes.Ajuste a : lista) {
            JToggleButton b = new JToggleButton(a.nombre, a == elegido);
            b.setUI(new ControlEmisora.BotonEmisoraUI());
            b.setFont(new Font("Arial", Font.BOLD, a.nombre.length() > 13 ? 12 : a.nombre.length() > 10 ? 13 : 17));
            b.setMargin(new Insets(2, 2, 2, 2));
            b.setPreferredSize(new Dimension(148, 48));
            b.setFocusable(false);
            b.setToolTipText("Pone la emisora así: " + resumen(a));
            b.addActionListener(x -> {
                elegido = a;
                montarCosas();
                if (cat.catConectado()) { decir("Poniendo «" + a.nombre + "»…", EstiloB26.AMBAR); Ajustes.poner(cat, a, t -> decir(t, VERDE_CLARO), t -> decir(t, NARANJA)); }
            });
            g.add(b);
            botones.add(b);
        }
        if (lista.size() < MAXIMO) {
            JButton n = new JButton("+ Nuevo") {
                @Override protected void paintBorder(Graphics g0) {
                    Graphics2D g2 = (Graphics2D) g0.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(new Color(143, 166, 200));
                    g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1, new float[]{5, 5}, 0));
                    g2.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 10, 10);
                    g2.dispose();
                }
            };
            n.setUI(new javax.swing.plaf.basic.BasicButtonUI());
            n.setFont(new Font("Arial", Font.BOLD, 14));
            n.setForeground(CLARO);
            n.setContentAreaFilled(false);
            n.setOpaque(false);
            n.setFocusable(false);
            n.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            n.addActionListener(x -> nuevo());
            botones.add(n);
        }
        botones.revalidate();
        botones.repaint();
    }

    private void montarCosas() {
        cosas.removeAll();
        titulo.setText(elegido == null ? "Pulsa «+ Nuevo» para hacer un ajuste" : "Qué pone «" + elegido.nombre + "»");
        if (elegido != null) {
            LinkedHashMap<String, Ajustes.Cosa> hay = Ajustes.ahora(cat);
            for (String[] c : Ajustes.COSAS) {
                Ajustes.Cosa k = elegido.cosas.get(c[0]);
                if (k == null && !hay.containsKey(c[0]) && !c[0].equals("FREC") && !c[0].equals("MODO")) continue;      // esta emisora no lo tiene
                cosas.add(fila(c[0], c[1], k));
            }
        }
        cosas.revalidate();
        cosas.repaint();
        if (isDisplayable() && isVisible()) { Dimension d = getPreferredSize(); if (d.height > getHeight()) pack(); }
    }

    private JComponent fila(String clave, String nombre, Ajustes.Cosa k) {
        JPanel f = new JPanel(new BorderLayout(10, 0));
        f.setOpaque(false);
        f.setPreferredSize(new Dimension(350, 34));
        f.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(43, 57, 80)));
        boolean si = k != null && k.si, tiene = k != null && !k.mandos.isEmpty();
        JCheckBox c = new JCheckBox(nombre, si);
        c.setOpaque(false);
        c.setFocusable(false);
        c.setFont(new Font("Arial", Font.BOLD, 13));
        c.setForeground(si ? CLARO : EstiloB26.NOTA);
        JLabel v = new JLabel(tiene ? k.texto : "—", SwingConstants.RIGHT);
        v.setFont(new Font("Arial", Font.BOLD, 13));
        v.setForeground(si ? EstiloB26.AMBAR : APAGADO);
        v.setToolTipText(tiene ? k.texto : "Todavía no lo sabe: pulsa «Copiar cómo está ahora»");
        c.addActionListener(x -> {
            Ajustes.Cosa q = elegido.cosas.get(clave);
            if (q == null || q.mandos.isEmpty()) {      // aún no se ha copiado: se coge lo que tiene ahora la emisora
                Ajustes.Cosa a = Ajustes.ahora(cat).get(clave);
                if (a == null) { c.setSelected(false); decir("Conecta la emisora para copiar su " + nombre.toLowerCase(Locale.ROOT), NARANJA); return; }
                elegido.cosas.put(clave, q = a);
            }
            q.si = c.isSelected();
            ordenar();
            guardar();
            montarCosas();
        });
        f.add(c, BorderLayout.CENTER);
        f.add(v, BorderLayout.EAST);
        return f;
    }

    /** Siempre en el orden de la lista (primero la frecuencia y el modo). */
    private void ordenar() {
        LinkedHashMap<String, Ajustes.Cosa> o = new LinkedHashMap<>();
        for (String[] c : Ajustes.COSAS) if (elegido.cosas.containsKey(c[0])) o.put(c[0], elegido.cosas.get(c[0]));
        elegido.cosas.clear();
        elegido.cosas.putAll(o);
    }

    /** Coge lo que tiene ahora la emisora. Las marcas se quedan como estaban; lo que se copia por primera vez sale marcado. */
    private void copiar() {
        if (elegido == null) { nuevo(); return; }
        if (!cat.catConectado()) { decir("Conecta la emisora (Conectar CAT) para copiar cómo está", NARANJA); return; }
        if (cat.leyendoMandos()) {      // recién abierta: que antes lea todos los mandos
            decir("Leyendo la emisora…", EstiloB26.AMBAR);
            javax.swing.Timer t = new javax.swing.Timer(250, null);
            long desde = System.currentTimeMillis();
            t.addActionListener(x -> {
                if (cat.leyendoMandos() && System.currentTimeMillis() - desde < 15_000) return;
                t.stop();
                if (isDisplayable()) copiarYa();
            });
            t.start();
            return;
        }
        copiarYa();
    }

    private void copiarYa() {
        for (Map.Entry<String, Ajustes.Cosa> e : Ajustes.ahora(cat).entrySet()) {
            Ajustes.Cosa antes = elegido.cosas.get(e.getKey());
            e.getValue().si = antes == null || antes.mandos.isEmpty() || antes.si;
            elegido.cosas.put(e.getKey(), e.getValue());
        }
        ordenar();
        guardar();
        montarBotones();
        montarCosas();
        decir("«" + elegido.nombre + "» copia lo que tiene ahora la emisora", VERDE_CLARO);
    }

    private String pedirNombre(String titulo, String ahora) {
        Object r = JOptionPane.showInputDialog(this, "Nombre del ajuste:", titulo, JOptionPane.PLAIN_MESSAGE, null, null, ahora);
        if (r == null) return null;
        String n = r.toString().trim().toUpperCase();
        if (n.length() > 16) n = n.substring(0, 16).trim();
        if (n.isEmpty()) return null;
        for (Ajustes.Ajuste a : lista) if (a.nombre.equals(n) && !n.equals(ahora)) { decir("Ya tienes un ajuste con ese nombre", NARANJA); return null; }
        return n;
    }

    private void nuevo() {
        String n = pedirNombre("Nuevo ajuste", "");
        if (n == null) return;
        elegido = new Ajustes.Ajuste(n);
        for (Map.Entry<String, Ajustes.Cosa> e : Ajustes.ahora(cat).entrySet()) { e.getValue().si = true; elegido.cosas.put(e.getKey(), e.getValue()); }
        lista.add(elegido);
        guardar();
        montarBotones();
        montarCosas();
        decir(cat.catConectado() ? "Nuevo ajuste, con lo que tiene ahora la emisora" : "Nuevo ajuste, con la frecuencia y el modo de la pantalla", VERDE_CLARO);
        pack();
    }

    private void renombrar() {
        if (elegido == null) return;
        String n = pedirNombre("Cambiar el nombre", elegido.nombre);
        if (n == null || n.equals(elegido.nombre)) return;
        elegido.nombre = n;
        guardar();
        montarBotones();
        montarCosas();
    }

    private void borrar() {
        if (elegido == null) return;
        Object[] op = {"Sí, borrarlo", "No"};
        if (JOptionPane.showOptionDialog(this, "¿Borro el ajuste «" + elegido.nombre + "»?", "Borrar un ajuste", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[1]) != 0) return;
        lista.remove(elegido);
        elegido = lista.isEmpty() ? null : lista.get(0);
        guardar();
        montarBotones();
        montarCosas();
        decir("Borrado", VERDE_CLARO);
        pack();
    }
}
