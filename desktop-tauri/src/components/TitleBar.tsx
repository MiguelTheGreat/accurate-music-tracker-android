import React, { useEffect, useState } from "react";
import { Minus, Square, Copy, X } from "lucide-react";
import { getCurrentWindow } from "@tauri-apps/api/window";
import { BrandIcon } from "./BrandIcon";
import { isTauriRuntime, type TrackingStatus } from "../api/tauri";

interface TitleBarProps {
  trackingStatus: TrackingStatus;
}

export const TitleBar: React.FC<TitleBarProps> = ({ trackingStatus }) => {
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
    <header className="titlebar" data-tauri-drag-region>
      <div
        className="titlebar-left"
        data-tauri-drag-region
        onDoubleClick={handleToggleMaximize}
      >
        <BrandIcon size={20} />
        <span className="titlebar-brand" data-tauri-drag-region>
          Collecto
        </span>
        <span className={`status-pill ${isLive ? "is-live" : ""}`}>
          <span className="status-dot" />
          {isLive ? "Live" : "Idle"}
        </span>
      </div>

      <div className="titlebar-controls">
        <button
          type="button"
          className="caption-btn"
          onClick={handleMinimize}
          aria-label="Minimize"
          title="Minimize"
        >
          <Minus size={14} />
        </button>
        <button
          type="button"
          className="caption-btn"
          onClick={handleToggleMaximize}
          aria-label={isMaximized ? "Restore" : "Maximize"}
          title={isMaximized ? "Restore" : "Maximize"}
        >
          {isMaximized ? <Copy size={13} /> : <Square size={12} />}
        </button>
        <button
          type="button"
          className="caption-btn close-btn"
          onClick={handleClose}
          aria-label="Close"
          title="Close"
        >
          <X size={15} />
        </button>
      </div>
    </header>
  );
};
