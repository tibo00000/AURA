import { Heart, Home, Library, LogOut, Search, Settings, Cloud } from "lucide-react";
import type { DesktopNavTab, SessionStatus } from "../types";

interface SidebarProps {
  activeTab: DesktopNavTab;
  onSelectTab: (tab: DesktopNavTab) => void;
  session: SessionStatus | null;
  trackCount: number;
  favoriteCount: number;
  onLogout: () => void;
}

const NAV_ITEMS: Array<{
  id: DesktopNavTab;
  label: string;
  Icon: typeof Home;
}> = [
  { id: "home", label: "Accueil", Icon: Home },
  { id: "library", label: "Bibliotheque Cloud", Icon: Library },
  { id: "search", label: "Recherche", Icon: Search },
  { id: "favorites", label: "Favoris", Icon: Heart },
  { id: "settings", label: "Parametres", Icon: Settings },
];

export function Sidebar({
  activeTab,
  onSelectTab,
  session,
  trackCount,
  favoriteCount,
  onLogout,
}: SidebarProps) {
  return (
    <aside className="aura-sidebar">
      <div className="aura-brand">
        <img src="/aura_logo_trimmed.png" alt="Logo AURA" />
        <div>
          <div className="aura-brand-title">AURA</div>
          <div className="aura-brand-sub">Online-Only Cloud</div>
        </div>
      </div>

      <nav className="aura-nav-list" aria-label="Navigation principale">
        {NAV_ITEMS.map(({ id, label, Icon }) => (
          <button
            key={id}
            type="button"
            className={`aura-nav-btn ${activeTab === id ? "active" : ""}`}
            onClick={() => onSelectTab(id)}
          >
            <Icon size={18} />
            <span style={{ flex: 1, textAlign: "left" }}>{label}</span>
            {id === "library" && trackCount > 0 && (
              <span style={{ fontSize: 11, color: "var(--text-muted)" }}>
                {trackCount}
              </span>
            )}
            {id === "favorites" && favoriteCount > 0 && (
              <span style={{ fontSize: 11, color: "var(--text-muted)" }}>
                {favoriteCount}
              </span>
            )}
          </button>
        ))}
      </nav>

      <div className="aura-sidebar-footer">
        <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
          <Cloud size={15} color="#FF6B00" />
          <span style={{ fontWeight: 600 }}>Session Cloud</span>
        </div>
        {session?.is_authenticated ? (
          <>
            <div className="aura-ellipsis" style={{ color: "var(--text-secondary)" }}>
              {session.email || session.user_id}
            </div>
            <button
              type="button"
              className="aura-btn-secondary"
              style={{ justifyContent: "center", marginTop: 2 }}
              onClick={onLogout}
            >
              <LogOut size={13} />
              Deconnexion
            </button>
          </>
        ) : (
          <div style={{ color: "var(--text-muted)" }}>
            Non connecte. Ouvrez Parametres ou connectez-vous pour charger le Cloud.
          </div>
        )}
      </div>
    </aside>
  );
}
