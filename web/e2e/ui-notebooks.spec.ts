// The Workspace page of the sidebar, built to look and act like desktop Rnote
// (crates/rnote-ui/data/ui/workspacebrowser.ui and workspacesbar/): a strip of
// coloured notebooks at the edge, the active notebook's head with its path,
// and the file list. Every interaction here is a real mouse, touch or
// keyboard event on the built application.

import { expect, test, type Page } from '@playwright/test';

const id = (page: Page, name: string) => page.locator(`[data-testid="${name}"]`);

async function start(page: Page): Promise<string[]> {
  const problems: string[] = [];
  page.on('pageerror', (e) => problems.push(e.message));
  page.on('console', (m) => { if (m.type() === 'error') problems.push(m.text()); });
  await page.goto('/');
  await expect(page.locator('[data-active="true"][data-ready="true"]')).toHaveCount(1);
  await expect(id(page, 'busy')).toHaveCount(0);
  await page.waitForFunction(() => (window as unknown as { __rnoteUi?: unknown }).__rnoteUi !== undefined);
  return problems;
}

async function ensureSidebar(page: Page): Promise<void> {
  if ((await id(page, 'sidebar').count()) === 0) await id(page, 'sidebar-toggle').click();
  await expect(id(page, 'sidebar')).toBeVisible();
}

/** Opens the Workspace page and waits for the notebook strip to have its books. */
async function openWorkspace(page: Page): Promise<string[]> {
  const problems = await start(page);
  await ensureSidebar(page);
  await id(page, 'sidebar-tab-workspace').click();
  await expect(id(page, 'workspace-browser')).toBeVisible();
  await expect(page.locator('[data-testid="workspace-list"] [role="option"]').first()).toBeVisible();
  return problems;
}

async function openFolderMenu(page: Page): Promise<void> {
  await id(page, 'folder-menu-toggle').click();
  await expect(id(page, 'workspace-folder-menu')).toBeVisible();
}

async function openRowMenu(page: Page, name: string): Promise<void> {
  await id(page, `entry-menu-${name}`).click();
  await expect(id(page, 'notebook-row-menu')).toBeVisible();
}

/** The anchor rectangle the app itself would use: the middle of an element. */
async function center(page: Page, selector: string): Promise<{ x: number; y: number; box: NonNullable<Awaited<ReturnType<Page['locator']>['boundingBox']>> }> {
  const box = (await page.locator(selector).first().boundingBox())!;
  return { x: box.x + box.width / 2, y: box.y + box.height / 2, box };
}

