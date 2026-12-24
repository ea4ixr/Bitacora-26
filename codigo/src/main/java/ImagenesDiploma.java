import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Locale;

/**
 * Imágenes del generador de diplomas (2.21, 16-dic-2026, pedido por Javier): PNG, TIFF, SVG, GIF, BMP y JPG,
 * respetando las transparencias.
 *  - SVG se dibuja con JSVG (librería libre, MIT) a buena resolución, con el fondo transparente.
 *  - En el PDF, todo lo que no es JPG entra con su canal de transparencia (PDFBox LosslessFactory: máscara suave).
 *    Los JPG siguen entrando como antes (no tienen transparencia).
 */
final class ImagenesDiploma {
    private ImagenesDiploma() { }

    /** Extensiones que se pueden elegir (para el selector de archivos). */
    static final String[] EXTENSIONES = {"png", "jpg", "jpeg", "tif", "tiff", "svg", "gif", "bmp"};

    static String extension(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        int i = n.lastIndexOf('.');
        return i < 0 ? "" : n.substring(i + 1);
    }

    static boolean esJpg(File f) { String e = extension(f); return e.equals("jpg") || e.equals("jpeg"); }

    /** Lee la imagen (con su transparencia si la tiene). null si no se puede leer. */
    static BufferedImage leer(File f) {
        try {
            if (f == null || !f.isFile()) return null;
            if (extension(f).equals("svg")) return leerSvg(f);
            BufferedImage b = ImageIO.read(f);   // PNG, JPG, GIF, BMP y TIFF (Java lo lee solo)
            if (b == null) return null;
            if (b.getColorModel().hasAlpha() && b.getType() != BufferedImage.TYPE_INT_ARGB) {
                BufferedImage a = new BufferedImage(b.getWidth(), b.getHeight(), BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = a.createGraphics();
                g.drawImage(b, 0, 0, null);
                g.dispose();
                return a;
            }
            return b;
        } catch (Exception | Error e) {
            System.err.println("[DIPLOMA] no se pudo leer la imagen " + f + ": " + e);
            return null;
        }
    }

    /** SVG → imagen con transparencia; el lado mayor a 2000 píxeles (nítido en un diploma impreso). */
    private static BufferedImage leerSvg(File f) throws Exception {
        com.github.weisj.jsvg.parser.SVGLoader loader = new com.github.weisj.jsvg.parser.SVGLoader();
        com.github.weisj.jsvg.SVGDocument doc = loader.load(f.toURI().toURL());
        if (doc == null) return null;
        var t = doc.size();
        double w = t.getWidth() > 0 ? t.getWidth() : 500, h = t.getHeight() > 0 ? t.getHeight() : 500;
        double escala = 2000.0 / Math.max(w, h);
        int iw = Math.max(1, (int) Math.round(w * escala)), ih = Math.max(1, (int) Math.round(h * escala));
        BufferedImage im = new BufferedImage(iw, ih, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = im.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.scale(escala, escala);
        doc.render((javax.swing.JComponent) null, g);
        g.dispose();
        return im;
    }

    static boolean tieneTransparencia(BufferedImage b) { return b != null && b.getColorModel().hasAlpha(); }

    /**
     * 2.22 (Javier): calidad de las imágenes del PDF. El diploma tiene que caber en 2 MB para mandarlo por Bitácora 26:
     * cada imagen se reduce a los puntos que hacen falta para el tamaño al que se dibuja (PPP puntos por pulgada) y,
     * si no tiene transparencia, va como JPG. Si aun así el PDF pasa de 2 MB, se vuelve a hacer con menos calidad.
     */
    static volatile int ppp = 200;
    static volatile float calidadJpg = 0.85f;
    static final int[] PPP_NIVELES = {200, 150, 110};
    static final float[] JPG_NIVELES = {0.85f, 0.75f, 0.65f};

    /** La imagen para el PDF (sin reducir): como antes. */
    static PDImageXObject paraPdf(File f, PDDocument doc) throws IOException {
        return paraPdf(f, doc, 0, 0);
    }

    /** La imagen para el PDF, para dibujarla en una caja de anchoPt × altoPt puntos (0 = sin reducir). */
    static PDImageXObject paraPdf(File f, PDDocument doc, float anchoPt, float altoPt) throws IOException {
        return paraPdf(f, leer(f), doc, anchoPt, altoPt);
    }

    private static PDImageXObject paraPdf(File f, BufferedImage b, PDDocument doc, float anchoPt, float altoPt) throws IOException {
        if (b == null) {
            if (esJpg(f)) return PDImageXObject.createFromFile(f.getAbsolutePath(), doc);
            throw new IOException("no se puede leer la imagen " + f.getName());
        }
        BufferedImage r = reducir(b, anchoPt, altoPt);
        if (tieneTransparencia(r)) return LosslessFactory.createFromImage(doc, r);
        // Sin transparencia: JPG. Un JPG que ya es pequeño y no hay que reducir entra tal cual (como antes).
        if (r == b && esJpg(f) && f.length() < 600 * 1024) return PDImageXObject.createFromFile(f.getAbsolutePath(), doc);
        return org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory.createFromImage(doc, sinAlfa(r), calidadJpg);
    }

    /**
     * El fondo de un diploma, ya preparado para el PDF, y lo que mide la plantilla DE VERDAD (ancho × alto). Los sitios y los tamaños del
     * diseño van en los puntos de la plantilla. De la 2.22 a la 2.47 se tomaban las medidas de la imagen ya reducida y, con plantillas de más
     * de unos 2386 puntos de largo (la de Bitácora 26 tiene 2480), los textos salían corridos y más grandes en el PDF.
     */
    record Hoja(PDImageXObject imagen, int ancho, int alto) { }

    /** El fondo del diploma: ocupa una hoja A4 entera, tumbada o de pie según sea la imagen. */
    static Hoja paraPdfHoja(File f, PDDocument doc) throws IOException {
        BufferedImage b = leer(f);
        float largo = 297f * 72f / 25.4f, corto = 210f * 72f / 25.4f;
        if (b == null) {
            PDImageXObject tal = paraPdf(f, null, doc, 0, 0);
            return new Hoja(tal, tal.getWidth(), tal.getHeight());
        }
        boolean tumbada = b.getWidth() >= b.getHeight();
        return new Hoja(paraPdf(f, b, doc, tumbada ? largo : corto, tumbada ? corto : largo), b.getWidth(), b.getHeight());
    }

    /** Reduce (nunca agranda) la imagen a los puntos que hacen falta para la caja. */
    static BufferedImage reducir(BufferedImage b, float anchoPt, float altoPt) {
        if (b == null || anchoPt <= 0 || altoPt <= 0) return b;
        double maxW = anchoPt / 72.0 * ppp, maxH = altoPt / 72.0 * ppp;
        // La imagen se estira a la caja: hacen falta como mucho maxW × maxH puntos
        double f = Math.min(1.0, Math.max(maxW / b.getWidth(), maxH / b.getHeight()));
        if (f >= 0.98) return b;
        int w = Math.max(1, (int) Math.round(b.getWidth() * f)), h = Math.max(1, (int) Math.round(b.getHeight() * f));
        BufferedImage r = new BufferedImage(w, h, tieneTransparencia(b) ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = r.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(b, 0, 0, w, h, null);
        g.dispose();
        return r;
    }

    private static BufferedImage sinAlfa(BufferedImage b) {
        if (b.getType() == BufferedImage.TYPE_INT_RGB) return b;
        BufferedImage r = new BufferedImage(b.getWidth(), b.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = r.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, r.getWidth(), r.getHeight());
        g.drawImage(b, 0, 0, null);
        g.dispose();
        return r;
    }

    /** Sombra con la forma de la imagen (negra, con la transparencia de la imagen × alfa). */
    static BufferedImage silueta(BufferedImage b, float alfa) {
        BufferedImage s = new BufferedImage(b.getWidth(), b.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < b.getHeight(); y++)
            for (int x = 0; x < b.getWidth(); x++) {
                int a = (int) ((b.getRGB(x, y) >>> 24) * alfa);
                s.setRGB(x, y, a << 24);
            }
        return s;
    }
}
