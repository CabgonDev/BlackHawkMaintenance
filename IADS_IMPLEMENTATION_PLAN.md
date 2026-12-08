# Plan de Implementación IADS - Resumen Ejecutivo

> Documento histórico de la implementación anterior. La corrección vigente y sus pruebas se documentan en [docs/qa/2026-12-08-iads-correction.md](docs/qa/2026-12-08-iads-correction.md).

**Fecha:** 2026-12-08  
**Objetivo:** Implementar acceso a 4,611 Work Packages IADS solo vía Consultas

---

## 🎯 Concepto Clave: IADS con Descarga Normal pero Sin Mostrar en Manuales

**Diseño correcto:**
- ✅ **IADS permanece en `PackageManager.kt`** como paquete completo
- ✅ **Los 4,611 PDFs SE DESCARGAN normalmente** (como paquete Sikorsky)
- ✅ **NO se muestran en la sección Manuales** (UI oculta la lista)
- ✅ **Solo visualizables desde resultados de Consultas**
- ✅ **Apertura instantánea** (PDFs ya descargados localmente)
- ✅ **Funciona offline** (todo pre-descargado)

**Flujo de usuario:**
```
Seleccionar paquete: [Sikorsky] [IADS]
    ↓
Si selecciona IADS:
    - Sistema descarga 4,611 PDFs (~4.13 GB) en background
    - Manuales: Muestra "IADS disponible solo vía Consultas"
    - Consultas: Busca en índice local → Abre PDF ya descargado
    
Si selecciona Sikorsky:
    - Sistema descarga 29 capítulos
    - Manuales: Muestra lista de 29 capítulos
    - Consultas: Busca en RAG Index
```

---

## ✅ Estado Actual: Componentes Creados

### 1. Scripts de Preparación de Datos
- ✅ **`tools/generate_iads_index.py`**
  - Genera índice FTS SQLite desde `.iads_manifest.json`
  - Categoriza automáticamente por prefijo (R/M/G)
  - Tamaño estimado: 3-5 MB

- ✅ **`tools/upload_iads_to_storage.py`**
  - Sube 4,611 PDFs a Firebase Storage
  - Verifica SHA-256 y salta duplicados
  - Total: ~4.13 GB a subir

### 2. Componentes Android Core
- ✅ **`IadsWorkPackageIndex.kt`**
  - Búsqueda FTS local ultrarrápida
  - Búsqueda por texto libre
  - Búsqueda por número WP
  - Búsqueda por categoría

- ⚠️ **`IadsWorkPackageCache.kt`**
  - **NO necesario** para descarga bajo demanda
  - Puede simplificarse para solo gestionar archivos locales
  - O reutilizar `ManualCache` existente

---

## 🔄 Pendiente de Implementar

### 3. Modificaciones al Código Existente

#### a) Modificar `PackageManager.kt` - IADS con lista completa
```kotlin
// MANTENER IADS en el enum:
enum class Pkg { IADS, SIKORSKY }

// MODIFICAR manuals() para retornar TODOS los Work Packages IADS:
fun manuals(pkg: Pkg): List<ManualMeta> = when (pkg) {
    Pkg.IADS -> iadsWorkPackages(),  // ← 4,611 manuales
    Pkg.SIKORSKY -> listOf(
        ManualMeta("Capítulo 1 Air Craft General", "sikorsky/manuals/Capitulo 1.pdf"),
        // ... 29 manuales
    )
}

// NUEVA FUNCIÓN: Generar lista de 4,611 Work Packages desde manifest
private fun iadsWorkPackages(): List<ManualMeta> {
    // Cargar desde manifest JSON o generar dinámicamente
    // Ejemplo:
    return listOf(
        ManualMeta("WP 3411: Figure 11-37 Quadrant Installation", "iads/workpackages/R00829-1-1520-237.pdf"),
        ManualMeta("WP 3126: Figure 09-10 Utility Light", "iads/workpackages/R00541-1-1520-237.pdf"),
        // ... 4,611 entradas totales
    )
}

// AGREGAR función para obtener path del índice de búsqueda:
fun searchIndexAssetPath(pkg: Pkg): String? = when (pkg) {
    Pkg.IADS -> "iads/index/iads_workpackages_fts.db"
    Pkg.SIKORSKY -> "sikorsky/index/blackhawk_sikorsky_fts.db"
}
```

