<script lang="ts">
  import { fade, scale } from 'svelte/transition';
  import Icon from '$c/Icon.svelte';
  import AppIcon from '$c/AppIcon.svelte';
  import QR from '$c/QR.svelte';
  import { router } from '$lib/router.svelte';
  import { loadStore, storeIcon, storeImage, safeHtml, isOwn, type StoreData } from '$lib/publicStore';
  import { BUILTIN_SOURCES, displayName } from '$lib/store.svelte';
  import { encodeRecipe, formatBytes, recipeFromApp } from '$shared/logic';
  import { fdroidUrlFor, finalPackage, releaseUrl, storePath, webUrl } from '$shared/store';
  import { copy, ripple } from '$lib/ui.svelte';

  const { owner, repo: name, id } = router.route.params;
  const repo = `${owner}/${name}`;
  const own = isOwn(repo);
  let store = $state.raw<StoreData | null>(null);
  let status = $state<'loading' | 'ok' | 'missing' | 'error'>('loading');
  let zoom = $state<number | null>(null);
  let query = $state('');

  loadStore(repo, id).then(
    (s) => ((store = s), (status = s ? 'ok' : 'missing')),
    () => (status = 'error'),
  );

  const title = $derived(store?.config.settings.store?.title || `${owner}'s apps`);
  const fdroid = $derived(store ? fdroidUrlFor(store.config, store.repo) : '');
  const entry = $derived(id ? store?.apps.find((a) => a.app.id === id) : undefined);
  const list = $derived((store?.apps || []).filter(({ app }) => `${displayName(app)} ${app.packageName} ${app.listing?.summary || ''}`.toLowerCase().includes(query.toLowerCase())));
  const shots = $derived(entry?.app.listing?.screenshots || []);
  const warning = $derived(
    entry?.st.attention && store?.config.settings.notifications?.fdroid
      ? entry.st.attention.kind === 'build-failed'
        ? 'An update is available but its build is failing. This is the last good build.'
        : entry.st.attention.kind === 'signature-changed'
          ? "An update was held back because it isn't signed by the app's usual developer key. This is the last good build."
          : 'An update changed the patch selection, and the owner is reviewing it.'
      : '',
  );
  const recipe = $derived.by(() => {
    if (!entry || !store) return '';
    const { app } = entry;
    const ps = [...BUILTIN_SOURCES, ...(store.config.patchSources || [])].find((s) => s.id === app.patchSourceId || (s.builtin && s.tool === app.tool));
    return encodeRecipe(recipeFromApp(app, ps && { tool: ps.tool, name: ps.name, url: ps.url }));
  });
  $effect(() => {
    document.title = entry ? `${displayName(entry.app)} · ${title}` : status === 'ok' ? title : 'Relevance';
    // stores are only for people who have the link
    const m = document.createElement('meta');
    m.name = 'robots';
    m.content = 'noindex';
    document.head.append(m);
    return () => ((document.title = 'Relevance'), m.remove());
  });

  async function share() {
    const url = location.origin + storePath(repo, id);
    if (navigator.share) await navigator.share({ title: document.title, url }).catch(() => {});
    else copy(url, 'Link copied');
  }
  function toFdroid() {
    document.getElementById('fdroid')?.scrollIntoView({ behavior: 'smooth', block: 'center' });
  }
  const key = (e: KeyboardEvent) => {
    if (zoom === null) return;
    if (e.key === 'Escape') return void (zoom = null);
    if (e.key === 'ArrowRight') zoom = (zoom + 1) % shots.length;
    if (e.key === 'ArrowLeft') zoom = (zoom + shots.length - 1) % shots.length;
  };
</script>

<svelte:window onkeydown={key} />

