import type { CanPlayTypeProbe } from './formatDetector'

export const FFMPEG_CORE_VERSION = '0.13.0'
const CORE_BASE_URL = `https://cdn.jsdelivr.net/npm/@ffmpeg/core@${FFMPEG_CORE_VERSION}/dist/umd`
const CORE_MT_BASE_URL = `https://cdn.jsdelivr.net/npm/@ffmpeg/core-mt@${FFMPEG_CORE_VERSION}/dist/umd`
const CHUNK_SIZE_BYTES = 2 * 1024 * 1024 // 2 MB por bloque en caso de fallback sin WORKERFS

export interface TranscodeProgress {
  ratio: number
  stage: 'loading-core' | 'writing-input' | 'transcoding' | 'reading-output'
}

export interface FFmpegTranscodeOptions {
  signal?: AbortSignal
  onProgress?: (progress: TranscodeProgress) => void
  probe?: CanPlayTypeProbe
}

export interface FFmpegTranscoder {
  readonly isLoaded: boolean
  readonly isMultithreaded: boolean
  transcodeToPlayable(file: File, options?: FFmpegTranscodeOptions): Promise<Blob>
  dispose(): Promise<void>
}

export interface TranscodeTarget {
  extension: string
  mimeType: string
  ffmpegArgs: string[]
}

/**
 * Interfaz mínima de instancia FFmpeg para facilitar inyección en pruebas unitarias.
 */
export interface FFmpegInstanceLike {
  loaded: boolean
  on: (event: 'progress', callback: (ev: { progress: number; time: number }) => void) => void
  off: (event: 'progress', callback: (ev: { progress: number; time: number }) => void) => void
  load: (
    config?: { coreURL?: string; wasmURL?: string },
    options?: { signal?: AbortSignal },
  ) => Promise<boolean>
  exec: (args: string[], timeout?: number, options?: { signal?: AbortSignal }) => Promise<number>
  mount: (
    fsType: 'WORKERFS',
    options: { files: File[] },
    mountPoint: string,
  ) => Promise<boolean>
  unmount: (mountPoint: string) => Promise<boolean>
  createDir: (path: string) => Promise<boolean>
  deleteDir: (path: string) => Promise<boolean>
  open: (path: string, flags: string, options?: { signal?: AbortSignal }) => Promise<number>
  write: (
    fd: number,
    data: Uint8Array,
    position?: number,
    options?: { signal?: AbortSignal; transfer?: boolean },
  ) => Promise<number>
  close: (fd: number, options?: { signal?: AbortSignal }) => Promise<boolean>
  readFile: (
    path: string,
    encoding?: string,
    options?: { signal?: AbortSignal },
  ) => Promise<Uint8Array | string>
  deleteFile: (path: string, options?: { signal?: AbortSignal }) => Promise<boolean>
  terminate: () => void
}

function createDefaultProbe(): CanPlayTypeProbe {
  if (typeof document === 'undefined') {
    return () => ''
  }
  const probeAudio = document.createElement('audio')
  return (mimeType: string) => probeAudio.canPlayType(mimeType)
}

export function canUseFFmpegMultithreading(): boolean {
  return (
    typeof globalThis.crossOriginIsolated !== 'undefined' &&
    globalThis.crossOriginIsolated &&
    typeof SharedArrayBuffer !== 'undefined'
  )
}

/**
 * Selecciona el formato de salida comprimido más rápido y compatible con el navegador
 * para mantener el Blob resultante ligero en RAM (~1.4 MB/min en lugar de ~10 MB/min en WAV).
 */
export function pickTranscodeTarget(probe: CanPlayTypeProbe = createDefaultProbe()): TranscodeTarget {
  if (probe('audio/mp4; codecs="mp4a.40.2"') !== '' || probe('audio/mp4') === 'probably') {
    return {
      extension: 'm4a',
      mimeType: 'audio/mp4',
      ffmpegArgs: ['-vn', '-c:a', 'aac', '-b:a', '192k', '-movflags', '+faststart'],
    }
  }

  if (probe('audio/mpeg') !== '') {
    return {
      extension: 'mp3',
      mimeType: 'audio/mpeg',
      ffmpegArgs: ['-vn', '-c:a', 'libmp3lame', '-q:a', '2'],
    }
  }

  return {
    extension: 'wav',
    mimeType: 'audio/wav',
    ffmpegArgs: ['-vn', '-c:a', 'pcm_s16le'],
  }
}

