package cl.recetaya.dispensacion.exception;

/** Se lanza cuando el rol del usuario (cabecera X-Auth-Role) no permite la operación. Responde 403. */
public class AccesoDenegadoException extends RuntimeException {
    public AccesoDenegadoException(String mensaje) {
        super(mensaje);
    }
}
