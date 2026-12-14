import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { listen } from "@tauri-apps/api/event";
import * as api from "./api/tauriBridge";
import { FavoritesScreen } from "./components/FavoritesScreen";
import { HomeScreen } from "./components/HomeScreen";
import { LibraryScreen } from "./components/LibraryScreen";
import { MixProcedureScreen, MixScreen } from "./components/MixScreen";
import { PlayerBar } from "./components/PlayerBar";
import { QueuePanel } from "./components/QueuePanel";
import { SearchScreen } from "./components/SearchScreen";
import { ServerStatusBanner } from "./components/ServerStatusBanner";
import { SettingsScreen, type SettingsUpdateState } from "./components/SettingsScreen";
import { Sidebar } from "./components/Sidebar";
import { TitleBar } from "./components/TitleBar";
import {
  AddToPlaylistModal,
  DeleteCloudTrackModal,
  EditTrackMetadataModal,
  ReassignAudioModal,
} from "./components/TrackActionModals";
import type { TrackMenuActions } from "./components/TrackContextMenu";
import { UpdateModal } from "./components/UpdateModal";
import {
  buildInterleavedMixQueue,
  buildQueueFromContext,
  createInitialQueueState,
  cycleRepeatMode,
  enqueueLast,
  enqueueNext,
  getActiveIndex,
  getActiveItem,
  jumpToInternalId,
  moveNext,
  movePrevious,
  moveQueueItemByInternalId,
  removeByInternalId,
  toggleShuffle,
  updateTrackLikeInQueue,
  type QueueState,
} from "./state/queueManager";
import type {
  ArtistCredit,
  AuraUiError,
  CacheStats,
  CloudTrack,
  DesktopRoute,
  HealthStatus,
  HistoryItem,
  MixData,
  MixKind,
  MixProcedureData,
  Playlist,
  PublicAppConfig,
  RepeatMode,
  SessionStatus,
  TrackSummary,
  UpdateProgressEvent,
  UpdateTrackMetadataInput,
  YtmCandidate,
} from "./types";
import {
  buildMixProfile,
  isMixReady,
  mixTrackToCloudTrack,
} from "./utils/discoveryMix";
import {
  buildDerivedCatalog,
  buildRecentListeningContexts,
  resolveSnapshotContextTracks,
} from "./utils/libraryCatalog";
import {
  loadRecentContexts,
  recordRecentContext,
  type StoredListeningContext,
} from "./utils/recentContexts";

const SNAPSHOT_DEBOUNCE_MS = 1500;

function routesEqual(a: DesktopRoute, b: DesktopRoute): boolean {
  if (a.kind !== b.kind) return false;
  if (a.kind === "playlist" && b.kind === "playlist") {
    return a.playlistId === b.playlistId;
  }
  if (a.kind === "album" && b.kind === "album") {
    return a.albumKey === b.albumKey;
  }
  if (a.kind === "artist" && b.kind === "artist") {
    return a.artistKey === b.artistKey;
  }
  if (a.kind === "mix" && b.kind === "mix") {
    return a.mixKind === b.mixKind;
  }
  if (a.kind === "mix-procedure" && b.kind === "mix-procedure") {
    return a.mixKind === b.mixKind;
  }
  return true;
}

