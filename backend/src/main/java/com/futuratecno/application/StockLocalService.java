package com.futuratecno.application;

import com.futuratecno.domain.Producto;
import com.futuratecno.domain.Proveedor;
import com.futuratecno.domain.Variante;
import com.futuratecno.infrastructure.ProductoRepository;
import com.futuratecno.infrastructure.ProveedorRepository;
import com.futuratecno.infrastructure.VarianteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Stock del local físico (V54, 2026-12-04, pedido del usuario). Los productos cuelgan del proveedor
 * con {@code propio = true}: solo los edita el admin, ninguna carga ni Depurar los toca. Precio =
 * costo USD × (1 + margen%) con la fórmula de siempre ({@link PrecioService}); el margen va en el
 * producto. Uno basado en un producto de un mayorista lo REEMPLAZA en la tienda mientras tenga stock.
 * Una sola variante por producto: el stock real está en {@code variantes.stock}.
 */
@Service
public class StockLocalService {

    private final ProductoRepository productoRepository;
    private final VarianteRepository varianteRepository;
    private final ProveedorRepository proveedorRepository;
    private final PrecioService precioService;
    private final CotizacionService cotizacionService;
    private final CategoriaService categoriaService;

    public StockLocalService(ProductoRepository productoRepository, VarianteRepository varianteRepository,
                             ProveedorRepository proveedorRepository, PrecioService precioService,
                             CotizacionService cotizacionService, CategoriaService categoriaService) {
        this.productoRepository = productoRepository;
        this.varianteRepository = varianteRepository;
        this.proveedorRepository = proveedorRepository;
        this.precioService = precioService;
        this.cotizacionService = cotizacionService;
        this.categoriaService = categoriaService;
    }

    /** Datos que manda la pantalla al crear o editar. Null = no cambiar (al editar). */
    public record Datos(String marca, String modelo, Long categoriaId, String imagenUrl, String especificaciones,
                        BigDecimal costoUsd, BigDecimal margenPorcentaje, Integer stock, Long reemplazaProductoId) {}

