# Music-lyrics (Android nativo) — v3.0

Reproductor de música Hi-Fi **100% nativo para Android** en Kotlin con
Jetpack Compose y Material 3 (Material You), Media3/ExoPlayer y motor
DSP propio en C++/JNI. **Completamente gratuito**: sin suscripciones,
publicidad, compras internas ni bloqueos premium. Sin web ni Capacitor:
el proyecto es solo la APK (arm64-v8a, API 29+).

## Los 8 objetivos del brief y su estado

1. **Rediseño visual** inspirado en Poweramp + Material 3: Now Playing
   con fondo dinámico/AMOLED, portada con sombra y animación, controles
   circulares, badge de fidelidad real, biblioteca pulida.
2. **Personalización extrema**: editor de color RGB/HEX, fondos
   (degradado/sólido/AMOLED/portada difuminada/imagen propia),
   transparencia, tamaño de controles, 3 diseños, animaciones, gestos,
   biblioteca lista/cuadrícula y perfiles JSON exportables a archivo
   (SAF) o portapapeles. Todo persistente.
3. **Motor DSP propio en C++**: EQ gráfico y paramétrico reales
   (biquads RBJ, no simulados), shelves graves/agudos, preamp con
   headroom automático anti-saturación, balance, ancho estéreo,
   crossfeed, compresor, normalización conservadora, limitador
   transparente y **filtro FIR de fase lineal opcional** (63
   coeficientes, corte 8–20 kHz).
4. **Reproducción Media3 + DSP**: ExoPlayer con AudioProcessor propio,
   MediaLibraryService (notificación, Bluetooth, Android Auto con
   biblioteca navegable; sin probar aún en coche real).
5. **FFmpeg real (LGPL)**: decodifica a WAV en caché los formatos que
   Android no abre (.ape/.wv/.tta/.dsf/.dff/.shn/.tak/.mka). Ningún
   formato se declara compatible hasta probarlo en el teléfono.
6. **Perfiles por salida**: altavoz, cable, Bluetooth, DAC USB y
   genérica, con cambio automático al conectar/desconectar y perfiles
   con nombre.
7. **Funciones avanzadas**: gapless, **crossfade con solape real de
   dos reproductores** (curva de potencia constante; con aleatorio,
   repetir-una o formatos FFmpeg cae a fundido de volumen), ReplayGain
   desde etiquetas, sleep timer con fundido, fade play/pausa,
   visualizador FFT y VU reales, velocidad 0.5–2×, reanudación.
8. **Letras**: .lrc local > **incrustadas** (ID3 USLT/SYLT, Vorbis
   LYRICS en FLAC/OGG/Opus, ©lyr en M4A) > LRCLIB, con fuente visible,
   búsqueda manual en LRCLIB, guardar .lrc propio, ajuste de
   sincronía, auto-scroll y toque en línea para saltar.

Además: biblioteca MediaStore (canciones/carpetas/álbumes/artistas,
buscador), carpetas elegibles/apartables, panel de fidelidad honesto
(fuente/salida/resampling reales; lo que Android no expone se marca
"No disponible"; no se promete bit-perfect) y ecualizador del sistema
como alternativa cuando el DSP propio está apagado.

## Límites honestos

- Durante el solape del crossfade la siguiente canción entra sin el
  DSP propio (el motor nativo es único); al entregar, el reproductor
  principal ya suena con DSP. El crossfade real actúa con la app en
  primer plano; en segundo plano queda el fundido de volumen.
- SYLT con marcas en frames MPEG no se sincroniza (solo ms).
- ReplayGain positivo no pasa de volumen 1.0 (solo atenúa).
- Android Auto y los formatos FFmpeg faltan probarse en dispositivo.

## FFmpeg LGPL integrado

FFmpeg n9.1 **LGPL distribuible** (sin x264/x265/fdk-aac ni GPL/nonfree,
sin libzmq), compilado en `Avielolv/ffmpeg-android-build` (release
`ffmpeg-lgpl-n9.1-arm64-v8a`). Gradle lo descarga al compilar (tarea
`fetchFfmpeg`); las `.so` no viven en el repo. En Personalización →
"Motor FFmpeg y licencias" se ven versión, decodificadores y aviso.

**Licencia**: LGPLv3 o posterior en esta compilación. Fuente:
https://github.com/FFmpeg/FFmpeg (tag n9.1); scripts:
https://github.com/Avielolv/ffmpeg-android-build. La compilación full
nonfree de ese proyecto es para uso personal y no se distribuye.

## Compilar

El workflow `.github/workflows/android-apk.yml` compila el APK debug en
cada push que toque `android/**` y lo sube como artefacto. Localmente:

```bash
cd android
./gradlew assembleDebug
```
