import type { AudioFileHandle, AudioFormatInfo } from '../../types/audio'
import type { LyricsDocument } from '../../types/lyrics'
import type { Playlist } from '../../types/playlist'

/**
 * Registro persistido en IndexedDB por cada canción.
 * Nunca almacena el archivo de audio completo: solo metadatos, portada pequeña
 * opcional y, cuando el navegador lo soporta, su FileSystemFileHandle.
 */
export interface PersistedTrackRecord {
  id: string
  fileName: string
  fileSize: number
  lastModified: number
  title: string
  artist: string
  album?: string
  coverBlob?: Blob
  durationSec: number | null
  format: AudioFormatInfo
  metadataLoaded: boolean
  fileHandle?: AudioFileHandle
  addedAt: number
  updatedAt: number
}

export interface LibraryStorageAdapter {
  saveTrack(record: PersistedTrackRecord): Promise<void>
  saveTracks(records: PersistedTrackRecord[]): Promise<void>
  loadTracks(): Promise<PersistedTrackRecord[]>
  deleteTrack(trackId: string): Promise<void>
  savePlaylists(playlists: Playlist[]): Promise<void>
  loadPlaylists(): Promise<Playlist[]>
  saveLyrics(lyrics: LyricsDocument): Promise<void>
  loadLyrics(trackId: string): Promise<LyricsDocument | null>
  loadAllLyrics(): Promise<LyricsDocument[]>
  saveSyncOffset(trackId: string, offsetMs: number): Promise<void>
  loadSyncOffset(trackId: string): Promise<number>
  loadAllSyncOffsets(): Promise<Record<string, number>>
}

/**
 * Adaptador en memoria utilizado como respaldo cuando IndexedDB no está disponible
 * (por ejemplo, en contextos de prueba aislados o navegación muy restringida).
 */
export class InMemoryLibraryStorage implements LibraryStorageAdapter {
  private readonly tracks = new Map<string, PersistedTrackRecord>()
  private playlists: Playlist[] = []
  private readonly lyrics = new Map<string, LyricsDocument>()
  private readonly offsets = new Map<string, number>()

  async saveTrack(record: PersistedTrackRecord): Promise<void> {
    this.tracks.set(record.id, record)
  }

  async saveTracks(records: PersistedTrackRecord[]): Promise<void> {
    for (const record of records) {
      this.tracks.set(record.id, record)
    }
  }

  async loadTracks(): Promise<PersistedTrackRecord[]> {
    return Array.from(this.tracks.values()).sort((a, b) => a.addedAt - b.addedAt)
  }

  async deleteTrack(trackId: string): Promise<void> {
    this.tracks.delete(trackId)
    this.lyrics.delete(trackId)
    this.offsets.delete(trackId)
  }

  async savePlaylists(playlists: Playlist[]): Promise<void> {
    this.playlists = playlists
  }

  async loadPlaylists(): Promise<Playlist[]> {
    return this.playlists
  }

  async saveLyrics(lyrics: LyricsDocument): Promise<void> {
    this.lyrics.set(lyrics.trackId, lyrics)
  }

  async loadLyrics(trackId: string): Promise<LyricsDocument | null> {
    return this.lyrics.get(trackId) ?? null
  }

  async loadAllLyrics(): Promise<LyricsDocument[]> {
    return Array.from(this.lyrics.values())
  }

  async saveSyncOffset(trackId: string, offsetMs: number): Promise<void> {
    this.offsets.set(trackId, offsetMs)
  }

  async loadSyncOffset(trackId: string): Promise<number> {
    return this.offsets.get(trackId) ?? 0
  }

  async loadAllSyncOffsets(): Promise<Record<string, number>> {
    return Object.fromEntries(this.offsets.entries())
  }
}
