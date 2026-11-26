package org.example;

/** Texto de ayuda con la sintaxis de todos los comandos. */
final class Ayuda {

    private Ayuda() {
    }

    static void imprimir() {
        int cpus = Runtime.getRuntime().availableProcessors();
        System.out.println("""
                AutoOrden - organizador concurrente de descargas
                ================================================

                USO:  java -jar autoorden.jar <comando> [carpeta] [opciones]

                COMANDOS
                  vigilar [carpeta]     Vigila la carpeta (por defecto tu carpeta Descargas) y
                                        ordena cada archivo nuevo en cuanto termina de descargarse.
                                        Mientras vigila puedes escribir: estado | salir
                  organizar <carpeta>   Ordena de una vez todos los archivos que ya hay en la carpeta.
                  deshacer <carpeta>    Devuelve los archivos a su sitio original usando el registro.
                  generar <carpeta>     Crea un conjunto de archivos de prueba reproducible.
                  benchmark <carpeta>   Compara la versión secuencial con la paralela (no mueve nada).
                  ayuda                 Muestra esta ayuda.

                OPCIONES
                  -t, --trabajadores N  Número de hilos trabajadores (1 = secuencial). Por defecto: %d
                  --simular             Muestra qué se haría, sin mover ningún archivo.
                  --si                  No pide confirmación (útil para scripts).
                  --sin-miniaturas      No genera miniaturas de vídeo con FFmpeg.
                  --reglas FICHERO      Usa un fichero de reglas propio (.properties).
                  --archivos N          [generar] Número de archivos a crear (por defecto 200).
                  --mb N                [generar] Tamaño máximo de cada archivo en MB (por defecto 5).
                  --repeticiones N      [benchmark] Repeticiones de cada medición (por defecto 3).
                  --max-trabajadores N  [benchmark] Máximo de trabajadores a probar (por defecto %d).

                EJEMPLOS
                  java -jar autoorden.jar generar pruebas
                  java -jar autoorden.jar organizar pruebas --simular
                  java -jar autoorden.jar organizar pruebas -t 4
                  java -jar autoorden.jar deshacer pruebas
                  java -jar autoorden.jar benchmark pruebas
                  java -jar autoorden.jar vigilar
                """.formatted(cpus, Math.max(8, cpus)));
    }
}
