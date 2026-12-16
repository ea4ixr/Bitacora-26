import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.*;
import org.apache.pdfbox.rendering.PDFRenderer;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;

public class PruebaDiploma {
    static int fallos = 0;
    static void ver(String q, boolean ok) { System.out.println((ok ? "OK    " : "FALLO ") + q); if (!ok) fallos++; }
    static String c(int rgb) { Color k = new Color(rgb); return "(" + k.getRed() + "," + k.getGreen() + "," + k.getBlue() + ")"; }
    static boolean rojo(int rgb) { Color k = new Color(rgb); return k.getRed() > 200 && k.getGreen() < 60 && k.getBlue() < 60; }
    static boolean azul(int rgb) { Color k = new Color(rgb); return k.getBlue() > 200 && k.getRed() < 60; }
    static boolean verde(int rgb) { Color k = new Color(rgb); return k.getGreen() > 100 && k.getRed() < 60 && k.getBlue() < 60; }

    public static void main(String[] a) throws Exception {
        File d = new File("pruebas"); d.mkdirs();
        // PNG: círculo azul sobre fondo transparente
        BufferedImage png = new BufferedImage(200, 200, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = png.createGraphics(); g.setColor(Color.BLUE); g.fillOval(50, 50, 100, 100); g.dispose();
        File fPng = new File(d, "circulo.png"); ImageIO.write(png, "png", fPng);
        File fTif = new File(d, "circulo.tif"); boolean tifOk = ImageIO.write(png, "tiff", fTif);
        File fSvg = new File(d, "circulo.svg");
        Files.writeString(fSvg.toPath(), "<svg xmlns='http://www.w3.org/2000/svg' width='200' height='200'><circle cx='100' cy='100' r='50' fill='#00a000'/></svg>");
        File fJpg = new File(d, "foto.jpg");
        BufferedImage jpg = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
        g = jpg.createGraphics(); g.setColor(Color.YELLOW); g.fillRect(0, 0, 200, 200); g.dispose(); ImageIO.write(jpg, "jpg", fJpg);

        ver("se escribe el TIFF de prueba", tifOk);
        BufferedImage lp = ImagenesDiploma.leer(fPng), lt = ImagenesDiploma.leer(fTif), ls = ImagenesDiploma.leer(fSvg), lj = ImagenesDiploma.leer(fJpg);
        ver("lee PNG con transparencia", lp != null && ImagenesDiploma.tieneTransparencia(lp));
        ver("lee TIFF con transparencia", lt != null && ImagenesDiploma.tieneTransparencia(lt));
        ver("lee SVG con transparencia", ls != null && ImagenesDiploma.tieneTransparencia(ls));
        ver("SVG: esquina transparente", ls != null && (ls.getRGB(5, 5) >>> 24) == 0);
        ver("SVG: centro verde y opaco", ls != null && verde(ls.getRGB(ls.getWidth() / 2, ls.getHeight() / 2)) && (ls.getRGB(ls.getWidth() / 2, ls.getHeight() / 2) >>> 24) == 255);
        ver("lee JPG (sin transparencia, como antes)", lj != null && !ImagenesDiploma.tieneTransparencia(lj));

        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(new PDRectangle(800, 200)); doc.addPage(page);
            try (PDPageContentStream s = new PDPageContentStream(doc, page)) {
                s.setNonStrokingColor(1f, 0f, 0f); s.addRect(0, 0, 800, 200); s.fill();   // fondo rojo
                s.drawImage(ImagenesDiploma.paraPdf(fPng, doc), 0, 0, 200, 200);
                s.drawImage(ImagenesDiploma.paraPdf(fTif, doc), 200, 0, 200, 200);
                s.drawImage(ImagenesDiploma.paraPdf(fSvg, doc), 400, 0, 200, 200);
                s.drawImage(ImagenesDiploma.paraPdf(fJpg, doc), 600, 0, 200, 200);
            }
            doc.save(new File(d, "prueba.pdf"));
            BufferedImage r = new PDFRenderer(doc).renderImage(0, 1f);
            ImageIO.write(r, "png", new File(d, "prueba-render.png"));
            String[] n = {"PNG", "TIFF", "SVG"};
            for (int i = 0; i < 3; i++) {
                int esq = r.getRGB(i * 200 + 10, 10), cen = r.getRGB(i * 200 + 100, 100);
                ver("PDF " + n[i] + ": se ve el fondo rojo en la esquina " + c(esq), rojo(esq));
                ver("PDF " + n[i] + ": el dibujo está en el centro " + c(cen), i == 2 ? verde(cen) : azul(cen));
            }
            int jc = r.getRGB(610, 10);
            ver("PDF JPG: se tapa el fondo (como antes) " + c(jc), !rojo(jc));
        }
        // Sombra con forma del dibujo
        BufferedImage sil = ImagenesDiploma.silueta(lp, 0.35f);
        ver("sombra: transparente fuera del dibujo", (sil.getRGB(5, 5) >>> 24) == 0);
        ver("sombra: negra al 35% dentro", Math.abs((sil.getRGB(100, 100) >>> 24) - 89) <= 1);
        System.out.println(fallos == 0 ? "TODO BIEN" : ("FALLOS: " + fallos));
        System.exit(fallos == 0 ? 0 : 1);
    }
}
