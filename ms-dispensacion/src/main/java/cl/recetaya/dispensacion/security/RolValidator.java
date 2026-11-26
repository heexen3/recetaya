package cl.recetaya.dispensacion.security;

import cl.recetaya.dispensacion.exception.AccesoDenegadoException;

import java.util.Arrays;

/**
 * Validación de autorización por rol.
 * El API Gateway valida el JWT y propaga el rol del usuario en la cabecera {@value #HEADER_ROL}.
 * Los microservicios no se publican fuera de la red interna, por lo que confían en esa cabecera.
 */
public final class RolValidator {

    public static final String HEADER_ROL = "X-Auth-Role";
    public static final String HEADER_USUARIO = "X-Auth-User";

    public static final String MEDICO = "MEDICO";
    public static final String FARMACEUTICO = "FARMACEUTICO";

    private RolValidator() {
    }

    /** Lanza {@link AccesoDenegadoException} si el rol recibido no está entre los permitidos. */
    public static void requerir(String rolRecibido, String... permitidos) {
        if (rolRecibido == null || rolRecibido.isBlank()) {
            throw new AccesoDenegadoException("Falta el rol del usuario (cabecera " + HEADER_ROL + ")");
        }
        boolean ok = Arrays.stream(permitidos).anyMatch(r -> r.equalsIgnoreCase(rolRecibido.trim()));
        if (!ok) {
            throw new AccesoDenegadoException("El rol " + rolRecibido + " no tiene permiso para esta operación. Requiere: "
                    + String.join(" o ", permitidos));
        }
    }
}
