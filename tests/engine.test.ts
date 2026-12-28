import { expect, test } from 'bun:test';
process.env.RELEVANCE_WORK = `${process.env.TMPDIR || '/tmp'}/relevance-test`;
process.env.RELEVANCE_AGENT_HOME = `${process.env.RELEVANCE_WORK}/agent`;
process.env.RELEVANCE_REPO = 'azad/my-apps';
process.env.GITHUB_TOKEN ||= 'test';
const { parseListPatches, fromPatchesList } = await import('../engine/patches');
const { rewriteManifest } = await import('../engine/build');
import { pickTarget, compareVersions, isReleaseOf } from '../shared/logic';
import { readFileSync } from 'node:fs';

const sample = `INFO: Index: 0
Name: Hide ads
Description: Removes ads.
Enabled: true
Options:
	Name: customKey
	Description: Some option
	that spans lines
	Required: false
	Default: abc
	Possible values:
		Value A (a)
		Value B (b)
	Type: String
Compatible packages:
	Package name: com.google.android.youtube
	Compatible versions:
		20.14.43
		20.12.46

Index: 1
Name: Universal thing
Enabled: false`;

test('parse list-patches', () => {
  const p = parseListPatches(sample);
  expect(p.length).toBe(2);
  expect(p[0].name).toBe('Hide ads');
  expect(p[0].options![0].key).toBe('customKey');
  expect(p[0].options![0].values).toEqual({ a: 'Value A', b: 'Value B' });
  expect(p[0].packages![0].versions).toEqual(['20.14.43', '20.12.46']);
  expect(p[1].packages).toBe(null);
  expect(p[1].default).toBe(false);
});

test('morphe list + target', () => {
  const j = JSON.parse(readFileSync(new URL('./fixtures/morphe-list.json', import.meta.url), 'utf8'));
  const patches = fromPatchesList(j);
  const idx = { tool: 'morphe', sourceId: 'morphe', name: 'Morphe', version: '1', fetchedAt: '', patches } as any;
  const yt = patches.filter((p) => p.packages?.some((c) => c.packageName === 'com.google.android.youtube'));
  const sel = yt.slice(0, 5).map((p) => ({ name: p.name }));
  const t = pickTarget(idx, 'com.google.android.youtube', sel, null);
  expect(t.target).toBe('20.14.43');
});

test('versions', () => {
  expect(compareVersions('20.14.43', '20.12.46')).toBeGreaterThan(0);
  expect(compareVersions('v1.10', '1.9')).toBeGreaterThan(0);
  expect(compareVersions('1.0', '1.0-beta')).toBeLessThan(0);
});

test('manifest rewrite', () => {
  const xml = `<?xml version="1.0" encoding="utf-8" standalone="no"?><manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.ex.app"><permission android:name="com.ex.app.permission.C2D" android:protectionLevel="signature"/><uses-permission android:name="com.ex.app.permission.C2D"/><application android:icon="@mipmap/ic_launcher" android:label="@string/app_name" android:roundIcon="@mipmap/ic_round"><activity android:name="com.ex.app.Main"><intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter></activity><provider android:authorities="com.ex.app.files;androidx.startup" android:name="x"/></application></manifest>`;
  const out = rewriteManifest(xml, { oldPkg: 'com.ex.app', newPkg: 'com.ex.app.clone', label: 'My "App"', icon: true });
  expect(out).toContain('android:authorities="com.ex.app.clone.files;com.ex.app.clone.androidx.startup"');
  expect(out).toContain('"com.ex.app.clone.permission.C2D"');
  expect(out).toContain('android:icon="@mipmap/relevance_icon"');
  expect(out).toContain('android:roundIcon="@mipmap/relevance_icon"');
  expect(out).toContain('<activity android:name="com.ex.app.Main" android:label="My &quot;App&quot;">');
  expect(out).toContain('package="com.ex.app.clone"');
  const rel = rewriteManifest('<manifest package="a.b"><application android:name=".App"><activity android:name=".Main"></activity></application></manifest>', { oldPkg: 'a.b', newPkg: 'a.b.c' });
  expect(rel).toContain('android:name="a.b.App"');
  expect(rel).toContain('android:name="a.b.Main"');
  expect(rel).toContain('package="a.b.c"');
});

