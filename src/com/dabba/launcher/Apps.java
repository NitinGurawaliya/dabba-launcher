package com.dabba.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Loads launchable apps once (off the main thread) with pre-rendered icons, banners and a brand colour. */
final class Apps {

    static final class App {
        String pkg, cls, label;
        boolean leanback;
        Bitmap icon;    // square, transparent background
        Bitmap banner;  // 16:9 TV banner, may be null
        int color;      // dominant colour of the icon, for glows and placeholders
        int uses;
    }

    static List<App> load(Context ctx, int iconPx, int bannerW) {
        PackageManager pm = ctx.getPackageManager();
        Map<String, App> byPkg = new LinkedHashMap<>();
        collect(pm, Intent.CATEGORY_LEANBACK_LAUNCHER, true, byPkg, iconPx, bannerW);
        collect(pm, Intent.CATEGORY_LAUNCHER, false, byPkg, iconPx, bannerW);
        byPkg.remove(ctx.getPackageName());
        SharedPreferences usage = ctx.getSharedPreferences("usage", Context.MODE_PRIVATE);
        List<App> list = new ArrayList<>(byPkg.values());
        for (App a : list) a.uses = usage.getInt(a.pkg, 0);
        return list;
    }

    /** Real TV apps (YouTube, Netflix...) before utilities (Browser, Files...); within each, most used, then A-Z. */
    static List<App> byUse(List<App> all) {
        List<App> l = new ArrayList<>(all);
        Collections.sort(l, (a, b) -> {
            if (a.leanback != b.leanback) return a.leanback ? -1 : 1;
            if (a.uses != b.uses) return b.uses - a.uses;
            return a.label.compareToIgnoreCase(b.label);
        });
        return l;
    }

    static List<App> byName(List<App> all) {
        List<App> l = new ArrayList<>(all);
        Collections.sort(l, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return l;
    }

    private static void collect(PackageManager pm, String cat, boolean leanback, Map<String, App> out, int iconPx, int bannerW) {
        List<ResolveInfo> found;
        try { found = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0); }
        catch (Exception e) { return; }
        for (ResolveInfo ri : found) {
            ActivityInfo ai = ri.activityInfo;
            if (ai == null || out.containsKey(ai.packageName)) continue;
            try {
                App a = new App();
                a.pkg = ai.packageName;
                a.cls = ai.name;
                a.leanback = leanback;
                CharSequence l = ri.loadLabel(pm);
                a.label = l != null ? l.toString().trim() : ai.packageName;
                a.icon = render(ri.loadIcon(pm), iconPx, iconPx);
                Drawable banner = ai.loadBanner(pm);
                if (banner == null && ai.applicationInfo != null) banner = ai.applicationInfo.loadBanner(pm);
                if (banner != null) a.banner = render(banner, bannerW, bannerW * 9 / 16);
                a.color = dominant(a.icon != null ? a.icon : a.banner);
                out.put(a.pkg, a);
            } catch (Exception ignored) { }
        }
    }

    /** Draws any drawable (adaptive icon, vector, bitmap) into a bitmap of exactly w x h, keeping aspect. */
    static Bitmap render(Drawable d, int w, int h) {
        if (d == null || w <= 0 || h <= 0) return null;
        if (d instanceof BitmapDrawable) {
            Bitmap src = ((BitmapDrawable) d).getBitmap();
            if (src != null && src.getWidth() <= w * 1.25f && src.getHeight() <= h * 1.25f) return src; // already small: reuse
        }
        int iw = d.getIntrinsicWidth() > 0 ? d.getIntrinsicWidth() : w;
        int ih = d.getIntrinsicHeight() > 0 ? d.getIntrinsicHeight() : h;
        float k = Math.min((float) w / iw, (float) h / ih);
        int dw = Math.max(1, Math.round(iw * k)), dh = Math.max(1, Math.round(ih * k));
        Bitmap bm = Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        d.setBounds(0, 0, dw, dh);
        d.draw(c);
        return bm;
    }

    /** Average colour of the saturated, opaque pixels, pushed brighter so glows read well. */
    static int dominant(Bitmap b) {
        if (b == null) return 0xFF3D7BFD;
        Bitmap s = Bitmap.createScaledBitmap(b, 16, 16, true);
        long r = 0, g = 0, bl = 0, n = 0;
        float[] hsv = new float[3];
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int c = s.getPixel(x, y);
            if (Color.alpha(c) < 200) continue;
            Color.colorToHSV(c, hsv);
            if (hsv[1] < 0.25f || hsv[2] < 0.2f) continue; // skip white/black/grey
            r += Color.red(c); g += Color.green(c); bl += Color.blue(c); n++;
        }
        if (s != b) s.recycle();
        if (n == 0) return 0xFF8FA3C8;
        int avg = Color.rgb((int) (r / n), (int) (g / n), (int) (bl / n));
        Color.colorToHSV(avg, hsv);
        hsv[1] = Math.min(1f, hsv[1] * 1.2f);
        hsv[2] = Math.max(0.75f, hsv[2]);
        return Color.HSVToColor(hsv);
    }
}
