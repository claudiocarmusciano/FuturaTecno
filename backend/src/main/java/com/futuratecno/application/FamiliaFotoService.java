package com.futuratecno.application;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Fotos por familia (ver {@link FamiliaFoto}): agrupa los productos sin foto por marca + línea
 * comercial y color, y aplica una sola foto a todos los de la familia. La foto queda guardada en
 * {@code familias_foto}, así las altas futuras de esa familia la toman solas
 * ({@link ImagenManualService#buscarPorFamilia}).
 *
 * <p>Regla de color (la de siempre): si el artículo dice UN color, su familia es la de ese color y
 * solo toma una foto de ese color; si no dice color o lista varios, toma cualquiera, prefiriendo
 * la "sin color", después gris/plata y después negro. Nunca pisa una foto que el producto ya tenga.
 */
@Service
public class FamiliaFotoService {

    private static final int TOPE_UNIONES = 5;
    private final JdbcTemplate jdbc;

    public FamiliaFotoService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** Familia (ya con uniones aplicadas) + color único del artículo ('' si no dice uno solo). */
    public record Pertenencia(String clave, String nombre, String color) {}

    public record ProductoFamilia(long id, String marca, String modelo, String categoria) {}

    public record Grupo(String clave, String color, String nombre, String categoria, int cantidad,
                        List<ProductoFamilia> productos, String fotoGuardada, List<String> sugerencias) {}

    public record Resumen(List<Grupo> grupos, int sinFamilia, int totalSinFoto) {}

    static String colorUnico(String texto) {
        // "Graphite / Blueberry": lista colores disponibles, no dice el suyo (aunque uno no se reconozca).
        if (texto != null && texto.matches("(?s).*\\p{L}\\s*/\\s*\\p{L}.*")) return "";
        Set<String> c = IdentidadProductoService.coloresDe(texto == null ? "" : texto);
        return c.size() == 1 ? c.iterator().next() : "";
    }

    public Map<String, String> uniones() {
        Map<String, String> m = new HashMap<>();
        jdbc.query("SELECT origen, destino FROM familias_foto_union", rs -> { m.put(rs.getString(1), rs.getString(2)); });
        return m;
    }

    static String aplicarUniones(String clave, Map<String, String> uniones) {
        String k = clave;
        for (int i = 0; i < TOPE_UNIONES && uniones.containsKey(k); i++) k = uniones.get(k);
        return k;
    }

    public Optional<Pertenencia> pertenencia(String marca, String modelo, String categoria, String especificaciones) {
        return pertenencia(marca, modelo, categoria, especificaciones, uniones());
    }

    public Optional<Pertenencia> pertenencia(String marca, String modelo, String categoria, String especificaciones,
                                             Map<String, String> uniones) {
        FamiliaFoto.Resultado r = FamiliaFoto.de(marca, modelo, categoria);
        if (r.vacia()) return Optional.empty();
        String color = colorUnico(modelo);
        if (color.isEmpty() && especificaciones != null) color = colorUnico(especificaciones);
        return Optional.of(new Pertenencia(aplicarUniones(r.clave(), uniones), r.nombre(), color));
    }

    /** Preferencia de una foto para un artículo sin color: sin color, gris/plata, negro, el resto. */
    private static int preferenciaColor(String color) {
        if (color.isEmpty()) return 0;
        if (Set.of("gris", "plata", "titanio", "titanio-natural").contains(color)) return 1;
        if (Set.of("negro", "titanio-negro", "medianoche").contains(color)) return 2;
        return 3;
    }

    /** Foto guardada para esta familia y color, con la regla de color de arriba. */
    public Optional<String> fotoGuardada(String clave, String color) {
        List<String[]> filas = jdbc.query("SELECT color, imagen_url FROM familias_foto WHERE clave = ?",
                (rs, n) -> new String[]{rs.getString(1), rs.getString(2)}, clave);
        if (!color.isEmpty()) {
            return filas.stream().filter(f -> f[0].equals(color)).map(f -> f[1]).findFirst();
        }
        return filas.stream().min(Comparator.comparingInt(f -> preferenciaColor(f[0]))).map(f -> f[1]);
    }

    /** Lo que usa la carga: foto guardada de la familia del artículo, si hay. */
    public Optional<String> buscar(String marca, String modelo, String especificaciones) {
        return pertenencia(marca, modelo, null, especificaciones).flatMap(p -> fotoGuardada(p.clave(), p.color()));
    }

    private static final String SELECT_PRODUCTOS = """
            SELECT p.id, p.marca, p.modelo, p.imagen_url, p.activo, p.familia_foto_excluida,
                   CASE WHEN c.id IS NULL THEN NULL
                        WHEN pa.id IS NULL THEN c.nombre ELSE pa.nombre || ' > ' || c.nombre END AS categoria
            FROM productos p
            LEFT JOIN categorias c ON c.id = p.categoria_id
            LEFT JOIN categorias pa ON pa.id = c.padre_id
            """;

    private record Fila(long id, String marca, String modelo, String url, boolean activo, boolean excluida, String categoria) {
        boolean sinFoto() { return url == null || url.isBlank(); }
    }

    private List<Fila> filas(String where, Object... args) {
        return jdbc.query(SELECT_PRODUCTOS + where, (rs, n) -> new Fila(rs.getLong("id"), rs.getString("marca"),
                rs.getString("modelo"), rs.getString("imagen_url"), rs.getBoolean("activo"),
                rs.getBoolean("familia_foto_excluida"), rs.getString("categoria")), args);
    }

    /** Productos activos sin foto agrupados por familia y color, con sugerencias del catálogo. */
    @Transactional(readOnly = true)
    public Resumen sinFoto() {
        Map<String, String> uniones = uniones();
        List<Fila> todas = filas("");
        Map<String, List<Fila>> grupos = new LinkedHashMap<>();
        Map<String, String> nombres = new HashMap<>();
        Map<String, List<String[]>> conFotoPorClave = new HashMap<>(); // clave → [color, url, activo]
        int sinFamilia = 0, totalSinFoto = 0;
        for (Fila f : todas) {
            var per = f.excluida() ? Optional.<Pertenencia>empty() : pertenencia(f.marca(), f.modelo(), f.categoria(), null, uniones);
            if (!f.sinFoto()) {
                per.ifPresent(p -> conFotoPorClave.computeIfAbsent(p.clave(), k -> new ArrayList<>())
                        .add(new String[]{p.color(), f.url(), String.valueOf(f.activo())}));
                continue;
            }
            if (!f.activo()) continue;
            totalSinFoto++;
            if (per.isEmpty()) { sinFamilia++; continue; }
            String k = per.get().clave() + "\u0000" + per.get().color();
            grupos.computeIfAbsent(k, x -> new ArrayList<>()).add(f);
            nombres.putIfAbsent(per.get().clave(), per.get().nombre());
        }
        List<Grupo> salida = new ArrayList<>();
        for (var e : grupos.entrySet()) {
            String[] partes = e.getKey().split("\u0000", -1);
            String clave = partes[0], color = partes[1];
            List<Fila> miembros = e.getValue();
            String categoria = miembros.stream().map(Fila::categoria).filter(Objects::nonNull)
                    .collect(Collectors.groupingBy(c -> c, Collectors.counting())).entrySet().stream()
                    .max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
            List<String> sugerencias = conFotoPorClave.getOrDefault(clave, List.of()).stream()
                    .filter(c -> color.isEmpty() || c[0].equals(color))
                    .sorted(Comparator.<String[]>comparingInt(c -> color.isEmpty() ? preferenciaColor(c[0]) : 0)
                            .thenComparing(c -> !Boolean.parseBoolean(c[2])))
                    .map(c -> c[1]).distinct().limit(4).toList();
            salida.add(new Grupo(clave, color, nombres.get(clave), categoria, miembros.size(),
                    miembros.stream().map(f -> new ProductoFamilia(f.id(), f.marca(), f.modelo(), f.categoria())).toList(),
                    fotoGuardada(clave, color).orElse(null), sugerencias));
        }
        salida.sort(Comparator.comparingInt(Grupo::cantidad).reversed().thenComparing(g -> g.nombre() == null ? "" : g.nombre()));
        return new Resumen(salida, sinFamilia, totalSinFoto);
    }

    /**
     * Guarda la foto de la familia y la aplica a sus productos sin foto (activos o no: un dado de
     * baja que vuelva ya la tiene). No pisa fotos existentes. Devuelve cuántos productos recibieron foto.
     */
    @Transactional
    public int asignar(String clave, String color, String url) {
        if (clave == null || !clave.startsWith(FamiliaFoto.PREFIJO + "|")) throw new IllegalArgumentException("Familia inválida.");
        if (url == null || !url.trim().matches("(?i)https?://\\S+")) throw new IllegalArgumentException("La dirección de la foto no es válida.");
        String c = color == null ? "" : color;
        String u = url.trim();
        String nombre = null;
        Map<String, String> uniones = uniones();
        List<Long> ids = new ArrayList<>();
        for (Fila f : filas("WHERE nullif(trim(p.imagen_url), '') IS NULL AND NOT p.familia_foto_excluida")) {
            var per = pertenencia(f.marca(), f.modelo(), f.categoria(), null, uniones);
            if (per.isPresent() && per.get().clave().equals(clave) && per.get().color().equals(c)) {
                ids.add(f.id());
                if (nombre == null) nombre = per.get().nombre();
            }
        }
        jdbc.update("""
                INSERT INTO familias_foto (clave, color, nombre, imagen_url, actualizado_at) VALUES (?, ?, ?, ?, now())
                ON CONFLICT (clave, color) DO UPDATE SET imagen_url = EXCLUDED.imagen_url,
                    nombre = COALESCE(EXCLUDED.nombre, familias_foto.nombre), actualizado_at = now()
                """, clave, c, nombre, u);
        for (Long id : ids) {
            jdbc.update("UPDATE productos SET imagen_url = ? WHERE id = ? AND nullif(trim(imagen_url), '') IS NULL", u, id);
        }
        return ids.size();
    }

    /** Une la familia `origen` a `destino`: desde ahora todo lo de origen se trata como destino. */
    @Transactional
    public void unir(String origen, String destino) {
        if (origen == null || destino == null || origen.equals(destino)) throw new IllegalArgumentException("Elegí dos familias distintas.");
        Map<String, String> uniones = uniones();
        if (aplicarUniones(destino, uniones).equals(origen)) throw new IllegalArgumentException("Esas familias ya están unidas al revés.");
        jdbc.update("""
                INSERT INTO familias_foto_union (origen, destino) VALUES (?, ?)
                ON CONFLICT (origen) DO UPDATE SET destino = EXCLUDED.destino, creado_at = now()
                """, origen, aplicarUniones(destino, uniones));
    }

    /** Saca un producto de su familia (quedó mal agrupado): ya no recibe ni presta foto de familia. */
    @Transactional
    public void excluir(long productoId) {
        jdbc.update("UPDATE productos SET familia_foto_excluida = true WHERE id = ?", productoId);
    }
}
