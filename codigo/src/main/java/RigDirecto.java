import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/**
 * CAT directo: Bitácora 26 habla con la emisora por su puerto COM, sin OmniRig.
 *
 * Cada modelo tiene su «ficha» (Perfil) con la forma de hablar y los ajustes del puerto. Los datos de cada
 * modelo están comprobados con el código de Hamlib (la biblioteca que usan WSJT-X, fldigi y casi todos los
 * programas de radio), no supuestos. Cinco familias:
 *  - KENWOOD: texto que acaba en ";" (Kenwood, Elecraft y compatibles). Lee "IF;" (37 caracteres).
 *  - YAESU: texto que acaba en ";" con el CAT «nuevo» (FT-891, FT-991, FT-710, FTDX…, FT-450, FT-950…).
 *    Cada modelo pone el SPLIT, el VFO y el RIT a su manera (ST / FT0-1 / FT2-3, VS, RT-XT / CF).
 *  - ICOM: CI-V en bytes: FE FE dirección E0 orden datos FD (Icom y Xiegu).
 *  - YAESU_817: bloques de 5 bytes (FT-817/818, FT-857, FT-897, FT-847): pregunta 03 y contesta 5 bytes.
 *  - YAESU_ESTADO: bloques de 5 bytes de las Yaesu de HF antiguas (FT-840, FT-890, FT-900, FT-600, FT-920,
 *    FT-990, FT-1000D, FT-1000MP, FT-100): pregunta 10 y contesta un bloque de estado.
 *
 * Las probadas con la emisora de verdad: Kenwood TS-870, TS-570 y Yaesu FT-891 (no se cambia nada de cómo
 * hablan). Las demás están EN PRUEBAS.
 */
final class RigDirecto implements RigCat {

    // Valores de OmniRig (para que el resto del programa no note la diferencia)
    static final int PM_VFOAA = 0x80, PM_VFOAB = 0x100, PM_VFOBA = 0x200, PM_VFOBB = 0x400, PM_VFOA = 0x800, PM_VFOB = 0x1000,
            PM_VFOEQUAL = 0x2000, PM_VFOSWAP = 0x4000, PM_SPLITON = 0x8000, PM_SPLITOFF = 0x10000,
            PM_RITON = 0x20000, PM_RITOFF = 0x40000, PM_XITON = 0x80000, PM_XITOFF = 0x100000,
            PM_RX = 0x200000, PM_TX = 0x400000, PM_CW_U = 0x800000, PM_CW_L = 0x1000000, PM_SSB_U = 0x2000000,
            PM_SSB_L = 0x4000000, PM_DIG_U = 0x8000000, PM_DIG_L = 0x10000000, PM_AM = 0x20000000, PM_FM = 0x40000000;
    /** 2.65: la voz digital de Yaesu (C4FM). No es de OmniRig: solo se usa dentro del programa. */
    static final int PM_C4FM = 0x40000001;
    static final int PM_PARAM_RITOFFSET = 0x20;

    enum Familia { KENWOOD, YAESU, ICOM, YAESU_817, YAESU_ESTADO }

    /** Cómo se codifica la frecuencia en el bloque de estado de las Yaesu antiguas. */
    enum CodFrec { BIN3_X10, BIN4_HZ, BIN4_X10_16, BIN4_X125 }

    /** Ficha de un modelo: todo lo que hace falta para hablar con él. */
    static final class Perfil {
        Familia fam;
        int baudios = 9600, bitsParada = 1;
        int rts = 0;               // 1 = control de flujo RTS/CTS, 0 = RTS encendida, 2 = RTS apagada
        boolean dtr = false;
        int retardoByte = 0;       // ms entre byte y byte (algunas Yaesu antiguas lo necesitan)
        // Kenwood
        String ordenVfo = "FR";    // "FR" o "FN" (TS-50, TS-140, TS-680, TS-940)
        String ordenSplit = "FT";  // "FT" (FR/FT) o "SP" (TS-50, TS-940) o "" (no tiene)
        boolean txPorTq = false;   // Elecraft K3/K4/KX3: si transmite se pregunta con "TQ;"
        boolean ai0 = true;        // mandar "AI0;" al abrir
        // Yaesu de texto
        String splitYaesu = "ST";  // "ST" (ST0/ST1), "FT23" (FT2/FT3) o "FT01" (FT0/FT1)
        boolean tieneVs = true;    // elegir VFO con VS0/VS1 (la FT-891 y la FT-991 no tienen)
        String clarYaesu = "RT";   // "RT" (RT/XT), "RT_SIN_XT" (FT-450), "CF710" (FT-710)
        int cifrasYaesu = 9;       // la primera vez; luego se saca de la longitud de la respuesta IF
        boolean sondeoSplit = true;
        boolean dosReceptores = false;   // 2.48: FTX-1: MAIN (VFO A) y SUB (VFO B) pueden escuchar a la vez; sus órdenes dicen para cuál son
        // Icom
        int civ = 0x94;
        boolean frec4 = false;     // frecuencia de 4 bytes (IC-735, IC-820H, IC-821H)
        boolean leeTxIcom = true;  // contesta a 1C 00 (si transmite)
        boolean pttIcom = true;    // se puede transmitir con 1C 00 01
        boolean splitIcom = true;  // tiene 0F (split)
        boolean ritIcom = false;   // tiene 21 01 / 21 02 (RIT / XIT)
        boolean mandosIcom = false; // se le pueden mandar los mandos 14 xx / 16 xx de la pestaña EMISORA
        // Yaesu 817/857/897/847
        int txLectura = 0;         // 0 no se lee, 1 = distinto de FF (FT-817), 2 = bit 7 a 0 (FT-857/897/847)
        boolean ft847 = false, vfoToggle = true, esperaAbrir = false;
        boolean dentro = false;    // 2.57: se puede leer lo que guarda en su memoria (FT-857 y 897)
        // Yaesu de estado (FT-840…)
        byte[] ordenEstado = {0, 0, 0, 0x02, 0x10};
        int largoEstado = 19, posFrec = 2, posModo = 7, mascaraModo = 0x07;
        CodFrec codFrec = CodFrec.BIN3_X10;
        int[] leerModo = {};       // pares código → modo PM
        int[] ponerModo = {};      // pares modo PM → código (en el 4.º byte, orden 0C)
        boolean pacing = false, pttEstado = true, vfoEstado = true, splitEstado = true;
    }

    /** Icom y Xiegu: modelo, dirección CI-V de fábrica, frecuencia de 4 bytes, lee si transmite, PTT, split, RIT/XIT, mandos. */
    private static final Object[][] ICOM = {
            // modelo, dirección, 4 bytes, lee TX, PTT, split, RIT/XIT, mandos
            {"IC-7300MK2", 0xB6, false, true, true, true, true, true},
            {"IC-7300", 0x94, false, true, true, true, true, true},
            {"IC-705", 0xA4, false, true, true, true, true, true},
            {"IC-9700", 0xA2, false, true, true, true, true, true},
            {"IC-905", 0xAC, false, true, true, true, true, true},
            {"IC-7610", 0x98, false, true, true, true, true, true},
            {"IC-7851", 0x8E, false, true, true, true, true, true},
            {"IC-7850", 0x8E, false, true, true, true, true, true},      // 2.49: es como la 7851
            {"IC-7760", 0xB2, false, true, true, true, true, true},
            {"IC-7100", 0x88, false, true, true, true, false, true},
            {"IC-7000", 0x70, false, true, true, true, false, true},
            {"IC-7200", 0x76, false, true, true, true, false, true},
            {"IC-7410", 0x80, false, true, true, true, false, true},
            {"IC-7600", 0x7A, false, true, true, true, true, true},
            {"IC-7700", 0x74, false, true, true, true, true, true},
            {"IC-7800", 0x6A, false, true, true, true, true, true},
            {"IC-9100", 0x7C, false, true, true, true, false, true},
            {"IC-746PRO", 0x66, false, true, true, true, false, false},
            {"IC-7400", 0x66, false, true, true, true, false, false},      // 2.49: es la 746PRO con otro nombre
            {"IC-746", 0x56, false, true, true, true, false, false},
            {"IC-756PROIII", 0x6E, false, false, true, true, false, false},
            {"IC-756PROII", 0x64, false, false, true, true, false, false},
            {"IC-756PRO", 0x5C, false, false, true, true, false, false},
            {"IC-756", 0x50, false, false, false, true, false, false},
            {"IC-718", 0x5E, false, false, false, true, false, false},
            {"IC-703", 0x68, false, true, true, true, false, false},
            {"IC-706MKIIG", 0x58, false, false, false, true, false, false},
            {"IC-706MKII", 0x4E, false, false, false, true, false, false},
            {"IC-706", 0x48, false, false, false, true, false, false},
            {"IC-910", 0x60, false, true, true, true, false, false},
            {"IC-735", 0x04, true, false, false, false, false, false},
            {"IC-820H", 0x42, true, false, false, false, false, false},
            {"IC-821H", 0x4C, true, false, false, false, false, false},
            {"G90", 0x88, false, true, true, true, false, false},
            {"X6100", 0xA4, false, true, true, true, false, false},
            {"X6200", 0xA4, false, true, true, true, false, false},
            {"X5105", 0x70, false, true, true, false, false, false},
            {"X108G", 0x70, false, true, true, true, false, false},
            // 2.49: Icom más antiguas (Hamlib): frecuencia y modo; no dejan transmitir por el cable. Van detrás: «IC-7610» lleva dentro «IC-761», y «IC-9700», «IC-970»
            {"IC-775", 0x46, false, false, false, false, false, false},
            {"IC-736", 0x40, false, false, false, true, false, false},
            {"IC-737", 0x3C, false, false, false, true, false, false},
            {"IC-738", 0x44, false, false, false, true, false, false},
            {"IC-765", 0x2C, false, false, false, true, false, false},
            {"IC-781", 0x26, false, false, false, true, false, false},
            {"IC-761", 0x1E, false, false, false, false, false, false},
            {"IC-751", 0x1C, false, false, false, false, false, false},
            {"IC-725", 0x28, false, false, false, true, false, false},
            {"IC-726", 0x30, false, false, false, true, false, false},
            {"IC-728", 0x38, false, false, false, true, false, false},
            {"IC-729", 0x3A, false, false, false, true, false, false},
            {"IC-707", 0x3E, false, false, false, true, false, false},
            {"IC-970", 0x2E, false, false, false, false, false, false},
            {"IC-1275", 0x18, false, false, false, false, false, false},
            {"IC-275", 0x10, false, false, false, false, false, false},
            {"IC-475", 0x14, false, false, false, false, false, false},
            {"IC-575", 0x16, false, false, false, false, false, false},
            {"IC-271", 0x20, false, false, false, false, false, false},
            {"IC-471", 0x22, false, false, false, false, false, false},
    };

    /** La ficha del modelo, o null si todavía no se puede conectar sin OmniRig. */
    static Perfil perfil(String m) {
        if (m == null) return null;
        Perfil p = new Perfil();
        // ---------------- KENWOOD y compatibles (IF de 37 caracteres, FA/FB de 11 cifras)
        if (m.startsWith("Kenwood") || m.startsWith("Elecraft") || m.startsWith("Lab599") || m.startsWith("QRP Labs")) {
            p.fam = Familia.KENWOOD;
            if (m.contains("TS-870") || m.contains("TS-570")) { p.rts = 1; return p; }           // probadas: como siempre
            if (m.contains("TS-590")) { p.baudios = 115200; return p; }
            if (m.contains("TS-2000") || m.contains("TS-480")) return p;
            if (m.contains("TS-890")) { p.baudios = 115200; return p; }
            if (m.contains("TS-850") || m.contains("TS-450") || m.contains("TS-690")) { p.baudios = 4800; p.bitsParada = 2; p.rts = 1; return p; }
            if (m.contains("TS-950")) { p.baudios = 4800; p.bitsParada = 2; return p; }
            if (m.contains("TS-50")) { p.baudios = 4800; p.bitsParada = 2; p.ordenVfo = "FN"; p.ordenSplit = "SP"; return p; }
            if (m.contains("TS-940")) { p.baudios = 4800; p.bitsParada = 2; p.rts = 1; p.ordenVfo = "FN"; p.ordenSplit = "SP"; return p; }
            if (m.contains("TS-440")) { p.baudios = 4800; p.bitsParada = 2; p.ordenVfo = "FN"; p.ordenSplit = "SP"; return p; }   // 2.49
            if (m.contains("TS-790")) { p.baudios = 4800; p.bitsParada = 2; p.rts = 1; p.ordenVfo = "FN"; p.ordenSplit = "SP"; return p; }
            if (m.contains("TS-140")) { p.baudios = 4800; p.bitsParada = 2; p.ordenVfo = "FN"; p.ordenSplit = ""; return p; }
            if (m.contains("TS-680")) { p.baudios = 4800; p.bitsParada = 2; p.rts = 1; p.ordenVfo = "FN"; p.ordenSplit = ""; return p; }
            if (m.contains("K2")) { p.baudios = 4800; p.bitsParada = 2; p.rts = 2; return p; }
            if (m.startsWith("Elecraft")) { p.baudios = 38400; p.rts = 2; p.txPorTq = !m.contains("KX2"); return p; }
            if (m.startsWith("Lab599")) { p.ai0 = false; return p; }   // TX-500: no es un ID conocido, no se le manda AI0
            if (m.startsWith("QRP Labs")) { p.baudios = 38400; return p; }
            return null;
        }
        // ---------------- YAESU de 5 bytes «todo modo» (03 → 5 bytes)
        if (m.startsWith("Yaesu") && (m.contains("817") || m.contains("857") || m.contains("897") || m.contains("847"))) {
            p.fam = Familia.YAESU_817;
            p.baudios = 4800; p.bitsParada = 2; p.rts = 2;
            if (m.contains("817")) { p.retardoByte = 1; p.txLectura = 1; p.esperaAbrir = true; }
            else if (m.contains("857")) p.txLectura = 2;
            else if (m.contains("897")) { p.retardoByte = 5; p.txLectura = 2; }
            else { p.ft847 = true; p.baudios = 57600; p.retardoByte = 50; p.txLectura = 2; p.vfoToggle = false; }
            p.dentro = Memoria857.vale(m);
            return p;
        }
        // ---------------- YAESU de HF antiguas con bloque de estado (orden 10)
        if (m.startsWith("Yaesu") && esYaesuEstado(m)) {
            p.fam = Familia.YAESU_ESTADO;
            p.baudios = 4800; p.bitsParada = 2; p.rts = 2;
            int[] leer0a4 = {0, PM_SSB_L, 1, PM_SSB_U, 2, PM_CW_U, 3, PM_AM, 4, PM_FM};
            int[] poner840 = {PM_SSB_L, 0x00, PM_SSB_U, 0x01, PM_CW_U, 0x02, PM_CW_L, 0x02, PM_AM, 0x04, PM_FM, 0x06, PM_DIG_U, 0x01, PM_DIG_L, 0x00};
            if (m.contains("FT-840") || m.contains("FT-890") || m.contains("FT-900")) {
                p.leerModo = leer0a4; p.ponerModo = poner840; p.pacing = true;
                p.retardoByte = m.contains("FT-900") ? 5 : 50;
                return p;
            }
            if (m.contains("FT-600")) {
                p.retardoByte = 5;
                p.leerModo = new int[]{0, PM_SSB_L, 1, PM_SSB_U, 2, PM_CW_U, 3, PM_CW_U, 4, PM_AM, 5, PM_DIG_U};
                p.mascaraModo = 0xFF;
                p.ponerModo = new int[]{PM_SSB_L, 0x00, PM_SSB_U, 0x01, PM_CW_U, 0x02, PM_CW_L, 0x02, PM_AM, 0x04, PM_DIG_U, 0x09, PM_DIG_L, 0x08};
                p.vfoEstado = false; p.splitEstado = false;
                return p;
            }
            if (m.contains("FT-920")) {
                p.largoEstado = 28; p.posFrec = 1; p.codFrec = CodFrec.BIN4_HZ; p.mascaraModo = 0xC7; p.pacing = true;
                p.leerModo = new int[]{0x00, PM_SSB_L, 0x01, PM_CW_L, 0x02, PM_AM, 0x03, PM_FM, 0x04, PM_DIG_L, 0x05, PM_DIG_U, 0x06, PM_DIG_U, 0x40, PM_SSB_U, 0x41, PM_CW_U};
                p.ponerModo = new int[]{PM_SSB_L, 0x00, PM_SSB_U, 0x01, PM_CW_U, 0x02, PM_CW_L, 0x03, PM_AM, 0x04, PM_FM, 0x06, PM_DIG_L, 0x08, PM_DIG_U, 0x0A};
                return p;
            }
            int[] leer990 = {0, PM_SSB_L, 1, PM_SSB_U, 2, PM_CW_U, 3, PM_AM, 4, PM_FM, 5, PM_DIG_L, 6, PM_DIG_U};
            int[] poner990 = {PM_SSB_L, 0x00, PM_SSB_U, 0x01, PM_CW_U, 0x02, PM_CW_L, 0x02, PM_AM, 0x04, PM_FM, 0x06, PM_DIG_U, 0x01, PM_DIG_L, 0x00};
            if (m.contains("FT-990")) {
                p.largoEstado = 32; p.posFrec = 1; p.mascaraModo = 0xFF; p.retardoByte = 50; p.pacing = true;
                p.leerModo = leer990; p.ponerModo = poner990;
                return p;
            }
            if (m.contains("FT-1000MP")) {
                p.largoEstado = 16; p.posFrec = 1; p.codFrec = CodFrec.BIN4_X10_16; p.retardoByte = 5; p.pacing = true;
                p.leerModo = leer990; p.ponerModo = poner990;
                p.vfoEstado = false;   // Hamlib no lo usa: cambia las frecuencias de la respuesta
                return p;
            }
            if (m.contains("FT-1000D")) {
                p.largoEstado = 16; p.posFrec = 1; p.mascaraModo = 0xFF;
                p.leerModo = leer990; p.ponerModo = poner990;
                return p;
            }
            if (m.contains("FT-100")) {
                p.ordenEstado = new byte[]{0, 0, 0, 0, 0x10};
                p.largoEstado = 32; p.posFrec = 1; p.codFrec = CodFrec.BIN4_X125; p.posModo = 5; p.mascaraModo = 0x0F;
                p.leerModo = new int[]{0, PM_SSB_L, 1, PM_SSB_U, 2, PM_CW_U, 3, PM_CW_L, 4, PM_AM, 5, PM_DIG_U, 6, PM_FM, 7, PM_FM};
                p.ponerModo = new int[]{PM_SSB_L, 0x00, PM_SSB_U, 0x01, PM_CW_U, 0x02, PM_CW_L, 0x03, PM_AM, 0x04, PM_DIG_U, 0x05, PM_DIG_L, 0x05, PM_FM, 0x06};
                return p;
            }
            return null;
        }
        // ---------------- YAESU de texto (CAT «nuevo»)
        if (m.startsWith("Yaesu") && esYaesuTexto(m)) {
            p.fam = Familia.YAESU;
            p.dtr = true;
            if (m.contains("FT-891")) { p.baudios = 4800; p.tieneVs = false; p.sondeoSplit = false; return p; }   // probada: como siempre
            p.bitsParada = 2;
            p.baudios = 38400;
            if (m.contains("991")) { p.baudios = 4800; p.splitYaesu = "FT23"; p.tieneVs = false; return p; }
            if (m.contains("FT-710")) { p.bitsParada = 1; p.clarYaesu = "CF710"; return p; }
            // FTX-1 (según Hamlib, ftx1.c y newcat.c): 8N1, clarificador con CF (como la FT-710), split con FT0/FT1,
            // VFO con VS. Su respuesta a IF tiene 30 caracteres (memoria de 5 cifras). Necesita el firmware 1.08 o posterior.
            // 2.26: el informe 8e0a767c (FTX-1 de EA7KWF) enseña que FT0/FT1 cambia también el VFO en uso (contesta VS1 y FT1 a la vez):
            // no es un split. El SPLIT de verdad de la FTX-1 es ST0/ST1 (RX en MAIN, TX en SUB).
            if (m.contains("FTX-1")) { p.bitsParada = 1; p.clarYaesu = "CF710"; p.splitYaesu = "ST"; p.dosReceptores = true; return p; }
            if (m.contains("FTDX10") || m.contains("FTDX101")) return p;   // ST0/ST1
            if (m.contains("FT-450")) { p.splitYaesu = "FT01"; p.clarYaesu = "RT_SIN_XT"; p.cifrasYaesu = 8; return p; }
            if (m.contains("DX9000")) { p.splitYaesu = "FT01"; return p; }
            p.splitYaesu = "FT23";   // FT-950, FT-2000, FT-DX1200, FT-DX3000, FT-DX5000
            return p;
        }
        // ---------------- ICOM y XIEGU (CI-V)
        if (m.startsWith("Icom") || m.startsWith("Xiegu")) {
            p.fam = Familia.ICOM;
            p.rts = 2;
            p.baudios = 19200;
            for (Object[] f : ICOM) {
                if (!m.contains((String) f[0])) continue;
                p.civ = (Integer) f[1]; p.frec4 = (Boolean) f[2]; p.leeTxIcom = (Boolean) f[3]; p.pttIcom = (Boolean) f[4];
                p.splitIcom = (Boolean) f[5]; p.ritIcom = (Boolean) f[6]; p.mandosIcom = (Boolean) f[7];
                if (m.contains("7300") || m.contains("7610") || m.contains("905") || m.contains("9700")) p.baudios = 115200;
                if (m.contains("IC-705") || m.contains("IC-7760") || m.contains("IC-785")) p.baudios = 115200;   // 2.27: su espectro necesita 115200
                if (p.frec4 || m.contains("IC-735")) p.baudios = 9600;
                if (m.matches(".*IC-(73[678]|775|970)")) p.baudios = 9600;   // 2.49
                if (m.matches(".*IC-(72\\d|751|707|76[15]|781|1?[245]7[15])")) p.baudios = 1200;   // así salen de fábrica
                return p;
            }
            return null;
        }
        return null;
    }

