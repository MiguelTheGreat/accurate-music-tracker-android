import { invoke } from "@tauri-apps/api/core";
import { listen, type UnlistenFn } from "@tauri-apps/api/event";

export type ThemeMode = "SYSTEM" | "LIGHT" | "DARK" | "AMOLED";
export type Timeframe = "TODAY" | "SEVEN_DAYS" | "THIRTY_DAYS" | "ALL_TIME";
export type TrackingStatus =
  | "IDLE"
  | "DETECTING"
  | "PLAYING"
  | "PAUSED"
  | "TRACKING_PAUSED";

export interface DesktopPreferences {
  deviceId: string;
  deviceName: string;
  sharedSecretBase64Url: string;
  themeMode: ThemeMode;
  accentHex: number;
  allowedApps: string[];
  browserTrackingEnabled: boolean;
  startOnWindowsBoot: boolean;
  minimizeToTray: boolean;
  miniWidgetEnabled: boolean;
  miniWidgetX: number;
  miniWidgetY: number;
  syncPort: number;
}

export interface RemotePresence {
  isPlaying: boolean;
  deviceName?: string | null;
  title?: string | null;
  artist?: string | null;
  album?: string | null;
}

export interface SuggestedApp {
  appId: string;
  friendlyName: string;
  reason?: string | null;
  sampleTitle?: string | null;
}

export interface DetectedSession {
  appId: string;
  friendlyName: string;
  isPlaying: boolean;
  isTracked: boolean;
  reason: string;
  currentTitle?: string | null;
  currentArtist?: string | null;
}

export interface TrackingSnapshot {
  title: string | null;
  artist: string | null;
  album: string | null;
  status: TrackingStatus;
  positionMs: number;
  durationMs: number;
  sourceApp: string | null;
  sourceAppName: string | null;
  artworkBase64: string | null;
  isPausedByUser: boolean;
  bridgeStatus: string;
  remotePresence: RemotePresence | null;
  suggestedApps: SuggestedApp[];
  detectedSessions: DetectedSession[];
}

export interface SummaryStats {
  totalListenMs: number;
  totalPlays: number;
  skippedCount: number;
  skipRate: number;
}

export interface AlbumSummary {
  album: string;
  artist: string;
  playCount: number;
  totalListenMs: number;
  artworkBase64?: string | null;
  lastPlayedAt: number;
}

export interface RecentListenItem {
  id: number;
  title: string;
  artist: string;
  album: string;
  durationMs: number;
  listenDurationMs: number;
  wasSkipped: boolean;
  sourceApp: string;
  sourceAppName?: string | null;
  playedAt: number;
  artworkBase64?: string | null;
}

export interface RankedStatItem {
  name: string;
  subtitle?: string | null;
  playCount: number;
  totalListenMs: number;
  artworkBase64?: string | null;
}

export interface StatsPayload {
  summary: SummaryStats;
  hourlyRhythm: number[];
  topTracks: RankedStatItem[];
  topArtists: RankedStatItem[];
  topAlbums: RankedStatItem[];
  topGenres: RankedStatItem[];
}

export interface SyncPeerInfo {
  deviceId: string;
  deviceName: string;
  host: string;
  port: number;
  lastSyncedAt: number | null;
}

export interface SyncStatusPayload {
  isRunning: boolean;
  localIp: string;
  boundPort: number;
  qrUri: string;
  pasteableCode: string;
  statusMessage: string;
  peers: SyncPeerInfo[];
  databasePath?: string | null;
}

export interface SyncResultPayload {
  syncedPeers: number;
  pushedEvents: number;
  pulledEvents: number;
  message: string;
}

export interface ImportResult {
  importedTracks: number;
  importedEvents: number;
  skippedDuplicates: number;
  message: string;
}

export interface CleanLibraryResult {
  removedEvents: number;
  removedTracks: number;
  message: string;
}

