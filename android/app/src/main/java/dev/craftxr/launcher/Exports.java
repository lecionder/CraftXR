package dev.craftxr.launcher;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

import dev.craftxr.core.Log;

/**
 * Getting a file out of the app: into the headset's shared Pictures / Download folders (MediaStore, no storage
 * permission needed), or to another app through the share sheet. Shared files are copied to {@code cache/share}
 * first, so the FileProvider never exposes instance folders.
 */
final class Exports {
    private static final String TAG = "Exports";
    static final String FOLDER = "CraftXR";

    private Exports() {}

    /** Copies an image to Pictures/CraftXR (it shows up in the headset's Files and gallery). Blocking. */
    static Uri saveImage(Context c, File src, String mime) throws IOException {
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, src.getName());
        v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + FOLDER);
        return insert(c, MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v, src);
    }

    /** Copies a video to Movies/CraftXR. Blocking. */
    static Uri saveVideo(Context c, File src, String mime) throws IOException {
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, src.getName());
        v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + FOLDER);
        return insert(c, MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v, src);
    }

    /** Copies any file to Download/CraftXR. Blocking. */
    static Uri saveDownload(Context c, File src, String mime) throws IOException {
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, src.getName());
        v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER);
        return insert(c, MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v, src);
    }

    private static Uri insert(Context c, Uri collection, ContentValues v, File src) throws IOException {
        ContentResolver r = c.getContentResolver();
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = r.insert(collection, v);
        if (uri == null) throw new IOException("The system refused to create " + src.getName());
        try (OutputStream out = r.openOutputStream(uri); InputStream in = new FileInputStream(src)) {
            if (out == null) throw new IOException("Cannot write " + src.getName());
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        } catch (IOException | RuntimeException e) {
            r.delete(uri, null, null);
            throw e;
        }
        ContentValues done = new ContentValues();
        done.put(MediaStore.MediaColumns.IS_PENDING, 0);
        r.update(uri, done, null, null);
        return uri;
    }

    /** Opens the share sheet for a copy of {@code src}. Must run on the main thread; returns false without targets. */
    static boolean share(Activity a, File src, String mime, String title) {
        try {
            File dir = new File(a.getCacheDir(), "share");
            File[] old = dir.listFiles();
            if (old != null) for (File f : old) //noinspection ResultOfMethodCallIgnored
                f.delete();
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
            File copy = new File(dir, src.getName());
            Files.copy(src.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
            Uri uri = FileProvider.getUriForFile(a, a.getPackageName() + ".files", copy);
            Intent send = new Intent(Intent.ACTION_SEND)
                    .setType(mime)
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(Intent.createChooser(send, title));
            return true;
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Share failed", e);
            return false;
        }
    }
}
