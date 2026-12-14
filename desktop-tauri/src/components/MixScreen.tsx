import { useState } from "react";
import {
  Disc3,
  FileSearch,
  Heart,
  MoreHorizontal,
  Pause,
  Play,
  RefreshCw,
  Shuffle,
  ThumbsDown,
  ThumbsUp,
} from "lucide-react";
import type {
  ArtistCredit,
  CloudTrack,
  DesktopRoute,
  MixData,
  MixKind,
  MixProcedureData,
  MixTrack,
} from "../types";
import { isMixReady, mixTrackToCloudTrack } from "../utils/discoveryMix";
import { formatDurationMs } from "../utils/formatters";
import {
  formatCollectionDuration,
  formatTrackCount,
  getHeroTint,
} from "../utils/libraryCatalog";
import { CoverArt, MosaicCover } from "./CoverArt";
import {
  computeTrackMenuContext,
  TrackContextMenu,
  type TrackContextMenuState,
  type TrackMenuActions,
} from "./TrackContextMenu";

interface MixScreenProps {
  mixKind: MixKind;
  mix: MixData | null;
  loading: boolean;
  actionBusy: boolean;
  trackById: Map<string, CloudTrack>;
  activeTrackId: string | null;
  activeContextType: string | null;
  activeContextId: string | null;
  isPlaying: boolean;
  menuActions?: TrackMenuActions;
  onRefreshState: () => void;
  onRenewMix: () => void;
  onPlayMix: (startIndex?: number) => void;
  onTogglePlay: () => void;
  onInterleaveMix: () => void;
  onOpenProcedure: () => void;
  onSetFeedback: (trackId: string, value: number) => void;
  onEnqueueNext: (track: CloudTrack) => void;
  onToggleLike: (track: CloudTrack) => void;
  onNavigate: (route: DesktopRoute) => void;
}

export function getMixDisplayMeta(kind: MixKind): {
  tag: string;
  title: string;
  contextType: string;
  heroSeed: string;
} {
  if (kind === "artist_exploration") {
    return {
      tag: "Exploration artistes",
      title: "Exploration artistes",
      contextType: "ARTIST_EXPLORATION",
      heroSeed: "mix-artist-exploration",
    };
  }
  return {
    tag: "Mix hebdomadaire",
    title: "Ta découverte de la semaine",
    contextType: "WEEKLY_MIX",
    heroSeed: "mix-weekly",
  };
}

export function getMixStatusLabel(mix: MixData | null, loading: boolean): string {
  if (loading && !mix) return "Chargement du mix...";
  if (!mix || mix.status === "uninitialized") return "À préparer";
  if (mix.status === "pending" || mix.status === "preparing") {
    return `Préparation ${mix.ready_count}/${mix.total || 30}`;
  }
  if (mix.status === "failed") return "Préparation interrompue";
  if (isMixReady(mix)) return `30 titres • ${mix.week || "Prêt"}`;
  return `Préparation ${mix.ready_count}/${mix.total || 30}`;
}

