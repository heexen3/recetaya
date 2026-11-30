package cl.recetaya.inventario.model;

/**
 * Ciclo de vida de la reserva de stock de una receta.
 * <pre>
 *  (evento RECETA_EMITIDA)        (dispensación)
 *  ───────────────────► RESERVADA ───────────────► CONSUMIDA
 *                           │
 *                           └──(RECETA_ANULADA)──► LIBERADA  (el stock se devuelve)
 * </pre>
 * Si se dispensa antes de que llegue la reserva, se crea directamente CONSUMIDA;
 * si se anula antes, se crea LIBERADA sin tocar stock. En ambos casos el evento que llegue
 * después encuentra la reserva existente y no hace nada (idempotencia por receta).
 */
public enum EstadoReserva {
    RESERVADA,
    CONSUMIDA,
    LIBERADA
}
