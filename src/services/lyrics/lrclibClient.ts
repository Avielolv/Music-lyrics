import type { LyricsDocument } from '../../types/lyrics'
import { parseLrc } from './lrcParser'

export interface LrclibSearchQuery {
  trackId: string
  artist: string
  title: string
  album?: string
  durationSec?: number | null
  signal?: AbortSignal
}

export interface LrclibApiRecord {
  id: number
  trackName: string
  artistName: string
  albumName?: string
  duration?: number
  instrumental?: boolean
  plainLyrics?: string | null
  syncedLyrics?: string | null
}

export interface LyricsProvider {
  fetchLyrics(query: LrclibSearchQuery): Promise<LyricsDocument | null>
}

export const LRCLIB_BASE_URL = 'https://lrclib.net/api'

const UNKNOWN_ARTIST_VALUES = new Set(['', 'artista desconocido', 'unknown artist', 'unknown'])

/**
 * Limpia sufijos habituales en nombres de archivo (Remastered, Official Video, etc.)
 * para mejorar la tasa de acierto en búsquedas difusas sin alterar el título visible.
 */
export function cleanSearchTerm(value: string): string {
  return value
    .replace(/\s*[[(](?:official\s*(?:music\s*)?video|official\s*audio|lyric(?:s)?\s*video|visualizer|audio|video|hd|4k|remaster(?:ed)?(?:\s*\d{4})?)[\])]/gi, '')
    .replace(/\s+/g, ' ')
    .trim()
}

function isKnownArtist(artist: string): boolean {
  return !UNKNOWN_ARTIST_VALUES.has(artist.trim().toLowerCase())
}

