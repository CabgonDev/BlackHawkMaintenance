# Integración de versiones de contenido OTA

Proyecto real: `C:\Users\t-he-\AndroidStudioProjects\BlackHawkMaintenance`. Fecha de sesión: 8 de diciembre de 2026. Se preservan los cambios de IADS/RPSTL/títulos y la corrección del visor SIKORSKY confirmada por el usuario.

## Respaldo

`C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\pre-content-release-ota-20261208-163713\proyecto-antes.tar.gz`

SHA-256: `2E7D9441145743345D94C199876FB05D1150D66462374FF01C3BF203D459DA2B`. Se verificaron entradas del visor, índice IADS, funciones y Gradle. También se conserva `production-before.apk`, junto al estado Git anterior y patch de archivos rastreados. La carpeta de respaldo no se usa para compilar ni editar fuentes.

## Comportamiento

- La versión Android 5101 / `5.10.1 (Hawk)` incorpora un canal opcional `contentReleases` por paquete, sin alterar los canales legacy.
- Un único snapshot coordina catálogo, PDFs, Consultas y Números de parte. Sólo se activa después de validar el conjunto; falla/cancelación preservan el anterior.
- La oferta consulta metadata de Firestore; el consentimiento precede a las descargas Storage. Se rechaza un presupuesto publicado insuficiente y se detiene la transferencia al pasar a datos móviles sin permiso.
- La misma revisión instalada puede reparar un PDF o manifiesto dañado sin perder la protección de versión y SHA.
- Manuales se ofrece también para IADS, carga en IO y filtra por título/ruta. Los títulos dinámicos funcionan en ambos paquetes, incluidos resultados de partes y visor.
- La activación ocurre en Startup antes de MainActivity. No se instala una revisión mientras se navega por resultados o PDFs.
- El publicador `tools/content_release.py` construye snapshots completos, conserva IDs/rutas lógicas y genera índices a partir de PDFs/fuentes aprobadas. Watch detecta cambios, conserva previews y reintenta fallos transitorios. No se presume OCR ni extracción universal de cualquier tabla de repuestos.

## Validación

Evidencias: `app/build/audit-content-ota/`.

- `android-dev-validation-3.log`: compilación dev y androidTest aprobada; 155 pruebas JVM sin fallos ni errores.
- `instrumentation-emulator-final.log`: 37 pruebas instrumentadas aprobadas en API 28, 65.193 segundos.
- `instrumentation-physical-integrity.log`: las mismas 37 pruebas instrumentadas aprobadas en el Xiaomi físico API 36, 39.939 segundos.
- Las instrumentadas instalan los bundles generados por el publicador Python y buscan `NEWVALVE` / `PN-1234` en página 2 mediante los lectores Android reales de ambos paquetes. También cubren listado/filtro IADS, ruta lógica al abrir, títulos, conservación de v21 si falla v22, reparación de PDF/manifiesto, rechazo de downgrade/cambio de SHA, presupuesto y validación de página.
- Las pruebas del visor comprueban píxeles del `PdfView`, la página solicitada, recreación y cierres/reaperturas. La prueba de lista registra el intent; no evita la autenticación de `PdfViewerActivity`.
- La regresión adicional altera un PDF y `query.db` conservando tamaño y `mtime`. El caché incorpora inode, `ctime`, `mtime` en nanosegundos y tamaño con `Os.stat`, para pedir y activar la reparación OTA de la misma versión.
- `python-real-corpus-final.log`: 41 pruebas Python aprobadas sin omisiones, con `IADS_SOURCE_ROOT` apuntando al corpus local real. Incluye fixtures posicionados RPSTL y validación de publicación; no contiene operaciones remotas de producción.
- Revisión independiente cruzada de cliente/publicador: los bloqueos detectados de coherencia, reparación, nombres IADS, red y watcher se corrigieron antes de validar. No quedan bloqueos estáticos reportados.
- Lint final: 0 errores y 610 advertencias.
- APK producción firmado: SHA-256 `42edbe760dddd8802890c23b84a83e15bb2bf8f0b76455b5907e10153a1d5852`, certificado SHA-256 `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`, verificado con APK Signature Scheme v2.
- La APK instalada en el Xiaomi se extrajo y coincide byte a byte con la compilada. La aplicación inicia en `StartupActivity` y continúa a `LoginActivity`, conservando el flujo legítimo de autenticación.

## Operación y límites

La automatización de publicación funciona con `watch` ejecutándose sobre el catálogo editorial aprobado. No se desplegó un servicio cloud permanente ni se activó un nuevo puntero en Firebase durante estas pruebas. Agregar un PDF por sí solo a Storage no genera índices: debe pasar por el publicador. Instrucciones y contrato en `docs/ota/content-releases.md`.

La lectura final de un manual real en producción exige la sesión legítima del usuario. Los snapshots anteriores se conservan; esta entrega no borra automáticamente objetos históricos o archivos de caché por hash. No se desplegó un puntero nuevo en Firebase porque no se recibió un paquete editorial nuevo aprobado.
