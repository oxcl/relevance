import type { AppConfig, AppState, Attention, BuildEntry, PatchDef, PatchIndex, Recipe, SelectedPatch, StepDef, ToolId } from './types';

/** Compare two version strings naturally. Returns >0 if a>b. */
export function compareVersions(a: string, b: string): number {
  const pa = String(a).replace(/^v/i, '').split(/[^0-9a-z]+/i).filter(Boolean);
  const pb = String(b).replace(/^v/i, '').split(/[^0-9a-z]+/i).filter(Boolean);
  const n = Math.max(pa.length, pb.length);
  for (let i = 0; i < n; i++) {
    const x = pa[i];
    const y = pb[i];
    if (x === undefined) return -1;
    if (y === undefined) return 1;
    const nx = /^\d+$/.test(x);
    const ny = /^\d+$/.test(y);
    if (nx && ny) {
      const d = Number(x) - Number(y);
      if (d !== 0) return d;
    } else if (nx !== ny) {
      return nx ? 1 : -1; // numbers sort above pre-release words
    } else {
      const c = x.localeCompare(y);
      if (c !== 0) return c;
    }
  }
  return 0;
}

export const sortVersionsDesc = (v: string[]) => [...new Set(v)].sort((a, b) => compareVersions(b, a));

/** Android takes any positive int; Play Store stops at 2100000000, so codes above that keep it from offering updates. */
export const MAX_CODE = 2147483647;
const ABOVE_PLAY = 2100000000;

/**
 * The version code a build is published with. Phones and F-Droid only take a build as an update when this number
 * rises, so it has to rise when only the patches changed, and also when a patch set it to the maximum for good.
 * `reinstall`: the last build used a number that can't be topped; the app has to be uninstalled once.
 */
export function nextVersionCode(patched: number, version: string, prev: { version: string; versionCode?: number } | null, now = Date.now()): { code: number; reinstall: boolean } {
  let code = patched > ABOVE_PLAY ? ABOVE_PLAY + Math.floor((now - Date.UTC(2026, 0, 1)) / 60000) : patched;
  if (!prev?.versionCode || compareVersions(version, prev.version) < 0) return { code, reinstall: false };
  if (code <= prev.versionCode && prev.versionCode < MAX_CODE) code = prev.versionCode + 1;
  return { code, reinstall: code < prev.versionCode };
}

/** Would an automatic update go back to an older app version? Android refuses to install that over the newer one. */
export function wouldDowngrade(st: AppState, target: string | null | undefined, hash: string, pin?: string | null): boolean {
  const cur = st.current && (st.current.sourceVersion ?? st.current.version);
  const plain = /^v?\d+(\.\d+)+$/i;
  return Boolean(!pin && cur && target && st.configHash === hash && plain.test(cur) && plain.test(target) && compareVersions(target, cur) < 0);
}
export const downgradeText = (name: string, target: string, st: AppState, tool: string) =>
  `The newest ${name} that ${tool} supports and the source offers is now ${target}, older than the ${st.current!.version} you have. Android doesn't install an older version over a newer one, so your last build stays. Updates resume by themselves once a newer version fits. To move to ${target} now, press Rebuild and uninstall the app before installing it.`;

/** Tags are "app-version-hash", and "source-app-version" for uploads. "maps" must not take those of "maps-2" along. */
export function isReleaseOf(tag: string, app: string, others: string[]): boolean {
  const t = tag.replace(/^source-/, '');
  return t.startsWith(`${app}-`) && !others.some((o) => o.startsWith(`${app}-`) && t.startsWith(`${o}-`));
}

/** What a build attempt depends on; a failed one is only worth repeating when this changes. */
export const attemptKey = (target: string | null | undefined, available: string[] | null, patchVersion: string | undefined, hash: string) =>
  [target ?? '', available && target ? available.includes(target) : '', patchVersion ?? '', hash].join('|');

/** For people who use a store: why its app isn't getting an update. */
export function heldBackText(kind: Attention['kind']): string {
  if (kind === 'build-failed') return 'An update is available but its build is failing. This is the last good build.';
  if (kind === 'signature-changed') return "An update was held back because it isn't signed by the app's usual developer key. This is the last good build.";
  if (kind === 'selection-changed') return 'An update changed the patch selection, and the owner is reviewing it.';
  if (kind === 'check-failed') return "The app's source can't be reached at the moment, so updates may be late.";
  return "There is no newer version that the patches support and the app's source offers. This is the last good build.";
}

export interface TargetResult {
  /** newest version supported by all selected patches, or null when any version works */
  supported: string[] | null;
  /** the chosen version among available ones */
  target: string | null;
  reason: string;
  conflict?: boolean;
}

