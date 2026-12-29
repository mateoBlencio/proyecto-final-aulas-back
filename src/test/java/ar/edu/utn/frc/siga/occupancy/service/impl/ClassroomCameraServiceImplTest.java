package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.cameracount.dto.response.CameraCountHealthResponseDto;
import ar.edu.utn.frc.siga.cameracount.dto.response.CameraCountResponseDto;
import ar.edu.utn.frc.siga.cameracount.dto.response.CameraProbeResponseDto;
import ar.edu.utn.frc.siga.cameracount.exception.CameraCountFailedException;
import ar.edu.utn.frc.siga.cameracount.exception.CameraCountUnavailableException;
import ar.edu.utn.frc.siga.cameracount.exception.InvalidCameraUrlException;
import ar.edu.utn.frc.siga.cameracount.model.CameraCountStatus;
import ar.edu.utn.frc.siga.cameracount.model.CameraProbeFailure;
import ar.edu.utn.frc.siga.cameracount.service.CameraCountService;
import ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException;
import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import ar.edu.utn.frc.siga.common.model.UnavailableReason;
import ar.edu.utn.frc.siga.common.security.BuildingScope;
import ar.edu.utn.frc.siga.common.security.BuildingScopeResolver;
import ar.edu.utn.frc.siga.common.security.Permission;
import ar.edu.utn.frc.siga.occupancy.config.OccupancyProperties;
import ar.edu.utn.frc.siga.occupancy.dto.request.ClassroomCameraRequestDto;
import ar.edu.utn.frc.siga.occupancy.dto.response.ClassroomCameraCountResponseDto;
import ar.edu.utn.frc.siga.occupancy.dto.response.ClassroomCameraResponseDto;
import ar.edu.utn.frc.siga.occupancy.exception.CameraEncryptionUnavailableException;
import ar.edu.utn.frc.siga.occupancy.exception.CameraNotConnectingException;
import ar.edu.utn.frc.siga.occupancy.exception.CameraProbeUnavailableException;
import ar.edu.utn.frc.siga.occupancy.exception.CameraUrlUnreadableException;
import ar.edu.utn.frc.siga.occupancy.exception.ClassroomCameraAlreadyExistsException;
import ar.edu.utn.frc.siga.occupancy.exception.ClassroomUnavailableForCameraException;
import ar.edu.utn.frc.siga.occupancy.model.ClassroomCamera;
import ar.edu.utn.frc.siga.occupancy.repository.ClassroomCameraRepository;
import ar.edu.utn.frc.siga.occupancy.service.MeasurementPlanningService;
import ar.edu.utn.frc.siga.settings.api.SettingsReader;
import ar.edu.utn.frc.siga.settings.model.SettingKey;
import ar.edu.utn.frc.siga.space.dto.response.ClassroomResponseDto;
import ar.edu.utn.frc.siga.space.service.ClassroomService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("ClassroomCameraServiceImpl")
class ClassroomCameraServiceImplTest {

    private static final String URL = "rtsp://camuser:s3cr3tpass@172.16.1.10:554/Streaming/Channels/101";
    private static final Instant NOW = Instant.parse("2026-12-24T10:00:00Z");

    @Mock
    private ClassroomCameraRepository repository;
    @Mock
    private ClassroomService classroomService;
    @Mock
    private CameraCountService cameraCountService;
    @Mock
    private BuildingScopeResolver scopeResolver;
    @Mock
    private MeasurementPlanningService planningService;
    @Mock
    private PlatformTransactionManager transactionManager;
    @Mock
    private SettingsReader settingsReader;

    private CameraUrlCipher cipher;
    private ClassroomCameraServiceImpl service;

