# Publicar catálogos e índices de manuales por OTA

El pipeline crea releases coherentes de manuales, catálogo, FTS general y números de parte. Los releases son completos por paquete: cada manifiesto editorial enumera **todos** los manuales de la versión que se va a activar. La app que entiende `stable.contentReleases` debe instalarse primero (versión mínima de contenido actual: `minAppVersionCode=5101`). APKs anteriores ignoran ese puntero y conservan sus rutas/manifiestos OTA legacy.

El proyecto real mantiene las fuentes, generadores y documentación. Build y publicación se hacen en el PC/servidor del operador; el Android de cada usuario solo descarga el release publicado. No hay trigger Firebase desplegado en el repo. `watch` es un publicador local supervisado: publica mientras el proceso esté encendido y disponga de las credenciales y permisos necesarios; no es una función serverless ni una garantía de ejecución cuando el PC está apagado.

## Manifiesto editorial aprobado

Guarda el JSON fuera del bucket, junto al corpus editorial:

```json
{
  "schemaVersion": 1,
  "package": "IADS",
  "manuals": [
    {
      "id": "R00008-1-1520-237",
      "remotePath": "iads/manuals/R00008-1-1520-237.pdf",
      "title": "Repair Parts and Special Tools List, WP 2563",
      "source": "R00008-1-1520-237.pdf",
      "wpNumber": "2563",
      "partsMode": "iads-rpstl"
    },
    {
      "remotePath": "iads/manuals/G00001-1-1520-237.pdf",
      "title": "Manual técnico",
      "source": "G00001-1-1520-237.pdf",
      "partsMode": "none"
    }
  ]
}
```

`source` es relativo a `--source-root` y debe permanecer dentro de esa carpeta. Para publicar un release completo, agrega allí todas las entradas que deben quedar disponibles; una entrada omitida no permanece en el catálogo nuevo.

Cada manual declara cómo se alimenta la base de partes:

- `none`: no extrae filas de esa publicación; mantiene filas heredadas cuando se suministra su DB base y catálogo con SHA verificado.
- `iads-rpstl`: solo para el extractor de columnas RPSTL IADS ya auditado. Declara `wpNumber` y un título apto para el extractor. Si el extractor reporta filas rechazadas o avisos, no se publica hasta revisar el PDF/fixture y corregir el proceso; no se aceptan filas parciales silenciosas.
- `approved-rows`: admite un archivo `partsRows` JSON o CSV con filas revisadas. Campos: `page,pn_raw,cagec,nsn,desc,fig,item,fig_label,smr,uoc,qty`; `page` es la página física de 1 base. `fig` es entero opcional. Los demás campos opcionales son texto. El manual se fija al `remotePath` del elemento editorial y `pn_norm` se deriva de `pn_raw`.

Para incluir una DB de partes existente, `--base-parts` debe acompañarse de un `--base-parts-catalog` con esta forma:

```json
{"manuals":[{"remotePath":"sikorsky/manuals/MAINTENANCE REPAIR PARTS AND SPECIAL.pdf","sha256":"<64 dígitos hexadecimales del PDF fuente>"}]}
```

El builder transforma las tres claves históricas de manual SIKORSKY a sus rutas PDF canónicas. **Rechaza** conservar filas base si el PDF no está en el nuevo catálogo o cambió su SHA-256; en ese caso hay que reextraer/aprobar filas del PDF vigente. Los formatos de partes no cubiertos por el extractor coordinado necesitan un parser auditado o `approved-rows` aprobadas. Un PDF nuevo nunca se interpreta automáticamente como tabla RPSTL por el solo hecho de subirlo.

PDF escaneado, cifrado, vacío, sin texto extraíble, manual duplicado, ruta insegura, página inválida, FTS/SQLite incompleto, referencia a manual ausente o índices con integridad incorrecta impiden construir o publicar el release. OCR es un paso editorial previo; el pipeline no inventa texto.

## Construcción local

Instala `requirements-indexes.txt` y usa una versión nueva, positiva y mayor que la última activa para ese paquete:

```powershell
python tools/content_release.py build `
  --source-root 'C:\manuales\iads' `
  --source-manifest 'C:\manuales\iads\approved-release.json' `
  --version 2026120901 `
  --min-app-version 5101 `
  --output 'C:\manual-release\iads-2026120901'
