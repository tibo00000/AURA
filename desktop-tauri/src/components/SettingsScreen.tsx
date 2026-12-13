import { useState } from "react";
import {
  Activity,
  ArrowDownToLine,
  ChevronDown,
  Cookie,
  DatabaseZap,
  LogIn,
  LogOut,
  RefreshCw,
  Shield,
} from "lucide-react";
import type {
  CacheStats,
  HealthStatus,
  PublicAppConfig,
  SessionStatus,
  UpdateCheckResult,
} from "../types";
import { formatBytes } from "../utils/formatters";

export interface SettingsUpdateState {
  checking: boolean;
  checkResult: UpdateCheckResult | null;
  checkedOnce: boolean;
  error: string | null;
}

interface SettingsScreenProps {
  config: PublicAppConfig | null;
  session: SessionStatus | null;
  health: HealthStatus | null;
  cacheStats: CacheStats | null;
  authBusy: boolean;
  syncingLibrary: boolean;
  updateState: SettingsUpdateState;
  onRefreshLibrary: () => Promise<void>;
  onCheckHealth: () => Promise<void>;
  onLogin: (email: string, password: string) => Promise<void>;
  onLogout: () => Promise<void>;
  onClearCache: () => Promise<void>;
  onCheckUpdate: () => Promise<void>;
  onOpenUpdateModal: () => void;
  onUploadYoutubeCookies: (cookiesText: string) => Promise<void>;
}

function formatConfigSourceLabel(source?: string | null): string {
  switch (source) {
    case "embedded":
      return "Intégrée à l'application";
    case "vault":
      return "Coffre sécurisé DPAPI";
    case "env":
      return "Variables d'environnement";
    case "local.properties":
      return "Fichier local.properties";
    default:
      return "Non configurée";
  }
}

