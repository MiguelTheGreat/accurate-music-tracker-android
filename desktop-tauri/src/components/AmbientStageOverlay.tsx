import React, { useEffect, useRef, useState } from "react";
import { motion, AnimatePresence } from "motion/react";
import { Play, Pause, SkipBack, SkipForward, X } from "lucide-react";
import { getCurrentWindow } from "@tauri-apps/api/window";
import {
  formatClock,
  isTauriRuntime,
  normalizeArtworkSrc,
  skipNext,
  skipPrevious,
  togglePlayPause,
  type MotionLevel,
  type StageStyle,
  type TrackingSnapshot,
} from "../api/tauri";
import { StageArtworkCard, getSpringTransition } from "./motion/MotionPrimitives";

export interface AmbientStageOverlayProps {
  open: boolean;
  snapshot: TrackingSnapshot;
  livePositionMs?: number;
  stageStyle?: StageStyle;
  motionLevel?: MotionLevel;
  onClose: () => void;
}

export const AmbientStageOverlay: React.FC<AmbientStageOverlayProps> = ({
  open,
  snapshot,
  livePositionMs,
  stageStyle = "GALLERY",
  motionLevel = "EXPRESSIVE",
  onClose,
}) => {
  const [controlsVisible, setControlsVisible] = useState(true);
  const idleTimerRef = useRef<number | null>(null);
  const enteredFullscreenRef = useRef(false);
  const onCloseRef = useRef(onClose);
  onCloseRef.current = onClose;

  // Effect 1: Enter/exit native fullscreen strictly once per open/close transition
  useEffect(() => {
    if (!isTauriRuntime()) return;
    if (open) {
      if (!enteredFullscreenRef.current) {
        enteredFullscreenRef.current = true;
        getCurrentWindow().setFullscreen(true).catch(() => {});
      }
    } else if (enteredFullscreenRef.current) {
      enteredFullscreenRef.current = false;
      getCurrentWindow().setFullscreen(false).catch(() => {});
    }
  }, [open]);

  // Ensure fullscreen is exited if the component unmounts while open
  useEffect(() => {
    return () => {
      if (enteredFullscreenRef.current && isTauriRuntime()) {
        enteredFullscreenRef.current = false;
        getCurrentWindow().setFullscreen(false).catch(() => {});
      }
    };
  }, []);

  // Effect 2: Stage keyboard shortcuts (Escape & Space; F11 is handled globally in App.tsx)
  useEffect(() => {
    if (!open) return;

    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        e.preventDefault();
        onCloseRef.current();
      } else if (e.key === " ") {
        e.preventDefault();
        togglePlayPause().catch(() => {});
      }
    };

    window.addEventListener("keydown", onKeyDown);
    return () => {
      window.removeEventListener("keydown", onKeyDown);
    };
  }, [open]);

  const bumpControls = () => {
    setControlsVisible(true);
    if (idleTimerRef.current !== null) {
      window.clearTimeout(idleTimerRef.current);
    }
    idleTimerRef.current = window.setTimeout(() => {
      setControlsVisible(false);
    }, 3200);
  };

  useEffect(() => {
    if (!open) return;
    bumpControls();
    return () => {
      if (idleTimerRef.current !== null) {
        window.clearTimeout(idleTimerRef.current);
      }
    };
  }, [open]);

  const artSrc = normalizeArtworkSrc(snapshot.artworkBase64);
  const isPlaying = snapshot.status === "PLAYING";
  const posMs = livePositionMs ?? snapshot.positionMs;
  const durMs = Math.max(0, snapshot.durationMs);
  const progressPct = durMs > 0 ? Math.min(100, (posMs / durMs) * 100) : 0;

  return (
    <AnimatePresence>
      {open && (
        <motion.div
          key="ambient-stage-overlay"
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.25 }}
          onMouseMove={bumpControls}
          style={{
            position: "fixed",
            inset: 0,
            zIndex: 100,
            backgroundColor: "var(--bg-canvas)",
            display: "flex",
            flexDirection: "column",
            alignItems: "center",
            justifyContent: "center",
            padding: "48px 32px",
            overflow: "hidden",
            cursor: controlsVisible ? "default" : "none",
          }}
        >
          {/* Breathing Chromatic Wash */}
          <motion.div
            aria-hidden="true"
            animate={
              motionLevel === "REDUCED"
                ? undefined
                : {
                    scale: [1, 1.08, 1],
                    opacity: [0.75, 1, 0.75],
                  }
            }
            transition={{
              duration: 10,
              repeat: Infinity,
              ease: "easeInOut",
            }}
            style={{
              position: "absolute",
              inset: "-10%",
              pointerEvents: "none",
              backgroundImage:
                "radial-gradient(62% 55% at 25% 25%, rgba(var(--accent-rgb), 0.36), transparent 68%), radial-gradient(58% 52% at 78% 72%, rgba(var(--accent2-rgb), 0.28), transparent 66%)",
            }}
          />

          {/* Top-right Close Button (auto-hides on idle) */}
          <motion.button
            type="button"
            onClick={onClose}
            aria-label="Exit Ambient Stage"
            animate={{ opacity: controlsVisible ? 1 : 0 }}
            transition={{ duration: 0.2 }}
            className="tahoe-glass"
            style={{
              position: "absolute",
              top: 24,
              right: 24,
              height: 38,
              padding: "0 14px",
              borderRadius: "var(--radius-pill)",
              color: "var(--ink-primary)",
              display: "inline-flex",
              alignItems: "center",
              gap: 8,
              fontFamily: "var(--font-sans)",
              fontSize: 13,
              fontWeight: 500,
              cursor: "pointer",
              pointerEvents: controlsVisible ? "auto" : "none",
            }}
          >
            <X size={15} />
            <span>Exit Stage (Esc)</span>
          </motion.button>

          {/* Centerpiece */}
          <motion.div
            initial={{ y: 20, scale: 0.96 }}
            animate={{ y: 0, scale: 1 }}
            transition={getSpringTransition(motionLevel)}
            style={{
              position: "relative",
              zIndex: 2,
              display: "flex",
              flexDirection: "column",
              alignItems: "center",
              textAlign: "center",
              maxWidth: 680,
              width: "100%",
              gap: 28,
            }}
          >
            <StageArtworkCard
              artworkSrc={artSrc}
              title={snapshot.title}
              isPlaying={isPlaying}
              stageStyle={stageStyle}
              motionLevel={motionLevel}
              size={300}
            />

            <div style={{ width: "100%" }}>
              <h1
                className="font-display display-heading"
                style={{
                  margin: 0,
                  fontSize: "clamp(30px, 4.2vw, 48px)",
                  fontWeight: 600,
                  color: "var(--ink-primary)",
                }}
              >
                {snapshot.title || "Waiting for Music"}
              </h1>
              <p
                style={{
                  margin: "10px 0 0",
                  fontSize: 18,
                  color: "var(--ink-secondary)",
                }}
              >
                {snapshot.artist || "Start playing on any tracked app"}
                {snapshot.album ? ` · ${snapshot.album}` : ""}
              </p>
            </div>

            {/* Progress Bar + Live Clock */}
            <div style={{ width: "min(480px, 100%)" }}>
              <div
                style={{
                  width: "100%",
                  height: 4,
                  borderRadius: 4,
                  background: "rgba(255, 255, 255, 0.14)",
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
              <div
                className="tabular-nums tnum"
                style={{
                  display: "flex",
                  justifyContent: "space-between",
                  marginTop: 8,
                  fontSize: 13,
                  color: "var(--ink-secondary)",
                }}
              >
                <span>{formatClock(posMs)}</span>
                <span>{formatClock(durMs)}</span>
              </div>
            </div>

            {/* Auto-hiding Transport Controls */}
            <motion.div
              animate={{ opacity: controlsVisible ? 1 : 0, y: controlsVisible ? 0 : 10 }}
              transition={{ duration: 0.22 }}
              className="tahoe-glass"
              style={{
                display: "inline-flex",
                alignItems: "center",
                gap: 12,
                padding: "10px 18px",
                borderRadius: "var(--radius-pill)",
                pointerEvents: controlsVisible ? "auto" : "none",
              }}
            >
              <button
                type="button"
                onClick={() => skipPrevious().catch(() => {})}
                aria-label="Previous"
                style={{
                  width: 40,
                  height: 40,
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
                <SkipBack size={20} />
              </button>
              <button
                type="button"
                onClick={() => togglePlayPause().catch(() => {})}
                aria-label={isPlaying ? "Pause" : "Play"}
                style={{
                  width: 52,
                  height: 52,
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
                {isPlaying ? <Pause size={22} /> : <Play size={22} style={{ marginLeft: 3 }} />}
              </button>
              <button
                type="button"
                onClick={() => skipNext().catch(() => {})}
                aria-label="Next"
                style={{
                  width: 40,
                  height: 40,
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
                <SkipForward size={20} />
              </button>
            </motion.div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
};