```

Para conservar filas de una DB previa, agrega `--base-parts` y `--base-parts-catalog`. La construcción escribe primero en una carpeta temporal junto al destino, la valida completa y la renombra al final. Un destino ya existente se rechaza: cada número de versión es inmutable.

Dentro del bundle se incluyen `release.json`, `catalog.json`, `query.db`, `parts.db`, `coverage.json` y PDFs locales con nombre SHA-256 bajo `pdfs/`. El catálogo de release tiene un límite de 4 MiB para ambos paquetes; el endpoint legacy Sikorsky conserva su límite independiente de 50 KB. La DB de consultas almacena cada página física. La DB de partes usa las tablas y columnas del contrato Android; ambas identifican las publicaciones mediante sus rutas lógicas originales. Cada PDF del catálogo incluye `storagePath` inmutable `iads/manuals/objects/<sha256>.pdf` o equivalente Sikorsky, `localRelativePath` direccionado por contenido, bytes, hash SHA-256 y número de páginas.

## Publicación y activación

Sin `--apply`, la publicación solo valida el bundle y emite un recibo seco local; no descubre credenciales ni toca Google Cloud:

```powershell
python tools/content_release.py publish --release-dir 'C:\manual-release\iads-2026120901'
```

Para publicar, instala `requirements-content-release-publish.txt` y autentícate mediante Application Default Credentials con permiso de crear/leer/verificar objetos en el bucket y actualizar `ai_ota/channels`. No se incluyen service-account keys en el repo, el APK ni el manifiesto.

```powershell
python tools/content_release.py publish `
  --release-dir 'C:\manual-release\iads-2026120901' `
  --project blackhawk-maintenance `
  --bucket blackhawk-maintenance.firebasestorage.app `
  --channel stable `
  --apply
```

El puntero del release publicado tiene `version`, `storagePath`, `bytes`, `sha256` y `downloadBytes`. `downloadBytes` es la suma superior de todos los objetos únicos requeridos en una instalación limpia: catálogo, ambos índices, descriptor y los PDFs direccionados por hash (cada object path una sola vez). Android usa ese total antes de iniciar la descarga para pedir consentimiento de datos móviles cuando corresponda; un dispositivo que ya tenga PDFs verificados descargará menos.

Secuencia: verifica todas las fuentes/hashes localmente; toma snapshot del canal; verifica versión; sube el catálogo, índices, PDFs y descriptor a rutas versionadas/content-addressed con precondición de generación cero; lee cada objeto de vuelta y contrasta tamaño/SHA-256; activa por transacción/cas **un solo campo** `stable.contentReleases.IADS` o `.SIKORSKY`. No cambia `minAppVersionCode` global, índices legacy, configuración APK, ni el puntero del otro paquete. Un conflicto de concurrencia conserva la publicación anterior; los objetos huérfanos no se borran y el intento puede revalidarse/reintentarse.

El bucket debe permitir que las apps autenticadas puedan leer `content/releases/<package>/<version>/...` y `<package>/manuals/objects/...` según las reglas ya desplegadas. Verifica acceso de lectura para el perfil de la app antes de activar. Este proyecto no despliega ni cambia reglas de Firebase automáticamente.

## Publicación al agregar manual

El modo de vigilancia calcula SHA-256 de los archivos aprobados en cada sondeo. Así detecta reescrituras del mismo tamaño que preservan sus marcas de tiempo. Como esto lee repetidamente el corpus completo, el intervalo predeterminado es 60 segundos y puede aumentarse. Tras `--debounce` segundos sin cambios, el builder crea un snapshot entero y, con `--apply`, lo publica. Ejecuta esto en un servicio/VM controlado cuyo proceso y ADC permanezcan activos:

```powershell
python tools/content_release.py watch `
  --source-root 'C:\manuales\iads' `
  --source-manifest 'C:\manuales\iads\approved-release.json' `
  --output-root 'C:\manual-release\generated' `
  --project blackhawk-maintenance `
  --bucket blackhawk-maintenance.firebasestorage.app `
  --channel stable `
  --interval 60 `
  --debounce 20 `
  --apply
```

Sin `--apply`, watch solo construye y conserva un bundle previo; no marca la versión como activada. Si se reinicia con `--apply` sin cambios de fuentes, publica ese mismo bundle en lugar de omitirlo. Un error transitorio de red conserva el bundle verificado y el proceso reintenta en el siguiente ciclo, sin reconstruir los índices. Sin `watch` activo, la adición no se publica por sí sola. No se ha desplegado Cloud Function/Cloud Run para sustituir al supervisor. La activación en el canal solo se realiza después de procesar el manifiesto editorial completo; una simple subida a Storage no modifica la lista ni genera datos de partes.

Recibos y snapshot `channel-before.json` se guardan junto al release/build y deben archivarse en la carpeta de respaldo de la operación antes de correr `--apply`. Los objetos son inmutables y no hay borrado de objetos durante rollback. Recuperar una versión anterior significa publicar sus bytes como una versión superior nueva.

## Pruebas

```powershell
python -m unittest tools.test_content_release -v
```

Las pruebas usan PDFs/SQLite reales de fixture y un almacén remoto simulado; ninguna escribe en Firebase. Incluyen páginas FTS, filas PN aprobadas y RPSTL IADS, normalización de los aliases SIKORSKY, protección ante PDFs cambiados, integridad, modo seco, lectura remota simulada, retención de campos ajenos y rechazo de activación concurrente.
