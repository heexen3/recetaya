package cl.recetaya.recetas.service;

import cl.recetaya.recetas.model.Receta;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.MessageAttributeValue;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageResponse;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Publica los eventos de recetas (RECETA_EMITIDA y RECETA_ANULADA) en una cola Amazon SQS.
 * El consumidor (función serverless) reserva el stock de forma asíncrona,
 * así la emisión de recetas no depende de que ms-inventario esté disponible.
 *
 * <p>Se activa con {@code eventos.publicador=sqs} y requiere {@code aws.sqs.queue-url}
 * (variable de entorno {@code SQS_QUEUE_URL}).</p>
 */
@Component
@ConditionalOnProperty(name = "eventos.publicador", havingValue = "sqs")
public class SqsPublicadorEventos implements PublicadorEventos {

    public static final String TIPO_EVENTO = "RECETA_EMITIDA";
    public static final String TIPO_ANULADA = "RECETA_ANULADA";

    private static final Logger log = LoggerFactory.getLogger(SqsPublicadorEventos.class);

    private final SqsClient sqs;
    private final ObjectMapper mapper;
    private final String queueUrl;

    public SqsPublicadorEventos(SqsClient sqs,
                                ObjectMapper mapper,
                                @Value("${aws.sqs.queue-url}") String queueUrl) {
        if (queueUrl == null || queueUrl.isBlank()) {
            throw new IllegalStateException("eventos.publicador=sqs requiere la variable SQS_QUEUE_URL");
        }
        this.sqs = sqs;
        this.mapper = mapper;
        this.queueUrl = queueUrl;
    }

    @Override
    public void recetaEmitida(Receta receta) {
        publicar(receta, TIPO_EVENTO);
    }

    @Override
    public void recetaAnulada(Receta receta) {
        publicar(receta, TIPO_ANULADA);
    }

    private void publicar(Receta receta, String tipo) {
        String cuerpo = serializar(receta, tipo);
        SendMessageRequest.Builder req = SendMessageRequest.builder()
                .queueUrl(queueUrl)
                .messageBody(cuerpo)
                .messageAttributes(Map.of("tipoEvento", MessageAttributeValue.builder()
                        .dataType("String").stringValue(tipo).build()));
        if (queueUrl.endsWith(".fifo")) {
            // Colas FIFO: agrupa por receta y deduplica por id
            req.messageGroupId("receta-" + receta.getId())
               .messageDeduplicationId(tipo + "-" + receta.getId());
        }
        SendMessageResponse resp = sqs.sendMessage(req.build());
        log.info("EVENTO {} publicado en SQS: recetaId={} messageId={}", tipo, receta.getId(), resp.messageId());
    }

    /** Construye el JSON del evento (contrato que consumirá la función serverless). */
    String serializar(Receta receta) {
        return serializar(receta, TIPO_EVENTO);
    }

    String serializar(Receta receta, String tipo) {
        Map<String, Object> evento = new LinkedHashMap<>();
        evento.put("tipoEvento", tipo);
        evento.put("recetaId", receta.getId());
        evento.put("pacienteRut", receta.getPacienteRut());
        evento.put("medicoNombre", receta.getMedicoNombre());
        evento.put("fechaEmision", receta.getFechaEmision() != null ? receta.getFechaEmision().toString() : null);
        evento.put("publicadoEn", Instant.now().toString());
        List<Map<String, Object>> detalles = receta.getDetalles().stream()
                .map(d -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("medicamentoId", d.getMedicamentoId());
                    m.put("medicamentoNombre", d.getMedicamentoNombre());
                    m.put("cantidad", d.getCantidad());
                    return m;
                })
                .toList();
        evento.put("detalles", detalles);
        try {
            return mapper.writeValueAsString(evento);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo serializar el evento de la receta " + receta.getId(), e);
        }
    }
}
