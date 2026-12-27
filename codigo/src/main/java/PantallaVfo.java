import javax.swing.*;
import java.awt.*;

/**
 * 2.46 (dibujo de Javier, 24-dic-2026): la pantalla de la emisora con los dos VFO, uno al lado del otro.
 * El VFO en uso está encendido (ámbar) y es el de verdad: ahí se escribe la frecuencia y ahí están ON AIR, el canal de CB y el
 * ajuste del acoplador. El otro se ve apagado (gris), con su frecuencia. Al pasar del VFO A al B se encienden y se apagan:
 * el encendido se coloca en su sitio (A a la izquierda, B a la derecha), sin rehacer nada.
 * A la derecha del todo (solo en pantalla grande) van la cascada pequeña y el ecualizador (VisorAudio).
 */
class PantallaVfo extends JPanel {
    private static final boolean PEQ = LibroGuardiaUI.PANTALLA_PEQUENA;
    private static final int ALTO_LCD = PEQ ? 56 : 66, HUECO = PEQ ? 4 : 5, ENTRE = PEQ ? 8 : 22, BLOQUE_MAX = 585;
    private static final int ANCHO_DERECHA = 278, ANCHO_DERECHA_BAJA = 400, HUECO_DERECHA = 10;   // con medidores (alto) y sin ellos (bajo: a lo ancho)

    static final Color CIFRAS_GRIS = new Color(126, 132, 143);

    /** Aspecto de un distintivo: fondo, borde y letra. */
    enum Estilo {
        ROJO(new Color(46, 14, 16), new Color(255, 59, 48), Color.WHITE),   // VFO y modo en uso: encendidos, con su resplandor
        AMBAR(new Color(44, 33, 10), new Color(190, 146, 50), new Color(255, 214, 122)),
        VERDE(new Color(9, 42, 31), new Color(36, 132, 97), new Color(86, 224, 166)),
        TRANSMITE(new Color(206, 28, 34), new Color(255, 120, 120), Color.WHITE),
        GRIS(new Color(27, 31, 39), new Color(132, 138, 148), new Color(214, 218, 226)),
        APAGADO(new Color(19, 24, 33), new Color(70, 80, 98), new Color(124, 136, 156));
        final Color fondo, borde, letra;
        Estilo(Color f, Color b, Color l) { fondo = f; borde = b; letra = l; }
    }

