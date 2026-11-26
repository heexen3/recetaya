package cl.recetaya.recetas.service;

import cl.recetaya.recetas.model.Receta;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Implementación por defecto: solo registra el evento en el log.
 * Se usa en desarrollo local o cuando no hay cola configurada
 * ({@code eventos.publicador=log} o propiedad ausente).
 * Para publicar en Amazon SQS usar {@code eventos.publicador=sqs} (ver {@link SqsPublicadorEventos}).
 */
@Component
@ConditionalOnProperty(name = "eventos.publicador", havingValue = "log", matchIfMissing = true)
public class LogPublicadorEventos implements PublicadorEventos {

    private static final Logger log = LoggerFactory.getLogger(LogPublicadorEventos.class);

    @Override
    public void recetaEmitida(Receta receta) {
        log.info("EVENTO: receta emitida id={} paciente={} detalles={}",
                receta.getId(), receta.getPacienteRut(), receta.getDetalles().size());
    }

    @Override
    public void recetaAnulada(Receta receta) {
        log.info("EVENTO: receta anulada id={} paciente={}", receta.getId(), receta.getPacienteRut());
    }
}
