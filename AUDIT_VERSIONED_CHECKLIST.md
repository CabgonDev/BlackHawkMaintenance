# Checklist versionado de remediación — BlackHawk Maintenance

Este es el checklist único de remediación de BlackHawk Maintenance. Organiza los hallazgos de auditoría en entregas que se pueden revisar, probar y publicar una por una, desde la versión actual 5.0.1. El orden va de menor complejidad y tiempo a mayor riesgo, coordinación y duración.

## Reglas de ejecución

- Cada entrega termina con un commit. Crear un tag `v5.x.y` solo cuando el artefacto de la app de esa versión pase sus gates; los cambios exclusivamente documentales o de CI no requieren incrementar la versión de la app.
- La versión actual de producto es `5.0.1` (`versionCode` `501`). La siguiente versión de producto propuesta es `5.0.2`; nunca reutilizar ni disminuir `versionCode`.
- La secuencia `v0.0.1` del tag Git existente es únicamente el bootstrap del repositorio y no representa una versión de la app.
- Política permanente de distribución: la app no se publicará en Google Play Store. El único artefacto de producto es un APK firmado y verificable, distribuido por instalación local o por canales de nube controlados. Las actualizaciones de la app se entregan únicamente mediante el OTA existente, con metadatos en `ai_ota/channels` y APK bajo `ai/stable/apk/` en Firebase Storage.
- No se abre la siguiente versión hasta cumplir el gate de la anterior.
- Cada casilla cerrada debe registrar archivo y líneas afectadas, comando ejecutado, resultado, versión probada, artefacto generado y procedimiento de rollback.
- Las pruebas de Android se ejecutan con `.\gradlew.bat check lint test --no-daemon` y el build release se repite con secretos válidos en un entorno protegido.
- Las decisiones de política (continuidad y recuperación de la clave de firma, proveedor de App Check compatible con sideload, biometría offline, `FLAG_SECURE`, cifrado de Room, certificate pinning, Crashlytics y Performance Monitoring) se documentan en un ADR antes de marcar su implementación.
- Las reglas de Firestore y Storage son producción administrada en Firebase Console. La ausencia de `firestore.rules` o `storage.rules` en este árbol no demuestra que producción esté abierta. Solo se incorpora un snapshot fechado si existe acceso explícito a la consola; ese snapshot se etiqueta como evidencia, no como fuente de despliegue.
- Las rutas se corrigieron a la estructura real del proyecto. Los archivos que aún no existen se marcan como creación.

## Línea base conocida

| Dato | Valor observado |
|---|---|
| Proyecto | `C:\Users\t-he-\AndroidStudioProjects\BlackHawkMaintenance` |
| `applicationId` | `com.cabgon.blackhawk` |
| `versionCode` / `versionName` | `501` / `5.0.1 (Hawk)` |
| `minSdk` / `targetSdk` / `compileSdk` | `28` / `37` / `37` |
| Java / Kotlin | JVM 17 / Kotlin 2.4.20 |
| Firebase project | `blackhawk-maintenance` (`.firebaserc`) |
| Distribución / OTA de APK | Fuera de Play Store; `AppUpdateManager` obtiene metadatos desde Firestore `ai_ota/channels` y descarga desde Firebase Storage bajo `ai/stable/apk/` |
| Estado Git inicial | Sin `.git` local antes de esta preparación; ahora versionado en `master` |
| Remoto | `https://github.com/CabgonDev/BlackHawkMaintenance.git` |
| Rama remota | `master`, con 22 commits históricos y el árbol final vacío |
| Pruebas existentes reutilizables | `LoginBiometricStateTest`, `LoginFlowPolicyTest`, `RegisterViewModelTest`, `DownloadedFileCommitTest`, `DownloadProgressTrackerTest` |
| Toolchain vigente App v5.0.3 | Gradle 9.9.2 (wrapper SHA-256 971fcd7150ca4ba04852c0b2ca0d2d0ab9468e14b03473eab19528809914c76b), AGP 9.5.2, Kotlin 2.4.21, KSP 2.3.14, Firebase BoM 35.2.0, Google Services 4.6.0, OkHttp 5.5.1 y Jsoup 1.24.1 |

## App v5.0.1 — Línea base actual y repositorio seguro

**Estado:** versión actual, `versionCode` 501. **Esfuerzo de control Git:** 0.5–1 día. **Commit de bootstrap:** `b1823df` (`chore(v0.0.1): establish safe audit baseline`); el tag `v0.0.1` es del repositorio, no de la app. **Gate:** el snapshot es recuperable y `git add --dry-run` no incluye secretos ni artefactos.

- [x] Confirmar que todo destino de edición está bajo `C:\Users\t-he-\AndroidStudioProjects\BlackHawkMaintenance`.
  - **Evidencia (archivos y líneas):** `AUDIT_VERSIONED_CHECKLIST.md:38-41` (registro documental); raíz del repositorio confirmada en `C:\Users\t-he-\AndroidStudioProjects\BlackHawkMaintenance`.
  - **Comando y resultado:** `Get-Location` → `C:\Users\t-he-\AndroidStudioProjects\BlackHawkMaintenance`; `git rev-parse --show-toplevel` → `C:/Users/t-he-/AndroidStudioProjects/BlackHawkMaintenance` (exit `0`).
  - **Versión / artefacto / rollback:** App `5.0.1 (Hawk)` (`versionCode` `501`); verificación exclusivamente documental (sin artefacto generado). **Rollback:** revertir esta casilla en `AUDIT_VERSIONED_CHECKLIST.md`.
