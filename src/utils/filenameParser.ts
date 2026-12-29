export interface ParsedTrackIdentity {
  artist: string
  title: string
}

/**
 * Extrae artista y título a partir del nombre del archivo cuando aún no
 * se han leído metadatos binarios (ID3/Vorbis/MP4).
 */
export function parseTrackFromFileName(fileName: string): ParsedTrackIdentity {
  const withoutExtension = fileName.replace(/\.[^/.]+$/, '').trim()
  const cleaned = withoutExtension
    .replace(/^\d{1,3}\s*[-._)]\s*/, '') // quita prefijos de pista: "01 - "
    .replace(/_/g, ' ')
    .replace(/\s+/g, ' ')
    .trim()

  const separatorMatch = cleaned.match(/^(.+?)\s+[-–—]\s+(.+)$/)
  if (separatorMatch) {
    const [, rawArtist, rawTitle] = separatorMatch
    return {
      artist: rawArtist.trim() || 'Artista desconocido',
      title: rawTitle.trim() || cleaned,
    }
  }

  return {
    artist: 'Artista desconocido',
    title: cleaned || 'Sin título',
  }
}

export function getFileExtension(fileName: string): string {
  const lastDot = fileName.lastIndexOf('.')
  if (lastDot === -1 || lastDot === fileName.length - 1) {
    return ''
  }
  return fileName.slice(lastDot + 1).toLowerCase()
}
