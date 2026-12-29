package ar.edu.utn.frc.siga.roomrequest.mapper;

import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestTrayRepository.ItemState;
import ar.edu.utn.frc.siga.academic.dto.response.CommissionResponseDto;
import ar.edu.utn.frc.siga.academic.dto.response.SubjectResponseDto;
import ar.edu.utn.frc.siga.common.mapper.CentralMapperConfig;
import ar.edu.utn.frc.siga.roomrequest.dto.response.AssignedClassroomDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.BuildingOptionDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.ClassroomOptionDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemDetailHeaderDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.ReleasedDateDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemResponseDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemRowDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestResponseDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestRowHeaderDto;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequest;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestItem;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import ar.edu.utn.frc.siga.roomrequest.validator.RoomRequestAccessControl;
import java.util.List;

@Mapper(config = CentralMapperConfig.class)
public interface RoomRequestMapper {

    @Mapping(target = "id", source = "request.id")
    @Mapping(target = "subject", source = "subject")
    @Mapping(target = "items", source = "itemDtos")
    RoomRequestResponseDto toDto(RoomRequest request,
                                 SubjectResponseDto subject,
                                 List<RoomRequestItemResponseDto> itemDtos);

    @Mapping(target = "id", source = "item.id")
    @Mapping(target = "commissions", source = "commissions")
    @Mapping(target = "preferredClassrooms", source = "preferredClassrooms")
    @Mapping(target = "currentClassrooms", source = "currentClassrooms")
    @Mapping(target = "assignedClassrooms", source = "assignedClassrooms")
    @Mapping(target = "previousClassroom", source = "previousClassroom")
    @Mapping(target = "derivedBuilding", source = "derivedBuilding")
    @Mapping(target = "returnedFromBuilding", source = "returnedFromBuilding")
    @Mapping(target = "enrolled", source = "enrolled")
    @Mapping(target = "releasedTargetDates", source = "releasedTargetDates")
    @Mapping(target = "reversion", ignore = true)
    @Mapping(target = "endTime", expression = "java(item.endTime())")
    @Mapping(target = "durationMinutes",
             expression = "java(item.getDuration() == null ? null : item.getDuration().toMinutes())")
    RoomRequestItemResponseDto toDto(RoomRequestItem item,
                                     List<CommissionResponseDto> commissions,
                                     List<ClassroomOptionDto> preferredClassrooms,
                                     List<ClassroomOptionDto> currentClassrooms,
                                     List<AssignedClassroomDto> assignedClassrooms,
                                     AssignedClassroomDto previousClassroom,
                                     BuildingOptionDto derivedBuilding,
                                     BuildingOptionDto returnedFromBuilding,
                                     Integer enrolled,
                                     List<ReleasedDateDto> releasedTargetDates);

    @Mapping(target = "id", source = "request.id")
    @Mapping(target = "subject", source = "subject")
    RoomRequestRowHeaderDto toRowHeaderDto(RoomRequest request, SubjectResponseDto subject);

    @Mapping(target = "itemId", source = "item.id")
    @Mapping(target = "referenceDate", source = "state.referenceDate")
    @Mapping(target = "occurred", source = "state.occurred")
    @Mapping(target = "closureReason", source = "state.closureReason")
    @Mapping(target = "closedOn", source = "state.closedOn")
    @Mapping(target = "seen", source = "state.seen")
    @Mapping(target = "request", source = "requestHeader")
    @Mapping(target = "commissions", source = "commissions")
    @Mapping(target = "endTime", expression = "java(item.endTime())")
    @Mapping(target = "derivedBuildingName", source = "derivedBuildingName")
    @Mapping(target = "assignedClassroomCount", source = "assignedClassroomCount")
    @Mapping(target = "requiresSpecialAssignment", expression = "java(item.requiresSpecialAssignment())")
    @Mapping(target = "wasReturned", expression = "java(item.getReturnedFromBuildingId() != null)")
    @Mapping(target = "partiallyResolved",
             expression = "java(assignedClassroomCount != null && assignedClassroomCount > 0 "
                     + "&& assignedClassroomCount < item.getClassroomCount())")
    RoomRequestItemRowDto toRowDto(RoomRequestItem item,
                                   RoomRequestRowHeaderDto requestHeader,
                                   List<CommissionResponseDto> commissions,
                                   String derivedBuildingName,
                                   Integer assignedClassroomCount,
                                   List<RoomRequestAccessControl.Action> allowedActions,
                                   Boolean overlapsWithOtherSubject,
                                   ItemState state);

    @Mapping(target = "id", source = "request.id")
    @Mapping(target = "itemCount", expression = "java(request.getItems().size())")
    @Mapping(target = "subject", source = "subject")
    RoomRequestItemDetailHeaderDto toDetailHeaderDto(RoomRequest request, SubjectResponseDto subject);
}
