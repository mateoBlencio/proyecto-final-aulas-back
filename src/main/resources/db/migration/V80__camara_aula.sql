CREATE TABLE aula_camara (
    id_aula             bigint PRIMARY KEY REFERENCES aula (id_aula),
    url_cifrada         text         NOT NULL,
    url_enmascarada     text         NOT NULL,
    conexion_verificada boolean      NOT NULL,
    url_actualizada_en  timestamp(6) NOT NULL,
    version             bigint       NOT NULL,
    creado_en           timestamp(6) NOT NULL,
    actualizado_en      timestamp(6) NOT NULL
);

CREATE TABLE aula_camara_aud (
    id_aula             bigint  NOT NULL,
    rev                 integer NOT NULL REFERENCES revinfo (rev),
    revtype             smallint,
    conexion_verificada boolean,
    url_actualizada_en  timestamp(6),
    PRIMARY KEY (id_aula, rev)
);

CREATE INDEX idx_aula_camara_aud_rev ON aula_camara_aud (rev);