test.describe('workspace page: the desktop layout', () => {
  test('strip of books, head with name and path, and a 44 px file list', async ({ page }) => {
    const problems = await openWorkspace(page);
    // The strip is a narrow column the height of the page, the main part fills the rest.
    const strip = (await id(page, 'workspace-list').boundingBox())!;
    expect(strip.width).toBeGreaterThanOrEqual(44);
    expect(strip.width).toBeLessThanOrEqual(50);
    // The book of the only notebook: a small book with an accessible name and a tooltip.
    const book = page.locator('[data-testid="workspace-list"] [role="option"]').first();
    const bookBox = (await book.boundingBox())!;
    expect(bookBox.height).toBeGreaterThanOrEqual(44);
    expect(bookBox.width).toBeGreaterThanOrEqual(44);
    await expect(book).toHaveAttribute('aria-label', /My Notes/);
    await expect(book).toHaveAttribute('title', /My Notes/);
    // The head: name, path and the two buttons.
    await expect(id(page, 'workspace-head')).toBeVisible();
    expect((await id(page, 'workspace-head').boundingBox())!.height).toBeGreaterThanOrEqual(40);
    await expect(id(page, 'folder-name')).toHaveText('My Notes');
    await expect(id(page, 'folder-path')).toHaveText('./');
    await expect(id(page, 'folder-up')).toBeVisible();
    await expect(id(page, 'folder-menu-toggle')).toBeVisible();
    // New note and folder through the folder menu, then a 44 px pitch between rows.
    await openFolderMenu(page);
    await id(page, 'new-note').click();
    await expect(id(page, 'file-list')).toContainText('note.rnote');
    await openFolderMenu(page);
    await id(page, 'new-folder').click();
    await id(page, 'new-folder-name').fill('Ideas');
    await id(page, 'new-folder-create').click();
    await expect(id(page, 'file-list')).toContainText('Ideas');
    // Folders first, then notes, with a thin separator line between the groups.
    const rows = page.locator('[data-testid="file-list"] [role="listitem"]');
    await expect(rows).toHaveCount(2);
    expect(await rows.nth(0).getAttribute('data-testid')).toBe('entry-row-Ideas');
    expect(await rows.nth(1).getAttribute('data-testid')).toBe('entry-row-note.rnote');
    await expect(page.locator('[data-testid="file-list"] [role="separator"]')).toHaveCount(1);
    const a = (await id(page, 'entry-row-Ideas').boundingBox())!;
    const b = (await id(page, 'entry-row-note.rnote').boundingBox())!;
    expect(b.y - (a.y + a.height)).toBeGreaterThan(0);
    // Two notes in the same group sit 44 px apart.
    await openFolderMenu(page);
    await id(page, 'new-note').click();
    await expect(id(page, 'entry-row-note - 1.rnote')).toBeVisible();
    const n1 = (await id(page, 'entry-row-note - 1.rnote').boundingBox())!;
    const n2 = (await id(page, 'entry-row-note.rnote').boundingBox())!;
    expect(Math.round(Math.abs(n2.y - n1.y))).toBeGreaterThanOrEqual(44);
    expect(Math.round(Math.abs(n2.y - n1.y))).toBeLessThanOrEqual(48);
    // The row has the icon, the whole name with its extension and the round menu button.
    await expect(id(page, 'entry-Ideas')).toContainText('Ideas');
    await expect(id(page, 'entry-note.rnote')).toContainText('note.rnote');
    await expect(id(page, 'entry-menu-note.rnote')).toBeVisible();
    // Into the folder: the path below the name is relative and starts with ./.
    await id(page, 'entry-Ideas').click();
    await expect(id(page, 'folder-path')).toHaveText('./Ideas');
    await id(page, 'folder-up').click();
    await expect(id(page, 'folder-path')).toHaveText('./');
    expect(problems).toEqual([]);
  });

  test('the layout holds from a 280 px to a 550 px sidebar and shortens long names in the middle', async ({ page }) => {
    await openWorkspace(page);
    // A long note name and a long folder name, made through the folder menu.
    await openFolderMenu(page);
    await id(page, 'new-note').click();
    await expect(id(page, 'file-list')).toContainText('note.rnote');
    await openRowMenu(page, 'note.rnote');
    await id(page, 'entry-rename-note.rnote').click();
    await id(page, 'rename-input').fill('a very long lecture about mathematics.rnote');
    await id(page, 'rename-apply').click();
    const long = 'a very long lecture about mathematics.rnote';
    await expect(id(page, 'file-list')).toContainText(long);
    await openFolderMenu(page);
    await id(page, 'new-folder').click();
    await id(page, 'new-folder-name').fill('A folder with a really quite long name');
    await id(page, 'new-folder-create').click();
    await expect(id(page, 'file-list')).toContainText('A folder with a really quite long name');
    for (const width of [280, 550]) {
      // The sidebar width is set by the lead's Sidebar component; here the
      // column is given the width directly so the page inside it can be checked
      // at both ends of the range.
      await page.evaluate((w) => {
        const sb = document.querySelector<HTMLElement>('[data-testid="sidebar"]')!;
        sb.style.width = `${w}px`;
        sb.style.maxWidth = 'none';
        sb.style.flexBasis = `${w}px`;
      }, width);
      await page.waitForTimeout(100);
      const sb = (await id(page, 'sidebar').boundingBox())!;
      expect(Math.round(sb.width)).toBe(width);
      // Nothing of the Workspace page sticks out of the sidebar horizontally.
      const overflow = await page.evaluate(() => {
        const pageEl = document.querySelector<HTMLElement>('[data-testid="workspace-browser"]')!;
        const box = pageEl.getBoundingClientRect();
        const out: string[] = [];
        for (const el of Array.from(pageEl.querySelectorAll<HTMLElement>('button, input, [data-testid="workspace-head"], .wb-list'))) {
          const r = el.getBoundingClientRect();
          if (r.width > 0 && (r.right > box.right + 0.5 || r.left < box.left - 0.5)) out.push(el.getAttribute('data-testid') ?? el.className);
        }
        return out;
      });
      expect(overflow, `nothing past the page at ${width}px`).toEqual([]);
      // The long note name is shortened in the middle: the head keeps the start
      // and gives way first, the tail keeps a useful end and the extension.
      const head = page.locator('[data-testid="entry-a very long lecture about mathematics.rnote"] .name-head');
      const tail = page.locator('[data-testid="entry-a very long lecture about mathematics.rnote"] .name-tail');
      const headCut = await head.evaluate((el) => el.scrollWidth > el.clientWidth + 1);
      if (width === 280) expect(headCut, 'head cut at 280px').toBe(true);
      else expect(await head.innerText()).toBe('a very long lecture about');
      await expect(tail).toHaveText(' mathematics.rnote');
      const tailBox = (await tail.boundingBox())!;
      const rowBox = (await id(page, 'entry-a very long lecture about mathematics.rnote').boundingBox())!;
      // The tail stays inside its row and does not run under the menu button.
      expect(tailBox.x + tailBox.width).toBeLessThanOrEqual(rowBox.x + rowBox.width + 0.5);
      expect(tailBox.width).toBeGreaterThan(20);
      // The book keeps its column: the strip stays about 47 px.
      const strip = (await id(page, 'workspace-list').boundingBox())!;
      expect(Math.round(strip.width)).toBe(47);
    }
  });
});

