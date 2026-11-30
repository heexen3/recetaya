package cl.recetaya.inventario.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/** Reserva el stock de una receta (lo envía la Lambda al procesar RECETA_EMITIDA). */
public record ReservaRecetaRequest(
        @NotNull Long recetaId,
        @NotNull Long sucursalId,
        @NotEmpty @Valid List<LineaReserva> detalles) {
}
