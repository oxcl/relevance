// APKPure downloads through EFF's apkeep (https://github.com/EFForg/apkeep). APKPure's website
// answers GitHub's runners with a bot challenge; apkeep talks to APKPure's API instead and can
// list and fetch every published version.
import { chmodSync, createReadStream, existsSync, mkdirSync, readdirSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { join } from 'node:path';
import { sortVersionsDesc } from '../shared/logic';
import { download, info, ok, run, WORK } from './util';

const VERSION = '1.1.0';
// builds run on Linux x64; the others are for the agent tools on people's own computers (there is no macOS build)
const BUILDS: Record<string, { asset: string; sha256: string }> = {
  'linux-x64': { asset: 'apkeep-x86_64-unknown-linux-gnu', sha256: 'badd7ad9fa7d2f32abe01eaf33b7ff086361a95bbc000a33bf44b630d4bf2140' },
  'linux-arm64': { asset: 'apkeep-aarch64-unknown-linux-gnu', sha256: '1a2e959842bbca4bc8db455b8132cc6f37534d70f2384409096268d8fc442ae8' },
  'win32-x64': { asset: 'apkeep-x86_64-pc-windows-msvc.exe', sha256: 'fb61e52fa48c321bbbb6d899dd06abf1705e3dbd74f07813bd2784279766ff6f' },
};
let bin: string | null = null;

async function sha256(file: string) {
  const h = createHash('sha256');
  for await (const c of createReadStream(file)) h.update(c as Buffer);
  return h.digest('hex');
}

export async function apkeepBin(): Promise<string> {
  if (bin) return bin;
  // systems that can't run the official build, such as NixOS, bring their own
  if (process.env.RELEVANCE_APKEEP) return (bin = process.env.RELEVANCE_APKEEP);
  const build = BUILDS[`${process.platform}-${process.arch}`];
  if (!build) throw new Error(`APKPure downloads don't work on this computer (${process.platform} ${process.arch}). Ask the user to download the APK in a browser, e.g. from APKPure or APKMirror, and pass its path as file.`);
  const file = join(WORK, 'tools', `apkeep-${VERSION}${process.platform === 'win32' ? '.exe' : ''}`);
  if (!existsSync(file)) {
    info(`Downloading apkeep ${VERSION}`);
    await download(`https://github.com/EFForg/apkeep/releases/download/${VERSION}/${build.asset}`, file);
  }
  const got = await sha256(file);
  if (got !== build.sha256) throw new Error(`apkeep checksum mismatch (${got}); refusing to run it`);
  chmodSync(file, 0o755);
  await run(file, ['--version'], { quiet: true }).catch(() => {
    throw new Error('The official apkeep build does not run on this system (NixOS, for example). Install apkeep with the system package manager and set RELEVANCE_APKEEP to its path.');
  });
  bin = file;
  return file;
}

/** Newest first, without APKPure's alternate uploads such as "21.51.370-SECONDARY", unless there is nothing else. */
export function regularVersions(all: string[]): string[] {
  const regular = all.filter((v) => !/-(SECONDARY|EXTENDED)$/.test(v));
  return sortVersionsDesc(regular.length ? regular : all);
}

const listCache = new Map<string, string[]>();
export async function apkeepVersions(pkg: string): Promise<string[]> {
  if (listCache.has(pkg)) return listCache.get(pkg)!;
  const out = await run(await apkeepBin(), ['-l', '-a', pkg, '-d', 'apk-pure', '-o', 'output_format=json'], { quiet: true });
  const line = out.split('\n').find((l) => l.trim().startsWith('{'));
  const j = line ? JSON.parse(line) : null;
  const app = j?.apps?.[pkg];
  if (!app || app.error) throw new Error(`APKPure has no listing for ${pkg}${app?.error ? ` (${app.error})` : ''}`);
  const versions = regularVersions((app.available_versions || []).map((v: any) => String(v.version)));
  if (!versions.length) throw new Error(`APKPure lists no versions for ${pkg}`);
  listCache.set(pkg, versions);
  return versions;
}

/** Download exactly `version`; returns the path of the .apk or .xapk file. */
export async function apkeepDownload(pkg: string, version: string): Promise<string> {
  const dir = join(WORK, 'apkeep');
  mkdirSync(dir, { recursive: true });
  info(`Downloading ${pkg} ${version} from APKPure with apkeep`);
  await run(await apkeepBin(), ['-a', `${pkg}@${version}`, '-d', 'apk-pure', '-o', 'acknowledge_dangers=true', dir]);
  const file = readdirSync(dir).find((f) => f.startsWith(`${pkg}@${version}.`) && /\.(x?apk)$/i.test(f));
  if (!file) throw new Error(`apkeep did not produce ${pkg} ${version}`);
  ok(`Got ${file}`);
  return join(dir, file);
}
