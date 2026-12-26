package ar.edu.utn.frc.siga.allocation.repository;

import ar.edu.utn.frc.siga.allocation.dto.response.SpecialtyUnallocatedCountDto;
import ar.edu.utn.frc.siga.common.search.LikePatterns;
import ar.edu.utn.frc.siga.common.security.BuildingScope;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class UnallocatedBySpecialtyRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public List<SpecialtyUnallocatedCountDto> count(LocalDate from, LocalDate to, LocalDateTime notBefore, String q,
                                                    DayOfWeek dayOfWeek, BuildingScope scope) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", from)
                .addValue("to", to);
        StringBuilder filters = new StringBuilder();
        if (notBefore != null) {
            filters.append(" AND o.fecha + e.hora_inicio >= :notBefore");
            params.addValue("notBefore", notBefore);
        }
        if (dayOfWeek != null) {
            filters.append(" AND coalesce(er.dia_semana, trim(to_char(eu.fecha, 'DAY'))) = :dayOfWeek");
            params.addValue("dayOfWeek", dayOfWeek.name());
        }
        if (q != null && !q.isBlank()) {
            filters.append("""
                     AND (public.unaccent(lower(coalesce(m.nombre, ''))) LIKE public.unaccent(lower(:pattern)) ESCAPE '\\'
                       OR public.unaccent(lower(coalesce(co.codigo_curso, ''))) LIKE public.unaccent(lower(:pattern)) ESCAPE '\\'
                       OR public.unaccent(lower(coalesce(es.nombre, ''))) LIKE public.unaccent(lower(:pattern)) ESCAPE '\\')
                    """);
            params.addValue("pattern", LikePatterns.containing(q.strip()));
        }
        if (!scope.isUnrestricted()) {
            filters.append("""
                     AND EXISTS (SELECT 1 FROM ocurrencia v
                                 LEFT JOIN asignacion_aula av ON av.id_ocurrencia = v.id_ocurrencia
                                 LEFT JOIN aula c ON c.id_aula = coalesce(av.id_aula, v.id_aula_anterior)
                                 WHERE v.id_evento_academico = o.id_evento_academico AND v.fecha = o.fecha
                                   AND v.motivo_liberacion IS DISTINCT FROM 'MIRROR_RETIRED'
                                   AND ((av.id_asignacion IS NULL AND v.estado = 'NEEDS_ROOM')
                                     OR c.id_aula IS NULL
                                     OR c.id_edificio IN (:buildingIds)))
                    """);
            params.addValue("buildingIds", scope.buildingIds().isEmpty() ? List.of(-1L) : scope.buildingIds());
        }
        return jdbc.query("""
                SELECT es.nombre AS especialidad, count(DISTINCT e.id_evento_academico) AS eventos
                FROM ocurrencia o
                JOIN evento_academico e ON e.id_evento_academico = o.id_evento_academico AND e.habilitado_siga
                LEFT JOIN evento_recurrente er ON er.id_evento_academico = e.id_evento_academico
                LEFT JOIN evento_unico eu ON eu.id_evento_academico = e.id_evento_academico
                LEFT JOIN materia m ON m.id_materia = e.id_materia
                LEFT JOIN plan_estudio p ON p.id_plan = m.id_plan
                LEFT JOIN especialidad es ON es.id_especialidad = p.id_especialidad
                LEFT JOIN comision co ON co.id_comision = e.id_comision
                WHERE o.fecha BETWEEN :from AND :to
                  AND (o.estado = 'NEEDS_ROOM' OR o.motivo_liberacion = 'CLASSROOM_DEACTIVATED')
                  AND NOT EXISTS (SELECT 1 FROM asignacion_aula a WHERE a.id_ocurrencia = o.id_ocurrencia)
                  AND NOT EXISTS (SELECT 1 FROM evento_academico_suspendido s
                                  WHERE s.id_evento_academico = o.id_evento_academico AND o.fecha >= s.fecha_baja)
                """ + filters + """
                 GROUP BY es.nombre
                 ORDER BY es.nombre NULLS LAST
                """, params, (rs, i) -> new SpecialtyUnallocatedCountDto(
                        rs.getString("especialidad"), rs.getLong("eventos")));
    }
}
