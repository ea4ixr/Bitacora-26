package tiempo;

/** 2.69: todo junto: entra la señal del RTL-SDR (I y Q a 288.000 muestras por segundo) y sale la foto. */
public final class Meteor {
    private final Foto foto = new Foto();
    /** 2.73: los datos tal cual llegan (CADU), para otros programas: cada trama buena, de 1024 bytes, con su marca delante. Unos 5 MB en un pase de diez minutos. */
    private final java.io.ByteArrayOutputStream cadu = new java.io.ByteArrayOutputStream(1 << 20);
    private static final byte[] MARCA = {0x1A, (byte) 0xCF, (byte) 0xFC, 0x1D};
    private final Lrpt lrpt = new Lrpt((canal, sitio, cuenta, dia, ms, puntos) -> foto.trozo(canal, sitio, cuenta, ms, puntos), t -> { cadu.writeBytes(MARCA); cadu.writeBytes(t); });
    private final Demodulador demodulador = new Demodulador(lrpt::bits);

    public void muestras(float[] iq, int n) { demodulador.muestras(iq, n); }
    public Foto foto() { return foto; }
    /** Solo tramas enteras. */
    public byte[] cadu() { byte[] b = cadu.toByteArray(); return java.util.Arrays.copyOf(b, b.length & -1024); }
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
