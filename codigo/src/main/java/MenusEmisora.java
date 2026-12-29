// 2.49: los menús de la emisora, desde el ordenador (orden EX de los manuales): Yaesu FT-891 y Kenwood TS-870. La ventana está en VentanaMenus.
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import javax.swing.SwingUtilities;

/**
 * Las tablas de los menús (los de la FT-891 y los 69 de la TS-870) y lo que tiene puesto la emisora conectada.
 * Quien pregunta es el hilo que ya lee los mandos (ControlEmisora.iniciarLecturaEmisora): pide aquí la siguiente tanda.
 * Nada se cambia solo: únicamente lo que se toca en la ventana (o al recuperar una copia, después de confirmarlo).
 */
final class MenusEmisora {

    /** Un menú: su número, su nombre en la emisora, cómo lo llamamos y qué valores admite. */
    static final class Menu {
        final String num, yaesu, nombre, unidad, cero, fabrica;
        final char tipo;                  // N número, S número con signo, L lista
        final int cifras, min, max, paso, base, decimales, grupo, factor;      // factor: lo que vale cada paso de la emisora (2.65: en la FTX-1, 50 kHz)
        final String[] opciones;
        final boolean soloLeer;

        private Menu(String num, String yaesu, String nombre, String que, String fabrica, int grupo) {
            this.num = num;
            this.grupo = grupo;
            this.yaesu = yaesu;
            this.nombre = nombre;
            this.fabrica = fabrica;
            boolean leer = que.startsWith("!");
            soloLeer = leer;
            String[] c = (leer ? que.substring(1) : que).split(",");
            int cif = 1, mi = 0, ma = 0, pa = 1, ba = 0, de = 0, fa = 1;
            String un = "", ce = null;
            String[] op = null;
            switch (c[0]) {
                case "LC" -> { cif = 2; op = cortes(100, 19); }      // corte de graves
                case "HC" -> { cif = 2; op = cortes(700, 67); }      // corte de agudos
                case "F" -> { cif = 2; op = tonos(Integer.parseInt(c[1]), Integer.parseInt(c[2])); }   // ecualizador
                case "T" -> { cif = 4; ba = 1; op = SUBTONOS; }        // TS-870: subtono
                case "P" -> { cif = 4; op = teclas870(); }             // TS-870: qué hace una tecla
                case "L" -> { cif = Integer.parseInt(c[1]); ba = Integer.parseInt(c[2]); op = que.substring(que.indexOf(',', que.indexOf(',', que.indexOf(',') + 1) + 1) + 1).split("/"); for (int i = 0; i < op.length; i++) op[i] = op[i].replace('¦', '/'); }
                default -> {
                    cif = Integer.parseInt(c[1]);
                    mi = Integer.parseInt(c[2]);
                    ma = Integer.parseInt(c[3]);
                    pa = Integer.parseInt(c[4]);
                    if (c.length > 5) un = c[5];
                    if (c.length > 6 && !c[6].isEmpty()) ce = c[6];
                    if (c.length > 7 && !c[7].isEmpty()) de = Integer.parseInt(c[7]);
                    if (c.length > 8) fa = Integer.parseInt(c[8]);
                }
            }
            tipo = op != null ? 'L' : c[0].charAt(0);
            cifras = cif; min = mi; max = ma; paso = pa; base = ba; decimales = de; factor = fa; unidad = un; cero = ce; opciones = op;
        }

        private static String[] cortes(int desde, int cuantos) {
            String[] r = new String[cuantos + 1];
            r[0] = "apagado";
            for (int i = 1; i <= cuantos; i++) r[i] = (desde + (i - 1) * 50) + " Hz";
            return r;
        }

        private static String[] tonos(int desde, int cuantos) {
            String[] r = new String[cuantos + 1];
            r[0] = "apagado";
            for (int i = 1; i <= cuantos; i++) r[i] = (desde + (i - 1) * 100) + " Hz";
            return r;
        }

        private static final String[] SUBTONOS = ("67,0 71,9 74,4 77,0 79,7 82,5 85,4 88,5 91,5 94,8 97,4 100,0 103,5 107,2 110,9 114,8 118,8 123,0 127,3 131,8 136,5 141,3 "
                + "146,2 151,4 156,7 162,2 167,9 173,8 179,9 186,2 192,8 203,5 210,7 218,1 225,7 233,6 241,8 250,3 1750").replace(" ", " Hz ").concat(" Hz").split("(?<=Hz) ");

        /** TS-870: a cada tecla programable se le puede poner un menú (0001 a 0069) o una función (0070 a 0074). */
        private static String[] teclas870() {
            String[] r = new String[75];
            r[0] = "apagada";
            for (int i = 0; i <= 68; i++) r[i + 1] = String.format("menú %02d", i);
            String[] f = {"ENTER", "TF-SET", "1MHz", "FINE", "función 73"};
            System.arraycopy(f, 0, r, 70, 5);
            return r;
        }

        /** «16-01» en la FT-891, «24» en la TS-870: como sale en la emisora. En la FTX-1 no lleva número: se dice dónde está (MenusFtx1.sitio). */
        String numero() { return num.length() == 4 ? num.substring(0, 2) + "-" + num.substring(2) : num.length() == 6 ? num.substring(0, 2) + "-" + num.substring(2, 4) + "-" + num.substring(4) : num.substring(1); }
        int grupo() { return grupo; }

        /** El valor en número (en las listas, qué opción es), o null si eso no es un valor suyo. */
        Integer valor(String crudo) {
            if (crudo == null) return null;
            String t = crudo.trim();
            if (tipo == 'S' ? !t.matches("[+-]\\d{" + (cifras - 1) + "}") : !t.matches("\\d{" + cifras + "}")) return null;
            int v = Integer.parseInt(t.startsWith("+") ? t.substring(1) : t);
            if (tipo == 'L') { v -= base; return v < 0 || v >= opciones.length ? null : v; }
            return v < min || v > max ? null : v;
        }

        /** Al revés: cómo se le escribe a la emisora. */
        String crudo(int v) {
            if (tipo == 'S') return String.format("%s%0" + (cifras - 1) + "d", v < 0 ? "-" : "+", Math.abs(v));
            return String.format("%0" + cifras + "d", tipo == 'L' ? v + base : v);
        }

        /** Para leerlo: «50 W», «+5 kHz», «apagado»… */
        String texto(String crudo) {
            Integer v = valor(crudo);
            if (v == null) return crudo == null ? "—" : crudo.trim();
            return texto(v);
        }

        String texto(int v) {
            if (tipo == 'L') return opciones[v];
            if (v == 0 && cero != null) return cero;
            String n = decimales > 0 ? String.format(Locale.GERMANY, "%." + decimales + "f", Math.abs(v) / Math.pow(10, decimales)) : String.valueOf(Math.abs(v) * factor);
            if (tipo == 'S' && v != 0) n = (v < 0 ? "−" : "+") + n;
            return unidad.isEmpty() ? n : n + " " + unidad;
        }

