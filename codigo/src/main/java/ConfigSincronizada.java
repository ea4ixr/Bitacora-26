import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

/**
 * Configuración que viaja entre «mis ordenadores» (6-dic-2026, versión 1.78).
 *
 * Idea de Javier: esté donde esté, lo que tiene en el ordenador de casa lo tiene donde vaya, sin hacer nada.
 * Se sincroniza TODO lo que se puede (servicios online, operadores, emisoras y CAT, digitales, CW, RTTY, filtros
 * del cluster, diplomas, QSL...), sin opciones para elegir. NO se sincroniza:
 *  - el audio (cada ordenador tiene sus tarjetas de sonido),
 *  - los puertos (COM del CAT, PTT, CW): en cada ordenador son distintos,
 *  - el carné del ordenador (SYNC_DEV_*), la cuenta de Bitácora 26, el radioclub (llega del radioclub),
 *  - tamaños de ventana, escala de pantalla, rutas de este ordenador y marcas internas.
 *
 * Cada opción lleva la fecha en que se cambió por última vez en este ordenador (config_cambios.properties, que no
 * se sincroniza). Gana el cambio más reciente. Lo que nunca se ha cambiado desde la 1.78 lleva una fecha «antigua»
 * que depende de cuándo se instaló el programa: así, la primera vez, la configuración del ordenador más antiguo
 * (el de casa) gana a la de uno recién instalado, y un ordenador nuevo nunca pisa la buena con la de fábrica.
 */
final class ConfigSincronizada {
    private ConfigSincronizada() { }

    private static final String[] SI = {
            // Servicios online (cada operador con lo suyo)
            "QRZ_", "LOTW_", "EQSL_", "CLUBLOG_", "HRDLOG_", "HAMQTH_", "SERVICIOS_POR_OPERADOR", "QSL_",
            // Los servicios de cada operador se guardan como SERVICIOS_<operador>_<opción> (por ejemplo SERVICIOS_EA4IXR_QRZ_API_KEY)
            "SERVICIOS_",
            // Operadores y lo suyo (diplomas, FTP, copias)
            "OPERADORES_GUARDADOS", "OPERADOR_FICHA_", "OP_FTP_", "OP_DIP_", "OP_COPIA_",
            // Emisoras y CAT (sin los puertos)
            "EMISORAS", "EMISORA_ACTIVA", "CAT_AUTO_ARRANQUE",
            // Mis antenas (2.00): las antenas, sus ajustes del acoplador y la antena de cada emisora
            "ANTENAS", "EMISORA_ANTENA_",
            // Memorias de frecuencia, ajustes de un toque y menús favoritos de cada emisora (2.49)
            "MEMORIAS", "AJUSTES_", "MENUS_FAVORITOS_",
            // Digitales, CW, RTTY, cluster, diplomas, mapa y avisos
            "DIGITALES_", "CW_MACRO_", "CW_TONO", "CW_TX_MODO", "CW_SQL", "CW_AFC", "CW_LINEA", "CW_SEGUIR",
            "RTTY_", "CLUSTERDX_", "CWAPR_", "DIPLOMA_CFG_", "DIPLOMA_MODO_", "ONAIR_COMENTARIO", "ACT_AVISAR", "MAPA_"};

    private static final String[] NO_EXACTO = {
            "LOTW_TQSL",                                                          // dónde está TQSL en este ordenador
            "DIGITALES_ENTRADA", "DIGITALES_SALIDA", "DIGITALES_CANAL", "DIGITALES_CANAL_SALIDA", "DIGITALES_NIVEL_TX",   // audio
            "DIGITALES_PTT", "DIGITALES_PTT_PUERTO", "DIGITALES_SERIE", "DIGITALES_PROGRAMA",                           // PTT y puertos
            "CWAPR_MIC", "CWAPR_PUERTO", "CWAPR_FUENTE"};                                                                 // Aprender CW: micrófono, puerto y manipulador de este ordenador                          // PTT y puertos

