package org.example;

import java.nio.file.Path;
import java.util.Set;

/**
 * Opciones de ejecución leídas de la línea de órdenes.
 *
 * Se valida todo aquí, antes de empezar a trabajar, para que un error de
 * escritura del usuario nunca deje el trabajo a medias.
 */
final class Opciones {

    private static final Set<String> COMANDOS =
            Set.of("vigilar", "organizar", "deshacer", "generar", "benchmark");

    String comando;
    Path carpeta;
    int trabajadores = Runtime.getRuntime().availableProcessors();
    boolean simular;
    boolean confirmado;        // --si
    boolean sinMiniaturas;
    boolean silencioso;        // no imprime una línea por archivo (lo usa el benchmark)
    Path reglas;               // null = reglas por defecto incluidas en el programa
    int archivos = 200;
    int mb = 5;
    int repeticiones = 3;
    int maxTrabajadores = Math.max(8, Runtime.getRuntime().availableProcessors());

    static boolean esAyuda(String arg) {
        return arg.equals("ayuda") || arg.equals("help") || arg.equals("-h") || arg.equals("--help");
    }

    /** Copia de las opciones (el benchmark la usa para variar solo el número de trabajadores). */
    Opciones copia() {
        Opciones o = new Opciones();
        o.comando = comando;
        o.carpeta = carpeta;
        o.trabajadores = trabajadores;
        o.simular = simular;
        o.confirmado = confirmado;
        o.sinMiniaturas = sinMiniaturas;
        o.silencioso = silencioso;
        o.reglas = reglas;
        o.archivos = archivos;
        o.mb = mb;
        o.repeticiones = repeticiones;
        o.maxTrabajadores = maxTrabajadores;
        return o;
    }

    static Opciones parsear(String[] args) {
        Opciones o = new Opciones();
        o.comando = args[0].toLowerCase();
        if (!COMANDOS.contains(o.comando)) {
            throw new IllegalArgumentException("Comando desconocido: '" + args[0] + "'");
        }

        for (int i = 1; i < args.length; i++) {
            String a = args[i];
            switch (a) {
                case "-t", "--trabajadores" -> o.trabajadores = entero(args, ++i, a, 1, 64);
                case "--simular" -> o.simular = true;
                case "--si" -> o.confirmado = true;
                case "--sin-miniaturas" -> o.sinMiniaturas = true;
                case "--reglas" -> o.reglas = Path.of(valor(args, ++i, a));
                case "--archivos" -> o.archivos = entero(args, ++i, a, 1, 100_000);
                case "--mb" -> o.mb = entero(args, ++i, a, 1, 1024);
                case "--repeticiones" -> o.repeticiones = entero(args, ++i, a, 1, 20);
                case "--max-trabajadores" -> o.maxTrabajadores = entero(args, ++i, a, 1, 64);
                default -> {
                    if (a.startsWith("-")) {
                        throw new IllegalArgumentException("Opción desconocida: " + a);
                    }
                    if (o.carpeta != null) {
                        throw new IllegalArgumentException("Solo se puede indicar una carpeta (sobra: " + a + ")");
                    }
                    o.carpeta = Path.of(a);
                }
            }
        }

        if (o.carpeta == null) {
            if (o.comando.equals("vigilar")) {
                // Por defecto se vigila la carpeta Descargas del usuario (Windows y Linux).
                o.carpeta = Path.of(System.getProperty("user.home"), "Downloads");
            } else {
                throw new IllegalArgumentException("El comando '" + o.comando + "' necesita una carpeta.");
            }
        }
        o.carpeta = o.carpeta.toAbsolutePath().normalize();
        return o;
    }

    private static String valor(String[] args, int i, String opcion) {
        if (i >= args.length) {
            throw new IllegalArgumentException("Falta el valor de " + opcion);
        }
        return args[i];
    }

    private static int entero(String[] args, int i, String opcion, int min, int max) {
        String v = valor(args, i, opcion);
        try {
            int n = Integer.parseInt(v);
            if (n < min || n > max) {
                throw new IllegalArgumentException(opcion + " debe estar entre " + min + " y " + max + " (has puesto " + n + ")");
            }
            return n;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(opcion + " necesita un número entero (has puesto '" + v + "')");
        }
    }
}
