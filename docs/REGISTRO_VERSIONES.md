# Registro de versiones y cambios

Cada fila enlaza la revisión del código y la revisión anterior que sirve de referencia para revertir. Las fechas corresponden al registro en Ciudad de México. Los identificadores completos están en los enlaces. La rama de esta entrega es `chore/compose-phase-0`.

| Versión | Código Android | Fecha | Tipo | Cambio | Commit del cambio | Punto de reversión |
| --- | ---: | --- | --- | --- | --- | --- |
| `6.11.7` | `6117` | 2026-12-20 | Patch | Se reemplaza `apply(from = ...)` por el plugin precompilado `blackhawk.entregas` en `buildSrc`. Se corrige la carga de iconos Compose para lint, se elimina una expresión no usada y se ajusta el límite de Metaspace. Verificación de plugin, Configuration Cache, lint sin incidencias, 180 pruebas unitarias por variante y 31 instrumentadas aprobadas. | [`a3196191bcef`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/a3196191bcefa6214e86f78207ce3b6224f51dde) | [`c1f5a6fd5cb6`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/c1f5a6fd5cb6ccbff900d820d89403834f452729) |
| `6.11.6` | `6116` | 2026-12-20 | Patch | Se verifican los incrementos de versión, el registro y la publicación en Git. La corrección del aviso de IADS ya forma parte de la base 6.11.5. | [`e35c2eeb6ee9`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/e35c2eeb6ee926d8162bb8a70c5cf59e3d2e1f40) | [`92ab7659db59`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/92ab7659db597ee639ea4df0d12563af3e68e564) |
| `6.11.5` | `6115` | 2026-12-20 | Documentación | Checklist de Compose y reglas de publicación. Base completa para revertir 6.11.6. | [`92ab7659db59`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/92ab7659db597ee639ea4df0d12563af3e68e564) | [`be699cbaf012`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/be699cbaf01278df20a706e691a0c86c23e1065e) |
| `6.11.5` | `6115` | 2026-12-20 | Herramientas | Asistente de versiones, firma y publicación OTA. | [`be699cbaf012`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/be699cbaf01278df20a706e691a0c86c23e1065e) | [`76dcef5b7b88`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/76dcef5b7b880a1f025455b586a87ce687684833) |
| `6.11.5` | `6115` | 2026-12-20 | Servicios | Notificaciones y restablecimiento de la vinculación del dispositivo con sus pruebas. | [`76dcef5b7b88`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/76dcef5b7b880a1f025455b586a87ce687684833) | [`1a394e7e82f4`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/1a394e7e82f447590dd1d04b3d48808647af3577) |
| `6.11.5` | `6115` | 2026-12-20 | Android | Arranque, inicio de sesión, galería, árbol de manuales y comprobación del índice y los PDF antes de solicitar la descarga de IADS. | [`1a394e7e82f4`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/1a394e7e82f447590dd1d04b3d48808647af3577) | [`9accefb7605d`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/9accefb7605ddac3fff9a7b5cacedd7f6f40f2e2) |
| `6.00.0` | `6000` | 2026-12-20 | Compose | MIG-01 y MIG-02. Filas y tarjetas de «Acerca de» sobre la versión de la rama antes de integrar 6.11.5. | [`9accefb7605d`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/9accefb7605ddac3fff9a7b5cacedd7f6f40f2e2) | [`270ff78457e0`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/270ff78457e0c621a3c02b91b7e1cef6cd0db401) |

El historial anterior se recuperó de los commits disponibles. La versión de cada fila corresponde a `app/version.properties` en esa revisión. El registro documenta el código en Git. La firma, la distribución de APK y el despliegue de servicios tienen verificaciones independientes.

## Verificación de 6.11.6

- `devDebug` y `stagingDebug` compilaron junto con sus APK de instrumentación. Se comprobaron `6.11.6-dev` y `6.11.6-staging`, ambas con código `6116`.
- Pasaron 180 pruebas unitarias por variante sin omisiones. También pasaron 31 pruebas instrumentadas de `devDebug` en Pixel 9 con API 28, sin omisiones. Cubrieron arranque, catálogo IADS, instalación y reparación de contenido, filas, tarjetas y el fragmento «Acerca de».
- `:app:verificarVersionado` cubre patch, minor, major, clasificación inválida y versiones de partida ausentes o repetidas. Al reintentar con `6.11.5`, la tarea conservó `6.11.6` y `6116`.

## Cómo registrar y revertir

1. Antes de cambiar la versión, comunica el alcance, la clasificación, la rama y la base de reversión. Ejecuta `:app:prepararVersion` con `-PbhmDesde=<versión actual>` y `-PbhmCambio=patch|minor|major`. Compila y prueba en la siguiente ejecución de Gradle.
2. Crea el commit del cambio. Añade la fila más reciente arriba con su SHA completo en el enlace y el de su padre. Registra la evidencia de pruebas. Guarda el registro en un segundo commit documental para que el identificador del primero sea estable.
3. Comunica la versión y los resultados antes del envío. Ejecuta `:app:publicarCambioGit` con `-PbhmGitCommit=<SHA completo del commit documental>`. La tarea comprueba el registro y contrasta el SHA enviado con la rama remota. Un reintento conserva la versión. Sigue las [reglas de cierre](../AGENTS.md#cierre-de-cada-cambio-en-git).
4. Para deshacer un cambio compartido, revisa el diff y sus dependencias. Usa `git revert <SHA del cambio>` en una rama de corrección. Si reviertes varios cambios, procede del más reciente al más antiguo. Conserva el registro histórico y asigna a la corrección una versión y un código Android superiores a los ya entregados. Verifica, registra y publica la corrección.
