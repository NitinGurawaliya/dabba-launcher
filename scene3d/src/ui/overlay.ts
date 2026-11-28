export interface OverlayCharacter {
  id: string;
  label: string;
}

export interface OverlayOptions {
  characters: OverlayCharacter[];
  /** `null` = frame everyone. */
  onFocus(id: string | null): void;
  /** `null` = everyone waves. */
  onWave(id: string | null): void;
}

export interface Overlay {
  setFocused(id: string | null): void;
  dispose(): void;
}

/** Minimal DOM overlay: focus buttons, a wave button and keyboard shortcuts (1..n, W). */
export function createOverlay(container: HTMLElement, opts: OverlayOptions): Overlay {
  let focused: string | null = null;
  const panel = document.createElement('div');
  panel.className = 'overlay';

  const focusRow = document.createElement('div');
  focusRow.className = 'overlay__row';
  focusRow.setAttribute('role', 'group');
  focusRow.setAttribute('aria-label', 'Camera focus');

  const entries: Array<{ id: string | null; label: string }> = [
    { id: null, label: 'Everyone' },
    ...opts.characters,
  ];
  const focusButtons = entries.map(({ id, label }, i) => {
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.textContent = label;
    btn.title = `Focus ${label} (${i + 1})`;
    btn.addEventListener('click', () => opts.onFocus(id));
    focusRow.append(btn);
    return { id, btn };
  });

  const waveBtn = document.createElement('button');
  waveBtn.type = 'button';
  waveBtn.className = 'overlay__wave';
  waveBtn.textContent = 'Wave';
  waveBtn.title = 'Wave (W)';
  waveBtn.addEventListener('click', () => opts.onWave(focused));

  const hint = document.createElement('p');
  hint.className = 'overlay__hint';
  hint.textContent = 'Drag to orbit · scroll to zoom · click a character to wave';

  const controls = document.createElement('div');
  controls.className = 'overlay__controls';
  controls.append(focusRow, waveBtn);
  panel.append(controls, hint);
  container.append(panel);

  const onKey = (e: KeyboardEvent) => {
    if (e.target instanceof HTMLInputElement || e.metaKey || e.ctrlKey || e.altKey) return;
    const n = Number(e.key);
    if (Number.isInteger(n) && n >= 1 && n <= entries.length) opts.onFocus(entries[n - 1].id);
    else if (e.key.toLowerCase() === 'w') opts.onWave(focused);
  };
  window.addEventListener('keydown', onKey);

  const overlay: Overlay = {
    setFocused(id) {
      focused = id;
      for (const { id: bid, btn } of focusButtons) btn.setAttribute('aria-pressed', String(bid === id));
      const name = opts.characters.find((c) => c.id === id)?.label;
      waveBtn.textContent = name ? `Wave ${name}` : 'Everyone wave';
    },
    dispose() {
      window.removeEventListener('keydown', onKey);
      panel.remove();
    },
  };
  overlay.setFocused(null);
  return overlay;
}
