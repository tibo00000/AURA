export type MusicalComparison =
  | "strong"
  | "approximate"
  | "distinct"
  | "conflict"
  | "unknown";

const ASCII_OUTER_WS = /^[ \t\r\n]+|[ \t\r\n]+$/g;
const COMPACT_ISRC_RE = /^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$/;
const HYPHENATED_ISRC_RE = /^([A-Z]{2})-([A-Z0-9]{3})-([0-9]{2})-([0-9]{5})$/;

/**
 * Normalizes an ISRC value into canonical 12-character uppercase format (`CCXXXYYNNNNN`).
 * Trims ONLY ASCII outer whitespace (`' '`, `'\t'`, `'\r'`, `'\n'`). Non-strings or malformed
 * values return `null`.
 */
export function normalizeIsrc(raw: unknown): string | null {
  if (typeof raw !== "string") return null;
  const trimmed = raw.replace(ASCII_OUTER_WS, "").toUpperCase();
  if (!trimmed) return null;

  // Reject any non-ASCII character (including full-width digits or non-breaking space).
  for (let i = 0; i < trimmed.length; i += 1) {
    if (trimmed.charCodeAt(i) > 0x7f) return null;
  }

  if (COMPACT_ISRC_RE.test(trimmed)) {
    return trimmed;
  }
  const match = HYPHENATED_ISRC_RE.exec(trimmed);
  if (match) {
    return `${match[1]}${match[2]}${match[3]}${match[4]}`;
  }
  return null;
}

/**
 * Conservatively merges an incoming ISRC with an existing ISRC without overwriting a valid
 * different code.
 */
export function mergeIsrc(
  existing: unknown,
  incoming: unknown,
): { value: string | null; conflict: boolean } {
  const existingNorm = normalizeIsrc(existing);
  const incomingNorm = normalizeIsrc(incoming);

  if (existingNorm && incomingNorm) {
    if (existingNorm !== incomingNorm) {
      return { value: existingNorm, conflict: true };
    }
    return { value: existingNorm, conflict: false };
  }
  if (existingNorm) {
    return { value: existingNorm, conflict: false };
  }
  if (incomingNorm) {
    return { value: incomingNorm, conflict: false };
  }
  return { value: null, conflict: false };
}

export interface ComparableMusicalTrack {
  id: string;
  isrc?: string | null;
  title?: string | null;
  artistName?: string | null;
  providerRef?: string | null;
}

function normalizeLabel(value: string | null | undefined): string {
  return (value ?? "")
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .toLowerCase()
    .replace(/\s+/g, " ")
    .trim();
}

/**
 * Compares two musical tracks according to `docs/architecture/musical-comparison-policy.md`.
 */
export function compareMusicalTracks(
  left: ComparableMusicalTrack,
  right: ComparableMusicalTrack,
): MusicalComparison {
  const leftIsrc = normalizeIsrc(left.isrc);
  const rightIsrc = normalizeIsrc(right.isrc);

  if (leftIsrc && rightIsrc) {
    if (leftIsrc === rightIsrc) {
      return "strong";
    }
    if (left.providerRef && right.providerRef && left.providerRef === right.providerRef) {
      return "conflict";
    }
    return "distinct";
  }

  if (left.id === right.id) {
    return "strong";
  }

  const leftTitle = normalizeLabel(left.title);
  const rightTitle = normalizeLabel(right.title);
  const leftArtist = normalizeLabel(left.artistName);
  const rightArtist = normalizeLabel(right.artistName);

  if (leftTitle && rightTitle && leftTitle === rightTitle && leftArtist === rightArtist) {
    // Only approximate when at least one side lacks a valid ISRC (never bridges two distinct ISRCs).
    return "approximate";
  }

  return "unknown";
}

/**
 * Keeps one representative per valid normalized ISRC, falling back to track ID when ISRC is absent.
 */
export function selectAutomaticRepresentatives<
  T extends { id: string; isrc?: string | null },
>(items: readonly T[]): T[] {
  const seenIsrcs = new Set<string>();
  const seenIds = new Set<string>();
  const result: T[] = [];

  for (const item of items) {
    const code = normalizeIsrc(item.isrc);
    if (code) {
      if (seenIsrcs.has(code)) continue;
      seenIsrcs.add(code);
      seenIds.add(item.id);
      result.push(item);
    } else {
      if (seenIds.has(item.id)) continue;
      seenIds.add(item.id);
      result.push(item);
    }
  }
  return result;
}

function shuffledCopy<T>(items: readonly T[], rng: () => number): T[] {
  const copy = [...items];
  for (let i = copy.length - 1; i > 0; i -= 1) {
    const j = Math.floor(rng() * (i + 1));
    [copy[i], copy[j]] = [copy[j], copy[i]];
  }
  return copy;
}

/**
 * Interleaves two favorites for every one discovery (`2:1`), cycling shuffled favorites if needed.
 * Mirrors `shared/src/commonMain/kotlin/com/aura/music/domain/player/DiscoverySequence.kt`.
 */
export function buildDiscoverySequence<T>(
  discoveries: readonly T[],
  favorites: readonly T[],
  rng: () => number = Math.random,
): T[] {
  if (favorites.length === 0) {
    return shuffledCopy(discoveries, rng);
  }
  const result: T[] = [];
  let cycle = shuffledCopy(favorites, rng);
  let idx = 0;

  const nextFavorite = (): T => {
    if (idx >= cycle.length) {
      cycle = shuffledCopy(favorites, rng);
      idx = 0;
    }
    const item = cycle[idx];
    idx += 1;
    return item;
  };

  for (const discovery of shuffledCopy(discoveries, rng)) {
    result.push(nextFavorite(), nextFavorite(), discovery);
  }
  return result;
}
