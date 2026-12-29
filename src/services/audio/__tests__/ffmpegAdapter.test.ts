import { describe, expect, it, vi } from 'vitest'
import {
  WasmFFmpegAdapter,
  pickTranscodeTarget,
  type FFmpegInstanceLike,
} from '../ffmpegAdapter'

function createMockFFmpeg(overrides: Partial<FFmpegInstanceLike> = {}): FFmpegInstanceLike {
  let progressCb: ((ev: { progress: number; time: number }) => void) | null = null

  const mock: FFmpegInstanceLike = {
    loaded: false,
    on: vi.fn((event, cb) => {
      if (event === 'progress') progressCb = cb
    }),
    off: vi.fn((event, cb) => {
      if (event === 'progress' && progressCb === cb) progressCb = null
    }),
    load: vi.fn(async () => {
      mock.loaded = true
      return true
    }),
    exec: vi.fn(async () => {
      progressCb?.({ progress: 0.5, time: 1000 })
      return 0
    }),
    mount: vi.fn(async () => true),
    unmount: vi.fn(async () => true),
    createDir: vi.fn(async () => true),
    deleteDir: vi.fn(async () => true),
    open: vi.fn(async () => 42),
    write: vi.fn(async (_fd, data) => data.byteLength),
    close: vi.fn(async () => true),
    readFile: vi.fn(async () => new Uint8Array([1, 2, 3, 4])),
    deleteFile: vi.fn(async () => true),
    terminate: vi.fn(),
    ...overrides,
  }

  return mock
}

describe('pickTranscodeTarget', () => {
  it('prioriza M4A/AAC si el navegador lo soporta', () => {
    const target = pickTranscodeTarget((mime) =>
      mime.includes('mp4') ? 'probably' : '',
    )
    expect(target.extension).toBe('m4a')
    expect(target.mimeType).toBe('audio/mp4')
  })

  it('usa MP3 si no soporta AAC pero sí MP3', () => {
    const target = pickTranscodeTarget((mime) =>
      mime === 'audio/mpeg' ? 'probably' : '',
    )
    expect(target.extension).toBe('mp3')
    expect(target.mimeType).toBe('audio/mpeg')
  })

  it('usa WAV como último respaldo universal', () => {
    const target = pickTranscodeTarget(() => '')
    expect(target.extension).toBe('wav')
    expect(target.mimeType).toBe('audio/wav')
  })
})

describe('WasmFFmpegAdapter', () => {
  it('carga de forma lazy, monta con WORKERFS, reporta progreso y limpia el FS virtual', async () => {
    const mock = createMockFFmpeg()
    const factory = vi.fn(async () => mock)
    const adapter = new WasmFFmpegAdapter(factory)
    const onProgress = vi.fn()

    expect(adapter.isLoaded).toBe(false)
    expect(factory).not.toHaveBeenCalled()

    const file = new File([new Uint8Array([10, 20, 30])], 'pista.wma', {
      type: 'audio/x-ms-wma',
    })
    const blob = await adapter.transcodeToPlayable(file, {
      onProgress,
      probe: (mime) => (mime === 'audio/mpeg' ? 'probably' : ''),
    })

    expect(factory).toHaveBeenCalledTimes(1)
    expect(mock.mount).toHaveBeenCalledWith('WORKERFS', { files: [file] }, '/in_1')
    expect(mock.exec).toHaveBeenCalledWith(
      ['-i', '/in_1/pista.wma', '-vn', '-c:a', 'libmp3lame', '-q:a', '2', '/out_1.mp3'],
      -1,
      expect.objectContaining({ signal: undefined }),
    )
    expect(blob.type).toBe('audio/mpeg')
    expect(blob.size).toBe(4)

    // Verifica limpieza en finally
    expect(mock.deleteFile).toHaveBeenCalledWith('/out_1.mp3')
    expect(mock.unmount).toHaveBeenCalledWith('/in_1')
    expect(mock.deleteDir).toHaveBeenCalledWith('/in_1')
    expect(mock.off).toHaveBeenCalledTimes(1)
    expect(onProgress).toHaveBeenCalledWith(
      expect.objectContaining({ stage: 'transcoding' }),
    )
  })

  it('usa escritura por bloques cuando WORKERFS no está disponible y limpia al fallar exec', async () => {
    const mock = createMockFFmpeg({
      mount: vi.fn(async () => {
        throw new Error('WORKERFS not supported')
      }),
      exec: vi.fn(async () => 1),
    })
    const adapter = new WasmFFmpegAdapter(async () => mock)
    const file = new File([new Uint8Array([1, 2, 3, 4])], 'tema.ape', {
      type: 'audio/x-ape',
    })

    await expect(
      adapter.transcodeToPlayable(file, { probe: () => '' }),
    ).rejects.toThrow('código de error 1')

    expect(mock.open).toHaveBeenCalledWith('/in_1.ape', 'w', expect.any(Object))
    expect(mock.write).toHaveBeenCalledTimes(1)
    expect(mock.close).toHaveBeenCalledWith(42)
    expect(mock.deleteFile).toHaveBeenCalledWith('/in_1.ape')
    expect(mock.deleteFile).toHaveBeenCalledWith('/out_1.wav')
  })

  it('respeta AbortSignal antes de iniciar y no descarga el core', async () => {
    const factory = vi.fn(async () => createMockFFmpeg())
    const adapter = new WasmFFmpegAdapter(factory)
    const controller = new AbortController()
    controller.abort()

    const file = new File(['x'], 'cancelado.wma', { type: 'audio/x-ms-wma' })
    await expect(
      adapter.transcodeToPlayable(file, { signal: controller.signal }),
    ).rejects.toMatchObject({ name: 'AbortError' })

    expect(factory).not.toHaveBeenCalled()
  })
})
