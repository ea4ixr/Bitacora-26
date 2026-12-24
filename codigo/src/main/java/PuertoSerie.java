import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Puerto COM para el CAT directo (sin OmniRig), sin librerías: como el PTT y el manipulador de CW,
 * usa el PowerShell de Windows (System.IO.Ports.SerialPort), que viene en todos los Windows.
 *
 * Java le manda líneas por su entrada:   O COM3 57600 1 1 0   (abrir: puerto, baudios, bits de parada, RTS, DTR)
 *                                        RTS: 1 = control de flujo RTS/CTS, 0 = sin control y RTS encendida, 2 = sin control y RTS apagada
 *                                        W 49463B              (escribir bytes, en hexadecimal: "IF;")
 *                                        C                     (cerrar el puerto)   ·   Q (terminar)
 * Y PowerShell contesta:                 OK / ERR texto       (a O y C)
 *                                        R 4946...3B           (bytes que llegan de la emisora)
 */
class PuertoSerie implements AutoCloseable {   // 2.27: no final, para la conexión por red (IcomRed)

    private final Process proceso;
    private final BufferedWriter entrada;
    private final BlockingQueue<String> respuestas = new LinkedBlockingQueue<>();
    private volatile Consumer<byte[]> alRecibir = b -> { };
    private volatile boolean cerrado = false;
    private volatile String puerto = "";

    private static final String SCRIPT = String.join("\n",
            "$ProgressPreference = 'SilentlyContinue'",
            "$p = $null",
            "$in = [Console]::OpenStandardInput()",
            "$buf = New-Object byte[] 4096",
            "$pend = ''",
            "$t = $in.ReadAsync($buf, 0, 4096)",
            "[Console]::Out.WriteLine('LISTO'); [Console]::Out.Flush()",
            "while ($true) {",
            "  $hubo = $false",
            "  if ($p -ne $null) {",
            "    try {",
            "      $n = $p.BytesToRead",
            "      if ($n -gt 0) {",
            "        $b = New-Object byte[] $n",
            "        $r = $p.Read($b, 0, $n)",
            "        [Console]::Out.WriteLine('R ' + [BitConverter]::ToString($b, 0, $r).Replace('-', ''))",
            "        [Console]::Out.Flush()",
            "        $hubo = $true",
            "      }",
            "    } catch { [Console]::Out.WriteLine('PERDIDO ' + $_.Exception.Message); [Console]::Out.Flush(); try { $p.Close() } catch { }; $p = $null }",
            "  }",
            "  if ($t.IsCompleted) {",
            "    $k = $t.Result",
            "    if ($k -le 0) { break }",
            "    $pend += [System.Text.Encoding]::ASCII.GetString($buf, 0, $k)",
            "    $t = $in.ReadAsync($buf, 0, 4096)",
            "    $hubo = $true",
            "    while (($i = $pend.IndexOf([char]10)) -ge 0) {",
            "      $l = $pend.Substring(0, $i).Trim()",
            "      $pend = $pend.Substring($i + 1)",
            "      if ($l -eq 'Q') { if ($p -ne $null) { try { $p.Close() } catch { } }; exit 0 }",
            "      try {",
            "        if ($l.StartsWith('O ')) {",
            "          $a = $l.Substring(2).Split(' ')",
            "          if ($p -ne $null) { try { $p.Close() } catch { }; $p = $null }",
            "          $sb = [System.IO.Ports.StopBits]::One",
            "          if ($a[2] -eq '2') { $sb = [System.IO.Ports.StopBits]::Two }",
            "          $q = New-Object System.IO.Ports.SerialPort -ArgumentList $a[0], ([int]$a[1]), ([System.IO.Ports.Parity]::None), 8, $sb",
            "          if ($a[3] -eq '1') { $q.Handshake = [System.IO.Ports.Handshake]::RequestToSend } elseif ($a[3] -eq '2') { $q.Handshake = [System.IO.Ports.Handshake]::None; $q.RtsEnable = $false } else { $q.Handshake = [System.IO.Ports.Handshake]::None; $q.RtsEnable = $true }",
            "          $q.DtrEnable = ($a[4] -eq '1')",
            "          $q.ReadTimeout = 500; $q.WriteTimeout = 1500",
            "          $q.Open()",
            "          $q.DiscardInBuffer()",
            "          $p = $q",
            "          [Console]::Out.WriteLine('OK')",
            "        } elseif ($l.StartsWith('W ')) {",
            "          $h = $l.Substring(2)",
            "          $b = New-Object byte[] ($h.Length / 2)",
            "          for ($j = 0; $j -lt $b.Length; $j++) { $b[$j] = [Convert]::ToByte($h.Substring(2 * $j, 2), 16) }",
            "          if ($p -eq $null) { [Console]::Out.WriteLine('PERDIDO el puerto no está abierto') } else { $p.Write($b, 0, $b.Length) }",
            "        } elseif ($l -eq 'C') {",
            "          if ($p -ne $null) { try { $p.Close() } catch { }; $p = $null }",
            "          [Console]::Out.WriteLine('OK')",
            "        }",
            "      } catch { [Console]::Out.WriteLine('ERR ' + $_.Exception.Message) }",
            "      [Console]::Out.Flush()",
            "    }",
            "  }",
            "  if (-not $hubo) { [System.Threading.Thread]::Sleep(4) }",
            "}",
            "if ($p -ne $null) { try { $p.Close() } catch { } }");

    /** 2.47: quién abre los puertos en «Buscar mi emisora» (en las pruebas se cambia por emisoras simuladas). */
    static Callable<PuertoSerie> nuevo = PuertoSerie::new;

