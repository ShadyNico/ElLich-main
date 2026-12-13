/*
 * CONTEXTO INICIAL
 * Prueba de la importacion del inventario del proyecto Spyware (inventario.db, SQLite) a JPA.
 * Crea un archivo SQLite temporal con el esquema real (sin columna description) y con el
 * esquema extendido (con description), ejecuta la importacion contra H2 y verifica el conteo,
 * la deduplicacion por sourceId en reimportaciones y la lectura tolerante de columnas.
 * No usa la base PostgreSQL del usuario ni modifica el archivo SQLite de origen.
 */
package org.example.audit;

import org.example.entity.InventarioEquipo;
import org.example.repository.InventarioEquipoRepository;
import org.example.service.InventarioImportService;
import org.example.service.InventarioImportService.ResultadoImportacion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@Import(InventarioImportService.class)
class InventarioImportServiceTest {

    @Autowired
    InventarioEquipoRepository repository;

    private InventarioImportService servicio(Path db) {
        return new InventarioImportService(db.toString(), repository);
    }

    private void crearBase(Path db, boolean conDescripcion) throws Exception {
        String columnas = conDescripcion
                ? "id INTEGER PRIMARY KEY AUTOINCREMENT, cpu TEXT, ram TEXT, hostname TEXT, ip TEXT, description TEXT, timestamp TEXT"
                : "id INTEGER PRIMARY KEY AUTOINCREMENT, cpu TEXT, ram TEXT, hostname TEXT, ip TEXT, timestamp TEXT";
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db.toAbsolutePath());
             Statement st = c.createStatement()) {
            st.execute("CREATE TABLE inventario (" + columnas + ")");
            if (conDescripcion) {
                st.execute("INSERT INTO inventario (cpu, ram, hostname, ip, description, timestamp) "
                        + "VALUES ('74.3','90.9','chadi','192.168.1.8','prueba','2026-11-10 00:26:45')");
            } else {
                st.execute("INSERT INTO inventario (cpu, ram, hostname, ip, timestamp) "
                        + "VALUES ('74.3','90.9','chadi','192.168.1.8','2026-11-10 00:26:45')");
                st.execute("INSERT INTO inventario (cpu, ram, hostname, ip, timestamp) "
                        + "VALUES ('74.9','90.7','chadi','192.168.1.8','2026-11-10T00:27:02')");
            }
        }
    }

    @Test
    void importaEsquemaRealSinDescripcionYDeduplica(@TempDir Path dir) throws Exception {
        Path db = dir.resolve("inventario.db");
        crearBase(db, false);
        InventarioImportService servicio = servicio(db);

        ResultadoImportacion primera = servicio.importar();
        assertThat(primera.ok()).isTrue();
        assertThat(primera.leidos()).isEqualTo(2);
        assertThat(primera.importados()).isEqualTo(2);
        assertThat(primera.omitidos()).isZero();
        assertThat(repository.count()).isEqualTo(2);

        List<InventarioEquipo> items = repository.findAllByOrderByCapturedAtDesc();
        assertThat(items).extracting(InventarioEquipo::getHostname).containsOnly("chadi");
        assertThat(items).allSatisfy(i -> assertThat(i.getDescripcion()).isNull());

        // Reimportar no duplica: mismos sourceId -> omitidos.
        ResultadoImportacion segunda = servicio.importar();
        assertThat(segunda.importados()).isZero();
        assertThat(segunda.omitidos()).isEqualTo(2);
        assertThat(repository.count()).isEqualTo(2);
    }

    @Test
    void importaEsquemaConDescripcion(@TempDir Path dir) throws Exception {
        Path db = dir.resolve("inventario.db");
        crearBase(db, true);

        ResultadoImportacion resultado = servicio(db).importar();
        assertThat(resultado.ok()).isTrue();
        assertThat(resultado.importados()).isEqualTo(1);
        assertThat(repository.findAll()).singleElement()
                .satisfies(i -> assertThat(i.getDescripcion()).isEqualTo("prueba"));
    }

    @Test
    void registraDesdeAgenteSinSourceId(@TempDir Path dir) {
        InventarioImportService servicio = servicio(dir.resolve("no-usado.db"));
        servicio.registrarDesdeAgente("host-live", "10.0.0.5", "42.0", "63.5", "turno-noche");

        assertThat(repository.findAll()).singleElement().satisfies(i -> {
            assertThat(i.getSourceId()).isNull();
            assertThat(i.getHostname()).isEqualTo("host-live");
            assertThat(i.getIp()).isEqualTo("10.0.0.5");
            assertThat(i.getCpu()).isEqualTo("42.0");
            assertThat(i.getDescripcion()).isEqualTo("turno-noche");
            assertThat(i.getCapturedAt()).isNotBlank();
            assertThat(i.getImportedAt()).isNotNull();
        });
    }

    @Test
    void archivoInexistenteDevuelveErrorControlado(@TempDir Path dir) {
        ResultadoImportacion resultado = servicio(dir.resolve("no-existe.db")).importar();
        assertThat(resultado.ok()).isFalse();
        assertThat(resultado.mensaje()).contains("No se encontro inventario.db");
        assertThat(repository.count()).isZero();
    }
}
