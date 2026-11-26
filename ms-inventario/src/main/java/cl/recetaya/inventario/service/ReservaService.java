package cl.recetaya.inventario.service;

import cl.recetaya.inventario.dto.ConsumoReservaRequest;
import cl.recetaya.inventario.dto.LineaReserva;
import cl.recetaya.inventario.dto.ReservaRecetaRequest;
import cl.recetaya.inventario.dto.ReservaResponse;
import cl.recetaya.inventario.exception.RecursoNoEncontradoException;
import cl.recetaya.inventario.exception.ReservaConflictoException;
import cl.recetaya.inventario.exception.StockInsuficienteException;
import cl.recetaya.inventario.model.DetalleReserva;
import cl.recetaya.inventario.model.EstadoReserva;
import cl.recetaya.inventario.model.Reserva;
import cl.recetaya.inventario.model.Stock;
import cl.recetaya.inventario.repository.ReservaRepository;
import cl.recetaya.inventario.repository.StockRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reservas de stock por receta. Todas las operaciones son transaccionales (todo o nada)
 * e idempotentes por receta, porque SQS entrega "al menos una vez" y la Lambda puede reintentar.
 */
@Service
public class ReservaService {

    private static final Logger log = LoggerFactory.getLogger(ReservaService.class);

    private final ReservaRepository reservas;
    private final StockRepository stocks;

    public ReservaService(ReservaRepository reservas, StockRepository stocks) {
        this.reservas = reservas;
        this.stocks = stocks;
    }

    @Transactional(readOnly = true)
    public ReservaResponse obtener(Long recetaId) {
        return ReservaResponse.from(buscar(recetaId), "CONSULTA");
    }

    /** RECETA_EMITIDA: descuenta el stock y deja la reserva RESERVADA. Si ya existe, no hace nada. */
    @Transactional
    public ReservaResponse reservar(ReservaRecetaRequest req) {
        Optional<Reserva> existente = reservas.findByRecetaId(req.recetaId());
        if (existente.isPresent()) {
            log.info("Reserva de receta {} ya existe en estado {}: sin cambios", req.recetaId(), existente.get().getEstado());
            return ReservaResponse.from(existente.get(), "YA_EXISTIA");
        }
        Map<Long, Integer> lineas = agrupar(req.detalles());
        verificarDisponible(lineas, req.sucursalId());
        lineas.forEach((med, cant) -> descontar(med, req.sucursalId(), cant));

        Reserva r = nueva(req.recetaId(), req.sucursalId(), EstadoReserva.RESERVADA, lineas);
        log.info("Stock reservado para receta {} en sucursal {}: {}", req.recetaId(), req.sucursalId(), lineas);
        return ReservaResponse.from(reservas.save(r), "RESERVADA");
    }

    /**
     * Dispensación: consume la reserva sin volver a descontar.
     * <ul>
     *   <li>Sin reserva (la Lambda aún no la procesó o no hay cola): descuenta ahora y la registra CONSUMIDA.</li>
     *   <li>RESERVADA en la misma sucursal: solo ajusta diferencias entre lo reservado y lo entregado.</li>
     *   <li>RESERVADA en otra sucursal: devuelve el stock reservado y descuenta en la sucursal que entrega.</li>
     *   <li>CONSUMIDA o LIBERADA: 409.</li>
     * </ul>
     */
    @Transactional
    public ReservaResponse consumir(Long recetaId, ConsumoReservaRequest req) {
        Map<Long, Integer> entregado = agrupar(req.detalles());
        Optional<Reserva> existente = reservas.findByRecetaId(recetaId);

        if (existente.isEmpty()) {
            verificarDisponible(entregado, req.sucursalId());
            entregado.forEach((med, cant) -> descontar(med, req.sucursalId(), cant));
            log.info("Receta {} dispensada sin reserva previa: descuento directo {}", recetaId, entregado);
            return ReservaResponse.from(
                    reservas.save(nueva(recetaId, req.sucursalId(), EstadoReserva.CONSUMIDA, entregado)),
                    "DESCUENTO_DIRECTO");
        }

        Reserva r = existente.get();
        switch (r.getEstado()) {
            case CONSUMIDA -> throw new ReservaConflictoException("La reserva de la receta " + recetaId + " ya fue consumida");
            case LIBERADA -> throw new ReservaConflictoException("La reserva de la receta " + recetaId + " fue liberada (receta anulada)");
            default -> { }
        }

        Map<Long, Integer> reservado = lineas(r);
        if (r.getSucursalId().equals(req.sucursalId())) {
            // Ajuste por diferencias: delta > 0 se descuenta, delta < 0 se devuelve
            Map<Long, Integer> todos = new LinkedHashMap<>(reservado);
            entregado.keySet().forEach(k -> todos.putIfAbsent(k, 0));
            todos.forEach((med, res) -> {
                int delta = entregado.getOrDefault(med, 0) - res;
                if (delta > 0) descontar(med, req.sucursalId(), delta);
                if (delta < 0) devolver(med, req.sucursalId(), -delta);
            });
        } else {
            reservado.forEach((med, cant) -> devolver(med, r.getSucursalId(), cant));
            entregado.forEach((med, cant) -> descontar(med, req.sucursalId(), cant));
        }
        r.setSucursalId(req.sucursalId());
        r.getDetalles().clear();
        entregado.forEach(r::agregarDetalle);
        r.cambiarEstado(EstadoReserva.CONSUMIDA);
        log.info("Reserva de receta {} consumida (sin doble descuento): {}", recetaId, entregado);
        return ReservaResponse.from(reservas.save(r), "RESERVA_CONSUMIDA");
    }

