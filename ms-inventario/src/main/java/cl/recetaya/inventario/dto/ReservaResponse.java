package cl.recetaya.inventario.dto;

import cl.recetaya.inventario.model.Reserva;

import java.time.LocalDateTime;
import java.util.List;

/**
 * @param operacion qué hizo la última llamada:
 *                  RESERVADA, YA_EXISTIA, RESERVA_CONSUMIDA, DESCUENTO_DIRECTO, LIBERADA, CONSULTA
 */
public record ReservaResponse(
        Long id,
        Long recetaId,
        Long sucursalId,
        String estado,
        LocalDateTime actualizada,
        List<LineaReserva> detalles,
        String operacion) {

    public static ReservaResponse from(Reserva r, String operacion) {
        return new ReservaResponse(r.getId(), r.getRecetaId(), r.getSucursalId(), r.getEstado().name(),
                r.getActualizada(),
                r.getDetalles().stream().map(d -> new LineaReserva(d.getMedicamentoId(), d.getCantidad())).toList(),
                operacion);
    }
}
