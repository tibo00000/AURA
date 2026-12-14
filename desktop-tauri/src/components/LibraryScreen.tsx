import { useEffect, useState, type ReactNode } from "react";
import {
  Check,
  CloudDownload,
  Library,
  ListEnd,
  MoreHorizontal,
  Pause,
  Play,
  RefreshCw,
  Shuffle,
} from "lucide-react";
import * as api from "../api/tauriBridge";
import type {
  AlbumDetailsResponse,
  ArtistCredit,
  ArtistDetailsResponse,
  CloudTrack,
  DerivedAlbum,
  DesktopRoute,
  Playlist,
  TrackSummary,
} from "../types";
import { formatDurationMs, normalizeSearchText } from "../utils/formatters";
import {
  formatCollectionDuration,
  formatTrackCount,
  getHeroTint,
  resolvePlaylistEntries,
  sortByStrictAddedDesc,
} from "../utils/libraryCatalog";
import { CoverArt, MosaicCover } from "./CoverArt";
import { CatalogCardsSkeleton, TrackRowsSkeleton } from "./Skeletons";
import {
  computeTrackMenuContext,
  TrackContextMenu,
  type TrackContextMenuState,
  type TrackMenuActions,
} from "./TrackContextMenu";
import { TrackTable } from "./TrackRow";

function summaryToCloudTrack(item: TrackSummary): CloudTrack {
  return {
    id: item.id,
    title: item.title,
    artist_name:
      item.artists && item.artists.length > 0
        ? item.artists.map((a) => a.name).join(", ")
        : item.display_artist_name || "Artiste inconnu",
    album_title: item.display_album_title || "Album inconnu",
    duration_ms: item.duration_ms ?? 0,
    size_bytes: null,
    mime_type: null,
    cover_uri: item.cover_uri,
    artist_id: item.artist_id,
    album_id: item.album_id,
    updated_at: null,
    is_liked: item.is_liked,
    isrc: item.isrc ?? null,
    artists: item.artists ?? [],
    library_visible: true,
  };
}

interface HeroDetailScreenProps {
  tag: string;
  title: string;
  subtitle: string;
  userInitial: string;
  heroTint: string;
  cover: ReactNode;
  tracks: CloudTrack[];
  addedAtByTrackId?: Map<string, string>;
  contextType: string;
  contextId: string | null;
  activeTrackId: string | null;
  activeContextType: string | null;
  activeContextId: string | null;
  isPlaying: boolean;
  shuffleEnabled: boolean;
  showDate?: boolean;
  loading?: boolean;
  emptyMessage: string;
  extraContent?: ReactNode;
  filterValue?: string;
  onFilterChange?: (val: string) => void;
  playlistId?: string | null;
  currentArtistKey?: string | null;
  currentAlbumKey?: string | null;
  menuActions?: TrackMenuActions;
  onPlayContext: (
    tracks: CloudTrack[],
    index: number,
    contextType: string,
    contextId: string | null,
  ) => void;
  onTogglePlay: () => void;
  onToggleShuffle: () => void;
  onEnqueueNext: (track: CloudTrack) => void;
  onEnqueueLast: (track: CloudTrack) => void;
  onToggleLike: (track: CloudTrack) => void;
  onRefresh?: () => void;
  onNavigate: (route: DesktopRoute) => void;
}

