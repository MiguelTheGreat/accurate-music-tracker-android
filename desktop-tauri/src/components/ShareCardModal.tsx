import React, { useEffect, useRef, useState } from "react";
import { motion, AnimatePresence } from "motion/react";
import { X, Copy, Download, Check, Sparkles } from "lucide-react";
import {
  formatDuration,
  normalizeArtworkSrc,
  savePngWithDialog,
  type EntityDrilldown,
  type MotionLevel,
  type StatsPayload,
  type Timeframe,
} from "../api/tauri";
import { getSpringTransition } from "./motion/MotionPrimitives";

export type ShareCardAspect = "4:5" | "16:9";

export interface ShareCardModalProps {
  open: boolean;
  motionLevel?: MotionLevel;
  stats?: StatsPayload | null;
  timeframe?: Timeframe;
  spotlight?: EntityDrilldown | null;
  onClose: () => void;
}

const ASPECT_DIMENSIONS: Record<ShareCardAspect, { width: number; height: number }> = {
  "4:5": { width: 1080, height: 1350 },
  "16:9": { width: 1600, height: 900 },
};

function readCssVar(name: string, fallback: string): string {
  if (typeof document === "undefined") return fallback;
  const val = getComputedStyle(document.documentElement).getPropertyValue(name).trim();
  return val || fallback;
}

