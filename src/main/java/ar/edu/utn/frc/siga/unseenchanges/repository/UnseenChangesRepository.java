package ar.edu.utn.frc.siga.unseenchanges.repository;

import ar.edu.utn.frc.siga.common.security.BuildingScope;
import ar.edu.utn.frc.siga.unseenchanges.model.UnseenSection;
import java.util.List;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class UnseenChangesRepository {

    private static final int MAX_COUNT = 100;

    private static final String EVENTS_WITH_ROOM_CHANGES = """
            SELECT o.id_evento_academico
            FROM asignacion_aula_aud a
            JOIN revinfo r ON r.rev = a.rev
            LEFT JOIN LATERAL (SELECT p.id_aula FROM asignacion_aula_aud p
                               WHERE p.id_asignacion = a.id_asignacion AND p.rev < a.rev
                               ORDER BY p.rev DESC LIMIT 1) previa ON a.revtype = 1
            JOIN ocurrencia o ON o.id_ocurrencia = a.id_ocurrencia
            WHERE a.rev > :lastSeen
              AND r.usuario IS DISTINCT FROM :user
              AND (a.revtype <> 1 OR a.id_aula IS DISTINCT FROM previa.id_aula)
              AND (:unrestricted OR EXISTS (SELECT 1 FROM aula c
                                            WHERE c.id_aula IN (a.id_aula, previa.id_aula)
                                              AND c.id_edificio IN (:buildingIds)))
            """;

    private static final String MODIFIED_EVENTS = modifiedEventsFrom("evento_academico_aud");
    private static final String EVENTS_WITH_MODIFIED_DATES = modifiedEventsFrom("ocurrencia_aud");

    private static String modifiedEventsFrom(String auditTable) {
        return "SELECT m.id_evento_academico FROM " + auditTable + """
             m
            JOIN revinfo r ON r.rev = m.rev
            WHERE m.rev > :lastSeen
              AND r.usuario IS DISTINCT FROM :user
              AND (:unrestricted OR EXISTS (SELECT 1 FROM ocurrencia o
                                            JOIN asignacion_aula a ON a.id_ocurrencia = o.id_ocurrencia
                                            JOIN aula c ON c.id_aula = a.id_aula
                                            WHERE o.id_evento_academico = m.id_evento_academico
                                              AND c.id_edificio IN (:buildingIds)))
            """;
    }

    private final NamedParameterJdbcTemplate jdbc;

    public int findLastSeenRevision(String user, UnseenSection section) {
        Integer revision = jdbc.queryForObject("""
                SELECT coalesce(
                    (SELECT id_ultima_revision FROM seccion_vista WHERE usuario = :user AND seccion = :section),
                    greatest((SELECT id_revision FROM seccion_vista_inicio),
                             (SELECT min(ua.rev) FROM usuario u JOIN usuario_aud ua ON ua.id_usuario = u.id_usuario
                              WHERE u.correo = :user)))
                """, sectionParams(user, section), Integer.class);
        return revision == null ? 0 : revision;
    }

    public void markSeen(String user, UnseenSection section) {
        jdbc.update("""
                INSERT INTO seccion_vista (usuario, seccion, id_ultima_revision)
                SELECT :user, :section, coalesce(max(rev), 0) FROM revinfo
                ON CONFLICT (usuario, seccion) DO UPDATE SET id_ultima_revision =
                    greatest(seccion_vista.id_ultima_revision, excluded.id_ultima_revision)
                """, sectionParams(user, section));
    }

    public int countEventsWithRoomChanges(String user, int lastSeen, BuildingScope scope) {
        return countVisibleEvents(List.of(EVENTS_WITH_ROOM_CHANGES), user, lastSeen, scope);
    }

    public int countChangedEvents(String user, int lastSeen, BuildingScope scope) {
        return countVisibleEvents(
                List.of(MODIFIED_EVENTS, EVENTS_WITH_MODIFIED_DATES, EVENTS_WITH_ROOM_CHANGES), user, lastSeen, scope);
    }

    private int countVisibleEvents(List<String> sources, String user, int lastSeen, BuildingScope scope) {
        String changedEvents = sources.stream()
                .map(UnseenChangesRepository::firstVisibleEvents)
                .collect(Collectors.joining(" UNION "));
        Integer count = jdbc.queryForObject("SELECT least(count(*), :maxCount) FROM (" + changedEvents + ") eventos", new MapSqlParameterSource()
                .addValue("user", user)
                .addValue("lastSeen", lastSeen)
                .addValue("unrestricted", scope.isUnrestricted())
                .addValue("buildingIds", scope.isUnrestricted() ? List.of(-1L) : scope.buildingIds())
                .addValue("maxCount", MAX_COUNT), Integer.class);
        return count == null ? 0 : count;
    }

    private static String firstVisibleEvents(String changes) {
        return """
                (SELECT DISTINCT e.id_evento_academico
                 FROM (""" + changes + """
                ) cambios
                 JOIN evento_academico e ON e.id_evento_academico = cambios.id_evento_academico
                 WHERE e.habilitado_siga
                 LIMIT :maxCount)
                """;
    }

    private static MapSqlParameterSource sectionParams(String user, UnseenSection section) {
        return new MapSqlParameterSource().addValue("user", user).addValue("section", section.name());
    }
}
