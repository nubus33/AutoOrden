package org.example;

import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * Comando "vigilar": ordena cada archivo nuevo en cuanto llega a la carpeta.
 *
 * Diseño PRODUCTOR-CONSUMIDOR:
 *
 *   [Hilo vigilante] --(rutas)--> [ BlockingQueue ] --(rutas)--> [Trabajador 1..N]
 *
 *  - El PRODUCTOR (hilo principal) usa WatchService: el sistema operativo le avisa
 *    cuando aparece un archivo, sin tener que mirar la carpeta cada segundo. Solo
 *    mete la ruta en la cola, así que nunca se bloquea.
 *  - Los CONSUMIDORES (N hilos de un pool) sacan rutas de la cola. Cada uno espera
 *    a que el archivo termine de descargarse, calcula su hash, lo mueve y genera
 *    la miniatura si es un vídeo. Si un archivo grande tarda, los demás siguen
 *    atendiendo otros archivos: por eso hay varios trabajadores.
 *  - La BlockingQueue ya está sincronizada: take() duerme al trabajador hasta que
 *    hay algo que hacer (no gasta CPU esperando).
 *  - Para apagar se usa la técnica de la "píldora venenosa": se mete en la cola
 *    una marca especial FIN por cada trabajador; al sacarla, el trabajador termina.
 *
 * Hay además un hilo de CONSOLA que lee órdenes del usuario ("estado", "salir").
 */
final class Vigilante {


    // Ojo: el nombre no puede llevar < > : " | ? * porque Windows los prohíbe en las rutas.
    private static final Path FIN = Path.of("__FIN_AUTOORDEN__");

    private final Opciones o;
    private final Path base;
    private final BlockingQueue<Path> cola = new LinkedBlockingQueue<>();
    // Evita meter el mismo archivo dos veces en la cola (el SO suele avisar de CREATE y luego MODIFY).
    private final Set<Path> pendientes = ConcurrentHashMap.newKeySet();
    private final Estadisticas stats = new Estadisticas();
    private final AtomicBoolean deteniendo = new AtomicBoolean(false);
    private final AtomicInteger ocupados = new AtomicInteger();
    private final CountDownLatch terminado = new CountDownLatch(1);

    private WatchService watcher;
    private ProcesadorArchivo procesador;
    private EjecutorExterno ejecutor;

    Vigilante(Opciones opciones) {
        this.o = opciones;
        this.base = opciones.carpeta;
    }

