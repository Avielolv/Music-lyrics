import { describe, expect, it } from 'vitest'
import { formatDuration, formatFileSize, formatSyncOffset } from '../time'

describe('formatDuration', () => {
  it('formatea segundos en mm:ss y h:mm:ss', () => {
    expect(formatDuration(0)).toBe('0:00')
    expect(formatDuration(65.9)).toBe('1:05')
    expect(formatDuration(3723)).toBe('1:02:03')
  })

  it('devuelve --:-- ante valores inválidos', () => {
    expect(formatDuration(null)).toBe('--:--')
    expect(formatDuration(Number.NaN)).toBe('--:--')
    expect(formatDuration(-10)).toBe('--:--')
  })
})

describe('formatSyncOffset', () => {
  it('muestra signo explícito para ajustes positivos y negativos', () => {
    expect(formatSyncOffset(0)).toBe('0 ms')
    expect(formatSyncOffset(300)).toBe('+300 ms')
    expect(formatSyncOffset(-500)).toBe('-500 ms')
  })
})

describe('formatFileSize', () => {
  it('formatea bytes a unidades legibles', () => {
    expect(formatFileSize(0)).toBe('0 B')
    expect(formatFileSize(512)).toBe('512 B')
    expect(formatFileSize(2048)).toBe('2.0 KB')
    expect(formatFileSize(5 * 1024 * 1024)).toBe('5.0 MB')
  })
})
