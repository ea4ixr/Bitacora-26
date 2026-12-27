import digitales.EmisorDigitales;
import digitales.MotorDigitales;
import digitales.PttSerie;

import javax.sound.sampled.*;
import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * 2.27: «Probar el audio» de la emisora en uso, para que cualquiera lo deje bien sin saber de tarjetas de sonido.
 *
 * RECIBIR: escucha todas las entradas a la vez, cada una con su barra. La que se mueve con el ruido de la emisora es la suya:
 * se marca con «Usar esta» y se dice si el nivel está bajo, bien o alto (y dónde se cambia).
 * TRANSMITIR: solo al pulsar el botón y tras confirmar. Nunca en la banda CB. Baja la potencia a 10 W si la emisora lo admite
 * por el CAT (si no, se le pide al usuario), transmite 5 s un tono de 1500 Hz por la salida elegida, vuelve a recepción,
 * vuelve a poner la potencia y pregunta si ha salido potencia (con lo que hay que mirar si no).
 */
final class PruebaAudio {
    private PruebaAudio() { }

    private static final int SEGUNDOS_TX = 5;
    private static final double TONO_HZ = 1500;

    /** Una entrada de sonido escuchándose, con su nivel (dB de la tarjeta: 0 = el máximo). */
    private static final class Medidor {
        final String nombre;
        volatile double rmsDb = -100, picoDb = -100;
        volatile boolean abierta = false;
        volatile String error = null;
        volatile boolean seguir = true;
        TargetDataLine linea;
        Medidor(String n) { nombre = n; }

        void arrancar() {
            Thread t = new Thread(() -> {
                try {
                    linea = abrir(nombre);
                    abierta = true;
                    AudioFormat f = linea.getFormat();
                    int canales = f.getChannels();
                    byte[] b = new byte[(int) (f.getSampleRate() / 10) * 2 * canales];   // una décima de segundo
                    while (seguir) {
                        int n = linea.read(b, 0, b.length);
                        if (n <= 0) continue;
                        double suma = 0, pico = 0;
                        int muestras = 0;
                        for (int i = 0; i + 1 < n; i += 2) {
                            double v = (short) ((b[i] & 0xFF) | (b[i + 1] << 8)) / 32768.0;
                            suma += v * v;
                            pico = Math.max(pico, Math.abs(v));
                            muestras++;
                        }
                        double rms = Math.sqrt(suma / Math.max(1, muestras));
                        double db = 20 * Math.log10(Math.max(rms, 1e-6)), pdb = 20 * Math.log10(Math.max(pico, 1e-6));
                        rmsDb = rmsDb < -99 ? db : rmsDb * 0.6 + db * 0.4;   // suavizado para que la barra no salte
                        picoDb = pdb;
                    }
                } catch (Exception ex) {
                    error = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                } finally {
                    if (linea != null) try { linea.stop(); linea.close(); } catch (Exception ignored) { }
                }
            }, "PruebaAudio-" + nombre);
            t.setDaemon(true);
            t.start();
        }

        void parar() { seguir = false; }
    }

    /** Abre una entrada por su nombre, probando formatos habituales (48 kHz y 44,1 kHz, mono y estéreo). */
    private static TargetDataLine abrir(String nombre) throws Exception {
        Mixer.Info info = null;
        for (Mixer.Info mi : AudioSystem.getMixerInfo()) if (mi.getName().equals(nombre)) { info = mi; break; }
        if (info == null) throw new Exception("no está conectada");
        Mixer m = AudioSystem.getMixer(info);
        Exception ultimo = null;
        for (float tasa : new float[]{48000f, 44100f}) {
            for (int canales : new int[]{1, 2}) {
                AudioFormat f = new AudioFormat(tasa, 16, canales, true, false);
                try {
                    TargetDataLine l = (TargetDataLine) m.getLine(new DataLine.Info(TargetDataLine.class, f));
                    l.open(f, (int) (tasa / 5) * 2 * canales);
                    l.start();
                    return l;
                } catch (Exception ex) { ultimo = ex; }
            }
        }
        throw ultimo != null ? ultimo : new Exception("no se puede abrir");
    }

