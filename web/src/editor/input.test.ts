import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { PenButton, PointerInput } from './input';

type Call = [string, ...unknown[]];

let calls: Call[];
let buttons: PenButton[];
let hovers: boolean[];
let modifiers: number[];
let input: PointerInput;
let element: EventTarget;

afterEach(() => vi.useRealTimers());

beforeEach(() => {
  vi.useFakeTimers();
  calls = [];
  buttons = [];
  hovers = [];
  modifiers = [];
  element = Object.assign(new EventTarget(), {
    style: {},
    getBoundingClientRect: () => ({ left: 0, top: 0 }),
    setPointerCapture: () => {},
  });
  const log = (name: string) => (...args: unknown[]) => {
    calls.push([name, ...args.map((a) => (a instanceof Float64Array ? [...a] : a))]);
  };
  input = new PointerInput(element as HTMLElement, {
    // The tests below only ask whether something other than the tip is used
    penDown: (button, sample) => {
      buttons.push(button);
      log('down')(button !== PenButton.Tip, sample);
      return true;
    },
    penMove: log('move'),
    penUp: log('up'),
    penDiscard: log('discard'),
    panBy: log('pan'),
    zoomBy: log('zoom'),
    longPress: log('long press'),
    contextMenu: log('menu'),
    penHover: (eraserEnd) => hovers.push(eraserEnd),
    penLeave: () => {},
    setModifiers: (bits) => modifiers.push(bits),
  });
});

let time = 0;
function send(type: string, id: number, pointerType: string, x: number, extra: object = {}): void {
  const event = new Event(type, { cancelable: true });
  const fields = { pointerId: id, pointerType, clientX: x, clientY: 0, pressure: 0.6, buttons: 1, button: 0, timeStamp: (time += 10), ...extra };
  for (const [key, value] of Object.entries(fields)) Object.defineProperty(event, key, { value });
  element.dispatchEvent(event);
}
const names = () => calls.map((c) => c[0]);

describe('pen', () => {
  it('keeps the last pressure when it is lifted', () => {
    send('pointerdown', 1, 'pen', 0);
    send('pointermove', 1, 'pen', 10, { pressure: 0.8 });
    send('pointerup', 1, 'pen', 10, { pressure: 0, buttons: 0 });
    expect((calls.at(-1)![1] as number[])[2]).toBe(0.8);
  });

  it('uses raw updates or moves for a stroke, never both', () => {
    send('pointerdown', 1, 'pen', 0);
    send('pointerrawupdate', 1, 'pen', 10);
    send('pointermove', 1, 'pen', 10);
    expect(names()).toEqual(['down', 'move']);
    send('pointerup', 1, 'pen', 10);
    send('pointerdown', 1, 'pen', 0);
    send('pointermove', 1, 'pen', 10);
    expect(names().slice(3)).toEqual(['down', 'move']);
  });

  it('erases after the side button was seen while hovering on Android', () => {
    input.options.hoverTipIsButton = true;
    send('pointermove', 1, 'pen', 0, { buttons: 1, pressure: 0 });
    send('pointerdown', 1, 'pen', 0);
    expect(calls[0]![1]).toBe(true);
  });

  it('keeps a stroke that the browser cancels', () => {
    send('pointerdown', 1, 'pen', 0);
    send('pointercancel', 1, 'pen', 0);
    expect(names()).toEqual(['down', 'up']);
  });

  it('ignores the palm during a stroke and shortly after it', () => {
    send('pointerdown', 1, 'pen', 0);
    send('pointerdown', 2, 'touch', 50);
    send('pointermove', 2, 'touch', 80);
    send('pointerup', 1, 'pen', 0);
    send('pointerdown', 3, 'touch', 50);
    send('pointermove', 3, 'touch', 80);
    expect(names()).toEqual(['down', 'up']);
  });
});

