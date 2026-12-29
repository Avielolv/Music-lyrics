export type PlaybackStrategy = 'native' | 'ffmpeg' | 'unsupported'

export type TrackStatus =
  | 'idle'
  | 'loading'
  | 'transcoding'
  | 'ready'
  | 'error'

/**
 * Interfaz mínima compatible con File System Access API (Chromium/Edge/Opera)
 * para evitar depender de paquetes de tipos experimentales externos.
 */
export interface AudioFileHandle {
  readonly name: string
  getFile: () => Promise<File>
  queryPermission?: (descriptor: { mode: 'read' }) => Promise<PermissionState>
  requestPermission?: (descriptor: { mode: 'read' }) => Promise<PermissionState>
}

export interface AudioFormatInfo {
  extension: string
  mimeType: string
  label: string
  strategy: PlaybackStrategy
  canPlayScore: CanPlayTypeResult
}

export interface TrackMetadataPatch {
  title: string
  artist: string
  album?: string
}

export interface Track {
  id: string
  /** Archivo activo en sesión; null si fue restaurado desde IndexedDB sin permiso/revinculación */
  file: File | null
  fileHandle?: AudioFileHandle
  fileName: string
  fileSize: number
  lastModified: number
  title: string
  artist: string
  album?: string
  coverUrl?: string
  durationSec: number | null
  format: AudioFormatInfo
  status: TrackStatus
  metadataLoaded: boolean
  needsRelink: boolean
  errorMessage?: string
  addedAt: number
}

export interface AudioEngineSnapshot {
  currentTimeSec: number
  durationSec: number
  isPlaying: boolean
  volume: number
  isMuted: boolean
}
