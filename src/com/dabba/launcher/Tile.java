package com.dabba.launcher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.Locale;

/**
 * One app tile, drawn directly on the canvas (no child views), so a whole row is just a
 * handful of cheap draw calls. Focus animates scale/lift (GPU properties) plus a short
 * 0..1 "focus" progress used to blend colours.
 */
final class Tile extends View {

    private static final DecelerateInterpolator DECEL = new DecelerateInterpolator(1.6f);

    final Theme t;
    final boolean inDrawer;
    final int cardW, cardH;
    Apps.App app;

    private float f; // focus progress 0..1
    private ValueAnimator anim;
    private final RectF card = new RectF();
    private final RectF tmp = new RectF();
    private final Rect src = new Rect();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint img = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint label = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private Paint bannerPaint;
    private String labelText = "";
    private final float radius;

    Tile(Context c, Theme t, boolean inDrawer, int cardW, int cardH) {
        super(c);
        this.t = t;
        this.inDrawer = inDrawer;
        this.cardW = cardW;
        this.cardH = cardH;
        this.radius = t.s(t.radius);
        setFocusable(true);
        setClickable(true);
        setLongClickable(true);
        setOutlineProvider(null); // Z-ordering for the focused tile, but no shadow rendering cost
        card.set(0, 0, cardW, cardH);
        stroke.setStyle(Paint.Style.STROKE);
        label.setTypeface(t.labelFace);
        label.setTextAlign(Paint.Align.CENTER);
        label.setTextSize(t.s(inDrawer ? (t.monoLabels ? 11 : 14) : (t.monoLabels ? 12.5f : 17)));
        if (t.monoLabels) label.setLetterSpacing(t.upperLabels ? 0.18f : 0.05f);
        if (Theme.AURORA.equals(t.id)) {
            sheen.setShader(new LinearGradient(0, 0, cardW * 0.55f, cardH * 0.55f, 0x38FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        }
        setPivotX(cardW / 2f);
        setPivotY(cardH / 2f);
    }

    /** Any fading is applied per draw call, never via an off-screen copy of the tile. */
    @Override public boolean hasOverlappingRendering() { return false; }

    int labelSpace() {
        if (t.labelInside) return 0;
        if (inDrawer) return t.s(30);
        return t.s(t.labelSpace);
    }

    void bind(Apps.App a) {
        app = a;
        String l = a.label;
        if (t.upperLabels) l = l.toUpperCase(Locale.ROOT);
        float maxW = cardW - t.s(8);
        labelText = TextUtils.ellipsize(l, label, maxW, TextUtils.TruncateAt.END).toString();
        setContentDescription(a.label);
        int glowColor = t.glow == 1 ? a.color : t.glow;
        if (t.glow != 0) {
            float r = cardW * 0.78f;
            glowPaint.setShader(new RadialGradient(cardW / 2f, cardH * 0.62f, r,
                    (glowColor & 0x00FFFFFF) | 0xAA000000, glowColor & 0x00FFFFFF, Shader.TileMode.CLAMP));
        }
        bannerPaint = null;
        boolean useBanner = a.banner != null && (t.banners || a.icon == null);
        if (useBanner) {
            bannerPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            BitmapShader sh = new BitmapShader(a.banner, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix m = new Matrix();
            float bw = a.banner.getWidth(), bh = a.banner.getHeight();
            if (t.banners) { // cover the whole card
                float k = Math.max(cardW / bw, cardH / bh);
                m.setScale(k, k);
                m.postTranslate((cardW - bw * k) / 2f, (cardH - bh * k) / 2f);
            } else { // fit inside a square card without cropping the logo
                float k = Math.min(cardW * 0.88f / bw, cardH * 0.88f / bh);
                m.setScale(k, k);
                m.postTranslate((cardW - bw * k) / 2f, (cardH - bh * k) / 2f);
            }
            sh.setLocalMatrix(m);
            bannerPaint.setShader(sh);
        }
        invalidate();
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(cardW, cardH + labelSpace());
    }

    @Override protected void onFocusChanged(boolean focused, int dir, Rect prev) {
        super.onFocusChanged(focused, dir, prev);
        float s = focused ? (inDrawer ? Math.min(t.focusScale, 1.08f) : t.focusScale) : 1f;
        float lift = focused ? t.s(inDrawer ? t.focusLift * 0.5f : t.focusLift) : 0f;
        animate().scaleX(s).scaleY(s).translationY(lift).setDuration(160).setInterpolator(DECEL).start();
        setTranslationZ(focused ? 1f : 0f);
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(f, focused ? 1f : 0f);
        anim.setDuration(160);
        anim.setInterpolator(DECEL);
        anim.addUpdateListener(v -> { f = (float) v.getAnimatedValue(); invalidate(); });
        anim.start();
    }

    @Override protected void onDraw(Canvas c) {
        if (app == null) return;
        boolean paper = Theme.PAPER.equals(t.id), neon = Theme.NEON.equals(t.id);

        // Glow under the card
        if (t.glow != 0 && f > 0.01f) {
            glowPaint.setAlpha((int) (255 * f));
            c.drawCircle(cardW / 2f, cardH * 0.62f, cardW * 0.78f, glowPaint);
        }
        if (neon && f > 0.01f) { // outer pink ring
            stroke.setColor(t.accent);
            stroke.setAlpha((int) (255 * f));
            stroke.setStrokeWidth(t.s(2));
            float o = t.s(3);
            tmp.set(-o, -o, cardW + o, cardH + o);
            c.drawRoundRect(tmp, radius + o, radius + o, stroke);
        }

        // Card
        fill.setColor(lerp(t.cardColor, t.cardFocusColor, f));
        c.drawRoundRect(card, radius, radius, fill);

        // Artwork
        float iconCy = paper ? cardH * 0.42f : cardH / 2f;
        if (bannerPaint != null) {
            c.drawRoundRect(card, radius, radius, bannerPaint);
        } else if (app.icon != null) {
            float size = cardH * t.iconFrac;
            float iw = app.icon.getWidth(), ih = app.icon.getHeight();
            float k = Math.min(size / iw, size / ih);
            tmp.set(cardW / 2f - iw * k / 2, iconCy - ih * k / 2, cardW / 2f + iw * k / 2, iconCy + ih * k / 2);
            src.set(0, 0, app.icon.getWidth(), app.icon.getHeight());
            c.drawBitmap(app.icon, src, tmp, img);
        }
        if (Theme.AURORA.equals(t.id)) c.drawRoundRect(card, radius, radius, sheen);

        // Border
        int sw = Math.round(t.s(t.strokeW) + (t.s(t.focusStrokeW) - t.s(t.strokeW)) * f);
        int sc = lerp(t.stroke, t.focusStroke, f);
        if (sw > 0 && Color.alpha(sc) > 0) {
            stroke.setColor(sc);
            stroke.setStrokeWidth(sw);
            float h = sw / 2f;
            tmp.set(h, h, cardW - h, cardH - h);
            c.drawRoundRect(tmp, radius - h, radius - h, stroke);
        }

        // Paper: red dot on the focused card
        if (paper && f > 0.5f) {
            fill.setColor(t.accent);
            c.drawCircle(cardW - t.s(20), t.s(20), t.s(5), fill);
        }

        // Label
        int lc;
        if (inDrawer && !t.labelInside) lc = lerp(withAlpha(t.ink, 0xB0), t.ink, f);
        else lc = lerp(t.labelColor, t.labelFocusColor, f);
        if (Color.alpha(lc) > 4 && !(t.banners && !inDrawer)) {
            label.setColor(lc);
            float y = t.labelInside ? cardH - t.s(inDrawer ? 12 : 16) : cardH + labelSpace() * 0.72f;
            c.drawText(labelText, cardW / 2f, y, label);
        }
    }

    private static int withAlpha(int c, int a) { return (c & 0x00FFFFFF) | (a << 24); }

    static int lerp(int a, int b, float f) {
        if (f <= 0) return a;
        if (f >= 1) return b;
        int aa = Color.alpha(a), ar = Color.red(a), ag = Color.green(a), ab = Color.blue(a);
        return Color.argb(Math.round(aa + (Color.alpha(b) - aa) * f), Math.round(ar + (Color.red(b) - ar) * f),
                Math.round(ag + (Color.green(b) - ag) * f), Math.round(ab + (Color.blue(b) - ab) * f));
    }
}
