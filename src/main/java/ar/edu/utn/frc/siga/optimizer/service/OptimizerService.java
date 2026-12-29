package ar.edu.utn.frc.siga.optimizer.service;

import ar.edu.utn.frc.siga.optimizer.model.OptimizerOccupancy;
import ar.edu.utn.frc.siga.optimizer.model.OptimizerEvent;
import ar.edu.utn.frc.siga.optimizer.model.OptimizationResult;
import ar.edu.utn.frc.siga.optimizer.model.OptimizerRoom;
import org.springframework.modulith.NamedInterface;

import java.util.List;

@NamedInterface("api")
public interface OptimizerService {

    OptimizationResult optimize(List<OptimizerEvent> events, List<OptimizerRoom> classrooms,
                          List<OptimizerOccupancy> occupancy, int timeLimitSeconds);

    /**
     * Up to {@code limit} alternatives, best first. Each one lists the room of every event in the given order,
     * without the events that got none, and no room appears in two alternatives.
     */
    List<List<Long>> suggest(List<OptimizerEvent> events, List<OptimizerRoom> classrooms,
                             List<OptimizerOccupancy> occupancy, int limit, int timeLimitSeconds);
}
