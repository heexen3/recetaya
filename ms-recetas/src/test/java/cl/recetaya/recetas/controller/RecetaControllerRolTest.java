package cl.recetaya.recetas.controller;

import cl.recetaya.recetas.dto.RecetaResponse;
import cl.recetaya.recetas.service.RecetaService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Validación de rol (cabecera X-Auth-Role inyectada por el API Gateway). */
@WebMvcTest(RecetaController.class)
class RecetaControllerRolTest {

    private static final String BODY = """
            {"pacienteNombre":"Juan Soto","pacienteRut":"12345678-9","medicoNombre":"Dr. Pérez",
             "diagnostico":"Fiebre","detalles":[{"medicamentoId":1,"cantidad":5}]}
            """;

    @Autowired MockMvc mvc;
    @MockBean RecetaService service;

    @Test
    void medicoPuedeEmitirReceta() throws Exception {
        when(service.emitir(any())).thenReturn(new RecetaResponse(1L, "Juan Soto", "12345678-9", "Dr. Pérez",
                "EMITIDA", LocalDateTime.now(), "Fiebre", List.of()));
        mvc.perform(post("/api/recetas").header("X-Auth-Role", "MEDICO")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated());
    }

    @Test
    void farmaceuticoNoPuedeEmitirReceta() throws Exception {
        mvc.perform(post("/api/recetas").header("X-Auth-Role", "FARMACEUTICO")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
        verify(service, never()).emitir(any());
    }

    @Test
    void sinRolSeRechaza() throws Exception {
        mvc.perform(post("/api/recetas").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
    }

    @Test
    void medicoNoPuedeMarcarDispensada() throws Exception {
        mvc.perform(patch("/api/recetas/1/dispensar").header("X-Auth-Role", "MEDICO"))
                .andExpect(status().isForbidden());
        verify(service, never()).marcarDispensada(any());
    }
}
