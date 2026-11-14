import { AlertTriangle, RefreshCw, Settings } from "lucide-react";
import type { AuraUiError, HealthStatus } from "../types";

interface ServerStatusBannerProps {
  health: HealthStatus | null;
  error: AuraUiError | null;
  onRetry: () => void;
  onOpenSettings: () => void;
  onDismissError: () => void;
}

export function ServerStatusBanner({
  health,
  error,
  onRetry,
  onOpenSettings,
  onDismissError,
}: ServerStatusBannerProps) {
  const showOfflineHealth = health !== null && !health.ok;
  if (!showOfflineHealth && !error) {
    return null;
  }

  const isError =
    showOfflineHealth ||
    error?.kind === "offline" ||
    error?.kind === "server_unavailable" ||
    error?.kind === "stream" ||
    error?.kind === "unauthorized";

  const message = error
    ? error.message
    : health?.message ?? "Serveur AURA injoignable.";

  return (
    <div
      className={`aura-banner ${isError ? "aura-banner-error" : "aura-banner-warn"}`}
      role="alert"
    >
      <div style={{ display: "flex", alignItems: "center", gap: 10, minWidth: 0 }}>
        <AlertTriangle size={16} style={{ flexShrink: 0 }} />
        <span className="aura-ellipsis">{message}</span>
      </div>
      <div style={{ display: "flex", alignItems: "center", gap: 8, flexShrink: 0 }}>
        <button type="button" className="aura-btn-secondary" onClick={onRetry}>
          <RefreshCw size={13} />
          Reessayer
        </button>
        <button type="button" className="aura-btn-secondary" onClick={onOpenSettings}>
          <Settings size={13} />
          Parametres
        </button>
        {error && (
          <button
            type="button"
            className="aura-btn-secondary"
            onClick={onDismissError}
          >
            Fermer
          </button>
        )}
      </div>
    </div>
  );
}
