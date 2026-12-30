import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 2.67: lleva la emisora detrás de un satélite durante su pase: escucha en su bajada, transmite en su subida, y va corrigiendo las dos por lo que se
 * acerca o se aleja (efecto Doppler). No transmite nunca: eso lo hace quien habla, con su micro.
 * - Si se mueve el dial dentro de la banda del satélite, se queda ahí y la subida va detrás. Si se cambia de banda, se deja de seguir.
 * - Mientras se transmite no se le manda nada (muchas no lo admiten).
 * - Al acabar, la emisora queda como estaba.
 * 2.68: a los que solo se escuchan (imágenes, balizas) los sigue sin SPLIT ni subida, y con menos cambios: cada uno deja una raya en la imagen.
 * Todo lo que habla con la emisora va en el hilo del CAT; la ventana solo mira lo que hay puesto.
 */
final class SeguirSatelite {
    private static volatile SeguirSatelite actual;
    /** El que se está siguiendo, o null. */
    static SeguirSatelite actual() { return actual; }

    final Satelites.Satelite sat;
    final Satelites.Canal canal;
    final Orbita.Pase pase;
    private final Orbita.Sitio sitio;
    private final LibroGuardiaUI app;
    private final RigDirecto.DosBandas como;
    private final int sesion, tocaRx, tocaTx, adelanto;
    private final Runnable alCambiar;
    private final AtomicBoolean pendiente = new AtomicBoolean();
    private final javax.swing.Timer reloj;

    /** Dónde se escucha y lo que se corrige a mano la subida, en Hz y como lo ve el satélite. */
    private volatile long baja;
    private volatile int ajuste;
    private volatile long rxPuesta = 0, txPuesta = 0;
    private volatile boolean cw = false;
    private volatile String fin = null;
    private volatile boolean acabado = false, volver = true;
    // solo en el hilo del CAT
    private boolean preparada = false, confirmada = false;
    /** Ya se ha visto que esta emisora se pone exactamente donde se le dice: si luego está en otro sitio, es que él ha movido el dial. */
    private boolean exacta = false;
    private long antesDeTocar, tocadaMs, movidaMs, txMs, dialDeAntes;
    private int sinCaso = 0;

    private SeguirSatelite(LibroGuardiaUI app, Satelites.Satelite sat, Satelites.Canal canal, Orbita.Sitio sitio, Orbita.Pase pase, long baja, int ajuste, Runnable alCambiar) {
        this.app = app;
        this.sat = sat;
        this.canal = canal;
        this.sitio = sitio;
        this.pase = pase;
        this.baja = baja;
        this.ajuste = ajuste;
        this.alCambiar = alCambiar;
        String m = ControlEmisora.emisoraActiva().modelo;
        como = canal.soloEscuchar() ? RigDirecto.paraOir(m) : RigDirecto.dosBandas(m);
        sesion = app.cat.sesionCat;
        // En FM da igual medio kilohercio; en banda lateral se nota enseguida. Donde hay que dejar de escuchar para tocar la subida, se toca menos.
        tocaRx = canal.fm() ? 500 : 20;
        tocaTx = RigDirecto.subidaCorta(m) ? canal.fm() ? 2500 : 200 : canal.fm() ? 500 : 20;
        adelanto = canal.soloEscuchar() && canal.fm() ? 1000 : 0;      // la frecuencia siempre va bajando: se pone 1 kHz por delante y se deja hasta que se queda 1 kHz atrás
        reloj = new javax.swing.Timer(400, e -> latido());
    }

    /** Por qué no se puede seguir ese satélite con la emisora de ahora; null = sí se puede. */
    static String pega(LibroGuardiaUI app, Satelites.Canal c) {
        if (c.que().equals(Satelites.TIEMPO)) return "Las fotos del tiempo no salen por una emisora: hace falta un receptor SDR.";
        ControlEmisora.EmisoraConfig e = ControlEmisora.emisoraActiva();
        if (e == null || !app.catConectado) return "Conecta la emisora con «Conectar CAT».";
        String m = ControlEmisora.modeloCorto(e.modelo);
        if (c.soloEscuchar()) return !RigDirecto.oye(e.modelo, c.bajaA()) ? "La " + m + " no recibe esa frecuencia." : RigDirecto.actual == null ? "Hace falta la conexión directa (sin OmniRig): Mi Estación → Mis emisoras." : null;
        if (RigDirecto.dosBandas(e.modelo) == null) return ControlEmisora.topeHz(e.modelo) < 144_000_000 ? "La " + m + " no tiene 2 m ni 70 cm." : "Con la " + m + " todavía no se puede. Pon tú las frecuencias.";
        if (RigDirecto.actual == null) return "Hace falta la conexión directa (sin OmniRig): Mi Estación → Mis emisoras.";
        if (Math.max(c.bajaA(), c.subeA()) > ControlEmisora.topeHz(e.modelo)) return "La " + m + " no llega a esas frecuencias.";
        return null;
    }

