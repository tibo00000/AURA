import { describe, expect, it } from "vitest";
import {
  addRecentSearchTerm,
  normalizeRecentList,
  removeRecentSearchTerm,
} from "./recentSearches";

describe("recentSearches helpers", () => {
  it("deduplicates case-insensitively and moves latest query to front capped at 10", () => {
    let list: string[] = [];
    for (let i = 1; i <= 12; i += 1) {
      list = addRecentSearchTerm(list, `Query ${i}`);
    }
    expect(list).toHaveLength(10);
    expect(list[0]).toBe("Query 12");

    list = addRecentSearchTerm(list, "query 5");
    expect(list).toHaveLength(10);
    expect(list[0]).toBe("query 5");
    expect(list.filter((x) => x.toLowerCase() === "query 5")).toHaveLength(1);
  });

  it("ignores blank strings and removes terms cleanly", () => {
    const initial = normalizeRecentList(["Bekar", "  ", "bekar", "Kaelen"]);
    expect(initial).toEqual(["Bekar", "Kaelen"]);
    expect(removeRecentSearchTerm(initial, "BEKAR")).toEqual(["Kaelen"]);
  });
});
