<script lang="ts">
  import { fly, slide } from 'svelte/transition';
  import Icon from '$c/Icon.svelte';
  import Hero from '$c/Hero.svelte';
  import AppIcon from '$c/AppIcon.svelte';
  import { appIconUrl, data, displayName, session } from '$lib/store.svelte';
  import { copy, ripple } from '$lib/ui.svelte';

  const inApp = $derived(session.status === 'ready');
  const repo = $derived(session.repo || 'your-name/your-repository');
  const origin = location.origin;

  let client = $state<'claude' | 'codex' | 'other'>('claude');
  const clients = [
    ['claude', 'Claude Code'],
    ['codex', 'Codex'],
    ['other', 'Cursor and others'],
  ] as const;
  const download = `mkdir -p ~/.relevance && curl -fsSL ${origin}/relevance-mcp.mjs -o ~/.relevance/mcp.mjs`;
  const connect = $derived(
    client === 'other'
      ? JSON.stringify({ mcpServers: { relevance: { command: 'sh', args: ['-c', `exec node ~/.relevance/mcp.mjs --repo ${repo}`] } } }, null, 2)
      : `${client} mcp add relevance -- node ~/.relevance/mcp.mjs --repo ${repo}`,
  );

  const apps = $derived((data.config?.apps || []).filter((a) => a.tool !== 'lspatch'));
  let appId = $state('');
  let wish = $state('');
  const ideas = ['Hide the login prompt', 'Turn on dark mode by default', 'Remove the banner at the top', 'Skip the intro screens'];
  const app = $derived(apps.find((a) => a.id === appId) || apps[0]);
  const prompt = $derived(
    `Use the relevance tools. Open ${app ? `the app "${app.id}"` : 'my app'} and write a patch: ${wish.trim() || ideas[0].toLowerCase()}. Build it until it applies, try it on my phone if one is connected, and show me the result before you publish it.`,
  );
  const flow = [
    ['travel_explore', 'Reads', 'Downloads the app and decompiles it on your computer.'],
    ['edit', 'Writes', 'Finds the right place and writes a small patch.'],
    ['smart', 'Tries', 'Builds the app and checks it on your phone or emulator.'],
    ['rocket_launch', 'Publishes', 'After you agree, adds the patch to your repository. GitHub builds it.'],
  ];
</script>

