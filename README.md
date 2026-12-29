# AutoLyrics Web 1.2

Reproductor musical web **100% local**, multiformato (reproducción nativa + **FFmpeg.wasm** bajo demanda), con búsqueda automática de letras en **LRCLIB** y modo **Karaoke sincronizado**.

> Consulta el diseño completo en [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Funcionalidades

- **Reproductor local**: selector de archivos (con soporte opcional para File System Access API), arrastrar y soltar, reproducción, pausa, avance/retroceso, progreso interactivo, volumen, silencio y listas de reproducción.
- **Multiformato y memoria eficiente**:
  - Reproducción nativa vía `URL.createObjectURL(file)` sobre `HTMLAudioElement` (sin volcar el archivo completo en RAM).
  - Extracción incremental de metadatos ID3/Vorbis/MP4 y portadas con `music-metadata`.
  - Transcodificación bajo demanda con **FFmpeg.wasm v0.13** (`WORKERFS` + fallback por bloques de 2 MB, multihilo con fallback single-thread, progreso y cancelación con `AbortSignal`).
- **Persistencia local**: metadatos, portadas acotadas, listas, caché de letras y offsets manuales guardados en **IndexedDB** sin duplicar archivos de audio.
- **Letras automáticas (LRCLIB)**: consulta `/api/get` con fallback a `/api/search`, prioriza letras sincronizadas (`.lrc`) por proximidad de duración, respalda con texto plano, cancela peticiones al cambiar de pista y permite búsqueda manual editable.
- **Modo Karaoke**:
  - Resaltado en tiempo real mediante búsqueda binaria `O(log n)`.
  - Auto-scroll inteligente con pausa automática al desplazarse manualmente y botón **Volver a sincronía**.
  - Salto de reproducción al tocar cualquier línea y ajuste manual de sincronización (`-500`, `-100`, `+100`, `+500` ms y reset) persistido por canción.
- **Integración con el dispositivo**: **Media Session API** (controles en pantalla bloqueada móvil / SO) y atajos de teclado.

## Atajos de teclado

| Tecla | Acción |
| --- | --- |
| `Espacio` | Reproducir / pausar |
| `←` / `→` | Retroceder / adelantar 5 s |
| `Shift + ←` / `Shift + →` | Canción anterior / siguiente |
| `↑` / `↓` | Subir / bajar volumen 5% |
| `M` | Silenciar / activar sonido |
| `K` | Alternar vista Karaoke |
| `[` / `]` | Ajustar sincronización de letra ±100 ms |

## Scripts disponibles

```bash
npm install        # Instalar dependencias
npm run dev        # Servidor de desarrollo (COOP/COEP habilitado para FFmpeg.wasm MT)
npm run typecheck  # Verificación estricta de TypeScript
npm run lint       # Análisis estático con Oxlint
npm test           # Suite de pruebas con Vitest + Testing Library
npm run build      # Compilación de producción
```

## Restricciones respetadas

- Sin catálogos musicales en Cloudflare R2.
- Sin servicios de streaming de terceros ni extracción de audio de YouTube.
- Toda la música proviene exclusivamente de archivos seleccionados por el usuario.
