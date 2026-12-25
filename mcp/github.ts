// The user's Relevance repository, with their own GitHub login (gh or a token). Nothing goes through Relevance.
import { GitHubProvider } from '../app/src/lib/github';
import type { AppConfig, RelevanceConfig } from '../shared/types';
import { isRepoName, storePath } from '../shared/store';
import { exec } from './local';
import { slug, verifiedBuild } from './project';

export const REPO = process.argv.find((_, i, a) => a[i - 1] === '--repo') || process.env.RELEVANCE_REPO || '';

export async function github() {
  if (!isRepoName(REPO)) throw new Error('No Relevance repository configured. Add --repo owner/name to the MCP command (the Agent page in Relevance shows the exact command).');
  const token = process.env.GITHUB_TOKEN || process.env.GH_TOKEN || (await exec('gh', ['auth', 'token']).then((r) => (r.code ? '' : r.out.toString().trim()), () => ''));
  if (!token) throw new Error('Not signed in to GitHub. Ask the user to run `gh auth login`, or to set GITHUB_TOKEN for this MCP server.');
  return new GitHubProvider(token);
}

export async function config(): Promise<RelevanceConfig> {
  const f = await (await github()).readText(REPO, 'relevance.json');
  if (!f) throw new Error(`${REPO} has no relevance.json, so it isn't a Relevance repository (or this GitHub login can't read it).`);
  return JSON.parse(f.text);
}
export async function findApp(id: string): Promise<AppConfig> {
  const apps = (await config()).apps;
  const a = apps.find((x) => x.id === id) || apps.find((x) => x.packageName === id);
  if (!a) throw new Error(`No app "${id}" in Relevance. Available: ${apps.map((x) => x.id).join(', ') || 'none'}`);
  return a;
}

/** Put the patch into an app's configuration. Replaces an earlier version of the same patch. */
export function attachPatch(app: AppConfig, entry: { id: string; name: string; url: string; patchNames: string[] }, tool: 'revanced' | 'morphe') {
  if (app.tool !== 'none' && app.tool !== tool)
    throw new Error(`${app.name} is patched with ${app.tool}, and an app can only use one tool. Rewrite the patch for ${app.tool} (new_patch with tool "${app.tool}"), or ask the user to switch the app's tool in Relevance.`);
  if (app.tool === 'none') {
    app.tool = tool;
    app.patchSourceId = tool;
    app.patches = [];
  }
  app.customPatches = [...(app.customPatches || []).filter((c) => c.id !== entry.id), { ...entry, description: 'Written with an agent', enabled: true }];
  app.updatedAt = new Date().toISOString();
}

export async function publish(projectId: string, appId: string | undefined, build: boolean): Promise<string> {
  const v = verifiedBuild(projectId);
  const target = appId || v.project.appId;
  if (!target) throw new Error('This project was not opened from a Relevance app. Pass app, or ask the user to add the app in Relevance first.');
  const gh = await github();
  const cfg = await config();
  const app = cfg.apps.find((a) => a.id === target);
  if (!app) throw new Error(`No app "${target}" in Relevance.`);
  if (app.packageName !== v.project.packageName) throw new Error(`The patch is for ${v.project.packageName}, but ${app.name} is ${app.packageName}.`);
  const id = `agent-${slug(v.build.patches[0])}`;
  const dir = `.relevance/patches/${app.id}`;
  // the hash in the name keeps GitHub's cache from serving an older bundle
  const path = `${dir}/${id}-${v.bundleHash.slice(0, 10)}.${v.build.tool === 'morphe' ? 'mpp' : 'rvp'}`;
  const url = (p: string) => `https://raw.githubusercontent.com/${REPO}/HEAD/${p}`;
  const old = app.customPatches?.find((c) => c.id === id)?.url;
  const oldPath = old?.startsWith(url(dir)) && old !== url(path) ? old.slice(url('').length) : null;
  attachPatch(app, { id, name: v.build.patches[0], url: url(path), patchNames: v.build.patches }, v.build.tool);
  await gh.commit(
    REPO,
    [
      { path, content: new Uint8Array(v.bundle) },
      { path: `${dir}/${id}.kt`, content: v.source },
      { path: 'relevance.json', content: JSON.stringify(cfg, null, 2) + '\n' },
      ...(oldPath ? [{ path: oldPath, content: null }] : []),
    ],
    `Add patch "${v.build.patches[0]}" to ${app.name}`,
  );
  const base = cfg.settings.relevanceUrl.replace(/\/$/, '');
  if (!build) return `Added to ${app.name} in ${REPO}. It will be part of the next build.\n${base}/apps/${app.id}`;
  await gh.dispatch(REPO, 'relevance-build.yml', { app: app.id, force: 'true', trigger: 'manual' });
  return `Added to ${app.name} in ${REPO}, and a build was started in GitHub Actions.\nFollow it: ${base}/builds\nStore page after it finishes: ${base}${storePath(REPO, app.id)}`;
}
