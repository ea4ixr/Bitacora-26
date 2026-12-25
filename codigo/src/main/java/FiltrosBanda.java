// 2.49: «Filtros que no se pierden» y el WIDTH clavado de la FT-891 (idea aprobada por Javier, 25-dic-2026).
import java.awt.Window;
import java.util.*;

/**
 * La FT-891 cambia algunos filtros al cambiar de banda. Aquí se apunta cómo deja cada uno el usuario (WIDTH, NAR, SHIFT y N.R.) en cada
 * banda y modo y, al volver a ella, si la emisora los ha cambiado se le mandan otra vez.
 * Solo en LSB, USB y CW, y nunca con DIGITALES o RTTY abiertos (ahí el ancho lo pone cada uno para eso). Corre en el hilo que lee la emisora.
 * 2.51: y en datos, abre el filtro (mira más abajo).
 */
final class FiltrosBanda {
    static final String CLAVE = "FILTROS_RECORDAR";
    private static final String[] CUALES = {"NA0", "SH0", "IS0", "NR0", "RL0"};      // en este orden se mandan: primero el NAR y luego el WIDTH
    private static final String PREGUNTA = "NA0;SH0;IS0;NR0;RL0;";
    private static final int CALMA = 700, REPASO = 4000;

    private final ControlEmisora cat;
    private final Map<String, String> guardados = new LinkedHashMap<>();             // «40m|LSB» → «0;112;0+0000;1;07»
    private final Map<String, String> leido = new HashMap<>();
    private String emisora = "", sitio = "";
    private long cambio, pregunto, siguiente, ignorar;
    private int fase;                          // 0 nada · 1 acaba de cambiar · 2 preguntado tras el cambio · 3 mandado, a comprobar · 4 tranquila
    private boolean esperando, reciente;       // esperando: falta por contestar algo de lo preguntado; reciente: aún no se ha mirado ninguna banda desde que se conectó
    private String candidato;
    private long candidatoMs;

    // El WIDTH que se acaba de pedir con el mando, para ver si la emisora hace caso
    private String anchoPedido;
    private long anchoMs;
    private int anchoVeces;
    private boolean anchoArreglando;

    FiltrosBanda(ControlEmisora cat) { this.cat = cat; }

    static boolean encendido() { return !"NO".equals(LibroGuardiaUI.ConfigApp.get(CLAVE, "SI")); }
    /** De momento, la FT-891: es la que los pierde. */
    static boolean vale(String modelo) { return modelo != null && modelo.contains("FT-891"); }

    /** Conexión nueva. */
    synchronized void empezar(ControlEmisora.EmisoraConfig e) {
        emisora = e != null && vale(e.modelo) ? e.nombre : "";
        sitio = "";
        fase = 0;
        candidato = anchoPedido = null;
        anchoArreglando = esperando = false;
        reciente = true;
        sitioDatos = "";
        faseDatos = 0;
        leido.clear();
        guardados.clear();
        if (emisora.isEmpty()) return;
        for (String t : LibroGuardiaUI.ConfigApp.get(claveGuardada(), "").split(",")) {
            int i = t.indexOf('=');
            if (i > 0 && t.substring(i + 1).split(";", -1).length == CUALES.length) guardados.put(t.substring(0, i), t.substring(i + 1));
        }
    }
    private String claveGuardada() { return "FILTROS_" + emisora.replaceAll("[^\\p{L}\\p{N}-]+", "_"); }

    private static String modo(int m) {
        return switch (m) { case 33554432 -> "USB"; case 67108864 -> "LSB"; case 8388608, 16777216 -> "CW"; default -> ""; };
    }

    private static long digitalesMs;
    private static boolean digitales;
    /** ¿Hay alguna ventana de FT8, WSPR o RTTY abierta? (se mira una vez por segundo) */
    static boolean conDigitales() {
        long ya = System.currentTimeMillis();
        if (ya - digitalesMs > 1000) {
            digitalesMs = ya;
            boolean si = false;
            try { for (Window w : Window.getWindows()) si |= w.isShowing() && w instanceof VentanaDigitales; } catch (RuntimeException ignored) { }
            digitales = si;
        }
        return digitales;
    }

    /** Un ajuste de un toque va a poner sus filtros: durante ese rato no se mandan los recordados, y luego vale lo que haya quedado. */
    synchronized void valeLoDeAhora(int ms, boolean traeAncho) {
        if (traeAncho) sitioDatos = null;      // 2.51: también en datos
        ignorar = System.currentTimeMillis() + ms;
        reciente = true;
        sitio = "";
        fase = 0;
    }

