<script lang="ts">
  // A row of Button Shortcuts, like the RnPenShortcutRow of desktop Rnote: a large picture of the
  // button, its title and subtitle, a drop down that shows only the icon of the pen it chooses and
  // a filled drop down for the mode (Temporary, Permanent, Toggle, Disabled).
  import type { Snippet } from 'svelte';
  import type { PenStyle, ShortcutAction } from '../../editor/config';
  import { PEN_STYLES, SHORTCUT_MODES } from '../defaults';
  import Icon from '../Icon.svelte';
  import Dropdown, { type DropdownOption } from './Dropdown.svelte';

  type Mode = ShortcutAction['change_pen_style']['mode'];

  interface Props {
    rowKey: string;
    title: string;
    subtitle: string;
    /** Desktop icon of the button, from desktopicons.ts without the -symbolic suffix. */
    icon: string;
    action: ShortcutAction;
    onChange: (style: PenStyle, mode: Mode) => void;
    /** The button does something else at the moment. */
    disabled?: boolean;
    /** Extra content below, for a choice that belongs to this row only. */
    extra?: Snippet;
  }

  let { rowKey, title, subtitle, icon, action, onChange, disabled = false, extra }: Props = $props();

  const TOOL_ICONS: Record<PenStyle, string> = {
    brush: 'pen-brush',
    shaper: 'pen-shaper',
    typewriter: 'pen-typewriter',
    eraser: 'pen-eraser',
    selector: 'pen-selector',
    tools: 'pen-tools',
  };
  const TOOL_OPTIONS: DropdownOption[] = PEN_STYLES.map((p) => ({ id: p.id, label: p.label, icon: TOOL_ICONS[p.id] }));
  const MODE_OPTIONS: DropdownOption[] = SHORTCUT_MODES.map((m) => ({ id: m.id, label: m.label }));

  const style = $derived(action.change_pen_style.style);
  const mode = $derived(action.change_pen_style.mode);
</script>

<div class="boxed-row ss" data-testid="shortcut-{rowKey}" data-style={style} data-mode={mode}>
  <span class="ss-picture" aria-hidden="true"><Icon name={icon} size={36} /></span>
  <span class="texts">
    <span class="title">{title}</span>
    <span class="subtitle">{subtitle}</span>
  </span>
  <span class="ss-controls">
    <Dropdown value={style} options={TOOL_OPTIONS} {disabled} iconOnly label="{title}: pen" testid="shortcut-style-{rowKey}" onChange={(id) => onChange(id as PenStyle, mode)} />
    <Dropdown value={mode} options={MODE_OPTIONS} {disabled} filled label="{title}: mode" testid="shortcut-mode-{rowKey}" onChange={(id) => onChange(style, id as Mode)} />
  </span>
  {@render extra?.()}
</div>

<style>
  .ss { flex-wrap: wrap; row-gap: 8px; }
  .ss-picture { display: inline-flex; align-items: center; justify-content: center; flex: 0 0 auto; width: 40px; height: 40px; color: var(--text); }
  .ss .texts { flex: 1 1 140px; }
  .ss-controls { display: flex; align-items: center; justify-content: flex-end; flex-wrap: wrap; gap: 8px; flex: 0 0 auto; margin-left: auto; }
  @media (hover: none) and (pointer: coarse) {
    .ss-controls { gap: 10px; }
  }
</style>
