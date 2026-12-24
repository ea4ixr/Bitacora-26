import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * 2.46 (dibujo de Javier, 24-dic-2026): los datos del contacto y, a su derecha, el mando de sintonía con DOWN y UP; debajo, el botón de QRZ.com
 * y la bandera del país. SEND va arriba, en la línea de CONTACTO. Cada cosa tiene su sitio fijo: al aparecer QRZ.com o la bandera no se mueve nada.
 */
final class FormularioContacto extends JPanel {
    private static final boolean PEQ = LibroGuardiaUI.PANTALLA_PEQUENA;
    /** Ancho de los datos, separación, ancho de la columna del mando y margen de la derecha. */
    private static final int DATOS = PEQ ? 338 : 348, ENTRE = PEQ ? 26 : 30, COLUMNA = PEQ ? 122 : 126, MARGEN = PEQ ? 0 : 8;
    private static final int ALTO_SEND = PEQ ? 24 : 30, ANCHO_SEND = PEQ ? 100 : 110, ROTULO = 13, HUECO = 8;

    /** Un dato con su rótulo encima. ancho = 0: lo que quede en su fila. */
    private record Campo(JLabel rotulo, JComponent dato, int fila, int ancho) { }
    private final List<Campo> campos = new ArrayList<>();
    private static final int[] ALTO = PEQ ? new int[]{26, 23, 23} : new int[]{27, 24, 24};   // alto de los campos de cada fila

    private final JComponent titulo, send, buscar, dial, down, up, bandera;
    private final JLabel qrz;

    FormularioContacto(JComponent titulo, JComponent send, JComponent buscar, JComponent dial, JComponent down, JComponent up, JLabel qrz, JComponent bandera) {
        super(null);
        this.titulo = titulo;
        this.send = send;
        this.buscar = buscar;
        this.dial = dial;
        this.down = down;
        this.up = up;
        this.qrz = qrz;
        this.bandera = bandera;
        setOpaque(false);
        for (JComponent c : new JComponent[]{titulo, send, buscar, dial, down, up, qrz, bandera}) add(c);
    }

    /** Se añaden de izquierda a derecha y de arriba abajo (así también salta el tabulador). */
    void campo(int fila, String rotulo, JComponent dato, int ancho) {
        JLabel l = new JLabel(rotulo);
        l.setFont(new Font("Arial", Font.PLAIN, 11));
        campos.add(new Campo(l, dato, fila, ancho));
        add(l);
        add(dato);
    }

    private int colocar(boolean deVerdad) {
        int y = ALTO_SEND;
        if (deVerdad) {
            titulo.setBounds(0, ALTO_SEND - 16, DATOS - ANCHO_SEND - 8, 13);
            send.setBounds(DATOS - ANCHO_SEND, 0, ANCHO_SEND, ALTO_SEND);
        }
        y += PEQ ? 1 : 3;
        for (int f = 0; f < ALTO.length; f++) {
            int fijo = 0, n = 0;
            for (Campo c : campos) if (c.fila == f) { fijo += c.ancho; n++; }
            int x = 0, libre = DATOS - fijo - HUECO * (n - 1);
            if (deVerdad) for (Campo c : campos) if (c.fila == f) {
                int w = c.ancho > 0 ? c.ancho : libre;
                c.rotulo.setBounds(x, y, w, ROTULO);
                c.dato.setBounds(x, y + ROTULO + 1, w, ALTO[f]);
                x += w + HUECO;
            }
            y += ROTULO + 1 + ALTO[f] + (PEQ ? 5 : 4);
        }
        y += PEQ ? 3 : 8;
        int hb = buscar.getPreferredSize().height;
        if (deVerdad) buscar.setBounds(0, y, DATOS, hb);
        y += hb;
        // ---- El mando y lo de debajo
        int xc = DATOS + ENTRE, m = dial.getPreferredSize().width, yc = m + 4, hd = 22;
        if (deVerdad) {
            dial.setBounds(xc + (COLUMNA - m) / 2, 0, m, m);
            int w = (110 - HUECO) / 2, xd = xc + (COLUMNA - 110) / 2;
            down.setBounds(xd, yc, w, hd);
            up.setBounds(xd + w + HUECO, yc, w, hd);
        }
        yc += hd + (PEQ ? 8 : 13);
        Dimension q = qrz.getIcon() == null ? new Dimension(0, 24) : new Dimension(qrz.getIcon().getIconWidth(), qrz.getIcon().getIconHeight());
        if (deVerdad) qrz.setBounds(xc + (COLUMNA - q.width) / 2, yc, q.width, q.height);
        yc += q.height + (PEQ ? 4 : 7);
        if (deVerdad) bandera.setBounds(xc, yc, COLUMNA, PEQ ? 44 : 50);
        yc += PEQ ? 44 : 50;
        return Math.max(y, yc);
    }

    @Override public Dimension getPreferredSize() { return new Dimension(DATOS + ENTRE + COLUMNA + MARGEN, colocar(false)); }
    @Override public Dimension getMinimumSize() { return getPreferredSize(); }
    @Override public void doLayout() { colocar(true); }
}
