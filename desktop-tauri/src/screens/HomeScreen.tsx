import React, { useEffect, useRef, useState } from "react";
import {
  ChevronLeft,
  ChevronRight,
  Disc3,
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
  type RecentListenItem,
  type SummaryStats,
  type TrackingSnapshot,
} from "../api/tauri";

interface HomeScreenProps {
  snapshot: TrackingSnapshot;
  todaySummary: SummaryStats;
  recentAlbums: AlbumSummary[];
  recentListens: RecentListenItem[];
  onPointerMove?: (e: React.PointerEvent<HTMLElement>) => void;
  onRefresh: () => void;
}

function statusLabel(status: TrackingSnapshot["status"]): string {
  switch (status) {
    case "TRACKING_PAUSED":
      return "TRACKING PAUSED";
    case "DETECTING":
      return "DETECTING TRACK…";
    case "PLAYING":
      return "LIVE • NOW TRACKING";
    case "PAUSED":
      return "PAUSED";
    default:
      return "WAITING FOR PLAYBACK";
  }
}

export const HomeScreen: React.FC<HomeScreenProps> = ({
  snapshot,
  todaySummary,
  recentAlbums,
  recentListens,
  onPointerMove,
  onRefresh,
}) => {
  const [livePositionMs, setLivePositionMs] = useState(snapshot.positionMs);
  const [localSummary, setLocalSummary] = useState<SummaryStats>(todaySummary);
  const [localAlbums, setLocalAlbums] = useState<AlbumSummary[]>(recentAlbums);
  const [localListens, setLocalListens] = useState<RecentListenItem[]>(recentListens);
  const carouselRef = useRef<HTMLDivElement | null>(null);
  const dragState = useRef({ active: false, startX: 0, scrollLeft: 0 });
  const [isDragging, setIsDragging] = useState(false);

  // Keep local state synchronized when parent props update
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
          getRecentAlbums(10),
          getRecentListens(30),
        ]);
        if (!active) return;
        setLocalSummary(summary);
        setLocalAlbums(albums);
        setLocalListens(listens);
      } catch {
        // Ignore transient IPC errors in non-Tauri browser preview
      }
    };

    void loadLocalHistory();

    let unlisten: (() => void) | undefined;
    void onLibraryUpdated(() => {
      void loadLocalHistory();
    }).then((fn) => {
      if (active) {
        unlisten = fn;
      } else {
        fn();
      }
    });

    return () => {
      active = false;
      if (unlisten) unlisten();
    };
  }, []);

  // Sync live timer baseline whenever snapshot updates
  useEffect(() => {
    setLivePositionMs(snapshot.positionMs);
  }, [snapshot.positionMs, snapshot.title, snapshot.status]);

  // Live 1s ticking timer while actively playing
  useEffect(() => {
    if (snapshot.status !== "PLAYING") return;
    const id = window.setInterval(() => {
      setLivePositionMs((prev) => {
        const next = prev + 1000;
        return snapshot.durationMs > 0 ? Math.min(next, snapshot.durationMs) : next;
      });
    }, 1000);
    return () => window.clearInterval(id);
  }, [snapshot.status, snapshot.durationMs]);

  const artworkSrc = normalizeArtworkSrc(snapshot.artworkBase64);
  const progressPct =
    snapshot.durationMs > 0
      ? Math.min(100, Math.max(0, (livePositionMs / snapshot.durationMs) * 100))
      : 0;

  const scrollCarousel = (delta: number) => {
    carouselRef.current?.scrollBy({ left: delta, behavior: "smooth" });
  };

  const handleCarouselWheel = (e: React.WheelEvent<HTMLDivElement>) => {
    if (!carouselRef.current) return;
    if (Math.abs(e.deltaY) > Math.abs(e.deltaX)) {
      e.preventDefault();
      carouselRef.current.scrollLeft += e.deltaY;
    }
  };

  const handleDragStart = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!carouselRef.current) return;
    dragState.current = {
      active: true,
      startX: e.clientX,
      scrollLeft: carouselRef.current.scrollLeft,
    };
    setIsDragging(true);
  };

  const handleDragMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!dragState.current.active || !carouselRef.current) return;
    const dx = e.clientX - dragState.current.startX;
    carouselRef.current.scrollLeft = dragState.current.scrollLeft - dx;
  };

  const handleDragEnd = () => {
    dragState.current.active = false;
    setIsDragging(false);
  };

  const handleAllowSuggested = async (appId: string) => {
    await allowApp(appId);
    onRefresh();
  };

  const handleDismissSuggested = async (appId: string) => {
    await dismissSuggestedApp(appId);
    onRefresh();
  };

  const subtitle = snapshot.isPausedByUser
    ? "Tracking paused"
    : snapshot.bridgeStatus || "Ready to track local playback";

  const skipRatePct = `${Math.round((localSummary.skipRate || 0) * 100)}%`;

  return (
    <div className="screen-stack">
      <div className="screen-header">
        <div>
          <h1 className="screen-title">Home</h1>
          <p className="screen-subtitle">{subtitle}</p>
        </div>

        {snapshot.remotePresence?.isPlaying && (
          <div className="phone-badge lg-clear">
            <Smartphone size={15} />
            <span>
              Playing on {snapshot.remotePresence.deviceName || "Phone"}:{" "}
              <strong>{snapshot.remotePresence.title || "Music"}</strong>
            </span>
          </div>
        )}
      </div>

      {/* Hero Now Tracking Card (Full-bleed artwork + 35% scrim + Clear Liquid Glass control deck) */}
      <section
        className={`hero-card lg-interactive ${artworkSrc ? "has-artwork" : "lg-clear"}`}
        onPointerMove={onPointerMove}
      >
        {artworkSrc && (
          <>
            <div
              className="hero-bg-art"
              style={{ backgroundImage: `url(${artworkSrc})` }}
              aria-hidden="true"
            />
            <div className="hero-scrim" aria-hidden="true" />
          </>
        )}

        <div className="hero-top-bar">
          <span className={`hero-status-pill lg-clear ${snapshot.status === "PLAYING" ? "is-live" : ""}`}>
            {snapshot.status === "PLAYING" && (
              <span className="equalizer" aria-hidden="true">
                <span />
                <span />
                <span />
              </span>
            )}
            {statusLabel(snapshot.status)}
          </span>

          {(snapshot.sourceAppName || snapshot.sourceApp) && (
            <span className="hero-source-pill lg-clear">
              {snapshot.sourceAppName || snapshot.sourceApp}
            </span>
          )}
        </div>

        <div className="hero-deck lg-clear">
          <div className="hero-artwork">
            {artworkSrc ? <img src={artworkSrc} alt="Album art" /> : <Music size={28} />}
          </div>

          <div className="hero-meta">
            <h2 className="hero-title">
              {snapshot.title || "Nothing playing right now"}
            </h2>
            <p className="hero-artist">
              {snapshot.artist
                ? `${snapshot.artist}${snapshot.album ? ` • ${snapshot.album}` : ""}`
                : "Play music in Spotify, Apple Music, Tidal, or an allowlisted app"}
            </p>

            <div className="hero-progress-row">
              <div className="progress-track">
                <div className="progress-fill" style={{ width: `${progressPct}%` }} />
              </div>
              <span className="hero-time">
                {formatClock(livePositionMs)} / {formatClock(snapshot.durationMs)}
              </span>
            </div>
          </div>

          <div className="hero-controls">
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
              onClick={() => togglePlayPause().catch(() => {})}
              aria-label={snapshot.status === "PLAYING" ? "Pause" : "Play"}
              title={snapshot.status === "PLAYING" ? "Pause" : "Play"}
            >
              {snapshot.status === "PLAYING" ? <Pause size={16} /> : <Play size={16} />}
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
        </div>
      </section>

      {/* Smart Allowlist Banner */}
      {snapshot.suggestedApps.length > 0 && (
        <section className="lg-surface allowlist-banner">
          <div style={{ display: "flex", alignItems: "center", gap: 12 }}>
            <Sparkles size={18} style={{ color: "var(--accent)" }} />
            <div>
              <div style={{ fontSize: 13.5, fontWeight: 650 }}>
                Track music from {snapshot.suggestedApps[0].friendlyName}?
              </div>
              <div style={{ fontSize: 12, color: "var(--text-secondary)" }}>
                {snapshot.suggestedApps[0].sampleTitle
                  ? `Detected "${snapshot.suggestedApps[0].sampleTitle}"`
                  : snapshot.suggestedApps[0].reason || "New media session detected"}
              </div>
            </div>
          </div>
          <div style={{ display: "flex", gap: 8 }}>
            <button
              type="button"
              className="btn"
              onClick={() => handleDismissSuggested(snapshot.suggestedApps[0].appId)}
            >
              Dismiss
            </button>
            <button
              type="button"
              className="btn btn-primary"
              onClick={() => handleAllowSuggested(snapshot.suggestedApps[0].appId)}
            >
              Allow
            </button>
          </div>
        </section>
      )}

      {/* Today Summary Bento (4 tiles) */}
      <section className="bento-grid" aria-label="Today's listening summary">
        <div className="lg-surface bento-tile">
          <span className="bento-label">Listened Today</span>
          <span className="bento-value">{formatDuration(localSummary.totalListenMs)}</span>
        </div>
        <div className="lg-surface bento-tile">
          <span className="bento-label">Tracks Played</span>
          <span className="bento-value">{localSummary.totalPlays}</span>
        </div>
        <div className="lg-surface bento-tile">
          <span className="bento-label">Skipped</span>
          <span className="bento-value">{localSummary.skippedCount}</span>
        </div>
        <div className="lg-surface bento-tile">
          <span className="bento-label">Skip Rate</span>
          <span className="bento-value">{skipRatePct}</span>
        </div>
      </section>

      {/* Recently Listened Albums Carousel */}
      <section>
        <div className="section-header">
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
          <div className="lg-surface" style={{ padding: 18, color: "var(--text-secondary)", fontSize: 13 }}>
            No albums recorded yet. Your local listening history will appear here automatically.
          </div>
        ) : (
          <div
            ref={carouselRef}
            className={`album-carousel ${isDragging ? "dragging" : ""}`}
            onWheel={handleCarouselWheel}
            onPointerDown={handleDragStart}
            onPointerMove={handleDragMove}
            onPointerUp={handleDragEnd}
            onPointerLeave={handleDragEnd}
          >
            {localAlbums.map((alb) => {
              const art = normalizeArtworkSrc(alb.artworkBase64);
              return (
                <div key={`${alb.album}-${alb.artist}`} className="lg-surface album-card">
                  <div className="album-art">
                    {art ? <img src={art} alt={alb.album} draggable={false} /> : <Disc3 size={30} />}
                  </div>
                  <div className="album-name" title={alb.album}>
                    {alb.album || "Unknown Album"}
                  </div>
                  <div className="album-artist" title={alb.artist}>
                    {alb.artist || "Unknown Artist"}
                  </div>
                  <div className="album-stats">
                    {alb.playCount} plays • {formatDuration(alb.totalListenMs)}
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </section>

      {/* Recent Listening List */}
      <section>
        <div className="section-header">
          <h3 className="section-title">Recent Listening</h3>
        </div>

        {localListens.length === 0 ? (
          <div className="lg-surface" style={{ padding: 18, color: "var(--text-secondary)", fontSize: 13 }}>
            No recent plays yet. Plays saved in your local database load immediately on startup.
          </div>
        ) : (
          <div className="recent-list">
            {localListens.slice(0, 30).map((item) => {
              const art = normalizeArtworkSrc(item.artworkBase64);
              return (
                <div key={item.id} className="lg-surface recent-row">
                  <div className="recent-art">
                    {art ? <img src={art} alt={item.title} /> : <Music size={18} />}
                  </div>
                  <div className="recent-info">
                    <div className="recent-title">{item.title}</div>
                    <div className="recent-sub">
                      {item.artist}
                      {item.album ? ` • ${item.album}` : ""}
                    </div>
                  </div>
                  <div className="recent-right">
                    <span className={`duration-pill ${item.wasSkipped ? "skipped" : ""}`}>
                      {formatDuration(item.listenDurationMs)}
                    </span>
                    <span className="recent-source">
                      {item.sourceAppName || item.sourceApp} • {formatShortTime(item.playedAt)}
                    </span>
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </section>
    </div>
  );
};