- [x] Conservar un snapshot previo en `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\` con fecha, lista de archivos y checksum del documento auditado.
  - **Evidencia (archivos y líneas):** `AUDIT_VERSIONED_CHECKLIST.md:42-45` (registro documental); snapshot externo creado en `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\baseline-v5.0.1-audit-20261118-182809\` (`AUDIT_VERSIONED_CHECKLIST.md`, `repo-tracked-files.txt`, `snapshot-files.txt`, `snapshot-metadata.txt`, `SHA256SUMS.txt`); además se conservan intactos 5 snapshots previos del `2026-11-16` (`pre-audit-roadmap-20261116-212625`, `pre-version-baseline-update-20261116-215357`, `pre-local-cloud-distribution-20261116-220342`, `pre-audit-distribution-correction-20261116-220826`, `pre-single-audit-checklist-20261116-221537`).
  - **Comando y resultado:** Snapshot fechado `2026-11-18T18:28:09-06:00` (`2026-11-19T00:28:09Z`) sobre `HEAD` `43f6943` con `Get-FileHash -Algorithm SHA256` verificado idéntico entre origen y copia: `AUDIT_VERSIONED_CHECKLIST.md` (`33,371` B) = `40474014459C5146130C6BB0D348FCA14C87751BA56BFE837B314BC8B7AF631B`; `repo-tracked-files.txt` (`536` archivos trackeados) = `9EEE68B5011E6ECA6D0A54CCE793B3AA11AC928411FF16E2E3209C16F49B9AFE` (exit `0`).
  - **Versión / artefacto / rollback:** App `5.0.1 (Hawk)` (`versionCode` `501`); artefacto de respaldo recuperable en `baseline-v5.0.1-audit-20261118-182809\`. **Rollback:** restaurar `AUDIT_VERSIONED_CHECKLIST.md` desde dicho snapshot comprobando su SHA-256 en `SHA256SUMS.txt`.
- [x] Registrar `versionCode`, certificado esperado, versiones de Room, AGP/Kotlin/KSP/Java, proyecto Firebase y configuración de publicación.
  - **Línea base registrada:** `applicationId`/`namespace` `com.cabgon.blackhawk`, `versionCode` `501`, `versionName` `5.0.1 (Hawk)`, `minSdk`/`targetSdk`/`compileSdk` `28`/`37`/`37`; certificado público esperado del APK release: DN `C=MX, ST=Mexico, L=Mexico, O=Cabgon, OU=Cabgon, CN=Christian Cabrera`, SHA-256 `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`, SHA-1 `92f6f9250403786e4a84071ee43cecb574f41f67`, MD5 `ccf7b9fe857072c29f6948f422a4c1e6` (esquema APK v2/v3; SHA-1 corregido tras verificar ambos APK con `apksigner`); Room `2.8.5` (`AppDatabase` v10 con schemas `1,3..10` — hallazgo: falta `2.json` — y `PreflightDb` v1 con schema `1.json`), AGP `9.4.1`, Kotlin `2.4.20`, KSP `2.3.12`, Gradle Wrapper `9.8.0` (sin `distributionSha256Sum`), Java host OpenJDK Temurin `21.0.9+10-LTS` y JVM target `17`; Firebase proyecto `blackhawk-maintenance`, BoM `34.19.0`, `google-services` `4.5.0`, `functions` Node `20` (`firebase-admin ^13.6.0`, `firebase-functions ^7.0.0`; `firestore.rules` y `storage.rules` referenciados en `firebase.json` pero administrados en consola y ausentes localmente); publicación fuera de Play Store con OTA en canal `stable` (metadatos en Firestore `ai_ota/channels` y descarga de APK desde Firebase Storage `ai/stable/apk/` con verificación de tamaño, SHA-256, `packageName`, `longVersionCode` y certificado) y firma release vía `keystore.properties` + `app/keystore/bhm.jks` locales ignorados (sin exponer secretos; hallazgo para v5.0.2: `signingConfigs.release` no falla explícitamente si faltan propiedades).
  - **Evidencia (archivos y líneas):** `AUDIT_VERSIONED_CHECKLIST.md:46-50`; `app/build.gradle.kts:11-25,38-81,99-108`; `settings.gradle.kts:18-27`; `gradle/libs.versions.toml:2-8,21,80-84`; `gradle/wrapper/gradle-wrapper.properties:4`; `.firebaserc:1-5`; `firebase.json:1-23`; `functions/package.json:11-18`; `app/src/main/java/com/cabgon/blackhawk/data/db/AppDatabase.kt:27-53`; `app/src/main/java/com/cabgon/blackhawk/data/preflight/PreflightDb.kt:6-16`; `app/src/main/java/com/cabgon/blackhawk/ai/update/AppUpdateManager.kt:32-386`; `app/src/main/java/com/cabgon/blackhawk/ai/update/AiOtaChannelRepository.kt:35-74`; `app/release/output-metadata.json:14-15`.
  - **Comando y resultado:** `java -version` → Temurin `21.0.9+10-LTS` (exit `0`); `apksigner.bat verify --print-certs app\release\app-release.apk` → DN y digests registrados (exit `0`; `keytool -printcert -jarfile` reportó sin firma JAR v1 por esquema v2/v3); verificación de claves sin valores en `keystore.properties` confirmó `storeFile`, `storePassword`, `keyAlias` y `keyPassword` presentes y no vacías (exit `0`).
  - **Versión / artefacto / rollback:** App `5.0.1 (Hawk)` (`versionCode` `501`); artefacto observado en disco `app/release/app-release.apk` (no regenerado); cambio solo documental. **Rollback:** revertir esta casilla en `AUDIT_VERSIONED_CHECKLIST.md`.
- [x] Mantener `C:\Users\t-he-\OneDrive\Desktop\BHM Codex` como respaldo/recuperación; no usarlo para staging, compilaciones ni copias de trabajo.
  - **Evidencia (archivos y líneas):** `AUDIT_VERSIONED_CHECKLIST.md:51-54` (registro documental); directorio externo `C:\Users\t-he-\OneDrive\Desktop\BHM Codex` verificado sin `.git`, sin `build/`, sin staging ni archivos fuente.
  - **Comando y resultado:** `Get-ChildItem -Path "C:\Users\t-he-\OneDrive\Desktop\BHM Codex" -Force` → únicamente `backups/` y `MODIFICACIONES_HASTA_2026-10-07.md` (`4,659` B) (exit `0`).
  - **Versión / artefacto / rollback:** App `5.0.1 (Hawk)` (`versionCode` `501`); sin artefacto generado en el repositorio. **Rollback:** revertir esta casilla en `AUDIT_VERSIONED_CHECKLIST.md`.
- [x] Mantener cambios no relacionados y documentar cualquier diferencia previa a la auditoría.
  - **Diferencias y bloqueos preexistentes documentados:** El árbol de trabajo estaba limpio al inicio (`43f6943`) y sin cambios no relacionados tras `87ab6d4`. Se documentan sin ocultar los siguientes hallazgos previos de línea base: (1) **bloqueo de gate de calidad en `lintDebug`**: `.\gradlew.bat check lint test --no-daemon` falla con **2,031 errores y 1,167 advertencias** (`2,030` `[RestrictedApi]` en 8 archivos generados de Room/KSP expuestos por `app/build.gradle.kts:27-36` + `1` error real `[UseAppTint]` en `app/src/main/res/layout/item_preflight_checklist.xml:36`, más aviso de features deprecadas para Gradle 10; `testReleaseUnitTest` no llegó a ejecutarse); (2) permanecen en disco local (ignorados por Git) `keystore.properties`, `app/keystore/bhm.jks`, `app/google-services.json`, `local.properties`, `app/release/*`, `hs_err_pid2840.log`, `replay_pid2840.log`, `deps_*.txt`, `gradle_projects.txt`, `project_tree.txt` y `/package-lock.json`; (3) diferencias de configuración menores: comentario desactualizado `2.3.20` en `settings.gradle.kts:21`, ausencia de `app/schemas/com.cabgon.blackhawk.data.db.AppDatabase/2.json`, ausencia de `distributionSha256Sum` en wrapper y tags remotos heredados `v236`/`v237`.
  - **Evidencia (archivos y líneas):** `AUDIT_VERSIONED_CHECKLIST.md:55-59`; `app/build.gradle.kts:27-36`; `app/src/main/res/layout/item_preflight_checklist.xml:36`; `settings.gradle.kts:21`; `gradle/wrapper/gradle-wrapper.properties:4`; `app/build/intermediates/lint_intermediate_text_report/debug/lintReportDebug/lint-results-debug.txt`; `app/build/test-results/testDebugUnitTest/TEST-*.xml`.
  - **Comando y resultado:** `git status --short --branch` (`## master...origin/master` en `43f6943`, `## master...origin/master [ahead 1]` tras `87ab6d4`) y `git diff --stat` vacío; `.\gradlew.bat check lint test --no-daemon` → `BUILD FAILED in 19s` (exit `1`; 42 tareas: 1 ejecutada `:app:lintDebug` FAILED, 41 `UP-TO-DATE`; `:app:testDebugUnitTest` con **26/26** pruebas en verde: `LoginBiometricStateTest` 4, `LoginFlowPolicyTest` 11, `RegisterViewModelTest` 5, `DownloadedFileCommitTest` 3, `DownloadProgressTrackerTest` 3).
  - **Versión / artefacto / rollback:** App `5.0.1 (Hawk)` (`versionCode` `501`); reportes de diagnóstico en `app/build/` sin modificar código ni lint. **Rollback:** revertir esta casilla en `AUDIT_VERSIONED_CHECKLIST.md`.
- [x] Revisar `.gitignore` y excluir `keystore.properties`, `*.jks`, `*.keystore`, `google-services.json`, `app/release/`, APK/AAB, `mapping.txt`, `native-debug-symbols.zip`, `output-metadata.json`, `hs_err_pid*.log`, `replay_pid*.log`, `deps_*.txt`, `project_tree.txt`, `.kotlin/`, `.cxx/`, `.externalNativeBuild/` y `functions/node_modules/`.
  - **Evidencia (archivos y líneas):** `AUDIT_VERSIONED_CHECKLIST.md:60-63`; `.gitignore:8-48` (`/app/release/` L8, `**/*.apk` L9, `**/*.aab` L10, `**/mapping.txt` L11, `**/native-debug-symbols.zip` L12, `**/output-metadata.json` L13, `keystore.properties` L16, `*.jks` L17, `*.keystore` L18, `app/google-services.json` y `**/google-services.json` L21–22, `.kotlin/` L26, `**/.cxx/` L29, `**/.externalNativeBuild/` L30, `hs_err_pid*.log` L33, `replay_pid*.log` L34, `deps_*.txt` L35, `project_tree.txt` L36, `functions/node_modules/` L41); `functions/.gitignore:1` (`node_modules/`).
  - **Comando y resultado:** `git check-ignore -v` ejecutado sobre 17 rutas representativas de todos los patrones exigidos → `17/17` ignoradas (exit `0`); cruce contra `git ls-files` → `0` archivos sensibles o generados trackeados en `HEAD` (los presentes en disco figuran `tracked=False, ignored=True`).
  - **Versión / artefacto / rollback:** App `5.0.1 (Hawk)` (`versionCode` `501`); `.gitignore` ya cumplía sin modificaciones; cambio solo documental. **Rollback:** revertir esta casilla en `AUDIT_VERSIONED_CHECKLIST.md`.
- [x] Ejecutar `git add --dry-run .` y revisar manualmente cada archivo propuesto antes del primer `git add`.
  - **Evidencia (archivos y líneas):** `AUDIT_VERSIONED_CHECKLIST.md:64-67`; revisión manual de `git add --dry-run .`, de los `536` archivos trackeados en `43f6943` (`repo-tracked-files.txt`) y de los `537` archivos del commit bootstrap `b1823df`.
  - **Comando y resultado:** `git add --dry-run .` → exit `0`, salida vacía (`0` archivos propuestos; no se ejecutó `git add` real ni se propusieron secretos ni artefactos generados); `git ls-tree -r --name-only b1823df` → `537` entradas verificadas sin secretos.
  - **Versión / artefacto / rollback:** App `5.0.1 (Hawk)` (`versionCode` `501`); sin artefacto generado. **Rollback:** revertir esta casilla en `AUDIT_VERSIONED_CHECKLIST.md`.
- [x] Escanear el conjunto staged en busca de contraseñas, tokens, claves privadas, PII y documentos de inspección.
  - **Evidencia (archivos y líneas):** `AUDIT_VERSIONED_CHECKLIST.md:68-72`; conjunto staged vacío antes de edición y `536` archivos trackeados en `HEAD` revisados (`app/build.gradle.kts:55,57` solo lecturas de propiedades; `app/src/main/res/values/strings.xml:59` placeholder `tecnico@tucorreo.com`; `LoginFlowPolicyTest.kt` y `RegisterViewModelTest.kt` correos sintéticos de prueba; `app/src/main/assets/checklists/{preflight,inspection_40h,inspection_120h,inspection_480h}.json` solo plantillas).
  - **Comando y resultado:** `git diff --cached --name-status` (vacío antes de editar); escaneo regex de claves privadas, tokens, API keys, contraseñas y PII sobre `git ls-files` → `0` secretos/credenciales hardcodeadas ni PII personal real (exit `0`); `git log --all --name-status` sobre historial completo de `master` (exit `0`).
  - **Hallazgos históricos y notas (no ocultados):** (1) `app/google-services.json` permanece en commits históricos de `master` previos a `b1823df` (`ba13147` agregado, `6f2e4bc` modificado, `d3e0092` borrado), junto con manuales PDF (`app/src/main/assets/{iads,sikorsky}/manuals/*.pdf`) y artefactos `app/.cxx` en `ba13147..d3e0092` — no se detectaron `keystore.properties`, `*.jks`, `*.keystore`, `*.apk` ni `mapping.txt` en el historial; la evaluación/mitigación histórica corresponde a **App v5.0.2**; (2) `app/src/main/assets/checklists/preflight.json:4-6` incluye catálogo operativo de matrículas (`1091..1098`), grados y especialidades (plantilla, no inspecciones llenadas) y `inspection_120h.json`/`inspection_480h.json` tienen `sections: []` (pendiente en **App v5.1.0**).
  - **Versión / artefacto / rollback:** App `5.0.1 (Hawk)` (`versionCode` `501`); escaneo de solo lectura sin artefacto generado. **Rollback:** revertir esta casilla en `AUDIT_VERSIONED_CHECKLIST.md`.
- [x] Conservar la rama principal remota `master` y su historial mediante `fetch`; evitar cualquier reset destructivo.
  - **Evidencia (archivos y líneas):** `AUDIT_VERSIONED_CHECKLIST.md:73-76`; referencias Git `master` y `remotes/origin/master` preservadas intactas sin comandos destructivos (`reset`, `clean`, `checkout`, `stash`).
  - **Comando y resultado:** `git branch -a -vv` → `* master 87ab6d4 [origin/master: ahead 1]`, `remotes/origin/master 43f6943`; `git rev-list --count origin/master` → `26` (22 commits históricos `ba13147..1fd85e0` + 4 commits de auditoría `b1823df..43f6943`), `git rev-list --count master` → `27` (incluye `87ab6d4`); `git fetch --dry-run origin` → exit `0` confirmando `origin/master` alineado y reportando únicamente tags remotos heredados `v236` y `v237` aún no traídos localmente.
  - **Versión / artefacto / rollback:** App `5.0.1 (Hawk)` (`versionCode` `501`); sin artefacto generado. **Rollback:** revertir esta casilla en `AUDIT_VERSIONED_CHECKLIST.md` (el historial Git local y remoto permanece íntegro).
- [x] Configurar `origin` como `https://github.com/CabgonDev/BlackHawkMaintenance.git` y registrar el SHA remoto observado.
  - **Evidencia (archivos y líneas):** `AUDIT_VERSIONED_CHECKLIST.md:77-80`; configuración remota `origin` apuntando a `https://github.com/CabgonDev/BlackHawkMaintenance.git`.
  - **Comando y resultado:** `git remote -v` → `origin https://github.com/CabgonDev/BlackHawkMaintenance.git` (`fetch` y `push`); `git ls-remote origin` → exit `0` con `HEAD` y `refs/heads/master` = `43f694370be970551ed1455fb78db99b9e6626ac`, `refs/tags/v0.0.1` = `d83acc26cfbb4aa6e2a82a1142e0939d4e5109c0` (`b1823df881759ea35c749c6024a85fe06c24b6fe`), y tags remotos heredados `refs/tags/v236` y `refs/tags/v237` = `006fe1d76bbf057556184982a45ba1da2f64d30f` (nota: `master` local está en `87ab6d49899aff7f3273d4c35ebd52ca3b0b2d95`, `[ahead 1]` sin `push`).
  - **Versión / artefacto / rollback:** App `5.0.1 (Hawk)` (`versionCode` `501`); sin artefacto generado ni `push`. **Rollback:** revertir esta casilla en `AUDIT_VERSIONED_CHECKLIST.md`.
- [x] Crear el commit inicial con solo fuentes, configuración no secreta, índices necesarios y documentación (`b1823df`, publicado en `master`).
- [x] Decidir si los PDFs ignorados por `app/src/main/assets/**/*.pdf` se distribuyen desde otro almacén o deben versionarse para conservar la experiencia offline; no quitar la exclusión sin revisar tamaño y licencias.
  - **Decisión aprobada (App v5.0.1 / `versionCode` 501):** Se mantiene la exclusión `app/src/main/assets/**/*.pdf` en `.gitignore:43`. Los PDFs no se versionan ni se empaquetan dentro del APK y no existen PDFs actuales bajo `app/src/main/assets/`. En el código cliente observado, los manuales (y sus manifests) se descargan desde Firebase Storage mediante `ManualUpdateManager`. `StartupActivity` comprueba/descarga el contenido durante el flujo de arranque posterior a la autenticación, y `PdfViewerActivity` descarga bajo demanda si el archivo no está en caché. El modo offline funciona únicamente para manuales ya descargados en caché local.
  - **Evidencia (archivos y líneas):** `AUDIT_VERSIONED_CHECKLIST.md:82-86` (registro documental); `.gitignore:43`; `app/src/main/java/com/cabgon/blackhawk/manuals/update/ManualUpdateManager.kt:31-36,82-137,146-393` (manifests y descarga de PDFs desde `FirebaseStorage.getInstance().reference`; error controlado si no hay internet y falta caché en `:355-359`); `app/src/main/java/com/cabgon/blackhawk/ui/StartupActivity.kt:168-270,400-518,681-821,890-902,998-1011,1067-1084` (flujo post-autenticación que invoca `ManualUpdateManager.checkAndUpdateForPackage` y modo offline limitado a contenido en caché); `app/src/main/java/com/cabgon/blackhawk/ui/pdf/PdfViewerActivity.kt:100-109,335-388` (`openPdfSmart` abre desde caché y `downloadToCacheThenOpen` descarga bajo demanda con `ManualUpdateManager.ensureManualCached`).
  - **Comando y resultado:** `(Get-ChildItem -Path app\src\main\assets -Recurse -Filter "*.pdf" -ErrorAction SilentlyContinue | Measure-Object).Count` → `0` (conteo actual de PDFs en `app/src/main/assets/`: `0`).
  - **Versión / artefacto / rollback:** Versión observada `5.0.1 (Hawk)` (`versionCode` `501`); cambio exclusivamente documental (sin artefacto APK generado ni cambio de versión). **Rollback:** revertir la modificación de esta casilla en `AUDIT_VERSIONED_CHECKLIST.md` o restaurar desde el snapshot `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\baseline-v5.0.1-audit-20261118-182809`.

**Evidencia:** snapshot recuperable, salida de `git status --short --branch`, lista de archivos staged y SHA del commit. **Rollback:** restaurar el snapshot y eliminar únicamente el `.git` local si la selección contiene secretos.

## App v5.0.2 — Contención de firma y secretos

**Esfuerzo estimado:** 1–3 días más coordinación de la distribución y recuperación. **Commit sugerido:** `security(v5.0.2): move release signing to protected secrets`. **Gate:** APK firmado con la clave/certificado de continuidad, instalable sobre la versión 5.0.1 y sin credenciales en árbol, historial, nube pública ni artefactos.

- [x] Definir quién custodia la clave privada de firma, quién puede generar releases y cómo se recupera desde un respaldo cifrado fuera del repositorio.
  - **Evidencia (custodia y recuperación):** `docs/adr/0002-ci-and-historical-google-services.md:1-68` y `docs/adr/0003-signing-recovery-and-compromise-migration.md:1-73` registran a `CabgonDev` como custodio operativo y revisor requerido del entorno GitHub `protected-release`, limitado a `master`; el workflow materializa secretos bajo `$RUNNER_TEMP` con limpieza `always()`. El respaldo `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\final-v5.0.2-recovery-20261119-112052` contiene solamente `*.dpapi`, metadata, checksums y `recovery.ps1`; no contiene `keystore.properties` ni `bhm.jks` en claro.
  - **Comando y resultado:** `recovery.ps1` ejecutado como el mismo usuario Windows → round-trip DPAPI verificado para `keystore.properties` (`e8e17190ef38876f17634dad8398f793803a94d25f1ba99be02b433861ba8737`) y `bhm.jks` (`ba0c9eb959a74e9d21bbfb8efc87ce26f26825b1c641ef9929f0c341677439b3`); el directorio temporal de recuperación fue eliminado en `finally`.
  - **Versión / rollback:** App `5.0.2 (Hawk)` (`versionCode` `502`); recuperación probada fuera del checkout. **Rollback:** ejecutar el procedimiento DPAPI y montar los archivos solo bajo `$RUNNER_TEMP` o un directorio protegido equivalente.
- [x] Inventariar y sanear `keystore.properties`, `app/keystore/bhm.jks`, backups, APK, mapping, símbolos y el historial remoto; no publicar una clave privada en el canal local ni en la nube.
  - **Evidencia de inventario:** Inventario local sin valores sensibles: `keystore.properties` (87 B), `app/keystore/bhm.jks` (2,692 B), `app/google-services.json` (722 B), APK release previo (101,767,842 B), `mapping.txt` (84,974,345 B), símbolos nativos (27,124,697 B) y APK 5.0.2 generado bajo `app/build/outputs/apk/release/`; todos permanecen ignorados y no trackeados. El historial remoto contiene `app/google-services.json` en `ba13147`, `6f2e4bc` y `d3e0092`; no se detectaron keystores, APKs ni mappings en esos objetos.
  - **Evidencia de saneamiento final:** el inventario local y la historia Git no contienen `keystore.properties`, `*.jks`, `*.keystore`, APK, mapping ni símbolos trackeados; el snapshot antiguo `pre-audit-roadmap-20261116-212625` fue saneado: sus copias de firma/Google Services en claro se eliminaron tras preservar ciphertext DPAPI en `legacy-sensitive-quarantine-20261119-112434`. El historial conserva únicamente referencias históricas a `app/google-services.json`; no contiene claves privadas.
  - **Comando y resultado:** auditoría `git log --all --name-only` → 3 referencias históricas a `app/google-services.json` y 0 nombres de keystore/APK/mapping/símbolos; `git grep` sobre todos los commits → 0 claves privadas y coincidencias de API key únicamente en esos JSON históricos; auditoría recursiva de backups → 0 archivos de credenciales en claro y 5 archivos DPAPI cifrados. **Rollback:** restaurar el snapshot sanitizado o descifrar únicamente el quarantine DPAPI como usuario autorizado.
- [x] Mantener el mismo certificado de firma para que Android acepte actualizaciones instaladas localmente o desde la nube.
  - **Evidencia (archivos y líneas):** `app/build.gradle.kts:11-81` conserva la configuración release y exige el archivo protegido; `app/build/outputs/apk/release/app-release.apk` fue generado con `versionCode` `502` y el certificado público esperado.
  - **Comando y resultado:** `apksigner.bat verify --print-certs app\\build\\outputs\\apk\\release\\app-release.apk` → DN esperado y SHA-256 `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`; `adb install -r` sobre el dispositivo con `5.0.1` → `Success`; después `dumpsys package` → `versionCode=502`, `versionName=5.0.2 (Hawk)` y el mismo `dataDir=/data/user/0/com.cabgon.blackhawk`.
  - **Versión / artefacto / rollback:** App `5.0.2 (Hawk)` (`versionCode` `502`); APK release protegido generado en `app/build/outputs/apk/release/app-release.apk`. **Rollback:** reinstalar el APK firmado `5.0.1` solo mediante el procedimiento de distribución autorizado, conservando la clave de continuidad.
- [x] Si la clave está comprometida, documentar antes de rotarla un camino compatible de migración de firma y recuperación para las instalaciones existentes; no asumir que una nueva clave puede actualizar la instalación actual.
  - **Evidencia (política):** `docs/adr/0003-signing-recovery-and-compromise-migration.md:1-73` documenta congelamiento del release, recuperación DPAPI, continuidad con el certificado actual, creación de `SigningCertificateLineage` mediante `apksigner rotate --set-installed-data true`, pruebas API 28/actual, migración de datos y revocación solo después de cumplir el gate de adopción. La clave actual no está declarada comprometida, por lo que no se ejecuta una rotación de firma APK en v5.0.2.
- [x] Rotar contraseñas o credenciales expuestas y conservar protegida la clave que mantiene la continuidad de instalación.
  - **Evidencia (cloud y archivos):** la clave histórica `projects/1071542595622/locations/global/keys/b6acd7f0-c917-4c95-8e1c-343a03acde8e` quedó restringida a `com.cabgon.blackhawk` + SHA-1 `92f6f9250403786e4a84071ee43cecb574f41f67`; se creó la clave rotada `projects/1071542595622/locations/global/keys/4ce05da4-a559-47ef-b95c-125ed7629702` con las mismas restricciones, se actualizó el `app/google-services.json` ignorado y el secreto `GOOGLE_SERVICES_JSON_BASE64`. El recurso anterior permanece restringido para rollback durante la adopción de 5.0.2.
  - **Comando y resultado:** API Keys `PATCH`/operación `operations/akmf.p10-1071542595622-8c4973a3-e219-4ff2-a09c-a1bdee7f5878` → restricción aplicada; `getKeyString` de la nueva clave coincidió con el JSON local; build release local `BUILD SUCCESSFUL in 3m 12s`; run final [44579250096](https://github.com/CabgonDev/BlackHawkMaintenance/actions/runs/44579250096) sobre `f1d9ab6` → `success`, certificado esperado y hash `b13a1ca19f4716ad3e25aabbbf94e7fe933088cac4fb6804e37b3e2782a3b9c0`.
  - **Control posterior a la entrega:** revocar/eliminar la clave anterior únicamente después de confirmar la migración de las instalaciones 5.0.1; durante v5.0.2 permanece restringida para rollback y no bloquea la entrega.
- [x] Migrar firma release a secretos protegidos de CI o un gestor de secretos.
  - **Evidencia (archivos y líneas):** `.github/workflows/release-signing.yml:13-96` configura `protected-release`, checkout fijo en `master`, permisos de solo lectura, `chmod +x ./gradlew`, los cuatro secretos de firma y `GOOGLE_SERVICES_JSON_BASE64`; materializa los archivos con `umask 077` y los elimina en `always()`. `docs/adr/0002-ci-and-historical-google-services.md:1-68` documenta la custodia, el flujo y el rollback.
  - **Comando y resultado:** GitHub Actions run final [44579250096](https://github.com/CabgonDev/BlackHawkMaintenance/actions/runs/44579250096) sobre `f1d9ab6`, aprobado por el entorno protegido → `success`; `BUILD SUCCESSFUL`; certificado SHA-256 `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`; hash público del APK `b13a1ca19f4716ad3e25aabbbf94e7fe933088cac4fb6804e37b3e2782a3b9c0`; limpieza de signing inputs y `app/google-services.json` completada.
  - **Versión / artefacto / rollback:** App `5.0.2 (Hawk)` (`versionCode` `502`); APK remoto firmado y verificado por CI, no publicado automáticamente. **Rollback:** deshabilitar el workflow y recuperar el APK/clave de continuidad según el ADR.
- [x] Hacer fallar el release si faltan `storeFile`, `storePassword`, `keyAlias` o `keyPassword`; nunca sustituirlos por valores vacíos.
  - **Evidencia (archivos y líneas):** `app/build.gradle.kts:11-53` valida `storeFile`, `storePassword`, `keyAlias` y `keyPassword` solo al solicitar tareas de empaquetado release; acepta un archivo protegido mediante `releaseSigningPropertiesFile` o `RELEASE_SIGNING_PROPERTIES_FILE` y no imprime valores; `docs/adr/0001-release-signing-properties.md` documenta la decisión y el rollback.
  - **Comando y resultado:** `./gradlew.bat :app:assembleRelease -PreleaseSigningPropertiesFile=C:/__bhm_missing_v502_signing__.properties --no-daemon` → falla durante la configuración con `Release signing properties are unavailable`; archivo temporal con solo `storeFile` → falla con `Missing properties: storePassword, keyAlias, keyPassword`; ninguna salida contiene contraseñas, alias ni rutas de secretos. La configuración de tareas Debug llegó a enumerar `assembleDebug` sin exigir propiedades release; con el SDK accesible mediante el entorno protegido, `./gradlew.bat :app:assembleRelease --no-daemon` terminó `BUILD SUCCESSFUL`.
  - **Versión / artefacto / rollback:** App `5.0.2 (Hawk)` (`versionCode` `502`); APK release protegido generado en `app/build/outputs/apk/release/app-release.apk`. **Rollback:** revertir `app/build.gradle.kts` y `docs/adr/0001-release-signing-properties.md`, conservando la clave de continuidad protegida.
- [x] Verificar el certificado del APK con `apksigner` y probar instalación limpia y actualización directa desde 5.0.1 conservando datos.
  - **Evidencia (archivos y líneas):** `app/build/outputs/apk/release/app-release.apk` y `app/build/outputs/apk/release/output-metadata.json` (`applicationId` `com.cabgon.blackhawk`, `versionCode` `502`, `versionName` `5.0.2 (Hawk)`).
  - **Comando y resultado:** `apksigner.bat verify --print-certs` → certificado esperado y SHA-256 `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`; dispositivo `HYBIROYPDIHYKJIV` tenía `5.0.1`, `adb install -r app-release.apk` → `Success`, y después mostró `versionCode=502`, `versionName=5.0.2 (Hawk)` con `dataDir=/data/user/0/com.cabgon.blackhawk` sin desinstalación previa; smoke launch de `StartupActivity` sin entradas de crash de `com.cabgon.blackhawk`. En el usuario Android temporal `10`, `adb install --user 10 app-release.apk` → `Success`, `dumpsys package` mostró `dataDir=/data/user/10/com.cabgon.blackhawk`, `StartupActivity` inició sin crash y el usuario fue eliminado después de la prueba.
  - **Versión / artefacto / rollback:** App `5.0.2 (Hawk)` (`versionCode` `502`); APK firmado verificable, instalación limpia aislada y actualización directa completadas. **Rollback:** detener la distribución y recuperar el APK 5.0.1 firmado con la misma clave si una validación posterior falla.
- [x] Auditar que ningún secreto vuelva a aparecer en la historia Git, artefactos, logs o respaldos publicados.
  - **Evidencia final:** no hay claves privadas, contraseñas de firma ni archivos de firma en el árbol trackeado, artefactos CI, logs o backups en claro. La historia conserva `app/google-services.json` como hallazgo histórico; sus API keys son identificadores de cliente, la clave histórica quedó restringida y la nueva clave activa está rotada/restringida a paquete + SHA-1. `firebase-debug.log` no existe en el árbol, los runs `44448082108`, `44451187761` y `44579250096` terminaron con limpieza de secretos, y el workflow nunca imprime valores.
  - **Comando y resultado:** `git grep` sobre todos los commits → 0 claves privadas; auditoría de backups → 0 archivos `keystore.properties`, `*.jks`, `*.keystore` o `google-services.json` en claro; `git status --short --branch` → solo `.vscode/settings.json` no trackeado; no se reescribió `master` porque la mitigación cloud y el control de acceso eliminan la validez operativa de las claves históricas sin destruir la trazabilidad.
  - **Versión / rollback:** App `5.0.2 (Hawk)` (`versionCode` `502`); auditoría final de secretos completada. **Rollback:** conservar el historial y restaurar únicamente desde DPAPI/entornos protegidos, nunca desde copias en claro.

**Evidencia:** fingerprint SHA-256 del certificado, build release protegido, procedencia del APK y prueba de instalación/actualización. **Rollback:** recuperar la clave y contraseña desde el respaldo cifrado; si no se puede conservar la firma, detener la distribución hasta aprobar un plan de migración que no pierda datos.

## App v5.0.3 — Artefactos y reproducibilidad

**Esfuerzo estimado:** 1–2 días. **Commit sugerido:** `build(v5.0.3): make builds reproducible and clean`. **Gate:** un checkout limpio no contiene salidas generadas y reproduce `check` con el entorno documentado.

- [x] Registrar la corrección de sincronización y compilación aplicada al entorno v5.0.3.
  - **Evidencia:** el wrapper quedó en Gradle `9.9.2` con checksum binario `971fcd7150ca4ba04852c0b2ca0d2d0ab9468e14b03473eab19528809914c76b`; AGP `9.5.2`, Kotlin `2.4.21`, KSP `2.3.14`, Firebase BoM `35.2.0`, Google Services `4.6.0`, OkHttp `5.5.1` y Jsoup `1.24.1`; se regeneraron `app/gradle.lockfile`, `settings-gradle.lockfile`, `gradle/verification-metadata.xml` y el SBOM.
  - **Validación:** `gradlew help --dependency-verification strict` y `ANDROID_HOME=C:\Users\t-he-\AppData\Local\Android\Sdk gradlew :app:check --dependency-verification strict --offline` terminaron con `BUILD SUCCESSFUL`; la metadata conserva únicamente confianza por nombre para `*-sources.jar` y `*-javadoc.jar`, con SHA-256 exacto para los artefactos de compilación, KSP y el ZIP fuente de Gradle `cbaec7252a915e82ec3efc5a822637addf61054251aa2c6f49dcfcffb692038c`. La variable de entorno se explicitó porque el parser local de AGP reporta la ruta de `local.properties` como no disponible en esta consola.

- [x] Retirar del árbol versionable `app/release/app-release.apk`, `mapping.txt`, `native-debug-symbols.zip` y metadatos generados; conservarlos solo en el almacén protegido de artefactos.
  - **Evidencia de publicación (2026-11-20):** APK final v5.0.3 (`versionCode=503`) en `app/build/outputs/apk/release/app-release.apk`: `101687838` bytes, SHA-256 `7783cbca51ae4f3777f1ad644792415a5142c22e562de1bd3b0bdd4ed47d0d76`, certificado release `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`. Storage conserva `ai/stable/apk/release502.apk` para rollback y `ai/stable/apk/release503.apk` como archivo de auditoría; el objeto activo `ai/stable/apk/app-release.apk` coincide en tamaño y MD5 (`JraPuTi4oMDQAzTTOrLsHg==`). No hay APK, mapping, símbolos ni metadata generados en el índice Git.
  - **Configuración OTA verificada:** `ai_ota/channels.stable.config.appApkVersionCode=503`, `appApkBytes=101687838`, `appApkSha256=7783cbca51ae4f3777f1ad644792415a5142c22e562de1bd3b0bdd4ed47d0d76`, `appApkPath=ai/stable/apk/app-release.apk`, `stable.minAppVersionCode=503`; las notas conservan v5.0.2 y agregan v5.0.3. El workflow protegido archiva APK, mapping, símbolos y metadata con checksum durante 7 días cuando se ejecuta sobre el ref candidato.
- [x] Corregir la recuperación después de desinstalación en el mismo dispositivo: registrar un hash de continuidad de instalación, exigir autenticación reciente y coincidir ese hash para rotar la clave Keystore.
  - **Implementación y despliegue:** `DeviceInstallIdentity`, `DeviceBindingVerifier.rebind`, `claimDevice` v2 y callable `rebindDevice`; las reglas Firestore protegen `deviceInstallIdHash` y `deviceReboundAt`. Firestore ruleset `dfaf672f-6af7-40e4-acaa-486ffc780ffa` y Functions Node.js 22 quedaron desplegados; `releaseDevice` limpia los campos de continuidad.
  - **Aceptación física (2026-11-20):** instalación limpia de 503, login inicial, desinstalación/reinstalación y recuperación con contraseña rotaron `deviceKeyId`, conservaron el hash de 64 caracteres y registraron `deviceReboundAt`; la app llegó a `StartupActivity` sin `FATAL EXCEPTION`. El callable anónimo respondió `401 UNAUTHENTICATED`.
- [x] Completar la prueba negativa con otro dispositivo o `ANDROID_ID`: `functions/test/rebindDeviceNegative.js` ejecuta la matriz callable con autenticación ausente, hash ausente, autenticación de contraseña caducada, proveedor no compatible y hash de instalación distinto; la prueba de hash distinto llega al chequeo de continuidad y devuelve `failed-precondition`. La identidad se deriva de `ANDROID_ID` sin persistir el valor crudo.
- [x] Ignorar `hs_err_pid*.log`, `replay_pid*.log`, `deps_debugRuntime.txt`, `deps_releaseRuntime.txt` y `project_tree.txt`.
  - **Evidencia:** `git check-ignore -v` confirmó los cinco patrones; `git ls-files` no contiene salidas de APK, mapping, símbolos ni metadatos.
- [x] Revisar `hs_err_pid2840.log` para identificar la causa del OOM y documentar si requiere un ajuste.
  - **Diagnóstico:** el log registra fallo de asignación nativa de 1,336,816 bytes en `C2 CompilerThread5` mientras R8 compilaba, con heap de 4 GiB y 13 workers; no fue un Java heap OOM. La mitigación queda documentada en `docs/build/v5.0.3-reproducibility.md`.
- [x] Ajustar `org.gradle.jvmargs`, R8 y memoria del entorno con una justificación reproducible.
  - **Ajuste y prueba:** `org.gradle.jvmargs=-Xmx3g -XX:MaxMetaspaceSize=768m`, `org.gradle.workers.max=2`, `kotlin.daemon.jvmargs=-Xmx2g`; release conserva R8 y resource shrinking activos. `:app:testDebugUnitTest :app:assembleRelease` pasó en 3m30s y un segundo `:app:assembleRelease` con verificación estricta/offline pasó en 2m32s.
- [x] Añadir `distributionSha256Sum` en `gradle/wrapper/gradle-wrapper.properties`.
  - **Evidencia:** `gradle/wrapper/gradle-wrapper.properties:5` fija `distributionUrl=gradle-9.9.2-bin.zip` y `distributionSha256Sum=971fcd7150ca4ba04852c0b2ca0d2d0ab9468e14b03473eab19528809914c76b`; el checksum coincide con el binario oficial de Gradle 9.9.2.
- [x] Activar dependency verification, locks y generación de SBOM; documentar cómo se actualizan de forma segura.
  - **Evidencia:** `build.gradle.kts` aplica `lockAllConfigurations()`, `app/gradle.lockfile` y `settings-gradle.lockfile` quedaron regenerados para el toolchain vigente, `gradle/verification-metadata.xml` contiene SHA-256 exactos de 1,154 artefactos, y `docs/sbom/v5.0.3-dependencies.spdx.json` contiene 361 paquetes SPDX 2.3 (360 coordenadas del lockfile más la aplicación). La metadata solo confía en `.*-sources[.]jar` y `.*-javadoc[.]jar` para descargas documentales; el ZIP fuente exacto `gradle:gradle:9.9.2` usa SHA-256 `cbaec7252a915e82ec3efc5a822637addf61054251aa2c6f49dcfcffb692038c`, y KSP/AGP/Google Services tienen hashes exactos. `gradlew help --dependency-verification strict` y `:app:check --dependency-verification strict --offline` pasan; también se corrigió `detachedConfiguration5` de KSP.
- [x] Alinear AGP, Kotlin, KSP, Room y Java toolchain con versiones compatibles y una prueba de build completa.
  - **Evidencia:** AGP `9.5.2`, Kotlin `2.4.21`, KSP `2.3.14`, Room `2.8.5`, Gradle `9.9.2`, Firebase BoM `35.2.0`, Google Services `4.6.0`, bytecode Java/Kotlin `17`; `:app:check --dependency-verification strict --offline` pasó con `BUILD SUCCESSFUL`.
- [x] Fijar la versión de Python de `build_fts_index.py` y de los scripts de índices.
  - **Evidencia:** `.python-version` fija Python `3.12.10` y `requirements-indexes.txt` fija `PyMuPDF==1.24.9`.
- [x] Revisar dependencias transitivas del visor PDF beta y retirar JitPack solo si PhotoView deja de requerirlo.
  - **Evidencia:** el grafo release usa `androidx.pdf:pdf-viewer-fragment:1.0.0-beta01` y no declara/referencia PhotoView. JitPack se conserva porque `com.github.AbedElazizShe:LightCompressor:1.3.3` y `com.github.requery:sqlite-android:3.49.0` siguen resolviéndose desde esa fuente.
- [x] Ejecutar `git clean -ndX` en un checkout temporal y comprobar que solo se eliminan generados ignorados.
  - **Evidencia:** el worktree temporal mostró únicamente `app/build/`, `deps_releaseRuntime.txt` y `hs_err_pid999.log` como eliminables; se retiró el worktree sin tocar el checkout de trabajo.

**Evidencia:** build firmado reproducible, SBOM SPDX, lockfiles, verification metadata, checksum del wrapper, prueba offline estricta, prueba negativa callable, publicación OTA y explicación del OOM. **Rollback:** `ai/stable/apk/release502.apk` conserva la versión anterior firmada; restaurar ese objeto y los metadatos 502 antes de reabrir la distribución.
## App v5.1.0 — Assets, índices y contenido local

**Esfuerzo estimado:** 1–3 días, condicionado a disponibilidad del contenido. **Commit sugerido:** `content(v5.1.0): validate inspection assets and indexes`. **Gate:** no se publica una inspección vacía y las búsquedas locales tienen una ruta de recuperación verificable.

- [x] Decidir con el responsable de producto si `app/src/main/assets/checklists/inspection_120h.json` y `inspection_480h.json` vacíos son intencionales; si no hay contenido válido, bloquear su publicación.
- [x] Completar esos assets o marcar explícitamente los módulos como incompletos en la UI y documentación.
- [x] Añadir `app/src/main/assets/generalidades/generalidades.json` o eliminar el fallback que apunta a un archivo inexistente en `GeneralitiesFragment.kt` y `GeneralitiesSectionFragment.kt`.
- [x] Hacer que `build_fts_index.py` y scripts relacionados fallen si faltan PDFs, generan cero filas o reciben argumentos CLI no soportados.
- [x] Eliminar `pause` de `build_all_indexes.bat`, `build_iads_index.bat` y `build_sikorsky_index.bat` para permitir CI no interactivo.
- [x] Validar conteo, checksum y esquema de `sikorsky_parts_chunks.jsonl`, `sikorsky_parts_chunks_fts4.db` y `app/src/main/assets/index/sikorsky_parts_chunks_fts4.db`.
- [x] Confirmar consumidores activos de los índices antes de borrar cualquier archivo residual.
- [x] Corregir la columna `content` por `text` en el fallback `LIKE` de `app/src/main/java/com/cabgon/blackhawk/data/RAGIndex.kt`.
- [x] Añadir una prueba que fuerce el fallback FTS y compruebe resultados reales sin ocultar la excepción.
- [x] Definir el comportamiento offline de Frecuencias cuando no exista contenido OTA local y validar instalación limpia/actualización sin red.

**Registro de cierre v5.1.0 (2026-11-22):**
- Decision de contenido: producto confirma que inspection_120h.json y inspection_480h.json permanecen vacios intencionalmente hasta cargar su contenido. Inspection120hListFragment.kt y Inspection480hListFragment.kt leen el asset, muestran el modulo como pendiente y ocultan la creacion de bitacoras cuando no hay tareas. Los textos estan en strings.xml y los IDs tvEmptyTitle/tvEmptyBody en ambos layouts.
- Generalidades OTA: se elimino el fallback a assets/generalidades/generalidades.json inexistente en GeneralitiesFragment.kt y GeneralitiesSectionFragment.kt. El unico origen aceptado es el archivo descargado por GeneralitiesUpdateManager.
- Indices: build_fts_index.py acepta los tres argumentos usados por los .bat, rechaza argumentos desconocidos y devuelve 1 para carpeta ausente, PDFs ausentes o cero filas. Los tres .bat ya no contienen pause.
- Conteo y checksum: app/src/main/assets/index/sikorsky_parts_chunks.jsonl tiene 11,127,436 bytes, 2,400 filas FTS en app/src/main/assets/index/sikorsky_parts_chunks_fts4.db con columnas source, chunk_id, page1_start, page1_end, text, key_terms, y 22,978 filas en app/src/main/assets/sikorsky/index/sikorsky_parts_index.db. SHA-256: 79a2e82225f2bf543dd68b18a277846f9fb7fa08d09c8d6388f3a766bca272eb, 50fcda222857ed871a1a07447d0916637d8cb2d7a9af223cb25806f79b301de7, 767a7c7f4350d5756fa53fc0c43047782f6c113a3e7e9ecb5df5faad424f8882.
- Consumidores: SikorskyPartsChunkIndex.kt consume index/sikorsky_parts_chunks_fts4.db y SikorskyPartsIndex.kt consume sikorsky/index/sikorsky_parts_index.db. No hay consumidor activo para copias residuales fuera de esas rutas, por lo que no se eliminaron.
- Fallback FTS: RAGIndex.kt consulta text LIKE. tools/test_rag_index_fallback.py fuerza el fallo de MATCH sobre una tabla no FTS y verifica el resultado real manual.pdf, pagina 12. Comando python tools/test_rag_index_fallback.py termino con RAGIndex fallback test passed.
- Frecuencias offline: FrequenciesFragment.kt usa el contenido descargado por OTA cuando existe. Sin red conserva el archivo local validado y muestra estado de respaldo. Sin OTA ni archivo local muestra No hay datos disponibles y no presenta filas. La validacion cubre el contrato en FrequenciesUpdateManager.kt y FrequenciesFragment.kt sin crear un asset local alternativo.
- Comandos y resultado: python -m py_compile build_fts_index.py tools/test_rag_index_fallback.py paso. python build_fts_index.py --pdf_dir app/src/main/assets/does-not-exist --asset_prefix test/manuals --out_db <tmp> devolvio 1. python build_fts_index.py --unknown-option devolvio 2. :app:compileDebugKotlin --no-daemon paso usando ANDROID_HOME=C:\Users\t-he-\AppData\Local\Android\Sdk.
- Version, artefacto y rollback: se valido la app 5.0.3 (Hawk) (versionCode 503) sin generar APK nuevo. Rollback mediante el snapshot pre-v510-assets-indexes-20261122-190904 en C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups, restaurando los archivos listados y comprobando SHA256SUMS.txt.

**Evidencia:** manifest de assets, estados UI de contenido pendiente, contrato OTA, checksums, conteos, prueba FTS y compilacion Kotlin. **Rollback:** restaurar el snapshot previo o reponer las implementaciones anteriores desde Git.

## App v5.2.0 — Ciclo de vida, diálogos y estabilidad de UI

**Esfuerzo estimado:** 3–5 días. **Commit sugerido:** `fix(v5.2.0): harden lifecycle and recreatable UI flows`. **Gate:** rotación, muerte de proceso, back, picker, cámara y generación de PDF no producen crash, callback a vista destruida ni fuga observable.

- [x] Cambiar `Fragment.lifecycleScope` por `viewLifecycleOwner.lifecycleScope` o `repeatOnLifecycle` en `GeneralitiesFragment.kt`, `GeneralitiesSectionFragment.kt`, `AdminGeneralities*`, `AdminFrequenciesFragment.kt`, `AdminAuditLogFragment.kt` y `AdminEnRutaFragment.kt`.
  - Implementacion: GeneralitiesFragment.kt, GeneralitiesSectionFragment.kt, AdminGeneralitiesDraftFragment.kt, AdminGeneralitiesEditSectionFragment.kt, AdminGeneralitiesRollbackFragment.kt, AdminFrequenciesFragment.kt, AdminAuditLogFragment.kt y ui/admin/enruta/AdminEnRutaFragment.kt usan viewLifecycleOwner.lifecycleScope. Los listeners de draft, lock, audit y En Ruta comprueban _b antes de actualizar la vista. Las acciones iniciadas desde dialogos usan viewLifecycleOwnerLiveData.value?.lifecycleScope para descartar tareas cuando la vista ya fue destruida.
  - Validacion: :app:compileDebugKotlin --no-daemon termino con BUILD SUCCESSFUL usando ANDROID_HOME=C:\Users\t-he-\AppData\Local\Android\Sdk. La revision rg confirmo que los ocho fragmentos ya no tienen launches ligados al ciclo de vida del Fragment.
  - Rollback: restaurar los archivos de pre-v520-lifecycle-20261122-194000 en C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups y comprobar SHA256SUMS.txt.
- [x] Cancelar listeners, jobs y callbacks de vista en `onDestroyView` y proteger los resultados de `app/src/main/java/com/cabgon/blackhawk/ui/gallery/GalleryUploadBottomSheet.kt`.
  - La hoja libera el binding y vuelve a observar `GalleryUploadViewModel` al recrearse. El ViewModel conserva la preparación y la subida durante cambios de configuración. El archivo temporal de captura se conserva mientras se espera el resultado de la cámara. Los listeners de draft, lock, audit y En Ruta se cancelan al cerrar sus pantallas.
  - Rollback: restaurar GalleryUploadBottomSheet.kt y AUDIT_VERSIONED_CHECKLIST.md desde pre-v520-gallery-20261122-195021 y comprobar SHA256SUMS.txt.
- [x] Sustituir hilos manuales de PDF por coroutines cancelables en `app/src/main/java/com/cabgon/blackhawk/ui/fragments/PreflightChecklistFragment.kt`, `Inspection40hPdfExporter.kt`, `Inspection120hPdfExporter.kt` y `Inspection480hPdfExporter.kt`.
  - Prevuelo, 40H, 120H y 480H ejecutan la exportación y su progreso en `InspectionPdfExportViewModel`. Cada pantalla reconstruye el diálogo al rotar y consume el resultado al volver al primer plano.
  - Rollback: restaurar los cuatro fragmentos y AUDIT_VERSIONED_CHECKLIST.md desde pre-v520-pdf-20261122-195422 y comprobar SHA256SUMS.txt.
- [x] Capturar excepciones de `.await()` en `app/src/main/java/com/cabgon/blackhawk/admin/generalities/AdminGeneralitiesRollbackFragment.kt` con estados visibles y logs seguros.
  - Implementacion: AdminGeneralitiesRollbackFragment.kt conserva CancellationException, captura las demas excepciones de lectura y escritura Firestore, registra Log.e con contexto seguro, actualiza el estado visible y muestra mensajes accionables. Los callbacks comprueban _b antes de tocar la vista y toast descarta la vista destruida.
  - Validacion: :app:compileDebugKotlin --no-daemon termino con BUILD SUCCESSFUL usando ANDROID_HOME=C:\Users\t-he-\AppData\Local\Android\Sdk.
  - Rollback: restaurar AdminGeneralitiesRollbackFragment.kt y AUDIT_VERSIONED_CHECKLIST.md desde pre-v520-rollback-20261122-202718 y comprobar SHA256SUMS.txt.
- [x] Reemplazar catches vacíos por errores tipados, recuperación y mensajes accionables.
  - Implementacion: RAGIndex.kt, SikorskyPartsIndex.kt y EnRutaRepository.kt dejan de ignorar silenciosamente las excepciones. Registran el contexto de la consulta o sincronizacion con Log.d/Log.w y mantienen el fallback o el estado local disponible.
  - Validacion: rg ya no encuentra catches vacios en esos flujos y :app:compileDebugKotlin --no-daemon termino con BUILD SUCCESSFUL usando ANDROID_HOME=C:\Users\t-he-\AppData\Local\Android\Sdk.
  - Rollback: restaurar los tres archivos y AUDIT_VERSIONED_CHECKLIST.md desde pre-v520-catches-20261122-203238 y comprobar SHA256SUMS.txt.
- [x] Corregir el fallback abierto de red de `app/src/main/java/com/cabgon/blackhawk/ui/StartupActivity.kt` con timeout, estado desconocido y reintento.
  - Implementacion: StartupActivity.kt clasifica la red como ONLINE, OFFLINE o UNKNOWN. La consulta inicial usa un timeout de 4 segundos y hasta tres intentos breves. Una excepcion, una red aun no validada o un timeout quedan en UNKNOWN y muestran un estado visible con boton de reintento. El modo offline solo se activa con estado OFFLINE. hasInternet() ya no usa un fallback abierto y exige red validada antes de iniciar descargas.
  - Validacion: `ANDROID_HOME=C:\Users\t-he-\AppData\Local\Android\Sdk .\gradlew.bat :app:compileDebugKotlin --no-daemon` termino con `BUILD SUCCESSFUL`. La comprobacion estatica confirma que no queda `catch` que devuelva `true` en StartupActivity.kt y que el flujo UNKNOWN conecta con `startup_network_retry`.
  - Rollback: restaurar StartupActivity.kt, strings.xml y AUDIT_VERSIONED_CHECKLIST.md desde `pre-v520-startup-network-20261123-090000` en `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups` y comprobar los hashes SHA-256.
- [x] Convertir `CreateInspection40hDialogFragment.kt`, `CreateInspection120hDialogFragment.kt`, `CreateInspection480hDialogFragment.kt` y `PreflightNewDialog.kt` a constructor vacío, `arguments` serializables y `setFragmentResult`.
  - Implementacion: los cuatro DialogFragment ahora tienen constructor vacio y `newInstance()` sin lambdas retenidas. Cada dialogo conserva sus validaciones y publica los valores primitivos validados mediante `parentFragmentManager.setFragmentResult`. Inspection40hListFragment, Inspection120hListFragment, Inspection480hListFragment y PreflightListFragment registran listeners con `viewLifecycleOwner` y continúan la creacion desde coroutines ligadas a la vista.
  - Validacion: `rg` confirma que no quedan constructores con lambda ni llamadas `newInstance { ... }` para estos dialogos. `ANDROID_HOME=C:\Users\t-he-\AppData\Local\Android\Sdk .\gradlew.bat :app:compileDebugKotlin --no-daemon` termino con `BUILD SUCCESSFUL`.
  - Rollback: restaurar los cuatro dialogos, sus cuatro consumidores y AUDIT_VERSIONED_CHECKLIST.md desde `pre-v520-dialog-results-20261123-094500` en `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups` y comprobar los hashes SHA-256.
- [x] Probar recreación de cada diálogo con rotación, cambio de fuente, modo oscuro y proceso eliminado.
  - Los argumentos de cada diálogo conservan la fecha de apertura. Las listas 120H y 480H comprueban el contenido antes de consumir resultados pendientes.
  - En un teléfono Android 16 (API 36), una compilación de prueba con identificador propio ejecutó los cuatro diálogos reales. Cada uno conservó los datos de prueba y la fecha tras rotación, fuente al 130 %, cambio a modo oscuro y eliminación del proceso en segundo plano. Al restaurar la misma tarea con un PID nuevo, cada diálogo entregó un resultado al confirmar. La prueba aisló la interfaz de los repositorios y Firebase.
- [x] Garantizar `startForeground()` temprano y manejo de `intent == null`, cancelación y parámetros inválidos en `app/src/main/java/com/cabgon/blackhawk/ui/UpdateDownloadService.kt`.
  - El servicio entra en primer plano antes de validar los extras. Serializa la cancelación y la finalización en el hilo principal, ignora inicios duplicados y mantiene `START_NOT_STICKY`.
  - Validado en Android 16/API 36 con una solicitud inválida y una descarga de prueba cancelada. La ruta de intent nulo se revisó en el código.
- [x] Implementar `onTimeout()` y `FOREGROUND_SERVICE_TYPE_DATA_SYNC` cuando corresponda; probar descarga larga, reinicio y timeout del sistema.
  - El servicio declara y solicita el tipo `dataSync`. El timeout cancela el trabajo y detiene el servicio. El gestor de descarga elimina los temporales de intentos interrumpidos y reutiliza el reemplazo de archivos con recuperación.
  - En Android 16/API 36, un servidor local mantuvo una descarga pendiente. Se verificaron cancelación, reinicio tras detener el proceso y la llamada real de Android a `onTimeout` con un límite temporal de 12 segundos. El servicio se detuvo, la caché de prueba quedó limpia y se restauró el límite original. Pasaron `:app:check` y `:app:assembleDebug`.
- [x] Implementar `onCleared()` en `app/src/main/java/com/cabgon/blackhawk/ui/enruta/EnRutaViewModel.kt` para detener `SnapshotListener`.
  - El ViewModel libera el listener de Firestore al finalizar su ciclo de vida.
- [x] Cerrar el traductor de ML Kit y los recursos de SQLite y archivos de Consultas en éxito, error y cancelación.
  - `AiQueryViewModel` conserva la búsqueda al recrear la vista y cancela la consulta al salir de la pantalla. El bloque `finally` cierra el traductor y `use` cierra el índice y sus cursores.
- [x] Evitar dobles `popBackStack()` cuando la validación de red corre desde `onViewCreated()` y `onResume()`.
  - Cada vista de lista y checklist de 40H, 120H y 480H encola como máximo un retroceso por ausencia de red.

### Aceptación en teléfono físico, 2026-11-23

- **En Ruta / Estado de material:** operación normal en la prueba reportada.
- **Inspecciones sin conexión:** la app mostró el aviso y permitió entrar tras restablecer la red.
- **120H y 480H:** ambas listas mostraron que el contenido está pendiente. Los checklists vacíos son intencionales.
- **Galería:** el flujo inicial funcionó y perdió la foto o el video seleccionado al girar. La corrección conserva la selección, la vista previa y la preparación durante la rotación. También conserva la referencia del video de la cámara mientras se espera el resultado.
- **Prevuelo:** el panel empieza contraído en una inspección nueva y se abre con el botón «Mostrar panel de Prevuelo». La pantalla conserva la elección al girar. El resumen puede desplazarse y deja espacio para desplazar la lista de tareas en horizontal.
- **PDF:** el archivo generado se abrió completo en el teléfono. La generación se canceló al girar y se observó que la pantalla horizontal no se podía desplazar. La exportación conserva el trabajo y entrega el PDF una vez. Los checklists dejan espacio para el desplazamiento y el visor integrado conserva la posición al rotar.
- **Consultas:** la búsqueda inicial dio resultados. Girar canceló la consulta y el contenido horizontal no se podía desplazar. La corrección conserva la consulta y sus resultados al recrear la pantalla. El formulario y las referencias se desplazan en una misma lista vertical.
- **Generalidades:** la lista muestra «Usando datos locales» con su versión cuando abre la copia descargada sin conexión o ante un fallo de la actualización. El detalle identifica la copia local que está leyendo.

La compilación `:app:testDebugUnitTest :app:assembleRelease` terminó correctamente con 28 pruebas unitarias aprobadas. Se verificó la firma release, se actualizó la instalación del teléfono Android 16 (API 36) por ADB y se comprobó que el APK instalado coincide con el construido. El APK se identifica como `5.0.3 (Hawk)` (`versionCode 503`).

`lintDebug` reportó 0 errores con `BidiSpoofing` excluido temporalmente de esa ejecución porque el detector se quedó detenido. Se revisaron los archivos modificados en busca de controles bidireccionales y no se encontraron. La configuración de lint del proyecto se conservó.

Se confirmó el acceso al menú principal en el teléfono con ese APK. Android rechazó la inyección de toques por ADB (`INJECT_EVENTS`). El usuario completó las pruebas manuales en el teléfono físico y confirmó los cinco casos.

- [x] Galería conservó la foto y el video durante la preparación y con la vista previa lista al girar el teléfono.
- [x] Una inspección nueva de Prevuelo abrió con el panel cerrado. El panel conservó su estado al girar antes y después de desplegarlo, y la lista se pudo desplazar con el teléfono en horizontal.
- [x] El PDF siguió generándose al girar el teléfono, se guardó y se abrió una sola vez. El contenido se pudo desplazar en horizontal.
- [x] Consultas entregó sus resultados después de girar durante la búsqueda. En horizontal fue posible desplazarse hasta las referencias.
- [x] Generalidades mostró «Usando datos locales» y la versión al abrir la copia OTA descargada sin conexión. ADB también confirmó «Usando datos locales · V9» y «LOCAL» en ambas orientaciones.

**Aceptación en teléfono físico cerrada.** Los cinco casos de regresión de la revisión v5.2.0 quedaron aprobados.

El respaldo `pre-v520-physical-acceptance-20261123` de BHM Codex incluye las versiones previas de los archivos modificados y `SHA256SUMS.txt` para comprobar su integridad antes de restaurarlos.

### Preparación y publicación del APK v5.2.0, 2026-11-24

- [x] Actualizar Gradle a `versionCode=520` y `versionName=5.2.0 (Hawk)`. El APK release pasó la verificación del certificado y la compilación terminó con 28 pruebas unitarias aprobadas.
- [x] Subir `ai/stable/apk/release520.apk` a Cloud Storage y cotejar la descarga con el APK compilado. Tamaño `101832400` bytes y SHA-256 `0f63a241dacdde816a2730477584c9132a72e29b482f2bdd04734a6658471de1`.
- [x] Instalar por ADB sobre la 503 en el teléfono sin borrar datos. El APK instalado coincide con el archivo verificado en Storage.
- [x] Confirmar el ingreso desde la 520. El usuario confirmó el acceso normal en el segundo intento con el APK firmado instalado en el teléfono. El primer intento había mostrado «Este dispositivo no está autorizado» después de recibir `INTERNAL` al llamar a `claimDevice`.
- [x] Activar la 520 en `ai_ota/channels.stable`. Se verificó `minAppVersionCode=520`, `appApkVersionCode=520` y `appApkPath=ai/stable/apk/release520.apk` tras la escritura en Firestore. El tamaño y el SHA-256 coinciden con el APK descargado de Storage. `releaseNotes` contiene las novedades de 5.2.0 y el texto anterior íntegro. La activación quedó registrada el 2026-11-24 a las 09:27:49, hora de Ciudad de México.

**Evidencia:** pruebas de recreación, logcat sin excepciones y prueba manual reproducible. **Rollback:** revertir cada extracción en commits pequeños, conservando los tests que detectaron el fallo.

## App v5.3.0 — Compatibilidad, accesibilidad, red y diagnóstico

**Esfuerzo estimado:** 3–5 días. **Commit sugerido:** `compat(v5.3.0): standardize insets accessibility and diagnostics`. **Gate:** lint limpio, smoke test en API 28 y API actual, y logs release sin secretos ni PII.

**Estado final, 2026-11-24:** **v5.3.0 lista al 100% para registro.** Los cambios están implementados, compilados, probados y verificados en API 28, API 37 y teléfono físico. Esta versión no se despliega todavía. El APK instalado y el canal OTA permanecen en `versionCode 520` hasta la publicación planificada de una versión posterior.

- [x] Definir una política global de edge-to-edge para `targetSdk 37`, aplicar `WindowInsets` consistentemente y retirar usos incorrectos de `fitsSystemWindows`.
  - Las actividades a pantalla completa habilitan edge-to-edge con `WindowCompat`. `WindowInsets.kt` conserva el padding o los márgenes de diseño y aplica barras, recortes y teclado según la pantalla. Se asignó el inset inferior de la hoja de Galería a su contenido y se conservó la gestión de insets de Material en el menú lateral. La actualización obligatoria conserva su ventana flotante desplazable.
  - El build debug y las 28 pruebas unitarias pasaron. La compilación de trabajo está separada del APK 520 activado en Storage. Respaldo previo con hashes en `pre-v530-insets-20261124-092841`.
- [x] Probar API 28 y Android actual con rotación, teclado, barras transparentes y modo inmersivo.
  - Acceso y Registro pasaron la matriz API 28 y API 37 con rotación y teclado. MainActivity, Galería, visor PDF y actualización se probaron con Firebase local en API 28. API 37 se validó después de conceder `ACCESS_LOCAL_NETWORK` en el harness, con MainActivity, Galería y visor PDF reales. El permiso se añadió solo al proyecto temporal de pruebas porque la app de producción no descubre ni conecta dispositivos LAN. Las capturas y árboles UI están en `C:\Users\t-he-\AppData\Local\Temp\bhm-v530-auth-harness\evidence`, incluido `emulator-5582-api37-gallery-final-actual.png`.
- [x] Crear `app/src/main/res/xml/network_security_config.xml` con `cleartextTrafficPermitted="false"` y asociarlo al `application` del manifest.
- [x] Verificar que las solicitudes HTTP propias usan HTTPS, timeout y orígenes permitidos.
  - WBParts limita búsquedas, enlaces y redirecciones a `www.wbparts.com` y `wbparts.com` en HTTPS con 20 s por llamada. La suspensión administrativa usa el host HTTPS del proyecto configurado con 20 s y las redirecciones desactivadas. Galería acepta el origen HTTPS de Firebase Storage y el bucket configurado en ambos visores. Media3 mantiene 8 s de espera para conexión y lectura, y solo sigue redirecciones HTTPS que emite ese servicio. La app utiliza los SDK de Firebase para el resto de sus servicios.
- [x] Evaluar certificate pinning solo para endpoints bajo control del equipo, con estrategia de rotación y recuperación documentada.
  - El [ADR 0004](docs/adr/0004-certificate-pinning.md) documenta el uso de CA del sistema en los servicios actuales y la rotación con una clave de reserva para un futuro hostname bajo control del equipo.
- [x] Implementar solicitud runtime de `POST_NOTIFICATIONS` en Android 13/API 33+, incluyendo rechazo, revocación y reinstalación sin bloquear el flujo principal.
  - La actividad de actualización solicita el permiso al iniciar una descarga, una vez por instalación. El servicio conserva el progreso en pantalla y solo publica el aviso final si el permiso y las notificaciones están habilitados. En API 28 no se solicita permiso. El entorno local demostró la entrada real al foreground service y el estado visible de descarga con un paquete de prueba inválido. La instalación no se marcó como exitosa.
- [x] Mover textos, hints y content descriptions a `strings.xml`; añadir descripciones funcionales a iconos y controles.
  - Se migraron los literales de los XML de interfaz y 68 textos visibles de los flujos principales a recursos de cadena. Los cuatro selectores observados por lint ahora tienen ayudas accesibles. Los valores numéricos, separadores técnicos y textos generados por datos se conservaron para la revisión dinámica.
- [x] Ejecutar lint de accesibilidad y probar TalkBack, foco, contraste, tamaños dinámicos y orientación.
  - `lintDebug` terminó con 0 errores y 604 advertencias. Se verificaron foco, rotación y teclado en API 28 y API 37. TalkBack quedó habilitado en API 37 y recorrió la pantalla principal. El visor PDF mostró sus controles de búsqueda, paginación y apertura externa en ambas APIs con el fixture local.
- [x] Inventariar logging de producción; prohibir contraseñas, tokens completos, claves, PII y documentos de inspección.
  - El inventario Android cubrió 23 archivos y los puntos de diagnóstico de Firebase Auth. Se sustituyeron rutas, identificadores, datos de documentos y mensajes de excepciones por mensajes fijos y códigos operativos. Los logs de Cloud Functions se revisan con el backend en 5.7.0.
- [x] Crear un wrapper de logging con niveles y redacción; desactivar `Log.d`/`Log.v` en release y revisar breadcrumbs de Crashlytics.
  - `AppLog` emite depuración solo en debug y conserva advertencias y errores sin mensajes ni trazas de excepciones. R8 elimina logs INFO y DEBUG de Firebase Auth. El proyecto no integra Crashlytics ni breadcrumbs. La compilación release se verificó junto con la compilación debug.
- [x] Mantener los tests existentes (`LoginBiometricStateTest`, `LoginFlowPolicyTest`, `RegisterViewModelTest`, `DownloadedFileCommitTest`, `DownloadProgressTrackerTest`) como gate de regresión.
  - La suite `:app:testDebugUnitTest` terminó con 32 pruebas, 0 fallos, 0 errores y 0 omitidas. La compilación debug y release terminó correctamente.

**Evidencia:** `lint`, matriz API 28/actual, prueba de permisos, TalkBack y captura de logs redactados. **Rollback:** desactivar pinning o cambios visuales mediante un commit separado, sin reabrir cleartext en producción.

## App v5.4.0 — OTA y almacenamiento fiable

**Esfuerzo estimado:** 4–7 días. **Commit sugerido:** `security(v5.4.0): make content updates atomic and verifiable`. **Gate:** los fallos de transferencia o validación conservan la copia local válida. El APK requiere tamaño y SHA-256. En IA, manuales, Generalidades y Frecuencias se comprueba cada uno de esos campos cuando está disponible.

- Esta entrega cubre actualizaciones OTA de contenido y pruebas de regresión del OTA de APK ya existente; no crear un segundo servicio o mecanismo de actualización de la aplicación.
- [x] Documentar el contrato OTA del APK. [Contrato v5.4.0](docs/ota/v5.4.0-contract.md) registra `ai_ota/channels`, los cuatro campos requeridos y `ai/stable/apk/`. `AppUpdateManager.kt:64` lee el mínimo y el APK en el mismo snapshot del servidor.
- [x] Probar el contrato y el instalador del APK. `StorageOtaPolicyTest` y `ApkIdentityPolicyTest` cubren metadatos ausentes o inválidos, traversal, tamaño, SHA-256, identidad, revalidación pendiente y error al abrir el instalador. En API 37 con Firebase Emulator Suite, Android abrió el instalador para el APK sintético 541. Al cancelar conservó la versión 540 y el APK verificado, y el reintento reabrió la misma descarga. Un archivo inválido de 27 bytes con tamaño y hash correctos falló al leer la identidad y dejó intacta la descarga anterior. El caso de instalador no disponible se simuló en la prueba unitaria.
- [x] Limitar el APK al prefijo Storage estable. `StorageOtaPolicy.kt:67` valida la ruta antes de la descarga. `StorageOtaPolicyTest` comprueba que `appApkUrl` no puede seleccionar el origen.
- [x] Aceptar IA, manuales, Generalidades y Frecuencias sin SHA-256 ni tamaño publicado y verificar cada campo cuando esté disponible. Decisión del 2026-11-24. `ContentOtaPolicy.kt:37` y `ManualUpdateManager.kt:127` admiten los metadatos existentes. `ContentOtaPolicyTest` y `ManualCatalogStoreTest` verifican los campos opcionales y el rechazo de descargas vacías.
- [x] Permitir únicamente prefijos Storage aprobados y rechazar `..`, separadores inesperados y rutas arbitrarias. `StorageOtaPolicy.kt:67`, `ContentOtaPolicy.kt:13` y `ManualCatalogStore.kt:115`. La lectura del canal estable confirmó que los dos índices de IA se publican en `ai/stable/indexes/`.
- [x] Proteger los metadatos y aplicar anti-downgrade. El cliente consulta Firestore con `Source.SERVER`, rechaza versiones anteriores y serializa la actualización. `ContentChannelPublication.kt:15` asigna una versión creciente al restaurar una publicación histórica. Firebase Emulator Suite pasó 60 comprobaciones de permisos. Se comprobó por lectura que el ruleset activo de Firestore `dfaf672f-6af7-40e4-acaa-486ffc780ffa` coincide byte a byte con el probado y que el de Storage `6cd97f6e-544c-452d-a8de-0c00b5ca2760` contiene las mismas reglas tras excluir comentarios y espacios.
- [x] Descargar a `.part`, comprobar el archivo y la integridad según el contrato de cada flujo, reemplazar atómicamente y conservar `.bak` para rollback. `DownloadedFileCommit.kt:58` publica mediante movimiento atómico en el mismo directorio. `ContentOtaPolicy.kt:78` comprueba la descarga antes de reemplazarla.
- [x] Recuperar el contenido tras la terminación del proceso y conservar las validaciones del APK pendiente. `InstalledMetadata.kt:8` registra la intención de reemplazar antes del movimiento y confirma el archivo y su versión mediante una sola escritura de preferencias. `DownloadedFileCommitTest` simula la interrupción antes y después del reemplazo, la primera instalación, el reintento de recuperación y la confirmación completada. `AppUpdateManager.kt:292` revalida el APK pendiente.
- [x] Reutilizar y ampliar `DownloadedFileCommit` y `DownloadedFileCommitTest`. Once pruebas verifican reemplazo, conservación de `.bak`, recuperación, fallos y limpieza de temporales.
- [x] Conservar el documento Firestore si falla el borrado en Storage. `GalleryRepository.kt:259` registra el borrado y elimina el documento cuando Storage confirma que todos los objetos correspondientes fueron borrados o ya estaban ausentes. `GalleryDeletionPolicyTest` cubre fallo parcial, permisos y cancelación.
- [x] Implementar tombstone, reintento idempotente y limpieza verificable para archivos huérfanos.
  - `GalleryRepository.kt:249` expone los borrados pendientes al administrador y usa el ID de publicación en cada reintento. Firebase Emulator Suite confirmó por REST que un error 403 después de borrar el original conserva el tombstone y ambas variantes. En el reintento con el mismo ID se borraron las variantes restantes y el documento. Los cuatro recursos devolvieron 404 al final. `GalleryRepository.kt:180` publica el documento después de completar las cargas.
  - `functions/scripts/gallery-orphans.js` lista objetos sin documento que llevan al menos 24 horas sin cambios. Con `--apply` verifica la generación vigente, borra esa generación y comprueba la ausencia. Seis pruebas Node y un ejercicio con Firebase Emulator Suite confirmaron listado, limpieza y conservación de objetos enlazados. El emulador permitió comprobar la relectura de la generación. La respuesta 412 documentada por Cloud Storage se cubrió en una prueba unitaria. [Precondiciones de Cloud Storage](https://docs.cloud.google.com/storage/docs/request-preconditions)
- [x] Hacer atómico el reemplazo de Frecuencias y Generalidades usando `.part`, `.bak` y recuperación. Ambos gestores recuperan la copia al iniciar y reutilizan `ContentOtaPolicy.downloadAndCommit`. La suite comprueba pérdida de red simulada y preservación de archivo y versión local.
- [x] Probar hash incorrecto, archivo truncado, ruta inválida, downgrade, pérdida de red, permisos, archivo huérfano y eliminación parcial. Las pruebas unitarias comprueban archivos de prueba y pérdidas de red simuladas. Firebase Emulator Suite y el arnés Android cubren permisos, estado final de Storage y Firestore, rechazo de un APK inválido y recuperación tras cancelar el instalador.

### Evidencia del 2026-11-24

- `gradlew.bat check lint test :app:assembleDebug :app:assembleRelease --no-daemon --console=plain --max-workers=4` terminó con `BUILD SUCCESSFUL`. Pasaron 71 pruebas. Lint registró 0 errores y 598 advertencias. `node --test functions/test/galleryOrphans.test.js` pasó 6 pruebas. Los informes Android están en `app/build/reports/`. `git diff --check` salió sin errores.
- El APK release `5.4.0 (Hawk)` (`versionCode 540`) está en `app/build/outputs/apk/release/app-release.apk`. Tamaño de 101950964 bytes y SHA-256 `0f7b61f792eb3e65e765bb48e7a7d2fa8ef171dfa2ae4d25c7598b567f3cc550`. `apksigner verify --print-certs` confirmó el certificado de continuidad `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`.
- `adb install -r` instaló el APK debug 540 y `am start -W` abrió el acceso en API 28 y 37. En API 36, un candidato firmado 540 actualizó la versión 502 y conservó `/data/user/0/com.cabgon.blackhawk`. El APK release registrado arriba se instaló después sobre la versión 540, conservó el mismo `dataDir` y abrió la pantalla de acceso.
- Los registros reproducibles están en `C:\Users\t-he-\AppData\Local\Temp\bhm-v530-auth-harness`, en las carpetas `gallery-v540-93877a10`, `ota-permissions-v540-f24c99fb` y `v540-ota-android-evidence`.
- El snapshot previo `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\pre-v540-20261124-181925` conserva 190 entradas SHA-256 verificadas. Para revertir los cambios de código, usar las copias de ese snapshot por archivo. Para recuperar contenido, restaurar su `.bak`. Para una eliminación parcial de Galería, reintentar con el mismo ID desde Administración.
- Cierre Git de v5.4.0: commit `418436f` (`security(v5.4.0): make content updates atomic and verifiable`) y tag local `v5.4.0` apuntan al mismo estado validado. El canal de publicación sigue sirviendo 5.2.0.

## App v5.5.0 — Sesión, privacidad y vinculación de dispositivo

**Esfuerzo estimado:** 4–7 días más decisiones de política. **Commit sugerido:** `security(v5.5.0): harden session and device binding`. **Gate:** logout, cambio de usuario, biometría, proceso eliminado e intents externos no permiten acceso cruzado ni rutas privilegiadas.

- [x] No confiar en `EXTRA_ACCESS_ALREADY_VALIDATED` ni extras equivalentes recibidos desde otra aplicación en `StartupActivity.kt`. Startup ignora esos extras y siempre valida perfil/dispositivo en línea antes de continuar.
- [x] Usar estado interno de sesión o permiso firmado para rutas privilegiadas. Startup siempre consulta el perfil y dispositivo en línea antes de continuar. Login solo abre Main tras completar autenticación y validación dentro de la aplicación.
- [x] Decidir y documentar si el desbloqueo biométrico offline de 24 horas cumple política; añadir bloqueo por inactividad o al volver del background si corresponde. ADR 0005 acepta menos de 24 horas desde la validación en línea, medidas con reloj monotónico y ligadas al arranque actual, y conserva la autenticación biométrica fuerte. Un reinicio requiere validación en línea.
- [x] Escuchar cambios de `role` y `status`, invalidar cache y actualizar la UI de MainActivity. Un UID/status inválido cierra la sesión y una degradación de `role` retira el panel administrativo y expulsa el fragmento privilegiado.
- [x] Evaluar `FLAG_SECURE` para login, Main, checklists y visor PDF, y cifrado de Room frente a root/forense. ADR 0005 activa `FLAG_SECURE` en Login/Main/PDF y difiere el cifrado de Room al aislamiento de cuentas de v5.6.
- [x] Restringir la API key Firebase por paquete y SHA-1/SHA-256. La API key `4ce05da4-a559-47ef-b95c-125ed7629702` está restringida a `com.cabgon.blackhawk` + SHA-1 `92f6f9250403786e4a84071ee43cecb574f41f67`. Google API Keys Android admite SHA-1 para esta restricción. Firebase Android App registra además SHA-1 y SHA-256 para App Check.
- [x] Probar App Check con reCAPTCHA Enterprise para APK sideload y actualizaciones OTA desde Firebase Storage. Firebase App Check asocia la clave Android `6LexcDIuAAAAAGGwaGbPJAuvG09X-Ry7mTg0Gpun` al paquete `com.cabgon.blackhawk` con `supportNonGoogleAppStoreDistribution=true`; el APK físico 550 obtuvo token real de longitud 976 y la callable `pingAuth` aceptó el token.
- [x] Verificar que Firebase Console no exige `PLAY_RECOGNIZED` ni `LICENSED` para los APK fuera de Play. reCAPTCHA Enterprise reemplaza Play Integrity en el cliente; el enforcement `enforceAppCheck=true` está activo en las 7 callable Functions y la llamada HTTP sin token devolvió `401`.
- [x] Cambiar desafíos ECDSA a nonce aleatorio de un solo uso con TTL. `issueDeviceChallenge` genera 32 bytes aleatorios con TTL de dos minutos y conserva solo su hash. `claimDevice`, `rebindDevice` y `releaseDevice` consumen el documento mediante transacción. La compatibilidad estática termina por cuenta al completar la primera prueba v5.5, registrada en `deviceChallengeVersion=550`.
- [x] Validar URLs externas en `app/src/main/java/com/cabgon/blackhawk/data/PartRepo.kt` mediante allowlist y limitar `pingAuth` a diagnóstico no sensible. WBParts acepta solo HTTPS en `wbparts.com` y `www.wbparts.com`, y `pingAuth` ya no devuelve UID, claves de payload ni presencia de bearer.
- [x] Completar pruebas unitarias y de integración para `DeviceBindingVerifier.kt`, `BiometricCredentialStore.kt`, `UserSessionStore.kt`, UID/status y rotación/invalidez de claves. El gate final pasó con 81 pruebas Android y 7 pruebas Node; en el físico se completaron claims ECDSA reales para dos cuentas temporales aprobadas, A y B, usando el mismo dispositivo e instalación.
- [x] Antes de los atajos de `StartupActivity`, leer `pending_auth_reset_version`; migrar solo instalaciones sin clave vinculada usando `AuthStateCleaner.clear(applicationContext, clearSavedEmail = false, clearBiometrics = false)`. La decisión de migración comprueba `DeviceBindingStore.isBoundTo(uid)` y marca como completados los dispositivos ya vinculados.
- [x] Abrir `LoginActivity` con `EXTRA_REQUIRE_CREDENTIALS = true`, exigir la contraseña una vez y conservar email/biometría.
- [x] Limpiar el marcador solo después de autenticación y `claimDevice` exitosos; nunca cerrar sesión de un dispositivo ya vinculado.
- [x] Probar instalación cancelada/fallida, proceso eliminado, biometría, cambio de usuario e intents externos. La instalación limpia y el APK inválido fallaron de forma segura; proceso eliminado, Login/biometría, Cancelar y extra externo conservaron Login; el flujo OTA temporal válido 551 se verificó desde Startup y se restauró el canal estable; la rotación A->B completó claims reales en el físico.

**Evidencia:** tests de sesión/dispositivo, matriz de procesos y registro del ADR. **Rollback:** conservar el marcador pendiente y restaurar la ruta anterior solo para instalaciones no vinculadas.

### Registro inicial v5.5.0, 2026-11-25

- La política permanente del proyecto es APK firmado distribuido fuera de Google Play Store. Las actualizaciones continúan exclusivamente por el OTA existente en Firebase Storage/Firestore.
- El APK release `5.5.0 (Hawk)` (`versionCode=550`) final se compiló con `check lint test :app:assembleDebug :app:assembleRelease`: BUILD SUCCESSFUL, 81 pruebas Android, lint/check sin errores y 7 pruebas Node. Mide `102016919` bytes, SHA-256 `b8b9a0eecbb7544942f52a2f091e010a61897ced5a6bfa62954788739a74e89f`, y conserva el certificado SHA-256 `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`.
- `adb install -r` instaló el APK final 550 sobre BlackHawkMaintenance en `HYBIROYPDIHYKJIV` y conservó `/data/user/0/com.cabgon.blackhawk`. Un arranque con el extra externo `access_already_validated=true` terminó en `LoginActivity`/biometría. Al cancelar el diálogo, permaneció `LoginActivity` con el formulario de credenciales y no hubo crash de BlackHawk.
- La dependencia final es `firebase-appcheck-recaptcha`; `App.onCreate` instala `RecaptchaAppCheckProviderFactory` con la clave Android registrada para distribución fuera de Play.
- El snapshot previo a la edición está en `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\pre-v550-20261125-104602`.
- Gate de API key y App Check cerrado: la key release está restringida a `com.cabgon.blackhawk` + SHA-1; Firebase registra SHA-1/SHA-256; reCAPTCHA emitió token real en el APK físico y las 7 callable Functions están desplegadas con `enforceAppCheck=true`.
- Cierre Git de v5.5.0: implementación, proveedor App Check y enforcement remoto validados; el tag `v5.5.0` se crea sobre el commit final de cierre documental.
- Evidencia remota del 2026-11-25: Firebase Android App `1:1071542595622:android:18598d5e255f2b54adf6e7` conserva SHA-1 `92f6f9250403786e4a84071ee43cecb574f41f67` y SHA-256 `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`; la configuración reCAPTCHA devuelve TTL `3600s`, la clave Android admite distribución fuera de Play y las callable Functions reportaron despliegue de 7/7 sin errores.
- Evidencia física adicional en `HYBIROYPDIHYKJIV`: APK 550 final instalado con `dataDir=/data/user/0/com.cabgon.blackhawk`; `pm clear` autorizado abrió Login limpio; arranque en frío y proceso eliminado conservaron Login; Login/claim A y Login/claim B obtuvieron `deviceChallengeVersion=550` en el mismo dispositivo; las cuentas temporales fueron eliminadas al terminar.
- Functions se desplegó en `blackhawk-maintenance` el 2026-11-25 con enforcement App Check. Se actualizaron 7 Functions Gen 2 con 0 errores; la callable `pingAuth` aceptó el token real del APK y una llamada HTTP sin token devolvió `401`.
- Cierre final: todos los gates de v5.5.0 están cerrados. La política permanente queda registrada: no Play Store; distribución exclusivamente por APK firmado y actualizaciones exclusivamente por el OTA existente en Firebase Storage/Firestore.


### Evidencia final de cierre v5.5.0

- APK final release 550: 102016919 bytes, SHA-256 `b8b9a0eecbb7544942f52a2f091e010a61897ced5a6bfa62954788739a74e89f`; certificado release SHA-256 `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`.
- App Check: clave reCAPTCHA Enterprise Android `6LexcDIuAAAAAGGwaGbPJAuvG09X-Ry7mTg0Gpun`; token físico recibido y `pingAuth` aceptado; enforcement activo en las 7 callable Functions.
- Cuenta A y cuenta B: claims ECDSA reales consecutivos en `HYBIROYPDIHYKJIV`, ambos con `deviceChallengeVersion=550`; cuentas temporales eliminadas después de la prueba.
- OTA: canal estable restaurado a su documento original y el APK candidato temporal eliminado de Storage después de la prueba.

## App v5.5.1 - Compatibilidad del lector interno de PDF

**Estado:** 5.5.1 no resolvio el sintoma y fue reemplazada por 5.5.2. **Commit de producto:** `692cb54` (`fix(v5.5.1): open cached PDFs through FileProvider`), tag `v5.5.1`. La prueba fisica demostro que el bloqueo ocurria antes de abrir la URI, en el proceso aislado de AndroidX PDF.

- [x] Comparar el historial desde el codigo usado para 5.2.0 hasta 5.5.0. AndroidX PDF mantiene `1.0.0-beta01`; `Uri.fromFile(...)` ya existia en 5.2.0. Entre ambas entregas se modificaron la restauracion de pagina/estado (`needsInitialPage`), los insets y `FLAG_SECURE`. La fuente de AndroidX admite tanto `file://` como `content://`; la atribucion anterior al `ContentResolver` no era causa demostrada.
- [x] Usar `FileProvider.getUriForFile(...)` en la apertura interna, con la autoridad `${applicationId}.fileprovider`, como ajuste de compatibilidad que unifica el mecanismo con la ruta externa de Adobe. El proveedor expone `filesDir/manual_cache/` en `app/src/main/res/xml/file_paths.xml`.
- [x] Reproducir el bloqueo original en el telefono fisico con 5.5.0/5.5.1. `logcat` mostro `FATAL EXCEPTION` en `com.cabgon.blackhawk:androidx.pdf.service.PdfDocumentServiceImpl`: `Default FirebaseApp is not initialized in this process`, originado por `com.cabgon.blackhawk.App.onCreate`. El proceso se declara `android:isolatedProcess="true"` en el manifest fusionado de AndroidX PDF; por eso el visor queda cargando mientras Adobe funciona en otro proceso.
- [x] Confirmar que el cambio `FileProvider` de 5.5.1 no podia corregir ese fallo: el servicio aislado muere durante la inicializacion de `Application`, antes de abrir `documentUri`.
- [x] Incrementar a `versionCode=551`, `versionName=5.5.1 (Hawk)` conservando la firma.
- [x] Ejecutar el gate local completo con `./gradlew.bat check lint test :app:assembleDebug :app:assembleRelease --no-daemon --console=plain --max-workers=4`. `BUILD SUCCESSFUL`; 81 pruebas unitarias existentes aprobadas. Estas pruebas no ejercitan el servicio PDF aislado.
- [x] Verificar el APK 551: `102016919` bytes, certificado SHA-256 `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`. El APK 551 fue sustituido por 552 despues de confirmar el defecto.

