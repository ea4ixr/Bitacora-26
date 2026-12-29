import java.util.ArrayDeque;

/**
 * 2.65 (Javier, 29-dic-2026: «la idea es que se vean todos siempre»): la Kenwood TS-870 solo dice por el cable el medidor que tiene elegido con su tecla METER
 * (orden RM de su manual: 0 ninguno, 1 SWR, 2 COMP y 3 ALC). Mientras transmite se le van eligiendo los tres, uno detrás de otro, y al soltar se le deja el que tenía.
 * Aquí solo se decide qué mandarle y qué se enseña: quien habla con la emisora es ControlEmisora, desde su hilo de lectura.
 * Comprobado con la de Javier (29-dic-2026, 37 cambios hablando): acepta el cambio transmitiendo y en 15 a 47 ms ya contesta con el medidor nuevo y su valor;
 * a veces pasa un instante por el 0.
 */
final class MedidoresPorTurno {
    private static final int EMPIEZA = 250;    // en CW entra y sale de transmitir entre letra y letra: por menos de esto no se le toca nada
    private static final int VUELVE = 500;     // al soltar, se espera un poco antes de dejarle el suyo (por si sigue hablando)
    static final int RATO = 600;               // cada uno se mira un tercio del tiempo y la voz va a golpes: se enseña lo más alto de este rato

    private boolean puede = true, tx = false, girando = false, leido = false;
    private int suyo = -1, elegido = 0, vistos = 0, turnos = 0, intentos = 0;
    private long cambioTx = 0, devueltoMs = 0;
    private record Dato(long ms, int v) { }
    private final ArrayDeque<Dato>[] rato = nuevo();
    @SuppressWarnings("unchecked") private static ArrayDeque<Dato>[] nuevo() {
        ArrayDeque<Dato>[] r = new ArrayDeque[4];
        for (int i = 0; i < 4; i++) r[i] = new ArrayDeque<>();
        return r;
    }

    /** Conexión nueva: no se sabe nada de la emisora. */
    synchronized void empezar(boolean puede) {
        this.puede = puede;
        tx = girando = leido = false;
        suyo = -1;
        intentos = 0;
        for (ArrayDeque<Dato> d : rato) d.clear();
    }

    synchronized void transmite(boolean si, long ahora) {
        if (si == tx) return;
        tx = si;
        cambioTx = ahora;
        intentos = 0;
        for (ArrayDeque<Dato> d : rato) d.clear();
        if (si && !girando) { leido = false; vistos = turnos = 0; }
    }

    /** Transmitiendo, lo que se le manda cuando toca leer el medidor. */
    synchronized String pregunta(long ahora) {
        if (!puede || !tx || ahora - cambioTx < EMPIEZA) return "RM;";
        if (!girando) {
            if (!leido) return "RM;";          // antes de tocar nada hay que saber cuál tiene
            girando = true;
            elegido = suyo;
        }
        if (++turnos > 9) {
            if (Integer.bitCount(vistos & 14) < 2) { puede = girando = false; return "RM;"; }   // no hace caso: se enseña solo el que tenga elegido, como antes
            vistos = turnos = 0;
        }
        elegido = elegido % 3 + 1;
        return "RM;RM" + elegido + ";";        // primero se lee el que está puesto y luego se le cambia
    }

    /** Ha contestado (o avisado) que el medidor «cual» marca «v». Devuelve lo que hay que enseñar, o -1 si nada. */
    synchronized int llega(int cual, int v, long ahora) {
        if (cual < 0 || cual > 3) return -1;
        if (!girando) { suyo = cual; leido = true; }
        else if (tx) vistos |= 1 << cual;
        else if (intentos > 0 && cual == suyo) girando = false;      // ya tiene otra vez el suyo
        if (!tx || cual == 0) return -1;
        ArrayDeque<Dato> d = rato[cual];
        d.addLast(new Dato(ahora, v));
        while (ahora - d.peekFirst().ms > RATO) d.removeFirst();
        int m = 0;
        for (Dato x : d) m = Math.max(m, x.v);
        return m;
    }

    /** Recibiendo: lo que hay que mandarle para dejarle el medidor que tenía, o null si no hace falta nada. */
    synchronized String alSoltar(long ahora) {
        if (!girando || tx || ahora - cambioTx < VUELVE || intentos > 0 && ahora - devueltoMs < 400) return null;
        if (++intentos > 4) { girando = false; return null; }
        devueltoMs = ahora;
        return "RM" + suyo + ";RM;";
    }

    /** Al desconectar a medias: la orden que le deja el suyo («» = ya lo tiene). */
    synchronized String pendiente() { return girando ? "RM" + suyo + ";" : ""; }

    /** ¿Se le están cambiando? Entonces lo que conteste no es lo que ha elegido el usuario. */
    synchronized boolean girando() { return girando; }

    /** El usuario ha pulsado METER en el programa. */
    synchronized void elige(int cual) { suyo = cual; }

    synchronized boolean puede() { return puede; }
}
