import { describe, expect, it } from "vitest";
import {
  buildInterleavedMixQueue,
  buildQueueFromContext,
  computeDropTargetIndex,
  cycleRepeatMode,
  enqueueLast,
  enqueueNext,
  getActiveItem,
  jumpToInternalId,
  moveNext,
  movePrevious,
  moveQueueItemByInternalId,
  removeByInternalId,
  toggleShuffle,
} from "./queueManager";
import type { CloudTrack } from "../types";

function makeTrack(id: string, title = `Track ${id}`): CloudTrack {
  return {
    id,
    title,
    artist_name: "AURA Artist",
    album_title: "AURA Album",
    duration_ms: 180_000,
    size_bytes: 1024,
    mime_type: "audio/mpeg",
    cover_uri: null,
    artist_id: null,
    album_id: null,
    updated_at: null,
    is_liked: false,
  };
}

function deterministicRng(): () => number {
  let seed = 42;
  return () => {
    seed = (seed * 1664525 + 1013904223) % 4294967296;
    return seed / 4294967296;
  };
}

describe("QueueManager invariants (Rule 4)", () => {
  const sampleTracks = [
    makeTrack("t1"),
    makeTrack("t2"),
    makeTrack("t3"),
    makeTrack("t4"),
  ];

  it("anchors active track strictly at index 0 when shuffle is enabled", () => {
    const state = buildQueueFromContext(
      sampleTracks,
      2,
      "LIBRARY",
      null,
      true,
      "NONE",
      deterministicRng(),
    );

    expect(state.items).toHaveLength(4);
    expect(state.items[0].track.id).toBe("t3");
    expect(state.currentInternalId).toBe(state.items[0].internalId);
    const restIds = state.items.slice(1).map((i) => i.track.id).sort();
    expect(restIds).toEqual(["t1", "t2", "t4"]);
  });

  it("preserves active track across shuffle toggles and restores canonical order", () => {
    const initial = buildQueueFromContext(
      sampleTracks,
      1,
      "LIBRARY",
      null,
      false,
      "NONE",
      deterministicRng(),
    );
    expect(getActiveItem(initial)?.track.id).toBe("t2");

    const shuffled = toggleShuffle(initial, deterministicRng());
    expect(shuffled.shuffleEnabled).toBe(true);
    expect(shuffled.items[0].track.id).toBe("t2");

    const unshuffled = toggleShuffle(shuffled, deterministicRng());
    expect(unshuffled.shuffleEnabled).toBe(false);
    expect(unshuffled.items.map((i) => i.track.id)).toEqual(["t1", "t2", "t3", "t4"]);
    expect(getActiveItem(unshuffled)?.track.id).toBe("t2");
  });

  it("jumps to queue item without reshuffling", () => {
    const shuffled = buildQueueFromContext(
      sampleTracks,
      0,
      "LIBRARY",
      null,
      true,
      "NONE",
      deterministicRng(),
    );
    const orderBefore = shuffled.items.map((i) => i.internalId);
    const jumped = jumpToInternalId(shuffled, shuffled.items[2].internalId);
    expect(jumped.items.map((i) => i.internalId)).toEqual(orderBefore);
    expect(getActiveItem(jumped)?.internalId).toBe(shuffled.items[2].internalId);
  });

  it("handles enqueueNext vs enqueueLast and removal/reorder by stable internalId", () => {
    let q = buildQueueFromContext([sampleTracks[0], sampleTracks[1]], 0, "LIBRARY", null, false, "NONE");
    q = enqueueNext(q, sampleTracks[2]);
    expect(q.items.map((i) => i.track.id)).toEqual(["t1", "t3", "t2"]);

    q = enqueueLast(q, sampleTracks[3]);
    expect(q.items.map((i) => i.track.id)).toEqual(["t1", "t3", "t2", "t4"]);

    const idToMove = q.items[3].internalId;
    const idTarget = q.items[1].internalId;
    q = moveQueueItemByInternalId(q, idToMove, idTarget);
    expect(q.items.map((i) => i.track.id)).toEqual(["t1", "t4", "t3", "t2"]);

    q = removeByInternalId(q, q.items[0].internalId);
    expect(getActiveItem(q)?.track.id).toBe("t4");
  });

  it("respects repeat NONE / ALL / ONE and 3-second rewind threshold", () => {
    let q = buildQueueFromContext([sampleTracks[0], sampleTracks[1]], 1, "LIBRARY", null, false, "NONE");
    expect(moveNext(q, true).reachedEnd).toBe(true);

    q = cycleRepeatMode(q); // ALL
    expect(q.repeatMode).toBe("ALL");
    const wrapped = moveNext(q, true);
    expect(wrapped.reachedEnd).toBe(false);
    expect(getActiveItem(wrapped.state)?.track.id).toBe("t1");

    q = cycleRepeatMode(q); // ONE
    const repeated = moveNext(q, true);
    expect(repeated.restartCurrent).toBe(true);

    const prevRestart = movePrevious(q, 5000);
    expect(prevRestart.restartCurrent).toBe(true);
    const prevBack = movePrevious(q, 1000);
    expect(getActiveItem(prevBack.state)?.track.id).toBe("t1");
  });

  it("interleaves 2 favorites per 1 discovery with ISRC deduplication and shuffle disabled", () => {
    const discoveries = [
      { ...makeTrack("d1"), isrc: "FR9W12600001" },
      { ...makeTrack("d2"), isrc: "FR9W12600002" },
    ];
    const favorites = [
      { ...makeTrack("f1"), isrc: "GBDUW0000059", is_liked: true },
      { ...makeTrack("f1_dup"), isrc: "gb-duw-00-00059", is_liked: true },
      { ...makeTrack("f2"), isrc: "US1A29912345", is_liked: true },
    ];

    const q = buildInterleavedMixQueue(
      discoveries,
      favorites,
      "artist_exploration",
      "NONE",
      deterministicRng(),
    );

    expect(q.shuffleEnabled).toBe(false);
    expect(q.contextType).toBe("ARTIST_EXPLORATION_INTERLEAVED");
    expect(q.items).toHaveLength(6);
    expect(q.items.filter((i) => i.isDiscovery)).toHaveLength(2);
    expect(q.items[2].isDiscovery).toBe(true);
    expect(q.items[5].isDiscovery).toBe(true);
    expect(q.items[0].isDiscovery).toBe(false);
    expect(q.items[1].isDiscovery).toBe(false);
  });

  it("computes pointer drag-and-drop insertion indices cleanly across directions", () => {
    expect(computeDropTargetIndex(0, 3, 4)).toBe(2);
    expect(computeDropTargetIndex(0, 4, 4)).toBe(3);
    expect(computeDropTargetIndex(2, 0, 4)).toBe(0);
    expect(computeDropTargetIndex(1, 1, 4)).toBe(1);
    expect(computeDropTargetIndex(1, 2, 4)).toBe(1);
  });

  it("marks tracks as discovery in buildQueueFromContext when playing a mix or hidden library track", () => {
    const tHidden = { ...makeTrack("mix-hidden"), library_visible: false };
    const tInLib = { ...makeTrack("mix-in-lib"), library_visible: true };
    const tOther = { ...makeTrack("lib-normal"), library_visible: true };

    const q = buildQueueFromContext(
      [tHidden, tInLib, tOther],
      0,
      "WEEKLY_MIX",
      "weekly",
      false,
      "NONE",
      deterministicRng(),
      {
        discoveryTrackIds: new Set(["mix-hidden", "mix-in-lib"]),
        mixKind: "weekly",
      },
    );

    expect(q.items[0].isDiscovery).toBe(true);
    expect(q.items[0].mixKind).toBe("weekly");
    expect(q.items[1].isDiscovery).toBe(true);
    expect(q.items[1].mixKind).toBe("weekly");
    expect(q.items[2].isDiscovery).toBe(false);
    expect(q.items[2].mixKind).toBeNull();

    const qAuto = buildQueueFromContext([tHidden, tOther], 0, "LIBRARY", null, false, "NONE");
    expect(qAuto.items[0].isDiscovery).toBe(true);
    expect(qAuto.items[1].isDiscovery).toBe(false);
  });
});
