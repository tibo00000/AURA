import type { CloudTrack, MixKind, RepeatMode } from "../types";
import { buildDiscoverySequence, selectAutomaticRepresentatives } from "../utils/isrc";

export interface QueueItem {
  internalId: string;
  track: CloudTrack;
  isDiscovery?: boolean;
  mixKind?: MixKind | null;
}

export interface QueueState {
  items: QueueItem[];
  canonicalOrder: QueueItem[];
  currentInternalId: string | null;
  contextType: string | null;
  contextId: string | null;
  shuffleEnabled: boolean;
  repeatMode: RepeatMode;
}

let internalSeq = 0;

function nextInternalId(trackId: string): string {
  internalSeq += 1;
  return `${trackId}::${internalSeq}`;
}

export function createInitialQueueState(): QueueState {
  return {
    items: [],
    canonicalOrder: [],
    currentInternalId: null,
    contextType: null,
    contextId: null,
    shuffleEnabled: false,
    repeatMode: "NONE",
  };
}

export function getActiveItem(state: QueueState): QueueItem | null {
  if (!state.currentInternalId) return null;
  return state.items.find((i) => i.internalId === state.currentInternalId) ?? null;
}

export function getActiveIndex(state: QueueState): number {
  if (!state.currentInternalId) return -1;
  return state.items.findIndex((i) => i.internalId === state.currentInternalId);
}

function fisherYates<T>(arr: readonly T[], rng: () => number): T[] {
  const copy = [...arr];
  for (let i = copy.length - 1; i > 0; i -= 1) {
    const j = Math.floor(rng() * (i + 1));
    [copy[i], copy[j]] = [copy[j], copy[i]];
  }
  return copy;
}

/**
 * Rule 4 (QueueManager): keeps active track strictly at index 0 when shuffle is turned on,
 * shuffling only the remaining items [1..lastIndex].
 */
export function buildQueueFromContext(
  tracks: readonly CloudTrack[],
  startIndex: number,
  contextType: string,
  contextId: string | null,
  shuffleEnabled: boolean,
  repeatMode: RepeatMode,
  rng: () => number = Math.random,
  discoveryOptions?: {
    discoveryTrackIds?: ReadonlySet<string>;
    mixKind?: MixKind | null;
  },
): QueueState {
  if (tracks.length === 0) {
    return {
      ...createInitialQueueState(),
      shuffleEnabled,
      repeatMode,
      contextType,
      contextId,
    };
  }
  const safeStart = Math.max(0, Math.min(startIndex, tracks.length - 1));
  const canonicalOrder: QueueItem[] = tracks.map((track) => {
    const isDiscovery = Boolean(
      discoveryOptions?.discoveryTrackIds?.has(track.id) ||
        track.library_visible === false,
    );
    return {
      internalId: nextInternalId(track.id),
      track,
      isDiscovery,
      mixKind: isDiscovery ? (discoveryOptions?.mixKind ?? null) : null,
    };
  });
  const activeItem = canonicalOrder[safeStart];

  if (!shuffleEnabled) {
    return {
      items: canonicalOrder,
      canonicalOrder,
      currentInternalId: activeItem.internalId,
      contextType,
      contextId,
      shuffleEnabled: false,
      repeatMode,
    };
  }

  const remaining = canonicalOrder.filter((_, idx) => idx !== safeStart);
  const shuffledRest = fisherYates(remaining, rng);
  return {
    items: [activeItem, ...shuffledRest],
    canonicalOrder,
    currentInternalId: activeItem.internalId,
    contextType,
    contextId,
    shuffleEnabled: true,
    repeatMode,
  };
}

