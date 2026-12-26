// Open notes: notebooks, tabs, saving, conflicts, two windows and recovery, in the real app.

import { expect, test, type BrowserContext, type Page } from '@playwright/test';

const stage = (page: Page) => page.locator('[data-active="true"] [data-testid="stage"]');
const id = (page: Page, name: string) => page.locator(`[data-testid="${name}"]`);

async function start(context: BrowserContext): Promise<{ page: Page; problems: string[] }> {
  const page = await context.newPage();
  const problems: string[] = [];
  page.on('pageerror', (e) => problems.push(e.message));
  page.on('console', (m) => {
    if (m.type() === 'error') problems.push(m.text());
  });
  await page.goto('/');
  await expect(page.locator('[data-active="true"][data-ready="true"]')).toHaveCount(1);
  await expect(id(page, 'busy')).toHaveCount(0);
  return { page, problems };
}

/** Draws with the mouse, so anything lying above the page makes the test fail. */
async function draw(page: Page, row = 0): Promise<void> {
  const box = (await stage(page).boundingBox())!;
  const [x, y] = [box.x + box.width * 0.45, box.y + box.height * 0.45 + row * 30];
  await page.mouse.move(x, y);
  await page.mouse.down();
  await page.mouse.move(x + 90, y + 15, { steps: 6 });
  await page.mouse.up();
  await expect(id(page, 'undo')).toBeEnabled();
}

async function saveInNotebook(page: Page, name: string): Promise<void> {
  await page.keyboard.press('Control+s');
  await id(page, 'save-name').fill(name);
  await id(page, 'save-notebook').click();
  await expect(page.locator('[data-dialog="save-dialog"]')).toHaveCount(0);
  await expect(id(page, 'doc-title')).toContainText(name);
}

/** Size of a note in the first notebook, read with the storage layer of a second page. */
async function noteSize(page: Page, name: string): Promise<number> {
  return page.evaluate(async (wanted) => {
    const sizes: number[] = [];
    const walk = async (dir: FileSystemDirectoryHandle): Promise<void> => {
      for await (const [entry, handle] of dir as unknown as AsyncIterable<[string, FileSystemHandle]>) {
        if (handle.kind === 'directory') await walk(handle as FileSystemDirectoryHandle);
        else if (entry === wanted) sizes.push((await (handle as FileSystemFileHandle).getFile()).size);
      }
    };
    await walk(await navigator.storage.getDirectory());
    return sizes[0] ?? 0;
  }, name);
}

test('a note is saved in the notebook, saves itself and comes back after a reload', async ({ context }) => {
  const { page, problems } = await start(context);
  await draw(page);
  await saveInNotebook(page, 'Physics');
  const before = await noteSize(page, 'Physics.rnote');
  expect(before).toBeGreaterThan(0);

  await draw(page, 1);
  await draw(page, 2);
  await expect.poll(() => noteSize(page, 'Physics.rnote'), { timeout: 15_000 }).toBeGreaterThan(before);
  await expect(id(page, 'unsaved-dot')).toHaveCount(0);

  await page.reload();
  await expect(id(page, 'doc-title')).toContainText('Physics', { timeout: 15_000 });
  await expect(id(page, 'recovery-offer')).toHaveCount(0);
  expect(problems).toEqual([]);
});

test('closing asks only for notes without a place, and cancelling keeps them', async ({ context }) => {
  const { page } = await start(context);
  await draw(page);
  await id(page, 'new-tab').click();
  await expect(id(page, 'tab-view')).toHaveCount(2);
  await expect(id(page, 'undo')).toBeDisabled();

  await id(page, 'tabbar').getByRole('tab').first().click();
  await expect(id(page, 'undo')).toBeEnabled();
  const close = page.locator('[data-testid^="tab-close-"]').first();
  await close.click();
  await id(page, 'confirm-cancel').click();
  await expect(id(page, 'tab-view')).toHaveCount(2);
  await close.click();
  await id(page, 'confirm-discard').click();
  await expect(id(page, 'tab-view')).toHaveCount(1);
  await expect(id(page, 'undo')).toBeDisabled();
});

