import digitales.EmisorDigitales;
import digitales.MotorDigitales;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * 2.27: el audio de cada emisora, en un solo sitio.
 * Lo usan DIGITALES (FT8, FT4, RTTY), CW, Aprender CW, WSPR y la cascada de audio.
 * Se guarda una tarjeta de sonido (entrada y salida, con su canal) y un nivel de salida POR EMISORA:
 * al cambiar de emisora en uso, cambia solo la tarjeta.
 * Una emisora que todavía no tiene su audio usa el de antes (DIGITALES_ENTRADA…), así nada cambia hasta que se elige.
 * Las claves por emisora NO viajan en «Mis ordenadores» (cada ordenador tiene sus tarjetas, como los puertos COM).
 */
final class AudioEmisora {
    private AudioEmisora() { }

    private static final String NADA = "\u0000";

    /** Leer la configuración va al disco: se guarda lo leído un momento (la cascada pregunta muy a menudo). */
    private static final java.util.Map<String, String> cache = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile long cacheMs = 0;

    private static String leer(String clave, String defecto) {
        long ahora = System.currentTimeMillis();
        if (ahora - cacheMs > 3000) { cache.clear(); cacheMs = ahora; }
        String v = cache.computeIfAbsent(clave, k -> LibroGuardiaUI.ConfigApp.get(k, NADA));
        return NADA.equals(v) ? defecto : v;
    }

    static void olvidarCache() { cache.clear(); }

    private static ControlEmisora.EmisoraConfig enUsoAhora() { return ControlEmisora.emisoraActiva(); }

    static String clave(ControlEmisora.EmisoraConfig e) { return e.nombre.toUpperCase().replaceAll("[^A-Z0-9]", "_"); }
    private static String k(ControlEmisora.EmisoraConfig e, String campo) { return "AUDIO_EMISORA_" + clave(e) + "_" + campo; }

    /** ¿Tiene ya esta emisora su propio audio elegido? */
    static boolean tieneAudio(ControlEmisora.EmisoraConfig e) {
        return e != null && !NADA.equals(leer(k(e, "ENTRADA"), NADA));
    }

    // ---------------------------------------------------------------- lo que usan las ventanas (emisora en uso)
    static String entrada() { return entradaDe(ControlEmisora.emisoraActiva()); }
    static String salida() { return salidaDe(ControlEmisora.emisoraActiva()); }
    static String canalEntrada() { return canalEntradaDe(ControlEmisora.emisoraActiva()); }
    static String canalSalida() { return canalSalidaDe(ControlEmisora.emisoraActiva()); }
    static int nivelTx() { return nivelTxDe(ControlEmisora.emisoraActiva()); }

    static String entradaDe(ControlEmisora.EmisoraConfig e) {
        String general = leer("DIGITALES_ENTRADA", "");
        return e == null ? general : leer(k(e, "ENTRADA"), general);
    }
    static String salidaDe(ControlEmisora.EmisoraConfig e) {
        String general = leer("DIGITALES_SALIDA", "");
        return e == null ? general : leer(k(e, "SALIDA"), general);
    }
    static String canalEntradaDe(ControlEmisora.EmisoraConfig e) {
        String general = leer("DIGITALES_CANAL", leer("AUDIO_CANAL", "AUTO"));
        return e == null ? general : leer(k(e, "CANAL"), general);
    }
    static String canalSalidaDe(ControlEmisora.EmisoraConfig e) {
        String general = leer("DIGITALES_CANAL_SALIDA", leer("AUDIO_CANAL_SALIDA", "AUTO"));
        return e == null ? general : leer(k(e, "CANAL_SALIDA"), general);
    }
    static int nivelTxDe(ControlEmisora.EmisoraConfig e) {
        String general = leer("DIGITALES_NIVEL_TX", "60");
        String v = e == null ? general : leer(k(e, "NIVEL_TX"), general);
        try { return Math.max(0, Math.min(100, Integer.parseInt(v.trim()))); } catch (Exception ex) { return 60; }
    }

    /** Todo junto: si cambia (otra emisora en uso u otro ajuste), las ventanas abiertas cogen la tarjeta nueva. */
    static String firma() {
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        return entradaDe(e) + "|" + canalEntradaDe(e) + "|" + salidaDe(e) + "|" + canalSalidaDe(e);
    }

    /** Nombre de la emisora en uso para los textos (o «la emisora»). */
    static String nombre() {
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        return e == null ? "la emisora" : e.nombre;
    }

