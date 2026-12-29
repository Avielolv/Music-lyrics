import { useEffect, useMemo } from 'react'
import { KaraokeView } from './components/karaoke/KaraokeView'
import { AppShell } from './components/layout/AppShell'
import { LibraryView } from './components/library/LibraryView'
import { PlayerBar } from './components/player/PlayerBar'
import { TranscodeBanner } from './components/player/TranscodeBanner'
import { PlaylistsView } from './components/playlists/PlaylistsView'
import { Sidebar } from './components/sidebar/Sidebar'
import { useKeyboardShortcuts } from './hooks/useKeyboardShortcuts'
import {
  bindMediaSessionHandlers,
  updateMediaSessionState,
} from './services/audio/mediaSession'
import { useLibraryStore } from './store/useLibraryStore'
import { useLyricsStore } from './store/useLyricsStore'
import { usePlayerStore } from './store/usePlayerStore'
import type { TrackMetadataPatch } from './types/audio'

export default function App() {
  const tracks = useLibraryStore((state) => state.tracks)
  const playlists = useLibraryStore((state) => state.playlists)
  const activeView = useLibraryStore((state) => state.activeView)
  const selectedPlaylistId = useLibraryStore((state) => state.selectedPlaylistId)
  const isReadingMetadata = useLibraryStore((state) => state.isReadingMetadata)
  const isLibraryHydrated = useLibraryStore((state) => state.isHydrated)
  const hydrateLibrary = useLibraryStore((state) => state.hydrate)
  const addFiles = useLibraryStore((state) => state.addFiles)
  const addEntries = useLibraryStore((state) => state.addEntries)
  const removeTrack = useLibraryStore((state) => state.removeTrack)
  const updateTrackMetadata = useLibraryStore((state) => state.updateTrackMetadata)
  const createPlaylist = useLibraryStore((state) => state.createPlaylist)
  const deletePlaylist = useLibraryStore((state) => state.deletePlaylist)
  const addTrackToPlaylist = useLibraryStore((state) => state.addTrackToPlaylist)
  const removeTrackFromPlaylist = useLibraryStore((state) => state.removeTrackFromPlaylist)
  const setActiveView = useLibraryStore((state) => state.setActiveView)
  const selectPlaylist = useLibraryStore((state) => state.selectPlaylist)

  const currentTrackId = usePlayerStore((state) => state.currentTrackId)
  const currentTimeSec = usePlayerStore((state) => state.currentTimeSec)
  const durationSec = usePlayerStore((state) => state.durationSec)
  const isPlaying = usePlayerStore((state) => state.isPlaying)
  const volume = usePlayerStore((state) => state.volume)
  const isMuted = usePlayerStore((state) => state.isMuted)
  const errorMessage = usePlayerStore((state) => state.errorMessage)
  const noticeMessage = usePlayerStore((state) => state.noticeMessage)
  const transcodeState = usePlayerStore((state) => state.transcodeState)
  const bindEngine = usePlayerStore((state) => state.bindEngine)
  const playTrack = usePlayerStore((state) => state.playTrack)
  const cancelTranscode = usePlayerStore((state) => state.cancelTranscode)
  const handleTrackRemoved = usePlayerStore((state) => state.handleTrackRemoved)
  const togglePlayPause = usePlayerStore((state) => state.togglePlayPause)
  const playNext = usePlayerStore((state) => state.playNext)
  const playPrevious = usePlayerStore((state) => state.playPrevious)
  const seek = usePlayerStore((state) => state.seek)
  const setVolume = usePlayerStore((state) => state.setVolume)
  const toggleMute = usePlayerStore((state) => state.toggleMute)
  const clearMessages = usePlayerStore((state) => state.clearMessages)

  const documentsByTrackId = useLyricsStore((state) => state.documentsByTrackId)
  const statusByTrackId = useLyricsStore((state) => state.statusByTrackId)
  const errorByTrackId = useLyricsStore((state) => state.errorByTrackId)
  const offsetByTrackId = useLyricsStore((state) => state.offsetByTrackId)
  const autoScrollEnabled = useLyricsStore((state) => state.autoScrollEnabled)
  const hydrateLyrics = useLyricsStore((state) => state.hydrate)
  const fetchLyricsForTrack = useLyricsStore((state) => state.fetchLyricsForTrack)
  const invalidateTrackLyrics = useLyricsStore((state) => state.invalidateTrackLyrics)
  const adjustOffset = useLyricsStore((state) => state.adjustOffset)
  const resetOffset = useLyricsStore((state) => state.resetOffset)
  const setAutoScrollEnabled = useLyricsStore((state) => state.setAutoScrollEnabled)
  const removeTrackLyricsData = useLyricsStore((state) => state.removeTrackData)

  const currentTrack = tracks.find((track) => track.id === currentTrackId) ?? null
  const currentLyrics = currentTrackId ? (documentsByTrackId[currentTrackId] ?? null) : null
  const currentLyricsStatus = currentTrackId
    ? (statusByTrackId[currentTrackId] ?? 'idle')
    : 'idle'
  const currentLyricsError = currentTrackId ? (errorByTrackId[currentTrackId] ?? null) : null
  const currentOffsetMs = currentTrackId ? (offsetByTrackId[currentTrackId] ?? 0) : 0

  useEffect(() => {
    const unbind = bindEngine()
    void hydrateLibrary()
    void hydrateLyrics()
    return unbind
  }, [bindEngine, hydrateLibrary, hydrateLyrics])

  // Búsqueda automática de letras en LRCLIB al cambiar de canción (respeta caché de IndexedDB).
  useEffect(() => {
    if (!isLibraryHydrated || !currentTrackId) return
    const track = useLibraryStore
      .getState()
      .tracks.find((item) => item.id === currentTrackId)
    if (!track) return
    void fetchLyricsForTrack(track)
  }, [isLibraryHydrated, currentTrackId, fetchLyricsForTrack])

  // Sincronización con Media Session API (controles en pantalla bloqueada y SO).
  useEffect(() => {
    return bindMediaSessionHandlers({
      onPlay: () => {
        if (!usePlayerStore.getState().isPlaying) {
          void togglePlayPause()
        }
      },
      onPause: () => {
        if (usePlayerStore.getState().isPlaying) {
          void togglePlayPause()
        }
      },
      onPreviousTrack: () => void playPrevious(),
      onNextTrack: () => void playNext(),
      onSeekTo: (timeSec) => seek(timeSec),
      onSeekBy: (deltaSec) => seek(usePlayerStore.getState().currentTimeSec + deltaSec),
    })
  }, [togglePlayPause, playPrevious, playNext, seek])

  useEffect(() => {
    updateMediaSessionState({
      track: currentTrack,
      isPlaying,
      currentTimeSec,
      durationSec,
    })
  }, [currentTrack, isPlaying, currentTimeSec, durationSec])

  const shortcutHandlers = useMemo(
    () => ({
      onTogglePlayPause: () => void togglePlayPause(),
      onSeekBy: (deltaSec: number) =>
        seek(usePlayerStore.getState().currentTimeSec + deltaSec),
      onVolumeBy: (delta: number) => setVolume(usePlayerStore.getState().volume + delta),
      onToggleMute: () => toggleMute(),
      onPreviousTrack: () => void playPrevious(),
      onNextTrack: () => void playNext(),
      onToggleKaraoke: () => {
        const currentView = useLibraryStore.getState().activeView
        setActiveView(currentView === 'karaoke' ? 'library' : 'karaoke')
      },
      onAdjustOffset: (deltaMs: number) => {
        const trackId = usePlayerStore.getState().currentTrackId
        if (trackId) adjustOffset(trackId, deltaMs)
      },
    }),
    [togglePlayPause, seek, setVolume, toggleMute, playPrevious, playNext, setActiveView, adjustOffset],
  )
  useKeyboardShortcuts(shortcutHandlers)

  const handleRemoveTrack = (trackId: string) => {
    handleTrackRemoved(trackId)
    removeTrackLyricsData(trackId)
    removeTrack(trackId)
  }

  const handleUpdateTrackMetadata = (trackId: string, patch: TrackMetadataPatch) => {
    updateTrackMetadata(trackId, patch)
    invalidateTrackLyrics(trackId)
    if (trackId === currentTrackId) {
      const updated = useLibraryStore.getState().tracks.find((item) => item.id === trackId)
      if (updated) {
        void fetchLyricsForTrack(updated, { force: true })
      }
    }
  }

  return (
    <AppShell
      activeView={activeView}
      onSelectView={(view) => {
        if (view === 'playlists') {
          selectPlaylist(null)
        }
        setActiveView(view)
      }}
      errorMessage={errorMessage}
      noticeMessage={noticeMessage}
      statusBanner={
        transcodeState ? (
          <TranscodeBanner state={transcodeState} onCancel={cancelTranscode} />
        ) : undefined
      }
      onDismissMessage={clearMessages}
      sidebar={
        <Sidebar
          activeView={activeView}
          trackCount={tracks.length}
          playlists={playlists}
          selectedPlaylistId={selectedPlaylistId}
          onSelectView={(view) => {
            if (view === 'playlists') {
              selectPlaylist(null)
            }
            setActiveView(view)
          }}
          onSelectPlaylist={(playlistId) => {
            selectPlaylist(playlistId)
            setActiveView('playlists')
          }}
        />
      }
      player={
        <PlayerBar
          currentTrack={currentTrack}
          currentTimeSec={currentTimeSec}
          durationSec={durationSec}
          isPlaying={isPlaying}
          volume={volume}
          isMuted={isMuted}
          hasQueue={tracks.length > 0}
          onTogglePlayPause={() => void togglePlayPause()}
          onPrevious={() => void playPrevious()}
          onNext={() => void playNext()}
          onSeek={seek}
          onVolumeChange={setVolume}
          onToggleMute={toggleMute}
        />
      }
    >
      {activeView === 'library' && (
        <LibraryView
          tracks={tracks}
          currentTrackId={currentTrackId}
          isPlaying={isPlaying}
          isReadingMetadata={isReadingMetadata}
          onAddFiles={(files) => addFiles(files)}
          onAddEntries={(entries) => addEntries(entries)}
          onPlayTrack={(track) => void playTrack(track)}
          onTogglePlayPause={() => void togglePlayPause()}
          onRemoveTrack={handleRemoveTrack}
          onUpdateTrackMetadata={handleUpdateTrackMetadata}
        />
      )}

      {activeView === 'karaoke' && (
        <KaraokeView
          currentTrack={currentTrack}
          lyrics={currentLyrics}
          lyricsStatus={currentLyricsStatus}
          lyricsError={currentLyricsError}
          currentTimeSec={currentTimeSec}
          syncOffsetMs={currentOffsetMs}
          autoScrollEnabled={autoScrollEnabled}
          onAdjustOffset={(deltaMs) => {
            if (currentTrackId) adjustOffset(currentTrackId, deltaMs)
          }}
          onResetOffset={() => {
            if (currentTrackId) resetOffset(currentTrackId)
          }}
          onToggleAutoScroll={() => setAutoScrollEnabled(!autoScrollEnabled)}
          onSeek={seek}
          onSearchLyrics={(artist, title) => {
            if (currentTrack) {
              void fetchLyricsForTrack(currentTrack, {
                force: true,
                customArtist: artist,
                customTitle: title,
                durationSec: currentTrack.durationSec ?? (durationSec > 0 ? durationSec : null),
              })
            }
          }}
          onRetryLyrics={() => {
            if (currentTrack) {
              void fetchLyricsForTrack(currentTrack, {
                force: true,
                durationSec: currentTrack.durationSec ?? (durationSec > 0 ? durationSec : null),
              })
            }
          }}
        />
      )}

      {activeView === 'playlists' && (
        <PlaylistsView
          playlists={playlists}
          tracks={tracks}
          selectedPlaylistId={selectedPlaylistId}
          onCreatePlaylist={createPlaylist}
          onDeletePlaylist={deletePlaylist}
          onSelectPlaylist={selectPlaylist}
          onAddTrackToPlaylist={addTrackToPlaylist}
          onRemoveTrackFromPlaylist={removeTrackFromPlaylist}
          onPlayTrack={(track, queueIds) => void playTrack(track, queueIds)}
        />
      )}
    </AppShell>
  )
}
