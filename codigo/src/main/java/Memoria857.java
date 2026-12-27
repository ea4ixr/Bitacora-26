// 2.57: lo que la FT-857 y la 897 guardan dentro (pedido por Javier, 27-dic-2026, con una FT-857 de verdad delante).
import java.util.*;
import java.util.function.Function;

/**
 * Estas dos emisoras guardan en una memoria suya lo que no dicen por el cable: los dos VFO, el SPLIT, la potencia, el AGC, los menús y las memorias. Aquí está
 * en qué sitio va cada cosa. SOLO SE LEE: el programa no tiene ninguna orden para escribir ahí, porque un dato mal puesto puede dejar la emisora inservible.
 *
 * El mapa es el de CHIRP (chirp/drivers/ft857.py, GPL v3) sumando 0x66 a cada dirección. Contrastado el 27-dic-2026 con una FT-857 y con el mapa de YO3GGX.
 */
final class Memoria857 {
    static final int TOPE = 0x1CF2, VFO_A = 0xBA, VFO_B = 0x27A, LARGO = 28, SE_VEN = 0x50F, LLENAS = 0x52A, CANALES = 0x545, CUANTOS = 200;
    static final int MENUS = 0x6A, MENUS_FIN = 0xAE, TEXTOS = 0x1C58, TEXTOS_FIN = 0x1CE8;      // lo que hay que leer para enseñar los menús

    static boolean vale(String modelo) { return modelo != null && modelo.startsWith("Yaesu") && (modelo.contains("857") || modelo.contains("897")); }
    static String nombre(String modelo) { return modelo != null && modelo.contains("897") ? "FT-897" : "FT-857"; }

    private final int[] m = new int[TOPE];
    volatile int version = 0;      // sube cada vez que cambia algo
    Memoria857() { Arrays.fill(m, -1); }

    synchronized void olvidar() { Arrays.fill(m, -1); version++; }
    synchronized void pon(int dir, int a, int b) {
        if (dir < 0 || dir + 1 >= TOPE || m[dir] == a && m[dir + 1] == b) return;
        m[dir] = a;
        m[dir + 1] = b;
        version++;
    }
    /** Un byte; -1 = no se ha leído todavía. */
    synchronized int b(int dir) { return dir < 0 || dir >= TOPE ? -1 : m[dir]; }
    /** Unos bits de un byte: bits(0x6A, 5, 1) es el NB. */
    int bits(int dir, int desde, int cuantos) { int x = b(dir); return x < 0 ? -1 : x >> desde & (1 << cuantos) - 1; }
    /** Cuatro bytes seguidos; -1 si falta alguno. */
    synchronized long cuatro(int dir) {
        long r = 0;
        for (int i = 0; i < 4; i++) { int x = b(dir + i); if (x < 0) return -1; r = r << 8 | x; }
        return r;
    }
    private Integer dieces(int dir, int bytes) {      // con signo y de 10 en 10 Hz
        int a = b(dir), c = bytes == 2 ? b(dir + 1) : 0;
        return a < 0 || c < 0 ? null : bytes == 2 ? (short) (a << 8 | c) * 10 : (byte) a * 10;
    }

    // ------------------------------------------------------------------ los dos VFO
    /** ¿Está en un VFO? (y no en una memoria, en HOME o buscando) */
    boolean enVfo() { return bits(0x68, 6, 2) == 2 && bits(0x68, 1, 5) == 0; }
    /** Donde guarda lo del VFO A o B, en la banda en la que está; -1 = no se sabe. */
    int sitio(boolean enB) { int n = bits(0x6C, enB ? 4 : 0, 4); return n < 0 ? -1 : (enB ? VFO_B : VFO_A) + LARGO * n; }
    /** ¿Esa caja es la de la frecuencia que se ve? Si acaba de cambiar de banda y aún no lo ha guardado, lo que se lee es de la otra banda. */
    static boolean cuadra(int sitio, long hz) {
        int n = (sitio - (sitio >= VFO_B ? VFO_B : VFO_A)) / LARGO;
        if (sitio < 0 || n > 15) return false;
        return n == 15 ? ClustersDX.banda(hz).isEmpty() || ClustersDX.banda(hz).equals("CB") : hz >= CAJAS[n][0] * 100_000L && hz <= CAJAS[n][1] * 100_000L;
    }
    private static final int[][] CAJAS = {{15, 22}, {30, 45}, {50, 56}, {65, 77}, {95, 110}, {135, 150}, {175, 189}, {205, 220}, {240, 255}, {276, 300}, {480, 560},
            {760, 1080}, {1080, 1370}, {1370, 1640}, {4100, 4800}};      // en cientos de kHz, con holgura
    long hz(int sitio) { long x = sitio < 0 ? -1 : cuatro(sitio + 12); return x < 0 || x > 47_000_000 ? 0 : x * 10; }
    private static final int[] MODOS = {0x00, 0x01, 0x02, 0x03, 0x04, 0x08, 0x0A, 0x0C};      // LSB, USB, CW, CW-R, AM, FM, DIG y PKT, como los dice la orden 03
    int modo(int sitio) { int x = sitio < 0 ? -1 : bits(sitio, 0, 3); return x < 0 ? -1 : MODOS[x]; }

