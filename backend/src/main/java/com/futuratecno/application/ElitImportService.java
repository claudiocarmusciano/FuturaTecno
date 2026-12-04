package com.futuratecno.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.futuratecno.domain.Imagen;
import com.futuratecno.domain.Producto;
import com.futuratecno.domain.Proveedor;
import com.futuratecno.domain.Variante;
import com.futuratecno.infrastructure.ImagenRepository;
import com.futuratecno.infrastructure.ProductoRepository;
import com.futuratecno.infrastructure.ProveedorRepository;
import com.futuratecno.infrastructure.VarianteRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Importa el catálogo de Elit a FuturaTecno usando {@link ElitApiClient}.
 * Cada producto de Elit se mapea a un Producto + una Variante (1:1), deduplicando por el id de Elit
 * (guardado en codigo_externo). El costo se toma como precio + IVA; el margen y flete los pone el
 * proveedor "Elit" en FuturaTecno. Las imágenes vienen incluidas en la API.
 */
@Service
public class ElitImportService {
    private static final Logger logger = LoggerFactory.getLogger(ElitImportService.class);
    private static final String NOMBRE_PROVEEDOR = "Elit";
    private static final String FUENTE = "ELIT";
    private static final int PAGINA = 100;          // máximo permitido por la API
    private static final int TOPE_PAGINAS = 200;     // tope de seguridad (200 x 100 = 20.000 items)
    private static final int MAX_IMAGENES = 3;       // principal + hasta 2 extra en la galería

    private final ElitApiClient elitApiClient;
    private final ProductoRepository productoRepository;
    private final MargenManualService margenManualService;
    private final VarianteRepository varianteRepository;
    private final ProveedorRepository proveedorRepository;
    private final ImagenRepository imagenRepository;
    private final CategoriaClasificadorService categoriaClasificadorService;

    // Caché simple de filtros (categorías/marcas) para los desplegables del panel.
    private Map<String, Object> filtrosCache;
    private Instant filtrosCacheTs;

    public ElitImportService(ElitApiClient elitApiClient,
                             ProductoRepository productoRepository,
                             MargenManualService margenManualService,
                             VarianteRepository varianteRepository,
                             ProveedorRepository proveedorRepository,
                             ImagenRepository imagenRepository,
                             CategoriaClasificadorService categoriaClasificadorService) {
        this.elitApiClient = elitApiClient;
        this.productoRepository = productoRepository;
        this.margenManualService = margenManualService;
        this.varianteRepository = varianteRepository;
        this.categoriaClasificadorService = categoriaClasificadorService;
        this.proveedorRepository = proveedorRepository;
        this.imagenRepository = imagenRepository;
    }

    public boolean estaConfigurado() {
        return elitApiClient.estaConfigurado();
    }

