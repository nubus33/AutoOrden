package org.example;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Registro de todos los movimientos realizados (fichero .autoorden/movimientos.tsv).
 *
 * Sirve para dos cosas: tener un historial y poder DESHACER lo que se ha hecho.
 * Formato de cada línea:  fecha TAB rutaOriginal TAB rutaNueva
 *
 * El método anotar() es synchronized porque varios hilos escriben en el MISMO
 * fichero. Sin sincronización dos líneas podrían mezclarse a medias y el
 * registro quedaría corrupto (y no se podría deshacer).
 */
final class RegistroMovimientos implements AutoCloseable {

    static final String CARPETA_DATOS = ".autoorden";
    static final String FICHERO = "movimientos.tsv";
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final BufferedWriter salida;

    RegistroMovimientos(Path carpetaBase) throws IOException {
        Path dir = carpetaBase.resolve(CARPETA_DATOS);
        Files.createDirectories(dir);
        salida = Files.newBufferedWriter(dir.resolve(FICHERO), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    synchronized void anotar(Path origen, Path destino) {
        try {
            salida.write(LocalDateTime.now().format(FECHA) + "\t" + origen + "\t" + destino);
            salida.newLine();
            salida.flush();            // se escribe ya: si el programa se corta, no se pierde
        } catch (IOException e) {
            System.err.println("Aviso: no se pudo escribir en el registro: " + e.getMessage());
        }
    }

    @Override
    public synchronized void close() throws IOException {
        salida.close();
    }
}
