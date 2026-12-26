package ar.edu.utn.frc.siga.roomrequest.mapper;

import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestTrayRepository;
import ar.edu.utn.frc.siga.academic.dto.response.CommissionResponseDto;
import ar.edu.utn.frc.siga.academic.dto.response.SubjectResponseDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.AssignedClassroomDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.BuildingOptionDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.ClassroomOptionDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemDetailHeaderDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemResponseDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemRowDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestResponseDto;
import ar.edu.utn.frc.siga.roomrequest.model.AcademicScope;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequest;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestItem;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestStatus;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import ar.edu.utn.frc.siga.roomrequest.validator.RoomRequestAccessControl;
import java.util.List;

import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("RoomRequestMapper (aislado)")
class RoomRequestMapperTest {

    private static final RoomRequestTrayRepository.ItemState STATE =
            new RoomRequestTrayRepository.ItemState(1L, null, false, null, null, false);

    private final RoomRequestMapper mapper = new RoomRequestMapperImpl();

    @Test
    @DisplayName("la cabecera se arma con la materia y los items que le pasa el composer")
    void headerUsesComposedPieces() {
        SubjectResponseDto subject = new SubjectResponseDto(42L, 101, "Análisis Matemático I", "ANUAL", null, true, null);
        RoomRequestItemResponseDto itemDto =
                mapper.toDto(itemEntity(), null, List.of(), List.of(), List.of(), null, null, null, null, null);

        RoomRequestResponseDto dto = mapper.toDto(requestEntity(), subject, List.of(itemDto));

        assertThat(dto.id()).isEqualTo(1L);
        assertThat(dto.type()).isEqualTo(RoomRequestType.PARTIAL_EXAM_OFF_SCHEDULE);
        assertThat(dto.teacherName()).isEqualTo("Ada Lovelace");
        assertThat(dto.subject()).isSameAs(subject);
        assertThat(dto.items()).containsExactly(itemDto);
    }

    @Test
    @DisplayName("sin materia: la cabecera queda con subject en null")
    void nullSubjectIsAllowed() {
        RoomRequestResponseDto dto = mapper.toDto(requestEntity(), null, List.of());

        assertThat(dto.subject()).isNull();
        assertThat(dto.items()).isEmpty();
    }

    @Test
    @DisplayName("el pedido deriva endTime y durationMinutes de la duración guardada")
    void itemDerivesEndTimeAndDuration() {
        RoomRequestItemResponseDto dto =
                mapper.toDto(itemEntity(), null, List.of(), List.of(), List.of(), null, null, null, null, null);

        assertThat(dto.startTime()).isEqualTo(LocalTime.of(10, 0));
        assertThat(dto.endTime()).isEqualTo(LocalTime.of(12, 0));
        assertThat(dto.durationMinutes()).isEqualTo(120);
    }

    @Test
    @DisplayName("día de dictado y estimado viajan al DTO")
    void itemCarriesDayOfWeekAndEstimated() {
        RoomRequestItem entity = RoomRequestItem.builder()
                .id(5L).position(1).commissionId(7L)
                .dayOfWeek(DayOfWeek.TUESDAY)
                .startTime(LocalTime.of(10, 0)).duration(Duration.ofMinutes(120))
                .estimated(35).classroomCount(1)
                .build();

        RoomRequestItemResponseDto dto =
                mapper.toDto(entity, null, List.of(), List.of(), List.of(), null, null, null, null, null);

        assertThat(dto.dayOfWeek()).isEqualTo(DayOfWeek.TUESDAY);
        assertThat(dto.date()).isNull();
        assertThat(dto.estimated()).isEqualTo(35);
    }

