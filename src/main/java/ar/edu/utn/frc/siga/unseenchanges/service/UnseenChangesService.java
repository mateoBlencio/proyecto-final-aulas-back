package ar.edu.utn.frc.siga.unseenchanges.service;

import ar.edu.utn.frc.siga.unseenchanges.dto.response.UnseenChangesDto;
import ar.edu.utn.frc.siga.unseenchanges.model.UnseenSection;

public interface UnseenChangesService {

    UnseenChangesDto count(String user);

    void markSeen(String user, UnseenSection section);
}
