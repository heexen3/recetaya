package cl.recetaya.inventario.service;

import cl.recetaya.inventario.dto.ConsumoReservaRequest;
import cl.recetaya.inventario.dto.LineaReserva;
import cl.recetaya.inventario.dto.ReservaRecetaRequest;
import cl.recetaya.inventario.exception.ReservaConflictoException;
import cl.recetaya.inventario.exception.StockInsuficienteException;
import cl.recetaya.inventario.model.Medicamento;
import cl.recetaya.inventario.model.Stock;
import cl.recetaya.inventario.model.Sucursal;
import cl.recetaya.inventario.repository.MedicamentoRepository;
import cl.recetaya.inventario.repository.StockRepository;
import cl.recetaya.inventario.repository.SucursalRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Reglas de reserva sobre JPA real (H2): sin doble descuento, idempotencia y liberación. */
@DataJpaTest
@ActiveProfiles("test")
@Import(ReservaService.class)
class ReservaServiceTest {

    @Autowired ReservaService service;
    @Autowired StockRepository stocks;
    @Autowired MedicamentoRepository medicamentos;
    @Autowired SucursalRepository sucursales;

    Long med, med2, centro, norte;

    @BeforeEach
    void datos() {
        med = medicamento("PARA-500", "Paracetamol");
        med2 = medicamento("IBU-400", "Ibuprofeno");
        centro = sucursal("Centro");
        norte = sucursal("Norte");
        stock(med, centro, 50);
        stock(med2, centro, 3);
        stock(med, norte, 20);
    }

    @Test
    void reservarDescuentaUnaSolaVezAunqueSeReintente() {
        var r1 = service.reservar(reserva(1L, centro, med, 5));
        var r2 = service.reservar(reserva(1L, centro, med, 5));   // reintento de SQS/Lambda

        assertThat(r1.operacion()).isEqualTo("RESERVADA");
        assertThat(r2.operacion()).isEqualTo("YA_EXISTIA");
        assertThat(cantidad(med, centro)).isEqualTo(45);
    }

    @Test
    void reservarConUnaLineaSinStockNoDescuentaNada() {
        var req = new ReservaRecetaRequest(2L, centro, List.of(new LineaReserva(med, 5), new LineaReserva(med2, 10)));
        assertThatThrownBy(() -> service.reservar(req)).isInstanceOf(StockInsuficienteException.class);
        assertThat(cantidad(med, centro)).isEqualTo(50);
    }

    @Test
    void dispensarConReservaNoVuelveADescontar() {
        service.reservar(reserva(3L, centro, med, 5));
        var r = service.consumir(3L, consumo(centro, med, 5));

        assertThat(r.operacion()).isEqualTo("RESERVA_CONSUMIDA");
        assertThat(r.estado()).isEqualTo("CONSUMIDA");
        assertThat(cantidad(med, centro)).isEqualTo(45);
    }

    @Test
    void dispensarMasDeLoReservadoDescuentaSoloLaDiferencia() {
        service.reservar(reserva(4L, centro, med, 5));
        service.consumir(4L, consumo(centro, med, 7));
        assertThat(cantidad(med, centro)).isEqualTo(43);
    }

    @Test
    void dispensarMenosDeLoReservadoDevuelveElSobrante() {
        service.reservar(reserva(5L, centro, med, 5));
        service.consumir(5L, consumo(centro, med, 2));
        assertThat(cantidad(med, centro)).isEqualTo(48);
    }

    @Test
    void dispensarEnOtraSucursalMueveElDescuento() {
        service.reservar(reserva(6L, centro, med, 5));
        service.consumir(6L, consumo(norte, med, 5));
        assertThat(cantidad(med, centro)).isEqualTo(50);
        assertThat(cantidad(med, norte)).isEqualTo(15);
    }

    @Test
    void dispensarSinReservaDescuentaYUnaReservaTardiaNoHaceNada() {
        var r = service.consumir(7L, consumo(centro, med, 5));
        var tardia = service.reservar(reserva(7L, centro, med, 5)); // llega el evento después

        assertThat(r.operacion()).isEqualTo("DESCUENTO_DIRECTO");
        assertThat(tardia.operacion()).isEqualTo("YA_EXISTIA");
        assertThat(cantidad(med, centro)).isEqualTo(45);
    }

    @Test
    void dispensarDosVecesEsConflicto() {
        service.consumir(8L, consumo(centro, med, 1));
        assertThatThrownBy(() -> service.consumir(8L, consumo(centro, med, 1)))
                .isInstanceOf(ReservaConflictoException.class);
        assertThat(cantidad(med, centro)).isEqualTo(49);
    }

    @Test
    void anularLiberaElStockReservado() {
        service.reservar(reserva(9L, centro, med, 5));
        var r = service.liberar(9L);
        assertThat(r.estado()).isEqualTo("LIBERADA");
        assertThat(cantidad(med, centro)).isEqualTo(50);
        // liberar de nuevo (reintento) no devuelve dos veces
        service.liberar(9L);
        assertThat(cantidad(med, centro)).isEqualTo(50);
        // una receta anulada no se puede dispensar
        assertThatThrownBy(() -> service.consumir(9L, consumo(centro, med, 5)))
                .isInstanceOf(ReservaConflictoException.class);
    }

    @Test
    void anularAntesDeReservarImpideLaReservaTardia() {
        service.liberar(10L);
        var tardia = service.reservar(reserva(10L, centro, med, 5));
        assertThat(tardia.estado()).isEqualTo("LIBERADA");
        assertThat(cantidad(med, centro)).isEqualTo(50);
    }

    @Test
    void noSeLiberaUnaRecetaYaDispensada() {
        service.consumir(11L, consumo(centro, med, 5));
        assertThatThrownBy(() -> service.liberar(11L)).isInstanceOf(ReservaConflictoException.class);
        assertThat(cantidad(med, centro)).isEqualTo(45);
    }

    // ------------------------------------------------------------------

    private ReservaRecetaRequest reserva(Long receta, Long suc, Long medicamento, int cant) {
        return new ReservaRecetaRequest(receta, suc, List.of(new LineaReserva(medicamento, cant)));
    }

    private ConsumoReservaRequest consumo(Long suc, Long medicamento, int cant) {
        return new ConsumoReservaRequest(suc, List.of(new LineaReserva(medicamento, cant)));
    }

    private int cantidad(Long medicamento, Long suc) {
        return stocks.findByMedicamentoIdAndSucursalId(medicamento, suc).orElseThrow().getCantidad();
    }

    private Long medicamento(String codigo, String nombre) {
        Medicamento m = new Medicamento();
        m.setCodigo(codigo);
        m.setNombre(nombre);
        return medicamentos.save(m).getId();
    }

    private Long sucursal(String nombre) {
        Sucursal s = new Sucursal();
        s.setNombre(nombre);
        return sucursales.save(s).getId();
    }

    private void stock(Long medicamento, Long suc, int cant) {
        Stock s = new Stock();
        s.setMedicamento(medicamentos.findById(medicamento).orElseThrow());
        s.setSucursal(sucursales.findById(suc).orElseThrow());
        s.setCantidad(cant);
        stocks.save(s);
    }
}
