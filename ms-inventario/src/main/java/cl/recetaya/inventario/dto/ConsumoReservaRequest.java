package cl.recetaya.inventario.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/** Lo que efectivamente se entrega en farmacia (lo envía ms-dispensacion). */
public record ConsumoReservaRequest(
        @NotNull Long sucursalId,
        @NotEmpty @Valid List<LineaReserva> detalles) {
}
