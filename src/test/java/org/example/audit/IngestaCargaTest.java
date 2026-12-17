/*
 * CONTEXTO
 * Prueba de CARGA NO BLOQUEANTE de la ingesta del agente (programacion reactiva).
 * Dispara 505 peticiones concurrentes a /api/agentes/inventario con WebClient (cliente
 * reactivo) y comprueba que el endpoint asincrono responde sin fallos: cada respuesta es
 * 202 (aceptada y encolada) o 503 (rechazada por sobrecarga / circuito abierto), nunca 500.
 * Demuestra el executor acotado (bulkhead) y el patron 202/503 bajo concurrencia.
 * Usa H2 en modo PostgreSQL; no toca la base del usuario.
 */
package org.example.audit;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:ellichcarga;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
        "app.audit.admin-password=test-admin-password-123",
        "app.audit.agent-password=test-agent-password-123"
})
class IngestaCargaTest {

    private static final int SOLICITUDES = 505; // carga objetivo de la bitacora

    @LocalServerPort
    int puerto;

    @Test
    void cargaNoBloqueante505Solicitudes() {
        WebClient cliente = WebClient.builder()
                .baseUrl("http://localhost:" + puerto)
                .defaultHeaders(h -> h.setBasicAuth("agent", "test-agent-password-123")) // rol AGENT
                .build();

        // Lanza las 505 POST de forma reactiva (no bloqueante), con 64 en vuelo a la vez para
        // no agotar el backlog de conexiones del servidor de prueba. exchangeToMono devuelve
        // el codigo sin lanzar excepcion en 4xx/5xx.
        int concurrencia = 64;
        List<HttpStatusCode> estados = Flux.range(1, SOLICITUDES)
                .flatMap(i -> cliente.post().uri("/api/agentes/inventario")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .body(BodyInserters.fromFormData("hostname", "carga-" + i)
                                .with("cpu", "10.0").with("ram", "20.0").with("ip", "10.0.0." + (i % 255)))
                        .exchangeToMono(resp -> Mono.just(resp.statusCode())), concurrencia)
                .collectList()
                .block(Duration.ofSeconds(60));

        assertThat(estados).hasSize(SOLICITUDES); // llegaron las 505 respuestas (nada quedo colgado)

        Map<HttpStatusCode, Long> conteo = estados.stream()
                .collect(Collectors.groupingBy(s -> s, Collectors.counting()));

        // Solo se admiten 202 (aceptada) o 503 (sobrecarga/circuito); ningun 500 ni 401.
        assertThat(conteo.keySet())
                .allSatisfy(s -> assertThat(s)
                        .isIn(HttpStatus.ACCEPTED, HttpStatus.SERVICE_UNAVAILABLE));
        // Al menos una se acepto y proceso de forma asincrona.
        assertThat(conteo.getOrDefault(HttpStatus.ACCEPTED, 0L)).isGreaterThan(0L);
    }
}
