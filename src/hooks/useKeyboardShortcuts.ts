import { useEffect } from 'react'
import { SYNC_OFFSET_STEP_MS } from '../constants/audioFormats'

export interface KeyboardShortcutHandlers {
  onTogglePlayPause: () => void
  onSeekBy: (deltaSec: number) => void
  onVolumeBy: (delta: number) => void
  onToggleMute: () => void
  onPreviousTrack: () => void
  onNextTrack: () => void
  onToggleKaraoke: () => void
  onAdjustOffset: (deltaMs: number) => void
}

function isEditableTarget(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) return false
  const tagName = target.tagName
  return (
    tagName === 'INPUT' ||
    tagName === 'TEXTAREA' ||
    tagName === 'SELECT' ||
    target.isContentEditable
  )
}

/**
 * Registra atajos de teclado globales para controlar el reproductor y el modo karaoke,
 * ignorando eventos cuando el foco está en un campo de texto o selector.
 */
export function useKeyboardShortcuts(handlers: KeyboardShortcutHandlers): void {
  useEffect(() => {
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.ctrlKey || event.metaKey || event.altKey) return
      if (isEditableTarget(event.target)) return

      switch (event.code) {
        case 'Space': {
          event.preventDefault()
          handlers.onTogglePlayPause()
          break
        }
        case 'ArrowLeft': {
          event.preventDefault()
          if (event.shiftKey) {
            handlers.onPreviousTrack()
          } else {
            handlers.onSeekBy(-5)
          }
          break
        }
        case 'ArrowRight': {
          event.preventDefault()
          if (event.shiftKey) {
            handlers.onNextTrack()
          } else {
            handlers.onSeekBy(5)
          }
          break
        }
        case 'ArrowUp': {
          event.preventDefault()
          handlers.onVolumeBy(0.05)
          break
        }
        case 'ArrowDown': {
          event.preventDefault()
          handlers.onVolumeBy(-0.05)
          break
        }
        case 'KeyM': {
          event.preventDefault()
          handlers.onToggleMute()
          break
        }
        case 'KeyK': {
          event.preventDefault()
          handlers.onToggleKaraoke()
          break
        }
        case 'BracketLeft': {
          event.preventDefault()
          handlers.onAdjustOffset(-SYNC_OFFSET_STEP_MS)
          break
        }
        case 'BracketRight': {
          event.preventDefault()
          handlers.onAdjustOffset(SYNC_OFFSET_STEP_MS)
          break
        }
      }
    }

    window.addEventListener('keydown', handleKeyDown)
    return () => window.removeEventListener('keydown', handleKeyDown)
  }, [handlers])
}
