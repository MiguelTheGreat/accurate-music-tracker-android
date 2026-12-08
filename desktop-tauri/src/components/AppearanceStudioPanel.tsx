import React from "react";
import {
  ArrowUp,
  ArrowDown,
  Eye,
  EyeOff,
  Sparkles,
  PictureInPicture2,
} from "lucide-react";
import type {
  CornerStyle,
  DesktopPreferences,
  MiniPlayerMode,
  MotionLevel,
  StageStyle,
  SurfaceSkin,
  ThemeMode,
  TypographyStyle,
} from "../api/tauri";
import { CURATED_PALETTES } from "../theme/paletteEngine";

export interface AppearanceStudioPanelProps {
  prefs: DesktopPreferences;
  onChangePrefs: (next: DesktopPreferences) => void;
  onToggleMiniPlayer?: () => void;
}

const DEFAULT_HOME_SHELVES: { id: string; label: string }[] = [
  { id: "stage", label: "Now Playing Stage" },
  { id: "kpis", label: "Today KPI Strip" },
  { id: "albums", label: "Recent Albums Shelf" },
  { id: "recent", label: "Recent Listens Feed" },
];

const THEME_MODES: { id: ThemeMode; label: string }[] = [
  { id: "SYSTEM", label: "System" },
  { id: "DARK", label: "Dark" },
  { id: "LIGHT", label: "Light" },
  { id: "AMOLED", label: "AMOLED" },
];

const SURFACE_SKINS: { id: SurfaceSkin; label: string; desc: string }[] = [
  { id: "SILK", label: "Silk", desc: "Weightless open editorial sheen" },
  { id: "GOUACHE", label: "Gouache", desc: "Tactile matte tonal pigment" },
  { id: "SOFT_GLASS", label: "Soft Glass", desc: "Tahoe optical liquid glass" },
];

const TYPOGRAPHY_STYLES: { id: TypographyStyle; label: string; sample: string }[] = [
  { id: "EDITORIAL", label: "Editorial", sample: "Fraunces + Plus Jakarta" },
  { id: "EXPRESSIVE", label: "Expressive", sample: "Bricolage + Plus Jakarta" },
  { id: "CLASSIC", label: "Classic", sample: "Instrument Serif + DM Sans" },
  { id: "HUMANIST", label: "Humanist", sample: "DM Sans Unified" },
];

const CORNER_STYLES: { id: CornerStyle; label: string }[] = [
  { id: "SOFT", label: "Soft" },
  { id: "ROUNDED", label: "Rounded" },
  { id: "CRISP", label: "Crisp" },
];

const MOTION_LEVELS: { id: MotionLevel; label: string }[] = [
  { id: "EXPRESSIVE", label: "Expressive" },
  { id: "SUBTLE", label: "Subtle" },
  { id: "REDUCED", label: "Reduced" },
];

const STAGE_STYLES: { id: StageStyle; label: string }[] = [
  { id: "GALLERY", label: "Gallery" },
  { id: "VINYL", label: "Vinyl" },
  { id: "SLEEVE", label: "Sleeve" },
];

const MINI_PLAYER_MODES: { id: MiniPlayerMode; label: string }[] = [
  { id: "DOCKED", label: "Pill" },
  { id: "COMPACT", label: "Compact" },
  { id: "ARTWORK_ONLY", label: "Sleeve" },
];

