// The store is shown by Relevance itself, straight from the public files in a user's repository.
// GitHub Pages only serves the F-Droid repository (and redirects old store links here).
import type { AppConfig, AppState, RelevanceConfig } from './types';

/** Stores taken down after a valid complaint ("owner/repo", lower case). */
export const BLOCKED_STORES: string[] = [];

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

export function finalPackage(app: AppConfig, st: AppState) {
  return app.customize?.packageName || st.current?.apk.split('_')[0] || app.packageName;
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
