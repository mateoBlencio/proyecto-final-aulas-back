ALTER TABLE medicion_camara
    ADD COLUMN fin_tramo    timestamp with time zone,
    ADD COLUMN intentos     smallint NOT NULL DEFAULT 0,
    ADD COLUMN estimado     double precision,
    ADD COLUMN muestras_ok  smallint,
    ADD COLUMN modelo       varchar(100),
    ADD COLUMN motivo_fallo varchar(30);

-- Misma división entera que el calculador: floor(i * L / K). La ventana de un solo punto vence en ventana_fin.
UPDATE medicion_camara
SET fin_tramo = CASE
    WHEN ventana_fin > ventana_inicio THEN ventana_inicio + make_interval(mins =>
        (tramo * (EXTRACT(EPOCH FROM ventana_fin - ventana_inicio) / 60)::int) / cantidad_tramos)
    ELSE ventana_fin
END;

ALTER TABLE medicion_camara ALTER COLUMN fin_tramo SET NOT NULL;

DROP INDEX uq_medicion_camara_pendiente;
CREATE UNIQUE INDEX uq_medicion_camara_tramo ON medicion_camara (id_ocurrencia, id_aula, tramo) WHERE estado <> 'DISCARDED';

DROP INDEX idx_medicion_camara_ocurrencia;
CREATE INDEX idx_medicion_camara_ocurrencia ON medicion_camara (id_ocurrencia) WHERE estado <> 'DISCARDED';

CREATE INDEX idx_medicion_camara_en_curso ON medicion_camara (tomada_en) WHERE estado = 'IN_PROGRESS';
