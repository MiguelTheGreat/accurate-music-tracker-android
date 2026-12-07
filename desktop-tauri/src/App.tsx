import React, { useCallback, useEffect, useRef, useState } from "react";
import {
  argbToCssHex,
  getPreferences,
  getRecentAlbums,
  getRecentListens,
  getStats,
  getSyncStatus,
  getTodaySummary,
  getTrackingSnapshot,
  hexToRgbTuple,
  onLibraryUpdated,
  onSyncStatusChanged,
  onTrackingStateChanged,
  updatePreferences,
  type AlbumSummary,
  type DesktopPreferences,
  type RecentListenItem,
  type StatsPayload,
  type SummaryStats,
  type SyncStatusPayload,
  type Timeframe,
  type TrackingSnapshot,
} from "./api/tauri";
import { NavigationRail, type NavTab } from "./components/NavigationRail";
import { TitleBar } from "./components/TitleBar";
import { HomeScreen } from "./screens/HomeScreen";
import { SettingsScreen } from "./screens/SettingsScreen";
import { StatsScreen } from "./screens/StatsScreen";
import { SyncScreen } from "./screens/SyncScreen";

const DEFAULT_PREFS: DesktopPreferences = {
  deviceId: "",
  deviceName: "Collecto PC",
  sharedSecretBase64Url: "",
  themeMode: "DARK",
  accentHex: 0xff0a84ff,
  allowedApps: [],
  browserTrackingEnabled: false,
  startOnWindowsBoot: true,
  minimizeToTray: true,
  miniWidgetEnabled: false,
  miniWidgetX: 0,
  miniWidgetY: 0,
  syncPort: 8765,
};

const DEFAULT_SNAPSHOT: TrackingSnapshot = {
  title: null,
  artist: null,
  album: null,
  status: "IDLE",
  positionMs: 0,
  durationMs: 0,
  sourceApp: null,
  sourceAppName: null,
  artworkBase64: null,
  isPausedByUser: false,
  bridgeStatus: "Initializing local tracker…",
  remotePresence: null,
  suggestedApps: [],
  detectedSessions: [],
};

const DEFAULT_SUMMARY: SummaryStats = {
  totalListenMs: 0,
  totalPlays: 0,
  skippedCount: 0,
  skipRate: 0,
};

const DEFAULT_STATS: StatsPayload = {
  summary: DEFAULT_SUMMARY,
  hourlyRhythm: Array.from({ length: 24 }, () => 0),
  topTracks: [],
  topArtists: [],
  topAlbums: [],
  topGenres: [],
};

const DEFAULT_SYNC: SyncStatusPayload = {
  isRunning: false,
  localIp: "127.0.0.1",
  boundPort: 8765,
  qrUri: "collecto1://sync",
  pasteableCode: "COLLECTO-CODE1:INITIALIZING",
  statusMessage: "Starting LAN Sync…",
  peers: [],
};

