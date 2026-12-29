package ar.edu.utn.frc.siga.roomrequest.service.impl;

import ar.edu.utn.frc.siga.allocation.model.AllocationSource;
import ar.edu.utn.frc.siga.allocation.dto.response.OccurrenceConflictDto;
import ar.edu.utn.frc.siga.allocation.service.AllocationService;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationCommand;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationTarget;
import ar.edu.utn.frc.siga.allocation.service.command.DeallocationCommand;
import ar.edu.utn.frc.siga.auth.dto.response.UserResponseDto;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.auth.service.UserService;
import ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException;
import ar.edu.utn.frc.siga.notification.api.NotificationRequest;
import ar.edu.utn.frc.siga.notification.api.NotificationSender;
import ar.edu.utn.frc.siga.roomrequest.dto.response.AllowedClassroomDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.CandidateBuildingDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.OriginalConflictDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RevertedDateDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.ReversionDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemDetailDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemDetailHeaderDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemResponseDto;
import ar.edu.utn.frc.siga.roomrequest.event.RoomRequestItemAccepted;
import ar.edu.utn.frc.siga.roomrequest.event.RoomRequestItemReopened;
import ar.edu.utn.frc.siga.roomrequest.event.RoomRequestItemTakenOver;
import ar.edu.utn.frc.siga.roomrequest.exception.InvalidRoomRequestException;
import ar.edu.utn.frc.siga.roomrequest.exception.InvalidRoomRequestTransitionException;
import ar.edu.utn.frc.siga.roomrequest.exception.PartialAssignmentReasonRequiredException;
import ar.edu.utn.frc.siga.roomrequest.exception.RoomRequestAlreadyNotifiedException;
import ar.edu.utn.frc.siga.roomrequest.exception.RoomRequestForbiddenException;
import ar.edu.utn.frc.siga.roomrequest.exception.RoomRequestOriginalOccupiedException;
import ar.edu.utn.frc.siga.roomrequest.mapper.RoomRequestComposer;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequest;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestItem;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestItemAllocation;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestStatus;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestType;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestItemRepository;
import ar.edu.utn.frc.siga.roomrequest.validator.RoomRequestAccessControl;
import ar.edu.utn.frc.siga.roomrequest.validator.RoomRequestTransitionValidator;
import ar.edu.utn.frc.siga.space.dto.response.BuildingResponseDto;
import ar.edu.utn.frc.siga.space.dto.response.ClassroomResponseDto;
import ar.edu.utn.frc.siga.space.service.BuildingService;
import ar.edu.utn.frc.siga.space.service.ClassroomService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.context.ApplicationEventPublisher;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("RoomRequestResolutionServiceImpl")
class RoomRequestResolutionServiceImplTest {

    @Mock
    private RoomRequestItemRepository itemRepository;
    @Mock
    private RoomRequestTransitionValidator transitionValidator;
    @Mock
    private RoomRequestAccessControl accessControl;
    @Mock
    private AllocationService allocationService;
    @Mock
    private BuildingService buildingService;
    @Mock
    private UserService userService;
    @Mock
    private NotificationSender notificationSender;
    @Mock
    private ar.edu.utn.frc.siga.events.service.AcademicEventService academicEventService;
    @Mock
    private RoomRequestComposer composer;
    @Mock
    private RoomRequestOccurrenceResolver occurrenceResolver;
    @Mock
    private ar.edu.utn.frc.siga.events.service.OccurrenceService occurrenceService;
    @Mock
    private RoomRequestCandidateResolver candidateResolver;
    @Mock
    private RoomRequestAttendees attendees;
    @Mock
    private ClassroomService classroomService;
    @Mock
    private AcceptanceDeadlineCalculator deadlineCalculator;
    @Mock
    private ApplicationEventPublisher eventPublisher;
    @Mock
    private RoomRequestOriginalRestorer originalRestorer;

    @InjectMocks
    private RoomRequestResolutionServiceImpl service;

    // ---------- cancel ----------

    @Test
    @DisplayName("reason vacío o nulo → 400, sin tocar el repositorio")
    void reasonObligatorio() {
        assertThatThrownBy(() -> service.cancel(1L, "", "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestException.class);
        assertThatThrownBy(() -> service.cancel(1L, null, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestException.class);

        verifyNoInteractions(itemRepository, transitionValidator, allocationService, composer);
    }

    @Test
    @DisplayName("ítem inexistente → 404")
    void itemInexistente() {
        when(itemRepository.findWithRequestById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.cancel(99L, "motivo", "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @ParameterizedTest
    @EnumSource(value = RoomRequestStatus.class, names = {"CANCELLED", "RESOLVED"}, mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("se puede cancelar desde cualquier estado no final salvo RESOLVED")
    void cancelaDesdeCualquierEstadoNoFinal(RoomRequestStatus status) {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(status)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.cancel(1L, "motivo", "subsecretaria@frc.utn.edu.ar");

        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.CANCELLED);
        assertThat(item.getDecisionReason()).isEqualTo("motivo");
        assertThat(item.getDecidedBy()).isEqualTo("subsecretaria@frc.utn.edu.ar");
    }

    @Test
    @DisplayName("CANCELLED → cancel de nuevo: la transición se rechaza")
    void yaCanceladoSeRechaza() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.CANCELLED).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        doThrowOnTransitionTo(RoomRequestStatus.CANCELLED, RoomRequestStatus.CANCELLED);

        assertThatThrownBy(() -> service.cancel(1L, "motivo", "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestTransitionException.class);

        verifyNoInteractions(allocationService, composer);
    }

    @Test
    @DisplayName("RESOLVED → cancel: se rechaza con título propio de 'ya notificado', es terminal")
    void resueltoSeRechaza() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.RESOLVED).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> service.cancel(1L, "motivo", "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(RoomRequestAlreadyNotifiedException.class);

        verifyNoInteractions(allocationService, composer);
    }

    @Test
    @DisplayName("tipo sin aula original con aulas asignadas: retira los espejos y libera solo las principales")
    void liberaAulasAsignadas() {
        RoomRequestItemAllocation allocation1 = RoomRequestItemAllocation.builder()
                .occurrenceId(10L).classroomId(100L).position(1).build();
        RoomRequestItemAllocation allocation2 = RoomRequestItemAllocation.builder()
                .occurrenceId(11L).classroomId(101L).position(2).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(RoomRequestType.FINAL_EXAM))
                .allocations(new java.util.ArrayList<>(List.of(allocation1, allocation2))).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(occurrenceService.findSlot(10L)).thenReturn(slotOfEvent(10L, 77L));
        when(occurrenceResolver.onlyFuture(eq(item), any())).thenAnswer(inv -> inv.getArgument(1));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.cancel(1L, "se cayó el laboratorio", "subsecretaria@frc.utn.edu.ar");

        InOrder order = org.mockito.Mockito.inOrder(occurrenceResolver, allocationService);
        order.verify(occurrenceResolver).releaseOldMirrors(item);
        ArgumentCaptor<DeallocationCommand> captor = ArgumentCaptor.forClass(DeallocationCommand.class);
        order.verify(allocationService).deallocate(captor.capture());
        AllocationTarget.Occurrences target = (AllocationTarget.Occurrences) captor.getValue().targets().getFirst();
        assertThat(target.occurrenceIds()).containsExactly(10L);
        verifyNoInteractions(originalRestorer);
    }

    @ParameterizedTest
    @EnumSource(value = RoomRequestType.class,
            names = {"FINAL_EXAM", "CONFERENCE", "OTHER", "PARTIAL_EXAM_OFF_SCHEDULE"})
    @DisplayName("cancel de un tipo que creó su propio evento: libera, vacía las asignaciones del ítem, flushea y borra el evento de la ocurrencia principal")
    void cancel_tipoConEventoPropio_borraElEvento(RoomRequestType type) {
        RoomRequestItemAllocation principal = RoomRequestItemAllocation.builder()
                .occurrenceId(10L).classroomId(100L).position(1).build();
        RoomRequestItemAllocation mirror = RoomRequestItemAllocation.builder()
                .occurrenceId(11L).classroomId(101L).position(2).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(type))
                .allocations(new java.util.ArrayList<>(List.of(mirror, principal))).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(occurrenceService.findSlot(10L)).thenReturn(slotOfEvent(10L, 77L));
        when(occurrenceResolver.onlyFuture(eq(item), any())).thenAnswer(inv -> inv.getArgument(1));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.cancel(1L, "se suspendió", "subsecretaria@frc.utn.edu.ar");

        InOrder order = inOrder(occurrenceResolver, allocationService, itemRepository, academicEventService);
        order.verify(occurrenceResolver).releaseOldMirrors(item);
        order.verify(allocationService).deallocate(any(DeallocationCommand.class));
        order.verify(itemRepository).flush();
        order.verify(academicEventService).deleteUniqueEvent(77L);
        assertThat(item.getAllocations()).isEmpty();
        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.CANCELLED);
    }

    @ParameterizedTest
    @EnumSource(value = RoomRequestType.class,
            names = {"ONE_TIME_ROOM_CHANGE", "REGULAR_ROOM_CHANGE", "PARTIAL_EXAM_IN_CLASS"})
    @DisplayName("cancel de un tipo con aula original (la clase ya existía): restaura y no borra ningún evento")
    void cancel_tipoConAulaOriginal_noBorraEventos(RoomRequestType type) {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(type)).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(originalRestorer.restore(item, "Solicitud de aula cancelada: se suspendió", true))
                .thenReturn(new RoomRequestOriginalRestorer.Restoration(List.of(), List.of(), List.of(), List.of(), Map.of()));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.cancel(1L, "se suspendió", "subsecretaria@frc.utn.edu.ar");

        verifyNoInteractions(academicEventService);
        verify(itemRepository, never()).flush();
    }

    @Test
    @DisplayName("ítem sin nada asignado (NEW): no llama a deallocate")
    void sinAsignacionesNoLiberaNada() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.cancel(1L, "el docente se arrepintió", "subsecretaria@frc.utn.edu.ar");

        verify(allocationService, never()).deallocate(any());
    }

    // ---------- findAllowedClassrooms / findCandidateBuildings: delegación ----------
    // La lógica de disponibilidad se prueba en RoomRequestCandidateResolverTest; acá solo se
    // confirma que el service delega en el resolver y devuelve tal cual lo que este resuelve.

    private static final String AUXILIAR = "auxiliar@frc.utn.edu.ar";

    @Test
    @DisplayName("findAllowedClassrooms: autoriza la lectura del ítem y delega en RoomRequestCandidateResolver")
    void findAllowedClassrooms_delega() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        List<AllowedClassroomDto> expected = List.of(
                new AllowedClassroomDto(101L, 101, 1L, "Edificio Central", 40, true, null, List.of(), false, true));
        when(candidateResolver.findAllowedClassrooms(1L)).thenReturn(expected);

        assertThat(service.findAllowedClassrooms(1L, AUXILIAR)).isSameAs(expected);

