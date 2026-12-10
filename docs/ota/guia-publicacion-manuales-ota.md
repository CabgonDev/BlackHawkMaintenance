## Dónde se ejecuta cada cosa

| Lugar | Función |
|---|---|
| PowerShell de tu PC | Preparar PDFs, generar índices, validar y publicar |
| Firebase Console | Revisar Storage, Firestore y permisos |
| Teléfono Android | Descargar y activar el release al iniciar la app |

Los comandos se ejecutan en tu PC, desde el proyecto Android. Firebase Console no genera los índices automáticamente.

La versión actual lee esta configuración en Firestore:

```text
ai_ota
└── channels
    └── stable
        └── contentReleases
            ├── IADS
            └── SIKORSKY
```

## 1. Preparar una carpeta de trabajo

Abre **PowerShell** y ejecuta:

```powershell
$repo = 'C:\Users\t-he-\AndroidStudioProjects\BlackHawkMaintenance'
$ota = 'C:\Users\t-he-\BHM-OTA'

New-Item -ItemType Directory -Force $ota | Out-Null
py -3.12 -m venv "$ota\.venv"

$py = "$ota\.venv\Scripts\python.exe"

& $py -m pip install --upgrade pip
& $py -m pip install -r "$repo\requirements-indexes.txt"
& $py -m pip install -r "$repo\requirements-content-release-publish.txt"

Set-Location $repo
```

La carpeta `BHM-OTA` es para el proceso de publicación. La carpeta `BHM Codex` se mantiene exclusivamente para respaldos.

## 2. Autenticar el PC con Google Cloud

La publicación usa las credenciales de tu cuenta de Google mediante Application Default Credentials. El primer comando abre el navegador:

```powershell
gcloud auth login
gcloud config set project blackhawk-maintenance
gcloud auth application-default login
gcloud auth application-default set-quota-project blackhawk-maintenance
```

Comprueba que existe un token:

```powershell
gcloud auth application-default print-access-token
```

