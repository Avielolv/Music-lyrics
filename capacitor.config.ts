import type { CapacitorConfig } from '@capacitor/cli'

const config: CapacitorConfig = {
  appId: 'com.autolyrics.web',
  appName: 'AutoLyrics Web',
  webDir: 'dist',
  android: {
    allowMixedContent: false,
  },
}

export default config