export function App() {
  const [history, setHistory] = useState<DesktopRoute[]>([{ kind: "home" }]);
  const [historyIndex, setHistoryIndex] = useState(0);
  const currentRoute = history[historyIndex] ?? { kind: "home" };

  const [queueOpen, setQueueOpen] = useState(true);
  const [searchQuery, setSearchQuery] = useState("");
  const [searchSubmitTick, setSearchSubmitTick] = useState(0);
  const [toastMessage, setToastMessage] = useState<string | null>(null);

  const [config, setConfig] = useState<PublicAppConfig | null>(null);
  const [session, setSession] = useState<SessionStatus | null>(null);
  const [health, setHealth] = useState<HealthStatus | null>(null);
  const [tracks, setTracks] = useState<CloudTrack[]>([]);
  const [playlists, setPlaylists] = useState<Playlist[]>([]);
  const [listeningHistory, setListeningHistory] = useState<HistoryItem[]>([]);
  const [recentContextLog, setRecentContextLog] = useState<StoredListeningContext[]>(() =>
    loadRecentContexts(),
  );
  const [likedAtByTrackId, setLikedAtByTrackId] = useState<Map<string, string>>(
    () => new Map(),
  );
  const [cacheStats, setCacheStats] = useState<CacheStats | null>(null);
  const [loadingLibrary, setLoadingLibrary] = useState(false);
  const [authBusy, setAuthBusy] = useState(false);
  const [bannerError, setBannerError] = useState<AuraUiError | null>(null);
  const [weeklyMix, setWeeklyMix] = useState<MixData | null>(null);
  const [artistExplorationMix, setArtistExplorationMix] = useState<MixData | null>(null);
  const [mixLoading, setMixLoading] = useState(false);
  const [mixActionBusy, setMixActionBusy] = useState(false);
  const [mixProcedures, setMixProcedures] = useState<Record<MixKind, MixProcedureData | null>>({
    weekly: null,
    artist_exploration: null,
  });
  const [procedureLoading, setProcedureLoading] = useState(false);
  const [requestedDownloadIds, setRequestedDownloadIds] = useState<Set<string>>(
    () => new Set(),
  );

  const [updateState, setUpdateState] = useState<SettingsUpdateState>({
    checking: false,
    checkResult: null,
    checkedOnce: false,
    error: null,
  });
  const [updateModalOpen, setUpdateModalOpen] = useState(false);
  const [updateDownloading, setUpdateDownloading] = useState(false);
  const [updateProgress, setUpdateProgress] = useState<UpdateProgressEvent | null>(null);
  const [updateInstallError, setUpdateInstallError] = useState<string | null>(null);

  const [playlistModalTrack, setPlaylistModalTrack] = useState<CloudTrack | null>(null);
  const [editMetaModalTrack, setEditMetaModalTrack] = useState<CloudTrack | null>(null);
  const [reassignModalTrack, setReassignModalTrack] = useState<CloudTrack | null>(null);
  const [deleteCloudModalTrack, setDeleteCloudModalTrack] = useState<CloudTrack | null>(null);
  const [trackActionBusy, setTrackActionBusy] = useState(false);

  const [queue, setQueue] = useState<QueueState>(() => createInitialQueueState());
  const [isPlaying, setIsPlaying] = useState(false);
  const [isBuffering, setIsBuffering] = useState(false);
  const [positionMs, setPositionMs] = useState(0);
  const [durationMs, setDurationMs] = useState(0);
  const [volume, setVolume] = useState(0.85);
  const [muted, setMuted] = useState(false);

  const audioRef = useRef<HTMLAudioElement | null>(null);
  const loadedTrackIdRef = useRef<string | null>(null);
  const pendingSeekMsRef = useRef<number | null>(null);
  const positionMsRef = useRef(0);
  const isVisibleRef = useRef(true);
  const snapshotTimerRef = useRef<number | null>(null);
  const toastTimerRef = useRef<number | null>(null);
  const searchInputRef = useRef<HTMLInputElement | null>(null);
  const queueRef = useRef(queue);
  queueRef.current = queue;

  const activeItem = useMemo(() => getActiveItem(queue), [queue]);
  const activeTrack = activeItem?.track ?? null;

  const { albums, artists, trackById } = useMemo(
    () => buildDerivedCatalog(tracks),
    [tracks],
  );

  const libraryTracks = useMemo(
    () => tracks.filter((t) => t.library_visible !== false),
    [tracks],
  );

  const likedCount = useMemo(
    () => tracks.filter((t) => t.is_liked).length,
    [tracks],
  );

  const recentContexts = useMemo(
    () =>
      buildRecentListeningContexts({
        history: listeningHistory,
        localContexts: recentContextLog,
        tracks: libraryTracks,
        playlists,
        albums,
        artists,
        trackById,
        activeContextType: queue.contextType,
        activeContextId: queue.contextId,
        limit: 12,
      }),
    [
      listeningHistory,
      recentContextLog,
      libraryTracks,
      playlists,
      albums,
      artists,
      trackById,
      queue.contextType,
      queue.contextId,
    ],
  );

  const showToast = useCallback((msg: string) => {
    setToastMessage(msg);
    if (toastTimerRef.current !== null) {
      window.clearTimeout(toastTimerRef.current);
    }
    toastTimerRef.current = window.setTimeout(() => {
      setToastMessage(null);
      toastTimerRef.current = null;
    }, 2400);
  }, []);

  const navigate = useCallback(
    (next: DesktopRoute) => {
      setHistory((prev) => {
        const current = prev[historyIndex];
        if (current && routesEqual(current, next)) {
          return prev;
        }
        const trimmed = prev.slice(0, historyIndex + 1);
        const updated = [...trimmed, next];
        setHistoryIndex(updated.length - 1);
        return updated;
      });
    },
    [historyIndex],
  );

  const goBack = useCallback(() => {
    setHistoryIndex((idx) => (idx > 0 ? idx - 1 : idx));
  }, []);

  const goForward = useCallback(() => {
    setHistoryIndex((idx) => (idx < history.length - 1 ? idx + 1 : idx));
  }, [history.length]);

  const flushPlaybackSnapshot = useCallback(async () => {
    if (!session?.is_authenticated) return;
    const currentQueue = queueRef.current;
    const current = getActiveItem(currentQueue);
    const activeIdx = getActiveIndex(currentQueue);
    try {
      await api.savePlaybackSnapshot({
        current_track_id: current?.track.id ?? null,
        playback_context_type: currentQueue.contextType,
        playback_context_id: currentQueue.contextId,
        playback_context_index: activeIdx >= 0 ? activeIdx : null,
        position_ms: Math.max(0, Math.round(positionMsRef.current)),
        shuffle_enabled: currentQueue.shuffleEnabled,
        repeat_mode: currentQueue.repeatMode,
      });
    } catch {
      // Snapshot failure should not interrupt foreground playback.
    }
  }, [session]);

  const scheduleSnapshotSync = useCallback(() => {
    if (snapshotTimerRef.current !== null) {
      window.clearTimeout(snapshotTimerRef.current);
    }
    snapshotTimerRef.current = window.setTimeout(() => {
      snapshotTimerRef.current = null;
      void flushPlaybackSnapshot();
    }, SNAPSHOT_DEBOUNCE_MS);
  }, [flushPlaybackSnapshot]);

  const refreshHealthAndSession = useCallback(async () => {
    try {
      const [cfg, sess, h] = await Promise.all([
        api.getAppConfig(),
        api.getSessionStatus(),
        api.checkServerHealth(),
      ]);
      setConfig(cfg);
      setSession(sess);
      setHealth(h);
      return { cfg, sess, h };
    } catch (err) {
      setBannerError(api.normalizeInvokeError(err));
      return null;
    }
  }, []);

  const loadDiscoveryMixes = useCallback(async () => {
    setMixLoading(true);
    try {
      const [weeklyRes, explorationRes] = await Promise.allSettled([
        api.getDiscoveryMix("weekly"),
        api.getDiscoveryMix("artist_exploration"),
      ]);
      if (weeklyRes.status === "fulfilled") {
        setWeeklyMix(weeklyRes.value);
      }
      if (explorationRes.status === "fulfilled") {
        setArtistExplorationMix(explorationRes.value);
      }
    } finally {
      setMixLoading(false);
    }
  }, []);

  const loadLibrary = useCallback(async () => {
    setLoadingLibrary(true);
    try {
      const [boot, stats] = await Promise.all([
        api.bootstrapLibrary(),
        api.getCacheStats(),
      ]);
      setTracks(boot.tracks);
      setPlaylists(boot.playlists);
      setLikedAtByTrackId(
        new Map(Object.entries(boot.liked_at_by_track_id ?? {})),
      );
      setCacheStats(stats);
      setVolume(boot.preferences.volume);
      setMuted(boot.preferences.muted);
      setBannerError(null);

      void api
        .getListeningHistory(40)
        .then((items) => setListeningHistory(items))
        .catch(() => {});

      if (boot.snapshot?.current_track_id && !queueRef.current.currentInternalId) {
        const snapshotTracks = resolveSnapshotContextTracks(
          boot.tracks,
          boot.playlists,
          boot.snapshot.playback_context_type,
          boot.snapshot.playback_context_id,
        );
        let idx = snapshotTracks.findIndex(
          (t) => t.id === boot.snapshot?.current_track_id,
        );
        const contextList = idx >= 0 ? snapshotTracks : boot.tracks;
        if (idx < 0) {
          idx = boot.tracks.findIndex(
            (t) => t.id === boot.snapshot?.current_track_id,
          );
        }
        if (idx >= 0) {
          const repeat: RepeatMode =
            boot.snapshot.repeat_mode === "ALL" ||
            boot.snapshot.repeat_mode === "ONE"
              ? boot.snapshot.repeat_mode
              : "NONE";
          pendingSeekMsRef.current = boot.snapshot.position_ms || 0;
          positionMsRef.current = boot.snapshot.position_ms || 0;
          setPositionMs(boot.snapshot.position_ms || 0);
          setQueue(
            buildQueueFromContext(
              contextList,
              idx,
              boot.snapshot.playback_context_type || "LIBRARY",
              boot.snapshot.playback_context_id ?? null,
              boot.snapshot.shuffle_enabled,
              repeat,
            ),
          );
        }
      }
      void loadDiscoveryMixes();
    } catch (err) {
      const normalized = api.normalizeInvokeError(err);
      setBannerError(normalized);
      if (normalized.kind === "unauthorized") {
        const sess = await api.getSessionStatus().catch(() => null);
        if (sess) setSession(sess);
      }
    } finally {
      setLoadingLibrary(false);
    }
  }, []);

  const checkUpdates = useCallback(
    async (manual: boolean) => {
      setUpdateState((prev) => ({ ...prev, checking: true, error: null }));
      try {
        const res = await api.checkAppUpdate();
        setUpdateState({
          checking: false,
          checkResult: res,
          checkedOnce: true,
          error: null,
        });
        if (res.update_available && res.latest) {
          setUpdateInstallError(null);
          setUpdateModalOpen(true);
        } else if (manual) {
          showToast("AURA est à jour");
        }
      } catch (err) {
        const msg = api.normalizeInvokeError(err).message;
        setUpdateState((prev) => ({
          ...prev,
          checking: false,
          checkedOnce: true,
          error: manual ? msg : prev.error,
        }));
      }
    },
    [showToast],
  );

  const handleStartUpdateInstall = useCallback(async () => {
    const latest = updateState.checkResult?.latest;
    if (!latest || updateDownloading) return;
    setUpdateDownloading(true);
    setUpdateInstallError(null);
    setUpdateProgress({ downloaded_bytes: 0, total_bytes: null, progress: 0 });
    try {
      await api.downloadAndInstallUpdate(latest);
    } catch (err) {
      setUpdateInstallError(api.normalizeInvokeError(err).message);
      setUpdateDownloading(false);
    }
  }, [updateState.checkResult, updateDownloading]);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      const init = await refreshHealthAndSession();
      if (!cancelled) {
        void checkUpdates(false);
      }
      if (!cancelled && init?.sess.is_authenticated) {
        await loadLibrary();
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [refreshHealthAndSession, loadLibrary, checkUpdates]);

  useEffect(() => {
    const audio = new Audio();
    audio.preload = "metadata";
    audioRef.current = audio;

    const handleTimeUpdate = () => {
      const ms = Math.round(audio.currentTime * 1000);
      positionMsRef.current = ms;
      if (isVisibleRef.current) {
        setPositionMs(ms);
      }
    };
    const handleLoadedMetadata = () => {
      const dur = Number.isFinite(audio.duration)
        ? Math.round(audio.duration * 1000)
        : 0;
      if (dur > 0) setDurationMs(dur);
      setIsBuffering(false);
      if (pendingSeekMsRef.current !== null && pendingSeekMsRef.current > 0) {
        audio.currentTime = pendingSeekMsRef.current / 1000;
        pendingSeekMsRef.current = null;
      }
    };
    const handlePlay = () => setIsPlaying(true);
    const handlePause = () => {
      setIsPlaying(false);
      scheduleSnapshotSync();
    };
    const handleWaiting = () => setIsBuffering(true);
    const handlePlaying = () => setIsBuffering(false);
    const handleEnded = () => {
      const step = moveNext(queueRef.current, true);
      if (step.restartCurrent) {
        audio.currentTime = 0;
        void audio.play().catch(() => {});
        return;
      }
      if (step.reachedEnd) {
        setIsPlaying(false);
        return;
      }
      setQueue(step.state);
      pendingSeekMsRef.current = 0;
    };
    const handleError = () => {
      setIsBuffering(false);
      setIsPlaying(false);
      setBannerError({
        kind: "stream",
        code: "audio_element_error",
        message:
          "Lecture audio interrompue. Vérifiez la connexion Cloud ou réessayez ce morceau.",
        retryable: true,
      });
    };

    audio.addEventListener("timeupdate", handleTimeUpdate);
    audio.addEventListener("loadedmetadata", handleLoadedMetadata);
    audio.addEventListener("play", handlePlay);
    audio.addEventListener("pause", handlePause);
    audio.addEventListener("waiting", handleWaiting);
    audio.addEventListener("playing", handlePlaying);
    audio.addEventListener("ended", handleEnded);
    audio.addEventListener("error", handleError);

    return () => {
      audio.pause();
      audio.src = "";
      audio.removeEventListener("timeupdate", handleTimeUpdate);
      audio.removeEventListener("loadedmetadata", handleLoadedMetadata);
      audio.removeEventListener("play", handlePlay);
      audio.removeEventListener("pause", handlePause);
      audio.removeEventListener("waiting", handleWaiting);
      audio.removeEventListener("playing", handlePlaying);
      audio.removeEventListener("ended", handleEnded);
      audio.removeEventListener("error", handleError);
    };
  }, [scheduleSnapshotSync]);

  useEffect(() => {
    const audio = audioRef.current;
    if (!audio) return;
    audio.volume = Math.max(0, Math.min(1, volume));
    audio.muted = muted;
  }, [volume, muted]);

  useEffect(() => {
    if (!api.isTauriRuntime()) return;
    const unlistenVis = listen<boolean>("aura://visibility-changed", (event) => {
      isVisibleRef.current = Boolean(event.payload);
      if (event.payload) {
        setPositionMs(positionMsRef.current);
      } else {
        void flushPlaybackSnapshot();
      }
    });
    const unlistenTrayToggle = listen("aura://tray-toggle-playback", () => {
      const audio = audioRef.current;
      if (!audio || !loadedTrackIdRef.current) return;
      if (audio.paused) {
        void audio.play().catch(() => {});
      } else {
        audio.pause();
      }
    });
    const unlistenQuit = listen("aura://app-quitting", () => {
      void flushPlaybackSnapshot();
    });
    const unlistenUpdateProgress = listen<UpdateProgressEvent>(
      "aura://update-progress",
      (event) => {
        setUpdateProgress(event.payload);
      },
    );
    return () => {
      unlistenVis.then((fn) => fn()).catch(() => {});
      unlistenTrayToggle.then((fn) => fn()).catch(() => {});
      unlistenQuit.then((fn) => fn()).catch(() => {});
      unlistenUpdateProgress.then((fn) => fn()).catch(() => {});
    };
  }, [flushPlaybackSnapshot]);

  const startPlaybackForTrack = useCallback(
    async (track: CloudTrack, autoplay: boolean, initialPositionMs = 0) => {
      const audio = audioRef.current;
      if (!audio) return;
      setIsBuffering(true);
      setBannerError(null);
      pendingSeekMsRef.current = initialPositionMs > 0 ? initialPositionMs : null;
      positionMsRef.current = initialPositionMs;
      setPositionMs(initialPositionMs);
      setDurationMs(track.duration_ms || 0);

      try {
        const prepared = await api.prepareTrackStream(track.id, track.mime_type);
        loadedTrackIdRef.current = track.id;
        audio.src = prepared.stream_url;
        audio.load();
        if (autoplay) {
          await audio.play().catch(() => {
            // Keep UI playing state if autoplay blocked cleanly or mock stream loaded.
            if (!api.isTauriRuntime()) setIsPlaying(true);
          });
        }
        const stats = await api.getCacheStats().catch(() => null);
        if (stats) setCacheStats(stats);
        setListeningHistory((prev) => [
          {
            id: `local_${Date.now()}_${track.id}`,
            track_id: track.id,
            played_at: new Date().toISOString(),
            completion_percent: null,
            was_skipped: false,
            source_context_type: queueRef.current.contextType,
            source_context_id: queueRef.current.contextId,
          },
          ...prev.filter((item) => item.track_id !== track.id),
        ]);
        scheduleSnapshotSync();
      } catch (err) {
        setIsBuffering(false);
        setIsPlaying(false);
        setBannerError(api.normalizeInvokeError(err));
      }
    },
    [scheduleSnapshotSync],
  );

  const playFromContext = useCallback(
    (
      list: CloudTrack[],
      index: number,
      contextType: string,
      contextId: string | null,
      discoveryOptions?: {
        discoveryTrackIds?: ReadonlySet<string>;
        mixKind?: MixKind | null;
      },
    ) => {
      const target = list[index];
      if (!target) return;
      const current = getActiveItem(queueRef.current);
      const sameContext =
        queueRef.current.contextType === contextType &&
        (queueRef.current.contextId ?? null) === (contextId ?? null);
      if (
        sameContext &&
        current?.track.id === target.id &&
        loadedTrackIdRef.current === target.id
      ) {
        setRecentContextLog(recordRecentContext(contextType, contextId));
        const audio = audioRef.current;
        if (audio) {
          if (audio.paused) {
            void audio.play().catch(() => {
              if (!api.isTauriRuntime()) setIsPlaying(true);
            });
          } else {
            audio.pause();
          }
          return;
        }
      }
      setRecentContextLog(recordRecentContext(contextType, contextId));
      const nextQueue = buildQueueFromContext(
        list,
        index,
        contextType,
        contextId,
        queueRef.current.shuffleEnabled,
        queueRef.current.repeatMode,
        Math.random,
        discoveryOptions,
      );
      queueRef.current = nextQueue;
      setQueue(nextQueue);
      void startPlaybackForTrack(target, true, 0);
    },
    [startPlaybackForTrack],
  );

  const handleTogglePlay = useCallback(() => {
    const audio = audioRef.current;
    const current = getActiveItem(queueRef.current);
    if (!audio || !current) return;
    if (loadedTrackIdRef.current !== current.track.id) {
      void startPlaybackForTrack(current.track, true, positionMsRef.current);
      return;
    }
    if (audio.paused) {
      void audio.play().catch((err) => {
        if (!api.isTauriRuntime()) {
          setIsPlaying((p) => !p);
          return;
        }
        setBannerError(api.normalizeInvokeError(err));
      });
    } else {
      audio.pause();
    }
  }, [startPlaybackForTrack]);

  const handleNext = useCallback(() => {
    const step = moveNext(queueRef.current, false);
    if (step.reachedEnd) return;
    setQueue(step.state);
    const nextItem = getActiveItem(step.state);
    if (nextItem) {
      void startPlaybackForTrack(nextItem.track, true, 0);
    }
  }, [startPlaybackForTrack]);

  const handlePrevious = useCallback(() => {
    const step = movePrevious(queueRef.current, positionMsRef.current);
    const audio = audioRef.current;
    if (step.restartCurrent) {
      if (audio) audio.currentTime = 0;
      positionMsRef.current = 0;
      setPositionMs(0);
      scheduleSnapshotSync();
      return;
    }
    setQueue(step.state);
    const prevItem = getActiveItem(step.state);
    if (prevItem) {
      void startPlaybackForTrack(prevItem.track, true, 0);
    }
  }, [scheduleSnapshotSync, startPlaybackForTrack]);

  const handleSeekMs = useCallback(
    (ms: number) => {
      const audio = audioRef.current;
      positionMsRef.current = ms;
      setPositionMs(ms);
      if (audio && Number.isFinite(audio.duration) && audio.duration > 0) {
        audio.currentTime = ms / 1000;
      } else {
        pendingSeekMsRef.current = ms;
      }
      scheduleSnapshotSync();
    },
    [scheduleSnapshotSync],
  );

  const handleToggleLike = useCallback(async (track: CloudTrack) => {
    const nextLiked = !track.is_liked;
    const likedNowIso = new Date().toISOString();
    setTracks((prev) =>
      prev.map((t) => (t.id === track.id ? { ...t, is_liked: nextLiked } : t)),
    );
    setLikedAtByTrackId((prev) => {
      const next = new Map(prev);
      if (nextLiked) next.set(track.id, likedNowIso);
      else next.delete(track.id);
      return next;
    });
    setQueue((prev) => updateTrackLikeInQueue(prev, track.id, nextLiked));
    try {
      await api.setTrackLike(track.id, nextLiked);
    } catch (err) {
      setTracks((prev) =>
        prev.map((t) =>
          t.id === track.id ? { ...t, is_liked: track.is_liked } : t,
        ),
      );
      setQueue((prev) =>
        updateTrackLikeInQueue(prev, track.id, track.is_liked),
      );
      setBannerError(api.normalizeInvokeError(err));
    }
  }, []);

  const handleLogin = useCallback(
    async (email: string, password: string) => {
      setAuthBusy(true);
      try {
        const nextSess = await api.loginWithPassword(email, password);
        setSession(nextSess);
        setBannerError(null);
        await loadLibrary();
        navigate({ kind: "home" });
      } catch (err) {
        setBannerError(api.normalizeInvokeError(err));
      } finally {
        setAuthBusy(false);
      }
    },
    [loadLibrary, navigate],
  );

  const handleLogout = useCallback(async () => {
    const audio = audioRef.current;
    if (audio) {
      audio.pause();
      audio.src = "";
    }
    loadedTrackIdRef.current = null;
    setIsPlaying(false);
    setQueue(createInitialQueueState());
    setTracks([]);
    setPlaylists([]);
    setListeningHistory([]);
    setLikedAtByTrackId(new Map());
    setWeeklyMix(null);
    setArtistExplorationMix(null);
    setMixProcedures({ weekly: null, artist_exploration: null });
    setRequestedDownloadIds(new Set());
    setPlaylistModalTrack(null);
    setEditMetaModalTrack(null);
    setReassignModalTrack(null);
    setDeleteCloudModalTrack(null);
    await api.logout();
    const sess = await api.getSessionStatus().catch(() => null);
    setSession(sess);
    setCacheStats(null);
    navigate({ kind: "home" });
  }, [navigate]);

  const handleVolumeChange = useCallback((nextVolume: number) => {
    setVolume(nextVolume);
    setMuted(nextVolume === 0);
    void api
      .savePreferences({ volume: nextVolume, muted: nextVolume === 0 })
      .catch(() => {});
  }, []);

  const handleToggleMute = useCallback(() => {
    setMuted((prev) => {
      const next = !prev;
      void api.savePreferences({ volume, muted: next }).catch(() => {});
      return next;
    });
  }, [volume]);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      const target = e.target as HTMLElement | null;
      const isEditable =
        target instanceof HTMLInputElement ||
        target instanceof HTMLTextAreaElement ||
        target?.isContentEditable;

      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        navigate({ kind: "search" });
        window.setTimeout(() => searchInputRef.current?.focus(), 0);
        return;
      }

      if (
        (e.ctrlKey || e.metaKey) &&
        e.shiftKey &&
        e.key.toLowerCase() === "q"
      ) {
        e.preventDefault();
        setQueueOpen((prev) => !prev);
        return;
      }

      if (e.altKey && e.key === "ArrowLeft") {
        e.preventDefault();
        goBack();
        return;
      }

      if (e.altKey && e.key === "ArrowRight") {
        e.preventDefault();
        goForward();
        return;
      }

      if (e.key === "Escape" && isEditable) {
        target?.blur();
        return;
      }

      if (e.code === "Space" && !isEditable) {
        e.preventDefault();
        handleTogglePlay();
      }
    };

    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [goBack, goForward, handleTogglePlay, navigate]);

  const queueContextTitle = useMemo(() => {
    if (!queue.contextType) return null;
    if (queue.contextType === "FAVORITES") return "Titres likes";
    if (queue.contextType === "LIBRARY") return "Tous les titres";
    if (queue.contextType === "HOME_RECENT") return "Accueil";
    if (queue.contextType === "RECENTLY_PLAYED") return "Écoutés récemment";
    if (queue.contextType === "SEARCH") return "Recherche";
    if (queue.contextType === "WEEKLY_MIX") return "Ta découverte de la semaine";
    if (queue.contextType === "ARTIST_EXPLORATION") return "Exploration artistes";
    if (queue.contextType === "WEEKLY_MIX_INTERLEAVED") {
      return "Découverte + Favoris";
    }
    if (queue.contextType === "ARTIST_EXPLORATION_INTERLEAVED") {
      return "Exploration + Favoris";
    }
    if (queue.contextType === "PLAYLIST" && queue.contextId) {
      return playlists.find((p) => p.id === queue.contextId)?.name ?? "Playlist";
    }
    if (queue.contextType === "ALBUM" && queue.contextId) {
      return albums.find((a) => a.key === queue.contextId)?.title ?? "Album";
    }
    if (queue.contextType === "ARTIST" && queue.contextId) {
      return artists.find((a) => a.key === queue.contextId)?.name ?? "Artiste";
    }
    return null;
  }, [queue.contextType, queue.contextId, playlists, albums, artists]);

  const openAlbumForTrack = useCallback(
    (track: CloudTrack) => {
      const key =
        track.album_id ||
        `album::${(track.album_title.trim() || "Album inconnu").toLowerCase()}::${(track.artist_name.trim() || "Artiste inconnu").toLowerCase()}`;
      navigate({
        kind: "album",
        albumKey: key,
        albumTitle: track.album_title,
        artistName: track.artist_name,
        coverUri: track.cover_uri,
      });
    },
    [navigate],
  );

  const openArtistForTrack = useCallback(
    (track: CloudTrack, credit?: ArtistCredit) => {
      const targetName = credit?.name || track.artist_name;
      const key =
        credit?.id ||
        track.artist_id ||
        `artist::${(targetName.trim() || "Artiste inconnu").toLowerCase()}`;
      navigate({
        kind: "artist",
        artistKey: key,
        artistName: targetName,
        coverUri: credit?.picture_uri ?? track.cover_uri,
      });
    },
    [navigate],
  );

  const loadMixProcedure = useCallback(async (kind: MixKind) => {
    setProcedureLoading(true);
    try {
      const proc = await api.getDiscoveryProcedure(kind);
      setMixProcedures((prev) => ({ ...prev, [kind]: proc }));
    } catch (err) {
      setBannerError(api.normalizeInvokeError(err));
    } finally {
      setProcedureLoading(false);
    }
  }, []);

  useEffect(() => {
    if (currentRoute.kind === "mix-procedure" && session?.is_authenticated) {
      void loadMixProcedure(currentRoute.mixKind);
    }
  }, [currentRoute, session?.is_authenticated, loadMixProcedure]);

  useEffect(() => {
    if (currentRoute.kind !== "mix" || !session?.is_authenticated) return;
    const mix =
      currentRoute.mixKind === "weekly" ? weeklyMix : artistExplorationMix;
    const preparing =
      mix?.status === "pending" ||
      mix?.status === "preparing" ||
      (mix?.status === "ready" && !isMixReady(mix));
    if (!preparing) return;

    const timer = window.setInterval(() => {
      if (!isVisibleRef.current) return;
      void api
        .getDiscoveryMix(currentRoute.mixKind)
        .then((data) => {
          if (currentRoute.mixKind === "weekly") setWeeklyMix(data);
          else setArtistExplorationMix(data);
        })
        .catch(() => {});
    }, 15_000);
    return () => window.clearInterval(timer);
  }, [currentRoute, session?.is_authenticated, weeklyMix, artistExplorationMix]);

  const handleRefreshSingleMix = useCallback(async (kind: MixKind) => {
    setMixLoading(true);
    try {
      const data = await api.getDiscoveryMix(kind);
      if (kind === "weekly") setWeeklyMix(data);
      else setArtistExplorationMix(data);
    } catch (err) {
      setBannerError(api.normalizeInvokeError(err));
    } finally {
      setMixLoading(false);
    }
  }, []);

  const handleRenewMix = useCallback(
    async (kind: MixKind) => {
      const current = kind === "weekly" ? weeklyMix : artistExplorationMix;
      const force = Boolean(current && current.status !== "uninitialized");
      setMixActionBusy(true);
      try {
        const historyItems = await api.getListeningHistory(50).catch(() => []);
        const profile = buildMixProfile(tracks, historyItems, kind);
        const updated = await api.registerDiscoveryMix(kind, profile, force);
        if (kind === "weekly") setWeeklyMix(updated);
        else setArtistExplorationMix(updated);
        showToast(
          updated.status === "ready"
            ? "Mix prêt"
            : "Préparation du mix lancée",
        );
      } catch (err) {
        setBannerError(api.normalizeInvokeError(err));
      } finally {
        setMixActionBusy(false);
      }
    },
    [weeklyMix, artistExplorationMix, tracks, showToast],
  );

  const handlePlayMix = useCallback(
    (kind: MixKind, startIndex = 0) => {
      const mix = kind === "weekly" ? weeklyMix : artistExplorationMix;
      if (!isMixReady(mix) || !mix) return;
      const clickedTrack = mix.tracks[startIndex];
      const playableMixEntries = mix.tracks.filter(
        (t) => t.feedback !== -1 || t.id === clickedTrack?.id,
      );
      const effectiveIndex = clickedTrack
        ? Math.max(0, playableMixEntries.findIndex((t) => t.id === clickedTrack.id))
        : 0;
      const mixCloudTracks = playableMixEntries.map((t) =>
        mixTrackToCloudTrack(t, trackById.get(t.id)),
      );
      const discoveryIds = new Set(mixCloudTracks.map((t) => t.id));
      const contextType =
        kind === "weekly" ? "WEEKLY_MIX" : "ARTIST_EXPLORATION";
      playFromContext(mixCloudTracks, effectiveIndex, contextType, kind, {
        discoveryTrackIds: discoveryIds,
        mixKind: kind,
      });
    },
    [weeklyMix, artistExplorationMix, trackById, playFromContext],
  );

  const handleInterleaveMix = useCallback(
    (kind: MixKind) => {
      const mix = kind === "weekly" ? weeklyMix : artistExplorationMix;
      if (!isMixReady(mix) || !mix) return;
      const mixCloudTracks = mix.tracks
        .filter((t) => t.feedback !== -1)
        .map((t) => mixTrackToCloudTrack(t, trackById.get(t.id)));
      const favoriteTracks = tracks.filter((t) => t.is_liked);
      const nextQueue = buildInterleavedMixQueue(
        mixCloudTracks,
        favoriteTracks,
        kind,
        queueRef.current.repeatMode,
      );
      queueRef.current = nextQueue;
      setQueue(nextQueue);
      const first = getActiveItem(nextQueue);
      if (first) {
        void startPlaybackForTrack(first.track, true, 0);
      }
    },
    [weeklyMix, artistExplorationMix, trackById, tracks, startPlaybackForTrack],
  );

  const handleDiscoveryFeedback = useCallback(
    async (kind: MixKind, trackId: string, value: number) => {
      try {
        const res = await api.setDiscoveryFeedback(kind, trackId, value);
        const patchMix = (prev: MixData | null): MixData | null =>
          prev
            ? {
                ...prev,
                tracks: prev.tracks.map((t) =>
                  t.id === trackId
                    ? {
                        ...t,
                        feedback: res.value,
                        library_visible:
                          res.value === 1 ? true : t.library_visible,
                      }
                    : t,
                ),
              }
            : prev;
        if (kind === "weekly") setWeeklyMix(patchMix);
        else setArtistExplorationMix(patchMix);

        if (res.value === 1) {
          setTracks((prev) =>
            prev.map((t) =>
              t.id === trackId ? { ...t, library_visible: true } : t,
            ),
          );
          setQueue((prev) => ({
            ...prev,
            items: prev.items.map((item) =>
              item.track.id === trackId
                ? { ...item, track: { ...item.track, library_visible: true } }
                : item,
            ),
            canonicalOrder: prev.canonicalOrder.map((item) =>
              item.track.id === trackId
                ? { ...item, track: { ...item.track, library_visible: true } }
                : item,
            ),
          }));
          showToast("Titre conservé dans votre bibliothèque");
        } else if (res.value === -1) {
          showToast("Titre exclu des prochains mix");
          const current = getActiveItem(queueRef.current);
          if (current?.track.id === trackId && current.isDiscovery) {
            handleNext();
            setQueue((prev) => removeByInternalId(prev, current.internalId));
          }
        }
      } catch (err) {
        setBannerError(api.normalizeInvokeError(err));
      }
    },
    [showToast, handleNext],
  );

  const handleRequestDownload = useCallback(
    async (summary: TrackSummary) => {
      try {
        setRequestedDownloadIds((prev) => {
          const next = new Set(prev);
          next.add(summary.id);
          return next;
        });
        await api.requestTrackDownload({
          track_id: summary.id,
          source_hint: {
            provider_name: "youtube",
            provider_track_id: "",
            title: summary.title,
            artist_name: summary.display_artist_name,
            album_title: summary.display_album_title,
            cover_uri: summary.cover_uri,
            isrc: summary.isrc ?? null,
            artists: summary.artists ?? [],
          },
        });
        showToast(`Téléchargement Cloud demandé pour « ${summary.title} »`);
      } catch (err) {
        setRequestedDownloadIds((prev) => {
          const next = new Set(prev);
          next.delete(summary.id);
          return next;
        });
        setBannerError(api.normalizeInvokeError(err));
      }
    },
    [showToast],
  );

  const handleToggleShuffle = useCallback(() => {
    setQueue((prev) => toggleShuffle(prev));
    scheduleSnapshotSync();
  }, [scheduleSnapshotSync]);

  const handleEnqueueNext = useCallback(
    (track: CloudTrack) => {
      setQueue((prev) => enqueueNext(prev, track));
      showToast(`« ${track.title} » ajouté à la file d'attente`);
    },
    [showToast],
  );

  const handleAddTrackToPlaylistConfirm = useCallback(
    async (playlistId: string, track: CloudTrack) => {
      const playlist = playlists.find((p) => p.id === playlistId);
      const nextPos = playlist
        ? playlist.items.reduce((acc, item) => Math.max(acc, item.position + 1), 0)
        : 0;
      setTrackActionBusy(true);
      try {
        const added = await api.addTrackToPlaylist(
          playlistId,
          track.id,
          nextPos,
          queue.contextType,
          queue.contextId,
        );
        setPlaylists((prev) =>
          prev.map((p) =>
            p.id === playlistId ? { ...p, items: [...p.items, added] } : p,
          ),
        );
        setPlaylistModalTrack(null);
        showToast(
          `« ${track.title} » ajouté à « ${playlist?.name ?? "Playlist"} »`,
        );
      } catch (err) {
        setBannerError(api.normalizeInvokeError(err));
      } finally {
        setTrackActionBusy(false);
      }
    },
    [playlists, queue.contextType, queue.contextId, showToast],
  );

  const handleRemoveFromPlaylist = useCallback(
    async (playlistId: string, track: CloudTrack) => {
      try {
        await api.removeTrackFromPlaylist(playlistId, track.id);
        setPlaylists((prev) =>
          prev.map((p) =>
            p.id === playlistId
              ? { ...p, items: p.items.filter((i) => i.track_id !== track.id) }
              : p,
          ),
        );
        showToast(`« ${track.title} » retiré de la playlist`);
      } catch (err) {
        setBannerError(api.normalizeInvokeError(err));
      }
    },
    [showToast],
  );

  const handleSaveTrackMetadata = useCallback(
    async (trackId: string, input: UpdateTrackMetadataInput) => {
      setTrackActionBusy(true);
      try {
        await api.updateTrackMetadata(trackId, input);
        setTracks((prev) =>
          prev.map((t) =>
            t.id === trackId
              ? {
                  ...t,
                  title: input.title,
                  artist_name: input.artist_name,
                  album_title: input.album_title,
                }
              : t,
          ),
        );
        setQueue((prev) => ({
          ...prev,
          items: prev.items.map((item) =>
            item.track.id === trackId
              ? {
                  ...item,
                  track: {
                    ...item.track,
                    title: input.title,
                    artist_name: input.artist_name,
                    album_title: input.album_title,
                  },
                }
              : item,
          ),
          canonicalOrder: prev.canonicalOrder.map((item) =>
            item.track.id === trackId
              ? {
                  ...item,
                  track: {
                    ...item.track,
                    title: input.title,
                    artist_name: input.artist_name,
                    album_title: input.album_title,
                  },
                }
              : item,
          ),
        }));
        setEditMetaModalTrack(null);
        showToast("Informations du titre mises à jour");
      } finally {
        setTrackActionBusy(false);
      }
    },
    [showToast],
  );

  const handleSelectAudioCandidate = useCallback(
    async (track: CloudTrack, candidate: YtmCandidate) => {
      setTrackActionBusy(true);
      try {
        await api.reassignTrackAudio({
          track_id: track.id,
          video_id: candidate.video_id,
          source_hint: {
            provider_name: "youtube",
            provider_track_id: candidate.video_id,
            title: track.title,
            artist_name: track.artist_name,
            album_title: track.album_title,
            cover_uri: track.cover_uri,
            isrc: track.isrc ?? null,
            artists: track.artists ?? [],
          },
          reason: "wrong_version",
        });
        setReassignModalTrack(null);
        showToast(`Nouvelle version audio en file pour « ${track.title} »`);
      } catch (err) {
        setBannerError(api.normalizeInvokeError(err));
      } finally {
        setTrackActionBusy(false);
      }
    },
    [showToast],
  );

  const handleConfirmDeleteCloudTrack = useCallback(
    async (track: CloudTrack) => {
      setTrackActionBusy(true);
      try {
        await api.deleteCloudTrack(track.id);
        setTracks((prev) => prev.filter((t) => t.id !== track.id));
        setQueue((prev) => {
          const matching = prev.items.filter((item) => item.track.id === track.id);
          let next = prev;
          for (const item of matching) {
            next = removeByInternalId(next, item.internalId);
          }
          return next;
        });
        if (loadedTrackIdRef.current === track.id) {
          if (audioRef.current) {
            audioRef.current.pause();
            audioRef.current.src = "";
          }
          loadedTrackIdRef.current = null;
          setIsPlaying(false);
        }
        setDeleteCloudModalTrack(null);
        showToast(`« ${track.title} » supprimé du Cloud`);
      } catch (err) {
        setBannerError(api.normalizeInvokeError(err));
      } finally {
        setTrackActionBusy(false);
      }
    },
    [showToast],
  );

  const trackMenuActions = useMemo<TrackMenuActions>(
    () => ({
      onAddToPlaylist: (track) => setPlaylistModalTrack(track),
      onRemoveFromPlaylist: (playlistId, track) =>
        void handleRemoveFromPlaylist(playlistId, track),
      onEditMetadata: (track) => setEditMetaModalTrack(track),
      onReassignAudio: (track) => setReassignModalTrack(track),
      onDeleteFromCloud: (track) => setDeleteCloudModalTrack(track),
      onRequestDownload: (summary) => void handleRequestDownload(summary),
    }),
    [handleRemoveFromPlaylist, handleRequestDownload],
  );

  const handleEnqueueLast = useCallback(
    (track: CloudTrack) => {
      setQueue((prev) => enqueueLast(prev, track));
      showToast(`« ${track.title} » ajouté en fin de file`);
    },
    [showToast],
  );

  const userName = session?.email ? session.email.split("@")[0] : null;

  return (
    <div className="aura-shell">
      <TitleBar
        isHomeActive={currentRoute.kind === "home"}
        isSettingsActive={currentRoute.kind === "settings"}
        canGoBack={historyIndex > 0}
        canGoForward={historyIndex < history.length - 1}
        searchQuery={searchQuery}
        userEmail={session?.email ?? null}
        searchInputRef={searchInputRef}
        onNavigateHome={() => navigate({ kind: "home" })}
        onNavigateSettings={() => navigate({ kind: "settings" })}
        onGoBack={goBack}
        onGoForward={goForward}
        onSearchChange={(val) => {
          setSearchQuery(val);
          if (currentRoute.kind !== "search") {
            navigate({ kind: "search" });
          }
        }}
        onSearchSubmit={() => {
          setSearchSubmitTick((n) => n + 1);
          if (currentRoute.kind !== "search") {
            navigate({ kind: "search" });
          }
        }}
        onSearchFocus={() => {
          if (currentRoute.kind !== "search") {
            navigate({ kind: "search" });
          }
        }}
        onClearSearch={() => {
          setSearchQuery("");
          searchInputRef.current?.focus();
        }}
      />

      <div className="aura-workspace">
        <Sidebar
          route={currentRoute}
          playlists={playlists}
          trackById={trackById}
          likedCount={likedCount}
          activeContextType={queue.contextType}
          activeContextId={queue.contextId}
          isPlaying={isPlaying}
          loading={loadingLibrary}
          onNavigate={navigate}
          onRefresh={() => void loadLibrary()}
        />

        <main className="aura-island aura-center-island">
          {toastMessage && (
            <div className="aura-toast" role="status">
              {toastMessage}
            </div>
          )}

          <ServerStatusBanner
            health={health}
            error={bannerError}
            onRetry={() => {
              void refreshHealthAndSession().then((res) => {
                if (res?.sess.is_authenticated) void loadLibrary();
              });
            }}
            onOpenSettings={() => navigate({ kind: "settings" })}
            onDismissError={() => setBannerError(null)}
          />

          {currentRoute.kind === "home" && (
            <HomeScreen
              session={session}
              tracks={libraryTracks}
              recentContexts={recentContexts}
              trackById={trackById}
              likedCount={likedCount}
              loading={loadingLibrary}
              weeklyMix={weeklyMix}
              artistExplorationMix={artistExplorationMix}
              mixLoading={mixLoading}
              activeTrackId={activeTrack?.id ?? null}
              activeContextType={queue.contextType}
              activeContextId={queue.contextId}
              isPlaying={isPlaying}
              menuActions={trackMenuActions}
              onNavigate={navigate}
              onPlayContext={playFromContext}
              onPlayMix={(kind) => handlePlayMix(kind)}
              onEnqueueNext={handleEnqueueNext}
              onToggleLike={(t) => void handleToggleLike(t)}
              onOpenSettings={() => navigate({ kind: "settings" })}
              onLogin={handleLogin}
              authBusy={authBusy}
            />
          )}

          {(currentRoute.kind === "library" ||
            currentRoute.kind === "playlist" ||
            currentRoute.kind === "album" ||
            currentRoute.kind === "artist") && (
            <LibraryScreen
              route={currentRoute}
              tracks={libraryTracks}
              playlists={playlists}
              albums={albums}
              trackById={trackById}
              userEmail={userName ?? session?.email ?? null}
              loading={loadingLibrary}
              activeTrackId={activeTrack?.id ?? null}
              activeContextType={queue.contextType}
              activeContextId={queue.contextId}
              isPlaying={isPlaying}
              shuffleEnabled={queue.shuffleEnabled}
              requestedDownloadIds={requestedDownloadIds}
              menuActions={trackMenuActions}
              onRefresh={() => void loadLibrary()}
              onPlayContext={playFromContext}
              onTogglePlay={handleTogglePlay}
              onToggleShuffle={handleToggleShuffle}
              onEnqueueNext={handleEnqueueNext}
              onEnqueueLast={handleEnqueueLast}
              onToggleLike={(t) => void handleToggleLike(t)}
              onRequestDownload={(s) => void handleRequestDownload(s)}
              onNavigate={navigate}
            />
          )}

          {currentRoute.kind === "mix" && (
            <MixScreen
              mixKind={currentRoute.mixKind}
              mix={
                currentRoute.mixKind === "weekly"
                  ? weeklyMix
                  : artistExplorationMix
              }
              loading={mixLoading}
              actionBusy={mixActionBusy}
              trackById={trackById}
              activeTrackId={activeTrack?.id ?? null}
              activeContextType={queue.contextType}
              activeContextId={queue.contextId}
              isPlaying={isPlaying}
              menuActions={trackMenuActions}
              onRefreshState={() =>
                void handleRefreshSingleMix(currentRoute.mixKind)
              }
              onRenewMix={() => void handleRenewMix(currentRoute.mixKind)}
              onPlayMix={(idx) => handlePlayMix(currentRoute.mixKind, idx)}
              onTogglePlay={handleTogglePlay}
              onInterleaveMix={() => handleInterleaveMix(currentRoute.mixKind)}
              onOpenProcedure={() =>
                navigate({
                  kind: "mix-procedure",
                  mixKind: currentRoute.mixKind,
                })
              }
              onSetFeedback={(trackId, value) =>
                void handleDiscoveryFeedback(currentRoute.mixKind, trackId, value)
              }
              onEnqueueNext={handleEnqueueNext}
              onToggleLike={(t) => void handleToggleLike(t)}
              onNavigate={navigate}
            />
          )}

          {currentRoute.kind === "mix-procedure" && (
            <MixProcedureScreen
              mixKind={currentRoute.mixKind}
              mix={
                currentRoute.mixKind === "weekly"
                  ? weeklyMix
                  : artistExplorationMix
              }
              procedure={mixProcedures[currentRoute.mixKind]}
              loading={procedureLoading}
              onRefresh={() => void loadMixProcedure(currentRoute.mixKind)}
              onBackToMix={() =>
                navigate({ kind: "mix", mixKind: currentRoute.mixKind })
              }
            />
          )}

          {currentRoute.kind === "favorites" && (
            <FavoritesScreen
              tracks={tracks}
              likedAtByTrackId={likedAtByTrackId}
              userEmail={userName ?? session?.email ?? null}
              activeTrackId={activeTrack?.id ?? null}
              activeContextType={queue.contextType}
              activeContextId={queue.contextId}
              isPlaying={isPlaying}
              shuffleEnabled={queue.shuffleEnabled}
              menuActions={trackMenuActions}
              onPlayContext={playFromContext}
              onTogglePlay={handleTogglePlay}
              onToggleShuffle={handleToggleShuffle}
              onEnqueueNext={handleEnqueueNext}
              onEnqueueLast={handleEnqueueLast}
              onToggleLike={(t) => void handleToggleLike(t)}
              onNavigate={navigate}
            />
          )}

          {currentRoute.kind === "search" && (
            <SearchScreen
              query={searchQuery}
              searchSubmitTick={searchSubmitTick}
              cloudTracks={libraryTracks}
              albums={albums}
              artists={artists}
              activeTrackId={activeTrack?.id ?? null}
              isPlaying={isPlaying}
              requestedDownloadIds={requestedDownloadIds}
              menuActions={trackMenuActions}
              onQueryChange={(val) => setSearchQuery(val)}
              onSearch={async (q) => {
                try {
                  setBannerError(null);
                  return await api.searchOnline(q);
                } catch (err) {
                  setBannerError(api.normalizeInvokeError(err));
                  return null;
                }
              }}
              onPlayContext={playFromContext}
              onEnqueueNext={handleEnqueueNext}
              onToggleLike={(t) => void handleToggleLike(t)}
              onRequestDownload={(s) => void handleRequestDownload(s)}
              onNavigate={navigate}
            />
          )}

          {currentRoute.kind === "settings" && (
            <SettingsScreen
              config={config}
              session={session}
              health={health}
              cacheStats={cacheStats}
              authBusy={authBusy}
              syncingLibrary={loadingLibrary}
              updateState={updateState}
              onRefreshLibrary={() => loadLibrary()}
              onCheckHealth={async () => {
                const h = await api.checkServerHealth().catch(() => null);
                if (h) setHealth(h);
              }}
              onLogin={handleLogin}
              onLogout={handleLogout}
              onClearCache={async () => {
                await api
                  .clearStreamCache()
                  .catch((e) => setBannerError(api.normalizeInvokeError(e)));
                const stats = await api.getCacheStats().catch(() => null);
                if (stats) setCacheStats(stats);
                showToast("Cache audio vidé");
              }}
              onCheckUpdate={() => checkUpdates(true)}
              onOpenUpdateModal={() => {
                setUpdateInstallError(null);
                setUpdateModalOpen(true);
              }}
              onUploadYoutubeCookies={async (cookiesText) => {
                await api.uploadYoutubeCookies(cookiesText);
                showToast("Session YouTube mise à jour");
              }}
            />
          )}
        </main>

        {queueOpen && (
          <QueuePanel
            queue={queue}
            contextTitle={queueContextTitle}
            onClose={() => setQueueOpen(false)}
            onJump={(internalId) => {
              const nextQ = jumpToInternalId(queueRef.current, internalId);
              setQueue(nextQ);
              const item = getActiveItem(nextQ);
              if (item) void startPlaybackForTrack(item.track, true, 0);
            }}
            onMove={(src, dst) =>
              setQueue((prev) => moveQueueItemByInternalId(prev, src, dst))
            }
            onRemove={(internalId) => {
              const nextQ = removeByInternalId(queueRef.current, internalId);
              setQueue(nextQ);
              const nextActive = getActiveItem(nextQ);
              if (!nextActive) {
                if (audioRef.current) {
                  audioRef.current.pause();
                  audioRef.current.src = "";
                }
                loadedTrackIdRef.current = null;
                setIsPlaying(false);
              } else if (loadedTrackIdRef.current !== nextActive.track.id) {
                void startPlaybackForTrack(nextActive.track, isPlaying, 0);
              }
            }}
          />
        )}
      </div>

      <PlayerBar
        track={activeTrack}
        isDiscoveryItem={Boolean(activeItem?.isDiscovery)}
        discoveryMixKind={activeItem?.mixKind ?? null}
        discoveryFeedback={
          activeItem?.isDiscovery && activeItem.mixKind && activeTrack
            ? (
                (activeItem.mixKind === "weekly"
                  ? weeklyMix
                  : artistExplorationMix
                )?.tracks.find((t) => t.id === activeTrack.id)?.feedback ?? 0
              )
            : 0
        }
        isPlaying={isPlaying}
        isBuffering={isBuffering}
        positionMs={positionMs}
        durationMs={durationMs}
        shuffleEnabled={queue.shuffleEnabled}
        repeatMode={queue.repeatMode}
        queueOpen={queueOpen}
        volume={volume}
        muted={muted}
        onTogglePlay={handleTogglePlay}
        onPrevious={handlePrevious}
        onNext={handleNext}
        onSeekMs={handleSeekMs}
        onToggleShuffle={handleToggleShuffle}
        onCycleRepeat={() => {
          setQueue((prev) => cycleRepeatMode(prev));
          scheduleSnapshotSync();
        }}
        onToggleQueue={() => setQueueOpen((prev) => !prev)}
        onToggleLike={(t) => void handleToggleLike(t)}
        onDiscoveryFeedback={(kind, trackId, value) =>
          void handleDiscoveryFeedback(kind, trackId, value)
        }
        onVolumeChange={handleVolumeChange}
        onToggleMute={handleToggleMute}
        onOpenAlbum={openAlbumForTrack}
        onOpenArtist={openArtistForTrack}
      />

      <UpdateModal
        open={updateModalOpen}
        checkResult={updateState.checkResult}
        downloading={updateDownloading}
        progress={updateProgress}
        errorMessage={updateInstallError}
        onStartInstall={() => void handleStartUpdateInstall()}
        onDismiss={() => setUpdateModalOpen(false)}
      />

      <AddToPlaylistModal
        track={playlistModalTrack}
        playlists={playlists}
        busy={trackActionBusy}
        onAdd={handleAddTrackToPlaylistConfirm}
        onClose={() => setPlaylistModalTrack(null)}
      />

      <EditTrackMetadataModal
        track={editMetaModalTrack}
        busy={trackActionBusy}
        onSave={handleSaveTrackMetadata}
        onClose={() => setEditMetaModalTrack(null)}
      />

      <ReassignAudioModal
        track={reassignModalTrack}
        busy={trackActionBusy}
        onSelectCandidate={handleSelectAudioCandidate}
        onClose={() => setReassignModalTrack(null)}
      />

      <DeleteCloudTrackModal
        track={deleteCloudModalTrack}
        busy={trackActionBusy}
        onConfirm={handleConfirmDeleteCloudTrack}
        onClose={() => setDeleteCloudModalTrack(null)}
      />
    </div>
  );
}
