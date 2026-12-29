import { parseBlob } from 'music-metadata'
import { parseTrackFromFileName } from '../../utils/filenameParser'

/** Límite de seguridad para evitar persistir portadas gigantes en memoria/IndexedDB */
const MAX_COVER_BYTES = 2 * 1024 * 1024

export interface ExtractedTrackMetadata {
  title: string
  artist: string
  album?: string
  durationSec: number | null
  coverBlob?: Blob
}

/**
 * Extrae metadatos ID3 / Vorbis / MP4 de forma incremental sobre Blob.slice()
 * mediante music-metadata, evitando cargar archivos de audio completos en RAM.
 * Si el archivo no contiene etiquetas o falla el parseo, usa el nombre del archivo.
 */
export async function extractTrackMetadata(
  file: File,
  fallback?: { title?: string; artist?: string },
): Promise<ExtractedTrackMetadata> {
  const fromName = parseTrackFromFileName(file.name)
  const baseTitle = fallback?.title?.trim() || fromName.title
  const baseArtist = fallback?.artist?.trim() || fromName.artist

  try {
    const metadata = await parseBlob(file, {
      duration: true,
      skipCovers: false,
    })

    const title = metadata.common.title?.trim() || baseTitle
    const artist =
      metadata.common.artist?.trim() ||
      metadata.common.albumArtist?.trim() ||
      metadata.common.artists?.[0]?.trim() ||
      baseArtist
    const album = metadata.common.album?.trim() || undefined
    const durationSec =
      typeof metadata.format.duration === 'number' &&
      Number.isFinite(metadata.format.duration) &&
      metadata.format.duration > 0
        ? metadata.format.duration
        : null

    let coverBlob: Blob | undefined
    const picture = metadata.common.picture?.[0]
    if (picture && picture.data.byteLength > 0 && picture.data.byteLength <= MAX_COVER_BYTES) {
      // Copia a un ArrayBuffer estándar para compatibilidad estricta con BlobPart.
      const copy = new Uint8Array(picture.data.byteLength)
      copy.set(picture.data)
      coverBlob = new Blob([copy], { type: picture.format || 'image/jpeg' })
    }

    return {
      title,
      artist,
      album,
      durationSec,
      coverBlob,
    }
  } catch {
    return {
      title: baseTitle,
      artist: baseArtist,
      durationSec: null,
    }
  }
}

export function createCoverObjectUrl(coverBlob?: Blob): string | undefined {
  if (!coverBlob || typeof URL === 'undefined' || typeof URL.createObjectURL !== 'function') {
    return undefined
  }
  return URL.createObjectURL(coverBlob)
}

export function revokeCoverObjectUrl(coverUrl?: string): void {
  if (!coverUrl || typeof URL === 'undefined' || typeof URL.revokeObjectURL !== 'function') {
    return
  }
  if (coverUrl.startsWith('blob:')) {
    URL.revokeObjectURL(coverUrl)
  }
}
