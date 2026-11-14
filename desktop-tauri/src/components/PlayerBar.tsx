import {
  Heart,
  Music2,
  Pause,
  Play,
  Repeat,
  Repeat1,
  Shuffle,
  SkipBack,
  SkipForward,
  Volume2,
  VolumeX,
} from "lucide-react";
import type { CloudTrack, RepeatMode } from "../types";
import { formatDurationMs } from "../utils/formatters";

interface PlayerBarProps {
  track: CloudTrack | null;
  isPlaying: boolean;
  isBuffering: boolean;
  positionMs: number;
  durationMs: number;
  shuffleEnabled: boolean;
  repeatMode: RepeatMode;
  volume: number;
  muted: boolean;
  onTogglePlay: () => void;
  onPrevious: () => void;
  onNext: () => void;
  onSeekMs: (positionMs: number) => void;
  onToggleShuffle: () => void;
  onCycleRepeat: () => void;
  onToggleLike: (track: CloudTrack) => void;
  onVolumeChange: (volume: number) => void;
  onToggleMute: () => void;
}

export function PlayerBar({
  track,
  isPlaying,
  isBuffering,
  positionMs,
  durationMs,
  shuffleEnabled,
  repeatMode,
  volume,
  muted,
  onTogglePlay,
  onPrevious,
  onNext,
  onSeekMs,
  onToggleShuffle,
  onCycleRepeat,
  onToggleLike,
  onVolumeChange,
  onToggleMute,
}: PlayerBarProps) {
  const effectiveDuration = durationMs > 0 ? durationMs : track?.duration_ms ?? 0;
  const clampedPosition = Math.min(positionMs, effectiveDuration || positionMs);

  return (
    <footer className="aura-playerbar">
      <div style={{ display: "flex", alignItems: "center", gap: 12, minWidth: 0 }}>
        <div className="aura-cover" style={{ width: 52, height: 52 }}>
          {track?.cover_uri ? (
            <img src={track.cover_uri} alt={track.title} />
          ) : (
            <Music2 size={20} color="#8F8F8F" />
          )}
        </div>
        <div style={{ minWidth: 0, flex: 1 }}>
          <div className="aura-ellipsis" style={{ fontSize: 14, fontWeight: 600 }}>
            {track ? track.title : "Aucune lecture en cours"}
          </div>
          <div className="aura-ellipsis" style={{ fontSize: 12, color: "var(--text-muted)" }}>
            {track
              ? isBuffering
                ? "Mise en tampon Cloud..."
                : track.artist_name
              : "Selectionnez un morceau"}
          </div>
        </div>
        {track && (
          <button
            type="button"
            className={`aura-icon-btn ${track.is_liked ? "liked" : ""}`}
            title={track.is_liked ? "Retirer des favoris" : "Ajouter aux favoris"}
            onClick={() => onToggleLike(track)}
          >
            <Heart size={16} fill={track.is_liked ? "#FF6B00" : "none"} />
          </button>
        )}
      </div>

      <div style={{ display: "flex", flexDirection: "column", alignItems: "center", gap: 6 }}>
        <div style={{ display: "flex", alignItems: "center", gap: 12 }}>
          <button
            type="button"
            className="aura-icon-btn"
            style={{ color: shuffleEnabled ? "#FF6B00" : undefined }}
            title="Mode aleatoire"
            onClick={onToggleShuffle}
          >
            <Shuffle size={16} />
          </button>
          <button
            type="button"
            className="aura-icon-btn"
            title="Precedent"
            disabled={!track}
            onClick={onPrevious}
          >
            <SkipBack size={18} />
          </button>
          <button
            type="button"
            className="aura-play-main"
            title={isPlaying ? "Pause" : "Lecture"}
            disabled={!track}
            onClick={onTogglePlay}
          >
            {isPlaying ? (
              <Pause size={18} fill="#160A00" />
            ) : (
              <Play size={18} fill="#160A00" style={{ marginLeft: 2 }} />
            )}
          </button>
          <button
            type="button"
            className="aura-icon-btn"
            title="Suivant"
            disabled={!track}
            onClick={onNext}
          >
            <SkipForward size={18} />
          </button>
          <button
            type="button"
            className="aura-icon-btn"
            style={{ color: repeatMode !== "NONE" ? "#FF6B00" : undefined }}
            title={`Repetition : ${repeatMode}`}
            onClick={onCycleRepeat}
          >
            {repeatMode === "ONE" ? <Repeat1 size={16} /> : <Repeat size={16} />}
          </button>
        </div>

        <div style={{ width: "100%", display: "flex", alignItems: "center", gap: 10 }}>
          <span
            style={{
              fontSize: 11,
              color: "var(--text-muted)",
              minWidth: 38,
              textAlign: "right",
              fontVariantNumeric: "tabular-nums",
            }}
          >
            {formatDurationMs(clampedPosition)}
          </span>
          <input
            type="range"
            className="aura-range"
            style={{ flex: 1 }}
            min={0}
            max={Math.max(effectiveDuration, 1000)}
            step={250}
            value={clampedPosition}
            disabled={!track}
            onChange={(e) => onSeekMs(Number(e.target.value))}
          />
          <span
            style={{
              fontSize: 11,
              color: "var(--text-muted)",
              minWidth: 38,
              fontVariantNumeric: "tabular-nums",
            }}
          >
            {formatDurationMs(effectiveDuration)}
          </span>
        </div>
      </div>

      <div style={{ display: "flex", alignItems: "center", justifyContent: "flex-end", gap: 10 }}>
        <button
          type="button"
          className="aura-icon-btn"
          title={muted ? "Reactiver le son" : "Couper le son"}
          onClick={onToggleMute}
        >
          {muted || volume === 0 ? <VolumeX size={17} /> : <Volume2 size={17} />}
        </button>
        <input
          type="range"
          className="aura-range"
          style={{ width: 112 }}
          min={0}
          max={1}
          step={0.02}
          value={muted ? 0 : volume}
          onChange={(e) => onVolumeChange(Number(e.target.value))}
          aria-label="Volume"
        />
      </div>
    </footer>
  );
}
