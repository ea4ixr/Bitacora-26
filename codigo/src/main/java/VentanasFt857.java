// 2.57: los menús y las memorias que la FT-857 y la 897 llevan dentro (pedido por Javier, 27-dic-2026). Solo se leen.
import java.awt.*;
import java.text.Normalizer;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;

final class VentanasFt857 {
    private VentanasFt857() { }
    private static final Color VERDE_CLARO = new Color(75, 227, 106), NARANJA = new Color(255, 170, 90), CLARO = new Color(230, 238, 252);
    private static Ventana menus, memorias;

    /** ¿Ya está abierta y es de la emisora que está conectada ahora? Se trae delante. */
    private static boolean yaAbierta(Ventana v) {
        if (v == null || !v.isDisplayable()) return false;
        if (v.rig != RigDirecto.actual) { v.dispose(); return false; }
        v.setVisible(true);
        v.toFront();
        return true;
    }
    static void menus(LibroGuardiaUI app) {
        if (yaAbierta(menus)) return;
        RigDirecto r = laDeAhora(app);
        if (r == null) return;
        menus = new Menus(app, r);
        menus.setVisible(true);
    }
    static void memorias(LibroGuardiaUI app) {
        if (yaAbierta(memorias)) return;
        RigDirecto r = laDeAhora(app);
        if (r == null) return;
        memorias = new Canales(app, r);
        memorias.setVisible(true);
    }

    private static String corto() { return Memoria857.nombre(ControlEmisora.emisoraActiva().modelo); }
    private static RigDirecto laDeAhora(LibroGuardiaUI app) {
        RigDirecto r = RigDirecto.actual;
        if (r != null && app.cat.catConectado() && r.leeDentro()) return r;
        JOptionPane.showMessageDialog(app, r != null && r.seLee < 0 ? "Esta emisora no deja leer lo que lleva guardado." : "Espera un momento a que la emisora conteste y vuelve a probar.",
                "Leer la emisora", JOptionPane.INFORMATION_MESSAGE);
        return null;
    }
    private static String llano(String t) { return Normalizer.normalize(t, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT); }

    /** Lo que tienen en común: arriba algo, en medio una tabla, y abajo el estado y los botones. */
    private abstract static class Ventana extends JDialog {
        final LibroGuardiaUI app;
        final RigDirecto rig;
        final JTable tabla = new JTable();
        final JLabel estado = new JLabel(" ");
        final JPanel botones = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        volatile boolean cerrada = false;

