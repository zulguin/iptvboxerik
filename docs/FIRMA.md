# Firma de actualizaciones
La primera distribución de prueba fue 0.1.0. Su identificador es `cl.garces.galeriaclara`; este identificador se mantiene aunque cambie el nombre visible de la app. La huella **pública** SHA-256 del certificado de prueba es:

`82c861bd5c0b678f1be7f62e53cd2a8219a33074da338224bdf6380b57400bad`

Cada descarga oficial de este canal debe mantener la misma firma y aumentar `versionCode`. La clave privada **no** forma parte del repositorio. El responsable de firmar puede apuntar `GALERIA_UPDATE_KEYSTORE` a la copia protegida de la clave de prueba original al ejecutar `./gradlew assembleDebug`; una copia compilada con la clave local de otra máquina no actualiza el APK de este canal.

Comprueba la versión anterior y la candidata con `scripts/verificar-actualizacion.sh anterior.apk nueva.apk`, usando `apksigner` y `aapt` del SDK Android. Esta validación verifica la identidad para actualización; no reemplaza una instalación real. Fuente: [Cómo firmar una app Android](https://developer.android.com/studio/publish/app-signing).

Si Android no acepta instalar la actualización, no desinstales ni borres datos como primer paso. La papelera es almacenamiento privado de la app: restaura antes cualquier archivo que quieras conservar. Un futuro canal de Play Store con una clave distinta requeriría su propio plan de migración.