export const ACCENT_SWATCHES = [
  { name: "Cobalt", hex: "#0A84FF", argb: 0xff0a84ff },
  { name: "Emerald", hex: "#30D158", argb: 0xff30d158 },
  { name: "Iris", hex: "#7C5CFF", argb: 0xff7c5cff },
  { name: "Amber", hex: "#FF9F0A", argb: 0xffff9f0a },
  { name: "Rose", hex: "#FF4F79", argb: 0xffff4f79 },
  { name: "Teal", hex: "#2AC4C4", argb: 0xff2ac4c4 },
] as const;

export function isTauriRuntime(): boolean {
  return typeof window !== "undefined" && "__TAURI_INTERNALS__" in window;
}

export function argbToCssHex(argb: number): string {
  const rgb = (argb >>> 0) & 0x00ffffff;
  return `#${rgb.toString(16).padStart(6, "0").toUpperCase()}`;
}

export function cssHexToArgb(hex: string): number {
  const clean = hex.replace(/^#/, "");
  const rgb = Number.parseInt(clean, 16);
  if (Number.isNaN(rgb)) return 0xff0a84ff;
  return ((0xff000000 | (rgb & 0x00ffffff)) >>> 0);
}

export function hexToRgbTuple(hex: string): string {
  const clean = hex.replace(/^#/, "");
  const n = Number.parseInt(clean, 16);
  if (Number.isNaN(n)) return "10, 132, 255";
  const r = (n >> 16) & 255;
  const g = (n >> 8) & 255;
  const b = n & 255;
  return `${r}, ${g}, ${b}`;
}

export function normalizeArtworkSrc(artworkBase64?: string | null): string | null {
  if (!artworkBase64) return null;
  if (artworkBase64.startsWith("data:") || artworkBase64.startsWith("http")) {
    return artworkBase64;
  }
  return `data:image/jpeg;base64,${artworkBase64}`;
}

export function formatDuration(ms: number): string {
  const safeMs = Math.max(0, Math.floor(ms));
  const totalSec = Math.floor(safeMs / 1000);
  const hours = Math.floor(totalSec / 3600);
  const minutes = Math.floor((totalSec % 3600) / 60);
  const seconds = totalSec % 60;
  if (hours > 0) {
    return `${hours}h ${minutes}m`;
  }
  if (minutes > 0) {
    return `${minutes}m ${seconds}s`;
  }
  return `${seconds}s`;
}

export function formatClock(ms: number): string {
  const safeMs = Math.max(0, Math.floor(ms));
  const totalSec = Math.floor(safeMs / 1000);
  const minutes = Math.floor(totalSec / 60);
  const seconds = totalSec % 60;
  return `${minutes}:${seconds.toString().padStart(2, "0")}`;
}

export function formatShortTime(epochMs: number | null | undefined): string {
  if (!epochMs) return "Never";
  const date = new Date(epochMs);
  if (Number.isNaN(date.getTime())) return "Unknown";
  const now = Date.now();
  const diffMs = now - epochMs;
  if (diffMs >= 0 && diffMs < 60_000) return "Just now";
  if (diffMs >= 0 && diffMs < 3_600_000) {
    return `${Math.floor(diffMs / 60_000)}m ago`;
  }
  return date.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });
}

// ---------------------------------------------------------------------------
// Graceful browser-preview fallback state when running outside Tauri runtime
// ---------------------------------------------------------------------------

let mockPrefs: DesktopPreferences = {
  deviceId: "preview-desktop-0001",
  deviceName: "Collecto PC",
  sharedSecretBase64Url: "preview_secret_token_32bytes_base64url",
  themeMode: "DARK",
  accentHex: 0xff0a84ff,
  allowedApps: ["Spotify.exe", "Music.UI.exe"],
  browserTrackingEnabled: false,
  startOnWindowsBoot: true,
  minimizeToTray: true,
  miniWidgetEnabled: false,
  miniWidgetX: 0,
  miniWidgetY: 0,
  syncPort: 8765,
};