export const AppearanceStudioPanel: React.FC<AppearanceStudioPanelProps> = ({
  prefs,
  onChangePrefs,
  onToggleMiniPlayer,
}) => {
  const patch = (partial: Partial<DesktopPreferences>) => {
    onChangePrefs({ ...prefs, ...partial });
  };

  const shelfOrder =
    prefs.homeShelfOrder && prefs.homeShelfOrder.length > 0
      ? prefs.homeShelfOrder
      : DEFAULT_HOME_SHELVES.map((s) => s.id);
  const hiddenShelves = prefs.hiddenHomeSections ?? [];

  const moveShelf = (idx: number, dir: -1 | 1) => {
    const target = idx + dir;
    if (target < 0 || target >= shelfOrder.length) return;
    const next = [...shelfOrder];
    const [moved] = next.splice(idx, 1);
    next.splice(target, 0, moved);
    patch({ homeShelfOrder: next });
  };

  const toggleShelfVisibility = (id: string) => {
    const isHidden = hiddenShelves.includes(id);
    const next = isHidden
      ? hiddenShelves.filter((x) => x !== id)
      : [...hiddenShelves, id];
    patch({ hiddenHomeSections: next });
  };

  const pillButtonStyle = (active: boolean): React.CSSProperties => ({
    height: 32,
    padding: "0 13px",
    borderRadius: "var(--radius-pill)",
    border: active ? "1px solid var(--accent)" : "1px solid var(--hairline)",
    background: active ? "rgba(var(--accent-rgb), 0.18)" : "transparent",
    color: active ? "var(--ink-primary)" : "var(--ink-secondary)",
    fontFamily: "var(--font-sans)",
    fontSize: 12,
    fontWeight: active ? 600 : 500,
    cursor: "pointer",
  });

  return (
    <div style={{ display: "flex", flexDirection: "column", gap: 4 }}>
      {/* Theme Mode & Artwork-Reactive Aura */}
      <section className="editorial-section">
        <h3
          className="font-display display-heading"
          style={{ margin: "0 0 12px", fontSize: 18, fontWeight: 600 }}
        >
          Theme &amp; Chromatic Aura
        </h3>

        <div style={{ display: "flex", flexWrap: "wrap", gap: 8, marginBottom: 16 }}>
          {THEME_MODES.map((m) => (
            <button
              key={m.id}
              type="button"
              onClick={() => patch({ themeMode: m.id })}
              style={pillButtonStyle(prefs.themeMode === m.id)}
            >
              {m.label}
            </button>
          ))}
        </div>

        <label
          style={{
            display: "flex",
            alignItems: "center",
            justifyContent: "space-between",
            gap: 12,
            padding: "10px 0",
            cursor: "pointer",
          }}
        >
          <div>
            <div
              style={{
                display: "flex",
                alignItems: "center",
                gap: 6,
                fontSize: 14,
                fontWeight: 600,
                color: "var(--ink-primary)",
              }}
            >
              <Sparkles size={14} style={{ color: "var(--accent)" }} />
              Artwork-Reactive Aura
            </div>
            <div style={{ fontSize: 12, color: "var(--ink-secondary)", marginTop: 2 }}>
              Automatically adapts the canvas wash and accents to the currently playing cover art.
            </div>
          </div>
          <input
            type="checkbox"
            checked={prefs.artworkAuraEnabled ?? true}
            onChange={(e) => patch({ artworkAuraEnabled: e.target.checked })}
            style={{ accentColor: "var(--accent)", width: 18, height: 18 }}
          />
        </label>
      </section>

      {/* 6 Curated Palettes + Custom Hue Slider */}
      <section className="editorial-section">
        <h3
          className="font-display display-heading"
          style={{ margin: "0 0 12px", fontSize: 18, fontWeight: 600 }}
        >
          Curated Palettes
        </h3>

        <div
          style={{
            display: "grid",
            gridTemplateColumns: "repeat(auto-fill, minmax(175px, 1fr))",
            gap: 10,
          }}
        >
          {CURATED_PALETTES.map((pal) => {
            const active =
              (prefs.paletteId ?? "velvet-plum") === pal.id &&
              prefs.customHue == null;
            return (
              <button
                key={pal.id}
                type="button"
                onClick={() => patch({ paletteId: pal.id, customHue: null })}
                style={{
                  textAlign: "left",
                  padding: "12px",
                  borderRadius: "var(--radius-md)",
                  border: active
                    ? "1px solid var(--accent)"
                    : "1px solid var(--hairline)",
                  background: active
                    ? "rgba(var(--accent-rgb), 0.14)"
                    : "rgba(255, 255, 255, 0.02)",
                  cursor: "pointer",
                }}
              >
                <div style={{ display: "flex", alignItems: "center", gap: 6, marginBottom: 8 }}>
                  <span
                    style={{
                      width: 14,
                      height: 14,
                      borderRadius: "50%",
                      background: pal.darkCanvas,
                      border: "1px solid rgba(255,255,255,0.2)",
                    }}
                  />
                  <span
                    style={{
                      width: 14,
                      height: 14,
                      borderRadius: "50%",
                      background: pal.accent,
                    }}
                  />
                  <span
                    style={{
                      width: 14,
                      height: 14,
                      borderRadius: "50%",
                      background: pal.accent2,
                    }}
                  />
                </div>
                <div
                  style={{
                    fontFamily: "var(--font-sans)",
                    fontSize: 13,
                    fontWeight: 600,
                    color: "var(--ink-primary)",
                  }}
                >
                  {pal.name}
                </div>
                <div
                  style={{
                    fontFamily: "var(--font-sans)",
                    fontSize: 11,
                    color: "var(--ink-secondary)",
                    marginTop: 2,
                  }}
                >
                  {pal.tagline}
                </div>
              </button>
            );
          })}
        </div>

        {/* Custom Hue Slider */}
        <div style={{ marginTop: 16 }}>
          <div
            style={{
              display: "flex",
              alignItems: "center",
              justifyContent: "space-between",
              marginBottom: 6,
            }}
          >
            <span style={{ fontSize: 13, fontWeight: 600, color: "var(--ink-primary)" }}>
              Custom Hue Override
            </span>
            <span className="tabular-nums tnum" style={{ fontSize: 12, color: "var(--ink-secondary)" }}>
              {typeof prefs.customHue === "number" ? `${Math.round(prefs.customHue)}°` : "Off (Palette)"}
            </span>
          </div>
          <div style={{ display: "flex", alignItems: "center", gap: 10 }}>
            <input
              type="range"
              min={0}
              max={360}
              value={typeof prefs.customHue === "number" ? prefs.customHue : 275}
              onChange={(e) => patch({ customHue: Number(e.target.value) })}
              style={{ flex: 1, accentColor: "var(--accent)" }}
            />
            {typeof prefs.customHue === "number" && (
              <button
                type="button"
                onClick={() => patch({ customHue: null })}
                style={pillButtonStyle(false)}
              >
                Reset
              </button>
            )}
          </div>
        </div>
      </section>

      {/* Surface Skin, Typography, Corners, Motion, Stage */}
      <section className="editorial-section">
        <h3
          className="font-display display-heading"
          style={{ margin: "0 0 12px", fontSize: 18, fontWeight: 600 }}
        >
          Surface Skin &amp; Craft
        </h3>

        <div
          style={{
            display: "grid",
            gridTemplateColumns: "repeat(auto-fit, minmax(160px, 1fr))",
            gap: 10,
            marginBottom: 18,
          }}
        >
          {SURFACE_SKINS.map((skin) => {
            const active = (prefs.surfaceSkin ?? "SILK") === skin.id;
            return (
              <button
                key={skin.id}
                type="button"
                onClick={() => patch({ surfaceSkin: skin.id })}
                style={{
                  textAlign: "left",
                  padding: "12px",
                  borderRadius: "var(--radius-md)",
                  border: active
                    ? "1px solid var(--accent)"
                    : "1px solid var(--hairline)",
                  background: active
                    ? "rgba(var(--accent-rgb), 0.14)"
                    : "transparent",
                  cursor: "pointer",
                }}
              >
                <div style={{ fontSize: 13, fontWeight: 600, color: "var(--ink-primary)" }}>
                  {skin.label}
                </div>
                <div style={{ fontSize: 11, color: "var(--ink-secondary)", marginTop: 3 }}>
                  {skin.desc}
                </div>
              </button>
            );
          })}
        </div>

        <div style={{ marginBottom: 16 }}>
          <div style={{ fontSize: 12, fontWeight: 600, color: "var(--ink-secondary)", marginBottom: 8 }}>
            Typography Personality (Zero Monospace)
          </div>
          <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(150px, 1fr))", gap: 8 }}>
            {TYPOGRAPHY_STYLES.map((t) => {
              const active = (prefs.typographyStyle ?? "EDITORIAL") === t.id;
              return (
                <button
                  key={t.id}
                  type="button"
                  onClick={() => patch({ typographyStyle: t.id })}
                  style={{
                    textAlign: "left",
                    padding: "10px 12px",
                    borderRadius: "var(--radius-sm)",
                    border: active ? "1px solid var(--accent)" : "1px solid var(--hairline)",
                    background: active ? "rgba(var(--accent-rgb), 0.14)" : "transparent",
                    cursor: "pointer",
                  }}
                >
                  <div style={{ fontSize: 13, fontWeight: 600, color: "var(--ink-primary)" }}>
                    {t.label}
                  </div>
                  <div style={{ fontSize: 11, color: "var(--ink-secondary)", marginTop: 2 }}>
                    {t.sample}
                  </div>
                </button>
              );
            })}
          </div>
        </div>

        <div style={{ display: "flex", flexWrap: "wrap", gap: 20 }}>
          <div>
            <div style={{ fontSize: 12, fontWeight: 600, color: "var(--ink-secondary)", marginBottom: 8 }}>
              Corners
            </div>
            <div style={{ display: "flex", gap: 6 }}>
              {CORNER_STYLES.map((c) => (
                <button
                  key={c.id}
                  type="button"
                  onClick={() => patch({ cornerStyle: c.id })}
                  style={pillButtonStyle((prefs.cornerStyle ?? "SOFT") === c.id)}
                >
                  {c.label}
                </button>
              ))}
            </div>
          </div>

          <div>
            <div style={{ fontSize: 12, fontWeight: 600, color: "var(--ink-secondary)", marginBottom: 8 }}>
              Motion Level
            </div>
            <div style={{ display: "flex", gap: 6 }}>
              {MOTION_LEVELS.map((m) => (
                <button
                  key={m.id}
                  type="button"
                  onClick={() => patch({ motionLevel: m.id })}
                  style={pillButtonStyle((prefs.motionLevel ?? "EXPRESSIVE") === m.id)}
                >
                  {m.label}
                </button>
              ))}
            </div>
          </div>

          <div>
            <div style={{ fontSize: 12, fontWeight: 600, color: "var(--ink-secondary)", marginBottom: 8 }}>
              Stage Artwork Style
            </div>
            <div style={{ display: "flex", gap: 6 }}>
              {STAGE_STYLES.map((s) => (
                <button
                  key={s.id}
                  type="button"
                  onClick={() => patch({ stageStyle: s.id })}
                  style={pillButtonStyle((prefs.stageStyle ?? "GALLERY") === s.id)}
                >
                  {s.label}
                </button>
              ))}
            </div>
          </div>
        </div>
      </section>

      {/* Mini-Player Controls */}
      <section className="editorial-section">
        <div
          style={{
            display: "flex",
            alignItems: "center",
            justifyContent: "space-between",
            marginBottom: 12,
          }}
        >
          <h3
            className="font-display display-heading"
            style={{ margin: 0, fontSize: 18, fontWeight: 600 }}
          >
            Floating Mini-Player
          </h3>
          {onToggleMiniPlayer && (
            <button
              type="button"
              onClick={onToggleMiniPlayer}
              style={{
                ...pillButtonStyle(Boolean(prefs.miniWidgetEnabled)),
                display: "inline-flex",
                alignItems: "center",
                gap: 6,
              }}
            >
              <PictureInPicture2 size={14} />
              {prefs.miniWidgetEnabled ? "Hide Mini-Player" : "Open Mini-Player"}
            </button>
          )}
        </div>

        <div style={{ display: "flex", flexWrap: "wrap", alignItems: "center", gap: 16 }}>
          <div style={{ display: "flex", gap: 6 }}>
            {MINI_PLAYER_MODES.map((m) => (
              <button
                key={m.id}
                type="button"
                onClick={() => patch({ miniPlayerMode: m.id })}
                style={pillButtonStyle((prefs.miniPlayerMode ?? "DOCKED") === m.id)}
              >
                {m.label}
              </button>
            ))}
          </div>

          <div style={{ display: "flex", alignItems: "center", gap: 10, minWidth: 200 }}>
            <span style={{ fontSize: 12, color: "var(--ink-secondary)" }}>Opacity</span>
            <input
              type="range"
              min={50}
              max={100}
              value={Math.round((prefs.miniPlayerOpacity ?? 0.92) * 100)}
              onChange={(e) =>
                patch({ miniPlayerOpacity: Number(e.target.value) / 100 })
              }
              style={{ flex: 1, accentColor: "var(--accent)" }}
            />
            <span className="tabular-nums tnum" style={{ fontSize: 12, color: "var(--ink-secondary)" }}>
              {Math.round((prefs.miniPlayerOpacity ?? 0.92) * 100)}%
            </span>
          </div>
        </div>
      </section>

      {/* Home Shelf Visibility & Order */}
      <section className="editorial-section">
        <h3
          className="font-display display-heading"
          style={{ margin: "0 0 10px", fontSize: 18, fontWeight: 600 }}
        >
          Home Shelf Order &amp; Visibility
        </h3>

        <div>
          {shelfOrder.map((id, idx) => {
            const meta = DEFAULT_HOME_SHELVES.find((s) => s.id === id);
            const isHidden = hiddenShelves.includes(id);
            return (
              <div
                key={id}
                className="editorial-row"
                style={{ justifyContent: "space-between", padding: "10px 4px" }}
              >
                <span
                  style={{
                    fontSize: 13,
                    fontWeight: 500,
                    color: isHidden ? "var(--ink-secondary)" : "var(--ink-primary)",
                    opacity: isHidden ? 0.6 : 1,
                  }}
                >
                  {meta?.label ?? id}
                </span>
                <div style={{ display: "flex", alignItems: "center", gap: 4 }}>
                  <button
                    type="button"
                    disabled={idx === 0}
                    onClick={() => moveShelf(idx, -1)}
                    aria-label="Move up"
                    style={{
                      width: 28,
                      height: 28,
                      borderRadius: "var(--radius-sm)",
                      border: "1px solid var(--hairline)",
                      background: "transparent",
                      color: "var(--ink-secondary)",
                      display: "inline-flex",
                      alignItems: "center",
                      justifyContent: "center",
                      cursor: idx === 0 ? "not-allowed" : "pointer",
                      opacity: idx === 0 ? 0.35 : 1,
                    }}
                  >
                    <ArrowUp size={13} />
                  </button>
                  <button
                    type="button"
                    disabled={idx === shelfOrder.length - 1}
                    onClick={() => moveShelf(idx, 1)}
                    aria-label="Move down"
                    style={{
                      width: 28,
                      height: 28,
                      borderRadius: "var(--radius-sm)",
                      border: "1px solid var(--hairline)",
                      background: "transparent",
                      color: "var(--ink-secondary)",
                      display: "inline-flex",
                      alignItems: "center",
                      justifyContent: "center",
                      cursor: idx === shelfOrder.length - 1 ? "not-allowed" : "pointer",
                      opacity: idx === shelfOrder.length - 1 ? 0.35 : 1,
                    }}
                  >
                    <ArrowDown size={13} />
                  </button>
                  <button
                    type="button"
                    onClick={() => toggleShelfVisibility(id)}
                    aria-label={isHidden ? "Show section" : "Hide section"}
                    style={{
                      width: 28,
                      height: 28,
                      borderRadius: "var(--radius-sm)",
                      border: "1px solid var(--hairline)",
                      background: isHidden
                        ? "transparent"
                        : "rgba(var(--accent-rgb), 0.14)",
                      color: isHidden ? "var(--ink-secondary)" : "var(--accent)",
                      display: "inline-flex",
                      alignItems: "center",
                      justifyContent: "center",
                      cursor: "pointer",
                    }}
                  >
                    {isHidden ? <EyeOff size={13} /> : <Eye size={13} />}
                  </button>
                </div>
              </div>
            );
          })}
        </div>
      </section>
    </div>
  );
};
