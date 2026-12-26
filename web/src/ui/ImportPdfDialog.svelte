<script lang="ts">
  // Importing a PDF, laid out like desktop's import dialog
  // (crates/rnote-ui/data/ui/dialogs/import.ui): an Info card with the file
  // name and page count, then a "Pdf Import Preferences" group with Start
  // Page, End Page, Adjust Document, Page Width (%), Page Spacing, Pages Type
  // (Vector | Bitmap as linked toggles) and Bitmap Scale-Factor.
  //
  // The file is opened with the transfer helper first, so the page count and
  // the password prompt work. The password prompt is an AdwAlertDialog in
  // import.ui ("Encrypted PDF" / "Enter the PDF password", Cancel and
  // Unlock). The import shows its progress, can be cancelled, and reports
  // what could not be imported in plain words.
  import { onDestroy } from 'svelte';
  import Dialog from './Dialog.svelte';
  import { toast } from './state.svelte';
  import {
    PDF_IMPORT_DEFAULTS, TransferError, type Transfer, type PdfSource, type PdfImportPrefs,
  } from '../editor/transfer';
  import { transferErrorText } from './transfer-ui';

  interface Props {
    name: string;
    bytes: Uint8Array;
    transfer: Transfer | null;
    onClose: () => void;
  }
  let { name, bytes, transfer, onClose }: Props = $props();

  let source = $state<PdfSource | null>(null);
  let pageCount = $state(0);
  let opening = $state(false);
  let openError = $state<string | null>(null);
  let needsPassword = $state(false);
  let password = $state('');
  let passwordError = $state('');

  let startPage = $state(1);
  let endPage = $state(1);
  let adjustDocument = $state(PDF_IMPORT_DEFAULTS.adjust_document);
  let pageWidthPerc = $state(PDF_IMPORT_DEFAULTS.page_width_perc);
  let pageSpacing = $state<'continuous' | 'one_per_document_page'>(PDF_IMPORT_DEFAULTS.page_spacing);
  let pagesType = $state<'bitmap' | 'vector'>(PDF_IMPORT_DEFAULTS.pages_type);
  let scaleFactor = $state(PDF_IMPORT_DEFAULTS.bitmap_scalefactor);
  let importing = $state(false);
  let progress = $state<{ done: number; total: number } | null>(null);
  let error = $state<string | null>(null);
  let problems = $state<string[]>([]);
  let controller: AbortController | null = null;
  let opened = false;

  async function openPdf(pw?: string): Promise<void> {
    if (!transfer) { openError = 'Opening PDFs is not available in this version.'; return; }
    if (opening) return;
    opening = true;
    openError = null;
    passwordError = '';
    try {
      source = await transfer.openPdf(bytes, pw);
      pageCount = source.pageCount;
      endPage = pageCount;
      startPage = 1;
      needsPassword = false;
      password = '';
    } catch (e) {
      if (e instanceof TransferError && e.code === 'password-needed') {
        needsPassword = true;
      } else if (e instanceof TransferError && e.code === 'password-wrong') {
        needsPassword = true;
        passwordError = 'That password is not correct. Please try again.';
        password = '';
      } else {
        openError = e instanceof TransferError ? e.message : transferErrorText(e);
      }
    } finally {
      opening = false;
    }
  }

  $effect(() => {
    if (opened) return;
    opened = true;
    void openPdf();
  });

  function submitPassword(): void {
    if (!password) { passwordError = 'Enter the password of this PDF.'; return; }
    void openPdf(password);
  }

  function clampPage(value: number, min: number, max: number, fallback: number): number {
    const n = Number(value);
    if (!Number.isFinite(n)) return fallback;
    return Math.min(max, Math.max(min, Math.round(n)));
  }

  async function runImport(): Promise<void> {
    if (!source) return;
    importing = true;
    error = null;
    problems = [];
    progress = { done: 0, total: Math.max(1, endPage - startPage + 1) };
    controller = new AbortController();
    try {
      const prefs: PdfImportPrefs = {
        page_width_perc: pageWidthPerc,
        page_spacing: pageSpacing,
        pages_type: pagesType,
        bitmap_scalefactor: scaleFactor,
        adjust_document: adjustDocument,
      };
      const result = await source.insert(prefs, {
        first: startPage,
        last: endPage,
        onProgress: (done, total) => { progress = { done, total }; },
        signal: controller.signal,
      });
      problems = result.problems;
      if (result.inserted > 0) toast(`${result.inserted} page${result.inserted === 1 ? '' : 's'} of ${name} were added to the note.`);
      if (result.problems.length === 0) finish();
      else importing = false;
    } catch (e) {
      if (controller.signal.aborted) {
        error = 'The import was cancelled. Nothing was added.';
      } else {
        error = e instanceof TransferError ? e.message : transferErrorText(e);
      }
    } finally {
      importing = false;
      progress = null;
      controller = null;
    }
  }

  function cancelRun(): void {
    controller?.abort();
  }

  function finish(): void {
    source?.close();
    onClose();
  }

  function close(): void {
    if (importing) { controller?.abort(); return; }
    source?.close();
    onClose();
  }

  onDestroy(() => {
    controller?.abort();
    source?.close();
  });
