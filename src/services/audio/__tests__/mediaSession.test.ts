import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { Track } from '../../../types/audio'
import { bindMediaSessionHandlers, updateMediaSessionState } from '../mediaSession'

const sampleTrack: Track = {
  id: 't-1',
  file: null,
  fileName: 'Soda - Signos.mp3',
  fileSize: 2048,
  lastModified: 1,
  title: 'Signos',
  artist: 'Soda Stereo',
  album: 'Signos',
  coverUrl: 'blob:cover-1',
  durationSec: 315,
  format: {
    extension: 'mp3',
    mimeType: 'audio/mpeg',
    label: 'MP3',
    strategy: 'native',
    canPlayScore: 'probably',
  },
  status: 'ready',
  metadataLoaded: true,
  needsRelink: false,
  addedAt: 1,
}

describe('mediaSession adapter', () => {
  const originalMediaSession = navigator.mediaSession
  const originalMediaMetadata = globalThis.MediaMetadata

  beforeEach(() => {
    class MockMediaMetadata {
      title: string
      artist: string
      album: string
      artwork: MediaImage[]
      constructor(init: MediaMetadataInit) {
        this.title = init.title ?? ''
        this.artist = init.artist ?? ''
        this.album = init.album ?? ''
        this.artwork = init.artwork ? [...init.artwork] : []
      }
    }
    vi.stubGlobal('MediaMetadata', MockMediaMetadata)
  })

  afterEach(() => {
    Object.defineProperty(navigator, 'mediaSession', {
      configurable: true,
      value: originalMediaSession,
    })
    vi.stubGlobal('MediaMetadata', originalMediaMetadata)
  })

  it('sincroniza metadatos, estado de reproducción y posición', () => {
    const setPositionState = vi.fn()
    const mockSession = {
      metadata: null,
      playbackState: 'none',
      setPositionState,
      setActionHandler: vi.fn(),
    } as unknown as MediaSession

    Object.defineProperty(navigator, 'mediaSession', {
      configurable: true,
      value: mockSession,
    })

    updateMediaSessionState({
      track: sampleTrack,
      isPlaying: true,
      currentTimeSec: 42,
      durationSec: 315,
    })

    expect(mockSession.playbackState).toBe('playing')
    expect(mockSession.metadata?.title).toBe('Signos')
    expect(mockSession.metadata?.artist).toBe('Soda Stereo')
    expect(setPositionState).toHaveBeenCalledWith({
      duration: 315,
      playbackRate: 1,
      position: 42,
    })
  })

  it('registra y limpia los manejadores multimedia', () => {
    const handlersMap = new Map<string, MediaSessionActionHandler | null>()
    const mockSession = {
      setActionHandler: vi.fn((action: string, handler: MediaSessionActionHandler | null) => {
        handlersMap.set(action, handler)
      }),
    } as unknown as MediaSession

    Object.defineProperty(navigator, 'mediaSession', {
      configurable: true,
      value: mockSession,
    })

    const onPlay = vi.fn()
    const onSeekTo = vi.fn()
    const cleanup = bindMediaSessionHandlers({
      onPlay,
      onPause: vi.fn(),
      onPreviousTrack: vi.fn(),
      onNextTrack: vi.fn(),
      onSeekTo,
      onSeekBy: vi.fn(),
    })

    handlersMap.get('play')?.({ action: 'play' })
    handlersMap.get('seekto')?.({ action: 'seekto', seekTime: 88 })

    expect(onPlay).toHaveBeenCalledTimes(1)
    expect(onSeekTo).toHaveBeenCalledWith(88)

    cleanup()
    expect(handlersMap.get('play')).toBeNull()
    expect(handlersMap.get('seekto')).toBeNull()
  })
})
