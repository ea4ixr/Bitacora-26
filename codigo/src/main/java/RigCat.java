/**
 * La emisora conectada, vista desde el programa. Hay dos formas de hablar con ella:
 *  - RigOmni: por OmniRig (como siempre).
 *  - RigDirecto: Bitácora 26 habla con la emisora por su puerto COM, sin OmniRig.
 * Las propiedades y los valores son los de OmniRig ("Freq", "Mode", "Tx"... y sus códigos PM_...),
 * así el resto del programa no sabe ni necesita saber por dónde va.
 */
interface RigCat {
    int getInt(String propiedad);
    String getTexto(String propiedad);
    double getDouble(String propiedad);
    void put(String propiedad, int valor);
    /** ¿Se puede escribir este parámetro (PM_PARAM_...) directamente? */
    boolean seEscribe(int parametro);
    /** Orden directa sin esperar respuesta (por ejemplo "NB1;"). */
    void orden(String comando);
    /** Pregunta que contesta con texto terminado en ";" (la respuesta llega a quien escucha). */
    void pregunta(String comando);
    /** Orden en bytes (Icom CI-V). */
    void ordenBytes(byte[] trama);
    void borrarRit();
    void splitMode(int rx, int tx);

    /** OmniRig: cada llamada va tal cual a OmniRig con JACOB. */
    final class RigOmni implements RigCat {
        private final com.jacob.com.Dispatch d;
        RigOmni(com.jacob.com.Dispatch d) { this.d = d; }
        private static com.jacob.com.Variant v(Object o) { return new com.jacob.com.Variant(o); }
        public int getInt(String p) { return com.jacob.com.Dispatch.get(d, p).getInt(); }
        public String getTexto(String p) { return com.jacob.com.Dispatch.get(d, p).getString(); }
        public double getDouble(String p) { return com.jacob.com.Dispatch.get(d, p).changeType(com.jacob.com.Variant.VariantDouble).getDouble(); }
        public void put(String p, int valor) { com.jacob.com.Dispatch.put(d, p, v(valor)); }
        public boolean seEscribe(int parametro) { return com.jacob.com.Dispatch.call(d, "IsParamWriteable", v(parametro)).getBoolean(); }
        public void orden(String c) { com.jacob.com.Dispatch.call(d, "SendCustomCommand", v(c), v(0), v("")); }
        public void pregunta(String c) { com.jacob.com.Dispatch.call(d, "SendCustomCommand", v(c), v(0), v(";")); }
        public void ordenBytes(byte[] trama) {
            com.jacob.com.SafeArray sa = new com.jacob.com.SafeArray(com.jacob.com.Variant.VariantByte, trama.length);
            for (int i = 0; i < trama.length; i++) sa.setByte(i, trama[i]);
            com.jacob.com.Variant var = new com.jacob.com.Variant();
            var.putSafeArray(sa);
            com.jacob.com.Dispatch.call(d, "SendCustomCommand", var, v(0), v(""));
        }
        public void borrarRit() { com.jacob.com.Dispatch.call(d, "ClearRit"); }
        public void splitMode(int rx, int tx) { com.jacob.com.Dispatch.call(d, "SetSplitMode", v(rx), v(tx)); }
    }
}
