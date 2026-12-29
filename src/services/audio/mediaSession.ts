import type { Track } from '../../types/audio'

export interface MediaSessionHandlers {
  onPlay: () => void
  onPause: () => void
  onPreviousTrack: () => void
  onNextTrack: () => void
  onSeekTo: (timeSec: number) => void
  onSeekBy: (deltaSec: number) => void
}

function getMediaSession(): MediaSession | null {
  if (typeof navigator === 'undefined' || !('mediaSession' in navigator)) {
    return null
  }
  return navigator.mediaSession ?? null
}

/**
 * Sincroniza metadatos, estado de reproducción y posición con Media Session API
 * para mostrar controles nativos en la pantalla bloqueada móvil o controles del SO.
 */
export function updateMediaSessionState(params: {
  track: Track | null
  isPlaying: boolean
  currentTimeSec: number
  durationSec: number
}): void {
  const session = getMediaSession()
  if (!session) return

  const { track, isPlaying, currentTimeSec, durationSec } = params

  if (!track) {
    session.metadata = null
    session.playbackState = 'none'
    return
  }

  if (typeof MediaMetadata !== 'undefined') {
    const artwork: MediaImage[] = track.coverUrl
      ? [{ src: track.coverUrl, sizes: '512x512' }]
      : []
    session.metadata = new MediaMetadata({
      title: track.title,
      artist: track.artist,
      album: track.album ?? 'AutoLyrics Web 1.2',
      artwork,
    })
  }

  session.playbackState = isPlaying ? 'playing' : 'paused'

  if (
    typeof session.setPositionState === 'function' &&
    Number.isFinite(durationSec) &&
    durationSec > 0
  ) {
    try {
      session.setPositionState({
        duration: durationSec,
        playbackRate: 1,
        position: Math.max(0, Math.min(currentTimeSec, durationSec)),
      })
    } catch {
      // Algunos navegadores rechazan valores transitorios durante carga/seek.
    }
  }
}

/**
 * Registra manejadores de acciones multimedia del sistema operativo y devuelve
 * una función para limpiarlos al desmontar.
 */
export function bindMediaSessionHandlers(handlers: MediaSessionHandlers): () => void {
  const session = getMediaSession()
  if (!session || typeof session.setActionHandler !== 'function') {
    return () => undefined
  }

  const actions: Array<[MediaSessionAction, MediaSessionActionHandler]> = [
    ['play', () => handlers.onPlay()],
    ['pause', () => handlers.onPause()],
    ['previoustrack', () => handlers.onPreviousTrack()],
    ['nexttrack', () => handlers.onNextTrack()],
    [
      'seekto',
      (details) => {
        if (typeof details.seekTime === 'number' && Number.isFinite(details.seekTime)) {
          handlers.onSeekTo(details.seekTime)
        }
      },
    ],
    [
      'seekbackward',
      (details) => handlers.onSeekBy(-(details.seekOffset ?? 10)),
    ],
    [
      'seekforward',
      (details) => handlers.onSeekBy(details.seekOffset ?? 10),
    ],
  ]

  for (const [action, handler] of actions) {
    try {
      session.setActionHandler(action, handler)
    } catch {
      // Algunas acciones no están soportadas en todos los navegadores.
    }
  }

  return () => {
    for (const [action] of actions) {
      try {
        session.setActionHandler(action, null)
      } catch {
        // Ignora errores de limpieza en navegadores parciales.
      }
    }
  }
}
