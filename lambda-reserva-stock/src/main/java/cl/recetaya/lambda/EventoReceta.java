package cl.recetaya.lambda;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Contrato del evento publicado por ms-recetas (SqsPublicadorEventos) en la cola SQS.
 * Ejemplo en events/sqs-receta-emitida.json.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EventoReceta(
        String tipoEvento,
        Long recetaId,
        Long sucursalId,
        String pacienteRut,
        List<Detalle> detalles) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Detalle(Long medicamentoId, String medicamentoNombre, int cantidad) {
    }
}
