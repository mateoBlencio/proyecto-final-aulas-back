package ar.edu.utn.frc.siga.ingest.service;

import ar.edu.utn.frc.siga.ingest.dto.ImportPreviewDto;
import ar.edu.utn.frc.siga.ingest.dto.IngestResultDto;
import org.springframework.web.multipart.MultipartFile;

public interface IngestService {

    /** La misma revisión que hace la importación, sin guardar nada. */
    ImportPreviewDto preview(MultipartFile file);

    /** Importa las filas válidas e informa las otras. */
    IngestResultDto ingestFile(MultipartFile file);
}
