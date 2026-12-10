# Apertura de PDFs SIKORSKY

Fecha: 8 de diciembre de 2026. Proyecto: `C:\Users\t-he-\AndroidStudioProjects\BlackHawkMaintenance`. Se conservan los cambios IADS/RPSTL/títulos ya instalados en esta sesión.

## Incidente observado

La búsqueda SIKORSKY encontraba referencias, pero el visor no terminaba de abrir sus PDFs. La reproducción física desde Manuales abrió `Capitulo 1.pdf`, sin subtítulo de página/total ni contenido cargado. Los archivos ya habían pasado la recuperación de caché; la capa «Buscando coincidencia» se activa después de obtener el archivo.

El registro de servicios del teléfono mostró `PdfDocumentServiceImpl` pendiente, proceso aislado terminado y conexiones sin binder. AndroidX PDF `1.0.0-beta01` espera el callback de conexión sin límite y no libera el registro cuando la carga se cancela antes de conectar. La reproducción aislada confirmó tres fallos: cancelación sin `unbindService`, rechazo de conexión que sigue esperando y binding nulo que tampoco termina.

Estos datos identifican un defecto real del ciclo de vida del servicio PDF. No demuestran qué acción inicial del usuario lo desencadenó ni que la integración IADS fuera su causa. Ambos paquetes usan el mismo visor.

## Corrección

`ReliablePdfLoader` conserva el visor y renderizador AndroidX existentes. Asigna una propiedad de los registros del servicio y del descriptor a cada apertura, los libera al cancelar, fallar o cerrar y rechaza conexiones denegadas/nulas. La espera inicial de conexión tiene un límite de 30 segundos con error controlado; la cancelación por destrucción de pantalla sigue propagándose.

El cargador conserva `EditablePdfDocument` al envolver el documento, porque la restauración de AndroidX comprueba esa interfaz. Usa contexto de aplicación y un dispatcher IO serializado, sin conservar Activities ni crear ejecutores persistentes.

La primera ejecución física detectó además una carrera en la prueba de cierre/reapertura rápida: AndroidX ejecuta `PageBitmapSource.close()` en una coroutine independiente y puede intentar reconectar después de cerrar el documento. El contexto cerrado debe lanzar `CancellationException`, con la misma semántica que `PdfDocument.DocumentClosedException`, para cancelar esa limpieza tardía. Un `IOException` en ese punto cerraba el proceso. Evidencia roja preservada en `instrumentation-physical-close-race-red.log`; la versión de producción aún no se había instalado.

`PdfViewerModelFactory` concentra la adaptación necesaria al ViewModel protegido de AndroidX beta01, cuyo factory predeterminado fija el cargador original. La versión de AndroidX se mantiene fijada; no se reemplazan índices, PDFs, cachés ni reglas de Firebase.

Se descartó la preparación anterior que mantenía una sesión de inicialización del servicio: por sí sola no corregía la limpieza de conexiones pendientes.

## Respaldo

`C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\pre-sikorsky-pdf-service-20261208-150613\proyecto-antes.tar.gz`

SHA-256 verificado: `BB9078668CA6168B8199B29A2DC9786C7E6AC7677917D999B1176469045A91E4`.

Los cambios fuente se realizan directamente en el proyecto real. Se preservan los archivos ajenos y los cambios de IADS previos.

## Validación

Evidencia en `app/build/audit-sikorsky-open/`.

- Fase roja contra `SandboxedPdfLoader`: tres pruebas instrumentadas fallan por falta de liberación o espera indefinida, registradas en `binding-red.log`.
- `testDevDebugUnitTest`: 144 pruebas, cero fallos/errores.
- El código final aprobó 22 pruebas instrumentadas en emulador API 28 (`instrumentation-emulator-final.log`, 60.186 s) y otras 22 en el Xiaomi físico API 36 (`instrumentation-physical-final.log`, 37.396 s). Incluyen cuatro casos de conexión/cancelación, tres de renderizado/ciclo de vida y 15 regresiones de índices/resultados IADS.
- El renderizado se comprueba con píxeles de un marcador único por documento/página en el `PdfView` real. Las pruebas alternan nombres SIKORSKY e IADS, recrean la Activity y cierran/reabren diez veces antes de validar una apertura final. Los PDFs son fixtures de tres páginas; esta prueba no sustituye la apertura de los manuales descargados de producción.
- `assembleDevDebug`, `assembleDevDebugAndroidTest`, `assembleProdRelease` y `lintDevDebug`: `BUILD SUCCESSFUL` con el código final (`android-validation-close-race.log`). Lint informa cero errores y 608 advertencias en el proyecto; ninguna señala los cinco archivos nuevos del cargador/factory y sus pruebas/host.
- Revisión estática independiente del cargador, factory e integración: sin bloqueos nuevos en apertura inicial, cancelación o recreación.
- El usuario aceptó la instalación USB después del rechazo inicial `INSTALL_FAILED_USER_RESTRICTED`. Antes de la ejecución física final se recuperó el APK dev instalado y se comparó su SHA-256 con el recién compilado: `3dc4242b8cae018296f684aaec5e4d2ae7ce108c3990443039e6749fe0673462`. Una repetición intermedia tomó el APK previo mientras Gradle compilaba y no cuenta como evidencia del ajuste final.

## APK de producción

`app/build/outputs/apk/prod/release/app-prod-release.apk`, 93,516,866 bytes, paquete `com.cabgon.blackhawk`, versión 5100 / `5.10.0 (Hawk)`.

SHA-256 final: `e56d78165e832a380096f0dfb939fc2581d77c60b07092f9abfc8e3bdb441d38`.

Certificado verificado: `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`. No es depurable ni incluye la Activity de pruebas. El índice IADS conserva SHA-256 `4785e29d31ec1237307838e0276776ad92ee61bdd8caefdb59af92bbc39f9236`.

Se conserva el APK anterior del dispositivo en el respaldo (`device-before/production-base.apk`, SHA-256 `fba71ccd77904d572765bcee6df6ff4dcb4cf738a0a9e7d2aa6f72e2615abe43`).

Instalación final de producción en `HYBIROYPDIHYKJIV`: `adb install -r` devolvió `Success`. El `base.apk` recuperado del teléfono coincide exactamente con el archivo local: `e56d78165e832a380096f0dfb939fc2581d77c60b07092f9abfc8e3bdb441d38`. Recibo: `production-install-receipt.json`. Se conservaron los datos. La apertura posterior llegó al aviso de huella legítimo.

Aceptación final del usuario el 8 de diciembre de 2026, después de instalar esta versión: «Excelente ya funciona tal cual lo esperado». Esta confirmación completa la validación funcional de SIKORSKY en su dispositivo. La comprobación final de uso fue realizada por el usuario; no se atribuye a una navegación automatizada adicional.

El plazo de apertura no puede interrumpir una llamada Binder síncrona que no retorne; limita la espera asíncrona de conexión. Esta corrección se valida para los flujos de lectura de manuales; no incorpora edición de formularios ni guardado de cambios PDF.

Una muerte del servicio después de completar la apertura conserva la recuperación propia de AndroidX; no se ha simulado esa condición en estas pruebas. Una reconexión posterior que reciba binding nulo no queda cubierta por el límite de la apertura inicial.
