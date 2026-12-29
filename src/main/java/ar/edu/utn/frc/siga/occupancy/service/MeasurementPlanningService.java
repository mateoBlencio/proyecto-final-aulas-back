package ar.edu.utn.frc.siga.occupancy.service;

public interface MeasurementPlanningService {

    /** Reconcilia las mediciones pendientes de todas las aulas con cámara contra el estado actual. */
    void planHorizon();

    /** Como {@link #planHorizon()} pero acotado a un aula. Corre dentro de la transacción de quien llama. */
    void planClassroom(Long classroomId);

    void discardClassroom(Long classroomId);
}
