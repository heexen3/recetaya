package cl.recetaya.gateway.filter;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;

import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtAuthenticationFilterTest {

    private static final String SECRET = "clave-de-pruebas-unitarias-con-mas-de-32-caracteres";
    private final JwtAuthenticationFilter filtro = new JwtAuthenticationFilter(SECRET);

    private String token(String secret, long expiraEnMs) {
        return Jwts.builder()
                .subject("dr.perez")
                .claim("rol", "MEDICO")
                .expiration(new Date(System.currentTimeMillis() + expiraEnMs))
                .signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }

    @Test
    void rutasDeLoginYRegistroSonPublicas() {
        assertThat(filtro.esRutaPublica(MockServerHttpRequest.post("/api/auth/login").build())).isTrue();
        assertThat(filtro.esRutaPublica(MockServerHttpRequest.post("/api/auth/registro").build())).isTrue();
        assertThat(filtro.esRutaPublica(MockServerHttpRequest.get("/api/recetas").build())).isFalse();
    }

    @Test
    void extraeTokenBearer() {
        var req = MockServerHttpRequest.get("/api/recetas").header(HttpHeaders.AUTHORIZATION, "Bearer abc.def.ghi").build();
        assertThat(filtro.extraerToken(req)).isEqualTo("abc.def.ghi");
        assertThat(filtro.extraerToken(MockServerHttpRequest.get("/api/recetas").build())).isNull();
    }

    @Test
    void tokenValidoEntregaUsuarioYRol() {
        var claims = filtro.validarToken(token(SECRET, 60_000));
        assertThat(claims.getSubject()).isEqualTo("dr.perez");
        assertThat(claims.get("rol", String.class)).isEqualTo("MEDICO");
    }

    @Test
    void tokenConOtraFirmaOExpiradoEsRechazado() {
        assertThatThrownBy(() -> filtro.validarToken(token("otra-clave-distinta-de-mas-de-32-caracteres!!", 60_000)))
                .isInstanceOf(Exception.class);
        assertThatThrownBy(() -> filtro.validarToken(token(SECRET, -1_000))).isInstanceOf(Exception.class);
    }
}