describe('pen buttons', () => {
  const erase = (n: number) => calls.filter((c) => c[0] === 'down')[n]![1];

  for (const type of ['pen', 'mouse']) {
    it(`pans with the middle button of a ${type}`, () => {
      send('pointerdown', 1, type, 0, { button: 1, buttons: 4, pressure: 0 });
      send('pointermove', 1, type, 10, { button: -1, buttons: 4, pressure: 0 });
      send('pointerup', 1, type, 10, { button: 1, buttons: 0, pressure: 0 });
      send('pointermove', 1, type, 50, { button: -1, buttons: 0, pressure: 0 });
      expect(calls).toEqual([['pan', -10, 0]]);
    });
  }

  it('pans when only movements report the middle button', () => {
    send('pointermove', 1, 'pen', 0, { button: -1, buttons: 4, pressure: 0 });
    send('pointermove', 1, 'pen', 10, { button: -1, buttons: 4, pressure: 0 });
    send('pointermove', 1, 'pen', 15, { button: -1, buttons: 0, pressure: 0 });
    send('pointermove', 1, 'pen', 90, { button: -1, buttons: 0, pressure: 0 });
    expect(calls.reduce((sum, c) => sum + (c[1] as number), 0)).toBe(-15);
    expect(new Set(names())).toEqual(new Set(['pan']));
  });

  it('keeps panning when the movement comes from another pointer', () => {
    send('pointerdown', 1, 'mouse', 0, { button: 1, buttons: 4 });
    send('pointermove', 2, 'pen', 10, { button: -1, buttons: 0, pressure: 0 });
    send('pointermove', 2, 'pen', 20, { button: -1, buttons: 0, pressure: 0 });
    send('pointerup', 1, 'mouse', 20, { button: 1, buttons: 0 });
    send('pointermove', 2, 'pen', 90, { button: -1, buttons: 0, pressure: 0 });
    expect(calls).toEqual([['pan', -10, 0], ['pan', -10, 0]]);
  });

  it('writes normally after panning with the pen', () => {
    send('pointerdown', 1, 'pen', 0, { button: 1, buttons: 4, pressure: 0 });
    send('pointermove', 1, 'pen', 10, { button: -1, buttons: 4, pressure: 0 });
    send('pointerup', 1, 'pen', 10, { button: 1, buttons: 0, pressure: 0 });
    send('pointerdown', 1, 'pen', 10);
    expect(erase(0)).toBe(false);
  });

  it('switches from a stroke to panning, and draws nothing until the tip is lifted', () => {
    send('pointerdown', 1, 'pen', 0);
    for (let i = 0; i < 20; i++) send('pointermove', 1, 'pen', i);
    calls = [];
    send('pointermove', 1, 'pen', 20, { button: 1, buttons: 5 });
    send('pointermove', 1, 'pen', 30, { button: -1, buttons: 5 });
    send('pointermove', 1, 'pen', 30, { button: 1, buttons: 1 });
    send('pointermove', 1, 'pen', 40, { button: -1, buttons: 1 });
    expect(names().filter((n) => n !== 'pan')).toEqual(['up']);
    send('pointerup', 1, 'pen', 40, { buttons: 0 });
    send('pointerdown', 1, 'pen', 40);
    expect(names().at(-1)).toBe('down');
  });

  it('drops the dot left by touching just before the pan button', () => {
    send('pointerdown', 1, 'pen', 0);
    send('pointermove', 1, 'pen', 0, { button: 1, buttons: 5 });
    expect(names().slice(0, 2)).toEqual(['down', 'discard']);
  });

  it('erases when the tip touches while the side button is held', () => {
    send('pointerdown', 1, 'pen', 0, { button: 2, buttons: 2, pressure: 0 });
    expect(calls).toEqual([]);
    send('pointermove', 1, 'pen', 5, { button: 0, buttons: 3, pressure: 0.4 });
    expect(names()).toEqual(['down']);
    expect(erase(0)).toBe(true);
  });

  it('writes again after the end of a stroke was not reported', () => {
    send('pointerdown', 1, 'pen', 0);
    send('pointerdown', 1, 'pen', 50);
    expect(names()).toEqual(['down', 'up', 'down']);
    send('pointermove', 1, 'pen', 90, { button: -1, buttons: 0, pressure: 0 });
    vi.advanceTimersByTime(200);
    expect(names()).toEqual(['down', 'up', 'down', 'up']);
    send('pointerdown', 1, 'pen', 100);
    send('lostpointercapture', 1, 'pen', 100, { buttons: 0 });
    vi.advanceTimersByTime(200);
    expect(names().slice(4)).toEqual(['down', 'up']);
  });

  it('does not add hovering to a stroke when raw updates are used', () => {
    send('pointerdown', 1, 'pen', 0);
    send('pointerrawupdate', 1, 'pen', 10);
    send('pointerrawupdate', 1, 'pen', 90, { buttons: 0, pressure: 0 });
    expect(names()).toEqual(['down', 'move']);
  });

  it('uses the pressure of tablets that count as a mouse', () => {
    send('pointerdown', 1, 'mouse', 0, { pressure: 0.8 });
    send('pointerdown', 1, 'mouse', 0, { pressure: 0 });
    expect(calls.filter((c) => c[0] === 'down').map((c) => (c[2] as number[])[2])).toEqual([0.8, 0.5]);
  });
});