    /** 2.27: para IcomRed (conexión por red): sin PowerShell; escribe, cierra y dice si está vivo a su manera. */
    protected PuertoSerie(boolean sinPowerShell) {
        proceso = null;
        entrada = null;
    }

    /** 2.27: lo que llega (lo usa IcomRed con los datos de la red). */
    protected void entregar(byte[] b) {
        try { alRecibir.accept(b); } catch (Throwable ex) { System.err.println("[CAT directo] " + ex); }
    }

    PuertoSerie() throws Exception {
        String codificado = Base64.getEncoder().encodeToString(SCRIPT.getBytes(StandardCharsets.UTF_16LE));
        ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-EncodedCommand", codificado);
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);   // los avisos de PowerShell («#< CLIXML»…) no interesan
        try {
            proceso = pb.start();
        } catch (IOException e) {
            throw new Exception("no se encuentra PowerShell en este ordenador");
        }
        entrada = new BufferedWriter(new OutputStreamWriter(proceso.getOutputStream(), StandardCharsets.US_ASCII));
        Thread lector = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(proceso.getInputStream(), StandardCharsets.UTF_8))) {
                String l;
                while ((l = r.readLine()) != null) {
                    l = l.trim();
                    if (l.startsWith("R ")) {
                        byte[] b = deHex(l.substring(2));
                        try { alRecibir.accept(b); } catch (Throwable ex) { System.err.println("[CAT directo] " + ex); }
                    } else if (l.startsWith("PERDIDO")) {
                        ControlEmisora.registroCat("CAT directo: se ha perdido " + puerto + " (" + l.substring(7).trim() + ")");
                    } else if (l.equals("LISTO") || l.equals("OK") || l.startsWith("ERR")) {
                        respuestas.add(l);   // cualquier otra línea (avisos de Windows) se ignora
                    }
                }
            } catch (IOException ignored) { }
            respuestas.add("ERR PowerShell se ha cerrado");
        }, "PuertoSerie");
        lector.setDaemon(true);
        lector.start();
        String r = respuestas.poll(15, TimeUnit.SECONDS);
        if (!"LISTO".equals(r)) {
            proceso.destroyForcibly();
            throw new Exception("PowerShell no arranca" + (r == null ? "" : ": " + r));
        }
    }

    void alRecibir(Consumer<byte[]> c) { alRecibir = c == null ? b -> { } : c; }

    /** Abre (o vuelve a abrir con otros ajustes) el puerto. Lanza una excepción con el motivo si no se puede. */
    synchronized void abrir(String puerto, int baudios, int bitsParada, boolean rtsCts, boolean dtr) throws Exception {
        abrir(puerto, baudios, bitsParada, rtsCts ? 1 : 0, dtr);
    }

    /** Igual, eligiendo la línea RTS: 1 = control de flujo RTS/CTS, 0 = sin control y RTS encendida, 2 = sin control y RTS apagada. */
    synchronized void abrir(String puerto, int baudios, int bitsParada, int rts, boolean dtr) throws Exception {
        if (puerto == null || !puerto.matches("COM[0-9]{1,3}")) throw new Exception("elige el puerto COM de la emisora");
        this.puerto = puerto;
        respuestas.clear();
        linea("O " + puerto + " " + baudios + " " + (bitsParada == 2 ? 2 : 1) + " " + (rts == 1 || rts == 2 ? rts : 0) + " " + (dtr ? 1 : 0));
        String r = respuestas.poll(8, TimeUnit.SECONDS);
        if (!"OK".equals(r)) throw new Exception("no se puede abrir " + puerto + (r == null ? " (no contesta)" : ": " + limpiarError(r)));
    }

    synchronized void escribir(byte[] b) throws IOException {
        if (cerrado) throw new IOException("el puerto está cerrado");
        StringBuilder sb = new StringBuilder("W ");
        for (byte x : b) sb.append(String.format("%02X", x & 0xFF));
        linea(sb.toString());
    }

    void escribir(String ascii) throws IOException { escribir(ascii.getBytes(StandardCharsets.US_ASCII)); }

    boolean vivo() { return !cerrado && proceso.isAlive(); }

    /** 2.48: lo suelta en el acto, sin esperar a lo que quede por mandar (una emisora apagada tiene el cable parado y tardaba segundos). */
    void cerrarYa() {
        if (proceso == null) { close(); return; }   // por red: se despide como siempre
        cerrado = true;
        proceso.destroyForcibly();
        try { proceso.waitFor(2, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
    }

    private void linea(String l) throws IOException {
        entrada.write(l);
        entrada.write('\n');
        entrada.flush();
    }

    private static String limpiarError(String r) {
        String t = r.replaceFirst("^ERR ?", "");
        if (t.contains("denied") || t.contains("denegado")) return "lo está usando otro programa (¿OmniRig, WSJT-X…?)";
        if (t.contains("does not exist") || t.contains("no existe")) return "ese puerto no existe (¿cable desenchufado?)";
        return t;
    }

    private static byte[] deHex(String h) {
        byte[] b = new byte[h.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
        return b;
    }

    @Override
    public synchronized void close() {
        if (cerrado) return;
        cerrado = true;
        try { linea("C"); linea("Q"); entrada.close(); } catch (IOException ignored) { }
        try { if (!proceso.waitFor(3, TimeUnit.SECONDS)) proceso.destroyForcibly(); } catch (InterruptedException e) { proceso.destroyForcibly(); }
    }
}
