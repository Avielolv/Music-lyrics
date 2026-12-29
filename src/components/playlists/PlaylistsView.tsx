import { useState } from 'react'
import type { FormEvent } from 'react'
import { ListMusic, Play, Plus, Trash2 } from 'lucide-react'
import type { Track } from '../../types/audio'
import type { Playlist } from '../../types/playlist'
import './PlaylistsView.css'

interface PlaylistsViewProps {
  playlists: Playlist[]
  tracks: Track[]
  selectedPlaylistId: string | null
  onCreatePlaylist: (name: string) => void
  onDeletePlaylist: (playlistId: string) => void
  onSelectPlaylist: (playlistId: string) => void
  onAddTrackToPlaylist: (playlistId: string, trackId: string) => void
  onRemoveTrackFromPlaylist: (playlistId: string, trackId: string) => void
  onPlayTrack: (track: Track, queueIds?: string[]) => void
}

export function PlaylistsView({
  playlists,
  tracks,
  selectedPlaylistId,
  onCreatePlaylist,
  onDeletePlaylist,
  onSelectPlaylist,
  onAddTrackToPlaylist,
  onRemoveTrackFromPlaylist,
  onPlayTrack,
}: PlaylistsViewProps) {
  const [name, setName] = useState('')
  const activePlaylist = playlists.find((item) => item.id === selectedPlaylistId) ?? null

  const handleSubmit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!name.trim()) return
    onCreatePlaylist(name)
    setName('')
  }

  return (
    <section className="playlists" aria-labelledby="playlists-heading">
      <header className="playlists__header">
        <div>
          <h1 id="playlists-heading" className="playlists__title">
            Listas de reproducción
          </h1>
          <p className="playlists__subtitle">
            Organiza tus canciones locales. Tus listas se guardan automáticamente en
            IndexedDB.
          </p>
        </div>
      </header>

      <form className="playlists__form" onSubmit={handleSubmit}>
        <label htmlFor="new-playlist-name" className="sr-only">
          Nombre de la nueva lista
        </label>
        <input
          id="new-playlist-name"
          type="text"
          className="playlists__input"
          placeholder="Nombre de la nueva lista (ej. Favoritas)"
          value={name}
          onChange={(event) => setName(event.target.value)}
        />
        <button type="submit" id="btn-create-playlist" className="btn btn--primary">
          <Plus size={18} />
          <span>Crear lista</span>
        </button>
      </form>

      {playlists.length === 0 ? (
        <div className="empty-state">
          <span className="empty-state__icon" aria-hidden="true">
            <ListMusic size={24} />
          </span>
          <h2 className="empty-state__title">Aún no tienes listas</h2>
          <p className="empty-state__description">
            Crea tu primera lista de reproducción para agrupar las canciones seleccionadas
            desde tu dispositivo.
          </p>
        </div>
      ) : (
        <div className="playlists__grid">
          {playlists.map((playlist) => {
            const isSelected = playlist.id === activePlaylist?.id
            return (
              <article
                key={playlist.id}
                className={`playlist-card ${isSelected ? 'playlist-card--selected' : ''}`}
              >
                <div className="playlist-card__top">
                  <div>
                    <h2 className="playlist-card__name">{playlist.name}</h2>
                    <span className="playlist-card__meta">
                      {playlist.trackIds.length}{' '}
                      {playlist.trackIds.length === 1 ? 'canción' : 'canciones'}
                    </span>
                  </div>
                  <button
                    type="button"
                    className="track-row__remove"
                    aria-label={`Eliminar lista ${playlist.name}`}
                    onClick={() => onDeletePlaylist(playlist.id)}
                  >
                    <Trash2 size={16} />
                  </button>
                </div>

                <button
                  type="button"
                  className="btn btn--ghost"
                  onClick={() => onSelectPlaylist(playlist.id)}
                >
                  {isSelected ? 'Lista seleccionada' : 'Ver canciones'}
                </button>
              </article>
            )
          })}
        </div>
      )}

      {activePlaylist && (
        <div className="playlist-detail">
          <h2 className="playlists__title" style={{ fontSize: 'var(--text-xl)' }}>
            {activePlaylist.name}
          </h2>

          {tracks.length === 0 ? (
            <p className="playlists__subtitle">
              Primero añade archivos de audio en la vista de Biblioteca.
            </p>
          ) : (
            tracks.map((track) => {
              const inList = activePlaylist.trackIds.includes(track.id)
              return (
                <div key={track.id} className="playlist-detail__row">
                  <div style={{ minWidth: 0 }}>
                    <div className="track-row__title">{track.title}</div>
                    <div className="track-row__artist">{track.artist}</div>
                  </div>
                  <div style={{ display: 'flex', gap: 'var(--space-2)' }}>
                    {inList && (
                      <button
                        type="button"
                        className="icon-btn"
                        aria-label={`Reproducir ${track.title}`}
                        onClick={() => onPlayTrack(track, activePlaylist.trackIds)}
                      >
                        <Play size={16} />
                      </button>
                    )}
                    <button
                      type="button"
                      className="btn btn--ghost"
                      onClick={() =>
                        inList
                          ? onRemoveTrackFromPlaylist(activePlaylist.id, track.id)
                          : onAddTrackToPlaylist(activePlaylist.id, track.id)
                      }
                    >
                      {inList ? 'Quitar' : 'Añadir'}
                    </button>
                  </div>
                </div>
              )
            })
          )}
        </div>
      )}
    </section>
  )
}
