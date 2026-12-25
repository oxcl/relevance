<script lang="ts">
  let { value = 0, indeterminate = false, label = false, inside = false, tone = 'olive' }: { inside?: boolean; value?: number; indeterminate?: boolean; label?: boolean; tone?: 'olive' | 'terra' } = $props();
  const pct = $derived(Math.round(Math.max(0, Math.min(1, value)) * 100));
</script>

<div class="wrap">
  <div class="bar {tone}" class:tall={inside} class:indeterminate role="progressbar" aria-valuenow={pct} aria-valuemin="0" aria-valuemax="100">
    <div class="fill" style="clip-path:inset(0 {indeterminate ? 0 : (1 - Math.max(0, Math.min(1, value))) * 100}% 0 0 round 99px)">
      <span class="shine"></span>
    </div>
    {#if inside && !indeterminate}<span class="in" class:out={pct < 12} style="left:{Math.max(0, Math.min(1, value)) * 100}%">{pct}%</span>{/if}
  </div>
  {#if label && !inside && !indeterminate}<span class="pct">{pct}%</span>{/if}
</div>

<style>
  .wrap {
    display: flex;
    align-items: center;
    gap: 12px;
  }
  .bar {
    flex: 1;
    position: relative;
    height: 10px;
    border-radius: 999px;
    background: var(--container-high);
    overflow: visible;
  }
  .tall {
    height: 20px;
  }
  .in {
    position: absolute;
    top: 0;
    line-height: 20px;
    padding: 0 10px;
    font-size: 0.86rem;
    font-weight: 700;
    font-variant-numeric: tabular-nums;
    color: var(--on-olive);
    transform: translateX(-100%);
    transition: left 0.9s var(--ease-emph), color 0.3s;
  }
  .terra .in {
    color: var(--on-terra);
  }
  .in.out {
    color: var(--text-2);
    transform: none;
  }
  .fill {
    position: absolute;
    inset: 0;
    border-radius: inherit;
    background: linear-gradient(90deg, color-mix(in srgb, var(--olive) 75%, #fff), var(--olive));
    transition: clip-path 0.9s var(--ease-emph);
    overflow: hidden;
  }
  .terra .fill {
    background: linear-gradient(90deg, color-mix(in srgb, var(--terra) 70%, #fff), var(--terra));
  }
  .shine {
    position: absolute;
    inset: 0;
    background: linear-gradient(100deg, transparent 20%, rgba(255, 255, 255, 0.45) 50%, transparent 80%);
    transform: translateX(-100%);
    animation: shine 1.8s ease-in-out infinite;
  }
  .indeterminate .fill {
    background: var(--container-high);
  }
  .indeterminate .shine {
    background: linear-gradient(90deg, transparent, var(--olive), transparent);
    animation-duration: 1.3s;
  }
  @keyframes shine {
    to {
      transform: translateX(100%);
    }
  }
  .pct {
    flex: 0 0 auto;
    min-width: 3.2em;
    text-align: right;
    font: 600 0.95rem var(--font);
    font-variant-numeric: tabular-nums;
    color: var(--text);
  }
</style>
