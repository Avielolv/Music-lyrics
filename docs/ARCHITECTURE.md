# Arquitectura Técnica — AutoLyrics Web 1.2

Reproductor musical web **100% local**, multiformato (nativo + FFmpeg.wasm bajo demanda), con búsqueda automática de letras en **LRCLIB** y modo **Karaoke sincronizado**.

## 1. Principios y Restricciones

- **Cero catálogos remotos ni streaming de terceros**: toda la música proviene exclusivamente de archivos seleccionados por el usuario desde su dispositivo.
- **Uso eficiente de memoria RAM**:
  - La ruta nativa usa `URL.createObjectURL(file)` sobre `HTMLAudioElement`, permitiendo que el navegador lea por bloques bajo demanda sin volcar el archivo completo en memoria.
  - Los `ObjectURL` se revocan al cambiar o detener pista para evitar fugas de memoria.
  - La lectura de metadatos (Etapa 2) se realizará por *slices* / lectura incremental.
  - FFmpeg.wasm (Etapa 3) se cargará mediante *dynamic import* únicamente cuando el archivo no sea compatible nativamente, liberando su sistema de archivos virtual inmediatamente tras exportar el `Blob`.
- **Modularidad y testabilidad**: separación estricta entre componentes de UI, stores de estado, servicios de dominio (audio, letras, almacenamiento) y utilidades puras.

## 2. Stack Tecnológico

| Capa | Tecnología | Justificación |
| --- | --- | --- |
| Build & Dev | **Vite 8** | Arranque instantáneo, HMR veloz, soporte nativo de Web Workers y cabeceras COOP/COEP |
| UI & Lenguaje | **React 19 + TypeScript** | Componentes declarativos y tipado estricto (`verbatimModuleSyntax`, `erasableSyntaxOnly`) |
| Estado | **Zustand** | Ligero, modular y fácilmente testeable fuera del árbol de React |
| Estilos | **CSS modular con Design Tokens** | Control total de la paleta oscura, animaciones suaves y layout táctil/responsive sin dependencias pesadas |
| Iconografía | **lucide-react** | Iconos consistentes y ligeros |
| Testing | **Vitest + Testing Library + jsdom** | Pruebas unitarias e integración rápidas en el mismo pipeline de Vite |
| Metadatos *(Etapa 2)* | **music-metadata** (o lectura por chunks) | Extracción de ID3/Vorbis/MP4 (artista, título, álbum, portada, duración) |
| Persistencia *(Etapa 2/5)* | **IndexedDB** (`idb`) + File System Access API (opcional) | Guardar listas, letras en caché y offsets sin duplicar archivos pesados |
| Decodificación *(Etapa 3)* | **@ffmpeg/ffmpeg + @ffmpeg/util** | Transcodificación bajo demanda en Web Worker para códecs/contenedores incompatibles |
| Letras *(Etapa 4)* | **API pública LRCLIB** (`https://lrclib.net/api`) | Búsqueda priorizando letras sincronizadas (`.lrc`) con respaldo a texto plano |

## 3. Estructura de Carpetas