    Proveedor propio() {
        return proveedorRepository.findAll().stream().filter(Proveedor::esPropio).findFirst()
                .orElseThrow(() -> new IllegalStateException("Falta el proveedor del local (migración V54)."));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> listar() {
        Proveedor prov = propio();
        List<Producto> productos = productoRepository.findByProveedorIdAndActivo(prov.getId(), true);
        Map<Long, Variante> variantes = variantesDe(productos);
        Set<Long> idsReemplazados = productos.stream().map(Producto::getReemplazaProductoId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Producto> reemplazados = productoRepository.findAllById(idsReemplazados).stream()
                .collect(Collectors.toMap(Producto::getId, p -> p));
        BigDecimal cotizacion = cotizacionService.obtenerCotizacionUsdArs();
        List<Map<String, Object>> filas = productos.stream()
                .sorted(Comparator.comparing(Producto::getMarca, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(Producto::getModelo, String.CASE_INSENSITIVE_ORDER))
                .map(p -> fila(p, variantes.get(p.getId()), prov, reemplazados.get(p.getReemplazaProductoId()), cotizacion))
                .collect(Collectors.toList());
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("proveedor", prov.getNombre());
        res.put("margenProveedor", prov.getMargenPorcentaje());
        res.put("cotizacion", cotizacion);
        res.put("productos", filas);
        return res;
    }

    private Map<String, Object> fila(Producto p, Variante v, Proveedor prov, Producto reemplazado, BigDecimal cotizacion) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("id", p.getId());
        f.put("marca", p.getMarca());
        f.put("modelo", p.getModelo());
        f.put("categoriaId", p.getCategoriaId());
        var nombres = categoriaService.resolverNombres(p.getCategoriaId());
        f.put("categoria", nombres != null ? nombres.getSubcategoria() : null);
        f.put("imagenUrl", p.getImagenUrl());
        f.put("margenPorcentaje", p.getMargenPorcentaje());
        if (v != null) {
            f.put("especificaciones", v.getEspecificaciones());
            f.put("costoUsd", v.getCostoUsd());
            f.put("stock", v.getStock());
            BigDecimal venta = precioService.precioVentaUsd(v, p, prov);
            f.put("precioUsd", venta);
            f.put("precioArs", cotizacion != null ? precioService.aArs(venta, cotizacion) : null);
        }
        if (reemplazado != null) {
            f.put("reemplazaProductoId", reemplazado.getId());
            f.put("reemplaza", reemplazado.getMarca() + " " + reemplazado.getModelo()
                    + (reemplazado.getProveedor() != null ? " (" + reemplazado.getProveedor().getNombre() + ")" : ""));
        }
        return f;
    }

    private Map<Long, Variante> variantesDe(List<Producto> productos) {
        if (productos.isEmpty()) return Map.of();
        return varianteRepository.findByProductoIdInAndActivo(productos.stream().map(Producto::getId).toList(), true)
                .stream().collect(Collectors.toMap(v -> v.getProducto().getId(), v -> v, (a, b) -> a));
    }

    /** Productos de los mayoristas para tomar como base (copia datos y foto, y lo reemplaza en la tienda). */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> buscarBase(String q) {
        List<String> palabras = Arrays.stream(norm(q).split("\\s+")).filter(w -> !w.isBlank()).toList();
        if (palabras.isEmpty()) return List.of();
        List<Producto> encontrados = productoRepository.findByActivo(true).stream()
                .filter(p -> !p.esDelLocal())
                .filter(p -> { String t = norm(p.getMarca() + " " + p.getModelo()); return palabras.stream().allMatch(t::contains); })
                .limit(20).toList();
        Map<Long, Variante> variantes = variantesDe(encontrados);
        return encontrados.stream().map(p -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.getId());
            m.put("marca", p.getMarca());
            m.put("modelo", p.getModelo());
            m.put("proveedor", p.getProveedor() != null ? p.getProveedor().getNombre() : null);
            m.put("imagenUrl", p.getImagenUrl());
            m.put("categoriaId", p.getCategoriaId());
            Variante v = variantes.get(p.getId());
            if (v != null) {
                m.put("costoUsd", v.getCostoUsd());
                m.put("precioUsd", precioService.precioVentaUsd(v, p, p.getProveedor()));
                m.put("especificaciones", v.getEspecificaciones());
            }
            return m;
        }).collect(Collectors.toList());
    }

    @Transactional
    public Long crear(Datos d) {
        Proveedor prov = propio();
        Producto base = d.reemplazaProductoId() == null ? null : productoRepository.findById(d.reemplazaProductoId())
                .orElseThrow(() -> new IllegalArgumentException("El producto base no existe."));
        if (base != null && base.esDelLocal()) throw new IllegalArgumentException("No se puede basar en otro producto del local.");
        Variante varBase = base == null ? null : varianteRepository.findByProductoIdAndActivo(base.getId(), true)
                .stream().findFirst().orElse(null);

        Producto p = new Producto();
        p.setProveedor(prov);
        p.setFuente("LOCAL");
        p.setMarca(texto(d.marca(), base != null ? base.getMarca() : null, "la marca"));
        p.setModelo(texto(d.modelo(), base != null ? base.getModelo() : null, "el modelo"));
        p.setCategoriaId(d.categoriaId() != null ? d.categoriaId() : base != null ? base.getCategoriaId() : null);
        p.setImagenUrl(vacioANull(d.imagenUrl()) != null ? d.imagenUrl().trim() : base != null ? base.getImagenUrl() : null);
        if (base != null) {
            p.setReemplazaProductoId(base.getId());
            p.setPesoGramos(base.getPesoGramos());
            p.setAltoCm(base.getAltoCm());
            p.setAnchoCm(base.getAnchoCm());
            p.setLargoCm(base.getLargoCm());
        }
        p.setMargenPorcentaje(margen(d.margenPorcentaje()));
        p.setActivo(true);
        productoRepository.save(p);

        Variante v = new Variante();
        v.setProducto(p);
        v.setEspecificaciones(vacioANull(d.especificaciones()) != null ? d.especificaciones().trim()
                : varBase != null ? varBase.getEspecificaciones() : null);
        v.setCostoUsd(costo(d.costoUsd()));
        v.setStock(stock(d.stock() == null ? 1 : d.stock()));
        v.setActivo(true);
        varianteRepository.save(v);
        return p.getId();
    }

