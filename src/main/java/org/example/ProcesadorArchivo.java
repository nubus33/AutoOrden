package org.example;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Trabajo que se hace con CADA archivo. Lo usan tanto el modo "vigilar" como "organizar".
 *
 * El trabajo se divide en dos pasos:
 *  1. analizar(): calcula tamaño y hash SHA-256. Es lo COSTOSO (lee el archivo
 *     entero) y es independiente para cada archivo, así que se puede paralelizar.
 *  2. ubicar(): decide la carpeta (por extensión o por ser duplicado) y mueve el
 *     archivo. Es rapidísimo (en el mismo disco solo se cambia la entrada del
 *     directorio), así que paralelizarlo no aporta nada.
 *
 * Esta clase es segura con varios hilos: no guarda estado propio que cambie;
 * todo lo compartido (índice, estadísticas, registro) es concurrente o synchronized.
 */
final class ProcesadorArchivo {

    /** Resultado del análisis de un archivo. */
    record Analisis(Path archivo, long tamano, String hash) {
    }

    /** Dónde ha acabado un archivo. */
    record Ubicacion(Path destino, String carpeta, boolean duplicado) {
    }

    // Archivos que crean los navegadores MIENTRAS descargan. Si los moviéramos, romperíamos la descarga.
    private static final Set<String> EXT_TEMPORALES =
            Set.of("crdownload", "part", "partial", "download", "tmp", "temp", "opdownload", "!ut");
    private static final Set<String> NOMBRES_SISTEMA = Set.of("desktop.ini", "thumbs.db", ".ds_store");
    private static final Set<String> EXT_VIDEO = Set.of("mp4", "mkv", "avi", "mov", "webm", "wmv", "flv");

    private final Path base;
    private final Reglas reglas;
    private final IndiceDuplicados indice;
    private final Estadisticas stats;
    private final RegistroMovimientos registro;   // null en modo simulación
    private final EjecutorExterno ejecutor;       // null si no hay miniaturas
    private final boolean simular;
    private final boolean silencioso;

    ProcesadorArchivo(Path base, Reglas reglas, IndiceDuplicados indice, Estadisticas stats,
                      RegistroMovimientos registro, EjecutorExterno ejecutor,
                      boolean simular, boolean silencioso) {
        this.base = base;
        this.reglas = reglas;
        this.indice = indice;
        this.stats = stats;
        this.registro = registro;
        this.ejecutor = ejecutor;
        this.simular = simular;
        this.silencioso = silencioso;
    }

    /** Archivos que nunca se tocan: temporales de descarga, ocultos y archivos del sistema. */
    static boolean esIgnorable(Path archivo) {
        String nombre = archivo.getFileName().toString();
        String minus = nombre.toLowerCase(Locale.ROOT);
        if (nombre.startsWith(".") || nombre.startsWith("~$") || NOMBRES_SISTEMA.contains(minus)) {
            return true;
        }
        if (EXT_TEMPORALES.contains(Reglas.extension(nombre))) {
            return true;
        }
        try {
            return Files.isHidden(archivo);
        } catch (IOException e) {
            return false;
        }
    }

    static boolean esVideo(Path archivo) {
        return EXT_VIDEO.contains(Reglas.extension(archivo.getFileName().toString()));
    }

    /**
     * Espera a que un archivo termine de escribirse: su tamaño no debe cambiar en
     * dos comprobaciones seguidas y debe poder abrirse para leer.
     * Solo se usa en modo "vigilar", que es cuando un archivo puede estar a medias.
     *
     * @return false si el archivo desaparece o no termina en ~2 minutos.
     */
    boolean esperarAQueTermine(Path archivo) throws InterruptedException {
        long anterior = -1;
        int estables = 0;
        for (int intento = 0; intento < 240; intento++) {        // 240 * 0,5 s = 2 minutos
            long tamano;
            try {
                tamano = Files.size(archivo);
            } catch (IOException e) {
                return false;                                    // ha desaparecido (p. ej. lo renombró el navegador)
            }
            if (tamano == anterior && puedeAbrirse(archivo)) {
                if (++estables >= 2) {
                    return true;
                }
            } else {
                estables = 0;
            }
            anterior = tamano;
            Thread.sleep(500);
        }
        stats.ignorados.incrementAndGet();
        System.err.println("[AVISO] " + archivo.getFileName() + " sigue cambiando tras 2 minutos; no se mueve.");
        return false;
    }

    private static boolean puedeAbrirse(Path archivo) {
        try (FileChannel ignored = FileChannel.open(archivo, StandardOpenOption.READ)) {
            return true;
        } catch (IOException e) {
            return false;                                        // en Windows: otro programa lo tiene bloqueado
        }
    }

    /** Paso 1 (costoso, paralelizable): tamaño y hash. Devuelve null si falla. */
    Analisis analizar(Path archivo) {
        try {
            long tamano = Files.size(archivo);
            String hash = IndiceDuplicados.sha256(archivo);
            return new Analisis(archivo, tamano, hash);
        } catch (NoSuchFileException e) {
            stats.ignorados.incrementAndGet();
            mostrar("[AVISO] " + archivo.getFileName() + " ha desaparecido antes de analizarse.");
        } catch (IOException e) {
            stats.errores.incrementAndGet();
            System.err.println("[ERROR] No se pudo leer " + archivo.getFileName() + ": " + e.getMessage());
        }
        return null;
    }

