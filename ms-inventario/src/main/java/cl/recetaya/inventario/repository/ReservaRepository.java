package cl.recetaya.inventario.repository;

import cl.recetaya.inventario.model.Reserva;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ReservaRepository extends JpaRepository<Reserva, Long> {
    Optional<Reserva> findByRecetaId(Long recetaId);
}
