import { useState } from "react";
import {
  Heart,
  ListMusic,
  Pause,
  Play,
  Repeat,
  Repeat1,
  Shuffle,
  SkipBack,
  SkipForward,
  ThumbsDown,
  ThumbsUp,
  Volume2,
  VolumeX,
} from "lucide-react";
import type { ArtistCredit, CloudTrack, MixKind, RepeatMode } from "../types";
import { formatDurationMs } from "../utils/formatters";
import { CoverArt } from "./CoverArt";
import { DiscoveryCoverBadge, DiscoveryIndicator } from "./DiscoveryIndicator";

interface PlayerBarProps {
  track: CloudTrack | null;
  isDiscoveryItem?: boolean;
  discoveryMixKind?: MixKind | null;
  discoveryFeedback?: number;
  isPlaying: boolean;
  isBuffering: boolean;
  positionMs: number;
  durationMs: number;
  shuffleEnabled: boolean;
  repeatMode: RepeatMode;
  queueOpen: boolean;
  volume: number;
  muted: boolean;
  onTogglePlay: () => void;
  onPrevious: () => void;
  onNext: () => void;
  onSeekMs: (positionMs: number) => void;
  onToggleShuffle: () => void;
  onCycleRepeat: () => void;
  onToggleQueue: () => void;
  onToggleLike: (track: CloudTrack) => void;
  onDiscoveryFeedback?: (kind: MixKind, trackId: string, value: number) => void;
  onVolumeChange: (volume: number) => void;
  onToggleMute: () => void;
  onOpenAlbum?: (track: CloudTrack) => void;
  onOpenArtist?: (track: CloudTrack, credit?: ArtistCredit) => void;
}