{#snippet fdroidCard()}
  <section class="card pad fdroid" id="fdroid">
    <div>
      <h2>F-Droid repository</h2>
      <p>Add this repository in F-Droid to install and receive updates.</p>
      <button class="link mono" onclick={() => copy(fdroid)} aria-label="Copy the F-Droid repository address"><span>{fdroid.replace(/\?.*/, '')}</span><Icon name="content_copy" size={18} /></button>
      <a class="btn sm terra" href="fdroidrepos://{fdroid.replace(/^https?:\/\//, '')}" data-native><Icon name="download" size={18} /> Open in F-Droid</a>
    </div>
    <QR text={fdroid} size={118} />
  </section>
{/snippet}

<div class="store" class:guest={!own}>
  {#if own}
    <div class="ownbar">
      <Icon name="visibility" size={20} />
      <span>{store?.private ? 'Your repository is private, so only you can see this store. Make it public on GitHub to share it.' : 'This is your store as visitors see it. Only people with the link can find it.'}</span>
      <button class="btn sm soft" onclick={share}><Icon name="share" size={18} /> Share</button>
      <a class="btn sm tonal" href={id ? `/apps/${id}/edit/listing` : '/settings#store'}><Icon name="edit" size={18} /> Edit</a>
    </div>
  {:else}
    <header>
      <a class="brand" href={storePath(repo)} data-back><img src="/logo.svg" alt="" width="34" height="34" /><span>{status === 'ok' ? title : 'Relevance'}</span></a>
      {#if status === 'ok'}<button class="btn terra" onclick={toFdroid} use:ripple><Icon name="download" size={20} /> Add to F-Droid</button>{/if}
    </header>
  {/if}

  {#if status === 'loading'}
    <div class="skel" style="height:220px"></div>
    <div class="grid" style="margin-top:20px">{#each Array(3) as _}<div class="skel" style="height:120px"></div>{/each}</div>
  {:else if status !== 'ok' || (id && !entry)}
    <div class="none" in:fade>
      <img class="art" src="/art/notfound.webp" alt="" />
      <h1 class="display">{status === 'error' ? "GitHub isn't answering" : id && store ? 'This app has left the store' : 'No store here'}</h1>
      <p class="muted">{status === 'error' ? 'The store is read from GitHub. Try again in a moment.' : id && store ? 'The owner removed it, or it has no build yet.' : 'The address may be wrong, or the repository is private.'}</p>
      {#if id && store}<a class="btn" href={storePath(repo)}>See the other apps</a>{:else if status === 'error'}<button class="btn" onclick={() => location.reload()}>Try again</button>{:else}<a class="btn" href="/">About Relevance</a>{/if}
    </div>
  {:else if entry && store}
    {@const { app, st } = entry}
    {@const cur = st.current!}
    {@const apk = releaseUrl(cur.url, store.repo)}
    <section class="hero">
      <img class="art scene" src="/art/storefront.webp" alt="" />
      <div class="tile"><AppIcon src={storeIcon(store, app)} name={displayName(app)} size={120} vt="store-{app.id}" /></div>
      <div class="meta">
        <h1 class="display">{displayName(app)}</h1>
        <p class="mono">package: {finalPackage(app, st)}</p>
        <p class="mono">latest: {cur.version}</p>
      </div>
      <div class="acts">
        {#if apk}<a class="btn main" href={apk} use:ripple><Icon name="download" /> Download APK</a>{/if}
        <button class="btn raised" onclick={share} use:ripple><Icon name="share" size={20} /> Share</button>
        <a class="btn raised" href="/recipe#{recipe}" use:ripple><Icon name="science" size={20} /> Use this recipe</a>
      </div>
    </section>
    {#if warning}<div class="notice warn"><Icon name="warning" />{warning}</div>{/if}
    {#if shots.length}
      <section class="shots" aria-label="Screenshots">
        {#each shots as s, i (s)}
          <button class="phone" style="--i:{i}" onclick={() => (zoom = i)} aria-label="Enlarge screenshot {i + 1}"><img src={storeImage(store, s)} alt="Screenshot {i + 1}" loading="lazy" /></button>
        {/each}
      </section>
    {/if}
    <div class="two">
      <section class="card pad">
        <h2>Description</h2>
        <div class="desc">{@html safeHtml(app.listing?.description || '') || '<p>No description yet.</p>'}</div>
        {#if webUrl(app.listing?.website)}<a class="site" href={webUrl(app.listing.website)} target="_blank" rel="noopener noreferrer nofollow"><Icon name="open_in_new" size={16} /> Website</a>{/if}
      </section>
      <section class="card pad">
        <h2>Patches applied</h2>
        {#if cur.patches.length}
          <ul class="checks">{#each cur.patches as p, i}<li style="--i:{Math.min(i, 14)}"><Icon name="check_circle" fill size={20} />{p}</li>{/each}</ul>
        {:else}
          <p class="muted">{app.customize?.name || app.customize?.icon || app.customize?.packageName ? 'Only the name, icon or package was changed.' : 'Unmodified: passed on exactly as released.'}</p>
        {/if}
      </section>
      <section class="card pad">
        <h2>Versions</h2>
        <div class="tablewrap">
          <table>
            <thead><tr><th>Version</th><th>Date</th><th>Size</th><th><span class="sr-only">Download</span></th></tr></thead>
            <tbody>
              {#each st.releases as r (r.tag)}
                {@const u = releaseUrl(r.url, store.repo)}
                <tr><td>{r.version}</td><td>{r.date.slice(0, 10)}</td><td>{formatBytes(r.size)}</td><td>{#if u}<a class="icon-btn sm" href={u} aria-label="Download {r.version}"><Icon name="download" size={20} /></a>{/if}</td></tr>
              {/each}
            </tbody>
          </table>
        </div>
      </section>
      {@render fdroidCard()}
    </div>
  {:else if store}
    <section class="hero index">
      <img class="art scene" src="/art/storefront.webp" alt="" />
      <div class="meta">
        <h1 class="display">{title}</h1>
        <p class="lead">{store.config.settings.store?.description || 'A small, honest collection of apps, kept up to date automatically.'}</p>
      </div>
    </section>
    {#if store.apps.length > 6}<input class="input search" type="search" placeholder="Search {store.apps.length} apps" aria-label="Search apps" bind:value={query} />{/if}
    <div class="grid">
      {#each list as { app, st }, i (app.id)}
        <a class="card hover item" href={storePath(repo, app.id)} style="--i:{Math.min(i, 12)}">
          <AppIcon src={storeIcon(store, app)} name={displayName(app)} size={68} vt="store-{app.id}" />
          <div>
            <h2>{displayName(app)}</h2>
            <p class="mono muted">v{st.current!.version}</p>
            <p class="sum">{app.listing?.summary || ''}</p>
          </div>
        </a>
      {:else}
        <p class="muted">{query ? 'No app matches your search.' : own ? 'Your apps appear here after their first build.' : 'No apps published yet.'}</p>
      {/each}
    </div>
    {@render fdroidCard()}
  {/if}

  {#if status === 'ok'}
    <footer>
      {#if !own}<a class="custom" href="/"><Icon name="open_in_new" size={20} /> {id ? 'Customize it further' : 'Make your own'} on Relevance</a>{/if}
      <p>
        Built and published by <a href="https://github.com/{repo}" target="_blank" rel="noopener noreferrer">{owner} on GitHub</a>, who is responsible for these apps. Relevance hosts none of the files.
        <a href="https://github.com/oxcl/relevance/issues/new?title={encodeURIComponent(`Report a store: ${repo}`)}" target="_blank" rel="noopener noreferrer">Report this store</a> ·
        <a href="https://github.com/contact/dmca" target="_blank" rel="noopener noreferrer">Copyright complaint to GitHub</a>
      </p>
    </footer>
  {/if}
</div>

{#if zoom !== null && store}
  <div class="zoom" role="dialog" aria-modal="true" aria-label="Screenshot" tabindex="-1" transition:fade={{ duration: 200 }} onclick={() => (zoom = null)} onkeydown={() => {}}>
    {#key zoom}<img src={storeImage(store, shots[zoom])} alt="Screenshot {zoom + 1}" in:scale={{ start: 0.92, duration: 350 }} />{/key}
  </div>
{/if}

<style>
  .store.guest {
    max-width: 1120px;
    margin: 0 auto;
    padding: 0 clamp(16px, 4vw, 40px) 40px;
  }
  header {
    display: flex;
    justify-content: space-between;
    align-items: center;
    gap: 12px;
    padding: 14px 0;
    margin-bottom: 6px;
    position: relative;
    z-index: 3;
  }
  .brand {
    display: flex;
    gap: 10px;
    align-items: center;
    min-width: 0;
    font-weight: 800;
    font-size: 1.4rem;
    letter-spacing: -0.02em;
    color: var(--ink);
    text-decoration: none;
  }
  .ownbar {
    display: flex;
    align-items: center;
    flex-wrap: wrap;
    gap: 10px;
    margin: 8px 0 14px;
    padding: 10px 10px 10px 16px;
    border-radius: 16px;
    background: color-mix(in srgb, var(--olive-c) 50%, var(--surface));
    position: relative;
    z-index: 2;
  }
  .ownbar span {
    flex: 1;
    min-width: 200px;
  }
  .hero {
    position: relative;
    display: grid;
    grid-template-columns: auto minmax(0, 1fr);
    grid-template-rows: auto auto;
    gap: 14px 24px;
    padding: 26px 0 30px;
    isolation: isolate;
  }
  .hero.index {
    min-height: 240px;
    align-items: center;
    grid-template-columns: minmax(0, 1fr);
  }
  .index .meta {
    max-width: 50%;
  }
  .scene {
    position: absolute;
    z-index: -1;
    right: calc(-1 * clamp(16px, 4vw, 40px));
    top: -14px;
    width: 62%;
    height: calc(100% + 20px);
    object-fit: cover;
    object-position: right center;
    -webkit-mask-image: linear-gradient(90deg, transparent, #000 34%);
    mask-image: linear-gradient(90deg, transparent, #000 34%);
    animation: fade 1.2s var(--ease) both;
  }
  .tile {
    grid-row: 1 / 3;
  }
  .meta p.mono {
    margin: 5px 0 0;
    font-size: 1rem;
    color: var(--text-2);
    overflow-wrap: anywhere;
  }
  .lead {
    margin: 12px 0 0;
    font-size: 1.15rem;
    color: var(--text-2);
  }
  .acts {
    display: flex;
    flex-wrap: wrap;
    gap: 10px;
  }
  .raised {
    --bg-btn: var(--surface);
    --fg-btn: var(--text);
    box-shadow: var(--shadow-1), inset 0 0 0 1px var(--outline);
  }
  .warn {
    margin-bottom: 14px;
  }
  .shots {
    display: flex;
    gap: 26px;
    overflow-x: auto;
    padding: 8px 4px 26px;
    scroll-snap-type: x proximity;
  }
  .shots::before,
  .shots::after {
    content: '';
    margin: auto;
  }
  .phone {
    flex: 0 0 auto;
    height: 300px;
    padding: 4px;
    border: 0;
    border-radius: 22px;
    background: #2b1d14;
    box-shadow: var(--shadow-2);
    cursor: zoom-in;
    scroll-snap-align: center;
    animation: rise 0.7s var(--ease-out) both;
    animation-delay: calc(var(--i) * 70ms);
    transition: transform 0.45s var(--ease-spring), box-shadow 0.3s;
  }
  .phone:hover {
    transform: translateY(-8px) rotate(-0.8deg);
    box-shadow: var(--shadow-3);
  }
  .phone img {
    display: block;
    height: 100%;
    min-width: 120px;
    max-width: 420px;
    object-fit: contain;
    border-radius: 18px;
  }
  .two {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 18px;
  }
  h2 {
    font-size: 1.32rem;
    font-weight: 800;
    margin-bottom: 10px;
    color: var(--ink);
  }
  .card {
    background: color-mix(in srgb, var(--terra-c) 22%, var(--surface));
  }
  .desc,
  .tablewrap,
  .checks {
    max-height: 340px;
    overflow: auto;
  }
  .desc {
    overflow-wrap: anywhere;
  }
  .desc :global(p) {
    margin: 0 0 0.7em;
  }
  .site {
    display: inline-flex;
    gap: 6px;
    align-items: center;
    margin-top: 6px;
    color: var(--terra);
    font-weight: 600;
  }
  .checks {
    list-style: none;
    margin: 0;
    padding: 0;
  }
  .checks li {
    display: flex;
    gap: 12px;
    align-items: center;
    padding: 5px 0;
    animation: rise 0.5s var(--ease-out) both;
    animation-delay: calc(var(--i) * 45ms);
  }
  .checks :global(svg) {
    color: var(--olive);
  }
  table {
    width: 100%;
    border-collapse: collapse;
    font: 0.9rem var(--mono);
  }
  th {
    text-align: left;
    font-weight: 500;
    color: var(--muted);
    padding: 4px 8px 8px;
  }
  td {
    padding: 4px 8px;
    border-top: 1px solid var(--outline);
  }
  tbody tr {
    transition: background 0.2s;
  }
  tbody tr:hover {
    background: var(--container);
  }
  td:last-child {
    text-align: right;
    width: 44px;
  }
  .fdroid {
    display: flex;
    gap: 18px;
    align-items: center;
    background: color-mix(in srgb, var(--olive-c) 48%, var(--surface));
  }
  .fdroid > div:first-child {
    flex: 1;
    min-width: 0;
  }
  .fdroid p {
    margin: 0 0 12px;
  }
  .link {
    display: flex;
    gap: 8px;
    align-items: center;
    width: 100%;
    margin-bottom: 12px;
    padding: 10px 12px;
    border: 1px solid var(--outline);
    border-radius: 12px;
    background: var(--surface);
    cursor: pointer;
    text-align: left;
  }
  .link span {
    flex: 1;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .grid {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(min(300px, 100%), 1fr));
    gap: 16px;
    margin-bottom: 22px;
  }
  .search {
    max-width: 380px;
    margin-bottom: 16px;
  }
  .item {
    display: flex;
    gap: 16px;
    padding: 18px;
    text-decoration: none;
    animation: rise 0.6s var(--ease-out) both;
    animation-delay: calc(var(--i) * 55ms);
  }
  .item > div {
    min-width: 0;
  }
  .item h2 {
    margin: 0;
    font-size: 1.14rem;
  }
  .item p {
    margin: 2px 0 0;
  }
  .sum {
    color: var(--text-2);
    font-size: 0.93rem;
  }
  .none {
    display: grid;
    justify-items: center;
    text-align: center;
    padding: 30px 0 60px;
  }
  .none img {
    width: 260px;
  }
  footer {
    margin-top: 28px;
    text-align: center;
    font-size: 0.85rem;
    color: var(--muted);
  }
  .custom {
    display: inline-flex;
    gap: 8px;
    align-items: center;
    font-size: 1.08rem;
    font-weight: 650;
    color: var(--terra);
  }
  .zoom {
    position: fixed;
    inset: 0;
    z-index: 200;
    display: grid;
    place-items: center;
    background: var(--scrim);
    backdrop-filter: blur(8px);
    cursor: zoom-out;
  }
  .zoom img {
    max-width: 92vw;
    max-height: 90vh;
    border-radius: 24px;
    box-shadow: var(--shadow-3);
  }
  @media (max-width: 760px) {
    .two {
      grid-template-columns: minmax(0, 1fr);
      gap: 12px;
    }
    .hero {
      grid-template-rows: auto;
      gap: 14px 16px;
      padding: 8px 0 168px;
    }
    .hero.index .meta {
      max-width: 100%;
    }
    .tile {
      grid-row: 1;
      zoom: 0.62;
    }
    .meta {
      align-self: center;
    }
    .meta .display {
      font-size: 1.55rem;
    }
    .meta p.mono {
      font-size: 0.82rem;
      margin-top: 2px;
    }
    .acts {
      grid-column: 1 / -1;
    }
    .acts .btn {
      flex: 1;
      padding: 0 12px;
    }
    .acts .main {
      flex: 1 0 100%;
    }
    .scene {
      left: -16px;
      right: -16px;
      top: auto;
      bottom: 4px;
      width: calc(100% + 32px);
      max-width: none;
      height: 150px;
      -webkit-mask-image: none;
      mask-image: none;
    }
    .shots {
      gap: 12px;
    }
    .phone {
      height: 210px;
      border-radius: 16px;
    }
    .phone img {
      min-width: 0;
      border-radius: 12px;
    }
    .fdroid {
      align-items: flex-start;
    }
  }
</style>
