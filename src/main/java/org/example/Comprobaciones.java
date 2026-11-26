package org.example;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** Comprobaciones de seguridad y lectura de confirmaciones del usuario. */
final class Comprobaciones {

    private static final BufferedReader ENTRADA = new BufferedReader(new InputStreamReader(System.in));

    private Comprobaciones() {
    }

    /**
     * Comprueba que se puede trabajar sobre la carpeta. Por seguridad se rechaza
     * la raíz del disco y la carpeta personal completa (moveríamos archivos del sistema).
     */
    static void carpetaDeTrabajo(Path carpeta, boolean necesitaEscribir) throws IOException {
        if (!Files.exists(carpeta)) {
            throw new IOException("La carpeta no existe: " + carpeta);
        }
        if (!Files.isDirectory(carpeta)) {
            throw new IOException("No es una carpeta: " + carpeta);
        }
        if (!Files.isReadable(carpeta)) {
            throw new IOException("No tienes permiso de lectura en: " + carpeta);
        }
        if (necesitaEscribir && !Files.isWritable(carpeta)) {
            throw new IOException("No tienes permiso de escritura en: " + carpeta);
        }
        Path home = Path.of(System.getProperty("user.home")).toAbsolutePath().normalize();
        if (carpeta.getParent() == null || carpeta.equals(home)) {
            throw new IOException("Por seguridad no se permite organizar la raíz del disco ni tu carpeta personal completa: " + carpeta);
        }
    }

    /** Lee una línea de la consola (null si no hay entrada disponible). */
    static String leerLinea() {
        try {
            return ENTRADA.readLine();
        } catch (IOException e) {
            return null;
        }
    }

    /** Pide confirmación. Si no hay consola (entrada cerrada), se responde NO por seguridad. */
    static boolean confirmar(String pregunta) {
        System.out.print(pregunta + " (s/n): ");
        System.out.flush();
        String r = leerLinea();
        if (r == null) {
            System.out.println();
            return false;
        }
        r = r.trim().toLowerCase(Locale.ROOT);
        return r.equals("s") || r.equals("si") || r.equals("sí") || r.equals("y") || r.equals("yes");
    }
}
