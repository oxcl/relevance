#!/usr/bin/env node
// Stands in for apkeep (RELEVANCE_APKEEP): APKPure as it was at REPLAY_NOW. Downloads are kept.
import { execFileSync } from 'node:child_process';
import { copyFileSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, renameSync, rmSync } from 'node:fs';
import { join } from 'node:path';
const { REPLAY_NOW, REPLAY_DIR, REPLAY_APKEEP } = process.env;
const a = process.argv.slice(2);
const target = a[a.indexOf('-a') + 1];
if (a.includes('-l')) {
  const dates = JSON.parse(readFileSync(join(REPLAY_DIR, 'apkpure', `${target}.json`), 'utf8')); // version → upload day
  const available_versions = Object.entries(dates).filter(([, d]) => Date.parse(d) <= Date.parse(REPLAY_NOW)).map(([version]) => ({ version }));
  console.log(JSON.stringify({ source: 'APKPure', apps: { [target]: { available_versions } } }));
} else {
  const cache = join(REPLAY_DIR, 'cache', 'apkpure');
  mkdirSync(cache, { recursive: true });
  const find = () => readdirSync(cache).find((f) => f.startsWith(`${target}.`));
  if (!find()) {
    const tmp = mkdtempSync(join(cache, 'part-'));
    execFileSync(REPLAY_APKEEP, [...a.slice(0, -1), tmp], { stdio: 'inherit' });
    for (const f of readdirSync(tmp)) renameSync(join(tmp, f), join(cache, f));
    rmSync(tmp, { recursive: true });
  }
  copyFileSync(join(cache, find()), join(a.at(-1), find()));
}