    static Familia familia(String modelo) { Perfil p = perfil(modelo); return p == null ? null : p.fam; }

    /** Yaesu con el CAT de texto (el de la FT-891). */
    static boolean esYaesuTexto(String m) {
        return m != null && (m.contains("891") || m.contains("991") || m.contains("FT-710") || m.contains("FTX-1") || m.contains("FTDX10") || m.contains("FTDX101")
                || m.contains("DX3000") || m.contains("DX1200") || m.contains("FT-450") || m.contains("FT-950") || m.contains("FT-2000")
                || m.contains("DX5000") || m.contains("DX9000"));
    }

    /** Yaesu antiguas de HF con bloque de estado (orden 10). */
    static boolean esYaesuEstado(String m) {
        return m != null && (m.contains("FT-840") || m.contains("FT-890") || m.contains("FT-900") || m.contains("FT-600") || m.contains("FT-920")
                || m.contains("FT-990") || m.contains("FT-1000") || m.matches(".*FT-100( .*|$)"));
    }

    /** Yaesu de 5 bytes (las «todo modo» y las de HF antiguas): sin mandos de volumen, filtros… por el cable. */
    static boolean esYaesuViejo(String m) {
        Familia f = familia(m);
        return f == Familia.YAESU_817 || f == Familia.YAESU_ESTADO;
    }

    /** 2.49: las Yaesu todo modo con pestaña propia (YaesuTodoModo): FT-817, 818, 857 y 897. La FT-847 habla distinto. */
    static boolean todoModo(String m) { Perfil p = perfil(m); return p != null && p.fam == Familia.YAESU_817 && !p.ft847; }

    /** Dirección CI-V de fábrica (Icom y Xiegu). */
    static int direccionCiv(String m) { Perfil p = perfil(m); return p != null && p.fam == Familia.ICOM ? p.civ : 0x94; }

    /** ¿La pestaña EMISORA puede mandar a esta Icom los mandos 14 xx / 16 xx? */
    static boolean icomConMandos(String m) { Perfil p = perfil(m); return p != null && p.fam == Familia.ICOM && p.mandosIcom; }

    /**
     * 2.27: ¿Manda esta emisora su propia pantalla de espectro por el cable (CI-V 27 00)?
     * Según los manuales de Icom: IC-7300, IC-7300MK2, IC-705, IC-9700, IC-7610, IC-905, IC-7760 e IC-7851.
     * Y la Kenwood TS-890S (su bandscope por COM/USB con DD0 5 → DD4).
     * Xiegu: la X6100 solo manda su espectro por la red (su wfserver, protocolo de red de Icom), no por USB; la X6200 no tiene la orden 27.
     */
    static boolean tieneEspectro(String m) {
        if (m != null && m.contains("TS-890") && familia(m) == Familia.KENWOOD) return true;   // 2.27: DD0 5 / DD4, a 115200
        if (m == null || familia(m) != Familia.ICOM) return false;
        for (String x : new String[]{"IC-7300", "IC-705", "IC-9700", "IC-7610", "IC-905", "IC-7760", "IC-785"}) if (m.contains(x)) return true;
        return false;
    }

    /** Modelos que ya se pueden conectar sin OmniRig. */
    static boolean admite(String modelo) { return perfil(modelo) != null; }

    /** Las que ya se han probado con la emisora de verdad y funcionan (las demás están en pruebas). */
    static boolean probada(String modelo) {
        return modelo != null && (modelo.contains("TS-870") || modelo.contains("TS-570") || modelo.contains("FT-891")
                || modelo.contains("FT-857")      // 2.58: probada por Javier el 27-dic-2026
                || modelo.trim().endsWith("FTDX10"));   // 2.03: la FTDX10 probada por un usuario (no la FTDX101)
    }

    static int baudiosDeFabrica(String modelo) { Perfil p = perfil(modelo); return p == null ? 9600 : p.baudios; }
    static int modoRts(String modelo) { Perfil p = perfil(modelo); return p == null ? 0 : p.rts; }
    static boolean usaDtr(String modelo) { Perfil p = perfil(modelo); return p != null && p.dtr; }
    static int bitsParada(String modelo) { Perfil p = perfil(modelo); return p == null ? 1 : p.bitsParada; }
    static final int[] VELOCIDADES = {1200, 4800, 9600, 19200, 38400, 57600, 115200};

    private final PuertoSerie puerto;
    private final Perfil pf;
    private final Familia fam;
    private final boolean yaesu;      // Yaesu de texto
    private final boolean binario;    // Icom o Yaesu de 5 bytes
    private volatile int cifras;      // cifras de la frecuencia (Yaesu de texto)
    private final String tipo;
    private final StringBuilder recibido = new StringBuilder();
    private final java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
    private final Object cerrojoViejo = new Object();   // Yaesu de 5 bytes: una pregunta y su respuesta cada vez
    private volatile Consumer<String> oyente = r -> { };
    private volatile boolean parar = false;

    // Lo último que ha dicho la emisora
    private volatile long freq = 0, freqB = 0, freqA = 0;
    /** 2.25: la frecuencia de TX con split (la del otro VFO); se guarda mientras transmite, que algunas cambian lo que contestan. */
    private volatile long txSplitHz = 0;
    private volatile int modo = 0, ritOffset = 0;
    /** 2.51: Yaesu en RTTY, y no en datos: los dos se leen como PM_DIG. */
    volatile boolean enRtty = false;
    private volatile boolean tx = false, vfoB = false, split = false, rit = false, xit = false, txEnB = false;
    private volatile long ultimaRespuestaMs = 0;
    private volatile long ultimaEscrituraMs = 0;

    /** La conexión directa que está en marcha (o null). La usa también el hilo de los mandos. */
    static volatile RigDirecto actual;

    private RigDirecto(PuertoSerie puerto, String modelo, Perfil pf) {
        this.puerto = puerto;
        this.pf = pf;
        this.fam = pf.fam;
        this.yaesu = fam == Familia.YAESU;
        this.binario = fam == Familia.ICOM || fam == Familia.YAESU_817 || fam == Familia.YAESU_ESTADO;
        this.cifras = pf.cifrasYaesu;
        // El tipo se usa en otras partes («TS…» para el RIT a pasos, «FT991»… para DATA-U): el de siempre en las probadas
        if (modelo.contains("FT-891")) this.tipo = "FT-891";
        else if (modelo.contains("TS-570")) this.tipo = "TS-570";
        else if (modelo.contains("TS-870")) this.tipo = "TS-870";
        else this.tipo = ControlEmisora.modeloCorto(modelo).replaceFirst(" \\(.*$", "");
        puerto.alRecibir(this::recibir);
    }

    /** Abre el puerto y empieza a leer la emisora. */
    static RigDirecto abrir(String modelo, String com, int baudios) throws Exception { return abrir(modelo, com, baudios, 0, null); }
    /** 2.49: civ = la dirección de esa Icom si no es la de fábrica (0 = la de fábrica); alHallarCiv: se le dice cuál es, si contesta en otra. */
    static RigDirecto abrir(String modelo, String com, int baudios, int civ, java.util.function.IntConsumer alHallarCiv) throws Exception {
        Perfil pf = perfil(modelo);
        if (pf == null) throw new Exception("la " + modelo + " todavía no se puede conectar sin OmniRig");
        int fabrica = pf.civ;
        if (civ > 0) pf.civ = civ;
        PuertoSerie ps = PuertoSerie.nuevo.call();
        try {
            ps.abrir(com, baudios, pf.bitsParada, pf.rts, pf.dtr);
        } catch (Exception e) {
            ps.close();
            throw e;
        }
        RigDirecto r = new RigDirecto(ps, modelo, pf);
        r.velocidad = baudios;
        r.civFabrica = fabrica;
        r.alHallarCiv = alHallarCiv;
        ControlEmisora.registroCat("CAT directo: " + modelo + " · familia " + pf.fam + " · " + com + " " + baudios + " baudios, "
                + pf.bitsParada + " bit(s) de parada, RTS " + (pf.rts == 1 ? "RTS/CTS" : pf.rts == 2 ? "apagada" : "encendida")
                + ", DTR " + (pf.dtr ? "encendida" : "apagada") + (pf.fam == Familia.ICOM ? String.format(", CI-V %02Xh", pf.civ) : ""));
        switch (pf.fam) {
            case KENWOOD -> {
                r.escribir(";");                   // tira lo que la emisora tenga a medias
                if (AVISOS && avisaKenwood(modelo) && baudios >= 19200) {   // 2.62: que diga ella cada mando y cada tecla que se toca
                    r.avisando = true;
                    r.escribir("AI2;");
                } else if (pf.ai0) r.escribir("AI0;");   // que no mande avisos por su cuenta (solo contesta)
            }
            case YAESU -> {
                r.escribir(";");
                if (!modelo.contains("FT-891")) r.escribir("AI0;");   // la FT-891 (probada) sigue como siempre
                if (AVISOS && avisaSola(modelo) && baudios >= 19200) {   // 2.47: que diga ella cada cambio, sin esperar a que se le pregunte
                    r.avisando = true;
                    r.escribir("AI1;");
                }
            }
            case YAESU_817 -> {
                if (pf.ft847) r.escribirBytes(new byte[]{0, 0, 0, 0, 0x00});   // FT-847: CAT ON (sin esto no contesta)
                if (pf.esperaAbrir) Thread.sleep(1500);                        // FT-817: necesita un momento al empezar
            }
            case YAESU_ESTADO -> { if (pf.pacing) r.escribirBytes(new byte[]{0, 0, 0, 0, 0x0E}); }   // ritmo de respuesta: sin pausas
            default -> { }
        }
        Thread sondeo = new Thread(r::sondear, "CatDirecto-" + com);
        sondeo.setDaemon(true);
        sondeo.start();
        return r;
    }

    /** 2.27: ¿Tiene esta emisora conexión por red (el «idioma de red» de Icom)? */
    static boolean admiteRed(String m) {
        if (m == null || familia(m) != Familia.ICOM) return false;
        for (String x : new String[]{"IC-705", "IC-9700", "IC-7610", "IC-905", "IC-7760", "IC-785", "IC-7300MK2", "X6100"}) if (m.contains(x)) return true;
        return false;
    }

    /** 2.27: abre la emisora POR RED (WiFi o cable de red) y empieza a leerla, igual que por el puerto COM. */
    static RigDirecto abrirRed(String modelo, String ip, int puerto, String usuario, String clave, Consumer<String> avance) throws Exception { return abrirRed(modelo, ip, puerto, usuario, clave, avance, 0, null); }
    static RigDirecto abrirRed(String modelo, String ip, int puerto, String usuario, String clave, Consumer<String> avance, int civ, java.util.function.IntConsumer alHallarCiv) throws Exception {
        Perfil pf = perfil(modelo);
        if (pf == null || pf.fam != Familia.ICOM) throw new Exception("la " + modelo + " no se puede conectar por red");
        int fabrica = pf.civ;
        if (civ > 0) pf.civ = civ;
        IcomRed red = IcomRed.conectar(ip, puerto, usuario, clave, avance);
        RigDirecto r = new RigDirecto(red, modelo, pf);
        r.civFabrica = fabrica;
        r.alHallarCiv = alHallarCiv;
        ControlEmisora.registroCat("CAT por red: " + modelo + " · " + ip + ":" + (puerto <= 0 ? IcomRed.PUERTO_DE_FABRICA : puerto)
                + String.format(" · CI-V %02Xh", pf.civ));
        Thread sondeo = new Thread(r::sondear, "CatRed-" + ip);
        sondeo.setDaemon(true);
        sondeo.start();
        return r;
    }

    /** 2.27: prueba la conexión por red: se conecta, lee la frecuencia y se desconecta. Devuelve la frecuencia en Hz. */
    static long probarRed(String modelo, String ip, int puerto, String usuario, String clave, Consumer<String> avance) throws Exception {
        RigDirecto r = abrirRed(modelo, ip, puerto, usuario, clave, avance);
        try {
            if (avance != null) avance.accept("Conectado: leyendo la frecuencia…");
            for (int i = 0; i < 40; i++) {
                if (r.freq > 0) return r.freq;
                Thread.sleep(100);
            }
            throw new Exception("conecta, pero la emisora no contesta a las órdenes CI-V (mira su dirección CI-V y que el CI-V por red esté activado)");
        } finally {
            r.cerrar();
        }
    }

    /**
     * Busca la velocidad: pregunta la frecuencia con cada una hasta que la emisora contesta.
     * Devuelve {baudios, frecuencia en Hz} o lanza una excepción con lo que ha pasado.
     */
    static long[] buscarVelocidad(String modelo, String com, Consumer<String> avance) throws Exception {
        return buscarVelocidad(modelo, com, 0, avance);
    }

    /** 2.49: Icom: a cada velocidad, primero en su dirección y luego «¿quién eres?» a cualquiera; si no, una a una las direcciones conocidas. Devuelve {baudios, Hz, dirección}. */
    private static long[] buscarIcom(PuertoSerie ps, Perfil pf, String com, java.util.List<Integer> orden, Consumer<String> avance) throws Exception {
        java.io.ByteArrayOutputStream llega = new java.io.ByteArrayOutputStream();
        ps.alRecibir(b -> { synchronized (llega) { llega.write(b, 0, b.length); } });
        for (int vez = 0; vez < (pf.leeTxIcom ? 1 : 2); vez++) for (int baud : orden) {      // la segunda vuelta, solo con las antiguas, que no saben decir quiénes son
            if (vez == 1 && baud > 19200) continue;      // van como mucho a 19200
            int lento = baud < 4800 ? 260 : baud < 9600 ? 80 : 0;
            if (avance != null) avance.accept("Probando " + com + " a " + baud + " baudios" + (vez == 1 ? ", buscando su dirección" : "") + "…");
            ps.abrir(com, baud, pf.bitsParada, pf.rts, pf.dtr);
            Thread.sleep(100);
            java.util.List<Integer> otras = new java.util.ArrayList<>();
            if (vez == 0) {
                long f = preguntarFrecuenciaCiv(ps, llega, pf.civ, 420 + lento);
                if (f > 0) return new long[]{baud, f, pf.civ};
                synchronized (llega) { llega.reset(); }
                ps.escribir(tramaCiv(0x00, 0x19, 0x00));
                Thread.sleep(200 + lento);
                otras.addAll(contestan(llega));
            } else {
                for (int d : direccionesCiv(true)) {
                    synchronized (llega) { llega.reset(); }
                    ps.escribir(tramaCiv(d, 0x03));
                    Thread.sleep(45 + lento);
                    otras.addAll(contestan(llega));
                    if (!otras.isEmpty()) break;
                }
            }
            for (int d : otras) {
                long f = preguntarFrecuenciaCiv(ps, llega, d, 420 + lento);
                if (f > 0) { ControlEmisora.registroCat(String.format("Buscar velocidad: %s a %d contesta en %02Xh", com, baud, d)); return new long[]{baud, f, d}; }
            }
            byte[] s;
            synchronized (llega) { s = llega.toByteArray(); }
            ControlEmisora.registroCat("Buscar velocidad: " + com + " a " + baud + " → " + (s.length == 0 ? "nada" : "«" + verBytes(s, Familia.ICOM) + "»"));
        }
        throw new Exception("La emisora no contesta al puerto " + com + " a ninguna velocidad, asegúrese de que la emisora está encendida, está conectada al PC y ha elegido el puerto COM correcto.");
    }
    private static long preguntarFrecuenciaCiv(PuertoSerie ps, java.io.ByteArrayOutputStream llega, int dir, long ms) throws Exception {
        synchronized (llega) { llega.reset(); }
        ps.escribir(tramaCiv(dir, 0x03));
        for (long fin = System.currentTimeMillis() + ms; System.currentTimeMillis() < fin; ) {
            Thread.sleep(25);
            byte[] s;
            synchronized (llega) { s = llega.toByteArray(); }
            long f = frecuenciaCivDe(s, dir);
            if (f > 0) return f;
        }
        return 0;
    }
    /** Quiénes han contestado al ordenador (sus direcciones). */
    private static java.util.List<Integer> contestan(java.io.ByteArrayOutputStream llega) {
        java.util.List<Integer> l = new java.util.ArrayList<>();
        byte[] s;
        synchronized (llega) { s = llega.toByteArray(); }
        for (byte[] t : tramasCiv(s, null)) if ((t[2] & 0xFF) == 0xE0 && (t[3] & 0xFF) != 0xE0 && !l.contains(t[3] & 0xFF)) l.add(t[3] & 0xFF);
        return l;
    }

    /** Igual, probando primero «preferida» (la que está elegida en la ventana). */
    static long[] buscarVelocidad(String modelo, String com, int preferida, Consumer<String> avance) throws Exception {
        return buscarVelocidad(modelo, com, preferida, 0, 99, avance);
    }

    /**
     * 2.54: la emisora ha hecho aparecer dos puertos y no se sabe cuál es el del CAT (Windows no dice sus nombres). Primero, las velocidades más corrientes
     * en uno y en otro; luego, las demás. En usado[0] deja el que contesta.
     */
    static long[] buscarEnLosDos(String modelo, String uno, String otro, int preferida, String[] usado, Consumer<String> avance) throws Exception {
        final int CORRIENTES = preferida <= 0 || preferida == 38400 || preferida == 4800 ? 2 : 3;      // la elegida, 38400 y 4800, que son las de las Yaesu
        Exception noAbre = null;
        for (int vuelta = 0; vuelta < 2; vuelta++) for (String c : new String[]{uno, otro}) try {
            usado[0] = c;
            return buscarVelocidad(modelo, c, preferida, vuelta == 0 ? 0 : CORRIENTES, vuelta == 0 ? CORRIENTES : 99, avance);
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            if (String.valueOf(e.getMessage()).startsWith("no se puede abrir")) noAbre = e;
        }
        usado[0] = uno;
        if (noAbre != null) throw noAbre;
        throw new Exception("La emisora no contesta ni por el " + uno + " ni por el " + otro + ". Mira que esté encendida.");
    }

    private static long[] buscarVelocidad(String modelo, String com, int preferida, int desde, int hasta, Consumer<String> avance) throws Exception {
        Perfil pf = perfil(modelo);
        if (pf == null) throw new Exception("la " + modelo + " todavía no se puede conectar sin OmniRig");
        Familia f = pf.fam;
        PuertoSerie ps = PuertoSerie.nuevo.call();
        try {
            java.io.ByteArrayOutputStream llega = new java.io.ByteArrayOutputStream();
            ps.alRecibir(b -> { synchronized (llega) { llega.write(b, 0, b.length); } });
            java.util.List<Integer> orden = new java.util.ArrayList<>();
            if (preferida > 0) orden.add(preferida);
            if (!orden.contains(pf.baudios)) orden.add(pf.baudios);
            for (int v : VELOCIDADES) if (!orden.contains(v)) orden.add(v);
            orden = orden.subList(Math.min(desde, orden.size()), Math.min(hasta, orden.size()));
            ControlEmisora.registroCat("Buscar velocidad: " + modelo + " · familia " + f + " · " + pf.bitsParada + " bit(s) de parada · RTS "
                    + pf.rts + " · DTR " + pf.dtr + (f == Familia.ICOM ? String.format(" · CI-V %02Xh", pf.civ) : ""));
            if (f == Familia.ICOM) return buscarIcom(ps, pf, com, orden, avance);   // 2.49
            for (int baud : orden) {
                if (avance != null) avance.accept("Probando " + com + " a " + baud + " baudios…");
                ps.abrir(com, baud, pf.bitsParada, pf.rts, pf.dtr);
                switch (f) {
                    case YAESU_817 -> {
                        if (pf.ft847) { escribirDespacio(ps, new byte[]{0, 0, 0, 0, 0x00}, pf.retardoByte); Thread.sleep(100); }   // CAT ON
                        Thread.sleep(100);
                        synchronized (llega) { llega.reset(); }
                        escribirDespacio(ps, new byte[]{0, 0, 0, 0, 0x03}, pf.retardoByte);
                    }
                    case YAESU_ESTADO -> {
                        if (pf.pacing) escribirDespacio(ps, new byte[]{0, 0, 0, 0, 0x0E}, pf.retardoByte);
                        Thread.sleep(100);
                        synchronized (llega) { llega.reset(); }
                        escribirDespacio(ps, pf.ordenEstado, pf.retardoByte);
                    }
                    default -> {
                        // Un ";" suelto primero: si a la emisora le quedó basura a medias de otra velocidad, la tira
                        ps.escribir(";");
                        Thread.sleep(150);
                        synchronized (llega) { llega.reset(); }
                        ps.escribir("ID;");
                        Thread.sleep(60);
                        ps.escribir(f == Familia.YAESU ? "FA;" : "IF;");   // Kenwood: IF, como se ha hecho siempre con la TS-870
                    }
                }
                long fin = System.currentTimeMillis() + 1300;
                byte[] s = new byte[0];
                while (System.currentTimeMillis() < fin) {
                    Thread.sleep(50);
                    synchronized (llega) { s = llega.toByteArray(); }
                    long fr = switch (f) {
                        case YAESU_817 -> frecuencia817De(s);
                        case YAESU_ESTADO -> frecuenciaEstadoDe(s, pf);
                        case YAESU -> frecuenciaFaDe(new String(s, StandardCharsets.US_ASCII));
                        default -> frecuenciaIfDe(new String(s, StandardCharsets.US_ASCII));
                    };
                    if (fr > 0) {
                        ControlEmisora.registroCat("Buscar velocidad: " + com + " a " + baud + " contesta: " + verBytes(s, f));
                        if (pf.ft847) try { escribirDespacio(ps, new byte[]{0, 0, 0, 0, (byte) 0x80}, pf.retardoByte); } catch (Exception ignored) { }   // CAT OFF
                        return new long[]{baud, fr};
                    }
                }
                ControlEmisora.registroCat("Buscar velocidad: " + com + " a " + baud + " → " + (s.length == 0 ? "nada" : "«" + verBytes(s, f) + "»"));
            }
            throw new Exception("La emisora no contesta al puerto " + com + " a ninguna velocidad, asegúrese de que la emisora está encendida, "
                    + "está conectada al PC y ha elegido el puerto COM correcto.");
        } finally {
            ps.close();
        }
    }

