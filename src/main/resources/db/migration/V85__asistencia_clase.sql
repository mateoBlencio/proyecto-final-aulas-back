-- id_ocurrencia_clase sin FK, por el mismo motivo que medicion_camara (V81).
CREATE SEQUENCE asistencia_clase_id_asistencia_seq INCREMENT BY 50;

CREATE TABLE asistencia_clase (
    id_asistencia           bigint       NOT NULL DEFAULT nextval('asistencia_clase_id_asistencia_seq') PRIMARY KEY,
    id_ocurrencia_clase     bigint       NOT NULL,
    fecha                   date         NOT NULL,
    valor                   integer,
    mediciones_validas      smallint     NOT NULL,
    mediciones_planificadas smallint     NOT NULL,
    parcial                 boolean      NOT NULL,
    cerrada_en              timestamp with time zone NOT NULL,
    creado_en               timestamp(6) NOT NULL,
    actualizado_en          timestamp(6) NOT NULL,
    CONSTRAINT uq_asistencia_clase_ocurrencia UNIQUE (id_ocurrencia_clase),
    CONSTRAINT ck_asistencia_clase_valor CHECK ((valor IS NULL) = (mediciones_validas = 0)),
    CONSTRAINT ck_asistencia_clase_parcial CHECK (valor IS NOT NULL OR NOT parcial)
);

ALTER SEQUENCE asistencia_clase_id_asistencia_seq OWNED BY asistencia_clase.id_asistencia;

ALTER TABLE medicion_camara ADD COLUMN cerrada_en timestamp with time zone;

CREATE INDEX idx_medicion_camara_clase ON medicion_camara (id_ocurrencia_clase);
CREATE INDEX idx_medicion_camara_sin_cerrar ON medicion_camara (id_ocurrencia_clase)
    WHERE cerrada_en IS NULL AND estado <> 'DISCARDED';