    static SeguirSatelite empezar(LibroGuardiaUI app, Satelites.Satelite s, Satelites.Canal c, Orbita.Sitio q, Orbita.Pase p, long baja, int ajuste, Runnable alCambiar) {
        dejar("");
        SeguirSatelite x = new SeguirSatelite(app, s, c, q, p, baja, ajuste, alCambiar);
        actual = x;
        x.decirAlLog();
        x.reloj.start();
        x.latido();
        app.cat.registroCat("Satélite " + s.nombre() + ": se empieza a seguir (" + x.como + ")");
        return x;
    }
    static void dejar(String porque) { SeguirSatelite x = actual; if (x != null) x.acaba(porque, true); }

    boolean enMarcha() { return fin == null; }
    /** Por qué ha acabado; «» = porque se le ha dicho. */
    String fin() { return fin; }
    long escucha() { return rxPuesta; }
    long transmite() { return txPuesta; }
    long baja() { return baja; }
    /** Moverse por la banda del satélite desde la ventana. */
    void irA(long nueva) { baja = nueva; decirAlLog(); }
    void ajustar(int hz) { ajuste = hz; decirAlLog(); }

    /** Lo que se apunta en el LOG mientras se sigue: la banda y la frecuencia de subida, la de bajada y la vía. */
    private void decirAlLog() {
        if (canal.soloEscuchar()) { app.ponerPorSatelite(null); return; }      // con quien solo se escucha no hay contacto que apuntar
        long b = baja, s = canal.subidaDe(dentro(b));
        app.ponerPorSatelite(new LibroGuardiaUI.PorSatelite(Via.SATELITE + " " + sat.nombre(), canal.fm() ? "FM" : cw ? "CW" : "SSB", s, b, true, pase.pone() + 120_000));
    }
    private long dentro(long b) { return Math.max(canal.bajaDe(), Math.min(canal.bajaA(), b)); }

    private void latido() {
        if (acabado) { reloj.stop(); return; }
        if (!app.catConectado || app.cat.sesionCat != sesion) { fin = fin == null ? "Se ha desconectado la emisora" : fin; terminado(); return; }
        if (!pendiente.compareAndSet(false, true)) return;
        app.cat.ordenesCat.add(r -> {
            try { if (r instanceof RigDirecto d) paso(d); }
            catch (RuntimeException e) { app.cat.registroCat("Satélite: " + e); acaba("No se puede mandar a la emisora: " + e.getMessage(), true); }
            finally { pendiente.set(false); }
        });
    }

    private void acaba(String porque, boolean comoEstaba) {
        if (fin != null) return;
        volver = comoEstaba;
        fin = porque;
        app.cat.registroCat("Satélite " + sat.nombre() + ": se deja de seguir" + (porque.isEmpty() ? "" : " (" + porque + ")"));
    }

    private void terminado() {
        acabado = true;
        reloj.stop();
        if (actual == this) actual = null;
        javax.swing.SwingUtilities.invokeLater(() -> { if (actual == null) app.ponerPorSatelite(null); alCambiar.run(); });
    }

    private static long redonda(long hz) { return Math.round(hz / 10.0) * 10; }

