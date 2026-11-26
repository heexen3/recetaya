package cl.recetaya.inventario.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record LineaReserva(@NotNull Long medicamentoId, @Min(1) int cantidad) {
}
