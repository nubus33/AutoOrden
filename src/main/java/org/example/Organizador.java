package org.example;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * Comando "organizar": ordena de una vez todos los archivos de una carpeta.
 *
 * Se trabaja en TRES FASES:
 *
 *  FASE 1 - Análisis (PARALELA): se calcula el hash de cada archivo. Cada archivo
 *           es una tarea independiente que se envía a un pool de N hilos
 *           (ExecutorService). Con N = 1 se usa un bucle normal: es la versión
 *           SECUENCIAL de referencia con la que se compara el benchmark.
 *
 *  FASE 2 - Ubicación (SECUENCIAL): se ordenan los archivos por nombre y se
 *           mueven uno a uno. Se hace en un solo hilo a propósito:
 *             - mover dentro del mismo disco tarda milisegundos, paralelizarlo no mejora;
 *             - así el resultado es determinista: entre dos duplicados, siempre se
 *               queda como original el de nombre menor, da igual cuántos hilos haya.
 *
 *  FASE 3 - Miniaturas (PARALELA): se lanzan procesos FFmpeg para los vídeos,
 *           como máximo N a la vez.
 */
final class Organizador {

    /** Tiempos medidos (los usa el benchmark). */
    record Medicion(int archivos, long bytes, long msAnalisis, long msTotal) {
    }

    private final Opciones o;

    Organizador(Opciones opciones) {
        this.o = opciones;
    }

    int ejecutar() throws IOException, InterruptedException {
        procesar();
        return 0;
    }

    /** Hace todo el trabajo. Devuelve null si no había nada que hacer o el usuario canceló. */
    Medicion procesar() throws IOException, InterruptedException {
        Path base = o.carpeta;
        Comprobaciones.carpetaDeTrabajo(base, !o.simular);
        Reglas reglas = Reglas.cargar(o.reglas);
        Estadisticas stats = new Estadisticas();

        List<Path> archivos = listarArchivos(base, stats);
        if (archivos.isEmpty()) {
            System.out.println("No hay archivos que organizar en " + base);
            return null;
        }
        long bytes = 0;
        for (Path a : archivos) {
            bytes += Files.size(a);
        }

        if (!o.silencioso) {
            System.out.printf("Carpeta: %s%nEncontrados %d archivos (%s). Trabajadores: %d (%s)%n",
                    base, archivos.size(), Estadisticas.formatearBytes(bytes), o.trabajadores,
                    o.trabajadores == 1 ? "secuencial" : "paralelo");
        }
        if (!o.simular && !o.confirmado
                && !Comprobaciones.confirmar("Se van a mover " + archivos.size() + " archivos a subcarpetas. ¿Continuar?")) {
            System.out.println("Cancelado. No se ha movido nada.");
            return null;
        }

        IndiceDuplicados indice = new IndiceDuplicados();
        if (!o.silencioso) {
            indice.indexarExistentes(base, reglas, o.trabajadores);
        }

        EjecutorExterno ejecutor = prepararFFmpeg();

        try (RegistroMovimientos registro = o.simular ? null : new RegistroMovimientos(base)) {
            ProcesadorArchivo proc = new ProcesadorArchivo(base, reglas, indice, stats, registro,
                    ejecutor, o.simular, o.silencioso);

            long t0 = System.nanoTime();

            // ---------- FASE 1: análisis (hash) ----------
            List<ProcesadorArchivo.Analisis> analisis = analizarTodos(archivos, proc);
            long t1 = System.nanoTime();

            // ---------- FASE 2: ubicación (secuencial y determinista) ----------
            analisis.sort(Comparator.comparing(a -> a.archivo().getFileName().toString()));
            List<Path> videos = new ArrayList<>();
            for (ProcesadorArchivo.Analisis a : analisis) {
                ProcesadorArchivo.Ubicacion u = proc.ubicar(a);
                if (u != null && !u.duplicado() && ProcesadorArchivo.esVideo(u.destino())) {
                    videos.add(u.destino());
                }
            }
            long t2 = System.nanoTime();

            // ---------- FASE 3: miniaturas con FFmpeg (procesos externos en paralelo) ----------
            if (ejecutor != null && !o.simular && !videos.isEmpty()) {
                System.out.println("Generando miniaturas de " + videos.size() + " vídeos con FFmpeg...");
                enParalelo(videos, v -> {
                    proc.generarMiniatura(v);
                    return null;
                });
            }
            long t3 = System.nanoTime();

            if (!o.silencioso) {
                stats.imprimirResumen(Duration.ofNanos(t3 - t0), o.simular);
                System.out.printf("  Fase 1 análisis (hash):  %d ms%n", (t1 - t0) / 1_000_000);
                System.out.printf("  Fase 2 mover archivos:   %d ms%n", (t2 - t1) / 1_000_000);
                if (t3 - t2 > 1_000_000) {
                    System.out.printf("  Fase 3 miniaturas:       %d ms%n", (t3 - t2) / 1_000_000);
                }
                if (!o.simular) {
                    System.out.println("Registro guardado en " + base.resolve(RegistroMovimientos.CARPETA_DATOS)
                            .resolve(RegistroMovimientos.FICHERO) + " (usa 'deshacer' para revertir).");
                }
            }
            return new Medicion(archivos.size(), bytes, (t1 - t0) / 1_000_000, (t3 - t0) / 1_000_000);
        }
    }

