export interface LyricLine {
  /** Tiempo de inicio en milisegundos */
  timeMs: number
  /** Texto visible de la línea */
  text: string
}

export type LyricsKind = 'synced' | 'plain' | 'instrumental' | 'none'

export interface LyricsDocument {
  trackId: string
  kind: LyricsKind
  source: 'lrclib' | 'manual' | 'cache' | 'none'
  lines: LyricLine[]
  plainText: string
  /** Offset declarado en el propio archivo LRC ([offset:+/-ms]) */
  embeddedOffsetMs: number
  artistName?: string
  trackName?: string
  albumName?: string
  durationSec?: number
}

export type LyricsFetchStatus = 'idle' | 'searching' | 'found' | 'not_found' | 'error'