function throwIfAborted(signal?: AbortSignal): void {
  if (signal?.aborted) {
    throw new DOMException('Transcodificación cancelada por el usuario.', 'AbortError')
  }
}

function safeExtension(fileName: string): string {
  const dot = fileName.lastIndexOf('.')
  if (dot === -1 || dot === fileName.length - 1) return 'bin'
  const raw = fileName.slice(dot + 1).toLowerCase().replace(/[^a-z0-9]/g, '')
  return raw || 'bin'
}

export type FFmpegFactory = () => Promise<FFmpegInstanceLike>

async function defaultFFmpegFactory(): Promise<FFmpegInstanceLike> {
  const { FFmpeg } = await import('@ffmpeg/ffmpeg')
  return new FFmpeg() as unknown as FFmpegInstanceLike
}

/**
 * Adaptador lazy de FFmpeg.wasm v0.13:
 * - Nunca descarga el core WASM hasta que una pista realmente lo necesita.
 * - Usa multihilo (@ffmpeg/core-mt) si COOP/COEP y SharedArrayBuffer están activos;
 *   en caso contrario cae automáticamente a single-thread (@ffmpeg/core).
 * - Intenta montar el File mediante WORKERFS (cero copia completa a MEMFS) y usa
 *   escritura por bloques de 2 MB como respaldo.
 * - Limpia archivos virtuales y desmonta rutas en `finally`.
 */
export class WasmFFmpegAdapter implements FFmpegTranscoder {
  private instance: FFmpegInstanceLike | null = null
  private loadPromise: Promise<FFmpegInstanceLike> | null = null
  private jobCounter = 0
  private multithreaded = false
  private readonly factory: FFmpegFactory

  constructor(factory: FFmpegFactory = defaultFFmpegFactory) {
    this.factory = factory
  }

  get isLoaded(): boolean {
    return this.instance?.loaded ?? false
  }

  get isMultithreaded(): boolean {
    return this.multithreaded
  }

  async transcodeToPlayable(
    file: File,
    options: FFmpegTranscodeOptions = {},
  ): Promise<Blob> {
    const { signal, onProgress, probe } = options
    throwIfAborted(signal)

    onProgress?.({ ratio: 0.05, stage: 'loading-core' })
    const ffmpeg = await this.ensureLoaded(signal)
    throwIfAborted(signal)

    const jobId = ++this.jobCounter
    const mountDir = `/in_${jobId}`
    const ext = safeExtension(file.name)
    const fallbackInputPath = `/in_${jobId}.${ext}`
    const target = pickTranscodeTarget(probe)
    const outputPath = `/out_${jobId}.${target.extension}`

    let inputPath = fallbackInputPath
    let mounted = false
    let wroteFallbackInput = false

    const handleProgress = ({ progress }: { progress: number; time: number }) => {
      const clamped = Math.max(0, Math.min(1, Number.isFinite(progress) ? progress : 0))
      // Mapea el progreso de FFmpeg (0..1) al rango 0.2..0.92 de la barra global.
      onProgress?.({ ratio: 0.2 + clamped * 0.72, stage: 'transcoding' })
    }

    ffmpeg.on('progress', handleProgress)

    try {
      onProgress?.({ ratio: 0.12, stage: 'writing-input' })

      try {
        await ffmpeg.createDir(mountDir)
        await ffmpeg.mount('WORKERFS', { files: [file] }, mountDir)
        mounted = true
        inputPath = `${mountDir}/${file.name}`
      } catch {
        // Fallback incremental por bloques de 2 MB para no duplicar archivos enormes en RAM JS.
        await this.writeFileInChunks(ffmpeg, fallbackInputPath, file, signal)
        wroteFallbackInput = true
        inputPath = fallbackInputPath
      }

      throwIfAborted(signal)
      onProgress?.({ ratio: 0.2, stage: 'transcoding' })

      const exitCode = await ffmpeg.exec(
        ['-i', inputPath, ...target.ffmpegArgs, outputPath],
        -1,
        { signal },
      )

      throwIfAborted(signal)

      if (exitCode !== 0) {
        throw new Error(`FFmpeg terminó con código de error ${exitCode}.`)
      }

      onProgress?.({ ratio: 0.94, stage: 'reading-output' })
      const outputData = await ffmpeg.readFile(outputPath, 'binary', { signal })
      throwIfAborted(signal)

      if (!(outputData instanceof Uint8Array) || outputData.byteLength === 0) {
        throw new Error('FFmpeg no generó datos de audio válidos.')
      }

      // Copia a un ArrayBuffer estándar para asegurar compatibilidad estricta con Blob.
      const safeBuffer = new Uint8Array(outputData.byteLength)
      safeBuffer.set(outputData)
      onProgress?.({ ratio: 1, stage: 'reading-output' })

      return new Blob([safeBuffer], { type: target.mimeType })
    } finally {
      ffmpeg.off('progress', handleProgress)

      await ffmpeg.deleteFile(outputPath).catch(() => undefined)
      if (wroteFallbackInput) {
        await ffmpeg.deleteFile(fallbackInputPath).catch(() => undefined)
      }
      if (mounted) {
        await ffmpeg.unmount(mountDir).catch(() => undefined)
        await ffmpeg.deleteDir(mountDir).catch(() => undefined)
      }
    }
  }

