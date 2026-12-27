package ar.edu.utn.frc.siga.audit.dto.response;

import ar.edu.utn.frc.siga.common.dto.AvatarDto;
import ar.edu.utn.frc.siga.audit.AuditUser;
import ar.edu.utn.frc.siga.audit.model.ActorType;
import ar.edu.utn.frc.siga.audit.model.RevisionKind;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Entrada del registro de auditoría. Según {@code type}:
 * <ul>
 *   <li>{@code CHANGE}: cambio individual. Trae {@code kind}, {@code entityType}, {@code recordId}.
 *       {@code operationId} es null salvo que el cambio pertenezca a una operación.</li>
 *   <li>{@code OPERATION}: operación de negocio en lote. Trae {@code operationId}, {@code recordCount}
 *       y {@code entityTypes}; el detalle se obtiene con {@code GET /v1/audit/operations/{operationId}}.
 *       {@code entityType} and {@code recordId} are null.</li>
 *   <li>{@code TRANSACTION}: transaction without an operation that touched more than one record. Carries {@code revision},
 *       {@code recordCount} and {@code entityTypes}; the detail is fetched with
 *       {@code GET /v1/audit/revisions/{revision}}. {@code operationId}, {@code entityType} and
 *       {@code recordId} are null.</li>
 * </ul>
 * {@code parentOperationId} (only {@code OPERATION}) is the operation that caused this one; the chain is fetched with
 * {@code GET /v1/audit/operations/{operationId}/chain}.
 * {@code actorType} indicates whether a person ({@code HUMAN}) or a system process ({@code SYSTEM}) made
 * the change; a null {@code user} with {@code HUMAN} is a request from the public form.
 * {@code recordLabel} is a readable name for the record of a {@code CHANGE} (null if unavailable); it is calculated on read.
 * {@code changes} is the field-level diff of a record. It is filled in the items of
 * {@code GET /v1/audit/operations/{operationId}} and {@code GET /v1/audit/revisions/{revision}}, and in the main
 * listing for the entries that touch a single record ({@code CHANGE}, or {@code OPERATION} with
 * {@code recordCount == 1}, which also carries {@code recordLabel}). It is empty when no audited field changed.
 * Null means the entry covers several records or the audited state of the record is not available.
 * For {@code OPERATION} and {@code TRANSACTION}, {@code kind} is the change type shared by all their rows,
 * or null if they are mixed. When the {@code kind} filter is applied, it always matches the filter.
 */
public record AuditLogEntryDto(
        AuditLogEntryType type,
        Integer revision,
        LocalDateTime date,
        String user,
        @Schema(description = "Nombre y apellido del usuario. Null si user es null o el usuario ya no existe.")
        String userFullName,
        @Schema(description = "Id del usuario que hizo el cambio. Null si user es null o el usuario ya no existe.")
        Long userId,
        @Schema(description = "Versión de la foto de perfil del usuario que hizo el cambio. Null si no tiene foto.")
        Long photoVersion,
        ActorType actorType,
        String description,
        RevisionKind kind,
        String entityType,
        String recordId,
        @Schema(description = "Etiqueta legible del registro de una entrada de un solo registro (por ejemplo, 'Aula 101, Central · 04/03/2026'). "
                + "Null si la entidad no tiene etiqueta o no se pudo resolver; usar recordId en ese caso.")
        String recordLabel,
        String operationId,
        @Schema(description = "Id de la operación que causó esta (solo OPERATION). Null si no tiene causa. "
                + "Puede apuntar a una operación sin filas visibles con los filtros activos.")
        String parentOperationId,
        Integer recordCount,
        List<String> entityTypes,
        @Schema(description = "Diff por campo de un registro. Null en las entradas de varios registros y si el "
                + "estado auditado no está disponible. Vacío si no cambió ningún campo auditado.")
        List<FieldChangeDto> changes,
        @Schema(description = "Id de la persona a la que se le cambió el usuario o el rol. En una entrada de varios "
                + "registros, solo si todos son de la misma persona. Null en el resto.")
        Long relatedUserId,
        @Schema(description = "Número del pedido de aula. En una entrada de varios registros, solo si es un único "
                + "pedido. Null en el resto.")
        Long roomRequestNumber,
        @Schema(description = "Avatar del usuario que hizo el cambio.")
        AvatarDto avatar) {

    public static AuditLogEntryDto withReferences(AuditLogEntryDto entry, Long relatedUserId, Long roomRequestNumber) {
        return new AuditLogEntryDto(entry.type, entry.revision, entry.date, entry.user, entry.userFullName,
                entry.userId, entry.photoVersion, entry.actorType, entry.description, entry.kind, entry.entityType,
                entry.recordId, entry.recordLabel, entry.operationId, entry.parentOperationId, entry.recordCount,
                entry.entityTypes, entry.changes, relatedUserId, roomRequestNumber, entry.avatar);
    }

    // Static so MapStruct does not read it as a fluent setter.
    public static AuditLogEntryDto withActor(AuditLogEntryDto entry, AuditUser actor) {
        return new AuditLogEntryDto(entry.type, entry.revision, entry.date, entry.user, actor.fullName(), actor.id(),
                actor.photoVersion(), entry.actorType,
                entry.description, entry.kind, entry.entityType, entry.recordId, entry.recordLabel, entry.operationId,
                entry.parentOperationId, entry.recordCount, entry.entityTypes, entry.changes, entry.relatedUserId,
                entry.roomRequestNumber, actor.avatar());
    }
}
