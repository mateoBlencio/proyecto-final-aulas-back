package ar.edu.utn.frc.siga.occupancy.model;

import ar.edu.utn.frc.siga.common.model.TimestampedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(name = "medicion_camara")
@Getter
@SuperBuilder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CameraMeasurement extends TimestampedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "medicion_camara_seq")
    @SequenceGenerator(name = "medicion_camara_seq", sequenceName = "medicion_camara_id_medicion_seq", allocationSize = 50)
    @Column(name = "id_medicion")
    private Long id;

    @Column(name = "id_ocurrencia", nullable = false)
    private Long occurrenceId;

    @Column(name = "id_ocurrencia_clase", nullable = false)
    private Long classOccurrenceId;

    @Column(name = "id_aula", nullable = false)
    private Long classroomId;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "tramo", nullable = false)
    private int segment;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "cantidad_tramos", nullable = false)
    private int segmentCount;

    @Column(name = "ventana_inicio", nullable = false)
    private Instant windowStart;

    @Column(name = "ventana_fin", nullable = false)
    private Instant windowEnd;

    @Column(name = "programada_para", nullable = false)
    private Instant scheduledAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado", nullable = false)
    private MeasurementStatus status;

    @Column(name = "tomada_en")
    private Instant takenAt;

    @Column(name = "medido_en")
    private Instant measuredAt;

    @Column(name = "cantidad")
    private Integer count;

    @Column(name = "fin_tramo", nullable = false)
    private Instant segmentEnd;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "intentos", nullable = false)
    private int attempts;

    @Column(name = "estimado")
    private Double estimate;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "muestras_ok")
    private Integer samplesOk;

    @Column(name = "modelo", length = 100)
    private String model;

    @Enumerated(EnumType.STRING)
    @Column(name = "motivo_fallo", length = 30)
    private MeasurementFailure failure;

    @Column(name = "cerrada_en")
    private Instant closedAt;

    public void discard() {
        this.status = MeasurementStatus.DISCARDED;
    }

    public void start(Instant now) {
        this.status = MeasurementStatus.IN_PROGRESS;
        this.takenAt = now;
    }

    public void measure(int people, Double estimate, int samplesOk, String model, Instant measuredAt) {
        this.status = MeasurementStatus.MEASURED;
        this.count = people;
        this.estimate = estimate;
        this.samplesOk = samplesOk;
        this.model = model;
        this.measuredAt = measuredAt;
        this.failure = null;
    }

    public void retry(Instant at, MeasurementFailure failure) {
        this.status = MeasurementStatus.PENDING;
        this.scheduledAt = at;
        this.attempts++;
        this.takenAt = null;
        this.failure = failure;
    }

    public void lose(MeasurementFailure failure) {
        this.status = MeasurementStatus.LOST;
        if (failure.spendsAttempt()) {
            this.attempts++;
        }
        this.failure = failure;
    }

    public void release() {
        this.status = MeasurementStatus.PENDING;
        this.takenAt = null;
    }

    /** Vuelve a la cola sin gastar intento, pero recuerda el 503 para reconocer el segundo seguido. */
    public void releaseUnavailable() {
        release();
        this.failure = MeasurementFailure.SERVICE_UNAVAILABLE;
    }

    public void releaseExpiredLease() {
        this.status = MeasurementStatus.PENDING;
        this.takenAt = null;
        this.attempts++;
    }

    public boolean hasSignature(Instant windowStart, Instant windowEnd, int segmentCount) {
        return this.windowStart.equals(windowStart) && this.windowEnd.equals(windowEnd)
                && this.segmentCount == segmentCount;
    }
}
