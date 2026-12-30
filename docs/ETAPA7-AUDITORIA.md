# Etapa 7 (evolución 2) — Auditoría de regresiones, persistencia y rendimiento

Fecha: 2026-12-30. Alcance: auditoría estática del código actual + módulos
nuevos de Etapas 4–6 + `SectionProfiles.kt` (Etapa 7). **No se modificó
código existente ni se subió nada a GitHub.** Nada de esto está probado en
el Redmi Note 13: compilado ≠ probado, y esta auditoría tampoco sustituye
la prueba en el teléfono (checklist al final).

## Código revisado

- `etapa3/src/` (base vigente tras Etapas 1–3, commit `2678159`):
  `MainActivity.kt`, `PlayerScreen.kt`, `Data.kt`, `Customization.kt`,
  `LyricsStage2.kt`, `AudioProfiles.kt`, `PlaybackService.kt`,
  `AudioDiagnostics.kt`, `Fidelity.kt`, `EmbeddedTags.kt`, etc.
- `etapa456/work/Dsp.kt` y `etapa456/work/AudioFx.kt`: los vigentes de
  Etapa 1 (los de `etapa3/src/` son pre-Etapa 1; no auditar esos).
- `etapa456/PlayerDesigns.kt` (Etapa 4), `AdvancedEq.kt` (Etapa 5),
  `Visualizers.kt` (Etapa 6), `SectionProfiles.kt` (Etapa 7, nuevo).

Las rutas `archivo:línea` son relativas a `~/workspace/autolyrics-native/`.

## Versión: propuesta de bump

Verificado en disco:

- `repo/android/app/build.gradle.kts:28-29` y
  `android/app/build.gradle.kts:15-16`: `versionCode = 2`, `versionName = "2.0"`
  (copias locales viejas).
- `phase8/build.gradle.kts:31-32`: `versionCode = 3`, `versionName = "3.0"`
  (la de Fase 8, la vigente según lo entregado).

Propuesta para el lote Etapas 4+5+6+7: **`versionCode = 4`,
`versionName = "4.0"`** (salto mayor: diseños, presets avanzados,
visualizadores y perfiles por sección). Si el lote se parte en dos
entregas, `3.1`/`versionCode 4` para la primera y `4.0`/`versionCode 5`
para la segunda. No bajar nunca el `versionCode`: Android no instala
encima una versión con código menor sin desinstalar (y desinstalar borra
perfiles y ajustes).

---

## Hallazgos por severidad

### P1 — Puede causar cortes, jank o pérdida de ajustes

1. **Persistencia completa en cada tick de slider.**
   `etapa3/src/MainActivity.kt:268` (`updatePrefs`) guarda las ~107 claves
   de `Prefs` (`etapa3/src/Data.kt:602`, `PrefsStore.save`) en cada
   `onValueChange`: sliders de EQ/DSP (`PlayerScreen.kt:1367` `update`),
   personalización (`Customization.kt` `SliderRow`/`ColorRoleEditor`,
   que además aplica RGB en cada tick), letras
   (`LyricsStage2.kt:659-683`) y pellizco de letras, que guarda por
   evento de puntero (`LyricsStage2.kt:285`). `apply()` es asíncrono,
   pero el mapa completo se copia y serializa en el hilo principal en
   cada tick: es el sospechoso nº 1 de jank al arrastrar sliders con
   música sonando.
   *Arreglo:* estado local en el slider + guardar en
   `onValueChangeFinished` o con debounce de 150–300 ms; el audio sí
   puede aplicarse en vivo sin persistir cada paso.

2. **Triple persistencia al editar un preset avanzado.**
   `etapa456/AdvancedEq.kt` (editor con guardado automático): cada tick
   hace `presetStore.update` (lee y reescribe **toda** la lista JSON de
   presets, `AdvancedEq.kt:657-662`), `refresh()` (vuelve a leerla) y
   `apply` (que termina en `updatePrefs` + `AudioFx.apply`). Con muchos
   presets propios, el coste crece linealmente por tick.
   *Arreglo:* guardar al soltar el slider o debounce; no releer la lista
   tras guardar (ya se tiene el objeto guardado).

