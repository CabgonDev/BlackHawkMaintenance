# Números de parte IADS desde RPSTL

Fecha: 8 de diciembre de 2026. Base: `49eb30b`. Proyecto: `C:\Users\t-he-\AndroidStudioProjects\BlackHawkMaintenance`.

## Alcance y fuente

La pantalla de números de parte abría siempre el índice SIKORSKY, incluido cuando el paquete seleccionado era IADS. La integración debe elegir un índice de partes propio por paquete y conservar WBParts, agrupación de resultados, visor, caché y resaltado existentes.

Corpus local aprobado: `C:\Users\t-he-\OneDrive\Desktop\IADS\.iads_manifest.json`, entradas `status=done`. El catálogo integrado conserva las rutas canónicas `iads/manuals/<archivo>.pdf`.

- RPSTL de mantenimiento, publicación `-1`: WP2560–WP3807, 1,248 PDFs y 7,055 páginas físicas. Incluye introducción, figuras y materiales a granel.
- RPSTL de aviónica, publicación `-11`: WP4480–WP4605, 126 PDFs y 416 páginas físicas.
- Total: 1,374 PDFs y 7,471 páginas. Las introducciones explican las columnas; no son filas de partes.

La figura debe obtenerse de la fuente; el identificador del archivo no equivale necesariamente al número de figura. Las columnas cambian de posición entre páginas. Hay continuaciones y repeticiones parciales al paginar, y variantes con el mismo item que deben conservarse. NSN ausente se conserva ausente.

## Referencias contrastadas

`R00006-1-1520-237.pdf`, WP2561, página física 2, figura 00-6, item 5, CAGEC `1UUM8`:

- `SG9PC128SME1I`, NSN `7025-01-590-8759`.
- `SG9PC256SME1I`, NSN `7025-01-590-8773`.
- `SG9PC512SME2I`, NSN `7025-01-590-8593`.

`R00008-1-1520-237.pdf`, WP2563, página física 5: item `1+`, N/P `MS21044N3`, CAGEC `80205`, NSN `5310-00-877-5797`. El N/P `D38999/26WA35PN` aparece al final de esa página y continúa en la página 6.

## Recuperación y límites

Respaldo previo: `C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\pre-iads-rpstl-20261208-133226\proyecto-antes.tar.gz`.

SHA-256: `F5A26683696736A0EE99473C2F8BF8097BF04E16DDDB58196EEAE459847DE78F`. Listado del archivo y hash verificados antes de editar. Las carpetas `.claude/`, `.vscode/` y el archivo `IADS_IMPLEMENTATION_SUMMARY.md` preexistentes se preservan.

No se modifica el índice OTA de búsqueda general ni se publican cambios en Firebase. La descarga en el dispositivo físico queda fuera de estas pruebas; la validación Android se realiza sobre una aplicación de desarrollo en emulador.

## Implementación

- `tools/generate_iads_parts_index.py` selecciona los 1,374 WPs RPSTL del manifiesto aprobado. Lee las columnas mediante coordenadas y anclas SMR/CAGEC, ajusta la geometría por página y conserva las variantes. Separa UOC de la descripción y normaliza el formato NSN. No infiere datos faltantes ni indexa las referencias de la descripción como N/P principal.
- Asset independiente: `app/src/main/assets/iads/index/iads_parts_index.db`, 19,324,928 bytes, SHA-256 `4785e29d31ec1237307838e0276776ad92ee61bdd8caefdb59af92bbc39f9236`. No se sustituye el índice `pages_fts` de consultas generales.
- Resultado: 46,969 anclas fuente, 152 repeticiones de paginación consolidadas y **46,817 filas**; 25,494 combinaciones N/P-CAGEC. Hay 30,938 filas con NSN y 15,879 sin NSN. Cero anclas rechazadas y cero avisos de NSN irregular. Los únicos WPs sin filas son las dos introducciones y WP2944, explícitamente borrado.
- `SikorskyPartsIndex` reutiliza su contrato exacto → parcial → FTS con assets, archivos locales y preferencias separados por paquete. El valor predeterminado de su API conserva SIKORSKY. La copia se valida antes de su instalación atómica y se recupera una caché dañada desde el asset.
- `PartNumbersFragment` selecciona el paquete activo. La búsqueda local y WBParts se ejecutan en paralelo; un fallo del índice se distingue de una consulta sin coincidencias. La carga y el cierre del índice respetan la destrucción de la vista y las consultas en curso.
- El adaptador agrupa por ruta, muestra WP/título, figura e item y distingue ocurrencias por ID de fila. Conserva el visor existente, la página física 1-based y las consultas para resaltado.

