package ar.edu.utn.frc.siga.roomrequest.service.impl;

import ar.edu.utn.frc.siga.audit.AuditUserNames;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestTrayRepository;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestTrayRepository.ItemState;
import ar.edu.utn.frc.siga.settings.api.SettingsReader;
import ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException;
import ar.edu.utn.frc.siga.roomrequest.dto.RoomRequestItemFilter;
import ar.edu.utn.frc.siga.roomrequest.dto.request.CreateFinalExamDto;
import ar.edu.utn.frc.siga.roomrequest.dto.request.CreateOtherDto;
import ar.edu.utn.frc.siga.roomrequest.dto.request.CreateRoomRequestDto;
import ar.edu.utn.frc.siga.roomrequest.dto.request.FreeFormItemDto;
import ar.edu.utn.frc.siga.roomrequest.dto.request.RequesterInfo;
import ar.edu.utn.frc.siga.roomrequest.model.AcademicScope;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemDetailDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemRowDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemStatusCountDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestResponseDto;
import ar.edu.utn.frc.siga.roomrequest.exception.InvalidRoomRequestException;
import ar.edu.utn.frc.siga.roomrequest.handler.RoomRequestHandlers;
import ar.edu.utn.frc.siga.roomrequest.handler.RoomRequestTypeHandler;
import ar.edu.utn.frc.siga.roomrequest.mapper.RoomRequestComposer;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequest;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestItem;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestStatus;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestType;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestDecisionRepository;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestItemRepository;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestRepository;
import ar.edu.utn.frc.siga.roomrequest.validator.RoomRequestAccessControl;
import ar.edu.utn.frc.siga.roomrequest.validator.RoomRequestAccessControl.Action;
import ar.edu.utn.frc.siga.roomrequest.validator.RoomRequestLimitsValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("RoomRequestServiceImpl")
class RoomRequestServiceImplTest {

    @Mock
    private RoomRequestRepository repository;
    @Mock
    private RoomRequestItemRepository itemRepository;
    @Mock
    private RoomRequestTrayRepository trayRepository;
    @Mock
    private SettingsReader settingsReader;
    @Mock
    private RoomRequestComposer composer;
    @Mock
    private RoomRequestHandlers handlers;
    @Mock
    private RoomRequestDecisionRepository decisionRepository;
    @Mock
    private AuditUserNames userNames;
    @Mock
    private AcceptanceDeadlineCalculator deadlineCalculator;
    @Mock
    private RoomRequestOccurrenceResolver occurrenceResolver;
    @Mock
    private RoomRequestAccessControl accessControl;
    @Mock
    private RoomRequestLimitsValidator limitsValidator;

