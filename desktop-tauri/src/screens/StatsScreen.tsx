import React, { useEffect, useMemo, useState } from "react";
import {
  ArrowDown,
  ArrowUp,
  Clock,
  Flame,
  Music,
  Share2,
  Sparkles,
} from "lucide-react";
import {
  formatDuration,
  formatLocalDateIso,
  getActivityCalendar,
  getStats,
  normalizeArtworkSrc,
  onLibraryUpdated,
  type ActivityDay,
  type EntityType,
  type MotionLevel,
  type RankedStatItem,
  type StatsPayload,
  type Timeframe,
} from "../api/tauri";
import { AnimatedRhythmChart, RollingNumber } from "../components/motion/MotionPrimitives";

export interface StatsScreenProps {
  timeframe: Timeframe;
  stats: StatsPayload;
  motionLevel?: MotionLevel;
  onChangeTimeframe: (tf: Timeframe) => void;
  onInspectEntity?: (type: EntityType, name: string, artist?: string | null) => void;
  onInspectDay?: (dateIso: string) => void;
  onOpenShareCard?: () => void;
}

type CategoryTab = "tracks" | "artists" | "albums" | "genres";

const TIMEFRAMES: { id: Timeframe; label: string }[] = [
  { id: "TODAY", label: "Today" },
  { id: "SEVEN_DAYS", label: "7D" },
  { id: "THIRTY_DAYS", label: "30D" },
  { id: "ALL_TIME", label: "All Time" },
];

const CATEGORIES: { id: CategoryTab; label: string; entityType: EntityType }[] = [
  { id: "tracks", label: "Tracks", entityType: "TRACK" },
  { id: "artists", label: "Artists", entityType: "ARTIST" },
  { id: "albums", label: "Albums", entityType: "ALBUM" },
  { id: "genres", label: "Genres", entityType: "GENRE" },
];

function formatHour(hour?: number | null): string {
  if (typeof hour !== "number" || hour < 0 || hour > 23) return "—";
  if (hour === 0) return "12 AM";
  if (hour === 12) return "12 PM";
  return hour < 12 ? `${hour} AM` : `${hour - 12} PM`;
}

function formatDelta(pct?: number | null): string | null {
  if (typeof pct !== "number" || Number.isNaN(pct) || Math.round(pct) === 0) return null;
  const rounded = Math.round(pct);
  return `${rounded > 0 ? "+" : ""}${rounded}%`;
}

