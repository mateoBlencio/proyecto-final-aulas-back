package ar.edu.utn.frc.siga.audit.mapper;

import ar.edu.utn.frc.siga.audit.dto.RevisionMetadata;
import ar.edu.utn.frc.siga.audit.dto.response.AuditLogEntryDto;
import ar.edu.utn.frc.siga.audit.dto.response.AuditLogEntryType;
import ar.edu.utn.frc.siga.audit.dto.response.FieldChangeDto;
import ar.edu.utn.frc.siga.audit.repository.AuditGroupRow;
import ar.edu.utn.frc.siga.common.mapper.CentralMapperConfig;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

@Mapper(config = CentralMapperConfig.class)
public interface AuditLogEntryMapper {

    @Mapping(target = "type", constant = "CHANGE")
    @Mapping(target = "entityType", source = "entityType")
    @Mapping(target = "description", expression = "java(describe(metadata, entityType))")
    @Mapping(target = "userFullName", ignore = true)
    @Mapping(target = "userId", ignore = true)
    @Mapping(target = "photoVersion", ignore = true)
    @Mapping(target = "parentOperationId", ignore = true)
    @Mapping(target = "recordCount", ignore = true)
    @Mapping(target = "entityTypes", ignore = true)
    @Mapping(target = "relatedUserId", ignore = true)
    @Mapping(target = "avatar", ignore = true)
    @Mapping(target = "roomRequestNumber", ignore = true)
    AuditLogEntryDto toChange(RevisionMetadata metadata, String entityType, String recordLabel, List<FieldChangeDto> changes);

    default AuditLogEntryDto toOperation(AuditGroupRow row) {
        return toOperation(row, null, null);
    }

    default AuditLogEntryDto toOperation(AuditGroupRow row, String recordLabel, List<FieldChangeDto> changes) {
        return new AuditLogEntryDto(AuditLogEntryType.OPERATION, row.revision(), row.date(), row.user(), null, null,
                null, row.actorType(), row.description(), row.commonKind(), null, null, recordLabel, row.operationId(),
                row.parentOperationId(), (int) row.recordCount(), row.entityTypes(), changes, null, null, null);
    }

    default AuditLogEntryDto toTransaction(AuditGroupRow row) {
        return new AuditLogEntryDto(AuditLogEntryType.TRANSACTION, row.revision(), row.date(), row.user(), null, null,
                null, row.actorType(), describeTransaction(row), row.commonKind(), null, null, null, null, null,
                (int) row.recordCount(), row.entityTypes(), null, null, null, null);
    }

    default String describeTransaction(AuditGroupRow row) {
        return row.recordCount() + " cambios en " + String.join(", ", row.entityTypes());
    }

    /** Descripción escrita por el código de la operación, o una derivada del tipo de cambio. */
    default String describe(RevisionMetadata metadata, String entityType) {
        if (metadata.description() != null && !metadata.description().isBlank()) {
            return metadata.description();
        }
        return switch (metadata.kind()) {
            case CREATED -> "Alta de " + entityType;
            case MODIFIED -> "Modificación de " + entityType;
            case DELETED -> "Baja de " + entityType;
        };
    }
}
