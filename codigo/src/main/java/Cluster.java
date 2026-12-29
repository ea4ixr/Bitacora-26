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

/** Cluster de Bitácora 26 y ON AIR */
class Cluster {
    final LibroGuardiaUI app;   // la ventana principal

    Cluster(LibroGuardiaUI app) {
        this.app = app;
    }

    // ===================== CLUSTER Y ON AIR =====================
    // El servidor de bitacora26.es guarda quién está en el aire. Solo con cuenta de Bitácora 26: todo va firmado
    // con la llave de este ordenador, y el nombre, el QTH y el locator los pone el servidor desde la ficha de la cuenta.
    CartelOnAir cartelOnAir;
    volatile boolean onAir = false;
    private javax.swing.Timer latidoOnAir, vigiaOnAir, sondeoCluster;
    private String ultimoEnvioOnAir = "";
    private long ultimoEnvioOnAirMs = 0;
    PanelCluster panelClusterMapa;
    JComponent envolturaDerechaRef;
    private JFrame ventanaCluster;
    private final java.util.List<OpCluster> operadoresCluster = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final java.util.List<PanelCluster> panelesCluster = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** Un operador en el aire, tal como lo devuelve el cluster. */
    record OpCluster(String op, String nombre, String qth, String grid, long tx, long rx, String banda, String modo, long desde, String pais, String info) {}

    /** País para la bandera: el que manda el operador, o (versiones anteriores) el de su indicativo. */
    private static String paisCluster(String pais, String op, String banda) {
        if (pais != null && pais.matches("[A-Za-z]{2}")) return pais.toUpperCase();
        String[] p = LibroGuardiaUI.paisDeIndicativo(op, banda);
        return p == null ? "" : p[0];
    }

    boolean cascadaAbierta() { return app.cat.panelCascada != null && app.cat.panelCascada.isVisible(); }

