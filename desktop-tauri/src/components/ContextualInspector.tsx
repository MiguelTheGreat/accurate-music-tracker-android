import React, { useEffect } from "react";
import { motion, AnimatePresence } from "motion/react";
import {
  X,
  Disc3,
  Share2,
  Calendar,
  Award,
  Clock,
  Play,
  SkipForward,
} from "lucide-react";
import {
  formatDuration,
  formatShortTime,
  normalizeArtworkSrc,
  type EntityDrilldown,
  type MotionLevel,
  type RecentListenItem,
} from "../api/tauri";
import { getSpringTransition } from "./motion/MotionPrimitives";

export interface InspectorDayPayload {
  dateYmd: string;
  listens: RecentListenItem[];
}

export interface ContextualInspectorProps {
  open: boolean;
  loading?: boolean;
  drilldown?: EntityDrilldown | null;
  dayPayload?: InspectorDayPayload | null;
  motionLevel?: MotionLevel;
  onClose: () => void;
  onShareCard?: (drilldown: EntityDrilldown) => void;
  onSelectEntity?: (
    entityType: EntityDrilldown["entityType"],
    name: string,
    artist?: string | null
  ) => void;
}

export const ContextualInspector: React.FC<ContextualInspectorProps> = ({
  open,
  loading = false,
  drilldown,
  dayPayload,
  motionLevel = "EXPRESSIVE",
  onClose,
  onShareCard,
  onSelectEntity,
}) => {
  useEffect(() => {
    if (!open) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [open, onClose]);

  const albumCompletionPct = (() => {
    if (!drilldown || drilldown.entityType !== "ALBUM") return null;
    if (typeof drilldown.completionPct === "number" && !Number.isNaN(drilldown.completionPct)) {
      return Math.round(drilldown.completionPct);
    }
    const tracks = drilldown.topTracks.length;
    if (tracks === 0) return null;
    const nonSkipped = drilldown.recentListens.filter((l) => !l.wasSkipped).length;
    const total = drilldown.recentListens.length;
    if (total === 0) return Math.round((1 - drilldown.skipRate) * 100);
    return Math.round((nonSkipped / total) * 100);
  })();

  const isFrontToBack =
    drilldown?.entityType === "ALBUM" &&
    (typeof drilldown.frontToBackCompleted === "boolean"
      ? drilldown.frontToBackCompleted
      : drilldown.topTracks.length >= 4 && (albumCompletionPct ?? 0) >= 85);

  return (
    <AnimatePresence>
      {open && (
        <>
          <motion.div
            key="inspector-backdrop"
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            transition={{ duration: 0.18 }}
            onClick={onClose}
            style={{
              position: "fixed",
              inset: 0,
              background: "rgba(0, 0, 0, 0.36)",
              zIndex: 70,
            }}
          />

          <motion.aside
            key="inspector-drawer"
            role="dialog"
            aria-modal="true"
            aria-label="Contextual Inspector"
            initial={{ x: 420, opacity: 0.4 }}
            animate={{ x: 0, opacity: 1 }}
            exit={{ x: 420, opacity: 0 }}
            transition={getSpringTransition(motionLevel)}
            className="tahoe-glass"
            style={{
              position: "fixed",
              top: 12,
              right: 12,
              bottom: 12,
              width: "min(430px, calc(100vw - 24px))",
              borderRadius: "var(--radius-xl)",
              zIndex: 75,
              display: "flex",
              flexDirection: "column",
              overflow: "hidden",
            }}
          >
            {/* Header */}
            <div
              style={{
                display: "flex",
                alignItems: "center",
                justifyContent: "space-between",
                padding: "16px 20px",
                borderBottom: "1px solid var(--hairline)",
                flexShrink: 0,
              }}
            >
              <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
                {dayPayload ? (
                  <>
                    <Calendar size={16} style={{ color: "var(--accent)" }} />
                    <span
                      className="tabular-nums tnum"
                      style={{
                        fontSize: 12,
                        fontWeight: 600,
                        letterSpacing: "0.04em",
                        textTransform: "uppercase",
                        color: "var(--ink-secondary)",
                      }}
                    >
                      Day Log · {dayPayload.dateYmd}
                    </span>
                  </>
                ) : (
                  <span
                    style={{
                      fontSize: 12,
                      fontWeight: 600,
                      letterSpacing: "0.06em",
                      textTransform: "uppercase",
                      color: "var(--ink-secondary)",
                    }}
                  >
                    {drilldown ? `${drilldown.entityType} Inspector` : "Inspector"}
                  </span>
                )}
              </div>

              <div style={{ display: "flex", alignItems: "center", gap: 6 }}>
                {drilldown && onShareCard && (
                  <button
                    type="button"
                    onClick={() => onShareCard(drilldown)}
                    style={{
                      display: "inline-flex",
                      alignItems: "center",
                      gap: 6,
                      height: 30,
                      padding: "0 11px",
                      borderRadius: "var(--radius-pill)",
                      border: "1px solid rgba(var(--accent-rgb), 0.36)",
                      background: "rgba(var(--accent-rgb), 0.14)",
                      color: "var(--accent)",
                      fontFamily: "var(--font-sans)",
                      fontSize: 12,
                      fontWeight: 600,
                      cursor: "pointer",
                    }}
                  >
                    <Share2 size={13} />
                    <span>Share Card</span>
                  </button>
                )}

                <button
                  type="button"
                  onClick={onClose}
                  aria-label="Close Inspector"
                  style={{
                    width: 30,
                    height: 30,
                    borderRadius: "var(--radius-pill)",
                    border: "1px solid var(--hairline)",
                    background: "rgba(255, 255, 255, 0.05)",
                    color: "var(--ink-secondary)",
                    display: "inline-flex",
                    alignItems: "center",
                    justifyContent: "center",
                    cursor: "pointer",
                  }}
                >
                  <X size={15} />
                </button>
              </div>
            </div>

            {/* Scrollable Body */}
            <div
              style={{
                flex: 1,
                overflowY: "auto",
                padding: "20px",
                display: "flex",
                flexDirection: "column",
                gap: 20,
              }}
            >
              {loading && (
                <div
                  style={{
                    padding: "40px 0",
                    textAlign: "center",
                    color: "var(--ink-secondary)",
                    fontSize: 13,
                  }}
                >
                  Loading archive details...
                </div>
              )}

              {!loading && drilldown && (
                <>
                  {/* Hero Entity Header */}
                  <div style={{ display: "flex", gap: 16, alignItems: "center" }}>
                    <div
                      style={{
                        width: 84,
                        height: 84,
                        borderRadius: "var(--radius-art)",
                        overflow: "hidden",
                        flexShrink: 0,
                        background: "rgba(var(--accent-rgb), 0.14)",
                        border: "1px solid var(--hairline-strong)",
                        display: "flex",
                        alignItems: "center",
                        justifyContent: "center",
                      }}
                    >
                      {normalizeArtworkSrc(drilldown.artworkBase64) ? (
                        <img
                          src={normalizeArtworkSrc(drilldown.artworkBase64)!}
                          alt={drilldown.name}
                          style={{ width: "100%", height: "100%", objectFit: "cover" }}
                        />
                      ) : (
                        <Disc3 size={30} style={{ color: "var(--ink-secondary)" }} />
                      )}
                    </div>

                    <div style={{ minWidth: 0, flex: 1 }}>
                      <h2
                        className="font-display display-heading"
                        style={{
                          margin: 0,
                          fontSize: 22,
                          fontWeight: 600,
                          color: "var(--ink-primary)",
                          wordBreak: "break-word",
                        }}
                      >
                        {drilldown.name}
                      </h2>
                      {drilldown.subtitle && (
                        <div
                          style={{
                            marginTop: 4,
                            fontSize: 13,
                            color: "var(--ink-secondary)",
                          }}
                        >
                          {drilldown.subtitle}
                        </div>
                      )}

                      {drilldown.entityType === "ALBUM" && albumCompletionPct !== null && (
                        <div
                          style={{
                            marginTop: 10,
                            display: "flex",
                            flexWrap: "wrap",
                            alignItems: "center",
                            gap: 8,
                          }}
                        >
                          {isFrontToBack && (
                            <span
                              style={{
                                display: "inline-flex",
                                alignItems: "center",
                                gap: 5,
                                padding: "3px 9px",
                                borderRadius: "var(--radius-pill)",
                                background: "rgba(var(--accent-rgb), 0.18)",
                                border: "1px solid rgba(var(--accent-rgb), 0.42)",
                                color: "var(--accent)",
                                fontSize: 11,
                                fontWeight: 600,
                              }}
                            >
                              <Award size={12} />
                              Front-to-Back
                            </span>
                          )}
                          <span
                            className="tabular-nums tnum"
                            style={{
                              fontSize: 11,
                              fontWeight: 600,
                              color: "var(--ink-secondary)",
                              padding: "3px 9px",
                              borderRadius: "var(--radius-pill)",
                              border: "1px solid var(--hairline)",
                            }}
                          >
                            {albumCompletionPct}% completion
                          </span>
                        </div>
                      )}
                    </div>
                  </div>

                  {/* KPI Strip */}
                  <div
                    style={{
                      display: "grid",
                      gridTemplateColumns: "repeat(3, minmax(0, 1fr))",
                      borderTop: "1px solid var(--hairline)",
                      borderBottom: "1px solid var(--hairline)",
                    }}
                  >
                    <div
                      style={{
                        padding: "12px 10px",
                        borderRight: "1px solid var(--hairline)",
                      }}
                    >
                      <div
                        style={{
                          fontSize: 11,
                          color: "var(--ink-secondary)",
                          display: "flex",
                          alignItems: "center",
                          gap: 4,
                        }}
                      >
                        <Clock size={11} /> Playtime
                      </div>
                      <div
                        className="tabular-nums tnum"
                        style={{
                          marginTop: 4,
                          fontSize: 16,
                          fontWeight: 700,
                          color: "var(--ink-primary)",
                        }}
                      >
                        {formatDuration(drilldown.totalListenMs)}
                      </div>
                    </div>

                    <div
                      style={{
                        padding: "12px 10px",
                        borderRight: "1px solid var(--hairline)",
                      }}
                    >
                      <div
                        style={{
                          fontSize: 11,
                          color: "var(--ink-secondary)",
                          display: "flex",
                          alignItems: "center",
                          gap: 4,
                        }}
                      >
                        <Play size={11} /> Plays
                      </div>
                      <div
                        className="tabular-nums tnum"
                        style={{
                          marginTop: 4,
                          fontSize: 16,
                          fontWeight: 700,
                          color: "var(--ink-primary)",
                        }}
                      >
                        {drilldown.totalPlays.toLocaleString()}
                      </div>
                    </div>

                    <div style={{ padding: "12px 10px" }}>
                      <div
                        style={{
                          fontSize: 11,
                          color: "var(--ink-secondary)",
                          display: "flex",
                          alignItems: "center",
                          gap: 4,
                        }}
                      >
                        <SkipForward size={11} /> Skip Rate
                      </div>
                      <div
                        className="tabular-nums tnum"
                        style={{
                          marginTop: 4,
                          fontSize: 16,
                          fontWeight: 700,
                          color: "var(--ink-primary)",
                        }}
                      >
                        {Math.round(drilldown.skipRate * 100)}%
                      </div>
                    </div>
                  </div>

                  {/* Sub-items (Top Tracks) */}
                  {drilldown.topTracks.length > 0 && (
                    <section>
                      <h3
                        style={{
                          margin: "0 0 8px",
                          fontSize: 11,
                          fontWeight: 600,
                          letterSpacing: "0.06em",
                          textTransform: "uppercase",
                          color: "var(--ink-secondary)",
                        }}
                      >
                        {drilldown.entityType === "ALBUM"
                          ? "Tracks on Album"
                          : "Top Tracks"}
                      </h3>
                      <div>
                        {drilldown.topTracks.map((t, idx) => (
                          <div
                            key={`${t.name}-${idx}`}
                            className="editorial-row"
                            onClick={() =>
                              onSelectEntity?.("TRACK", t.name, t.subtitle ?? drilldown.subtitle)
                            }
                            style={{
                              cursor: onSelectEntity ? "pointer" : "default",
                              padding: "9px 4px",
                            }}
                          >
                            <span
                              className="tabular-nums tnum"
                              style={{
                                width: 20,
                                fontSize: 12,
                                color: "var(--ink-secondary)",
                                textAlign: "right",
                                flexShrink: 0,
                              }}
                            >
                              {idx + 1}
                            </span>
                            <div style={{ minWidth: 0, flex: 1 }}>
                              <div
                                style={{
                                  fontSize: 13,
                                  fontWeight: 600,
                                  color: "var(--ink-primary)",
                                  whiteSpace: "nowrap",
                                  overflow: "hidden",
                                  textOverflow: "ellipsis",
                                }}
                              >
                                {t.name}
                              </div>
                              {t.subtitle && (
                                <div
                                  style={{
                                    fontSize: 11,
                                    color: "var(--ink-secondary)",
                                    whiteSpace: "nowrap",
                                    overflow: "hidden",
                                    textOverflow: "ellipsis",
                                  }}
                                >
                                  {t.subtitle}
                                </div>
                              )}
                            </div>
                            <span
                              className="tabular-nums tnum"
                              style={{
                                fontSize: 12,
                                color: "var(--ink-secondary)",
                                flexShrink: 0,
                              }}
                            >
                              {t.playCount}× · {formatDuration(t.totalListenMs)}
                            </span>
                          </div>
                        ))}
                      </div>
                    </section>
                  )}

                  {/* Recent Plays (Read-Only Immutable Archive) */}
                  {drilldown.recentListens.length > 0 && (
                    <section>
                      <h3
                        style={{
                          margin: "0 0 8px",
                          fontSize: 11,
                          fontWeight: 600,
                          letterSpacing: "0.06em",
                          textTransform: "uppercase",
                          color: "var(--ink-secondary)",
                        }}
                      >
                        Recent Plays
                      </h3>
                      <div>
                        {drilldown.recentListens.slice(0, 15).map((item) => (
                          <div
                            key={item.id}
                            className="editorial-row"
                            style={{ padding: "8px 4px" }}
                          >
                            <div style={{ minWidth: 0, flex: 1 }}>
                              <div
                                style={{
                                  fontSize: 13,
                                  fontWeight: 500,
                                  color: "var(--ink-primary)",
                                  whiteSpace: "nowrap",
                                  overflow: "hidden",
                                  textOverflow: "ellipsis",
                                }}
                              >
                                {item.title}
                              </div>
                              <div
                                className="tabular-nums tnum"
                                style={{
                                  fontSize: 11,
                                  color: "var(--ink-secondary)",
                                  marginTop: 2,
                                }}
                              >
                                {item.sourceAppName || item.sourceApp} ·{" "}
                                {formatDuration(item.listenDurationMs)}
                                {item.wasSkipped ? " · Skipped" : ""}
                              </div>
                            </div>
                            <span
                              className="tabular-nums tnum"
                              style={{
                                fontSize: 11,
                                color: "var(--ink-secondary)",
                                flexShrink: 0,
                              }}
                            >
                              {formatShortTime(item.playedAt)}
                            </span>
                          </div>
                        ))}
                      </div>
                    </section>
                  )}
                </>
              )}

              {!loading && !drilldown && dayPayload && (
                <>
                  <div>
                    <h2
                      className="font-display display-heading"
                      style={{ margin: 0, fontSize: 24, fontWeight: 600 }}
                    >
                      {dayPayload.dateYmd}
                    </h2>
                    <p
                      className="tabular-nums tnum"
                      style={{
                        margin: "6px 0 0",
                        fontSize: 13,
                        color: "var(--ink-secondary)",
                      }}
                    >
                      {dayPayload.listens.length} recorded{" "}
                      {dayPayload.listens.length === 1 ? "play" : "plays"} ·{" "}
                      {formatDuration(
                        dayPayload.listens.reduce(
                          (acc, l) => acc + Math.max(0, l.listenDurationMs),
                          0
                        )
                      )}
                    </p>
                  </div>

                  {dayPayload.listens.length === 0 ? (
                    <div
                      style={{
                        padding: "32px 0",
                        textAlign: "center",
                        color: "var(--ink-secondary)",
                        fontSize: 13,
                      }}
                    >
                      No listening sessions recorded on this day.
                    </div>
                  ) : (
                    <div>
                      {dayPayload.listens.map((item) => {
                        const art = normalizeArtworkSrc(item.artworkBase64);
                        return (
                          <div
                            key={item.id}
                            className="editorial-row"
                            onClick={() =>
                              onSelectEntity?.("TRACK", item.title, item.artist)
                            }
                            style={{
                              cursor: onSelectEntity ? "pointer" : "default",
                              padding: "10px 4px",
                            }}
                          >
                            <div
                              style={{
                                width: 38,
                                height: 38,
                                borderRadius: "var(--radius-sm)",
                                overflow: "hidden",
                                flexShrink: 0,
                                background: "rgba(var(--accent-rgb), 0.12)",
                                display: "flex",
                                alignItems: "center",
                                justifyContent: "center",
                              }}
                            >
                              {art ? (
                                <img
                                  src={art}
                                  alt={item.title}
                                  style={{
                                    width: "100%",
                                    height: "100%",
                                    objectFit: "cover",
                                  }}
                                />
                              ) : (
                                <Disc3
                                  size={16}
                                  style={{ color: "var(--ink-secondary)" }}
                                />
                              )}
                            </div>
                            <div style={{ minWidth: 0, flex: 1 }}>
                              <div
                                style={{
                                  fontSize: 13,
                                  fontWeight: 600,
                                  color: "var(--ink-primary)",
                                  whiteSpace: "nowrap",
                                  overflow: "hidden",
                                  textOverflow: "ellipsis",
                                }}
                              >
                                {item.title}
                              </div>
                              <div
                                style={{
                                  fontSize: 12,
                                  color: "var(--ink-secondary)",
                                  whiteSpace: "nowrap",
                                  overflow: "hidden",
                                  textOverflow: "ellipsis",
                                }}
                              >
                                {item.artist} · {formatDuration(item.listenDurationMs)}
                                {item.wasSkipped ? " · Skipped" : ""}
                              </div>
                            </div>
                            <span
                              className="tabular-nums tnum"
                              style={{
                                fontSize: 11,
                                color: "var(--ink-secondary)",
                                flexShrink: 0,
                              }}
                            >
                              {formatShortTime(item.playedAt)}
                            </span>
                          </div>
                        );
                      })}
                    </div>
                  )}
                </>
              )}
            </div>
          </motion.aside>
        </>
      )}
    </AnimatePresence>
  );
};