    /** Cuántos productos coinciden con el filtro (sin importar), más una muestra de nombres. */
    public Map<String, Object> previsualizar(String categoria, String marca, String store) {
        JsonNode resp = elitApiClient.consultarProductos(5, 1, categoria, marca, null, store);
        int total = resp.path("paginador").path("total").asInt(0);
        List<String> muestra = new ArrayList<>();
        for (JsonNode p : resp.path("resultado")) {
            muestra.add(p.path("nombre").asText(""));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", total);
        out.put("muestra", muestra);
        return out;
    }

    /** Lista de categorías y marcas disponibles (escanea el catálogo una vez y cachea 6 h). */
    public Map<String, Object> filtros() {
        if (filtrosCache != null && filtrosCacheTs != null
                && Duration.between(filtrosCacheTs, Instant.now()).toHours() < 6) {
            return filtrosCache;
        }
        TreeSet<String> categorias = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        TreeSet<String> marcas = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        // Elit pagina con offset 1-based (offset >= 1): registro inicial de cada página.
        int offset = 1, total = Integer.MAX_VALUE, paginas = 0;
        while (offset <= total && paginas < TOPE_PAGINAS) {
            JsonNode resp = elitApiClient.consultarProductos(PAGINA, offset, null, null, null, "all");
            total = resp.path("paginador").path("total").asInt(0);
            JsonNode arr = resp.path("resultado");
            if (!arr.isArray() || arr.isEmpty()) break;
            for (JsonNode p : arr) {
                String c = p.path("categoria").asText("");
                String m = p.path("marca").asText("");
                if (!c.isBlank()) categorias.add(c);
                if (!m.isBlank()) marcas.add(m);
            }
            offset += PAGINA;
            paginas++;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("categorias", new ArrayList<>(categorias));
        out.put("marcas", new ArrayList<>(marcas));
        filtrosCache = out;
        filtrosCacheTs = Instant.now();
        return out;
    }

    @Transactional
    public Map<String, Object> importar(String categoria, String marca, boolean soloConStock, String store, BigDecimal precioMinUsd) {
        return procesar(categoria, marca, soloConStock, store, precioMinUsd, false);
    }

    /** Sincroniza: solo actualiza precio/stock/imagen de los productos de Elit ya importados (no crea nuevos). */
    @Transactional
    public Map<String, Object> sincronizar() {
        return procesar(null, null, false, "all", null, true);
    }

    private Map<String, Object> procesar(String categoria, String marca, boolean soloConStock, String store,
                                         BigDecimal precioMinUsd, boolean soloExistentes) {
        // Una sola importación de Elit a la vez: dos en paralelo duplicaban productos (ver
        // ProductoRepository#findByProveedorIdAndCodigoExterno). El bloqueo se libera al terminar.
        if (!productoRepository.intentarBloqueoImportacion(81001L)) {
            throw new IllegalStateException("Ya hay una importación de Elit en curso. Esperá a que termine y volvé a intentar.");
        }
        if (!estaConfigurado()) {
            throw new IllegalStateException("La API de Elit no está configurada (faltan ELIT_USER_ID / ELIT_TOKEN).");
        }
        Proveedor proveedor = obtenerOcrearProveedor();

        // Elit pagina con offset 1-based (offset >= 1): registro inicial de cada página.
        int offset = 1, total = Integer.MAX_VALUE, paginas = 0;
        int creados = 0, actualizados = 0, salteadosSinStock = 0, salteadosPorPrecio = 0, desactivadosSinStock = 0;
        List<Long> vistos = new ArrayList<>();

        while (offset <= total && paginas < TOPE_PAGINAS) {
            JsonNode resp = elitApiClient.consultarProductos(PAGINA, offset, categoria, marca, null, store);
            total = resp.path("paginador").path("total").asInt(0);
            JsonNode arr = resp.path("resultado");
            if (!arr.isArray() || arr.isEmpty()) break;

            for (JsonNode prod : arr) {
                int stock = prod.path("stock_total").asInt(0);
                // La sync (soloExistentes) también exige stock: un artículo agotado sale de la tienda.
                if ((soloConStock || soloExistentes) && stock <= 0) {
                    salteadosSinStock++;
                    if (desactivarSinStock(proveedor, prod.path("id").asText(null))) desactivadosSinStock++;
                    continue;
                }
                BigDecimal costoUsd = costoUsdDe(prod);
                if (precioMinUsd != null && costoUsd.compareTo(precioMinUsd) < 0) {
                    salteadosPorPrecio++;
                    continue;
                }
                String estado = upsertProducto(proveedor, prod, stock, costoUsd, soloExistentes, vistos);
                if ("creado".equals(estado)) creados++;
                else if ("actualizado".equals(estado)) actualizados++;
            }
            offset += PAGINA;
            paginas++;
        }

        productoRepository.marcarVistos(vistos);

        String mensaje = soloExistentes
                ? String.format("Sincronización de Elit: %d productos actualizados, %d sacados de la tienda por quedarse sin stock.",
                        actualizados, desactivadosSinStock)
                : String.format("Importación de Elit completada: %d nuevos, %d actualizados, %d sin stock (%d sacados de la tienda), %d por debajo del precio mínimo.",
                        creados, actualizados, salteadosSinStock, desactivadosSinStock, salteadosPorPrecio);
        logger.info(mensaje);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("creados", creados);
        out.put("actualizados", actualizados);
        out.put("salteadosSinStock", salteadosSinStock);
        out.put("desactivadosSinStock", desactivadosSinStock);
        out.put("salteadosPorPrecio", salteadosPorPrecio);
        out.put("mensaje", mensaje);
        return out;
    }

    /**
     * Costo en USD del artículo de Elit SIN IVA: precio neto + impuesto interno (porcentaje sobre el neto).
     * Hasta el 2026-12-04 también se sumaba el IVA (era el {@code pvp_usd} de Elit, ej. 72,02 × (1 + 21% +
     * 10,5%) = 94,71), pero desde la V52 el catálogo es sin IVA y transferencia/MP lo suman: se cobraba dos
     * veces. El impuesto interno sí queda: no se descuenta como el IVA (2026-10-05: sin él, 39 monitores
     * quedaban un 8,7% abajo).
     */
    static BigDecimal costoUsdDe(JsonNode prod) {
        BigDecimal precio = dec(prod, "precio");
        BigDecimal interno = dec(prod, "impuesto_interno");
        return precio
                .multiply(BigDecimal.ONE.add(interno.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP)))
                .setScale(2, RoundingMode.HALF_UP);
    }

    /** Crea o actualiza el Producto + Variante a partir de un item de Elit. Devuelve "creado"/"actualizado"/"salteado". */
    private String upsertProducto(Proveedor proveedor, JsonNode prod, int stock, BigDecimal costoUsd,
                                  boolean soloExistentes, List<Long> vistos) {
        String codigoExterno = prod.path("id").asText(null);
        Producto existente = productoRepository
                .findByProveedorIdAndCodigoExterno(proveedor.getId(), codigoExterno).orElse(null);
        if (soloExistentes && existente == null) return "salteado";

        String marca = txt(prod, "marca");
        String nombre = txt(prod, "nombre");
        String modelo = modeloDesde(marca, nombre);

        BigDecimal precio = dec(prod, "precio");   // precio neto original (para precioOrigen)

        String categoria = txt(prod, "categoria");
        List<String> imagenes = imagenesDe(prod);
        String especificaciones = txt(prod, "descripcion");
        if (especificaciones == null) especificaciones = "";
        if (especificaciones.length() > 500) especificaciones = especificaciones.substring(0, 500);

        final String marcaF = marca != null ? marca : "—";
        final String modeloF = modelo != null ? modelo : (nombre != null ? nombre : "Producto " + codigoExterno);

        boolean nuevo = existente == null;
        Producto producto = existente != null ? existente : new Producto();
        if (nuevo) {
            producto.setProveedor(proveedor);
            producto.setCodigoExterno(codigoExterno);
            producto.setFuente(FUENTE);
        }
        producto.setMarca(marcaF);
        producto.setModelo(modeloF);
        producto.setCategoria(categoria);
        if (producto.getCategoriaId() == null) {
            producto.setCategoriaId(categoriaClasificadorService.clasificar(producto, categoria));
        }
        if (!imagenes.isEmpty()) producto.setImagenUrl(imagenes.get(0));
        producto.setActivo(true);
        // Si el mayorista le cambió el código interno, el producto nace de nuevo: el margen que
        // se le había puesto a mano vuelve desde la memoria en vez de perderse (V41).
        margenManualService.aplicar(producto);
        producto = productoRepository.save(producto);
        // Visto en el feed, haya cambiado de precio o no: esta es la señal que usa Depurar catálogo
        // para saber si el mayorista lo sigue teniendo. No se escribe acá para no pisar updatedAt;
        // se junta y se marca en masa al final (ver marcarVistos).
        vistos.add(producto.getId());
        sincronizarGaleria(producto, imagenes);

        // Una sola variante por producto importado de Elit.
        Variante variante = (producto.getVariantes() != null && !producto.getVariantes().isEmpty())
                ? producto.getVariantes().get(0)
                : varianteRepository.findByProductoId(producto.getId()).stream().findFirst().orElse(null);
        if (variante == null) {
            variante = new Variante();
            variante.setProducto(producto);
        }
        variante.setEspecificaciones(especificaciones);
        variante.setCostoUsd(costoUsd);
        variante.setMonedaOrigen("USD");
        variante.setPrecioOrigen(precio);
        variante.setStock(Math.max(stock, 0));
        variante.setActivo(true);
        varianteRepository.save(variante);

        return nuevo ? "creado" : "actualizado";
    }

    private Proveedor obtenerOcrearProveedor() {
        return proveedorRepository.findByNombreIgnoreCase(NOMBRE_PROVEEDOR)
                .map(p -> {
                    if (!Boolean.TRUE.equals(p.getActivo())) { p.setActivo(true); proveedorRepository.save(p); }
                    return p;
                })
                .orElseGet(() -> {
                    Proveedor p = new Proveedor();
                    p.setNombre(NOMBRE_PROVEEDOR);
                    p.setMargenPorcentaje(new BigDecimal("15"));   // editable desde Proveedores
                    p.setFletePorcentaje(BigDecimal.ZERO);
                    p.setActivo(true);
                    return proveedorRepository.save(p);
                });
    }

    /** Quita la marca del comienzo del nombre para no duplicarla (marca se muestra aparte). */
    private String modeloDesde(String marca, String nombre) {
        if (nombre == null) return null;
        String n = nombre.trim();
        if (marca != null && n.toLowerCase().startsWith(marca.toLowerCase())) {
            String resto = n.substring(marca.length()).trim();
            if (!resto.isEmpty()) return resto;
        }
        return n;
    }

    /** Hasta {@value #MAX_IMAGENES} URLs no vacías del array "imagenes" de Elit, en orden. */
    private List<String> imagenesDe(JsonNode prod) {
        List<String> urls = new ArrayList<>();
        for (JsonNode img : prod.path("imagenes")) {
            String u = img.asText("");
            if (!u.isBlank()) urls.add(u);
            if (urls.size() >= MAX_IMAGENES) break;
        }
        return urls;
    }

    /**
     * Guarda la 2ª y 3ª imagen del producto en la tabla "imagenes" (la 1ª ya quedó en
     * Producto.imagenUrl). Se reemplazan por completo en cada sync para no acumular duplicados.
     */
    private void sincronizarGaleria(Producto producto, List<String> imagenes) {
        // Las fotos cargadas a mano en Admin → Imágenes no se tocan (V46).
        imagenRepository.deleteAll(imagenRepository.findByProductoIdAndActivoOrderByOrden(producto.getId(), true).stream()
                .filter(i -> !Boolean.TRUE.equals(i.getManual())).toList());
        for (int i = 1; i < imagenes.size(); i++) {
            Imagen img = new Imagen();
            img.setProducto(producto);
            img.setUrl(imagenes.get(i));
            img.setOrden(i);
            img.setActivo(true);
            imagenRepository.save(img);
        }
    }

    private String txt(JsonNode node, String field) {
        String v = node.path(field).asText(null);
        return (v == null || v.isBlank()) ? null : v.trim();
    }

    private static BigDecimal dec(JsonNode node, String field) {
        JsonNode n = node.path(field);
        return n.isNumber() ? n.decimalValue() : BigDecimal.ZERO;
    }

    /**
     * Saca de la tienda (soft delete) el producto de este mayorista que se quedó sin stock. Antes la
     * sync diaria lo actualizaba igual y quedaba publicado con stock 0 y marcado como visto, así que
     * ni Depurar catálogo lo sacaba (2026-10-07: 513 de 1.518 de Elit). Si vuelve a tener stock, la
     * sync lo reactiva: es la misma fila, con foto, categoría, margen y medidas intactos.
     */
    private boolean desactivarSinStock(Proveedor proveedor, String codigoExterno) {
        if (codigoExterno == null) return false;
        return productoRepository.findByProveedorIdAndCodigoExterno(proveedor.getId(), codigoExterno)
                .filter(p -> Boolean.TRUE.equals(p.getActivo()))
                .map(p -> { p.setActivo(false); productoRepository.save(p); return true; })
                .orElse(false);
    }
}
