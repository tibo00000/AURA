import { describe, expect, it } from "vitest";
import { formatBytes, formatDurationMs, normalizeSearchText } from "./formatters";

describe("formatters", () => {
  it("formats durations cleanly", () => {
    expect(formatDurationMs(0)).toBe("0:00");
    expect(formatDurationMs(65_000)).toBe("1:05");
    expect(formatDurationMs(185_900)).toBe("3:05");
  });

  it("formats byte sizes cleanly", () => {
    expect(formatBytes(512)).toBe("512 o");
    expect(formatBytes(2048)).toBe("2.0 Kio");
    expect(formatBytes(5 * 1024 * 1024)).toBe("5.0 Mio");
  });

  it("normalizes accents and whitespace for instant search", () => {
    expect(normalizeSearchText("  Été Indie  ")).toBe("ete indie");
  });
});
