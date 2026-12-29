package ar.edu.utn.frc.siga.dashboard.model;

import java.time.LocalDate;

/** {@code date} only for a single-date event; {@code course} null when it has no commission. */
public record EventRow(Long id, String subject, String course, LocalDate date) {

    public String label() {
        return course == null ? subject : subject + " · " + course;
    }
}
