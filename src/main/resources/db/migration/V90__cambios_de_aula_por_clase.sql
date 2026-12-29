-- Cambios de aula hechos por personas: una fila por operacion, evento y par de aulas. Los cuentan Eventos y el tablero.
-- Sin FK a aula: la fila guarda el aula que se deja, y bloquearla al insertar podria trabar dos reasignaciones cruzadas.
CREATE TABLE cambio_aula (
    id_cambio_aula      bigserial PRIMARY KEY,
    operacion_id        varchar(36)  NOT NULL,
    id_evento_academico bigint       NOT NULL REFERENCES evento_academico (id_evento_academico) ON DELETE CASCADE,
    id_aula_desde       bigint       NOT NULL,
    id_aula_hasta       bigint       NOT NULL,
    usuario             varchar(255) NOT NULL,
    rol_autor           varchar(50)  NOT NULL,
    ocurrido_en         timestamptz  NOT NULL,
    CONSTRAINT uq_cambio_aula UNIQUE (operacion_id, id_evento_academico, id_aula_desde, id_aula_hasta),
    CONSTRAINT chk_cambio_aula_distinta CHECK (id_aula_desde <> id_aula_hasta)
);
CREATE INDEX ix_cambio_aula_evento ON cambio_aula (id_evento_academico);
CREATE INDEX ix_cambio_aula_fecha ON cambio_aula (ocurrido_en);

-- Avance de la reconstruccion desde la auditoria. La hace la aplicacion por lotes despues de arrancar.
-- completo_desde: null si nunca se archivo nada, es decir, si la auditoria en linea tiene toda la historia.
CREATE TABLE cambio_aula_reconstruccion (
    unica          boolean PRIMARY KEY DEFAULT true,
    proxima_rev    integer NOT NULL,
    ultima_rev     integer NOT NULL,
    completo_desde date,
    CONSTRAINT chk_cambio_aula_reconstruccion_unica CHECK (unica)
);

INSERT INTO cambio_aula_reconstruccion (proxima_rev, ultima_rev, completo_desde)
SELECT coalesce((SELECT min(rev) FROM asignacion_aula_aud), 0),
       coalesce((SELECT max(rev) FROM asignacion_aula_aud), -1),
       CASE WHEN EXISTS (SELECT 1 FROM archivo.asignacion_aula_aud)
            THEN (SELECT fecha_revision::date FROM revinfo WHERE rev = (SELECT min(rev) FROM asignacion_aula_aud))
       END;
