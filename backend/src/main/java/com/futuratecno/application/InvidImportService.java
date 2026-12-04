package com.futuratecno.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.futuratecno.domain.Producto;
import com.futuratecno.domain.Proveedor;
import com.futuratecno.domain.Variante;
import com.futuratecno.infrastructure.ProductoRepository;
import com.futuratecno.infrastructure.ProveedorRepository;
import com.futuratecno.infrastructure.VarianteRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * Importa el catálogo de Invid a FuturaTecno usando {@link InvidApiClient}.
 * Cada artículo -> un Producto + una Variante (1:1), deduplicando por el ID de Invid (codigo_externo,
 * fuente "INVID"). Precios en ARS (FINAL_PRICE = precio + IVA + imp. internos) convertidos a USD con la
 * cotización de venta del dólar blue. El margen y flete los pone el proveedor "Invid" en FuturaTecno.
 */
@Service
public class InvidImportService {
    private static final Logger logger = LoggerFactory.getLogger(InvidImportService.class);
    private static final String NOMBRE_PROVEEDOR = "Invid";
    private static final String FUENTE = "INVID";

    private final InvidApiClient invidApiClient;
    private final ProductoRepository productoRepository;
    private final MargenManualService margenManualService;
    private final VarianteRepository varianteRepository;
    private final ProveedorRepository proveedorRepository;
    private final CotizacionService cotizacionService;
    private final CategoriaClasificadorService categoriaClasificadorService;

    public InvidImportService(InvidApiClient invidApiClient,
                              ProductoRepository productoRepository,
                              MargenManualService margenManualService,
                              VarianteRepository varianteRepository,
                              ProveedorRepository proveedorRepository,
                              CotizacionService cotizacionService,
                              CategoriaClasificadorService categoriaClasificadorService) {
        this.invidApiClient = invidApiClient;
        this.productoRepository = productoRepository;
        this.margenManualService = margenManualService;
        this.varianteRepository = varianteRepository;
        this.proveedorRepository = proveedorRepository;
        this.cotizacionService = cotizacionService;
        this.categoriaClasificadorService = categoriaClasificadorService;
    }

    public boolean estaConfigurado() {
        return invidApiClient.estaConfigurado();
    }

