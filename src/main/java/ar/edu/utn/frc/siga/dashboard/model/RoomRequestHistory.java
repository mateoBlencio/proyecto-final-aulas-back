package ar.edu.utn.frc.siga.dashboard.model;

/** Answers count proposals, one item may have several; derived, returned and taken over count items. */
public record RoomRequestHistory(
        int acceptedByDeadline, int confirmed, int reopened, int derived, int returned, int takenOver) {
}
