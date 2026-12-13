import { AlertTriangle, RefreshCw, Settings, X } from "lucide-react";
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

  const isWarnOnly =
    !showOfflineHealth &&
    error?.kind !== "offline" &&
    error?.kind !== "server_unavailable" &&
    error?.kind !== "stream" &&
    error?.kind !== "unauthorized";

  const rawMessage = error ? error.message : health?.message ?? "";
  const hasConnectionPrefix =
    rawMessage.toLowerCase().includes("connexion") ||
    rawMessage.toLowerCase().includes("injoignable");
  const message = rawMessage
    ? hasConnectionPrefix || error
      ? rawMessage
      : `Pas de connexion au Cloud — ${rawMessage}`
    : "Pas de connexion au Cloud AURA.";

  return (
    <div
      className={`aura-banner ${isWarnOnly ? "warn" : ""}`}
      role="alert"
    >
      <div style={{ display: "flex", alignItems: "center", gap: 9, minWidth: 0 }}>
        <AlertTriangle size={15} style={{ flexShrink: 0 }} />
        <span className="aura-ellipsis">{message}</span>
      </div>
      <div style={{ display: "flex", alignItems: "center", gap: 6, flexShrink: 0 }}>
        <button type="button" className="aura-pill-btn" onClick={onRetry}>
          <RefreshCw size={12} />
          Réessayer
        </button>
        <button type="button" className="aura-pill-btn" onClick={onOpenSettings}>
          <Settings size={12} />
          Paramètres
        </button>
        {error && (
          <button
            type="button"
            className="aura-subtle-icon-btn"
            style={{ width: 24, height: 24, color: "inherit" }}
            title="Fermer"
            aria-label="Fermer"
            onClick={onDismissError}
          >
            <X size={13} />
          </button>
        )}
      </div>
    </div>
  );
}
