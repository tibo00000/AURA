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

  useEffect(() => {
    if (config) {
      setApiBaseUrl(config.api_base_url);
      setSupabaseUrl(config.supabase_url);
    }
  }, [config]);

  const handleSaveConfig = async (e: React.FormEvent) => {
    e.preventDefault();
    setSavingConfig(true);
    try {
      await onSaveConfig({
        api_base_url: apiBaseUrl,
        supabase_url: supabaseUrl,
        supabase_anon_key: supabaseAnonKey.trim() ? supabaseAnonKey.trim() : null,
      });
      setSupabaseAnonKey("");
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
    <div style={{ display: "flex", flexDirection: "column", gap: 20 }}>
      <div>
        <h1 className="aura-page-title">Parametres & Securite</h1>
        <p className="aura-page-sub">
          Configuration serveur, authentification chiffree DPAPI et cache de streaming ephemere.
        </p>
      </div>

      <div className="aura-card">
        <div style={{ display: "flex", alignItems: "center", gap: 8, marginBottom: 14 }}>
          <Shield size={17} color="#FF6B00" />
          <h2 style={{ fontSize: 16, fontWeight: 600 }}>Compte AURA Cloud</h2>
        </div>

        {session?.is_authenticated ? (
          <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", flexWrap: "wrap", gap: 12 }}>
            <div>
              <div style={{ fontSize: 14, fontWeight: 600 }}>
                Connecte en tant que {session.email || session.user_id}
              </div>
              <div style={{ fontSize: 12, color: "var(--text-muted)" }}>
                Identifiant : {session.user_id} • Stockage : Windows DPAPI
              </div>
            </div>
            <button type="button" className="aura-btn-secondary" onClick={() => void onLogout()}>
              <LogOut size={14} />
              Se deconnecter
            </button>
          </div>
        ) : (
          <form onSubmit={handleLogin} className="aura-form-grid">
            <div>
              <label className="aura-field-label" htmlFor="settings-email">Email Supabase</label>
              <input
                id="settings-email"
                type="email"
                required
                className="aura-input"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="nom@exemple.com"
              />
            </div>
            <div>
              <label className="aura-field-label" htmlFor="settings-password">Mot de passe</label>
              <input
                id="settings-password"
                type="password"
                required
                className="aura-input"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                placeholder="Mot de passe"
              />
            </div>
            <div>
              <button type="submit" className="aura-btn-primary" disabled={authBusy}>
                <LogIn size={14} />
                {authBusy ? "Authentification..." : "Connexion securisee"}
              </button>
            </div>
          </form>
        )}
      </div>

      <div className="aura-card">
        <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", marginBottom: 14, flexWrap: "wrap", gap: 10 }}>
          <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
            <Activity size={17} color="#FF6B00" />
            <h2 style={{ fontSize: 16, fontWeight: 600 }}>Serveur Backend & Supabase</h2>
          </div>
          <button type="button" className="aura-btn-secondary" onClick={() => void onCheckHealth()}>
            Tester /health
          </button>
        </div>

        {health && (
          <div
            style={{
              marginBottom: 14,
              padding: "8px 12px",
              borderRadius: 8,
              fontSize: 12,
              background: health.ok ? "rgba(0, 230, 118, 0.1)" : "rgba(255, 82, 82, 0.14)",
              color: health.ok ? "#B9F6CA" : "#FFD4D4",
            }}
          >
            {health.ok
              ? `En ligne (${health.service}, ${health.latency_ms} ms)`
              : `Indisponible : ${health.message}`}
          </div>
        )}

        <form onSubmit={handleSaveConfig} className="aura-form-grid">
          <div>
            <label className="aura-field-label" htmlFor="cfg-api">URL Backend FastAPI</label>
            <input
              id="cfg-api"
              type="url"
              required
              className="aura-input"
              value={apiBaseUrl}
              onChange={(e) => setApiBaseUrl(e.target.value)}
              placeholder="https://api.aura.example"
            />
          </div>
          <div>
            <label className="aura-field-label" htmlFor="cfg-supa">URL Supabase Auth</label>
            <input
              id="cfg-supa"
              type="url"
              required
              className="aura-input"
              value={supabaseUrl}
              onChange={(e) => setSupabaseUrl(e.target.value)}
              placeholder="https://xxx.supabase.co"
            />
          </div>
          <div>
            <label className="aura-field-label" htmlFor="cfg-anon">
              Cle Anon Supabase ({config?.has_supabase_anon_key ? "deja configuree" : "requise"})
            </label>
            <input
              id="cfg-anon"
              type="password"
              className="aura-input"
              value={supabaseAnonKey}
              onChange={(e) => setSupabaseAnonKey(e.target.value)}
              placeholder={
                config?.has_supabase_anon_key
                  ? "Laisser vide pour conserver la cle existante"
                  : "Coller la cle anon publique Supabase"
              }
            />
          </div>
          <div>
            <button type="submit" className="aura-btn-primary" disabled={savingConfig}>
              <Save size={14} />
              {savingConfig ? "Enregistrement..." : "Enregistrer la configuration"}
            </button>
          </div>
        </form>
      </div>

      <div className="aura-card" style={{ display: "flex", alignItems: "center", justifyContent: "space-between", flexWrap: "wrap", gap: 12 }}>
        <div style={{ display: "flex", alignItems: "center", gap: 10 }}>
          <DatabaseZap size={18} color="#FF6B00" />
          <div>
            <div style={{ fontSize: 15, fontWeight: 600 }}>Cache de streaming ephemere</div>
            <div style={{ fontSize: 12, color: "var(--text-muted)" }}>
              {cacheStats
                ? `${cacheStats.file_count} fichier(s) • ${formatBytes(cacheStats.total_bytes)} / ${formatBytes(cacheStats.max_bytes)} (cloisone par compte)`
                : "Aucun cache actif"}
            </div>
          </div>
        </div>
        <button type="button" className="aura-btn-secondary" onClick={() => void onClearCache()}>
          Vider le cache audio
        </button>
      </div>
    </div>
  );
}
