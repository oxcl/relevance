<script lang="ts">
  // After a failed build: which versions were tried, how well the patches fitted, and which one to try next.
  import { tick } from 'svelte';
  import { fly, slide } from 'svelte/transition';
  import { flip } from 'svelte/animate';
  import Dialog from './Dialog.svelte';
  import Icon from './Icon.svelte';
  import { navigate } from '$lib/router.svelte';
  import { displayName, loadIndex, saveConfig, session, sourceFor, startBuild } from '$lib/store.svelte';
  import { errorToast, ripple, toast } from '$lib/ui.svelte';
  import { guessVersion, pickTarget, sortVersionsDesc, triedVersions, versionSuspected } from '$shared/logic';
  import type { SourceInfo } from '$shared/sources';
  import type { AppConfig, AppState, PatchIndex } from '$shared/types';

  let { open = $bindable(false), app, st }: { open?: boolean; app: AppConfig; st: AppState } = $props();
  let info = $state<SourceInfo | null>(null);
  let index = $state<PatchIndex | null>(null);
  let problem = $state('');
  let find = $state('');
  let picked = $state<string | null>(null);
  let busy = $state(false);
  let listEl = $state<HTMLElement>();
  let loading = false;

  const tried = $derived(triedVersions(st.history));
  const last = $derived(tried.find((t) => t.version === st.attention?.version) || tried[0]);
  const versions = $derived.by(() => {
    const all = info?.versions || [];
    const fits = pickTarget(index, app.packageName, app.patches, null).supported;
    const both = fits?.filter((v) => all.includes(v));
    return sortVersionsDesc(both?.length ? both : all);
  });
  const guess = $derived(guessVersion(versions, info?.dates, index?.releasedAt, tried));
  const shown = $derived(versions.filter((v) => v.startsWith(find.trim())));
  /** Never one that the search has hidden */
  const ready = $derived(picked && shown.includes(picked) ? picked : null);
  const day = (iso?: string) => (iso ? new Date(iso).toLocaleDateString('en-GB', { day: 'numeric', month: 'long', year: 'numeric' }) : '');

  $effect(() => {
    if (open && !info && !loading) load();
  });
  async function load() {
    loading = true;
    problem = '';
    try {
      const q = new URLSearchParams({ type: app.source.type, url: app.source.url, dates: '1' });
      if (app.source.prerelease) q.set('prerelease', '1');
      const src = app.tool === 'revanced' || app.tool === 'morphe' ? sourceFor(app.tool, app.patchSourceId) : undefined;
      const [r, ix] = await Promise.all([
        fetch(`/api/source?${q}`, { headers: app.source.type === 'github' ? { Authorization: `Bearer ${session.token}` } : {} }),
        src ? loadIndex(src).catch(() => null) : null,
      ]);
      const j = await r.json();
      if (!r.ok) throw new Error(j.error || `The versions can't be read (${r.status})`);
      index = ix;
      info = j;
      picked = guess;
      await tick();
      const row = listEl?.querySelector<HTMLElement>('.on');
      if (row && listEl) listEl.scrollTo({ top: row.offsetTop - listEl.clientHeight / 2 + row.clientHeight / 2 });
    } catch (e: any) {
      problem = e.message;
    }
    loading = false;
  }
  async function build() {
    if (!ready) return;
    busy = true;
    const v = ready;
    try {
      await saveConfig((c) => {
        const a = c.apps.find((x) => x.id === app.id);
        if (a) a.pin = v;
      }, `relevance: try ${app.id} ${v}`);
      const run = await startBuild(app.id, true);
      open = false;
      if (run) navigate(`/builds/${run.id}`);
      else toast('Build queued');
    } catch (e) {
      errorToast(e);
    }
    busy = false;
  }
</script>