    /** Solo archivos normales del primer nivel; las subcarpetas (ya organizadas) no se tocan. */
    private List<Path> listarArchivos(Path base, Estadisticas stats) throws IOException {
        List<Path> lista = new ArrayList<>();
        try (Stream<Path> s = Files.list(base)) {
            s.filter(Files::isRegularFile).forEach(p -> {
                if (ProcesadorArchivo.esIgnorable(p)) {
                    stats.ignorados.incrementAndGet();
                    if (!o.silencioso) {
                        System.out.println("[IGNORADO] " + p.getFileName() + " (temporal, oculto o del sistema)");
                    }
                } else {
                    lista.add(p);
                }
            });
        }
        return lista;
    }

    /** Fase 1: secuencial si hay 1 trabajador, paralela con un pool si hay más. */
    private List<ProcesadorArchivo.Analisis> analizarTodos(List<Path> archivos, ProcesadorArchivo proc)
            throws InterruptedException {
        AtomicInteger hechos = new AtomicInteger();
        int total = archivos.size();
        int paso = Math.max(1, total / 10);

        List<ProcesadorArchivo.Analisis> resultado;
        if (o.trabajadores == 1) {
            // Versión SECUENCIAL de referencia: un simple bucle en el hilo principal.
            resultado = new ArrayList<>();
            for (Path a : archivos) {
                resultado.add(proc.analizar(a));
                progreso(hechos.incrementAndGet(), total, paso);
            }
        } else {
            // Versión PARALELA: cada archivo es una tarea del pool.
            resultado = enParalelo(archivos, a -> {
                ProcesadorArchivo.Analisis r = proc.analizar(a);
                progreso(hechos.incrementAndGet(), total, paso);
                return r;
            });
        }
        resultado.removeIf(r -> r == null);   // los que fallaron ya se han contado como error
        return resultado;
    }

    private void progreso(int hechos, int total, int paso) {
        if (!o.silencioso && (hechos % paso == 0 || hechos == total)) {
            System.out.printf("  Analizando... %d/%d%n", hechos, total);
        }
    }

    interface Tarea<E, R> {
        R hacer(E elemento) throws Exception;
    }

    /**
     * Ejecuta una tarea por elemento en un pool de N hilos y espera a que acaben todas.
     * Los resultados se devuelven en el mismo orden que los elementos.
     */
    private <E, R> List<R> enParalelo(List<E> elementos, Tarea<E, R> tarea) throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(o.trabajadores);
        try {
            List<Future<R>> futuros = new ArrayList<>();
            for (E e : elementos) {
                futuros.add(pool.submit(() -> tarea.hacer(e)));
            }
            List<R> resultados = new ArrayList<>();
            for (Future<R> f : futuros) {
                try {
                    resultados.add(f.get());          // espera a que termine esa tarea
                } catch (ExecutionException ex) {
                    System.err.println("[ERROR] Tarea fallida: " + ex.getCause());
                    resultados.add(null);
                }
            }
            return resultados;
        } finally {
            pool.shutdown();
        }
    }

    private EjecutorExterno prepararFFmpeg() {
        if (o.sinMiniaturas || o.simular) {
            return null;
        }
        EjecutorExterno ej = new EjecutorExterno();
        if (ej.disponible("ffmpeg")) {
            // Si el usuario pulsa Ctrl+C, se matan los FFmpeg que sigan abiertos.
            Runtime.getRuntime().addShutdownHook(new Thread(ej::matarTodos));
            return ej;
        }
        if (!o.silencioso) {
            System.out.println("[AVISO] FFmpeg no está instalado o no está en el PATH: no se generarán miniaturas de vídeo.");
        }
        return null;
    }
}
