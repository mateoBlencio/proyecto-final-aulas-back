package ar.edu.utn.frc.siga.roomrequest.service.impl;

import ar.edu.utn.frc.siga.audit.AuditOperation;
import ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException;
import ar.edu.utn.frc.siga.optimizer.model.OptimizerEvent;
import ar.edu.utn.frc.siga.optimizer.service.OptimizerService;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemResponseDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestSuggestionResponseDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestSuggestionResponseDto.Option;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestSuggestionResponseDto.SuggestionStatus;
import ar.edu.utn.frc.siga.roomrequest.exception.ExpiredSuggestionException;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestItemRepository;
import ar.edu.utn.frc.siga.roomrequest.service.RoomRequestResolutionService;
import ar.edu.utn.frc.siga.roomrequest.service.RoomRequestSuggestionService;
import ar.edu.utn.frc.siga.settings.api.SettingsReader;
import ar.edu.utn.frc.siga.settings.model.SettingKey;
import ar.edu.utn.frc.siga.space.dto.response.ClassroomResponseDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Slf4j
@Service
@RequiredArgsConstructor
public class RoomRequestSuggestionServiceImpl implements RoomRequestSuggestionService {

    private final RoomRequestSuggestionInputLoader inputLoader;
    private final RoomRequestSuggestionStore store;
    private final OptimizerService optimizerService;
    private final SettingsReader settingsReader;
    private final RoomRequestItemRepository itemRepository;
    private final RoomRequestResolutionService resolutionService;

    // Sin @Transactional: el solver no debe correr con una conexión tomada.
    @Override
    public RoomRequestSuggestionResponseDto suggest(Long itemId, Collection<Long> excludedClassroomIds, int limit,
                                                    String actor) {
        Set<Long> excluded = excludedClassroomIds == null ? Set.of() : Set.copyOf(excludedClassroomIds);
        RoomRequestSuggestionInputLoader.Inputs inputs = inputLoader.load(itemId, excluded, actor);
        List<Option> options = inputs.requiredComputers() == null
                ? optionsOf(inputs, limit)
                : labOptions(inputs, excluded, limit, actor);
        log.info("Sugerencias generadas: itemId={}, cantidad={}", itemId, options.size());
        return RoomRequestSuggestionResponseDto.of(itemId, options);
    }

    /** Each option needs its own input: the building and the number of labs depend on which labs are left. */
    private List<Option> labOptions(RoomRequestSuggestionInputLoader.Inputs first, Set<Long> excluded, int limit,
                                    String actor) {
        List<Option> options = new ArrayList<>();
        Set<Long> used = new HashSet<>(excluded);
        RoomRequestSuggestionInputLoader.Inputs inputs = first;
        while (true) {
            List<Option> found = optionsOf(inputs, 1);
            options.addAll(found);
            if (found.isEmpty() || options.size() == limit) {
                return options;
            }
            found.getFirst().classrooms().forEach(classroom -> used.add(classroom.id()));
            inputs = inputLoader.load(first.itemId(), Set.copyOf(used), actor);
        }
    }

    private List<Option> optionsOf(RoomRequestSuggestionInputLoader.Inputs inputs, int limit) {
        if (inputs.rooms().isEmpty()) {
            return List.of();
        }
        int enrolledPerRoom = Math.ceilDiv(inputs.enrolled(), inputs.classroomCount());
        String key = "rr-" + inputs.itemId();
        List<OptimizerEvent> events = IntStream.range(0, inputs.classroomCount())
                .mapToObj(i -> new OptimizerEvent(key + "-" + i, key, enrolledPerRoom,
                        inputs.startTime(), inputs.endTime(), inputs.dates(), inputs.subjectIds()))
                .toList();
        return optimizerService.suggest(events, inputs.rooms(), inputs.occupancy(), limit,
                        settingsReader.getInt(SettingKey.PREVIEW_SUGGESTION_TIME_LIMIT_SECONDS)).stream()
                .map(classroomIds -> toOption(inputs, classroomIds, enrolledPerRoom))
                .toList();
    }

    private Option toOption(RoomRequestSuggestionInputLoader.Inputs inputs, List<Long> classroomIds,
                            int enrolledPerRoom) {
        Map<Long, ClassroomResponseDto> byId = inputs.classrooms().stream()
                .collect(Collectors.toMap(ClassroomResponseDto::id, c -> c));
        List<ClassroomResponseDto> suggested = classroomIds.stream().map(byId::get).filter(Objects::nonNull).toList();
        boolean lab = inputs.requiredComputers() != null;
        int suggestedPcs = lab ? classroomIds.stream()
                .mapToInt(id -> inputs.computersByClassroom().getOrDefault(id, 0)).sum() : 0;
        int overcrowdedBy = lab
                ? Math.max(0, inputs.requiredComputers() - suggestedPcs)
                : suggested.stream().mapToInt(c -> Math.max(0, enrolledPerRoom - c.capacity())).max().orElse(0);

        String suggestionId = "sug_" + UUID.randomUUID();
        store.save(new RoomRequestSuggestion(suggestionId, inputs.itemId(), inputs.itemVersion(), classroomIds));
        boolean complete = classroomIds.size() == inputs.classroomCount() && (!lab || overcrowdedBy == 0);
        return new Option(suggestionId, complete ? SuggestionStatus.SUGGESTED : SuggestionStatus.PARTIAL, suggested,
                overcrowdedBy);
    }

    @Override
    @Transactional
    @AuditOperation(value = "Confirmación de aula sugerida para solicitud", subject = "RoomRequestItem")
    public RoomRequestItemResponseDto confirm(Long itemId, String suggestionId, String reason, String actor) {
        RoomRequestSuggestion suggestion = store.take(suggestionId)
                .orElseThrow(() -> new ExpiredSuggestionException(suggestionId));
        if (!suggestion.itemId().equals(itemId)) {
            store.save(suggestion);
            throw new ExpiredSuggestionException(suggestionId);
        }
        Long currentVersion = itemRepository.findById(itemId)
                .orElseThrow(() -> ResourceNotFoundException.of("RoomRequestItem", itemId))
                .getVersion();
        if (!currentVersion.equals(suggestion.itemVersion())) {
            throw new ExpiredSuggestionException(suggestionId);
        }
        RoomRequestItemResponseDto response;
        try {
            response = resolutionService.assignAutomatic(itemId, suggestion.classroomIds(), reason, actor);
        } catch (RuntimeException e) {
            // El cache no hace rollback con la transacción: sin esto, un 400 por falta de motivo quemaría la sugerencia.
            store.save(suggestion);
            throw e;
        }
        log.info("Confirm de sugerencia de pedido: suggestionId={}, itemId={}", suggestionId, itemId);
        return response;
    }
}