3. **FFT y captura de niveles siempre activos.**
   `etapa456/work/Dsp.kt:162` captura PCM para el visualizador en cada
   bloque aunque el visualizador esté apagado, la pantalla apagada o se
   esté en la biblioteca; el hilo lector (`Dsp.kt:292-307`) despierta
   cada 33 ms **para siempre** una vez creado, también en pausa.
   `AudioDiagnostics.onBlock` (`Dsp.kt:163`) también corre por bloque.
   Coste pequeño por bloque, pero es trabajo permanente en el hilo de
   audio + despertares constantes: batería y margen de cortes.
   *Arreglo:* capturar solo si `visualizerEnabled` y hay UI visible (o
   al menos si suena y el visualizador está encendido); aparcar el hilo
   lector cuando no llegan muestras (espera con condición, no `sleep`).

4. **Visualizador viejo a 20 fps sin parar.**
   `etapa3/src/PlayerScreen.kt:599-607`: bucle `while(true)` con
   `delay(50)` aunque esté en pausa; si los niveles están obsoletos
   asigna un `FloatArray(24)` nuevo cada 50 ms y recompone; crea un
   `Brush.verticalGradient` por barra y fotograma. El módulo nuevo
   (`Visualizers.kt:217-219`) ya lo hace bien (~30 fps, decae y se
   detiene en pausa). *Arreglo:* sustituir `VisualizerView` por
   `VisualizerGalleryView` al integrar Etapa 6 y borrar el viejo; no
   dejar los dos vivos.

5. **Perfiles por salida: detección por presencia, no por ruta.**
   `etapa3/src/AudioProfiles.kt:154` (`OutputDetector.current`) decide
   por dispositivos *conectados*: un Bluetooth emparejado/conectado
   aunque el audio salga por altavoz (o un USB conectado sin ser la
   ruta) puede cargar el perfil equivocado. Además hay **doble
   registro** del callback: `MainActivity.kt:265` y
   `PlaybackService.kt:149`, así que `syncProfile` corre dos veces por
   cambio de ruta (la segunda suele ser no-op, pero compiten por
   guardar/cargar). Y con `autoSwitch` apagado, `syncProfile` igual
   actualiza `activeOutput` (`AudioProfiles.kt:194`), con lo que al
   reactivarlo el «perfil saliente» que se guarda puede no ser el de la
   salida que realmente sonaba.
   *Arreglo:* un solo registro (en el servicio), idealmente consultar
   la ruta real (`AudioManager.getDevices` + dispositivo de salida de
   la pista / `AudioRouting`), y no tocar `activeOutput` si el cambio
   automático está apagado.

6. **`AudioProfile` no guarda FIR ni ReplayGain.**
   `etapa3/src/AudioProfiles.kt:27`: el perfil por salida no incluye
   `dspFirEnabled/dspFirCutoffKhz` ni `replayGainMode` (el preset
   avanzado de Etapa 5 sí). Al cambiar de salida, FIR/ReplayGain se
   quedan con el valor de la salida anterior: comportamiento sorpresa.
   *Arreglo:* añadir esos campos al JSON de `AudioProfile` (compatible:
   `optBoolean/optInt` con defaults).

7. **Crossfade con solape: el secundario suena «limpio».**
   `etapa3/src/MainActivity.kt:358-403`: el segundo reproductor no pasa
   por DSP/EQ/ReplayGain (documentado en el código, pero audible: la
   canción entrante cambia de timbre/volumen al entregar). Además:
   pausar o buscar durante el solape no cancela el crossfade (solo
   siguiente/anterior lo cancelan), y `crossfadeDoneFor` no se resetea
   al buscar hacia atrás ni al repetir la misma canción, así que el
   segundo pase ya no hace crossfade.
   *Arreglo:* cancelar en pausa/seek; resetear `crossfadeDoneFor` en
   seek y en transición por repetición; valorar aplicar al menos el
   volumen ReplayGain de la entrante al secundario.

