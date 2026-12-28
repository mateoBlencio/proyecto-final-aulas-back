package ar.edu.utn.frc.siga.occupancy.model;

import ar.edu.utn.frc.siga.common.model.TimestampedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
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
    @GeneratedValue(strategy = GenerationType.IDENTITY)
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

    public void discard() {
        this.status = MeasurementStatus.DISCARDED;
    }

    public boolean hasSignature(Instant windowStart, Instant windowEnd, int segmentCount) {
        return this.windowStart.equals(windowStart) && this.windowEnd.equals(windowEnd)
                && this.segmentCount == segmentCount;
    }
}
