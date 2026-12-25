// Screenshots of every screen against a mocked GitHub (no account needed).
// bun run build && bun scripts/shots.ts <outDir> [filter] [dark]
import { chromium, type Page } from 'playwright-core';
import { mkdirSync, readFileSync, existsSync } from 'node:fs';
import { ENGINE_VERSION } from '../shared/types';

const out = process.argv[2] || 'shots';
const only = process.argv[3] || '';
const dark = process.argv[4] === 'dark';
mkdirSync(out, { recursive: true });

const now = Date.now();
const ago = (min: number) => new Date(now - min * 60_000).toISOString();
const REPO = 'azad/my-apps';
const icon = (a: string, b: string, glyph: string) =>
  `data:image/svg+xml,${encodeURIComponent(`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 96 96"><defs><linearGradient id="g" x2="0" y2="1"><stop stop-color="${a}"/><stop offset="1" stop-color="${b}"/></linearGradient></defs><rect width="96" height="96" fill="url(#g)"/>${glyph}</svg>`)}`;
const HILLS = '<circle cx="64" cy="34" r="11" fill="#f6b35c"/><path d="M0 62 28 40 52 62 70 48 96 66V96H0z" fill="#7f9b76"/><path d="M0 76 30 62 96 82V96H0z" fill="#5f7d5e"/>';
const icons: Record<string, string> = {
  notes: icon('#a9cdd0', '#d5e2cf', HILLS),
  gallery: icon('#b9a0cc', '#8f72a8', '<path d="M24 70C24 40 44 26 74 26 74 56 56 72 34 66L24 78z" fill="#fff"/>'),
  music: icon('#9ab36c', '#6f8a45', '<path d="M38 66V32l28-6v32" stroke="#fff" stroke-width="6" fill="none"/><circle cx="32" cy="66" r="8" fill="#fff"/><circle cx="60" cy="58" r="8" fill="#fff"/>'),
  tasks: icon('#ec8f74', '#d56a50', '<path d="m48 22 8 17 19 2-14 13 4 19-17-10-17 10 4-19-14-13 19-2z" fill="#fff"/>'),
};
const listing = { summary: 'Quietly capture your outdoor journeys.', description: '<p>A simple, privacy-friendly journal for your outdoor adventures. Record your hikes, rides, and walks, add <b>photos and notes</b>, and look back on your journey over time.</p><p>It works offline, keeps your data on your device, and is designed to be calm, focused, and easy to use.</p>', category: 'Multimedia', website: 'https://example.org', screenshots: ['shots/1.png', 'shots/2.png', 'shots/3.png', 'shots/4.png', 'shots/5.png'] };
const app = (id: string, name: string, pkg: string, tool: string, patches: string[]) => ({
  id, name, packageName: pkg, iconUrl: `https://img.test/${id}.svg`, source: { type: 'github', url: `https://github.com/example/${id}` }, tool,
  patches: patches.map((name) => ({ name })), customPatches: [], pin: null, customize: {}, listing, enabled: true, createdAt: ago(9000), updatedAt: ago(500),
});
const apps = [
  app('notes', 'Notes Keeper', 'com.example.notes', 'revanced', ['Remove ads', 'Background playback', 'Hide shorts']),
  app('gallery', 'Gallery Plus', 'com.example.gallery', 'revanced', ['HDR']),
  app('music', 'Music Player', 'com.example.music', 'morphe', ['Mini player', 'No ads']),
  app('tasks', 'Task Helper', 'com.example.tasks', 'lspatch', ['Dark mode', 'Old UI']),
];
const config = {
  version: 1, owner: 'azad', createdAt: ago(9000),
  settings: { notifications: { email: true, issue: true, inApp: true, fdroid: true }, store: { title: "Azad's apps", description: 'A small, honest collection of apps — kept up to date automatically.' }, relevanceUrl: 'https://relevance.example', signing: { mode: 'generated', fingerprint: '8A3F5C219D7E4B0C1E2A7F6D9C38A0B4E1F72D9C6B5E8A403C9D7E214F0B6D8A', alias: 'relevance', createdAt: ago(9000) } },
  patchSources: [], apps,
};
const rel = (id: string, v: string, d: number, size: number, patches: string[]) => ({ version: v, tag: `${id}-${v}`, date: ago(d * 1440), size: size * 1e6, apk: `com.example.${id}_${v}.apk`, url: `https://github.com/${REPO}/releases/download/${id}-${v}/com.example.${id}_${v}.apk`, patches, tool: 'revanced' });
const state = (id: string, v: string, extra: any = {}) => {
  const p = apps.find((a) => a.id === id)!.patches.map((x) => x.name);
  return { appId: id, status: 'ok', current: rel(id, v, 1, 12.6, p), releases: [rel(id, v, 1, 11.8, p), rel(id, '2.4.0', 20, 11.7, p), rel(id, '2.3.2', 60, 11.5, p), rel(id, '2.3.1', 90, 11.5, p)], history: [], attention: null, targetVersion: v, ...extra };
};
const states: Record<string, any> = {
  notes: state('notes', '19.47', { targetVersion: '19.50' }),
  gallery: state('gallery', '2.3.1', { targetVersion: '2.4.0', attention: { kind: 'selection-changed', message: 'One of your patches has been updated', at: ago(90) } }),
  music: state('music', '5.12.0'),
  tasks: state('tasks', '1.8.0', { attention: { kind: 'build-failed', message: 'A new version is available but the build fails', at: ago(40) } }),
};
const run = (id: number, a: string, status: string, conclusion: string | null, min: number) => ({ id, name: 'Relevance build', display_title: `Build ${a}`, status, conclusion, created_at: ago(min), updated_at: ago(min - 3), run_started_at: ago(min), html_url: `https://github.com/${REPO}/actions/runs/${id}`, path: '.github/workflows/relevance-build.yml', event: 'workflow_dispatch' });
const runs = [run(8427, 'notes', 'in_progress', null, 2.3), run(8426, 'music', 'completed', 'success', 300), run(8425, 'tasks', 'completed', 'failure', 400), run(8424, 'gallery', 'completed', 'success', 1500)];
const steps = [['Plan', 'plan', 5], ['Fetch APK', 'fetch', 12], ['Patch', 'patch', 0], ['Customize', 'customize', -1], ['Sign', 'sign', -1], ['Publish', 'publish', -1]].map(([n, id, s]: any, i) => ({ name: `${n} [${id}]`, number: i + 1, status: s > 0 ? 'completed' : s === 0 ? 'in_progress' : 'queued', conclusion: s > 0 ? 'success' : null, started_at: s >= 0 ? ago(2 - i * 0.2) : null, completed_at: s > 0 ? ago(2 - i * 0.2 - s / 60) : null }));
const files: Record<string, string> = { 'relevance.json': JSON.stringify(config), '.relevance/engine.version': ENGINE_VERSION, ...Object.fromEntries(Object.entries(states).map(([k, v]) => [`.relevance/state/${k}.json`, JSON.stringify(v)])) };
const repoJson = { full_name: REPO, name: 'my-apps', owner: { login: 'azad' }, private: false, topics: ['relevance-apps'], default_branch: 'main', html_url: `https://github.com/${REPO}`, pushed_at: ago(60) };

function github(path: string): any {
  const p = path.replace(/\?.*/, '');
  if (p === '/user') return { login: 'azad', name: 'Azad', avatar_url: 'https://img.test/avatar.svg', id: 1 };
  if (p === '/user/repos') return [repoJson];
  if (p === `/repos/${REPO}`) return repoJson;
  if (p.endsWith('/pages')) return { html_url: 'https://azad.github.io/my-apps/' };
  if (p.endsWith('/actions/secrets')) return { secrets: [{ name: 'RELEVANCE_KEYSTORE' }] };
  if (p.endsWith('/jobs')) return { jobs: [{ id: 1, name: 'build', status: 'in_progress', conclusion: null, started_at: ago(2.3), completed_at: null, html_url: '', steps }] };
  if (/actions\/runs\/\d+$/.test(p)) return runs.find((r) => p.endsWith(String(r.id)));
  if (p.endsWith('/runs')) return { workflow_runs: runs };
  if (p.endsWith('/releases') || p.endsWith('/artifacts')) return [];
  const m = p.match(/\/contents\/(.*)$/);
  if (m) {
    const f = decodeURIComponent(m[1]);
    if (f === '.relevance/state') return Object.keys(states).map((k) => ({ name: `${k}.json`, path: `.relevance/state/${k}.json`, sha: k, type: 'file' }));
    if (files[f]) return { content: Buffer.from(files[f]).toString('base64'), size: files[f].length, sha: f };
  }
  return null;
}
const pkgs = (v: string[]) => [{ packageName: 'com.example.notes', versions: v }];
const P = (name: string, description: string, def = true, options: any[] = []) => ({ name, description, default: def, packages: pkgs(['19.45', '19.47']), options });
const index = {
  revanced: [P('Remove ads', 'Removes ads and promotional content from the app.', true, [{ key: 'x', title: 'Banners', type: 'kotlin.Boolean', default: true }]), P('Background playback', 'Keep playing audio when the app is in the background.'), P('Picture-in-picture', 'Watch videos in a small, movable window.'), P('Hide shorts', 'Removes the Shorts tab and related sections from the UI.', false), P('Disable tracking', 'Blocks analytics and other tracking requests.', true, [{ key: 'y', title: 'Strict', type: 'kotlin.Boolean', default: false }]), P('Enhanced player', 'Adds extra player controls (e.g., speed, skip, chapter).', false)],
  morphe: [P('No ads', 'Removes ads.'), P('Mini player', 'A smaller player.')],
  lsposed: [],
} as Record<string, any[]>;
const shotSvg = (n: string) => `<svg xmlns="http://www.w3.org/2000/svg" width="360" height="640"><rect width="360" height="640" fill="#fdf4ea"/><circle cx="250" cy="180" r="42" fill="#f3b27a"/><path d="M0 330 110 220 220 330 300 260 360 320V640H0z" fill="#b9c79a"/><path d="M0 430 150 350 360 450V640H0z" fill="#8ea46d"/><text x="30" y="70" font-family="Roboto" font-size="30" font-weight="700" fill="#3a2a1f">Screen ${n}</text></svg>`;

export async function mock(page: Page) {
  await page.route(/api\.github\.com/, (r) => {
    const u = new URL(r.request().url());
    const b = github(u.pathname + u.search);
    return r.fulfill({ status: b ? 200 : 404, headers: { 'access-control-allow-origin': '*' }, json: b || { message: 'Not Found' } });
  });
  await page.route(/raw\.githubusercontent\.com/, (r) => {
    const u = new URL(r.request().url());
    const idx = u.pathname.match(/\/index\/(\w+)\.json$/)?.[1];
    if (idx) return r.fulfill({ headers: { 'access-control-allow-origin': '*' }, json: { tool: idx === 'lsposed' ? 'lspatch' : idx, sourceId: idx, name: idx, version: '5.1.0', fetchedAt: ago(9), patches: index[idx] || [] } });
    const f = decodeURIComponent(u.pathname.split('/').slice(4).join('/'));
    if (/\.png$/.test(f)) return r.fulfill({ contentType: 'image/svg+xml', body: shotSvg(f.match(/\d/)?.[0] || '1') });
    if (files[f]) return r.fulfill({ headers: { 'access-control-allow-origin': '*' }, contentType: 'text/plain', body: files[f] });
    return r.fulfill({ status: 404, body: '' });
  });
  await page.route(/github\.io/, (r) => r.fulfill({ headers: { 'access-control-allow-origin': '*' }, json: {} }));
  await page.route(/\/api\//, (r) => {
    const u = new URL(r.request().url());
    if (!u.pathname.startsWith('/api/')) return r.continue();
    if (u.pathname === '/api/config') return r.fulfill({ json: { oauth: true, email: true, engineVersion: ENGINE_VERSION } });
    if (u.pathname === '/api/fetch') {
      const id = u.searchParams.get('url')!.match(/([\w]+)\.svg/)?.[1] || 'notes';
      return r.fulfill({ contentType: 'image/svg+xml', body: decodeURIComponent((icons[id] || icons.notes).split(',')[1]) });
    }
    if (u.pathname === '/api/source') return r.fulfill({ json: { name: 'Cozy Notes', packageName: 'com.example.notes', iconUrl: 'https://img.test/notes.svg', latest: '19.47', versions: [{ version: '19.50', url: 'https://x/a.apk', size: 12.6e6 }, { version: '19.47', url: 'https://x/a.apk', size: 12.6e6 }], summary: listing.summary, description: listing.description, screenshots: [], autoUpdate: true } });
    return r.fulfill({ status: 404, json: { error: 'mock' } });
  });
  await page.route(/img\.test/, (r) => r.fulfill({ contentType: 'image/svg+xml', body: decodeURIComponent(icons.notes.split(',')[1]) }));
}

