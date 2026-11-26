package org.example;

import java.time.Duration;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * Contadores compartidos por todos los hilos trabajadores.
 *
 * Un "contador++" normal NO es seguro con varios hilos: son tres pasos
 * (leer, sumar, escribir) y dos hilos pueden pisarse y perder una cuenta.
 * Por eso se usan clases atómicas (AtomicInteger, AtomicLong, LongAdder)
 * y un ConcurrentHashMap, que garantizan que ninguna suma se pierde.
 */
final class Estadisticas {

    private final ConcurrentHashMap<String, LongAdder> porCarpeta = new ConcurrentHashMap<>();
    final AtomicInteger procesados = new AtomicInteger();
    final AtomicInteger duplicados = new AtomicInteger();
    final AtomicInteger ignorados = new AtomicInteger();
    final AtomicInteger errores = new AtomicInteger();
    final AtomicInteger miniaturas = new AtomicInteger();
    final AtomicInteger miniaturasFallidas = new AtomicInteger();
    final AtomicLong bytes = new AtomicLong();
    final AtomicLong bytesDuplicados = new AtomicLong();

    void anotar(String carpeta, long tamano) {
        porCarpeta.computeIfAbsent(carpeta, c -> new LongAdder()).increment();
        procesados.incrementAndGet();
        bytes.addAndGet(tamano);
    }

    void imprimirResumen(Duration duracion, boolean simulacion) {
        System.out.println();
        System.out.println("========== RESUMEN" + (simulacion ? " (SIMULACIÓN: no se ha movido nada)" : "") + " ==========");
        Map<String, LongAdder> ordenado = new TreeMap<>(porCarpeta);
        ordenado.forEach((carpeta, n) -> System.out.printf("  %-14s %5d archivos%n", carpeta, n.sum()));
        System.out.printf("  Total procesados:  %d (%s)%n", procesados.get(), formatearBytes(bytes.get()));
        System.out.printf("  Duplicados:        %d (%s que podrías liberar)%n", duplicados.get(), formatearBytes(bytesDuplicados.get()));
        System.out.printf("  Ignorados:         %d%n", ignorados.get());
        System.out.printf("  Errores:           %d%n", errores.get());
        if (miniaturas.get() + miniaturasFallidas.get() > 0) {
            System.out.printf("  Miniaturas vídeo:  %d correctas, %d fallidas%n", miniaturas.get(), miniaturasFallidas.get());
        }
        if (duracion != null) {
            System.out.printf("  Tiempo:            %.2f s%n", duracion.toMillis() / 1000.0);
        }
        System.out.println("===================================================");
    }

    static String formatearBytes(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format("%.1f KB", b / 1024.0);
        if (b < 1024L * 1024 * 1024) return String.format("%.1f MB", b / (1024.0 * 1024));
        return String.format("%.2f GB", b / (1024.0 * 1024 * 1024));
    }
}
