import type {
  CornerStyle,
  DesktopPreferences,
  MotionLevel,
  SurfaceSkin,
  ThemeMode,
  TypographyStyle,
} from "../api/tauri";

export interface CuratedPalette {
  id:
    | "velvet-plum"
    | "terracotta-dusk"
    | "botanical-jade"
    | "cobalt-atelier"
    | "rosewood-ink"
    | "sunlit-ochre";
  name: string;
  tagline: string;
  darkCanvas: string;
  lightCanvas: string;
  accent: string;
  accent2: string;
  darkInkPrimary: string;
  darkInkSecondary: string;
  lightInkPrimary: string;
  lightInkSecondary: string;
}

export interface ExtractedPalette {
  accent: string;
  accent2: string;
  darkCanvas: string;
  lightCanvas: string;
  hue: number;
}

export const CURATED_PALETTES: readonly CuratedPalette[] = [
  {
    id: "velvet-plum",
    name: "Velvet Plum",
    tagline: "Deep nocturnal plum with orchid & warm rose highlights",
    darkCanvas: "#120D18",
    lightCanvas: "#F7F3FA",
    accent: "#C882FF",
    accent2: "#FF7EB6",
    darkInkPrimary: "#FAF6FF",
    darkInkSecondary: "#C4B5D6",
    lightInkPrimary: "#1D132B",
    lightInkSecondary: "#5A4870",
  },
  {
    id: "terracotta-dusk",
    name: "Terracotta Dusk",
    tagline: "Warm kiln clay, burnt sienna & twilight amber",
    darkCanvas: "#18100D",
    lightCanvas: "#FAF4F0",
    accent: "#FF8559",
    accent2: "#F5B95B",
    darkInkPrimary: "#FFF7F3",
    darkInkSecondary: "#D4B8AC",
    lightInkPrimary: "#2A1811",
    lightInkSecondary: "#6E4D3E",
  },
  {
    id: "botanical-jade",
    name: "Botanical Jade",
    tagline: "Forest moss, celadon mist & sunlit sage",
    darkCanvas: "#0C1512",
    lightCanvas: "#F1F7F4",
    accent: "#4CD9A4",
    accent2: "#7CD4FF",
    darkInkPrimary: "#F2FBF7",
    darkInkSecondary: "#AAC9BC",
    lightInkPrimary: "#10241C",
    lightInkSecondary: "#3F6355",
  },
  {
    id: "cobalt-atelier",
    name: "Cobalt Atelier",
    tagline: "Ultramarine studio wash with electric cerulean & indigo",
    darkCanvas: "#0B101B",
    lightCanvas: "#F2F5FB",
    accent: "#5AA2FF",
    accent2: "#9A7CFF",
    darkInkPrimary: "#F4F8FF",
    darkInkSecondary: "#B0C0DC",
    lightInkPrimary: "#101B30",
    lightInkSecondary: "#45587A",
  },
  {
    id: "rosewood-ink",
    name: "Rosewood Ink",
    tagline: "Mahogany lacquer, crimson silk & muted champagne",
    darkCanvas: "#170D11",
    lightCanvas: "#FBF2F5",
    accent: "#FF6B8B",
    accent2: "#E8A67D",
    darkInkPrimary: "#FFF5F7",
    darkInkSecondary: "#D4B2BC",
    lightInkPrimary: "#2B121B",
    lightInkSecondary: "#6D4653",
  },
  {
    id: "sunlit-ochre",
    name: "Sunlit Ochre",
    tagline: "Golden honey, linen parchment & warm bronze",
    darkCanvas: "#16130B",
    lightCanvas: "#FBF7EE",
    accent: "#F2B84B",
    accent2: "#E67E5A",
    darkInkPrimary: "#FFFBF0",
    darkInkSecondary: "#CFC4A8",
    lightInkPrimary: "#261E0D",
    lightInkSecondary: "#695A3A",
  },
] as const;

export function getPaletteById(id?: string | null): CuratedPalette {
  return CURATED_PALETTES.find((p) => p.id === id) ?? CURATED_PALETTES[0];
}

// ---------------------------------------------------------------------------
// Color Math & WCAG AA Contrast Helpers
// ---------------------------------------------------------------------------

interface Rgb {
  r: number;
  g: number;
  b: number;
}

interface Hsl {
  h: number; // 0..360
  s: number; // 0..100
  l: number; // 0..100
}

function clamp(v: number, min: number, max: number): number {
  return Math.min(max, Math.max(min, v));
}

