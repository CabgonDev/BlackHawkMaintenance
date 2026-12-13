# Publicación reproducible de APK OTA

## Asistente para Windows

Abre [Nueva-version.cmd](../../Nueva-version.cmd) con doble clic desde la carpeta del proyecto. También puedes ejecutar [scripts/nueva-version.ps1](../../scripts/nueva-version.ps1) en PowerShell.

1. **Elige la versión.** El asistente lee [app/version.properties](../../app/version.properties). Suma uno al último número y al código interno. Por ejemplo, a partir de `6.00.0` y `6000` ofrece `6.00.1` y `6001`. Pulsa Enter para aceptar cada sugerencia o escribe valores superiores. El número visible tiene tres partes. El código es un entero independiente.
2. **Genera el APK.** Confirma con `s`. El asistente guarda una copia de la versión anterior, ejecuta las tareas de verificación y compilación del flujo de firma y valida el paquete, la firma, el nombre, el código y los metadatos. Solo entonces guarda la versión elegida en el proyecto. Para el ejemplo, conserva `release6001.apk`, el SHA-256, el mapping de R8 y los metadatos en `app/release/ota/6001/`. Esta carpeta es privada y está excluida de Git. Incluye el cambio de `app/version.properties` en el commit del release.
3. **Decide si quieres subir el APK.** Pulsa Enter para terminar en local. Con `s`, el asistente usa la cuenta autorizada de `gcloud`, lee el canal estable y comprueba que el código sea superior al publicado. Sube el APK a `ai/stable/apk/release6001.apk` o verifica la copia idéntica existente. Lo descarga y comprueba su firma y hash antes de ofrecer la activación.
4. **Decide si quieres exigir la actualización.** Pulsa Enter para conservar el archivo en Storage sin cambiar Firestore. Para desplegar, escribe exactamente `ACTIVAR 6001`, sustituyendo el número por tu código. El nuevo mínimo **obliga a actualizar a quienes tengan un código inferior**. El asistente modifica solo los cinco campos indicados abajo y verifica la lectura posterior. Guarda la ruta del respaldo para una posible reversión.

Las confirmaciones de generación y subida son negativas por defecto. Si cierras la ventana después de generar el APK, al volver a abrir el asistente puedes retomar la versión guardada. Si otro proceso cambió el canal durante la confirmación, revisa el estado actual antes de reintentar. Un fallo después de enviar la activación requiere comprobar el documento y el recibo.

| Objetivo | Comando desde la raíz del proyecto |
| --- | --- |
| Ver sugerencias y destinos sin compilar ni contactar con Firebase | `.\scripts\nueva-version.ps1 -Simular` |
| Generar o retomar de forma interactiva | `.\scripts\nueva-version.ps1` |
| Retomar el APK de la versión actual sin recompilar | `.\scripts\nueva-version.ps1 -Retomar` |
| Probar el asistente con un APK ficticio y servicios simulados | `.\scripts\test-nueva-version.ps1` |

Para generar necesitas el SDK de Android, el JDK y la configuración de firma de producción del proyecto. La parte local funciona sin una cuenta de Google Cloud. Para publicar necesitas acceso autorizado al bucket y al documento de Firestore.

## Contrato de publicación

La variante distribuible es `prodRelease`: paquete `com.cabgon.blackhawk`, sin `DEBUGGABLE`, certificado SHA-256 `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`. `devDebug` y `stagingDebug` usan paquetes y proyectos Firebase distintos y conectan exclusivamente a emuladores. No existen `prodDebug`, `devRelease` ni `stagingRelease`.

`scripts/publish-apk-ota.ps1` opera únicamente sobre `blackhawk-maintenance`, bucket `blackhawk-maintenance.firebasestorage.app`, prefijo `ai/stable/apk/` y documento `ai_ota/channels`. Usa las credenciales locales de `gcloud` sin imprimir el token. No despliega reglas, índices ni Functions. El build y la publicación son operaciones separadas.

