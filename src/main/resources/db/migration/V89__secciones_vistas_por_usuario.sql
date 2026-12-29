-- Marca por usuario y sección: última revisión de auditoría que existía cuando la abrió.
CREATE TABLE seccion_vista (
    usuario            varchar(255) NOT NULL,
    seccion            varchar(20)  NOT NULL,
    id_ultima_revision integer      NOT NULL,
    CONSTRAINT pk_seccion_vista PRIMARY KEY (usuario, seccion),
    CONSTRAINT chk_seccion_vista_seccion CHECK (seccion IN ('ALLOCATIONS', 'EVENTS'))
);

-- Punto de partida de quien nunca abrió una sección: lo anterior al despliegue no cuenta como cambio sin ver.
CREATE TABLE seccion_vista_inicio (
    unica       boolean PRIMARY KEY DEFAULT true,
    id_revision integer NOT NULL,
    CONSTRAINT chk_seccion_vista_inicio_unica CHECK (unica)
);

INSERT INTO seccion_vista_inicio (id_revision) SELECT coalesce(max(rev), 0) FROM revinfo;