#### b) Generar Lista de 4,611 Work Packages desde Manifest

**Opción 1: Cargar desde JSON en assets**
```kotlin
// Crear archivo JSON simplificado en assets:
// app/src/main/assets/iads/iads_manuals_manifest.json
{
  "manuals": [
    {
      "wpNumber": "3411",
      "title": "Figure 11-37 Quadrant Installation, Forward Directional Control",
      "fileName": "R00829-1-1520-237.pdf"
    },
    // ... 4,611 entradas
  ]
}

// Cargar en PackageManager:
private fun iadsWorkPackages(): List<ManualMeta> {
    // Parsear JSON y convertir a ManualMeta
    // Lazy loading o cache en memoria
}
```

**Opción 2: Generar desde script Python al build**
```python
# tools/generate_iads_manuals_list.py
# Lee .iads_manifest.json
# Genera archivo Kotlin con lista hardcoded
# Output: app/src/main/java/com/cabgon/blackhawk/data/IadsManualsList.kt
```

**Recomendación:** Opción 1 (más flexible, no aumenta tamaño del APK significativamente)

#### c) Modificar UI de Manuales - Ocultar lista cuando IADS seleccionado
```kotlin
// En ManualsFragment o similar:
fun updateManualsView(pkg: Pkg) {
    when (pkg) {
        Pkg.SIKORSKY -> {
            // Mostrar lista normal de 29 capítulos
            recyclerView.visibility = View.VISIBLE
            emptyStateView.visibility = View.GONE
            adapter.submitList(PackageManager.manuals(Pkg.SIKORSKY))
        }
        Pkg.IADS -> {
            // Ocultar lista, mostrar mensaje
            recyclerView.visibility = View.GONE
            emptyStateView.visibility = View.VISIBLE
            emptyStateView.setText("IADS disponible solo vía Consultas\n\nUse la sección Consultas para buscar Work Packages específicos.")
        }
    }
}
```

#### d) Integrar con Sistema de Descarga Existente (`ManualUpdateManager`)
- **Reutilizar completamente** el sistema existente
- `ManualUpdateManager` ya sabe descargar listas de `ManualMeta`
- Solo necesita la lista de 4,611 archivos de `PackageManager.manuals(Pkg.IADS)`
- Descargar en background como Sikorsky

```kotlin
// Ya funciona automáticamente:
ManualUpdateManager.checkAndUpdateForPackage(context, Pkg.IADS) { event ->
    // Progreso: 1/4611, 2/4611, ...
    updateProgress(event)
}
```

**Consideración:** Descarga de 4.13 GB puede tomar 15-30 minutos dependiendo de conexión

#### e) Integrar con `AiQueryFragment` / Sistema de Consultas
- **Detectar paquete seleccionado** (Sikorsky o IADS)
- Cargar índice de búsqueda correspondiente
- Mostrar resultados según el paquete activo

```kotlin
// En AiQueryViewModel o similar:
private var currentIndex: SearchIndex? = null

suspend fun initializeForPackage(pkg: Pkg, context: Context) {
    currentIndex?.close()
    currentIndex = when (pkg) {
        Pkg.SIKORSKY -> {
            RAGIndex.create(context, "sikorsky/index/blackhawk_sikorsky_fts.db")
        }
        Pkg.IADS -> {
            IadsWorkPackageIndex.create(context)
        }
    }
}

suspend fun search(query: String): List<SearchResult> {
    return when (val index = currentIndex) {
        is RAGIndex -> {
            val hits = index.searchEnglish(query)
            hits.map { SearchResult.SikorskyHit(it.manual, it.page, it.snippet) }
        }
        is IadsWorkPackageIndex -> {
            val wps = index.search(query)
            wps.map { SearchResult.IadsWorkPackage(it) }
        }
        null -> emptyList()
    }
}

sealed class SearchResult {
    data class SikorskyHit(val manual: String, val page: Int, val snippet: String) : SearchResult()
    data class IadsWorkPackage(val wp: IadsWorkPackageIndex.WorkPackage) : SearchResult()
}
```

