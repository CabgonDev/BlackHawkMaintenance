# Publicación reproducible de APK OTA

La variante distribuible es `prodRelease`: paquete `com.cabgon.blackhawk`, sin `DEBUGGABLE`, certificado SHA-256 `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`. `devDebug` y `stagingDebug` usan paquetes y proyectos Firebase distintos y conectan exclusivamente a emuladores. No existen `prodDebug`, `devRelease` ni `stagingRelease`.

`scripts/publish-apk-ota.ps1` opera únicamente sobre `blackhawk-maintenance`, bucket `blackhawk-maintenance.firebasestorage.app`, prefijo `ai/stable/apk/` y documento `ai_ota/channels`. Usa las credenciales locales de `gcloud` sin imprimir el token. No despliega reglas, índices ni Functions. El build y la publicación son operaciones separadas.

## Preparar y revisar el release

Desde `C:\Users\t-he-\AndroidStudioProjects\BlackHawkMaintenance`, con la configuración de firma local y `app/src/prod/google-services.json` del proyecto correcto:

```powershell
.\gradlew.bat :app:check :app:lint :app:test :app:assembleProdRelease --no-daemon --console=plain --dependency-verification strict
.\scripts\publish-apk-ota.ps1 -VersionCode 5100
```

La ruta predeterminada del script es `app/build/outputs/apk/prod/release/app-prod-release.apk`; se puede especificar con `-ApkPath`. El número debe coincidir exactamente con el APK revisado y superar las versiones instaladas a las que se quiere ofrecer. El APK es universal; el instalador OTA actual no gestiona conjuntos de APK divididos.

La ejecución sin `-Apply` valida paquete, versión, firma, ausencia de `DEBUGGABLE`, tamaño y SHA-256. Lee el documento cloud y los objetos; guarda sus valores exactos, solicitudes de activación/rollback y checksums bajo `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\pre-v5100-ota-<UTC>`. No escribe en cloud. Esta lectura requiere identidad autorizada; no ejecutar el script como prueba de sintaxis.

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