8. **FFmpeg: solo la primera canción y fallo silencioso.**
   `etapa3/src/MainActivity.kt:619` (`playQueue`): si la canción
   inicial necesita FFmpeg se decodifica esa; el resto de la cola va
   con su URI original, así que un `.ape/.wv/...` posterior fallará al
   llegar. Si la decodificación falla, no pasa nada visible (sin
   mensaje). Taps rápidos en otra canción pueden dejar la decodificación
   anterior pisando la cola (sin cancelación). No hay `onPlayerError`
   en ningún listener (`MainActivity.kt:464`, `PlaybackService.kt:152`):
   una canción corrupta o no soportada se queda «sonando» en silencio.
   La reanudación de cola tampoco decodifica formatos exóticos.
   *Arreglo:* `onPlayerError` con mensaje y salto a la siguiente;
   decodificar bajo demanda al acercarse la pista exótica; cancelar la
   decodificación si cambia la selección.

### P2 — Botones/ajustes sin efecto o engañosos

9. **Controles que no hacen nada (verificado por búsqueda de usos):**
   - `bgLyricsStyle` (fondo de letras, `Customization.kt:263`): nadie
     lo lee; el fondo de letras está fijo por modo
     (`LyricsStage2.kt:342-356`).
   - `themeButton` («Botones», `Customization.kt:242`): sin uso.
   - `themeBar` («Barras», `Customization.kt:245`): solo lo usará el
     visualizador nuevo como color secundario; hoy sin efecto.
   - `seedIndex` («Color de la app», `PlayerScreen.kt:934`): el color
     semilla solo entra si `customColorEnabled`, y entonces manda
     `customColorArgb`, no la semilla (`MainActivity.kt:145,190-194`).
     Elegir Morado/Rosa/etc. no cambia nada.
   - `dynamicColor` (Material You, por defecto encendido): solo aplica
     con identidad Editorial (0) y sin tema propio
     (`MainActivity.kt:191`); con la identidad C por defecto el
     interruptor no hace nada visible.
   - Tema «Claro»/«Sistema» en claro con identidad Hi-Fi (1) o
     Glass/Neón (2): el esquema sigue siendo oscuro
     (`MainActivity.kt:147-175`); solo Editorial tiene variante clara.
   *Arreglo:* conectar o retirar cada control; como mínimo, que la UI
   no prometa lo que no hace.

10. **Virtualizer muerto con DSP propio; bass/loudness «suman» en silencio.**
    El slider «Espacial (virtualizer)» (`PlayerScreen.kt:1743`) no tiene
    efecto con el DSP encendido: `DspNative.apply`
    (`etapa456/work/Dsp.kt:60-98`) no usa `virtualizer`. En cambio
    `bassBoost` se suma al shelf de graves y `loudnessMb` al preamp sin
    que la UI lo diga: mover «Graves (bass boost)» y «Graves (shelf)»
    a la vez duplica el efecto.
    *Arreglo:* deshabilitar/explicar el virtualizer con DSP, o mapearlo
    a ancho/crossfeed; etiquetar bass/loudness como parte de la cadena
    DSP cuando esté activa.

11. **Chip de preset con EQ paramétrico no cambia el sonido (DSP).**
    `PlayerScreen.kt:1682-1700`: tocar un preset pone `eqBandsMb` y
    `eqPreset`, pero si `eqParametric` está activo el DSP sigue usando
    los puntos paramétricos: el chip se marca seleccionado y no suena
    distinto. *Arreglo:* al aplicar preset gráfico, salir del modo
    paramétrico (o regenerar los puntos desde las bandas, como hacen
    los presets de fábrica de Etapa 5).

12. **Letra borrada que reaparece.**
    `etapa3/src/Data.kt:267` (`deleteManualLyrics`) borra la copia en
    la app pero no el `.lrc` junto a la canción que
    `saveManualLyrics` (`Data.kt:258`) intentó escribir: al reabrir,
    `fetchLyrics` lo encuentra como «Archivo .lrc local» y la letra
    «borrada» vuelve. Además, escribir junto a la canción suele fallar
    con scoped storage y el fallo es silencioso.
    *Arreglo:* intentar borrar también el sidecar y avisar si no se pudo.

13. **Sleep timer: el chip se deselecciona solo.**
    `PlayerScreen.kt` (diálogo Avanzado): `selected = sleepRemainingMin == min`;
    al pasar un minuto ya no coincide con ningún chip y parece apagado
    aunque sigue contando.

