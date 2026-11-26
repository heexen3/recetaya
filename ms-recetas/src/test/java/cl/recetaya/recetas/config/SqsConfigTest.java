package cl.recetaya.recetas.config;

import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.sqs.SqsClient;

import static org.assertj.core.api.Assertions.assertThat;

/** Detecta problemas de classpath del SDK (p. ej. cliente HTTP incompatible) sin llamar a AWS. */
class SqsConfigTest {

    @Test
    void construyeElClienteSqs() {
        try (SqsClient client = new SqsConfig().sqsClient("us-east-1")) {
            assertThat(client.serviceClientConfiguration().region().id()).isEqualTo("us-east-1");
        }
    }
}
