import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { NativeAudioEngine } from '../audioEngine'

describe('NativeAudioEngine', () => {
  const createUrlSpy = vi.fn(() => 'blob:mock-audio-url')
  const revokeUrlSpy = vi.fn()

  beforeEach(() => {
    let counter = 0
    createUrlSpy.mockImplementation(() => `blob:mock-audio-url-${++counter}`)
    Object.defineProperty(URL, 'createObjectURL', {
      writable: true,
      value: createUrlSpy,
    })
    Object.defineProperty(URL, 'revokeObjectURL', {
      writable: true,
      value: revokeUrlSpy,
    })
  })

  afterEach(() => {
    vi.clearAllMocks()
  })

  it('crea y revoca ObjectURLs al cargar archivos consecutivos y al detener', async () => {
    const audioEl = new Audio()
    audioEl.load = vi.fn()
    audioEl.pause = vi.fn()
    const engine = new NativeAudioEngine(audioEl)

    await engine.loadFile(new File(['a'], 'a.mp3', { type: 'audio/mpeg' }))
    expect(createUrlSpy).toHaveBeenCalledTimes(1)
    expect(revokeUrlSpy).not.toHaveBeenCalled()

    await engine.loadFile(new File(['b'], 'b.mp3', { type: 'audio/mpeg' }))
    expect(createUrlSpy).toHaveBeenCalledTimes(2)
    expect(revokeUrlSpy).toHaveBeenCalledWith('blob:mock-audio-url-1')

    engine.stop()
    expect(revokeUrlSpy).toHaveBeenCalledWith('blob:mock-audio-url-2')

    engine.destroy()
  })

  it('no dispara onError al limpiar el src durante stop()', () => {
    const audioEl = new Audio()
    audioEl.load = vi.fn()
    audioEl.pause = vi.fn()
    const onError = vi.fn()
    const engine = new NativeAudioEngine(audioEl)

    engine.subscribe({
      onUpdate: vi.fn(),
      onEnded: vi.fn(),
      onError,
    })

    engine.stop()
    audioEl.dispatchEvent(new Event('error'))

    expect(onError).not.toHaveBeenCalled()
    engine.destroy()
  })

  it('ajusta volumen en rango [0, 1] y desmuta automáticamente al subirlo', () => {
    const audioEl = new Audio()
    const engine = new NativeAudioEngine(audioEl)

    engine.toggleMute()
    expect(audioEl.muted).toBe(true)

    engine.setVolume(1.5)
    expect(audioEl.volume).toBe(1)
    expect(audioEl.muted).toBe(false)

    engine.setVolume(-0.4)
    expect(audioEl.volume).toBe(0)
    engine.destroy()
  })
})
