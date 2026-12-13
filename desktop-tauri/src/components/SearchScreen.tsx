import { useCallback, useEffect, useMemo, useState } from "react";
import {
  Check,
  Clock,
  CloudDownload,
  Heart,
  MoreHorizontal,
  Pause,
  Play,
  Search,
  X,
} from "lucide-react";
import type {
  ArtistCredit,
  CloudTrack,
  DerivedAlbum,
  DerivedArtist,
  DesktopRoute,
  SearchResponseData,
  TrackSummary,
} from "../types";
import { formatDurationMs, normalizeSearchText } from "../utils/formatters";
import { normalizeIsrc } from "../utils/isrc";
import { getDeterministicPalette } from "../utils/libraryCatalog";
import {
  addRecentSearchTerm,
  loadRecentSearches,
  removeRecentSearchTerm,
  saveRecentSearches,
} from "../utils/recentSearches";
import { CoverArt } from "./CoverArt";
import {
  computeTrackMenuContext,
  TrackContextMenu,
  type TrackContextMenuState,
  type TrackMenuActions,
} from "./TrackContextMenu";

function computeSearchRank(
  normalizedQuery: string,
  primaryLabel: string,
  secondaryLabel: string,
  isLocal: boolean,
): number {
  const title = normalizeSearchText(primaryLabel);
  const full = normalizeSearchText(`${primaryLabel} ${secondaryLabel}`);
  let score = 0;

  if (title === normalizedQuery) {
    score = 400;
  } else if (title.startsWith(normalizedQuery)) {
    score = 300;
  } else if (title.includes(normalizedQuery)) {
    score = 200;
  } else {
    const tokens = normalizedQuery.split(/\s+/).filter(Boolean);
    const matched = tokens.filter((tok) => full.includes(tok)).length;
    score = tokens.length > 0 ? Math.round((matched / tokens.length) * 150) : 0;
  }

  // Exact/stronger catalogue match beats partial local match; local wins ties.
  return score * 2 + (isLocal ? 1 : 0);
}

interface SearchScreenProps {
  query: string;
  searchSubmitTick?: number;
  cloudTracks: CloudTrack[];
  albums: DerivedAlbum[];
  artists: DerivedArtist[];
  activeTrackId: string | null;
  isPlaying: boolean;
  requestedDownloadIds?: Set<string>;
  menuActions?: TrackMenuActions;
  onQueryChange: (query: string) => void;
  onSearch: (query: string) => Promise<SearchResponseData | null>;
  onPlayContext: (
    tracks: CloudTrack[],
    index: number,
    contextType: string,
    contextId: string | null,
  ) => void;
  onEnqueueNext: (track: CloudTrack) => void;
  onToggleLike: (track: CloudTrack) => void;
  onRequestDownload?: (track: TrackSummary) => void;
  onNavigate: (route: DesktopRoute) => void;
}