test('a note can not be edited in two windows at once', async ({ context }) => {
  const first = await start(context);
  await draw(first.page);
  await saveInNotebook(first.page, 'Shared');
  const second = await start(context);
  await second.page.evaluate(() => sessionStorage.clear());
  if (!(await id(second.page, 'sidebar').isVisible())) await id(second.page, 'sidebar-toggle').click();
  await second.page.getByText('Shared', { exact: false }).first().click();
  await expect(second.page.getByText('already open in another window')).toBeVisible();
  await expect(id(second.page, 'doc-title')).not.toContainText('Shared');
});

test('unsaved work is offered after a crash, does not block drawing, and can be restored', async ({ context }) => {
  const first = await start(context);
  await draw(first.page);
  await first.page.waitForTimeout(3500);
  await first.page.close();

  const { page, problems } = await start(context);
  await expect(id(page, 'recovery-offer')).toBeVisible({ timeout: 10_000 });
  await draw(page, 3);
  await id(page, 'recovery-restore').click();
  await expect(id(page, 'recovery-offer')).toHaveCount(0);
  await expect(id(page, 'tab-view')).toHaveCount(2);
  await expect(id(page, 'unsaved-dot')).toBeVisible();
  expect(problems).toEqual([]);
});

test('a file changed elsewhere is never overwritten without a decision', async ({ context }) => {
  const { page } = await start(context);
  await draw(page);
  await saveInNotebook(page, 'Lab');
  await page.evaluate(async () => {
    const walk = async (dir: FileSystemDirectoryHandle): Promise<void> => {
      for await (const [name, handle] of dir as unknown as AsyncIterable<[string, FileSystemHandle]>) {
        if (handle.kind === 'directory') await walk(handle as FileSystemDirectoryHandle);
        else if (name === 'Lab.rnote') {
          const out = await (handle as FileSystemFileHandle).createWritable();
          await out.write('from elsewhere');
          await out.close();
        }
      }
    };
    await walk(await navigator.storage.getDirectory());
  });
  await draw(page, 1);
  await expect(page.locator('[data-dialog="conflict-dialog"]')).toBeVisible({ timeout: 15_000 });
  expect(await noteSize(page, 'Lab.rnote')).toBe('from elsewhere'.length);
  await id(page, 'conflict-copy').click();
  await expect(id(page, 'doc-title')).toContainText('Lab (copy)');
  expect(await noteSize(page, 'Lab.rnote')).toBe('from elsewhere'.length);
  expect(await noteSize(page, 'Lab (copy).rnote')).toBeGreaterThan(100);
});

test('renaming a note keeps it a note, and the open tab follows', async ({ context }) => {
  const { page } = await start(context);
  await draw(page);
  await saveInNotebook(page, 'Before');
  if (!(await id(page, 'sidebar').isVisible())) await id(page, 'sidebar-toggle').click();
  await id(page, 'entry-menu-Before.rnote').click();
  await id(page, 'entry-rename-Before.rnote').click();
  await expect(id(page, 'rename-input')).toBeFocused();
  // Typed over the selection, as a user would
  await page.keyboard.type('After');
  await page.keyboard.press('Enter');
  await expect(id(page, 'rename-input')).toHaveCount(0);
  await expect(id(page, 'doc-title')).toContainText('After');
  const before = await noteSize(page, 'After.rnote');
  expect(before).toBeGreaterThan(0);
  if (await id(page, 'sidebar-close').isVisible()) await id(page, 'sidebar-close').click();
  await expect(page.locator('.shade')).toHaveCount(0);
  await draw(page, 2);
  await expect.poll(() => noteSize(page, 'After.rnote'), { timeout: 15_000 }).toBeGreaterThan(before);
  expect(await noteSize(page, 'Before.rnote')).toBe(0);
});