        /** ¿Está como viene de fábrica? (en algunos, según el país, hay dos valores de fábrica) */
        boolean deFabrica(String crudo) {
            Integer v = valor(crudo);
            if (v == null || fabrica.isEmpty()) return true;
            for (String f : fabrica.split("/")) if (v.equals(valor(f))) return true;
            return false;
        }
        String valorFabrica() { return fabrica.split("/")[0]; }
        @Override public String toString() { return numero() + " " + yaesu; }
    }

    // número | nombre en la emisora | nombre en castellano | valores | de fábrica       (! = solo se lee)
    // Tablas del manual CAT (orden EX) y del manual de usuario de Yaesu. 17-01 (RESET) no está: borra ajustes y se hace en la emisora.
    private static final String FT891 = """
            0101|AGC FAST DELAY|AGC rápido: lo que tarda en soltar|N,4,20,4000,20,ms|0300
            0102|AGC MID DELAY|AGC medio: lo que tarda en soltar|N,4,20,4000,20,ms|0700
            0103|AGC SLOW DELAY|AGC lento: lo que tarda en soltar|N,4,20,4000,20,ms|3000
            0201|LCD CONTRAST|Contraste de la pantalla|N,2,1,15,1|08
            0202|DIMMER BACKLIT|Brillo de la luz de las teclas|N,2,1,15,1|08
            0203|DIMMER LCD|Brillo de la pantalla|N,2,1,15,1|08
            0204|DIMMER TX/BUSY|Brillo de la luz TX / BUSY|N,2,1,15,1|08
            0205|PEAK HOLD|Cuánto se queda el pico en el medidor|L,1,0,apagado/0,5 s/1 s/2 s|0
            0206|ZIN LED|Luz de sintonía (ZIN)|L,1,0,no/sí|0
            0207|POP-UP MENU|Dónde sale el menú rápido|L,1,0,arriba/abajo|1
            0301|DVS RX OUT LVL|Mensajes de voz: volumen al oírlos|N,3,0,100,1|050
            0302|DVS TX OUT LVL|Mensajes de voz: volumen al emitirlos|N,3,0,100,1|050
            0401|KEYER TYPE|Tipo de manipulador|L,1,0,apagado/BUG/ELEKEY-A/ELEKEY-B/ELEKEY-Y/ACS|3
            0402|KEYER DOT/DASH|Palas del manipulador|L,1,0,normal/al revés|0
            0403|CW WEIGHT|Proporción entre raya y punto|N,2,25,45,1,,,1|30
            0404|BEACON INTERVAL|Baliza: cada cuánto se repite|N,3,0,690,1,s,apagada|000
            0405|NUMBER STYLE|Concursos: cifras abreviadas|L,1,0,1290/AUNO/AUNT/A2NO/A2NT/12NO/12NT|0
            0406|CONTEST NUMBER|Concursos: número siguiente|N,4,0,9999,1|0001
            0407|CW MEMORY 1|Memoria de CW 1|L,1,0,texto/mensaje|0
            0408|CW MEMORY 2|Memoria de CW 2|L,1,0,texto/mensaje|0
            0409|CW MEMORY 3|Memoria de CW 3|L,1,0,texto/mensaje|0
            0410|CW MEMORY 4|Memoria de CW 4|L,1,0,texto/mensaje|0
            0411|CW MEMORY 5|Memoria de CW 5|L,1,0,texto/mensaje|0
            0501|NB WIDTH|NB: lo que duran los ruidos que quita|L,1,0,1 ms/3 ms/10 ms|1
            0502|NB REJECTION|NB: cuánto los baja|L,1,0,10 dB/30 dB/50 dB|1
            0503|NB LEVEL|NB: nivel|N,2,0,10,1|05
            0504|BEEP LEVEL|Volumen de los pitidos|N,3,0,100,1|030
            0505|RF/SQL VR|Qué hace el mando RF / SQL|L,1,0,RF/SQL|0
            0506|CAT RATE|Velocidad del CAT|!L,1,0,4800/9600/19200/38400|0
            0507|CAT TOT|Lo que espera una orden del CAT|L,1,0,10 ms/100 ms/1000 ms/3000 ms|0
            0508|CAT RTS|Señal RTS del CAT|!L,1,0,no/sí|1
            0509|MEM GROUP|Memorias por grupos|L,1,0,no/sí|0
            0510|FM SETTING|Ver la lista FM SETTING|L,1,0,no/sí|0
            0511|REC SETTING|Ver la lista REC SETTING (voz)|L,1,0,no/sí|0
            0512|ATAS SETTING|Ver la lista ATAS SETTING|L,1,0,no/sí|0
            0513|QUICK SPL FREQ|SPLIT rápido: cuánto se separa|S,3,-20,20,1,kHz|+05
            0514|TX TOT|Tiempo máximo transmitiendo|N,2,0,30,1,min,sin límite|10/00
            0515|MIC SCAN|Buscar señales con las teclas del micro|L,1,0,no/sí|1
            0516|MIC SCAN RESUME|Al encontrar una señal buscando|L,1,0,se queda/sigue a los 5 s|1
            0517|REF FREQ ADJ|Ajuste fino de la frecuencia|S,3,-25,25,1|+00
            0518|CLAR SELECT|A qué afecta la tecla CLAR|L,1,0,RX/TX/RX y TX|0
            0519|APO|Apagado automático|L,1,0,no/1 h/2 h/4 h/6 h/8 h/10 h/12 h|0
            0520|FAN CONTROL|Ventilador|L,1,0,normal/concurso|0
            0601|AM LCUT FREQ|Corte de graves|LC|00
            0602|AM LCUT SLOPE|Corte de graves: pendiente|L,1,0,6 dB/18 dB|0
            0603|AM HCUT FREQ|Corte de agudos|HC|00
            0604|AM HCUT SLOPE|Corte de agudos: pendiente|L,1,0,6 dB/18 dB|0
            0605|AM MIC SELECT|Al transmitir, el sonido entra por|L,1,0,el micro/la toma de atrás|0
            0606|AM OUT LEVEL|Volumen de la toma de atrás|N,3,0,100,1|050
            0607|AM PTT SELECT|Quién la pone a transmitir por detrás|L,1,0,DAKY/RTS/DTR|0
            0701|CW LCUT FREQ|Corte de graves|LC|04
            0702|CW LCUT SLOPE|Corte de graves: pendiente|L,1,0,6 dB/18 dB|1
            0703|CW HCUT FREQ|Corte de agudos|HC|11
            0704|CW HCUT SLOPE|Corte de agudos: pendiente|L,1,0,6 dB/18 dB|1
            0705|CW OUT LEVEL|Volumen de la toma de atrás|N,3,0,100,1|050
            0706|CW AUTO MODE|Manipular CW estando en SSB|L,1,0,no/solo en 50 MHz/sí|0
            0707|CW BFO|Lado por el que se escucha|L,1,0,USB/LSB/automático|0
            0708|CW BK-IN TYPE|Break-in|L,1,0,SEMI/FULL|0
            0709|CW BK-IN DELAY|Break-in: retardo|N,4,30,3000,10,ms|0200
            0710|CW WAVE SHAPE|Suavizado de los puntos y rayas|L,1,1,2 ms/4 ms|2
            0711|CW FREQ DISPLAY|Frecuencia que enseña en CW|L,1,0,la misma que en SSB/con el tono sumado|1
            0712|PC KEYING|CW desde el ordenador|L,1,0,no/DAKY/RTS/DTR|0
            0713|QSK DELAY TIME|QSK: retardo|L,1,0,15 ms/20 ms/25 ms/30 ms|0
            0801|DATA MODE|Tipo de modo de datos|L,1,0,PSK/otros|0
            0802|PSK TONE|PSK: tono|L,1,0,1000 Hz/1500 Hz/2000 Hz|0
            0803|OTHER DISP|Otros: frecuencia que enseña|S,5,-3000,3000,10,Hz|+0000
            0804|OTHER SHIFT|Otros: desplazamiento de la portadora|S,5,-3000,3000,10,Hz|+0000
            0805|DATA LCUT FREQ|Corte de graves|LC|05
            0806|DATA LCUT SLOPE|Corte de graves: pendiente|L,1,0,6 dB/18 dB|1
            0807|DATA HCUT FREQ|Corte de agudos|HC|47
            0808|DATA HCUT SLOPE|Corte de agudos: pendiente|L,1,0,6 dB/18 dB|1
            0809|DATA IN SELECT|Al transmitir, el sonido entra por|L,1,0,el micro/la toma de atrás|1
            0810|DATA PTT SELECT|Quién la pone a transmitir por detrás|L,1,0,DAKY/RTS/DTR|0
            0811|DATA OUT LEVEL|Volumen de la toma de atrás (FT8)|N,3,0,100,1|050
            0812|DATA BFO|Lado por el que se escucha|L,1,0,USB/LSB|1
            0901|FM MIC SELECT|Al transmitir, el sonido entra por|L,1,0,el micro/la toma de atrás|0
            0902|FM OUT LEVEL|Volumen de la toma de atrás|N,3,0,100,1|050
            0903|PKT PTT SELECT|Quién la pone a transmitir por detrás|L,1,0,DAKY/RTS/DTR|0
            0904|RPT SHIFT 28MHz|Repetidores de 28 MHz: separación|N,4,0,1000,10,kHz|0100
            0905|RPT SHIFT 50MHz|Repetidores de 50 MHz: separación|N,4,0,4000,10,kHz|1000
            0906|DCS POLARITY|Polaridad del DCS|L,1,0,Tn-Rn/Tn-Riv/Tiv-Rn/Tiv-Riv|0
            1001|RTTY LCUT FREQ|Corte de graves|LC|05
            1002|RTTY LCUT SLOPE|Corte de graves: pendiente|L,1,0,6 dB/18 dB|1
            1003|RTTY HCUT FREQ|Corte de agudos|HC|47
            1004|RTTY HCUT SLOPE|Corte de agudos: pendiente|L,1,0,6 dB/18 dB|1
            1005|RTTY SHIFT PORT|Por dónde entra el RTTY|L,1,0,SHIFT/DTR/RTS|0
            1006|RTTY POLARITY-R|Polaridad al recibir|L,1,0,normal/al revés|0
            1007|RTTY POLARITY-T|Polaridad al transmitir|L,1,0,normal/al revés|0
            1008|RTTY OUT LEVEL|Volumen de la toma de atrás|N,3,0,100,1|050
            1009|RTTY SHIFT FREQ|Separación entre los dos tonos|L,1,0,170 Hz/200 Hz/425 Hz/850 Hz|0
            1010|RTTY MARK FREQ|Tono de marca|L,1,0,1275 Hz/2125 Hz|1
            1011|RTTY BFO|Lado por el que se escucha|L,1,0,USB/LSB|1
            1101|SSB LCUT FREQ|Corte de graves|LC|01
            1102|SSB LCUT SLOPE|Corte de graves: pendiente|L,1,0,6 dB/18 dB|0
            1103|SSB HCUT FREQ|Corte de agudos|HC|47
            1104|SSB HCUT SLOPE|Corte de agudos: pendiente|L,1,0,6 dB/18 dB|0
            1105|SSB MIC SELECT|Al transmitir, el sonido entra por|L,1,0,el micro/la toma de atrás|0
            1106|SSB OUT LEVEL|Volumen de la toma de atrás|N,3,0,100,1|050
            1107|SSB BFO|Banda lateral|L,1,0,USB/LSB/automática|2
            1108|SSB PTT SELECT|Quién la pone a transmitir por detrás|L,1,0,DAKY/RTS/DTR|0
            1109|SSB TX BPF|Ancho de la voz al transmitir|L,1,0,100 a 3000 Hz/100 a 2900 Hz/200 a 2800 Hz/300 a 2700 Hz/400 a 2600 Hz|3
            1201|APF WIDTH|APF: ancho|L,1,0,estrecho/medio/ancho|1
            1202|CONTOUR LEVEL|CONTOUR: cuánto sube o baja|S,3,-40,20,1|-15
            1203|CONTOUR WIDTH|CONTOUR: ancho|N,2,1,11,1|10
            1204|IF NOTCH WIDTH|NOTCH: ancho|L,1,0,estrecho/ancho|1
            1301|SCP START CYCLE|Espectro: cada cuánto se repite|L,1,0,solo una vez/3 s/5 s/10 s|0
            1302|SCP SPAN FREQ|Espectro: cuánto abarca|L,1,0,37,5 kHz/75 kHz/150 kHz/375 kHz/750 kHz|4
            1401|QUICK DIAL|Mando MULTI: paso de frecuencia|L,1,0,50 kHz/100 kHz/500 kHz|2
            1402|SSB DIAL STEP|Paso del dial en SSB|L,1,0,2 Hz/5 Hz/10 Hz|2
            1403|AM DIAL STEP|Paso del dial en AM|L,1,0,10 Hz/100 Hz|0
            1404|FM DIAL STEP|Paso del dial en FM|L,1,0,10 Hz/100 Hz|1
            1405|DIAL STEP|Paso del dial en CW, RTTY y datos|L,1,0,2 Hz/5 Hz/10 Hz|1
            1406|AM CH STEP|Salto de canal en AM|L,1,0,2,5 kHz/5 kHz/9 kHz/10 kHz/12,5 kHz/25 kHz|1
            1407|FM CH STEP|Salto de canal en FM|L,1,0,5 kHz/6,25 kHz/10 kHz/12,5 kHz/15 kHz/20 kHz/25 kHz|0
            1501|EQ1 FREQ|Graves: tono|F,100,7|00
            1502|EQ1 LEVEL|Graves: nivel|S,3,-20,10,1,dB|+05
            1503|EQ1 BWTH|Graves: ancho|N,2,1,10,1|10
            1504|EQ2 FREQ|Medios: tono|F,700,9|00
            1505|EQ2 LEVEL|Medios: nivel|S,3,-20,10,1,dB|+05
            1506|EQ2 BWTH|Medios: ancho|N,2,1,10,1|10
            1507|EQ3 FREQ|Agudos: tono|F,1500,18|00
            1508|EQ3 LEVEL|Agudos: nivel|S,3,-20,10,1,dB|+05
            1509|EQ3 BWTH|Agudos: ancho|N,2,1,10,1|10
            1510|P-EQ1 FREQ|Con procesador, graves: tono|F,100,7|02
            1511|P-EQ1 LEVEL|Con procesador, graves: nivel|S,3,-20,10,1,dB|+00
            1512|P-EQ1 BWTH|Con procesador, graves: ancho|N,2,1,10,1|02
            1513|P-EQ2 FREQ|Con procesador, medios: tono|F,700,9|02
            1514|P-EQ2 LEVEL|Con procesador, medios: nivel|S,3,-20,10,1,dB|+00
            1515|P-EQ2 BWTH|Con procesador, medios: ancho|N,2,1,10,1|01
            1516|P-EQ3 FREQ|Con procesador, agudos: tono|F,1500,18|07
            1517|P-EQ3 LEVEL|Con procesador, agudos: nivel|S,3,-20,10,1,dB|+00
            1518|P-EQ3 BWTH|Con procesador, agudos: ancho|N,2,1,10,1|01
            1601|HF SSB PWR|Potencia en SSB|N,3,5,100,1,W|100
            1602|HF AM PWR|Potencia en AM|N,3,5,40,1,W|025
            1603|HF PWR|Potencia en CW, FM y datos|N,3,5,100,1,W|100
            1604|50M SSB PWR|Potencia en SSB, en 50 MHz|N,3,5,100,1,W|100
            1605|50M AM PWR|Potencia en AM, en 50 MHz|N,3,5,40,1,W|025
            1606|50M PWR|Potencia en CW, FM y datos, en 50 MHz|N,3,5,100,1,W|100
            1607|SSB MIC GAIN|Micrófono en SSB|N,3,0,100,1|050
            1608|AM MIC GAIN|Micrófono en AM|N,3,0,100,1|050
            1609|FM MIC GAIN|Micrófono en FM|N,3,0,100,1|050
            1610|DATA MIC GAIN|Micrófono en datos|N,3,0,100,1|050
            1611|SSB DATA GAIN|Toma de atrás, nivel en SSB|N,3,0,100,1|050
            1612|AM DATA GAIN|Toma de atrás, nivel en AM|N,3,0,100,1|050
            1613|FM DATA GAIN|Toma de atrás, nivel en FM|N,3,0,100,1|050
            1614|DATA DATA GAIN|Toma de atrás, nivel en datos (FT8)|N,3,0,100,1|050
            1615|TUNER SELECT|Acoplador que tiene enchufado|L,1,0,ninguno/EXTERNAL (FC-50)/ATAS/LAMP|0
            1616|VOX SELECT|VOX: quién lo dispara|L,1,0,el micro/la toma de atrás|0
            1617|VOX GAIN|VOX: sensibilidad|N,3,0,100,1|050
            1618|VOX DELAY|VOX: retardo|N,4,30,3000,10,ms|0500
            1619|ANTI VOX GAIN|VOX: que no salte con el altavoz|N,3,0,100,1|050
            1620|DATA VOX GAIN|VOX por detrás: sensibilidad|N,3,0,100,1|050
            1621|DATA VOX DELAY|VOX por detrás: retardo|N,4,30,3000,10,ms|0100
            1622|ANTI DVOX GAIN|VOX por detrás: que no salte solo|N,3,0,100,1|000
            1623|EMERGENCY FREQ|Frecuencia de emergencia de Alaska|L,1,0,no/sí|0
            1801|MAIN VER|Versión del programa principal|!N,4,0,9999,1|
            1802|DSP VER|Versión del DSP|!N,4,0,9999,1|
            1803|LCD VER|Versión de la pantalla|!N,4,0,9999,1|
            """;

