package cl.recetaya.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.LambdaLogger;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * Función serverless "reserva asíncrona de stock" (consumidor de la cola SQS).
 *
 * <p>Flujo: ms-recetas emite una receta, publica RECETA_EMITIDA en SQS, Lambda recibe el lote
 * y reserva el stock de cada medicamento en ms-inventario (vía API Gateway).</p>
 *
 * <p>Usa <em>partial batch response</em> (ReportBatchItemFailures): solo los mensajes que fallan
 * vuelven a la cola; tras {@code maxReceiveCount} intentos SQS los mueve a la DLQ
 * (punto de monitoreo).</p>
 *
 * Handler: {@code cl.recetaya.lambda.ReservaStockHandler::handleRequest}
 */
public class ReservaStockHandler implements RequestHandler<SQSEvent, SQSBatchResponse> {

    static final String TIPO_EVENTO = "RECETA_EMITIDA";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final InventarioClient inventario;
    private final long sucursalPorDefecto;

    /** Constructor usado por AWS Lambda: configuración desde variables de entorno. */
    public ReservaStockHandler() {
        this(HttpInventarioClient.desdeEntorno(),
                Long.parseLong(System.getenv().getOrDefault("SUCURSAL_ID_DEFAULT", "1")));
    }

    ReservaStockHandler(InventarioClient inventario, long sucursalPorDefecto) {
        this.inventario = inventario;
        this.sucursalPorDefecto = sucursalPorDefecto;
    }

    @Override
    public SQSBatchResponse handleRequest(SQSEvent event, Context context) {
        LambdaLogger log = context.getLogger();
        List<SQSBatchResponse.BatchItemFailure> fallidos = new ArrayList<>();
        List<SQSEvent.SQSMessage> mensajes = event.getRecords() == null ? List.of() : event.getRecords();
        log.log("Lote recibido: " + mensajes.size() + " mensaje(s)");

        for (SQSEvent.SQSMessage msg : mensajes) {
            try {
                procesar(msg, log);
            } catch (Exception e) {
                log.log("ERROR messageId=" + msg.getMessageId() + " -> " + e.getClass().getSimpleName() + ": " + e.getMessage());
                fallidos.add(SQSBatchResponse.BatchItemFailure.builder()
                        .withItemIdentifier(msg.getMessageId()).build());
            }
        }
        log.log("Procesados OK: " + (mensajes.size() - fallidos.size()) + ", fallidos: " + fallidos.size());
        return SQSBatchResponse.builder().withBatchItemFailures(fallidos).build();
    }

    private void procesar(SQSEvent.SQSMessage msg, LambdaLogger log) throws Exception {
        EventoReceta ev = MAPPER.readValue(msg.getBody(), EventoReceta.class);
        if (!TIPO_EVENTO.equals(ev.tipoEvento())) {
            log.log("Evento ignorado (tipo " + ev.tipoEvento() + ") messageId=" + msg.getMessageId());
            return;
        }
        if (ev.recetaId() == null || ev.detalles() == null || ev.detalles().isEmpty()) {
            throw new IllegalArgumentException("Evento sin recetaId o sin detalles");
        }
        long sucursal = ev.sucursalId() != null ? ev.sucursalId() : sucursalPorDefecto;
        for (EventoReceta.Detalle d : ev.detalles()) {
            inventario.reservar(d.medicamentoId(), sucursal, d.cantidad());
            log.log("Stock reservado: receta=" + ev.recetaId() + " medicamento=" + d.medicamentoId()
                    + " sucursal=" + sucursal + " cantidad=" + d.cantidad());
        }
    }
}
