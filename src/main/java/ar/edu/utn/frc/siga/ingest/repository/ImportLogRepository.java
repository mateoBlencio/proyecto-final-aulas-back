package ar.edu.utn.frc.siga.ingest.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class ImportLogRepository {

    private final JdbcTemplate jdbc;

    public void save(int events) {
        jdbc.update("INSERT INTO importacion_planilla (eventos) VALUES (?)", events);
    }
}
