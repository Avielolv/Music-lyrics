import { AUDIO_FORMAT_CATALOG } from '../../constants/audioFormats'
import type { AudioFormatInfo, PlaybackStrategy } from '../../types/audio'
import { getFileExtension } from '../../utils/filenameParser'

export type CanPlayTypeProbe = (mimeType: string) => CanPlayTypeResult

function createDefaultProbe(): CanPlayTypeProbe {
  if (typeof document === 'undefined') {
    return () => ''
  }
  const probeAudio = document.createElement('audio')
  return (mimeType: string) => probeAudio.canPlayType(mimeType)
}

/**
 * Determina si un archivo local puede reproducirse de forma nativa con
 * HTMLAudioElement (sin cargar todo el archivo en memoria) o si requiere
 * decodificación mediante FFmpeg.wasm en la Etapa 3.
 */
export function detectAudioFormat(
  file: Pick<File, 'name' | 'type'>,
  probe: CanPlayTypeProbe = createDefaultProbe(),
): AudioFormatInfo {
  const extension = getFileExtension(file.name)
  const catalogMatch = AUDIO_FORMAT_CATALOG.find(
    (entry) =>
      entry.extensions.includes(extension) ||
      (file.type !== '' && entry.mimeTypes.includes(file.type.toLowerCase())),
  )

  const candidates = new Set<string>()
  if (file.type) {
    candidates.add(file.type.toLowerCase())
  }
  if (catalogMatch) {
    for (const mime of catalogMatch.mimeTypes) {
      candidates.add(mime)
    }
  }

  let bestScore: CanPlayTypeResult = ''
  let matchedMime = file.type || catalogMatch?.mimeTypes[0] || 'application/octet-stream'

  for (const mime of candidates) {
    const score = probe(mime)
    if (score === 'probably') {
      bestScore = score
      matchedMime = mime
      break
    }
    if (score === 'maybe' && bestScore === '') {
      bestScore = score
      matchedMime = mime
    }
  }

  const label = catalogMatch?.label ?? (extension ? extension.toUpperCase() : 'AUDIO')

  let strategy: PlaybackStrategy = 'unsupported'
  if (bestScore === 'probably' || bestScore === 'maybe') {
    strategy = 'native'
  } else if (catalogMatch) {
    // Formato musical conocido pero no soportado nativamente por este navegador.
    strategy = 'ffmpeg'
  }

  return {
    extension,
    mimeType: matchedMime,
    label,
    strategy,
    canPlayScore: bestScore,
  }
}
