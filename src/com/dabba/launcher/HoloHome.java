package com.dabba.launcher;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * "Holo Ring" home: a sci-fi HUD with your apps on a curved 3D carousel over a starfield,
 * tinted in the selected app's colour. Design adapted from Lite Home's Holo Ring theme
 * (github.com/imsks/Unbloat-Your-TV, MIT licence); rewritten here for this launcher.
 *
 * Speed: the starfield/brackets are a pre-painted bitmap, the carousel only animates view
 * transforms (translation/scale/rotation/alpha), and nothing animates while you're idle.
 */
final class HoloHome {

    private static final float STEP = 28f;
    private static final int CYAN = 0xFF7FE3FF;

    private final MainActivity a;
    private final Theme t;
    private final DecelerateInterpolator ease = new DecelerateInterpolator(2f);
    private final FrameLayout ring;
    private final android.widget.ImageView tintView, floorView, glowView;
    private static final java.util.Map<Integer, Bitmap> glowCache = new java.util.HashMap<>();
    private final TextView title, hint;
    final TextView allChip;
    private final List<Card> cards = new ArrayList<>();
    private List<Apps.App> apps = new ArrayList<>();
    private int idx;
    private int accent = CYAN;
    private ValueAnimator colorAnim;

    HoloHome(MainActivity a, FrameLayout root, Theme t) {
        this.a = a;
        this.t = t;
        android.graphics.Typeface orb = Theme.orbitron(a), mono = Theme.mono(a);

        // Colour light: a soft tint, a glow behind the card, and an elliptical "floor" glow.
        // Each is a tiny pre-coloured radial bitmap stretched by the GPU (a texture lookup), which is
        // far cheaper on this TV than computing a large gradient for every pixel on every frame.
        tintView = glowImage();
        root.addView(tintView, centered(t.s(980), t.s(600), 640, 310));
        floorView = glowImage();
        root.addView(floorView, centered(t.s(980), t.s(170), 640, 420));
        glowView = glowImage();
        root.addView(glowView, centered(t.s(620), t.s(440), 640, 313));

        // Top bar: system label, glowing clock, date
        TextView sys = text(a, "DABBA//HOME   ·   SYS ONLINE", 13, 0xFF9FB4C8, mono);
        sys.setLetterSpacing(0.25f);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-2, -2);
        sl.leftMargin = t.s(76); sl.topMargin = t.s(58);
        root.addView(sys, sl);