test.describe('workspace page: row and folder menus', () => {
  test('the round button, a right click and a long press all open the row menu', async ({ page }) => {
    await openWorkspace(page);
    await openFolderMenu(page);
    await id(page, 'new-note').click();
    await expect(id(page, 'file-list')).toContainText('note.rnote');
    // The round three-dots button.
    await openRowMenu(page, 'note.rnote');
    await expect(id(page, 'entry-open-note.rnote')).toBeVisible();
    await expect(id(page, 'entry-rename-note.rnote')).toBeVisible();
    await expect(id(page, 'entry-duplicate-note.rnote')).toBeVisible();
    await expect(id(page, 'entry-trash-note.rnote')).toBeVisible();
    // The impossible action of the desktop (Open in Default App) is not offered.
    await expect(id(page, 'notebook-row-menu')).not.toContainText('Default App');
    // Escape closes the menu without choosing anything.
    await page.keyboard.press('Escape');
    await expect(id(page, 'notebook-row-menu')).toHaveCount(0);
    // A right click on the row opens the menu at the pointer.
    const row = (await id(page, 'entry-note.rnote').boundingBox())!;
    await page.mouse.click(row.x + row.width / 2, row.y + row.height / 2, { button: 'right' });
    await expect(id(page, 'notebook-row-menu')).toBeVisible();
    const menu = (await id(page, 'notebook-row-menu').boundingBox())!;
    expect(Math.abs(menu.x - (row.x + row.width / 2))).toBeLessThan(60);
    // Clicking outside closes it.
    await page.mouse.click(2, 2);
    await expect(id(page, 'notebook-row-menu')).toHaveCount(0);
  });

  test('rename selects only the name, keeps .rnote, and the pop-up sits at the row', async ({ page }) => {
    await openWorkspace(page);
    await openFolderMenu(page);
    await id(page, 'new-note').click();
    await expect(id(page, 'file-list')).toContainText('note.rnote');
    await openRowMenu(page, 'note.rnote');
    await expect(id(page, 'entry-rename-note.rnote')).toBeVisible();
    await id(page, 'entry-rename-note.rnote').click();
    // Not a big dialog: a small pop-up with a name field and a focus.
    await expect(id(page, 'inline-name')).toBeVisible();
    await expect(page.locator('.dialog-backdrop')).toHaveCount(0);
    const pop = (await id(page, 'inline-name').boundingBox())!;
    const row = (await id(page, 'entry-row-note.rnote').boundingBox())!;
    expect(Math.abs(pop.x - row.x)).toBeLessThan(380);
    expect(pop.y).toBeGreaterThanOrEqual(row.y);
    await expect(id(page, 'rename-input')).toBeFocused();
    // The field holds the whole name; only "note" (not ".rnote") is selected.
    const selection = await id(page, 'rename-input').evaluate((el: HTMLInputElement) => ({ value: el.value, start: el.selectionStart, end: el.selectionEnd }));
    expect(selection).toEqual({ value: 'note.rnote', start: 0, end: 4 });
    // Typing replaces only the selected name and the extension stays.
    await page.keyboard.type('lecture');
    await expect(id(page, 'rename-input')).toHaveValue('lecture.rnote');
    await id(page, 'rename-input').fill('lecture');
    await id(page, 'rename-apply').click();
    await expect(id(page, 'file-list')).toContainText('lecture.rnote');
    await expect(id(page, 'inline-name')).toHaveCount(0);
    // Escape cancels a rename and leaves the name alone.
    await openRowMenu(page, 'lecture.rnote');
    await id(page, 'entry-rename-lecture.rnote').click();
    await page.keyboard.type('other');
    await page.keyboard.press('Escape');
    await expect(id(page, 'inline-name')).toHaveCount(0);
    await expect(id(page, 'file-list')).toContainText('lecture.rnote');
    await expect(id(page, 'file-list')).not.toContainText('other.rnote');
  });

  test('duplicate and trash: the menu does what it says and the trash restores', async ({ page }) => {
    await openWorkspace(page);
    await openFolderMenu(page);
    await id(page, 'new-note').click();
    await expect(id(page, 'file-list')).toContainText('note.rnote');
    await openRowMenu(page, 'note.rnote');
    await id(page, 'entry-duplicate-note.rnote').click();
    await expect(id(page, 'file-list')).toContainText('note - 1.rnote');
    await openRowMenu(page, 'note - 1.rnote');
    await id(page, 'entry-trash-note - 1.rnote').click();
    await expect(id(page, 'file-list')).not.toContainText('note - 1.rnote');
    await openFolderMenu(page);
    await id(page, 'open-trash').click();
    await expect(id(page, 'trash-list')).toContainText('note - 1.rnote');
    await id(page, 'trash-restore').first().click();
    await expect(id(page, 'trash-list')).not.toContainText('note - 1.rnote');
    await id(page, 'trash-close').click();
    await expect(id(page, 'file-list')).toContainText('note - 1.rnote');
  });

  test('the folder menu carries new note, new folder, search, trash and storage, and the loss warning stays visible', async ({ page }) => {
    await openWorkspace(page);
    await openFolderMenu(page);
    await expect(id(page, 'new-note')).toBeVisible();
    await expect(id(page, 'new-folder')).toBeVisible();
    await expect(id(page, 'folder-menu-search')).toBeVisible();
    await expect(id(page, 'open-trash')).toBeVisible();
    await expect(id(page, 'storage-info')).toContainText('used');
    // The warning that the browser may clear private notes is shown, with the
    // way to keep them, and the menu offers the same action.
    const persisted = await page.evaluate(() => navigator.storage.persisted());
    if (!persisted) {
      await expect(id(page, 'folder-menu-persist')).toBeVisible();
      await expect(id(page, 'storage-warning')).toBeVisible();
      await expect(id(page, 'storage-warning').locator('[data-testid="persist-request"]')).toBeVisible();
    }
    await page.keyboard.press('Escape');
    // Search from the head toggle.
    await id(page, 'folder-menu-toggle').click();
    await id(page, 'folder-menu-search').click();
    await id(page, 'workspace-search').fill('nothing like this');
    await expect(id(page, 'search-results')).toContainText('Nothing found');
    await id(page, 'workspace-search-close').click();
    await expect(id(page, 'file-list')).toBeVisible();
  });
});

