package cl.recetaya.inventario.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Reserva de stock asociada a una receta (una por receta). */
@Getter
@Setter
@Entity
@Table(name = "reservas", uniqueConstraints = @UniqueConstraint(name = "uk_reserva_receta", columnNames = "receta_id"))
public class Reserva {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "receta_id", nullable = false)
    private Long recetaId;

    /** Sucursal donde se descontó el stock (null si la reserva se liberó sin llegar a descontar). */
    private Long sucursalId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EstadoReserva estado;

    @Column(nullable = false)
    private LocalDateTime actualizada = LocalDateTime.now();

    @OneToMany(mappedBy = "reserva", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    private List<DetalleReserva> detalles = new ArrayList<>();

    public void agregarDetalle(Long medicamentoId, int cantidad) {
        DetalleReserva d = new DetalleReserva();
        d.setMedicamentoId(medicamentoId);
        d.setCantidad(cantidad);
        d.setReserva(this);
        detalles.add(d);
    }

    public void cambiarEstado(EstadoReserva nuevo) {
        this.estado = nuevo;
        this.actualizada = LocalDateTime.now();
    }
}
