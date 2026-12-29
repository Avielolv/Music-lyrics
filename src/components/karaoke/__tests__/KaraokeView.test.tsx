import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import type { Track } from '../../../types/audio'
import { KaraokeView } from '../KaraokeView'

const sampleTrack: Track = {
  id: 't-1',
  file: null,
  fileName: 'Cerati - Crimen.mp3',
  fileSize: 1000,
  lastModified: 1,
  title: 'Crimen',
  artist: 'Gustavo Cerati',
  album: 'Ahí vamos',
  durationSec: 232,
  format: {
    extension: 'mp3',
    mimeType: 'audio/mpeg',
    label: 'MP3',
    strategy: 'native',
    canPlayScore: 'probably',
  },
  status: 'ready',
  metadataLoaded: true,
  needsRelink: false,
  addedAt: 1,
}

describe('KaraokeView', () => {
  it('resalta la línea activa aplicando el desfase manual y permite saltar al hacer clic', () => {
    const onSeek = vi.fn()
    render(
      <KaraokeView
        currentTrack={sampleTrack}
        lyrics={{
          trackId: 't-1',
          kind: 'synced',
          source: 'lrclib',
          lines: [
            { timeMs: 5000, text: 'Primera línea' },
            { timeMs: 10000, text: 'Segunda línea' },
          ],
          plainText: 'Primera línea\nSegunda línea',
          embeddedOffsetMs: 0,
        }}
        lyricsStatus="found"
        lyricsError={null}
        currentTimeSec={9.6}
        syncOffsetMs={500}
        autoScrollEnabled={false}
        onAdjustOffset={vi.fn()}
        onResetOffset={vi.fn()}
        onToggleAutoScroll={vi.fn()}
        onSeek={onSeek}
        onSearchLyrics={vi.fn()}
        onRetryLyrics={vi.fn()}
      />,
    )

    expect(screen.getByText('Sincronizada · LRCLIB')).toBeInTheDocument()
    const secondLine = screen.getByRole('button', { name: 'Segunda línea' })
    expect(secondLine.className).toContain('karaoke__line--active')

    fireEvent.click(secondLine)
    expect(onSeek).toHaveBeenCalledWith(10)
  })

  it('pausa auto-scroll al hacer scroll manual y muestra Volver a sincronía', () => {
    render(
      <KaraokeView
        currentTrack={sampleTrack}
        lyrics={{
          trackId: 't-1',
          kind: 'synced',
          source: 'lrclib',
          lines: [
            { timeMs: 5000, text: 'Primera línea' },
            { timeMs: 10000, text: 'Segunda línea' },
          ],
          plainText: 'Primera línea\nSegunda línea',
          embeddedOffsetMs: 0,
        }}
        lyricsStatus="found"
        lyricsError={null}
        currentTimeSec={5}
        syncOffsetMs={0}
        autoScrollEnabled
        onAdjustOffset={vi.fn()}
        onResetOffset={vi.fn()}
        onToggleAutoScroll={vi.fn()}
        onSeek={vi.fn()}
        onSearchLyrics={vi.fn()}
        onRetryLyrics={vi.fn()}
      />,
    )

    const line = screen.getByRole('button', { name: 'Primera línea' })
    expect(screen.queryByRole('button', { name: 'Volver a sincronía' })).not.toBeInTheDocument()

    fireEvent.wheel(line)
    const resumeBtn = screen.getByRole('button', { name: 'Volver a sincronía' })
    expect(resumeBtn).toBeInTheDocument()

    fireEvent.click(resumeBtn)
    expect(screen.queryByRole('button', { name: 'Volver a sincronía' })).not.toBeInTheDocument()
  })

  it('muestra formulario manual cuando no se encontraron letras', () => {
    const onSearchLyrics = vi.fn()
    render(
      <KaraokeView
        currentTrack={sampleTrack}
        lyrics={{
          trackId: 't-1',
          kind: 'none',
          source: 'lrclib',
          lines: [],
          plainText: '',
          embeddedOffsetMs: 0,
        }}
        lyricsStatus="not_found"
        lyricsError={null}
        currentTimeSec={0}
        syncOffsetMs={0}
        autoScrollEnabled={false}
        onAdjustOffset={vi.fn()}
        onResetOffset={vi.fn()}
        onToggleAutoScroll={vi.fn()}
        onSeek={vi.fn()}
        onSearchLyrics={onSearchLyrics}
        onRetryLyrics={vi.fn()}
      />,
    )

    expect(screen.getByText('No se encontraron letras')).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Título para buscar letra'), {
      target: { value: 'Crimen (En Vivo)' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Buscar' }))

    expect(onSearchLyrics).toHaveBeenCalledWith('Gustavo Cerati', 'Crimen (En Vivo)')
  })

  it('muestra estado de error con botón de reintento', () => {
    const onRetryLyrics = vi.fn()
    render(
      <KaraokeView
        currentTrack={sampleTrack}
        lyrics={null}
        lyricsStatus="error"
        lyricsError="LRCLIB respondió con HTTP 503."
        currentTimeSec={0}
        syncOffsetMs={0}
        autoScrollEnabled={false}
        onAdjustOffset={vi.fn()}
        onResetOffset={vi.fn()}
        onToggleAutoScroll={vi.fn()}
        onSeek={vi.fn()}
        onSearchLyrics={vi.fn()}
        onRetryLyrics={onRetryLyrics}
      />,
    )

    expect(screen.getByText('LRCLIB respondió con HTTP 503.')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Reintentar' }))
    expect(onRetryLyrics).toHaveBeenCalledTimes(1)
  })
})