    /** Los grupos de la FT-891, como en la emisora (el 17 es RESET). */
    private static final String[] GRUPOS_891 = {"", "AGC", "Pantalla", "Mensajes de voz", "Manipulador de CW", "General", "AM", "CW", "Datos (FT8)", "FM", "RTTY", "SSB",
            "Filtros al recibir", "Espectro", "Pasos del dial", "Ecualizador", "Transmisión", "", "Versión"};

    // Kenwood TS-870S: orden EX + número (3 cifras) + valor (4 cifras). Tabla del apéndice D de su manual; de fábrica, la del capítulo 5.
    // Leídos los 69 en la de Javier el 28-dic-2026: todos con valores de esta tabla. Cómo se leen, en «los menús que va enseñando su pantalla».
    // Al final, el grupo: son nuestros (la emisora los lleva todos seguidos).
    private static final String TS870 = """
            000|MENU.A/B|Juego de menús que se usa|L,4,0,A/B|0000|1
            001|AUT/MAN|AGC automático|L,4,0,no/sí|0000|2
            002|AGC SSB|AGC en SSB: lo que tarda en soltar|N,4,0,20,1,,apagado|0007|2
            003|AGC CW|AGC en CW: lo que tarda en soltar|N,4,0,20,1,,apagado|0012|2
            004|AGC FSK|AGC en RTTY: lo que tarda en soltar|N,4,0,20,1,,apagado|0014|2
            005|AGC AM|AGC en AM: lo que tarda en soltar|N,4,0,20,1,,apagado|0005|2
            006|AF.AGC|AGC del sonido en FM y AM: velocidad|L,4,0,lento/medio/rápido|0001|2
            007|AF.AGC.LV|AGC del sonido en FM y AM: nivel|L,4,0,apagado/mínimo/medio/alto/máximo|0001|2
            008|RX AT|Usarlo también al recibir|L,4,0,no/sí|0000|8
            009|P HOLD|Medidor: que aguante el pico|L,4,0,no/sí|0001|1
            010|∆ FREQ|Con TF-SET, ver lo que separa TX y RX|L,4,0,no/sí|0000|9
            011|AIP.GAIN|S-meter: corregir lo que baja el AIP|L,4,0,no/sí|0000|1
            012|FM.S-MET|S-meter: corregirlo en FM|L,4,0,no/sí|0001|1
            013|LINE.ENH|Line Enhance (N.R.1)|L,4,0,no/sí|0001|3
            014|LINE.ENH|Line Enhance (N.R.1): velocidad|L,4,0,0 (rápida)/1/2/3/4 (lenta)|0004|3
            015|SPAC|SPAC (N.R.2): tiempo|L,4,0,2 ms/5 ms/10 ms/17 ms|0003|3
            016|SP.BEAT|Beat Cancel: velocidad|L,4,0,0 (rápida)/1/2/3/4 (lenta)|0002|3
            017|SP.NOTCH|Auto Notch: velocidad|L,4,0,0 (rápida)/1/2/3/4 (lenta)|0002|3
            018|TRACK|Filtros que se adaptan solos|L,4,0,no/sí|0001|3
            019|PKT.FIL|Datos: filtro digital|L,4,0,apagado/1200/300/P|0000|6
            020|PKT.IN|Datos: nivel de entrada|L,4,0,100 mV/30 mV/10 mV|0002|6
            021|PKT.OUT|Datos: nivel de salida|N,4,0,9,1|0004|6
            022|MIC AGC|AGC del micrófono: velocidad|L,4,0,lento/medio/rápido|0001|4
            023|CW RISE|Suavizado de los puntos y rayas|L,4,0,2 ms/4 ms/6 ms/8 ms|0001|5
            024|PITCH|Tono de CW|L,4,0,400 Hz/450 Hz/500 Hz/550 Hz/600 Hz/650 Hz/700 Hz/750 Hz/800 Hz/850 Hz/900 Hz/950 Hz/1000 Hz|0008|5
            025|PROC.LOW|Procesador: graves|L,4,0,−6 dB/−3 dB/0 dB/+3 dB/+6 dB|0001|4
            026|PROC.HI|Procesador: agudos|L,4,0,−6 dB/−3 dB/0 dB/+3 dB/+6 dB|0003|4
            027|TX INH|No dejar que transmita|L,4,0,no/sí|0000|4
            028|VOX.GAIN|VOX: sensibilidad|N,4,0,7,1|0004|4
            029|TX.WIDTH|Al transmitir, ancho de la voz|L,4,0,1800 Hz/2000 Hz/2300 Hz/2600 Hz/3000 Hz|0002|4
            030|TX.SHIFT|Al transmitir, la voz empieza en|L,4,0,0 Hz/100 Hz/200 Hz/300 Hz/400 Hz/500 Hz|0003|4
            031|TX EQ.|Ecualizador de transmisión (SSB)|L,4,0,agudos (H)/comb (C)/graves (B)|0000|4
            032|AUTO.RET|Dejarlo puesto después de sintonizar|L,4,0,no/sí|0001|8
            033|TUN.WIDE|Aceptar una ROE más alta|L,4,0,no/sí|0000|8
            034|AUT.MODE|Elegir el modo sola, según la frecuencia|L,4,0,no/sí|0000|9
            035|BEEP|Pitido al pulsar las teclas|L,4,0,no/sí|0001|1
            036|BP.MODE|Pitidos de los modos, en Morse|L,4,0,no/sí|0001|1
            037|WARN.BP|Avisos, en Morse|L,4,0,no/sí|0001|1
            038|BP LV|Volumen de los pitidos|N,4,0,9,1|0004|1
            039|REPEAT|Mensajes de voz (DRS): repetirlos|L,4,0,no/sí|0000|4
            040|REP.TIME|Mensajes de voz (DRS): cada cuánto|L,4,0,1 s/2 s/3 s/4 s/5 s/10 s/15 s/20 s/25 s/30 s/35 s/40 s/45 s/50 s/55 s/60 s|0004|4
            041|F.STEP|Dial: lo que avanza en una vuelta|L,4,0,5 kHz/10 kHz|0001|9
            042|BC.STEP|Onda media: pasos de 9 kHz|L,4,0,no/sí|0001/0000|9
            043|CH.STEP|Mando M.CH/VFO.CH: paso|L,4,0,1 kHz/5 kHz/10 kHz|0002|9
            044|STEP.ADJ|Mando M.CH/VFO.CH: redondear|L,4,0,no/sí|0001|9
            045|PF.KEY.UL|Qué hace la tecla ENTER|P|0070|11
            046|PF.KEY.UR|Qué hace la tecla TF-SET|P|0071|11
            047|PF.KEY.LR|Qué hace la tecla 1MHz|P|0072|11
            048|PF.KEY.LL|Qué hace la tecla FINE|P|0073|11
            049|CH.SHIFT|Poder mover el dial en una memoria|L,4,0,no/sí|0000|10
            050|DIMMER|Brillo de la pantalla|L,4,0,bajo/alto|0001|1
            051|LINEAR|Relé del amplificador lineal|L,4,0,apagado/rápido/lento|0001|4
            052|1M/500k|Tecla 1MHz: cuánto salta|L,4,0,100 kHz/500 kHz/1000 kHz|0002|11
            053|EXT RX|Usar la toma EXT RX (antena de recibir)|L,4,0,no/sí|0000|1
            054|TRNSFER|Pasar datos a otra emisora|!L,4,0,no/sí|0000|12
            055|DIRECT|Lo que llega de otra, directo al VFO|L,4,0,no/sí|0000|12
            056|COM.RATE|Velocidad del cable (COM)|!L,4,0,1200/2400/4800/4800 (2 bits)/9600/19200/38400/57600|0004|12
            057|SUB.TONE|Subtono|T|0008|7
            058|SUB.TONE|Subtono: cómo se manda|L,4,0,una ráfaga (B)/seguido (C)|0001|7
            059|FM.BOOST|Realzar los graves|L,4,0,no/sí|0000|7
            060|FM WIDE|FM ancha|L,4,0,no/sí|0001|7
            061|FM MIC|Ganancia del micrófono|L,4,0,baja/alta|0000|7
            062|FSK.SHFT|RTTY: separación entre los dos tonos|L,4,0,170 Hz/200 Hz/425 Hz/850 Hz|0000|6
            063|MARK.POL|RTTY: la tecla pulsada es la marca|L,4,0,no/sí|0000|6
            064|FSK.TONE|RTTY: tono|L,4,0,1275 Hz/2125 Hz|0001|6
            065|PG.S.HOLD|Buscar por tramos: esperar en ellos|L,4,0,no/sí|0000|10
            066|GRP.SCAN|Buscar por grupos de memorias|L,4,0,no/sí|0000|10
            067|BSY.STOP|Buscar en memorias: parar si hay señal|L,4,0,no/sí|0001|10
            068|CAR.SCAN|Al parar, seguir cuando se va la señal|L,4,0,no/sí|0000|10
            """;
    private static final String[] GRUPOS_870 = {"", "General", "AGC", "Filtros al recibir", "Transmisión", "CW", "Datos y RTTY", "FM", "Acoplador", "Dial y pasos", "Memorias y búsqueda",
            "Teclas", "Cable y otra emisora"};

