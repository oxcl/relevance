// The user's Relevance repository, with their own GitHub login (gh or a token). Nothing goes through Relevance.
import { GitHubProvider } from '../app/src/lib/github';
import type { AppConfig, AppState, RelevanceConfig } from '../shared/types';
import { chooseTarget, patchSourceFor, sourceVersions } from '../engine/build';
import { BUILTIN_SOURCES, loadIndex } from '../engine/patches';
import { sortVersionsDesc, specificPatches, versionsFor } from '../shared/logic';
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

/** An app from the user's repository, or any package name, which then comes from APKPure. */
export async function appOrPackage(id: string): Promise<AppConfig> {
  const isPackage = /^[a-zA-Z]\w*(\.\w+)+$/.test(id);
  if (REPO || !isPackage) {
    const app = await findApp(id).catch((e) => {
      if (!isPackage) throw e;
      return null;
    });
    if (app) return app;
  }
  return { id, name: id, packageName: id, tool: 'none', patches: [], source: { type: 'apkpure', url: `https://apkpure.com/app/${id}` } } as unknown as AppConfig;
}

/** Newest version at the source that the community patches for this app support too, so both can be combined. */
async function communityVersion(app: AppConfig): Promise<string | null> {
  const lists = BUILTIN_SOURCES.filter((s) => s.tool !== 'lspatch').sort((a, b) => Number(b.id === app.patchSourceId) - Number(a.id === app.patchSourceId));
  for (const src of lists) {
    const index = await loadIndex(src);
    const supported = specificPatches(index, app.packageName).flatMap((p) => versionsFor(p, app.packageName) || []);
    if (!supported.length) continue;
    const offered = await sourceVersions(app).then((v) => v.versions || []);
    const hit = sortVersionsDesc(supported).find((v) => offered.includes(v));
    if (hit) return hit;
  }
  return null;
}

/** The version Relevance would build now, so a new patch is written against what it will be applied to. */
export async function patchedVersion(id: string): Promise<string | null> {
  const cfg = REPO ? await config().catch(() => null) : null;
  const app = cfg?.apps.find((x) => x.id === id || x.packageName === id);
  if (!cfg || !app) return communityVersion(await appOrPackage(id));
  if (app.tool === 'lspatch') return null;
  const src = patchSourceFor(cfg, app);
  const index = src ? await loadIndex(src) : null;
  const versions = await sourceVersions(app).then((v) => v.versions, () => null);
  return (await chooseTarget(app, index, versions, { appId: app.id, status: 'never', releases: [], history: [] })).target;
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

const started = new Map<string, number>();

/** How the newest build of an app went: waits while it runs. */
export async function buildStatus(appId: string, log: (l: string) => void): Promise<string> {
  const app = await findApp(appId);
  const gh = await github();
  const mine = async () => (await gh.listRuns(REPO, { workflow: 'relevance-build.yml', perPage: 30 })).find((r: { appId?: string }) => r.appId === app.id);
  let run = await mine();
  // GitHub lists a new run a few seconds after it was started
  const since = started.get(app.id) || 0;
  for (let i = 0; i < 12 && (!run || Date.parse(run.createdAt) < since); i++) {
    if (!since) break;
    await new Promise((r) => setTimeout(r, 5000));
    run = await mine();
  }
  if (run && Date.parse(run.createdAt) < since) return 'GitHub has not started the new build yet. Call build_status again in a minute.';
  if (!run) return `${app.name} was never built in ${REPO}.`;
  let said = '';
  for (const end = Date.now() + 40 * 60_000; run.status !== 'completed' && Date.now() < end; ) {
    const step = (await gh.getJobs(REPO, run.id)).flatMap((j) => j.steps).find((s) => s.status === 'in_progress')?.name || run.status;
    if (step !== said) log(`${(said = step)}\n`);
    await new Promise((r) => setTimeout(r, 8000));
    run = await gh.getRun(REPO, run.id);
  }
  const base = (await config()).settings.relevanceUrl.replace(/\/$/, '');
  const page = `Build log: ${base}/builds/${run.id}`;
  if (run.status !== 'completed') return `The build of ${app.name} still runs after 40 minutes.\n${page}`;
  const st: AppState | null = await gh.readText(REPO, `.relevance/state/${app.id}.json`).then((f) => f && JSON.parse(f.text));
  if (run.conclusion !== 'success') {
    const why = st?.history?.find((h) => h.runId === run!.id)?.error;
    return `The last build of ${app.name} ended with "${run.conclusion}"${why ? `: ${why}` : '.'}\nThe store keeps ${st?.current?.version || 'nothing: there is no earlier build'}.\n${page}`;
  }
  const c = st?.current;
  return [
    `The last build of ${app.name} succeeded.`,
    ...(c ? [`In the store: ${c.version} (version code ${c.versionCode}), published ${c.date}, ${c.patches.length} patches${c.patchVersion ? ` with ${c.tool} ${c.patchVersion}` : ''}`, `APK: ${c.url}`] : []),
    `Store page: ${base}${storePath(REPO, app.id)}`,
    page,
  ].join('\n');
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
      ...Object.entries(v.sources).map(([f, content]) => ({ path: f === 'Patch.kt' ? `${dir}/${id}.kt` : `${dir}/${id}/${f}`, content })),
      { path: 'relevance.json', content: JSON.stringify(cfg, null, 2) + '\n' },
      ...(oldPath ? [{ path: oldPath, content: null }] : []),
    ],
    `Add patch "${v.build.patches[0]}" to ${app.name}`,
  );
  const base = cfg.settings.relevanceUrl.replace(/\/$/, '');
  if (!build) return `Added to ${app.name} in ${REPO}. It will be part of the next build.\n${base}/apps/${app.id}`;
  started.set(app.id, Date.now() - 10_000); // clocks differ a little
  await gh.dispatch(REPO, 'relevance-build.yml', { app: app.id, force: 'true', trigger: 'manual' });
  return `Added to ${app.name} in ${REPO}, and a build was started in GitHub Actions.\nCall build_status with app "${app.id}" to follow it, or open ${base}/builds\nStore page after it finishes: ${base}${storePath(REPO, app.id)}`;
}
