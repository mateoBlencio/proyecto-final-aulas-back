package ar.edu.utn.frc.siga.occupancy.repository;

import ar.edu.utn.frc.siga.occupancy.model.ClassroomCamera;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ClassroomCameraRepository extends JpaRepository<ClassroomCamera, Long> {}
