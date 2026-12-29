ALTER TABLE usuario
    ADD COLUMN avatar_estilo varchar(30),
    ADD COLUMN avatar_semilla varchar(64),
    ADD CONSTRAINT chk_usuario_avatar_completo CHECK ((avatar_estilo IS NULL) = (avatar_semilla IS NULL)),
    ADD CONSTRAINT chk_usuario_avatar_o_foto CHECK (avatar_estilo IS NULL OR foto_actualizada_en IS NULL);

ALTER TABLE usuario_aud
    ADD COLUMN avatar_estilo varchar(30),
    ADD COLUMN avatar_semilla varchar(64);