14. **Modo de letra y preset pisan ajustes sin aviso ni deshacer.**
    `LyricsStage2.kt:85` (`withLyricsModePreset`) y su uso en
    `LyricsStage2.kt:643`: cambiar de modo sobrescribe tamaños, colores
    y alineación personalizados. Con perfiles por sección (Etapa 7) ya
    hay red de seguridad si el usuario guardó antes, pero la UI no lo
    sugiere. *Arreglo:* avisar «aplica el estilo base del modo» (ya lo
    dice el texto) y/o guardar automáticamente el estilo anterior.

### P2 — Rendimiento de UI y biblioteca

15. **Ordenación y agrupación en composición, duplicadas.**
    `MainActivity.kt:828-840`: la lista se ordena en cada recomposición
    (con `lowercase()` por canción) y el mismo bloque se repite dentro
    del `onClick`. Los `groupBy` de carpetas/álbumes/artistas también
    corren en composición. Con biblioteca grande y cada tecla de
    búsqueda, se nota. *Arreglo:* `remember(filtered, prefs.librarySort)`
    y reutilizar la lista ordenada en el click.

16. **Portadas sin caché.**
    `MainActivity.kt:918-922` (`Artwork`): cada aparición carga la
    miniatura por IO (256 px para todo: lista, mini-player, portada
    grande y fondo difuminado, que carga la misma canción otra vez).
    Al hacer scroll, las filas que reentran recargan. Sin caché en
    memoria hay parpadeo y trabajo repetido; 256 px en portada grande
    puede verse suave en pantalla grande.
    *Arreglo:* caché LruCache por `song.id + tamaño`, tamaño según uso.

17. **Badge de fidelidad se recalcula con cualquier cambio de prefs.**
    `PlayerScreen.kt:323`: `LaunchedEffect(song.id, prefs)` — mover
    cualquier slider (incluso de tema) relanza `probeFidelity` por IO.
    *Arreglo:* depender solo de `song.id` y de los campos de audio que
    afectan al veredicto.

18. **Polling de posición siempre activo.**
    `MainActivity.kt:489-536`: cada 250 ms se lee posición/duración y
    cada ~5 s se guarda la reanudación, también en pausa y en la
    biblioteca. Es barato pero permanente; el guardado de reanudación
    en pausa escribe SharedPreferences sin necesidad.
    *Arreglo:* pausar el bucle si no suena y no hay UI de reproductor;
    guardar reanudación solo si cambió la posición/cola.

19. **Letras: scroll que pelea y blur por línea.**
    `LyricsStage2.kt:543`: cada cambio de línea hace
    `animateScrollToItem`, también si el usuario está leyendo más
    arriba (le roba el scroll). En modo 6 sin marcas por palabra, el
    aviso inicial (`LyricsStage2.kt:564`) desplaza los índices y el
    auto-scroll queda una línea corrido. Las líneas lejanas llevan
    `Modifier.blur(1.dp)` (`LyricsStage2.kt:590`), caro en GPU en
    listas. `indexOfLast` (`LyricsStage2.kt:501`) recorre todas las
    líneas cada 250 ms (barato salvo letras enormes; búsqueda binaria
    lo deja en nada).
    *Arreglo:* no auto-scroll si el usuario tocó la lista hace poco;
    corregir el offset del aviso; blur solo si el rendimiento lo permite.

20. **Sin caché de letras.**
    `Data.kt:277` (`fetchLyrics`): cada vez que se abre el reproductor
    con una canción se repite el proceso completo (archivo, etiquetas,
    red a LRCLIB con timeouts de 10 s). Sin red, la espera se repite en
    cada visita. *Arreglo:* caché en disco por `song.id` del resultado
    de LRCLIB (y del «no encontrado» con caducidad).

21. **Android Auto / biblioteca del servicio sin caché.**
    `PlaybackService.kt:67,84`: `onGetChildren` (por página) y
    `onAddMediaItems` ejecutan `loadSongs` completo (consulta
    MediaStore entera) en cada llamada. En coche puede tardar; además
    la raíz solo expone canciones (sin álbumes/artistas) y
    `onPlaybackResumption` no está implementado.
    *Arreglo:* cachear la lista con invalidación simple; probar en
    Android Auto real antes de darlo por bueno (sigue sin probarse).

