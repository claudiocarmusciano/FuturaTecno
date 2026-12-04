package com.futuratecno.application;

import com.futuratecno.api.dto.ArticuloJsonDTO;
import com.futuratecno.api.dto.CargaJsonResponse;
import com.futuratecno.api.dto.CategoriaNombresDTO;
import com.futuratecno.domain.Imagen;
import com.futuratecno.domain.Producto;
import com.futuratecno.domain.Proveedor;
import com.futuratecno.domain.Variante;
import com.futuratecno.infrastructure.ImagenRepository;
import com.futuratecno.infrastructure.ProductoRepository;
import com.futuratecno.infrastructure.ProveedorRepository;
import com.futuratecno.infrastructure.VarianteRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.futuratecno.application.IdentidadProductoService.Resolucion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Carga manual de productos a partir de un JSON (sección admin "Cargar artículos por JSON").
 * Emula el guardado del parsing pero además: carga imágenes (galería) e intenta clasificar la
 * categoría automáticamente. Precio siempre en USD ({@code precio_usd}).
 *
 * <p>Qué producto es cada artículo lo decide la identidad (V42, {@link IdentidadProductoService}),
 * no el nombre: el mismo teléfono redactado distinto actualiza el mismo producto, y variantes
 * distintas (64GB/128GB, 4GB/8GB de RAM, G04/G04s) nunca se pisan. Lo dudoso queda "revision" en
 * la respuesta, sin crear ni actualizar nada.
 */
@Service
public class CargaJsonService {
    private static final Logger logger = LoggerFactory.getLogger(CargaJsonService.class);
    private static final String FUENTE = "JSON";
    // Orden preferido de las specs para armar el texto de la variante.
    private static final String[] CLAVES_SPEC = {
            "procesador", "ram", "almacenamiento", "pantalla", "gpu", "sistema_operativo", "otros"
    };

    private final ImagenManualService imagenManualService;
    private final DescripcionManualService descripcionManualService;
    private final AtributosManualService atributosManualService;
    private final MargenManualService margenManualService;
    private final ProductoRepository productoRepository;
    private final VarianteRepository varianteRepository;
    private final ProveedorRepository proveedorRepository;
    private final ImagenRepository imagenRepository;
    private final CategoriaClasificadorService categoriaClasificadorService;
    private final CategoriaService categoriaService;
    private final ImageUrlValidatorService imageUrlValidatorService;
    private final IdentidadProductoService identidad;
    private final JdbcTemplate jdbc;

    public CargaJsonService(ImagenManualService imagenManualService,
                            DescripcionManualService descripcionManualService,
                            AtributosManualService atributosManualService,
                            MargenManualService margenManualService,
                            ProductoRepository productoRepository,
                            VarianteRepository varianteRepository,
                            ProveedorRepository proveedorRepository,
                            ImagenRepository imagenRepository,
                            CategoriaClasificadorService categoriaClasificadorService,
                            CategoriaService categoriaService,
                            ImageUrlValidatorService imageUrlValidatorService,
                            IdentidadProductoService identidad,
                            JdbcTemplate jdbc) {
        this.imagenManualService = imagenManualService;
        this.descripcionManualService = descripcionManualService;
        this.atributosManualService = atributosManualService;
        this.margenManualService = margenManualService;
        this.productoRepository = productoRepository;
        this.varianteRepository = varianteRepository;
        this.proveedorRepository = proveedorRepository;
        this.imagenRepository = imagenRepository;
        this.categoriaClasificadorService = categoriaClasificadorService;
        this.categoriaService = categoriaService;
        this.imageUrlValidatorService = imageUrlValidatorService;
        this.identidad = identidad;
        this.jdbc = jdbc;
    }

    @Transactional
    public CargaJsonResponse cargar(Long proveedorId, List<ArticuloJsonDTO> articulos) {
        return cargar(proveedorId, articulos, List.of());
    }

