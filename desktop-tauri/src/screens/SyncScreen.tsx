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
      width: 196,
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
      setPairFeedback({ ok: true, msg: `Paired with ${peer.deviceName} (${peer.host}:${peer.port})` });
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
    <div className="screen-stack">
      <div className="screen-header">
        <div>
          <h1 className="screen-title">LAN Sync</h1>
          <p className="screen-subtitle">{syncStatus.statusMessage}</p>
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

      <div className="sync-grid">
        {/* Live QR & Pasteable Code Card */}
        <section className="lg-surface pairing-card">
          <div className="qr-frame">
            {qrDataUrl ? (
              <img src={qrDataUrl} alt="Collecto LAN Sync QR Code" />
            ) : (
              <span style={{ color: "#475569", fontSize: 12 }}>Generating QR…</span>
            )}
          </div>

          <div style={{ flex: 1, minWidth: 0, display: "flex", flexDirection: "column", gap: 10 }}>
            <div>
              <span className={`status-pill ${syncStatus.isRunning ? "is-live" : ""}`}>
                {syncStatus.isRunning ? <Wifi size={12} /> : <WifiOff size={12} />}
                {syncStatus.isRunning
                  ? `LIVE • ${syncStatus.localIp}:${syncStatus.boundPort}`
                  : "Offline"}
              </span>
            </div>

            <div style={{ fontSize: 13, color: "var(--text-secondary)" }}>
              Scan this QR code from Collecto on Android, or copy the pairing code below.
            </div>

            <div className="code-box">{syncStatus.pasteableCode}</div>

            <div>
              <button type="button" className="btn" onClick={handleCopyCode}>
                {copied ? <Check size={14} /> : <Copy size={14} />}
                {copied ? "Copied" : "Copy Code"}
              </button>
            </div>
          </div>
        </section>

        {/* Add Device Manually */}
        <section className="lg-surface settings-card">
          <h3 className="section-title">Add Device Manually</h3>
          <form onSubmit={handlePairDevice} style={{ display: "flex", flexDirection: "column", gap: 10 }}>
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
            <button type="submit" className="btn btn-primary" disabled={isPairing}>
              <Link2 size={15} />
              {isPairing ? "Pairing…" : "Pair Device"}
            </button>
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

      {/* Paired Devices List */}
      <section className="lg-surface settings-card">
        <h3 className="section-title">Paired Devices ({syncStatus.peers.length})</h3>

        {syncStatus.peers.length === 0 ? (
          <div style={{ fontSize: 13, color: "var(--text-secondary)" }}>
            No paired devices yet. Scan the QR code above from your Android phone to start syncing.
          </div>
        ) : (
          <div className="recent-list">
            {syncStatus.peers.map((peer) => (
              <div key={peer.deviceId} className="recent-row" style={{ padding: "8px 4px" }}>
                <div className="recent-info">
                  <div className="recent-title">{peer.deviceName}</div>
                  <div className="recent-sub">
                    {peer.host}:{peer.port} • Last synced: {formatShortTime(peer.lastSyncedAt)}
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
