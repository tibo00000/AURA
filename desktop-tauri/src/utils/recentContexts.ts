export interface StoredListeningContext {
  contextType: string;
  contextId: string | null;
  playedAt: string;
}

export type TrackableContextType = "FAVORITES" | "PLAYLIST" | "ALBUM" | "ARTIST";

const RECENT_CONTEXTS_KEY = "aura.desktop.recentContexts.v1";
const MAX_RECENT_CONTEXTS = 20;

export function normalizeTrackableContext(
  contextType?: string | null,
  contextId?: string | null,
): { contextType: TrackableContextType; contextId: string | null } | null {
  const normType = (contextType ?? "").trim().toUpperCase();
  const trimmedId = contextId?.trim() || null;

  if (normType === "FAVORITES" || normType === "LIKED" || normType === "LIKED_TRACKS") {
    return { contextType: "FAVORITES", contextId: null };
  }
  if (
    (normType === "PLAYLIST" || normType === "ALBUM" || normType === "ARTIST") &&
    trimmedId
  ) {
    return { contextType: normType, contextId: trimmedId };
  }
  return null;
}

export function loadRecentContexts(): StoredListeningContext[] {
  try {
    const raw = window.localStorage.getItem(RECENT_CONTEXTS_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    const cleaned: StoredListeningContext[] = [];
    const seen = new Set<string>();
    for (const item of parsed) {
      if (!item || typeof item !== "object") continue;
      const norm = normalizeTrackableContext(
        (item as { contextType?: unknown }).contextType as string | undefined,
        (item as { contextId?: unknown }).contextId as string | null | undefined,
      );
      const playedAt =
        typeof (item as { playedAt?: unknown }).playedAt === "string"
          ? ((item as { playedAt: string }).playedAt)
          : "";
      if (!norm || !playedAt) continue;
      const key = `${norm.contextType}::${norm.contextId ?? ""}`;
      if (seen.has(key)) continue;
      seen.add(key);
      cleaned.push({
        contextType: norm.contextType,
        contextId: norm.contextId,
        playedAt,
      });
      if (cleaned.length >= MAX_RECENT_CONTEXTS) break;
    }
    return cleaned;
  } catch {
    return [];
  }
}

export function recordRecentContext(
  contextType?: string | null,
  contextId?: string | null,
  playedAt = new Date().toISOString(),
): StoredListeningContext[] {
  const existing = loadRecentContexts();
  const norm = normalizeTrackableContext(contextType, contextId);
  if (!norm) return existing;

  const targetKey = `${norm.contextType}::${norm.contextId ?? ""}`;
  const updated: StoredListeningContext[] = [
    {
      contextType: norm.contextType,
      contextId: norm.contextId,
      playedAt,
    },
    ...existing.filter((item) => {
      const itemNorm = normalizeTrackableContext(item.contextType, item.contextId);
      if (!itemNorm) return false;
      return `${itemNorm.contextType}::${itemNorm.contextId ?? ""}` !== targetKey;
    }),
  ].slice(0, MAX_RECENT_CONTEXTS);

  try {
    window.localStorage.setItem(RECENT_CONTEXTS_KEY, JSON.stringify(updated));
  } catch {
    // Ignore quota or storage errors in restricted webviews.
  }
  return updated;
}
