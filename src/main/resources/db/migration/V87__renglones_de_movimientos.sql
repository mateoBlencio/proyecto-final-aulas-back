-- Un renglon junta las clases de una operacion con la misma materia, dia, horario y aulas. Lo proyecta
-- BuildingActivityRowRepository a partir de actividad_edificio, que sigue siendo el registro inmutable.
CREATE TABLE actividad_edificio_renglon (
    id_renglon            bigserial PRIMARY KEY,
    id_actividad_edificio bigint NOT NULL REFERENCES actividad_edificio (id_actividad_edificio) ON DELETE CASCADE,
    clase                 varchar(500),
    dia_semana            smallint,
    fecha                 date,
    hora_inicio           time,
    hora_fin              time,
    aula_desde            jsonb,
    aula_hasta            jsonb
);
CREATE INDEX ix_actividad_edificio_renglon_actividad ON actividad_edificio_renglon (id_actividad_edificio);

-- vigente es false cuando otro movimiento posterior del edificio volvio a cambiar la misma clase.
CREATE TABLE actividad_edificio_clase (
    id_renglon    bigint  NOT NULL REFERENCES actividad_edificio_renglon (id_renglon) ON DELETE CASCADE,
    id_ocurrencia bigint  NOT NULL,
    fecha         date    NOT NULL,
    vigente       boolean NOT NULL DEFAULT true,
    CONSTRAINT pk_actividad_edificio_clase PRIMARY KEY (id_renglon, id_ocurrencia)
);
CREATE INDEX ix_actividad_edificio_clase_ocurrencia ON actividad_edificio_clase (id_ocurrencia);

CREATE TABLE actividad_edificio_renglon_visto (
    usuario    varchar(255) NOT NULL,
    id_renglon bigint       NOT NULL REFERENCES actividad_edificio_renglon (id_renglon) ON DELETE CASCADE,
    CONSTRAINT pk_actividad_edificio_renglon_visto PRIMARY KEY (usuario, id_renglon)
);

WITH linea AS (
    SELECT a.id_actividad_edificio, (l ->> 'occurrenceId')::bigint AS id_ocurrencia, l ->> 'eventLabel' AS clase,
           (l ->> 'date')::date AS fecha, extract(isodow FROM (l ->> 'date')::date)::smallint AS dia_semana,
           (l ->> 'startTime')::time AS hora_inicio, (l ->> 'endTime')::time AS hora_fin,
           nullif(l -> 'fromClassroom', 'null'::jsonb) AS aula_desde, nullif(l -> 'toClassroom', 'null'::jsonb) AS aula_hasta
    FROM actividad_edificio a CROSS JOIN LATERAL jsonb_array_elements(a.lineas) l
    WHERE l ->> 'date' IS NOT NULL AND l ->> 'occurrenceId' IS NOT NULL
), renglon AS (
    INSERT INTO actividad_edificio_renglon (id_actividad_edificio, clase, dia_semana, hora_inicio, hora_fin, aula_desde, aula_hasta)
    SELECT DISTINCT id_actividad_edificio, clase, dia_semana, hora_inicio, hora_fin, aula_desde, aula_hasta FROM linea
    RETURNING *
)
INSERT INTO actividad_edificio_clase (id_renglon, id_ocurrencia, fecha)
SELECT DISTINCT r.id_renglon, l.id_ocurrencia, l.fecha
FROM linea l JOIN renglon r ON r.id_actividad_edificio = l.id_actividad_edificio
    AND (r.clase, r.dia_semana, r.hora_inicio, r.hora_fin, r.aula_desde, r.aula_hasta)
        IS NOT DISTINCT FROM (l.clase, l.dia_semana, l.hora_inicio, l.hora_fin, l.aula_desde, l.aula_hasta);

INSERT INTO actividad_edificio_renglon (id_actividad_edificio)
SELECT id_actividad_edificio FROM actividad_edificio WHERE tipo = 'ROOM_REQUEST_TAKEN_OVER';

-- Con varias aulas por clase, el renglon sigue vigente si el aula que dio todavia es una de ellas.
UPDATE actividad_edificio_clase c SET vigente = false
FROM actividad_edificio_renglon r JOIN actividad_edificio a ON a.id_actividad_edificio = r.id_actividad_edificio
WHERE r.id_renglon = c.id_renglon
  AND EXISTS (SELECT 1 FROM actividad_edificio_clase c2
              JOIN actividad_edificio_renglon r2 ON r2.id_renglon = c2.id_renglon
              JOIN actividad_edificio a2 ON a2.id_actividad_edificio = r2.id_actividad_edificio
              WHERE c2.id_ocurrencia = c.id_ocurrencia AND a2.id_edificio = a.id_edificio
                AND (a2.ocurrido_en, a2.id_actividad_edificio) > (a.ocurrido_en, a.id_actividad_edificio)
                AND (r2.aula_hasta IS NOT DISTINCT FROM r.aula_hasta
                     OR NOT EXISTS (SELECT 1 FROM asignacion_aula x WHERE x.id_ocurrencia = c.id_ocurrencia
                                    AND x.id_aula = (r.aula_hasta ->> 'id')::bigint)));

-- La marca anterior se conserva; para quien nunca marco, todo lo anterior a esta version cuenta como visto.
INSERT INTO actividad_edificio_visto (usuario, id_ultima_actividad)
SELECT u.correo, coalesce((SELECT max(id_actividad_edificio) FROM actividad_edificio), 0) FROM usuario u
ON CONFLICT (usuario) DO NOTHING;
