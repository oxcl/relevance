// APKPure through the API of its own app. The website answers GitHub's runners with a bot challenge, the API doesn't.
// A version often exists several times there: for other processors, or signed by another key. The right one is
// picked here; the first one is regularly a 32-bit build, which recent phones refuse to install.
import { createReadStream, mkdirSync, rmSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { join } from 'node:path';
import { apkpureVariants, type Variant } from '../shared/apkpure';
import { download, info, ok, warn, WORK } from './util';

export { apkpureVariants, apkpureVersions, parseListing, regularVersions, type Variant } from '../shared/apkpure';

// ------------------------------------------------------------------ choosing a file

interface Entry {
  name: string;
  /** not compressed, so its inside can be read from where it is */
  stored: boolean;
  size: number;
  at: number;
}

/** What a remote zip holds, read from its end. `base` is where it starts in the file. Null when the server doesn't send parts. */
async function remoteZip(url: string, size: number, base = 0): Promise<Entry[] | null> {
  const part = (from: number, to: number) => remotePart(url, base + from, base + to);
  const from = Math.max(0, size - 66_000);
  const tail = await part(from, size - 1);
  const end = tail ? tail.lastIndexOf(Buffer.from([0x50, 0x4b, 5, 6])) : -1;
  if (!tail || end < 0) return null;
  const length = tail.readUInt32LE(end + 12);
  const start = tail.readUInt32LE(end + 16);
  if (start === 0xffffffff || start + length > size) return null;
  const dir = start >= from ? tail.subarray(start - from) : await part(start, start + length - 1);
  if (!dir) return null;
  const out: Entry[] = [];
  for (let p = 0; p + 46 <= dir.length && dir.readUInt32LE(p) === 0x02014b50; ) {
    const n = dir.readUInt16LE(p + 28);
    out.push({ name: dir.toString('utf8', p + 46, p + 46 + n), stored: dir.readUInt16LE(p + 10) === 0, size: dir.readUInt32LE(p + 24), at: dir.readUInt32LE(p + 42) });
    p += 46 + n + dir.readUInt16LE(p + 30) + dir.readUInt16LE(p + 32);
  }
  return out;
}
async function remotePart(url: string, from: number, to: number) {
  const r = await fetch(url, { headers: { Range: `bytes=${from}-${to}` } });
  if (r.status !== 206) return void (await r.body?.cancel());
  return Buffer.from(await r.arrayBuffer());
}

/** Names in a remote zip. Null when they can't be read. */
export const remoteZipNames = async (url: string, size: number): Promise<string[] | null> => (await remoteZip(url, size))?.map((e) => e.name) ?? null;

/** Processors a file is for, and how many code files it has. In a bundle without a part per processor, its main APK tells. */
async function inspect(v: Variant): Promise<{ abis: string[] | null; dex?: number }> {
  const all = await remoteZip(v.url, v.size);
  if (!all) return { abis: null };
  const told = abisOf(all.map((e) => e.name));
  const main = all.filter((e) => e.name.endsWith('.apk') && e.stored).sort((a, b) => b.size - a.size)[0];
  if (told.length || !main) return { abis: told };
  const head = await remotePart(v.url, main.at, main.at + 29);
  const inner = head && (await remoteZip(v.url, main.size, main.at + 30 + head.readUInt16LE(26) + head.readUInt16LE(28)));
  if (!inner) return { abis: told };
  return { abis: abisOf(inner.map((e) => e.name)), dex: inner.filter((e) => /^classes\d*\.dex$/.test(e.name)).length };
}

/** Processors a file has native code for. Empty when it has none, or doesn't say. */
export function abisOf(names: string[]): string[] {
  const found = names.map((n) => n.match(/^lib\/([^/]+)\//)?.[1] || n.match(/(?:^|[._/])(arm64_v8a|armeabi_v7a|armeabi|x86_64|x86)\.apk$/)?.[1]);
  return [...new Set(found.filter((a): a is string => !!a).map((a) => (a.startsWith('x86') ? a : a.replace('_', '-'))))];
}

/**
 * Best first: the developer's key, then files for 64-bit phones, then the file the patches were made with, then files whose
 * code isn't packed away (Facebook has some, and patches can't reach it there), then files for every phone, then whole APKs.
 */
export function rankVariants(list: (Variant & { abis?: string[] | null; dex?: number })[], usualCert: string, code?: number) {
  const most = Math.max(0, ...list.map((v) => v.dex || 0));
  const score = (v: Variant & { abis?: string[] | null; dex?: number }) => {
    const a = v.abis || [];
    const runs = !a.length || a.includes('arm64-v8a');
    return [v.cert === usualCert, runs, Number(v.versionCode) === code, v.dex === undefined || v.dex * 4 >= most, !a.length || a.includes('armeabi-v7a'), v.type === 'APK'].map(Number);
  };
  return [...list].sort((x, y) => {
    const a = score(x);
    const b = score(y);
    for (let i = 0; i < a.length; i++) if (a[i] !== b[i]) return b[i] - a[i];
    return y.date.localeCompare(x.date);
  });
}

/** The key most versions are signed with. The build still checks the certificate of what it downloads. */
export function usualCert(list: Variant[]): string {
  const n = new Map<string, number>();
  for (const v of list) n.set(v.cert, (n.get(v.cert) || 0) + 1);
  return [...n].sort((a, b) => b[1] - a[1])[0]?.[0] || '';
}

const checked = new Map<string, Promise<(Variant & { abis: string[] | null; dex?: number })[]>>();
/** The files APKPure has for a version, with the processors they run on. */
export function filesOf(pkg: string, version: string) {
  const key = `${pkg}@${version}`;
  let p = checked.get(key);
  if (!p) {
    p = apkpureVariants(pkg).then((l) => Promise.all(l.filter((v) => v.version === version).map(async (v) => ({ ...v, ...(await inspect(v)) }))));
    p.catch(() => checked.delete(key));
    checked.set(key, p);
  }
  return p;
}

/** Can recent phones run this version? They only run 64-bit code. Files that can't be read count as yes. */
export async function runsOn64Bit(pkg: string, version: string): Promise<boolean> {
  const cert = usualCert(await apkpureVariants(pkg));
  const files = await filesOf(pkg, version);
  const own = files.filter((v) => v.cert === cert);
  return (own.length ? own : files).some((v) => !v.abis?.length || v.abis.includes('arm64-v8a'));
}

/** Download exactly `version`; returns the path of the APK or XAPK file. */
export async function apkpureDownload(pkg: string, version: string, code?: number): Promise<string> {
  const listing = await apkpureVariants(pkg);
  const same = await filesOf(pkg, version);
  if (!same.length) throw new Error(`APKPure doesn't offer ${pkg} ${version}`);
  const [best] = rankVariants(same, usualCert(listing), code);
  const kind = best.abis?.length ? best.abis.join(', ') : best.abis ? 'any processor' : 'unknown processor';
  info(`Downloading ${pkg} ${version} from APKPure (${best.type}, ${kind}${same.length > 1 ? `, best of ${same.length} files` : ''})`);
  if (best.abis?.length && !best.abis.includes('arm64-v8a')) warn(`APKPure only has ${version} for ${best.abis.join(', ')}. Recent phones, which are 64-bit only, can't install it.`);
  const dir = join(WORK, 'apkpure');
  mkdirSync(dir, { recursive: true });
  const file = join(dir, `${pkg}@${version}.${best.type.toLowerCase()}`);
  await download(best.url, file);
  const h = createHash('sha1');
  for await (const c of createReadStream(file)) h.update(c as Buffer);
  if (h.digest('hex') !== best.sha1) {
    rmSync(file);
    throw new Error(`The download of ${pkg} ${version} is damaged: its checksum doesn't match APKPure's`);
  }
  ok('The file matches the checksum APKPure lists');
  return file;
}