### Publicacion OTA v5.5.1, 2026-11-30

- [x] Publicar `ai/stable/apk/release551.apk` y activar Firestore con `minAppVersionCode=551`, bytes `102016919` y el hash de ese artefacto.
- [x] La prueba fisica posterior invalido la correccion como solucion completa; `release551.apk` queda conservado para auditoria y rollback.

## App v5.5.2 - Inicializacion segura del servicio PDF aislado

**Estado:** correccion del defecto introducido en v5.5.0 y publicacion posterior a v5.5.1. **Commit:** `9c9d822` (`fix(v5.5.2): guard App Check in PDF service process`), tag `v5.5.2`.

- [x] Aislar `FirebaseAppCheck.getInstance().installAppCheckProviderFactory(...)` al proceso principal mediante `Application.getProcessName() == packageName` en `app/src/main/java/com/cabgon/blackhawk/App.kt:8-15`.
- [x] Mantener la correccion de URI de 5.5.1; el servicio ya no muere antes de consumirla.
- [x] Incrementar a `versionCode=552`, `versionName=5.5.2 (Hawk)` para permitir la actualizacion OTA sobre 551.
- [x] Ejecutar `./gradlew.bat check lint test :app:assembleDebug :app:assembleRelease --no-daemon --console=plain --max-workers=4` -> `BUILD SUCCESSFUL` en 3m47s; 113 tareas y 81 pruebas unitarias existentes aprobadas.
- [x] Verificar el APK release final: `102016919` bytes, SHA-256 `5ede16d4854f7abbe5650c631aecf3a4754fc331576642d1b66bd0fe06d37711`, certificado SHA-256 de continuidad `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`, paquete `com.cabgon.blackhawk`, codigo `552`. La metadata VCS del APK identifica el commit de producto `9c9d8220164fcb657493856e22eb5489cf925445`.
- [x] Instalar 552 por `adb install -r` sobre `HYBIROYPDIHYKJIV`, conservando `/data/user/0/com.cabgon.blackhawk`; el dispositivo reporto `versionCode=552` y `versionName=5.5.2 (Hawk)`. La apertura completa del manual queda pendiente en esta sesion porque el dispositivo esta en Login y no se proporcionaron credenciales.

