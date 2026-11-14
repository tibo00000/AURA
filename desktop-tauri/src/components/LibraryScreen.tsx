import { useMemo, useState } from "react";
import { Play, RefreshCw } from "lucide-react";
import type { CloudTrack, Playlist } from "../types";
import { normalizeSearchText } from "../utils/formatters";
import { TrackRow } from "./TrackRow";

interface LibraryScreenProps {
  tracks: CloudTrack[];
  playlists: Playlist[];
  loading: boolean;
  activeTrackId: string | null;
  isPlaying: boolean;
  onRefresh: () => void;
  onPlayContext: (tracks: CloudTrack[], index: number, contextType: string, contextId: string | null) => void;
  onEnqueueNext: (track: CloudTrack) => void;
  onEnqueueLast: (track: CloudTrack) => void;
  onToggleLike: (track: CloudTrack) => void;
}

export function LibraryScreen({
  tracks,
  playlists,
  loading,
  activeTrackId,
  isPlaying,
  onRefresh,
  onPlayContext,
  onEnqueueNext,
  onEnqueueLast,
  onToggleLike,
}: LibraryScreenProps) {
  const [filterText, setFilterText] = useState("");
  const [selectedPlaylistId, setSelectedPlaylistId] = useState<string | null>(null);

  const trackById = useMemo(() => {
    const map = new Map<string, CloudTrack>();
    for (const t of tracks) {
      map.set(t.id, t);
    }
    return map;
  }, [tracks]);

  const displayedTracks = useMemo(() => {
    let base: CloudTrack[];
    if (selectedPlaylistId) {
      const playlist = playlists.find((p) => p.id === selectedPlaylistId);
      base = (playlist?.items ?? [])
        .map((item) => trackById.get(item.track_id))
        .filter((t): t is CloudTrack => Boolean(t));
    } else {
      base = tracks;
    }

    const q = normalizeSearchText(filterText);
    if (!q) return base;
    return base.filter((t) => {
      const hay = normalizeSearchText(`${t.title} ${t.artist_name} ${t.album_title}`);
      return hay.includes(q);
    });
  }, [tracks, playlists, selectedPlaylistId, trackById, filterText]);

  const contextType = selectedPlaylistId ? "PLAYLIST" : "LIBRARY";

  return (
    <div style={{ display: "flex", flexDirection: "column", gap: 18 }}>
      <div className="aura-page-header">
        <div>
          <h1 className="aura-page-title">Bibliotheque Cloud</h1>
          <p className="aura-page-sub">
            {displayedTracks.length} piste(s) affichees • Streaming direct depuis le backend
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
            Rafraichir
          </button>
          <button
            type="button"
            className="aura-btn-primary"
            disabled={displayedTracks.length === 0}
            onClick={() =>
              onPlayContext(displayedTracks, 0, contextType, selectedPlaylistId)
            }
          >
            <Play size={14} fill="#160A00" />
            Tout lire
          </button>
        </div>
      </div>

      <div style={{ display: "flex", gap: 12, alignItems: "center", flexWrap: "wrap" }}>
        <input
          type="search"
          className="aura-input"
          style={{ maxWidth: 340 }}
          placeholder="Filtrer par titre, artiste ou album..."
          value={filterText}
          onChange={(e) => setFilterText(e.target.value)}
        />
        <div className="aura-playlist-pills">
          <button
            type="button"
            className={`aura-pill ${selectedPlaylistId === null ? "active" : ""}`}
            onClick={() => setSelectedPlaylistId(null)}
          >
            Tous les titres ({tracks.length})
          </button>
          {playlists.map((pl) => (
            <button
              key={pl.id}
              type="button"
              className={`aura-pill ${selectedPlaylistId === pl.id ? "active" : ""}`}
              onClick={() => setSelectedPlaylistId(pl.id)}
            >
              {pl.name} ({pl.items.length})
            </button>
          ))}
        </div>
      </div>

      <div className="aura-card">
        {displayedTracks.length === 0 ? (
          <div style={{ fontSize: 13, color: "var(--text-muted)", padding: "12px 0" }}>
            {loading
              ? "Chargement des morceaux Cloud..."
              : "Aucune piste ne correspond a ce filtre."}
          </div>
        ) : (
          <div className="aura-track-list">
            {displayedTracks.map((track, idx) => (
              <TrackRow
                key={track.id}
                track={track}
                isActive={activeTrackId === track.id}
                isPlaying={isPlaying}
                onPlay={() =>
                  onPlayContext(displayedTracks, idx, contextType, selectedPlaylistId)
                }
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
