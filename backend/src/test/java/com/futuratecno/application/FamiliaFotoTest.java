package com.futuratecno.application;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FamiliaFotoTest {

    private static String clave(String marca, String modelo) { return FamiliaFoto.de(marca, modelo, null).clave(); }
    private static String clave(String marca, String modelo, String cat) { return FamiliaFoto.de(marca, modelo, cat).clave(); }

    @Test
    void lasDosSurfaceDelEjemploSonLaMismaFamilia() {
        var a = FamiliaFoto.de("Microsoft", "notebook Surface Laptop 8th Edition EP2-60881 Snapdragon X2 Plus X2P-64-100 512GB SSD 16GB RAM 15' 3K+ PixelSense Flow Touch 120Hz Platinum", null);
        var b = FamiliaFoto.de("Microsoft", "Surface Laptop EP2-59285 Snapdragon X2 Elite X2E-80-100 1TB SSD 16GB RAM 13.8' 2K PixelSense Flow Touch 120Hz Platinum", null);
        assertEquals("fam1|microsoft|surface laptop", a.clave());
        assertEquals(a.clave(), b.clave());
        assertEquals("Microsoft · Surface Laptop", a.nombre());
        assertEquals("Apple · iPhone 16 Pro", FamiliaFoto.de("Apple", "iPhone 16 Pro 256GB", null).nombre());
    }

    @Test
    void notebooksIgnoranProcesadorDiscoMemoriaYPantalla() {
        assertEquals("fam1|hp|omnibook 3", clave("HP", "HP OmniBook 3 16-bv0107st AMD Ryzen AI 7 445 2TB SSD 32GB RAM 16' WUXGA Glacier Silver"));
        assertEquals("fam1|hp|omnibook 5", clave("HP", "HP OmniBook 5 16-cg0070 AMD Ryzen AI 7 445 1TB SSD 16GB RAM 16' WUXGA Touch Silver"));
        assertEquals("fam1|hp|omnibook 5", clave("HP", "HP OmniBook 5 16 Intel Core Ultra 7 355U 1TB SSD 64GB RAM 16' 2K IPS Copilot+ Silver"));
        assertEquals("fam1|dell|plus 14", clave("Dell", "Dell Plus 14 LDB04250-7137BLU-PUS Intel Core Ultra 7 256V 1TB SSD 16GB DDR5 14' WUXGA Touch Ice Blue"));
        assertEquals(clave("Apple", "MacBook Air 13 M3 8GB 256GB"), clave("Apple", "MacBook Air 13 M3 16GB 512GB"));
    }

    @Test
    void sinLineaReconocibleNoHayFamilia() {
        assertEquals("", clave("Dell", "Dell DC15250-7292BLK Intel Core i7-1355U 512GB SSD 16GB RAM 15.6' FHD Touch"));
        assertEquals("", clave("", "Galaxy A16"));
    }

    @Test
    void celularesIgnoranCapacidadYConectividadPeroNoLaVersion() {
        assertEquals("fam1|samsung|galaxy a16", clave("Samsung", "Samsung Galaxy A16 128GB 4GB 5G"));
        assertEquals(clave("Samsung", "Galaxy A16 256GB 8GB 4G Black"), clave("Samsung", "Samsung Galaxy A16 128GB 4GB 5G"));
        assertNotEquals(clave("Samsung", "Galaxy A16 128GB"), clave("Samsung", "Galaxy A15 128GB"));
        assertNotEquals(clave("Apple", "iPhone 16 128GB"), clave("Apple", "iPhone 16 Pro 128GB"));
        assertNotEquals(clave("Apple", "iPhone 16 Pro 256GB"), clave("Apple", "iPhone 16 Pro Max 256GB"));
        assertEquals("fam1|motorola|g04", clave("Motorola", "Moto G04 64GB 4GB"));
        assertEquals("fam1|motorola|g04", clave("Motorola", "Motorola G04 4G 64GB / 4GB RAM"));
        assertEquals("fam1|apple|iphone 16 pro", clave("Apple", "iPhone 16 Pro 256 GB Desert Titanium"));
    }

    @Test
    void monitoresYTvConservanElTamano() {
        assertNotEquals(clave("Samsung", "Monitor Samsung Odyssey G5 27' QHD 165Hz"),
                clave("Samsung", "Monitor Samsung Odyssey G5 32' QHD 165Hz"));
        assertNotEquals(clave("LG", "UltraGear 24' FHD", "Monitores"), clave("LG", "UltraGear 27' FHD", "Monitores"));
    }

    @Test
    void codigosDeParte() {
        assertTrue(FamiliaFoto.esCodigoDeParte("EP2-60881"));
        assertTrue(FamiliaFoto.esCodigoDeParte("82XV00ABC"));
        assertFalse(FamiliaFoto.esCodigoDeParte("A16"));
        assertFalse(FamiliaFoto.esCodigoDeParte("G04"));
    }

    @Test
    void colorUnicoSoloSiDiceUnoSolo() {
        assertEquals("", FamiliaFotoService.colorUnico("S26 FE 128GB Graphite / Blueberry"));
        assertEquals("", FamiliaFotoService.colorUnico("Galaxy A16 128GB"));
        assertEquals("negro", FamiliaFotoService.colorUnico("Galaxy A16 128GB Black"));
        assertEquals("", FamiliaFotoService.colorUnico("16/512GB"));
    }
}