test('apkpure version codes', async () => {
  const { parseApkpureCodes } = await import('../shared/sources');
  const html = readFileSync(new URL('./fixtures/apkpure-versions.html', import.meta.url), 'utf8');
  const codes = parseApkpureCodes(html, 'com.reddit.frontpage');
  expect(codes['2026.46.0']).toBe(2646090); // current release (header block)
  expect(codes['2026.40.0']).toBe(2640090); // version list
  expect(codes['3.20.82']).toBeUndefined(); // APKPure's own app banner is ignored
});

test('binary manifest edit renames package, label, authorities and permissions', async () => {
  const { editManifest, readManifest } = await import('../engine/axml');
  const src = readFileSync(new URL('./fixtures/binaryeye-manifest.bin', import.meta.url));
  expect(readManifest(src).packageName).toBe('de.markusfisch.android.binaryeye');
  const r = editManifest(src, { packageName: 'de.markusfisch.android.binaryeye.mod', label: 'Eye Mod' });
  const m = readManifest(r.bytes);
  expect(m.packageName).toBe('de.markusfisch.android.binaryeye.mod');
  expect(m.label).toBe('Eye Mod');
  // re-parsing the output must work and a second edit must be stable
  const again = editManifest(r.bytes, { label: 'Eye Mod 2' });
  expect(readManifest(again.bytes)).toMatchObject({ packageName: 'de.markusfisch.android.binaryeye.mod', label: 'Eye Mod 2' });
  const code = readManifest(src).versionCode;
  expect(code).toBeGreaterThan(100);
  expect(readManifest(editManifest(again.bytes, { versionCode: 2100518400 }).bytes)).toEqual({ packageName: 'de.markusfisch.android.binaryeye.mod', label: 'Eye Mod 2', versionCode: 2100518400 });
});

test('store links and downloads', async () => {
  const { isRepoName, releaseUrl, storePath, webUrl, pagesUrlFor } = await import('../shared/store');
  const repo = 'azad/my-apps';
  expect(releaseUrl('https://github.com/Azad/my-apps/releases/download/t/x.apk', repo)).toBeTruthy();
  for (const bad of ['https://github.com/evil/my-apps/releases/download/t/x.apk', 'https://github.com/azad/my-apps/releases/download/../../../../evil/x/releases/download/t/x.apk', 'http://github.com/azad/my-apps/releases/download/t/x.apk', 'https://github.com@evil.com/azad/my-apps/releases/download/x', 'javascript:alert(1)', undefined])
    expect(releaseUrl(bad, repo)).toBe(null);
  expect(webUrl('javascript:alert(1)')).toBe(null);
  expect(isRepoName('../x')).toBe(false);
  expect(storePath(repo, 'a b')).toBe('/store/azad/my-apps/a%20b');
  expect(pagesUrlFor({ settings: {} } as any, 'Azad/azad.github.io')).toBe('https://azad.github.io');
});

test('old store pages redirect without injecting markup', async () => {
  const { redirect } = await import('../engine/site');
  const html = redirect('https://x.test/store/a/b', '</title><script>1</script>');
  expect(html).toContain('url=https://x.test/store/a/b');
  expect(html).not.toContain('<script>');
});

process.env.RELEVANCE_MCP_TEST = '1';

test('an agent patch joins an app without mixing tools', async () => {
  const write = process.stdout.write;
  const { attachPatch } = await import('../mcp/github');
  process.stdout.write = write;
  const entry = { id: 'agent-x', name: 'X', url: 'u1', patchNames: ['X'] };
  const app: any = { name: 'App', tool: 'none', patches: [], customPatches: [] };
  attachPatch(app, entry, 'morphe');
  attachPatch(app, { ...entry, url: 'u2' }, 'morphe');
  expect(app.tool).toBe('morphe');
  expect(app.customPatches.map((c: any) => c.url)).toEqual(['u2']);
  expect(() => attachPatch(app, entry, 'revanced')).toThrow('only use one tool');
});

test('device screen summary', async () => {
  const { summarizeUi } = await import('../mcp/device');
  expect(summarizeUi('<node text="A &amp; B" resource-id="x:id/go" class="android.widget.Button" content-desc="" clickable="true" bounds="[0,10][100,30]"/><node text="" class="android.view.View" clickable="false" bounds="[0,0][1,1]"/>')).toBe('(50,20) Button #go "A & B" [clickable]');
});