    /** Lo que se dice del nivel de la entrada elegida. */
    private static String veredicto(Medidor md) {
        if (md == null) return "Elige la entrada de la emisora con «Usar esta».";
        if (md.error != null) return "<span style='color:#ff7070'>No se puede abrir esta entrada (" + md.error + ").</span>";
        if (!md.abierta) return "Abriendo…";
        if (md.picoDb > -0.5 || md.rmsDb > -10) return "<span style='color:#ff7070'><b>Demasiado alto</b>: se satura. Bájalo (ver abajo).</span>";
        if (md.rmsDb < -60) return "<span style='color:#ff7070'><b>No llega nada</b>. ¿Es esta la de la emisora? ¿Está encendida y con el volumen USB subido?</span>";
        if (md.rmsDb < -45) return "<span style='color:#ffbe3c'><b>Bajo</b>: súbelo un poco (ver abajo).</span>";
        return "<span style='color:#6fdc6f'><b>Bien</b>. Ya puedes usarla.</span>";
    }

    /** Dónde se cambia el nivel que la emisora manda al ordenador, según la marca. */
    private static String dondeNivelRx(String modelo) {
        RigDirecto.Familia f = RigDirecto.familia(modelo);
        String marca = f == RigDirecto.Familia.ICOM
                ? "En la Icom: MENU → SET → Conectores → busca «USB AF Output Level» (o «ACC/USB AF Output Level»)."
                : f == RigDirecto.Familia.YAESU
                ? "En la Yaesu: en su menú busca «USB OUT LEVEL» o «DATA OUT LEVEL»."
                : f == RigDirecto.Familia.KENWOOD
                ? "En la Kenwood: en su menú busca el nivel de salida de audio USB (o el de ACC2)."
                : "En el interfaz o en la emisora: el mando o menú del nivel de salida de audio.";
        return marca + "<br>Y en Windows: Configuración → Sistema → Sonido → Entrada → esa tarjeta → Volumen.";
    }

    /** Qué mirar si al transmitir no sale potencia, según la marca. */
    private static String siNoSalePotencia(String modelo) {
        RigDirecto.Familia f = RigDirecto.familia(modelo);
        String marca = f == RigDirecto.Familia.ICOM
                ? "En la Icom: modo USB-D y en MENU → SET → Conectores → «DATA MOD» = USB (y el nivel «USB MOD Level» no a 0)."
                : f == RigDirecto.Familia.YAESU
                ? (modelo.contains("FT-891")
                    ? "En la FT-891 la prueba ya la pone en DATA-L/DATA-U. Mira el menú 08-09 DATA IN SELECT = REAR (sonido por el conector RTTY/DATA de atrás). "
                    + "En LSB/USB normal escucha el micrófono de delante (menú 11-05 SSB MIC SELECT = MIC)."
                    : "En la Yaesu: la prueba ya la pone en modo DATA. Mira en su menú la entrada de datos en USB/REAR («DATA IN SELECT» o parecido).")
                : f == RigDirecto.Familia.KENWOOD
                ? "En la Kenwood: modo USB-DATA y en su menú el audio de entrada en modo DATA = USB."
                : "En la emisora: modo de datos (o USB) y la entrada de audio de datos por donde llega el cable.";
        return "<html><div style='width:420px'>Si NO ha salido potencia, mira por orden:<br>"
                + "1) Que la <b>Salida</b> elegida sea la de la emisora (no los altavoces del ordenador).<br>"
                + "2) " + marca + "<br>"
                + "3) En Windows: Configuración → Sistema → Sonido → Salida → esa tarjeta → Volumen al 100 %.<br>"
                + "4) Sube el «Nivel de salida» de esta ventana y prueba otra vez.<br><br>"
                + "Si SÍ ha salido: lo bueno es la potencia limpia con el ALC casi quieto. Si el ALC sube mucho, baja el «Nivel de salida».</div></html>";
    }

