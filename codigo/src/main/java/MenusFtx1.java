// 2.65: los menús de la Yaesu FTX-1 (Javier, 29-dic-2026). La ventana es la de siempre: VentanaMenus.
import java.util.*;

/**
 * Número (tres pares: orden EX + 010104), nombre en la emisora, cómo lo llamamos, valores, de fábrica y grupo, como en MenusEmisora.
 * Salen del manual CAT 2508-C; de fábrica, los del manual en español (en negrita). Cuadran con la tabla de Hamlib y con lo que contestó una de verdad (29-dic-2026).
 * En la emisora no llevan número: se dice dónde están (RADIO SETTING → MODE SSB → AGC FAST DELAY).
 * No están: los de texto (indicativo de la pantalla, mensajes de APRS, nombres de los PRESET…), ni SD CARD, CALIBRATION y RESET.
 * Solo se leen los que cortarían la conexión o cambian lo que hay en una toma de atrás. Donde no hay valor de fábrica es que cambia con el país o no se sabe.
 */
final class MenusFtx1 {
    static final String[] GRUPOS = {"", "SSB", "AM", "FM y repetidores", "Datos (FT8)", "RTTY", "C4FM", "CW", "Manipulador de CW", "General", "Bandas y búsqueda", "Filtros al recibir", "Ecualizador", "Transmisión",
            "Dial y micro", "SPA-1, antenas, GPS", "Pantalla", "Unidades", "Espectro", "Hora y posición", "APRS", "APRS: baliza", "APRS: lista y avisos", "PRESET 1", "PRESET 2", "PRESET 3", "PRESET 4", "PRESET 5"};

    /** Dónde está en los menús de la emisora: los cuatro primeros números. */
    private static final Map<String, String> SITIO = new HashMap<>();
    static {
        for (String s : """
                0101 RADIO SETTING → MODE SSB
                0102 RADIO SETTING → MODE AM
                0103 RADIO SETTING → MODE FM
                0104 RADIO SETTING → MODE DATA
                0105 RADIO SETTING → MODE RTTY
                0106 RADIO SETTING → DIGITAL
                0201 CW SETTING → MODE CW
                0202 CW SETTING → KEYER
                0301 OPERATION SETTING → GENERAL
                0302 OPERATION SETTING → BAND/SCAN
                0303 OPERATION SETTING → RX DSP
                0304 OPERATION SETTING → TX AUDIO
                0305 OPERATION SETTING → TX GNRL
                0306 OPERATION SETTING → KEY/DIAL
                0307 OPERATION SETTING → OPTION
                0401 DISPLAY SETTING → DISPLAY
                0402 DISPLAY SETTING → UNIT
                0403 DISPLAY SETTING → SCOPE
                0404 DISPLAY SETTING → VFO IND COLOR
                0501 EXTENSION SETTING → DATE&TIME
                0502 EXTENSION SETTING → MY POSITION
                0601 APRS SETTING → GENERAL
                0603 APRS SETTING → MY SYMBOL
                0604 APRS SETTING → DIGI PATH
                0701 APRS BEACON → BEACON SET
                0702 APRS BEACON → AUTO BEACON
                0703 APRS BEACON → SmartBeaconing
                0704 APRS BEACON → BEACON TEXT
                0801 APRS FILTER → LIST SETTING
                0802 APRS FILTER → STATION LIST
                0803 APRS FILTER → POPUP
                0804 APRS FILTER → RINGER
                0901 PRESET → PRESET 1
                0902 PRESET → PRESET 2
                0903 PRESET → PRESET 3
                0904 PRESET → PRESET 4
                0905 PRESET → PRESET 5
                """.split("\n")) SITIO.put(s.substring(0, 4), s.substring(5).strip());
    }
    static String sitio(String num) { return SITIO.getOrDefault(num.substring(0, 4), ""); }

