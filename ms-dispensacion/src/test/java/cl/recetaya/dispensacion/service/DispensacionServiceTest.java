package cl.recetaya.dispensacion.service;

import cl.recetaya.dispensacion.dto.DetalleDispensacionRequest;
import cl.recetaya.dispensacion.dto.DispensacionRequest;
import cl.recetaya.dispensacion.exception.DispensacionException;
import cl.recetaya.dispensacion.model.Dispensacion;
import cl.recetaya.dispensacion.repository.DispensacionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DispensacionServiceTest {

    private static final String CONSUMIR = "http://inv/api/reservas/receta/1/consumir";

    private DispensacionRepository repo;
    private RestTemplate rest;
    private DispensacionService service;

    private final DispensacionRequest req = new DispensacionRequest(1L, 1L, "Farm. García",
            List.of(new DetalleDispensacionRequest(1L, "Paracetamol", 5)));

    @BeforeEach
    void setUp() {
        repo = mock(DispensacionRepository.class);
        rest = mock(RestTemplate.class);
        service = new DispensacionService(repo, rest, "http://inv", "http://rec");
        when(repo.save(any(Dispensacion.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void recetaEnEstado(String estado) {
        when(rest.exchange(eq("http://rec/api/recetas/1"), eq(HttpMethod.GET), any(HttpEntity.class), eq(Map.class)))
                .thenReturn((ResponseEntity) ResponseEntity.ok(Map.of("id", 1, "estado", estado)));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void inventarioResponde(String operacion) {
        when(rest.exchange(eq(CONSUMIR), eq(HttpMethod.POST), any(HttpEntity.class), eq(Map.class)))
                .thenReturn((ResponseEntity) ResponseEntity.ok(Map.of("estado", "CONSUMIDA", "operacion", operacion)));
    }

    private void recetasMarcaDispensada() {
        when(rest.exchange(eq("http://rec/api/recetas/1/dispensar"), eq(HttpMethod.PUT), any(HttpEntity.class), eq(Void.class)))
                .thenReturn(ResponseEntity.ok().build());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void conReservaPreviaNoVuelveADescontarYPropagaRol() {
        recetaEnEstado("EMITIDA");
        inventarioResponde("RESERVA_CONSUMIDA");
        recetasMarcaDispensada();

        var resp = service.dispensar(req, "FARMACEUTICO", "farm.garcia");

        assertThat(resp.operacionStock()).isEqualTo("RESERVA_CONSUMIDA");
        ArgumentCaptor<HttpEntity> captor = ArgumentCaptor.forClass(HttpEntity.class);
        verify(rest).exchange(eq(CONSUMIR), eq(HttpMethod.POST), captor.capture(), eq(Map.class));
        HttpHeaders headers = captor.getValue().getHeaders();
        assertThat(headers.getFirst("X-Auth-Role")).isEqualTo("FARMACEUTICO");
        Map<String, Object> body = (Map<String, Object>) captor.getValue().getBody();
        assertThat(body.get("sucursalId")).isEqualTo(1L);
        assertThat((List<?>) body.get("detalles")).hasSize(1);
        // nunca usa el descuento directo antiguo
        verify(rest, never()).exchange(contains("/api/stock/reservar"), any(), any(HttpEntity.class), any(Class.class));
        verify(repo).save(any(Dispensacion.class));
    }

    @Test
    void sinReservaInventarioDescuentaDirecto() {
        recetaEnEstado("EMITIDA");
        inventarioResponde("DESCUENTO_DIRECTO");
        recetasMarcaDispensada();

        assertThat(service.dispensar(req, "FARMACEUTICO", "farm.garcia").operacionStock())
                .isEqualTo("DESCUENTO_DIRECTO");
    }

    @Test
    void recetaNoEmitidaNoTocaInventario() {
        recetaEnEstado("ANULADA");

        assertThatThrownBy(() -> service.dispensar(req, "FARMACEUTICO", "farm.garcia"))
                .isInstanceOf(DispensacionException.class)
                .hasMessageContaining("no puede ser dispensada");
        verify(rest, never()).exchange(eq(CONSUMIR), any(), any(HttpEntity.class), eq(Map.class));
        verify(repo, never()).save(any());
    }

    @Test
    void conflictoDeInventarioSePropagaConSuMensaje() {
        recetaEnEstado("EMITIDA");
        when(rest.exchange(eq(CONSUMIR), eq(HttpMethod.POST), any(HttpEntity.class), eq(Map.class)))
                .thenThrow(HttpClientErrorException.create(HttpStatus.CONFLICT, "Conflict", null,
                        "{\"error\": \"Stock insuficiente del medicamento 1\"}".getBytes(StandardCharsets.UTF_8),
                        StandardCharsets.UTF_8));

        assertThatThrownBy(() -> service.dispensar(req, "FARMACEUTICO", "farm.garcia"))
                .isInstanceOf(DispensacionException.class)
                .hasMessageContaining("Stock insuficiente del medicamento 1");
        verify(repo, never()).save(any());
    }

    @Test
    void carreraRecetaDispensadaEntreMedioDevuelveConflicto() {
        recetaEnEstado("EMITIDA");
        inventarioResponde("RESERVA_CONSUMIDA");
        when(rest.exchange(eq("http://rec/api/recetas/1/dispensar"), eq(HttpMethod.PUT), any(HttpEntity.class), eq(Void.class)))
                .thenThrow(HttpClientErrorException.create(HttpStatus.CONFLICT, "conflict", null, null, null));

        assertThatThrownBy(() -> service.dispensar(req, "FARMACEUTICO", "farm.garcia"))
                .isInstanceOf(DispensacionException.class)
                .hasMessageContaining("no puede ser dispensada");
    }
}
