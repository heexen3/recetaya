package cl.recetaya.lambda;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Cliente HTTP (java.net.http) hacia el API Gateway de RecetaYa.
 * <ol>
 *   <li>Inicia sesión en {@code POST /api/auth/login} con un usuario de servicio y guarda el JWT
 *       (se reutiliza entre invocaciones mientras el contenedor de Lambda siga "caliente").</li>
 *   <li>Llama a {@code POST /api/reservas} (reservar) o {@code POST /api/reservas/receta/{id}/liberar}
 *       con {@code Authorization: Bearer <jwt>}.</li>
 *   <li>Si recibe 401 (token expirado) vuelve a iniciar sesión una vez.</li>
 * </ol>
 * Variables de entorno: API_BASE_URL, LAMBDA_USER, LAMBDA_PASSWORD.
 */
public class HttpInventarioClient implements InventarioClient {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HttpClient http;
    private final String baseUrl;
    private final String usuario;
    private final String password;
    private String token;

    public HttpInventarioClient(HttpClient http, String baseUrl, String usuario, String password) {
        this.http = http;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.usuario = usuario;
        this.password = password;
    }

    public static HttpInventarioClient desdeEntorno() {
        return new HttpInventarioClient(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(),
                requerida("API_BASE_URL"),
                requerida("LAMBDA_USER"),
                requerida("LAMBDA_PASSWORD"));
    }

    private static String requerida(String nombre) {
        String v = System.getenv(nombre);
        if (v == null || v.isBlank()) {
            throw new IllegalStateException("Falta la variable de entorno " + nombre);
        }
        return v;
    }

    @Override
    public String reservar(long recetaId, long sucursalId, List<EventoReceta.Detalle> detalles) {
        List<Map<String, Object>> lineas = detalles.stream()
                .map(d -> Map.<String, Object>of("medicamentoId", d.medicamentoId(), "cantidad", d.cantidad()))
                .toList();
        String body = json(Map.of("recetaId", recetaId, "sucursalId", sucursalId, "detalles", lineas));
        return operacion(post("/api/reservas", body), "reservar");
    }

    @Override
    public String liberar(long recetaId) {
        return operacion(post("/api/reservas/receta/" + recetaId + "/liberar", "{}"), "liberar");
    }

    /** POST autenticado; si el token venció (401) inicia sesión de nuevo y reintenta una vez. */
    private HttpResponse<String> post(String path, String body) {
        HttpResponse<String> resp = enviar(peticion(path, body));
        if (resp.statusCode() == 401) {
            token = null;
            resp = enviar(peticion(path, body));
        }
        return resp;
    }

    private HttpRequest peticion(String path, String body) {
        return HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + obtenerToken())
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
    }

    private static String operacion(HttpResponse<String> resp, String accion) {
        int status = resp.statusCode();
        if (status >= 200 && status < 300) {
            try {
                return MAPPER.readTree(resp.body()).path("operacion").asText("OK");
            } catch (IOException e) {
                return "OK";
            }
        }
        if (status == 404 || status == 409) {
            throw new ReservaRechazadaException("ms-inventario rechazó " + accion + " (" + status + "): " + resp.body());
        }
        throw new IllegalStateException("Error " + status + " al " + accion + " stock: " + resp.body());
    }

    private synchronized String obtenerToken() {
        if (token == null) {
            HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/api/auth/login"))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json(Map.of("username", usuario, "password", password))))
                    .build();
            HttpResponse<String> resp = enviar(req);
            if (resp.statusCode() != 200) {
                throw new IllegalStateException("Login del usuario de servicio falló (" + resp.statusCode() + "): " + resp.body());
            }
            try {
                token = MAPPER.readTree(resp.body()).get("token").asText();
            } catch (IOException e) {
                throw new IllegalStateException("Respuesta de login inválida", e);
            }
        }
        return token;
    }

    private HttpResponse<String> enviar(HttpRequest req) {
        try {
            return http.send(req, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo conectar con " + req.uri() + ": " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrumpido", e);
        }
    }

    private static String json(Object o) {
        try {
            return MAPPER.writeValueAsString(o);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
