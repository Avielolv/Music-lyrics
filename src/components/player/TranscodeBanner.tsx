import { Loader2, X } from 'lucide-react'
import type { ActiveTranscodeState } from '../../store/usePlayerStore'
import type { TranscodeProgress } from '../../services/audio/ffmpegAdapter'
import './TranscodeBanner.css'

const STAGE_LABELS: Record<TranscodeProgress['stage'], string> = {
  'loading-core': 'Cargando motor FFmpeg.wasm…',
  'writing-input': 'Preparando archivo local…',
  transcoding: 'Decodificando audio…',
  'reading-output': 'Finalizando reproducción…',
}

interface TranscodeBannerProps {
  state: ActiveTranscodeState
  onCancel: () => void
}

export function TranscodeBanner({ state, onCancel }: TranscodeBannerProps) {
  const percent = Math.max(0, Math.min(100, Math.round(state.ratio * 100)))
  const stageLabel = STAGE_LABELS[state.stage]

  return (
    <div
      className="transcode-banner"
      role="status"
      aria-live="polite"
      aria-label="Progreso de transcodificación"
    >
      <div className="transcode-banner__top">
        <div className="transcode-banner__info">
          <Loader2 size={16} className="transcode-banner__spinner" aria-hidden="true" />
          <div style={{ minWidth: 0 }}>
            <div className="transcode-banner__text">
              <strong>{state.trackTitle}</strong>
            </div>
            <div className="transcode-banner__stage">{stageLabel}</div>
          </div>
        </div>

        <div className="transcode-banner__right">
          <span className="transcode-banner__percent mono-nums">{percent}%</span>
          <button
            type="button"
            id="btn-cancel-transcode"
            className="transcode-banner__cancel"
            onClick={onCancel}
          >
            <X size={14} />
            <span>Cancelar</span>
          </button>
        </div>
      </div>

      <div
        className="transcode-banner__track"
        role="progressbar"
        aria-valuemin={0}
        aria-valuemax={100}
        aria-valuenow={percent}
      >
        <div className="transcode-banner__fill" style={{ width: `${percent}%` }} />
      </div>
    </div>
  )
}
