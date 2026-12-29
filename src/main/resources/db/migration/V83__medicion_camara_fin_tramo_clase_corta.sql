-- V82 cerró en ventana_fin el tramo de las clases cortas (ventana de un solo punto); el calculador lo cierra al
-- fin de la clase. Sin esto, esas filas pendientes vencen en el mismo instante en que tocan.
UPDATE medicion_camara m
SET fin_tramo = ((o.fecha + e.hora_inicio) AT TIME ZONE 'America/Argentina/Buenos_Aires')
                + make_interval(mins => e.duracion_minutos)
FROM ocurrencia o
JOIN evento_academico e ON e.id_evento_academico = o.id_evento_academico
WHERE m.id_ocurrencia = o.id_ocurrencia
  AND m.estado = 'PENDING'
  AND m.ventana_inicio = m.ventana_fin;
