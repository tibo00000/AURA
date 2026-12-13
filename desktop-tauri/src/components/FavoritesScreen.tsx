import type { CloudTrack, DesktopRoute } from "../types";
import { formatCollectionDuration, formatTrackCount } from "../utils/libraryCatalog";
import { LikedCover } from "./CoverArt";
import { HeroDetailScreen } from "./LibraryScreen";
import type { TrackMenuActions } from "./TrackContextMenu";

interface FavoritesScreenProps {
  tracks: CloudTrack[];
  likedAtByTrackId?: Map<string, string>;
  userEmail: string | null;
  activeTrackId: string | null;
  activeContextType: string | null;
  activeContextId: string | null;
  isPlaying: boolean;
  shuffleEnabled: boolean;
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
  onNavigate: (route: DesktopRoute) => void;
}

export function FavoritesScreen({
  tracks,
  likedAtByTrackId,
  userEmail,
  activeTrackId,
  activeContextType,
  activeContextId,
  isPlaying,
  shuffleEnabled,
  menuActions,
  onPlayContext,
  onTogglePlay,
  onToggleShuffle,
  onEnqueueNext,
  onEnqueueLast,
  onToggleLike,
  onNavigate,
}: FavoritesScreenProps) {
  const favorites = [...tracks.filter((t) => t.is_liked)].sort((a, b) => {
    const da = Date.parse(likedAtByTrackId?.get(a.id) ?? "") || 0;
    const db = Date.parse(likedAtByTrackId?.get(b.id) ?? "") || 0;
    return db - da;
  });
  const userName = userEmail ? userEmail.split("@")[0] : "AURA";
  const userInitial = (userName[0] || "A").toUpperCase();

  return (
    <HeroDetailScreen
      tag="Playlist"
      title="Titres likés"
      subtitle={`${userName} • ${formatTrackCount(favorites.length)}, ${formatCollectionDuration(favorites)}`}
      userInitial={userInitial}
      heroTint="rgba(204, 84, 12, 0.44)"
      cover={
        <LikedCover
          size={132}
          radius={6}
          className="aura-hero-cover-box"
          shadow
        />
      }
      tracks={favorites}
      addedAtByTrackId={likedAtByTrackId}
      contextType="FAVORITES"
      contextId={null}
      activeTrackId={activeTrackId}
      activeContextType={activeContextType}
      activeContextId={activeContextId}
      isPlaying={isPlaying}
      shuffleEnabled={shuffleEnabled}
      showDate
      emptyMessage="Aucun favori disponible dans vos fichiers Cloud synchronises."
      menuActions={menuActions}
      onPlayContext={onPlayContext}
      onTogglePlay={onTogglePlay}
      onToggleShuffle={onToggleShuffle}
      onEnqueueNext={onEnqueueNext}
      onEnqueueLast={onEnqueueLast}
      onToggleLike={onToggleLike}
      onNavigate={onNavigate}
    />
  );
}
