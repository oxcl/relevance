// Replays months of automatic updates with the real engine: every day the update check runs with only what existed
// on that day, and whatever it queues is built, published and installed over the previous build on an emulator.
// Usage: bun scripts/time-travel/run.ts <dir> <config.json> <from YYYY-MM-DD> <to YYYY-MM-DD>
// Needs ANDROID_HOME and a GitHub token (gh); DEVICE=<serial> turns on the install and start test.
import { spawnSync } from 'node:child_process';
import { appendFileSync, copyFileSync, cpSync, existsSync, mkdirSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { generateKeystore } from '../../app/src/lib/keystore';
import { fromPatchesList } from '../../shared/patchlist';
import { findPatch } from '../../shared/logic';

const [dirArg, configPath, from, to] = process.argv.slice(2);
const DIR = resolve(dirArg);
const REPO_DIR = join(DIR, 'repo');
const REPO = 'replay/store';
const HOUR = 9; // the daily check
const REVIEW_AFTER = 3; // days until the simulated owner reviews a changed patch selection
const device = process.env.DEVICE || '';
const here = import.meta.dir;
const token = spawnSync('gh', ['auth', 'token'], { encoding: 'utf8' }).stdout.trim();
const read = (f: string, d?: any) => (existsSync(f) ? JSON.parse(readFileSync(f, 'utf8')) : d);
const save = (f: string, v: unknown) => writeFileSync(f, JSON.stringify(v, null, 2) + '\n');
const event = (e: object) => {
  appendFileSync(join(DIR, 'timeline.jsonl'), JSON.stringify(e) + '\n');
  console.log(JSON.stringify(e));
};

// ------------------------------------------------------------------ set up

/** The Morphe patch list of every release, and the current ReVanced list (its bundle is older than the replay). */
async function indexes() {
  const dir = join(DIR, 'index');
  if (existsSync(join(dir, 'morphe'))) return;
  mkdirSync(join(dir, 'revanced'), { recursive: true });
  const gh = async (p: string) => (await fetch(`https://api.github.com${p}`, { headers: { Authorization: `Bearer ${token}` } })).json() as Promise<any>;
  const tmp = join(dir, 'morphe.part');
  mkdirSync(tmp, { recursive: true });
  for (let page = 1; page <= 9; page++) {
    const rels = await gh(`/repos/MorpheApp/morphe-patches/releases?per_page=100&page=${page}`);
    for (const r of rels.filter((x: any) => !x.prerelease && !x.draft && Date.parse(x.published_at) > Date.parse(from) - 60 * 864e5)) {
      const list = await fetch(`https://raw.githubusercontent.com/MorpheApp/morphe-patches/${r.tag_name}/patches-list.json`);
      if (!list.ok) continue;
      const version = r.tag_name.replace(/^v/, '');
      const bundleUrl = r.assets.find((a: any) => a.name.endsWith('.mpp'))?.browser_download_url;
      save(join(tmp, `${Date.parse(r.published_at)}_${version}.json`), { tool: 'morphe', sourceId: 'morphe', name: 'Morphe', version, fetchedAt: r.published_at, bundleUrl, patches: fromPatchesList(await list.json()) });
    }
    if (rels.length < 100) break;
  }
  const rv: any = await (await fetch('https://raw.githubusercontent.com/oxcl/relevance/index/revanced.json')).json();
  const api: any = await (await fetch('https://api.revanced.app/v5/patches')).json();
  save(join(dir, 'revanced', `${Date.parse(api.created_at)}_${rv.version}.json`), rv);
  cpSync(tmp, join(dir, 'morphe'), { recursive: true });
  rmSync(tmp, { recursive: true });
}

async function setUp() {
  await indexes();
  if (!existsSync(join(DIR, 'key.json'))) {
    const k = await generateKeystore('replay');
    save(join(DIR, 'key.json'), { p12: Buffer.from(k.p12).toString('base64'), password: k.password });
  }
  mkdirSync(join(REPO_DIR, '.relevance'), { recursive: true });
  if (!existsSync(join(REPO_DIR, 'relevance.json'))) {
    const cfg = read(configPath);
    // the owner picks the recommended patches of that day
    for (const app of cfg.apps.filter((a: any) => a.patches === 'recommended')) {
      const dir = join(DIR, 'index', app.patchSourceId);
      const file = readdirSync(dir).filter((n) => Number(n.split('_')[0]) <= Date.parse(from)).sort().at(-1)!;
      const idx = read(join(dir, file));
      app.patches = idx.patches.filter((p: any) => p.default && p.name !== 'Custom branding' && p.packages?.some((c: any) => c.packageName === app.packageName)).map((p: any) => ({ name: p.name }));
    }
    save(join(REPO_DIR, 'relevance.json'), cfg);
    for (const c of cfg.apps.flatMap((a: any) => a.customPatches)) {
      const p = c.url.split('/HEAD/')[1];
      mkdirSync(join(REPO_DIR, p, '..'), { recursive: true });
      copyFileSync(c.file, join(REPO_DIR, p));
      delete c.file;
    }
    save(join(REPO_DIR, 'relevance.json'), cfg);
  }
  copyFileSync(join(here, '../../app/src/generated/engine.mjs'), join(REPO_DIR, '.relevance/engine.mjs'));
}

// ------------------------------------------------------------------ one workflow step

let run = read(join(DIR, 'progress.json'), {}).run || 1000;
const key = () => read(join(DIR, 'key.json'));
function engine(at: number, args: string[], extra: Record<string, string> = {}) {
  const k = key();
  const r = spawnSync('node', ['--import', join(here, 'shim.mjs'), '.relevance/engine.mjs', ...args], {
    cwd: REPO_DIR,
    encoding: 'utf8',
    maxBuffer: 1 << 28,
    env: {
      JAVA_TOOL_OPTIONS: process.env.JAVA_TOOL_OPTIONS || '', PATH: process.env.PATH, HOME: process.env.HOME, LANG: 'C.UTF-8', ANDROID_HOME: process.env.ANDROID_HOME,
      GITHUB_REPOSITORY: REPO, GITHUB_REF_NAME: 'main', GITHUB_RUN_ID: String(run), GITHUB_TOKEN: 'replay',
      RELEVANCE_KEYSTORE: k.p12, RELEVANCE_KEYSTORE_PASSWORD: k.password,
      REPLAY_NOW: new Date(at).toISOString(), REPLAY_DIR: DIR, REPLAY_GITHUB_TOKEN: token, ...extra,
    } as any,
  });
  appendFileSync(join(DIR, 'logs', `${new Date(at).toISOString().slice(0, 10)}-${run}.log`), `\n##### ${args.join(' ')} → ${r.status}\n${r.stdout}${r.stderr}`);
  return { ok: r.status === 0, out: r.stdout + r.stderr };
}
const stateOf = (id: string) => read(join(REPO_DIR, '.relevance/state', `${id}.json`), {});

/** The steps of relevance-build.yml, with its conditions. */
function build(at: number, id: string, trigger: string) {
  run++;
  const work = join(REPO_DIR, 'work');
  rmSync(work, { recursive: true, force: true });
  const outputs = join(DIR, 'outputs');
  rmSync(outputs, { force: true });
  const o = (k: string) => existsSync(outputs) && new RegExp(`^${k}=true$`, 'm').test(readFileSync(outputs, 'utf8'));
  const steps: [string, () => boolean][] = [
    ['plan', () => true],
    ['fetch', () => !o('skip')],
    ['patch', () => !o('skip') && o('patch')],
    ['customize', () => !o('skip') && o('customize')],
    ['sign', () => !o('skip') && o('rebuild')],
    ['publish', () => !o('skip')],
    ['skipped', () => o('skip')],
  ];
  for (const [step, when] of steps) {
    if (!when()) continue;
    const r = engine(at, [step, '--app', id, ...(step === 'plan' ? ['--force', 'false', '--trigger', trigger] : [])], { GITHUB_OUTPUT: outputs });
    if (r.ok) continue;
    engine(at, ['fail', '--app', id, '--status', 'failure']);
    return { ok: false, step, error: read(join(work, 'error.json'), {}).message, tail: r.out.split('\n').filter((l) => /SEVERE|ERROR|Exception|failed|✗/.test(l)).slice(0, 6) };
  }
  return { ok: true, skipped: o('skip') };
}

// ------------------------------------------------------------------ the phone

const adb = (...a: string[]) => {
  const r = spawnSync(join(process.env.ANDROID_HOME!, 'platform-tools/adb'), ['-s', device, ...a], { encoding: 'utf8', timeout: 600_000, maxBuffer: 1 << 26 });
  return (r.stdout || '') + (r.stderr || '');
};
const wait = (s: number) => new Promise((r) => setTimeout(r, s * 1000));
async function phone(day: string, id: string, apk: string, pkg: string) {
  const before = adb('shell', 'dumpsys', 'package', pkg).match(/versionName=(\S+)/)?.[1];
  const out = adb('install', '-r', '-g', apk);
  const installed = /^Success/m.test(out);
  const install = installed ? 'ok' : (out.match(/INSTALL_\w+[^\]\n]*/)?.[0] || out.trim().slice(-200));
  if (!installed && !before) return { install, starts: false };
  adb('shell', 'am', 'force-stop', pkg);
  adb('shell', 'input', 'keyevent', 'HOME');
  adb('logcat', '-b', 'crash', '-c');
  adb('shell', 'monkey', '-p', pkg, '-c', 'android.intent.category.LAUNCHER', '1');
  await wait(25);
  const alive = /\d/.test(adb('shell', 'pidof', pkg));
  const crash = adb('logcat', '-d', '-b', 'crash').split('\n').filter((l) => /FATAL|Process:|Exception|Error/.test(l)).slice(0, 4);
  const crashed = crash.some((l) => l.includes(pkg));
  mkdirSync(join(DIR, 'screens'), { recursive: true });
  const shot = spawnSync(join(process.env.ANDROID_HOME!, 'platform-tools/adb'), ['-s', device, 'exec-out', 'screencap', '-p'], { maxBuffer: 1 << 26 });
  writeFileSync(join(DIR, 'screens', `${day}-${id}.png`), shot.stdout);
  adb('shell', 'am', 'force-stop', pkg);
  return { install, was: before, starts: alive && !crashed, ...(crashed ? { crash } : {}) };
}

