import { useEffect } from "react";
import { createPortal } from "react-dom";
import { ArrowDownToLine, AlertTriangle, RefreshCw, ShieldAlert, X } from "lucide-react";
import type { UpdateCheckResult, UpdateProgressEvent } from "../types";
import { formatBytes } from "../utils/formatters";

interface UpdateModalProps {
  open: boolean;
  checkResult: UpdateCheckResult | null;
  downloading: boolean;
  progress: UpdateProgressEvent | null;
  errorMessage: string | null;
  onStartInstall: () => void;
  onDismiss: () => void;
}

export function UpdateModal({
  open,
  checkResult,
  downloading,
  progress,
  errorMessage,
  onStartInstall,
  onDismiss,
}: UpdateModalProps) {
  const latest = checkResult?.latest ?? null;
  const isMandatory = Boolean(checkResult?.is_mandatory);

  useEffect(() => {
    if (!open || isMandatory || downloading) return;
    const handleKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        onDismiss();
      }
    };
    window.addEventListener("keydown", handleKey);
    return () => window.removeEventListener("keydown", handleKey);
  }, [open, isMandatory, downloading, onDismiss]);

  if (!open || !latest) return null;

  const pct = progress ? Math.round(Math.min(1, Math.max(0, progress.progress)) * 100) : 0;

  return createPortal(
    <div
      className="aura-modal-backdrop"
      role="dialog"
      aria-modal="true"
      aria-labelledby="aura-update-modal-title"
      onClick={() => {
        if (!isMandatory && !downloading) onDismiss();
      }}
    >
      <div className="aura-modal-card" onClick={(e) => e.stopPropagation()}>
        <div className="aura-modal-header">
          <div style={{ display: "flex", alignItems: "center", gap: 10, minWidth: 0 }}>
            {isMandatory ? (
              <ShieldAlert size={20} color="#FF5252" style={{ flexShrink: 0 }} />
            ) : (
              <ArrowDownToLine size={20} color="#FF6B00" style={{ flexShrink: 0 }} />
            )}
            <div style={{ minWidth: 0 }}>
              <h2 id="aura-update-modal-title" className="aura-modal-title aura-ellipsis">
                Mise à jour AURA v{latest.version_name}
              </h2>
              <div className="aura-tabular" style={{ fontSize: 12, color: "var(--aura-text-secondary)" }}>
                Version actuelle : v{checkResult?.current_version_name ?? "0.1.0"} → v{latest.version_name}
              </div>
            </div>
          </div>

          {!isMandatory && !downloading && (
            <button
              type="button"
              className="aura-subtle-icon-btn"
              title="Fermer"
              aria-label="Fermer"
              onClick={onDismiss}
            >
              <X size={15} />
            </button>
          )}
        </div>

        {isMandatory && (
          <div className="aura-modal-alert warn">
            Cette mise à jour est requise pour maintenir la compatibilité avec le serveur AURA.
          </div>
        )}

        <div className="aura-update-notes">
          <div
            style={{
              fontSize: 11,
              fontWeight: 700,
              textTransform: "uppercase",
              letterSpacing: "0.05em",
              color: "var(--aura-text-muted)",
              marginBottom: 6,
            }}
          >
            Nouveautés
          </div>
          <p style={{ fontSize: 13, color: "var(--aura-text-primary)", lineHeight: 1.5, whiteSpace: "pre-line" }}>
            {latest.release_notes?.trim() || "Améliorations de stabilité, fluidité et corrections."}
          </p>
        </div>

        {downloading && (
          <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
            <div style={{ display: "flex", justifyContent: "space-between", fontSize: 12 }} className="aura-tabular">
              <span style={{ color: "var(--aura-text-secondary)" }}>
                Téléchargement et vérification SHA-256...
              </span>
              <span style={{ fontWeight: 700 }}>{pct}%</span>
            </div>
            <div className="aura-mix-progress-track">
              <div className="aura-mix-progress-fill" style={{ width: `${pct}%` }} />
            </div>
            {progress && (
              <div className="aura-tabular" style={{ fontSize: 11.5, color: "var(--aura-text-muted)" }}>
                {formatBytes(progress.downloaded_bytes)}
                {progress.total_bytes ? ` / ${formatBytes(progress.total_bytes)}` : ""}
              </div>
            )}
          </div>
        )}

        {errorMessage && (
          <div className="aura-modal-alert error">
            <AlertTriangle size={15} style={{ flexShrink: 0 }} />
            <span>{errorMessage}</span>
          </div>
        )}

        <div className="aura-modal-footer">
          {!isMandatory && !downloading && (
            <button type="button" className="aura-pill-btn" onClick={onDismiss}>
              Plus tard
            </button>
          )}
          <button
            type="button"
            className="aura-pill-btn accent"
            disabled={downloading}
            onClick={onStartInstall}
          >
            {errorMessage ? <RefreshCw size={13} /> : <ArrowDownToLine size={13} />}
            {downloading
              ? "Installation..."
              : errorMessage
                ? "Réessayer"
                : "Télécharger et installer"}
          </button>
        </div>
      </div>
    </div>,
    document.body,
  );
}