export function SettingsScreen({
  config,
  session,
  health,
  cacheStats,
  authBusy,
  syncingLibrary,
  updateState,
  onRefreshLibrary,
  onCheckHealth,
  onLogin,
  onLogout,
  onClearCache,
  onCheckUpdate,
  onOpenUpdateModal,
  onUploadYoutubeCookies,
}: SettingsScreenProps) {
  const [email, setEmail] = useState(session?.email ?? "");
  const [password, setPassword] = useState("");
  const [youtubeOpen, setYoutubeOpen] = useState(false);
  const [cookiesText, setCookiesText] = useState("");
  const [uploadingCookies, setUploadingCookies] = useState(false);
  const [cookiesStatus, setCookiesStatus] = useState<{ ok: boolean; text: string } | null>(
    null,
  );

  const handleLogin = async (e: React.FormEvent) => {
    e.preventDefault();
    await onLogin(email, password);
    setPassword("");
  };

  const handleSendCookies = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!cookiesText.trim() || uploadingCookies) return;
    setUploadingCookies(true);
    setCookiesStatus(null);
    try {
      await onUploadYoutubeCookies(cookiesText);
      setCookiesText("");
      setCookiesStatus({ ok: true, text: "Session YouTube mise à jour sur le Cloud." });
    } catch (err) {
      const msg =
        typeof err === "object" && err !== null && "message" in err
          ? String((err as { message: unknown }).message)
          : "Impossible d'envoyer la session YouTube.";
      setCookiesStatus({ ok: false, text: msg });
    } finally {
      setUploadingCookies(false);
    }
  };

  const currentVersion = updateState.checkResult?.current_version_name ?? "0.1.0";
  const latest = updateState.checkResult?.latest ?? null;
  const updateAvailable = Boolean(updateState.checkResult?.update_available && latest);

  return (
    <div className="aura-center-scroll aura-scroll">
      <div className="aura-settings-body">
        <div>
          <h1 style={{ fontSize: 24, fontWeight: 800, letterSpacing: "-0.02em" }}>
            Paramètres
          </h1>
          <p style={{ fontSize: 12.5, color: "var(--aura-text-secondary)", marginTop: 3 }}>
            Compte Cloud sécurisé, mises à jour à distance, accès YouTube et cache audio.
          </p>
        </div>

        <section className="aura-surface-card">
          <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
            <Shield size={16} color="#FF6B00" />
            <h2 style={{ fontSize: 15, fontWeight: 700 }}>
              Mon compte AURA Cloud (Windows DPAPI)
            </h2>
          </div>

          {session?.is_authenticated ? (
            <div
              style={{
                display: "flex",
                alignItems: "center",
                justifyContent: "space-between",
                flexWrap: "wrap",
                gap: 12,
              }}
            >
              <div>
                <div style={{ fontSize: 13.5, fontWeight: 600 }}>
                  Connecté : {session.email || session.user_id}
                </div>
                <div
                  style={{
                    fontSize: 12,
                    color: "var(--aura-text-secondary)",
                    marginTop: 2,
                  }}
                >
                  Identifiant : {session.user_id} • Coffre chiffré DPAPI
                </div>
              </div>
              <div style={{ display: "flex", alignItems: "center", gap: 8, flexWrap: "wrap" }}>
                <button
                  type="button"
                  className="aura-pill-btn"
                  disabled={syncingLibrary}
                  onClick={() => void onRefreshLibrary()}
                >
                  <RefreshCw size={13} className={syncingLibrary ? "aura-spin" : ""} />
                  {syncingLibrary ? "Synchronisation..." : "Synchroniser"}
                </button>
                <button
                  type="button"
                  className="aura-pill-btn"
                  onClick={() => void onLogout()}
                >
                  <LogOut size={13} />
                  Se déconnecter
                </button>
              </div>
            </div>
          ) : (
            <form
              onSubmit={handleLogin}
              style={{ display: "grid", gap: 12, maxWidth: 460 }}
            >
              <div>
                <label className="aura-field-label" htmlFor="settings-email">
                  Email AURA / Supabase
                </label>
                <input
                  id="settings-email"
                  type="email"
                  required
                  className="aura-input-field"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  placeholder="nom@exemple.com"
                />
              </div>
              <div>
                <label className="aura-field-label" htmlFor="settings-password">
                  Mot de passe
                </label>
                <input
                  id="settings-password"
                  type="password"
                  required
                  className="aura-input-field"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  placeholder="Mot de passe"
                />
              </div>
              <div>
                <button
                  type="submit"
                  className="aura-pill-btn accent"
                  disabled={authBusy}
                >
                  <LogIn size={13} />
                  {authBusy ? "Authentification..." : "Connexion sécurisée"}
                </button>
              </div>
            </form>
          )}
        </section>

        <section className="aura-surface-card">
          <div
            style={{
              display: "flex",
              alignItems: "center",
              justifyContent: "space-between",
              flexWrap: "wrap",
              gap: 12,
            }}
          >
            <div style={{ display: "flex", alignItems: "center", gap: 10 }}>
              <ArrowDownToLine size={17} color="#FF6B00" />
              <div>
                <div style={{ fontSize: 15, fontWeight: 700 }}>
                  Mises à jour à distance
                </div>
                <div
                  className="aura-tabular"
                  style={{
                    fontSize: 12,
                    color: "var(--aura-text-secondary)",
                    marginTop: 2,
                  }}
                >
                  Version installée : AURA v{currentVersion}
                  {updateAvailable && latest
                    ? ` • Nouvelle version v${latest.version_name} disponible`
                    : updateState.checkedOnce && !updateState.error
                      ? " • À jour"
                      : ""}
                </div>
              </div>
            </div>

            <div style={{ display: "flex", alignItems: "center", gap: 8, flexWrap: "wrap" }}>
              {updateAvailable && latest && (
                <button
                  type="button"
                  className="aura-pill-btn accent"
                  onClick={onOpenUpdateModal}
                >
                  <ArrowDownToLine size={13} />
                  Installer v{latest.version_name}
                </button>
              )}
              <button
                type="button"
                className="aura-pill-btn"
                disabled={updateState.checking}
                onClick={() => void onCheckUpdate()}
              >
                <RefreshCw size={13} className={updateState.checking ? "aura-spin" : ""} />
                {updateState.checking ? "Vérification..." : "Vérifier les mises à jour"}
              </button>
            </div>
          </div>

          {updateState.error && (
            <div
              style={{
                padding: "8px 12px",
                borderRadius: 6,
                fontSize: 12,
                background: "rgba(255, 82, 82, 0.14)",
                color: "#FFD4D4",
              }}
            >
              {updateState.error}
            </div>
          )}
        </section>

        <section className="aura-surface-card">
          <div
            style={{
              display: "flex",
              alignItems: "center",
              justifyContent: "space-between",
              flexWrap: "wrap",
              gap: 10,
            }}
          >
            <div style={{ display: "flex", alignItems: "center", gap: 10 }}>
              <Cookie size={17} color="#FF6B00" />
              <div>
                <div style={{ fontSize: 15, fontWeight: 700 }}>Accès YouTube</div>
                <div style={{ fontSize: 12, color: "var(--aura-text-secondary)", marginTop: 2 }}>
                  Mettre à jour les cookies Netscape du serveur pour les téléchargements Cloud.
                </div>
              </div>
            </div>
            <button
              type="button"
              className="aura-pill-btn"
              onClick={() => setYoutubeOpen((prev) => !prev)}
            >
              <ChevronDown
                size={13}
                style={{
                  transform: youtubeOpen ? "rotate(180deg)" : "none",
                  transition: "transform 120ms ease",
                }}
              />
              {youtubeOpen ? "Masquer" : "Configurer"}
            </button>
          </div>

          {youtubeOpen && (
            <form onSubmit={handleSendCookies} style={{ display: "grid", gap: 10 }}>
              <div>
                <label className="aura-field-label" htmlFor="settings-yt-cookies">
                  Session au format Netscape
                </label>
                <textarea
                  id="settings-yt-cookies"
                  rows={5}
                  className="aura-input-field"
                  style={{ resize: "vertical", fontFamily: "monospace", fontSize: 11.5 }}
                  value={cookiesText}
                  onChange={(e) => setCookiesText(e.target.value)}
                  disabled={!session?.is_authenticated || uploadingCookies}
                  placeholder="# Netscape HTTP Cookie File..."
                />
              </div>

              {!session?.is_authenticated && (
                <div style={{ fontSize: 12, color: "var(--aura-text-muted)" }}>
                  Connectez-vous à votre compte AURA pour envoyer une session YouTube.
                </div>
              )}

              {cookiesStatus && (
                <div
                  style={{
                    padding: "8px 12px",
                    borderRadius: 6,
                    fontSize: 12,
                    background: cookiesStatus.ok
                      ? "rgba(0, 230, 118, 0.1)"
                      : "rgba(255, 82, 82, 0.14)",
                    color: cookiesStatus.ok ? "#00E676" : "#FFD4D4",
                  }}
                >
                  {cookiesStatus.text}
                </div>
              )}

              <div style={{ display: "flex", alignItems: "center", gap: 10 }}>
                <button
                  type="submit"
                  className="aura-pill-btn active"
                  disabled={
                    !session?.is_authenticated || uploadingCookies || !cookiesText.trim()
                  }
                >
                  {uploadingCookies ? "Envoi..." : "Envoyer la session"}
                </button>
              </div>
            </form>
          )}
        </section>

        <section
          className="aura-surface-card"
          style={{
            flexDirection: "row",
            alignItems: "center",
            justifyContent: "space-between",
            flexWrap: "wrap",
          }}
        >
          <div style={{ display: "flex", alignItems: "center", gap: 10 }}>
            <DatabaseZap size={18} color="#FF6B00" />
            <div>
              <div style={{ fontSize: 14, fontWeight: 700 }}>
                Cache de streaming éphémère
              </div>
              <div
                className="aura-tabular"
                style={{
                  fontSize: 12,
                  color: "var(--aura-text-secondary)",
                  marginTop: 2,
                }}
              >
                {cacheStats
                  ? `${cacheStats.file_count} fichier(s) • ${formatBytes(cacheStats.total_bytes)} / ${formatBytes(cacheStats.max_bytes)} (cloisonné par compte)`
                  : "Aucun cache actif"}
              </div>
            </div>
          </div>
          <button
            type="button"
            className="aura-pill-btn"
            onClick={() => void onClearCache()}
          >
            Vider le cache audio
          </button>
        </section>

        <section className="aura-surface-card">
          <div style={{ fontSize: 14, fontWeight: 700 }}>Raccourcis clavier</div>
          <div
            style={{
              display: "grid",
              gridTemplateColumns: "repeat(2, minmax(0, 1fr))",
              gap: "8px 18px",
              fontSize: 12,
              color: "var(--aura-text-secondary)",
            }}
          >
            <div>
              <strong style={{ color: "#FFFFFF" }}>Espace</strong> — Lecture / Pause
            </div>
            <div>
              <strong style={{ color: "#FFFFFF" }}>Ctrl + K</strong> — Recherche globale
            </div>
            <div>
              <strong style={{ color: "#FFFFFF" }}>Ctrl + Shift + Q</strong> — File
              d&apos;attente
            </div>
            <div>
              <strong style={{ color: "#FFFFFF" }}>Alt + Gauche / Droite</strong> —
              Historique
            </div>
          </div>
        </section>

        <details className="aura-surface-card aura-diagnostic-details">
          <summary className="aura-diagnostic-summary">
            <span style={{ display: "inline-flex", alignItems: "center", gap: 8 }}>
              <Activity size={15} color="#FF6B00" />
              Diagnostic serveur
            </span>
            <span style={{ fontSize: 12, color: "var(--aura-text-secondary)", fontWeight: 500 }}>
              {health ? (health.ok ? `En ligne (${health.latency_ms} ms)` : "Hors ligne") : "—"}
            </span>
          </summary>

          <div
            style={{
              display: "flex",
              flexDirection: "column",
              gap: 10,
              marginTop: 12,
              fontSize: 12.5,
              color: "var(--aura-text-secondary)",
            }}
          >
            <div>
              Configuration active :{" "}
              <strong style={{ color: "#FFFFFF" }}>
                {formatConfigSourceLabel(config?.config_source)}
              </strong>
            </div>
            {config?.api_base_url && (
              <div className="aura-ellipsis">
                Endpoint : <span style={{ color: "#FFFFFF" }}>{config.api_base_url}</span>
              </div>
            )}
            {health && (
              <div
                className="aura-tabular"
                style={{
                  padding: "8px 12px",
                  borderRadius: 6,
                  fontSize: 12,
                  background: health.ok
                    ? "rgba(0, 230, 118, 0.1)"
                    : "rgba(255, 82, 82, 0.14)",
                  color: health.ok ? "#00E676" : "#FFD4D4",
                }}
              >
                {health.ok
                  ? `En ligne (${health.service}, ${health.latency_ms} ms)`
                  : `Indisponible : ${health.message}`}
              </div>
            )}
            <div>
              <button
                type="button"
                className="aura-pill-btn"
                onClick={() => void onCheckHealth()}
              >
                Tester la connexion
              </button>
            </div>
          </div>
        </details>
      </div>
    </div>
  );
}
