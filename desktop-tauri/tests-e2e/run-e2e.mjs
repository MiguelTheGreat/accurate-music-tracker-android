#!/usr/bin/env node
import { spawnSync } from 'node:child_process';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = dirname(fileURLToPath(import.meta.url));

const TIER_FILES = {
  '1': join(__dirname, 'tier1_feature_coverage.test.mjs'),
  '2': join(__dirname, 'tier2_boundary_cases.test.mjs'),
  '3': join(__dirname, 'tier3_cross_feature.test.mjs'),
  '4': join(__dirname, 'tier4_real_world_scenarios.test.mjs'),
};

function parseSelectedTiers(argv) {
  const tiers = [];
  for (let i = 0; i < argv.length; i += 1) {
    const arg = argv[i];
    if (arg.startsWith('--tier=')) {
      const value = arg.slice('--tier='.length).trim();
      for (const part of value.split(',')) {
        if (part) tiers.push(part.trim());
      }
    } else if (arg === '--tier' && i + 1 < argv.length) {
      const value = argv[i + 1].trim();
      i += 1;
      for (const part of value.split(',')) {
        if (part) tiers.push(part.trim());
      }
    } else if (arg === '--help' || arg === '-h') {
      console.log('Usage: node run-e2e.mjs [--tier=1|2|3|4]');
      process.exit(0);
    } else {
      console.error(`Unknown argument: ${arg}`);
      process.exit(2);
    }
  }

  if (tiers.length === 0) {
    return ['1', '2', '3', '4'];
  }

  for (const t of tiers) {
    if (!Object.prototype.hasOwnProperty.call(TIER_FILES, t)) {
      console.error(`Invalid tier "${t}". Expected one of: 1, 2, 3, 4.`);
      process.exit(2);
    }
  }
  return [...new Set(tiers)];
}

const selected = parseSelectedTiers(process.argv.slice(2));
const testFiles = selected.map((t) => TIER_FILES[t]);

console.log(`[collecto-pc-e2e] Running tiers: ${selected.join(', ')}`);

const result = spawnSync(
  process.execPath,
  ['--test', '--test-reporter=spec', ...testFiles],
  {
    cwd: __dirname,
    stdio: 'inherit',
    env: process.env,
  }
);

if (result.error) {
  console.error('[collecto-pc-e2e] Failed to launch node --test:', result.error);
  process.exit(1);
}

process.exit(result.status ?? 1);