test('unzip refuses paths outside its folder', async () => {
  const { unzip } = await import('../mcp/local');
  const { writeFileSync, mkdirSync, existsSync } = await import('node:fs');
  const dir = `${process.env.RELEVANCE_WORK}/zip`;
  mkdirSync(dir, { recursive: true });
  const name = Buffer.from('../evil.txt');
  const lh = Buffer.alloc(30);
  lh.writeUInt32LE(0x04034b50, 0);
  lh.writeUInt16LE(name.length, 26);
  const cd = Buffer.alloc(46);
  cd.writeUInt32LE(0x02014b50, 0);
  cd.writeUInt16LE(name.length, 28);
  const end = Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50, 0);
  end.writeUInt32LE(46 + name.length, 12);
  end.writeUInt32LE(30 + name.length, 16);
  writeFileSync(`${dir}/a.zip`, Buffer.concat([lh, name, cd, name, end]));
  expect(() => unzip(`${dir}/a.zip`, `${dir}/out`)).toThrow('Unsafe path');
  expect(existsSync(`${dir}/evil.txt`)).toBe(false);
});

test('publishing commits the bundle, its source and the app, then starts a build', async () => {
  const { mkdirSync, writeFileSync } = await import('node:fs');
  const { HOME } = await import('../mcp/env');
  expect(HOME).toBe(process.env.RELEVANCE_AGENT_HOME!);
  const dir = `${HOME}/projects/notes`;
  mkdirSync(`${dir}/patch`, { recursive: true });
  mkdirSync(`${dir}/build`, { recursive: true });
  const src = 'val patch = 1';
  writeFileSync(`${dir}/project.json`, JSON.stringify({ id: 'notes', appId: 'notes', packageName: 'com.notes', version: '1' }));
  writeFileSync(`${dir}/patch/Patch.kt`, src);
  mkdirSync(`${dir}/patch/extension/a`, { recursive: true });
  writeFileSync(`${dir}/patch/extension/a/B.java`, 'class B {}');
  const { sourceHash } = await import('../mcp/project');
  writeFileSync(`${dir}/build/patch.mpp`, 'bundle');
  writeFileSync(`${dir}/build/build.json`, JSON.stringify({ tool: 'morphe', sourceHash: sourceHash(`${dir}/patch`), patches: ['Hide Login'], bundle: `${dir}/build/patch.mpp`, apk: '' }));
  const cfg = { version: 1, apps: [{ id: 'notes', name: 'Notes', packageName: 'com.notes', tool: 'none', patches: [], customPatches: [] }], settings: { relevanceUrl: 'https://r.test/' } };
  const posts: Record<string, any> = {};
  const real = globalThis.fetch;
  globalThis.fetch = (async (url: any, init: any = {}) => {
    const path = new URL(String(url)).pathname.replace('/repos/azad/my-apps', '');
    const method = init.method || 'GET';
    if (method !== 'GET') posts[`${method} ${path}`] = JSON.parse(init.body);
    const body =
      path === '/contents/relevance.json' ? { type: 'file', encoding: 'base64', sha: 's', content: btoa(JSON.stringify(cfg)) }
      : path === '' ? { default_branch: 'main' }
      : path.includes('/git/ref/') ? { object: { sha: 'p' } }
      : path.includes('/git/trees/') ? { tree: [] }
      : path.includes('/git/commits/') ? { tree: { sha: 't' } }
      : { sha: 'new' };
    return new Response(path.endsWith('/dispatches') ? null : JSON.stringify(body), { status: path.endsWith('/dispatches') ? 204 : 200, headers: { 'content-type': 'application/json' } });
  }) as any;
  try {
    const { publish } = await import('../mcp/github');
    const out = await publish('notes', undefined, true);
    expect(out).toContain('https://r.test/store/azad/my-apps/notes');
    const tree = posts['POST /git/trees'].tree as any[];
    const paths = tree.map((t) => t.path);
    const bundle = paths.find((p) => /^\.relevance\/patches\/notes\/agent-hide-login-[0-9a-f]{10}\.mpp$/.test(p));
    expect(bundle).toBeTruthy();
    expect(paths).toContain('.relevance/patches/notes/agent-hide-login.kt');
    expect(paths).toContain('.relevance/patches/notes/agent-hide-login/extension/a/B.java');
    const app = JSON.parse(tree.find((t) => t.path === 'relevance.json').content).apps[0];
    expect(app.tool).toBe('morphe');
    expect(app.customPatches[0].url).toBe(`https://raw.githubusercontent.com/azad/my-apps/HEAD/${bundle}`);
    expect(app.customPatches[0].patchNames).toEqual(['Hide Login']);
    expect(Object.keys(posts).some((k) => k.endsWith('relevance-build.yml/dispatches'))).toBe(true);
    // a source edited after the build must not be published
    writeFileSync(`${dir}/patch/extension/a/B.java`, 'class B { int x; }');
    expect(publish('notes', undefined, true)).rejects.toThrow('changed after the last build');
  } finally {
    globalThis.fetch = real;
  }
});

