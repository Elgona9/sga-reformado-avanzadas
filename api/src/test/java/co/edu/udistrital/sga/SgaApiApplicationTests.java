package co.edu.udistrital.sga;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Prueba de arranque del contexto de Spring Boot.
 * Debe vivir en el mismo paquete base que SgaApiApplication (co.edu.udistrital.sga)
 * para que @SpringBootTest detecte automáticamente la configuración principal.
 */
@SpringBootTest
class SgaApiApplicationTests {

    @Test
    void contextLoads() {
    }
}