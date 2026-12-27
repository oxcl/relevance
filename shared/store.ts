// The store is shown by Relevance itself, straight from the public files in a user's repository.
// GitHub Pages only serves the F-Droid repository (and redirects old store links here).
import type { AppConfig, AppState, RelevanceConfig } from './types';

/** Stores taken down after a valid complaint ("owner/repo", lower case). */
export const BLOCKED_STORES: string[] = [];

/** Earlier addresses of Relevance. Visitors and repositories that still use one are moved to the current site. */
export const SITE_URL = 'https://relevance.digga.pw';
export const RETIRED_URLS = ['https://relevance.cocoparrot-backend.workers.dev', 'https://relevance.intricate-machines.workers.dev'];
export const movedUrl = (stored: string | undefined, current: string): string | null =>
  RETIRED_URLS.includes((stored || '').replace(/\/+$/, '')) && current.startsWith('https://') && !RETIRED_URLS.includes(current) ? current : null;

export const isRepoName = (s: string) => /^[\w.-]+\/[\w.-]+$/.test(s) && !/(^|\/)\.\.?(\/|$)/.test(s);

export function storePath(repo: string, appId?: string) {
  return `/store/${repo}${appId ? `/${encodeURIComponent(appId)}` : ''}`;
}

export function pagesUrlFor(cfg: Pick<RelevanceConfig, 'settings'>, fullName: string): string {
  const domain = cfg.settings.store?.domain;
  if (domain) return `https://${domain.replace(/^https?:\/\//, '').replace(/\/$/, '')}`;
  const [owner, repo] = fullName.split('/');
  if (repo.toLowerCase() === `${owner.toLowerCase()}.github.io`) return `https://${repo.toLowerCase()}`;
  return `https://${owner.toLowerCase()}.github.io/${repo}`;
}

export function fdroidUrlFor(cfg: RelevanceConfig, fullName: string): string {
  const fp = cfg.settings.signing?.fingerprint?.replace(/[^0-9A-Fa-f]/g, '').toUpperCase();
  return `${pagesUrlFor(cfg, fullName)}/fdroid/repo${fp ? `?fingerprint=${fp}` : ''}`;
}

/** What the built app is really called: a patch may change the name that was asked for (Morphe puts "app.morphe." in front). */
export function finalPackage(app: AppConfig, st: AppState) {
  return st.current?.apk.match(/^(.+?)(?:_\d+_[0-9a-f]+)?\.apk$/)?.[1] || app.customize?.packageName || app.packageName;
}

/** Downloads may only point at releases of the very repository the store belongs to. */
export function releaseUrl(url: string | undefined, fullName: string): string | null {
  try {
    const u = new URL(url || '');
    const ok = u.origin === 'https://github.com' && u.pathname.toLowerCase().startsWith(`/${fullName.toLowerCase()}/releases/download/`);
    return ok ? u.href : null;
  } catch {
    return null;
  }
}

export function webUrl(url: string | undefined): string | null {
  try {
    const u = new URL(url || '');
    return u.protocol === 'https:' || u.protocol === 'http:' ? u.href : null;
  } catch {
    return null;
  }
}
