package com.dabba.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

/**
 * Look-and-feel of one theme. All sizes are in "design pixels" for a 1280x720 screen
 * and are scaled to the real screen with {@link #s(float)}.
 */
final class Theme {

    static final String AURORA = "aurora", NEON = "neon", CINEMA = "cinema", PAPER = "paper",
            HOLO = "holo", GLASS = "glass";
    static final String[] IDS = {AURORA, NEON, CINEMA, PAPER, HOLO, GLASS};
    static final String[] NAMES = {"Aurora Glass", "Neon Arcade", "Cinema", "Paper Dot", "Holo Ring", "Liquid Glass"};

    /** Themes with their own home layout (not the classic clock + row + All apps button). */
    boolean customHome() { return HOLO.equals(id) || GLASS.equals(id); }

    // Fonts for Holo Ring (both SIL Open Font License, see assets/fonts/OFL-*.txt)
    private static Typeface orbitron, shareTechMono;

    static Typeface orbitron(android.content.Context c) {
        if (orbitron == null) {
            try { orbitron = Typeface.createFromAsset(c.getAssets(), "fonts/Orbitron.ttf"); }
            catch (Exception e) { orbitron = Typeface.create("sans-serif-condensed", Typeface.BOLD); }
        }
        return orbitron;
    }

    static Typeface mono(android.content.Context c) {
        if (shareTechMono == null) {
            try { shareTechMono = Typeface.createFromAsset(c.getAssets(), "fonts/ShareTechMono.ttf"); }
            catch (Exception e) { shareTechMono = Typeface.MONOSPACE; }
        }
        return shareTechMono;
    }

    final String id;
    final float k; // screen px per design px

    // Home row tiles
    int tileW, tileH, radius, gap, rowTop, labelSpace;
    boolean banners;          // use wide app banners (Cinema)
    boolean labelInside;      // label drawn inside the card (Paper)
    boolean labelOnFocusOnly; // label appears only on the focused tile
    float focusScale, focusLift;
    int cardColor, cardFocusColor, stroke, strokeW, focusStroke, focusStrokeW;
    int labelColor, labelFocusColor;
    int glow;                 // 0 = none, 1 = app colour glow, other = fixed glow colour
    float iconFrac;           // icon size relative to card height

    // Text
    int ink, muted, accent;
    Typeface clockFace, bodyFace, labelFace;
    boolean upperLabels, monoLabels;

    // Drawer
    int drawerTileH, drawerCols, drawerBg;