  async dispose(): Promise<void> {
    if (this.instance) {
      this.instance.terminate()
      this.instance = null
    }
    this.loadPromise = null
    this.multithreaded = false
  }

  private async ensureLoaded(signal?: AbortSignal): Promise<FFmpegInstanceLike> {
    if (this.instance?.loaded) {
      return this.instance
    }

    if (!this.loadPromise) {
      this.loadPromise = (async () => {
        const ffmpeg = await this.factory()
        const useMt = canUseFFmpegMultithreading()
        this.multithreaded = useMt

        const primaryBase = useMt ? CORE_MT_BASE_URL : CORE_BASE_URL
        try {
          await ffmpeg.load(
            {
              coreURL: `${primaryBase}/ffmpeg-core.js`,
              wasmURL: `${primaryBase}/ffmpeg-core.wasm`,
            },
            { signal },
          )
        } catch (error) {
          if (signal?.aborted) {
            throw error
          }
          // Si falla la variante multihilo, reintenta automáticamente en modo single-thread.
          if (useMt) {
            this.multithreaded = false
            await ffmpeg.load(
              {
                coreURL: `${CORE_BASE_URL}/ffmpeg-core.js`,
                wasmURL: `${CORE_BASE_URL}/ffmpeg-core.wasm`,
              },
              { signal },
            )
          } else {
            throw error
          }
        }

        this.instance = ffmpeg
        return ffmpeg
      })().catch((error) => {
        this.loadPromise = null
        throw error
      })
    }

    return this.loadPromise
  }

  private async writeFileInChunks(
    ffmpeg: FFmpegInstanceLike,
    targetPath: string,
    file: File,
    signal?: AbortSignal,
  ): Promise<void> {
    const fd = await ffmpeg.open(targetPath, 'w', { signal })
    try {
      for (let offset = 0; offset < file.size; offset += CHUNK_SIZE_BYTES) {
        throwIfAborted(signal)
        const slice = file.slice(offset, Math.min(offset + CHUNK_SIZE_BYTES, file.size))
        const chunk = new Uint8Array(await slice.arrayBuffer())
        await ffmpeg.write(fd, chunk, offset, { signal, transfer: true })
      }
    } finally {
      await ffmpeg.close(fd).catch(() => undefined)
    }
  }
}

export const ffmpegAdapter: FFmpegTranscoder = new WasmFFmpegAdapter()
