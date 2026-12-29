import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import {
  LocateFixed,
  Loader2,
  Mic2,
  Music4,
  RefreshCw,
  RotateCcw,
  Search,
} from 'lucide-react'
import {
  SYNC_OFFSET_COARSE_STEP_MS,
  SYNC_OFFSET_STEP_MS,
} from '../../constants/audioFormats'
import { findActiveLyricIndex } from '../../services/lyrics/lrcParser'
import type { Track } from '../../types/audio'
import type { LyricsDocument, LyricsFetchStatus } from '../../types/lyrics'
import { formatSyncOffset } from '../../utils/time'
import './KaraokeView.css'

interface KaraokeViewProps {
  currentTrack: Track | null
  lyrics: LyricsDocument | null
  lyricsStatus: LyricsFetchStatus
  lyricsError: string | null
  currentTimeSec: number
  syncOffsetMs: number
  autoScrollEnabled: boolean
  onAdjustOffset: (deltaMs: number) => void
  onResetOffset: () => void
  onToggleAutoScroll: () => void
  onSeek: (timeSec: number) => void
  onSearchLyrics: (artist: string, title: string) => void
  onRetryLyrics: () => void
}

function LyricsSearchForm({
  initialArtist,
  initialTitle,
  isSearching,
  inline = false,
  onSubmit,
}: {
  initialArtist: string
  initialTitle: string
  isSearching: boolean
  inline?: boolean
  onSubmit: (artist: string, title: string) => void
}) {
  const [artist, setArtist] = useState(
    initialArtist === 'Artista desconocido' ? '' : initialArtist,
  )
  const [title, setTitle] = useState(initialTitle)

  const handleSubmit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!title.trim()) return
    onSubmit(artist.trim(), title.trim())
  }

  return (
    <form
      className={`lyrics-search-form ${inline ? 'lyrics-search-form--inline' : ''}`}
      onSubmit={handleSubmit}
      aria-label="Buscar letras manualmente en LRCLIB"
    >
      <input
        type="text"
        className="lyrics-search-form__input"
        aria-label="Artista para buscar letra"
        placeholder="Artista (opcional)"
        value={artist}
        onChange={(event) => setArtist(event.target.value)}
      />
      <input
        type="text"
        className="lyrics-search-form__input"
        aria-label="Título para buscar letra"
        placeholder="Título de la canción"
        value={title}
        onChange={(event) => setTitle(event.target.value)}
        required
      />
      <button
        type="submit"
        className="btn btn--primary"
        disabled={isSearching || !title.trim()}
      >
        <Search size={16} />
        <span>Buscar</span>
      </button>
    </form>
  )
}

function getLyricsBadge(lyrics: LyricsDocument | null): {
  className: string
  label: string
} | null {
  if (!lyrics) return null
  if (lyrics.kind === 'synced') {
    return { className: 'badge badge--native', label: 'Sincronizada · LRCLIB' }
  }
  if (lyrics.kind === 'plain') {
    return { className: 'badge badge--info', label: 'Texto plano · LRCLIB' }
  }
  if (lyrics.kind === 'instrumental') {
    return { className: 'badge badge--ffmpeg', label: 'Instrumental · LRCLIB' }
  }
  return null
}