    /** Los menús de un modelo. */
    static final class Tabla {
        final String emisora, primero, aviso, favoritos;
        final int cifras, grupoAlEmpezar;      // cifras del número de menú en la orden EX
        final String[] grupos;
        final boolean gruposDeLaEmisora;       // sus números de grupo salen en la emisora
        final boolean soloElDeLaPantalla;      // 2.62: TS-870: solo dice el menú que tiene en su pantalla
        final List<Menu> todos;
        private final Map<String, Menu> porNumero = new HashMap<>();

        private Tabla(String emisora, String filas, int cifras, String[] grupos, boolean deLaEmisora, String primero, int alEmpezar, String favoritos, String aviso) {
            this.emisora = emisora; this.cifras = cifras; this.grupos = grupos; this.gruposDeLaEmisora = deLaEmisora; this.primero = primero;
            this.grupoAlEmpezar = alEmpezar; this.favoritos = favoritos; this.aviso = aviso;
            soloElDeLaPantalla = emisora.contains("TS-870");
            List<Menu> l = new ArrayList<>();
            for (String f : filas.split("\n")) {
                String[] c = f.strip().split("\\|", -1);
                if (c.length < 5) continue;
                Menu m = new Menu(c[0], c[1], c[2], c[3], c[4], c.length > 5 ? Integer.parseInt(c[5]) : Integer.parseInt(c[0].substring(0, 2)));
                l.add(m);
                porNumero.put(m.num, m);
            }
            todos = Collections.unmodifiableList(l);
        }
        Menu de(String num) { return porNumero.get(num); }
    }

