# Editor local de Galería APK

## Qué hace
- **Fotos y video**: encuadre centrado en 1:1, 4:5, 16:9, 9:16 y 4:3; giro de 90°, espejo horizontal; filtros blanco y negro, cálido, frío, sepia, vívido, mate y cine. En «Luz y color» se pueden combinar brillo, contraste, saturación y temperatura con cualquier filtro. «Ver original» alterna la vista sin tocar la edición, y «Restablecer» vuelve a los valores iniciales.
- **Fotos**: Android ImageDecoder lee las imágenes compatibles. Canvas usa el mismo procesamiento para la vista previa y la exportación PNG. La copia no conserva metadatos ni animación y se limita a 4096 px por lado y 12 MP.
- **Videos**: recorte por inicio y final, opción de silenciar el audio y vista previa con ExoPlayer usando los mismos efectos que Media3 Transformer. Si el equipo reproduce el original pero no admite efectos en vivo, el editor intenta reproducir sin efectos y muestra un aviso. El archivo exportado es MP4 SDR (H.264 y, si se conserva, audio AAC). Los códecs y el renderizado dependen del dispositivo.
- **Grabación segura**: el editor nunca abre la URI original en modo de escritura. MediaStore publica la copia solo después de terminar de escribirla. Salidas: `Pictures/Galería APK` y `Movies/Galería APK`. No hay cuenta ni internet para estas funciones.

## Prueba manual sugerida
1. Abrir una foto JPEG, combinar un filtro con brillo y temperatura, cambiar a 9:16, girar, espejar. Alternar «Ver original» y exportar. Abrir ambos archivos: el primero queda intacto y el segundo refleja todos los cambios.
2. Abrir un MP4 con audio, seleccionar de 2 s a 6 s, aplicar un filtro y encuadre 1:1, silenciar y exportar. Confirmar que la copia dura cerca de 4 s, muestra el aspecto elegido y no tiene audio. Repetir y cancelar sin añadir una copia inválida.
3. Probar JPEG, PNG, HEIC/AVIF y varios formatos de video según capacidades del dispositivo. Para archivos que no se puedan decodificar o exportar, debe aparecer un aviso y conservarse el original.

Referencias: [Guía oficial POCO C40, edición de galería](https://ams-go.buy.mi.com/uk/servicecenter/file/POCO_C40_User_Guide___uk?binaryId=204632&namespaceId=2&publicationId=204657#page=25), [Xiaomi 14T: editor de video](https://www.mi.com/uk/support/faq/details/KA-513012/), [Android ImageDecoder](https://developer.android.com/reference/android/graphics/ImageDecoder), [Media3 Transformer](https://developer.android.com/media/implement/editing-app), [Formatos de Android](https://developer.android.com/media/platform/supported-formats).
