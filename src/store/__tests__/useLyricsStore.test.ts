import 'fake-indexeddb/auto'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { lrclibClient } from '../../services/lyrics/lrclibClient'
import { libraryStorage } from '../../services/storage/indexedDbStorage'
import type { Track } from '../../types/audio'
import { useLyricsStore } from '../useLyricsStore'

function createTrack(id: string, title = 'Canción', artist = 'Artista'): Track {
  return {
    id,
    file: new File(['audio'], `${id}.mp3`, { type: 'audio/mpeg' }),
    fileName: `${id}.mp3`,
    fileSize: 100,
    lastModified: 1,
    title,
    artist,
    durationSec: 200,
    format: {
      extension: 'mp3',
      mimeType: 'audio/mpeg',
      label: 'MP3',
      strategy: 'native',
      canPlayScore: 'probably',
    },
    status: 'idle',
    metadataLoaded: true,
    needsRelink: false,
    addedAt: 1,
  }
}

describe('useLyricsStore LRCLIB integration', () => {
  beforeEach(() => {
    vi.restoreAllMocks()
    useLyricsStore.setState({
      documentsByTrackId: {},
      statusByTrackId: {},
      errorByTrackId: {},
      offsetByTrackId: {},
      autoScrollEnabled: true,
    })
  })

  it('usa caché en memoria/IndexedDB y no vuelve a llamar a LRCLIB sin force', async () => {
    const fetchSpy = vi.spyOn(lrclibClient, 'fetchLyrics').mockResolvedValue({
      trackId: 't-cache',
      kind: 'synced',
      source: 'lrclib',
      lines: [{ timeMs: 1000, text: 'En caché' }],
      plainText: 'En caché',
      embeddedOffsetMs: 0,
    })
    const saveSpy = vi.spyOn(libraryStorage, 'saveLyrics').mockResolvedValue(undefined)

    const track = createTrack('t-cache')
    await useLyricsStore.getState().fetchLyricsForTrack(track)
    await useLyricsStore.getState().fetchLyricsForTrack(track)

    expect(fetchSpy).toHaveBeenCalledTimes(1)
    expect(saveSpy).toHaveBeenCalledTimes(1)
    expect(useLyricsStore.getState().statusByTrackId['t-cache']).toBe('found')
  })

  it('cancela la petición anterior si cambia de pista rápidamente', async () => {
    let firstAborted = false
    vi.spyOn(lrclibClient, 'fetchLyrics').mockImplementation((query) => {
      if (query.trackId === 't-1') {
        return new Promise((_resolve, reject) => {
          query.signal?.addEventListener('abort', () => {
            firstAborted = true
            reject(new DOMException('Abortada', 'AbortError'))
          })
        })
      }
      return Promise.resolve({
        trackId: 't-2',
        kind: 'plain',
        source: 'lrclib',
        lines: [],
        plainText: 'Letra pista 2',
        embeddedOffsetMs: 0,
      })
    })
    vi.spyOn(libraryStorage, 'saveLyrics').mockResolvedValue(undefined)

    const p1 = useLyricsStore.getState().fetchLyricsForTrack(createTrack('t-1'))
    const p2 = useLyricsStore.getState().fetchLyricsForTrack(createTrack('t-2'))
    await Promise.all([p1, p2])

    expect(firstAborted).toBe(true)
    expect(useLyricsStore.getState().documentsByTrackId['t-2']?.plainText).toBe(
      'Letra pista 2',
    )
    expect(useLyricsStore.getState().documentsByTrackId['t-1']).toBeUndefined()
  })

  it('permite búsqueda manual con force: true sobrescribiendo un not_found previo', async () => {
    const fetchSpy = vi
      .spyOn(lrclibClient, 'fetchLyrics')
      .mockResolvedValueOnce(null)
      .mockResolvedValueOnce({
        trackId: 't-manual',
        kind: 'synced',
        source: 'lrclib',
        lines: [{ timeMs: 3000, text: 'Encontrada manualmente' }],
        plainText: 'Encontrada manualmente',
        embeddedOffsetMs: 0,
      })
    vi.spyOn(libraryStorage, 'saveLyrics').mockResolvedValue(undefined)

    const track = createTrack('t-manual', 'Titulo mal', 'Artista mal')
    await useLyricsStore.getState().fetchLyricsForTrack(track)
    expect(useLyricsStore.getState().statusByTrackId['t-manual']).toBe('not_found')

    await useLyricsStore.getState().fetchLyricsForTrack(track, {
      force: true,
      customArtist: 'Soda Stereo',
      customTitle: 'Signos',
    })

    expect(fetchSpy).toHaveBeenCalledTimes(2)
    expect(fetchSpy).toHaveBeenLastCalledWith(
      expect.objectContaining({
        artist: 'Soda Stereo',
        title: 'Signos',
      }),
    )
    expect(useLyricsStore.getState().statusByTrackId['t-manual']).toBe('found')
  })
})