    // ---------------- 2.47: ¿quién hay en este puerto? («Buscar mi emisora»)
    /** Una emisora encontrada: puerto, velocidad, lo que contesta a «ID;», su modelo de la lista (null = no se conoce) y su frecuencia (0 = no leída). */
    record Encontrada(String com, int baudios, String id, String modelo, long frecuencia, int civ) {      // 2.49: civ = dirección de las Icom (0 = no es una Icom)
        Encontrada(String com, int baudios, String id, String modelo, long frecuencia) { this(com, baudios, id, modelo, frecuencia, 0); }
    }

    /** Modelo de la lista según el número que da la emisora al preguntarle «ID;» (manuales CAT de Yaesu y Kenwood, y Hamlib). null = no se conoce. */
    static String modeloPorId(String id) {
        return switch (id) {
            case "0650", "0135" -> "Yaesu FT-891";
            case "0570", "0670" -> "Yaesu FT-991 / FT-991A";
            case "0800" -> "Yaesu FT-710";
            case "0840" -> "Yaesu FTX-1";
            case "0761" -> "Yaesu FTDX10";
            case "0681" -> "Yaesu FTDX101D";
            case "0682" -> "Yaesu FTDX101MP";
            case "0460", "0462" -> "Yaesu FT-DX3000";
            case "0583" -> "Yaesu FT-DX1200";
            case "0362" -> "Yaesu FT-DX5000";
            case "0101", "0102", "0103" -> "Yaesu FT-DX9000";
            case "0251", "0252" -> "Yaesu FT-2000";
            case "0310" -> "Yaesu FT-950";
            case "0241", "0244" -> "Yaesu FT-450 / FT-450D";
            case "015" -> "Kenwood TS-870";
            case "017", "018" -> "Kenwood TS-570";   // las Elecraft dicen también 017
            case "019" -> "Kenwood TS-2000";
            case "020" -> "Kenwood TS-480";
            case "021" -> "Kenwood TS-590S";
            case "023" -> "Kenwood TS-590SG";
            case "024" -> "Kenwood TS-890S";
            case "001" -> "Kenwood TS-940S";
            case "004" -> "Kenwood TS-440S";
            case "006" -> "Kenwood TS-140S";
            case "007" -> "Kenwood TS-790";
            case "008", "012" -> "Kenwood TS-950S / TS-950SDX";
            case "009" -> "Kenwood TS-850";
            case "010" -> "Kenwood TS-450S";
            case "011" -> "Kenwood TS-690S";
            case "013" -> "Kenwood TS-50S";
            default -> null;
        };
    }

    /** ¿Este modelo dice quién es al preguntarle? (las Yaesu nuevas, las Kenwood y, 2.49, las Icom que no son muy antiguas; las demás Yaesu, no). */
    static boolean seReconoce(String modelo) {
        if (modelo == null) return false;
        if (modelo.startsWith("Icom")) { Perfil p = perfil(modelo); return p != null && p.leeTxIcom; }
        return modelo.startsWith("Kenwood") || esYaesuTexto(modelo);
    }

    /**
     * Pregunta «ID;» en un puerto a cada velocidad hasta que contesta alguien. Solo lee: no le cambia nada a la emisora.
     * Devuelve null si no contesta nadie (o si se cancela); si el puerto no se puede abrir, lanza la excepción con el motivo.
     */
    static Encontrada quienHay(PuertoSerie ps, String com, boolean enhanced, java.util.function.BooleanSupplier seguir, Consumer<String> avance) throws Exception {
        java.io.ByteArrayOutputStream llega = new java.io.ByteArrayOutputStream();
        ps.alRecibir(b -> { synchronized (llega) { llega.write(b, 0, b.length); } });
        // 2.49: primero, ¿es una Icom? Con las líneas RTS y DTR apagadas: en algunas, esas líneas las ponen a transmitir
        if (!enhanced) for (int baud : new int[]{19200, 9600, 115200, 4800, 38400, 57600}) {
            if (!seguir.getAsBoolean()) return null;
            avance.accept(com + " a " + baud + " baudios (Icom)…");
            ps.abrir(com, baud, 1, 2, false);
            Thread.sleep(80);
            synchronized (llega) { llega.reset(); }
            ps.escribir(tramaCiv(0x00, 0x19, 0x00));
            Thread.sleep(baud < 9600 ? 320 : 240);
            byte[] s;
            synchronized (llega) { s = llega.toByteArray(); }
            for (byte[] t : tramasCiv(s, null)) {
                if ((t[2] & 0xFF) != 0xE0 || (t[3] & 0xFF) == 0xE0) continue;
                int dir = t[3] & 0xFF, quien = (t[4] & 0xFF) == 0x19 ? t[t.length - 2] & 0xFF : dir;
                Encontrada e = new Encontrada(com, baud, String.format("CI-V %02Xh", quien), modeloPorCiv(quien), preguntarFrecuenciaCiv(ps, llega, dir, 420), dir);
                ControlEmisora.registroCat("Buscar mi emisora: " + e);
                return e;
            }
        }
        // Primero las de fábrica: las Yaesu, 38400 o 4800; las Kenwood, 57600, 9600 o 115200
        for (int baud : enhanced ? new int[]{38400, 4800, 9600, 19200, 115200, 57600} : new int[]{57600, 9600, 38400, 4800, 115200, 19200}) {
            if (!seguir.getAsBoolean()) return null;
            avance.accept(com + " a " + baud + " baudios…");
            ps.abrir(com, baud, baud == 4800 && !enhanced ? 2 : 1, 0, false);
            ps.escribir(";");   // si le quedó basura a medias de otra velocidad, la tira
            Thread.sleep(120);
            synchronized (llega) { llega.reset(); }
            ps.escribir("ID;");
            String id = esperarTexto(llega, "ID(\\d{3,4});", 500);
            if (id == null) continue;
            synchronized (llega) { llega.reset(); }
            ps.escribir("FA;");
            String f = esperarTexto(llega, "FA(\\d{8,11});", 500);
            Encontrada e = new Encontrada(com, baud, id, modeloPorId(id), f == null ? 0 : Long.parseLong(f));
            ControlEmisora.registroCat("Buscar mi emisora: " + e);
            return e;
        }
        ControlEmisora.registroCat("Buscar mi emisora: en " + com + " no contesta nadie");
        return null;
    }

    private static String esperarTexto(java.io.ByteArrayOutputStream llega, String patron, long ms) throws InterruptedException {
        java.util.regex.Pattern p = java.util.regex.Pattern.compile(patron);
        for (long fin = System.currentTimeMillis() + ms; System.currentTimeMillis() < fin; Thread.sleep(20)) {
            String t;
            synchronized (llega) { t = llega.toString(StandardCharsets.US_ASCII); }
            java.util.regex.Matcher m = p.matcher(t);
            if (m.find()) return m.group(1);
        }
        return null;
    }

    private static void escribirDespacio(PuertoSerie ps, byte[] b, int retardo) throws Exception {
        if (retardo <= 0) { ps.escribir(b); return; }
        for (byte x : b) { ps.escribir(new byte[]{x}); Thread.sleep(retardo); }
    }

