package com.yg.eggy165;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.List;

/**
 * 极简 FileProvider：只把 getExternalFilesDir(DIRECTORY_DOWNLOADS) 下的 apk
 * 暴露成 content://com.yg.eggy165.files/apk/<文件名>，供系统安装器读取更新包。
 */
public class ApkFileProvider extends ContentProvider {

    public static final String AUTHORITY = "com.yg.eggy165.files";

    @Override
    public boolean onCreate() {
        return true;
    }

    private File resolve(Uri uri) throws FileNotFoundException {
        if (getContext() == null) throw new FileNotFoundException("no context");
        List<String> segs = uri.getPathSegments();
        if (segs == null || segs.size() != 2 || !"apk".equals(segs.get(0))) {
            throw new FileNotFoundException("bad uri");
        }
        File dir = getContext().getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) throw new FileNotFoundException("no download dir");
        File f = new File(dir, segs.get(1));
        try {
            String cp = f.getCanonicalPath();
            String dp = dir.getCanonicalPath();
            if (!cp.startsWith(dp + File.separator)) throw new FileNotFoundException("outside dir");
            if (!f.isFile()) throw new FileNotFoundException("not found");
            return f;
        } catch (IOException e) {
            throw new FileNotFoundException(e.toString());
        }
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(resolve(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        try {
            File f = resolve(uri);
            if (projection == null) {
                projection = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
            }
            String[] cols = new String[projection.length];
            Object[] vals = new Object[projection.length];
            for (int i = 0; i < projection.length; i++) {
                String col = projection[i];
                cols[i] = col;
                if (OpenableColumns.DISPLAY_NAME.equals(col)) {
                    vals[i] = f.getName();
                } else if (OpenableColumns.SIZE.equals(col)) {
                    vals[i] = f.length();
                } else {
                    vals[i] = null;
                }
            }
            MatrixCursor mc = new MatrixCursor(cols, 1);
            mc.addRow(vals);
            return mc;
        } catch (FileNotFoundException e) {
            return null;
        }
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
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
