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
 * <p>Flujo: ms-recetas publica en SQS y Lambda llama a ms-inventario (vía API Gateway):</p>
 * <ul>
 *   <li>RECETA_EMITIDA: reserva (descuenta) el stock de la receta. Al dispensar no se vuelve a descontar.</li>
 *   <li>RECETA_ANULADA: libera la reserva y devuelve el stock.</li>
 * </ul>
 * <p>Ambas operaciones son idempotentes por receta en ms-inventario, así que los reintentos de SQS son seguros.</p>
 *
 * <p>Usa <em>partial batch response</em> (ReportBatchItemFailures): solo los mensajes que fallan
 * vuelven a la cola; tras {@code maxReceiveCount} intentos SQS los mueve a la DLQ
 * (punto de monitoreo).</p>
 *
 * Handler: {@code cl.recetaya.lambda.ReservaStockHandler::handleRequest}
 */
public class ReservaStockHandler implements RequestHandler<SQSEvent, SQSBatchResponse> {

    static final String TIPO_EVENTO = "RECETA_EMITIDA";
    static final String TIPO_ANULADA = "RECETA_ANULADA";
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
        String tipo = ev.tipoEvento() == null ? "" : ev.tipoEvento();
        switch (tipo) {
            case TIPO_EVENTO -> {
                if (ev.recetaId() == null || ev.detalles() == null || ev.detalles().isEmpty()) {
                    throw new IllegalArgumentException("Evento sin recetaId o sin detalles");
                }
                long sucursal = ev.sucursalId() != null ? ev.sucursalId() : sucursalPorDefecto;
                String op = inventario.reservar(ev.recetaId(), sucursal, ev.detalles());
                log.log("Reserva receta=" + ev.recetaId() + " sucursal=" + sucursal + " -> " + op
                        + " (" + ev.detalles().size() + " medicamento(s))");
            }
            case TIPO_ANULADA -> {
                if (ev.recetaId() == null) {
                    throw new IllegalArgumentException("Evento de anulación sin recetaId");
                }
                String op = inventario.liberar(ev.recetaId());
                log.log("Liberación receta=" + ev.recetaId() + " -> " + op);
            }
            default -> log.log("Evento ignorado (tipo " + tipo + ") messageId=" + msg.getMessageId());
        }
    }
}
