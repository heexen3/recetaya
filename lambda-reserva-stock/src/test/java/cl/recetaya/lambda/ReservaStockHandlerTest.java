package cl.recetaya.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.LambdaLogger;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ReservaStockHandlerTest {

    /** Cliente falso: registra llamadas y rechaza el medicamento 99 (sin stock). */
    static class InventarioFalso implements InventarioClient {
        final List<String> llamadas = new ArrayList<>();

        @Override
        public String reservar(long recetaId, long sucursalId, List<EventoReceta.Detalle> detalles) {
            if (detalles.stream().anyMatch(d -> d.medicamentoId() == 99)) {
                throw new ReservaRechazadaException("Stock insuficiente");
            }
            detalles.forEach(d -> llamadas.add("reservar r" + recetaId + " m" + d.medicamentoId() + "@" + sucursalId + "x" + d.cantidad()));
            return "RESERVADA";
        }

        @Override
        public String liberar(long recetaId) {
            llamadas.add("liberar r" + recetaId);
            return "LIBERADA";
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

    private static String bodyDe(String archivo) throws Exception {
        return new ObjectMapper().readTree(Files.readString(Path.of(archivo)))
                .get("Records").get(0).get("body").asText();
    }

    @Test
    void reservaLaRecetaDelEventoDePrueba() throws Exception {
        InventarioFalso inv = new InventarioFalso();
        SQSBatchResponse r = new ReservaStockHandler(inv, 1)
                .handleRequest(evento(mensaje("m1", bodyDe("events/sqs-receta-emitida.json"))), contexto());

        assertTrue(r.getBatchItemFailures().isEmpty());
        assertEquals(List.of("reservar r1 m1@1x5"), inv.llamadas);
    }

    @Test
    void anulacionLiberaLaReserva() throws Exception {
        InventarioFalso inv = new InventarioFalso();
        SQSBatchResponse r = new ReservaStockHandler(inv, 1)
                .handleRequest(evento(mensaje("m1", bodyDe("events/sqs-receta-anulada.json"))), contexto());

        assertTrue(r.getBatchItemFailures().isEmpty());
        assertEquals(List.of("liberar r1"), inv.llamadas);
    }

    @Test
    void usaSucursalDelEventoSiViene() {
        InventarioFalso inv = new InventarioFalso();
        String body = "{\"tipoEvento\":\"RECETA_EMITIDA\",\"recetaId\":3,\"sucursalId\":2,"
                + "\"detalles\":[{\"medicamentoId\":4,\"cantidad\":1}]}";
        new ReservaStockHandler(inv, 1).handleRequest(evento(mensaje("m1", body)), contexto());
        assertEquals(List.of("reservar r3 m4@2x1"), inv.llamadas);
    }

    @Test
    void reportaSoloLosMensajesFallidos() {
        InventarioFalso inv = new InventarioFalso();
        String ok = "{\"tipoEvento\":\"RECETA_EMITIDA\",\"recetaId\":1,\"detalles\":[{\"medicamentoId\":1,\"cantidad\":2}]}";
        String sinStock = "{\"tipoEvento\":\"RECETA_EMITIDA\",\"recetaId\":2,\"detalles\":[{\"medicamentoId\":99,\"cantidad\":2}]}";
        String anuladaSinId = "{\"tipoEvento\":\"RECETA_ANULADA\"}";

        SQSBatchResponse r = new ReservaStockHandler(inv, 1).handleRequest(
                evento(mensaje("ok", ok), mensaje("falla", sinStock), mensaje("basura", "no-es-json"),
                        mensaje("sin-id", anuladaSinId)), contexto());

        List<String> fallidos = r.getBatchItemFailures().stream()
                .map(SQSBatchResponse.BatchItemFailure::getItemIdentifier).toList();
        assertEquals(List.of("falla", "basura", "sin-id"), fallidos);
        assertEquals(List.of("reservar r1 m1@1x2"), inv.llamadas);
    }

    @Test
    void ignoraEventosDeOtroTipo() {
        InventarioFalso inv = new InventarioFalso();
        SQSBatchResponse r = new ReservaStockHandler(inv, 1).handleRequest(
                evento(mensaje("x", "{\"tipoEvento\":\"OTRO\"}")), contexto());
        assertTrue(r.getBatchItemFailures().isEmpty());
        assertTrue(inv.llamadas.isEmpty());
    }
}
