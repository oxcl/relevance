// Apps that a patched app needs next to it. Google apps patched for non-root use rely on MicroG
// (GmsCore) for sign-in, notifications and casting.
import type { AppConfig, RelevanceConfig } from './types';

export interface Companion {
  id: string;
  name: string;
  packageName: string;
  source: AppConfig['source'];
  summary: string;
  why: string;
  iconUrl: string;
}

// MicroG-RE only ships vector drawables since version 8, which neither browsers nor F-Droid can show
const MICROG_RE_ICON = 'https://relevance.digga.pw/companions/microg-re.png';
const GMSCORE_ICON = 'https://raw.githubusercontent.com/ReVanced/GmsCore/main/play-services-core/src/main/res/mipmap-xxxhdpi/ic_app.png';
/** Stores made before that still have the old address in their files. */
const GONE = /^https:\/\/raw\.githubusercontent\.com\/MorpheApp\/MicroG-RE\/.*\/ic_app\.png$/;

// Morphe's MicroG has had its own package name since version 8
const MORPHE_MICROG = 'app.morphe.android.gms';
const REVANCED_MICROG = 'app.revanced.android.gms';

export function companionFor(app: Pick<AppConfig, 'tool' | 'patches' | 'packageName' | 'name'>): Companion | null {
  // Morphe calls it "MicroG support" since its 2.x patches
  if (!app.patches.some((p) => p.name === 'GmsCore support' || p.name === 'MicroG support')) return null;
  const why = `${app.name} patched without root can't use Google Play services, so it needs MicroG for sign-in, notifications and casting.`;
  if (app.tool === 'morphe')
    return {
      id: 'microg-re',
      name: 'MicroG-RE',
      packageName: MORPHE_MICROG,
      source: { type: 'github', url: 'https://github.com/MorpheApp/MicroG-RE', assetPattern: '^microg-[\\w.]+\\.apk$' },
      summary: "Morphe's MicroG build, so patched Google apps can sign in.",
      iconUrl: MICROG_RE_ICON,
      why,
    };
  if (app.tool === 'revanced')
    return {
      id: 'revanced-gmscore',
      name: 'ReVanced GmsCore',
      packageName: REVANCED_MICROG,
      source: { type: 'github', url: 'https://github.com/ReVanced/GmsCore', assetPattern: '^app\\.revanced\\.android\\.gms-[\\w.]+-signed\\.apk$' },
      summary: "ReVanced's MicroG build, so patched Google apps can sign in.",
      iconUrl: GMSCORE_ICON,
      why,
    };
  return null;
}

/** The companion the user should still add, or null when it's not needed or already in the store. */
export function missingCompanion(cfg: RelevanceConfig | null | undefined, app: Parameters<typeof companionFor>[0]): Companion | null {
  const c = companionFor(app);
  if (!c || !cfg) return c;
  return cfg.apps.some((a) => (a.customize?.packageName || a.packageName) === c.packageName || a.source.url === c.source.url) ? null : c;
}

export function companionApp(c: Companion, takenIds: string[]): AppConfig {
  const now = new Date().toISOString();
  let id = c.id;
  for (let n = 2; takenIds.includes(id); n++) id = `${c.id}-${n}`;
  return {
    id,
    name: c.name,
    packageName: c.packageName,
    iconUrl: c.iconUrl,
    source: c.source,
    tool: 'none',
    patches: [],
    customPatches: [],
    pin: null,
    customize: {},
    listing: { summary: c.summary, description: `<p>${c.summary}</p><p>${c.why}</p>`, category: 'System', website: c.source.url, screenshots: [] },
    enabled: true,
    createdAt: now,
    updatedAt: now,
  };
}

/** The icon from the app's source. Companion apps added before they carried one, or whose icon has moved, get the known one. */
export function sourceIcon(app: Pick<AppConfig, 'source' | 'iconUrl'>): string | undefined {
  if (app.iconUrl && !GONE.test(app.iconUrl)) return app.iconUrl;
  if (/MorpheApp\/MicroG-RE/i.test(app.source.url)) return MICROG_RE_ICON;
  if (/ReVanced\/GmsCore/i.test(app.source.url)) return GMSCORE_ICON;
  return undefined;
}
