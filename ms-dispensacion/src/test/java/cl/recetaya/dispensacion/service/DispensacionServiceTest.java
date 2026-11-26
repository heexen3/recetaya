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
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DispensacionServiceTest {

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
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void recetaEnEstado(String estado) {
        when(rest.exchange(eq("http://rec/api/recetas/1"), eq(HttpMethod.GET), any(HttpEntity.class), eq(Map.class)))
                .thenReturn((ResponseEntity) ResponseEntity.ok(Map.of("id", 1, "estado", estado)));
    }

    @Test
    void recetaYaDispensadaNoDescuentaStock() {
        recetaEnEstado("DISPENSADA");

        assertThatThrownBy(() -> service.dispensar(req, "FARMACEUTICO", "farm.garcia"))
                .isInstanceOf(DispensacionException.class)
                .hasMessageContaining("no puede ser dispensada");
        verify(rest, never()).exchange(eq("http://inv/api/stock/reservar"), any(), any(HttpEntity.class), eq(Void.class));
        verify(repo, never()).save(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void dispensarDescuentaStockMarcaRecetaYPropagaRol() {
        recetaEnEstado("EMITIDA");
        when(rest.exchange(anyString(), eq(HttpMethod.PUT), any(HttpEntity.class), eq(Void.class)))
                .thenReturn(ResponseEntity.ok().build());
        when(repo.save(any(Dispensacion.class))).thenAnswer(inv -> inv.getArgument(0));

        var resp = service.dispensar(req, "FARMACEUTICO", "farm.garcia");

        assertThat(resp.recetaId()).isEqualTo(1L);
        ArgumentCaptor<HttpEntity> captor = ArgumentCaptor.forClass(HttpEntity.class);
        verify(rest).exchange(eq("http://inv/api/stock/reservar"), eq(HttpMethod.PUT), captor.capture(), eq(Void.class));
        verify(rest).exchange(eq("http://rec/api/recetas/1/dispensar"), eq(HttpMethod.PUT), any(HttpEntity.class), eq(Void.class));
        assertThat(captor.getValue().getHeaders().getFirst("X-Auth-Role")).isEqualTo("FARMACEUTICO");
        verify(repo).save(any(Dispensacion.class));
    }

    @Test
    void stockInsuficienteNoRegistraDispensacion() {
        recetaEnEstado("EMITIDA");
        when(rest.exchange(eq("http://inv/api/stock/reservar"), eq(HttpMethod.PUT), any(HttpEntity.class), eq(Void.class)))
                .thenThrow(HttpClientErrorException.create(HttpStatus.CONFLICT, "conflict", null, null, null));

        assertThatThrownBy(() -> service.dispensar(req, "FARMACEUTICO", "farm.garcia"))
                .isInstanceOf(DispensacionException.class)
                .hasMessageContaining("Stock insuficiente");
        verify(repo, never()).save(any());
    }

    @Test
    void carreraRecetaDispensadaEntreMedioDevuelveConflicto() {
        recetaEnEstado("EMITIDA");
        when(rest.exchange(eq("http://inv/api/stock/reservar"), eq(HttpMethod.PUT), any(HttpEntity.class), eq(Void.class)))
                .thenReturn(ResponseEntity.ok().build());
        when(rest.exchange(eq("http://rec/api/recetas/1/dispensar"), eq(HttpMethod.PUT), any(HttpEntity.class), eq(Void.class)))
                .thenThrow(HttpClientErrorException.create(HttpStatus.CONFLICT, "conflict", null, null, null));

        assertThatThrownBy(() -> service.dispensar(req, "FARMACEUTICO", "farm.garcia"))
                .isInstanceOf(DispensacionException.class)
                .hasMessageContaining("no puede ser dispensada");
    }
}