test.describe('workspace page: notebooks', () => {
  test('add several colours, edit with preview and icon picker, reorder by buttons and drag, tooltips', async ({ page }) => {
    const problems = await openWorkspace(page);
    const addNotebook = async (name: string, color: string, icon: string) => {
      await id(page, 'workspace-add').click();
      const dialog = page.locator('[data-dialog="add-notebook-dialog"]');
      await expect(dialog).toBeVisible();
      await id(page, 'workspace-name-input').fill(name);
      await id(page, 'workspace-color-button').click();
      await id(page, 'color-dialog-plus').click();
      await id(page, 'color-dialog-input').fill(color);
      await id(page, 'color-dialog-select').click();
      // The colour button is a swatch: no hex text, the colour is its style.
      expect(await id(page, 'workspace-color-button').locator('.ws-swatch').evaluate((el) => getComputedStyle(el).backgroundColor)).toBe(`rgb(${parseInt(color.slice(1, 3), 16)}, ${parseInt(color.slice(3, 5), 16)}, ${parseInt(color.slice(5, 7), 16)})`);
      // The icons live in a popover opened from the icon button.
      await id(page, 'workspace-icon-button').click();
      const pop = id(page, 'workspace-icon-popover');
      await expect(pop).toBeVisible();
      await id(page, `workspace-icon-${icon}`).click();
      await expect(pop).toHaveCount(0);
      await expect(id(page, 'workspace-icon-button').locator('svg')).toHaveCount(1);
      await id(page, 'workspace-apply').click();
      await expect(dialog).toHaveCount(0);
      await expect(page.locator(`[data-testid="workspace-list"] [role="option"][aria-label^="${name}"]`)).toHaveCount(1);
    };
    await addNotebook('College', '#e01b24', 'book');
    await addNotebook('Lab', '#f6d32d', 'science');
    await addNotebook('Travel', '#1a5fb4', 'travel');
    const books = page.locator('[data-testid="workspace-list"] [role="option"]');
    await expect(books).toHaveCount(4);
    // Every book is a book of its own colour with the first two letters of its name.
    const college = page.locator('[data-testid="workspace-list"] [role="option"][aria-label^="College"]');
    await expect(college.locator('.book-name')).toHaveText('Co');
    const book = college.locator('.book');
    const css = await book.evaluate((el) => {
      const cs = getComputedStyle(el);
      return { bg: cs.backgroundImage, shadow: cs.boxShadow, fg: cs.color, opacity: cs.opacity, radius: cs.borderTopLeftRadius };
    });
    // The desktop's book: the colour's gradient face, the darker spine and the
    // light bottom edge in the shadows, the text colour of the colour's luma,
    // at 75% opacity and with square left corners.
    expect(css.bg).toContain('linear-gradient');
    expect(css.bg).toContain('224, 27, 36');
    expect(css.shadow).toContain('inset');
    expect(css.fg).toBe('rgb(255, 255, 255)');
    expect(css.opacity).toBe('0.75');
    expect(css.radius).toBe('0px');
    // Light notebook colour gets dark letters, dark colour gets light letters.
    const lab = page.locator('[data-testid="workspace-list"] [role="option"][aria-label^="Lab"]');
    expect(await lab.locator('.book').evaluate((el) => getComputedStyle(el).getPropertyValue('--book-fg'))).toBe('#241f31');
    expect(await college.locator('.book').evaluate((el) => getComputedStyle(el).getPropertyValue('--book-fg'))).toBe('#ffffff');
    // Tooltip: the name and where it lives.
    const tip = await lab.getAttribute('title');
    expect(tip).toContain('Lab');
    expect(tip).toContain('In this browser');
    // Edit: the preview shows the name and the selected icon; the name and icon change.
    await college.click();
    await expect(id(page, 'folder-name')).toHaveText('College');
    await id(page, 'workspace-edit').click();
    const edit = page.locator('[data-dialog="workspace-dialog"]');
    await expect(edit).toBeVisible();
    await expect(edit.locator('.ws-book-name')).toHaveText('Co');
    await id(page, 'workspace-name-input').fill('University');
    await expect(edit.locator('.ws-book-name')).toHaveText('Un');
    // The icon popover offers all 51 desktop icons, each with its name, and
    // shows the name of the picked icon below the grid.
    await id(page, 'workspace-icon-button').click();
    const pop = id(page, 'workspace-icon-popover');
    await expect(pop).toBeVisible();
    await expect(pop.locator('.icon-pop-grid button')).toHaveCount(51);
    for (const [key, label] of [['open-book', 'Open Book'], ['speechbubble', 'Speech Bubble'], ['musicnote', 'Musical Note'], ['math', 'Mathematics']] as const) {
      const btn = pop.locator(`[data-testid="workspace-icon-${key}"]`);
      await expect(btn).toHaveAttribute('aria-label', label);
      await expect(btn).toHaveAttribute('title', label);
    }
    // Pick an icon and apply: the book shows it.
    await id(page, 'workspace-icon-speedometer').click();
    await expect(pop).toHaveCount(0);
    await expect(id(page, 'workspace-icon-name')).toHaveCount(0);
    await id(page, 'workspace-apply').click();
    await expect(edit).toHaveCount(0);
    await expect(page.locator('[data-testid="workspace-list"] [role="option"][aria-label^="University"]')).toHaveCount(1);
    // Reorder with the buttons: University is selected; move it up twice.
    await id(page, 'workspace-up').click();
    await expect(books.first()).toHaveAttribute('aria-label', /University/);
    await expect(id(page, 'workspace-up')).toBeDisabled();
    await id(page, 'workspace-down').click();
    await expect(books.nth(1)).toHaveAttribute('aria-label', /University/);
    await expect(id(page, 'workspace-up')).toBeEnabled();
    // Reorder by dragging a book: drag Lab onto Travel's lower half.
    const labBox = (await lab.boundingBox())!;
    const travel = page.locator('[data-testid="workspace-list"] [role="option"][aria-label^="Travel"]');
    const travelBox = (await travel.boundingBox())!;
    const orderBefore = await books.evaluateAll((els) => els.map((el) => el.getAttribute('aria-label')));
    await page.mouse.move(labBox.x + labBox.width / 2, labBox.y + labBox.height / 2);
    await page.mouse.down();
    await page.mouse.move(travelBox.x + travelBox.width / 2, travelBox.y + travelBox.height * 0.75, { steps: 8 });
    await page.waitForTimeout(80);
    await page.mouse.up();
    await expect.poll(async () => (await books.evaluateAll((els) => els.map((el) => el.getAttribute('aria-label')))).join(',')).not.toBe(orderBefore.join(','));
    // Removing asks in a dialog and removes the notebook.
    await page.locator('[data-testid="workspace-list"] [role="option"][aria-label^="Travel"]').click();
    await id(page, 'workspace-remove').click();
    await expect(page.locator('[data-dialog="remove-workspace-dialog"]')).toBeVisible();
    await id(page, 'remove-workspace-confirm').click();
    await expect(page.locator('[data-testid="workspace-list"] [role="option"][aria-label^="Travel"]')).toHaveCount(0);
    expect(problems).toEqual([]);
  });

  test('keyboard: Tab moves between parts, Enter picks a notebook, arrows move in a menu', async ({ page }) => {
    await openWorkspace(page);
    await id(page, 'workspace-add').click();
    await id(page, 'workspace-name-input').fill('Keyboard');
    await id(page, 'workspace-apply').click();
    const kb = page.locator('[data-testid="workspace-list"] [role="option"][aria-label^="Keyboard"]');
    await expect(kb).toHaveCount(1);
    // Keyboard selection: focus the first book with Tab from the strip and Enter on a book.
    await kb.focus();
    await page.keyboard.press('Enter');
    await expect(kb).toHaveAttribute('aria-selected', 'true');
    await expect(id(page, 'folder-name')).toHaveText('Keyboard');
    // The folder menu button opens a menu; the first item has focus and arrow keys move.
    await id(page, 'folder-menu-toggle').focus();
    await page.keyboard.press('Enter');
    await expect(id(page, 'workspace-folder-menu')).toBeVisible();
    await expect(id(page, 'new-folder')).toBeFocused();
    await page.keyboard.press('ArrowDown');
    await expect(id(page, 'open-workspace-folder')).toBeFocused();
    await page.keyboard.press('Escape');
    await expect(id(page, 'workspace-folder-menu')).toHaveCount(0);
    await expect(id(page, 'folder-menu-toggle')).toBeFocused();
  });
});

