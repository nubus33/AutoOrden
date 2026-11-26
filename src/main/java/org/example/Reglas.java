package org.example;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

/**
 * Reglas de clasificación: a qué carpeta va cada extensión.
 *
 * Se leen de un fichero .properties con el formato Carpeta=ext1,ext2,...
 * Una vez cargadas no se modifican, así que varios hilos pueden consultarlas
 * a la vez sin necesidad de sincronización.
 */
final class Reglas {

    static final String OTROS = "Otros";
    static final String DUPLICADOS = "Duplicados";

    private final Map<String, String> carpetaPorExtension = new HashMap<>();
    private final Set<String> carpetas = new TreeSet<>();

    private Reglas() {
    }

    static Reglas cargar(Path fichero) throws IOException {
        Properties p = new Properties();
        if (fichero == null) {
            try (InputStream in = Reglas.class.getResourceAsStream("/reglas.properties")) {
                if (in == null) {
                    throw new IOException("No se encuentra reglas.properties dentro del programa");
                }
                p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
        } else {
            if (!Files.isRegularFile(fichero)) {
                throw new IOException("El fichero de reglas no existe: " + fichero);
            }
            try (Reader r = Files.newBufferedReader(fichero, StandardCharsets.UTF_8)) {
                p.load(r);
            }
        }

        Reglas reglas = new Reglas();
        for (String carpeta : p.stringPropertyNames()) {
            // Seguridad: el nombre de carpeta no puede salirse de la carpeta organizada.
            if (carpeta.isBlank() || carpeta.contains("/") || carpeta.contains("\\") || carpeta.contains("..")) {
                throw new IOException("Nombre de carpeta no válido en las reglas: '" + carpeta + "'");
            }
            for (String ext : p.getProperty(carpeta).split(",")) {
                String e = ext.trim().toLowerCase(Locale.ROOT);
                if (e.startsWith(".")) {
                    e = e.substring(1);
                }
                if (e.isEmpty()) {
                    continue;
                }
                String anterior = reglas.carpetaPorExtension.putIfAbsent(e, carpeta);
                if (anterior != null && !anterior.equals(carpeta)) {
                    System.err.println("Aviso: la extensión ." + e + " aparece en '" + anterior
                            + "' y en '" + carpeta + "'. Se usará '" + anterior + "'.");
                }
            }
            reglas.carpetas.add(carpeta);
        }
        if (reglas.carpetaPorExtension.isEmpty()) {
            throw new IOException("El fichero de reglas no contiene ninguna regla válida");
        }
        reglas.carpetas.add(OTROS);
        return reglas;
    }

    /** Devuelve la carpeta destino según la extensión del archivo. */
    String carpetaPara(Path archivo) {
        String ext = extension(archivo.getFileName().toString());
        return carpetaPorExtension.getOrDefault(ext, OTROS);
    }

    /** Carpetas de destino conocidas (sin contar Duplicados). */
    Set<String> carpetas() {
        return Collections.unmodifiableSet(carpetas);
    }

    static String extension(String nombre) {
        int punto = nombre.lastIndexOf('.');
        return (punto > 0 && punto < nombre.length() - 1)
                ? nombre.substring(punto + 1).toLowerCase(Locale.ROOT)
                : "";
    }
}