test('repositories follow the site to its new address', async () => {
  const { movedUrl } = await import('../shared/store');
  const now = 'https://relevance.example.dev';
  expect(movedUrl('https://relevance.cocoparrot-backend.workers.dev/', now)).toBe(now);
  expect(movedUrl('https://relevance.intricate-machines.workers.dev', 'https://relevance.digga.pw')).toBe('https://relevance.digga.pw');
  expect(movedUrl('https://my-own.example', now)).toBe(null);
  expect(movedUrl('https://relevance.cocoparrot-backend.workers.dev', 'http://localhost:5173')).toBe(null);
});

test("APKPure's alternate uploads are never the newest version", async () => {
  const { regularVersions } = await import('../engine/apkpure');
  expect(regularVersions(['21.51.370', '21.51.370-SECONDARY', '21.44.534-EXTENDED', '21.9.1'])).toEqual(['21.51.370', '21.9.1']);
  expect(regularVersions(['1.0-SECONDARY'])).toEqual(['1.0-SECONDARY']);
});

test('every patch follows its own bundle, and patches that were skipped are noticed', async () => {
  const { patchArgs, notApplied } = await import('../engine/build');
  const bundles = [
    { file: 'a.mpp', patches: [{ name: 'Theme', options: { dark: '#000', light: '' } }, { name: 'Hide ads' }] },
    { file: 'b.mpp', patches: [{ name: 'Mine' }] },
  ];
  expect(patchArgs('morphe', bundles)).toEqual(['-p', 'a.mpp', '-e', 'Theme', '-Odark=#000', '-e', 'Hide ads', '-p', 'b.mpp', '-e', 'Mine']);
  expect(patchArgs('revanced', [bundles[1]])).toEqual(['-p', 'b.mpp', '-b', '-e', 'Mine']);
  expect(notApplied('morphe', 'INFO: Applying 1 patches...\nINFO: Applied: Mine \n', ['Theme', 'Hide ads', 'Mine'])).toEqual(['Theme', 'Hide ads']);
  expect(notApplied('revanced', 'INFO: "Hide ads" disabled \nINFO: "Mine" succeeded \n', ['Hide ads', 'Mine'])).toEqual(['Hide ads']);
});

