package com.rnote.android.workspace;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * A documents provider for the device tests, speaking the DocumentsContract protocol the way a
 * provider does: document and children queries with the document columns, and the
 * android:createDocument, android:renameDocument and android:deleteDocument calls that
 * DocumentsContract sends. It is a plain ContentProvider rather than a DocumentsProvider because
 * the platform only lets an app holding the system's MANAGE_DOCUMENTS query a real
 * DocumentsProvider, and a test has no folder picker to get that permission from. The files live
 * under the test app's filesDir/provider, so the test can inspect them.
 *
 * Written in Java: the test APK's own process has no Kotlin runtime.
 *
 * Document ids are paths relative to that folder; the root has id "root".
 */
public class TestDocumentsProvider extends ContentProvider {
    public static final String AUTHORITY = "com.rnote.android.workspace.test.documents";
    public static final String ROOT_ID = "root";

    /**
     * A document whose name starts with "flaky" reads back one byte short, as a provider that lost
     * a byte of the transfer would. The provider runs in the test APK's own process, so the test
     * can not set a static in it; the file name is the signal.
     */
    private static final String FLAKY_PREFIX = "flaky";

    private File root;

    private static final String[] COLUMNS = {
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_SIZE,
            Document.COLUMN_FLAGS,
    };

    @Override
    public boolean onCreate() {
        root = new File(getContext().getFilesDir(), "provider");
        root.mkdirs();
        return true;
    }

    private File fileOf(String documentId) {
        return ROOT_ID.equals(documentId) ? root : new File(root, documentId);
    }

    private String idOf(File file) {
        String relative = file.getAbsolutePath().substring(root.getAbsolutePath().length());
        while (relative.startsWith("/")) relative = relative.substring(1);
        return relative.isEmpty() ? ROOT_ID : relative;
    }

    private String documentIdOf(Uri uri) {
        String id = DocumentsContract.getDocumentId(uri);
        return id.startsWith("root/") ? id.substring("root/".length()) : id;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        String[] columns = projection != null ? projection : COLUMNS;
        MatrixCursor cursor = new MatrixCursor(columns);
        String path = uri.getPath() == null ? "" : uri.getPath();
        if (path.endsWith("/children")) {
            File parent = fileOf(documentIdOf(uri));
            File[] children = parent.listFiles();
            if (children != null) {
                java.util.Arrays.sort(children, (a, b) -> a.getName().compareTo(b.getName()));
                for (File child : children) addRow(cursor, child);
            }
            return cursor;
        }
        File file = fileOf(documentIdOf(uri));
        if (documentIdOf(uri).equals(ROOT_ID) || file.exists()) addRow(cursor, file);
        return cursor;
    }

    private void addRow(MatrixCursor cursor, File file) {
        String id = idOf(file);
        cursor.newRow()
                .add(Document.COLUMN_DOCUMENT_ID, id)
                .add(Document.COLUMN_DISPLAY_NAME, id.equals(ROOT_ID) ? "Test folder" : file.getName())
                .add(Document.COLUMN_MIME_TYPE, file.isDirectory() ? Document.MIME_TYPE_DIR : "application/octet-stream")
                .add(Document.COLUMN_LAST_MODIFIED, file.lastModified())
                .add(Document.COLUMN_SIZE, file.isDirectory() ? null : file.length())
                .add(Document.COLUMN_FLAGS,
                        Document.FLAG_SUPPORTS_RENAME
                        | Document.FLAG_SUPPORTS_DELETE
                        | Document.FLAG_SUPPORTS_MOVE
                        | (file.isDirectory() ? Document.FLAG_DIR_SUPPORTS_CREATE : 0));
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        switch (method) {
            case "android:createDocument":
                return createDocument(extras);
            case "android:renameDocument":
                return renameDocument(extras);
            case "android:deleteDocument":
                return deleteDocument(extras);
            case "android:isChildDocument":
                return isChildDocument(extras);
            case "android:moveDocument":
                return moveDocument(extras);
            default:
                return null;
        }
    }

