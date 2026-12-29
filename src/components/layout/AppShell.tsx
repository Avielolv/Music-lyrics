import type { ReactNode } from 'react'
import { Library, ListMusic, Mic2, X } from 'lucide-react'
import type { AppView } from '../../types/playlist'
import './AppShell.css'

interface AppShellProps {
  activeView: AppView
  onSelectView: (view: AppView) => void
  sidebar: ReactNode
  player: ReactNode
  errorMessage: string | null
  noticeMessage: string | null
  statusBanner?: ReactNode
  onDismissMessage: () => void
  children: ReactNode
}

const MOBILE_ITEMS: Array<{ id: AppView; label: string; Icon: typeof Library }> = [
  { id: 'library', label: 'Biblioteca', Icon: Library },
  { id: 'karaoke', label: 'Karaoke', Icon: Mic2 },
  { id: 'playlists', label: 'Listas', Icon: ListMusic },
]

export function AppShell({
  activeView,
  onSelectView,
  sidebar,
  player,
  errorMessage,
  noticeMessage,
  statusBanner,
  onDismissMessage,
  children,
}: AppShellProps) {
  return (
    <div className="app-shell">
      <aside className="app-shell__sidebar" aria-label="Navegación principal">
        {sidebar}
      </aside>

      <main className="app-shell__main">
        {statusBanner}
        {errorMessage && (
          <div className="app-shell__banner app-shell__banner--error" role="alert">
            <span>{errorMessage}</span>
            <button
              type="button"
              className="app-shell__banner-close"
              onClick={onDismissMessage}
              aria-label="Cerrar aviso"
            >
              <X size={16} />
            </button>
          </div>
        )}

        {!errorMessage && noticeMessage && (
          <div className="app-shell__banner app-shell__banner--warning" role="status">
            <span>{noticeMessage}</span>
            <button
              type="button"
              className="app-shell__banner-close"
              onClick={onDismissMessage}
              aria-label="Cerrar aviso"
            >
              <X size={16} />
            </button>
          </div>
        )}

        {children}
      </main>

      <footer className="app-shell__player">{player}</footer>

      <nav className="mobile-nav" aria-label="Navegación móvil">
        {MOBILE_ITEMS.map(({ id, label, Icon }) => {
          const isActive = activeView === id
          return (
            <button
              key={id}
              type="button"
              id={`mobile-nav-${id}`}
              className={`mobile-nav__btn ${isActive ? 'mobile-nav__btn--active' : ''}`}
              aria-current={isActive ? 'page' : undefined}
              onClick={() => onSelectView(id)}
            >
              <Icon size={20} strokeWidth={isActive ? 2.2 : 1.8} />
              <span>{label}</span>
            </button>
          )
        })}
      </nav>
    </div>
  )
}
