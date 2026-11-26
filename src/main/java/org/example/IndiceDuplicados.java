package org.example;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

/**
 * Detecta archivos duplicados comparando su huella SHA-256.
 *
 * Dos archivos con el mismo hash tienen el mismo contenido, aunque se llamen
 * distinto (por ejemplo "foto.jpg" y "foto (1).jpg" descargada dos veces).
 *
 * Calcular el hash obliga a leer el archivo entero y hacer muchos cálculos:
 * es la parte COSTOSA del programa y por eso tiene sentido repartirla entre
 * varios hilos.
 */
final class IndiceDuplicados {

    // hash -> nombre del primer archivo visto con ese contenido.
    // putIfAbsent es atómico: si dos hilos registran a la vez el mismo hash,
    // solo uno "gana" y el otro recibe el original. Así no hay carreras.
    private final ConcurrentHashMap<String, Path> vistos = new ConcurrentHashMap<>();

    /**
     * Registra un hash.
     * @return null si es la primera vez que se ve ese contenido,
     *         o la ruta del archivo original si es un duplicado.
     */
    Path registrar(String hash, Path archivo) {
        return vistos.putIfAbsent(hash, archivo);
    }

    /** Actualiza la ruta guardada cuando el archivo original se ha movido. */
    void actualizarRuta(String hash, Path antigua, Path nueva) {
        vistos.replace(hash, antigua, nueva);
    }

    int tamano() {
        return vistos.size();
    }

    /** Calcula el SHA-256 leyendo el archivo por bloques de 64 KB (no lo carga entero en memoria). */
    static String sha256(Path archivo) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            try (InputStream in = Files.newInputStream(archivo)) {
                int leidos;
                while ((leidos = in.read(buffer)) != -1) {
                    md.update(buffer, 0, leidos);
                }
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Java no soporta SHA-256", e); // no ocurre en ningún JDK estándar
        }
    }

    /**
     * Indexa en paralelo los archivos que YA estaban organizados en las subcarpetas,
     * para detectar como duplicada una descarga nueva que ya tenías guardada.
     */
    void indexarExistentes(Path base, Reglas reglas, int trabajadores) throws InterruptedException {
        List<Path> archivos = new ArrayList<>();
        for (String carpeta : reglas.carpetas()) {
            Path dir = base.resolve(carpeta);
            if (!Files.isDirectory(dir)) continue;
            try (Stream<Path> s = Files.walk(dir)) {
                s.filter(Files::isRegularFile).forEach(archivos::add);
            } catch (IOException e) {
                System.err.println("Aviso: no se pudo leer " + dir + ": " + e.getMessage());
            }
        }
        if (archivos.isEmpty()) return;

        ExecutorService pool = Executors.newFixedThreadPool(trabajadores);
        try {
            List<Future<?>> tareas = new ArrayList<>();
            for (Path a : archivos) {
                tareas.add(pool.submit(() -> {
                    try {
                        vistos.putIfAbsent(sha256(a), a);
                    } catch (IOException e) {
                        // Si un archivo ya organizado no se puede leer, simplemente no se indexa.
                    }
                }));
            }
            for (Future<?> f : tareas) {
                try {
                    f.get();
                } catch (java.util.concurrent.ExecutionException e) {
                    // los errores ya se tratan dentro de la tarea
                }
            }
        } finally {
            pool.shutdown();
        }
        System.out.println("Indexados " + vistos.size() + " archivos ya organizados (para detectar duplicados).");
    }
}
