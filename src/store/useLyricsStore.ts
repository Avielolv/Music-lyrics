import { create } from 'zustand'
import { SYNC_OFFSET_MAX_MS, SYNC_OFFSET_MIN_MS } from '../constants/audioFormats'
import { lrclibClient } from '../services/lyrics/lrclibClient'
import { libraryStorage } from '../services/storage/indexedDbStorage'
import type { Track } from '../types/audio'
import type { LyricsDocument, LyricsFetchStatus } from '../types/lyrics'

let activeFetchController: AbortController | null = null
let activeFetchRequestId = 0

function abortActiveFetch(): void {
  if (activeFetchController) {
    activeFetchController.abort()
    activeFetchController = null
  }
}

function isAbortError(error: unknown): boolean {
  return error instanceof DOMException && error.name === 'AbortError'
}

function clampOffset(offsetMs: number): number {
  return Math.max(SYNC_OFFSET_MIN_MS, Math.min(SYNC_OFFSET_MAX_MS, offsetMs))
}

export interface FetchLyricsOptions {
  force?: boolean
  customArtist?: string
  customTitle?: string
  durationSec?: number | null
}

interface LyricsState {
  documentsByTrackId: Record<string, LyricsDocument>
  statusByTrackId: Record<string, LyricsFetchStatus>
  errorByTrackId: Record<string, string>
  offsetByTrackId: Record<string, number>
  autoScrollEnabled: boolean
  hydrate: () => Promise<void>
  fetchLyricsForTrack: (track: Track, options?: FetchLyricsOptions) => Promise<void>
  cancelActiveFetch: () => void
  invalidateTrackLyrics: (trackId: string) => void
  adjustOffset: (trackId: string, deltaMs: number) => void
  resetOffset: (trackId: string) => void
  setAutoScrollEnabled: (enabled: boolean) => void
  setLyricsDocument: (doc: LyricsDocument) => void
  removeTrackData: (trackId: string) => void
}

