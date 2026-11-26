package org.example;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Lanza procesos externos del sistema operativo con ProcessBuilder.
 *
 * Decisiones importantes:
 *  - Los argumentos se pasan como LISTA (no como una cadena con "cmd /c" o "bash -c").
 *    Así los nombres con espacios o tildes funcionan igual en Windows y en Linux
 *    sin pelearse con comillas, y no hay riesgo de inyectar comandos.
 *  - La salida y los errores del proceso se unen (redirectErrorStream) y se
 *    redirigen a un fichero temporal. Si no se leyera esa salida, el buffer del
 *    sistema operativo se llenaría y el proceso hijo se quedaría bloqueado.
 *  - Cada proceso tiene un tiempo máximo. Si lo supera se mata (destroyForcibly).
 *  - Se guarda la lista de procesos vivos para poder matarlos si el usuario
 *    cierra el programa (Ctrl+C), y no dejar procesos "huérfanos".
 */
final class EjecutorExterno {

    /** Resultado de un proceso externo. */
    record Resultado(int codigoSalida, boolean timeout, String salida) {
        boolean correcto() {
            return !timeout && codigoSalida == 0;
        }
    }

    // Conjunto concurrente: varios hilos trabajadores añaden y quitan procesos a la vez.
    private final Set<Process> activos = ConcurrentHashMap.newKeySet();

    Resultado ejecutar(List<String> comando, Duration tiempoMaximo) throws IOException, InterruptedException {
        Path log = Files.createTempFile("autoorden-", ".log");
        ProcessBuilder pb = new ProcessBuilder(comando);
        pb.redirectErrorStream(true);          // stderr -> stdout
        pb.redirectOutput(log.toFile());       // stdout -> fichero (evita el bloqueo del buffer)
        Process proceso = pb.start();          // IOException si el programa no existe
        activos.add(proceso);
        try {
            boolean terminado = proceso.waitFor(tiempoMaximo.toMillis(), TimeUnit.MILLISECONDS);
            if (!terminado) {
                proceso.destroyForcibly();
                proceso.waitFor(5, TimeUnit.SECONDS);
                return new Resultado(-1, true, ultimasLineas(log));
            }
            return new Resultado(proceso.exitValue(), false, ultimasLineas(log));
        } finally {
            activos.remove(proceso);
            Files.deleteIfExists(log);
        }
    }

    /** Comprueba si un programa está instalado ejecutando "programa -version". */
    boolean disponible(String programa) {
        try {
            return ejecutar(List.of(programa, "-version"), Duration.ofSeconds(10)).correcto();
        } catch (IOException e) {
            return false;                      // no está instalado o no está en el PATH
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** Mata todos los procesos externos que sigan vivos (se llama al cerrar el programa). */
    void matarTodos() {
        for (Process p : activos) {
            p.destroyForcibly();
        }
    }

    private static String ultimasLineas(Path log) {
        try {
            List<String> lineas = Files.readAllLines(log, StandardCharsets.UTF_8);
            int desde = Math.max(0, lineas.size() - 3);
            return String.join(" | ", lineas.subList(desde, lineas.size())).trim();
        } catch (IOException e) {
            return "(no se pudo leer la salida del proceso)";
        }
    }
}