    private RoomRequestServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new RoomRequestServiceImpl(repository, itemRepository, trayRepository, settingsReader, composer, handlers, accessControl, limitsValidator,
                decisionRepository, userNames, deadlineCalculator, occurrenceResolver);
    }

    @Test
    @DisplayName("create: resuelve el handler del tipo, valida, arma, persiste y compone — en ese orden")
    void createDelegatesToHandler() {
        CreateRoomRequestDto dto = finalExamDto();
        RoomRequestTypeHandler handler = org.mockito.Mockito.mock(RoomRequestTypeHandler.class);
        RoomRequest assembled = RoomRequest.builder().type(RoomRequestType.FINAL_EXAM).build();
        RoomRequest saved = RoomRequest.builder().id(9L).type(RoomRequestType.FINAL_EXAM).build();
        RoomRequestResponseDto response = new RoomRequestResponseDto(
                9L, RoomRequestType.FINAL_EXAM, null, null, null, null, null, null, List.of());

        when(handlers.forType(RoomRequestType.FINAL_EXAM)).thenReturn(handler);
        when(handler.assemble(dto)).thenReturn(assembled);
        when(repository.save(assembled)).thenReturn(saved);
        when(composer.compose(saved)).thenReturn(response);

        RoomRequestResponseDto result = service.create(dto);

        assertThat(result).isSameAs(response);
        var order = inOrder(limitsValidator, handler, repository, composer);
        order.verify(limitsValidator).validate(dto);
        order.verify(handler).validate(dto);
        order.verify(handler).assemble(dto);
        order.verify(repository).save(assembled);
        order.verify(composer).compose(saved);
    }

    @Test
    @DisplayName("create: si el handler rechaza la validación, no persiste ni compone")
    void createRejectedByHandlerDoesNotPersist() {
        CreateRoomRequestDto dto = otherDto();
        RoomRequestTypeHandler handler = org.mockito.Mockito.mock(RoomRequestTypeHandler.class);
        when(handlers.forType(RoomRequestType.OTHER)).thenReturn(handler);
        org.mockito.Mockito.doThrow(new InvalidRoomRequestException("mal armado")).when(handler).validate(dto);

        assertThatThrownBy(() -> service.create(dto)).isInstanceOf(InvalidRoomRequestException.class);

        verifyNoInteractions(repository, composer);
    }

    @Test
    @DisplayName("la página sale en el orden de la bandeja, con las acciones y el estado de cada pedido")
    void composesPageInTrayOrder() {
        RoomRequestItemFilter filter =
                RoomRequestItemFilter.of(null, null, null, null, null, null, true, null, null, null, null);
        Pageable requested = PageRequest.of(0, 20);
        RoomRequestItem first = RoomRequestItem.builder().id(7L).build();
        RoomRequestItem second = RoomRequestItem.builder().id(5L).build();
        ItemState firstState = new ItemState(7L, null, false, null, null, false);
        ItemState secondState = new ItemState(5L, null, true, null, null, true);
        when(trayRepository.find(eq(filter), any(), eq(requested)))
                .thenReturn(new PageImpl<>(List.of(firstState, secondState), requested, 2));
        when(itemRepository.findByIdIn(List.of(7L, 5L))).thenReturn(List.of(second, first));
        RoomRequestAccessControl.Actor actor = new RoomRequestAccessControl.Actor(true, Set.of());
        when(accessControl.resolveActor("subsecretaria@frc.utn.edu.ar")).thenReturn(actor);
        when(accessControl.allowedActions(any(), eq(actor))).thenReturn(List.of(Action.ASSIGN));
        when(composer.composeRows(any(), any(), any())).thenReturn(List.of());

        Page<RoomRequestItemRowDto> result = service.findItems(filter, requested, "subsecretaria@frc.utn.edu.ar");

        assertThat(result.getTotalElements()).isEqualTo(2);
        verify(composer).composeRows(List.of(first, second),
                Map.of(7L, List.of(Action.ASSIGN), 5L, List.of(Action.ASSIGN)), Map.of(7L, firstState, 5L, secondState));
        verify(accessControl, times(1)).resolveActor("subsecretaria@frc.utn.edu.ar");
    }

    @Test
    @DisplayName("countItemsByStatus: una sola consulta agrupada; los estados sin filas salen en 0, en orden del enum")
    void countItemsByStatusReturnsOneEntryPerStatus() {
        when(trayRepository.countByStatus(any(), any()))
                .thenReturn(Map.of(RoomRequestStatus.NEW, 30L, RoomRequestStatus.RESOLVED, 2L));

        List<RoomRequestItemStatusCountDto> result =
                service.countItemsByStatus(true, null, null, "subsecretaria@frc.utn.edu.ar");

        assertThat(result).containsExactly(
                new RoomRequestItemStatusCountDto(RoomRequestStatus.NEW, 30L),
                new RoomRequestItemStatusCountDto(RoomRequestStatus.DERIVED_TO_BUILDING, 0L),
                new RoomRequestItemStatusCountDto(RoomRequestStatus.IN_EVALUATION, 0L),
                new RoomRequestItemStatusCountDto(RoomRequestStatus.NOTIFIED, 0L),
                new RoomRequestItemStatusCountDto(RoomRequestStatus.RESOLVED, 2L),
                new RoomRequestItemStatusCountDto(RoomRequestStatus.CANCELLED, 0L));
        verify(trayRepository, times(1)).countByStatus(any(), any());
        verifyNoInteractions(composer);
    }

    @Test
    @DisplayName("findItemById: delega en el repositorio y compone el detalle con las acciones permitidas")
    void findItemByIdDelegatesToRepositoryAndComposer() {
        RoomRequestItem item = RoomRequestItem.builder().id(5L).build();
        RoomRequestItemDetailDto detail = new RoomRequestItemDetailDto(null, null, List.of(Action.CANCEL), List.of());
        RoomRequestAccessControl.Actor actor = new RoomRequestAccessControl.Actor(true, Set.of());
        when(itemRepository.findWithRequestById(5L)).thenReturn(Optional.of(item));
        when(accessControl.resolveActor("subsecretaria@frc.utn.edu.ar")).thenReturn(actor);
        when(accessControl.allowedActions(item, actor)).thenReturn(List.of(Action.CANCEL));
        ItemState state = new ItemState(5L, null, false, null, null, true);
        when(trayRepository.findState(eq(5L), any())).thenReturn(state);
        when(composer.composeDetail(item, List.of(Action.CANCEL), state)).thenReturn(detail);

        RoomRequestItemDetailDto result = service.findItemById(5L, "subsecretaria@frc.utn.edu.ar");

        assertThat(result).isEqualTo(detail);
    }

    @Test
    @DisplayName("findItemById: id inexistente lanza ResourceNotFoundException sin llamar al composer")
    void findItemByIdNotFoundThrows() {
        when(itemRepository.findWithRequestById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findItemById(999L, "subsecretaria@frc.utn.edu.ar"))
                .isInstanceOf(ResourceNotFoundException.class);

        verifyNoInteractions(composer);
    }

    private static RequesterInfo requester() {
        return new RequesterInfo(AcademicScope.GRADO, "Ada Lovelace", "ada@frc.utn.edu.ar", "351-1234567");
    }

    private static FreeFormItemDto freeFormItem() {
        return new FreeFormItemDto(null, java.time.LocalDate.now().plusDays(7),
                java.time.LocalTime.of(10, 0), java.time.LocalTime.of(12, 0), 30, 1,
                false, false, null, null, null, null, List.of());
    }

    private static CreateFinalExamDto finalExamDto() {
        return new CreateFinalExamDto(RoomRequestType.FINAL_EXAM, requester(), 1L, List.of(freeFormItem()));
    }

    private static CreateOtherDto otherDto() {
        return new CreateOtherDto(RoomRequestType.OTHER, requester(), null, List.of(freeFormItem()));
    }
}