    /** Qué hay que preguntar ahora a la emisora, o null. hz y modo: los que tiene. */
    synchronized String siguiente(long ya, long hz, int modo) {
        if (emisora.isEmpty() || ya < ignorar) return null;
        if (anchoPedido != null && ya - anchoMs > 600) {      // ¿ha hecho caso al WIDTH?
            anchoMs = ya + 60_000;      // hasta que conteste
            return "SH0;";
        }
        String banda = hz >= 26_500_000 && hz < 28_000_000 ? "CB" : cat.bandaDe(hz), m = modo(modo);
        String enDatos = hz <= 0 ? null : siguienteEnDatos(ya, banda, modo);      // 2.51
        if (enDatos != null) return enDatos;
        if (!encendido() || hz <= 0) { sitio = ""; fase = 0; return null; }
        String aqui = banda == null || banda.isEmpty() || m.isEmpty() || conDigitales() || Compartir.hayAlguien() ? "" : banda + "|" + m;
        if (!aqui.equals(sitio)) {
            sitio = aqui;
            cambio = ya;
            fase = aqui.isEmpty() ? 0 : 1;
            candidato = null;
            esperando = false;
        }
        if (fase == 0) return null;
        if (fase == 1 && ya - cambio >= CALMA || fase == 3 && ya >= siguiente || fase == 4 && ya >= siguiente) {
            leido.clear();
            esperando = true;
            pregunto = ya;
            siguiente = ya + REPASO;
            if (fase == 1) fase = 2;
            return PREGUNTA;
        }
        if (fase == 2 && ya - pregunto > 1500) { fase = 1; cambio = ya; }      // no ha contestado a todo: otra vez
        return null;
    }

    /** Ha contestado una de las cinco («SH0112»). Devuelve las órdenes que hay que mandar, o null. */
    synchronized List<String> llega(String r) {
        if (emisora.isEmpty() || r.length() < 4) return null;
        String que = r.substring(0, 3), v = r.substring(3);
        if (faseDatos == 2 || faseDatos == 4) { List<String> l = llegaEnDatos(que, v); if (l != null) return l; }      // 2.51
        if (!Arrays.asList(CUALES).contains(que)) return null;
        if (que.equals("SH0") && anchoPedido != null && anchoMs > System.currentTimeMillis()) return mirarAncho(v);
        if (fase == 0 || !esperando) return null;
        leido.put(que, v);
        if (leido.size() < CUALES.length) return null;
        StringBuilder sb = new StringBuilder();
        for (String c : CUALES) sb.append(sb.isEmpty() ? "" : ";").append(leido.get(c));
        leido.clear();
        esperando = false;
        String tiene = sb.toString(), quiero = guardados.get(sitio);
        long ya = System.currentTimeMillis();
        if (fase == 2) {
            // La primera vez en esta banda, o recién conectada (vale lo que tenga puesto): se apunta. Y si ya están como los dejó, nada
            if (quiero == null || reciente || quiero.equals(tiene)) {
                if (!tiene.equals(quiero)) guardar(tiene);
                reciente = false;
                fase = 4;
                return null;
            }
            String[] a = tiene.split(";", -1), b = quiero.split(";", -1);
            List<String> l = new ArrayList<>();
            for (int i = 0; i < CUALES.length; i++) if (!a[i].equals(b[i]) || i == 1 && !a[0].equals(b[0])) l.add(CUALES[i] + b[i] + ";");
            fase = 3;
            siguiente = ya + 500;
            return l;
        }
        if (fase == 3) {      // lo que haya quedado, es lo que hay
            fase = 4;
            if (tiene.equals(quiero)) cat.filtrosPuestos(sitio.substring(0, sitio.indexOf('|')));
            else guardar(tiene);
            return null;
        }
        // Tranquila: si lo ha cambiado el usuario (aquí o en la emisora) y sigue así un repaso después, es lo que quiere en esta banda
        if (tiene.equals(quiero)) candidato = null;
        else if (tiene.equals(candidato) && ya - candidatoMs > 1000) { guardar(tiene); candidato = null; }
        else { candidato = tiene; candidatoMs = ya; siguiente = ya + 1500; }
        return null;
    }

