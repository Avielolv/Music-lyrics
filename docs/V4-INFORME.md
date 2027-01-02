# Music-lyrics V4 — Informe de implementación (desde HEAD 9ab5358)

Fecha: 2027-01-01; actualizado 2027-01-01 (noche) con la compilación
en verde del bloque P0 servicio. Autorización de Abiel: editar,
compilar y probar con el workflow, y commit+push para compilar con el
workflow existente, sin modificar workflows/CI. Base: HEAD `9ab5358`
(los cambios V3.1 sin commitear no están en esta máquina; el anexo se
usó como especificación). Compilar no es verificar: nada se marca
verificado sin prueba ejecutada en el teléfono.

## Compilación (workflow Build Android APK)

Esta máquina no tiene Java ni Android SDK, así que la compilación se
hizo con el workflow existente `.github/workflows/android-apk.yml`
(push a main, paths `android/**`). El workflow solo corre
`./gradlew assembleDebug` y sube el artefacto `autolyrics-debug-apk`;
**no ejecuta `V4CoreTest`** ni ninguna prueba unitaria.

- `55510f8` feat(v4) P0 perfiles/FFmpeg/crossfade/servicio, tokens,
  Studio 10 temas, persistencia v4 y P2 → run **#68 verde** (3m39s),
  artefacto `autolyrics-debug-apk` de **35.2 MB**.
- `d5db51d` feat(v4) P0 independencia del servicio (crossfade y sleep
  timer en PlaybackService; solo `MainActivity.kt` y
  `PlaybackService.kt`) → run **#69 fallido** (assembleDebug, exit 1,
  2m43s). Causa: `MainActivity.kt` declaraba
  `override fun onSessionExtrasChanged(...)` en un
  `MediaController.Listener`, pero en Media3 1.5.1 ese callback se
  llama **`onExtrasChanged(controller, extras)`** («overrides
  nothing»). Además el listener se registraba con `addListener`, que
  en 1.5.1 es de `Player.Listener` y nunca recibe los extras de
  sesión: el `MediaController.Listener` solo se registra con
  `MediaController.Builder.setListener(...)`.