Tu cuenta necesita permisos para leer y escribir objetos en Firebase Storage y actualizar el documento `ai_ota/channels` en Firestore. No guardes claves de servicio dentro del proyecto ni dentro del APK. [Configuración oficial de Application Default Credentials](https://cloud.google.com/docs/authentication/set-up-adc-local-dev-environment) · [Instalación oficial de Google Cloud CLI](https://cloud.google.com/sdk/docs/install-sdk)

## 3. Preparar el manifiesto editorial

El archivo `.iads_manifest.json` que tienes en la carpeta de IADS registra el proceso de descarga. El publicador necesita otro archivo llamado, por ejemplo:

```text
C:\Users\t-he-\BHM-OTA\approved\iads-approved-release.json
```

Crea la carpeta:

```powershell
New-Item -ItemType Directory -Force 'C:\Users\t-he-\BHM-OTA\approved' | Out-Null
notepad 'C:\Users\t-he-\BHM-OTA\approved\iads-approved-release.json'
```

Para un manual IADS RPSTL, la entrada debe tener esta estructura:

```json
{
  "schemaVersion": 1,
  "package": "IADS",
  "manuals": [
    {
      "id": "rpstl-wp-2560",
      "remotePath": "iads/manuals/RUTA_REAL_DEL_MANUAL.pdf",
      "title": "Repair Parts and Special Tools List, WP 2560",
      "source": "RUTA_REAL_DEL_MANUAL.pdf",
      "wpNumber": "2560",
      "partsMode": "iads-rpstl"
    }
  ]
}
```

`source` es relativo a:

```text
C:\Users\t-he-\OneDrive\Desktop\IADS
```

Por ejemplo, si el archivo está aquí:

```text
C:\Users\t-he-\OneDrive\Desktop\IADS\R00008-1-1520-237.pdf
```

la entrada usa:

```json
"source": "R00008-1-1520-237.pdf"
```

El manifiesto de producción debe contener **todos los manuales que quieres conservar**, además del manual nuevo. Si incluyes solamente el PDF nuevo, el catálogo nuevo contendrá solamente ese PDF.

Para un manual que debe aparecer en **Consultas**, pero que no contiene una lista de partes, usa:

```json
{
  "id": "manual-general-001",
  "remotePath": "iads/manuals/MANUAL_GENERAL.pdf",
  "title": "Manual general",
  "source": "MANUAL_GENERAL.pdf",
  "partsMode": "none"
}
```

Para un manual que debe aportar resultados a **Números de parte**, pero que requiere filas revisadas manualmente, usa:

```json
{
  "id": "manual-parts-001",
  "remotePath": "sikorsky/manuals/MANUAL_PARTES.pdf",
  "title": "Manual de partes",
  "source": "MANUAL_PARTES.pdf",
  "partsMode": "approved-rows",
  "partsRows": "MANUAL_PARTES-rows.json"
}
```

Un archivo `partsRows` contiene filas como:

```json
[
  {
    "page": 34,
    "pn_raw": "1234567-1",
    "cagec": "12345",
    "nsn": "5330-00-000-0000",
    "desc": "Descripción de la parte",
    "fig": 2,
    "item": "10",
    "qty": "1"
  }
]
```

La página es la página física del PDF y comienza en `1`. Para los WP RPSTL IADS compatibles, `iads-rpstl` genera esas filas mediante el extractor aprobado. Si el PDF es escaneado, primero necesita OCR y revisión editorial.

La estructura completa y los modos disponibles están documentados en [docs/ota/content-releases.md](C:/Users/t-he-/AndroidStudioProjects/BlackHawkMaintenance/docs/ota/content-releases.md).

## 4. Elegir la versión del contenido

La versión debe ser mayor que la versión actualmente activa para ese paquete.

En Firebase Console revisa:

```text
Firestore Database
└── ai_ota
    └── channels
        └── stable
            └── contentReleases
                └── IADS
                    └── version
```

Si la versión actual es `2026120801`, utiliza, por ejemplo:

```powershell
$version = 2026120802
```

No reutilices una versión anterior. Cada release es inmutable.

## 5. Generar localmente el catálogo y los índices

Define las rutas:

```powershell
$source = 'C:\Users\t-he-\OneDrive\Desktop\IADS'
$manifest = 'C:\Users\t-he-\BHM-OTA\approved\iads-approved-release.json'
$version = 2026120802
$out = "C:\Users\t-he-\BHM-OTA\releases\iads-$version"

New-Item -ItemType Directory -Force (Split-Path $out) | Out-Null
```

Ejecuta el builder:

```powershell
& $py "$repo\tools\content_release.py" build `
  --source-root $source `
  --source-manifest $manifest `
  --version $version `
  --min-app-version 5101 `
  --output $out
```

El comando genera y valida:

```text
release.json
catalog.json
query.db
parts.db
coverage.json
pdfs\<sha256>.pdf
```

`query.db` contiene las páginas indexadas para **Consultas**. `parts.db` contiene los números de parte para **Números de parte**. Los PDFs, el catálogo y ambos índices quedan dentro del mismo snapshot.

Si vas a conservar un índice de partes existente, el builder admite:

```powershell
--base-parts 'C:\ruta\iads_parts_index.db' `
--base-parts-catalog 'C:\ruta\iads-parts-catalog.json'
```

El catálogo base debe incluir el SHA-256 de cada PDF relacionado. El builder rechaza filas antiguas cuando el PDF correspondiente cambió.

## 6. Validar sin tocar Firebase

Antes de subir nada, ejecuta una publicación de prueba:

```powershell
$dryReceipt = "$out\receipts\dry-run"

& $py "$repo\tools\content_release.py" publish `
  --release-dir $out `
  --receipt-dir $dryReceipt
```

Este comando solamente valida el bundle y genera un recibo local. Revisa el resultado:

```powershell
Get-Content "$dryReceipt\receipt.json"
Get-ChildItem $out -Recurse | Select-Object FullName,Length
```

Si aquí aparece un PDF sin texto, una página inválida, una referencia de catálogo incorrecta o un índice incompleto, se corrige el manifiesto o el PDF y se vuelve a ejecutar `build`.

## 7. Publicar y activar en Firebase

Cuando el dry-run esté correcto:

```powershell
$publishReceipt = "$out\receipts\published"

& $py "$repo\tools\content_release.py" publish `
  --release-dir $out `
  --project blackhawk-maintenance `
  --bucket blackhawk-maintenance.firebasestorage.app `
  --channel stable `
  --receipt-dir $publishReceipt `
  --apply
```

Este comando realiza la secuencia completa:

1. Lee el release local.
2. Verifica todos los SHA-256.
3. Sube catálogo, índices y PDFs a Firebase Storage.
4. Vuelve a descargar cada objeto para verificarlo.
5. Guarda una copia del canal anterior.
6. Actualiza únicamente `stable.contentReleases.IADS` o `stable.contentReleases.SIKORSKY`.

No subas manualmente el PDF desde la consola de Firebase. Si solamente subes un PDF a Storage, la aplicación no lo agregará al catálogo ni a los índices.

En Firebase Console puedes verificar que existan:

```text
Storage
└── content/releases/iads/<version>/
    ├── release.json
    ├── catalog.json
    ├── query.db
    └── parts.db

Storage
└── iads/manuals/objects/<sha256>.pdf
```

Y en Firestore:

```text
ai_ota/channels
└── stable.contentReleases.IADS
```

## 8. Qué ocurre en el teléfono

El teléfono debe tener instalada la APK `5.10.1` o una posterior.

Para probar el release:

1. Conecta el teléfono a Wi-Fi.
2. Cierra BlackHawk Maintenance.
3. Abre nuevamente la aplicación.
4. `StartupActivity` consulta el puntero de Firebase.
5. La aplicación muestra el tamaño estimado de la descarga.
6. Descarga el snapshot completo.
7. Verifica los SHA-256 y las páginas PDF.
8. Activa el nuevo catálogo y los índices.
9. Abre **Manuales**, **Consultas** o **Números de parte**.

El release se activa al iniciar la aplicación. Si la app ya estaba abierta, ciérrala completamente y vuelve a abrirla.

## 9. Automatizar con `watch`

Cuando el proceso manual funcione, puedes dejar una terminal abierta para que los cambios se publiquen automáticamente:

```powershell
& $py "$repo\tools\content_release.py" watch `
  --source-root 'C:\Users\t-he-\OneDrive\Desktop\IADS' `
  --source-manifest 'C:\Users\t-he-\BHM-OTA\approved\iads-approved-release.json' `
  --output-root 'C:\Users\t-he-\BHM-OTA\generated' `
  --project blackhawk-maintenance `
  --bucket blackhawk-maintenance.firebasestorage.app `
  --channel stable `
  --interval 60 `
  --debounce 20 `
  --apply
```

A partir de ese momento, el flujo es:

1. Copias el nuevo PDF dentro de la carpeta IADS.
2. Agregas su entrada al manifiesto.
3. Si aporta partes, agregas `iads-rpstl` o `approved-rows`.
4. Guardas el manifiesto.
5. `watch` detecta el cambio.
6. Genera una versión nueva.
7. Reconstruye `query.db` y `parts.db`.
8. Publica el snapshot.
9. Los teléfonos lo descargan al iniciar.

`watch` debe permanecer ejecutándose. Si cierras PowerShell, se detiene la publicación automática. Para IADS y SIKORSKY se recomienda mantener un proceso `watch` separado para cada manifiesto.

En esta sesión dejé preparado y validado el publicador, pero no ejecuté `--apply` contra Firebase porque esa acción escribe en tu proyecto remoto. La primera publicación real requiere que confirmes el manifiesto editorial completo y el número de versión.

El panel de avance actual sigue disponible en [192.168.1.139:8766](http://192.168.1.139:8766/).
