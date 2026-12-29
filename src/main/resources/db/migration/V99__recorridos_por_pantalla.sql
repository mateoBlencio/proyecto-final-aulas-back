CREATE TABLE usuario_recorrido (
    id_usuario bigint NOT NULL,
    seccion varchar(30) NOT NULL,
    visto_en timestamp NOT NULL,
    CONSTRAINT pk_usuario_recorrido PRIMARY KEY (id_usuario, seccion),
    CONSTRAINT fk_usuario_recorrido_usuario FOREIGN KEY (id_usuario) REFERENCES usuario (id_usuario) ON DELETE CASCADE
);

INSERT INTO usuario_recorrido (id_usuario, seccion, visto_en)
SELECT u.id_usuario, s.seccion, u.recorrido_visto_en
FROM usuario u
CROSS JOIN (VALUES ('MENU'), ('DASHBOARD'), ('ALLOCATIONS'), ('EVENTS'), ('ROOM_REQUESTS'), ('MOVEMENTS'),
                   ('ACADEMIC'), ('USERS'), ('AUDIT'), ('SETTINGS')) AS s (seccion)
WHERE u.recorrido_visto_en IS NOT NULL;

ALTER TABLE usuario DROP COLUMN recorrido_visto_en;
