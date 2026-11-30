package cl.recetaya.inventario.controller;

import cl.recetaya.inventario.dto.ConsumoReservaRequest;
import cl.recetaya.inventario.dto.ReservaRecetaRequest;
import cl.recetaya.inventario.dto.ReservaResponse;
import cl.recetaya.inventario.service.ReservaService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Reservas de stock por receta.
 * <ul>
 *   <li>POST /api/reservas: reservar (Lambda, evento RECETA_EMITIDA). 201 creada, 200 si ya existía.</li>
 *   <li>POST /api/reservas/receta/{id}/consumir: dispensación (ms-dispensacion).</li>
 *   <li>POST /api/reservas/receta/{id}/liberar: anulación (Lambda, evento RECETA_ANULADA).</li>
 *   <li>GET  /api/reservas/receta/{id}: consulta.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/reservas")
public class ReservaController {

    private final ReservaService service;

    public ReservaController(ReservaService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<ReservaResponse> reservar(@Valid @RequestBody ReservaRecetaRequest req) {
        ReservaResponse r = service.reservar(req);
        return ResponseEntity.status("YA_EXISTIA".equals(r.operacion()) ? HttpStatus.OK : HttpStatus.CREATED).body(r);
    }

    @GetMapping("/receta/{recetaId}")
    public ReservaResponse obtener(@PathVariable Long recetaId) {
        return service.obtener(recetaId);
    }

    @PostMapping("/receta/{recetaId}/consumir")
    public ReservaResponse consumir(@PathVariable Long recetaId, @Valid @RequestBody ConsumoReservaRequest req) {
        return service.consumir(recetaId, req);
    }

    @PostMapping("/receta/{recetaId}/liberar")
    public ReservaResponse liberar(@PathVariable Long recetaId) {
        return service.liberar(recetaId);
    }
}
