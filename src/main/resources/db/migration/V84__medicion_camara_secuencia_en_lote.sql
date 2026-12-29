-- CameraMeasurement pasa a allocationSize = 50: con IDENTITY Hibernate insertaba las mediciones de a una.
-- No alcanza con el INCREMENT BY de V44: Hibernate no ve las secuencias de columnas IDENTITY al validar el schema.
ALTER TABLE public.medicion_camara ALTER COLUMN id_medicion DROP IDENTITY;

CREATE SEQUENCE public.medicion_camara_id_medicion_seq INCREMENT BY 50 OWNED BY public.medicion_camara.id_medicion;
SELECT setval('public.medicion_camara_id_medicion_seq', max(id_medicion)) FROM public.medicion_camara;

ALTER TABLE public.medicion_camara
    ALTER COLUMN id_medicion SET DEFAULT nextval('public.medicion_camara_id_medicion_seq');
