/*
 * CONTEXTO
 * Capa ASINCRONA de la ingesta del agente. El metodo procesar() se ejecuta en el pool
 * acotado "ingestaExecutor" (no en el hilo HTTP), devolviendo un CompletableFuture.
 * Asi el controlador puede responder 202 (aceptado) de inmediato y el guardado en
 * PostgreSQL ocurre en segundo plano, con reintentos y proteccion de circuit breaker.
 */
package org.example.ingesta;

import org.example.service.InventarioImportService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.concurrent.CompletableFuture;

@Service
public class IngestaAsyncService {

    private static final Logger log = LoggerFactory.getLogger(IngestaAsyncService.class);

    private final InventarioImportService importService; // guardado JPA (con @Retryable + @Transactional)
    private final IngestaCircuitBreaker circuito;         // cortacircuitos ante fallos repetidos de BD

    public IngestaAsyncService(InventarioImportService importService, IngestaCircuitBreaker circuito) {
        this.importService = importService;
        this.circuito = circuito;
    }

    /**
     * Procesa un inventario recibido del agente EN SEGUNDO PLANO.
     * @Async("ingestaExecutor"): se ejecuta en el pool acotado. Si el pool esta saturado,
     * el propio acto de encolar lanza TaskRejectedException en el hilo que llama (el
     * controlador), que lo traduce a 503; por eso aqui no hace falta gestionarlo.
     * @return un CompletableFuture que completa cuando el guardado termina (exito o fallo controlado).
     */
    @Async("ingestaExecutor")
    public CompletableFuture<Void> procesar(String hostname, String ip, String cpu,
                                            String ram, String descripcion) {
        try {
            importService.registrarDesdeAgente(hostname, ip, cpu, ram, descripcion); // reintentos + transaccion
            circuito.registrarExito();                                                // BD responde: circuito cerrado
        } catch (Exception e) {
            // Ya se respondio 202 al agente; aqui solo registramos el fallo y alimentamos el circuit breaker.
            circuito.registrarFallo();
            log.error("Ingesta fallida para '{}' (circuito={}): {}", hostname, circuito.estado(), e.toString());
        }
        return CompletableFuture.completedFuture(null);
    }
}
