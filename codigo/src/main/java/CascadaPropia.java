import javax.swing.*;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.IntConsumer;
import java.util.function.LongConsumer;

/**
 * 2.75: la cascada del RTL-SDR dentro de una ventana (RADIO, AVIONES): la misma de la ventana principal, con su propio ancho, para buscar a mano.
 * Se pincha en una señal para oírla, se arrastra para mirar a los lados y, con Ctrl y la rueda, se acerca o se aleja, hasta 2 MHz.
 */
final class CascadaPropia {
    final LibroGuardiaUI.PanelCascada panel = new LibroGuardiaUI.PanelCascada(true);
    private final ConcurrentLinkedQueue<float[]> cola = new ConcurrentLinkedQueue<>();
    private final CascadaRtl.Lineas cerca = new CascadaRtl.Lineas(panel::anchoUtil, panel::anchoHz, panel::vistaAhora, this::linea);
    private final CascadaRtl.Anchas lejos = new CascadaRtl.Anchas(panel::anchoUtil, panel::anchoHz, () -> panel.quieta() ? 0 : panel.vistaAhora(), this::linea);
    private final Timer ritmo = new Timer(12, e -> pintar());
    private final int[] anchos;
    private String clave;
    private int fabrica;
    private long ultimaNs = 0;
    private volatile EscuchaRtl suya;

    CascadaPropia(int[] anchos, LongConsumer alPinchar, IntConsumer alRueda) {
        this.anchos = anchos;
        panel.alPinchar = alPinchar;
        panel.alRueda = alRueda;
        panel.alZoom = giro -> {
            int act = (int) Math.round(panel.anchoHz() / 1000), i = 0;
            while (i < anchos.length - 1 && anchos[i] < act) i++;
            ancho(anchos[Math.max(0, Math.min(anchos.length - 1, i - giro))]);
        };
        panel.ayudaPie = "Pincha en una señal para oírla · Arrastra: mirar a los lados · Rueda: mover · Ctrl + rueda: acercar o alejar";
        ritmo.setCoalesce(true);
    }

    /** 2.79: todo lo que recoge el RTL-SDR de una vez. */
    static final int ENTERA = 2 * ReceptorRtl.CAPTURA / 1000;
    private long entreDe = 0, entreA = 0;
    /** 2.79: se abre viéndolo entero, sin moverse al cambiar de frecuencia, y siempre entre estas dos. */
    void entera(long de, long a) {
        entreDe = de;
        entreA = a;
        panel.quieta(true);
        panel.setAncho(ENTERA * 1000.0);
        panel.reiniciar();
        cola.clear();
    }
    private void quietaONo() {
        boolean q = entreA > 0 && panel.anchoHz() == ENTERA * 1000.0;
        panel.quieta(q);
        if (suya != null) suya.quieta(q ? entreDe : 0, q ? entreA : 0);
    }
    /** Con qué ancho se ve, y dónde se guarda. */
    void anchoDe(String clave, int fabrica) {
        this.clave = clave;
        this.fabrica = fabrica;
        panel.setAncho(LibroGuardiaUI.ConfigApp.getInt(clave, fabrica) * 1000.0);
        panel.reiniciar();
        cola.clear();
    }
    private void ancho(int khz) {
        if (khz * 1000.0 == panel.anchoHz()) return;
        panel.setAncho(khz * 1000.0);
        quietaONo();
        if (clave != null) LibroGuardiaUI.ConfigApp.putInt(clave, khz);
        panel.reiniciar();
        cola.clear();
        if (suya != null) suya.ancha(panel.anchoHz() > CascadaRtl.Anchas.DESDE);
    }

    /** Lo que hay que darle a EscuchaRtl para que lo que se recibe se vea aquí. */
    EscuchaRtl.Senal senal() {
        return new EscuchaRtl.Senal() {
            @Override public void iq(float[] iq, int n) { if (panel.anchoHz() <= CascadaRtl.Anchas.DESDE && panel.isShowing()) cerca.muestras(iq, n); }
            @Override public void ancha(float[] i, float[] q, int desde, int n, int muestras, double corrido) {
                if (muestras > ReceptorRtl.CAPTURA && panel.anchoHz() > CascadaRtl.Anchas.DESDE && panel.isShowing()) lejos.muestras(i, q, desde, n, muestras, panel.quieta() && suya != null ? suya.receptor().fueraAhora() : corrido, false);
            }
        };
    }
    /** Lo que se está recibiendo ahora; null = nada. */
    void de(EscuchaRtl e) {
        if (e == suya) return;
        suya = e;
        cola.clear();
        panel.reiniciar();
        quietaONo();
        if (e != null) { e.ancha(panel.anchoHz() > CascadaRtl.Anchas.DESDE); ritmo.start(); } else ritmo.stop();
    }
    void centro(long hz) {
        long medio = panel.quieta() && suya != null ? suya.medio() : 0;
        if (medio > 0) {
            if (Math.abs(medio - centro) > 20_000) cola.clear();
            centro = medio;
            panel.setCentroQuieto(hz, medio);
            return;
        }
        if (Math.abs(hz - centro) > panel.anchoHz() * 0.1) cola.clear();
        centro = hz;
        panel.setCentro(hz);
    }
    private long centro = 0;
    void marcas(List<Object[]> m) { panel.marcas = m; panel.repaint(); }

    private void linea(float[] db) { cola.offer(db); while (cola.size() > 12) cola.poll(); }
    /** El RTL-SDR lo manda a golpes: se pinta a un ritmo fijo. */
    private void pintar() {
        int hay = cola.size();
        if (hay == 0) return;
        double cada = 1e9 / (LibroGuardiaUI.LectorRtlTcp.MUESTREO / (double) LibroGuardiaUI.LectorRtlTcp.SALTO / Math.max(1, LibroGuardiaUI.LectorRtlTcp.mediaCascada));
        if (hay > 4) cada *= 0.6;
        long ahora = System.nanoTime();
        if (ahora - ultimaNs < cada) return;
        ultimaNs = ahora;
        float[] db = cola.poll();
        if (db != null) panel.nuevaLinea(db);
    }
    void cerrar() { ritmo.stop(); suya = null; }
}
