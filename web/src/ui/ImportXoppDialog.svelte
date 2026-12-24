<script lang="ts">
  // Importing a Xournal++ file. It replaces the note, so it is offered in a
  // fresh tab, as on the desktop.
  import Dialog from './Dialog.svelte';
  import { toast } from './state.svelte';
  import { TransferError, type Transfer } from '../editor/transfer';
  import { transferErrorText, XOPP_IMPORT_DPI } from './transfer-ui';

  interface Props {
    name: string;
    bytes: Uint8Array;
    transfer: Transfer | null;
    onClose: () => void;
    onDone: () => void;
  }
  let { name, bytes, transfer, onClose, onDone }: Props = $props();

  let dpi = $state(XOPP_IMPORT_DPI);
  let running = $state(false);
  let error = $state<string | null>(null);

  async function run(): Promise<void> {
    if (!transfer) { error = 'Importing Xournal++ files is not available in this version yet.'; return; }
    running = true;
    error = null;
    try {
      const result = await transfer.openXopp(bytes, dpi);
      toast(`${name} was imported.`);
      for (const problem of result.problems) toast(problem);
      onDone();
    } catch (e) {
      error = e instanceof TransferError ? e.message : transferErrorText(e);
    } finally {
      running = false;
    }
  }
</script>

<Dialog id="import-xopp-dialog" title="Import Xournal++ File" subtitle={name} onEscape={() => { if (!running) onClose(); }}>
  {#if !transfer}
    <p class="notice" role="alert" data-testid="xopp-unavailable">Importing Xournal++ files is not available in this version yet. It will come with the next update.</p>
  {/if}
  <div class="field-row">
    <label class="field-label" for="xopp-dpi">DPI</label>
    <input id="xopp-dpi" class="input input-num" type="number" min="1" max="10000" step="1" data-autofocus value={dpi} data-testid="xopp-dpi" onchange={(e) => { dpi = Math.min(10000, Math.max(1, Math.round(Number((e.currentTarget as HTMLInputElement).value) || 96))); }} />
  </div>
  {#if error}<p class="form-error" role="alert" data-testid="xopp-error">{error}</p>{/if}
  {#snippet actions()}
    <button class="btn" type="button" onclick={onClose} disabled={running}>Cancel</button>
    <button class="btn btn-primary" type="button" data-testid="xopp-import" disabled={!transfer || running} onclick={() => void run()}>{running ? 'Importing…' : 'Import'}</button>
  {/snippet}
</Dialog>

<style>
  .field-row { display: flex; align-items: center; gap: 10px; justify-content: space-between; }
  .field-label { font-size: 0.86rem; color: var(--text-dim); }
  .input-num { width: 96px; text-align: center; }
  .notice { margin: 0; padding: 10px 12px; border-radius: 10px; background: var(--accent-soft); font-size: 0.86rem; }
  .form-error { margin: 0; color: var(--danger); font-size: 0.86rem; }
</style>
