import { describe, expect, it } from 'vitest'
import { extractTrackMetadata } from '../metadataExtractor'

/** Genera un archivo WAV PCM válido mínimo de 0.1s (8000 Hz, mono, 8-bit) */
function createMinimalWavFile(name: string): File {
  const sampleRate = 8000
  const numSamples = 800 // 0.1s
  const buffer = new ArrayBuffer(44 + numSamples)
  const view = new DataView(buffer)

  const writeString = (offset: number, str: string) => {
    for (let i = 0; i < str.length; i += 1) {
      view.setUint8(offset + i, str.charCodeAt(i))
    }
  }

  writeString(0, 'RIFF')
  view.setUint32(4, 36 + numSamples, true)
  writeString(8, 'WAVE')
  writeString(12, 'fmt ')
  view.setUint32(16, 16, true) // PCM chunk size
  view.setUint16(20, 1, true) // PCM format
  view.setUint16(22, 1, true) // Mono
  view.setUint32(24, sampleRate, true)
  view.setUint32(28, sampleRate, true) // byte rate
  view.setUint16(32, 1, true) // block align
  view.setUint16(34, 8, true) // bits per sample
  writeString(36, 'data')
  view.setUint32(40, numSamples, true)

  return new File([buffer], name, { type: 'audio/wav' })
}

describe('extractTrackMetadata', () => {
  it('lee duración real de un archivo WAV válido usando music-metadata', async () => {
    const file = createMinimalWavFile('Cerati - Lago en el cielo.wav')
    const metadata = await extractTrackMetadata(file)

    expect(metadata.artist).toBe('Cerati')
    expect(metadata.title).toBe('Lago en el cielo')
    expect(metadata.durationSec).toBeCloseTo(0.1, 2)
  })

  it('usa respaldo seguro desde el nombre si el archivo no tiene tags válidos', async () => {
    const invalidFile = new File(['not-real-audio'], 'Banda Demo - Tema Nuevo.mp3', {
      type: 'audio/mpeg',
    })
    const metadata = await extractTrackMetadata(invalidFile)

    expect(metadata.artist).toBe('Banda Demo')
    expect(metadata.title).toBe('Tema Nuevo')
    expect(metadata.durationSec).toBeNull()
  })
})
