package cl.recetaya.gateway.config;

import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Limita la caché DNS del cliente HTTP del gateway (Reactor Netty).
 * Sin esto, si un contenedor se recrea con otra IP (docker compose up --build de un solo servicio),
 * el gateway sigue usando la IP antigua durante el TTL del DNS de Docker y responde 500.
 * En Docker Swarm los servicios tienen una IP virtual (VIP) estable, pero no hace daño.
 */
@Configuration
public class HttpClientConfig {

    @Bean
    public HttpClientCustomizer dnsCacheCorto() {
        return httpClient -> httpClient.resolver(spec -> spec
                .cacheMaxTimeToLive(Duration.ofSeconds(10))
                .cacheNegativeTimeToLive(Duration.ofSeconds(2)));
    }
}
