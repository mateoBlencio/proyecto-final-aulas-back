package ar.edu.utn.frc.siga.roomrequest.model;

/** What someone did with a request item, read from its audit rows. */
public enum RoomRequestDecisionKind {
    ASSIGNED, DERIVED, RETURNED, TAKEN_OVER, NOTIFIED, ACCEPTED, REOPENED, CANCELLED
}
