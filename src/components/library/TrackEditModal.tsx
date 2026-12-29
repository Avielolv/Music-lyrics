import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { X } from 'lucide-react'
import type { Track, TrackMetadataPatch } from '../../types/audio'
import './TrackEditModal.css'

interface TrackEditModalProps {
  track: Track
  onSave: (trackId: string, patch: TrackMetadataPatch) => void
  onClose: () => void
}

export function TrackEditModal({ track, onSave, onClose }: TrackEditModalProps) {
  const [title, setTitle] = useState(track.title)
  const [artist, setArtist] = useState(track.artist)
  const [album, setAlbum] = useState(track.album ?? '')

  useEffect(() => {
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        onClose()
      }
    }
    window.addEventListener('keydown', handleKeyDown)
    return () => window.removeEventListener('keydown', handleKeyDown)
  }, [onClose])

  const handleSubmit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!title.trim() || !artist.trim()) return
    onSave(track.id, {
      title: title.trim(),
      artist: artist.trim(),
      album: album.trim() || undefined,
    })
    onClose()
  }

  return (
    <div
      className="modal-backdrop"
      role="dialog"
      aria-modal="true"
      aria-labelledby="edit-track-heading"
      onClick={(event) => {
        if (event.target === event.currentTarget) {
          onClose()
        }
      }}
    >
      <div className="modal-card">
        <div className="modal-card__header">
          <div>
            <h2 id="edit-track-heading" className="modal-card__title">
              Editar metadatos
            </h2>
            <p className="modal-card__subtitle">
              Ajusta artista, título o álbum para mejorar las búsquedas de letras en
              LRCLIB.
            </p>
          </div>
          <button
            type="button"
            className="icon-btn"
            aria-label="Cerrar editor de metadatos"
            onClick={onClose}
          >
            <X size={18} />
          </button>
        </div>

        <form className="modal-form" onSubmit={handleSubmit}>
          <label className="modal-field">
            <span className="modal-field__label">Título</span>
            <input
              id="edit-track-title"
              type="text"
              className="modal-field__input"
              value={title}
              onChange={(event) => setTitle(event.target.value)}
              required
              autoFocus
            />
          </label>

          <label className="modal-field">
            <span className="modal-field__label">Artista</span>
            <input
              id="edit-track-artist"
              type="text"
              className="modal-field__input"
              value={artist}
              onChange={(event) => setArtist(event.target.value)}
              required
            />
          </label>

          <label className="modal-field">
            <span className="modal-field__label">Álbum (opcional)</span>
            <input
              id="edit-track-album"
              type="text"
              className="modal-field__input"
              placeholder="Ej. Dynamo"
              value={album}
              onChange={(event) => setAlbum(event.target.value)}
            />
          </label>

          <div className="modal-card__actions">
            <button type="button" className="btn btn--ghost" onClick={onClose}>
              Cancelar
            </button>
            <button
              type="submit"
              id="btn-save-track-metadata"
              className="btn btn--primary"
              disabled={!title.trim() || !artist.trim()}
            >
              Guardar cambios
            </button>
          </div>
        </form>
      </div>
    </div>
  )
}
