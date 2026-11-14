import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { listen } from "@tauri-apps/api/event";
import * as api from "./api/tauriBridge";
import { FavoritesScreen } from "./components/FavoritesScreen";
import { HomeScreen } from "./components/HomeScreen";
import { LibraryScreen } from "./components/LibraryScreen";
import { PlayerBar } from "./components/PlayerBar";
import { QueuePanel } from "./components/QueuePanel";
import { SearchScreen } from "./components/SearchScreen";
import { ServerStatusBanner } from "./components/ServerStatusBanner";
import { SettingsScreen } from "./components/SettingsScreen";
import { Sidebar } from "./components/Sidebar";
import { TitleBar } from "./components/TitleBar";
import {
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
  AppConfigInput,
  AuraUiError,
  CacheStats,
  CloudTrack,
  DesktopNavTab,
  HealthStatus,
  Playlist,
  PublicAppConfig,
  RepeatMode,
  SessionStatus,
} from "./types";

const SNAPSHOT_DEBOUNCE_MS = 1500;

export function App() {
  const [activeTab, setActiveTab] = useState<DesktopNavTab>("home");
  const [config, setConfig] = useState<PublicAppConfig | null>(null);
  const [session, setSession] = useState<SessionStatus | null>(null);
  const [health, setHealth] = useState<HealthStatus | null>(null);
  const [tracks, setTracks] = useState<CloudTrack[]>([]);
  const [playlists, setPlaylists] = useState<Playlist[]>([]);
  const [cacheStats, setCacheStats] = useState<CacheStats | null>(null);
  const [loadingLibrary, setLoadingLibrary] = useState(false);
  const [authBusy, setAuthBusy] = useState(false);
  const [bannerError, setBannerError] = useState<AuraUiError | null>(null);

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
  const queueRef = useRef(queue);
  queueRef.current = queue;

  const activeItem = useMemo(() => getActiveItem(queue), [queue]);
  const activeTrack = activeItem?.track ?? null;

  const flushPlaybackSnapshot = useCallback(async () => {
    const sess = session;
    if (!sess?.is_authenticated) return;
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

  const loadLibrary = useCallback(async () => {
    setLoadingLibrary(true);
    try {
      const [boot, stats] = await Promise.all([
        api.bootstrapLibrary(),
        api.getCacheStats(),
      ]);
      setTracks(boot.tracks);
      setPlaylists(boot.playlists);
      setCacheStats(stats);
      setVolume(boot.preferences.volume);
      setMuted(boot.preferences.muted);
      setBannerError(null);

      if (boot.snapshot?.current_track_id && !queueRef.current.currentInternalId) {
        const idx = boot.tracks.findIndex(
          (t) => t.id === boot.snapshot?.current_track_id,
        );
        if (idx >= 0) {
          const repeat: RepeatMode =
            boot.snapshot.repeat_mode === "ALL" || boot.snapshot.repeat_mode === "ONE"
              ? boot.snapshot.repeat_mode
              : "NONE";
          pendingSeekMsRef.current = boot.snapshot.position_ms || 0;
          positionMsRef.current = boot.snapshot.position_ms || 0;
          setPositionMs(boot.snapshot.position_ms || 0);
          setQueue(
            buildQueueFromContext(
              boot.tracks,
              idx,
              boot.snapshot.playback_context_type || "LIBRARY",
              boot.snapshot.playback_context_id ?? null,
              boot.snapshot.shuffle_enabled,
              repeat,
            ),
          );
        }
      }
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

  useEffect(() => {
    let cancelled = false;
    (async () => {
      const init = await refreshHealthAndSession();
      if (!cancelled && init?.sess.is_authenticated) {
        await loadLibrary();
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [refreshHealthAndSession, loadLibrary]);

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
      const dur = Number.isFinite(audio.duration) ? Math.round(audio.duration * 1000) : 0;
      setDurationMs(dur);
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
          "Lecture audio interrompue. Verifiez l'etat du serveur ou reessayez ce morceau.",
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
    return () => {
      unlistenVis.then((fn) => fn()).catch(() => {});
      unlistenTrayToggle.then((fn) => fn()).catch(() => {});
      unlistenQuit.then((fn) => fn()).catch(() => {});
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
          await audio.play();
        }
        const stats = await api.getCacheStats().catch(() => null);
        if (stats) setCacheStats(stats);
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
    ) => {
      const target = list[index];
      if (!target) return;
      const current = getActiveItem(queueRef.current);
      if (current?.track.id === target.id && loadedTrackIdRef.current === target.id) {
        const audio = audioRef.current;
        if (audio) {
          if (audio.paused) {
            void audio.play().catch(() => {});
          } else {
            audio.pause();
          }
          return;
        }
      }
      const nextQueue = buildQueueFromContext(
        list,
        index,
        contextType,
        contextId,
        queueRef.current.shuffleEnabled,
        queueRef.current.repeatMode,
      );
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
    setTracks((prev) =>
      prev.map((t) => (t.id === track.id ? { ...t, is_liked: nextLiked } : t)),
    );
    setQueue((prev) => updateTrackLikeInQueue(prev, track.id, nextLiked));
    try {
      await api.setTrackLike(track.id, nextLiked);
    } catch (err) {
      setTracks((prev) =>
        prev.map((t) => (t.id === track.id ? { ...t, is_liked: track.is_liked } : t)),
      );
      setQueue((prev) => updateTrackLikeInQueue(prev, track.id, track.is_liked));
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
        setActiveTab("library");
      } catch (err) {
        setBannerError(api.normalizeInvokeError(err));
      } finally {
        setAuthBusy(false);
      }
    },
    [loadLibrary],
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
    await api.logout();
    const sess = await api.getSessionStatus().catch(() => null);
    setSession(sess);
    setCacheStats(null);
    setActiveTab("home");
  }, []);

  const handleSaveConfig = useCallback(
    async (input: AppConfigInput) => {
      try {
        const saved = await api.saveAppConfig(input);
        setConfig(saved);
        const h = await api.checkServerHealth();
        setHealth(h);
        setBannerError(null);
      } catch (err) {
        setBannerError(api.normalizeInvokeError(err));
      }
    },
    [],
  );

  const handleVolumeChange = useCallback((nextVolume: number) => {
    setVolume(nextVolume);
    setMuted(nextVolume === 0);
    void api.savePreferences({ volume: nextVolume, muted: nextVolume === 0 }).catch(() => {});
  }, []);

  const handleToggleMute = useCallback(() => {
    setMuted((prev) => {
      const next = !prev;
      void api.savePreferences({ volume, muted: next }).catch(() => {});
      return next;
    });
  }, [volume]);

  const likedCount = useMemo(
    () => tracks.filter((t) => t.is_liked).length,
    [tracks],
  );

  return (
    <div className="aura-shell">
      <TitleBar health={health} isAuthenticated={Boolean(session?.is_authenticated)} />

      <div className="aura-main-row">
        <Sidebar
          activeTab={activeTab}
          onSelectTab={setActiveTab}
          session={session}
          trackCount={tracks.length}
          favoriteCount={likedCount}
          onLogout={() => void handleLogout()}
        />

        <main className="aura-center">
          <ServerStatusBanner
            health={health}
            error={bannerError}
            onRetry={() => {
              void refreshHealthAndSession().then((res) => {
                if (res?.sess.is_authenticated) void loadLibrary();
              });
            }}
            onOpenSettings={() => setActiveTab("settings")}
            onDismissError={() => setBannerError(null)}
          />

          <div className="aura-content-scroll">
            {activeTab === "home" && (
              <HomeScreen
                session={session}
                tracks={tracks}
                playlists={playlists}
                likedCount={likedCount}
                loading={loadingLibrary}
                activeTrackId={activeTrack?.id ?? null}
                isPlaying={isPlaying}
                onRefresh={() => void loadLibrary()}
                onPlayContext={playFromContext}
                onEnqueueNext={(t) => setQueue((prev) => enqueueNext(prev, t))}
                onEnqueueLast={(t) => setQueue((prev) => enqueueLast(prev, t))}
                onToggleLike={(t) => void handleToggleLike(t)}
                onOpenSettings={() => setActiveTab("settings")}
                onLogin={handleLogin}
                authBusy={authBusy}
              />
            )}

            {activeTab === "library" && (
              <LibraryScreen
                tracks={tracks}
                playlists={playlists}
                loading={loadingLibrary}
                activeTrackId={activeTrack?.id ?? null}
                isPlaying={isPlaying}
                onRefresh={() => void loadLibrary()}
                onPlayContext={playFromContext}
                onEnqueueNext={(t) => setQueue((prev) => enqueueNext(prev, t))}
                onEnqueueLast={(t) => setQueue((prev) => enqueueLast(prev, t))}
                onToggleLike={(t) => void handleToggleLike(t)}
              />
            )}

            {activeTab === "search" && (
              <SearchScreen
                cloudTracks={tracks}
                onSearch={async (q) => {
                  try {
                    setBannerError(null);
                    return await api.searchOnline(q);
                  } catch (err) {
                    setBannerError(api.normalizeInvokeError(err));
                    return null;
                  }
                }}
                onPlayTrack={(t) => playFromContext([t], 0, "SEARCH", null)}
              />
            )}

            {activeTab === "favorites" && (
              <FavoritesScreen
                tracks={tracks}
                activeTrackId={activeTrack?.id ?? null}
                isPlaying={isPlaying}
                onPlayContext={playFromContext}
                onEnqueueNext={(t) => setQueue((prev) => enqueueNext(prev, t))}
                onEnqueueLast={(t) => setQueue((prev) => enqueueLast(prev, t))}
                onToggleLike={(t) => void handleToggleLike(t)}
              />
            )}

            {activeTab === "settings" && (
              <SettingsScreen
                config={config}
                session={session}
                health={health}
                cacheStats={cacheStats}
                authBusy={authBusy}
                onSaveConfig={handleSaveConfig}
                onCheckHealth={async () => {
                  const h = await api.checkServerHealth().catch(() => null);
                  if (h) setHealth(h);
                }}
                onLogin={handleLogin}
                onLogout={handleLogout}
                onClearCache={async () => {
                  await api.clearStreamCache().catch((e) =>
                    setBannerError(api.normalizeInvokeError(e)),
                  );
                  const stats = await api.getCacheStats().catch(() => null);
                  if (stats) setCacheStats(stats);
                }}
              />
            )}
          </div>
        </main>

        <QueuePanel
          queue={queue}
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
      </div>

      <PlayerBar
        track={activeTrack}
        isPlaying={isPlaying}
        isBuffering={isBuffering}
        positionMs={positionMs}
        durationMs={durationMs}
        shuffleEnabled={queue.shuffleEnabled}
        repeatMode={queue.repeatMode}
        volume={volume}
        muted={muted}
        onTogglePlay={handleTogglePlay}
        onPrevious={handlePrevious}
        onNext={handleNext}
        onSeekMs={handleSeekMs}
        onToggleShuffle={() => {
          setQueue((prev) => toggleShuffle(prev));
          scheduleSnapshotSync();
        }}
        onCycleRepeat={() => {
          setQueue((prev) => cycleRepeatMode(prev));
          scheduleSnapshotSync();
        }}
        onToggleLike={(t) => void handleToggleLike(t)}
        onVolumeChange={handleVolumeChange}
        onToggleMute={handleToggleMute}
      />
    </div>
  );
}
