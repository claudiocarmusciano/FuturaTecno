package com.futuratecno.application;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Familia de foto: marca + línea comercial de un artículo, sin lo que no cambia cómo se ve en la foto
 * (acordado con el usuario el 2026-12-02). "Surface Laptop 8th Edition EP2-60881 Snapdragon X2 Plus
 * 512GB 16GB 15' 3K+ Platinum" y "Surface Laptop EP2-59285 Snapdragon X2 Elite 1TB 13.8' 2K Platinum"
 * son la misma familia: Microsoft · Surface Laptop.
 *
 * <p>Se recorre el nombre palabra por palabra y se corta en la primera que ya es ficha técnica
 * (procesador, disco, memoria, pantalla, conectividad); los códigos de parte se saltean. Lo que
 * cambia el aspecto se conserva: Pro/Max/Plus/Ultra/Mini/FE, generación y número de modelo.
 * El color no entra en la clave: se maneja aparte, como en {@link ImagenManualService}.
 *
 * <p>En notebooks y celulares el tamaño de pantalla se ignora; en monitores y TV se conserva,
 * porque un 24" y un 34" curvo no se ven iguales. Determinista y versionada ("fam1|…"), como
 * {@link IdentidadProductoService}: ni IA ni similitud de texto.
 */
public final class FamiliaFoto {

    private FamiliaFoto() {}

    static final String PREFIJO = "fam1";

    /** Clave y nombre visible. La clave es vacía si no queda una línea que identifique al artículo. */
    public record Resultado(String clave, String nombre) {
        public boolean vacia() { return clave.isEmpty(); }
    }

    /** Palabras genéricas al principio del nombre ("notebook Surface Laptop…"): no son parte de la línea. */
    private static final Set<String> GENERICAS_INICIALES = Set.of(
            "NOTEBOOK", "NOTEBOOKS", "CELULAR", "SMARTPHONE", "TELEFONO", "TABLET", "MONITOR",
            "SMARTWATCH", "RELOJ", "AURICULARES", "AURICULAR", "PARLANTE", "TV", "TELEVISOR", "SMART");

    /** Desde acá empieza la ficha técnica: se corta. */
    private static final Set<String> CORTE = Set.of(
            "SNAPDRAGON", "INTEL", "AMD", "RYZEN", "MEDIATEK", "HELIO", "DIMENSITY", "EXYNOS", "UNISOC",
            "TIGER", "KIRIN", "CELERON", "PENTIUM", "ATHLON", "CORE", "I3", "I5", "I7", "I9",
            "M1", "M2", "M3", "M4", "M5", "CHIP", "PROCESADOR",
            "RAM", "SSD", "HDD", "EMMC", "NVME", "MEMORIA", "ALMACENAMIENTO", "UNIFIED",
            "FHD", "UHD", "QHD", "WQHD", "WUXGA", "WQXGA", "WXGA", "HD", "HD+", "FHD+", "2K", "2.5K", "2.8K",
            "3K", "3K+", "4K", "5K", "8K", "OLED", "AMOLED", "IPS", "LCD", "LED", "TN", "VA", "RETINA",
            "PIXELSENSE", "TOUCH", "TACTIL", "TOUCHSCREEN", "PANTALLA", "CURVO", "CURVED",
            "4G", "5G", "LTE", "WIFI", "WI-FI", "DUAL", "SIM", "ESIM", "NFC", "BLUETOOTH",
            "REFURBISHED", "REACONDICIONADO", "CPO", "OPEN", "BOX", "CON", "WITH", "+", "/", "-", "|", "(", "·");

    /** Palabras que solo se descartan, sin cortar: "8th Edition" no cambia la foto de un Surface. */
    private static final Set<String> DESCARTAR = Set.of("EDITION", "EDICION", "NUEVO", "NEW", "ORIGINAL");

    private static final Pattern ORDINAL = Pattern.compile("\\d+(ST|ND|RD|TH|VA|DA|RA|TA|MA|NA)");
    private static final Pattern CAPACIDAD = Pattern.compile("\\d+(?:[.,]\\d+)?(GB|TB|MB|MAH|W|HZ|MP)");
    private static final Pattern NUMERO = Pattern.compile("\\d+(?:[.,]\\d+)?");
    private static final Pattern PULGADAS = Pattern.compile("(\\d+(?:[.,]\\d+)?)(?:'|\"|”|''|IN|PULG|PULGADAS)");
    private static final Pattern MONITOR_O_TV = Pattern.compile("MONITOR|TELEVIS|\\bTV\\b|SMART TV|PANTALLA");

