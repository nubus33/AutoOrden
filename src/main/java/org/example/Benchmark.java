package org.example;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * Comando "benchmark": compara la versión SECUENCIAL (1 trabajador) con la
 * PARALELA (2, 4, 8... trabajadores) sobre la misma carpeta.
 *
 * Se ejecuta en modo simulación: calcula todos los hashes y decide las carpetas,
 * pero no mueve nada. Así se puede repetir tantas veces como se quiera con
 * exactamente los mismos datos.
 *
 * Se mide la FASE 1 (análisis/hash), que es la que se paraleliza.
 * Antes de medir se hace una ejecución de "calentamiento" para que los archivos
 * estén en la caché del sistema operativo y la JVM haya optimizado el código;
 * si no, la primera medición saldría peor por culpa del disco y no del algoritmo.
 */
final class Benchmark {

    private final Opciones o;

    Benchmark(Opciones opciones) {
        this.o = opciones;
    }

    int ejecutar() throws IOException, InterruptedException {
        Comprobaciones.carpetaDeTrabajo(o.carpeta, false);
        int cpus = Runtime.getRuntime().availableProcessors();

        TreeSet<Integer> niveles = new TreeSet<>();
        for (int w = 1; w <= o.maxTrabajadores; w *= 2) {
            niveles.add(w);
        }
        if (cpus <= o.maxTrabajadores) {
            niveles.add(cpus);
        }

        String so = System.getProperty("os.name") + " " + System.getProperty("os.version") + " (" + System.getProperty("os.arch") + ")";
        String versionJava = System.getProperty("java.version");
        System.out.println("=== BENCHMARK AutoOrden ===");
        System.out.println("Sistema:       " + so);
        System.out.println("Procesadores:  " + cpus + " lógicos");
        System.out.println("Java:          " + versionJava);
        System.out.println("Repeticiones:  " + o.repeticiones + " por configuración");
        System.out.println("Trabajadores:  " + niveles);

        System.out.print("Calentamiento (cargar archivos en caché)... ");
        Organizador.Medicion calentamiento = medir(cpus);
        if (calentamiento == null) {
            System.out.println();
            System.out.println("No hay archivos en la carpeta. Crea datos con: generar <carpeta>");
            return 1;
        }
        System.out.printf("%d archivos, %s%n%n", calentamiento.archivos(),
                Estadisticas.formatearBytes(calentamiento.bytes()));

        List<double[]> filas = new ArrayList<>();   // {trabajadores, media, mejor, aceleracion, eficiencia}
        double base = 0;
        System.out.println("Trabaj. | Media (ms) | Mejor (ms) | Aceleración | Eficiencia");
        System.out.println("--------+------------+------------+-------------+-----------");
        for (int w : niveles) {
            long suma = 0, mejor = Long.MAX_VALUE;
            for (int rep = 0; rep < o.repeticiones; rep++) {
                long ms = medir(w).msAnalisis();
                suma += ms;
                mejor = Math.min(mejor, ms);
            }
            double media = (double) suma / o.repeticiones;
            if (w == 1) {
                base = media;
            }
            double acel = base / Math.max(media, 1);
            double efic = acel / w;
            filas.add(new double[]{w, media, mejor, acel, efic});
            System.out.printf("%7d | %10.0f | %10d | %10.2fx | %8.0f %%%n", w, media, mejor, acel, efic * 100);
        }

        // Conclusión automática: mejor configuración y dónde deja de compensar
        double[] mejorFila = filas.get(0);
        for (double[] f : filas) {
            if (f[1] < mejorFila[1]) mejorFila = f;
        }
        System.out.printf("%nMejor resultado: %d trabajadores, %.2f veces más rápido que la versión secuencial.%n",
                (int) mejorFila[0], mejorFila[3]);
        for (int i = 1; i < filas.size(); i++) {
            if (filas.get(i)[3] < filas.get(i - 1)[3] * 1.10) {
                System.out.printf("A partir de %d trabajadores la mejora es menor del 10 %%: el límite lo ponen "
                        + "los núcleos disponibles (%d) y la lectura del disco.%n", (int) filas.get(i)[0], cpus);
                break;
            }
        }

        Path csv = guardarCsv(filas, so, versionJava, cpus, calentamiento);
        System.out.println("Resultados guardados en: " + csv);
        return 0;
    }

    private Organizador.Medicion medir(int trabajadores) throws IOException, InterruptedException {
        Opciones copia = o.copia();
        copia.trabajadores = trabajadores;
        copia.simular = true;
        copia.silencioso = true;
        copia.confirmado = true;
        copia.sinMiniaturas = true;
        return new Organizador(copia).procesar();
    }

    private Path guardarCsv(List<double[]> filas, String so, String versionJava, int cpus,
                            Organizador.Medicion datos) throws IOException {
        Path dir = Path.of("resultados");
        Files.createDirectories(dir);
        String fecha = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        Path csv = dir.resolve("benchmark_" + fecha + ".csv").toAbsolutePath();
        try (PrintWriter pw = new PrintWriter(Files.newBufferedWriter(csv, StandardCharsets.UTF_8))) {
            pw.println("# Sistema: " + so);
            pw.println("# Procesadores logicos: " + cpus);
            pw.println("# Java: " + versionJava);
            pw.println("# Carpeta: " + o.carpeta);
            pw.println("# Archivos: " + datos.archivos() + " (" + datos.bytes() + " bytes)");
            pw.println("# Repeticiones: " + o.repeticiones);
            pw.println("trabajadores;media_ms;mejor_ms;aceleracion;eficiencia");
            for (double[] f : filas) {
                pw.printf(java.util.Locale.ROOT, "%d;%.1f;%d;%.3f;%.3f%n",
                        (int) f[0], f[1], (long) f[2], f[3], f[4]);
            }
        }
        return csv;
    }
}
