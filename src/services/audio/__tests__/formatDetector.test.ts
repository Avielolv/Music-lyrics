import { describe, expect, it } from 'vitest'
import { detectAudioFormat } from '../formatDetector'

describe('detectAudioFormat', () => {
  it('elige estrategia native cuando el navegador soporta el MIME', () => {
    const result = detectAudioFormat(
      { name: 'cancion.mp3', type: 'audio/mpeg' },
      (mime) => (mime === 'audio/mpeg' ? 'probably' : ''),
    )

    expect(result.strategy).toBe('native')
    expect(result.label).toBe('MP3')
    expect(result.canPlayScore).toBe('probably')
  })

  it('marca estrategia ffmpeg cuando el formato es conocido pero no nativo', () => {
    const result = detectAudioFormat(
      { name: 'archivo.wma', type: 'audio/x-ms-wma' },
      () => '',
    )

    expect(result.strategy).toBe('ffmpeg')
    expect(result.label).toBe('WMA')
  })

  it('marca estrategia unsupported para extensiones no musicales', () => {
    const result = detectAudioFormat(
      { name: 'documento.pdf', type: 'application/pdf' },
      () => '',
    )

    expect(result.strategy).toBe('unsupported')
    expect(result.label).toBe('PDF')
  })
})
