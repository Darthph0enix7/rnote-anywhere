<script lang="ts">
  // Importing a PDF: page range, width, spacing, vector or bitmap, scale,
  // adjust document and password. The file is opened with the transfer helper
  // first, so the page count and the password prompt work. A wrong password
  // asks again; the import shows its progress, can be cancelled, and reports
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

<Dialog id="import-pdf-dialog" title="Import PDF" subtitle={name} onEscape={close}>
  {#if needsPassword}
    <div class="notice" role="alert">
      <strong>{name} is password protected</strong>
      <p>Enter the password of the PDF to open it.</p>
    </div>
    <input
      class="input"
      type="password"
      autocomplete="off"
      aria-label="PDF password"
      placeholder="Password"
      data-autofocus
      data-testid="pdf-password"
      bind:value={password}
      onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); submitPassword(); } }}
    />
    {#if passwordError}<p class="form-error" role="alert" data-testid="pdf-password-error">{passwordError}</p>{/if}
  {:else}
    {#if opening}<p class="muted" data-testid="pdf-opening">Opening {name}…</p>{/if}
    {#if openError}<p class="notice" role="alert" data-testid="pdf-open-error">{openError}</p>{/if}
    {#if source}
      <div class="info-block">
        <div><span class="k">File name</span><span class="v">{name}</span></div>
        <div><span class="k">Pages</span><span class="v" data-testid="pdf-pages">{pageCount}</span></div>
      </div>
      <div class="field-row">
        <label class="field-label" for="pdf-start">Start Page</label>
        <input id="pdf-start" class="input input-num" type="number" min="1" max={pageCount} step="1" value={startPage} disabled={importing} data-testid="pdf-start" onchange={(e) => { startPage = clampPage(Number((e.currentTarget as HTMLInputElement).value), 1, pageCount, 1); if (endPage < startPage) endPage = startPage; }} />
      </div>
      <div class="field-row">
        <label class="field-label" for="pdf-end">End Page</label>
        <input id="pdf-end" class="input input-num" type="number" min="1" max={pageCount} step="1" value={endPage} disabled={importing} data-testid="pdf-end" onchange={(e) => { endPage = clampPage(Number((e.currentTarget as HTMLInputElement).value), 1, pageCount, pageCount); if (startPage > endPage) startPage = endPage; }} />
      </div>
      <label class="switch-row"><span class="switch-name">Adjust Document</span>
        <input type="checkbox" role="switch" checked={adjustDocument} disabled={importing} data-testid="pdf-adjust" onchange={(e) => (adjustDocument = (e.currentTarget as HTMLInputElement).checked)} /></label>
      <div class="field-row">
        <label class="field-label" for="pdf-width">Page Width (%)</label>
        <input id="pdf-width" class="input input-num" type="number" min="1" max="100" step="1" value={pageWidthPerc} disabled={adjustDocument || importing} data-testid="pdf-width" onchange={(e) => { pageWidthPerc = clampPage(Number((e.currentTarget as HTMLInputElement).value), 1, 100, 50); }} />
      </div>
      <div class="field-row">
        <label class="field-label" for="pdf-spacing">Page Spacing</label>
        <select id="pdf-spacing" class="input" value={pageSpacing} disabled={importing} data-testid="pdf-spacing" onchange={(e) => (pageSpacing = (e.currentTarget as HTMLSelectElement).value as 'continuous' | 'one_per_document_page')}>
          <option value="continuous">Continuous</option>
          <option value="one_per_document_page">One per Document Page</option>
        </select>
      </div>
      <div class="field-row">
        <label class="field-label" for="pdf-type">Pages Type</label>
        <select id="pdf-type" class="input" value={pagesType} disabled={importing} data-testid="pdf-type" onchange={(e) => (pagesType = (e.currentTarget as HTMLSelectElement).value as 'bitmap' | 'vector')}>
          <option value="vector">Vector</option>
          <option value="bitmap">Bitmap</option>
        </select>
      </div>
      <div class="field-row">
        <label class="field-label" for="pdf-scale">Bitmap Scale-Factor</label>
        <input id="pdf-scale" class="input input-num" type="number" min="0.1" max="10" step="0.1" value={scaleFactor} disabled={pagesType !== 'bitmap' || importing} data-testid="pdf-scale" onchange={(e) => { const n = Number((e.currentTarget as HTMLInputElement).value); scaleFactor = Number.isFinite(n) ? Math.min(10, Math.max(0.1, n)) : 1.8; }} />
      </div>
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
      <button class="btn" type="button" onclick={close}>Cancel</button>
      <button class="btn btn-primary" type="button" data-testid="pdf-unlock" disabled={opening} onclick={submitPassword}>{opening ? 'Opening…' : 'Unlock'}</button>
    {:else if importing}
      <button class="btn" type="button" data-testid="pdf-cancel" onclick={cancelRun}>Cancel</button>
    {:else if problems.length > 0}
      <button class="btn" type="button" onclick={close}>Cancel</button>
      <button class="btn btn-primary" type="button" data-testid="pdf-close" onclick={finish}>Done</button>
    {:else}
      <button class="btn" type="button" onclick={close}>Cancel</button>
      <button class="btn btn-primary" type="button" data-testid="pdf-import" disabled={!source || importing || startPage > endPage} onclick={() => void runImport()}>Import</button>
    {/if}
  {/snippet}
</Dialog>

<style>
  .info-block { display: flex; flex-direction: column; gap: 4px; padding: 10px 12px; border-radius: 10px; background: var(--surface-2); }
  .info-block > div { display: flex; gap: 10px; font-size: 0.86rem; }
  .k { color: var(--text-dim); min-width: 130px; }
  .v { overflow-wrap: anywhere; }
  .field-row { display: flex; align-items: center; gap: 10px; justify-content: space-between; }
  .field-label { font-size: 0.86rem; color: var(--text-dim); }
  .switch-row { display: flex; align-items: center; justify-content: space-between; gap: 10px; min-height: 44px; }
  .switch-name { font-size: 0.88rem; }
  .switch-row input[type='checkbox'] { position: relative; width: 40px; height: 24px; min-width: 40px; appearance: none; -webkit-appearance: none; background: var(--switch-bg); border-radius: 999px; cursor: pointer; margin: 0; }
  .switch-row input[type='checkbox']::after { content: ''; position: absolute; top: 3px; left: 3px; width: 18px; height: 18px; border-radius: 50%; background: #fff; }
  .switch-row input[type='checkbox']:checked { background: var(--accent); }
  .switch-row input[type='checkbox']:checked::after { transform: translateX(16px); }
  .input-num { width: 96px; text-align: center; }
  .notice { margin: 0; padding: 10px 12px; border-radius: 10px; background: var(--accent-soft); font-size: 0.86rem; }
  .notice p { margin: 4px 0 0; }
  .form-error { margin: 0; color: var(--danger); font-size: 0.86rem; }
  .problems { margin: 0; padding: 10px 12px; border-radius: 10px; background: var(--danger-soft); color: var(--text); font-size: 0.86rem; }
  .problems-head { margin: 0 0 4px; font-weight: 600; }
  .problems ul { margin: 0; padding-left: 18px; }
  .progress { display: flex; flex-direction: column; gap: 6px; }
  .pbar { height: 8px; border-radius: 999px; background: var(--border); overflow: hidden; }
  .pfill { display: block; height: 100%; background: var(--accent); transition: width 160ms ease; }
  .pmsg { font-size: 0.8rem; color: var(--text-dim); }
  @media (hover: none) and (pointer: coarse) { .switch-row input[type='checkbox'] { width: 44px; height: 28px; } .switch-row input[type='checkbox']::after { width: 22px; height: 22px; } }
</style>
