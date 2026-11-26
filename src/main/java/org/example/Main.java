package org.example;

import java.io.IOException;

/**
 * Punto de entrada de AutoOrden.
 *
 * Lee el comando de la línea de órdenes, valida las opciones y delega en la
 * clase que corresponde a cada comando.
 *
 * Códigos de salida: 0 = correcto, 1 = error durante la ejecución,
 * 2 = uso incorrecto (argumentos no válidos).
 */
public class Main {

    public static void main(String[] args) {
        if (args.length == 0 || Opciones.esAyuda(args[0])) {
            Ayuda.imprimir();
            return;
        }

        int codigo;
         try {
            Opciones opciones = Opciones.parsear(args);
            codigo = switch (opciones.comando) {
                case "vigilar" -> new Vigilante(opciones).ejecutar();
                case "organizar" -> new Organizador(opciones).ejecutar();
                case "deshacer" -> new Deshacer(opciones).ejecutar();
                case "generar" -> new GeneradorPruebas(opciones).ejecutar();
                case "benchmark" -> new Benchmark(opciones).ejecutar();
                default -> throw new IllegalArgumentException("Comando desconocido: " + opciones.comando);
            };
        } catch (IllegalArgumentException e) {
            System.err.println("Error: " + e.getMessage());
            System.err.println("Escribe 'ayuda' para ver la sintaxis.");
            codigo = 2;
        } catch (IOException e) {
            System.err.println("Error de entrada/salida: " + e.getMessage());
            codigo = 1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.err.println("Ejecución interrumpida.");
            codigo = 1;
        }
        System.exit(codigo);
    }
}
