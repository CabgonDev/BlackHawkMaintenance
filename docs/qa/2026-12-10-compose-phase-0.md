# BlackHawkMaintenance · Preparación de Jetpack Compose

Inicio el 10 de diciembre de 2026. Revisión del 12 de diciembre de 2026. Línea base `dd90f6b`. Rama de trabajo `chore/compose-phase-0`.

## Decisiones

- Compose se habilita en `:app` con el plugin Kotlin `2.4.21` y BOM estable `2026.09.00`. El BOM resuelve Compose UI `1.12.1` y Material 3 `1.4.0`. Gradle rechazó Compose `1.13.1` con SDK `37.0`, y los metadatos de los AAR de `1.13.0` también requieren `37.1`.
- `BhmTheme` lee los recursos XML de color. Sus previews debug cubren ancho de 320 dp y modo oscuro con fuente al 200 %. El host Android decide el tratamiento de los insets. La paridad tipográfica y el padding se comparan en la integración de cada superficie.
- `ComposeSurfaceFlags` consulta una lista por variante. `-PbhmComposeDevSurfaces=surface_id` configura dev y `-PbhmComposeStagingSurfaces=surface_id` configura staging. Para habilitar varias, separar sus IDs con comas. La lista empieza vacía y `prodRelease` se compila con lista vacía. La reversión en QA consiste en recompilar con la propiedad vacía y reinstalar con `-r`. El piloto «Acerca de» se prepara para reemplazo directo según el checklist.
- Los workflows instalan explícitamente `platforms;android-37.0` para compilar. La matriz conectada vigente usa API 28 y 36. El catálogo local de SDK confirmó una imagen `google_apis` x86_64 para 37.0.

## Evidencia de línea base

