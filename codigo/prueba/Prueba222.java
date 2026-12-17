import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.PDFRenderer;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.Random;

public class Prueba222 {
    static int fallos = 0;
    static void ver(String q, boolean ok) { System.out.println((ok ? "OK    " : "FALLO ") + q); if (!ok) fallos++; }

    public static void main(String[] a) throws Exception {
        File d = new File("pruebas"); d.mkdirs();
        // Foto grande «real» (ruido + degradado): 4000x2800, sin transparencia, guardada como PNG (pesa mucho)
        Random rnd = new Random(1);
        BufferedImage foto = new BufferedImage(4000, 2800, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 2800; y++) for (int x = 0; x < 4000; x++)
            foto.setRGB(x, y, new Color((x * 255 / 4000 + rnd.nextInt(40)) % 256, (y * 255 / 2800 + rnd.nextInt(40)) % 256, rnd.nextInt(256)).getRGB());
        File fFoto = new File(d, "foto.png"); ImageIO.write(foto, "png", fFoto);
        File fFotoJpg = new File(d, "foto.jpg"); ImageIO.write(foto, "jpg", fFotoJpg);
        // Logo transparente grande 3000x3000
        BufferedImage logo = new BufferedImage(3000, 3000, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = logo.createGraphics(); g.setColor(Color.BLUE); g.fillOval(500, 500, 2000, 2000); g.dispose();
        File fLogo = new File(d, "logo.png"); ImageIO.write(logo, "png", fLogo);
        System.out.println("foto.png " + fFoto.length() / 1024 + " KB, foto.jpg " + fFotoJpg.length() / 1024 + " KB, logo.png " + fLogo.length() / 1024 + " KB");

        float A4L = 297f * 72f / 25.4f, A4C = 210f * 72f / 25.4f;
        for (int nivel = 0; nivel < 3; nivel++) {
            ImagenesDiploma.ppp = ImagenesDiploma.PPP_NIVELES[nivel];
            ImagenesDiploma.calidadJpg = ImagenesDiploma.JPG_NIVELES[nivel];
            File out = new File(d, "diploma" + nivel + ".pdf");
            try (PDDocument doc = new PDDocument()) {
                PDPage page = new PDPage(new PDRectangle(A4L, A4C)); doc.addPage(page);
                try (PDPageContentStream s = new PDPageContentStream(doc, page)) {
                    s.drawImage(ImagenesDiploma.paraPdfHoja(fFoto, doc), 0, 0, A4L, A4C);   // fondo
                    s.drawImage(ImagenesDiploma.paraPdf(fFotoJpg, doc, 200, 140), 50, 50, 200, 140); // foto pequeña
                    s.drawImage(ImagenesDiploma.paraPdf(fLogo, doc, 150, 150), 600, 400, 150, 150);  // logo transparente
                }
                doc.save(out);
                if (nivel == 0) {
                    BufferedImage r = new PDFRenderer(doc).renderImage(0, 1f);
                    int esq = r.getRGB(600 + 5, (int) (A4C - 400 - 150) + 5), cen = r.getRGB(675, (int) (A4C - 475));
                    ver("logo: se ve el fondo en su esquina (transparencia)", new Color(esq).getBlue() < 230 || new Color(esq).getRed() > 20);
                    ver("logo: centro azul", new Color(cen).getBlue() > 200 && new Color(cen).getRed() < 60);
                }
            }
            System.out.println("nivel " + nivel + ": " + out.length() / 1024 + " KB");
            if (out.length() <= 1_950_000L) { ver("cabe en 2 MB (nivel " + nivel + ", el peor caso: foto de puro ruido)", true); break; }
            if (nivel == 2) ver("cabe en 2 MB con algún nivel", false);
        }
        ImagenesDiploma.ppp = 200;
        // Sin caja: como antes (no se reduce)
        BufferedImage rr = ImagenesDiploma.reducir(foto, 0, 0);
        ver("sin caja no se reduce", rr == foto);
        BufferedImage r2 = ImagenesDiploma.reducir(foto, A4L, A4C);
        ver("fondo A4 a 200 ppp: " + r2.getWidth() + "x" + r2.getHeight(), Math.abs(r2.getWidth() - 2339) <= 2 && r2.getHeight() >= 1653);
        BufferedImage peq = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
        ver("una imagen pequeña no se agranda", ImagenesDiploma.reducir(peq, A4L, A4L) == peq);

        // Registro: se tapan las claves
        ver("tapar clave", Registro.tapar("FTP clave=Secreta123 ok").equals("FTP clave=*** ok"));
        ver("tapar password json", Registro.tapar("{\"password\":\"abc\"}").contains("***") && !Registro.tapar("{\"password\":\"abc\"}").contains("abc"));
        ver("texto normal intacto", Registro.tapar("Conectado a la emisora FT-891 en COM3").equals("Conectado a la emisora FT-891 en COM3"));
        System.out.println(fallos == 0 ? "TODO BIEN" : "FALLOS: " + fallos);
        System.exit(fallos == 0 ? 0 : 1);
    }
}