22. **Galerías nuevas no perezosas (consciente, pero coste inicial).**
    `PlayerDesigns.kt:1253`: los 11 diseños se componen de golpe
    (decisión documentada para no anidar lazy dentro de scroll), y cada
    miniatura recalcula su spec si cambia **cualquier** pref
    (`PlayerDesigns.kt:1094`, `remember(design, prefs)`). Igual con la
    lista de presets avanzados (sin límite, no perezosa). Al abrir
    Personalización/EQ puede haber un tirón.
    *Arreglo:* `remember` por los campos que usa la spec; si el tirón
    se nota en el Redmi, paginar o diferir la galería tras un botón.

### P3 — Persistencia y compatibilidad

23. **`PrefsStore.load` no recorta varios campos** (`Data.kt:488`):
    `seedIndex`, bandas EQ, rangos DSP, `surfaceAlpha`,
    `lyricsFontScale`, formas, etc. se leen tal cual. Hoy solo la propia
    app escribe ahí, pero un perfil importado o un downgrade puede
    dejar valores fuera de rango que la UI no espera. Los perfiles por
    sección nuevos sí recortan al aplicar.
24. **Perfil JSON global incompleto** (`Data.kt:755,800`): no incluye
    audio, carpetas ni rutas; importar `backgroundStyle = 4` sin
    `customBackgroundPath` deja fondo «imagen propia» sin imagen. No
    valida `app`/`version`. Los perfiles por sección (Etapa 7) cubren
    audio/gestos/biblioteca; conviene que la UI distinga ambos respaldos
    para no confundir al usuario.
25. **Rutas frágiles**: `customBackgroundPath` e `importedFontPath`
    apuntan a archivos internos; si se borran datos o se importa el
    perfil en otro teléfono, quedan referencias rotas (la app lo tolera:
    fondo/fuente por defecto, pero el ajuste parece «no aplicar»).
26. **Presets avanzados: seleccionado por nombre.**
    `AdvancedEq.kt` marca seleccionado si `currentPrefs.eqPreset == preset.name`:
    un preset propio con el mismo nombre que uno de fábrica (el almacén
    lo evita al crear, pero no si se renombra a mano vía importación
    futura) o renombrar el preset activo rompe la marca. Menor.
27. **Aplicar preset de fábrica enciende el DSP** (salvo Flat, que apaga
    EQ+DSP) y pisa `replayGainMode`: está documentado en el módulo,
    pero en la UI debe quedar claro para que no parezca que «el preset
    cambió otros ajustes».

### Integración Etapas 4–7: riesgos de regresión al conectar

- **Los módulos 4–6 aún no están conectados**: `PlayerScreen` sigue con
  `playerLayout` (3 diseños viejos), `VisualizerView` viejo y chips de
  presets viejos. Si se sube el lote sin la integración, el usuario no
  verá nada nuevo; si se integra a medias, pueden coexistir dos
  sistemas (p. ej. `playerLayout` y el futuro `playerDesignId`, o dos
  visualizadores). Decidir una sola fuente de verdad por cosa y migrar:
  p. ej. `playerLayout` 0/1/2 → diseño por defecto/minimalista/centrado
  la primera vez.
- **`playerDesignId` y `visualizer*` no existen aún en `Prefs`** ni en
  `PrefsStore` ni en el perfil JSON global: hasta que se añadan, la
  elección de diseño/estilo no persiste entre reinicios. Los perfiles
  por sección ya los guardan en `_extras` (ver `SectionProfiles.kt`),
  pero aplicarlos requiere el callback `onApplyExtras` conectado.
- **`eqPreset` es un nombre compartido** entre presets viejos, presets
  avanzados y perfil de audio por sección: aplicar uno puede marcar
  como seleccionado otro con el mismo nombre.
- **Doble `AudioFx.apply`**: el gestor de perfiles por sección lo llama
  al aplicar Audio (para que suene aunque el padre solo guarde) y el
  diálogo EQ también en su `update`. Es inocuo (libera/recrea efectos
  del sistema si toca), pero si se nota un microcorte al aplicar,
  desactivar `applyAudioFx` en el gestor y dejar solo el del padre.
- **Accesibilidad/táctil**: el botón play es un `Box` con `clickable`
  sin rol semántico (`PlayerScreen.kt`, controles); la fila de chips
  EQ/Fidelidad/Avanzado/Letras no hace scroll y con fuente grande o
  pantalla pequeña puede desbordar. Revisar con tamaño de fuente del
  sistema al máximo.