    /** «primero»: el menú que se pregunta antes que nada. En la FT-891, la versión: si no la dice, sus menús van con otros números y no se toca nada. */
    private static final Tabla T891 = new Tabla("Yaesu FT-891", FT891, 4, GRUPOS_891, true, "1801", 16, "1607,0506", "Los menús 17-01 (RESET) y 18 no se cambian desde aquí.");
    private static final Tabla TFTX1 = new Tabla("Yaesu FTX-1", MenusFtx1.FILAS, 6, MenusFtx1.GRUPOS, false, "030101", 1, "010414,010411,030101", "No están los de texto, ni SD CARD, CALIBRATION y RESET: esos, en la emisora.");   // 2.65
    private static final Tabla T870 = new Tabla("Kenwood TS-870", TS870, 3, GRUPOS_870, false, "000", 4, "029,031", null);

    /** 2.62: el subtono número n de las Kenwood («88,5» es el 8), o «» si no lo hay. */
    static String subtono(int n) { return n < 1 || n > Menu.SUBTONOS.length ? "" : Menu.SUBTONOS[n - 1].replace(" Hz", ""); }

    /** La tabla de ese modelo, o null si aún no la tenemos (cada modelo numera los menús a su manera). */
    static Tabla tablaDe(String modelo) { return modelo == null ? null : modelo.contains("FT-891") ? T891 : modelo.contains("TS-870") ? T870 : modelo.contains("FTX-1") ? TFTX1 : null; }
    static boolean tiene(String modelo) { return tablaDe(modelo) != null; }

