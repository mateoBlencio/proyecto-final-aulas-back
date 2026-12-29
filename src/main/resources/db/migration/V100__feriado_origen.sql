ALTER TABLE feriado ADD COLUMN origen varchar(20) NOT NULL DEFAULT 'SYSACAD';
ALTER TABLE feriado ADD CONSTRAINT ck_feriado_origen CHECK (origen IN ('SYSACAD', 'MANUAL'));
ALTER TABLE feriado ALTER COLUMN sincronizado_en DROP NOT NULL;
ALTER TABLE feriado_aud ADD COLUMN origen varchar(20);
