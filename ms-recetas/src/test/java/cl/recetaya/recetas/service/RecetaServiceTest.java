package cl.recetaya.recetas.service;

import cl.recetaya.recetas.dto.DetalleRecetaRequest;
import cl.recetaya.recetas.dto.RecetaRequest;
import cl.recetaya.recetas.dto.RecetaResponse;
import cl.recetaya.recetas.exception.EstadoInvalidoException;
import cl.recetaya.recetas.exception.RecursoNoEncontradoException;
import cl.recetaya.recetas.model.EstadoReceta;
import cl.recetaya.recetas.model.Receta;
import cl.recetaya.recetas.repository.RecetaRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RecetaServiceTest {

    @Mock RecetaRepository repo;
    @Mock PublicadorEventos publicador;
    @InjectMocks RecetaService service;

    private RecetaRequest request() {
        return new RecetaRequest("Juan Soto", "12345678-9", "Dr. Pérez", "Fiebre",
                List.of(new DetalleRecetaRequest(1L, "Paracetamol 500mg", 5, "1 cada 8 horas")));
    }

    private Receta guardar(Receta r) {
        r.setId(1L);
        return r;
    }

    @Test
    void emitirGuardaEnEstadoEmitidaYPublicaEvento() {
        when(repo.save(any(Receta.class))).thenAnswer(inv -> guardar(inv.getArgument(0)));

        RecetaResponse resp = service.emitir(request());

        assertThat(resp.estado()).isEqualTo("EMITIDA");
        verify(publicador).recetaEmitida(any(Receta.class));
    }

    @Test
    void emitirNoFallaSiLaPublicacionDelEventoFalla() {
        when(repo.save(any(Receta.class))).thenAnswer(inv -> guardar(inv.getArgument(0)));
        doThrow(new RuntimeException("SQS caido")).when(publicador).recetaEmitida(any());

        assertThat(service.emitir(request()).id()).isEqualTo(1L);
    }

    @Test
    void dispensarRecetaYaDispensadaLanzaEstadoInvalido() {
        Receta r = new Receta();
        r.setId(1L);
        r.setEstado(EstadoReceta.DISPENSADA);
        when(repo.findById(1L)).thenReturn(Optional.of(r));

        assertThatThrownBy(() -> service.marcarDispensada(1L)).isInstanceOf(EstadoInvalidoException.class);
    }

    @Test
    void anularPublicaEventoDeLiberacion() {
        Receta r = new Receta();
        r.setId(1L);
        r.setEstado(EstadoReceta.EMITIDA);
        when(repo.findById(1L)).thenReturn(Optional.of(r));
        when(repo.save(any(Receta.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.anular(1L).estado()).isEqualTo("ANULADA");
        verify(publicador).recetaAnulada(r);
    }

    @Test
    void obtenerRecetaInexistenteLanza404() {
        when(repo.findById(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.obtener(99L)).isInstanceOf(RecursoNoEncontradoException.class);
    }
}
