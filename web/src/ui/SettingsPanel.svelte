<script lang="ts">
  // The Settings page of the sidebar, after desktop Rnote (crates/rnote-ui/data/ui/settingspanel.ui):
  // the four groups General, Page Format, Document and Button Shortcuts, in that order and with
  // the same rows. Below them come the settings of this app that desktop has in its menus or not
  // at all: Touch and Pen, and Appearance.
  import type { EngineConfig, PenStyle, ShortcutKey } from '../editor/config';
  import { ui, setPref, setTheme } from './state.svelte';
  import { SHORTCUT_KEYS, shortcutFor } from './defaults';
  import { withConfig } from './penconfig';
  import EditDocument from './EditDocument.svelte';
  import Dropdown, { type DropdownOption } from './settings/Dropdown.svelte';
  import SpinRow from './settings/SpinRow.svelte';
  import CursorPicker from './settings/CursorPicker.svelte';
  import ShortcutRow from './settings/ShortcutRow.svelte';

  interface Props {
    config: EngineConfig | null;
    fonts: string[];
    onChangeConfig: (next: EngineConfig) => void;
  }
  let { config, onChangeConfig }: Props = $props();

  const prefs = $derived(ui.prefs.v);

  /** Settings that live in the engine configuration. */
  function setEngine(change: (draft: EngineConfig) => void): void {
    if (!config) return;
    onChangeConfig(withConfig(config, change));
  }

  function setThemeChoice(value: string): void {
    if (value === 'system' || value === 'light' || value === 'dark') setTheme(value);
  }

  const THEME_OPTIONS: DropdownOption[] = [
    { id: 'system', label: 'Follow the System' },
    { id: 'light', label: 'Light' },
    { id: 'dark', label: 'Dark' },
  ];

  // ---- Button Shortcuts -------------------------------------------------------

  // Titles and subtitles are those of desktop (settingspanel.ui, RnPenShortcutRow).
  const SHORTCUT_SUBTITLES: Record<ShortcutKey, string> = {
    stylus_primary_button: 'Set the action for the primary stylus button',
    stylus_secondary_button: 'Set the action for the secondary stylus button',
    mouse_secondary_button: 'Set the action for the secondary mouse button',
    touch_two_finger_long_press: 'Set the action for the touch two-finger long-press gesture',
    keyboard_ctrl_space: 'Set the action for the keyboard Ctrl plus Space shortcut',
    drawing_pad_button_0: 'Set the action for button 1 on a drawing pad',
    drawing_pad_button_1: 'Set the action for button 2 on a drawing pad',
    drawing_pad_button_2: 'Set the action for button 3 on a drawing pad',
    drawing_pad_button_3: 'Set the action for button 4 on a drawing pad',
  };

  // The large picture of each button, from desktopicons.ts (desktop -symbolic icons).
  const SHORTCUT_ICONS: Record<ShortcutKey, string> = {
    stylus_primary_button: 'stylus-button-primary',
    stylus_secondary_button: 'stylus-button-secondary',
    mouse_secondary_button: 'mouse-button-secondary',
    touch_two_finger_long_press: 'touch-two-finger-long-press',
    keyboard_ctrl_space: 'keyboard-ctrl-space-shortcut',
    drawing_pad_button_0: 'drawing-pad-button-1',
    drawing_pad_button_1: 'drawing-pad-button-2',
    drawing_pad_button_2: 'drawing-pad-button-3',
    drawing_pad_button_3: 'drawing-pad-button-4',
  };

  function changeShortcut(key: ShortcutKey, style: PenStyle, mode: 'temporary' | 'permanent' | 'toggle' | 'disabled'): void {
    setEngine((d) => {
      d.pens_config.shortcuts[key] = { change_pen_style: { style, mode } };
    });
  }
</script>

