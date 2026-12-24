// Icons drawn for this interface, in the spirit of the desktop's. Named after
// what they show. `Icon.svelte` draws them on one 24 px grid with the same
// line weight everywhere.

export type IconName =
  | 'menu' | 'brush' | 'eraser' | 'undo' | 'redo' | 'minus' | 'plus' | 'zoom'
  | 'file' | 'open' | 'save' | 'new' | 'page' | 'close' | 'check' | 'hand' | 'pen' | 'trash' | 'split'
  | 'sidebar' | 'tabs' | 'overview' | 'focus' | 'folder' | 'note' | 'image' | 'pdf' | 'xopp' | 'text'
  | 'shaper' | 'typewriter' | 'selector' | 'tools' | 'laser' | 'verticalspace' | 'camera'
  | 'search' | 'fresh' | 'gear' | 'up' | 'upLevel' | 'collapse' | 'expand' | 'down' | 'right' | 'left'
  | 'rename' | 'duplicate' | 'move' | 'info' | 'warning' | 'play' | 'chevronDown' | 'chevronRight'
  | 'download' | 'upload' | 'print' | 'share' | 'cursor' | 'arrowUp' | 'arrowDown' | 'dots' | 'grid'
  | 'lock' | 'unlock' | 'eye' | 'eyeOff' | 'palette' | 'bold' | 'italic' | 'underline' | 'strikethrough'
  | 'alignLeft' | 'alignCenter' | 'alignRight' | 'fill' | 'emoji' | 'clearFormat' | 'swap' | 'star'
  | 'keyboard' | 'moon' | 'sun' | 'circle' | 'square' | 'line' | 'arrow' | 'ellipse' | 'coords2d' | 'coords3d'
  | 'quadrant' | 'foci' | 'quadbez' | 'cubbez' | 'polyline' | 'polygon' | 'starOutline' | 'window' | 'heart'
  | 'options' | 'pencil' | 'stack' | 'folderOpen' | 'sort' | 'globe' | 'compass' | 'code' | 'terminal' | 'cloud' | 'home';