export const StatsScreen: React.FC<StatsScreenProps> = ({
  timeframe,
  stats,
  motionLevel = "EXPRESSIVE",
  onChangeTimeframe,
  onInspectEntity,
  onInspectDay,
  onOpenShareCard,
}) => {
  const [category, setCategory] = useState<CategoryTab>("tracks");
  const [localStats, setLocalStats] = useState<StatsPayload>(stats);
  const [calendarDays, setCalendarDays] = useState<ActivityDay[]>([]);

  useEffect(() => {
    setLocalStats(stats);
  }, [stats]);

  // Offline-first direct load from local SQLite via get_stats + 52-week calendar
  useEffect(() => {
    let active = true;
    const loadData = async () => {
      try {
        const [freshStats, cal] = await Promise.all([
          getStats(timeframe),
          getActivityCalendar(364),
        ]);
        if (!active) return;
        setLocalStats(freshStats);
        setCalendarDays(cal);
      } catch {
        // Ignore transient IPC errors in non-Tauri preview
      }
    };

    void loadData();

    let unlisten: (() => void) | undefined;
    void onLibraryUpdated(() => {
      void loadData();
    }).then((fn) => {
      if (active) unlisten = fn;
      else fn();
    });

    return () => {
      active = false;
      if (unlisten) unlisten();
    };
  }, [timeframe]);

  const rhythm =
    localStats.hourlyRhythm.length === 24
      ? localStats.hourlyRhythm
      : Array.from({ length: 24 }, (_, i) => localStats.hourlyRhythm[i] ?? 0);

  const items: RankedStatItem[] =
    category === "tracks"
      ? localStats.topTracks
      : category === "artists"
        ? localStats.topArtists
        : category === "albums"
          ? localStats.topAlbums
          : localStats.topGenres;

  const activeCategoryMeta = CATEGORIES.find((c) => c.id === category) ?? CATEGORIES[0];
  const maxListenMs = Math.max(1, ...items.map((item) => item.totalListenMs));

  // Build 52-week (364-day) heatmap grid
  const heatmapGrid = useMemo(() => {
    const byDate = new Map<string, ActivityDay>();
    let maxPlays = 1;
    for (const d of calendarDays) {
      byDate.set(d.dateIso, d);
      if (d.playCount > maxPlays) maxPlays = d.playCount;
    }

    const today = new Date();
    const cells: { dateIso: string; playCount: number; totalListenMs: number; level: number }[] =
      [];
    for (let i = 363; i >= 0; i--) {
      const dt = new Date(today);
      dt.setDate(today.getDate() - i);
      const iso = formatLocalDateIso(dt);
      const entry = byDate.get(iso);
      const plays = entry?.playCount ?? 0;
      const ratio = plays / maxPlays;
      const level =
        plays === 0 ? 0 : ratio < 0.25 ? 1 : ratio < 0.55 ? 2 : ratio < 0.8 ? 3 : 4;
      cells.push({
        dateIso: iso,
        playCount: plays,
        totalListenMs: entry?.totalListenMs ?? 0,
        level,
      });
    }
    return cells;
  }, [calendarDays]);

  const listenDelta = formatDelta(localStats.summaryDelta?.listenMsDeltaPct);
  const playsDelta = formatDelta(localStats.summaryDelta?.playsDeltaPct);

  return (
    <div className="screen-stack" style={{ maxWidth: 1280, margin: "0 auto", width: "100%" }}>
      {/* Editorial Header */}
      <div
        className="screen-header"
        style={{ borderBottom: "1px solid var(--hairline)", paddingBottom: 18 }}
      >
        <div>
          <h1 className="display-heading" style={{ fontSize: 30, margin: 0 }}>
            Stats
          </h1>
          <p className="screen-subtitle tabular-nums" style={{ marginTop: 4 }}>
            {formatDuration(localStats.summary.totalListenMs)} across{" "}
            {localStats.summary.totalPlays.toLocaleString()} plays
          </p>
        </div>

        <div style={{ display: "flex", alignItems: "center", gap: 10, flexWrap: "wrap" }}>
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

          {onOpenShareCard && (
            <button type="button" className="btn btn-primary" onClick={onOpenShareCard}>
              <Share2 size={14} />
              Share Card
            </button>
          )}
        </div>
      </div>

      {/* Unboxed KPI + Delta + Streak + Peak Hour Strip */}
      <section className="editorial-kpi-strip" aria-label="Listening metrics">
        <div className="editorial-kpi-cell">
          <span className="bento-label">Total Listening</span>
          <div style={{ display: "flex", alignItems: "baseline", gap: 8 }}>
            <span className="kpi-value" style={{ fontSize: 24, fontWeight: 700 }}>
              <RollingNumber
                value={localStats.summary.totalListenMs}
                formatter={(n) => formatDuration(n)}
                motionLevel={motionLevel}
              />
            </span>
            {listenDelta && (
              <span
                className="tabular-nums"
                style={{
                  fontSize: 12,
                  fontWeight: 600,
                  color: listenDelta.startsWith("+") ? "var(--accent)" : "var(--ink-secondary)",
                }}
              >
                {listenDelta}
              </span>
            )}
          </div>
        </div>

        <div className="editorial-kpi-cell">
          <span className="bento-label">Total Plays</span>
          <div style={{ display: "flex", alignItems: "baseline", gap: 8 }}>
            <span className="kpi-value" style={{ fontSize: 24, fontWeight: 700 }}>
              <RollingNumber value={localStats.summary.totalPlays} motionLevel={motionLevel} />
            </span>
            {playsDelta && (
              <span
                className="tabular-nums"
                style={{
                  fontSize: 12,
                  fontWeight: 600,
                  color: playsDelta.startsWith("+") ? "var(--accent)" : "var(--ink-secondary)",
                }}
              >
                {playsDelta}
              </span>
            )}
          </div>
        </div>

        <div className="editorial-kpi-cell">
          <span
            className="bento-label"
            style={{ display: "inline-flex", alignItems: "center", gap: 5 }}
          >
            <Flame size={13} style={{ color: "var(--accent)" }} /> Streak
          </span>
          <span className="kpi-value tabular-nums" style={{ fontSize: 24, fontWeight: 700 }}>
            {localStats.streak?.currentDays ?? 0}d
            <span
              style={{
                fontSize: 12,
                fontWeight: 500,
                color: "var(--ink-secondary)",
                marginLeft: 8,
              }}
            >
              best {localStats.streak?.longestDays ?? 0}d
            </span>
          </span>
        </div>

        <div className="editorial-kpi-cell">
          <span
            className="bento-label"
            style={{ display: "inline-flex", alignItems: "center", gap: 5 }}
          >
            <Clock size={13} style={{ color: "var(--accent)" }} /> Peak Hour
          </span>
          <span className="kpi-value tabular-nums" style={{ fontSize: 24, fontWeight: 700 }}>
            {formatHour(localStats.peakHour)}
          </span>
        </div>
      </section>

      {/* Full-Width 52-Week Listening Heatmap Calendar */}
      <section className="editorial-section" style={{ borderTop: "none" }}>
        <div className="section-header" style={{ marginBottom: 12 }}>
          <h3 className="section-title">52-Week Listening Activity</h3>
          <span style={{ fontSize: 12, color: "var(--ink-secondary)" }}>
            Click any day to inspect plays
          </span>
        </div>

        <div
          style={{
            display: "grid",
            gridTemplateRows: "repeat(7, 11px)",
            gridAutoFlow: "column",
            gap: 3,
            overflowX: "auto",
            paddingBottom: 4,
          }}
        >
          {heatmapGrid.map((cell) => {
            const bg =
              cell.level === 0
                ? "var(--hairline)"
                : cell.level === 1
                  ? "rgba(var(--accent-rgb), 0.25)"
                  : cell.level === 2
                    ? "rgba(var(--accent-rgb), 0.48)"
                    : cell.level === 3
                      ? "rgba(var(--accent-rgb), 0.74)"
                      : "var(--accent)";
            return (
              <button
                key={cell.dateIso}
                type="button"
                onClick={() => onInspectDay?.(cell.dateIso)}
                title={`${cell.dateIso}: ${cell.playCount} plays (${formatDuration(cell.totalListenMs)})`}
                aria-label={`${cell.dateIso}: ${cell.playCount} plays`}
                style={{
                  width: 11,
                  height: 11,
                  borderRadius: 3,
                  border: "none",
                  padding: 0,
                  background: bg,
                  cursor: "pointer",
                }}
              />
            );
          })}
        </div>
      </section>

      {/* Side-by-Side 24h Rhythm Chart + 4-Tab Rankings */}
      <div
        style={{
          display: "grid",
          gridTemplateColumns: "minmax(300px, 420px) minmax(0, 1fr)",
          gap: 36,
          alignItems: "start",
          borderTop: "1px solid var(--hairline)",
          paddingTop: 20,
        }}
      >
        {/* Left: 24-Hour Listening Rhythm */}
        <section>
          <div className="section-header" style={{ marginBottom: 14 }}>
            <h3 className="section-title">24-Hour Listening Rhythm</h3>
          </div>
          <AnimatedRhythmChart
            hourlyRhythm={rhythm}
            peakHour={localStats.peakHour}
            motionLevel={motionLevel}
          />
        </section>

        {/* Right: 4-Tab Rankings */}
        <section style={{ borderLeft: "1px solid var(--hairline)", paddingLeft: 28, minWidth: 0 }}>
          <div className="section-header" style={{ marginBottom: 12 }}>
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
            <div style={{ padding: "18px 0", color: "var(--ink-secondary)", fontSize: 13.5 }}>
              No {category} data for this timeframe yet.
            </div>
          ) : (
            <div>
              {items.map((item, idx) => {
                const rank = idx + 1;
                const art = normalizeArtworkSrc(item.artworkBase64);
                const pct = Math.max(4, Math.round((item.totalListenMs / maxListenMs) * 100));
                const delta = item.rankDelta ?? 0;

                return (
                  <div
                    key={`${item.name}-${idx}`}
                    className="editorial-row"
                    role="button"
                    tabIndex={0}
                    style={{ cursor: "pointer" }}
                    onClick={() =>
                      onInspectEntity?.(
                        activeCategoryMeta.entityType,
                        item.name,
                        item.subtitle ?? null
                      )
                    }
                    onKeyDown={(e) => {
                      if (e.key === "Enter" || e.key === " ") {
                        e.preventDefault();
                        onInspectEntity?.(
                          activeCategoryMeta.entityType,
                          item.name,
                          item.subtitle ?? null
                        );
                      }
                    }}
                  >
                    <div
                      className="tabular-nums"
                      style={{
                        width: 34,
                        fontSize: 13,
                        fontWeight: 700,
                        color: rank <= 3 ? "var(--accent)" : "var(--ink-secondary)",
                        display: "flex",
                        flexDirection: "column",
                        alignItems: "center",
                        flexShrink: 0,
                      }}
                    >
                      <span>#{rank}</span>
                      {delta !== 0 && (
                        <span
                          style={{
                            fontSize: 10,
                            display: "inline-flex",
                            alignItems: "center",
                            color: delta > 0 ? "#4CD9A4" : "#FF6B8B",
                          }}
                        >
                          {delta > 0 ? <ArrowUp size={9} /> : <ArrowDown size={9} />}
                          {Math.abs(delta)}
                        </span>
                      )}
                    </div>

                    {art !== null ? (
                      <div
                        className="recent-art"
                        style={{
                          width: 40,
                          height: 40,
                          minWidth: 40,
                          borderRadius: "var(--radius-sm)",
                        }}
                      >
                        <img src={art} alt={item.name} />
                      </div>
                    ) : (
                      category !== "genres" && (
                        <div
                          className="recent-art"
                          style={{
                            width: 40,
                            height: 40,
                            minWidth: 40,
                            borderRadius: "var(--radius-sm)",
                          }}
                        >
                          <Music size={16} />
                        </div>
                      )
                    )}

                    <div className="recent-info" style={{ flex: 1, minWidth: 0 }}>
                      <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
                        <span className="recent-title">{item.name}</span>
                        {item.discoveryTag && (
                          <span
                            style={{
                              display: "inline-flex",
                              alignItems: "center",
                              gap: 4,
                              fontSize: 10.5,
                              fontWeight: 600,
                              padding: "2px 7px",
                              borderRadius: "var(--radius-pill)",
                              background: "rgba(var(--accent-rgb), 0.14)",
                              color: "var(--accent)",
                              whiteSpace: "nowrap",
                            }}
                          >
                            <Sparkles size={10} />
                            {item.discoveryTag}
                          </span>
                        )}
                      </div>
                      {item.subtitle && <div className="recent-sub">{item.subtitle}</div>}
                      <div className="ranked-bar-track" style={{ marginTop: 6 }}>
                        <div className="ranked-bar-fill" style={{ width: `${pct}%` }} />
                      </div>
                    </div>

                    <div className="recent-right">
                      <span className="duration-pill tabular-nums">
                        {formatDuration(item.totalListenMs)}
                      </span>
                      <span className="recent-source tabular-nums">{item.playCount} plays</span>
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </section>
      </div>
    </div>
  );
};
