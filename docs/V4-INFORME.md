# Music-lyrics V4 — Informe de implementación (desde HEAD 9ab5358)

Fecha: 2027-01-01. Autorización de Abiel: editar, compilar y probar con
el workflow, empezando desde donde se considerara pertinente. Base:
HEAD `9ab5358` (los cambios V3.1 sin commitear no están en esta máquina;
el anexo se usó como especificación). Sin commits, sin push, sin tocar
workflows/CI. Compilar no es verificar: nada se marca verificado sin
prueba ejecutada.

## Bloqueo de compilación (punto exacto)

Esta máquina no tiene Java ni Android SDK (`java: command not found`),
así que Gradle local no puede correr. El workflow existente
`.github/workflows/android-apk.yml` solo se dispara con `push` a
main/master (paths `android/**`) o `workflow_dispatch` sobre una rama
ya subida. Compilar con el workflow exige, inevitablemente, commit +
push de estos cambios. Por la regla de no empujar sin reportar antes,
la compilación y las pruebas quedan pendientes de esa autorización
concreta. No se generó APK en esta corrida (ni debug ni release);
tamaño/rutas: no disponibles hasta compilar.

## Implementado en esta corrida

### P0
1. **Perfiles por sección — ruta única** (`SectionProfiles.kt`,
   `Customization.kt`): se eliminó la doble aplicación
   `onApply(result.prefs)` + `onApplyExtras` copiando sobre el `prefs`
   capturado/viejo que sobrescribía la sección. Ahora los extras se
   fusionan sobre `result.prefs` y se entrega un solo `Prefs`;
   `currentExtras` incluye todos los campos visualizer/design.
2. **FFmpeg y cola** (`MainActivity.kt`, `FfmpegFallback.kt`):
   `playQueue` decodifica TODAS las pistas exóticas de la cola en orden
   desde la inicial (antes solo la inicial), arranca en cuanto la
   inicial está lista, es cancelable al cambiar la selección
   (`ffmpegJob`), error visible por pista con Toast, limpieza de
   temporales en error/cancelación y poda de caché WAV (máx. ~20).
   `onPlayerError` en UI y en servicio: aviso + salto a la siguiente.
3. **Crossfade velocidad real** (`MainActivity.kt`): ventana y duración
   escaladas por `playbackSpeed` (0.5x–2.0x); cancelar en pausa y seek;
   reset de `crossfadeDoneFor` en seek/repetición; seek/next/prev
   cancelan el solape.
4. **Independencia del servicio** (`PlaybackService.kt`):
   `onPlayerError` con salto también sin Activity
   (notificación/Bluetooth/Auto), velocidad persistida aplicada en el
   servicio, `onPlaybackResumption` desde la cola guardada, caché de
   biblioteca Android Auto (60 s; antes `loadSongs` completo por
   llamada).

### P1
5. **Design Tokens reales** (`DesignTokens.kt` nuevo): primitivos,
   semánticos y de componentes derivados de `Prefs`, provistos con
   `CompositionLocalProvider` en `AutoLyricsTheme` y consumidos en la
   galería Studio. No se eliminaron hardcodeados de todas las pantallas
   (parcial).
6. **Persistencia** (`Data.kt`): perfil global v4 con `schema`,
   validación de app/esquema (perfiles v≤3 siguen entrando),
   `customColorArgb` completo con alfa en export/import (antes se
   perdía vía hex de 6 dígitos), fondo imagen-propia sin imagen cae a
   degradado al importar.
7. **Studio de Diseño** (`DesignTokens.kt`, `Customization.kt`):
   categoría «Studio» con los 10 temas (Midnight Hi-Fi, Aurora Neon,
   Minimal Studio, Glass Premium, Cyberwave, AMOLED Pure Black, Retro
   Synthwave, Cinematic Music, Ocean Deep, Custom Studio), cada uno
   aplica roles semánticos reales a `Prefs` con preview de paleta.
   Editor RGB/HEX/transparencia, tipografía, fondos y karaoke ya
   existían en HEAD (Customization/LyricsStage2); herencia
   Global→Pantalla→Componente queda vía tokens + perfiles por sección,
   sin editor por componente nuevo (parcial).

