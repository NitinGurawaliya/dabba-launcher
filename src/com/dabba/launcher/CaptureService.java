package com.dabba.launcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

/** Mirrors the TV screen as small JPEG frames (max ~8 fps) for the laptop remote page. */
public class CaptureService extends Service {

    static final Object lock = new Object();
    static volatile byte[] frame;
    static volatile long frameId;
    static volatile boolean running;

    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private HandlerThread thread;
    private Bitmap buffer;
    private long lastFrameAt;
    private final ByteArrayOutputStream jpeg = new ByteArrayOutputStream(64 * 1024);

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        goForeground();
        if (projection != null || intent == null) return START_NOT_STICKY;

        int code = intent.getIntExtra("code", 0);
        Intent data = intent.getParcelableExtra("data");
        MediaProjectionManager m = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        try {
            projection = m.getMediaProjection(code, data);
        } catch (Exception e) {
            projection = null;
        }
        if (projection == null) { stopSelf(); return START_NOT_STICKY; }

        thread = new HandlerThread("capture");
        thread.start();
        Handler h = new Handler(thread.getLooper());
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { stopSelf(); }
        }, h);

        DisplayMetrics dm = new DisplayMetrics();
        ((WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
        final int w = Math.min(960, dm.widthPixels) & ~1;
        final int hgt = (dm.heightPixels * w / dm.widthPixels) & ~1;

        reader = ImageReader.newInstance(w, hgt, PixelFormat.RGBA_8888, 2);
        reader.setOnImageAvailableListener(r -> onImage(r, w, hgt), h);
        display = projection.createVirtualDisplay("dabba-remote", w, hgt, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, h);
        running = true;
        return START_NOT_STICKY;
    }

    private void onImage(ImageReader r, int w, int h) {
        Image img;
        try { img = r.acquireLatestImage(); } catch (Exception e) { return; }
        if (img == null) return;
        try {
            long now = SystemClock.uptimeMillis();
            if (now - lastFrameAt < 120) return; // cap the frame rate: keeps the TV smooth
            lastFrameAt = now;

            Image.Plane p = img.getPlanes()[0];
            ByteBuffer buf = p.getBuffer();
            int stridePx = p.getRowStride() / p.getPixelStride();
            if (buffer == null || buffer.getWidth() != stridePx) {
                buffer = Bitmap.createBitmap(stridePx, h, Bitmap.Config.ARGB_8888);
            }
            buffer.copyPixelsFromBuffer(buf);
            Bitmap src = stridePx == w ? buffer : Bitmap.createBitmap(buffer, 0, 0, w, h);
            jpeg.reset();
            src.compress(Bitmap.CompressFormat.JPEG, 60, jpeg);
            if (src != buffer) src.recycle();
            synchronized (lock) {
                frame = jpeg.toByteArray();
                frameId++;
                lock.notifyAll();
            }
        } catch (Exception ignored) {
        } finally {
            img.close();
        }
    }

    private void goForeground() {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("remote", "Laptop remote", NotificationManager.IMPORTANCE_LOW));
            b = new Notification.Builder(this, "remote");
        } else {
            b = new Notification.Builder(this);
        }
        Notification n = b.setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("Screen shared with laptop remote").build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        else startForeground(1, n);
    }

    @Override public void onDestroy() {
        running = false;
        synchronized (lock) { frame = null; frameId++; lock.notifyAll(); }
        try { if (display != null) display.release(); } catch (Exception ignored) { }
        try { if (projection != null) projection.stop(); } catch (Exception ignored) { }
        try { if (reader != null) reader.close(); } catch (Exception ignored) { }
        if (thread != null) thread.quitSafely();
        projection = null;
        super.onDestroy();
    }
}
