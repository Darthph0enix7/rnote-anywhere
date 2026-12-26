// The notebook icons of the desktop Rnote, and what the notebook storage keeps.
//
// The desktop offers 51 icons for a workspace (crates/rnote-ui/src/dialogs/mod.rs
// WORKSPACELISTENTRY_ICONS_LIST). Their keys are the display names of the desktop
// picker, in the same order; the drawings live in web/src/ui/desktopicons.ts
// under the name `workspacelistentryicon-<key>`.

export const NOTEBOOK_ICON_KEYS = [
  'bandaid',
  'bank',
  'bookmark',
  'book',
  'bread',
  'calendar',
  'camera',
  'chip',
  'clock',
  'code',
  'compose',
  'crop',
  'dictionary',
  'document',
  'drinks',
  'flag',
  'folder',
  'footprints',
  'gamepad',
  'gear',
  'globe',
  'hammer',
  'heart',
  'hourglass',
  'key',
  'language',
  'library',
  'lightbulb',
  'math',
  'meeting',
  'money',
  'musicnote',
  'nature',
  'open-book',
  'paintbrush',
  'pencilandpaper',
  'people',
  'person',
  'projector',
  'science',
  'scratchpad',
  'shapes',
  'shopping',
  'speechbubble',
  'speedometer',
  'star',
  'terminal',
  'text',
  'travel',
  'weather',
  'weight',
] as const;

export type NotebookIconKey = (typeof NOTEBOOK_ICON_KEYS)[number];

/** Display names as on the desktop picker. */
export const NOTEBOOK_ICON_NAMES: Record<NotebookIconKey, string> = {
  bandaid: 'Band-Aid',
  bank: 'Bank',
  bookmark: 'Bookmark',
  book: 'Book',
  bread: 'Bread',
  calendar: 'Calendar',
  camera: 'Camera',
  chip: 'Chip',
  clock: 'Clock',
  code: 'Code',
  compose: 'Compose',
  crop: 'Crop',
  dictionary: 'Dictionary',
  document: 'Document',
  drinks: 'Drinks',
  flag: 'Flag',
  folder: 'Folder',
  footprints: 'Footprints',
  gamepad: 'Gamepad',
  gear: 'Gear',
  globe: 'Globe',
  hammer: 'Hammer',
  heart: 'Heart',
  hourglass: 'Hourglass',
  key: 'Key',
  language: 'Language',
  library: 'Library',
  lightbulb: 'Lightbulb',
  math: 'Mathematics',
  meeting: 'Meeting',
  money: 'Money',
  musicnote: 'Musical Note',
  nature: 'Nature',
  'open-book': 'Open Book',
  paintbrush: 'Paintbrush',
  pencilandpaper: 'Pencil and Paper',
  people: 'People',
  person: 'Person',
  projector: 'Projector',
  science: 'Science',
  scratchpad: 'Scratchpad',
  shapes: 'Shapes',
  shopping: 'Shopping',
  speechbubble: 'Speech Bubble',
  speedometer: 'Speedometer',
  star: 'Star',
  terminal: 'Terminal',
  text: 'Text',
  travel: 'Travel',
  weather: 'Weather',
  weight: 'Weight',
};

/** The name in web/src/ui/desktopicons.ts that draws this icon. */
export function desktopIconName(key: NotebookIconKey): string {
  return `workspacelistentryicon-${key}`;
}

// Names of notebooks saved by the older web notebook browser. Every one has a
// sensible desktop icon so an existing notebook does not change look.
const OLD_NAMES: Record<string, NotebookIconKey> = {
  folder: 'folder', document: 'document', book: 'book', bookmark: 'bookmark', star: 'star', heart: 'heart',
  home: 'folder', work: 'bank', school: 'open-book', science: 'science', math: 'math', language: 'language',
  music: 'musicnote', art: 'paintbrush', camera: 'camera', video: 'projector', image: 'camera',
  drawing: 'paintbrush', writing: 'compose', reading: 'open-book', recipe: 'drinks', shopping: 'shopping',
  travel: 'travel', flight: 'travel', car: 'speedometer', bike: 'footprints', map: 'globe',
  compass: 'globe', globe: 'globe', flag: 'flag', calendar: 'calendar', clock: 'clock',
  alarm: 'hourglass', task: 'shapes', check: 'shapes', note: 'scratchpad', memo: 'scratchpad',
  library: 'library', code: 'code', terminal: 'terminal', database: 'chip', cloud: 'weather',
  download: 'bank', upload: 'bank', lock: 'key', key: 'key', settings: 'gear',
  tool: 'hammer', lightbulb: 'lightbulb', ideas: 'lightbulb', chat: 'speechbubble',
};

/**
 * The icon key to store for an icon name: a desktop key stays as it is, an old
 * web name becomes its closest desktop icon. Anything unknown becomes 'folder'.
 */
export function toNotebookIcon(icon: string | undefined | null): NotebookIconKey {
  if (icon && (NOTEBOOK_ICON_KEYS as readonly string[]).includes(icon)) return icon as NotebookIconKey;
  if (icon && Object.prototype.hasOwnProperty.call(OLD_NAMES, icon)) return OLD_NAMES[icon]!;
  // A desktop icon name, with or without its -symbolic suffix.
  const bare = icon ? icon.replace(/^workspacelistentryicon-/, '').replace(/-symbolic$/, '') : '';
  if ((NOTEBOOK_ICON_KEYS as readonly string[]).includes(bare)) return bare as NotebookIconKey;
  return 'folder';
}

/** The desktop icon name for a stored icon, robust to old and unknown names. */
export function notebookIconName(icon: string | undefined | null): string {
  return desktopIconName(toNotebookIcon(icon));
}

/**
 * The picker shows the icons in named groups so each is easy to find. The
 * desktop shows the same 51 icons in one flat grid; the grouping is ours and
 * changes nothing about what is stored.
 */
export const NOTEBOOK_ICON_GROUPS: { name: string; icons: NotebookIconKey[] }[] = [
  { name: 'Notes & Study', icons: ['folder', 'document', 'scratchpad', 'text', 'compose', 'pencilandpaper', 'open-book', 'book', 'bookmark', 'library', 'dictionary', 'language', 'shapes', 'star'] },
  { name: 'Work & Ideas', icons: ['lightbulb', 'math', 'science', 'code', 'terminal', 'chip', 'gear', 'hammer', 'bank', 'money', 'meeting', 'people', 'person', 'speechbubble'] },
  { name: 'Everyday', icons: ['bandaid', 'bread', 'drinks', 'shopping', 'calendar', 'clock', 'hourglass', 'key', 'weight', 'crop', 'nature', 'footprints', 'heart', 'flag'] },
  { name: 'Fun & Out', icons: ['camera', 'projector', 'musicnote', 'gamepad', 'paintbrush', 'globe', 'travel', 'weather', 'speedometer'] },
];
