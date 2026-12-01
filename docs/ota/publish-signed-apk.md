# Publicación reproducible de APK OTA

`scripts/publish-apk-ota.ps1` opera únicamente sobre el proyecto
`blackhawk-maintenance`, su bucket
`blackhawk-maintenance.firebasestorage.app`, el prefijo `ai/stable/apk/` y el
documento `ai_ota/channels`. Usa las credenciales locales de `gcloud` sin
imprimir el token. No despliega reglas, índices ni Functions.

Desde la raíz real del proyecto, después de compilar y verificar el release:

```powershell
.\scripts\publish-apk-ota.ps1 -VersionCode 561
.\scripts\publish-apk-ota.ps1 -VersionCode 561 -Apply
```

La primera ejecución valida paquete, `versionCode`, firma Cabgon, ausencia de
`DEBUGGABLE`, tamaño y SHA-256. Guarda el documento cloud exacto, metadatos del
objeto activo y destino, solicitudes de activación/rollback y checksums bajo
`C:\Users\t-he-\OneDrive\Desktop\BHM Codex\backups\pre-v561-ota-<UTC>`.
No realiza escrituras cloud.

`-Apply` crea `ai/stable/apk/release561.apk` con `if-generation-match=0`, MIME
APK y `Cache-Control: no-cache`. Un destino existente con otro contenido se
rechaza. Un objeto existente idéntico se verifica sin sobrescribirlo.
Descarga independientemente la generación exacta y repite hash, paquete,
versión y certificado antes de modificar Firestore.

El PATCH requiere que `updateTime` siga igual que en el snapshot y cambia
únicamente estos cinco campos:

- `stable.minAppVersionCode`
- `stable.config.appApkVersionCode`
- `stable.config.appApkPath`
- `stable.config.appApkBytes`
- `stable.config.appApkSha256`

Las notas, beta, modelo, índices, contenido y demás configuración se conservan
exactamente. La respuesta se compara con el snapshot y una segunda lectura
confirma la activación. El script imprime la ruta del respaldo y el comando
de rollback concreto.

Para restaurar los cinco campos anteriores:

```powershell
.\scripts\publish-apk-ota.ps1 -RollbackFrom '<snapshot impreso por la publicación>'
.\scripts\publish-apk-ota.ps1 -RollbackFrom '<snapshot impreso por la publicación>' -Apply
```

El rollback exige el `updateTime` de la activación registrada en
`publish-receipt.json`; si otra publicación o edición modificó el documento,
se detiene. Conserva todos los APK de Storage. Restaurar el canal detiene las
nuevas ofertas; un dispositivo ya actualizado necesita un `versionCode`
superior para una reversión de código que conserve datos.

El cliente solo ofrece APK con `versionCode` mayor al instalado. Para probar
la actualización desde 5.5.3 se usa una instalación 553 con sus datos intactos;
un dispositivo con 560 puede recibir la corrección 561.