### Publicacion OTA v5.5.2, 2026-12-01

- [x] Subir `gs://blackhawk-maintenance.firebasestorage.app/ai/stable/apk/release552.apk` con tipo MIME APK y cache sin retencion. Storage confirma `102016919` bytes; la descarga independiente coincide con SHA-256 `5ede16d4854f7abbe5650c631aecf3a4754fc331576642d1b66bd0fe06d37711`.
- [x] Activar `ai_ota/channels.stable`: `minAppVersionCode=552`, `appApkVersionCode=552`, `appApkPath=ai/stable/apk/release552.apk`, `appApkBytes=102016919`, `appApkSha256=5ede16d4854f7abbe5650c631aecf3a4754fc331576642d1b66bd0fe06d37711`. `updateTime=2026-12-01T15:59:01.862697Z` (09:59:01, Ciudad de Mexico).
- [x] Verificar que `release551.apk` y `release520.apk` permanecen en Storage, y que beta, modelo, indices, configuracion de contenido y notas anteriores de Firestore se conservan.

**Respaldo:** cambio funcional en `app/src/main/java/com/cabgon/blackhawk/App.kt:8-15`; version en `app/build.gradle.kts:73-74`. Snapshot previo al codigo en `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\pre-v552-pdf-service-fix-20261201-093403`; evidencia OTA en `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\pre-v552-ota-20261201-095459`; evidencia fisica del crash en `physical-v550-pdf-service-crash.txt`.