test('a failed build: is it the version, and which one next', async () => {
  const { blamesVersion } = await import('../engine/build');
  expect(blamesVersion('SEVERE: "Hide ads" failed:\napp.revanced.patcher.patch.PatchException: Required value was null.')).toBe(true);
  expect(blamesVersion('ERROR: Patching aborted: Patching failed: Patch "Bad one" failed: Failed to match the fingerprint: Gone@6f0515f0')).toBe(true);
  expect(blamesVersion('INFO: Skipping "Old one": incompatible with com.ex 1.67.1')).toBe(true);
  expect(blamesVersion('SEVERE: "Theme" failed:\napp.revanced.patcher.patch.OptionException$ValueRequiredException: The option value is required, but the passed value was null')).toBe(false);
  expect(blamesVersion('SEVERE: "Theme" failed:\njava.lang.OutOfMemoryError: Java heap space')).toBe(false);

  const { guessVersion, triedVersions, versionSuspected } = await import('../shared/logic');
  const bad = (version: string, at: string, n: number) => ({ runId: 1, version, status: 'failure' as const, at, trigger: 'manual' as const, error: `${n} of 10 patches were not applied: Hide ads` });
  const tried = triedVersions([bad('460', '2026-12-28', 7), bad('460', '2026-12-27', 9), { ...bad('459', '2026-12-26', 1), error: 'APKPure responded 500' }, { ...bad('458', '2026-12-25', 1), status: 'running' }]);
  expect(tried).toEqual([{ version: '460', ok: false, fit: 3, of: 10 }, { version: '459', ok: false }]);
  expect(versionSuspected({ kind: 'build-failed', message: '', at: '', details: ['7 of 10 patches were not applied: x'] })).toBe(true);
  expect(versionSuspected({ kind: 'build-failed', message: '', at: '', details: ['7 of 10 patches were not applied: x'], suspect: 'other' })).toBe(false);
  expect(versionSuspected({ kind: 'signature-changed', message: '', at: '' })).toBe(false);

  // Instagram and ReVanced 6.2.1: 425 is the newest version that takes the patches
  const dates = { '460': '2026-12-22', '433': '2026-06-07', '432': '2026-05-29', '431': '2026-05-24', '430': '2026-05-18', '429': '2026-05-10', '428': '2026-05-04', '427': '2026-04-27', '426': '2026-04-19', '425': '2026-04-10', '424': '2026-04-03' };
  const seen = ['460'];
  while (seen.at(-1) !== '425' && seen.length < 12) seen.push(guessVersion(Object.keys(dates), dates, '2026-06-02T18:30:00', seen.map((version) => ({ version, ok: false })))!);
  expect(seen).toEqual(['460', '432', '430', '429', '427', '426', '425']);
  expect(guessVersion(['3', '2', '1'], undefined, undefined, [{ version: '3', ok: false }])).toBe('2');
  expect(guessVersion(['3', '2', '1'], undefined, undefined, [{ version: '3', ok: false }, { version: '1', ok: true }])).toBe('1');
  expect(guessVersion(['3'], undefined, undefined, [{ version: '3', ok: false }])).toBe(null);
});

test("APKPure's web page doesn't shorten the list of versions", async () => {
  const html = '<h1>Instagram</h1><div data-dt-version="460.0.0.45.74" data-dt-versioncode="1"></div>';
  const get: any = (u: any, o: any) => (/apkpure\.(net|com)\/[^/]+\/com\.instagram/.test(String(u)) ? Promise.resolve(new Response(html)) : fetch(u, o));
  const { resolveSource } = await import('../shared/sources');
  const s = await resolveSource({ type: 'apkpure', url: 'https://apkpure.com/app/com.instagram.android' }, { fetch: get });
  expect(s.name).toBe('Instagram');
  expect(s.versions).toContain('425.0.0.47.61');
}, 20000);

test('two sets of patches for one app', async () => {
  const { together, versionsFor } = await import('../shared/logic');
  const mk = (name: string, ...sets: string[][]) => ({ name, packages: sets.map((versions) => ({ packageName: 'x', versions })) });
  const old = ['1.0'], now = ['2.0', '2.1'];
  const both = mk('both', old, now);
  expect(versionsFor(both as any, 'x')).toEqual(['1.0', '2.0', '2.1']);
  const names = (l: any[]) => together(l, 'x').map((p) => p.name);
  expect(names([mk('a', old), mk('b', old), mk('c', old), both, mk('d', now)])).toEqual(['both', 'd']);
  expect(names([mk('a', old), mk('b', old), mk('c', old), mk('e', old), mk('f', old), mk('d', now)])).toEqual(['a', 'b', 'c', 'e', 'f']);
  expect(names([mk('c', now), both])).toEqual(['c', 'both']);
});

test('a patch file for the other tool', async () => {
  const { resolveBundle } = await import('../engine/patches');
  const url = 'https://github.com/oxcl/relevance/releases/download/x-feed-filter-1/feed-filter-1.mpp';
  expect(resolveBundle({ tool: 'revanced', url })).rejects.toThrow('feed-filter-1.mpp is a patch for Morphe');
  expect(await resolveBundle({ tool: 'morphe', url })).toEqual({ url, version: 'feed-filter-1.mpp' });
});

