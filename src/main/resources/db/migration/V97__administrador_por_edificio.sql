ALTER TABLE usuario_rol DROP CONSTRAINT chk_usuario_rol_alcance_por_rol;

ALTER TABLE usuario_rol ADD CONSTRAINT chk_usuario_rol_alcance_por_rol
    CHECK (rol <> 'AUXILIAR_AULICO' OR tipo_alcance = 'BUILDING');