let mockSnapshot: TrackingSnapshot = {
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
  bridgeStatus: "Browser preview mode — connect via Tauri desktop runtime",
  remotePresence: null,
  suggestedApps: [],
  detectedSessions: [],
};

let mockSyncStatus: SyncStatusPayload = {
  isRunning: false,
  localIp: "127.0.0.1",
  boundPort: 8765,
  qrUri: "collecto1://sync?id=preview-desktop-0001&host=127.0.0.1&port=8765",
  pasteableCode: "COLLECTO-CODE1:PREVIEW-ONLY",
  statusMessage: "Preview mode (Tauri backend offline)",
  peers: [],
};

async function safeInvoke<T>(
  cmd: string,
  args?: Record<string, unknown>,
  fallback?: () => T
): Promise<T> {
  if (isTauriRuntime()) {
    return invoke<T>(cmd, args);
  }
  if (fallback) {
    return fallback();
  }
  throw new Error(`Tauri command '${cmd}' unavailable outside Tauri runtime`);
}

// ---------------------------------------------------------------------------
// 23 Typed Tauri IPC Commands (matching PROJECT.md § Interface Contracts)
// ---------------------------------------------------------------------------

export function getTrackingSnapshot(): Promise<TrackingSnapshot> {
  return safeInvoke("get_tracking_snapshot", undefined, () => ({ ...mockSnapshot }));
}

export function togglePlayPause(): Promise<void> {
  return safeInvoke("toggle_play_pause", undefined, () => undefined);
}

export function skipNext(): Promise<void> {
  return safeInvoke("skip_next", undefined, () => undefined);
}

export function skipPrevious(): Promise<void> {
  return safeInvoke("skip_previous", undefined, () => undefined);
}

export function setTrackingPaused(paused: boolean): Promise<void> {
  return safeInvoke("set_tracking_paused", { paused }, () => {
    mockSnapshot = {
      ...mockSnapshot,
      isPausedByUser: paused,
      status: paused ? "TRACKING_PAUSED" : "IDLE",
    };
  });
}

export function allowApp(appId: string): Promise<void> {
  return safeInvoke("allow_app", { appId }, () => {
    if (!mockPrefs.allowedApps.includes(appId)) {
      mockPrefs = { ...mockPrefs, allowedApps: [...mockPrefs.allowedApps, appId] };
    }
    mockSnapshot = {
      ...mockSnapshot,
      suggestedApps: mockSnapshot.suggestedApps.filter((a) => a.appId !== appId),
    };
  });
}

export function dismissSuggestedApp(appId: string): Promise<void> {
  return safeInvoke("dismiss_suggested_app", { appId }, () => {
    mockSnapshot = {
      ...mockSnapshot,
      suggestedApps: mockSnapshot.suggestedApps.filter((a) => a.appId !== appId),
    };
  });
}

export function removeAllowedApp(appId: string): Promise<void> {
  return safeInvoke("remove_allowed_app", { appId }, () => {
    mockPrefs = {
      ...mockPrefs,
      allowedApps: mockPrefs.allowedApps.filter((a) => a !== appId),
    };
  });
}

export function getTodaySummary(): Promise<SummaryStats> {
  return safeInvoke("get_today_summary", undefined, () => ({
    totalListenMs: 0,
    totalPlays: 0,
    skippedCount: 0,
    skipRate: 0,
  }));
}

export function getRecentAlbums(limit: number): Promise<AlbumSummary[]> {
  return safeInvoke("get_recent_albums", { limit }, () => []);
}

export function getRecentListens(limit: number): Promise<RecentListenItem[]> {
  return safeInvoke("get_recent_listens", { limit }, () => []);
}

