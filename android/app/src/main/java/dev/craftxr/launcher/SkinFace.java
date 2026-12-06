package dev.craftxr.launcher;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Renders the player's face from their skin texture (textures.minecraft.net, the official
 * texture host): base face 8..16 plus hat layer 40..48, scaled with nearest-neighbour.
 * Cached per skin URL. Call off the main thread.
 */
final class SkinFace {
    private SkinFace() {}

    static Bitmap load(String skinUrl, File cacheDir, int sizePx) throws IOException {
        Bitmap skin = skin(skinUrl, cacheDir);
        if (skin == null) return null;
        Bitmap face = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(face);
        Paint p = new Paint();
        p.setFilterBitmap(false);
        Rect dst = new Rect(0, 0, sizePx, sizePx);
        canvas.drawBitmap(skin, new Rect(8, 8, 16, 16), dst, p);
        canvas.drawBitmap(skin, new Rect(40, 8, 48, 16), dst, p);
        return face;
    }

    /** The skin texture (64x64, or legacy 64x32), cached on disk; null if the URL is not Mojang's texture host. */
    static Bitmap skin(String skinUrl, File cacheDir) throws IOException {
        if (skinUrl == null || !skinUrl.startsWith("https://textures.minecraft.net/") && !skinUrl.startsWith("http://textures.minecraft.net/")) {
            return null;
        }
        String name = skinUrl.substring(skinUrl.lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9]", "");
        File cached = new File(cacheDir, "skin-" + name + ".png");
        byte[] png;
        if (cached.isFile()) {
            png = java.nio.file.Files.readAllBytes(cached.toPath());
        } else {
            HttpURLConnection c = (HttpURLConnection) new URL(skinUrl.replace("http://", "https://")).openConnection();
            c.setConnectTimeout(10_000);
            c.setReadTimeout(10_000);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0 && bos.size() < 512 * 1024) bos.write(buf, 0, n);
                png = bos.toByteArray();
            } finally {
                c.disconnect();
            }
            if (cacheDir.isDirectory() || cacheDir.mkdirs()) {
                try (FileOutputStream out = new FileOutputStream(cached)) {
                    out.write(png);
                }
            }
        }
        Bitmap skin = BitmapFactory.decodeByteArray(png, 0, png.length);
        if (skin == null || skin.getWidth() != 64 || (skin.getHeight() != 64 && skin.getHeight() != 32)) return null;
        return skin;
    }
}
