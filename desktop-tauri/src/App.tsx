import React, { useCallback, useEffect, useRef, useState } from "react";
import {
  getDayListens,
  getEntityDrilldown,
  getPreferences,
  getRecentAlbums,
  getRecentListens,
  getStats,
  getSyncStatus,
  getTodaySummary,
  getTrackingSnapshot,
  normalizeArtworkSrc,
  onLibraryUpdated,
  onPreferencesUpdated,
  onSyncStatusChanged,
  onTrackingStateChanged,
  setAllowedBrowserSites,
  syncNow,
  updatePreferences,
  type AlbumSummary,
  type DesktopPreferences,
  type EntityDrilldown,
  type EntityType,
  type RecentListenItem,
  type StatsPayload,
  type SummaryStats,
  type SyncStatusPayload,
  type Timeframe,
  type TrackingSnapshot,
} from "./api/tauri";
import {
  applyChromaticTheme,
  extractPaletteFromArtwork,
  type ExtractedPalette,
} from "./theme/paletteEngine";
import { type NavTab } from "./components/NavigationRail";
import { TitleBar } from "./components/TitleBar";
import { FloatingMiniDeck } from "./components/FloatingMiniDeck";
import {
  ContextualInspector,
  type InspectorDayPayload,
} from "./components/ContextualInspector";
import { CommandPalette } from "./components/CommandPalette";
import { AmbientStageOverlay } from "./components/AmbientStageOverlay";
import { BrowserSitePickerModal } from "./components/BrowserSitePickerModal";
import { ShareCardModal } from "./components/ShareCardModal";
import { HomeScreen } from "./screens/HomeScreen";
import { ArchiveScreen } from "./screens/ArchiveScreen";
import { StatsScreen } from "./screens/StatsScreen";
import { SyncScreen } from "./screens/SyncScreen";
import { SettingsScreen } from "./screens/SettingsScreen";

