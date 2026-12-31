import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** 2.75: lo que se guarda de la radio, en Documentos → Libro de Guardia → radio: las emisoras de FM encontradas y las que se han guardado como suyas. */
final class MisRadios {
    static final String FM = "FM", OC = "OC", NET = "NET";
    /** «donde»: los hercios, o la dirección si es por internet. */
    record Radio(String tipo, String donde, String nombre, String iso) {
        long hz() { try { return Long.parseLong(donde); } catch (NumberFormatException e) { return 0; } }
        boolean misma(Radio r) { return tipo.equals(r.tipo) && donde.equals(r.donde); }
    }
    /** 2.76: «mio»: el nombre lo ha puesto él, y no se le cambia; «pi»: el número que manda la emisora, 0 = no se sabe. */
    static final class EnFm { final long hz; double db; String nombre; boolean mio = false; int pi = 0; EnFm(long hz, double db, String nombre) { this.hz = hz; this.db = db; this.nombre = nombre; } }

    private static File f(String n) { return new File(OndaCorta.carpeta(), n); }
    private static List<String> leer(String n) { try { return f(n).isFile() ? Files.readAllLines(f(n).toPath(), StandardCharsets.UTF_8) : List.of(); } catch (IOException e) { System.err.println("[Radio] " + n + ": " + e); return List.of(); } }
    private static void guardar(String n, List<String> l) {
        try {
            File t = f(n + ".nuevo");
            Files.write(t.toPath(), l, StandardCharsets.UTF_8);
            Files.move(t.toPath(), f(n).toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) { System.err.println("[Radio] no se ha podido guardar " + n + ": " + e); }
    }
    private static String limpio(String s) { return s == null ? "" : s.replaceAll("[\\t\\r\\n]", " ").trim(); }

    static List<EnFm> fm() {
        List<EnFm> l = new ArrayList<>();
        for (String s : leer("fm.txt")) {
            String[] c = s.split("\t", -1);
            if (c.length < 3 || !c[0].matches("\\d+")) continue;
            try {
                EnFm e = new EnFm(Long.parseLong(c[0]), Double.parseDouble(c[1]), c[2]);
                if (c.length >= 5) { e.mio = c[3].equals("MIO"); e.pi = Integer.parseInt(c[4], 16); }
                l.add(e);
            } catch (NumberFormatException e) { }
        }
        return l;
    }
    static void fm(List<EnFm> l) { List<String> s = new ArrayList<>(); for (EnFm e : l) s.add(e.hz + "\t" + Math.round(e.db) + "\t" + limpio(e.nombre) + "\t" + (e.mio ? "MIO" : "") + "\t" + String.format("%04X", e.pi)); guardar("fm.txt", s); }

    static List<Radio> mias() {
        List<Radio> l = new ArrayList<>();
        for (String s : leer("mis-emisoras.txt")) { String[] c = s.split("\t", -1); if (c.length >= 4) l.add(new Radio(c[0], c[1], c[2], c[3])); }
        return l;
    }
    static void mias(List<Radio> l) { List<String> s = new ArrayList<>(); for (Radio r : l) s.add(r.tipo() + "\t" + limpio(r.donde()) + "\t" + limpio(r.nombre()) + "\t" + limpio(r.iso())); guardar("mis-emisoras.txt", s); }
}