    @Transactional
    public void editar(Long id, Datos d) {
        Producto p = delLocal(id);
        Variante v = variante(p);
        if (d.marca() != null) p.setMarca(texto(d.marca(), null, "la marca"));
        if (d.modelo() != null) p.setModelo(texto(d.modelo(), null, "el modelo"));
        if (d.categoriaId() != null) p.setCategoriaId(d.categoriaId());
        if (d.imagenUrl() != null) p.setImagenUrl(vacioANull(d.imagenUrl()));
        if (d.margenPorcentaje() != null) p.setMargenPorcentaje(margen(d.margenPorcentaje()));
        if (d.especificaciones() != null) v.setEspecificaciones(vacioANull(d.especificaciones()));
        if (d.costoUsd() != null) v.setCostoUsd(costo(d.costoUsd()));
        if (d.stock() != null) v.setStock(stock(d.stock()));
        productoRepository.save(p);
        varianteRepository.save(v);
    }

    /** Suma o resta unidades (venta en el mostrador, mercadería que entra). Nunca deja negativo. */
    @Transactional
    public int moverStock(Long id, int delta) {
        Variante v = variante(delLocal(id));
        int nuevo = Math.max(0, (v.getStock() == null ? 0 : v.getStock()) + delta);
        v.setStock(nuevo);
        varianteRepository.save(v);
        return nuevo;
    }

    @Transactional
    public void dejarDeReemplazar(Long id) {
        Producto p = delLocal(id);
        p.setReemplazaProductoId(null);
        productoRepository.save(p);
    }

    /** Baja lógica, como todo el catálogo: nunca se borra. */
    @Transactional
    public void baja(Long id) {
        Producto p = delLocal(id);
        p.setActivo(false);
        productoRepository.save(p);
    }

    private Producto delLocal(Long id) {
        Producto p = productoRepository.findById(id).orElseThrow(() -> new IllegalArgumentException("No existe el producto."));
        if (!p.esDelLocal()) throw new IllegalArgumentException("Ese producto no es del stock del local.");
        return p;
    }

    private Variante variante(Producto p) {
        return varianteRepository.findByProductoIdAndActivo(p.getId(), true).stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("El producto no tiene variante activa."));
    }

    private static String texto(String valor, String porDefecto, String que) {
        String v = vacioANull(valor) != null ? valor.trim() : porDefecto;
        if (v == null || v.isBlank()) throw new IllegalArgumentException("Falta " + que + ".");
        return v;
    }

    private static String vacioANull(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    private static BigDecimal costo(BigDecimal c) {
        if (c == null || c.signum() <= 0) throw new IllegalArgumentException("El costo en dólares tiene que ser mayor a cero.");
        return c;
    }

    /** Null = el margen del proveedor del local. */
    private static BigDecimal margen(BigDecimal m) {
        if (m != null && (m.signum() < 0 || m.compareTo(BigDecimal.valueOf(500)) > 0))
            throw new IllegalArgumentException("El margen tiene que estar entre 0% y 500%.");
        return m;
    }

    private static int stock(int s) {
        if (s < 0) throw new IllegalArgumentException("El stock no puede ser negativo.");
        return s;
    }

    private static String norm(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }
}
