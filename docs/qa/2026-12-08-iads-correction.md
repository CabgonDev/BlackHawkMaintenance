# Corrección de IADS y verificación de Storage

Fecha: 8 de diciembre de 2026. Proyecto: `C:\Users\t-he-\AndroidStudioProjects\BlackHawkMaintenance`.

La integración conserva el buscador `RAGIndex`, `AiQueryViewModel`, los adaptadores existentes, el visor y `ManualCache`. IADS utiliza el paquete completo offline: se descargan el índice y todos los PDFs. Antes de iniciar, se informa el tamaño pendiente y que esos archivos son necesarios para consultar todo el paquete sin conexión; se mantiene el aviso si la conexión cambia a datos móviles.

## Datos e integridad

- Carpeta fuente: `C:\Users\t-he-\OneDrive\Desktop\IADS`.
- 4,610 WPs aprobados por `.iads_manifest.json`, más `loepwp.pdf`, fuera del corpus de búsqueda.
- Los 4,611 PDFs físicos están verificados en Storage mediante tamaño, MD5 y CRC32C del servidor, además de SHA-256 de metadata contrastado con hashes locales calculados desde los archivos.
- Se creó `iads/manuals/loepwp.pdf` con precondición de objeto inexistente. Se descargó para verificar también su SHA-256.
- `G00017-1-1520-237.pdf` ya tenía los bytes correctos, pero su SHA de metadata era incorrecto. Se respaldaron objeto y metadata, y se corrigió solo la metadata con precondiciones de generación/metageneración.
- No se borraron los 23 manuales ni el manifiesto anteriores.

El catálogo del APK contiene 4,610 entradas, versión `2026120801`, tamaños y SHA-256 completos; mide 1,594,474 bytes. Su SHA-256 es `6f58283a653501e9d9a572acdd9fb049250b62c5840968f0b00c0f966b71ae4c`.

El índice compatible contiene `pages_fts(text, page, manual)`, con 30,170 páginas y 4,610 rutas PDF. Todas las páginas almacenadas están dentro de los límites del PDF correspondiente y comienzan desde 1. No hubo páginas sin texto extraíble ni PDFs sin entradas. Hay 11,237 páginas que también contienen imágenes; la indexación utiliza el texto extraíble, sin OCR del contenido rasterizado.

Artefacto: `app/build/audit-iads-correction/blackhawk_iads_fts.db`, 65,265,664 bytes; SHA-256 `8d6aa763989d705b8fc813b4a8d980278de8f409b23ec9611781f823022fcde5`. No se duplica dentro del APK: lo instala el mecanismo OTA existente en `filesDir/blackhawk_iads_fts.db`.

## Cambios Android

- `ManualCatalogStore` carga el catálogo integrado con el mismo parser Moshi usado por OTA. Descarga, comprobación offline y visor comparten su resolución.
- Un catálogo antiguo de capítulos no oculta los WPs de la versión integrada. OTA compatible tiene prioridad para entradas coincidentes y conserva el resto de la base integrada.
- IADS lee `iads/manuals/workpackages_manifest.json`, con límite de 4 MiB. Sikorsky conserva `manifest.json`, su límite de 50 KB y su respaldo persistido. El endpoint antiguo IADS permanece disponible para APKs anteriores.
- El catálogo se guarda después de completar la descarga sin errores. Si una actualización queda parcial, el visor puede recuperar un `.bak` que coincida con el catálogo activo. Los errores de recuperación muestran un mensaje controlado.
- Los hashes JSON nulos se interpretan correctamente como ausencia, y los hashes publicados inválidos se rechazan.
- El lector rechaza esquemas incompatibles antes de declarar la búsqueda disponible. El inicio también exige un índice compatible para considerar completo el paquete local.
- Manuales se oculta y bloquea para IADS, incluido historial y restauración. Las pantallas hijas válidas de otros módulos conservan su restauración. Sikorsky sigue mostrando Manuales.
- Los resultados IADS conservan una identidad por ruta: el número de publicación `237` ya no agrupa todos los WPs bajo un único título genérico.
- Se retiraron el loader JSON duplicado, el índice alternativo y la segunda caché LRU que no consumía el visor.

