import { useEffect, useLayoutEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import {
  ArrowLeft,
  ChevronRight,
  CloudDownload,
  Disc3,
  ListPlus,
  ListMusic,
  Pencil,
  SlidersHorizontal,
  Trash2,
  UserRound,
} from "lucide-react";
import type { ArtistCredit, CloudTrack, TrackSummary } from "../types";

export type TrackMenuLevel1Id =
  | "enqueue_next"
  | "add_to_playlist"
  | "view_artist"
  | "view_album";

export type TrackMenuLevel2Id =
  | "remove_from_playlist"
  | "add_to_cloud"
  | "edit_metadata"
  | "reassign_audio"
  | "delete_from_cloud";

export interface TrackMenuContext {
  inCloud: boolean;
  playlistId?: string | null;
  summary?: TrackSummary | null;
  isDownloadRequested?: boolean;
  hasArtistTarget: boolean;
  hasAlbumTarget: boolean;
  isInsideTargetArtist?: boolean;
  isInsideTargetAlbum?: boolean;
  isMixContext?: boolean;
}

export interface TrackMenuModel {
  level1: TrackMenuLevel1Id[];
  level2: TrackMenuLevel2Id[];
  hasAdvanced: boolean;
}

export interface TrackMenuActions {
  onAddToPlaylist: (track: CloudTrack) => void;
  onRemoveFromPlaylist?: (playlistId: string, track: CloudTrack) => void;
  onEditMetadata: (track: CloudTrack) => void;
  onReassignAudio: (track: CloudTrack) => void;
  onDeleteFromCloud: (track: CloudTrack) => void;
  onRequestDownload?: (summary: TrackSummary) => void;
}

export function resolveArtistTargetKey(
  track: CloudTrack,
  currentArtistKey?: string | null,
): { credit?: ArtistCredit; key: string } {
  if (track.artists && track.artists.length > 0) {
    const preferred =
      (currentArtistKey
        ? track.artists.find((a) => a.id !== currentArtistKey)
        : undefined) ?? track.artists[0];
    return { credit: preferred, key: preferred.id };
  }
  const name = track.artist_name.trim() || "Artiste inconnu";
  return {
    key: track.artist_id || `artist::${name.toLowerCase()}`,
  };
}

export function resolveAlbumTargetKey(track: CloudTrack): string {
  const title = track.album_title.trim() || "Album inconnu";
  const artist = track.artist_name.trim() || "Artiste inconnu";
  return track.album_id || `album::${title.toLowerCase()}::${artist.toLowerCase()}`;
}

export function computeTrackMenuContext(
  track: CloudTrack,
  opts?: {
    inCloud?: boolean;
    playlistId?: string | null;
    summary?: TrackSummary | null;
    isDownloadRequested?: boolean;
    currentArtistKey?: string | null;
    currentAlbumKey?: string | null;
    isMixContext?: boolean;
  },
): TrackMenuContext {
  const inCloud = opts?.inCloud ?? true;
  const artistTarget = resolveArtistTargetKey(track, opts?.currentArtistKey);
  const albumKey = resolveAlbumTargetKey(track);

  const hasArtistTarget = Boolean(
    track.artist_id ||
      (track.artists && track.artists.length > 0) ||
      (track.artist_name.trim() && track.artist_name.trim() !== "Artiste inconnu"),
  );
  const hasAlbumTarget = Boolean(
    track.album_id ||
      (track.album_title.trim() && track.album_title.trim() !== "Album inconnu"),
  );

  const isInsideTargetArtist = Boolean(
    opts?.currentArtistKey &&
      (track.artists?.length ?? 0) <= 1 &&
      artistTarget.key === opts.currentArtistKey,
  );
  const isInsideTargetAlbum = Boolean(
    opts?.currentAlbumKey && albumKey === opts.currentAlbumKey,
  );

  return {
    inCloud,
    playlistId: opts?.playlistId ?? null,
    summary: opts?.summary ?? null,
    isDownloadRequested: opts?.isDownloadRequested ?? false,
    hasArtistTarget,
    hasAlbumTarget,
    isInsideTargetArtist,
    isInsideTargetAlbum,
    isMixContext: opts?.isMixContext ?? false,
  };
}

export function buildTrackMenuModel(ctx: TrackMenuContext): TrackMenuModel {
  const level1: TrackMenuLevel1Id[] = [];
  if (ctx.inCloud) {
    level1.push("enqueue_next", "add_to_playlist");
  }
  if (ctx.hasArtistTarget && !ctx.isInsideTargetArtist) {
    level1.push("view_artist");
  }
  if (ctx.hasAlbumTarget && !ctx.isInsideTargetAlbum) {
    level1.push("view_album");
  }

  const level2: TrackMenuLevel2Id[] = [];
  if (ctx.playlistId) {
    level2.push("remove_from_playlist");
  }
  if (!ctx.inCloud && ctx.summary && !ctx.isDownloadRequested) {
    level2.push("add_to_cloud");
  }
  if (ctx.inCloud && !ctx.isMixContext) {
    level2.push("edit_metadata", "reassign_audio", "delete_from_cloud");
  }

  return {
    level1,
    level2,
    hasAdvanced: level2.length > 0,
  };
}

export interface TrackContextMenuState {
  track: CloudTrack;
  x: number;
  y: number;
  context: TrackMenuContext;
}

interface TrackContextMenuProps {
  menu: TrackContextMenuState | null;
  onClose: () => void;
  onEnqueueNext: (track: CloudTrack) => void;
  onOpenArtist?: (track: CloudTrack, credit?: ArtistCredit) => void;
  onOpenAlbum?: (track: CloudTrack) => void;
  actions?: TrackMenuActions;
}

export function TrackContextMenu({
  menu,
  onClose,
  onEnqueueNext,
  onOpenArtist,
  onOpenAlbum,
  actions,
}: TrackContextMenuProps) {
  const menuRef = useRef<HTMLDivElement | null>(null);
  const [page, setPage] = useState<0 | 1>(0);
  const [pos, setPos] = useState<{ left: number; top: number }>({ left: 0, top: 0 });

  const model = menu ? buildTrackMenuModel(menu.context) : null;

  useEffect(() => {
    if (!menu || !model) return;
    setPage(model.level1.length === 0 && model.level2.length > 0 ? 1 : 0);
    setPos({ left: menu.x, top: menu.y });
  }, [menu]);

  useLayoutEffect(() => {
    if (!menu || !menuRef.current) return;
    const rect = menuRef.current.getBoundingClientRect();
    const margin = 10;
    const maxLeft = Math.max(margin, window.innerWidth - rect.width - margin);
    const maxTop = Math.max(margin, window.innerHeight - rect.height - margin);
    const clampedLeft = Math.min(Math.max(margin, menu.x), maxLeft);
    const clampedTop = Math.min(Math.max(margin, menu.y), maxTop);
    setPos({ left: clampedLeft, top: clampedTop });
  }, [menu, page]);

  useEffect(() => {
    if (!menu) return;
    const handlePointerDown = (e: MouseEvent) => {
      if (menuRef.current && !menuRef.current.contains(e.target as Node)) {
        onClose();
      }
    };
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    const handleScroll = () => onClose();

    window.addEventListener("mousedown", handlePointerDown);
    window.addEventListener("keydown", handleKeyDown);
    window.addEventListener("scroll", handleScroll, true);
    return () => {
      window.removeEventListener("mousedown", handlePointerDown);
      window.removeEventListener("keydown", handleKeyDown);
      window.removeEventListener("scroll", handleScroll, true);
    };
  }, [menu, onClose]);

  if (!menu || !model) return null;
  if (model.level1.length === 0 && model.level2.length === 0) return null;

  const { track, context } = menu;
  const showingBack = page === 1 && model.level1.length > 0;

  return createPortal(
    <div
      ref={menuRef}
      className="aura-track-menu"
      role="menu"
      aria-label={`Options pour ${track.title}`}
      style={{ left: pos.left, top: pos.top }}
      onClick={(e) => e.stopPropagation()}
    >
      {page === 0 ? (
        <>
          {model.level1.includes("enqueue_next") && (
            <button
              type="button"
              className="aura-menu-item"
              role="menuitem"
              onClick={() => {
                onClose();
                onEnqueueNext(track);
              }}
            >
              <ListPlus size={14} />
              Ajouter à la file d&apos;attente
            </button>
          )}
          {model.level1.includes("add_to_playlist") && actions && (
            <button
              type="button"
              className="aura-menu-item"
              role="menuitem"
              onClick={() => {
                onClose();
                actions.onAddToPlaylist(track);
              }}
            >
              <ListMusic size={14} />
              Ajouter à une playlist
            </button>
          )}
          {model.level1.includes("view_artist") && onOpenArtist && (
            <button
              type="button"
              className="aura-menu-item"
              role="menuitem"
              onClick={() => {
                onClose();
                const target = resolveArtistTargetKey(track);
                onOpenArtist(track, target.credit);
              }}
            >
              <UserRound size={14} />
              Voir l&apos;artiste
            </button>
          )}
          {model.level1.includes("view_album") && onOpenAlbum && (
            <button
              type="button"
              className="aura-menu-item"
              role="menuitem"
              onClick={() => {
                onClose();
                onOpenAlbum(track);
              }}
            >
              <Disc3 size={14} />
              Voir l&apos;album
            </button>
          )}
          {model.hasAdvanced && (
            <>
              <div className="aura-menu-sep" />
              <button
                type="button"
                className="aura-menu-item"
                role="menuitem"
                style={{ justifyContent: "space-between" }}
                onClick={() => setPage(1)}
              >
                <span style={{ display: "inline-flex", alignItems: "center", gap: 8 }}>
                  <SlidersHorizontal size={14} />
                  Plus d&apos;options
                </span>
                <ChevronRight size={14} color="#949494" />
              </button>
            </>
          )}
        </>
      ) : (
        <>
          {showingBack && (
            <>
              <button
                type="button"
                className="aura-menu-item"
                role="menuitem"
                style={{ color: "var(--aura-accent)", fontWeight: 600 }}
                onClick={() => setPage(0)}
              >
                <ArrowLeft size={14} />
                Retour
              </button>
              <div className="aura-menu-sep" />
            </>
          )}
          {model.level2.includes("remove_from_playlist") &&
            context.playlistId &&
            actions?.onRemoveFromPlaylist && (
              <button
                type="button"
                className="aura-menu-item"
                role="menuitem"
                onClick={() => {
                  onClose();
                  actions.onRemoveFromPlaylist?.(context.playlistId!, track);
                }}
              >
                <Trash2 size={14} />
                Retirer de la playlist
              </button>
            )}
          {model.level2.includes("add_to_cloud") &&
            context.summary &&
            actions?.onRequestDownload && (
              <button
                type="button"
                className="aura-menu-item"
                role="menuitem"
                onClick={() => {
                  onClose();
                  actions.onRequestDownload?.(context.summary!);
                }}
              >
                <CloudDownload size={14} />
                Ajouter au Cloud personnel
              </button>
            )}
          {model.level2.includes("edit_metadata") && actions && (
            <button
              type="button"
              className="aura-menu-item"
              role="menuitem"
              onClick={() => {
                onClose();
                actions.onEditMetadata(track);
              }}
            >
              <Pencil size={14} />
              Modifier les informations
            </button>
          )}
          {model.level2.includes("reassign_audio") && actions && (
            <button
              type="button"
              className="aura-menu-item"
              role="menuitem"
              onClick={() => {
                onClose();
                actions.onReassignAudio(track);
              }}
            >
              <SlidersHorizontal size={14} />
              Changer la version audio
            </button>
          )}
          {model.level2.includes("delete_from_cloud") && actions && (
            <button
              type="button"
              className="aura-menu-item danger"
              role="menuitem"
              onClick={() => {
                onClose();
                actions.onDeleteFromCloud(track);
              }}
            >
              <Trash2 size={14} />
              Supprimer du Cloud
            </button>
          )}
        </>
      )}
    </div>,
    document.body,
  );
}
