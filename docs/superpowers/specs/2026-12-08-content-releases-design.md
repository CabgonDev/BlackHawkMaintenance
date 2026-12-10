# Versiones coordinadas de contenido OTA

Diseño autorizado por el usuario el 8 de diciembre de 2026 para agregar manuales sin recompilar. Proyecto real: `C:\Users\t-he-\AndroidStudioProjects\BlackHawkMaintenance`. Respaldo previo: `pre-content-release-ota-20261208-163713`, SHA-256 `2E7D9441145743345D94C199876FB05D1150D66462374FF01C3BF203D459DA2B`.

## Contrato

El canal `ai_ota/channels` añade opcionalmente `stable.contentReleases.IADS` y `stable.contentReleases.SIKORSKY`: `{version, storagePath, bytes, sha256, downloadBytes}`. El objeto referido contiene `{schemaVersion:1, package, version, minAppVersionCode, catalog, queryIndex, partsIndex}`. Cada artefacto exige ruta, tamaño y SHA-256. `downloadBytes` incluye una sola vez cada objeto de la instalación completa y se comprueba antes del consentimiento; el cliente rechaza presupuestos publicados inferiores al contenido real. Los objetos viven en `content/releases/<paquete>/<version>/`; los PDFs inmutables en `<paquete>/manuals/objects/<sha256>.pdf`.

El catálogo es autoritativo para esa versión, mantiene `remotePath` lógico como identidad y añade `storagePath` físico, `pages`, tamaño, SHA-256 y caché `<paquete>/objects/<sha256>.pdf`. Dos rutas lógicas pueden reutilizar el mismo PDF/caché cuando tamaño y SHA-256 coinciden. Versiones anteriores permanecen disponibles. No se cambian los manifiestos/índices legacy: las apps anteriores conservan su flujo.

## Instalación

La oferta captura solo el puntero remoto. Después del consentimiento, preparar fija manifiesto y catálogo. Se descargan a un directorio de versión y se verifican hashes, esquemas SQLite, rutas de manual/página y páginas físicas de PDF antes de reemplazar un único puntero activo. Fallo, cancelación o falta de espacio conservan el contenido activo anterior. El cambio a datos móviles sin consentimiento detiene las transferencias. No se mezcla el catálogo base con una versión activa. La revisión mínima compatible de app es 5101.

La identidad durable del release conserva su versión y SHA aunque el payload se dañe. La misma versión inmutable se puede reparar desde sus objetos publicados; esa operación mantiene la protección contra downgrade y contra sustitución de una misma versión con otro SHA.

La activación ocurre exclusivamente en Startup, antes de MainActivity. Esto evita cambiar la revisión PDF bajo resultados o visores abiertos. No hay Worker que active contenido mientras se navega. La sección Manuales queda disponible en ambos paquetes y filtra localmente por título/ruta; cada fila abre la identidad lógica del catálogo activo.

## Publicación

Un publicador Python procesa un catálogo editorial aprobado completo: PDF → texto por página → FTS; RPSTL IADS o filas de partes aprobadas → índice de partes. No se presume extracción universal de tablas ni OCR. Un PDF escaneado sin texto o una tabla declarada sin extracción válida impide publicar. Las rutas/IDs permanecen estables. Se descargan solo objetos PDF nuevos/modificados; los índices se distribuyen como snapshots completos.

El modo watch automatiza la construcción/publicación cuando cambia el catálogo aprobado mientras el proceso está ejecutándose. No implica un servicio cloud desplegado. Publicar usa ADC, objetos inmutables, verificación por descarga y una transacción monotónica sobre el puntero del paquete; conserva otros campos. No se publicará contenido de producción durante el desarrollo sin un resultado validado y revisable.

## Aceptación

Un PDF nuevo aparece en el catálogo y en Consultas; una fila PN aprobada aparece en Números de parte con su PDF/página. Reinicio offline mantiene ese conjunto. Corrupción, referencia inexistente, página fuera de rango, versión incompatible, downgrade, fallo parcial y cancelación no activan conjuntos incompletos. Regresión de IADS, SIKORSKY y del visor PDF corregido. No hay cambios de UI a Compose ni migración iOS dentro de esta entrega.
