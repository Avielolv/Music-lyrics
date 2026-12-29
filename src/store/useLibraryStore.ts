import { create } from 'zustand'
import { resolveFileFromHandle } from '../services/audio/filePicker'
import type { PickedAudioEntry } from '../services/audio/filePicker'
import { detectAudioFormat } from '../services/audio/formatDetector'
import {
  createCoverObjectUrl,
  extractTrackMetadata,
  revokeCoverObjectUrl,
} from '../services/metadata/metadataExtractor'
import { libraryStorage } from '../services/storage/indexedDbStorage'
import type { PersistedTrackRecord } from '../services/storage/libraryStorage'
import type { Track, TrackMetadataPatch } from '../types/audio'
import type { AppView, Playlist } from '../types/playlist'
import { parseTrackFromFileName } from '../utils/filenameParser'

function buildTrackId(file: File): string {
  return `${file.name}::${file.size}::${file.lastModified}`
}

function createId(prefix: string): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return `${prefix}-${crypto.randomUUID()}`
  }
  return `${prefix}-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`
}

/** Mantiene los Blobs de portada fuera del estado reactivo de UI para no re-renderizar innecesariamente. */
const coverBlobCache = new Map<string, Blob>()
/** Evita que una extracción de metadatos lenta sobrescriba ediciones manuales recientes. */
const manuallyEditedIds = new Set<string>()

function toPersistedRecord(track: Track): PersistedTrackRecord {
  return {
    id: track.id,
    fileName: track.fileName,
    fileSize: track.fileSize,
    lastModified: track.lastModified,
    title: track.title,
    artist: track.artist,
    album: track.album,
    coverBlob: coverBlobCache.get(track.id),
    durationSec: track.durationSec,
    format: track.format,
    metadataLoaded: track.metadataLoaded,
    fileHandle: track.fileHandle,
    addedAt: track.addedAt,
    updatedAt: Date.now(),
  }
}

interface LibraryState {
  tracks: Track[]
  playlists: Playlist[]
  activeView: AppView
  selectedPlaylistId: string | null
  isHydrated: boolean
  isReadingMetadata: boolean
  hydrate: () => Promise<void>
  addFiles: (files: FileList | File[]) => Track[]
  addEntries: (entries: PickedAudioEntry[]) => Track[]
  relinkTrackFile: (trackId: string, file: File, fileHandle?: Track['fileHandle']) => void
  relinkTrackFromHandle: (trackId: string) => Promise<File | null>
  removeTrack: (trackId: string) => void
  updateTrackDuration: (trackId: string, durationSec: number) => void
  updateTrackMetadata: (trackId: string, patch: TrackMetadataPatch) => void
  setTrackStatus: (trackId: string, status: Track['status'], errorMessage?: string) => void
  createPlaylist: (name: string) => Playlist | null
  deletePlaylist: (playlistId: string) => void
  addTrackToPlaylist: (playlistId: string, trackId: string) => void
  removeTrackFromPlaylist: (playlistId: string, trackId: string) => void
  setActiveView: (view: AppView) => void
  selectPlaylist: (playlistId: string | null) => void
}

async function enrichTracksMetadata(
  entries: Array<{ id: string; file: File }>,
  get: () => LibraryState,
  set: (partial: Partial<LibraryState> | ((state: LibraryState) => Partial<LibraryState>)) => void,
): Promise<void> {
  if (entries.length === 0) return
  set({ isReadingMetadata: true })

  try {
    for (const { id, file } of entries) {
      const current = get().tracks.find((track) => track.id === id)
      if (!current) continue

      const extracted = await extractTrackMetadata(file, {
        title: current.title,
        artist: current.artist,
      })

      // La pista pudo haber sido eliminada mientras se leían sus tags.
      const latest = get().tracks.find((track) => track.id === id)
      if (!latest) continue

      let nextCoverUrl = latest.coverUrl
      if (extracted.coverBlob) {
        if (latest.coverUrl) {
          revokeCoverObjectUrl(latest.coverUrl)
        }
        coverBlobCache.set(id, extracted.coverBlob)
        nextCoverUrl = createCoverObjectUrl(extracted.coverBlob)
      }

      const keepManual = manuallyEditedIds.has(id)
      const updatedTrack: Track = {
        ...latest,
        title: keepManual ? latest.title : extracted.title,
        artist: keepManual ? latest.artist : extracted.artist,
        album: keepManual ? latest.album : (extracted.album ?? latest.album),
        durationSec: extracted.durationSec ?? latest.durationSec,
        coverUrl: nextCoverUrl,
        metadataLoaded: true,
      }

      set((state) => ({
        tracks: state.tracks.map((track) => (track.id === id ? updatedTrack : track)),
      }))

      void libraryStorage.saveTrack(toPersistedRecord(updatedTrack))
    }
  } finally {
    set({ isReadingMetadata: false })
  }
}