    /** Cartel rojo «ON AIR», como el de los estudios de radio: apagado casi no se ve; encendido, rojo brillante. */
    static class CartelOnAir extends JComponent {
        boolean encendido = false;
        private final boolean gris;   // 2.46: el del VFO que no se usa: siempre apagado, en gris
        CartelOnAir(boolean gris) {
            this.gris = gris;
            Dimension d = LibroGuardiaUI.PANTALLA_PEQUENA ? new Dimension(56, 20) : new Dimension(68, 23);
            setPreferredSize(d);
            setMinimumSize(d);
            if (!gris) setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }
        void setEncendido(boolean on) { encendido = on; repaint(); }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight(), m = 2;   // margen para el brillo, siempre dentro del componente
            int bw = w - 2 * m, bh = h - 2 * m;
            if (encendido) {
                for (int i = 2; i >= 1; i--) {   // brillo rojo alrededor (recogido)
                    g.setColor(new Color(255, 40, 40, 60 * (3 - i)));
                    g.fillRoundRect(m - i, m - i, bw + 2 * i, bh + 2 * i, 7 + i, 7 + i);
                }
                g.setPaint(new GradientPaint(0, m, new Color(236, 34, 42), 0, m + bh, new Color(190, 14, 24)));
                g.fillRoundRect(m, m, bw, bh, 7, 7);
                g.setColor(new Color(255, 120, 120));
            } else {
                g.setColor(gris ? new Color(20, 23, 29) : new Color(28, 17, 17));
                g.fillRoundRect(m, m, bw, bh, 7, 7);
                g.setColor(gris ? new Color(52, 57, 67) : new Color(70, 36, 36));
            }
            g.setStroke(new BasicStroke(1.4f));
            g.drawRoundRect(m, m, bw - 1, bh - 1, 7, 7);
            Font f = new Font("Arial", Font.BOLD, LibroGuardiaUI.PANTALLA_PEQUENA ? 10 : 11);
            java.util.Map<java.awt.font.TextAttribute, Object> at = new java.util.HashMap<>();
            at.put(java.awt.font.TextAttribute.TRACKING, 0.1);
            f = f.deriveFont(at);
            g.setFont(f);
            FontMetrics fm = g.getFontMetrics();
            String t = "ON AIR";
            int x = (w - fm.stringWidth(t)) / 2, y = (h - fm.getHeight()) / 2 + fm.getAscent();
            if (encendido) {
                g.setColor(new Color(255, 255, 255, 90));
                g.drawString(t, x, y + 1);
                g.setColor(Color.WHITE);
            } else {
                g.setColor(gris ? new Color(64, 70, 82) : new Color(118, 62, 62));
            }
            g.drawString(t, x, y);
            g.dispose();
        }
    }

    /** Indicativo con el que se sale al aire: en CB el de CB; en las demás bandas el de HF. */
    private String indicativoOnAir() {
        String[] d = app.leerDatosOperador(app.operadorActual == null ? "" : app.operadorActual);
        boolean cb = app.cbBanda != null && "CB".equalsIgnoreCase(String.valueOf(app.cbBanda.getSelectedItem()));
        String ind = cb ? d[1] : d[0];
        if (ind == null || ind.isBlank()) ind = cb ? d[0] : d[1];
        if (ind == null || ind.isBlank()) ind = app.operadorActual == null ? "" : app.operadorActual;
        return ind.trim().toUpperCase();
    }

    /** Cuenta de Bitácora 26 (de este ordenador) del indicativo con el que se sale al aire. "" si no hay. */
    private String cuentaOnAir(String ind) {
        boolean cb = app.cbBanda != null && "CB".equalsIgnoreCase(String.valueOf(app.cbBanda.getSelectedItem()));
        String base = CuentaBitacora.baseIndicativo(ind);
        String c = CuentaBitacora.cuentaDeIndicativo(base, cb ? "CB" : "HAM");
        return c.isEmpty() ? CuentaBitacora.cuentaDeIndicativo(base, null) : c;
    }

    /** Cuenta para ver el cluster: la de ON AIR, la del operador o, si no, cualquiera de este ordenador. "" si no hay ninguna. */
    String cuentaParaVer() {
        if (onAir && !ultimaCuentaOnAir.isEmpty()) return ultimaCuentaOnAir;
        String c = app.operadorActual == null || app.operadorActual.isBlank() ? "" : CuentaBitacora.cuentaB26DeOperador(app.operadorActual);
        if (c.isEmpty()) {
            java.util.List<String> l = CuentaBitacora.cuentasB26();
            c = l.isEmpty() ? "" : l.get(0);
        }
        return c;
    }

    void alternarOnAir() {
        if (!onAir && (app.operadorActual == null || app.operadorActual.isBlank())) {
            JOptionPane.showMessageDialog(app, "Elige primero un operador.", "ON AIR", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (!onAir && cuentaOnAir(indicativoOnAir()).isEmpty()) {
            JOptionPane.showMessageDialog(app, "<html>Para salir en el Cluster hace falta una <b>cuenta de Bitácora 26</b> con el indicativo <b>"
                    + indicativoOnAir() + "</b> en este ordenador.<br><br>"
                    + "En <b>Mi Estación → Operador (mis datos y mi cuenta)</b>: «Crear cuenta» o, si ya la tienes, «Ya tengo cuenta».<br>"
                    + "<span style='color:gray'>Así solo ven el Cluster los usuarios de Bitácora 26 y nadie puede salir con el indicativo de otro.</span></html>",
                    "ON AIR", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (!onAir && !pedirComentarioOnAir()) return;   // Cancelar: no se sale al aire
        onAir = !onAir;
        cartelOnAir.setEncendido(onAir);
        ultimoMotivoReporte = "";
        ClustersDX.reportar(onAir ? "===== ON AIR ENCENDIDO (versión " + LibroGuardiaUI.VERSION_APP + ") =====" : "===== ON AIR APAGADO =====");
        if (onAir) {
            ultimoEnvioOnAir = "";
            reiniciarAnunciosExternos();
            avisoOnAirPendiente = true;   // el mensaje de "estás en el Cluster" sale cuando el Cluster lo confirma
            app.lblEstado.setText("ON AIR: conectando con el Cluster…");
            enviarOnAir(true);
            // Se repite cada 60 s (si no, el cluster lo quita a los 3 min) y se avisa al momento si cambia la frecuencia o el modo
            if (latidoOnAir == null) {
                latidoOnAir = new javax.swing.Timer(60_000, e -> enviarOnAir(true));
                vigiaOnAir = new javax.swing.Timer(2_000, e -> enviarOnAir(false));
            }
            latidoOnAir.start();
            vigiaOnAir.start();
        } else {
            if (latidoOnAir != null) { latidoOnAir.stop(); vigiaOnAir.stop(); }
            String cuenta = ultimaCuentaOnAir;
            ultimaCuentaOnAir = "";
            if (!cuenta.isEmpty()) app.cat.hiloCluster.submit(() -> firmadoCluster(cuenta, "cluster_off", "{}"));
            apagarAnunciosExternos();
            app.lblEstado.setText("ON AIR apagado: ya no apareces en el Cluster.");
            SwingUtilities.invokeLater(() -> app.cat.hiloCluster.submit(this::leerCluster));
        }
    }

    String ultimoIndicativoOnAir = "";
    /** Cuenta con la que se está en el aire (para quitarse al apagar ON AIR o al cerrar el programa). */
    volatile String ultimaCuentaOnAir = "";

    /** Al cerrar el programa con ON AIR encendido: se avisa al cluster de que ya no se está en el aire. */
    void apagarAlCerrar() {
        String cuenta = ultimaCuentaOnAir;
        if (onAir && !cuenta.isEmpty()) firmadoCluster(cuenta, "cluster_off", "{}");
        if (onAir && anunciadoEnCb) quitarMiAnuncioCb();   // y fuera del Cluster CB
    }

    /** Comentario de la actividad que se ve en el Cluster (lo escribe el operador al pulsar ON AIR). */
    private String comentarioOnAir = "";

    /** Al encender ON AIR: cuadro para escribir qué se está haciendo. Devuelve false si se cancela. */
    private boolean pedirComentarioOnAir() {
        String claveAct = "ONAIR_COMENTARIO_" + String.valueOf(app.cbSelectorActividad == null ? "" : app.cbSelectorActividad.getSelectedItem()).replaceAll("[^A-Za-z0-9]", "_");
        String previo = LibroGuardiaUI.ConfigApp.get(claveAct, "");
        if (previo.isEmpty()) previo = comentarioOnAir;
        if (previo.isEmpty()) previo = LibroGuardiaUI.ConfigApp.get("ONAIR_COMENTARIO", "");
        JTextField txt = new JTextField(previo, 32);
        ((javax.swing.text.AbstractDocument) txt.getDocument()).setDocumentFilter(new javax.swing.text.DocumentFilter() {
            private String limpiar(String t) { return t == null ? "" : t.replaceAll("[{}<>\\p{Cntrl}]", ""); }
            @Override public void insertString(FilterBypass fb, int off, String t, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException {
                replace(fb, off, 0, t, a);
            }
            @Override public void replace(FilterBypass fb, int off, int len, String t, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException {
                t = limpiar(t);
                int cabe = 80 - (fb.getDocument().getLength() - len);
                if (t.length() > cabe) t = t.substring(0, Math.max(0, cabe));
                super.replace(fb, off, len, t, a);
            }
        });
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.add(new JLabel("<html><b>¿Qué estás haciendo?</b> Se verá en el Cluster junto a tu indicativo.<br>"
                + "<span style='color:gray'>Por ejemplo: «Activando castillo DCE M-012» o «Llamando CQ, 59 desde Madrid». Puedes dejarlo en blanco.</span></html>"), BorderLayout.NORTH);
        p.add(txt, BorderLayout.CENTER);
        p.add(new JLabel("<html><span style='color:gray'>Máximo 80 letras.</span></html>"), BorderLayout.SOUTH);
        SwingUtilities.invokeLater(txt::requestFocusInWindow);
        int r = JOptionPane.showConfirmDialog(app, p, "ON AIR", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return false;
        comentarioOnAir = txt.getText().trim();
        LibroGuardiaUI.ConfigApp.put("ONAIR_COMENTARIO", comentarioOnAir);
        LibroGuardiaUI.ConfigApp.put(claveAct, comentarioOnAir);   // cada actividad recuerda el suyo
        return true;
    }

    /** País (ISO de 2 letras) del operador para la bandera del cluster: por su indicativo de radioaficionado o la división de CB. */
    private static String paisParaCluster(String[] d) {
        String[] p = LibroGuardiaUI.paisDeIndicativo(d[0], "");
        if (p == null) p = LibroGuardiaUI.paisDeIndicativo(d[1], "CB");
        return p == null ? "" : p[0];
    }
    private boolean avisoOnAirPendiente = false;

    /** Manda al cluster quién soy y dónde estoy. Si "siempre" es false, solo si algo ha cambiado. */
    private void enviarOnAir(boolean siempre) {
        if (!onAir) return;
        anunciosExternos();
        String ind = indicativoOnAir();
        String cuenta = cuentaOnAir(ind);
        String[] d = app.leerDatosOperador(app.operadorActual == null ? "" : app.operadorActual);
        long tx = Math.max(0, app.cat.herciosDeTexto(app.txtFreqTx.getText()));
        long rx = Math.max(0, app.cat.herciosDeTexto(app.txtFreqRx.getText()));
        if (rx == 0) rx = tx;
        // Sin CAT también se sale en el cluster: si aún no hay frecuencia, se ve el indicativo, el nombre y la hora
        String pais = paisParaCluster(d);
        String banda = app.cbBanda.getSelectedItem() == null ? "" : app.cbBanda.getSelectedItem().toString();
        String modo = app.cbModo.getSelectedItem() == null ? "" : app.cbModo.getSelectedItem().toString();
        // El nombre, el QTH y el locator no se mandan: los pone el servidor desde la ficha de la cuenta
        String json = "{\"op\":\"" + app.jsonTexto(ind) + "\",\"tx\":" + tx + ",\"rx\":" + rx
                + ",\"banda\":\"" + app.jsonTexto(banda) + "\",\"modo\":\"" + app.jsonTexto(modo) + "\",\"pais\":\"" + app.jsonTexto(pais)
                + "\",\"info\":\"" + app.jsonTexto(comentarioOnAir)
                + "\",\"operador\":\"" + app.jsonTexto(LibroGuardiaUI.operadorActual == null ? "" : LibroGuardiaUI.operadorActual) + "\"}";
        if (!siempre && json.equals(ultimoEnvioOnAir) && cuenta.equals(ultimaCuentaOnAir)) return;
        // Al girar el dial no se manda cada paso: como mucho, cada 2 segundos
        if (!siempre && System.currentTimeMillis() - ultimoEnvioOnAirMs < 1_800) return;
        String antes = ultimaCuentaOnAir;
        ultimoEnvioOnAir = json;
        ultimoEnvioOnAirMs = System.currentTimeMillis();
        ultimoIndicativoOnAir = ind;
        ultimaCuentaOnAir = cuenta;
        app.cat.hiloCluster.submit(() -> {
            // Si ha cambiado la cuenta (p. ej. de HF a CB), la anterior deja de estar en el aire
            if (!antes.isEmpty() && !antes.equals(cuenta)) firmadoCluster(antes, "cluster_off", "{}");
            if (cuenta.isEmpty()) {
                SwingUtilities.invokeLater(() -> {
                    if (onAir) app.lblEstado.setText("ON AIR: no hay cuenta de Bitácora 26 de " + ind + " en este ordenador; no sales en el Cluster.");
                });
                return;
            }
            String[] r = firmadoCluster(cuenta, "cluster_on", json);
            boolean ok = "200".equals(r[0]);
            SwingUtilities.invokeLater(() -> {
                if (!ok && onAir) app.lblEstado.setText("0".equals(r[0])
                        ? "ON AIR: no se puede conectar con el Cluster (¿hay internet?). Se seguirá intentando."
                        : "ON AIR: " + CuentaBitacora.errorJson(r));
                if (ok && onAir && avisoOnAirPendiente) {
                    avisoOnAirPendiente = false;
                    app.lblEstado.setText("ON AIR: estás en el Cluster de Bitácora 26 como " + ind + ".");
                }
            });
            if (ok) ponerLista(r[1]);   // la respuesta ya trae quién está en el aire
        });
    }

    // ===================== ON AIR: ANUNCIOS EN EL CLUSTER CB Y EN DX FUN =====================
    // - En CB: anuncio en el Cluster CB (de Bitácora 26). Sale enseguida (con la frecuencia quieta 10 s), se renueva
    //   cada 50 minutos mientras ON AIR siga encendido y va uno nuevo al cambiar de frecuencia o de modo. Al apagar, se quita.
    //   En una actividad del radioclub se anuncia el indicativo del radioclub y en el comentario va el nombre de la actividad.
    // - En una actividad del radioclub (fuera de CB): anuncio en DX Fun. Lo pone el operador (entra en DX Fun con su
    //   indicativo) y lo anunciado es el indicativo del radioclub (p. ej. EA4RCS), con el nombre de la actividad.
    //   Para no saturar DX Fun: frecuencia quieta 20 s, como mínimo 5 minutos entre anuncios y se renueva cada 30 minutos.
    private static final long CB_QUIETO_MS = 10_000, CB_RENOVAR_MS = 50 * 60_000L;
    private static final long DXFUN_QUIETO_MS = 20_000, DXFUN_MINIMO_MS = 5 * 60_000L, DXFUN_RENOVAR_MS = 30 * 60_000L;
    private String claveVista = "";            // frecuencia (kHz) y modo que se ven ahora
    private long claveVistaDesdeMs;            // desde cuándo están quietos
    private volatile String ultimoCbClave = "", ultimoDxFunClave = "";
    private volatile long ultimoCbMs, ultimoDxFunMs;
    private volatile boolean anuncioExternoEnCurso;
    private volatile boolean anunciadoEnCb;
    private volatile long idCbOnAir = -1;     // número del anuncio que ha puesto ON AIR en el Cluster CB
    private ClustersDX dxOnAir;               // conexión propia con DX Fun (solo si no hay otra abierta)
    private int numActividadVista = Integer.MIN_VALUE;
    private boolean actividadEsRC;
    private String nombreActividadVista = "";

    private void reiniciarAnunciosExternos() {
        claveVista = ""; ultimoCbClave = ""; ultimoDxFunClave = ""; numActividadVista = Integer.MIN_VALUE;
        ultimoCbMs = 0; ultimoDxFunMs = 0; anunciadoEnCb = false;
    }

    private void apagarAnunciosExternos() {
        boolean quitarCb = anunciadoEnCb;
        anunciadoEnCb = false;
        if (quitarCb) app.cat.hiloCluster.submit(this::quitarMiAnuncioCb);
        if (dxOnAir != null) { ClustersDX d = dxOnAir; dxOnAir = null; app.cat.hiloCluster.submit(d::pararTodo); }
    }

    private String ultimoMotivoReporte = "";
    /** Reporte de ON AIR (1.96): apunta el motivo solo cuando cambia (se mira cada 2 s). */
    private void motivo(String m) {
        if (m.equals(ultimoMotivoReporte)) return;
        ultimoMotivoReporte = m;
        ClustersDX.reportar("ON AIR: " + m);
    }

    /** Se mira cada 2 segundos mientras ON AIR esté encendido. */
    private void anunciosExternos() {
        if (!onAir) return;
        if (anuncioExternoEnCurso) { motivo("esperando a que termine el anuncio anterior"); return; }
        long hz = Math.max(0, app.cat.herciosDeTexto(app.txtFreqTx.getText()));
        if (hz <= 0) { motivo("no hay frecuencia (texto TX: «" + app.txtFreqTx.getText() + "»)"); return; }
        String banda = app.cbBanda.getSelectedItem() == null ? "" : app.cbBanda.getSelectedItem().toString();
        String modo = app.cbModo.getSelectedItem() == null ? "" : app.cbModo.getSelectedItem().toString();
        boolean cb = "CB".equalsIgnoreCase(banda);
        int num = app.obtenerNumeralDeActividadDesdeSeleccion();
        if (num != numActividadVista) {   // solo se pregunta a la base de datos al cambiar de actividad
            numActividadVista = num;
            actividadEsRC = num > 0 && app.radioclub.esActividadDelRadioclub(num);
            nombreActividadVista = actividadEsRC ? app.radioclub.nombreDeActividad(num) : "";
        }
        boolean actRC = actividadEsRC;
        long ahora = System.currentTimeMillis();
        // Al salir de CB con ON AIR encendido, se quita el anuncio del Cluster CB
        if (!cb && anunciadoEnCb) { anunciadoEnCb = false; ultimoCbClave = ""; app.cat.hiloCluster.submit(this::quitarMiAnuncioCb); }
        String clave = (hz / 1000) + "|" + modo;
        if (!clave.equals(claveVista)) { claveVista = clave; claveVistaDesdeMs = ahora; motivo("frecuencia/modo nuevos: " + clave + " · actividad " + num + (actRC ? " (del radioclub: " + nombreActividadVista + ")" : " (NO es del radioclub)") + " · banda " + banda); return; }
        long quieto = ahora - claveVistaDesdeMs;
        String actividad = actRC ? nombreActividadVista : "";
        if (!cb && !actRC) motivo("la actividad elegida no es del radioclub: en DX Fun solo se anuncian las actividades del radioclub");
        if (cb) {
            boolean cambio = !clave.equals(ultimoCbClave);
            if ((cambio && quieto >= CB_QUIETO_MS) || (!cambio && ahora - ultimoCbMs >= CB_RENOVAR_MS)) {
                String dx = actRC ? app.radioclub.indicativoRcEnUso() : indicativoOnAir();
                if (dx.isEmpty()) dx = indicativoOnAir();
                String info = actRC ? actividad : comentarioOnAir;
                ultimoCbClave = clave; ultimoCbMs = ahora;
                final String fdx = dx;
                anuncioExternoEnCurso = true;
                app.cat.hiloCluster.submit(() -> {
                    try {
                        // El servidor no deja dos anuncios propios a la vez: se quita antes el que puso ON AIR
                        if (anunciadoEnCb) quitarMiAnuncioCb();
                        String r = anunciarCb(fdx, hz, modo, info);
                        if (r == null) { anunciadoEnCb = true; idCbOnAir = idAnuncioCb(ultimaRespuestaCb, fdx, hz); }
                        SwingUtilities.invokeLater(() -> {
                            if (!onAir) return;
                            app.lblEstado.setText(r == null ? "ON AIR: anunciado en el Cluster CB (" + fdx + " " + String.format(java.util.Locale.ROOT, "%.3f", hz / 1e6) + " MHz)."
                                    : "ON AIR: no se ha podido anunciar en el Cluster CB (" + r + "). Se volverá a intentar.");
                        });
                        if (r != null) ultimoCbClave = "";   // se reintenta en la próxima vuelta
                    } finally { anuncioExternoEnCurso = false; }
                });
            }
        } else if (actRC) {
            boolean cambio = !clave.equals(ultimoDxFunClave);
            boolean toca = ahora - ultimoDxFunMs >= DXFUN_MINIMO_MS
                    && ((cambio && quieto >= DXFUN_QUIETO_MS) || ahora - ultimoDxFunMs >= DXFUN_RENOVAR_MS);
            if (!toca) {
                motivo(!cambio ? "DX Fun: ya anunciado en " + clave + "; se renueva a los 30 min"
                        : quieto < DXFUN_QUIETO_MS ? "DX Fun: esperando 20 s con la frecuencia quieta"
                        : "DX Fun: esperando (mínimo 5 min entre anuncios)");
                return;
            }
            String dx = app.radioclub.indicativoRcEnUso();
            String[] d = app.leerDatosOperador(app.operadorActual == null ? "" : app.operadorActual);
            String yo = d == null || d[0] == null ? "" : d[0].trim().toUpperCase(java.util.Locale.ROOT);   // quien anuncia: el operador
            if (dx.isEmpty() || yo.isEmpty()) { motivo("DX Fun: falta el indicativo del radioclub («" + dx + "») o el del operador («" + yo + "»)"); return; }
            String comentario = (actividad.isEmpty() ? comentarioOnAir : actividad);
            if (!modo.isEmpty() && (comentario + " " + modo).length() <= 30) comentario = comentario + " " + modo;
            if (comentario.length() > 30) comentario = comentario.substring(0, 30);
            ClustersDX conexion = conexionDxFun(yo);
            motivo("DX Fun: toca anunciar " + dx + " (" + comentario + ") · conexión: "
                    + (conexion == null ? "todavía conectando, se mira en 1 minuto" : conexion == dxOnAir ? "propia de ON AIR" : "la de la ventana Cluster o la del mapa"));
            if (conexion == null) {   // conectando: se vuelve a mirar en 1 minuto
                ultimoDxFunMs = ahora - DXFUN_MINIMO_MS + 60_000;
                return;
            }
            final String fcom = comentario;
            ultimoDxFunClave = clave; ultimoDxFunMs = ahora;
            anuncioExternoEnCurso = true;
            app.cat.hiloCluster.submit(() -> {
                try {
                    ultimoMotivoReporte = "";
                    String r = conexion.anunciar("DXFUN", hz / 1000.0, dx, fcom);
                    boolean repetido = r != null && r.toLowerCase(java.util.Locale.ROOT).contains("dup");
                    if (r != null && !repetido) {   // no ha salido: se vuelve a probar en 1 minuto (no en 5)
                        ultimoDxFunClave = "";
                        ultimoDxFunMs = System.currentTimeMillis() - DXFUN_MINIMO_MS + 60_000;
                    }
                    SwingUtilities.invokeLater(() -> {
                        if (!onAir) return;
                        app.lblEstado.setText(r == null || repetido
                                ? "ON AIR: " + yo + " ha anunciado " + dx + " en DX Fun (" + String.format(java.util.Locale.ROOT, "%.1f", hz / 1000.0) + " kHz, " + fcom + ")."
                                : "ON AIR: DX Fun no ha aceptado el anuncio (" + r + "). Se volverá a intentar más tarde.");
                    });
                } finally { anuncioExternoEnCurso = false; }
            });
        }
    }

    /** Conexión con DX Fun ya abierta con el indicativo del operador: la de la ventana Cluster, la de debajo del mapa o una propia. null si aún se está conectando. */
    private ClustersDX conexionDxFun(String yo) {
        // Una sola conexión con DX Fun: si entran dos con el mismo indicativo, el clúster echa a una y se quitan el sitio
        ClustersDX otra = null;
        if (ventanaClusters != null && ventanaClusters.isShowing() && ventanaClusters.conexiones().tiene("DXFUN")) otra = ventanaClusters.conexiones();
        else if (dxMini != null && miniConectado && dxMini.tiene("DXFUN")) otra = dxMini;
        if (otra != null) {
            if (dxOnAir != null) { ClustersDX d = dxOnAir; dxOnAir = null; app.cat.hiloCluster.submit(d::pararTodo); }
            return otra.conectado("DXFUN") ? otra : null;   // conectando: se vuelve a mirar en 1 minuto
        }
        if (dxOnAir == null) dxOnAir = new ClustersDX(new ClustersDX.Oyente() {
            @Override public void aviso(ClustersDX.Aviso a) { }
            @Override public void estado(String id, boolean ok, String texto) { }
        });
        if (dxOnAir.conectado("DXFUN")) return dxOnAir;
        if (!dxOnAir.tiene("DXFUN")) {
            ClustersDX.Fuente f = ClustersDX.fuente("DXFUN");
            if (f != null) dxOnAir.conectar(f, yo);
        }
        return null;
    }

    /** Petición firmada al cluster; si se corta la conexión, se prueba otra vez al momento. */
    private String[] firmadoCluster(String cuenta, String accion, String datos) {
        String[] r = app.cuentaB26.firmadoB26(cuenta, accion, datos);
        if ("0".equals(r[0])) r = app.cuentaB26.firmadoB26(cuenta, accion, datos);
        return r;
    }

    /** Por qué no se ve el cluster ("" si se ve bien). */
    private volatile String motivoCluster = "";

    /** Pide al cluster la lista de operadores en el aire y la pone en los paneles. */
    private void leerCluster() {
        String cuenta = cuentaParaVer();
        if (cuenta.isEmpty()) {
            motivoCluster = "necesitas una cuenta de Bitácora 26 para verlo";
            SwingUtilities.invokeLater(() -> { operadoresCluster.clear(); for (PanelCluster p : panelesCluster) p.actualizar(false); });
            return;
        }
        String[] r = firmadoCluster(cuenta, "cluster_ver", "{}");
        leerClusterCb(cuenta);
        if ("200".equals(r[0])) { ponerLista(r[1]); return; }
        motivoCluster = "0".equals(r[0]) ? "sin conexión" : CuentaBitacora.errorJson(r);
        SwingUtilities.invokeLater(() -> { for (PanelCluster p : panelesCluster) p.actualizar(false); });
    }

    /** Pone en los paneles la lista que devuelve el servidor. */
    private void ponerLista(String cuerpo) {
        java.util.List<OpCluster> lista = new ArrayList<>();
        // Cada operador va entre llaves dentro de "operadores": [ {...}, {...} ]
        int ini = cuerpo.indexOf("\"operadores\"");
        Matcher m = Pattern.compile("\\{[^{}]*\\}").matcher(ini < 0 ? "" : cuerpo.substring(ini));
        while (m.find()) {
            String o = m.group();
            lista.add(new OpCluster(app.campoJson(o, "op"), app.campoJson(o, "nombre"), app.campoJson(o, "qth"), app.campoJson(o, "grid"),
                    app.numeroJson(o, "tx"), app.numeroJson(o, "rx"), app.campoJson(o, "banda"), app.campoJson(o, "modo"), app.numeroJson(o, "desde"), paisCluster(app.campoJson(o, "pais"), app.campoJson(o, "op"), app.campoJson(o, "banda")), app.campoJson(o, "info")));
        }
        motivoCluster = "";
        SwingUtilities.invokeLater(() -> {
            operadoresCluster.clear(); operadoresCluster.addAll(lista);
            for (PanelCluster p : panelesCluster) p.actualizar(true);
        });
    }

    /** Se pregunta al cluster cada 15 s mientras se esté viendo en algún sitio. */
    private void asegurarSondeoCluster() {
        if (sondeoCluster != null) return;
        sondeoCluster = new javax.swing.Timer(15_000, e -> {
            boolean visto = false;
            for (PanelCluster p : panelesCluster) if (p.isShowing()) visto = true;
            if (visto) app.cat.hiloCluster.submit(this::leerCluster);
        });
        sondeoCluster.start();
    }

    /** Cluster debajo del mapa: solo con la cascada abierta (2.46: el botón Cluster abre la ventana). */
    void actualizarClusterIncrustado() {
        if (envolturaDerechaRef != null) { envolturaDerechaRef.revalidate(); envolturaDerechaRef.repaint(); }
        if (cascadaAbierta()) app.cat.hiloCluster.submit(this::leerCluster);
        app.revalidate();
        app.repaint();
    }

    private VentanaClusters ventanaClusters;

    // ---- Cluster de debajo del mapa: además de los usuarios de Bitácora 26, los avisos de los clústeres DX (URE, DXFun...) ----
    private ClustersDX dxMini;
    private final java.util.List<ClustersDX.Aviso> avisosMini = java.util.Collections.synchronizedList(new ArrayList<>());
    private boolean miniConectado = false;

    /** Conecta los clústeres DX mientras se ve el cluster de debajo del mapa (si la ventana Cluster está abierta, usa los suyos). */
    void gestionarClusterMini(boolean seVe) {
        boolean ventanaAbierta = ventanaClusters != null && ventanaClusters.isShowing();
        boolean quiere = seVe && !ventanaAbierta;
        if (quiere == miniConectado) return;
        miniConectado = quiere;
        if (!quiere) { if (dxMini != null) dxMini.pararTodo(); return; }
        if (dxMini == null) dxMini = new ClustersDX(new ClustersDX.Oyente() {
            @Override public void aviso(ClustersDX.Aviso a) {
                synchronized (avisosMini) {
                    avisosMini.add(0, a);
                    while (avisosMini.size() > 800) avisosMini.remove(avisosMini.size() - 1);
                }
            }
            @Override public void estado(String id, boolean ok, String texto) { }
        });
        String[] d = app.leerDatosOperador(app.operadorActual == null ? "" : app.operadorActual);
        String hf = d == null || d[0] == null ? "" : d[0].trim().toUpperCase(java.util.Locale.ROOT);
        String cb = d == null || d.length < 2 || d[1] == null || d[1].isBlank() ? hf : d[1].trim().toUpperCase(java.util.Locale.ROOT);
        for (ClustersDX.Fuente f : ClustersDX.FUENTES) {
            if (ClustersDX.activa(f) && !"RBN".equals(f.id())) dxMini.conectar(f, f.cb() ? cb : hf);   // RBN manda demasiados para este hueco
        }
    }

    /** Avisos de los últimos 30 minutos, uno por indicativo (el más nuevo), lo más reciente arriba. */
    java.util.List<ClustersDX.Aviso> avisosRecientes() {
        java.util.List<ClustersDX.Aviso> todos;
        if (ventanaClusters != null && ventanaClusters.isShowing()) todos = ventanaClusters.copiaAvisos();
        else synchronized (avisosMini) { todos = new ArrayList<>(avisosMini); }
        long limite = System.currentTimeMillis() - 30 * 60_000L;
        java.util.Map<String, ClustersDX.Aviso> uno = new java.util.LinkedHashMap<>();
        todos.sort((x, y) -> Long.compare(y.ms(), x.ms()));
        for (ClustersDX.Aviso a : todos) {
            if (a.ms() < limite || "RBN".equals(a.fuente())) continue;
            uno.putIfAbsent(a.dx(), a);
            if (uno.size() >= 80) break;
        }
        return new ArrayList<>(uno.values());
    }

    /** Ventana Cluster con una pestaña por clúster (Bitácora 26, URE, DXFun, RBN) y filtros. */
    void abrirVentanaCluster() {
        if (ventanaClusters == null) ventanaClusters = new VentanaClusters(app, this);
        ventanaClusters.setVisible(true);
        ventanaClusters.toFront();
        pedirLectura();
    }

    /** Pide al servidor la lista de Bitácora 26 en el aire (sin esperar). */
    void pedirLectura() { app.cat.hiloCluster.submit(this::leerCluster); }

    /** Los operadores de Bitácora 26 en el aire, como avisos de la ventana Cluster. */
    java.util.List<ClustersDX.Aviso> avisosBitacora26() {
        java.util.List<ClustersDX.Aviso> l = new ArrayList<>();
        for (OpCluster o : operadoresCluster) {
            String[] p = LibroGuardiaUI.paisDeIndicativo(o.op(), o.banda());
            String entidad = p == null ? "" : p[1];
            String banda = o.tx() > 0 ? ClustersDX.banda(o.tx()) : (o.banda() == null ? "" : o.banda());
            if (banda.isEmpty() && o.banda() != null) banda = o.banda();
            String modo = o.modo() == null || o.modo().isBlank() ? (o.tx() > 0 ? ClustersDX.modo(o.tx(), "") : "") : o.modo().toUpperCase(java.util.Locale.ROOT);
            l.add(new ClustersDX.Aviso(o.desde() > 0 ? o.desde() * 1000 : System.currentTimeMillis(), o.tx(), o.op(), modo,
                    o.info() == null ? "" : o.info(), "", "Bitácora 26", p == null ? "" : p[0], entidad, ClustersDX.continente(entidad), banda));
        }
        return l;
    }

    // ------------------------------------------------------------------ Cluster CB (anuncios de banda ciudadana)
    private volatile java.util.List<ClustersDX.Aviso> avisosCb = java.util.List.of();
    volatile boolean cbConectado;

    /** Los anuncios del Cluster CB (para la pestaña «Cluster CB» de la ventana Cluster). */
    java.util.List<ClustersDX.Aviso> avisosClusterCb() { return avisosCb; }

    private void leerClusterCb(String cuenta) {
        String[] r = firmadoCluster(cuenta, "cb_ver", "{}");
        cbConectado = "200".equals(r[0]);
        if (cbConectado) avisosCb = avisosDeCb(r[1]);
        String[] rd = firmadoCluster(cuenta, "dx_ver", "{}");   // anuncios DX de los usuarios (servidor nuevo; si no lo tiene, nada)
        if ("200".equals(rd[0])) avisosDx = avisosDeDx(rd[1]);
    }

    // ------------------------------------------------------------------ Anuncios DX de los usuarios en el cluster Bitácora 26
    private volatile java.util.List<ClustersDX.Aviso> avisosDx = java.util.List.of();

    /** Estaciones DX anunciadas por los usuarios (pestaña «Bitácora 26»). */
    java.util.List<ClustersDX.Aviso> avisosClusterDx() { return avisosDx; }

    private java.util.List<ClustersDX.Aviso> avisosDeDx(String cuerpo) {
        java.util.List<ClustersDX.Aviso> l = new ArrayList<>();
        int ini = cuerpo.indexOf("\"anuncios\"");
        Matcher m = Pattern.compile("\\{[^{}]*\\}").matcher(ini < 0 ? "" : cuerpo.substring(ini));
        while (m.find()) {
            String o = m.group();
            String dx = app.campoJson(o, "dx");
            long hz = app.numeroJson(o, "hz");
            String banda = ClustersDX.banda(hz);
            String[] p = LibroGuardiaUI.paisDeIndicativo(dx, banda);
            String entidad = p == null ? "" : p[1];
            l.add(new ClustersDX.Aviso(app.numeroJson(o, "t") * 1000, hz, dx, app.campoJson(o, "modo"), app.campoJson(o, "info"),
                    app.campoJson(o, "anuncia"), "Bitácora 26", p == null ? "" : p[0], entidad, ClustersDX.continente(entidad), banda));
        }
        return l;
    }

    /** Anuncia una estación DX en el cluster de Bitácora 26. Devuelve null si ha ido bien, o el motivo. No llamar desde la pantalla. */
    String anunciarDx(String dx, long hz, String info) {
        String cuenta = cuentaParaVer();
        if (cuenta.isEmpty()) return "necesitas una cuenta de Bitácora 26 para anunciar";
        String json = "{\"dx\":\"" + app.jsonTexto(dx) + "\",\"hz\":" + hz + ",\"info\":\"" + app.jsonTexto(info == null ? "" : info) + "\"}";
        String[] r = firmadoCluster(cuenta, "dx_anunciar", json);
        if ("200".equals(r[0])) { avisosDx = avisosDeDx(r[1]); return null; }
        return "0".equals(r[0]) ? "sin conexión con Bitácora 26" : CuentaBitacora.errorJson(r);
    }

    private java.util.List<ClustersDX.Aviso> avisosDeCb(String cuerpo) {
        java.util.List<ClustersDX.Aviso> l = new ArrayList<>();
        int ini = cuerpo.indexOf("\"anuncios\"");
        Matcher m = Pattern.compile("\\{[^{}]*\\}").matcher(ini < 0 ? "" : cuerpo.substring(ini));
        while (m.find()) {
            String o = m.group();
            String dx = app.campoJson(o, "dx");
            String[] p = LibroGuardiaUI.paisDeIndicativo(dx, "CB");
            String entidad = p == null ? "" : p[1];
            String iso = app.campoJson(o, "pais");
            l.add(new ClustersDX.Aviso(app.numeroJson(o, "t") * 1000, app.numeroJson(o, "hz"), dx, app.campoJson(o, "modo"),
                    app.campoJson(o, "info"), app.campoJson(o, "anuncia"), "Cluster CB",
                    iso.isEmpty() && p != null ? p[0] : iso.toLowerCase(java.util.Locale.ROOT), entidad, ClustersDX.continente(entidad), "CB"));
        }
        return l;
    }

    /** Pone un anuncio en el Cluster CB. Devuelve null si ha ido bien, o el motivo. No llamar desde la pantalla. */
    String anunciarCb(String dx, long hz, String modo, String info) {
        String cuenta = cuentaParaVer();
        if (cuenta.isEmpty()) return "necesitas una cuenta de Bitácora 26 para anunciar";
        String[] p = LibroGuardiaUI.paisDeIndicativo(dx, "CB");
        String json = "{\"dx\":\"" + app.jsonTexto(dx) + "\",\"hz\":" + hz + ",\"modo\":\"" + app.jsonTexto(modo == null ? "" : modo)
                + "\",\"pais\":\"" + app.jsonTexto(p == null ? "" : p[0]) + "\",\"info\":\"" + app.jsonTexto(info == null ? "" : info)
                + "\",\"op\":\"" + app.jsonTexto(app.operadorActual == null ? "" : app.operadorActual) + "\"}";
        String[] r = firmadoCluster(cuenta, "cb_anunciar", json);
        if ("200".equals(r[0])) { ultimaRespuestaCb = r[1]; avisosCb = avisosDeCb(r[1]); return null; }
        return "0".equals(r[0]) ? "sin conexión con Bitácora 26" : CuentaBitacora.errorJson(r);
    }

    private volatile String ultimaRespuestaCb = "";

    /** Busca en la respuesta del servidor el número del anuncio de ese indicativo y frecuencia (el más nuevo). */
    static long idAnuncioCb(String json, String dx, long hz) {
        long id = -1;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "\"id\":\\s*(\\d+),\\s*\"dx\":\\s*\"([^\"]*)\",\\s*\"hz\":\\s*(\\d+)").matcher(json == null ? "" : json);
        while (m.find()) {
            if (m.group(2).equalsIgnoreCase(dx.trim()) && Long.parseLong(m.group(3)) == hz) id = Math.max(id, Long.parseLong(m.group(1)));
        }
        return id;
    }

    /** Quita solo el anuncio que puso ON AIR (no los que hayas puesto a mano para otras estaciones). No llamar desde la pantalla. */
    void quitarMiAnuncioCb() {
        long id = idCbOnAir;
        anunciadoEnCb = false;
        idCbOnAir = -1;
        if (id < 0) return;
        String cuenta = cuentaParaVer();
        if (cuenta.isEmpty()) return;
        String[] r = firmadoCluster(cuenta, "cb_quitar", "{\"id\":" + id + "}");
        if ("200".equals(r[0])) leerClusterCb(cuenta);
    }

    /** Quita mis anuncios del Cluster CB. Devuelve cuántos se han quitado (-1 si ha fallado). No llamar desde la pantalla. */
    int quitarAnunciosCb() {
        String cuenta = cuentaParaVer();
        if (cuenta.isEmpty()) return -1;
        String[] r = firmadoCluster(cuenta, "cb_quitar", "{}");
        if (!"200".equals(r[0])) return -1;
        leerClusterCb(cuenta);
        return (int) app.numeroJson(r[1], "quitados");
    }

    /** Clic en un aviso de la ventana Cluster: se prepara el contacto como con un operador de Bitácora 26. */
    void irA(ClustersDX.Aviso a) {
        if ("Bitácora 26".equals(a.fuente())) {
            for (OpCluster o : operadoresCluster) if (o.op().equalsIgnoreCase(a.dx())) { irAOperadorCluster(o); return; }
        }
        String modo = "Otros digitales".equals(a.modo()) ? "" : a.modo();
        irAOperadorCluster(new OpCluster(a.dx(), "", "", "", a.hz(), a.hz(), a.banda(), modo, 0, a.iso(), a.comentario()));
        // 2.49: en POTA y SOTA, el parque o la cima va al comentario del contacto (sin pisar lo que haya escrito el usuario)
        String ya = app.txtComentario.getText().trim();
        if (ya.isEmpty() || ya.matches("(POTA|SOTA) \\S+")) app.txtComentario.setText(a.ref().isEmpty() ? "" : a.fuente() + " " + a.ref());
        if (!a.ref().isEmpty()) {      // 2.64 (Javier): y el QTH y el locator son los del parque o la cima
            app.lugarDelAviso(a.dx(), a.lugar(), a.grid());
            if (a.grid().isEmpty() && a.fuente().equals("SOTA")) {
                Thread t = new Thread(() -> {
                    String g = SpotsParques.locatorDeCima(a.ref());
                    if (!g.isEmpty()) SwingUtilities.invokeLater(() -> { if (app.txtIndicativo.getText().trim().equalsIgnoreCase(a.dx()) && app.txtGrid.getText().isBlank()) app.lugarDelAviso(a.dx(), a.lugar(), g); });
                }, "LocatorDeCima");
                t.setDaemon(true);
                t.start();
            }
        }
        if (!a.ref().isEmpty()) app.lblEstado.setText(app.lblEstado.getText().replace(" preparado", " preparado (" + a.fuente() + " " + a.ref() + ")"));
    }

    /**
     * "Ir" a un operador del cluster: mi TX en su RX y mi RX en su TX, con su banda y su modo; el contacto se rellena
     * con sus datos y, con CAT, la emisora va allí (en split si TX y RX son distintas). La cascada sigue a la emisora.
     */
    private void irAOperadorCluster(OpCluster o) {
        long suTx = o.tx(), suRx = o.rx() > 0 ? o.rx() : o.tx();
        long miTx = suRx, miRx = suTx;
        boolean hayFrecuencia = suTx > 0;
        String banda = app.normalizarOpcion(o.banda(), app.BANDAS), modo = app.normalizarOpcion(o.modo(), app.MODOS);
        if (app.cat.comboContiene(app.cbBanda, banda)) app.cbBanda.setSelectedItem(banda);
        if (app.cat.comboContiene(app.cbModo, modo)) app.cbModo.setSelectedItem(modo);
        if (hayFrecuencia) {
            app.cat.frecuenciaPorPrograma = true;
            try {
                app.txtFreqTx.setText(String.format(java.util.Locale.GERMANY, "%,d", miTx));
                app.txtFreqRx.setText(String.format(java.util.Locale.GERMANY, "%,d", miRx));
            } finally { app.cat.frecuenciaPorPrograma = false; }
            app.cat.ultimaCifraEscritaMs = System.currentTimeMillis();
        }
        app.txtIndicativo.setText(o.op());
        // Cuando termine la búsqueda normal del indicativo, se completa con lo que da el cluster (solo lo vacío)
        javax.swing.Timer completar = new javax.swing.Timer(900, e -> {
            if (!app.txtIndicativo.getText().trim().equalsIgnoreCase(o.op())) return;
            if (app.txtNombre.getText().isBlank() && !o.nombre().isBlank()) app.txtNombre.setText(o.nombre().toUpperCase());
            if (app.txtQth.getText().isBlank() && !o.qth().isBlank()) app.txtQth.setText(o.qth().toUpperCase());
            if (app.txtGrid.getText().isBlank() && !o.grid().isBlank()) app.txtGrid.setText(o.grid().toUpperCase());
        });
        completar.setRepeats(false);
        completar.start();
        // El cursor se queda en el indicativo: con pulsar Intro se guarda el contacto
        SwingUtilities.invokeLater(() -> { app.txtIndicativo.requestFocusInWindow(); app.txtIndicativo.setCaretPosition(app.txtIndicativo.getText().length()); });
        if (app.catConectado && hayFrecuencia) {
            final int tx = (int) miTx, rx = (int) miRx;
            final int codModo = app.cat.codigoModoOmniRig(modo, miRx);
            app.cat.enviarOrden("Cluster: " + o.op(), rig -> {
                if (tx != rx) try {
                    rig.splitMode(rx, tx);
                    if (codModo != 0) { rig.put("Mode", codModo); rig.splitMode(rx, tx); }   // 2.50: al cambiar de modo, la FT-891 mueve la frecuencia
                    return;
                } catch (Exception noTieneSplit) { }
                ControlEmisora.ponerFrecuenciaYModo(rig, rx, codModo);
            });
        }
        app.cat.refrescarFrontal();
        app.lblEstado.setText("Cluster: contacto con " + o.op() + " preparado" + (hayFrecuencia ? " · TX " + app.txtFreqTx.getText() + " · RX " + app.txtFreqRx.getText() : "")
                + (banda.isBlank() ? "" : " · " + banda + " " + modo) + " · pulsa Intro para guardarlo");
    }

    /** Lista del cluster (se usa en la ventana y debajo del mapa). Pinchando en un operador se prepara el contacto. */
    class PanelCluster extends JPanel {
        /** true = el de debajo del mapa: solo bandera, Operador, Frecuencia y Comentario. */
        private final boolean corto;
        private final DefaultTableModel modelo;
        // Si cabe, la tabla ocupa todo el ancho; si no, aparece la barra para desplazarla de lado
        private final JTable tabla = new JTable() {
            @Override public boolean getScrollableTracksViewportWidth() {
                return getParent() != null && getParent().getWidth() > getPreferredSize().width;
            }
        };
        private final JLabel cabecera = new JLabel(" ");
        private final java.util.List<OpCluster> filas = new ArrayList<>();
        private final java.util.List<ClustersDX.Aviso> filasDx = new ArrayList<>();
        private boolean ultimaConexionBien = true;
        /** La fila elegida (B26|operador o indicativo|banda): sigue resaltada en ámbar aunque la lista se refresque;
         *  se quita al elegir otra o al pinchar en este panel fuera de un operador (Javier, 15-dic-2026). */
        private String elegido;

        PanelCluster() { this(false); }

        PanelCluster(boolean corto) {
            super(new BorderLayout());
            this.corto = corto;
            modelo = new DefaultTableModel(corto ? new Object[]{"", "Operador", "Frecuencia", "Comentario"}
                    : new Object[]{"", "Operador", "Nombre", "TX", "RX", "Banda", "Modo", "Desde", "Comentario"}, 0) {
                @Override public boolean isCellEditable(int r, int c) { return false; }
            };
            tabla.setModel(modelo);
            setBackground(app.TEMA_FONDO);
            setBorder(BorderFactory.createLineBorder(new Color(43, 61, 92)));
            cabecera.setFont(new Font("Arial", Font.BOLD, 12));
            cabecera.setForeground(app.TEMA_AMBAR);
            cabecera.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
            if (corto) {
                JPanel norte = new JPanel(new BorderLayout());
                norte.setOpaque(false);
                norte.add(cabecera, BorderLayout.CENTER);
                JButton todos = new JButton("Ver todos los clústeres…");
                todos.setFont(new Font("Dialog", Font.PLAIN, 11));
                todos.setMargin(new Insets(1, 8, 1, 8));
                todos.setFocusable(false);
                todos.addActionListener(e -> abrirVentanaCluster());
                norte.add(todos, BorderLayout.EAST);
                add(norte, BorderLayout.NORTH);
            } else add(cabecera, BorderLayout.NORTH);
            tabla.setRowHeight(22);
            tabla.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
            tabla.getTableHeader().setReorderingAllowed(false);
            int[] anchos = corto ? new int[]{30, 82, 96, 260} : new int[]{34, 80, 120, 82, 82, 46, 46, 46, 220};
            for (int i = 0; i < anchos.length; i++) tabla.getColumnModel().getColumn(i).setPreferredWidth(anchos[i]);
            // Bandera del país (pequeña), con el nombre del país al dejar el ratón encima
            tabla.getColumnModel().getColumn(0).setCellRenderer(new javax.swing.table.DefaultTableCellRenderer() {
                @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int f, int c) {
                    super.getTableCellRendererComponent(t, "", sel, foco, f, c);
                    String iso = v == null ? "" : v.toString();
                    ImageIcon ic = iso.isEmpty() ? null : app.banderaIso(iso);
                    setIcon(ic == null ? null : new ImageIcon(ic.getImage().getScaledInstance(-1, 14, Image.SCALE_SMOOTH)));
                    setHorizontalAlignment(CENTER);
                    setToolTipText(iso.isEmpty() ? null : new java.util.Locale("", iso).getDisplayCountry(new java.util.Locale("es", "ES")));
                    return this;
                }
            });
            tabla.getColumnModel().getColumn(1).setCellRenderer(new javax.swing.table.DefaultTableCellRenderer() {
                @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int f, int c) {
                    super.getTableCellRendererComponent(t, v, sel, foco, f, c);
                    setFont(getFont().deriveFont(Font.BOLD));
                    if (!sel) setForeground(f < filas.size() ? app.TEMA_AMBAR : new Color(222, 229, 238));   // ámbar = usuarios de Bitácora 26
                    return this;
                }
            });
            if (corto) tabla.getColumnModel().getColumn(3).setCellRenderer(new javax.swing.table.DefaultTableCellRenderer() {
                @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int f, int c) {
                    super.getTableCellRendererComponent(t, v, sel, foco, f, c);
                    setToolTipText(v == null || v.toString().isBlank() ? null : v.toString());
                    return this;
                }
            });
            tabla.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            tabla.setToolTipText("Pincha en un operador: se prepara el contacto (indicativo, nombre, frecuencias, banda y modo). Luego pulsa Intro para guardarlo.");
            tabla.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    int f = tabla.rowAtPoint(e.getPoint());
                    if (f < 0) return;
                    elegido = claveFila(f);
                    if (elegido != null) tabla.setRowSelectionInterval(f, f);
                    if (f < filas.size()) irAOperadorCluster(filas.get(f));
                    else if (f - filas.size() < filasDx.size()) irA(filasDx.get(f - filas.size()));
                }
            });
            // Pinchar en este panel fuera de un operador (título, hueco vacío…) quita la marca; las barras de desplazamiento no
            Toolkit.getDefaultToolkit().addAWTEventListener(ev -> {
                if (ev.getID() != MouseEvent.MOUSE_PRESSED || elegido == null || !(ev.getSource() instanceof Component src)) return;
                if (src != PanelCluster.this && !SwingUtilities.isDescendingFrom(src, PanelCluster.this)) return;
                if (src instanceof JScrollBar || SwingUtilities.getAncestorOfClass(JScrollBar.class, src) != null) return;
                if (src == tabla && tabla.rowAtPoint(((MouseEvent) ev).getPoint()) >= 0) return;
                elegido = null;
                tabla.clearSelection();
            }, AWTEvent.MOUSE_EVENT_MASK);
            JScrollPane sc = new JScrollPane(tabla, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
            sc.getViewport().setBackground(app.TEMA_FONDO);
            add(sc, BorderLayout.CENTER);
            panelesCluster.add(this);
            asegurarSondeoCluster();
            actualizar(true);
            if (corto) {   // cada 5 s: conectar o no los clústeres DX y repintar
                new javax.swing.Timer(5000, e -> { gestionarClusterMini(isShowing()); if (isShowing()) actualizar(ultimaConexionBien); }).start();
            }
        }

        void actualizar(boolean conexionBien) {
            ultimaConexionBien = conexionBien;
            filas.clear();
            filasDx.clear();
            filas.addAll(operadoresCluster);
            modelo.setRowCount(0);
            java.time.format.DateTimeFormatter hhmm = java.time.format.DateTimeFormatter.ofPattern("HH:mm");
            for (OpCluster o : filas) {
                String desde = o.desde() > 0 ? java.time.Instant.ofEpochSecond(o.desde()).atZone(app.horaLocal() ? java.time.ZoneId.systemDefault() : ZoneOffset.UTC).format(hhmm) : "";
                String fTx = o.tx() > 0 ? String.format(java.util.Locale.GERMANY, "%,d", o.tx()) : "—";
                long rx = o.rx() > 0 ? o.rx() : o.tx();
                String fRx = rx > 0 ? String.format(java.util.Locale.GERMANY, "%,d", rx) : "—";
                String info = o.info() == null ? "" : o.info();
                if (corto) {
                    // Frecuencia: la de transmisión (y la de recepción si es distinta); sin frecuencia, la banda y el modo
                    String fr = o.tx() > 0 ? fTx + (rx != o.tx() ? " / " + fRx : "") : (o.banda() + " " + o.modo()).trim();
                    modelo.addRow(new Object[]{o.pais(), o.op(), fr.isEmpty() ? "—" : fr, info});
                } else {
                    modelo.addRow(new Object[]{o.pais(), o.op(), o.nombre(), fTx, fRx, o.banda(), o.modo(), desde, info});
                }
            }
            String txt;
            if (corto) {
                // Debajo del mapa: los de Bitácora 26 (arriba, en ámbar) y después los avisos de los clústeres DX
                for (ClustersDX.Aviso a : avisosRecientes()) {
                    filasDx.add(a);
                    String fr = a.hz() > 0 ? String.format(java.util.Locale.GERMANY, "%,d", a.hz()) : "—";
                    String com = (a.comentario() == null ? "" : a.comentario()) + (a.avisa() == null || a.avisa().isBlank() ? "" : "  · de " + a.avisa());
                    modelo.addRow(new Object[]{a.iso() == null ? "" : a.iso(), a.dx(), fr, com});
                }
                int n = filas.size() + filasDx.size();
                txt = "CLUSTER · " + (n == 0 ? "nadie en el aire" : n + (n == 1 ? " operador en el aire" : " operadores en el aire"));
            } else
            txt = "CLUSTER BITÁCORA 26 · " + (filas.isEmpty() ? "nadie en el aire" : filas.size() + (filas.size() == 1 ? " operador en el aire" : " operadores en el aire"));
            if (!conexionBien) txt += " · " + (motivoCluster.isEmpty() ? "sin conexión" : motivoCluster);
            cabecera.setText(txt);
            // La lista se vuelve a escribir entera: se vuelve a marcar la fila elegida (si sigue en la lista)
            tabla.clearSelection();
            if (elegido != null) for (int i = 0; i < filas.size() + filasDx.size(); i++) {
                if (elegido.equals(claveFila(i))) { tabla.setRowSelectionInterval(i, i); break; }
            }
        }

        private String claveFila(int f) {
            if (f >= 0 && f < filas.size()) return "B26|" + filas.get(f).op();
            int d = f - filas.size();
            if (d >= 0 && d < filasDx.size()) return filasDx.get(d).dx() + "|" + filasDx.get(d).banda();
            return null;
        }
    }
}
