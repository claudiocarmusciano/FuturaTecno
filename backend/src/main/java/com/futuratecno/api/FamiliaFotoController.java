package com.futuratecno.api;

import com.futuratecno.application.FamiliaFotoService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Admin → Imágenes → "Por familia". Va bajo /api/admin/**, que SecurityConfig ya exige ADMIN. */
@RestController
@RequestMapping("/api/admin/familias-foto")
public class FamiliaFotoController {

    private final FamiliaFotoService service;

    public FamiliaFotoController(FamiliaFotoService service) { this.service = service; }

    @GetMapping
    public ResponseEntity<?> sinFoto() { return ResponseEntity.ok(service.sinFoto()); }

    @PostMapping("/asignar")
    public ResponseEntity<?> asignar(@RequestBody Map<String, String> body) {
        int n = service.asignar(body.get("clave"), body.get("color"), body.get("url"));
        return ResponseEntity.ok(Map.of("actualizados", n, "mensaje", "Foto aplicada a " + n + " producto(s)."));
    }

    @PostMapping("/unir")
    public ResponseEntity<?> unir(@RequestBody Map<String, String> body) {
        service.unir(body.get("origen"), body.get("destino"));
        return ResponseEntity.ok(Map.of("mensaje", "Familias unidas."));
    }

    @PostMapping("/excluir/{productoId}")
    public ResponseEntity<?> excluir(@PathVariable long productoId) {
        service.excluir(productoId);
        return ResponseEntity.ok(Map.of("mensaje", "Producto sacado de la familia."));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<?> invalido(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }
}
