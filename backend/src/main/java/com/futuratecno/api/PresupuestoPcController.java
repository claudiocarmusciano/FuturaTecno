package com.futuratecno.api;

import com.futuratecno.application.PresupuestoPcService;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class PresupuestoPcController {
    private final PresupuestoPcService service;
    private final com.futuratecno.application.LimitadorIntentos limitador;

    public PresupuestoPcController(PresupuestoPcService service, com.futuratecno.application.LimitadorIntentos limitador) {
        this.service = service;
        this.limitador = limitador;
    }

    @GetMapping("/api/presupuestos")
    public List<Map<String, Object>> mios(Principal principal) { return service.mios(principal.getName()); }

    @PostMapping("/api/presupuestos")
    public Map<String, Object> crear(Principal principal, @RequestBody Map<String, Object> body) {
        return service.guardar(principal.getName(), null, body);
    }

    @PutMapping("/api/presupuestos/{id}")
    public Map<String, Object> actualizar(Principal principal, @PathVariable Long id, @RequestBody Map<String, Object> body) {
        return service.guardar(principal.getName(), id, body);
    }

    @DeleteMapping("/api/presupuestos/{id}")
    public ResponseEntity<Void> borrar(Principal principal, @PathVariable Long id) {
        service.borrar(principal.getName(), id);
        return ResponseEntity.noContent().build();
    }

    /** Público: el invitado también imprime. Tope por IP para que no se use para llenar la base. */
    @PostMapping("/api/presupuestos/impresion")
    public ResponseEntity<?> imprimir(Principal principal, @RequestBody Map<String, Object> body,
                                      jakarta.servlet.http.HttpServletRequest http) {
        if (!limitador.permitir("presupuesto-ip:" + http.getRemoteAddr(), 30, java.time.Duration.ofHours(1)))
            return ResponseEntity.status(429).body(Map.of("error", "Demasiados presupuestos seguidos. Probá en un rato."));
        return ResponseEntity.ok(service.imprimir(principal != null ? principal.getName() : null, body));
    }

    @GetMapping("/api/admin/presupuestos")
    public List<Map<String, Object>> todos() { return service.todos(); }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> errorValidacion(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }
}