export function buildInterleavedMixQueue(
  discoveries: readonly CloudTrack[],
  favorites: readonly CloudTrack[],
  mixKind: MixKind,
  repeatMode: RepeatMode,
  rng: () => number = Math.random,
): QueueState {
  const dedupDiscoveries = selectAutomaticRepresentatives(discoveries);
  const dedupFavorites = selectAutomaticRepresentatives(favorites);

  const taggedDiscoveries = dedupDiscoveries.map((track) => ({
    track,
    isDiscovery: true,
  }));
  const taggedFavorites = dedupFavorites.map((track) => ({
    track,
    isDiscovery: false,
  }));

  const sequence = buildDiscoverySequence(taggedDiscoveries, taggedFavorites, rng);
  const contextType =
    mixKind === "weekly" ? "WEEKLY_MIX_INTERLEAVED" : "ARTIST_EXPLORATION_INTERLEAVED";

  if (sequence.length === 0) {
    return {
      ...createInitialQueueState(),
      contextType,
      contextId: mixKind,
      shuffleEnabled: false,
      repeatMode,
    };
  }

  const items: QueueItem[] = sequence.map((entry) => ({
    internalId: nextInternalId(entry.track.id),
    track: entry.track,
    isDiscovery: entry.isDiscovery,
    mixKind: entry.isDiscovery ? mixKind : null,
  }));

  return {
    items,
    canonicalOrder: items,
    currentInternalId: items[0].internalId,
    contextType,
    contextId: mixKind,
    shuffleEnabled: false,
    repeatMode,
  };
}

export function toggleShuffle(
  state: QueueState,
  rng: () => number = Math.random,
): QueueState {
  const nextShuffle = !state.shuffleEnabled;
  if (state.items.length === 0) {
    return { ...state, shuffleEnabled: nextShuffle };
  }
  const active = getActiveItem(state) ?? state.items[0];
  if (nextShuffle) {
    const rest = state.canonicalOrder.filter(
      (item) => item.internalId !== active.internalId,
    );
    return {
      ...state,
      shuffleEnabled: true,
      items: [active, ...fisherYates(rest, rng)],
      currentInternalId: active.internalId,
    };
  }
  return {
    ...state,
    shuffleEnabled: false,
    items: [...state.canonicalOrder],
    currentInternalId: active.internalId,
  };
}

export function cycleRepeatMode(state: QueueState): QueueState {
  const order: RepeatMode[] = ["NONE", "ALL", "ONE"];
  const idx = order.indexOf(state.repeatMode);
  const nextMode = order[(idx + 1) % order.length];
  return { ...state, repeatMode: nextMode };
}

export function jumpToInternalId(state: QueueState, internalId: string): QueueState {
  const target = state.items.find((item) => item.internalId === internalId);
  if (!target) return state;
  return {
    ...state,
    currentInternalId: target.internalId,
  };
}

export function moveNext(
  state: QueueState,
  fromTrackEnded = false,
): { state: QueueState; restartCurrent: boolean; reachedEnd: boolean } {
  if (state.items.length === 0) {
    return { state, restartCurrent: false, reachedEnd: true };
  }
  const idx = getActiveIndex(state);
  if (fromTrackEnded && state.repeatMode === "ONE" && idx >= 0) {
    return { state, restartCurrent: true, reachedEnd: false };
  }
  if (idx < 0) {
    return {
      state: { ...state, currentInternalId: state.items[0].internalId },
      restartCurrent: false,
      reachedEnd: false,
    };
  }
  if (idx + 1 < state.items.length) {
    return {
      state: { ...state, currentInternalId: state.items[idx + 1].internalId },
      restartCurrent: false,
      reachedEnd: false,
    };
  }
  if (state.repeatMode === "ALL") {
    return {
      state: { ...state, currentInternalId: state.items[0].internalId },
      restartCurrent: false,
      reachedEnd: false,
    };
  }
  return { state, restartCurrent: false, reachedEnd: true };
}