- `caef262` fix(v4): `onExtrasChanged` registrado vía
  `Builder.setListener`, con lectura inicial de `sessionExtras` al
  conectar (solo `MainActivity.kt`; el diseño no cambia: crossfade,
  sleep timer, ReplayGain y guardado de reanudación siguen en
  PlaybackService y la UI delega por comandos de sesión) → run
  **#70 verde** (53229004432, Success, 3m27s), artefacto
  `autolyrics-debug-apk` de **35.2 MB**
  (sha256:9204ebbfcd8da3dcfebf4e6e7241bea7b3a919810190eadec00c6185f3509e10).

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
3. **Crossfade en el servicio** (`PlaybackService.kt`, `d5db51d` +
   fix `caef262`): solape real con segundo ExoPlayer sin foco (o
   fundido si la siguiente no es predecible: aleatorio, repetir-una o
   formato FFmpeg), ventana y duración escaladas por la velocidad real
   del player (0.5x–2.0x), cancelación en pausa/seek/cambio manual de
   pista y reset al repetir. La UI solo manda el comando de sesión de
   cancelar. Compila (run #70); pendiente de prueba en el teléfono.
4. **Independencia del servicio** (`PlaybackService.kt`): crossfade,
   sleep timer (cuenta atrás, fundido de 10 s y pausa), volumen base
   de ReplayGain y guardado de reanudación viven en el servicio y
   sobreviven al cierre de la Activity; la UI delega por comandos de
   sesión personalizados y lee minutos restantes/volumen base de los
   session extras (`onExtrasChanged`). Además `onPlayerError` con
   salto también sin Activity (notificación/Bluetooth/Auto),
   velocidad persistida aplicada en el servicio,
   `onPlaybackResumption` desde la cola guardada y caché de
   biblioteca Android Auto (60 s). Compila (run #70); pendiente de
   prueba en el teléfono.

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
- **No ejecutadas**: el workflow solo corre `assembleDebug` y no
  ejecuta `V4CoreTest`; sin Java/SDK local tampoco corrieron aquí.

## Clasificación por etapa

| Etapa | Estado |
|---|---|
| 1 P0 perfiles sección | IMPLEMENTADO, PENDIENTE DE PRUEBA |
| 2 P0 FFmpeg/cola | IMPLEMENTADO, PENDIENTE DE PRUEBA |
| 3 P0 crossfade | IMPLEMENTADO, PENDIENTE DE PRUEBA (en el servicio desde `d5db51d`+`caef262`, run #70 verde; el secundario del solape sigue sin DSP propio) |
| 4 P0 servicio | IMPLEMENTADO, PENDIENTE DE PRUEBA (crossfade/sleep/ReplayGain/reanudación en PlaybackService, UI por comandos de sesión; run #70 verde) |
| 5 P1 tokens | PARCIAL (arquitectura + proveedor + consumo inicial; hardcodeados no eliminados en todas las pantallas) |
| 6 P1 persistencia | PARCIAL (esquema/alfa/validación; no se auditaron los 120 campos uno a uno en esta corrida) |
| 7 P1 Studio | PARCIAL (10 temas reales; sin editor por componente ni administración de temas nueva; 11 diseños ya existían en HEAD) |
| 8 P2 rendimiento | PARCIAL (debounce/polling/cachés; FFT siempre activo y portadas sin caché siguen) |
| 9 P2 DSP | PARCIAL (virtualizer/preset; resto ya existía) |
| 10 P2 letras | PARCIAL (caché/borrado; scroll manual y offset sin tocar) |
| 11 P2 biblioteca | PARCIAL |
| 12 APK/pruebas | PARCIAL (APK debug compila en el workflow, run #70, artefacto 35.2 MB; release sin compilar y `V4CoreTest` sin ejecutar) |

V4 **no** se marca terminada: compila en verde (run #70), pero faltan
las pruebas unitarias (`V4CoreTest` no se ejecuta en el workflow) y la
validación física en el Redmi Note 13.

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
- [ ] Crossfade y sleep timer con la app cerrada (servicio dueño):
  el solape ocurre sin Activity y el sleep apaga con fundido de 10 s.
- [ ] Cerrar la app sonando: notificación, pantalla bloqueada, Bluetooth.
- [ ] Aplicar perfil por sección de cada grupo y reiniciar: persiste.
- [ ] Los 10 temas Studio y los 11 diseños de reproductor en pantalla real.
- [ ] Exportar/importar perfil v4 y uno viejo v3.
- [ ] Bluetooth, DAC USB, Android Auto, reproducción prolongada sin cortes.

## Actualización 2027-01-02 (madrugada) — P1/P2 + referencias visuales

Main en verde: run **#87** (53253219978, `d2f1811`), artefacto
`autolyrics-debug-apk` 36,975,504 bytes (~35.3 MiB), digest
sha256:bbcb82e4e1ace3c195ea2a696b4d4d86788b5fef794f4d3492ec3cd3f6613e2d.
APK debug; release sigue sin compilar (el workflow solo corre
assembleDebug y no se modificó CI).

### Pruebas unitarias: ahora sí se ejecutan en CI
`assembleDebug` depende de `testDebugUnitTest` vía
`tasks.matching{}.configureEach` en `android/app/build.gradle.kts`
(sin tocar el workflow). Causa de los runs #71–#81 en rojo:
`tasks.named("assembleDebug")` en tiempo de configuración (la tarea
aún no existe en AGP). Con `configureEach` + `org.json:json` de test:
run #82 verde con 6 pruebas, #84 verde con 8, #87 verde.
`V4CoreTest` (8): 10 temas aplican, tokens desde Prefs, round-trip
perfil completo, perfil viejo no sobrescribe, round-trip sección
visualizador, herencia Global→Pantalla→Componente, export/import de
tema validado, ventana crossfade por velocidad. Una tarea
`reportTestFailures` vuelca fallos como anotaciones `::error::`
(los logs de Actions no son legibles sin autenticación).

### Persistencia completa
Perfil global exporta/importa los **122 campos** de Prefs (120 +
`screenOverridesJson`/`componentOverridesJson` nuevos): carpetas,
EQ/DSP, crossfade/ReplayGain/fade/velocidad/offset, visualizador
completo (los 6 campos que se perdían), rutas locales solo si el
archivo existe, ARGB con alfa, esquema v4 validado, compatibilidad
v≤3, importación con defaults = valor actual (no sobrescribe campos
ajenos) y clamps. Sección VISUALIZER captura/aplica sus 13 campos.

### Studio / tokens / herencia
- Administración de temas: guardar con nombre, aplicar, duplicar,
  renombrar, eliminar, restablecer a fábrica, **exportar/importar
  tema como archivo JSON validado** (app/kind/esquema + perfil).
- Editor de color RGB + HEX `#AARRGGBB` + slider de transparencia +
  restablecer opacidad, preview instantánea.
- Herencia Global→Pantalla→Componente real: overrides JSON por
  pantalla (Biblioteca/Reproductor/Letras/Ajustes) y componente
  (Tarjetas/Botones/Barras/MiniPlayer/Controles) sobre 13 roles,
  reset por nivel, editor en Studio, consumido en MiniPlayer y en
  la preview. Tokens consumidos también en galería Studio.
  Hardcodeados `Color(0x…)` restantes: presets de identidad/tema en
  MainActivity (28), presets de letras (7) y visualizador (4),
  legítimos como defaults.

### Dirección visual de las 9 referencias (sin copiar marcas/assets)
- 10 temas reajustados: Midnight lima editor, Aurora/Nature,
  Glass magenta, Cyberwave morado/naranja, AMOLED negro/rojo,
  Retro negro/rojo-naranja, Ocean azul verdoso, etc. Tarjetas de
  tema con 5 muestras de color.
- `ReferencePreview` fiel en Studio y Elementos UI: biblioteca con
  iconos circulares en acento, portada circular glass, título/
  artista + velocidad visible, controles circulares con anillo de
  acento, seekbar fina con degradado, mini EQ de 10 barras y knobs
  Bass/Treble. Todo desde tokens/Prefs reales.
- Nueva categoría **Elementos UI**: Acento, Fondo, Iconos
  biblioteca, Etiquetas, Esquinas, Barra progreso, Barra inferior;
  cada control edita el ajuste real.
- Fondos con pestañas Imágenes/Colores/Gradientes y muestras que
  aplican fondo/degradado reales.

### Letras P2
Scroll manual pausa el auto-scroll (`isScrollInProgress`), botón
«Volver a sincronía» y reanudación automática tras 8 s.

### Clasificación actualizada
| Etapa | Estado |
|---|---|
| 5 P1 tokens | IMPLEMENTADO, PENDIENTE DE PRUEBA (herencia + consumo MiniPlayer/Studio/preview; no todas las pantallas consumen tokens aún) |
| 6 P1 persistencia | IMPLEMENTADO Y VERIFICADO en unitarias CI (122/122 round-trip); pendiente prueba en teléfono |
| 7 P1 Studio | PARCIAL avanzado (10 temas, administración+export/import, herencia, Elementos UI, Fondos por pestañas; editor por bloques con + y fondos imagen/saturación completos siguen pendientes) |
| 10 P2 letras | PARCIAL (scroll manual + volver a sincronía; karaoke editor completo pendiente) |
| 12 APK/pruebas | PARCIAL (debug verde #87 + 8 unitarias en CI; release sin compilar) |

Sigue: tokens en toda la UI (reproductor/EQ/biblioteca reales, no
solo preview), editor por bloques, fondos/efectos completos,
rendimiento FFT/portadas, DSP/EQ resto, README v4, APK release y
validación física en Redmi Note 13 (checklist arriba + temas de
referencia, Elementos UI, export/import tema, scroll manual).

## Actualización 2027-01-02 — BLOQUE 1: tokens consumidos en pantallas reales

Main en verde: run **#92** (53291564288, `aaf0701`, 4m09s), artefacto
`autolyrics-debug-apk` 35.3 MB,
digest sha256:cf9142e9840f2e00411399da99f19a24eaa38666ffd5cdeabeff885deb45fa70.
`assembleDebug` depende de `testDebugUnitTest`: **12 pruebas unitarias
verdes en CI** (8 previas + 4 nuevas de este bloque). Compilado no es
probado en teléfono: todo lo visual queda IMPLEMENTADO, PENDIENTE DE
PRUEBA en el Redmi Note 13.

### Qué consume tokens ahora (herencia Global→Pantalla→Componente)
- **Núcleo** (`DesignTokens.kt`): `ProvideScreenTokens(prefs, pantalla,
  componente)`, constantes `TokenScreen`/`TokenComponent`, resolución
  pura `resolveRoleArgb` (componente > pantalla > global),
  `readableOnArgb` (negro/blanco por luminancia) y derivados
  `mutedText`, `glassCard`, `accentRing`, `onPrimary`; tamaños de
  componente `playControlSize` e `iconCircleSize`.
- **Tema** (`MainActivity.kt`): el esquema Material, tipografía
  (escala/peso/letter-spacing), formas (esquinas/botón) y alfa de
  superficie se derivan de los tokens globales, no de `prefs.theme*`
  sueltos. Identidades/seed/dynamic siguen como presets.
- **Biblioteca** (pantalla Biblioteca): TopAppBar, NavigationBar,
  fondo/degradado, buscador, lista y cuadrícula de canciones
  (Tarjetas), iconos de grupo circulares en acento con anillo
  (referencia), portadas con `coverRadius`, MiniPlayer (componente
  MiniPlayer) con textos/iconos token.
- **Reproductor** (pantalla Reproductor): fondo degradado token,
  TopAppBar, portada glass con anillo de acento, título/artista/badge,
  seekbar fina con colores de Barras, controles circulares glass con
  anillo de acento y play degradado primary→accent con icono
  `onPrimary` (componente Controles), diálogos avanzado/ajustes/
  carpetas/licencias. La paleta de diseños con tema propio sale de los
  tokens Reproductor (`PlayerDesigns.specFor`); sin tema propio manda
  el preset del diseño. Miniaturas Material You desde tokens.
- **EQ** (Reproductor→Barras): diálogo de ecualizador completo
  (bandas, bass, virtualizer, loudness, sliders DSP) y galería
  AdvancedEq: barras con degradado accent→primary (negativo = rol
  error de Material, único `colorScheme` restante junto a la
  construcción del esquema), tarjetas glass con radio token.
- **Ajustes** (pantalla Ajustes): preview de personalización y
  secciones de Customization, perfiles por sección
  (SectionProfiles), fidelidad y diagnóstico de audio desde tokens.
  Los editores de color muestran/editan el valor real (legítimo).
- **Letras** (pantalla Letras): cabecera, fondo, offset, línea actual
  y ajustes Aa desde tokens; los presets de modo (karaoke/papel/cine/
  inmersivo) y los colores específicos de letra
  (`lyricsColorCurrent/Prev/Next/Highlight`) quedan como defaults del
  usuario, pero un override de pantalla Letras (background/gradient/
  text) en el Studio manda sobre el preset.
- **Visualizador**: colores por defecto desde tokens (la config
  explícita del visualizador sigue mandando).

Resultado medible: `MaterialTheme.colorScheme` solo queda en la
construcción del esquema (`AutoLyricsTheme`) y en el rol `error`
(EQ/SectionProfiles), que no tiene rol token. Literales `Color(0x…)`
restantes: presets de identidad/tema, diseños de reproductor, modos
de letras y visualizador, legítimos como defaults.

### Pruebas añadidas (4, total 12)
Aislamiento de overrides por pantalla (Reproductor no tiñe
Biblioteca/Letras/Ajustes, reset por nivel), componente gana a
pantalla en Controles/Barras/Tarjetas/MiniPlayer/Botones,
`resolveRoleArgb` + `readableOnArgb` (incl. lima Midnight) y
derivados de componente (tamaños, alfas, `onPrimary`).

### Iteraciones CI de este bloque
- #88/#89 rojos: `tokens` usado sin definir en diálogos
  (avanzado/ajustes/carpetas/EQ y licencias FFmpeg) por reemplazo
  global de `onSurfaceVariant`. Sin log accesible (anotaciones solo
  con exit code), se localizó por bisect: #90 verde sin
  MainActivity/PlayerScreen, #91 verde reaplicando MainActivity,
  #92 verde con PlayerScreen corregido.

### Workflow y toolchain (autorización 2027-01-02)
- Workflow modificado **en local** (commit `8756e05`): paso explícito
  `testDebugUnitTest`, `assembleDebug`, `assembleRelease` **sin
  firmar** (el proyecto no tiene signingConfig ni keystore; no se
  suben secretos) como artefacto separado
  `autolyrics-release-apk-unsigned`, caché Gradle, licencias SDK y
  errores de Gradle como anotaciones `::error::`. El disparo ya
  incluía el path del propio workflow.
- **No se pudo empujar**: la GitHub App de Muse devuelve 403
  «Resource not accessible by integration» al crear el árbol con
  `.github/workflows/android-apk.yml` (sin permiso `workflows`).
  Hasta que Abiel lo empuje o se amplíe el permiso de la App, CI
  sigue con el workflow anterior (assembleDebug + unitarias por
  dependencia, sin release). El APK release sigue sin compilar.
- Toolchain local instalado en `~/workspace/toolchain` (JDK 17
  Temurin + platform/build-tools 35): **no usable para validar**,
  el daemon de Gradle muere al recibir el build en esta VM
  («Could not receive a message from the daemon», también en
  directorio vacío y con entorno mínimo). La compilación válida
  sigue siendo el workflow.

### Clasificación
| Etapa | Estado |
|---|---|
| 5 P1 tokens | IMPLEMENTADO, PENDIENTE DE PRUEBA (consumo en reproductor/EQ/biblioteca/ajustes/letras + herencia por pantalla/componente; unitarias 12/12 en CI) |
| 7 P1 Studio | PARCIAL avanzado (sin cambio: editor por bloques con + y fondos completos pendientes) |
| 12 APK/pruebas | PARCIAL (debug verde #92 + 12 unitarias; release sin compilar, workflow nuevo bloqueado por permiso de la App) |

Sigue (bloque 2): editor por bloques con +, fondos/efectos completos,
empujar el workflow nuevo (permiso `workflows` o push de Abiel) para
release sin firmar en CI, rendimiento FFT/portadas, README v4 y
validación física en Redmi Note 13 (temas, overrides por pantalla/
componente visibles en cada pantalla, EQ, letras, mini reproductor).