La generación no aplica OCR a las figuras. La auditoría independiente contrastó N/P, CAGEC y NSN de cada una de las 46,817 filas con el texto de su página física: cero discrepancias. Un segundo recuento independiente obtuvo exactamente las mismas 46,969 anclas por archivo, incluidos los códigos SMR PR/PZ.

La consolidación también exige compatibilidad de aplicabilidad UOC y cantidad. Conserva cuatro pares de ocurrencias distintas en WP2583, WP2592, WP2679 y WP3071 aunque compartan N/P, NSN y descripción. Las cuatro cantidades nulas restantes se contrastaron con celdas QTY vacías y se conservan nulas.

## Regeneración

Desde la raíz del proyecto, con las dependencias de `requirements-indexes.txt`:

```powershell
python tools/generate_iads_parts_index.py --source-root 'C:\Users\t-he-\OneDrive\Desktop\IADS' --manifest 'C:\Users\t-he-\OneDrive\Desktop\IADS\.iads_manifest.json' --output app/src/main/assets/iads/index/iads_parts_index.db --coverage-report app/build/audit-iads-parts/coverage.json
```

No ejecutar el generador simultáneamente con el empaquetado Android: la generación atómica utiliza archivos temporales junto al destino. El empaquetado final comprueba que solo se incluya el DB definitivo.

## Validación

Evidencia en `app/build/audit-iads-parts/`:

- 33 pruebas Python aprobadas: 19 existentes y 14 nuevas, con fixtures de PDF, muestras del corpus real, columnas desplazadas, continuaciones, materiales a granel, códigos PR/PZ, variantes de UOC/cantidad y preservación del artefacto anterior ante fallos.
- 144 pruebas JVM aprobadas, sin fallos ni omisiones.
- Compilación de desarrollo y del APK instrumentado aprobadas. Lint de desarrollo: cero errores y 608 advertencias del proyecto.
- Integridad SQLite y FTS aprobada. `independent-corpus-audit.json` contiene el contraste de cada fila contra su página PDF.
- 12 pruebas instrumentadas aprobadas en `emulator-5558`, API28, con Wi-Fi y datos desactivados durante la ejecución. Cubren consultas exactas/normalizadas/parciales, NSN y descripción; aislamiento y reapertura de ambos paquetes; recuperación de caché dañada; rutas/páginas inválidas; conservación de los cuatro pares UOC/QTY; catálogo y búsqueda general; pantalla real, expansión del WP, intent del visor y recreación. Los ajustes de red del emulador se restauraron.
- Empaquetado final de desarrollo y producción aprobado. Se comprobó por SHA-256 que ambos APKs incluyen exactamente el DB final y ningún archivo temporal del índice.
- APK de producción: `app/build/outputs/apk/prod/release/app-prod-release.apk`, 93,500,514 bytes; SHA-256 `33999ce1974c6024e19d69604c7642f8b408230299d2db13cb580a4e1c4dfc08`. Firma verificada con `apksigner` (v2). No se instaló en el teléfono durante la descarga de manuales.

Registros finales: `python-final.log`, `android-validation-final.log`, `final-packaging-verified.log`, `instrumentation-offline-final.log`, `production-signature.log`, `completion-receipt.json` e `independent-corpus-audit.json`. La captura `iads-parts-flow.png` muestra la consulta y los metadatos locales reales de WP2561.

La prueba de pantalla utiliza el fragmento y adaptador reales en un host exclusivo de debug, sin autenticación preparada. Intercepta el intent del visor para comprobar ruta, página y resaltado; no constituye una prueba nueva del renderizador PDF ni del inicio de sesión. El host no se incluye en producción.
