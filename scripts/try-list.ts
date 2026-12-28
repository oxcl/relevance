// Builds one app with the patches a built-in list turns on by itself, the way a store does it, without publishing anything.
// Usage: bun scripts/try-list.ts <list> <package> [name=bundle-url …]
import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const [list, pkg, ...own] = process.argv.slice(2);
const dir = mkdtempSync(join(tmpdir(), 'try-'));
process.env.RELEVANCE_WORK = join(dir, 'work');
process.env.GITHUB_REPOSITORY = 'try/list';
mkdirSync(process.env.RELEVANCE_WORK);

// the store's own repository is only pretended
const real = globalThis.fetch;
globalThis.fetch = (async (u: any, o?: any) => {
  if (!String(u?.url || u).includes('/repos/try/list/')) return real(u, o);
  return o?.method === 'PUT' ? Response.json({}) : Response.json({ message: 'Not Found' }, { status: 404 });
}) as typeof fetch;

const { BUILTIN_SOURCES, loadIndex } = await import('../engine/patches');
const { plan, fetchApk, patch } = await import('../engine/build');
const { patchesForPackage, isRecommended, together } = await import('../shared/logic');
const src = BUILTIN_SOURCES.find((s) => s.id === list)!;
const index = await loadIndex(src);
const patches = together(patchesForPackage(index, pkg).filter((p) => p.packages?.length && isRecommended(p)), pkg).map((p) => ({ name: p.name }));
const app = {
  id: 'app', name: pkg, packageName: pkg, tool: src.tool, patchSourceId: src.id, patches, pin: null, enabled: true, customize: {}, listing: {},
  customPatches: own.map((x, i) => ({ id: `c${i}`, name: x.split('=')[0], url: x.slice(x.indexOf('=') + 1), enabled: true })),
  source: { type: 'apkpure', url: `https://apkpure.com/app/${pkg}` },
};
process.chdir(dir);
writeFileSync('relevance.json', JSON.stringify({ version: 1, owner: 'try', settings: { store: {}, notifications: {}, signing: {} }, patchSources: [], apps: [app] }));
console.log(`TRY ${list} ${index.version}: ${patches.length} of ${patchesForPackage(index, pkg).length} patches for ${pkg}`);
await plan('app', { force: true, trigger: 'manual' });
await fetchApk('app');
await patch('app');
console.log(`FITS ${list} ${pkg}`);
process.exit(0);
