package ar.edu.utn.frc.siga.academic.service;

import ar.edu.utn.frc.siga.academic.dto.request.CreateHolidayRequestDto;
import ar.edu.utn.frc.siga.academic.dto.response.HolidayResponseDto;
import ar.edu.utn.frc.siga.academic.service.command.HolidaySyncCommand;
import java.time.LocalDate;
import java.util.List;
import org.springframework.modulith.NamedInterface;

@NamedInterface("api")
public interface HolidayService {

    /** Feriados vigentes (sin baja lógica) con fecha entre from y to (inclusive), ordenados por fecha. */
    List<HolidayResponseDto> findBetween(LocalDate from, LocalDate to);

    /**
     * Sincroniza los feriados de SysAcad. Espeja desde hoy en adelante (inserta, actualiza y
     * da de baja lógica los que dejan de venir, salvo los manuales; si vuelven, se reactivan); las fechas pasadas
     * solo se insertan si faltan. Un feriado manual que SysAcad informa pasa a ser de SysAcad. Falla si no hay filas válidas.
     * Devuelve la cantidad de filas afectadas.
     */
    int syncHolidays(List<HolidaySyncCommand> commands);

    /** Agrega un feriado manual (ACAD-RN-04). 409 si la fecha ya es feriado. */
    HolidayResponseDto create(CreateHolidayRequestDto dto);

    /** Quita un feriado manual (ACAD-RN-04). 404 si la fecha no es feriado; 409 si es de SysAcad. */
    void delete(LocalDate date);
}
