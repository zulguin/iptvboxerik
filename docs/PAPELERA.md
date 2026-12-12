# Papelera local segura
- Android 11 o superior. Galería APK copia la foto o el video a su almacenamiento privado no respaldado y verifica tamaño y SHA-256. Solo si quedó guardada la copia de **cada** archivo abre la confirmación nativa de Android para retirar los originales. Requiere espacio en el teléfono; no mueve nada al servidor.
- Para mover una foto, si Android oculta su EXIF, la app pide acceso a los metadatos de ubicación del archivo. No se lee la ubicación del teléfono ni se inspecciona la foto por ese dato. Si el permiso no se concede y Android no entrega los bytes íntegros, el original no se mueve.
- Solo los borrados que Android confirmó tienen siete días de retención desde esa confirmación. La aplicación revisa el vencimiento al abrir y pide limpieza en segundo plano con WorkManager. Android puede retrasar la ejecución si el teléfono está apagado, restringe el trabajo o el usuario fuerza la detención. Se limpia cuando Android permite ejecutar el trabajo o cuando se abre la app.
- Cancelar intenta retirar la copia únicamente después de comprobar que el original todavía tiene los mismos bytes. Si la app se cerró o Android no entrega un resultado fiable, la copia que podría ser única queda en **Recuperación**, sin vencimiento y fuera de “Vaciar”; se puede restaurar. No se muestran ni modifican archivos trashed por otras galerías.
- Restaurar publica un archivo de MediaStore con los mismos bytes (incluido el EXIF presente en dichos bytes). Si usa una ruta válida intenta recuperar el álbum; en caso contrario guarda en Pictures o Movies/Galería APK. Android puede asignar otro nombre para evitar una colisión. Se verifica el archivo antes de publicarlo y retirar la copia privada.
- **No desinstales ni borres los datos de la app antes de restaurar lo que quieras conservar.** Esas operaciones borran la papelera privada. Vaciar exige confirmar en la interfaz y no se puede deshacer. Nunca se limpia el almacenamiento compartido al fondo.
- Algunas aplicaciones pueden modificar el original mientras el diálogo nativo está abierto. La interfaz copia la versión observada antes de solicitar el borrado; no bloquea escrituras de otras apps. Los fallos de lectura, espacio o metadatos previos cancelan el proceso.

## Comprobación en un teléfono de prueba (sin fotos personales)
1. Crea una foto y un MP4 sintéticos. Enviar ambos a Papelera, negar la solicitud nativa: ambos siguen en Galería. El lote no se perdió.
2. Repite aceptando: desaparecen de la galería y salen en Papelera, con copia y 7 días. Restaura uno: se publica y se quita de Papelera. Compara SHA-256 con los originales. El nombre puede variar si existe otra copia.
3. Enviar otra foto, interrumpir el proceso con la confirmación abierta y volver. Si falta respuesta de Android, debe poder recuperarse y no pasar a caducidad automática.
4. En una instalación de prueba con diferentes horas de vencimiento, prueba limpieza de activos a 6 días y a 7 días. Avanzar el reloj del teléfono solo en emulador o equipo de pruebas: afecta otras apps. Revisa que las copias de recuperación sigan intactas.
5. Confirma “Vaciar” en una instalación desechable, y comprueba que no haya cambios en otras galerías.

## Referencias y pruebas
- [Android: administrar medios compartidos, volúmenes y EXIF exacto](https://developer.android.com/training/data-storage/shared/media).
- [Android: cuándo se ejecuta trabajo periódico](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work#schedule_periodic_work).
- [AOSP: confirmación y ejecución de borrado](https://android.googlesource.com/platform/packages/providers/MediaProvider/+/refs/heads/main/src/com/android/providers/media/PermissionActivity.java). La papelera no toma RESULT_OK como única prueba de que se haya retirado cada original.
- Pruebas unitarias de retención, códigos de confirmación y rutas: `TrashPolicyTest`. No sustituyen la prueba con un proveedor MediaStore del teléfono.
