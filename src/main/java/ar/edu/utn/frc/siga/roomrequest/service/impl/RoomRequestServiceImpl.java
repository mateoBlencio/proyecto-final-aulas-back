package ar.edu.utn.frc.siga.roomrequest.service.impl;

import ar.edu.utn.frc.siga.common.util.Maps;
import ar.edu.utn.frc.siga.roomrequest.dto.RoomRequestTrayCriteria;
import ar.edu.utn.frc.siga.roomrequest.dto.request.MarkItemsSeenRequestDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestTraySummaryDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestTraySummaryDto.Group;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestTraySummaryDto.TabCount;
import ar.edu.utn.frc.siga.roomrequest.exception.InvalidRoomRequestException;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestTab;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestTrayRepository;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestTrayRepository.ItemState;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestTrayRepository.Viewer;
import ar.edu.utn.frc.siga.settings.api.SettingsReader;
import ar.edu.utn.frc.siga.settings.model.SettingKey;
import ar.edu.utn.frc.siga.audit.AuditUser;
import ar.edu.utn.frc.siga.audit.AuditUserNames;
import ar.edu.utn.frc.siga.audit.AuditOperation;
import ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException;
import ar.edu.utn.frc.siga.roomrequest.dto.RoomRequestItemFilter;
import ar.edu.utn.frc.siga.roomrequest.dto.request.CreateRoomRequestDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestDecisionDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemDetailDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemRowDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemStatusCountDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestResponseDto;
import ar.edu.utn.frc.siga.roomrequest.handler.RoomRequestHandlers;
import ar.edu.utn.frc.siga.roomrequest.handler.RoomRequestTypeHandler;
import ar.edu.utn.frc.siga.roomrequest.mapper.RoomRequestComposer;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequest;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestItem;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestStatus;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestDecisionRepository;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestDecisionRepository.Decision;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestItemRepository;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestRepository;
import ar.edu.utn.frc.siga.roomrequest.service.RoomRequestService;
import ar.edu.utn.frc.siga.roomrequest.validator.RoomRequestAccessControl;
import ar.edu.utn.frc.siga.roomrequest.validator.RoomRequestLimitsValidator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.Comparator;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class RoomRequestServiceImpl implements RoomRequestService {

    private final RoomRequestRepository repository;
    private final RoomRequestItemRepository itemRepository;
    private final RoomRequestTrayRepository trayRepository;
    private final SettingsReader settingsReader;
    private final RoomRequestComposer composer;
    private final RoomRequestHandlers handlers;
    private final RoomRequestAccessControl accessControl;
    private final RoomRequestLimitsValidator limitsValidator;
    private final RoomRequestDecisionRepository decisionRepository;
    private final AuditUserNames userNames;
    private final AcceptanceDeadlineCalculator deadlineCalculator;
    private final RoomRequestOccurrenceResolver occurrenceResolver;

    @Override
    @Transactional
    @AuditOperation(value = "Alta de solicitud de aula", subject = "RoomRequest")
    public RoomRequestResponseDto create(CreateRoomRequestDto dto) {
        log.debug("Creando solicitud de aula: teacherName={}, type={}, scope={}, subjectId={}, items={}",
                dto.requester().teacherName(), dto.type(), dto.requester().scope(),
                dto.subjectId(), dto.items().size());

        RoomRequestTypeHandler handler = handlers.forType(dto.type());
        limitsValidator.validate(dto);
        handler.validate(dto);
        RoomRequest saved = repository.save(handler.assemble(dto));

        log.info("Solicitud de aula creada: id={}, type={}, items={}",
                saved.getId(), saved.getType(), saved.getItems().size());
        return composer.compose(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<RoomRequestItemRowDto> findItems(RoomRequestItemFilter filter, Pageable pageable,
            String actorEmail) {
        requireNoStatusesWithTab(filter);
        log.debug("Listando pedidos de aula: types={}, statuses={}, scope={}, subjectId={}, "
                        + "dateFrom={}, dateTo={}, includePast={}",
                filter.types(), filter.statuses(), filter.scope(), filter.subjectId(),
                filter.dateFrom(), filter.dateTo(), filter.includePast());

        Page<ItemState> states = trayRepository.find(scoped(filter, actorEmail), viewer(actorEmail), pageable);
        Map<Long, RoomRequestItem> itemById = Maps.byId(
                itemRepository.findByIdIn(states.map(ItemState::itemId).toList()), RoomRequestItem::getId);
        List<RoomRequestItem> items = states.stream().map(state -> itemById.get(state.itemId())).toList();
        RoomRequestAccessControl.Actor actor = accessControl.resolveActor(actorEmail);
        Map<Long, List<RoomRequestAccessControl.Action>> allowedActionsByItemId = new HashMap<>();
        items.forEach(item ->
                allowedActionsByItemId.put(item.getId(), accessControl.allowedActions(item, actor)));
        Page<RoomRequestItemRowDto> result =
                new PageImpl<>(composer.composeRows(items, allowedActionsByItemId,
                        Maps.byId(states.getContent(), ItemState::itemId)), pageable, states.getTotalElements());
        log.info("Pedidos de aula listados: total={}", result.getTotalElements());
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public List<RoomRequestItemStatusCountDto> countItemsByStatus(boolean includePast,
            Boolean requiresSpecialAssignment, Boolean partiallyResolved, String actorEmail) {
        log.debug("Contando pedidos de aula por estado: includePast={}, requiresSpecialAssignment={}, "
                        + "partiallyResolved={}", includePast, requiresSpecialAssignment, partiallyResolved);

        RoomRequestItemFilter base = scoped(RoomRequestItemFilter.of(null, null, null, null, null, null, includePast,
                requiresSpecialAssignment, null, partiallyResolved, null), actorEmail);
        Map<RoomRequestStatus, Long> byStatus = trayRepository.countByStatus(base, viewer(actorEmail));
        List<RoomRequestItemStatusCountDto> counts = Arrays.stream(RoomRequestStatus.values())
                .map(status -> new RoomRequestItemStatusCountDto(status, byStatus.getOrDefault(status, 0L)))
                .toList();
        log.info("Pedidos de aula contados por estado: {}", counts);
        return counts;
    }

    @Override
    @Transactional(readOnly = true)
    public RoomRequestTraySummaryDto summarize(RoomRequestItemFilter filter, String actorEmail) {
        requireNoStatusesWithTab(filter);
        RoomRequestTab tab = filter.tray().tab();
        RoomRequestItemFilter scoped = scoped(filter, actorEmail);
        Viewer viewer = viewer(actorEmail);
        Map<RoomRequestTab, TabCount> counts = trayRepository.countByTab(
                scoped.with(scoped.tray().withTab(null)), viewer);
        List<TabCount> tabs = Arrays.stream(RoomRequestTab.values())
                .filter(value -> value != RoomRequestTab.DERIVED || !viewer.auxiliary())
                .map(value -> counts.getOrDefault(value, new TabCount(value, 0, 0)))
                .toList();
        Map<LocalDate, Long> byDate = trayRepository.countByDate(scoped, viewer);
        List<Group> groups = tab == RoomRequestTab.CLOSED ? groupsByMonth(byDate) : groupsByDueDate(byDate);
        log.info("Bandeja de pedidos resumida: tab={}, grupos={}", tab, groups.size());
        return new RoomRequestTraySummaryDto(tabs, groups);
    }

    private static List<Group> groupsByMonth(Map<LocalDate, Long> byDate) {
        Map<YearMonth, Long> byMonth = new TreeMap<>(Comparator.reverseOrder());
        byDate.forEach((date, count) -> byMonth.merge(YearMonth.from(date), count, Long::sum));
        return byMonth.entrySet().stream()
                .map(entry -> new Group(entry.getKey().toString(), entry.getKey().atDay(1),
                        entry.getKey().atEndOfMonth(), entry.getValue()))
                .toList();
    }

    private List<Group> groupsByDueDate(Map<LocalDate, Long> byDate) {
        LocalDate today = LocalDate.now();
        LocalDate alertEnd = today.plusDays(settingsReader.getInt(SettingKey.ROOM_REQUESTS_ALERT_DAYS_BEFORE_DATE));
        LocalDate soonEnd = Stream.of(today.plusWeeks(2), alertEnd.plusDays(1)).max(Comparator.naturalOrder()).get();
        long withinAlert = 0;
        long soon = 0;
        long later = 0;
        for (Map.Entry<LocalDate, Long> entry : byDate.entrySet()) {
            LocalDate date = entry.getKey();
            if (date == null || date.isAfter(soonEnd)) {
                later += entry.getValue();
            } else if (date.isAfter(alertEnd)) {
                soon += entry.getValue();
            } else {
                withinAlert += entry.getValue();
            }
        }
        return List.of(new Group("WITHIN_ALERT_DAYS", null, alertEnd, withinAlert),
                new Group("NEXT_TWO_WEEKS", alertEnd.plusDays(1), soonEnd, soon),
                new Group("LATER", soonEnd.plusDays(1), null, later));
    }

    @Override
    @Transactional
    public void markSeen(MarkItemsSeenRequestDto dto, String actorEmail) {
        RoomRequestItemFilter all = RoomRequestItemFilter.of(null, null, null, null, null, null, true, null, null, null, null);
        int marked = trayRepository.markSeen(
                scoped(all.with(RoomRequestTrayCriteria.NONE.withTab(dto.tab())), actorEmail), dto.ids(), viewer(actorEmail));
        log.info("Pedidos marcados como vistos: tab={}, marcados={}", dto.tab(), marked);
    }

    private static void requireNoStatusesWithTab(RoomRequestItemFilter filter) {
        if (filter.tray().tab() != null && filter.statuses() != null && !filter.statuses().isEmpty()) {
            throw new InvalidRoomRequestException("'tab' y 'statuses' no se combinan: la pestaña ya define los estados.");
        }
    }

    private Viewer viewer(String actorEmail) {
        return new Viewer(actorEmail, accessControl.readScope(actorEmail).isPresent(), Instant.now());
    }

    private RoomRequestItemFilter scoped(RoomRequestItemFilter filter, String actorEmail) {
        return accessControl.readScope(actorEmail).map(filter::restrictedToBuildings).orElse(filter);
    }

    @Override
    @Transactional(readOnly = true)
    public RoomRequestItemDetailDto findItemById(Long itemId, String actorEmail) {
        log.debug("Buscando pedido de aula por id={}", itemId);
        RoomRequestItem item = itemRepository.findWithRequestById(itemId)
                .orElseThrow(() -> ResourceNotFoundException.of("RoomRequestItem", itemId));
        accessControl.authorizeRead(item, actorEmail);
        ItemState state = trayRepository.findState(itemId, viewer(actorEmail));
        return composer.composeDetail(item,
                        accessControl.allowedActions(item, accessControl.resolveActor(actorEmail)), state)
                .with(estimateAcceptanceDeadline(item, state), decisionsOf(itemId));
    }

    private Instant estimateAcceptanceDeadline(RoomRequestItem item, ItemState state) {
        boolean notNotified = item.getStatus() == RoomRequestStatus.NEW
                || item.getStatus() == RoomRequestStatus.DERIVED_TO_BUILDING
                || item.getStatus() == RoomRequestStatus.IN_EVALUATION;
        return !notNotified || state.occurred() ? null : deadlineCalculator.calculate(Instant.now(),
                AcceptanceDeadlineCalculator.eventStart(item, occurrenceResolver));
    }

    private List<RoomRequestDecisionDto> decisionsOf(Long itemId) {
        List<Decision> decisions = decisionRepository.findByItemId(itemId);
        Set<String> emails = decisions.stream().map(Decision::email).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<String, AuditUser> authors = emails.isEmpty() ? Map.of() : userNames.users(emails);
        return decisions.stream()
                .map(d -> new RoomRequestDecisionDto(d.kind(), d.date(),
                        d.email() == null ? null : authors.get(d.email()), d.automatic(), d.reason()))
                .toList();
    }
}