    /** Cada 0,4 segundos, en el hilo del CAT. */
    private void paso(RigDirecto r) {
        if (acabado) return;
        if (fin != null) { if (r.satDejar(volver)) terminado(); return; }
        long ahora = System.currentTimeMillis();
        Orbita.Vista v = sat.orbita().desde(sitio, ahora);
        if (v == null || ahora > pase.pone() + 5000) { acaba(sat.nombre() + " ya se ha puesto", true); return; }
        long rx = redonda(v.seOye(baja)) + canal.corre() - adelanto, tx = canal.soloEscuchar() ? 0 : redonda(v.hayQueTransmitir(canal.subidaDe(dentro(baja)) + ajuste));
        if (!preparada) {
            if (r.transmite()) return;
            r.satPreparar(como, rx, modo(canal.modoBaja()), tx, modo(canal.modoSube()), canal.tono());
            preparada = true;
            poner(rx, r.satEscucha(), ahora);
            txPuesta = tx;
            movidaMs = ahora;      // un momento para que lo haga todo
            alCambiar.run();
            return;
        }
        boolean hablando = r.transmite();
        if (hablando) txMs = ahora;
        if (hablando && (como != RigDirecto.DosBandas.ICOM_SAT || canal.soloEscuchar())) return;
        if (r.satAjeno()) { acaba("Has cambiado de frecuencia", false); return; }
        long dial = r.satEscucha();
        boolean sePuede = hablando || ahora - txMs > 700 && mirarDial(dial, ahora);
        if (fin != null) return;
        boolean c = !canal.fm() && (r.getInt("Mode") == RigDirecto.PM_CW_U || r.getInt("Mode") == RigDirecto.PM_CW_L);
        if (c != cw) { cw = c; decirAlLog(); }
        if (!sePuede || ahora - movidaMs < 900) return;      // la emisora no ha contestado todavía a lo último, o está moviendo el dial: se le deja
        rx = redonda(v.seOye(baja)) + canal.corre() - adelanto;
        long falta = rx + adelanto - rxPuesta;
        if (adelanto > 0 ? falta <= -adelanto || falta > adelanto + 500 : Math.abs(rx - rxPuesta) >= tocaRx) {
            if (!r.satBajada(rx, dial)) return;      // acaba de mover el dial: en la vuelta siguiente se mira
            poner(rx, dial, ahora);
        }
        if (hablando || canal.soloEscuchar()) return;
        tx = redonda(v.hayQueTransmitir(canal.subidaDe(dentro(baja)) + ajuste));
        if (Math.abs(tx - txPuesta) >= tocaTx) { txPuesta = tx; r.satSubida(tx); }
    }
    private static int modo(String m) { return switch (m) { case "FM" -> RigDirecto.PM_FM; case "LSB" -> RigDirecto.PM_SSB_L; default -> RigDirecto.PM_SSB_U; }; }
    private void poner(long hz, long dial, long ahora) { antesDeTocar = dial; rxPuesta = hz; tocadaMs = ahora; confirmada = false; }

    /** ¿Ha llegado la emisora a donde se le ha dicho? Y, si ya estaba, ¿ha movido él el dial? true = se le puede mandar otra cosa. */
    private boolean mirarDial(long dial, long ahora) {
        boolean quieto = dial == dialDeAntes;
        dialDeAntes = dial;
        long d = dial - rxPuesta;
        if (d == 0 && ahora - tocadaMs >= 800) exacta = true;      // al cabo de ese rato, seguro que se ha leído de la emisora
        if (!confirmada) {
            if (d == 0) { confirmada = exacta; sinCaso = 0; return true; }
            if (dial == antesDeTocar) {      // sigue donde estaba
                if (ahora - tocadaMs < 2500) return false;
                if (++sinCaso >= 3) { acaba("La emisora no cambia de frecuencia por el cable", true); return false; }
                rxPuesta = dial;
                confirmada = true;
                return true;
            }
            if (!quieto && ahora - tocadaMs < 1000) return false;
            if (!exacta && Math.abs(d) <= (canal.fm() ? 3000 : 60)) { rxPuesta = dial; confirmada = true; sinCaso = 0; return true; }      // la emisora va a saltos y lo ha redondeado
        }
        if (Math.abs(d) < 10) return true;
        movidaMs = ahora;
        if (!quieto) return false;      // todavía lo está girando
        long nueva = baja + d;
        if (nueva < canal.bajaDe() - 20_000 || nueva > canal.bajaA() + 20_000) { acaba("Has cambiado de frecuencia", false); return false; }
        baja = nueva;
        rxPuesta = dial;
        confirmada = true;
        decirAlLog();
        return false;
    }
}