        Ventana(LibroGuardiaUI app, RigDirecto rig, String titulo, JComponent arriba, String nota, Dimension d) {
            super(app, titulo, false);
            this.app = app;
            this.rig = rig;
            JPanel todo = new JPanel(new BorderLayout(0, 10));
            todo.setBackground(EstiloB26.FONDO);
            todo.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
            if (arriba != null) todo.add(arriba, BorderLayout.NORTH);
            tabla.setFillsViewportHeight(true);
            tabla.setFont(new Font("Arial", Font.PLAIN, 13));
            tabla.setBackground(new Color(17, 24, 36));
            tabla.setForeground(CLARO);
            tabla.getTableHeader().setReorderingAllowed(false);
            JScrollPane sp = new JScrollPane(tabla);
            sp.setPreferredSize(d);
            todo.add(sp, BorderLayout.CENTER);
            JLabel n = new JLabel("<html><div style='width:" + (d.width * 3 / 4 - 20) + "px'>" + nota + "</div></html>");
            n.setFont(new Font("Arial", Font.PLAIN, 12));
            n.setForeground(new Color(143, 166, 200));
            estado.setFont(new Font("Arial", Font.BOLD, 13));
            botones.setOpaque(false);
            JPanel fila = new JPanel(new BorderLayout(10, 0)), abajo = new JPanel(new BorderLayout(0, 10));
            fila.setOpaque(false);
            abajo.setOpaque(false);
            fila.add(estado, BorderLayout.CENTER);
            fila.add(botones, BorderLayout.EAST);
            abajo.add(n, BorderLayout.NORTH);
            abajo.add(fila, BorderLayout.SOUTH);
            todo.add(abajo, BorderLayout.SOUTH);
            setContentPane(todo);
            setDefaultCloseOperation(DISPOSE_ON_CLOSE);
            addWindowListener(new java.awt.event.WindowAdapter() { @Override public void windowClosed(java.awt.event.WindowEvent e) { cerrada = true; } });
        }
        final void lista() {
            pack();
            Rectangle s = getGraphicsConfiguration().getBounds();
            setSize(Math.min(getWidth(), s.width - 40), Math.min(getHeight(), EstiloB26.altoPantalla() - 40));
            setLocationRelativeTo(app);
        }
        JButton boton(String t, boolean principal, Runnable r) {
            JButton b = new JButton(t);
            if (principal) b.putClientProperty(EstiloB26.PRINCIPAL, Boolean.TRUE);
            b.addActionListener(e -> r.run());
            botones.add(b);
            return b;
        }
        void decir(String t, Color c) { SwingUtilities.invokeLater(() -> { estado.setText(t); estado.setForeground(c); }); }
        boolean sigue() { return !cerrada && app.cat.catConectado() && RigDirecto.actual == rig; }
        void enMarcha(String nombre, Leer l) {
            Thread t = new Thread(() -> {
                try { l.leer(); } catch (InterruptedException ignored) { }
                catch (RuntimeException ex) { ex.printStackTrace(); decir("No se ha podido leer", NARANJA); }
            }, nombre);
            t.setDaemon(true);
            t.start();
        }
        String porQueNo() { return !sigue() ? "La emisora se ha desconectado" : "La emisora ha dejado de contestar"; }
        interface Leer { void leer() throws InterruptedException; }
    }

    // ------------------------------------------------------------------ los menús
    private static final class Menus extends Ventana {
        private final JTextField buscar;
        private final JButton otra;
        private final AbstractTableModel modelo = new AbstractTableModel() {
            @Override public int getRowCount() { return Memoria857.LISTA.size(); }
            @Override public int getColumnCount() { return 3; }
            @Override public String getColumnName(int c) { return new String[]{"Nº", "Menú", "Puesto"}[c]; }
            @Override public Object getValueAt(int f, int c) {
                Memoria857.Menu m = Memoria857.LISTA.get(f);
                return c == 0 ? String.format("%03d", m.n()) : c == 1 ? m.nombre() + "|" + m.emisora() : m.de(rig.dentro);
            }
        };

