package art.inkfalls.tingpu;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

/** Read-only single-file provider for handing a verified update APK to the system installer. */
public final class UpdateProvider extends ContentProvider {
    static final String AUTHORITY = "art.inkfalls.tingpu.update";
    static final String APK_PATH = "/apk";
    static final Uri APK_URI = Uri.parse("content://" + AUTHORITY + APK_PATH);

    static File updateDir(Context context) {
        return new File(context.getCacheDir(), "updates");
    }

    static File apkFile(Context context) {
        return new File(updateDir(context), "Tingpu-update.apk");
    }

    static File partFile(Context context) {
        return new File(updateDir(context), "Tingpu-update.apk.part");
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) {
        return uri != null && APK_PATH.equals(uri.getPath())
            ? "application/vnd.android.package-archive" : null;
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        if (uri == null || !APK_PATH.equals(uri.getPath()) || getContext() == null) return null;
        File file = apkFile(getContext());
        String[] cols = projection != null
            ? projection
            : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = file.getName();
            else if (OpenableColumns.SIZE.equals(cols[i])) row[i] = file.isFile() ? file.length() : 0L;
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (uri == null || !APK_PATH.equals(uri.getPath()) || !"r".equals(mode) || getContext() == null) {
            throw new FileNotFoundException("Invalid update URI or mode");
        }
        File file = apkFile(getContext());
        if (!file.isFile()) throw new FileNotFoundException("Update APK does not exist");
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { throw new UnsupportedOperationException(); }
}