export function HeroDetailScreen({
  tag,
  title,
  subtitle,
  userInitial,
  heroTint,
  cover,
  tracks,
  addedAtByTrackId,
  contextType,
  contextId,
  activeTrackId,
  activeContextType,
  activeContextId,
  isPlaying,
  shuffleEnabled,
  showDate = true,
  loading = false,
  emptyMessage,
  extraContent,
  filterValue,
  onFilterChange,
  playlistId,
  currentArtistKey,
  currentAlbumKey,
  menuActions,
  onPlayContext,
  onTogglePlay,
  onToggleShuffle,
  onEnqueueNext,
  onEnqueueLast,
  onToggleLike,
  onRefresh,
  onNavigate,
}: HeroDetailScreenProps) {
  const [menuOpen, setMenuOpen] = useState(false);

  const isThisContextActive =
    activeContextType === contextType && (activeContextId ?? null) === contextId;
  const isThisContextPlaying = isThisContextActive && isPlaying;

  const navigateToTrackArtist = (track: CloudTrack, credit?: ArtistCredit) => {
    const targetName = credit?.name || track.artist_name;
    const key =
      credit?.id ||
      track.artist_id ||
      `artist::${(targetName.trim() || "Artiste inconnu").toLowerCase()}`;
    onNavigate({
      kind: "artist",
      artistKey: key,
      artistName: targetName,
      coverUri: credit?.picture_uri ?? track.cover_uri,
    });
  };

  const navigateToTrackAlbum = (track: CloudTrack) => {
    const key =
      track.album_id ||
      `album::${(track.album_title.trim() || "Album inconnu").toLowerCase()}::${(track.artist_name.trim() || "Artiste inconnu").toLowerCase()}`;
    onNavigate({
      kind: "album",
      albumKey: key,
      albumTitle: track.album_title,
      artistName: track.artist_name,
      coverUri: track.cover_uri,
    });
  };

  return (
    <div
      className="aura-center-scroll aura-scroll"
      style={{
        background: `linear-gradient(180deg, ${heroTint} 0%, var(--aura-bg-island) 240px)`,
      }}
    >
      <div className="aura-hero-section">
        {cover}
        <div style={{ minWidth: 0, flex: 1 }}>
          <div className="aura-hero-tag">{tag}</div>
          <h1 className="aura-hero-title aura-ellipsis">{title}</h1>
          <div className="aura-hero-meta aura-tabular">
            <span className="aura-hero-avatar">{userInitial}</span>
            <span className="aura-ellipsis">{subtitle}</span>
          </div>
        </div>
      </div>

      <div className="aura-hero-actions">
        <button
          type="button"
          className="aura-play-orange hero"
          title={isThisContextPlaying ? "Pause" : "Lecture"}
          aria-label={isThisContextPlaying ? "Pause" : `Lire ${title}`}
          disabled={tracks.length === 0}
          onClick={() => {
            if (isThisContextActive) {
              onTogglePlay();
            } else if (tracks.length > 0) {
              onPlayContext(tracks, 0, contextType, contextId);
            }
          }}
        >
          {isThisContextPlaying ? (
            <Pause size={20} fill="#000000" stroke="#000000" />
          ) : (
            <Play
              size={20}
              fill="#000000"
              stroke="#000000"
              style={{ marginLeft: 2 }}
            />
          )}
        </button>

        <button
          type="button"
          className={`aura-action-ghost ${shuffleEnabled ? "active" : ""}`}
          title="Lecture aleatoire"
          aria-label="Lecture aleatoire"
          onClick={onToggleShuffle}
        >
          <Shuffle size={18} />
        </button>

        <button
          type="button"
          className="aura-action-ghost"
          title="Plus d'options"
          aria-label="Plus d'options"
          onClick={() => setMenuOpen((prev) => !prev)}
        >
          <MoreHorizontal size={18} />
        </button>

        {onFilterChange !== undefined && filterValue !== undefined && (
          <input
            type="search"
            className="aura-input-field"
            style={{ marginLeft: "auto", maxWidth: 230, padding: "6px 10px" }}
            placeholder="Filtrer cette liste..."
            aria-label="Filtrer les pistes"
            value={filterValue}
            onChange={(e) => onFilterChange(e.target.value)}
          />
        )}

        {menuOpen && (
          <div className="aura-context-menu" role="menu">
            {onRefresh && (
              <button
                type="button"
                className="aura-menu-item"
                role="menuitem"
                onClick={() => {
                  setMenuOpen(false);
                  onRefresh();
                }}
              >
                <RefreshCw size={14} />
                Actualiser depuis le Cloud
              </button>
            )}
            <button
              type="button"
              className="aura-menu-item"
              role="menuitem"
              onClick={() => {
                setMenuOpen(false);
                for (const trk of tracks) {
                  onEnqueueLast(trk);
                }
              }}
            >
              <ListEnd size={14} />
              Ajouter tout a la file
            </button>
          </div>
        )}
      </div>

      {loading && tracks.length === 0 ? (
        <div style={{ padding: "8px 22px 24px" }}>
          <TrackRowsSkeleton count={6} showDate={showDate} />
        </div>
      ) : tracks.length === 0 ? (
        <div
          style={{
            padding: "24px 22px",
            fontSize: 13,
            color: "var(--aura-text-secondary)",
          }}
        >
          {emptyMessage}
        </div>
      ) : (
        <TrackTable
          tracks={tracks}
          addedAtByTrackId={addedAtByTrackId}
          activeTrackId={activeTrackId}
          isPlaying={isPlaying}
          showDate={showDate}
          contextType={contextType}
          contextId={contextId}
          playlistId={playlistId}
          currentArtistKey={currentArtistKey}
          currentAlbumKey={currentAlbumKey}
          menuActions={menuActions}
          onPlayContext={onPlayContext}
          onEnqueueNext={onEnqueueNext}
          onToggleLike={onToggleLike}
          onOpenArtist={navigateToTrackArtist}
          onOpenAlbum={navigateToTrackAlbum}
        />
      )}

      {extraContent}
    </div>
  );
}