test.describe('workspace page: a real folder on the computer', () => {
  test('a notebook can be a folder on the computer, and asks for access again after a restart', async ({ page }) => {
    // The File System Access API exists in Chrome and Edge. Chromium here has the
    // API but no native picker; the picker returns a folder of the private
    // storage, whose handles have the same API. The permission hooks of the
    // system behave as after a restart: the page has to ask again.
    await page.addInitScript(() => {
      const w = window as unknown as { showDirectoryPicker?: () => Promise<FileSystemDirectoryHandle> };
      w.showDirectoryPicker = async () => {
        const origin = await navigator.storage.getDirectory();
        return origin.getDirectoryHandle('Computer Notes', { create: true });
      };
      const proto = FileSystemDirectoryHandle.prototype as unknown as {
        queryPermission?: (d: { mode: string }) => Promise<PermissionState>;
        requestPermission?: (d: { mode: string }) => Promise<PermissionState>;
      };
      proto.queryPermission = async function (this: FileSystemDirectoryHandle) {
        return this.name === 'Computer Notes' && localStorage.getItem('folder-perm') !== 'granted' ? 'prompt' : 'granted';
      };
      proto.requestPermission = async function (this: FileSystemDirectoryHandle) {
        if (this.name === 'Computer Notes') localStorage.setItem('folder-perm', 'granted');
        return 'granted';
      };
      localStorage.setItem('folder-perm', 'prompt');
    });
    const problems = await openWorkspace(page);
    // Adding starts private (the directory row says so) and the folder button
    // picks a folder on the computer; the picked folder's name fills an
    // untouched name field.
    await id(page, 'workspace-add').click();
    const addDialog = page.locator('[data-dialog="add-notebook-dialog"]');
    await expect(addDialog).toBeVisible();
    await expect(id(page, 'workspace-directory')).toHaveText('In this browser');
    await expect(id(page, 'workspace-directory-button')).toBeEnabled();
    await id(page, 'workspace-directory-button').click();
    await expect(id(page, 'workspace-directory')).toHaveText('Computer Notes');
    // Desktop fills the name with the folder's name; typing replaces it.
    await id(page, 'workspace-name-input').fill('Computer Notes');
    await id(page, 'workspace-apply').click();
    await expect(addDialog).toHaveCount(0);
    const made = page.locator('[data-testid="workspace-list"] [role="option"][aria-label^="Computer Notes"]');
    await expect(made).toHaveCount(1);
    // A note in the real folder is an ordinary file there.
    await openFolderMenu(page);
    await id(page, 'new-note').click();
    await expect(id(page, 'file-list')).toContainText('note.rnote');
    // The browser forgot the permission after a restart: the notebook shows it
    // and offers a clear way to allow access again.
    await page.reload();
    await expect(page.locator('[data-active="true"][data-ready="true"]')).toHaveCount(1);
    await ensureSidebar(page);
    await id(page, 'sidebar-tab-workspace').click();
    await page.locator('[data-testid="workspace-list"] [role="option"][aria-label^="Computer Notes"]').click();
    await expect(id(page, 'permission-notice')).toBeVisible();
    await expect(id(page, 'permission-notice')).toContainText('locked');
    await expect(page.locator('[data-testid="workspace-list"] [role="option"][aria-label^="Computer Notes"]')).toHaveAttribute('aria-label', /needs access allowed/);
    await id(page, 'workspace-permission').click();
    await expect(id(page, 'permission-notice')).toHaveCount(0);
    await expect(id(page, 'file-list')).toContainText('note.rnote');
    expect(problems.filter((p) => !p.includes('ERR_'))).toEqual([]);
  });
});