    private Bundle createDocument(Bundle extras) {
        Uri parentUri = extras.getParcelable("uri");
        String mime = extras.getString(Document.COLUMN_MIME_TYPE);
        String name = extras.getString(Document.COLUMN_DISPLAY_NAME);
        File parent = fileOf(documentIdOf(parentUri));
        File target = new File(parent, name);
        if (target.exists()) throw new IllegalStateException("already there: " + name);
        try {
            if (Document.MIME_TYPE_DIR.equals(mime)) {
                if (!target.mkdirs()) throw new IllegalStateException("could not create " + name);
            } else if (!target.createNewFile()) {
                throw new IllegalStateException("could not create " + name);
            }
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        Bundle out = new Bundle();
        out.putParcelable("uri", DocumentsContract.buildDocumentUri(AUTHORITY, idOf(target)));
        return out;
    }

    private Bundle renameDocument(Bundle extras) {
        Uri uri = extras.getParcelable("uri");
        String name = extras.getString(Document.COLUMN_DISPLAY_NAME);
        File source = fileOf(documentIdOf(uri));
        // A provider that answers a rename with another name than asked: a name starting with
        // "weird" comes back as "give-<name>", as some providers do. SafDir must put the old name
        // back and let the caller copy under the name asked for.
        if (name != null && name.startsWith("weird")) name = "give-" + name;
        File target = new File(source.getParentFile(), name);
        if (target.exists()) throw new IllegalStateException("already there: " + name);
        if (!source.renameTo(target)) throw new IllegalStateException("could not rename");
        Bundle out = new Bundle();
        out.putParcelable("uri", DocumentsContract.buildDocumentUri(AUTHORITY, idOf(target)));
        return out;
    }

    /**
     * DocumentsContract.isChildDocument: caller sends the parent document's uri and the child's in
     * "childDocumentUri". The ids are paths relative to the root, so one lies inside another when
     * its path starts with the other's path plus "/".
     */
    private Bundle isChildDocument(Bundle extras) {
        Uri parent = extras.getParcelable("uri");
        Uri child = extras.getParcelable("childDocumentUri");
        boolean result = false;
        if (parent != null && child != null) {
            File parentFile = fileOf(documentIdOf(parent));
            File childFile = fileOf(documentIdOf(child));
            try {
                String p = parentFile.getCanonicalPath();
                String c = childFile.getCanonicalPath();
                result = c.equals(p) || c.startsWith(p + File.separator);
            } catch (java.io.IOException ignored) {
            }
        }
        Bundle out = new Bundle();
        out.putBoolean("result", result);
        return out;
    }

    /** DocumentsContract.moveDocument: moves the document (a folder with its children) under another parent. */
    private Bundle moveDocument(Bundle extras) {
        Uri sourceUri = extras.getParcelable("uri");
        Uri parentUri = extras.getParcelable("parentUri");
        if (sourceUri == null || parentUri == null) {
            throw new IllegalStateException("moveDocument extras: keys=" + extras.keySet()
                    + " uri=" + sourceUri + " parentUri=" + parentUri);
        }
        File source = fileOf(documentIdOf(sourceUri));
        File targetParent = fileOf(documentIdOf(parentUri));
        File target = new File(targetParent, source.getName());
        if (target.exists()) throw new IllegalStateException("already there: " + target.getName());
        if (!source.renameTo(target)) throw new IllegalStateException("could not move " + source.getName());
        Bundle out = new Bundle();
        out.putParcelable("uri", DocumentsContract.buildDocumentUri(AUTHORITY, idOf(target)));
        return out;
    }

    private Bundle deleteDocument(Bundle extras) {
        Uri uri = extras.getParcelable("uri");
        File file = fileOf(documentIdOf(uri));
        if (!deleteRecursively(file)) throw new IllegalStateException("could not delete");
        return new Bundle();
    }

    private static boolean deleteRecursively(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteRecursively(child);
        }
        return file.delete();
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File file = fileOf(documentIdOf(uri));
        if (!file.isFile()) throw new FileNotFoundException(uri.toString());
        if (file.getName().startsWith(FLAKY_PREFIX) && mode.equals("r")) {
            // A read of a flaky document returns its content one byte short.
            try {
                byte[] bytes = readAll(file);
                ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
                Thread thread = new Thread(() -> {
                    try (ParcelFileDescriptor.AutoCloseOutputStream out =
                                 new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
                        if (bytes.length > 0) out.write(bytes, 0, bytes.length - 1);
                    } catch (Exception ignored) {
                    }
                });
                thread.start();
                return pipe[0];
            } catch (Exception e) {
                throw new FileNotFoundException(e.toString());
            }
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode));
    }

    private static byte[] readAll(File file) throws java.io.IOException {
        java.io.FileInputStream in = new java.io.FileInputStream(file);
        try {
            byte[] bytes = new byte[(int) file.length()];
            int read = 0;
            while (read < bytes.length) {
                int n = in.read(bytes, read, bytes.length - read);
                if (n < 0) break;
                read += n;
            }
            return bytes;
        } finally {
            in.close();
        }
    }

    @Override
    public String getType(Uri uri) {
        return "application/octet-stream";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
