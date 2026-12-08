import React, { useEffect, useMemo, useRef, useState } from "react";
import { motion, AnimatePresence } from "motion/react";
import {
  Search,
  Sparkles,
  Sun,
  Moon,
  Contrast,
  PictureInPicture2,
  Maximize2,
  RefreshCw,
  Disc3,
  User,
  Music,
  ArrowRight,
} from "lucide-react";
import {
  searchLibraryQuick,
  type EntityType,
  type MotionLevel,
  type QuickSearchResult,
  type SurfaceSkin,
  type ThemeMode,
} from "../api/tauri";
import { NAV_ITEMS, type NavTab } from "./NavigationRail";
import { getSpringTransition } from "./motion/MotionPrimitives";

export interface CommandPaletteProps {
  open: boolean;
  motionLevel?: MotionLevel;
  onClose: () => void;
  onNavigate: (tab: NavTab) => void;
  onSelectEntity: (entityType: EntityType, name: string, artist?: string | null) => void;
  onSwitchSkin: (skin: SurfaceSkin) => void;
  onSwitchTheme: (theme: ThemeMode) => void;
  onToggleMiniPlayer: () => void;
  onOpenAmbientStage: () => void;
  onSyncNow: () => void;
}

interface QuickAction {
  id: string;
  label: string;
  category: string;
  icon: React.ReactNode;
  run: () => void;
}