        verify(accessControl).authorizeRead(item, AUXILIAR);
    }

    @Test
    @DisplayName("findAllowedClassrooms: si authorizeRead rechaza, propaga 403 y no consulta al resolver")
    void findAllowedClassrooms_sinPermisoDeLectura() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        doThrow(new RoomRequestForbiddenException("READ", "ver")).when(accessControl).authorizeRead(item, AUXILIAR);

        assertThatThrownBy(() -> service.findAllowedClassrooms(1L, AUXILIAR))
                .isInstanceOf(RoomRequestForbiddenException.class);

        verifyNoInteractions(candidateResolver);
    }

    @Test
    @DisplayName("findAllowedClassrooms: ítem inexistente → 404 sin consultar al resolver")
    void findAllowedClassrooms_itemInexistente() {
        when(itemRepository.findWithRequestById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findAllowedClassrooms(99L, AUXILIAR))
                .isInstanceOf(ResourceNotFoundException.class);

        verifyNoInteractions(candidateResolver, accessControl);
    }

    @Test
    @DisplayName("findCandidateBuildings: autoriza la lectura del ítem y delega en RoomRequestCandidateResolver")
    void findCandidateBuildings_delega() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        List<CandidateBuildingDto> expected = List.of(new CandidateBuildingDto(1L, "Edificio Central", 2, null));
        when(candidateResolver.findCandidateBuildings(1L)).thenReturn(expected);

        assertThat(service.findCandidateBuildings(1L, AUXILIAR)).isSameAs(expected);

        verify(accessControl).authorizeRead(item, AUXILIAR);
    }

    @Test
    @DisplayName("findCandidateBuildings: si authorizeRead rechaza, propaga 403 y no consulta al resolver")
    void findCandidateBuildings_sinPermisoDeLectura() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        doThrow(new RoomRequestForbiddenException("READ", "ver")).when(accessControl).authorizeRead(item, AUXILIAR);

        assertThatThrownBy(() -> service.findCandidateBuildings(1L, AUXILIAR))
                .isInstanceOf(RoomRequestForbiddenException.class);

        verifyNoInteractions(candidateResolver);
    }

    // ---------- derive ----------

    @Test
    @DisplayName("derive: edificio activo y con auxiliar → pasa a DERIVED_TO_BUILDING")
    void derive_ok() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(buildingService.findById(1L)).thenReturn(new BuildingResponseDto(1L, "Edificio Central", true, null));
        when(userService.findByRoleForBuilding(SystemRole.AUXILIAR_AULICO, 1L)).thenReturn(List.of(auxiliar()));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.derive(1L, 1L, "subsecretaria@frc.utn.edu.ar");

        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.DERIVED_TO_BUILDING);
        assertThat(item.getDerivedBuildingId()).isEqualTo(1L);
        assertThat(item.getDerivedAt()).isNotNull();
    }

    @Test
    @DisplayName("derive: un pedido sin requisitos especiales y un edificio sin aulas libres también se deriva")
    void derive_sinAulasLibresNiRequisitosEspeciales() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .requiresComputers(false).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(buildingService.findById(1L)).thenReturn(new BuildingResponseDto(1L, "Edificio Central", true, null));
        when(userService.findByRoleForBuilding(SystemRole.AUXILIAR_AULICO, 1L)).thenReturn(List.of(auxiliar()));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.derive(1L, 1L, "subsecretaria@frc.utn.edu.ar");

        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.DERIVED_TO_BUILDING);
        verifyNoInteractions(candidateResolver);
    }

    @Test
    @DisplayName("derive: edificio sin auxiliar áulico asignado se rechaza")
    void derive_sinAuxiliarAsignado() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(buildingService.findById(1L)).thenReturn(new BuildingResponseDto(1L, "Edificio Central", true, null));
        when(userService.findByRoleForBuilding(SystemRole.AUXILIAR_AULICO, 1L)).thenReturn(List.of());

        assertThatThrownBy(() -> service.derive(1L, 1L, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestException.class);
        verifyNoInteractions(candidateResolver, composer);
    }

    @Test
    @DisplayName("derive: edificio inactivo se rechaza")
    void derive_edificioInactivo() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(buildingService.findById(1L)).thenReturn(new BuildingResponseDto(1L, "Edificio Central", false, null));

        assertThatThrownBy(() -> service.derive(1L, 1L, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestException.class);
        verifyNoInteractions(userService, candidateResolver, composer);
    }

    @Test
    @DisplayName("derive: edificio inexistente → 404")
    void derive_edificioInexistente() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(buildingService.findById(99L)).thenThrow(ResourceNotFoundException.of("Building", 99L));

        assertThatThrownBy(() -> service.derive(1L, 99L, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("derive: desde IN_EVALUATION se rechaza (solo sale desde NEW)")
    void derive_desdeEnEvaluacionSeRechaza() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        doThrowOnTransitionTo(RoomRequestStatus.IN_EVALUATION, RoomRequestStatus.DERIVED_TO_BUILDING);

        assertThatThrownBy(() -> service.derive(1L, 1L, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestTransitionException.class);
        verifyNoInteractions(buildingService, composer);
    }

    @Test
    @DisplayName("derive: ítem inexistente → 404")
    void derive_itemInexistente() {
        when(itemRepository.findWithRequestById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.derive(99L, 1L, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ---------- return ----------

    @Test
    @DisplayName("return: reason vacío o nulo → 400, sin tocar el repositorio")
    void return_reasonObligatorio() {
        assertThatThrownBy(() -> service.returnItem(1L, "", "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestException.class);
        assertThatThrownBy(() -> service.returnItem(1L, null, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestException.class);

        verifyNoInteractions(itemRepository, transitionValidator, composer);
    }

    @Test
    @DisplayName("return: DERIVED_TO_BUILDING → NEW, copia el edificio a returnedFromBuildingId y limpia derivedBuildingId/derivedAt")
    void return_ok() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.DERIVED_TO_BUILDING)
                .derivedBuildingId(5L).derivedAt(Instant.now()).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.returnItem(1L, "el laboratorio se bloqueó", "auxiliar@frc.utn.edu.ar");

        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.NEW);
        assertThat(item.getReturnedFromBuildingId()).isEqualTo(5L);
        assertThat(item.getReturnedReason()).isEqualTo("el laboratorio se bloqueó");
        assertThat(item.getDerivedBuildingId()).isNull();
        assertThat(item.getDerivedAt()).isNull();
    }

    @Test
    @DisplayName("return: un segundo return pisa returnedFromBuildingId/returnedReason con los datos nuevos")
    void return_segundaVezPisaDatosAnteriores() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.DERIVED_TO_BUILDING)
                .derivedBuildingId(7L).derivedAt(Instant.now())
                .returnedFromBuildingId(5L).returnedReason("motivo viejo").build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.returnItem(1L, "motivo nuevo", "auxiliar@frc.utn.edu.ar");

        assertThat(item.getReturnedFromBuildingId()).isEqualTo(7L);
        assertThat(item.getReturnedReason()).isEqualTo("motivo nuevo");
    }

    @Test
    @DisplayName("return: solo sale desde DERIVED_TO_BUILDING, NEW se rechaza")
    void return_soloDesdeDerivado() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        doThrowOnTransitionTo(RoomRequestStatus.NEW, RoomRequestStatus.NEW);

        assertThatThrownBy(() -> service.returnItem(1L, "motivo", "auxiliar@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestTransitionException.class);
        verifyNoInteractions(composer);
    }

    @Test
    @DisplayName("return: ítem inexistente → 404")
    void return_itemInexistente() {
        when(itemRepository.findWithRequestById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.returnItem(99L, "motivo", "auxiliar@frc.utn.edu.ar"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ---------- takeOver ----------

    private RoomRequestItem derivedItem(RoomRequestStatus status, LocalDate date) {
        return RoomRequestItem.builder().id(1L).status(status)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).date(date)
                .derivedBuildingId(1L).derivedAt(Instant.parse("2027-03-10T12:00:00.123Z")).build();
    }

    @Test
    @DisplayName("takeOver: reason vacío o nulo → 400, sin tocar el repositorio")
    void takeOver_reasonObligatorio() {
        assertThatThrownBy(() -> service.takeOver(1L, " ", "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestException.class);
        assertThatThrownBy(() -> service.takeOver(1L, null, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestException.class);

        verifyNoInteractions(itemRepository, accessControl, notificationSender, composer);
    }

    @Test
    @DisplayName("takeOver: ítem inexistente → 404")
    void takeOver_itemInexistente() {
        when(itemRepository.findWithRequestById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.takeOver(99L, "motivo", "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("takeOver: sin permiso TAKE_OVER no cambia el ítem ni manda mail")
    void takeOver_sinPermiso() {
        RoomRequestItem item = derivedItem(RoomRequestStatus.IN_EVALUATION, LocalDate.now().plusDays(5));
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        org.mockito.Mockito.doThrow(new RoomRequestForbiddenException("no", "no"))
                .when(accessControl).authorize(item, "auxiliar@frc.utn.edu.ar", RoomRequestAccessControl.Action.TAKE_OVER);

        assertThatThrownBy(() -> service.takeOver(1L, "motivo", "auxiliar@frc.utn.edu.ar"))
                .isInstanceOf(RoomRequestForbiddenException.class);

        assertThat(item.getDerivedBuildingId()).isEqualTo(1L);
        verifyNoInteractions(notificationSender, composer);
    }

    @Test
    @DisplayName("takeOver: RESOLVED sin fechas futuras → 400 y el ítem queda derivado")
    void takeOver_resueltoConFechaPasada() {
        RoomRequestItem item = derivedItem(RoomRequestStatus.RESOLVED, LocalDate.now().minusDays(1));
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> service.takeOver(1L, "motivo", "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestException.class);

        assertThat(item.getDerivedBuildingId()).isEqualTo(1L);
        verifyNoInteractions(notificationSender);
    }

    @Test
    @DisplayName("takeOver: RESOLVED con fecha de hoy se retoma (el corte es estricto hacia el pasado)")
    void takeOver_resueltoConFechaDeHoy() {
        RoomRequestItem item = derivedItem(RoomRequestStatus.RESOLVED, LocalDate.now(java.time.ZoneId.of("America/Argentina/Buenos_Aires")));
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(buildingService.findById(1L)).thenReturn(new BuildingResponseDto(1L, "Edificio Central", true, null));
        when(userService.findByRoleForBuilding(SystemRole.AUXILIAR_AULICO, 1L)).thenReturn(List.of());
        when(composer.composeItem(item)).thenReturn(mockResponse());
        when(composer.composeDetail(item)).thenReturn(mockDetail());

        service.takeOver(1L, "motivo", "subsecretaria@frc.utn.edu.ar");

        assertThat(item.getDerivedBuildingId()).isNull();
        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.RESOLVED);
    }

    @Test
    @DisplayName("takeOver con auxiliares: retoma sin cambiar el estado y encola un mail con la clave de idempotencia de la derivación")
    @SuppressWarnings("unchecked")
    void takeOver_conAuxiliares_mandaMail() {
        RoomRequestItem item = derivedItem(RoomRequestStatus.NOTIFIED, LocalDate.now().plusDays(5));
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(buildingService.findById(1L)).thenReturn(new BuildingResponseDto(1L, "Edificio Central", true, null));
        when(userService.findByRoleForBuilding(SystemRole.AUXILIAR_AULICO, 1L)).thenReturn(List.of(
                new UserResponseDto(1L, "ana@utn.edu.ar", "Ana", "Perez", List.of(), null, null, null),
                new UserResponseDto(2L, "luis@utn.edu.ar", "Luis", "Gomez", List.of(), null, null, null)));
        when(composer.composeDetail(item)).thenReturn(mockDetail());
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.takeOver(1L, "se resuelve desde subsecretaría", "subsecretaria@frc.utn.edu.ar");

        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.NOTIFIED);
        assertThat(item.getDerivedBuildingId()).isNull();
        assertThat(item.getReturnedFromBuildingId()).isEqualTo(1L);
        ArgumentCaptor<NotificationRequest> captor = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notificationSender).send(captor.capture());
        NotificationRequest request = captor.getValue();
        assertThat(request.template()).isEqualTo(ar.edu.utn.frc.siga.notification.api.NotificationTemplate.ROOM_REQUEST_TAKEN_OVER);
        assertThat(request.idempotencyKey()).isEqualTo("room-request-item:1:TAKEN_OVER:"
                + Instant.parse("2027-03-10T12:00:00.123Z").toEpochMilli());
        assertThat(request.recipients()).extracting(ar.edu.utn.frc.siga.notification.api.NotificationRecipient::email)
                .containsExactly("ana@utn.edu.ar", "luis@utn.edu.ar");
        assertThat(request.model().get("edificio")).isEqualTo("Edificio Central");
        assertThat(request.model().get("motivo")).isEqualTo("se resuelve desde subsecretaría");
        assertThat((String) request.model().get("resumen")).contains("#1").contains("notificado al docente")
                .endsWith("Ya no aparece en su bandeja.");
    }

    @Test
    @DisplayName("takeOver: publica RoomRequestItemTakenOver con el edificio que perdió el pedido, el estado sin cambio, el docente, el motivo y el actor")
    void takeOver_publicaEvento() {
        RoomRequestItem item = derivedItem(RoomRequestStatus.NOTIFIED, LocalDate.now().plusDays(5));
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(buildingService.findById(1L)).thenReturn(new BuildingResponseDto(1L, "Edificio Central", true, null));
        when(userService.findByRoleForBuilding(SystemRole.AUXILIAR_AULICO, 1L)).thenReturn(List.of());
        when(composer.composeItem(item)).thenReturn(mockResponse());
        when(composer.composeDetail(item)).thenReturn(mockDetail());

        service.takeOver(1L, "se resuelve desde subsecretaría", "subsecretaria@frc.utn.edu.ar");

        ArgumentCaptor<RoomRequestItemTakenOver> captor = ArgumentCaptor.forClass(RoomRequestItemTakenOver.class);
        verify(eventPublisher).publishEvent(captor.capture());
        RoomRequestItemTakenOver event = captor.getValue();
        assertThat(event.operationId()).isNotBlank();
        assertThat(event.itemId()).isEqualTo(1L);
        assertThat(event.buildingId()).isEqualTo(1L);
        assertThat(event.buildingName()).isEqualTo("Edificio Central");
        assertThat(event.status()).isEqualTo("NOTIFIED");
        assertThat(event.teacherName()).isEqualTo("Ada Lovelace");
        assertThat(event.reason()).isEqualTo("se resuelve desde subsecretaría");
        assertThat(event.actor()).isEqualTo("subsecretaria@frc.utn.edu.ar");
        assertThat(event.occurredAt()).isNotNull();
    }

    @Test
    @DisplayName("takeOver sin auxiliares en el edificio: retoma y no encola ningún mail")
    void takeOver_sinAuxiliares_noMandaMail() {
        RoomRequestItem item = derivedItem(RoomRequestStatus.IN_EVALUATION, LocalDate.now().plusDays(5));
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(buildingService.findById(1L)).thenReturn(new BuildingResponseDto(1L, "Edificio Central", true, null));
        when(userService.findByRoleForBuilding(SystemRole.AUXILIAR_AULICO, 1L)).thenReturn(List.of());
        when(composer.composeItem(item)).thenReturn(mockResponse());
        when(composer.composeDetail(item)).thenReturn(mockDetail());

        service.takeOver(1L, "motivo", "subsecretaria@frc.utn.edu.ar");

        assertThat(item.getDerivedBuildingId()).isNull();
        verifyNoInteractions(notificationSender);
    }

    @Test
    @DisplayName("takeOver: si falla el encolado del mail, el error se propaga para que se deshaga el retomado")
    void takeOver_falloElMail_sePropaga() {
        RoomRequestItem item = derivedItem(RoomRequestStatus.IN_EVALUATION, LocalDate.now().plusDays(5));
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(buildingService.findById(1L)).thenReturn(new BuildingResponseDto(1L, "Edificio Central", true, null));
        when(userService.findByRoleForBuilding(SystemRole.AUXILIAR_AULICO, 1L)).thenReturn(List.of(auxiliar()));
        when(composer.composeDetail(item)).thenReturn(mockDetail());
        doThrow(new IllegalStateException("smtp caído")).when(notificationSender).send(any());

        assertThatThrownBy(() -> service.takeOver(1L, "motivo", "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("smtp caído");
    }

    // ---------- notify ----------

    @Test
    @DisplayName("notify: IN_EVALUATION con aula asignada pasa a NOTIFIED, sella notifiedAt, plazo y ronda, y publica el evento del mail")
    void notify_ok() {
        RoomRequestItemAllocation allocation = RoomRequestItemAllocation.builder()
                .occurrenceId(500L).classroomId(101L).position(1).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(RoomRequestType.FINAL_EXAM))
                .allocations(new java.util.ArrayList<>(List.of(allocation))).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(composer.composeItem(item)).thenReturn(mockResponse());
        Instant deadline = Instant.parse("2027-03-10T15:00:00Z");
        when(deadlineCalculator.calculate(any(), any())).thenReturn(deadline);

        service.notify(1L, "subsecretaria@frc.utn.edu.ar");

        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.NOTIFIED);
        assertThat(item.getNotifiedAt()).isNotNull();
        assertThat(item.getAcceptanceDeadline()).isEqualTo(deadline);
        assertThat(item.getNotificationRound()).isEqualTo(1);

        assertThat(publishedNotified()).containsExactly(new RoomRequestItemNotified(1L, 1, "subsecretaria@frc.utn.edu.ar"));
    }

    @Test
    @DisplayName("notify: no manda el mail ni consulta a los auxiliares dentro de la transacción, solo publica el evento")
    void notify_noEnviaElMailDirecto() {
        RoomRequestItemAllocation allocation = RoomRequestItemAllocation.builder()
                .occurrenceId(500L).classroomId(101L).position(1).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .derivedBuildingId(7L).request(requestOfType(RoomRequestType.FINAL_EXAM))
                .allocations(new java.util.ArrayList<>(List.of(allocation))).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(composer.composeItem(item)).thenReturn(mockResponse());
        when(deadlineCalculator.calculate(any(), any())).thenReturn(Instant.parse("2027-03-10T15:00:00Z"));

        service.notify(1L, "auxiliar@frc.utn.edu.ar");

        verifyNoInteractions(notificationSender, userService);
        assertThat(publishedNotified()).containsExactly(new RoomRequestItemNotified(1L, 1, "auxiliar@frc.utn.edu.ar"));
    }

    @Test
    @DisplayName("notify: el evento del mail lleva el actor tal como lo recibió notify (va en copia del mail)")
    void notify_elEventoLlevaElActor() {
        RoomRequestItemAllocation allocation = RoomRequestItemAllocation.builder()
                .occurrenceId(500L).classroomId(101L).position(1).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(RoomRequestType.FINAL_EXAM))
                .allocations(new java.util.ArrayList<>(List.of(allocation))).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(composer.composeItem(item)).thenReturn(mockResponse());
        when(deadlineCalculator.calculate(any(), any())).thenReturn(Instant.parse("2027-03-10T15:00:00Z"));

        service.notify(1L, "Auxiliar.Aulico@frc.utn.edu.ar");

        assertThat(publishedNotified()).singleElement().satisfies(event -> {
            assertThat(event.actor()).isEqualTo("Auxiliar.Aulico@frc.utn.edu.ar");
            assertThat(event.itemId()).isEqualTo(1L);
            assertThat(event.round()).isEqualTo(1);
        });
    }

    @Test
    @DisplayName("notify: devuelve el ítem compuesto ya notificado, no el detalle")
    void notify_devuelveElItemCompuesto() {
        RoomRequestItemAllocation allocation = RoomRequestItemAllocation.builder()
                .occurrenceId(500L).classroomId(101L).position(1).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(RoomRequestType.FINAL_EXAM))
                .allocations(new java.util.ArrayList<>(List.of(allocation))).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        RoomRequestItemResponseDto composed = mockResponse();
        when(composer.composeItem(item)).thenReturn(composed);

        assertThat(service.notify(1L, "subsecretaria@frc.utn.edu.ar")).isSameAs(composed);

        verify(composer, never()).composeDetail(any());
    }

    @Test
    @DisplayName("notify: llamado dos veces devuelve 200 las dos veces con el mismo notifiedAt, sin renotificar")
    void notify_idempotente() {
        RoomRequestItemAllocation allocation = RoomRequestItemAllocation.builder()
                .occurrenceId(500L).classroomId(101L).position(1).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(RoomRequestType.FINAL_EXAM))
                .allocations(new java.util.ArrayList<>(List.of(allocation))).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(composer.composeItem(item)).thenReturn(mockResponse());
        when(deadlineCalculator.calculate(any(), any())).thenReturn(Instant.parse("2027-03-10T15:00:00Z"));

        service.notify(1L, "subsecretaria@frc.utn.edu.ar");
        Instant firstNotifiedAt = item.getNotifiedAt();
        service.notify(1L, "subsecretaria@frc.utn.edu.ar");

        assertThat(item.getNotifiedAt()).isEqualTo(firstNotifiedAt);
        assertThat(publishedNotified()).hasSize(1);
    }

    @Test
    @DisplayName("notify: ítem ya notificado no vuelve a publicar el evento del mail")
    void notify_yaNotificado_noReenviaNotificacion() {
        RoomRequestItemAllocation allocation = RoomRequestItemAllocation.builder()
                .occurrenceId(500L).classroomId(101L).position(1).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.RESOLVED)
                .request(requestOfType(RoomRequestType.FINAL_EXAM))
                .allocations(new java.util.ArrayList<>(List.of(allocation)))
                .notifiedAt(Instant.now())
                .build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.notify(1L, "subsecretaria@frc.utn.edu.ar");

        assertThat(publishedNotified()).isEmpty();
        verifyNoInteractions(notificationSender);
    }

    @Test
    @DisplayName("notify: pedido resuelto de menos (1 de 2 aulas) funciona igual")
    void notify_resolucionParcial() {
        RoomRequestItemAllocation allocation = RoomRequestItemAllocation.builder()
                .occurrenceId(500L).classroomId(101L).position(1).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(2)
                .allocations(new java.util.ArrayList<>(List.of(allocation))).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.notify(1L, "subsecretaria@frc.utn.edu.ar");

        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.NOTIFIED);
    }

    @Test
    @DisplayName("notify: estado distinto de IN_EVALUATION se rechaza con conflicto")
    void notify_estadoInvalido() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        doThrowOnTransitionTo(RoomRequestStatus.NEW, RoomRequestStatus.NOTIFIED);

        assertThatThrownBy(() -> service.notify(1L, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestTransitionException.class);
        verifyNoInteractions(notificationSender, composer, eventPublisher);
    }

    @ParameterizedTest
    @EnumSource(value = RoomRequestStatus.class, names = {"NOTIFIED", "RESOLVED"})
    @DisplayName("notify: en NOTIFIED o RESOLVED es idempotente y no publica otro evento de mail")
    void notify_idempotenteEnNotificadoYResuelto(RoomRequestStatus status) {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(status)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).notifiedAt(Instant.now()).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.notify(1L, "subsecretaria@frc.utn.edu.ar");

        assertThat(publishedNotified()).isEmpty();
        verifyNoInteractions(notificationSender);
        verify(transitionValidator, never()).validateTransition(any(), any());
    }

    @Test
    @DisplayName("notify: un pedido reabierto se notifica de nuevo, suma una ronda y el evento lleva la ronda nueva")
    void notify_pedidoReabierto_segundaRonda() {
        RoomRequestItemAllocation allocation = RoomRequestItemAllocation.builder()
                .occurrenceId(500L).classroomId(101L).position(1).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).notifiedAt(Instant.now().minusSeconds(3600))
                .notificationRound(1).allocations(new java.util.ArrayList<>(List.of(allocation))).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.notify(1L, "subsecretaria@frc.utn.edu.ar");

        assertThat(publishedNotified()).containsExactly(new RoomRequestItemNotified(1L, 2, "subsecretaria@frc.utn.edu.ar"));
        assertThat(item.getNotificationRound()).isEqualTo(2);
    }

    @Test
    @DisplayName("notify: la fecha del evento y su hora llegan a la calculadora de plazo")
    void notify_pasaElInicioDelEventoAlPlazo() {
        RoomRequestItemAllocation allocation = RoomRequestItemAllocation.builder()
                .occurrenceId(500L).classroomId(101L).position(1).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(RoomRequestType.FINAL_EXAM))
                .date(java.time.LocalDate.of(2027, 3, 13)).startTime(java.time.LocalTime.of(12, 0))
                .allocations(new java.util.ArrayList<>(List.of(allocation))).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.notify(1L, "subsecretaria@frc.utn.edu.ar");

        verify(deadlineCalculator).calculate(any(), eq(java.time.LocalDateTime.of(2027, 3, 13, 12, 0)));
    }

    @Test
    @DisplayName("notify: en un cambio regular el evento es la próxima clase")
    void notify_cambioRegularUsaLaProximaClase() {
        RoomRequestItemAllocation allocation = RoomRequestItemAllocation.builder()
                .occurrenceId(500L).classroomId(101L).position(1).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(RoomRequestType.REGULAR_ROOM_CHANGE))
                .startTime(java.time.LocalTime.of(18, 0))
                .allocations(new java.util.ArrayList<>(List.of(allocation))).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(occurrenceResolver.nextClassDate(item)).thenReturn(Optional.of(java.time.LocalDate.of(2027, 3, 9)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.notify(1L, "subsecretaria@frc.utn.edu.ar");

        verify(deadlineCalculator).calculate(any(), eq(java.time.LocalDateTime.of(2027, 3, 9, 18, 0)));
    }

    // ---------- confirm ----------

    @Test
    @DisplayName("confirm: NOTIFIED pasa a RESOLVED, registra quién aceptó, limpia el plazo y publica el evento")
    void confirm_ok() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NOTIFIED)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).notifiedAt(Instant.now())
                .acceptanceDeadline(Instant.now().plusSeconds(3600)).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.confirm(1L, "subsecretaria@frc.utn.edu.ar");

        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.RESOLVED);
        assertThat(item.getAcceptedBy()).isEqualTo("subsecretaria@frc.utn.edu.ar");
        assertThat(item.getAcceptedAt()).isNotNull();
        assertThat(item.getAcceptanceDeadline()).isNull();
        verify(accessControl).authorize(item, "subsecretaria@frc.utn.edu.ar", RoomRequestAccessControl.Action.CONFIRM);
        ArgumentCaptor<RoomRequestItemAccepted> captor = ArgumentCaptor.forClass(RoomRequestItemAccepted.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue().itemId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("confirm: desde un estado que no es NOTIFIED la transición se rechaza")
    void confirm_estadoInvalido() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        doThrowOnTransitionTo(RoomRequestStatus.IN_EVALUATION, RoomRequestStatus.RESOLVED);

        assertThatThrownBy(() -> service.confirm(1L, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestTransitionException.class);
        verifyNoInteractions(eventPublisher, composer);
    }

    // ---------- reopen ----------

    @Test
    @DisplayName("reopen: sin motivo se rechaza antes de tocar el repositorio")
    void reopen_motivoObligatorio() {
        assertThatThrownBy(() -> service.reopen(1L, " ", "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestException.class);
        verifyNoInteractions(itemRepository, eventPublisher);
    }

    @Test
    @DisplayName("reopen: NOTIFIED vuelve a IN_EVALUATION, guarda el motivo en reopenReason, deja decisionReason y limpia la aceptación pero conserva notifiedAt")
    void reopen_desdeNotificado() {
        Instant notifiedAt = Instant.now().minusSeconds(3600);
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NOTIFIED)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).notifiedAt(notifiedAt).notificationRound(1)
                .decisionReason("No había más aulas libres")
                .acceptanceDeadline(Instant.now().plusSeconds(3600)).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.reopen(1L, "la 204 queda lejos", "subsecretaria@frc.utn.edu.ar");

        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.IN_EVALUATION);
        assertThat(item.getReopenReason()).isEqualTo("la 204 queda lejos");
        assertThat(item.getDecisionReason()).isEqualTo("No había más aulas libres");
        assertThat(item.getNotifiedAt()).isEqualTo(notifiedAt);
        assertThat(item.getNotificationRound()).isEqualTo(1);
        assertThat(item.getAcceptanceDeadline()).isNull();
        assertThat(item.getAcceptedAt()).isNull();
        assertThat(item.getAcceptedBy()).isNull();
        verify(eventPublisher).publishEvent(any(RoomRequestItemReopened.class));
    }

    @Test
    @DisplayName("reopen: RESOLVED con fecha futura se reabre y limpia lo aceptado")
    void reopen_resueltoConFechaFutura() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.RESOLVED)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).date(java.time.LocalDate.now().plusDays(3))
                .notifiedAt(Instant.now()).acceptedAt(Instant.now()).acceptedBy("SISTEMA").build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.reopen(1L, "el proyector no anda", "subsecretaria@frc.utn.edu.ar");

        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.IN_EVALUATION);
        assertThat(item.getAcceptedAt()).isNull();
        assertThat(item.getAcceptedBy()).isNull();
    }

    @Test
    @DisplayName("reopen: RESOLVED con fecha pasada se rechaza (ejemplo 5 del doc)")
    void reopen_resueltoConFechaPasada() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.RESOLVED)
                .request(requestOfType(RoomRequestType.PARTIAL_EXAM_OFF_SCHEDULE))
                .date(java.time.LocalDate.now().minusDays(2)).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> service.reopen(1L, "motivo", "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestException.class);
        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.RESOLVED);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("reopen: RESOLVED de un cambio regular sin clases futuras se rechaza")
    void reopen_cambioRegularSinClasesFuturas() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.RESOLVED)
                .request(requestOfType(RoomRequestType.REGULAR_ROOM_CHANGE)).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(occurrenceResolver.nextClassDate(item)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.reopen(1L, "motivo", "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestException.class);
    }

    @Test
    @DisplayName("reopen: RESOLVED de un cambio regular con clases futuras se reabre")
    void reopen_cambioRegularConClasesFuturas() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.RESOLVED)
                .request(requestOfType(RoomRequestType.REGULAR_ROOM_CHANGE)).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(occurrenceResolver.nextClassDate(item)).thenReturn(Optional.of(java.time.LocalDate.now().plusDays(7)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.reopen(1L, "motivo", "subsecretaria@frc.utn.edu.ar");

        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.IN_EVALUATION);
    }

    @ParameterizedTest
    @EnumSource(value = RoomRequestStatus.class, names = {"NEW", "DERIVED_TO_BUILDING", "IN_EVALUATION", "CANCELLED"})
    @DisplayName("reopen: solo desde NOTIFIED o RESOLVED")
    void reopen_estadoInvalido(RoomRequestStatus status) {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(status)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> service.reopen(1L, "motivo", "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestTransitionException.class);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("cancel: un cambio regular libera solo las fechas futuras sin original guardado")
    void cancel_cambioRegularLiberaSoloFuturasSinOriginal() {
        RoomRequestItemAllocation past = RoomRequestItemAllocation.builder()
                .occurrenceId(10L).classroomId(100L).position(1).build();
        RoomRequestItemAllocation future = RoomRequestItemAllocation.builder()
                .occurrenceId(11L).classroomId(101L).position(1).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NOTIFIED)
                .request(requestOfType(RoomRequestType.REGULAR_ROOM_CHANGE))
                .allocations(List.of(past, future)).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(originalRestorer.restore(eq(item), any(), eq(true)))
                .thenReturn(restoration(List.of(), List.of(), List.of(), List.of(11L)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.cancel(1L, "motivo", "subsecretaria@frc.utn.edu.ar");

        ArgumentCaptor<DeallocationCommand> captor = ArgumentCaptor.forClass(DeallocationCommand.class);
        verify(allocationService).deallocate(captor.capture());
        AllocationTarget.Occurrences target = (AllocationTarget.Occurrences) captor.getValue().targets().getFirst();
        assertThat(target.occurrenceIds()).containsExactly(11L);
        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.CANCELLED);
    }

    @Test
    @DisplayName("cancel: con el original libre retira espejos, restaura todo o nada, no libera y mueve las filas al original")
    void cancel_conOriginalLibreRestauraYNoLibera() {
        RoomRequestItemAllocation row = RoomRequestItemAllocation.builder().occurrenceId(10L).classroomId(200L)
                .position(1).originalCaptured(true).originalClassroomId(100L)
                .originalSource(AllocationSource.SYSACAD).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(RoomRequestType.ONE_TIME_ROOM_CHANGE))
                .allocations(List.of(row)).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(originalRestorer.restore(eq(item), any(), eq(true)))
                .thenReturn(restoration(List.of(10L), List.of(), List.of(), List.of()));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.cancel(1L, "motivo", "subsecretaria@frc.utn.edu.ar");

        InOrder order = inOrder(occurrenceResolver, originalRestorer);
        order.verify(occurrenceResolver).releaseOldMirrors(item);
        order.verify(originalRestorer).restore(eq(item), any(), eq(true));
        verify(allocationService, never()).deallocate(any());
        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.CANCELLED);
        assertThat(row.getClassroomId()).isEqualTo(100L);
    }

    @Test
    @DisplayName("cancel: con una fecha ocupada lanza 409 con los conflictos y deja el ítem, las filas y las aulas como estaban")
    void cancel_conOriginalOcupadoLanza409SinCambios() {
        RoomRequestItemAllocation row = RoomRequestItemAllocation.builder().occurrenceId(10L).classroomId(200L)
                .position(1).originalCaptured(true).originalClassroomId(100L)
                .originalSource(AllocationSource.MANUAL).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NOTIFIED)
                .request(requestOfType(RoomRequestType.REGULAR_ROOM_CHANGE))
                .allocations(List.of(row)).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        OccurrenceConflictDto conflict = new OccurrenceConflictDto(10L, LocalDate.of(2027, 3, 9), null, null, 100L,
                5L, 6L, 7L, 90);
        RoomRequestOriginalRestorer.Restoration restoration = restoration(List.of(), List.of(conflict), List.of(), List.of());
        OriginalConflictDto conflictDto = new OriginalConflictDto(LocalDate.of(2027, 3, 9), null, null);
        when(originalRestorer.restore(eq(item), any(), eq(true))).thenReturn(restoration);
        when(originalRestorer.toConflicts(restoration)).thenReturn(List.of(conflictDto));

        assertThatThrownBy(() -> service.cancel(1L, "motivo", "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOfSatisfying(RoomRequestOriginalOccupiedException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(org.springframework.http.HttpStatus.CONFLICT);
                    assertThat(e.getProperties()).containsEntry("code", "ORIGINAL_CLASSROOM_OCCUPIED")
                            .containsEntry("itemId", 1L).containsEntry("conflicts", List.of(conflictDto));
                });

        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.NOTIFIED);
        assertThat(row.getClassroomId()).isEqualTo(200L);
        verify(allocationService, never()).deallocate(any());
        verifyNoInteractions(composer);
    }

    @Test
    @DisplayName("cancel: libera además las fechas cuyo aula original está desactivada")
    void cancel_liberaLasFechasConOriginalDesactivado() {
        RoomRequestItemAllocation restored = RoomRequestItemAllocation.builder().occurrenceId(10L).classroomId(200L)
                .position(1).originalCaptured(true).originalClassroomId(100L).build();
        RoomRequestItemAllocation deactivated = RoomRequestItemAllocation.builder().occurrenceId(11L).classroomId(200L)
                .position(1).originalCaptured(true).originalClassroomId(101L).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(RoomRequestType.REGULAR_ROOM_CHANGE))
                .allocations(List.of(restored, deactivated)).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(originalRestorer.restore(eq(item), any(), eq(true)))
                .thenReturn(restoration(List.of(10L), List.of(), List.of(11L), List.of()));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.cancel(1L, "motivo", "subsecretaria@frc.utn.edu.ar");

        ArgumentCaptor<DeallocationCommand> captor = ArgumentCaptor.forClass(DeallocationCommand.class);
        verify(allocationService).deallocate(captor.capture());
        AllocationTarget.Occurrences target = (AllocationTarget.Occurrences) captor.getValue().targets().getFirst();
        assertThat(target.occurrenceIds()).containsExactly(11L);
        assertThat(restored.getClassroomId()).isEqualTo(100L);
        assertThat(deactivated.getClassroomId()).isEqualTo(200L);
    }

    @Test
    @DisplayName("reopen: NOTIFIED de un cambio regular restaura sin todo o nada, mueve las filas, fija reabierto_desde y devuelve la reversión")
    void reopen_notificadoRestauraYDevuelveReversion() {
        RoomRequestItemAllocation row = RoomRequestItemAllocation.builder().occurrenceId(10L).classroomId(200L)
                .position(1).originalCaptured(true).originalClassroomId(100L).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NOTIFIED)
                .request(requestOfType(RoomRequestType.REGULAR_ROOM_CHANGE)).notificationRound(1)
                .allocations(List.of(row)).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        RoomRequestOriginalRestorer.Restoration restoration = restoration(List.of(10L), List.of(), List.of(), List.of());
        ReversionDto reversion = new ReversionDto(List.of(new RevertedDateDto(LocalDate.of(2027, 3, 9), null)), List.of());
        when(originalRestorer.restore(eq(item), any(), eq(false))).thenReturn(restoration);
        when(originalRestorer.toReversion(item, restoration)).thenReturn(reversion);
        when(composer.composeItem(item)).thenReturn(mockResponse());

        RoomRequestItemResponseDto response = service.reopen(1L, "la 204 queda lejos", "subsecretaria@frc.utn.edu.ar");

        assertThat(response.reversion()).isSameAs(reversion);
        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.IN_EVALUATION);
        assertThat(row.getClassroomId()).isEqualTo(100L);
        assertThat(item.getReopenedFromNotifiedOn()).isNotNull();
        verify(allocationService, never()).deallocate(any());
    }

    @Test
    @DisplayName("reopen: RESOLVED de un cambio regular no toca el calendario ni devuelve reversión")
    void reopen_resueltoNoRestauraNiDevuelveReversion() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.RESOLVED)
                .request(requestOfType(RoomRequestType.REGULAR_ROOM_CHANGE)).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(occurrenceResolver.nextClassDate(item)).thenReturn(Optional.of(LocalDate.now().plusDays(7)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        RoomRequestItemResponseDto response = service.reopen(1L, "motivo", "subsecretaria@frc.utn.edu.ar");

        assertThat(response.reversion()).isNull();
        assertThat(item.getReopenedFromNotifiedOn()).isNull();
        verifyNoInteractions(originalRestorer, allocationService);
    }

    @Test
    @DisplayName("reopen: NOTIFIED de un tipo creado por SIGA no restaura ni devuelve reversión")
    void reopen_tipoSinAulaOriginalNoRestaura() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NOTIFIED)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).notificationRound(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        RoomRequestItemResponseDto response = service.reopen(1L, "motivo", "subsecretaria@frc.utn.edu.ar");

        assertThat(response.reversion()).isNull();
        verifyNoInteractions(originalRestorer, allocationService);
    }

    @ParameterizedTest
    @EnumSource(value = RoomRequestType.class, names = {"ONE_TIME_ROOM_CHANGE", "REGULAR_ROOM_CHANGE", "PARTIAL_EXAM_IN_CLASS"})
    @DisplayName("assign: en los tipos con aula original la lee antes del reallocate, la guarda en la fila y completa el aula anterior")
    void assign_capturaElOriginalAntesDeReasignar(RoomRequestType type) {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(type)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(104L))).thenReturn(List.of(classroom(104L, 1L, "A")));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 1, false)).thenReturn(List.of(List.of(9000L)));
        when(originalRestorer.captureOriginals(List.of(9000L)))
                .thenReturn(Map.of(9000L, new RoomRequestItemAllocation.Original(77L, AllocationSource.SYSACAD)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(104L), null, "sub@frc.utn.edu.ar");

        InOrder order = inOrder(originalRestorer, allocationService);
        order.verify(originalRestorer).captureOriginals(List.of(9000L));
        order.verify(allocationService).reallocate(any());
        assertThat(item.getPreviousClassroomId()).isEqualTo(77L);
        RoomRequestItemAllocation row = item.getAllocations().getFirst();
        assertThat(row.getClassroomId()).isEqualTo(104L);
        assertThat(row.getOriginalClassroomId()).isEqualTo(77L);
        assertThat(row.getOriginalSource()).isEqualTo(AllocationSource.SYSACAD);
        assertThat(row.isOriginalCaptured()).isTrue();
    }

    @Test
    @DisplayName("assign: en un tipo creado por SIGA no consulta el original")
    void assign_tipoSinAulaOriginalNoCaptura() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(104L))).thenReturn(List.of(classroom(104L, 1L, "A")));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 1, false)).thenReturn(List.of(List.of(9000L)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(104L), null, "sub@frc.utn.edu.ar");

        verifyNoInteractions(originalRestorer);
        assertThat(item.getPreviousClassroomId()).isNull();
    }

    @ParameterizedTest
    @EnumSource(value = RoomRequestType.class, names = {"ONE_TIME_ROOM_CHANGE", "REGULAR_ROOM_CHANGE", "PARTIAL_EXAM_IN_CLASS"})
    @DisplayName("assign: al reasignar con todas las ocurrencias con fila no relee el original y conserva el de las filas")
    void assign_reasignarConTodasConFilaNoCapturaElOriginal(RoomRequestType type) {
        RoomRequestItemAllocation row = RoomRequestItemAllocation.builder().occurrenceId(9000L).classroomId(104L)
                .position(1).originalCaptured(true).originalClassroomId(77L)
                .originalSource(AllocationSource.SYSACAD).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(type)).classroomCount(1).previousClassroomId(77L)
                .allocations(new java.util.ArrayList<>(List.of(row))).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(105L))).thenReturn(List.of(classroom(105L, 1L, "A")));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 1, true)).thenReturn(List.of(List.of(9000L)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(105L), null, "sub@frc.utn.edu.ar");

        verify(originalRestorer, never()).captureOriginals(any());
        verify(allocationService).reallocate(any());
        assertThat(item.getPreviousClassroomId()).isEqualTo(77L);
        assertThat(row.getClassroomId()).isEqualTo(105L);
        assertThat(row.getOriginalClassroomId()).isEqualTo(77L);
        assertThat(row.getOriginalSource()).isEqualTo(AllocationSource.SYSACAD);
    }

    @Test
    @DisplayName("assign: la primera asignación de un cambio de aula sí captura el original")
    void assign_primeraAsignacionCapturaElOriginal() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.ONE_TIME_ROOM_CHANGE)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(104L))).thenReturn(List.of(classroom(104L, 1L, "A")));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 1, false)).thenReturn(List.of(List.of(9000L)));
        when(originalRestorer.captureOriginals(List.of(9000L)))
                .thenReturn(Map.of(9000L, new RoomRequestItemAllocation.Original(77L, AllocationSource.SYSACAD)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(104L), null, "sub@frc.utn.edu.ar");

        verify(originalRestorer).captureOriginals(List.of(9000L));
        assertThat(item.getPreviousClassroomId()).isEqualTo(77L);
    }

    private static RoomRequestItemAllocation principalRow(long occurrenceId, long classroomId, Long originalClassroomId) {
        return RoomRequestItemAllocation.builder().occurrenceId(occurrenceId).classroomId(classroomId)
                .position(1).originalCaptured(true).originalClassroomId(originalClassroomId)
                .originalSource(originalClassroomId == null ? null : AllocationSource.SYSACAD).build();
    }

    private static RoomRequestItemAllocation rowOf(RoomRequestItem item, long occurrenceId) {
        return item.getAllocations().stream().filter(a -> a.getOccurrenceId() == occurrenceId).findFirst().orElseThrow();
    }

    @ParameterizedTest
    @EnumSource(value = RoomRequestType.class, names = {"ONE_TIME_ROOM_CHANGE", "REGULAR_ROOM_CHANGE", "PARTIAL_EXAM_IN_CLASS"})
    @DisplayName("assign: primera asignación captura todas las ocurrencias principales, sin las de los espejos")
    void assign_primeraAsignacionCapturaTodasLasPrincipales(RoomRequestType type) {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(type)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(104L))).thenReturn(List.of(classroom(104L, 1L, "A")));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 1, false))
                .thenReturn(List.of(List.of(9000L, 9001L, 9002L)));
        when(originalRestorer.captureOriginals(List.of(9000L, 9001L, 9002L))).thenReturn(Map.of(
                9000L, new RoomRequestItemAllocation.Original(70L, AllocationSource.SYSACAD),
                9001L, new RoomRequestItemAllocation.Original(71L, AllocationSource.MANUAL),
                9002L, new RoomRequestItemAllocation.Original(72L, AllocationSource.SYSACAD)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(104L), null, "sub@frc.utn.edu.ar");

        verify(originalRestorer).captureOriginals(List.of(9000L, 9001L, 9002L));
        assertThat(rowOf(item, 9000L).getOriginalClassroomId()).isEqualTo(70L);
        assertThat(rowOf(item, 9001L).getOriginalClassroomId()).isEqualTo(71L);
        assertThat(rowOf(item, 9001L).getOriginalSource()).isEqualTo(AllocationSource.MANUAL);
        assertThat(rowOf(item, 9002L).getOriginalClassroomId()).isEqualTo(72L);
        assertThat(item.getPreviousClassroomId()).isEqualTo(70L);
    }

    @ParameterizedTest
    @EnumSource(value = RoomRequestType.class, names = {"ONE_TIME_ROOM_CHANGE", "REGULAR_ROOM_CHANGE", "PARTIAL_EXAM_IN_CLASS"})
    @DisplayName("assign: al reasignar captura solo la ocurrencia nueva sin fila; las que tienen fila conservan su original")
    void assign_reasignarCapturaSoloLaOcurrenciaNuevaSinFila(RoomRequestType type) {
        RoomRequestItemAllocation rowA = principalRow(9000L, 104L, 70L);
        RoomRequestItemAllocation rowB = principalRow(9001L, 104L, 71L);
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(type)).classroomCount(1).previousClassroomId(70L)
                .allocations(new java.util.ArrayList<>(List.of(rowA, rowB))).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(105L))).thenReturn(List.of(classroom(105L, 1L, "A")));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 1, true))
                .thenReturn(List.of(List.of(9000L, 9001L, 9002L)));
        when(originalRestorer.captureOriginals(List.of(9002L)))
                .thenReturn(Map.of(9002L, new RoomRequestItemAllocation.Original(72L, AllocationSource.SYSACAD)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(105L), null, "sub@frc.utn.edu.ar");

        InOrder order = inOrder(originalRestorer, allocationService);
        order.verify(originalRestorer).captureOriginals(List.of(9002L));
        order.verify(allocationService).reallocate(any());
        verify(originalRestorer, org.mockito.Mockito.times(1)).captureOriginals(any());
        RoomRequestItemAllocation rowC = rowOf(item, 9002L);
        assertThat(rowC.getClassroomId()).isEqualTo(105L);
        assertThat(rowC.getOriginalClassroomId()).isEqualTo(72L);
        assertThat(rowC.getOriginalSource()).isEqualTo(AllocationSource.SYSACAD);
        assertThat(rowC.isOriginalCaptured()).isTrue();
        assertThat(rowA.getClassroomId()).isEqualTo(105L);
        assertThat(rowA.getOriginalClassroomId()).isEqualTo(70L);
        assertThat(rowB.getClassroomId()).isEqualTo(105L);
        assertThat(rowB.getOriginalClassroomId()).isEqualTo(71L);
        assertThat(item.getPreviousClassroomId()).isEqualTo(70L);
    }

    @Test
    @DisplayName("assign: al reasignar, una ocurrencia nueva que no tenía aula queda con original nulo y no falla")
    void assign_reasignarOcurrenciaNuevaSinAulaPreviaQuedaConOriginalNulo() {
        RoomRequestItemAllocation rowA = principalRow(9000L, 104L, 70L);
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(RoomRequestType.REGULAR_ROOM_CHANGE)).classroomCount(1).previousClassroomId(70L)
                .allocations(new java.util.ArrayList<>(List.of(rowA))).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(105L))).thenReturn(List.of(classroom(105L, 1L, "A")));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 1, true))
                .thenReturn(List.of(List.of(9000L, 9002L)));
        when(originalRestorer.captureOriginals(List.of(9002L))).thenReturn(Map.of());
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(105L), null, "sub@frc.utn.edu.ar");

        verify(originalRestorer).captureOriginals(List.of(9002L));
        RoomRequestItemAllocation rowC = rowOf(item, 9002L);
        assertThat(rowC.getClassroomId()).isEqualTo(105L);
        assertThat(rowC.getOriginalClassroomId()).isNull();
        assertThat(rowC.getOriginalSource()).isNull();
        assertThat(rowC.isOriginalCaptured()).isTrue();
        assertThat(rowA.getOriginalClassroomId()).isEqualTo(70L);
        assertThat(item.getPreviousClassroomId()).isEqualTo(70L);
    }

    @Test
    @DisplayName("assign: reasignar con mirrors captura solo la posición 1 y solo los ids sin fila")
    void assign_reasignarConMirrorsCapturaSoloPosicionUnoSinFila() {
        RoomRequestItemAllocation principal = principalRow(9000L, 104L, 70L);
        RoomRequestItemAllocation mirror = RoomRequestItemAllocation.builder().occurrenceId(9100L).classroomId(106L)
                .position(2).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(RoomRequestType.REGULAR_ROOM_CHANGE)).classroomCount(2).previousClassroomId(70L)
                .allocations(new java.util.ArrayList<>(List.of(principal, mirror))).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(105L, 107L)))
                .thenReturn(List.of(classroom(105L, 1L, "A"), classroom(107L, 1L, "B")));
        when(occurrenceResolver.releaseOldMirrors(item)).thenReturn(List.of(9100L));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 2, true))
                .thenReturn(List.of(List.of(9000L, 9002L), List.of(9200L, 9202L)));
        when(originalRestorer.captureOriginals(List.of(9002L)))
                .thenReturn(Map.of(9002L, new RoomRequestItemAllocation.Original(72L, AllocationSource.SYSACAD)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(105L, 107L), null, "sub@frc.utn.edu.ar");

        verify(originalRestorer).captureOriginals(List.of(9002L));
        verify(originalRestorer, org.mockito.Mockito.times(1)).captureOriginals(any());
        assertThat(principal.getOriginalClassroomId()).isEqualTo(70L);
        assertThat(rowOf(item, 9002L).getOriginalClassroomId()).isEqualTo(72L);
        assertThat(rowOf(item, 9200L).getPosition()).isEqualTo(2);
        assertThat(rowOf(item, 9200L).isOriginalCaptured()).isFalse();
        assertThat(rowOf(item, 9200L).getOriginalClassroomId()).isNull();
        assertThat(rowOf(item, 9202L).isOriginalCaptured()).isFalse();
        assertThat(item.getAllocations()).extracting(RoomRequestItemAllocation::getOccurrenceId)
                .doesNotContain(9100L);
    }

    @ParameterizedTest
    @EnumSource(value = RoomRequestType.class,
            names = {"FINAL_EXAM", "CONFERENCE", "OTHER", "PARTIAL_EXAM_OFF_SCHEDULE"})
    @DisplayName("assign: los tipos sin aula original nunca llaman a captureOriginals, ni en la primera asignación ni al reasignar")
    void assign_tiposSinAulaOriginalNuncaCapturan(RoomRequestType type) {
        RoomRequestItem first = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(type)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(first));
        when(classroomService.findByIds(List.of(104L))).thenReturn(List.of(classroom(104L, 1L, "A")));
        when(occurrenceResolver.resolveOccurrencesBySlot(first, 1, false)).thenReturn(List.of(List.of(9000L)));
        when(composer.composeItem(first)).thenReturn(mockResponse());

        service.assign(1L, List.of(104L), null, "sub@frc.utn.edu.ar");

        RoomRequestItemAllocation previous = RoomRequestItemAllocation.builder().occurrenceId(9000L).classroomId(104L)
                .position(1).build();
        RoomRequestItem reassigned = RoomRequestItem.builder().id(2L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(type)).classroomCount(1)
                .allocations(new java.util.ArrayList<>(List.of(previous))).build();
        when(itemRepository.findWithRequestById(2L)).thenReturn(Optional.of(reassigned));
        when(classroomService.findByIds(List.of(105L))).thenReturn(List.of(classroom(105L, 1L, "A")));
        when(occurrenceResolver.resolveOccurrencesBySlot(reassigned, 1, true))
                .thenReturn(List.of(List.of(9000L, 9001L)));
        when(composer.composeItem(reassigned)).thenReturn(mockResponse());

        service.assign(2L, List.of(105L), null, "sub@frc.utn.edu.ar");

        verifyNoInteractions(originalRestorer);
        assertThat(first.getPreviousClassroomId()).isNull();
        assertThat(reassigned.getPreviousClassroomId()).isNull();
    }

    private static RoomRequestOriginalRestorer.Restoration restoration(List<Long> restored,
            List<OccurrenceConflictDto> occupied, List<Long> deactivated, List<Long> withoutOriginal) {
        return new RoomRequestOriginalRestorer.Restoration(restored, occupied, deactivated, withoutOriginal,
                java.util.Map.of());
    }

    @Test
    @DisplayName("notify: sin ninguna aula asignada se rechaza")
    void notify_sinAulas() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> service.notify(1L, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestException.class);
        verifyNoInteractions(notificationSender, composer);
    }

    @Test
    @DisplayName("notify: ítem inexistente → 404")
    void notify_itemInexistente() {
        when(itemRepository.findWithRequestById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.notify(99L, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ---------- assign: validación de forma ----------
    // La lógica de "qué ocurrencia(s) le corresponden al ítem" vive en RoomRequestOccurrenceResolver
    // (con su propio test); acá se prueba la orquestación de assign(): validaciones de forma,
    // manejo de reason, y cómo se arma el AllocationCommand a partir de lo que el resolver devuelve.

    @Test
    @DisplayName("assign: RESOLVED (ya notificado) se rechaza tras autorizar la lectura y antes de validar la forma o la acción")
    void assign_yaNotificadoSeRechaza() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.RESOLVED)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(2).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> service.assign(1L, List.of(104L), null, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(RoomRequestAlreadyNotifiedException.class);
        verify(accessControl).authorizeRead(item, "subsecretaria@frc.utn.edu.ar");
        verify(accessControl, never()).authorize(any(), any(), any());
        verifyNoInteractions(transitionValidator, allocationService, occurrenceResolver, composer);
    }

    @Test
    @DisplayName("assign: NOTIFIED también se rechaza: primero hay que reabrir")
    void assign_notificadoSeRechaza() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NOTIFIED)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> service.assign(1L, List.of(104L), null, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(RoomRequestAlreadyNotifiedException.class);
        verify(accessControl).authorizeRead(item, "subsecretaria@frc.utn.edu.ar");
        verify(accessControl, never()).authorize(any(), any(), any());
        verifyNoInteractions(transitionValidator, allocationService, occurrenceResolver, composer);
    }

    // ---------- RR-04: un auxiliar ajeno recibe 403 antes que el 409 de estado ----------

    private void ajenoNoLee(RoomRequestItem item) {
        doThrow(new RoomRequestForbiddenException("READ", "ver")).when(accessControl).authorizeRead(item, AUXILIAR);
    }

    @Test
    @DisplayName("assign de un auxiliar ajeno sobre un ítem NOTIFIED: 403, no el 409 de ya notificado")
    void assign_auxiliarAjenoSobreNotificadoRecibe403() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NOTIFIED)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        ajenoNoLee(item);

        assertThatThrownBy(() -> service.assign(1L, List.of(104L), null, AUXILIAR))
                .isInstanceOf(RoomRequestForbiddenException.class);
        verifyNoInteractions(transitionValidator, allocationService, occurrenceResolver, composer);
    }

    @Test
    @DisplayName("assignAutomatic de un auxiliar ajeno sobre un ítem RESOLVED: 403, no el 409 de ya notificado")
    void assignAutomatic_auxiliarAjenoSobreResueltoRecibe403() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.RESOLVED)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        ajenoNoLee(item);

        assertThatThrownBy(() -> service.assignAutomatic(1L, List.of(104L), "motivo", AUXILIAR))
                .isInstanceOf(RoomRequestForbiddenException.class);
        verifyNoInteractions(transitionValidator, allocationService, occurrenceResolver, composer);
    }

    @Test
    @DisplayName("cancel de un auxiliar ajeno sobre un ítem RESOLVED: 403, no el 409 de ya notificado")
    void cancel_auxiliarAjenoSobreResueltoRecibe403() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.RESOLVED)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        ajenoNoLee(item);

        assertThatThrownBy(() -> service.cancel(1L, "motivo", AUXILIAR))
                .isInstanceOf(RoomRequestForbiddenException.class);
        verifyNoInteractions(transitionValidator, allocationService, composer);
        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.RESOLVED);
    }

    @Test
    @DisplayName("cancel de un auxiliar ajeno sobre un ítem en un estado sin transición a CANCELLED: 403, no el rechazo de transición")
    void cancel_auxiliarAjenoRecibe403AntesQueLaTransicion() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.CANCELLED).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        ajenoNoLee(item);

        assertThatThrownBy(() -> service.cancel(1L, "motivo", AUXILIAR))
                .isInstanceOf(RoomRequestForbiddenException.class);
        verifyNoInteractions(transitionValidator, allocationService, composer);
    }

    @Test
    @DisplayName("derive de un auxiliar ajeno: 403 antes de validar la transición y de tocar el edificio")
    void derive_auxiliarAjenoRecibe403AntesQueLaTransicion() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NOTIFIED).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        ajenoNoLee(item);

        assertThatThrownBy(() -> service.derive(1L, 1L, AUXILIAR))
                .isInstanceOf(RoomRequestForbiddenException.class);
        verifyNoInteractions(transitionValidator, buildingService, userService, composer);
        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.NOTIFIED);
    }

    @Test
    @DisplayName("returnItem de un auxiliar ajeno: 403 antes de validar la transición")
    void return_auxiliarAjenoRecibe403AntesQueLaTransicion() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NOTIFIED)
                .derivedBuildingId(2L).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        ajenoNoLee(item);

        assertThatThrownBy(() -> service.returnItem(1L, "motivo", AUXILIAR))
                .isInstanceOf(RoomRequestForbiddenException.class);
        verifyNoInteractions(transitionValidator, composer);
        assertThat(item.getDerivedBuildingId()).isEqualTo(2L);
    }

    @Test
    @DisplayName("cancel del dueño sobre un ítem RESOLVED: sigue el 409 informativo de ya notificado")
    void cancel_duenoSobreResueltoSigueRecibiendo409() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.RESOLVED)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).derivedBuildingId(1L).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> service.cancel(1L, "motivo", AUXILIAR))
                .isInstanceOf(RoomRequestAlreadyNotifiedException.class);
        verify(accessControl).authorizeRead(item, AUXILIAR);
    }

    @Test
    @DisplayName("assign del dueño sobre un ítem NOTIFIED: sigue el 409 informativo de ya notificado")
    void assign_duenoSobreNotificadoSigueRecibiendo409() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NOTIFIED)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1).derivedBuildingId(1L).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> service.assign(1L, List.of(104L), null, AUXILIAR))
                .isInstanceOf(RoomRequestAlreadyNotifiedException.class);
        verify(accessControl).authorizeRead(item, AUXILIAR);
    }

    @Test
    @DisplayName("assign: 0 aulas se rechaza (eso es cancel, no assign)")
    void assign_ceroAulas() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(2).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> service.assign(1L, List.of(), null, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestException.class);
        verifyNoInteractions(allocationService, occurrenceResolver, composer);
    }

    @Test
    @DisplayName("assign: más aulas que classroomCount sin motivo pide motivo (400 Partial assignment reason required)")
    void assign_masAulasQueClassroomCountSinMotivo() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(104L, 105L)))
                .thenReturn(List.of(classroom(104L, 1L, "A"), classroom(105L, 1L, "A")));

        assertThatThrownBy(() -> service.assign(1L, List.of(104L, 105L), null, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(PartialAssignmentReasonRequiredException.class)
                .hasMessageContaining("2 aulas");
        verifyNoInteractions(allocationService, occurrenceResolver, composer);
    }

    @Test
    @DisplayName("assign: más aulas que classroomCount con motivo se acepta")
    void assign_masAulasQueClassroomCountConMotivo() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(104L, 105L)))
                .thenReturn(List.of(classroom(104L, 1L, "A"), classroom(105L, 1L, "A")));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 2, false))
                .thenReturn(List.of(List.of(9000L), List.of(9001L)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(104L, 105L), "No entran en una", "subsecretaria@frc.utn.edu.ar");

        assertThat(item.getAllocations()).hasSize(2);
        assertThat(item.getDecisionReason()).isEqualTo("No entran en una");
    }

    @Test
    @DisplayName("assign: pedido de 2 aulas con 1 sola sin motivo sigue pidiendo motivo")
    void assign_menosAulasSinMotivo() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(2).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(104L))).thenReturn(List.of(classroom(104L, 1L, "A")));

        assertThatThrownBy(() -> service.assign(1L, List.of(104L), null, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(PartialAssignmentReasonRequiredException.class);
    }

    @Test
    @DisplayName("assign: pedido sin computadoras derivado a un edificio rechaza aulas de otro")
    void assign_sinComputadorasFueraDelEdificioDerivado() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1).requiresComputers(false).build();
        item.deriveTo(1L, "sub@frc.utn.edu.ar", java.time.Instant.now());
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(301L))).thenReturn(List.of(classroom(301L, 3L, "C")));

        assertThatThrownBy(() -> service.assign(1L, List.of(301L), "motivo", "aux@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestException.class);
        verifyNoInteractions(allocationService, composer);
    }

    @Test
    @DisplayName("assign: ids repetidos se rechaza")
    void assign_idsRepetidos() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(2).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> service.assign(1L, List.of(104L, 104L), null, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestException.class);
        verifyNoInteractions(allocationService, occurrenceResolver, composer);
    }

    @Test
    @DisplayName("assign: menos aulas que classroomCount sin reason se rechaza")
    void assign_menosAulasSinReason() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(2).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> service.assign(1L, List.of(104L), null, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(PartialAssignmentReasonRequiredException.class);
        verifyNoInteractions(allocationService, occurrenceResolver, composer);
    }

    @Test
    @DisplayName("assign: menos aulas que classroomCount con reason se acepta y queda IN_EVALUATION")
    void assign_menosAulasConReason() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(2).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 1, false)).thenReturn(List.of(List.of(9000L)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(104L), "solo hay una disponible", "subsecretaria@frc.utn.edu.ar");

        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.IN_EVALUATION);
        assertThat(item.getDecisionReason()).isEqualTo("solo hay una disponible");
    }

    @Test
    @DisplayName("assign: conflicto de aula propaga la excepción sin dejar nada a medio escribir")
    void assign_conflicto() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 1, false)).thenReturn(List.of(List.of(500L)));
        when(allocationService.reallocate(any()))
                .thenThrow(new ar.edu.utn.frc.siga.allocation.exception.AllocationConflictException("ocupada"));

        assertThatThrownBy(() -> service.assign(1L, List.of(101L), null, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(ar.edu.utn.frc.siga.allocation.exception.AllocationConflictException.class);
        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.NEW);
        assertThat(item.getAllocations()).isEmpty();
        verifyNoInteractions(composer);
    }

    @Test
    @DisplayName("assign: reasignar con el mismo total de aulas que classroomCount no exige reason")
    void assign_reasignarSinReasonSiCompleto() {
        RoomRequestItemAllocation previous = RoomRequestItemAllocation.builder()
                .occurrenceId(500L).classroomId(101L).position(1).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1)
                .allocations(new java.util.ArrayList<>(List.of(previous))).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 1, true)).thenReturn(List.of(List.of(500L)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(102L), null, "subsecretaria@frc.utn.edu.ar");

        assertThat(item.getAllocations()).extracting(RoomRequestItemAllocation::getClassroomId).containsExactly(102L);
    }

    @Test
    @DisplayName("assign: reasignar llama a releaseOldMirrors antes de resolver las nuevas ocurrencias")
    void assign_reasignando_liberaMirrorsViejos() {
        RoomRequestItemAllocation previous = RoomRequestItemAllocation.builder()
                .occurrenceId(500L).classroomId(101L).position(1).build();
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.IN_EVALUATION)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1)
                .allocations(new java.util.ArrayList<>(List.of(previous))).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 1, true)).thenReturn(List.of(List.of(500L)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(200L), null, "subsecretaria@frc.utn.edu.ar");

        verify(occurrenceResolver).releaseOldMirrors(item);
    }

    @Test
    @DisplayName("assign: revierte solo las principales (no los espejos, que se crean nuevos) a NEEDS_ROOM antes de reallocate")
    void assign_reactivaOcurrenciasAntesDeReallocate() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(2).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 2, false))
                .thenReturn(List.of(List.of(9000L, 9001L), List.of(9100L, 9101L)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(104L, 105L), null, "subsecretaria@frc.utn.edu.ar");

        InOrder order = org.mockito.Mockito.inOrder(occurrenceService, allocationService);
        order.verify(occurrenceService).requestRoom(List.of(9000L, 9001L));
        order.verify(allocationService).reallocate(any());
        verify(occurrenceService, never()).requestRoom(List.of(9100L, 9101L));
    }

    @Test
    @DisplayName("assign: primera vez (NEW, sin allocations) no llama a releaseOldMirrors")
    void assign_primeraVez_noLiberaMirrors() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 1, false)).thenReturn(List.of(List.of(9000L)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(104L), null, "subsecretaria@frc.utn.edu.ar");

        verify(occurrenceResolver, never()).releaseOldMirrors(any());
    }

    @Test
    @DisplayName("assign: arma un AllocationItem por posición, usando las ocurrencias que devuelve el resolver")
    void assign_armaAllocationCommandPorPosicion() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(2).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 2, false))
                .thenReturn(List.of(List.of(9000L), List.of(9001L)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(104L, 105L), null, "subsecretaria@frc.utn.edu.ar");

        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.IN_EVALUATION);
        assertThat(item.getAllocations()).extracting(RoomRequestItemAllocation::getOccurrenceId)
                .containsExactlyInAnyOrder(9000L, 9001L);
        assertThat(item.getAllocations()).extracting(RoomRequestItemAllocation::getClassroomId)
                .containsExactlyInAnyOrder(104L, 105L);

        ArgumentCaptor<AllocationCommand> captor = ArgumentCaptor.forClass(AllocationCommand.class);
        verify(allocationService).reallocate(captor.capture());
        assertThat(captor.getValue().items()).hasSize(2);
    }

    @Test
    @DisplayName("assign: conflicto con varias aulas no deja nada a medio escribir")
    void assign_conflictoConVariasAulas_noAplicaNada() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(2).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 2, false))
                .thenReturn(List.of(List.of(9000L), List.of(9001L)));
        when(allocationService.reallocate(any()))
                .thenThrow(new ar.edu.utn.frc.siga.allocation.exception.AllocationConflictException("ocupada"));

        assertThatThrownBy(() -> service.assign(1L, List.of(104L, 105L), null, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(ar.edu.utn.frc.siga.allocation.exception.AllocationConflictException.class);

        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.NEW);
        assertThat(item.getAllocations()).isEmpty();
        verifyNoInteractions(composer);
    }

    @Test
    @DisplayName("assignAutomatic: reasigna con source AUTOMATIC y deja el pedido IN_EVALUATION")
    void assignAutomatic_usaOrigenAutomatico() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 1, false)).thenReturn(List.of(List.of(9000L)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assignAutomatic(1L, List.of(104L), "solo hay un aula libre", "subsecretaria@frc.utn.edu.ar");

        ArgumentCaptor<AllocationCommand> captor = ArgumentCaptor.forClass(AllocationCommand.class);
        verify(allocationService).reallocate(captor.capture());
        assertThat(captor.getValue().source()).isEqualTo(AllocationSource.AUTOMATIC);
        assertThat(captor.getValue().observation()).isEqualTo("solo hay un aula libre");
        assertThat(captor.getValue().items()).hasSize(1);
        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.IN_EVALUATION);
        assertThat(item.getAllocations()).extracting(RoomRequestItemAllocation::getClassroomId).containsExactly(104L);
    }

    @Test
    @DisplayName("assignAutomatic: mantiene las validaciones de assign (menos aulas sin motivo se rechaza)")
    void assignAutomatic_menosAulasSinReason() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(2).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> service.assignAutomatic(1L, List.of(104L), null, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(PartialAssignmentReasonRequiredException.class);
        verifyNoInteractions(allocationService);
    }

    @Test
    @DisplayName("assign: sigue reasignando con source MANUAL y el motivo como observación")
    void assign_usaOrigenManual() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(2).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 1, false)).thenReturn(List.of(List.of(9000L)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(104L), "solo hay una disponible", "subsecretaria@frc.utn.edu.ar");

        ArgumentCaptor<AllocationCommand> captor = ArgumentCaptor.forClass(AllocationCommand.class);
        verify(allocationService).reallocate(captor.capture());
        assertThat(captor.getValue().source()).isEqualTo(AllocationSource.MANUAL);
        assertThat(captor.getValue().observation()).isEqualTo("solo hay una disponible");
    }

    @Test
    @DisplayName("assign: el comando que llega a reallocate marca el alcance sobre las aulas actuales como ya autorizado")
    void assign_marcaAlcanceActualAutorizado() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 1, false)).thenReturn(List.of(List.of(9000L)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(104L), null, "subsecretaria@frc.utn.edu.ar");

        ArgumentCaptor<AllocationCommand> captor = ArgumentCaptor.forClass(AllocationCommand.class);
        verify(allocationService).reallocate(captor.capture());
        assertThat(captor.getValue().currentScopeAuthorized()).isTrue();
        assertThat(captor.getValue().source()).isEqualTo(AllocationSource.MANUAL);
    }

    @Test
    @DisplayName("assignAutomatic: el comando que llega a reallocate marca el alcance sobre las aulas actuales como ya autorizado")
    void assignAutomatic_marcaAlcanceActualAutorizado() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 1, false)).thenReturn(List.of(List.of(9000L)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assignAutomatic(1L, List.of(104L), "solo hay un aula libre", "subsecretaria@frc.utn.edu.ar");

        ArgumentCaptor<AllocationCommand> captor = ArgumentCaptor.forClass(AllocationCommand.class);
        verify(allocationService).reallocate(captor.capture());
        assertThat(captor.getValue().currentScopeAuthorized()).isTrue();
        assertThat(captor.getValue().source()).isEqualTo(AllocationSource.AUTOMATIC);
    }

    @Test
    @DisplayName("assign: un auxiliar sin permiso sobre el pedido es rechazado antes de reallocate")
    void assign_auxiliarAjenoNoLlegaAReallocate() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        doThrow(new RoomRequestForbiddenException("ASSIGN", "asignar"))
                .when(accessControl).authorize(item, "auxiliar@frc.utn.edu.ar", RoomRequestAccessControl.Action.ASSIGN);

        assertThatThrownBy(() -> service.assign(1L, List.of(104L), null, "auxiliar@frc.utn.edu.ar"))
                .isInstanceOf(RoomRequestForbiddenException.class);

        verifyNoInteractions(allocationService);
        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.NEW);
    }

    @Test
    @DisplayName("assignAutomatic: un auxiliar sin permiso sobre el pedido es rechazado antes de reallocate")
    void assignAutomatic_auxiliarAjenoNoLlegaAReallocate() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        doThrow(new RoomRequestForbiddenException("ASSIGN", "asignar"))
                .when(accessControl).authorize(item, "auxiliar@frc.utn.edu.ar", RoomRequestAccessControl.Action.ASSIGN);

        assertThatThrownBy(() -> service.assignAutomatic(1L, List.of(104L), "motivo", "auxiliar@frc.utn.edu.ar"))
                .isInstanceOf(RoomRequestForbiddenException.class);

        verifyNoInteractions(allocationService);
    }

    private static RoomRequestItem labItem(int classroomCount, int computerCount) {
        return RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(classroomCount)
                .requiresComputers(true).computerCount(computerCount).build();
    }

    @Test
    @DisplayName("assign: laboratorio acepta más aulas que classroomCount si suman las PCs, sin motivo")
    void assign_laboratorioVariasAulasSumanPcs() {
        RoomRequestItem item = labItem(1, 67);
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(101L, 102L)))
                .thenReturn(List.of(classroom(101L, 1L, "A"), classroom(102L, 1L, "A")));
        when(candidateResolver.computersByClassroom(List.of(101L, 102L))).thenReturn(Map.of(101L, 35, 102L, 35));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 2, false))
                .thenReturn(List.of(List.of(9000L), List.of(9001L)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(101L, 102L), null, "aux@frc.utn.edu.ar");

        assertThat(item.getAllocations()).hasSize(2);
    }

    @Test
    @DisplayName("assign: laboratorio cuyas PCs no alcanzan exige motivo")
    void assign_laboratorioPcsInsuficientesSinMotivo() {
        RoomRequestItem item = labItem(1, 67);
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(101L))).thenReturn(List.of(classroom(101L, 1L, "A")));
        when(candidateResolver.computersByClassroom(List.of(101L))).thenReturn(Map.of(101L, 35));

        assertThatThrownBy(() -> service.assign(1L, List.of(101L), null, "aux@frc.utn.edu.ar"))
                .isInstanceOf(PartialAssignmentReasonRequiredException.class);
        verifyNoInteractions(allocationService, composer);
    }

    @Test
    @DisplayName("assign: laboratorio con aulas de edificios distintos se acepta (subsecretaría reparte entre edificios)")
    void assign_laboratorioEdificiosDistintos() {
        RoomRequestItem item = labItem(2, 40);
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(101L, 301L)))
                .thenReturn(List.of(classroom(101L, 1L, "A"), classroom(301L, 3L, "C")));
        when(candidateResolver.computersByClassroom(List.of(101L, 301L))).thenReturn(Map.of(101L, 20, 301L, 20));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 2, false))
                .thenReturn(List.of(List.of(9000L), List.of(9001L)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(101L, 301L), null, "sub@frc.utn.edu.ar");

        assertThat(item.getAllocations()).hasSize(2);
    }

    @Test
    @DisplayName("assign: laboratorio derivado con un aula de otro edificio se rechaza")
    void assign_laboratorioFueraDelEdificioDerivado() {
        RoomRequestItem item = labItem(1, 20);
        item.deriveTo(1L, "sub@frc.utn.edu.ar", java.time.Instant.now());
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(301L))).thenReturn(List.of(classroom(301L, 3L, "C")));

        assertThatThrownBy(() -> service.assign(1L, List.of(301L), "motivo", "aux@frc.utn.edu.ar"))
                .isInstanceOf(InvalidRoomRequestException.class);
        verifyNoInteractions(allocationService, composer);
    }

    @Test
    @DisplayName("assign: capacidad menor a los asistentes sin motivo se rechaza; con motivo se acepta")
    void assign_capacidadInsuficienteExigeMotivo() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(104L))).thenReturn(List.of(classroom(104L, 1L, "A")));
        when(attendees.of(item)).thenReturn(Optional.of(80));

        assertThatThrownBy(() -> service.assign(1L, List.of(104L), null, "sub@frc.utn.edu.ar"))
                .isInstanceOf(PartialAssignmentReasonRequiredException.class);
        verifyNoInteractions(allocationService, composer);
    }

    @Test
    @DisplayName("assign: laboratorio cuyas PCs no alcanzan se acepta con motivo")
    void assign_laboratorioPcsInsuficientesConMotivo() {
        RoomRequestItem item = labItem(1, 67);
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(101L))).thenReturn(List.of(classroom(101L, 1L, "A")));
        when(candidateResolver.computersByClassroom(List.of(101L))).thenReturn(Map.of(101L, 35));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 1, false)).thenReturn(List.of(List.of(9000L)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(101L), "turnos", "aux@frc.utn.edu.ar");

        assertThat(item.getDecisionReason()).isEqualTo("turnos");
    }

    @Test
    @DisplayName("assign: capacidad menor a los asistentes con motivo se acepta")
    void assign_capacidadInsuficienteConMotivo() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(104L))).thenReturn(List.of(classroom(104L, 1L, "A")));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 1, false)).thenReturn(List.of(List.of(9000L)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(104L), "dos turnos", "sub@frc.utn.edu.ar");

        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.IN_EVALUATION);
    }

    @Test
    @DisplayName("assign: capacidad suficiente o sin asistentes conocidos no exige motivo")
    void assign_capacidadSuficienteNoExigeMotivo() {
        RoomRequestItem item = RoomRequestItem.builder().id(1L).status(RoomRequestStatus.NEW)
                .request(requestOfType(RoomRequestType.FINAL_EXAM)).classroomCount(1).build();
        when(itemRepository.findWithRequestById(1L)).thenReturn(Optional.of(item));
        when(classroomService.findByIds(List.of(104L))).thenReturn(List.of(classroom(104L, 1L, "A")));
        when(attendees.of(item)).thenReturn(Optional.of(40));
        when(occurrenceResolver.resolveOccurrencesBySlot(item, 1, false)).thenReturn(List.of(List.of(9000L)));
        when(composer.composeItem(item)).thenReturn(mockResponse());

        service.assign(1L, List.of(104L), null, "sub@frc.utn.edu.ar");

        assertThat(item.getStatus()).isEqualTo(RoomRequestStatus.IN_EVALUATION);
    }

    private static RoomRequest requestOfType(RoomRequestType type) {
        return RoomRequest.builder()
                .type(type)
                .scope(ar.edu.utn.frc.siga.roomrequest.model.AcademicScope.GRADO)
                .teacherName("Ada Lovelace")
                .teacherEmail("ada@frc.utn.edu.ar")
                .teacherPhone("351-1234567")
                .subjectId(1L)
                .build();
    }

    private static ClassroomResponseDto classroom(Long id, Long buildingId, String buildingName) {
        return new ClassroomResponseDto(id, id.intValue(), 40, buildingId, buildingName, 1L, "Aula común", null, true);
    }

    private static UserResponseDto auxiliar() {
        return new UserResponseDto(1L, "auxiliar@frc.utn.edu.ar", "Auxiliar", "Aulico", List.of(), null, null, null);
    }

    private void doThrowOnTransitionTo(RoomRequestStatus current, RoomRequestStatus target) {
        org.mockito.Mockito.doThrow(new InvalidRoomRequestTransitionException(current, target))
                .when(transitionValidator).validateTransition(current, target);
    }

    private static RoomRequestItemResponseDto mockResponse() {
        return new RoomRequestItemResponseDto(1L, 1, RoomRequestStatus.CANCELLED, "subsecretaria@frc.utn.edu.ar",
                null, "motivo", null, List.of(), null, null, null, null, null, null, null, 1, false, false, null,
                false, null, null, List.of(), null, List.of(), null, null, null, null, null, null, null, null, null, List.of(), null);
    }

    private static ar.edu.utn.frc.siga.events.dto.response.OccurrenceSlotDto slotOfEvent(Long occurrenceId, Long eventId) {
        return new ar.edu.utn.frc.siga.events.dto.response.OccurrenceSlotDto(occurrenceId, eventId,
                LocalDate.of(2027, 3, 10), java.time.LocalTime.of(9, 0), java.time.LocalTime.of(10, 30),
                ar.edu.utn.frc.siga.events.model.OccurrenceStatus.NEEDS_ROOM, 30);
    }

    private List<RoomRequestItemNotified> publishedNotified() {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher, org.mockito.Mockito.atLeast(0)).publishEvent(captor.capture());
        return captor.getAllValues().stream()
                .filter(RoomRequestItemNotified.class::isInstance)
                .map(RoomRequestItemNotified.class::cast)
                .toList();
    }

    private static RoomRequestItemDetailDto mockDetail() {
        RoomRequestItemDetailHeaderDto header = new RoomRequestItemDetailHeaderDto(1L, RoomRequestType.FINAL_EXAM,
                ar.edu.utn.frc.siga.roomrequest.model.AcademicScope.GRADO, "Ada Lovelace", "ada@frc.utn.edu.ar",
                "351-1234567", null, null, 1);
        return new RoomRequestItemDetailDto(header, mockResponse(), List.of(), List.of());
    }
}
