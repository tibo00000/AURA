import { useMemo, useState } from "react";
import { Play, Search } from "lucide-react";
import type { CloudTrack, SearchResponseData } from "../types";
import { formatDurationMs } from "../utils/formatters";

interface SearchScreenProps {
  cloudTracks: CloudTrack[];
  onSearch: (query: string) => Promise<SearchResponseData | null>;
  onPlayTrack: (track: CloudTrack) => void;
}

export function SearchScreen({ cloudTracks, onSearch, onPlayTrack }: SearchScreenProps) {
  const [query, setQuery] = useState("");
  const [searching, setSearching] = useState(false);
  const [result, setResult] = useState<SearchResponseData | null>(null);
  const [hint, setHint] = useState<string | null>(null);

  const cloudById = useMemo(() => {
    const map = new Map<string, CloudTrack>();
    for (const track of cloudTracks) {
      map.set(track.id, track);
    }
    return map;
  }, [cloudTracks]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = query.trim();
    if (trimmed.length < 3) {
      setHint("Saisissez au moins 3 caracteres pour lancer la recherche en ligne.");
      return;
    }
    setHint(null);
    setSearching(true);
    try {
      const data = await onSearch(trimmed);
      setResult(data);
    } finally {
      setSearching(false);
    }
  };

  return (
    <div style={{ display: "flex", flexDirection: "column", gap: 20 }}>
      <div>
        <h1 className="aura-page-title">Recherche Cloud</h1>
        <p className="aura-page-sub">
          Interrogation directe de `/search` sur votre backend AURA.
        </p>
      </div>

      <form onSubmit={handleSubmit} style={{ display: "flex", gap: 10, maxWidth: 620 }}>
        <input
          type="search"
          className="aura-input"
          placeholder="Rechercher un titre, un artiste ou un album (min. 3 caracteres)..."
          value={query}
          onChange={(e) => setQuery(e.target.value)}
        />
        <button type="submit" className="aura-btn-primary" disabled={searching}>
          <Search size={15} />
          {searching ? "Recherche..." : "Rechercher"}
        </button>
      </form>

      {hint && <p style={{ fontSize: 13, color: "var(--semantic-warning)" }}>{hint}</p>}

      {result && (
        <div className="aura-card" style={{ display: "flex", flexDirection: "column", gap: 14 }}>
          <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center" }}>
            <h2 style={{ fontSize: 16, fontWeight: 600 }}>
              Resultats pour « {result.query} »
            </h2>
            <span style={{ fontSize: 12, color: "var(--text-muted)" }}>
              {result.tracks.length} titre(s) • {result.artists.length} artiste(s) • {result.albums.length} album(s)
            </span>
          </div>

          {result.tracks.length === 0 ? (
            <div style={{ fontSize: 13, color: "var(--text-muted)" }}>
              Aucun titre trouve pour cette requete.
            </div>
          ) : (
            <div className="aura-track-list">
              {result.tracks.map((item) => {
                const cloudMatch = cloudById.get(item.id);
                const playable = Boolean(cloudMatch || item.is_available_in_cloud);
                const playableTrack: CloudTrack = cloudMatch ?? {
                  id: item.id,
                  title: item.title,
                  artist_name: item.display_artist_name || "Artiste inconnu",
                  album_title: item.display_album_title || "Album inconnu",
                  duration_ms: item.duration_ms ?? 0,
                  size_bytes: null,
                  mime_type: null,
                  cover_uri: item.cover_uri,
                  artist_id: item.artist_id,
                  album_id: item.album_id,
                  updated_at: null,
                  is_liked: item.is_liked,
                };
                return (
                  <div
                    key={item.id}
                    className="aura-track-row"
                    style={{ gridTemplateColumns: "44px minmax(0, 1.5fr) minmax(0, 1fr) 74px 160px" }}
                  >
                    <div className="aura-cover">
                      {item.cover_uri ? (
                        <img src={item.cover_uri} alt={item.title} loading="lazy" />
                      ) : (
                        <Search size={14} color="#8F8F8F" />
                      )}
                    </div>
                    <div style={{ minWidth: 0 }}>
                      <div className="aura-track-title aura-ellipsis">{item.title}</div>
                      <div className="aura-track-meta aura-ellipsis">
                        {item.display_artist_name || "Artiste inconnu"}
                      </div>
                    </div>
                    <div className="aura-track-meta aura-ellipsis">
                      {item.display_album_title || "Album inconnu"}
                    </div>
                    <div className="aura-track-meta" style={{ textAlign: "right" }}>
                      {formatDurationMs(item.duration_ms)}
                    </div>
                    <div style={{ display: "flex", justifyContent: "flex-end", gap: 8 }}>
                      {playable ? (
                        <button
                          type="button"
                          className="aura-btn-primary"
                          style={{ padding: "5px 12px", fontSize: 12 }}
                          onClick={() => onPlayTrack(playableTrack)}
                        >
                          <Play size={12} fill="#160A00" />
                          Lire Cloud
                        </button>
                      ) : (
                        <span className="aura-badge">Non synchronise</span>
                      )}
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
