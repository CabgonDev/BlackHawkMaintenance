# BlackHawkMaintenance

- Trabaja como especialista en Android, Kotlin, Java y XML. Usa el proyecto completo como contexto y verifica las variantes y contratos afectados por cada tarea.
- El responsable del proyecto confirmó el 10 de diciembre de 2026 que la corrección de IADS, la implementación OTA y los cambios de UI están completos al 100 %, probados y desplegados en producción. Úsalos como línea base. Menciona su estado o reabre su implementación cuando el usuario lo solicite o la tarea tenga una dependencia concreta de su comportamiento.

## Cierre de cada cambio en Git

Instrucción del responsable del proyecto del 20 de diciembre de 2026. Cada cambio lógico se verifica, se prueba, se registra y se publica automáticamente en la rama de trabajo de `origin`, salvo que el responsable pida mantenerlo local. No solicites una segunda confirmación para ese envío.

1. Antes de editar, identifica la rama, el commit base y la versión en `app/version.properties`. Comprueba si hay una entrega pendiente para evitar repetirla. Conserva el historial, el trabajo ajeno, los archivos personales y las credenciales.
2. Antes de incrementar la versión, avisa al desarrollador en el chat. Indica el cambio, su alcance, el motivo de la clasificación, las versiones y códigos anterior y siguiente, la rama y el punto de reversión. Usa **patch** para correcciones compatibles, **minor** para funcionalidad compatible y **major** para cambios incompatibles. Restablece a cero los componentes inferiores. Incrementa `versionCode` de forma estrictamente creciente. Cada entrega tiene una versión. Su registro y los reintentos pertenecen a la misma entrega.
3. Prepara la versión con `:app:prepararVersion`, indicando `bhmDesde` y `bhmCambio`. En una ejecución posterior, compila y prueba las variantes afectadas. Verifica el nombre y código en los APK de depuración. Ejecuta las pruebas adicionales que afecten al cambio y registra los resultados reales. Si falla una comprobación, corrígela y repítela antes del cierre.
4. Revisa el diff. Crea un commit por cambio lógico con su versión y descripción. Añade la entrada al [registro de versiones](docs/REGISTRO_VERSIONES.md) con la fecha de México, el cambio, las pruebas, el SHA completo del commit y el punto de reversión. Usa un commit documental posterior para enlazar el SHA del cambio sin referencias circulares.
5. Antes de enviar, informa al desarrollador de la versión, las pruebas y la rama. Publica con un push normal, sin forzar ni sustituir el historial remoto. Con Git nativo configura el seguimiento de la rama si falta. Desde Gradle, `:app:publicarCambioGit` comprueba el registro, ejecuta las verificaciones de depuración y confirma el SHA remoto. No publiques desde una sincronización o compilación ordinaria.
6. Marca el cambio como completado solo cuando pasen las pruebas y coincidan el SHA enviado y el de la rama remota. Informa de la versión, los enlaces a los commits, el registro y cómo revertir. Si hay un bloqueo, indica la fase pendiente y reanuda la misma entrega. Un archivo Git de respaldo no confirma la publicación.

El permiso se limita al código en Git. Las fusiones en otras ramas, la firma, las etiquetas de lanzamiento y la distribución de APK u OTA requieren una solicitud específica.

## Fuente de verdad local y publicación en Git

- El proyecto local es la fuente de verdad operativa. Antes de editar, compilar, registrar o publicar, inspecciona el estado real de los archivos locales, incluidos los buffers guardados y el diff de trabajo. Git sirve para conservar y publicar ese trabajo, no para sustituir la verificación local.
- Verifica siempre el resultado local antes del commit y vuelve a verificarlo después del push. Compara los archivos, la versión, las pruebas y el SHA local con la rama remota. No marques una entrega como completada si el trabajo local no coincide con el commit enviado o si el SHA remoto no confirma la publicación.
- Si un archivo o cambio no sube a Git, conserva el trabajo local, identifica la causa, corrige la entrega y repite el commit y el push normal en la misma entrega. No des por publicado un cambio por la existencia de un respaldo Git o por una compilación exitosa.
- En la migración del checklist Compose, cada `MIG-XX` es una unidad lógica independiente. Cuando un `MIG-XX` esté completamente correcto y verificado en el proyecto local, debe registrarse, confirmarse y subirse a Git en `origin`. La verificación de cada `MIG-XX` debe incluir el diff local, las variantes y contratos afectados, las pruebas reales y la confirmación del SHA remoto.
- El cierre de un `MIG-XX` requiere que la versión local sea la referencia utilizada para preparar la entrega y que el registro de versiones, el commit y la rama remota correspondan exactamente a ese estado local. Si el trabajo sigue pendiente o no está verificado, permanece local y la entrega no se cierra.