    /** Reemplazo explícito y acotado: todo el lote o nada; conserva los registros históricos. */
    @Transactional
    public CargaJsonResponse cargar(Long proveedorId, List<ArticuloJsonDTO> articulos, List<Long> reemplazarIds) {
        var excluidos = new LinkedHashSet<Long>();
        if (reemplazarIds != null) {
            if (reemplazarIds.size() > 50 || reemplazarIds.stream().anyMatch(id -> id == null || id <= 0))
                throw new IllegalArgumentException("IDs de reemplazo inválidos (máximo 50).");
            excluidos.addAll(reemplazarIds);
        }
        boolean reemplazo = !excluidos.isEmpty();
        Proveedor proveedor = proveedorRepository.findById(proveedorId)
                .orElseThrow(() -> new IllegalArgumentException("Proveedor no encontrado: " + proveedorId));
        if (proveedor.esPropio())
            throw new IllegalArgumentException("El stock del local se carga a mano en Admin → Stock del local, no por listado.");

        CargaJsonResponse res = new CargaJsonResponse();
        int creados = 0, actualizados = 0, omitidos = 0, sinCategoria = 0, revision = 0, ocultos = 0;
        List<ArticuloJsonDTO> lista = articulos != null ? articulos : List.of();

        // 1) Resolver la identidad de todo el lote antes de tocar la base.
        List<Resolucion> resoluciones = new ArrayList<>();
        List<String> modelos = new ArrayList<>();
        List<List<String>> nombresPrevios = new ArrayList<>();
        for (ArticuloJsonDTO art : lista) {
            String marca = limpiar(art.getMarca());
            String corto = derivarModelo(art, marca), modelo = corto;
            List<String> previos = new ArrayList<>();
            Resolucion r = null;
            if (marca != null && modelo != null) {
                r = identidad.resolver(marca, modelo, especificacionesParaIdentidad(art, modelo), limpiar(art.getCategoria()));
                // Lo que no es teléfono se identifica por el NOMBRE, y la IA suele dejar la RAM y el
                // disco solo en la ficha: "HP 250 G10 i7-1355U" de 8/256 y de 16/1TB eran el mismo
                // artículo, y del segundo en adelante iban a revisión (70 notebooks el 2026-09-26).
                // Lo mismo con la placa de video: la MSI Raider 16 Max 32GB/1TB viene con RTX 5070 Ti,
                // 5080 y 5090 a precios distintos, y sin la placa en el nombre eran un solo artículo.
                if (!r.esTelefono()) {
                    String conCapacidades = (modelo + " " + capacidadesFaltantes(modelo, art.getEspecificaciones())).strip();
                    String gpu = gpuFaltante(conCapacidades, art.getEspecificaciones());
                    String completo = (conCapacidades + " " + gpu).strip();
                    // La IA a veces ya escribe la placa en el nombre ("… 16GB 512GB RTX 5060") y
                    // antes no la escribía: el mismo artículo pudo crearse con el nombre sin la placa.
                    String sinPlaca = antesDeLaPlaca(completo);
                    if (sinPlaca != null && !sinPlaca.equals(completo)) previos.add(sinPlaca);
                    if (!completo.equals(modelo)) {
                        // Nombres con los que este artículo pudo haberse creado antes: sin nada
                        // agregado, o con RAM y disco pero sin la placa (así se cargó hasta el 26/9).
                        if (!previos.contains(corto)) previos.add(corto);
                        if (!conCapacidades.equals(corto) && !conCapacidades.equals(completo) && !previos.contains(conCapacidades)) previos.add(conCapacidades);
                        modelo = completo;
                        r = identidad.resolver(marca, modelo, especificacionesParaIdentidad(art, modelo), limpiar(art.getCategoria()));
                    }
                }
            }
            modelos.add(modelo);
            nombresPrevios.add(previos);
            resoluciones.add(r);
        }

        // 2) Bloquear las familias del lote, siempre en el mismo orden. Con esto, dos cargas
        // simultáneas del mismo artículo no pueden consultar las dos "no existe" y crear dos filas:
        // la segunda espera a que la primera confirme y después la encuentra. El orden fijo evita
        // que dos lotes con los mismos artículos en otro orden se traben entre sí. El índice único
        // de la V42 queda como red de seguridad.
        bloquearFamilias(proveedorId, resoluciones);
        List<Producto> anteriores = new ArrayList<>();
        if (reemplazo) {
            if (lista.isEmpty() || resoluciones.stream().anyMatch(r -> r == null || !r.resuelta())
                    || lista.stream().anyMatch(a -> a.getImagenes() != null && !a.getImagenes().isEmpty()))
                throw new IllegalArgumentException("Reemplazo requiere identidades resueltas e imágenes vacías.");
            var claves = resoluciones.stream().map(Resolucion::clave).collect(java.util.stream.Collectors.toSet());
            if (claves.size() != lista.size()) throw new IllegalArgumentException("Variantes duplicadas en el reemplazo.");
            var familias = resoluciones.stream().map(Resolucion::familia).collect(java.util.stream.Collectors.toSet());
            String placeholders = String.join(",", java.util.Collections.nCopies(excluidos.size(), "?"));
            jdbc.queryForList("SELECT id FROM productos WHERE id IN (" + placeholders + ") ORDER BY id FOR UPDATE",
                    Long.class, excluidos.toArray());
            anteriores = productoRepository.findAllById(excluidos);
            if (anteriores.size() != excluidos.size()) throw new IllegalArgumentException("No existen todos los productos a reemplazar.");
            for (Producto anterior : anteriores) {
                if (anterior.getProveedor() == null || !proveedorId.equals(anterior.getProveedor().getId())
                        || anterior.getCodigoExterno() != null || !"JSON".equals(anterior.getFuente()))
                    throw new IllegalArgumentException("El reemplazo solo admite productos JSON del mismo proveedor.");
                String specs = varianteRepository.findByProductoIdAndActivo(anterior.getId(), true).stream()
                        .min(Comparator.comparing(Variante::getId)).map(Variante::getEspecificaciones).orElse(null);
                Resolucion previa = resolucionGuardada(anterior, specs);
                if (!familias.contains(previa.familia()) || claves.contains(previa.clave()))
                    throw new IllegalArgumentException("El producto " + anterior.getId() + " no es un agrupado de las familias del lote.");
            }
        }

        // Cozzo manda el mismo artículo en varias listas con precios distintos: vale el más alto
        // (pedido del usuario). Se elige antes del recorrido, así la fila más barata ni se mira.
        boolean cozzo = ReglasCozzo.aplica(proveedor);
        Map<String, Integer> masCaro = new HashMap<>();
        if (cozzo) {
            for (int i = 0; i < lista.size(); i++) {
                Resolucion r = resoluciones.get(i);
                BigDecimal p = lista.get(i).getPrecioUsd();
                if (r == null || !r.resuelta() || p == null) continue;
                Integer previo = masCaro.get(r.clave());
                if (previo == null || p.compareTo(lista.get(previo).getPrecioUsd()) > 0) masCaro.put(r.clave(), i);
            }
        }

        Map<String, Integer> vistasEnLote = new HashMap<>();
        Map<Long, Resolucion> cacheGuardadas = new HashMap<>();
        Map<String, List<Producto>> cacheMarcas = new HashMap<>();

        for (int i = 0; i < lista.size(); i++) {
            ArticuloJsonDTO art = lista.get(i);
            String marca = limpiar(art.getMarca());
            String modelo = modelos.get(i);
            BigDecimal precio = art.getPrecioUsd();

            if (marca == null || modelo == null || precio == null || precio.signum() <= 0) {
                omitidos++;
                res.getItems().add(new CargaJsonResponse.Item(
                        etiqueta(marca, modelo, art), "omitido", null,
                        "Falta marca, modelo o precio_usd válido."));
                continue;
            }
            if (sinCajaOCajaDanada(art, modelo)) { ocultos++; continue; }
            String excluido = ExclusionesCarga.motivo(marca, modelo, art.getModeloExacto(), art.getListado(), art.getCategoria());
            if (excluido != null) {
                omitidos++;
                res.getItems().add(new CargaJsonResponse.Item(etiqueta(marca, modelo, art), "omitido", null, excluido));
                continue;
            }

            Resolucion r = resoluciones.get(i);
            if (cozzo) {
                String motivo = ReglasCozzo.motivo(modelo, art.getModeloExacto(), precio);
                Integer elegido = r.resuelta() ? masCaro.get(r.clave()) : null;
                if (motivo == null && elegido != null && elegido != i)
                    motivo = "Cozzo: el mismo artículo viene más caro en la fila " + (elegido + 1) + ", y vale el precio más alto.";
                if (motivo != null) {
                    omitidos++;
                    res.getItems().add(new CargaJsonResponse.Item(etiqueta(marca, modelo, art), "omitido", null, motivo));
                    continue;
                }
            }
            Decision decision;
            Integer filaPrevia = r.resuelta() ? vistasEnLote.putIfAbsent(r.clave(), i + 1) : null;
            if (filaPrevia != null) {
                decision = Decision.revision(List.of("El mismo artículo ya aparece en la fila " + filaPrevia
                        + " de esta carga: no se actualiza dos veces con precios que pueden ser distintos."), List.of());
            } else {
                decision = decidir(identidad, r, candidatos(proveedorId, marca, modelo, r, cacheGuardadas, cacheMarcas).stream()
                        .filter(c -> !excluidos.contains(c.producto().getId())).toList());
            }

            // Transición: el artículo pudo haberse creado antes con el nombre corto (sin RAM ni disco).
            // Si hay exactamente uno activo de este proveedor con ese nombre Y la misma RAM y disco en
            // la ficha, es este mismo: se actualiza y se le completa el nombre, en vez de publicarlo
            // dos veces. Si la ficha no coincide es otra variante, y la nueva se crea aparte.
            boolean completarNombre = false;
            if (decision.accion() == Accion.CREAR && !nombresPrevios.get(i).isEmpty()) {
                Optional<Producto> previo = conNombreCorto(proveedorId, marca, nombresPrevios.get(i), art.getEspecificaciones());
                if (previo.isPresent() && !excluidos.contains(previo.get().getId())) {
                    decision = new Decision(Accion.ACTUALIZAR, previo.get(), List.of(), List.of());
                    completarNombre = true;
                }
            }

            // El mismo artículo publicado con el color en castellano ("MacBook Air … Plateado") y que
            // ahora llega en inglés ("… Silver"): lo que no es teléfono se reconoce por el nombre, así
            // que sin esto nacía un duplicado. Se adopta si es uno solo, y abajo se le pasa el nombre.
            if (decision.accion() == Accion.CREAR && !reemplazo) {
                Optional<Producto> mismo = mismoConElColorEnOtroIdioma(proveedorId, marca, modelo);
                if (mismo.isPresent() && !excluidos.contains(mismo.get().getId()))
                    decision = new Decision(Accion.ACTUALIZAR, mismo.get(), List.of(), List.of());
            }

            if (decision.accion() == Accion.REVISION) {
                revision++;
                CargaJsonResponse.Item item = new CargaJsonResponse.Item(marca + " " + modelo, "revision", null,
                        String.join(" ", decision.motivos()));
                item.setIdentidad(r.clave());
                item.setCandidatos(decision.relacionados());
                res.getItems().add(item);
                continue;
            }

            boolean nuevo = decision.accion() == Accion.CREAR;
            Producto producto = nuevo ? new Producto() : decision.producto();
            if (nuevo) {
                producto.setProveedor(proveedor);
                producto.setMarca(marca);
                producto.setModelo(nombreAlCrear(modelo, r, art.getEspecificaciones() == null ? null : art.getEspecificaciones().get("color")));
                producto.setFuente(FUENTE);
            }
            // El nombre visible de un producto existente NO se pisa con la redacción de esta carga:
            // la identidad decide que es el mismo artículo, el nombre lo sigue eligiendo el admin.
            asignarIdentidad(producto, r);
            // Una nueva carga manual debe volver a publicar un producto que se había dado de baja.
            // De lo contrario figura como "actualizado" pero continúa oculto del panel y catálogo.
            producto.setActivo(true);
            producto.setCategoria(limpiar(art.getCategoria()));

            // Nombres con los que se conoce este artículo, para las memorias manuales: el guardado
            // primero (es con el que el admin las editó), después el de esta carga y después el de
            // otros productos con la misma identidad (el mismo artículo en otro proveedor).
            List<NombreArticulo> nombres = nombresDelArticulo(producto, marca, modelo, r);
            // Colores en inglés, con el nombre del fabricante (pedido del usuario): si el guardado lo
            // tiene en castellano y lo que llega es el mismo artículo con el color en inglés, se renombra.
            // Solo en esa dirección, así una lista vieja en castellano no lo vuelve a traducir.
            if (!nuevo && !completarNombre && IdentidadProductoService.soloCambiaElIdiomaDelColor(producto.getModelo(), modelo)
                    && IdentidadProductoService.tieneColorEnCastellano(producto.getModelo())
                    && !IdentidadProductoService.tieneColorEnCastellano(modelo)) {
                nombres = new ArrayList<>(nombres);
                nombres.add(new NombreArticulo(marca, producto.getModelo()));
                producto.setModelo(modelo);
            }
            if (completarNombre) {
                // Las memorias (descripción, atributos, margen) se guardaron con el nombre corto.
                nombres = new ArrayList<>(nombres);
                for (String previo : nombresPrevios.get(i)) nombres.add(new NombreArticulo(marca, previo));
                producto.setModelo(modelo);
            }

            Optional<String> recordada = reemplazo ? Optional.empty() : imagenManualService.buscar(nombres);
            // La memoria no se validaba al reusarla, y una URL inventada que alguna vez entró se
            // repartía a cada producto nuevo del artículo (pasó el 25/9: seis Galaxy publicados con
            // fotos de images.samsung.com que daban 404). Se verifica solo cuando va a cambiar la
            // foto del producto, así recargar un listado ya cargado no dispara peticiones. Solo un
            // 404/410 la descarta: un 403 o un timeout pueden ser un sitio que bloquea servidores.
            boolean memoriaMuerta = false;
            if (recordada.isPresent() && !recordada.get().equals(producto.getImagenUrl())
                    && imageUrlValidatorService.verificar(recordada.get()) == ImageUrlValidatorService.Verificacion.MUERTA) {
                imagenManualService.olvidarUrl(recordada.get());
                logger.warn("Imagen recordada muerta para '{} {}', se descarta: {}", marca, modelo, recordada.get());
                recordada = Optional.empty();
                memoriaMuerta = true;
            }
            // Las URLs del JSON solo entran si la base no tenía nada, y recién ahí se verifica que
            // estén vivas: hasta ahora alcanzaba con que empezaran por "http". Una URL muerta no
            // solo publicaba el producto con la foto rota — además se guardaba como imagen
            // automática y se reusaba en cada carga futura de ese marca+modelo, así que el error
            // de un día se volvía permanente. Si no valida, el producto queda SIN imagen y aparece
            // en Admin → Imágenes para resolverlo ahí.
            List<String> delJson = recordada.isEmpty() ? imagenesLimpias(art.getImagenes()) : List.of();
            List<String> vivas = soloVivas(delJson);
            boolean fotoRota = vivas.isEmpty() && !delJson.isEmpty();
            // Último recurso: la foto de un pariente del catálogo que solo cambia en capacidad,
            // RAM, teclado o conectividad (un iMac M4 de 1TB con la foto del de 256GB). Respeta el
            // color: si el artículo dice uno, solo sirve un pariente de ese color. Va después de la
            // URL del JSON porque una foto propia del artículo siempre es mejor que una prestada.
            Optional<String> prestada = Optional.empty();
            if (!reemplazo && recordada.isEmpty() && vivas.isEmpty()
                    && (producto.getImagenUrl() == null || producto.getImagenUrl().isBlank())) {
                prestada = imagenManualService.buscarPorFamilia(producto.getMarca(), producto.getModelo(), construirEspecificaciones(art))
                        .filter(url -> imageUrlValidatorService.verificar(url) != ImageUrlValidatorService.Verificacion.MUERTA);
            }
            List<String> imagenes = recordada.map(List::of).orElse(prestada.map(List::of).orElse(vivas));
            if (!imagenes.isEmpty()) {
                producto.setImagenUrl(imagenes.get(0));
                // Una imagen nueva se recuerda para que el próximo listado con este marca+modelo no
                // vuelva a pagar una búsqueda. Entra como automática: con ON CONFLICT DO NOTHING
                // jamás pisa una que el admin haya elegido a mano. Se guarda con el nombre del
                // producto, que es con el que la buscan el admin y las próximas cargas.
                if (recordada.isEmpty() && prestada.isEmpty()) imagenManualService.guardarAutomatica(producto.getMarca(), producto.getModelo(), imagenes.get(0));
            }

            // Categoría y medidas ya resueltas para este artículo, aunque haya sido con otro
            // proveedor o con otra redacción. Solo rellena huecos: lo que la fila ya tenga manda.
            atributosManualService.aplicar(producto, nombres);
            // Margen y flete recordados para este artículo EN ESTE PROVEEDOR (V41).
            margenManualService.aplicar(producto, nombres);

            // Clasificación automática: solo si todavía no tiene categoría (ni propia ni recordada).
            // Si no se puede resolver (categoría ambigua o IA sin crédito), queda null → el admin
            // la asigna a mano.
            if (producto.getCategoriaId() == null) {
                try {
                    producto.setCategoriaId(categoriaClasificadorService.clasificar(producto, limpiar(art.getCategoria())));
                } catch (Exception e) {
                    logger.warn("Clasificación falló para '{} {}': {}", marca, modelo, e.toString());
                }
            }
            // saveAndFlush: las consultas de candidatos del resto del lote tienen que verlo.
            final Producto prod = productoRepository.saveAndFlush(producto);

            // Variante con el precio (siempre USD) y las specs.
            // La descripción curada a mano gana sobre la del JSON, igual que la imagen: si alguien
            // ya la corrigió, un reimport no debe pisarla con el texto crudo del proveedor.
            String especificaciones = reemplazo ? construirEspecificaciones(art) : descripcionManualService.buscar(nombres)
                    .orElseGet(() -> construirEspecificaciones(art));
            // Un producto cargado por JSON tiene UNA sola variante: la capacidad, el color y la
            // versión SIM/eSIM viajan dentro del modelo ("iPhone 17 Pro 256GB eSIM"), así que las
            // especificaciones son una descripción y no algo que distinga. Buscar la variante por
            // ese texto creaba una fila nueva cada vez que la IA lo redactaba distinto ("256GB ·
            // Versión eSIM" vs "256GB · eSIM") en lugar de actualizar el precio, y el catálogo
            // terminaba ofreciendo el mismo teléfono dos veces a precios distintos (ver V35).
            // Ante varias activas gana la tocada más recientemente, mismo criterio que la V35.
            Variante variante = varianteRepository.findByProductoIdAndActivo(prod.getId(), true).stream()
                    .max(Comparator.comparing(Variante::getUpdatedAt, Comparator.nullsFirst(Comparator.naturalOrder()))
                            .thenComparing(Variante::getId, Comparator.nullsFirst(Comparator.naturalOrder())))
                    .orElseGet(() -> {
                        Variante v = new Variante();
                        v.setProducto(prod);
                        v.setStock(0);
                        return v;
                    });
            variante.setEspecificaciones(especificaciones);
            BigDecimal costo = precio.setScale(2, RoundingMode.HALF_UP);
            // Cozzo: si otra lista de hoy ya lo trajo más caro, queda ese precio (vale el más alto).
            String avisoCozzo = null;
            if (cozzo && !nuevo && variante.getId() != null && variante.getCostoUsd() != null
                    && variante.getCostoUsd().compareTo(costo) > 0 && vistoHoy(prod)) {
                avisoCozzo = "Cozzo: hoy ya vino a US$ " + variante.getCostoUsd().stripTrailingZeros().toPlainString()
                        + " en otra lista; se mantiene el precio más alto.";
                costo = variante.getCostoUsd();
            }
            variante.setCostoUsd(costo);
            variante.setMonedaOrigen("USD");
            variante.setPrecioOrigen(avisoCozzo != null ? costo : precio);
            variante.setActivo(true);
            proyectarAtributos(variante, r);
            varianteRepository.save(variante);

            // Galería de imágenes: se reemplaza por la del JSON (borra las anteriores del producto).
            if (!imagenes.isEmpty()) {
                // Las fotos cargadas a mano en Admin → Imágenes no se tocan (V46).
                imagenRepository.deleteAll(imagenRepository.findByProductoIdAndActivoOrderByOrden(prod.getId(), true).stream()
                        .filter(im -> !Boolean.TRUE.equals(im.getManual())).toList());
                int orden = 0;
                for (String url : imagenes) {
                    Imagen img = new Imagen();
                    img.setProducto(prod);
                    img.setUrl(url);
                    img.setOrden(orden++);
                    img.setActivo(true);
                    imagenRepository.save(img);
                }
            }

            String categoriaPath = pathDe(prod.getCategoriaId());
            if (categoriaPath == null) sinCategoria++;
            if (nuevo) creados++; else actualizados++;
            CargaJsonResponse.Item item = new CargaJsonResponse.Item(
                    marca + " " + modelo, nuevo ? "creado" : "actualizado", categoriaPath,
                    prestada.isPresent() ? "Sin foto propia: se usó la de otro producto del mismo modelo (distinta capacidad o sin color). Cambiala desde Admin → Imágenes si no corresponde."
                            : fotoRota ? "La imagen del JSON no responde. Quedó sin foto: cargala desde Admin → Imágenes."
                            : memoriaMuerta && prod.getImagenUrl() == null
                            ? "La foto recordada para este artículo ya no existe (404) y se descartó. Quedó sin foto: cargala desde Admin → Imágenes."
                            : null);
            item.setProductoId(prod.getId());
            item.setIdentidad(r.clave());
            List<String> avisos = new ArrayList<>(decision.motivos());
            if (avisoCozzo != null) avisos.add(avisoCozzo);
            if (!avisos.isEmpty()) item.setAviso(String.join(" ", avisos));
            res.getItems().add(item);
        }

        // Señal de vigencia para Depurar catálogo: TODO artículo que vino en el listado queda
        // "visto hoy", cambie o no. Sin esto, uno que llegaba con el mismo precio no movía la
        // fecha (Hibernate no emite UPDATE si nada cambió) y a los días figuraba como discontinuado
        // aunque el proveedor lo siguiera ofreciendo: el 2026-10-01 eran 554 de 1.179 de Kadabra.
        // UPDATE masivo al final, igual que Elit/Invid: un save() por producto movería la fecha de
        // "Actualizado" de todos (ver ProductoRepository#marcarVistos).
        productoRepository.marcarVistos(res.getItems().stream()
                .filter(i -> i.getProductoId() != null
                        && ("creado".equals(i.getEstado()) || "actualizado".equals(i.getEstado())))
                .map(CargaJsonResponse.Item::getProductoId)
                .distinct()
                .toList());

        res.setCreados(creados);
        res.setActualizados(actualizados);
        res.setOmitidos(omitidos);
        res.setSinCategoria(sinCategoria);
        if (reemplazo) {
            if (revision != 0 || omitidos != 0 || creados + actualizados + ocultos != lista.size()) {
                // Sin los motivos, quien llama (n8n) no tiene cómo saber qué artículo frenó el lote:
                // la transacción se revierte y la respuesta por ítem se pierde.
                String detalle = res.getItems().stream()
                        .filter(i -> !"creado".equals(i.getEstado()) && !"actualizado".equals(i.getEstado()))
                        .limit(5)
                        .map(i -> i.getProducto() + " (" + i.getEstado() + "): " + i.getMotivo())
                        .collect(java.util.stream.Collectors.joining("; "));
                throw new IllegalArgumentException("Reemplazo cancelado: hay artículos omitidos o en revisión. "
                        + "No se cambió ningún producto. " + detalle);
            }
            // Baja lógica al final, en la misma transacción: no borra pedidos, variantes ni fotos históricas.
            for (Producto anterior : anteriores) {
                anterior.setActivo(false);
                productoRepository.save(anterior);
                for (Variante v : varianteRepository.findByProductoIdAndActivo(anterior.getId(), true)) {
                    v.setActivo(false);
                    varianteRepository.save(v);
                }
            }
        }
        res.setRevision(revision);
        res.setMensaje(String.format(
                "Carga completada: %d creados, %d actualizados, %d omitidos, %d para revisar. %d quedaron sin categoría (asignar a mano).%s",
                creados, actualizados, omitidos, revision, sinCategoria,
                reemplazo ? " Reemplazo: dados de baja los productos anteriores " + excluidos + "." : ""));
        logger.info(res.getMensaje());
        return res;
    }

