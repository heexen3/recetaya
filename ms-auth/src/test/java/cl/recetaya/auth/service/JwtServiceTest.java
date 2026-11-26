package cl.recetaya.auth.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JwtServiceTest {

    private final JwtService jwt = new JwtService("clave-de-pruebas-unitarias-con-mas-de-32-caracteres", 60_000);

    @Test
    void generaTokenConUsuarioYRol() {
        String token = jwt.generarToken("farm.garcia", "FARMACEUTICO");
        assertThat(jwt.esValido(token)).isTrue();
        assertThat(jwt.extraerUsername(token)).isEqualTo("farm.garcia");
        assertThat(jwt.extraerRol(token)).isEqualTo("FARMACEUTICO");
    }

    @Test
    void tokenFirmadoConOtraClaveNoEsValido() {
        JwtService otro = new JwtService("otra-clave-distinta-con-mas-de-32-caracteres!!", 60_000);
        assertThat(jwt.esValido(otro.generarToken("x", "MEDICO"))).isFalse();
        assertThat(jwt.esValido("no.es.un.jwt")).isFalse();
    }
}
