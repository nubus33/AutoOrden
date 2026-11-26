package org.example;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Comando "deshacer": devuelve cada archivo a su ubicación original leyendo el
 * registro de movimientos, del último al primero.
 *
 * Nunca sobrescribe: si en la ruta original ya hay otro archivo, ese movimiento se salta.
 */
final class Deshacer {

    private final Opciones o;

    Deshacer(Opciones opciones) {
        this.o = opciones;
    }

    int ejecutar() throws IOException {
        Path base = o.carpeta;
        Comprobaciones.carpetaDeTrabajo(base, true);
        Path datos = base.resolve(RegistroMovimientos.CARPETA_DATOS);
        Path log = datos.resolve(RegistroMovimientos.FICHERO);
        if (!Files.exists(log)) {
            System.out.println("No hay movimientos que deshacer en " + base);
            return 0;
        }

        List<Path[]> movimientos = new ArrayList<>();
        int malformadas = 0;
        for (String linea : Files.readAllLines(log, StandardCharsets.UTF_8)) {
            String[] partes = linea.split("\t");
            if (partes.length != 3) {
                malformadas++;
                continue;
            }
            movimientos.add(new Path[]{Path.of(partes[1]), Path.of(partes[2])});
        }
        if (malformadas > 0) {
            System.err.println("[AVISO] " + malformadas + " líneas del registro no se entienden y se ignorarán.");
        }
        if (movimientos.isEmpty()) {
            System.out.println("El registro está vacío.");
            return 0;
        }
        if (!o.confirmado && !Comprobaciones.confirmar(
                "Se van a devolver " + movimientos.size() + " archivos a su ubicación original. ¿Continuar?")) {
            System.out.println("Cancelado.");
            return 0;
        }

        Collections.reverse(movimientos);       // deshacer en orden inverso
        int ok = 0, saltados = 0;
        for (Path[] m : movimientos) {
            Path original = m[0], actual = m[1];
            if (!Files.exists(actual)) {
                System.out.println("[SALTADO] Ya no existe: " + actual.getFileName());
                saltados++;
            } else if (Files.exists(original)) {
                System.out.println("[SALTADO] Ya hay un archivo en " + original + " (no se sobrescribe)");
                saltados++;
            } else {
                Files.createDirectories(original.getParent());
                Files.move(actual, original);
                System.out.println("[DESHECHO] " + actual.getFileName() + " -> " + original);
                ok++;
            }
        }

        // El registro usado se archiva con la fecha, para no deshacer dos veces lo mismo.
        String fecha = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        Files.move(log, datos.resolve("movimientos_deshecho_" + fecha + ".tsv"));

        // Se borran SOLO las carpetas de destino que hayan quedado vacías.
        Reglas reglas = Reglas.cargar(o.reglas);
        List<String> carpetas = new ArrayList<>(reglas.carpetas());
        carpetas.add(Reglas.DUPLICADOS);
        for (String c : carpetas) {
            borrarSiVacia(base.resolve(c));
        }

        System.out.printf("%nDeshechos: %d   Saltados: %d%n", ok, saltados);
        if (Files.isDirectory(base.resolve("Videos").resolve("miniaturas"))) {
            System.out.println("Nota: las miniaturas generadas se conservan en Videos/miniaturas.");
        }
        return 0;
    }

    private static void borrarSiVacia(Path dir) {
        try {
            Files.deleteIfExists(dir);
        } catch (DirectoryNotEmptyException e) {
            // tiene archivos: se deja
        } catch (IOException e) {
            // sin permisos u otro problema: se deja
        }
    }
}