    // ---- solo el ecualizador del micro (los demás menús de estas emisoras aún no están): números de sus manuales CAT
    private static final String[] FILAS_EQ = {"F,100,7|00", "S,3,-20,10,1,dB|+05", "N,2,1,10,1|10", "F,700,9|00", "S,3,-20,10,1,dB|+05", "N,2,1,10,1|10", "F,1500,18|00", "S,3,-20,10,1,dB|+05", "N,2,1,10,1|10"};
    private static Tabla soloEq(String emisora, int cifras, int primero) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 18; i++) sb.append(String.format("%0" + cifras + "d", primero + i)).append("|PRMTRC EQ|Ecualizador|").append(FILAS_EQ[i % 9]).append("|1\n");
        return new Tabla(emisora, sb.toString(), cifras, new String[]{"", "Ecualizador"}, false, String.format("%0" + cifras + "d", primero), 1, "", null);
    }
    private static final Tabla EQ991 = soloEq("Yaesu FT-991A", 3, 119), EQDX10 = soloEq("Yaesu FTDX10", 6, 30302);

    static Tabla tablaEq(String modelo) {
        return modelo == null ? null : modelo.contains("FT-891") ? T891 : modelo.contains("FT-991") ? EQ991 : modelo.contains("FTDX10") && !modelo.contains("FTDX101") ? EQDX10 : modelo.contains("FTX-1") ? TFTX1 : null;
    }
    /** Los 18 menús del ecualizador del micro (tono, nivel y ancho de graves, medios y agudos; primero sin procesador y luego con él), o null si no lo sabemos. */
    static String[] ecualizador(String modelo) {
        Tabla t = tablaEq(modelo);
        if (t == null) return null;
        String[] r = new String[18];
        for (int i = 0; i < 18; i++) r[i] = String.format("%0" + t.cifras + "d", (t == T891 ? 1501 : t == TFTX1 ? 30402 : Integer.parseInt(t.primero)) + i);
        return r;
    }

    /** La de la emisora conectada. */
    private volatile Tabla tabla = T891;
    Tabla tabla() { return tabla; }
    Menu de(String num) { return tabla.de(num); }

    // ------------------------------------------------------------------ lo que tiene puesto la emisora conectada
    private final Map<String, String> valores = new ConcurrentHashMap<>();
    private final Map<String, String> enviados = new ConcurrentHashMap<>();      // lo que se acaba de mandar y aún no se ha vuelto a leer
    private final LinkedHashSet<String> cola = new LinkedHashSet<>();            // lo que falta por preguntar
    private final Map<String, Long> preguntados = new HashMap<>();               // lo preguntado y sin contestar
    private final Map<String, Integer> intentos = new HashMap<>();
    private final Set<String> mudos = ConcurrentHashMap.newKeySet();             // los que la emisora no contesta
    private final List<Runnable> oyentes = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final java.util.concurrent.atomic.AtomicBoolean avisoPuesto = new java.util.concurrent.atomic.AtomicBoolean();
    /** Los que no se quedaron como se pidió: menú → lo que ha dejado la emisora. */
    final Map<String, String> noAceptados = new ConcurrentHashMap<>();

    /** Conexión nueva (u otra emisora): lo leído ya no vale. */
    void olvidar(String modelo) {
        Tabla t = tablaDe(modelo) != null ? tablaDe(modelo) : tablaEq(modelo);
        if (t != null) tabla = t;
        synchronized (cola) { cola.clear(); preguntados.clear(); intentos.clear(); }
        valores.clear();
        enviados.clear();
        mudos.clear();
        noAceptados.clear();
        if (tabla.soloElDeLaPantalla) empezarPantalla();   // 2.62
        avisar();
    }

    void oir(Runnable r) { if (!oyentes.contains(r)) oyentes.add(r); }
    void dejarDeOir(Runnable r) { oyentes.remove(r); if (tabla.soloElDeLaPantalla) guardarSabidos(); }

    /** Muchos avisos seguidos se juntan en uno. */
    private void avisar() {
        if (oyentes.isEmpty() || !avisoPuesto.compareAndSet(false, true)) return;
        SwingUtilities.invokeLater(() -> { avisoPuesto.set(false); for (Runnable r : oyentes) r.run(); });
    }

    /** Lo que tiene puesto (o lo que se le acaba de mandar); null = aún no se sabe. */
    String valor(String num) { String e = enviados.get(num); return e != null ? e : valores.get(num); }
    boolean noContesta(String num) { return tabla.soloElDeLaPantalla ? callada() : mudos.contains(num); }
    /** ¿Se ha mandado un cambio y la emisora aún no lo ha confirmado? */
    boolean enCamino(String num) { Cambio c = porConfirmar; return enviados.containsKey(num) || c != null && c.menu.num.equals(num); }
    int leidos() { return valores.size(); }
    int faltan() {
        if (tabla.soloElDeLaPantalla) return tabla.todos.size() - valores.size();   // 2.62: los que aún no ha enseñado la emisora
        synchronized (cola) { return cola.size() + preguntados.size(); }
    }

    // ------------------------------------------------------------------ 2.62: TS-870: los menús que va enseñando su pantalla
    /*
     * Medido con la de Javier (28-dic-2026):
     *  - «EX;» contesta el menú que la emisora ha enseñado el último en su pantalla: «EX0240008;». Con el número («EX024;») contesta «?;».
     *  - «EX0240008;» cambia ese menú, sin que haga falta estar dentro de MENU. No contesta nada, y no se puede volver a preguntar.
     * Por eso se van apuntando según pasa por ellos con el mando M.CH, y lo apuntado se guarda para la próxima vez.
     */
    private record Cambio(Menu menu, String antes, String puesto) { }
    private final Map<String, Long> cuandoVisto = new ConcurrentHashMap<>();     // con esta conexión
    private volatile String enPantalla = "";
    private volatile long enPantallaMs = 0, preguntadoMs = 0, sabidosMs = 0;
    private volatile Cambio porConfirmar;            // lo último que se ha mandado: si la emisora no lo entiende, contesta «?;»
    private volatile long porConfirmarMs = 0;
    private volatile String viejo = "";              // «0020002»: lo que decía el que está en su pantalla antes de cambiarlo desde aquí
    private volatile boolean porGuardar = false;
    private volatile int sinContestar = 0;
    private static final int CONFIRMAR = 150, CALLADA = 40;
    private boolean callada() { return sinContestar >= CALLADA; }

    /** El menú que la emisora tiene ahora en su pantalla (o tuvo el último); «» = no se sabe. */
    String enPantalla() { return enPantalla; }
    long enPantallaMs() { return enPantallaMs; }
    /** Cuándo se apuntaron todos (0 = nunca). */
    long sabidosMs() { return sabidosMs; }
    /** Los que aún no ha enseñado. */
    List<Menu> sinVer() { List<Menu> r = new ArrayList<>(); for (Menu m : tabla.todos) if (!valores.containsKey(m.num)) r.add(m); return r; }

    private String claveSabidos() { return "MENUS_SABIDOS_TS870" + ("0001".equals(valores.get("000")) ? "B" : "A"); }

    private void empezarPantalla() {
        cuandoVisto.clear();
        enPantalla = viejo = "";
        porConfirmar = null;
        enPantallaMs = 0;
        sinContestar = 0;
        porGuardar = false;
        recordar(LibroGuardiaUI.ConfigApp.get("MENUS_JUEGO_TS870", "0000"));
    }

    /** Lo que se apuntó la última vez de ese juego de menús (el A o el B). */
    private void recordar(String juego) {
        valores.clear();
        sabidosMs = 0;
        String t = LibroGuardiaUI.ConfigApp.get("MENUS_SABIDOS_TS870" + (juego.equals("0001") ? "B" : "A"), "");
        int i = t.indexOf('|');
        if (i < 0) return;
        try { sabidosMs = Long.parseLong(t.substring(0, i)); } catch (NumberFormatException e) { return; }
        for (String c : t.substring(i + 1).split(",")) if (c.length() == 8 && c.charAt(3) == ':' && tabla.de(c.substring(0, 3)) != null) valores.put(c.substring(0, 3), c.substring(4));
        if (!valores.isEmpty()) valores.put("000", juego);
    }

    private void guardarSabidos() {
        if (!porGuardar || valores.isEmpty()) return;
        porGuardar = false;
        StringBuilder sb = new StringBuilder().append(sabidosMs).append('|');
        for (Menu m : tabla.todos) { String v = valores.get(m.num); if (v != null && v.length() == 4) sb.append(m.num).append(':').append(v).append(','); }
        LibroGuardiaUI.ConfigApp.put(claveSabidos(), sb.toString());
        LibroGuardiaUI.ConfigApp.put("MENUS_JUEGO_TS870", valores.getOrDefault("000", "0000"));
    }

    /** Se ha pasado del juego de menús A al B (o al revés): cada uno lleva sus valores. */
    private void otroJuego(String juego) {
        porGuardar = true;
        guardarSabidos();
        cuandoVisto.clear();
        recordar(juego);
        valores.put("000", juego);
        porGuardar = true;
    }

    private void deLaPantalla(Menu m, String v) {
        long t = System.currentTimeMillis();
        if (callada()) avisar();
        sinContestar = 0;
        boolean otro = !m.num.equals(enPantalla);
        if (otro) { enPantalla = m.num; enPantallaMs = t; viejo = ""; }
        else if ((m.num + v).equals(viejo)) return;      // la emisora aún enseña lo de antes de cambiarlo desde aquí
        String antes = valores.get(m.num);
        if (m.num.equals("000") && antes != null && !antes.equals(v)) otroJuego(v);
        boolean nuevo = cuandoVisto.put(m.num, t) == null;
        valores.put(m.num, v);
        if (nuevo && cuandoVisto.size() == tabla.todos.size() || sabidosMs == 0 && valores.size() == tabla.todos.size()) { sabidosMs = t; porGuardar = true; guardarSabidos(); }
        if (!otro && !nuevo && v.equals(antes)) return;
        if (!v.equals(antes)) { porGuardar = true; enPantallaMs = t; }
        avisar();
    }

    /** La siguiente pregunta: qué menú enseña ahora. Y, si se acaba de cambiar uno, mira si la emisora lo ha entendido. */
    private String mirarPantalla(long ahora) {
        Cambio c = porConfirmar;
        if (c != null) {
            if (ahora - porConfirmarMs < CONFIRMAR) return null;
            RigDirecto r = RigDirecto.actual;
            porConfirmar = null;
            if (r != null && r.noEntiendeMs >= porConfirmarMs && r.noEntiendeMs < porConfirmarMs + CONFIRMAR) {      // «?;»: no lo ha aceptado
                if (c.menu.num.equals("000")) otroJuego(c.antes); else valores.put(c.menu.num, c.antes);
                noAceptados.put(c.menu.num, c.antes);
                porGuardar = true;
            }
            avisar();
        }
        if (porGuardar && ahora - enPantallaMs > 1500) guardarSabidos();
        if (oyentes.isEmpty() || ahora - preguntadoMs < (callada() ? 1500 : 130)) return null;
        preguntadoMs = ahora;
        if (++sinContestar == CALLADA) avisar();
        return "EX;";
    }

    private boolean cambiarSinVer(ControlEmisora ce, Menu m, String crudo, boolean tambienTransmitiendo) {
        String antes = valores.get(m.num);
        if (m.soloLeer || m.valor(crudo) == null || antes == null || porConfirmar != null || !ce.catConectado() || ce.transmitiendoAhora() && !tambienTransmitiendo) return false;
        noAceptados.remove(m.num);
        Cambio c = new Cambio(m, antes, crudo);
        porConfirmar = c;
        porConfirmarMs = Long.MAX_VALUE - CONFIRMAR;      // hasta que salga por el cable
        if (m.num.equals(enPantalla)) viejo = m.num + antes;
        if (m.num.equals("000")) otroJuego(crudo); else valores.put(m.num, crudo);
        porGuardar = true;
        ce.ordenMenu("Menú " + m.numero() + ": " + m.texto(crudo), "EX" + m.num + crudo + ";", () -> porConfirmarMs = System.currentTimeMillis());
        avisar();
        return true;
    }

    void pedirTodos() {
        if (tabla.soloElDeLaPantalla) return;
        if (mudos.contains(tabla.primero)) return;   // no los dice: no se insiste (hasta que se vuelva a conectar)
        List<String> l = new ArrayList<>();
        l.add(tabla.primero);
        for (Menu m : tabla.todos) l.add(m.num);
        pedir(l);
    }

    void pedir(Collection<String> nums) {
        if (tabla.soloElDeLaPantalla) return;
        if (mudos.contains(tabla.primero)) return;
        synchronized (cola) {
            if (!valores.containsKey(tabla.primero) && !preguntados.containsKey(tabla.primero)) cola.add(tabla.primero);   // sin ese no se cambia nada
        }
        synchronized (cola) { for (String n : nums) if (!preguntados.containsKey(n) && !mudos.contains(n)) cola.add(n); }
    }

    /** Se acaba de mandar: hay que volver a leerlo el primero. */
    private void releer(String num) {
        synchronized (cola) { preguntados.remove(num); delante(num); }
    }

    private void delante(String num) {
        List<String> resto = new ArrayList<>(cola);
        cola.clear();
        cola.add(num);
        cola.addAll(resto);
    }

    /** El hilo del CAT: la siguiente pregunta (varias juntas con conexión directa), o null si no hay nada que preguntar. */
    String siguiente(int cuantos, long ahora) {
        if (tabla.soloElDeLaPantalla) return mirarPantalla(ahora);
        synchronized (cola) {
            for (Iterator<Map.Entry<String, Long>> i = preguntados.entrySet().iterator(); i.hasNext(); ) {   // las que no han contestado
                Map.Entry<String, Long> e = i.next();
                if (ahora - e.getValue() < 900) continue;
                i.remove();
                if (intentos.merge(e.getKey(), 1, Integer::sum) < 3) { if (e.getKey().equals(tabla.primero)) delante(e.getKey()); else cola.add(e.getKey()); }
                else { mudos.add(e.getKey()); enviados.remove(e.getKey()); avisar(); }
            }
            if (mudos.contains(tabla.primero)) { cola.clear(); preguntados.clear(); return null; }
            if (cola.isEmpty() || preguntados.size() >= cuantos) return null;
            StringBuilder sb = new StringBuilder();
            for (Iterator<String> i = cola.iterator(); i.hasNext() && preguntados.size() < cuantos; ) {
                String n = i.next();
                i.remove();
                preguntados.put(n, ahora);
                sb.append("EX").append(n).append(';');
            }
            return sb.toString();
        }
    }

    /** Ha contestado: «EX1601050» (FT-891) o «EX0240008» (TS-870). */
    void llega(String r) {
        int fin = 2 + tabla.cifras;
        if (r.length() <= fin || !r.startsWith("EX")) return;
        String num = r.substring(2, fin), v = r.substring(fin);
        Menu m = de(num);
        if (m == null) return;
        if (tabla.soloElDeLaPantalla) { deLaPantalla(m, v); return; }
        boolean preguntado;
        synchronized (cola) { preguntado = preguntados.remove(num) != null; intentos.remove(num); }
        String pedido = enviados.get(num);
        if (pedido != null) {
            if (!preguntado) return;   // es la respuesta a otra pregunta de antes: aún no es la buena
            enviados.remove(num);
            if (!Objects.equals(m.valor(pedido), m.valor(v))) noAceptados.put(num, v);
        }
        String antes = valores.put(num, v);
        if (!v.equals(antes) || pedido != null || faltan() == 0) avisar();
    }

    /** Cambia un menú de la emisora y lo vuelve a leer para comprobarlo. false = no se ha mandado. */
    boolean cambiar(ControlEmisora ce, Menu m, String crudo) { return cambiar(ce, m, crudo, false); }

    boolean cambiar(ControlEmisora ce, Menu m, String crudo, boolean tambienTransmitiendo) {
        if (tabla.soloElDeLaPantalla) return cambiarSinVer(ce, m, crudo, tambienTransmitiendo);
        if (m.soloLeer || m.valor(crudo) == null || !valores.containsKey(tabla.primero) || !ce.catConectado() || ce.transmitiendoAhora() && !tambienTransmitiendo) return false;
        noAceptados.remove(m.num);
        enviados.put(m.num, crudo);
        ce.ordenMenu("Menú " + m.numero() + ": " + m.texto(crudo), "EX" + m.num + crudo + ";", () -> releer(m.num));
        avisar();
        return true;
    }
}
