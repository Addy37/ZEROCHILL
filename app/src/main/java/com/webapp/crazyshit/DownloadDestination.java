package com.webapp.crazyshit;

import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/** Device-local SAF selection. Retain previous grants so older downloads remain accessible. */
final class DownloadDestination {
    private static final String PREFS = "download_destination";
    private static final String KEY = "tree";
    static final int ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    static final int FOLDER_UNAVAILABLE = 4;

    private DownloadDestination() {}

    static String selected(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "");
    }

    static boolean usesService(int sdk, boolean singleStream, String tree) {
        return !tree.isEmpty() || (sdk >= 29 && !singleStream);
    }

    static boolean hasGrant(Context context, String tree) {
        if (tree.isEmpty()) return true;
        try {
            Uri uri = Uri.parse(tree);
            if (!DocumentsContract.isTreeUri(uri)) return false;
            for (UriPermission grant : context.getContentResolver().getPersistedUriPermissions()) {
                if (uri.equals(grant.getUri()) && grant.isReadPermission() && grant.isWritePermission()) return true;
            }
        } catch (RuntimeException ignored) { }
        return false;
    }

    static void select(Context context, Uri uri, int flags) {
        if (uri == null || !DocumentsContract.isTreeUri(uri) || (flags & ACCESS) != ACCESS)
            throw new SecurityException("Folder access was not granted");
        context.getContentResolver().takePersistableUriPermission(uri, ACCESS);
        if (!hasGrant(context, uri.toString())) throw new SecurityException("Folder access was not retained");
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, uri.toString()).apply();
    }

    static void reset(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply();
    }

    static String label(Context context) {
        String tree = selected(context);
        if (tree.isEmpty()) return "Internal storage / Download";
        String label = "Selected folder";
        try {
            Uri uri = Uri.parse(tree);
            String id = DocumentsContract.getTreeDocumentId(uri);
            if ("com.android.externalstorage.documents".equals(uri.getAuthority())) {
                int colon = id.indexOf(':');
                if (colon >= 0) {
                    String volume = id.substring(0, colon);
                    String path = id.substring(colon + 1);
                    label = ("primary".equalsIgnoreCase(volume) ? "Internal storage" : "Storage " + volume)
                            + (path.isEmpty() ? "" : " / " + path);
                }
            }
        } catch (RuntimeException ignored) { }
        return hasGrant(context, tree) ? label : label + " (access required)";
    }

    /** Called by the download worker, never by the settings UI. */
    static Uri writableParent(Context context, String tree) throws IOException {
        return writableParent(context, tree, false);
    }

    private static Uri writableParent(Context context, String tree, boolean verifyListing) throws IOException {
        try {
            if (!hasGrant(context, tree)) throw new IOException("Folder access required");
            Uri uri = Uri.parse(tree);
            Uri parent = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri));
            String[] columns = {DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_FLAGS};
            try (Cursor cursor = context.getContentResolver().query(parent, columns, null, null, null)) {
                if (cursor == null || (verifyListing && (!complete(cursor) || cursor.getCount() != 1))
                        || !cursor.moveToFirst()
                        || !DocumentsContract.Document.MIME_TYPE_DIR.equals(cursor.getString(0))
                        || (cursor.getLong(1) & DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE) == 0)
                    throw new IOException("Folder is not writable");
            }
            return parent;
        } catch (RuntimeException unavailable) {
            throw new IOException("Folder unavailable", unavailable);
        }
    }

    static Uri create(Context context, String tree, String mime, String name) throws IOException {
        try {
            Uri file = DocumentsContract.createDocument(context.getContentResolver(),
                    writableParent(context, tree), mime, name);
            if (file == null) throw new IOException("Could not create download file");
            return file;
        } catch (RuntimeException unavailable) {
            throw new IOException("Folder unavailable", unavailable);
        }
    }

    static boolean deleteIfPresent(Context context, String tree, Uri uri) {
        try {
            if (tree.isEmpty()) {
                if (!mediaStoreDownload(uri)) return false;
                if (context.getContentResolver().delete(uri, null, null) > 0) return true;
            } else {
                if (!matchesTree(context, tree, uri)) return false;
                if (DocumentsContract.deleteDocument(context.getContentResolver(), uri)) return true;
            }
        } catch (SecurityException denied) {
            return false;
        } catch (Exception unavailable) { }
        return definitelyMissing(context, tree, uri);
    }

    private static boolean mediaStoreDownload(Uri uri) {
        if (uri == null || !"content".equals(uri.getScheme()) || !MediaStore.AUTHORITY.equals(uri.getAuthority()))
            return false;
        java.util.List<String> path = uri.getPathSegments();
        return path.size() == 3 && ("external".equals(path.get(0)) || "external_primary".equals(path.get(0)))
                && "downloads".equals(path.get(1)) && android.text.TextUtils.isDigitsOnly(path.get(2));
    }

    private static boolean matchesTree(Context context, String tree, Uri file) {
        if (file == null || tree.isEmpty() || !"content".equals(file.getScheme())
                || !DocumentsContract.isTreeUri(file) || !hasGrant(context, tree)) return false;
        Uri folder = Uri.parse(tree);
        String id = DocumentsContract.getDocumentId(file);
        return !id.equals(DocumentsContract.getTreeDocumentId(folder))
                && file.equals(DocumentsContract.buildDocumentUriUsingTree(folder, id))
                && (!"com.android.externalstorage.documents".equals(file.getAuthority()) || directExternalChild(file, id));
    }

    private static boolean directExternalChild(Uri file, String id) {
        if (!"com.android.externalstorage.documents".equals(file.getAuthority())) return false;
        String parent = DocumentsContract.getTreeDocumentId(file);
        String prefix = parent.endsWith(":") || parent.endsWith("/") ? parent : parent + "/";
        if (!id.startsWith(prefix)) return false;
        String name = id.substring(prefix.length());
        return !name.isEmpty() && !name.equals(".") && !name.equals("..") && name.indexOf('/') < 0;
    }

    /** Worker only. Lack of access, a loading provider or a detached volume is not deletion. */
    static boolean definitelyMissing(Context context, String tree, Uri uri) {
        if (uri == null) return false;
        try {
            if (tree.isEmpty()) {
                if (!Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState())) return false;
                if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
                    File file = new File(uri.getPath());
                    File parent = file.getParentFile();
                    return parent != null && parent.canRead() && Files.notExists(file.toPath());
                }
                if (!mediaStoreDownload(uri)) return false;
                try (Cursor cursor = context.getContentResolver().query(uri,
                        new String[]{MediaStore.MediaColumns._ID}, null, null, null)) {
                    return complete(cursor) && cursor.getCount() == 0;
                }
            }
            if (!matchesTree(context, tree, uri)) return false;
            String id = DocumentsContract.getDocumentId(uri);
            String[] columns = {DocumentsContract.Document.COLUMN_DOCUMENT_ID};
            // ExternalStorageProvider can return a null cursor for a deleted file.
            // A complete listing of the original folder distinguishes it from an outage.
            Cursor result;
            try {
                result = context.getContentResolver().query(uri, columns, null, null, null);
            } catch (IllegalArgumentException unresolvedChild) {
                // FileSystemProvider can fail tree validation before it queries a
                // deleted child. Only a complete listing can establish absence.
                if (!directExternalChild(uri, id)) return false;
                result = null;
            }
            try (Cursor file = result) {
                if (file != null && (!complete(file) || file.getCount() != 0)) return false;
            }
            Uri parent = writableParent(context, tree, true);
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(parent,
                    DocumentsContract.getDocumentId(parent));
            try (Cursor files = context.getContentResolver().query(children, columns, null, null, null)) {
                if (!complete(files)) return false;
                int column = files.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID);
                int visited = 0;
                while (files.moveToNext()) {
                    if (Thread.currentThread().isInterrupted() || files.isNull(column)
                            || id.equals(files.getString(column))) return false;
                    visited++;
                }
                return visited == files.getCount() && complete(files) && hasGrant(context, tree);
            }
        } catch (Exception unavailable) {
            return false;
        }
    }

    static boolean complete(Cursor cursor) {
        if (cursor == null) return false;
        Bundle extras = cursor.getExtras();
        return extras == null || (!extras.getBoolean(DocumentsContract.EXTRA_LOADING)
                && !extras.containsKey(DocumentsContract.EXTRA_ERROR)
                && extras.getInt(android.content.ContentResolver.EXTRA_TOTAL_COUNT, cursor.getCount()) == cursor.getCount());
    }
}