test("APKPure's files: the developer's key first, then 64-bit, then whole APKs", async () => {
  const { abisOf, parseListing, rankVariants, usualCert } = await import('../engine/apkpure');
  const listing = parseListing(new Uint8Array(readFileSync('tests/fixtures/apkpure-listing.bin')), 'com.google.android.youtube');
  const same = listing.filter((v) => v.version === '20.51.39');
  expect(same.map((v) => [v.type, v.cert.slice(0, 8), v.size])).toEqual([['XAPK', '4ba713df', 110954045], ['XAPK', '24bb24c0', 133588610], ['APK', '24bb24c0', 170753572]]);
  const abis = [['armeabi-v7a'], ['arm64-v8a'], ['arm64-v8a', 'armeabi-v7a', 'x86', 'x86_64']];
  const cert = usualCert(listing);
  expect(rankVariants(same.map((v, i) => ({ ...v, abis: abis[i] })), cert).map((v) => v.size)).toEqual([170753572, 133588610, 110954045]);
  expect(rankVariants(same.slice(0, 2).map((v, i) => ({ ...v, cert, abis: abis[i] })), cert)[0].size).toBe(133588610);
  // the one for 64-bit phones whose code isn't packed away, or the one the patches were made with
  const files = [['1', ['armeabi-v7a'], 36], ['2', ['arm64-v8a'], 2], ['3', ['arm64-v8a'], 36], ['4', ['arm64-v8a'], 36]].map(([versionCode, abis, dex]) => ({ ...same[0], versionCode, abis, dex })) as any[];
  expect(rankVariants(files, same[0].cert)[0].versionCode).toBe('3');
  expect(rankVariants(files, same[0].cert, 4)[0].versionCode).toBe('4');
  expect(abisOf(['config.arm64_v8a.apk', 'com.a.b.apk', 'config.en.apk'])).toEqual(['arm64-v8a']);
  expect(abisOf(['lib/x86_64/a.so', 'lib/arm64-v8a/a.so', 'classes.dex'])).toEqual(['x86_64', 'arm64-v8a']);
});

test('version codes always rise, so that phones and F-Droid see every build as an update', async () => {
  const { nextVersionCode, MAX_CODE } = await import('../shared/logic');
  const now = Date.UTC(2026, 6, 1);
  expect(nextVersionCode(175, '1.75.0', null)).toEqual({ code: 175, reinstall: false });
  expect(nextVersionCode(176, '1.76.0', { version: '1.75.0', versionCode: 175 }).code).toBe(176);
  // new patches, same app
  expect(nextVersionCode(175, '1.75.0', { version: '1.75.0', versionCode: 175 }).code).toBe(176);
  expect(nextVersionCode(176, '1.76.0', { version: '1.75.0', versionCode: 178 }).code).toBe(179);
  // a patch that sets the maximum
  const a = nextVersionCode(MAX_CODE, '2026.14.0', null, now).code;
  expect(a).toBe(2100000000 + 181 * 1440);
  expect(nextVersionCode(MAX_CODE, '2026.14.0', { version: '2026.14.0', versionCode: a }, now).code).toBe(a + 1);
  expect(nextVersionCode(MAX_CODE, '2026.15.0', { version: '2026.14.0', versionCode: MAX_CODE }, now)).toEqual({ code: a, reinstall: true });
  // an older app on purpose keeps its own number
  expect(nextVersionCode(170, '1.70.0', { version: '1.75.0', versionCode: 175 })).toEqual({ code: 170, reinstall: false });
});

test('automatic updates never go back to an older version', async () => {
  const { wouldDowngrade, attemptKey } = await import('../shared/logic');
  const st = { appId: 'yt', status: 'ok', releases: [], history: [], configHash: 'h', current: { version: '21.13.164' } } as any;
  expect(wouldDowngrade(st, '20.51.39', 'h')).toBe(true);
  expect(wouldDowngrade(st, '21.23.492', 'h')).toBe(false);
  expect(wouldDowngrade(st, '20.51.39', 'other')).toBe(false); // the owner changed something
  expect(wouldDowngrade(st, '20.51.39', 'h', '20.51.39')).toBe(false); // or asked for this version
  expect(wouldDowngrade({ ...st, current: { version: 'nightly-9' } }, 'nightly-10', 'h')).toBe(false);
  expect(attemptKey('1', ['1'], 'a', 'h')).not.toBe(attemptKey('1', [], 'a', 'h'));
});

