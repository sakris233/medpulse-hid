package com.bletyper.app.media;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.Locale;

/**
 * Native zero-dependency ContentProvider exposing full-resolution camera photos
 * stored under {@code cacheDir/photos/} via {@code content://com.bletyper.app.photos/<filename>}.
 * Enforces canonical path boundary validation to prevent directory traversal.
 */
public class LocalPhotoProvider extends ContentProvider {
    public static final String AUTHORITY = "com.bletyper.app.photos";
    public static final String PHOTO_SUBDIR = "photos";

    private static final String[] DEFAULT_COLUMNS = new String[] {
            OpenableColumns.DISPLAY_NAME,
            OpenableColumns.SIZE
    };

    public static File getPhotosDir(Context context) {
        if (context == null) {
            throw new IllegalArgumentException("Context must not be null");
        }
        File dir = new File(context.getCacheDir(), PHOTO_SUBDIR);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    public static File createTempPhotoFile(Context context, String prefix, String suffix) throws IOException {
        String safePrefix = (prefix == null || prefix.trim().isEmpty()) ? "photo_" : prefix.trim();
        String safeSuffix = (suffix == null || suffix.trim().isEmpty()) ? ".jpg" : suffix.trim();
        File dir = getPhotosDir(context);
        return File.createTempFile(safePrefix, safeSuffix, dir);
    }

    public static Uri getUriForFile(Context context, File file) throws IOException {
        if (file == null) {
            throw new IllegalArgumentException("File must not be null");
        }
        File root = getPhotosDir(context).getCanonicalFile();
        File canonicalFile = file.getCanonicalFile();
        String rootPrefix = ensureTrailingSeparator(root.getPath());
        String filePath = canonicalFile.getPath();
        if (!filePath.startsWith(rootPrefix)) {
            throw new SecurityException("File is outside shared photos directory: " + filePath);
        }
        String relativePath = filePath.substring(rootPrefix.length()).replace(File.separatorChar, '/');
        Uri.Builder builder = new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY);
        for (String segment : relativePath.split("/")) {
            if (!segment.isEmpty()) {
                builder.appendPath(segment);
            }
        }
        return builder.build();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public void attachInfo(Context context, ProviderInfo info) {
        super.attachInfo(context, info);
        if (info != null) {
            if (info.exported) {
                throw new SecurityException("LocalPhotoProvider must not be exported");
            }
            if (!info.grantUriPermissions) {
                throw new SecurityException("LocalPhotoProvider must grant uri permissions");
            }
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File file = resolveSafeFile(uri);
        String[] cols = (projection != null && projection.length > 0) ? projection : DEFAULT_COLUMNS;
        String[] validCols = new String[cols.length];
        Object[] values = new Object[cols.length];
        int count = 0;
        for (String col : cols) {
            if (OpenableColumns.DISPLAY_NAME.equals(col)) {
                validCols[count] = OpenableColumns.DISPLAY_NAME;
                values[count] = file.getName();
                count++;
            } else if (OpenableColumns.SIZE.equals(col)) {
                validCols[count] = OpenableColumns.SIZE;
                values[count] = file.exists() ? file.length() : 0L;
                count++;
            }
        }
        String[] finalCols = new String[count];
        Object[] finalVals = new Object[count];
        System.arraycopy(validCols, 0, finalCols, 0, count);
        System.arraycopy(values, 0, finalVals, 0, count);

        MatrixCursor cursor = new MatrixCursor(finalCols, 1);
        cursor.addRow(finalVals);
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        File file = resolveSafeFile(uri);
        String lower = file.getName().toLowerCase(Locale.US);
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".webp")) {
            return "image/webp";
        }
        return "image/jpeg";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("No external inserts");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        File file = resolveSafeFile(uri);
        return (file.exists() && file.delete()) ? 1 : 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("No external updates");
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File file = resolveSafeFile(uri);
        String safeMode = (mode == null || mode.trim().isEmpty()) ? "r" : mode.trim();
        int modeBits = ParcelFileDescriptor.parseMode(safeMode);
        if ((modeBits & ParcelFileDescriptor.MODE_WRITE_ONLY) != 0
                || (modeBits & ParcelFileDescriptor.MODE_READ_WRITE) != 0
                || (modeBits & ParcelFileDescriptor.MODE_CREATE) != 0) {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
        }
        return ParcelFileDescriptor.open(file, modeBits);
    }

    private File resolveSafeFile(Uri uri) {
        if (uri == null || !AUTHORITY.equals(uri.getAuthority())) {
            throw new SecurityException("Invalid photo provider URI: " + uri);
        }
        Context context = getContext();
        if (context == null) {
            throw new IllegalStateException("Provider context is null");
        }
        String rawPath = uri.getPath();
        if (rawPath == null || rawPath.isEmpty() || rawPath.indexOf('\0') >= 0) {
            throw new SecurityException("Invalid empty photo path: " + uri);
        }
        String relative = rawPath.startsWith("/") ? rawPath.substring(1) : rawPath;
        if (relative.isEmpty()) {
            throw new SecurityException("Missing photo filename: " + uri);
        }
        try {
            File root = getPhotosDir(context).getCanonicalFile();
            File target = new File(root, relative).getCanonicalFile();
            String rootPrefix = ensureTrailingSeparator(root.getPath());
            if (!target.getPath().startsWith(rootPrefix)) {
                throw new SecurityException("Resolved path escapes photos directory: " + uri);
            }
            return target;
        } catch (IOException e) {
            throw new SecurityException("Failed to resolve canonical path for: " + uri, e);
        }
    }

    private static String ensureTrailingSeparator(String path) {
        return path.endsWith(File.separator) ? path : (path + File.separator);
    }
}
