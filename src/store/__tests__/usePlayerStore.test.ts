import 'fake-indexeddb/auto'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { audioEngine } from '../../services/audio/audioEngine'
import { ffmpegAdapter } from '../../services/audio/ffmpegAdapter'
import type { Track } from '../../types/audio'
import { useLibraryStore } from '../useLibraryStore'
import { usePlayerStore } from '../usePlayerStore'

function createTrack(strategy: Track['format']['strategy'], id = 't-1'): Track {
  const file = new File(['bytes'], `${id}.wma`, { type: 'audio/x-ms-wma' })
  return {
    id,
    file,
    fileName: file.name,
    fileSize: file.size,
    lastModified: 1,
    title: `Track ${id}`,
    artist: 'Artist',
    durationSec: 120,
    format: {
      extension: 'wma',
      mimeType: 'audio/x-ms-wma',
      label: 'WMA',
      strategy,
      canPlayScore: strategy === 'native' ? 'probably' : '',
    },
    status: 'idle',
    metadataLoaded: true,
    needsRelink: false,
    addedAt: 1,
  }
}

describe('usePlayerStore transcoding integration', () => {
  beforeEach(() => {
    vi.restoreAllMocks()
    useLibraryStore.setState({
      tracks: [],
      playlists: [],
      activeView: 'library',
      selectedPlaylistId: null,
      isHydrated: true,
      isReadingMetadata: false,
    })
    usePlayerStore.setState({
      currentTrackId: null,
      queueIds: [],
      currentTimeSec: 0,
      durationSec: 0,
      isPlaying: false,
      errorMessage: null,
      noticeMessage: null,
      transcodeState: null,
    })
  })

  it('transcodifica pistas con estrategia ffmpeg, reporta progreso y reproduce el Blob', async () => {
    const track = createTrack('ffmpeg')
    useLibraryStore.setState({ tracks: [track] })

    const fakeBlob = new Blob([new Uint8Array([1, 2, 3])], { type: 'audio/mpeg' })
    const transcodeSpy = vi
      .spyOn(ffmpegAdapter, 'transcodeToPlayable')
      .mockImplementation(async (_file, options) => {
        options?.onProgress?.({ ratio: 0.5, stage: 'transcoding' })
        expect(usePlayerStore.getState().transcodeState?.ratio).toBe(0.5)
        return fakeBlob
      })
    const stopSpy = vi.spyOn(audioEngine, 'stop').mockImplementation(() => undefined)
    const loadSourceSpy = vi
      .spyOn(audioEngine, 'loadSource')
      .mockResolvedValue(undefined)
    const playSpy = vi.spyOn(audioEngine, 'play').mockResolvedValue(undefined)

    await usePlayerStore.getState().playTrack(track)

    expect(stopSpy).toHaveBeenCalledTimes(1)
    expect(transcodeSpy).toHaveBeenCalledTimes(1)
    expect(loadSourceSpy).toHaveBeenCalledWith(fakeBlob)
    expect(playSpy).toHaveBeenCalledTimes(1)
    expect(usePlayerStore.getState().transcodeState).toBeNull()
    expect(useLibraryStore.getState().tracks[0].status).toBe('ready')
  })

  it('permite cancelar una transcodificación activa con AbortSignal', async () => {
    const track = createTrack('ffmpeg', 't-cancel')
    useLibraryStore.setState({ tracks: [track] })

    vi.spyOn(audioEngine, 'stop').mockImplementation(() => undefined)
    vi.spyOn(ffmpegAdapter, 'transcodeToPlayable').mockImplementation(
      (_file, options) =>
        new Promise<Blob>((_resolve, reject) => {
          options?.signal?.addEventListener('abort', () => {
            reject(new DOMException('Cancelado', 'AbortError'))
          })
        }),
    )

    const playPromise = usePlayerStore.getState().playTrack(track)
    expect(usePlayerStore.getState().transcodeState?.trackId).toBe('t-cancel')

    usePlayerStore.getState().cancelTranscode()
    await playPromise

    expect(usePlayerStore.getState().transcodeState).toBeNull()
    expect(usePlayerStore.getState().noticeMessage).toContain('cancelada')
    expect(useLibraryStore.getState().tracks[0].status).toBe('idle')
  })
})
