import { Heart, Play } from "lucide-react";
import type { CloudTrack } from "../types";
import { TrackRow } from "./TrackRow";

interface FavoritesScreenProps {
  tracks: CloudTrack[];
  activeTrackId: string | null;
  isPlaying: boolean;
  onPlayContext: (tracks: CloudTrack[], index: number, contextType: string, contextId: string | null) => void;
  onEnqueueNext: (track: CloudTrack) => void;
  onEnqueueLast: (track: CloudTrack) => void;
  onToggleLike: (track: CloudTrack) => void;
}

export function FavoritesScreen({
  tracks,
  activeTrackId,
  isPlaying,
  onPlayContext,
  onEnqueueNext,
  onEnqueueLast,
  onToggleLike,
}: FavoritesScreenProps) {
  const favorites = tracks.filter((t) => t.is_liked);

  return (
    <div style={{ display: "flex", flexDirection: "column", gap: 18 }}>
      <div className="aura-page-header">
        <div>
          <h1 className="aura-page-title">Favoris Cloud</h1>
          <p className="aura-page-sub">{favorites.length} morceau(x) aimes disponibles en streaming</p>
        </div>
        <button
          type="button"
          className="aura-btn-primary"
          disabled={favorites.length === 0}
          onClick={() => onPlayContext(favorites, 0, "FAVORITES", null)}
        >
          <Play size={14} fill="#160A00" />
          Lire les favoris
        </button>
      </div>

      <div className="aura-card">
        {favorites.length === 0 ? (
          <div style={{ display: "flex", alignItems: "center", gap: 10, color: "var(--text-muted)", fontSize: 13 }}>
            <Heart size={16} />
            Aucun favori disponible dans vos fichiers Cloud synchronises.
          </div>
        ) : (
          <div className="aura-track-list">
            {favorites.map((track, idx) => (
              <TrackRow
                key={track.id}
                track={track}
                isActive={activeTrackId === track.id}
                isPlaying={isPlaying}
                onPlay={() => onPlayContext(favorites, idx, "FAVORITES", null)}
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
