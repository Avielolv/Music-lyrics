import 'fake-indexeddb/auto'
import { afterEach, describe, expect, it } from 'vitest'
import { IndexedDbLibraryStorage } from '../indexedDbStorage'
import type { PersistedTrackRecord } from '../libraryStorage'

function createSampleTrack(id: string, addedAt: number): PersistedTrackRecord {
  return {
    id,
    fileName: `${id}.mp3`,
    fileSize: 1024,
    lastModified: 1000,
    title: `Canción ${id}`,
    artist: 'Artista Prueba',
    album: 'Álbum Demo',
    durationSec: 185,
    format: {
      extension: 'mp3',
      mimeType: 'audio/mpeg',
      label: 'MP3',
      strategy: 'native',
      canPlayScore: 'probably',
    },
    metadataLoaded: true,
    addedAt,
    updatedAt: addedAt,
  }
}

describe('IndexedDbLibraryStorage', () => {
  const storageInstances: IndexedDbLibraryStorage[] = []

  afterEach(async () => {
    while (storageInstances.length > 0) {
      await storageInstances.pop()?.close()
    }
  })

  function createIsolatedStorage(): IndexedDbLibraryStorage {
    const dbName = `autolyrics-test-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`
    const storage = new IndexedDbLibraryStorage(dbName)
    storageInstances.push(storage)
    return storage
  }

  it('persiste y recupera pistas ordenadas por fecha de añadido', async () => {
    const storage = createIsolatedStorage()
    await storage.saveTracks([createSampleTrack('b', 200), createSampleTrack('a', 100)])

    const loaded = await storage.loadTracks()
    expect(loaded.map((t) => t.id)).toEqual(['a', 'b'])
    expect(loaded[0].album).toBe('Álbum Demo')
  })

  it('persiste listas, letras y desfases de sincronización', async () => {
    const storage = createIsolatedStorage()
    await storage.savePlaylists([
      {
        id: 'pl-1',
        name: 'Favoritas',
        trackIds: ['a'],
        createdAt: 10,
        updatedAt: 20,
      },
    ])
    await storage.saveLyrics({
      trackId: 'a',
      kind: 'synced',
      source: 'lrclib',
      lines: [{ timeMs: 1000, text: 'Hola mundo' }],
      plainText: 'Hola mundo',
      embeddedOffsetMs: 0,
    })
    await storage.saveSyncOffset('a', -300)

    expect((await storage.loadPlaylists())[0].name).toBe('Favoritas')
    expect((await storage.loadLyrics('a'))?.plainText).toBe('Hola mundo')
    expect(await storage.loadAllSyncOffsets()).toEqual({ a: -300 })
  })

  it('elimina pista junto con sus letras y offset asociados', async () => {
    const storage = createIsolatedStorage()
    await storage.saveTrack(createSampleTrack('x', 100))
    await storage.saveLyrics({
      trackId: 'x',
      kind: 'plain',
      source: 'manual',
      lines: [],
      plainText: 'Letra temporal',
      embeddedOffsetMs: 0,
    })
    await storage.saveSyncOffset('x', 500)

    await storage.deleteTrack('x')

    expect(await storage.loadTracks()).toEqual([])
    expect(await storage.loadLyrics('x')).toBeNull()
    expect(await storage.loadSyncOffset('x')).toBe(0)
  })
})