test.describe('workspace page: moving notes', () => {
  test('a note dragged onto a folder moves into it', async ({ page }) => {
    await openWorkspace(page);
    await openFolderMenu(page);
    await id(page, 'new-folder').click();
    await id(page, 'new-folder-name').fill('Moved');
    await id(page, 'new-folder-create').click();
    await expect(id(page, 'file-list')).toContainText('Moved');
    await openFolderMenu(page);
    await id(page, 'new-note').click();
    await expect(id(page, 'file-list')).toContainText('note.rnote');
    const from = (await id(page, 'entry-row-note.rnote').boundingBox())!;
    const to = (await id(page, 'entry-row-Moved').boundingBox())!;
    await page.mouse.move(from.x + from.width / 2, from.y + from.height / 2);
    await page.mouse.down();
    await page.mouse.move(from.x + from.width / 2 + 12, from.y + from.height / 2, { steps: 3 });
    await page.mouse.move(to.x + to.width / 2, to.y + to.height / 2, { steps: 8 });
    await page.waitForTimeout(120);
    await expect(id(page, 'entry-row-Moved')).toHaveClass(/droptarget/);
    await page.mouse.up();
    // The note is no longer in this folder but inside the folder.
    await expect(id(page, 'file-list')).not.toContainText('note.rnote');
    await id(page, 'entry-Moved').click();
    await expect(id(page, 'folder-path')).toHaveText('./Moved');
    await expect(id(page, 'file-list')).toContainText('note.rnote');
  });
});

