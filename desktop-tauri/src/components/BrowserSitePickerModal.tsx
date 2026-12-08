import React, { useEffect, useState } from "react";
import { motion, AnimatePresence } from "motion/react";
import { Globe, Plus, AlertTriangle, Check, X } from "lucide-react";
import type { MotionLevel } from "../api/tauri";
import { getSpringTransition } from "./motion/MotionPrimitives";

export interface BrowserSiteOption {
  domain: string;
  label: string;
  warning?: string;
  defaultChecked: boolean;
}

export const CURATED_MUSIC_SITES: readonly BrowserSiteOption[] = [
  { domain: "music.youtube.com", label: "YouTube Music", defaultChecked: true },
  { domain: "open.spotify.com", label: "Spotify Web Player", defaultChecked: true },
  { domain: "music.apple.com", label: "Apple Music Web", defaultChecked: true },
  { domain: "soundcloud.com", label: "SoundCloud", defaultChecked: true },
  { domain: "bandcamp.com", label: "Bandcamp", defaultChecked: true },
  { domain: "listen.tidal.com", label: "TIDAL Web", defaultChecked: true },
  { domain: "deezer.com", label: "Deezer", defaultChecked: true },
  {
    domain: "youtube.com",
    label: "YouTube (Main Site)",
    warning: "May also log non-music videos, podcasts, or tutorials.",
    defaultChecked: false,
  },
] as const;

export interface BrowserSitePickerModalProps {
  open: boolean;
  initialAllowedSites?: string[];
  motionLevel?: MotionLevel;
  onSaveSites: (domains: string[]) => void;
  onDisableBrowserTracking: () => void;
  onClose: () => void;
}

