# v5.4.0 OTA y almacenamiento fiable

## Objetivo

Hacer que las actualizaciones OTA de APK, índices AI, manuales, Generalidades y Frecuencias validen el contrato remoto completo y apliquen los archivos de forma atómica. Una descarga truncada, con hash o tamaño incorrecto, ruta inválida, downgrade, cancelación o pérdida de red debe conservar el contenido local válido.

## Alcance

La entrega reutiliza el flujo OTA existente. `AppUpdateManager` sigue siendo el único flujo de actualización del APK. El cliente leerá el canal estable desde `ai_ota/channels`, comprobará `appApkVersionCode`, `appApkPath`, `appApkSha256` y `appApkBytes`, y descargará exclusivamente bajo `ai/stable/apk/`. Los índices AI, manuales, Generalidades y Frecuencias aplicarán la misma validación de metadatos y la misma operación de commit.

## Diseño

`StorageOtaPolicy` concentrará los prefijos aprobados, la validación de segmentos y la validación de tamaño y SHA-256. Cada consumidor conservará su contrato de canal, pero rechazará metadatos incompletos antes de crear una referencia de Storage. `DownloadedFileCommit` recibirá un `.part`, conservará el archivo anterior en `.bak`, cambiará el archivo mediante rename dentro del mismo directorio y recuperará el backup si el proceso se interrumpe. El backup se conservará hasta que la operación quede validada y se eliminarán archivos temporales huérfanos de forma explícita.

IA, manuales, Generalidades y Frecuencias aceptan publicaciones sin `bytes` y `sha256`. Cada campo se comprueba cuando existe. El APK requiere ambos campos. El catálogo local de manuales se guarda con el mismo commit atómico.

`GalleryRepository.delete` marcará el documento con un tombstone antes de eliminar objetos. Un error de Storage dejará el documento marcado para reintento y devolverá el error. Solo después de eliminar todos los objetos se completará la eliminación lógica. El identificador del documento será el identificador idempotente del reintento y la limpieza podrá ejecutarse de nuevo sin borrar un documento con objetos pendientes.

## Validación y pruebas

Se añadirán pruebas unitarias para rutas, metadatos, downgrade, commit, recuperación, truncado, hash incorrecto, cancelación, huérfanos y eliminación parcial. Las validaciones de identidad del APK se extraerán a una función pura para cubrir package name, versión y certificado. El flujo existente de instalador conservará la validación de archivo pendiente y sus errores se probarán mediante esa función y los estados de `AppUpdateManager`.

## Recuperación

El snapshot previo a la edición se conserva en `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups`. El rollback local consiste en restaurar `.bak` y repetir el intento con el mismo identificador de operación. No se modificarán reglas Firebase ni se inventará un snapshot remoto sin acceso a la consola.