    private static final String CTCSS, DCS, VENTANAS, ANCHOS_SSB = "300 Hz/400 Hz/600 Hz/850 Hz/1100 Hz/1200 Hz/1500 Hz/1650 Hz/1800 Hz/1950 Hz/2100 Hz/2250 Hz/2400 Hz/2450 Hz/2500 Hz/2600 Hz/2700 Hz/2800 Hz/2900 Hz/3000 Hz/3200 Hz/3500 Hz/4000 Hz",
            ANCHOS_CW = "50 Hz/100 Hz/150 Hz/200 Hz/250 Hz/300 Hz/350 Hz/400 Hz/450 Hz/500 Hz/600 Hz/800 Hz/1200 Hz/1400 Hz/1700 Hz/2000 Hz/2400 Hz/3000 Hz/3200 Hz/3500 Hz/4000 Hz",
            VOZ = "50 a 3050 Hz/100 a 2900 Hz/200 a 2800 Hz/300 a 2700 Hz/400 a 2600 Hz", ENTRA = "el micro/el USB/el Bluetooth/automático", PTT = "nada/RTS/DTR",
            TECLAS = "LOCK/QMB/MAIN ↔ SUB/V¦M/TUNER/VOX o MOX/MODE/ZIN o SPOT/SPLIT/FINE/NAR/NB/DNR/subir frecuencia/bajar frecuencia/subir banda/bajar banda/ATT/IPO/DNF/AGC",
            VELOCIDAD = "4800/9600/19200/38400/115200", ESPERA = "10 ms/100 ms/1000 ms/3000 ms";
    static {
        StringBuilder c = new StringBuilder(), d = new StringBuilder(), v = new StringBuilder("no");
        for (int t : YaesuTodoModo.CTCSS) c.append(c.length() == 0 ? "" : "/").append(YaesuTodoModo.hz(t)).append(" Hz");
        for (int t : YaesuTodoModo.DCS) d.append(d.length() == 0 ? "" : "/").append(String.format("%03d", t));
        for (int s = 2; s <= 60; s++) v.append('/').append(s).append(" s");
        CTCSS = c.toString();
        DCS = d.toString();
        VENTANAS = v.append("/hasta tocarla").toString();
    }

    private static final StringBuilder SB = new StringBuilder();
    private static void f(int grupo, String num, String yaesu, String nombre, String valores, String fabrica) {
        SB.append(num).append('|').append(yaesu).append('|').append(nombre).append('|').append(valores).append('|').append(fabrica).append('|').append(grupo).append('\n');
    }
    private static String l(int cifras, String op) { return "L," + cifras + ",0," + op; }
    /** Los once primeros son los mismos en todos los modos: lo que tarda el AGC y los cortes cambian de fábrica. */
    private static void comunes(int grupo, String pre, String agc, String corte) {
        String[] a = agc.split(" "), c = corte.split(" ");
        String nivel = "S,3,-20,10,1,dB", tarda = "N,4,20,4000,20,ms";
        f(grupo, pre + "01", "AF TREBLE GAIN", "Al escuchar, agudos", nivel, "+00");
        f(grupo, pre + "02", "AF MIDDLE TONE GAIN", "Al escuchar, medios", nivel, "+00");
        f(grupo, pre + "03", "AF BASS GAIN", "Al escuchar, graves", nivel, "+00");
        f(grupo, pre + "04", "AGC FAST DELAY", "AGC rápido: lo que tarda en soltar", tarda, a[0]);
        f(grupo, pre + "05", "AGC MID DELAY", "AGC medio: lo que tarda en soltar", tarda, a[1]);
        f(grupo, pre + "06", "AGC SLOW DELAY", "AGC lento: lo que tarda en soltar", tarda, a[2]);
        cortes(grupo, pre, 7, c);
        f(grupo, pre + "11", "USB OUT LEVEL", "Volumen de lo que sale por el USB", "N,3,0,100,1", "050");
    }
    private static void cortes(int grupo, String pre, int n, String[] c) {
        f(grupo, pre + String.format("%02d", n), "LCUT FREQ", "Corte de graves", "LC", c[0]);
        f(grupo, pre + String.format("%02d", n + 1), "LCUT SLOPE", "Corte de graves: pendiente", l(1, "6 dB/18 dB"), c[1]);
        f(grupo, pre + String.format("%02d", n + 2), "HCUT FREQ", "Corte de agudos", "HC", c[2]);
        f(grupo, pre + String.format("%02d", n + 3), "HCUT SLOPE", "Corte de agudos: pendiente", l(1, "6 dB/18 dB"), c[3]);
    }
    private static void entrada(int grupo, String pre, int n) {
        f(grupo, pre + String.format("%02d", n), "MOD SOURCE", "Al transmitir, el sonido entra por", l(1, ENTRA), "3");
        f(grupo, pre + String.format("%02d", n + 1), "USB MOD GAIN", "Nivel de lo que entra por el USB", "N,3,0,100,1", "050");
        f(grupo, pre + String.format("%02d", n + 2), "RPTT SELECT", "Quién la pone a transmitir por el USB", l(1, PTT), "0");
    }