function normalizeDomainInput(raw: string): string {
  return raw
    .trim()
    .toLowerCase()
    .replace(/^https?:\/\//, "")
    .replace(/^www\./, "")
    .split("/")[0]
    .split("?")[0]
    .trim();
}

export const BrowserSitePickerModal: React.FC<BrowserSitePickerModalProps> = ({
  open,
  initialAllowedSites,
  motionLevel = "EXPRESSIVE",
  onSaveSites,
  onDisableBrowserTracking,
  onClose,
}) => {
  const [selected, setSelected] = useState<string[]>([]);
  const [customDomain, setCustomDomain] = useState("");

  useEffect(() => {
    if (!open) return;
    if (initialAllowedSites && initialAllowedSites.length > 0) {
      setSelected(Array.from(new Set(initialAllowedSites.map((d) => d.toLowerCase()))));
    } else {
      setSelected(
        CURATED_MUSIC_SITES.filter((s) => s.defaultChecked).map((s) => s.domain)
      );
    }
    setCustomDomain("");
  }, [open, initialAllowedSites]);

  useEffect(() => {
    if (!open) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [open, onClose]);

  const toggleDomain = (domain: string) => {
    setSelected((prev) =>
      prev.includes(domain) ? prev.filter((d) => d !== domain) : [...prev, domain]
    );
  };

  const handleAddCustom = () => {
    const clean = normalizeDomainInput(customDomain);
    if (!clean || !clean.includes(".")) return;
    if (!selected.includes(clean)) {
      setSelected((prev) => [...prev, clean]);
    }
    setCustomDomain("");
  };

  const customDomains = selected.filter(
    (d) => !CURATED_MUSIC_SITES.some((s) => s.domain === d)
  );

  return (
    <AnimatePresence>
      {open && (
        <motion.div
          key="browser-site-picker-overlay"
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.16 }}
          onClick={onClose}
          style={{
            position: "fixed",
            inset: 0,
            background: "rgba(0, 0, 0, 0.52)",
            zIndex: 85,
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            padding: 20,
          }}
        >
          <motion.div
            role="dialog"
            aria-modal="true"
            aria-label="Which websites should Collecto track?"
            initial={{ y: 20, scale: 0.96, opacity: 0 }}
            animate={{ y: 0, scale: 1, opacity: 1 }}
            exit={{ y: 16, scale: 0.96, opacity: 0 }}
            transition={getSpringTransition(motionLevel)}
            onClick={(e) => e.stopPropagation()}
            className="tahoe-glass"
            style={{
              width: "min(540px, 100%)",
              maxHeight: "86vh",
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
                alignItems: "flex-start",
                justifyContent: "space-between",
                gap: 12,
                padding: "20px 22px 16px",
                borderBottom: "1px solid var(--hairline)",
              }}
            >
              <div>
                <div
                  style={{
                    display: "inline-flex",
                    alignItems: "center",
                    gap: 6,
                    fontSize: 11,
                    fontWeight: 600,
                    letterSpacing: "0.06em",
                    textTransform: "uppercase",
                    color: "var(--accent)",
                  }}
                >
                  <Globe size={13} />
                  Browser Tracking
                </div>
                <h2
                  className="font-display display-heading"
                  style={{ margin: "6px 0 4px", fontSize: 22, fontWeight: 600 }}
                >
                  Which websites should Collecto track?
                </h2>
                <p
                  style={{
                    margin: 0,
                    fontSize: 13,
                    color: "var(--ink-secondary)",
                  }}
                >
                  Only selected domains will be logged when playing audio in your browser.
                </p>
              </div>
              <button
                type="button"
                onClick={onClose}
                aria-label="Close"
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
                  flexShrink: 0,
                }}
              >
                <X size={15} />
              </button>
            </div>

            {/* Site Checkboxes */}
            <div
              style={{
                flex: 1,
                overflowY: "auto",
                padding: "14px 22px",
                display: "flex",
                flexDirection: "column",
                gap: 6,
              }}
            >
              {CURATED_MUSIC_SITES.map((site) => {
                const checked = selected.includes(site.domain);
                return (
                  <label
                    key={site.domain}
                    style={{
                      display: "flex",
                      alignItems: "flex-start",
                      gap: 12,
                      padding: "10px 12px",
                      borderRadius: "var(--radius-md)",
                      border: checked
                        ? "1px solid rgba(var(--accent-rgb), 0.36)"
                        : "1px solid var(--hairline)",
                      background: checked
                        ? "rgba(var(--accent-rgb), 0.1)"
                        : "rgba(255, 255, 255, 0.02)",
                      cursor: "pointer",
                    }}
                  >
                    <input
                      type="checkbox"
                      checked={checked}
                      onChange={() => toggleDomain(site.domain)}
                      style={{ marginTop: 3, accentColor: "var(--accent)" }}
                    />
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <div
                        style={{
                          display: "flex",
                          alignItems: "center",
                          justifyContent: "space-between",
                          gap: 8,
                        }}
                      >
                        <span
                          style={{
                            fontSize: 13,
                            fontWeight: 600,
                            color: "var(--ink-primary)",
                          }}
                        >
                          {site.label}
                        </span>
                        <span
                          style={{
                            fontSize: 12,
                            color: "var(--ink-secondary)",
                          }}
                        >
                          {site.domain}
                        </span>
                      </div>
                      {site.warning && (
                        <div
                          style={{
                            marginTop: 5,
                            display: "flex",
                            alignItems: "center",
                            gap: 6,
                            fontSize: 11,
                            color: "#F5B95B",
                          }}
                        >
                          <AlertTriangle size={12} />
                          <span>{site.warning}</span>
                        </div>
                      )}
                    </div>
                  </label>
                );
              })}

              {customDomains.length > 0 && (
                <div style={{ marginTop: 8 }}>
                  <div
                    style={{
                      fontSize: 11,
                      fontWeight: 600,
                      letterSpacing: "0.06em",
                      textTransform: "uppercase",
                      color: "var(--ink-secondary)",
                      marginBottom: 6,
                    }}
                  >
                    Custom Domains
                  </div>
                  <div style={{ display: "flex", flexWrap: "wrap", gap: 6 }}>
                    {customDomains.map((domain) => (
                      <button
                        key={domain}
                        type="button"
                        onClick={() => toggleDomain(domain)}
                        style={{
                          display: "inline-flex",
                          alignItems: "center",
                          gap: 6,
                          padding: "5px 10px",
                          borderRadius: "var(--radius-pill)",
                          border: "1px solid rgba(var(--accent-rgb), 0.36)",
                          background: "rgba(var(--accent-rgb), 0.14)",
                          color: "var(--ink-primary)",
                          fontFamily: "var(--font-sans)",
                          fontSize: 12,
                          cursor: "pointer",
                        }}
                      >
                        <span>{domain}</span>
                        <X size={12} />
                      </button>
                    ))}
                  </div>
                </div>
              )}

              {/* Custom Domain Input */}
              <div
                style={{
                  marginTop: 10,
                  display: "flex",
                  gap: 8,
                }}
              >
                <input
                  type="text"
                  value={customDomain}
                  onChange={(e) => setCustomDomain(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === "Enter") {
                      e.preventDefault();
                      handleAddCustom();
                    }
                  }}
                  placeholder="Add custom domain (e.g. play.qobuz.com)"
                  style={{
                    flex: 1,
                    height: 36,
                    padding: "0 12px",
                    borderRadius: "var(--radius-sm)",
                    border: "1px solid var(--hairline-strong)",
                    background: "rgba(255, 255, 255, 0.04)",
                    color: "var(--ink-primary)",
                    fontFamily: "var(--font-sans)",
                    fontSize: 13,
                    outline: "none",
                  }}
                />
                <button
                  type="button"
                  onClick={handleAddCustom}
                  style={{
                    display: "inline-flex",
                    alignItems: "center",
                    gap: 6,
                    height: 36,
                    padding: "0 14px",
                    borderRadius: "var(--radius-sm)",
                    border: "1px solid var(--hairline-strong)",
                    background: "rgba(255, 255, 255, 0.06)",
                    color: "var(--ink-primary)",
                    fontFamily: "var(--font-sans)",
                    fontSize: 13,
                    fontWeight: 600,
                    cursor: "pointer",
                  }}
                >
                  <Plus size={14} />
                  Add
                </button>
              </div>
            </div>

            {/* Footer Actions */}
            <div
              style={{
                display: "flex",
                alignItems: "center",
                justifyContent: "space-between",
                gap: 10,
                padding: "14px 22px",
                borderTop: "1px solid var(--hairline)",
              }}
            >
              <button
                type="button"
                onClick={() => {
                  onDisableBrowserTracking();
                  onClose();
                }}
                style={{
                  height: 36,
                  padding: "0 14px",
                  borderRadius: "var(--radius-sm)",
                  border: "1px solid var(--hairline)",
                  background: "transparent",
                  color: "var(--ink-secondary)",
                  fontFamily: "var(--font-sans)",
                  fontSize: 13,
                  fontWeight: 500,
                  cursor: "pointer",
                }}
              >
                Don&apos;t Track Browsers
              </button>

              <button
                type="button"
                onClick={() => {
                  onSaveSites(selected);
                  onClose();
                }}
                style={{
                  display: "inline-flex",
                  alignItems: "center",
                  gap: 6,
                  height: 36,
                  padding: "0 18px",
                  borderRadius: "var(--radius-sm)",
                  border: "none",
                  background: "var(--accent)",
                  color: "var(--accent-ink)",
                  fontFamily: "var(--font-sans)",
                  fontSize: 13,
                  fontWeight: 600,
                  cursor: "pointer",
                }}
              >
                <Check size={15} />
                Save Websites
              </button>
            </div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
};
