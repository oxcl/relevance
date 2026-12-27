// APKPure through the API of its own app. The website answers servers with a bot challenge, the API doesn't.
// Used by the build engine, and by the Worker when it can't read the website.
import { sortVersionsDesc } from './logic';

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
  name: string;
  description: string;
  icon: string;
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
      name: text(app, 1),
      description: text(app, 10),
      icon: text(sub(sub(app, 27), 1), 1),
    };
    if (text(app, 4) === pkg && v.version && /^https:\/\//.test(v.url) && /^[0-9a-f]{40}$/.test(v.sha1)) out.push(v);
  }
  return out;
}

const cache = new Map<string, Promise<Variant[]>>();
type Fetch = (url: string, init?: any) => Promise<Response>;
export function apkpureVariants(pkg: string, get?: Fetch): Promise<Variant[]> {
  // the Worker brings its own fetch: it lives long, and requests there can't share a promise
  if (get) return fetchVariants(pkg, get);
  let p = cache.get(pkg);
  if (!p) {
    p = fetchVariants(pkg, (u, i) => fetch(u, i));
    p.catch(() => cache.delete(pkg));
    cache.set(pkg, p);
  }
  return p;
}
async function fetchVariants(pkg: string, get: Fetch): Promise<Variant[]> {
  const url = `https://api.pureapk.com/m/v3/cms/app_version?hl=en-US&package_name=${encodeURIComponent(pkg)}`;
  // describes a current phone; versions that it couldn't run are left out of the answer
  const headers = { 'x-cv': '3172501', 'x-sv': '36', 'x-abis': 'arm64-v8a,armeabi-v7a,armeabi,x86,x86_64', 'x-gp': '1' };
  for (let i = 0; ; i++) {
    const r = await get(url, { headers });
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