## Validación

Evidencia completa en `app/build/audit-iads-correction/`:

- 19 pruebas Python de selección de corpus, esquema, páginas, texto real de fixtures, generación atómica, preservación ante fallos y sincronización de Storage con precondiciones.
- 144 pruebas JVM, incluidas regresiones de catálogo, SHA nulo y recuperación de PDF tras una actualización parcial.
- Cinco pruebas instrumentadas de catálogo/esquema/identidad en el dispositivo físico `HYBIROYPDIHYKJIV`.
- Aceptación completa en emulador y teléfono con la app separada `com.cabgon.blackhawk.dev`, conectada únicamente a servicios Firebase locales `demo-bhm-dev`. Se usaron los 4,610 PDFs reales.
- Descarga y verificación completa, 73 referencias en la consulta de aceptación, apertura mediante la fila real de resultados y restauración de navegación IADS/Sikorsky.
- Tras reiniciar el proceso y desactivar la red, búsqueda y apertura desde caché aprobadas. Se restauraron los ajustes de red anteriores. Las sesiones autenticadas de QA fueron preparadas como fixtures; estas pruebas no afirman una nueva validación del flujo de contraseña/biometría.
- Lint de desarrollo: 0 errores, 607 advertencias del proyecto. Los logs distinguen las compilaciones fallidas por memoria de la ejecución final.
- Compilación final firmada de producción y desarrollo aprobada, junto con las 144 pruebas JVM. Lint de producción: 0 errores y 602 advertencias.
- La comprobación offline final del teléfono usó la consulta en español «sistema hidráulico», obtuvo 100 referencias y abrió `iads/manuals/G00002-11-1520-237.pdf` en la página solicitada (1).

La prueba extensa requiere invocación explícita con `iadsQaStage=download|offline|cleanup`; está excluida de la ejecución CI general, igual que la aceptación extensa existente de Sikorsky.

## Publicación y recuperación

El índice nuevo se publica como objeto versionado `ai/stable/indexes/iads_fts_2026120801.db` y el catálogo completo como `iads/manuals/workpackages_manifest.json`. Las cargas se verifican mediante descarga y SHA-256 antes de activar el canal. La activación actualiza solo `stable.indexes.IADS` en una transacción con comprobación de concurrencia; Sikorsky y los campos de APK se preservan.

El recibo `publication-receipt.json` registra el estado real de carga/activación y las generaciones. Los manifiestos/canales existentes y el APK original del teléfono se respaldan antes de sustituirlos. No se debe revertir un índice instalado a una versión menor: para recuperar un artefacto anterior se publica con una versión nueva superior y metadata consistente.

La activación está completada y se verificó por lectura posterior que el único cambio del canal fue el índice IADS. El APK de producción corregido está instalado en el teléfono, con la misma identidad de firma y conservación de datos por actualización (`install -r`). Mide 88,511,055 bytes y su SHA-256, comprobado también sobre el APK instalado, es `929248cf85d207a19b890c6567203e398e6c2423e61380b22d992b7d97358ed0`.

Respaldo fuente previo: `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\pre-iads-correction-20261208-112736\proyecto-antes.tar.gz`, SHA-256 `12DD8D76296D88FAB0273F9D15D54ECB748C3F459983587E07367A862C6093B5`.

Ese directorio contiene también `cloud-objects/`, `cloud-publication/`, el respaldo de la app dev del emulador anterior a QA y `production-device-before/`. Es únicamente una ubicación de recuperación; los cambios fuente se hicieron directamente en el proyecto real.

Se preservaron `.claude/`, `.vscode/` e `IADS_IMPLEMENTATION_SUMMARY.md`, que ya estaban sin seguimiento al iniciar.