export function PlayerBar({
  track,
  isDiscoveryItem = false,
  discoveryMixKind = null,
  discoveryFeedback = 0,
  isPlaying,
  isBuffering,
  positionMs,
  durationMs,
  shuffleEnabled,
  repeatMode,
  queueOpen,
  volume,
  muted,
  onTogglePlay,
  onPrevious,
  onNext,
  onSeekMs,
  onToggleShuffle,
  onCycleRepeat,
  onToggleQueue,
  onToggleLike,
  onDiscoveryFeedback,
  onVolumeChange,
  onToggleMute,
  onOpenAlbum,
  onOpenArtist,
}: PlayerBarProps) {
  const [seekHovered, setSeekHovered] = useState(false);
  const [volHovered, setVolHovered] = useState(false);

  const effectiveDuration =
    durationMs > 0 ? durationMs : track?.duration_ms ?? 0;
  const clampedPosition = Math.min(
    positionMs,
    effectiveDuration > 0 ? effectiveDuration : positionMs,
  );
  const seekMax = Math.max(effectiveDuration, 1000);
  const seekPct = Math.max(0, Math.min(100, (clampedPosition / seekMax) * 100));
  const seekColor = seekHovered ? "#FF6B00" : "#FFFFFF";

  const effectiveVol = muted ? 0 : Math.max(0, Math.min(1, volume));
  const volPct = effectiveVol * 100;
  const volColor = volHovered ? "#FF6B00" : "#FFFFFF";

  return (
    <footer className="aura-playerbar">
      <div className="aura-player-left">
        <button
          type="button"
          className="aura-cover-badge-wrap"
          disabled={!track || !onOpenAlbum}
          title={track ? `Voir l'album ${track.album_title}` : undefined}
          onClick={() => {
            if (track && onOpenAlbum) onOpenAlbum(track);
          }}
        >
          <CoverArt
            src={track?.cover_uri}
            alt={track?.title || "AURA"}
            seed={
              track ? `${track.album_title}-${track.artist_name}` : "aura-idle"
            }
            size={48}
            radius={5}
          />
          {isDiscoveryItem && track?.library_visible === false && (
            <DiscoveryCoverBadge size="sm" />
          )}
        </button>

        <div style={{ minWidth: 0, flex: 1 }}>
          <div style={{ display: "flex", alignItems: "center", gap: 6, minWidth: 0 }}>
            {isDiscoveryItem && track?.library_visible === false && (
              <DiscoveryIndicator size={15} />
            )}
            <div
              className="aura-ellipsis"
              style={{ fontSize: 13, fontWeight: 500, color: "#FFFFFF" }}
            >
              {track ? track.title : "Aucune lecture en cours"}
            </div>
          </div>
          {track ? (
            isBuffering ? (
              <div className="aura-ellipsis" style={{ fontSize: 11.5, color: "var(--aura-text-secondary)" }}>
                Mise en tampon Cloud...
              </div>
            ) : track.artists && track.artists.length > 0 && onOpenArtist ? (
              <span className="aura-ellipsis" style={{ display: "block", fontSize: 11.5, color: "var(--aura-text-secondary)" }}>
                {track.artists.map((credit, cIdx) => (
                  <span key={`${credit.id}-${cIdx}`}>
                    {cIdx > 0 && ", "}
                    <button
                      type="button"
                      className="aura-col-link"
                      style={{ fontSize: 11.5 }}
                      onClick={() => onOpenArtist(track, credit)}
                    >
                      {credit.name}
                    </button>
                  </span>
                ))}
              </span>
            ) : (
              <button
                type="button"
                className="aura-col-link aura-ellipsis"
                style={{ maxWidth: "100%", display: "block", fontSize: 11.5 }}
                onClick={() => {
                  if (onOpenArtist) onOpenArtist(track);
                }}
              >
                {track.artist_name}
              </button>
            )
          ) : (
            <div
              className="aura-ellipsis"
              style={{ fontSize: 11.5, color: "var(--aura-text-muted)" }}
            >
              Sélectionnez un morceau
            </div>
          )}
        </div>

        {track && (
          <button
            type="button"
            className="aura-heart-btn"
            title={
              track.is_liked ? "Retirer des favoris" : "Ajouter aux favoris"
            }
            aria-label={
              track.is_liked ? "Retirer des favoris" : "Ajouter aux favoris"
            }
            onClick={() => onToggleLike(track)}
          >
            <Heart
              size={16}
              fill={track.is_liked ? "#FF6B00" : "none"}
              stroke={track.is_liked ? "#FF6B00" : "#B3B3B3"}
            />
          </button>
        )}
      </div>

      <div className="aura-player-center">
        <div className="aura-player-controls">
          {isDiscoveryItem && track && discoveryMixKind && onDiscoveryFeedback && (
            <button
              type="button"
              className={`aura-player-btn ${discoveryFeedback === -1 ? "active" : ""}`}
              title="Exclure des prochains mix et passer au suivant"
              aria-label="Exclure cette découverte"
              onClick={() =>
                onDiscoveryFeedback(
                  discoveryMixKind,
                  track.id,
                  discoveryFeedback === -1 ? 0 : -1,
                )
              }
            >
              <ThumbsDown size={14} />
            </button>
          )}

          <button
            type="button"
            className={`aura-player-btn ${shuffleEnabled ? "active" : ""}`}
            title="Lecture aléatoire"
            aria-label="Lecture aléatoire"
            onClick={onToggleShuffle}
          >
            <Shuffle size={15} />
            {shuffleEnabled && <span className="aura-active-dot" />}
          </button>

          <button
            type="button"
            className="aura-player-btn"
            title="Précédent"
            aria-label="Précédent"
            disabled={!track}
            onClick={onPrevious}
          >
            <SkipBack size={17} fill="currentColor" />
          </button>

          <button
            type="button"
            className="aura-play-white"
            title={isPlaying ? "Pause" : "Lecture"}
            aria-label={isPlaying ? "Pause" : "Lecture"}
            disabled={!track}
            onClick={onTogglePlay}
          >
            {isPlaying ? (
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

          <button
            type="button"
            className="aura-player-btn"
            title="Suivant"
            aria-label="Suivant"
            disabled={!track}
            onClick={onNext}
          >
            <SkipForward size={17} fill="currentColor" />
          </button>

          <button
            type="button"
            className={`aura-player-btn ${repeatMode !== "NONE" ? "active" : ""}`}
            title={`Repetition : ${repeatMode}`}
            aria-label={`Repetition : ${repeatMode}`}
            onClick={onCycleRepeat}
          >
            {repeatMode === "ONE" ? <Repeat1 size={15} /> : <Repeat size={15} />}
            {repeatMode !== "NONE" && <span className="aura-active-dot" />}
          </button>

          {isDiscoveryItem && track && discoveryMixKind && onDiscoveryFeedback && (
            <button
              type="button"
              className={`aura-player-btn ${discoveryFeedback === 1 ? "active" : ""}`}
              title="Conserver et ajouter à la bibliothèque"
              aria-label="Conserver cette découverte"
              onClick={() =>
                onDiscoveryFeedback(
                  discoveryMixKind,
                  track.id,
                  discoveryFeedback === 1 ? 0 : 1,
                )
              }
            >
              <ThumbsUp size={14} />
            </button>
          )}
        </div>

        <div
          className="aura-slider-wrap"
          style={{ width: "100%" }}
          onMouseEnter={() => setSeekHovered(true)}
          onMouseLeave={() => setSeekHovered(false)}
        >
          <span
            className="aura-tabular"
            style={{
              fontSize: 11,
              color: "var(--aura-text-secondary)",
              minWidth: 34,
              textAlign: "right",
            }}
          >
            {formatDurationMs(clampedPosition)}
          </span>
          <input
            type="range"
            className="aura-slider"
            style={{
              flex: 1,
              background: `linear-gradient(to right, ${seekColor} 0%, ${seekColor} ${seekPct}%, #4d4d4d ${seekPct}%, #4d4d4d 100%)`,
            }}
            min={0}
            max={seekMax}
            step={250}
            value={clampedPosition}
            disabled={!track}
            aria-label="Progression de lecture"
            onChange={(e) => onSeekMs(Number(e.target.value))}
          />
          <span
            className="aura-tabular"
            style={{
              fontSize: 11,
              color: "var(--aura-text-secondary)",
              minWidth: 34,
            }}
          >
            {formatDurationMs(effectiveDuration)}
          </span>
        </div>
      </div>

      <div
        style={{
          display: "flex",
          alignItems: "center",
          justifyContent: "flex-end",
          gap: 10,
        }}
      >
        <button
          type="button"
          className={`aura-player-btn ${queueOpen ? "active" : ""}`}
          title={
            queueOpen
              ? "Masquer la file d'attente (Ctrl+Shift+Q)"
              : "Afficher la file d'attente (Ctrl+Shift+Q)"
          }
          aria-label="File d'attente"
          onClick={onToggleQueue}
        >
          <ListMusic size={16} />
          {queueOpen && <span className="aura-active-dot" />}
        </button>

        <div
          className="aura-slider-wrap"
          style={{ gap: 7 }}
          onMouseEnter={() => setVolHovered(true)}
          onMouseLeave={() => setVolHovered(false)}
        >
          <button
            type="button"
            className="aura-player-btn"
            style={{ width: 24, height: 24 }}
            title={muted || volume === 0 ? "Reactiver le son" : "Couper le son"}
            aria-label={muted || volume === 0 ? "Reactiver le son" : "Couper le son"}
            onClick={onToggleMute}
          >
            {muted || volume === 0 ? <VolumeX size={16} /> : <Volume2 size={16} />}
          </button>
          <input
            type="range"
            className="aura-slider"
            style={{
              width: 88,
              background: `linear-gradient(to right, ${volColor} 0%, ${volColor} ${volPct}%, #4d4d4d ${volPct}%, #4d4d4d 100%)`,
            }}
            min={0}
            max={1}
            step={0.01}
            value={effectiveVol}
            aria-label="Volume"
            onChange={(e) => onVolumeChange(Number(e.target.value))}
          />
        </div>
      </div>
    </footer>
  );
}
