package org.example;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

/**
 * Comando "generar": crea una carpeta de prueba REPRODUCIBLE.
 *
 * Usa un generador aleatorio con semilla fija (42): con las mismas opciones se
 * crean exactamente los mismos archivos en cualquier ordenador, así los casos
 * de prueba y el benchmark se pueden repetir.
 *
 * Incluye a propósito casos difíciles: duplicados, nombres con espacios y
 * tildes, extensión en mayúsculas, sin extensión, archivo vacío, vídeo corrupto,
 * descarga a medias y archivo oculto.
 */
final class GeneradorPruebas {

    private static final String[] EXTENSIONES =
            {"jpg", "png", "pdf", "docx", "mp4", "zip", "exe", "txt", "mp3", "xlsx", "java", "dat"};

    private final Opciones o;

    GeneradorPruebas(Opciones opciones) {
        this.o = opciones;
    }

    int ejecutar() throws IOException {
        Path c = o.carpeta;
        if (Files.exists(c)) {
            try (Stream<Path> s = Files.list(c)) {
                if (s.findAny().isPresent()) {
                    throw new IOException("La carpeta " + c + " ya existe y no está vacía. "
                            + "Elige una carpeta nueva para no mezclar tus archivos.");
                }
            }
        }
        Files.createDirectories(c);

        Random r = new Random(42);
        long max = o.mb * 1024L * 1024L;
        List<Path> creados = new ArrayList<>();
        long total = 0;
        int duplicados = 0;

        System.out.printf("Generando %d archivos de hasta %d MB en %s ...%n", o.archivos, o.mb, c);
        for (int i = 1; i <= o.archivos; i++) {
            Path p;
            if (i % 10 == 0 && !creados.isEmpty()) {
                // Cada 10 archivos, una copia exacta de otro (duplicado con distinto nombre)
                Path origen = creados.get(r.nextInt(creados.size()));
                String ext = Reglas.extension(origen.getFileName().toString());
                p = c.resolve(String.format("archivo_%04d (copia).%s", i, ext));
                Files.copy(origen, p);
                duplicados++;
            } else {
                String ext = EXTENSIONES[r.nextInt(EXTENSIONES.length)];
                p = c.resolve(String.format("archivo_%04d.%s", i, ext));
                long tam = max / 4 + (long) (r.nextDouble() * (max * 3 / 4));
                escribirAleatorio(p, tam, r);
                creados.add(p);
            }
            total += Files.size(p);
        }

        // Casos especiales
        escribirAleatorio(c.resolve("mi foto de vacaciones ñ á.jpg"), 200_000, r);
        escribirAleatorio(c.resolve("APUNTES EN MAYUSCULAS.PDF"), 150_000, r);
        escribirAleatorio(c.resolve("archivo_sin_extension"), 50_000, r);
        Files.createFile(c.resolve("vacio.txt"));
        escribirAleatorio(c.resolve("video_corrupto.mp4"), 300_000, r);           // FFmpeg fallará
        escribirAleatorio(c.resolve("descarga_a_medias.zip.crdownload"), 100_000, r); // debe ignorarse
        Files.writeString(c.resolve(".oculto"), "no tocar", StandardCharsets.UTF_8);     // debe ignorarse

        System.out.printf("Creados %d archivos (%s), de ellos %d duplicados, más 7 casos especiales:%n",
                o.archivos, Estadisticas.formatearBytes(total), duplicados);
        System.out.println("  - 'mi foto de vacaciones ñ á.jpg'     (espacios y caracteres especiales)");
        System.out.println("  - 'APUNTES EN MAYUSCULAS.PDF'         (extensión en mayúsculas)");
        System.out.println("  - 'archivo_sin_extension'             (debe ir a Otros)");
        System.out.println("  - 'vacio.txt'                         (archivo de 0 bytes)");
        System.out.println("  - 'video_corrupto.mp4'                (FFmpeg no podrá leerlo)");
        System.out.println("  - 'descarga_a_medias.zip.crdownload'  (debe ignorarse)");
        System.out.println("  - '.oculto'                           (debe ignorarse)");
        return 0;
    }

    private static void escribirAleatorio(Path p, long tamano, Random r) throws IOException {
        byte[] bloque = new byte[1024 * 1024];
        try (OutputStream out = Files.newOutputStream(p)) {
            long restante = tamano;
            while (restante > 0) {
                int n = (int) Math.min(bloque.length, restante);
                r.nextBytes(bloque);
                out.write(bloque, 0, n);
                restante -= n;
            }
        }
    }
}
