export interface Playlist {
  id: string
  name: string
  trackIds: string[]
  createdAt: number
  updatedAt: number
}

export type AppView = 'library' | 'karaoke' | 'playlists'