{#snippet code(text: string, label: string)}
  <div class="code">
    <pre>{text}</pre>
    <button class="btn sm raised" onclick={() => copy(text)} aria-label="Copy {label}" use:ripple><Icon name="content_copy" size={18} /> Copy</button>
  </div>
{/snippet}

<div class="agent" class:guest={!inApp}>
  {#if !inApp}
    <a class="brand" href="/"><img src="/logo.svg" alt="" width="34" height="34" /> Relevance</a>
  {/if}
  <Hero title="Grow your own patches" subtitle="No patch for what you want? Ask the coding agent you already use to write one." art="agent" artWidth={520} />

  <ol class="flow">
    {#each flow as [ic, t, d], i}
      <li style="--i:{i}"><span class="ic"><Icon name={ic === 'smart' ? 'android' : ic} size={24} /></span><b>{t}</b><p>{d}</p></li>
    {/each}
  </ol>

  <div class="cols">
    <section class="card pad">
      <h2><span class="n">1</span> Connect your agent</h2>
      <div class="seg" role="tablist" aria-label="Agent" style="--at:{clients.findIndex((c) => c[0] === client)}">
        <i></i>
        {#each clients as [k, l]}<button role="tab" aria-selected={client === k} class:on={client === k} onclick={() => (client = k)}>{l}</button>{/each}
      </div>
      <p class="label">Download the tools</p>
      {@render code(download, 'the download command')}
      <p class="label">{client === 'other' ? 'Add this to its MCP settings' : 'Add them to your agent'}</p>
      {#key client}<div in:fly={{ y: 8, duration: 300 }}>{@render code(connect, 'the setup')}</div>{/key}
      <ul class="needs">
        <li><Icon name="check_circle" fill size={18} /> Node 20 and Java 17, or newer</li>
        <li><Icon name="check_circle" fill size={18} /> GitHub CLI, signed in with <code>gh auth login</code></li>
        <li><Icon name="check_circle" fill size={18} /> To try patches: a phone with USB debugging, or an emulator</li>
      </ul>
    </section>

    <section class="card pad ask">
      <h2><span class="n">2</span> Say what you want</h2>
      {#if apps.length}
        <div class="apps">
          {#each apps as a (a.id)}
            <button class="chip" class:selected={app?.id === a.id} aria-pressed={app?.id === a.id} onclick={() => (appId = a.id)}>
              {#await appIconUrl(a) then src}<AppIcon {src} name={displayName(a)} size={22} />{/await}
              {displayName(a)}
            </button>
          {/each}
        </div>
      {:else if inApp}
        <p class="notice" transition:slide><Icon name="info" /> Add an app first, then come back to patch it.</p>
      {/if}
      <label class="field">
        <span class="label">Your wish</span>
        <textarea class="input" rows="2" placeholder={ideas[0]} bind:value={wish}></textarea>
      </label>
      <div class="ideas">{#each ideas as x}<button class="btn text sm" onclick={() => (wish = x)}>{x}</button>{/each}</div>
      <p class="label">Give this to your agent</p>
      {@render code(prompt, 'the prompt')}
    </section>
  </div>

  <p class="foot muted"><Icon name="lock" size={18} /> Everything runs on your computer with your own GitHub login. Relevance never sees the app, the code or your key. Only patch apps you're allowed to change.</p>
</div>

<style>
  .guest {
    max-width: 1120px;
    margin: 0 auto;
    padding: 14px clamp(16px, 4vw, 40px) 40px;
  }
  .brand {
    display: inline-flex;
    align-items: center;
    gap: 10px;
    font-weight: 800;
    font-size: 1.4rem;
    color: var(--ink);
    text-decoration: none;
  }
  .flow {
    list-style: none;
    margin: 0 0 18px;
    padding: 0;
    display: grid;
    grid-template-columns: repeat(4, 1fr);
    gap: 12px;
    position: relative;
  }
  .flow li {
    position: relative;
    padding: 0 6px;
    animation: rise 0.6s var(--ease-out) both;
    animation-delay: calc(var(--i) * 110ms);
  }
  /* a vine that grows from one step to the next */
  .flow li:not(:last-child)::after {
    content: '';
    position: absolute;
    top: 23px;
    left: 66px;
    right: 2px;
    height: 2px;
    border-radius: 2px;
    background: var(--olive);
    opacity: 0.45;
    transform-origin: left;
    animation: grow 0.7s var(--ease-out) both;
    animation-delay: calc(var(--i) * 260ms + 300ms);
  }
  @keyframes grow {
    from {
      transform: scaleX(0);
    }
  }
  .ic {
    display: grid;
    place-items: center;
    width: 48px;
    height: 48px;
    margin-bottom: 10px;
    border-radius: 16px;
    background: var(--olive-c);
    color: var(--on-olive-c);
    transition: transform 0.4s var(--ease-spring), border-radius 0.4s;
  }
  .flow li:hover .ic {
    transform: rotate(-6deg) scale(1.08);
    border-radius: 24px;
  }
  .flow b {
    font-size: 1.1rem;
  }
  .flow p {
    margin: 2px 0 0;
    color: var(--text-2);
    font-size: 0.93rem;
  }
  .cols {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 16px;
  }
  h2 {
    display: flex;
    align-items: center;
    gap: 10px;
    margin-bottom: 14px;
    font-size: 1.32rem;
    font-weight: 800;
    color: var(--ink);
  }
  .n {
    display: grid;
    place-items: center;
    width: 30px;
    height: 30px;
    border-radius: 50%;
    background: var(--terra);
    color: var(--on-terra);
    font-size: 0.95rem;
  }
  .ask {
    background: color-mix(in srgb, var(--olive-c) 34%, var(--surface));
  }
  .seg {
    position: relative;
    display: grid;
    grid-template-columns: repeat(3, 1fr);
    border-radius: 14px;
    background: var(--container);
    margin-bottom: 16px;
  }
  .seg i {
    position: absolute;
    inset: 4px auto 4px 4px;
    width: calc((100% - 8px) / 3);
    border-radius: 11px;
    background: var(--surface);
    box-shadow: var(--shadow-1);
    transform: translateX(calc(var(--at) * 100%));
    transition: transform 0.45s var(--ease-spring);
  }
  .seg button {
    position: relative;
    min-height: 42px;
    padding: 0 6px;
    border: 0;
    background: none;
    font: 600 0.92rem var(--font);
    color: var(--text-2);
    cursor: pointer;
  }
  .seg .on {
    color: var(--ink);
  }
  .label {
    margin: 0 0 6px;
  }
  .code {
    position: relative;
    margin-bottom: 14px;
    border-radius: 14px;
    background: var(--container);
  }
  .ask .code {
    background: var(--surface);
    border: 1px solid var(--outline);
  }
  pre {
    margin: 0;
    padding: 14px 14px 52px;
    white-space: pre-wrap;
    overflow-wrap: anywhere;
    font: 0.86rem/1.6 var(--mono);
  }
  .code .btn {
    position: absolute;
    right: 10px;
    bottom: 10px;
  }
  .raised {
    --bg-btn: var(--surface);
    --fg-btn: var(--text);
    box-shadow: var(--shadow-1), inset 0 0 0 1px var(--outline);
  }
  .needs {
    list-style: none;
    margin: 0;
    padding: 0;
    display: grid;
    gap: 6px;
    font-size: 0.93rem;
    color: var(--text-2);
  }
  .needs li {
    display: flex;
    gap: 10px;
    align-items: center;
  }
  .needs :global(svg) {
    flex: none;
    color: var(--olive);
  }
  .apps {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
    margin-bottom: 14px;
  }
  textarea {
    resize: vertical;
    padding-top: 12px;
  }
  .ideas {
    display: flex;
    flex-wrap: wrap;
    margin: 4px 0 12px -10px;
  }
  .foot {
    display: flex;
    gap: 10px;
    align-items: center;
    margin-top: 18px;
    font-size: 0.9rem;
  }
  .foot :global(svg) {
    flex: none;
  }
  @media (max-width: 900px) {
    .cols {
      grid-template-columns: minmax(0, 1fr);
    }
    .flow {
      grid-template-columns: repeat(2, 1fr);
      gap: 18px 12px;
    }
    .flow li::after {
      display: none;
    }
  }
</style>
