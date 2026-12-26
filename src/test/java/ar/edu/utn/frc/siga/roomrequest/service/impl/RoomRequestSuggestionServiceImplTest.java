package ar.edu.utn.frc.siga.roomrequest.service.impl;

import ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException;
import ar.edu.utn.frc.siga.optimizer.model.OptimizerEvent;
import ar.edu.utn.frc.siga.optimizer.service.OptimizerService;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemResponseDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestSuggestionResponseDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestSuggestionResponseDto.SuggestionStatus;
import ar.edu.utn.frc.siga.roomrequest.exception.ExpiredSuggestionException;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestItem;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestStatus;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestItemRepository;
import ar.edu.utn.frc.siga.roomrequest.service.RoomRequestResolutionService;
import ar.edu.utn.frc.siga.settings.api.SettingsReader;
import ar.edu.utn.frc.siga.settings.model.SettingKey;
import ar.edu.utn.frc.siga.space.dto.response.ClassroomResponseDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RoomRequestSuggestionServiceImplTest {

    private static final Long ITEM_ID = 7L;
    private static final String ACTOR = "sub@utn.edu.ar";

    @Mock RoomRequestSuggestionInputLoader inputLoader;
    @Mock OptimizerService optimizerService;
    @Mock SettingsReader settingsReader;
    @Mock RoomRequestItemRepository itemRepository;
    @Mock RoomRequestResolutionService resolutionService;

    private RoomRequestSuggestionStore store;
    private RoomRequestSuggestionServiceImpl service;

    @BeforeEach
    void setUp() {
        when(settingsReader.getLong(SettingKey.PREVIEW_TTL_MINUTES)).thenReturn(30L);
        store = new RoomRequestSuggestionStore(settingsReader);
        store.init();
        service = new RoomRequestSuggestionServiceImpl(inputLoader, store, optimizerService, settingsReader,
                itemRepository, resolutionService);
    }

    @Test
    void sinAulasCandidatasNoCorreElSolver() {
        when(inputLoader.load(eq(ITEM_ID), any(), eq(ACTOR))).thenReturn(inputs(1, List.of()));

        RoomRequestSuggestionResponseDto response = service.suggest(ITEM_ID, null, 1, ACTOR);

        assertThat(response.status()).isEqualTo(SuggestionStatus.NO_ROOM_AVAILABLE);
        assertThat(response.suggestionId()).isNull();
        verify(optimizerService, never()).suggest(any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    void armaUnEventoPorAulaPedidaYDevuelveSuggested() {
        stubSolver(List.of(10L, 20L));
        when(inputLoader.load(eq(ITEM_ID), any(), eq(ACTOR))).thenReturn(inputs(2, List.of(room(10L, 30), room(20L, 20))));

        RoomRequestSuggestionResponseDto response = service.suggest(ITEM_ID, null, 1, ACTOR);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OptimizerEvent>> events = ArgumentCaptor.forClass(List.class);
        verify(optimizerService).suggest(events.capture(), any(), any(), eq(1), eq(2));
        assertThat(events.getValue()).extracting(OptimizerEvent::planningId).containsExactly("rr-7-0", "rr-7-1");
        assertThat(response.status()).isEqualTo(SuggestionStatus.SUGGESTED);
        assertThat(response.classrooms()).extracting(ClassroomResponseDto::id).containsExactly(10L, 20L);
        assertThat(response.overcrowdedBy()).isZero();
        assertThat(response.suggestionId()).startsWith("sug_");
    }

    @Test
    void repartePorAulaLosInscriptosEntreLasAulasPedidas() {
        stubSolver(List.of(10L, 20L));
        when(inputLoader.load(eq(ITEM_ID), any(), eq(ACTOR))).thenReturn(inputs(2, List.of(room(10L, 13), room(20L, 13))));

        service.suggest(ITEM_ID, null, 1, ACTOR);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OptimizerEvent>> events = ArgumentCaptor.forClass(List.class);
        verify(optimizerService).suggest(events.capture(), any(), any(), eq(1), eq(2));
        assertThat(events.getValue()).extracting(OptimizerEvent::enrolled).containsExactly(13, 13);
    }

    @Test
    void calculaElSobrecupoContraLaParteDeInscriptosDeCadaAula() {
        stubSolver(List.of(10L));
        when(inputLoader.load(eq(ITEM_ID), any(), eq(ACTOR))).thenReturn(inputs(1, List.of(room(10L, 20))));

        assertThat(service.suggest(ITEM_ID, null, 1, ACTOR).overcrowdedBy()).isEqualTo(5);
    }

    @Test
    void devuelvePartialSiElSolverCubreMenosAulasQueLasPedidas() {
        stubSolver(List.of(10L));
        when(inputLoader.load(eq(ITEM_ID), any(), eq(ACTOR))).thenReturn(inputs(2, List.of(room(10L, 30))));

        RoomRequestSuggestionResponseDto response = service.suggest(ITEM_ID, null, 1, ACTOR);

        assertThat(response.status()).isEqualTo(SuggestionStatus.PARTIAL);
        assertThat(response.classrooms()).extracting(ClassroomResponseDto::id).containsExactly(10L);
    }

    @Test
    void devuelveNoRoomAvailableSiElSolverNoAsignaNinguna() {
        stubSolver();
        when(inputLoader.load(eq(ITEM_ID), any(), eq(ACTOR))).thenReturn(inputs(1, List.of(room(10L, 30))));

        RoomRequestSuggestionResponseDto response = service.suggest(ITEM_ID, null, 1, ACTOR);

        assertThat(response.status()).isEqualTo(SuggestionStatus.NO_ROOM_AVAILABLE);
        assertThat(response.suggestionId()).isNull();
    }

    @Test
    void pasaLasAulasExcluidasAlLoader() {
        when(inputLoader.load(eq(ITEM_ID), eq(Set.of(3L, 4L)), eq(ACTOR))).thenReturn(inputs(1, List.of()));

        service.suggest(ITEM_ID, List.of(3L, 4L), 1, ACTOR);

        verify(inputLoader).load(ITEM_ID, Set.of(3L, 4L), ACTOR);
    }

    @Test
    void confirmAsignaLasAulasSugeridasEnModoAutomatico() {
        String suggestionId = suggestOneRoom();
        stubItemVersion(1L);
        RoomRequestItemResponseDto expected = response();
        when(resolutionService.assignAutomatic(ITEM_ID, List.of(10L), "motivo", ACTOR)).thenReturn(expected);

        assertThat(service.confirm(ITEM_ID, suggestionId, "motivo", ACTOR)).isSameAs(expected);
    }

    @Test
    void confirmConsumeLaSugerenciaAlPrimerIntento() {
        String suggestionId = suggestOneRoom();
        stubItemVersion(1L);

        service.confirm(ITEM_ID, suggestionId, null, ACTOR);

        assertThatThrownBy(() -> service.confirm(ITEM_ID, suggestionId, null, ACTOR))
                .isInstanceOf(ExpiredSuggestionException.class);
    }

    @Test
    void confirmFallaSiLaSugerenciaNoExiste() {
        assertThatThrownBy(() -> service.confirm(ITEM_ID, "sug_inexistente", null, ACTOR))
                .isInstanceOf(ExpiredSuggestionException.class);
        verify(resolutionService, never()).assignAutomatic(any(), any(), any(), any());
    }

    @Test
    void confirmFallaSiLaSugerenciaEsDeOtroPedido() {
        String suggestionId = suggestOneRoom();

        assertThatThrownBy(() -> service.confirm(99L, suggestionId, null, ACTOR))
                .isInstanceOf(ExpiredSuggestionException.class);

        stubItemVersion(1L);
        service.confirm(ITEM_ID, suggestionId, null, ACTOR);
        verify(resolutionService).assignAutomatic(ITEM_ID, List.of(10L), null, ACTOR);
    }

    @Test
    void confirmDevuelveLaSugerenciaSiLaAsignacionFalla() {
        String suggestionId = suggestOneRoom();
        stubItemVersion(1L);
        when(resolutionService.assignAutomatic(ITEM_ID, List.of(10L), null, ACTOR))
                .thenThrow(new IllegalStateException("falta el motivo"))
                .thenReturn(null);

        assertThatThrownBy(() -> service.confirm(ITEM_ID, suggestionId, null, ACTOR))
                .isInstanceOf(IllegalStateException.class);
        service.confirm(ITEM_ID, suggestionId, "motivo", ACTOR);
    }

    @Test
    @DisplayName("SOL-RN-08: varias sugerencias traen un id propio y la primera repite los campos de siempre")
    void severalSuggestions_eachHasItsOwnId() {
        stubSolver(List.of(10L), List.of(20L));
        when(inputLoader.load(eq(ITEM_ID), any(), eq(ACTOR))).thenReturn(inputs(1, List.of(room(10L, 30), room(20L, 20))));

        RoomRequestSuggestionResponseDto response = service.suggest(ITEM_ID, null, 2, ACTOR);

        verify(optimizerService).suggest(any(), any(), any(), eq(2), eq(2));
        assertThat(response.suggestions()).extracting(option -> option.classrooms().getFirst().id())
                .containsExactly(10L, 20L);
        assertThat(response.suggestions()).extracting(option -> option.overcrowdedBy()).containsExactly(0, 5);
        assertThat(response.suggestions()).extracting(option -> option.suggestionId()).doesNotHaveDuplicates();
        assertThat(response.suggestionId()).isEqualTo(response.suggestions().getFirst().suggestionId());

        stubItemVersion(1L);
        service.confirm(ITEM_ID, response.suggestions().get(1).suggestionId(), "motivo", ACTOR);
        verify(resolutionService).assignAutomatic(ITEM_ID, List.of(20L), "motivo", ACTOR);
    }

    @Test
    @DisplayName("SOL-RN-08: con computadoras, cada sugerencia vuelve a elegir laboratorios sin los ya mostrados")
    void severalLabSuggestions_reloadWithoutTheShownLabs() {
        when(settingsReader.getInt(SettingKey.PREVIEW_SUGGESTION_TIME_LIMIT_SECONDS)).thenReturn(2);
        when(optimizerService.suggest(any(), any(), any(), eq(1), anyInt()))
                .thenReturn(List.of(List.of(10L, 20L)), List.of(List.of(30L, 40L)));
        when(inputLoader.load(ITEM_ID, Set.of(3L), ACTOR))
                .thenReturn(labInputs(67, java.util.Map.of(10L, 35, 20L, 35)));
        when(inputLoader.load(ITEM_ID, Set.of(3L, 10L, 20L), ACTOR))
                .thenReturn(labInputs(67, java.util.Map.of(30L, 35, 40L, 30)));

        RoomRequestSuggestionResponseDto response = service.suggest(ITEM_ID, List.of(3L), 2, ACTOR);

        assertThat(response.suggestions()).extracting(option -> option.status())
                .containsExactly(SuggestionStatus.SUGGESTED, SuggestionStatus.PARTIAL);
        assertThat(response.suggestions().get(1).classrooms()).extracting(ClassroomResponseDto::id)
                .containsExactly(30L, 40L);
    }

    @Test
    void confirmFallaSiElPedidoCambioDesdeLaSugerencia() {
        String suggestionId = suggestOneRoom();
        stubItemVersion(2L);

        assertThatThrownBy(() -> service.confirm(ITEM_ID, suggestionId, null, ACTOR))
                .isInstanceOf(ExpiredSuggestionException.class);
        verify(resolutionService, never()).assignAutomatic(any(), any(), any(), any());
    }

    @Test
    void confirmFallaSiElPedidoYaNoExiste() {
        String suggestionId = suggestOneRoom();
        when(itemRepository.findById(ITEM_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.confirm(ITEM_ID, suggestionId, null, ACTOR))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(resolutionService, never()).assignAutomatic(any(), any(), any(), any());
    }

    @Test
    void suggestPropagaLaExcepcionDelSolver() {
        when(settingsReader.getInt(SettingKey.PREVIEW_SUGGESTION_TIME_LIMIT_SECONDS)).thenReturn(2);
        when(optimizerService.suggest(any(), any(), any(), anyInt(), anyInt())).thenThrow(new IllegalStateException("solver"));
        when(inputLoader.load(eq(ITEM_ID), any(), eq(ACTOR))).thenReturn(inputs(1, List.of(room(10L, 30))));

        assertThatThrownBy(() -> service.suggest(ITEM_ID, null, 1, ACTOR))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("solver");
    }

    @Test
    void confirmConsumeLaSugerenciaAunqueFalleLaValidacionDeVersion() {
        String suggestionId = suggestOneRoom();
        RoomRequestItem item = mock(RoomRequestItem.class);
        when(item.getVersion()).thenReturn(2L, 1L);
        when(itemRepository.findById(ITEM_ID)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> service.confirm(ITEM_ID, suggestionId, null, ACTOR))
                .isInstanceOf(ExpiredSuggestionException.class);
        assertThatThrownBy(() -> service.confirm(ITEM_ID, suggestionId, null, ACTOR))
                .isInstanceOf(ExpiredSuggestionException.class);

        verify(resolutionService, never()).assignAutomatic(any(), any(), any(), any());
    }

    private String suggestOneRoom() {
        stubSolver(List.of(10L));
        when(inputLoader.load(eq(ITEM_ID), any(), eq(ACTOR))).thenReturn(inputs(1, List.of(room(10L, 30))));
        return service.suggest(ITEM_ID, null, 1, ACTOR).suggestionId();
    }

    @SafeVarargs
    private void stubSolver(List<Long>... alternatives) {
        when(settingsReader.getInt(SettingKey.PREVIEW_SUGGESTION_TIME_LIMIT_SECONDS)).thenReturn(2);
        when(optimizerService.suggest(any(), any(), any(), anyInt(), anyInt())).thenReturn(List.of(alternatives));
    }

    private void stubItemVersion(Long version) {
        RoomRequestItem item = mock(RoomRequestItem.class);
        when(item.getVersion()).thenReturn(version);
        when(itemRepository.findById(ITEM_ID)).thenReturn(Optional.of(item));
    }

    private static RoomRequestItemResponseDto response() {
        return new RoomRequestItemResponseDto(ITEM_ID, 1, RoomRequestStatus.IN_EVALUATION, ACTOR, null, "motivo", null,
                List.of(), null, null, null, null, null, null, null, 1, false, false, null, false, null, null,
                List.of(), null, List.of(), null, null, null, null, null, null, null, null, null, List.of(), null);
    }

    @Test
    void laboratorioQueNoCubreLasPcsEsPartialConLasPcsQueFaltan() {
        stubSolver(List.of(10L, 20L));
        when(inputLoader.load(eq(ITEM_ID), any(), eq(ACTOR))).thenReturn(labInputs(67, java.util.Map.of(10L, 35, 20L, 30)));

        RoomRequestSuggestionResponseDto response = service.suggest(ITEM_ID, null, 1, ACTOR);

        assertThat(response.status()).isEqualTo(SuggestionStatus.PARTIAL);
        assertThat(response.overcrowdedBy()).isEqualTo(2);
    }

    @Test
    void laboratorioQueCubreLasPcsEsSuggested() {
        stubSolver(List.of(10L, 20L));
        when(inputLoader.load(eq(ITEM_ID), any(), eq(ACTOR))).thenReturn(labInputs(67, java.util.Map.of(10L, 35, 20L, 35)));

        RoomRequestSuggestionResponseDto response = service.suggest(ITEM_ID, null, 1, ACTOR);

        assertThat(response.status()).isEqualTo(SuggestionStatus.SUGGESTED);
        assertThat(response.overcrowdedBy()).isZero();
    }

    private static RoomRequestSuggestionInputLoader.Inputs labInputs(int computers, java.util.Map<Long, Integer> pcs) {
        List<ClassroomResponseDto> labs = pcs.keySet().stream().sorted().map(id -> room(id, 40)).toList();
        return new RoomRequestSuggestionInputLoader.Inputs(ITEM_ID, 1L, 2, computers, LocalTime.of(10, 0),
                LocalTime.of(12, 0), Set.of(LocalDate.of(2030, 1, 1)), Set.of(), labs,
                labs.stream().map(c -> new ar.edu.utn.frc.siga.optimizer.model.OptimizerRoom(
                        c.id(), pcs.get(c.id()), c.buildingId())).toList(),
                List.of(), computers, pcs);
    }

    private static ClassroomResponseDto room(Long id, int capacity) {
        return new ClassroomResponseDto(id, id.intValue(), capacity, 1L, "Edificio", 1L, "Aula", null, true);
    }

    private static RoomRequestSuggestionInputLoader.Inputs inputs(int classroomCount, List<ClassroomResponseDto> rooms) {
        return new RoomRequestSuggestionInputLoader.Inputs(ITEM_ID, 1L, classroomCount, 25, LocalTime.of(10, 0),
                LocalTime.of(12, 0), Set.of(LocalDate.of(2030, 1, 1)), Set.of(), rooms,
                rooms.stream().map(c -> new ar.edu.utn.frc.siga.optimizer.model.OptimizerRoom(
                        c.id(), c.capacity(), c.buildingId())).toList(),
                List.of(), null, java.util.Map.of());
    }
}
