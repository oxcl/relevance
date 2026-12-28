import { writeFileSync, mkdirSync } from 'node:fs';
import type { AppConfig, Attention, PatchSource, RelevanceConfig } from '../shared/types';
import { attemptKey, configHash, downgradeText, findPatch, missingText, wouldDowngrade } from '../shared/logic';
import { resolveSource, sourceAutoUpdates, getDownload } from '../shared/sources';
import { chooseTarget, patchSourceFor, sourceDownload, sourceVersions } from './build';
import { notify, resolveIssues } from './notify';
import { BUILTIN_SOURCES, INDEX_BASE, indexSource, loadIndex } from './patches';
import { env, ghApi, info, loadConfig, loadState, log, ok, putFile, REPO, shortErr, updateState, warn } from './util';

export async function indexCustomSources() {
  const cfg = loadConfig();
  for (const src of cfg.patchSources.filter((s) => !s.builtin)) {
    try {
      info(`Indexing ${src.name}`);
      const idx = await indexSource(src);
      await putFile(`.relevance/index/${src.id}.json`, () => JSON.stringify(idx, null, 1) + '\n', `relevance: index ${src.name} ${idx.version}`);
      mkdirSync('.relevance/index', { recursive: true });
      writeFileSync(`.relevance/index/${src.id}.json`, JSON.stringify(idx));
      ok(`${src.name}: ${idx.patches.length} patches (${idx.version})`);
    } catch (e) {
      warn(`Could not index ${src.name}: ${shortErr(e)}`);
    }
  }
}

/** Builtin indexes published by Relevance itself (runs in the Relevance repository). */
export async function indexBuiltin(outDir: string) {
  mkdirSync(outDir, { recursive: true });
  for (const src of BUILTIN_SOURCES) {
    try {
      const idx = await indexSource(src as PatchSource);
      writeFileSync(`${outDir}/${src.id}.json`, JSON.stringify(idx));
      ok(`${src.name}: ${idx.patches.length} entries (${idx.version})`);
    } catch (e) {
      warn(`Could not index ${src.name}: ${shortErr(e)}`);
      // the index branch is replaced as a whole: the last good list is better than none
      const old = await fetch(`${INDEX_BASE}/${src.id}.json`).then((r) => (r.ok ? r.text() : null)).catch(() => null);
      if (old) writeFileSync(`${outDir}/${src.id}.json`, old);
    }
  }
}

const GIVE_UP_AFTER = 3; // failed builds of the same thing; the first repeats catch passing network trouble
const TELL_AFTER = 3 * 864e5; // how long looking for updates may fail before the owner hears about it

/** Keep the last build and tell the owner why, once per problem. */
async function hold(cfg: RelevanceConfig, app: AppConfig, kind: Attention['kind'], what: string, message: string, details?: string[]) {
  warn(`${app.name}: ${message}`);
  const notice = `${kind}:${what}`;
  if (loadState(app.id).notice === notice) return;
  const st = await updateState(
    app.id,
    (s) => {
      s.status = 'needs-review';
      s.notice = notice;
      s.attention = { kind, message, at: new Date().toISOString(), details };
    },
    `relevance: ${app.name} needs attention`,
  );
  await notify(cfg, app, st);
}

export async function checkUpdates(only?: string) {
  await indexCustomSources();
  const cfg = loadConfig();
  const toBuild: string[] = [];
  for (const app of cfg.apps) {
    if (only && app.id !== only) continue;
    if (!app.enabled) continue;
    const st = loadState(app.id);
    const hash = await configHash(app);
    try {
      info(`Checking ${app.name}`);
      const ps = patchSourceFor(cfg, app);
      const index = ps && app.tool !== 'lspatch' ? await loadIndex(ps) : null;
      if (index) {
        const missing = app.patches.filter((p) => !findPatch(index, p.name, app.packageName)).map((p) => p.name);
        if (missing.length) {
          const msg = missingText(index, missing, app.packageName);
          await hold(cfg, app, 'selection-changed', missing.join(', '), msg, missing);
          continue;
        }
      }
      let available: string[] | null = null;
      let latest: string | undefined;
      const auto = sourceAutoUpdates(app.source.type);
      if (auto) {
        const sv = await sourceVersions(app);
        available = sv.versions;
        latest = sv.latest;
      }
      const t = await chooseTarget(app, index, available, st);
      let target = t.target;
      if (!target && auto) target = (await sourceDownload(app, null)).version || null;
      const changed =
        !st.current ||
        st.configHash !== hash ||
        (index && st.patchVersion !== index.version) ||
        (auto && target && target !== (st.current.sourceVersion ?? st.current.version));
      await updateState(
        app.id,
        (s) => {
          s.checkedAt = new Date().toISOString();
          s.latestAvailable = latest;
          s.targetVersion = target || undefined;
          delete s.checkFailingSince;
          // a problem that went away by itself
          if (s.attention && ((!changed && !t.conflict) || s.attention.kind === 'check-failed')) {
            s.attention = null;
            s.status = s.current ? 'ok' : 'never';
            delete s.notice;
          }
        },
        `relevance: checked ${app.name}`,
      );
      if (st.attention && !changed && !t.conflict) await resolveIssues(app, 'the app is up to date again');
      if (t.conflict) {
        await hold(cfg, app, 'no-compatible-version', 'conflict', `${t.reason}, so there is nothing to update to.`);
        continue;
      }
      if (changed && wouldDowngrade(st, target, hash, app.pin)) {
        await hold(cfg, app, 'no-compatible-version', target!, downgradeText(app.name, target!, st, index?.name || 'The source'));
        continue;
      }
      if (changed && target && available && !available.includes(target) && ['apkpure', 'fdroid'].includes(app.source.type)) {
        await hold(cfg, app, 'no-compatible-version', target, `${index?.name || 'Your setup'} needs ${app.name} ${target}, which the source doesn't offer. The build starts by itself once it does.`);
        continue;
      }
      const f = st.failed;
      const repeat = f?.key === attemptKey(target, available, index?.version, hash);
      if (changed && repeat && (f!.kind !== 'build-failed' || f!.count >= GIVE_UP_AFTER)) {
        warn(`${app.name}: building ${target ?? 'the latest version'} failed before and nothing changed since`);
      } else if (changed) {
        log(`→ ${app.name}: build ${target ?? 'latest'} (current ${st.current?.version ?? 'none'})${repeat ? ', trying again after a failed build' : ''}`);
        toBuild.push(app.id);
      } else {
        ok(`${app.name} is up to date (${st.current?.version ?? '—'})`);
      }
    } catch (e) {
      warn(`${app.name}: ${shortErr(e)}`);
      const since = st.checkFailingSince || new Date().toISOString();
      if (!st.checkFailingSince) await updateState(app.id, (s) => void (s.checkFailingSince = since), `relevance: could not check ${app.name}`);
      else if (Date.now() - Date.parse(since) >= TELL_AFTER)
        await hold(cfg, app, 'check-failed', since, `Looking for updates has failed since ${since.slice(0, 10)}: ${shortErr(e)}`);
    }
  }
  for (const id of toBuild) {
    await ghApi(`/repos/${REPO}/actions/workflows/relevance-build.yml/dispatches`, {
      method: 'POST',
      body: JSON.stringify({ ref: env.GITHUB_REF_NAME || 'main', inputs: { app: id, trigger: 'schedule', force: 'false' } }),
    });
    ok(`Queued a build for ${id}`);
  }
  if (!toBuild.length) ok('Everything is up to date');
}
