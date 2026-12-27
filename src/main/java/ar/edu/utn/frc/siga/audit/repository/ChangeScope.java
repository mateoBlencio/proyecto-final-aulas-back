package ar.edu.utn.frc.siga.audit.repository;

/** Scopes a drill-down to an operation or an Envers revision: exactly one is set. */
public record ChangeScope(String operationId, Integer revision) {

    public ChangeScope {
        if ((operationId == null) == (revision == null)) {
            throw new IllegalArgumentException("ChangeScope requires exactly one of: operationId, revision");
        }
    }

    public static ChangeScope ofOperation(String operationId) {
        return new ChangeScope(operationId, null);
    }

    public static ChangeScope ofRevision(int revision) {
        return new ChangeScope(null, revision);
    }
}
