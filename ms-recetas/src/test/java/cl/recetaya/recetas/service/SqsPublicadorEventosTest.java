package cl.recetaya.recetas.service;

import cl.recetaya.recetas.model.DetalleReceta;
import cl.recetaya.recetas.model.Receta;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SqsPublicadorEventosTest {

    private static final String URL = "https://sqs.us-east-1.amazonaws.com/123456789012/recetaya-receta-emitida";

    private Receta receta() {
        Receta r = new Receta();
        r.setId(7L);
        r.setPacienteRut("12345678-9");
        r.setMedicoNombre("Dr. Pérez");
        DetalleReceta d = new DetalleReceta();
        d.setMedicamentoId(1L);
        d.setMedicamentoNombre("Paracetamol");
        d.setCantidad(5);
        r.agregarDetalle(d);
        return r;
    }

    @Test
    void publicaEventoJsonEnLaColaConfigurada() throws Exception {
        SqsClient sqs = mock(SqsClient.class);
        when(sqs.sendMessage(any(SendMessageRequest.class)))
                .thenReturn(SendMessageResponse.builder().messageId("m-1").build());
        ObjectMapper mapper = new ObjectMapper();

        new SqsPublicadorEventos(sqs, mapper, URL).recetaEmitida(receta());

        ArgumentCaptor<SendMessageRequest> captor = ArgumentCaptor.forClass(SendMessageRequest.class);
        verify(sqs).sendMessage(captor.capture());
        SendMessageRequest req = captor.getValue();
        assertThat(req.queueUrl()).isEqualTo(URL);
        assertThat(req.messageGroupId()).isNull();
        JsonNode json = mapper.readTree(req.messageBody());
        assertThat(json.get("tipoEvento").asText()).isEqualTo("RECETA_EMITIDA");
        assertThat(json.get("recetaId").asLong()).isEqualTo(7L);
        assertThat(json.get("detalles").get(0).get("cantidad").asInt()).isEqualTo(5);
    }

    @Test
    void colaFifoIncluyeGroupIdYDeduplicacion() {
        SqsClient sqs = mock(SqsClient.class);
        when(sqs.sendMessage(any(SendMessageRequest.class))).thenReturn(SendMessageResponse.builder().build());

        new SqsPublicadorEventos(sqs, new ObjectMapper(), URL + ".fifo").recetaEmitida(receta());

        ArgumentCaptor<SendMessageRequest> captor = ArgumentCaptor.forClass(SendMessageRequest.class);
        verify(sqs).sendMessage(captor.capture());
        assertThat(captor.getValue().messageGroupId()).isEqualTo("receta-7");
        assertThat(captor.getValue().messageDeduplicationId()).isEqualTo("RECETA_EMITIDA-7");
    }

    @Test
    void publicaRecetaAnulada() throws Exception {
        SqsClient sqs = mock(SqsClient.class);
        when(sqs.sendMessage(any(SendMessageRequest.class))).thenReturn(SendMessageResponse.builder().build());

        new SqsPublicadorEventos(sqs, new ObjectMapper(), URL).recetaAnulada(receta());

        ArgumentCaptor<SendMessageRequest> captor = ArgumentCaptor.forClass(SendMessageRequest.class);
        verify(sqs).sendMessage(captor.capture());
        assertThat(new ObjectMapper().readTree(captor.getValue().messageBody()).get("tipoEvento").asText())
                .isEqualTo("RECETA_ANULADA");
        assertThat(captor.getValue().messageAttributes().get("tipoEvento").stringValue()).isEqualTo("RECETA_ANULADA");
    }

    @Test
    void sinUrlDeColaNoArranca() {
        assertThatThrownBy(() -> new SqsPublicadorEventos(mock(SqsClient.class), new ObjectMapper(), " "))
                .isInstanceOf(IllegalStateException.class);
    }
}