## Preparar y revisar el release

Desde `C:\Users\t-he-\AndroidStudioProjects\BlackHawkMaintenance`, con la configuración de firma local y `app/src/prod/google-services.json` del proyecto correcto:

```powershell
.\gradlew.bat :app:check :app:lint :app:test :app:assembleProdRelease --no-daemon --console=plain --dependency-verification strict
.\scripts\publish-apk-ota.ps1 -VersionCode 5100
```

La ruta predeterminada del script es `app/build/outputs/apk/prod/release/app-prod-release.apk`; se puede especificar con `-ApkPath`. El número debe coincidir exactamente con el APK revisado y superar las versiones instaladas a las que se quiere ofrecer. El APK es universal; el instalador OTA actual no gestiona conjuntos de APK divididos.

La comprobación manual con `-VersionCode` sin otros parámetros valida paquete, versión, firma, ausencia de `DEBUGGABLE`, tamaño y SHA-256. Lee el documento y los objetos con la identidad autorizada. Guarda sus valores exactos, las solicitudes de activación y reversión y los checksums bajo `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\pre-v5100-ota-<UTC>`. El asistente usa `-LocalOnly` para validar sin contactar con la nube y `-UploadAndPrompt` cuando se autoriza la subida.

La aceptación previa comprende API 28 y API actual, actualización conservando datos, cuentas con datos pendientes, migraciones Room, login/biometría, inspecciones, sincronización, permisos del instalador, cancelación/reintento OTA y manuales previamente descargados sin red. La CI automatiza JVM/lint, migración/aislamiento/sincronización instrumentada y arranque sin sesión; no sustituye la aceptación física del flujo completo con sesión y contenido representativos. Si no existe imagen de API 37, QA usa API 36 y conserva API 37 como gate pendiente del release.

## Responsables y permisos

- El mantenedor Android construye el commit revisado, registra entorno, fecha UTC, comandos, versión, bytes, SHA-256, certificado, resultados y limitaciones.
- El aprobador de `protected-release` revisa el commit exacto y la evidencia antes de habilitar los secretos de firma. La aprobación del build no autoriza activar el canal OTA.
- El publicador OTA autorizado crea objetos bajo `ai/stable/apk/` y actualiza los cinco campos del canal; otro revisor verifica el recibo y la descarga independiente. Firebase Rules deniega escrituras OTA desde la app.
- El custodio de firma mantiene la continuidad y recuperación del keystore. El custodio IAM administra las identidades de publicación y del almacén privado; revoca accesos cuando cambian las responsabilidades. Una identidad de CI que archiva evidencia no necesita permiso para editar `ai_ota/channels`.

Asignar los nombres de responsables en cada registro de release. Los permisos IAM de Storage deben restringirse al prefijo correspondiente mediante condiciones. Firestore IAM no ofrece la granularidad documental de las reglas cliente: usar una identidad dedicada y aprobación operativa, o un servicio publicador limitado; no presentar `roles/datastore.user` como acceso exclusivo al documento de OTA.

## CI y evidencia privada

`.github/workflows/release-signing.yml` construye `github.sha` después de `check`, lint y tests, verifica el APK y archiva APK, `output-metadata.json`, mapping R8 obligatorio, símbolos nativos cuando existan, checksums y manifiesto de release. El repositorio es público: **los artefactos firmados y mappings no se suben a GitHub Actions artifacts**. Los únicos artifacts públicos de QA son resultados sintéticos y el resumen del smoke test, con retención de 14 días. No adjuntar logcat, perfiles operativos, credenciales ni capturas de cuentas reales.

Configurar en el environment protegido:

- `RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD` y `GOOGLE_SERVICES_JSON_BASE64` de producción.
- `RELEASE_EVIDENCE_BUCKET`: nombre del bucket privado, sin `gs://`.
- `GCP_WORKLOAD_IDENTITY_PROVIDER` y `GCP_RELEASE_SERVICE_ACCOUNT`: federación limitada a este repositorio, su propietario y el environment `protected-release`, con condiciones sobre el subject OIDC. No aceptar identidades de forks ni de workflows arbitrarios.

