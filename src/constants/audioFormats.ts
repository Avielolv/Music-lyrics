export interface SupportedFormatDefinition {
  extensions: readonly string[]
  mimeTypes: readonly string[]
  label: string
}

/**
 * Matriz de formatos musicales soportados por AutoLyrics Web 1.2.
 * Se prioriza reproducción nativa vía HTMLAudioElement y se reserva
 * FFmpeg.wasm (Etapa 3) para contenedores/códecs no compatibles.
 */
export const AUDIO_FORMAT_CATALOG: readonly SupportedFormatDefinition[] = [
  { extensions: ['mp3'], mimeTypes: ['audio/mpeg', 'audio/mp3'], label: 'MP3' },
  { extensions: ['wav'], mimeTypes: ['audio/wav', 'audio/x-wav', 'audio/wave'], label: 'WAV' },
  { extensions: ['flac'], mimeTypes: ['audio/flac', 'audio/x-flac'], label: 'FLAC' },
  { extensions: ['aac'], mimeTypes: ['audio/aac', 'audio/aacp'], label: 'AAC' },
  { extensions: ['m4a', 'mp4'], mimeTypes: ['audio/mp4', 'audio/x-m4a', 'audio/m4a'], label: 'M4A' },
  { extensions: ['ogg', 'oga'], mimeTypes: ['audio/ogg', 'audio/vorbis'], label: 'OGG' },
  { extensions: ['opus'], mimeTypes: ['audio/opus', 'audio/ogg; codecs=opus'], label: 'OPUS' },
  { extensions: ['weba', 'webm'], mimeTypes: ['audio/webm', 'audio/webm; codecs=opus'], label: 'WEBM' },
  { extensions: ['aiff', 'aif'], mimeTypes: ['audio/aiff', 'audio/x-aiff'], label: 'AIFF' },
  { extensions: ['wma'], mimeTypes: ['audio/x-ms-wma'], label: 'WMA' },
  { extensions: ['alac', 'caf'], mimeTypes: ['audio/x-caf'], label: 'ALAC' },
  { extensions: ['ape'], mimeTypes: ['audio/x-ape', 'audio/ape'], label: 'APE' },
  { extensions: ['wv'], mimeTypes: ['audio/x-wavpack'], label: 'WV' },
] as const

export const AUDIO_FILE_ACCEPT = [
  'audio/*',
  ...AUDIO_FORMAT_CATALOG.flatMap((format) => format.extensions.map((ext) => `.${ext}`)),
].join(',')

export const SYNC_OFFSET_STEP_MS = 100
export const SYNC_OFFSET_COARSE_STEP_MS = 500
export const SYNC_OFFSET_MIN_MS = -15000
export const SYNC_OFFSET_MAX_MS = 15000