    /** Lo del repetidor y el subtono, como lo guarda YaesuTodoModo («-;600;T;885»); null = no se sabe. */
    String repetidor(int s) {
        if (s < 0) return null;
        int d = bits(s + 1, 6, 2), t = bits(s + 4, 0, 4), c = bits(s + 6, 0, 6), q = bits(s + 8, 0, 7);
        long sep = cuatro(s + 16);
        if (d < 0 || t < 0 || c < 0 || q < 0 || sep < 0) return null;
        String que = switch (t) { case 0 -> "N"; case 4 -> "T"; case 5 -> "Q"; case 0x0A -> "D"; default -> ""; };
        int v = que.equals("D") ? q < YaesuTodoModo.DCS.length ? YaesuTodoModo.DCS[q] : 0 : que.equals("T") || que.equals("Q") ? c < YaesuTodoModo.CTCSS.length ? YaesuTodoModo.CTCSS[c] : 0 : 0;
        return (d == 3 ? "" : "S-+".substring(d, d + 1)) + ";" + (d == 1 || d == 2 ? sep / 100 : 0) + ";" + (v == 0 && !que.equals("N") ? "" : que) + ";" + v;
    }

    /** La potencia puesta para esa frecuencia, en vatios; -1 = no se sabe. */
    int vatios(long hz) { int x = b(sitioPotencia(hz)); return x < 0 || (x & 0x7F) == 0 || (x & 0x7F) > 100 ? -1 : x & 0x7F; }
    static int sitioPotencia(long hz) { return hz >= 420_000_000L ? 0xAC : hz >= 137_000_000L ? 0xAB : hz >= 50_000_000L ? 0xAA : 0x9B; }
    /** El micrófono en el modo que tiene puesto (el que dice la orden 03); -1 = en ese modo no hay. */
    int micro(int modo) { return switch (modo & 0x7F) { case 0x00, 0x01 -> bits(0x7A, 0, 7); case 0x04 -> bits(0x7B, 0, 7); case 0x08 -> bits(0x7C, 0, 7); case 0x0A -> bits(0x7D, 0, 7); default -> -1; }; }

    // ------------------------------------------------------------------ sus memorias
    record Canal(int n, String nombre, long hz, int modo, String rep) { }
    static int sitioCanal(int n) { return CANALES + LARGO * (n - 1); }
    boolean seVe(int n) { return bits(SE_VEN + (n - 1) / 8, (n - 1) % 8, 1) == 1 && bits(LLENAS + (n - 1) / 8, (n - 1) % 8, 1) == 1; }
    Canal canal(int n) {
        int s = sitioCanal(n), mo = modo(s);
        long hz = hz(s);
        if (hz < 100_000 || mo < 0) return null;
        StringBuilder t = new StringBuilder();
        for (int i = 0; i < 8; i++) { int c = b(s + 20 + i); t.append(c >= 32 && c < 127 ? (char) c : ' '); }
        String rep = mo == 0x08 ? repetidor(s) : null;
        return new Canal(n, t.toString().trim().replaceAll(" +", " "), hz, mo, rep == null || rep.equals("S;0;N;0") || rep.equals(";0;;0") ? "" : rep);
    }