    @BeforeEach
    void setUp() {
        OccupancyProperties properties = new OccupancyProperties();
        properties.setCameraUrlKey(Base64.getEncoder().encodeToString("k".repeat(32).getBytes()));
        cipher = new CameraUrlCipher(properties);
        service = serviceWith(cipher);
        lenient().when(repository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private ClassroomCameraServiceImpl serviceWith(CameraUrlCipher urlCipher) {
        return new ClassroomCameraServiceImpl(repository, classroomService, cameraCountService, scopeResolver,
                urlCipher, planningService, settingsReader, Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    private static ClassroomResponseDto classroom(long id, int number, long buildingId, String building,
                                                  UnavailableReason reason) {
        return new ClassroomResponseDto(id, number, 40, buildingId, building, 1L, "Aula", reason, true);
    }

    private static ClassroomResponseDto available() {
        return classroom(7L, 101, 3L, "Central", null);
    }

    private static ClassroomResponseDto unavailable() {
        return classroom(7L, 101, 3L, "Central", UnavailableReason.values()[0]);
    }

    private void givenClassroom(ClassroomResponseDto first, ClassroomResponseDto... rest) {
        var stubbing = when(classroomService.findByIdsIncludingDeactivated(List.of(7L))).thenReturn(List.of(first));
        Arrays.stream(rest).forEach(next -> stubbing.thenReturn(List.of(next)));
    }

    private static ClassroomCamera storedCamera(long id) {
        return ClassroomCamera.builder().classroomId(id).encryptedUrl("v1:old").maskedUrl("rtsp://***@old/...")
                .connectionVerified(true).urlUpdatedAt(Instant.EPOCH).version(0L).build();
    }

    private static CameraProbeResponseDto connects() {
        return new CameraProbeResponseDto(true, 1920, 1080, null, 100L);
    }

    private static ClassroomCameraRequestDto request(boolean allowUnverified) {
        return new ClassroomCameraRequestDto(URL, allowUnverified, "clave");
    }

    private ClassroomCamera savedCamera() {
        ArgumentCaptor<ClassroomCamera> captor = ArgumentCaptor.forClass(ClassroomCamera.class);
        verify(repository).saveAndFlush(captor.capture());
        return captor.getValue();
    }

    @ParameterizedTest(name = "allowUnverified={0}")
    @CsvSource({"false", "true"})
    @DisplayName("conecta: guarda cifrada y verificada")
    void connectingCameraIsStoredVerified(boolean allowUnverified) {
        givenClassroom(available());
        when(cameraCountService.probe(URL)).thenReturn(connects());

        ClassroomCameraResponseDto response = service.add(7L, request(allowUnverified));

        ClassroomCamera saved = savedCamera();
        assertThat(saved.isConnectionVerified()).isTrue();
        assertThat(saved.getUrlUpdatedAt()).isEqualTo(NOW);
        assertThat(cipher.decrypt(7L, saved.getEncryptedUrl())).isEqualTo(URL);
        assertThat(saved.getMaskedUrl()).isEqualTo("rtsp://***@172.16.1.10:554/...");
        assertThat(response.maskedUrl()).isEqualTo(saved.getMaskedUrl());
        assertThat(response.connectionVerified()).isTrue();
        assertThat(response.roomNumber()).isEqualTo(101);
        InOrder order = inOrder(repository, planningService);
        order.verify(repository).saveAndFlush(any());
        order.verify(planningService).planClassroom(7L);
    }

    @ParameterizedTest(name = "allowUnverified={0}")
    @CsvSource({"false", "true"})
    @DisplayName("no conecta: 422 con failure y no guarda")
    void notConnectingCameraIsNeverStored(boolean allowUnverified) {
        givenClassroom(available());
        when(cameraCountService.probe(URL))
                .thenReturn(new CameraProbeResponseDto(false, null, null, CameraProbeFailure.TIMEOUT, 100L));

        assertThatThrownBy(() -> service.add(7L, request(allowUnverified)))
                .isInstanceOfSatisfying(CameraNotConnectingException.class, e -> assertThat(e.getProperties())
                        .containsEntry("code", "CAMERA_NOT_CONNECTING")
                        .containsEntry("failure", CameraProbeFailure.TIMEOUT));
        verify(repository, never()).saveAndFlush(any());
        verifyNoInteractions(planningService);
    }

    @ParameterizedTest(name = "allowUnverified={0}")
    @CsvSource({"false", "true"})
    @DisplayName("URL rechazada por el servicio: se propaga y no guarda")
    void rejectedUrlIsNeverStored(boolean allowUnverified) {
        givenClassroom(available());
        when(cameraCountService.probe(URL)).thenThrow(new InvalidCameraUrlException("rechazada"));

        assertThatThrownBy(() -> service.add(7L, request(allowUnverified)))
                .isInstanceOf(InvalidCameraUrlException.class);
        verify(repository, never()).saveAndFlush(any());
    }

    private static SigaAppException probeError(String kind) {
        return kind.equals("unavailable")
                ? CameraCountUnavailableException.retryAfter("caído", "10")
                : new CameraCountFailedException("respuesta inesperada");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"unavailable, 10", "failed,"})
    @DisplayName("el servicio no puede probar y allowUnverified=false: 503, copia Retry-After y no guarda")
    void probeErrorWithoutPermissionToSkipIs503(String kind, String retryAfter) {
        givenClassroom(available());
        when(cameraCountService.probe(URL)).thenThrow(probeError(kind));

        assertThatThrownBy(() -> service.add(7L, request(false)))
                .isInstanceOfSatisfying(CameraProbeUnavailableException.class, e -> {
                    assertThat(e.getStatus().value()).isEqualTo(503);
                    assertThat(e.getProperties()).containsEntry("code", "CAMERA_PROBE_UNAVAILABLE");
                    assertThat(e.getHeaders().get("Retry-After")).isEqualTo(retryAfter);
                });
        verify(repository, never()).saveAndFlush(any());
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"unavailable", "failed"})
    @DisplayName("el servicio no puede probar y allowUnverified=true: guarda como no verificada")
    void probeErrorWithPermissionStoresUnverified(String kind) {
        givenClassroom(available());
        when(cameraCountService.probe(URL)).thenThrow(probeError(kind));

        assertThat(service.add(7L, request(true)).connectionVerified()).isFalse();
        assertThat(savedCamera().isConnectionVerified()).isFalse();
    }

    @Test
    @DisplayName("la prueba corre antes de abrir la transacción de guardado")
    void probeRunsBeforeTheWriteTransaction() {
        givenClassroom(available());
        when(cameraCountService.probe(URL)).thenAnswer(invocation -> {
            verifyNoInteractions(transactionManager);
            return connects();
        });

        service.add(7L, request(false));

        verify(transactionManager).getTransaction(any());
    }

    @Test
    @DisplayName("sin acceso al edificio: no prueba ni guarda, en alta, edición y baja")
    void withoutAccessNothingHappens() {
        givenClassroom(available());
        doThrow(new AccessDeniedException("no")).when(scopeResolver)
                .requireAccess(Permission.CLASSROOM_CAMERA_MANAGE, 3L);

        assertThatThrownBy(() -> service.add(7L, request(true))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.replace(7L, request(true))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.delete(7L)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(cameraCountService, repository, planningService);
    }

    @Test
    @DisplayName("la consulta se controla con READ")
    void findChecksReadPermission() {
        givenClassroom(available());
        when(repository.findById(7L)).thenReturn(Optional.of(storedCamera(7L)));

        service.findByClassroomId(7L);

        verify(scopeResolver).requireAccess(Permission.CLASSROOM_CAMERA_READ, 3L);
    }

    @Test
    @DisplayName("aula inexistente: 404 sin probar")
    void unknownClassroomIs404() {
        when(classroomService.findByIdsIncludingDeactivated(List.of(7L))).thenReturn(List.of());

        assertThatThrownBy(() -> service.add(7L, request(false))).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(cameraCountService);
    }

    @Test
    @DisplayName("aula no disponible: 409 sin probar, en alta y edición")
    void unavailableClassroomIsNotProbed() {
        givenClassroom(unavailable());

        assertThatThrownBy(() -> service.add(7L, request(false)))
                .isInstanceOf(ClassroomUnavailableForCameraException.class);
        assertThatThrownBy(() -> service.replace(7L, request(false)))
                .isInstanceOf(ClassroomUnavailableForCameraException.class);
        verifyNoInteractions(cameraCountService);
    }

    @Test
    @DisplayName("el aula se da de baja durante la prueba: 409 y no guarda")
    void classroomDeactivatedDuringProbe() {
        givenClassroom(available(), unavailable());
        when(cameraCountService.probe(URL)).thenReturn(connects());

        assertThatThrownBy(() -> service.add(7L, request(false)))
                .isInstanceOf(ClassroomUnavailableForCameraException.class);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("alta con cámara existente: 409 sin probar")
    void secondCameraIsRejectedBeforeProbing() {
        givenClassroom(available());
        when(repository.existsById(7L)).thenReturn(true);

        assertThatThrownBy(() -> service.add(7L, request(false)))
                .isInstanceOf(ClassroomCameraAlreadyExistsException.class);
        verifyNoInteractions(cameraCountService);
    }

    @Test
    @DisplayName("otra alta gana durante la prueba: 409 y no guarda")
    void concurrentAddDuringProbe() {
        givenClassroom(available());
        when(repository.existsById(7L)).thenReturn(false, true);
        when(cameraCountService.probe(URL)).thenReturn(connects());

        assertThatThrownBy(() -> service.add(7L, request(false)))
                .isInstanceOf(ClassroomCameraAlreadyExistsException.class);
        verify(repository, never()).saveAndFlush(any());
        verifyNoInteractions(planningService);
    }

    @Test
    @DisplayName("la clave primaria rechaza el insert: 409 en vez de 500")
    void integrityViolationIsConflict() {
        givenClassroom(available());
        when(cameraCountService.probe(URL)).thenReturn(connects());
        when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicada"));

        assertThatThrownBy(() -> service.add(7L, request(false)))
                .isInstanceOf(ClassroomCameraAlreadyExistsException.class);
        verifyNoInteractions(planningService);
    }

    @Test
    @DisplayName("edición sin cámara: 404 sin probar")
    void replaceWithoutCamera() {
        givenClassroom(available());

        assertThatThrownBy(() -> service.replace(7L, request(false))).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(cameraCountService);
    }

    @Test
    @DisplayName("edición: pisa URL, máscara, verificación y fecha")
    void replaceUpdatesTheFourFields() {
        givenClassroom(available());
        ClassroomCamera camera = storedCamera(7L);
        when(repository.findById(7L)).thenReturn(Optional.of(camera));
        when(cameraCountService.probe(URL)).thenThrow(probeError("unavailable"));

        service.replace(7L, request(true));

        assertThat(cipher.decrypt(7L, camera.getEncryptedUrl())).isEqualTo(URL);
        assertThat(camera.getMaskedUrl()).isEqualTo("rtsp://***@172.16.1.10:554/...");
        assertThat(camera.isConnectionVerified()).isFalse();
        assertThat(camera.getUrlUpdatedAt()).isEqualTo(NOW);
        verifyNoInteractions(planningService);
    }

    @Test
    @DisplayName("URL que no se puede leer como URI: 422 sin probar")
    void unreadableUrlIsNotProbed() {
        givenClassroom(available());
        var dto = new ClassroomCameraRequestDto("rtsp://camuser:pa%zz@172.16.1.10/1", true, "clave");

        assertThatThrownBy(() -> service.add(7L, dto)).isInstanceOf(InvalidCameraUrlException.class);
        verifyNoInteractions(cameraCountService);
    }

    @Test
    @DisplayName("sin clave de cifrado: 503 sin probar")
    void withoutKeyNothingIsProbed() {
        givenClassroom(available());
        var withoutKey = serviceWith(new CameraUrlCipher(new OccupancyProperties()));

        assertThatThrownBy(() -> withoutKey.add(7L, request(true)))
                .isInstanceOf(CameraEncryptionUnavailableException.class);
        verifyNoInteractions(cameraCountService);
    }

    @Test
    @DisplayName("baja: borra la cámara aunque el aula no esté disponible")
    void deleteWorksWithUnavailableClassroom() {
        givenClassroom(unavailable());
        ClassroomCamera camera = storedCamera(7L);
        when(repository.findById(7L)).thenReturn(Optional.of(camera));

        service.delete(7L);

        InOrder order = inOrder(repository, planningService);
        order.verify(repository).delete(camera);
        order.verify(planningService).discardClassroom(7L);
        verifyNoInteractions(cameraCountService);
    }

    @Test
    @DisplayName("baja sin cámara: 404")
    void deleteWithoutCamera() {
        givenClassroom(available());

        assertThatThrownBy(() -> service.delete(7L)).isInstanceOf(ResourceNotFoundException.class);
        verify(repository, never()).delete(any(ClassroomCamera.class));
        verifyNoInteractions(planningService);
    }

    @Test
    @DisplayName("listado: filtra por el alcance de READ y ordena por edificio y número")
    void findAllFiltersAndSorts() {
        when(repository.findAll()).thenReturn(
                List.of(storedCamera(1L), storedCamera(2L), storedCamera(3L), storedCamera(4L)));
        when(classroomService.findByIdsIncludingDeactivated(List.of(1L, 2L, 3L, 4L))).thenReturn(List.of(
                classroom(1L, 20, 3L, "Central", null),
                classroom(2L, 10, 3L, "Central", null),
                classroom(3L, 30, 4L, "Anexo", null),
                classroom(4L, 1, 5L, "Ajeno", null)));
        when(scopeResolver.scopeFor(Permission.CLASSROOM_CAMERA_READ)).thenReturn(BuildingScope.of(Set.of(3L, 4L)));

        assertThat(service.findAll()).extracting(ClassroomCameraResponseDto::classroomId).containsExactly(3L, 2L, 1L);
    }

    @Test
    @DisplayName("listado sin cámaras: vacío")
    void findAllEmpty() {
        assertThat(service.findAll()).isEmpty();
        verify(cameraCountService, never()).probe(anyString());
    }

    private static CameraCountResponseDto countResult() {
        return new CameraCountResponseDto(CameraCountStatus.OK, 12, 12.4, 7, 7, NOW, 900L, "modelo");
    }

    private ClassroomCamera cameraWithUrl(String url) {
        ClassroomCamera camera = storedCamera(7L);
        camera.replaceUrl(cipher.encrypt(7L, url), "rtsp://***@172.16.1.10:554/...", true, NOW);
        return camera;
    }

    private void verifyNothingWasWritten() {
        verify(repository, never()).save(any());
        verify(repository, never()).saveAndFlush(any());
        verify(repository, never()).delete(any(ClassroomCamera.class));
        verifyNoInteractions(planningService);
    }

    @Test
    @DisplayName("conteo manual: descifra, cuenta con el setting de muestras y 'manual-<id>', y no escribe")
    void countDecryptsAndCountsWithSettingSamples() {
        givenClassroom(available());
        when(repository.findById(7L)).thenReturn(Optional.of(cameraWithUrl(URL)));
        when(settingsReader.getInt(SettingKey.OCCUPANCY_MEASUREMENT_SAMPLES)).thenReturn(7);
        CameraCountResponseDto result = countResult();
        when(cameraCountService.count(URL, 7, "manual-7")).thenReturn(result);

        ClassroomCameraCountResponseDto response = service.count(7L);

        assertThat(response.classroomId()).isEqualTo(7L);
        assertThat(response.maskedUrl()).isEqualTo("rtsp://***@172.16.1.10:554/...");
        assertThat(response.count()).isSameAs(result);
        verify(scopeResolver).requireAccess(Permission.CLASSROOM_CAMERA_MANAGE, 3L);
        verify(scopeResolver, never()).requireAccess(eq(Permission.CLASSROOM_CAMERA_READ), anyLong());
        verifyNothingWasWritten();
    }

    @Test
    @DisplayName("conteo manual sin cámara: 404 sin descifrar ni contar")
    void countWithoutCameraIs404() {
        givenClassroom(available());

        assertThatThrownBy(() -> service.count(7L)).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(cameraCountService, settingsReader);
        verifyNothingWasWritten();
    }

    @Test
    @DisplayName("conteo manual fuera del alcance: no lee la cámara ni cuenta, y pide MANAGE")
    void countOutOfScopeDoesNothing() {
        givenClassroom(available());
        doThrow(new AccessDeniedException("no")).when(scopeResolver)
                .requireAccess(Permission.CLASSROOM_CAMERA_MANAGE, 3L);

        assertThatThrownBy(() -> service.count(7L)).isInstanceOf(AccessDeniedException.class);
        verify(scopeResolver).requireAccess(Permission.CLASSROOM_CAMERA_MANAGE, 3L);
        verify(scopeResolver, never()).requireAccess(eq(Permission.CLASSROOM_CAMERA_READ), anyLong());
        verifyNoInteractions(repository, cameraCountService);
        verifyNothingWasWritten();
    }

    @Test
    @DisplayName("conteo manual con URL ilegible: 409 CAMERA_URL_UNREADABLE sin llamar al servicio")
    void countWithUnreadableUrlIs409() {
        givenClassroom(available());
        when(repository.findById(7L)).thenReturn(Optional.of(storedCamera(7L)));

        assertThatThrownBy(() -> service.count(7L))
                .isInstanceOfSatisfying(CameraUrlUnreadableException.class, e -> {
                    assertThat(e.getStatus().value()).isEqualTo(409);
                    assertThat(e.getProperties()).containsEntry("code", "CAMERA_URL_UNREADABLE");
                });
        verify(cameraCountService, never()).count(anyString(), anyInt(), anyString());
        verifyNothingWasWritten();
    }

    @Test
    @DisplayName("conteo manual sin clave de cifrado: se propaga el 503 de cifrado, no el 409")
    void countWithoutKeyPropagatesEncryptionUnavailable() {
        givenClassroom(available());
        when(repository.findById(7L)).thenReturn(Optional.of(storedCamera(7L)));
        var withoutKey = serviceWith(new CameraUrlCipher(new OccupancyProperties()));

        assertThatThrownBy(() -> withoutKey.count(7L))
                .isInstanceOf(CameraEncryptionUnavailableException.class)
                .isNotInstanceOf(CameraUrlUnreadableException.class);
        verify(cameraCountService, never()).count(anyString(), anyInt(), anyString());
    }

    @Test
    @DisplayName("conteo manual: el 503 del servicio se propaga igual, con Retry-After")
    void countPropagatesUnavailableWithRetryAfter() {
        givenClassroom(available());
        when(repository.findById(7L)).thenReturn(Optional.of(cameraWithUrl(URL)));
        when(settingsReader.getInt(SettingKey.OCCUPANCY_MEASUREMENT_SAMPLES)).thenReturn(7);
        CameraCountUnavailableException error = CameraCountUnavailableException.retryAfter("ocupado", "30");
        when(cameraCountService.count(URL, 7, "manual-7")).thenThrow(error);

        assertThatThrownBy(() -> service.count(7L))
                .isSameAs(error)
                .isInstanceOfSatisfying(CameraCountUnavailableException.class,
                        e -> assertThat(e.getHeaders()).containsEntry("Retry-After", "30"));
        verifyNothingWasWritten();
    }

    @Test
    @DisplayName("estado del servicio: devuelve lo que informa cameracount")
    void serviceHealthDelegates() {
        CameraCountHealthResponseDto health = new CameraCountHealthResponseDto(true, "yolo", "1.0", "m");
        when(cameraCountService.health()).thenReturn(health);

        assertThat(service.serviceHealth()).isSameAs(health);
        verifyNoInteractions(repository, planningService);
    }
}
