import { describe, expect, it } from "vitest";
import {
  buildDiscoverySequence,
  compareMusicalTracks,
  mergeIsrc,
  normalizeIsrc,
  selectAutomaticRepresentatives,
} from "./isrc";

describe("normalizeIsrc", () => {
  it("normalizes compact and hyphenated ISRCs and rejects invalid inputs", () => {
    const cases: Array<[unknown, string | null]> = [
      [null, null],
      ["", null],
      [" ", null],
      ["GBDUW0000059", "GBDUW0000059"],
      ["gbduw0000059", "GBDUW0000059"],
      [" \tgb-duw-00-00059\r\n", "GBDUW0000059"],
      ["US1A29912345", "US1A29912345"],
      ["FR-9W1-26-00001", "FR9W12600001"],
      ["ISRC GBDUW0000059", null],
      ["GB DUW0000059", null],
      ["GB-DUW0000059", null],
      ["GBDUW000005", null],
      ["GBDUW00000590", null],
      ["GBDUWOO00059", null],
      ["1BDUW0000059", null],
      ["GBDÜW0000059", null],
      ["GBDUW000005９", null],
      ["GBDUW0000059\nX", null],
      ["\u00A0GBDUW0000059", null],
      [123, null],
      [false, null],
      [{}, null],
      [[], null],
    ];

    for (const [input, expected] of cases) {
      expect(normalizeIsrc(input)).toBe(expected);
    }
  });
});

describe("mergeIsrc", () => {
  it("preserves existing valid ISRC and flags conflicts without silent overwrite", () => {
    expect(mergeIsrc(null, null)).toEqual({ value: null, conflict: false });
    expect(mergeIsrc(null, "gb-duw-00-00059")).toEqual({
      value: "GBDUW0000059",
      conflict: false,
    });
    expect(mergeIsrc("GBDUW0000059", null)).toEqual({
      value: "GBDUW0000059",
      conflict: false,
    });
    expect(mergeIsrc("GBDUW0000059", "invalid")).toEqual({
      value: "GBDUW0000059",
      conflict: false,
    });
    expect(mergeIsrc("gbduw0000059", "GB-DUW-00-00059")).toEqual({
      value: "GBDUW0000059",
      conflict: false,
    });
    expect(mergeIsrc("GBDUW0000059", "FR9W12600001")).toEqual({
      value: "GBDUW0000059",
      conflict: true,
    });
    expect(mergeIsrc("invalid", "FR9W12600001")).toEqual({
      value: "FR9W12600001",
      conflict: false,
    });
  });
});

describe("compareMusicalTracks", () => {
  it("distinguishes strong, distinct, conflict, and approximate matches", () => {
    expect(
      compareMusicalTracks(
        { id: "a", isrc: "GBDUW0000059", title: "Live", artistName: "Artist" },
        { id: "b", isrc: "gb-duw-00-00059", title: "Studio", artistName: "Artist" },
      ),
    ).toBe("strong");

    expect(
      compareMusicalTracks(
        { id: "a", isrc: "GBDUW0000059", title: "Track", artistName: "Artist" },
        { id: "b", isrc: "FR9W12600001", title: "Track", artistName: "Artist" },
      ),
    ).toBe("distinct");

    expect(
      compareMusicalTracks(
        {
          id: "a",
          isrc: "GBDUW0000059",
          providerRef: "deezer:42",
        },
        {
          id: "b",
          isrc: "FR9W12600001",
          providerRef: "deezer:42",
        },
      ),
    ).toBe("conflict");

    expect(
      compareMusicalTracks(
        { id: "a", isrc: null, title: "400 pas", artistName: "Bekar" },
        { id: "b", isrc: "FR9W12600001", title: "400 pas", artistName: "Bekar" },
      ),
    ).toBe("approximate");
  });
});

describe("selectAutomaticRepresentatives & buildDiscoverySequence", () => {
  it("deduplicates by normalized ISRC while keeping missing-ISRC tracks distinct by ID", () => {
    const items = [
      { id: "t1", isrc: "FR-9W1-26-00001" },
      { id: "t2", isrc: "fr9w12600001" },
      { id: "t3", isrc: null },
      { id: "t4", isrc: null },
      { id: "t3", isrc: null },
    ];
    expect(selectAutomaticRepresentatives(items).map((x) => x.id)).toEqual([
      "t1",
      "t3",
      "t4",
    ]);
  });

  it("interleaves 2 favorites per 1 discovery and cycles favorites cleanly", () => {
    const seq = buildDiscoverySequence(["d1", "d2"], ["f1", "f2", "f3"], () => 0.4);
    expect(seq).toHaveLength(6);
    expect(["d1", "d2"]).toContain(seq[2]);
    expect(["d1", "d2"]).toContain(seq[5]);
    expect(["f1", "f2", "f3"]).toContain(seq[0]);
    expect(["f1", "f2", "f3"]).toContain(seq[1]);
  });
});
