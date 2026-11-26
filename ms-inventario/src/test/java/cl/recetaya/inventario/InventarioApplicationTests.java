package cl.recetaya.inventario;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** Verifica que el contexto de Spring levanta (JPA sobre H2 en memoria). */
@SpringBootTest
@ActiveProfiles("test")
class InventarioApplicationTests {

    @Test
    void contextLoads() {
    }
}
