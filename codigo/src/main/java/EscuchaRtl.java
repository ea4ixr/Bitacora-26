import javax.swing.*;
import java.awt.*;
import java.util.function.BiConsumer;

/**
 * 2.69: lo que se está escuchando con el RTL-SDR, sin emisora: una frecuencia fija o un satélite, corrigiéndola durante el pase.
 * Solo hay uno a la vez, como el propio RTL-SDR. Lo que llega va a quien lo haya pedido: al sonido (voz, balizas, imágenes) o a las fotos del tiempo.
 */
final class EscuchaRtl {
    static final String C_ALTAVOZ = "RTL_ALTAVOZ";
    private static EscuchaRtl actual;
    static EscuchaRtl actual() { EscuchaRtl e = actual; return e != null && e.activa() ? e : null; }

    final Satelites.Satelite sat;      // null: una frecuencia fija
    final Satelites.Canal canal;
    final Orbita.Pase pase;
    final String modo;
    /** El sonido; null con las fotos del tiempo. */
    final AudioRtl audio;
    private final Orbita.Sitio sitio;
    private final Runnable alCambiar;
    private final javax.swing.Timer reloj;
    private ReceptorRtl receptor;
    private volatile long baja;
    private volatile String texto = "", fin = null;

    /** Por qué no se puede ahora; null = se puede. */
    static String pega(LibroGuardiaUI app) {
        return app.cat != null && app.cat.cascadaConRtl() ? "El RTL-SDR lo está usando la cascada de la emisora: ciérrala primero." : null;
    }

    static EscuchaRtl fija(long hz, String modo, Runnable alCambiar) { return empezar(new EscuchaRtl(null, null, null, null, hz, modo, null, alCambiar)); }
    /** «datos»: quien recibe la señal tal cual (las fotos del tiempo); null = al sonido. */
    static EscuchaRtl satelite(Satelites.Satelite s, Satelites.Canal c, Orbita.Sitio sitio, Orbita.Pase p, long baja, BiConsumer<float[], Integer> datos, Runnable alCambiar) {
        return empezar(new EscuchaRtl(s, c, sitio, p, baja, c.modoBaja(), datos, alCambiar));
    }
    private static EscuchaRtl empezar(EscuchaRtl e) {
        parar("");
        actual = e;
        e.receptor = ReceptorRtl.abrir(e.ahora(), new ReceptorRtl.Oyente() {
            @Override public void muestras(float[] iq, int n) { if (e.datos != null) e.datos.accept(iq, n); else e.audio.muestras(iq, n); }
            @Override public void estado(String t, boolean mal) { SwingUtilities.invokeLater(() -> { e.texto = t; if (mal) e.acabar(t); else e.alCambiar.run(); }); }
        });
        e.reloj.start();
        System.out.println("[RTL-SDR] " + (e.sat == null ? "" : e.sat.nombre() + ", ") + e.baja + " Hz, " + e.modo);
        return e;
    }
    static void parar(String motivo) { EscuchaRtl e = actual; actual = null; if (e != null) e.acabar(motivo); }

    private final BiConsumer<float[], Integer> datos;
    private EscuchaRtl(Satelites.Satelite s, Satelites.Canal c, Orbita.Sitio sitio, Orbita.Pase p, long baja, String modo, BiConsumer<float[], Integer> datos, Runnable alCambiar) {
        sat = s; canal = c; this.sitio = sitio; pase = p; this.baja = baja; this.modo = modo; this.datos = datos; this.alCambiar = alCambiar;
        audio = datos == null ? new AudioRtl(modo) : null;
        reloj = new javax.swing.Timer(200, e -> latido());
    }

    boolean activa() { return fin == null; }
    /** Por qué se ha parado («» = lo ha parado él). */
    String fin() { return fin == null ? "" : fin; }
    /** Lo que esté haciendo, si no es lo normal («Conectando con el RTL-SDR…»). */
    String texto() { return texto; }
    /** La frecuencia del satélite, sin lo que se corre; o la fija. */
    long baja() { return baja; }
    void baja(long hz) { baja = hz; latido(); }
    /** La frecuencia en la que está puesto ahora mismo. */
    double ahora() {
        if (sat == null) return baja;
        Orbita.Vista v = sat.orbita().desde(sitio, System.currentTimeMillis());
        return (v == null ? baja : v.seOye(baja)) + canal.corre();
    }
    double senal() { return audio == null ? 0 : audio.senal(); }
    ReceptorRtl receptor() { return receptor; }

    private void latido() {
        if (!activa()) return;
        if (pase != null && System.currentTimeMillis() > pase.pone() + 5_000) { acabar("El satélite ya se ha puesto"); return; }
        if (receptor != null) receptor.frecuencia(ahora());
    }
    private void acabar(String motivo) {
        if (fin != null) return;
        fin = motivo;
        reloj.stop();
        if (receptor != null) receptor.parar();
        if (audio != null) audio.close();
        if (actual == this) actual = null;
        alCambiar.run();
    }

    /** Ganancia, corrección y corriente para el amplificador de la antena. */
    static void ajustes(Component padre) {
        JComboBox<String> g = new JComboBox<>();
        g.addItem("Sola (recomendada)");
        for (int d : ReceptorRtl.ganancias()) g.addItem(String.format(java.util.Locale.GERMANY, "%.1f dB", d / 10.0));
        g.setSelectedIndex(Math.max(0, Math.min(g.getItemCount() - 1, LibroGuardiaUI.ConfigApp.getInt(ReceptorRtl.C_GANANCIA, -1) + 1)));
        JSpinner ppm = new JSpinner(new SpinnerNumberModel(LibroGuardiaUI.ConfigApp.getInt(ReceptorRtl.C_PPM, LibroGuardiaUI.ConfigApp.getInt("CASCADA_PPM", 0)), -200, 200, 1));
        JCheckBox bias = new JCheckBox("Dar corriente al amplificador de la antena (Bias-T)", "SI".equals(LibroGuardiaUI.ConfigApp.get(ReceptorRtl.C_BIAS, "NO")));
        bias.setToolTipText("Solo si tienes un amplificador que se alimenta por el cable de la antena. Con una antena en cortocircuito, no lo marques");
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(5, 5, 5, 5);
        c.anchor = GridBagConstraints.WEST;
        c.gridy = 0;
        p.add(new JLabel("Ganancia:"), c);
        p.add(g, c);
        c.gridy = 1;
        p.add(new JLabel("Corrección (ppm):"), c);
        p.add(ppm, c);
        c.gridy = 2;
        c.gridwidth = 2;
        p.add(bias, c);
        Object[] op = {"Guardar", "Cancelar"};
        if (JOptionPane.showOptionDialog(padre, p, "Ajustes del RTL-SDR", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[0]) != 0) return;
        LibroGuardiaUI.ConfigApp.put(ReceptorRtl.C_GANANCIA, "" + (g.getSelectedIndex() - 1));
        LibroGuardiaUI.ConfigApp.put(ReceptorRtl.C_PPM, "" + ppm.getValue());
        LibroGuardiaUI.ConfigApp.put(ReceptorRtl.C_BIAS, bias.isSelected() ? "SI" : "NO");
        if (actual() != null) actual().receptor.ajustar();
    }
}
