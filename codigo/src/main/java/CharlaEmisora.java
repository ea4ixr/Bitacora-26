// 2.52: lo último que se han dicho el programa y la emisora, para «Tengo un problema…» (pedido por Javier, 26-dic-2026).
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Se guarda solo en la memoria: lo que se le manda a la emisora, lo que contesta y lo que marcan los medidores en la pantalla. Son frecuencias, modos
 * y medidores: nada personal. Las tres últimas transmisiones se guardan aparte, porque es lo que antes se pierde: el informe se escribe después.
 */
final class CharlaEmisora {
    private CharlaEmisora() { }

    private record Linea(long ms, char quien, String que) { }
    private static final int MAXIMO = 6000, POR_TRANSMISION = 400;
    private static final long CUANTO_MS = 120_000;
    private static final ArrayDeque<Linea> ultimo = new ArrayDeque<>();
    private static final ArrayDeque<List<Linea>> transmisiones = new ArrayDeque<>();
    private static List<Linea> transmitiendo;
    private static int quedan = 0;      // lo que falta por apuntar después de soltar el PTT
    private static String pantalla = "";

    static void mandado(String t) { apuntar('>', t); }
    static void contestado(String t) { apuntar('<', t); }
    static void mandado(byte[] b) { apuntar('>', hex(b)); }
    static void contestado(byte[] b) { apuntar('<', hex(b)); }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 3);
        for (int i = 0; i < b.length && i < 60; i++) sb.append(i == 0 ? "" : " ").append(String.format("%02X", b[i]));
        return b.length > 60 ? sb + " …" : sb.toString();
    }

    private static synchronized void apuntar(char quien, String que) {
        long ms = System.currentTimeMillis();
        Linea l = new Linea(ms, quien, que);
        ultimo.addLast(l);
        while (ultimo.size() > MAXIMO || !ultimo.isEmpty() && ms - ultimo.peekFirst().ms > CUANTO_MS) ultimo.removeFirst();
        if (transmitiendo != null && transmitiendo.size() < POR_TRANSMISION) transmitiendo.add(l);
        if (transmitiendo != null && quedan > 0 && --quedan == 0) transmitiendo = null;
    }

    /** Ha empezado o ha acabado una transmisión (se apunta con lo de justo antes y lo de justo después). */
    static synchronized void transmite(boolean si) {
        if (si) {
            transmitiendo = new ArrayList<>();
            quedan = 0;
            List<Linea> antes = new ArrayList<>(ultimo);
            transmitiendo.addAll(antes.subList(Math.max(0, antes.size() - 12), antes.size()));
            transmisiones.addLast(transmitiendo);
            while (transmisiones.size() > 3) transmisiones.removeFirst();
        } else if (transmitiendo != null) quedan = 12;
    }

    /** Lo que marcan ahora los medidores en la pantalla: solo se apunta si ha cambiado. */
    static void pantalla(String t) {
        synchronized (CharlaEmisora.class) { if (t.equals(pantalla)) return; pantalla = t; }
        apuntar('=', t);
    }

    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
    private static void escribir(StringBuilder sb, List<Linea> l) {
        for (Linea x : l) sb.append(LocalTime.ofInstant(Instant.ofEpochMilli(x.ms), ZoneId.systemDefault()).format(HORA)).append(' ').append(x.quien).append(' ').append(x.que).append('\n');
    }

    static synchronized boolean hayAlgo() { return !ultimo.isEmpty() || !transmisiones.isEmpty(); }

    /** Todo lo que se sabe, para el informe:  > lo que se le manda   < lo que contesta   = lo que marca la pantalla. */
    static synchronized String todo() {
        StringBuilder sb = new StringBuilder("(  > lo que manda el programa   < lo que contesta la emisora   = lo que marcan los medidores en la pantalla   # lo que hace el programa)\n");
        int n = 0;
        for (List<Linea> t : transmisiones) {
            sb.append("-------- Transmisión ").append(++n).append(" de ").append(transmisiones.size()).append(" --------\n");
            escribir(sb, t);
        }
        sb.append("-------- Los 2 últimos minutos --------\n");
        if (ultimo.isEmpty()) sb.append("(no se han dicho nada)\n");
        escribir(sb, new ArrayList<>(ultimo));
        return sb.toString();
    }

    /** Lo que hace el programa: conexiones, órdenes de los botones y fallos (y todo, si va por OmniRig). */
    static void nota(String t) { apuntar('#', t.trim()); }
}