    /**
     * RECETA_ANULADA: devuelve el stock reservado. Si la reserva aún no existe, deja una LIBERADA
     * (sin descontar) para que un RECETA_EMITIDA tardío no reserve. CONSUMIDA: 409.
     */
    @Transactional
    public ReservaResponse liberar(Long recetaId) {
        Optional<Reserva> existente = reservas.findByRecetaId(recetaId);
        if (existente.isEmpty()) {
            log.info("Receta {} anulada antes de reservar: se registra LIBERADA", recetaId);
            return ReservaResponse.from(reservas.save(nueva(recetaId, null, EstadoReserva.LIBERADA, Map.of())), "LIBERADA");
        }
        Reserva r = existente.get();
        switch (r.getEstado()) {
            case LIBERADA -> {
                return ReservaResponse.from(r, "YA_EXISTIA");
            }
            case CONSUMIDA -> throw new ReservaConflictoException(
                    "La receta " + recetaId + " ya fue dispensada: su stock no se puede liberar");
            default -> { }
        }
        lineas(r).forEach((med, cant) -> devolver(med, r.getSucursalId(), cant));
        r.cambiarEstado(EstadoReserva.LIBERADA);
        log.info("Reserva de receta {} liberada: stock devuelto", recetaId);
        return ReservaResponse.from(reservas.save(r), "LIBERADA");
    }

    // ------------------------------------------------------------------

    private Reserva buscar(Long recetaId) {
        return reservas.findByRecetaId(recetaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No hay reserva para la receta " + recetaId));
    }

    private Reserva nueva(Long recetaId, Long sucursalId, EstadoReserva estado, Map<Long, Integer> lineas) {
        Reserva r = new Reserva();
        r.setRecetaId(recetaId);
        r.setSucursalId(sucursalId);
        r.setEstado(estado);
        lineas.forEach(r::agregarDetalle);
        return r;
    }

    private static Map<Long, Integer> agrupar(List<LineaReserva> detalles) {
        Map<Long, Integer> m = new LinkedHashMap<>();
        detalles.forEach(d -> m.merge(d.medicamentoId(), d.cantidad(), Integer::sum));
        return m;
    }

    private static Map<Long, Integer> lineas(Reserva r) {
        Map<Long, Integer> m = new LinkedHashMap<>();
        for (DetalleReserva d : r.getDetalles()) m.merge(d.getMedicamentoId(), d.getCantidad(), Integer::sum);
        return m;
    }

    private Stock stock(Long medicamentoId, Long sucursalId) {
        return stocks.findByMedicamentoIdAndSucursalId(medicamentoId, sucursalId)
                .orElseThrow(() -> new RecursoNoEncontradoException(
                        "No hay stock del medicamento " + medicamentoId + " en la sucursal " + sucursalId));
    }

    /** Valida todas las líneas antes de descontar ninguna (además del rollback transaccional). */
    private void verificarDisponible(Map<Long, Integer> lineas, Long sucursalId) {
        lineas.forEach((med, cant) -> {
            Stock s = stock(med, sucursalId);
            if (s.getCantidad() < cant) {
                throw new StockInsuficienteException("Stock insuficiente del medicamento " + med
                        + " en sucursal " + sucursalId + ": disponible " + s.getCantidad() + ", solicitado " + cant);
            }
        });
    }

    private void descontar(Long medicamentoId, Long sucursalId, int cantidad) {
        Stock s = stock(medicamentoId, sucursalId);
        if (s.getCantidad() < cantidad) {
            throw new StockInsuficienteException("Stock insuficiente del medicamento " + medicamentoId
                    + " en sucursal " + sucursalId + ": disponible " + s.getCantidad() + ", solicitado " + cantidad);
        }
        s.setCantidad(s.getCantidad() - cantidad);
        stocks.save(s);
    }

    private void devolver(Long medicamentoId, Long sucursalId, int cantidad) {
        Stock s = stock(medicamentoId, sucursalId);
        s.setCantidad(s.getCantidad() + cantidad);
        stocks.save(s);
    }
}
