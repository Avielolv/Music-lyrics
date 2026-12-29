import 'fake-indexeddb/auto'
import { fireEvent, render, screen } from '@testing-library/react'
import { beforeEach, describe, expect, it } from 'vitest'
import App from '../App'
import { resetLibraryInternalCaches, useLibraryStore } from '../store/useLibraryStore'
import { useLyricsStore } from '../store/useLyricsStore'
import { usePlayerStore } from '../store/usePlayerStore'

describe('AutoLyrics Web 1.2 (Etapa 2)', () => {
  beforeEach(() => {
    resetLibraryInternalCaches()
    useLibraryStore.setState({
      tracks: [],
      playlists: [],
      activeView: 'library',
      selectedPlaylistId: null,
      isHydrated: true,
      isReadingMetadata: false,
    })
    usePlayerStore.setState({
      currentTrackId: null,
      queueIds: [],
      currentTimeSec: 0,
      durationSec: 0,
      isPlaying: false,
      errorMessage: null,
      noticeMessage: null,
    })
    useLyricsStore.setState({
      documentsByTrackId: {},
      statusByTrackId: {},
      offsetByTrackId: {},
      autoScrollEnabled: true,
    })
  })

  it('permite añadir un archivo local, editar sus metadatos y mostrar el álbum', () => {
    const { container } = render(<App />)

    expect(screen.getByRole('heading', { name: 'Biblioteca local' })).toBeInTheDocument()

    const fileInput = container.querySelector('#audio-file-input') as HTMLInputElement
    const file = new File(['audio-bytes'], 'Daft Punk - Instant Crush.mp3', {
      type: 'audio/mpeg',
    })

    fireEvent.change(fileInput, { target: { files: [file] } })

    expect(screen.getByText('Instant Crush')).toBeInTheDocument()
    expect(screen.getByText('Daft Punk')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Editar metadatos de Instant Crush' }))
    expect(screen.getByRole('dialog')).toBeInTheDocument()

    fireEvent.change(screen.getByLabelText('Título'), {
      target: { value: 'Instant Crush (Remaster)' },
    })
    fireEvent.change(screen.getByLabelText('Álbum (opcional)'), {
      target: { value: 'Random Access Memories' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Guardar cambios' }))

    expect(screen.getByText('Instant Crush (Remaster)')).toBeInTheDocument()
    expect(screen.getByText('Daft Punk · Random Access Memories')).toBeInTheDocument()
  })

  it('permite navegar a Karaoke y Listas y crear una lista de reproducción', () => {
    render(<App />)

    fireEvent.click(screen.getByRole('button', { name: 'Karaoke' }))
    expect(screen.getByText('Modo Karaoke listo')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: /Listas/i }))
    expect(
      screen.getByRole('heading', { name: 'Listas de reproducción' }),
    ).toBeInTheDocument()

    const input = screen.getByPlaceholderText(/Nombre de la nueva lista/i)
    fireEvent.change(input, { target: { value: 'Favoritas Noche' } })
    fireEvent.click(screen.getByRole('button', { name: 'Crear lista' }))

    expect(screen.getAllByText('Favoritas Noche').length).toBeGreaterThanOrEqual(1)
  })
})
