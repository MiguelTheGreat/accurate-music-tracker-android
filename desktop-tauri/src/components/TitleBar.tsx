import React, { useEffect, useState } from "react";
import {
  Minus,
  Square,
  Copy,
  X,
  Search,
  PictureInPicture2,
  Maximize2,
} from "lucide-react";
import { getCurrentWindow } from "@tauri-apps/api/window";
import { BrandIcon } from "./BrandIcon";
import { NAV_ITEMS, type NavTab } from "./NavigationRail";
import { isTauriRuntime, type TrackingStatus } from "../api/tauri";

export interface TitleBarProps {
  trackingStatus: TrackingStatus;
  activeTab: NavTab;
  onSelectTab: (tab: NavTab) => void;
  onOpenCommandPalette?: () => void;
  onToggleMiniPlayer?: () => void;
  onOpenAmbientStage?: () => void;
  miniPlayerOpen?: boolean;
}

export const TitleBar: React.FC<TitleBarProps> = ({
  trackingStatus,
  activeTab,
  onSelectTab,
  onOpenCommandPalette,
  onToggleMiniPlayer,
  onOpenAmbientStage,
  miniPlayerOpen = false,
}) => {
  const [isMaximized, setIsMaximized] = useState(false);
  const isLive = trackingStatus === "PLAYING" || trackingStatus === "DETECTING";

  useEffect(() => {
    if (!isTauriRuntime()) return;
    const win = getCurrentWindow();
    win.isMaximized().then(setIsMaximized).catch(() => {});
    const unlistenPromise = win.onResized(() => {
      win.isMaximized().then(setIsMaximized).catch(() => {});
    });
    return () => {
      unlistenPromise.then((unlisten) => unlisten()).catch(() => {});
    };
  }, []);

  const handleMinimize = () => {
    if (!isTauriRuntime()) return;
    getCurrentWindow().minimize().catch(() => {});
  };

  const handleToggleMaximize = () => {
    if (!isTauriRuntime()) return;
    getCurrentWindow()
      .toggleMaximize()
      .then(() => getCurrentWindow().isMaximized().then(setIsMaximized))
      .catch(() => {});
  };

  const handleClose = () => {
    if (!isTauriRuntime()) return;
    getCurrentWindow().close().catch(() => {});
  };

  return (
    <header
      className="pinned-topbar"
      data-tauri-drag-region
      style={{
        userSelect: "none",
        WebkitUserSelect: "none",
        height: 52,
        padding: "0 14px 0 20px",
      }}
    >
      {/* Left: BrandIcon, Collecto, Live/Idle status badge */}
      <div
        data-tauri-drag-region
        onDoubleClick={handleToggleMaximize}
        style={{
          display: "flex",
          alignItems: "center",
          gap: 10,
          minWidth: 190,
          flexShrink: 0,
        }}
      >
        <BrandIcon size={22} />
        <span
          className="font-display display-heading"
          data-tauri-drag-region
          style={{
            fontSize: 16,
            fontWeight: 600,
            letterSpacing: "-0.02em",
            color: "var(--ink-primary)",
          }}
        >
          Collecto
        </span>
        <span
          className="tabular-nums tnum"
          style={{
            display: "inline-flex",
            alignItems: "center",
            gap: 6,
            padding: "3px 9px",
            borderRadius: "var(--radius-pill)",
            fontSize: 11,
            fontWeight: 600,
            letterSpacing: "0.02em",
            background: isLive
              ? "rgba(var(--accent-rgb), 0.16)"
              : "rgba(255, 255, 255, 0.05)",
            color: isLive ? "var(--accent)" : "var(--ink-secondary)",
            border: isLive
              ? "1px solid rgba(var(--accent-rgb), 0.34)"
              : "1px solid var(--hairline)",
          }}
        >
          <span
            style={{
              width: 6,
              height: 6,
              borderRadius: "50%",
              background: isLive ? "var(--accent)" : "var(--ink-secondary)",
              boxShadow: isLive ? "0 0 8px var(--accent)" : "none",
              opacity: isLive ? 1 : 0.65,
            }}
          />
          {isLive ? "Live" : "Idle"}
        </span>
      </div>

      {/* Center: Flat nav tabs (NO floating pill container) */}
      <nav
        aria-label="Primary navigation"
        style={{
          display: "flex",
          alignItems: "center",
          gap: 4,
          height: "100%",
        }}
      >
        {NAV_ITEMS.map((item) => {
          const Icon = item.icon;
          const isActive = item.id === activeTab;
          return (
            <button
              key={item.id}
              type="button"
              onClick={() => onSelectTab(item.id)}
              aria-current={isActive ? "page" : undefined}
              style={{
                position: "relative",
                display: "inline-flex",
                alignItems: "center",
                gap: 7,
                height: 36,
                padding: "0 13px",
                borderRadius: "var(--radius-sm)",
                border: "none",
                background: isActive
                  ? "rgba(var(--accent-rgb), 0.14)"
                  : "transparent",
                color: isActive ? "var(--ink-primary)" : "var(--ink-secondary)",
                fontFamily: "var(--font-sans)",
                fontSize: 13,
                fontWeight: isActive ? 600 : 500,
                cursor: "pointer",
                transition: "background-color 150ms ease, color 150ms ease",
              }}
            >
              <Icon
                size={15}
                style={{
                  color: isActive ? "var(--accent)" : "currentColor",
                  opacity: isActive ? 1 : 0.8,
                }}
              />
              <span>{item.label}</span>
              {isActive && (
                <span
                  aria-hidden="true"
                  style={{
                    position: "absolute",
                    left: 12,
                    right: 12,
                    bottom: -8,
                    height: 2,
                    borderRadius: 2,
                    background: "var(--accent)",
                  }}
                />
              )}
            </button>
          );
        })}
      </nav>

      {/* Right: Ctrl K Search, Mini-Player, Ambient Stage (F11), Window Captions */}
      <div
        style={{
          display: "flex",
          alignItems: "center",
          gap: 6,
          flexShrink: 0,
        }}
      >
        {onOpenCommandPalette && (
          <button
            type="button"
            onClick={onOpenCommandPalette}
            title="Quick Search & Commands (Ctrl+K)"
            aria-label="Open Command Palette"
            style={{
              display: "inline-flex",
              alignItems: "center",
              gap: 8,
              height: 30,
              padding: "0 10px",
              borderRadius: "var(--radius-sm)",
              border: "1px solid var(--hairline)",
              background: "rgba(255, 255, 255, 0.04)",
              color: "var(--ink-secondary)",
              fontFamily: "var(--font-sans)",
              fontSize: 12,
              fontWeight: 500,
              cursor: "pointer",
            }}
          >
            <Search size={13} />
            <span>Search</span>
            <span
              className="tabular-nums tnum"
              style={{
                fontSize: 10,
                fontWeight: 600,
                padding: "1px 5px",
                borderRadius: 4,
                border: "1px solid var(--hairline)",
                color: "var(--ink-secondary)",
                opacity: 0.85,
              }}
            >
              Ctrl K
            </span>
          </button>
        )}

        {onToggleMiniPlayer && (
          <button
            type="button"
            onClick={onToggleMiniPlayer}
            title="Toggle Floating Mini-Player"
            aria-label="Toggle Floating Mini-Player"
            aria-pressed={miniPlayerOpen}
            style={{
              display: "inline-flex",
              alignItems: "center",
              justifyContent: "center",
              width: 30,
              height: 30,
              borderRadius: "var(--radius-sm)",
              border: miniPlayerOpen
                ? "1px solid rgba(var(--accent-rgb), 0.4)"
                : "1px solid transparent",
              background: miniPlayerOpen
                ? "rgba(var(--accent-rgb), 0.16)"
                : "transparent",
              color: miniPlayerOpen ? "var(--accent)" : "var(--ink-secondary)",
              cursor: "pointer",
            }}
          >
            <PictureInPicture2 size={15} />
          </button>
        )}

        {onOpenAmbientStage && (
          <button
            type="button"
            onClick={onOpenAmbientStage}
            title="Ambient Stage (F11)"
            aria-label="Open Ambient Stage"
            style={{
              display: "inline-flex",
              alignItems: "center",
              justifyContent: "center",
              width: 30,
              height: 30,
              borderRadius: "var(--radius-sm)",
              border: "1px solid transparent",
              background: "transparent",
              color: "var(--ink-secondary)",
              cursor: "pointer",
            }}
          >
            <Maximize2 size={14} />
          </button>
        )}

        <div
          aria-hidden="true"
          style={{
            width: 1,
            height: 18,
            background: "var(--hairline)",
            margin: "0 4px",
          }}
        />

        <div style={{ display: "flex", alignItems: "center", gap: 2 }}>
          <button
            type="button"
            className="caption-btn"
            onClick={handleMinimize}
            aria-label="Minimize"
            title="Minimize"
            style={{
              width: 32,
              height: 30,
              display: "inline-flex",
              alignItems: "center",
              justifyContent: "center",
              border: "none",
              borderRadius: "var(--radius-sm)",
              background: "transparent",
              color: "var(--ink-secondary)",
              cursor: "pointer",
            }}
          >
            <Minus size={14} />
          </button>
          <button
            type="button"
            className="caption-btn"
            onClick={handleToggleMaximize}
            aria-label={isMaximized ? "Restore" : "Maximize"}
            title={isMaximized ? "Restore" : "Maximize"}
            style={{
              width: 32,
              height: 30,
              display: "inline-flex",
              alignItems: "center",
              justifyContent: "center",
              border: "none",
              borderRadius: "var(--radius-sm)",
              background: "transparent",
              color: "var(--ink-secondary)",
              cursor: "pointer",
            }}
          >
            {isMaximized ? <Copy size={13} /> : <Square size={12} />}
          </button>
          <button
            type="button"
            className="caption-btn close-btn"
            onClick={handleClose}
            aria-label="Close"
            title="Close"
            style={{
              width: 32,
              height: 30,
              display: "inline-flex",
              alignItems: "center",
              justifyContent: "center",
              border: "none",
              borderRadius: "var(--radius-sm)",
              background: "transparent",
              color: "var(--ink-secondary)",
              cursor: "pointer",
            }}
          >
            <X size={15} />
          </button>
        </div>
      </div>
    </header>
  );
};
