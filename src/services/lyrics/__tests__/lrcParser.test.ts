import { describe, expect, it } from 'vitest'
import { findActiveLyricIndex, parseLrc } from '../lrcParser'

describe('parseLrc', () => {
  it('parsea timestamps estándar, múltiples marcas por línea y offset', () => {
    const raw = [
      '[ar:Artista Demo]',
      '[ti:Canción Demo]',
      '[offset:250]',
      '[00:05.00]Primera línea',
      '[00:10.50][00:25.000]Estribillo',
      '[00:15.2]Segunda estrofa',
    ].join('\n')

    const parsed = parseLrc(raw)
    expect(parsed.embeddedOffsetMs).toBe(250)
    expect(parsed.lines).toEqual([
      { timeMs: 5000, text: 'Primera línea' },
      { timeMs: 10500, text: 'Estribillo' },
      { timeMs: 15200, text: 'Segunda estrofa' },
      { timeMs: 25000, text: 'Estribillo' },
    ])
    expect(parsed.plainText).toBe('Primera línea\nEstribillo\nSegunda estrofa\nEstribillo')
  })
})

describe('findActiveLyricIndex', () => {
  const lines = [
    { timeMs: 5000, text: 'Uno' },
    { timeMs: 10000, text: 'Dos' },
    { timeMs: 15000, text: 'Tres' },
  ]

  it('devuelve -1 antes de la primera línea', () => {
    expect(findActiveLyricIndex(lines, 2000)).toBe(-1)
  })

  it('encuentra la línea activa aplicando offset manual y embebido', () => {
    expect(findActiveLyricIndex(lines, 5000)).toBe(0)
    expect(findActiveLyricIndex(lines, 12000)).toBe(1)
    expect(findActiveLyricIndex(lines, 9600, 500, 0)).toBe(1)
    expect(findActiveLyricIndex(lines, 10200, -500, 0)).toBe(0)
    expect(findActiveLyricIndex(lines, 14800, 0, 300)).toBe(2)
  })
})