    static final String FILAS;
    static {
        // ---- RADIO SETTING
        comunes(1, "0101", "0300 1000 3000", "01 0 47 0");
        f(1, "010112", "TX BPF SEL", "Ancho de la voz al transmitir", l(1, VOZ), "1");
        entrada(1, "0101", 13);
        f(1, "010116", "NAR WIDTH", "Ancho del filtro con NAR", l(2, ANCHOS_SSB), "06");
        f(1, "010117", "CW AUTO MODE", "Manipular CW estando en SSB", l(1, "no/solo en 50 MHz/sí"), "0");
        comunes(2, "0102", "1000 2000 4000", "00 0 00 0");
        f(2, "010212", "TX BPF SEL", "Ancho de la voz al transmitir", l(1, VOZ), "0");
        entrada(2, "0102", 13);
        comunes(3, "0103", "0020 0240 0500", "05 1 47 1");
        entrada(3, "0103", 12);
        f(3, "010315", "RPT SHIFT", "Repetidores: hacia dónde transmite", l(1, "resta (−)/no se separa/suma (+)/automático (ARS)"), "3");
        f(3, "010316", "RPT SFT FREQ (28MHz)", "Repetidores de 28 MHz: separación", "N,4,0,1000,10,kHz", "0100");
        f(3, "010317", "RPT SFT FREQ (50MHz)", "Repetidores de 50 MHz: separación", "N,4,0,4000,10,kHz", "0500");
        f(3, "010318", "RPT SFT FREQ (144MHz)", "Repetidores de 2 m: separación", "N,4,0,2000,1,kHz,,0,50", "0012/0000");
        f(3, "010319", "RPT SFT FREQ (430MHz)", "Repetidores de 70 cm: separación", "N,4,0,2000,1,kHz,,0,50", "0100");
        f(3, "010320", "SQL TYPE", "Subtono", l(1, "no/al transmitir (ENC)/también al recibir (TSQ)/DCS/PR FREQ/REV TONE"), "0");
        f(3, "010321", "TONE FREQ", "Subtono: cuál", l(2, CTCSS), "12");
        f(3, "010322", "DCS CODE", "DCS: código", l(3, DCS), "000");
        f(3, "010323", "DCS RX REVERSE", "DCS al recibir", l(1, "normal/al revés/los dos"), "0");
        f(3, "010324", "DCS TX REVERSE", "DCS al transmitir", l(1, "normal/al revés"), "0");
        f(3, "010325", "PR FREQ", "PR FREQ: tono", "N,4,300,3000,100,Hz", "1600");
        f(3, "010326", "DTMF DELAY", "DTMF: lo que espera antes de los tonos", l(1, "50 ms/250 ms/450 ms/750 ms/1000 ms"), "2");
        f(3, "010327", "DTMF SPEED", "DTMF: lo que dura cada tono", l(1, "50 ms/100 ms"), "0");
        comunes(4, "0104", "0160 0500 1500", "01 1 51 1");
        f(4, "010412", "TX BPF SEL", "Ancho al transmitir", l(1, VOZ), "0");
        entrada(4, "0104", 13);
        f(4, "010416", "NAR WIDTH", "Ancho del filtro con NAR", l(2, ANCHOS_CW), "05");
        f(4, "010417", "PSK TONE", "PSK: tono", l(1, "1000 Hz/1500 Hz/2000 Hz"), "0");
        f(4, "010418", "DATA SHIFT (SSB)", "Desplazamiento de la portadora", "N,4,0,3000,10,Hz", "1500");
        comunes(5, "0105", "0160 0500 1500", "05 1 47 1");
        f(5, "010512", "RPTT SELECT", "Quién la pone a transmitir por el USB", l(1, PTT), "0");
        f(5, "010513", "NAR WIDTH", "Ancho del filtro con NAR", l(2, ANCHOS_CW), "05");
        f(5, "010514", "MARK FREQUENCY", "Tono de marca", l(1, "1275 Hz/2125 Hz"), "1");
        f(5, "010515", "SHIFT FREQUENCY", "Separación entre los dos tonos", l(1, "170 Hz/200 Hz/425 Hz/850 Hz"), "0");
        f(5, "010516", "POLARITY TX", "Polaridad al transmitir", l(1, "normal/al revés"), "0");
        f(6, "010601", "DIGITAL POPUP", "Cuánto se ve quién está hablando", l(2, VENTANAS), "09");
        f(6, "010602", "LOCATION SERVICE", "Mandar tu posición al hablar", l(1, "no/sí"), "1");
        f(6, "010603", "STANDBY BEEP", "Pitido cuando el otro suelta el PTT", l(1, "no/sí"), "1");
        // ---- CW SETTING
        comunes(7, "0201", "0160 0500 1500", "04 1 11 1");
        f(7, "020112", "RPTT SELECT", "Quién la pone a transmitir por el USB", l(1, PTT), "0");
        f(7, "020113", "NAR WIDTH", "Ancho del filtro con NAR", l(2, ANCHOS_CW), "04");
        f(7, "020114", "PC KEYING", "CW desde el ordenador", l(1, "no/RTS/DTR"), "0");
        f(7, "020115", "CW BK-IN TYPE", "Break-in", l(1, "SEMI/FULL"), "0");
        f(7, "020116", "CW FREQ DISPLAY", "Frecuencia que enseña en CW", l(1, "la misma que en SSB/con el tono sumado"), "1");
        f(7, "020117", "QSK DELAY TIME", "QSK: retardo", l(1, "15 ms/20 ms/25 ms/30 ms"), "0");
        f(7, "020118", "CW INDICATOR", "Barra para sintonizar en CW", l(1, "no/sí"), "1");
        f(8, "020201", "KEYER TYPE", "Tipo de manipulador", l(1, "apagado/BUG/ELEKEY-A/ELEKEY-B/ELEKEY-Y/ACS"), "3");
        f(8, "020202", "KEYER DOT/DASH", "Palas del manipulador", l(1, "normal/al revés"), "0");
        f(8, "020203", "CW WEIGHT", "Proporción entre raya y punto", l(2, "2,5/2,6/2,7/2,8/2,9/3,0/3,1/3,2/3,3/3,4/3,5/3,6/3,7/3,8/3,9/4,0/4,1/4,2/4,3/4,4/4,5"), "05");
        f(8, "020204", "NUMBER STYLE", "Concursos: cifras abreviadas", l(1, "1290/AUNO/AUNT/A2NO/A2NT/12NO/12NT"), "0");
        f(8, "020205", "CONTEST NUMBER", "Concursos: número siguiente", "N,4,1,9999,1", "0001");
        for (int i = 1; i <= 5; i++) f(8, String.format("0202%02d", 5 + i), "CW MEMORY " + i, "Memoria de CW " + i, l(1, "texto/mensaje"), "0");
        f(8, "020211", "REPEAT INTERVAL", "Repetir un mensaje: cada cuánto", "N,2,1,60,1,s", "05");
        // ---- OPERATION SETTING
        f(9, "030101", "BEEP LEVEL", "Volumen de los pitidos", "N,3,0,100,1", "030");
        f(9, "030102", "RF/SQL VR", "Qué hace el mando RF / SQL", l(1, "RF/SQL/SQL en FM y RF en lo demás"), "2");
        f(9, "030103", "TUN/LIN PORT SELECT", "Qué hay en la toma TUNER/LINEAR", "!" + l(1, "OPTION (acoplador o SPA-1)/BAND DATA (lineal)/CAT-3/GPO"), "0");
        f(9, "030104", "TUNER SELECT", "Acoplador que tiene enchufado", l(1, "el externo o el del SPA-1/ATAS"), "0");
        f(9, "030105", "CAT-1 RATE", "Velocidad del CAT-1 (el de Bitácora 26)", "!" + l(1, VELOCIDAD), "3");
        f(9, "030106", "CAT-1 TIME OUT TIMER", "CAT-1: lo que espera una orden", l(1, ESPERA), "0");
        f(9, "030107", "CAT-1 CAT-3 STOP BIT", "CAT-1 y CAT-3: bits de parada", "!" + l(1, "1/2"), "0");
        f(9, "030108", "CAT-2 RATE", "Velocidad del CAT-2 (USB)", "!" + l(1, VELOCIDAD), "0");
        f(9, "030109", "CAT-2 TIME OUT TIMER", "CAT-2: lo que espera una orden", l(1, ESPERA), "0");
        f(9, "030110", "CAT-3 RATE", "Velocidad del CAT-3 (TUNER/LINEAR)", "!" + l(1, VELOCIDAD), "3");
        f(9, "030111", "CAT-3 TIME OUT TIMER", "CAT-3: lo que espera una orden", l(1, ESPERA), "0");
        f(9, "030112", "TX TIME OUT TIMER", "Tiempo máximo transmitiendo", "N,2,0,30,1,min,sin límite", "00");
        f(9, "030113", "REF FREQ FINE ADJ", "Ajuste fino de la frecuencia", "S,3,-25,25,1", "+00");
        f(9, "030114", "CHARGE CONTROL", "Cargar la batería", l(1, "no/sí"), "1");
        f(9, "030115", "SUB BAND MUTE", "Callar el receptor que no se usa", l(1, "no/sí"), "0");
        f(9, "030116", "SPEAKER SELECT", "Por qué altavoz se oye", l(1, "automático/el de dentro/los dos"), "2");
        f(9, "030117", "DITHER", "Quitar señales falsas del receptor", l(1, "no/sí"), "1");
        f(10, "030201", "QMB CH", "Memorias rápidas (QMB)", l(1, "5/10"), "0");
        f(10, "030202", "BAND STACK", "Recordar lo último de cada banda", l(1, "no/sí"), "1");
        f(10, "030203", "BAND EDGE", "Avisar en los bordes de la banda", l(1, "no/sí"), "0");
        f(10, "030204", "SCAN RESUME", "Al encontrar una señal buscando", l(1, "sigue cuando se va/se queda/sigue a 1 s/sigue a los 3 s/sigue a los 5 s"), "0");
        f(11, "030301", "IF NOTCH WIDTH", "NOTCH: ancho", l(1, "estrecho/ancho"), "1");
        f(11, "030302", "NB REJECTION", "NB: cuánto baja los ruidos", l(1, "poco/medio/mucho"), "1");
        f(11, "030303", "NB WIDTH", "NB: lo que duran los ruidos que quita", l(1, "poco/medio/mucho"), "1");
        f(11, "030304", "APF WIDTH", "APF: ancho", l(1, "estrecho/medio/ancho"), "1");
        f(11, "030305", "CONTOUR LEVEL", "CONTOUR: cuánto sube o baja", "S,3,-40,20,1", "-15");
        f(11, "030306", "CONTOUR WIDTH", "CONTOUR: ancho", "N,2,1,11,1", "10");
        f(12, "030401", "AMC RELEASE TIME", "AMC: lo que tarda en soltar", l(1, "rápido/medio/lento"), "1");
        String[] z = {"graves", "medios", "agudos"}, q = {"F,100,7", "F,700,9", "F,1500,18"};
        for (int j = 0; j < 2; j++) for (int i = 0; i < 3; i++) {
            String n = (j == 0 ? z[i].substring(0, 1).toUpperCase() + z[i].substring(1) : "Con procesador, " + z[i]), e = (j == 0 ? "PRMTRC EQ" : "P PRMTRC EQ") + (i + 1), a = j == 1 ? i == 0 ? "02" : "01" : "10";
            int k = 2 + j * 9 + i * 3;
            f(12, String.format("0304%02d", k), e + " FREQ", n + ": tono", q[i], "00");
            f(12, String.format("0304%02d", k + 1), e + " LEVEL", n + ": nivel", "S,3,-20,10,1,dB", j == 0 ? "+05" : "+00");
            f(12, String.format("0304%02d", k + 2), e + " BWTH", n + ": ancho", "N,2,1,10,1", a);
        }
        String decimas = ",1,W,,1";
        f(13, "030501", "MAX POWER (BATTERY)", "Potencia con batería (sin el SPA-1)", "N,3,5,60" + decimas, "060");
        f(13, "030502", "QRP MODE", "Modo QRP (sin el SPA-1)", l(1, "no/sí"), "0");
        f(13, "030503", "HF MAX POWER", "Potencia en HF (sin el SPA-1)", "N,3,5,100" + decimas, "100");
        f(13, "030504", "50M MAX POWER", "Potencia en 50 MHz (sin el SPA-1)", "N,3,5,100" + decimas, "100");
        f(13, "030505", "70M MAX POWER", "Potencia en 70 MHz (sin el SPA-1)", "N,3,5,60" + decimas, "060");
        f(13, "030506", "144M MAX POWER", "Potencia en 2 m (sin el SPA-1)", "N,3,5,100" + decimas, "100");
        f(13, "030507", "430M MAX POWER", "Potencia en 70 cm (sin el SPA-1)", "N,3,5,100" + decimas, "100");
        f(13, "030508", "AM HF/50 MAX POWER", "Potencia en AM (sin el SPA-1)", "N,3,5,25" + decimas, "025");
        f(13, "030509", "AM V/U MAX POWER", "En AM, 2 m y 70 cm (sin el SPA-1)", "N,3,5,25" + decimas, "025");
        f(13, "030510", "VOX SELECT", "VOX: quién lo dispara", l(1, "el micro/el USB/el Bluetooth"), "0");
        f(13, "030511", "EMERGENCY FREQ TX", "Frecuencia de emergencia de Alaska", l(1, "no/sí"), "0");
        f(13, "030512", "TX INHIBIT", "No dejar que transmita", l(1, "no/sí"), "0");
        f(13, "030513", "METER DETECTOR", "Medidores: qué enseñan", l(1, "la media/los picos"), "0");
        f(14, "030601", "SSB/CW DIAL STEP", "Paso del dial en SSB y CW", l(1, "5 Hz/10 Hz/20 Hz"), "2");
        f(14, "030602", "RTTY/PSK DIAL STEP", "Paso del dial en RTTY y PSK", l(1, "5 Hz/10 Hz/20 Hz"), "1");
        f(14, "030603", "FM DIAL STEP", "Paso del dial en FM", l(1, "5 kHz/6,25 kHz/10 kHz/12,5 kHz/20 kHz/25 kHz/automático"), "6");
        f(14, "030604", "CH STEP", "Salto de canal", l(1, "1 kHz/2,5 kHz/5 kHz/10 kHz"), "3");
        f(14, "030605", "AM CH STEP", "Salto de canal en AM", l(1, "2,5 kHz/5 kHz/9 kHz/10 kHz/12,5 kHz/25 kHz"), "1");
        f(14, "030606", "FM CH STEP", "Salto de canal en FM", l(1, "5 kHz/6,25 kHz/10 kHz/12,5 kHz/20 kHz/25 kHz"), "0");
        f(14, "030607", "MAIN STEPS PER REV.", "Dial: pasos en una vuelta", l(1, "50/100/200"), "2");
        String[] deFabrica = {"00", "01", "15", "03"};
        for (int i = 1; i <= 4; i++) f(14, "0306" + String.format("%02d", 7 + i), "MIC P" + i, "Micro, tecla P" + i, l(2, TECLAS), deFabrica[i - 1]);
        f(14, "030612", "MIC UP", "Micro, tecla UP", l(2, TECLAS), "13");
        f(14, "030613", "MIC DOWN", "Micro, tecla DOWN", l(2, TECLAS), "14");
        f(14, "030614", "MIC SCAN", "Buscar señales con las teclas del micro", l(1, "no/sí"), "1");
        String acoplador = l(1, "el del SPA-1/el del SPA-1, rápido/uno externo/ATAS"), vatios = ",1,W";
        f(15, "030701", "TUNER TYPE SEL ANT1", "Acoplador de la antena 1", acoplador, "0");
        f(15, "030702", "TUNER TYPE SEL ANT2", "Acoplador de la antena 2", acoplador, "0");
        f(15, "030703", "ANT2 OPERATION", "Para qué se usa la antena 2", l(1, "TRX/TX: ANT1, RX: ANT2/TRX: ANT1, RX: ANT2"), "0");
        f(15, "030704", "HF ANT SELECT", "Antena de HF en uso", l(1, "antena 1/antena 2"), "0");
        f(15, "030705", "HF MAX POWER", "Potencia en HF (con el SPA-1)", "N,3,5,100" + vatios, "100");
        f(15, "030706", "50M MAX POWER", "Potencia en 50 MHz (con el SPA-1)", "N,3,5,100" + vatios, "100");
        f(15, "030707", "70M MAX POWER", "Potencia en 70 MHz (con el SPA-1)", "N,3,5,50" + vatios, "050");
        f(15, "030708", "144M MAX POWER", "Potencia en 2 m (con el SPA-1)", "N,3,5,50" + vatios, "050");
        f(15, "030709", "430M MAX POWER", "Potencia en 70 cm (con el SPA-1)", "N,3,5,50" + vatios, "050");
        f(15, "030710", "AM MAX POWER", "Potencia en AM (con el SPA-1)", "N,3,5,25" + vatios, "025");
        f(15, "030711", "AM V/U MAX POWER", "En AM, 2 m y 70 cm (con el SPA-1)", "N,3,5,13" + vatios, "013");
        f(15, "030712", "GPS", "GPS", l(1, "no/sí"), "0");
        f(15, "030713", "GPS PINNING", "GPS: posición fija si no te mueves", l(1, "no/sí"), "1");
        f(15, "030714", "GPS BAUDRATE", "GPS: velocidad", l(1, VELOCIDAD), "1");
        // ---- DISPLAY SETTING
        f(16, "040102", "MY CALL TIME", "Al encender, cuánto se ve tu indicativo", l(1, "no/1 s/2 s/3 s/4 s/5 s"), "1");
        f(16, "040103", "POP-UP TIME", "Cuánto se ven los avisos", l(1, "poco/medio/mucho"), "1");
        f(16, "040104", "SCREEN SAVER", "Salvapantallas", l(1, "no/1 min/2 min/5 min/15 min/30 min/60 min"), "6");
        f(16, "040105", "SCREEN SAVER (BATTERY)", "Salvapantallas, con batería", l(1, "no/1 min/2 min/5 min/15 min/30 min/60 min"), "3");
        f(16, "040106", "SAVER TYPE", "Salvapantallas: cómo es", l(1, "el logotipo/baja el brillo/apaga la pantalla"), "2");
        StringBuilder horas = new StringBuilder("no");
        for (int i = 1; i <= 24; i++) horas.append('/').append(i % 2 == 0 ? "" + i / 2 : i / 2 + ",5").append(" h");
        f(16, "040107", "AUTO POWER OFF", "Apagado automático", l(2, horas.toString()), "00");
        f(16, "040108", "LED DIMMER", "Brillo de las luces", "N,2,0,20,1,,apagadas", "20");
        f(16, "040401", "VMI COLOR VFO", "Luz del dial, en un VFO", l(1, "azul/verde/blanco/ninguno"), "0");
        f(16, "040402", "VMI COLOR MEMORY", "Luz del dial, en una memoria", l(1, "azul/verde/blanco/ninguno"), "2");
        f(16, "040403", "VMI COLOR CLAR", "Luz del dial, con el clarificador", l(1, "rojo/ninguno"), "0");
        f(17, "040201", "POSITION UNIT", "Posición", l(1, "MM.MM'/MM'SS\""), "");
        f(17, "040202", "DISTANCE UNIT", "Distancia", l(1, "kilómetros/millas"), "");
        f(17, "040203", "SPEED UNIT", "Velocidad", "!" + l(1, "km¦h/nudos/mph/mph"), "");   // el manual le da el 3 a mph, y Hamlib el 2
        f(17, "040204", "ALTITUDE UNIT", "Altura", l(1, "metros/pies"), "");
        f(17, "040205", "TEMP UNIT", "Temperatura", l(1, "°C/°F"), "");
        f(17, "040206", "RAIN UNIT", "Lluvia", l(1, "milímetros/pulgadas"), "");
        f(17, "040207", "WIND UNIT", "Viento", "!" + l(1, "m¦s/mph/mph"), "");
        f(18, "040301", "RBW", "Espectro: detalle", l(1, "mucho/medio/poco"), "0");
        f(18, "040302", "SCOPE CTR", "Espectro: qué va en el centro", l(1, "el filtro/la portadora"), "1");
        f(18, "040303", "2D DISP SENSITIVITY", "Espectro 2D: sensibilidad", l(1, "normal/alta"), "1");
        f(18, "040304", "3DSS DISP SENSITIVITY", "Espectro 3DSS: sensibilidad", l(1, "normal/alta"), "1");
        f(18, "040305", "AVERAGE", "Espectro: hacer la media", l(1, "no/de 2/de 4/de 8"), "0");
        // ---- EXTENSION SETTING
        f(19, "050101", "TIME ZONE", "Diferencia con la hora UTC", "S,4,-120,140,5,h,0 (UTC),1", "+000");
        f(19, "050107", "GPS TIME SET", "Poner en hora con el GPS", l(1, "automático/a mano"), "0");
        f(19, "050201", "MY POSITION", "Tu posición", l(1, "la del GPS/la escrita a mano"), "0");
        // ---- APRS
        f(20, "060101", "MODEM SELECT", "APRS (módem)", l(1, "apagado/automático/en el MAIN/en el SUB"), "");
        f(20, "060102", "MODEM TYPE", "Velocidad del módem", l(1, "1200/9600"), "");
        f(20, "060103", "AF MUTE", "Callar el sonido de los paquetes", l(1, "no/sí"), "");
        f(20, "060104", "TX DELAY", "Lo que espera antes de mandar", l(1, "100 ms/200 ms/300 ms/400 ms/500 ms/750 ms/1000 ms"), "");
        f(20, "060301", "MY SYMBOL", "Tu símbolo en el mapa", l(1, "ICON 1/ICON 2/ICON 3/USER"), "");
        f(20, "060401", "DIGI PATH SELECT", "Repetidores digitales", l(1, "no/WIDE1-1/WIDE1-1 y WIDE2-1"), "");
        f(21, "070101", "BEACON TYPE", "Baliza", l(1, "no/automática/SmartBeaconing"), "");
        f(21, "070102", "INFO AMBIGUITY", "Cifras de tu posición que se callan", l(1, "ninguna/1/2/3/4"), "");
        f(21, "070103", "INFO SPEED/COURSE", "Mandar la velocidad y el rumbo", l(1, "no/sí"), "");
        f(21, "070104", "INFO ALTITUDE", "Mandar la altura", l(1, "no/sí"), "");
        f(21, "070105", "POSITION COMMENT", "Comentario de la posición",
                l(2, "Off Duty/En Route/In Service/Returning/Committed/Special/Priority/Custom 0/Custom 1/Custom 2/Custom 3/Custom 4/Custom 5/Custom 6"), "");   // el 14, EMERGENCY!, solo en la emisora
        f(21, "070106", "EMERGENCY", "Baliza de EMERGENCIA", "!" + l(1, "no/sí"), "");
        f(21, "070201", "INTERVAL TIME", "Baliza automática: cada cuánto", l(1, "30 s/1 min/2 min/3 min/5 min/10 min/15 min/20 min/30 min/60 min"), "");
        f(21, "070202", "PROPORTIONAL PATHING", "Alternar los repetidores digitales", l(1, "no/sí"), "");
        f(21, "070203", "DECAY", "Parado, mandar cada vez menos", l(1, "no/sí"), "");
        f(21, "070204", "AUTO LOW SPEED", "Baliza automática: parado, por debajo de", "N,2,1,99,1", "");
        f(21, "070205", "BEACON DELAY", "Esperar si la frecuencia está ocupada", "N,3,5,180,1,s", "");
        f(21, "070301", "LOW SPEED", "SmartBeaconing: velocidad baja", "N,2,2,30,1", "");
        f(21, "070302", "HIGH SPEED", "SmartBeaconing: velocidad alta", "N,2,3,90,1", "");
        f(21, "070303", "SLOW RATE", "SmartBeaconing: cada cuánto, despacio", "N,3,1,100,1,min", "");
        f(21, "070304", "FAST RATE", "SmartBeaconing: cada cuánto, deprisa", "N,3,10,180,1,s", "");
        f(21, "070305", "TURN ANGLE", "SmartBeaconing: giro que cuenta", "N,2,5,90,1,°", "");
        f(21, "070306", "TURN SLOPE", "SmartBeaconing: giro según la velocidad", "N,3,1,255,1", "");
        f(21, "070307", "TURN TIME", "SmartBeaconing: tiempo entre giros", "N,3,5,180,1,s", "");
        f(21, "070401", "STATUS TEXT SELECT", "Texto que acompaña a la baliza", l(1, "ninguno/texto 1/texto 2/texto 3/texto 4/texto 5"), "");
        f(21, "070402", "STATUS TEXT TX RATE", "Mandar el texto", l(1, "siempre/1 de cada 2/1 de cada 3/1 de cada 4/1 de cada 5/1 de cada 6/1 de cada 7/1 de cada 8"), "");
        f(21, "070403", "BEACON FREQUENCY", "Decir tu frecuencia de voz", l(1, "no/la frecuencia/con el subtono y la separación"), "");
        f(22, "080101", "LIST SORT", "Lista de estaciones: por", l(1, "hora/indicativo/distancia"), "");
        String[] que = {"Mic-E", "POSITION", "WEATHER", "OBJECT", "ITEM", "STATUS", "OTHER", "ALTNET"},
                nom = {"las Mic-E", "las de posición", "las del tiempo", "los objetos", "los elementos (item)", "los textos", "las demás", "las de otras redes (ALTNET)"};
        for (int i = 0; i < que.length; i++) f(22, "08020" + (i + 1), que[i], "En la lista, " + nom[i], l(1, "no/sí"), "");
        f(22, "080301", "POPUP BEACON", "Al llegar una baliza, cuánto se ve", l(1, "no/3 s/5 s/10 s/hasta tocarla"), "");
        f(22, "080302", "POPUP MESSAGE", "Al llegar un mensaje, cuánto se ve", l(1, "no/3 s/5 s/10 s/hasta tocarlo"), "");
        f(22, "080303", "POPUP MY PACKET", "Ver los tuyos que repiten otros", l(1, "no/sí"), "");
        String[] ring = {"TX BEACON", "RX BEACON", "TX MESSAGE", "RX MESSAGE", "MY PACKET"}, suena = {"mandar la baliza", "recibir una baliza", "mandar un mensaje", "recibir un mensaje", "oír los tuyos repetidos"};
        for (int i = 0; i < ring.length; i++) f(22, "08040" + (i + 1), "RINGER " + ring[i], "Pitido al " + suena[i], l(1, "no/sí"), "");
        // ---- PRESET: los juegos de ajustes para digitales
        for (int p = 1; p <= 5; p++) {
            String pre = "090" + p, t = "N,4,20,4000,20,ms";
            int g = 22 + p;
            f(g, pre + "02", "CAT-1 RATE", "Velocidad del CAT-1", "!" + l(1, VELOCIDAD), "3");
            f(g, pre + "03", "CAT-1 TIME OUT TIMER", "CAT-1: lo que espera una orden", l(1, ESPERA), "0");
            f(g, pre + "04", "CAT-1 CAT-3 STOP BIT", "CAT-1 y CAT-3: bits de parada", "!" + l(1, "1/2"), "0");
            f(g, pre + "05", "AGC FAST DELAY", "AGC rápido: lo que tarda en soltar", t, "0160");
            f(g, pre + "06", "AGC MID DELAY", "AGC medio: lo que tarda en soltar", t, "0500");
            f(g, pre + "07", "AGC SLOW DELAY", "AGC lento: lo que tarda en soltar", t, "1500");
            cortes(g, pre, 8, new String[]{"01", "1", "51", "1"});
            f(g, pre + "12", "USB OUT LEVEL", "Volumen de lo que sale por el USB", "N,3,0,100,1", "050");
            f(g, pre + "13", "TX BPF SEL", "Ancho al transmitir", l(1, VOZ), "0");
            f(g, pre + "14", "MOD SOURCE", "Al transmitir, el sonido entra por", l(1, ENTRA), "3");
            f(g, pre + "15", "USB MOD GAIN", "Nivel de lo que entra por el USB", "N,3,0,100,1", "050");
            f(g, pre + "16", "RPTT SELECT", "Quién la pone a transmitir por el USB", l(1, "nada/RTS/DTR/DAKY"), "1");
        }
        FILAS = SB.toString();
        SB.setLength(0);
    }
    private MenusFtx1() { }
}
