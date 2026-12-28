package ar.edu.utn.frc.siga.occupancy.repository;

import ar.edu.utn.frc.siga.occupancy.model.ClassroomCamera;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Set;

public interface ClassroomCameraRepository extends JpaRepository<ClassroomCamera, Long> {

    @Query("select c.classroomId from ClassroomCamera c")
    Set<Long> findAllClassroomIds();
}
