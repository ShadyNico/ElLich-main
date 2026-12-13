/*
 * CONTEXTO INICIAL
 * Prueba del resumen de auditoria del inventario (DashboardService) contra H2.
 * Inserta registros con CPU/RAM altos y normales y verifica contadores, promedios,
 * deteccion de alertas por umbral, conteo por dispositivo y parseo tolerante de texto.
 * No usa la base PostgreSQL del usuario.
 */
package org.example.audit;

import org.example.entity.InventarioEquipo;
import org.example.repository.InventarioEquipoRepository;
import org.example.service.DashboardService;
import org.example.service.DashboardService.Resumen;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
class DashboardServiceTest {

    @Autowired
    InventarioEquipoRepository repository;

    private InventarioEquipo fila(long sourceId, String host, String cpu, String ram, String ts) {
        InventarioEquipo e = new InventarioEquipo();
        e.setSourceId(sourceId);
        e.setHostname(host);
        e.setIp("192.168.1." + sourceId);
        e.setCpu(cpu);
        e.setRam(ram);
        e.setCapturedAt(ts);
        e.setImportedAt(LocalDateTime.now());
        return e;
    }

    @Test
    void resumeContadoresPromediosYAlertas() {
        repository.save(fila(1, "host-a", "50", "40", "2026-11-10 00:10:00"));
        repository.save(fila(2, "host-a", "95", "60", "2026-11-10 00:20:00")); // alerta CPU
        repository.save(fila(3, "host-b", "30", "92", "2026-11-10 00:30:00")); // alerta RAM
        repository.save(fila(4, "host-b", "sin-dato", "", "2026-11-10 00:40:00")); // no numerico

        DashboardService servicio = new DashboardService(repository, 90.0, 90.0);
        Resumen r = servicio.calcular();

        assertThat(r.totalRegistros()).isEqualTo(4);
        assertThat(r.dispositivosCount()).isEqualTo(2);
        // Promedio CPU sobre valores numericos (50, 95, 30) = 58.33
        assertThat(r.cpuPromedio()).isEqualTo(58.33);
        assertThat(r.alertasCriticas()).isEqualTo(2);
        assertThat(r.alertas()).extracting(DashboardService.Alerta::tipo)
                .containsExactlyInAnyOrder("CPU", "RAM");
        assertThat(r.porDispositivo()).extracting(DashboardService.ConteoDispositivo::hostname)
                .containsExactlyInAnyOrder("host-a", "host-b");
        assertThat(r.serieTemporal()).hasSize(4);
        assertThat(r.recientes()).isNotEmpty();
    }

    @Test
    void filtraPorVentanaDeTiempo() {
        java.time.format.DateTimeFormatter f = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        String hoy = LocalDateTime.now().minusHours(2).format(f);
        String antiguo = LocalDateTime.now().minusDays(40).format(f);
        repository.save(fila(1, "host-a", "10", "10", hoy));
        repository.save(fila(2, "host-b", "20", "20", antiguo));

        DashboardService servicio = new DashboardService(repository, 90.0, 90.0);
        assertThat(servicio.calcular(DashboardService.Rango.TODO).totalRegistros()).isEqualTo(2);
        assertThat(servicio.calcular(DashboardService.Rango.DIA).totalRegistros()).isEqualTo(1);
        assertThat(servicio.calcular(DashboardService.Rango.MES).totalRegistros()).isEqualTo(1);
    }

    @Test
    void inventarioVacioNoFalla() {
        Resumen r = new DashboardService(repository, 90.0, 90.0).calcular();
        assertThat(r.totalRegistros()).isZero();
        assertThat(r.dispositivosCount()).isZero();
        assertThat(r.cpuPromedio()).isNull();
        assertThat(r.alertas()).isEmpty();
    }
}
