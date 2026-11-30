package cl.recetaya.dispensacion;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** Verifica que el contexto de Spring levanta (JPA sobre H2 en memoria). */
@SpringBootTest
@ActiveProfiles("test")
class DispensacionApplicationTests {

    @Test
    void contextLoads() {
    }
}