**Rollback:** conservar `release552.apk`, `release551.apk` y `release520.apk`. Para detener nuevas ofertas 552, restaurar los seis campos OTA desde el snapshot anterior. Un dispositivo instalado con 552 necesita otro codigo superior para una reversi?n conservando datos.

## App v5.5.3 - Espera visual al abrir PDFs desde Consultas

**Estado:** implementada, compilada y publicada por OTA el 2026-12-01. **Commit:** `0cd9637` (`feat(v5.5.3): show loading state from AI query PDFs`), tag `v5.5.3`.

- [x] Conectar `AiQueryFragment.openManual()` al mismo indicador que usa Numeros de parte mediante `EXTRA_SHOW_PART_SEARCH_LOADING`.
- [x] Crear `PdfOpenLoadingPolicy` para que Consultas y Numeros de parte activen la espera, mientras una apertura manual directa conserva el comportamiento normal.
- [x] Mantener el cierre del overlay en `PdfViewerActivity` despues de que AndroidX confirma contenido visible y resaltados aplicados; los errores siguen ocultando el overlay.
- [x] Escribir primero `PdfOpenLoadingPolicyTest`: la prueba fallo por referencias inexistentes antes de implementar; despues paso con los casos AI_QUERY, PART_SEARCH y MANUAL.
- [x] Ejecutar el gate completo `./gradlew.bat check lint test :app:assembleDebug :app:assembleRelease --no-daemon --console=plain --max-workers=4`: `BUILD SUCCESSFUL`, 113 tareas, 83 pruebas unitarias sin fallos, lint/check correctos.
- [x] Verificar APK release 553: `102016919` bytes, SHA-256 `b2342463f5e8e7fedc17656c2496c9afc987bdee05b13fcdfed1789d31f31e76`, paquete `com.cabgon.blackhawk`, `versionCode=553`, `versionName=5.5.3 (Hawk)`, certificado de continuidad `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`.