export const App: React.FC = () => {
  const [activeTab, setActiveTab] = useState<NavTab>("home");
  const [prefs, setPrefs] = useState<DesktopPreferences>(DEFAULT_PREFS);
  const [snapshot, setSnapshot] = useState<TrackingSnapshot>(DEFAULT_SNAPSHOT);
  const [todaySummary, setTodaySummary] = useState<SummaryStats>(DEFAULT_SUMMARY);
  const [recentAlbums, setRecentAlbums] = useState<AlbumSummary[]>([]);
  const [recentListens, setRecentListens] = useState<RecentListenItem[]>([]);
  const [timeframe, setTimeframe] = useState<Timeframe>("SEVEN_DAYS");
  const [stats, setStats] = useState<StatsPayload>(DEFAULT_STATS);
  const [syncStatus, setSyncStatus] = useState<SyncStatusPayload>(DEFAULT_SYNC);

  const timeframeRef = useRef<Timeframe>(timeframe);
  timeframeRef.current = timeframe;

  const refreshLibraryData = useCallback(async (tf?: Timeframe) => {
    const activeTf = tf ?? timeframeRef.current;
    const [summaryRes, albumsRes, listensRes, statsRes] = await Promise.allSettled([
      getTodaySummary(),
      getRecentAlbums(10),
      getRecentListens(30),
      getStats(activeTf),
    ]);
    if (summaryRes.status === "fulfilled") setTodaySummary(summaryRes.value);
    if (albumsRes.status === "fulfilled") setRecentAlbums(albumsRes.value);
    if (listensRes.status === "fulfilled") setRecentListens(listensRes.value);
    if (statsRes.status === "fulfilled") setStats(statsRes.value);
  }, []);

  const refreshAll = useCallback(async () => {
    const [prefsRes, snapRes, syncRes] = await Promise.allSettled([
      getPreferences(),
      getTrackingSnapshot(),
      getSyncStatus(),
    ]);
    if (prefsRes.status === "fulfilled") setPrefs(prefsRes.value);
    if (snapRes.status === "fulfilled") setSnapshot(snapRes.value);
    if (syncRes.status === "fulfilled") setSyncStatus(syncRes.value);
    await refreshLibraryData();
  }, [refreshLibraryData]);

  // Feature #18: Offline-First Immediate Local History Load on mount
  useEffect(() => {
    void refreshAll();
  }, [refreshAll]);

  // Subscribe to Tauri backend events
  useEffect(() => {
    let active = true;
    const unlisteners: (() => void)[] = [];

    Promise.all([
      onTrackingStateChanged((next) => {
        if (active) setSnapshot(next);
      }),
      onSyncStatusChanged((next) => {
        if (active) setSyncStatus(next);
      }),
      onLibraryUpdated(() => {
        if (active) void refreshLibraryData();
      }),
    ])
      .then((fns) => {
        if (!active) {
          fns.forEach((fn) => fn());
        } else {
          unlisteners.push(...fns);
        }
      })
      .catch(() => {});

    return () => {
      active = false;
      unlisteners.forEach((fn) => fn());
    };
  }, [refreshLibraryData]);

  // Apply theme & accent tokens to documentElement with zero-lag transition suppression
  useEffect(() => {
    const root = document.documentElement;
    const accentHex = argbToCssHex(prefs.accentHex);
    const rgbTuple = hexToRgbTuple(accentHex);
    const [r, g, b] = rgbTuple.split(",").map((n) => Number(n.trim()) || 0);
    // Relative luminance (sRGB) for auto-contrast ink on bright accents
    const luminance = (0.299 * r + 0.587 * g + 0.114 * b) / 255;
    const accentInk = luminance > 0.62 ? "#090C14" : "#FFFFFF";

    let rafId: number | null = null;
    const applyWithZeroLag = (fn: () => void) => {
      if (rafId !== null) {
        cancelAnimationFrame(rafId);
        rafId = null;
      }
      root.classList.add("theme-switching");
      fn();
      void root.offsetHeight;
      rafId = requestAnimationFrame(() => {
        root.classList.remove("theme-switching");
        rafId = null;
      });
    };

    const applyTheme = () => {
      applyWithZeroLag(() => {
        root.style.setProperty("--accent", accentHex);
        root.style.setProperty("--accent-rgb", rgbTuple);
        root.style.setProperty("--accent-ink", accentInk);
        if (prefs.themeMode === "SYSTEM") {
          const prefersDark = window.matchMedia("(prefers-color-scheme: dark)").matches;
          root.setAttribute("data-theme", prefersDark ? "dark" : "light");
        } else {
          root.setAttribute("data-theme", prefs.themeMode.toLowerCase());
        }
      });
    };

    applyTheme();
    if (prefs.themeMode === "SYSTEM") {
      const mq = window.matchMedia("(prefers-color-scheme: dark)");
      mq.addEventListener("change", applyTheme);
      return () => {
        mq.removeEventListener("change", applyTheme);
        if (rafId !== null) cancelAnimationFrame(rafId);
        root.classList.remove("theme-switching");
      };
    }
    return () => {
      if (rafId !== null) cancelAnimationFrame(rafId);
      root.classList.remove("theme-switching");
    };
  }, [prefs.themeMode, prefs.accentHex]);

  const handleChangeTimeframe = useCallback(async (nextTf: Timeframe) => {
    setTimeframe(nextTf);
    try {
      const nextStats = await getStats(nextTf);
      setStats(nextStats);
    } catch {
      // Keep previous stats on transient error
    }
  }, []);

  const handleUpdatePrefs = useCallback(async (next: DesktopPreferences) => {
    setPrefs(next);
    try {
      await updatePreferences(next);
    } catch {
      // Revert on failure
      const current = await getPreferences().catch(() => null);
      if (current) setPrefs(current);
    }
  }, []);

  const handlePointerMove = useCallback((e: React.PointerEvent<HTMLElement>) => {
    const rect = e.currentTarget.getBoundingClientRect();
    e.currentTarget.style.setProperty("--lg-x", `${e.clientX - rect.left}px`);
    e.currentTarget.style.setProperty("--lg-y", `${e.clientY - rect.top}px`);
  }, []);

  return (
    <div className="app-shell">
      <div className="ambient-aura-canvas" aria-hidden="true" />
      <TitleBar trackingStatus={snapshot.status} />

      <div className="workspace-body">
        <NavigationRail activeTab={activeTab} onSelect={setActiveTab} />

        <main className="main-content">
          {activeTab === "home" && (
            <HomeScreen
              snapshot={snapshot}
              todaySummary={todaySummary}
              recentAlbums={recentAlbums}
              recentListens={recentListens}
              onPointerMove={handlePointerMove}
              onRefresh={refreshAll}
            />
          )}

          {activeTab === "stats" && (
            <StatsScreen
              timeframe={timeframe}
              stats={stats}
              onChangeTimeframe={(tf) => void handleChangeTimeframe(tf)}
            />
          )}

          {activeTab === "sync" && (
            <SyncScreen
              syncStatus={syncStatus}
              onRefreshSync={() => {
                getSyncStatus().then(setSyncStatus).catch(() => {});
                void refreshLibraryData();
              }}
            />
          )}

          {activeTab === "settings" && (
            <SettingsScreen
              prefs={prefs}
              detectedSessions={snapshot.detectedSessions}
              onUpdatePrefs={handleUpdatePrefs}
              onRefreshAll={() => void refreshAll()}
            />
          )}
        </main>
      </div>
    </div>
  );
};

export default App;
