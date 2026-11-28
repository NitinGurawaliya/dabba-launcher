package com.dabba.launcher;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.SystemClock;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Keeps this 440 MB TV from running out of memory (which makes everything crawl).
 *
 * When free memory drops below a safe level, it closes *background* copies of apps you're not
 * using (e.g. a YouTube you left an hour ago, Play Store, leftover Google sign-in screens).
 * Android's killBackgroundProcesses never touches the app on screen or anything playing
 * (music/video run as foreground services), so Spotify keeps playing.
 */
final class MemoryGuard {

    /** Below this much available memory, start cleaning up. */
    private static final long LOW_BYTES = 120L * 1024 * 1024; // the TV started crawling around 60 MB
    private static final long MIN_GAP_MS = 45_000; // don't clean more often than this

    /** Extra non-launcher packages known to sit in memory after use. */
    private static final List<String> EXTRA = Arrays.asList(
            "com.android.vending", "com.google.android.gms", "com.vstv.mcast",
            "cm.aptoidetv.pt", "com.android.tv.settings", "com.vstv.septembersettings",
            "com.vstv.filebrowser", "com.android.browser");

    /** Never touched: the TV's own system parts and the manufacturer's phone remote. */
    private static final Set<String> KEEP = new HashSet<>(Arrays.asList(
            "android", "com.android.systemui", "com.android.inputmethod.latin",
            "com.vstv.global.service", "com.vstv.app.navigation", "com.vs.phoneremote.google",
            "com.vs.phone.remote.search.assistants", "com.mediatek.wwtv.tvcenter", "com.vstv.fbhome"));

    /**
     * Fully closed when memory is low (never while on screen): the Play Store, whose leftover
     * Google sign-in screen was the biggest memory hog on this TV. It opens normally next time.
     */
    private static final String FULL_CLOSE = "com.android.vending";

    private static long lastClean;
    static volatile String lastReport = "";

    /** Free memory right now, in MB. */
    static long availMb(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return mi.availMem / (1024 * 1024);
    }

    /**
     * Cleans up if memory is low (or always, when force is true). Call off the main thread.
     * @param foreground package currently on screen (never closed)
     */
    static synchronized void check(Context c, String foreground, boolean force) {
        long now = SystemClock.elapsedRealtime();
        if (!force && now - lastClean < MIN_GAP_MS) return;
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        if (!force && mi.availMem > LOW_BYTES && !mi.lowMemory) return;
        lastClean = now;

        long before = mi.availMem;
        int closed = 0;
        // Prefer the shell-level helper: it can also clear a Google sign-in screen stuck behind the
        // Play Store, which a normal app isn't allowed to close. Fall back to the app-level call.
        KeySender helper = KeySender.get(c);
        boolean shell = helper.available();
        // Until we know what's on screen (e.g. right after an update), skip the "fully close" steps.
        boolean knowFront = foreground != null && !foreground.isEmpty();
        if (shell && knowFront && !FULL_CLOSE.equals(foreground)) {
            helper.send("x " + FULL_CLOSE);
        }
        if (shell && knowFront && !"com.google.android.gms".equals(foreground)) {
            helper.send("g"); // hidden Google sign-in screens (never the one you're looking at)
        }
        if (shell) try { Thread.sleep(400); } catch (InterruptedException ignored) { }
        for (String pkg : targets(c)) {
            if (pkg.equals(foreground) || pkg.equals(c.getPackageName()) || KEEP.contains(pkg)) continue;
            try {
                if (!(shell && helper.send("b " + pkg))) am.killBackgroundProcesses(pkg);
                closed++;
            } catch (Exception ignored) { }
        }
        try { Thread.sleep(500); } catch (InterruptedException ignored) { }
        am.getMemoryInfo(mi);
        lastReport = String.format(java.util.Locale.ROOT, "freed %d MB (%d -> %d MB free), checked %d apps",
                Math.max(0, (mi.availMem - before) >> 20), before >> 20, mi.availMem >> 20, closed);
    }

    private static Set<String> targets(Context c) {
        Set<String> out = new HashSet<>(EXTRA);
        PackageManager pm = c.getPackageManager();
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            try {
                for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0)) {
                    out.add(ri.activityInfo.packageName);
                }
            } catch (Exception ignored) { }
        }
        return out;
    }
}
