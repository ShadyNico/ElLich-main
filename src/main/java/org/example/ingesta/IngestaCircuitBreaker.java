/*
 * CONTEXTO
 * Patron CIRCUIT BREAKER (cortacircuitos) para la ingesta.
 * Si la base de datos falla de forma repetida, abrir el circuito evita seguir aceptando
 * trabajo que tambien fallaria: el controlador responde 503 de inmediato (fail-fast) en
 * lugar de encolar tareas condenadas al fallo. Tras un tiempo de enfriamiento, pasa a
 * "medio abierto" y deja pasar una peticion de prueba; si tiene exito, se cierra de nuevo.
 *
 * Implementacion propia y minima (sin librerias externas) para demostrar el concepto.
 * Estados: CERRADO (todo pasa) -> ABIERTO (todo se rechaza) -> MEDIO_ABIERTO (prueba).
 */
package org.example.ingesta;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;

@Component
public class IngestaCircuitBreaker {

    private final int umbralFallos;   // nº de fallos consecutivos que abren el circuito
    private final long cooldownMs;    // tiempo (ms) que el circuito permanece abierto

    private final AtomicInteger fallosConsecutivos = new AtomicInteger(0); // contador seguro entre hilos
    private volatile long abiertoHasta = 0L;                               // instante hasta el que esta abierto

    public IngestaCircuitBreaker(@Value("${app.ingesta.cb-umbral-fallos:5}") int umbralFallos,
                                 @Value("${app.ingesta.cb-cooldown-ms:10000}") long cooldownMs) {
        this.umbralFallos = umbralFallos;
        this.cooldownMs = cooldownMs;
    }

    /** ¿Se permite procesar? false mientras el circuito este ABIERTO (dentro del enfriamiento). */
    public boolean permitirPaso() {
        return System.currentTimeMillis() >= abiertoHasta; // true = CERRADO o MEDIO_ABIERTO
    }

    /** Exito: reinicia el contador y cierra el circuito. */
    public void registrarExito() {
        fallosConsecutivos.set(0);
        abiertoHasta = 0L;
    }

    /** Fallo: al alcanzar el umbral de fallos consecutivos, abre el circuito un tiempo. */
    public void registrarFallo() {
        if (fallosConsecutivos.incrementAndGet() >= umbralFallos) {
            abiertoHasta = System.currentTimeMillis() + cooldownMs; // abre (fail-fast durante el enfriamiento)
        }
    }

    /** Estado legible para los logs/monitoreo. */
    public String estado() {
        return System.currentTimeMillis() < abiertoHasta ? "ABIERTO" : "CERRADO";
    }
}