export function MixScreen({
  mixKind,
  mix,
  loading,
  actionBusy,
  trackById,
  activeTrackId,
  activeContextType,
  activeContextId,
  isPlaying,
  menuActions,
  onRefreshState,
  onRenewMix,
  onPlayMix,
  onTogglePlay,
  onInterleaveMix,
  onOpenProcedure,
  onSetFeedback,
  onEnqueueNext,
  onToggleLike,
  onNavigate,
}: MixScreenProps) {
  const [openFeedbackTrackId, setOpenFeedbackTrackId] = useState<string | null>(null);
  const [menuState, setMenuState] = useState<TrackContextMenuState | null>(null);
  const meta = getMixDisplayMeta(mixKind);
  const ready = isMixReady(mix);
  const isPreparing =
    mix?.status === "pending" ||
    mix?.status === "preparing" ||
    (mix?.status === "ready" && !ready);

  const cloudTracks: CloudTrack[] = ready
    ? (mix?.tracks ?? []).map((t) => mixTrackToCloudTrack(t, trackById.get(t.id)))
    : [];

  const isThisContextActive =
    activeContextType === meta.contextType && activeContextId === mixKind;
  const isThisContextPlaying = isThisContextActive && isPlaying;

  const subtitle = ready
    ? `${mix?.week ? `Semaine ${mix.week} • ` : ""}${formatTrackCount(cloudTracks.length)}, ${formatCollectionDuration(cloudTracks)}`
    : getMixStatusLabel(mix, loading);

  const progressPct = mix?.total
    ? Math.max(0, Math.min(100, Math.round((mix.ready_count / mix.total) * 100)))
    : 0;

  return (
    <div
      className="aura-center-scroll aura-scroll"
      style={{
        background: `linear-gradient(180deg, ${getHeroTint(meta.heroSeed)} 0%, var(--aura-bg-island) 240px)`,
      }}
    >
      <div className="aura-hero-section">
        {ready ? (
          <MosaicCover
            tracks={cloudTracks}
            fallbackLabel={meta.title}
            size={132}
            radius={6}
            className="aura-hero-cover-box"
            shadow
          />
        ) : (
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
            <Disc3 size={42} color="#FF6B00" />
          </div>
        )}

        <div style={{ minWidth: 0, flex: 1 }}>
          <div className="aura-hero-tag">{meta.tag}</div>
          <h1 className="aura-hero-title aura-ellipsis">{meta.title}</h1>
          <div className="aura-hero-meta aura-tabular">
            <span className="aura-ellipsis">{subtitle}</span>
          </div>
        </div>
      </div>

      <div className="aura-hero-actions" style={{ flexWrap: "wrap" }}>
        <button
          type="button"
          className="aura-play-orange hero"
          title={isThisContextPlaying ? "Pause" : `Lire ${meta.title}`}
          aria-label={isThisContextPlaying ? "Pause" : `Lire ${meta.title}`}
          disabled={!ready}
          onClick={() => {
            if (isThisContextActive) {
              onTogglePlay();
            } else if (ready) {
              onPlayMix(0);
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
          className="aura-pill-btn"
          disabled={!ready}
          title="Lire 2 favoris puis 1 découverte"
          onClick={onInterleaveMix}
        >
          <Shuffle size={14} />
          Mélanger aux favoris
        </button>

        <button
          type="button"
          className="aura-pill-btn"
          disabled={actionBusy}
          onClick={onRenewMix}
        >
          <RefreshCw size={13} />
          {!mix || mix.status === "uninitialized"
            ? "Préparer le mix"
            : "Renouveler"}
        </button>

        <button
          type="button"
          className="aura-pill-btn"
          onClick={onOpenProcedure}
        >
          <FileSearch size={13} />
          Voir la préparation
        </button>

        <button
          type="button"
          className="aura-action-ghost"
          title="Actualiser l'état (lecture seule)"
          aria-label="Actualiser l'état du mix"
          disabled={loading}
          onClick={onRefreshState}
        >
          <RefreshCw size={16} />
        </button>
      </div>

      {loading && !mix ? (
        <div
          style={{
            padding: "8px 22px 24px",
            display: "flex",
            flexDirection: "column",
            gap: 8,
          }}
        >
          <div className="aura-skeleton" />
          <div className="aura-skeleton" />
          <div className="aura-skeleton" />
        </div>
      ) : isPreparing ? (
        <div style={{ padding: "8px 22px 26px", display: "flex", flexDirection: "column", gap: 14 }}>
          <div className="aura-surface-card">
            <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 12 }}>
              <div>
                <div style={{ fontSize: 14, fontWeight: 700 }}>
                  Préparation des 30 découvertes
                </div>
                <div style={{ fontSize: 12, color: "var(--aura-text-secondary)", marginTop: 2 }}>
                  {mix?.message || "Collecte et téléchargement des pistes en arrière-plan sur le serveur."}
                </div>
              </div>
              <span className="aura-tabular" style={{ fontSize: 13, fontWeight: 700, color: "var(--aura-accent)" }}>
                {mix?.ready_count ?? 0} / {mix?.total || 30}
              </span>
            </div>
            <div className="aura-mix-progress-track">
              <div
                className="aura-mix-progress-fill"
                style={{ width: `${progressPct}%` }}
              />
            </div>
            <div style={{ display: "flex", gap: 8 }}>
              <button type="button" className="aura-pill-btn" onClick={onRefreshState}>
                <RefreshCw size={12} />
                Actualiser l&apos;état
              </button>
              <button type="button" className="aura-pill-btn" onClick={onOpenProcedure}>
                <FileSearch size={12} />
                Détail de préparation
              </button>
            </div>
          </div>
          <div className="aura-skeleton" />
          <div className="aura-skeleton" />
          <div className="aura-skeleton" />
        </div>
      ) : !ready ? (
        <div style={{ padding: "8px 22px 26px" }}>
          <div className="aura-surface-card">
            <div style={{ fontSize: 14, fontWeight: 700 }}>
              {mix?.status === "failed"
                ? "La préparation du mix n'a pas abouti"
                : "Ce mix n'est pas encore préparé"}
            </div>
            <div style={{ fontSize: 12.5, color: "var(--aura-text-secondary)" }}>
              {mix?.message ||
                "Lancez la préparation pour sélectionner 30 titres hors bibliothèque à partir de vos favoris et écoutes."}
            </div>
            <div style={{ display: "flex", gap: 8, flexWrap: "wrap" }}>
              <button
                type="button"
                className="aura-pill-btn accent"
                disabled={actionBusy}
                onClick={onRenewMix}
              >
                <RefreshCw size={13} />
                {mix?.status === "failed" ? "Réessayer" : "Préparer maintenant"}
              </button>
              <button
                type="button"
                className="aura-pill-btn"
                onClick={onOpenProcedure}
              >
                <FileSearch size={13} />
                Voir la préparation
              </button>
            </div>
          </div>
        </div>
      ) : (
        <div className="aura-track-table-wrap">
          <div className="aura-mix-header">
            <span style={{ textAlign: "center" }}>#</span>
            <span>TITRE</span>
            <span>ALBUM</span>
            <span style={{ textAlign: "center" }}>AVIS</span>
            <span style={{ textAlign: "right" }}>DURÉE</span>
            <span />
          </div>

          <div style={{ display: "flex", flexDirection: "column", gap: 2, marginTop: 4 }}>
            {(mix?.tracks ?? []).map((mixTrack: MixTrack, idx: number) => {
              const cloudTrack = cloudTracks[idx];
              const active = activeTrackId === mixTrack.id;
              const isAddedToLibrary = Boolean(
                mixTrack.feedback === 1 ||
                  mixTrack.library_visible ||
                  trackById.get(mixTrack.id)?.library_visible === true,
              );
              const effectiveFeedback =
                mixTrack.feedback === -1 ? -1 : isAddedToLibrary ? 1 : 0;
              const isExcluded = effectiveFeedback === -1;
              const popoverOpen = openFeedbackTrackId === mixTrack.id;

              return (
                <div
                  key={mixTrack.id}
                  className={`aura-mix-row ${isExcluded ? "is-excluded" : ""}`}
                  onDoubleClick={() => onPlayMix(idx)}
                  onContextMenu={(e) => {
                    e.preventDefault();
                    setMenuState({
                      track: cloudTrack,
                      x: e.clientX,
                      y: e.clientY,
                      context: computeTrackMenuContext(cloudTrack, {
                        inCloud: true,
                        isMixContext: true,
                      }),
                    });
                  }}
                >
                  <div
                    className="aura-tabular"
                    style={{
                      display: "flex",
                      justifyContent: "center",
                      fontSize: 13,
                      color: active ? "var(--aura-accent)" : "var(--aura-text-secondary)",
                    }}
                  >
                    <span className="aura-idx-num">
                      {active && isPlaying ? (
                        <span className="aura-eq playing" aria-label="En lecture">
                          <span />
                          <span />
                          <span />
                        </span>
                      ) : (
                        idx + 1
                      )}
                    </span>
                    <button
                      type="button"
                      className="aura-idx-play"
                      title={active && isPlaying ? "Pause" : `Lire ${cloudTrack.title}`}
                      aria-label={active && isPlaying ? "Pause" : `Lire ${cloudTrack.title}`}
                      onClick={() => onPlayMix(idx)}
                    >
                      {active && isPlaying ? (
                        <Pause size={13} fill="#FF6B00" stroke="#FF6B00" />
                      ) : (
                        <Play size={13} fill="#FFFFFF" stroke="#FFFFFF" style={{ marginLeft: 1 }} />
                      )}
                    </button>
                  </div>

                  <div style={{ display: "flex", alignItems: "center", gap: 10, minWidth: 0 }}>
                    <CoverArt
                      src={cloudTrack.cover_uri}
                      alt={cloudTrack.title}
                      seed={`${cloudTrack.album_title}-${cloudTrack.artist_name}`}
                      size={36}
                      radius={4}
                    />
                    <div style={{ minWidth: 0, flex: 1 }}>
                      <div
                        className="aura-ellipsis"
                        style={{
                          fontSize: 13,
                          fontWeight: 500,
                          color: active ? "var(--aura-accent)" : "var(--aura-text-primary)",
                        }}
                      >
                        {cloudTrack.title}
                      </div>
                      <button
                        type="button"
                        className="aura-col-link aura-ellipsis"
                        style={{ maxWidth: "100%", display: "block" }}
                        onClick={() =>
                          onNavigate({
                            kind: "artist",
                            artistKey:
                              cloudTrack.artist_id ||
                              `artist::${cloudTrack.artist_name.toLowerCase()}`,
                            artistName: cloudTrack.artist_name,
                            coverUri: cloudTrack.cover_uri,
                          })
                        }
                      >
                        {isExcluded ? `Écarté · ${cloudTrack.artist_name}` : cloudTrack.artist_name}
                      </button>
                      {mixTrack.reason && (
                        <div
                          className="aura-ellipsis"
                          style={{ fontSize: 11, color: "var(--aura-text-muted)", marginTop: 1 }}
                          title={mixTrack.reason}
                        >
                          {mixTrack.reason}
                        </div>
                      )}
                    </div>
                  </div>

                  <button
                    type="button"
                    className="aura-col-link aura-ellipsis"
                    style={{ maxWidth: "100%", fontSize: 12.5 }}
                    onClick={() =>
                      onNavigate({
                        kind: "album",
                        albumKey:
                          cloudTrack.album_id ||
                          `album::${cloudTrack.album_title.toLowerCase()}::${cloudTrack.artist_name.toLowerCase()}`,
                        albumTitle: cloudTrack.album_title,
                        artistName: cloudTrack.artist_name,
                        coverUri: cloudTrack.cover_uri,
                      })
                    }
                  >
                    {cloudTrack.album_title}
                  </button>

                  <div className="aura-mix-feedback-cell">
                    {popoverOpen ? (
                      <div className="aura-feedback-bubble" role="group" aria-label={`Avis pour ${cloudTrack.title}`}>
                        <button
                          type="button"
                          className={`aura-feedback-icon-btn ${effectiveFeedback === 1 ? "positive" : ""}`}
                          title="Ajouter à la bibliothèque"
                          aria-label={`Ajouter ${cloudTrack.title} à la bibliothèque`}
                          onClick={() => {
                            onSetFeedback(mixTrack.id, effectiveFeedback === 1 ? 0 : 1);
                            setOpenFeedbackTrackId(null);
                          }}
                        >
                          <ThumbsUp size={13} />
                        </button>
                        <button
                          type="button"
                          className={`aura-feedback-icon-btn ${effectiveFeedback === -1 ? "negative" : ""}`}
                          title="Exclure des prochains mix"
                          aria-label={`Exclure ${cloudTrack.title} des prochains mix`}
                          onClick={() => {
                            onSetFeedback(mixTrack.id, effectiveFeedback === -1 ? 0 : -1);
                            setOpenFeedbackTrackId(null);
                          }}
                        >
                          <ThumbsDown size={13} />
                        </button>
                      </div>
                    ) : (
                      <button
                        type="button"
                        className={`aura-feedback-trigger ${
                          effectiveFeedback === 1
                            ? "positive"
                            : effectiveFeedback === -1
                              ? "negative"
                              : ""
                        }`}
                        title={
                          effectiveFeedback === 1
                            ? "Ajouté à la bibliothèque — cliquer pour modifier"
                            : effectiveFeedback === -1
                              ? "Exclu des prochains mix — cliquer pour modifier"
                              : "Ajouter à la bibliothèque ou exclure"
                        }
                        aria-label={`Avis pour ${cloudTrack.title}`}
                        onClick={() => setOpenFeedbackTrackId(mixTrack.id)}
                      >
                        {effectiveFeedback === 1 ? (
                          <ThumbsUp size={13} />
                        ) : effectiveFeedback === -1 ? (
                          <ThumbsDown size={13} />
                        ) : (
                          <>
                            <ThumbsUp size={11} />
                            <ThumbsDown size={11} />
                          </>
                        )}
                      </button>
                    )}
                  </div>

                  <div style={{ display: "flex", alignItems: "center", justifyContent: "flex-end", gap: 8 }}>
                    <button
                      type="button"
                      className={`aura-heart-btn ${cloudTrack.is_liked ? "" : "aura-row-hover"}`}
                      title={cloudTrack.is_liked ? "Retirer des favoris" : "Ajouter aux favoris"}
                      aria-label={cloudTrack.is_liked ? "Retirer des favoris" : "Ajouter aux favoris"}
                      onClick={() => onToggleLike(cloudTrack)}
                    >
                      <Heart
                        size={14}
                        fill={cloudTrack.is_liked ? "#FF6B00" : "none"}
                        stroke={cloudTrack.is_liked ? "#FF6B00" : "#B3B3B3"}
                      />
                    </button>
                    <span
                      className="aura-tabular"
                      style={{ fontSize: 12.5, color: "var(--aura-text-secondary)", minWidth: 36, textAlign: "right" }}
                    >
                      {formatDurationMs(cloudTrack.duration_ms)}
                    </span>
                  </div>

                  <div style={{ display: "flex", justifyContent: "center" }}>
                    <button
                      type="button"
                      className="aura-row-hover aura-subtle-icon-btn"
                      style={{ width: 26, height: 26 }}
                      title={`Plus d'options pour ${cloudTrack.title}`}
                      aria-label={`Plus d'options pour ${cloudTrack.title}`}
                      onClick={(e) => {
                        e.stopPropagation();
                        const rect = e.currentTarget.getBoundingClientRect();
                        setMenuState({
                          track: cloudTrack,
                          x: rect.right - 210,
                          y: rect.bottom + 4,
                          context: computeTrackMenuContext(cloudTrack, {
                            inCloud: true,
                            isMixContext: true,
                          }),
                        });
                      }}
                    >
                      <MoreHorizontal size={15} />
                    </button>
                  </div>
                </div>
              );
            })}
          </div>
        </div>
      )}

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

interface MixProcedureScreenProps {
  mixKind: MixKind;
  mix: MixData | null;
  procedure: MixProcedureData | null;
  loading: boolean;
  onRefresh: () => void;
  onBackToMix: () => void;
}

export function MixProcedureScreen({
  mixKind,
  mix,
  procedure,
  loading,
  onRefresh,
  onBackToMix,
}: MixProcedureScreenProps) {
  const meta = getMixDisplayMeta(mixKind);
  const coverage = mix?.coverage ?? [];
  const quotas = mix?.quotas ?? {};
  const targetQuotas = mix?.target_quotas ?? {};
  const quotaKeys = Array.from(new Set([...Object.keys(quotas), ...Object.keys(targetQuotas)]));

  return (
    <div className="aura-center-scroll aura-scroll">
      <div className="aura-settings-body" style={{ maxWidth: 880 }}>
        <div
          style={{
            display: "flex",
            alignItems: "center",
            justifyContent: "space-between",
            flexWrap: "wrap",
            gap: 12,
          }}
        >
          <div>
            <div className="aura-hero-tag">Préparation du mix</div>
            <h1 style={{ fontSize: 24, fontWeight: 800, letterSpacing: "-0.02em" }}>
              {meta.title}
            </h1>
            <p className="aura-tabular" style={{ fontSize: 12, color: "var(--aura-text-secondary)", marginTop: 2 }}>
              {procedure?.week ? `Semaine ${procedure.week} • ` : ""}
              Statut : {procedure?.status || mix?.status || "inconnu"}
            </p>
          </div>
          <div style={{ display: "flex", gap: 8 }}>
            <button type="button" className="aura-pill-btn" onClick={onBackToMix}>
              Retour au mix
            </button>
            <button
              type="button"
              className="aura-pill-btn"
              disabled={loading}
              onClick={onRefresh}
            >
              <RefreshCw size={12} />
              Actualiser
            </button>
          </div>
        </div>

        {loading && !procedure ? (
          <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
            <div className="aura-skeleton" />
            <div className="aura-skeleton" />
          </div>
        ) : !procedure?.available && (procedure?.events.length ?? 0) === 0 ? (
          <div className="aura-surface-card">
            <div style={{ fontSize: 14, fontWeight: 700 }}>
              Aucune trace de préparation disponible
            </div>
            <div style={{ fontSize: 12.5, color: "var(--aura-text-secondary)" }}>
              Aucune préparation détaillée n&apos;a encore été enregistrée pour ce mix.
            </div>
          </div>
        ) : (
          <>
            {mixKind === "artist_exploration" && (coverage.length > 0 || quotaKeys.length > 0) && (
              <section className="aura-surface-card">
                <h2 style={{ fontSize: 15, fontWeight: 700 }}>Couverture catalogue &amp; couches</h2>
                {quotaKeys.length > 0 && (
                  <div style={{ display: "flex", flexWrap: "wrap", gap: 8 }}>
                    {quotaKeys.map((layer) => (
                      <span key={layer} className="aura-unsynced-tag aura-tabular">
                        Couche {layer} : {quotas[layer] ?? 0} / {targetQuotas[layer] ?? 0}
                      </span>
                    ))}
                  </div>
                )}
                {coverage.length > 0 && (
                  <div style={{ display: "flex", flexDirection: "column", gap: 6 }}>
                    {coverage.map((entry) => (
                      <div
                        key={entry.id}
                        style={{
                          display: "flex",
                          alignItems: "center",
                          justifyContent: "space-between",
                          gap: 12,
                          fontSize: 12.5,
                          padding: "6px 0",
                          borderBottom: "1px solid rgba(255,255,255,0.06)",
                        }}
                      >
                        <span className="aura-ellipsis" style={{ fontWeight: 600 }}>
                          {entry.name}
                        </span>
                        <span className="aura-tabular" style={{ color: "var(--aura-text-secondary)" }}>
                          {entry.known} / {entry.total} titres •{" "}
                          {entry.complete ? "complet" : "en cours"}
                        </span>
                      </div>
                    ))}
                  </div>
                )}
              </section>
            )}

            {(procedure?.events ?? []).map((ev, idx) => (
              <section key={`${ev.phase}-${idx}`} className="aura-surface-card">
                <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 8 }}>
                  <h2 style={{ fontSize: 14, fontWeight: 700 }}>{ev.title || ev.phase}</h2>
                  <span className="aura-unsynced-tag">{ev.phase}</span>
                </div>
                {ev.items.length > 0 && (
                  <div style={{ display: "flex", flexDirection: "column", gap: 6 }}>
                    {ev.items.map((item, itemIdx) => (
                      <div
                        key={`${item.id ?? item.title ?? itemIdx}-${itemIdx}`}
                        style={{
                          display: "flex",
                          justifyContent: "space-between",
                          gap: 12,
                          fontSize: 12.5,
                          color: "var(--aura-text-secondary)",
                        }}
                      >
                        <span className="aura-ellipsis" style={{ color: "var(--aura-text-primary)" }}>
                          {item.title || item.id || "Élément"}
                          {item.artist ? ` — ${item.artist}` : ""}
                        </span>
                        {item.reason && (
                          <span className="aura-ellipsis" style={{ color: "var(--aura-text-muted)" }}>
                            {item.reason}
                          </span>
                        )}
                      </div>
                    ))}
                  </div>
                )}
              </section>
            ))}

            {(procedure?.selected ?? []).length > 0 && (
              <section className="aura-surface-card">
                <h2 style={{ fontSize: 14, fontWeight: 700 }}>
                  Sélection finale ({procedure?.selected.length})
                </h2>
                <div style={{ display: "flex", flexDirection: "column", gap: 6 }}>
                  {procedure?.selected.map((item, idx) => (
                    <div
                      key={`${item.id ?? idx}-${idx}`}
                      style={{
                        display: "flex",
                        justifyContent: "space-between",
                        gap: 12,
                        fontSize: 12.5,
                      }}
                    >
                      <span className="aura-ellipsis">
                        {idx + 1}. {item.title || item.id}
                        {item.artist ? ` — ${item.artist}` : ""}
                      </span>
                      <span
                        className="aura-unsynced-tag"
                        style={{
                          color: item.available
                            ? "var(--aura-semantic-success)"
                            : "var(--aura-text-muted)",
                        }}
                      >
                        {item.available ? "Prêt" : "En attente"}
                      </span>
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
