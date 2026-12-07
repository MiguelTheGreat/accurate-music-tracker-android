import React, { useEffect, useState } from "react";
import { Music } from "lucide-react";
import {
  formatDuration,
  getStats,
  normalizeArtworkSrc,
  onLibraryUpdated,
  type RankedStatItem,
  type StatsPayload,
  type Timeframe,
} from "../api/tauri";

interface StatsScreenProps {
  timeframe: Timeframe;
  stats: StatsPayload;
  onChangeTimeframe: (tf: Timeframe) => void;
}

type CategoryTab = "tracks" | "artists" | "albums" | "genres";

const TIMEFRAMES: { id: Timeframe; label: string }[] = [
  { id: "TODAY", label: "Today" },
  { id: "SEVEN_DAYS", label: "7D" },
  { id: "THIRTY_DAYS", label: "30D" },
  { id: "ALL_TIME", label: "All Time" },
];

const CATEGORIES: { id: CategoryTab; label: string }[] = [
  { id: "tracks", label: "Tracks" },
  { id: "artists", label: "Artists" },
  { id: "albums", label: "Albums" },
  { id: "genres", label: "Genres" },
];

export const StatsScreen: React.FC<StatsScreenProps> = ({
  timeframe,
  stats,
  onChangeTimeframe,
}) => {
  const [category, setCategory] = useState<CategoryTab>("tracks");
  const [localStats, setLocalStats] = useState<StatsPayload>(stats);

  useEffect(() => {
    setLocalStats(stats);
  }, [stats]);

  // Offline-first direct load from local SQLite via get_stats + live refresh on library://updated
  useEffect(() => {
    let active = true;
    const loadLocalStats = async () => {
      try {
        const fresh = await getStats(timeframe);
        if (active) setLocalStats(fresh);
      } catch {
        // Ignore transient IPC errors in non-Tauri browser preview
      }
    };

    void loadLocalStats();

    let unlisten: (() => void) | undefined;
    void onLibraryUpdated(() => {
      void loadLocalStats();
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
  }, [timeframe]);

  const rhythm = localStats.hourlyRhythm.length === 24
    ? localStats.hourlyRhythm
    : Array.from({ length: 24 }, (_, i) => localStats.hourlyRhythm[i] ?? 0);
  const maxHour = Math.max(1, ...rhythm);

  const items: RankedStatItem[] =
    category === "tracks"
      ? localStats.topTracks
      : category === "artists"
        ? localStats.topArtists
        : category === "albums"
          ? localStats.topAlbums
          : localStats.topGenres;

  const maxListenMs = Math.max(1, ...items.map((item) => item.totalListenMs));

  return (
    <div className="screen-stack">
      <div className="screen-header">
        <div>
          <h1 className="screen-title">Stats</h1>
          <p className="screen-subtitle">
            {formatDuration(localStats.summary.totalListenMs)} across {localStats.summary.totalPlays} plays
          </p>
        </div>

        <div className="segmented-control" role="tablist" aria-label="Timeframe">
          {TIMEFRAMES.map((tf) => (
            <button
              key={tf.id}
              type="button"
              role="tab"
              aria-selected={timeframe === tf.id}
              className={`segmented-btn ${timeframe === tf.id ? "active" : ""}`}
              onClick={() => onChangeTimeframe(tf.id)}
            >
              {tf.label}
            </button>
          ))}
        </div>
      </div>

      {/* 24-Hour Listening Rhythm */}
      <section className="lg-surface rhythm-card">
        <div className="section-header" style={{ marginBottom: 0 }}>
          <h3 className="section-title">24-Hour Listening Rhythm</h3>
          <span style={{ fontSize: 12, color: "var(--text-secondary)" }}>
            Activity by hour of day
          </span>
        </div>

        <div className="rhythm-bars">
          {rhythm.map((val, hour) => {
            const pct = val > 0 ? Math.max(8, Math.round((val / maxHour) * 100)) : 4;
            const hourLabel = `${hour.toString().padStart(2, "0")}:00`;
            return (
              <div
                key={hour}
                className="rhythm-bar-wrap"
                title={`${hourLabel} — ${formatDuration(val)}`}
              >
                <div
                  className="rhythm-bar"
                  style={{
                    height: `${pct}%`,
                    opacity: val > 0 ? 1 : 0.22,
                  }}
                />
              </div>
            );
          })}
        </div>

        <div className="rhythm-labels">
          <span>00:00</span>
          <span>06:00</span>
          <span>12:00</span>
          <span>18:00</span>
          <span>23:00</span>
        </div>
      </section>

      {/* Category Tabs + Ranked List */}
      <section>
        <div className="section-header">
          <div className="segmented-control" role="tablist" aria-label="Category">
            {CATEGORIES.map((cat) => (
              <button
                key={cat.id}
                type="button"
                role="tab"
                aria-selected={category === cat.id}
                className={`segmented-btn ${category === cat.id ? "active" : ""}`}
                onClick={() => setCategory(cat.id)}
              >
                {cat.label}
              </button>
            ))}
          </div>
        </div>

        {items.length === 0 ? (
          <div className="lg-surface" style={{ padding: 18, color: "var(--text-secondary)", fontSize: 13 }}>
            No {category} data for this timeframe yet.
          </div>
        ) : (
          <div className="recent-list">
            {items.map((item, idx) => {
              const rank = idx + 1;
              const art = normalizeArtworkSrc(item.artworkBase64);
              const pct = Math.max(4, Math.round((item.totalListenMs / maxListenMs) * 100));
              return (
                <div key={`${item.name}-${idx}`} className="lg-surface ranked-row">
                  <div className={`rank-badge ${rank <= 3 ? "top3" : ""}`}>#{rank}</div>

                  {art !== null ? (
                    <div className="recent-art" style={{ width: 40, height: 40, minWidth: 40 }}>
                      <img src={art} alt={item.name} />
                    </div>
                  ) : (
                    category !== "genres" && (
                      <div className="recent-art" style={{ width: 40, height: 40, minWidth: 40 }}>
                        <Music size={16} />
                      </div>
                    )
                  )}

                  <div className="recent-info">
                    <div className="recent-title">{item.name}</div>
                    {item.subtitle && <div className="recent-sub">{item.subtitle}</div>}
                    <div className="ranked-bar-track">
                      <div className="ranked-bar-fill" style={{ width: `${pct}%` }} />
                    </div>
                  </div>

                  <div className="recent-right">
                    <span className="duration-pill">{formatDuration(item.totalListenMs)}</span>
                    <span className="recent-source">{item.playCount} plays</span>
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
