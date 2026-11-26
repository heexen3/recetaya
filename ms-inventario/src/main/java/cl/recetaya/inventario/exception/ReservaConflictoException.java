package cl.recetaya.inventario.exception;

/** Operación inválida para el estado actual de la reserva (409). */
public class ReservaConflictoException extends RuntimeException {
    public ReservaConflictoException(String mensaje) {
        super(mensaje);
    }
}
