import java.util.Locale;

/**
 * 2.64 (Javier, 29-dic-2026: «hay que mirar también los portables, porque qrz.com los reconoce, pero bitácora no»): indicativos con barra
 * (HB9BQU/P, EA4XYZ/7, EA8/DL1ABC). QRZ.com y HamQTH tienen la ficha con el indicativo de casa, y así venía a nombre de otro y se tiraba.
 */
final class Portable {
    private Portable() { }

    /** El indicativo de casa (HB9BQU/P → HB9BQU, EA8/DL1ABC → DL1ABC); «» si no lleva barra o no se ve cuál es. */
    static String casa(String call) {
        if (call == null) return "";
        String c = call.trim().toUpperCase(Locale.ROOT), r = "";
        if (c.indexOf('/') < 0) return "";
        for (String p : c.split("/")) if (p.matches("[A-Z0-9]{1,3}[0-9][A-Z0-9]*[A-Z]") && p.length() >= r.length()) r = p;
        return r;
    }

    /** ¿Está en otro país que el de su casa, en el mar o en el aire? Entonces de su ficha solo vale el nombre: el QTH y el locator son los de casa. */
    static boolean soloNombre(String call) {
        String casa = casa(call);
        if (casa.isEmpty()) return false;
        if (call.trim().toUpperCase(Locale.ROOT).matches(".*/(MM|AM)(/.*)?")) return true;
        String[] aqui = LibroGuardiaUI.paisDeIndicativo(call, ""), suyo = LibroGuardiaUI.paisDeIndicativo(casa, "");
        return aqui != null && suyo != null && !aqui[1].equals(suyo[1]);
    }

    /** Lo que vale de una ficha {nombre, qth, grid} para ese indicativo (null se queda en null). */
    static String[] recorta(String call, String[] ficha) { return ficha == null || !soloNombre(call) ? ficha : new String[]{ficha[0], "", ""}; }
}
