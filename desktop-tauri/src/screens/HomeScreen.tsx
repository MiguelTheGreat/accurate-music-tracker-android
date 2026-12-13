import React, { useEffect, useMemo, useRef, useState } from "react";
import {
  ChevronLeft,
  ChevronRight,
  Disc3,
  Flame,
  Globe,
  Music,
  Pause,
  Play,
  SkipBack,
  SkipForward,
  Smartphone,
  Sparkles,
} from "lucide-react";
import {
  allowApp,
  allowBrowserSite,
  blockBrowserSite,
  dismissSuggestedApp,
  formatClock,
  formatDuration,
  formatShortTime,
  getRecentAlbums,
  getRecentListens,
  getTodaySummary,
  normalizeArtworkSrc,
  onLibraryUpdated,
  skipNext,
  skipPrevious,
  togglePlayPause,
  type AlbumSummary,
  type DesktopPreferences,
  type EntityType,
  type ListeningStreak,
  type RecentListenItem,
  type StageStyle,
  type SummaryStats,
  type TrackingSnapshot,
} from "../api/tauri";
import { RollingNumber, StageArtworkCard } from "../components/motion/MotionPrimitives";

export interface HomeScreenProps {
  snapshot: TrackingSnapshot;
  livePositionMs?: number;
  todaySummary: SummaryStats;
  streak?: ListeningStreak | null;
  recentAlbums: AlbumSummary[];
  recentListens: RecentListenItem[];
  prefs: DesktopPreferences;
  onUpdatePrefs: (next: DesktopPreferences) => Promise<void>;
  onInspectEntity?: (type: EntityType, name: string, artist?: string | null) => void;
  onRefresh: () => void;
}

const STAGE_STYLES: { id: StageStyle; label: string }[] = [
  { id: "GALLERY", label: "Gallery" },
  { id: "VINYL", label: "Vinyl" },
  { id: "SLEEVE", label: "Sleeve" },
];

function statusLabel(status: TrackingSnapshot["status"]): string {
  switch (status) {
    case "TRACKING_PAUSED":
      return "Tracking Paused";
    case "DETECTING":
      return "Detecting Track…";
    case "PLAYING":
      return "Live · Now Tracking";
    case "PAUSED":
      return "Paused";
    default:
      return "Waiting for Playback";
  }
}

