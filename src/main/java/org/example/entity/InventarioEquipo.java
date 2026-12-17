/*
 * CONTEXTO INICIAL
 * Representa una fila del inventario recolectado por el proyecto Spyware (inventario.db, SQLite)
 * una vez importada a PostgreSQL para poder auditarla desde la interfaz web.
 * sourceId conserva el id original del registro en SQLite y es unico: evita duplicar filas
 * al reimportar. capturedAt se guarda como texto porque el agente Python usa formatos de
 * fecha heterogeneos; importedAt registra el momento de la importacion en el servidor.
 * Esta tabla es solo lectura desde la aplicacion: no se edita ni se promueve a evidencia.
 */
package org.example.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "inventario_importado",
        uniqueConstraints = @UniqueConstraint(name = "uk_inventario_source", columnNames = "source_id"),
        indexes = @Index(name = "idx_inventario_hostname", columnList = "hostname"))
public class InventarioEquipo {

    @Id                                                 // clave primaria
    @GeneratedValue(strategy = GenerationType.IDENTITY) // autoincremental en PostgreSQL
    private Long id;

    /**
     * Id original del registro en inventario.db (SQLite). Unico para deduplicar reimportaciones.
     * Es nulo para los registros recibidos en vivo del agente (que no provienen de SQLite);
     * PostgreSQL/H2 permiten multiples valores NULL bajo una restriccion UNIQUE.
     */
    @Column(name = "source_id")
    private Long sourceId;

    @Column(length = 64)
    private String cpu;          // % de CPU (texto, como lo envía el agente)

    @Column(length = 64)
    private String ram;          // % de RAM (texto)

    @Column(length = 255)
    private String hostname;     // nombre del equipo

    @Column(length = 64)
    private String ip;           // dirección IP del equipo

    @Column(length = 512)
    private String descripcion;  // texto opcional

    /** Marca de tiempo declarada por el agente Python, conservada como texto original. */
    @Column(name = "captured_at", length = 64)
    private String capturedAt;

    @Column(name = "imported_at", nullable = false)
    private LocalDateTime importedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getSourceId() { return sourceId; }
    public void setSourceId(Long sourceId) { this.sourceId = sourceId; }

    public String getCpu() { return cpu; }
    public void setCpu(String cpu) { this.cpu = cpu; }

    public String getRam() { return ram; }
    public void setRam(String ram) { this.ram = ram; }

    public String getHostname() { return hostname; }
    public void setHostname(String hostname) { this.hostname = hostname; }

    public String getIp() { return ip; }
    public void setIp(String ip) { this.ip = ip; }

    public String getDescripcion() { return descripcion; }
    public void setDescripcion(String descripcion) { this.descripcion = descripcion; }

    public String getCapturedAt() { return capturedAt; }
    public void setCapturedAt(String capturedAt) { this.capturedAt = capturedAt; }

    public LocalDateTime getImportedAt() { return importedAt; }
    public void setImportedAt(LocalDateTime importedAt) { this.importedAt = importedAt; }
}
