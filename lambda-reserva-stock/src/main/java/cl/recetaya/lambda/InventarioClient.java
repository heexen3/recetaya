package cl.recetaya.lambda;

/** Acceso a ms-inventario (a través del API Gateway). Interfaz para poder probar el handler sin red. */
public interface InventarioClient {

    /**
     * Reserva (descuenta) stock.
     *
     * @throws ReservaRechazadaException si ms-inventario rechaza la reserva (stock insuficiente / inexistente)
     */
    void reservar(long medicamentoId, long sucursalId, int cantidad);

    /** Rechazo de negocio (HTTP 404/409): reintentar no lo soluciona. */
    class ReservaRechazadaException extends RuntimeException {
        public ReservaRechazadaException(String mensaje) {
            super(mensaje);
        }
    }
}