export const useLibraryStore = create<LibraryState>((set, get) => ({
  tracks: [],
  playlists: [],
  activeView: 'library',
  selectedPlaylistId: null,
  isHydrated: false,
  isReadingMetadata: false,

  hydrate: async () => {
    try {
      const [persistedTracks, persistedPlaylists] = await Promise.all([
        libraryStorage.loadTracks(),
        libraryStorage.loadPlaylists(),
      ])

      const restoredTracks: Track[] = []
      for (const record of persistedTracks) {
        let resolvedFile: File | null = null
        if (record.fileHandle) {
          resolvedFile = await resolveFileFromHandle(record.fileHandle, false)
        }

        let coverUrl: string | undefined
        if (record.coverBlob) {
          coverBlobCache.set(record.id, record.coverBlob)
          coverUrl = createCoverObjectUrl(record.coverBlob)
        }

        restoredTracks.push({
          id: record.id,
          file: resolvedFile,
          fileHandle: record.fileHandle,
          fileName: record.fileName,
          fileSize: record.fileSize,
          lastModified: record.lastModified,
          title: record.title,
          artist: record.artist,
          album: record.album,
          coverUrl,
          durationSec: record.durationSec,
          format: record.format,
          status: record.format.strategy === 'unsupported' ? 'error' : 'idle',
          metadataLoaded: record.metadataLoaded,
          needsRelink: resolvedFile === null,
          addedAt: record.addedAt,
        })
      }

      set((state) => {
        // Conserva pistas añadidas durante el arranque antes de terminar hydrate.
        const restoredIds = new Set(restoredTracks.map((t) => t.id))
        const existingNewer = state.tracks.filter((t) => !restoredIds.has(t.id))
        return {
          tracks: [...restoredTracks, ...existingNewer],
          playlists:
            state.playlists.length > 0 ? state.playlists : persistedPlaylists,
          isHydrated: true,
        }
      })
    } catch {
      set({ isHydrated: true })
    }
  },

  addFiles: (input) => {
    const entries: PickedAudioEntry[] = Array.from(input).map((file) => ({ file }))
    return get().addEntries(entries)
  },

  addEntries: (entries) => {
    const currentTracks = get().tracks
    const byId = new Map(currentTracks.map((track) => [track.id, track]))
    const added: Track[] = []
    const relinked: Track[] = []
    const toEnrich: Array<{ id: string; file: File }> = []

    for (const { file, handle } of entries) {
      const id = buildTrackId(file)
      const existing = byId.get(id)

      if (existing) {
        if (existing.needsRelink || existing.file === null || (handle && !existing.fileHandle)) {
          const updated: Track = {
            ...existing,
            file,
            fileHandle: handle ?? existing.fileHandle,
            needsRelink: false,
          }
          byId.set(id, updated)
          relinked.push(updated)
          if (!existing.metadataLoaded) {
            toEnrich.push({ id, file })
          }
        }
        continue
      }

      const identity = parseTrackFromFileName(file.name)
      const format = detectAudioFormat(file)

      const newTrack: Track = {
        id,
        file,
        fileHandle: handle,
        fileName: file.name,
        fileSize: file.size,
        lastModified: file.lastModified,
        title: identity.title,
        artist: identity.artist,
        durationSec: null,
        format,
        status: format.strategy === 'unsupported' ? 'error' : 'idle',
        metadataLoaded: false,
        needsRelink: false,
        errorMessage:
          format.strategy === 'unsupported'
            ? 'Formato no reconocido por el navegador ni por el catálogo de FFmpeg.'
            : undefined,
        addedAt: Date.now(),
      }

      byId.set(id, newTrack)
      added.push(newTrack)
      if (format.strategy !== 'unsupported') {
        toEnrich.push({ id, file })
      }
    }

    if (added.length > 0 || relinked.length > 0) {
      const nextTracks = Array.from(byId.values())
      set({ tracks: nextTracks })
      void libraryStorage.saveTracks(
        [...added, ...relinked].map((track) => toPersistedRecord(track)),
      )
    }

    if (toEnrich.length > 0) {
      void enrichTracksMetadata(toEnrich, get, set)
    }

    return added
  },

  relinkTrackFile: (trackId, file, fileHandle) => {
    const existing = get().tracks.find((track) => track.id === trackId)
    if (!existing) return

    const updated: Track = {
      ...existing,
      file,
      fileHandle: fileHandle ?? existing.fileHandle,
      needsRelink: false,
    }

    set((state) => ({
      tracks: state.tracks.map((track) => (track.id === trackId ? updated : track)),
    }))
    void libraryStorage.saveTrack(toPersistedRecord(updated))

    if (!updated.metadataLoaded) {
      void enrichTracksMetadata([{ id: trackId, file }], get, set)
    }
  },

  relinkTrackFromHandle: async (trackId) => {
    const existing = get().tracks.find((track) => track.id === trackId)
    if (!existing?.fileHandle) return null

    const file = await resolveFileFromHandle(existing.fileHandle, true)
    if (!file) return null

    get().relinkTrackFile(trackId, file, existing.fileHandle)
    return file
  },

  removeTrack: (trackId) => {
    const target = get().tracks.find((track) => track.id === trackId)
    if (target?.coverUrl) {
      revokeCoverObjectUrl(target.coverUrl)
    }
    coverBlobCache.delete(trackId)
    manuallyEditedIds.delete(trackId)

    let nextPlaylists: Playlist[] = []
    set((state) => {
      nextPlaylists = state.playlists.map((playlist) => ({
        ...playlist,
        trackIds: playlist.trackIds.filter((id) => id !== trackId),
      }))
      return {
        tracks: state.tracks.filter((track) => track.id !== trackId),
        playlists: nextPlaylists,
      }
    })

    void libraryStorage.deleteTrack(trackId)
    void libraryStorage.savePlaylists(nextPlaylists)
  },

  updateTrackDuration: (trackId, durationSec) => {
    if (!Number.isFinite(durationSec) || durationSec <= 0) return
    let updatedTrack: Track | null = null

    set((state) => ({
      tracks: state.tracks.map((track) => {
        if (track.id !== trackId) return track
        updatedTrack = { ...track, durationSec }
        return updatedTrack
      }),
    }))

    if (updatedTrack) {
      void libraryStorage.saveTrack(toPersistedRecord(updatedTrack))
    }
  },

  updateTrackMetadata: (trackId, patch) => {
    const title = patch.title.trim()
    const artist = patch.artist.trim()
    const album = patch.album?.trim() || undefined
    if (!title || !artist) return

    manuallyEditedIds.add(trackId)
    let updatedTrack: Track | null = null

    set((state) => ({
      tracks: state.tracks.map((track) => {
        if (track.id !== trackId) return track
        updatedTrack = { ...track, title, artist, album }
        return updatedTrack
      }),
    }))

    if (updatedTrack) {
      void libraryStorage.saveTrack(toPersistedRecord(updatedTrack))
    }
  },

  setTrackStatus: (trackId, status, errorMessage) => {
    set((state) => ({
      tracks: state.tracks.map((track) =>
        track.id === trackId ? { ...track, status, errorMessage } : track,
      ),
    }))
  },

  createPlaylist: (rawName) => {
    const name = rawName.trim()
    if (!name) return null
    const now = Date.now()
    const playlist: Playlist = {
      id: createId('pl'),
      name,
      trackIds: [],
      createdAt: now,
      updatedAt: now,
    }
    let nextPlaylists: Playlist[] = []
    set((state) => {
      nextPlaylists = [...state.playlists, playlist]
      return {
        playlists: nextPlaylists,
        selectedPlaylistId: playlist.id,
        activeView: 'playlists',
      }
    })
    void libraryStorage.savePlaylists(nextPlaylists)
    return playlist
  },

  deletePlaylist: (playlistId) => {
    let nextPlaylists: Playlist[] = []
    set((state) => {
      nextPlaylists = state.playlists.filter((playlist) => playlist.id !== playlistId)
      return {
        playlists: nextPlaylists,
        selectedPlaylistId:
          state.selectedPlaylistId === playlistId ? null : state.selectedPlaylistId,
      }
    })
    void libraryStorage.savePlaylists(nextPlaylists)
  },

  addTrackToPlaylist: (playlistId, trackId) => {
    let nextPlaylists: Playlist[] = []
    set((state) => {
      nextPlaylists = state.playlists.map((playlist) => {
        if (playlist.id !== playlistId || playlist.trackIds.includes(trackId)) {
          return playlist
        }
        return {
          ...playlist,
          trackIds: [...playlist.trackIds, trackId],
          updatedAt: Date.now(),
        }
      })
      return { playlists: nextPlaylists }
    })
    void libraryStorage.savePlaylists(nextPlaylists)
  },

  removeTrackFromPlaylist: (playlistId, trackId) => {
    let nextPlaylists: Playlist[] = []
    set((state) => {
      nextPlaylists = state.playlists.map((playlist) => {
        if (playlist.id !== playlistId) return playlist
        return {
          ...playlist,
          trackIds: playlist.trackIds.filter((id) => id !== trackId),
          updatedAt: Date.now(),
        }
      })
      return { playlists: nextPlaylists }
    })
    void libraryStorage.savePlaylists(nextPlaylists)
  },

  setActiveView: (view) => set({ activeView: view }),
  selectPlaylist: (playlistId) => set({ selectedPlaylistId: playlistId }),
}))

/** Limpia caches internos de portada/edición (útil en pruebas unitarias). */
export function resetLibraryInternalCaches(): void {
  coverBlobCache.clear()
  manuallyEditedIds.clear()
}
