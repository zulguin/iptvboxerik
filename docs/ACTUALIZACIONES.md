# Actualizaciones de Galería APK

A partir de 0.1.3, Galería APK puede buscar una versión nueva al abrirla o volver a ella, con un máximo de una búsqueda automática cada cuatro horas. En modo automático usa solo una red activa, validada y no medida. Al terminar avisa dentro de la galería sin bloquear lo que estés haciendo. En **Actualizaciones** se puede desactivar ese modo, buscar manualmente o instalar una versión lista. Una búsqueda manual en una red medida pide confirmación antes de usarla. La app nunca instala ni abre el instalador sola. Si el sistema exige autorizar esta fuente, después hay que volver al menú y elegir **Instalar** otra vez.

Formato estricto de `descargas/actualizacion.json` en `zulguin/iptvboxerik`, rama `main`:

```json
{
  "versionCode": 4,
  "versionName": "0.1.3",
  "apk": "Galeria-APK-0.1.3-prueba.apk",
  "sha256": "<64 dígitos hexadecimales del SHA-256 del APK firmado>"
}
```

El nombre del APK debe ajustarse exactamente al patrón indicado y quedar junto al manifiesto. Solo se usa HTTPS sobre `raw.githubusercontent.com` en esa ruta exacta, sin redirecciones. El manifiesto pesa como máximo 4 KiB y el APK 32 MiB; hay límites de conexión, lectura y duración. Se comprueba el SHA-256 y se exige una versión superior con el mismo identificador y el único certificado de la edición oficial, que también debe firmar la instalación actual. La validación se repite antes de pasar el APK al instalador; Android verifica la actualización y requiere confirmación. No se consultan ni transmiten fotos, videos, datos de la papelera o telemetría; GitHub recibe las solicitudes de descarga normales. Se guarda solo una copia verificada en caché privada, servida al instalador por un FileProvider no exportado y permiso temporal de lectura.

Prueba completa recomendada, con fotos/videos sintéticos:
1. Instala una versión oficial que tenga el actualizador y crea una entrada en papelera.
2. Publica una versión posterior con su APK firmado y su manifiesto; vuelve a la galería bajo Wi-Fi y observa el aviso (o elige **Buscar ahora**).
3. Cierra el proceso y vuelve a abrir: la versión lista debe reaparecer en **Actualizaciones**.
4. Selecciona **Instalar**. Si Android exige habilitar el permiso, verifica que al regresar no se abre el instalador por sí solo. Repita **Instalar**, acepta el diálogo de Android y confirma que la papelera y sus archivos siguen presentes.
5. Prueba con una copia de desarrollo sin firmar y en red medida: no se acepta ni inicia automáticamente respectivamente. Comprueba que **Buscar ahora** sigue disponible con automáticas desactivadas.