#### f) Lógica de Apertura de PDF desde Consultas IADS
```kotlin
fun openIadsWorkPackage(context: Context, wp: IadsWorkPackageIndex.WorkPackage) {
    // Construir path al archivo local (ya descargado)
    val localFile = ManualCache.get(context, wp.fileName)
    
    if (localFile == null || !localFile.exists()) {
        // Archivo no encontrado (no debería pasar si descarga completó)
        Toast.makeText(context, "Documento no disponible. Verifique descarga del paquete IADS.", Toast.LENGTH_SHORT).show()
        return
    }
    
    // Abrir en PdfViewerActivity
    val intent = Intent(context, PdfViewerActivity::class.java).apply {
        putExtra("PDF_PATH", localFile.absolutePath)
        putExtra("TITLE", "WP ${wp.wpNumber}: ${wp.wpName}")
    }
    context.startActivity(intent)
}
```

#### g) UI de Resultados de Búsqueda - Diferenciar Sikorsky vs IADS
- **Reutilizar layout existente** con pequeñas adaptaciones
- Mostrar icono diferente según tipo
- Para IADS: Mostrar "WP XXXX" prominente

```xml
<!-- Adaptación del layout existente -->
<TextView
    android:id="@+id/tvResultTitle"
    android:text="WP 3411: Quadrant Installation" />

<TextView
    android:id="@+id/tvResultCategory"
    android:text="Removal/Installation"
    android:textSize="12sp" />

<ImageView
    android:id="@+id/ivPackageIcon"
    android:src="@drawable/ic_iads" />
```

---

## 🎯 Arquitectura Final: Dos Paquetes, Mismo Sistema de Descarga

| Aspecto | **Sikorsky** | **IADS** |
|---------|--------------|----------|
| **Descarga** | ✅ 29 capítulos (~XXX MB) | ✅ 4,611 Work Packages (~4.13 GB) |
| **Sistema de descarga** | ManualUpdateManager | ManualUpdateManager (mismo) |
| **Almacenamiento** | ManualCache | ManualCache (mismo) |
| **Manuales (UI)** | ✅ Muestra lista de 29 | ❌ Oculta lista, muestra mensaje |
| **Búsqueda/Consultas** | ✅ RAG Index (chunks) | ✅ Work Package Index FTS |
| **Apertura PDF** | Desde lista o consultas | Solo desde consultas |
| **Offline** | ✅ Completo | ✅ Completo |

**Ventajas del nuevo enfoque:**
- ✅ Consistente con sistema existente
- ✅ Apertura instantánea (todo pre-descargado)
- ✅ Funciona completamente offline
- ✅ Reutiliza infraestructura existente
- ✅ No requiere `IadsWorkPackageCache` complejo

**Consideraciones:**
- ⚠️ Descarga inicial grande (4.13 GB)
- ⚠️ Espacio en disco permanente (4.13 GB)
- ⚠️ Tiempo de descarga inicial (15-30 min)

---

#### d) UI: Layout para Resultados IADS
- **Reutilizar o adaptar layout existente** de resultados de búsqueda
- Si IADS: Mostrar WP number, categoría, nombre
- Icono distintivo para diferenciar Sikorsky vs IADS
- Indicador de caché (✓ descargado / 📥 descargar)

**Ejemplo visual de resultados:**
```
[Paquete actual: IADS]

Consultas: "oil change"

Resultados:
📄 WP 1462: Fire Detectors                    [Maintenance] 📥 0.8 MB
📄 WP 0794: Spindle Bonded Washer Repair      [Maintenance] ✓ Cached
📄 WP 3432: Fire Detection System Installation [Removal/Installation] 📥 1.2 MB
```