- `testDevDebugUnitTest` aprobó 155 pruebas. `lintDevDebug` registró 0 errores y 60 advertencias. Los APK dev e instrumentado se ensamblaron.
- `AboutFragmentTest` aprobó 2 pruebas en API 28. La captura XML se tomó dentro del harness con scroll hacia «Frecuencias», en `devDebug`, 1080 × 1920, fuente 100 % y modo del sistema claro. SHA-256 `e95a1ba6ba82360e076aceb5334ca9ce06fc9b9b71b9824ad44a51ca5224374f`. [Captura XML del piloto](compose-phase-0/about-xml-api28.png)
- En API 28, `android-startup-smoke.sh` aprobó sus 4 verificaciones. Se conservaron las mediciones de arranque y los reportes de memoria y rendimiento de los fixtures históricos de PDF y sincronización en `app/build/compose-phase-0/`. Los tiempos de esta ejecución con carga concurrente sirven como registro de diagnóstico.
- La corrida conectada local de la base se interrumpió en el caso 73 de 94. Antes de la interrupción hubo dos aserciones fallidas, una de render de resultados y otra de reintento de red durante el arranque, y un caso omitido por la configuración de animación. El log quedó en `app/build/compose-phase-0/baseline-connected-api28.log`. En la ejecución de la base en GitHub, Functions pasó y `connectedDevDebugAndroidTest` falló en API 28 y 36. [Ejecución de GitHub Actions](https://github.com/CabgonDev/BlackHawkMaintenance/actions/runs/48605907824)

## Confirmación manual en Android Studio

El 12 de diciembre el responsable del proyecto confirmó que los tres pasos funcionaron en su instalación de Android Studio.

1. Abrió **Code → Migrate Project to Compose** y comprobó la disponibilidad de Codex.
2. Localizó **Migrate to Compose** en el editor de `item_about_row.xml`.
3. Visualizó **Compacto** y **Sistema oscuro y letra ampliada** en [BhmThemePreviews.kt](../../app/src/debug/java/com/cabgon/blackhawk/ui/compose/BhmThemePreviews.kt). Ambos ejemplos usan el tema claro de la app. El segundo simula el sistema en modo oscuro y fuente al 200 %.

La evidencia del IDE es la confirmación directa del responsable. Las capturas de dispositivo se identifican por separado. El plan de conversión del piloto se revisará antes de modificar los XML.

## Primera verificación con Compose habilitado · 10 de diciembre

- Gradle terminó con `--dependency-verification=strict` para `testDevDebugUnitTest`, `lintDevDebug`, `assembleDevDebug`, `assembleDevDebugAndroidTest`, `assembleStagingDebug` y `assembleProdRelease`. Pasaron 155 pruebas unitarias. Lint registró 0 errores y 62 advertencias. El APK de producción se generó con R8 y `apksigner verify` confirmó la firma.
- Generé `BuildConfig` con Gradle offline. Dev y staging recibieron sus respectivas listas y producción recibió la lista vacía. Repetí la generación con valores por defecto y las tres variantes quedaron con lista vacía.
- En API 28 pasaron las dos comprobaciones de tema/flags y las dos pruebas de «Acerca de». El tema reutiliza los colores XML comprobados y el botón registró un solo evento. Los logs locales están en `app/build/compose-phase-0/`.
- La primera ejecución en API 37 encontró que Espresso 3.5.0 llamaba por reflexión a `InputManager.getInstance()`. Con Espresso 3.7.0 pasaron las cuatro pruebas del tema, las flags y «Acerca de» en API 37. Las dos pruebas de «Acerca de» pasaron también con los APK de línea base en una instalación limpia del mismo emulador. [Notas de AndroidX Test](https://developer.android.com/jetpack/androidx/releases/test#espresso-3.7.0)

## Comprobaciones de cierre · 12 de diciembre

La verificación manual del IDE se complementó con [BhmThemeTest](../../app/src/androidTest/java/com/cabgon/blackhawk/ui/compose/BhmThemeTest.kt) y [AboutFragmentTest](../../app/src/androidTest/java/com/cabgon/blackhawk/ui/AboutFragmentTest.kt). El primero monta el ejemplo de las vistas previas en el contenedor XML de la actividad principal y aplica el mismo tratamiento de barras que la app. Comprueba los cuatro límites del contenido, los colores XML, un área táctil mínima de 48 × 48 dp y una sola acción por toque. La altura visible del botón es de 40 dp en API 28. La prueba mide el área táctil con `touchBoundsInRoot`.

| Comprobación | Resultado |
| --- | --- |
| Gradle con verificación estricta y caché local | Compilaron `devDebug`, `stagingDebug`, `prodRelease` y el APK de instrumentación. Firma de producción verificada con `apksigner`. |
| Pruebas unitarias y lint de desarrollo | 155 aprobadas, 0 omitidas. Lint registró 0 errores y 59 advertencias. |
| API 28 | 5 de 5 pruebas focalizadas y 4 de 4 comprobaciones de arranque. [Tema en el contenedor XML](compose-phase-0/theme-api28.png) · [Acerca de con Compose habilitado](compose-phase-0/about-after-api28.png) |
| API 37.0 | 5 de 5 pruebas focalizadas en dos ejecuciones consecutivas. [Tema en el contenedor XML](compose-phase-0/theme-api37.png) · [Acerca de con Compose habilitado](compose-phase-0/about-after-api37.png) |
| Repetición con Firebase local en API 28 | Se probaron de nuevo los dos fallos y la omisión de la línea base. Pasaron el reintento de red y el caso de animaciones desactivadas. Se reprodujo la aserción previa de render de resultados en `WP2561`. El informe de la suite general sigue abierto. |
| Imágenes de CI | Ambos flujos declaran la plataforma 37.0. El selector de QA aceptó los dos formatos del catálogo local para 28, 36 y 37.0 y rechazó una versión ausente en ambos formatos. La matriz de GitHub sigue en 28 y 36. Incluir 37 en la matriz requiere comprobar el arranque de la imagen en el runner. |

En la primera corrida de API 37, la carga de los paquetes locales superó los 15 segundos del test de «Acerca de». También apareció un aviso del emulador por falta de respuesta de Google Play Services. Se repitieron los cinco casos con los mismos APK y el mismo límite de tiempo. Se conservaron las capturas de la última ejecución, sin el aviso superpuesto.

El cierre acredita la preparación y el registro de la línea base. La verificación del día 12 cubrió los casos indicados. La suite conectada completa sigue sin un resultado satisfactorio en CI.

### Comparación de referencia en API 28

Se usó el mismo emulador de 1080 × 1920, 420 dpi y escala de texto predeterminada. Tras desplazar la pantalla hasta «Frecuencias» con los mismos datos sintéticos, el contenido de la [referencia XML](compose-phase-0/about-xml-api28.png) y de la captura con Compose habilitado coincide píxel por píxel fuera de la barra de estado. La pantalla continúa en XML.

| Mediana de tres ejecuciones en `devDebug` | Referencia `dd90f6b` | Compose habilitado |
| --- | ---: | ---: |
| Arranque tras detener el proceso, `am start -W` (WaitTime) | 2 541 ms | 4 069 ms |
| Memoria PSS del proceso instrumentado al abrir el contenedor de «Acerca de» | 105 367 KiB | 126 820 KiB |

Estas muestras se tomaron durante la compilación y con APK de depuración. La diferencia observada merece seguimiento con el equipo en reposo antes de atribuirla a Compose. El desplazamiento programático fue instantáneo y `gfxinfo` solo recogió un fotograma por muestra. Para evaluar fluidez en el piloto se necesita un desplazamiento continuo. Las mediciones y los registros locales están en `app/build/compose-phase-0/`.

Para repetir las capturas, instalar ambos APK de desarrollo en un emulador de pruebas con datos sintéticos y ejecutar el siguiente comando. La instrumentación guarda `theme-qa.png` y `about-qa.png` en la caché privada de la app.

```shell
adb shell am instrument -w -r -e captureTheme true -e captureAbout true -e class com.cabgon.blackhawk.ui.compose.BhmThemeTest,com.cabgon.blackhawk.ui.AboutFragmentTest com.cabgon.blackhawk.dev.test/androidx.test.runner.AndroidJUnitRunner
```

## Próximo piloto · MIG-01 a MIG-03

1. Generar y revisar el plan para la fila, la tarjeta y la pantalla de «Acerca de» antes de aplicar la conversión.
2. Probar la fila y la tarjeta con textos largos y al 200 %, después integrarlas en la ruta «Acerca de». Comparar las capturas con la misma variante, tamaño, escala, datos sintéticos y modo del sistema. Comprobar orden de foco, contraste, objetivos táctiles e insets de barras y gestos.
3. Para comparar rendimiento de «Acerca de», ejecutar el mismo arranque en frío y recorrido de scroll con ambas versiones. Guardar `am start -W`, `gfxinfo ... framestats` y `dumpsys meminfo` con el APK y API registrados. Usar ejecuciones repetidas en el mismo dispositivo para interpretar la variación.
