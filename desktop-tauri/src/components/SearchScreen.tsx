import { useEffect, useMemo, useState } from "react";
import { Check, CloudDownload, Heart, ListPlus, Pause, Play, Search, X } from "lucide-react";
import type {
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
import { CoverArt } from "./CoverArt";

const RECENT_STORAGE_KEY = "aura_desktop_recent_searches_v1";

function loadRecentSearches(): string[] {
  try {
    const raw = window.localStorage.getItem(RECENT_STORAGE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed)
      ? parsed.filter((x): x is string => typeof x === "string").slice(0, 8)
      : [];
  } catch {
    return [];
  }
}

function saveRecentSearches(items: string[]): void {
  try {
    window.localStorage.setItem(RECENT_STORAGE_KEY, JSON.stringify(items.slice(0, 8)));
  } catch {
    // Ignore storage unavailability cleanly.
  }
}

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
  cloudTracks: CloudTrack[];
  albums: DerivedAlbum[];
  artists: DerivedArtist[];
  activeTrackId: string | null;
  isPlaying: boolean;
  requestedDownloadIds?: Set<string>;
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
  cloudTracks,
  albums,
  artists,
  activeTrackId,
  isPlaying,
  requestedDownloadIds,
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
            setRecentSearches((prev) => {
              const next = [
                trimmed,
                ...prev.filter((item) => item.toLowerCase() !== trimmed.toLowerCase()),
              ].slice(0, 8);
              saveRecentSearches(next);
              return next;
            });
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
  }, [trimmed, onSearch]);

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

  const browseQuickEntries = useMemo(() => {
    const cards: Array<{ label: string; sub: string; seed: string }> = [];
    for (const art of artists.slice(0, 4)) {
      cards.push({ label: art.name, sub: "Artiste Cloud", seed: art.key });
    }
    if (cards.length < 4) {
      for (const alb of albums) {
        if (cards.length >= 4) break;
        cards.push({ label: alb.title, sub: alb.artistName, seed: alb.key });
      }
    }
    if (cards.length === 0) {
      cards.push(
        { label: "Rap FR", sub: "Explorer le catalogue", seed: "cat-rap" },
        { label: "Electro & Synth", sub: "Explorer le catalogue", seed: "cat-synth" },
        { label: "Focus Deep", sub: "Musique instrumentale", seed: "cat-focus" },
        { label: "Ambient Nocturne", sub: "Sessions longues", seed: "cat-ambient" },
      );
    }
    return cards;
  }, [artists, albums]);

  if (!trimmed) {
    return (
      <div className="aura-center-scroll aura-scroll">
        <div className="aura-search-body">
          {recentSearches.length > 0 && (
            <section>
              <div className="aura-section-header">
                <h2 className="aura-section-title" style={{ fontSize: 16 }}>
                  Recherches récentes
                </h2>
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
              </div>
              <div style={{ display: "flex", flexWrap: "wrap", gap: 8 }}>
                {recentSearches.map((term) => (
                  <div
                    key={term}
                    style={{
                      display: "inline-flex",
                      alignItems: "center",
                      background: "var(--aura-bg-chip)",
                      borderRadius: 999,
                      paddingRight: 6,
                    }}
                  >
                    <button
                      type="button"
                      className="aura-pill-btn"
                      onClick={() => onQueryChange(term)}
                    >
                      {term}
                    </button>
                    <button
                      type="button"
                      className="aura-subtle-icon-btn"
                      style={{ width: 20, height: 20 }}
                      title={`Retirer ${term}`}
                      aria-label={`Retirer ${term}`}
                      onClick={() => {
                        const next = recentSearches.filter((x) => x !== term);
                        setRecentSearches(next);
                        saveRecentSearches(next);
                      }}
                    >
                      <X size={11} />
                    </button>
                  </div>
                ))}
              </div>
            </section>
          )}

          <section>
            <div className="aura-section-header">
              <h2 className="aura-section-title" style={{ fontSize: 16 }}>
                Parcourir votre Cloud
              </h2>
            </div>
            <div className="aura-browse-grid">
              {browseQuickEntries.map((item) => (
                <button
                  key={item.seed}
                  type="button"
                  className="aura-browse-tile"
                  style={{ background: getDeterministicPalette(item.seed) }}
                  onClick={() => onQueryChange(item.label)}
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
                    return (
                      <div
                        key={track.id}
                        className="aura-track-row no-date"
                        style={{
                          minHeight: 46,
                          padding: "4px 8px",
                          gridTemplateColumns: playable
                            ? "36px minmax(0, 1fr) 26px 46px 26px"
                            : "36px minmax(0, 1fr) auto 46px",
                          opacity: playable ? 1 : 0.85,
                        }}
                        onDoubleClick={() => {
                          if (playable) onPlayContext([track], 0, "SEARCH", null);
                        }}
                      >
                        <button
                          type="button"
                          disabled={!playable}
                          title={playable ? `Lire ${track.title}` : "Disponible via Cloud"}
                          aria-label={playable ? `Lire ${track.title}` : `${track.title} non synchronisé`}
                          onClick={() => {
                            if (playable) onPlayContext([track], 0, "SEARCH", null);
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
                            onClick={() => onRequestDownload?.(summary)}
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

                        {playable && (
                          <button
                            type="button"
                            className="aura-row-hover aura-subtle-icon-btn"
                            style={{ width: 24, height: 24 }}
                            title="Lire ensuite dans la file d'attente"
                            aria-label="Lire ensuite dans la file d'attente"
                            onClick={() => onEnqueueNext(track)}
                          >
                            <ListPlus size={14} />
                          </button>
                        )}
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
    </div>
  );
}
