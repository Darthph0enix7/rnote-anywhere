<script lang="ts">
  // Exporting a note, its pages or the selection, laid out like the desktop's
  // export dialogs (crates/rnote-ui/data/ui/dialogs/export.ui): the preview
  // beside the options when the dialog is wide, above them when narrow; the
  // options as AdwPreferencesGroups of rows in desktop order and wording
  // (Export Preferences: With Background, With Pattern, Optimize for
  // Printing, Export Format, Page Order, Bitmap Scale-Factor, Jpeg Quality,
  // Margin), the page naming card and the stem name for pages.
  //
  // Progress is shown while the exporter works and can be cancelled; several
  // files are downloaded one after the other; things that could not be
  // exported are shown in plain words.
  import Dialog from './Dialog.svelte';
  import PreviewPane from './PreviewPane.svelte';
  import { onDestroy, onMount } from 'svelte';
  import {
    DOC_EXPORT_DEFAULTS, DOC_PAGES_EXPORT_DEFAULTS, SELECTION_EXPORT_DEFAULTS,
    TransferError, type Transfer, type ExportResult, type DocExportPrefs, type DocPagesExportPrefs, type SelectionExportPrefs,
  } from '../editor/transfer';
  import { transferErrorText, saveExportedFile, exportBaseName } from './transfer-ui';

  interface Props {
    which: 'document' | 'pages' | 'selection';
    title: string;
    hasSelection: boolean;
    transfer: Transfer | null;
    onClose: () => void;
  }
  let { which, title, hasSelection, transfer, onClose }: Props = $props();

  // Derived: App swaps one export dialog for another in the same slot, so the
  // title must follow the `which` prop.
  const heading = $derived(which === 'document' ? 'Export Document' : which === 'pages' ? 'Export Document Pages' : 'Export Selection');
  // svelte-ignore state_referenced_locally
  const defaults = which === 'document' ? DOC_EXPORT_DEFAULTS : which === 'pages' ? DOC_PAGES_EXPORT_DEFAULTS : SELECTION_EXPORT_DEFAULTS;

  let withBackground = $state(defaults.with_background);
  let withPattern = $state(defaults.with_pattern);
  let optimizePrinting = $state(defaults.optimize_printing);
  let format = $state<string>(defaults.export_format);
  let pageOrder = $state<'row_major' | 'column_major'>('row_major');
  let scaleFactor = $state('bitmap_scalefactor' in defaults ? defaults.bitmap_scalefactor : 1.8);
  let jpgQuality = $state('jpg_quality' in defaults ? defaults.jpg_quality : 85);
  let margin = $state('margin' in defaults ? defaults.margin : 12);
  let stem = $state(title || 'Rnote');
  let running = $state(false);
  let progress = $state<{ done: number; total: number } | null>(null);
  let error = $state<string | null>(null);
  let finished = $state(false);
  let problems = $state<string[]>([]);
  let controller: AbortController | null = null;

  // The live preview. It is made in the transfer worker, so a large document
  // does not block the dialog; only the page that is shown is turned into a
  // picture. A change of an option waits a moment, and an outdated preview is
  // cancelled when the next one starts.
  /** A short pause before a changed option redraws the preview. */
  const PREVIEW_PAUSE_MS = 250;
  let previewUrls = $state<string[]>([]);
  let previewPage = $state(0);
  let previewBusy = $state(false);
  let previewError = $state<string | null>(null);
  let previewTimer: ReturnType<typeof setTimeout> | undefined;
  let previewAbort: AbortController | null = null;
  let previewSerial = 0;
  const previewCount = $derived(previewUrls.length);

  function revokePreviews(urls: string[]): void {
    for (const url of urls) {
      try { URL.revokeObjectURL(url); } catch { /* already gone */ }
    }
  }

  async function runPreview(): Promise<void> {
    if (!transfer) { previewError = 'Exporting is not available in this version yet.'; return; }
    previewAbort?.abort();
    const abort = new AbortController();
    previewAbort = abort;
    const serial = ++previewSerial;
    previewBusy = true;
    try {
      let result: ExportResult;
      if (which === 'selection') {
        const prefs: SelectionExportPrefs = {
          with_background: withBackground, with_pattern: withPattern, optimize_printing: optimizePrinting,
          export_format: 'svg', bitmap_scalefactor: 1, jpg_quality: 85, margin,
        };
        result = await transfer.exportSelection(prefs);
      } else {
        // The preview is always drawn as SVG: it is the page as the options make
        // it look, and it stays sharp at preview size for any export format.
        const prefs: DocPagesExportPrefs = {
          with_background: withBackground, with_pattern: withPattern, optimize_printing: optimizePrinting,
          export_format: 'svg', page_order: pageOrder, bitmap_scalefactor: 1, jpg_quality: 85,
        };
        result = await transfer.exportPages(prefs, { signal: abort.signal });
      }
      if (serial !== previewSerial || abort.signal.aborted) return;
      const old = previewUrls;
      previewUrls = result.files.map((file) => URL.createObjectURL(new Blob([file.bytes as unknown as BlobPart], { type: 'image/svg+xml' })));
      revokePreviews(old);
      previewError = null;
      if (previewPage >= previewUrls.length) previewPage = Math.max(0, previewUrls.length - 1);
    } catch (e) {
      if (abort.signal.aborted || serial !== previewSerial) return;
      previewError = transferErrorText(e);
    } finally {
      if (serial === previewSerial) previewBusy = false;
    }
  }

  /** A changed option: wait a moment before drawing again, so several changes make one preview. */
  function schedulePreview(): void {
    clearTimeout(previewTimer);
    previewTimer = setTimeout(() => void runPreview(), PREVIEW_PAUSE_MS);
  }

  onDestroy(() => {
    clearTimeout(previewTimer);
    previewAbort?.abort();
    revokePreviews(previewUrls);
  });

  // The first preview is drawn as soon as the dialog opens.
  onMount(() => { void runPreview(); });

  const formats = $derived(which === 'document' ? ['svg', 'pdf', 'xopp'] : ['svg', 'png', 'jpeg']);
  const bitmap = $derived(format === 'png' || format === 'jpeg');
  const jpeg = $derived(format === 'jpeg');
  const canGo = $derived(transfer !== null && (which !== 'pages' || stem.trim().length > 0) && (which !== 'selection' || hasSelection));

  function changeFormat(next: string): void {
    format = next;
    finished = false;
    error = null;
    problems = [];
    schedulePreview();
  }

  function touch(): void {
    finished = false;
    error = null;
    problems = [];
    schedulePreview();
  }

  function readNumber(value: string, fallback: number, min: number, max: number, round: boolean): number {
    const n = Number(value);
    if (!Number.isFinite(n)) return fallback;
    const v = Math.min(max, Math.max(min, n));
    return round ? Math.round(v) : v;
  }

  async function run(): Promise<void> {
    if (!transfer) { error = 'Exporting is not available in this version yet.'; return; }
    running = true;
    progress = { done: 0, total: 0 };
    error = null;
    finished = false;
    problems = [];
    controller = new AbortController();
    const onProgress = (done: number, total: number) => { progress = { done, total }; };
    try {
      let result: ExportResult;
      if (which === 'document') {
        const prefs: DocExportPrefs = {
          with_background: withBackground, with_pattern: withPattern, optimize_printing: optimizePrinting,
          export_format: format as DocExportPrefs['export_format'], page_order: pageOrder,
        };
        result = await transfer.exportDocument(title, prefs, { onProgress, signal: controller.signal });
      } else if (which === 'pages') {
        const prefs: DocPagesExportPrefs = {
          with_background: withBackground, with_pattern: withPattern, optimize_printing: optimizePrinting,
          export_format: format as DocPagesExportPrefs['export_format'], page_order: pageOrder,
          bitmap_scalefactor: scaleFactor, jpg_quality: jpgQuality,
        };
        result = await transfer.exportPages(prefs, { onProgress, signal: controller.signal });
      } else {
        const prefs: SelectionExportPrefs = {
          with_background: withBackground, with_pattern: withPattern, optimize_printing: optimizePrinting,
          export_format: format as SelectionExportPrefs['export_format'],
          bitmap_scalefactor: scaleFactor, jpg_quality: jpgQuality, margin,
        };
        result = await transfer.exportSelection(prefs);
      }
      if (result.files.length === 0) { error = 'There was nothing to export.'; return; }
      const base = exportBaseName(stem.trim() || title || 'Rnote');
      // Several files: one download after the other, with a short gap so the
      // browser accepts each one.
      for (let i = 0; i < result.files.length; i += 1) {
        const file = result.files[i]!;
        // Desktop names page files "{stem} - Page 01", "{stem} - Page 02", ... (rnote-engine/src/utils.rs:58).
        const name = which === 'pages' ? `${base} - Page ${String(i + 1).padStart(2, '0')}` : base;
        saveExportedFile(file, name);
        if (i + 1 < result.files.length) await new Promise((r) => setTimeout(r, 350));
      }
      problems = result.problems;
      finished = true;
    } catch (e) {
      if (controller.signal.aborted) {
        error = 'The export was cancelled.';
      } else if (e instanceof TransferError) {
        error = e.message;
      } else {
        error = transferErrorText(e);
      }
    } finally {
      running = false;
      progress = null;
      controller = null;
    }
  }

  function cancelRun(): void {
    controller?.abort();
  }

  function close(): void {
    if (running) { controller?.abort(); return; }
    onClose();
  }
