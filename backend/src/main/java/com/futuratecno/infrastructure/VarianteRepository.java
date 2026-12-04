package com.futuratecno.infrastructure;

import com.futuratecno.domain.Variante;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public interface VarianteRepository extends JpaRepository<Variante, Long> {
    List<Variante> findByProductoIdAndActivo(Long productoId, Boolean activo);

    /**
     * Variantes de varios productos en una sola consulta. La usan el catálogo y el admin para no
     * pagar una query por producto al listar (con miles de productos, eso vuelve el listado
     * lentísimo — ver CatalogoService/ProductoAdminService).
     */
    List<Variante> findByProductoIdInAndActivo(List<Long> productoIds, Boolean activo);

    List<Variante> findByProductoId(Long productoId);

    /** Todas las variantes (activas o no) de varios productos: resolver la identidad de un producto dado de baja. */
    List<Variante> findByProductoIdIn(java.util.Collection<Long> productoIds);

    /** Descuenta stock solo si alcanza (atómico: dos pedidos a la vez no venden la misma unidad). 1 = descontó. */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true)
    @org.springframework.data.jpa.repository.Query("UPDATE Variante v SET v.stock = v.stock - :cantidad WHERE v.id = :id AND v.stock >= :cantidad")
    int descontarStock(@org.springframework.data.repository.query.Param("id") Long id, @org.springframework.data.repository.query.Param("cantidad") int cantidad);

    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true)
    @org.springframework.data.jpa.repository.Query("UPDATE Variante v SET v.stock = v.stock + :cantidad WHERE v.id = :id")
    int devolverStock(@org.springframework.data.repository.query.Param("id") Long id, @org.springframework.data.repository.query.Param("cantidad") int cantidad);
}