#### e) Lógica de Apertura de PDF desde Consultas IADS
- En tap de resultado IADS:
  1. Verificar si está en caché
  2. Si NO está en caché:
     - Mostrar overlay de carga (reutilizar `PdfOpenLoadingPolicy`)
     - Descargar con progreso usando `IadsWorkPackageCache.downloadAndCache()`
  3. Si SÍ está en caché:
     - Abrir directamente
  4. Abrir en `PdfViewerActivity` con archivo local

#### f) UI de Manuales cuando IADS está seleccionado
- **Opción 1 (Simple):** Mostrar mensaje "No hay manuales directos. Use Consultas."
- **Opción 2 (Guiada):** Mostrar botón "Ir a Consultas" que abre el tab de Consultas
- **Opción 3 (Categorías):** Mostrar las 3 categorías (R/M/G) como acceso rápido que abre Consultas filtradas

**Recomendación:** Opción 1 o 2 (más simple)

### 4. Gestión de Estado del Paquete Seleccionado
- Mantener preferencia del usuario: último paquete usado
- Restaurar al reabrir app
- Cambio de paquete actualiza índice de búsqueda automáticamente

```kotlin
// Ejemplo de gestión de estado:
object PackageSelection {
    private const val PREF_KEY = "selected_package"
    
    fun saveSelected(context: Context, pkg: Pkg) {
        context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_KEY, pkg.name)
            .apply()
    }
    
    fun getSelected(context: Context): Pkg {
        val name = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            .getString(PREF_KEY, Pkg.SIKORSKY.name)
        return Pkg.valueOf(name ?: Pkg.SIKORSKY.name)
    }
}
```

### 5. Limpieza (Menor)
- Remover los 23 capítulos IADS antiguos de la lista en `PackageManager.kt`
- Limpiar assets IADS antiguos si existen (manuales descargables viejos)
- **NO remover** referencias a Pkg.IADS ni el enum

---

## 🎯 Arquitectura Final: Dos Paquetes, Dos Estrategias

| Aspecto | **Sikorsky** | **IADS** |
|---------|--------------|----------|
| **Manuales descargables** | ✅ 29 capítulos | ❌ Ninguno |
| **Búsqueda/Consultas** | ✅ RAG Index (chunks) | ✅ Work Package Index (4,611 docs) |
| **Acceso directo** | ✅ Sección Manuales | ❌ Solo vía Consultas |
| **Descarga** | 📦 Paquete completo | 📄 Individual bajo demanda |
| **Tamaño total** | ~XXX MB (actual) | ~4.13 GB (no descarga todo) |
| **Uso típico** | Consulta general | Búsqueda específica de WP |

---

## 🎯 Próximos Pasos Recomendados

### Paso 1: Generar Datos para Android App

**A. Generar índice FTS de búsqueda:**
```bash
python tools/generate_iads_index.py
```
- Output: `app/src/main/assets/iads/index/iads_workpackages_fts.db` (~3-5 MB)

**B. Generar JSON de lista de manuales:**
```bash
python tools/generate_iads_manuals_json.py
```
- Output: `app/src/main/assets/iads/iads_manuals_manifest.json` (~1-2 MB)

**C. Verificar outputs:**
- Ambos archivos deben existir en `app/src/main/assets/iads/`
- Tamaño total en assets: ~5-7 MB (manejable)

---

### Paso 2: Subir PDFs a Firebase Storage

**A. Dry run para verificar:**
```bash
python tools/upload_iads_to_storage.py --dry-run
```

**B. Upload completo:**
```bash
python tools/upload_iads_to_storage.py
```
- Sube 4,611 PDFs (~4.13 GB)
- Tiempo estimado: 10-20 minutos
- Verifica SHA-256 y salta duplicados

