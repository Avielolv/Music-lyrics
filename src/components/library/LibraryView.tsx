import { useRef, useState } from 'react'
import type { ChangeEvent, DragEvent } from 'react'
import {
  Disc3,
  FolderOpen,
  FolderTree,
  Link2,
  Music2,
  Pause,
  Pencil,
  Play,
  Trash2,
  Upload,
} from 'lucide-react'
import { AUDIO_FILE_ACCEPT } from '../../constants/audioFormats'
import { pickAudioFilesWithHandles } from '../../services/audio/filePicker'
import type { PickedAudioEntry } from '../../services/audio/filePicker'
import type { Track, TrackMetadataPatch } from '../../types/audio'
import { formatDuration, formatFileSize } from '../../utils/time'
import { TrackEditModal } from './TrackEditModal'
import './LibraryView.css'

interface LibraryViewProps {
  tracks: Track[]
  currentTrackId: string | null
  isPlaying: boolean
  isReadingMetadata: boolean
  onAddFiles: (files: FileList | File[]) => void
  onAddEntries: (entries: PickedAudioEntry[]) => void
  onPlayTrack: (track: Track) => void
  onTogglePlayPause: () => void
  onRemoveTrack: (trackId: string) => void
  onUpdateTrackMetadata: (trackId: string, patch: TrackMetadataPatch) => void
}

function getStrategyBadge(track: Track): { className: string; label: string } {
  if (track.format.strategy === 'native') {
    return { className: 'badge badge--native', label: `${track.format.label} · Nativo` }
  }
  if (track.format.strategy === 'ffmpeg') {
    return { className: 'badge badge--ffmpeg', label: `${track.format.label} · FFmpeg` }
  }
  return { className: 'badge badge--unsupported', label: track.format.label }
}

