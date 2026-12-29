import { describe, expect, it, vi } from 'vitest'
import {
  HttpLrclibClient,
  cleanSearchTerm,
  mapLrclibRecordToDocument,
  selectBestLrclibCandidate,
  type LrclibApiRecord,
} from '../lrclibClient'

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

describe('cleanSearchTerm', () => {
  it('elimina etiquetas ruidosas comunes de nombres de archivo', () => {
    expect(cleanSearchTerm('De Música Ligera (Official Video) [Remastered 2020]')).toBe(
      'De Música Ligera',
    )
    expect(cleanSearchTerm('Crimen (Audio)')).toBe('Crimen')
  })
})

describe('selectBestLrclibCandidate', () => {
  it('prioriza letras sincronizadas sobre texto plano aunque ambas coincidan', () => {
    const plain: LrclibApiRecord = {
      id: 1,
      trackName: 'Crimen',
      artistName: 'Gustavo Cerati',
      duration: 232,
      plainLyrics: 'La espera me agotó',
      syncedLyrics: null,
    }
    const synced: LrclibApiRecord = {
      id: 2,
      trackName: 'Crimen',
      artistName: 'Gustavo Cerati',
      duration: 233,
      plainLyrics: 'La espera me agotó',
      syncedLyrics: '[00:10.00]La espera me agotó',
    }

    const best = selectBestLrclibCandidate([plain, synced], {
      trackId: 't1',
      artist: 'Gustavo Cerati',
      title: 'Crimen',
      durationSec: 232,
    })

    expect(best?.id).toBe(2)
  })

  it('desempata entre sincronizadas eligiendo la duración más cercana', () => {
    const live: LrclibApiRecord = {
      id: 10,
      trackName: 'Persiana Americana',
      artistName: 'Soda Stereo',
      duration: 360,
      syncedLyrics: '[00:05.00]Yo te prefiero',
    }
    const studio: LrclibApiRecord = {
      id: 11,
      trackName: 'Persiana Americana',
      artistName: 'Soda Stereo',
      duration: 292,
      syncedLyrics: '[00:05.00]Yo te prefiero',
    }

    const best = selectBestLrclibCandidate([live, studio], {
      trackId: 't2',
      artist: 'Soda Stereo',
      title: 'Persiana Americana',
      durationSec: 293,
    })

    expect(best?.id).toBe(11)
  })
})

describe('mapLrclibRecordToDocument', () => {
  it('mapea pistas instrumentales correctamente', () => {
    const doc = mapLrclibRecordToDocument('t-inst', {
      id: 9,
      trackName: 'Intro',
      artistName: 'Banda',
      instrumental: true,
    })
    expect(doc?.kind).toBe('instrumental')
    expect(doc?.source).toBe('lrclib')
  })
})

describe('HttpLrclibClient', () => {
  it('devuelve de inmediato /api/get cuando incluye syncedLyrics', async () => {
    const fetchFn = vi.fn(async (_url: string) =>
      jsonResponse({
        id: 100,
        trackName: 'Instant Crush',
        artistName: 'Daft Punk',
        albumName: 'Random Access Memories',
        duration: 337,
        syncedLyrics: '[00:12.50]I didn’t want to be the one',
        plainLyrics: 'I didn’t want to be the one',
      }),
    )
    const client = new HttpLrclibClient({ fetchFn })

    const result = await client.fetchLyrics({
      trackId: 't-100',
      artist: 'Daft Punk',
      title: 'Instant Crush',
      album: 'Random Access Memories',
      durationSec: 337,
    })

    expect(fetchFn).toHaveBeenCalledTimes(1)
    expect(fetchFn.mock.calls[0][0]).toContain('/api/get?')
    expect(result?.kind).toBe('synced')
    expect(result?.lines).toEqual([
      { timeMs: 12500, text: 'I didn’t want to be the one' },
    ])
  })

  it('si /api/get solo tiene texto plano, busca en /api/search para priorizar sincronizada', async () => {
    const fetchFn = vi.fn(async (url: string) => {
      if (url.includes('/api/get?')) {
        return jsonResponse({
          id: 1,
          trackName: 'Tema',
          artistName: 'Artista',
          duration: 200,
          plainLyrics: 'Solo texto plano',
          syncedLyrics: null,
        })
      }
      return jsonResponse([
        {
          id: 2,
          trackName: 'Tema',
          artistName: 'Artista',
          duration: 201,
          plainLyrics: 'Texto sincronizado',
          syncedLyrics: '[00:04.00]Texto sincronizado',
        },
      ])
    })

    const client = new HttpLrclibClient({ fetchFn })
    const result = await client.fetchLyrics({
      trackId: 't-prio',
      artist: 'Artista',
      title: 'Tema',
      durationSec: 200,
    })

    expect(result?.kind).toBe('synced')
    expect(result?.lines[0].text).toBe('Texto sincronizado')
  })

  it('usa respaldo plainLyrics cuando /api/get devuelve 404 y /api/search no tiene synced', async () => {
    const fetchFn = vi.fn(async (url: string) => {
      if (url.includes('/api/get?')) {
        return new Response(null, { status: 404 })
      }
      return jsonResponse([
        {
          id: 3,
          trackName: 'Tema Raro',
          artistName: 'Indie Band',
          duration: 180,
          plainLyrics: 'Primera línea\nSegunda línea',
          syncedLyrics: null,
        },
      ])
    })

    const client = new HttpLrclibClient({ fetchFn })
    const result = await client.fetchLyrics({
      trackId: 't-plain',
      artist: 'Indie Band',
      title: 'Tema Raro',
      durationSec: 180,
    })

    expect(result?.kind).toBe('plain')
    expect(result?.plainText).toBe('Primera línea\nSegunda línea')
  })

  it('omite /api/get si el artista es desconocido', async () => {
    const fetchFn = vi.fn(async (_url: string) =>
      jsonResponse([
        {
          id: 5,
          trackName: 'Misterio',
          artistName: 'Alguien',
          duration: 210,
          syncedLyrics: '[00:01.00]Letra hallada',
        },
      ]),
    )
    const client = new HttpLrclibClient({ fetchFn })

    const result = await client.fetchLyrics({
      trackId: 't-unknown',
      artist: 'Artista desconocido',
      title: 'Misterio',
    })

    expect(fetchFn.mock.calls[0][0]).toContain('/api/search?')
    expect(result?.kind).toBe('synced')
  })

  it('propaga errores HTTP de LRCLIB', async () => {
    const fetchFn = vi.fn(async () => new Response(null, { status: 503 }))
    const client = new HttpLrclibClient({ fetchFn })

    await expect(
      client.fetchLyrics({
        trackId: 't-err',
        artist: 'A',
        title: 'B',
      }),
    ).rejects.toThrow('HTTP 503')
  })
})