    // ---------------------------------------------------------------- guardar
    /** Guarda el audio de esta emisora. Si es la que está en uso, también queda como el general (lo de antes). */
    static void guardar(ControlEmisora.EmisoraConfig e, String entrada, String canalEnt, String salida, String canalSal) {
        if (e != null) {
            LibroGuardiaUI.ConfigApp.put(k(e, "ENTRADA"), entrada);
            LibroGuardiaUI.ConfigApp.put(k(e, "CANAL"), canalEnt);
            LibroGuardiaUI.ConfigApp.put(k(e, "SALIDA"), salida);
            LibroGuardiaUI.ConfigApp.put(k(e, "CANAL_SALIDA"), canalSal);
        }
        ControlEmisora.EmisoraConfig enUso = ControlEmisora.emisoraActiva();
        if (e == null || enUso == null || clave(enUso).equals(clave(e))) {
            LibroGuardiaUI.ConfigApp.put("DIGITALES_ENTRADA", entrada);
            LibroGuardiaUI.ConfigApp.put("DIGITALES_SALIDA", salida);
            LibroGuardiaUI.ConfigApp.put("DIGITALES_CANAL", canalEnt);
            LibroGuardiaUI.ConfigApp.put("DIGITALES_CANAL_SALIDA", canalSal);
            // WSPR también lo lee de aquí (antes tenía el suyo en «Mi Estación → Audio»)
            LibroGuardiaUI.ConfigApp.put("AUDIO_ENTRADA", entrada);
            LibroGuardiaUI.ConfigApp.put("AUDIO_SALIDA", salida);
            LibroGuardiaUI.ConfigApp.put("AUDIO_CANAL", canalEnt);
            LibroGuardiaUI.ConfigApp.put("AUDIO_CANAL_SALIDA", canalSal);
            MotorDigitales.CANAL = canalEnt;
            EmisorDigitales.CANAL_SALIDA = canalSal;
        }
        olvidarCache();
        System.out.println("[Audio] " + (e == null ? "general" : e.nombre) + ": entrada «" + entrada + "» (" + canalEnt + "), salida «" + salida + "» (" + canalSal + ")");
    }

    static void guardarNivelTx(int nivel) {
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        if (e != null) LibroGuardiaUI.ConfigApp.putInt(k(e, "NIVEL_TX"), nivel);
        LibroGuardiaUI.ConfigApp.putInt("DIGITALES_NIVEL_TX", nivel);
        olvidarCache();
    }

    /** Al arrancar el programa: los canales de la emisora en uso. */
    static void aplicarAlArrancar() {
        MotorDigitales.CANAL = canalEntrada();
        EmisorDigitales.CANAL_SALIDA = canalSalida();
    }

    // ---------------------------------------------------------------- buscar la tarjeta de la emisora por su nombre
    /**
     * La tarjeta que parece de la emisora: la que lleva el modelo en el nombre (IC-7300, FTX-1…),
     * o «USB Audio CODEC» (la de casi todas las Icom, Yaesu y Kenwood con USB). Solo si hay UNA clara; si no, "".
     */
    static String adivinar(List<String> nombres, String modelo) {
        List<String> porModelo = new ArrayList<>(), porCodec = new ArrayList<>();
        String num = modelo == null ? "" : modelo.replaceAll("^\\S+\\s+", "").replaceAll("[^A-Za-z0-9]", "").toUpperCase();   // «Icom IC-7300» → IC7300
        for (String n : nombres) {
            String limpio = n.replaceAll("[^A-Za-z0-9]", "").toUpperCase();
            if (num.length() >= 4 && limpio.contains(num)) porModelo.add(n);
            else if (limpio.contains("USBAUDIOCODEC")) porCodec.add(n);
        }
        if (porModelo.size() == 1) return porModelo.get(0);
        if (porModelo.isEmpty() && porCodec.size() == 1) return porCodec.get(0);
        return "";
    }

    // ---------------------------------------------------------------- ventana (Mi Estación → Audio y al añadir una emisora)
    private static final String[][] CANALES = {{"MONO", "Mono"}, {"IZQ", "Izquierdo"}, {"DCHA", "Derecho"}, {"AUTO", "Automático"}};
    private static final String POR_DEFECTO = "(la de por defecto de Windows)";

    private static JComboBox<String> comboTarjeta(List<String> nombres, String guardado) {
        JComboBox<String> c = new JComboBox<>();
        c.addItem(POR_DEFECTO);
        for (String n : nombres) c.addItem(n);
        if (!guardado.isEmpty()) {
            if (!nombres.contains(guardado)) c.addItem(guardado);
            c.setSelectedItem(guardado);
        }
        return c;
    }

    private static String elegido(JComboBox<String> c) { return c.getSelectedIndex() <= 0 ? "" : (String) c.getSelectedItem(); }

