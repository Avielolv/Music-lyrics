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
6. **Avanzadas**: gapless, crossfade, ReplayGain, sleep timer, fades,
   visualizador FFT/VU con datos reales, velocidad, Android Auto.

## Riesgos

- APIs ocultas de Android (códec Bluetooth) rompen compilación: usar
  reflexión o marcar no disponible.
- Salida bit-perfect no es posible en una app normal sin DAC USB/UAC o
  APIs del fabricante; no prometerla.
- Cada fase debe compilar en CI y probarse en el teléfono antes de la
  siguiente; compilado no es probado.
- Licencias: solo LGPL/permisivas; la variante FFmpeg full nonfree nunca
  entra en la app.
