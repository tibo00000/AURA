import { useEffect, useState, type RefObject } from "react";
import { getCurrentWindow } from "@tauri-apps/api/window";
import {
  ChevronLeft,
  ChevronRight,
  Copy,
  Home,
  Minus,
  Search,
  Square,
  X,
} from "lucide-react";
import { isTauriRuntime } from "../api/tauriBridge";

interface TitleBarProps {
  isHomeActive: boolean;
  isSettingsActive: boolean;
  canGoBack: boolean;
  canGoForward: boolean;
  searchQuery: string;
  userEmail: string | null;
  searchInputRef: RefObject<HTMLInputElement | null>;
  onNavigateHome: () => void;
  onNavigateSettings: () => void;
  onGoBack: () => void;
  onGoForward: () => void;
  onSearchChange: (value: string) => void;
  onSearchSubmit?: (value: string) => void;
  onSearchFocus: () => void;
  onClearSearch: () => void;
}

export function TitleBar({
  isHomeActive,
  isSettingsActive,
  canGoBack,
  canGoForward,
  searchQuery,
  userEmail,
  searchInputRef,
  onNavigateHome,
  onNavigateSettings,
  onGoBack,
  onGoForward,
  onSearchChange,
  onSearchSubmit,
  onSearchFocus,
  onClearSearch,
}: TitleBarProps) {
  const [isMaximized, setIsMaximized] = useState(false);

  useEffect(() => {
    if (!isTauriRuntime()) return;
    const win = getCurrentWindow();
    win.isMaximized().then(setIsMaximized).catch(() => {});
    const unlistenPromise = win.onResized(() => {
      win.isMaximized().then(setIsMaximized).catch(() => {});
    });
    return () => {
      unlistenPromise.then((fn) => fn()).catch(() => {});
    };
  }, []);

  const avatarInitial = (userEmail?.trim()[0] || "A").toUpperCase();

  return (
    <header className="aura-topbar">
      <div className="aura-topbar-left">
        <button
          type="button"
          className="aura-brand-btn"
          title="Accueil AURA"
          aria-label="Accueil AURA"
          onClick={onNavigateHome}
        >
          <img
            src="/aura_logo_trimmed.png"
            alt="AURA"
            style={{ width: 22, height: 22, objectFit: "contain" }}
          />
        </button>

        <button
          type="button"
          className="aura-nav-arrow"
          title="Précédent (Alt+Gauche)"
          aria-label="Précédent"
          disabled={!canGoBack}
          onClick={onGoBack}
        >
          <ChevronLeft size={16} />
        </button>

        <button
          type="button"
          className="aura-nav-arrow"
          title="Suivant (Alt+Droite)"
          aria-label="Suivant"
          disabled={!canGoForward}
          onClick={onGoForward}
        >
          <ChevronRight size={16} />
        </button>

        <div className="aura-drag-spacer" data-tauri-drag-region />
      </div>

      <div className="aura-topbar-center">
        <div className="aura-drag-spacer" data-tauri-drag-region />

        <button
          type="button"
          className={`aura-home-circle ${isHomeActive ? "active" : ""}`}
          title="Accueil"
          aria-label="Accueil"
          onClick={onNavigateHome}
        >
          <Home size={17} />
        </button>

        <div className="aura-search-pill">
          <Search size={15} color="#B3B3B3" style={{ flexShrink: 0 }} />
          <input
            ref={searchInputRef}
            type="search"
            className="aura-search-input"
            placeholder="Que souhaitez-vous écouter ?"
            aria-label="Rechercher un titre, un artiste ou un album"
            autoComplete="off"
            autoCorrect="off"
            autoCapitalize="off"
            spellCheck={false}
            value={searchQuery}
            onFocus={onSearchFocus}
            onChange={(e) => onSearchChange(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === "Enter" && searchQuery.trim()) {
                onSearchSubmit?.(searchQuery.trim());
              }
            }}
          />
          {searchQuery ? (
            <button
              type="button"
              className="aura-subtle-icon-btn"
              style={{ width: 22, height: 22 }}
              title="Effacer la recherche"
              aria-label="Effacer la recherche"
              onClick={onClearSearch}
            >
              <X size={13} />
            </button>
          ) : (
            <span className="aura-search-shortcut" aria-hidden="true">
              Ctrl K
            </span>
          )}
        </div>

        <div className="aura-drag-spacer" data-tauri-drag-region />
      </div>

      <div className="aura-topbar-right">
        <div className="aura-drag-spacer" data-tauri-drag-region />

        <button
          type="button"
          className={`aura-avatar-btn ${isSettingsActive ? "active" : ""}`}
          title="Compte & Parametres"
          aria-label="Compte et Parametres"
          onClick={onNavigateSettings}
        >
          {avatarInitial}
        </button>

        <button
          type="button"
          className="aura-win-btn"
          title="Reduire"
          aria-label="Reduire"
          onClick={() => {
            if (isTauriRuntime()) {
              getCurrentWindow().minimize().catch(() => {});
            }
          }}
        >
          <Minus size={13} />
        </button>

        <button
          type="button"
          className="aura-win-btn"
          title={isMaximized ? "Restaurer" : "Agrandir"}
          aria-label={isMaximized ? "Restaurer" : "Agrandir"}
          onClick={() => {
            if (isTauriRuntime()) {
              getCurrentWindow().toggleMaximize().catch(() => {});
            }
          }}
        >
          {isMaximized ? <Copy size={12} /> : <Square size={12} />}
        </button>

        <button
          type="button"
          className="aura-win-btn close"
          title="Masquer dans la barre systeme"
          aria-label="Fermer"
          onClick={() => {
            if (isTauriRuntime()) {
              getCurrentWindow().close().catch(() => {});
            }
          }}
        >
          <X size={14} />
        </button>
      </div>
    </header>
  );
}
