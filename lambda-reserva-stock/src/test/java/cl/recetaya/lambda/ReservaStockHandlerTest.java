package cl.recetaya.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.LambdaLogger;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ReservaStockHandlerTest {

    /** Cliente falso que registra las llamadas y rechaza el medicamento 99 (sin stock). */
    static class InventarioFalso implements InventarioClient {
        final List<String> reservas = new ArrayList<>();

        @Override
        public void reservar(long medicamentoId, long sucursalId, int cantidad) {
            if (medicamentoId == 99) throw new ReservaRechazadaException("Stock insuficiente");
            reservas.add(medicamentoId + "@" + sucursalId + "x" + cantidad);
        }
    }

    private static Context contexto() {
        LambdaLogger logger = new LambdaLogger() {
            public void log(String m) { System.out.println(m); }
            public void log(byte[] m) { System.out.println(new String(m)); }
        };
        return (Context) Proxy.newProxyInstance(Context.class.getClassLoader(), new Class[]{Context.class},
                (p, m, a) -> m.getName().equals("getLogger") ? logger : null);
    }

    private static SQSEvent.SQSMessage mensaje(String id, String body) {
        SQSEvent.SQSMessage m = new SQSEvent.SQSMessage();
        m.setMessageId(id);
        m.setBody(body);
        return m;
    }

    private static SQSEvent evento(SQSEvent.SQSMessage... ms) {
        SQSEvent e = new SQSEvent();
        e.setRecords(List.of(ms));
        return e;
    }

    @Test
    void reservaCadaDetalleDelEventoDePrueba() throws Exception {
        // Usa el mismo archivo de evento documentado en el README
        String eventoJson = Files.readString(Path.of("events/sqs-receta-emitida.json"));
        String body = new com.fasterxml.jackson.databind.ObjectMapper().readTree(eventoJson)
                .get("Records").get(0).get("body").asText();
        InventarioFalso inv = new InventarioFalso();

        SQSBatchResponse r = new ReservaStockHandler(inv, 1).handleRequest(evento(mensaje("m1", body)), contexto());

        assertTrue(r.getBatchItemFailures().isEmpty());
        assertEquals(List.of("1@1x5"), inv.reservas);
    }

    @Test
    void usaSucursalDelEventoSiViene() {
        InventarioFalso inv = new InventarioFalso();
        String body = "{\"tipoEvento\":\"RECETA_EMITIDA\",\"recetaId\":3,\"sucursalId\":2,"
                + "\"detalles\":[{\"medicamentoId\":4,\"cantidad\":1}]}";
        new ReservaStockHandler(inv, 1).handleRequest(evento(mensaje("m1", body)), contexto());
        assertEquals(List.of("4@2x1"), inv.reservas);
    }

    @Test
    void reportaSoloLosMensajesFallidos() {
        InventarioFalso inv = new InventarioFalso();
        String ok = "{\"tipoEvento\":\"RECETA_EMITIDA\",\"recetaId\":1,\"detalles\":[{\"medicamentoId\":1,\"cantidad\":2}]}";
        String sinStock = "{\"tipoEvento\":\"RECETA_EMITIDA\",\"recetaId\":2,\"detalles\":[{\"medicamentoId\":99,\"cantidad\":2}]}";

        SQSBatchResponse r = new ReservaStockHandler(inv, 1).handleRequest(
                evento(mensaje("ok", ok), mensaje("falla", sinStock), mensaje("basura", "no-es-json")), contexto());

        List<String> fallidos = r.getBatchItemFailures().stream()
                .map(SQSBatchResponse.BatchItemFailure::getItemIdentifier).toList();
        assertEquals(List.of("falla", "basura"), fallidos);
        assertEquals(List.of("1@1x2"), inv.reservas);
    }

    @Test
    void ignoraEventosDeOtroTipo() {
        InventarioFalso inv = new InventarioFalso();
        SQSBatchResponse r = new ReservaStockHandler(inv, 1).handleRequest(
                evento(mensaje("x", "{\"tipoEvento\":\"OTRO\"}")), contexto());
        assertTrue(r.getBatchItemFailures().isEmpty());
        assertTrue(inv.reservas.isEmpty());
    }
}
