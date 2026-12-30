# Plan Hi-Fi de Music-lyrics

App gratuita, sin publicidad ni compras. Inspiración Poweramp + Material 3,
identidad propia; no se copia la interfaz ni el motor propietario de Poweramp.

## Estado auditado (2026-12-29, commit ca2afdb)

- Kotlin + Jetpack Compose Material 3, Media3/ExoPlayer con
  MediaSessionService (fondo + notificación), minSdk 29, solo arm64-v8a.
- Biblioteca MediaStore: canciones/carpetas/álbumes/artistas, buscador,
  carpetas elegibles/apartables persistentes.
- Letras LRCLIB sincronizadas sobre la portada, parser LRC, auto-scroll,
  toque en línea para saltar.
- AudioFx sobre android.media.audiofx: EQ gráfico por bandas del
  dispositivo, paramétrico traducido a esas bandas (no DSP propio),
  bass/virtualizer/preamp, presets.
- Fidelity: fuente/salida/resampling reales; lo que Android no expone se
  marca "No disponible". No se afirma hi-res con resampling.
- FFmpeg 9.1 LGPL (sin GPL/nonfree) descargado en Gradle, puente JNI que
  carga avcodec/avutil/swresample y lista decodificadores. Aún NO
  decodifica la reproducción. libavformat depende de libzmq ausente en el
  paquete LGPL actual.
- Preferencias SharedPreferences: tema, Material You, colores semilla,
  tipografía, botones, esquinas, portada, carpetas, EQ.

## Fases

1. **Rediseño visual (esta fase)**: Now Playing con fondo dinámico/AMOLED,
   portada con sombra y esquinas, controles circulares, badge de fidelidad
   real, biblioteca y mini-reproductor pulidos, animaciones. Sin tocar DSP
   ni decodificación.
2. **Personalización extrema (hecha, 2026-12-29)**: editor RGB/HEX con
   vista previa, fondos degradado/sólido/AMOLED/portada difuminada,
   transparencia de superficies, tamaño de controles, 3 diseños de
   reproductor, animaciones configurables, gestos (deslizar y doble
   toque), biblioteca lista/cuadrícula con tamaño de portada, perfiles
   JSON exportables/importables por portapapeles. Pendiente: fondo con
   imagen propia del usuario y exportar a archivo vía SAF.
3. **DSP propio en C++ (JNI) (hecha, 2026-12-29, falta prueba en
   teléfono)**: `dsp_engine.cpp` con cadena PCM float: preamp, EQ
   gráfico y paramétrico reales (biquads peaking RBJ), shelves
   graves/agudos, balance, stereo width mid/side, crossfeed,
   compresor suave, normalización RMS lenta, limitador anti-clipping
   con techo tanh. Integrado como AudioProcessor de Media3
   (`DspAudioProcessor`), interruptor "Motor DSP propio" en el
   ecualizador; apagado = bypass y vuelve audiofx, encendido apaga
   los efectos del sistema para no duplicar. Pendiente: FIR,
   perfiles por salida (fase 5) y verificar latencia/sonido en el
   Redmi antes de darlo por bueno.
4. **FFmpeg real (hecha en código, 2026-12-29, falta prueba en
   teléfono)**: variante LGPL recompilada sin libzmq (commit 45edb42 en
   ffmpeg-android-build; el release se sobrescribe al relanzar el
   workflow LGPL) para que libavformat cargue. La app decodifica con
   FFmpeg a WAV PCM16 en caché los formatos que Android no abre
   (.ape/.wv/.tta/.dsf/.dff/.shn/.tak/.mka) y ese WAV lo reproduce
   ExoPlayer, con el DSP propio incluido. No es un renderer en tiempo
   real: la primera vez tarda lo que tarde en decodificar el archivo.
   Ningún formato se da por compatible hasta probarlo en el Redmi.
5. **Perfiles por salida (hecha en código, 2026-12-29, falta prueba en
   teléfono)**: altavoz, cable, Bluetooth, DAC USB y genérica, cada una
   con su EQ gráfico/paramétrico, preamp, shelves, balance, ancho,
   crossfeed, compresor, limitador, normalización y DSP on/off.
   Detección de ruta con AudioManager/AudioDeviceCallback y cambio
   automático (desactivable); perfiles con nombre guardar/cargar/borrar
   y presets aplicables por perfil. La ruta es la probable según
   dispositivos conectados, no la que el mezclador eligió.
