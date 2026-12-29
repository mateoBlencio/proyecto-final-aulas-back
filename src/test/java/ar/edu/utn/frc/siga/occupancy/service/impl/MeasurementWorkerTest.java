package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.cameracount.dto.response.CameraCountResponseDto;
import ar.edu.utn.frc.siga.cameracount.exception.CameraCountFailedException;
import ar.edu.utn.frc.siga.cameracount.exception.CameraCountUnauthorizedException;
import ar.edu.utn.frc.siga.cameracount.exception.CameraCountUnavailableException;
import ar.edu.utn.frc.siga.cameracount.exception.InvalidCameraUrlException;
import ar.edu.utn.frc.siga.cameracount.model.CameraCountStatus;
import ar.edu.utn.frc.siga.cameracount.service.CameraCountService;
import ar.edu.utn.frc.siga.occupancy.config.OccupancyProperties;
import ar.edu.utn.frc.siga.occupancy.exception.CameraEncryptionUnavailableException;
import ar.edu.utn.frc.siga.occupancy.model.MeasurementFailure;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementOutcome.Counted;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementOutcome.Permanent;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementOutcome.Retryable;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementOutcome.ServiceDown;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementOutcome.Unavailable;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementQueue.Empty;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementQueue.Taken;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementQueue.TakenMeasurement;
import ar.edu.utn.frc.siga.settings.api.SettingsReader;
import ar.edu.utn.frc.siga.settings.model.SettingKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
@DisplayName("MeasurementWorker")
class MeasurementWorkerTest {

    private static final Instant T0 = Instant.parse("2026-12-28T10:00:00Z");
    private static final String RTSP = "rtsp://admin:clave-secreta@10.0.0.5:554/stream";

    private static final class MutableClock extends Clock {

        private Instant now = T0;

