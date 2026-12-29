# AutoLyrics (Android nativo)

Reproductor de música **100% nativo para Android** en Kotlin con Jetpack Compose
y Material 3 (Material You). Sin web ni Capacitor: el proyecto es solo la APK.

## Funcionalidades

- **Biblioteca local**: permiso de audio (`READ_MEDIA_AUDIO`) y escaneo con
  MediaStore del almacenamiento interno. Pestañas Canciones / Carpetas /
  Álbumes / Artistas, buscador y portadas.
- **Carpetas a tu elección**: en Personalización → "Carpetas de música" puedes
  apartar carpetas concretas o activar "Solo carpetas elegidas" para usar
  únicamente las marcadas. La selección se guarda y las listas la respetan.
- **Reproductor**: play/pausa, siguiente/anterior, seek, aleatorio, repetir,
  cola, mini-reproductor y reproducción en segundo plano con notificación
  (Media3/ExoPlayer + MediaSessionService).
- **Letras LRCLIB**: búsqueda automática en `lrclib.net` (`.lrc` local junto a
  la canción si existe). Botón "Ver letras" en la pantalla de reproducción:
  las letras ocupan el lugar de la portada, con línea actual resaltada,
  auto-scroll y toque en una línea para saltar a ese punto.
- **Mejoras de audio estilo Poweramp**: ecualizador multibanda con presets
  (Rock, Pop, Jazz, Clásica, Graves, Voces, Electrónica, Acústico), bass
  boost, virtualizer/espacial y preamp (loudness), usando los efectos del
  sistema Android (`android.media.audiofx`) sobre la sesión de ExoPlayer.
- **Personalización Material You**: tema sistema/claro/oscuro, color dinámico
  del fondo de pantalla o colores semilla, tamaño de letra de las letras,
  portada redonda y nombres cortos de carpeta.

## Sobre FFmpeg

La mejora de audio en tiempo real se hace con los efectos nativos de Android,
no con FFmpeg: un binario suelto de FFmpeg no puede procesar la salida en
vivo de ExoPlayer, y la compilación full nonfree del proyecto
`ffmpeg-android-build` es para uso personal, no redistribuible dentro de la
APK. FFmpeg quedaría para tareas offline (análisis/normalización de archivos),
que no forman parte de esta versión.

## Compilar

El workflow `.github/workflows/android-apk.yml` compila el APK debug en cada
push que toque `android/**` y lo sube como artefacto. Localmente:

```bash
cd android
./gradlew assembleDebug
```
