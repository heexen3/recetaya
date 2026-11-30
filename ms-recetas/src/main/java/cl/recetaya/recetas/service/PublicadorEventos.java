package cl.recetaya.recetas.service;

import cl.recetaya.recetas.model.Receta;

/**
 * Punto de extensión para publicar el evento "receta emitida".
 * Implementaciones (se elige con la propiedad {@code eventos.publicador}):
 * <ul>
 *   <li>{@code log} (por defecto): {@link LogPublicadorEventos}</li>
 *   <li>{@code sqs}: {@link SqsPublicadorEventos}, envía el evento a Amazon SQS</li>
 * </ul>
 */
public interface PublicadorEventos {
    /** RECETA_EMITIDA: la función serverless reserva el stock. */
    void recetaEmitida(Receta receta);

    /** RECETA_ANULADA: la función serverless libera el stock reservado. */
    void recetaAnulada(Receta receta);
}