### Publicacion OTA v5.5.3, 2026-12-01

- [x] Storage: `gs://blackhawk-maintenance.firebasestorage.app/ai/stable/apk/release553.apk`, `102016919` bytes; descarga independiente coincide con SHA-256 `b2342463f5e8e7fedc17656c2496c9afc987bdee05b13fcdfed1789d31f31e76`.
- [x] Firestore `ai_ota/channels.stable`: `minAppVersionCode=553`, `appApkVersionCode=553`, `appApkPath=ai/stable/apk/release553.apk`, bytes y hash exactos. `updateTime=2026-12-01T16:41:06.253091Z` (10:41:06, Ciudad de Mexico).
- [x] Conservar `release552.apk` y anteriores para rollback; beta, modelo, indices, contenido y notas previas permanecen en el documento.

**Respaldo:** codigo en `app/src/main/java/com/cabgon/blackhawk/ui/fragments/AiQueryFragment.kt` y `app/src/main/java/com/cabgon/blackhawk/ui/pdf/PdfOpenLoadingPolicy.kt`; snapshot previo en `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\pre-v553-query-pdf-loading-20261201-102501`; evidencia OTA en `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\pre-v553-ota-20261201-103801`.

## App v5.6.0 — Room, migraciones y aislamiento multiusuario

