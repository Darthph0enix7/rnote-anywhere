import { afterEach, expect, it, vi } from 'vitest';
import { CJK_URLS, loadCjkFont } from './cjk';

afterEach(() => vi.unstubAllGlobals());

it('loads a font once, and tries again after a failure with a single warning', async () => {
  const [first, second] = Object.keys(CJK_URLS) as [string, string];
  const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
  const use = vi.fn();
  let online = false;
  const fetch = vi.fn(async () => new Response(online ? new Uint8Array([1, 2]) : null, { status: online ? 200 : 503 }));
  vi.stubGlobal('fetch', fetch);

  await loadCjkFont(first, use);
  await loadCjkFont(second, use);
  expect(use).not.toHaveBeenCalled();
  expect(warn).toHaveBeenCalledTimes(1);

  online = true;
  await Promise.all([loadCjkFont(first, use), loadCjkFont(first, use)]);
  await loadCjkFont(first, use);
  expect(use).toHaveBeenCalledTimes(1);
  expect(fetch).toHaveBeenCalledTimes(3);
});
