import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = dirname(fileURLToPath(import.meta.url));

export const E2E_DIR = resolve(__dirname, '..');
export const DESKTOP_TAURI_DIR = resolve(E2E_DIR, '..');
export const REPO_ROOT = resolve(DESKTOP_TAURI_DIR, '..');

export const SRC_TAURI_DIR = join(DESKTOP_TAURI_DIR, 'src-tauri');
export const SRC_TAURI_SRC_DIR = join(SRC_TAURI_DIR, 'src');
export const CARGO_TOML_PATH = join(SRC_TAURI_DIR, 'Cargo.toml');
export const TAURI_CONF_PATH = join(SRC_TAURI_DIR, 'tauri.conf.json');
export const ICONS_DIR = join(SRC_TAURI_DIR, 'icons');

export const FRONTEND_PACKAGE_JSON = join(DESKTOP_TAURI_DIR, 'package.json');
export const FRONTEND_SRC_DIR = join(DESKTOP_TAURI_DIR, 'src');
export const FRONTEND_API_TAURI_TS = join(FRONTEND_SRC_DIR, 'api', 'tauri.ts');
export const FRONTEND_LIQUID_GLASS_CSS = join(FRONTEND_SRC_DIR, 'styles', 'liquid-glass.css');

export const RELEASE_WORKFLOW_PATH = join(
  REPO_ROOT,
  '.github',
  'workflows',
  'release-desktop.yml'
);

export const LEGACY_DESKTOP_RESOURCES_DIR = join(
  REPO_ROOT,
  'desktop',
  'src',
  'main',
  'resources'
);

export function srcTauriPath(...segments) {
  return join(SRC_TAURI_SRC_DIR, ...segments);
}

export function frontendSrcPath(...segments) {
  return join(FRONTEND_SRC_DIR, ...segments);
}
