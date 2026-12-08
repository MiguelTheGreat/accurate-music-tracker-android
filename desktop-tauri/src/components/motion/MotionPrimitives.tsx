import React, { useEffect, useMemo, useRef, useState } from "react";
import {
  motion,
  useMotionValue,
  useSpring,
  useTransform,
  type Transition,
} from "motion/react";
import { Disc3 } from "lucide-react";
import { formatDuration, type MotionLevel, type StageStyle } from "../../api/tauri";

// ---------------------------------------------------------------------------
// Spring Transition Helper
// ---------------------------------------------------------------------------

export function getSpringTransition(motionLevel: MotionLevel = "EXPRESSIVE"): Transition {
  if (motionLevel === "REDUCED") {
    return { duration: 0.01 };
  }
  if (motionLevel === "SUBTLE") {
    return { type: "spring", stiffness: 320, damping: 34, mass: 0.9 };
  }
  return { type: "spring", stiffness: 260, damping: 24, mass: 0.85 };
}

// ---------------------------------------------------------------------------
// RollingNumber — Smooth spring-animated numeric display with tabular-nums
// ---------------------------------------------------------------------------

export interface RollingNumberProps {
  value: number;
  formatter?: (n: number) => string;
  motionLevel?: MotionLevel;
  className?: string;
}

export const RollingNumber: React.FC<RollingNumberProps> = ({
  value,
  formatter = (n) => Math.round(n).toLocaleString(),
  motionLevel = "EXPRESSIVE",
  className,
}) => {
  const springConfig = useMemo(() => {
    if (motionLevel === "REDUCED") return { stiffness: 1000, damping: 100 };
    if (motionLevel === "SUBTLE") return { stiffness: 180, damping: 28 };
    return { stiffness: 140, damping: 20 };
  }, [motionLevel]);

  const mv = useMotionValue(value);
  const smooth = useSpring(mv, springConfig);
  const [display, setDisplay] = useState(() => formatter(value));

  useEffect(() => {
    if (motionLevel === "REDUCED") {
      setDisplay(formatter(value));
      return;
    }
    mv.set(value);
  }, [value, motionLevel, mv, formatter]);

  useEffect(() => {
    const unsubscribe = smooth.on("change", (latest) => {
      setDisplay(formatter(latest));
    });
    return unsubscribe;
  }, [smooth, formatter]);

  return (
    <span
      className={`tabular-nums ${className ?? ""}`.trim()}
      style={{ fontVariantNumeric: "tabular-nums" }}
    >
      {display}
    </span>
  );
};

// ---------------------------------------------------------------------------
// StageArtworkCard — GALLERY | VINYL | SLEEVE + subtle 3D hover tilt
// ---------------------------------------------------------------------------

export interface StageArtworkCardProps {
  artworkSrc: string | null;
  title?: string | null;
  isPlaying?: boolean;
  stageStyle?: StageStyle;
  motionLevel?: MotionLevel;
  size?: number;
  className?: string;
}