```text
autolyrics-web/
├── docs/
│   └── ARCHITECTURE.md          # Este documento
├── index.html
├── vite.config.ts               # Vite + Vitest + COOP/COEP para FFmpeg.wasm
└── src/
    ├── main.tsx                 # Punto de entrada y carga de estilos base
    ├── App.tsx                  # Orquestación de vistas y stores
    ├── styles/
    │   ├── tokens.css           # Variables de color, tipografía, espaciado y radios
    │   ├── global.css           # Reset, accesibilidad y scrollbars
    │   └── primitives.css       # Botones, badges y estados vacíos reutilizables
    ├── types/
    │   ├── audio.ts             # Track, AudioFormatInfo, PlaybackStrategy
    │   ├── lyrics.ts            # LyricLine, LyricsDocument, LyricsFetchStatus
    │   └── playlist.ts          # Playlist, AppView
    ├── constants/
    │   └── audioFormats.ts      # Catálogo de formatos (MP3, WAV, FLAC, AAC, OGG, OPUS, M4A...)
    ├── utils/
    │   ├── time.ts              # formatDuration, formatSyncOffset, formatFileSize
    │   └── filenameParser.ts    # Extracción heurística artista/título y extensión
    ├── services/
    │   ├── audio/
    │   │   ├── formatDetector.ts  # Detección nativa con HTMLAudioElement.canPlayType
    │   │   ├── audioEngine.ts     # Reproductor nativo vía ObjectURL
    │   │   └── ffmpegAdapter.ts   # Contrato lazy para Etapa 3 (FFmpeg.wasm)
    │   ├── lyrics/
    │   │   ├── lrcParser.ts       # Parser LRC + búsqueda binaria O(log n)
    │   │   └── lrclibClient.ts    # Contrato LRCLIB para Etapa 4
    │   └── storage/
    │       └── libraryStorage.ts  # Contrato de persistencia (IndexedDB en Etapa 2/5)
    ├── store/
    │   ├── useLibraryStore.ts   # Canciones, selección y listas de reproducción
    │   ├── usePlayerStore.ts    # Reproducción, progreso, cola y volumen
    │   └── useLyricsStore.ts    # Letras y ajuste manual de sincronización por pista
    ├── components/
    │   ├── layout/AppShell.{tsx,css}
    │   ├── sidebar/Sidebar.{tsx,css}
    │   ├── library/LibraryView.{tsx,css}
    │   ├── playlists/PlaylistsView.{tsx,css}
    │   ├── karaoke/KaraokeView.{tsx,css}
    │   └── player/PlayerBar.{tsx,css}
    └── test/
        └── setup.ts
```

## 4. Flujo de Audio Híbrido (Nativo → FFmpeg.wasm)

```text
Archivo local (File)
  │
  ▼
detectAudioFormat(file)
  ├── canPlayType() === 'probably' | 'maybe'
  │     └── NativeAudioEngine -> URL.createObjectURL(file) -> <audio>
  │           (streaming local sin cargar el archivo completo en RAM)
  │
  ├── Formato conocido sin soporte nativo (ej. WMA, APE, ALAC...)
  │     └── FFmpegAdapter (Etapa 3, lazy load en Worker)
  │           -> transcodifica a formato reproducible -> ObjectURL temporal
  │           -> limpia FS virtual y revoca URL al cambiar de pista
  │
  └── Extensión no musical
        └── Rechazo controlado con aviso claro al usuario
```

## 5. Plan de Desarrollo por Etapas

1. **Etapa 1 — Arquitectura y esqueleto funcional** *(actual)*
   - Estructura modular, sistema de diseño oscuro responsive, selector/drag-and-drop de archivos locales, detección nativa vs. FFmpeg, motor nativo `ObjectURL`, barra de reproducción táctil, gestión básica de listas, parser LRC con búsqueda binaria, controles de offset manual y suite de pruebas unitarias/integración.
2. **Etapa 2 — Metadatos y persistencia local**
   - Lectura incremental de tags ID3/Vorbis/MP4 (artista, título, álbum, portada y duración).
   - Reemplazo del adaptador en memoria por **IndexedDB** (`playlists`, `lyricsCache`, `syncOffsets` y `FileSystemFileHandle` opcional en navegadores compatibles).
   - Edición manual de artista/título por pista para mejorar búsquedas de letras.
3. **Etapa 3 — Motor FFmpeg.wasm bajo demanda**
   - Carga diferida de `@ffmpeg/ffmpeg` con fallback single-thread si `SharedArrayBuffer` no está disponible.
   - Transcodificación con barra de progreso, cancelación con `AbortSignal` y liberación inmediata de memoria/FS virtual.
4. **Etapa 4 — Integración LRCLIB**
   - Consulta a `/api/get` con fallback a `/api/search`.
   - Priorización de `syncedLyrics` (emparejando duración) con respaldo a `plainLyrics`.
   - Caché local, cancelación de peticiones al saltar pista y búsqueda manual editable.
5. **Etapa 5 — Experiencia Karaoke y pulido final**
   - Auto-scroll inteligente con pausa temporal si el usuario hace scroll manual y botón *"Volver a sincronía"*.
   - Salto de reproducción al tocar cualquier línea de la letra.
   - Atajos de teclado, *Media Session API* (controles en pantalla bloqueada móvil), pruebas E2E/visuales en desktop y móvil, auditoría de rendimiento y bundle.
