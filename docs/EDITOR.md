# Editor local de Galería APK

- **Fotos**: ImageDecoder de Android lee las imágenes compatibles con el dispositivo. El editor aplica giro, recorte centrado (1:1, 4:5, 16:9), blanco y negro, cálido, frío o sepia. La vista previa usa el mismo algoritmo que la copia final. La exportación es PNG (una imagen fija, máximo 4096 px por lado y 12 MP, sin metadatos de la foto original).
- **Videos**: Android VideoView previsualiza el tramo antes de exportar. Media3 Transformer aplica el recorte elegido, giro y blanco y negro opcionales, y exporta MP4 con AVC/H.264 y, si hay audio, AAC. El resultado apunta a SDR. La resolución, formatos y códecs de entrada dependen de Android, del fabricante y del hardware. La vista previa muestra el tramo original, no simula el efecto aplicado.
- **Copias**: MediaStore publica la salida solo después de completar la escritura. El editor jamás abre la URI original para escribir. Las imágenes se colocan en `Pictures/Galería APK` y los videos en `Movies/Galería APK`.

## Prueba manual sugerida

1. Editar una copia de un JPEG: elegir sepia, giro 90° y 1:1. Confirmar que la copia PNG tiene la forma y el color vistos en la vista previa, y que el original no cambió.
2. Editar una copia de un MP4 de 10 s, seleccionando de 2 a 6 s aproximadamente, blanco y negro y giro 90°. Verificar que la copia dura cerca de 4 s, rota y reproduce audio si existía. Probar cancelar otra exportación.
3. Abrir un HEIC/AVIF/GIF y un video de códec no soportado en un dispositivo de prueba. Si no decodifica, comprobar que el aviso advierte la limitación sin modificar el archivo.

Fuentes primarias: [Android ImageDecoder](https://developer.android.com/reference/android/graphics/ImageDecoder) · [Android: acceso a contenido multimedia compartido](https://developer.android.com/training/data-storage/shared/media) · [Media3 Transformer: editor](https://developer.android.com/media/implement/editing-app) · [Proyecto Media3](https://github.com/androidx/media) · [Formatos compatibles](https://developer.android.com/media/platform/supported-formats).
