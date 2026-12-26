// The error type the workspace storage throws.
//
// Every call in this layer rejects with a WorkspaceError, whose `code` tells
// the interface what kind of problem it is and whose `message` is already a
// sentence a person can read. The interface should show the message and can
// use the code to offer the right action (ask for permission again, reload,
// save under another name, ...).

export type WorkspaceErrorCode =
  /** A name was empty or contained characters that can not be stored. */
  | 'invalid-name'
  /** A name is reserved by the file system, for example on Windows. */
  | 'reserved-name'
  /** Another entry already has this name, ignoring upper and lower case. */
  | 'name-taken'
  /** The browser has no private storage or file system access here. */
  | 'unsupported'
  /** The browser refused the operation for lack of permission. */
  | 'permission-denied'
  /** The user dismissed a picker or a dialog. */
  | 'cancelled'
  /** The workspace's folder on the computer needs its permission requested again. */
  | 'needs-permission'
  /** The workspace does not exist any more. */
  | 'workspace-not-found'
  /** The folder does not exist any more. */
  | 'folder-not-found'
  /** The file does not exist any more. */
  | 'file-not-found'
  /** A move can not be done, for example a folder moved into itself. */
  | 'invalid-move'
  /** A name is used by the other kind of entry, a folder where a note should go. */
  | 'conflict'
  /** Someone else changed the file after it was read. */
  | 'modified'
  /** The disk or the browser's storage is full. */
  | 'no-space'
  /** The file is bigger than the largest note the app opens. */
  | 'too-big'
  /** The stored data is damaged or has an unexpected shape. */
  | 'corrupt'
  /** An operation was refused, for example writing into the trash. */
  | 'read-only'
  /** A workspace still holds notes, files or folders where the action needs it empty. */
  | 'not-empty'
  /** Anything without a more precise code. */
  | 'unknown';

export class WorkspaceError extends Error {
  readonly code: WorkspaceErrorCode;
  /** The entry the error is about, when there is one. */
  readonly entryName: string | undefined;

  constructor(code: WorkspaceErrorCode, message: string, entryName?: string) {
    super(message);
    this.name = 'WorkspaceError';
    this.code = code;
    this.entryName = entryName;
  }
}

/** Builds a WorkspaceError; `entryName` is the name the operation was about. */
export function wsError(code: WorkspaceErrorCode, message: string, entryName?: string): WorkspaceError {
  return new WorkspaceError(code, message, entryName);
}

export function isWorkspaceError(error: unknown, code?: WorkspaceErrorCode): error is WorkspaceError {
  return error instanceof WorkspaceError && (code === undefined || error.code === code);
}

/** True for a user closing a picker or dialog on purpose. */
export function isCancelled(error: unknown): boolean {
  return (
    (error instanceof DOMException || (typeof error === 'object' && error !== null && (error as { name?: unknown }).name === 'AbortError')) &&
    errorName(error) === 'AbortError'
  );
}

function errorName(error: unknown): string {
  if (typeof error === 'object' && error !== null && 'name' in error) return String((error as { name?: unknown }).name ?? '');
  return '';
}

function errorMessage(error: unknown): string {
  if (error instanceof Error) return error.message;
  if (typeof error === 'string') return error;
  return '';
}

/**
 * Turns what a browser throws into a typed error. `whileDoing` finishes the
 * sentence "Could not ...", for example "save the note"; `subject` is the
 * entry's name, quoted in the message when there is one.
 */
export function translate(error: unknown, whileDoing: string, subject?: string): WorkspaceError {
  if (error instanceof WorkspaceError) return error;
  // Errors the tree raised on purpose already carry a code and a message.
  if (typeof error === 'object' && error !== null && 'code' in error && typeof (error as { code?: unknown }).code === 'string') {
    const tagged = error as { code: WorkspaceErrorCode; message?: string };
    return wsError(tagged.code, tagged.message ?? 'Something went wrong.');
  }
  const name = errorName(error);
  const detail = errorMessage(error);
  const suffix = subject === undefined ? '' : ` "${subject}"`;
  const text = (what: string) => `Could not ${whileDoing}${suffix}: ${what}.`;
  switch (name) {
    case 'AbortError':
      return wsError('cancelled', 'Cancelled.', subject);
    case 'NotAllowedError':
    case 'SecurityError':
      return wsError('permission-denied', text(detail ? `the browser did not allow it (${detail})` : 'the browser did not allow it'), subject);
    case 'NotFoundError':
      return wsError('file-not-found', text('it no longer exists'), subject);
    case 'TypeMismatchError':
      return wsError('name-taken', text('the name is used by the other kind of entry (a folder or a file)'), subject);
    case 'InvalidModificationError':
      return wsError('invalid-move', text('a folder can not hold itself'), subject);
    case 'NoModificationAllowedError':
      return wsError('read-only', text('it is locked by another program'), subject);
    case 'QuotaExceededError':
    case 'StorageQuotaExceededError':
    case 'NS_ERROR_DOM_QUOTA_REACHED':
      return wsError('no-space', text('the storage is full'), subject);
    default:
      return wsError('unknown', text(detail || name || 'an unexpected error'), subject);
  }
}