    int ejecutar() throws IOException, InterruptedException {
        Comprobaciones.carpetaDeTrabajo(base, !o.simular);
        Reglas reglas = Reglas.cargar(o.reglas);

        IndiceDuplicados indice = new IndiceDuplicados();
        indice.indexarExistentes(base, reglas, o.trabajadores);

        if (!o.sinMiniaturas && !o.simular) {
            EjecutorExterno ej = new EjecutorExterno();
            if (ej.disponible("ffmpeg")) {
                ejecutor = ej;
            } else {
                System.out.println("[AVISO] FFmpeg no está instalado o no está en el PATH: no se generarán miniaturas.");
            }
        }

        long inicio = System.nanoTime();
        try (RegistroMovimientos registro = o.simular ? null : new RegistroMovimientos(base);
             WatchService ws = FileSystems.getDefault().newWatchService()) {

            watcher = ws;
            procesador = new ProcesadorArchivo(base, reglas, indice, stats, registro, ejecutor, o.simular, false);
            base.register(ws, StandardWatchEventKinds.ENTRY_CREATE, StandardWatchEventKinds.ENTRY_MODIFY);

            // 1) Arrancar los trabajadores (consumidores)
            ExecutorService trabajadores = Executors.newFixedThreadPool(o.trabajadores);
            for (int i = 0; i < o.trabajadores; i++) {
                trabajadores.submit(this::bucleTrabajador);
            }

            // 2) Ctrl+C: apagado ordenado (se espera a que el hilo principal termine de cerrar)
            Thread gancho = new Thread(() -> {
                detener("Ctrl+C");
                try {
                    terminado.await(15, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    // la JVM se está cerrando
                }
            });
            Runtime.getRuntime().addShutdownHook(gancho);

            // 3) Hilo de consola (daemon: no impide que el programa termine)
            Thread consola = new Thread(this::bucleConsola, "consola");
            consola.setDaemon(true);
            consola.start();

            System.out.println("Vigilando " + base + " con " + o.trabajadores + " trabajadores"
                    + (o.simular ? " [SIMULACIÓN]" : "") + ".");
            System.out.println("Escribe 'estado' para ver el progreso o 'salir' para terminar (también vale Ctrl+C).");

            // 4) El hilo principal es el PRODUCTOR
            bucleVigilancia();

            // 5) Apagado ordenado: una píldora por trabajador y esperar a que terminen lo que estaban haciendo
            System.out.println("Deteniendo... esperando a que los trabajadores terminen (" + cola.size() + " en cola).");
            for (int i = 0; i < o.trabajadores; i++) {
                cola.put(FIN);
            }
            trabajadores.shutdown();
            if (!trabajadores.awaitTermination(30, TimeUnit.SECONDS)) {
                System.err.println("[AVISO] Algún trabajador no terminó a tiempo; se fuerza el cierre.");
                trabajadores.shutdownNow();
            }
            if (ejecutor != null) {
                ejecutor.matarTodos();
            }
            stats.imprimirResumen(Duration.ofNanos(System.nanoTime() - inicio), o.simular);
            try {
                Runtime.getRuntime().removeShutdownHook(gancho);
            } catch (IllegalStateException yaCerrando) {
                // estamos dentro de un Ctrl+C: no se puede quitar el gancho, no pasa nada
            }
        } finally {
            terminado.countDown();
        }
        return 0;
    }

    /** PRODUCTOR: espera avisos del sistema operativo y mete los archivos nuevos en la cola. */
    private void bucleVigilancia() throws InterruptedException {
        while (true) {
            WatchKey clave;
            try {
                clave = watcher.take();                   // duerme hasta que haya un evento
            } catch (ClosedWatchServiceException e) {
                return;                                   // alguien llamó a detener()
            }
            for (WatchEvent<?> evento : clave.pollEvents()) {
                if (evento.kind() == StandardWatchEventKinds.OVERFLOW) {
                    // Han llegado tantos eventos que el SO ha perdido alguno: se revisa la carpeta entera.
                    reescanear();
                    continue;
                }
                encolar(base.resolve((Path) evento.context()));
            }
            if (!clave.reset()) {
                if (!deteniendo.get()) {
                    System.err.println("[ERROR] La carpeta vigilada ya no está disponible. Se detiene la vigilancia.");
                }
                return;
            }
        }
    }

    private void encolar(Path archivo) {
        if (Files.isDirectory(archivo) || ProcesadorArchivo.esIgnorable(archivo)) {
            return;                       // carpetas propias y descargas a medias (.crdownload, .part...)
        }
        if (pendientes.add(archivo)) {    // add() devuelve false si ya estaba en la cola
            cola.offer(archivo);
        }
    }

    private void reescanear() {
        try (Stream<Path> s = Files.list(base)) {
            s.filter(Files::isRegularFile).forEach(this::encolar);
        } catch (IOException e) {
            System.err.println("[AVISO] No se pudo revisar la carpeta: " + e.getMessage());
        }
    }

    /** CONSUMIDOR: cada trabajador repite esto hasta recibir la píldora FIN. */
    private void bucleTrabajador() {
        while (true) {
            Path archivo;
            try {
                archivo = cola.take();                    // duerme hasta que haya trabajo
            } catch (InterruptedException e) {
                return;
            }
            if (archivo == FIN) {
                return;
            }
            ocupados.incrementAndGet();
            try {
                if (!procesador.esperarAQueTermine(archivo)) {
                    continue;                             // desapareció o no terminó de descargarse
                }
                ProcesadorArchivo.Analisis a = procesador.analizar(archivo);
                if (a == null) {
                    continue;
                }
                ProcesadorArchivo.Ubicacion u = procesador.ubicar(a);
                if (u != null && !u.duplicado() && ProcesadorArchivo.esVideo(u.destino())) {
                    procesador.generarMiniatura(u.destino());
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                // Un fallo inesperado con un archivo no debe matar al trabajador.
                stats.errores.incrementAndGet();
                System.err.println("[ERROR] Fallo inesperado con " + archivo.getFileName() + ": " + e);
            } finally {
                pendientes.remove(archivo);
                ocupados.decrementAndGet();
            }
        }
    }

    /** Hilo de consola: órdenes del usuario mientras se vigila. */
    private void bucleConsola() {
        String linea;
        while ((linea = Comprobaciones.leerLinea()) != null) {
            switch (linea.trim().toLowerCase()) {
                case "salir", "exit", "q" -> {
                    detener("orden del usuario");
                    return;
                }
                case "estado" -> System.out.printf(
                        "[ESTADO] procesados=%d duplicados=%d errores=%d | en cola=%d | trabajando=%d/%d%n",
                        stats.procesados.get(), stats.duplicados.get(), stats.errores.get(),
                        cola.size(), ocupados.get(), o.trabajadores);
                case "" -> {
                }
                default -> System.out.println("Órdenes disponibles: estado, salir");
            }
        }
        // Entrada cerrada (p. ej. sin consola): se sigue vigilando hasta Ctrl+C.
    }

    /** Pide parar. Cerrar el WatchService despierta al productor (watcher.take() lanza excepción). */
    private void detener(String motivo) {
        if (deteniendo.compareAndSet(false, true)) {   // solo la primera llamada hace algo
            System.out.println("Parando (" + motivo + ")...");
            try {
                watcher.close();
            } catch (IOException e) {
                // ya estaba cerrado
            }
        }
    }
}
