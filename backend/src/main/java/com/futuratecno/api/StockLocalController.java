package com.futuratecno.api;

import com.futuratecno.application.StockLocalService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Admin → Stock del local (V54). Va bajo /api/admin/**, que SecurityConfig ya exige ADMIN. */
@RestController
@RequestMapping("/api/admin/stock-local")
public class StockLocalController {

    private final StockLocalService service;

    public StockLocalController(StockLocalService service) { this.service = service; }

    @GetMapping
    public ResponseEntity<?> listar() { return ResponseEntity.ok(service.listar()); }

    @GetMapping("/buscar-base")
    public ResponseEntity<?> buscarBase(@RequestParam(defaultValue = "") String q) {
        return ResponseEntity.ok(service.buscarBase(q));
    }

    @PostMapping
    public ResponseEntity<?> crear(@RequestBody StockLocalService.Datos datos) {
        return ResponseEntity.ok(Map.of("id", service.crear(datos), "mensaje", "Producto agregado al stock del local."));
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> editar(@PathVariable Long id, @RequestBody StockLocalService.Datos datos) {
        service.editar(id, datos);
        return ResponseEntity.ok(Map.of("mensaje", "Guardado."));
    }

    @PostMapping("/{id}/stock")
    public ResponseEntity<?> moverStock(@PathVariable Long id, @RequestBody Map<String, Integer> body) {
        Integer delta = body.get("delta");
        if (delta == null) throw new IllegalArgumentException("Falta la cantidad.");
        return ResponseEntity.ok(Map.of("stock", service.moverStock(id, delta)));
    }

    @PostMapping("/{id}/dejar-de-reemplazar")
    public ResponseEntity<?> dejarDeReemplazar(@PathVariable Long id) {
        service.dejarDeReemplazar(id);
        return ResponseEntity.ok(Map.of("mensaje", "Ya no reemplaza al producto del proveedor."));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> baja(@PathVariable Long id) {
        service.baja(id);
        return ResponseEntity.ok(Map.of("mensaje", "Producto dado de baja del local."));
    }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<?> invalido(RuntimeException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }
}
