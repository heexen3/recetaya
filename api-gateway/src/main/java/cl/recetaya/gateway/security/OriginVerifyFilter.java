package cl.recetaya.gateway.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Protección del backend detrás de AWS API Gateway.
 *
 * <p>Si {@code app.origin-verify.secret} (variable {@code ORIGIN_VERIFY_SECRET}) tiene valor, solo se aceptan
 * peticiones que traigan la cabecera {@value #HEADER} con ese valor. AWS API Gateway (HTTP API) la agrega en
 * cada petición mediante <em>parameter mapping</em>, así que quien llame directo a la IP de EC2 recibe 403.
 * El healthcheck ({@code /actuator/health}) queda exento para Docker/Swarm.</p>
 *
 * <p>Si la variable está vacía (desarrollo local con Docker Compose) el filtro no hace nada.</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class OriginVerifyFilter implements WebFilter {

    public static final String HEADER = "X-Origin-Verify";

    private final byte[] secreto;

    public OriginVerifyFilter(@Value("${app.origin-verify.secret:}") String secreto) {
        this.secreto = secreto == null ? new byte[0] : secreto.trim().getBytes(StandardCharsets.UTF_8);
    }

    public boolean activo() {
        return secreto.length > 0;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (!activo() || exchange.getRequest().getPath().value().startsWith("/actuator/health")) {
            return chain.filter(exchange);
        }
        String recibido = exchange.getRequest().getHeaders().getFirst(HEADER);
        if (recibido != null
                && MessageDigest.isEqual(secreto, recibido.trim().getBytes(StandardCharsets.UTF_8))) {
            return chain.filter(exchange);
        }
        var response = exchange.getResponse();
        response.setStatusCode(HttpStatus.FORBIDDEN);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        DataBuffer body = response.bufferFactory().wrap(
                "{\"error\": \"Acceso directo no permitido: use el API Gateway\"}".getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(body));
    }
}
