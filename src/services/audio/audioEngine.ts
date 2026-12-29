import type { AudioEngineSnapshot } from '../../types/audio'

export type AudioEngineListener = (snapshot: AudioEngineSnapshot) => void

export interface AudioEngineCallbacks {
  onUpdate: AudioEngineListener
  onEnded: () => void
  onError: (message: string) => void
  onMetadata?: (durationSec: number) => void
}

/**
 * Motor de reproducción nativa basado en HTMLAudioElement + Object URLs.
 * Al usar URL.createObjectURL(file), el navegador lee bajo demanda desde el
 * archivo local seleccionado sin volcar todo el audio en memoria RAM.
 */
export class NativeAudioEngine {
  private readonly audio: HTMLAudioElement
  private activeObjectUrl: string | null = null
  private callbacks: AudioEngineCallbacks | null = null
  private readonly boundHandlers: {
    timeupdate: () => void
    play: () => void
    pause: () => void
    volumechange: () => void
    loadedmetadata: () => void
    ended: () => void
    error: () => void
  }

  constructor(audioElement?: HTMLAudioElement) {
    this.audio = audioElement ?? new Audio()
    this.audio.preload = 'metadata'
    this.boundHandlers = {
      timeupdate: () => this.emitSnapshot(),
      play: () => this.emitSnapshot(),
      pause: () => this.emitSnapshot(),
      volumechange: () => this.emitSnapshot(),
      loadedmetadata: () => {
        if (Number.isFinite(this.audio.duration)) {
          this.callbacks?.onMetadata?.(this.audio.duration)
        }
        this.emitSnapshot()
      },
      ended: () => {
        this.emitSnapshot()
        this.callbacks?.onEnded()
      },
      error: () => {
        // Al detener y limpiar el src manualmente, algunos navegadores emiten un error vacío.
        if (!this.audio.getAttribute('src') && !this.activeObjectUrl) {
          return
        }
        this.callbacks?.onError(
          'No se pudo reproducir este archivo de forma nativa. En la Etapa 3 se activará FFmpeg.wasm como respaldo.',
        )
      },
    }
    this.attachEvents()
  }

  subscribe(callbacks: AudioEngineCallbacks): () => void {
    this.callbacks = callbacks
    this.emitSnapshot()
    return () => {
      if (this.callbacks === callbacks) {
        this.callbacks = null
      }
    }
  }

  async loadSource(source: Blob | File): Promise<void> {
    this.revokeActiveUrl()
    const objectUrl = URL.createObjectURL(source)
    this.activeObjectUrl = objectUrl
    this.audio.src = objectUrl
    this.audio.load()
    this.emitSnapshot()
  }

  async loadFile(file: File): Promise<void> {
    await this.loadSource(file)
  }

  async play(): Promise<void> {
    await this.audio.play()
    this.emitSnapshot()
  }

  pause(): void {
    this.audio.pause()
    this.emitSnapshot()
  }

  seek(timeSec: number): void {
    if (!Number.isFinite(timeSec)) return
    const max = Number.isFinite(this.audio.duration) ? this.audio.duration : timeSec
    this.audio.currentTime = Math.max(0, Math.min(timeSec, max))
    this.emitSnapshot()
  }

  setVolume(volume: number): void {
    const clamped = Math.max(0, Math.min(1, volume))
    this.audio.volume = clamped
    if (clamped > 0 && this.audio.muted) {
      this.audio.muted = false
    }
    this.emitSnapshot()
  }

  toggleMute(): void {
    this.audio.muted = !this.audio.muted
    this.emitSnapshot()
  }

  stop(): void {
    this.revokeActiveUrl()
    this.audio.pause()
    this.audio.removeAttribute('src')
    this.audio.load()
    this.emitSnapshot()
  }

  destroy(): void {
    this.stop()
    this.detachEvents()
    this.callbacks = null
  }

  private revokeActiveUrl(): void {
    if (this.activeObjectUrl) {
      URL.revokeObjectURL(this.activeObjectUrl)
      this.activeObjectUrl = null
    }
  }

  private emitSnapshot(): void {
    if (!this.callbacks) return
    this.callbacks.onUpdate({
      currentTimeSec: Number.isFinite(this.audio.currentTime) ? this.audio.currentTime : 0,
      durationSec: Number.isFinite(this.audio.duration) ? this.audio.duration : 0,
      isPlaying: !this.audio.paused && !this.audio.ended,
      volume: this.audio.volume,
      isMuted: this.audio.muted,
    })
  }

  private attachEvents(): void {
    this.audio.addEventListener('timeupdate', this.boundHandlers.timeupdate)
    this.audio.addEventListener('play', this.boundHandlers.play)
    this.audio.addEventListener('pause', this.boundHandlers.pause)
    this.audio.addEventListener('volumechange', this.boundHandlers.volumechange)
    this.audio.addEventListener('loadedmetadata', this.boundHandlers.loadedmetadata)
    this.audio.addEventListener('ended', this.boundHandlers.ended)
    this.audio.addEventListener('error', this.boundHandlers.error)
  }

  private detachEvents(): void {
    this.audio.removeEventListener('timeupdate', this.boundHandlers.timeupdate)
    this.audio.removeEventListener('play', this.boundHandlers.play)
    this.audio.removeEventListener('pause', this.boundHandlers.pause)
    this.audio.removeEventListener('volumechange', this.boundHandlers.volumechange)
    this.audio.removeEventListener('loadedmetadata', this.boundHandlers.loadedmetadata)
    this.audio.removeEventListener('ended', this.boundHandlers.ended)
    this.audio.removeEventListener('error', this.boundHandlers.error)
  }
}

export const audioEngine = new NativeAudioEngine()
