import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import { CARGO_TOML_PATH, DESKTOP_TAURI_DIR, SRC_TAURI_DIR } from './paths.mjs';

export function fileExists(filePath) {
  try {
    return fs.existsSync(filePath);
  } catch {
    return false;
  }
}

export function readTextFile(filePath) {
  return fs.readFileSync(filePath, 'utf8');
}

export function readJsonFile(filePath) {
  return JSON.parse(fs.readFileSync(filePath, 'utf8'));
}

export function runCommand(cmd, args, options = {}) {
  const res = spawnSync(cmd, args, {
    encoding: 'utf8',
    maxBuffer: 20 * 1024 * 1024,
    ...options,
  });
  return {
    status: res.status ?? 1,
    stdout: res.stdout || '',
    stderr: res.stderr || '',
    error: res.error || null,
  };
}

let cachedCargoTestResult = null;
export function runCargoTestOnce() {
  if (cachedCargoTestResult) return cachedCargoTestResult;
  if (!fileExists(CARGO_TOML_PATH)) {
    cachedCargoTestResult = {
      status: 1,
      stdout: '',
      stderr: `Cargo.toml not found at ${CARGO_TOML_PATH}`,
      error: null,
    };
    return cachedCargoTestResult;
  }
  cachedCargoTestResult = runCommand('cargo', ['test', '--manifest-path', CARGO_TOML_PATH], {
    cwd: SRC_TAURI_DIR,
  });
  return cachedCargoTestResult;
}

let cachedFrontendBuildResult = null;
export function runFrontendBuildOnce() {
  if (cachedFrontendBuildResult) return cachedFrontendBuildResult;
  const pkgPath = `${DESKTOP_TAURI_DIR}/package.json`;
  if (!fileExists(pkgPath)) {
    cachedFrontendBuildResult = {
      status: 1,
      stdout: '',
      stderr: `Frontend package.json not found at ${pkgPath}`,
      error: null,
    };
    return cachedFrontendBuildResult;
  }
  cachedFrontendBuildResult = runCommand('npm', ['run', 'build'], {
    cwd: DESKTOP_TAURI_DIR,
    shell: process.platform === 'win32',
  });
  return cachedFrontendBuildResult;
}
