ALTER TABLE notificacion ADD COLUMN en_respuesta_a text;
CREATE INDEX idx_notificacion_plantilla_creado ON notificacion (plantilla, creado_en DESC);
