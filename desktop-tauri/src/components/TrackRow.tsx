import { useMemo, useState } from "react";
import { Clock3, Heart, MoreHorizontal, Pause, Play } from "lucide-react";
import type { ArtistCredit, CloudTrack, TrackSortField } from "../types";
import { formatDurationMs } from "../utils/formatters";
import { formatAddedDate } from "../utils/libraryCatalog";
import { CoverArt } from "./CoverArt";
import {
  computeTrackMenuContext,
  TrackContextMenu,
  type TrackContextMenuState,
  type TrackMenuActions,
} from "./TrackContextMenu";

interface TrackRowProps {
  index: number;
  track: CloudTrack;
  isActive: boolean;
  isPlaying: boolean;
  showDate: boolean;
  addedAt?: string | null;
  onPlay: () => void;
  onOpenMenu: (x: number, y: number) => void;
  onToggleLike: () => void;
  onOpenArtist?: (track: CloudTrack, credit?: ArtistCredit) => void;
  onOpenAlbum?: (track: CloudTrack) => void;
}

export function TrackRow({
  index,
  track,
  isActive,
  isPlaying,
  showDate,
  addedAt,
  onPlay,
  onOpenMenu,
  onToggleLike,
  onOpenArtist,
  onOpenAlbum,
}: TrackRowProps) {
  return (
    <div
      className={`aura-track-row ${showDate ? "" : "no-date"}`}
      onDoubleClick={onPlay}
      onContextMenu={(e) => {
        e.preventDefault();
        onOpenMenu(e.clientX, e.clientY);
      }}
    >
      <div
        className="aura-tabular"
        style={{
          display: "flex",
          justifyContent: "center",
          fontSize: 13,
          color: isActive ? "var(--aura-accent)" : "var(--aura-text-secondary)",
        }}
      >
        <span className="aura-idx-num">
          {isActive && isPlaying ? (
            <span className="aura-eq playing" aria-label="En lecture">
              <span />
              <span />
              <span />
            </span>
          ) : (
            index + 1
          )}
        </span>
        <button
          type="button"
          className="aura-idx-play"
          title={isActive && isPlaying ? "Pause" : "Lire"}
          aria-label={isActive && isPlaying ? "Pause" : `Lire ${track.title}`}
          onClick={onPlay}
        >
          {isActive && isPlaying ? (
            <Pause size={13} fill="#FF6B00" stroke="#FF6B00" />
          ) : (
            <Play size={13} fill="#FFFFFF" stroke="#FFFFFF" style={{ marginLeft: 1 }} />
          )}
        </button>
      </div>

      <div style={{ display: "flex", alignItems: "center", gap: 10, minWidth: 0 }}>
        <CoverArt
          src={track.cover_uri}
          alt={track.title}
          seed={`${track.album_title}-${track.artist_name}`}
          size={36}
          radius={4}
        />
        <div style={{ minWidth: 0, flex: 1 }}>
          <div
            className="aura-ellipsis"
            style={{
              fontSize: 13,
              fontWeight: 500,
              color: isActive ? "var(--aura-accent)" : "var(--aura-text-primary)",
            }}
          >
            {track.title}
          </div>
          <div className="aura-ellipsis" style={{ minWidth: 0 }}>
            {onOpenArtist ? (
              track.artists && track.artists.length > 0 ? (
                <span className="aura-ellipsis" style={{ display: "block", fontSize: 12, color: "var(--aura-text-secondary)" }}>
                  {track.artists.map((credit, cIdx) => (
                    <span key={`${credit.id}-${cIdx}`}>
                      {cIdx > 0 && ", "}
                      <button
                        type="button"
                        className="aura-col-link"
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
                  style={{ maxWidth: "100%", display: "block" }}
                  onClick={() => onOpenArtist(track)}
                >
                  {track.artist_name}
                </button>
              )
            ) : (
              <span
                className="aura-ellipsis"
                style={{ fontSize: 12, color: "var(--aura-text-secondary)", display: "block" }}
              >
                {track.artist_name}
              </span>
            )}
          </div>
        </div>
      </div>

      <div style={{ minWidth: 0 }}>
        {onOpenAlbum ? (
          <button
            type="button"
            className="aura-col-link aura-ellipsis"
            style={{ maxWidth: "100%", display: "block", fontSize: 12.5 }}
            onClick={() => onOpenAlbum(track)}
          >
            {track.album_title}
          </button>
        ) : (
          <span
            className="aura-ellipsis"
            style={{ fontSize: 12.5, color: "var(--aura-text-secondary)", display: "block" }}
          >
            {track.album_title}
          </span>
        )}
      </div>

      {showDate && (
        <span
          className="aura-col-added aura-ellipsis"
          style={{ fontSize: 12, color: "var(--aura-text-muted)" }}
        >
          {formatAddedDate(addedAt ?? track.uploaded_at)}
        </span>
      )}

      <div style={{ display: "flex", justifyContent: "center" }}>
        <button
          type="button"
          className={`aura-heart-btn ${track.is_liked ? "" : "aura-row-hover"}`}
          title={track.is_liked ? "Retirer des favoris" : "Ajouter aux favoris"}
          aria-label={track.is_liked ? "Retirer des favoris" : "Ajouter aux favoris"}
          onClick={onToggleLike}
        >
          <Heart
            size={15}
            fill={track.is_liked ? "#FF6B00" : "none"}
            stroke={track.is_liked ? "#FF6B00" : "#B3B3B3"}
          />
        </button>
      </div>

      <span
        className="aura-tabular"
        style={{
          fontSize: 12.5,
          color: "var(--aura-text-secondary)",
          textAlign: "right",
        }}
      >
        {formatDurationMs(track.duration_ms)}
      </span>

      <div style={{ display: "flex", justifyContent: "center" }}>
        <button
          type="button"
          className="aura-row-hover aura-subtle-icon-btn"
          style={{ width: 26, height: 26 }}
          title={`Plus d'options pour ${track.title}`}
          aria-label={`Plus d'options pour ${track.title}`}
          onClick={(e) => {
            e.stopPropagation();
            const rect = e.currentTarget.getBoundingClientRect();
            onOpenMenu(rect.right - 210, rect.bottom + 4);
          }}
        >
          <MoreHorizontal size={15} />
        </button>
      </div>
    </div>
  );
}

interface TrackTableProps {
  tracks: CloudTrack[];
  addedAtByTrackId?: Map<string, string>;
  activeTrackId: string | null;
  isPlaying: boolean;
  showDate?: boolean;
  sortable?: boolean;
  contextType: string;
  contextId: string | null;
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
  onEnqueueNext: (track: CloudTrack) => void;
  onToggleLike: (track: CloudTrack) => void;
  onOpenArtist?: (track: CloudTrack, credit?: ArtistCredit) => void;
  onOpenAlbum?: (track: CloudTrack) => void;
}

export function TrackTable({
  tracks,
  addedAtByTrackId,
  activeTrackId,
  isPlaying,
  showDate = true,
  sortable = true,
  contextType,
  contextId,
  playlistId,
  currentArtistKey,
  currentAlbumKey,
  menuActions,
  onPlayContext,
  onEnqueueNext,
  onToggleLike,
  onOpenArtist,
  onOpenAlbum,
}: TrackTableProps) {
  const [sortField, setSortField] = useState<TrackSortField>("default");
  const [sortAsc, setSortAsc] = useState(true);
  const [menuState, setMenuState] = useState<TrackContextMenuState | null>(null);

  const toggleSort = (field: TrackSortField) => {
    if (!sortable) return;
    if (sortField === field) {
      if (!sortAsc) {
        setSortField("default");
        setSortAsc(true);
      } else {
        setSortAsc(false);
      }
    } else {
      setSortField(field);
      setSortAsc(true);
    }
  };

  const sortedTracks = useMemo(() => {
    if (sortField === "default") return tracks;
    const copy = [...tracks];
    const dir = sortAsc ? 1 : -1;
    copy.sort((a, b) => {
      if (sortField === "title") return dir * a.title.localeCompare(b.title);
      if (sortField === "album") return dir * a.album_title.localeCompare(b.album_title);
      if (sortField === "duration") return dir * ((a.duration_ms || 0) - (b.duration_ms || 0));
      if (sortField === "added") {
        const da = Date.parse(addedAtByTrackId?.get(a.id) ?? a.uploaded_at ?? "") || 0;
        const db = Date.parse(addedAtByTrackId?.get(b.id) ?? b.uploaded_at ?? "") || 0;
        return dir * (da - db);
      }
      return 0;
    });
    return copy;
  }, [tracks, sortField, sortAsc, addedAtByTrackId]);

  const sortArrow = (field: TrackSortField) =>
    sortField === field ? (sortAsc ? " ▲" : " ▼") : "";

  return (
    <div className="aura-track-table-wrap">
      <div className={`aura-track-header ${showDate ? "" : "no-date"}`}>
        <span style={{ textAlign: "center" }}>#</span>
        <button
          type="button"
          style={{ textAlign: "left", color: "inherit", fontWeight: "inherit" }}
          onClick={() => toggleSort("title")}
        >
          TITRE{sortArrow("title")}
        </button>
        <button
          type="button"
          style={{ textAlign: "left", color: "inherit", fontWeight: "inherit" }}
          onClick={() => toggleSort("album")}
        >
          ALBUM{sortArrow("album")}
        </button>
        {showDate && (
          <button
            type="button"
            className="aura-col-added"
            style={{ textAlign: "left", color: "inherit", fontWeight: "inherit" }}
            onClick={() => toggleSort("added")}
          >
            AJOUTÉ LE{sortArrow("added")}
          </button>
        )}
        <span />
        <button
          type="button"
          style={{
            display: "inline-flex",
            justifyContent: "flex-end",
            color: "inherit",
            alignItems: "center",
            gap: 3,
          }}
          title="Trier par durée"
          aria-label="Trier par durée"
          onClick={() => toggleSort("duration")}
        >
          <Clock3 size={13} />
          {sortArrow("duration")}
        </button>
        <span />
      </div>

      <div style={{ display: "flex", flexDirection: "column", gap: 1, marginTop: 4 }}>
        {sortedTracks.map((track, idx) => (
          <TrackRow
            key={`${track.id}-${idx}`}
            index={idx}
            track={track}
            isActive={activeTrackId === track.id}
            isPlaying={isPlaying}
            showDate={showDate}
            addedAt={addedAtByTrackId?.get(track.id)}
            onPlay={() => onPlayContext(sortedTracks, idx, contextType, contextId)}
            onOpenMenu={(x, y) =>
              setMenuState({
                track,
                x,
                y,
                context: computeTrackMenuContext(track, {
                  inCloud: true,
                  playlistId,
                  currentArtistKey,
                  currentAlbumKey,
                }),
              })
            }
            onToggleLike={() => onToggleLike(track)}
            onOpenArtist={onOpenArtist}
            onOpenAlbum={onOpenAlbum}
          />
        ))}
      </div>

      <TrackContextMenu
        menu={menuState}
        onClose={() => setMenuState(null)}
        onEnqueueNext={onEnqueueNext}
        onOpenArtist={onOpenArtist}
        onOpenAlbum={onOpenAlbum}
        actions={menuActions}
      />
    </div>
  );
}
