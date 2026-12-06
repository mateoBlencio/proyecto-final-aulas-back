## Git

- Commits: Conventional Commits en español, mensaje breve; cuerpo solo si hace
  falta y compacto. Commiteás sin pedir permiso en `feature/**` o `hotfix/**`,
  nunca en `develop` ni `main`.
- Sin coautor de Claude ni firma "Generated with Claude Code" en commits y PR.
  `attribution` en `settings.json` ya la apaga.
- `git push` y crear un PR solo con autorización explícita del usuario en ese
  momento. Una autorización no cubre pushes posteriores.

## Modelos y exploración

- La sesión corre en Sonnet con advisor Opus (`model` y `advisorModel` en
  `settings.json`). Si el hook de inicio avisa otra cosa, corregilo.
- Las búsquedas en el código van al agente `siga-kit:explorer` (Haiku, solo
  lectura, devuelve `ruta:línea`), no a lecturas sueltas en el hilo principal.
- Las dudas de negocio van a `siga-kit:business-rules`. La ruta de la KB de
  SIGA llega en el contexto de la sesión.
- Antes de planificar o implementar algo que toque reglas de negocio, estados
  o validaciones, leé `kb/INDEX.md` y abrí solo la fila del módulo afectado
  (reglas, historias, casos de prueba, `wont.md`). Si la KB y el código se
  contradicen, avisá la discrepancia. Si la regla está en "Aspectos sin
  resolver", preguntá. Al cambiar una regla, actualizá la KB en el mismo cambio.

## Migraciones (Flyway)

- Toda migración nueva va en `src/main/resources/db/migration/`, nombre
  `V{n}__descripcion_en_snake_case.sql`, `{n}` siguiente al último existente.
- Una migración ya aplicada (mergeada) no se edita: se agrega una nueva.

## Estilo de comunicación

- Sin emojis, nunca.
- No asumas nada; ante la duda, preguntá.
- Explicaciones simples primero, detalle solo si te lo piden. Pocas
  referencias al código y snippets solo si hacen falta.
- Al evaluar una idea, sin elogios ni cumplidos: directo y objetivo.
- Lo más conciso posible sin perder claridad.

### Prosa sin "AI slop" (planes, PRs, commits, comentarios)

- Voz activa, con sujeto concreto: decí quién hizo qué.
- Sin muletillas de arranque ni cierres grandilocuentes.
- Sin adverbios en "-mente" de relleno, sin guiones largos (—), sin
  contrastes telegrafiados ("no es X, es Y").
- Afirmaciones concretas: nombrá archivos, clases, métodos y números reales.
- Variá el largo de las oraciones; evitá listas de tres ítems por reflejo.

Para textos largos (planes, descripciones de PR, hallazgos) cargá la skill
`antislop:antislop-copywriting`: pesa unos 20K tokens, no la uses en un commit de una línea.


### Verificación real

Un instrumento que no puede fallar certifica cualquier cosa. Antes de dar algo
por terminado:

- No digas que algo "funciona" o "está testeado" sin haber corrido el comando
  en esta sesión.
- Un test que no puede fallar (asserts tautológicos, mocks que no ejercitan el
  comportamiento) no verifica nada: es un hallazgo de revisión.
- Verificá de forma incremental (compilar y testear lo tocado) en vez de
  correr todo al final.

## Entorno de desarrollo

- `dev-snapshot`: Postgres persistente por Docker Compose que importa un dump
  de `dev` y después corre Flyway real. Sirve para probar migraciones contra
  datos reales sin tocar `dev`.
- El sandbox del agente no accede al Docker del host: pedile al usuario que
  levante los contenedores antes de correr contra `dev-local` o `dev-snapshot`.

## Skills y dependencias

- `.claude/dependencies.json` lista skills, agentes, CLIs y plugins que usan
  este archivo, los agentes y los hooks, con el comando de instalación.
- El hook del plugin `siga-kit` verifica ese manifiesto al iniciar la sesión.
  Si falta algo, bloquea el primer prompt. El usuario puede seguir sin eso
  empezando el prompt con `--sin-checks`.
- Si falta una dependencia que la tarea necesita, preguntale al usuario con
  `AskUserQuestion` si continúa sin ella o la instala, mostrando el comando.
  No instales nada sin su ok. Un subagente devuelve la pregunta según su
  sección "Preguntas al usuario".
- Las skills `code-review`, `simplify`, `security-review` y `run` vienen con
  Claude Code y no van en el manifiesto.
- Al agregar una skill, CLI, plugin o servidor MCP que use este repo, sumalo a
  `dependencies.json` en el mismo cambio.
