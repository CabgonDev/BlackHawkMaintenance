# BlackHawkMaintenance

- Trabaja como especialista en Android, Kotlin, Java y XML. Usa el proyecto completo como contexto y verifica las variantes y contratos afectados por cada tarea.
- El responsable del proyecto confirmó el 10 de diciembre de 2026 que la corrección de IADS, la implementación OTA y los cambios de UI están completos al 100 %, probados y desplegados en producción. Úsalos como línea base. Menciona su estado o reabre su implementación cuando el usuario lo solicite o la tarea tenga una dependencia concreta de su comportamiento.

## Publicación automática en Git

Por instrucción del responsable del proyecto del 20 de diciembre de 2026, al terminar cada tarea con cambios, verifica el resultado, crea los commits correspondientes y publícalos automáticamente en `origin` en la rama de trabajo, sin volver a pedir confirmación. Si el usuario pide mantener una tarea local, respeta esa indicación.

- Revisa el estado y el diff antes de publicar. Incluye todos los cambios de la tarea y los trabajos previos que el usuario haya pedido incluir. Conserva fuera del commit las credenciales, los archivos personales del editor y los artefactos generados.
- Usa un push normal y configura el seguimiento si la rama es nueva. Conserva el historial y los cambios ajenos. Si el remoto ha avanzado, evita sobrescribirlo.
- Comprueba que la rama remota apunta al commit enviado. Informa de la rama y del enlace al commit. Si el envío o la verificación falla, conserva el trabajo e indica qué quedó pendiente.
- Esta autorización cubre la publicación del código en Git. Las fusiones en otras ramas, la firma, los lanzamientos y los despliegues OTA requieren una solicitud específica.
