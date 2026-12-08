import React, { useEffect, useState } from "react";
import QRCode from "qrcode";
import { Check, Copy, Link2, RefreshCw, Trash2, Wifi, WifiOff } from "lucide-react";
import {
  formatShortTime,
  pairDevice,
  removeSyncPeer,
  syncNow,
  type SyncStatusPayload,
} from "../api/tauri";

interface SyncScreenProps {
  syncStatus: SyncStatusPayload;
  onRefreshSync: () => void;
}

export const SyncScreen: React.FC<SyncScreenProps> = ({ syncStatus, onRefreshSync }) => {
  const [qrDataUrl, setQrDataUrl] = useState<string>("");
  const [copied, setCopied] = useState(false);
  const [isSyncing, setIsSyncing] = useState(false);
  const [syncFeedback, setSyncFeedback] = useState<string | null>(null);

  const [manualCode, setManualCode] = useState("");
  const [manualHostPort, setManualHostPort] = useState("");
  const [pairFeedback, setPairFeedback] = useState<{ ok: boolean; msg: string } | null>(null);
  const [isPairing, setIsPairing] = useState(false);

  useEffect(() => {
    let active = true;
    const uri = syncStatus.qrUri || "collecto1://sync";
    QRCode.toDataURL(uri, {
      width: 200,
      margin: 1,
      color: { dark: "#0A0C12", light: "#FFFFFF" },
    })
      .then((url) => {
        if (active) setQrDataUrl(url);
      })
      .catch(() => {
        if (active) setQrDataUrl("");
      });
    return () => {
      active = false;
    };
  }, [syncStatus.qrUri]);

  const handleCopyCode = async () => {
    try {
      await navigator.clipboard.writeText(syncStatus.pasteableCode);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1800);
    } catch {
      setCopied(false);
    }
  };

  const handleSyncNow = async () => {
    setIsSyncing(true);
    setSyncFeedback(null);
    try {
      const res = await syncNow();
      setSyncFeedback(
        res.message ||
          `Synced ${res.syncedPeers} peer(s): +${res.pulledEvents} pulled, +${res.pushedEvents} pushed`
      );
      onRefreshSync();
    } catch (err) {
      setSyncFeedback(`Sync failed: ${err instanceof Error ? err.message : String(err)}`);
    } finally {
      setIsSyncing(false);
    }
  };

  const handlePairDevice = async (e: React.FormEvent) => {
    e.preventDefault();
    const trimmedCode = manualCode.trim();
    if (!trimmedCode) {
      setPairFeedback({ ok: false, msg: "Paste a pairing code first." });
      return;
    }
    setIsPairing(true);
    setPairFeedback(null);
    try {
      const peer = await pairDevice(trimmedCode, manualHostPort.trim() || null);
      setPairFeedback({
        ok: true,
        msg: `Paired with ${peer.deviceName} (${peer.host}:${peer.port})`,
      });
      setManualCode("");
      setManualHostPort("");
      onRefreshSync();
    } catch (err) {
      setPairFeedback({
        ok: false,
        msg: err instanceof Error ? err.message : String(err),
      });
    } finally {
      setIsPairing(false);
    }
  };

  const handleRemovePeer = async (deviceId: string) => {
    await removeSyncPeer(deviceId);
    onRefreshSync();
  };

  return (
    <div className="screen-stack" style={{ maxWidth: 1160, margin: "0 auto", width: "100%" }}>
      <div
        className="screen-header"
        style={{ borderBottom: "1px solid var(--hairline)", paddingBottom: 18 }}
      >
        <div>
          <h1 className="display-heading" style={{ fontSize: 30, margin: 0 }}>
            LAN Sync
          </h1>
          <p className="screen-subtitle" style={{ marginTop: 4 }}>
            {syncStatus.statusMessage}
          </p>
        </div>

        <button
          type="button"
          className="btn btn-primary"
          onClick={handleSyncNow}
          disabled={isSyncing}
        >
          <RefreshCw size={15} />
          {isSyncing ? "Syncing…" : "Sync Now"}
        </button>
      </div>

      {syncFeedback && <div className="toast-banner">{syncFeedback}</div>}

      {/* 2-Column Open Editorial Canvas */}
      <div
        style={{
          display: "grid",
          gridTemplateColumns: "repeat(auto-fit, minmax(340px, 1fr))",
          gap: 32,
          padding: "16px 0 24px",
          borderBottom: "1px solid var(--hairline)",
        }}
      >
        {/* Left: Live QR & Pasteable Code */}
        <section style={{ display: "flex", gap: 22, alignItems: "flex-start", flexWrap: "wrap" }}>
          <div
            className="qr-frame"
            style={{
              background: "#FFFFFF",
              padding: 10,
              borderRadius: "var(--radius-md)",
              border: "1px solid var(--hairline-strong)",
              flexShrink: 0,
            }}
          >
            {qrDataUrl ? (
              <img
                src={qrDataUrl}
                alt="Collecto LAN Sync QR Code"
                style={{ width: 176, height: 176, display: "block" }}
              />
            ) : (
              <span style={{ color: "#475569", fontSize: 12 }}>Generating QR…</span>
            )}
          </div>

          <div style={{ flex: 1, minWidth: 200, display: "flex", flexDirection: "column", gap: 12 }}>
            <div>
              <span className={`status-pill tabular-nums ${syncStatus.isRunning ? "is-live" : ""}`}>
                {syncStatus.isRunning ? <Wifi size={12} /> : <WifiOff size={12} />}
                {syncStatus.isRunning
                  ? `LIVE · ${syncStatus.localIp}:${syncStatus.boundPort}`
                  : "Offline"}
              </span>
            </div>

            <div style={{ fontSize: 13, color: "var(--ink-secondary)", lineHeight: 1.5 }}>
              Scan this QR code from Collecto on Android, or copy the pairing code below.
            </div>

            <div
              className="code-box tabular-nums"
              style={{
                padding: "10px 12px",
                borderRadius: "var(--radius-sm)",
                border: "1px solid var(--hairline-strong)",
                background: "rgba(var(--accent-rgb), 0.06)",
                fontSize: 12.5,
                wordBreak: "break-all",
              }}
            >
              {syncStatus.pasteableCode}
            </div>

            <div>
              <button type="button" className="btn" onClick={handleCopyCode}>
                {copied ? <Check size={14} /> : <Copy size={14} />}
                {copied ? "Copied" : "Copy Code"}
              </button>
            </div>
          </div>
        </section>

        {/* Right: Add Device Manually */}
        <section
          style={{
            display: "flex",
            flexDirection: "column",
            gap: 12,
            borderLeft: "1px solid var(--hairline)",
            paddingLeft: 28,
          }}
        >
          <h3 className="section-title" style={{ margin: 0 }}>
            Add Device Manually
          </h3>
          <p style={{ margin: 0, fontSize: 12.5, color: "var(--ink-secondary)" }}>
            Pair directly with another Collecto instance on your local network.
          </p>
          <form
            onSubmit={handlePairDevice}
            style={{ display: "flex", flexDirection: "column", gap: 10, marginTop: 4 }}
          >
            <input
              type="text"
              className="text-input"
              placeholder="Paste COLLECTO-CODE1:... or collecto1://sync?..."
              value={manualCode}
              onChange={(e) => setManualCode(e.target.value)}
            />
            <input
              type="text"
              className="text-input"
              placeholder="Optional IP:Port override (e.g. 192.168.1.42:8765)"
              value={manualHostPort}
              onChange={(e) => setManualHostPort(e.target.value)}
            />
            <div>
              <button type="submit" className="btn btn-primary" disabled={isPairing}>
                <Link2 size={15} />
                {isPairing ? "Pairing…" : "Pair Device"}
              </button>
            </div>
          </form>

          {pairFeedback && (
            <div
              className="toast-banner"
              style={{
                borderColor: pairFeedback.ok
                  ? "rgba(48, 209, 88, 0.45)"
                  : "rgba(255, 69, 58, 0.45)",
              }}
            >
              {pairFeedback.msg}
            </div>
          )}
        </section>
      </div>

      {/* Paired Devices List — Open Editorial Canvas */}
      <section className="editorial-section" style={{ borderTop: "none", paddingTop: 12 }}>
        <div className="section-header">
          <h3 className="section-title">
            Paired Devices (<span className="tabular-nums">{syncStatus.peers.length}</span>)
          </h3>
        </div>

        {syncStatus.peers.length === 0 ? (
          <div style={{ fontSize: 13.5, color: "var(--ink-secondary)", padding: "8px 0" }}>
            No paired devices yet. Scan the QR code above from your Android phone to start syncing.
          </div>
        ) : (
          <div>
            {syncStatus.peers.map((peer) => (
              <div key={peer.deviceId} className="editorial-row">
                <div className="recent-info" style={{ flex: 1 }}>
                  <div className="recent-title">{peer.deviceName}</div>
                  <div className="recent-sub tabular-nums">
                    {peer.host}:{peer.port} · Last synced: {formatShortTime(peer.lastSyncedAt)}
                  </div>
                </div>
                <button
                  type="button"
                  className="btn btn-danger"
                  onClick={() => handleRemovePeer(peer.deviceId)}
                  aria-label={`Remove ${peer.deviceName}`}
                >
                  <Trash2 size={14} />
                  Remove
                </button>
              </div>
            ))}
          </div>
        )}
      </section>
    </div>
  );
};
