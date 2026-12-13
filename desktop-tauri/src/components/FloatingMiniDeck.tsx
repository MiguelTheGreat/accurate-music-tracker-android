import React, { useEffect, useState } from "react";
import { motion, AnimatePresence } from "motion/react";
import {
  Play,
  Pause,
  SkipBack,
  SkipForward,
  Maximize2,
  Disc3,
} from "lucide-react";
import {
  formatClock,
  normalizeArtworkSrc,
  skipNext,
  skipPrevious,
  togglePlayPause,
  type MotionLevel,
  type TrackingSnapshot,
} from "../api/tauri";
import type { NavTab } from "./NavigationRail";
import { getSpringTransition } from "./motion/MotionPrimitives";

export interface FloatingMiniDeckProps {
  activeTab: NavTab;
  snapshot: TrackingSnapshot;
  livePositionMs?: number;
  motionLevel?: MotionLevel;
  onOpenHome: () => void;
  onOpenAmbientStage?: () => void;
}

export const FloatingMiniDeck: React.FC<FloatingMiniDeckProps> = ({
  activeTab,
  snapshot,
  livePositionMs,
  motionLevel = "EXPRESSIVE",
  onOpenHome,
  onOpenAmbientStage,
}) => {
  const [fallbackPosMs, setFallbackPosMs] = useState(snapshot.positionMs);
  const hasExternalPos = livePositionMs !== undefined;

  useEffect(() => {
    if (hasExternalPos) return;
    setFallbackPosMs(snapshot.positionMs);
  }, [hasExternalPos, snapshot.positionMs, snapshot.title, snapshot.status]);

  useEffect(() => {
    if (hasExternalPos || snapshot.status !== "PLAYING") return;
    const id = window.setInterval(() => {
      setFallbackPosMs((prev) => {
        const next = prev + 1000;
        return snapshot.durationMs > 0 ? Math.min(next, snapshot.durationMs) : next;
      });
    }, 1000);
    return () => window.clearInterval(id);
  }, [hasExternalPos, snapshot.status, snapshot.durationMs]);

  const hasTrack = Boolean(snapshot.title);
  const visible = activeTab !== "home" && hasTrack;
  const isPlaying = snapshot.status === "PLAYING";
  const artSrc = normalizeArtworkSrc(snapshot.artworkBase64);
  const posMs = livePositionMs ?? fallbackPosMs;
  const durMs = Math.max(0, snapshot.durationMs);
  const progressPct = durMs > 0 ? Math.min(100, (posMs / durMs) * 100) : 0;

  return (
    <AnimatePresence>
      {visible && (
        <div
          key="floating-mini-deck-wrapper"
          style={{
            position: "fixed",
            left: 0,
            right: 0,
            bottom: 20,
            display: "flex",
            justifyContent: "center",
            pointerEvents: "none",
            zIndex: 55,
          }}
        >
          <motion.div
            key="floating-mini-deck"
            initial={{ y: 36, opacity: 0, scale: 0.96 }}
            animate={{ y: 0, opacity: 1, scale: 1 }}
            exit={{ y: 36, opacity: 0, scale: 0.96 }}
            transition={getSpringTransition(motionLevel)}
            style={{
              pointerEvents: "auto",
              width: "min(620px, calc(100vw - 40px))",
            }}
          >
          <div
            className="tahoe-glass"
            style={{
              borderRadius: "var(--radius-xl)",
              padding: "10px 14px",
              display: "flex",
              alignItems: "center",
              gap: 12,
              overflow: "hidden",
            }}
          >
            {/* Subtle bottom progress hairline */}
            <div
              aria-hidden="true"
              style={{
                position: "absolute",
                left: 16,
                right: 16,
                bottom: 0,
                height: 2,
                background: "rgba(255, 255, 255, 0.08)",
                borderRadius: 2,
                overflow: "hidden",
              }}
            >
              <div
                style={{
                  width: `${progressPct}%`,
                  height: "100%",
                  background: "var(--accent)",
                  transition: "width 250ms linear",
                }}
              />
            </div>

            {/* Clickable Artwork + Track Info -> Opens Home */}
            <button
              type="button"
              onClick={onOpenHome}
              title="Open Now Playing"
              style={{
                display: "flex",
                alignItems: "center",
                gap: 12,
                flex: 1,
                minWidth: 0,
                border: "none",
                background: "transparent",
                padding: 0,
                textAlign: "left",
                cursor: "pointer",
              }}
            >
              <div
                style={{
                  width: 44,
                  height: 44,
                  borderRadius: "var(--radius-sm)",
                  overflow: "hidden",
                  flexShrink: 0,
                  background: "rgba(var(--accent-rgb), 0.14)",
                  border: "1px solid var(--hairline)",
                  display: "flex",
                  alignItems: "center",
                  justifyContent: "center",
                }}
              >
                {artSrc ? (
                  <img
                    src={artSrc}
                    alt={snapshot.title ?? "Artwork"}
                    style={{ width: "100%", height: "100%", objectFit: "cover" }}
                  />
                ) : (
                  <Disc3 size={20} style={{ color: "var(--ink-secondary)" }} />
                )}
              </div>

              <div style={{ minWidth: 0, flex: 1 }}>
                <div
                  className="font-display"
                  style={{
                    fontFamily: "var(--font-display)",
                    fontSize: 14,
                    fontWeight: 600,
                    color: "var(--ink-primary)",
                    whiteSpace: "nowrap",
                    overflow: "hidden",
                    textOverflow: "ellipsis",
                  }}
                >
                  {snapshot.title}
                </div>
                <div
                  style={{
                    fontFamily: "var(--font-sans)",
                    fontSize: 12,
                    color: "var(--ink-secondary)",
                    whiteSpace: "nowrap",
                    overflow: "hidden",
                    textOverflow: "ellipsis",
                    marginTop: 2,
                  }}
                >
                  {snapshot.artist || "Unknown Artist"}
                </div>
              </div>
            </button>

            {/* Live tabular-nums clock */}
            <div
              className="tabular-nums tnum"
              style={{
                fontSize: 12,
                fontWeight: 500,
                color: "var(--ink-secondary)",
                flexShrink: 0,
                paddingRight: 4,
              }}
            >
              {formatClock(posMs)}
              {durMs > 0 ? ` / ${formatClock(durMs)}` : ""}
            </div>

            {/* Transport Controls */}
            <div style={{ display: "flex", alignItems: "center", gap: 4, flexShrink: 0 }}>
              <button
                type="button"
                onClick={() => skipPrevious().catch(() => {})}
                aria-label="Previous track"
                title="Previous"
                style={{
                  width: 32,
                  height: 32,
                  borderRadius: "var(--radius-pill)",
                  border: "none",
                  background: "transparent",
                  color: "var(--ink-primary)",
                  display: "inline-flex",
                  alignItems: "center",
                  justifyContent: "center",
                  cursor: "pointer",
                }}
              >
                <SkipBack size={16} />
              </button>
              <button
                type="button"
                onClick={() => togglePlayPause().catch(() => {})}
                aria-label={isPlaying ? "Pause" : "Play"}
                title={isPlaying ? "Pause" : "Play"}
                style={{
                  width: 36,
                  height: 36,
                  borderRadius: "var(--radius-pill)",
                  border: "none",
                  background: "var(--accent)",
                  color: "var(--accent-ink)",
                  display: "inline-flex",
                  alignItems: "center",
                  justifyContent: "center",
                  cursor: "pointer",
                }}
              >
                {isPlaying ? <Pause size={16} /> : <Play size={16} style={{ marginLeft: 2 }} />}
              </button>
              <button
                type="button"
                onClick={() => skipNext().catch(() => {})}
                aria-label="Next track"
                title="Next"
                style={{
                  width: 32,
                  height: 32,
                  borderRadius: "var(--radius-pill)",
                  border: "none",
                  background: "transparent",
                  color: "var(--ink-primary)",
                  display: "inline-flex",
                  alignItems: "center",
                  justifyContent: "center",
                  cursor: "pointer",
                }}
              >
                <SkipForward size={16} />
              </button>

              {onOpenAmbientStage && (
                <button
                  type="button"
                  onClick={onOpenAmbientStage}
                  aria-label="Open Ambient Stage"
                  title="Ambient Stage (F11)"
                  style={{
                    width: 32,
                    height: 32,
                    borderRadius: "var(--radius-pill)",
                    border: "1px solid var(--hairline)",
                    background: "rgba(255, 255, 255, 0.04)",
                    color: "var(--ink-secondary)",
                    display: "inline-flex",
                    alignItems: "center",
                    justifyContent: "center",
                    cursor: "pointer",
                    marginLeft: 4,
                  }}
                >
                  <Maximize2 size={14} />
                </button>
              )}
            </div>
          </div>
          </motion.div>
        </div>
      )}
    </AnimatePresence>
  );
};
