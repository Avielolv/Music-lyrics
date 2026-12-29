import {
  Disc3,
  Pause,
  Play,
  SkipBack,
  SkipForward,
  Volume2,
  VolumeX,
} from 'lucide-react'
import type { Track } from '../../types/audio'
import { formatDuration } from '../../utils/time'
import './PlayerBar.css'

interface PlayerBarProps {
  currentTrack: Track | null
  currentTimeSec: number
  durationSec: number
  isPlaying: boolean
  volume: number
  isMuted: boolean
  hasQueue: boolean
  onTogglePlayPause: () => void
  onPrevious: () => void
  onNext: () => void
  onSeek: (timeSec: number) => void
  onVolumeChange: (volume: number) => void
  onToggleMute: () => void
}

export function PlayerBar({
  currentTrack,
  currentTimeSec,
  durationSec,
  isPlaying,
  volume,
  isMuted,
  hasQueue,
  onTogglePlayPause,
  onPrevious,
  onNext,
  onSeek,
  onVolumeChange,
  onToggleMute,
}: PlayerBarProps) {
  const safeDuration = durationSec > 0 ? durationSec : 0
  const safeCurrent = Math.min(currentTimeSec, safeDuration || currentTimeSec)
  const effectiveVolume = isMuted ? 0 : volume
  const progressPercent = safeDuration > 0 ? (safeCurrent / safeDuration) * 100 : 0

  return (
    <div className="player-bar" role="region" aria-label="Controles de reproducción">
      <div className="player-bar__track">
        <span className="player-bar__art" aria-hidden="true">
          {currentTrack?.coverUrl ? (
            <img src={currentTrack.coverUrl} alt="" />
          ) : (
            <Disc3 size={22} />
          )}
        </span>
        <div className="player-bar__meta">
          <p className="player-bar__title">
            {currentTrack ? currentTrack.title : 'Sin reproducción activa'}
          </p>
          <p className="player-bar__artist">
            {currentTrack ? currentTrack.artist : 'Elige un archivo local'}
          </p>
        </div>
      </div>

      <div className="player-bar__center">
        <div className="player-bar__controls">
          <button
            type="button"
            id="btn-prev"
            className="icon-btn"
            aria-label="Canción anterior"
            disabled={!hasQueue}
            onClick={onPrevious}
          >
            <SkipBack size={20} />
          </button>

          <button
            type="button"
            id="btn-play-pause"
            className="icon-btn icon-btn--play"
            aria-label={isPlaying ? 'Pausar' : 'Reproducir'}
            disabled={!hasQueue}
            onClick={onTogglePlayPause}
          >
            {isPlaying ? <Pause size={22} /> : <Play size={22} style={{ marginLeft: 2 }} />}
          </button>

          <button
            type="button"
            id="btn-next"
            className="icon-btn"
            aria-label="Siguiente canción"
            disabled={!hasQueue}
            onClick={onNext}
          >
            <SkipForward size={20} />
          </button>
        </div>

        <div className="player-bar__progress">
          <span className="player-bar__time mono-nums">
            {formatDuration(safeCurrent)}
          </span>
          <input
            id="progress-slider"
            type="range"
            className="range-slider"
            aria-label="Progreso de reproducción"
            min={0}
            max={safeDuration || 100}
            step={0.1}
            value={safeCurrent}
            disabled={!currentTrack || safeDuration === 0}
            style={{
              background: `linear-gradient(to right, var(--accent) ${progressPercent}%, rgba(255,255,255,0.14) ${progressPercent}%)`,
            }}
            onChange={(event) => onSeek(Number(event.target.value))}
          />
          <span className="player-bar__time player-bar__time--end mono-nums">
            {formatDuration(safeDuration || null)}
          </span>
        </div>
      </div>

      <div className="player-bar__right">
        <button
          type="button"
          id="btn-mute"
          className="icon-btn"
          aria-label={isMuted || volume === 0 ? 'Activar sonido' : 'Silenciar'}
          onClick={onToggleMute}
        >
          {isMuted || volume === 0 ? <VolumeX size={19} /> : <Volume2 size={19} />}
        </button>
        <input
          id="volume-slider"
          type="range"
          className="range-slider player-bar__volume"
          aria-label="Volumen"
          min={0}
          max={1}
          step={0.01}
          value={effectiveVolume}
          style={{
            background: `linear-gradient(to right, var(--text-primary) ${effectiveVolume * 100}%, rgba(255,255,255,0.14) ${effectiveVolume * 100}%)`,
          }}
          onChange={(event) => onVolumeChange(Number(event.target.value))}
        />
      </div>
    </div>
  )
}
