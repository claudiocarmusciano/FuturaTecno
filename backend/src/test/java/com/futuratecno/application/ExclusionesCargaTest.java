package com.futuratecno.application;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ExclusionesCargaTest {
    private static String m(String marca, String modelo) { return ExclusionesCarga.motivo(marca, modelo, null, null, null); }

    @Test
    void descartaAccesoriosChicosLavarropasYReplicas() {
        assertNotNull(m("Apple", "Funda Silicona iPhone 17 Pro MagSafe"));
        assertNotNull(m("Generic", "Enchufe 40W AAA+ Pata Americana"));
        assertNotNull(m("Apple", "Cable USB-A a Lightning 1m"));
        assertNotNull(m("Apple", "MagSafe 3 30W Air"));
        assertNotNull(m("Samsung", "Cargador 25W USB-C"));
        assertNotNull(m("Spigen", "Vidrio Templado Galaxy S25"));
        assertNotNull(m("Apple", "Correa Sport Band 46mm"));
        assertNotNull(m("Samsung", "Lavarropas WA80CG4240BW 8KG"));
        assertNotNull(m("Lavarropas", "Samsung WA80CG4240BW 8KG"));
        assertNotNull(m("Apple", "AirPods Pro 2 Réplica"));
        assertNotNull(m("Rolex", "Submariner 1:1"));
        assertNotNull(m("Accesorios", "Funda Galaxy A55"));
    }

    @Test
    void cargaLoQueSoloMencionaUnAccesorioYLosDeValor() {
        assertNull(m("HP", "Notebook 15 i5 16GB 512GB con cargador"));
        assertNull(m("Apple", "iPhone 17 Pro 256GB compatible MagSafe"));
        assertNull(m("Apple", "Pencil USB-C"));
        assertNull(m("Apple", "AirTag Pack x4"));
        assertNull(m("Sony", "PlayStation 5 DualSense Wireless Controller Black"));
        assertNull(m("Logitech", "Volante G923 Xbox"));
        assertNull(m("Xiaomi", "Smart Band 9"));
        assertNull(m("Corsair", "Fuente RM850x 850W 80 Plus Gold"));
        assertNull(m("JBL", "Xtreme 5 130W Negro"));
        assertNull(m("Fujifilm", "Film Instax Mini 12 Repuesto X20U"));
    }

    @Test
    void electrodomesticosNoSeCargan() {
        assertNotNull(m("Xiaomi", "Smart Air Fryer 6.5L"));
        assertNotNull(m("Philips", "Freidora de aire 4L"));
        assertNotNull(m("Samsung", "Heladera No Frost 382L"));
        assertNotNull(m("BGH", "Microondas 20L Digital"));
        assertNotNull(m("Xiaomi", "Robot Aspirador X20+"));
        assertNotNull(m("Xiaomi", "Mi Robot Vacuum S10"));
        assertNotNull(m("Liliana", "Ventilador de pie 20\""));
        assertNotNull(m("Peabody", "Calefactor infrarrojo 1200W"));
        assertNotNull(ExclusionesCarga.motivo("Atma", "MX-2000", null, null, "Electrodomésticos"));
    }

    @Test
    void cuidadoPersonalDysonYTecladosDeIpadNoSeCargan() {
        assertNotNull(m("Dyson", "Secador de pelo Supersonic"));
        assertNotNull(m("Dyson", "V15 Detect Absolute"));
        assertNotNull(m("Philips", "Afeitadora Serie 5000"));
        assertNotNull(m("Gama", "Planchita de pelo Elegance"));
        assertNotNull(m("Remington", "Cortadora de pelo HC5150"));
        assertNotNull(m("Xiaomi", "Hair Clipper 2"));
        assertNotNull(m("Apple", "Magic Keyboard iPad Air 13\" White"));
        assertNotNull(m("Apple", "Smart Keyboard Folio iPad Pro 11"));
        assertNull(m("Apple", "Magic Keyboard Touch ID Español"));
        assertNull(m("Apple", "iPad Air M3 11 128GB"));
        assertNotNull(m("Samsung", "Secadora de ropa 8kg"));
    }

    @Test
    void sinCajaOCajaDanadaSeDescarta() {
        assertTrue(ExclusionesCarga.sinCajaOCajaDanada("iPhone 15 128GB (Caja Dañada)"));
        assertTrue(ExclusionesCarga.sinCajaOCajaDanada("Galaxy A15", "Galaxy A15 4/128 SIN CAJA"));
        assertTrue(ExclusionesCarga.sinCajaOCajaDanada("Redmi Note 13 s/caja"));
        assertTrue(ExclusionesCarga.sinCajaOCajaDanada("PS5 Slim - caja rota"));
        assertTrue(ExclusionesCarga.sinCajaOCajaDanada(null, "Switch OLED damaged box"));
        assertFalse(ExclusionesCarga.sinCajaOCajaDanada("Caja de sonido JBL Go 4"));
        assertFalse(ExclusionesCarga.sinCajaOCajaDanada("iPhone 15 128GB", "Sellado en caja"));
    }

    @Test
    void usadosYTesterSeDescartan() {
        assertTrue(ExclusionesCarga.sinCajaOCajaDanada("iPhone 14 Pro 128GB Tester"));
        assertTrue(ExclusionesCarga.sinCajaOCajaDanada("iPhone 13 128GB", null, "{condicion=Usado}"));
        assertTrue(ExclusionesCarga.sinCajaOCajaDanada("Galaxy S23 256GB USADO"));
        assertTrue(ExclusionesCarga.sinCajaOCajaDanada("iPhone 15 Pro (Pre-owned)"));
        assertTrue(ExclusionesCarga.sinCajaOCajaDanada("Moto G84 Reacondicionado"));
        assertTrue(ExclusionesCarga.sinCajaOCajaDanada("iPhone 12 64GB Semi Nuevo"));
        assertFalse(ExclusionesCarga.sinCajaOCajaDanada("iPhone 16 128GB", "Nuevo sellado"));
        assertFalse(ExclusionesCarga.sinCajaOCajaDanada("Galaxy A16 4/128 Black"));
    }

    @Test
    void loQueSoloSeParecesSeCarga() {
        assertNull(m("Cooler Master", "Ventilador 120mm ARGB"));
        assertNull(m("Lenovo", "IdeaPad Slim 3 con ventilador silencioso"));
        assertNull(ExclusionesCarga.motivo("Lenovo", "IdeaPad 1", null, null, "Notebooks > Consumo"));
    }
}
