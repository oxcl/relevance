import DOMPurify from 'dompurify';
import type { AppConfig, AppState, RelevanceConfig } from '$shared/types';
import { BLOCKED_STORES, isRepoName } from '$shared/store';
import { companionIcon } from '$shared/companions';
import { appIconUrl, data, gh, session, proxied } from './store.svelte';

export interface StoreData {
  repo: string;
  config: RelevanceConfig;
  apps: { app: AppConfig; st: AppState }[];
  /** Only visible to its owner. Its images need the owner's token, so they are read up front. */
  private?: boolean;
  assets?: Record<string, string | null>;
}

const raw = (repo: string, path: string) => `https://raw.githubusercontent.com/${repo}/HEAD/${path.split('/').map(encodeURIComponent).join('/')}`;
const cache = new Map<string, StoreData>();

export const isOwn = (repo: string) => session.status === 'ready' && session.repo?.toLowerCase() === repo.toLowerCase();

const published = (config: RelevanceConfig, states: Record<string, AppState | null>) =>
  config.apps.flatMap((app) => {
    const st = states[app.id];
    return st?.releases?.length && st.current ? [{ app, st }] : [];
  });

/** A store from its repository's public files. Never sends the visitor's GitHub token. */
export async function loadStore(repo: string, appId?: string): Promise<StoreData | null> {
  if (!isRepoName(repo) || BLOCKED_STORES.includes(repo.toLowerCase())) return null;
  if (isOwn(repo) && data.config) {
    const store: StoreData = { repo: session.repo!, config: data.config, apps: published(data.config, data.states) };
    if (session.repoInfo?.private) {
      store.private = true;
      store.assets = {};
      const shots = store.apps.find((a) => a.app.id === appId)?.app.listing?.screenshots || [];
      await Promise.all([
        ...store.apps.map(async ({ app }) => (store.assets![app.id] = await appIconUrl(app).catch(() => null))),
        ...shots.filter((s) => !/^https?:/.test(s)).map(async (s) => (store.assets![s] = await gh().readBlobUrl(store.repo, s).catch(() => null))),
      ]);
    }
    return store;
  }
  const hit = cache.get(repo.toLowerCase());
  if (hit) return hit;
  const get = async (path: string) => {
    const r = await fetch(raw(repo, path), { credentials: 'omit' });
    if (r.status === 404) return null;
    if (!r.ok) throw new Error(`GitHub answered ${r.status}`);
    return r.json();
  };
  const config: RelevanceConfig | null = await get('relevance.json');
  if (!config || !Array.isArray(config.apps)) return null;
  const states = Object.fromEntries(await Promise.all(config.apps.map(async (a) => [a.id, await get(`.relevance/state/${a.id}.json`).catch(() => null)])));
  const store = { repo, config, apps: published(config, states) };
  cache.set(repo.toLowerCase(), store);
  return store;
}

export function storeIcon({ repo, assets }: StoreData, app: AppConfig): string | null {
  if (assets) return assets[app.id] ?? null;
  const own = app.customize?.icon?.path;
  if (own) return `${raw(repo, own)}?v=${encodeURIComponent(app.updatedAt)}`;
  const u = app.iconUrl || companionIcon(app);
  return u ? imageUrl(repo, u) : null;
}
export const storeImage = ({ repo, assets }: StoreData, src: string) => assets?.[src] || imageUrl(repo, src);
function imageUrl(repo: string, src: string): string {
  return /^https?:/.test(src) ? proxied(src) : raw(repo, src);
}

/** Descriptions come from other people's repositories and are shown on our origin, so they are always sanitized. */
export function safeHtml(html: string): string {
  return DOMPurify.sanitize(html, { ALLOWED_TAGS: ['p', 'br', 'b', 'strong', 'i', 'em', 's', 'code', 'a', 'ul', 'ol', 'li', 'blockquote', 'h3', 'h4'], ALLOWED_ATTR: ['href'], ALLOWED_URI_REGEXP: /^https?:/i });
}
