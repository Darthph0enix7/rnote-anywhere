import { describe, expect, it } from 'vitest';
import { soundsForKey } from './sounds';

describe('typewriter sounds', () => {
  const names = (key: string | null) => soundsForKey(key, () => 7).map(([name]) => name);

  it('fit the key as on desktop', () => {
    expect(names('a')).toEqual(['typewriter_07']);
    expect(names(null)).toEqual(['typewriter_07']);
    expect(names('Backspace')).toEqual(['typewriter_07']);
    expect(names('ArrowLeft')).toEqual(['typewriter_thump']);
    expect(names('Enter')).toEqual(['typewriter_bell', 'typewriter_linefeed']);
  });
});