export const ShareCardModal: React.FC<ShareCardModalProps> = ({
  open,
  motionLevel = "EXPRESSIVE",
  stats,
  timeframe = "SEVEN_DAYS",
  spotlight,
  onClose,
}) => {
  const [aspect, setAspect] = useState<ShareCardAspect>("4:5");
  const [copied, setCopied] = useState(false);
  const [saving, setSaving] = useState(false);
  const [statusMsg, setStatusMsg] = useState<string | null>(null);
  const canvasRef = useRef<HTMLCanvasElement>(null);

  useEffect(() => {
    if (!open) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [open, onClose]);

  useEffect(() => {
    if (!open || !canvasRef.current) return;
    const canvas = canvasRef.current;
    const { width, height } = ASPECT_DIMENSIONS[aspect];
    canvas.width = width;
    canvas.height = height;
    const ctx = canvas.getContext("2d");
    if (!ctx) return;

    const bg = readCssVar("--bg-canvas", "#120D18");
    const accent = readCssVar("--accent", "#C882FF");
    const accent2 = readCssVar("--accent2", "#FF7EB6");
    const inkPrimary = readCssVar("--ink-primary", "#FAF6FF");
    const inkSecondary = readCssVar("--ink-secondary", "#C4B5D6");

    const drawPoster = (artImg?: HTMLImageElement | null) => {
      ctx.fillStyle = bg;
      ctx.fillRect(0, 0, width, height);

      // Chromatic washes
      const g1 = ctx.createRadialGradient(
        width * 0.18,
        height * 0.14,
        40,
        width * 0.18,
        height * 0.14,
        width * 0.72
      );
      g1.addColorStop(0, `${accent}55`);
      g1.addColorStop(1, "transparent");
      ctx.fillStyle = g1;
      ctx.fillRect(0, 0, width, height);

      const g2 = ctx.createRadialGradient(
        width * 0.85,
        height * 0.82,
        40,
        width * 0.85,
        height * 0.82,
        width * 0.65
      );
      g2.addColorStop(0, `${accent2}44`);
      g2.addColorStop(1, "transparent");
      ctx.fillStyle = g2;
      ctx.fillRect(0, 0, width, height);

      const pad = Math.round(Math.min(width, height) * 0.08);

      // Brand header
      ctx.fillStyle = accent;
      ctx.font = '600 24px "Plus Jakarta Sans", sans-serif';
      ctx.fillText("COLLECTO ARCHIVE", pad, pad + 24);

      ctx.strokeStyle = "rgba(255,255,255,0.16)";
      ctx.lineWidth = 2;
      ctx.beginPath();
      ctx.moveTo(pad, pad + 52);
      ctx.lineTo(width - pad, pad + 52);
      ctx.stroke();

      if (spotlight) {
        const isWide = aspect === "16:9";
        const artSize = isWide ? 420 : 520;
        const artX = pad;
        const artY = isWide ? Math.round((height - artSize) / 2) + 20 : pad + 100;

        if (artImg) {
          ctx.save();
          ctx.beginPath();
          ctx.roundRect(artX, artY, artSize, artSize, 28);
          ctx.clip();
          ctx.drawImage(artImg, artX, artY, artSize, artSize);
          ctx.restore();
        } else {
          ctx.fillStyle = `${accent}26`;
          ctx.beginPath();
          ctx.roundRect(artX, artY, artSize, artSize, 28);
          ctx.fill();
        }

        const textX = isWide ? artX + artSize + 64 : pad;
        const textY = isWide ? artY + 60 : artY + artSize + 84;

        ctx.fillStyle = accent;
        ctx.font = '600 22px "Plus Jakarta Sans", sans-serif';
        ctx.fillText(`${spotlight.entityType} SPOTLIGHT`, textX, textY);

        ctx.fillStyle = inkPrimary;
        ctx.font = '700 62px "Fraunces", Georgia, serif';
        ctx.fillText(spotlight.name.slice(0, 26), textX, textY + 74);

        if (spotlight.subtitle) {
          ctx.fillStyle = inkSecondary;
          ctx.font = '500 30px "Plus Jakarta Sans", sans-serif';
          ctx.fillText(spotlight.subtitle.slice(0, 38), textX, textY + 124);
        }

        const statsY = textY + 210;
        ctx.fillStyle = inkPrimary;
        ctx.font = '700 44px "Plus Jakarta Sans", sans-serif';
        ctx.fillText(formatDuration(spotlight.totalListenMs), textX, statsY);
        ctx.fillStyle = inkSecondary;
        ctx.font = '500 22px "Plus Jakarta Sans", sans-serif';
        ctx.fillText(
          `${spotlight.totalPlays} plays · ${Math.round(spotlight.skipRate * 100)}% skip rate`,
          textX,
          statsY + 42
        );
      } else {
        const tfLabel =
          timeframe === "TODAY"
            ? "Today"
            : timeframe === "SEVEN_DAYS"
              ? "Last 7 Days"
              : timeframe === "THIRTY_DAYS"
                ? "Last 30 Days"
                : "All Time";

        ctx.fillStyle = inkPrimary;
        ctx.font = '700 72px "Fraunces", Georgia, serif';
        ctx.fillText("Listening Summary", pad, pad + 150);

        ctx.fillStyle = inkSecondary;
        ctx.font = '500 28px "Plus Jakarta Sans", sans-serif';
        ctx.fillText(tfLabel, pad, pad + 198);

        const totalMs = stats?.summary.totalListenMs ?? 0;
        const totalPlays = stats?.summary.totalPlays ?? 0;
        const skipPct = Math.round((stats?.summary.skipRate ?? 0) * 100);

        const kpiY = pad + 310;
        const colW = (width - pad * 2) / 3;

        const kpis = [
          { label: "TIME LISTENED", value: formatDuration(totalMs) },
          { label: "TOTAL PLAYS", value: totalPlays.toLocaleString() },
          { label: "SKIP RATE", value: `${skipPct}%` },
        ];

        kpis.forEach((k, idx) => {
          const x = pad + idx * colW;
          ctx.fillStyle = inkSecondary;
          ctx.font = '600 20px "Plus Jakarta Sans", sans-serif';
          ctx.fillText(k.label, x, kpiY);
          ctx.fillStyle = inkPrimary;
          ctx.font = '700 50px "Plus Jakarta Sans", sans-serif';
          ctx.fillText(k.value, x, kpiY + 58);
        });

        const topArtists = stats?.topArtists.slice(0, 4) ?? [];
        const listY = kpiY + 155;
        ctx.fillStyle = accent;
        ctx.font = '600 22px "Plus Jakarta Sans", sans-serif';
        ctx.fillText("TOP ARTISTS", pad, listY);

        topArtists.forEach((artist, idx) => {
          const y = listY + 56 + idx * 62;
          ctx.fillStyle = inkPrimary;
          ctx.font = '600 32px "Plus Jakarta Sans", sans-serif';
          ctx.fillText(`${idx + 1}. ${artist.name}`, pad, y);
          ctx.fillStyle = inkSecondary;
          ctx.font = '500 24px "Plus Jakarta Sans", sans-serif';
          ctx.fillText(
            `${artist.playCount} plays · ${formatDuration(artist.totalListenMs)}`,
            width - pad - 280,
            y
          );
        });
      }

      // Footer
      ctx.fillStyle = inkSecondary;
      ctx.font = '500 20px "Plus Jakarta Sans", sans-serif';
      ctx.fillText("Generated locally by Collecto PC v5.5", pad, height - pad);
    };

    const artSrc = normalizeArtworkSrc(spotlight?.artworkBase64);
    if (artSrc) {
      const img = new Image();
      img.crossOrigin = "anonymous";
      img.onload = () => drawPoster(img);
      img.onerror = () => drawPoster(null);
      img.src = artSrc;
    } else {
      drawPoster(null);
    }
  }, [open, aspect, stats, timeframe, spotlight]);

  const handleCopy = async () => {
    if (!canvasRef.current) return;
    try {
      const blob = await new Promise<Blob | null>((resolve) =>
        canvasRef.current?.toBlob(resolve, "image/png")
      );
      if (blob && navigator.clipboard && "ClipboardItem" in window) {
        await navigator.clipboard.write([new ClipboardItem({ "image/png": blob })]);
        setCopied(true);
        setStatusMsg("Copied PNG to clipboard");
        window.setTimeout(() => setCopied(false), 2000);
        return;
      }
      setStatusMsg("Clipboard image copy unavailable in this environment");
    } catch {
      setStatusMsg("Could not copy image to clipboard");
    }
  };

  const handleSave = async () => {
    if (!canvasRef.current) return;
    setSaving(true);
    setStatusMsg(null);
    try {
      const dataUrl = canvasRef.current.toDataURL("image/png");
      const defaultName = spotlight
        ? `collecto-${spotlight.name.toLowerCase().replace(/[^a-z0-9]+/g, "-")}.png`
        : `collecto-stats-${aspect.replace(":", "x")}.png`;
      const savedPath = await savePngWithDialog(dataUrl, defaultName);
      if (savedPath) {
        setStatusMsg(`Saved to ${savedPath}`);
      }
    } catch {
      setStatusMsg("Failed to save PNG");
    } finally {
      setSaving(false);
    }
  };

  return (
    <AnimatePresence>
      {open && (
        <motion.div
          key="share-card-overlay"
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.16 }}
          onClick={onClose}
          style={{
            position: "fixed",
            inset: 0,
            background: "rgba(0, 0, 0, 0.56)",
            zIndex: 92,
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            padding: 20,
          }}
        >
          <motion.div
            role="dialog"
            aria-modal="true"
            aria-label="Share Poster Card"
            initial={{ y: 20, scale: 0.96, opacity: 0 }}
            animate={{ y: 0, scale: 1, opacity: 1 }}
            exit={{ y: 16, scale: 0.96, opacity: 0 }}
            transition={getSpringTransition(motionLevel)}
            onClick={(e) => e.stopPropagation()}
            className="tahoe-glass"
            style={{
              width: "min(720px, 100%)",
              maxHeight: "90vh",
              borderRadius: "var(--radius-xl)",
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
              }}
            >
              <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
                <Sparkles size={16} style={{ color: "var(--accent)" }} />
                <span
                  className="font-display display-heading"
                  style={{ fontSize: 18, fontWeight: 600 }}
                >
                  {spotlight ? `Share ${spotlight.name}` : "Share Listening Poster"}
                </span>
              </div>

              <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
                {(["4:5", "16:9"] as ShareCardAspect[]).map((ratio) => (
                  <button
                    key={ratio}
                    type="button"
                    onClick={() => setAspect(ratio)}
                    className="tabular-nums tnum"
                    style={{
                      height: 28,
                      padding: "0 10px",
                      borderRadius: "var(--radius-pill)",
                      border:
                        aspect === ratio
                          ? "1px solid var(--accent)"
                          : "1px solid var(--hairline)",
                      background:
                        aspect === ratio
                          ? "rgba(var(--accent-rgb), 0.18)"
                          : "transparent",
                      color:
                        aspect === ratio ? "var(--ink-primary)" : "var(--ink-secondary)",
                      fontFamily: "var(--font-sans)",
                      fontSize: 12,
                      fontWeight: 600,
                      cursor: "pointer",
                    }}
                  >
                    {ratio}
                  </button>
                ))}

                <button
                  type="button"
                  onClick={onClose}
                  aria-label="Close"
                  style={{
                    width: 30,
                    height: 30,
                    borderRadius: "var(--radius-pill)",
                    border: "1px solid var(--hairline)",
                    background: "transparent",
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

            {/* Canvas Preview */}
            <div
              style={{
                flex: 1,
                overflow: "auto",
                padding: 20,
                display: "flex",
                alignItems: "center",
                justifyContent: "center",
                background: "rgba(0, 0, 0, 0.22)",
              }}
            >
              <canvas
                ref={canvasRef}
                style={{
                  maxWidth: "100%",
                  maxHeight: "54vh",
                  borderRadius: "var(--radius-md)",
                  boxShadow: "0 20px 48px rgba(0, 0, 0, 0.48)",
                }}
              />
            </div>

            {/* Footer */}
            <div
              style={{
                display: "flex",
                alignItems: "center",
                justifyContent: "space-between",
                gap: 12,
                padding: "14px 20px",
                borderTop: "1px solid var(--hairline)",
              }}
            >
              <span style={{ fontSize: 12, color: "var(--ink-secondary)" }}>
                {statusMsg ??
                  `${ASPECT_DIMENSIONS[aspect].width} × ${ASPECT_DIMENSIONS[aspect].height} PNG`}
              </span>

              <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
                <button
                  type="button"
                  onClick={handleCopy}
                  style={{
                    display: "inline-flex",
                    alignItems: "center",
                    gap: 6,
                    height: 36,
                    padding: "0 14px",
                    borderRadius: "var(--radius-sm)",
                    border: "1px solid var(--hairline-strong)",
                    background: "rgba(255, 255, 255, 0.05)",
                    color: "var(--ink-primary)",
                    fontFamily: "var(--font-sans)",
                    fontSize: 13,
                    fontWeight: 600,
                    cursor: "pointer",
                  }}
                >
                  {copied ? <Check size={14} /> : <Copy size={14} />}
                  {copied ? "Copied" : "Copy PNG"}
                </button>

                <button
                  type="button"
                  disabled={saving}
                  onClick={handleSave}
                  style={{
                    display: "inline-flex",
                    alignItems: "center",
                    gap: 6,
                    height: 36,
                    padding: "0 16px",
                    borderRadius: "var(--radius-sm)",
                    border: "none",
                    background: "var(--accent)",
                    color: "var(--accent-ink)",
                    fontFamily: "var(--font-sans)",
                    fontSize: 13,
                    fontWeight: 600,
                    cursor: saving ? "wait" : "pointer",
                  }}
                >
                  <Download size={14} />
                  {saving ? "Saving..." : "Save PNG"}
                </button>
              </div>
            </div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
};
