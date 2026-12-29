import { create } from 'zustand'
import { audioEngine } from '../services/audio/audioEngine'
import { ffmpegAdapter } from '../services/audio/ffmpegAdapter'
import type { TranscodeProgress } from '../services/audio/ffmpegAdapter'
import type { Track } from '../types/audio'
import { useLibraryStore } from './useLibraryStore'

/** Identificador incremental para evitar condiciones de carrera al cambiar rápido de canción. */
let activeLoadRequestId = 0
let activeTranscodeController: AbortController | null = null
const ffmpegAttemptedTrackIds = new Set<string>()

export interface ActiveTranscodeState {
  trackId: string
  trackTitle: string
  stage: TranscodeProgress['stage']
  ratio: number
}

function abortActiveTranscode(): void {
  if (activeTranscodeController) {
    activeTranscodeController.abort()
    activeTranscodeController = null
  }
}

function isAbortError(error: unknown): boolean {
  return error instanceof DOMException && error.name === 'AbortError'
}

interface PlayerState {
  currentTrackId: string | null
  queueIds: string[]
  currentTimeSec: number
  durationSec: number
  isPlaying: boolean
  volume: number
  isMuted: boolean
  errorMessage: string | null
  noticeMessage: string | null
  transcodeState: ActiveTranscodeState | null
  bindEngine: () => () => void
  playTrack: (track: Track, queueIds?: string[]) => Promise<void>
  cancelTranscode: () => void
  handleTrackRemoved: (trackId: string) => void
  togglePlayPause: () => Promise<void>
  playNext: () => Promise<void>
  playPrevious: () => Promise<void>
  seek: (timeSec: number) => void
  setVolume: (volume: number) => void
  toggleMute: () => void
  clearMessages: () => void
}

async function runTranscodeAndPlay(
  track: Track,
  file: File,
  requestId: number,
  set: (partial: Partial<PlayerState>) => void,
): Promise<void> {
  abortActiveTranscode()
  const controller = new AbortController()
  activeTranscodeController = controller

  ffmpegAttemptedTrackIds.add(track.id)
  useLibraryStore.getState().setTrackStatus(track.id, 'transcoding')

  set({
    transcodeState: {
      trackId: track.id,
      trackTitle: track.title,
      stage: 'loading-core',
      ratio: 0.05,
    },
    isPlaying: false,
    errorMessage: null,
    noticeMessage: null,
  })

  try {
    const playableBlob = await ffmpegAdapter.transcodeToPlayable(file, {
      signal: controller.signal,
      onProgress: (progress) => {
        if (requestId !== activeLoadRequestId) return
        set({
          transcodeState: {
            trackId: track.id,
            trackTitle: track.title,
            stage: progress.stage,
            ratio: progress.ratio,
          },
        })
      },
    })

    if (requestId !== activeLoadRequestId) return

    activeTranscodeController = null
    set({ transcodeState: null })
    useLibraryStore.getState().setTrackStatus(track.id, 'ready')

    await audioEngine.loadSource(playableBlob)
    if (requestId !== activeLoadRequestId) return
    await audioEngine.play()
  } catch (error) {
    if (requestId !== activeLoadRequestId) return
    activeTranscodeController = null
    set({ transcodeState: null })

    if (isAbortError(error)) {
      useLibraryStore.getState().setTrackStatus(track.id, 'idle')
      set({
        noticeMessage: `Transcodificación cancelada para "${track.title}".`,
      })
      return
    }

    const detail =
      error instanceof Error ? error.message : 'Error desconocido al decodificar el audio.'
    useLibraryStore.getState().setTrackStatus(track.id, 'error', detail)
    set({
      isPlaying: false,
      errorMessage: `No se pudo decodificar "${track.title}" con FFmpeg.wasm: ${detail}`,
    })
  }
}

