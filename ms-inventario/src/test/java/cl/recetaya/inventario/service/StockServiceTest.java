package cl.recetaya.inventario.service;

import cl.recetaya.inventario.dto.ReservaRequest;
import cl.recetaya.inventario.dto.StockRequest;
import cl.recetaya.inventario.exception.RecursoNoEncontradoException;
import cl.recetaya.inventario.exception.StockInsuficienteException;
import cl.recetaya.inventario.model.Medicamento;
import cl.recetaya.inventario.model.Stock;
import cl.recetaya.inventario.model.Sucursal;
import cl.recetaya.inventario.repository.StockRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StockServiceTest {

    @Mock StockRepository repo;
    @Mock MedicamentoService medicamentos;
    @Mock SucursalService sucursales;
    @InjectMocks StockService service;

    private Stock stock(int cantidad) {
        Medicamento m = new Medicamento();
        m.setId(1L);
        m.setNombre("Paracetamol");
        Sucursal s = new Sucursal();
        s.setId(1L);
        s.setNombre("Centro");
        Stock st = new Stock();
        st.setMedicamento(m);
        st.setSucursal(s);
        st.setCantidad(cantidad);
        return st;
    }

    @Test
    void reservarDescuentaCantidad() {
        when(repo.findByMedicamentoIdAndSucursalId(1L, 1L)).thenReturn(Optional.of(stock(50)));
        when(repo.save(any(Stock.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.reservar(new ReservaRequest(1L, 1L, 5)).cantidad()).isEqualTo(45);
    }

    @Test
    void reservarConStockInsuficienteFalla() {
        when(repo.findByMedicamentoIdAndSucursalId(1L, 1L)).thenReturn(Optional.of(stock(3)));

        assertThatThrownBy(() -> service.reservar(new ReservaRequest(1L, 1L, 5)))
                .isInstanceOf(StockInsuficienteException.class);
        verify(repo, never()).save(any());
    }

    @Test
    void reservarSinRegistroDeStockLanza404() {
        when(repo.findByMedicamentoIdAndSucursalId(1L, 9L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.reservar(new ReservaRequest(1L, 9L, 1)))
                .isInstanceOf(RecursoNoEncontradoException.class);
    }

    @Test
    void fijarCreaStockSiNoExiste() {
        Stock base = stock(0);
        when(repo.findByMedicamentoIdAndSucursalId(1L, 1L)).thenReturn(Optional.empty());
        when(medicamentos.obtener(1L)).thenReturn(base.getMedicamento());
        when(sucursales.obtener(1L)).thenReturn(base.getSucursal());
        when(repo.save(any(Stock.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.fijar(new StockRequest(1L, 1L, 50)).cantidad()).isEqualTo(50);
    }
}