export const StageArtworkCard: React.FC<StageArtworkCardProps> = ({
  artworkSrc,
  title,
  isPlaying = false,
  stageStyle = "GALLERY",
  motionLevel = "EXPRESSIVE",
  size = 164,
  className,
}) => {
  const containerRef = useRef<HTMLDivElement>(null);
  const tiltX = useMotionValue(0);
  const tiltY = useMotionValue(0);

  const rotateX = useSpring(useTransform(tiltY, [-0.5, 0.5], [7, -7]), {
    stiffness: 220,
    damping: 22,
  });
  const rotateY = useSpring(useTransform(tiltX, [-0.5, 0.5], [-7, 7]), {
    stiffness: 220,
    damping: 22,
  });

  const handlePointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (motionLevel !== "EXPRESSIVE" || !containerRef.current) return;
    const rect = containerRef.current.getBoundingClientRect();
    const nx = (e.clientX - rect.left) / rect.width - 0.5;
    const ny = (e.clientY - rect.top) / rect.height - 0.5;
    tiltX.set(nx);
    tiltY.set(ny);
  };

  const handlePointerLeave = () => {
    tiltX.set(0);
    tiltY.set(0);
  };

  const isVinyl = stageStyle === "VINYL";
  const isSleeve = stageStyle === "SLEEVE";
  const shouldSpin = isVinyl && isPlaying && motionLevel !== "REDUCED";

  return (
    <div
      ref={containerRef}
      onPointerMove={handlePointerMove}
      onPointerLeave={handlePointerLeave}
      className={className}
      style={{
        position: "relative",
        width: isVinyl ? size + Math.round(size * 0.28) : size,
        height: size,
        perspective: 900,
        flexShrink: 0,
      }}
    >
      {isVinyl && (
        <motion.div
          aria-hidden="true"
          animate={
            shouldSpin
              ? { rotate: 360, x: Math.round(size * 0.24) }
              : { rotate: 0, x: Math.round(size * 0.14) }
          }
          transition={
            shouldSpin
              ? {
                  rotate: { repeat: Infinity, duration: 7.5, ease: "linear" },
                  x: getSpringTransition(motionLevel),
                }
              : getSpringTransition(motionLevel)
          }
          style={{
            position: "absolute",
            top: Math.round(size * 0.04),
            left: 0,
            width: Math.round(size * 0.92),
            height: Math.round(size * 0.92),
            borderRadius: "50%",
            background:
              "radial-gradient(circle at center, var(--accent) 0%, var(--accent) 18%, #16161C 19%, #0D0D12 52%, #1C1C24 54%, #0B0B0F 100%)",
            boxShadow: "0 14px 32px rgba(0, 0, 0, 0.45)",
            border: "1px solid rgba(255, 255, 255, 0.12)",
            zIndex: 0,
          }}
        />
      )}

      <motion.div
        style={{
          position: "relative",
          zIndex: 1,
          width: size,
          height: size,
          borderRadius: isSleeve ? "var(--radius-sm)" : "var(--radius-art)",
          overflow: "hidden",
          background: "rgba(var(--accent-rgb), 0.12)",
          border: isSleeve
            ? "1px solid rgba(255, 255, 255, 0.22)"
            : "1px solid var(--hairline-strong)",
          boxShadow: isSleeve
            ? "0 20px 44px rgba(0, 0, 0, 0.48), inset 10px 0 18px rgba(255, 255, 255, 0.08)"
            : "0 16px 38px rgba(0, 0, 0, 0.36)",
          display: "flex",
          alignItems: "center",
          justifyContent: "center",
          rotateX: motionLevel === "EXPRESSIVE" ? rotateX : 0,
          rotateY: motionLevel === "EXPRESSIVE" ? rotateY : 0,
          transformStyle: "preserve-3d",
        }}
      >
        {artworkSrc ? (
          <img
            src={artworkSrc}
            alt={title ? `${title} artwork` : "Album artwork"}
            style={{
              width: "100%",
              height: "100%",
              objectFit: "cover",
              display: "block",
            }}
          />
        ) : (
          <Disc3
            size={Math.round(size * 0.32)}
            style={{ color: "var(--ink-secondary)", opacity: 0.7 }}
          />
        )}
      </motion.div>
    </div>
  );
};

// ---------------------------------------------------------------------------
// AnimatedRhythmChart — 24-hour interactive bar chart with hover scrub readout
// ---------------------------------------------------------------------------

export interface AnimatedRhythmChartProps {
  hourlyRhythm: number[];
  peakHour?: number | null;
  motionLevel?: MotionLevel;
  className?: string;
}

function formatHourLabel(hour: number): string {
  const h = ((hour % 24) + 24) % 24;
  if (h === 0) return "12 AM";
  if (h === 12) return "12 PM";
  return h < 12 ? `${h} AM` : `${h - 12} PM`;
}

