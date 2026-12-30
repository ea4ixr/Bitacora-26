package tiempo;

/** 2.69: todo junto: entra la señal del RTL-SDR (I y Q a 288.000 muestras por segundo) y sale la foto. */
public final class Meteor {
    private final Foto foto = new Foto();
    private final Lrpt lrpt = new Lrpt((canal, sitio, cuenta, dia, ms, puntos) -> foto.trozo(canal, sitio, cuenta, puntos));
    private final Demodulador demodulador = new Demodulador(lrpt::bits);

    public void muestras(float[] iq, int n) { demodulador.muestras(iq, n); }
    public Foto foto() { return foto; }
    /** Hay una señal de estos satélites (aunque todavía no se saque nada). */
    public boolean oye() { return demodulador.siguiendo(); }
    public double senal() { return demodulador.senal(); }
    public double corrida() { return demodulador.corrida(); }
    public int velocidad() { return demodulador.velocidad(); }
    /** Están saliendo datos buenos. */
    public boolean datos() { return demodulador.siguiendo() && lrpt.enganchado(); }
    public int tramasBuenas() { return lrpt.tramasBuenas(); }
    public int tramasMalas() { return lrpt.tramasMalas(); }
}