### P2
8. **Rendimiento**: persistencia de `Prefs` con debounce 250 ms +
   guardado al salir (antes serializaba ~120 claves por tick de
   slider); polling de posición 1 s en pausa/sin reproductor y
   reanudación solo sonando.
9. **DSP/audio**: virtualizer heredado mapea a ancho estéreo en DSP
   (antes muerto con DSP) y la UI lo etiqueta; preset gráfico sale del
   modo paramétrico (antes el chip no cambiaba el sonido).
10. **Letras**: caché LRCLIB en disco 30 días incluido no-encontrado;
    borrar letra manual también borra el `.lrc` junto a la canción y
    la caché (antes reaparecía).
11. **Biblioteca/reproductor**: caché de biblioteca del servicio y
    reanudación (arriba). Sin cambios de escaneo/favoritos/playlists.
12. **APK**: release con minify + shrinkResources +
    `proguard-rules.pro` (keep JNI/Media3); debug sin minificar.
    Sin compilar, tamaño desconocido.

### Pruebas
- Añadidas unitarias `V4CoreTest` (10 temas aplican, tokens desde
  Prefs, ventana crossfade por velocidad) + dependencia JUnit.
- **No ejecutadas**: sin Java/SDK local y sin push al workflow.
  Sintaxis revisada solo por balance de llaves/paréntesis y lectura.

## Clasificación por etapa

| Etapa | Estado |
|---|---|
| 1 P0 perfiles sección | IMPLEMENTADO, PENDIENTE DE PRUEBA |
| 2 P0 FFmpeg/cola | IMPLEMENTADO, PENDIENTE DE PRUEBA |
| 3 P0 crossfade | PARCIAL (velocidad/pausa/seek sí; solape sigue sin DSP en secundario, sleep/ReplayGain siguen en Activity) |
| 4 P0 servicio | PARCIAL (error/resumption/caché sí; crossfade y sleep timer no migrados al servicio) |
| 5 P1 tokens | PARCIAL (arquitectura + proveedor + consumo inicial; hardcodeados no eliminados en todas las pantallas) |
| 6 P1 persistencia | PARCIAL (esquema/alfa/validación; no se auditaron los 120 campos uno a uno en esta corrida) |
| 7 P1 Studio | PARCIAL (10 temas reales; sin editor por componente ni administración de temas nueva; 11 diseños ya existían en HEAD) |
| 8 P2 rendimiento | PARCIAL (debounce/polling/cachés; FFT siempre activo y portadas sin caché siguen) |
| 9 P2 DSP | PARCIAL (virtualizer/preset; resto ya existía) |
| 10 P2 letras | PARCIAL (caché/borrado; scroll manual y offset sin tocar) |
| 11 P2 biblioteca | PARCIAL |
| 12 APK/pruebas | NO IMPLEMENTADO (bloqueo de compilación arriba) |

V4 **no** se marca terminada: faltan compilación, pruebas y validación
física.

## Archivos
- Nuevos: `DesignTokens.kt`, `android/app/proguard-rules.pro`,
  `android/app/src/test/java/com/autolyrics/web/V4CoreTest.kt`,
  `docs/V4-INFORME.md`.
- Modificados: `MainActivity.kt`, `PlaybackService.kt`,
  `SectionProfiles.kt`, `Customization.kt`, `Data.kt`, `Dsp.kt`,
  `PlayerScreen.kt`, `FfmpegFallback.kt`, `android/app/build.gradle.kts`.
- Eliminados: ninguno.

## Checklist Redmi Note 13 (pendiente, tras compilar)
- [ ] Instalar encima sin desinstalar; ajustes/perfiles intactos.
- [ ] Cola mixta con 2+ formatos FFmpeg seguidos; error visible si uno falla.
- [ ] Crossfade a 0.5x, 1x y 2x; pausa/seek durante el solape.
- [ ] Cerrar la app sonando: notificación, pantalla bloqueada, Bluetooth.
- [ ] Aplicar perfil por sección de cada grupo y reiniciar: persiste.
- [ ] Los 10 temas Studio y los 11 diseños de reproductor en pantalla real.
- [ ] Exportar/importar perfil v4 y uno viejo v3.
- [ ] Bluetooth, DAC USB, Android Auto, reproducción prolongada sin cortes.
