import { useState } from "react";
import { Pause, Play, ShieldCheck, Sparkles } from "lucide-react";
import type {
  ArtistCredit,
  CloudTrack,
  DesktopRoute,
  MixData,
  MixKind,
  Playlist,
  SessionStatus,
} from "../types";
import { isMixReady, mixTrackToCloudTrack } from "../utils/discoveryMix";
import {
  formatTrackCount,
  resolvePlaylistTracks,
  sortByStrictAddedDesc,
} from "../utils/libraryCatalog";
import { CoverArt, LikedCover, MosaicCover } from "./CoverArt";
import { getMixStatusLabel } from "./MixScreen";
import {
  computeTrackMenuContext,
  TrackContextMenu,
  type TrackContextMenuState,
  type TrackMenuActions,
} from "./TrackContextMenu";
import { TrackTable } from "./TrackRow";

interface HomeScreenProps {
  session: SessionStatus | null;
  tracks: CloudTrack[];
  recentlyPlayedTracks: CloudTrack[];
  playlists: Playlist[];
  trackById: Map<string, CloudTrack>;
  likedCount: number;
  loading: boolean;
  weeklyMix: MixData | null;
  artistExplorationMix: MixData | null;
  mixLoading: boolean;
  activeTrackId: string | null;
  activeContextType: string | null;
  activeContextId: string | null;
  isPlaying: boolean;
  menuActions?: TrackMenuActions;
  onNavigate: (route: DesktopRoute) => void;
  onPlayContext: (
    tracks: CloudTrack[],
    index: number,
    contextType: string,
    contextId: string | null,
  ) => void;
  onPlayMix: (kind: MixKind) => void;
  onEnqueueNext: (track: CloudTrack) => void;
  onToggleLike: (track: CloudTrack) => void;
  onOpenSettings: () => void;
  onLogin: (email: string, password: string) => Promise<void>;
  authBusy: boolean;
}