<Dialog bind:open title="Try another version" icon="history">
  <p class="lead">
    {#if last?.of}<b>{last.fit} of {last.of} patches</b> fit {last.version}.{:else if last && !last.ok}{last.version} didn't work.{/if}
    {#if versionSuspected(st.attention) && index?.releasedAt}
      The patches came out on {day(index.releasedAt)}, so {displayName(app)} from just before that is the best place to start.
    {:else if versionSuspected(st.attention) && info}An older version may fit better.{/if}
  </p>
  {#if problem}
    <div class="notice error"><Icon name="error" /><span>{problem}</span><button class="btn sm" onclick={load}>Try again</button></div>
  {:else if !info}
    <div class="list" aria-busy="true">{#each Array(6) as _, i}<div class="ghost" style="--i:{i}"></div>{/each}</div>
  {:else if !versions.length}
    <p class="muted">The source only offers its latest version.</p>
  {:else}
    {#if versions.length > 8}
      <label class="find"><Icon name="search" size={20} /><input placeholder="Find a version" bind:value={find} aria-label="Find a version" /></label>
    {/if}
    <div class="list" role="radiogroup" aria-label="Versions" bind:this={listEl}>
      {#each shown as v, i (v)}
        {@const t = tried.find((x) => x.version === v)}
        <button class="row" class:on={picked === v} role="radio" aria-checked={picked === v} onclick={() => (picked = v)} use:ripple animate:flip={{ duration: 260 }} in:fly={{ y: 14, delay: Math.min(i, 9) * 28, duration: 320 }}>
          <span class="dot"></span>
          <span class="what"><b>{v}</b>{#if info.dates?.[v]}<small>{day(info.dates[v])}</small>{/if}</span>
          {#if t?.of}
            <span class="fit" style="--p:{t.fit! / t.of}"><small>{t.fit} of {t.of} fit</small><i></i></span>
          {:else if t}<span class="tagged" class:good={t.ok}>{t.ok ? 'Worked' : 'Failed'}</span>
          {:else if v === guess}<span class="tagged best"><Icon name="eco" size={15} /> Best guess</span>{/if}
        </button>
      {:else}<p class="muted">There is no version {find.trim()} to get.</p>{/each}
    </div>
  {/if}
  {#if ready}<p class="muted small" transition:slide>{displayName(app)} stays on the version you build until you choose another.</p>{/if}
  {#snippet actions()}
    <button class="btn soft" onclick={() => (open = false)}>Cancel</button>
    <button class="btn" disabled={!ready || busy} onclick={build} use:ripple>{busy ? 'Starting…' : ready ? `Build ${ready}` : 'Pick a version'}</button>
  {/snippet}
</Dialog>

<style>
  .lead {
    margin: 0 0 14px;
    line-height: 1.5;
  }
  .find {
    display: flex;
    align-items: center;
    gap: 10px;
    padding: 0 16px;
    height: 46px;
    border-radius: 23px;
    background: var(--surface-2);
    color: var(--text-2);
    margin-bottom: 10px;
    transition: box-shadow 0.25s var(--ease);
  }
  .find:focus-within {
    box-shadow: 0 0 0 2px var(--olive);
  }
  .find input {
    flex: 1;
    min-width: 0;
    border: 0;
    outline: 0;
    background: none;
    font: inherit;
    color: var(--text);
  }
  .list {
    position: relative;
    display: grid;
    align-content: start;
    gap: 6px;
    height: min(46dvh, 380px);
    overflow: auto;
    padding: 2px;
    margin: 0 -2px;
  }
  .row {
    position: relative;
    display: flex;
    align-items: center;
    gap: 14px;
    width: 100%;
    min-height: 60px;
    padding: 9px 16px;
    border: 0;
    border-radius: 20px;
    background: var(--surface-2);
    color: var(--text);
    font: inherit;
    text-align: left;
    cursor: pointer;
    overflow: hidden;
    transition: background 0.3s var(--ease), border-radius 0.45s var(--ease-out);
  }
  .row:hover {
    border-radius: 26px;
  }
  .row.on {
    background: var(--olive-c);
    color: var(--on-olive-c);
    border-radius: 30px;
  }
  .row:focus-visible {
    outline: 2px solid var(--olive);
  }
  .dot {
    flex: none;
    width: 20px;
    height: 20px;
    border-radius: 50%;
    border: 2px solid currentColor;
    opacity: 0.45;
    transition: border-width 0.35s var(--ease-out), opacity 0.2s;
  }
  .on .dot {
    border-width: 6px;
    opacity: 1;
  }
  .what {
    flex: 1;
    min-width: 0;
    display: grid;
  }
  .what small {
    opacity: 0.75;
  }
  .fit {
    display: grid;
    gap: 5px;
    justify-items: end;
    white-space: nowrap;
  }
  .fit i {
    width: 74px;
    height: 6px;
    border-radius: 3px;
    background: linear-gradient(var(--olive), var(--olive)) left / calc(var(--p) * 100%) 100% no-repeat, color-mix(in srgb, var(--terra) 45%, transparent);
    animation: grow 0.8s 0.25s var(--ease-out) backwards;
  }
  @keyframes grow {
    from {
      background-size: 0 100%, auto;
    }
  }
  .tagged {
    display: inline-flex;
    align-items: center;
    gap: 5px;
    padding: 5px 11px;
    border-radius: 14px;
    font-size: 0.8rem;
    font-weight: 700;
    white-space: nowrap;
    background: var(--terra-c);
    color: var(--on-terra-c);
  }
  .tagged.good {
    background: var(--olive);
    color: var(--on-olive);
  }
  .tagged.best {
    background: var(--amber-c);
    color: var(--on-amber-c);
  }
  .ghost {
    height: 60px;
    border-radius: 20px;
    background: var(--surface-2);
    animation: breathe 1.3s calc(var(--i) * 90ms) ease-in-out infinite alternate;
  }
  @keyframes breathe {
    to {
      opacity: 0.4;
    }
  }
  @media (prefers-reduced-motion: reduce) {
    .ghost,
    .fit i {
      animation: none;
    }
  }
</style>
