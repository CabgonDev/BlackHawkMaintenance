# BlackHawkMaintenance · Checklist de migración a Jetpack Compose

**Checklist** `v6.1.7` · **Revisión** 23 de diciembre de 2026 (America/Mexico_City) · **App revisada** `6.11.14` (`61114`) · [Historial y puntos de reversión](REGISTRO_VERSIONES.md) · [Versión del proyecto](../app/version.properties)

**Proyecto auditado** `C:/Users/t-he-/AndroidStudioProjects/BlackHawkMaintenance`. Inventario inicial del árbol completo en `49eb30b78a078cab809173ed7da2d82ded470cf5`. La preparación de Compose se realizó en `chore/compose-phase-0` a partir de `dd90f6b`.

**Avance del inventario inicial** · 5 de 94 componentes migrados en Android. Se verificaron «Acerca de» (`MIG-01` a `MIG-03`), la fila de auditoría (`MIG-04`) y la fila de administración de En Ruta (`MIG-05`). El [respaldo inmediato en Git](../AGENTS.md#cierre-de-cada-cambio-en-git) es obligatorio al validar cada MIG. El cierre exige comprobar el SHA remoto y la correspondencia entre versión y código.

## 1. Control de versiones

| Versión | Fecha | Cambio |
| --- | --- | --- |
| `v6.0.0` | 2026-12-10 | Inventario inicial verificable, fases, criterios de paridad y piloto. |
| `v6.0.1` | 2026-12-10 | Configuración y evidencias de preparación de Compose. |
| `v6.1.0` | 2026-12-12 | Cierre de Fase 0 con confirmación en Android Studio, pruebas de márgenes y toques, capturas y línea base de QA. |
| `v6.1.1` | 2026-12-12 | Aplicación de los criterios KMP al piloto de «Acerca de» y registro de lo pendiente por componente. |
| `v6.1.2` | 2026-12-19 | Registro de MIG-01 y MIG-02, resultados de las pruebas e inventario actualizado de layouts. |
| `v6.1.3` | 2026-12-20 | Vinculación de MIG-01 y MIG-02 con el commit verificado en el archivo Git local. |
| `v6.1.4` | 2026-12-20 | Enlace permanente al commit de MIG-01 y MIG-02 y [criterio de publicación en Git](../AGENTS.md#cierre-de-cada-cambio-en-git). |
| `v6.1.5` | 2026-12-20 | Cierre documentado de MIG-03, pantalla completa de «Acerca de» en Compose, capturas antes/después y pruebas de paridad. |
| `v6.1.6` | 2026-12-21 | Cierre de la deuda de portabilidad de MIG-03. El estado usa `AboutCardIconKey` y el renderer Android resuelve los recursos. |
| `v6.1.7` | 2026-12-23 | Actualización del avance hasta MIG-05 y registro de las pruebas en dispositivo físico de En Ruta. |

- **PATCH** (`6.0.x`) para marcar ítems, asociar PR/commits y registrar hallazgos puntuales.
- **MINOR** (`6.x.0`) para cerrar una fase, agregar o reordenar pantallas y ajustar el despliegue.
- **MAJOR** (`7.0.0` en adelante) para un cambio de estrategia arquitectónica o el cierre de la migración. Conservar los IDs `MIG-XX` aunque cambie el orden.

## 2. Diagnóstico de la UI

### Módulo y Gradle

| Evidencia local | Implicación |
| --- | --- |
| [Catálogo](../gradle/libs.versions.toml) · [Wrapper](../gradle/wrapper/gradle-wrapper.properties) · [App](../app/build.gradle.kts) | AGP `9.5.3`, Kotlin `2.5.0`, Gradle `9.9.4`, KSP `2.3.14` y JVM 17. SDK mínimo 28, compilación 37.2 y objetivo 37. Variantes habilitadas `devDebug`, `stagingDebug` y `prodRelease`. |
| [Configuración de Compose](../app/build.gradle.kts) · [Dependencias](../gradle/libs.versions.toml) | Compose, ViewBinding y BuildConfig activos. El plugin de Compose usa la versión de Kotlin y el BOM `2026.12.00` se aplica a la app y a la instrumentación. Las herramientas de vista previa y el manifiesto de pruebas se limitan a debug. |
| [Verificación](../gradle/verification-metadata.xml) · [ComposeSurfaceFlags](../app/src/main/java/com/cabgon/blackhawk/ui/compose/ComposeSurfaceFlags.kt) | El selector consulta `BuildConfig.COMPOSE_SURFACES`. MIG-01, MIG-02 y MIG-03 usan reemplazo directo. `AboutFragment` aloja una única `ComposeView` vinculada al ciclo de vida y conserva la navegación existente. |
| [settings.gradle.kts](../settings.gradle.kts) incluye un único módulo Gradle, `:app`. [functions/](../functions) y [scripts/](../scripts) aportan backend y automatización. | Compose se incorpora en `:app`. Los flujos que consumen Firebase se prueban con los contratos y fixtures existentes. |
| [Lock](../app/gradle.lockfile) · [Build raíz](../build.gradle.kts) · [Verificación](../gradle/verification-metadata.xml) | Mantener sincronizadas las versiones fijadas y la verificación de dependencias. Versionar por separado las integraciones externas al BOM cuando sean necesarias. [Configuración oficial](https://developer.android.com/develop/ui/compose/setup-compose-dependencies-and-compiler) |

### Material 3 y convivencia XML

| Recurso | Decisión de paridad |
| --- | --- |
| [colors.xml](../app/src/main/res/values/colors.xml) · [themes.xml](../app/src/main/res/values/themes.xml) | Derivar `BhmTheme` y `lightColorScheme` de los mismos tokens XML durante la coexistencia. Mapear `primary` y `onPrimary`, `bhm_panel` a `surface`, `bhm_text` a `onSurface` y `bhm_outline` a `outline`. Conservar los pares de selección, estados y contraste, y los degradados de cabecera como tokens específicos. La base actual es `Theme.Material3.Light.NoActionBar`. Comparar sistema claro y oscuro con la expectativa del tema claro vigente. |
| [styles.xml](../app/src/main/res/values/styles.xml) · [dimensiones](../app/src/main/res/values/bhm_dimensions.xml) · [w400dp](../app/src/main/res/values-w400dp/bhm_dimensions.xml) · [w600dp](../app/src/main/res/values-w600dp/bhm_dimensions.xml) | Medir texto, formas, padding, divisores y objetivos táctiles de los botones, drawer y modales actuales. Conservar tipografía y espaciado por ancho disponible, sin fijar alturas que corten texto ampliado. Los textos y plurales permanecen en recursos. |
| [Tema API 31](../app/src/main/res/values-v31/themes.xml) · [WindowInsets.kt](../app/src/main/java/com/cabgon/blackhawk/ui/WindowInsets.kt) | Conservar el SplashScreen del sistema y comprobar que cada superficie consume barras, cutout e IME una sola vez. Comparar los iconos de sistema y la zona de gesto antes de retirar los helpers Views. |

### Inventario de layouts

Al 20 de diciembre hay **92 archivos XML** en [res/layout](../app/src/main/res/layout). La migración de «Acerca de» retiró `item_about_row.xml`, `item_about_card.xml` y `fragment_about.xml`; el inventario original de 94 IDs se conserva como referencia histórica. El archivo adicional [item_manual_folder.xml](../app/src/main/res/layout/item_manual_folder.xml) sigue en uso en [ManualsFragment](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/ManualsFragment.kt) y se registra con MIG-86. [IntroAnimationScreen](../app/src/main/java/com/cabgon/blackhawk/ui/compose/IntroAnimationScreen.kt) ya se muestra desde [IntroAnimationActivity](../app/src/main/java/com/cabgon/blackhawk/ui/IntroAnimationActivity.kt) y queda fuera de los 94 IDs originales.

#### Inventario original de la Fase 0

Se recorrieron físicamente los directorios `res/layout*` de los source sets de `:app`, incluidos archivos locales presentes. Se analizaron los XML y se cruzaron `R.layout`, clases ViewBinding y referencias XML con los consumidores Kotlin. El único directorio con layouts es [app/src/main/res/layout](../app/src/main/res/layout). Los harnesses de `src/debug` y `src/androidTest` reutilizan código/recursos de la app o construyen Views en Kotlin.

| Categoría principal | Archivos |
| --- | ---: |
| Pantallas completas Activity/Fragment | 37 |
| Filas, tarjetas y encabezados de adaptador RecyclerView | 37 |
| Diálogos y bottom sheets con layout propio | 11 |
| Componentes reutilizables, includes y layouts de contenedor | 5 |
| Pantallas con visores o hosts complejos (PDF, video, galería y pager) | 4 |
| **Total** | **94** |

Las pantallas implementadas suman **41** con su XML principal, repartidas en **10 Activities** y **31 Fragments**. `AboutFragment` es destino del drawer. `AdminPanelFragment` tiene layout y solo apareció su propia declaración en las referencias de producción. Validar su alcanzabilidad antes de decidir su retirada. El conteo de 100 XML en la auditoría local `KMP_MIGRATION_AUDIT.md` describe otro estado del árbol. [Manifest](../app/src/main/AndroidManifest.xml) · [MainActivity](../app/src/main/java/com/cabgon/blackhawk/ui/MainActivity.kt)

- Un `<include>` real en `activity_pending_approval` y un `app:headerLayout` en `activity_main`. Los dos componentes de «Acerca de» se inflaban desde Kotlin y `register_spinner_item` alimenta selectores. No se encontraron `merge` ni `ViewStub`. Los `tools:listitem` de En Ruta, Frecuencias y Part Numbers son referencias de preview y las filas también tienen un adaptador real.
- La firma es una View dentro de un diálogo y se cuenta una vez en modales. `RecyclerContentLayout` aparece en Admin Home, edición de generalidades, En Ruta detalle y Part Numbers, cuyos layouts se registran con su superficie principal. El grafo de UI incluye también los tres XML de [menú](../app/src/main/res/menu) y los diálogos construidos en Kotlin, registrados en las tareas del host correspondiente.
- `AndroidXPdfViewerFragment` se aloja desde `PdfViewerActivity` y carece de XML propio del proyecto. `PlayerView` aparece en galería y video a pantalla completa. `UsersAdminFragment` usa `ViewPager2`. No se encontró `WebView` en las fuentes ni en los layouts del proyecto. [Visor PDF](../app/src/main/java/com/cabgon/blackhawk/ui/pdf/AndroidXPdfViewerFragment.kt) · [Galería](../app/src/main/java/com/cabgon/blackhawk/ui/gallery/GalleryViewerFragment.kt) · [Pager](../app/src/main/java/com/cabgon/blackhawk/ui/admin/users/UsersAdminFragment.kt)

## 3. Flujo en Android Studio

1. **Plan-first.** En Android Studio Rabbit 3 con Codex, abrir `Code → Migrate Project to Compose` para generar un plan por lote. Para un XML aislado, abrirlo y usar `Migrate to Compose`. En Fase 0 confirmar que ambos comandos, el agente y las capturas funcionan en la instalación local. Revisar y aprobar el plan del agente antes de aplicar cada migración. Pedir rutas exactas, contratos que conservar, estrategia de rollout y pruebas. [Flujo oficial](https://developer.android.com/blog/posts/migrate-views-ui-to-jetpack-compose)
2. **Bottom-up.** Preparar y previsualizar componentes hoja primero, integrar en su host y comprobar paridad antes de retirar XML. Validar los ítems aún alojados en RecyclerView con composición que respete el pool. Probar el conjunto con scroll y listas reales representativas antes de mover la lista a `LazyColumn` o `LazyVerticalGrid` con claves y tipos de contenido estables.
3. **Rollout.** Para **Feature Flag**, arrancar con XML por defecto en producción, activar primero en dev/staging, seleccionar un único renderer al crear la vista y mantener un solo propietario del estado y de las escrituras. Probar apagado, encendido y reversión antes de ampliar la cohorte. Para **Reemplazo directo**, integrar una vez capturada la paridad y retirar recursos solo tras comprobar todos sus consumidores. Las filas con flag lo heredan de su pantalla.
4. **Paridad visual y funcional.** Adjuntar el informe antes/después de Android Studio a cada PR, con la misma variante, dispositivo, fixtures sintéticos, tamaño, modo del sistema y escala de fuente. Revisar diferencias de intención, TalkBack, orden de foco, contraste, objetivos táctiles, IME y edge-to-edge. Incluir `@Preview` de estados de datos válidos, cargando, vacío y error donde existan, y tema oscuro si aplica. Registrar por qué un estado no corresponde a un componente puramente visual.
5. **Interoperabilidad.** En Fragments, instalar el `ComposeView` con `DisposeOnViewTreeLifecycleDestroyed` y recopilar el estado con lifecycle. Para firmas usar `AndroidView` sobre `SignatureView`. Para video alojar `PlayerView` y mantener un único reproductor por owner, con liberación y desvinculación en el ciclo de vida. Los cuatro hosts de `RecyclerContentLayout` conservan su View temporalmente si todavía necesitan su sección estática fija y el reciclaje de campos. El visor PDF sigue bajo `FragmentManager` en su host nativo mientras se migran controles y estados. La animación Lottie se puede alojar temporalmente si el equivalente Compose pierde paridad. [Compose en Views](https://developer.android.com/develop/ui/compose/migrate/interoperability-apis/compose-in-views) · [Views en Compose](https://developer.android.com/develop/ui/compose/migrate/interoperability-apis/views-in-compose)
6. **Verificación.** Mantener pruebas unitarias e instrumentadas vigentes. Adaptar interacciones Espresso/UI Automator y de Compose a sus semánticas y conservar los asserts de efecto. CI cubre `:app:testDevDebugUnitTest`, `:app:lintDevDebug`, `:app:assembleDevDebug`, ensamblado de instrumentación y `connectedDevDebugAndroidTest` mediante Firebase Emulator. Las suites con insumos especiales, desconexión o equipo autenticado conservan su validación dedicada. Comparar API 28 y una imagen actual, orientación y restauración tras recreación y muerte de proceso. Exigir build/minificación del candidato prod en CI antes del despliegue. [QA](../.github/workflows/qa.yml) · [Pruebas conectadas](../scripts/ci/android-connected-qa.sh) · [Release](../.github/workflows/release-signing.yml)

## 4. Definition of Done KMP por pantalla

Estos cuatro criterios se revisan para **cada** `MIG-XX`. Copiar la lista al informe del componente o pantalla. Registrar qué se verificó, qué queda pendiente y qué casos no aplican con su motivo. Marcar el ID en la fase correspondiente solo cuando la evidencia lo respalde. Las casillas siguientes quedan como plantilla reutilizable.

- [ ] Separar `Screen(uiState, onEvent)` de su contenedor Android. El contenedor recopila el estado con lifecycle y entrega eventos al `ViewModel` o al controlador existente. La función de render recibe modelos y callbacks y puede previsualizarse con fixtures. Las filas exponen el mismo contrato a escala de componente.
- [ ] `UiState` y eventos son inmutables y usan Kotlin portable. Mantener fuera `Context`, `Activity`, `Fragment`, `Uri`, `Bitmap`, `java.*`, tipos Firebase y referencias a recursos Android en modelos compartibles. Usar claves y valores de dominio. Resolver recursos, formato, archivos y adaptadores en el render o en el borde Android.
- [ ] Navegación, permisos, intents, toasts, almacenamiento y descarga pertenecen al contenedor. Conservar selección/identidad y estado editable tras recreación. El estado de dominio durable sigue bajo su propietario existente. Procesar cada evento una vez y probar reentrada.
- [ ] Aprobados el informe visual, `@Preview` pertinente, regresiones automatizadas y paridad manual donde aplique. Registrar PR o commit, resultado del rollout y evidencia. Conservar la estrategia KMP del repo, con estado y lógica compartibles, Compose en Android y SwiftUI en iOS.

### Estado del piloto de «Acerca de» · 20 de diciembre de 2026

| Criterio | Verificado en Android | Pendiente |
| --- | --- | --- |
| Presentación | [AboutInfoRows](../app/src/main/java/com/cabgon/blackhawk/ui/compose/AboutInfoRow.kt), [AboutCard](../app/src/main/java/com/cabgon/blackhawk/ui/compose/AboutCard.kt) y [AboutScreen](../app/src/main/java/com/cabgon/blackhawk/ui/compose/AboutScreen.kt) reciben estado y callbacks, y se pueden previsualizar sin servicios. `AboutFragment` conserva la navegación y el ciclo de vida. | Ninguno específico de MIG-03. |
| Datos | [AboutInfoRowUiState](../app/src/main/java/com/cabgon/blackhawk/ui/compose/AboutInfoRowUiState.kt) recibe textos. [AboutCardUiState](../app/src/main/java/com/cabgon/blackhawk/ui/compose/AboutCardUiState.kt) calcula el progreso a partir de cantidades verificadas en JVM. [AboutScreenUiState](../app/src/main/java/com/cabgon/blackhawk/ui/compose/AboutScreenUiState.kt) mantiene los estados de carga, error, selección y datos ausentes. [AboutCardIconKey](../app/src/main/java/com/cabgon/blackhawk/ui/compose/AboutCardIconKey.kt) identifica los iconos sin depender de recursos Android. | Ninguno específico de MIG-03. |
| Efectos y ciclo de vida | [AboutFragment](../app/src/main/java/com/cabgon/blackhawk/ui/AboutFragment.kt) conserva la carga, el formato, la actualización manual y el desplazamiento. Las pruebas cubren actualización repetida, single-flight, liberación de composiciones, recreación de la vista y accesibilidad. | Probar rotación completa y recuperación de la posición de lectura de la pantalla. |
| Paridad | Las dos parejas de capturas de la pantalla completa alcanzaron 99.18 % y 99.59 %. El informe visual quedó en `PASS (accepted differences)` por suavizado de texto. También pasaron las pruebas del contenedor y de la pantalla. | Comprobación manual con TalkBack y evidencia de distribución de la versión de la app. |

Las evidencias de Android Studio enlazadas en este documento se conservan localmente en `migration_artifacts/`. Los archivos de implementación y pruebas están en `app/src/`.

### Commit de MIG-01 y MIG-02

El commit `9accefb7605ddac3fff9a7b5cacedd7f6f40f2e2` reúne las filas y tarjetas de «Acerca de» porque ambas migraciones modifican `AboutFragment` y sus pruebas. Se verificó su importación el 20 de diciembre de 2026 y se compararon los 18 archivos con la copia de trabajo. Incluye 13 archivos nuevos, 3 modificados y 2 XML retirados.

El [commit de las dos migraciones en GitHub](https://github.com/CabgonDev/BlackHawkMaintenance/commit/9accefb7605ddac3fff9a7b5cacedd7f6f40f2e2) tiene como padre `270ff78457e0c621a3c02b91b7e1cef6cd0db401`. El [registro de versiones](REGISTRO_VERSIONES.md) identifica la revisión de cada entrega y su punto de reversión. El historial de Git y la publicación de una versión de la app se verifican por separado.

## 5. Checklist por fases

### Fase 0 · Preparación

**Cerrada el 12 de diciembre de 2026.** El piloto de «Acerca de» se inició con la fila de información.

- [x] **Preparar el toolchain Compose.** El BOM, el compilador Kotlin, Material 3, el tooling de debug y la instrumentación están fijados. El build con verificación estricta aprobó `devDebug`, `stagingDebug`, `prodRelease` e instrumentación. La incorporación de KMP y su matriz de Kotlin/Native se validan en su propia fase.
- [x] **Establecer el tema Material 3.** El responsable confirmó las dos vistas previas en Android Studio. Las pruebas de `BhmTheme` verifican los colores XML, los márgenes del contenedor frente a las barras del sistema, un área táctil mínima de 48 × 48 dp y una acción por toque.
- [x] **Agregar las flags y comprobar el entorno.** Se verificaron las listas por variante sin conexión y la lista vacía en producción. Se guardó la captura XML del piloto. El responsable confirmó ambos comandos y Codex en Android Studio el 12 de diciembre.
- [x] **Registrar la línea base de QA.** Se documentaron las compilaciones, las pruebas, las capturas tras el desplazamiento, las mediciones de memoria y arranque y los fallos previos. Sigue abierta una aserción de la suite general que ya fallaba en la referencia. La matriz de CI conserva las API 28 y 36. La API 37 se verifica localmente.

La línea base de esta fase parte de `dd90f6b5f35cee950ad21ed42951d4a79ac631be`. El [registro de QA](qa/2026-12-10-compose-phase-0.md) documenta las decisiones, los comandos y los resultados observados antes del piloto.

### Fase 1 · Componentes hoja y filas


- [x] **`MIG-01`** · 16 de diciembre de 2026 · `item_about_row.xml` → [AboutInfoRow.kt](../app/src/main/java/com/cabgon/blackhawk/ui/compose/AboutInfoRow.kt)
  - **Prioridad / Riesgo** Baja / Baja | **Etiquetas** `[KMP-READY]`
  - **Integración** Reemplazo directo. `AboutInfoRows` conserva la etiqueta, el valor, el orden de filas duplicadas y los separadores. Desde MIG-02 se compone dentro de la tarjeta.
  - **Verificación** Pixel 10a, API 37. Pasaron 8 pruebas funcionales y 3 de captura. Los 7 pares coincidieron al 100 % con el comparador de Studio. Se renderizaron 4 vistas previas. Se verificaron texto largo, letra al 200 % y modo nocturno.
  - **Evidencia** [Informe](../migration_artifacts/mig01-walkthrough.artifact.md) · [Auditoría](../migration_artifacts/mig01-visual_audit_report.md) · [JUnit funcional](../migration_artifacts/verification/final-functional.xml) · [JUnit de capturas](../migration_artifacts/verification/final-screenshots.xml) · [Pruebas de filas](../app/src/androidTest/java/com/cabgon/blackhawk/ui/compose/AboutInfoRowTest.kt).
  - **Trazabilidad** `v6.1.4` · [Commit `9accefb7605d`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/9accefb7605ddac3fff9a7b5cacedd7f6f40f2e2) · [Verificación local](#commit-de-mig-01-y-mig-02).

- [x] **`MIG-02`** · 19 de diciembre de 2026 · `item_about_card.xml` → [AboutCard.kt](../app/src/main/java/com/cabgon/blackhawk/ui/compose/AboutCard.kt)
  - **Prioridad / Riesgo** Baja / Baja | **Portabilidad** Cerrada el 21 de diciembre de 2026 mediante `AboutCardIconKey`, que mantiene el estado independiente de recursos Android.
  - **Integración** Reemplazo directo en [AboutFragment](../app/src/main/java/com/cabgon/blackhawk/ui/AboutFragment.kt) con un `ComposeView` por tarjeta, `BhmTheme` y las filas de MIG-01. Se retiraron el XML de tarjeta y sus referencias a ViewBinding.
  - **Verificación** Compilaron app y pruebas en `devDebug` y `stagingDebug`. Pasaron 2 pruebas JVM por variante y 16 instrumentadas en `devDebug` (11 funcionales y 5 de capturas) en Pixel 9 administrado, API 28. Se renderizaron 3 vistas previas.
  - **Paridad** Los 7 pares conservaron sus dimensiones a 320 dp. Coincidió entre el 99.79 % y el 99.93 % de los píxeles con ImageIO local. Se aceptó el suavizado de bordes. Se verificaron nota, filas, progreso al 0 %, 50 % y 100 %, título al 200 %, orden de lectura y paquete seleccionado.
  - **Evidencia** [Informe](../migration_artifacts/walkthrough.artifact.md) · [Auditoría](../migration_artifacts/visual_audit_report.md) · [JUnit](../migration_artifacts/verification/about-card-final-instrumented.xml) · [Pruebas de estado](../app/src/test/java/com/cabgon/blackhawk/ui/compose/AboutCardUiStateTest.kt) · [Pruebas de tarjeta](../app/src/androidTest/java/com/cabgon/blackhawk/ui/compose/AboutCardTest.kt) · [Pruebas del fragmento](../app/src/androidTest/java/com/cabgon/blackhawk/ui/AboutFragmentTest.kt).
  - **Trazabilidad** `v6.1.4` · [Commit `9accefb7605d`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/9accefb7605ddac3fff9a7b5cacedd7f6f40f2e2) · [Verificación local](#commit-de-mig-01-y-mig-02).

- [x] **`MIG-03`** | `app/src/main/res/layout/fragment_about.xml` (retirado) → [AboutScreen.kt](../app/src/main/java/com/cabgon/blackhawk/ui/compose/AboutScreen.kt)
  - **Cierre al 21 de diciembre de 2026** [AboutFragment](../app/src/main/java/com/cabgon/blackhawk/ui/AboutFragment.kt) aloja una única `ComposeView` con `DisposeOnViewTreeLifecycleDestroyed` y entrega `AboutScreenUiState` y eventos. Se retiraron la cabecera, el botón, los mensajes y el `NestedScrollView` XML.
  - **Prioridad / Riesgo** Baja / Baja | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose` completada con reemplazo directo.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Versión y código, actualización manual, carga, error, perfil/catálogo ausentes, `@Preview`, pruebas verdes y DoD KMP.
  - **Portabilidad** Cerrada. `AboutCardUiState` usa `AboutCardIconKey`, una clave de dominio sin dependencias Android. `AboutCard` resuelve cada clave a su recurso en el borde Compose Android.
  - **Verificación** La refactorización de iconos pasó `testDevDebugUnitTest` 2/2 y `testStagingDebugUnitTest` 2/2. También pasaron `assembleDevDebug`, `assembleStagingDebug`, `assembleDevDebugAndroidTest` y `assembleStagingDebugAndroidTest`, y la `@Preview` de `AboutScreen` renderizó correctamente. Las pruebas instrumentadas previas de MIG-03 en API 28 pasaron 15/15. Dos pares visuales alcanzaron 99.18 % y 99.59 %; veredicto `PASS (accepted differences)`.
  - **Evidencia** [Walkthrough](../migration_artifacts/walkthrough.artifact.md) · [Auditoría visual](../migration_artifacts/visual_audit_report.md) · [AboutFragmentTest](../app/src/androidTest/java/com/cabgon/blackhawk/ui/AboutFragmentTest.kt) · [AboutScreenTest](../app/src/androidTest/java/com/cabgon/blackhawk/ui/compose/AboutScreenTest.kt).
  - **Trazabilidad** `Versión 6.11.13`, código `61112` | [Código `db17a05`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/db17a05) | [Registro `77da65b`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/77da65b)

- [x] **`MIG-04`** | [`app/src/main/res/layout/item_admin_audit_log.xml`](../app/src/main/res/layout/item_admin_audit_log.xml) → `AdminAuditLogRow.kt`
  - **Origen Kotlin** [AdminAuditLogAdapter](../app/src/main/java/com/cabgon/blackhawk/admin/frequencies/AdminAuditLogAdapter.kt#L9).
  - **Prioridad / Riesgo** Baja / Baja | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag` con `BuildConfig.COMPOSE_SURFACES` y el ID `admin_audit_log_row`.
  - **Criterio de aceptación** Orden de datos, fecha localizada, texto multilineal, acciones, `@Preview`, pruebas verdes y DoD KMP.
  - **Verificación** Tres pares XML/Compose alcanzaron coincidencia pixel a pixel al 100.00 %. Pasaron 185 pruebas unitarias en DevDebug y StagingDebug, además de los ensamblados Dev/Staging y AndroidTest.
  - **Trazabilidad** `Versión 6.11.12`, código `6121` | [Código `cdf0993ae9a9`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/cdf0993ae9a92306ae2cc4fea44755efce9b8513) · [Registro `de18d363ead3`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/de18d363ead3eb137b77a50f3593ff67ffb6fbe2)

- [x] **`MIG-05`** | [`app/src/main/res/layout/item_admin_enruta.xml`](../app/src/main/res/layout/item_admin_enruta.xml) → `AdminEnRutaRow.kt`
  - **Origen Kotlin** [AdminEnRutaAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/admin/enruta/AdminEnRutaAdapter.kt#L28).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag` con `BuildConfig.COMPOSE_SURFACES` y el ID `admin_enruta_row`.
  - **Criterio de aceptación** Identidad del elemento al pulsar, estados y acciones visibles. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Verificación visual** La similitud de las tres capturas XML/Compose fue del 99.79 %, 99.58 % y 99.82 %. El grupo de acciones presenta un desplazamiento de redondeo de 1–2 px en dos estados.
  - **Pruebas automatizadas** Pasaron 190 pruebas en `devDebug` y 190 en `stagingDebug`, sin fallos ni omisiones. Incluyen la apertura en vertical y el desplazamiento en horizontal. Se verificaron ambos estados del flag y se compilaron los APK de depuración y AndroidTest de ambas variantes.
  - **Dispositivo físico** El 23 de diciembre de 2026, el responsable confirmó que concluyó las pruebas y que el funcionamiento es estable. El APK de la prueba fue `prodRelease` con `admin_enruta_row` activo y código `61113`. La entrega conserva `6.11.14` y corrige el código a `61114`.
  - **Trazabilidad** `Versión 6.11.14`, código `61114` | Código [`05ba5e444c40`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/05ba5e444c4082efcd64899cb4b753d4779517c0) · [Registro de versión](REGISTRO_VERSIONES.md) · Reversión [`f78a98a60c81`](https://github.com/CabgonDev/BlackHawkMaintenance/commit/f78a98a60c81ca6eb039107c6ce04e417575131a)

- [ ] **`MIG-06`** | [`app/src/main/res/layout/item_admin_gallery.xml`](../app/src/main/res/layout/item_admin_gallery.xml) → `AdminGalleryRow.kt`
  - **Origen Kotlin** [AdminGalleryAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/admin/gallery/AdminGalleryAdapter.kt#L7).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Miniatura, fallos de carga y acción enlazada a la identidad de la fila. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-07`** | [`app/src/main/res/layout/item_admin_generalities_rollback.xml`](../app/src/main/res/layout/item_admin_generalities_rollback.xml) → `AdminGeneralitiesVersionRow.kt`
  - **Origen Kotlin** [RollbackAdapter](../app/src/main/java/com/cabgon/blackhawk/admin/generalities/RollbackAdapter.kt#L8).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Versión, fecha, texto largo y confirmación para la fila correcta. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-08`** | [`app/src/main/res/layout/item_admin_generality_row2.xml`](../app/src/main/res/layout/item_admin_generality_row2.xml) → `AdminGeneralityTwoColumnRow.kt`
  - **Origen Kotlin** [AdminGeneralitiesRowsAdapter](../app/src/main/java/com/cabgon/blackhawk/admin/generalities/AdminGeneralitiesRowsAdapter.kt#L8).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Edición independiente por clave, cursor y reciclaje de dos columnas. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-09`** | [`app/src/main/res/layout/item_admin_generality_row3.xml`](../app/src/main/res/layout/item_admin_generality_row3.xml) → `AdminGeneralityThreeColumnRow.kt`
  - **Origen Kotlin** [AdminGeneralitiesRowsAdapter](../app/src/main/java/com/cabgon/blackhawk/admin/generalities/AdminGeneralitiesRowsAdapter.kt#L9).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Edición independiente por clave, cursor y reciclaje de tres columnas. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-10`** | [`app/src/main/res/layout/item_admin_generality_section.xml`](../app/src/main/res/layout/item_admin_generality_section.xml) → `AdminGeneralitySectionRow.kt`
  - **Origen Kotlin** [AdminGeneralitiesDraftAdapter](../app/src/main/java/com/cabgon/blackhawk/admin/generalities/AdminGeneralitiesDraftAdapter.kt#L9).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Identidad estable, texto largo y selección/edición en el renglón correcto. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-11`** | [`app/src/main/res/layout/item_admin_module.xml`](../app/src/main/res/layout/item_admin_module.xml) → `AdminModuleCard.kt`
  - **Origen Kotlin** [AdminModulesAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/admin/AdminModulesAdapter.kt#L17).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** El módulo correcto cubre toda la zona táctil y tiene etiqueta accesible. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-12`** | [`app/src/main/res/layout/item_ai_query_header.xml`](../app/src/main/res/layout/item_ai_query_header.xml) → `AiQueryHeader.kt`
  - **Origen Kotlin** [AiQueryFragment.QueryHeaderAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/AiQueryFragment.kt#L83).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Separación de filtros y búsqueda, foco, IME y conservación de valores. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-13`** | [`app/src/main/res/layout/item_ai_result.xml`](../app/src/main/res/layout/item_ai_result.xml) → `AiQueryResultRow.kt`
  - **Origen Kotlin** [ResultsAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/ResultsAdapter.kt#L11).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Texto, cita y apertura con identidad de documento y página. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-14`** | [`app/src/main/res/layout/item_citation.xml`](../app/src/main/res/layout/item_citation.xml) → `CitationRow.kt`
  - **Origen Kotlin** [CitationsAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/CitationsAdapter.kt#L7).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Cita truncada o extensa, lectura accesible y callback al documento correcto. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-15`** | [`app/src/main/res/layout/item_en_ruta_list.xml`](../app/src/main/res/layout/item_en_ruta_list.xml) → `EnRutaSummaryRow.kt`
  - **Origen Kotlin** [EnRutaListAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/enruta/EnRutaListAdapter.kt#L11).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Estado visible además del color, orden e identidad al abrir. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-16`** | [`app/src/main/res/layout/item_en_ruta_recarga.xml`](../app/src/main/res/layout/item_en_ruta_recarga.xml) → `EnRutaRecargaRow.kt`
  - **Origen Kotlin** [EnRutaRecargaAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/enruta/EnRutaRecargaAdapter.kt#L10).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Unidades y cifras localizadas, acciones en la recarga seleccionada. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-17`** | [`app/src/main/res/layout/item_footer_more.xml`](../app/src/main/res/layout/item_footer_more.xml) → `ResultsMoreFooter.kt`
  - **Origen Kotlin** [FooterAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/FooterAdapter.kt#L7).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Cargar más, progreso y bloqueo de pulsaciones repetidas. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-18`** | [`app/src/main/res/layout/item_gallery.xml`](../app/src/main/res/layout/item_gallery.xml) → `GalleryGridItem.kt`
  - **Origen Kotlin** [GalleryAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/gallery/GalleryAdapter.kt#L11).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Miniatura, formato de medio, contenido accesible y apertura de su elemento. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-19`** | [`app/src/main/res/layout/item_gallery_featured.xml`](../app/src/main/res/layout/item_gallery_featured.xml) → `GalleryFeaturedItem.kt`
  - **Origen Kotlin** [GalleryAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/gallery/GalleryAdapter.kt#L12).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Destacado con proporción y clic que usa su identidad. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-20`** | [`app/src/main/res/layout/item_gen_table_header2.xml`](../app/src/main/res/layout/item_gen_table_header2.xml) → `GeneralityTwoColumnHeader.kt`
  - **Origen Kotlin** [GeneralitiesBlocksAdapter](../app/src/main/java/com/cabgon/blackhawk/content/generalities/GeneralitiesBlocksAdapter.kt#L6).
  - **Prioridad / Riesgo** Baja / Baja | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Alineación con filas y texto ampliado sin solapamiento. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-21`** | [`app/src/main/res/layout/item_gen_table_header3.xml`](../app/src/main/res/layout/item_gen_table_header3.xml) → `GeneralityThreeColumnHeader.kt`
  - **Origen Kotlin** [GeneralitiesBlocksAdapter](../app/src/main/java/com/cabgon/blackhawk/content/generalities/GeneralitiesBlocksAdapter.kt#L7).
  - **Prioridad / Riesgo** Baja / Baja | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Alineación con filas y texto ampliado sin solapamiento. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-22`** | [`app/src/main/res/layout/item_gen_table_row2.xml`](../app/src/main/res/layout/item_gen_table_row2.xml) → `GeneralityTwoColumnRow.kt`
  - **Origen Kotlin** [GeneralitiesBlocksAdapter](../app/src/main/java/com/cabgon/blackhawk/content/generalities/GeneralitiesBlocksAdapter.kt#L8).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Alineación de dos columnas, lectura y valores multilineales. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-23`** | [`app/src/main/res/layout/item_gen_table_row3.xml`](../app/src/main/res/layout/item_gen_table_row3.xml) → `GeneralityThreeColumnRow.kt`
  - **Origen Kotlin** [GeneralitiesBlocksAdapter](../app/src/main/java/com/cabgon/blackhawk/content/generalities/GeneralitiesBlocksAdapter.kt#L9).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Alineación de tres columnas, lectura y valores multilineales. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-24`** | [`app/src/main/res/layout/item_gen_table_title.xml`](../app/src/main/res/layout/item_gen_table_title.xml) → `GeneralityTableTitle.kt`
  - **Origen Kotlin** [GeneralitiesBlocksAdapter](../app/src/main/java/com/cabgon/blackhawk/content/generalities/GeneralitiesBlocksAdapter.kt#L10).
  - **Prioridad / Riesgo** Baja / Baja | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Semántica de encabezado y salto de línea con fuente ampliada. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-25`** | [`app/src/main/res/layout/item_generality_section.xml`](../app/src/main/res/layout/item_generality_section.xml) → `GeneralitySectionRow.kt`
  - **Origen Kotlin** [GeneralitiesSectionsAdapter](../app/src/main/java/com/cabgon/blackhawk/content/generalities/GeneralitiesSectionsAdapter.kt#L9).
  - **Prioridad / Riesgo** Baja / Baja | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Selección mediante ID, título largo y zona táctil completa. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-26`** | [`app/src/main/res/layout/item_inspection_120h.xml`](../app/src/main/res/layout/item_inspection_120h.xml) → `Inspection120hRow.kt`
  - **Origen Kotlin** [Inspection120hListAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/adapters/Inspection120hListAdapter.kt#L85).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Estado/progreso, entrada y acciones sobre la inspección 120 h correcta. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-27`** | [`app/src/main/res/layout/item_inspection_40h.xml`](../app/src/main/res/layout/item_inspection_40h.xml) → `Inspection40hRow.kt`
  - **Origen Kotlin** [Inspection40hListAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/adapters/Inspection40hListAdapter.kt#L85).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Estado/progreso, entrada y acciones sobre la inspección 40 h correcta. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-28`** | [`app/src/main/res/layout/item_inspection_480h.xml`](../app/src/main/res/layout/item_inspection_480h.xml) → `Inspection480hRow.kt`
  - **Origen Kotlin** [Inspection480hListAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/adapters/Inspection480hListAdapter.kt#L85).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Estado/progreso, entrada y acciones sobre la inspección 480 h correcta. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-29`** | [`app/src/main/res/layout/item_local_part_hit.xml`](../app/src/main/res/layout/item_local_part_hit.xml) → `LocalPartResultRow.kt`
  - **Origen Kotlin** [LocalPartHitAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/LocalPartHitAdapter.kt#L23).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Coincidencia visible y acción vinculada al resultado seleccionado. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-30`** | [`app/src/main/res/layout/item_manual.xml`](../app/src/main/res/layout/item_manual.xml) → `ManualListRow.kt`
  - **Origen Kotlin** [ManualsFragment.ManualsAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/ManualsFragment.kt#L160).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Estado disponible/descarga, accesibilidad y apertura del manual correcto. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-31`** | [`app/src/main/res/layout/item_manual_header.xml`](../app/src/main/res/layout/item_manual_header.xml) → `ManualResultHeader.kt`
  - **Origen Kotlin** [SikorskyPartHitAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/adapters/SikorskyPartHitAdapter.kt#L10), [ResultsAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/ResultsAdapter.kt#L12).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Agrupación estable y encabezado compatible con ambos adaptadores. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-32`** | [`app/src/main/res/layout/item_part_hit.xml`](../app/src/main/res/layout/item_part_hit.xml) → `PartResultRow.kt`
  - **Origen Kotlin** [SikorskyPartHitAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/adapters/SikorskyPartHitAdapter.kt#L11).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Identidad del resultado al abrir, textos extensos y navegación al recurso correcto. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-33`** | [`app/src/main/res/layout/item_part_occurrence.xml`](../app/src/main/res/layout/item_part_occurrence.xml) → `PartOccurrenceRow.kt`
  - **Origen Kotlin** [PartOccurrenceAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/PartOccurrenceAdapter.kt#L24).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Referencia y página correctas al pulsar, con foco accesible. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-34`** | [`app/src/main/res/layout/item_pending_approval_step_active.xml`](../app/src/main/res/layout/item_pending_approval_step_active.xml) → `PendingApprovalActiveStep.kt`
  - **Origen Kotlin** [PendingApprovalActivity / include](../app/src/main/java/com/cabgon/blackhawk/ui/PendingApprovalActivity.kt#L26).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Paso activo anunciado, descripción legible y encaje al ampliar fuente. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-35`** | [`app/src/main/res/layout/item_preflight.xml`](../app/src/main/res/layout/item_preflight.xml) → `PreflightSummaryRow.kt`
  - **Origen Kotlin** [PreflightAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/preflight/PreflightAdapter.kt#L101).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Estado/progreso, acciones correctas y actualización del ítem por clave. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-36`** | [`app/src/main/res/layout/item_preflight_checklist.xml`](../app/src/main/res/layout/item_preflight_checklist.xml) → `InspectionChecklistRow.kt`
  - **Origen Kotlin** [Inspection120hChecklistAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/inspection120h/Inspection120hChecklistAdapter.kt#L14), [Inspection40hChecklistAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/inspection40h/Inspection40hChecklistAdapter.kt#L15), [Inspection480hChecklistAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/inspection480h/Inspection480hChecklistAdapter.kt#L14), [PreflightChecklistAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/preflight/PreflightChecklistAdapter.kt#L14).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Identidad estable, edición y foco tras reciclaje en los cuatro consumidores. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-37`** | [`app/src/main/res/layout/item_preflight_section_header.xml`](../app/src/main/res/layout/item_preflight_section_header.xml) → `InspectionChecklistSectionHeader.kt`
  - **Origen Kotlin** [Inspection120hChecklistAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/inspection120h/Inspection120hChecklistAdapter.kt#L15), [Inspection40hChecklistAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/inspection40h/Inspection40hChecklistAdapter.kt#L16), [Inspection480hChecklistAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/inspection480h/Inspection480hChecklistAdapter.kt#L15), [PreflightChecklistAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/preflight/PreflightChecklistAdapter.kt#L15).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Etiqueta de sección, orden y actualización correcta en los cuatro consumidores. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-38`** | [`app/src/main/res/layout/item_search_result.xml`](../app/src/main/res/layout/item_search_result.xml) → `PdfOccurrenceRow.kt`
  - **Origen Kotlin** [OccurrenceResultAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/pdf/OccurrenceResultAdapter.kt#L21).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Resaltado, página de destino y selección al regresar al visor. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-39`** | [`app/src/main/res/layout/register_spinner_item.xml`](../app/src/main/res/layout/register_spinner_item.xml) → `RegistrationOptionRow.kt`
  - **Origen Kotlin** [RegisterActivity](../app/src/main/java/com/cabgon/blackhawk/ui/RegisterActivity.kt#L89).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Texto localizado, selección accesible e identidad de opción en ambos estados del selector. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-40`** | [`app/src/main/res/layout/row_frequency.xml`](../app/src/main/res/layout/row_frequency.xml) → `FrequencyRow.kt`
  - **Origen Kotlin** [FrequenciesAdapter](../app/src/main/java/com/cabgon/blackhawk/content/frequencies/FrequenciesAdapter.kt#L16).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Texto y estado legible, selección y apertura del detalle correcto. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-41`** | [`app/src/main/res/layout/row_user_admin.xml`](../app/src/main/res/layout/row_user_admin.xml) → `AdminUserRow.kt`
  - **Origen Kotlin** [UsersAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/admin/users/UsersAdapter.kt#L12).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Nombres largos, actualización del rol y acción en la cuenta elegida. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-42`** | [`app/src/main/res/layout/row_user_request.xml`](../app/src/main/res/layout/row_user_request.xml) → `PendingUserRow.kt`
  - **Origen Kotlin** [UsersAdapter](../app/src/main/java/com/cabgon/blackhawk/ui/admin/users/UsersAdapter.kt#L13).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Estado pendiente y acciones en la cuenta seleccionada sin duplicar la solicitud. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

### Fase 2 · Pantallas y modales de complejidad baja a media

- [ ] **`MIG-43`** | [`app/src/main/res/layout/bottomsheet_frequency_detail.xml`](../app/src/main/res/layout/bottomsheet_frequency_detail.xml) → `FrequencyDetailSheet.kt`
  - **Origen Kotlin** [FrequencyDetailBottomSheet](../app/src/main/java/com/cabgon/blackhawk/content/frequencies/FrequencyDetailBottomSheet.kt#L15).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** `Migrate to Compose`.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Apertura desde la fila seleccionada, contenido largo y cierre. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-44`** | [`app/src/main/res/layout/fragment_admin_audit_log.xml`](../app/src/main/res/layout/fragment_admin_audit_log.xml) → `AdminAuditLogScreen.kt`
  - **Origen Kotlin** [AdminAuditLogFragment](../app/src/main/java/com/cabgon/blackhawk/admin/frequencies/AdminAuditLogFragment.kt#L15).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Orden, paginación o carga según el flujo actual y estados vacío/error. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-45`** | [`app/src/main/res/layout/fragment_en_ruta_list.xml`](../app/src/main/res/layout/fragment_en_ruta_list.xml) → `EnRutaListScreen.kt`
  - **Origen Kotlin** [EnRutaListFragment](../app/src/main/java/com/cabgon/blackhawk/ui/enruta/EnRutaListFragment.kt#L16).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Orden, selección, vacío, offline y retorno del detalle sin perder posición. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-46`** | [`app/src/main/res/layout/fragment_frequencies.xml`](../app/src/main/res/layout/fragment_frequencies.xml) → `FrequenciesScreen.kt`
  - **Origen Kotlin** [FrequenciesFragment](../app/src/main/java/com/cabgon/blackhawk/content/frequencies/FrequenciesFragment.kt#L19).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Selectores, filtros, detalle correcto, estado del catálogo y retorno. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-47`** | [`app/src/main/res/layout/fragment_gallery.xml`](../app/src/main/res/layout/fragment_gallery.xml) → `GalleryScreen.kt`
  - **Origen Kotlin** [GalleryFragment](../app/src/main/java/com/cabgon/blackhawk/ui/gallery/GalleryFragment.kt#L13).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Grilla, destacado, miniaturas, vacío, error y apertura del ítem correcto. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-48`** | [`app/src/main/res/layout/fragment_generalities.xml`](../app/src/main/res/layout/fragment_generalities.xml) → `GeneralitiesScreen.kt`
  - **Origen Kotlin** [GeneralitiesFragment](../app/src/main/java/com/cabgon/blackhawk/content/generalities/GeneralitiesFragment.kt#L11).
  - **Prioridad / Riesgo** Baja / Baja | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Catálogo, selección de sección, carga/ausencia local y retorno. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-49`** | [`app/src/main/res/layout/fragment_generality_section.xml`](../app/src/main/res/layout/fragment_generality_section.xml) → `GeneralitySectionScreen.kt`
  - **Origen Kotlin** [GeneralitiesSectionFragment](../app/src/main/java/com/cabgon/blackhawk/content/generalities/GeneralitiesSectionFragment.kt#L11).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Tablas, alineación de columnas, contenido largo y scroll. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-50`** | [`app/src/main/res/layout/fragment_inspections_home.xml`](../app/src/main/res/layout/fragment_inspections_home.xml) → `InspectionsHomeScreen.kt`
  - **Origen Kotlin** [InspectionsHomeFragment](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/InspectionsHomeFragment.kt#L10).
  - **Prioridad / Riesgo** Baja / Baja | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Tarjetas 40/120/480 h y rutas existentes, tamaños adaptativos y foco. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

### Fase 3 · Flujos críticos, visores y hosts nativos

- [ ] **`MIG-51`** | [`app/src/main/res/layout/activity_gallery_video_fullscreen.xml`](../app/src/main/res/layout/activity_gallery_video_fullscreen.xml) → `GalleryVideoFullscreenScreen.kt`
  - **Origen Kotlin** [GalleryVideoFullscreenActivity](../app/src/main/java/com/cabgon/blackhawk/ui/gallery/GalleryVideoFullscreenActivity.kt#L17).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[ANDROID-VIEW]` `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Posición, controles, rotación, salida y liberación del reproductor. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-52`** | [`app/src/main/res/layout/activity_login.xml`](../app/src/main/res/layout/activity_login.xml) → `LoginScreen.kt`
  - **Origen Kotlin** [LoginActivity](../app/src/main/java/com/cabgon/blackhawk/ui/LoginActivity.kt#L122).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Credenciales, biometría, cuenta aprobada, recuperación e IME con restauración de estado. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-53`** | [`app/src/main/res/layout/activity_pdf_viewer.xml`](../app/src/main/res/layout/activity_pdf_viewer.xml) → `PdfViewerScreen.kt`
  - **Origen Kotlin** [PdfViewerActivity](../app/src/main/java/com/cabgon/blackhawk/ui/pdf/PdfViewerActivity.kt#L24), [AndroidXPdfViewerFragment](../app/src/main/java/com/cabgon/blackhawk/ui/pdf/AndroidXPdfViewerFragment.kt#L26).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[FRAGMENT-HOST]` `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Páginas, zoom, selección, búsqueda, URI y reapertura tras recreación sin duplicar el visor. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-54`** | [`app/src/main/res/layout/activity_pending_approval.xml`](../app/src/main/res/layout/activity_pending_approval.xml) → `PendingApprovalScreen.kt`
  - **Origen Kotlin** [PendingApprovalActivity](../app/src/main/java/com/cabgon/blackhawk/ui/PendingApprovalActivity.kt#L26).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Pasos de aprobación, actualización del perfil y transición al estado correcto. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-55`** | [`app/src/main/res/layout/activity_register.xml`](../app/src/main/res/layout/activity_register.xml) → `RegisterScreen.kt`
  - **Origen Kotlin** [RegisterActivity](../app/src/main/java/com/cabgon/blackhawk/ui/RegisterActivity.kt#L23).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Selectores, validación, envío único, error, teclado y restauración del formulario. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-56`** | [`app/src/main/res/layout/activity_rejected.xml`](../app/src/main/res/layout/activity_rejected.xml) → `RejectedScreen.kt`
  - **Origen Kotlin** [RejectedActivity](../app/src/main/java/com/cabgon/blackhawk/ui/RejectedActivity.kt#L23).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Motivo vacío y presente, salida y retorno según el flujo actual. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-57`** | [`app/src/main/res/layout/activity_startup.xml`](../app/src/main/res/layout/activity_startup.xml) → `StartupScreen.kt`
  - **Origen Kotlin** [StartupActivity](../app/src/main/java/com/cabgon/blackhawk/ui/StartupActivity.kt#L43).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Splash, reentrada, resolución offline, destino de sesión y precedencia de actualización obligatoria. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-58`** | [`app/src/main/res/layout/activity_suspended.xml`](../app/src/main/res/layout/activity_suspended.xml) → `SuspendedScreen.kt`
  - **Origen Kotlin** [SuspendedActivity](../app/src/main/java/com/cabgon/blackhawk/ui/SuspendedActivity.kt#L25).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Estado de suspensión, opciones vigentes y retorno sin acceso indebido. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-59`** | [`app/src/main/res/layout/activity_update_required.xml`](../app/src/main/res/layout/activity_update_required.xml) → `RequiredUpdateScreen.kt`
  - **Origen Kotlin** [UpdateRequiredActivity](../app/src/main/java/com/cabgon/blackhawk/ui/UpdateRequiredActivity.kt#L78).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Progreso y cancelación, reanudación, permisos de instalación y recuperación al volver. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-60`** | [`app/src/main/res/layout/bottomsheet_gallery_upload.xml`](../app/src/main/res/layout/bottomsheet_gallery_upload.xml) → `GalleryUploadSheet.kt`
  - **Origen Kotlin** [GalleryUploadBottomSheet](../app/src/main/java/com/cabgon/blackhawk/ui/gallery/GalleryUploadBottomSheet.kt#L28).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Selección y permisos, compresión, progreso, error y reintento sin duplicar envíos. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-61`** | [`app/src/main/res/layout/dialog_admin_frequency_edit.xml`](../app/src/main/res/layout/dialog_admin_frequency_edit.xml) → `AdminFrequencyEditDialog.kt`
  - **Origen Kotlin** [AdminFrequenciesFragment](../app/src/main/java/com/cabgon/blackhawk/admin/frequencies/AdminFrequenciesFragment.kt#L20).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Validación, errores, confirmación y edición de la fila correcta. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-62`** | [`app/src/main/res/layout/dialog_create_inspection_120h.xml`](../app/src/main/res/layout/dialog_create_inspection_120h.xml) → `CreateInspection120hDialog.kt`
  - **Origen Kotlin** [CreateInspection120hDialogFragment](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/CreateInspection120hDialogFragment.kt#L32).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Validación 120 h, lotes, cancelación y recuperación sin duplicar la creación. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-63`** | [`app/src/main/res/layout/dialog_create_inspection_40h.xml`](../app/src/main/res/layout/dialog_create_inspection_40h.xml) → `CreateInspection40hDialog.kt`
  - **Origen Kotlin** [CreateInspection40hDialogFragment](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/CreateInspection40hDialogFragment.kt#L32).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Validación 40 h, lotes, cancelación y recuperación sin duplicar la creación. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-64`** | [`app/src/main/res/layout/dialog_create_inspection_480h.xml`](../app/src/main/res/layout/dialog_create_inspection_480h.xml) → `CreateInspection480hDialog.kt`
  - **Origen Kotlin** [CreateInspection480hDialogFragment](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/CreateInspection480hDialogFragment.kt#L32).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Validación 480 h, lotes, cancelación y recuperación sin duplicar la creación. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-65`** | [`app/src/main/res/layout/dialog_en_ruta_recarga.xml`](../app/src/main/res/layout/dialog_en_ruta_recarga.xml) → `EnRutaRecargaDialog.kt`
  - **Origen Kotlin** [EnRutaDetailFragment](../app/src/main/java/com/cabgon/blackhawk/ui/enruta/EnRutaDetailFragment.kt#L259).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Validación, teclado y guardado único al confirmar una recarga. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-66`** | [`app/src/main/res/layout/dialog_pdf_progress.xml`](../app/src/main/res/layout/dialog_pdf_progress.xml) → `PdfExportProgressDialog.kt`
  - **Origen Kotlin** [InspectionPdfExportUi](../app/src/main/java/com/cabgon/blackhawk/ui/pdf/InspectionPdfExportUi.kt#L10).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[ANDROID-VIEW]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Finalización, cancelación, error y cierre al recrear, con el exportador vigente. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-67`** | [`app/src/main/res/layout/dialog_preflight_new.xml`](../app/src/main/res/layout/dialog_preflight_new.xml) → `NewPreflightDialog.kt`
  - **Origen Kotlin** [PreflightNewDialog](../app/src/main/java/com/cabgon/blackhawk/ui/preflight/PreflightNewDialog.kt#L21).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Campos iniciales, validación, arranque offline e idempotencia. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-68`** | [`app/src/main/res/layout/dialog_role_picker.xml`](../app/src/main/res/layout/dialog_role_picker.xml) → `UserRolePickerDialog.kt`
  - **Origen Kotlin** [UsersListFragment](../app/src/main/java/com/cabgon/blackhawk/ui/admin/users/UsersListFragment.kt#L169).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Rol indicado, confirmación y autorización de cambios al ejecutarlos. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-69`** | [`app/src/main/res/layout/dialog_signature.xml`](../app/src/main/res/layout/dialog_signature.xml) → `SignatureDialog.kt`
  - **Origen Kotlin** [PreflightChecklistFragment](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/PreflightChecklistFragment.kt#L302), [Inspection120hChecklistFragment](../app/src/main/java/com/cabgon/blackhawk/ui/inspection120h/Inspection120hChecklistFragment.kt#L590), [Inspection40hChecklistFragment](../app/src/main/java/com/cabgon/blackhawk/ui/inspection40h/Inspection40hChecklistFragment.kt#L620), [Inspection480hChecklistFragment](../app/src/main/java/com/cabgon/blackhawk/ui/inspection480h/Inspection480hChecklistFragment.kt#L590), [SignatureView](../app/src/main/java/com/cabgon/blackhawk/ui/preflight/SignatureView.kt#L10).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[ANDROID-VIEW]` `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Lienzo, coordenadas, limpiar, cancelar, firmar y exportar con el contrato actual. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-70`** | [`app/src/main/res/layout/fragment_admin_enruta.xml`](../app/src/main/res/layout/fragment_admin_enruta.xml) → `AdminEnRutaScreen.kt`
  - **Origen Kotlin** [AdminEnRutaFragment](../app/src/main/java/com/cabgon/blackhawk/ui/admin/enruta/AdminEnRutaFragment.kt#L17).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Carga, filtros y acciones con visibilidad por rol. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-71`** | [`app/src/main/res/layout/fragment_admin_frequencies.xml`](../app/src/main/res/layout/fragment_admin_frequencies.xml) → `AdminFrequenciesScreen.kt`
  - **Origen Kotlin** [AdminFrequenciesFragment](../app/src/main/java/com/cabgon/blackhawk/admin/frequencies/AdminFrequenciesFragment.kt#L21).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Edición, permisos, persistencia y estado actualizado tras guardar. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-72`** | [`app/src/main/res/layout/fragment_admin_gallery.xml`](../app/src/main/res/layout/fragment_admin_gallery.xml) → `AdminGalleryScreen.kt`
  - **Origen Kotlin** [AdminGalleryFragment](../app/src/main/java/com/cabgon/blackhawk/ui/admin/gallery/AdminGalleryFragment.kt#L17).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Confirmación de acciones, estados de moderación, permisos y reintentos. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-73`** | [`app/src/main/res/layout/fragment_admin_generalities_draft.xml`](../app/src/main/res/layout/fragment_admin_generalities_draft.xml) → `AdminGeneralitiesDraftScreen.kt`
  - **Origen Kotlin** [AdminGeneralitiesDraftFragment](../app/src/main/java/com/cabgon/blackhawk/admin/generalities/AdminGeneralitiesDraftFragment.kt#L13).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Borradores, selección, edición y acciones autorizadas. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-74`** | [`app/src/main/res/layout/fragment_admin_generalities_rollback.xml`](../app/src/main/res/layout/fragment_admin_generalities_rollback.xml) → `AdminGeneralitiesRollbackScreen.kt`
  - **Origen Kotlin** [AdminGeneralitiesRollbackFragment](../app/src/main/java/com/cabgon/blackhawk/admin/generalities/AdminGeneralitiesRollbackFragment.kt#L13).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Versión seleccionada, confirmación, fallo y actualización tras restaurar contenido. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-75`** | [`app/src/main/res/layout/fragment_admin_generality_edit.xml`](../app/src/main/res/layout/fragment_admin_generality_edit.xml) → `AdminGeneralityEditScreen.kt`
  - **Origen Kotlin** [AdminGeneralitiesEditSectionFragment](../app/src/main/java/com/cabgon/blackhawk/admin/generalities/AdminGeneralitiesEditSectionFragment.kt#L14).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[ANDROID-VIEW]` `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Foco, IME, inserción y reciclaje de campos, guardado y restauración del borrador. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-76`** | [`app/src/main/res/layout/fragment_admin_home.xml`](../app/src/main/res/layout/fragment_admin_home.xml) → `AdminHomeScreen.kt`
  - **Origen Kotlin** [AdminHomeFragment](../app/src/main/java/com/cabgon/blackhawk/ui/admin/AdminHomeFragment.kt#L13).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[ANDROID-VIEW]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Módulos visibles por rol y retorno a su destino. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-77`** | [`app/src/main/res/layout/fragment_ai_query.xml`](../app/src/main/res/layout/fragment_ai_query.xml) → `AiQueryScreen.kt`
  - **Origen Kotlin** [AiQueryFragment](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/AiQueryFragment.kt#L25).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Consulta, filtros, resultados y citas con identidad estable, apertura PDF y estados offline. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-78`** | [`app/src/main/res/layout/fragment_en_ruta_detail.xml`](../app/src/main/res/layout/fragment_en_ruta_detail.xml) → `EnRutaDetailScreen.kt`
  - **Origen Kotlin** [EnRutaDetailFragment](../app/src/main/java/com/cabgon/blackhawk/ui/enruta/EnRutaDetailFragment.kt#L24).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[ANDROID-VIEW]` `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Cambios y recargas, scroll, teclado, sincronización y restauración sin duplicar efectos. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-79`** | [`app/src/main/res/layout/fragment_gallery_viewer.xml`](../app/src/main/res/layout/fragment_gallery_viewer.xml) → `GalleryViewerScreen.kt`
  - **Origen Kotlin** [GalleryViewerFragment](../app/src/main/java/com/cabgon/blackhawk/ui/gallery/GalleryViewerFragment.kt#L20).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[ANDROID-VIEW]` `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Imagen/video, reproducción, retorno de pantalla completa y liberación de recursos. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-80`** | [`app/src/main/res/layout/fragment_inspection_120h_checklist.xml`](../app/src/main/res/layout/fragment_inspection_120h_checklist.xml) → `Inspection120hChecklistScreen.kt`
  - **Origen Kotlin** [Inspection120hChecklistFragment](../app/src/main/java/com/cabgon/blackhawk/ui/inspection120h/Inspection120hChecklistFragment.kt#L30).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[ANDROID-VIEW]` `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Progreso, concurrencia, firma y exportación 120 h con recuperación. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-81`** | [`app/src/main/res/layout/fragment_inspection_40h_checklist.xml`](../app/src/main/res/layout/fragment_inspection_40h_checklist.xml) → `Inspection40hChecklistScreen.kt`
  - **Origen Kotlin** [Inspection40hChecklistFragment](../app/src/main/java/com/cabgon/blackhawk/ui/inspection40h/Inspection40hChecklistFragment.kt#L30).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[ANDROID-VIEW]` `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Progreso, concurrencia, firma y exportación 40 h con recuperación. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-82`** | [`app/src/main/res/layout/fragment_inspection_480h_checklist.xml`](../app/src/main/res/layout/fragment_inspection_480h_checklist.xml) → `Inspection480hChecklistScreen.kt`
  - **Origen Kotlin** [Inspection480hChecklistFragment](../app/src/main/java/com/cabgon/blackhawk/ui/inspection480h/Inspection480hChecklistFragment.kt#L30).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[ANDROID-VIEW]` `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Progreso, concurrencia, firma y exportación 480 h con recuperación. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-83`** | [`app/src/main/res/layout/fragment_inspection120h_list.xml`](../app/src/main/res/layout/fragment_inspection120h_list.xml) → `Inspection120hListScreen.kt`
  - **Origen Kotlin** [Inspection120hListFragment](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/Inspection120hListFragment.kt#L16).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Progreso, permisos, historial y creación/retiro 120 h sin perder identidad. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-84`** | [`app/src/main/res/layout/fragment_inspection40h_list.xml`](../app/src/main/res/layout/fragment_inspection40h_list.xml) → `Inspection40hListScreen.kt`
  - **Origen Kotlin** [Inspection40hListFragment](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/Inspection40hListFragment.kt#L15).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Progreso, permisos, historial y creación/retiro 40 h sin perder identidad. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-85`** | [`app/src/main/res/layout/fragment_inspection480h_list.xml`](../app/src/main/res/layout/fragment_inspection480h_list.xml) → `Inspection480hListScreen.kt`
  - **Origen Kotlin** [Inspection480hListFragment](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/Inspection480hListFragment.kt#L16).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Progreso, permisos, historial y creación/retiro 480 h sin perder identidad. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-86`** | [`app/src/main/res/layout/fragment_manuals.xml`](../app/src/main/res/layout/fragment_manuals.xml) → `ManualsScreen.kt`
  - **Origen Kotlin** [ManualsFragment](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/ManualsFragment.kt). Incluir la fila de carpeta [item_manual_folder.xml](../app/src/main/res/layout/item_manual_folder.xml), su expansión y la navegación del árbol IADS.
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Filtros, acciones de descarga, catálogo local, progreso y apertura de la identidad seleccionada. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-87`** | [`app/src/main/res/layout/fragment_part_numbers.xml`](../app/src/main/res/layout/fragment_part_numbers.xml) → `PartNumbersScreen.kt`
  - **Origen Kotlin** [PartNumbersFragment](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/PartNumbersFragment.kt#L22).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[ANDROID-VIEW]` `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Consulta y coincidencias, foco/IME, selección de resultado y restauración de scroll. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-88`** | [`app/src/main/res/layout/fragment_preflight_checklist.xml`](../app/src/main/res/layout/fragment_preflight_checklist.xml) → `PreflightChecklistScreen.kt`
  - **Origen Kotlin** [PreflightChecklistFragment](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/PreflightChecklistFragment.kt#L25).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[ANDROID-VIEW]` `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Progreso, firma, exportación, aislamiento por cuenta y recuperación offline. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-89`** | [`app/src/main/res/layout/fragment_preflight_list.xml`](../app/src/main/res/layout/fragment_preflight_list.xml) → `PreflightListScreen.kt`
  - **Origen Kotlin** [PreflightListFragment](../app/src/main/java/com/cabgon/blackhawk/ui/fragments/PreflightListFragment.kt#L17).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Identidad, orden, borrado/creación, recuperación y sincronización offline. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-90`** | [`app/src/main/res/layout/fragment_users_admin.xml`](../app/src/main/res/layout/fragment_users_admin.xml) → `UsersAdminScreen.kt`
  - **Origen Kotlin** [UsersAdminFragment](../app/src/main/java/com/cabgon/blackhawk/ui/admin/users/UsersAdminFragment.kt#L9).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[ANDROID-VIEW]` `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Pestañas, selección al rotar, estado de cada página y permisos. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-91`** | [`app/src/main/res/layout/fragment_users_list.xml`](../app/src/main/res/layout/fragment_users_list.xml) → `UsersListScreen.kt`
  - **Origen Kotlin** [UsersListFragment](../app/src/main/java/com/cabgon/blackhawk/ui/admin/users/UsersListFragment.kt#L24).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Filtros, confirmaciones y actualizaciones de usuario con el rol vigente. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

### Fase 4 · Navegación y retiro de infraestructura XML

Migrar la cabecera y el shell juntos, una vez que los destinos del drawer estén listos. Mantener rutas de Activities externas, intents y permisos en su dueño Android. Antes del corte, enumerar drawer y menús de pantalla, historial, botón Atrás, retorno del visor, sesión expirada y restauración por rol. Adoptar Navigation Compose cuando los destinos del nuevo grafo sean composables. [Migración de navegación](https://developer.android.com/develop/ui/compose/migrate/migration-scenarios/navigation)

- [ ] **`MIG-92`** | [`app/src/main/res/layout/activity_main.xml`](../app/src/main/res/layout/activity_main.xml) → `MainNavigationShell.kt`
  - **Origen Kotlin** [MainActivity](../app/src/main/java/com/cabgon/blackhawk/ui/MainActivity.kt#L28).
  - **Prioridad / Riesgo** Alta / Alta | **Etiquetas** `[CRITICA]` `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Drawer, historial y retorno, roles, rutas privilegiadas y restauración de la selección. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-93`** | [`app/src/main/res/layout/drawer_header_premium.xml`](../app/src/main/res/layout/drawer_header_premium.xml) → `MainDrawerHeader.kt`
  - **Origen Kotlin** [MainActivity / headerLayout](../app/src/main/java/com/cabgon/blackhawk/ui/MainActivity.kt#L129).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Feature Flag`.
  - **Criterio de aceptación** Texto y foco del encabezado, ancho compacto y coherencia con el drawer. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **`MIG-94`** | [`app/src/main/res/layout/fragment_admin_panel.xml`](../app/src/main/res/layout/fragment_admin_panel.xml) → `LegacyAdminPanelScreen.kt`
  - **Origen Kotlin** [AdminPanelFragment](../app/src/main/java/com/cabgon/blackhawk/admin/AdminPanelFragment.kt#L9).
  - **Prioridad / Riesgo** Media / Media | **Etiquetas** `[KMP-READY]`
  - **Acción en Android Studio** Bloque de `Migrate Project to Compose`.
  - **Rollout** `Reemplazo directo`.
  - **Criterio de aceptación** Determinar alcanzabilidad en las variantes y comparar el render si se conserva. Retirar XML junto con el contenedor solo si se confirma que carece de consumidores. Informe visual, `@Preview`, pruebas verdes y DoD KMP.
  - **Trazabilidad** `Versión checklist: v6.0.0` | `PR/Commit: pendiente`

- [ ] **Retirar flags, layouts y ViewBinding de forma verificable.** Cerrar los fallbacks después de su ventana de observación y del rollback ensayado. Buscar consumidores en todos los source sets, XML y menús. Retirar ViewBinding del módulo cuando desaparezcan todas las referencias, incluidos los harnesses debug y las pruebas. Los recursos y componentes nativos que aún se usen se documentan con su consumidor.

> **Nota de cierre para flags temporales.** Al finalizar el checklist, revisar cada `MIG-XX` con `Rollout: Feature Flag`. Retirar `bhmComposeDevSurfaces`, `bhmComposeStagingSurfaces`, `bhmComposeProdSurfaces`, los IDs de `COMPOSE_SURFACES`, `ComposeSurfaceFlags` y las ramas XML solo después de completar el rollout, probar el rollback y confirmar que no quedan consumidores. Mantener `compileOnly(libs.compose.ui.preview)` mientras existan anotaciones `@Preview` en fuentes `main`. Si las previews se trasladan a `src/debug` o a pruebas, retirar también ese `compileOnly` y conservar únicamente las dependencias necesarias para el tooling de debug.

- [ ] **Verificar el corte final.** Probar navegación desde cada entrada, recreación, regreso de pantallas externas, CTAs por rol, instalación de actualización con datos existentes y el APK prod firmado y minificado. Archivar diferencias visuales, resultados de pruebas y lista final de hosts Android intencionales.

## 6. Primer lote y cinco riesgos

### Primer lote de «Acerca de»

Las filas (MIG-01), las tarjetas (MIG-02) y la pantalla completa (MIG-03) de «Acerca de» ya se integraron con reemplazo directo y sus XML se retiraron. Se conservaron la ruta del menú lateral, los estados de carga, error y datos ausentes, y el desplazamiento y la recreación verificados con [AboutFragmentTest](../app/src/androidTest/java/com/cabgon/blackhawk/ui/AboutFragmentTest.kt). La evidencia visual de MIG-03 queda en [walkthrough.artifact.md](../migration_artifacts/walkthrough.artifact.md) y [visual_audit_report.md](../migration_artifacts/visual_audit_report.md).

### Riesgos prioritarios

1. **Arranque, sesión y actualización obligatoria.** `StartupActivity`, `LoginActivity` y `UpdateRequiredActivity` concentran decisiones de acceso, persistencia y efectos con el sistema. Conservar orden y propiedad de efectos. Probar cuenta, red, reentrada y descarga interrumpida con los dos renderers. [Arranque](../app/src/main/java/com/cabgon/blackhawk/ui/StartupActivity.kt) · [OTA](../app/src/main/java/com/cabgon/blackhawk/ui/UpdateRequiredActivity.kt)
2. **Visor PDF y reproducción.** Recreación, orientación y vuelta desde pantalla completa pueden perder posición o duplicar recursos del visor/reproductor. Mantener su ciclo de vida nativo y medir memoria, página, zoom y liberación con los tests de visor. [Visor PDF](../app/src/main/java/com/cabgon/blackhawk/ui/pdf/PdfViewerActivity.kt) · [Video](../app/src/main/java/com/cabgon/blackhawk/ui/gallery/GalleryVideoFullscreenActivity.kt)
3. **Escrituras offline, lotes y firmas.** Los flujos de Preflight e inspección tienen recuperación y propiedad de datos. La recomposición o el cambio de renderer no deben reenviar comandos. Cubrir duplicados, reconexión, recreación, coordenadas de firma y exportación. [Repositorio de Preflight](../app/src/main/java/com/cabgon/blackhawk/data/preflight/PreflightRepository.kt) · [Operaciones por lotes](../app/src/main/java/com/cabgon/blackhawk/data/inspection/InspectionBatchWorkload.kt)
4. **Reciclaje y estado editable.** Las filas compartidas, `RecyclerContentLayout` y los campos admin necesitan identidad estable y recuperación de foco. Comparar scroll, memoria y reuso con formularios y listas grandes. [Contenedor](../app/src/main/java/com/cabgon/blackhawk/ui/widgets/RecyclerContentLayout.kt) · [Pruebas de reciclaje](../app/src/androidTest/java/com/cabgon/blackhawk/ui/widgets/EditableAdapterRecyclingTest.kt)
5. **Navegación y variantes de release.** El drawer aplica rutas por rol y `prodRelease` usa R8 y reducción de recursos. Validar historial, privilegios y retorno con ambas UIs, y build firmado con locks y verificación estricta. [MainActivity](../app/src/main/java/com/cabgon/blackhawk/ui/MainActivity.kt) · [CI de firma](../.github/workflows/release-signing.yml)