export function KaraokeView({
  currentTrack,
  lyrics,
  lyricsStatus,
  lyricsError,
  currentTimeSec,
  syncOffsetMs,
  autoScrollEnabled,
  onAdjustOffset,
  onResetOffset,
  onToggleAutoScroll,
  onSeek,
  onSearchLyrics,
  onRetryLyrics,
}: KaraokeViewProps) {
  const activeLineRef = useRef<HTMLButtonElement | null>(null)
  const [searchOpenForTrackId, setSearchOpenForTrackId] = useState<string | null>(null)
  const [pausedScrollTrackId, setPausedScrollTrackId] = useState<string | null>(null)

  const showManualSearch = Boolean(currentTrack && searchOpenForTrackId === currentTrack.id)
  const isScrollPaused = Boolean(currentTrack && pausedScrollTrackId === currentTrack.id)
  const shouldAutoScroll = autoScrollEnabled && !isScrollPaused

  const activeIndex = useMemo(() => {
    if (!lyrics || lyrics.kind !== 'synced') return -1
    return findActiveLyricIndex(
      lyrics.lines,
      currentTimeSec * 1000,
      syncOffsetMs,
      lyrics.embeddedOffsetMs,
    )
  }, [lyrics, currentTimeSec, syncOffsetMs])

  const scrollActiveLineIntoView = useCallback(() => {
    const el = activeLineRef.current
    if (el && typeof el.scrollIntoView === 'function') {
      el.scrollIntoView({
        behavior: 'smooth',
        block: 'center',
      })
    }
  }, [])

  useEffect(() => {
    if (!shouldAutoScroll || activeIndex < 0) return
    scrollActiveLineIntoView()
  }, [activeIndex, shouldAutoScroll, scrollActiveLineIntoView])

  const handleUserScrollIntent = () => {
    if (!currentTrack || lyrics?.kind !== 'synced' || !autoScrollEnabled) return
    if (pausedScrollTrackId !== currentTrack.id) {
      setPausedScrollTrackId(currentTrack.id)
    }
  }

  const handleResumeAutoScroll = () => {
    setPausedScrollTrackId(null)
    scrollActiveLineIntoView()
  }

  if (!currentTrack) {
    return (
      <section className="karaoke" aria-labelledby="karaoke-heading">
        <h1 id="karaoke-heading" className="sr-only">
          Modo Karaoke
        </h1>
        <div className="karaoke__stage">
          <div className="empty-state">
            <span className="empty-state__icon" aria-hidden="true">
              <Mic2 size={26} />
            </span>
            <h2 className="empty-state__title">Modo Karaoke listo</h2>
            <p className="empty-state__description">
              Selecciona y reproduce una canción de tu biblioteca local para buscar letras
              en LRCLIB automáticamente y ajustar el desfase en tiempo real.
            </p>
          </div>
        </div>
      </section>
    )
  }

  const badge = getLyricsBadge(lyrics)
  const isSearching = lyricsStatus === 'searching'
  const isSynced = !isSearching && lyrics?.kind === 'synced'

  return (
    <section className="karaoke" aria-labelledby="karaoke-heading">
      <header className="karaoke__header">
        <div className="karaoke__identity">
          {currentTrack.coverUrl && (
            <img src={currentTrack.coverUrl} alt="" className="karaoke__cover" />
          )}
          <div>
            <div className="karaoke__title-row">
              <h1 id="karaoke-heading" className="karaoke__title">
                {currentTrack.title}
              </h1>
              {badge && <span className={badge.className}>{badge.label}</span>}
            </div>
            <p className="karaoke__artist">
              {currentTrack.album
                ? `${currentTrack.artist} · ${currentTrack.album}`
                : currentTrack.artist}
            </p>
          </div>
        </div>

        <div className="karaoke__toolbar">
          {lyrics?.kind === 'synced' && (
            <button
              type="button"
              id="btn-toggle-autoscroll"
              className="btn btn--ghost"
              aria-pressed={autoScrollEnabled}
              onClick={() => {
                setPausedScrollTrackId(null)
                onToggleAutoScroll()
              }}
            >
              <LocateFixed size={15} />
              <span>{autoScrollEnabled ? 'Auto-scroll' : 'Scroll manual'}</span>
            </button>
          )}

          <button
            type="button"
            id="btn-toggle-lyrics-search"
            className="btn btn--ghost"
            onClick={() =>
              setSearchOpenForTrackId((prev) =>
                prev === currentTrack.id ? null : currentTrack.id,
              )
            }
          >
            <Search size={15} />
            <span>{showManualSearch ? 'Ocultar búsqueda' : 'Buscar letra'}</span>
          </button>

          <div
            className="sync-controls"
            role="group"
            aria-label="Ajuste manual de sincronización"
          >
            <button
              type="button"
              className="sync-controls__btn"
              aria-label="Retrasar letra 500 milisegundos"
              onClick={() => onAdjustOffset(-SYNC_OFFSET_COARSE_STEP_MS)}
            >
              -500
            </button>
            <button
              type="button"
              className="sync-controls__btn"
              aria-label="Retrasar letra 100 milisegundos"
              onClick={() => onAdjustOffset(-SYNC_OFFSET_STEP_MS)}
            >
              -100
            </button>
            <span className="sync-controls__value mono-nums" aria-live="polite">
              {formatSyncOffset(syncOffsetMs)}
            </span>
            <button
              type="button"
              className="sync-controls__btn"
              aria-label="Adelantar letra 100 milisegundos"
              onClick={() => onAdjustOffset(SYNC_OFFSET_STEP_MS)}
            >
              +100
            </button>
            <button
              type="button"
              className="sync-controls__btn"
              aria-label="Adelantar letra 500 milisegundos"
              onClick={() => onAdjustOffset(SYNC_OFFSET_COARSE_STEP_MS)}
            >
              +500
            </button>
            <button
              type="button"
              className="sync-controls__btn"
              aria-label="Restablecer sincronización"
              disabled={syncOffsetMs === 0}
              onClick={onResetOffset}
            >
              <RotateCcw size={14} />
            </button>
          </div>
        </div>
      </header>

      {showManualSearch && (
        <LyricsSearchForm
          key={`inline-${currentTrack.id}-${currentTrack.artist}-${currentTrack.title}`}
          initialArtist={currentTrack.artist}
          initialTitle={currentTrack.title}
          isSearching={isSearching}
          inline
          onSubmit={(artist, title) => {
            onSearchLyrics(artist, title)
            setSearchOpenForTrackId(null)
          }}
        />
      )}

      <div className="karaoke__stage-wrap">
        <div
          className={`karaoke__stage ${isSynced ? 'karaoke__stage--synced' : ''}`}
          onWheel={handleUserScrollIntent}
          onTouchMove={handleUserScrollIntent}
        >
          {isSearching && (
            <div className="empty-state" role="status" aria-live="polite">
              <span className="empty-state__icon" aria-hidden="true">
                <Loader2 size={24} className="karaoke__spinner" />
              </span>
              <h2 className="empty-state__title">Buscando letras en LRCLIB…</h2>
              <p className="empty-state__description">
                Priorizando versión sincronizada para «{currentTrack.title}».
              </p>
            </div>
          )}

          {isSynced && lyrics && (
            <>
              {lyrics.lines.map((line, index) => {
                const isActive = index === activeIndex
                return (
                  <button
                    key={`${line.timeMs}-${index}`}
                    ref={isActive ? activeLineRef : undefined}
                    type="button"
                    className={`karaoke__line ${isActive ? 'karaoke__line--active' : ''}`}
                    onClick={() => {
                      setPausedScrollTrackId(null)
                      onSeek(line.timeMs / 1000)
                    }}
                  >
                    {line.text || '♪'}
                  </button>
                )
              })}
            </>
          )}

          {!isSearching && lyrics && lyrics.kind === 'plain' && (
            <p className="karaoke__plain">{lyrics.plainText}</p>
          )}

          {!isSearching && lyrics && lyrics.kind === 'instrumental' && (
            <div className="empty-state">
              <span className="empty-state__icon" aria-hidden="true">
                <Music4 size={26} />
              </span>
              <h2 className="empty-state__title">Pista instrumental</h2>
              <p className="empty-state__description">
                LRCLIB marcó esta canción como instrumental. Si no lo es, puedes buscar
                otra coincidencia con el botón «Buscar letra».
              </p>
            </div>
          )}

          {!isSearching && lyricsStatus === 'error' && (
            <div className="empty-state" role="alert">
              <span className="badge badge--unsupported">Error de conexión</span>
              <h2 className="empty-state__title">No se pudo consultar LRCLIB</h2>
              <p className="empty-state__description">
                {lyricsError ?? 'Ocurrió un error al buscar las letras.'}
              </p>
              <button type="button" className="btn btn--ghost" onClick={onRetryLyrics}>
                <RefreshCw size={16} />
                <span>Reintentar</span>
              </button>
              <LyricsSearchForm
                key={`error-${currentTrack.id}-${currentTrack.artist}-${currentTrack.title}`}
                initialArtist={currentTrack.artist}
                initialTitle={currentTrack.title}
                isSearching={isSearching}
                onSubmit={onSearchLyrics}
              />
            </div>
          )}

          {!isSearching &&
            lyricsStatus !== 'error' &&
            (!lyrics || lyrics.kind === 'none') && (
              <div className="empty-state">
                <span className="badge badge--info">LRCLIB</span>
                <h2 className="empty-state__title">No se encontraron letras</h2>
                <p className="empty-state__description">
                  Prueba ajustar el artista o el título manualmente para localizar una
                  versión sincronizada o en texto plano.
                </p>
                <LyricsSearchForm
                  key={`empty-${currentTrack.id}-${currentTrack.artist}-${currentTrack.title}`}
                  initialArtist={currentTrack.artist}
                  initialTitle={currentTrack.title}
                  isSearching={isSearching}
                  onSubmit={onSearchLyrics}
                />
              </div>
            )}

          {isSynced && isScrollPaused && (
            <button
              type="button"
              id="btn-resume-autoscroll"
              className="karaoke__resync"
              onClick={handleResumeAutoScroll}
            >
              <LocateFixed size={16} />
              <span>Volver a sincronía</span>
            </button>
          )}
        </div>
      </div>

      <div className="karaoke__shortcuts" aria-hidden="true">
        <span>
          <kbd className="karaoke__kbd">Espacio</kbd>Play/Pausa
        </span>
        <span>
          <kbd className="karaoke__kbd">←/→</kbd>±5s
        </span>
        <span>
          <kbd className="karaoke__kbd">↑/↓</kbd>Volumen
        </span>
        <span>
          <kbd className="karaoke__kbd">M</kbd>Mute
        </span>
        <span>
          <kbd className="karaoke__kbd">K</kbd>Karaoke
        </span>
        <span>
          <kbd className="karaoke__kbd">[ / ]</kbd>Sync ±100 ms
        </span>
      </div>
    </section>
  )
}