    public Map<String, Object> filtros() {
        // El formulario importa con stock por defecto; usar la misma caché evita una segunda
        // recorrida completa si primero se cargan las opciones y luego se previsualiza/importa.
        List<JsonNode> arts = invidApiClient.obtenerArticulos(true);
        TreeSet<String> categorias = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        TreeSet<String> marcas = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (JsonNode a : arts) {
            String c = txt(a, "CATEGORY");
            String m = txt(a, "BRAND");
            if (c != null) categorias.add(c);
            if (m != null) marcas.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("categorias", new ArrayList<>(categorias));
        out.put("marcas", new ArrayList<>(marcas));
        return out;
    }

    public Map<String, Object> previsualizar(String categoria, String marca, boolean soloConStock, BigDecimal precioMinUsd) {
        List<JsonNode> arts = invidApiClient.obtenerArticulos(soloConStock);
        BigDecimal cotizacion = cotizacionService.obtenerCotizacionUsdArs();
        int total = 0;
        List<String> muestra = new ArrayList<>();
        for (JsonNode a : arts) {
            if (!coincide(a, categoria, marca)) continue;
            BigDecimal precio = parsePrecio(txt(a, "FINAL_PRICE"));
            if (precio.signum() <= 0) continue;
            if (precioMinUsd != null && costoUsdInvid(a, precio, cotizacion).compareTo(precioMinUsd) < 0) continue;
            total++;
            if (muestra.size() < 5) muestra.add(txt(a, "TITLE"));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", total);
        out.put("muestra", muestra);
        return out;
    }

    @Transactional
    public Map<String, Object> importar(String categoria, String marca, boolean soloConStock, BigDecimal precioMinUsd) {
        return procesar(categoria, marca, soloConStock, precioMinUsd, false);
    }

    /** Sincroniza: solo actualiza precio/stock/imagen de los productos de Invid ya importados (no crea nuevos). */
    @Transactional
    public Map<String, Object> sincronizar() {
        return procesar(null, null, false, null, true);
    }

    private Map<String, Object> procesar(String categoria, String marca, boolean soloConStock,
                                         BigDecimal precioMinUsd, boolean soloExistentes) {
        // Una sola importación de Invid a la vez: dos en paralelo duplicaban productos (ver
        // ProductoRepository#findByProveedorIdAndCodigoExterno). El bloqueo se libera al terminar.
        if (!productoRepository.intentarBloqueoImportacion(81002L)) {
            throw new IllegalStateException("Ya hay una importación de Invid en curso. Esperá a que termine y volvé a intentar.");
        }
        if (!estaConfigurado()) {
            throw new IllegalStateException("La API de Invid no está configurada (faltan INVID_BASE_URL / INVID_USERNAME / INVID_PASSWORD).");
        }
        List<JsonNode> arts = invidApiClient.obtenerArticulos(soloConStock);
        Proveedor proveedor = obtenerOcrearProveedor();
        BigDecimal cotizacion = cotizacionService.obtenerCotizacionUsdArs();

        int creados = 0, actualizados = 0, salteadosSinStock = 0, salteadosSinPrecio = 0, salteadosPorPrecio = 0, desactivadosSinStock = 0;
        List<Long> vistos = new ArrayList<>();

        for (JsonNode art : arts) {
            if (!coincide(art, categoria, marca)) continue;

            BigDecimal precioOrigen = parsePrecio(txt(art, "FINAL_PRICE"));
            if (precioOrigen.signum() <= 0) { salteadosSinPrecio++; continue; }

            Integer stock = stock(art);
            // Stock desconocido (null) no saca nada: solo un "sin stock" explícito.
            if ((soloConStock || soloExistentes) && stock != null && stock <= 0) {
                salteadosSinStock++;
                if (desactivarSinStock(proveedor, txt(art, "ID"))) desactivadosSinStock++;
                continue;
            }

            if (precioMinUsd != null && costoUsdInvid(art, precioOrigen, cotizacion).compareTo(precioMinUsd) < 0) {
                salteadosPorPrecio++;
                continue;
            }

            String estado = upsert(proveedor, art, precioOrigen, stock, cotizacion, soloExistentes, vistos);
            if ("creado".equals(estado)) creados++;
            else if ("actualizado".equals(estado)) actualizados++;
        }

        productoRepository.marcarVistos(vistos);

        String mensaje = soloExistentes
                ? String.format("Sincronización de Invid: %d productos actualizados, %d sacados de la tienda por quedarse sin stock.",
                        actualizados, desactivadosSinStock)
                : String.format("Importación de Invid completada: %d nuevos, %d actualizados, %d sin stock (%d sacados de la tienda), %d sin precio, %d por debajo del precio mínimo.",
                        creados, actualizados, salteadosSinStock, desactivadosSinStock, salteadosSinPrecio, salteadosPorPrecio);
        logger.info(mensaje);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("creados", creados);
        out.put("actualizados", actualizados);
        out.put("salteadosSinStock", salteadosSinStock);
        out.put("desactivadosSinStock", desactivadosSinStock);
        out.put("salteadosSinPrecio", salteadosSinPrecio);
        out.put("salteadosPorPrecio", salteadosPorPrecio);
        out.put("mensaje", mensaje);
        return out;
    }

    /** Costo en USD del artículo de Invid (convierte ARS con la cotización; si ya es USD lo deja). */
    /**
     * IVA que se le saca a FINAL_PRICE (2026-12-04, pedido del usuario: desde la V52 el catálogo es SIN IVA
     * y transferencia/MP lo suman, así que un costo con IVA lo cobraba dos veces). Invid no informa la
     * alícuota por artículo, y casi todo su catálogo es informática (10,5%). Se usa 10,5% para todos a
     * propósito: en un artículo de 21% el costo queda un poco arriba, nunca por debajo del real.
     * Los impuestos internos quedan en el costo: no se descuentan como el IVA.
     */
    static final BigDecimal IVA_INVID = new BigDecimal("10.5");

    static BigDecimal costoUsdInvid(JsonNode art, BigDecimal precioOrigen, BigDecimal cotizacion) {
        String moneda = txt(art, "CURRENCY");
        boolean esUsd = moneda != null && moneda.toUpperCase().contains("USD");
        BigDecimal sinIva = precioOrigen.divide(BigDecimal.ONE.add(IVA_INVID.movePointLeft(2)), 6, RoundingMode.HALF_UP);
        return esUsd ? sinIva.setScale(2, RoundingMode.HALF_UP)
                     : sinIva.divide(cotizacion, 2, RoundingMode.HALF_UP);
    }

    private String upsert(Proveedor proveedor, JsonNode art, BigDecimal precioArs, Integer stock,
                          BigDecimal cotizacion, boolean soloExistentes, List<Long> vistos) {
        String codigoExterno = txt(art, "ID");
        Producto existente = productoRepository
                .findByProveedorIdAndCodigoExterno(proveedor.getId(), codigoExterno).orElse(null);
        if (soloExistentes && existente == null) return "salteado";

        String marca = txt(art, "BRAND");
        String titulo = txt(art, "TITLE");
        String modelo = modeloDesde(marca, titulo);
        String categoria = txt(art, "CATEGORY");
        String imagen = txt(art, "IMAGE_URL");
        String especificaciones = txt(art, "DESCRIPTION");
        if (especificaciones == null) especificaciones = txt(art, "LONG_DESCRIPTION");
        especificaciones = DescripcionProductoSanitizer.limpiar(especificaciones);
        if (especificaciones.length() > 500) especificaciones = especificaciones.substring(0, 500);

        String moneda = txt(art, "CURRENCY");
        boolean esUsd = moneda != null && moneda.toUpperCase().contains("USD");
        BigDecimal costoUsd = costoUsdInvid(art, precioArs, cotizacion);

        final String marcaF = marca != null ? marca : "—";
        final String modeloF = modelo != null ? modelo : (titulo != null ? titulo : "Producto " + codigoExterno);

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
            producto.setCategoriaId(categoriaClasificadorService.clasificar(producto, categoria, categoriaPadreDe(art)));
        }
        if (imagen != null) producto.setImagenUrl(imagen);
        completarMedidas(producto, art);
        producto.setActivo(true);
        // Si el mayorista le cambió el código interno, el producto nace de nuevo: el margen que
        // se le había puesto a mano vuelve desde la memoria en vez de perderse (V41).
        margenManualService.aplicar(producto);
        producto = productoRepository.save(producto);
        // Visto en el feed, haya cambiado de precio o no: es la señal que usa Depurar catálogo para
        // saber si el mayorista lo sigue teniendo. Se marca en masa al final para no pisar updatedAt.
        vistos.add(producto.getId());

        Variante variante = (producto.getVariantes() != null && !producto.getVariantes().isEmpty())
                ? producto.getVariantes().get(0)
                : varianteRepository.findByProductoId(producto.getId()).stream().findFirst().orElse(null);
        if (variante == null) {
            variante = new Variante();
            variante.setProducto(producto);
        }
        variante.setEspecificaciones(especificaciones);
        variante.setCostoUsd(costoUsd);
        variante.setMonedaOrigen(esUsd ? "USD" : "ARS");
        variante.setPrecioOrigen(precioArs);
        variante.setStock(stock != null ? Math.max(stock, 0) : 0);
        variante.setActivo(true);
        varianteRepository.save(variante);

        return nuevo ? "creado" : "actualizado";
    }

    private boolean coincide(JsonNode art, String categoria, String marca) {
        if (categoria != null && !categoria.isBlank()) {
            String c = txt(art, "CATEGORY");
            if (c == null || !c.equalsIgnoreCase(categoria.trim())) return false;
        }
        if (marca != null && !marca.isBlank()) {
            String m = txt(art, "BRAND");
            if (m == null || !m.equalsIgnoreCase(marca.trim())) return false;
        }
        return true;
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

    private String modeloDesde(String marca, String titulo) {
        if (titulo == null) return null;
        String t = titulo.trim();
        if (marca != null && t.toLowerCase().startsWith(marca.toLowerCase())) {
            String resto = t.substring(marca.length()).trim();
            if (!resto.isEmpty()) return resto;
        }
        return t;
    }

    /** Parsea un precio que puede venir en formato US (1234.56) o AR (1.234,56). */
    private BigDecimal parsePrecio(String s) {
        if (s == null) return BigDecimal.ZERO;
        String t = s.trim().replaceAll("[^0-9.,]", "");
        if (t.isEmpty()) return BigDecimal.ZERO;
        boolean hasComma = t.contains(","), hasDot = t.contains(".");
        if (hasComma && hasDot) {
            if (t.lastIndexOf(',') > t.lastIndexOf('.')) {
                t = t.replace(".", "").replace(",", ".");   // AR: . miles, , decimal
            } else {
                t = t.replace(",", "");                      // US: , miles, . decimal
            }
        } else if (hasComma) {
            t = t.replace(",", ".");
        }
        try {
            return new BigDecimal(t);
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    private static String txt(JsonNode node, String field) {
        String v = node.path(field).asText(null);
        return (v == null || v.isBlank() || "null".equalsIgnoreCase(v)) ? null : v.trim();
    }

    /**
     * Nombre de la categoría padre que Invid ya informa en CATEGORIES[].PARENT.NAME (la entrada
     * marcada IS_PRIMARY, o la primera si ninguna lo está). Null si el artículo no tiene padre
     * (categoría de primer nivel) o no trae el array.
     */
    private String categoriaPadreDe(JsonNode art) {
        JsonNode categorias = art.path("CATEGORIES");
        if (!categorias.isArray() || categorias.isEmpty()) return null;
        JsonNode elegida = null;
        for (JsonNode c : categorias) {
            if (c.path("IS_PRIMARY").asBoolean(false)) { elegida = c; break; }
        }
        if (elegida == null) elegida = categorias.get(0);
        return txt(elegida.path("PARENT"), "NAME");
    }

    /**
     * Invid no informa cantidades: la API manda {@code STOCK_STATUS} ("Disponible", "Stock bajo",
     * "Menos de 10 unidades"…) y ningún campo {@code STOCK}. Leer solo {@code STOCK} dejaba todo el
     * catálogo de Invid con stock 0. El número es una aproximación para el admin (la tienda no
     * muestra stock); si algún día mandan la cantidad, se usa esa. Estado desconocido = null.
     */
    static Integer stock(JsonNode art) {
        JsonNode cantidad = art.path("STOCK");
        if (cantidad.isNumber()) return cantidad.asInt();
        if (cantidad.isTextual() && cantidad.asText().trim().matches("-?\\d+")) return Integer.parseInt(cantidad.asText().trim());
        String estado = art.path("STOCK_STATUS").asText("").trim().toLowerCase(Locale.ROOT);
        if (estado.isEmpty()) return null;
        if (estado.contains("sin stock") || estado.contains("agotado") || estado.contains("no disponible")) return 0;
        if (estado.contains("menos de")) return 5;
        if (estado.contains("bajo")) return 2;
        if (estado.contains("disponible")) return 10;
        return null;
    }

    /**
     * Invid manda peso y medidas reales de cada artículo (a diferencia de Elit). Se usan para cotizar
     * el envío en lugar del default de la categoría, pero SOLO si el producto no tiene ninguna de las
     * cuatro cargada: lo que el admin escribió a mano en Admin → Productos nunca se pisa.
     */
    private void completarMedidas(Producto producto, JsonNode art) {
        if (producto.getPesoGramos() != null || producto.getAltoCm() != null
                || producto.getAnchoCm() != null || producto.getLargoCm() != null) return;
        int[] m = medidas(art);
        if (m == null) return;
        producto.setPesoGramos(m[0]);
        producto.setAltoCm(m[1]);
        producto.setAnchoCm(m[2]);
        producto.setLargoCm(m[3]);
    }

    /**
     * {gramos, alto, ancho, largo} desde WEIGHT/HEIGHT/WIDTH/LENGTH, o null si falta alguno o no es
     * creíble. Redondea hacia arriba: para el envío conviene pasarse un poco que quedarse corto.
     */
    static int[] medidas(JsonNode art) {
        BigDecimal peso = decimal(art.path("WEIGHT"));
        BigDecimal alto = decimal(art.path("HEIGHT"));
        BigDecimal ancho = decimal(art.path("WIDTH"));
        BigDecimal largo = decimal(art.path("LENGTH"));
        if (peso == null || alto == null || ancho == null || largo == null) return null;

        String unidadPeso = art.path("WEIGHT_UNIT").asText("kg").trim().toLowerCase(Locale.ROOT);
        BigDecimal gramos = unidadPeso.startsWith("g") ? peso : peso.multiply(BigDecimal.valueOf(1000));
        String unidadMedida = art.path("DIMENSIONS_UNIT").asText("cm").trim().toLowerCase(Locale.ROOT);
        BigDecimal porCm = switch (unidadMedida) {
            case "mm" -> new BigDecimal("0.1");
            case "m" -> BigDecimal.valueOf(100);
            default -> BigDecimal.ONE;
        };
        int[] m = {
                gramos.setScale(0, RoundingMode.CEILING).intValueExact(),
                alto.multiply(porCm).setScale(0, RoundingMode.CEILING).intValueExact(),
                ancho.multiply(porCm).setScale(0, RoundingMode.CEILING).intValueExact(),
                largo.multiply(porCm).setScale(0, RoundingMode.CEILING).intValueExact()};
        if (m[0] <= 0 || m[0] > 200_000) return null;
        for (int i = 1; i < 4; i++) if (m[i] <= 0 || m[i] > 300) return null;
        return m;
    }

    private static BigDecimal decimal(JsonNode n) {
        if (n.isNumber()) return n.decimalValue();
        String t = n.asText("").trim().replace(',', '.');
        if (t.isEmpty()) return null;
        try { return new BigDecimal(t); } catch (NumberFormatException e) { return null; }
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