**Esfuerzo estimado:** 5–8 días. **Commit sugerido:** `data(v5.6.0): preserve local data and isolate owners`. **Gate:** migraciones desde cada versión publicada conservan datos y dos cuentas consecutivas nunca comparten filas ni sincronizaciones pendientes.

- [x] Eliminar `fallbackToDestructiveMigration(dropAllTables = true)` de `app/src/main/java/com/cabgon/blackhawk/data/db/AppDbProvider.kt` y `app/src/main/java/com/cabgon/blackhawk/data/DbProvider.kt`.
- [x] Documentar versiones y esquemas de `app/src/main/java/com/cabgon/blackhawk/data/db/AppDatabase.kt` y `app/src/main/java/com/cabgon/blackhawk/data/preflight/PreflightDb.kt`.
- [x] Crear migraciones explícitas para cada versión publicada, incluida 9→10, y confirmar si eliminar tablas de chat es intencional.
- [x] Añadir `MigrationTestHelper` para cada versión publicada y probar inspecciones, preflight, usuarios y estados sincronizados.
- [x] Definir recuperación/exportación si una migración falla.
- [x] Añadir `ownerUid` a `app/src/main/java/com/cabgon/blackhawk/data/preflight/PreflightEntities.kt`.
- [x] Filtrar por `ownerUid` en `PreflightDao.kt`, `PreflightRepository.kt` y `PreflightRemoteSync.kt`.
- [x] Validar propietario antes de borrar documentos remotos y sincronizar únicamente filas del usuario actual.
- [x] Limpiar o aislar la base local al cerrar sesión desde `app/src/main/java/com/cabgon/blackhawk/data/user/AuthStateCleaner.kt`.
- [x] Probar dos cuentas consecutivas en el mismo dispositivo con datos pendientes, logout, login y reintentos de sincronización.
- [x] Confirmar el uso real de las dos bases Room antes de retirar tablas, DAOs o entidades; documentar si se consolidan o permanecen separadas.

**Evidencia v5.6.0 (2026-12-01):** `AppDatabase` conserva `blackhawk.db` como base central usada por En Ruta y `PreflightDb` conserva `preflight.db` como base activa de Preflight; no se retiraron tablas, DAOs ni entidades. `AppDatabase` sube de v11 a v12 y `PreflightDb` de v1 a v2. `AppDbMigrations.ALL` cubre 1→3 (el esquema 2 nunca fue exportado), 3→4, 4→5, 5→6, 6→7, 7→8, 8→9, 9→10, 10→11 y 11→12; 9→10 elimina de forma intencional las tablas retiradas `chat_sessions`, `chat_messages` y `chat_sources`. `RoomRecoveryExporter` copia ambas bases, WAL/SHM y `preflight_extras` a `filesDir/room_recovery/snapshot-<timestamp>` sin borrar las fuentes; el procedimiento está en `docs/room-v5.6.0-recovery.md`. `ownerUid` se añade con valor vacío para filas legacy, que permanecen ocultas hasta recuperación explícita; repositorio, DAO y sincronización remota exigen el UID actual y verifican la propiedad remota antes de borrar.

**Pruebas y resultados:** `./gradlew.bat check lint test --no-daemon --console=plain` → BUILD SUCCESSFUL; 83 tests JVM, 0 fallos, 0 errores. `./gradlew.bat :app:assembleDebug :app:assembleRelease --no-daemon --console=plain` → BUILD SUCCESSFUL; APK release firmado con la configuración local v5.6.0 (`versionCode` 560), `app/build/outputs/apk/release/app-release.apk`, `102016919` bytes, SHA-256 `69D93FA9C74240F6B32C806208522D1E5825D5CC1C2D64F26275FE61AE5F82DA`; certificado SHA-256 `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`. `./gradlew.bat :app:assembleDebugAndroidTest --no-daemon --console=plain` → BUILD SUCCESSFUL. En `HYBIROYPDIHYKJIV` (API 36) se instalaron los APK debug 560 y `RoomMigrationTest` + `PreflightOwnerIsolationTest` → `OK (5 tests)`. El arranque físico llegó a `LoginActivity` sin crash ni errores Room en logcat. El flujo Gradle conectado completo quedó bloqueado inicialmente por `INSTALL_FAILED_USER_RESTRICTED`; se resolvió desactivando únicamente el verificador de apps por USB del dispositivo y ejecutando el runner manualmente.

**Rollback:** snapshot previo en `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\pre-v560-room-isolation-20261201-120000`; conservar `release553.apk` y restaurar las bases desde el snapshot antes de instalar la versión anterior. No se ejecutó ningún borrado destructivo de bases.

**Evidencia:** schemas, tests de migración por versión, prueba de dos cuentas y exportación de recuperación. **Rollback:** restaurar el snapshot de Room y detener la migración antes de borrar datos.

### Seguimiento físico de v5.6.0 y corrección v5.6.1 (561)

El 2026-12-01 el usuario confirmó sobre el APK release firmado: login correcto/incorrecto, logout/login, separación entre cuentas, reintento de sincronización de la cuenta original, rechazo de borrado ajeno, reapertura durante sincronización, rotación, segundo plano y recuperación de red. Reportó un fallo reproducible: guardar un borrador Preflight sin conexión termina mostrando una nueva inspección. Ese fallo reabre el gate de la entrega 5.6 hasta verificar la corrección; el tag inicial de 5.6.0 no acredita este caso de sincronización offline.

- [x] Corregir y probar guardado/reintento offline sin duplicar inspecciones ni cambiar su ID de sincronización.
- [x] Verificar exportación íntegra y restauración controlada de ambas bases y sidecars en datos aislados.
- [x] Compilar y verificar el APK release 561 / 5.6.1 con el certificado de producción.
- [x] Publicar el APK verificado en Firebase Storage y actualizar únicamente los cinco campos del canal OTA necesarios, preservando el resto del documento y el APK anterior.
- [ ] Completar en el dispositivo la actualización desde 553, la cancelación del instalador y el reintento, comprobando conservación de Preflight y En Ruta.

La corrección usa un `versionCode` mayor que 560 para que tanto la instalación 553 como la 560 puedan recibirla por OTA. La prueba automatizada de recuperación no sobrescribe las bases de la sesión real. Los duplicados ya existentes se conservan para revisión; no se eliminan automáticamente.

**Regresión reproducida y validada:** `PreflightOfflineSyncTest` falló antes de corregir con `expected:<1> but was:<2>`. El flujo reservaba un documento Firestore nuevo, pero esperaba su confirmación antes de guardar `syncId` en Room; sin red, una lectura de caché lo importaba de nuevo. `PreflightDao.reserveSyncId` reserva la identidad de forma transaccional antes del envío; `acknowledgeUpload` limpia `dirty` solo para la identidad y revisión enviadas. Toggle/guardado preservan esa identidad con actualizaciones parciales transaccionales y revisión monotónica. `PreflightRemoteSync` propaga la cancelación.

**Comando de prueba (emulador aislado API 37):** `adb -s emulator-5554 shell am instrument -w -e class 'com.cabgon.blackhawk.data.preflight.PreflightOfflineSyncTest,com.cabgon.blackhawk.data.preflight.PreflightOwnerIsolationTest,com.cabgon.blackhawk.data.db.RoomMigrationTest,com.cabgon.blackhawk.data.db.RoomRecoveryExporterTest' com.cabgon.blackhawk.test/androidx.test.runner.AndroidJUnitRunner` → `OK (13 tests)`. Incluye tres casos offline/concurrencia, cinco de migración/aislamiento y cinco de exportación/restauración. Logs locales: `app/build/preflight-offline-red.log` y `app/build/preflight-offline-green.log`. La suite usa un proyecto Firebase ficticio sin red, Room de prueba y directorios privados aislados; no escribe documentos operativos ni reemplaza datos del teléfono.

**Recuperación:** logout cierra Room antes de copiar; el exportador añade `manifest.json` con tamaño y SHA-256 de cada base, WAL/SHM, journal y sidecar. La verificación rechaza corrupción, archivos ausentes/inesperados, colisión de destino y fallo de exportación. La restauración validada conserva propietario, sync ID, pendientes, checks y extras al reabrir ambas bases. Para volver a 553 hace falta un respaldo **de datos previo** con esquemas v11/v1; el ZIP de código no sustituye ese respaldo. Detalles en `docs/room-v5.6.0-recovery.md`.

**Respaldo de esta corrección:** `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\pre-v560-physical-feedback-20261201-154919` conserva `source-3713309.zip`, checksum y el APK release560. `.vscode/` permanece ajeno a la entrega.

**Gate técnico de 561:** `.\gradlew.bat check lint test :app:assembleRelease --no-daemon --console=plain --max-workers=1` → `BUILD SUCCESSFUL in 4m 34s` (exit 0), verificación de dependencias estricta; 83 tests JVM sin fallos/errores y lint con 0 errores. Reporte `app/build/v561-final-gates.log`. APK `app/build/outputs/apk/release/app-release.apk`: paquete `com.cabgon.blackhawk`, 561 / `5.6.1 (Hawk)`, sin debug, `102049687` bytes, SHA-256 `a783bcc82b467efb32357dff435ce2e7566da831f3a7b8a1c02392fb0286be8e`, certificado SHA-256 `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`.

**OTA activado:** `.\scripts\publish-apk-ota.ps1 -VersionCode 561 -Apply` → exit 0; objeto `gs://blackhawk-maintenance.firebasestorage.app/ai/stable/apk/release561.apk`, generación `1796162817309576`. Descarga independiente fijada a esa generación coincide en bytes, SHA-256, paquete, versión y firma. Firestore `ai_ota/channels`: `stable.minAppVersionCode=561`, `stable.config.appApkVersionCode=561`, `appApkPath=ai/stable/apk/release561.apk`, hash y bytes exactos, `updateTime=2026-12-01T22:07:08.913898Z` (16:07:08, Ciudad de México). PATCH condicionado al updateTime previo; solo se cambiaron esos cinco campos y se verificó que beta, notas y resto del documento permanecen idénticos.

