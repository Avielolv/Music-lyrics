import { AUDIO_FORMAT_CATALOG } from '../../constants/audioFormats'
import type { AudioFileHandle } from '../../types/audio'

export interface PickedAudioEntry {
  file: File
  handle?: AudioFileHandle
}

type ShowOpenFilePickerFn = (options?: {
  multiple?: boolean
  types?: Array<{
    description?: string
    accept: Record<string, string[]>
  }>
}) => Promise<AudioFileHandle[]>

function getShowOpenFilePicker(): ShowOpenFilePickerFn | null {
  if (typeof window === 'undefined') return null
  const candidate = (window as unknown as { showOpenFilePicker?: ShowOpenFilePickerFn })
    .showOpenFilePicker
  return typeof candidate === 'function' ? candidate.bind(window) : null
}

export function supportsFileSystemAccess(): boolean {
  return getShowOpenFilePicker() !== null
}

/**
 * Abre el selector nativo de File System Access API (si el navegador lo soporta)
 * para guardar handles ligeros en IndexedDB sin duplicar los archivos de audio.
 * Devuelve `null` si la API no está disponible o `'cancelled'` si el usuario canceló.
 */
export async function pickAudioFilesWithHandles(): Promise<
  PickedAudioEntry[] | 'cancelled' | null
> {
  const picker = getShowOpenFilePicker()
  if (!picker) return null

  const accept: Record<string, string[]> = {}
  for (const entry of AUDIO_FORMAT_CATALOG) {
    const primaryMime = entry.mimeTypes[0]
    accept[primaryMime] = entry.extensions.map((ext) => `.${ext}`)
  }

  try {
    const handles = await picker({
      multiple: true,
      types: [
        {
          description: 'Archivos de audio',
          accept,
        },
      ],
    })

    const entries: PickedAudioEntry[] = []
    for (const handle of handles) {
      const file = await handle.getFile()
      entries.push({ file, handle })
    }
    return entries
  } catch (error) {
    if (error instanceof DOMException && error.name === 'AbortError') {
      return 'cancelled'
    }
    return null
  }
}

/**
 * Intenta recuperar el File desde un handle guardado en IndexedDB.
 * Cuando `requestPermission` es false solo consulta si ya existe permiso activo.
 */
export async function resolveFileFromHandle(
  handle: AudioFileHandle,
  requestPermission: boolean,
): Promise<File | null> {
  try {
    if (handle.queryPermission) {
      const current = await handle.queryPermission({ mode: 'read' })
      if (current === 'granted') {
        return await handle.getFile()
      }
      if (!requestPermission) {
        return null
      }
    }

    if (requestPermission && handle.requestPermission) {
      const next = await handle.requestPermission({ mode: 'read' })
      if (next !== 'granted') {
        return null
      }
    }

    return await handle.getFile()
  } catch {
    return null
  }
}
