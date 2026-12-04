package com.futuratecno.api.dto;

import java.time.LocalDateTime;
import java.util.List;

public class ProductoCatalogoDTO {
    private Long id;
    private Long categoriaId;
    private String seccion;
    private String categoriaPadre;
    private String categoria;   // nombre de la subcategoría (hoja)
    private String marca;
    private String modelo;
    private String sku;
    private String imagenUrl;
    private List<String> imagenes;
    private LocalDateTime ultimaActualizacion;
    private List<VarianteCatalogoDTO> variantes;
    /** Atributos filtrables ({@link com.futuratecno.application.FiltrosCategoria}); uso interno del buscador. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    private java.util.Map<String, String> filtros = java.util.Map.of();

    public java.util.Map<String, String> getFiltros() { return filtros; }
    public void setFiltros(java.util.Map<String, String> filtros) { this.filtros = filtros; }

    /** Demora de entrega en días cuando no es la normal de la tienda; null = entrega normal. */
    /** Stock del local físico (V54): retiro en el local, disponible hoy. */
    private boolean enLocal;
    private Integer demoraEntregaMinDias;
    private Integer demoraEntregaMaxDias;

    public Integer getDemoraEntregaMinDias() { return demoraEntregaMinDias; }
    public void setDemoraEntregaMinDias(Integer demoraEntregaMinDias) { this.demoraEntregaMinDias = demoraEntregaMinDias; }
    public Integer getDemoraEntregaMaxDias() { return demoraEntregaMaxDias; }
    public void setDemoraEntregaMaxDias(Integer demoraEntregaMaxDias) { this.demoraEntregaMaxDias = demoraEntregaMaxDias; }

    public ProductoCatalogoDTO() {}

    public ProductoCatalogoDTO(Long id, String categoria, String marca, String modelo, String imagenUrl, List<VarianteCatalogoDTO> variantes) {
        this.id = id;
        this.categoria = categoria;
        this.marca = marca;
        this.modelo = modelo;
        this.imagenUrl = imagenUrl;
        this.variantes = variantes;
    }

    public String getSku() { return sku; }
    public void setSku(String sku) { this.sku = sku; }

    public String getImagenUrl() { return imagenUrl; }
    public void setImagenUrl(String imagenUrl) { this.imagenUrl = imagenUrl; }

    public List<String> getImagenes() { return imagenes; }
    public void setImagenes(List<String> imagenes) { this.imagenes = imagenes; }

    public LocalDateTime getUltimaActualizacion() { return ultimaActualizacion; }
    public void setUltimaActualizacion(LocalDateTime ultimaActualizacion) { this.ultimaActualizacion = ultimaActualizacion; }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getCategoria() { return categoria; }
    public void setCategoria(String categoria) { this.categoria = categoria; }

    public Long getCategoriaId() { return categoriaId; }
    public void setCategoriaId(Long categoriaId) { this.categoriaId = categoriaId; }

    public String getSeccion() { return seccion; }
    public void setSeccion(String seccion) { this.seccion = seccion; }

    public String getCategoriaPadre() { return categoriaPadre; }
    public void setCategoriaPadre(String categoriaPadre) { this.categoriaPadre = categoriaPadre; }

    public String getMarca() { return marca; }
    public void setMarca(String marca) { this.marca = marca; }

    public String getModelo() { return modelo; }
    public void setModelo(String modelo) { this.modelo = modelo; }

    public List<VarianteCatalogoDTO> getVariantes() { return variantes; }
    public void setVariantes(List<VarianteCatalogoDTO> variantes) { this.variantes = variantes; }

    public boolean isEnLocal() { return enLocal; }
    public void setEnLocal(boolean enLocal) { this.enLocal = enLocal; }

    /** Precio con IVA incluido (Elit, Invid, local): por transferencia/MP no se le suma IVA. */
    private boolean ivaIncluido;
    public boolean isIvaIncluido() { return ivaIncluido; }
    public void setIvaIncluido(boolean ivaIncluido) { this.ivaIncluido = ivaIncluido; }
}
