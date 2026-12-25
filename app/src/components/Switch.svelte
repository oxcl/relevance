<script lang="ts">
  let { checked = $bindable(false), disabled = false, label = '', onchange }: { checked?: boolean; disabled?: boolean; label?: string; onchange?: (v: boolean) => void } = $props();
</script>

<button
  type="button"
  role="switch"
  aria-checked={checked}
  aria-label={label}
  class="switch"
  class:on={checked}
  {disabled}
  onclick={(e) => {
    e.stopPropagation();
    checked = !checked;
    onchange?.(checked);
  }}
>
  <span class="handle"></span>
</button>

<style>
  .switch {
    position: relative;
    flex: 0 0 auto;
    width: 50px;
    height: 28px;
    border-radius: 999px;
    border: 0;
    background: var(--sand);
    cursor: pointer;
    padding: 0;
    transition: background-color 0.3s var(--ease), box-shadow 0.3s;
    -webkit-tap-highlight-color: transparent;
  }
  .switch.on {
    background: var(--olive);
  }
  .switch:disabled {
    opacity: 0.4;
    cursor: default;
  }
  .handle {
    position: absolute;
    top: 50%;
    left: 3px;
    width: 22px;
    height: 22px;
    border-radius: 50%;
    background: var(--surface);
    color: var(--olive);
    box-shadow: 0 1px 3px rgba(70, 40, 10, 0.25);
    display: grid;
    place-items: center;
    transform: translate(0, -50%);
    transition:
      transform 0.45s var(--ease-spring),
      width 0.3s var(--ease),
      height 0.3s var(--ease),
      left 0.3s var(--ease),
      background-color 0.3s;
  }
  .switch.on .handle {
    background: var(--on-olive);
    transform: translate(22px, -50%);
  }
  .switch:active .handle {
    width: 25px;
  }
  .switch:hover .handle::after {
    content: '';
    position: absolute;
    inset: -8px;
    border-radius: 50%;
    background: currentColor;
    opacity: 0.08;
  }
</style>
