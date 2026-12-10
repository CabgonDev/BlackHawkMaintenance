# Títulos IADS e instalación física

Fecha: 8 de diciembre de 2026. Base: `49eb30b`, conservando los cambios RPSTL de esta sesión.

## Problema y corrección

La reproducción en el teléfono mostró la consulta «luces de posición no encienden», 100 referencias y el encabezado `G00030-1-1520-237`, repetido en la fuente de una referencia a página 18. `ResultsAdapter` devolvía explícitamente el basename para IADS aunque el catálogo ya contenía el título.

El mismo archivo corresponde a **Advisory Warning System Description and Data**. Los resultados ahora reciben un mapa de títulos cargado una sola vez por ViewModel, en IO, desde `ManualCatalogStore`. El título se guarda en cada fila para conservarlo al expandir/contraer y al recrear la pantalla. Encabezados y referencias usan el título; las referencias permiten varias líneas para que el título y la página sean legibles.

La agrupación, los stable IDs, la apertura y la caché siguen identificando cada PDF mediante su ruta. Se prueban dos WPs reales con el mismo título para evitar que se agrupen por nombre. Ante un título ausente o vacío se utiliza el nombre del archivo.

El visor actualiza su título después de resolver el catálogo, tanto al abrir como al restaurar un PDF, y utiliza ese título en el diálogo de descarga.

## Respaldo y dispositivo

Proyecto real verificado: `C:\Users\t-he-\AndroidStudioProjects\BlackHawkMaintenance`.

Respaldo previo: `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\pre-iads-titles-20261208-140527\proyecto-antes.tar.gz`, SHA-256 `4CABD3E06ED290CE271882DB6F5E50FE30BA5C64A34ECEA018BCE29A5F92DDC9`.

El subdirectorio `device-before/base.apk` conserva el APK instalado antes de la actualización: 88,511,055 bytes; SHA-256 `929248cf85d207a19b890c6567203e398e6c2423e61380b22d992b7d97358ed0`.

Teléfono autorizado: `HYBIROYPDIHYKJIV`, modelo `23090RA98G`, API36. Paquete `com.cabgon.blackhawk`, versión 5100 / 5.10.0 (Hawk). Certificado SHA-256 comprobado: `024db26301133f4ac627a26f89169d11d0000ca535e631e1d9965ee3c8ec1b28`.

## Validación e instalación

- Las pruebas JVM del proyecto: **144 aprobadas**, sin fallos ni errores.
- Las pruebas instrumentadas offline: **15 aprobadas**, incluidas las de resultados reales G00030, títulos iguales G00024/G00025, fallbacks de catálogo y regresiones del flujo offline de números de parte. Emulador API28; Wi-Fi y datos se restauraron.
- Lint de desarrollo: **cero errores**, 608 advertencias del proyecto. `assembleProdRelease` concluyó correctamente y se verificó la firma APK v2 con el certificado esperado.
- APK de producción: `app/build/outputs/apk/prod/release/app-prod-release.apk`, 93,500,482 bytes; SHA-256 `fba71ccd77904d572765bcee6df6ff4dcb4cf738a0a9e7d2aa6f72e2615abe43`.
- La compilación de producción contiene exactamente `assets/iads/index/iads_parts_index.db`, SHA-256 `4785e29d31ec1237307838e0276776ad92ee61bdd8caefdb59af92bbc39f9236`, junto con el catálogo de 4,610 PDFs. No incluye temporales del generador.
- Instalado con éxito mediante `adb install -r` en `HYBIROYPDIHYKJIV` (`23090RA98G`). El teléfono mantiene `com.cabgon.blackhawk`, versión 5100 / 5.10.0 (Hawk). El SHA-256 del `base.apk` recuperado tras instalar coincide exactamente con el APK construido: `fba71ccd77904d572765bcee6df6ff4dcb4cf738a0a9e7d2aa6f72e2615abe43`. Se mantuvo el certificado existente.

Evidencia en `app/build/audit-iads-titles/`: `instrumentation-offline.log`, `android-validation.log`, `production-final.log`, `production-signature.log`, `preinstall-receipt.json` y `device-after-base.apk`. El teléfono quedó en el launcher después de la actualización; no se automatizó la pantalla de inicio de sesión. Al abrir la app, el catálogo IADS mostrará el título completo, conservará cada PDF por su ruta y las referencias podrán ajustarse a varias líneas.