    private static String verBytes(byte[] s, Familia f) {
        if (f == Familia.KENWOOD || f == Familia.YAESU) return new String(s, StandardCharsets.US_ASCII).trim().replaceAll("[^\\x20-\\x7E]", "·");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length && i < 48; i++) sb.append(String.format("%02X ", s[i] & 0xFF));
        return sb.toString().trim();
    }

    /** Respuesta "FA" + cifras + ";" (Kenwood: 11 cifras; Yaesu: 8 o 9). */
    private static long frecuenciaFaDe(String s) {
        java.util.regex.Matcher mt = java.util.regex.Pattern.compile("FA(\\d{8,11});").matcher(s);
        if (!mt.find()) return 0;
        try { return Long.parseLong(mt.group(1)); } catch (NumberFormatException e) { return 0; }
    }

    /** Kenwood: "IF" + 11 cifras de frecuencia. */
    private static long frecuenciaIfDe(String s) {
        int i = s.indexOf("IF");
        if (i < 0 || s.length() < i + 13) return 0;
        try { return Long.parseLong(s.substring(i + 2, i + 13)); } catch (NumberFormatException e) { return 0; }
    }

    /** Icom: busca una respuesta de frecuencia (FE FE E0 dirección 03 …) en lo recibido. */
    private static long frecuenciaCivDe(byte[] s, int dir) {
        for (byte[] t : tramasCiv(s, null)) {
            if ((t[3] & 0xFF) != dir || (t[2] & 0xFF) != 0xE0) continue;
            int cmd = t[4] & 0xFF;
            if ((cmd == 0x03 || cmd == 0x00) && t.length >= 10) {
                long f = bcdAlReves(t, 5, t.length - 6);
                if (f > 0) return f;
            }
        }
        return 0;
    }

    /** Yaesu 817/857/897/847: los 5 últimos bytes son 4 de frecuencia (BCD, en decenas de Hz) y el modo. */
    private static long frecuencia817De(byte[] s) {
        if (s.length < 5) return 0;
        long f = bcdDerecho(s, s.length - 5, 4);
        return f > 0 && f * 10 < 3_000_000_000L ? f * 10 : 0;
    }

    /** Yaesu de estado: frecuencia dentro del último bloque recibido. */
    private static long frecuenciaEstadoDe(byte[] s, Perfil p) {
        if (s.length < p.largoEstado) return 0;
        int i = s.length - p.largoEstado + p.posFrec;
        long f = switch (p.codFrec) {
            case BIN3_X10 -> (((s[i] & 0xFFL) << 16) | ((s[i + 1] & 0xFFL) << 8) | (s[i + 2] & 0xFFL)) * 10;
            case BIN4_HZ -> ((s[i] & 0xFFL) << 24) | ((s[i + 1] & 0xFFL) << 16) | ((s[i + 2] & 0xFFL) << 8) | (s[i + 3] & 0xFFL);
            case BIN4_X10_16 -> (((s[i] & 0xFFL) << 24) | ((s[i + 1] & 0xFFL) << 16) | ((s[i + 2] & 0xFFL) << 8) | (s[i + 3] & 0xFFL)) * 10 / 16;
            case BIN4_X125 -> (((s[i] & 0xFFL) << 24) | ((s[i + 1] & 0xFFL) << 16) | ((s[i + 2] & 0xFFL) << 8) | (s[i + 3] & 0xFFL)) * 5 / 4;
        };
        return f >= 30_000 && f <= 1_300_000_000L ? f : 0;
    }

    /** Quien recibe las respuestas que no son de la frecuencia (S-meter, AF, filtros…). */
    /** 2.62: la última vez que ha contestado «?;» (no entiende esa orden, o ahora no la puede hacer). */
    volatile long noEntiendeMs = 0;

    void alResponder(Consumer<String> c) { oyente = c == null ? r -> { } : c; }

    boolean contesta() { return System.currentTimeMillis() - ultimaRespuestaMs < 3000; }

    /** 2.48: deja la que no ha contestado: su puerto queda libre enseguida (no hay nada de lo que despedirse). */
    void soltar() {
        parar = true;
        if (actual == this) actual = null;
        Thread t = new Thread(puerto::cerrarYa, "SoltarPuerto");
        t.setDaemon(true);
        t.start();
    }

    /** Cierra el puerto (al desconectar el CAT). */
    void cerrar() {
        if (barriendo) { pararBarrido(); try { for (int i = 0; i < 40 && barriendo; i++) Thread.sleep(20); } catch (InterruptedException ignored) { } }   // 2.49: que vuelva a su frecuencia
        try { for (int i = 0; i < 100 && ocupada; i++) Thread.sleep(20); } catch (InterruptedException ignored) { }   // 2.65: que acabe de grabar la memoria y deje el VFO B como estaba
        parar = true;
        if (actual == this) actual = null;
        if (avisando) try { avisando = false; alPuerto("AI0;"); Thread.sleep(80); } catch (Exception ignored) { }   // 2.47: la emisora se queda como estaba
        if (pf.ft847) try { escribirBytes(new byte[]{0, 0, 0, 0, (byte) 0x80}); Thread.sleep(80); } catch (Exception ignored) { }   // CAT OFF
        puerto.close();
    }

    // ---------------- Lectura ----------------
    private void sondear() {
        int vuelta = 0;
        while (!parar && puerto.vivo()) {
            try {
                if (barriendo || ocupada) { Thread.sleep(30); continue; }   // 2.49: el cable, entero para el barrido; 2.65: y para grabar una memoria de la FTX-1
                // Si se acaba de mandar algo, se espera un poco: así no se pisan las órdenes
                if (System.currentTimeMillis() - ultimaEscrituraMs < 60) { Thread.sleep(20); continue; }
                int v = vuelta++;
                switch (fam) {
                    case ICOM -> {
                        if (!suyaContesta && v > 0) { vueltasSinElla++; escribirBytes(tramaCiv(0x00, 0x19, 0x00)); Thread.sleep(90); }   // 2.49: «¿quién eres?», a cualquier dirección
                        escribirBytes(tramaCiv(pf.civ, 0x03));
                        Thread.sleep(40);
                        escribirBytes(tramaCiv(pf.civ, 0x04));
                        if (pf.leeTxIcom && v % 2 == 0) { Thread.sleep(40); escribirBytes(tramaCiv(pf.civ, 0x1C, 0x00)); }
                        Thread.sleep(200);
                    }
                    case YAESU_817 -> {
                        if (pf.ft847) { preguntar817(pf.txLectura > 0 && v % 2 == 0); mirarNovedad(); Thread.sleep(200); }
                        else rondaTodoModo(v);   // 2.49
                    }
                    case YAESU_ESTADO -> { preguntarEstado(); mirarNovedad(); Thread.sleep(250); }
                    case YAESU -> {
                        escribir("IF;");
                        if (v % 2 == 0) escribir("TX;");
                        if (pf.sondeoSplit && v % 4 == 1) {   // el SPLIT no viene en IF: se pregunta aparte
                            if (pf.tieneVs) escribir("VS;");
                            escribir(pf.splitYaesu.equals("ST") ? "ST;" : "FT;");
                        }
                        // 2.25: las dos frecuencias (para enseñar el VFO B y el split como en la emisora)
                        if (pf.sondeoSplit && pf.tieneVs && v % 2 == 1) escribir("FA;FB;");
                        if (pf.dosReceptores && (v % 4 == 3 || repasar)) {   // 2.48: si escuchan los dos y el modo de cada uno
                            repasar = false;
                            String q = vfoB ? "VS;FR;MD0;MD1;CF100;CF101;OI;" : "VS;FR;MD0;MD1;OI;";
                            if (apuntes++ < 40) ControlEmisora.registroCat("   Directa <- " + q);   // para el informe: así se ve si no entiende alguna
                            escribir(q);
                        }
                        if (es101() && (vigilaDos ? v % 4 == 3 : v % 40 == 5)) escribir("FR;FT;");      // 2.58: de vez en cuando también antes, para dejarla luego como estaba
                        // 2.46: el otro VFO (frecuencia y modo), cada segundo y medio. «OI;» solo lee, no cambia nada
                        if (!pf.tieneVs && !tx && v % 6 == 3) escribir("OI;");
                        if (avisando && v % 40 == 7) escribir("AI;");   // 2.47: por si se ha apagado y encendido (al apagarla deja de avisar)
                        Thread.sleep(pausaSondeo());
                    }
                    default -> {
                        escribir("IF;");
                        if (pf.txPorTq && v % 2 == 0) escribir("TQ;");
                        // 2.25: con split, las dos frecuencias. 2.46: y sin split, de vez en cuando, para ver el otro VFO
                        if (split ? v % 2 == 1 : !tx && v % 6 == 3) escribir("FA;FB;");
                        if (avisando && v % 40 == 7) escribir("AI;");   // 2.62: por si se ha apagado y encendido (al apagarla deja de avisar)
                        Thread.sleep(pausaSondeo());   // 2.47: antes, siempre 250
                    }
                }
            } catch (InterruptedException e) {
                return;
            } catch (Exception e) {
                ControlEmisora.registroCat("CAT directo: error al preguntar a la emisora: " + e.getMessage());
                try { Thread.sleep(1000); } catch (InterruptedException ie) { return; }
            }
        }
    }

    /** Yaesu 817/857/897/847: pide frecuencia y modo (orden 03) y, si toca, si transmite (orden F7). */
    private void preguntar817(boolean tambienTx) throws InterruptedException {
        synchronized (cerrojoViejo) {
            synchronized (bytes) { bytes.reset(); }
            escribirBytes(pregunta817(0x03));
            byte[] r = esperarBytes(5, 500);
            if (r.length >= 5) {
                long f = bcdDerecho(r, r.length - 5, 4);
                if (f > 0) {
                    freq = f * 10;
                    lecturas++;
                    int c = r[r.length - 1] & 0xFF;
                    if (!pf.ft847) modoByte = c;
                    int m = modo817(pf.ft847 ? c : c & 0x7F);
                    if (m != 0) modo = m;
                    ultimaRespuestaMs = System.currentTimeMillis();
                }
            }
            if (tambienTx) {
                synchronized (bytes) { bytes.reset(); }
                escribirBytes(new byte[]{0, 0, 0, 0, (byte) 0xF7});
                byte[] t = esperarBytes(1, 300);
                if (t.length >= 1) {
                    int b = t[t.length - 1] & 0xFF;
                    tx = pf.txLectura == 1 ? b != 0xFF : (b & 0x80) == 0;   // FT-817: FF = recepción; las demás: bit 7 a 0 = transmite
                }
            }
        }
    }

    // ---------------- 2.49: FT-817, 818, 857 y 897 (con pestaña propia) ----------------
    /** Lo último que ha dicho cada una: E7 (señal), F7 (transmisión) y el modo tal cual (-1 = nada todavía). «estadoMs»: cuándo llegó la última medida. */
    volatile int estadoRx = -1, estadoTx = -1, modoByte = -1;
    volatile long estadoMs = 0;
    /** Órdenes que esperan su turno: van antes que las preguntas de siempre. */
    private final java.util.concurrent.atomic.AtomicInteger enEspera = new java.util.concurrent.atomic.AtomicInteger();
    private int sinAcuse = 0;

    boolean transmite() { return tx; }
    boolean vfoEsB() { return vfoB; }

    /**
     * 2.57: mientras transmite, las preguntas van con los cinco bytes iguales. Los cuatro primeros no los mira (manual CAT: relleno), y si la radiofrecuencia
     * se come alguno por el cable, el quinto que le llega sigue siendo esa pregunta y no otra orden. Comprobado con una FT-857.
     */
    private byte[] pregunta817(int orden) {
        byte o = (byte) orden;
        return (tx || recienPedidoTx()) && !pf.ft847 ? new byte[]{o, o, o, o, o} : new byte[]{0, 0, 0, 0, o};
    }

    /** Una vuelta: frecuencia y modo; si transmite, y la señal (al transmitir, la potencia y el aviso de ROE alta). */
    private void rondaTodoModo(int v) throws InterruptedException {
        if (!tx || v % 4 == 0) preguntar817(false);
        if ((tx || v % 2 == 0 || recienPedidoTx()) && enEspera.get() == 0) {
            int b = unByte(0xF7);
            boolean t = b >= 0 && (pf.txLectura == 1 ? b != 0xFF : (b & 0x80) == 0);   // FT-817: FF = recepción; las demás, bit 7 a 0 = transmite
            if (b >= 0 && t != tx) {      // se le pregunta otra vez: un acuse de recibo atrasado (00) parecería que transmite
                int otra = unByte(0xF7);
                if (otra < 0 || t != (pf.txLectura == 1 ? otra != 0xFF : (otra & 0x80) == 0)) b = -1; else b = otra;
            }
            if (b >= 0) { tx = t; if (t) { estadoTx = b; estadoMs = System.currentTimeMillis(); } else medidasTx = -1; }
            if (soltando) {      // 2.57: se le ha dicho que deje de transmitir: se le repite hasta que lo haga
                sinF7 = b >= 0 ? 0 : sinF7 + 1;
                if (b >= 0 && !t || sinF7 > 12) soltando = false;      // ya recibe; o no contesta a esa pregunta y no hay forma de saberlo
                else if (System.currentTimeMillis() - soltarMs > 120) mandarSoltar();
            }
        }
        if (tx && pf.dentro && !soltando && enEspera.get() == 0) medirTx();
        if (!tx && enEspera.get() == 0) {
            int b = unByte(0xE7);
            if (b >= 0) { estadoRx = b; estadoMs = System.currentTimeMillis(); }
        }
        if (!tx && pf.dentro && enEspera.get() == 0) mirarDentro();
        mirarNovedad();
        Thread.sleep(50);
    }

    // ---- 2.57: potencia, ALC, ROE y modulación al transmitir (FT-857 y 897)
    /** Las cuatro medidas, de 4 en 4 bits (potencia, ALC, ROE y modulación); -1 = no las ha dado. */
    volatile int medidasTx = -1;
    private int sinMedidas = 0;
    /**
     * La orden BD no sale en el manual: transmitiendo contesta dos bytes, y recibiendo, uno. Comprobada con una FT-857 el 27-dic-2026.
     * OJO: BD y BC (escribir en la memoria) se diferencian en un solo bit. Por eso va siempre con los cinco bytes iguales: si por el camino se le cambiara
     * ese bit, escribiría en BDBD, un sitio que la emisora no tiene, y no en la dirección 0000.
     */
    private void medirTx() throws InterruptedException {
        if (sinMedidas >= 12) return;
        synchronized (cerrojoViejo) {
            synchronized (bytes) { bytes.reset(); }
            byte o = (byte) 0xBD;
            escribirBytes(new byte[]{o, o, o, o, o});
            byte[] r = llegan(2, 120);
            if (r.length == 2) { medidasTx = (r[0] & 0xFF) << 8 | r[1] & 0xFF; sinMedidas = 0; }
            else if (r.length == 0 && ++sinMedidas == 12) ControlEmisora.registroCat("Medidas al transmitir: la emisora no contesta a la orden BD; no se le pregunta más");
        }
    }

    // ---- 2.57: dejar de transmitir, y comprobar que lo ha hecho (FT-817, 818, 857 y 897)
    private volatile boolean soltando = false;
    private volatile long soltarMs = 0, pideSoltarMs = 0;
    private int sinF7 = 0;
    /** Se le ha dicho que deje de transmitir y, segundo y medio después, sigue transmitiendo. */
    boolean noSuelta() { return soltando && tx && System.currentTimeMillis() - pideSoltarMs > 1500; }
    private void soltar817() {
        pideSoltarMs = soltarMs = System.currentTimeMillis();
        soltando = true;
        conCeros = false;
        mandarSoltar();      // 2.64: con los cinco iguales desde la primera: si antes se había perdido algo, con cuatro ceros la emisora entendía «bloquea el dial»
        for (int i = 0; i < 3 && soltando; i++) {
            if (haSoltado()) { tx = false; soltando = false; medidasTx = -1; pideTxMs = 0; }
            else mandarSoltar();
        }      // si aún no ha soltado (o no contesta), lo sigue mirando y repitiendo la lectura de siempre
    }
    private boolean conCeros = false;      // 2.64: a la FT-817 y la 818, que no se han podido probar con una de verdad, una vez así y otra con los cuatro ceros de siempre
    private void mandarSoltar() {
        if (conCeros) cinco(0, 0, 0, 0, 0x88);
        else cinco(0x88, 0x88, 0x88, 0x88, 0x88);      // cinco iguales: aunque se pierda alguno por el cable, el quinto que le llega es «deja de transmitir»
        conCeros = pf.txLectura == 1 && !conCeros;
        soltarMs = System.currentTimeMillis();
    }
    /** Dos veces seguidas, para no confundir un «hecho» atrasado (00 o F0) con la respuesta. */
    private boolean haSoltado() {
        try {
            for (int i = 0; i < 2; i++) {
                int b = unByte(0xF7);
                if (b < 0 || b == 0xF0 || (pf.txLectura == 1 ? b != 0xFF : (b & 0x80) == 0)) return false;
            }
            return true;
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
    }

    // ---- 2.57: lo que la FT-857 y la 897 guardan dentro. Solo se lee, con la orden BB. Las que escriben (BC) o la borran (BE) no están en el programa
    final Memoria857 dentro = new Memoria857();
    /** 0 = todavía no se ha mirado; 1 = se lee; -1 = esta no se deja o guarda las cosas en otro sitio. */
    volatile int seLee = 0;
    /** ¿Se sabe si está en el VFO A o en el B? */
    private volatile boolean vfoLeido = false;
    private volatile long ordenVfoMs = 0;
    private int fallosDentro = 0, turnoDentro = 0;
    /**
     * Lo que se sabe de cada VFO (0 = A, 1 = B): manda la última noticia, lo visto en el dial o lo que la emisora acaba de guardar. Visto en una FT-857 el
     * 27-dic-2026: el LOCK, el NB, el VFO, el SPLIT, el IPO y la potencia los guarda al momento; la frecuencia, solo al cambiar de VFO o al entrar en los menús.
     */
    private final long[] hzSabe = new long[2], hzGuardado = new long[2];
    private final int[] modoSabe = {-1, -1}, modoGuardado = {-1, -1}, cajaGuardada = new int[2];
    private void visto(int v, long hz, int mo) { hzSabe[v] = hz; modoSabe[v] = mo & 0x7F; }
    /** Se ha leído lo que tiene guardado un VFO. Si es el que no está en uso y ha cambiado, es la última noticia. */
    private void guardado(int v, int s, boolean enUso) {
        long g = dentro.hz(s);
        int mo = dentro.modo(s);
        if (g <= 0) return;
        if (!enUso && (hzSabe[v] == 0 || g != hzGuardado[v] || mo != modoGuardado[v] || s != cajaGuardada[v])) { hzSabe[v] = g; modoSabe[v] = mo; }
        hzGuardado[v] = g;
        modoGuardado[v] = mo;
        cajaGuardada[v] = s;
    }
    private final java.util.ArrayDeque<Integer> prisa = new java.util.ArrayDeque<>();

    boolean leeDentro() { return pf.dentro && seLee == 1; }

    private static final int[] NADA = {};
    private volatile long pideTxMs = 0;
    /** Se le acaba de mandar transmitir y puede que aún no se le haya visto hacerlo. */
    private boolean recienPedidoTx() { return System.currentTimeMillis() - pideTxMs < 1200; }
    /** Dos bytes seguidos de su memoria; null si no contesta como debe, y NADA si está transmitiendo (entonces no se lee). Se guardan en «dentro». */
    private int[] leerDentro(int dir) throws InterruptedException {
        synchronized (cerrojoViejo) {
            if (tx || recienPedidoTx()) return NADA;
            synchronized (bytes) { bytes.reset(); }
            escribirBytes(new byte[]{(byte) (dir >> 8), (byte) dir, 0, 0, (byte) 0xBB});
            byte[] r = llegan(2, 300);
            if (r.length != 2) return null;
            dentro.pon(dir, r[0] & 0xFF, r[1] & 0xFF);
            return new int[]{r[0] & 0xFF, r[1] & 0xFF};
        }
    }

    /** Una pregunta por vuelta: lo que más cambia, cada segundo y pico; lo demás, cada seis. */
    private void mirarDentro() throws InterruptedException {
        if (seLee == 0) comprobarMapa();
        if (seLee != 1) return;
        long f = freq;
        int mo = modoByte, dir = siguienteDentro();
        int[] r = leerDentro(dir);
        if (r == NADA) return;
        if (r == null) {
            if (++fallosDentro >= 8) { seLee = -1; vfoLeido = false; ControlEmisora.registroCat("Memoria de la emisora: ha dejado de contestar; no se lee más"); }
            return;
        }
        fallosDentro = 0;
        long ahora = System.currentTimeMillis();
        if (dir == 0x68 && ahora - ordenVfoMs > 1200) {
            vfoLeido = dentro.enVfo();
            boolean b = (r[0] & 1) == 1;
            if (vfoLeido && b != vfoB) { vfoB = b; conPrisa(); }
            else if (vfoLeido) visto(b ? 1 : 0, f, mo);      // la frecuencia se acaba de leer y el VFO es el mismo: es suya
        }
        if (dir == 0x8C && ahora - ordenVfoMs > 1200) split = (r[1] & 0x80) != 0;
        int a = dentro.sitio(vfoB), o = dentro.sitio(!vfoB);
        if (vfoLeido && o > 0 && dir == o) guardado(vfoB ? 0 : 1, o, false);      // del otro, el modo es lo último que se lee de los tres
        if (vfoLeido && a > 0 && dir == a + 14) guardado(vfoB ? 1 : 0, a, true);
    }

    private void conPrisa() {
        synchronized (prisa) { prisa.clear(); prisa.add(0x6C); }
    }
    /** 2.58: leer esto en cuanto se pueda (los menús del DIG, para llamar CQ con la voz del ordenador). */
    void pedirDentro(int... sitios) { synchronized (prisa) { if (prisa.isEmpty()) for (int x : sitios) prisa.add(x); } }
    private int siguienteDentro() {
        synchronized (prisa) {
            Integer x = prisa.poll();
            if (x != null) {
                if (x == 0x6C) turnoDentro = 1;      // y detrás, lo de los dos VFO
                return x;
            }
        }
        int t = turnoDentro++, a = dentro.sitio(vfoB), b = dentro.sitio(!vfoB);
        if (t % 2 == 0 || a < 0) {
            int[] r = {0x68, 0x6A, 0x8C, 0xA8, Memoria857.sitioPotencia(freq) & ~1};
            return a < 0 ? 0x6C : r[t / 2 % r.length];
        }
        int[] l = {b + 12, b + 14, b, a, a + 2, a + 4, a + 6, a + 8, a + 16, a + 18, a + 12, a + 14, 0x6C, 0x7A, 0x7C, 0x9A, 0xAA, 0xAC};
        return l[t / 2 % l.length];
    }

    /**
     * ¿Está cada cosa donde dice el mapa? En los dos VFO, las cajas de la radio FM, la banda aérea, 2 metros y 70 centímetros tienen que llevar una frecuencia
     * suya, y la velocidad del CAT, ser la que se está usando. Si no, puede ser otra versión: no se enseña nada de la memoria.
     */
    private void comprobarMapa() throws InterruptedException {
        dentro.olvidar();
        String mal = null;
        int[] v = leerDentro(0x76);
        if (v == null) v = leerDentro(0x76);
        if (v == NADA) return;
        if (v == null) mal = "no contesta a la orden BB";
        else if (velocidad > 0 && (v[1] >> 6 > 2 || new int[]{4800, 9600, 38400}[v[1] >> 6] != velocidad)) mal = "la velocidad guardada no es la del CAT";
        int[][] cajas = {{11, 76, 108}, {12, 108, 137}, {13, 137, 164}, {14, 410, 480}};
        for (int base : new int[]{Memoria857.VFO_A, Memoria857.VFO_B}) for (int[] c : cajas) {
            if (mal != null) break;
            int s = base + Memoria857.LARGO * c[0];
            int[] x = leerDentro(s + 12), y = leerDentro(s + 14);
            if (x == NADA || y == NADA) return;
            if (x == null || y == null) mal = "no contesta";
            else if (dentro.hz(s) < c[1] * 1_000_000L || dentro.hz(s) > c[2] * 1_000_000L) mal = String.format("en %04X pone %d Hz", s + 12, dentro.hz(s));
        }
        if (mal != null && mal.startsWith("no contesta") && ++fallosDentro < 3) return;      // se vuelve a probar en la siguiente vuelta
        fallosDentro = 0;
        seLee = mal == null ? 1 : -1;
        ControlEmisora.registroCat("Memoria de la emisora: " + (mal == null ? "se puede leer" : "no se lee: " + mal));
    }

    /** Un trozo entero de su memoria (para los menús y las memorias), sin parar lo demás. En un hilo aparte. false = no se ha podido. */
    boolean leerTrozo(int desde, int hasta, java.util.function.BooleanSupplier sigue) throws InterruptedException {
        for (int dir = desde & ~1; dir < hasta; dir += 2) {
            int[] r = null;
            for (int i = 0; i < 4 && r == null; i++) {
                while (tx || barriendo || enEspera.get() > 0) { if (!sigue.getAsBoolean() || !puerto.vivo()) return false; Thread.sleep(40); }      // transmitiendo no se lee
                if (!sigue.getAsBoolean() || !leeDentro() || !puerto.vivo()) return false;
                r = leerDentro(dir);
                if (r == NADA) { r = null; i--; }      // se ha puesto a transmitir: se espera arriba
                Thread.sleep(r == null ? 250 : 4);
            }
            if (r == null) return false;
        }
        return true;
    }

    /** Frecuencia y modo del VFO que no está en uso; 0 = no se sabe. */
    private long otraHz817() {
        if (!leeDentro() || !vfoLeido) return 0;
        return hzSabe[vfoB ? 0 : 1];
    }
    private int otroModo817() {
        if (!leeDentro() || !vfoLeido) return 0;
        int x = modoSabe[vfoB ? 0 : 1];
        return x < 0 ? 0 : modo817(x);
    }

    /** Pregunta que se contesta con un solo byte; -1 = no ha contestado. */
    private int unByte(int orden) throws InterruptedException {
        synchronized (cerrojoViejo) {
            synchronized (bytes) { bytes.reset(); }
            escribirBytes(pregunta817(orden));
            byte[] r = llegan(1, 300);
            return r.length == 0 ? -1 : r[r.length - 1] & 0xFF;
        }
    }

    /** Espera a que lleguen esos bytes, sin dormir de más. */
    private byte[] llegan(int cuantos, int msMax) throws InterruptedException {
        long fin = System.currentTimeMillis() + msMax;
        synchronized (bytes) {
            for (long q; bytes.size() < cuantos && (q = fin - System.currentTimeMillis()) > 0; ) bytes.wait(q);
            return bytes.toByteArray();
        }
    }

    /**
     * Las órdenes de la pestaña de las todo modo: bloqueo (00, 80), modo (07), repetidor (09, F9) y subtono (0A, 0B, 0C).
     * Solo esas. Las que escriben en la memoria interna de la emisora (BC) o la borran entera (BE) no se mandan nunca.
     * Devuelve lo que contesta: 00 = hecho, F0 = ya estaba así, -1 = nada.
     */
    int ordenTodoModo(int b0, int b1, int b2, int b3, int orden) {
        if (fam != Familia.YAESU_817 || pf.ft847 || !java.util.Set.of(0x00, 0x80, 0x07, 0x09, 0xF9, 0x0A, 0x0B, 0x0C).contains(orden))
            throw new IllegalArgumentException(String.format("orden %02X no permitida", orden));
        return cinco(b0, b1, b2, b3, orden);
    }

    /** Yaesu de estado: pide el bloque (orden 10) y lee frecuencia y modo. */
    private void preguntarEstado() throws InterruptedException {
        synchronized (cerrojoViejo) {
            synchronized (bytes) { bytes.reset(); }
            escribirBytes(pf.ordenEstado);
            byte[] r = esperarBytes(pf.largoEstado, 900);
            long f = frecuenciaEstadoDe(r, pf);
            if (f > 0) {
                freq = f;
                int c = r[r.length - pf.largoEstado + pf.posModo] & pf.mascaraModo;
                for (int i = 0; i + 1 < pf.leerModo.length; i += 2) if (pf.leerModo[i] == c) { modo = pf.leerModo[i + 1]; break; }
                ultimaRespuestaMs = System.currentTimeMillis();
            }
        }
    }

    private byte[] esperarBytes(int cuantos, int msMax) throws InterruptedException {
        long fin = System.currentTimeMillis() + msMax;
        while (System.currentTimeMillis() < fin) {
            synchronized (bytes) { if (bytes.size() >= cuantos) break; }
            Thread.sleep(15);
        }
        Thread.sleep(20);   // por si llega algo más detrás
        synchronized (bytes) { return bytes.toByteArray(); }
    }

    private void recibir(byte[] b) {
        if (binario) { recibirBytes(b); return; }
        java.util.List<String> completas = new java.util.ArrayList<>();
        synchronized (recibido) {
            recibido.append(new String(b, StandardCharsets.US_ASCII));
            int i;
            while ((i = recibido.indexOf(";")) >= 0) {
                completas.add(recibido.substring(0, i + 1).trim());
                recibido.delete(0, i + 1);
            }
            if (recibido.length() > 2000) recibido.setLength(0);   // basura sin ";": se tira
        }
        for (String r : completas) {
            if (!r.startsWith("DD4")) CharlaEmisora.contestado(r);   // 2.52 (menos el espectro de la TS-890S)
            String espero = esperada;   // 2.65
            if (espero != null && r.startsWith(espero)) synchronized (buzon) { respuesta = r; buzon.notifyAll(); }
            if (ocupada) {   // el VFO B va de un lado a otro y vuelve: eso no se enseña
                if (r.length() == 4 && r.startsWith("TX")) tx = r.charAt(2) != '0';
                if (r.startsWith("?")) { noEntiendeMs = System.currentTimeMillis(); if (esperada != null) synchronized (buzon) { esperada = null; buzon.notifyAll(); } }   // a lo que se le ha preguntado, «no»
                else ultimaRespuestaMs = System.currentTimeMillis();
                continue;
            }
            if (r.startsWith("?") && pf.dosReceptores && !leyendoVacias && apuntes++ < 200) ControlEmisora.registroCat("   Directa -> " + r + " (no entiende una orden)");   // 2.48
            if (r.startsWith("?")) noEntiendeMs = System.currentTimeMillis();   // 2.62
            if (r.length() < 3 || r.startsWith("?")) continue;
            ultimaRespuestaMs = System.currentTimeMillis();
            if (pf.dosReceptores && r.startsWith("SM") && (r = senalDeSuLado(r)) == null) continue;   // 2.52
            if (r.startsWith("DD4")) { EspectroIcom.tramaKenwood(r); continue; }   // 2.27: bandscope de la TS-890S (no va al registro: llegan muchas)
            if (r.startsWith("IF")) { leerIf(r); continue; }
            if (yaesu && r.startsWith("OI")) { if (pf.dosReceptores) leerOiSub(r); else leerOi(r); continue; }   // 2.46; 2.65
            if (yaesu && r.startsWith("AI")) { if (avisando && r.equals("AI0;")) escribir("AI1;"); continue; }   // 2.47
            if (yaesu && r.length() == 4 && r.startsWith("TX")) {
                boolean t = r.charAt(2) != '0';
                if (pf.dosReceptores && t != tx) { if (t && !split && hzOi > 0) freqB = hzOi; otraAlTransmitir = 0; }      // 2.78
                tx = t;
            }
            if (avisando && !yaesu) {   // 2.62: los avisos de la TS-870 (lo que no se le ha preguntado)
                if (r.startsWith("AI")) { if (r.equals("AI0;")) escribir("AI2;"); continue; }
                if (r.equals("TX;")) tx = true;
                else if (r.equals("RX;")) tx = false;
                else if (r.length() == 4 && avisoDeEstado(r)) pedirEstado();      // el modo, el VFO, el SPLIT, el RIT o el XIT: el estado entero, ya
            }
            if (barriendo) medidaDelBarrido(r);   // 2.49
            if (pf.txPorTq && r.length() == 4 && r.startsWith("TQ")) { tx = r.charAt(2) == '1'; continue; }
            if (yaesu && pf.sondeoSplit && r.length() == 4) {
                char c = r.charAt(2);
                // 2.48: en las de ST0/ST1, VS no dice nada del split. Antes lo apagaba un instante cada segundo y, con SPLIT, la frecuencia de TX parpadeaba
                if (r.startsWith("VS")) { vfoB = c == '1'; if (!pf.splitYaesu.equals("ST")) split = txEnB != vfoB; }
                if (r.startsWith("ST") && pf.splitYaesu.equals("ST")) split = c != '0';
                if (r.startsWith("FT") && !pf.splitYaesu.equals("ST")) { txEnB = c == '1'; split = txEnB != vfoB; }
            }
            if (pf.dosReceptores) { leerDosReceptores(r); if (avisando) mirarCambioDeLado(r); }   // 2.48; 2.65
            if (yaesu && dosVfo()) leerDeLosDos(r);       // 2.58
            if (r.startsWith("FB")) {
                java.util.regex.Matcher mt = java.util.regex.Pattern.compile("^FB(\\d{8,11});$").matcher(r);
                if (mt.find()) try {
                    long f = Long.parseLong(mt.group(1));
                    if (pf.dosReceptores && !split && (tx || recienPedidoTx())) { if (tx && vfoB) diceQueTransmiteEn(f); }      // 2.78
                    else { if (avisando && f != freqB && !pf.dosReceptores) pedirEstado(); freqB = f; }
                } catch (NumberFormatException ignored) { }
            }
            if (r.startsWith("FA")) {   // 2.25: para el split y el VFO B
                java.util.regex.Matcher mt = java.util.regex.Pattern.compile("^FA(\\d{8,11});$").matcher(r);
                if (mt.find()) try { long f = Long.parseLong(mt.group(1)); if (avisando && f != freqA && !pf.dosReceptores) pedirEstado(); freqA = f; if (pf.dosReceptores) { freq = f; lecturas++; } } catch (NumberFormatException ignored) { }
            }
            if (avisando && r.length() == 5 && r.startsWith("MD0") && modoYaesu(r.charAt(3)) != modo) pedirEstado();   // 2.47
            try { oyente.accept(r); } catch (Throwable ex) { System.err.println("[CAT directo] " + ex); }
        }
        mirarNovedad();
    }

    // ---------------- 2.49: barrer la banda con el medidor S ----------------
    /** Mientras barre, nadie más le pregunta ni le manda nada a la emisora. */
    private volatile boolean barriendo = false, dejarBarrido = false;
    private final Object medida = new Object();
    private int medidaS = -1;
    private String medidaAgc;

    boolean barriendo() { return barriendo || ocupada; }
    void pararBarrido() { dejarBarrido = true; }
    /** ¿Dice la señal por el cable? (las Yaesu de estado, no) */
    boolean puedeBarrer() { return fam != Familia.YAESU_ESTADO && !pf.ft847; }

    private void medido(int v) { synchronized (medida) { medidaS = v; medida.notifyAll(); } }
    private void medidaDelBarrido(String r) {
        if (r.startsWith("SM")) {
            String d = r.replaceAll("[^0-9]", "");
            if (yaesu && d.length() == 4) d = d.substring(1);   // SM0nnn
            else if (!yaesu && d.length() == 5) d = d.substring(1);   // SM0nnnn (TS-480, TS-590, TS-2000…)
            if (!d.isEmpty()) medido(Integer.parseInt(d));
        } else if (yaesu && r.startsWith("GT")) synchronized (medida) { medidaAgc = r; medida.notifyAll(); }
    }

    /** Lo que ha contestado, en unidades S: 0 a 9 y, de ahí para arriba, 1 por cada 10 dB. */
    private double unidadesS(int v) {
        return switch (fam) {
            case YAESU -> ControlEmisora.senalYaesu(v);
            case ICOM -> v <= 120 ? v * 9 / 120.0 : 9 + (v - 120) * 6 / 121.0;      // 0120 = S9, 0241 = S9+60
            case YAESU_817 -> v & 15;
            default -> {
                int tope = tipo.contains("TS-480") ? 20 : tipo.contains("TS-890") ? 70 : tipo.startsWith("K") ? 15 : 30;      // Elecraft (K2, K3, K4, KX): 0 a 15
                double x = v * 30.0 / tope;
                yield x <= 15 ? x * 9 / 15 : 9 + (x - 15) * 6 / 15;
            }
        };
    }

    interface PuntoBarrido { void es(int i, double s); }

    /**
     * Pasa por esas frecuencias apuntando la señal de cada una y vuelve a la de antes. Corre en el hilo que la llama.
     * Devuelve null si ha llegado al final o, si no, por qué se ha parado. Con el PTT pulsado se para y vuelve al soltarlo.
     */
    String barrer(long[] lista, PuntoBarrido punto) throws InterruptedException {
        if (tx) return "Está transmitiendo";
        final long antes = getInt("Freq");
        if (barriendo || antes <= 0) return "Ahora no se puede";
        dejarBarrido = false;
        barriendo = true;
        String agc = null;
        int fallos = 0;
        try {
            if (avisando && !yaesu) escribir("AI0;");   // 2.62: la TS-870 dice sola la señal: sin avisos, para que ninguna medida sea de la frecuencia de antes
            Thread.sleep(120);      // que acabe de contestar a lo de antes
            if (yaesu) agc = agcRapido();
            for (int i = 0; i < lista.length; i++) {
                if (dejarBarrido || parar) return "Parado";
                irPara(lista[i]);
                Thread.sleep(i == 0 ? 150 : switch (fam) { case YAESU, KENWOOD -> 32; default -> 45; });
                int v = medirS(i);
                if (tx) return "Has pulsado el PTT";
                if (v < 0) { if (++fallos >= 4) return "La emisora no dice la señal"; } else fallos = 0;
                punto.es(i, v < 0 ? Double.NaN : unidadesS(v));
            }
            return null;
        } finally {
            if (tx) {      // con el PTT pulsado no se mueve nada: al soltarlo
                final String a = agc;
                Thread t = new Thread(() -> { try { while (tx && !parar) Thread.sleep(60); Thread.sleep(80); volver(antes, a); } catch (Exception ignored) { } }, "VolverBarrido");
                t.setDaemon(true);
                t.start();
            } else volver(antes, agc);
            barriendo = false;
        }
    }

    private void volver(long hz, String agc) throws InterruptedException {
        for (int k = 0; k < 2; k++) { irPara(hz); Thread.sleep(40); }      // dos veces: que no se quede en otra
        if (avisando && !yaesu) escribir("AI2;");   // 2.62
        if (agc != null) escribir(agc);
        if (!binario) escribir(yaesu ? "IF;TX;" : "IF;");
        Thread.sleep(60);
    }
    private void irPara(long hz) {
        if (binario) { put("Freq", (int) hz); return; }
        try { alPuerto(ordenFrecuencia(fam == Familia.KENWOOD ? vfoB ? "FB" : "FA" : !pf.sondeoSplit || !vfoB ? "FA" : "FB", hz)); }
        catch (Exception e) { throw new IllegalStateException("no se puede escribir en el puerto de la emisora: " + e.getMessage()); }
    }

    /** El AGC, rápido mientras barre (con el lento, una señal fuerte tapa a las de al lado). Devuelve la orden para dejarlo como estaba. */
    private String agcRapido() throws InterruptedException {
        synchronized (medida) {
            medidaAgc = null;
            preguntaMedidor("GT0;");
            if (medidaAgc == null) medida.wait(250);
            if (medidaAgc == null || !medidaAgc.matches("GT0[2-6];")) return null;      // apagado, ya rápido o no se sabe: no se toca
            preguntaMedidor("GT01;");
            return medidaAgc.charAt(3) >= '4' ? "GT04;" : medidaAgc;      // 4, 5 y 6 = automático
        }
    }

    /** La señal en la frecuencia en la que está (-1 = no contesta). De paso mira si transmite. */
    private int medirS(int turno) throws InterruptedException {
        if (fam == Familia.YAESU_817) synchronized (cerrojoViejo) {
            if (turno % 6 == 5) {
                int t = unByte(0xF7);
                if (t >= 0) tx = pf.txLectura == 1 ? t != 0xFF : (t & 0x80) == 0;
            }
            int r = unByte(0xE7);
            return r < 0 ? -1 : r & 15;
        }
        for (int k = 0; k < 2; k++) synchronized (medida) {
            medidaS = -1;
            if (fam == Familia.ICOM) { civ(0x15, 0x02); if (pf.leeTxIcom && turno % 5 == 4) civ(0x1C, 0x00); }
            else if (yaesu) preguntaMedidor((pf.dosReceptores && vfoB ? "SM1;" : "SM0;") + "TX;");
            else preguntaMedidor((tipo.contains("TS-870") || tipo.contains("TS-570") || tipo.contains("TS-850") || tipo.contains("TS-450") || tipo.contains("TS-690") || tipo.contains("TS-50") || tipo.contains("TS-440") || tipo.startsWith("K") ? "SM;" : "SM0;")
                    + (turno % 4 == 3 ? pf.txPorTq ? "TQ;" : "IF;" : ""));
            for (long fin = System.currentTimeMillis() + 220; medidaS < 0; ) {
                long q = fin - System.currentTimeMillis();
                if (q <= 0) break;
                medida.wait(q);
            }
            if (medidaS >= 0) return medidaS;
        }
        return -1;
    }

    // ---------------- 2.47: el dial, al instante ----------------
    /** false = no se le pide a la emisora que avise sola (config.properties: CAT_AVISOS=NO, por si alguna diera problemas). */
    static volatile boolean AVISOS = true;

    /** Yaesu modernas que avisan solas de lo que cambia (orden AI1 de sus manuales): se ve la frecuencia en cuanto se mueve el dial. */
    static boolean avisaSola(String m) {
        return m != null && (m.contains("FT-891") || m.contains("991") || m.contains("FT-710") || m.contains("FTDX10")   // FTDX10 incluye FTDX101
                || m.contains("FTX-1"));   // 2.65: comprobado con la lectura de una de verdad (29-dic-2026): avisa de casi todo
    }

    /** 2.62: Kenwood TS-870 (orden AI2, comprobada con la de Javier el 28-dic-2026): avisa de cada mando y de cada tecla que se toca, y también de la señal. */
    static boolean avisaKenwood(String m) { return m != null && m.contains("TS-870"); }

    /** ¿Ha cambiado de verdad? También se le pregunta por estas cosas de vez en cuando (y «FR0;» o «MD1;» llegan entonces sin que haya cambiado nada). */
    private final java.util.Map<String, Character> ultimoEstado = new java.util.concurrent.ConcurrentHashMap<>();
    private boolean avisoDeEstado(String r) {
        String k = r.substring(0, 2);
        if (!java.util.Set.of("MD", "FR", "FT", "RT", "XT").contains(k)) return false;
        Character antes = ultimoEstado.put(k, r.charAt(2));
        return antes == null || antes != r.charAt(2);
    }

    private volatile boolean avisando = false;
    private volatile int velocidad = 0;
    private volatile long movidoMs = 0;          // cuándo cambió la frecuencia por última vez
    private final Object novedad = new Object();
    private boolean hayNovedad = false;
    private long huella = 0, ultimaFreq = 0;

    /** ¿Ha cambiado algo de lo que se ve (frecuencia, modo, VFO, SPLIT o RIT)? Si es así, despierta a quien lo enseña. */
    private void mirarNovedad() {
        synchronized (novedad) {
            long f = pf.dosReceptores ? freq + freqB : freq;   // 2.48: con dos receptores, también si se mueve el dial del otro
            if (f != ultimaFreq) { ultimaFreq = f; movidoMs = System.currentTimeMillis(); }
            long h = java.util.Objects.hash(freq, modo, vfoB, split, rit, xit, ritOffset, split ? freqA + freqB : 0L);
            if (pf.dosReceptores) h = java.util.Objects.hash(h, freqA, freqB, modoA, modoB, doble, ritB, xitB, ritOffsetB);   // 2.48
            if (h == huella) return;
            huella = h;
            hayNovedad = true;
            novedad.notifyAll();
        }
    }

    /** Al avisar, unas emisoras dicen el estado entero («IF…») y otras solo lo que ha cambiado («FA…», «MD0…»): entonces se le pide el estado enseguida. */
    private volatile long estadoPedidoMs = 0;
    private void pedirEstado() {
        long t = System.currentTimeMillis();
        if (barriendo) return;   // 2.49: la frecuencia la está moviendo el barrido
        movidoMs = t;
        if (t - estadoPedidoMs < 40) return;
        estadoPedidoMs = t;
        try { alPuerto("IF;"); } catch (Exception ignored) { }
    }

    /** 2.49: la frecuencia y el modo, sin esperar a que toque preguntarlos. */
    void preguntarYa() {
        if (barriendo) return;
        try {
            if (fam == Familia.ICOM) { escribirBytes(tramaCiv(pf.civ, 0x03)); Thread.sleep(25); escribirBytes(tramaCiv(pf.civ, 0x04)); }
            else if (!binario) alPuerto("IF;");
        } catch (Exception ignored) { }
    }

    /** Espera a que la emisora diga algo nuevo, como mucho «ms». Devuelve true si hay algo nuevo que enseñar. */
    boolean esperarNovedad(long ms) throws InterruptedException {
        synchronized (novedad) {
            if (!hayNovedad) novedad.wait(ms);
            boolean si = hayNovedad;
            hayNovedad = false;
            return si;
        }
    }

    /** Cada cuánto se le pregunta: 4 veces por segundo. Mientras se mueve el dial, más deprisa si el cable da para ello. */
    private long pausaSondeo() {
        if (System.currentTimeMillis() - movidoMs > 1500) return 250;
        if (fam == Familia.KENWOOD) return velocidad >= 38400 ? 110 : 250;
        return velocidad >= 19200 ? 80 : velocidad >= 9600 ? 130 : 250;
    }

    private void recibirBytes(byte[] b) {
        if (fam != Familia.ICOM) {
            synchronized (bytes) {
                bytes.write(b, 0, b.length);
                if (bytes.size() > 4000) bytes.reset();
                bytes.notifyAll();
            }
            CharlaEmisora.contestado(b);   // 2.52
            return;
        }
        // Icom: se juntan los bytes hasta tener tramas completas (FE FE … FD)
        java.util.List<byte[]> tramas;
        synchronized (bytes) {
            bytes.write(b, 0, b.length);
            byte[] todo = bytes.toByteArray();
            int[] usados = {0};
            tramas = tramasCiv(todo, usados);
            bytes.reset();
            if (usados[0] < todo.length && todo.length - usados[0] < 2000) bytes.write(todo, usados[0], todo.length - usados[0]);
        }
        for (byte[] t : tramas) {
            if ((t[3] & 0xFF) != 0xE0 && (t[4] & 0xFF) != 0x27) CharlaEmisora.contestado(t);   // 2.52: ni el eco del cable ni el espectro
            leerCiv(t);
        }
        mirarNovedad();
    }

    /** Separa las tramas CI-V (FE FE a de orden … FD). En «usados» deja hasta dónde se ha leído. */
    private static java.util.List<byte[]> tramasCiv(byte[] s, int[] usados) {
        java.util.List<byte[]> l = new java.util.ArrayList<>();
        int i = 0, fin = 0;
        while (i < s.length - 1) {
            if ((s[i] & 0xFF) == 0xFE && (s[i + 1] & 0xFF) == 0xFE) {
                int j = i + 2;
                while (j < s.length && (s[j] & 0xFF) == 0xFE) j++;   // a veces llegan más FE de la cuenta
                int k = j;
                while (k < s.length && (s[k] & 0xFF) != 0xFD) k++;
                if (k >= s.length) break;   // trama a medias: se espera al resto
                int largo = k - j;          // a, de, orden, datos
                if (largo >= 3) {
                    byte[] t = new byte[largo + 3];
                    t[0] = (byte) 0xFE; t[1] = (byte) 0xFE;
                    System.arraycopy(s, j, t, 2, largo + 1);
                    l.add(t);
                }
                i = k + 1;
                fin = i;
            } else {
                i++;
                fin = i;
            }
        }
        if (usados != null) usados[0] = Math.min(fin, s.length);
        return l;
    }

    // ---------------- 2.49: una Icom con la dirección CI-V cambiada en su menú se encuentra sola ----------------
    private volatile boolean suyaContesta = false;
    private int vueltasSinElla = 0, civFabrica = 0;
    private java.util.function.IntConsumer alHallarCiv;

    /**
     * Contesta una desde otra dirección, y la nuestra no dice nada. «quien»: lo que ha dicho de sí misma (su número es la dirección de fábrica de su modelo,
     * aunque se haya cambiado); -1 = es de las antiguas, que no lo saben decir. Si es la que se busca, se queda con esa dirección; si es otra emisora, no (false).
     */
    private boolean otraDireccion(int de, int quien) {
        if (vueltasSinElla < 1) return false;
        boolean esElla = quien == civFabrica || tipo.startsWith("G90") || tipo.startsWith("X") || quien == -1 && !direccionesCiv(false).contains(de);
        ControlEmisora.registroCat(String.format("CI-V: no contesta en %02Xh; contesta en %02Xh (%s)%s", pf.civ, de, quien < 0 ? "no dice cuál es" : String.format("dice que es %02Xh", quien), esElla ? ": se usa esa" : ": es otra emisora"));
        if (!esElla) { vueltasSinElla = -30; return false; }      // no se apunta en cada vuelta
        pf.civ = de;
        suyaContesta = true;
        if (alHallarCiv != null) alHallarCiv.accept(de);
        return true;
    }

    /** Las direcciones de fábrica de todas las que se conocen (o solo las de las antiguas). */
    static java.util.List<Integer> direccionesCiv(boolean soloAntiguas) {
        java.util.List<Integer> l = new java.util.ArrayList<>();
        for (Object[] f : ICOM) if (!l.contains((Integer) f[1]) && !(soloAntiguas && (Boolean) f[3])) l.add((Integer) f[1]);
        return l;
    }
    /** El modelo de Icom que lleva de fábrica esa dirección (null = no se conoce). En las que comparten número con una Xiegu, la Icom. */
    static String modeloPorCiv(int dir) {
        for (Object[] f : ICOM) if ((Integer) f[1] == dir && !((String) f[0]).matches("G90|X\\d.*")) return "Icom " + f[0];
        return null;
    }

    private void leerCiv(byte[] t) {
        int a = t[2] & 0xFF, de = t[3] & 0xFF, cmd = t[4] & 0xFF;
        if (de == 0xE0) return;              // es lo que hemos mandado nosotros (eco del cable CI-V)
        if (a != 0xE0 && a != 0x00) return;  // no es para el ordenador
        if (de == pf.civ) { if (a == 0xE0) suyaContesta = true; }
        else if (suyaContesta) return;       // 2.49: hay otra emisora en el mismo cable
        else if (a == 0xE0 && !otraDireccion(de, cmd == 0x19 ? t[t.length - 2] & 0xFF : -1)) return;
        ultimaRespuestaMs = System.currentTimeMillis();
        int datos = t.length - 6;            // FE FE a de orden [datos] FD
        try {
            if ((cmd == 0x03 || cmd == 0x00) && datos >= 4) {
                long f = bcdAlReves(t, 5, datos);
                if (f > 0) { freq = f; lecturas++; }
            } else if ((cmd == 0x04 || cmd == 0x01) && datos >= 1) {
                int m = modoIcom(t[5] & 0xFF);
                if (m != 0) modo = m;
            } else if (cmd == 0x1C && datos >= 2 && (t[5] & 0xFF) == 0x00) {
                tx = (t[6] & 0xFF) != 0;
            }
            else if (cmd == 0x15 && datos >= 3 && (t[5] & 0xFF) == 0x02 && barriendo)   // 2.49: medidor S (0000 a 0255)
                medido(((t[6] >> 4 & 15) * 10 + (t[6] & 15)) * 100 + (t[7] >> 4 & 15) * 10 + (t[7] & 15));
            else if (cmd == 0x27 && datos >= 4 && (t[5] & 0xFF) == 0x00) EspectroIcom.trama(t);   // 2.24: espectro para la cascada
        } catch (RuntimeException ignored) { }
    }

    private void leerIf(String r) {
        try {
            if (yaesu) {
                // Yaesu: IF + memoria(3) + frecuencia(8 o 9) + clarifier(±4) + RX clar + TX clar + modo + …
                // Las de 8 cifras contestan 27 caracteres y las de 9, 28 (como lo hace Hamlib).
                // La FTX-1 contesta 30: su memoria tiene 5 cifras, así que todo va 2 sitios más a la derecha.
                int n = r.length() == 27 ? 8 : 9;
                int ini = r.length() == 30 ? 7 : 5;
                if (r.length() < ini + 8 + n) return;
                cifras = n;
                freq = Long.parseLong(r.substring(ini, ini + n));
                lecturas++;
                ritOffset = Integer.parseInt(r.substring(ini + n, ini + 5 + n).replace("+", ""));
                rit = r.charAt(ini + 5 + n) == '1';
                xit = r.charAt(ini + 6 + n) == '1';
                enRtty = "69".indexOf(r.charAt(ini + 7 + n)) >= 0;   // 2.51
                int m = modoYaesu(r.charAt(ini + 7 + n));
                if (m != 0) modo = m;
                if (pf.dosReceptores) {   // IF habla siempre de MAIN
                    modoA = m;   // 2.48
                    if (r.length() == 30) { memA = r.charAt(24) != '0'; freqA = freq; letraA = r.charAt(23); }   // 2.65
                }
            } else {
                // Kenwood: IF + frecuencia(11) + paso(5) + RIT/XIT(±4) + RIT + XIT + banco + memoria(2) + TX + modo + VFO + scan + split
                if (r.length() < 34) return;
                freq = Long.parseLong(r.substring(2, 13));
                ritOffset = Integer.parseInt(r.substring(18, 23).replace("+", "").trim());
                rit = r.charAt(23) == '1';
                xit = r.charAt(24) == '1';
                if (!pf.txPorTq) tx = r.charAt(28) == '1';
                int m = modoKenwood(r.charAt(29));
                if (m != 0) modo = m;
                vfoB = r.charAt(30) == '1';
                enMemoria = r.charAt(30) == '2';   // 2.62
                split = r.charAt(32) == '1';
                if (!tx && r.charAt(30) == '0') freqA = freq;   // 2.46: así la del otro VFO está siempre al día
                else if (!tx && vfoB) freqB = freq;
            }
        } catch (RuntimeException ignored) { }
    }

    // ------------------------------------------------------------------ 2.67: satélites: se escucha en una banda y se transmite en otra, corrigiendo las dos
    /** Cómo lo hace cada emisora (EN PRUEBAS: con los manuales y Hamlib, sin una delante). Las que no salen aquí no tienen 2 m y 70 cm, o no se sabe hacer por el cable. */
    enum DosBandas {
        /** FTX-1: los dos receptores encendidos; se escucha en MAIN y se transmite por SUB. Su SPLIT no: con él puesto no deja mover SUB (Hamlib, ftx1_vfo.c). */
        FTX1,
        /** FT-991 y 991A: VFO A y B, con SPLIT. */
        FT991,
        /** FT-817, 818, 857 y 897: igual, pero para tocar el B hay que pasar un momento a él, y mientras no se oye: se toca lo menos posible. */
        TODO_MODO,
        /** IC-705, 7100, 7000 y 706MKIIG: VFO A y B, con SPLIT. */
        ICOM,
        /** IC-9700 y 9100: su modo satélite (MAIN escucha y SUB transmite). Recibe mientras transmite. */
        ICOM_SAT,
        /** 2.68: cualquier otra que llegue: solo para escuchar, con la frecuencia y el modo de siempre. */
        SOLO_OIR
    }
    /** 2.68: ¿recibe esa emisora en 2 m, o en 70 cm? */
    static boolean oye(String m, long hz) {
        if (m == null || !admite(m)) return false;
        for (String x : new String[]{"FTX-1", "FT-991", "FT-817", "FT-857", "FT-897", "FT-847", "FT-100 ", "TS-2000", "TS-790", "IC-705", "IC-7100", "IC-7000", "IC-706MKIIG", "IC-9700", "IC-9100", "IC-905",
                "IC-910", "IC-820", "IC-821", "IC-970"}) if (m.contains(x)) return true;
        for (String x : hz < 200_000_000 ? new String[]{"IC-746", "IC-7400", "IC-706", "IC-271", "IC-275"} : new String[]{"IC-471", "IC-475"}) if (m.contains(x)) return true;
        return false;
    }
    /** 2.68: para los que solo se escuchan no hacen falta dos bandas: vale cualquiera que llegue a esa frecuencia. */
    static DosBandas paraOir(String m) { DosBandas d = dosBandas(m); return d != null || m == null || !admite(m) ? d : DosBandas.SOLO_OIR; }
    static DosBandas dosBandas(String m) {
        if (m == null || !admite(m)) return null;
        if (m.contains("FTX-1")) return DosBandas.FTX1;
        if (m.contains("FT-991")) return DosBandas.FT991;
        if (todoModo(m)) return DosBandas.TODO_MODO;
        if (m.contains("IC-9700") || m.contains("IC-9100")) return DosBandas.ICOM_SAT;
        for (String x : new String[]{"IC-705", "IC-7100", "IC-7000", "IC-706MKIIG"}) if (m.contains(x)) return DosBandas.ICOM;
        return null;
    }
    /** Para cambiar la frecuencia de subida, ¿hay que dejar de escuchar un momento? */
    static boolean subidaCorta(String m) { DosBandas d = dosBandas(m); return d == DosBandas.TODO_MODO || d == DosBandas.ICOM && !m.contains("IC-705"); }

    /** Cómo estaba antes de seguir al satélite, para dejarla igual. */
    private record AntesSat(DosBandas como, long hzA, String modoA, long hzB, String modoB, boolean enB, boolean split, boolean doble) {
        AntesSat conOtro(long hz, int m) { return new AntesSat(como, hzA, modoA, hz, "" + m, enB, split, doble); }
    }
    private volatile AntesSat antesSat;
    private boolean tonoPuesto = false, bandasCambiadas = false;
    /** Mientras se sigue a un satélite: ¿ha mandado otra parte del programa (una banda, una memoria, A/B…) que se vaya a otra frecuencia o a otro VFO? */
    private volatile boolean satAjeno = false, satPropio = false;
    boolean satAjeno() { return satAjeno; }
    /** Entonces se deja de seguir al satélite antes de hacerlo: así lo que ha pedido se hace en el VFO de siempre. */
    private void miraSiEsAjeno(boolean mueve) {
        if (!mueve || antesSat == null || satPropio) return;
        satAjeno = true;
        boolean ftx1 = antesSat.como == DosBandas.FTX1;
        satPropio = true;
        try { if (satDejar(false) && ftx1) vfoB = false; } finally { satPropio = false; }
    }
    boolean enSatelite() { return antesSat != null; }
    /** El dial con el que se escucha. */
    long satEscucha() { return freq; }

    private static final int[] CTCSS = YaesuTodoModo.CTCSS;
    private static int numeroDeTono(double hz) { return hz <= 0 ? -1 : java.util.Arrays.binarySearch(CTCSS, (int) Math.round(hz * 10)); }
    private static void unRato(int ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }

    /** Deja la emisora lista: escucha en «rx» y transmite en «tx», cada una con su modo, y con el subtono (0 = sin él) solo al transmitir. En el hilo del CAT. */
    void satPreparar(DosBandas d, long rx, int modoRx, long tx, int modoTx, double tono) {
        satAjeno = false;
        satPropio = true;
        try { satSoloOir = tx <= 0; if (satSoloOir) prepararParaOir(d, rx, modoRx); else preparar(d, rx, modoRx, tx, modoTx, tono); } finally { satPropio = false; }
    }

    // 2.68: los que solo se escuchan: se queda en el VFO en el que esté, sin SPLIT ni subtono, y el otro no se toca
    private volatile boolean satSoloOir = false;
    private void prepararParaOir(DosBandas d, long rx, int modoRx) {
        boolean fm = modoRx == PM_FM;
        if (d == DosBandas.FTX1) antesSat = new AntesSat(d, freq, "MD0" + letraA + ";", 0, "MD1 ;", vfoB, split, doble);
        else antesSat = new AntesSat(d, freq, "" + modo, 0, "0", vfoB, split, false);
        switch (d) {
            case FTX1 -> {      // en MAIN, que es el que se lleva
                salirDeMemoriaFtx1(false);
                escribir("ST0;" + (vfoB ? "VS0;" : ""));
                escribir(ordenFrecuencia("FA", rx) + ordenModo(modoRx) + (fm ? "CT00;" : "") + ordenFrecuencia("FA", rx));
                repasar = true;
                return;      // la frecuencia y el modo los dice ella
            }
            case FT991 -> escribir("FT2;" + ordenFrecuencia("FA", rx) + ordenModo(modoRx) + (fm ? "CT00;" : "") + ordenFrecuencia("FA", rx));
            case TODO_MODO -> { synchronized (cerrojoViejo) { put("Split", PM_SPLITOFF); put("Freq", (int) rx); put("Mode", modoRx); if (fm) ordenTodoModo(0x8A, 0, 0, 0, 0x0A); } }
            case ICOM, ICOM_SAT -> {
                if (d == DosBandas.ICOM_SAT) {
                    antesSat = civLeerOtro(antesSat, 0xD1, 0xD0);
                    bandasCambiadas = antesSat.hzB > 0 && ClustersDX.banda(antesSat.hzB).equals(ClustersDX.banda(rx));      // MAIN y SUB no pueden estar en la misma banda
                    if (bandasCambiadas) { civ(0x07, 0xB0); unRato(200); }
                } else if (split) { civ(0x0F, 0x00); unRato(60); split = false; }
                civFrecuencia(new int[]{0x05}, rx);
                unRato(60);
                civ(0x06, modoIcomDe(modoRx));
                unRato(60);
                if (fm) { civ(0x16, 0x42, 0x00); unRato(60); }
            }
            case SOLO_OIR -> { if (split) put("Split", PM_SPLITOFF); put("Freq", (int) rx); put("Mode", modoRx); }
        }
        freq = rx;
        modo = modoRx;
    }
    /** Y como estaba. «volver» = false: se ha ido él a otra frecuencia y se queda en ella. */
    private void dejarDeOir(AntesSat a, boolean volver) {
        if (!volver || a.hzA <= 0) return;
        if (a.como == DosBandas.FTX1) {
            escribir(ordenFrecuencia("FA", a.hzA) + (a.modoA.charAt(3) > ' ' ? a.modoA + ordenFrecuencia("FA", a.hzA) : "") + (a.enB ? "VS1;" : "") + (a.split ? "ST1;" : ""));
            repasar = true;
            return;
        }
        int m = Integer.parseInt(a.modoA), mb = Integer.parseInt(a.modoB);
        switch (a.como) {
            case FT991 -> escribir(ordenFrecuencia("FA", a.hzA) + (m != 0 ? ordenModo(m) + ordenFrecuencia("FA", a.hzA) : "") + (a.split ? "FT3;" : ""));
            case ICOM, ICOM_SAT -> {
                if (bandasCambiadas) {      // cada una a su banda de antes
                    civ(0x07, 0xB0);
                    unRato(200);
                    civ(0x07, 0xD1);
                    unRato(60);
                    civFrecuencia(new int[]{0x05}, a.hzB);
                    unRato(60);
                    if (mb != 0 && modoIcomDe(mb) >= 0) { civ(0x06, modoIcomDe(mb)); unRato(60); }
                    civ(0x07, 0xD0);
                    unRato(60);
                }
                civFrecuencia(new int[]{0x05}, a.hzA);
                unRato(60);
                if (m != 0 && modoIcomDe(m) >= 0) { civ(0x06, modoIcomDe(m)); unRato(60); }
                if (a.split) { civ(0x0F, 0x01); split = true; }
            }
            default -> { synchronized (cerrojoViejo) { put("Freq", (int) a.hzA); if (m != 0) put("Mode", m); if (a.split) put("Split", PM_SPLITON); } }
        }
    }
    private void preparar(DosBandas d, long rx, int modoRx, long tx, int modoTx, double tono) {
        int nt = numeroDeTono(tono);
        boolean rxFm = modoRx == PM_FM, txFm = modoTx == PM_FM;
        boolean primera = antesSat == null;
        if (primera) antesSat = switch (d) {
            case FTX1 -> new AntesSat(d, freq, "MD0" + letraA + ";", freqB, "MD1" + letraB + ";", vfoB, split, doble);
            case FT991 -> new AntesSat(d, freq, "" + modo, otraHz, "" + otroModo, false, split, false);
            default -> new AntesSat(d, freq, "" + modo, otraHz817(), "" + otroModo817(), vfoB, split, false);
        };
        tonoPuesto = nt >= 0 && txFm;
        switch (d) {
            case FTX1 -> {
                salirDeMemoriaFtx1(false);
                salirDeMemoriaFtx1(true);
                escribir("ST0;FR00;");
                escribir(ordenFrecuencia("FA", rx) + ordenModo(modoRx) + (rxFm ? "CT00;" : "") + ordenFrecuencia("FA", rx));
                escribir(ordenFrecuencia("FB", tx) + "MD1" + ordenModo(modoTx).substring(3) + (txFm ? tonoPuesto ? String.format("CN10%03d;CT11;", nt) : "CT10;" : "") + ordenFrecuencia("FB", tx));
                escribir("FT1;");
                repasar = true;
            }
            case FT991 -> {      // lo de transmitir se pone en el A y se pasa al B con A↔B: es la única forma de darle su modo y su subtono
                escribir("FT2;" + ordenFrecuencia("FA", tx) + ordenModo(modoTx) + (txFm ? tonoPuesto ? String.format("CN00%03d;CT02;", nt) : "CT00;" : "") + ordenFrecuencia("FA", tx));
                unRato(120);
                escribir("SV;");
                unRato(120);
                escribir(ordenFrecuencia("FA", rx) + ordenModo(modoRx) + (rxFm ? "CT00;" : "") + ordenFrecuencia("FA", rx));
                escribir("FT3;");
                freq = rx; otraHz = tx; modo = modoRx; otroModo = modoTx;
            }
            case TODO_MODO -> {
                synchronized (cerrojoViejo) {      // que nadie le pregunte la frecuencia mientras está en el otro VFO
                    put("Split", PM_SPLITOFF);
                    if (primera && !antesSat.enB) {      // cómo está el otro VFO, para dejarlo luego igual: solo se sabe pasando a él
                        long hz = freq;
                        int m = modo;
                        put("Vfo", PM_VFOB);
                        freq = 0;
                        try { preguntar817(false); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                        antesSat = antesSat.conOtro(freq, modo);
                        freq = hz;
                        modo = m;
                    }
                    put("Vfo", PM_VFOB);
                    put("Freq", (int) tx);
                    put("Mode", modoTx);
                    if (txFm) {
                        if (tonoPuesto) { int c = CTCSS[nt], a = dosCifras(c / 100), b = dosCifras(c % 100); ordenTodoModo(a, b, a, b, 0x0B); }
                        ordenTodoModo(tonoPuesto ? 0x4A : 0x8A, 0, 0, 0, 0x0A);
                    }
                    put("Vfo", PM_VFOA);
                    put("Freq", (int) rx);
                    put("Mode", modoRx);
                    if (rxFm) ordenTodoModo(0x8A, 0, 0, 0, 0x0A);
                    put("Split", PM_SPLITON);
                    freq = rx;
                    modo = modoRx;
                }
            }
            case ICOM, ICOM_SAT -> {
                boolean sat = d == DosBandas.ICOM_SAT;
                int uno = sat ? 0xD0 : 0x00, dosV = sat ? 0xD1 : 0x01;
                if (sat) {
                    if (primera) antesSat = civLeerOtro(antesSat, 0xD1, 0xD0);
                    civ(0x16, 0x5A, 0x01);
                    unRato(200);
                    boolean cambia = ClustersDX.banda(freq).equals(ClustersDX.banda(tx));
                    if (cambia) { civ(0x07, 0xB0); unRato(200); }      // MAIN y SUB no pueden estar en la misma banda: se cambian entre sí
                    if (primera) bandasCambiadas = cambia;
                } else {
                    civ(0x0F, 0x00);
                    unRato(60);
                    if (primera) antesSat = civLeerOtro(antesSat, 0x01, 0x00);
                }
                unRato(60);
                civIr(dosV, tx, modoTx, tonoPuesto ? CTCSS[nt] : 0);
                civIr(uno, rx, modoRx, 0);
                if (!sat) { civ(0x0F, 0x01); split = true; }
                vfoB = false;
                freq = rx;
                modo = modoRx;
            }
        }
    }
    private void civFrecuencia(int[] delante, long hz) {
        byte[] f = bcdLsb(hz, 5);
        int[] d = java.util.Arrays.copyOf(delante, delante.length + 5);
        for (int i = 0; i < 5; i++) d[delante.length + i] = f[i] & 0xFF;
        civ(d);
    }
    /** Cómo está el otro VFO, para dejarlo luego igual: se pasa a él, se le pregunta y se vuelve. */
    private AntesSat civLeerOtro(AntesSat a, int otro, int este) {
        long hz = freq;
        int m = modo;
        civ(0x07, otro);
        unRato(80);
        freq = 0;
        civ(0x03);
        for (int i = 0; i < 12 && freq == 0; i++) unRato(40);
        long h = freq;
        civ(0x04);
        unRato(160);
        AntesSat b = a.conOtro(h == hz ? 0 : h, modo);
        civ(0x07, este);
        unRato(80);
        freq = hz;
        modo = m;
        return b;
    }
    private void civIr(int vfo, long hz, int m, int tono) {
        civ(0x07, vfo);
        unRato(60);
        civFrecuencia(new int[]{0x05}, hz);
        unRato(60);
        civ(0x06, modoIcomDe(m));
        unRato(60);
        if (m != PM_FM) return;
        if (tono > 0) { civ(0x1B, 0x00, 0x00, dosCifras(tono / 100), dosCifras(tono % 100)); unRato(60); }
        civ(0x16, 0x42, tono > 0 ? 0x01 : 0x00);
        unRato(60);
    }

    /** Solo la frecuencia de subida, sin tocar lo que se escucha. En el hilo del CAT y nunca transmitiendo. */
    void satSubida(long hz) {
        AntesSat a = antesSat;
        if (a == null || tx) return;
        satPropio = true;
        try { subida(a, hz); } finally { satPropio = false; }
    }
    private void subida(AntesSat a, long hz) {
        switch (a.como) {
            case FTX1, FT991 -> { escribir(ordenFrecuencia("FB", hz)); otraHz = a.como == DosBandas.FT991 ? hz : otraHz; }
            case TODO_MODO -> { synchronized (cerrojoViejo) { put("FreqB", (int) hz); } }
            case ICOM -> {
                if (tipo.contains("IC-705")) civFrecuencia(new int[]{0x25, 0x01}, hz);      // la del VFO que no se usa
                else { civ(0x07, 0x01); unRato(40); civFrecuencia(new int[]{0x05}, hz); unRato(40); civ(0x07, 0x00); }
            }
            case ICOM_SAT -> { civ(0x07, 0xD1); unRato(30); civFrecuencia(new int[]{0x05}, hz); unRato(30); civ(0x07, 0xD0); }
        }
    }
    /** Las veces que la emisora ha dicho en qué frecuencia escucha. */
    private volatile int lecturas = 0;
    /**
     * Solo la de bajada, la que se escucha. Justo antes se le pregunta dónde está: si ya no es «dial», es que él acaba de moverlo o de cambiar de banda,
     * y no se le quita (false).
     */
    boolean satBajada(long hz, long dial) {
        AntesSat a = antesSat;
        if (a == null || tx && a.como != DosBandas.ICOM_SAT) return false;
        int n = lecturas;
        switch (a.como) {
            case FTX1 -> escribir("FA;");
            case FT991 -> escribir("IF;");
            case TODO_MODO -> { try { preguntar817(false); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
            case SOLO_OIR -> n = lecturas - 1;      // esta ya la dice sola cada poco
            default -> civ(0x03);
        }
        for (int i = 0; i < 20 && lecturas == n; i++) unRato(10);
        if (freq != dial) return false;
        switch (a.como) {
            case FTX1, FT991 -> escribir(ordenFrecuencia("FA", hz));
            case TODO_MODO, SOLO_OIR -> { satPropio = true; try { put("Freq", (int) hz); } finally { satPropio = false; } }
            default -> civFrecuencia(new int[]{0x05}, hz);
        }
        return true;
    }

    /** Se acaba: sin SPLIT ni subtono, y con las frecuencias y los modos que tenía. «volver» = false: se queda donde está escuchando (es que se ha ido él a otra frecuencia). */
    boolean satDejar(boolean volver) {
        AntesSat a = antesSat;
        if (a == null) return true;
        if (tx) return false;      // transmitiendo no se le manda nada: se vuelve a probar luego
        antesSat = null;
        if (satSoloOir) {
            satSoloOir = false;
            dejarDeOir(a, volver);
            bandasCambiadas = false;
            return true;
        }
        if (!volver) a = new AntesSat(a.como, 0, a.modoA, a.hzB, a.modoB, false, false, a.doble);
        int ma = a.como == DosBandas.FTX1 ? 0 : Integer.parseInt(a.modoA), mb = a.como == DosBandas.FTX1 ? 0 : Integer.parseInt(a.modoB);
        switch (a.como) {
            case FTX1 -> {
                boolean sabeA = a.modoA.charAt(3) > ' ', sabeB = a.modoB.charAt(3) > ' ';
                if (tonoPuesto) escribir("CT10;");
                escribir(a.enB ? "FT1;" : "FT0;");
                if (a.hzA > 0) escribir(ordenFrecuencia("FA", a.hzA) + (sabeA ? a.modoA + ordenFrecuencia("FA", a.hzA) : ""));
                if (a.hzB > 0) escribir(ordenFrecuencia("FB", a.hzB) + (sabeB ? a.modoB + ordenFrecuencia("FB", a.hzB) : ""));
                escribir((a.doble ? "FR00;" : "FR01;") + (a.split ? "ST1;" : ""));
                repasar = true;
            }
            case FT991 -> {
                escribir("FT2;SV;" + (tonoPuesto ? "CT00;" : ""));
                unRato(120);
                if (a.hzB > 0) escribir(ordenFrecuencia("FA", a.hzB) + (mb != 0 ? ordenModo(mb) + ordenFrecuencia("FA", a.hzB) : ""));
                unRato(120);
                escribir("SV;");
                unRato(120);
                if (a.hzA > 0) escribir(ordenFrecuencia("FA", a.hzA) + (ma != 0 ? ordenModo(ma) + ordenFrecuencia("FA", a.hzA) : ""));
                if (a.split) escribir("FT3;");
            }
            case TODO_MODO -> {
                synchronized (cerrojoViejo) {
                    put("Split", PM_SPLITOFF);
                    put("Vfo", PM_VFOB);
                    if (tonoPuesto) ordenTodoModo(0x8A, 0, 0, 0, 0x0A);
                    if (a.hzB > 0 && !a.enB || a.enB && a.hzA > 0) { put("Freq", (int) (a.enB ? a.hzA : a.hzB)); int m = a.enB ? ma : mb; if (m != 0) put("Mode", m); }
                    put("Vfo", PM_VFOA);
                    long h = a.enB ? a.hzB : a.hzA;
                    int m = a.enB ? mb : ma;
                    if (h > 0) { put("Freq", (int) h); if (m != 0) put("Mode", m); }
                    if (a.enB) put("Vfo", PM_VFOB);
                    if (a.split) put("Split", PM_SPLITON);
                }
            }
            case ICOM, ICOM_SAT -> {
                boolean sat = a.como == DosBandas.ICOM_SAT;
                int uno = sat ? 0xD0 : 0x00, dosV = sat ? 0xD1 : 0x01;
                civ(0x07, dosV);
                unRato(60);
                if (tonoPuesto) { civ(0x16, 0x42, 0x00); unRato(60); }
                if (sat) {
                    civ(0x16, 0x5A, 0x00);
                    unRato(200);
                    if (bandasCambiadas && a.hzA > 0) { civ(0x07, 0xB0); unRato(200); }      // cada una a su banda de antes
                    civ(0x07, dosV);
                    unRato(60);
                }
                if (a.hzB > 0 && (!sat || a.hzA > 0)) { civFrecuencia(new int[]{0x05}, a.hzB); unRato(60); if (mb != 0 && modoIcomDe(mb) >= 0) { civ(0x06, modoIcomDe(mb)); unRato(60); } }
                civ(0x07, uno);
                unRato(60);
                if (a.hzA > 0) { civFrecuencia(new int[]{0x05}, a.hzA); unRato(60); if (ma != 0 && modoIcomDe(ma) >= 0) { civ(0x06, modoIcomDe(ma)); unRato(60); } }
                if (!sat) { civ(0x0F, a.split ? 0x01 : 0x00); split = a.split; }
                bandasCambiadas = false;
            }
        }
        tonoPuesto = false;
        return true;
    }

    // ------------------------------------------------------------------ 2.58: DIGITALES con los dos VFO a la vez (FTX-1 y FTDX101)
    /** La ventana DIGITALES está escuchando los dos: se pregunta de más quién transmite y qué receptores están encendidos. */
    volatile boolean vigilaDos = false;
    private volatile String fr = "";              // lo último que ha dicho FR: «00» = los dos encendidos
    private volatile char ladoTx = 0;             // FTDX101: '0' transmite MAIN, '1' SUB (orden FT)
    private volatile long vsMs = 0, ftMs = 0;     // cuándo se ha leído cada cosa; 0 = falta leerla después de cambiar
    private boolean es101() { return tipo.contains("FTDX101"); }
    /** ¿Tiene dos receptores que mandan su sonido por separado (A izquierda, B derecha)? */
    boolean dosVfo() { return pf.dosReceptores || es101(); }
    boolean enB() { return vfoB; }
    long hzVfo(boolean b) { return b ? freqB : freqA > 0 ? freqA : freq; }
    String receptores() { return fr; }
    void ponerReceptores(String x) { escribir("FR" + x + ";"); repasar = true; }
    void vaACambiar() { vsMs = ftMs = 0; }
    /** Pasa a trabajar (y a transmitir) en ese VFO. En la FTDX101 el que transmite va aparte: FT2 = MAIN y FT3 = SUB (FT0 y FT1 lo apagan y lo encienden). */
    void usarVfo(boolean b) {
        escribir(b ? "VS1;" : "VS0;");
        if (es101()) escribir(b ? "FT3;" : "FT2;");
        vaACambiar();
        escribir(es101() ? "VS;FT;ST;FA;FB;" : "VS;ST;FA;FB;");
    }
    /** ¿Ha confirmado la emisora que está en ese VFO, que transmite por él y que no hay SPLIT? */
    boolean listoEn(boolean b) { return vsMs > 0 && vfoB == b && !split && (!es101() || ftMs > 0 && ladoTx == (b ? '1' : '0')); }
    private void leerDeLosDos(String r) {
        if (r.length() == 5 && r.startsWith("FR")) fr = r.substring(2, 4);
        else if (r.length() == 4 && r.startsWith("VS")) vsMs = System.currentTimeMillis();
        else if (r.length() == 4 && r.startsWith("FT")) { ladoTx = r.charAt(2); ftMs = System.currentTimeMillis(); }
    }

    // 2.48: emisora con dos receptores (FTX-1)
    private volatile boolean doble = false, repasar = false;
    private volatile char letraA = 0, letraB = 0;   // 2.65: el modo con la letra de la emisora (FM y FM-N son el mismo para lo demás)
    char letraModo(boolean b) { return b ? letraB : letraA; }
    private volatile int modoA = -1, modoB = -1;   // -1 = todavía no lo ha dicho; 0 = uno que el programa no conoce (C4FM…)
    private volatile boolean ritB = false, xitB = false;   // el clarificador de SUB (el de MAIN viene en IF)
    private volatile int ritOffsetB = 0;
    private int apuntes = 0;
    boolean dosReceptores() { return pf.dosReceptores; }
    /** ¿Están escuchando los dos receptores a la vez? La FTX-1 no puede con dos bandas de HF: ahí solo se oye el que se usa. */
    boolean dobleEscucha() { return pf.dosReceptores && doble && !dosEnHf(); }
    boolean dosEnHf() { return enHf(freqA) && enHf(freqB); }
    private static boolean enHf(long hz) { return hz > 0 && hz < 30_000_000; }
    private int modoDe(boolean b) { int m = b ? modoB : modoA; return m >= 0 ? m : modo; }
    private boolean enSub() { return pf.dosReceptores && vfoB; }

    /** Lo que solo dicen las emisoras con dos receptores: FR (escuchan los dos o uno), el modo de cada uno y el clarificador de SUB. */
    private void leerDosReceptores(String r) {
        if (r.length() == 5 && r.startsWith("FR0")) doble = r.charAt(3) == '0';   // FR00 = los dos, FR01 = uno solo
        else if (r.length() == 5 && r.startsWith("MD1")) modoB = modoYaesu(letraB = r.charAt(3));
        else if (r.length() == 5 && r.startsWith("MD0")) modoA = modoYaesu(letraA = r.charAt(3));
        else if (r.length() == 11 && r.startsWith("CF100")) { ritB = r.charAt(5) == '1'; xitB = r.charAt(6) == '1'; }
        else if (r.length() == 11 && r.startsWith("CF101")) try { ritOffsetB = Integer.parseInt(r.substring(5, 10).replace("+", "")); } catch (NumberFormatException ignored) { }
    }

    // 2.52: a la señal de SUB («SM1;») la FTX-1 contesta «SM0nnn;»: el valor es el de SUB, pero con el número de MAIN (se ve en el vídeo de
    // un usuario y en lo que contesta la de otro). La aguja del A saltaba entre las dos señales y la del B no se movía. Como ese número no
    // vale, vale lo que se le ha preguntado; y no se le pregunta otra señal hasta que contesta la anterior (contesta siempre por orden).
    private volatile char senalPedida = 0;   // '0' = MAIN, '1' = SUB, 0 = no falta ninguna respuesta
    private volatile long senalPedidaMs = 0;
    boolean faltaLaSenal() { return senalPedida != 0 && System.currentTimeMillis() - senalPedidaMs < 900; }
    private String senalDeSuLado(String r) {
        char lado = r.charAt(2) == '1' ? '1' : senalPedida;
        senalPedida = 0;
        return lado == 0 ? null : "SM" + lado + r.substring(3);   // null: ha llegado tarde y no se sabe de cuál es
    }

    // ---------------- 2.65: la FTX-1 avisa sola (AI1). Visto en la lectura de una de verdad (29-dic-2026):
    //  · IF es siempre MAIN y OI siempre SUB, se use el que se use. Al pulsar SPLIT o A/B dice FA y OI, pero no FB: por eso se mira OI.
    //  · no dice nunca que se pasa del VFO A al B (VS), pero a la vez cambia FT, ST o FR: entonces se le pregunta todo, ya.
    //  · con una memoria puesta, ese lado no acepta otra frecuencia: antes hay que volver al VFO (VM).
    private volatile boolean memA = false, memB = false;
    // Para grabar una memoria hay que dejar un momento el VFO B como tiene que quedar y devolverlo a como estaba (MemoriasFtx1): mientras tanto
    // nadie más le pregunta ni le manda nada, y lo que contesta no mueve lo que se ve.
    private volatile boolean ocupada = false;
    private volatile Thread quienLaOcupa = null;
    /** Se le están preguntando las memorias: a las vacías contesta «?;» y no hace falta apuntarlo. */
    volatile boolean leyendoVacias = false;
    private volatile String esperada = null;
    private String respuesta = null;
    private final Object buzon = new Object();
    boolean ocupar() {
        synchronized (buzon) { if (ocupada || barriendo || tx || !contesta()) return false; quienLaOcupa = Thread.currentThread(); ocupada = true; }
        return true;
    }
    void desocupar() {
        ocupada = false;
        quienLaOcupa = null;
        repasar = true;
        try { alPuerto("IF;OI;VS;ST;FR;MD0;MD1;FA;FB;"); } catch (Exception ignored) { }
    }
    /** Pregunta y espera a lo que contesta (null = nada). Solo con el cable ocupado para uno mismo, y nunca desde el hilo de las ventanas. */
    String pide(String orden, String empieza, int ms) throws InterruptedException {
        synchronized (buzon) {
            respuesta = null;
            esperada = empieza;
            try { alPuerto(orden); } catch (Exception e) { esperada = null; return null; }
            for (long fin = System.currentTimeMillis() + ms; respuesta == null && esperada != null; ) {
                long queda = fin - System.currentTimeMillis();
                if (queda <= 0) break;
                buzon.wait(queda);
            }
            esperada = null;
            return respuesta;
        }
    }
    void manda(String orden) throws Exception { alPuerto(orden); }
    private volatile long todoPedidoMs = 0;
    private final java.util.Map<String, String> ultimoDeLosDos = new java.util.concurrent.ConcurrentHashMap<>();
    private void leerOiSub(String r) {
        if (r.length() != 30) return;
        try {
            long f = Long.parseLong(r.substring(7, 16));
            if (!split) freqB = f;      // con SPLIT o con una memoria de repetidor, FB es la de transmitir
            hzOi = f;
            ritOffsetB = Integer.parseInt(r.substring(16, 21).replace("+", ""));
            ritB = r.charAt(21) == '1';
            xitB = r.charAt(22) == '1';
            modoB = modoYaesu(letraB = r.charAt(23));
            memB = r.charAt(24) != '0';
        } catch (RuntimeException ignored) { }
    }
    // 2.78: FTX-1 transmitiendo por SUB (VFO B), sin SPLIT: a «FB;» puede contestar otra frecuencia, mientras «OI;» sigue diciendo la buena. En el vídeo de
    // EA7KWF (1-ene-2027), estando en 24.915.000, 145.175.000: la de transmitir del repetidor que tiene en una memoria. Se veían las dos, una detrás de
    // otra; cambiaba de banda cada vez, se quedaban en blanco la potencia y el ALC, y un contacto de FT8 podía guardarse en 2 m. Mientras transmite vale
    // OI, y lo que diga FB se avisa: si de verdad sale por ahí, hay que saberlo.
    private volatile long hzOi = 0, otraAlTransmitir = 0;
    private void diceQueTransmiteEn(long f) {
        boolean otra = Math.abs(f - freqB) > 20_000;      // el clarificador llega a 9.995 Hz
        if (otra && otraAlTransmitir != f) ControlEmisora.registroCat("Transmitiendo por el VFO B: a FB; contesta " + f + " y a OI; " + freqB);
        otraAlTransmitir = otra ? f : 0;
    }
    /** La frecuencia en la que dice que transmite, si no es la que tiene puesta; 0 = todo bien. */
    long transmiteEnOtra() { return tx ? otraAlTransmitir : 0; }
    private void mirarCambioDeLado(String r) {
        String k = r.substring(0, 2);
        if (!k.equals("FT") && !k.equals("ST") && !k.equals("FR")) return;
        String antes = ultimoDeLosDos.put(k, r);
        if (antes == null || antes.equals(r) || System.currentTimeMillis() - todoPedidoMs < 120) return;
        todoPedidoMs = System.currentTimeMillis();
        try { alPuerto("VS;ST;FR;MD0;MD1;FA;FB;OI;"); } catch (Exception ignored) { }
    }
    private void salirDeMemoriaFtx1(boolean b) {
        if (!pf.dosReceptores || !(b ? memB : memA)) return;
        if (b) memB = false; else memA = false;
        escribir(b ? "VM100;" : "VM000;");
    }

    // 2.46: el otro VFO (el que no se está usando)
    private volatile long otraHz = 0;
    private volatile int otroModo = 0;

    /** Yaesu sin orden de elegir VFO (FT-891, FT-991): «OI» contesta como «IF», pero con los datos del otro VFO. */
    private void leerOi(String r) {
        try {
            int n = r.length() == 27 ? 8 : 9;
            if (r.length() < 13 + n) return;
            otraHz = Long.parseLong(r.substring(5, 5 + n));
            otroModo = modoYaesu(r.charAt(12 + n));
        } catch (RuntimeException ignored) { }
    }

    /** Frecuencia del otro VFO; 0 si esta emisora no la dice (o todavía no la ha dicho). */
    private long frecuenciaOtroVfo() {
        if (fam == Familia.YAESU_817) return otraHz817();      // 2.57
        if (fam == Familia.YAESU && !pf.tieneVs) return otraHz;
        if (fam == Familia.YAESU && !pf.sondeoSplit) return 0;
        return fam == Familia.YAESU || fam == Familia.KENWOOD ? (vfoB ? freqA : freqB) : 0;
    }

    private static int modoKenwood(char c) {
        return switch (c) {
            case '1' -> PM_SSB_L; case '2' -> PM_SSB_U; case '3' -> PM_CW_U; case '4' -> PM_FM; case '5' -> PM_AM;
            case '6' -> PM_DIG_L; case '7' -> PM_CW_L; case '9' -> PM_DIG_U; default -> 0;
        };
    }

    static int modoYaesu(char c) {
        return switch (Character.toUpperCase(c)) {
            case '1' -> PM_SSB_L; case '2' -> PM_SSB_U; case '3' -> PM_CW_U; case '4', 'B' -> PM_FM; case '5', 'D' -> PM_AM;
            case '6', '8' -> PM_DIG_L; case '7' -> PM_CW_L; case '9', 'C', 'A', 'F' -> PM_DIG_U;
            case 'H', 'I' -> PM_C4FM;   // 2.65: FTX-1: C4FM-DN y C4FM-VW (de su manual CAT; las demás no usan esas letras)
            default -> 0;
        };
    }

    /** Icom: 00 LSB, 01 USB, 02 AM, 03 CW, 04 RTTY, 05 FM, 06 WFM, 07 CW-R, 08 RTTY-R. */
    private static int modoIcom(int c) {
        return switch (c) {
            case 0x00 -> PM_SSB_L; case 0x01 -> PM_SSB_U; case 0x02 -> PM_AM; case 0x03 -> PM_CW_U; case 0x04 -> PM_DIG_L;
            case 0x05, 0x06 -> PM_FM; case 0x07 -> PM_CW_L; case 0x08 -> PM_DIG_U; default -> 0;
        };
    }

    /** Yaesu 817/857/897: 00 LSB, 01 USB, 02 CW, 03 CW-R, 04 AM, 06 WFM, 08 FM, 0A DIG, 0C PKT (+80h estrecho). */
    static int modo817(int c) {
        return switch (c & 0x7F) {
            case 0x00 -> PM_SSB_L; case 0x01 -> PM_SSB_U; case 0x02 -> PM_CW_U; case 0x03 -> PM_CW_L; case 0x04 -> PM_AM;
            case 0x06, 0x08 -> PM_FM; case 0x0A, 0x0C -> PM_DIG_U; default -> 0;
        };
    }

    // ---------------- BCD (cifras en bytes) ----------------
    /** Icom: la cifra menos importante va primero (14.074.000 → 00 40 07 14 00). */
    private static long bcdAlReves(byte[] t, int desde, int cuantos) {
        long v = 0, mult = 1;
        for (int i = 0; i < cuantos; i++) {
            int b = t[desde + i] & 0xFF;
            int lo = b & 0x0F, hi = b >> 4;
            if (lo > 9 || hi > 9) return -1;
            v += (lo + hi * 10L) * mult;
            mult *= 100;
        }
        return v;
    }

    /** Yaesu 817: la cifra más importante va primero (14.074.00 → 01 40 74 00), en decenas de Hz. */
    private static long bcdDerecho(byte[] t, int desde, int cuantos) {
        long v = 0;
        for (int i = 0; i < cuantos; i++) {
            int b = t[desde + i] & 0xFF;
            int hi = b >> 4, lo = b & 0x0F;
            if (lo > 9 || hi > 9) return -1;
            v = v * 100 + hi * 10 + lo;
        }
        return v;
    }

    /** n bytes BCD con la cifra menos importante primero. */
    private static byte[] bcdLsb(long valor, int n) {
        byte[] r = new byte[n];
        for (int i = 0; i < n; i++) {
            int dos = (int) (valor % 100);
            r[i] = (byte) ((dos / 10) << 4 | (dos % 10));
            valor /= 100;
        }
        return r;
    }

    /** Trama CI-V: FE FE dirección E0 datos FD. */
    private static byte[] tramaCiv(int dir, int... datos) {
        byte[] t = new byte[datos.length + 5];
        t[0] = (byte) 0xFE; t[1] = (byte) 0xFE; t[2] = (byte) dir; t[3] = (byte) 0xE0;
        for (int i = 0; i < datos.length; i++) t[4 + i] = (byte) datos[i];
        t[t.length - 1] = (byte) 0xFD;
        return t;
    }

    private void civ(int... datos) { escribirBytes(tramaCiv(pf.civ, datos)); }

    /** 2.49: Icom con el cable lento (las antiguas, a 1200): va todo por un solo hilo, así que no se habla mientras ella contesta. */
    private long cableLibreMs = 0;
    private synchronized void esperarCable(int cuantos) throws InterruptedException {
        long falta = cableLibreMs - System.currentTimeMillis();
        if (falta > 0) Thread.sleep(falta);
        cableLibreMs = System.currentTimeMillis() + (cuantos + 12) * 10_000L / velocidad + 30;
    }

    /** Yaesu de 5 bytes: orden (los 4 primeros son datos y el último la orden). */
    private int cinco(int b0, int b1, int b2, int b3, int orden) {
        // 2.49: las todo modo contestan un byte cuando han acabado (00 hecho, F0 ya estaba así): se espera a ese byte, como hace Hamlib.
        // Si alguna no lo manda, un momento fijo, como siempre
        boolean acuse = fam == Familia.YAESU_817 && !pf.ft847 && sinAcuse < 3;
        enEspera.incrementAndGet();
        try {
            synchronized (cerrojoViejo) {
                if (acuse) synchronized (bytes) { bytes.reset(); }
                escribirBytes(new byte[]{(byte) b0, (byte) b1, (byte) b2, (byte) b3, (byte) orden});
                if (!acuse) { Thread.sleep(60); return -1; }
                byte[] r = llegan(1, 220);
                sinAcuse = r.length > 0 ? 0 : sinAcuse + 1;
                if (orden == 0x81) Thread.sleep(100);   // al cambiar de VFO necesita un momento
                return r.length == 0 ? -1 : r[0] & 0xFF;
            }
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); return -1; }
        finally { enEspera.decrementAndGet(); }
    }

    // ---------------- Escritura ----------------
    private void escribir(String orden) {
        if (ocupada && Thread.currentThread() != quienLaOcupa && !orden.startsWith("TX0")) { CharlaEmisora.nota("No se manda " + orden + " (se está grabando una memoria)"); return; }   // 2.65: es un segundo: ni transmitir ni mover nada
        try {
            ultimaEscrituraMs = System.currentTimeMillis();
            alPuerto(orden);
        } catch (Exception e) {
            throw new IllegalStateException("no se puede escribir en el puerto de la emisora: " + e.getMessage());
        }
    }

    /** 2.52: lo que se le manda queda apuntado para «Tengo un problema…». */
    private void alPuerto(String orden) throws java.io.IOException {
        CharlaEmisora.mandado(orden);
        puerto.escribir(orden);
    }

    private void escribirBytes(byte[] b) {
        CharlaEmisora.mandado(b);
        try {
            if (fam == Familia.ICOM && velocidad > 0 && velocidad < 9600) esperarCable(b.length);
            if (fam == Familia.YAESU_817 && !pf.ft847) enPunto(b);      // 2.64
            ultimaEscrituraMs = System.currentTimeMillis();
            if (pf.retardoByte > 0 && b.length > 1) {
                for (byte x : b) { puerto.escribir(new byte[]{x}); Thread.sleep(pf.retardoByte); }
            } else {
                puerto.escribir(b);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            throw new IllegalStateException("no se puede escribir en el puerto de la emisora: " + e.getMessage());
        }
    }

    /**
     * 2.64: FT-817, 818, 857 y 897. Al transmitir, las preguntas van con los cinco bytes iguales y, si se pierde alguno por el cable, la emisora contesta lo
     * mismo, pero se queda con una orden a medias, y la siguiente con los bytes distintos le llegaría corrida: con «00 00 00 00 03» entendía «bloquea el
     * dial», y con una lectura de su memoria podría entender la dirección como una orden. Si pasan más de 200 ms sin recibir nada, tira lo que tenga a
     * medias: antes de la primera orden con los bytes distintos se espera ese rato. Siempre dentro de cerrojoViejo.
     */
    private boolean iguales = false;
    private void enPunto(byte[] b) throws InterruptedException {
        boolean i = b.length == 5 && b[4] != 0 && b[0] == b[4] && b[1] == b[4] && b[2] == b[4] && b[3] == b[4];
        long falta = i || !iguales ? 0 : ultimaEscrituraMs + 270 - System.currentTimeMillis();
        if (falta > 0) Thread.sleep(falta);
        iguales = i;
    }

    /** 2.62: TS-870: la emisora está en una de sus memorias (tecla M/V): si no se vuelve antes al VFO A, la frecuencia que se le manda no se ve. */
    private volatile boolean enMemoria = false;
    private void salirDeMemoria() {
        if (!enMemoria || !tipo.contains("TS-870")) return;
        enMemoria = false;
        escribir("FR0;FT0;");
    }

    private String ordenFrecuencia(String vfo, long hz) {
        return vfo + (yaesu ? String.format("%0" + cifras + "d", hz) : String.format("%011d", hz)) + ";";
    }

    private String ordenModo(int pm) {
        if (yaesu) {
            String c = switch (pm) {
                case PM_SSB_L -> "1"; case PM_SSB_U -> "2"; case PM_CW_U -> "3"; case PM_FM -> "4"; case PM_AM -> "5";
                case PM_CW_L -> "7"; case PM_DIG_L -> "8"; case PM_DIG_U -> "C"; case PM_C4FM -> pf.dosReceptores ? "H" : null; default -> null;
            };
            return c == null ? null : "MD0" + c + ";";
        }
        String c = switch (pm) {
            case PM_SSB_L -> "1"; case PM_SSB_U -> "2"; case PM_CW_U -> "3"; case PM_FM -> "4"; case PM_AM -> "5";
            case PM_DIG_L -> "6"; case PM_CW_L -> "7"; case PM_DIG_U -> "9"; default -> null;
        };
        return c == null ? null : "MD" + c + ";";
    }

    private static int modoIcomDe(int pm) {
        return switch (pm) {
            case PM_SSB_L -> 0x00; case PM_SSB_U, PM_DIG_U -> 0x01; case PM_AM -> 0x02; case PM_CW_U -> 0x03;
            case PM_DIG_L -> 0x04; case PM_FM -> 0x05; case PM_CW_L -> 0x07; default -> -1;
        };
    }

    private static int modo817De(int pm) {
        return switch (pm) {
            case PM_SSB_L -> 0x00; case PM_SSB_U -> 0x01; case PM_CW_U -> 0x02; case PM_CW_L -> 0x03; case PM_AM -> 0x04;
            case PM_FM -> 0x08; case PM_DIG_U, PM_DIG_L -> 0x0A; default -> -1;
        };
    }

    private IllegalStateException noTiene(String que) {
        return new IllegalStateException("la " + tipo + " no deja " + que + " desde el ordenador");
    }

    // ---------------- Lo que pide el programa (con los nombres de OmniRig) ----------------
    @Override public int getInt(String p) {
        return switch (p) {
            // 2.25: en las Yaesu con VS (FTX-1…), en el VFO B se enseña la frecuencia de B (IF da la del lado MAIN)
            case "Freq" -> fam == Familia.YAESU && pf.tieneVs && pf.sondeoSplit && vfoB && freqB > 0 ? (int) freqB : (int) freq;
            case "FreqA" -> (int) freq;
            case "FreqTx" -> (int) frecuenciaTxSplit();
            case "FreqB" -> (int) freqB;
            case "FreqOtro" -> (int) frecuenciaOtroVfo();   // 2.46
            case "ModoOtro" -> fam == Familia.YAESU_817 ? otroModo817() : pf.dosReceptores ? Math.max(0, vfoB ? modoA : modoB) : fam == Familia.YAESU && !pf.tieneVs ? otroModo : 0;
            case "Mode" -> pf.dosReceptores ? modoDe(vfoB) : modo;   // 2.48: el de su lado (IF da siempre el de MAIN)
            case "Tx" -> tx ? PM_TX : PM_RX;
            case "Vfo" -> fam == Familia.KENWOOD ? (split ? (vfoB ? PM_VFOBA : PM_VFOAB) : (vfoB ? PM_VFOBB : PM_VFOAA))
                    : fam == Familia.YAESU && pf.tieneVs && pf.sondeoSplit || leeDentro() && vfoLeido ? (vfoB ? PM_VFOBB : PM_VFOAA) : 0;
            case "Split" -> split ? PM_SPLITON : PM_SPLITOFF;
            case "Rit" -> (enSub() ? ritB : rit) ? PM_RITON : PM_RITOFF;
            case "Xit" -> (enSub() ? xitB : xit) ? PM_XITON : PM_XITOFF;
            case "RitOffset" -> enSub() ? ritOffsetB : ritOffset;
            case "Status" -> contesta() ? 4 : 3;   // 4 = en línea (como OmniRig)
            default -> throw new IllegalArgumentException("la conexión directa no tiene " + p);
        };
    }

    @Override public double getDouble(String p) { return getInt(p); }

    /** 2.25: con split, la frecuencia de TX (la del otro VFO); 0 sin split o si no se sabe todavía. */
    private long frecuenciaTxSplit() {
        if (!split) { txSplitHz = 0; return 0; }
        if (tx) return txSplitHz;   // mientras transmite se queda la de antes
        long v = 0;
        if (fam == Familia.YAESU && pf.sondeoSplit && pf.tieneVs) {
            boolean txEnB2 = pf.splitYaesu.equals("ST") ? !vfoB : txEnB;
            v = txEnB2 ? freqB : freqA;
        } else if (fam == Familia.KENWOOD) {
            v = vfoB ? freqA : freqB;
        } else if (fam == Familia.YAESU_817) v = otraHz817();      // 2.57
        txSplitHz = v;
        return v;
    }

    @Override public String getTexto(String p) {
        return switch (p) {
            case "RigType" -> tipo;
            case "StatusStr" -> contesta() ? "En línea" : "La emisora no contesta";
            default -> String.valueOf(getInt(p));
        };
    }

    @Override public void put(String p, int v) {
        miraSiEsAjeno(p.startsWith("Freq") || p.equals("Vfo") || p.equals("Split"));      // 2.67
        if (pf.dosReceptores && !p.startsWith("Freq")) repasar = true;   // 2.48: que se vea enseguida
        switch (fam) {
            case ICOM -> putIcom(p, v);
            case YAESU_817 -> put817(p, v);
            case YAESU_ESTADO -> putEstado(p, v);
            case YAESU -> putYaesu(p, v);
            default -> putKenwood(p, v);
        }
    }

    private void putKenwood(String p, int v) {
        String fr = pf.ordenVfo;
        switch (p) {
            case "Freq" -> { salirDeMemoria(); escribir(ordenFrecuencia(vfoB ? "FB" : "FA", v)); }
            case "FreqA" -> { salirDeMemoria(); escribir(ordenFrecuencia("FA", v)); }
            case "FreqB" -> escribir(ordenFrecuencia("FB", v));
            case "Mode" -> { String o = ordenModo(v); if (o != null) escribir(o); }
            case "Tx" -> escribir(v == PM_TX ? "TX;" : "RX;");
            case "Rit" -> escribir(v == PM_RITON ? "RT1;" : "RT0;");
            case "Xit" -> escribir(v == PM_XITON ? "XT1;" : "XT0;");
            case "Split" -> {
                boolean on = v == PM_SPLITON;
                if (pf.ordenSplit.equals("SP")) escribir(on ? "SP1;" : "SP0;");
                else if (pf.ordenSplit.isEmpty()) throw noTiene("poner el SPLIT");
                else escribir(on ? (vfoB ? "FT0;" : "FT1;") : (vfoB ? "FT1;" : "FT0;"));
            }
            case "Vfo" -> {
                boolean conFt = pf.ordenSplit.equals("FT");
                switch (v) {
                    case PM_VFOA, PM_VFOAA -> escribir(fr + "0;" + (conFt ? "FT0;" : ""));
                    case PM_VFOB, PM_VFOBB -> escribir(fr + "1;" + (conFt ? "FT1;" : ""));
                    case PM_VFOAB -> { if (!conFt) throw noTiene("poner el SPLIT así"); escribir(fr + "0;FT1;"); }
                    case PM_VFOBA -> { if (!conFt) throw noTiene("poner el SPLIT así"); escribir(fr + "1;FT0;"); }
                    case PM_VFOEQUAL -> { if (freq > 0) escribir(ordenFrecuencia(vfoB ? "FA" : "FB", freq)); }
                    case PM_VFOSWAP -> throw new IllegalStateException("la " + tipo + " no tiene A↔B por el cable");
                    default -> { }
                }
            }
            case "RitOffset" -> throw new IllegalStateException("el desplazamiento se ajusta a pasos");
            default -> throw new IllegalArgumentException("la conexión directa no tiene " + p);
        }
    }

    /** Yaesu de texto: cada modelo con su forma de poner SPLIT, VFO y RIT/XIT (según Hamlib). */
    private void putYaesu(String p, int v) {
        boolean es891 = !pf.sondeoSplit;   // la FT-891 (probada) sigue exactamente como antes
        switch (p) {
            case "Freq" -> { salirDeMemoriaFtx1(vfoB); escribir(ordenFrecuencia(es891 || !vfoB ? "FA" : "FB", v)); }
            case "FreqA" -> { salirDeMemoriaFtx1(false); escribir(ordenFrecuencia("FA", v)); }
            case "FreqB" -> { salirDeMemoriaFtx1(true); escribir(ordenFrecuencia("FB", v)); }
            case "Mode" -> {
                salirDeMemoriaFtx1(vfoB);
                String o = ordenModo(v);
                if (o != null) escribir(dosVfo() && vfoB ? "MD1" + o.substring(3) : o);   // 2.48: al lado que se está usando (2.58: también la FTDX101)
            }
            case "Tx" -> { if (pf.dosReceptores) pideTxMs = v == PM_TX ? System.currentTimeMillis() : 0; escribir(v == PM_TX ? "TX1;" : "TX0;"); }
            case "Rit", "Xit" -> {
                boolean on = v == PM_RITON || v == PM_XITON;
                if (pf.clarYaesu.equals("CF710")) {   // FT-710: CF000 + RX + TX + 000
                    boolean r = p.equals("Rit") ? on : enSub() ? ritB : rit, x = p.equals("Xit") ? on : enSub() ? xitB : xit;
                    escribir((enSub() ? "CF100" : "CF000") + (r ? 1 : 0) + (x ? 1 : 0) + "000;");   // 2.48: FTX-1: el del VFO en uso
                } else if (p.equals("Xit") && pf.clarYaesu.equals("RT_SIN_XT")) {
                    throw noTiene("poner el XIT");
                } else {
                    escribir((p.equals("Rit") ? "RT" : "XT") + (on ? "1;" : "0;"));
                }
            }
            case "Split" -> {
                boolean on = v == PM_SPLITON;
                switch (pf.splitYaesu) {
                    case "FT23" -> escribir(on ? "FT3;" : "FT2;");
                    case "FT01" -> escribir(on ? "FT1;" : "FT0;");
                    default -> escribir(on ? "ST1;" : "ST0;");
                }
            }
            case "Vfo" -> {
                if (pf.tieneVs) {
                    switch (v) {
                        case PM_VFOA, PM_VFOAA -> escribir("VS0;");
                        case PM_VFOB, PM_VFOBB -> escribir("VS1;");
                        case PM_VFOEQUAL -> { if (tipo.equals("FT-450 / FT-450D")) throw noTiene("hacer A=B"); escribir("AB;"); }
                        case PM_VFOSWAP -> escribir("SV;");
                        default -> { }
                    }
                } else {
                    switch (v) {
                        case PM_VFOA, PM_VFOAA -> { if (es891) escribir("VS0;"); }
                        case PM_VFOB, PM_VFOBB -> { if (es891) escribir("VS1;"); }
                        case PM_VFOEQUAL -> escribir("AB;");
                        case PM_VFOSWAP -> escribir("SV;");
                        default -> { }
                    }
                }
            }
            case "RitOffset" -> throw new IllegalStateException("el desplazamiento se ajusta a pasos");
            default -> throw new IllegalArgumentException("la conexión directa no tiene " + p);
        }
    }

    /** Icom (CI-V): 05 frecuencia, 06 modo, 1C 00 transmitir, 07 VFO, 0F split, 21 RIT/XIT. */
    private void putIcom(String p, int v) {
        switch (p) {
            case "Freq", "FreqA", "FreqB" -> {
                byte[] f = bcdLsb(v, pf.frec4 ? 4 : 5);
                int[] d = new int[f.length + 1];
                d[0] = 0x05;
                for (int i = 0; i < f.length; i++) d[i + 1] = f[i] & 0xFF;
                if (p.equals("FreqA")) civ(0x07, 0x00);
                if (p.equals("FreqB")) civ(0x07, 0x01);
                civ(d);
                if (p.equals("FreqB") && !vfoB) civ(0x07, 0x00);
                if (p.equals("FreqA") && vfoB) civ(0x07, 0x01);
            }
            case "Mode" -> { int m = modoIcomDe(v); if (m >= 0) civ(0x06, m); }
            case "Tx" -> {
                if (!pf.pttIcom) { if (v == PM_TX) throw noTiene("transmitir"); return; }
                civ(0x1C, 0x00, v == PM_TX ? 0x01 : 0x00);
            }
            case "Rit", "Xit" -> {
                if (!pf.ritIcom || (p.equals("Xit") && tipo.contains("9700"))) throw noTiene(p.equals("Rit") ? "poner el RIT" : "poner el XIT");
                civ(0x21, p.equals("Rit") ? 0x01 : 0x02, (v == PM_RITON || v == PM_XITON) ? 0x01 : 0x00);
            }
            case "Split" -> {
                if (!pf.splitIcom) throw noTiene("poner el SPLIT");
                split = v == PM_SPLITON;
                civ(0x0F, split ? 0x01 : 0x00);
            }
            case "Vfo" -> {
                switch (v) {
                    case PM_VFOA, PM_VFOAA -> { vfoB = false; civ(0x07, 0x00); }
                    case PM_VFOB, PM_VFOBB -> { vfoB = true; civ(0x07, 0x01); }
                    case PM_VFOEQUAL -> civ(0x07, 0xA0);
                    case PM_VFOSWAP -> { vfoB = !vfoB; civ(0x07, 0xB0); }
                    default -> { }
                }
            }
            case "RitOffset" -> throw new IllegalStateException("el desplazamiento se ajusta en la emisora");
            default -> throw new IllegalArgumentException("la conexión directa no tiene " + p);
        }
    }

    /** Yaesu 817/857/897/847: 01 frecuencia, 07 modo, 08/88 transmitir, 81 VFO A/B, 02/82 split, 05/85 clarifier. */
    private void put817(String p, int v) {
        switch (p) {
            case "Freq", "FreqA", "FreqB" -> {
                if (!p.equals("Freq") && pf.ft847) throw noTiene("elegir VFO");
                boolean cambiar = (p.equals("FreqA") && vfoB) || (p.equals("FreqB") && !vfoB);
                if (cambiar) cinco(0, 0, 0, 0, 0x81);
                long d = v / 10;   // en decenas de Hz, la cifra más importante primero
                int[] b = new int[4];
                for (int i = 3; i >= 0; i--) { int dos = (int) (d % 100); b[i] = (dos / 10) << 4 | (dos % 10); d /= 100; }
                cinco(b[0], b[1], b[2], b[3], 0x01);
                if (cambiar) cinco(0, 0, 0, 0, 0x81);
            }
            case "Mode" -> { int m = modo817De(v); if (m >= 0) cinco(m, 0, 0, 0, 0x07); }
            case "Tx" -> {
                if (v == PM_TX) { soltando = false; pideTxMs = System.currentTimeMillis(); cinco(0, 0, 0, 0, 0x08); }
                else if (pf.ft847) cinco(0, 0, 0, 1, 0x88);   // FT-847: así lo manda Hamlib
                else soltar817();      // 2.57
            }
            case "Split" -> {
                if (pf.ft847) throw noTiene("poner el SPLIT");
                split = v == PM_SPLITON;
                ordenVfoMs = System.currentTimeMillis();
                cinco(0, 0, 0, 0, split ? 0x02 : 0x82);
            }
            case "Rit" -> {
                if (pf.ft847) throw noTiene("poner el RIT");
                rit = v == PM_RITON;
                cinco(0, 0, 0, 0, rit ? 0x05 : 0x85);
            }
            case "Xit" -> throw noTiene("poner el XIT");
            case "Vfo" -> {
                if (!pf.vfoToggle) throw noTiene("cambiar de VFO");
                boolean quiereB = switch (v) {
                    case PM_VFOB, PM_VFOBB, PM_VFOBA -> true;
                    case PM_VFOA, PM_VFOAA, PM_VFOAB -> false;
                    case PM_VFOSWAP -> !vfoB;
                    default -> throw noTiene("hacer A=B");
                };
                if (quiereB != vfoB) {      // la orden 81 cambia de A a B y al revés
                    visto(vfoB ? 1 : 0, freq, modoByte);
                    ordenVfoMs = System.currentTimeMillis();
                    cinco(0, 0, 0, 0, 0x81);
                    vfoB = quiereB;
                    conPrisa();
                }
            }
            case "RitOffset" -> {   // 2.49: F5: signo (00 = más) y, en los dos últimos, el desplazamiento de 10 en 10 Hz, hasta 9,99 kHz
                if (pf.ft847) throw new IllegalStateException("el desplazamiento se ajusta en la emisora");
                int o = Math.max(-9990, Math.min(9990, v)) / 10 * 10, d = Math.abs(o) / 10;
                cinco(o < 0 ? 1 : 0, 0, dosCifras(d / 100), dosCifras(d % 100), 0xF5);
                ritOffset = o;
            }
            default -> throw new IllegalArgumentException("la conexión directa no tiene " + p);
        }
    }

    /** 57 → 0x57 */
    static int dosCifras(int n) { return n / 10 << 4 | n % 10; }

    /** Yaesu de HF antiguas: 0A frecuencia, 0C modo, 0F transmitir, 05 VFO A/B, 01 split (el valor va en el 4.º byte). */
    private void putEstado(String p, int v) {
        switch (p) {
            case "Freq", "FreqA", "FreqB" -> {
                boolean cambiar = pf.vfoEstado && ((p.equals("FreqA") && vfoB) || (p.equals("FreqB") && !vfoB));
                if (!p.equals("Freq") && !pf.vfoEstado) throw noTiene("elegir VFO");
                if (cambiar) cinco(0, 0, 0, vfoB ? 0x00 : 0x01, 0x05);
                byte[] b = bcdLsb(v / 10, 4);   // en decenas de Hz, la cifra menos importante primero
                cinco(b[0] & 0xFF, b[1] & 0xFF, b[2] & 0xFF, b[3] & 0xFF, 0x0A);
                if (cambiar) cinco(0, 0, 0, vfoB ? 0x01 : 0x00, 0x05);
            }
            case "Mode" -> {
                for (int i = 0; i + 1 < pf.ponerModo.length; i += 2) {
                    if (pf.ponerModo[i] == v) { cinco(0, 0, 0, pf.ponerModo[i + 1], 0x0C); return; }
                }
            }
            case "Tx" -> {
                if (!pf.pttEstado) { if (v == PM_TX) throw noTiene("transmitir"); return; }
                cinco(0, 0, 0, v == PM_TX ? 0x01 : 0x00, 0x0F);
            }
            case "Split" -> {
                if (!pf.splitEstado) throw noTiene("poner el SPLIT");
                split = v == PM_SPLITON;
                cinco(0, 0, 0, split ? 0x01 : 0x00, 0x01);
            }
            case "Vfo" -> {
                if (!pf.vfoEstado) throw noTiene("cambiar de VFO");
                boolean quiereB = switch (v) {
                    case PM_VFOB, PM_VFOBB, PM_VFOBA -> true;
                    case PM_VFOA, PM_VFOAA, PM_VFOAB -> false;
                    case PM_VFOSWAP -> !vfoB;
                    default -> throw noTiene("hacer A=B");
                };
                vfoB = quiereB;
                cinco(0, 0, 0, quiereB ? 0x01 : 0x00, 0x05);
            }
            case "Rit" -> throw noTiene("poner el RIT");
            case "Xit" -> throw noTiene("poner el XIT");
            case "RitOffset" -> throw new IllegalStateException("el desplazamiento se ajusta en la emisora");
            default -> throw new IllegalArgumentException("la conexión directa no tiene " + p);
        }
    }

    @Override public boolean seEscribe(int parametro) { return parametro != PM_PARAM_RITOFFSET || fam == Familia.YAESU_817 && !pf.ft847; }

    /** Órdenes de texto («NB1;»…): solo para las que hablan en texto. A las de bytes no se les manda nada. */
    @Override public void orden(String comando) {
        if (binario) { ControlEmisora.registroCat("CAT directo: la " + tipo + " no entiende órdenes de texto (" + comando + "): no se manda"); return; }
        miraSiEsAjeno(comando.matches("(?:FA\\d|FB\\d|VS\\d|FT\\d|ST\\d|FR\\d|SV|AB|BA|MC\\d|BU\\d|BD\\d|BS\\d|VM\\d|CH\\d).*"));      // 2.67
        escribir(comando);
        if (pf.dosReceptores) repasar = true;   // 2.48: DOBLE ESCUCHA, A↔B… que se vea enseguida
        // 2.46: al cambiar de VFO la pantalla lo enseña ya, sin esperar a que la emisora vuelva a contestar (enseguida lo confirma ella)
        if (fam == Familia.YAESU && !pf.tieneVs && otraHz > 0) {
            if (comando.equals("SV;")) {
                long f = freq; freq = otraHz; otraHz = f;
                int m = modo; if (otroModo != 0) { modo = otroModo; otroModo = m; }
            } else if (comando.equals("AB;")) { otraHz = freq; otroModo = modo; }
        }
    }
    @Override public void pregunta(String comando) { if (!binario) escribir(comando); }
    /** 2.46: pregunta de un medidor. Va muchas veces por segundo: no cuenta como «acabo de mandar algo», para no retrasar la frecuencia. */
    void preguntaMedidor(String comando) {
        if (binario) return;
        if (pf.dosReceptores && comando.startsWith("SM")) { senalPedidaMs = System.currentTimeMillis(); senalPedida = comando.charAt(2); }   // 2.52
        try { alPuerto(comando); } catch (Exception e) { throw new IllegalStateException("no se puede escribir en el puerto de la emisora: " + e.getMessage()); }
    }
    @Override public void ordenBytes(byte[] trama) {
        if (fam != Familia.ICOM) { ControlEmisora.registroCat("CAT directo: la " + tipo + " no usa órdenes CI-V: no se manda"); return; }
        escribirBytes(trama);
    }
    @Override public void borrarRit() {
        switch (fam) {
            case ICOM -> { if (!pf.ritIcom) throw noTiene("poner el RIT a 0"); civ(0x21, 0x00, 0x00, 0x00, 0x00); }
            case YAESU_817 -> { if (pf.ft847) throw new IllegalStateException("el RIT se pone a 0 en la emisora"); put("RitOffset", 0); }   // 2.49
            case YAESU_ESTADO -> throw new IllegalStateException("el RIT se pone a 0 en la emisora");
            default -> escribir("RC;");
        }
    }
    @Override public void splitMode(int rx, int tx) {
        switch (fam) {
            case ICOM -> {
                put("FreqA", rx);
                put("FreqB", tx);
                civ(0x07, 0x00);
                vfoB = false;
                put("Split", PM_SPLITON);
            }
            case YAESU_817, YAESU_ESTADO -> {
                put("Vfo", PM_VFOA);
                put("Freq", rx);
                put("Vfo", PM_VFOB);
                put("Freq", tx);
                put("Vfo", PM_VFOA);
                put("Split", PM_SPLITON);
            }
            case YAESU -> {
                if (!pf.sondeoSplit) {   // FT-891: como siempre
                    escribir(ordenFrecuencia("FA", rx));
                    escribir(ordenFrecuencia("FB", tx));
                    escribir("ST1;");
                    return;
                }
                if (pf.tieneVs) escribir("VS0;");
                escribir(ordenFrecuencia("FA", rx));
                escribir(ordenFrecuencia("FB", tx));
                put("Split", PM_SPLITON);
            }
            default -> {
                if (pf.ordenSplit.isEmpty()) throw noTiene("poner el SPLIT");
                escribir(ordenFrecuencia("FA", rx));
                escribir(ordenFrecuencia("FB", tx));
                escribir(pf.ordenSplit.equals("SP") ? pf.ordenVfo + "0;SP1;" : pf.ordenVfo + "0;FT1;");
            }
        }
    }
}