    @Test
    @DisplayName("enrolled y aula(s) actual(es) se pegan tal cual las resolvió el composer")
    void itemUsesEnrolledAndCurrentClassroomsPieces() {
        List<ClassroomOptionDto> current = List.of(new ClassroomOptionDto(9L, 101, "Edif. Ing. Maders"));

        RoomRequestItemResponseDto dto =
                mapper.toDto(itemEntity(), null, List.of(), current, List.of(), null, null, null, 45, null);

        assertThat(dto.enrolled()).isEqualTo(45);
        assertThat(dto.currentClassrooms()).isEqualTo(current);
    }

    @Test
    @DisplayName("un tipo sin aula actual resolviéndose no manda currentClassrooms ni enrolled")
    void itemWithoutSourceEventLeavesEnrolledAndCurrentClassroomsNull() {
        RoomRequestItemResponseDto dto =
                mapper.toDto(itemEntity(), null, List.of(), null, List.of(), null, null, null, null, null);

        assertThat(dto.enrolled()).isNull();
        assertThat(dto.currentClassrooms()).isNull();
    }

    @Test
    @DisplayName("comisión y aulas de preferencia se pegan tal cual las resolvió el composer")
    void itemUsesComposedPieces() {
        CommissionResponseDto commission = new CommissionResponseDto(7L, "3K1", null, null);
        List<ClassroomOptionDto> preferred = List.of(new ClassroomOptionDto(11L, 11, "Pabellón"));

        RoomRequestItemResponseDto dto =
                mapper.toDto(itemEntity(), List.of(commission), preferred, List.of(), List.of(), null, null, null, null, null);

        assertThat(dto.commissions()).containsExactly(commission);
        assertThat(dto.preferredClassrooms()).isEqualTo(preferred);
    }

    @Test
    @DisplayName("el estado del pedido viaja al DTO")
    void itemCarriesStatus() {
        assertThat(mapper.toDto(itemEntity(), null, List.of(), List.of(), List.of(), null, null, null, null, null).status())
                .isEqualTo(RoomRequestStatus.NEW);
    }

    @Test
    @DisplayName("aulas asignadas y edificios de derivación/devolución se pegan tal cual las resolvió el composer")
    void itemUsesAssignmentAndBuildingPieces() {
        List<AssignedClassroomDto> assigned = List.of(new AssignedClassroomDto(12L, 12, "Pabellón", 40));
        BuildingOptionDto derived = new BuildingOptionDto(3L, "Edificio Central");
        BuildingOptionDto returnedFrom = new BuildingOptionDto(4L, "Edificio Anexo");

        RoomRequestItemResponseDto dto =
                mapper.toDto(itemEntity(), null, List.of(), null, assigned, null, derived, returnedFrom, null, null);

        assertThat(dto.assignedClassrooms()).isEqualTo(assigned);
        assertThat(dto.derivedBuilding()).isEqualTo(derived);
        assertThat(dto.returnedFromBuilding()).isEqualTo(returnedFrom);
    }

    @Test
    @DisplayName("notifiedAt, derivedAt y returnedReason viajan del entity al DTO sin pasar por el composer")
    void itemCarriesResolutionTimestampsDirectlyFromEntity() {
        Instant now = Instant.parse("2026-09-01T13:00:00Z");
        RoomRequestItem entity = RoomRequestItem.builder()
                .id(5L).position(1).classroomCount(1)
                .notifiedAt(now).derivedAt(now).returnedReason("no había proyector")
                .build();

        RoomRequestItemResponseDto dto =
                mapper.toDto(entity, null, List.of(), List.of(), List.of(), null, null, null, null, null);

        assertThat(dto.notifiedAt()).isEqualTo(now);
        assertThat(dto.derivedAt()).isEqualTo(now);
        assertThat(dto.returnedReason()).isEqualTo("no había proyector");
    }