    /** ¿Esta opción viaja entre mis ordenadores? */
    static boolean seSincroniza(String k) {
        if (k == null || k.isEmpty()) return false;
        for (String n : NO_EXACTO) if (k.equals(n)) return false;
        if (k.contains("_ULTIMA") || k.contains("_SYNC_")) return false;   // marcas de descarga y la propia sincronización
        if (k.startsWith("SERVICIOS_") && k.endsWith("_LOTW_TQSL")) return false;   // dónde está TQSL en este ordenador
        for (String s : SI) if (k.startsWith(s)) return true;
        return false;
    }

    // ------------------------------------------------------------------ fechas de cada cambio (no se sincronizan)

    private static File ficheroCambios() {
        File d = new File(System.getProperty("user.home"), "Documents" + File.separator + CarpetaDatos.NOMBRE);
        d.mkdirs();
        return new File(d, "config_cambios.properties");
    }

    private static synchronized Properties cambios() {
        Properties p = new Properties();
        File f = ficheroCambios();
        if (f.isFile()) try (java.io.FileInputStream i = new java.io.FileInputStream(f)) { p.load(i); } catch (Exception ignored) { }
        return p;
    }

    private static synchronized void guardarCambios(Properties p) {
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(ficheroCambios())) {
            p.store(o, "Fecha del ultimo cambio de cada opcion (no se sincroniza)");
        } catch (Exception ignored) { }
    }

    /** Cuándo se instaló el programa en este ordenador (lo más antiguo: la base de datos o la configuración). */
    private static synchronized long instalacion() {
        Properties p = cambios();
        try { return Long.parseLong(p.getProperty("#INSTALACION", "")); } catch (Exception ignored) { }
        long t = System.currentTimeMillis();
        File d = new File(System.getProperty("user.home"), "Documents" + File.separator + CarpetaDatos.NOMBRE);
        for (String n : new String[]{"libro_guardia.db", "config.properties"}) {
            try {
                java.nio.file.attribute.BasicFileAttributes a = java.nio.file.Files.readAttributes(new File(d, n).toPath(),
                        java.nio.file.attribute.BasicFileAttributes.class);
                t = Math.min(t, Math.min(a.creationTime().toMillis(), a.lastModifiedTime().toMillis()));
            } catch (Exception ignored) { }
        }
        p.setProperty("#INSTALACION", String.valueOf(t));
        guardarCambios(p);
        return t;
    }

    /**
     * Fecha del último cambio de esa opción en este ordenador. Si nunca se ha cambiado desde la 1.78, una fecha
     * «antigua» negativa: cuanto más antiguo es el ordenador, mayor (así gana el de casa frente a uno recién instalado).
     */
    static long fecha(String k) {
        String v = cambios().getProperty(k);
        if (v != null) try { return Long.parseLong(v); } catch (Exception ignored) { }
        return -instalacion();
    }

    /** ConfigApp avisa aquí cuando se cambia una opción que viaja (con la fecha de ahora). */
    static void apuntarCambio(String k) {
        if (!seSincroniza(k)) return;
        Properties p = cambios();
        p.setProperty(k, String.valueOf(System.currentTimeMillis()));
        guardarCambios(p);
    }

    // ------------------------------------------------------------------ lo que se manda y lo que se recibe

    /** Las opciones que viajan, tal como se mandan (las emisoras, sin el puerto de este ordenador). */
    static Map<String, String> estado() {
        Map<String, String> r = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : LibroGuardiaUI.ConfigApp.todas().entrySet()) {
            if (!seSincroniza(e.getKey()) || e.getValue() == null || e.getValue().isEmpty()) continue;   // nunca se manda nada vacío
            r.put(e.getKey(), e.getKey().equals("EMISORAS") ? emisorasSinPuertos(e.getValue()) : e.getValue());
        }
        return r;
    }

    /**
     * Deja aquí lo que llega de otro ordenador mío, si es más nuevo que lo de aquí. valor null = allí se quitó.
     * Devuelve true si ha cambiado algo.
     */
    static boolean aplicar(String k, String valor, long f) {
        if (!seSincroniza(k)) return false;
        String antes = LibroGuardiaUI.ConfigApp.get(k, null);
        if (!ganaLoQueLlega(antes, valor, fecha(k), f)) return false;
        if (valor == null || valor.isEmpty()) {
            if (antes == null || antes.isEmpty()) { anotar(k, f); return false; }
            LibroGuardiaUI.ConfigApp.quitarSinAnotar(k);
        } else {
            String nuevo = k.equals("EMISORAS") ? emisorasConMisPuertos(valor, antes == null ? "" : antes) : valor;
            if (nuevo.equals(antes)) { anotar(k, f); return false; }
            LibroGuardiaUI.ConfigApp.ponerSinAnotar(k, nuevo);
        }
        anotar(k, f);
        return true;
    }

    /**
     * ¿Se queda lo que llega? Gana el cambio más reciente. Pero si aquí esa opción está vacía (nunca se configuró en este
     * ordenador) y lo que llega tiene valor, se queda siempre lo que llega: un ordenador sin configurar nunca puede
     * impedir que le llegue la configuración de los otros (fallo de la 1.80: el portátil no recibía los servicios online).
     */
    static boolean ganaLoQueLlega(String aqui, String llega, long fechaAqui, long fechaLlega) {
        boolean aquiVacio = aqui == null || aqui.isEmpty();
        boolean llegaVacio = llega == null || llega.isEmpty();
        if (aquiVacio && !llegaVacio) return true;
        if (llegaVacio && !aquiVacio && fechaLlega <= 0) return false;   // vaciar solo cuenta si allí se vació de verdad
        return fechaAqui < fechaLlega;
    }

    /** Huella de la lista de lo que viaja y de la regla para aplicarlo: si cambia en una versión nueva, se vuelve a leer todo lo recibido. */
    static String marcaLista() {
        return Integer.toHexString(java.util.Arrays.hashCode(SI) * 31 + java.util.Arrays.hashCode(NO_EXACTO)) + "-vacio";
    }

    private static void anotar(String k, long f) {
        Properties p = cambios();
        p.setProperty(k, String.valueOf(f));
        guardarCambios(p);
    }

    // ------------------------------------------------------------------ emisoras: el puerto es de cada ordenador
    // Cada emisora es una línea: nombre|modelo|rig|activa[|conexion|puerto|baudios]

    static String emisorasSinPuertos(String s) {
        StringBuilder sb = new StringBuilder();
        for (String l : s.split("\n")) {
            if (l.isBlank()) continue;
            String[] c = l.split("\\|", -1);
            if (c.length >= 7) c[5] = "";
            if (sb.length() > 0) sb.append('\n');
            sb.append(String.join("|", c));
        }
        return sb.toString();
    }

    /** Las emisoras que llegan, con la conexión y el puerto que ya tenía cada una aquí (las nuevas: si solo hay un puerto, ese). */
    static String emisorasConMisPuertos(String llegan, String aqui) {
        Map<String, String[]> mias = new LinkedHashMap<>();
        for (String l : aqui.split("\n")) {
            String[] c = l.split("\\|", -1);
            if (c.length >= 3 && !c[0].isBlank()) mias.put(c[0], c);
        }
        java.util.List<String> puertos = null;
        StringBuilder sb = new StringBuilder();
        for (String l : llegan.split("\n")) {
            if (l.isBlank()) continue;
            String[] c = l.split("\\|", -1);
            if (c.length < 3) continue;
            String[] m = mias.get(c[0]);
            if (m != null) {
                c[2] = m[2];   // el RIG de OmniRig de este ordenador
                if (m.length >= 7) {
                    if (c.length < 7) c = new String[]{c[0], c[1], c[2], c.length > 3 ? c[3] : "1", m[4], m[5], m[6]};
                    else { c[4] = m[4]; c[5] = m[5]; }
                } else if (c.length >= 7) {
                    c = new String[]{c[0], c[1], c[2], c[3]};   // aquí va por OmniRig: se queda así
                }
            } else if (c.length >= 7 && "D".equals(c[4]) && c[5].isEmpty()) {
                if (puertos == null) puertos = ControlEmisora.puertosSerie();
                if (puertos.size() == 1) c[5] = puertos.get(0);   // emisora nueva por conexión directa: el único puerto que hay
            }
            if (sb.length() > 0) sb.append('\n');
            sb.append(String.join("|", c));
        }
        return sb.toString();
    }
}