**Estructura en Storage:**
```
gs://blackhawk-maintenance.firebasestorage.app/
└── iads/
    └── workpackages/
        ├── G00001-1-1520-237.pdf
        ├── G00002-1-1520-237.pdf
        ├── M00408-1-1520-237.pdf
        ├── R00479-1-1520-237.pdf
        └── ... (4,611 archivos)
```

---

### Paso 3: Implementar Componentes Android

**Archivos a crear/modificar:**

#### A. Cargar lista de manuales desde JSON
```kotlin
// app/src/main/java/com/cabgon/blackhawk/data/IadsManualLoader.kt
object IadsManualLoader {
    
    private var cachedManuals: List<ManualMeta>? = null
    
    fun loadManuals(context: Context): List<ManualMeta> {
        cachedManuals?.let { return it }
        
        val json = context.assets.open("iads/iads_manuals_manifest.json")
            .bufferedReader()
            .use { it.readText() }
        
        val manifest = JSONObject(json)
        val manualsArray = manifest.getJSONArray("manuals")
        
        val manuals = mutableListOf<ManualMeta>()
        for (i in 0 until manualsArray.length()) {
            val item = manualsArray.getJSONObject(i)
            manuals.add(
                ManualMeta(
                    title = "WP ${item.getString("wpNumber")}: ${item.getString("title")}",
                    remotePath = item.getString("remotePath"),
                    id = item.getString("id"),
                    localRelativePath = item.getString("remotePath"),
                    bytes = null,
                    sha256 = item.optString("sha256").takeIf { it.isNotEmpty() }
                )
            )
        }
        
        cachedManuals = manuals
        return manuals
    }
}
```

#### B. Modificar PackageManager.kt
```kotlin
fun manuals(pkg: Pkg): List<ManualMeta> = when (pkg) {
    Pkg.IADS -> emptyList()  // Retorna lista vacía para UI
    Pkg.SIKORSKY -> listOf(/* 29 manuales */)
}

// Nueva función para descarga (retorna lista completa)
fun manualsForDownload(context: Context, pkg: Pkg): List<ManualMeta> = when (pkg) {
    Pkg.IADS -> IadsManualLoader.loadManuals(context)  // 4,611 manuales
    Pkg.SIKORSKY -> manuals(pkg)  // 29 manuales
}
```

#### C. Adaptar ManualUpdateManager
```kotlin
// Usar manualsForDownload() en lugar de manuals() para descarga:
suspend fun checkAndUpdateForPackage(
    context: Context,
    pkg: Pkg,
    emit: (Event) -> Unit = {}
): Result = withContext(Dispatchers.IO) {
    // ...
    val manualsToDownload = PackageManager.manualsForDownload(context, pkg)
    // ... resto del código existente
}
```

#### D. Modificar UI de Manuales
```kotlin
// En ManualsFragment o ManualsViewModel:
fun updateForPackage(pkg: Pkg) {
    val manuals = PackageManager.manuals(pkg)  // Vacío para IADS
    
    if (manuals.isEmpty() && pkg == Pkg.IADS) {
        // Mostrar mensaje
        showEmptyState(
            message = "IADS disponible solo vía Consultas",
            action = "Ir a Consultas"
        )
    } else {
        // Mostrar lista normal
        adapter.submitList(manuals)
    }
}
```

#### E. Integrar con Consultas
```kotlin
// En AiQueryViewModel:
private var iadsIndex: IadsWorkPackageIndex? = null

suspend fun initializeForPackage(pkg: Pkg, context: Context) {
    when (pkg) {
        Pkg.IADS -> {
            iadsIndex = IadsWorkPackageIndex.create(context)
        }
        Pkg.SIKORSKY -> {
            // Usar RAGIndex existente
        }
    }
}

suspend fun search(query: String, pkg: Pkg): List<SearchResult> {
    return when (pkg) {
        Pkg.IADS -> {
            val wps = iadsIndex?.search(query) ?: emptyList()
            wps.map { SearchResult.IadsWorkPackage(it) }
        }
        Pkg.SIKORSKY -> {
            // Búsqueda RAG existente
        }
    }
}
```

---

### Paso 4: Testing y Validación

