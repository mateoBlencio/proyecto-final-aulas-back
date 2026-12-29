package ar.edu.utn.frc.siga.academic.service;

import ar.edu.utn.frc.siga.academic.dto.request.CreateAcademicYearRequestDto;
import ar.edu.utn.frc.siga.academic.dto.response.AcademicYearResponseDto;
import ar.edu.utn.frc.siga.academic.dto.response.AcademicYearsResponseDto;
import ar.edu.utn.frc.siga.academic.model.AcademicYearStatus;
import java.util.Set;

/** The academic periods seen by year: the annual one and its two terms are loaded and shown together. */
public interface AcademicYearService {

    /** Newest first; {@code statuses} null or empty brings them all. */
    AcademicYearsResponseDto findYears(Set<AcademicYearStatus> statuses);

    /** Loads the three periods of the year after the current one; the ones an import already created take these dates. */
    AcademicYearResponseDto create(CreateAcademicYearRequestDto dto);
}