const PATHS: Record<IconName, string> = {
  menu: '<path d="M4 6.5h16M4 12h16M4 17.5h16"/>',
  brush:
    '<path d="M14.5 4.5l5 5-8 8-5-5z"/><path d="M6.5 12.5l5 5-2.6 2.6a3.5 3.5 0 0 1-5-5z"/><path d="M9.2 9.2l5 5"/>',
  eraser:
    '<path d="M9 19.5l-4.5-4.5a1.5 1.5 0 0 1 0-2.1l8-8a1.5 1.5 0 0 1 2.1 0l4.9 4.9a1.5 1.5 0 0 1 0 2.1l-5.6 5.6z"/><path d="M9 19.5h10.5"/><path d="M9.2 9.2l5 5"/>',
  undo: '<path d="M8.5 5.5L4 10l4.5 4.5"/><path d="M4.5 10h9.2a5.8 5.8 0 0 1 0 11.6H10"/>',
  redo: '<path d="M15.5 5.5L20 10l-4.5 4.5"/><path d="M19.5 10h-9.2a5.8 5.8 0 0 0 0 11.6H14"/>',
  minus: '<path d="M5 12h14"/>',
  plus: '<path d="M5 12h14M12 5v14"/>',
  zoom: '<circle cx="10.5" cy="10.5" r="6"/><path d="M15 15l5 5"/>',
  file: '<path d="M6.5 3.5h7l4.5 4.5v12.5h-11.5z"/><path d="M13.5 3.5V8H18"/>',
  open: '<path d="M3.5 7.5a1 1 0 0 1 1-1h5l2 2h8a1 1 0 0 1 1 1v8.5a1 1 0 0 1-1 1h-15a1 1 0 0 1-1-1z"/>',
  save: '<path d="M5 4.5h11l3 3v12H5z"/><path d="M8.5 4.5v5h6v-5"/><path d="M8 20.5v-6h8v6"/>',
  new: '<path d="M6.5 3.5h7l4.5 4.5v12.5h-11.5z"/><path d="M13.5 3.5V8H18"/><path d="M12 11v6M9 14h6"/>',
  page: '<path d="M6 3.5h12v17H6z"/><path d="M9 8h6"/>',
  close: '<path d="M6 6l12 12M18 6L6 18"/>',
  check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
  hand: '<path d="M8 12V6.2a1.4 1.4 0 0 1 2.8 0V11"/><path d="M10.8 11V5a1.4 1.4 0 0 1 2.8 0v6"/><path d="M13.6 11V6.5a1.4 1.4 0 0 1 2.8 0V15a5.5 5.5 0 0 1-5.5 5.5h-1.2a5 5 0 0 1-3.6-1.5L6.2 13a1.4 1.4 0 0 1 2-2l.5.5"/>',
  pen: '<path d="M4 20l1.2-4.6L16.4 4.2a1.4 1.4 0 0 1 2 0l1.4 1.4a1.4 1.4 0 0 1 0 2L8.6 18.8z"/><path d="M14.6 6l3.4 3.4"/>',
  trash: '<path d="M4.5 7h15"/><path d="M9.5 7V5h5v2"/><path d="M6.5 7l.9 12.5h9.2L17.5 7"/><path d="M10 11v5M14 11v5"/>',
  split: '<path d="M3.5 12h17" stroke-dasharray="2.4 2.4"/><path d="M12 4.5v4M12 15.5v4"/><path d="M9.5 7l2.5-2.5L14.5 7M9.5 17l2.5 2.5L14.5 17"/>',
  sidebar: '<rect x="3.5" y="4.5" width="17" height="15" rx="2"/><path d="M9.5 4.5v15"/>',
  tabs: '<rect x="4" y="8" width="16" height="11" rx="2"/><path d="M7 8V5h10v3"/>',
  overview: '<rect x="4" y="4" width="6.5" height="6.5" rx="1.2"/><rect x="13.5" y="4" width="6.5" height="6.5" rx="1.2"/><rect x="4" y="13.5" width="6.5" height="6.5" rx="1.2"/><rect x="13.5" y="13.5" width="6.5" height="6.5" rx="1.2"/>',
  focus: '<path d="M4 8.5V5.5a1 1 0 0 1 1-1h3"/><path d="M16 4.5h3a1 1 0 0 1 1 1v3"/><path d="M20 15.5v3a1 1 0 0 1-1 1h-3"/><path d="M8 19.5H5a1 1 0 0 1-1-1v-3"/><circle cx="12" cy="12" r="2"/>',
  folder: '<path d="M3.5 7a1.5 1.5 0 0 1 1.5-1.5h4.5l2 2H19a1.5 1.5 0 0 1 1.5 1.5V17a1.5 1.5 0 0 1-1.5 1.5H5A1.5 1.5 0 0 1 3.5 17z"/>',
  folderOpen: '<path d="M3.5 18.5V6.5a1 1 0 0 1 1-1h4.6l1.8 1.8h6.6a1 1 0 0 1 1 1v1.2"/><path d="M3.5 18.5l2.2-7.2h15.2l-2.2 7.2z"/>',
  note: '<path d="M6 3.5h12v17H6z"/><path d="M9 8h6M9 11.5h6M9 15h4"/>',
  image: '<rect x="3.5" y="5" width="17" height="14" rx="2"/><circle cx="8.5" cy="9.5" r="1.5"/><path d="M4 17l5-4.5 4 3.5 2.5-2 4.5 4"/>',
  pdf: '<path d="M6.5 3.5h7l4.5 4.5v12.5h-11.5z"/><path d="M13.5 3.5V8H18"/><path d="M9 16v-4h1.3a1.3 1.3 0 0 1 0 2.6H9"/><path d="M13 16v-4h1.2a2 2 0 0 1 0 4z"/>',
  xopp: '<path d="M6.5 3.5h7l4.5 4.5v12.5h-11.5z"/><path d="M13.5 3.5V8H18"/><path d="M9 12l3 5 3-5"/>',
  text: '<path d="M5 6.5h14"/><path d="M12 6.5v12"/><path d="M9 18.5h6"/>',
  shaper: '<rect x="4" y="4" width="7" height="7" rx="1.2"/><path d="M13 7h7v10h-7z"/><path d="M7.5 13l-3 3"/>',
  typewriter: '<rect x="3.5" y="9" width="17" height="8" rx="1.5"/><path d="M7 9V5.5h10V9"/><path d="M6.5 20h11"/><path d="M7 13h1M10 13h1M13 13h1M16 13h1"/>',
  selector: '<path d="M4.5 4.5l15 6-6.5 2.2L10.5 19z"/>',
  tools: '<path d="M4.5 15.5h15"/><path d="M12 4.5v7M9 8.5l3-4 3 4"/><path d="M8 19.5h8"/>',
  laser: '<path d="M12 3.5l2 5.8 5.8-1.5-4 4.2 4 4.2-5.8-1.5L12 20.5l-2-5.8-5.8 1.5 4-4.2-4-4.2 5.8 1.5z"/>',
  verticalspace: '<path d="M4 5.5h16M4 18.5h16"/><path d="M12 8v8M9.5 10.5L12 8l2.5 2.5M9.5 13.5L12 16l2.5-2.5"/>',
  camera: '<path d="M4 8.5l4.5 3.5L4 15.5z"/><path d="M20 8.5L15.5 12l4.5 3.5z"/><path d="M9 12h6"/>',
  search: '<circle cx="10.5" cy="10.5" r="6"/><path d="M15 15l5 5"/>',
  fresh: '<path d="M19.5 12a7.5 7.5 0 1 1-2.2-5.3"/><path d="M19.5 4.5v4h-4"/>',
  gear: '<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z"/>',
  up: '<path d="M12 19V5M6.5 10.5L12 5l5.5 5.5"/>',
  upLevel: '<path d="M6.5 14.5L12 9l5.5 5.5"/><path d="M4 19.5h16"/>',
  collapse: '<path d="M5 12h14"/>',
  expand: '<path d="M5 12h14M12 5v14"/>',
  down: '<path d="M12 5v14M6.5 13.5L12 19l5.5-5.5"/>',
  right: '<path d="M9.5 6.5L15 12l-5.5 5.5"/>',
  left: '<path d="M14.5 6.5L9 12l5.5 5.5"/>',
  rename: '<path d="M4 20l1-4.2L15.8 5a1.4 1.4 0 0 1 2 0l1.2 1.2a1.4 1.4 0 0 1 0 2L8.2 19z"/><path d="M13.8 7l3.2 3.2"/>',
  duplicate: '<rect x="8.5" y="8.5" width="11.5" height="11.5" rx="2"/><path d="M15.5 8.5V6A1.5 1.5 0 0 0 14 4.5H6A1.5 1.5 0 0 0 4.5 6v8A1.5 1.5 0 0 0 6 15.5h2.5"/>',
  move: '<path d="M12 4v16M4 12h16"/><path d="M9.5 6.5L12 4l2.5 2.5M9.5 17.5L12 20l2.5-2.5M6.5 9.5L4 12l2.5 2.5M17.5 9.5L20 12l-2.5 2.5"/>',
  info: '<circle cx="12" cy="12" r="8.5"/><path d="M12 11v5.5"/><path d="M12 7.8v.4"/>',
  warning: '<path d="M12 4.5l8.5 15h-17z"/><path d="M12 10v4.5"/><path d="M12 17.2v.3"/>',
  play: '<path d="M7 5.5l11 6.5-11 6.5z"/>',
  chevronDown: '<path d="M6.5 9.5L12 15l5.5-5.5"/>',
  chevronRight: '<path d="M9.5 6.5L15 12l-5.5 5.5"/>',
  download: '<path d="M12 4v11M7.5 10.5L12 15l4.5-4.5"/><path d="M5 19.5h14"/>',
  upload: '<path d="M12 15V4M7.5 8.5L12 4l4.5 4.5"/><path d="M5 19.5h14"/>',
  print: '<path d="M7 8.5V4h10v4.5"/><rect x="4" y="8.5" width="16" height="8" rx="1.5"/><path d="M7 14h10v5.5H7z"/>',
  share: '<circle cx="6" cy="12" r="2"/><circle cx="17.5" cy="6" r="2"/><circle cx="17.5" cy="18" r="2"/><path d="M7.8 11l7.9-4M7.8 13l7.9 4"/>',
  cursor: '<path d="M5.5 3.5l13 6.5-5.6 1.9L10.9 17z"/>',
  arrowUp: '<path d="M12 19V5M6.5 10.5L12 5l5.5 5.5"/>',
  arrowDown: '<path d="M12 5v14M6.5 13.5L12 19l5.5-5.5"/>',
  dots: '<circle cx="6" cy="12" r="1.4"/><circle cx="12" cy="12" r="1.4"/><circle cx="18" cy="12" r="1.4"/>',
  grid: '<path d="M4 4h16v16H4z"/><path d="M4 9.3h16M4 14.7h16M9.3 4v16M14.7 4v16"/>',
  lock: '<rect x="5" y="10.5" width="14" height="9.5" rx="2"/><path d="M8 10.5V8a4 4 0 0 1 8 0v2.5"/>',
  unlock: '<rect x="5" y="10.5" width="14" height="9.5" rx="2"/><path d="M8 10.5V8a4 4 0 0 1 7.6-1.6"/>',
  eye: '<path d="M3.5 12S7 6 12 6s8.5 6 8.5 6-3.5 6-8.5 6-8.5-6-8.5-6z"/><circle cx="12" cy="12" r="2.6"/>',
  eyeOff: '<path d="M4 4l16 16"/><path d="M9.6 5.9A9.5 9.5 0 0 1 12 5.5c5 0 8.5 6.5 8.5 6.5a14.5 14.5 0 0 1-3 3.6"/><path d="M6.5 8.4A15 15 0 0 0 3.5 12s3.5 6.5 8.5 6.5c1.4 0 2.7-.4 3.8-.9"/>',
  palette: '<path d="M12 3.5a8.5 8.5 0 1 0 0 17c1.4 0 2-1 1.6-2-.4-1.2 0-2 1.2-2h2.2a3.5 3.5 0 0 0 3.5-3.5c0-5-3.9-9.5-8.5-9.5z"/><circle cx="7.8" cy="11" r="1"/><circle cx="10" cy="7.4" r="1"/><circle cx="14.5" cy="7.4" r="1"/>',
  bold: '<path d="M7 4.5h6a3.5 3.5 0 0 1 0 7H7z"/><path d="M7 11.5h7a3.75 3.75 0 0 1 0 7.5H7z"/>',
  italic: '<path d="M10 4.5h7M7 19.5h7M14.5 4.5l-5 15"/>',
  underline: '<path d="M7 4.5v7a5 5 0 0 0 10 0v-7"/><path d="M6 19.5h12"/>',
  strikethrough: '<path d="M7.5 7.5A3.5 3.5 0 0 1 11 4.5h2.5a3.3 3.3 0 0 1 3 2"/><path d="M8 16.5a3.5 3.5 0 0 0 3 3h2.5a3.3 3.3 0 0 0 3.1-2"/><path d="M4.5 12h15"/>',
  alignLeft: '<path d="M4 6.5h16M4 10.5h10M4 14.5h16M4 18.5h10"/>',
  alignCenter: '<path d="M4 6.5h16M7 10.5h10M4 14.5h16M7 18.5h10"/>',
  alignRight: '<path d="M4 6.5h16M10 10.5h10M4 14.5h16M10 18.5h10"/>',
  fill: '<path d="M4 12l8-8 8 8-8 8z"/><path d="M8 12h8"/>',
  emoji: '<circle cx="12" cy="12" r="8.5"/><circle cx="9.2" cy="10" r=".9"/><circle cx="14.8" cy="10" r=".9"/><path d="M8.2 14.2a4.6 4.6 0 0 0 7.6 0"/>',
  clearFormat: '<path d="M5 6.5h14"/><path d="M12 6.5v12"/><path d="M4.5 4.5l15 15"/>',
  swap: '<path d="M4.5 8.5h14l-3.5-3.5M19.5 15.5h-14l3.5 3.5"/>',
  star: '<path d="M12 4l2.4 5 5.6.8-4 3.9 1 5.5L12 16.6 7 19.2l1-5.5-4-3.9 5.6-.8z"/>',
  keyboard: '<rect x="2.5" y="6.5" width="19" height="11" rx="2"/><path d="M6 10.5h.01M9.5 10.5h.01M13 10.5h.01M16.5 10.5h.01M6 14h.01M8.5 14h7M18 14h.01"/>',
  moon: '<path d="M20 14.5A8.5 8.5 0 0 1 9.5 4a8.5 8.5 0 1 0 10.5 10.5z"/>',
  sun: '<circle cx="12" cy="12" r="4"/><path d="M12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M5.3 18.7l1.4-1.4M17.3 6.7l1.4-1.4"/>',
  circle: '<circle cx="12" cy="12" r="8"/>',
  square: '<rect x="4.5" y="4.5" width="15" height="15" rx="1.5"/>',
  line: '<path d="M5 19L19 5"/>',
  arrow: '<path d="M5 19L19 5"/><path d="M11.5 5H19v7.5"/>',
  ellipse: '<ellipse cx="12" cy="12" rx="9" ry="5"/>',
  coords2d: '<path d="M5 4v15h15"/><path d="M5 19L13 11l6-6"/>',
  coords3d: '<path d="M5 19V5M5 19h14M5 19l8-5"/>',
  quadrant: '<path d="M5 4v15h15"/><path d="M5 19L20 4"/>',
  foci: '<ellipse cx="12" cy="12" rx="9" ry="5"/><circle cx="9" cy="12" r="1"/><circle cx="15" cy="12" r="1"/>',
  quadbez: '<path d="M4 19Q12 3 20 19"/>',
  cubbez: '<path d="M4 19C8 4 16 4 20 19"/>',
  polyline: '<path d="M4 17l5-8 5 5 6-9"/><circle cx="4" cy="17" r="1.2"/><circle cx="9" cy="9" r="1.2"/><circle cx="14" cy="14" r="1.2"/><circle cx="20" cy="5" r="1.2"/>',
  polygon: '<path d="M5 8l7-3 7 4-2 8-9 1z"/>',
  starOutline: '<path d="M12 4l2.4 5 5.6.8-4 3.9 1 5.5L12 16.6 7 19.2l1-5.5-4-3.9 5.6-.8z"/>',
  window: '<rect x="3.5" y="4.5" width="17" height="15" rx="2"/><path d="M3.5 9h17"/>',
  heart: '<path d="M12 19.5S4 14.6 4 9.4A4.2 4.2 0 0 1 12 7a4.2 4.2 0 0 1 8 2.4c0 5.2-8 10.1-8 10.1z"/>',
  options: '<path d="M4 7h10M18 7h2M4 17h2M10 17h10"/><circle cx="16" cy="7" r="2"/><circle cx="8" cy="17" r="2"/>',
  pencil: '<path d="M4 20l1-4.2L15.8 5a1.4 1.4 0 0 1 2 0l1.2 1.2a1.4 1.4 0 0 1 0 2L8.2 19z"/>',
  stack: '<path d="M12 4l8.5 4.5L12 13 3.5 8.5z"/><path d="M3.5 12.5L12 17l8.5-4.5"/><path d="M3.5 16.5L12 21l8.5-4.5"/>',
  sort: '<path d="M7 5v14M4.5 7.5L7 5l2.5 2.5M7 19l2.5-2.5M4.5 16.5L7 19"/><path d="M12 7h8M12 12h6M12 17h4"/>',
globe: '<circle cx="12" cy="12" r="8.5"/><path d="M3.5 12h17"/><path d="M12 3.5c2.6 2.4 3.8 5.2 3.8 8.5s-1.2 6.1-3.8 8.5c-2.6-2.4-3.8-5.2-3.8-8.5S9.4 5.9 12 3.5z"/>',
compass: '<circle cx="12" cy="12" r="8.5"/><path d="M15.5 8.5l-2 5-5 2 2-5z"/>',
code: '<path d="M8.5 7.5L4 12l4.5 4.5"/><path d="M15.5 7.5L20 12l-4.5 4.5"/><path d="M13.5 5l-3 14"/>',
terminal: '<rect x="3.5" y="5" width="17" height="14" rx="2"/><path d="M7 10l3 2.5L7 15"/><path d="M12.5 15H17"/>',
cloud: '<path d="M7 18.5a4.5 4.5 0 0 1-.6-8.96A5.5 5.5 0 0 1 17 9.4a4 4 0 0 1 1.5 7.7c-.4.2-.9.4-1.5.4z"/>',
home: '<path d="M4 11.5L12 4l8 7.5"/><path d="M6 10.5V19.5h12v-9"/><path d="M10 19.5v-5h4v5"/>',
};

export function iconPath(name: IconName): string {
  return PATHS[name] ?? PATHS.circle;
}

/** The icon for a shape builder. */
export function shapeIcon(id: string): IconName {
  switch (id) {
    case 'line': return 'line';
    case 'arrow': return 'arrow';
    case 'rectangle': return 'square';
    case 'grid': return 'grid';
    case 'coord_system_2d': return 'coords2d';
    case 'coord_system_3d': return 'coords3d';
    case 'quadrant_coord_system_2d': return 'quadrant';
    case 'ellipse': return 'ellipse';
    case 'foci_ellipse': return 'foci';
    case 'quadbez': return 'quadbez';
    case 'cubbez': return 'cubbez';
    case 'polyline': return 'polyline';
    case 'polygon': return 'polygon';
    default: return 'grid';
  }
}