export const useLyricsStore = create<LyricsState>((set, get) => ({
  documentsByTrackId: {},
  statusByTrackId: {},
  errorByTrackId: {},
  offsetByTrackId: {},
  autoScrollEnabled: true,

  hydrate: async () => {
    try {
      const [docs, offsets] = await Promise.all([
        libraryStorage.loadAllLyrics(),
        libraryStorage.loadAllSyncOffsets(),
      ])

      const documentsByTrackId: Record<string, LyricsDocument> = {}
      const statusByTrackId: Record<string, LyricsFetchStatus> = {}

      for (const doc of docs) {
        documentsByTrackId[doc.trackId] = doc
        statusByTrackId[doc.trackId] = doc.kind === 'none' ? 'not_found' : 'found'
      }

      set((state) => ({
        documentsByTrackId: { ...documentsByTrackId, ...state.documentsByTrackId },
        statusByTrackId: { ...statusByTrackId, ...state.statusByTrackId },
        offsetByTrackId: { ...offsets, ...state.offsetByTrackId },
      }))
    } catch {
      // Mantiene estado en memoria si IndexedDB falla al hidratar.
    }
  },

  fetchLyricsForTrack: async (track, options = {}) => {
    const { force = false, customArtist, customTitle, durationSec } = options
    const cachedDoc = get().documentsByTrackId[track.id]
    const currentStatus = get().statusByTrackId[track.id]

    if (!force && (cachedDoc || currentStatus === 'found' || currentStatus === 'not_found')) {
      return
    }

    // Cancela cualquier búsqueda anterior en curso para evitar resultados obsoletos.
    const requestId = ++activeFetchRequestId
    abortActiveFetch()
    const controller = new AbortController()
    activeFetchController = controller

    set((state) => {
      const nextErrors = { ...state.errorByTrackId }
      delete nextErrors[track.id]
      return {
        statusByTrackId: {
          ...state.statusByTrackId,
          [track.id]: 'searching',
        },
        errorByTrackId: nextErrors,
      }
    })

    try {
      const result = await lrclibClient.fetchLyrics({
        trackId: track.id,
        artist: (customArtist ?? track.artist).trim(),
        title: (customTitle ?? track.title).trim(),
        album: customArtist || customTitle ? undefined : track.album,
        durationSec: durationSec ?? track.durationSec,
        signal: controller.signal,
      })

      if (requestId !== activeFetchRequestId) return
      activeFetchController = null

      const doc: LyricsDocument = result ?? {
        trackId: track.id,
        kind: 'none',
        source: 'lrclib',
        lines: [],
        plainText: '',
        embeddedOffsetMs: 0,
      }

      set((state) => ({
        documentsByTrackId: {
          ...state.documentsByTrackId,
          [track.id]: doc,
        },
        statusByTrackId: {
          ...state.statusByTrackId,
          [track.id]: doc.kind === 'none' ? 'not_found' : 'found',
        },
      }))

      void libraryStorage.saveLyrics(doc)
    } catch (error) {
      if (requestId !== activeFetchRequestId) return
      activeFetchController = null

      if (isAbortError(error)) {
        set((state) => ({
          statusByTrackId: {
            ...state.statusByTrackId,
            [track.id]: cachedDoc
              ? cachedDoc.kind === 'none'
                ? 'not_found'
                : 'found'
              : 'idle',
          },
        }))
        return
      }

      const message =
        error instanceof Error
          ? error.message
          : 'No se pudo consultar LRCLIB. Verifica tu conexión.'

      set((state) => ({
        statusByTrackId: {
          ...state.statusByTrackId,
          [track.id]: 'error',
        },
        errorByTrackId: {
          ...state.errorByTrackId,
          [track.id]: message,
        },
      }))
    }
  },

  cancelActiveFetch: () => {
    activeFetchRequestId += 1
    abortActiveFetch()
  },

  invalidateTrackLyrics: (trackId) => {
    set((state) => {
      const nextDocs = { ...state.documentsByTrackId }
      const nextStatus = { ...state.statusByTrackId }
      const nextErrors = { ...state.errorByTrackId }
      delete nextDocs[trackId]
      delete nextStatus[trackId]
      delete nextErrors[trackId]
      return {
        documentsByTrackId: nextDocs,
        statusByTrackId: nextStatus,
        errorByTrackId: nextErrors,
      }
    })
  },

  adjustOffset: (trackId, deltaMs) => {
    let nextOffset = 0
    set((state) => {
      const current = state.offsetByTrackId[trackId] ?? 0
      nextOffset = clampOffset(current + deltaMs)
      return {
        offsetByTrackId: {
          ...state.offsetByTrackId,
          [trackId]: nextOffset,
        },
      }
    })
    void libraryStorage.saveSyncOffset(trackId, nextOffset)
  },

  resetOffset: (trackId) => {
    set((state) => ({
      offsetByTrackId: {
        ...state.offsetByTrackId,
        [trackId]: 0,
      },
    }))
    void libraryStorage.saveSyncOffset(trackId, 0)
  },

  setAutoScrollEnabled: (enabled) => set({ autoScrollEnabled: enabled }),

  setLyricsDocument: (doc) => {
    set((state) => ({
      documentsByTrackId: {
        ...state.documentsByTrackId,
        [doc.trackId]: doc,
      },
      statusByTrackId: {
        ...state.statusByTrackId,
        [doc.trackId]: doc.kind === 'none' ? 'not_found' : 'found',
      },
    }))
    void libraryStorage.saveLyrics(doc)
  },

  removeTrackData: (trackId) => {
    set((state) => {
      const nextDocs = { ...state.documentsByTrackId }
      const nextStatus = { ...state.statusByTrackId }
      const nextErrors = { ...state.errorByTrackId }
      const nextOffsets = { ...state.offsetByTrackId }
      delete nextDocs[trackId]
      delete nextStatus[trackId]
      delete nextErrors[trackId]
      delete nextOffsets[trackId]
      return {
        documentsByTrackId: nextDocs,
        statusByTrackId: nextStatus,
        errorByTrackId: nextErrors,
        offsetByTrackId: nextOffsets,
      }
    })
  },
}))