interface LibraryScreenProps {
  route: DesktopRoute;
  tracks: CloudTrack[];
  playlists: Playlist[];
  albums: DerivedAlbum[];
  trackById: Map<string, CloudTrack>;
  userEmail: string | null;
  loading: boolean;
  activeTrackId: string | null;
  activeContextType: string | null;
  activeContextId: string | null;
  isPlaying: boolean;
  shuffleEnabled: boolean;
  requestedDownloadIds?: Set<string>;
  menuActions?: TrackMenuActions;
  onRefresh: () => void;
  onPlayContext: (
    tracks: CloudTrack[],
    index: number,
    contextType: string,
    contextId: string | null,
  ) => void;
  onTogglePlay: () => void;
  onToggleShuffle: () => void;
  onEnqueueNext: (track: CloudTrack) => void;
  onEnqueueLast: (track: CloudTrack) => void;
  onToggleLike: (track: CloudTrack) => void;
  onRequestDownload?: (track: TrackSummary) => void;
  onNavigate: (route: DesktopRoute) => void;
}

export function LibraryScreen({
  route,
  tracks,
  playlists,
  albums,
  trackById,
  userEmail,
  loading,
  activeTrackId,
  activeContextType,
  activeContextId,
  isPlaying,
  shuffleEnabled,
  requestedDownloadIds,
  menuActions,
  onRefresh,
  onPlayContext,
  onTogglePlay,
  onToggleShuffle,
  onEnqueueNext,
  onEnqueueLast,
  onToggleLike,
  onRequestDownload,
  onNavigate,
}: LibraryScreenProps) {
  const [filterText, setFilterText] = useState("");
  const [artistDetails, setArtistDetails] = useState<ArtistDetailsResponse | null>(null);
  const [artistDetailsLoading, setArtistDetailsLoading] = useState(false);
  const [albumDetails, setAlbumDetails] = useState<AlbumDetailsResponse | null>(null);
  const [albumDetailsLoading, setAlbumDetailsLoading] = useState(false);
  const [catalogMenuState, setCatalogMenuState] = useState<TrackContextMenuState | null>(null);

  const artistRouteKey = route.kind === "artist" ? route.artistKey : null;
  const albumRouteKey = route.kind === "album" ? route.albumKey : null;

  useEffect(() => {
    if (!artistRouteKey || !artistRouteKey.startsWith("aura:artist:")) {
      setArtistDetails(null);
      setArtistDetailsLoading(false);
      return;
    }
    let cancelled = false;
    setArtistDetails(null);
    setArtistDetailsLoading(true);
    void api
      .getArtistDetails(artistRouteKey)
      .then((res) => {
        if (!cancelled) setArtistDetails(res);
      })
      .catch(() => {})
      .finally(() => {
        if (!cancelled) setArtistDetailsLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [artistRouteKey]);

  useEffect(() => {
    if (!albumRouteKey || !albumRouteKey.startsWith("aura:album:")) {
      setAlbumDetails(null);
      setAlbumDetailsLoading(false);
      return;
    }
    let cancelled = false;
    setAlbumDetails(null);
    setAlbumDetailsLoading(true);
    void api
      .getAlbumDetails(albumRouteKey)
      .then((res) => {
        if (!cancelled) setAlbumDetails(res);
      })
      .catch(() => {})
      .finally(() => {
        if (!cancelled) setAlbumDetailsLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [albumRouteKey]);

  const userName = userEmail ? userEmail.split("@")[0] : "AURA";
  const userInitial = (userName[0] || "A").toUpperCase();

  if (route.kind === "playlist") {
    const playlist = playlists.find((p) => p.id === route.playlistId);
    if (!playlist) {
      return (
        <div
          className="aura-center-scroll aura-scroll"
          style={{ padding: 28, color: "var(--aura-text-secondary)" }}
        >
          Playlist introuvable dans votre espace Cloud.
        </div>
      );
    }
    const entries = resolvePlaylistEntries(playlist, trackById);
    const plTracks = entries.map((e) => e.track);
    const addedMap = new Map<string, string>();
    for (const entry of entries) {
      if (!addedMap.has(entry.track.id)) {
        addedMap.set(entry.track.id, entry.addedAt);
      }
    }

    return (
      <HeroDetailScreen
        tag="Playlist"
        title={playlist.name}
        subtitle={`${userName} • ${formatTrackCount(plTracks.length)}, ${formatCollectionDuration(plTracks)}`}
        userInitial={userInitial}
        heroTint={getHeroTint(playlist.id)}
        cover={
          playlist.cover_uri ? (
            <CoverArt
              src={playlist.cover_uri}
              alt={playlist.name}
              seed={playlist.id}
              size={132}
              radius={6}
              className="aura-hero-cover-box"
              shadow
            />
          ) : (
            <MosaicCover
              tracks={plTracks}
              fallbackLabel={playlist.name}
              size={132}
              radius={6}
              className="aura-hero-cover-box"
              shadow
            />
          )
        }
        tracks={plTracks}
        addedAtByTrackId={addedMap}
        contextType="PLAYLIST"
        contextId={playlist.id}
        activeTrackId={activeTrackId}
        activeContextType={activeContextType}
        activeContextId={activeContextId}
        isPlaying={isPlaying}
        shuffleEnabled={shuffleEnabled}
        showDate
        loading={loading}
        playlistId={playlist.id}
        menuActions={menuActions}
        emptyMessage="Cette playlist ne contient aucun morceau disponible en streaming."
        onPlayContext={onPlayContext}
        onTogglePlay={onTogglePlay}
        onToggleShuffle={onToggleShuffle}
        onEnqueueNext={onEnqueueNext}
        onEnqueueLast={onEnqueueLast}
        onToggleLike={onToggleLike}
        onRefresh={onRefresh}
        onNavigate={onNavigate}
      />
    );
  }

  if (route.kind === "album") {
    const albumTracks = tracks.filter(
      (t) =>
        (t.album_id && t.album_id === route.albumKey) ||
        t.album_title.toLowerCase() === route.albumTitle.toLowerCase(),
    );
    const heroCover =
      route.coverUri ?? albumDetails?.cover_uri ?? albumTracks[0]?.cover_uri ?? null;
    const onlineMissingTracks = (albumDetails?.tracks ?? []).filter(
      (st) => !trackById.has(st.id),
    );
    const releaseSuffix = albumDetails?.release_date
      ? ` • ${albumDetails.release_date.slice(0, 4)}`
      : "";

    return (
      <HeroDetailScreen
        tag="Album"
        title={albumDetails?.title || route.albumTitle}
        subtitle={`${albumDetails?.primary_artist_name || route.artistName}${releaseSuffix} • ${formatTrackCount(albumTracks.length)}, ${formatCollectionDuration(albumTracks)}`}
        userInitial={(route.artistName[0] || "A").toUpperCase()}
        heroTint={getHeroTint(route.albumKey)}
        cover={
          <CoverArt
            src={heroCover}
            alt={route.albumTitle}
            seed={route.albumKey}
            size={132}
            radius={6}
            className="aura-hero-cover-box"
            shadow
          />
        }
        tracks={albumTracks}
        contextType="ALBUM"
        contextId={route.albumKey}
        activeTrackId={activeTrackId}
        activeContextType={activeContextType}
        activeContextId={activeContextId}
        isPlaying={isPlaying}
        shuffleEnabled={shuffleEnabled}
        showDate={false}
        loading={loading}
        currentAlbumKey={route.albumKey}
        menuActions={menuActions}
        emptyMessage={
          onlineMissingTracks.length > 0
            ? "Aucune piste de cet album n'est encore dans votre Cloud. Utilisez la liste catalogue ci-dessous."
            : "Aucune piste de cet album n'est encore synchronisée dans votre Cloud."
        }
        onPlayContext={onPlayContext}
        onTogglePlay={onTogglePlay}
        onToggleShuffle={onToggleShuffle}
        onEnqueueNext={onEnqueueNext}
        onEnqueueLast={onEnqueueLast}
        onToggleLike={onToggleLike}
        onRefresh={onRefresh}
        onNavigate={onNavigate}
        extraContent={
          albumDetailsLoading && !albumDetails ? (
            <section style={{ padding: "8px 22px 28px" }}>
              <div className="aura-section-header">
                <h2 className="aura-section-title">Catalogue en ligne</h2>
              </div>
              <TrackRowsSkeleton count={4} showDate={false} />
            </section>
          ) : onlineMissingTracks.length > 0 ? (
            <section style={{ padding: "8px 22px 28px" }}>
              <div className="aura-section-header">
                <h2 className="aura-section-title">Catalogue en ligne</h2>
              </div>
              <div style={{ display: "flex", flexDirection: "column", gap: 4 }}>
                {onlineMissingTracks.map((item) => {
                  const requested = requestedDownloadIds?.has(item.id) ?? false;
                  const cloudTrack = summaryToCloudTrack(item);
                  return (
                    <div
                      key={item.id}
                      className="aura-track-row no-date"
                      style={{
                        minHeight: 46,
                        padding: "4px 8px",
                        gridTemplateColumns: "36px minmax(0, 1fr) auto 46px 26px",
                      }}
                      onContextMenu={(e) => {
                        e.preventDefault();
                        setCatalogMenuState({
                          track: cloudTrack,
                          x: e.clientX,
                          y: e.clientY,
                          context: computeTrackMenuContext(cloudTrack, {
                            inCloud: Boolean(item.is_available_in_cloud),
                            summary: item,
                            isDownloadRequested: requested,
                            currentAlbumKey: route.albumKey,
                          }),
                        });
                      }}
                    >
                      <CoverArt
                        src={item.cover_uri}
                        alt={item.title}
                        seed={item.id}
                        size={36}
                        radius={4}
                      />
                      <div style={{ minWidth: 0 }}>
                        <div className="aura-ellipsis" style={{ fontSize: 13, fontWeight: 500 }}>
                          {item.title}
                        </div>
                        <div className="aura-ellipsis" style={{ fontSize: 11.5, color: "var(--aura-text-secondary)" }}>
                          {cloudTrack.artist_name}
                        </div>
                      </div>
                      {item.is_available_in_cloud ? (
                        <button
                          type="button"
                          className="aura-pill-btn"
                          style={{ padding: "4px 10px", fontSize: 11 }}
                          onClick={() => onPlayContext([cloudTrack], 0, "ALBUM", route.albumKey)}
                        >
                          <Play size={11} />
                          Lire
                        </button>
                      ) : requested ? (
                        <span className="aura-unsynced-tag">
                          <Check size={11} style={{ marginRight: 4, verticalAlign: "-1px" }} />
                          Demandé
                        </span>
                      ) : (
                        <button
                          type="button"
                          className="aura-pill-btn"
                          style={{ padding: "4px 10px", fontSize: 11 }}
                          title="Télécharger dans le Cloud"
                          onClick={() => onRequestDownload?.(item)}
                        >
                          <CloudDownload size={12} />
                          Cloud
                        </button>
                      )}
                      <span className="aura-tabular" style={{ fontSize: 12, color: "var(--aura-text-secondary)", textAlign: "right" }}>
                        {formatDurationMs(item.duration_ms ?? 0)}
                      </span>
                      <button
                        type="button"
                        className="aura-row-hover aura-subtle-icon-btn"
                        style={{ width: 24, height: 24 }}
                        title={`Plus d'options pour ${item.title}`}
                        aria-label={`Plus d'options pour ${item.title}`}
                        onClick={(e) => {
                          e.stopPropagation();
                          const rect = e.currentTarget.getBoundingClientRect();
                          setCatalogMenuState({
                            track: cloudTrack,
                            x: rect.right - 210,
                            y: rect.bottom + 4,
                            context: computeTrackMenuContext(cloudTrack, {
                              inCloud: Boolean(item.is_available_in_cloud),
                              summary: item,
                              isDownloadRequested: requested,
                              currentAlbumKey: route.albumKey,
                            }),
                          });
                        }}
                      >
                        <MoreHorizontal size={14} />
                      </button>
                    </div>
                  );
                })}
              </div>
              <TrackContextMenu
                menu={catalogMenuState}
                onClose={() => setCatalogMenuState(null)}
                onEnqueueNext={onEnqueueNext}
                onOpenArtist={(trk, credit) => {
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
                    albumKey: trk.album_id || `album::${trk.album_title.toLowerCase()}::${trk.artist_name.toLowerCase()}`,
                    albumTitle: trk.album_title,
                    artistName: trk.artist_name,
                    coverUri: trk.cover_uri,
                  })
                }
                actions={menuActions}
              />
            </section>
          ) : undefined
        }
      />
    );
  }

  if (route.kind === "artist") {
    const artistTracks = tracks.filter(
      (t) =>
        (t.artist_id && t.artist_id === route.artistKey) ||
        (t.artists ?? []).some(
          (c) =>
            c.id === route.artistKey ||
            c.name.toLowerCase() === route.artistName.toLowerCase(),
        ) ||
        t.artist_name.toLowerCase() === route.artistName.toLowerCase(),
    );
    const artistAlbums = albums.filter(
      (al) =>
        (al.artistId && al.artistId === route.artistKey) ||
        al.artistName.toLowerCase() === route.artistName.toLowerCase(),
    );
    const heroCover =
      route.coverUri ?? artistDetails?.picture_uri ?? artistTracks[0]?.cover_uri ?? null;
    const onlineTopTracks = (artistDetails?.top_tracks ?? []).filter(
      (st) => !trackById.has(st.id),
    );
    const onlineAlbums = (artistDetails?.albums ?? []).filter(
      (oa) => !artistAlbums.some((la) => la.id === oa.id),
    );

    return (
      <HeroDetailScreen
        tag="Artiste"
        title={artistDetails?.name || route.artistName}
        subtitle={`${formatTrackCount(artistTracks.length)} dans votre Cloud • ${formatCollectionDuration(artistTracks)}`}
        userInitial={(route.artistName[0] || "A").toUpperCase()}
        heroTint={getHeroTint(route.artistKey)}
        cover={
          <CoverArt
            src={heroCover}
            alt={route.artistName}
            seed={route.artistKey}
            size={132}
            round
            className="aura-hero-cover-box"
            shadow
          />
        }
        tracks={artistTracks}
        contextType="ARTIST"
        contextId={route.artistKey}
        activeTrackId={activeTrackId}
        activeContextType={activeContextType}
        activeContextId={activeContextId}
        isPlaying={isPlaying}
        shuffleEnabled={shuffleEnabled}
        showDate={false}
        loading={loading}
        currentArtistKey={route.artistKey}
        menuActions={menuActions}
        emptyMessage="Aucun titre de cet artiste n'est encore disponible sur votre Cloud."
        onPlayContext={onPlayContext}
        onTogglePlay={onTogglePlay}
        onToggleShuffle={onToggleShuffle}
        onEnqueueNext={onEnqueueNext}
        onEnqueueLast={onEnqueueLast}
        onToggleLike={onToggleLike}
        onRefresh={onRefresh}
        onNavigate={onNavigate}
        extraContent={
          artistAlbums.length > 0 ||
          onlineTopTracks.length > 0 ||
          onlineAlbums.length > 0 ||
          (artistDetailsLoading && !artistDetails) ? (
            <div style={{ display: "flex", flexDirection: "column", gap: 20, padding: "8px 22px 28px" }}>
              {artistDetailsLoading && !artistDetails && (
                <section>
                  <div className="aura-section-header">
                    <h2 className="aura-section-title">Catalogue artiste</h2>
                  </div>
                  <div style={{ display: "flex", flexDirection: "column", gap: 16 }}>
                    <TrackRowsSkeleton count={3} showDate={false} />
                    <CatalogCardsSkeleton count={4} />
                  </div>
                </section>
              )}
              {artistAlbums.length > 0 && (
                <section>
                  <div className="aura-section-header">
                    <h2 className="aura-section-title">Discographie Cloud</h2>
                  </div>
                  <div className="aura-media-grid">
                    {artistAlbums.map((alb) => (
                      <div
                        key={alb.key}
                        role="button"
                        tabIndex={0}
                        className="aura-media-card"
                        onClick={() =>
                          onNavigate({
                            kind: "album",
                            albumKey: alb.key,
                            albumTitle: alb.title,
                            artistName: alb.artistName,
                            coverUri: alb.coverUri,
                          })
                        }
                        onKeyDown={(e) => {
                          if (e.key === "Enter" || e.key === " ") {
                            e.preventDefault();
                            onNavigate({
                              kind: "album",
                              albumKey: alb.key,
                              albumTitle: alb.title,
                              artistName: alb.artistName,
                              coverUri: alb.coverUri,
                            });
                          }
                        }}
                      >
                        <div style={{ marginBottom: 9 }}>
                          <CoverArt
                            src={alb.coverUri}
                            alt={alb.title}
                            seed={alb.key}
                            fluid
                            radius={6}
                            shadow
                          />
                        </div>
                        <button
                          type="button"
                          className="aura-play-orange aura-card-play"
                          title={`Lire ${alb.title}`}
                          aria-label={`Lire ${alb.title}`}
                          onClick={(e) => {
                            e.stopPropagation();
                            onPlayContext(alb.tracks, 0, "ALBUM", alb.key);
                          }}
                        >
                          <Play
                            size={15}
                            fill="#000000"
                            stroke="#000000"
                            style={{ marginLeft: 2 }}
                          />
                        </button>
                        <div className="aura-ellipsis" style={{ fontWeight: 700, fontSize: 13 }}>
                          {alb.title}
                        </div>
                        <div
                          className="aura-ellipsis aura-tabular"
                          style={{ fontSize: 12, color: "var(--aura-text-secondary)", marginTop: 2 }}
                        >
                          {formatTrackCount(alb.tracks.length)}
                        </div>
                      </div>
                    ))}
                  </div>
                </section>
              )}

              {onlineTopTracks.length > 0 && (
                <section>
                  <div className="aura-section-header">
                    <h2 className="aura-section-title">Titres populaires (Catalogue)</h2>
                  </div>
                  <div style={{ display: "flex", flexDirection: "column", gap: 4 }}>
                    {onlineTopTracks.slice(0, 8).map((item) => {
                      const requested = requestedDownloadIds?.has(item.id) ?? false;
                      const cloudTrack = summaryToCloudTrack(item);
                      return (
                        <div
                          key={item.id}
                          className="aura-track-row no-date"
                          style={{
                            minHeight: 46,
                            padding: "4px 8px",
                            gridTemplateColumns: "36px minmax(0, 1fr) auto 46px 26px",
                          }}
                          onContextMenu={(e) => {
                            e.preventDefault();
                            setCatalogMenuState({
                              track: cloudTrack,
                              x: e.clientX,
                              y: e.clientY,
                              context: computeTrackMenuContext(cloudTrack, {
                                inCloud: Boolean(item.is_available_in_cloud),
                                summary: item,
                                isDownloadRequested: requested,
                                currentArtistKey: route.artistKey,
                              }),
                            });
                          }}
                        >
                          <CoverArt src={item.cover_uri} alt={item.title} seed={item.id} size={36} radius={4} />
                          <div style={{ minWidth: 0 }}>
                            <div className="aura-ellipsis" style={{ fontSize: 13, fontWeight: 500 }}>
                              {item.title}
                            </div>
                            <div className="aura-ellipsis" style={{ fontSize: 11.5, color: "var(--aura-text-secondary)" }}>
                              {item.display_album_title || cloudTrack.artist_name}
                            </div>
                          </div>
                          {item.is_available_in_cloud ? (
                            <button
                              type="button"
                              className="aura-pill-btn"
                              style={{ padding: "4px 10px", fontSize: 11 }}
                              onClick={() => onPlayContext([cloudTrack], 0, "ARTIST", route.artistKey)}
                            >
                              <Play size={11} />
                              Lire
                            </button>
                          ) : requested ? (
                            <span className="aura-unsynced-tag">Demandé</span>
                          ) : (
                            <button
                              type="button"
                              className="aura-pill-btn"
                              style={{ padding: "4px 10px", fontSize: 11 }}
                              title="Télécharger dans le Cloud"
                              onClick={() => onRequestDownload?.(item)}
                            >
                              <CloudDownload size={12} />
                              Cloud
                            </button>
                          )}
                          <span className="aura-tabular" style={{ fontSize: 12, color: "var(--aura-text-secondary)", textAlign: "right" }}>
                            {formatDurationMs(item.duration_ms ?? 0)}
                          </span>
                          <button
                            type="button"
                            className="aura-row-hover aura-subtle-icon-btn"
                            style={{ width: 24, height: 24 }}
                            title={`Plus d'options pour ${item.title}`}
                            aria-label={`Plus d'options pour ${item.title}`}
                            onClick={(e) => {
                              e.stopPropagation();
                              const rect = e.currentTarget.getBoundingClientRect();
                              setCatalogMenuState({
                                track: cloudTrack,
                                x: rect.right - 210,
                                y: rect.bottom + 4,
                                context: computeTrackMenuContext(cloudTrack, {
                                  inCloud: Boolean(item.is_available_in_cloud),
                                  summary: item,
                                  isDownloadRequested: requested,
                                  currentArtistKey: route.artistKey,
                                }),
                              });
                            }}
                          >
                            <MoreHorizontal size={14} />
                          </button>
                        </div>
                      );
                    })}
                  </div>
                  <TrackContextMenu
                    menu={catalogMenuState}
                    onClose={() => setCatalogMenuState(null)}
                    onEnqueueNext={onEnqueueNext}
                    onOpenArtist={(trk, credit) => {
                      const targetName = credit?.name || trk.artist_name;
                      onNavigate({
                        kind: "artist",
                        artistKey:
                          credit?.id || trk.artist_id || `artist::${targetName.toLowerCase()}`,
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
                </section>
              )}

              {onlineAlbums.length > 0 && (
                <section>
                  <div className="aura-section-header">
                    <h2 className="aura-section-title">Discographie en ligne</h2>
                  </div>
                  <div className="aura-media-grid">
                    {onlineAlbums.slice(0, 8).map((oa) => (
                      <div
                        key={oa.id}
                        role="button"
                        tabIndex={0}
                        className="aura-media-card"
                        onClick={() =>
                          onNavigate({
                            kind: "album",
                            albumKey: oa.id,
                            albumTitle: oa.title,
                            artistName: oa.primary_artist_name || route.artistName,
                            coverUri: oa.cover_uri,
                          })
                        }
                        onKeyDown={(e) => {
                          if (e.key === "Enter" || e.key === " ") {
                            e.preventDefault();
                            onNavigate({
                              kind: "album",
                              albumKey: oa.id,
                              albumTitle: oa.title,
                              artistName: oa.primary_artist_name || route.artistName,
                              coverUri: oa.cover_uri,
                            });
                          }
                        }}
                      >
                        <div style={{ marginBottom: 9 }}>
                          <CoverArt src={oa.cover_uri} alt={oa.title} seed={oa.id} fluid radius={6} shadow />
                        </div>
                        <div className="aura-ellipsis" style={{ fontWeight: 700, fontSize: 13 }}>
                          {oa.title}
                        </div>
                        <div className="aura-ellipsis" style={{ fontSize: 12, color: "var(--aura-text-secondary)", marginTop: 2 }}>
                          {oa.release_date ? oa.release_date.slice(0, 4) : "Album"}
                        </div>
                      </div>
                    ))}
                  </div>
                </section>
              )}
            </div>
          ) : undefined
        }
      />
    );
  }

  const q = normalizeSearchText(filterText);
  const orderedLibraryTracks = sortByStrictAddedDesc(tracks);
  const filteredTracks = q
    ? orderedLibraryTracks.filter((t) =>
        normalizeSearchText(`${t.title} ${t.artist_name} ${t.album_title}`).includes(q),
      )
    : orderedLibraryTracks;

  return (
    <HeroDetailScreen
      tag="Catalogue Cloud"
      title="Tous les titres"
      subtitle={`${userName} • ${formatTrackCount(filteredTracks.length)}, ${formatCollectionDuration(filteredTracks)}`}
      userInitial={userInitial}
      heroTint="rgba(176, 72, 12, 0.42)"
      cover={
        <div
          className="aura-hero-cover-box"
          style={{
            width: 132,
            height: 132,
            borderRadius: 6,
            background: "linear-gradient(135deg, #252525 0%, #141414 100%)",
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            flexShrink: 0,
            boxShadow: "0 12px 28px rgba(0, 0, 0, 0.52)",
          }}
        >
          <Library size={44} color="#FFFFFF" />
        </div>
      }
      tracks={filteredTracks}
      contextType="LIBRARY"
      contextId={null}
      activeTrackId={activeTrackId}
      activeContextType={activeContextType}
      activeContextId={activeContextId}
      isPlaying={isPlaying}
      shuffleEnabled={shuffleEnabled}
      showDate
      loading={loading}
      filterValue={filterText}
      onFilterChange={setFilterText}
      menuActions={menuActions}
      emptyMessage={
        q
          ? `Aucun titre ne correspond à « ${filterText} ».`
          : "Aucun morceau synchronisé dans votre Cloud."
      }
      onPlayContext={onPlayContext}
      onTogglePlay={onTogglePlay}
      onToggleShuffle={onToggleShuffle}
      onEnqueueNext={onEnqueueNext}
      onEnqueueLast={onEnqueueLast}
      onToggleLike={onToggleLike}
      onRefresh={onRefresh}
      onNavigate={onNavigate}
    />
  );
}