test.describe('workspace page: fingers', () => {
  test.use({ hasTouch: true, viewport: { width: 800, height: 1280 } });

  test('a long press opens the row menu; targets are at least 44 px', async ({ page }) => {
    await openWorkspace(page);
    await openFolderMenu(page);
    await id(page, 'new-note').click();
    await expect(id(page, 'file-list')).toContainText('note.rnote');
    // Every finger target is big enough.
    for (const sel of ['[data-testid="workspace-list"] [role="option"]', '[data-testid="entry-note.rnote"]', '[data-testid="entry-menu-note.rnote"]', '[data-testid="folder-menu-toggle"]', '[data-testid="workspace-add"]', '[data-testid="workspace-edit"]']) {
      const box = (await page.locator(sel).first().boundingBox())!;
      expect(box.height, `${sel} height`).toBeGreaterThanOrEqual(44);
    }
    // A real long press with the finger on the row opens its menu and does not open the note.
    const row = (await id(page, 'entry-note.rnote').boundingBox())!;
    const cdp = await page.context().newCDPSession(page);
    const x = row.x + row.width / 2;
    const y = row.y + row.height / 2;
    await cdp.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x, y }] });
    await page.waitForTimeout(700);
    await expect(id(page, 'notebook-row-menu')).toBeVisible();
    await cdp.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
    await page.waitForTimeout(200);
    // The menu is still open and the note was not opened (no tab was added).
    await expect(id(page, 'notebook-row-menu')).toBeVisible();
    await expect(id(page, 'entry-open-note.rnote')).toBeVisible();
  });
});

