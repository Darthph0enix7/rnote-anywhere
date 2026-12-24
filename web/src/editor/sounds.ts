// Pen and typewriter sounds, with the same files and rules as desktop Rnote.
//
// Nothing is loaded before the first sound, and a missing sound never disturbs drawing.

const URLS = import.meta.glob<string>('../engine-pkg/sounds/*.wav', { query: '?url', import: 'default', eager: true });

const MARKER_COUNT = 15;
const KEY_COUNT = 30;
/** Places in the brush recording where a stroke begins, in seconds. */
const BRUSH_STARTS = [0, 0.91, 4.129, 6, 8.56];
/** The brush gets silent when the pen rests for this long. */
const BRUSH_TIMEOUT_MS = 600;
const LINEFEED_DELAY = 0.2;

const random = (count: number) => Math.floor(Math.random() * count);
const numbered = (name: string, index: number) => `${name}_${String(index).padStart(2, '0')}`;

/** The sounds for a key, with their delay in seconds. No key means pasted or composed text. */
export function soundsForKey(key: string | null, pick = random): [name: string, delay: number][] {
  if (key === 'Enter') return [['typewriter_bell', 0], ['typewriter_linefeed', LINEFEED_DELAY]];
  const types = key === null || [...key].length === 1 || /^(Backspace|Delete|Tab)$/.test(key);
  return [[types ? numbered('typewriter', pick(KEY_COUNT)) : 'typewriter_thump', 0]];
}

class PenSounds {
  private context: AudioContext | null = null;
  private readonly buffers = new Map<string, Promise<AudioBuffer | null>>();
  private brushSource: AudioBufferSourceNode | null = null;
  private brushStarting = false;
  private brushTimer: ReturnType<typeof setTimeout> | undefined;

  /** Load what the pen needs, so that the first stroke is not silent. */
  prepare(): void {
    void this.buffer('brush');
    for (let i = 0; i < MARKER_COUNT; i++) void this.buffer(numbered('marker', i));
  }

  marker(): void {
    void this.play(numbered('marker', random(MARKER_COUNT)));
  }

  /** To be called for every movement of the brush. */
  brush(): void {
    clearTimeout(this.brushTimer);
    this.brushTimer = setTimeout(() => this.stopBrush(), BRUSH_TIMEOUT_MS);
    if (this.brushSource || this.brushStarting) return;
    this.brushStarting = true;
    void this.play('brush', 0, BRUSH_STARTS[random(BRUSH_STARTS.length)]).then((source) => {
      this.brushStarting = false;
      this.brushSource = source;
    });
  }

  key(key: string | null): void {
    for (const [name, delay] of soundsForKey(key)) void this.play(name, delay);
  }

  private stopBrush(): void {
    this.brushSource?.stop();
    this.brushSource = null;
  }

  private audio(): AudioContext | null {
    if (typeof AudioContext === 'undefined') return null;
    this.context ??= new AudioContext({ latencyHint: 'interactive' });
    // Browsers start it suspended until the user did something
    if (this.context.state === 'suspended') void this.context.resume().catch(() => undefined);
    return this.context;
  }

  private buffer(name: string): Promise<AudioBuffer | null> {
    let work = this.buffers.get(name);
    if (!work) {
      work = this.load(name).catch((e: unknown) => {
        console.warn(`The sound ${name} could not be loaded.`, e);
        return null;
      });
      this.buffers.set(name, work);
    }
    return work;
  }

  private async load(name: string): Promise<AudioBuffer | null> {
    const url = URLS[`../engine-pkg/sounds/${name}.wav`];
    const context = this.audio();
    if (!url || !context) return null;
    const response = await fetch(url);
    if (!response.ok) throw new Error(`${response.status}`);
    return context.decodeAudioData(await response.arrayBuffer());
  }

  /** `loopFrom` repeats the sound endlessly, starting at that second. */
  private async play(name: string, delay = 0, loopFrom?: number): Promise<AudioBufferSourceNode | null> {
    const buffer = await this.buffer(name);
    const context = this.audio();
    if (!buffer || !context) return null;
    const source = context.createBufferSource();
    source.buffer = buffer;
    source.loop = loopFrom !== undefined;
    source.connect(context.destination);
    source.start(context.currentTime + delay, loopFrom ?? 0);
    return source;
  }
}

/** Shared by all open notes. */
export const penSounds = new PenSounds();
