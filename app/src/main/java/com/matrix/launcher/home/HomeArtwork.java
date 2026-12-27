package com.matrix.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.DisplayMetrics;
import android.util.LruCache;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Shared, bounded app artwork cache with disk persistence; keeps banners proportional and icons square. */
final class HomeArtwork {
    private static final ExecutorService DISK_WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "home-artwork-writer");
        thread.setDaemon(true);
        return thread;
    });
    static final class Art {
        final Bitmap bitmap;
        final int accent;
        Art(Bitmap bitmap, int accent) { this.bitmap = bitmap; this.accent = accent; }
    }
    private final Context context;
    private final File diskDir;
    private int generation;
    private final ConcurrentHashMap<String, Object> locks = new ConcurrentHashMap<>();
    private final LruCache<String, Art> cache = new LruCache<String, Art>(8 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Art art) { return art.bitmap.getByteCount(); }
    };
    HomeArtwork(Context context) {
        this.context = context.getApplicationContext();
        this.diskDir = new File(this.context.getCacheDir(), "home-artwork");
    }
    /** Memory-only; safe to seed visible artwork without a placeholder frame or disk/package I/O. */
    Art peek(String pkg) { synchronized (cache) { return cache.get(pkg); } }

    /** Fast cold-start disk restore: skips PackageManager/ApkAssets completely when a cached raster exists. */
    Art loadDiskOnly(String pkg) {
        if (pkg == null || pkg.isEmpty()) return null;
        final int requestedGeneration;
        synchronized (cache) {
            Art hit = cache.get(pkg);
            if (hit != null) return hit;
            requestedGeneration = generation;
        }
        Art disk = readDisk(pkg, null);
        if (disk != null) {
            synchronized (cache) {
                if (requestedGeneration == generation) cache.put(pkg, disk);
            }
        }
        return disk;
    }

    Art get(String pkg) {
        if (pkg == null || pkg.isEmpty()) return null;
        final int requestedGeneration;
        synchronized (cache) {
            Art hit = cache.get(pkg);
            if (hit != null) return hit;
            requestedGeneration = generation;
        }
        Object lock = locks.computeIfAbsent(pkg, key -> new Object());
        synchronized (lock) {
            synchronized (cache) {
                Art hit = cache.get(pkg);
                if (hit != null) return hit;
            }
            String stamp = packageStamp(pkg);
            if (stamp != null) {
                Art disk = readDisk(pkg, stamp);
                if (disk != null) {
                    synchronized (cache) {
                        if (requestedGeneration == generation) cache.put(pkg, disk);
                    }
                    return disk;
                }
            }
            try {
                PackageManager pm = context.getPackageManager();
                Drawable drawable = null;
                Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER).setPackage(pkg);
                for (ResolveInfo info : pm.queryIntentActivities(query, 0)) {
                    int id = info.activityInfo.banner != 0 ? info.activityInfo.banner : info.activityInfo.applicationInfo.banner;
                    if (id != 0) {
                        Resources resources = pm.getResourcesForApplication(info.activityInfo.applicationInfo);
                        drawable = resources.getDrawableForDensity(id, Math.max(DisplayMetrics.DENSITY_XHIGH,
                                context.getResources().getDisplayMetrics().densityDpi), null);
                    }
                    if (drawable != null) break;
                }
                if (drawable == null) drawable = pm.getApplicationBanner(pkg);
                boolean banner = drawable != null && drawable.getIntrinsicWidth() >= drawable.getIntrinsicHeight() * 1.4f;
                if (!banner) drawable = pm.getApplicationIcon(pkg);
                int accent = ArtworkColor.vividColor(drawable);
                // Cache a proportional 480 x 270 banner; square icons retain a centered square image.
                Bitmap bitmap = Bitmap.createBitmap(480, 270, Bitmap.Config.RGB_565);
                Canvas canvas = new Canvas(bitmap);
                canvas.drawColor(context.getColor(R.color.home_artwork_fallback));
                int width = Math.max(1, drawable.getIntrinsicWidth()), height = Math.max(1, drawable.getIntrinsicHeight());
                float scale = Math.min((banner ? 480f : 176f) / width, (banner ? 270f : 176f) / height);
                int w = Math.round(width * scale), h = Math.round(height * scale);
                Rect previous = new Rect(drawable.getBounds());
                drawable.setBounds((480 - w) / 2, (270 - h) / 2, (480 + w) / 2, (270 + h) / 2);
                drawable.draw(canvas);
                drawable.setBounds(previous);
                Art art = new Art(bitmap, accent);
                synchronized (cache) {
                    if (requestedGeneration == generation) cache.put(pkg, art);
                }
                if (stamp != null) DISK_WRITER.execute(() -> writeDisk(pkg, stamp, art));
                return art;
            } catch (Exception ignored) { return null; }
        }
    }

    private String safeName(String pkg) {
        return pkg.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    @SuppressWarnings("deprecation")
    private String packageStamp(String pkg) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(pkg, 0);
            long version = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
            return version + ":" + info.lastUpdateTime;
        } catch (Exception ignored) {
            return null;
        }
    }

    private Art readDisk(String pkg, String expectedStamp) {
        try {
            String key = safeName(pkg);
            File image = new File(diskDir, key + ".jpg");
            File meta = new File(diskDir, key + ".meta");
            if (!image.isFile() || !meta.isFile()) return null;
            String savedStamp;
            String savedAccent;
            try (BufferedReader reader = new BufferedReader(new FileReader(meta))) {
                savedStamp = reader.readLine();
                savedAccent = reader.readLine();
            }
            if (savedStamp == null || savedAccent == null) return null;
            if (expectedStamp != null && !expectedStamp.equals(savedStamp)) return null;
            int accent = Integer.parseInt(savedAccent);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap bitmap = BitmapFactory.decodeFile(image.getAbsolutePath(), options);
            if (bitmap == null || bitmap.getWidth() <= 0 || bitmap.getHeight() <= 0) {
                if (bitmap != null) bitmap.recycle();
                return null;
            }
            return new Art(bitmap, accent);
        } catch (Exception ignored) {
            return null;
        }
    }

    private void writeDisk(String pkg, String stamp, Art art) {
        try {
            if (!diskDir.isDirectory() && !diskDir.mkdirs()) return;
            String key = safeName(pkg);
            File image = new File(diskDir, key + ".jpg");
            File tmp = new File(diskDir, key + ".jpg.tmp");
            File meta = new File(diskDir, key + ".meta");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                if (!art.bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)) {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                    return;
                }
            }
            if (!tmp.renameTo(image)) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                return;
            }
            try (FileWriter writer = new FileWriter(meta)) {
                writer.write(stamp + "\n" + art.accent + "\n");
            }
        } catch (Exception ignored) { }
    }

    // Invalidation from a package broadcast must not wait for a drawable decode on an IO worker.
    void clear() { synchronized (cache) { generation++; cache.evictAll(); } }
}
