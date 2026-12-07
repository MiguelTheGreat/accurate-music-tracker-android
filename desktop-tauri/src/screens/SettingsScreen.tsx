import React, { useEffect, useState } from "react";
import { Check, Database, Download, Plus, Trash2, Upload, X } from "lucide-react";
import {
  ACCENT_SWATCHES,
  allowApp,
  argbToCssHex,
  cleanLibrary,
  exportCsv,
  exportJson,
  exportSqlite,
  getSyncStatus,
  importJson,
  removeAllowedApp,
  type DesktopPreferences,
  type DetectedSession,
  type ThemeMode,
} from "../api/tauri";

interface SettingsScreenProps {
  prefs: DesktopPreferences;
  detectedSessions: DetectedSession[];
  onUpdatePrefs: (next: DesktopPreferences) => Promise<void>;
  onRefreshAll: () => void;
}

const THEMES: { id: ThemeMode; label: string }[] = [
  { id: "SYSTEM", label: "System" },
  { id: "LIGHT", label: "Light" },
  { id: "DARK", label: "Dark" },
  { id: "AMOLED", label: "AMOLED" },
];

export const SettingsScreen: React.FC<SettingsScreenProps> = ({
  prefs,
  detectedSessions,
  onUpdatePrefs,
  onRefreshAll,
}) => {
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

  const activeAccentHex = argbToCssHex(prefs.accentHex);

  const handleToggleSession = async (session: DetectedSession) => {
    if (session.isTracked) {
      await removeAllowedApp(session.appId);
    } else {
      await allowApp(session.appId);
    }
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

  const handleRemoveChip = async (appId: string) => {
    await removeAllowedApp(appId);
    onRefreshAll();
  };

  const runDataAction = async (fn: () => Promise<string>) => {
    try {
      const msg = await fn();
      setStatusToast(msg);
      onRefreshAll();
    } catch (err) {
      setStatusToast(`Error: ${err instanceof Error ? err.message : String(err)}`);
    }
  };

  return (
    <div className="screen-stack">
      <div className="screen-header">
        <div>
          <h1 className="screen-title">Settings</h1>
          <p className="screen-subtitle">
            Tracking sources, Windows integration, Liquid Glass appearance, and library tools
          </p>
        </div>
      </div>

      {statusToast && <div className="toast-banner">{statusToast}</div>}

      {/* Detected Windows Media Sessions */}
      <section className="lg-surface settings-card">
        <h3 className="section-title">Detected Windows Media Sessions</h3>
        {detectedSessions.length === 0 ? (
          <div style={{ fontSize: 13, color: "var(--text-secondary)" }}>
            No active Windows media sessions detected right now. Start playing audio in any app to see it here.
          </div>
        ) : (
          <div className="recent-list">
            {detectedSessions.map((session) => (
              <div key={session.appId} className="recent-row" style={{ padding: "8px 4px" }}>
                <span
                  className="status-dot"
                  style={{
                    background: session.isPlaying ? "var(--success)" : "var(--text-muted)",
                  }}
                />
                <div className="recent-info">
                  <div className="recent-title">{session.friendlyName}</div>
                  <div className="recent-sub">
                    {session.isTracked ? "Tracked" : "Blocked"} • {session.reason}
                    {session.currentTitle ? ` • ${session.currentTitle}` : ""}
                  </div>
                  <div className="recent-source">{session.appId}</div>
                </div>
                <button
                  type="button"
                  className={`btn ${session.isTracked ? "btn-primary" : ""}`}
                  onClick={() => handleToggleSession(session)}
                >
                  {session.isTracked ? (
                    <>
                      <Check size={14} /> Tracked
                    </>
                  ) : (
                    "Track"
                  )}
                </button>
              </div>
            ))}
          </div>
        )}
      </section>

      {/* Tracking Sources */}
      <section className="lg-surface settings-card">
        <h3 className="section-title">Tracking Sources</h3>

        <div className="setting-row">
          <div>
            <div style={{ fontSize: 13.5, fontWeight: 600 }}>
              Track music in web browsers (opt-in)
            </div>
            <div style={{ fontSize: 12, color: "var(--text-secondary)" }}>
              Allows Chrome, Edge, Firefox, and Brave media sessions when music metadata is present
            </div>
          </div>
          <button
            type="button"
            role="switch"
            aria-checked={prefs.browserTrackingEnabled}
            className={`toggle-switch ${prefs.browserTrackingEnabled ? "on" : ""}`}
            onClick={() =>
              onUpdatePrefs({
                ...prefs,
                browserTrackingEnabled: !prefs.browserTrackingEnabled,
              })
            }
          >
            <span className="toggle-thumb" />
          </button>
        </div>

        <form onSubmit={handleAddCustomApp} style={{ display: "flex", gap: 8 }}>
          <input
            type="text"
            className="text-input"
            placeholder="Custom Allowlisted App ID / AUMID (e.g. Spotify.exe)"
            value={customApp}
            onChange={(e) => setCustomApp(e.target.value)}
          />
          <button type="submit" className="btn btn-primary">
            <Plus size={15} />
            Add
          </button>
        </form>

        {prefs.allowedApps.length > 0 && (
          <div className="chip-list">
            {prefs.allowedApps.map((appId) => (
              <span key={appId} className="chip">
                {appId}
                <button
                  type="button"
                  onClick={() => handleRemoveChip(appId)}
                  aria-label={`Remove ${appId}`}
                >
                  <X size={13} />
                </button>
              </span>
            ))}
          </div>
        )}
      </section>

      {/* Windows & Tray */}
      <section className="lg-surface settings-card">
        <h3 className="section-title">Windows &amp; Tray</h3>

        <div className="setting-row">
          <div>
            <div style={{ fontSize: 13.5, fontWeight: 600 }}>
              Start Collecto on Windows sign-in
            </div>
            <div style={{ fontSize: 12, color: "var(--text-secondary)" }}>
              Launches minimized to the system tray for zero-friction background tracking
            </div>
          </div>
          <button
            type="button"
            role="switch"
            aria-checked={prefs.startOnWindowsBoot}
            className={`toggle-switch ${prefs.startOnWindowsBoot ? "on" : ""}`}
            onClick={() =>
              onUpdatePrefs({ ...prefs, startOnWindowsBoot: !prefs.startOnWindowsBoot })
            }
          >
            <span className="toggle-thumb" />
          </button>
        </div>

        <div className="setting-row">
          <div>
            <div style={{ fontSize: 13.5, fontWeight: 600 }}>
              Minimize to system tray on close
            </div>
            <div style={{ fontSize: 12, color: "var(--text-secondary)" }}>
              Keeps the Rust tracker and LAN sync server running in the background
            </div>
          </div>
          <button
            type="button"
            role="switch"
            aria-checked={prefs.minimizeToTray}
            className={`toggle-switch ${prefs.minimizeToTray ? "on" : ""}`}
            onClick={() =>
              onUpdatePrefs({ ...prefs, minimizeToTray: !prefs.minimizeToTray })
            }
          >
            <span className="toggle-thumb" />
          </button>
        </div>
      </section>

      {/* Appearance */}
      <section className="lg-surface settings-card">
        <h3 className="section-title">Appearance</h3>

        <div className="setting-row">
          <span style={{ fontSize: 13.5, fontWeight: 600 }}>Theme</span>
          <div className="segmented-control" role="radiogroup" aria-label="Theme">
            {THEMES.map((t) => (
              <button
                key={t.id}
                type="button"
                className={`segmented-btn ${prefs.themeMode === t.id ? "active" : ""}`}
                onClick={() => onUpdatePrefs({ ...prefs, themeMode: t.id })}
              >
                {t.label}
              </button>
            ))}
          </div>
        </div>

        <div className="setting-row">
          <span style={{ fontSize: 13.5, fontWeight: 600 }}>Accent</span>
          <div className="swatch-row">
            {ACCENT_SWATCHES.map((swatch) => {
              const isActive = activeAccentHex.toUpperCase() === swatch.hex.toUpperCase();
              return (
                <button
                  key={swatch.hex}
                  type="button"
                  className={`accent-swatch ${isActive ? "active" : ""}`}
                  style={{ backgroundColor: swatch.hex }}
                  onClick={() => onUpdatePrefs({ ...prefs, accentHex: swatch.argb })}
                  aria-label={swatch.name}
                  title={swatch.name}
                />
              );
            })}
          </div>
        </div>
      </section>

      {/* Library & Data */}
      <section className="lg-surface settings-card">
        <h3 className="section-title">Library &amp; Data</h3>

        <div style={{ display: "flex", flexWrap: "wrap", gap: 8 }}>
          <button
            type="button"
            className="btn"
            onClick={() =>
              runDataAction(async () => `Exported JSON to ${await exportJson(null)}`)
            }
          >
            <Download size={14} /> Export JSON
          </button>
          <button
            type="button"
            className="btn"
            onClick={() =>
              runDataAction(async () => `Exported CSV to ${await exportCsv(null)}`)
            }
          >
            <Download size={14} /> Export CSV
          </button>
          <button
            type="button"
            className="btn"
            onClick={() =>
              runDataAction(async () => `Exported SQLite DB to ${await exportSqlite(null)}`)
            }
          >
            <Database size={14} /> Export SQLite
          </button>
          <button
            type="button"
            className="btn btn-danger"
            onClick={() =>
              runDataAction(async () => {
                const res = await cleanLibrary();
                return res.message;
              })
            }
          >
            <Trash2 size={14} /> Clean Library
          </button>
        </div>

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
              runDataAction(async () => {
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
              color: "var(--text-muted)",
              wordBreak: "break-all",
              marginTop: 4,
            }}
          >
            Database: <code>{databasePath}</code>
          </div>
        )}
      </section>
    </div>
  );
};