</script>

<Dialog id="import-pdf-dialog" title={needsPassword ? 'Encrypted PDF' : 'Import Pdf'} subtitle={needsPassword ? 'is password protected' : name} alert={needsPassword} onEscape={close}>
  {#if needsPassword}
    <div class="boxed" data-testid="pdf-password-box">
      <label class="boxed-row pdf-pw-row">
        <span class="texts">
          <span class="title">Enter the PDF password</span>
          {#if name}<span class="subtitle">{name}</span>{/if}
        </span>
        <input
          class="input pdf-pw"
          type="password"
          autocomplete="off"
          aria-label="Enter the PDF password"
          data-autofocus
          data-testid="pdf-password"
          bind:value={password}
          onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); submitPassword(); } }}
        />
      </label>
    </div>
    {#if passwordError}<p class="form-error" role="alert" data-testid="pdf-password-error">{passwordError}</p>{/if}
  {:else}
    {#if opening}<p class="muted" data-testid="pdf-opening">Opening {name}…</p>{/if}
    {#if openError}<p class="notice" role="alert" data-testid="pdf-open-error">{openError}</p>{/if}
    {#if source}
      <div class="card pdf-info" data-testid="pdf-info">
        <h3 class="pdf-info-title">Info</h3>
        <dl class="pdf-info-list">
          <div><dt>File name</dt><dd>{name}</dd></div>
          <div><dt>Pages</dt><dd data-testid="pdf-pages">{pageCount}</dd></div>
        </dl>
      </div>
      <section class="group" aria-labelledby="pdf-prefs-title">
        <h3 class="group-title" id="pdf-prefs-title">Pdf Import Preferences</h3>
        <div class="boxed">
          <div class="boxed-row">
            <label class="texts" for="pdf-start"><span class="title">Start Page</span></label>
            <span class="spin">
              <input id="pdf-start" class="input input-num" type="number" min="1" max={pageCount} step="1" value={startPage} disabled={importing} data-testid="pdf-start" onchange={(e) => { startPage = clampPage(Number((e.currentTarget as HTMLInputElement).value), 1, pageCount, 1); if (endPage < startPage) endPage = startPage; }} />
            </span>
          </div>
          <div class="boxed-row">
            <label class="texts" for="pdf-end"><span class="title">End Page</span></label>
            <span class="spin">
              <input id="pdf-end" class="input input-num" type="number" min="1" max={pageCount} step="1" value={endPage} disabled={importing} data-testid="pdf-end" onchange={(e) => { endPage = clampPage(Number((e.currentTarget as HTMLInputElement).value), 1, pageCount, pageCount); if (startPage > endPage) startPage = endPage; }} />
            </span>
          </div>
          <label class="boxed-row">
            <span class="texts">
              <span class="title">Adjust Document</span>
              <span class="subtitle">Whether the document layout should be adjusted to the Pdf</span>
            </span>
            <input class="switch" type="checkbox" role="switch" checked={adjustDocument} disabled={importing} data-testid="pdf-adjust" onchange={(e) => (adjustDocument = (e.currentTarget as HTMLInputElement).checked)} />
          </label>
          <div class="boxed-row">
            <label class="texts" for="pdf-width">
              <span class="title">Page Width (%)</span>
              <span class="subtitle">Set the width of imported Pdf's in percentage to the format width</span>
            </label>
            <span class="spin">
              <input id="pdf-width" class="input input-num" type="number" min="1" max="100" step="1" value={pageWidthPerc} disabled={adjustDocument || importing} data-testid="pdf-width" onchange={(e) => { pageWidthPerc = clampPage(Number((e.currentTarget as HTMLInputElement).value), 1, 100, 50); }} />
            </span>
          </div>
          <div class="boxed-row">
            <label class="texts" for="pdf-spacing">
              <span class="title">Page Spacing</span>
              <span class="subtitle">How Pdf pages are spaced</span>
            </label>
            <select id="pdf-spacing" class="input pdf-select" value={pageSpacing} disabled={importing} data-testid="pdf-spacing" onchange={(e) => (pageSpacing = (e.currentTarget as HTMLSelectElement).value as 'continuous' | 'one_per_document_page')}>
              <option value="continuous">Continuous</option>
              <option value="one_per_document_page">One per Document Page</option>
            </select>
          </div>
          <div class="boxed-row">
            <span class="texts">
              <span class="title">Pages Type</span>
              <span class="subtitle">Set whether Pdf's should be imported as vector or bitmap images</span>
            </span>
            <div class="linked pdf-type" role="group" aria-label="Pages Type">
              <button class="pill" type="button" aria-pressed={pagesType === 'vector'} disabled={importing} data-testid="pdf-type-vector" onclick={() => (pagesType = 'vector')}>Vector</button>
              <button class="pill" type="button" aria-pressed={pagesType === 'bitmap'} disabled={importing} data-testid="pdf-type-bitmap" onclick={() => (pagesType = 'bitmap')}>Bitmap</button>
            </div>
            <select id="pdf-type" class="visually-hidden" tabindex="-1" aria-hidden="true" value={pagesType} data-testid="pdf-type">
              <option value="vector">Vector</option>
              <option value="bitmap">Bitmap</option>
            </select>
          </div>
          <div class="boxed-row">
            <label class="texts" for="pdf-scale">
              <span class="title">Bitmap Scale-Factor</span>
              <span class="subtitle">Set the bitmap scale factor in relation to the actual size on the document</span>
            </label>
            <span class="spin">
              <input id="pdf-scale" class="input input-num" type="number" min="0.1" max="10" step="0.1" value={scaleFactor} disabled={pagesType !== 'bitmap' || importing} data-testid="pdf-scale" onchange={(e) => { const n = Number((e.currentTarget as HTMLInputElement).value); scaleFactor = Number.isFinite(n) ? Math.min(10, Math.max(0.1, n)) : 1.8; }} />
            </span>
          </div>
        </div>
      </section>
      {#if importing}
        <div class="progress" role="status" aria-live="polite" data-testid="pdf-progress">
          <div class="pbar"><span class="pfill" style="width: {(progress && progress.total > 0) ? Math.round((progress.done / progress.total) * 100) : 5}%"></span></div>
          <span class="pmsg">{progress && progress.total > 0 ? `${progress.done} of ${progress.total} pages` : 'Importing…'}</span>
        </div>
      {/if}
      {#if error}<p class="form-error" role="alert" data-testid="pdf-error">{error}</p>{/if}
      {#if problems.length > 0}
        <div class="problems" role="status" data-testid="pdf-problems">
          <p class="problems-head">Some pages could not be imported:</p>
          <ul>{#each problems as p (p)}<li>{p}</li>{/each}</ul>
        </div>
      {/if}
    {/if}
  {/if}
  {#snippet actions()}
    {#if needsPassword}
      <button class="pill" type="button" onclick={close}>Cancel</button>
      <button class="pill suggested" type="button" data-testid="pdf-unlock" disabled={opening} onclick={submitPassword}>{opening ? 'Opening…' : 'Unlock'}</button>
    {:else if importing}
      <button class="pill" type="button" data-testid="pdf-cancel" onclick={cancelRun}>Cancel</button>
    {:else if problems.length > 0}
      <button class="pill" type="button" onclick={close}>Cancel</button>
      <button class="pill suggested" type="button" data-testid="pdf-close" onclick={finish}>Done</button>
    {:else}
      <button class="pill" type="button" onclick={close}>Cancel</button>
      <button class="pill suggested" type="button" data-testid="pdf-import" disabled={!source || importing || startPage > endPage} onclick={() => void runImport()}>Import</button>
    {/if}
  {/snippet}
</Dialog>

<style>
  /* Desktop's card + "title-4" headed Info block (import.ui:47-77). */
  .card { border-radius: var(--radius-card); background: var(--card-bg); box-shadow: 0 0 0 1px var(--card-line); padding: 12px 16px; }
  .pdf-info-title { margin: 0 0 8px; text-align: center; font-size: 1.05rem; font-weight: 700; }
  .pdf-info-list { margin: 0; display: flex; flex-direction: column; gap: 4px; }
  .pdf-info-list > div { display: flex; gap: 10px; font-size: 0.88rem; }
  .pdf-info-list dt { color: var(--text-dim); min-width: 110px; }
  .pdf-info-list dd { margin: 0; overflow-wrap: anywhere; }
  /* The hidden select keeps the desktop test id without a second visible control. */
  .visually-hidden { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); white-space: nowrap; opacity: 0; pointer-events: none; }
  .pdf-select { flex: 0 1 210px; min-width: 0; max-width: 62%; }
  .pdf-type { flex: 0 0 auto; }
  .pdf-type .pill { min-height: 32px; padding: 4px 12px; }
  .boxed-row .spin input { width: 8ch; min-height: 32px; padding: 4px 8px; border: 1px solid var(--border); border-radius: 8px; background: var(--surface); text-align: center; }
  .boxed-row .spin input:disabled { opacity: 0.45; }
  .pdf-pw-row { flex-direction: column; align-items: stretch; gap: 8px; }
  .pdf-pw { width: 100%; }
  .notice { margin: 0; padding: 10px 12px; border-radius: 10px; background: var(--accent-soft); font-size: 0.86rem; }
  .notice p { margin: 4px 0 0; }
  .form-error { margin: 0; color: var(--danger); font-size: 0.86rem; text-align: center; }
  .problems { margin: 0; padding: 10px 12px; border-radius: 10px; background: var(--danger-soft); color: var(--text); font-size: 0.86rem; }
  .problems-head { margin: 0 0 4px; font-weight: 600; }
  .problems ul { margin: 0; padding-left: 18px; }
  .progress { display: flex; flex-direction: column; gap: 6px; }
  .pbar { height: 8px; border-radius: 999px; background: var(--border); overflow: hidden; }
  .pfill { display: block; height: 100%; background: var(--accent); transition: width 160ms ease; }
  .pmsg { font-size: 0.8rem; color: var(--text-dim); }
</style>