describe('unreliable tablets', () => {
  const lifted = { button: -1, buttons: 0, pressure: 0 };
  const starts = () => calls.filter((c) => c[0] === 'down').map((c) => (c[1] ? 'erase' : 'ink'));

  it('keeps writing when a movement in between reports a lifted pen', () => {
    send('pointerdown', 1, 'pen', 0);
    for (let i = 0; i < 10; i++) {
      send('pointermove', 1, 'pen', i, lifted);
      vi.advanceTimersByTime(8);
      send('pointermove', 1, 'pen', i);
      vi.advanceTimersByTime(8);
    }
    send('pointerup', 1, 'pen', 10, lifted);
    expect(names()).toEqual(['down', ...Array(10).fill('move'), 'up']);
    expect(starts()).toEqual(['ink']);
  });

  it('keeps writing when the capture is lost', () => {
    send('pointerdown', 1, 'pen', 0);
    send('lostpointercapture', 1, 'pen', 0, lifted);
    send('pointermove', 1, 'pen', 10);
    vi.advanceTimersByTime(200);
    send('pointerup', 1, 'pen', 10, lifted);
    expect(names()).toEqual(['down', 'move', 'up']);
  });

  it('continues with ink, not the eraser, after a long gap', () => {
    send('pointerdown', 1, 'pen', 0);
    send('pointermove', 1, 'pen', 5, lifted);
    vi.advanceTimersByTime(200);
    send('pointermove', 1, 'pen', 10);
    expect(names()).toEqual(['down', 'up', 'down']);
    expect(starts()).toEqual(['ink', 'ink']);
  });

  it('never erases without a side button', () => {
    send('pointermove', 1, 'pen', 0, { button: -1, pressure: 0 });
    send('pointermove', 1, 'pen', 0, { button: -1 });
    send('pointerdown', 1, 'pen', 0);
    send('pointerup', 1, 'pen', 0, lifted);
    send('pointerdown', 1, 'pen', 0);
    expect(starts()).toEqual(['ink', 'ink']);
  });

  it('writes when the touch is a mouse and the movement a pen', () => {
    send('pointerdown', 1, 'mouse', 0, { pressure: 0.5 });
    send('pointermove', 2, 'pen', 10, { pressure: 0.9 });
    send('pointerup', 1, 'mouse', 10, { buttons: 0 });
    expect(names()).toEqual(['down', 'move', 'up']);
    expect((calls[1]![1] as number[])[2]).toBe(0.9);
  });

  it('bridges missing pressure', () => {
    send('pointerdown', 1, 'pen', 0, { pressure: 0.7 });
    send('pointermove', 1, 'pen', 10, { pressure: 0 });
    expect((calls[1]![1] as number[])[2]).toBe(0.7);
  });

  it('logs events and decisions', () => {
    send('pointerdown', 1, 'pen', 0);
    expect(input.logText).toMatch(/pointerdown pen 1 0 1 0\.600 .*\n-> ink$/);
  });
});

