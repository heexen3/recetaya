package cl.recetaya.lambda;

import java.util.List;

/** Acceso a las reservas de ms-inventario (a través del API Gateway). Interfaz para probar el handler sin red. */
public interface InventarioClient {

    /**
     * Reserva (descuenta) el stock de toda la receta en una sola operación atómica e idempotente.
     *
     * @return operación realizada por inventario (RESERVADA o YA_EXISTIA)
     * @throws ReservaRechazadaException si inventario la rechaza (stock insuficiente / inexistente)
     */
    String reservar(long recetaId, long sucursalId, List<EventoReceta.Detalle> detalles);

    /**
     * Libera la reserva de una receta anulada (devuelve el stock). Idempotente.
     *
     * @return operación realizada (LIBERADA o YA_EXISTIA)
     */
    String liberar(long recetaId);

    /** Rechazo de negocio (HTTP 404/409): reintentar no lo soluciona. */
    class ReservaRechazadaException extends RuntimeException {
        public ReservaRechazadaException(String mensaje) {
            super(mensaje);
        }
    }
}
