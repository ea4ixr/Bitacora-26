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
        com.github.weisj.jsvg.geometry.size.FloatSize t = doc.size();
        double w = t.width > 0 ? t.width : 500, h = t.height > 0 ? t.height : 500;
        double escala = 2000.0 / Math.max(w, h);
        int iw = Math.max(1, (int) Math.round(w * escala)), ih = Math.max(1, (int) Math.round(h * escala));
        BufferedImage im = new BufferedImage(iw, ih, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = im.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.scale(escala, escala);
        doc.render((Component) null, g);
        g.dispose();
        return im;
    }

    static boolean tieneTransparencia(BufferedImage b) { return b != null && b.getColorModel().hasAlpha(); }

    /** La imagen para el PDF: JPG como siempre; lo demás con su transparencia. */
    static PDImageXObject paraPdf(File f, PDDocument doc) throws IOException {
        if (esJpg(f)) return PDImageXObject.createFromFile(f.getAbsolutePath(), doc);
        BufferedImage b = leer(f);
        if (b == null) throw new IOException("no se puede leer la imagen " + f.getName());
        return LosslessFactory.createFromImage(doc, b);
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
