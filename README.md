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

## FFmpeg LGPL integrado

La app incluye FFmpeg n9.1 en su variante **LGPL distribuible**
(libavcodec, libavutil y libswresample, arm64-v8a), compilada en
`Avielolv/ffmpeg-android-build` (release `ffmpeg-lgpl-n9.1-arm64-v8a`,
sin x264/x265/fdk-aac ni componentes GPL/nonfree). Gradle descarga ese
paquete al compilar (tarea `fetchFfmpeg`); las `.so` no viven en el repo.
En Personalización → "Motor FFmpeg y licencias" se ven la versión cargada
y los decodificadores de audio disponibles, con el aviso de licencia.

Hoy FFmpeg verifica carga y capacidades; la reproducción sigue con
ExoPlayer y la mejora de audio en vivo con los efectos nativos de Android.
El siguiente paso para decodificar con FFmpeg es conectar el renderer de
Media3 (`media3-ffmpeg-decoder`) o transcodificación offline, lo que
además requiere un `libavformat` sin la dependencia de `libzmq.so` que
trae el paquete actual.

**Licencia**: FFmpeg está bajo LGPLv3 o posterior en esta compilación.
Fuente: https://github.com/FFmpeg/FFmpeg (tag n9.1); scripts:
https://github.com/Avielolv/ffmpeg-android-build. La compilación full
nonfree de ese proyecto es para uso personal y no se distribuye en la APK.

## Compilar

El workflow `.github/workflows/android-apk.yml` compila el APK debug en cada
push que toque `android/**` y lo sube como artefacto. Localmente:

```bash
cd android
./gradlew assembleDebug
```
