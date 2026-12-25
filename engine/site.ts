// Generates the user's F-Droid repository into _site/ (GitHub Pages)
import { companionIcon } from '../shared/companions';
import { copyFileSync, existsSync, mkdirSync, readdirSync, rmSync, statSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import type { AppConfig } from '../shared/types';
import { formatBytes } from '../shared/logic';
import { finalPackage, pagesUrlFor, storePath } from '../shared/store';
import { download, env, info, loadConfig, loadState, log, ok, REPO, run, warn } from './util';

const OUT = '_site';
const KEEP_IN_FDROID = Number(env.RELEVANCE_FDROID_KEEP || 3);

const esc = (s: unknown) =>
  String(s ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');

export function redirect(to: string, title: string) {
  return `<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>${esc(title)}</title><meta name="robots" content="noindex"><link rel="canonical" href="${esc(to)}">
<meta http-equiv="refresh" content="0; url=${esc(to)}"></head>
<body style="font:16px system-ui;padding:40px;background:#fcf2e6;color:#3b281c"><p>This store has moved: <a href="${esc(to)}">${esc(to)}</a></p></body></html>
`;
}

function sanitizeHtml(html: string): string {
  // allow a tiny safe subset (the editor in Relevance only produces these)
  return html
    .replace(/<\s*(script|style|iframe|object|embed)[^>]*>[\s\S]*?<\s*\/\s*\1\s*>/gi, '')
    .replace(/\son\w+="[^"]*"/gi, '')
    .replace(/javascript:/gi, '')
    .replace(/<(?!\/?(p|br|b|strong|i|em|s|code|a|ul|ol|li|blockquote|h3|h4)\b)[^>]+>/gi, '');
}

function htmlToFdroid(html: string): string {
  return sanitizeHtml(html)
    .replace(/<\/?(h3|h4)>/g, (t) => (t.startsWith('</') ? '</b></p>' : '<p><b>'))
    .replace(/<s>|<\/s>|<\/?code>/g, '');
}

function displayName(app: AppConfig) {
  return app.customize?.name || app.name;
}
export async function buildSite() {
  const cfg = loadConfig();
  const url = pagesUrlFor(cfg, REPO);
  rmSync(OUT, { recursive: true, force: true });
  mkdirSync(OUT, { recursive: true });
  const fd = 'fdroid-work';
  rmSync(fd, { recursive: true, force: true });
  mkdirSync(`${fd}/repo`, { recursive: true });
  mkdirSync(`${fd}/metadata`, { recursive: true });

  const apps = cfg.apps.map((a) => ({ app: a, st: loadState(a.id) })).filter(({ st }) => st.releases?.length);
  info(`Publishing ${apps.length} app(s) → ${url}`);

  // ---- F-Droid repository
  for (const { app, st } of apps) {
    const pkg = finalPackage(app, st);
    for (const r of st.releases.slice(0, KEEP_IN_FDROID)) {
      try {
        await download(r.url, `${fd}/repo/${r.apk}`, REPO && env.GITHUB_TOKEN ? {} : {});
      } catch (e: any) {
        warn(`Skipping ${r.apk}: ${e.message}`);
      }
    }
    const warnText =
      cfg.settings.notifications?.fdroid && st.attention
        ? `<p><b>⚠ ${esc(
            st.attention.kind === 'build-failed'
              ? 'An update is available but the build is failing — check it out in Relevance.'
              : st.attention.kind === 'signature-changed'
                ? "An update was held back: the downloaded app isn't signed by its usual developer key."
                : 'An update changed what you picked — review it in Relevance.',
          )}</b></p>`
        : '';
    const desc = warnText + htmlToFdroid(app.listing?.description || `<p>${esc(app.listing?.summary || app.name)}</p>`);
    const patches = st.current?.patches?.length ? `<p><b>Patches applied</b></p><ul>${st.current.patches.map((p) => `<li>${esc(p)}</li>`).join('')}</ul>` : '';
    const yml = [
      `Categories:`,
      `  - ${JSON.stringify(app.listing?.category || 'System')}`,
      `License: Unknown`,
      `Name: ${JSON.stringify(displayName(app))}`,
      `Summary: ${JSON.stringify((app.listing?.summary || displayName(app)).slice(0, 80))}`,
      `Description: ${JSON.stringify(desc + patches)}`,
      ...(app.listing?.website ? [`WebSite: ${JSON.stringify(app.listing.website)}`] : []),
      `AuthorName: ${JSON.stringify(REPO.split('/')[0])}`,
      `AutoName: ${JSON.stringify(displayName(app))}`,
      '',
    ].join('\n');
    writeFileSync(`${fd}/metadata/${pkg}.yml`, yml);
    const loc = `${fd}/metadata/${pkg}/en-US`;
    mkdirSync(`${loc}/phoneScreenshots`, { recursive: true });
    await assetTo(app.customize?.icon?.path || app.iconUrl || companionIcon(app), `${loc}/icon.png`);
    let i = 1;
    for (const s of app.listing?.screenshots || []) await assetTo(s, `${loc}/phoneScreenshots/${i++}.png`);
  }

  const ksB64 = env.RELEVANCE_KEYSTORE;
  if (ksB64) {
    writeFileSync(`${fd}/keystore.p12`, Buffer.from(ksB64, 'base64'));
    const title = cfg.settings.store?.title || `${REPO.split('/')[0]}'s apps`;
    if (await assetTo(`${cfg.settings.relevanceUrl}/icon-512.png`, `${fd}/repo/icons/icon.png`)) copyFileSync(`${fd}/repo/icons/icon.png`, `${fd}/icon.png`);
    else warn('Could not download the repository icon');
    writeFileSync(
      `${fd}/config.yml`,
      [
        `repo_url: ${url}/fdroid/repo`,
        `repo_name: ${JSON.stringify(title)}`,
        `repo_icon: icon.png`,
        `repo_description: ${JSON.stringify(cfg.settings.store?.description || 'Apps built with Relevance.')}`,
        `archive_older: 0`,
        `keystore: keystore.p12`,
        `keystorepass: ${JSON.stringify(env.RELEVANCE_KEYSTORE_PASSWORD || '')}`,
        `keypass: ${JSON.stringify(env.RELEVANCE_KEYSTORE_PASSWORD || '')}`,
        `repo_keyalias: ${JSON.stringify(cfg.settings.signing?.alias || env.RELEVANCE_KEY_ALIAS || 'relevance')}`,
        `keydname: "CN=Relevance"`,
        `make_current_version_link: false`,
        '',
      ].join('\n'),
    );
    try {
      await run('fdroid', ['update', '--pretty', '--use-date-from-apk', '--create-metadata'], { cwd: fd });
      rmSync(`${fd}/keystore.p12`);
      mkdirSync(`${OUT}/fdroid`, { recursive: true });
      await run('cp', ['-r', `${fd}/repo`, `${OUT}/fdroid/repo`], { quiet: true });
      ok('F-Droid repository index signed and generated');
    } catch (e: any) {
      warn(`F-Droid index generation failed: ${e.message}`);
    }
  } else {
    warn('No signing key available — skipping the F-Droid repository');
  }

  // ---- the store itself lives in Relevance; links to the old static store keep working
  const store = `${cfg.settings.relevanceUrl.replace(/\/$/, '')}${storePath(REPO)}`;
  for (const { app } of apps) {
    mkdirSync(`${OUT}/apps/${app.id}`, { recursive: true });
    writeFileSync(`${OUT}/apps/${app.id}/index.html`, redirect(`${store}/${encodeURIComponent(app.id)}`, displayName(app)));
  }
  const title = cfg.settings.store?.title || 'My apps';
  writeFileSync(`${OUT}/index.html`, redirect(store, title));
  writeFileSync(`${OUT}/404.html`, redirect(store, title));
  writeFileSync(`${OUT}/.nojekyll`, '');
  log(`Store: ${store}`);
  const total = dirSize(OUT);
  ok(`F-Droid repository published (${formatBytes(total)})`);
}

function dirSize(d: string): number {
  let n = 0;
  for (const f of readdirSync(d, { withFileTypes: true })) {
    const p = join(d, f.name);
    n += f.isDirectory() ? dirSize(p) : statSync(p).size;
  }
  return n;
}

async function assetTo(src: string | undefined, dest: string): Promise<boolean> {
  if (!src) return false;
  try {
    mkdirSync(join(dest, '..'), { recursive: true });
    if (/^https?:/.test(src)) await download(src, dest);
    else if (existsSync(src)) copyFileSync(src, dest);
    else return false;
    return true;
  } catch {
    return false;
  }
}