/** Patches that apply to a package (including universal ones). */
export function patchesForPackage(index: PatchIndex | null | undefined, pkg: string): PatchDef[] {
  if (!index) return [];
  return index.patches.filter(
    (p) => p.packages === null || p.packages.length === 0 || p.packages.some((c) => c.packageName === pkg),
  );
}

export function specificPatches(index: PatchIndex | null | undefined, pkg: string): PatchDef[] {
  if (!index) return [];
  return index.patches.filter((p) => p.packages?.some((c) => c.packageName === pkg));
}

/** The tool that a link to a patch file is for, when its ending says so. */
export function bundleTool(url: string): 'morphe' | 'revanced' | null {
  const path = url.replace(/[?#].*$/, '');
  return /\.mpp$/i.test(path) ? 'morphe' : /\.rvp$/i.test(path) ? 'revanced' : null;
}

/** Patch names are only unique per package, so always look them up with the package. */
export function findPatch(index: PatchIndex | null | undefined, name: string, pkg: string): PatchDef | undefined {
  if (!index) return undefined;
  let same = index.patches.filter((p) => p.name === name);
  // "Save to watch later" once became "Save to Watch later"
  if (!same.length) same = index.patches.filter((p) => p.name.toLowerCase() === name.toLowerCase());
  return (
    same.find((p) => p.packages?.some((c) => c.packageName === pkg)) ||
    same.find((p) => !p.packages || p.packages.length === 0) ||
    same[0]
  );
}

/** Patches that got a new name. Not taken over silently: a rename can come with something the owner has to do. */
const RENAMED: Record<string, { to: string; note: string }> = {
  'GmsCore support': { to: 'MicroG support', note: 'It now needs MicroG-RE 8, a separate app: install that on your phone before you update, or the app will not start properly.' },
};
export function renamedPatch(index: PatchIndex | null | undefined, name: string, pkg: string) {
  const r = RENAMED[name];
  return r && !findPatch(index, name, pkg) && findPatch(index, r.to, pkg) ? r : null;
}
export function missingText(index: PatchIndex, missing: string[], pkg: string): string {
  const notes = missing.flatMap((n) => {
    const r = renamedPatch(index, n, pkg);
    return r ? [` "${n}" is now called "${r.to}". ${r.note}`] : [];
  });
  return `Patches you picked are no longer offered by ${index.name} ${index.version}: ${missing.join(', ')}.${notes.join('')}`;
}

export function versionsFor(p: PatchDef, pkg: string): string[] | null {
  if (!p.packages || p.packages.length === 0) return null;
  // a patch can name an app twice, for an old and a new kind of it
  const mine = p.packages.filter((c) => c.packageName === pkg);
  if (!mine.length) return [];
  return mine.every((c) => c.versions?.length) ? [...new Set(mine.flatMap((c) => c.versions!))] : null;
}

/**
 * Some lists have one set of patches for old versions of an app and another for new ones. Of patches without a version in
 * common, this leaves those for the newest version that at least half as many patches fit as the best one.
 */
export function together(patches: PatchDef[], pkg: string): PatchDef[] {
  const n = new Map<string, number>();
  const known = patches.map((p) => ({ p, v: versionsFor(p, pkg) }));
  for (const { v } of known) for (const x of v || []) n.set(x, (n.get(x) || 0) + 1);
  const most = Math.max(0, ...n.values());
  if (most === known.filter((k) => k.v).length) return patches;
  const best = sortVersionsDesc([...n.keys()]).find((x) => n.get(x)! * 2 >= most)!;
  return known.filter(({ v }) => !v || v.includes(best)).map(({ p }) => p);
}

/** Newest version that the tool supports for this package at all. */
export function newestSupported(index: PatchIndex | null | undefined, pkg: string): string | null {
  const all: string[] = [];
  for (const p of specificPatches(index, pkg)) {
    const v = versionsFor(p, pkg);
    if (v) all.push(...v);
  }
  return all.length ? sortVersionsDesc(all)[0] : null;
}

/**
 * Pick the newest app version that ALL selected patches support (not the absolute latest).
 * `available` is the list of versions the source can deliver (null = only "latest" is possible).
 */
export function pickTarget(
  index: PatchIndex | null | undefined,
  pkg: string,
  selected: SelectedPatch[],
  available: string[] | null,
  pin?: string | null,
): TargetResult {
  if (pin) return { supported: null, target: pin, reason: `Pinned to ${pin}` };
  let set: string[] | null = null;
  for (const s of selected) {
    const def = findPatch(index, s.name, pkg);
    if (!def) continue;
    const v = versionsFor(def, pkg);
    if (v === null) continue;
    set = set === null ? [...v] : set.filter((x) => v.includes(x));
  }
  if (set !== null && set.length === 0) {
    return { supported: [], target: null, reason: 'The selected patches have no app version in common', conflict: true };
  }
  if (set === null) {
    const latest = available?.length ? sortVersionsDesc(available)[0] : null;
    return { supported: null, target: latest, reason: 'Selected patches work with any version — using the latest' };
  }
  const supported = sortVersionsDesc(set);
  if (!available) {
    return { supported, target: supported[0], reason: `Newest version supported by all selected patches` };
  }
  const avail = available.map(String);
  const hit = supported.find((v) => avail.includes(v));
  if (!hit) {
    return {
      supported,
      target: supported[0],
      reason: `Version ${supported[0]} is supported but the source may not provide it`,
    };
  }
  return { supported, target: hit, reason: 'Newest version supported by all selected patches' };
}

/** Does the app need to be decompiled / re-signed at all? */
export function needsRebuild(app: Pick<AppConfig, 'tool' | 'patches' | 'customPatches' | 'customize' | 'name'>): boolean {
  if (app.tool !== 'none') return true;
  const c = app.customize || {};
  return Boolean(c.name || c.packageName || c.icon);
}

export function buildSteps(app: Pick<AppConfig, 'tool' | 'patches' | 'customPatches' | 'customize' | 'name'>): StepDef[] {
  const toolName: Record<ToolId, string> = { revanced: 'ReVanced', morphe: 'Morphe', lspatch: 'LSPatch', none: '' };
  const steps: StepDef[] = [
    { id: 'plan', title: 'Plan', subtitle: 'Resolve version and patches' },
    { id: 'fetch', title: 'Fetch APK', subtitle: 'Download from the source' },
  ];
  if (!needsRebuild(app)) {
    steps.push({ id: 'publish', title: 'Publish', subtitle: 'Release with the original signature' });
    steps.push({ id: 'site', title: 'Publish to F-Droid repo', subtitle: 'Update the F-Droid index' });
    return steps;
  }
  if (app.tool !== 'none') {
    steps.push({
      id: 'patch',
      title: `Patch with ${toolName[app.tool]}`,
      subtitle: app.tool === 'lspatch' ? 'Embed Xposed modules' : `Apply ${app.patches.length + (app.customPatches || []).filter((c) => c.enabled).length} patches`,
    });
  }
  const c = app.customize || {};
  if (c.name || c.packageName || c.icon) {
    steps.push({ id: 'customize', title: 'Decompile & customize', subtitle: 'Name, package and icon' });
  }
  steps.push({ id: 'sign', title: 'Sign', subtitle: 'Sign with your repository key' });
  steps.push({ id: 'publish', title: 'Publish', subtitle: 'Create the GitHub release' });
  steps.push({ id: 'site', title: 'Publish to F-Droid repo', subtitle: 'Update the F-Droid index' });
  return steps;
}

/** Stable hash of everything that influences a build. */
export async function configHash(app: AppConfig): Promise<string> {
  const relevant = {
    source: app.source,
    tool: app.tool,
    patchSourceId: app.patchSourceId,
    patches: [...app.patches].sort((a, b) => a.name.localeCompare(b.name)),
    customPatches: app.customPatches.filter((c) => c.enabled),
    customize: app.customize,
    pin: app.pin ?? null,
  };
  const data = new TextEncoder().encode(stableStringify(relevant));
  const digest = await crypto.subtle.digest('SHA-256', data);
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('').slice(0, 16);
}

export function stableStringify(v: unknown): string {
  if (v === null || typeof v !== 'object') return JSON.stringify(v ?? null);
  if (Array.isArray(v)) return `[${v.map(stableStringify).join(',')}]`;
  const o = v as Record<string, unknown>;
  return `{${Object.keys(o)
    .filter((k) => o[k] !== undefined)
    .sort()
    .map((k) => `${JSON.stringify(k)}:${stableStringify(o[k])}`)
    .join(',')}}`;
}

export function slugify(s: string): string {
  return (
    s
      .toLowerCase()
      .normalize('NFKD')
      .replace(/[^a-z0-9]+/g, '-')
      .replace(/^-+|-+$/g, '')
      .slice(0, 40) || 'app'
  );
}

export function isValidPackageName(p: string): boolean {
  return /^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$/.test(p);
}

// ---- recipes (shared via stores) --------------------------------------------------------

function b64urlEncode(bytes: Uint8Array): string {
  let s = '';
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}
function b64urlDecode(s: string): Uint8Array {
  const b = atob(s.replace(/-/g, '+').replace(/_/g, '/'));
  return Uint8Array.from(b, (c) => c.charCodeAt(0));
}

export function encodeRecipe(r: Recipe): string {
  return b64urlEncode(new TextEncoder().encode(JSON.stringify(r)));
}
export function decodeRecipe(s: string): Recipe | null {
  try {
    const r = JSON.parse(new TextDecoder().decode(b64urlDecode(s)));
    if (r && r.v === 1 && r.source && r.tool) return r as Recipe;
  } catch {}
  return null;
}

export function recipeFromApp(app: AppConfig, patchSource?: { tool: any; name: string; url: string }): Recipe {
  return {
    v: 1,
    name: app.name,
    packageName: app.packageName,
    source: app.source.type === 'upload' ? { ...app.source } : { ...app.source },
    tool: app.tool,
    patchSource,
    patches: app.patches,
    customPatches: app.customPatches,
    customize: {
      name: app.customize.name,
      packageName: app.customize.packageName,
      iconEdit: app.customize.icon?.mode === 'edit' ? app.customize.icon.edit : undefined,
    },
  };
}

export const CATEGORIES = [
  'Connectivity',
  'Development',
  'Games',
  'Graphics',
  'Internet',
  'Money',
  'Multimedia',
  'Navigation',
  'Phone & SMS',
  'Reading',
  'Science & Education',
  'Security',
  'Sports & Health',
  'System',
  'Theming',
  'Time',
  'Writing',
  'Video & Audio',
  'Social',
];

export function formatBytes(n: number | undefined): string {
  if (!n && n !== 0) return '—';
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`;
  return `${(n / 1024 / 1024).toFixed(1)} MB`;
}

/**
 * Patches that swap the launcher icon for the patcher's own branding (Morphe's "M", ReVanced's logo).
 * They are never part of the recommended set: patched apps keep their own icon unless the user picks one.
 */
export const ICON_REPLACING_PATCHES = ['Custom branding'];
export const replacesIcon = (name: string) => ICON_REPLACING_PATCHES.includes(name);
export const isRecommended = (p: Pick<PatchDef, 'name' | 'default'>) => p.default !== false && !replacesIcon(p.name);

// ------------------------------------------------------------------ trying other versions after a failed build

export interface Tried {
  version: string;
  /** the build worked */
  ok: boolean;
  /** how many of the patches fitted, when that was the trouble */
  fit?: number;
  of?: number;
}
/** What became of each version, by its newest build. Same rules as in the Android app (Versions.kt). */
export function triedVersions(history: BuildEntry[]): Tried[] {
  const out = new Map<string, Tried>();
  for (const h of [...history].sort((a, b) => (a.at < b.at ? 1 : -1))) {
    if (!h.version || out.has(h.version) || (h.status !== 'success' && h.status !== 'failure')) continue;
    const m = h.status === 'failure' && h.error?.match(/^(\d+) of (\d+) patches were not applied/);
    out.set(h.version, { version: h.version, ok: h.status === 'success', ...(m ? { fit: +m[2] - +m[1], of: +m[2] } : {}) });
  }
  return [...out.values()];
}

/** Does a failed build look like the patches and the version don't go together? */
export const versionSuspected = (att: Attention | null | undefined) =>
  att?.kind === 'build-failed' && (att.suspect ? att.suspect === 'version' : (att.details || []).some((d) => /patches were not applied/.test(d)));

/**
 * The version to try next. Patches are made with an app that is out at that time, so the search starts at the newest
 * version from before the patches and goes back about a week with every failure. One that worked beats every guess.
 */
export function guessVersion(versions: string[], dates: Record<string, string> | undefined, releasedAt: string | undefined, tried: Tried[]): string | null {
  const sorted = sortVersionsDesc(versions);
  const worked = sorted.find((v) => tried.some((t) => t.ok && t.version === v));
  if (worked) return worked;
  const failed = new Set(tried.map((t) => t.version));
  const day = (v: string) => Date.parse(dates?.[v] || '');
  const from = Date.parse(releasedAt || '');
  if (from && sorted.some((v) => day(v) <= from)) {
    const before = sorted.filter((v) => failed.has(v) && day(v) <= from).map(day);
    const limit = before.length ? Math.min(...before) - 7 * 86400_000 : from;
    return sorted.find((v) => !failed.has(v) && day(v) <= limit) || null;
  }
  const lowest = sorted.filter((v) => failed.has(v)).pop();
  return sorted.find((v) => !failed.has(v) && (!lowest || compareVersions(v, lowest) < 0)) || null;
}