export function movePrevious(
  state: QueueState,
  currentPositionMs: number,
): { state: QueueState; restartCurrent: boolean } {
  if (state.items.length === 0) {
    return { state, restartCurrent: false };
  }
  if (currentPositionMs > 3000) {
    return { state, restartCurrent: true };
  }
  const idx = getActiveIndex(state);
  if (idx > 0) {
    return {
      state: { ...state, currentInternalId: state.items[idx - 1].internalId },
      restartCurrent: false,
    };
  }
  if (state.repeatMode === "ALL" && state.items.length > 0) {
    return {
      state: {
        ...state,
        currentInternalId: state.items[state.items.length - 1].internalId,
      },
      restartCurrent: false,
    };
  }
  return { state, restartCurrent: true };
}

export function enqueueNext(state: QueueState, track: CloudTrack): QueueState {
  const item: QueueItem = { internalId: nextInternalId(track.id), track };
  if (state.items.length === 0 || !state.currentInternalId) {
    return {
      ...state,
      items: [item],
      canonicalOrder: [item],
      currentInternalId: item.internalId,
    };
  }
  const activeIdx = getActiveIndex(state);
  const insertAt = activeIdx >= 0 ? activeIdx + 1 : 0;
  const items = [
    ...state.items.slice(0, insertAt),
    item,
    ...state.items.slice(insertAt),
  ];
  const canonicalOrder = [...state.canonicalOrder, item];
  return { ...state, items, canonicalOrder };
}

export function enqueueLast(state: QueueState, track: CloudTrack): QueueState {
  const item: QueueItem = { internalId: nextInternalId(track.id), track };
  if (state.items.length === 0 || !state.currentInternalId) {
    return {
      ...state,
      items: [item],
      canonicalOrder: [item],
      currentInternalId: item.internalId,
    };
  }
  return {
    ...state,
    items: [...state.items, item],
    canonicalOrder: [...state.canonicalOrder, item],
  };
}

export function removeByInternalId(state: QueueState, internalId: string): QueueState {
  const idx = state.items.findIndex((i) => i.internalId === internalId);
  if (idx < 0) return state;
  const nextItems = state.items.filter((i) => i.internalId !== internalId);
  const nextCanonical = state.canonicalOrder.filter((i) => i.internalId !== internalId);

  let nextCurrent = state.currentInternalId;
  if (state.currentInternalId === internalId) {
    if (nextItems.length === 0) {
      nextCurrent = null;
    } else if (idx < nextItems.length) {
      nextCurrent = nextItems[idx].internalId;
    } else {
      nextCurrent = nextItems[nextItems.length - 1].internalId;
    }
  }
  return {
    ...state,
    items: nextItems,
    canonicalOrder: nextCanonical,
    currentInternalId: nextCurrent,
  };
}

export function moveQueueItemByInternalId(
  state: QueueState,
  sourceInternalId: string,
  targetInternalId: string,
): QueueState {
  if (sourceInternalId === targetInternalId) return state;
  const fromIdx = state.items.findIndex((i) => i.internalId === sourceInternalId);
  const toIdx = state.items.findIndex((i) => i.internalId === targetInternalId);
  if (fromIdx < 0 || toIdx < 0) return state;

  const updated = [...state.items];
  const [moved] = updated.splice(fromIdx, 1);
  updated.splice(toIdx, 0, moved);
  return {
    ...state,
    items: updated,
  };
}

export function computeDropTargetIndex(
  fromIdx: number,
  slotIdx: number,
  length: number,
): number {
  if (length <= 0) return 0;
  const clampedSlot = Math.max(0, Math.min(slotIdx, length));
  const target = clampedSlot > fromIdx ? clampedSlot - 1 : clampedSlot;
  return Math.max(0, Math.min(target, length - 1));
}

export function updateTrackLikeInQueue(
  state: QueueState,
  trackId: string,
  isLiked: boolean,
): QueueState {
  return {
    ...state,
    items: state.items.map((item) =>
      item.track.id === trackId
        ? { ...item, track: { ...item.track, is_liked: isLiked } }
        : item,
    ),
    canonicalOrder: state.canonicalOrder.map((item) =>
      item.track.id === trackId
        ? { ...item, track: { ...item.track, is_liked: isLiked } }
        : item,
    ),
  };
}