export const CommandPalette: React.FC<CommandPaletteProps> = ({
  open,
  motionLevel = "EXPRESSIVE",
  onClose,
  onNavigate,
  onSelectEntity,
  onSwitchSkin,
  onSwitchTheme,
  onToggleMiniPlayer,
  onOpenAmbientStage,
  onSyncNow,
}) => {
  const [query, setQuery] = useState("");
  const [results, setResults] = useState<QuickSearchResult>({
    tracks: [],
    artists: [],
    albums: [],
  });
  const [searching, setSearching] = useState(false);
  const inputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (!open) {
      setQuery("");
      setResults({ tracks: [], artists: [], albums: [] });
      return;
    }
    const timer = window.setTimeout(() => inputRef.current?.focus(), 30);
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    window.addEventListener("keydown", onKeyDown);
    return () => {
      window.clearTimeout(timer);
      window.removeEventListener("keydown", onKeyDown);
    };
  }, [open, onClose]);

  useEffect(() => {
    if (!open) return;
    const trimmed = query.trim();
    if (!trimmed) {
      setResults({ tracks: [], artists: [], albums: [] });
      setSearching(false);
      return;
    }

    let cancelled = false;
    setSearching(true);
    const handle = window.setTimeout(() => {
      searchLibraryQuick(trimmed, 6)
        .then((res) => {
          if (!cancelled) setResults(res);
        })
        .catch(() => {})
        .finally(() => {
          if (!cancelled) setSearching(false);
        });
    }, 110);

    return () => {
      cancelled = true;
      window.clearTimeout(handle);
    };
  }, [open, query]);

  const actions = useMemo<QuickAction[]>(() => {
    const list: QuickAction[] = [
      ...NAV_ITEMS.map((item) => {
        const Icon = item.icon;
        return {
          id: `nav-${item.id}`,
          label: `Go to ${item.label}`,
          category: "Navigation",
          icon: <Icon size={15} />,
          run: () => {
            onNavigate(item.id);
            onClose();
          },
        };
      }),
      {
        id: "skin-silk",
        label: "Switch Skin: Silk",
        category: "Appearance",
        icon: <Sparkles size={15} />,
        run: () => {
          onSwitchSkin("SILK");
          onClose();
        },
      },
      {
        id: "skin-gouache",
        label: "Switch Skin: Gouache",
        category: "Appearance",
        icon: <Sparkles size={15} />,
        run: () => {
          onSwitchSkin("GOUACHE");
          onClose();
        },
      },
      {
        id: "skin-soft-glass",
        label: "Switch Skin: Soft Glass",
        category: "Appearance",
        icon: <Sparkles size={15} />,
        run: () => {
          onSwitchSkin("SOFT_GLASS");
          onClose();
        },
      },
      {
        id: "theme-dark",
        label: "Switch Theme: Dark",
        category: "Theme",
        icon: <Moon size={15} />,
        run: () => {
          onSwitchTheme("DARK");
          onClose();
        },
      },
      {
        id: "theme-light",
        label: "Switch Theme: Light",
        category: "Theme",
        icon: <Sun size={15} />,
        run: () => {
          onSwitchTheme("LIGHT");
          onClose();
        },
      },
      {
        id: "theme-amoled",
        label: "Switch Theme: AMOLED",
        category: "Theme",
        icon: <Contrast size={15} />,
        run: () => {
          onSwitchTheme("AMOLED");
          onClose();
        },
      },
      {
        id: "toggle-mini-player",
        label: "Toggle Floating Mini-Player",
        category: "Window",
        icon: <PictureInPicture2 size={15} />,
        run: () => {
          onToggleMiniPlayer();
          onClose();
        },
      },
      {
        id: "open-ambient-stage",
        label: "Open Ambient Stage (F11)",
        category: "Stage",
        icon: <Maximize2 size={15} />,
        run: () => {
          onOpenAmbientStage();
          onClose();
        },
      },
      {
        id: "sync-now",
        label: "Sync Now with Paired Devices",
        category: "Sync",
        icon: <RefreshCw size={15} />,
        run: () => {
          onSyncNow();
          onClose();
        },
      },
    ];

    const q = query.trim().toLowerCase();
    if (!q) return list;
    return list.filter(
      (a) =>
        a.label.toLowerCase().includes(q) || a.category.toLowerCase().includes(q)
    );
  }, [
    query,
    onNavigate,
    onSwitchSkin,
    onSwitchTheme,
    onToggleMiniPlayer,
    onOpenAmbientStage,
    onSyncNow,
    onClose,
  ]);

  const hasLibraryMatches =
    results.tracks.length > 0 ||
    results.artists.length > 0 ||
    results.albums.length > 0;

  return (
    <AnimatePresence>
      {open && (
        <motion.div
          key="cmd-palette-overlay"
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.14 }}
          onClick={onClose}
          style={{
            position: "fixed",
            inset: 0,
            background: "rgba(0, 0, 0, 0.45)",
            zIndex: 90,
            display: "flex",
            alignItems: "flex-start",
            justifyContent: "center",
            paddingTop: "12vh",
          }}
        >
          <motion.div
            role="dialog"
            aria-modal="true"
            aria-label="Command Palette"
            initial={{ y: -16, scale: 0.97, opacity: 0 }}
            animate={{ y: 0, scale: 1, opacity: 1 }}
            exit={{ y: -12, scale: 0.97, opacity: 0 }}
            transition={getSpringTransition(motionLevel)}
            onClick={(e) => e.stopPropagation()}
            className="tahoe-glass"
            style={{
              width: "min(620px, calc(100vw - 32px))",
              maxHeight: "72vh",
              borderRadius: "var(--radius-xl)",
              display: "flex",
              flexDirection: "column",
              overflow: "hidden",
            }}
          >
            {/* Search Input */}
            <div
              style={{
                display: "flex",
                alignItems: "center",
                gap: 12,
                padding: "14px 18px",
                borderBottom: "1px solid var(--hairline)",
              }}
            >
              <Search size={18} style={{ color: "var(--accent)", flexShrink: 0 }} />
              <input
                ref={inputRef}
                type="text"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="Search tracks, artists, albums, or run a command..."
                style={{
                  flex: 1,
                  border: "none",
                  outline: "none",
                  background: "transparent",
                  color: "var(--ink-primary)",
                  fontFamily: "var(--font-sans)",
                  fontSize: 15,
                }}
              />
              <span
                className="tabular-nums tnum"
                style={{
                  fontSize: 11,
                  color: "var(--ink-secondary)",
                  padding: "2px 7px",
                  borderRadius: 6,
                  border: "1px solid var(--hairline)",
                }}
              >
                Esc
              </span>
            </div>

            {/* Results & Actions */}
            <div style={{ overflowY: "auto", padding: "10px 12px 14px" }}>
              {searching && (
                <div
                  style={{
                    padding: "10px 8px",
                    fontSize: 12,
                    color: "var(--ink-secondary)",
                  }}
                >
                  Searching archive...
                </div>
              )}

              {hasLibraryMatches && (
                <div style={{ marginBottom: 12 }}>
                  {results.tracks.length > 0 && (
                    <div style={{ marginBottom: 8 }}>
                      <div
                        style={{
                          padding: "6px 8px",
                          fontSize: 11,
                          fontWeight: 600,
                          letterSpacing: "0.06em",
                          textTransform: "uppercase",
                          color: "var(--ink-secondary)",
                        }}
                      >
                        Tracks
                      </div>
                      {results.tracks.map((t, i) => (
                        <button
                          key={`track-${t.name}-${i}`}
                          type="button"
                          onClick={() => {
                            onSelectEntity("TRACK", t.name, t.subtitle);
                            onClose();
                          }}
                          style={{
                            width: "100%",
                            display: "flex",
                            alignItems: "center",
                            justifyContent: "space-between",
                            gap: 10,
                            padding: "9px 10px",
                            borderRadius: "var(--radius-sm)",
                            border: "none",
                            background: "transparent",
                            color: "var(--ink-primary)",
                            fontFamily: "var(--font-sans)",
                            fontSize: 13,
                            textAlign: "left",
                            cursor: "pointer",
                          }}
                        >
                          <span style={{ display: "flex", alignItems: "center", gap: 10, minWidth: 0 }}>
                            <Music size={14} style={{ color: "var(--accent)", flexShrink: 0 }} />
                            <span style={{ overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>
                              {t.name}
                              {t.subtitle ? ` — ${t.subtitle}` : ""}
                            </span>
                          </span>
                          <span className="tabular-nums tnum" style={{ fontSize: 11, color: "var(--ink-secondary)" }}>
                            {t.playCount} plays
                          </span>
                        </button>
                      ))}
                    </div>
                  )}

                  {results.artists.length > 0 && (
                    <div style={{ marginBottom: 8 }}>
                      <div
                        style={{
                          padding: "6px 8px",
                          fontSize: 11,
                          fontWeight: 600,
                          letterSpacing: "0.06em",
                          textTransform: "uppercase",
                          color: "var(--ink-secondary)",
                        }}
                      >
                        Artists
                      </div>
                      {results.artists.map((a, i) => (
                        <button
                          key={`artist-${a.name}-${i}`}
                          type="button"
                          onClick={() => {
                            onSelectEntity("ARTIST", a.name);
                            onClose();
                          }}
                          style={{
                            width: "100%",
                            display: "flex",
                            alignItems: "center",
                            justifyContent: "space-between",
                            gap: 10,
                            padding: "9px 10px",
                            borderRadius: "var(--radius-sm)",
                            border: "none",
                            background: "transparent",
                            color: "var(--ink-primary)",
                            fontFamily: "var(--font-sans)",
                            fontSize: 13,
                            textAlign: "left",
                            cursor: "pointer",
                          }}
                        >
                          <span style={{ display: "flex", alignItems: "center", gap: 10 }}>
                            <User size={14} style={{ color: "var(--accent)" }} />
                            <span>{a.name}</span>
                          </span>
                          <span className="tabular-nums tnum" style={{ fontSize: 11, color: "var(--ink-secondary)" }}>
                            {a.playCount} plays
                          </span>
                        </button>
                      ))}
                    </div>
                  )}

                  {results.albums.length > 0 && (
                    <div>
                      <div
                        style={{
                          padding: "6px 8px",
                          fontSize: 11,
                          fontWeight: 600,
                          letterSpacing: "0.06em",
                          textTransform: "uppercase",
                          color: "var(--ink-secondary)",
                        }}
                      >
                        Albums
                      </div>
                      {results.albums.map((al, i) => (
                        <button
                          key={`album-${al.name}-${i}`}
                          type="button"
                          onClick={() => {
                            onSelectEntity("ALBUM", al.name, al.subtitle);
                            onClose();
                          }}
                          style={{
                            width: "100%",
                            display: "flex",
                            alignItems: "center",
                            justifyContent: "space-between",
                            gap: 10,
                            padding: "9px 10px",
                            borderRadius: "var(--radius-sm)",
                            border: "none",
                            background: "transparent",
                            color: "var(--ink-primary)",
                            fontFamily: "var(--font-sans)",
                            fontSize: 13,
                            textAlign: "left",
                            cursor: "pointer",
                          }}
                        >
                          <span style={{ display: "flex", alignItems: "center", gap: 10, minWidth: 0 }}>
                            <Disc3 size={14} style={{ color: "var(--accent)", flexShrink: 0 }} />
                            <span style={{ overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>
                              {al.name}
                              {al.subtitle ? ` — ${al.subtitle}` : ""}
                            </span>
                          </span>
                          <span className="tabular-nums tnum" style={{ fontSize: 11, color: "var(--ink-secondary)" }}>
                            {al.playCount} plays
                          </span>
                        </button>
                      ))}
                    </div>
                  )}
                </div>
              )}

              {/* Quick Actions */}
              {actions.length > 0 && (
                <div>
                  <div
                    style={{
                      padding: "6px 8px",
                      fontSize: 11,
                      fontWeight: 600,
                      letterSpacing: "0.06em",
                      textTransform: "uppercase",
                      color: "var(--ink-secondary)",
                    }}
                  >
                    Quick Actions
                  </div>
                  {actions.map((action) => (
                    <button
                      key={action.id}
                      type="button"
                      onClick={action.run}
                      style={{
                        width: "100%",
                        display: "flex",
                        alignItems: "center",
                        justifyContent: "space-between",
                        gap: 10,
                        padding: "9px 10px",
                        borderRadius: "var(--radius-sm)",
                        border: "none",
                        background: "transparent",
                        color: "var(--ink-primary)",
                        fontFamily: "var(--font-sans)",
                        fontSize: 13,
                        textAlign: "left",
                        cursor: "pointer",
                      }}
                    >
                      <span style={{ display: "flex", alignItems: "center", gap: 10 }}>
                        <span style={{ color: "var(--accent)", display: "inline-flex" }}>
                          {action.icon}
                        </span>
                        <span>{action.label}</span>
                      </span>
                      <span
                        style={{
                          display: "inline-flex",
                          alignItems: "center",
                          gap: 6,
                          fontSize: 11,
                          color: "var(--ink-secondary)",
                        }}
                      >
                        {action.category}
                        <ArrowRight size={12} />
                      </span>
                    </button>
                  ))}
                </div>
              )}
            </div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
};
