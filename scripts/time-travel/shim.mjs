// Loaded before the real engine (node --import). Moves the clock to REPLAY_NOW and answers every request with
// what existed at that moment. The user's repository is the current directory; nothing reaches GitHub.
import { createReadStream, createWriteStream, existsSync, mkdirSync, readFileSync, readdirSync, renameSync, rmSync, writeFileSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { dirname, join } from 'node:path';
import { Readable } from 'node:stream';
import { pipeline } from 'node:stream/promises';

const { REPLAY_NOW, REPLAY_DIR, GITHUB_REPOSITORY: REPO, REPLAY_GITHUB_TOKEN } = process.env;
const realFetch = globalThis.fetch;
const RealDate = Date;
const begin = RealDate.parse(REPLAY_NOW);
const started = RealDate.now();
const now = () => begin + RealDate.now() - started;
globalThis.Date = class extends RealDate {
  constructor(...a) {
    a.length ? super(...a) : super(now());
  }
  static now() {
    return now();
  }
};

const store = join(REPLAY_DIR, 'github.json');
const load = () => (existsSync(store) ? JSON.parse(readFileSync(store, 'utf8')) : { releases: [], issues: [], dispatches: [], seq: 1 });
const save = (g) => writeFileSync(store, JSON.stringify(g, null, 1));
const sha = (b) => createHash('sha1').update(b).digest('hex');
const json = (v, status = 200) => new Response(status === 204 ? null : JSON.stringify(v), { status, headers: { 'Content-Type': 'application/json' } });

async function cached(key, get) {
  const f = join(REPLAY_DIR, 'cache', key);
  if (!existsSync(f)) {
    mkdirSync(dirname(f), { recursive: true });
    await get(`${f}.part`);
    renameSync(`${f}.part`, f);
  }
  return f;
}
async function toFile(url, f, headers = {}) {
  const r = await realFetch(url, { headers: { 'User-Agent': 'Relevance-Replay', ...headers }, redirect: 'follow' });
  if (!r.ok) throw new Error(`replay: ${url} answered ${r.status}`);
  await pipeline(Readable.fromWeb(r.body), createWriteStream(f));
}
const gh = { Accept: 'application/vnd.github+json', ...(REPLAY_GITHUB_TOKEN ? { Authorization: `Bearer ${REPLAY_GITHUB_TOKEN}` } : {}) };
const fileResponse = (f) => new Response(Readable.toWeb(createReadStream(f)), { headers: { 'Content-Length': String(readFileSync(f).length) } });

/** All releases of a repository, without those published later. */
async function releasesThen(repo, perPage) {
  const f = await cached(`releases/${repo.replace('/', '_')}.json`, async (part) => {
    const all = [];
    for (let page = 1; ; page++) {
      const r = await realFetch(`https://api.github.com/repos/${repo}/releases?per_page=100&page=${page}`, { headers: gh });
      if (!r.ok) throw new Error(`replay: releases of ${repo} answered ${r.status}`);
      const j = await r.json();
      all.push(...j);
      if (j.length < 100) break;
    }
    writeFileSync(part, JSON.stringify(all));
  });
  return JSON.parse(readFileSync(f, 'utf8')).filter((r) => RealDate.parse(r.published_at) <= now()).slice(0, perPage);
}

/** The patch list as the 6-hourly index job had published it by then. */
function indexThen(id) {
  const at = Math.floor((now() - 17 * 60e3) / 216e5) * 216e5 + 17 * 60e3;
  const dir = join(REPLAY_DIR, 'index', id);
  const hit = readdirSync(dir).map((n) => ({ n, t: Number(n.split('_')[0]) })).filter((x) => x.t <= at).sort((a, b) => b.t - a.t)[0];
  if (!hit) throw new Error(`replay: no ${id} index that old`);
  return fileResponse(join(dir, hit.n));
}

/** APKPure's version list without the files uploaded later. */
async function apkpureThen(url, pkg) {
  const f = await cached(`apkpure/${pkg}.bin`, (p) => toFile(url, p, { 'x-cv': '3172501', 'x-sv': '36', 'x-abis': 'arm64-v8a,armeabi-v7a,armeabi,x86,x86_64', 'x-gp': '1' }));
  const varint = (b, i) => {
    let r = 0;
    for (let s = 0; ; s += 7) {
      const x = b[i++];
      r += (x & 127) * 2 ** s;
      if (x < 128) return [r, i];
    }
  };
  const fields = (b, want) => {
    const out = [];
    for (let i = 0; i < b.length; ) {
      let tag, n;
      [tag, i] = varint(b, i);
      if ((tag & 7) === 0) [, i] = varint(b, i);
      else {
        if ((tag & 7) === 2) [n, i] = varint(b, i);
        else n = (tag & 7) === 1 ? 8 : 4;
        if (tag >> 3 === want) out.push(b.subarray(i, i + n));
        i += n;
      }
    }
    return out;
  };
  const wrap = (field, b) => {
    const head = [field * 8 + 2];
    let n = b.length;
    for (; n > 127; n = Math.floor(n / 128)) head.push((n & 127) | 128);
    return Buffer.concat([Buffer.from([...head, n]), b]);
  };
  const old = fields(fields(fields(readFileSync(f), 1)[0], 7)[0], 2).filter((entry) => {
    const app = fields(entry, 3).flatMap((x) => fields(x, 2))[0];
    const date = app && fields(app, 36)[0];
    return date && RealDate.parse(Buffer.from(date).toString()) <= now();
  });
  return new Response(wrap(1, wrap(7, Buffer.concat(old.map((e) => wrap(2, e))))));
}

function ownRepo(path, method, body, query) {
  const g = load();
  let m;
  if ((m = path.match(/^\/contents\/(.+)$/))) {
    const f = decodeURIComponent(m[1]);
    const cur = existsSync(f) ? readFileSync(f) : null;
    if (method === 'GET') return cur ? json({ content: cur.toString('base64'), sha: sha(cur) }) : json({ message: 'Not Found' }, 404);
    const b = JSON.parse(body);
    if ((cur ? sha(cur) : undefined) !== b.sha) return json({ message: 'sha does not match' }, 409);
    mkdirSync(dirname(f), { recursive: true });
    writeFileSync(f, Buffer.from(b.content, 'base64'));
    return json({});
  }
  if ((m = path.match(/^\/releases\/tags\/(.+)$/))) {
    const r = g.releases.find((x) => x.tag_name === decodeURIComponent(m[1]));
    return r ? json(r) : json({ message: 'Not Found' }, 404);
  }
  if (path === '/releases' && method === 'POST') {
    const id = g.seq++;
    const r = { id, ...JSON.parse(body), assets: [], upload_url: `https://uploads.replay/${id}{?name,label}` };
    g.releases.unshift(r);
    save(g);
    return json(r, 201);
  }
  if ((m = path.match(/^\/releases\/(\d+)$/)) && method === 'PATCH') {
    const r = g.releases.find((x) => x.id === Number(m[1]));
    Object.assign(r, JSON.parse(body));
    save(g);
    return json(r);
  }
  if ((m = path.match(/^\/releases\/assets\/(\d+)$/)) && method === 'DELETE') {
    for (const r of g.releases) r.assets = r.assets.filter((a) => a.id !== Number(m[1]));
    save(g);
    return json(null, 204);
  }
  if (path.endsWith('/dispatches')) {
    g.dispatches.push(JSON.parse(body).inputs);
    save(g);
    return json(null, 204);
  }
  if (path === '/issues' && method === 'GET') return json(g.issues.filter((i) => i.state === 'open'));
  if (path === '/issues') {
    const i = { number: g.seq++, state: 'open', at: new RealDate(now()).toISOString(), comments: [], ...JSON.parse(body) };
    g.issues.push(i);
    save(g);
    return json(i, 201);
  }
  if ((m = path.match(/^\/issues\/(\d+)(\/comments)?$/))) {
    const i = g.issues.find((x) => x.number === Number(m[1]));
    m[2] ? i.comments.push(JSON.parse(body).body) : Object.assign(i, JSON.parse(body));
    save(g);
    return json(i);
  }
  throw new Error(`replay: unexpected ${method} ${path}${query}`);
}

globalThis.fetch = async (input, init = {}) => {
  const url = String(input?.url || input);
  const method = init.method || 'GET';
  const u = new URL(url);
  let m;
  if (u.host === 'uploads.replay') {
    const g = load();
    const r = g.releases.find((x) => x.id === Number(u.pathname.slice(1)));
    const name = u.searchParams.get('name');
    const f = join(REPLAY_DIR, 'published', r.tag_name, name);
    mkdirSync(dirname(f), { recursive: true });
    writeFileSync(f, init.body);
    const a = { id: g.seq++, name, browser_download_url: `https://github.com/${REPO}/releases/download/${r.tag_name}/${name}` };
    r.assets.push(a);
    save(g);
    return json(a, 201);
  }
  if (u.host === 'api.github.com') {
    if (u.pathname.startsWith(`/repos/${REPO}/`)) return ownRepo(u.pathname.slice(`/repos/${REPO}`.length), method, init.body, u.search);
    if ((m = u.pathname.match(/^\/repos\/([^/]+\/[^/]+)\/releases$/))) return json(await releasesThen(m[1], Number(u.searchParams.get('per_page') || 30)));
    if ((m = u.pathname.match(/^\/repos\/([^/]+\/[^/]+)$/))) return fileResponse(await cached(`repos/${m[1].replace('/', '_')}.json`, (f) => toFile(url, f, gh)));
  }
  if ((m = url.match(/^https:\/\/raw\.githubusercontent\.com\/oxcl\/relevance\/index\/(\w+)\.json$/))) return indexThen(m[1]);
  if (url === 'https://api.revanced.app/v5/patches') {
    const f = await cached('revanced.json', (p) => toFile(url, p));
    if (RealDate.parse(JSON.parse(readFileSync(f, 'utf8')).created_at) > now()) throw new Error('replay: the ReVanced patches are newer than the replayed day');
    return fileResponse(f);
  }
  if (url === 'https://api.revanced.app/v5/patches.rvp' || (u.host === 'github.com' && u.pathname.includes('/releases/download/')))
    return fileResponse(await cached(`files/${sha(url).slice(0, 10)}-${u.pathname.split('/').pop()}`, (f) => toFile(url, f)));
  if (u.host === 'api.pureapk.com') return apkpureThen(url, u.searchParams.get('package_name'));
  if (u.host === 'download.pureapk.com') {
    if (init.headers?.Range) return realFetch(url, init);
    return fileResponse(await cached(`files/${sha(u.pathname).slice(0, 10)}-${u.pathname.split('/')[2]}`, (f) => toFile(url, f)));
  }
  throw new Error(`replay: unexpected request ${method} ${url}`);
};
void rmSync;