export function HomeScreen({
  session,
  tracks,
  recentlyPlayedTracks,
  playlists,
  trackById,
  likedCount,
  loading,
  weeklyMix,
  artistExplorationMix,
  mixLoading,
  activeTrackId,
  activeContextType,
  activeContextId,
  isPlaying,
  menuActions,
  onNavigate,
  onPlayContext,
  onPlayMix,
  onEnqueueNext,
  onToggleLike,
  onOpenSettings,
  onLogin,
  authBusy,
}: HomeScreenProps) {
  const [recentMenuState, setRecentMenuState] = useState<TrackContextMenuState | null>(null);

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

  const likedTracks = tracks.filter((t) => t.is_liked);
  const recentAddedTracks = sortByStrictAddedDesc(tracks).slice(0, 6);

  const quickItems: Array<{
    key: string;
    title: string;
    route: DesktopRoute;
    playTracks: CloudTrack[];
    ctxType: string;
    ctxId: string | null;
    kind: "liked" | "playlist";
    coverUri?: string | null;
  }> = [
    {
      key: "favorites",
      title: "Titres likés",
      route: { kind: "favorites" },
      playTracks: likedTracks,
      ctxType: "FAVORITES",
      ctxId: null,
      kind: "liked",
    },
    ...playlists.slice(0, 5).map((p) => ({
      key: `pl-${p.id}`,
      title: p.name,
      route: { kind: "playlist" as const, playlistId: p.id },
      playTracks: resolvePlaylistTracks(p, trackById),
      ctxType: "PLAYLIST",
      ctxId: p.id,
      kind: "playlist" as const,
      coverUri: p.cover_uri,
    })),
  ];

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

  const discoveryCards: Array<{
    kind: MixKind;
    title: string;
    contextType: string;
    mix: MixData | null;
  }> = [
    {
      kind: "weekly",
      title: "Ta découverte de la semaine",
      contextType: "WEEKLY_MIX",
      mix: weeklyMix,
    },
    {
      kind: "artist_exploration",
      title: "Exploration artistes",
      contextType: "ARTIST_EXPLORATION",
      mix: artistExplorationMix,
    },
  ];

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
        background:
          "linear-gradient(180deg, rgba(196, 82, 12, 0.32) 0%, rgba(110, 42, 6, 0.12) 120px, var(--aura-bg-island) 240px)",
      }}
    >
      <div className="aura-home-body">
        {loading && tracks.length === 0 ? (
          <div style={{ display: "flex", flexDirection: "column", gap: 10 }}>
            <div className="aura-skeleton" />
            <div className="aura-skeleton" />
            <div className="aura-skeleton" />
            <div className="aura-skeleton" />
          </div>
        ) : (
          <>
            {quickItems.length > 0 && (
              <div className="aura-quick-grid">
                {quickItems.slice(0, 6).map((item) => {
                  const ctxPlaying =
                    isPlaying &&
                    activeContextType === item.ctxType &&
                    (activeContextId ?? null) === item.ctxId;
                  return (
                    <div key={item.key} className="aura-quick-card">
                      <button
                        type="button"
                        style={{
                          display: "flex",
                          alignItems: "center",
                          gap: 10,
                          flex: 1,
                          minWidth: 0,
                          height: "100%",
                          textAlign: "left",
                        }}
                        onClick={() => onNavigate(item.route)}
                      >
                        {item.kind === "liked" ? (
                          <LikedCover size={68} radius={0} />
                        ) : item.kind === "playlist" && !item.coverUri ? (
                          <MosaicCover
                            tracks={item.playTracks}
                            fallbackLabel={item.title}
                            size={68}
                            radius={0}
                          />
                        ) : (
                          <CoverArt
                            src={item.coverUri}
                            alt={item.title}
                            seed={item.key}
                            size={68}
                            radius={0}
                          />
                        )}
                        <span
                          className="aura-ellipsis"
                          style={{ fontWeight: 700, fontSize: 14 }}
                        >
                          {item.title}
                        </span>
                      </button>

                      {item.playTracks.length > 0 && (
                        <button
                          type="button"
                          className="aura-quick-play"
                          title={ctxPlaying ? "Pause" : `Lire ${item.title}`}
                          aria-label={ctxPlaying ? "Pause" : `Lire ${item.title}`}
                          onClick={(e) => {
                            e.stopPropagation();
                            onPlayContext(
                              item.playTracks,
                              0,
                              item.ctxType,
                              item.ctxId,
                            );
                          }}
                        >
                          {ctxPlaying ? (
                            <Pause size={15} fill="#000000" stroke="#000000" />
                          ) : (
                            <Play
                              size={15}
                              fill="#000000"
                              stroke="#000000"
                              style={{ marginLeft: 1.5 }}
                            />
                          )}
                        </button>
                      )}
                    </div>
                  );
                })}
              </div>
            )}

            {recentlyPlayedTracks.length > 0 && (
              <section>
                <div className="aura-section-header">
                  <h2 className="aura-section-title" style={{ fontSize: 20 }}>
                    Écoutés récemment
                  </h2>
                </div>
                <div className="aura-recent-grid">
                  {recentlyPlayedTracks.slice(0, 8).map((track, idx) => {
                    const trackPlaying = isPlaying && activeTrackId === track.id;
                    return (
                      <div
                        key={`recent-${track.id}-${idx}`}
                        role="button"
                        tabIndex={0}
                        className="aura-media-card aura-recent-card"
                        onClick={() =>
                          onPlayContext(
                            recentlyPlayedTracks,
                            idx,
                            "RECENTLY_PLAYED",
                            null,
                          )
                        }
                        onKeyDown={(e) => {
                          if (e.key === "Enter" || e.key === " ") {
                            e.preventDefault();
                            onPlayContext(
                              recentlyPlayedTracks,
                              idx,
                              "RECENTLY_PLAYED",
                              null,
                            );
                          }
                        }}
                        onContextMenu={(e) => {
                          e.preventDefault();
                          setRecentMenuState({
                            track,
                            x: e.clientX,
                            y: e.clientY,
                            context: computeTrackMenuContext(track, { inCloud: true }),
                          });
                        }}
                      >
                        <div style={{ marginBottom: 12 }}>
                          <CoverArt
                            src={track.cover_uri}
                            alt={track.title}
                            seed={`${track.album_title}-${track.artist_name}`}
                            fluid
                            radius={6}
                            shadow
                          />
                        </div>
                        <button
                          type="button"
                          className="aura-play-orange aura-card-play aura-recent-play"
                          title={trackPlaying ? "Pause" : `Lire ${track.title}`}
                          aria-label={trackPlaying ? "Pause" : `Lire ${track.title}`}
                          onClick={(e) => {
                            e.stopPropagation();
                            onPlayContext(
                              recentlyPlayedTracks,
                              idx,
                              "RECENTLY_PLAYED",
                              null,
                            );
                          }}
                        >
                          {trackPlaying ? (
                            <Pause size={17} fill="#000000" stroke="#000000" />
                          ) : (
                            <Play
                              size={17}
                              fill="#000000"
                              stroke="#000000"
                              style={{ marginLeft: 2 }}
                            />
                          )}
                        </button>
                        <div
                          className="aura-ellipsis"
                          style={{
                            fontWeight: 700,
                            fontSize: 14.5,
                            color:
                              activeTrackId === track.id
                                ? "var(--aura-accent)"
                                : "var(--aura-text-primary)",
                          }}
                        >
                          {track.title}
                        </div>
                        <div
                          className="aura-ellipsis"
                          style={{
                            fontSize: 12.5,
                            color: "var(--aura-text-secondary)",
                            marginTop: 3,
                          }}
                        >
                          {track.artist_name}
                        </div>
                      </div>
                    );
                  })}
                </div>
              </section>
            )}

            <section>
              <div className="aura-section-header">
                <h2 className="aura-section-title" style={{ fontSize: 20 }}>
                  Découvertes
                </h2>
              </div>
              <div className="aura-discovery-grid">
                {discoveryCards.map((card) => {
                  const ready = isMixReady(card.mix);
                  const mixTracks = ready
                    ? (card.mix?.tracks ?? []).map((t) =>
                        mixTrackToCloudTrack(t, trackById.get(t.id)),
                      )
                    : [];
                  const ctxPlaying =
                    isPlaying &&
                    activeContextType === card.contextType &&
                    activeContextId === card.kind;

                  return (
                    <div
                      key={card.kind}
                      role="button"
                      tabIndex={0}
                      className="aura-discovery-card"
                      onClick={() => onNavigate({ kind: "mix", mixKind: card.kind })}
                      onKeyDown={(e) => {
                        if (e.key === "Enter" || e.key === " ") {
                          e.preventDefault();
                          onNavigate({ kind: "mix", mixKind: card.kind });
                        }
                      }}
                    >
                      {ready ? (
                        <MosaicCover
                          tracks={mixTracks}
                          fallbackLabel={card.title}
                          size={88}
                          radius={6}
                        />
                      ) : (
                        <div className="aura-discovery-icon-tile">
                          <Sparkles size={28} color="#FF6B00" />
                        </div>
                      )}
                      <div style={{ minWidth: 0, flex: 1 }}>
                        <div className="aura-ellipsis" style={{ fontWeight: 700, fontSize: 16.5 }}>
                          {card.title}
                        </div>
                        <div
                          className="aura-ellipsis aura-tabular"
                          style={{
                            fontSize: 13,
                            color: "var(--aura-text-secondary)",
                            marginTop: 5,
                          }}
                        >
                          {getMixStatusLabel(card.mix, mixLoading)}
                        </div>
                      </div>
                      {ready && (
                        <button
                          type="button"
                          className="aura-play-orange aura-discovery-play"
                          title={ctxPlaying ? "Pause" : `Lire ${card.title}`}
                          aria-label={ctxPlaying ? "Pause" : `Lire ${card.title}`}
                          onClick={(e) => {
                            e.stopPropagation();
                            onPlayMix(card.kind);
                          }}
                        >
                          {ctxPlaying ? (
                            <Pause size={17} fill="#000000" stroke="#000000" />
                          ) : (
                            <Play
                              size={17}
                              fill="#000000"
                              stroke="#000000"
                              style={{ marginLeft: 2 }}
                            />
                          )}
                        </button>
                      )}
                    </div>
                  );
                })}
              </div>
            </section>

            <section style={{ marginLeft: -12, marginRight: -12 }}>
              <div
                className="aura-section-header"
                style={{ paddingLeft: 12, paddingRight: 12 }}
              >
                <div>
                  <h2 className="aura-section-title">Ajouts récents</h2>
                  <p
                    className="aura-tabular"
                    style={{ fontSize: 12, color: "var(--aura-text-secondary)" }}
                  >
                    {formatTrackCount(tracks.length)} synchronisés • {likedCount} likés
                  </p>
                </div>
                {tracks.length > 0 && (
                  <button
                    type="button"
                    className="aura-pill-btn"
                    onClick={() => onNavigate({ kind: "library" })}
                  >
                    Tout voir
                  </button>
                )}
              </div>

              {recentAddedTracks.length === 0 ? (
                <div
                  style={{
                    color: "var(--aura-text-secondary)",
                    fontSize: 13,
                    padding: "16px 12px",
                  }}
                >
                  Aucun morceau synchronisé dans votre espace Cloud pour ce compte.
                </div>
              ) : (
                <TrackTable
                  tracks={recentAddedTracks}
                  activeTrackId={activeTrackId}
                  isPlaying={isPlaying}
                  showDate
                  contextType="HOME_RECENT"
                  contextId={null}
                  menuActions={menuActions}
                  onPlayContext={onPlayContext}
                  onEnqueueNext={onEnqueueNext}
                  onToggleLike={onToggleLike}
                  onOpenArtist={navigateToTrackArtist}
                  onOpenAlbum={navigateToTrackAlbum}
                />
              )}
            </section>
          </>
        )}
      </div>

      <TrackContextMenu
        menu={recentMenuState}
        onClose={() => setRecentMenuState(null)}
        onEnqueueNext={onEnqueueNext}
        onOpenArtist={navigateToTrackArtist}
        onOpenAlbum={navigateToTrackAlbum}
        actions={menuActions}
      />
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
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");

  return (
    <div
      className="aura-center-scroll aura-scroll"
      style={{
        padding: 28,
        alignItems: "center",
        justifyContent: "center",
      }}
    >
      <div
        className="aura-surface-card"
        style={{
          width: "100%",
          maxWidth: 410,
          padding: 24,
          border: "1px solid rgba(255, 255, 255, 0.08)",
        }}
      >
        <div style={{ display: "flex", alignItems: "center", gap: 11 }}>
          <ShieldCheck size={22} color="#FF6B00" style={{ flexShrink: 0 }} />
          <div>
            <h1 style={{ fontSize: 20, fontWeight: 800 }}>Connexion AURA Cloud</h1>
            <p style={{ fontSize: 12, color: "var(--aura-text-secondary)", marginTop: 2 }}>
              Jetons Supabase chiffrés localement par Windows DPAPI.
            </p>
          </div>
        </div>

        {authReason && (
          <div
            style={{
              fontSize: 12,
              color: "#FFD4D4",
              background: "rgba(255, 82, 82, 0.14)",
              borderRadius: 6,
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
              className="aura-input-field"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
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
              className="aura-input-field"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              placeholder="Mot de passe"
            />
          </div>
          <div style={{ display: "flex", gap: 8, marginTop: 4 }}>
            <button
              type="submit"
              className="aura-pill-btn accent"
              disabled={authBusy}
              style={{ flex: 1, justifyContent: "center", padding: "9px 14px" }}
            >
              {authBusy ? "Connexion..." : "Se connecter"}
            </button>
            <button
              type="button"
              className="aura-pill-btn"
              onClick={onOpenSettings}
            >
              Paramètres
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