El archivo se guarda bajo `gs://<bucket>/private-release-evidence/<commit>/<runId>-<attempt>/`, usando precondición de generación cero y sin generar URLs firmadas ni tokens de descarga Firebase. El bucket Firebase existente puede alojar ese prefijo si su IAM y configuración lo permiten; el fallthrough de `storage.rules` deniega ese prefijo al cliente. El workflow exige Uniform Bucket-Level Access y rechaza miembros IAM `allUsers` y `allAuthenticatedUsers` antes de compilar. Si el bucket usa ACL heredadas, elegir un bucket privado compatible o revisar esa configuración aparte; no modificarla como efecto lateral del build.

La identidad federada requiere creación de objetos solo en ese prefijo y permisos de lectura de configuración/IAM del bucket para el gate; no necesita sobrescribir ni borrar objetos. Los mappings/símbolos solo los consulta el equipo autorizado de diagnóstico. Revisar IAM heredado, ausencia de metadatos `firebaseStorageDownloadTokens` y configuración de acceso público al habilitar el almacén. Conservar mapping y símbolos durante todo el soporte de cada APK y al menos 90 días después; programar una revisión anual. No aplicar una expiración global al bucket de Firebase que afecte manuales/OTA. La infraestructura y secretos necesarios se configuran fuera de este cambio; el archivo de workflow por sí solo no prueba que el archivo remoto esté protegido.

## Activación autorizada

Tras revisar el snapshot concreto:

```powershell
.\scripts\publish-apk-ota.ps1 -VersionCode 5100 -Apply
```

`-Apply` crea `ai/stable/apk/release5100.apk` con `if-generation-match=0`, MIME APK y `Cache-Control: no-cache`. Rechaza otro contenido en el mismo destino; un objeto idéntico se verifica sin sobrescribirlo. Descarga la generación exacta y repite hash, paquete, versión y certificado antes de editar Firestore.

El PATCH exige el `updateTime` del snapshot y cambia únicamente:

- `stable.minAppVersionCode`
- `stable.config.appApkVersionCode`
- `stable.config.appApkPath`
- `stable.config.appApkBytes`
- `stable.config.appApkSha256`

Conserva notas, beta, modelos, índices y contenido. Compara la respuesta y confirma con otra lectura. Registrar `publish-receipt.json`, generación de Storage, versión, bytes, SHA-256, certificado, aprobador/publicador y hora UTC. La comprobación del cliente exige versión superior, tamaño/hash exactos, package name y certificado de continuidad antes de abrir el instalador.

## Rollback y revocación

```powershell
.\scripts\publish-apk-ota.ps1 -RollbackFrom '<snapshot impreso por la publicación>'
.\scripts\publish-apk-ota.ps1 -RollbackFrom '<snapshot impreso por la publicación>' -Apply
```

El rollback restaura únicamente los cinco campos y exige el `updateTime` del recibo de activación. Se detiene si hubo otra edición. Conserva los objetos APK. Restaurar el canal detiene nuevas ofertas del release; no desinstala una versión ya instalada. Para corregir dispositivos actualizados se requiere un APK firmado con `versionCode` superior. Un retorno a esquemas anteriores exige un respaldo de datos compatible; restaurar código no revierte Room.

Ante un artefacto retirado: registrar motivo y generación, restaurar/desactivar su oferta en el canal con precondición, verificar desde un cliente elegible y revocar permisos o credenciales comprometidos. Si el riesgo exige impedir la descarga del objeto, el custodio puede borrar **la generación exacta** después de conservar la evidencia privada y el recibo; requiere autorización específica y verificación posterior de ausencia. No borrar indiscriminadamente el prefijo ni confiar en ocultar una URL. Un APK ya descargado o instalado no puede revocarse por borrar Storage. Conservar siempre el mapping del artefacto retirado para diagnóstico.
