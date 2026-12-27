<script lang="ts">
  import Icon from './Icon.svelte';
  import QR from './QR.svelte';
  import { ripple } from '$lib/ui.svelte';

  let { repo }: { repo?: string | null } = $props();
  const phone = /Android/i.test(navigator.userAgent);
  const apk = $derived(`${location.origin}/android`);
  // opens the store in the app, or gets the app when it isn't there yet
  const open = $derived(`intent://store/${repo}#Intent;scheme=relevance;package=pw.digga.relevance;S.browser_fallback_url=${encodeURIComponent(apk)};end`);
</script>

<section class="card pad app" id="android">
  <div>
    <h2>Relevance for Android</h2>
    <p>Installs these apps on your phone and keeps them up to date. It works next to F-Droid.</p>
    <div class="acts">
      {#if phone && repo}<a class="btn sm" href={open} data-native use:ripple><Icon name="open_in_new" size={18} /> Open in the app</a>{/if}
      <a class="btn sm" class:soft={phone && repo} href={apk} data-native use:ripple><Icon name="download" size={18} /> Get the app</a>
    </div>
  </div>
  {#if !phone}<QR text={apk} size={118} />{/if}
</section>

<style>
  .app {
    display: flex;
    gap: 18px;
    align-items: center;
    background: color-mix(in srgb, var(--terra-c) 46%, var(--surface));
  }
  .app > div:first-child {
    flex: 1;
    min-width: 0;
  }
  p {
    margin: 0 0 12px;
  }
  .acts {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
  }
  @media (max-width: 520px) {
    .app {
      flex-direction: column;
      align-items: flex-start;
    }
  }
</style>
