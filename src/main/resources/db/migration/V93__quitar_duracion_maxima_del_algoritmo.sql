-- Sin efecto: cada corrida del optimizador ya lleva su propio límite de tiempo.
DELETE FROM configuracion WHERE clave = 'optimizer.solverSecondsSpentLimit';