function normalizeForMatch(value: string): string {
  return value
    .normalize('NFD')
    .replace(/\p{Diacritic}/gu, '')
    .toLowerCase()
    .replace(/[^a-z0-9\s]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim()
}

function hasUsableLyrics(record: LrclibApiRecord): boolean {
  return Boolean(
    (record.syncedLyrics && record.syncedLyrics.trim().length > 0) ||
      (record.plainLyrics && record.plainLyrics.trim().length > 0) ||
      record.instrumental === true,
  )
}

function scoreCandidate(record: LrclibApiRecord, query: LrclibSearchQuery): number {
  let score = 0

  // Prioridad absoluta a letras sincronizadas sobre texto plano o instrumental.
  if (record.syncedLyrics && record.syncedLyrics.trim().length > 0) {
    score += 1000
  } else if (record.plainLyrics && record.plainLyrics.trim().length > 0) {
    score += 300
  } else if (record.instrumental) {
    score += 100
  }

  // Proximidad de duración (crítico para que la sincronización LRC coincida con la versión local).
  if (
    typeof query.durationSec === 'number' &&
    Number.isFinite(query.durationSec) &&
    query.durationSec > 0 &&
    typeof record.duration === 'number' &&
    Number.isFinite(record.duration) &&
    record.duration > 0
  ) {
    const diff = Math.abs(record.duration - query.durationSec)
    if (diff <= 2) {
      score += 200
    } else if (diff <= 5) {
      score += 140
    } else if (diff <= 15) {
      score += 60
    } else {
      score -= Math.min(180, diff)
    }
  }

  const targetTitle = normalizeForMatch(cleanSearchTerm(query.title))
  const candidateTitle = normalizeForMatch(record.trackName ?? '')
  if (targetTitle && candidateTitle === targetTitle) {
    score += 90
  } else if (
    targetTitle &&
    (candidateTitle.includes(targetTitle) || targetTitle.includes(candidateTitle))
  ) {
    score += 45
  }

  if (isKnownArtist(query.artist)) {
    const targetArtist = normalizeForMatch(cleanSearchTerm(query.artist))
    const candidateArtist = normalizeForMatch(record.artistName ?? '')
    if (targetArtist && candidateArtist === targetArtist) {
      score += 80
    } else if (
      targetArtist &&
      (candidateArtist.includes(targetArtist) || targetArtist.includes(candidateArtist))
    ) {
      score += 40
    }
  }

  return score
}

export function selectBestLrclibCandidate(
  records: LrclibApiRecord[],
  query: LrclibSearchQuery,
): LrclibApiRecord | null {
  const usable = records.filter(hasUsableLyrics)
  if (usable.length === 0) return null

  let best = usable[0]
  let bestScore = scoreCandidate(best, query)

  for (let i = 1; i < usable.length; i += 1) {
    const current = usable[i]
    const currentScore = scoreCandidate(current, query)
    if (currentScore > bestScore) {
      best = current
      bestScore = currentScore
    }
  }

  return best
}

export function mapLrclibRecordToDocument(
  trackId: string,
  record: LrclibApiRecord,
): LyricsDocument | null {
  const rawSynced = record.syncedLyrics?.trim()
  if (rawSynced) {
    const parsed = parseLrc(rawSynced)
    if (parsed.lines.length > 0) {
      return {
        trackId,
        kind: 'synced',
        source: 'lrclib',
        lines: parsed.lines,
        plainText: parsed.plainText || record.plainLyrics?.trim() || '',
        embeddedOffsetMs: parsed.embeddedOffsetMs,
        artistName: record.artistName,
        trackName: record.trackName,
        albumName: record.albumName,
        durationSec: record.duration,
      }
    }
  }

  if (record.instrumental) {
    return {
      trackId,
      kind: 'instrumental',
      source: 'lrclib',
      lines: [],
      plainText: '',
      embeddedOffsetMs: 0,
      artistName: record.artistName,
      trackName: record.trackName,
      albumName: record.albumName,
      durationSec: record.duration,
    }
  }

  const rawPlain = record.plainLyrics?.trim()
  if (rawPlain) {
    return {
      trackId,
      kind: 'plain',
      source: 'lrclib',
      lines: [],
      plainText: rawPlain,
      embeddedOffsetMs: 0,
      artistName: record.artistName,
      trackName: record.trackName,
      albumName: record.albumName,
      durationSec: record.duration,
    }
  }

  return null
}

export type FetchLike = (input: string, init?: RequestInit) => Promise<Response>

/**
 * Cliente HTTP real para la API pública de LRCLIB (sin clave de API).
 * Estrategia:
 * 1. Intenta coincidencia exacta en `/api/get` si se conoce el artista.
 * 2. Si no existe o solo devuelve letra plana, busca en `/api/search`
 *    priorizando letras sincronizadas y proximidad de duración.
 * 3. Propaga `AbortSignal` para cancelar peticiones al cambiar de canción.
 */
export class HttpLrclibClient implements LyricsProvider {
  private readonly baseUrl: string
  private readonly fetchFn: FetchLike

  constructor(options?: { baseUrl?: string; fetchFn?: FetchLike }) {
    this.baseUrl = (options?.baseUrl ?? LRCLIB_BASE_URL).replace(/\/+$/, '')
    this.fetchFn = options?.fetchFn ?? ((input, init) => fetch(input, init))
  }

  async fetchLyrics(query: LrclibSearchQuery): Promise<LyricsDocument | null> {
    const cleanTitle = cleanSearchTerm(query.title)
    const cleanArtist = cleanSearchTerm(query.artist)
    const knownArtist = isKnownArtist(cleanArtist)

    if (!cleanTitle) return null

    let plainFallback: LrclibApiRecord | null = null

    if (knownArtist) {
      const exactRecord = await this.fetchExact(
        {
          artist: cleanArtist,
          title: cleanTitle,
          album: query.album?.trim(),
          durationSec: query.durationSec,
        },
        query.signal,
      )

      if (exactRecord && exactRecord.syncedLyrics?.trim()) {
        const mapped = mapLrclibRecordToDocument(query.trackId, exactRecord)
        if (mapped?.kind === 'synced') {
          return mapped
        }
      }

      if (exactRecord && hasUsableLyrics(exactRecord)) {
        plainFallback = exactRecord
      }
    }

    const searchCandidates = await this.searchRecords(
      cleanArtist,
      cleanTitle,
      knownArtist,
      query.signal,
    )

    if (plainFallback) {
      searchCandidates.push(plainFallback)
    }

    const best = selectBestLrclibCandidate(searchCandidates, {
      ...query,
      artist: cleanArtist,
      title: cleanTitle,
    })

    return best ? mapLrclibRecordToDocument(query.trackId, best) : null
  }

  private async fetchExact(
    params: {
      artist: string
      title: string
      album?: string
      durationSec?: number | null
    },
    signal?: AbortSignal,
  ): Promise<LrclibApiRecord | null> {
    const url = new URL(`${this.baseUrl}/get`)
    url.searchParams.set('artist_name', params.artist)
    url.searchParams.set('track_name', params.title)
    if (params.album) {
      url.searchParams.set('album_name', params.album)
    }
    if (
      typeof params.durationSec === 'number' &&
      Number.isFinite(params.durationSec) &&
      params.durationSec > 0
    ) {
      url.searchParams.set('duration', String(Math.round(params.durationSec)))
    }

    const response = await this.fetchFn(url.toString(), {
      method: 'GET',
      headers: { Accept: 'application/json' },
      signal,
    })

    if (response.status === 404) {
      return null
    }
    if (!response.ok) {
      throw new Error(`LRCLIB respondió con HTTP ${response.status}.`)
    }

    return (await response.json()) as LrclibApiRecord
  }

  private async searchRecords(
    cleanArtist: string,
    cleanTitle: string,
    knownArtist: boolean,
    signal?: AbortSignal,
  ): Promise<LrclibApiRecord[]> {
    const attempts: URL[] = []

    if (knownArtist) {
      const structured = new URL(`${this.baseUrl}/search`)
      structured.searchParams.set('artist_name', cleanArtist)
      structured.searchParams.set('track_name', cleanTitle)
      attempts.push(structured)
    }

    const broad = new URL(`${this.baseUrl}/search`)
    broad.searchParams.set('q', knownArtist ? `${cleanArtist} ${cleanTitle}` : cleanTitle)
    attempts.push(broad)

    const collected: LrclibApiRecord[] = []
    const seenIds = new Set<number>()

    for (const url of attempts) {
      const response = await this.fetchFn(url.toString(), {
        method: 'GET',
        headers: { Accept: 'application/json' },
        signal,
      })

      if (!response.ok) {
        throw new Error(`LRCLIB respondió con HTTP ${response.status}.`)
      }

      const data = (await response.json()) as unknown
      if (!Array.isArray(data)) continue

      for (const item of data as LrclibApiRecord[]) {
        if (!item || typeof item.id !== 'number' || seenIds.has(item.id)) continue
        seenIds.add(item.id)
        collected.push(item)
      }

      // Si el primer intento estructurado ya encontró una letra sincronizada, evita otra llamada HTTP.
      if (collected.some((record) => Boolean(record.syncedLyrics?.trim()))) {
        break
      }
    }

    return collected
  }
}

export const lrclibClient: LyricsProvider = new HttpLrclibClient()
