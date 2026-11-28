package com.dabba.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Tracks the song currently playing in any app (Spotify, YouTube...) via Android media sessions. */
final class NowPlaying {

    static final class Info {
        String title = "", artist = "", pkg = "";
        Bitmap art;
        int color = 0xFF3D7BFD;
        boolean playing;
    }

    interface Listener { void onNowPlaying(Info info); }

    private static NowPlaying instance;
    private final Context ctx;
    private final ComponentName listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Info info = new Info();
    private MediaSessionManager msm;
    private MediaController current;
    private boolean started;
    private String artKey = "";

    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) { pick(); }
        @Override public void onMetadataChanged(MediaMetadata metadata) { update(); }
        @Override public void onSessionDestroyed() { pick(); }
    };

    private NowPlaying(Context c) {
        ctx = c.getApplicationContext();
        listener = new ComponentName(ctx, MediaListener.class);
    }

    static synchronized NowPlaying get(Context c) {
        if (instance == null) instance = new NowPlaying(c);
        return instance;
    }

    Info info() { return info; }

    void addListener(Listener l) { listeners.add(l); l.onNowPlaying(info); }

    void removeListener(Listener l) { listeners.remove(l); }

    /**
     * Starts watching. Uses Android's media-session API when allowed; this TV is a "low memory"
     * device where that's switched off, so it then polls the system media report through the
     * shell helper every 3 s, only while the home screen is showing (see {@link #pause()}).
     */
    void start() {
        if (started) { pick(); return; }
        if (!polling) {
            try {
                msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
                msm.getActiveSessions(listener); // throws if this TV doesn't allow it
                msm.addOnActiveSessionsChangedListener(list -> pick(), listener, main);
                started = true;
                pick();
                return;
            } catch (SecurityException e) {
                polling = true;
            }
        }
        pollActive = true;
        main.removeCallbacks(pollTick);
        main.post(pollTick);
    }

    /** Stop polling while the home screen isn't visible (saves CPU while you watch something). */
    void pause() {
        pollActive = false;
        main.removeCallbacks(pollTick);
    }

    // ------------------------------------------------------------------ polling fallback

    private boolean polling, pollActive;
    private final java.util.concurrent.ExecutorService pollThread = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final Runnable pollTick = new Runnable() {
        @Override public void run() {
            if (!pollActive) return;
            pollThread.execute(() -> {
                String line = KeySender.get(ctx).query("n", "np\t");
                if (line != null) main.post(() -> applyPolled(line));
            });
            main.postDelayed(this, 3000);
        }
    };

    private void applyPolled(String line) {
        String[] f = line.split("\t", -1);
        if (f.length < 5) return;
        String pkg = f[1], title = f[3], artist = f[4];
        int state;
        try { state = Integer.parseInt(f[2].trim()); } catch (Exception e) { state = 0; }
        boolean playing = state == PlaybackState.STATE_PLAYING && !title.isEmpty();
        boolean changed = playing != info.playing || !title.equals(info.title) || !artist.equals(info.artist) || !pkg.equals(info.pkg);
        if (!changed) return;
        info.playing = playing;
        info.title = title;
        info.artist = artist;
        if (!pkg.equals(info.pkg)) {
            info.pkg = pkg;
            // No album art in the system report: use the app's own icon (e.g. the Spotify logo).
            try {
                info.art = Apps.render(ctx.getPackageManager().getApplicationIcon(pkg), 192, 192);
            } catch (Exception e) {
                info.art = null;
            }
            info.color = Apps.dominant(info.art);
        }
        for (Listener l : listeners) l.onNowPlaying(info);
    }

    /** Prefer whatever is actually playing; otherwise keep the most recent session. */
    private void pick() {
        if (msm == null) return;
        List<MediaController> list;
        try { list = msm.getActiveSessions(listener); } catch (SecurityException e) { return; }
        MediaController best = null;
        for (MediaController mc : list) {
            PlaybackState s = mc.getPlaybackState();
            if (s != null && s.getState() == PlaybackState.STATE_PLAYING) { best = mc; break; }
        }
        if (best == null && !list.isEmpty()) best = list.get(0);
        if (current == null || best == null || !current.getSessionToken().equals(best.getSessionToken())) {
            if (current != null) try { current.unregisterCallback(callback); } catch (Exception ignored) { }
            current = best;
            if (current != null) current.registerCallback(callback, main);
        }
        update();
    }

    private void update() {
        MediaController c = current;
        if (c == null) {
            info.playing = false;
        } else {
            PlaybackState s = c.getPlaybackState();
            info.playing = s != null && s.getState() == PlaybackState.STATE_PLAYING;
            info.pkg = c.getPackageName();
            MediaMetadata m = c.getMetadata();
            if (m != null) {
                info.title = text(m, MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
                info.artist = text(m, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
                String key = info.title + "|" + info.artist;
                if (!key.equals(artKey)) {
                    artKey = key;
                    Bitmap art = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                    if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
                    if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
                    info.art = art == null ? null : shrink(art, 240);
                    info.color = Apps.dominant(info.art);
                }
            }
        }
        for (Listener l : listeners) l.onNowPlaying(info);
    }

    private static String text(MediaMetadata m, String a, String b) {
        CharSequence s = m.getText(a);
        if (s == null || s.length() == 0) s = m.getText(b);
        return s == null ? "" : s.toString();
    }

    private static Bitmap shrink(Bitmap b, int max) {
        int w = b.getWidth(), h = b.getHeight();
        if (w <= max && h <= max) return b;
        float k = Math.min((float) max / w, (float) max / h);
        return Bitmap.createScaledBitmap(b, Math.max(1, Math.round(w * k)), Math.max(1, Math.round(h * k)), true);
    }

    /** Turns on our (do-nothing) notification listener so media sessions become visible. */
    static void ensureEnabled(Context c) {
        if (c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED) return;
        try {
            String ours = new ComponentName(c, MediaListener.class).flattenToString();
            String cur = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
            if (cur != null && (":" + cur + ":").contains(":" + ours + ":")) return;
            String next = (cur == null || cur.isEmpty() || cur.equals("null")) ? ours : cur + ":" + ours;
            Settings.Secure.putString(c.getContentResolver(), "enabled_notification_listeners", next);
        } catch (Exception ignored) { }
    }
}