    @Test
    @DisplayName("toRowDto: requiresSpecialAssignment, wasReturned y partiallyResolved son calculados")
    void rowDtoComputesSpecialAssignmentReturnedAndPartiallyResolved() {
        RoomRequestItem itemWithComputers = RoomRequestItem.builder()
                .id(5L).position(1).classroomCount(2)
                .requiresComputers(true)
                .build();

        RoomRequestItemRowDto dto = mapper.toRowDto(itemWithComputers, null, List.of(), null, 1, List.of(), false, STATE);

        assertThat(dto.requiresSpecialAssignment()).isTrue();
        assertThat(dto.wasReturned()).isFalse();
        assertThat(dto.partiallyResolved()).isTrue();
        assertThat(dto.assignedClassroomCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("toRowDto: sin cómputo/software/examen con usuarios, no requiere asignación especial")
    void rowDtoWithoutSpecialRequirementsIsFalse() {
        RoomRequestItem plain = RoomRequestItem.builder().id(5L).position(1).classroomCount(1).build();

        RoomRequestItemRowDto dto = mapper.toRowDto(plain, null, List.of(), null, 1, List.of(), false, STATE);

        assertThat(dto.requiresSpecialAssignment()).isFalse();
        assertThat(dto.partiallyResolved()).isFalse();
    }

    @Test
    @DisplayName("toRowDto: returnedFromBuildingId seteado marca wasReturned true")
    void rowDtoWasReturnedTrueWhenReturnedFromBuildingIdIsSet() {
        RoomRequestItem returned = RoomRequestItem.builder()
                .id(5L).position(1).classroomCount(1).returnedFromBuildingId(9L)
                .build();

        RoomRequestItemRowDto dto = mapper.toRowDto(returned, null, List.of(), null, 0, List.of(), false, STATE);

        assertThat(dto.wasReturned()).isTrue();
        assertThat(dto.partiallyResolved()).isFalse();
    }

    @Test
    @DisplayName("toRowDto: allowedActions pasa tal cual a la fila")
    void rowDtoPassesAllowedActionsThrough() {
        RoomRequestItem item = RoomRequestItem.builder().id(5L).position(1).classroomCount(1).build();
        List<RoomRequestAccessControl.Action> actions =
                List.of(RoomRequestAccessControl.Action.ASSIGN, RoomRequestAccessControl.Action.CANCEL);

        RoomRequestItemRowDto dto = mapper.toRowDto(item, null, List.of(), null, 0, actions, false, STATE);

        assertThat(dto.allowedActions()).containsExactly(
                RoomRequestAccessControl.Action.ASSIGN, RoomRequestAccessControl.Action.CANCEL);
    }

    private static RoomRequest requestEntity() {
        return RoomRequest.builder()
                .id(1L)
                .type(RoomRequestType.PARTIAL_EXAM_OFF_SCHEDULE)
                .scope(AcademicScope.GRADO)
                .teacherName("Ada Lovelace")
                .teacherEmail("ada@frc.utn.edu.ar")
                .teacherPhone("351-1234567")
                .subjectId(42L)
                .build();
    }

    @Test
    @DisplayName("el header del detalle trae createdAt como el mismo instante y cuenta todos los pedidos de la solicitud")
    void detailHeaderKeepsCreatedAtInstantAndCountsItems() {
        Instant createdAt = Instant.parse("2026-09-29T17:42:00Z");
        RoomRequest request = RoomRequest.builder().id(9L).teacherName("Ada").build();
        request.addItem(itemEntity());
        request.addItem(itemEntity());
        request.addItem(itemEntity());
        ReflectionTestUtils.setField(request, "createdAt", createdAt);

        RoomRequestItemDetailHeaderDto header = mapper.toDetailHeaderDto(request, null);

        assertThat(header.createdAt()).isEqualTo(createdAt);
        assertThat(header.itemCount()).isEqualTo(3);
    }

    private static RoomRequestItem itemEntity() {
        return RoomRequestItem.builder()
                .id(5L)
                .position(1)
                .commissionId(7L)
                .date(LocalDate.of(2026, 9, 1))
                .startTime(LocalTime.of(10, 0))
                .duration(Duration.ofMinutes(120))
                .estimated(35)
                .classroomCount(1)
                .observations("Observación de prueba")
                .build();
    }
}