6. **Avanzadas + letras incrustadas (hecha en código, 2026-12-29,
   falta prueba en teléfono)**: letras incrustadas con parser propio
   (ID3 USLT/SYLT, Vorbis LYRICS/UNSYNCEDLYRICS en FLAC/OGG/Opus,
   ©lyr en MP4/M4A) con orden .lrc local > incrustadas > LRCLIB y
   fuente visible en la UI; gapless de ExoPlayer; fundido entre
   canciones configurable (baja/sube volumen con un solo reproductor,
   sin solape real de dos pistas); ReplayGain por canción/álbum desde
   etiquetas; sleep timer con fundido de apagado; fundido al
   reproducir/pausar; visualizador FFT (1024 puntos, 24 bandas) y VU
   con niveles reales del PCM; velocidad 0.5–2×; reanudación de cola
   y posición; ajuste de sincronía de letras ±5 s. Android Auto:
   MediaLibraryService con biblioteca navegable (raíz -> canciones)
   y descriptor automotive; falta probarlo en coche/Android Auto
   real. Límites: SYLT en frames MPEG no se sincroniza (solo ms),
   MP4 con moov al final en archivos >12 MB puede no leerse por
   Uri, ReplayGain positivo no pasa de volumen 1.0.

7. **Cierre de objetivos (hecha en código, 2026-12-29, falta prueba en
   teléfono)**: búsqueda manual de letras en LRCLIB (editar título/
   artista, elegir entre resultados, guardar como .lrc local que manda
   sobre incrustadas/LRCLIB, pegar letra propia, borrar la guardada);
   fondo del reproductor con imagen propia del usuario (selector del
   sistema, copia interna persistente); exportar/importar el perfil de
   personalización a archivo vía SAF, además del portapapeles.

## Mapeo: 8 objetivos del brief -> fases

1. Rediseño visual Poweramp/Material 3 -> Fase 1 (hecha).
2. Personalización extrema -> Fase 2 + Fase 7 (imagen propia y perfil
   a archivo SAF cierran los pendientes anotados).
3. Motor DSP propio C++/JNI -> Fase 3 (hecha; FIR no implementado,
   biquads IIR reales; paramétrico real, no simulado).
4. Motor de reproducción Media3 + DSP -> Fases 3/6 (AudioProcessor
   propio; no se sustituyó ExoPlayer).
5. FFmpeg real para formatos no compatibles -> Fase 4 (decodifica a
   WAV en caché; ningún formato se declara compatible sin prueba en
   el Redmi).
6. Perfiles de audio por salida -> Fase 5 (hecha).
7. Funciones avanzadas progresivas -> Fase 6 (gapless, fundido entre
   canciones sin solape real, ReplayGain, sleep timer, fade, FFT/VU,
   velocidad, reanudación, gestos, Android Auto sin probar en coche,
   controles Bluetooth vía MediaSession).
8. Conservar AutoLyrics/LRCLIB -> Fases 6/7 (incrustadas primero,
   LRCLIB de respaldo, búsqueda manual, guardar .lrc, ajuste de
   sincronía, auto-scroll, saltar a línea).

Pendientes honestos: crossfade con solape real de dos pistas, FIR,
prueba de Android Auto y de formatos FFmpeg en dispositivo, SYLT en
frames MPEG.

## Riesgos

- APIs ocultas de Android (códec Bluetooth) rompen compilación: usar
  reflexión o marcar no disponible.
- Salida bit-perfect no es posible en una app normal sin DAC USB/UAC o
  APIs del fabricante; no prometerla.
- Cada fase debe compilar en CI y probarse en el teléfono antes de la
  siguiente; compilado no es probado.
- Licencias: solo LGPL/permisivas; la variante FFmpeg full nonfree nunca
  entra en la app.

8. **Cierre (Fase 8, hecha en código, 2026-12-29, falta prueba en
   teléfono)**: crossfade con solape real de dos reproductores
   (curva coseno/seno de potencia constante, entrega al principal ya
   avanzada la siguiente; con aleatorio/repetir-una/formatos FFmpeg o
   en segundo plano cae al fundido de volumen de la Fase 6; durante
   el solape la siguiente entra sin DSP porque el motor nativo es
   único); filtro FIR paso bajo de fase lineal opcional en el DSP
   (63 coeficientes, ventana de Hamming, corte 8–20 kHz, apagado por
   defecto); versión 3.0 (versionCode 3) y README final con los 8
   objetivos y límites. Con esto los 8 objetivos quedan cubiertos en
   código; pendientes solo de prueba en dispositivo: Android Auto en
   coche, formatos FFmpeg, crossfade/FIR en el Redmi y SYLT en
   frames MPEG.