        TextClock clock = new TextClock(a);
        clock.setFormat12Hour("hh:mm");
        clock.setFormat24Hour("HH:mm");
        clock.setTypeface(orb, android.graphics.Typeface.BOLD);
        clock.setTextColor(Color.WHITE);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.s(34));
        clock.setLetterSpacing(0.08f);
        clock.setShadowLayer(t.s(12), 0, 0, 0x9978DCFF);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        cl.topMargin = t.s(44);
        root.addView(clock, cl);

        TextClock date = new TextClock(a);
        date.setFormat12Hour("EEEE d MMMM");
        date.setFormat24Hour("EEEE d MMMM");
        date.setAllCaps(true);
        date.setTypeface(mono);
        date.setLetterSpacing(0.25f);
        date.setTextColor(0xFF9FB4C8);
        date.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.s(13));
        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.TOP);
        dl.rightMargin = t.s(76); dl.topMargin = t.s(58);
        root.addView(date, dl);

        // The carousel. One focusable view takes left/right itself and moves the cards.
        ring = new FrameLayout(a);
        ring.setClipChildren(false);
        ring.setFocusable(true);
        ring.setClickable(true);
        ring.setLongClickable(true);
        ring.setOnClickListener(v -> { if (idx < apps.size()) a.launch(apps.get(idx)); });
        ring.setOnLongClickListener(v -> { if (idx < apps.size()) a.homeMenu(apps.get(idx)); return true; });
        ring.setOnKeyListener((v, code, e) -> {
            if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (e.getAction() == KeyEvent.ACTION_DOWN) move(code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                return true;
            }
            return false;
        });
        ring.setOnFocusChangeListener((v, has) -> {
            arrange(true);
            if (has && idx < apps.size()) showTitle(apps.get(idx).label, "Press OK to launch", apps.get(idx).color);
        });
        FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(-1, t.s(260));
        rl.topMargin = t.s(313 - 130);
        root.addView(ring, rl);

        // Big spaced title + hint
        title = text(a, "", 54, Color.WHITE, orb);
        title.setTypeface(orb, android.graphics.Typeface.BOLD);
        title.setLetterSpacing(0.3f);
        title.setGravity(Gravity.CENTER);
        title.setSingleLine(true);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-1, t.s(80));
        tl.topMargin = t.s(428);
        root.addView(title, tl);
        hint = text(a, "", 14, 0xCC9FB4C8, mono);
        hint.setLetterSpacing(0.3f);
        hint.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(-1, t.s(24));
        hl.topMargin = t.s(518);
        root.addView(hint, hl);

        // HUD chips
        LinearLayout chips = new LinearLayout(a);
        chips.setGravity(Gravity.CENTER);
        TextView sleep = chip("☾  SLEEP", 0xFFFFD166, "Sleep", "Screen off · sound keeps playing", v -> a.sleepNow());
        allChip = chip("▦  ALL APPS", CYAN, "All apps", "Every app on this TV", v -> a.openDrawer());
        TextView menu = chip("⚙  MENU", CYAN, "Menu", "Theme · settings · phone remote", v -> a.showSettings());
        chips.addView(sleep);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-2, -2);
        gap.leftMargin = t.s(16);
        chips.addView(allChip, gap);
        LinearLayout.LayoutParams gap2 = new LinearLayout.LayoutParams(-2, -2);
        gap2.leftMargin = t.s(16);
        chips.addView(menu, gap2);
        FrameLayout.LayoutParams chl = new FrameLayout.LayoutParams(-1, -2);
        chl.topMargin = t.s(586);
        root.addView(chips, chl);
        allChip.setId(View.generateViewId());
        int ringId = View.generateViewId();
        ring.setId(ringId);
        ring.setNextFocusDownId(allChip.getId());
        sleep.setNextFocusUpId(ringId);
        allChip.setNextFocusUpId(ringId);
        menu.setNextFocusUpId(ringId);
    }

    // ------------------------------------------------------------------ content

    void render(List<Apps.App> home, String keepPkg) {
        apps = home;
        ring.removeAllViews();
        cards.clear();
        int w = t.s(310), h = t.s(172);
        for (int i = 0; i < home.size(); i++) {
            Card c = new Card(a, t, home.get(i), i, w, h);
            cards.add(c);
            ring.addView(c, new FrameLayout.LayoutParams(w, h, Gravity.CENTER));
        }
        idx = 0;
        if (keepPkg != null) for (int i = 0; i < home.size(); i++) if (home.get(i).pkg.equals(keepPkg)) idx = i;
        arrange(false);
        if (!home.isEmpty()) setAccent(home.get(idx).color, false);
    }

    void focusFirst() {
        ring.requestFocus();
        if (idx < apps.size()) showTitle(apps.get(idx).label, "Press OK to launch", apps.get(idx).color);
    }

    String focusedPkg() { return idx < apps.size() ? apps.get(idx).pkg : null; }

    private void move(int delta) {
        int next = Math.max(0, Math.min(apps.size() - 1, idx + delta));
        if (next == idx) return;
        idx = next;
        arrange(true);
        Apps.App app = apps.get(idx);
        showTitle(app.label, "Press OK to launch", app.color);
    }

    /** Places the cards on an arc around a centre behind the screen (perspective via scale). */
    private void arrange(boolean animate) {
        boolean on = ring.isFocused();
        float r = t.s(600), p = t.s(1000);
        for (int i = 0; i < cards.size(); i++) {
            Card v = cards.get(i);
            int d = i - idx;
            double rad = Math.toRadians(d * STEP);
            float depth = (float) (r * (1 - Math.cos(rad)));
            float proj = p / (p + depth);
            float s = proj * (d == 0 ? 1.06f : 0.84f);
            float tx = (float) (r * Math.sin(rad)) * proj;
            int ad = Math.abs(d);
            float alpha = ad == 0 ? 1f : ad == 1 ? 0.55f : ad == 2 ? 0.22f : 0f;
            v.setTranslationZ(-depth);
            v.setVisibility(alpha > 0 || animate ? View.VISIBLE : View.INVISIBLE);
            v.setFocusState(d == 0 && on);
            if (animate) {
                v.animate().translationX(tx).scaleX(s).scaleY(s).rotationY(-d * STEP * 0.9f).alpha(alpha)
                        .setDuration(420).setInterpolator(ease)
                        .withEndAction(() -> { if (v.getAlpha() == 0f) v.setVisibility(View.INVISIBLE); }).start();
            } else {
                v.animate().cancel();
                v.setTranslationX(tx); v.setScaleX(s); v.setScaleY(s); v.setRotationY(-d * STEP * 0.9f); v.setAlpha(alpha);
            }
        }
        if (idx < apps.size()) setAccent(apps.get(idx).color, animate);
        glowView.animate().alpha(on ? 1f : 0.35f).setDuration(300).start();
    }

    private void showTitle(String name, String sub, int colour) {
        String up = name.toUpperCase(Locale.ROOT);
        if (!up.contentEquals(title.getText())) {
            title.setText(up);
            title.setAlpha(0f);
            title.setTranslationY(t.s(12));
            title.animate().alpha(1f).translationY(0).setDuration(320).setInterpolator(ease).start();
        }
        title.setShadowLayer(t.s(16), 0, 0, (colour & 0x00FFFFFF) | 0xCC000000);
        hint.setText("▸  " + sub.toUpperCase(Locale.ROOT) + "  ◂");
    }

    /** Swap the three glow images to the app's colour (no per-frame gradient work). */
    private void setAccent(int colour, boolean animate) {
        if (colour == accent && tintView.getDrawable() != null) return;
        accent = colour;
        tintView.setImageBitmap(glowBitmap(colour, 0x59));
        glowView.setImageBitmap(glowBitmap(colour, 0x8C));
        floorView.setImageBitmap(glowBitmap(colour, 0x80));
        if (animate) { // a gentle swell instead of animating the colour itself
            tintView.setAlpha(0.6f);
            tintView.animate().alpha(1f).setDuration(380).start();
        }
    }

    // ------------------------------------------------------------------ helpers

    private android.widget.ImageView glowImage() {
        android.widget.ImageView v = new android.widget.ImageView(a);
        v.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
        return v;
    }

    /** 48x48 radial falloff in the given colour; stretched to size, bilinear filtering keeps it smooth. */
    private static Bitmap glowBitmap(int colour, int alpha) {
        int key = (colour & 0x00FFFFFF) | (alpha << 24);
        Bitmap b = glowCache.get(key);
        if (b != null) return b;
        int n = 48;
        b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        int rgb = colour & 0x00FFFFFF;
        p.setShader(new android.graphics.RadialGradient(n / 2f, n / 2f, n / 2f,
                new int[]{rgb | (alpha << 24), rgb | ((alpha / 3) << 24), rgb},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, n, n, p);
        if (glowCache.size() > 60) glowCache.clear();
        glowCache.put(key, b);
        return b;
    }

    private FrameLayout.LayoutParams centered(int w, int h, float cx, float cy) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.leftMargin = t.s(cx) - w / 2;
        lp.topMargin = t.s(cy) - h / 2;
        return lp;
    }

    private TextView text(MainActivity c, String s, float size, int color, android.graphics.Typeface tf) {
        TextView v = new TextView(c);
        v.setText(s);
        v.setTextColor(color);
        v.setTypeface(tf);
        v.setIncludeFontPadding(false);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.s(size));
        return v;
    }

    /** Cut-corner HUD button: outlined normally, filled with the accent when focused. */
    private TextView chip(String label, int accentColor, String name, String sub, View.OnClickListener click) {
        TextView v = text(a, label, 14, 0, Theme.mono(a));
        v.setLetterSpacing(0.2f);
        v.setGravity(Gravity.CENTER);
        v.setPadding(t.s(22), t.s(12), t.s(22), t.s(12));
        v.setFocusable(true);
        v.setClickable(true);
        v.setOnClickListener(click);
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_focused}, new CutCorner(accentColor, accentColor, t.s(8), t.s(1.5f)));
        sl.addState(new int[]{}, new CutCorner(0x660A1E32, (accentColor & 0x00FFFFFF) | 0x80000000, t.s(8), t.s(1.5f)));
        v.setBackground(sl);
        v.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_focused}, {}},
                new int[]{0xFF02121C, Tile.lerp(accentColor, Color.WHITE, 0.35f)}));
        v.setOnFocusChangeListener((x, has) -> {
            x.animate().translationY(has ? -t.s(3) : 0).setDuration(200).setInterpolator(ease).start();
            if (has) showTitle(name, sub, accentColor);
        });
        return v;
    }

    /** Rectangle with two cut corners (top-left, bottom-right), like a HUD panel. */
    static final class CutCorner extends Drawable {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float cut;
        private final Path path = new Path();

        CutCorner(int fillColor, int lineColor, float cut, float stroke) {
            this.cut = cut;
            fill.setColor(fillColor);
            line.setColor(lineColor);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(stroke);
        }

        @Override protected void onBoundsChange(Rect b) {
            float h = line.getStrokeWidth() / 2f;
            path.reset();
            path.moveTo(b.left + cut, b.top + h);
            path.lineTo(b.right - h, b.top + h);
            path.lineTo(b.right - h, b.bottom - cut);
            path.lineTo(b.right - cut, b.bottom - h);
            path.lineTo(b.left + h, b.bottom - h);
            path.lineTo(b.left + h, b.top + cut);
            path.close();
        }

        @Override public void draw(Canvas c) { c.drawPath(path, fill); c.drawPath(path, line); }
        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** One carousel card: tinted glass panel, app art, faint scanlines and a "01 // APP" tag. */
    static final class Card extends View {
        private static Bitmap scan;
        private final Theme t;
        private final Apps.App app;
        private final int w, h;
        private final RectF box = new RectF(), inner = new RectF();
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG),
                art = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), lines = new Paint();
        private final TextPaint tag = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final String tagText;
        private float tagAlpha;
        private boolean focused;

        Card(MainActivity c, Theme t, Apps.App app, int index, int w, int h) {
            super(c);
            this.t = t;
            this.app = app;
            this.w = w;
            this.h = h;
            setOutlineProvider(null);
            setCameraDistance(12000 * c.getResources().getDisplayMetrics().density);
            box.set(0, 0, w, h);
            int col = app.color;
            bg.setShader(new LinearGradient(0, 0, w, h, (col & 0x00FFFFFF) | 0x55000000, 0xE6060A16, Shader.TileMode.CLAMP));
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(t.s(1.5f));
            stroke.setColor((col & 0x00FFFFFF) | 0xC8000000);
            Bitmap src = app.banner != null ? app.banner : app.icon;
            if (src != null) {
                BitmapShader sh = new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                Matrix m = new Matrix();
                float bw = src.getWidth(), bh = src.getHeight();
                float inset = t.s(3);
                if (app.banner != null) { // cover the card
                    float k = Math.max((float) w / bw, (float) h / bh);
                    m.setScale(k, k);
                    m.postTranslate((w - bw * k) / 2f, (h - bh * k) / 2f);
                } else { // icon: fit with breathing room
                    float k = Math.min((w - t.s(60)) / bw, (h - t.s(60)) / bh);
                    m.setScale(k, k);
                    m.postTranslate((w - bw * k) / 2f, (h - bh * k) / 2f);
                }
                sh.setLocalMatrix(m);
                art.setShader(sh);
            }
            if (scan == null) {
                scan = Bitmap.createBitmap(1, 3, Bitmap.Config.ARGB_8888);
                scan.setPixel(0, 0, 0x18000000);
            }
            lines.setShader(new BitmapShader(scan, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
            tag.setTypeface(Theme.mono(c));
            tag.setTextSize(t.s(12));
            tag.setLetterSpacing(0.25f);
            tag.setColor(Tile.lerp(col | 0xFF000000, Color.WHITE, 0.4f));
            tagText = String.format(Locale.ROOT, "%02d // APP", index + 1);
            setPivotX(w / 2f);
            setPivotY(h / 2f);
        }

        void setFocusState(boolean f) {
            if (f == focused) return;
            focused = f;
            ValueAnimator va = ValueAnimator.ofFloat(tagAlpha, f ? 1f : 0f);
            va.setDuration(260);
            va.addUpdateListener(x -> { tagAlpha = (float) x.getAnimatedValue(); invalidate(); });
            va.start();
        }

        /** Fade side cards by fading each draw directly, not via an off-screen copy of the card. */
        @Override public boolean hasOverlappingRendering() { return false; }

        @Override protected void onDraw(Canvas c) {
            float r = t.s(10);
            boolean banner = app.banner != null && art.getShader() != null;
            if (banner) {
                c.drawRoundRect(box, r, r, art); // the banner covers the whole card: no hidden fill underneath
            } else {
                c.drawRoundRect(box, r, r, bg);
                if (art.getShader() != null) c.drawRoundRect(box, r, r, art);
            }
            if (focused) c.drawRoundRect(box, r, r, lines); // scanlines only on the selected card
            c.drawRoundRect(box, r, r, stroke);
            if (tagAlpha > 0.01f) {
                tag.setAlpha((int) (255 * tagAlpha));
                c.drawText(tagText, 0, -t.s(12), tag);
            }
        }
    }
}
