import javax.swing.*;
import java.awt.*;
import java.util.function.BiConsumer;

/**
 * 2.69: lo que se está escuchando con el RTL-SDR, sin emisora: una frecuencia fija o un satélite, corrigiéndola durante el pase.
 * Solo hay uno a la vez, como el propio RTL-SDR. Lo que llega va a quien lo haya pedido: al sonido (voz, balizas, imágenes) o a las fotos del tiempo.
 * 2.72: también a la cascada principal, sin emisora, y a la prueba de Mi Estación → RTL-SDR: la señal va a los dos sitios, al dibujo y al sonido.
 * 2.73: si lo tenía la cascada de la emisora, lo suelta ella sola; mientras se recibe, la cascada enseña esta señal, y al terminar vuelve la suya.
 * 2.75: también para RADIO y AVIONES. Los aviones reciben la señal sin tocar.
 */
final class EscuchaRtl {
    static final String C_ALTAVOZ = "RTL_ALTAVOZ";
    private static EscuchaRtl actual;
    static EscuchaRtl actual() { EscuchaRtl e = actual; return e != null && e.activa() ? e : null; }

    final Satelites.Satelite sat;      // null: una frecuencia fija
    final Satelites.Canal canal;
    final Orbita.Pase pase;
    final String modo;
    /** El sonido; null con las fotos del tiempo. */
    volatile AudioRtl audio;
    /** 2.72: para quién es. */
    static final String SATELITE = "SATELITE", SSTV = "SSTV", CASCADA = "CASCADA", PRUEBA = "PRUEBA", RADIO = "RADIO", AVIONES = "AVIONES";
    final String para;
    /** 2.75: quién lo está usando, para decirlo en las demás ventanas. */
    String quien() {
        return sat != null ? "Satélites" : switch (para) { case SSTV -> "DIGITALES → SSTV"; case CASCADA -> "la cascada"; case RADIO -> Utilidades.RADIO; case AVIONES -> Utilidades.AEREA; default -> "la prueba del RTL-SDR"; };
    }
    /** 2.72: la señal tal cual (I y Q, ReceptorRtl.FS por segundo) y, si hace falta, todo lo que se recoge de una vez. En el hilo del receptor. */
    interface Senal {
        void iq(float[] iq, int n);
        default void crudo(float[] i, float[] q, int desde, int n) { }
        /** 2.75: lo mismo que «crudo», sabiendo cuántas muestras por segundo son y a cuánto del centro está la frecuencia elegida: para la cascada ancha. */
        default void ancha(float[] i, float[] q, int desde, int n, int muestras, double corrido) { }
        /** 2.76: aquí faltan «n» parejas de las de «ancha». */
        default void hueco(long n) { }
    }
    private Senal senalPropia;
    private final Orbita.Sitio sitio;
    private final Runnable alCambiar;
    private final javax.swing.Timer reloj;
    private volatile ReceptorRtl receptor;
    private volatile long baja;
    private volatile String texto = "", fin = null;

    /** Por qué no se puede ahora; null = se puede. */
    static String pega() {
        return CascadaRtl.FI.equals(CascadaRtl.donde()) ? "El RTL-SDR está puesto en la salida FI de la emisora. Para esto, a su antena: Mi Estación → RTL-SDR." : null;      // 2.72
    }
    /** 2.73: que lo suelte la cascada de la emisora (lo pone ControlEmisora). */
    static Runnable soltar = () -> { };
    private volatile BiConsumer<float[], Integer> mira;
    /** 2.73: quien quiera ver la señal mientras se recibe (la cascada): le llega antes que a nadie y no la cambia. null = nadie. */
    void mirar(BiConsumer<float[], Integer> m) { mira = m; }

