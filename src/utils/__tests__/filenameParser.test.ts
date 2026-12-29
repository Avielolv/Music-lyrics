import { describe, expect, it } from 'vitest'
import { getFileExtension, parseTrackFromFileName } from '../filenameParser'

describe('parseTrackFromFileName', () => {
  it('extrae artista y título cuando siguen el patrón estándar', () => {
    expect(parseTrackFromFileName('Soda Stereo - De Música Ligera.mp3')).toEqual({
      artist: 'Soda Stereo',
      title: 'De Música Ligera',
    })
  })

  it('limpia prefijo numérico y guiones bajos', () => {
    expect(parseTrackFromFileName('01 - Gustavo_Cerati — Crimen.flac')).toEqual({
      artist: 'Gustavo Cerati',
      title: 'Crimen',
    })
  })

  it('usa artista desconocido si no hay separador', () => {
    expect(parseTrackFromFileName('Pista_sin_artista.m4a')).toEqual({
      artist: 'Artista desconocido',
      title: 'Pista sin artista',
    })
  })
})

describe('getFileExtension', () => {
  it('obtiene la extensión en minúsculas', () => {
    expect(getFileExtension('Track.FLAC')).toBe('flac')
    expect(getFileExtension('sin_extension')).toBe('')
    expect(getFileExtension('archivo.')).toBe('')
  })
})