    // ------------------------------------------------------------------ la ventana
    /**
     * Abre la prueba. Devuelve {entrada, salida, nivel} elegidos si se pulsa «Guardar», o null.
     * entradaActual / salidaActual: las que hay ahora en el ajuste de audio.
     */
    static String[] abrir(Window padre, String entradaActual, String salidaActual) {
        ControlEmisora.EmisoraConfig em = ControlEmisora.emisoraActiva();
        String modelo = em == null ? "" : em.modelo;
        String titulo = "Probar el audio" + (em == null ? "" : " · " + em.nombre);
        JDialog d = new JDialog(padre, titulo, Dialog.ModalityType.APPLICATION_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        // ---- RECIBIR
        List<String> entradas = MotorDigitales.entradas();
        List<Medidor> medidores = new ArrayList<>();
        ButtonGroup grupo = new ButtonGroup();
        List<JRadioButton> usar = new ArrayList<>();
        List<JProgressBar> barras = new ArrayList<>();
        JPanel lista = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(2, 4, 2, 4);
        g.anchor = GridBagConstraints.WEST;
        int y = 0;
        for (String n : entradas) {
            Medidor md = new Medidor(n);
            medidores.add(md);
            JRadioButton r = new JRadioButton("Usar esta");
            grupo.add(r);
            usar.add(r);
            if (n.equals(entradaActual)) r.setSelected(true);
            JProgressBar barra = new JProgressBar(0, 60);
            barra.setPreferredSize(new Dimension(220, 16));
            barras.add(barra);
            JLabel nombre = new JLabel(n);
            g.gridy = y++;
            g.gridx = 0; g.fill = GridBagConstraints.NONE; g.weightx = 0; lista.add(r, g);
            g.gridx = 1; g.fill = GridBagConstraints.HORIZONTAL; g.weightx = 1; lista.add(nombre, g);
            g.gridx = 2; g.fill = GridBagConstraints.NONE; g.weightx = 0; lista.add(barra, g);
        }
        if (entradas.isEmpty()) lista.add(new JLabel("No hay ninguna entrada de sonido: conecta el cable USB o el interfaz de la emisora."));
        if (usar.stream().noneMatch(AbstractButton::isSelected)) {   // sin elegir: la que parece de la emisora
            String a = AudioEmisora.adivinar(entradas, modelo);
            if (!a.isEmpty()) usar.get(entradas.indexOf(a)).setSelected(true);
        }
        JLabel lblVeredicto = new JLabel(" ");
        JPanel recibir = new JPanel(new BorderLayout(4, 4));
        recibir.setBorder(BorderFactory.createTitledBorder("1 · RECIBIR (lo que llega de la emisora)"));
        recibir.add(new JLabel("<html><div style='width:520px'>Pon la emisora en una banda con ruido o señales (por ejemplo 7.074 MHz en USB). "
                + "<b>La barra que se mueve con el ruido de la emisora es la suya</b>: márcala con «Usar esta». "
                + "Lo bueno es la barra a media altura (verde).</div></html>"), BorderLayout.NORTH);
        JScrollPane sc = new JScrollPane(lista);
        sc.setPreferredSize(new Dimension(600, Math.min(220, 30 + 24 * Math.max(1, entradas.size()))));
        recibir.add(sc, BorderLayout.CENTER);
        JPanel pieRx = new JPanel(new BorderLayout());
        pieRx.add(lblVeredicto, BorderLayout.NORTH);
        pieRx.add(new JLabel("<html><div style='width:560px;color:#9fb0c9'>Para cambiar el nivel: " + dondeNivelRx(modelo) + "</div></html>"), BorderLayout.SOUTH);
        recibir.add(pieRx, BorderLayout.SOUTH);

        // ---- TRANSMITIR
        List<String> salidas = EmisorDigitales.salidas();
        JComboBox<String> cbSalida = new JComboBox<>();
        cbSalida.addItem("(la de por defecto de Windows)");
        for (String s : salidas) cbSalida.addItem(s);
        String sal = salidaActual;
        if (sal.isEmpty()) sal = AudioEmisora.adivinar(salidas, modelo);
        if (!sal.isEmpty()) { if (!salidas.contains(sal)) cbSalida.addItem(sal); cbSalida.setSelectedItem(sal); }
        JSlider slNivel = new JSlider(0, 100, AudioEmisora.nivelTx());
        JLabel lblNivel = new JLabel(slNivel.getValue() + " %");
        slNivel.addChangeListener(e -> lblNivel.setText(slNivel.getValue() + " %"));
        JButton btnTx = new JButton("Transmitir " + SEGUNDOS_TX + " s de prueba (a 10 W)");
        btnTx.setFont(btnTx.getFont().deriveFont(Font.BOLD));
        JLabel lblTx = new JLabel(" ");
        JPanel transmitir = new JPanel(new GridBagLayout());
        transmitir.setBorder(BorderFactory.createTitledBorder("2 · TRANSMITIR (lo que va del ordenador a la emisora)"));
        GridBagConstraints t = new GridBagConstraints();
        t.insets = new Insets(3, 4, 3, 4);
        t.anchor = GridBagConstraints.WEST;
        t.fill = GridBagConstraints.HORIZONTAL;
        t.gridx = 0; t.gridy = 0; t.gridwidth = 3;
        transmitir.add(new JLabel("<html><div style='width:520px'>Elige la salida de la emisora y pulsa el botón: transmite " + SEGUNDOS_TX
                + " segundos un pitido de " + (int) TONO_HZ + " Hz, a poca potencia. Antes busca una frecuencia libre de una banda de radioaficionado "
                + "(nunca en CB). Mira el medidor de potencia (PO) y el de ALC de la emisora mientras transmite.</div></html>"), t);
        t.gridy = 1; t.gridwidth = 1; t.weightx = 0; transmitir.add(new JLabel("Salida:"), t);
        t.gridx = 1; t.gridwidth = 2; t.weightx = 1; transmitir.add(cbSalida, t);
        t.gridy = 2; t.gridx = 0; t.gridwidth = 1; t.weightx = 0; transmitir.add(new JLabel("Nivel de salida:"), t);
        t.gridx = 1; t.weightx = 1; transmitir.add(slNivel, t);
        t.gridx = 2; t.weightx = 0; transmitir.add(lblNivel, t);
        t.gridy = 3; t.gridx = 0; t.gridwidth = 3; transmitir.add(btnTx, t);
        t.gridy = 4; transmitir.add(lblTx, t);

        // ---- botones
        String[][] resultado = {null};
        JButton btnGuardar = new JButton("Guardar"), btnCerrar = new JButton("Cerrar");
        btnGuardar.setBackground(new Color(34, 139, 34));
        btnGuardar.setForeground(Color.WHITE);
        JPanel botones = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        botones.add(btnCerrar);
        botones.add(btnGuardar);

        JPanel todo = new JPanel(new BorderLayout(6, 6));
        todo.setBorder(BorderFactory.createEmptyBorder(8, 8, 4, 8));
        todo.add(recibir, BorderLayout.NORTH);
        todo.add(transmitir, BorderLayout.CENTER);
        todo.add(botones, BorderLayout.SOUTH);
        d.setContentPane(todo);

        MotorDigitales.pedirEntrada();   // 2.46: la cascada y el ecualizador de la pantalla principal sueltan la suya mientras se prueba
        for (Medidor md : medidores) md.arrancar();
        javax.swing.Timer refresco = new javax.swing.Timer(100, e -> {
            Medidor elegido = null;
            for (int i = 0; i < medidores.size(); i++) {
                Medidor md = medidores.get(i);
                JProgressBar b = barras.get(i);
                int v = (int) Math.round(Math.max(0, Math.min(60, md.rmsDb + 70)));   // -70 dB = vacía, -10 dB = llena
                b.setValue(md.abierta ? v : 0);
                b.setForeground(md.picoDb > -0.5 || md.rmsDb > -10 ? new Color(220, 60, 60) : md.rmsDb < -45 ? new Color(230, 170, 40) : new Color(60, 170, 60));
                b.setToolTipText(md.error != null ? "No se puede abrir: " + md.error : String.format(java.util.Locale.US, "%.0f dB", md.rmsDb));
                if (usar.get(i).isSelected()) elegido = md;
            }
            lblVeredicto.setText("<html>Entrada elegida: " + veredicto(elegido) + "</html>");
        });
        refresco.start();
        Runnable pararTodo = () -> { refresco.stop(); for (Medidor md : medidores) md.parar(); };

        btnTx.addActionListener(e -> {
            String salida = cbSalida.getSelectedIndex() <= 0 ? "" : (String) cbSalida.getSelectedItem();
            transmitirPrueba(d, modelo, salida, slNivel.getValue(), btnTx, lblTx);
        });
        btnCerrar.addActionListener(e -> d.dispose());
        btnGuardar.addActionListener(e -> {
            String ent = entradaActual;
            for (int i = 0; i < usar.size(); i++) if (usar.get(i).isSelected()) ent = entradas.get(i);
            String salida = cbSalida.getSelectedIndex() <= 0 ? "" : (String) cbSalida.getSelectedItem();
            resultado[0] = new String[]{ent, salida, String.valueOf(slNivel.getValue())};
            d.dispose();
        });
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent ev) { pararTodo.run(); }
        });
        d.pack();
        d.setLocationRelativeTo(padre);
        d.setVisible(true);   // espera aquí hasta que se cierra
        pararTodo.run();
        MotorDigitales.devolverEntrada();
        return resultado[0];
    }

    /** La prueba de transmisión (en su propio hilo; el botón se queda apagado mientras). */
    private static void transmitirPrueba(JDialog d, String modelo, String salida, int nivel, JButton btn, JLabel estado) {
        ControlEmisora cat = ControlEmisora.actual;
        String ptt = LibroGuardiaUI.ConfigApp.get("DIGITALES_PTT", "CAT");
        String puerto = LibroGuardiaUI.ConfigApp.get("DIGITALES_PTT_PUERTO", "");
        if (cat != null && cat.bandaCB()) {
            JOptionPane.showMessageDialog(d, "Estás en la banda CB: aquí no se hace la prueba de transmisión.\nPon una banda de radioaficionado.", "Probar el audio", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if ("CAT".equals(ptt) && (cat == null || !cat.catConectado())) {
            // 2.29: se conecta desde aquí mismo (si se está probando el audio, es que se está preparando la emisora)
            Object[] opciones = {"Conectar CAT", "Cancelar"};
            int o = JOptionPane.showOptionDialog(d, "Para transmitir hace falta el CAT conectado.\n"
                            + "Si tu emisora transmite con VOX o con RTS/DTR, elígelo en DIGITALES → AJUSTES → PTT.",
                    "Probar el audio", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, opciones, opciones[0]);
            if (o != 0 || cat == null) return;
            cat.conectarCat();
            estado.setText("Conectando el CAT…");
            btn.setEnabled(false);
            long hasta = System.currentTimeMillis() + 20000;
            javax.swing.Timer espera = new javax.swing.Timer(300, null);
            espera.addActionListener(ev -> {
                if (cat.catConectado()) {
                    espera.stop();
                    btn.setEnabled(true);
                    estado.setText("CAT conectado. Ya puedes pulsar «Transmitir».");
                } else if (System.currentTimeMillis() > hasta || !d.isDisplayable()) {
                    espera.stop();
                    btn.setEnabled(true);
                    estado.setText("No se ha podido conectar el CAT: mira el aviso de la ventana principal.");
                }
            });
            espera.start();
            return;
        }
        if (cat != null && cat.transmitiendoAhora()) {
            JOptionPane.showMessageDialog(d, "La emisora ya está transmitiendo. Espera a que termine.", "Probar el audio", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int r = JOptionPane.showConfirmDialog(d, "<html><div style='width:360px'>La emisora va a <b>transmitir " + SEGUNDOS_TX + " segundos</b> un pitido.<br><br>"
                        + "• Comprueba que la frecuencia está <b>libre</b> y es de una banda de radioaficionado.<br>"
                        + "• La antena (o una carga artificial) tiene que estar conectada.<br>"
                        + "• Si la emisora lo admite, bajo la potencia a <b>10 W</b> y luego pongo la de antes.<br><br>¿Transmito?</div></html>",
                "Probar el audio", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return;
        btn.setEnabled(false);
        Thread th = new Thread(() -> {
            int[] pot = {0, -1};
            int modoAntes = 0;
            PttSerie serie = null;
            EmisorDigitales.Altavoz linea = null;
            boolean pttPuesto = false;
            String fallo = null;
            try {
                // 2.31: en las Yaesu, el sonido del ordenador solo se oye en modo DATA (en LSB/USB escuchan el micrófono de delante).
                // 2.32: PRIMERO el modo y DESPUÉS la potencia: en la FT-891 cada modo tiene su potencia (SSB y DATA aparte),
                // y en la 2.31 se bajaba la de LSB y luego, en DATA, transmitía a la de DATA (100 W).
                if (cat != null) {
                    modoAntes = cat.ponerModoDatosPrueba();
                    if (modoAntes != 0) aviso(estado, "Emisora en modo DATA para la prueba (luego vuelve al modo de antes)…");
                }
                aviso(estado, "Bajando la potencia…");
                if (cat != null) pot = cat.bajarPotenciaPrueba();
                if (pot[0] == 0) {
                    boolean[] sigue = {false};
                    int ya = cat == null ? -1 : AvisoPotencia.vatios(cat);      // 2.57
                    String enModo = modoAntes != 0 ? " en el modo DATA en el que está ahora" : "";
                    SwingUtilities.invokeAndWait(() -> sigue[0] = JOptionPane.showConfirmDialog(d,
                            "No puedo bajar la potencia desde aquí." + (ya > 0 ? " Ahora está a " + ya + " W." : "") + "\nBájala TÚ a 10 W (o menos) en la emisora" + enModo + " y pulsa Aceptar.",
                            "Probar el audio", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.OK_OPTION);
                    if (!sigue[0]) { aviso(estado, "Prueba cancelada."); return; }
                }
                System.out.println("[Audio] Prueba: potencia " + (pot[0] == 1 ? "a 10 W (antes " + pot[1] + ")" : "bajada a mano por el usuario"));
                linea = EmisorDigitales.abrirAltavoz(salida);
                int fs = linea.tasa(), canales = linea.canales();
                String canal = AudioEmisora.canalSalida();
                double amp = Math.pow(10, ((nivel - 100) * 0.4) / 20.0) * 32000;   // la misma escala que DIGITALES
                switch (ptt) {
                    case "VOX" -> { }
                    case "RTS", "DTR" -> { serie = new PttSerie(puerto, "RTS".equals(ptt)); serie.poner(true); }
                    default -> cat.pttDigitales(true);
                }
                pttPuesto = true;
                Thread.sleep(200);
                aviso(estado, "TRANSMITIENDO… mira la potencia (PO) y el ALC de la emisora.");
                System.out.println("[Audio] Prueba de transmisión: salida «" + salida + "», nivel " + nivel + " %, PTT " + ptt);
                int trozo = fs / 20, total = fs * SEGUNDOS_TX;
                byte[] b = new byte[trozo * canales * 2];
                for (int i = 0; i < total; i += trozo) {
                    int n = Math.min(trozo, total - i);
                    for (int k = 0; k < n; k++) {
                        double s = Math.sin(2 * Math.PI * TONO_HZ * (i + k) / fs);
                        double env = Math.min(1, Math.min((i + k) / (fs * 0.01), (total - i - k) / (fs * 0.01)));   // sin chasquidos
                        int v = (int) Math.round(s * env * amp);
                        for (int c = 0; c < canales; c++) {
                            boolean sale = canales < 2 || !("IZQ".equals(canal) && c == 1 || "DCHA".equals(canal) && c == 0);
                            int vc = sale ? v : 0, o = (k * canales + c) * 2;
                            b[o] = (byte) vc;
                            b[o + 1] = (byte) (vc >> 8);
                        }
                    }
                    linea.escribir(b, n * canales * 2);
                }
                linea.terminar(true);
                linea = null;
            } catch (Exception ex) {
                fallo = ex.getMessage() == null ? ex.toString() : ex.getMessage();
            } finally {
                if (linea != null) try { linea.terminar(false); } catch (Exception ignored) { }
                if (pttPuesto) {
                    try {
                        if (serie != null) serie.poner(false);
                        else if (!"VOX".equals(ptt) && cat != null) cat.pttDigitales(false);
                    } catch (Exception ignored) { }
                }
                if (serie != null) serie.close();
                try { Thread.sleep(300); } catch (InterruptedException ignored) { }
                if (cat != null && pot[0] == 1) cat.volverPotenciaPrueba(pot[1]);
                if (cat != null) cat.volverModoPrueba(modoAntes);
            }
            String falloF = fallo;
            boolean hecho = pttPuesto;
            SwingUtilities.invokeLater(() -> {
                btn.setEnabled(true);
                if (falloF != null) {
                    estado.setText("No se ha podido hacer la prueba: " + falloF);
                    JOptionPane.showMessageDialog(d, "No se ha podido hacer la prueba:\n" + falloF
                            + ("RTS".equals(ptt) || "DTR".equals(ptt) ? "\n\nSi DIGITALES está abierto, ciérralo (usa el mismo puerto COM)." : ""),
                            "Probar el audio", JOptionPane.WARNING_MESSAGE);
                    return;
                }
                if (!hecho) return;
                estado.setText("Prueba terminada: emisora otra vez en recepción.");
                int s = JOptionPane.showConfirmDialog(d, "¿Ha salido potencia (se ha movido el medidor PO de la emisora)?",
                        "Probar el audio", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
                if (s == JOptionPane.YES_OPTION)
                    JOptionPane.showMessageDialog(d, "<html><div style='width:380px'><b>¡Bien! La salida es la buena.</b><br><br>Si el ALC subía mucho, baja el «Nivel de salida» "
                            + "y vuelve a probar: lo bueno es la potencia limpia con el ALC casi quieto.<br>Pulsa <b>Guardar</b> para quedarte con estos ajustes.</div></html>",
                            "Probar el audio", JOptionPane.INFORMATION_MESSAGE);
                else JOptionPane.showMessageDialog(d, siNoSalePotencia(modelo), "Probar el audio", JOptionPane.INFORMATION_MESSAGE);
            });
        }, "PruebaAudio-TX");
        th.setDaemon(true);
        th.start();
    }

    private static void aviso(JLabel l, String t) { SwingUtilities.invokeLater(() -> l.setText(t)); }
}
