// One folder per app being patched: original APK, decompiled sources, Patch.kt and the results.
import { createHash } from 'node:crypto';
import { copyFileSync, existsSync, mkdirSync, readFileSync, readdirSync, renameSync, rmSync, statSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { HOME } from './env';
import { sourceDownload, sourceVersions, zipEntries } from '../engine/build';
import { apkpureDownload } from '../engine/apkpure';
import { parseListPatches } from '../engine/patches';
import { download } from '../engine/util';
import type { AppConfig } from '../shared/types';
import { addExtension, exec, fetchTool, jadx, java, kotlinc, needJava, readJson, writeJson, type Log } from './local';
import { TOOLS } from './tools';
import { guide, scaffold, type PatchTool } from './guide';

export interface Project {
  id: string;
  appId?: string;
  packageName: string;
  version: string;
}
export interface Build {
  tool: PatchTool;
  sourceHash: string;
  patches: string[];
  bundle: string;
  apk: string;
}

const slug = (s: string) => s.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '').slice(0, 60);
const root = () => join(HOME, 'projects');
const hash = (b: Buffer | string) => createHash('sha256').update(b).digest('hex');

export function projects(): string[] {
  return existsSync(root()) ? readdirSync(root()).filter((d) => existsSync(join(root(), d, 'project.json'))) : [];
}
export function project(id: string): Project & { dir: string } {
  const p = /^[a-z0-9-]+$/.test(id) ? readJson<Project>(join(root(), id, 'project.json')) : null;
  if (!p) throw new Error(`No project "${id}". Open one with open_app first. Existing: ${projects().join(', ') || 'none'}`);
  return { ...p, dir: join(root(), id) };
}

