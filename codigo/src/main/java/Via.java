/**
 * 2.66: por dónde fue un contacto que no fue directo: un repetidor, WiRES-X o un satélite, con su nombre si se ha puesto
 * («WIRES-X 21080», «REPETIDOR ED4ZAB», «SATÉLITE ISS»). Va en la columna «via» de cada contacto.
 * Vacío = directo, o no se sabe. DIRECTO = tenía una y alguien se la ha quitado: se guarda para que los otros ordenadores
 * también la quiten (los de antes de la 2.66 no mandan este dato, y eso no debe borrarla).
 */
final class Via {
    private Via() { }

    static final String DIRECTO = "DIRECTO", REPETIDOR = "REPETIDOR", WIRES = "WIRES-X", SATELITE = "SATÉLITE";
    /** Las que se pueden elegir al escribir un contacto. 2.79: con la voz digital; WIRES-X no es un modo: se pregunta dentro de C4FM. */
    static final String[] MENU = {REPETIDOR, VozDigital.DMR, VozDigital.DSTAR, VozDigital.C4FM, VozDigital.DV, SATELITE};
    /** 2.79: y las de un contacto ya guardado, con el botón derecho. */
    static final String[] MENU_TABLA = {REPETIDOR, "INTERNET", SATELITE};
    /** Todas: ECHOLINK e IRLP solo llegan al importar un ADI de otro programa. 2.79: INTERNET, también con las redes de DMR, D-STAR y C4FM. */
    private static final String[] TIPOS = {REPETIDOR, WIRES, SATELITE, "ECHOLINK", "IRLP", "INTERNET"};

    /** Como se guarda: en mayúsculas, sin espacios de más y corta. */
    static String limpia(String v) {
        String t = v == null ? "" : v.replaceAll("[<>|\\p{Cntrl}]", " ").trim().replaceAll("\\s+", " ").toUpperCase();
        return t.length() > 40 ? t.substring(0, 40).trim() : t;
    }

    /** Como se ve: un contacto directo no pone nada. */
    static String paraVer(String v) {
        String t = limpia(v);
        return t.equals(DIRECTO) ? "" : t;
    }

    static String tipo(String v) {
        String t = paraVer(v);
        for (String x : TIPOS) if (t.equals(x) || t.startsWith(x + " ")) return x;
        return "";
    }

    static String nombre(String v) {
        String t = paraVer(v), k = tipo(v);
        return k.isEmpty() ? t : t.substring(k.length()).trim();
    }

    /** Para la tabla y el formulario, donde no cabe entera: «REP. ED4ZAB», «SAT. RS-44». Sin nombre, el tipo entero. */
    static String corta(String v) {
        String t = paraVer(v), n = nombre(v);
        if (n.isEmpty()) return t;
        return switch (tipo(v)) { case REPETIDOR -> "REP. " + n; case SATELITE -> "SAT. " + n; default -> t; };
    }

    /** Por un repetidor o por internet no cuenta como país trabajado (así es en el DXCC). Directo o por satélite, sí. */
    static boolean cuentaElPais(String v) { return paraVer(v).isEmpty() || tipo(v).equals(SATELITE); }

    /** Lo mismo, para una consulta. */
    static final String SQL_CUENTA_EL_PAIS = "(COALESCE(via,'') IN ('', '" + DIRECTO + "') OR via LIKE '" + SATELITE + "%')";

    // ------------------------------------------------------------------ ADI
    /** Los campos del ADI: PROP_MODE y SAT_NAME son los que entienden los demás programas; el nuestro lleva la vía entera. */
    static String adi(String v) {
        String t = paraVer(v), n = nombre(v);
        if (t.isEmpty()) return "";
        String prop = switch (tipo(v)) {
            case REPETIDOR -> "RPT";
            case WIRES, "INTERNET" -> "INTERNET";
            case "ECHOLINK" -> "ECH";
            case "IRLP" -> "IRL";
            case SATELITE -> n.isEmpty() ? "" : "SAT";   // sin el nombre del satélite, otros programas lo dan por malo
            default -> "";
        };
        return campo("PROP_MODE", prop) + (prop.equals("SAT") ? campo("SAT_NAME", n.equals("ISS") ? "ARISS" : n) : "") + campo("APP_BITACORA26_VIA", t);      // 2.67: ARISS es el nombre de la ISS en los diplomas
    }

    private static String campo(String n, String v) { return v.isEmpty() ? "" : "<" + n + ":" + v.length() + ">" + v + " "; }

    /** De un ADI: la nuestra si está y, si no, lo que diga PROP_MODE (las demás formas de propagación no son una vía). */
    static String deAdi(String nuestra, String prop, String satelite) {
        if (!limpia(nuestra).isEmpty()) return paraVer(nuestra);
        return switch (limpia(prop)) {
            case "RPT" -> REPETIDOR;
            case "SAT" -> limpia(SATELITE + " " + (satelite == null ? "" : limpia(satelite).equals("ARISS") ? "ISS" : satelite));
            case "INTERNET" -> "INTERNET";
            case "ECH" -> "ECHOLINK";
            case "IRL" -> "IRLP";
            default -> "";
        };
    }
}