    /** Un código de parte: letras y números mezclados y largo, o con guion y números (EP2-60881, 82XV00ABC). */
    static boolean esCodigoDeParte(String t) {
        boolean letra = t.chars().anyMatch(Character::isLetter), digito = t.chars().anyMatch(Character::isDigit);
        if (!letra || !digito) return t.contains("-") && digito && t.length() >= 6;
        return t.contains("-") || t.length() >= 7;
    }

    public static Resultado de(String marca, String modelo, String categoria) {
        String m = norm(marca);
        String texto = IdentidadProductoService.sinColores(modelo == null ? "" : modelo);
        boolean conservaTamano = MONITOR_O_TV.matcher(norm(categoria) + " " + texto).find();

        // Separa símbolos que cortan ("16GB/512GB", "(2024)") y pulgadas pegadas ("15'").
        texto = texto.replace("(", " ( ").replace(")", " ) ").replace("/", " / ").replace("|", " | ")
                .replace("·", " · ").replace(",", " , ").replaceAll("\\s+", " ").trim();
        String[] tokens = texto.isEmpty() ? new String[0] : texto.split(" ");

        List<String> linea = new ArrayList<>();
        for (int i = 0; i < tokens.length; i++) {
            String t = tokens[i];
            if (t.equals(",")) break;
            if (linea.isEmpty() && (GENERICAS_INICIALES.contains(t) || (!m.isEmpty() && t.equals(m)))) continue;
            // "Motorola Moto G04" y "Motorola G04" son lo mismo.
            if (linea.isEmpty() && m.equals("MOTOROLA") && t.equals("MOTO")) continue;
            if (CORTE.contains(t) || CAPACIDAD.matcher(t).matches()) break;
            if (DESCARTAR.contains(t) || ORDINAL.matcher(t).matches()) continue;
            var pulg = PULGADAS.matcher(t);
            if (pulg.matches()) {
                if (conservaTamano) { linea.add(pulg.group(1).replace(',', '.')); continue; }
                break;
            }
            if (NUMERO.matcher(t).matches()) {
                // "16 GB" separado es capacidad.
                if (i + 1 < tokens.length && CAPACIDAD.matcher(t + tokens[i + 1]).matches()) break;
                // Un número suelto de 10 a 99 después de otro número es la pantalla ("OmniBook 5 16").
                double n = Double.parseDouble(t.replace(',', '.'));
                boolean yaHayNumero = linea.stream().anyMatch(x -> x.chars().anyMatch(Character::isDigit));
                if (yaHayNumero && n >= 10 && n < 100 && !conservaTamano) break;
            }
            if (esCodigoDeParte(t)) continue;
            linea.add(t);
        }
        // Las palabras sueltas al final que no identifican ("Laptop Platinum" ya sin color) quedan igual.
        String claveLinea = String.join(" ", linea).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9. ]", "").trim();
        String claveMarca = m.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        // Hace falta una línea con al menos 3 letras o números: "Dell" + "" no es una familia.
        if (claveMarca.isEmpty() || claveLinea.replaceAll("[^a-z0-9]", "").length() < 3) return new Resultado("", "");
        String nombre = titulo(marca) + " · " + comoEnElOriginal(linea, modelo);
        return new Resultado(PREFIJO + "|" + claveMarca + "|" + claveLinea, nombre);
    }

    /** El nombre visible con la escritura del producto ("iPhone", "OmniBook"); si no la encuentra, en formato título. */
    private static String comoEnElOriginal(List<String> linea, String modelo) {
        Map<String, String> originales = new HashMap<>();
        for (String w : (modelo == null ? "" : modelo).split("\\s+")) originales.putIfAbsent(norm(w), w);
        List<String> salida = new ArrayList<>();
        for (String t : linea) salida.add(originales.getOrDefault(t, titulo(t)));
        return String.join(" ", salida);
    }

    private static String norm(String s) {
        if (s == null) return "";
        return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toUpperCase(Locale.ROOT).trim();
    }

    /** "SURFACE LAPTOP" → "Surface Laptop"; deja como están las palabras con números ("A16", "G04"). */
    private static String titulo(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (String w : s.trim().split("\\s+")) {
            if (w.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            boolean conNumero = w.chars().anyMatch(Character::isDigit);
            boolean sigla = w.length() <= 2;
            sb.append(conNumero || sigla ? w.toUpperCase(Locale.ROOT)
                    : w.substring(0, 1).toUpperCase(Locale.ROOT) + w.substring(1).toLowerCase(Locale.ROOT));
        }
        return sb.toString();
    }
}