export async function openApp(opts: { app?: AppConfig; version?: string; patchedVersion?: () => Promise<string | null>; url?: string; file?: string }, log: Log): Promise<string> {
  await needJava();
  mkdirSync(join(HOME, 'work'), { recursive: true });
  const tmp = join(HOME, 'work', `open-${process.pid}-${Date.now()}`);
  mkdirSync(tmp, { recursive: true });
  try {
    let raw = join(tmp, 'download');
    if (opts.file) copyFileSync(opts.file, raw);
    else if (opts.url) {
      if (!/^https:\/\//.test(opts.url)) throw new Error('Only https:// links are supported');
      await download(opts.url, raw);
    } else if (opts.app) {
      if (opts.app.source.type === 'upload') throw new Error('This app was uploaded by hand. Ask the user for the APK and pass its path as file.');
      const want = opts.version || (await opts.patchedVersion?.()) || null;
      const d = await sourceDownload(opts.app, want).catch(async (e) => {
        const all = await sourceVersions(opts.app!).then((v) => v.versions, () => null);
        if (!want || !all || all.includes(want)) throw e;
        const near = all.filter((v) => v.split('.')[0] === want.split('.')[0]);
        throw new Error(`Version ${want} of ${opts.app!.packageName} is not available there. Pass one of these as version: ${(near.length ? near : all).slice(0, 80).join(', ')}`);
      });
      log(`Downloading ${opts.app.name} ${d.version || ''}\n`);
      if (d.url.startsWith('apkpure:')) {
        const [pkg, ver] = d.url.slice(8).split('@');
        raw = await apkpureDownload(pkg, ver);
      } else await download(d.url, raw);
    } else throw new Error('Pass app, url or file');

    let apk = raw;
    const names = zipEntries(raw);
    if (!names.includes('AndroidManifest.xml')) {
      if (!names.some((n) => /\.apk$/i.test(n))) throw new Error(opts.url ? 'This link is a web page or another file, not an APK. For an app on APKPure, pass its package name as app instead.' : 'This file is not an APK');
      log('Merging split APKs\n');
      apk = join(tmp, 'merged.apk');
      const bundle = join(tmp, 'bundle.xapk');
      renameSync(raw, bundle);
      const r = await java(['-jar', await fetchTool(TOOLS.apkeditor, log), 'm', '-i', bundle, '-o', apk, '-f'], { log });
      if (r.code) throw new Error(`Could not merge the split APKs:\n${r.text.slice(-1500)}`);
    }

    log('Decoding resources and smali\n');
    const out = join(tmp, 'decoded');
    const r = await java(['-jar', await fetchTool(TOOLS.apktool, log), 'd', '-f', '-o', out, apk], { log });
    if (r.code) throw new Error(`apktool could not decode this APK:\n${r.text.slice(-1500)}`);
    const manifest = readFileSync(join(out, 'AndroidManifest.xml'), 'utf8');
    const packageName = manifest.match(/<manifest\b[^>]*\spackage="([^"]+)"/)?.[1] || '';
    const version = readFileSync(join(out, 'apktool.yml'), 'utf8').match(/versionName:\s*['"]?([^'"\n]+)/)?.[1]?.trim() || '0';
    if (!packageName) throw new Error('Could not read the package name');

    log('Decompiling to Java (large apps take a few minutes)\n');
    await jadx(apk, join(tmp, 'java'), log);

    // a newer version of the same app replaces the sources; the patch source is kept
    const id = slug(opts.app?.id || packageName);
    const dir = join(root(), id);
    mkdirSync(join(dir, 'patch'), { recursive: true });
    for (const d of ['java', 'decoded', 'build']) rmSync(join(dir, d), { recursive: true, force: true });
    copyFileSync(apk, join(dir, 'original.apk'));
    renameSync(out, join(dir, 'decoded'));
    renameSync(join(tmp, 'java'), join(dir, 'java'));
    writeJson(join(dir, 'project.json'), { id, appId: opts.app?.id === opts.app?.packageName ? undefined : opts.app?.id, packageName, version } satisfies Project);
    return describe(id);
  } finally {
    rmSync(tmp, { recursive: true, force: true });
  }
}

export function describe(id: string): string {
  const p = project(id);
  const b = readJson<Build>(join(p.dir, 'build', 'build.json'));
  return [
    `Project ${p.id}: ${p.packageName} ${p.version}`,
    `Folder: ${p.dir}`,
    `  java/          decompiled Java, easiest to read`,
    `  decoded/       AndroidManifest.xml, res/ and smali*/ (exact names and registers)`,
    `  patch/Patch.kt ${existsSync(join(p.dir, 'patch', 'Patch.kt')) ? 'your patch' : 'not created yet: call new_patch'}`,
    `  build/         ${b ? `last successful build: ${b.patches.join(', ')} → ${b.apk}` : 'nothing built yet'}`,
  ].join('\n');
}

export async function search(id: string, pattern: string, where = 'java', max = 60): Promise<string> {
  const { dir } = project(id);
  const base = join(dir, { java: 'java', smali: 'decoded', resources: 'decoded/res' }[where] || 'java');
  const only = where === 'smali' ? /\.smali$/ : /./;
  const re = new RegExp(pattern);
  const hits: string[] = [];
  const stop = Date.now() + 40_000;
  let cut = '';
  const walk = (d: string) => {
    for (const e of readdirSync(d, { withFileTypes: true })) {
      if (cut) return;
      const f = join(d, e.name);
      if (e.isDirectory()) walk(f);
      else if (only.test(e.name) && statSync(f).size < 4_000_000) {
        if (Date.now() > stop) return void (cut = 'Stopped after 40 s; search the folder with your own tools for complete results.');
        const s = readFileSync(f, 'utf8');
        if (s.includes('\0')) continue;
        const lines = s.split('\n');
        for (let i = 0; i < lines.length; i++) {
          if (!re.test(lines[i])) continue;
          hits.push(`${f.slice(dir.length + 1)}:${i + 1}: ${lines[i].trim().slice(0, 220)}`);
          if (hits.length >= max) return void (cut = `Stopped at ${max} matches; narrow the pattern.`);
        }
      }
    }
  };
  walk(base);
  return [hits.join('\n') || 'No matches.', cut].filter(Boolean).join('\n\n');
}

export function newPatch(id: string, tool: PatchTool, name: string, description: string): string {
  const p = project(id);
  const file = join(p.dir, 'patch', 'Patch.kt');
  if (existsSync(file)) copyFileSync(file, join(p.dir, 'patch', `Patch-${Date.now()}.kt.bak`));
  writeFileSync(file, scaffold(tool, name, description, p.packageName, p.version));
  writeJson(join(p.dir, 'patch', 'patch.json'), { tool });
  return `Created ${file}\n\n${guide(tool)}`;
}

export function patchTool(id: string): PatchTool {
  const t = readJson<{ tool: PatchTool }>(join(project(id).dir, 'patch', 'patch.json'))?.tool;
  if (!t) throw new Error('No patch in this project yet. Call new_patch first.');
  return t;
}

/** Patch.kt and the Java files of patch/extension, by path. */
export function patchSources(dir: string): Record<string, string> {
  const java = existsSync(join(dir, 'extension')) ? readdirSync(join(dir, 'extension'), { recursive: true }).map((f) => `extension/${String(f).replace(/\\/g, '/')}`).filter((f) => f.endsWith('.java')) : [];
  return Object.fromEntries(['Patch.kt', ...java.sort()].map((f) => [f, readFileSync(join(dir, f), 'utf8')]));
}
export const sourceHash = (dir: string) => hash(JSON.stringify(patchSources(dir)));

/** Compile a patch folder to a bundle. */
export async function compileBundle(dir: string, out: string, tool: PatchTool, log: Log): Promise<string> {
  const cli = await fetchTool(TOOLS[tool], log);
  log('Compiling Patch.kt\n');
  await kotlinc(join(dir, 'Patch.kt'), [cli], join(out, 'patch.jar'), log);
  const bundle = join(out, tool === 'morphe' ? 'patch.mpp' : 'patch.rvp');
  renameSync(join(out, 'patch.jar'), bundle);
  const java = Object.keys(patchSources(dir)).filter((f) => f.endsWith('.java'));
  if (java.length) {
    log(`Compiling ${java.length} Java files\n`);
    const tmp = join(out, 'extension');
    await addExtension(java.map((f) => join(dir, f)), bundle, tmp, log);
    rmSync(tmp, { recursive: true, force: true });
  }
  return bundle;
}

export async function buildPatch(id: string, options: Record<string, string>, log: Log): Promise<string> {
  await needJava();
  const p = project(id);
  const tool = patchTool(id);
  const src = join(p.dir, 'patch');
  const out = join(p.dir, 'build');
  rmSync(out, { recursive: true, force: true });
  mkdirSync(out, { recursive: true });
  const cli = await fetchTool(TOOLS[tool], log);
  const built = sourceHash(src);
  const bundle = await compileBundle(src, out, tool, log);

  const list = await java(tool === 'morphe' ? ['-jar', cli, 'list-patches', '--patches', bundle] : ['-jar', cli, 'list-patches', '-p', bundle, '-b'], { cwd: out });
  const names = parseListPatches(list.text).map((x) => x.name);
  if (!names.length) throw new Error(`No patches found in the bundle. They must be public top-level values with a name.\n${list.text.slice(-1500)}`);

  log(`Applying ${names.join(', ')}\n`);
  const apk = join(out, 'patched.apk');
  const args = ['-jar', cli, 'patch', '-p', bundle, ...(tool === 'revanced' ? ['-b'] : []), '--exclusive'];
  for (const n of names) args.push('-e', n);
  for (const [k, v] of Object.entries(options)) args.push(`-O${k}=${v}`);
  // one key per machine, so new builds install over older ones (Morphe keeps its own next to its jar)
  if (tool === 'revanced') args.push('--keystore', join(HOME, 'debug-revanced.keystore'));
  args.push('-o', apk, '-t', join(out, 'tmp'), join(p.dir, 'original.apk'));
  const r = await java(args, { log, cwd: out });
  rmSync(join(out, 'tmp'), { recursive: true, force: true });
  const failed = /^(?:SEVERE|ERROR):|\bfailed:|Exception\b/m.test(r.text);
  if (r.code || !existsSync(apk) || failed) {
    rmSync(apk, { force: true });
    throw new Error(`The patch compiled but could not be applied:\n${r.text.slice(-5000)}`);
  }
  writeJson(join(out, 'build.json'), { tool, sourceHash: built, patches: names, bundle, apk } satisfies Build);
  return `Built and applied: ${names.join(', ')}\nPatched APK: ${apk} (${(statSync(apk).size / 1048576).toFixed(1)} MB)\nBundle: ${bundle}\n\nNext: check it with inspect_build, and with the device tool if a device is connected. It is signed with a local test key.\n\n${r.text.slice(-1500)}`;
}

/** Decode the patched APK next to the original, for checks that need no device. */
export async function inspectBuild(id: string, log: Log): Promise<string> {
  const p = project(id);
  const b = readJson<Build>(join(p.dir, 'build', 'build.json'));
  if (!b) throw new Error('Nothing built yet. Call build_patch first.');
  const out = join(p.dir, 'build', 'decoded');
  const r = await java(['-jar', await fetchTool(TOOLS.apktool, log), 'd', '-f', '-o', out, b.apk], { log });
  if (r.code) throw new Error(`The patched APK can't be decoded, so it is probably broken:\n${r.text.slice(-1500)}`);
  // the patcher may move changed classes to another dex file, so compare by class path
  const files = (root: string) => {
    const m = new Map<string, string>();
    for (const f of readdirSync(root, { recursive: true }).map((x) => String(x).replace(/\\/g, '/')))
      if (/\.(smali|xml)$/.test(f) && statSync(join(root, f)).isFile()) m.set(f.replace(/^smali[^/]*\//, 'smali/'), join(root, f));
    return m;
  };
  // line numbers, blank lines and spelled-out default values carry no behaviour
  const norm = (f: string) => readFileSync(f, 'utf8').split('\n').map((l) => l.trim().replace(/^(\.field .*?) = (?:false|null|0x0[LSTst]?|0\.0f?|'\\u0000')$/, '$1')).filter((l) => l && !/^\.(line|source)\b/.test(l)).join('\n');
  const before = files(join(p.dir, 'decoded'));
  const after = files(out);
  const changed: string[] = [];
  for (const [k, f] of after) {
    const o = before.get(k);
    if (!o) changed.push(`added    ${f.slice(p.dir.length + 1)}`);
    else if (!/\.xml$/.test(k) || k.startsWith('res/values/') || k === 'AndroidManifest.xml') if (norm(o) !== norm(f)) changed.push(`changed  ${f.slice(p.dir.length + 1)}  (was ${o.slice(p.dir.length + 1)})`);
  }
  for (const k of before.keys()) if (k.endsWith('.smali') && !after.has(k)) changed.push(`removed  ${k}`);
  return `Decoded to ${out}\n\n${changed.length} files differ from the original:\n${changed.slice(0, 80).join('\n')}${changed.length > 80 ? '\n…' : ''}`;
}

/** The last build, only if it still matches the sources. */
export function verifiedBuild(id: string) {
  const p = project(id);
  const b = readJson<Build>(join(p.dir, 'build', 'build.json'));
  if (!b) throw new Error('Nothing to publish: build_patch has to succeed first.');
  if (sourceHash(join(p.dir, 'patch')) !== b.sourceHash) throw new Error('The patch changed after the last build. Run build_patch again.');
  const bundle = readFileSync(b.bundle);
  return { project: p, build: b, sources: patchSources(join(p.dir, 'patch')), bundle, bundleHash: hash(bundle) };
}
export { slug, exec };