    /** Distintivo redondeado: VFO-A, LSB, TX, RX… */
    static class Distintivo extends JComponent {
        private String texto;
        private Estilo estilo;
        private final Font letra;
        private final int minimo;
        Distintivo(String texto, Estilo e, int tam, int minimo) {
            this.texto = texto;
            this.estilo = e;
            this.letra = new Font("Arial", Font.BOLD, tam);
            this.minimo = minimo;
        }
        void poner(String t, Estilo e) {
            if (t.equals(texto) && e == estilo) return;
            boolean ancho = !t.equals(texto);
            texto = t;
            estilo = e;
            if (ancho) revalidate();
            repaint();
            if (getParent() != null) getParent().repaint(getX() - RESPLANDOR, getY() - RESPLANDOR, getWidth() + 2 * RESPLANDOR, getHeight() + 2 * RESPLANDOR);
        }
        private static final int RESPLANDOR = 10;
        /** La luz roja que sale alrededor de los encendidos (la pinta la pantalla, porque va por fuera del distintivo). */
        void resplandor(Graphics2D g) {
            if (estilo != Estilo.ROJO || texto.isEmpty() || !g.hitClip(getX() - RESPLANDOR, getY() - RESPLANDOR, getWidth() + 2 * RESPLANDOR, getHeight() + 2 * RESPLANDOR)) return;
            g.setColor(new Color(255, 59, 48, 7));
            for (int k = RESPLANDOR; k > 0; k--) g.fillRoundRect(getX() - k, getY() - k, getWidth() - 1 + 2 * k, getHeight() - 1 + 2 * k, 8 + 2 * k, 8 + 2 * k);
        }
        @Override public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(letra);
            return new Dimension(texto.isEmpty() ? 0 : Math.max(minimo, fm.stringWidth(texto) + (PEQ ? 12 : 16)), fm.getAscent() + 6);
        }
        @Override protected void paintComponent(Graphics g0) {
            if (texto.isEmpty()) return;
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            if (estilo == Estilo.ROJO) g.setPaint(new GradientPaint(0, 0, new Color(60, 17, 20), 0, h, new Color(29, 9, 11)));
            else g.setColor(estilo.fondo);
            g.fillRoundRect(0, 0, w - 1, h - 1, 8, 8);
            g.setColor(estilo.borde);
            g.setStroke(new BasicStroke(1.4f));
            g.drawRoundRect(0, 0, w - 1, h - 1, 8, 8);
            g.setFont(letra);
            FontMetrics fm = g.getFontMetrics();
            g.setColor(estilo.letra);
            g.drawString(texto, (w - fm.stringWidth(texto)) / 2, (h + fm.getAscent() - fm.getDescent()) / 2);
            g.dispose();
        }
    }

    /** Frecuencia del VFO apagado: las mismas cifras que el de verdad, en gris y sin poder escribir. */
    static class Cifras extends JComponent {
        private String casillas = "   .   .   ";
        void poner(long hz) {
            String t = "   .   .   ";
            if (hz > 0 && hz <= 999_999_999L) {
                String n = String.format("%9d", hz);
                t = n.substring(0, 3) + "." + n.substring(3, 6) + "." + n.substring(6, 9);
            }
            if (t.equals(casillas)) return;
            casillas = t;
            repaint();
        }
        @Override protected void paintComponent(Graphics g) {
            FontMetrics fm = g.getFontMetrics(getFont());
            int base = (getHeight() - fm.getHeight()) / 2 + fm.getAscent(), alto = fm.getAscent() - 2;
            ControlEmisora.pintarSieteSegmentos((Graphics2D) g, casillas, 0, base + 2 - alto, fm.charWidth('0'), alto, getForeground());
        }
    }

    /** El ajuste guardado del acoplador, en un recuadro. Si el texto entero no cabe, letra más pequeña; y si tampoco, el corto. */
    static class LineaAcoplador extends JComponent {
        private static final int BASE = PEQ ? 12 : 14, MINIMA = 9;
        private final Color color;
        private String largo = "", corto = "";
        LineaAcoplador(Color c) { color = c; setVisible(false); }
        /** t = {texto entero, ayuda, texto corto}, o null si no hay ajuste guardado para esa banda. */
        void poner(String[] t) {
            boolean ver = t != null;
            if (ver == isVisible() && (!ver || t[0].equals(largo) && t[1].equals(getToolTipText()))) return;
            if (ver) { largo = t[0]; corto = t[2]; setToolTipText(t[1]); }
            setVisible(ver);
            revalidate();
            repaint();
        }
        private FontMetrics letra(int tam) { return getFontMetrics(new Font("Consolas", Font.BOLD, tam)); }
        @Override public Dimension getPreferredSize() { return new Dimension(letra(BASE).stringWidth(largo) + 14, letra(BASE).getHeight() + 2); }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight(), tam = BASE;
            String t = largo;
            while (tam > MINIMA + 1 && letra(tam).stringWidth(t) > w - 10) tam--;
            if (letra(tam).stringWidth(t) > w - 10) {
                t = corto;
                tam = BASE;
                while (tam > MINIMA && letra(tam).stringWidth(t) > w - 10) tam--;
            }
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 150));
            g.drawRoundRect(0, 0, w - 1, h - 1, 8, 8);
            g.setColor(color);
            FontMetrics fm = letra(tam);
            g.setFont(fm.getFont());
            g.clipRect(2, 0, w - 4, h);
            g.drawString(t, Math.max(3, (w - fm.stringWidth(t)) / 2), (h + fm.getAscent() - fm.getDescent()) / 2);
            g.dispose();
        }
    }

    /** Una pantalla: arriba VFO, modo, ON AIR (canal) y acoplador; abajo TX y RX con sus cifras. */
    static class Lcd extends JPanel {
        final Distintivo vfo, modo, tx, rx;
        final JComponent onAir, canal, freqTx, freqRx;
        final LineaAcoplador acoplador;
        final MedidoresEmisora medidores = new MedidoresEmisora();
        private boolean gris;
        private boolean conMedidores = false;
        Lcd(boolean gris, JComponent onAir, JComponent canal, LineaAcoplador acoplador, JComponent freqTx, JComponent freqRx) {
            super(null);
            this.gris = gris;
            int t = PEQ ? 10 : 11;
            vfo = new Distintivo("VFO", Estilo.APAGADO, t, PEQ ? 46 : 54);
            modo = new Distintivo("", Estilo.APAGADO, t, PEQ ? 34 : 44);
            tx = new Distintivo("TX", gris ? Estilo.GRIS : Estilo.AMBAR, PEQ ? 9 : 10, PEQ ? 23 : 27);
            rx = new Distintivo("RX", gris ? Estilo.GRIS : Estilo.VERDE, PEQ ? 9 : 10, PEQ ? 23 : 27);
            this.onAir = onAir;
            this.canal = canal;
            this.acoplador = acoplador;
            this.freqTx = freqTx;
            this.freqRx = freqRx;
            setOpaque(false);
            for (JComponent c : new JComponent[]{medidores, vfo, modo, onAir, canal, acoplador, tx, freqTx, rx, freqRx}) if (c != null) add(c);
        }

        /** 2.48: el otro VFO, encendido porque la emisora escucha los dos a la vez (FTX-1). Sus cifras de TX siguen en gris: por ahí no transmite. */
        void escuchando(boolean si) {
            if (si == !gris) return;
            gris = !si;
            freqRx.setForeground(si ? LibroGuardiaUI.TEMA_AMBAR : CIFRAS_GRIS);
            medidores.setEncendido(si);
            medidores.setToolTipText(si ? "La señal de este receptor (los demás medidores son del que transmite)" : "El otro VFO: la emisora solo mide el que está en uso");
            repaint();
        }

        void verMedidores(boolean si, boolean enTantoPorCiento) {
            conMedidores = si;
            medidores.setVisible(si);
            medidores.setEnTantoPorCiento(enTantoPorCiento);
            ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
            medidores.setConModulacion(YaesuTodoModo.vale(e) && Memoria857.vale(e.modelo));      // 2.57
        }

        /** Un solo marco para todo: medidores arriba, una raya fina y las cifras debajo. */
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            g.setPaint(gris ? new GradientPaint(0, 0, new Color(20, 28, 41), 0, h, new Color(15, 21, 32))
                    : new GradientPaint(0, 0, new Color(15, 23, 36), 0, h, new Color(9, 15, 25)));
            g.fillRoundRect(0, 0, w - 1, h - 1, 10, 10);
            g.setColor(gris ? new Color(52, 66, 90) : LibroGuardiaUI.TEMA_LINEA);
            g.drawRoundRect(0, 0, w - 1, h - 1, 10, 10);
            if (conMedidores) {
                int y = h - ALTO_LCD - 1;
                Color c = gris ? new Color(52, 66, 90) : LibroGuardiaUI.TEMA_LINEA, nada = new Color(c.getRed(), c.getGreen(), c.getBlue(), 0);
                g.setPaint(new LinearGradientPaint(8, 0, w - 8, 0, new float[]{0f, .12f, .88f, 1f}, new Color[]{nada, c, c, nada}));
                g.drawLine(8, y, w - 9, y);
            }
            vfo.resplandor(g);
            modo.resplandor(g);
            g.dispose();
        }

        private Font fuente = new Font("Monospaced", Font.BOLD, 31);
        /** La letra más grande con la que caben las 22 casillas (TX y RX). */
        private Font fuentePara(int anchoCasilla, int altoLibre) {
            for (int s = 36; s > 12; s--) {
                Font f = new Font("Monospaced", Font.BOLD, s);
                FontMetrics fm = getFontMetrics(f);
                if (fm.charWidth('0') <= anchoCasilla && fm.getAscent() <= altoLibre) return f;
            }
            return new Font("Monospaced", Font.BOLD, 12);
        }

        @Override public void doLayout() {
            int w = getWidth(), h = getHeight(), m = PEQ ? 5 : 7, alto1 = PEQ ? 16 : 19, arriba = Math.max(0, h - ALTO_LCD), y1 = arriba + (PEQ ? 4 : 5);
            medidores.setBounds(m - 1, 3, w - 2 * m + 2, MedidoresEmisora.ALTO);
            // ---- abajo: TX y RX
            int et = tx.getPreferredSize().width, altoEt = tx.getPreferredSize().height;
            int casilla = (w - 2 * m - 2 * (et + 3) - (PEQ ? 6 : 12)) / 22;
            Font f = fuentePara(casilla, h - y1 - alto1 - 3);
            if (!f.equals(fuente) || !f.equals(freqTx.getFont())) {
                fuente = f;
                freqTx.setFont(f);
                freqRx.setFont(f);
            }
            FontMetrics fm = getFontMetrics(f);
            int an = fm.charWidth('0') * 11 + 4, al = Math.min(h - y1 - alto1, fm.getHeight() + 2);
            int y2 = y1 + alto1 + Math.max(0, (h - y1 - alto1 - al) / 2);
            int pie = y2 + (al - fm.getHeight()) / 2 + fm.getAscent() + 2;   // donde se apoyan las cifras
            tx.setBounds(m, pie - altoEt, et, altoEt);
            freqTx.setBounds(m + et + 3, y2, an, al);
            int xr = w - m - an;
            freqRx.setBounds(xr, y2, an, al);
            rx.setBounds(xr - 3 - et, pie - altoEt, et, altoEt);
            // ---- arriba: distintivos
            int x = m;
            for (Distintivo d : new Distintivo[]{vfo, modo}) {
                int a = d.getPreferredSize().width;
                d.setBounds(x, y1, a, alto1);
                if (a > 0) x += a + (PEQ ? 6 : 9);
            }
            if (onAir != null) {
                Dimension d = onAir.getPreferredSize();
                x += PEQ ? 2 : 6;
                onAir.setBounds(x, y1 + (alto1 - d.height) / 2, d.width, d.height);
                x += d.width;
            }
            if (canal != null && canal.isVisible()) {
                Dimension d = canal.getPreferredSize();
                x += PEQ ? 6 : 12;
                canal.setBounds(x, y1 + (alto1 - d.height) / 2, d.width, d.height);
                x += d.width;
            }
            if (acoplador != null) {   // lo que queda hasta la derecha
                int a = Math.max(0, Math.min(w - m - x - 8, acoplador.getPreferredSize().width));
                if (a < 70) a = 0;   // con la ventana muy estrecha no se leería: mejor nada
                acoplador.setBounds(w - m - a, y1, a, alto1);
            }
        }
        @Override public Dimension getPreferredSize() { return new Dimension(PEQ ? 440 : 520, ALTO_LCD); }
        @Override public Dimension getMinimumSize() { return new Dimension(200, ALTO_LCD); }
    }

    private final ControlEmisora cat;
    final MedidoresEmisora medidores;   // los del VFO en uso
    final Lcd lcd, lcdOtro;
    private JComponent derecha;
    private boolean enB = false, conMedidores = false;

    PantallaVfo(ControlEmisora cat, Lcd lcd, Lcd lcdOtro) {
        super(null);
        this.cat = cat;
        this.lcd = lcd;
        this.lcdOtro = lcdOtro;
        this.medidores = lcd.medidores;
        setOpaque(false);
        add(lcd);
        add(lcdOtro);
        lcdOtro.medidores.setToolTipText("El otro VFO: la emisora solo mide el que está en uso");
        verMedidores();
    }

    /** La cascada pequeña y el ecualizador (pantalla grande): a la derecha de los dos VFO. */
    void ponerDerecha(JComponent c) {
        derecha = c;
        add(c);
    }

    private void verMedidores() {
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        int tipo = ControlEmisora.tipoMedidores(e);
        conMedidores = tipo > 0;
        lcd.verMedidores(conMedidores, tipo == 2);
        lcdOtro.verMedidores(conMedidores, tipo == 2);
    }

    /** Pone al día lo que se ve (cada 0,3 s y al cambiar de VFO). */
    void refrescar() {
        boolean con = LibroGuardiaUI.catConectado, b = con && cat.enVfoB(), sabido = !con || cat.vfoSabido;
        boolean habia = conMedidores;
        verMedidores();
        medidores.setEncendido(con);
        String modo = String.valueOf(cat.app.cbModo.getSelectedItem());
        if (modo.equals("null")) modo = "";
        if (modo.equals("DIGITALVOICE")) modo = "DIG. VOICE";
        if (modo.equals("DSTAR")) modo = "D-STAR";
        if (con && !cat.rotuloDeDatos().isEmpty()) modo = cat.rotuloDeDatos();   // 2.51
        lcd.vfo.poner(!sabido ? "VFO" : b ? "VFO-B" : "VFO-A", con ? Estilo.ROJO : Estilo.APAGADO);
        lcd.modo.poner(modo, con ? Estilo.ROJO : Estilo.APAGADO);
        boolean tx = con && cat.transmiteEnPantalla();
        lcd.tx.poner("TX", tx ? Estilo.TRANSMITE : Estilo.AMBAR);
        lcd.rx.poner("RX", tx ? Estilo.APAGADO : Estilo.VERDE);
        long hz = con ? cat.otraHz : 0;
        boolean doble = hz > 0 && cat.dobleEscucha;   // 2.48: FTX-1 con los dos receptores escuchando
        lcdOtro.escuchando(doble);
        Estilo gris = hz > 0 ? Estilo.GRIS : Estilo.APAGADO;
        lcdOtro.vfo.poner(!sabido ? "VFO" : b ? "VFO-A" : "VFO-B", doble ? Estilo.AMBAR : gris);
        lcdOtro.modo.poner(hz > 0 ? cat.otroModo : "", doble ? Estilo.AMBAR : gris);
        lcdOtro.tx.poner("TX", gris);
        lcdOtro.rx.poner("RX", doble && !tx ? Estilo.VERDE : gris);
        ((Cifras) lcdOtro.freqTx).poner(hz);
        ((Cifras) lcdOtro.freqRx).poner(hz);
        if (b != enB || habia != conMedidores) {
            enB = b;
            revalidate();
            repaint();
            if (habia != conMedidores) { cat.app.revalidate(); cat.app.repaint(); }   // cambia el alto: se recoloca toda la ventana
        }
    }

    private int alto() { return (conMedidores ? MedidoresEmisora.ALTO + HUECO : 0) + ALTO_LCD; }

    @Override public Dimension getPreferredSize() { return new Dimension(PEQ ? 900 : derecha == null ? 1000 : 1120, Math.max(alto(), derecha == null ? 0 : derecha.getPreferredSize().height)); }
    @Override public Dimension getMinimumSize() { return new Dimension(400, getPreferredSize().height); }

    @Override public void doLayout() {
        int w = getWidth(), der = derecha == null ? 0 : (conMedidores ? ANCHO_DERECHA : ANCHO_DERECHA_BAJA) + HUECO_DERECHA;
        int bloque = Math.min(BLOQUE_MAX, (w - der - ENTRE) / 2);
        int xA = 0, xB = bloque + ENTRE;
        int y = Math.max(0, (getHeight() - alto()) / 2);
        lcd.setBounds(enB ? xB : xA, y, bloque, alto());
        lcdOtro.setBounds(enB ? xA : xB, y, bloque, alto());
        if (der > 0) {
            int x = xB + bloque + HUECO_DERECHA;
            derecha.setBounds(x, y, Math.max(0, w - x), alto());
        }
    }
}