## Límites honestos (lo que no se puede afirmar sin el teléfono)

- Cero cortes: el diagnóstico cuenta bloques que superan su presupuesto
  (`AudioDiagnostics.kt:38-58`), pero el underrun real de AudioTrack no
  es accesible desde la app. «Cortes probables = 0» es buena señal, no
  garantía; manda el oído en sesión larga.
- Onda y osciloscopio del visualizador nuevo se derivan de las bandas
  FFT reales (no hay PCM temporal expuesto): documentado en
  `Visualizers.kt`; no venderlos como forma de onda real.
- Android Auto sigue sin probarse en coche; la biblioteca es la
  plantilla estándar de Media3.
- FFmpeg: formatos exóticos sin probar en el Redmi; hasta probarlos no
  son «compatibles», solo «se intentan».
- Esta auditoría es estática: no detecta fugas de memoria, ANR ni
  comportamiento MIUI (batería en segundo plano) sin ejecutar la app.

## Optimizaciones propuestas (orden sugerido, sin implementar aquí)

1. Debounce de persistencia en sliders (hallazgo 1 y 2): mayor impacto
   en jank/cortes percibidos.
2. Apagar captura/FFT y visualizador viejo cuando no se ven (3 y 4).
3. Caché de portadas y de letras LRCLIB (16 y 20).
4. `remember` en ordenación/agrupación de biblioteca y en specs de la
   galería de diseños (15 y 22).
5. Polling de posición solo cuando suena o se ve el reproductor (18).
6. Un solo registro de cambio de salida + campos FIR/ReplayGain en el
   perfil por salida (5 y 6).

---

## Checklist de prueba en el Redmi Note 13

Preparación:

- [ ] Instalar encima de la versión actual (sin desinstalar) y confirmar
      que ajustes, carpetas apartadas y perfiles siguen ahí.
- [ ] Guardar un respaldo completo por secciones antes de tocar nada
      (Perfiles por sección → Exportar todo) y copiarlo fuera del teléfono.
- [ ] Abrir Diagnóstico de audio, reiniciar contadores y anotar el
      punto de partida (bloques, máx. por bloque, cortes probables).

Cero cortes con todos los efectos (la prueba clave):

- [ ] DSP propio ON + EQ paramétrico con ganancias altas + preamp
      positivo + shelf graves/agudos + balance + ancho 150 % +
      crossfeed 50 % + compresor 50 % + normalización + limitador +
      FIR 16 kHz, todo a la vez.
- [ ] Visualizador en Partículas y luego en Espectro FFT, letras en
      Modo 1 abiertas, crossfade 6 s y ReplayGain por canción.
- [ ] Escuchar 15–30 min seguidos incluyendo cambios de canción por
      crossfade, saltos manuales, seek adelante/atrás y mover sliders
      del EQ mientras suena.
- [ ] Pasa si: ningún corte/microcorte audible y «cortes probables» del
      diagnóstico sigue en 0 (o no sube). Anotar el reporte copiado.
- [ ] Repetir 5 min con efectos del sistema (DSP OFF, EQ + bass boost +
      virtualizer + loudness) y comparar.

Bluetooth:

- [ ] Conectar audífonos Bluetooth sonando por altavoz: ¿cambia al
      perfil Bluetooth solo? ¿corte al cambiar?
- [ ] Desconectar a mitad de canción: ¿pausa o sigue por altavoz?
      ¿vuelve el perfil de altavoz?
- [ ] Controles del audífono (play/pausa/siguiente) y notificación.
- [ ] Reconectar tras 5 min y tras reiniciar la app.
- [ ] Si hay DAC USB/cable: mismo ciclo y perfil propio.

Pantalla apagada y segundo plano:

- [ ] 30 min con pantalla apagada: sin cortes, la cola avanza, el
      crossfade sigue funcionando.
- [ ] Notificación: play/pausa/siguiente desde ahí con pantalla bloqueada.
- [ ] MIUI: si corta al rato, revisar batería de la app (sin
      restricciones) y anotar si era eso.
- [ ] Matar la app desde recientes sonando y sin sonar; reabrir:
      reanudación de cola/posición correcta.

