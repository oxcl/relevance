<script lang="ts">
  import type { Snippet } from 'svelte';
  import { parallax } from '$lib/ui.svelte';
  let {
    title,
    subtitle = '',
    art,
    artWidth = 560,
    banner = false,
    top = false,
    children,
    eyebrow,
  }: { title: string; subtitle?: string; art: string; artWidth?: number; banner?: boolean; top?: boolean; children?: Snippet; eyebrow?: Snippet } = $props();
</script>

<!-- `top`: the painting climbs behind the page header; `banner`: it spans the page behind the title -->
<section class="hero" class:banner class:top style="--w:{artWidth}px">
  <div class="art-wrap" aria-hidden="true">
    <img class="art" src="/art/{art}.webp" alt="" use:parallax={0.04} />
  </div>
  <div class="text">
    {#if eyebrow}<div class="eyebrow">{@render eyebrow()}</div>{/if}
    <h1 class="display">{title}</h1>
    {#if subtitle}<p class="sub">{subtitle}</p>{/if}
    {#if children}<div class="extra">{@render children()}</div>{/if}
  </div>
</section>

<style>
  .hero {
    position: relative;
    display: flex;
    align-items: center;
    min-height: 196px;
    margin: 0 0 14px;
    isolation: isolate;
  }
  .hero.top {
    min-height: 172px;
  }
  .text {
    position: relative;
    z-index: 1;
    max-width: min(600px, 53%);
    padding: 10px 0;
  }
  .display {
    animation: title-in 0.7s var(--ease-out) both;
  }
  @keyframes title-in {
    from {
      opacity: 0;
      transform: translateY(8px);
      letter-spacing: -0.005em;
    }
  }
  .sub {
    margin: 10px 0 0;
    color: var(--text-2);
    font-size: 1.05rem;
    line-height: 1.5;
    animation: rise 0.7s var(--ease-out) 0.12s both;
  }
  .extra {
    margin-top: 12px;
    animation: rise 0.7s var(--ease-out) 0.2s both;
  }
  .eyebrow {
    margin-bottom: 10px;
    animation: rise 0.5s var(--ease-out) both;
  }
  .art-wrap {
    position: absolute;
    z-index: 0;
    right: calc(-1 * clamp(0px, 1.4vw, 20px));
    top: -14px;
    bottom: -14px;
    width: min(var(--w), 46%);
    pointer-events: none;
    /* painted in from right to left, like a wash spreading over paper */
    -webkit-mask: linear-gradient(100deg, transparent 35%, #000 65%) 100% 0 / 300% 100%;
    mask: linear-gradient(100deg, transparent 35%, #000 65%) 100% 0 / 300% 100%;
    animation: paint 1.4s var(--ease-out) both;
  }
  @keyframes paint {
    from {
      -webkit-mask-position: 0 0;
      mask-position: 0 0;
    }
  }
  .art-wrap img {
    display: block;
    width: 100%;
    height: 100%;
    object-fit: contain;
    object-position: right center;
  }
  .top .art-wrap {
    width: min(var(--w), 72%);
    top: -66px;
    right: calc(-1 * clamp(16px, 3vw, 40px));
  }
  .top .art-wrap img {
    object-fit: cover;
    object-position: right bottom;
    -webkit-mask-image: linear-gradient(90deg, transparent, #000 38%);
    mask-image: linear-gradient(90deg, transparent, #000 38%);
  }

  .banner {
    align-items: flex-start;
    min-height: 206px;
  }
  .banner .text {
    padding-top: 0;
  }
  .banner .sub {
    font-size: 1.3rem;
    font-weight: 600;
  }
  .banner .art-wrap {
    top: -66px;
    left: 0;
    right: calc(-1 * clamp(16px, 3vw, 36px));
    bottom: -14px;
    width: auto;
  }
  .banner .art-wrap img {
    object-fit: cover;
    object-position: right 78%;
    -webkit-mask-image: linear-gradient(90deg, transparent 12%, rgba(0, 0, 0, 0.5) 40%, #000 60%);
    mask-image: linear-gradient(90deg, transparent 12%, rgba(0, 0, 0, 0.5) 40%, #000 60%);
  }

  @media (max-width: 760px) {
    .hero,
    .hero.top {
      min-height: 0;
      align-items: flex-start;
      margin-bottom: 10px;
      padding-bottom: 148px;
    }
    .text {
      max-width: 100%;
      padding: 0;
    }
    .art-wrap,
    .top .art-wrap {
      left: -8px;
      right: -8px;
      top: auto;
      bottom: 0;
      width: auto;
      height: 146px;
    }
    .art-wrap img,
    .top .art-wrap img {
      object-fit: contain;
      object-position: center;
      -webkit-mask-image: none;
      mask-image: none;
    }
    .sub {
      font-size: 0.98rem;
      margin-top: 6px;
    }
    .banner .sub {
      font-size: 1.05rem;
    }
    .banner {
      padding-bottom: 110px;
    }
    .banner .art-wrap {
      left: -16px;
      right: -16px;
      top: auto;
      bottom: -12px;
      height: 200px;
      z-index: -1;
    }
    .banner .art-wrap img {
      object-fit: cover;
      object-position: 84% 60%;
      -webkit-mask-image: linear-gradient(180deg, transparent, #000 45%);
      mask-image: linear-gradient(180deg, transparent, #000 45%);
    }
  }
</style>