export const HomeScreen: React.FC<HomeScreenProps> = ({
  snapshot,
  livePositionMs: externalLivePositionMs,
  todaySummary,
  streak,
  recentAlbums,
  recentListens,
  prefs,
  onUpdatePrefs,
  onInspectEntity,
  onRefresh,
}) => {
  const [internalPositionMs, setInternalPositionMs] = useState(snapshot.positionMs);
  const [localSummary, setLocalSummary] = useState<SummaryStats>(todaySummary);
  const [localAlbums, setLocalAlbums] = useState<AlbumSummary[]>(recentAlbums);
  const [localListens, setLocalListens] = useState<RecentListenItem[]>(recentListens);
  const carouselRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    setLocalSummary(todaySummary);
  }, [todaySummary]);

  useEffect(() => {
    setLocalAlbums(recentAlbums);
  }, [recentAlbums]);

  useEffect(() => {
    setLocalListens(recentListens);
  }, [recentListens]);

  // Offline-first immediate local DB load on mount + live refresh on library://updated
  useEffect(() => {
    let active = true;
    const loadLocalHistory = async () => {
      try {
        const [summary, albums, listens] = await Promise.all([
          getTodaySummary(),
          getRecentAlbums(12),
          getRecentListens(30),
        ]);
        if (!active) return;
        setLocalSummary(summary);
        setLocalAlbums(albums);
        setLocalListens(listens);
      } catch {
        // Ignore transient IPC errors in non-Tauri preview
      }
    };

    void loadLocalHistory();

    let unlisten: (() => void) | undefined;
    void onLibraryUpdated(() => {
      void loadLocalHistory();
    }).then((fn) => {
      if (active) unlisten = fn;
      else fn();
    });

    return () => {
      active = false;
      if (unlisten) unlisten();
    };
  }, []);

  const hasExternalPos = externalLivePositionMs !== undefined;

  useEffect(() => {
    if (hasExternalPos) return;
    setInternalPositionMs(snapshot.positionMs);
  }, [hasExternalPos, snapshot.positionMs, snapshot.title, snapshot.status]);

  useEffect(() => {
    if (hasExternalPos || snapshot.status !== "PLAYING") return;
    const id = window.setInterval(() => {
      setInternalPositionMs((prev) => {
        const next = prev + 1000;
        return snapshot.durationMs > 0 ? Math.min(next, snapshot.durationMs) : next;
      });
    }, 1000);
    return () => window.clearInterval(id);
  }, [hasExternalPos, snapshot.status, snapshot.durationMs]);

  const livePositionMs = externalLivePositionMs ?? internalPositionMs;

  const artworkSrc = normalizeArtworkSrc(snapshot.artworkBase64);
  const progressPct =
    snapshot.durationMs > 0
      ? Math.min(100, Math.max(0, (livePositionMs / snapshot.durationMs) * 100))
      : 0;

  const stageStyle: StageStyle = prefs.stageStyle ?? "GALLERY";
  const motionLevel = prefs.motionLevel ?? "EXPRESSIVE";

  const normalizeShelfId = (id: string) => (id === "kpis" ? "summary" : id);

  const hiddenSet = useMemo(
    () => new Set((prefs.hiddenHomeSections ?? []).map(normalizeShelfId)),
    [prefs.hiddenHomeSections]
  );

  const rightShelfOrder = useMemo(() => {
    const base = Array.from(
      new Set(
        (prefs.homeShelfOrder ?? ["summary", "albums", "recent"])
          .map(normalizeShelfId)
          .filter((id) => id !== "stage" && !hiddenSet.has(id))
      )
    );
    const defaults = ["summary", "albums", "recent"].filter(
      (id) => !hiddenSet.has(id) && !base.includes(id)
    );
    return [...base, ...defaults];
  }, [prefs.homeShelfOrder, hiddenSet]);

  const suggested = snapshot.suggestedApps[0] ?? null;

  const handleAllowSuggested = async () => {
    if (!suggested) return;
    if (suggested.siteDomain) {
      await allowBrowserSite(suggested.siteDomain);
    } else {
      await allowApp(suggested.appId);
    }
    onRefresh();
  };

  const handleNeverTrackSuggested = async () => {
    if (!suggested) return;
    if (suggested.siteDomain) {
      await blockBrowserSite(suggested.siteDomain);
    } else {
      await dismissSuggestedApp(suggested.appId);
    }
    onRefresh();
  };

  const handleDismissSuggested = async () => {
    if (!suggested) return;
    await dismissSuggestedApp(suggested.appId);
    onRefresh();
  };

  const scrollCarousel = (delta: number) => {
    carouselRef.current?.scrollBy({ left: delta, behavior: "smooth" });
  };

  const renderShelf = (shelfId: string) => {
    if (shelfId === "summary") {
      return (
        <section key="kpis" className="editorial-section" aria-label="Today's listening summary">
          <div className="editorial-kpi-strip">
            <div className="editorial-kpi-cell">
              <span className="bento-label">Listened Today</span>
              <span className="kpi-value" style={{ fontSize: 24, fontWeight: 700 }}>
                <RollingNumber
                  value={localSummary.totalListenMs}
                  formatter={(n) => formatDuration(n)}
                  motionLevel={motionLevel}
                />
              </span>
            </div>

            <div className="editorial-kpi-cell">
              <span className="bento-label">Tracks Played</span>
              <span className="kpi-value" style={{ fontSize: 24, fontWeight: 700 }}>
                <RollingNumber value={localSummary.totalPlays} motionLevel={motionLevel} />
              </span>
            </div>

            <div className="editorial-kpi-cell">
              <span className="bento-label">Skip Rate</span>
              <span className="kpi-value" style={{ fontSize: 24, fontWeight: 700 }}>
                <RollingNumber
                  value={Math.round((localSummary.skipRate || 0) * 100)}
                  formatter={(n) => `${Math.round(n)}%`}
                  motionLevel={motionLevel}
                />
              </span>
            </div>

            <div className="editorial-kpi-cell">
              <span
                className="bento-label"
                style={{ display: "inline-flex", alignItems: "center", gap: 5 }}
              >
                <Flame size={13} style={{ color: "var(--accent)" }} /> Streak
              </span>
              <span className="kpi-value" style={{ fontSize: 24, fontWeight: 700 }}>
                <RollingNumber
                  value={streak?.currentDays ?? 0}
                  formatter={(n) => `${Math.round(n)}d`}
                  motionLevel={motionLevel}
                />
              </span>
            </div>
          </div>
        </section>
      );
    }

    if (shelfId === "albums") {
      return (
        <section key="albums" className="editorial-section">
          <div className="section-header" style={{ marginBottom: 14 }}>
            <h3 className="section-title">Recently Listened Albums</h3>
            {localAlbums.length > 0 && (
              <div style={{ display: "flex", gap: 6 }}>
                <button
                  type="button"
                  className="btn btn-icon"
                  onClick={() => scrollCarousel(-320)}
                  aria-label="Scroll albums left"
                >
                  <ChevronLeft size={16} />
                </button>
                <button
                  type="button"
                  className="btn btn-icon"
                  onClick={() => scrollCarousel(320)}
                  aria-label="Scroll albums right"
                >
                  <ChevronRight size={16} />
                </button>
              </div>
            )}
          </div>

          {localAlbums.length === 0 ? (
            <div style={{ padding: "12px 0", color: "var(--ink-secondary)", fontSize: 13.5 }}>
              No albums recorded yet. Your local listening history will appear here automatically.
            </div>
          ) : (
            <div
              ref={carouselRef}
              className="album-carousel"
              style={{
                display: "flex",
                gap: 18,
                overflowX: "auto",
                paddingBottom: 6,
                scrollbarWidth: "none",
              }}
            >
              {localAlbums.map((alb) => {
                const art = normalizeArtworkSrc(alb.artworkBase64);
                return (
                  <button
                    key={`${alb.album}-${alb.artist}`}
                    type="button"
                    onClick={() =>
                      onInspectEntity?.("ALBUM", alb.album || "Unknown Album", alb.artist)
                    }
                    style={{
                      background: "transparent",
                      border: "none",
                      padding: 0,
                      textAlign: "left",
                      cursor: "pointer",
                      width: 142,
                      flexShrink: 0,
                      display: "flex",
                      flexDirection: "column",
                      gap: 7,
                      color: "inherit",
                    }}
                  >
                    <div
                      style={{
                        width: 142,
                        height: 142,
                        borderRadius: "var(--radius-art)",
                        overflow: "hidden",
                        border: "1px solid var(--hairline-strong)",
                        background: "rgba(var(--accent-rgb), 0.1)",
                        display: "flex",
                        alignItems: "center",
                        justifyContent: "center",
                      }}
                    >
                      {art ? (
                        <img
                          src={art}
                          alt={alb.album}
                          draggable={false}
                          style={{ width: "100%", height: "100%", objectFit: "cover" }}
                        />
                      ) : (
                        <Disc3 size={30} style={{ color: "var(--ink-secondary)" }} />
                      )}
                    </div>
                    <div
                      className="album-name"
                      title={alb.album}
                      style={{ fontSize: 13.5, fontWeight: 600 }}
                    >
                      {alb.album || "Unknown Album"}
                    </div>
                    <div
                      className="album-artist"
                      title={alb.artist}
                      style={{ fontSize: 12, color: "var(--ink-secondary)" }}
                    >
                      {alb.artist || "Unknown Artist"}
                    </div>
                    <div className="album-stats tabular-nums" style={{ fontSize: 11.5 }}>
                      {alb.playCount} plays · {formatDuration(alb.totalListenMs)}
                    </div>
                  </button>
                );
              })}
            </div>
          )}
        </section>
      );
    }

    if (shelfId === "recent") {
      return (
        <section key="recent" className="editorial-section">
          <div className="section-header" style={{ marginBottom: 10 }}>
            <h3 className="section-title">Recent Listening</h3>
          </div>

          {localListens.length === 0 ? (
            <div style={{ padding: "12px 0", color: "var(--ink-secondary)", fontSize: 13.5 }}>
              No recent plays yet. Plays saved in your local database load immediately on startup.
            </div>
          ) : (
            <div>
              {localListens.slice(0, 30).map((item) => {
                const art = normalizeArtworkSrc(item.artworkBase64);
                return (
                  <div
                    key={item.id}
                    className="editorial-row"
                    role="button"
                    tabIndex={0}
                    style={{ cursor: "pointer" }}
                    onClick={() => onInspectEntity?.("TRACK", item.title, item.artist)}
                    onKeyDown={(e) => {
                      if (e.key === "Enter" || e.key === " ") {
                        e.preventDefault();
                        onInspectEntity?.("TRACK", item.title, item.artist);
                      }
                    }}
                  >
                    <div
                      className="recent-art"
                      style={{
                        width: 40,
                        height: 40,
                        minWidth: 40,
                        borderRadius: "var(--radius-sm)",
                      }}
                    >
                      {art ? <img src={art} alt={item.title} /> : <Music size={17} />}
                    </div>
                    <div className="recent-info" style={{ flex: 1, minWidth: 0 }}>
                      <div className="recent-title">{item.title}</div>
                      <div className="recent-sub">
                        {item.artist}
                        {item.album ? ` · ${item.album}` : ""}
                      </div>
                    </div>
                    <div className="recent-right">
                      <span
                        className={`duration-pill tabular-nums ${item.wasSkipped ? "skipped" : ""}`}
                      >
                        {formatDuration(item.listenDurationMs)}
                      </span>
                      <span className="recent-source tabular-nums">
                        {item.sourceAppName || item.sourceApp} · {formatShortTime(item.playedAt)}
                      </span>
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </section>
      );
    }

    return null;
  };

  return (
    <div
      style={{
        display: "grid",
        gridTemplateColumns: "minmax(320px, 380px) minmax(0, 1fr)",
        gap: 36,
        alignItems: "start",
        maxWidth: 1380,
        margin: "0 auto",
        width: "100%",
      }}
    >
      {/* Left Sticky Column: Anchored Now Playing Stage */}
      <aside
        className="stage-surface"
        style={{
          position: "sticky",
          top: 72,
          padding: 24,
          display: "flex",
          flexDirection: "column",
          gap: 18,
        }}
      >
        <div
          style={{
            display: "flex",
            alignItems: "center",
            justifyContent: "space-between",
            gap: 8,
            flexWrap: "wrap",
          }}
        >
          <span
            className={`status-pill ${snapshot.status === "PLAYING" ? "is-live" : ""}`}
            style={{ fontSize: 11.5 }}
          >
            <span className="status-dot" />
            {statusLabel(snapshot.status)}
          </span>

          {(snapshot.sourceAppName || snapshot.sourceApp) && (
            <span
              style={{
                fontSize: 11.5,
                color: "var(--ink-secondary)",
                padding: "3px 9px",
                borderRadius: "var(--radius-pill)",
                border: "1px solid var(--hairline)",
              }}
            >
              {snapshot.sourceAppName || snapshot.sourceApp}
            </span>
          )}
        </div>

        {snapshot.remotePresence?.isPlaying && (
          <div
            style={{
              display: "flex",
              alignItems: "center",
              gap: 8,
              padding: "8px 12px",
              borderRadius: "var(--radius-md)",
              border: "1px solid var(--hairline-strong)",
              background: "rgba(var(--accent-rgb), 0.1)",
              fontSize: 12,
            }}
          >
            <Smartphone size={14} style={{ color: "var(--accent)", flexShrink: 0 }} />
            <span style={{ minWidth: 0, overflow: "hidden", textOverflow: "ellipsis" }}>
              Playing on {snapshot.remotePresence.deviceName || "Phone"}:{" "}
              <strong>{snapshot.remotePresence.title || "Music"}</strong>
            </span>
          </div>
        )}

        {/* Stage Artwork */}
        <div style={{ display: "flex", justifyContent: "center", padding: "6px 0" }}>
          <StageArtworkCard
            artworkSrc={artworkSrc}
            title={snapshot.title}
            isPlaying={snapshot.status === "PLAYING"}
            stageStyle={stageStyle}
            motionLevel={motionLevel}
            size={212}
          />
        </div>

        {/* Track Title & Clickable Artist/Album */}
        <div style={{ display: "flex", flexDirection: "column", gap: 4 }}>
          <h2
            className="display-heading font-display"
            style={{
              fontSize: 24,
              margin: 0,
              cursor: snapshot.title ? "pointer" : "default",
            }}
            onClick={() => {
              if (snapshot.title) {
                onInspectEntity?.("TRACK", snapshot.title, snapshot.artist);
              }
            }}
          >
            {snapshot.title || "Nothing playing right now"}
          </h2>

          <div style={{ fontSize: 13.5, color: "var(--ink-secondary)", display: "flex", flexWrap: "wrap", gap: 6 }}>
            {snapshot.artist ? (
              <>
                <button
                  type="button"
                  onClick={() => onInspectEntity?.("ARTIST", snapshot.artist!)}
                  style={{
                    background: "none",
                    border: "none",
                    padding: 0,
                    color: "var(--ink-primary)",
                    fontWeight: 500,
                    cursor: "pointer",
                    textDecoration: "underline",
                    textDecorationColor: "var(--hairline-strong)",
                    textUnderlineOffset: 3,
                  }}
                >
                  {snapshot.artist}
                </button>
                {snapshot.album && (
                  <>
                    <span>·</span>
                    <button
                      type="button"
                      onClick={() =>
                        onInspectEntity?.("ALBUM", snapshot.album!, snapshot.artist)
                      }
                      style={{
                        background: "none",
                        border: "none",
                        padding: 0,
                        color: "var(--ink-secondary)",
                        cursor: "pointer",
                      }}
                    >
                      {snapshot.album}
                    </button>
                  </>
                )}
              </>
            ) : (
              <span>Play music in Spotify, Apple Music, Tidal, or an allowed website</span>
            )}
          </div>
        </div>

        {/* Progress Bar + Live Tabular-Nums Clock */}
        <div style={{ display: "flex", flexDirection: "column", gap: 6 }}>
          <div className="progress-track" style={{ height: 5 }}>
            <div className="progress-fill" style={{ width: `${progressPct}%` }} />
          </div>
          <div
            className="hero-time tabular-nums"
            style={{
              display: "flex",
              justifyContent: "space-between",
              fontSize: 11.5,
              color: "var(--ink-secondary)",
            }}
          >
            <span>{formatClock(livePositionMs)}</span>
            <span>{formatClock(snapshot.durationMs)}</span>
          </div>
        </div>

        {/* Playback Controls */}
        <div style={{ display: "flex", alignItems: "center", justifyContent: "center", gap: 12 }}>
          <button
            type="button"
            className="btn btn-icon hero-ctrl-btn"
            onClick={() => skipPrevious().catch(() => {})}
            aria-label="Previous track"
            title="Previous"
          >
            <SkipBack size={16} />
          </button>
          <button
            type="button"
            className="btn btn-primary btn-icon hero-ctrl-play"
            style={{ width: 46, height: 46, borderRadius: "var(--radius-pill)" }}
            onClick={() => togglePlayPause().catch(() => {})}
            aria-label={snapshot.status === "PLAYING" ? "Pause" : "Play"}
            title={snapshot.status === "PLAYING" ? "Pause" : "Play"}
          >
            {snapshot.status === "PLAYING" ? <Pause size={18} /> : <Play size={18} />}
          </button>
          <button
            type="button"
            className="btn btn-icon hero-ctrl-btn"
            onClick={() => skipNext().catch(() => {})}
            aria-label="Next track"
            title="Next"
          >
            <SkipForward size={16} />
          </button>
        </div>

        {/* Stage Style Switcher */}
        <div
          style={{
            display: "flex",
            justifyContent: "center",
            paddingTop: 8,
            borderTop: "1px solid var(--hairline)",
          }}
        >
          <div className="segmented-control" role="radiogroup" aria-label="Stage style">
            {STAGE_STYLES.map((s) => (
              <button
                key={s.id}
                type="button"
                className={`segmented-btn ${stageStyle === s.id ? "active" : ""}`}
                onClick={() => void onUpdatePrefs({ ...prefs, stageStyle: s.id })}
              >
                {s.label}
              </button>
            ))}
          </div>
        </div>
      </aside>

      {/* Right Column: Open Editorial Canvas */}
      <div style={{ minWidth: 0, display: "flex", flexDirection: "column" }}>
        {/* Per-Website Smart Allowlist Banner */}
        {suggested && (
          <section
            style={{
              display: "flex",
              alignItems: "center",
              justifyContent: "space-between",
              flexWrap: "wrap",
              gap: 14,
              padding: "14px 18px",
              marginBottom: 16,
              borderRadius: "var(--radius-lg)",
              border: "1px solid var(--hairline-strong)",
              background: "rgba(var(--accent-rgb), 0.1)",
            }}
          >
            <div style={{ display: "flex", alignItems: "center", gap: 12, minWidth: 0 }}>
              {suggested.siteDomain ? (
                <Globe size={18} style={{ color: "var(--accent)", flexShrink: 0 }} />
              ) : (
                <Sparkles size={18} style={{ color: "var(--accent)", flexShrink: 0 }} />
              )}
              <div style={{ minWidth: 0 }}>
                <div style={{ fontSize: 13.5, fontWeight: 650 }}>
                  {suggested.siteDomain
                    ? `Track music from ${suggested.siteName || suggested.siteDomain}?`
                    : `Track music from ${suggested.friendlyName}?`}
                </div>
                <div style={{ fontSize: 12, color: "var(--ink-secondary)" }}>
                  {suggested.siteDomain && <span>{suggested.siteDomain} · </span>}
                  {suggested.sampleTitle
                    ? `Detected "${suggested.sampleTitle}"`
                    : suggested.reason || "New media session detected"}
                </div>
              </div>
            </div>
            <div style={{ display: "flex", gap: 8, flexWrap: "wrap" }}>
              <button type="button" className="btn" onClick={() => void handleDismissSuggested()}>
                Dismiss
              </button>
              <button
                type="button"
                className="btn"
                onClick={() => void handleNeverTrackSuggested()}
              >
                Never Track
              </button>
              <button
                type="button"
                className="btn btn-primary"
                onClick={() => void handleAllowSuggested()}
              >
                {suggested.siteDomain ? "Always Track Site" : "Always Track"}
              </button>
            </div>
          </section>
        )}

        {rightShelfOrder.map((shelfId) => renderShelf(shelfId))}
      </div>
    </div>
  );
};