// ------------------------------------------------------------------ the days

await setUp();
mkdirSync(join(DIR, 'logs'), { recursive: true });
const progress = read(join(DIR, 'progress.json'), { next: from, review: {} });
for (let day = progress.next; day <= to; ) {
  const at = Date.parse(`${day}T${String(HOUR).padStart(2, '0')}:00:00Z`);
  const cfgFile = join(REPO_DIR, 'relevance.json');
  const cfg = read(cfgFile);

  // the owner reviews an app whose patches were renamed or removed
  for (const app of cfg.apps) {
    const st = stateOf(app.id);
    if (st.attention?.kind !== 'selection-changed') continue;
    progress.review[app.id] ||= day;
    if ((at - Date.parse(progress.review[app.id])) / 864e5 < REVIEW_AFTER) continue;
    const dir = join(DIR, 'index', app.patchSourceId);
    const idx = read(join(dir, readdirSync(dir).filter((n) => Number(n.split('_')[0]) <= at).sort().at(-1)!));
    const gone = app.patches.filter((p: any) => !findPatch(idx, p.name, app.packageName)).map((p: any) => p.name);
    app.patches = app.patches.filter((p: any) => !gone.includes(p.name));
    save(cfgFile, cfg);
    delete progress.review[app.id];
    event({ day, app: app.id, kind: 'owner-reviewed', removed: gone });
  }

  run++;
  const before = Object.fromEntries(cfg.apps.map((a: any) => [a.id, stateOf(a.id)]));
  const check = engine(at, ['check', '--app', '']);
  const gh = read(join(DIR, 'github.json'), { dispatches: [] });
  const queue = gh.dispatches;
  gh.dispatches = [];
  save(join(DIR, 'github.json'), gh);
  const warnings = check.out.split('\n').filter((l) => l.startsWith('::warning::')).map((l) => l.slice(11));
  if (!check.ok) event({ day, kind: 'check-crashed', warnings });
  for (const a of cfg.apps) {
    const now = stateOf(a.id);
    const was = before[a.id];
    if (now.notice !== was.notice) event({ day, app: a.id, kind: now.attention ? 'told-owner' : 'cleared', why: now.attention?.kind, message: now.attention?.message });
    if (now.checkFailingSince && !was.checkFailingSince) event({ day, app: a.id, kind: 'check-failed', warnings });
  }

  for (const { app: id, trigger } of queue) {
    const t = Date.now();
    const b = build(at, id, trigger);
    const st = stateOf(id);
    const old = before[id].current;
    const cur = st.current;
    const e: any = { day, app: id, kind: 'build', ok: b.ok, minutes: +((Date.now() - t) / 6e4).toFixed(1), from: old && `${old.version} (${old.versionCode})`, bundleWas: before[id].patchVersion };
    if (!b.ok) Object.assign(e, { step: b.step, error: b.error, tail: b.tail, status: st.status, attention: st.attention?.kind });
    else if (b.skipped) e.skipped = true;
    else {
      Object.assign(e, { to: `${cur.version} (${cur.versionCode})`, bundle: st.patchVersion, rises: old ? cur.versionCode > old.versionCode : undefined });
      const cli = readdirSync(join(REPO_DIR, 'work/tools')).filter((n) => /morphe|revanced/.test(n));
      e.cli = cli.join(' ');
      if (device) e.phone = await phone(day, id, join(DIR, 'published', cur.tag, cur.apk), cur.apk.split('_' + cur.versionCode)[0]);
      // keep the newest builds only
      const keep = new Set(cfg.apps.map((a: any) => stateOf(a.id).current?.tag));
      for (const d of readdirSync(join(DIR, 'published'))) if (!keep.has(d)) rmSync(join(DIR, 'published', d), { recursive: true });
    }
    event(e);
  }
  day = new Date(at + 864e5).toISOString().slice(0, 10);
  save(join(DIR, 'progress.json'), { ...progress, next: day, run });
}
console.log('done');
process.exit(0);
