package com.futuratecno.application;

import com.futuratecno.domain.Producto;
import com.futuratecno.domain.Proveedor;
import com.futuratecno.domain.Variante;
import com.futuratecno.infrastructure.ProductoRepository;
import com.futuratecno.infrastructure.ProveedorRepository;
import com.futuratecno.infrastructure.VarianteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StockLocalServiceTest {

    private ProductoRepository productos;
    private VarianteRepository variantes;
    private StockLocalService service;
    private Proveedor local;

    @BeforeEach
    void setUp() {
        productos = mock(ProductoRepository.class);
        variantes = mock(VarianteRepository.class);
        ProveedorRepository proveedores = mock(ProveedorRepository.class);
        local = new Proveedor();
        local.setId(99L);
        local.setNombre("Tecnópolis Local");
        local.setPropio(true);
        Proveedor otro = new Proveedor();
        otro.setId(1L);
        otro.setNombre("Elit");
        when(proveedores.findAll()).thenReturn(List.of(otro, local));
        service = new StockLocalService(productos, variantes, proveedores, mock(PrecioService.class),
                mock(CotizacionService.class), mock(CategoriaService.class));
    }

    private static Producto producto(long id, Proveedor prov) {
        Producto p = new Producto();
        p.setId(id);
        p.setProveedor(prov);
        p.setMarca("Apple");
        p.setModelo("iPhone 16 128GB");
        p.setCategoriaId(7L);
        p.setImagenUrl("https://x/foto.jpg");
        p.setPesoGramos(400);
        return p;
    }

    @Test
    void basadoEnUnProductoCopiaLosDatosYLoReemplaza() {
        Proveedor elit = new Proveedor();
        elit.setNombre("Elit");
        Producto base = producto(5L, elit);
        when(productos.findById(5L)).thenReturn(Optional.of(base));
        Variante vb = new Variante();
        vb.setEspecificaciones("Ficha");
        when(variantes.findByProductoIdAndActivo(5L, true)).thenReturn(List.of(vb));

        service.crear(new StockLocalService.Datos(null, null, null, null, null, new BigDecimal("700"), new BigDecimal("12"), 3, 5L));

        ArgumentCaptor<Producto> p = ArgumentCaptor.forClass(Producto.class);
        verify(productos).save(p.capture());
        assertSame(local, p.getValue().getProveedor());
        assertEquals("iPhone 16 128GB", p.getValue().getModelo());
        assertEquals(7L, p.getValue().getCategoriaId());
        assertEquals("https://x/foto.jpg", p.getValue().getImagenUrl());
        assertEquals(400, p.getValue().getPesoGramos());
        assertEquals(5L, p.getValue().getReemplazaProductoId());
        assertEquals(new BigDecimal("12"), p.getValue().getMargenPorcentaje());
        ArgumentCaptor<Variante> v = ArgumentCaptor.forClass(Variante.class);
        verify(variantes).save(v.capture());
        assertEquals(3, v.getValue().getStock());
        assertEquals("Ficha", v.getValue().getEspecificaciones());
    }

    @Test
    void validaCostoYDatos() {
        assertThrows(IllegalArgumentException.class, () -> service.crear(
                new StockLocalService.Datos("Apple", "iPhone", null, null, null, BigDecimal.ZERO, null, 1, null)));
        assertThrows(IllegalArgumentException.class, () -> service.crear(
                new StockLocalService.Datos("Apple", " ", null, null, null, BigDecimal.TEN, null, 1, null)));
    }

    @Test
    void elStockNuncaQuedaNegativo() {
        Producto p = producto(8L, local);
        when(productos.findById(8L)).thenReturn(Optional.of(p));
        Variante v = new Variante();
        v.setStock(1);
        when(variantes.findByProductoIdAndActivo(8L, true)).thenReturn(List.of(v));
        assertEquals(0, service.moverStock(8L, -5));
        assertEquals(2, service.moverStock(8L, 2));
    }

    @Test
    void noTocaProductosDeMayoristas() {
        Proveedor elit = new Proveedor();
        when(productos.findById(3L)).thenReturn(Optional.of(producto(3L, elit)));
        assertThrows(IllegalArgumentException.class, () -> service.baja(3L));
        assertThrows(IllegalArgumentException.class, () -> service.moverStock(3L, 1));
    }
}
