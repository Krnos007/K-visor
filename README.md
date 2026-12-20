# K-visor

**Kronos Empire** · Galería inteligente, OCR y baúl privado.

K-visor es una aplicación Android nativa construida con Kotlin y Jetpack Compose. Su principio de diseño es simple: la galería es la pantalla principal; las herramientas avanzadas aparecen solo cuando se necesitan.

## Identidad
- Nombre: K-visor
- Application ID: `com.kronosempire.kvisor`
- Plataforma inicial: Android
- Min SDK: 26 (Android 8.0)
- Lenguaje/UI: Kotlin + Jetpack Compose

## Funciones implementadas
- Galería local mediante MediaStore, con cuadrícula adaptable y visor a pantalla completa.
- Abrir imágenes compartidas desde otras aplicaciones y recibir una o varias imágenes.
- Navegación por gestos, detalles locales de imagen y lectura de metadatos EXIF disponibles (cámara, lente, exposición, ISO y GPS).
- Editor con rotación, enderezado, recortes por proporción y selección libre táctil, brillo, contraste, saturación, texto superpuesto ajustable, dibujo libre, borrador por trazos, comparación antes/después e historial unificado deshacer/rehacer (hasta 50 estados).
- Guardado como copia o sobre el original con solicitud de permisos de Android; las copias de recuperación del original se cifran con AES-GCM y Android Keystore, se verifican antes de usarse y pueden restaurarse después de reiniciar.
- Reemplazo seguro limitado a JPEG, PNG y WEBP compatibles; para otros formatos se conserva intacto el original y se ofrece guardar una copia.
- OCR contextual con ML Kit.
- Índice local cifrado de texto OCR para búsquedas posteriores.
- Álbumes por carpeta, favoritos persistentes y selección múltiple para compartir.
- Colecciones inteligentes para capturas, imágenes de cámara, duplicadas exactas y fotos similares.
- Análisis local bajo demanda: SHA-256 para duplicados exactos y huella perceptual para similitud visual; muestra progreso y permite cancelar.
- Cronología con indicador de fecha contextual y transitorio durante el desplazamiento, con recuentos de cámara, capturas, favoritos, duplicadas, similares y otras imágenes.
- Tablero visual personal de dos columnas, estilo Pinterest, con imágenes guardadas manualmente.
- Papelera privada con copias cifradas AES-GCM, PIN local protegido mediante PBKDF2 y acceso por huella cuando está disponible.
- Retención predeterminada de 30 días, agrupación por tiempo restante, restauración individual y eliminación definitiva de las copias vencidas.
- Solicitud de autorización de Android para eliminar originales en versiones compatibles; si se deniega, el original permanece en el dispositivo y se informa al usuario.

## Próximas etapas
- Implementar el baúl privado cifrado local, con OCR dentro del baúl, protección de miniaturas/metadatos y recuperación 100 % local.
- Completar la sustitución visual de texto reconocida por OCR, reconstruyendo el fondo y permitiendo insertar texto nuevo.
- Ampliar pruebas instrumentadas de edición, permisos MediaStore, papelera y restauración en dispositivos Android reales.
- Revisar compatibilidad de gestión de papelera en Android 8–10 y validar EXIF en distintos fabricantes.
- Modularizar la interfaz y ampliar pruebas automatizadas.

## Papelera y protección
- Las copias de la papelera y los respaldos de originales del editor se guardan en almacenamiento privado de la aplicación y se cifran con AES-256-GCM usando claves independientes protegidas por Android Keystore.
- Los respaldos de originales creados por versiones anteriores sin cifrado se migran a formato cifrado de forma verificada cuando se accede a ellos para guardar o restaurar.
- El PIN no se guarda en texto claro: se almacena una derivación PBKDF2 con sal aleatoria.
- El acceso biométrico utiliza la autenticación fuerte del dispositivo y mantiene el PIN como alternativa.
- La limpieza se ejecuta al iniciar la aplicación, al abrir la papelera y mediante una tarea periódica diaria de WorkManager; si Android suspende la tarea, se reintentará en la siguiente oportunidad.

## Privacidad y precisión
- La clasificación de capturas/cámara se basa en nombres y rutas disponibles en MediaStore; puede haber falsos positivos o elementos sin clasificar.
- Las fotos similares son candidatas visuales, no duplicados confirmados. El análisis no elimina ni altera archivos.
- El índice OCR cifra el texto reconocido localmente; algunos metadatos de consulta, como URI y fecha de modificación, se mantienen separados del texto cifrado.
- La galería y el OCR no equivalen todavía al baúl privado: este último sigue pendiente de implementación. Las copias de recuperación del editor están cifradas, pero aún no constituyen un espacio privado de imágenes separado.

## Compilación
Se utiliza JDK 17 y Gradle 8.13. El workflow de GitHub Actions ejecuta `assembleDebug` y `testDebugUnitTest`, y publica el APK de depuración como artefacto. Una compilación correcta no sustituye las pruebas funcionales en un dispositivo Android real.