</script>

<Dialog id="export-dialog" title={heading} subtitle={title} wide onEscape={close}>
  <div class="exp" data-testid="export-layout">
    <div class="exp-preview">
      <PreviewPane
        page={previewCount > 0 ? previewPage + 1 : 1}
        count={previewCount}
        src={previewUrls[previewPage] ?? null}
        busy={previewBusy}
        error={previewError}
        onPage={(n) => { previewPage = Math.min(Math.max(n - 1, 0), Math.max(0, previewCount - 1)); }}
      />
    </div>
    <div class="exp-options">
      {#if !transfer}
        <p class="notice" data-testid="export-unavailable">Exporting is not available in this version yet.</p>
      {/if}

      {#if which === 'pages'}
        <section class="group">
          <div class="boxed">
            <div class="boxed-row exp-naming">
              <span class="title">Page Files Naming:</span>
              <code class="exp-naming-info" data-testid="export-naming">{stem || 'Rnote'} - Page 01.{format}, {stem || 'Rnote'} - Page 02.{format}…</code>
            </div>
            <div class="boxed-row exp-stem-row">
              <label class="texts" for="export-stem">
                <span class="title">Export Files Stem Name</span>
              </label>
              <input id="export-stem" class="input exp-stem" type="text" data-autofocus bind:value={stem} data-testid="export-stem" oninput={touch} />
            </div>
          </div>
        </section>
      {/if}

      <section class="group" aria-labelledby="export-prefs-title">
        <h3 class="group-title" id="export-prefs-title">Export Preferences</h3>
        <div class="boxed">
          <label class="boxed-row">
            <span class="texts">
              <span class="title">With Background</span>
              <span class="subtitle">Set whether the background should be exported</span>
            </span>
            <input class="switch" type="checkbox" role="switch" checked={withBackground} data-testid="export-background" onchange={(e) => { withBackground = (e.currentTarget as HTMLInputElement).checked; touch(); }} />
          </label>
          <label class="boxed-row">
            <span class="texts">
              <span class="title">With Pattern</span>
              <span class="subtitle">Set whether the background pattern should be exported</span>
            </span>
            <input class="switch" type="checkbox" role="switch" checked={withPattern} disabled={!withBackground} data-testid="export-pattern" onchange={(e) => { withPattern = (e.currentTarget as HTMLInputElement).checked; touch(); }} />
          </label>
          <label class="boxed-row">
            <span class="texts">
              <span class="title">Optimize for Printing</span>
              <span class="subtitle">Set whether the content should be optimized for printing</span>
            </span>
            <input class="switch" type="checkbox" role="switch" checked={optimizePrinting} data-testid="export-printing" onchange={(e) => { optimizePrinting = (e.currentTarget as HTMLInputElement).checked; touch(); }} />
          </label>
          <div class="boxed-row exp-choice">
            <label class="texts" for="export-format">
              <span class="title">Export Format</span>
              <span class="subtitle">{which === 'document' ? 'The export format' : 'The export image format'}</span>
            </label>
            <select id="export-format" class="input exp-select" value={format} data-testid="export-format" onchange={(e) => changeFormat((e.currentTarget as HTMLSelectElement).value)}>
              {#each formats as f (f)}
                <option value={f}>{f === 'svg' ? 'Svg' : f === 'pdf' ? 'Pdf' : f === 'png' ? 'Png' : f === 'jpeg' ? 'Jpeg' : 'Xopp'}</option>
              {/each}
            </select>
          </div>
          {#if which !== 'selection'}
            <div class="boxed-row exp-choice">
              <label class="texts" for="export-order">
                <span class="title">Page Order</span>
                <span class="subtitle">The page order when documents with layouts that expand in horizontal and vertical directions are cut into pages</span>
              </label>
              <select id="export-order" class="input exp-select" value={pageOrder} data-testid="export-order" onchange={(e) => { pageOrder = (e.currentTarget as HTMLSelectElement).value as 'row_major' | 'column_major'; touch(); }}>
                <option value="row_major">Horizontal First</option>
                <option value="column_major">Vertical First</option>
              </select>
            </div>
          {/if}
          {#if which !== 'document'}
            <div class="boxed-row">
              <label class="texts" for="export-scale">
                <span class="title">Bitmap Scale-Factor</span>
                <span class="subtitle">Set the bitmap scale factor in relation to the actual size on the document</span>
              </label>
              <span class="spin">
                <input id="export-scale" class="input input-num" type="number" min="0.1" max="10" step="0.1" value={scaleFactor} disabled={!bitmap} data-testid="export-scale" onchange={(e) => { scaleFactor = readNumber((e.currentTarget as HTMLInputElement).value, scaleFactor, 0.1, 10, false); touch(); }} />
              </span>
            </div>
            <div class="boxed-row">
              <label class="texts" for="export-quality">
                <span class="title">Jpeg Quality</span>
                <span class="subtitle">Set the quality of the Jpeg image (1 - 100)</span>
              </label>
              <span class="spin">
                <input id="export-quality" class="input input-num" type="number" min="1" max="100" step="1" value={jpgQuality} disabled={!jpeg} data-testid="export-quality" onchange={(e) => { jpgQuality = readNumber((e.currentTarget as HTMLInputElement).value, jpgQuality, 1, 100, true); touch(); }} />
              </span>
            </div>
          {/if}
          {#if which === 'selection'}
            <div class="boxed-row">
              <label class="texts" for="export-margin">
                <span class="title">Margin</span>
                <span class="subtitle">Set the margin around the selected area</span>
              </label>
              <span class="spin">
                <input id="export-margin" class="input input-num" type="number" min="0" max="1000" step="1" value={margin} data-testid="export-margin" onchange={(e) => { margin = readNumber((e.currentTarget as HTMLInputElement).value, margin, 0, 1000, true); touch(); }} />
              </span>
            </div>
          {/if}
        </div>
      </section>

      {#if running}
        <div class="progress" role="status" aria-live="polite" data-testid="export-progress">
          <div class="pbar"><span class="pfill" style="width: {(progress && progress.total > 0) ? Math.round((progress.done / progress.total) * 100) : 5}%"></span></div>
          <span class="pmsg">{progress && progress.total > 0 ? `${progress.done} of ${progress.total} done` : 'Exporting…'}</span>
        </div>
      {/if}
      {#if error}<p class="form-error" role="alert" data-testid="export-error">{error}</p>{/if}
      {#if finished}
        <p class="form-ok" role="status" data-testid="export-done">Saved. Check your Downloads.</p>
      {/if}
      {#if problems.length > 0}
        <div class="problems" role="status" data-testid="export-problems">
          <p class="problems-head">Some things could not be exported:</p>
          <ul>{#each problems as p (p)}<li>{p}</li>{/each}</ul>
        </div>
      {/if}
    </div>
  </div>

  {#snippet actions()}
    {#if running}
      <button class="pill" type="button" data-testid="export-cancel" onclick={cancelRun}>Cancel</button>
    {:else}
      <button class="pill" type="button" onclick={onClose}>Cancel</button>
    {/if}
    <button class="pill suggested" type="button" data-testid="export-go" disabled={!canGo || running} onclick={() => void run()}>Export</button>
  {/snippet}
</Dialog>

<style>
  /* Preview beside the options when the dialog is wide, above them when narrow. */
  .exp { display: grid; grid-template-columns: 1fr; gap: 14px; min-height: 0; }
  @media (min-width: 700px) {
    .exp { grid-template-columns: minmax(0, 1.15fr) minmax(260px, 0.85fr); align-items: start; }
    .exp-preview { position: sticky; top: 0; }
  }
  .exp-preview, .exp-options { min-width: 0; }
  .exp-options { display: flex; flex-direction: column; gap: 14px; }
  .exp-naming { flex-wrap: wrap; gap: 4px 10px; }
  .exp-naming-info { font-size: 0.78rem; color: var(--text-dim); font-family: ui-monospace, 'SF Mono', Menlo, Consolas, monospace; overflow-wrap: anywhere; }
  .exp-stem-row { gap: 10px; }
  .exp-stem { flex: 1 1 140px; min-width: 0; width: auto; text-align: left; }
  /* The list goes below the text where both do not fit side by side */
  .exp-choice { flex-wrap: wrap; gap: 8px 12px; }
  .exp-choice .texts { flex: 1 1 150px; }
  .exp-select { flex: 0 0 auto; width: auto; max-width: 100%; margin-left: auto; }
  .exp-options .spin input { width: 8ch; min-height: 32px; padding: 4px 8px; border: 1px solid var(--border); border-radius: 8px; background: var(--surface); text-align: center; }
  .exp-options .spin input:disabled { opacity: 0.45; }
  .notice { margin: 0; padding: 10px 12px; border-radius: 10px; background: var(--accent-soft); color: var(--text); font-size: 0.86rem; }
  .form-error { margin: 0; color: var(--danger); font-size: 0.86rem; }
  .form-ok { margin: 0; color: var(--accent-strong); font-size: 0.86rem; }
  .problems { margin: 0; padding: 10px 12px; border-radius: 10px; background: var(--danger-soft); color: var(--text); font-size: 0.86rem; }
  .problems-head { margin: 0 0 4px; font-weight: 600; }
  .problems ul { margin: 0; padding-left: 18px; }
  .progress { display: flex; flex-direction: column; gap: 6px; }
  .pbar { height: 8px; border-radius: 999px; background: var(--border); overflow: hidden; }
  .pfill { display: block; height: 100%; background: var(--accent); transition: width 160ms ease; }
  .pmsg { font-size: 0.8rem; color: var(--text-dim); }
  @media (prefers-reduced-motion: reduce) { .pfill { transition: none; } }
</style>
