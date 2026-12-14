import { useRef, useState } from "react";
import { ChevronLeft, ChevronRight, Pause, Play, ShieldCheck, Sparkles } from "lucide-react";
import type {
  ArtistCredit,
  CloudTrack,
  DesktopRoute,
  MixData,
  MixKind,
  SessionStatus,
} from "../types";
import { isMixReady, mixTrackToCloudTrack } from "../utils/discoveryMix";
import {
  formatTrackCount,
  sortByStrictAddedDesc,
  type RecentListeningContext,
} from "../utils/libraryCatalog";
import { CoverArt, LikedCover, MosaicCover } from "./CoverArt";
import { DiscoveryCoverBadge } from "./DiscoveryIndicator";
import { getMixStatusLabel } from "./MixScreen";
import { HomeSkeleton, Skel } from "./Skeletons";
import type { TrackMenuActions } from "./TrackContextMenu";
import { TrackTable } from "./TrackRow";

interface HomeScreenProps {
  session: SessionStatus | null;
  tracks: CloudTrack[];
  recentContexts: RecentListeningContext[];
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
  recentContexts,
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
  const railRef = useRef<HTMLDivElement | null>(null);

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

  const recentAddedTracks = sortByStrictAddedDesc(tracks).slice(0, 6);

  const scrollRail = (dir: -1 | 1) => {
    railRef.current?.scrollBy({ left: dir * 380, behavior: "smooth" });
  };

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
          <HomeSkeleton />
        ) : (
          <>
            {recentContexts.length > 0 && (
              <section>
                <div className="aura-section-header">
                  <h2 className="aura-section-title" style={{ fontSize: 20 }}>
                    Écoutés récemment
                  </h2>
                  <div style={{ display: "flex", alignItems: "center", gap: 4 }}>
                    <button
                      type="button"
                      className="aura-subtle-icon-btn"
                      title="Défiler vers la gauche"
                      aria-label="Défiler Écoutés récemment vers la gauche"
                      onClick={() => scrollRail(-1)}
                    >
                      <ChevronLeft size={16} />
                    </button>
                    <button
                      type="button"
                      className="aura-subtle-icon-btn"
                      title="Défiler vers la droite"
                      aria-label="Défiler Écoutés récemment vers la droite"
                      onClick={() => scrollRail(1)}
                    >
                      <ChevronRight size={16} />
                    </button>
                  </div>
                </div>

                <div ref={railRef} className="aura-recent-rail aura-scroll-x">
                  {recentContexts.map((ctx) => {
                    const ctxPlaying =
                      isPlaying &&
                      activeContextType === ctx.contextType &&
                      (activeContextId ?? null) === ctx.contextId;
                    return (
                      <div
                        key={ctx.key}
                        role="button"
                        tabIndex={0}
                        className="aura-media-card aura-recent-context-card"
                        onClick={() => onNavigate(ctx.route)}
                        onKeyDown={(e) => {
                          if (e.key === "Enter" || e.key === " ") {
                            e.preventDefault();
                            onNavigate(ctx.route);
                          }
                        }}
                      >
                        <div className="aura-recent-context-art">
                          {ctx.kind === "favorites" ? (
                            <LikedCover fluid radius={6} shadow />
                          ) : ctx.kind === "playlist" && !ctx.coverUri ? (
                            <MosaicCover
                              tracks={ctx.playTracks}
                              fallbackLabel={ctx.title}
                              fluid
                              radius={6}
                              shadow
                            />
                          ) : (
                            <CoverArt
                              src={ctx.coverUri}
                              alt={ctx.title}
                              seed={ctx.key}
                              fluid
                              round={ctx.kind === "artist"}
                              radius={6}
                              shadow
                            />
                          )}
                        </div>

                        {ctx.playTracks.length > 0 && (
                          <button
                            type="button"
                            className="aura-play-orange aura-card-play aura-recent-play"
                            title={ctxPlaying ? "Pause" : `Lire ${ctx.title}`}
                            aria-label={ctxPlaying ? "Pause" : `Lire ${ctx.title}`}
                            onClick={(e) => {
                              e.stopPropagation();
                              onPlayContext(
                                ctx.playTracks,
                                0,
                                ctx.contextType,
                                ctx.contextId,
                              );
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

                        <div
                          className="aura-ellipsis"
                          style={{
                            fontWeight: 700,
                            fontSize: 14,
                            color: ctxPlaying
                              ? "var(--aura-accent)"
                              : "var(--aura-text-primary)",
                          }}
                        >
                          {ctx.title}
                        </div>
                        <div
                          className="aura-ellipsis"
                          style={{
                            fontSize: 12,
                            color: "var(--aura-text-secondary)",
                            marginTop: 3,
                          }}
                        >
                          {ctx.subtitle}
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
                        <div className="aura-cover-badge-wrap">
                          <MosaicCover
                            tracks={mixTracks}
                            fallbackLabel={card.title}
                            size={88}
                            radius={6}
                          />
                          <DiscoveryCoverBadge size="sm" />
                        </div>
                      ) : mixLoading && !card.mix ? (
                        <Skel width={88} height={88} radius={6} />
                      ) : (
                        <div className="aura-discovery-icon-tile">
                          <Sparkles size={28} color="#FF6B00" />
                        </div>
                      )}
                      <div style={{ minWidth: 0, flex: 1 }}>
                        <div className="aura-ellipsis" style={{ fontWeight: 700, fontSize: 16.5 }}>
                          {card.title}
                        </div>
                        {!ready && mixLoading && !card.mix ? (
                          <Skel width={128} height={13} radius={4} style={{ marginTop: 7 }} />
                        ) : (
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
                        )}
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