export function serve() {
  return Bun.serve({ port: 0, async fetch(req) {
    const p = new URL(req.url).pathname;
    const f = `dist/app${p}`;
    return new Response(Bun.file(p !== '/' && existsSync(f) ? f : 'dist/app/index.html'));
  } });
}

if (import.meta.main) {
  const server = serve();
  const U = `http://localhost:${server.port}`;
  const browser = await chromium.launch({ executablePath: process.env.CHROME || '/opt/pw-browsers/chromium', args: ['--no-sandbox'] });
  const pagesList: [string, string, ((p: Page) => Promise<void>)?][] = [
    ['landing', '/'], ['dashboard', '/dashboard'], ['apps', '/apps'], ['app', '/apps/notes'], ['builds', '/builds'], ['build', '/builds/8427'], ['patches', '/patches'], ['settings', '/settings'],
    ['add-source', '/add'], ['edit-tool', '/apps/notes/edit/tool'], ['edit-patches', '/apps/notes/edit/patches'], ['edit-customize', '/apps/notes/edit/customize'], ['edit-listing', '/apps/notes/edit/listing'], ['edit-review', '/apps/notes/edit/review'],
    ['setup', '/setup'], ['store', `/store/${REPO}`], ['store-app', `/store/${REPO}/notes`], ['agent', '/agent'],
  ];
  const jobs = ([['desktop', 1240, 860], ['mobile', 390, 844]] as const).flatMap(([vp, w, h]) =>
    pagesList.filter(([name]) => !only || new RegExp(only).test(`${name}-${vp}`)).map(([name, path, act]) => async () => {
      const ctx = await browser.newContext({ viewport: { width: w, height: h }, colorScheme: dark ? 'dark' : 'light', reducedMotion: 'reduce' });
      const page = await ctx.newPage();
      page.on('pageerror', (e) => console.log(name, vp, 'pageerror', e.message));
      await mock(page);
      if (!/^(landing|store|store-app)$/.test(name)) await page.addInitScript(() => localStorage.setItem('rv-token', 'mock'));
      if (name === 'setup') await page.route(/api\.github\.com\/(user\/repos|repos\/.*relevance\.json)/, (r) => r.fulfill({ headers: { 'access-control-allow-origin': '*' }, json: [] }));
      await page.goto(U + path, { waitUntil: 'load' });
      await page.waitForTimeout(1500);
      await act?.(page);
      const over = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth);
      if (over > 0) console.log(name, vp, `overflows by ${over}px`);
      await page.screenshot({ path: `${out}/${name}-${vp}.png`, fullPage: Boolean(process.env.FULL) });
      await ctx.close();
    }),
  );
  // a few pages at a time
  await Promise.all(Array.from({ length: 4 }, async () => { for (let j; (j = jobs.shift()); ) await j(); }));
  await browser.close();
  server.stop(true);
}
