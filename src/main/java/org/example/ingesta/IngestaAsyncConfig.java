/*
 * CONTEXTO
 * Configuracion de los temas de PROGRAMACION AVANZADA aplicados a la ingesta del agente:
 *  - Procesamiento ASINCRONO (@EnableAsync): la ingesta se atiende fuera del hilo HTTP.
 *  - REINTENTOS declarativos (@EnableRetry): reintenta ante errores transitorios de BD.
 *  - EXECUTOR ACOTADO + patron BULKHEAD: un pool con limite de hilos y de cola aisla la
 *    ingesta del resto de la aplicacion y protege PostgreSQL de sobrecarga. Al saturarse,
 *    rechaza (AbortPolicy) para que el controlador responda 503 en vez de desbordar memoria.
 */
package org.example.ingesta;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.retry.annotation.EnableRetry;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

@Configuration
@EnableAsync // habilita @Async en los beans (procesamiento en segundo plano)
// order = LOWEST_PRECEDENCE - 1 hace que el aspecto de @Retryable envuelva al de @Transactional:
// cada reintento abre una transaccion nueva en vez de reusar una ya marcada para rollback.
@EnableRetry(order = Ordered.LOWEST_PRECEDENCE - 1)
public class IngestaAsyncConfig {

    private final int nucleo;   // hilos fijos del pool
    private final int maximo;   // hilos maximos del pool
    private final int cola;     // capacidad de la cola de espera (tareas encoladas)

    /** Los limites del pool son configurables; por defecto 4 hilos y cola de 500 (como la bitacora). */
    public IngestaAsyncConfig(@Value("${app.ingesta.pool-core:4}") int nucleo,
                              @Value("${app.ingesta.pool-max:4}") int maximo,
                              @Value("${app.ingesta.cola:500}") int cola) {
        this.nucleo = nucleo;
        this.maximo = maximo;
        this.cola = cola;
    }

    /**
     * Pool acotado que ejecuta la ingesta asincrona (patron bulkhead).
     * AbortPolicy: cuando los 4 hilos estan ocupados y la cola de 500 esta llena, lanza
     * RejectedExecutionException -> el controlador lo traduce a HTTP 503.
     */
    @Bean("ingestaExecutor")
    public ThreadPoolTaskExecutor ingestaExecutor() {
        ThreadPoolTaskExecutor ex = new ThreadPoolTaskExecutor();
        ex.setCorePoolSize(nucleo);                                   // 4 hilos fijos
        ex.setMaxPoolSize(maximo);                                    // 4 hilos maximo (pool acotado)
        ex.setQueueCapacity(cola);                                    // cola de 500 tareas en espera
        ex.setThreadNamePrefix("ingesta-");                           // nombra los hilos para los logs
        ex.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy()); // al saturar: rechaza (=> 503)
        ex.initialize();                                              // construye el pool
        return ex;
    }
}