1. **Compilar app:**
   ```bash
   ./gradlew :app:assembleDebug
   ```

2. **Verificar assets incluidos:**
   - `iads/index/iads_workpackages_fts.db`
   - `iads/iads_manuals_manifest.json`

3. **Instalar en dispositivo:**
   ```bash
   adb install app/build/outputs/apk/debug/app-debug.apk
   ```

4. **Probar flujo completo:**
   - Seleccionar paquete IADS
   - Ver descarga en progress (4,611 archivos)
   - Verificar que Manuales muestra mensaje
   - Ir a Consultas
   - Buscar "oil change"
   - Seleccionar resultado
   - Verificar apertura instantánea de PDF

---

### Paso 5: Limpieza (Opcional)

- Remover los 23 capítulos IADS antiguos de assets si existen
- Limpiar referencias antiguas a manuales IADS descargables

---

## 📊 Estimaciones Finales

### Tiempo de Implementación
- ✅ **Componentes core:** Completado
- ⏱️ **Generar datos (scripts):** 5-10 minutos
- ⏱️ **Subir PDFs a Storage:** 10-20 minutos
- ⏱️ **Implementar Android (pasos 3-4):** 3-4 horas
- ⏱️ **Testing:** 1 hora
- **Total restante:** ~4-5 horas de desarrollo

### Espacio y Performance
- **Assets en APK:** +5-7 MB (índice FTS + JSON)
- **Descarga inicial:** 4.13 GB (primera vez, background)
- **Espacio en disco:** 4.13 GB permanente
- **Búsqueda:** < 100ms (FTS local)
- **Apertura PDF:** Instantánea (pre-descargado)

### Costos Firebase
- **Storage:** ~$0.42/mes (4.13 GB × $0.10/GB/mes)
- **Descarga:** ~$0.50/GB
  - Primera descarga por usuario: ~$2.07
  - Después: solo actualizaciones incrementales
- **Estimado:** $5-10/mes con 10-20 usuarios

---

## 📁 Archivos Creados

```
tools/
├── generate_iads_index.py              # Genera índice FTS
├── generate_iads_manuals_json.py       # Genera JSON de manuales
└── upload_iads_to_storage.py           # Sube PDFs a Storage

app/src/main/java/com/cabgon/blackhawk/data/iads/
├── IadsWorkPackageIndex.kt             # Búsqueda FTS
└── IadsWorkPackageCache.kt             # (opcional, menos usado ahora)

IADS_IMPLEMENTATION_PLAN.md             # Este documento
```

---

## ✅ Resumen del Plan Corregido

**Arquitectura Final:**
1. **IADS permanece como paquete seleccionable** (no se elimina)
2. **Los 4,611 PDFs se descargan normalmente** usando `ManualUpdateManager` existente
3. **NO se muestran en sección Manuales** (UI oculta la lista)
4. **Solo accesibles vía Consultas** con búsqueda FTS ultrarrápida
5. **Apertura instantánea** porque ya están descargados localmente
6. **Funciona completamente offline**

**Ventajas:**
- ✅ Consistente con sistema Sikorsky existente
- ✅ Reutiliza toda la infraestructura de descarga/caché
- ✅ Performance óptima (todo pre-descargado)
- ✅ Experiencia offline completa

**Consideraciones:**
- ⚠️ Descarga inicial grande (4.13 GB)
- ⚠️ Espacio en disco permanente
- ⚠️ Primera sincronización toma 15-30 minutos

---

## 🚀 ¿Listo para Continuar?

**¿Quieres que proceda con:**

1. **Generar los datos ahora** (índice FTS + JSON de manuales)?
2. **Subir PDFs a Firebase Storage** (si no están ya)?
3. **Implementar los componentes Android** (modificar código existente)?
4. **Todo lo anterior paso por paso**?

**O prefieres:**
- Revisar el plan primero y hacer ajustes
- Probar con un subset pequeño primero
- Otra aproximación

Dime cómo quieres proceder y continúo con la implementación.