{#snippet switchRow(testid: string, title: string, subtitle: string, checked: boolean, onToggle: (on: boolean) => void, disabled = false)}
  <label class="boxed-row">
    <span class="texts"><span class="title">{title}</span><span class="subtitle">{subtitle}</span></span>
    <input
      class="switch"
      type="checkbox"
      role="switch"
      {checked}
      title={title}
      aria-label={title}
      {disabled}
      data-testid={testid}
      onchange={(e) => onToggle((e.currentTarget as HTMLInputElement).checked)}
    />
  </label>
{/snippet}

<div class="settings-panel" data-testid="settings-panel">
  <div class="settings-clamp">

    <!-- ---- General: the general rows of desktop, in desktop order ------------- -->
    <section class="group" data-testid="settings-general">
      <div class="group-head"><h2 class="group-title">General</h2></div>
      <div class="boxed">
        {@render switchRow('setting-autosave', 'Autosave', 'Enable or disable autosave', prefs.autosave, (on) => setPref('autosave', on))}
        <div class="boxed-row">
          <span class="texts"><span class="title">Autosave Interval (secs)</span><span class="subtitle">Set the autosave interval in seconds</span></span>
          <SpinRow value={prefs.autosaveIntervalSecs} min={5} max={9999} step={1} digits={0} label="Autosave Interval (secs)" testid="setting-autosave-interval" disabled={!prefs.autosave} onChange={(v) => setPref('autosaveIntervalSecs', Math.round(v))} />
        </div>
        {@render switchRow('setting-show-scrollbars', 'Show Scrollbars', 'Set whether the scrollbars on the canvas are shown', prefs.showScrollbars, (on) => setPref('showScrollbars', on))}
        {@render switchRow('setting-epaper', 'Optimize for E-Paper Displays', 'Changes certain UI elements and modifies behaviour of tools for optimized usage on E-Paper displays', config?.optimize_epd ?? false, (on) => setEngine((d) => { d.optimize_epd = on; }), !config)}
        {@render switchRow('setting-inertial', 'Inertial Touch Scrolling', 'Set whether touch scrolling on the canvas is inertial.', prefs.inertialScrolling, (on) => setPref('inertialScrolling', on))}
        <div class="boxed-row">
          <span class="texts"><span class="title">Regular Cursor</span><span class="subtitle">Set the regular cursor</span></span>
          <CursorPicker value={prefs.regularCursor} onSelect={(id) => setPref('regularCursor', id)} label="Regular Cursor" testid="setting-regular-cursor" />
        </div>
        {@render switchRow('setting-show-drawing-cursor', 'Show Drawing Cursor', 'Set whether the drawing cursor is visible', prefs.showDrawingCursor, (on) => setPref('showDrawingCursor', on))}
        <div class="boxed-row">
          <span class="texts"><span class="title">Drawing Cursor</span><span class="subtitle">Set the drawing cursor</span></span>
          <CursorPicker value={prefs.drawingCursor} onSelect={(id) => setPref('drawingCursor', id)} label="Drawing Cursor" testid="setting-drawing-cursor" disabled={!prefs.showDrawingCursor} />
        </div>
      </div>
    </section>

    <!-- ---- Page Format and Document -------------------------------------------- -->
    <EditDocument mode="page" />
    <EditDocument mode="document" />

    <!-- ---- Button Shortcuts ---------------------------------------------------- -->
    <section class="group" data-testid="settings-shortcuts">
      <div class="group-head"><h2 class="group-title">Button Shortcuts</h2></div>
      <div class="boxed">
        {#each SHORTCUT_KEYS as row (row.key)}
          {@const action = shortcutFor(config, row.key)}
          <ShortcutRow
            rowKey={row.key}
            title={row.label}
            subtitle={SHORTCUT_SUBTITLES[row.key]}
            icon={SHORTCUT_ICONS[row.key]}
            {action}
            disabled={row.key === 'stylus_secondary_button' && prefs.secondButtonMovesPage}
            onChange={(style, mode) => changeShortcut(row.key, style, mode)}
          >
            {#snippet extra()}
              {#if row.key === 'stylus_secondary_button'}
                <label class="ss-choice">
                  <span class="texts">
                    <span class="title">Moves the Page</span>
                    <span class="subtitle">Hold the button to move the page. Turn this off to use the action above.</span>
                  </span>
                  <input
                    class="switch"
                    type="checkbox"
                    role="switch"
                    checked={prefs.secondButtonMovesPage}
                    data-testid="setting-second-button-moves-page"
                    onchange={(e) => setPref('secondButtonMovesPage', (e.currentTarget as HTMLInputElement).checked)}
                  />
                </label>
              {/if}
            {/snippet}
          </ShortcutRow>
        {/each}
      </div>
    </section>

    <!-- ---- Touch and Pen: the settings desktop keeps in its menus -------------- -->
    <section class="group" data-testid="settings-touch-pen">
      <div class="group-head"><h2 class="group-title">Touch and Pen</h2></div>
      <div class="boxed">
        {@render switchRow('setting-touch-drawing', 'Draw With Touch Input', 'A finger draws instead of moving the page', prefs.touchDrawing, (on) => setPref('touchDrawing', on))}
        {@render switchRow('setting-block-pinch', 'Block Pinch to Zoom', 'Two fingers only move the page', prefs.blockPinchZoom, (on) => setPref('blockPinchZoom', on))}
        {@render switchRow('setting-respect-borders', 'Respect Borders When Pasting', 'Pasted strokes stay inside the page borders', prefs.respectBorders, (on) => setPref('respectBorders', on))}
        {@render switchRow('setting-snap', 'Snap Positions', 'Snap strokes to the pattern grid', config?.snap_positions ?? false, (on) => setEngine((d) => { d.snap_positions = on; }), !config)}
        {@render switchRow('setting-pen-sounds', 'Pen Sounds', 'A soft pencil sound while drawing', config?.pen_sounds ?? false, (on) => setEngine((d) => { d.pen_sounds = on; }), !config)}
        {@render switchRow('setting-left-handed', 'Left-Handed Layout', 'Sidebar and tool bars on the other side', prefs.leftHanded, (on) => setPref('leftHanded', on))}
      </div>
    </section>

    <!-- ---- Appearance: our own -------------------------------------------------- -->
    <section class="group" data-testid="settings-appearance">
      <div class="group-head"><h2 class="group-title">Appearance</h2></div>
      <div class="boxed">
        <div class="boxed-row">
          <span class="texts"><span class="title">Color Scheme</span><span class="subtitle">Follow the system, or always light or dark</span></span>
          <Dropdown value={prefs.theme} options={THEME_OPTIONS} onChange={setThemeChoice} label="Color Scheme" testid="setting-theme" />
        </div>
      </div>
    </section>

    <p class="settings-hint">The settings are kept in this browser. Notes in the notebook are stored in this browser too.</p>
  </div>
</div>

<style>
  /* Desktop margin of the settings: 24 px at the sides, 32 at the top and 24 at the bottom,
     and a clamp of 800 px on wide windows (settingspanel.ui, AdwClamp). */
  .settings-panel { padding: 32px 24px 24px; }
  .settings-clamp { display: flex; flex-direction: column; gap: 32px; max-width: 800px; margin: 0 auto; width: 100%; }
  .settings-hint { margin: -16px 0 0; padding: 0 2px; color: var(--text-dim); font-size: 0.8rem; }
  .ss-choice { display: flex; align-items: center; gap: 12px; flex: 1 0 100%; padding-top: 8px; border-top: 1px solid var(--border-soft); cursor: pointer; }
  .ss-choice .texts { flex: 1 1 0; min-width: 0; display: flex; flex-direction: column; gap: 2px; }
  .ss-choice .title { font-size: 0.9rem; }
  .ss-choice .subtitle { font-size: 0.78rem; color: var(--text-dim); }
  /* Rows of the settings wrap: a control that does not fit beside its text moves below it,
     so that a label never breaks inside a word. */
  :global(.settings-clamp .boxed-row) { flex-wrap: wrap; row-gap: 8px; }
  :global(.settings-clamp .boxed-row .texts) { flex: 1 1 110px; }
  :global(.settings-clamp .boxed-row > .dd), :global(.settings-clamp .boxed-row > .spin), :global(.settings-clamp .boxed-row > .pill) { margin-left: auto; }
  @media (max-width: 360px) {
    .settings-panel { padding: 20px 14px 20px; }
  }
</style>
