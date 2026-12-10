# Content Releases OTA Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development. Track results here and in the QA report; preserve prior uncommitted work.

**Goal:** Agregar manuales, catálogo y ambos índices por OTA sin un APK por cada cambio de contenido.

**Architecture:** Snapshot autoritativo por paquete y puntero activo único. Publicador Python versionado; descarga y activación en Startup antes de abrir pantallas.

**Tech Stack:** Kotlin, Android API 28+, Moshi, SQLite FTS5, Firebase Storage/Firestore, Python/PyMuPDF.

**Spec:** `docs/superpowers/specs/2026-12-08-content-releases-design.md`.

## Global Constraints

- Proyecto real y respaldo previo verificados; editar directamente conservando cambios existentes.
- Contrato esquema 1; app mínima 5101; sin dependencias móviles nuevas.
- Nada de activación mientras MainActivity/visor están abiertos; fallback legacy solo sin release activo/configurado.
- PDFs e índices inmutables; identidad lógica estable; no modificar canales legacy ni reglas Firebase.
- No commits automáticos que mezclen cambios anteriores; revisión por diff y reporte.

## Tareas

- [x] **1. Respaldo e inventario:** archivo tar, hash, APK anterior y estado Git; verificar entradas `ReliablePdfLoader.kt`, índice IADS y funciones.
- [x] **2. Contrato y almacenamiento:** nuevos `content/releases/ContentReleasePolicy.kt`, `ContentReleaseStore.kt`, `ContentReleaseUpdater.kt`; pruebas de paquete/esquema/versión/hash y puntero anterior ante interrupción. Interfaces: `ContentReleaseStore(filesDir).active(pkg)` retorna snapshot con catálogo y archivos; `prepare(context,pkg)` retorna plan/pendingBytes; `install(context,plan,onProgress)` verifica y activa.
- [x] **3. Publicador reproducible:** `tools/content_release.py`, `tools/test_content_release.py`, `docs/ota/content-releases.md`. Probar un PDF y PN nuevos con SQLite real; rechazo de páginas inválidas y CAS concurrente. CLI build/publish/watch, seco por defecto y activación explícita.
- [x] **4. Integración Android:** `ManualMeta`/catálogo admiten `storagePath` y `pages`; lectores RAG/parts y visor resuelven snapshot; SIKORSKY admite rutas publicadas. Manuales se habilita para IADS con filtro local por título/ruta y conteo de coincidencias. Startup prepara/estima/confirma/instala release y evita actualizadores legacy separados; versión 5101. Probar entrada nueva sin cambiar listas estáticas.
- [x] **5. Pruebas completas:** ejecutar Python, JVM, instrumentadas nuevas con origen de archivos controlado y regresiones anteriores. La prueba de interfaz activa un release IADS de fixture, confirma que el PDF nuevo aparece, filtra por ruta/título y abre su `remotePath` lógico. Fallar al truncar PDF/SQLite o cancelar a mitad, conservar versión previa y poder buscar/abrir offline después de reinicio. Único controlador Gradle.
- [x] **6. Revisión e instalación:** revisión independiente por contrato/calidad, lint y APK producción firmado; verificar identidad/índice base, respaldo y actualización física autorizada sin borrar datos. Documentar evidencia real y limitaciones de despliegue.

## Decisiones de ejecución

- Se continúa sin otra confirmación: el usuario aprobó implementar el diseño explicado y pidió ejecutar tareas y pruebas.
- El publicador automático se entrega como proceso watch reproducible; desplegar un runtime cloud no es condición del cliente OTA ni se afirmará que ocurrió.
- Activación exclusivamente en Startup evita resultados antiguos contra PDFs de una revisión nueva y no requiere transportar una revisión por cada intent existente.