export function getStats(timeframe: Timeframe): Promise<StatsPayload> {
  return safeInvoke("get_stats", { timeframe }, () => ({
    summary: { totalListenMs: 0, totalPlays: 0, skippedCount: 0, skipRate: 0 },
    hourlyRhythm: Array.from({ length: 24 }, () => 0),
    topTracks: [],
    topArtists: [],
    topAlbums: [],
    topGenres: [],
  }));
}

export function getSyncStatus(): Promise<SyncStatusPayload> {
  return safeInvoke("get_sync_status", undefined, () => ({ ...mockSyncStatus }));
}

export function syncNow(): Promise<SyncResultPayload> {
  return safeInvoke("sync_now", undefined, () => ({
    syncedPeers: 0,
    pushedEvents: 0,
    pulledEvents: 0,
    message: "Preview mode: no LAN peers connected",
  }));
}

export function pairDevice(
  code: string,
  manualHostPort: string | null
): Promise<SyncPeerInfo> {
  return safeInvoke("pair_device", { code, manualHostPort }, () => {
    const peer: SyncPeerInfo = {
      deviceId: `peer-${Date.now()}`,
      deviceName: "Paired Device",
      host: manualHostPort?.split(":")[0] || "192.168.1.100",
      port: Number(manualHostPort?.split(":")[1]) || 8765,
      lastSyncedAt: null,
    };
    mockSyncStatus = {
      ...mockSyncStatus,
      peers: [...mockSyncStatus.peers, peer],
    };
    return peer;
  });
}

export function removeSyncPeer(deviceId: string): Promise<void> {
  return safeInvoke("remove_sync_peer", { deviceId }, () => {
    mockSyncStatus = {
      ...mockSyncStatus,
      peers: mockSyncStatus.peers.filter((p) => p.deviceId !== deviceId),
    };
  });
}

export function getPreferences(): Promise<DesktopPreferences> {
  return safeInvoke("get_preferences", undefined, () => ({ ...mockPrefs }));
}

export function updatePreferences(prefs: DesktopPreferences): Promise<void> {
  return safeInvoke("update_preferences", { prefs }, () => {
    mockPrefs = { ...prefs };
  });
}

export function exportJson(path: string | null): Promise<string> {
  return safeInvoke("export_json", { path }, () => path ?? "collecto-export.json");
}

export function exportCsv(path: string | null): Promise<string> {
  return safeInvoke("export_csv", { path }, () => path ?? "collecto-export.csv");
}

export function exportSqlite(path: string | null): Promise<string> {
  return safeInvoke("export_sqlite", { path }, () => path ?? "collecto-backup.db");
}

export function importJson(path: string): Promise<ImportResult> {
  return safeInvoke("import_json", { path }, () => ({
    importedTracks: 0,
    importedEvents: 0,
    skippedDuplicates: 0,
    message: `Preview mode: skipped import of ${path}`,
  }));
}

export function cleanLibrary(): Promise<CleanLibraryResult> {
  return safeInvoke("clean_library", undefined, () => ({
    removedEvents: 0,
    removedTracks: 0,
    message: "Library is already clean",
  }));
}

// ---------------------------------------------------------------------------
// 3 Backend -> Frontend Event Listeners
// ---------------------------------------------------------------------------

export async function onTrackingStateChanged(
  handler: (payload: TrackingSnapshot) => void
): Promise<UnlistenFn> {
  if (!isTauriRuntime()) return () => {};
  return listen<TrackingSnapshot>("tracking://state-changed", (event) => {
    handler(event.payload);
  });
}

export async function onSyncStatusChanged(
  handler: (payload: SyncStatusPayload) => void
): Promise<UnlistenFn> {
  if (!isTauriRuntime()) return () => {};
  return listen<SyncStatusPayload>("sync://status-changed", (event) => {
    handler(event.payload);
  });
}

export async function onLibraryUpdated(handler: () => void): Promise<UnlistenFn> {
  if (!isTauriRuntime()) return () => {};
  return listen("library://updated", () => {
    handler();
  });
}