    static EscuchaRtl fija(long hz, String modo, Runnable alCambiar) { return empezar(new EscuchaRtl(SSTV, null, null, null, null, hz, modo, null, alCambiar)); }
    /** «datos»: quien recibe la señal tal cual (las fotos del tiempo); null = al sonido. */
    static EscuchaRtl satelite(Satelites.Satelite s, Satelites.Canal c, Orbita.Sitio sitio, Orbita.Pase p, long baja, BiConsumer<float[], Integer> datos, Runnable alCambiar) {
        return empezar(new EscuchaRtl(SATELITE, s, c, sitio, p, baja, c.modoBaja(), datos, alCambiar));
    }
    /** 2.72: la cascada sin emisora y la prueba: la señal va a «s» y, además, se puede oír. */
    static EscuchaRtl propia(String para, long hz, String modo, Senal s, Runnable alCambiar) {
        EscuchaRtl e = new EscuchaRtl(para, null, null, null, null, hz, modo, null, alCambiar);
        e.senalPropia = s;
        return empezar(e);
    }
    /** 2.75: la señal sin tocar, I y Q de 0 a 255, a «muestras» por segundo. */
    static EscuchaRtl bytes(String para, long hz, int muestras, BiConsumer<byte[], Integer> s, Runnable alCambiar) {
        EscuchaRtl e = new EscuchaRtl(para, null, null, null, null, hz, "", (iq, n) -> { }, alCambiar);
        e.sinTocar = s;
        e.muestras = muestras;
        return empezar(e);
    }
    private BiConsumer<byte[], Integer> sinTocar;
    private int muestras;
    /** 2.75: lo que llega es ya de la frecuencia elegida (justo después de cambiar, no). */
    boolean alDia() { ReceptorRtl r = receptor; return r != null && r.alDia(); }
    /** 2.75: recoger más ancho, para verlo en la cascada. */
    void ancha(boolean si) { if (receptor != null) receptor.ancha(si); }
    /** 2.79: viéndolo ancho, que el RTL-SDR se quede quieto y se oiga donde se pinche: ver ReceptorRtl. */
    void quieta(long de, long a) { if (receptor != null) receptor.quieta(de, a); }
    long medio() { return receptor == null ? 0 : receptor.medio(); }
    void mover(long medio, long f) { baja = f; if (receptor != null) receptor.mover(medio, f); }
    /** 2.72: otro modo, sin cortar la señal. */
    void otroModo(String m) {
        AudioRtl antes = audio, n = new AudioRtl(m);
        n.altavoz(antes != null && antes.altavoz());
        audio = n;
        if (antes != null) antes.close();
    }
    private static EscuchaRtl empezar(EscuchaRtl e) {
        parar("");
        soltar.run();
        actual = e;
        ReceptorRtl.Oyente o = new ReceptorRtl.Oyente() {
            private boolean atrasada = false;
            @Override public void muestras(float[] iq, int n) {
                BiConsumer<float[], Integer> m = e.mira;
                if (!e.alDia()) atrasada = true;
                else if (atrasada) { atrasada = false; if (e.audio != null) e.audio.rds.olvidar(); }      // 2.75: lo que haya entendido era de la emisora de antes
                if (m != null) m.accept(iq, n);
                if (e.senalPropia != null) e.senalPropia.iq(iq, n);
                if (e.datos != null) e.datos.accept(iq, n); else e.audio.muestras(iq, n);
            }
            @Override public void crudo(float[] i, float[] q, int desde, int n) {
                if (e.senalPropia == null) return;
                e.senalPropia.crudo(i, q, desde, n);
                ReceptorRtl r = e.receptor;
                if (r != null) e.senalPropia.ancha(i, q, desde, n, r.captura(), r.corrido());
            }
            @Override public void bytes(byte[] b, int n) { e.sinTocar.accept(b, n); }
            @Override public void hueco(long n) {
                AudioRtl a = e.audio;
                ReceptorRtl r = e.receptor;
                if (a != null && r != null) a.rds.hueco(n * ReceptorRtl.FS / r.captura());
                if (e.senalPropia != null) e.senalPropia.hueco(n);
            }
            @Override public void estado(String t, boolean mal) { SwingUtilities.invokeLater(() -> { e.texto = t; if (mal) e.acabar(t); else e.alCambiar.run(); }); }
        };
        e.receptor = e.sinTocar != null ? ReceptorRtl.abrirBytes(e.baja, e.muestras, o) : ReceptorRtl.abrir(e.ahora(), o);
        e.receptor.alMomento = RADIO.equals(e.para) || AVIONES.equals(e.para);
        e.reloj.start();
        System.out.println("[RTL-SDR] " + (e.sat == null ? e.para.toLowerCase(java.util.Locale.ROOT) + ", " : e.sat.nombre() + ", ") + e.baja + " Hz" + (e.modo.isEmpty() ? "" : ", " + e.modo));
        return e;
    }
    static void parar(String motivo) { EscuchaRtl e = actual; actual = null; if (e != null) e.acabar(motivo); }

    private final BiConsumer<float[], Integer> datos;
    private EscuchaRtl(String para, Satelites.Satelite s, Satelites.Canal c, Orbita.Sitio sitio, Orbita.Pase p, long baja, String modo, BiConsumer<float[], Integer> datos, Runnable alCambiar) {
        this.para = para; sat = s; canal = c; this.sitio = sitio; pase = p; this.baja = baja; this.modo = modo; this.datos = datos; this.alCambiar = alCambiar;
        audio = datos == null ? new AudioRtl(modo) : null;
        reloj = new javax.swing.Timer(200, e -> latido());
    }

    boolean activa() { return fin == null; }
    /** Por qué se ha parado («» = lo ha parado él). */
    String fin() { return fin == null ? "" : fin; }
    /** Lo que esté haciendo, si no es lo normal («Conectando con el RTL-SDR…»). */
    String texto() { return texto; }
    /** La frecuencia del satélite, sin lo que se corre; o la fija. */
    long baja() { return baja; }
    void baja(long hz) { baja = hz; latido(); }
    /** La frecuencia en la que está puesto ahora mismo. */
    double ahora() {
        if (sat == null) return baja;
        Orbita.Vista v = sat.orbita().desde(sitio, System.currentTimeMillis());
        return (v == null ? baja : v.seOye(baja)) + canal.corre();
    }
    double senal() { return audio == null ? 0 : audio.senal(); }
    ReceptorRtl receptor() { return receptor; }

    private void latido() {
        if (!activa()) return;
        if (pase != null && System.currentTimeMillis() > pase.pone() + 5_000) { acabar("El satélite ya se ha puesto"); return; }
        if (receptor != null) receptor.frecuencia(ahora());
    }
    private void acabar(String motivo) {
        if (fin != null) return;
        fin = motivo;
        reloj.stop();
        if (receptor != null) receptor.parar();
        if (audio != null) audio.close();
        if (actual == this) actual = null;
        alCambiar.run();
    }
}
