package cl.recetaya.recetas.config;

import org.springframework.beans.factory.annotation.Value;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;

/**
 * Cliente de Amazon SQS. Solo se crea si {@code eventos.publicador=sqs}.
 * Credenciales: cadena por defecto del SDK (variables AWS_ACCESS_KEY_ID / AWS_SECRET_ACCESS_KEY /
 * AWS_SESSION_TOKEN, perfil ~/.aws o rol de la instancia EC2).
 * Endpoint alternativo (p. ej. ElasticMQ/LocalStack en local): variable estándar AWS_ENDPOINT_URL_SQS.
 */
@Configuration
@ConditionalOnProperty(name = "eventos.publicador", havingValue = "sqs")
public class SqsConfig {

    @Bean(destroyMethod = "close")
    public SqsClient sqsClient(@Value("${aws.region}") String region) {
        return SqsClient.builder()
                .region(Region.of(region))
                .credentialsProvider(DefaultCredentialsProvider.create())
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(Duration.ofSeconds(3))
                        .socketTimeout(Duration.ofSeconds(5)))
                .build();
    }
}
