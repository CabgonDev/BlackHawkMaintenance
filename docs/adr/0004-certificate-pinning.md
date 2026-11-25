# ADR 0004 — Política de certificate pinning

Decisión de App v5.3.0, 2026-11-24

## Contexto

La app usa WBParts y servicios gestionados de Google Cloud y Firebase. El equipo controla el proyecto de Firebase, mientras que los proveedores gestionan las claves TLS y su rotación. Fijar esas claves podría interrumpir el acceso a las funciones, el contenido y la descarga del APK durante una rotación.

## Decisión

Se exige HTTPS y se mantiene la validación de certificados con las CA del sistema. Se evaluará el pinning por hostname para servicios con claves TLS gestionadas directamente por el equipo.

## Rotación y recuperación

Para incorporar pinning, publicar primero un APK que incluya los hashes SPKI de la clave activa y de una clave de reserva independiente. Mantener ambas claves disponibles durante el período de adopción y verificar el acceso en API 28 y en la API actual antes de cambiar el certificado del servidor. Comprobar la recuperación del canal OTA con la reserva.

Ante una interrupción, volver temporalmente a la clave previa o distribuir un APK correctivo firmado por el canal manual. La recuperación debe funcionar incluso cuando el endpoint fijado esté inaccesible.

[Configuración de seguridad de red de Android](https://developer.android.com/privacy-and-security/security-config)
