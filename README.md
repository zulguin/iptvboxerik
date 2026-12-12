# Galería APK
Galería Android en español, para fotos y videos del celular. Android 11 o posterior. No usa cuenta, anuncios, nube ni permiso de Internet. Los archivos no forman parte de este repositorio y no se suben a GitHub.
![Icono de Galería APK](arte/icono.svg)

## Descarga
[**Descargar Galería APK 0.1.1**](descargas/Galeria-APK-0.1.1-prueba.apk?raw=true) · [SHA-256](descargas/Galeria-APK-0.1.1-prueba.apk.sha256)

Versión de prueba, con crédito «Creado por Doty y Erik Garcés». Si instalaste la 0.1.0 original, actualiza encima sin desinstalar: la 0.1.1 mantiene el mismo paquete y certificado. La clave de prueba no se publica. [Continuidad de la firma](docs/FIRMA.md). Compilación y seis pruebas unitarias verificadas; todavía sin probar el flujo completo en un teléfono real. Empieza con archivos de prueba que puedas reemplazar. No está en Play Store.

## Uso
- Otorga acceso a toda la biblioteca o solo a archivos que elijas (Android 14+). Explora fotos y videos y abre lo que quieras ver. Si un archivo no se puede reproducir, **Abrir con…** muestra aplicaciones compatibles disponibles.
- **Compartir** abre la lista oficial de Android. Elige WhatsApp u otra red que tengas instalada; la publicación o el envío se confirma en esa aplicación, no en Galería APK.
- **A papelera** prepara y verifica una copia privada antes del mensaje de confirmación de Android. **Restaurar** vuelve a guardar el medio en la biblioteca; **Vaciar** pide otra confirmación.
- El plazo de la papelera confirmada es de 7 días. La limpieza corre al abrir la app y en segundo plano cuando Android lo permite; no es una alarma exacta. Si no se puede determinar si Android completó un traslado interrumpido, se conserva la copia para recuperar en vez de purgarla. No desinstales ni borres los datos de la app con archivos importantes en esa papelera: restaura primero lo que quieras conservar.
- **Editar** no pisa el original. Fotos: giro, encuadre y filtros de color, exportados en PNG. Videos: recorte, giro o blanco y negro, exportados como MP4/H.264/AAC cuando el teléfono soporta la conversión.

## Compatibilidad
La extensión no garantiza que el contenido pueda abrirse. Fotos comunes (JPEG, PNG, WebP, GIF y otros admitidos por el sistema) y videos locales se muestran con los decodificadores de Android. HEIF/HEIC, AVIF, HEVC y otros dependen de la versión, del hardware y de la variante. TIFF, RAW y formatos profesionales o poco comunes no tienen garantía de reproducción/edición nativa. **Abrir con…** permite delegar a otra app. Para video también importan los códecs dentro del contenedor, no solo que diga MP4, MOV o MKV.

## Dependencias y fuentes elegidas
- [MediaStore y almacenamiento compartido](https://developer.android.com/training/data-storage/shared/media) y [selección de fotos en Android 14](https://developer.android.com/about/versions/14/changes/partial-photo-video-access).
- [AndroidX Media3](https://github.com/androidx/media), [Transformer](https://developer.android.com/media/implement/editing-app) y sus [formatos](https://developer.android.com/media/media3/transformer/supported-formats): edición y exportación de video local, sin añadir un transcodificador nativo externo.
- [AndroidX WorkManager](https://developer.android.com/topic/libraries/architecture/workmanager) para el mantenimiento programado de papelera. No puede prometer una hora exacta con la app detenida.
- [ImageDecoder](https://developer.android.com/reference/android/graphics/ImageDecoder), Canvas, MediaStore y [Android Sharesheet](https://developer.android.com/training/sharing/send): foto, almacenamiento y compartir nativos.
- Icono vectorial original de Galería APK, incluido como icono adaptativo y variante monocromática.

## Compilar
Android Studio o JDK 17+, Android SDK Platform 36 y Build Tools 35. Ejecuta `./gradlew assembleDebug testDebugUnitTest`. APK de prueba: `app/build/outputs/apk/debug/app-debug.apk`. No hay firma de distribución, envío a Play Store ni permisos de gestión de todos los archivos.