test('renamed patches: new capitals are the same patch, other new names are explained', async () => {
  const { findPatch, missingText } = await import('../shared/logic');
  const yt = 'com.google.android.youtube';
  const index = { name: 'Morphe', version: '2.8.0', patches: ['Save to Watch later', 'MicroG support'].map((name) => ({ name, packages: [{ packageName: yt }] })) } as any;
  expect(findPatch(index, 'Save to watch later', yt)?.name).toBe('Save to Watch later');
  expect(findPatch(index, 'GmsCore support', yt)).toBeUndefined();
  expect(missingText(index, ['GmsCore support'], yt)).toContain('now called "MicroG support"');
  expect(missingText(index, ['Video ads'], yt)).toBe('Patches you picked are no longer offered by Morphe 2.8.0: Video ads.');
});

test('deleting an app leaves the releases of its duplicates alone', () => {
  const others = ['maps-2', 'mapsy'];
  expect(isReleaseOf('maps-1.2.3-ab12cd', 'maps', others)).toBe(true);
  expect(isReleaseOf('source-maps-1.2.3', 'maps', others)).toBe(true);
  expect(isReleaseOf('maps-2-1.2.3-ab12cd', 'maps', others)).toBe(false);
  expect(isReleaseOf('source-maps-2-1.0', 'maps', others)).toBe(false);
  expect(isReleaseOf('mapsy-1.0-ab12cd', 'maps', others)).toBe(false);
  expect(isReleaseOf('maps-2-1.2.3-ab12cd', 'maps-2', ['maps'])).toBe(true);
});

test('a renamed app finds its own resources', async () => {
  const { renameTable } = await import('../engine/axml');
  const pkg = (id: number, name: string) => {
    const b = Buffer.alloc(288);
    b.writeUInt16LE(0x0200, 0);
    b.writeUInt16LE(288, 2);
    b.writeUInt32LE(288, 4);
    b.writeUInt32LE(id, 8);
    b.write(name, 12, 'utf16le');
    return b;
  };
  const head = Buffer.alloc(12);
  head.writeUInt16LE(0x0002, 0);
  head.writeUInt16LE(12, 2);
  head.writeUInt32LE(2, 8);
  const table = Buffer.concat([head, pkg(0x7f, 'app.morphe.android.youtube'), pkg(0x7e, 'com.other')]);
  table.writeUInt32LE(table.length, 4);
  const out = renameTable(table, 'app.morphe.android.youtube', 'a.b')!;
  expect(out).toEqual(Buffer.concat([table.subarray(0, 12), pkg(0x7f, 'a.b'), pkg(0x7e, 'com.other')]));
  expect(renameTable(table, 'com.missing', 'a.b')).toBeNull();
});

test('clones are renamed by the patcher, and the store uses the name that came out', async () => {
  const { brandWithPatches } = await import('../engine/build');
  const { finalPackage } = await import('../shared/store');
  const any = (name: string, ...keys: string[]) => ({ name, packages: null, options: keys.map((key) => ({ key })) });
  const index = { patches: [any('Clone app', 'packageName', 'updatePermissions', 'updateProviders'), any('Change package name', 'Package name', 'Update permissions', 'Update providers'), any('Custom branding')] } as any;
  const app = { tool: 'morphe', packageName: 'com.google.android.youtube', customize: { packageName: 'com.google.android.youtube.clone' } } as any;
  // Custom branding has nothing to do here and is left out; the clone must not be lost with it
  const selected: any[] = [{ name: 'Custom branding', options: {} }];
  expect((await brandWithPatches(app, index, selected)).packageName).toBe(true);
  expect(selected).toEqual([{ name: 'Clone app', options: { packageName: 'com.google.android.youtube.clone', updatePermissions: true, updateProviders: true } }]);
  const other: any[] = [];
  await brandWithPatches({ ...app, tool: 'revanced' }, index, other);
  expect(other.map((x) => x.name)).toEqual(['Change package name']);
  const built = (apk: string) => finalPackage(app, { current: { apk } } as any);
  expect(built('app.morphe.com.google.android.youtube.clone_1558_ab12cd.apk')).toBe('app.morphe.com.google.android.youtube.clone');
  expect(built('com.a_b.c_7_0f0f0f.apk')).toBe('com.a_b.c');
  expect(finalPackage(app, {} as any)).toBe('com.google.android.youtube.clone');
});
