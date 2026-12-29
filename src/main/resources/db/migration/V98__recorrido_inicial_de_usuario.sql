ALTER TABLE usuario ADD COLUMN recorrido_visto_en timestamp;

UPDATE usuario SET recorrido_visto_en = CURRENT_TIMESTAMP;