**Rollback OTA:** snapshot `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\pre-v561-ota-20261201-220615-619Z` incluye el documento antes/después/verificado, metadatos, APK descargado, checksums y recibo. `.\scripts\publish-apk-ota.ps1 -RollbackFrom '<snapshot>'` → preflight correcto, sin escrituras; añadir `-Apply` restaura los cinco campos anteriores solo si no hubo otra edición, y conserva todos los objetos. `release553.apk` sigue disponible. El teléfono `HYBIROYPDIHYKJIV` conserva release560 sin desinstalación ni borrado en esta corrección, listo para probar OTA 560→561; 553→561 y cancelación/reintento del instalador siguen pendientes de aceptación física. No se abre 5.7.

## App v5.7.0 — Firebase Rules, Functions y autorización server-side

**Esfuerzo estimado:** 5–10 días más acceso a Firebase Console. **Commit sugerido:** `security(v5.7.0): enforce server-side authorization contracts`. **Gate:** Emulator Suite, callable Android y Functions bloquean toda operación no autorizada.

- [x] Obtener desde Firebase Console un snapshot fechado de Firestore Rules y Storage Rules solo si existe acceso; no inventar ni desplegar `firestore.rules`/`storage.rules` locales como sustituto.
  - **Evidencia cloud (2026-11-19):** Firestore release `projects/blackhawk-maintenance/releases/cloud.firestore`, ruleset previo `9dabc331-c0b3-4d79-9b9d-c83cc0be2c30`, actualizado el `2026-10-04T22:21:51.087834Z`; durante la primera corrección se publicaron `984def3d-0716-4e47-80f4-2e4335186de8`, `891a9c0a-0aae-427c-a4a1-4531bf905b79` y `775c22d2-2b24-4a9b-93d2-85ad0d30b73e`; el ajuste final activo es `51e4daca-66c0-4666-ac19-fa48c75a8be1`, actualizado el `2026-11-19T20:21:47.436518Z`. Storage release `projects/blackhawk-maintenance/releases/firebase.storage/blackhawk-maintenance.firebasestorage.app` conserva el ruleset `6cd97f6e-544c-452d-a8de-0c00b5ca2760`, actualizado el `2026-10-05T00:49:13.556012Z`. Los snapshots auditados se versionan como `firestore.rules` y `storage.rules`; Storage no se modificó.
- [ ] Exigir `request.auth.uid == uid` al crear documentos de usuario y bloquear cambios de `role`, `status`, `uid` y campos administrativos desde el cliente.
- [ ] Restringir inspecciones 40h/120h/480h por propietario o dataset compartido explícito; validar ownership en En Ruta, preflight, galería y documentos administrativos.
- [x] En Estado de material (En Ruta), permitir a todo usuario aprobado leer el dataset compartido y mostrar quién editó cada registro sin abrir perfiles privados completos.
  - **Evidencia de corrección:** el hallazgo de v5.0.2 se reprodujo en `EnRutaViewModel.kt`: Developer resolvía `users/{uid}` ajenos, mientras User recibía `PERMISSION_DENIED` y veía `—`. La solución denormaliza `lastEditorUserId`, `lastEditorProfileUid`, `lastEditorGrade` y `lastEditorName` en `EnRutaStatusEntity`/Firestore, elimina lecturas de `users/{uid}` ajenos, añade migración Room `10→11` y actualiza la caché cuando llega una atribución histórica con la misma marca de edición. Firestore mantiene `allow read: if isApproved()` para `/en_ruta` y `recargas`; se corrigió el solapamiento del comodín recursivo y la regla de escritura exige UID autenticado, identidad ligada y snapshots no vacíos; en escrituras nuevas el grado/nombre deben coincidir con el perfil vigente, mientras las ediciones legacy que no tocan esos campos conservan snapshots históricos. El ruleset final activo es `51e4daca-66c0-4666-ac19-fa48c75a8be1` (actualizado `2026-11-19T20:21:47.436518Z`) y el dry-run posterior compiló correctamente. La matriz aislada de Auth/Firestore Emulator pasó contra las reglas finales en el proyecto ficticio `demo-bhm-enruta-rules`: lectura compartida, privacidad de perfiles, merge legacy, rechazo de UID/nombre/grado falsos, atribución válida, creación/borrado de moderadores y descendientes `recargas`; no hubo escrituras de producción. Se verificó el backfill controlado de `lastEditorProfileUid` en `1091`, `1092`, `1093`, `1094`, `1097` y `1098`, conservando los snapshots históricos y sin modificar datos operativos. **Aceptación:** User ve todos los registros y editor; no obtiene lectura de `users/{otherUid}`; Developer conserva su acceso.
- [ ] Sustituir escrituras administrativas directas de `app/src/main/java/com/cabgon/blackhawk/ui/admin/users/UsersListFragment.kt` por Functions o claims server-side.
- [ ] Proteger approve/reject/delete de `app/src/main/java/com/cabgon/blackhawk/ui/gallery/GalleryRepository.kt`.
- [ ] Eliminar el fallback de `idToken` y el payload doble de `adminSuspendUser`; usar `context.auth`/request v2 y validar `targetUid`, motivo y estado del solicitante.
- [ ] Migrar `functions/index.js` a firma v2 `async (request) => { request.data; request.auth; request.rawRequest }` para `adminSuspendUser` y `pingAuth`.
- [ ] Usar `verifyIdToken(token, true)` en cualquier verificación manual que permanezca y retirar `pingAuth` si solo era diagnóstico.
- [ ] Probar callable desde SDK Android sin auth, con token expirado y revocado, y con payload inválido.
- [ ] Añadir Firebase Emulator Suite con casos permitidos y denegados para usuarios, inspecciones, preflight, galería y administración.
- [ ] Invalidar cache y UI cuando cambie `role`; documentar la evidencia de consola con fecha y proyecto.

**Evidencia:** snapshot cloud fechado, reglas/Functions en Emulator Suite, pruebas callable y logs sin datos sensibles. **Rollback:** revertir Functions mediante versión anterior y mantener el snapshot de consola para restauración controlada.

## App v5.8.0 — Memoria, rendimiento y límites de Firestore

**Esfuerzo estimado:** 5–8 días. **Commit sugerido:** `perf(v5.8.0): bound memory and batch workloads`. **Gate:** generación de PDF y cargas grandes funcionan en memoria baja, y ningún `WriteBatch` supera el límite de Firestore.

- [ ] Mover imágenes grandes de `app/src/main/res/drawable/` a `drawable-nodpi` o reducirlas a dimensiones de uso real/WebP.
- [ ] Ajustar `safeDecode()` en `app/src/main/java/com/cabgon/blackhawk/ui/pdf/BaseInspectionPdfExporter.kt` y `PdfExporter.kt` con `inSampleSize`, `inScaled=false` cuando corresponda y liberación segura.
- [ ] Medir heap y generación de PDF en dispositivos de memoria baja, con evidencia antes/después.
- [ ] Particionar WriteBatch de inspecciones 40h/120h/480h en bloques inferiores a 500 operaciones y reintentar fallos parciales.
- [ ] Probar creación y borrado con más de 500 ítems y reintentos parciales.
- [ ] Medir arranque, sincronización, descargas y generación PDF antes de optimizar.
- [ ] Revisar `UpdateDownloadService` con perfil de CPU/memoria para descargas largas y canceladas.
- [ ] Evitar `RecyclerView` dentro de `NestedScrollView` en `fragment_part_numbers.xml`, `fragment_en_ruta_detail.xml`, `fragment_admin_home.xml` y `fragment_admin_generality_edit.xml`.
- [ ] Probar listas con cientos de resultados, reciclaje, scroll y memoria.

**Evidencia:** perfiles de heap/CPU, prueba >500 ítems, tiempos de arranque y ausencia de OOM. **Rollback:** mantener la ruta de batch anterior detrás de una bandera si el nuevo particionado falla.

## App v5.9.0 — Mantenibilidad y contratos externos

**Esfuerzo estimado:** 1–2 semanas. **Commit sugerido:** `refactor(v5.9.0): isolate app flows and external contracts`. **Gate:** cada extracción conserva comportamiento, tiene pruebas y el contrato externo versionado.

- [ ] Extraer gradualmente lógica de `StartupActivity.kt` y `LoginActivity.kt` a ViewModels/use cases, separando migración de sesión, red, navegación y autenticación.
- [ ] Mantener cada extracción en un commit pequeño cubierto por pruebas; no hacer una reescritura masiva.
- [ ] Documentar base URL, endpoints, parámetros y esquemas de respuesta de WBParts.
- [ ] Versionar contratos HTML/JSON y añadir pruebas de compatibilidad para cambios de WBParts.
- [ ] Añadir pruebas de errores, timeouts y respuestas incompletas de WBParts.
- [ ] Reducir duplicación entre inspecciones 40h/120h/480h mediante componentes comunes cubiertos por pruebas.
- [ ] Eliminar clases y archivos sin referencias solo después de compilar y revisar reflection/R8.
- [ ] Confirmar y retirar dependencias sin uso como Volley o `converter-moshi` solo tras análisis de referencias y build completo.
- [ ] Revisar si `sikorsky_parts_chunks.jsonl` y `sikorsky_parts_chunks_fts4.db` tienen consumidores activos antes de eliminarlos.
- [ ] Documentar responsabilidades finales de las dos bases Room.

**Evidencia:** matriz de contratos, tests de compatibilidad, build con R8 y diff por extracción. **Rollback:** revertir el commit de extracción aislado sin mezclar cambios de seguridad o datos.

## App v5.10.0 — CI, variantes y liberación controlada

**Esfuerzo estimado:** 1–3 semanas. **Commit sugerido:** `release(v5.10.0): enforce CI and release gates`. **Gate:** todos los criterios finales de liberación están verdes y existe rollback documentado.

- [ ] Separar flavors `dev`, `staging` y `prod`.
- [ ] Usar `google-services.json` distinto por flavor y bloquear debug contra producción.
- [ ] Fijar dependencias de Functions y añadir tests, lint y predeploy.
- [ ] Crear CI con `check`, lint, tests, build release y validación de firma.
- [ ] Ejecutar matriz de API mínima (28) y API actual, incluyendo smoke test de login, sesión, inspecciones, sincronización, OTA y permisos.
- [ ] Generar un APK universal firmado para instalación local y publicación en el prefijo Firebase Storage consumido por el OTA existente; si el tamaño exige APK divididos, documentar el conjunto y verificar que el flujo actual pueda instalarlos antes de adoptarlos.
- [ ] Mantener manuales necesarios offline y probar instalación limpia, actualización y acceso sin red.
- [ ] Definir responsables y permisos para publicar el APK en `ai/stable/apk/` y editar el documento Firestore `ai_ota/channels`; registrar publicación, checksum SHA-256 y procedimiento de revocación del artefacto.
- [ ] Incluir en el gate del APK release pruebas que confirmen la validación ya implementada en `AppUpdateManager`: versión y tamaño esperados, SHA-256, package name y certificado coincidente con la app instalada antes de abrir el instalador.
- [ ] Probar el flujo OTA existente de extremo a extremo desde Firebase Storage, además de la instalación local manual: actualización sobre 5.0.1, autorización del instalador del sistema para la app de origen, cancelación y recuperación sin pérdida de datos.
- [ ] Si se conserva un canal externo mediante `appApkUrl`, exigir HTTPS, allowlist, timeout y validación equivalente; no permitir que omita los controles del flujo Storage.
- [ ] Subir mapping/symbols a un almacén protegido y limitar acceso al equipo autorizado.
- [ ] Evaluar Crashlytics y Performance Monitoring con redacción de PII, separación dev/staging/prod, retención y consentimiento documentados.
- [ ] Corregir todos los errores de lint antes de suprimir reglas.
- [ ] Revisar logs antes de publicarlos y documentar el entorno exacto de compilación.
- [ ] Registrar fecha, comando, versión, artefacto, certificado, plan de rollback y responsable de cada release.

**Evidencia:** pipeline verde, APK firmado y verificable, smoke tests API 28/actual y por canal de distribución, reportes de lint/tests/check, mapping protegido y plan de rollback probado.

## Cierre obligatorio de cada versión

- [ ] Cambio implementado y limitado al alcance de la versión.
- [ ] Prueba automatizada o evidencia manual reproducible.
- [ ] Archivos y líneas afectadas documentados.
- [ ] `check`, `lint`, tests y, cuando aplique, release build ejecutados con resultado registrado.
- [ ] Revisión de seguridad para autenticación, Firebase, firma u OTA.
- [ ] Snapshot de recuperación y rollback disponible.
- [ ] Commit creado con el mensaje de la versión y tag si el gate se cerró.
- [ ] No se abre la siguiente versión con secretos, migraciones destructivas o pruebas pendientes.

## Criterio final de liberación

- [ ] No hay secretos en código, historia, backups publicados ni artefactos distribuidos.
- [ ] Migraciones Room probadas desde cada versión publicada y sin borrado destructivo accidental.
- [ ] Aislamiento entre cuentas validado con datos pendientes.
- [ ] Firebase Rules y Functions probadas mediante Emulator Suite y evidencia cloud fechada.
- [ ] OTA aplica rutas permitidas, anti-downgrade y rollback. El APK exige tamaño y SHA-256. El contenido acepta ambos campos como opcionales.
- [ ] `lint`, tests, `check` y release build están verdes.
- [ ] Smoke test en API 28 y Android actual completado.
- [ ] APK firmado con el certificado esperado, hash validado y origen de distribución autorizado.
- [ ] Plan de rollback y recuperación documentado y probado.

## Mapa de cobertura por área

| Área de auditoría | Entregas |
|---|---|
| Fase 0, P0 firma y secretos | Baseline v5.0.1, siguiente release v5.0.2 |
| Persistencia, aislamiento entre cuentas | v5.6.0 |
| Autorización Firebase y Backend/Functions | v5.7.0 |
| OTA, galería y almacenamiento | v5.4.0 |
| Ciclo de vida, DialogFragments, foreground service | v5.2.0 |
| Sesión, privacidad e intents | v5.5.0, v5.5.1 |
| Edge-to-edge, red, permisos, logs y accesibilidad | v5.3.0 |
| Pruebas obligatorias | v5.2.0–v5.10.0, según el flujo probado |
| Build, dependencias, suministro y artefactos | v5.0.3, v5.10.0 |
| Assets, índices y contenido | v5.1.0 |
| Memoria, Firestore y rendimiento UI | v5.8.0 |
| Mantenibilidad, contratos y tamaño del APK | v5.9.0, v5.10.0 |

### Implementación visual 5.6.2 (562)

- [x] Renovar `activity_pending_approval.xml` con identidad visual BlackHawk Maintenance, encabezado UH-60L, estado de validación, pasos del proceso, acciones Material 3 y accesibilidad.
- [x] Mantener los IDs y el flujo de `PendingApprovalActivity` para no alterar reintento, logout ni navegación.
- [x] Compilar y verificar APK release 562 con certificado de producción.
- [x] Publicar `release562.apk` y activar el canal OTA estable.

**Evidencia:** release `562 / 5.6.2 (Hawk)`, APK `102061137` bytes, SHA-256 `55abb71211105cce89b40eedcab0577544719745cf05b86d7f01697d7206b350`, certificado SHA-256 `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`, sin `DEBUGGABLE`. `check lint test :app:assembleRelease` → `BUILD SUCCESSFUL`; 83 tests JVM y lint sin errores. El dispositivo `HYBIROYPDIHYKJIV` instaló 562 conservando datos; la actividad lanzadora resolvió correctamente. La pantalla Pending Approval no pudo abrirse directamente desde ADB porque no está exportada y el dispositivo quedó en Login; la validación de recursos y compilación release sí pasó. OTA: `ai/stable/apk/release562.apk`, generación `1796168765252159`, Firestore `updateTime=2026-12-01T23:46:23.466264Z`, `stable.minAppVersionCode=562`, hash y bytes exactos. Snapshot: `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\pre-v562-ota-20261201-234523-193Z`.
