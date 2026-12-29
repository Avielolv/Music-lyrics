import { fireEvent, render } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { useKeyboardShortcuts, type KeyboardShortcutHandlers } from '../useKeyboardShortcuts'

function TestHarness({ handlers }: { handlers: KeyboardShortcutHandlers }) {
  useKeyboardShortcuts(handlers)
  return (
    <div>
      <input aria-label="campo texto" type="text" />
      <button type="button">Botón</button>
    </div>
  )
}

function createHandlers(): KeyboardShortcutHandlers {
  return {
    onTogglePlayPause: vi.fn(),
    onSeekBy: vi.fn(),
    onVolumeBy: vi.fn(),
    onToggleMute: vi.fn(),
    onPreviousTrack: vi.fn(),
    onNextTrack: vi.fn(),
    onToggleKaraoke: vi.fn(),
    onAdjustOffset: vi.fn(),
  }
}

describe('useKeyboardShortcuts', () => {
  it('dispara acciones de reproducción, volumen, karaoke y ajuste de sync', () => {
    const handlers = createHandlers()
    render(<TestHarness handlers={handlers} />)

    fireEvent.keyDown(window, { code: 'Space' })
    fireEvent.keyDown(window, { code: 'ArrowRight' })
    fireEvent.keyDown(window, { code: 'ArrowLeft', shiftKey: true })
    fireEvent.keyDown(window, { code: 'ArrowUp' })
    fireEvent.keyDown(window, { code: 'KeyM' })
    fireEvent.keyDown(window, { code: 'KeyK' })
    fireEvent.keyDown(window, { code: 'BracketRight' })
    fireEvent.keyDown(window, { code: 'BracketLeft' })

    expect(handlers.onTogglePlayPause).toHaveBeenCalledTimes(1)
    expect(handlers.onSeekBy).toHaveBeenCalledWith(5)
    expect(handlers.onPreviousTrack).toHaveBeenCalledTimes(1)
    expect(handlers.onVolumeBy).toHaveBeenCalledWith(0.05)
    expect(handlers.onToggleMute).toHaveBeenCalledTimes(1)
    expect(handlers.onToggleKaraoke).toHaveBeenCalledTimes(1)
    expect(handlers.onAdjustOffset).toHaveBeenNthCalledWith(1, 100)
    expect(handlers.onAdjustOffset).toHaveBeenNthCalledWith(2, -100)
  })

  it('ignora atajos cuando el foco está en un input de texto', () => {
    const handlers = createHandlers()
    const { getByLabelText } = render(<TestHarness handlers={handlers} />)
    const input = getByLabelText('campo texto')

    fireEvent.keyDown(input, { code: 'Space' })
    fireEvent.keyDown(input, { code: 'KeyM' })
    fireEvent.keyDown(input, { code: 'BracketRight' })

    expect(handlers.onTogglePlayPause).not.toHaveBeenCalled()
    expect(handlers.onToggleMute).not.toHaveBeenCalled()
    expect(handlers.onAdjustOffset).not.toHaveBeenCalled()
  })
})
