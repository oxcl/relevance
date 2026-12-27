// APKPure through the API of its own app. The website answers GitHub's runners with a bot challenge, the API doesn't.
// A version often exists several times there: for other processors, or signed by another key. The right one is
// picked here; the first one is regularly a 32-bit build, which recent phones refuse to install.
import { createReadStream, mkdirSync, rmSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { join } from 'node:path';
import { sortVersionsDesc } from '../shared/logic';
import { download, info, ok, warn, WORK } from './util';

export interface Variant {
  version: string;
  versionCode: string;
  /** SHA-1 of the signing certificate */
  cert: string;
  type: string;
  url: string;
  size: number;
  /** SHA-1 of the file */
  sha1: string;
  date: string;
}

// ------------------------------------------------------------------ the listing (protocol buffers without a schema)

type Fields = Map<number, (Uint8Array | number)[]>;
function decode(b: Uint8Array): Fields {
  const out: Fields = new Map();
  let i = 0;
  const varint = () => {
    let r = 0;
    for (let s = 0; ; s += 7) {
      if (i >= b.length) throw new Error('truncated');
      const x = b[i++];
      r += (x & 127) * 2 ** s;
      if (x < 128) return r;
    }
  };
  while (i < b.length) {
    const tag = varint();
    const kind = tag & 7;
    let v: Uint8Array | number;
    if (kind === 0) v = varint();
    else {
      const n = kind === 2 ? varint() : kind === 1 ? 8 : kind === 5 ? 4 : NaN;
      if (!(i + n <= b.length)) throw new Error('truncated');
      v = b.subarray(i, i + n);
      i += n;
    }
    const f = Math.floor(tag / 8);
    out.set(f, [...(out.get(f) || []), v]);
  }
  return out;
}
const all = (m: Fields | null, f: number) => (m?.get(f) || []).filter((v): v is Uint8Array => typeof v !== 'number');
const sub = (m: Fields | null, f: number) => (all(m, f)[0] ? decode(all(m, f)[0]) : null);
const text = (m: Fields | null, f: number) => (all(m, f)[0] ? new TextDecoder().decode(all(m, f)[0]) : '');

export function parseListing(bytes: Uint8Array, pkg: string): Variant[] {
  const out: Variant[] = [];
  for (const raw of all(sub(sub(decode(bytes), 1), 7), 2)) {
    const entry = decode(raw);
    if (text(entry, 1) !== 'version_list') continue;
    const app = sub(sub(entry, 3), 2);
    const file = sub(app, 24);
    const v: Variant = {
      version: text(app, 6),
      versionCode: text(app, 5),
      cert: text(app, 7).toLowerCase(),
      type: text(file, 8),
      url: text(file, 9),
      size: Number(file?.get(4)?.[0] || 0),
      sha1: text(file, 3).toLowerCase(),
      date: text(app, 36),
    };
    if (text(app, 4) === pkg && v.version && /^https:\/\//.test(v.url) && /^[0-9a-f]{40}$/.test(v.sha1)) out.push(v);
  }
  return out;
}

const cache = new Map<string, Promise<Variant[]>>();
export function apkpureVariants(pkg: string): Promise<Variant[]> {
  let p = cache.get(pkg);
  if (!p) {
    p = fetchVariants(pkg);
    p.catch(() => cache.delete(pkg));
    cache.set(pkg, p);
  }
  return p;
}
async function fetchVariants(pkg: string): Promise<Variant[]> {
  const url = `https://api.pureapk.com/m/v3/cms/app_version?hl=en-US&package_name=${encodeURIComponent(pkg)}`;
  // describes a current phone; versions that it couldn't run are left out of the answer
  const headers = { 'x-cv': '3172501', 'x-sv': '36', 'x-abis': 'arm64-v8a,armeabi-v7a,armeabi,x86,x86_64', 'x-gp': '1' };
  for (let i = 0; ; i++) {
    const r = await fetch(url, { headers });
    if (r.ok) {
      const list = parseListing(new Uint8Array(await r.arrayBuffer()), pkg);
      if (!list.length) throw new Error(`APKPure lists no versions for ${pkg}`);
      return list;
    }
    if (i >= 2 || (r.status < 500 && r.status !== 429)) throw new Error(`APKPure's version list for ${pkg} responded ${r.status}`);
    await new Promise((res) => setTimeout(res, 5000 * (i + 1)));
  }
}

/** Newest first, without APKPure's alternate uploads such as "21.51.370-SECONDARY", unless there is nothing else. */
export function regularVersions(list: string[]): string[] {
  const regular = list.filter((v) => !/-(SECONDARY|EXTENDED)$/.test(v));
  return sortVersionsDesc(regular.length ? regular : list);
}
export const apkpureVersions = async (pkg: string) => regularVersions((await apkpureVariants(pkg)).map((v) => v.version));

// ------------------------------------------------------------------ choosing a file

/** Names in a remote zip, read from its end. Null when the server doesn't send parts of files. */
export async function remoteZipNames(url: string, size: number): Promise<string[] | null> {
  const part = async (from: number, to: number) => {
    const r = await fetch(url, { headers: { Range: `bytes=${from}-${to}` } });
    if (r.status !== 206) return void (await r.body?.cancel());
    return Buffer.from(await r.arrayBuffer());
  };
  const from = Math.max(0, size - 66_000);
  const tail = await part(from, size - 1);
  const end = tail ? tail.lastIndexOf(Buffer.from([0x50, 0x4b, 5, 6])) : -1;
  if (!tail || end < 0) return null;
  const length = tail.readUInt32LE(end + 12);
  const start = tail.readUInt32LE(end + 16);
  if (start === 0xffffffff || start + length > size) return null;
  const dir = start >= from ? tail.subarray(start - from) : await part(start, start + length - 1);
  if (!dir) return null;
  const names: string[] = [];
  for (let p = 0; p + 46 <= dir.length && dir.readUInt32LE(p) === 0x02014b50; ) {
    const n = dir.readUInt16LE(p + 28);
    names.push(dir.toString('utf8', p + 46, p + 46 + n));
    p += 46 + n + dir.readUInt16LE(p + 30) + dir.readUInt16LE(p + 32);
  }
  return names;
}

/** Processors a file has native code for. Empty when it has none, or doesn't say. */
export function abisOf(names: string[]): string[] {
  const found = names.map((n) => n.match(/^lib\/([^/]+)\//)?.[1] || n.match(/(?:^|[._/])(arm64_v8a|armeabi_v7a|armeabi|x86_64|x86)\.apk$/)?.[1]);
  return [...new Set(found.filter((a): a is string => !!a).map((a) => (a.startsWith('x86') ? a : a.replace('_', '-'))))];
}

/** Best first: the developer's key, then files for 64-bit phones, then files for every phone, then whole APKs. */
export function rankVariants(list: (Variant & { abis?: string[] | null })[], usualCert: string) {
  const score = (v: Variant & { abis?: string[] | null }) => {
    const a = v.abis || [];
    const runs = !a.length || a.includes('arm64-v8a');
    return [v.cert === usualCert, runs, !a.length || a.includes('armeabi-v7a'), v.type === 'APK'].map(Number);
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

const checked = new Map<string, Promise<(Variant & { abis: string[] | null })[]>>();
/** The files APKPure has for a version, with the processors they run on. */
export function filesOf(pkg: string, version: string) {
  const key = `${pkg}@${version}`;
  let p = checked.get(key);
  if (!p) {
    p = apkpureVariants(pkg).then((l) => Promise.all(l.filter((v) => v.version === version).map(async (v) => ({ ...v, abis: await remoteZipNames(v.url, v.size).then((n) => n && abisOf(n)) }))));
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
export async function apkpureDownload(pkg: string, version: string): Promise<string> {
  const listing = await apkpureVariants(pkg);
  const same = await filesOf(pkg, version);
  if (!same.length) throw new Error(`APKPure doesn't offer ${pkg} ${version}`);
  const [best] = rankVariants(same, usualCert(listing));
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
