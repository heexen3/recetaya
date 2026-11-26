package cl.recetaya.dispensacion.security;

import cl.recetaya.dispensacion.exception.AccesoDenegadoException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RolValidatorTest {

    @Test
    void farmaceuticoEstaAutorizado() {
        assertThatCode(() -> RolValidator.requerir("FARMACEUTICO", RolValidator.FARMACEUTICO)).doesNotThrowAnyException();
    }

    @Test
    void medicoOSinRolSonRechazados() {
        assertThatThrownBy(() -> RolValidator.requerir("MEDICO", RolValidator.FARMACEUTICO))
                .isInstanceOf(AccesoDenegadoException.class);
        assertThatThrownBy(() -> RolValidator.requerir(null, RolValidator.FARMACEUTICO))
                .isInstanceOf(AccesoDenegadoException.class);
    }
}
