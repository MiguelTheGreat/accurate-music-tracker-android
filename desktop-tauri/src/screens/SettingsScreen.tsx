import React, { useEffect, useState } from "react";
import {
  Ban,
  Check,
  Database,
  Download,
  FolderOpen,
  Globe,
  Plus,
  Trash2,
  Upload,
  X,
} from "lucide-react";
import {
  allowApp,
  allowBrowserSite,
  blockBrowserSite,
  cleanLibrary,
  exportCsv,
  exportJson,
  exportSqlite,
  getSyncStatus,
  importJson,
  importLastfm,
  importSpotifyExtended,
  pickFileForImport,
  removeAllowedApp,
  removeBrowserSite,
  toggleMiniPlayer,
  type DesktopPreferences,
  type DetectedSession,
} from "../api/tauri";
import { AppearanceStudioPanel } from "../components/AppearanceStudioPanel";

export interface SettingsScreenProps {
  prefs: DesktopPreferences;
  detectedSessions: DetectedSession[];
  onUpdatePrefs: (next: DesktopPreferences) => Promise<void>;
  onOpenSitePicker?: () => void;
  onRefreshAll: () => void;
}

export const SettingsScreen: React.FC<SettingsScreenProps> = ({
  prefs,
  detectedSessions,
  onUpdatePrefs,
  onOpenSitePicker,
  onRefreshAll,
}) => {
  const [customSite, setCustomSite] = useState("");
  const [customApp, setCustomApp] = useState("");
  const [importPath, setImportPath] = useState("");
  const [statusToast, setStatusToast] = useState<string | null>(null);
  const [databasePath, setDatabasePath] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    getSyncStatus()
      .then((status) => {
        if (active && status.databasePath) {
          setDatabasePath(status.databasePath);
        }
      })
      .catch(() => {});
    return () => {
      active = false;
    };
  }, []);

  const runDataAction = async (fn: () => Promise<string>) => {
    try {
      const msg = await fn();
      setStatusToast(msg);
      onRefreshAll();
    } catch (err) {
      setStatusToast(`Error: ${err instanceof Error ? err.message : String(err)}`);
    }
  };

  const handleTrackSession = async (session: DetectedSession) => {
    if (session.siteDomain) {
      await allowBrowserSite(session.siteDomain);
    } else if (session.isTracked) {
      await removeAllowedApp(session.appId);
    } else {
      await allowApp(session.appId);
    }
    onRefreshAll();
  };

  const handleBlockSessionSite = async (session: DetectedSession) => {
    if (session.siteDomain) {
      await blockBrowserSite(session.siteDomain);
      onRefreshAll();
    }
  };

  const handleAddCustomSite = async (e: React.FormEvent) => {
    e.preventDefault();
    const cleaned = customSite
      .trim()
      .toLowerCase()
      .replace(/^https?:\/\//, "")
      .replace(/\/.*$/, "");
    if (!cleaned) return;
    await allowBrowserSite(cleaned);
    setCustomSite("");
    onRefreshAll();
  };

  const handleRemoveSite = async (domain: string) => {
    await removeBrowserSite(domain);
    onRefreshAll();
  };

  const handleAddCustomApp = async (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = customApp.trim();
    if (!trimmed) return;
    await allowApp(trimmed);
    setCustomApp("");
    onRefreshAll();
  };

  const handleRemoveAppChip = async (appId: string) => {
    await removeAllowedApp(appId);
    onRefreshAll();
  };

  const handlePickCollectoJson = () =>
    runDataAction(async () => {
      const picked = await pickFileForImport("json");
      if (!picked) return "Import cancelled.";
      const res = await importJson(picked);
      return res.message;
    });

  const handlePickSpotifyExtended = () =>
    runDataAction(async () => {
      const picked = await pickFileForImport("spotify");
      if (!picked) return "Import cancelled.";
      const res = await importSpotifyExtended([picked]);
      return res.message;
    });

  const handlePickLastfm = () =>
    runDataAction(async () => {
      const picked = await pickFileForImport("lastfm");
      if (!picked) return "Import cancelled.";
      const res = await importLastfm(picked);
      return res.message;
    });

  const allowedSites = prefs.allowedBrowserSites ?? [];
  const blockedSites = prefs.blockedBrowserSites ?? [];

  return (
    <div className="screen-stack" style={{ maxWidth: 1120, margin: "0 auto", width: "100%" }}>
      <div
        className="screen-header"
        style={{ borderBottom: "1px solid var(--hairline)", paddingBottom: 18 }}
      >
        <div>
          <h1 className="display-heading" style={{ fontSize: 30, margin: 0 }}>
            Settings
          </h1>
          <p className="screen-subtitle" style={{ marginTop: 4 }}>
            Appearance Studio, per-website browser tracking, Windows integration, and library tools
          </p>
        </div>
      </div>

      {statusToast && <div className="toast-banner">{statusToast}</div>}

      {/* Appearance Studio */}
      <section className="editorial-section" style={{ borderTop: "none" }}>
        <AppearanceStudioPanel
          prefs={prefs}
          onChangePrefs={(next) => void onUpdatePrefs(next)}
          onToggleMiniPlayer={() => void toggleMiniPlayer().catch(() => {})}
        />
      </section>

      {/* Per-Website Browser Tracking */}
      <section className="editorial-section">
        <div
          className="section-header"
          style={{ marginBottom: 14, display: "flex", justifyContent: "space-between", gap: 12 }}
        >
          <div>
            <h3 className="section-title" style={{ margin: 0 }}>
              Browser Websites
            </h3>
            <p style={{ margin: "4px 0 0", fontSize: 12.5, color: "var(--ink-secondary)" }}>
              Track music only from the specific websites you allow — never blanket-allowing Chrome
              or Edge.
            </p>
          </div>
          {onOpenSitePicker && (
            <button type="button" className="btn btn-primary" onClick={onOpenSitePicker}>
              <Globe size={14} />
              Choose Websites to Track…
            </button>
          )}
        </div>

        <div className="setting-row" style={{ marginBottom: 14 }}>
          <div>
            <div style={{ fontSize: 13.5, fontWeight: 600 }}>
              Enable per-website browser tracking
            </div>
            <div style={{ fontSize: 12, color: "var(--ink-secondary)" }}>
              Only tabs matching your allowed domains below will be logged
            </div>
          </div>
          <button
            type="button"
            role="switch"
            aria-checked={prefs.browserTrackingEnabled}
            className={`toggle-switch ${prefs.browserTrackingEnabled ? "on" : ""}`}
            onClick={() =>
              void onUpdatePrefs({
                ...prefs,
                browserTrackingEnabled: !prefs.browserTrackingEnabled,
              })
            }
          >
            <span className="toggle-thumb" />
          </button>
        </div>

        <form onSubmit={handleAddCustomSite} style={{ display: "flex", gap: 8, marginBottom: 14 }}>
          <input
            type="text"
            className="text-input"
            placeholder="Add website domain (e.g. music.youtube.com, soundcloud.com)"
            value={customSite}
            onChange={(e) => setCustomSite(e.target.value)}
          />
          <button type="submit" className="btn btn-primary">
            <Plus size={15} />
            Allow Site
          </button>
        </form>

        {allowedSites.length > 0 && (
          <div style={{ marginBottom: 12 }}>
            <div
              style={{
                fontSize: 11.5,
                fontWeight: 600,
                color: "var(--ink-secondary)",
                marginBottom: 8,
                textTransform: "uppercase",
                letterSpacing: "0.05em",
              }}
            >
              Allowed Websites
            </div>
            <div className="chip-list">
              {allowedSites.map((domain) => (
                <span key={domain} className="chip">
                  <Globe size={12} />
                  {domain}
                  <button
                    type="button"
                    onClick={() => void handleRemoveSite(domain)}
                    aria-label={`Remove ${domain}`}
                  >
                    <X size={13} />
                  </button>
                </span>
              ))}
            </div>
          </div>
        )}

        {blockedSites.length > 0 && (
          <div>
            <div
              style={{
                fontSize: 11.5,
                fontWeight: 600,
                color: "var(--ink-secondary)",
                marginBottom: 8,
                textTransform: "uppercase",
                letterSpacing: "0.05em",
              }}
            >
              Blocked Websites
            </div>
            <div className="chip-list">
              {blockedSites.map((domain) => (
                <span key={domain} className="chip" style={{ opacity: 0.78 }}>
                  <Ban size={12} />
                  {domain}
                  <button
                    type="button"
                    onClick={() => void handleRemoveSite(domain)}
                    aria-label={`Remove blocked site ${domain}`}
                  >
                    <X size={13} />
                  </button>
                </span>
              ))}
            </div>
          </div>
        )}
      </section>

      {/* Detected Windows Media Sessions */}
      <section className="editorial-section">
        <div className="section-header" style={{ marginBottom: 12 }}>
          <h3 className="section-title">Detected Windows Media Sessions</h3>
        </div>
        {detectedSessions.length === 0 ? (
          <div style={{ fontSize: 13.5, color: "var(--ink-secondary)", padding: "6px 0" }}>
            No active Windows media sessions detected right now. Start playing audio in any app or
            browser tab to see it here.
          </div>
        ) : (
          <div>
            {detectedSessions.map((session) => (
              <div
                key={`${session.appId}-${session.siteDomain ?? "app"}`}
                className="editorial-row"
              >
                <span
                  className="status-dot"
                  style={{
                    background: session.isPlaying ? "var(--success, #4CD9A4)" : "var(--ink-secondary)",
                  }}
                />
                <div className="recent-info" style={{ flex: 1, minWidth: 0 }}>
                  <div className="recent-title" style={{ display: "flex", alignItems: "center", gap: 8 }}>
                    <span>{session.siteName || session.friendlyName}</span>
                    {session.siteDomain && (
                      <span
                        style={{
                          fontSize: 11,
                          padding: "2px 8px",
                          borderRadius: "var(--radius-pill)",
                          border: "1px solid var(--hairline-strong)",
                          color: "var(--ink-secondary)",
                        }}
                      >
                        {session.siteDomain}
                      </span>
                    )}
                  </div>
                  <div className="recent-sub">
                    {session.isTracked ? "Tracked" : "Not Tracked"} · {session.reason}
                    {session.currentTitle ? ` · ${session.currentTitle}` : ""}
                  </div>
                  <div className="recent-source">{session.appId}</div>
                </div>

                {session.siteDomain ? (
                  <div style={{ display: "flex", gap: 8 }}>
                    <button
                      type="button"
                      className={`btn ${session.isTracked ? "btn-primary" : ""}`}
                      onClick={() => void handleTrackSession(session)}
                    >
                      {session.isTracked ? (
                        <>
                          <Check size={14} /> Tracked Site
                        </>
                      ) : (
                        "Track Site"
                      )}
                    </button>
                    <button
                      type="button"
                      className="btn"
                      onClick={() => void handleBlockSessionSite(session)}
                    >
                      Block Site
                    </button>
                  </div>
                ) : (
                  <button
                    type="button"
                    className={`btn ${session.isTracked ? "btn-primary" : ""}`}
                    onClick={() => void handleTrackSession(session)}
                  >
                    {session.isTracked ? (
                      <>
                        <Check size={14} /> Tracked
                      </>
                    ) : (
                      "Track"
                    )}
                  </button>
                )}
              </div>
            ))}
          </div>
        )}

        {/* Native App Allowlist */}
        <div style={{ marginTop: 18 }}>
          <form onSubmit={handleAddCustomApp} style={{ display: "flex", gap: 8 }}>
            <input
              type="text"
              className="text-input"
              placeholder="Custom Allowlisted Native App ID / AUMID (e.g. Spotify.exe)"
              value={customApp}
              onChange={(e) => setCustomApp(e.target.value)}
            />
            <button type="submit" className="btn">
              <Plus size={15} />
              Add App
            </button>
          </form>

          {prefs.allowedApps.length > 0 && (
            <div className="chip-list" style={{ marginTop: 10 }}>
              {prefs.allowedApps.map((appId) => (
                <span key={appId} className="chip">
                  {appId}
                  <button
                    type="button"
                    onClick={() => void handleRemoveAppChip(appId)}
                    aria-label={`Remove ${appId}`}
                  >
                    <X size={13} />
                  </button>
                </span>
              ))}
            </div>
          )}
        </div>
      </section>

      {/* Windows & Tray */}
      <section className="editorial-section">
        <div className="section-header" style={{ marginBottom: 12 }}>
          <h3 className="section-title">Windows &amp; Tray</h3>
        </div>

        <div className="setting-row" style={{ padding: "10px 0", borderBottom: "1px solid var(--hairline)" }}>
          <div>
            <div style={{ fontSize: 13.5, fontWeight: 600 }}>
              Start Collecto on Windows sign-in
            </div>
            <div style={{ fontSize: 12, color: "var(--ink-secondary)" }}>
              Launches minimized to the system tray for zero-friction background tracking
            </div>
          </div>
          <button
            type="button"
            role="switch"
            aria-checked={prefs.startOnWindowsBoot}
            className={`toggle-switch ${prefs.startOnWindowsBoot ? "on" : ""}`}
            onClick={() =>
              void onUpdatePrefs({ ...prefs, startOnWindowsBoot: !prefs.startOnWindowsBoot })
            }
          >
            <span className="toggle-thumb" />
          </button>
        </div>

        <div className="setting-row" style={{ padding: "10px 0" }}>
          <div>
            <div style={{ fontSize: 13.5, fontWeight: 600 }}>
              Minimize to system tray on close
            </div>
            <div style={{ fontSize: 12, color: "var(--ink-secondary)" }}>
              Keeps the Rust tracker and LAN sync server running in the background
            </div>
          </div>
          <button
            type="button"
            role="switch"
            aria-checked={prefs.minimizeToTray}
            className={`toggle-switch ${prefs.minimizeToTray ? "on" : ""}`}
            onClick={() =>
              void onUpdatePrefs({ ...prefs, minimizeToTray: !prefs.minimizeToTray })
            }
          >
            <span className="toggle-thumb" />
          </button>
        </div>
      </section>

      {/* Library & Data */}
      <section className="editorial-section">
        <div className="section-header" style={{ marginBottom: 14 }}>
          <h3 className="section-title">Library &amp; Data</h3>
        </div>

        {/* Native File Picker Imports */}
        <div style={{ display: "flex", flexWrap: "wrap", gap: 8, marginBottom: 14 }}>
          <button type="button" className="btn btn-primary" onClick={() => void handlePickCollectoJson()}>
            <FolderOpen size={14} /> Import Collecto JSON…
          </button>
          <button type="button" className="btn" onClick={() => void handlePickSpotifyExtended()}>
            <FolderOpen size={14} /> Import Spotify Extended History…
          </button>
          <button type="button" className="btn" onClick={() => void handlePickLastfm()}>
            <FolderOpen size={14} /> Import Last.fm CSV/JSON…
          </button>
        </div>

        {/* Export & Maintenance */}
        <div style={{ display: "flex", flexWrap: "wrap", gap: 8, marginBottom: 14 }}>
          <button
            type="button"
            className="btn"
            onClick={() =>
              void runDataAction(async () => `Exported JSON to ${await exportJson(null)}`)
            }
          >
            <Download size={14} /> Export JSON
          </button>
          <button
            type="button"
            className="btn"
            onClick={() =>
              void runDataAction(async () => `Exported CSV to ${await exportCsv(null)}`)
            }
          >
            <Download size={14} /> Export CSV
          </button>
          <button
            type="button"
            className="btn"
            onClick={() =>
              void runDataAction(async () => `Exported SQLite DB to ${await exportSqlite(null)}`)
            }
          >
            <Database size={14} /> Export SQLite
          </button>
          <button
            type="button"
            className="btn btn-danger"
            onClick={() =>
              void runDataAction(async () => {
                const res = await cleanLibrary();
                return res.message;
              })
            }
          >
            <Trash2 size={14} /> Clean Library
          </button>
        </div>

        {/* Direct Path Import (preserved for E2E & power users) */}
        <div style={{ display: "flex", gap: 8 }}>
          <input
            type="text"
            className="text-input"
            placeholder="Path to JSON backup file to import..."
            value={importPath}
            onChange={(e) => setImportPath(e.target.value)}
          />
          <button
            type="button"
            className="btn"
            disabled={!importPath.trim()}
            onClick={() =>
              void runDataAction(async () => {
                const res = await importJson(importPath.trim());
                setImportPath("");
                return res.message;
              })
            }
          >
            <Upload size={14} /> Import JSON
          </button>
        </div>

        {databasePath && (
          <div
            style={{
              fontSize: 11.5,
              color: "var(--ink-secondary)",
              wordBreak: "break-all",
              marginTop: 10,
            }}
          >
            Database: {databasePath}
          </div>
        )}
      </section>
    </div>
  );
};