    /** Paso 2 (rápido): decide la carpeta y mueve el archivo. Devuelve null si falla. */
    Ubicacion ubicar(Analisis a) {
        Path archivo = a.archivo();
        String carpeta = reglas.carpetaPara(archivo);

        Path original = indice.registrar(a.hash(), archivo);
        boolean duplicado = original != null && !original.equals(archivo);
        if (duplicado) {
            carpeta = Reglas.DUPLICADOS;
        }
        String detalle = duplicado ? "   (duplicado de " + base.relativize(original) + ")" : "";
        Path dir = base.resolve(carpeta);

        if (simular) {
            contar(carpeta, a.tamano(), duplicado);
            mostrar("[SIMULACIÓN] " + archivo.getFileName() + " -> " + carpeta + "/" + detalle);
            return new Ubicacion(dir.resolve(archivo.getFileName()), carpeta, duplicado);
        }

        try {
            Files.createDirectories(dir);
            Path destino = moverSinSobrescribir(archivo, dir);
            if (!duplicado) {
                indice.actualizarRuta(a.hash(), archivo, destino);
            }
            registro.anotar(archivo, destino);
            contar(carpeta, a.tamano(), duplicado);
            mostrar("[OK] " + archivo.getFileName() + " -> " + carpeta + "/" + destino.getFileName() + detalle);
            return new Ubicacion(destino, carpeta, duplicado);
        } catch (NoSuchFileException e) {
            stats.ignorados.incrementAndGet();
            mostrar("[AVISO] " + archivo.getFileName() + " ha desaparecido antes de moverse.");
        } catch (IOException e) {
            stats.errores.incrementAndGet();
            System.err.println("[ERROR] No se pudo mover " + archivo.getFileName() + ": " + e);
        }
        return null;
    }

    private void contar(String carpeta, long tamano, boolean duplicado) {
        stats.anotar(carpeta, tamano);
        if (duplicado) {
            stats.duplicados.incrementAndGet();
            stats.bytesDuplicados.addAndGet(tamano);
        }
    }

    /**
     * Mueve el archivo SIN sobrescribir nunca nada. Si "foto.jpg" ya existe,
     * prueba "foto (1).jpg", "foto (2).jpg"...
     *
     * Es seguro aunque dos hilos muevan a la vez archivos con el mismo nombre:
     * Files.move sin REPLACE_EXISTING lanza FileAlreadyExistsException si el
     * destino ya existe, y entonces simplemente se prueba el siguiente número.
     */
    static Path moverSinSobrescribir(Path origen, Path dirDestino) throws IOException {
        String nombre = origen.getFileName().toString();
        int punto = nombre.lastIndexOf('.');
        String raiz = punto > 0 ? nombre.substring(0, punto) : nombre;
        String ext = punto > 0 ? nombre.substring(punto) : "";

        for (int n = 0; n < 10_000; n++) {
            String candidato = (n == 0) ? nombre : raiz + " (" + n + ")" + ext;
            Path destino = dirDestino.resolve(candidato);
            try {
                return Files.move(origen, destino);
            } catch (FileAlreadyExistsException e) {
                // ocupado: se prueba el siguiente nombre
            }
        }
        throw new IOException("Demasiados archivos con el nombre " + nombre);
    }

    /**
     * Genera una miniatura JPG de un vídeo lanzando FFmpeg como PROCESO EXTERNO.
     * Se usa FFmpeg porque Java no sabe decodificar vídeo por sí mismo.
     */
    void generarMiniatura(Path video) {
        if (ejecutor == null || simular) {
            return;
        }
        String nombre = video.getFileName().toString();
        int punto = nombre.lastIndexOf('.');
        String raiz = punto > 0 ? nombre.substring(0, punto) : nombre;
        try {
            Path dir = video.getParent().resolve("miniaturas");
            Files.createDirectories(dir);
            Path salida = dir.resolve(raiz + ".jpg");
            List<String> comando = List.of(
                    "ffmpeg", "-hide_banner", "-loglevel", "error",
                    "-n",                              // nunca sobrescribir
                    "-ss", "1", "-i", video.toString(), // fotograma del segundo 1
                    "-frames:v", "1", "-vf", "scale=320:-1",
                    salida.toString());
            EjecutorExterno.Resultado r = ejecutor.ejecutar(comando, Duration.ofSeconds(60));
            if (r.correcto() && Files.exists(salida)) {
                stats.miniaturas.incrementAndGet();
                mostrar("[MINIATURA] " + nombre + " -> miniaturas/" + salida.getFileName());
            } else {
                stats.miniaturasFallidas.incrementAndGet();
                String motivo = r.timeout() ? "tiempo agotado (60 s)"
                        : "FFmpeg terminó con código " + r.codigoSalida() + (r.salida().isEmpty() ? "" : ": " + r.salida());
                System.err.println("[AVISO] Sin miniatura para " + nombre + ": " + motivo);
            }
        } catch (IOException e) {
            stats.miniaturasFallidas.incrementAndGet();
            System.err.println("[AVISO] No se pudo lanzar FFmpeg para " + nombre + ": " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void mostrar(String mensaje) {
        if (!silencioso) {
            System.out.println(mensaje);
        }
    }
}