export const AnimatedRhythmChart: React.FC<AnimatedRhythmChartProps> = ({
  hourlyRhythm,
  peakHour,
  motionLevel = "EXPRESSIVE",
  className,
}) => {
  const [hoveredHour, setHoveredHour] = useState<number | null>(null);

  const normalized = useMemo(() => {
    return Array.from({ length: 24 }, (_, idx) => Math.max(0, hourlyRhythm[idx] ?? 0));
  }, [hourlyRhythm]);

  const maxVal = useMemo(() => Math.max(1, ...normalized), [normalized]);

  const computedPeakHour = useMemo(() => {
    if (typeof peakHour === "number" && peakHour >= 0 && peakHour < 24) {
      return peakHour;
    }
    let bestIdx = 0;
    let bestVal = 0;
    normalized.forEach((val, idx) => {
      if (val > bestVal) {
        bestVal = val;
        bestIdx = idx;
      }
    });
    return bestVal > 0 ? bestIdx : null;
  }, [normalized, peakHour]);

  const activeHour = hoveredHour ?? computedPeakHour;
  const activeValue = activeHour !== null ? normalized[activeHour] : 0;

  return (
    <div className={className} style={{ display: "flex", flexDirection: "column", gap: 10 }}>
      <div
        style={{
          display: "flex",
          alignItems: "baseline",
          justifyContent: "space-between",
          gap: 12,
        }}
      >
        <span style={{ fontSize: 12, fontWeight: 600, color: "var(--ink-secondary)" }}>
          {hoveredHour !== null
            ? `${formatHourLabel(hoveredHour)}`
            : computedPeakHour !== null
              ? `Peak · ${formatHourLabel(computedPeakHour)}`
              : "24-Hour Listening Rhythm"}
        </span>
        <span
          className="tabular-nums"
          style={{
            fontSize: 12,
            fontWeight: 600,
            color: activeHour !== null ? "var(--accent)" : "var(--ink-secondary)",
          }}
        >
          {activeHour !== null ? formatDuration(activeValue) : "No listens yet"}
        </span>
      </div>

      <div
        onMouseLeave={() => setHoveredHour(null)}
        style={{
          height: 112,
          display: "grid",
          gridTemplateColumns: "repeat(24, minmax(0, 1fr))",
          alignItems: "end",
          gap: 5,
        }}
      >
        {normalized.map((val, hour) => {
          const pct = val > 0 ? Math.max(8, Math.round((val / maxVal) * 100)) : 4;
          const isPeak = computedPeakHour === hour;
          const isHovered = hoveredHour === hour;

          return (
            <div
              key={hour}
              onMouseEnter={() => setHoveredHour(hour)}
              style={{
                height: "100%",
                display: "flex",
                alignItems: "flex-end",
                cursor: "pointer",
              }}
              title={`${formatHourLabel(hour)}: ${formatDuration(val)}`}
            >
              <motion.div
                initial={false}
                animate={{
                  height: `${pct}%`,
                  opacity: hoveredHour !== null && !isHovered ? 0.45 : 1,
                }}
                transition={getSpringTransition(motionLevel)}
                style={{
                  width: "100%",
                  borderRadius: "5px 5px 2px 2px",
                  background:
                    isHovered || isPeak
                      ? "linear-gradient(180deg, var(--accent) 0%, var(--accent2) 100%)"
                      : "linear-gradient(180deg, rgba(var(--accent-rgb), 0.78) 0%, rgba(var(--accent-rgb), 0.24) 100%)",
                }}
              />
            </div>
          );
        })}
      </div>

      <div
        className="tabular-nums"
        style={{
          display: "flex",
          justifyContent: "space-between",
          fontSize: 11,
          color: "var(--ink-secondary)",
          opacity: 0.78,
        }}
      >
        <span>12 AM</span>
        <span>6 AM</span>
        <span>12 PM</span>
        <span>6 PM</span>
        <span>11 PM</span>
      </div>
    </div>
  );
};
