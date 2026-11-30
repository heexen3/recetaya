package cl.recetaya.recetas.controller;

import cl.recetaya.recetas.dto.RecetaRequest;
import cl.recetaya.recetas.dto.RecetaResponse;
import cl.recetaya.recetas.model.EstadoReceta;
import cl.recetaya.recetas.service.RecetaService;
import static cl.recetaya.recetas.security.RolValidator.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/recetas")
public class RecetaController {

    private final RecetaService service;

    public RecetaController(RecetaService service) {
        this.service = service;
    }

    @GetMapping
    public List<RecetaResponse> listar() {
        return service.listar();
    }

    @GetMapping("/{id}")
    public RecetaResponse obtener(@PathVariable Long id) {
        return service.obtener(id);
    }

    @GetMapping("/paciente")
    public List<RecetaResponse> buscarPorPaciente(@RequestParam String rut) {
        return service.buscarPorPaciente(rut);
    }

    @GetMapping("/estado")
    public List<RecetaResponse> buscarPorEstado(@RequestParam EstadoReceta estado) {
        return service.buscarPorEstado(estado);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RecetaResponse emitir(@RequestHeader(value = HEADER_ROL, required = false) String rol,
                                 @Valid @RequestBody RecetaRequest req) {
        requerir(rol, MEDICO); // solo un médico emite recetas
        return service.emitir(req);
    }

    @RequestMapping(value = "/{id}/dispensar", method = {RequestMethod.PATCH, RequestMethod.PUT})
    public RecetaResponse dispensar(@RequestHeader(value = HEADER_ROL, required = false) String rol,
                                    @PathVariable Long id) {
        requerir(rol, FARMACEUTICO); // lo invoca ms-dispensacion propagando el rol del farmacéutico
        return service.marcarDispensada(id);
    }

    @RequestMapping(value = "/{id}/anular", method = {RequestMethod.PATCH, RequestMethod.PUT})
    public RecetaResponse anular(@RequestHeader(value = HEADER_ROL, required = false) String rol,
                                 @PathVariable Long id) {
        requerir(rol, MEDICO);
        return service.anular(id);
    }
}