export function SearchScreen({
  query,
  searchSubmitTick = 0,
  cloudTracks,
  albums,
  artists,
  activeTrackId,
  isPlaying,
  requestedDownloadIds,
  menuActions,
  onQueryChange,
  onSearch,
  onPlayContext,
  onEnqueueNext,
  onToggleLike,
  onRequestDownload,
  onNavigate,
}: SearchScreenProps) {
  const [searching, setSearching] = useState(false);
  const [onlineResult, setOnlineResult] = useState<SearchResponseData | null>(null);
  const [recentSearches, setRecentSearches] = useState<string[]>(loadRecentSearches);
  const [menuState, setMenuState] = useState<TrackContextMenuState | null>(null);

  const recordSearchTerm = useCallback((term: string) => {
    const clean = term.trim();
    if (!clean) return;
    setRecentSearches((prev) => {
      const next = addRecentSearchTerm(prev, clean);
      saveRecentSearches(next);
      return next;
    });
  }, []);

  const { cloudById, uniqueIsrcToCloud } = useMemo(() => {
    const byId = new Map<string, CloudTrack>();
    const byIsrcCount = new Map<string, CloudTrack | "AMBIGUOUS">();
    for (const track of cloudTracks) {
      byId.set(track.id, track);
      const code = normalizeIsrc(track.isrc);
      if (code) {
        byIsrcCount.set(code, byIsrcCount.has(code) ? "AMBIGUOUS" : track);
      }
    }
    const uniqueIsrc = new Map<string, CloudTrack>();
    for (const [code, val] of byIsrcCount.entries()) {
      if (val !== "AMBIGUOUS") uniqueIsrc.set(code, val);
    }
    return { cloudById: byId, uniqueIsrcToCloud: uniqueIsrc };
  }, [cloudTracks]);

  const trimmed = query.trim();

  useEffect(() => {
    if (searchSubmitTick > 0 && trimmed) {
      recordSearchTerm(trimmed);
    }
  }, [searchSubmitTick, trimmed, recordSearchTerm]);

  useEffect(() => {
    if (trimmed.length < 3) {
      setOnlineResult(null);
      setSearching(false);
      return;
    }

    let cancelled = false;
    setSearching(true);
    const timer = window.setTimeout(() => {
      void onSearch(trimmed)
        .then((data) => {
          if (!cancelled) {
            setOnlineResult(data);
            recordSearchTerm(trimmed);
          }
        })
        .finally(() => {
          if (!cancelled) setSearching(false);
        });
    }, 280);

    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [trimmed, onSearch, recordSearchTerm]);

  const normalizedQuery = normalizeSearchText(trimmed);

  const localTracks = useMemo(() => {
    if (!normalizedQuery) return [];
    return cloudTracks.filter((t) =>
      normalizeSearchText(`${t.title} ${t.artist_name} ${t.album_title}`).includes(
        normalizedQuery,
      ),
    );
  }, [cloudTracks, normalizedQuery]);

  const unifiedArtists = useMemo(() => {
    if (!normalizedQuery) return [];
    const seenIds = new Set<string>();
    const list: Array<{
      key: string;
      id: string | null;
      name: string;
      coverUri: string | null;
      localTracks: CloudTrack[];
      rank: number;
    }> = [];

    for (const a of artists) {
      if (!normalizeSearchText(a.name).includes(normalizedQuery)) continue;
      if (a.id) seenIds.add(a.id);
      list.push({
        key: a.key,
        id: a.id,
        name: a.name,
        coverUri: a.coverUri,
        localTracks: a.tracks,
        rank: computeSearchRank(normalizedQuery, a.name, "", true),
      });
    }

    if (onlineResult) {
      for (const oa of onlineResult.artists) {
        if (seenIds.has(oa.id)) continue;
        seenIds.add(oa.id);
        list.push({
          key: oa.id,
          id: oa.id,
          name: oa.name,
          coverUri: oa.picture_uri ?? oa.image_uri ?? null,
          localTracks: [],
          rank: computeSearchRank(normalizedQuery, oa.name, "", false),
        });
      }
    }

    return list.sort((a, b) => b.rank - a.rank);
  }, [artists, onlineResult, normalizedQuery]);

  const unifiedAlbums = useMemo(() => {
    if (!normalizedQuery) return [];
    const seenIds = new Set<string>();
    const list: Array<{
      key: string;
      id: string | null;
      title: string;
      artistName: string;
      coverUri: string | null;
      localTracks: CloudTrack[];
      rank: number;
    }> = [];

    for (const al of albums) {
      if (!normalizeSearchText(`${al.title} ${al.artistName}`).includes(normalizedQuery)) continue;
      if (al.id) seenIds.add(al.id);
      list.push({
        key: al.key,
        id: al.id,
        title: al.title,
        artistName: al.artistName,
        coverUri: al.coverUri,
        localTracks: al.tracks,
        rank: computeSearchRank(normalizedQuery, al.title, al.artistName, true),
      });
    }

    if (onlineResult) {
      for (const oal of onlineResult.albums) {
        if (seenIds.has(oal.id)) continue;
        seenIds.add(oal.id);
        const artistLabel =
          oal.primary_artist_name || oal.display_artist_name || "Artiste inconnu";
        list.push({
          key: oal.id,
          id: oal.id,
          title: oal.title,
          artistName: artistLabel,
          coverUri: oal.cover_uri,
          localTracks: [],
          rank: computeSearchRank(normalizedQuery, oal.title, artistLabel, false),
        });
      }
    }

    return list.sort((a, b) => b.rank - a.rank);
  }, [albums, onlineResult, normalizedQuery]);

  const mergedTracks = useMemo(() => {
    const seenIds = new Set<string>();
    const list: Array<{
      track: CloudTrack;
      summary: TrackSummary | null;
      playable: boolean;
      rank: number;
    }> = [];

    for (const t of localTracks) {
      seenIds.add(t.id);
      list.push({
        track: t,
        summary: null,
        playable: true,
        rank: computeSearchRank(normalizedQuery, t.title, `${t.artist_name} ${t.album_title}`, true),
      });
    }

    if (onlineResult) {
      for (const item of onlineResult.tracks) {
        if (seenIds.has(item.id)) continue;
        const itemIsrc = normalizeIsrc(item.isrc);
        const cloudByIsrc = itemIsrc ? uniqueIsrcToCloud.get(itemIsrc) : undefined;
        if (cloudByIsrc && seenIds.has(cloudByIsrc.id)) {
          continue;
        }
        seenIds.add(item.id);

        const cloudMatch = cloudById.get(item.id) ?? cloudByIsrc;
        if (cloudMatch) {
          seenIds.add(cloudMatch.id);
        }

        const playable = Boolean(cloudMatch || item.is_available_in_cloud);
        const artistDisplay =
          item.artists && item.artists.length > 0
            ? item.artists.map((a) => a.name).join(", ")
            : item.display_artist_name || "Artiste inconnu";
        const trackObj: CloudTrack = cloudMatch ?? {
          id: item.id,
          title: item.title,
          artist_name: artistDisplay,
          album_title: item.display_album_title || "Album inconnu",
          duration_ms: item.duration_ms ?? 0,
          size_bytes: null,
          mime_type: null,
          cover_uri: item.cover_uri,
          artist_id: item.artist_id,
          album_id: item.album_id,
          updated_at: null,
          is_liked: item.is_liked,
          isrc: itemIsrc,
          artists: item.artists ?? [],
          library_visible: true,
        };
        list.push({
          track: trackObj,
          summary: item,
          playable,
          rank: computeSearchRank(
            normalizedQuery,
            trackObj.title,
            `${trackObj.artist_name} ${trackObj.album_title}`,
            Boolean(cloudMatch),
          ),
        });
      }
    }
    return list.sort((a, b) => b.rank - a.rank);
  }, [localTracks, onlineResult, cloudById, uniqueIsrcToCloud, normalizedQuery]);

  const quickSuggestionLabels = useMemo(() => {
    const out: string[] = [];
    for (const a of artists.slice(0, 4)) out.push(a.name);
    for (const al of albums.slice(0, 4)) {
      if (out.length >= 6) break;
      if (!out.includes(al.title)) out.push(al.title);
    }
    return out;
  }, [artists, albums]);

  const browseCards = useMemo(() => {
    const items: Array<
      | { kind: "artist"; key: string; title: string; sub: string; coverUri: string | null; artist: DerivedArtist }
      | { kind: "album"; key: string; title: string; sub: string; coverUri: string | null; album: DerivedAlbum }
    > = [];
    for (const artist of artists.slice(0, 4)) {
      items.push({
        kind: "artist",
        key: `art-${artist.key}`,
        title: artist.name,
        sub: "Artiste Cloud",
        coverUri: artist.coverUri,
        artist,
      });
    }
    for (const album of albums.slice(0, 4)) {
      items.push({
        kind: "album",
        key: `alb-${album.key}`,
        title: album.title,
        sub: album.artistName,
        coverUri: album.coverUri,
        album,
      });
    }
    return items.slice(0, 8);
  }, [artists, albums]);

  if (!trimmed) {
    return (
      <div className="aura-center-scroll aura-scroll">
        <div className="aura-search-body">
          <section>
            <div className="aura-section-header">
              <h2 className="aura-section-title" style={{ fontSize: 18 }}>
                Recherches récentes
              </h2>
              {recentSearches.length > 0 && (
                <button
                  type="button"
                  style={{ fontSize: 12, color: "var(--aura-text-secondary)" }}
                  onClick={() => {
                    setRecentSearches([]);
                    saveRecentSearches([]);
                  }}
                >
                  Tout effacer
                </button>
              )}
            </div>

            {recentSearches.length > 0 ? (
              <div className="aura-recent-search-grid">
                {recentSearches.map((term) => (
                  <div key={term} className="aura-recent-search-row">
                    <button
                      type="button"
                      className="aura-recent-search-trigger"
                      onClick={() => onQueryChange(term)}
                    >
                      <Clock size={14} color="#949494" style={{ flexShrink: 0 }} />
                      <span className="aura-ellipsis">{term}</span>
                    </button>
                    <button
                      type="button"
                      className="aura-subtle-icon-btn aura-recent-search-remove"
                      style={{ width: 24, height: 24, flexShrink: 0 }}
                      title={`Retirer ${term}`}
                      aria-label={`Retirer ${term}`}
                      onClick={() => {
                        const next = removeRecentSearchTerm(recentSearches, term);
                        setRecentSearches(next);
                        saveRecentSearches(next);
                      }}
                    >
                      <X size={12} />
                    </button>
                  </div>
                ))}
              </div>
            ) : (
              <div style={{ display: "flex", flexDirection: "column", gap: 10 }}>
                <div style={{ fontSize: 13, color: "var(--aura-text-secondary)" }}>
                  Vos recherches récentes apparaîtront ici.
                </div>
                {quickSuggestionLabels.length > 0 && (
                  <div style={{ display: "flex", flexWrap: "wrap", gap: 8 }}>
                    {quickSuggestionLabels.map((label) => (
                      <button
                        key={label}
                        type="button"
                        className="aura-pill-btn"
                        onClick={() => {
                          recordSearchTerm(label);
                          onQueryChange(label);
                        }}
                      >
                        <Search size={12} />
                        {label}
                      </button>
                    ))}
                  </div>
                )}
              </div>
            )}
          </section>

          <section>
            <div className="aura-section-header">
              <h2 className="aura-section-title" style={{ fontSize: 18 }}>
                Parcourir votre Cloud
              </h2>
            </div>
            {browseCards.length > 0 ? (
              <div className="aura-media-grid">
                {browseCards.map((entry) => (
                  <div
                    key={entry.key}
                    role="button"
                    tabIndex={0}
                    className="aura-media-card"
                    onClick={() => {
                      if (entry.kind === "artist") {
                        onNavigate({
                          kind: "artist",
                          artistKey: entry.artist.key,
                          artistName: entry.artist.name,
                          coverUri: entry.artist.coverUri,
                        });
                      } else {
                        onNavigate({
                          kind: "album",
                          albumKey: entry.album.key,
                          albumTitle: entry.album.title,
                          artistName: entry.album.artistName,
                          coverUri: entry.album.coverUri,
                        });
                      }
                    }}
                    onKeyDown={(e) => {
                      if (e.key === "Enter" || e.key === " ") {
                        e.preventDefault();
                        if (entry.kind === "artist") {
                          onNavigate({
                            kind: "artist",
                            artistKey: entry.artist.key,
                            artistName: entry.artist.name,
                            coverUri: entry.artist.coverUri,
                          });
                        } else {
                          onNavigate({
                            kind: "album",
                            albumKey: entry.album.key,
                            albumTitle: entry.album.title,
                            artistName: entry.album.artistName,
                            coverUri: entry.album.coverUri,
                          });
                        }
                      }
                    }}
                  >
                    <div style={{ marginBottom: 9 }}>
                      <CoverArt
                        src={entry.coverUri}
                        alt={entry.title}
                        seed={entry.key}
                        fluid
                        round={entry.kind === "artist"}
                        radius={6}
                        shadow
                      />
                    </div>
                    <button
                      type="button"
                      className="aura-play-orange aura-card-play"
                      title={`Lire ${entry.title}`}
                      aria-label={`Lire ${entry.title}`}
                      onClick={(e) => {
                        e.stopPropagation();
                        if (entry.kind === "artist") {
                          onPlayContext(
                            entry.artist.tracks,
                            0,
                            "ARTIST",
                            entry.artist.key,
                          );
                        } else {
                          onPlayContext(
                            entry.album.tracks,
                            0,
                            "ALBUM",
                            entry.album.key,
                          );
                        }
                      }}
                    >
                      <Play
                        size={15}
                        fill="#000000"
                        stroke="#000000"
                        style={{ marginLeft: 2 }}
                      />
                    </button>
                    <div className="aura-ellipsis" style={{ fontWeight: 700, fontSize: 13.5 }}>
                      {entry.title}
                    </div>
                    <div
                      className="aura-ellipsis"
                      style={{
                        fontSize: 12,
                        color: "var(--aura-text-secondary)",
                        marginTop: 2,
                      }}
                    >
                      {entry.sub}
                    </div>
                  </div>
                ))}
              </div>
            ) : (
              <div className="aura-browse-grid">
                {[
                  { label: "Rap FR", sub: "Explorer le catalogue", seed: "cat-rap" },
                  { label: "Electro & Synth", sub: "Explorer le catalogue", seed: "cat-synth" },
                  { label: "Focus Deep", sub: "Musique instrumentale", seed: "cat-focus" },
                  { label: "Ambient Nocturne", sub: "Sessions longues", seed: "cat-ambient" },
                ].map((item) => (
                  <button
                    key={item.seed}
                    type="button"
                    className="aura-browse-tile"
                    style={{ background: getDeterministicPalette(item.seed) }}
                    onClick={() => {
                      recordSearchTerm(item.label);
                      onQueryChange(item.label);
                    }}
                  >
                    <div style={{ minWidth: 0 }}>
                      <div className="aura-ellipsis">{item.label}</div>
                      <div
                        className="aura-ellipsis"
                        style={{
                          fontSize: 11.5,
                          fontWeight: 500,
                          color: "rgba(255,255,255,0.72)",
                          marginTop: 4,
                        }}
                      >
                        {item.sub}
                      </div>
                    </div>
                  </button>
                ))}
              </div>
            )}
          </section>
        </div>
      </div>
    );
  }

  const bestArtist = unifiedArtists[0] ?? null;
  const bestAlbum = unifiedAlbums[0] ?? null;
  const bestPlayableTrack = mergedTracks.find((m) => m.playable)?.track ?? null;

  return (
    <div className="aura-center-scroll aura-scroll">
      <div className="aura-search-body">
        {trimmed.length < 3 && mergedTracks.length === 0 && !bestArtist && !bestAlbum ? (
          <div style={{ fontSize: 13, color: "var(--aura-text-secondary)" }}>
            Saisissez au moins 3 caractères dans la barre supérieure pour interroger la recherche en ligne `/search`.
          </div>
        ) : searching && mergedTracks.length === 0 && !bestArtist && !bestAlbum ? (
          <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
            <div className="aura-skeleton" />
            <div className="aura-skeleton" />
            <div className="aura-skeleton" />
          </div>
        ) : mergedTracks.length === 0 && !bestArtist && !bestAlbum ? (
          <div
            style={{
              padding: "32px 12px",
              textAlign: "center",
              color: "var(--aura-text-secondary)",
              display: "flex",
              flexDirection: "column",
              alignItems: "center",
              gap: 12,
            }}
          >
            <Search size={26} color="#949494" />
            <div>Aucun résultat pour « {trimmed} »</div>
            <button
              type="button"
              className="aura-pill-btn"
              onClick={() => onQueryChange("")}
            >
              Effacer la recherche
            </button>
          </div>
        ) : (
          <>
            <div className="aura-search-top-grid">
              <section>
                <div className="aura-section-header">
                  <h2 className="aura-section-title" style={{ fontSize: 16 }}>
                    Meilleur résultat
                  </h2>
                </div>
                {bestArtist ? (
                  <div
                    role="button"
                    tabIndex={0}
                    className="aura-media-card aura-best-result-card"
                    onClick={() =>
                      onNavigate({
                        kind: "artist",
                        artistKey: bestArtist.key,
                        artistName: bestArtist.name,
                        coverUri: bestArtist.coverUri,
                      })
                    }
                    onKeyDown={(e) => {
                      if (e.key === "Enter" || e.key === " ") {
                        e.preventDefault();
                        onNavigate({
                          kind: "artist",
                          artistKey: bestArtist.key,
                          artistName: bestArtist.name,
                          coverUri: bestArtist.coverUri,
                        });
                      }
                    }}
                  >
                    <CoverArt
                      src={bestArtist.coverUri}
                      alt={bestArtist.name}
                      seed={bestArtist.key}
                      size={72}
                      round
                      shadow
                    />
                    <div>
                      <div className="aura-ellipsis" style={{ fontSize: 22, fontWeight: 800 }}>
                        {bestArtist.name}
                      </div>
                      <div style={{ fontSize: 12, color: "var(--aura-text-secondary)", marginTop: 2 }}>
                        Artiste
                      </div>
                    </div>
                    {bestArtist.localTracks.length > 0 && (
                      <button
                        type="button"
                        className="aura-play-orange aura-card-play"
                        style={{ bottom: 16, right: 16, width: 44, height: 44 }}
                        title={`Lire ${bestArtist.name}`}
                        aria-label={`Lire ${bestArtist.name}`}
                        onClick={(e) => {
                          e.stopPropagation();
                          onPlayContext(
                            bestArtist.localTracks,
                            0,
                            "ARTIST",
                            bestArtist.key,
                          );
                        }}
                      >
                        <Play
                          size={16}
                          fill="#000000"
                          stroke="#000000"
                          style={{ marginLeft: 2 }}
                        />
                      </button>
                    )}
                  </div>
                ) : bestAlbum ? (
                  <div
                    role="button"
                    tabIndex={0}
                    className="aura-media-card aura-best-result-card"
                    onClick={() =>
                      onNavigate({
                        kind: "album",
                        albumKey: bestAlbum.key,
                        albumTitle: bestAlbum.title,
                        artistName: bestAlbum.artistName,
                        coverUri: bestAlbum.coverUri,
                      })
                    }
                    onKeyDown={(e) => {
                      if (e.key === "Enter" || e.key === " ") {
                        e.preventDefault();
                        onNavigate({
                          kind: "album",
                          albumKey: bestAlbum.key,
                          albumTitle: bestAlbum.title,
                          artistName: bestAlbum.artistName,
                          coverUri: bestAlbum.coverUri,
                        });
                      }
                    }}
                  >
                    <CoverArt
                      src={bestAlbum.coverUri}
                      alt={bestAlbum.title}
                      seed={bestAlbum.key}
                      size={72}
                      radius={6}
                      shadow
                    />
                    <div>
                      <div className="aura-ellipsis" style={{ fontSize: 22, fontWeight: 800 }}>
                        {bestAlbum.title}
                      </div>
                      <div className="aura-ellipsis" style={{ fontSize: 12, color: "var(--aura-text-secondary)", marginTop: 2 }}>
                        Album • {bestAlbum.artistName}
                      </div>
                    </div>
                    {bestAlbum.localTracks.length > 0 && (
                      <button
                        type="button"
                        className="aura-play-orange aura-card-play"
                        style={{ bottom: 16, right: 16, width: 44, height: 44 }}
                        title={`Lire ${bestAlbum.title}`}
                        aria-label={`Lire ${bestAlbum.title}`}
                        onClick={(e) => {
                          e.stopPropagation();
                          onPlayContext(
                            bestAlbum.localTracks,
                            0,
                            "ALBUM",
                            bestAlbum.key,
                          );
                        }}
                      >
                        <Play
                          size={16}
                          fill="#000000"
                          stroke="#000000"
                          style={{ marginLeft: 2 }}
                        />
                      </button>
                    )}
                  </div>
                ) : bestPlayableTrack ? (
                  <div
                    role="button"
                    tabIndex={0}
                    className="aura-media-card aura-best-result-card"
                    onClick={() => onPlayContext([bestPlayableTrack], 0, "SEARCH", null)}
                    onKeyDown={(e) => {
                      if (e.key === "Enter" || e.key === " ") {
                        e.preventDefault();
                        onPlayContext([bestPlayableTrack], 0, "SEARCH", null);
                      }
                    }}
                  >
                    <CoverArt
                      src={bestPlayableTrack.cover_uri}
                      alt={bestPlayableTrack.title}
                      seed={bestPlayableTrack.id}
                      size={72}
                      radius={6}
                      shadow
                    />
                    <div>
                      <div className="aura-ellipsis" style={{ fontSize: 20, fontWeight: 800 }}>
                        {bestPlayableTrack.title}
                      </div>
                      <div className="aura-ellipsis" style={{ fontSize: 12, color: "var(--aura-text-secondary)", marginTop: 2 }}>
                        Titre • {bestPlayableTrack.artist_name}
                      </div>
                    </div>
                    <button
                      type="button"
                      className="aura-play-orange aura-card-play"
                      style={{ bottom: 16, right: 16, width: 44, height: 44 }}
                      title={`Lire ${bestPlayableTrack.title}`}
                      aria-label={`Lire ${bestPlayableTrack.title}`}
                    >
                      <Play
                        size={16}
                        fill="#000000"
                        stroke="#000000"
                        style={{ marginLeft: 2 }}
                      />
                    </button>
                  </div>
                ) : null}
              </section>

              <section>
                <div className="aura-section-header">
                  <h2 className="aura-section-title" style={{ fontSize: 16 }}>
                    Titres
                  </h2>
                  {searching && (
                    <span style={{ fontSize: 11.5, color: "var(--aura-text-muted)" }}>
                      Recherche en ligne...
                    </span>
                  )}
                </div>

                <div style={{ display: "flex", flexDirection: "column", gap: 2 }}>
                  {mergedTracks.slice(0, 8).map(({ track, summary, playable }) => {
                    const active = activeTrackId === track.id;
                    const requested = requestedDownloadIds?.has(track.id) ?? false;
                    const menuCtx = computeTrackMenuContext(track, {
                      inCloud: playable,
                      summary,
                      isDownloadRequested: requested,
                    });
                    return (
                      <div
                        key={track.id}
                        className="aura-track-row no-date"
                        style={{
                          minHeight: 46,
                          padding: "4px 8px",
                          gridTemplateColumns: playable
                            ? "36px minmax(0, 1fr) 26px 46px 26px"
                            : "36px minmax(0, 1fr) auto 46px 26px",
                          opacity: playable ? 1 : 0.85,
                        }}
                        onDoubleClick={() => {
                          if (playable) {
                            recordSearchTerm(trimmed);
                            onPlayContext([track], 0, "SEARCH", null);
                          }
                        }}
                        onContextMenu={(e) => {
                          e.preventDefault();
                          setMenuState({
                            track,
                            x: e.clientX,
                            y: e.clientY,
                            context: menuCtx,
                          });
                        }}
                      >
                        <button
                          type="button"
                          disabled={!playable}
                          title={playable ? `Lire ${track.title}` : "Disponible via Cloud"}
                          aria-label={playable ? `Lire ${track.title}` : `${track.title} non synchronisé`}
                          onClick={() => {
                            if (playable) {
                              recordSearchTerm(trimmed);
                              onPlayContext([track], 0, "SEARCH", null);
                            }
                          }}
                        >
                          <CoverArt
                            src={track.cover_uri}
                            alt={track.title}
                            seed={`${track.album_title}-${track.artist_name}`}
                            size={36}
                            radius={4}
                          />
                        </button>

                        <div style={{ minWidth: 0 }}>
                          <div
                            className="aura-ellipsis"
                            style={{
                              fontSize: 13,
                              fontWeight: 500,
                              color: active
                                ? "var(--aura-accent)"
                                : "var(--aura-text-primary)",
                            }}
                          >
                            {track.title}
                          </div>
                          <div
                            className="aura-ellipsis"
                            style={{
                              fontSize: 11.5,
                              color: "var(--aura-text-secondary)",
                            }}
                          >
                            {track.artist_name}
                          </div>
                        </div>

                        {playable ? (
                          <button
                            type="button"
                            className="aura-heart-btn"
                            title={
                              track.is_liked
                                ? "Retirer des favoris"
                                : "Ajouter aux favoris"
                            }
                            aria-label={
                              track.is_liked
                                ? "Retirer des favoris"
                                : "Ajouter aux favoris"
                            }
                            onClick={() => onToggleLike(track)}
                          >
                            <Heart
                              size={15}
                              fill={track.is_liked ? "#FF6B00" : "none"}
                              stroke={track.is_liked ? "#FF6B00" : "#B3B3B3"}
                            />
                          </button>
                        ) : requested ? (
                          <span className="aura-unsynced-tag">
                            <Check size={11} style={{ marginRight: 4, verticalAlign: "-1px" }} />
                            Demandé
                          </span>
                        ) : summary ? (
                          <button
                            type="button"
                            className="aura-pill-btn"
                            style={{ padding: "3px 9px", fontSize: 11 }}
                            title="Télécharger dans le Cloud"
                            aria-label={`Télécharger ${track.title} dans le Cloud`}
                            onClick={() => {
                              recordSearchTerm(trimmed);
                              onRequestDownload?.(summary);
                            }}
                          >
                            <CloudDownload size={12} />
                            Cloud
                          </button>
                        ) : (
                          <span className="aura-unsynced-tag">Non synchronisé</span>
                        )}

                        <span
                          className="aura-tabular"
                          style={{
                            fontSize: 12,
                            color: "var(--aura-text-secondary)",
                            textAlign: "right",
                          }}
                        >
                          {formatDurationMs(track.duration_ms)}
                        </span>

                        <button
                          type="button"
                          className="aura-row-hover aura-subtle-icon-btn"
                          style={{ width: 24, height: 24 }}
                          title={`Plus d'options pour ${track.title}`}
                          aria-label={`Plus d'options pour ${track.title}`}
                          onClick={(e) => {
                            e.stopPropagation();
                            const rect = e.currentTarget.getBoundingClientRect();
                            setMenuState({
                              track,
                              x: rect.right - 210,
                              y: rect.bottom + 4,
                              context: menuCtx,
                            });
                          }}
                        >
                          <MoreHorizontal size={14} />
                        </button>
                      </div>
                    );
                  })}
                </div>
              </section>
            </div>

            {unifiedArtists.length > 0 && (
              <section>
                <div className="aura-section-header">
                  <h2 className="aura-section-title" style={{ fontSize: 16 }}>
                    Artistes
                  </h2>
                </div>
                <div className="aura-media-grid">
                  {unifiedArtists.slice(0, 4).map((artist) => (
                    <div
                      key={artist.key}
                      role="button"
                      tabIndex={0}
                      className="aura-media-card"
                      onClick={() =>
                        onNavigate({
                          kind: "artist",
                          artistKey: artist.key,
                          artistName: artist.name,
                          coverUri: artist.coverUri,
                        })
                      }
                      onKeyDown={(e) => {
                        if (e.key === "Enter" || e.key === " ") {
                          e.preventDefault();
                          onNavigate({
                            kind: "artist",
                            artistKey: artist.key,
                            artistName: artist.name,
                            coverUri: artist.coverUri,
                          });
                        }
                      }}
                    >
                      <div style={{ marginBottom: 9 }}>
                        <CoverArt
                          src={artist.coverUri}
                          alt={artist.name}
                          seed={artist.key}
                          fluid
                          round
                          shadow
                        />
                      </div>
                      {artist.localTracks.length > 0 && (
                        <button
                          type="button"
                          className="aura-play-orange aura-card-play"
                          title={`Lire ${artist.name}`}
                          aria-label={`Lire ${artist.name}`}
                          onClick={(e) => {
                            e.stopPropagation();
                            onPlayContext(
                              artist.localTracks,
                              0,
                              "ARTIST",
                              artist.key,
                            );
                          }}
                        >
                          {isPlaying && activeTrackId === artist.localTracks[0]?.id ? (
                            <Pause size={15} fill="#000000" stroke="#000000" />
                          ) : (
                            <Play
                              size={15}
                              fill="#000000"
                              stroke="#000000"
                              style={{ marginLeft: 2 }}
                            />
                          )}
                        </button>
                      )}
                      <div className="aura-ellipsis" style={{ fontWeight: 700, fontSize: 13 }}>
                        {artist.name}
                      </div>
                      <div style={{ fontSize: 12, color: "var(--aura-text-secondary)", marginTop: 2 }}>
                        Artiste
                      </div>
                    </div>
                  ))}
                </div>
              </section>
            )}

            {unifiedAlbums.length > 0 && (
              <section>
                <div className="aura-section-header">
                  <h2 className="aura-section-title" style={{ fontSize: 16 }}>
                    Albums
                  </h2>
                </div>
                <div className="aura-media-grid">
                  {unifiedAlbums.slice(0, 4).map((album) => (
                    <div
                      key={album.key}
                      role="button"
                      tabIndex={0}
                      className="aura-media-card"
                      onClick={() =>
                        onNavigate({
                          kind: "album",
                          albumKey: album.key,
                          albumTitle: album.title,
                          artistName: album.artistName,
                          coverUri: album.coverUri,
                        })
                      }
                      onKeyDown={(e) => {
                        if (e.key === "Enter" || e.key === " ") {
                          e.preventDefault();
                          onNavigate({
                            kind: "album",
                            albumKey: album.key,
                            albumTitle: album.title,
                            artistName: album.artistName,
                            coverUri: album.coverUri,
                          });
                        }
                      }}
                    >
                      <div style={{ marginBottom: 9 }}>
                        <CoverArt
                          src={album.coverUri}
                          alt={album.title}
                          seed={album.key}
                          fluid
                          radius={6}
                          shadow
                        />
                      </div>
                      {album.localTracks.length > 0 && (
                        <button
                          type="button"
                          className="aura-play-orange aura-card-play"
                          title={`Lire ${album.title}`}
                          aria-label={`Lire ${album.title}`}
                          onClick={(e) => {
                            e.stopPropagation();
                            onPlayContext(
                              album.localTracks,
                              0,
                              "ALBUM",
                              album.key,
                            );
                          }}
                        >
                          <Play
                            size={15}
                            fill="#000000"
                            stroke="#000000"
                            style={{ marginLeft: 2 }}
                          />
                        </button>
                      )}
                      <div className="aura-ellipsis" style={{ fontWeight: 700, fontSize: 13 }}>
                        {album.title}
                      </div>
                      <div className="aura-ellipsis" style={{ fontSize: 12, color: "var(--aura-text-secondary)", marginTop: 2 }}>
                        {album.artistName}
                      </div>
                    </div>
                  ))}
                </div>
              </section>
            )}
          </>
        )}
      </div>

      <TrackContextMenu
        menu={menuState}
        onClose={() => setMenuState(null)}
        onEnqueueNext={onEnqueueNext}
        onOpenArtist={(trk, credit?: ArtistCredit) => {
          const targetName = credit?.name || trk.artist_name;
          onNavigate({
            kind: "artist",
            artistKey: credit?.id || trk.artist_id || `artist::${targetName.toLowerCase()}`,
            artistName: targetName,
            coverUri: credit?.picture_uri ?? trk.cover_uri,
          });
        }}
        onOpenAlbum={(trk) =>
          onNavigate({
            kind: "album",
            albumKey:
              trk.album_id ||
              `album::${trk.album_title.toLowerCase()}::${trk.artist_name.toLowerCase()}`,
            albumTitle: trk.album_title,
            artistName: trk.artist_name,
            coverUri: trk.cover_uri,
          })
        }
        actions={menuActions}
      />
    </div>
  );
}
