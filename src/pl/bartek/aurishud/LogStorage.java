package pl.bartek.aurishud;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.List;

/**
 * Saves CSV logs directly into public Download/AurisHUD/ via MediaStore on Android 10+ (API 29+)
 * so they are immediately visible in Android file pickers, browsers, and Share sheets without ADB
 * and without needing any storage permissions!
 */
public final class LogStorage {
    private static final String SUBDIR = "AurisHUD";

    private LogStorage() {}

    public static BufferedWriter openCsvWriter(Context ctx, String fileName) throws IOException {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                Uri uri = createDownloadUri(ctx, fileName);
                if (uri != null) {
                    OutputStream os = ctx.getContentResolver().openOutputStream(uri, "w");
                    if (os != null) {
                        return new BufferedWriter(new OutputStreamWriter(os, "UTF-8"));
                    }
                }
            } catch (Exception ignored) {
                // Fallback to app-private directory below
            }
        }
        File dir = getPrivateLogDir(ctx);
        File f = new File(dir, fileName);
        return new BufferedWriter(new FileWriter(f, true));
    }

    public static File getPrivateLogDir(Context ctx) {
        File dir = ctx.getExternalFilesDir("logs");
        if (dir == null) dir = new File(ctx.getFilesDir(), "logs");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    /**
     * Copies any legacy CSV files from Android/data/pl.bartek.aurishud/files/logs/
     * into public Download/AurisHUD/ so earlier trips can also be attached & shared.
     */
    public static int exportLegacyLogsToDownloads(Context ctx) {
        if (Build.VERSION.SDK_INT < 29) return 0;
        File dir = getPrivateLogDir(ctx);
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) return 0;

        int exported = 0;
        ContentResolver cr = ctx.getContentResolver();
        for (File f : files) {
            if (!f.isFile() || !f.getName().endsWith(".csv") || f.length() == 0) continue;
            if (findDownloadUri(ctx, f.getName()) != null) continue;
            Uri uri = createDownloadUri(ctx, f.getName());
            if (uri == null) continue;
            FileInputStream in = null;
            OutputStream out = null;
            try {
                in = new FileInputStream(f);
                out = cr.openOutputStream(uri, "w");
                if (out != null) {
                    byte[] buf = new byte[8192];
                    int r;
                    while ((r = in.read(buf)) > 0) {
                        out.write(buf, 0, r);
                    }
                    out.flush();
                    exported++;
                }
            } catch (Exception ignored) {
            } finally {
                try { if (in != null) in.close(); } catch (Exception ignored) {}
                try { if (out != null) out.close(); } catch (Exception ignored) {}
            }
        }
        return exported;
    }

    /**
     * Returns MediaStore content:// URIs of up to maxCount newest CSV logs in Download/AurisHUD/
     * ready to pass to Intent.ACTION_SEND / ACTION_SEND_MULTIPLE.
     */
    public static ArrayList<Uri> listDownloadLogUris(Context ctx, int maxCount) {
        ArrayList<Uri> out = new ArrayList<Uri>();
        if (Build.VERSION.SDK_INT < 29) return out;
        ContentResolver cr = ctx.getContentResolver();
        Uri collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        String[] proj = { MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME };
        String sel = MediaStore.Downloads.RELATIVE_PATH + " LIKE ? AND "
                   + MediaStore.Downloads.DISPLAY_NAME + " LIKE ?";
        String[] args = { "%" + SUBDIR + "%", "%.csv" };
        Cursor c = null;
        try {
            c = cr.query(collection, proj, sel, args, MediaStore.Downloads.DATE_MODIFIED + " DESC");
            if (c != null) {
                int idCol = c.getColumnIndexOrThrow(MediaStore.Downloads._ID);
                while (c.moveToNext() && out.size() < maxCount) {
                    long id = c.getLong(idCol);
                    out.add(ContentUris.withAppendedId(collection, id));
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    public static List<String> listDownloadLogNames(Context ctx, int maxCount) {
        List<String> names = new ArrayList<String>();
        if (Build.VERSION.SDK_INT < 29) return names;
        ContentResolver cr = ctx.getContentResolver();
        Uri collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        String[] proj = { MediaStore.Downloads.DISPLAY_NAME, MediaStore.Downloads.SIZE };
        String sel = MediaStore.Downloads.RELATIVE_PATH + " LIKE ? AND "
                   + MediaStore.Downloads.DISPLAY_NAME + " LIKE ?";
        String[] args = { "%" + SUBDIR + "%", "%.csv" };
        Cursor c = null;
        try {
            c = cr.query(collection, proj, sel, args, MediaStore.Downloads.DATE_MODIFIED + " DESC");
            if (c != null) {
                int nameCol = c.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME);
                int sizeCol = c.getColumnIndexOrThrow(MediaStore.Downloads.SIZE);
                while (c.moveToNext() && names.size() < maxCount) {
                    String name = c.getString(nameCol);
                    long sz = c.getLong(sizeCol);
                    String szStr = sz >= 1024 ? ((sz / 1024) + " KB") : (sz + " B");
                    names.add(name + " (" + szStr + ")");
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return names;
    }

    private static Uri createDownloadUri(Context ctx, String fileName) {
        if (Build.VERSION.SDK_INT < 29) return null;
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
        cv.put(MediaStore.Downloads.MIME_TYPE, "text/csv");
        cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + SUBDIR);
        return ctx.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
    }

    private static Uri findDownloadUri(Context ctx, String fileName) {
        if (Build.VERSION.SDK_INT < 29) return null;
        ContentResolver cr = ctx.getContentResolver();
        Uri collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        String[] proj = { MediaStore.Downloads._ID };
        String sel = MediaStore.Downloads.RELATIVE_PATH + " LIKE ? AND "
                   + MediaStore.Downloads.DISPLAY_NAME + " = ?";
        String[] args = { "%" + SUBDIR + "%", fileName };
        Cursor c = null;
        try {
            c = cr.query(collection, proj, sel, args, null);
            if (c != null && c.moveToFirst()) {
                return ContentUris.withAppendedId(collection, c.getLong(0));
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return null;
    }
}
