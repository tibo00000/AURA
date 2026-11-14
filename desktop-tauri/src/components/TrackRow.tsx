import { Heart, ListEnd, ListPlus, Music2, Pause, Play } from "lucide-react";
import type { CloudTrack } from "../types";
import { formatDurationMs } from "../utils/formatters";

interface TrackRowProps {
  track: CloudTrack;
  isActive: boolean;
  isPlaying: boolean;
  onPlay: () => void;
  onEnqueueNext: () => void;
  onEnqueueLast: () => void;
  onToggleLike: () => void;
}

export function TrackRow({
  track,
  isActive,
  isPlaying,
  onPlay,
  onEnqueueNext,
  onEnqueueLast,
  onToggleLike,
}: TrackRowProps) {
  return (
    <div
      className={`aura-track-row ${isActive ? "active" : ""}`}
      onDoubleClick={onPlay}
    >
      <button
        type="button"
        className="aura-cover"
        title={isActive && isPlaying ? "Pause" : "Lire ce morceau"}
        onClick={onPlay}
      >
        {track.cover_uri ? (
          <img src={track.cover_uri} alt={track.title} loading="lazy" />
        ) : isActive && isPlaying ? (
          <Pause size={16} color="#FF6B00" />
        ) : (
          <Music2 size={16} color="#8F8F8F" />
        )}
      </button>

      <div style={{ minWidth: 0 }}>
        <div
          className="aura-track-title aura-ellipsis"
          style={{ color: isActive ? "#FF9E00" : "#FFFFFF" }}
        >
          {track.title}
        </div>
        <div className="aura-track-meta aura-ellipsis">
          {track.artist_name}
        </div>
      </div>

      <div className="aura-track-meta aura-ellipsis">{track.album_title}</div>

      <div
        className="aura-track-meta"
        style={{ textAlign: "right", fontVariantNumeric: "tabular-nums" }}
      >
        {formatDurationMs(track.duration_ms)}
      </div>

      <div style={{ display: "flex", alignItems: "center", justifyContent: "flex-end", gap: 4 }}>
        <button
          type="button"
          className="aura-icon-btn"
          title="Lire"
          onClick={onPlay}
        >
          {isActive && isPlaying ? <Pause size={15} color="#FF6B00" /> : <Play size={15} />}
        </button>
        <button
          type="button"
          className="aura-icon-btn"
          title="Lire ensuite"
          onClick={onEnqueueNext}
        >
          <ListPlus size={15} />
        </button>
        <button
          type="button"
          className="aura-icon-btn"
          title="Ajouter en fin de file"
          onClick={onEnqueueLast}
        >
          <ListEnd size={15} />
        </button>
        <button
          type="button"
          className={`aura-icon-btn ${track.is_liked ? "liked" : ""}`}
          title={track.is_liked ? "Retirer des favoris" : "Ajouter aux favoris"}
          onClick={onToggleLike}
        >
          <Heart size={15} fill={track.is_liked ? "#FF6B00" : "none"} />
        </button>
      </div>
    </div>
  );
}