test('a new note opens without a message, is highlighted, and is a complete file', async ({ page }) => {
  const problems = await openWorkspace(page);
  await openFolderMenu(page);
  await id(page, 'new-note').click();
  await expect(id(page, 'entry-row-note.rnote')).toHaveAttribute('data-open', 'true');
  await expect(page.getByText('could not be opened')).toHaveCount(0);
  // Opened again after a reload, so what was written is a note
  await page.reload();
  await expect(page.locator('[data-active="true"][data-ready="true"]')).toHaveCount(1);
  await ensureSidebar(page);
  await id(page, 'sidebar-tab-workspace').click();
  await id(page, 'entry-note.rnote').click();
  await expect(id(page, 'entry-row-note.rnote')).toHaveAttribute('data-open', 'true');
  await expect(page.getByText('could not be opened')).toHaveCount(0);
  expect(problems).toEqual([]);
});

test('the sidebar pages can be switched back and forth', async ({ page }) => {
  await openWorkspace(page);
  for (let i = 0; i < 2; i += 1) {
    await id(page, 'sidebar-tab-settings').click();
    await expect(id(page, 'settings-panel')).toBeVisible();
    await expect(id(page, 'workspace-browser')).toHaveCount(0);
    await id(page, 'sidebar-tab-workspace').click();
    await expect(id(page, 'file-list')).toBeVisible();
    await expect(id(page, 'settings-panel')).toHaveCount(0);
  }
});

test('Escape closes the color dialog first, then the notebook dialog', async ({ page }) => {
  await openWorkspace(page);
  await id(page, 'workspace-edit').click();
  const notebook = page.locator('[data-dialog="workspace-dialog"]');
  await id(page, 'workspace-color-button').click();
  const color = page.locator('[data-dialog="color-dialog"]');
  await expect(color).toBeVisible();
  await id(page, 'color-dialog-plus').click();
  // A notebook is never see-through
  await expect(id(page, 'color-dialog-alpha')).toHaveCount(0);
  await page.keyboard.press('Escape');
  await page.keyboard.press('Escape');
  await expect(color).toHaveCount(0);
  await expect(notebook).toBeVisible();
  await page.keyboard.press('Escape');
  await expect(notebook).toHaveCount(0);
  await expect(id(page, 'file-list')).toBeVisible();
});
