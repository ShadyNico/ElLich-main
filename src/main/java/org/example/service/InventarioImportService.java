/*
 * CONTEXTO INICIAL
 * Importa el inventario recolectado por el proyecto Spyware (inventario.db, SQLite) hacia
 * PostgreSQL para poder auditarlo desde la interfaz web. Lee la tabla "inventario" con el
 * driver SQLite, detecta las columnas presentes (el esquema historico puede no tener
 * "description") y persiste solo los registros nuevos usando sourceId como clave de
 * deduplicacion. La lectura de SQLite y la escritura JPA estan separadas para poder
 * probarlas por separado. El servicio nunca modifica el archivo SQLite de origen.
 */
package org.example.service;

import org.example.entity.InventarioEquipo;
import org.example.repository.InventarioEquipoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
public class InventarioImportService {

    private static final Logger log = LoggerFactory.getLogger(InventarioImportService.class);

    private final String sqlitePath;
    private final InventarioEquipoRepository repository;

    @Autowired
    public InventarioImportService(@Value("${app.inventario.sqlite-path:}") String sqlitePath,
                                   InventarioEquipoRepository repository) {
        this.sqlitePath = sqlitePath;
        this.repository = repository;
    }

    /** Fila leida de inventario.db antes de persistirse. */
    public record InventarioLectura(Long sourceId, String cpu, String ram, String hostname,
                                    String ip, String descripcion, String capturedAt) {}

    /** Resultado de una importacion para informar al usuario en la vista. */
    public record ResultadoImportacion(boolean ok, int leidos, int importados, int omitidos, String mensaje) {}

    /** Lista el inventario ya importado, mas reciente primero, para la vista de auditoria. */
    public List<InventarioEquipo> listarInventario() {
        return repository.findAllByOrderByCapturedAtDesc();
    }

    /**
     * Registra un inventario recibido en vivo del agente (sin paso por SQLite).
     * sourceId queda nulo: es un punto temporal, no un registro importado deduplicable.
     * El servidor asigna capturedAt/importedAt; no confia en una fecha enviada por el cliente.
     */
    @Transactional
    public void registrarDesdeAgente(String hostname, String ip, String cpu, String ram, String descripcion) {
        InventarioEquipo e = new InventarioEquipo();
        e.setSourceId(null);
        e.setHostname(recortar(hostname, 255));
        e.setIp(recortar(ip, 64));
        e.setCpu(recortar(cpu, 64));
        e.setRam(recortar(ram, 64));
        e.setDescripcion(recortar(descripcion, 512));
        LocalDateTime ahora = LocalDateTime.now();
        e.setCapturedAt(ahora.toString());
        e.setImportedAt(ahora);
        repository.save(e);
    }

    private static String recortar(String valor, int max) {
        if (valor == null) return null;
        String v = valor.trim();
        return v.length() > max ? v.substring(0, max) : v;
    }

    /** Ruta configurada del archivo inventario.db (para mostrarla en la interfaz). */
    public String rutaConfigurada() {
        return sqlitePath == null || sqlitePath.isBlank() ? "(no configurada)" : sqlitePath;
    }

    /**
     * Importa los registros nuevos de inventario.db a PostgreSQL.
     * Idempotente: los registros cuyo sourceId ya existe se omiten.
     */
    @Transactional
    public ResultadoImportacion importar() {
        if (sqlitePath == null || sqlitePath.isBlank()) {
            return new ResultadoImportacion(false, 0, 0, 0,
                    "No se configuro app.inventario.sqlite-path (variable INVENTARIO_DB).");
        }
        Path archivo = Path.of(sqlitePath);
        if (!Files.exists(archivo)) {
            return new ResultadoImportacion(false, 0, 0, 0,
                    "No se encontro inventario.db en: " + archivo.toAbsolutePath());
        }

        List<InventarioLectura> lecturas;
        try {
            lecturas = leerDesdeSqlite(archivo);
        } catch (SQLException e) {
            log.error("Fallo al leer inventario.db ({})", archivo.toAbsolutePath(), e);
            return new ResultadoImportacion(false, 0, 0, 0,
                    "Error al leer inventario.db: " + e.getMessage());
        }

        Set<Long> existentes = repository.findExistingSourceIds();
        List<InventarioEquipo> nuevos = new ArrayList<>();
        int omitidos = 0;
        LocalDateTime ahora = LocalDateTime.now();
        for (InventarioLectura lectura : lecturas) {
            if (lectura.sourceId() != null && existentes.contains(lectura.sourceId())) {
                omitidos++;
                continue;
            }
            InventarioEquipo e = new InventarioEquipo();
            e.setSourceId(lectura.sourceId());
            e.setCpu(lectura.cpu());
            e.setRam(lectura.ram());
            e.setHostname(lectura.hostname());
            e.setIp(lectura.ip());
            e.setDescripcion(lectura.descripcion());
            e.setCapturedAt(lectura.capturedAt());
            e.setImportedAt(ahora);
            nuevos.add(e);
        }
        if (!nuevos.isEmpty()) {
            repository.saveAll(nuevos);
        }
        String mensaje = "Importacion completada: " + nuevos.size() + " registro(s) nuevo(s), "
                + omitidos + " ya existente(s).";
        return new ResultadoImportacion(true, lecturas.size(), nuevos.size(), omitidos, mensaje);
    }

    /**
     * Lee la tabla "inventario" del archivo SQLite. Detecta dinamicamente las columnas
     * presentes para tolerar esquemas con o sin la columna "description".
     */
    public List<InventarioLectura> leerDesdeSqlite(Path archivo) throws SQLException {
        String url = "jdbc:sqlite:" + archivo.toAbsolutePath();
        List<InventarioLectura> filas = new ArrayList<>();
        try (Connection conn = DriverManager.getConnection(url);
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT * FROM inventario")) {

            Set<String> columnas = columnasDisponibles(rs.getMetaData());
            while (rs.next()) {
                Long sourceId = null;
                if (columnas.contains("id")) {
                    long raw = rs.getLong("id");
                    if (!rs.wasNull()) sourceId = raw;
                }
                String descripcion = columnas.contains("description") ? rs.getString("description") : null;
                filas.add(new InventarioLectura(
                        sourceId,
                        columnas.contains("cpu") ? rs.getString("cpu") : null,
                        columnas.contains("ram") ? rs.getString("ram") : null,
                        columnas.contains("hostname") ? rs.getString("hostname") : null,
                        columnas.contains("ip") ? rs.getString("ip") : null,
                        descripcion,
                        columnas.contains("timestamp") ? rs.getString("timestamp") : null));
            }
        }
        return filas;
    }

    private static Set<String> columnasDisponibles(ResultSetMetaData meta) throws SQLException {
        Set<String> columnas = new LinkedHashSet<>();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            columnas.add(meta.getColumnLabel(i).toLowerCase());
        }
        return columnas;
    }
}
