# AutoOrden: organizador concurrente de descargas

Herramienta de consola en Java que mantiene ordenada la carpeta de Descargas (o cualquier otra):

- **vigilar**: escucha la carpeta con `WatchService` y ordena cada archivo **en cuanto termina de descargarse**.
- **organizar**: ordena de una vez una carpeta ya desordenada.
- Detecta **duplicados** por contenido (hash SHA-256), aunque tengan distinto nombre.
- Genera **miniaturas de vídeo** lanzando **FFmpeg** como proceso externo (`ProcessBuilder`).
- **Nunca sobrescribe ni borra** archivos del usuario y todo se puede **deshacer**.
- Incluye un **benchmark** que compara la versión secuencial con la paralela.

## Descargar y usar (sin programar)

No hace falta instalar Java: va incluido en la descarga.

| Sistema | Descarga | Cómo se usa |
|---|---|---|
| Windows | [AutoOrden-windows.zip](https://github.com/nubus33/AutoOrden/releases/latest/download/AutoOrden-windows.zip) | Descomprímelo y haz doble clic en `1 - Vigilar Descargas.bat`, `2 - Ordenar Descargas ahora.bat` o `3 - Deshacer.bat` |
| Linux | [AutoOrden-linux.tar.gz](https://github.com/nubus33/AutoOrden/releases/latest/download/AutoOrden-linux.tar.gz) | Descomprímelo, abre una terminal en la carpeta y ejecuta `./instalar.sh`. Aparece en el menú de aplicaciones |

Todas las versiones están en [Releases](https://github.com/nubus33/AutoOrden/releases). Cada descarga incluye un `LEEME.txt` con las instrucciones.

> En Windows, la primera vez puede salir "Windows protegió su PC" porque el programa no está firmado: pulsa *Más información → Ejecutar de todas formas*.

El resto de este documento es para quien quiera compilarlo o estudiar el código.

## Requisitos

| Requisito | Versión | Obligatorio |
|---|---|---|
| JDK | 21 o superior | Sí |
| Maven | 3.8+ (IntelliJ ya lo trae) | Solo para compilar |
| FFmpeg | cualquiera reciente, en el PATH | No (sin él no hay miniaturas) |

Probado en Windows y Linux. Sin dependencias externas: solo la biblioteca estándar de Java.

## Compilar

```bash
mvn package
```
Genera `target/autoorden.jar`.

En IntelliJ: panel *Maven* → *Lifecycle* → *package*. Para ejecutar con argumentos: *Run → Edit Configurations → Program arguments*.

Sin Maven:
```bash
javac -d out src/main/java/org/example/*.java
cp src/main/resources/reglas.properties out/      # en Windows: copy src\main\resources\reglas.properties out\
java -cp out org.example.Main ayuda
```

## Versión para usuarios sin Java (Windows y Linux)

Se puede empaquetar el programa con Java incluido usando `jpackage`, para que lo use alguien que no programa. Hay que generarlo en el mismo sistema operativo en el que se va a usar.

| Sistema | Cómo generarlo | Resultado | Qué hace el usuario |
|---|---|---|---|
| Windows | `mvn package` y doble clic en `distribuir\crear_exe.bat` | Carpeta `dist\AutoOrden` con `AutoOrden.exe` | Doble clic en los `.bat` (ver `LEEME.txt`) |
| Linux | `mvn package` y `bash distribuir/crear_linux.sh` | `dist/AutoOrden-linux.tar.gz` | Lo descomprime y ejecuta `./instalar.sh` |

En Linux, `instalar.sh` no necesita `sudo`: instala el programa en `~/.local/share/autoorden`, crea el comando `autoorden` y añade tres accesos al menú de aplicaciones (vigilar, ordenar ahora y deshacer). Detecta la carpeta de Descargas real del usuario (`~/Descargas` en un sistema en español). Para quitarlo: `~/.local/share/autoorden/desinstalar.sh`.

## Uso

```
java -jar target/autoorden.jar <comando> [carpeta] [opciones]
```

| Comando | Descripción |
|---|---|
| `vigilar [carpeta]` | Vigila la carpeta (por defecto `~/Downloads`). Órdenes durante la vigilancia: `estado`, `salir` (o Ctrl+C) |
| `organizar <carpeta>` | Ordena todos los archivos actuales (pide confirmación) |
| `deshacer <carpeta>` | Devuelve los archivos a su ubicación original |
| `generar <carpeta>` | Crea datos de prueba reproducibles (semilla fija) |
| `benchmark <carpeta>` | Mide 1, 2, 4, 8… trabajadores y guarda un CSV en `resultados/` |
| `ayuda` | Muestra la ayuda |

| Opción | Descripción |
|---|---|
| `-t N`, `--trabajadores N` | Hilos trabajadores (1 = secuencial). Por defecto, nº de procesadores |
| `--simular` | Muestra qué haría sin mover nada |
| `--si` | No pide confirmación |
| `--sin-miniaturas` | No usa FFmpeg |
| `--reglas FICHERO` | Reglas de clasificación propias (`.properties`) |
| `--archivos N`, `--mb N` | Opciones de `generar` |
| `--repeticiones N`, `--max-trabajadores N` | Opciones de `benchmark` |

### Demostración rápida

```bash
java -jar target/autoorden.jar generar pruebas
java -jar target/autoorden.jar organizar pruebas --simular
java -jar target/autoorden.jar organizar pruebas
java -jar target/autoorden.jar deshacer pruebas
java -jar target/autoorden.jar benchmark pruebas
java -jar target/autoorden.jar vigilar demo_descargas
```

## Reglas de clasificación

Están en `src/main/resources/reglas.properties` con el formato `Carpeta=ext1,ext2,...`. Lo que no encaja va a `Otros`, y los duplicados a `Duplicados`.

## Diseño

```
Main ─► Opciones (valida argumentos)
  ├─ Organizador ─ FASE 1: hash en paralelo (ExecutorService, N hilos; con N=1 es un bucle secuencial)
  │               FASE 2: mover en orden por nombre (secuencial y determinista)
  │               FASE 3: miniaturas con FFmpeg (N procesos a la vez)
  ├─ Vigilante  ─ productor (WatchService) ─► BlockingQueue ─► N trabajadores (consumidores)
  ├─ Deshacer, GeneradorPruebas, Benchmark
  └─ ProcesadorArchivo (esperar descarga, analizar, ubicar, miniatura)
       ├─ IndiceDuplicados  (ConcurrentHashMap hash→archivo, putIfAbsent atómico)
       ├─ Estadisticas      (AtomicInteger / LongAdder)
       ├─ RegistroMovimientos (escritura synchronized, permite deshacer)
       └─ EjecutorExterno   (ProcessBuilder con lista de argumentos, timeout y control de salida)
```

Datos internos en `<carpeta>/.autoorden/movimientos.tsv`.

## Casos de prueba

Preparación: `java -jar target/autoorden.jar generar pruebas`. Siempre se crean los mismos archivos, porque la semilla es fija (42).

| # | Caso | Pasos | Resultado esperado |
|---|---|---|---|
| 1 | Simulación | `organizar pruebas --simular` | Lista dónde iría cada archivo y no mueve nada |
| 2 | Cancelar | `organizar pruebas` y responder `n` | "Cancelado. No se ha movido nada." |
| 3 | Organizar | `organizar pruebas` y responder `s` | Archivos en subcarpetas y resumen; 0 errores |
| 4 | Duplicados | (incluido en 3) | `archivo_00X0 (copia).*` van a `Duplicados/` indicando el original |
| 5 | Descarga a medias | (incluido en 3) | `descarga_a_medias.zip.crdownload` se ignora |
| 6 | Oculto | (incluido en 3) | `.oculto` se ignora |
| 7 | Nombre con espacios y tildes | (incluido en 3) | `mi foto de vacaciones ñ á.jpg` va a `Imagenes/` |
| 8 | Extensión en mayúsculas | (incluido en 3) | `APUNTES EN MAYUSCULAS.PDF` va a `PDF/` |
| 9 | Sin extensión / vacío | (incluido en 3) | `archivo_sin_extension` va a `Otros/`; `vacio.txt` va a `Documentos/` |
| 10 | Vídeo corrupto + FFmpeg | (incluido en 3, con FFmpeg) | Aviso "Sin miniatura… código X"; el programa continúa |
| 11 | Choque de nombres | Copiar otro `archivo_0001.pdf` distinto y organizar | Se guarda como `archivo_0001 (1).pdf`, sin sobrescribir |
| 12 | Duplicado de algo ya organizado | Copiar un archivo ya ordenado a la carpeta y organizar | Va a `Duplicados/` |
| 13 | Deshacer | `deshacer pruebas` | Todo vuelve a su sitio y se borran las carpetas vacías |
| 14 | Vigilar | `vigilar demo`, copiar archivos dentro y escribir `estado` y `salir` | Cada archivo se ordena al llegar; resumen al salir |
| 15 | Ctrl+C | Pulsar Ctrl+C durante `vigilar` | Apagado ordenado y resumen |
| 16 | Argumentos incorrectos | `organizar`, `-t abc`, `-t 0`, `--rapido`, `borrar x` | Mensaje claro y código de salida 2 |
| 17 | Carpeta no válida | `organizar no_existe`, `organizar ~`, `organizar archivo.txt` | Mensaje de error; no se toca nada |
| 18 | Reglas peligrosas | `--reglas` con `Mal/Ruta=txt` | Se rechaza: "Nombre de carpeta no válido" |
| 19 | Rendimiento | `benchmark pruebas` | Tabla de tiempos y CSV en `resultados/` |

## Resultados de rendimiento

205 archivos (632 MB), Windows 11, 16 procesadores lógicos, Java 27, 3 repeticiones (CSV en `resultados/`):

| Trabajadores | Media (ms) | Aceleración | Eficiencia |
|---|---|---|---|
| 1 (secuencial) | 537 | 1,00x | 100 % |
| 2 | 250 | 2,15x | 108 % |
| 4 | 138 | 3,89x | 97 % |
| 8 | 76 | 7,07x | 88 % |
| 16 | 51 | 10,47x | 65 % |

Conclusión: el cálculo de hashes escala casi linealmente hasta 8 trabajadores. A partir de ahí la eficiencia baja, porque el límite lo ponen los núcleos físicos y la lectura del disco.

## Limitaciones conocidas

- `WatchService` solo vigila el primer nivel de la carpeta (no subcarpetas).
- Para archivos muy grandes (varios GB) el hash tarda varios segundos.
- La detección de "descarga terminada" se basa en extensiones temporales y en que el tamaño sea estable.
- `deshacer` no elimina las miniaturas generadas.

## Licencia

[MIT](LICENSE) © 2026 Roberto Becerra Naranjo. Puedes usarlo, modificarlo y compartirlo libremente manteniendo el aviso de autoría.
