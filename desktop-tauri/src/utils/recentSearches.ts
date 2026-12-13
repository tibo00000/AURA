const RECENT_STORAGE_KEY = "aura_desktop_recent_searches_v1";
const MAX_RECENT_SEARCHES = 10;

export function normalizeRecentList(items: string[], max = MAX_RECENT_SEARCHES): string[] {
  const seen = new Set<string>();
  const out: string[] = [];
  for (const raw of items) {
    const trimmed = raw.trim();
    if (!trimmed) continue;
    const key = trimmed.toLowerCase();
    if (seen.has(key)) continue;
    seen.add(key);
    out.push(trimmed);
    if (out.length >= max) break;
  }
  return out;
}

export function addRecentSearchTerm(
  prev: string[],
  term: string,
  max = MAX_RECENT_SEARCHES,
): string[] {
  const trimmed = term.trim();
  if (!trimmed) return prev;
  return normalizeRecentList([trimmed, ...prev], max);
}

export function removeRecentSearchTerm(prev: string[], term: string): string[] {
  const target = term.trim().toLowerCase();
  return prev.filter((item) => item.trim().toLowerCase() !== target);
}

export function loadRecentSearches(): string[] {
  try {
    const raw = window.localStorage.getItem(RECENT_STORAGE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    return normalizeRecentList(parsed.filter((x): x is string => typeof x === "string"));
  } catch {
    return [];
  }
}

export function saveRecentSearches(items: string[]): void {
  try {
    window.localStorage.setItem(
      RECENT_STORAGE_KEY,
      JSON.stringify(normalizeRecentList(items)),
    );
  } catch {
    // Ignore storage unavailability cleanly.
  }
}