const DEFAULT_PREFS: DesktopPreferences = {
  deviceId: "",
  deviceName: "Collecto PC",
  sharedSecretBase64Url: "",
  themeMode: "DARK",
  accentHex: 0xffc882ff,
  allowedApps: [],
  browserTrackingEnabled: false,
  startOnWindowsBoot: true,
  minimizeToTray: true,
  miniWidgetEnabled: false,
  miniWidgetX: 0,
  miniWidgetY: 0,
  syncPort: 8765,
  surfaceSkin: "SILK",
  paletteId: "velvet-plum",
  artworkAuraEnabled: true,
  customHue: null,
  typographyStyle: "EDITORIAL",
  cornerStyle: "SOFT",
  motionLevel: "EXPRESSIVE",
  stageStyle: "GALLERY",
  miniPlayerMode: "PILL",
  miniPlayerOpacity: 96,
  homeShelfOrder: ["summary", "albums", "recent"],
  hiddenHomeSections: [],
  allowedBrowserSites: ["music.youtube.com", "open.spotify.com", "soundcloud.com"],
  blockedBrowserSites: [],
  browserSiteOnboardingSeen: false,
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
  streak: { currentDays: 0, longestDays: 0, activeToday: false },
  summaryDelta: { listenMsDeltaPct: 0, playsDeltaPct: 0, skipRateDeltaPct: 0 },
  peakHour: null,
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
  const [extractedAura, setExtractedAura] = useState<ExtractedPalette | null>(null);
  const [livePositionMs, setLivePositionMs] = useState<number>(0);

  useEffect(() => {
    const basePos = Math.max(0, snapshot.positionMs);
    const durMs = Math.max(0, snapshot.durationMs);
    setLivePositionMs(durMs > 0 ? Math.min(basePos, durMs) : basePos);

    if (snapshot.status !== "PLAYING" && snapshot.status !== "DETECTING") {
      return;
    }

    const anchorWallMs = Date.now();
    const id = window.setInterval(() => {
      const elapsed = Math.max(0, Date.now() - anchorWallMs);
      const next = basePos + elapsed;
      setLivePositionMs(durMs > 0 ? Math.min(next, durMs) : next);
    }, 250);
    return () => window.clearInterval(id);
  }, [snapshot.positionMs, snapshot.durationMs, snapshot.title, snapshot.artist, snapshot.status]);

  // Overlays & Modals
  const [commandPaletteOpen, setCommandPaletteOpen] = useState(false);
  const [ambientStageOpen, setAmbientStageOpen] = useState(false);
  const [sitePickerOpen, setSitePickerOpen] = useState(false);
  const [shareCardOpen, setShareCardOpen] = useState(false);
  const [shareSpotlight, setShareSpotlight] = useState<EntityDrilldown | null>(null);

  // Contextual Inspector state
  const [inspectorOpen, setInspectorOpen] = useState(false);
  const [inspectorLoading, setInspectorLoading] = useState(false);
  const [inspectorDrilldown, setInspectorDrilldown] = useState<EntityDrilldown | null>(null);
  const [inspectorDay, setInspectorDay] = useState<InspectorDayPayload | null>(null);

  const timeframeRef = useRef<Timeframe>(timeframe);
  timeframeRef.current = timeframe;

  const refreshLibraryData = useCallback(async (tf?: Timeframe) => {
    const activeTf = tf ?? timeframeRef.current;
    const [summaryRes, albumsRes, listensRes, statsRes] = await Promise.allSettled([
      getTodaySummary(),
      getRecentAlbums(12),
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

  useEffect(() => {
    void refreshAll();
  }, [refreshAll]);

  // Subscribe to all 4 Tauri backend events
  useEffect(() => {
    let active = true;
    const unlisteners: (() => void)[] = [];

    Promise.all([
      onPreferencesUpdated((nextPrefs) => {
        if (active) {
          setPrefs((prev) =>
            JSON.stringify(prev) === JSON.stringify(nextPrefs) ? prev : nextPrefs
          );
        }
      }),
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

  // Extract living artwork aura whenever artworkBase64 changes
  useEffect(() => {
    let active = true;
    const src = normalizeArtworkSrc(snapshot.artworkBase64);
    if (!src) {
      setExtractedAura(null);
      return;
    }
    extractPaletteFromArtwork(src)
      .then((pal) => {
        if (active) setExtractedAura(pal);
      })
      .catch(() => {
        if (active) setExtractedAura(null);
      });
    return () => {
      active = false;
    };
  }, [snapshot.artworkBase64]);

  // Apply Chromatic Gatefold theme whenever prefs or extractedAura updates
  useEffect(() => {
    applyChromaticTheme(prefs, extractedAura);
    if (prefs.themeMode === "SYSTEM" && typeof window !== "undefined" && window.matchMedia) {
      const mq = window.matchMedia("(prefers-color-scheme: light)");
      const handler = () => applyChromaticTheme(prefs, extractedAura);
      mq.addEventListener("change", handler);
      return () => mq.removeEventListener("change", handler);
    }
  }, [prefs, extractedAura]);

  // Global keyboard shortcuts: Ctrl+K, F11, Esc
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        setCommandPaletteOpen((prev) => !prev);
        return;
      }
      if (e.key === "F11") {
        e.preventDefault();
        setAmbientStageOpen((prev) => !prev);
        return;
      }
      if (e.key === "Escape") {
        if (commandPaletteOpen) setCommandPaletteOpen(false);
        else if (ambientStageOpen) setAmbientStageOpen(false);
        else if (shareCardOpen) setShareCardOpen(false);
        else if (sitePickerOpen) setSitePickerOpen(false);
        else if (inspectorOpen) setInspectorOpen(false);
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [
    commandPaletteOpen,
    ambientStageOpen,
    shareCardOpen,
    sitePickerOpen,
    inspectorOpen,
  ]);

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
      const current = await getPreferences().catch(() => null);
      if (current) setPrefs(current);
    }
  }, []);

  const handleInspectEntity = useCallback(
    async (entityType: EntityType, name: string, artist?: string | null) => {
      setInspectorDay(null);
      setInspectorDrilldown(null);
      setInspectorOpen(true);
      setInspectorLoading(true);
      try {
        const data = await getEntityDrilldown(entityType, name, artist ?? null);
        setInspectorDrilldown(data);
      } catch {
        setInspectorDrilldown(null);
      } finally {
        setInspectorLoading(false);
      }
    },
    []
  );

  const handleInspectDay = useCallback(async (dateIso: string) => {
    setInspectorDrilldown(null);
    setInspectorDay({ dateYmd: dateIso, listens: [] });
    setInspectorOpen(true);
    setInspectorLoading(true);
    try {
      const listens = await getDayListens(dateIso);
      setInspectorDay({ dateYmd: dateIso, listens });
    } catch {
      setInspectorDay({ dateYmd: dateIso, listens: [] });
    } finally {
      setInspectorLoading(false);
    }
  }, []);

  const handleCloseAmbientStage = useCallback(() => {
    setAmbientStageOpen(false);
  }, []);

  const motionLevel = prefs.motionLevel ?? "EXPRESSIVE";

  return (
    <div className="app-shell">
      <div className="chromatic-canvas" aria-hidden="true" />

      <TitleBar
        trackingStatus={snapshot.status}
        activeTab={activeTab}
        onSelectTab={setActiveTab}
        onOpenCommandPalette={() => setCommandPaletteOpen(true)}
        onOpenAmbientStage={() => setAmbientStageOpen(true)}
      />

      <main
        className="main-content"
        style={{
          position: "relative",
          zIndex: 1,
          padding: "24px 32px 96px",
          overflowY: "auto",
          flex: 1,
        }}
      >
        {activeTab === "home" && (
          <HomeScreen
            snapshot={snapshot}
            livePositionMs={livePositionMs}
            todaySummary={todaySummary}
            streak={stats.streak}
            recentAlbums={recentAlbums}
            recentListens={recentListens}
            prefs={prefs}
            onUpdatePrefs={handleUpdatePrefs}
            onInspectEntity={(type, name, artist) => void handleInspectEntity(type, name, artist)}
            onRefresh={() => void refreshAll()}
          />
        )}

        {activeTab === "archive" && (
          <ArchiveScreen
            onInspectEntity={(type, name, artist) => void handleInspectEntity(type, name, artist)}
          />
        )}

        {activeTab === "stats" && (
          <StatsScreen
            timeframe={timeframe}
            stats={stats}
            motionLevel={motionLevel}
            onChangeTimeframe={(tf) => void handleChangeTimeframe(tf)}
            onInspectEntity={(type, name, artist) => void handleInspectEntity(type, name, artist)}
            onInspectDay={(dateIso) => void handleInspectDay(dateIso)}
            onOpenShareCard={() => {
              setShareSpotlight(null);
              setShareCardOpen(true);
            }}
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
            onOpenSitePicker={() => setSitePickerOpen(true)}
            onRefreshAll={() => void refreshAll()}
          />
        )}
      </main>

      <FloatingMiniDeck
        activeTab={activeTab}
        snapshot={snapshot}
        livePositionMs={livePositionMs}
        motionLevel={motionLevel}
        onOpenHome={() => setActiveTab("home")}
        onOpenAmbientStage={() => setAmbientStageOpen(true)}
      />

      <ContextualInspector
        open={inspectorOpen}
        loading={inspectorLoading}
        drilldown={inspectorDrilldown}
        dayPayload={inspectorDay}
        motionLevel={motionLevel}
        onClose={() => setInspectorOpen(false)}
        onShareCard={(drill) => {
          setShareSpotlight(drill);
          setShareCardOpen(true);
        }}
        onSelectEntity={(type, name, artist) => void handleInspectEntity(type, name, artist)}
      />

      <CommandPalette
        open={commandPaletteOpen}
        motionLevel={motionLevel}
        onClose={() => setCommandPaletteOpen(false)}
        onNavigate={(tab) => setActiveTab(tab)}
        onSelectEntity={(type, name, artist) => void handleInspectEntity(type, name, artist)}
        onSwitchSkin={(skin) => void handleUpdatePrefs({ ...prefs, surfaceSkin: skin })}
        onSwitchTheme={(theme) => void handleUpdatePrefs({ ...prefs, themeMode: theme })}
        onOpenAmbientStage={() => setAmbientStageOpen(true)}
        onSyncNow={() => {
          syncNow()
            .then(() => {
              getSyncStatus().then(setSyncStatus).catch(() => {});
              void refreshLibraryData();
            })
            .catch(() => {});
        }}
      />

      <AmbientStageOverlay
        open={ambientStageOpen}
        snapshot={snapshot}
        livePositionMs={livePositionMs}
        stageStyle={prefs.stageStyle ?? "GALLERY"}
        motionLevel={motionLevel}
        onClose={handleCloseAmbientStage}
      />

      <BrowserSitePickerModal
        open={sitePickerOpen}
        initialAllowedSites={prefs.allowedBrowserSites ?? []}
        motionLevel={motionLevel}
        onSaveSites={(domains) => {
          void setAllowedBrowserSites(domains).then(() => {
            getPreferences()
              .then((fresh) => setPrefs(fresh))
              .catch(() => {});
          });
          setSitePickerOpen(false);
        }}
        onDisableBrowserTracking={() => {
          void handleUpdatePrefs({
            ...prefs,
            browserTrackingEnabled: false,
            browserSiteOnboardingSeen: true,
          });
          setSitePickerOpen(false);
        }}
        onClose={() => setSitePickerOpen(false)}
      />

      <ShareCardModal
        open={shareCardOpen}
        motionLevel={motionLevel}
        stats={stats}
        timeframe={timeframe}
        spotlight={shareSpotlight}
        onClose={() => setShareCardOpen(false)}
      />
    </div>
  );
};

export default App;
