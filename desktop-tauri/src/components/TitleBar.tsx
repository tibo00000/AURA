import { useEffect, useState } from "react";
import { getCurrentWindow } from "@tauri-apps/api/window";
import { Minus, Square, Copy, X } from "lucide-react";
import type { HealthStatus } from "../types";

interface TitleBarProps {
  health: HealthStatus | null;
  isAuthenticated: boolean;
}

export function TitleBar({ health, isAuthenticated }: TitleBarProps) {
  const [isMaximized, setIsMaximized] = useState(false);

  useEffect(() => {
    const win = getCurrentWindow();
    win.isMaximized().then(setIsMaximized).catch(() => {});
    const unlistenPromise = win.onResized(() => {
      win.isMaximized().then(setIsMaximized).catch(() => {});
    });
    return () => {
      unlistenPromise.then((fn) => fn()).catch(() => {});
    };
  }, []);

  const dotClass =
    health === null
      ? "aura-dot-warn"
      : health.ok
        ? "aura-dot-online"
        : "aura-dot-offline";

  const statusLabel =
    health === null
      ? "Verification serveur..."
      : health.ok
        ? isAuthenticated
          ? `Cloud connecte (${health.latency_ms} ms)`
          : `Serveur en ligne (${health.latency_ms} ms)`
        : "Serveur indisponible";

  return (
    <header className="aura-titlebar">
      <div className="aura-titlebar-drag" data-tauri-drag-region>
        <span style={{ fontWeight: 700, color: "#FFFFFF", letterSpacing: "0.1em" }}>
          AURA
        </span>
        <span style={{ color: "var(--hairline-dark)" }}>|</span>
        <span>Tauri (Preview) • Cloud Player</span>
        <span className="aura-titlebar-badge" data-tauri-drag-region>
          <span className={`aura-dot ${dotClass}`} />
          {statusLabel}
        </span>
      </div>
      <div className="aura-window-controls">
        <button
          type="button"
          className="aura-win-btn"
          title="Reduire"
          onClick={() => getCurrentWindow().minimize().catch(() => {})}
        >
          <Minus size={14} />
        </button>
        <button
          type="button"
          className="aura-win-btn"
          title={isMaximized ? "Restaurer" : "Agrandir"}
          onClick={() => getCurrentWindow().toggleMaximize().catch(() => {})}
        >
          {isMaximized ? <Copy size={13} /> : <Square size={13} />}
        </button>
        <button
          type="button"
          className="aura-win-btn aura-win-btn-close"
          title="Masquer dans la barre systeme"
          onClick={() => getCurrentWindow().close().catch(() => {})}
        >
          <X size={15} />
        </button>
      </div>
    </header>
  );
}
