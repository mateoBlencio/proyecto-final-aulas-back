package ar.edu.utn.frc.siga.auth.repository;

import ar.edu.utn.frc.siga.auth.model.TourSection;
import ar.edu.utn.frc.siga.auth.model.TourView;
import java.time.Instant;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TourViewRepository extends JpaRepository<TourView, TourView.Key> {

    @Query("select view.section from TourView view where view.userId = :userId")
    Set<TourSection> findSeenSections(@Param("userId") Long userId);

    @Modifying
    @Query(value = """
            insert into usuario_recorrido (id_usuario, seccion, visto_en) values (:userId, :section, :seenAt)
            on conflict do nothing
            """, nativeQuery = true)
    void markSeen(@Param("userId") Long userId, @Param("section") String section, @Param("seenAt") Instant seenAt);

    @Modifying
    @Query("delete from TourView view where view.userId = :userId")
    void deleteByUserId(@Param("userId") Long userId);
}