    Theme(String id, int screenW) {
        this.id = id;
        this.k = screenW / 1280f;
        Typeface light = Typeface.create("sans-serif-light", Typeface.NORMAL);
        Typeface regular = Typeface.create("sans-serif", Typeface.NORMAL);
        Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        Typeface mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);
        Typeface monoReg = Typeface.MONOSPACE;
        bodyFace = regular;
        labelFace = regular;
        drawerCols = 6;
        drawerTileH = 120;
        labelSpace = 40;
        iconFrac = 0.46f;
        switch (id) {
            case NEON:
                tileW = 150; tileH = 150; radius = 10; gap = 22; rowTop = 440;
                focusScale = 1.16f; focusLift = -10;
                cardColor = 0xD9140626; cardFocusColor = 0xF01A0833;
                stroke = 0x59B9A8FF; strokeW = 2; focusStroke = Color.WHITE; focusStrokeW = 2;
                labelColor = 0x0000F0FF; labelFocusColor = 0xFF00F0FF; labelOnFocusOnly = true;
                glow = 0xFFFF4FD8;
                ink = 0xFFF5F3FF; muted = 0xFFB9A8FF; accent = 0xFFFF4FD8;
                clockFace = mono; labelFace = mono; upperLabels = true; monoLabels = true;
                drawerTileH = 112; drawerBg = 0xFF0B0216;
                break;
            case CINEMA:
                tileW = 232; tileH = 130; radius = 10; gap = 18; rowTop = 520; labelSpace = 0;
                banners = true; focusScale = 1.10f; focusLift = 0; iconFrac = 0.56f;
                cardColor = 0xFF1C1C1C; cardFocusColor = 0xFF262626;
                stroke = 0; strokeW = 0; focusStroke = Color.WHITE; focusStrokeW = 4;
                labelColor = 0xB3FFFFFF; labelFocusColor = Color.WHITE;
                ink = Color.WHITE; muted = 0xB3FFFFFF; accent = 0xFFFFD166;
                clockFace = medium; drawerCols = 5; drawerTileH = 118; drawerBg = 0xFF050505;
                break;
            case PAPER:
                tileW = 172; tileH = 172; radius = 22; gap = 20; rowTop = 380; labelSpace = 0;
                labelInside = true; focusScale = 1f; focusLift = -14; iconFrac = 0.42f;
                cardColor = 0xFFFBFAF7; cardFocusColor = 0xFF141414;
                stroke = 0x1A141414; strokeW = 2; focusStroke = 0xFF141414; focusStrokeW = 2;
                labelColor = 0xFF333333; labelFocusColor = Color.WHITE;
                ink = 0xFF141414; muted = 0xFF555555; accent = 0xFFE2231A;
                clockFace = monoReg; labelFace = monoReg; upperLabels = true; monoLabels = true;
                drawerBg = 0xFFEFEEE9;
                break;
            case HOLO: // HUD-style drawer tiles; the home screen itself is HoloHome
                tileW = 232; tileH = 128; radius = 10; gap = 22; rowTop = 0;
                focusScale = 1.08f; focusLift = 0;
                cardColor = 0xCC08101E; cardFocusColor = 0xE6102036;
                stroke = 0x557FE3FF; strokeW = 2; focusStroke = 0xFF7FE3FF; focusStrokeW = 2;
                labelColor = 0xB37FE3FF; labelFocusColor = 0xFFFFFFFF;
                glow = 1; ink = 0xFFE8F6FF; muted = 0xFF9FB4C8; accent = 0xFF7FE3FF;
                clockFace = mono; labelFace = mono; upperLabels = true; monoLabels = true;
                drawerTileH = 110; drawerBg = 0xFF050A14;
                break;
            case GLASS: // glass drawer tiles; the home screen itself is GlassHome
                tileW = 168; tileH = 168; radius = 24; gap = 22; rowTop = 0;
                focusScale = 1.1f; focusLift = -6;
                cardColor = 0x1FFFFFFF; cardFocusColor = 0x38FFFFFF;
                stroke = 0x33FFFFFF; strokeW = 2; focusStroke = 0xF2FFFFFF; focusStrokeW = 3;
                labelColor = 0xB3FFFFFF; labelFocusColor = Color.WHITE;
                glow = 1; ink = Color.WHITE; muted = 0xCCFFFFFF; accent = 0xFF0A84FF;
                clockFace = Typeface.create("sans-serif-thin", Typeface.NORMAL); labelFace = medium;
                drawerTileH = 120; drawerBg = 0xFF08090F;
                break;
            default: // AURORA
                tileW = 168; tileH = 168; radius = 34; gap = 26; rowTop = 360;
                focusScale = 1.14f; focusLift = -6;
                cardColor = 0x1AFFFFFF; cardFocusColor = 0x33FFFFFF;
                stroke = 0x29FFFFFF; strokeW = 2; focusStroke = 0xE6FFFFFF; focusStrokeW = 3;
                labelColor = 0x00FFFFFF; labelFocusColor = Color.WHITE; labelOnFocusOnly = true;
                glow = 1;
                ink = Color.WHITE; muted = 0xBFFFFFFF; accent = 0xFF5865F2;
                clockFace = light; labelFace = medium;
                drawerBg = 0xFF0A0D1A;
        }
    }

    boolean dark() { return !PAPER.equals(id); }

    int s(float designPx) { return Math.round(designPx * k); }

    // ------------------------------------------------------------------ backgrounds

    /** Paints the full-screen background once; the result is reused, never redrawn per frame. */
    Bitmap paintBackground(int w, int h) {
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(bm);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        float sx = w / 1280f, sy = h / 720f;
        switch (id) {
            case NEON: {
                p.setShader(new LinearGradient(0, 0, 0, h, new int[]{0xFF07020F, 0xFF12051F, 0xFF1A0630},
                        new float[]{0, .55f, 1}, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, p);
                radial(c, p, 640 * sx, 520 * sy, 520 * sx, 0x47FF00C8);
                // Striped sunset
                float cx = 640 * sx, cy = 370 * sy, r = 120 * sx;
                // Striped sunset: a half sun whose gaps let the sky show through
                float horizon = 430 * sy, bottom = h;
                float sunBottom = horizon - 2;
                Path sun = new Path();
                sun.addCircle(cx, cy, r, Path.Direction.CW);
                c.save();
                c.clipPath(sun);
                c.clipRect(cx - r, cy - r, cx + r, sunBottom);
                p.setShader(new LinearGradient(0, cy - r, 0, sunBottom, 0xFFFFD25A, 0xFFFF2D95, Shader.TileMode.CLAMP));
                p.setAlpha(150);
                // Draw the sun as bands with growing gaps toward the bottom
                float y0 = cy - r, band = (sunBottom - y0);
                float y = y0;
                for (int i = 0; y < sunBottom; i++) {
                    float frac = (y - y0) / band;
                    float gap = frac < 0.45f ? 0 : r * (0.012f + 0.03f * (frac - 0.45f) * 2f);
                    float hgt = frac < 0.45f ? band * 0.45f : r * 0.09f;
                    c.drawRect(cx - r, y, cx + r, Math.min(sunBottom, y + hgt), p);
                    y += hgt + gap;
                    if (i > 60) break;
                }
                p.setShader(null);
                p.setAlpha(255);
                c.restore();
                // Perspective grid floor, fading in from the horizon (no hard edge)
                p.setStrokeWidth(Math.max(1, 1.6f * sx));
                for (int i = 0; i < 14; i++) {
                    float tt = i / 13f;
                    float gy = horizon + (bottom - horizon) * tt * tt;
                    p.setColor(0xFFFF00C8);
                    p.setAlpha((int) (20 + 150 * tt));
                    c.drawLine(0, gy, w, gy, p);
                }
                p.setShader(new LinearGradient(0, horizon, 0, bottom, 0x0000F0FF, 0x9900F0FF, Shader.TileMode.CLAMP));
                for (int i = -16; i <= 16; i++) {
                    c.drawLine(cx + i * 6 * sx, horizon, cx + i * 120 * sx, bottom, p);
                }
                p.setShader(null);
                break;
            }
            case CINEMA:
                c.drawColor(Color.BLACK);
                break;
            case HOLO: {
                // Deep space: dark gradient, a fixed starfield, soft vignette and HUD corner brackets.
                p.setShader(new RadialGradient(w / 2f, h * 0.45f, w * 0.75f, 0xFF0B1424, 0xFF02040A, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, p);
                p.setShader(null);
                java.util.Random rnd = new java.util.Random(7);
                for (int i = 0; i < 260; i++) {
                    float x = rnd.nextFloat() * w, y = rnd.nextFloat() * h;
                    float r = (rnd.nextFloat() < 0.85f ? 0.8f : 1.6f) * sx;
                    p.setColor(rnd.nextFloat() < 0.2f ? 0xFF9FDBFF : Color.WHITE);
                    p.setAlpha(60 + rnd.nextInt(170));
                    c.drawCircle(x, y, r, p);
                }
                p.setAlpha(255);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1, 2 * sx));
                p.setColor(0xB37FE3FF);
                float m = 26 * sx, L = 40 * sx;
                Path br = new Path();
                br.moveTo(m, m + L); br.lineTo(m, m); br.lineTo(m + L, m);
                br.moveTo(w - m - L, m); br.lineTo(w - m, m); br.lineTo(w - m, m + L);
                br.moveTo(m, h - m - L); br.lineTo(m, h - m); br.lineTo(m + L, h - m);
                br.moveTo(w - m - L, h - m); br.lineTo(w - m, h - m); br.lineTo(w - m, h - m - L);
                c.drawPath(br, p);
                p.setStyle(Paint.Style.FILL);
                break;
            }
            case GLASS: {
                // Calm colour fields under glass (static; the accent glow on top follows the focused app).
                c.drawColor(0xFF07080D);
                radial(c, p, 0.38f * w, 0.30f * h, 0.48f * w, 0x99B4141E);
                radial(c, p, 0.72f * w, 0.48f * h, 0.42f * w, 0x806D3BD6);
                radial(c, p, 0.98f * w, 0.98f * h, 0.38f * w, 0x660E8C8C);
                radial(c, p, 0.05f * w, 0.95f * h, 0.30f * w, 0x40283C8C);
                break;
            }
            case PAPER: {
                c.drawColor(0xFFEFEEE9);
                p.setColor(0x17000000);
                float step = 18 * sx, rad = Math.max(1f, 1.2f * sx);
                for (float y = step / 2; y < h; y += step) for (float x = step / 2; x < w; x += step) c.drawCircle(x, y, rad, p);
                break;
            }
            default: { // AURORA
                p.setShader(new LinearGradient(0, 0, w * .4f, h, new int[]{0xFF0B1023, 0xFF0A0D1A, 0xFF070910},
                        new float[]{0, .6f, 1}, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, p);
                radial(c, p, 190 * sx, 70 * sy, 520 * sx, 0x8C5865F2);
                radial(c, p, 1090 * sx, 220 * sy, 500 * sx, 0x61EC4899);
                radial(c, p, 770 * sx, 790 * sy, 600 * sx, 0x6614B8A6);
            }
        }
        return bm;
    }

    /** Opaque drawer background, also painted once. */
    Bitmap paintDrawer(int w, int h) {
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(bm);
        c.drawColor(drawerBg);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        float sx = w / 1280f, sy = h / 720f;
        if (AURORA.equals(id)) {
            radial(c, p, 1090 * sx, 0, 520 * sx, 0x595865F2);
            radial(c, p, 130 * sx, 790 * sy, 600 * sx, 0x4014B8A6);
        } else if (NEON.equals(id)) {
            p.setColor(0xFFFF4FD8);
            c.drawRect(0, 0, w, Math.max(2, 2 * sy), p);
            radial(c, p, 640 * sx, 0, 600 * sx, 0x33FF4FD8);
        } else if (HOLO.equals(id)) {
            radial(c, p, 640 * sx, 0, 700 * sx, 0x407FE3FF);
            p.setColor(0xFF7FE3FF);
            c.drawRect(0, 0, w, Math.max(2, 2 * sy), p);
        } else if (GLASS.equals(id)) {
            radial(c, p, 0.3f * w, 0.1f * h, 0.5f * w, 0x66B4141E);
            radial(c, p, 0.8f * w, 0.7f * h, 0.45f * w, 0x596D3BD6);
        } else if (PAPER.equals(id)) {
            p.setColor(0x17000000);
            float step = 18 * sx, rad = Math.max(1f, 1.2f * sx);
            for (float y = step / 2; y < h; y += step) for (float x = step / 2; x < w; x += step) c.drawCircle(x, y, rad, p);
        }
        return bm;
    }

    private static void radial(Canvas c, Paint p, float x, float y, float r, int color) {
        p.setShader(new RadialGradient(x, y, r, color, color & 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r, p);
        p.setShader(null);
    }

    /** Rounded-rect path helper used by tiles. */
    static Path roundRect(RectF r, float radius) {
        Path path = new Path();
        path.addRoundRect(r, radius, radius, Path.Direction.CW);
        return path;
    }
}
