package com.futuratecno.api.dto;

import java.time.LocalDateTime;

public class ProductoAdminDTO {
    private Long id;
    private Long categoriaId;
    private String categoria;
    private String categoriaPadre;   // la categoría de arriba, para el buscador del admin
    private String marca;
    private String modelo;
    private String proveedor;
    private String sku;
    private String imagenUrl;
    private String especificaciones;   // de la primera variante (para búsqueda de imagen)
    private LocalDateTime ultimaActualizacion;

    // Última vez que el mayorista lo devolvió en su feed (V40). Null en lo cargado por JSON.
    private LocalDateTime vistoEnSync;

    // Costo y precio de venta de la primera variante activa, para verlos en el listado sin entrar
    // a editar. La venta se calcula con el mismo PrecioService que el catálogo público.
    private java.math.BigDecimal costoUsd;
    private java.math.BigDecimal ventaUsd;
    private java.math.BigDecimal ventaArs;

    /** Del stock del local (proveedor propio, V54): Depurar no lo propone dar de baja. */
    private boolean delLocal;
    public boolean isDelLocal() { return delLocal; }
    public void setDelLocal(boolean delLocal) { this.delLocal = delLocal; }

    public ProductoAdminDTO() {}

    public ProductoAdminDTO(Long id, String categoria, String marca, String modelo, String proveedor, String imagenUrl) {
        this.id = id;
        this.categoria = categoria;
        this.marca = marca;
        this.modelo = modelo;
        this.proveedor = proveedor;
        this.imagenUrl = imagenUrl;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getCategoria() { return categoria; }
    public void setCategoria(String categoria) { this.categoria = categoria; }

    public Long getCategoriaId() { return categoriaId; }
    public void setCategoriaId(Long categoriaId) { this.categoriaId = categoriaId; }

    public String getMarca() { return marca; }
    public void setMarca(String marca) { this.marca = marca; }

    public String getModelo() { return modelo; }
    public void setModelo(String modelo) { this.modelo = modelo; }

    public String getProveedor() { return proveedor; }
    public void setProveedor(String proveedor) { this.proveedor = proveedor; }

    public String getSku() { return sku; }
    public void setSku(String sku) { this.sku = sku; }

    public String getImagenUrl() { return imagenUrl; }
    public void setImagenUrl(String imagenUrl) { this.imagenUrl = imagenUrl; }

    /** Al guardar una foto: cuántos productos parecidos sin foto la tomaron también. */
    private Integer parientesActualizados;
    public Integer getParientesActualizados() { return parientesActualizados; }
    public void setParientesActualizados(Integer parientesActualizados) { this.parientesActualizados = parientesActualizados; }

    public String getEspecificaciones() { return especificaciones; }
    public void setEspecificaciones(String especificaciones) { this.especificaciones = especificaciones; }
    /** Colores reconocidos en el nombre y las especificaciones ("Plata", "Celeste"); vacío si ninguno. */
    private java.util.List<String> colores = java.util.List.of();
    public java.util.List<String> getColores() { return colores; }
    public void setColores(java.util.List<String> colores) { this.colores = colores; }

    public LocalDateTime getUltimaActualizacion() { return ultimaActualizacion; }
    public void setUltimaActualizacion(LocalDateTime ultimaActualizacion) { this.ultimaActualizacion = ultimaActualizacion; }
    public LocalDateTime getVistoEnSync() { return vistoEnSync; }
    public void setVistoEnSync(LocalDateTime vistoEnSync) { this.vistoEnSync = vistoEnSync; }

    public java.math.BigDecimal getCostoUsd() { return costoUsd; }
    public void setCostoUsd(java.math.BigDecimal costoUsd) { this.costoUsd = costoUsd; }

    public java.math.BigDecimal getVentaUsd() { return ventaUsd; }
    public void setVentaUsd(java.math.BigDecimal ventaUsd) { this.ventaUsd = ventaUsd; }

    public java.math.BigDecimal getVentaArs() { return ventaArs; }
    public void setVentaArs(java.math.BigDecimal ventaArs) { this.ventaArs = ventaArs; }
    public String getCategoriaPadre() { return categoriaPadre; }
    public void setCategoriaPadre(String categoriaPadre) { this.categoriaPadre = categoriaPadre; }
}
