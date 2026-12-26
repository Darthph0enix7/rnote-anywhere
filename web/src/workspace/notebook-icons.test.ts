import { describe, expect, it } from 'vitest';
import { NOTEBOOK_ICON_KEYS, NOTEBOOK_ICON_NAMES, NOTEBOOK_ICON_GROUPS, toNotebookIcon, notebookIconName, desktopIconName } from './notebook-icons';
import { DEFAULT_WORKSPACE_ICON, WORKSPACE_ICONS } from './types';
import { cleanIcon } from './meta';
import { DESKTOP_ICONS } from '../ui/desktopicons';

describe('notebook icons', () => {
  it('offers the 51 icons of the desktop, each with a name and a drawing', () => {
    expect(NOTEBOOK_ICON_KEYS).toHaveLength(51);
    expect(new Set(NOTEBOOK_ICON_KEYS).size).toBe(51);
    expect(WORKSPACE_ICONS).toEqual(NOTEBOOK_ICON_KEYS);
    expect(DEFAULT_WORKSPACE_ICON).toBe('folder');
    for (const key of NOTEBOOK_ICON_KEYS) {
      expect(NOTEBOOK_ICON_NAMES[key]).toBeTruthy();
      expect(DESKTOP_ICONS[desktopIconName(key)], key).toBeTruthy();
    }
  });

  it('shows the 51 icons in named groups, each icon once', () => {
    const seen: string[] = [];
    for (const group of NOTEBOOK_ICON_GROUPS) {
      expect(group.name).toBeTruthy();
      for (const icon of group.icons) seen.push(icon);
    }
    expect(seen).toHaveLength(51);
    expect(new Set(seen).size).toBe(51);
    expect([...seen].sort()).toEqual([...NOTEBOOK_ICON_KEYS].sort());
    expect(NOTEBOOK_ICON_GROUPS.length).toBeGreaterThanOrEqual(2);
  });

  it('keeps a desktop icon name as it is', () => {
    for (const key of NOTEBOOK_ICON_KEYS) expect(toNotebookIcon(key)).toBe(key);
  });

  it('gives every old web icon name a sensible desktop icon', () => {
    const old: Record<string, string> = {
      folder: 'workspacelistentryicon-folder', document: 'workspacelistentryicon-document', book: 'workspacelistentryicon-book',
      bookmark: 'workspacelistentryicon-bookmark', star: 'workspacelistentryicon-star', heart: 'workspacelistentryicon-heart',
      home: 'workspacelistentryicon-folder', work: 'workspacelistentryicon-bank', school: 'workspacelistentryicon-open-book',
      science: 'workspacelistentryicon-science', math: 'workspacelistentryicon-math', language: 'workspacelistentryicon-language',
      music: 'workspacelistentryicon-musicnote', art: 'workspacelistentryicon-paintbrush', camera: 'workspacelistentryicon-camera',
      video: 'workspacelistentryicon-projector', image: 'workspacelistentryicon-camera', drawing: 'workspacelistentryicon-paintbrush',
      writing: 'workspacelistentryicon-compose', reading: 'workspacelistentryicon-open-book', recipe: 'workspacelistentryicon-drinks',
      shopping: 'workspacelistentryicon-shopping', travel: 'workspacelistentryicon-travel', flight: 'workspacelistentryicon-travel',
      car: 'workspacelistentryicon-speedometer', bike: 'workspacelistentryicon-footprints', map: 'workspacelistentryicon-globe',
      compass: 'workspacelistentryicon-globe', globe: 'workspacelistentryicon-globe', flag: 'workspacelistentryicon-flag',
      calendar: 'workspacelistentryicon-calendar', clock: 'workspacelistentryicon-clock', alarm: 'workspacelistentryicon-hourglass',
      task: 'workspacelistentryicon-shapes', check: 'workspacelistentryicon-shapes', note: 'workspacelistentryicon-scratchpad',
      memo: 'workspacelistentryicon-scratchpad', library: 'workspacelistentryicon-library', code: 'workspacelistentryicon-code',
      terminal: 'workspacelistentryicon-terminal', database: 'workspacelistentryicon-chip', cloud: 'workspacelistentryicon-weather',
      download: 'workspacelistentryicon-bank', upload: 'workspacelistentryicon-bank', lock: 'workspacelistentryicon-key',
      key: 'workspacelistentryicon-key', settings: 'workspacelistentryicon-gear', tool: 'workspacelistentryicon-hammer',
      lightbulb: 'workspacelistentryicon-lightbulb', ideas: 'workspacelistentryicon-lightbulb', chat: 'workspacelistentryicon-speechbubble',
    };
    for (const [oldName, desktop] of Object.entries(old)) {
      expect(notebookIconName(oldName), oldName).toBe(desktop);
      expect(toNotebookIcon(oldName), oldName).not.toBe('__missing__');
      expect(DESKTOP_ICONS[desktop], desktop).toBeTruthy();
    }
  });

  it('turns an unknown or empty icon name into the folder icon, never into nothing', () => {
    for (const name of ['', undefined, null, 'nonsense', 'workspacelistentryicon-nothing', '<script>']) {
      expect(toNotebookIcon(name), String(name)).toBe('folder');
      expect(notebookIconName(name), String(name)).toBe('workspacelistentryicon-folder');
    }
  });

  it('storage keeps old names as a valid desktop icon', () => {
    expect(cleanIcon('chat')).toBe('speechbubble');
    expect(cleanIcon('workspacelistentryicon-star-symbolic')).toBe('star');
    expect(cleanIcon('chat')).not.toBe(cleanIcon('unknown'));
  });
});