    private void guardar(String v) {
        guardados.put(sitio, v);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : guardados.entrySet()) sb.append(sb.isEmpty() ? "" : ",").append(e.getKey()).append('=').append(e.getValue());
        LibroGuardiaUI.ConfigApp.put(claveGuardada(), sb.toString());
    }

    // ------------------------------------------------------------------ 2.51: en datos, el filtro abierto
    // En datos, el filtro de fábrica de la FT-891 es de 500 Hz: en FT8 solo se oía un trozo de la banda (visto con la de Javier, 26-dic-2026).
    // Al entrar en datos o cambiar de banda, si está como viene de fábrica se abre a 3.000 Hz. Si el usuario ha puesto otro ancho, se respeta.
    private static final String ABIERTO = "117";      // encendido y opción 17: 3.000 Hz
    private String sitioDatos = "";                    // null: acaba de poner su filtro un ajuste de un toque, y vale ese
    private long datosMs;
    private int faseDatos, vecesDatos;                 // 0 nada · 1 recién llegada · 2 preguntado · 3 abierto, a comprobar · 4 preguntado otra vez
    private String modoDatos, narDatos, anchoDatos;

    private String siguienteEnDatos(long ya, String banda, int modo) {
        String aqui = modo == RigDirecto.PM_DIG_U || modo == RigDirecto.PM_DIG_L ? banda + "|" : "";
        if (sitioDatos == null) { sitioDatos = aqui; faseDatos = 0; }
        if (!aqui.equals(sitioDatos)) {
            sitioDatos = aqui;
            faseDatos = aqui.isEmpty() ? 0 : 1;
            vecesDatos = 0;
            datosMs = ya;
        }
        if ((faseDatos == 1 || faseDatos == 3) && ya - datosMs >= CALMA) {
            modoDatos = narDatos = anchoDatos = null;
            faseDatos++;
            datosMs = ya;
            return "MD0;NA0;SH0;";
        }
        if ((faseDatos == 2 || faseDatos == 4) && ya - datosMs > 1500) {      // no ha contestado a todo: otra vez
            faseDatos = ++vecesDatos > 4 ? 0 : faseDatos - 1;
            datosMs = ya;
        }
        return null;
    }

    private List<String> llegaEnDatos(String que, String v) {
        switch (que) {
            case "MD0" -> modoDatos = v;
            case "NA0" -> narDatos = v;
            case "SH0" -> anchoDatos = v;
            default -> { return null; }
        }
        if (modoDatos == null || narDatos == null || anchoDatos == null) return null;
        boolean comprobando = faseDatos == 4, estrecho = narDatos.startsWith("1");
        faseDatos = 0;
        if (!modoDatos.startsWith("C") && !modoDatos.startsWith("8")) return null;      // en RTTY, el filtro estrecho es el bueno
        if (comprobando) { cat.filtroDeDatosAbierto(!estrecho && anchoDatos.endsWith("17"), anchoDatos); return null; }
        if (!estrecho && !anchoDatos.endsWith("00") && !anchoDatos.endsWith("10")) return null;      // 00 y 10: el de fábrica, 500 Hz
        faseDatos = 3;
        datosMs = System.currentTimeMillis();
        return List.of("NA00;", "SH0" + ABIERTO + ";");
    }

    // ------------------------------------------------------------------ el WIDTH clavado
    /** Se acaba de mover el mando WIDTH: «112» = encendido y opción 12. */
    synchronized void anchoMandado(String v) {
        if (emisora.isEmpty()) return;
        anchoPedido = v;
        anchoMs = System.currentTimeMillis();
        anchoVeces = 0;
    }

    private List<String> mirarAncho(String v) {
        if (v.equals(anchoPedido)) {
            anchoPedido = null;
            if (anchoArreglando) { anchoArreglando = false; cat.anchoArreglado(true); }
            return null;
        }
        if (++anchoVeces < 2) {      // puede haberse perdido la orden: otra vez
            anchoMs = System.currentTimeMillis();
            return List.of("SH0" + anchoPedido + ";");
        }
        String pedido = anchoPedido;
        anchoPedido = null;
        if (anchoArreglando) { anchoArreglando = false; cat.anchoArreglado(false); }
        else cat.anchoClavado(pedido);
        return null;
    }

    /** Se va a pulsar A/B dos veces: mientras tanto no se mira nada, y luego se comprueba. */
    synchronized void arreglando(String pedido) {
        ignorar = System.currentTimeMillis() + 1500;
        anchoArreglando = true;
        anchoPedido = pedido;
        anchoMs = ignorar;
        anchoVeces = 0;
    }
}
