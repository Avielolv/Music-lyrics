import type { LyricLine } from '../../types/lyrics'

const TIMESTAMP_TAG_REGEX = /\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?\]/g
const OFFSET_TAG_REGEX = /^\[offset:\s*([+-]?\d+)\s*\]$/i
const METADATA_TAG_REGEX = /^\[(?:ar|ti|al|au|by|length|re|ve):.*\]$/i

export interface ParsedLrcResult {
  lines: LyricLine[]
  embeddedOffsetMs: number
  plainText: string
}

/**
 * Parsea un documento LRC estándar (incluyendo múltiples timestamps por línea,
 * centésimas o milésimas de segundo y etiqueta [offset:+/-ms]).
 */
export function parseLrc(rawLrc: string): ParsedLrcResult {
  const lines: LyricLine[] = []
  let embeddedOffsetMs = 0

  for (const rawLine of rawLrc.split(/\r?\n/)) {
    const trimmed = rawLine.trim()
    if (!trimmed) continue

    const offsetMatch = trimmed.match(OFFSET_TAG_REGEX)
    if (offsetMatch) {
      const parsed = Number.parseInt(offsetMatch[1], 10)
      if (Number.isFinite(parsed)) {
        embeddedOffsetMs = parsed
      }
      continue
    }

    if (METADATA_TAG_REGEX.test(trimmed)) {
      continue
    }

    const timestamps: number[] = []
    let match: RegExpExecArray | null
    TIMESTAMP_TAG_REGEX.lastIndex = 0

    while ((match = TIMESTAMP_TAG_REGEX.exec(trimmed)) !== null) {
      const minutes = Number.parseInt(match[1], 10)
      const seconds = Number.parseInt(match[2], 10)
      const fractionRaw = match[3] ?? '0'
      const ms =
        fractionRaw.length === 1
          ? Number.parseInt(fractionRaw, 10) * 100
          : fractionRaw.length === 2
            ? Number.parseInt(fractionRaw, 10) * 10
            : Number.parseInt(fractionRaw.slice(0, 3), 10)

      timestamps.push((minutes * 60 + seconds) * 1000 + ms)
    }

    if (timestamps.length === 0) continue

    const text = trimmed.replace(TIMESTAMP_TAG_REGEX, '').trim()
    for (const timeMs of timestamps) {
      lines.push({ timeMs, text })
    }
  }

  lines.sort((a, b) => a.timeMs - b.timeMs)

  return {
    lines,
    embeddedOffsetMs,
    plainText: lines
      .map((line) => line.text)
      .filter((text) => text.length > 0)
      .join('\n'),
  }
}

/**
 * Encuentra el índice de la línea activa mediante búsqueda binaria O(log n).
 * Devuelve -1 si la reproducción aún no alcanza la primera línea.
 */
export function findActiveLyricIndex(
  lines: readonly LyricLine[],
  currentTimeMs: number,
  manualOffsetMs = 0,
  embeddedOffsetMs = 0,
): number {
  if (lines.length === 0) return -1

  // Positivo adelanta la letra; negativo la retrasa.
  const effectiveTimeMs = currentTimeMs + manualOffsetMs + embeddedOffsetMs
  if (effectiveTimeMs < lines[0].timeMs) return -1

  let low = 0
  let high = lines.length - 1
  let result = 0

  while (low <= high) {
    const mid = (low + high) >>> 1
    if (lines[mid].timeMs <= effectiveTimeMs) {
      result = mid
      low = mid + 1
    } else {
      high = mid - 1
    }
  }

  return result
}
