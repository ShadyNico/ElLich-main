/*
 * CONTEXTO INICIAL
 * Acceso JPA a la tabla inventario_importado. Spring genera las operaciones de lectura
 * y escritura. findAllByOrderByCapturedAtDesc alimenta la vista de auditoria y
 * findExistingSourceIds permite saltar los registros ya importados sin recorrer uno a uno.
 */
package org.example.repository;

import org.example.entity.InventarioEquipo;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Set;

// JpaRepository ya aporta save, findAll, count, etc. Spring implementa esta interfaz sola.
@Repository
public interface InventarioEquipoRepository extends JpaRepository<InventarioEquipo, Long> {

    /** Consulta derivada: devuelve todas las filas ordenadas por fecha de captura, más reciente primero. */
    List<InventarioEquipo> findAllByOrderByCapturedAtDesc();

    /** Devuelve solo los source_id ya guardados (para deduplicar la importación sin traer filas enteras). */
    @Query("select i.sourceId from InventarioEquipo i")
    Set<Long> findExistingSourceIds();
}
