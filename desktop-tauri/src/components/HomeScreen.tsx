import { Play, RefreshCw, ShieldCheck } from "lucide-react";
import type { CloudTrack, Playlist, SessionStatus } from "../types";
import { TrackRow } from "./TrackRow";

interface HomeScreenProps {
  session: SessionStatus | null;
  tracks: CloudTrack[];
  playlists: Playlist[];
  likedCount: number;
  loading: boolean;
  activeTrackId: string | null;
  isPlaying: boolean;
  onRefresh: () => void;
  onPlayContext: (tracks: CloudTrack[], index: number, contextType: string, contextId: string | null) => void;
  onEnqueueNext: (track: CloudTrack) => void;
  onEnqueueLast: (track: CloudTrack) => void;
  onToggleLike: (track: CloudTrack) => void;
  onOpenSettings: () => void;
  onLogin: (email: string, password: string) => Promise<void>;
  authBusy: boolean;
}

export function HomeScreen({
  session,
  tracks,
  playlists,
  likedCount,
  loading,
  activeTrackId,
  isPlaying,
  onRefresh,
  onPlayContext,
  onEnqueueNext,
  onEnqueueLast,
  onToggleLike,
  onOpenSettings,
  onLogin,
  authBusy,
}: HomeScreenProps) {
  const recentTracks = tracks.slice(0, 12);

  if (!session?.is_authenticated) {
    return (
      <AuthWelcomeCard
        authReason={session?.auth_reason ?? null}
        authBusy={authBusy}
        onLogin={onLogin}
        onOpenSettings={onOpenSettings}
      />
    );
  }

  return (
    <div style={{ display: "flex", flexDirection: "column", gap: 22 }}>
      <div className="aura-page-header">
        <div>
          <h1 className="aura-page-title">Accueil Cloud</h1>
          <p className="aura-page-sub">
            Bibliotheque exclusivement en ligne — aucune base locale ni scan disque.
          </p>
        </div>
        <div style={{ display: "flex", gap: 10 }}>
          <button
            type="button"
            className="aura-btn-secondary"
            onClick={onRefresh}
            disabled={loading}
          >
            <RefreshCw size={14} />
            {loading ? "Synchronisation..." : "Actualiser"}
          </button>
          <button
            type="button"
            className="aura-btn-primary"
            disabled={tracks.length === 0}
            onClick={() => onPlayContext(tracks, 0, "LIBRARY", null)}
          >
            <Play size={14} fill="#160A00" />
            Lire la bibliotheque
          </button>
        </div>
      </div>

      <div className="aura-hero-grid">
        <div className="aura-stat-card">
          <span className="aura-stat-label">Titres Cloud disponibles</span>
          <span className="aura-stat-value">{tracks.length}</span>
        </div>
        <div className="aura-stat-card">
          <span className="aura-stat-label">Favoris synchronises</span>
          <span className="aura-stat-value">{likedCount}</span>
        </div>
        <div className="aura-stat-card">
          <span className="aura-stat-label">Playlists Cloud</span>
          <span className="aura-stat-value">{playlists.length}</span>
        </div>
      </div>

      <div className="aura-card" style={{ display: "flex", flexDirection: "column", gap: 14 }}>
        <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between" }}>
          <h2 style={{ fontSize: 16, fontWeight: 600 }}>Morceaux disponibles en streaming</h2>
          <span style={{ fontSize: 12, color: "var(--text-muted)" }}>
            {recentTracks.length} sur {tracks.length}
          </span>
        </div>

        {loading && tracks.length === 0 ? (
          <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
            <div className="aura-skeleton" />
            <div className="aura-skeleton" />
            <div className="aura-skeleton" />
          </div>
        ) : recentTracks.length === 0 ? (
          <div style={{ color: "var(--text-muted)", fontSize: 13, padding: "12px 0" }}>
            Aucun morceau synchronise dans votre espace Cloud pour ce compte.
          </div>
        ) : (
          <div className="aura-track-list">
            {recentTracks.map((track, idx) => (
              <TrackRow
                key={track.id}
                track={track}
                isActive={activeTrackId === track.id}
                isPlaying={isPlaying}
                onPlay={() => onPlayContext(recentTracks, idx, "HOME_RECENT", null)}
                onEnqueueNext={() => onEnqueueNext(track)}
                onEnqueueLast={() => onEnqueueLast(track)}
                onToggleLike={() => onToggleLike(track)}
              />
            ))}
          </div>
        )}
      </div>
    </div>
  );
}

interface AuthWelcomeCardProps {
  authReason: string | null;
  authBusy: boolean;
  onLogin: (email: string, password: string) => Promise<void>;
  onOpenSettings: () => void;
}

function AuthWelcomeCard({
  authReason,
  authBusy,
  onLogin,
  onOpenSettings,
}: AuthWelcomeCardProps) {
  return (
    <div
      className="aura-card"
      style={{
        maxWidth: 480,
        margin: "36px auto",
        display: "flex",
        flexDirection: "column",
        gap: 16,
      }}
    >
      <div style={{ display: "flex", alignItems: "center", gap: 10 }}>
        <ShieldCheck size={22} color="#FF6B00" />
        <div>
          <h1 style={{ fontSize: 20, fontWeight: 700 }}>Connexion AURA Cloud</h1>
          <p style={{ fontSize: 12, color: "var(--text-muted)" }}>
            Les jetons de session sont chiffres localement par Windows DPAPI.
          </p>
        </div>
      </div>

      {authReason && (
        <div
          style={{
            fontSize: 12,
            color: "#FFD4D4",
            background: "rgba(255, 82, 82, 0.14)",
            borderRadius: 8,
            padding: "8px 12px",
          }}
        >
          {authReason}
        </div>
      )}

      <form
        style={{ display: "flex", flexDirection: "column", gap: 12 }}
        onSubmit={(e) => {
          e.preventDefault();
          const form = new FormData(e.currentTarget);
          const email = String(form.get("email") ?? "");
          const password = String(form.get("password") ?? "");
          void onLogin(email, password);
        }}
      >
        <div>
          <label className="aura-field-label" htmlFor="aura-welcome-email">
            Adresse email
          </label>
          <input
            id="aura-welcome-email"
            name="email"
            type="email"
            required
            className="aura-input"
            placeholder="nom@exemple.com"
          />
        </div>
        <div>
          <label className="aura-field-label" htmlFor="aura-welcome-password">
            Mot de passe
          </label>
          <input
            id="aura-welcome-password"
            name="password"
            type="password"
            required
            className="aura-input"
            placeholder="Mot de passe"
          />
        </div>
        <div style={{ display: "flex", gap: 10, marginTop: 4 }}>
          <button
            type="submit"
            className="aura-btn-primary"
            disabled={authBusy}
            style={{ flex: 1, justifyContent: "center" }}
          >
            {authBusy ? "Connexion..." : "Se connecter"}
          </button>
          <button
            type="button"
            className="aura-btn-secondary"
            onClick={onOpenSettings}
          >
            Serveur / URLs
          </button>
        </div>
      </form>
    </div>
  );
}