export const usePlayerStore = create<PlayerState>((set, get) => ({
  currentTrackId: null,
  queueIds: [],
  currentTimeSec: 0,
  durationSec: 0,
  isPlaying: false,
  volume: 0.9,
  isMuted: false,
  errorMessage: null,
  noticeMessage: null,
  transcodeState: null,

  bindEngine: () => {
    audioEngine.setVolume(get().volume)
    return audioEngine.subscribe({
      onUpdate: (snapshot) => {
        set({
          currentTimeSec: snapshot.currentTimeSec,
          durationSec: snapshot.durationSec,
          isPlaying: snapshot.isPlaying,
          volume: snapshot.volume,
          isMuted: snapshot.isMuted,
        })
      },
      onMetadata: (durationSec) => {
        const currentTrackId = get().currentTrackId
        if (currentTrackId) {
          useLibraryStore.getState().updateTrackDuration(currentTrackId, durationSec)
        }
      },
      onEnded: () => {
        void get().playNext()
      },
      onError: (message) => {
        const currentTrackId = get().currentTrackId
        const currentTrack = currentTrackId
          ? useLibraryStore.getState().tracks.find((item) => item.id === currentTrackId)
          : null

        // Si falló la reproducción nativa de un archivo aún no intentado con FFmpeg, activa respaldo.
        if (
          currentTrack &&
          currentTrack.file &&
          currentTrack.format.strategy === 'native' &&
          !ffmpegAttemptedTrackIds.has(currentTrack.id)
        ) {
          const requestId = ++activeLoadRequestId
          void runTranscodeAndPlay(currentTrack, currentTrack.file, requestId, set)
          return
        }

        set({ errorMessage: message, isPlaying: false })
      },
    })
  },

  playTrack: async (track, explicitQueueIds) => {
    const requestId = ++activeLoadRequestId
    abortActiveTranscode()
    ffmpegAttemptedTrackIds.delete(track.id)

    const libraryTracks = useLibraryStore.getState().tracks
    const queueIds =
      explicitQueueIds && explicitQueueIds.length > 0
        ? explicitQueueIds
        : libraryTracks.map((item) => item.id)

    let playableFile: File | null = track.file
    if (!playableFile && track.fileHandle) {
      playableFile = await useLibraryStore.getState().relinkTrackFromHandle(track.id)
      if (requestId !== activeLoadRequestId) return
    }

    if (!playableFile) {
      audioEngine.stop()
      set({
        currentTrackId: track.id,
        queueIds,
        currentTimeSec: 0,
        durationSec: track.durationSec ?? 0,
        isPlaying: false,
        transcodeState: null,
        errorMessage: null,
        noticeMessage:
          'Este archivo fue restaurado desde tu biblioteca local. Vuelve a seleccionarlo con "Añadir música" o "Re-vincular" para reproducirlo.',
      })
      return
    }

    if (track.format.strategy === 'unsupported') {
      audioEngine.stop()
      set({
        currentTrackId: track.id,
        queueIds,
        isPlaying: false,
        transcodeState: null,
        errorMessage: `Formato ${track.format.label} no compatible para reproducción local.`,
        noticeMessage: null,
      })
      return
    }

    set({
      currentTrackId: track.id,
      queueIds,
      currentTimeSec: 0,
      durationSec: track.durationSec ?? 0,
      transcodeState: null,
      errorMessage: null,
      noticeMessage: null,
    })

    if (track.format.strategy === 'ffmpeg') {
      audioEngine.stop()
      await runTranscodeAndPlay(track, playableFile, requestId, set)
      return
    }

    try {
      await audioEngine.loadFile(playableFile)
      if (requestId !== activeLoadRequestId) return
      useLibraryStore.getState().setTrackStatus(track.id, 'ready')
      await audioEngine.play()
    } catch {
      if (requestId !== activeLoadRequestId) return
      set({
        isPlaying: false,
        errorMessage:
          'El navegador bloqueó o no pudo iniciar la reproducción de este archivo.',
      })
    }
  },

  cancelTranscode: () => {
    const transcodeState = get().transcodeState
    if (!transcodeState) return

    activeLoadRequestId += 1
    abortActiveTranscode()
    useLibraryStore.getState().setTrackStatus(transcodeState.trackId, 'idle')
    set({
      transcodeState: null,
      isPlaying: false,
      noticeMessage: `Transcodificación cancelada para "${transcodeState.trackTitle}".`,
    })
  },

  handleTrackRemoved: (trackId) => {
    const { currentTrackId, queueIds, transcodeState } = get()
    const nextQueue = queueIds.filter((id) => id !== trackId)
    ffmpegAttemptedTrackIds.delete(trackId)

    if (transcodeState?.trackId === trackId) {
      abortActiveTranscode()
    }

    if (currentTrackId === trackId) {
      activeLoadRequestId += 1
      audioEngine.stop()
      set({
        currentTrackId: null,
        queueIds: nextQueue,
        currentTimeSec: 0,
        durationSec: 0,
        isPlaying: false,
        transcodeState: null,
        errorMessage: null,
        noticeMessage: null,
      })
      return
    }

    set({ queueIds: nextQueue })
  },

  togglePlayPause: async () => {
    const { currentTrackId, isPlaying, transcodeState } = get()
    if (transcodeState) return

    if (!currentTrackId) {
      const firstTrack = useLibraryStore.getState().tracks[0]
      if (firstTrack) {
        await get().playTrack(firstTrack)
      }
      return
    }

    if (isPlaying) {
      audioEngine.pause()
      return
    }

    const currentTrack = useLibraryStore
      .getState()
      .tracks.find((item) => item.id === currentTrackId)
    if (currentTrack && !currentTrack.file) {
      await get().playTrack(currentTrack)
      return
    }

    try {
      await audioEngine.play()
    } catch {
      set({
        errorMessage:
          'No se pudo reanudar la reproducción. Selecciona un archivo compatible.',
      })
    }
  },

  playNext: async () => {
    const { currentTrackId, queueIds } = get()
    const tracks = useLibraryStore.getState().tracks
    const sourceQueue = queueIds.length > 0 ? queueIds : tracks.map((t) => t.id)
    if (sourceQueue.length === 0) return

    const currentIndex = currentTrackId ? sourceQueue.indexOf(currentTrackId) : -1
    const nextId = sourceQueue[(currentIndex + 1) % sourceQueue.length]
    const nextTrack = tracks.find((track) => track.id === nextId)
    if (nextTrack) {
      await get().playTrack(nextTrack, sourceQueue)
    }
  },

  playPrevious: async () => {
    const { currentTrackId, currentTimeSec, queueIds } = get()
    // Comportamiento estándar de reproductor: tras 3 segundos reinicia la pista actual.
    if (currentTimeSec > 3) {
      audioEngine.seek(0)
      return
    }

    const tracks = useLibraryStore.getState().tracks
    const sourceQueue = queueIds.length > 0 ? queueIds : tracks.map((t) => t.id)
    if (sourceQueue.length === 0) return

    const currentIndex = currentTrackId ? sourceQueue.indexOf(currentTrackId) : 0
    const prevIndex = (currentIndex - 1 + sourceQueue.length) % sourceQueue.length
    const prevTrack = tracks.find((track) => track.id === sourceQueue[prevIndex])
    if (prevTrack) {
      await get().playTrack(prevTrack, sourceQueue)
    }
  },

  seek: (timeSec) => {
    audioEngine.seek(timeSec)
  },

  setVolume: (volume) => {
    audioEngine.setVolume(volume)
  },

  toggleMute: () => {
    audioEngine.toggleMute()
  },

  clearMessages: () => set({ errorMessage: null, noticeMessage: null }),
}))