describe('the second side button of a pen', () => {
  it('moves the page by default, even when only a movement reports it', () => {
    expect(input.options.secondButtonMovesPage).toBe(true);
    send('pointermove', 1, 'pen', 0, { button: -1, buttons: 4, pressure: 0 });
    send('pointermove', 1, 'pen', 10, { button: -1, buttons: 4, pressure: 0 });
    expect(calls.reduce((sum, c) => sum + (c[1] as number), 0)).toBe(-10);
    expect(new Set(names())).toEqual(new Set(['pan']));
  });

  it('uses its shortcut when the page should not move: the button goes to the engine once touched', () => {
    input.options.secondButtonMovesPage = false;
    send('pointerdown', 1, 'pen', 0, { button: 1, buttons: 4, pressure: 0 });
    send('pointermove', 1, 'pen', 5, { button: 0, buttons: 5, pressure: 0.4 });
    expect(names()).toEqual(['down']);
    expect(buttons).toEqual([PenButton.SecondSide]);
    send('pointermove', 1, 'pen', 15, { button: 0, buttons: 5, pressure: 0.5 });
    send('pointerup', 1, 'pen', 15, { button: 0, buttons: 0, pressure: 0 });
    expect(names()).toEqual(['down', 'move', 'up']);
  });

  it('uses its shortcut without panning when it appears as a movement', () => {
    input.options.secondButtonMovesPage = false;
    send('pointermove', 1, 'pen', 0, { button: -1, buttons: 4, pressure: 0 });
    send('pointermove', 1, 'pen', 10, { button: -1, buttons: 4, pressure: 0 });
    expect(calls).toEqual([]);
    send('pointermove', 1, 'pen', 10, { button: 0, buttons: 5, pressure: 0.3 });
    expect(buttons).toEqual([PenButton.SecondSide]);
    expect(names()).toEqual(['down']);
  });

  it('uses its shortcut while a stroke is in progress', () => {
    input.options.secondButtonMovesPage = false;
    send('pointerdown', 1, 'pen', 0);
    send('pointermove', 1, 'pen', 10);
    calls = [];
    buttons = [];
    send('pointermove', 1, 'pen', 20, { button: 1, buttons: 5 });
    send('pointermove', 1, 'pen', 30, { button: -1, buttons: 5 });
    expect(names().slice(0, 2)).toEqual(['up', 'down']);
    expect(buttons).toEqual([PenButton.SecondSide]);
    expect(names()).not.toContain('pan');
  });

  it('leaves the middle button of a mouse moving the page', () => {
    input.options.secondButtonMovesPage = false;
    send('pointerdown', 1, 'mouse', 0, { button: 1, buttons: 4, pressure: 0 });
    send('pointermove', 1, 'mouse', 10, { button: -1, buttons: 4, pressure: 0 });
    send('pointerup', 1, 'mouse', 10, { button: 1, buttons: 0, pressure: 0 });
    expect(calls).toEqual([['pan', -10, 0]]);
    expect(buttons).toEqual([]);
  });

  it('does not repeat the press while the button stays down', () => {
    input.options.secondButtonMovesPage = false;
    send('pointerdown', 1, 'pen', 0, { button: 1, buttons: 4, pressure: 0 });
    send('pointermove', 1, 'pen', 5, { button: 0, buttons: 5, pressure: 0.4 });
    send('pointermove', 1, 'pen', 9, { button: 0, buttons: 5, pressure: 0.4 });
    send('pointermove', 1, 'pen', 13, { button: 0, buttons: 5, pressure: 0.4 });
    expect(buttons).toEqual([PenButton.SecondSide]);
    expect(names().filter((n) => n === 'down')).toHaveLength(1);
  });
});

describe('buttons and keys for the engine', () => {
  it('tells the buttons apart', () => {
    send('pointerdown', 1, 'pen', 0, { buttons: 32, button: 5 });
    send('pointerup', 1, 'pen', 0, { buttons: 0 });
    send('pointerdown', 1, 'pen', 0, { buttons: 3 });
    send('pointerup', 1, 'pen', 0, { buttons: 0 });
    send('pointerdown', 1, 'mouse', 0, { buttons: 2, button: 2 });
    send('pointermove', 1, 'mouse', 10, { buttons: 2, button: -1 });
    send('pointerup', 1, 'mouse', 10, { buttons: 0, button: 2 });
    expect(buttons).toEqual([PenButton.EraserEnd, PenButton.Side, PenButton.RightMouse]);
    expect(names().slice(-3)).toEqual(['down', 'move', 'up']);
  });

  it('reports hovering only while nothing touches', () => {
    send('pointermove', 1, 'pen', 0, { button: -1, buttons: 0, pressure: 0 });
    send('pointermove', 1, 'pen', 0, { button: -1, buttons: 32, pressure: 0 });
    send('pointerdown', 1, 'pen', 0);
    send('pointermove', 1, 'pen', 5);
    expect(hovers).toEqual([false, true]);
  });

  it('reports modifier keys when they change', () => {
    send('pointerdown', 1, 'pen', 0, { ctrlKey: true });
    send('pointermove', 1, 'pen', 5, { ctrlKey: true });
    send('pointermove', 1, 'pen', 9, { ctrlKey: true, shiftKey: true });
    send('pointerup', 1, 'pen', 9, { buttons: 0 });
    send('pointermove', 1, 'pen', 9, { button: -1, buttons: 0, pressure: 0 });
    expect(modifiers).toEqual([2, 3, 0]);
  });
});

