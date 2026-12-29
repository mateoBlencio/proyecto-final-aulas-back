package ar.edu.utn.frc.siga.occupancy.model;

import ar.edu.utn.frc.siga.common.model.TimestampedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
import java.time.LocalDate;

@Entity
@Table(name = "asistencia_clase")
@Getter
@SuperBuilder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ClassAttendance extends TimestampedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "asistencia_clase_seq")
    @SequenceGenerator(name = "asistencia_clase_seq", sequenceName = "asistencia_clase_id_asistencia_seq",
            allocationSize = 50)
    @Column(name = "id_asistencia")
    private Long id;

    @Column(name = "id_ocurrencia_clase", nullable = false)
    private Long classOccurrenceId;

    @Column(name = "fecha", nullable = false)
    private LocalDate date;

    @Column(name = "valor")
    private Integer value;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "mediciones_validas", nullable = false)
    private int validMeasurements;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "mediciones_planificadas", nullable = false)
    private int plannedMeasurements;

    @Column(name = "parcial", nullable = false)
    private boolean partial;

    @Column(name = "cerrada_en", nullable = false)
    private Instant closedAt;

    public void record(Integer value, int validMeasurements, int plannedMeasurements, boolean partial,
                       Instant closedAt) {
        this.value = value;
        this.validMeasurements = validMeasurements;
        this.plannedMeasurements = plannedMeasurements;
        this.partial = partial;
        this.closedAt = closedAt;
    }
}
