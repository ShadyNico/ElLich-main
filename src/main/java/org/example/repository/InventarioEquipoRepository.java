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

@Repository
public interface InventarioEquipoRepository extends JpaRepository<InventarioEquipo, Long> {

    List<InventarioEquipo> findAllByOrderByCapturedAtDesc();

    @Query("select i.sourceId from InventarioEquipo i")
    Set<Long> findExistingSourceIds();
}