    // ------------------------------------------------------------------ los 91 menús
    record Menu(int n, String emisora, String nombre, Function<Memoria857, String> valor) {
        String de(Memoria857 x) { try { String t = valor.apply(x); return t == null ? "–" : t; } catch (RuntimeException raro) { return "–"; } }
    }
    static final List<Menu> LISTA = new ArrayList<>();
    private static void p(int n, String emisora, String nombre, Function<Memoria857, String> v) { LISTA.add(new Menu(n, emisora, nombre, v)); }
    private static Function<Memoria857, String> op(int dir, int desde, int cuantos, String... o) { return x -> { int v = x.bits(dir, desde, cuantos); return v < 0 ? null : v < o.length ? o[v] : String.valueOf(v); }; }
    private static Function<Memoria857, String> si(int dir, int bit) { return op(dir, bit, 1, "NO", "SÍ"); }
    private static Function<Memoria857, String> num(int dir, int bits, String detras) { return x -> { int v = x.bits(dir, 0, bits); return v < 0 ? null : v + detras; }; }
    private static Function<Memoria857, String> hz(int dir, int bytes) { return x -> { Integer v = x.dieces(dir, bytes); return v == null ? null : v + " Hz"; }; }
    /** En el VFO que está en uso. */
    private static Function<Memoria857, String> aqui(int mas, Function<Integer, String> f) { return x -> { int s = x.enVfo() ? x.sitio(x.bits(0x68, 0, 1) == 1) : -1, v = s < 0 ? -1 : x.b(s + mas); return v < 0 ? null : f.apply(v); }; }
    private static String de(int v, String... o) { return v < o.length ? o[v] : String.valueOf(v); }
    private static final String[] TECLAS = ("A/B,A=B,SPL,MW,SKIP,TAG,STO,RCL,PROC,RPT,REV,VOX,TON/ENC,TON/DEC,TDCH,ARTS,SRCH,PMS,SCN,PRI,DW,SCOP,WID,STEP,MTR,SWR,DISP,SPOT,BK,KYR,TUNE,DOWN,UP,"
            + "NB,AGC,AGC SEL,IPO,ATT,NAR,CFIL,FIL1,FIL2,PLY1,PLY2,PLY3,DNR,DNF,DBF").split(",");
    /** Lo que hace una tecla que se puede elegir: 48 funciones, un menú (del 1 al 64 y del 71 al 91) o una de las cinco últimas. */
    private static Function<Memoria857, String> tecla(int dir) {
        return x -> {
            int v = x.b(dir);
            if (v < 0) return null;
            if (v < 48) return TECLAS[v];
            int menu = v <= 111 ? v - 47 : v <= 132 ? v - 41 : 0;
            return menu > 0 ? String.format("Menú %03d", menu) : v <= 137 ? List.of("MONI", "Q.SPL", "TCALL", "ATC", "USER").get(v - 133) : String.valueOf(v);
        };
    }
    private static final String LETRAS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ /+.";
    private static Function<Memoria857, String> texto(int dir, int largo) {
        return x -> {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < largo; i++) { int c = x.b(dir + i); if (c < 0) return null; sb.append(c < LETRAS.length() ? LETRAS.charAt(c) : ' '); }
            String t = sb.toString();
            int fin = t.indexOf('+');
            return fin >= 0 ? t.substring(0, fin) : t.trim();
        };
    }
    private static String[] serie(int desde, int paso, int cuantos, String detras) { String[] r = new String[cuantos]; for (int i = 0; i < cuantos; i++) r[i] = desde + i * paso + detras; return r; }

    static {
        String[] agudos = "1000,1160,1320,1480,1650,1800,1970,2130,2290,2450,2610,2770,2940,3100,3260,3420,3580,3740,3900,4060,4230,4390,4550,4710,4870,5030,5190,5390,5520,5680,5840,6000".split(",");
        String[] graves = "100,160,220,280,340,400,460,520,580,640,720,760,820,880,940,1000".split(",");
        p(1, "EXT MENU", "Enseñar todos los menús", si(0x7E, 7));
        p(2, "144MHz ARS", "Repetidor automático en 2 metros", si(0x72, 6));
        p(3, "430MHz ARS", "Repetidor automático en 70 centímetros", si(0x72, 5));
        p(4, "AM&FM DIAL", "La rueda grande funciona en AM y FM", op(0x76, 7, 1, "SÍ", "NO"));
        p(5, "AM MIC GAIN", "Micrófono en AM", num(0x7B, 7, ""));
        p(6, "AM STEP", "Saltos en AM", aqui(3, v -> de(v >> 3 & 7, "2,5 kHz", "5 kHz", "9 kHz", "10 kHz", "12,5 kHz", "25 kHz")));
        p(7, "APO TIME", "Apagado automático", op(0x78, 0, 3, "NO", "1 hora", "2 horas", "3 horas", "4 horas", "5 horas", "6 horas"));
        p(8, "ARTS BEEP", "ARTS: pitido", op(0x70, 6, 2, "NO", "RANGE", "ALL"));
        p(9, "ARTS ID", "ARTS: mandar el indicativo en CW", si(0x70, 4));
        p(10, "ARTS IDW", "ARTS: el indicativo", texto(0x1C59, 10));
        p(11, "BEACON TEXT", "Baliza: el texto", texto(0x1C63, 40));
        p(12, "BEACON TIME", "Baliza: cada cuánto", x -> x.b(0xA6) < 0 ? null : x.b(0xA6) == 0 ? "NO" : x.b(0xA6) + " s");
        p(13, "BEEP TONE", "Pitido de las teclas: tono", op(0x6F, 0, 2, "440 Hz", "880 Hz", "1760 Hz"));
        p(14, "BEEP VOL", "Pitido de las teclas: volumen", num(0x8F, 7, ""));
        p(15, "CAR LSB R", "Portadora en LSB al recibir", hz(0x84, 1));
        p(16, "CAR LSB T", "Portadora en LSB al transmitir", hz(0x86, 1));
        p(17, "CAR USB R", "Portadora en USB al recibir", hz(0x85, 1));
        p(18, "CAR USB T", "Portadora en USB al transmitir", hz(0x87, 1));
        p(19, "CAT RATE", "Velocidad del CAT", op(0x77, 6, 2, "4800", "9600", "38400"));
        p(20, "CAT/LIN/TUN", "Para qué se usa el conector CAT/LINEAR", op(0x8E, 2, 2, "CAT", "LINEAR", "TUNER"));
        p(21, "CLAR DIAL SEL", "Con qué mando se mueve el clarificador", op(0x6F, 2, 2, "MAIN", "SELECT", "CLAR"));
        p(22, "CW AUTO MODE", "CW: la llave funciona en SSB y FM", si(0x92, 7));
        p(23, "CW BFO", "CW: por qué lado", op(0x92, 0, 2, "USB", "LSB", "AUTO"));
        p(24, "CW DELAY", "CW: cuánto tarda en volver a recibir", x -> { int v = x.b(0x73), h = x.bits(0x74, 7, 1); if (v < 0 || h < 0) return null; v += h * 256; return v < 3 ? "FULL" : v * 10 + " ms"; });
        p(25, "CW KEY REV", "CW: palas al revés", op(0x6B, 2, 1, "NO", "SÍ"));
        p(26, "CW PADDLE", "CW: con qué se manipula", op(0x7B, 7, 1, "ELEKEY", "MICKEY"));
        p(27, "CW PITCH", "CW: tono", op(0x71, 0, 3, serie(400, 100, 5, " Hz")));
        p(28, "CW QSK", "CW: retardo al empezar", op(0x92, 2, 3, serie(10, 5, 5, " ms")));
        p(29, "CW SIDE TONE", "CW: volumen del tono", num(0x74, 7, ""));
        p(30, "CW SPEED", "CW: velocidad del manipulador", x -> x.b(0x75) < 0 ? null : 4 + (x.b(0x75) & 0x3F) + " ppm");
        p(31, "CW TRAINING", "CW: prácticas de Morse", op(0x92, 5, 2, "N (números)", "A (letras)", "AN (las dos)"));
        p(32, "CW WEIGHT", "CW: relación entre punto y raya", x -> { int v = x.bits(0x72, 0, 5); return v < 0 ? null : String.format(Locale.GERMANY, "1:%.1f", (25 + v) / 10.0); });
        p(33, "DCS CODE", "Código DCS", aqui(8, v -> (v & 0x7F) < YaesuTodoModo.DCS.length ? String.format("%03d", YaesuTodoModo.DCS[v & 0x7F]) : null));
        p(34, "DCS INV", "DCS al revés", op(0x79, 6, 2, "Tn-Rn", "Tn-Riv", "Tiv-Rn", "Tiv-Riv"));
        p(35, "DIAL STEP", "Rueda grande: pasos", op(0x70, 5, 1, "FINE", "COARSE"));
        p(36, "DIG DISP", "Digitales: correr la frecuencia de la pantalla", hz(0x82, 2));
        p(37, "DIG GAIN", "Digitales: nivel de entrada", num(0x7D, 7, ""));
        p(38, "DIG MODE", "Digitales: qué modo es DIG", op(0x78, 5, 3, "RTTY-L", "RTTY-U", "PSK31-L", "PSK31-U", "USER-L", "USER-U"));
        p(39, "DIG SHIFT", "Digitales: desplazamiento", hz(0x80, 2));
        p(40, "DIG VOX", "Digitales: VOX", x -> { int v = x.bits(0x90, 0, 7); return v < 0 ? null : v == 0 ? "NO" : String.valueOf(v); });
        p(41, "DISP COLOR", "Pantalla: de qué depende el color", op(0x96, 0, 3, "ARTS", "BAND", "FIX", "MEMGRP", "MODE", "MTR", "VFO"));
        p(42, "DISP CONTRAST", "Pantalla: contraste", x -> x.b(0x6E) < 0 ? null : String.valueOf((x.b(0x6E) & 15) + 2));
        p(43, "DISP INTENSITY", "Pantalla: brillo", op(0x96, 4, 2));
        p(44, "DISP MODE", "Pantalla: luz", op(0x6E, 6, 2, "NO", "AUTO1", "AUTO2", "SIEMPRE"));
        p(45, "DSP BPF WIDTH", "DSP: ancho del filtro de CW", op(0x93, 2, 2, "60 Hz", "120 Hz", "240 Hz"));
        p(46, "DSP HPF CUTOFF", "DSP: quita los graves por debajo de", x -> x.b(0x95) < 0 ? null : graves[x.b(0x95) & 15] + " Hz");
        p(47, "DSP LPF CUTOFF", "DSP: quita los agudos por encima de", x -> x.b(0x94) < 0 ? null : agudos[x.b(0x94) & 31] + " Hz");
        p(48, "DSP MIC EQ", "Ecualizador del micrófono", op(0x93, 0, 2, "NO", "LPF (menos agudos)", "HPF (menos graves)", "BOTH (los dos)"));
        p(49, "DSP NR LEVEL", "DSP: fuerza del quitarruidos (DNR)", x -> x.b(0x93) < 0 ? null : String.valueOf((x.b(0x93) >> 4) + 1));
        p(50, "EMERGENCY", "Canal de emergencia de Alaska", si(0x77, 5));
        p(51, "FM MIC GAIN", "Micrófono en FM", num(0x7C, 7, ""));
        p(52, "FM STEP", "Saltos en FM", aqui(3, v -> de(v & 7, "5 kHz", "6,25 kHz", "10 kHz", "12,5 kHz", "15 kHz", "20 kHz", "25 kHz", "50 kHz")));
        p(53, "HOME->VFO", "Pasar HOME al VFO al mover la rueda", si(0x91, 6));
        p(54, "LOCK MODE", "Qué bloquea la tecla LOCK", op(0x71, 4, 2, "DIAL", "FREQ", "PANEL", "ALL"));
        p(55, "MEM GROUP", "Memorias por grupos", si(0x78, 4));
        p(56, "MEM TAG", "Nombre de cada memoria", x -> "en «Sus memorias»");
        p(57, "MEM/VFO DIAL MODE", "Qué hace SELECT al pulsarlo", op(0x9C, 0, 3, "CW SIDETONE", "CW SPEED", "MHz/MEM GRP", "MIC GAIN", "NB LEVEL", "RF POWER", "STEP"));
        p(58, "MIC SCAN", "Buscar con los botones del micro", si(0x7A, 7));
        p(59, "MIC SEL", "Qué hay en el conector del micro", op(0x8E, 4, 2, "NOR", "RMT", "CAT"));
        p(60, "MTR ARX SEL", "Medidor de fuera, al recibir", op(0xA5, 0, 3, "SIG", "CTR", "VLT", "N/A", "FS", "OFF"));
        p(61, "MTR ATX SEL", "Medidor de fuera, al transmitir", op(0x95, 5, 3, "PWR", "ALC", "MOD", "SWR", "VLT", "N/A", "OFF"));
        p(62, "MTR PEAK HOLD", "El medidor aguanta el pico", si(0x8E, 6));
        p(63, "NB LEVEL", "Fuerza del NB", num(0x99, 7, ""));
        p(64, "OP FILTER", "Filtro opcional", x -> "no se lee");
        p(65, "PG A", "Tu fila de teclas: la A", tecla(0x9D));
        p(66, "PG B", "Tu fila de teclas: la B", tecla(0x9E));
        p(67, "PG C", "Tu fila de teclas: la C", tecla(0x9F));
        p(68, "PG ACC", "Tecla ACC del micro", tecla(0xA0));
        p(69, "PG P1", "Tecla P1 del micro", tecla(0xA1));
        p(70, "PG P2", "Tecla P2 del micro", tecla(0xA2));
        p(71, "PKT 1200", "Packet a 1200: nivel de entrada", num(0x7E, 7, ""));
        p(72, "PKT 9600", "Packet a 9600: nivel de entrada", num(0x7F, 7, ""));
        p(73, "PKT RATE", "Packet: velocidad", op(0x70, 2, 1, "1200", "9600"));
        p(74, "PROC LEVEL", "Fuerza del compresor", num(0x9A, 7, ""));
        p(75, "RF POWER SET", "Potencia", x -> x.b(0x9B) < 0 || x.b(0xAA) < 0 || x.b(0xAB) < 0 || x.b(0xAC) < 0 ? null
                : "HF " + (x.b(0x9B) & 0x7F) + " · 6 m " + (x.b(0xAA) & 0x7F) + " · 2 m " + (x.b(0xAB) & 0x7F) + " · 70 cm " + (x.b(0xAC) & 0x7F) + " W");
        p(76, "RPT SHIFT", "Separación del repetidor", x -> { int s = x.enVfo() ? x.sitio(x.bits(0x68, 0, 1) == 1) : -1; long v = s < 0 ? -1 : x.cuatro(s + 16); return v < 0 ? null : v / 100 + " kHz"; });
        p(77, "SCAN MODE", "Al buscar, cuándo sigue", op(0x91, 4, 2, "TIME", "BUSY", "STOP"));
        p(78, "SCAN RESUME", "Al buscar, cuánto espera", num(0x91, 4, " s"));
        p(79, "SPLIT TONE", "Un subtono al transmitir y otro al recibir", si(0x8E, 0));
        p(80, "SQL/RF GAIN", "Qué hace el mando SQL/RF", op(0x72, 7, 1, "RF GAIN", "SQUELCH"));
        p(81, "SSB MIC GAIN", "Micrófono en SSB", num(0x7A, 7, ""));
        p(82, "SSB STEP", "Saltos en SSB", aqui(3, v -> de(v >> 6 & 3, "1 kHz", "2,5 kHz", "5 kHz")));
        p(83, "TONE FREQ", "Subtono CTCSS", aqui(6, v -> (v & 0x3F) < YaesuTodoModo.CTCSS.length ? YaesuTodoModo.hz(YaesuTodoModo.CTCSS[v & 0x3F]) + " Hz" : null));
        p(84, "TOT TIME", "Tiempo máximo transmitiendo", x -> { int v = x.bits(0x79, 0, 5); return v < 0 ? null : v == 0 ? "NO" : v + " min"; });
        p(85, "TUNER/ATAS", "Acoplador o antena ATAS", op(0x9C, 3, 3, "NO", "ATAS (HF)", "ATAS (HF y 6 m)", "ATAS (todas)", "TUNER"));
        p(86, "TX IF FILTER", "Filtro al transmitir", op(0xA4, 0, 2, "CFIL", "FIL1", "FIL2"));
        p(87, "VOX DELAY", "VOX: cuánto tarda en soltar", x -> { int v = x.bits(0x77, 0, 5); return v < 0 ? null : v * 100 + " ms"; });
        p(88, "VOX GAIN", "VOX: sensibilidad", num(0x76, 7, ""));
        p(89, "XVTR A FREQ", "Transversor A: frecuencia", x -> x.cuatro(0x1CDB) < 0 ? null : String.format(Locale.GERMANY, "%,d", x.cuatro(0x1CDB) * 10));
        p(90, "XVTR B FREQ", "Transversor B: frecuencia", x -> x.cuatro(0x1CDF) < 0 ? null : String.format(Locale.GERMANY, "%,d", x.cuatro(0x1CDF) * 10));
        p(91, "XVTR SEL", "Transversor en uso", op(0xA3, 3, 2, "NO", "XVTR A", "XVTR B"));
    }
}
