import { Disc3, Library, ListMusic, Mic2 } from 'lucide-react'
import type { AppView, Playlist } from '../../types/playlist'
import './Sidebar.css'

interface SidebarProps {
  activeView: AppView
  trackCount: number
  playlists: Playlist[]
  selectedPlaylistId: string | null
  onSelectView: (view: AppView) => void
  onSelectPlaylist: (playlistId: string) => void
}

export function Sidebar({
  activeView,
  trackCount,
  playlists,
  selectedPlaylistId,
  onSelectView,
  onSelectPlaylist,
}: SidebarProps) {
  return (
    <div className="sidebar">
      <div className="sidebar__brand">
        <span className="sidebar__logo" aria-hidden="true">
          <Disc3 size={22} />
        </span>
        <div>
          <p className="sidebar__title">AutoLyrics Web</p>
          <span className="sidebar__version">v1.2</span>
        </div>
      </div>

      <nav className="sidebar__section" aria-label="Secciones">
        <span className="sidebar__section-label" style={{ padding: '0 var(--space-2)' }}>
          Espacio
        </span>

        <button
          type="button"
          id="nav-library"
          className={`sidebar__nav-item ${activeView === 'library' ? 'sidebar__nav-item--active' : ''}`}
          aria-current={activeView === 'library' ? 'page' : undefined}
          onClick={() => onSelectView('library')}
        >
          <span className="sidebar__nav-main">
            <Library size={18} />
            <span>Biblioteca</span>
          </span>
          <span className="sidebar__count">{trackCount}</span>
        </button>

        <button
          type="button"
          id="nav-karaoke"
          className={`sidebar__nav-item ${activeView === 'karaoke' ? 'sidebar__nav-item--active' : ''}`}
          aria-current={activeView === 'karaoke' ? 'page' : undefined}
          onClick={() => onSelectView('karaoke')}
        >
          <span className="sidebar__nav-main">
            <Mic2 size={18} />
            <span>Karaoke</span>
          </span>
        </button>

        <button
          type="button"
          id="nav-playlists"
          className={`sidebar__nav-item ${activeView === 'playlists' && !selectedPlaylistId ? 'sidebar__nav-item--active' : ''}`}
          aria-current={activeView === 'playlists' && !selectedPlaylistId ? 'page' : undefined}
          onClick={() => onSelectView('playlists')}
        >
          <span className="sidebar__nav-main">
            <ListMusic size={18} />
            <span>Listas</span>
          </span>
          <span className="sidebar__count">{playlists.length}</span>
        </button>
      </nav>

      {playlists.length > 0 && (
        <div className="sidebar__section">
          <div className="sidebar__section-header">
            <span className="sidebar__section-label">Tus listas</span>
          </div>
          {playlists.map((playlist) => {
            const isSelected =
              activeView === 'playlists' && selectedPlaylistId === playlist.id
            return (
              <button
                key={playlist.id}
                type="button"
                className={`sidebar__nav-item ${isSelected ? 'sidebar__nav-item--active' : ''}`}
                onClick={() => onSelectPlaylist(playlist.id)}
              >
                <span className="sidebar__nav-main">
                  <ListMusic size={16} />
                  <span className="sidebar__nav-text">{playlist.name}</span>
                </span>
                <span className="sidebar__count">{playlist.trackIds.length}</span>
              </button>
            )
          })}
        </div>
      )}

      <div className="sidebar__footer">
        <strong>Audio 100% local</strong>
        Los archivos permanecen en tu dispositivo y se reproducen bajo demanda sin
        subirse a ningún servidor.
      </div>
    </div>
  )
}
