package cl.recetaya.gateway.security;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class OriginVerifyFilterTest {

    private boolean pasa(OriginVerifyFilter filtro, MockServerHttpRequest req, MockServerWebExchange[] out) {
        AtomicBoolean llamado = new AtomicBoolean(false);
        WebFilterChain chain = ex -> { llamado.set(true); return Mono.empty(); };
        MockServerWebExchange ex = MockServerWebExchange.from(req);
        out[0] = ex;
        filtro.filter(ex, chain).block();
        return llamado.get();
    }

    @Test
    void sinSecretoConfiguradoNoFiltra() {
        var out = new MockServerWebExchange[1];
        assertThat(pasa(new OriginVerifyFilter(""), MockServerHttpRequest.get("/api/recetas").build(), out)).isTrue();
    }

    @Test
    void conSecretoExigeCabeceraCorrecta() {
        OriginVerifyFilter f = new OriginVerifyFilter("s3cr3t");
        var out = new MockServerWebExchange[1];
        assertThat(pasa(f, MockServerHttpRequest.get("/api/recetas").build(), out)).isFalse();
        assertThat(out[0].getResponse().getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(pasa(f, MockServerHttpRequest.get("/api/recetas").header(OriginVerifyFilter.HEADER, "otro").build(), out)).isFalse();
        assertThat(pasa(f, MockServerHttpRequest.get("/api/recetas").header(OriginVerifyFilter.HEADER, "s3cr3t").build(), out)).isTrue();
    }

    @Test
    void healthcheckQuedaExento() {
        var out = new MockServerWebExchange[1];
        assertThat(pasa(new OriginVerifyFilter("s3cr3t"), MockServerHttpRequest.get("/actuator/health").build(), out)).isTrue();
    }
}