function hexToRgb(hex: string): Rgb {
  const clean = hex.replace(/^#/, "");
  const n = Number.parseInt(clean, 16);
  if (Number.isNaN(n)) return { r: 200, g: 130, b: 255 };
  return {
    r: (n >> 16) & 255,
    g: (n >> 8) & 255,
    b: n & 255,
  };
}

function rgbToHex({ r, g, b }: Rgb): string {
  const toHex = (c: number) => clamp(Math.round(c), 0, 255).toString(16).padStart(2, "0");
  return `#${toHex(r)}${toHex(g)}${toHex(b)}`.toUpperCase();
}

function rgbToTuple({ r, g, b }: Rgb): string {
  return `${clamp(Math.round(r), 0, 255)}, ${clamp(Math.round(g), 0, 255)}, ${clamp(
    Math.round(b),
    0,
    255
  )}`;
}

function rgbToHsl({ r, g, b }: Rgb): Hsl {
  const rn = r / 255;
  const gn = g / 255;
  const bn = b / 255;
  const max = Math.max(rn, gn, bn);
  const min = Math.min(rn, gn, bn);
  const d = max - min;
  let h = 0;
  const l = (max + min) / 2;
  const s = d === 0 ? 0 : d / (1 - Math.abs(2 * l - 1));

  if (d !== 0) {
    if (max === rn) h = ((gn - bn) / d) % 6;
    else if (max === gn) h = (bn - rn) / d + 2;
    else h = (rn - gn) / d + 4;
    h *= 60;
    if (h < 0) h += 360;
  }

  return { h, s: s * 100, l: l * 100 };
}

function hslToRgb({ h, s, l }: Hsl): Rgb {
  const hn = ((h % 360) + 360) % 360;
  const sn = clamp(s, 0, 100) / 100;
  const ln = clamp(l, 0, 100) / 100;

  const c = (1 - Math.abs(2 * ln - 1)) * sn;
  const x = c * (1 - Math.abs(((hn / 60) % 2) - 1));
  const m = ln - c / 2;

  let rp = 0;
  let gp = 0;
  let bp = 0;

  if (hn < 60) [rp, gp, bp] = [c, x, 0];
  else if (hn < 120) [rp, gp, bp] = [x, c, 0];
  else if (hn < 180) [rp, gp, bp] = [0, c, x];
  else if (hn < 240) [rp, gp, bp] = [0, x, c];
  else if (hn < 300) [rp, gp, bp] = [x, 0, c];
  else [rp, gp, bp] = [c, 0, x];

  return {
    r: Math.round((rp + m) * 255),
    g: Math.round((gp + m) * 255),
    b: Math.round((bp + m) * 255),
  };
}

function relativeLuminance({ r, g, b }: Rgb): number {
  const linearize = (v: number) => {
    const s = v / 255;
    return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
  };
  return 0.2126 * linearize(r) + 0.7152 * linearize(g) + 0.0722 * linearize(b);
}

function contrastRatio(a: Rgb, b: Rgb): number {
  const l1 = relativeLuminance(a);
  const l2 = relativeLuminance(b);
  const lighter = Math.max(l1, l2);
  const darker = Math.min(l1, l2);
  return (lighter + 0.05) / (darker + 0.05);
}

/**
 * Ensures an accent color achieves at least WCAG AA (4.5:1) contrast against
 * the target canvas background by gently nudging lightness.
 */
function clampAccentForContrast(hex: string, canvasHex: string, isDark: boolean): string {
  const canvasRgb = hexToRgb(canvasHex);
  const hsl = rgbToHsl(hexToRgb(hex));
  hsl.s = clamp(hsl.s, 42, 88);
  hsl.l = isDark ? clamp(hsl.l, 56, 78) : clamp(hsl.l, 28, 46);

  for (let step = 0; step < 12; step++) {
    const candidate = hslToRgb(hsl);
    if (contrastRatio(candidate, canvasRgb) >= 4.5) {
      return rgbToHex(candidate);
    }
    hsl.l = isDark ? clamp(hsl.l + 3, 50, 88) : clamp(hsl.l - 3, 18, 46);
  }

  return rgbToHex(hslToRgb(hsl));
}

function pickInkForFill(fillHex: string): string {
  const fillRgb = hexToRgb(fillHex);
  const white: Rgb = { r: 255, g: 255, b: 255 };
  const dark: Rgb = { r: 14, g: 14, b: 18 };
  return contrastRatio(fillRgb, white) >= contrastRatio(fillRgb, dark)
    ? "#FFFFFF"
    : "#0E0E12";
}

function derivePaletteFromHue(hue: number): ExtractedPalette {
  const h = ((hue % 360) + 360) % 360;
  const secondaryHue = (h + 38) % 360;
  return {
    hue: h,
    accent: rgbToHex(hslToRgb({ h, s: 76, l: 64 })),
    accent2: rgbToHex(hslToRgb({ h: secondaryHue, s: 72, l: 62 })),
    darkCanvas: rgbToHex(hslToRgb({ h, s: 28, l: 8 })),
    lightCanvas: rgbToHex(hslToRgb({ h, s: 32, l: 96 })),
  };
}

// ---------------------------------------------------------------------------
// Offscreen 24x24 Canvas Artwork Palette Extractor
// ---------------------------------------------------------------------------

export async function extractPaletteFromArtwork(
  artworkDataUrl: string
): Promise<ExtractedPalette | null> {
  if (typeof document === "undefined" || !artworkDataUrl) return null;

  return new Promise((resolve) => {
    const img = new Image();
    img.crossOrigin = "anonymous";

    img.onload = () => {
      try {
        const size = 24;
        const canvas = document.createElement("canvas");
        canvas.width = size;
        canvas.height = size;
        const ctx = canvas.getContext("2d", { willReadFrequently: true });
        if (!ctx) {
          resolve(null);
          return;
        }

        ctx.drawImage(img, 0, 0, size, size);
        const { data } = ctx.getImageData(0, 0, size, size);

        // 18 hue buckets (20° each) weighted by saturation & mid-lightness vibrancy
        const buckets = Array.from({ length: 18 }, () => ({
          weight: 0,
          rSum: 0,
          gSum: 0,
          bSum: 0,
          count: 0,
        }));

        for (let i = 0; i < data.length; i += 4) {
          const a = data[i + 3];
          if (a < 180) continue;
          const r = data[i];
          const g = data[i + 1];
          const b = data[i + 2];
          const hsl = rgbToHsl({ r, g, b });

          // Ignore near-black, near-white, and flat gray pixels
          if (hsl.l < 12 || hsl.l > 90 || hsl.s < 14) continue;

          const bucketIdx = Math.floor(hsl.h / 20) % 18;
          const midLightnessBonus = 1 - Math.abs(hsl.l - 52) / 52;
          const weight = (hsl.s / 100) * (0.45 + 0.55 * midLightnessBonus);

          const bucket = buckets[bucketIdx];
          bucket.weight += weight;
          bucket.rSum += r * weight;
          bucket.gSum += g * weight;
          bucket.bSum += b * weight;
          bucket.count += 1;
        }

        const ranked = buckets
          .map((b, idx) => ({ ...b, idx }))
          .filter((b) => b.weight > 0)
          .sort((a, b) => b.weight - a.weight);

        if (ranked.length === 0) {
          resolve(null);
          return;
        }

        const primaryBucket = ranked[0];
        const primaryRgb: Rgb = {
          r: primaryBucket.rSum / primaryBucket.weight,
          g: primaryBucket.gSum / primaryBucket.weight,
          b: primaryBucket.bSum / primaryBucket.weight,
        };
        const primaryHsl = rgbToHsl(primaryRgb);

        // Pick a harmonious secondary bucket at least 2 buckets (40°) away if available
        const secondaryBucket = ranked.find((b) => {
          const dist = Math.min(
            Math.abs(b.idx - primaryBucket.idx),
            18 - Math.abs(b.idx - primaryBucket.idx)
          );
          return dist >= 2;
        });

        const secondaryRgb: Rgb = secondaryBucket
          ? {
              r: secondaryBucket.rSum / secondaryBucket.weight,
              g: secondaryBucket.gSum / secondaryBucket.weight,
              b: secondaryBucket.bSum / secondaryBucket.weight,
            }
          : hslToRgb({
              h: (primaryHsl.h + 42) % 360,
              s: clamp(primaryHsl.s, 55, 82),
              l: clamp(primaryHsl.l, 52, 68),
            });

        const darkCanvas = rgbToHex(
          hslToRgb({ h: primaryHsl.h, s: clamp(primaryHsl.s * 0.42, 18, 34), l: 8 })
        );
        const lightCanvas = rgbToHex(
          hslToRgb({ h: primaryHsl.h, s: clamp(primaryHsl.s * 0.45, 22, 38), l: 96 })
        );

        const accent = clampAccentForContrast(rgbToHex(primaryRgb), darkCanvas, true);
        const accent2 = clampAccentForContrast(rgbToHex(secondaryRgb), darkCanvas, true);

        resolve({
          accent,
          accent2,
          darkCanvas,
          lightCanvas,
          hue: Math.round(primaryHsl.h),
        });
      } catch {
        resolve(null);
      }
    };

    img.onerror = () => resolve(null);
    img.src = artworkDataUrl;
  });
}

// ---------------------------------------------------------------------------
// DOM Theme Applicator
// ---------------------------------------------------------------------------

function resolveTheme(mode: ThemeMode): "dark" | "light" | "amoled" {
  if (mode === "AMOLED") return "amoled";
  if (mode === "LIGHT") return "light";
  if (mode === "DARK") return "dark";
  if (typeof window !== "undefined" && window.matchMedia) {
    return window.matchMedia("(prefers-color-scheme: light)").matches ? "light" : "dark";
  }
  return "dark";
}

function skinToAttr(skin?: SurfaceSkin): "silk" | "gouache" | "soft-glass" {
  if (skin === "GOUACHE") return "gouache";
  if (skin === "SOFT_GLASS") return "soft-glass";
  return "silk";
}

function fontToAttr(
  font?: TypographyStyle
): "editorial" | "expressive" | "classic" | "humanist" {
  if (font === "EXPRESSIVE") return "expressive";
  if (font === "CLASSIC") return "classic";
  if (font === "HUMANIST") return "humanist";
  return "editorial";
}

function cornerToAttr(corner?: CornerStyle): "soft" | "rounded" | "crisp" {
  if (corner === "ROUNDED") return "rounded";
  if (corner === "CRISP") return "crisp";
  return "soft";
}

function motionToAttr(motion?: MotionLevel): "expressive" | "subtle" | "reduced" {
  if (motion === "SUBTLE") return "subtle";
  if (motion === "REDUCED") return "reduced";
  return "expressive";
}

export function applyChromaticTheme(
  prefs: DesktopPreferences,
  extractedAura?: ExtractedPalette | null
): void {
  if (typeof document === "undefined") return;
  const root = document.documentElement;

  root.classList.add("theme-switching");

  const resolvedTheme = resolveTheme(prefs.themeMode);
  const isLight = resolvedTheme === "light";
  const isAmoled = resolvedTheme === "amoled";

  root.setAttribute("data-theme", resolvedTheme);
  root.setAttribute("data-skin", skinToAttr(prefs.surfaceSkin));
  root.setAttribute("data-font", fontToAttr(prefs.typographyStyle));
  root.setAttribute("data-corners", cornerToAttr(prefs.cornerStyle));
  root.setAttribute("data-motion", motionToAttr(prefs.motionLevel));

  const curated = getPaletteById(prefs.paletteId);
  const useArtwork = Boolean(prefs.artworkAuraEnabled && extractedAura);
  const customDerived =
    !useArtwork && typeof prefs.customHue === "number"
      ? derivePaletteFromHue(prefs.customHue)
      : null;

  const source = useArtwork ? extractedAura! : customDerived ?? curated;

  const bgCanvas = isAmoled
    ? "#000000"
    : isLight
      ? source.lightCanvas
      : source.darkCanvas;

  const accent = clampAccentForContrast(source.accent, bgCanvas, !isLight);
  const accent2 = clampAccentForContrast(source.accent2, bgCanvas, !isLight);
  const accentInk = pickInkForFill(accent);

  const inkPrimary = isAmoled
    ? "#FFFFFF"
    : isLight
      ? curated.lightInkPrimary
      : curated.darkInkPrimary;
  const inkSecondary = isAmoled
    ? "#9CA3AF"
    : isLight
      ? curated.lightInkSecondary
      : curated.darkInkSecondary;

  const chromeGlass = isAmoled
    ? "rgba(10, 10, 14, 0.78)"
    : isLight
      ? "rgba(255, 255, 255, 0.56)"
      : "rgba(24, 24, 32, 0.38)";

  const bevelGlass = isLight
    ? "rgba(255, 255, 255, 0.85)"
    : "rgba(255, 255, 255, 0.22)";

  const washStrength = isAmoled ? "0" : isLight ? "0.22" : "0.34";

  root.style.setProperty("--bg-canvas", bgCanvas);
  root.style.setProperty("--bg-base", bgCanvas);
  root.style.setProperty("--accent", accent);
  root.style.setProperty("--accent-rgb", rgbToTuple(hexToRgb(accent)));
  root.style.setProperty("--accent2", accent2);
  root.style.setProperty("--accent2-rgb", rgbToTuple(hexToRgb(accent2)));
  root.style.setProperty("--accent-ink", accentInk);
  root.style.setProperty("--ink-primary", inkPrimary);
  root.style.setProperty("--ink-secondary", inkSecondary);
  root.style.setProperty("--text-primary", inkPrimary);
  root.style.setProperty("--text-secondary", inkSecondary);
  root.style.setProperty("--chrome-glass", chromeGlass);
  root.style.setProperty("--bevel-glass", bevelGlass);
  root.style.setProperty("--wash-strength", washStrength);

  if (typeof requestAnimationFrame === "function") {
    requestAnimationFrame(() => {
      root.classList.remove("theme-switching");
    });
  } else {
    root.classList.remove("theme-switching");
  }
}
