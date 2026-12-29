CREATE TABLE solicitud_item_visto (
    usuario  varchar(255) NOT NULL,
    id_item  bigint       NOT NULL REFERENCES solicitud_aula_item (id_item) ON DELETE CASCADE,
    visto_en timestamptz  NOT NULL,
    CONSTRAINT pk_solicitud_item_visto PRIMARY KEY (usuario, id_item)
);
CREATE INDEX ix_solicitud_item_visto_item ON solicitud_item_visto (id_item);

-- Lo que llego antes del despliegue cuenta como visto para todos.
CREATE TABLE solicitud_item_visto_inicio (
    unica boolean PRIMARY KEY DEFAULT true,
    desde timestamptz NOT NULL,
    CONSTRAINT chk_solicitud_item_visto_inicio_unica CHECK (unica)
);
INSERT INTO solicitud_item_visto_inicio (desde) VALUES (now());
