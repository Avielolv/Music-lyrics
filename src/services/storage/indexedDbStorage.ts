import { openDB } from 'idb'
import type { DBSchema, IDBPDatabase } from 'idb'
import type { LyricsDocument } from '../../types/lyrics'
import type { Playlist } from '../../types/playlist'
import {
  InMemoryLibraryStorage,
  type LibraryStorageAdapter,
  type PersistedTrackRecord,
} from './libraryStorage'

export const DB_NAME = 'autolyrics-web-db'
export const DB_VERSION = 1

interface OffsetEntry {
  trackId: string
  offsetMs: number
}

interface AutoLyricsDbSchema extends DBSchema {
  tracks: {
    key: string
    value: PersistedTrackRecord
  }
  playlists: {
    key: string
    value: Playlist
  }
  lyrics: {
    key: string
    value: LyricsDocument
  }
  offsets: {
    key: string
    value: OffsetEntry
  }
}

/**
 * Implementación de persistencia local con IndexedDB mediante `idb`.
 * Guarda metadatos de pistas, portadas acotadas, listas, caché de letras y
 * desfases manuales de sincronización sin duplicar los archivos de audio.
 */
export class IndexedDbLibraryStorage implements LibraryStorageAdapter {
  private readonly dbName: string
  private dbPromise: Promise<IDBPDatabase<AutoLyricsDbSchema>> | null = null

  constructor(dbName = DB_NAME) {
    this.dbName = dbName
  }

  private getDb(): Promise<IDBPDatabase<AutoLyricsDbSchema>> {
    if (!this.dbPromise) {
      this.dbPromise = openDB<AutoLyricsDbSchema>(this.dbName, DB_VERSION, {
        upgrade(db) {
          if (!db.objectStoreNames.contains('tracks')) {
            db.createObjectStore('tracks', { keyPath: 'id' })
          }
          if (!db.objectStoreNames.contains('playlists')) {
            db.createObjectStore('playlists', { keyPath: 'id' })
          }
          if (!db.objectStoreNames.contains('lyrics')) {
            db.createObjectStore('lyrics', { keyPath: 'trackId' })
          }
          if (!db.objectStoreNames.contains('offsets')) {
            db.createObjectStore('offsets', { keyPath: 'trackId' })
          }
        },
      })
    }
    return this.dbPromise
  }

  async saveTrack(record: PersistedTrackRecord): Promise<void> {
    const db = await this.getDb()
    await db.put('tracks', record)
  }

  async saveTracks(records: PersistedTrackRecord[]): Promise<void> {
    if (records.length === 0) return
    const db = await this.getDb()
    const tx = db.transaction('tracks', 'readwrite')
    for (const record of records) {
      void tx.store.put(record)
    }
    await tx.done
  }

  async loadTracks(): Promise<PersistedTrackRecord[]> {
    const db = await this.getDb()
    const records = await db.getAll('tracks')
    return records.sort((a, b) => a.addedAt - b.addedAt)
  }

  async deleteTrack(trackId: string): Promise<void> {
    const db = await this.getDb()
    const tx = db.transaction(['tracks', 'lyrics', 'offsets'], 'readwrite')
    void tx.objectStore('tracks').delete(trackId)
    void tx.objectStore('lyrics').delete(trackId)
    void tx.objectStore('offsets').delete(trackId)
    await tx.done
  }

  async savePlaylists(playlists: Playlist[]): Promise<void> {
    const db = await this.getDb()
    const tx = db.transaction('playlists', 'readwrite')
    await tx.store.clear()
    for (const playlist of playlists) {
      void tx.store.put(playlist)
    }
    await tx.done
  }

  async loadPlaylists(): Promise<Playlist[]> {
    const db = await this.getDb()
    const playlists = await db.getAll('playlists')
    return playlists.sort((a, b) => a.createdAt - b.createdAt)
  }

  async saveLyrics(lyrics: LyricsDocument): Promise<void> {
    const db = await this.getDb()
    await db.put('lyrics', lyrics)
  }

  async loadLyrics(trackId: string): Promise<LyricsDocument | null> {
    const db = await this.getDb()
    return (await db.get('lyrics', trackId)) ?? null
  }

  async loadAllLyrics(): Promise<LyricsDocument[]> {
    const db = await this.getDb()
    return db.getAll('lyrics')
  }

  async saveSyncOffset(trackId: string, offsetMs: number): Promise<void> {
    const db = await this.getDb()
    await db.put('offsets', { trackId, offsetMs })
  }

  async loadSyncOffset(trackId: string): Promise<number> {
    const db = await this.getDb()
    return (await db.get('offsets', trackId))?.offsetMs ?? 0
  }

  async loadAllSyncOffsets(): Promise<Record<string, number>> {
    const db = await this.getDb()
    const entries = await db.getAll('offsets')
    const result: Record<string, number> = {}
    for (const entry of entries) {
      result[entry.trackId] = entry.offsetMs
    }
    return result
  }

  async close(): Promise<void> {
    if (this.dbPromise) {
      const db = await this.dbPromise
      db.close()
      this.dbPromise = null
    }
  }
}

function createDefaultStorage(): LibraryStorageAdapter {
  if (typeof indexedDB !== 'undefined') {
    return new IndexedDbLibraryStorage()
  }
  return new InMemoryLibraryStorage()
}

export const libraryStorage: LibraryStorageAdapter = createDefaultStorage()
