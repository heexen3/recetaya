package cl.recetaya.dispensacion.service;

import cl.recetaya.dispensacion.dto.*;
import cl.recetaya.dispensacion.exception.DispensacionException;
import cl.recetaya.dispensacion.exception.RecursoNoEncontradoException;
import cl.recetaya.dispensacion.model.DetalleDispensacion;
import cl.recetaya.dispensacion.model.Dispensacion;
import cl.recetaya.dispensacion.repository.DispensacionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import cl.recetaya.dispensacion.security.RolValidator;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;

@Service
public class DispensacionService {

    private static final Logger log = LoggerFactory.getLogger(DispensacionService.class);

    private final DispensacionRepository repo;
    private final RestTemplate restTemplate;
    private final String inventarioUrl;
    private final String recetasUrl;

    public DispensacionService(DispensacionRepository repo,
                               RestTemplate restTemplate,
                               @Value("${app.ms-inventario.url}") String inventarioUrl,
                               @Value("${app.ms-recetas.url}") String recetasUrl) {
        this.repo = repo;
        this.restTemplate = restTemplate;
        this.inventarioUrl = inventarioUrl;
        this.recetasUrl = recetasUrl;
    }

    @Transactional(readOnly = true)
    public List<DispensacionResponse> listar() {
        return repo.findAll().stream().map(DispensacionResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public DispensacionResponse obtener(Long id) {
        return DispensacionResponse.from(buscar(id));
    }

    @Transactional(readOnly = true)
    public List<DispensacionResponse> buscarPorReceta(Long recetaId) {
        return repo.findByRecetaId(recetaId).stream().map(DispensacionResponse::from).toList();
    }

    /**
     * Registra una dispensación:
     * 0. Verifica que la receta esté EMITIDA (GET /api/recetas/{id}).
     * 1. Para cada detalle, descuenta stock en ms-inventario (PUT /api/stock/reservar).
     * 2. Marca la receta como DISPENSADA en ms-recetas (PUT /api/recetas/{id}/dispensar).
     * 3. Persiste el registro de dispensación.
     */
    @Transactional
    public DispensacionResponse dispensar(DispensacionRequest req, String rol, String usuario) {
        HttpHeaders headers = cabecerasIdentidad(rol, usuario);

        // 0. Validar la receta ANTES de tocar el stock (evita descontar stock de una receta
        //    ya dispensada/anulada, que luego sería rechazada con 409 sin compensación)
        verificarRecetaDispensable(headers, req.recetaId());
        // 1. Descontar stock por cada medicamento
        for (DetalleDispensacionRequest detalle : req.detalles()) {
            descontarStock(headers, req.sucursalId(), detalle.medicamentoId(), detalle.cantidadDispensada());
        }

        // 2. Marcar receta como DISPENSADA
        marcarRecetaDispensada(headers, req.recetaId());

        // 3. Persistir dispensación
        Dispensacion dispensacion = new Dispensacion();
        dispensacion.setRecetaId(req.recetaId());
        dispensacion.setSucursalId(req.sucursalId());
        dispensacion.setFarmaceuticoNombre(req.farmaceuticoNombre());

        req.detalles().forEach(d -> {
            DetalleDispensacion detalle = new DetalleDispensacion();
            detalle.setMedicamentoId(d.medicamentoId());
            detalle.setMedicamentoNombre(d.medicamentoNombre());
            detalle.setCantidadDispensada(d.cantidadDispensada());
            dispensacion.agregarDetalle(detalle);
        });

        return DispensacionResponse.from(repo.save(dispensacion));
    }

    /** Consulta la receta en ms-recetas y exige que esté EMITIDA. */
    @SuppressWarnings("unchecked")
    private void verificarRecetaDispensable(HttpHeaders headers, Long recetaId) {
        String url = recetasUrl + "/api/recetas/" + recetaId;
        Map<String, Object> receta;
        try {
            receta = restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), Map.class).getBody();
        } catch (HttpClientErrorException.NotFound ex) {
            throw new RecursoNoEncontradoException("Receta " + recetaId + " no existe en ms-recetas");
        } catch (Exception ex) {
            throw new DispensacionException("Error al comunicarse con ms-recetas: " + ex.getMessage());
        }
        Object estado = receta == null ? null : receta.get("estado");
        if (!"EMITIDA".equals(estado)) {
            throw new DispensacionException("La receta " + recetaId + " no puede ser dispensada (estado " + estado + ")");
        }
    }

    /** Llamada síncrona a ms-inventario para descontar stock. */
    private void descontarStock(HttpHeaders headers, Long sucursalId, Long medicamentoId, int cantidad) {
        String url = inventarioUrl + "/api/stock/reservar";
        Map<String, Object> body = Map.of(
                "medicamentoId", medicamentoId,
                "sucursalId", sucursalId,
                "cantidad", cantidad);
        try {
            restTemplate.exchange(url, HttpMethod.PUT, new HttpEntity<>(body, headers), Void.class);
            log.info("Stock descontado: medicamento={} sucursal={} cantidad={}", medicamentoId, sucursalId, cantidad);
        } catch (HttpClientErrorException.Conflict ex) {
            throw new DispensacionException("Stock insuficiente para medicamento " + medicamentoId
                    + " en sucursal " + sucursalId);
        } catch (HttpClientErrorException.NotFound ex) {
            throw new DispensacionException("No hay registro de stock para medicamento " + medicamentoId
                    + " en sucursal " + sucursalId);
        } catch (Exception ex) {
            throw new DispensacionException("Error al comunicarse con ms-inventario: " + ex.getMessage());
        }
    }

    /** Llamada síncrona a ms-recetas para marcar como dispensada. */
    private void marcarRecetaDispensada(HttpHeaders headers, Long recetaId) {
        String url = recetasUrl + "/api/recetas/" + recetaId + "/dispensar";
        try {
            restTemplate.exchange(url, HttpMethod.PUT, new HttpEntity<>(headers), Void.class);
            log.info("Receta {} marcada como DISPENSADA", recetaId);
        } catch (HttpClientErrorException.NotFound ex) {
            throw new RecursoNoEncontradoException("Receta " + recetaId + " no existe en ms-recetas");
        } catch (HttpClientErrorException.Conflict ex) {
            throw new DispensacionException("La receta " + recetaId + " no puede ser dispensada (estado inválido)");
        } catch (Exception ex) {
            throw new DispensacionException("Error al comunicarse con ms-recetas: " + ex.getMessage());
        }
    }

    /** Propaga la identidad del usuario (inyectada por el API Gateway) a los otros microservicios. */
    private HttpHeaders cabecerasIdentidad(String rol, String usuario) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (rol != null) headers.set(RolValidator.HEADER_ROL, rol);
        if (usuario != null) headers.set(RolValidator.HEADER_USUARIO, usuario);
        return headers;
    }

    private Dispensacion buscar(Long id) {
        return repo.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("Dispensación " + id + " no existe"));
    }
}