    /** Abre el audio de la emisora en uso. */
    static void abrir(Window padre) { abrir(padre, null, false); }

    /**
     * El audio de una emisora (null = la que está en uso; se puede cambiar en la lista).
     * recienAnadida: viene de «Añadir mi emisora» (se propone la tarjeta que parece de la emisora).
     */
    @SuppressWarnings("unchecked")
    static void abrir(Window padre, ControlEmisora.EmisoraConfig deEsta, boolean recienAnadida) {
        List<ControlEmisora.EmisoraConfig> emisoras = ControlEmisora.listaEmisoras();
        ControlEmisora.EmisoraConfig enUso = deEsta != null ? deEsta : ControlEmisora.emisoraActiva();
        List<String> entradas = MotorDigitales.entradas(), salidas = EmisorDigitales.salidas();

        JComboBox<String> cbEmisora = new JComboBox<>();
        for (ControlEmisora.EmisoraConfig e : emisoras) cbEmisora.addItem(e.nombre + "  (" + e.modelo + ")");
        int sel = 0;
        for (int i = 0; i < emisoras.size(); i++) if (enUso != null && clave(emisoras.get(i)).equals(clave(enUso))) sel = i;
        if (!emisoras.isEmpty()) cbEmisora.setSelectedIndex(sel);

        JComboBox<String>[] combos = new JComboBox[4];
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 6, 5, 6);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        JLabel aviso = new JLabel(" ");
        aviso.setForeground(new Color(200, 140, 0));
        // 2.28: «Usar»: pasa a usar la emisora elegida en la lista (para poder hacer la prueba de audio con ella)
        JButton btnUsar = new JButton("Usar");
        btnUsar.setToolTipText("Pasa a usar esta emisora (como al pulsar su pestaña)");
        JLabel notaProbar = new JLabel("<html><font color='#ffbe3c'>Para hacer la prueba de audio, la emisora tiene que estar en uso: pulsa «Usar».</font></html>");
        // 2.27: «Probar el audio» (recibir y transmitir), con la emisora que está en uso
        JButton btnProbar = new JButton("Probar el audio…");
        btnProbar.setFont(btnProbar.getFont().deriveFont(Font.BOLD));
        btnProbar.addActionListener(ev -> {
            String[] r = PruebaAudio.abrir(SwingUtilities.getWindowAncestor(p), elegido(combos[0]), elegido(combos[2]));
            if (r == null) return;
            for (int[] par : new int[][]{{0, 0}, {2, 1}}) {
                JComboBox<String> c = combos[par[0]];
                String v = r[par[1]];
                if (v.isEmpty()) c.setSelectedIndex(0);
                else { boolean hay = false; for (int i = 0; i < c.getItemCount(); i++) if (v.equals(c.getItemAt(i))) hay = true; if (!hay) c.addItem(v); c.setSelectedItem(v); }
            }
            try { guardarNivelTx(Integer.parseInt(r[2])); } catch (Exception ignored) { }
            aviso.setText("Elegido en la prueba. Pulsa Aceptar para guardarlo.");
        });
        Runnable rellenar = () -> {
            ControlEmisora.EmisoraConfig e = emisoras.isEmpty() ? null : emisoras.get(Math.max(0, cbEmisora.getSelectedIndex()));
            String ent = entradaDe(e), sal = salidaDe(e);
            String txtAviso = " ";
            if (e != null && !tieneAudio(e)) {   // sin audio propio todavía: se propone la tarjeta que parece de la emisora
                String a = adivinar(entradas, e.modelo), b = adivinar(salidas, e.modelo);
                if (!a.isEmpty()) ent = a;
                if (!b.isEmpty()) sal = b;
                if (!a.isEmpty() || !b.isEmpty()) txtAviso = "Propuesta la tarjeta que parece de la " + e.modelo + ": compruébala y pulsa Aceptar.";
            }
            if (!ent.isEmpty() && !entradas.contains(ent)) txtAviso = "La entrada «" + ent + "» no está conectada ahora en este ordenador.";
            combos[0] = comboTarjeta(entradas, ent);
            combos[1] = ConfigAudio.comboCanal(canalEntradaDe(e));
            combos[2] = comboTarjeta(salidas, sal);
            combos[3] = ConfigAudio.comboCanal(canalSalidaDe(e));
            aviso.setText(txtAviso);
            p.removeAll();
            int y = 0;
            boolean esLaDeUso = e == null || enUsoAhora() == null || clave(enUsoAhora()).equals(clave(e));
            if (!emisoras.isEmpty()) {
                g.gridx = 0; g.gridy = y; g.gridwidth = 1; g.weightx = 0; p.add(new JLabel("Emisora:"), g);
                g.gridx = 1; g.weightx = 1; p.add(cbEmisora, g);
                g.gridx = 2; g.weightx = 0;
                btnUsar.setEnabled(!esLaDeUso);
                btnUsar.setText(esLaDeUso ? "En uso" : "Usar");
                p.add(btnUsar, g);
                y++;
            }
            Object[][] filas = {{"Entrada (lo que se oye):", combos[0], combos[1]}, {"Salida (lo que se transmite):", combos[2], combos[3]}};
            for (Object[] f : filas) {
                g.gridx = 0; g.gridy = y; g.gridwidth = 1; g.weightx = 0; p.add(new JLabel((String) f[0]), g);
                g.gridx = 1; g.weightx = 1; p.add((Component) f[1], g);
                g.gridx = 2; g.weightx = 0; p.add((Component) f[2], g);
                y++;
            }
            g.gridx = 0; g.gridy = y++; g.gridwidth = 3; p.add(aviso, g);
            btnProbar.setEnabled(esLaDeUso);
            btnProbar.setToolTipText(esLaDeUso ? "Escucha todas las entradas a la vez y hace una prueba de transmisión de 5 s"
                    : "Solo con la emisora que está en uso (cámbiala con su pestaña)");
            g.gridy = y++; g.fill = GridBagConstraints.NONE; p.add(btnProbar, g);
            if (!esLaDeUso) { g.gridy = y++; p.add(notaProbar, g); }
            g.gridy = y++; g.fill = GridBagConstraints.HORIZONTAL;
            p.add(new JLabel("<html><span style='color:#9fb0c9'>Elige la tarjeta de sonido que va a ESTA emisora (la de la propia emisora,<br>"
                    + "normalmente «USB Audio CODEC», o la del interfaz externo). Cada emisora guarda la suya:<br>"
                    + "al cambiar de emisora en uso, cambia sola. Lo usan DIGITALES (FT8, FT4, RTTY), CW, WSPR y la cascada de audio.<br>"
                    + "Canal: Mono, Izquierdo, Derecho o Automático (en la entrada, el que más suena; en la salida, por los dos).</span></html>"), g);
            p.revalidate();
            p.repaint();
            Window w = SwingUtilities.getWindowAncestor(p);
            if (w != null) w.pack();
        };
        cbEmisora.addActionListener(ev -> rellenar.run());
        btnUsar.addActionListener(ev -> {
            if (emisoras.isEmpty() || ControlEmisora.actual == null) return;
            ControlEmisora.EmisoraConfig e = emisoras.get(Math.max(0, cbEmisora.getSelectedIndex()));
            // lo que ya se haya cambiado en los desplegables no se pierde: se vuelve a poner después
            String[] elegidos = {elegido(combos[0]), ConfigAudio.codigoCanal(combos[1]), elegido(combos[2]), ConfigAudio.codigoCanal(combos[3])};
            boolean tocado = !elegidos[0].equals(entradaDe(e)) || !elegidos[2].equals(salidaDe(e));
            btnUsar.setEnabled(false);
            btnUsar.setText("Buscando…");
            ControlEmisora.actual.usarEmisora(p, e, si -> {   // 2.48: si no contesta, se sigue con la de ahora
                rellenar.run();
                if (tocado) {
                    for (int[] par : new int[][]{{0, 0}, {2, 2}}) {
                        JComboBox<String> c = combos[par[0]];
                        String v = elegidos[par[1]];
                        if (v.isEmpty()) c.setSelectedIndex(0); else c.setSelectedItem(v);
                    }
                }
                if (si) aviso.setText("Ahora está en uso la " + e.nombre + ". Ya puedes probar su audio.");
            });
        });
        rellenar.run();
        String titulo = recienAnadida ? "Audio de la emisora nueva" : "Configurar audio";
        int r = JOptionPane.showConfirmDialog(padre, p, titulo, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return;
        ControlEmisora.EmisoraConfig e = emisoras.isEmpty() ? null : emisoras.get(Math.max(0, cbEmisora.getSelectedIndex()));
        guardar(e, elegido(combos[0]), ConfigAudio.codigoCanal(combos[1]), elegido(combos[2]), ConfigAudio.codigoCanal(combos[3]));
        if (!recienAnadida)
            JOptionPane.showMessageDialog(padre, "Audio guardado" + (e == null ? "." : " para la " + e.nombre + ".")
                    + "\nLas ventanas abiertas (DIGITALES, cascada…) cogen la tarjeta nueva solas.", titulo, JOptionPane.INFORMATION_MESSAGE);
    }
}