        Menus(LibroGuardiaUI app, RigDirecto r) {
            super(app, r, "Menús de la " + corto(), new JPanel(new BorderLayout(10, 0)),
                    (RigDirecto.probada(ControlEmisora.emisoraActiva().modelo) ? "" : "<b>EN PRUEBAS.</b> ") + "Solo se ven. Para cambiar uno, en la emisora: mantén <b>FUNC</b> un segundo, gira <b>SELECT</b> hasta su número, cámbialo con la rueda grande y mantén "
                            + "<b>FUNC</b> un segundo para guardarlo. Con la tecla <b>C</b> un segundo se sale sin guardar.", new Dimension(620, 430));
            JPanel arriba = (JPanel) ((BorderLayout) getContentPane().getLayout()).getLayoutComponent(BorderLayout.NORTH);
            arriba.setOpaque(false);
            JLabel lb = new JLabel("Buscar:");
            lb.setFont(new Font("Arial", Font.BOLD, 13));
            lb.setForeground(EstiloB26.TEXTO);
            buscar = new JTextField();
            buscar.setFont(new Font("Arial", Font.PLAIN, 14));
            buscar.setToolTipText("Por su nombre en castellano, por el que sale en la emisora o por su número");
            arriba.add(lb, BorderLayout.WEST);
            arriba.add(buscar, BorderLayout.CENTER);
            tabla.setModel(modelo);
            tabla.setRowSelectionAllowed(false);
            tabla.getColumnModel().getColumn(0).setMaxWidth(56);
            tabla.getColumnModel().getColumn(1).setPreferredWidth(390);
            tabla.getColumnModel().getColumn(2).setPreferredWidth(170);
            DefaultTableCellRenderer nombre = new DefaultTableCellRenderer() {
                @Override protected void setValue(Object v) {
                    String[] t = String.valueOf(v).split("\\|");
                    setText("<html><nobr>" + t[0] + " &nbsp;<span style='color:#7f95b8;font-size:9px'>" + t[1].replace("&", "&amp;").replace(">", "&gt;") + "</span></nobr></html>");
                }
            }, valor = new DefaultTableCellRenderer() {
                @Override protected void setValue(Object v) { setText(String.valueOf(v)); setForeground("–".equals(v) ? new Color(96, 113, 142) : LibroGuardiaUI.TEMA_AMBAR); setFont(new Font("Arial", Font.BOLD, 13)); setToolTipText(getText()); }
            };
            tabla.getColumnModel().getColumn(1).setCellRenderer(nombre);
            tabla.getColumnModel().getColumn(2).setCellRenderer(valor);
            TableRowSorter<AbstractTableModel> filtro = new TableRowSorter<>(modelo);
            for (int i = 0; i < 3; i++) filtro.setSortable(i, false);
            tabla.setRowSorter(filtro);
            buscar.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                private void ya() {
                    String[] q = llano(buscar.getText()).trim().split(" +");
                    filtro.setRowFilter(new RowFilter<>() {
                        @Override public boolean include(Entry<? extends AbstractTableModel, ? extends Integer> e) {
                            Memoria857.Menu m = Memoria857.LISTA.get(e.getIdentifier());
                            String t = llano(String.format("%03d %d %s %s", m.n(), m.n(), m.nombre(), m.emisora()));
                            for (String x : q) if (!t.contains(x)) return false;
                            return true;
                        }
                    });
                }
                @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { ya(); }
                @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { ya(); }
                @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { ya(); }
            });
            boton("Cerrar", false, this::dispose);
            otra = boton("Volver a leer", true, this::leer);
            lista();
            leer();
        }

        private void leer() {
            otra.setEnabled(false);
            decir("Leyendo la emisora…", CLARO);
            enMarcha("Menus857", () -> {
                boolean bien = rig.leerTrozo(Memoria857.MENUS, Memoria857.MENUS_FIN, this::sigue);
                SwingUtilities.invokeLater(modelo::fireTableDataChanged);
                bien = bien && rig.leerTrozo(Memoria857.TEXTOS, Memoria857.TEXTOS_FIN, this::sigue);
                final boolean ok = bien;
                decir(ok ? "Leídos los 91 menús" : porQueNo(), ok ? VERDE_CLARO : NARANJA);
                SwingUtilities.invokeLater(() -> { modelo.fireTableDataChanged(); otra.setEnabled(true); });
            });
        }
    }

    // ------------------------------------------------------------------ sus memorias
    private static final class Canales extends Ventana {
        private final List<Memoria857.Canal> canales = new ArrayList<>();
        private final Set<Integer> marcadas = new HashSet<>();
        private final JButton anadir;
        private final AbstractTableModel modelo = new AbstractTableModel() {
            @Override public int getRowCount() { return canales.size(); }
            @Override public int getColumnCount() { return 6; }
            @Override public String getColumnName(int c) { return new String[]{"", "Nº", "Nombre", "Frecuencia", "Modo", "Repetidor y subtono"}[c]; }
            @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : String.class; }
            @Override public boolean isCellEditable(int f, int c) { return c == 0; }
            @Override public void setValueAt(Object v, int f, int c) { if (Boolean.TRUE.equals(v)) marcadas.add(canales.get(f).n()); else marcadas.remove(canales.get(f).n()); cuantas(); }
            @Override public Object getValueAt(int f, int c) {
                Memoria857.Canal x = canales.get(f);
                return switch (c) {
                    case 0 -> marcadas.contains(x.n());
                    case 1 -> String.valueOf(x.n());
                    case 2 -> nombre(x);
                    case 3 -> String.format(Locale.GERMANY, "%,d", x.hz());
                    case 4 -> modo(x.modo());
                    default -> x.rep().isEmpty() ? "" : YaesuTodoModo.decir(x.rep());
                };
            }
        };

        Canales(LibroGuardiaUI app, RigDirecto r) {
            super(app, r, "Memorias de la " + corto(), null, (RigDirecto.probada(ControlEmisora.emisoraActiva().modelo) ? "" : "<b>EN PRUEBAS.</b> ") + "Marca las que quieras y se añaden a las <b>Memorias</b> de Bitácora 26. En la emisora no se cambia nada.", new Dimension(620, 330));
            tabla.setModel(modelo);
            int[] an = {34, 42, 170, 120, 60, 190};
            for (int i = 0; i < 6; i++) tabla.getColumnModel().getColumn(i).setPreferredWidth(an[i]);
            tabla.getColumnModel().getColumn(0).setMaxWidth(40);
            tabla.getColumnModel().getColumn(1).setMaxWidth(50);
            boton("Cerrar", false, this::dispose);
            anadir = boton("Añadir a Bitácora 26", true, this::anadir);
            anadir.setEnabled(false);
            lista();
            decir("Mirando cuáles tiene…", CLARO);
            enMarcha("Memorias857", () -> {
                boolean bien = rig.leerTrozo(Memoria857.SE_VEN, Memoria857.LLENAS + Memoria857.CUANTOS / 8, this::sigue);
                List<Integer> cuales = new ArrayList<>();
                for (int n = 1; bien && n <= Memoria857.CUANTOS; n++) if (rig.dentro.seVe(n)) cuales.add(n);
                int van = 0;
                for (int n : cuales) {
                    int s = Memoria857.sitioCanal(n);
                    bien = rig.leerTrozo(s, s + Memoria857.LARGO, this::sigue);
                    if (!bien) break;
                    decir("Leyendo… " + ++van + " de " + cuales.size(), CLARO);
                    Memoria857.Canal c = rig.dentro.canal(n);
                    if (c != null) SwingUtilities.invokeLater(() -> { canales.add(c); marcadas.add(c.n()); modelo.fireTableDataChanged(); });
                }
                final boolean ok = bien;
                SwingUtilities.invokeLater(() -> { if (!ok) decir(porQueNo(), NARANJA); else if (canales.isEmpty()) decir("No tiene ninguna memoria guardada", CLARO); if (ok) cuantas(); });
            });
        }

        private static String nombre(Memoria857.Canal x) { return x.nombre().isEmpty() ? "MEMORIA " + x.n() + " DE LA " + corto() : x.nombre().toUpperCase(Locale.ROOT); }
        private static String modo(int m) { return switch (m) { case 0x00 -> "LSB"; case 0x01 -> "USB"; case 0x02 -> "CW"; case 0x03 -> "CW-R"; case 0x04 -> "AM"; case 0x08 -> "FM"; case 0x0A -> "DIG"; case 0x0C -> "PKT"; default -> ""; }; }
        private void cuantas() {
            if (canales.isEmpty()) return;
            anadir.setEnabled(!marcadas.isEmpty());
            decir(marcadas.size() + " de " + canales.size() + (canales.size() == 1 ? " marcada" : " marcadas"), CLARO);
        }
        private void anadir() {
            List<Memorias.Memoria> l = new ArrayList<>();
            for (Memoria857.Canal x : canales) if (marcadas.contains(x.n())) {
                Memorias.Memoria m = new Memorias.Memoria(nombre(x), x.hz(), RigDirecto.modo817(x.modo()));
                m.rep = x.rep();
                l.add(m);
            }
            int n = Memorias.anadirVarias(l), ya = l.size() - n;
            decir((n == 0 ? "Ya las tenías todas" : n == 1 ? "Añadida 1 a tus memorias" : "Añadidas " + n + " a tus memorias") + (n > 0 && ya > 0 ? " · " + ya + " ya " + (ya == 1 ? "la" : "las") + " tenías" : ""), VERDE_CLARO);
        }
    }
}
