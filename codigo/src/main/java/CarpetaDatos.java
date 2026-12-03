import java.io.File;

/**
 * Nombre de la carpeta de datos de Bitácora 26, dentro de Documentos.
 * Normalmente es «Libro de Guardia» (NO cambiar: ahí está la base de datos de cada usuario).
 * Si la carpeta donde está el programa se llama con «Tutorial» (por ejemplo «Bitacora 26 Tutorial»),
 * usa «Libro de Guardia Tutorial»: así se pueden grabar vídeos tutoriales sin tocar los datos de verdad.
 * Va en una clase aparte para que esté listo antes que nada (sin problemas de orden al arrancar).
 */
final class CarpetaDatos {
    private CarpetaDatos() {}

    static final boolean TUTORIAL = esTutorial();
    static final String NOMBRE = TUTORIAL ? "Libro de Guardia Tutorial" : "Libro de Guardia";

    private static boolean esTutorial() {
        try {
            if ("true".equalsIgnoreCase(System.getProperty("bitacora26.tutorial"))) return true;
            String exe = System.getProperty("jpackage.app-path");
            if (exe == null || exe.isBlank()) return false;
            File carpeta = new File(exe).getAbsoluteFile().getParentFile();
            return carpeta != null && carpeta.getName().toLowerCase().contains("tutorial");
        } catch (Exception e) {
            return false;
        }
    }
}