Sesión larga:

- [ ] 2 h de reproducción (cola larga o repetir todo): sin cortes,
      sin calentamiento raro, batería razonable, la app no se cierra sola.
- [ ] Al final, copiar el reporte de diagnóstico y compararlo con el inicial.

Letras Modo 1 (inmersivo):

- [ ] Canción con letra sincronizada: línea actual grande a la
      izquierda, siguientes atenuadas, avance suave sin saltos.
- [ ] Offset ±: ajustar con Aa y comprobar que se guarda por canción
      (salir y volver a la canción).
- [ ] Pellizco para tamaño, deslizar para cambiar de canción, doble
      toque pausa, toque muestra/oculta controles y auto-ocultado a los
      ~3,5 s.
- [ ] Tocar una línea salta a ese punto.
- [ ] Canción sin letra, con letra plana y (si hay) con marcas por
      palabra en modo 6: mensajes honestos, sin fingir sincronía.
- [ ] Buscar letra manualmente, guardar, borrar y comprobar que no
      reaparece (hallazgo 12).

Diseños del reproductor (Etapa 4, tras integrarlos):

- [ ] Recorrer los 11 diseños: portada, controles, progreso, letras y
      fondo cambian de composición, no solo de color.
- [ ] El elegido persiste al cerrar y reabrir la app.
- [ ] Con letras abiertas y con visualizador apagado en cada diseño
      (Minimalista/Clásico/Cinematográfico sin visualizador).
- [ ] Tamaño de fuente del sistema grande: nada desborda ni se corta.

Presets de EQ (Etapa 5):

- [ ] Aplicar cada preset de fábrica (incluido Flat: apaga EQ/DSP) y
      escuchar el cambio; ojo a saturación en Bass/Hip-Hop/Reggaeton.
- [ ] Guardar ajuste actual como preset, duplicar uno de fábrica,
      editar la copia (bandas y DSP) escuchando en vivo, renombrar,
      eliminar; todo persiste tras reiniciar la app.
- [ ] Crear muchos presets (20+) y abrir el diálogo: sin tirón grave.
- [ ] Preset paramétrico guardado y reaplicado: la curva suena igual.

Visualizadores (Etapa 6):

- [ ] Los 9 estilos con música real: se mueven con la música, no solos.
- [ ] Pausa: decaen a cero y se quedan quietos; silencio entre
      canciones: sin movimiento inventado.
- [ ] Sensibilidad/barras/tamaño/transparencia/intensidad/caída/
      suavizado (cuando estén en ajustes) responden y persisten.
- [ ] Con DSP apagado y con efectos del sistema: ¿sigue habiendo datos?
      (la captura es del PCM de salida; anotar si se queda plano).

Perfiles por sección (Etapa 7):

- [ ] Guardar un perfil de Tema y otro de Audio con ajustes distintos;
      cambiar ajustes y aplicar cada uno: solo cambia su sección.
- [ ] Duplicar, renombrar, actualizar con el ajuste actual y eliminar.
- [ ] Exportar sección y respaldo completo (copiar y archivo), importar
      en modo Añadir y Sustituir; los perfiles importados se aplican bien.
- [ ] Restaurar defaults de una sección (p. ej. Letras) sin tocar las
      demás; en Biblioteca, confirmar que limpia carpetas apartadas.
- [ ] Aplicar un perfil de Audio sonando: el cambio se escucha al momento.

Biblioteca y resto:

- [ ] Carpetas: apartar/elegir, reiniciar app, la lista respeta la elección.
- [ ] Búsqueda, orden por artista/álbum/duración, vista cuadrícula con
      2/3/4 columnas, pestañas ocultas.
- [ ] Un formato exótico (si hay archivo .ape/.wv/etc.): suena o avisa;
      siguiente canción exótica en la cola también.
- [ ] Android Auto si hay coche disponible: biblioteca, reproducir,
      controles. Si no, dejarlo como no probado.

Criterio de cierre de la etapa: cero cortes en la prueba de todos los
efectos + Bluetooth y pantalla apagada sin sorpresas + diseños, presets,
visualizadores y perfiles por sección persistiendo tras reinicio. Lo que
falle se anota con el reporte de diagnóstico copiado y la hora aproximada.