describe('moving the page with Alt', () => {
  it('moves, zooms with Shift, and never draws', () => {
    send('pointerdown', 1, 'pen', 0, { altKey: true });
    send('pointermove', 1, 'pen', 10, { altKey: true, button: -1 });
    send('pointerup', 1, 'pen', 10, { altKey: true, buttons: 0 });
    expect(calls).toEqual([['pan', -10, 0]]);
    calls.length = 0;
    send('pointerdown', 1, 'mouse', 50, { altKey: true, shiftKey: true });
    send('pointermove', 1, 'mouse', 50, { altKey: true, shiftKey: true, button: -1, clientY: -20 });
    send('pointerup', 1, 'mouse', 50, { buttons: 0 });
    expect(names()).toEqual(['zoom']);
    expect(calls[0]![1] as number).toBeCloseTo(Math.exp(0.1));
    expect(calls[0]!.slice(2)).toEqual([50, 0]);
    calls.length = 0;
    send('pointerdown', 1, 'pen', 0);
    send('pointerup', 1, 'pen', 0, { buttons: 0 });
    expect(names()).toEqual(['down', 'up']);
  });
});

describe('touch', () => {
  beforeEach(() => (time += 1000));

  it('pans with one finger, pans and zooms with two', () => {
    send('pointerdown', 1, 'touch', 0);
    send('pointermove', 1, 'touch', 10);
    expect(calls).toEqual([['pan', -10, 0]]);
    send('pointerdown', 2, 'touch', 110);
    send('pointermove', 2, 'touch', 210);
    expect(calls.slice(1)).toEqual([['pan', -50, 0], ['zoom', 2, 110, 0]]);
  });

  it('turns finger drawing into a gesture when a second finger lands', () => {
    input.options.touchDrawing = true;
    send('pointerdown', 1, 'touch', 0);
    send('pointermove', 1, 'touch', 10);
    send('pointerdown', 2, 'touch', 100);
    send('pointermove', 2, 'touch', 200);
    expect(names()).toEqual(['down', 'move', 'discard', 'pan', 'zoom']);
  });

  it('notices two resting fingers, but not moving or lifted ones', () => {
    const press = (then: () => void) => {
      send('pointerdown', 1, 'touch', 0);
      send('pointerdown', 2, 'touch', 100);
      then();
      vi.advanceTimersByTime(1000);
      send('pointerup', 1, 'touch', 0);
      send('pointerup', 2, 'touch', 100);
      return names().filter((n) => n === 'long press').length;
    };
    expect(press(() => send('pointermove', 2, 'touch', 160))).toBe(0);
    expect(press(() => send('pointerup', 2, 'touch', 100))).toBe(0);
    expect(press(() => {})).toBe(1);
  });

  it('opens the menu for one resting finger only', () => {
    send('pointerdown', 1, 'touch', 30);
    vi.advanceTimersByTime(1000);
    expect(calls).toEqual([['menu', 30, 0]]);
    send('pointermove', 1, 'touch', 90);
    send('pointerup', 1, 'touch', 90);
    send('pointerdown', 1, 'touch', 30);
    send('pointermove', 1, 'touch', 60);
    vi.advanceTimersByTime(1000);
    expect(names()).toEqual(['menu', 'pan']);
  });

  it('can move with two fingers without zooming', () => {
    input.options.blockPinchZoom = true;
    send('pointerdown', 1, 'touch', 0);
    send('pointerdown', 2, 'touch', 100);
    send('pointermove', 2, 'touch', 200);
    expect(names()).toEqual(['pan']);
  });

  it('drops the stroke when all input is reset', () => {
    input.options.touchDrawing = true;
    send('pointerdown', 1, 'touch', 0);
    input.reset();
    send('pointermove', 1, 'touch', 10);
    expect(names()).toEqual(['down', 'discard']);
  });
});
