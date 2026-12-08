import React, { useEffect, useState } from "react";
import { Play, Pause, SkipBack, SkipForward, Disc3, X } from "lucide-react";
import { getCurrentWindow } from "@tauri-apps/api/window";
import {
  getPreferences,
  getTrackingSnapshot,
  isTauriRuntime,
  normalizeArtworkSrc,
  onPreferencesUpdated,
  onTrackingStateChanged,
  skipNext,
  skipPrevious,
  togglePlayPause,
  type DesktopPreferences,
  type TrackingSnapshot,
} from "./api/tauri";
import {
  applyChromaticTheme,
  extractPaletteFromArtwork,
} from "./theme/paletteEngine";

export const MiniPlayerApp: React.FC = () => {
  const [snapshot, setSnapshot] = useState<TrackingSnapshot | null>(null);
  const [prefs, setPrefs] = useState<DesktopPreferences | null>(null);

  useEffect(() => {
    let mounted = true;
    let unlistenTrack: (() => void) | null = null;
    let unlistenPrefs: (() => void) | null = null;

    Promise.all([getTrackingSnapshot(), getPreferences()])
      .then(([snap, p]) => {
        if (!mounted) return;
        setSnapshot(snap);
        setPrefs(p);
        applyChromaticTheme(p);
      })
      .catch(() => {});

    onTrackingStateChanged((next) => {
      if (mounted) setSnapshot(next);
    })
      .then((fn) => {
        unlistenTrack = fn;
      })
      .catch(() => {});

    onPreferencesUpdated((nextPrefs) => {
      if (!mounted) return;
      setPrefs(nextPrefs);
      applyChromaticTheme(nextPrefs);
    })
      .then((fn) => {
        unlistenPrefs = fn;
      })
      .catch(() => {});

    return () => {
      mounted = false;
      unlistenTrack?.();
      unlistenPrefs?.();
    };
  }, []);

  useEffect(() => {
    if (!prefs) return;
    const artSrc = normalizeArtworkSrc(snapshot?.artworkBase64);
    if (prefs.artworkAuraEnabled && artSrc) {
      extractPaletteFromArtwork(artSrc)
        .then((extracted) => applyChromaticTheme(prefs, extracted))
        .catch(() => applyChromaticTheme(prefs));
    } else {
      applyChromaticTheme(prefs);
    }
  }, [prefs, snapshot?.artworkBase64]);

  const artSrc = normalizeArtworkSrc(snapshot?.artworkBase64);
  const isPlaying = snapshot?.status === "PLAYING";
  const isSleeve = prefs?.miniPlayerMode === "ARTWORK_ONLY";
  const opacity = prefs?.miniPlayerOpacity ?? 0.94;

  const handleClose = () => {
    if (!isTauriRuntime()) return;
    getCurrentWindow().hide().catch(() => {});
  };

  if (isSleeve) {
    return (
      <div
        data-tauri-drag-region
        className="tahoe-glass"
        style={{
          width: "100vw",
          height: "100vh",
          borderRadius: "var(--radius-xl)",
          overflow: "hidden",
          position: "relative",
          opacity,
          display: "flex",
          flexDirection: "column",
          justifyContent: "flex-end",
          userSelect: "none",
        }}
      >
        {artSrc ? (
          <img
            src={artSrc}
            alt={snapshot?.title ?? "Artwork"}
            data-tauri-drag-region
            style={{
              position: "absolute",
              inset: 0,
              width: "100%",
              height: "100%",
              objectFit: "cover",
            }}
          />
        ) : (
          <div
            data-tauri-drag-region
            style={{
              position: "absolute",
              inset: 0,
              display: "flex",
              alignItems: "center",
              justifyContent: "center",
              background: "rgba(var(--accent-rgb), 0.16)",
            }}
          >
            <Disc3 size={48} style={{ color: "var(--ink-secondary)" }} />
          </div>
        )}

        <div
          style={{
            position: "relative",
            zIndex: 2,
            padding: "14px 12px 12px",
            background:
              "linear-gradient(to top, rgba(0, 0, 0, 0.78) 0%, rgba(0, 0, 0, 0.35) 65%, transparent 100%)",
          }}
        >
          <div
            className="font-display"
            style={{
              fontFamily: "var(--font-display)",
              fontSize: 14,
              fontWeight: 600,
              color: "#FFFFFF",
              whiteSpace: "nowrap",
              overflow: "hidden",
              textOverflow: "ellipsis",
            }}
          >
            {snapshot?.title || "Waiting for Music"}
          </div>
          <div
            style={{
              fontSize: 11,
              color: "rgba(255, 255, 255, 0.78)",
              whiteSpace: "nowrap",
              overflow: "hidden",
              textOverflow: "ellipsis",
              marginBottom: 8,
            }}
          >
            {snapshot?.artist || "Collecto Mini-Player"}
          </div>

          <div style={{ display: "flex", alignItems: "center", justifyContent: "center", gap: 8 }}>
            <button
              type="button"
              onClick={() => skipPrevious().catch(() => {})}
              aria-label="Previous"
              style={{
                width: 30,
                height: 30,
                borderRadius: "var(--radius-pill)",
                border: "none",
                background: "rgba(255, 255, 255, 0.14)",
                color: "#FFFFFF",
                display: "inline-flex",
                alignItems: "center",
                justifyContent: "center",
                cursor: "pointer",
              }}
            >
              <SkipBack size={14} />
            </button>
            <button
              type="button"
              onClick={() => togglePlayPause().catch(() => {})}
              aria-label={isPlaying ? "Pause" : "Play"}
              style={{
                width: 34,
                height: 34,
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
              {isPlaying ? <Pause size={15} /> : <Play size={15} style={{ marginLeft: 2 }} />}
            </button>
            <button
              type="button"
              onClick={() => skipNext().catch(() => {})}
              aria-label="Next"
              style={{
                width: 30,
                height: 30,
                borderRadius: "var(--radius-pill)",
                border: "none",
                background: "rgba(255, 255, 255, 0.14)",
                color: "#FFFFFF",
                display: "inline-flex",
                alignItems: "center",
                justifyContent: "center",
                cursor: "pointer",
              }}
            >
              <SkipForward size={14} />
            </button>
          </div>
        </div>
      </div>
    );
  }

  return (
    <div
      data-tauri-drag-region
      className="tahoe-glass"
      style={{
        width: "100vw",
        height: "100vh",
        borderRadius: "var(--radius-xl)",
        padding: "10px 12px",
        display: "flex",
        alignItems: "center",
        gap: 10,
        opacity,
        userSelect: "none",
        boxSizing: "border-box",
      }}
    >
      <div
        data-tauri-drag-region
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
            alt={snapshot?.title ?? "Artwork"}
            style={{ width: "100%", height: "100%", objectFit: "cover" }}
          />
        ) : (
          <Disc3 size={20} style={{ color: "var(--ink-secondary)" }} />
        )}
      </div>

      <div data-tauri-drag-region style={{ flex: 1, minWidth: 0 }}>
        <div
          className="font-display"
          data-tauri-drag-region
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
          {snapshot?.title || "Waiting for Music"}
        </div>
        <div
          data-tauri-drag-region
          style={{
            fontSize: 12,
            color: "var(--ink-secondary)",
            whiteSpace: "nowrap",
            overflow: "hidden",
            textOverflow: "ellipsis",
            marginTop: 2,
          }}
        >
          {snapshot?.artist || "Collecto"}
        </div>
      </div>

      <div style={{ display: "flex", alignItems: "center", gap: 3, flexShrink: 0 }}>
        <button
          type="button"
          onClick={() => skipPrevious().catch(() => {})}
          aria-label="Previous"
          style={{
            width: 28,
            height: 28,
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
          <SkipBack size={14} />
        </button>
        <button
          type="button"
          onClick={() => togglePlayPause().catch(() => {})}
          aria-label={isPlaying ? "Pause" : "Play"}
          style={{
            width: 32,
            height: 32,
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
          {isPlaying ? <Pause size={14} /> : <Play size={14} style={{ marginLeft: 2 }} />}
        </button>
        <button
          type="button"
          onClick={() => skipNext().catch(() => {})}
          aria-label="Next"
          style={{
            width: 28,
            height: 28,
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
          <SkipForward size={14} />
        </button>
        <button
          type="button"
          onClick={handleClose}
          aria-label="Hide Mini-Player"
          style={{
            width: 24,
            height: 24,
            borderRadius: "var(--radius-pill)",
            border: "none",
            background: "transparent",
            color: "var(--ink-secondary)",
            display: "inline-flex",
            alignItems: "center",
            justifyContent: "center",
            cursor: "pointer",
          }}
        >
          <X size={13} />
        </button>
      </div>
    </div>
  );
};

export default MiniPlayerApp;
