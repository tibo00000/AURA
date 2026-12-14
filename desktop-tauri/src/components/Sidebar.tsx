import { Home, Pin, RefreshCw, Search, Volume2 } from "lucide-react";
import type {
  CloudTrack,
  DesktopRoute,
  Playlist,
} from "../types";
import { formatTrackCount, resolvePlaylistTracks } from "../utils/libraryCatalog";
import { CoverArt, LikedCover, MosaicCover } from "./CoverArt";
import { SidebarPlaylistsSkeleton, Skel } from "./Skeletons";

interface SidebarProps {
  route: DesktopRoute;
  playlists: Playlist[];
  trackById: Map<string, CloudTrack>;
  likedCount: number;
  activeContextType: string | null;
  activeContextId: string | null;
  isPlaying: boolean;
  loading: boolean;
  onNavigate: (route: DesktopRoute) => void;
  onRefresh: () => void;
}

export function Sidebar({
  route,
  playlists,
  trackById,
  likedCount,
  activeContextType,
  activeContextId,
  isPlaying,
  loading,
  onNavigate,
  onRefresh,
}: SidebarProps) {
  const isPlayingContext = (ctxType: string, ctxId: string | null) =>
    activeContextType === ctxType && (activeContextId ?? null) === ctxId;

  const pinnedPlaylists = playlists.filter((p) => p.is_pinned);
  const regularPlaylists = playlists.filter((p) => !p.is_pinned);

  return (
    <aside className="aura-island aura-left-island" aria-label="Navigation et Bibliothèque">
      <nav className="aura-sidebar-nav" aria-label="Navigation principale">
        <button
          type="button"
          className={`aura-sidebar-nav-btn ${route.kind === "home" ? "selected" : ""}`}
          onClick={() => onNavigate({ kind: "home" })}
        >
          <Home size={16} />
          <span>Accueil</span>
        </button>
        <button
          type="button"
          className={`aura-sidebar-nav-btn ${route.kind === "search" ? "selected" : ""}`}
          onClick={() => onNavigate({ kind: "search" })}
        >
          <Search size={16} />
          <span>Recherche</span>
        </button>
      </nav>

      <div className="aura-panel-header" style={{ paddingTop: 10 }}>
        <span className="aura-panel-title">Bibliothèque</span>
        <button
          type="button"
          className="aura-subtle-icon-btn"
          title="Actualiser la bibliothèque Cloud"
          aria-label="Actualiser la bibliothèque"
          onClick={onRefresh}
          disabled={loading}
        >
          <RefreshCw size={14} className={loading ? "aura-spin" : undefined} />
        </button>
      </div>

      <div className="aura-lib-scroll aura-scroll">
        <button
          type="button"
          className={`aura-lib-row ${route.kind === "favorites" ? "selected" : ""} ${
            isPlayingContext("FAVORITES", null) ? "playing" : ""
          }`}
          onClick={() => onNavigate({ kind: "favorites" })}
        >
          <LikedCover size={42} radius={5} />
          <div style={{ minWidth: 0, flex: 1 }}>
            <div style={{ display: "flex", alignItems: "center", gap: 5 }}>
              <span className="aura-lib-row-title aura-ellipsis">Titres likés</span>
              {isPlayingContext("FAVORITES", null) && isPlaying && (
                <Volume2 size={13} color="#FF6B00" style={{ flexShrink: 0 }} />
              )}
            </div>
            <div className="aura-lib-row-sub aura-ellipsis aura-tabular">
              <Pin size={10} color="#FF6B00" fill="#FF6B00" style={{ flexShrink: 0 }} />
              {loading && likedCount === 0 ? (
                <Skel width={84} height={10} radius={3} />
              ) : (
                <span>Favoris • {formatTrackCount(likedCount)}</span>
              )}
            </div>
          </div>
        </button>

        {loading && playlists.length === 0 ? (
          <SidebarPlaylistsSkeleton count={5} />
        ) : (
          [...pinnedPlaylists, ...regularPlaylists].map((playlist) => {
          const plTracks = resolvePlaylistTracks(playlist, trackById);
          const selected =
            route.kind === "playlist" && route.playlistId === playlist.id;
          const playing = isPlayingContext("PLAYLIST", playlist.id);
          return (
            <button
              key={playlist.id}
              type="button"
              className={`aura-lib-row ${selected ? "selected" : ""} ${
                playing ? "playing" : ""
              }`}
              onClick={() =>
                onNavigate({ kind: "playlist", playlistId: playlist.id })
              }
            >
              {playlist.cover_uri ? (
                <CoverArt
                  src={playlist.cover_uri}
                  alt={playlist.name}
                  seed={playlist.id}
                  size={42}
                  radius={5}
                />
              ) : (
                <MosaicCover
                  tracks={plTracks}
                  fallbackLabel={playlist.name}
                  size={42}
                  radius={5}
                />
              )}
              <div style={{ minWidth: 0, flex: 1 }}>
                <div style={{ display: "flex", alignItems: "center", gap: 5 }}>
                  <span className="aura-lib-row-title aura-ellipsis">
                    {playlist.name}
                  </span>
                  {playing && isPlaying && (
                    <Volume2 size={13} color="#FF6B00" style={{ flexShrink: 0 }} />
                  )}
                </div>
                <div className="aura-lib-row-sub aura-ellipsis aura-tabular">
                  {playlist.is_pinned && (
                    <Pin
                      size={10}
                      color="#FF6B00"
                      fill="#FF6B00"
                      style={{ flexShrink: 0 }}
                    />
                  )}
                  <span>
                    Playlist • {formatTrackCount(plTracks.length || playlist.items.length)}
                  </span>
                </div>
              </div>
            </button>
          );
        })
        )}
      </div>
    </aside>
  );
}
