package com.dabba.launcher;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * "Liquid Glass" home: a big thin clock over soft colour, a glass Sleep card, and a glass dock
 * whose icons magnify around the focused one. Design adapted from Lite Home's Liquid Glass theme
 * (github.com/imsks/Unbloat-Your-TV, MIT licence); rewritten here for this launcher.
 *
 * Speed: icons are flattened once into small bitmaps (adaptive-icon masks are slow on this GPU),
 * the colour fields are a pre-painted bitmap, and only the dock icons animate.
 */
final class GlassHome {

    private final MainActivity a;
    private final Theme t;
    private final DecelerateInterpolator ease = new DecelerateInterpolator(2f);
    private final LinearLayout dock;
    private final TextView label, greet;
    private final View card;
    private final GradientDrawable accentG;
    final View allSlot;
    private final View gearSlot;
    private final List<View> slots = new ArrayList<>();
    private final Map<String, Bitmap> baked = new HashMap<>();
    private List<Apps.App> apps = new ArrayList<>();
    private int accent = 0xFF0A84FF;
    private ValueAnimator colorAnim;
    private String focusedPkg;
    private final int slotW, iconPx;

    GlassHome(MainActivity a, FrameLayout root, Theme t) {
        this.a = a;
        this.t = t;
        slotW = t.s(104);
        iconPx = t.s(82);

        // Accent light that follows the focused app (sits over the static colour fields)
        accentG = new GradientDrawable();
        accentG.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        accentG.setGradientRadius(t.s(430));
        accentG.setColors(new int[]{0x550A84FF, 0x000A84FF});
        View glow = new View(a);
        glow.setBackground(accentG);
        FrameLayout.LayoutParams gl = new FrameLayout.LayoutParams(t.s(900), t.s(700));
        gl.leftMargin = t.s(640) - t.s(450);
        gl.topMargin = t.s(420) - t.s(350);
        root.addView(glow, gl);

        // Greeting, big thin clock, date (centred)
        greet = centerText(root, "", 15, 0xCCFFFFFF, Typeface.create("sans-serif-medium", Typeface.NORMAL), 58);
        greet.setLetterSpacing(0.35f);
        TextClock clock = new TextClock(a);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("H:mm");
        clock.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        clock.setTextColor(Color.WHITE);
        clock.setIncludeFontPadding(false);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.s(150));
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        cl.topMargin = t.s(84);
        root.addView(clock, cl);
        TextClock date = new TextClock(a);
        date.setFormat12Hour("EEEE, d MMMM");
        date.setFormat24Hour("EEEE, d MMMM");
        date.setTextColor(0xD9FFFFFF);
        date.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.s(21));
        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        dl.topMargin = t.s(256);
        root.addView(date, dl);

        // Glass card: Sleep (screen off, sound on)
        card = sleepCard();
        FrameLayout.LayoutParams kl = new FrameLayout.LayoutParams(t.s(452), t.s(108), Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        kl.topMargin = t.s(334);
        root.addView(card, kl);

        // Floating label above the focused dock icon
        label = new TextView(a);
        label.setTextColor(Color.WHITE);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.s(15));
        label.setPadding(t.s(14), t.s(6), t.s(14), t.s(6));
        GradientDrawable lb = new GradientDrawable();
        lb.setColor(0x59000000);
        lb.setStroke(Math.max(1, t.s(1)), 0x40FFFFFF);
        lb.setCornerRadius(t.s(99));
        label.setBackground(lb);
        label.setAlpha(0f);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(-2, -2);
        ll.topMargin = t.s(470);
        root.addView(label, ll);

        // Dock: glass pill holding the app slots, a divider, All apps and Settings
        FrameLayout pill = new FrameLayout(a);
        pill.setClipChildren(false);
        pill.setClipToPadding(false);
        GradientDrawable pb = new GradientDrawable();
        pb.setColor(0x1AFFFFFF);
        pb.setStroke(Math.max(1, t.s(1.2f)), 0x38FFFFFF);
        pb.setCornerRadius(t.s(28));
        pill.setBackground(pb);
        pill.setPadding(t.s(10), t.s(8), t.s(10), t.s(8));
        dock = new LinearLayout(a);
        dock.setClipChildren(false);
        dock.setClipToPadding(false);
        dock.setGravity(Gravity.BOTTOM);
        pill.addView(dock);
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        pl.topMargin = t.s(566);
        root.addView(pill, pl);
        allSlot = systemSlot("▦", "All apps", v -> a.openDrawer());
        gearSlot = systemSlot("⚙", "Settings", v -> a.showSettings());
    }

    // ------------------------------------------------------------------ content

    void render(List<Apps.App> home, String keepPkg) {
        apps = home;
        dock.removeAllViews();
        slots.clear();
        for (Apps.App app : home) slots.add(appSlot(app));
        for (View s : slots) dock.addView(s, new LinearLayout.LayoutParams(slotW, t.s(96)));
        View sep = new View(a);
        sep.setBackgroundColor(0x40FFFFFF);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(Math.max(1, t.s(1)), t.s(60));
        sp.leftMargin = t.s(8); sp.rightMargin = t.s(8); sp.bottomMargin = t.s(18);
        dock.addView(sep, sp);
        dock.addView(allSlot, new LinearLayout.LayoutParams(slotW, t.s(96)));
        dock.addView(gearSlot, new LinearLayout.LayoutParams(slotW, t.s(96)));
        List<View> all = new ArrayList<>(slots);
        all.add(allSlot);
        all.add(gearSlot);
        card.setNextFocusDownId(all.get(0).getId());
        for (View s : all) s.setNextFocusUpId(card.getId());
        focusedPkg = keepPkg;
        greet.setText(greeting());
    }

    void focusFirst() {
        View target = slots.isEmpty() ? allSlot : slots.get(0);
        if (focusedPkg != null) for (View s : slots) if (focusedPkg.equals(s.getTag())) target = s;
        target.requestFocus();
    }

    void refreshGreeting() { greet.setText(greeting()); }

    private static String greeting() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return (h < 5 ? "Good night" : h < 12 ? "Good morning" : h < 17 ? "Good afternoon" : h < 22 ? "Good evening" : "Good night")
                .toUpperCase(Locale.ROOT);
    }

    private View appSlot(Apps.App app) {
        FrameLayout slot = slotFrame();
        slot.setTag(app.pkg);
        ImageView icon = iconView(bake(app));
        slot.addView(icon, new FrameLayout.LayoutParams(iconPx, iconPx, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM));
        slot.setContentDescription(app.label);
        slot.setOnClickListener(v -> a.launch(app));
        slot.setLongClickable(true);
        slot.setOnLongClickListener(v -> { a.homeMenu(app); return true; });
        slot.setOnFocusChangeListener((v, has) -> {
            if (has) { focusedPkg = app.pkg; showLabel(v, app.label); setAccent(app.color); }
            magnify();
        });
        return slot;
    }

    private View systemSlot(String glyph, String name, View.OnClickListener click) {
        FrameLayout slot = slotFrame();
        ImageView icon = iconView(bakeSystem(glyph));
        slot.addView(icon, new FrameLayout.LayoutParams(iconPx, iconPx, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM));
        slot.setContentDescription(name);
        slot.setOnClickListener(click);
        slot.setOnFocusChangeListener((v, has) -> {
            if (has) { showLabel(v, name); setAccent(0xFF8C9BB8); }
            magnify();
        });
        return slot;
    }

    private FrameLayout slotFrame() {
        FrameLayout slot = new FrameLayout(a);
        slot.setId(View.generateViewId());
        slot.setClipChildren(false);
        slot.setClipToPadding(false); // the magnified icon grows above the slot
        slot.setFocusable(true);
        slot.setClickable(true);
        slot.setPadding(0, 0, 0, t.s(7));
        return slot;
    }

    private ImageView iconView(Bitmap b) {
        ImageView icon = new ImageView(a);
        icon.setImageBitmap(b);
        icon.setScaleType(ImageView.ScaleType.FIT_XY);
        icon.setPivotX(iconPx / 2f);
        icon.setPivotY(iconPx);
        return icon;
    }

    /** Focused icon 1.4x, neighbours 1.12x, the rest 1x; all back to 1x when the dock loses focus. */
    private void magnify() {
        List<View> all = new ArrayList<>(slots);
        all.add(null); // divider position
        all.add(allSlot);
        all.add(gearSlot);
        int fi = -1;
        for (int i = 0; i < all.size(); i++) if (all.get(i) != null && all.get(i).isFocused()) fi = i;
        for (int i = 0; i < all.size(); i++) {
            View s = all.get(i);
            if (s == null) continue;
            View icon = ((FrameLayout) s).getChildAt(0);
            int d = fi < 0 ? 9 : Math.abs(i - fi);
            float sc = d == 0 ? 1.4f : d == 1 ? 1.12f : 1f;
            float ty = d == 0 ? -t.s(16) : d == 1 ? -t.s(4) : 0;
            icon.animate().scaleX(sc).scaleY(sc).translationY(ty).setDuration(320).setInterpolator(ease).start();
        }
        if (fi < 0) label.animate().alpha(0f).setDuration(180).start();
    }

    private void showLabel(View slot, String text) {
        label.setText(text);
        label.post(() -> {
            int[] s = new int[2], r = new int[2];
            slot.getLocationInWindow(s);
            ((View) label.getParent()).getLocationInWindow(r);
            label.setTranslationX(s[0] - r[0] + slot.getWidth() / 2f - label.getWidth() / 2f);
            label.setTranslationY(t.s(6));
            label.animate().alpha(1f).translationY(0).setDuration(220).setInterpolator(ease).start();
        });
    }

    private void setAccent(int colour) {
        if (colorAnim != null) colorAnim.cancel();
        colorAnim = ValueAnimator.ofObject(new ArgbEvaluator(), accent, colour);
        colorAnim.setDuration(420);
        colorAnim.addUpdateListener(v -> {
            accent = (int) v.getAnimatedValue();
            int rgb = accent & 0x00FFFFFF;
            accentG.setColors(new int[]{rgb | 0x55000000, rgb});
        });
        colorAnim.start();
    }

    // ------------------------------------------------------------------ glass card

    private View sleepCard() {
        LinearLayout c = new LinearLayout(a);
        c.setId(View.generateViewId());
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(t.s(18), 0, t.s(22), 0);
        c.setFocusable(true);
        c.setClickable(true);
        c.setOnClickListener(v -> a.sleepNow());
        GradientDrawable n = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0x2EFFFFFF, 0x12FFFFFF});
        n.setCornerRadius(t.s(26));
        n.setStroke(Math.max(1, t.s(1.2f)), 0x40FFFFFF);
        GradientDrawable f = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0x4DFFFFFF, 0x24FFFFFF});
        f.setCornerRadius(t.s(26));
        f.setStroke(Math.max(1, t.s(2)), 0xE6FFFFFF);
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_focused}, f);
        sl.addState(new int[]{}, n);
        c.setBackground(sl);

        TextView orb = new TextView(a);
        orb.setText("☾");
        orb.setGravity(Gravity.CENTER);
        orb.setTextColor(0xFF2A1C00);
        orb.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.s(26));
        GradientDrawable ob = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFFFFD166, 0xFFC98A12});
        ob.setShape(GradientDrawable.OVAL);
        orb.setBackground(ob);
        c.addView(orb, new LinearLayout.LayoutParams(t.s(58), t.s(58)));

        LinearLayout texts = new LinearLayout(a);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(t.s(18), 0, 0, 0);
        TextView title = new TextView(a);
        title.setText("Sleep");
        title.setTextColor(Color.WHITE);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.s(21));
        TextView sub = new TextView(a);
        sub.setText("Screen off · sound keeps playing");
        sub.setTextColor(0xBFFFFFFF);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.s(15));
        texts.addView(title);
        texts.addView(sub);
        c.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView chev = new TextView(a);
        chev.setText("›");
        chev.setTextColor(0xB3FFFFFF);
        chev.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.s(30));
        c.addView(chev);

        c.setOnFocusChangeListener((v, has) -> {
            v.animate().scaleX(has ? 1.05f : 1f).scaleY(has ? 1.05f : 1f).translationY(has ? -t.s(5) : 0)
                    .setDuration(320).setInterpolator(ease).start();
            if (has) { setAccent(0xFFFFD166); label.animate().alpha(0f).setDuration(150).start(); }
        });
        return c;
    }

    private TextView centerText(FrameLayout root, String s, float size, int color, Typeface tf, float top) {
        TextView v = new TextView(a);
        v.setText(s);
        v.setTextColor(color);
        v.setTypeface(tf);
        v.setIncludeFontPadding(false);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.s(size));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        lp.topMargin = t.s(top);
        root.addView(v, lp);
        return v;
    }

    // ------------------------------------------------------------------ icon baking

    /** App icon on a rounded square tinted with the app's colour, flattened at magnified size. */
    private Bitmap bake(Apps.App app) {
        Bitmap b = baked.get(app.pkg);
        if (b != null) return b;
        int px = Math.round(iconPx * 1.4f);
        b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float r = px * 17f / 64f;
        Path clip = new Path();
        clip.addRoundRect(new RectF(0, 0, px, px), r, r, Path.Direction.CW);
        c.clipPath(clip);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        int col = app.color;
        p.setShader(new LinearGradient(0, 0, px, px, shade(col, 1.15f), shade(col, 0.5f), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, px, px, p);
        p.setShader(null);
        Bitmap src = app.icon != null ? app.icon : app.banner;
        if (src != null) {
            float pad = px * 0.12f;
            float avail = px - 2 * pad;
            float k = Math.min(avail / src.getWidth(), avail / src.getHeight());
            float dw = src.getWidth() * k, dh = src.getHeight() * k;
            c.drawBitmap(src, null, new RectF((px - dw) / 2f, (px - dh) / 2f, (px + dw) / 2f, (px + dh) / 2f), p);
        }
        baked.put(app.pkg, b);
        return b;
    }

    private Bitmap bakeSystem(String glyph) {
        int px = Math.round(iconPx * 1.4f);
        Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float r = px * 17f / 64f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, px, px, 0x3DFFFFFF, 0x14FFFFFF, Shader.TileMode.CLAMP));
        RectF box = new RectF(0, 0, px, px);
        c.drawRoundRect(box, r, r, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1, px / 64f));
        p.setColor(0x40FFFFFF);
        c.drawRoundRect(box, r, r, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.WHITE);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(px * 0.42f);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(glyph, px / 2f, px / 2f - (fm.ascent + fm.descent) / 2f, p);
        return b;
    }

    private static int shade(int c, float k) {
        return Color.rgb(Math.min(255, (int) (Color.red(c) * k)), Math.min(255, (int) (Color.green(c) * k)),
                Math.min(255, (int) (Color.blue(c) * k)));
    }
}
