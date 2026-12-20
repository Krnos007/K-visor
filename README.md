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
- Navegación por gestos y OCR contextual con ML Kit.
- Índice local cifrado de texto OCR para búsquedas posteriores.
- Álbumes por carpeta, favoritos persistentes y selección múltiple para compartir.
- Colecciones inteligentes para capturas, imágenes de cámara, duplicadas exactas y fotos similares.
- Análisis local bajo demanda: SHA-256 para duplicados exactos y huella perceptual para similitud visual; muestra progreso y permite cancelar.
- Cronología por año, mes y día con recuentos de cámara, capturas, favoritos, duplicadas, similares y otras imágenes.
- Tablero visual personal de dos columnas, estilo Pinterest, con imágenes guardadas manualmente.

## Próximas etapas
- Validar cronología y tablero con compilación y pruebas en dispositivos Android.
- Completar acciones seguras de papelera y gestión de archivos.
- Añadir detalles/EXIF y opciones de ordenación.
- Desarrollar editor de imágenes y sustitución visual de texto.
- Implementar el baúl privado cifrado local y probar su recuperación.
- Modularizar la interfaz y ampliar pruebas instrumentadas.

## Privacidad y precisión
- La clasificación de capturas/cámara se basa en nombres y rutas disponibles en MediaStore; puede haber falsos positivos o elementos sin clasificar.
- Las fotos similares son candidatas visuales, no duplicados confirmados. El análisis no elimina ni altera archivos.
- El índice OCR cifra el texto reconocido localmente; algunos metadatos de consulta, como URI y fecha de modificación, se mantienen separados del texto cifrado.
- La galería y el OCR no equivalen todavía al baúl privado: este último sigue pendiente de implementación.

## Compilación
Se utiliza JDK 17 y Gradle 8.13. El workflow de GitHub Actions ejecuta `assembleDebug` y `testDebugUnitTest`, y publica el APK de depuración como artefacto. Una compilación correcta no sustituye las pruebas funcionales en un dispositivo Android real.