        void advanceSeconds(long seconds) {
            now = now.plusSeconds(seconds);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @Mock
    private MeasurementQueue queue;
    @Mock
    private CameraUrlCipher cipher;
    @Mock
    private CameraCountService countService;
    @Mock
    private SettingsReader settingsReader;

    private final MutableClock clock = new MutableClock();
    private MeasurementWorker worker;

    @BeforeEach
    void setUp() {
        worker = new MeasurementWorker(queue, cipher, countService, settingsReader, new OccupancyProperties(), clock);
        org.mockito.Mockito.lenient().when(settingsReader.getInt(SettingKey.OCCUPANCY_MEASUREMENT_SAMPLES))
                .thenReturn(7);
        org.mockito.Mockito.lenient().when(cipher.decrypt(eq(5L), anyString())).thenReturn(RTSP);
    }

    private static TakenMeasurement taken(long id) {
        return new TakenMeasurement(id, 5L, T0, T0.minusSeconds(40), "v1:cifrada", false);
    }

    private void oneMeasurementThenNone(TakenMeasurement taken) {
        when(queue.takeNext(any())).thenReturn(new Taken(taken), new Empty());
    }

    private MeasurementOutcome completedOutcome() {
        ArgumentCaptor<MeasurementOutcome> captor = ArgumentCaptor.forClass(MeasurementOutcome.class);
        verify(queue).complete(any(), captor.capture(), any());
        return captor.getValue();
    }

    private static CameraCountResponseDto response(CameraCountStatus status, Integer people) {
        return new CameraCountResponseDto(status, people, people == null ? null : people + 0.4, 7, 6,
                Instant.parse("2026-12-28T09:59:58Z"), 24000, "yolo-x");
    }

    @Test
    @DisplayName("OK: completa con Counted y llama al servicio con la URL descifrada, el setting y el id como requestId")
    void okIsCounted() {
        oneMeasurementThenNone(taken(42));
        when(countService.count(RTSP, 7, "42")).thenReturn(response(CameraCountStatus.OK, 12));

        worker.runCycle();

        assertThat(completedOutcome()).isEqualTo(new Counted(12, 12.4, 6, "yolo-x",
                Instant.parse("2026-12-28T09:59:58Z")));
    }

    @Test
    @DisplayName("sin_senal: Retryable(NO_SIGNAL)")
    void noSignalIsRetryable() {
        oneMeasurementThenNone(taken(1));
        when(countService.count(anyString(), anyInt(), anyString()))
                .thenReturn(response(CameraCountStatus.NO_SIGNAL, null));

        worker.runCycle();

        assertThat(completedOutcome()).isEqualTo(new Retryable(MeasurementFailure.NO_SIGNAL));
    }

    @Test
    @DisplayName("servicio no disponible con Retry-After 300: Unavailable, corta el ciclo y no toma nada hasta 300 s después")
    void unavailableWithRetryAfterPausesTheWorker() {
        when(queue.takeNext(any())).thenReturn(new Taken(taken(1)));
        when(countService.count(anyString(), anyInt(), anyString()))
                .thenThrow(CameraCountUnavailableException.retryAfter("saturado", "300"));

        worker.runCycle();

        assertThat(completedOutcome()).isEqualTo(new Unavailable());
        verify(queue, times(1)).takeNext(any());

        clock.advanceSeconds(299);
        worker.runCycle();
        verify(queue, times(1)).takeNext(any());

        clock.advanceSeconds(2);
        worker.runCycle();
        verify(queue, times(2)).takeNext(any());
    }

    @Test
    @DisplayName("segundo 503 seguido de la misma medición: se le atribuye a la cámara y sigue con la próxima sin pausar")
    void secondUnavailableInARowIsBlamedOnTheCamera() {
        TakenMeasurement slow = new TakenMeasurement(1L, 5L, T0, T0.minusSeconds(40), "v1:cifrada", true);
        when(queue.takeNext(any())).thenReturn(new Taken(slow), new Taken(taken(2)), new Empty());
        when(countService.count(RTSP, 7, "1")).thenThrow(new CameraCountUnavailableException("saturado"));
        when(countService.count(RTSP, 7, "2")).thenReturn(response(CameraCountStatus.OK, 12));

        worker.runCycle();

        verify(queue).complete(eq(slow), eq(new Retryable(MeasurementFailure.SERVICE_UNAVAILABLE)), any());
        verify(queue).complete(eq(taken(2)), any(Counted.class), any());
    }

    @Test
    @DisplayName("servicio no disponible sin Retry-After: pausa de 2 minutos")
    void unavailableWithoutRetryAfterPausesTwoMinutes() {
        when(queue.takeNext(any())).thenReturn(new Taken(taken(1)));
        when(countService.count(anyString(), anyInt(), anyString()))
                .thenThrow(new CameraCountUnavailableException("saturado"));

        worker.runCycle();
        clock.advanceSeconds(119);
        worker.runCycle();
        verify(queue, times(1)).takeNext(any());

        clock.advanceSeconds(2);
        worker.runCycle();
        verify(queue, times(2)).takeNext(any());
    }

    @Test
    @DisplayName("Retry-After menor que 2 minutos o ilegible: gana la pausa mínima")
    void shortOrInvalidRetryAfterFallsBackToTheMinimum() {
        when(queue.takeNext(any())).thenReturn(new Taken(taken(1)));
        when(countService.count(anyString(), anyInt(), anyString()))
                .thenThrow(CameraCountUnavailableException.retryAfter("saturado", "10"))
                .thenThrow(CameraCountUnavailableException.retryAfter("saturado", "mañana"));

        worker.runCycle();
        clock.advanceSeconds(60);
        worker.runCycle();
        verify(queue, times(1)).takeNext(any());

        clock.advanceSeconds(61);
        worker.runCycle();
        clock.advanceSeconds(119);
        worker.runCycle();
        verify(queue, times(2)).takeNext(any());
    }

    @Test
    @DisplayName("401: ServiceDown, pausa de 10 minutos (no se confunde con una falla pasajera)")
    void unauthorizedPausesTenMinutes() {
        when(queue.takeNext(any())).thenReturn(new Taken(taken(1)));
        when(countService.count(anyString(), anyInt(), anyString()))
                .thenThrow(new CameraCountUnauthorizedException("clave mala"));

        worker.runCycle();

        assertThat(completedOutcome()).isEqualTo(new ServiceDown());
        clock.advanceSeconds(599);
        worker.runCycle();
        verify(queue, times(1)).takeNext(any());
        clock.advanceSeconds(2);
        worker.runCycle();
        verify(queue, times(2)).takeNext(any());
    }

    @Test
    @DisplayName("falla genérica del conteo: Retryable(COUNT_FAILED), sin pausa, y sigue con la próxima")
    void genericFailureIsRetryableAndContinues() {
        when(queue.takeNext(any())).thenReturn(new Taken(taken(1)), new Taken(taken(2)), new Empty());
        when(countService.count(anyString(), anyInt(), eq("1"))).thenThrow(new CameraCountFailedException("500"));
        when(countService.count(anyString(), anyInt(), eq("2"))).thenReturn(response(CameraCountStatus.OK, 3));

        worker.runCycle();

        ArgumentCaptor<MeasurementOutcome> captor = ArgumentCaptor.forClass(MeasurementOutcome.class);
        verify(queue, times(2)).complete(any(), captor.capture(), any());
        assertThat(captor.getAllValues().get(0)).isEqualTo(new Retryable(MeasurementFailure.COUNT_FAILED));
        assertThat(captor.getAllValues().get(1)).isInstanceOf(Counted.class);
    }

    @Test
    @DisplayName("URL rechazada (422): Permanent(INVALID_URL)")
    void invalidUrlIsPermanent() {
        oneMeasurementThenNone(taken(1));
        when(countService.count(anyString(), anyInt(), anyString())).thenThrow(new InvalidCameraUrlException("no"));

        worker.runCycle();

        assertThat(completedOutcome()).isEqualTo(new Permanent(MeasurementFailure.INVALID_URL));
    }

    @Test
    @DisplayName("URL indescifrable: Permanent(URL_UNREADABLE) y no llama al servicio")
    void undecryptableUrlIsPermanentWithoutCalling() {
        oneMeasurementThenNone(taken(1));
        when(cipher.decrypt(eq(5L), anyString())).thenThrow(new IllegalStateException("No se pudo descifrar"));

        worker.runCycle();

        assertThat(completedOutcome()).isEqualTo(new Permanent(MeasurementFailure.URL_UNREADABLE));
        verify(countService, never()).count(anyString(), anyInt(), anyString());
    }

    @Test
    @DisplayName("sin CAMERA_URL_KEY: Permanent(URL_UNREADABLE) y sigue con la próxima, sin cortar el ciclo")
    void missingKeyIsPermanentAndContinues() {
        when(queue.takeNext(any())).thenReturn(new Taken(taken(1)), new Taken(taken(2)), new Empty());
        when(cipher.decrypt(eq(5L), anyString())).thenThrow(new CameraEncryptionUnavailableException());

        worker.runCycle();

        verify(queue, times(2)).complete(any(), eq(new Permanent(MeasurementFailure.URL_UNREADABLE)), any());
        verify(countService, never()).count(anyString(), anyInt(), anyString());
    }

    @Test
    @DisplayName("antes de tomar libera las tomas vencidas con el lease de 5 minutos")
    void releasesExpiredLeasesFirst() {
        when(queue.takeNext(any())).thenReturn(new Empty());

        worker.runCycle();

        verify(queue).releaseExpiredLeases(T0.minusSeconds(300));
        verifyNoMoreInteractions(countService);
    }

    @Test
    @DisplayName("ningún caso deja la URL, el usuario ni la clave en la salida")
    void neverLogsTheUrl(CapturedOutput output) {
        TakenMeasurement[] cases = {taken(1), taken(2), taken(3), taken(4), taken(5), taken(6)};
        when(queue.takeNext(any())).thenReturn(new Taken(cases[0]), new Taken(cases[1]), new Taken(cases[2]),
                new Taken(cases[3]), new Taken(cases[4]), new Taken(cases[5]), new Empty());
        when(countService.count(anyString(), anyInt(), eq("1"))).thenReturn(response(CameraCountStatus.OK, 1));
        when(countService.count(anyString(), anyInt(), eq("2"))).thenReturn(response(CameraCountStatus.NO_SIGNAL, null));
        when(countService.count(anyString(), anyInt(), eq("3"))).thenThrow(new InvalidCameraUrlException("rechazada"));
        when(countService.count(anyString(), anyInt(), eq("4"))).thenThrow(new CameraCountFailedException("500"));
        when(countService.count(anyString(), anyInt(), eq("5"))).thenThrow(new IllegalArgumentException(RTSP));
        when(countService.count(anyString(), anyInt(), eq("6")))
                .thenThrow(CameraCountUnavailableException.retryAfter("saturado", "10"));

        worker.runCycle();

        assertThat(output.getAll()).doesNotContain("clave-secreta").doesNotContain("admin").doesNotContain("10.0.0.5");
        assertThat(output.getAll()).contains("Medición 1");
    }

    @Test
    @DisplayName("el log del descifrado fallido nombra el aula y no el texto cifrado")
    void undecryptableLogNamesOnlyTheClassroom(CapturedOutput output) {
        oneMeasurementThenNone(new TakenMeasurement(1L, 5L, T0, T0, "v1:texto-cifrado-123", false));
        when(cipher.decrypt(eq(5L), anyString())).thenThrow(new IllegalStateException("No se pudo descifrar"));

        worker.runCycle();

        assertThat(output.getAll()).contains("aula 5").doesNotContain("texto-cifrado-123");
    }
}
