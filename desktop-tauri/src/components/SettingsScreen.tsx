import { useEffect, useState } from "react";
import { Activity, DatabaseZap, LogIn, LogOut, Save, Shield } from "lucide-react";
import type {
  AppConfigInput,
  CacheStats,
  HealthStatus,
  PublicAppConfig,
  SessionStatus,
} from "../types";
import { formatBytes } from "../utils/formatters";

interface SettingsScreenProps {
  config: PublicAppConfig | null;
  session: SessionStatus | null;
  health: HealthStatus | null;
  cacheStats: CacheStats | null;
  authBusy: boolean;
  onSaveConfig: (input: AppConfigInput) => Promise<void>;
  onCheckHealth: () => Promise<void>;
  onLogin: (email: string, password: string) => Promise<void>;
  onLogout: () => Promise<void>;
  onClearCache: () => Promise<void>;
}

export function SettingsScreen({
  config,
  session,
  health,
  cacheStats,
  authBusy,
  onSaveConfig,
  onCheckHealth,
  onLogin,
  onLogout,
  onClearCache,
}: SettingsScreenProps) {
  const [apiBaseUrl, setApiBaseUrl] = useState(config?.api_base_url ?? "");
  const [supabaseUrl, setSupabaseUrl] = useState(config?.supabase_url ?? "");
  const [supabaseAnonKey, setSupabaseAnonKey] = useState("");
  const [email, setEmail] = useState(session?.email ?? "");
  const [password, setPassword] = useState("");
  const [savingConfig, setSavingConfig] = useState(false);
  const [configSavedFeedback, setConfigSavedFeedback] = useState(false);

  useEffect(() => {
    if (config) {
      setApiBaseUrl(config.api_base_url);
      setSupabaseUrl(config.supabase_url);
    }
  }, [config]);

  const handleSaveConfig = async (e: React.FormEvent) => {
    e.preventDefault();
    setSavingConfig(true);
    setConfigSavedFeedback(false);
    try {
      await onSaveConfig({
        api_base_url: apiBaseUrl,
        supabase_url: supabaseUrl,
        supabase_anon_key: supabaseAnonKey.trim() ? supabaseAnonKey.trim() : null,
      });
      setSupabaseAnonKey("");
      setConfigSavedFeedback(true);
    } finally {
      setSavingConfig(false);
    }
  };

  const handleLogin = async (e: React.FormEvent) => {
    e.preventDefault();
    await onLogin(email, password);
    setPassword("");
  };

  return (
    <div className="aura-center-scroll aura-scroll">
      <div className="aura-settings-body">
        <div>
          <h1 style={{ fontSize: 24, fontWeight: 800, letterSpacing: "-0.02em" }}>
            Paramètres &amp; Sécurité
          </h1>
          <p style={{ fontSize: 12.5, color: "var(--aura-text-secondary)", marginTop: 3 }}>
            Session chiffrée Windows DPAPI, endpoints Cloud et cache audio borné à 250 Mio.
          </p>
        </div>

        <section className="aura-surface-card">
          <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
            <Shield size={16} color="#FF6B00" />
            <h2 style={{ fontSize: 15, fontWeight: 700 }}>
              Compte AURA Cloud (Windows DPAPI)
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
                  Identifiant : {session.user_id} • Stockage : Windows DPAPI
                </div>
              </div>
              <button
                type="button"
                className="aura-pill-btn"
                onClick={() => void onLogout()}
              >
                <LogOut size={13} />
                Se déconnecter
              </button>
            </div>
          ) : (
            <form
              onSubmit={handleLogin}
              style={{ display: "grid", gap: 12, maxWidth: 460 }}
            >
              <div>
                <label className="aura-field-label" htmlFor="settings-email">
                  Email Supabase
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
                  {authBusy ? "Authentification..." : "Connexion securisee"}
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
              gap: 10,
            }}
          >
            <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
              <Activity size={16} color="#FF6B00" />
              <h2 style={{ fontSize: 15, fontWeight: 700 }}>
                Serveur Backend &amp; Supabase
              </h2>
            </div>
            <button
              type="button"
              className="aura-pill-btn"
              onClick={() => void onCheckHealth()}
            >
              Tester /health
            </button>
          </div>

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

          <form
            onSubmit={handleSaveConfig}
            style={{ display: "grid", gap: 12, maxWidth: 520 }}
          >
            <div>
              <label className="aura-field-label" htmlFor="cfg-api">
                URL Backend FastAPI
              </label>
              <input
                id="cfg-api"
                type="url"
                required
                className="aura-input-field"
                value={apiBaseUrl}
                onChange={(e) => setApiBaseUrl(e.target.value)}
                placeholder="https://api.aura.example"
              />
            </div>
            <div>
              <label className="aura-field-label" htmlFor="cfg-supa">
                URL Supabase Auth
              </label>
              <input
                id="cfg-supa"
                type="url"
                required
                className="aura-input-field"
                value={supabaseUrl}
                onChange={(e) => setSupabaseUrl(e.target.value)}
                placeholder="https://xxx.supabase.co"
              />
            </div>
            <div>
              <label className="aura-field-label" htmlFor="cfg-anon">
                Clé Anon Supabase (
                {config?.has_supabase_anon_key ? "déjà configurée" : "requise"})
              </label>
              <input
                id="cfg-anon"
                type="password"
                className="aura-input-field"
                value={supabaseAnonKey}
                onChange={(e) => setSupabaseAnonKey(e.target.value)}
                placeholder={
                  config?.has_supabase_anon_key
                    ? "Laisser vide pour conserver la clé existante"
                    : "Coller la clé anon publique Supabase"
                }
              />
            </div>
            <div style={{ display: "flex", alignItems: "center", gap: 10 }}>
              <button
                type="submit"
                className="aura-pill-btn active"
                disabled={savingConfig}
              >
                <Save size={13} />
                {savingConfig ? "Enregistrement..." : "Enregistrer"}
              </button>
              {configSavedFeedback && (
                <span style={{ fontSize: 12, color: "var(--aura-semantic-success)" }}>
                  Configuration enregistrée
                </span>
              )}
            </div>
          </form>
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
      </div>
    </div>
  );
}