export function LibraryView({
  tracks,
  currentTrackId,
  isPlaying,
  isReadingMetadata,
  onAddFiles,
  onAddEntries,
  onPlayTrack,
  onTogglePlayPause,
  onRemoveTrack,
  onUpdateTrackMetadata,
}: LibraryViewProps) {
  const inputRef = useRef<HTMLInputElement | null>(null)
  const folderInputRef = useRef<HTMLInputElement | null>(null)
  const [isDragging, setIsDragging] = useState(false)
  const [editingTrackId, setEditingTrackId] = useState<string | null>(null)

  const editingTrack = editingTrackId
    ? (tracks.find((track) => track.id === editingTrackId) ?? null)
    : null

  const handleOpenPicker = async () => {
    const result = await pickAudioFilesWithHandles()
    if (result === 'cancelled') return
    if (result && result.length > 0) {
      onAddEntries(result)
      return
    }
    inputRef.current?.click()
  }

  const handleFolderChange = (event: ChangeEvent<HTMLInputElement>) => {
    if (event.target.files && event.target.files.length > 0) {
      const audioFiles = Array.from(event.target.files).filter(
        (file) =>
          file.type.startsWith("audio/") ||
          /\.(mp3|wav|flac|aac|m4a|mp4|ogg|oga|opus|weba|webm|aiff|aif|wma|alac|caf|ape|wv)$/i.test(
            file.name,
          ),
      )
      if (audioFiles.length > 0) {
        onAddFiles(audioFiles)
      }
    }
    event.target.value = ""
  }

  const handleFileChange = (event: ChangeEvent<HTMLInputElement>) => {
    if (event.target.files && event.target.files.length > 0) {
      onAddFiles(event.target.files)
    }
    event.target.value = ''
  }

  const handleDragOver = (event: DragEvent<HTMLDivElement>) => {
    event.preventDefault()
    setIsDragging(true)
  }

  const handleDragLeave = () => {
    setIsDragging(false)
  }

  const handleDrop = (event: DragEvent<HTMLDivElement>) => {
    event.preventDefault()
    setIsDragging(false)
    if (event.dataTransfer.files && event.dataTransfer.files.length > 0) {
      onAddFiles(event.dataTransfer.files)
    }
  }

  return (
    <section className="library" aria-labelledby="library-heading">
      <header className="library__header">
        <div>
          <h1 id="library-heading" className="library__title">
            Biblioteca local
          </h1>
          <p className="library__subtitle">
            {tracks.length === 0
              ? 'Selecciona archivos desde tu dispositivo para empezar a reproducir.'
              : `${tracks.length} ${tracks.length === 1 ? 'canción guardada' : 'canciones guardadas'} localmente en IndexedDB.`}
            {isReadingMetadata ? ' · Leyendo etiquetas…' : ''}
          </p>
        </div>

        <div style={{ display: "flex", flexWrap: "wrap", gap: "var(--space-2)" }}>
          <button
            type="button"
            id="btn-add-folder"
            className="btn btn--ghost"
            onClick={() => folderInputRef.current?.click()}
          >
            <FolderTree size={18} />
            <span>Añadir carpeta</span>
          </button>

          <button
            type="button"
            id="btn-add-files"
            className="btn btn--primary"
            onClick={() => void handleOpenPicker()}
          >
            <FolderOpen size={18} />
            <span>Añadir música</span>
          </button>
        </div>

        <input
          ref={inputRef}
          id="audio-file-input"
          type="file"
          accept={AUDIO_FILE_ACCEPT}
          multiple
          className="sr-only"
          onChange={handleFileChange}
        />

        <input
          ref={folderInputRef}
          id="audio-folder-input"
          type="file"
          multiple
          className="sr-only"
          {...({ webkitdirectory: "", directory: "" } as Record<string, string>)}
          onChange={handleFolderChange}
        />
      </header>

      <div
        className={`dropzone ${isDragging ? 'dropzone--active' : ''}`}
        onDragOver={handleDragOver}
        onDragLeave={handleDragLeave}
        onDrop={handleDrop}
      >
        <span className="dropzone__icon" aria-hidden="true">
          {tracks.length === 0 ? <Music2 size={26} /> : <Upload size={24} />}
        </span>
        <h2 className="dropzone__title">
          {tracks.length === 0
            ? 'Arrastra tus canciones aquí'
            : 'Arrastra más archivos para añadirlos o re-vincularlos'}
        </h2>
        <p className="dropzone__hint">
          Compatible con MP3, WAV, FLAC, AAC, M4A, OGG, OPUS y más. Se extraen metadatos
          ID3/Vorbis/MP4 de forma incremental sin volcar el audio completo en RAM.
        </p>
      </div>

      {tracks.length > 0 && (
        <div className="track-list" role="region" aria-label="Lista de canciones">
          <div className="track-list__head" aria-hidden="true">
            <span />
            <span />
            <span>Título / Artista</span>
            <span>Formato</span>
            <span>Tamaño</span>
            <span style={{ textAlign: 'right' }}>Duración</span>
            <span />
          </div>

          {tracks.map((track) => {
            const isCurrent = track.id === currentTrackId
            const badge = getStrategyBadge(track)

            return (
              <div
                key={track.id}
                className={`track-row ${isCurrent ? 'track-row--active' : ''}`}
              >
                <button
                  type="button"
                  className="track-row__play"
                  aria-label={
                    isCurrent && isPlaying
                      ? `Pausar ${track.title}`
                      : `Reproducir ${track.title}`
                  }
                  onClick={() => {
                    if (isCurrent && !track.needsRelink) {
                      onTogglePlayPause()
                    } else {
                      onPlayTrack(track)
                    }
                  }}
                >
                  {isCurrent && isPlaying ? <Pause size={16} /> : <Play size={16} />}
                </button>

                <span className="track-row__cover" aria-hidden="true">
                  {track.coverUrl ? (
                    <img src={track.coverUrl} alt="" />
                  ) : (
                    <Disc3 size={18} />
                  )}
                </span>

                <button
                  type="button"
                  className="track-row__meta"
                  onClick={() => onPlayTrack(track)}
                >
                  <span className="track-row__title">{track.title}</span>
                  <span className="track-row__artist">
                    {track.album ? `${track.artist} · ${track.album}` : track.artist}
                  </span>
                </button>

                <div className="track-row__format">
                  <span className={badge.className}>{badge.label}</span>
                  {track.status === 'transcoding' && (
                    <span className="badge badge--ffmpeg">Decodificando…</span>
                  )}
                  {track.needsRelink && (
                    <span className="badge badge--info">
                      <Link2 size={12} />
                      Re-vincular
                    </span>
                  )}
                </div>

                <span className="track-row__size mono-nums">
                  {formatFileSize(track.fileSize)}
                </span>

                <span className="track-row__duration mono-nums">
                  {formatDuration(track.durationSec)}
                </span>

                <div className="track-row__actions">
                  <button
                    type="button"
                    className="track-row__action"
                    aria-label={`Editar metadatos de ${track.title}`}
                    onClick={() => setEditingTrackId(track.id)}
                  >
                    <Pencil size={15} />
                  </button>
                  <button
                    type="button"
                    className="track-row__remove"
                    aria-label={`Quitar ${track.title} de la biblioteca`}
                    onClick={() => onRemoveTrack(track.id)}
                  >
                    <Trash2 size={16} />
                  </button>
                </div>
              </div>
            )
          })}
        </div>
      )}

      {editingTrack && (
        <TrackEditModal
          track={editingTrack}
          onSave={onUpdateTrackMetadata}
          onClose={() => setEditingTrackId(null)}
        />
      )}
    </section>
  )
}
