// Compile a patch folder of this repository (patches/…) and, with APKs, apply it alone to check that it still fits.
// bun scripts/build-patch.ts patches/youtube-history-filter out/ [original.apk …]
import { mkdirSync, rmSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { parseListPatches } from '../engine/patches';
import { fetchTool, java } from '../mcp/local';
import { compileBundle } from '../mcp/project';
import { TOOLS } from '../mcp/tools';

const [dir, outDir, ...apks] = process.argv.slice(2).map((p) => resolve(p));
if (!dir || !outDir) throw new Error('Usage: bun scripts/build-patch.ts <patch folder> <output folder> [original.apk …]');
mkdirSync(outDir, { recursive: true });
const bundle = await compileBundle(dir, outDir, 'morphe', (l) => process.stderr.write(l));
const cli = await fetchTool(TOOLS.morphe);
const list = await java(['-jar', cli, 'list-patches', '--patches', bundle], { cwd: outDir });
const names = parseListPatches(list.text).map((p) => p.name);
if (!names.length) throw new Error(`No patches in the bundle:\n${list.text}`);
console.log(`Built ${bundle}: ${names.join(', ')}`);
for (const apk of apks) {
  const tmp = join(outDir, 'tmp');
  const r = await java(['-Xmx3g', '-jar', cli, 'patch', '-p', bundle, '--exclusive', ...names.flatMap((n) => ['-e', n]), '-o', join(outDir, 'patched.apk'), '-t', tmp, apk], { cwd: outDir });
  rmSync(tmp, { recursive: true, force: true });
  const ok = !r.code && !/^(?:SEVERE|ERROR):|\bfailed:|Exception\b/m.test(r.text);
  console.log(`${ok ? 'Applies to' : 'DOES NOT APPLY to'} ${apk}${ok ? '' : `\n${r.text.slice(-4000)}`}`);
  if (!ok) process.exitCode = 1;
}
