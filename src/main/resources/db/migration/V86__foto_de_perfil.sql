CREATE TABLE usuario_foto (
    id_usuario     bigint PRIMARY KEY REFERENCES usuario (id_usuario) ON DELETE CASCADE,
    contenido      bytea       NOT NULL,
    content_type   varchar(50) NOT NULL,
    actualizado_en timestamptz NOT NULL
);

ALTER TABLE usuario ADD COLUMN foto_actualizada_en timestamptz;
ALTER TABLE usuario_aud ADD COLUMN foto_actualizada_en timestamptz;