    // ------------------------------------------------------------------ identidad

    /** Vista previa para el borrador: la identidad de cada artículo, en el mismo orden. No toca la base. */
    /** Sin caja o con caja dañada (pedido del usuario, 2026-11-14): no se cargan ni se listan en el resultado. */
    static boolean sinCajaOCajaDanada(ArticuloJsonDTO art, String modelo) {
        String specs = art.getEspecificaciones() == null ? null : art.getEspecificaciones().values().stream()
                .filter(Objects::nonNull).map(String::valueOf).collect(java.util.stream.Collectors.joining(" "));
        return ExclusionesCarga.sinCajaOCajaDanada(modelo, art.getModelo(), art.getModeloExacto(), art.getListado(), specs);
    }

    public List<Map<String, Object>> identidades(List<ArticuloJsonDTO> articulos) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ArticuloJsonDTO art : articulos) {
            String marca = limpiar(art.getMarca());
            String modelo = derivarModelo(art, marca);
            Map<String, Object> fila = new LinkedHashMap<>();
            String excluido = marca == null || modelo == null ? null
                    : ExclusionesCarga.motivo(marca, modelo, art.getModeloExacto(), art.getListado(), art.getCategoria());
            if (marca == null || modelo == null || excluido != null) {
                fila.put("estado", "omitido");
                fila.put("identidad", null);
                fila.put("motivos", List.of(excluido != null ? excluido : "Falta marca o modelo."));
            } else {
                Resolucion r = identidad.resolver(marca, modelo, especificacionesParaIdentidad(art, modelo), limpiar(art.getCategoria()));
                fila.put("estado", r.resuelta() ? "resuelta" : "revision");
                fila.put("identidad", r.clave());
                fila.put("version", r.version());
                fila.put("motivos", r.motivos());
            }
            out.add(fila);
        }
        return out;
    }

    private static final java.time.ZoneId AR = java.time.ZoneId.of("America/Argentina/Buenos_Aires");

    /** Si una carga ya lo marcó hoy (día de Argentina). `marcarVistos` escribe la hora local del servidor. */
    private static boolean vistoHoy(Producto p) {
        var visto = p.getVistoEnSyncAt();
        return visto != null && visto.atZone(java.time.ZoneId.systemDefault()).withZoneSameInstant(AR).toLocalDate()
                .equals(java.time.LocalDate.now(AR));
    }

    enum Accion { CREAR, ACTUALIZAR, REVISION }

    /** Un producto existente con la identidad con la que se lo compara. */
    record Candidato(Producto producto, Resolucion resolucion) {}

    /**
     * @param producto     el producto a actualizar (solo en ACTUALIZAR)
     * @param motivos      por qué va a revisión; en ACTUALIZAR, avisos que no impiden la carga
     * @param relacionados ids de los productos existentes que motivaron la decisión
     */
    record Decision(Accion accion, Producto producto, List<String> motivos, List<Long> relacionados) {
        static Decision revision(List<String> motivos, List<Long> relacionados) {
            return new Decision(Accion.REVISION, null, motivos, relacionados);
        }
    }

    /**
     * Qué hacer con un artículo entrante, comparándolo con los productos del proveedor que
     * podrían ser el mismo. No hay atajos: el nombre exacto y la clave suelta traen candidatos,
     * pero lo que decide es la comparación de atributos.
     * <ul>
     *   <li>Un producto que ya tiene esta identidad asignada es el dueño: se actualiza.</li>
     *   <li>Si no, un único producto que resuelve a la misma identidad se adopta y se actualiza.</li>
     *   <li>Dos o más que resuelven igual son duplicados históricos: revisión, no se elige uno.</li>
     *   <li>Un candidato que no se puede afirmar igual ni distinto (le falta un dato que el
     *       entrante tiene, o al revés): revisión.</li>
     *   <li>Nada de lo anterior: se crea.</li>
     * </ul>
     */
    static Decision decidir(IdentidadProductoService svc, Resolucion entrante, List<Candidato> candidatos) {
        if (!entrante.resuelta()) {
            List<Long> familia = candidatos.stream()
                    .filter(c -> entrante.familia() != null && entrante.familia().equals(c.resolucion().familia()))
                    .map(c -> c.producto().getId()).toList();
            return Decision.revision(entrante.motivos(), familia);
        }
        Candidato duenio = null;
        List<Candidato> iguales = new ArrayList<>();
        List<Candidato> conflictos = new ArrayList<>();
        for (Candidato c : candidatos) {
            if (entrante.clave().equals(c.producto().getIdentidadClave())) duenio = c;
            switch (svc.comparar(entrante, c.resolucion())) {
                case IGUAL -> iguales.add(c);
                case CONFLICTO -> conflictos.add(c);
                case DISTINTA -> { }
            }
        }
        if (duenio != null && !Boolean.TRUE.equals(duenio.producto().getActivo())
                && conflictos.stream().anyMatch(c -> Boolean.TRUE.equals(c.producto().getActivo()))) {
            return Decision.revision(List.of("El producto anterior está retirado y hay variantes activas más específicas. No se reactiva el agrupado."), ids(conflictos));
        }
        if (duenio != null) {
            Long idDuenio = duenio.producto().getId();
            List<Long> otros = iguales.stream().map(c -> c.producto().getId()).filter(id -> !id.equals(idDuenio)).toList();
            List<String> avisos = otros.isEmpty() ? List.of() : List.of("Hay otros productos con esta misma identidad "
                    + "(ids " + otros + "): posibles duplicados históricos, revisalos en Admin → Identidad.");
            return new Decision(Accion.ACTUALIZAR, duenio.producto(), avisos, otros);
        }
        if (iguales.size() > 1) {
            // Duplicados históricos. Si el admin ya los resolvió dando de baja a todos menos uno
            // (así se consolidaron el 18/9/2026), el activo es el elegido: se actualiza ese. Con
            // varios activos, o ninguno, no hay a quién elegir sin adivinar.
            List<Candidato> activos = iguales.stream().filter(c -> Boolean.TRUE.equals(c.producto().getActivo())).toList();
            if (activos.size() == 1) {
                List<Long> inactivos = iguales.stream().filter(c -> c != activos.get(0)).map(c -> c.producto().getId()).toList();
                return new Decision(Accion.ACTUALIZAR, activos.get(0).producto(), List.of("Se actualizó el producto "
                        + "activo; hay copias dadas de baja del mismo artículo (ids " + inactivos + ")."), inactivos);
            }
            return Decision.revision(List.of("Hay " + iguales.size() + " productos existentes que son este mismo "
                    + "artículo (ids " + ids(iguales) + ") y " + (activos.isEmpty() ? "ninguno está activo" : activos.size() + " están activos")
                    + ": duplicados históricos. Consolidalos (Admin → Identidad) antes de recargar."), ids(iguales));
        }
        if (iguales.size() == 1) {
            List<String> avisos = conflictos.isEmpty() ? List.of() : List.of("Otros productos parecidos no se pudieron "
                    + "comparar del todo (ids " + ids(conflictos) + "); revisá que no sean el mismo artículo.");
            return new Decision(Accion.ACTUALIZAR, iguales.get(0).producto(), avisos, ids(conflictos));
        }
        if (!conflictos.isEmpty()) {
            return Decision.revision(List.of("Podría ser el mismo artículo que los productos " + ids(conflictos)
                    + ", pero a uno de los dos le falta un dato que distingue variantes (conectividad, SIM, color, "
                    + "región…) o sus datos no se pueden leer. Completá el JSON o el producto y recargá."), ids(conflictos));
        }
        return new Decision(Accion.CREAR, null, List.of(), List.of());
    }

    private static List<Long> ids(List<Candidato> cs) {
        return cs.stream().map(c -> c.producto().getId()).toList();
    }

    /**
     * Productos del proveedor que podrían ser este artículo, cada uno con su identidad: la
     * guardada si ya tiene una, o resuelta ahora desde su nombre y sus especificaciones si es
     * anterior a la V42. Para teléfonos se miran todos los de la marca, porque un producto viejo
     * redactado distinto no comparte ni la clave suelta.
     */
    private List<Candidato> candidatos(Long proveedorId, String marca, String modelo, Resolucion r,
                                       Map<Long, Resolucion> cacheGuardadas, Map<String, List<Producto>> cacheMarcas) {
        Map<Long, Producto> porId = new LinkedHashMap<>();
        productoRepository.candidatosDeIdentidad(proveedorId, r.clave(), r.familia(),
                        ImagenManualService.clave(marca, modelo), normalizar(marca), normalizar(modelo))
                .forEach(p -> porId.put(p.getId(), p));
        if (r.esTelefono() && r.atributos().get("marca") != null) {
            String m = r.atributos().get("marca");
            List<String> marcas = m.equals("xiaomi") ? List.of("xiaomi", "redmi", "poco") : List.of(m);
            cacheMarcas.computeIfAbsent(proveedorId + "|" + m, k -> productoRepository.deMarcasEnProveedor(proveedorId, marcas))
                    .forEach(p -> porId.putIfAbsent(p.getId(), p));
        }
        if (porId.isEmpty()) return List.of();

        List<Long> sinResolver = porId.keySet().stream().filter(id -> !cacheGuardadas.containsKey(id)).toList();
        Map<Long, String> specs = new HashMap<>();
        if (!sinResolver.isEmpty()) {
            varianteRepository.findByProductoIdIn(sinResolver).stream()
                    .sorted(Comparator.comparing(Variante::getActivo).thenComparing(Variante::getUpdatedAt,
                            Comparator.nullsFirst(Comparator.naturalOrder())))
                    .forEach(v -> specs.put(v.getProducto().getId(), v.getEspecificaciones()));
        }
        List<Candidato> out = new ArrayList<>();
        for (Producto p : porId.values()) {
            Resolucion rp = cacheGuardadas.computeIfAbsent(p.getId(), id -> resolucionGuardada(p, specs.get(id)));
            // De la búsqueda por marca solo interesan los de la misma familia; lo demás de la marca
            // (otro modelo, un televisor) no es candidato.
            boolean porNombre = Objects.equals(p.getIdentidadClave(), r.clave())
                    || Objects.equals(r.familia(), rp.familia())
                    || ImagenManualService.clave(p.getMarca(), p.getModelo()).equals(ImagenManualService.clave(marca, modelo));
            if (porNombre) out.add(new Candidato(p, rp));
        }
        return out;
    }

    private Resolucion resolucionGuardada(Producto p, String especificaciones) {
        if (p.getIdentidadClave() != null && p.getIdentidadVersion() != null) {
            return new Resolucion(IdentidadProductoService.Estado.RESUELTA, p.getIdentidadVersion(), p.getIdentidadClave(),
                    p.getIdentidadFamilia(), leerAtributos(p.getIdentidadAtributos()), List.of(), false);
        }
        return identidad.resolverGuardado(p.getMarca(), p.getModelo(), especificaciones, pathDe(p.getCategoriaId()));
    }

    private void asignarIdentidad(Producto p, Resolucion r) {
        p.setIdentidadClave(r.clave());
        p.setIdentidadVersion(r.version());
        p.setIdentidadFamilia(r.familia());
        p.setIdentidadAtributos(escribirAtributos(r.atributos()));
    }

    /**
     * Los campos estructurados de la variante (ramGb, almacenamientoGb, color) existían desde la V1
     * sin que nadie los escribiera. Se llenan como PROYECCIÓN de la identidad del producto, en el
     * mismo lugar y con los mismos valores: la fuente de verdad es {@code productos.identidad_*} y
     * estos campos no se usan para decidir nada, así que no pueden contradecirla.
     */
    static void proyectarAtributos(Variante v, Resolucion r) {
        if (!r.esTelefono()) return;
        v.setAlmacenamientoGb(entero(r.atributos().get("almacenamiento_gb")));
        v.setRamGb(entero(r.atributos().get("ram_gb")));
        v.setColor(r.atributos().get("color"));
    }

    private List<NombreArticulo> nombresDelArticulo(Producto producto, String marca, String modelo, Resolucion r) {
        List<NombreArticulo> nombres = new ArrayList<>();
        nombres.add(new NombreArticulo(producto.getMarca(), producto.getModelo()));
        nombres.add(new NombreArticulo(marca, modelo));
        if (r.clave() != null) {
            for (Object[] fila : productoRepository.nombresPorIdentidad(r.clave())) {
                nombres.add(new NombreArticulo((String) fila[0], (String) fila[1]));
            }
        }
        return NombreArticulo.distintos(nombres);
    }

    private void bloquearFamilias(Long proveedorId, List<Resolucion> resoluciones) {
        new TreeSet<>(resoluciones.stream().filter(Objects::nonNull)
                .map(r -> r.familia() != null ? r.familia() : r.clave())
                .filter(Objects::nonNull).toList())
                .forEach(k -> jdbc.query("SELECT pg_advisory_xact_lock(CAST(? AS int), hashtext(?))",
                        rs -> null, proveedorId.intValue(), k));
    }

    private static Integer entero(String s) {
        try { return s == null ? null : Integer.valueOf(s); } catch (NumberFormatException e) { return null; }
    }

    private static String normalizar(String s) {
        return s == null ? "" : s.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    static String escribirAtributos(Map<String, String> atributos) {
        try { return JSON.writeValueAsString(atributos); } catch (Exception e) { return null; }
    }

    static Map<String, String> leerAtributos(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return JSON.readValue(json, new TypeReference<LinkedHashMap<String, String>>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }

    /** Modelo "limpio": usa `modelo` si vino; si no, la primera parte de `modelo_exacto` (o `listado`), sin el prefijo de marca. */
    private String derivarModelo(ArticuloJsonDTO art, String marca) {
        if (limpiar(art.getModelo()) != null) return sinMarcaRepetida(limpiar(art.getModelo()), marca);
        String base = art.getModeloExacto() != null ? art.getModeloExacto()
                : (art.getListado() != null ? art.getListado() : null);
        if (base == null) return null;
        base = base.trim();
        int coma = base.indexOf(',');
        if (coma > 0) base = base.substring(0, coma).trim();
        // "ASUS 15.6\" ... – USD 320" (listado): cortar en un guión largo de precio si quedó
        int guion = base.indexOf('–');
        if (guion > 0) base = base.substring(0, guion).trim();
        base = sinMarcaRepetida(base, marca);
        if (base.length() > 200) base = base.substring(0, 200).trim();
        return base.isEmpty() ? null : base;
    }

    /**
     * "Motorola" + "Motorola G04 4G 64GB" → "G04 4G 64GB". El catálogo muestra marca + modelo, así
     * que la marca repetida se veía dos veces ("Motorola Motorola G04"). Pasa con cualquier fuente
     * del JSON, no solo con el generador. Si el modelo es solo la marca, se deja como está.
     */
    static String sinMarcaRepetida(String modelo, String marca) {
        if (modelo == null || marca == null || marca.isBlank()) return modelo;
        String m = modelo.strip(), mc = marca.strip();
        if (m.length() > mc.length() && m.regionMatches(true, 0, mc, 0, mc.length())
                && !Character.isLetterOrDigit(m.charAt(mc.length()))) {
            String resto = m.substring(mc.length()).replaceFirst("^[\\s\\-–:,]+", "").strip();
            if (!resto.isEmpty()) return resto;
        }
        return m;
    }

    /**
     * Especificaciones para resolver la identidad. Si el JSON trae además {@code modelo_exacto}
     * (la redacción completa del listado) y dice algo que {@code modelo} no, se lee como una fuente
     * más: "Motorola G04 4G 64GB / 4GB RAM (Green)" aporta el color. Si contradice al modelo, la
     * identidad lo detecta y el artículo va a revisión.
     */
    private Map<String, Object> especificacionesParaIdentidad(ArticuloJsonDTO art, String modelo) {
        String exacto = limpiar(art.getModeloExacto());
        if (exacto == null || exacto.equalsIgnoreCase(modelo)) return art.getEspecificaciones();
        Map<String, Object> m = new LinkedHashMap<>();
        if (art.getEspecificaciones() != null) m.putAll(art.getEspecificaciones());
        m.put("modelo_exacto", exacto);
        return m;
    }

    private static final Pattern CAPACIDAD = Pattern.compile("(\\d+)\\s*(GB|TB)\\b");

    /**
     * RAM y almacenamiento de la ficha que el nombre no dice, listos para agregarle ("16GB 1TB").
     * Cuenta como dicho "16GB", "16 GB" y la forma "16/512" de los listados; "MacBook Pro 16" no
     * dice 16GB de RAM (es la pantalla).
     */
    static String capacidadesFaltantes(String modelo, Map<String, ?> especificaciones) {
        if (modelo == null || especificaciones == null) return "";
        String nombre = modelo.toUpperCase(Locale.ROOT);
        List<String> faltan = new ArrayList<>();
        for (String campo : List.of("ram", "almacenamiento")) {
            String cap = capacidad(especificaciones.get(campo));
            if (cap == null) continue;
            java.util.regex.Matcher m = CAPACIDAD.matcher(cap);
            m.find();
            String num = m.group(1);
            boolean dicho = Pattern.compile("(?<![\\d.])" + num + "\\s*" + m.group(2) + "\\b").matcher(nombre).find()
                    || Pattern.compile("(?<![\\d.])" + num + "\\s*/\\s*\\d|\\d\\s*/\\s*" + num + "(?!\\d)").matcher(nombre).find();
            if (!dicho) faltan.add(cap);
        }
        return String.join(" ", faltan);
    }

    private static final Pattern GPU = Pattern.compile("\\b(RTX|GTX)\\s*(\\d{4})(\\s*TI)?\\b|\\b(RX)\\s*(\\d{4}[A-Z]{0,2})\\b");

    /** "NVIDIA GeForce RTX 5070 Ti 12GB" → "RTX 5070 Ti"; null si no es una placa dedicada reconocible. */
    static String gpu(Object valor) {
        if (valor == null) return null;
        java.util.regex.Matcher m = GPU.matcher(String.valueOf(valor).toUpperCase(Locale.ROOT));
        if (!m.find()) return null;
        return m.group(1) != null ? m.group(1) + " " + m.group(2) + (m.group(3) != null ? " Ti" : "") : m.group(4) + " " + m.group(5);
    }

    /** "LOQ Essential i7 16GB 512GB RTX 5060" → "LOQ Essential i7 16GB 512GB"; null si el nombre no tiene placa. */
    static String antesDeLaPlaca(String modelo) {
        if (modelo == null) return null;
        java.util.regex.Matcher m = GPU.matcher(modelo.toUpperCase(Locale.ROOT));
        if (!m.find() || m.start() == 0) return null;
        String antes = modelo.substring(0, m.start()).replaceAll("[\\s,\\-–/]+$", "").strip();
        return antes.isEmpty() ? null : antes;
    }

    /** La placa de video de la ficha si el nombre no la dice ("RTX 5080"); vacío si no hay o ya está. */
    static String gpuFaltante(String modelo, Map<String, ?> especificaciones) {
        if (modelo == null || especificaciones == null) return "";
        String g = gpu(especificaciones.get("gpu"));
        return g == null || g.equals(gpu(modelo)) ? "" : g;
    }

    /** "16GB DDR5" → "16GB"; "1 TB SSD" → "1TB"; null si el valor no trae una capacidad. */
    static String capacidad(Object valor) {
        if (valor == null) return null;
        java.util.regex.Matcher m = CAPACIDAD.matcher(String.valueOf(valor).toUpperCase(Locale.ROOT));
        return m.find() ? m.group(1) + m.group(2) : null;
    }

    /** ¿La ficha guardada ("Intel Core i7 · 16GB · 1TB · RTX 5060") trae exactamente esa RAM, ese disco y esa placa? */
    static boolean fichaConCapacidades(String ficha, Map<String, ?> especificaciones) {
        if (ficha == null || especificaciones == null) return false;
        java.util.Set<String> tramos = new java.util.HashSet<>();
        for (String t : ficha.split("·")) {
            String c = capacidad(t);
            if (c != null && t.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", "").startsWith(c)) tramos.add(c);
        }
        boolean alguna = false;
        for (String campo : List.of("ram", "almacenamiento")) {
            String cap = capacidad(especificaciones.get(campo));
            if (cap == null) continue;
            alguna = true;
            if (!tramos.contains(cap)) return false;
        }
        // Si la carga dice la placa, la ficha guardada tiene que decir la misma: una RTX 5070 Ti
        // no es la RTX 5080 aunque compartan RAM y disco.
        String g = gpu(especificaciones.get("gpu"));
        if (g != null && !g.equals(gpu(ficha))) return false;
        return alguna;
    }

    /** El producto activo de este proveedor con alguno de esos nombres y la misma RAM, disco y placa, si es uno solo. */
    private Optional<Producto> conNombreCorto(Long proveedorId, String marca, List<String> nombres, Map<String, ?> especificaciones) {
        List<Long> ids = new ArrayList<>();
        for (String nombre : nombres) {
            ids.addAll(jdbc.queryForList("""
                    SELECT id FROM productos
                    WHERE proveedor_id = ? AND activo
                      AND lower(regexp_replace(trim(marca), '\\s+', ' ', 'g')) = ?
                      AND lower(regexp_replace(trim(modelo), '\\s+', ' ', 'g')) = ?
                    """, Long.class, proveedorId, ImagenManualService.normalizar(marca), ImagenManualService.normalizar(nombre)));
        }
        List<Long> iguales = ids.stream()
                .filter(id -> varianteRepository.findByProductoIdAndActivo(id, true).stream()
                        .anyMatch(v -> fichaConCapacidades(v.getEspecificaciones(), especificaciones)))
                .toList();
        return iguales.size() == 1 ? productoRepository.findById(iguales.get(0)) : Optional.empty();
    }

    /**
     * Nombre con el que se crea un producto nuevo. Si su color se supo por las especificaciones o
     * por {@code modelo_exacto} pero no está en el modelo, se agrega: dos colores del mismo
     * teléfono son dos productos, y en la tienda no pueden verse con el mismo nombre.
     */
    static String nombreAlCrear(String modelo, Resolucion r, Object colorDeLaFicha) {
        if (!r.esTelefono() || !"especificaciones".equals(r.atributos().get("fuente.color"))) return modelo;
        // El color tal como vino (en inglés, el nombre del fabricante); si no vino escrito, el
        // reconocido pasado al inglés. Nunca se traduce al castellano.
        String crudo = colorDeLaFicha instanceof String c && !c.isBlank() && !IdentidadProductoService.tieneColorEnCastellano(c) ? c.strip() : null;
        String color = crudo != null ? crudo : IdentidadProductoService.nombreColorIngles(r.atributos().get("color"));
        // Un color que el vocabulario no reconoce ("Glacier", "Blueberry") puede estar ya en el
        // nombre: agregarlo otra vez dejaba "… 256GB Glacier Glacier" (46 productos al 2026-09-29).
        return color == null || yaDice(modelo, color) ? modelo : modelo + " " + color;
    }

    /** ¿El nombre ya dice ese color, como palabra/s completa/s y sin importar mayúsculas? */
    static boolean yaDice(String modelo, String color) {
        return java.util.regex.Pattern.compile("(?i)(^|[^\\p{L}\\p{N}])" + java.util.regex.Pattern.quote(color.strip()) + "($|[^\\p{L}\\p{N}])")
                .matcher(modelo).find();
    }

    /** El producto activo de este proveedor que es este mismo con el color escrito en otro idioma, si es uno solo. */
    private Optional<Producto> mismoConElColorEnOtroIdioma(Long proveedorId, String marca, String modelo) {
        if (IdentidadProductoService.coloresDe(modelo).isEmpty()) return Optional.empty();
        List<Long> ids = new ArrayList<>();
        jdbc.query("""
                SELECT id, modelo FROM productos
                WHERE proveedor_id = ? AND activo
                  AND lower(regexp_replace(trim(marca), '\\s+', ' ', 'g')) = ?
                """, rs -> {
                    if (IdentidadProductoService.soloCambiaElIdiomaDelColor(rs.getString("modelo"), modelo)) ids.add(rs.getLong("id"));
                }, proveedorId, ImagenManualService.normalizar(marca));
        return ids.size() == 1 ? productoRepository.findById(ids.get(0)) : Optional.empty();
    }

    /** Texto de especificaciones (≤500) a partir del objeto `especificaciones`, en orden legible. */
    private String construirEspecificaciones(ArticuloJsonDTO art) {
        Map<String, Object> esp = art.getEspecificaciones();
        if (esp == null || esp.isEmpty()) return "";
        List<String> partes = new ArrayList<>();
        for (String k : CLAVES_SPEC) {
            String v = valor(esp.get(k));
            if (v != null) partes.add(v);
        }
        for (Map.Entry<String, Object> e : esp.entrySet()) {
            boolean yaEsta = false;
            for (String k : CLAVES_SPEC) if (k.equals(e.getKey())) { yaEsta = true; break; }
            String v = valor(e.getValue());
            if (!yaEsta && v != null) partes.add(v);
        }
        String texto = String.join(" · ", partes);
        return texto.length() > 500 ? texto.substring(0, 500) : texto;
    }

    /**
     * Descarta las URLs que no devuelven una imagen de verdad: 404, HTML disfrazado, host caído.
     * Solo se llama cuando la imagen va a usarse (la base no tenía nada), así que en una recarga
     * de un listado ya cargado no dispara ni una sola petición. El validador pide únicamente los
     * primeros 1.024 bytes y corta a los 3 s de conexión y 5 s de lectura.
     */
    private List<String> soloVivas(List<String> urls) {
        if (urls.isEmpty()) return List.of();
        List<String> vivas = new ArrayList<>();
        for (String url : urls) {
            if (imageUrlValidatorService.esImagenDirecta(url)) vivas.add(url);
            else logger.info("Imagen descartada, no responde como imagen: {}", url);
        }
        return vivas;
    }

    private List<String> imagenesLimpias(List<String> imagenes) {
        LinkedHashSet<String> unicas = new LinkedHashSet<>();   // dedup preservando el orden
        if (imagenes != null) {
            for (String u : imagenes) {
                if (u != null && !u.isBlank() && u.trim().startsWith("http") && u.trim().length() <= Imagen.URL_MAX) unicas.add(u.trim());
            }
        }
        return new ArrayList<>(unicas);
    }

    private String pathDe(Long categoriaId) {
        CategoriaNombresDTO n = categoriaService.resolverNombres(categoriaId);
        if (n == null) return null;
        return n.getCategoriaPadre() != null ? n.getCategoriaPadre() + " > " + n.getSubcategoria() : n.getSubcategoria();
    }

    private String etiqueta(String marca, String modelo, ArticuloJsonDTO art) {
        if (marca != null || modelo != null) return ((marca != null ? marca : "") + " " + (modelo != null ? modelo : "")).trim();
        return art.getListado() != null ? art.getListado() : "(sin nombre)";
    }

    private String valor(Object o) {
        if (o == null) return null;
        String s = o.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private String limpiar(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
