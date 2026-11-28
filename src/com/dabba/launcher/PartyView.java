package com.dabba.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.audiofx.Visualizer;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

/**
 * Party mode: a doodle character dancing to the music, DJ equalizer bars rising from the bottom
 * and sweeping stage lights. Music-reactive through Android's audio Visualizer (it only reads the
 * levels of what's playing, nothing is recorded); falls back to a steady 120 BPM groove.
 *
 * Only exists while you're idle on the home screen with music playing, so it never slows the TV
 * down while you're using it. Drawn at ~30 fps with plain shapes (no blur, no images per frame).
 */
final class PartyView extends View {

    private static final int BARS = 40;

    /** For diagnostics (/status): "off", "music" (following the real audio) or "groove" (fallback beat). */
    static volatile String mode = "off";
    private final int w, h;
    private final float u; // body unit

    // audio analysis
    private Visualizer vis;
    private volatile boolean audioLive;
    private final float[] target = new float[BARS], level = new float[BARS], peak = new float[BARS];
    private volatile float bass, energy;
    private float bassAvg = 0.08f, pulse;
    private long lastBeat, beatInterval = 500, lastAudio, lastFrame;
    private int beats, move;
    private final long t0 = SystemClock.uptimeMillis();

    // song info
    private String title = "", artist = "";
    private Bitmap art;
    private int accent;

    // paints
    private final Paint bg = new Paint(), barPaint = new Paint(Paint.ANTI_ALIAS_FLAG), peakPaint = new Paint(Paint.ANTI_ALIAS_FLAG),
            glow = new Paint(Paint.ANTI_ALIAS_FLAG), body = new Paint(Paint.ANTI_ALIAS_FLAG), bodyGlow = new Paint(Paint.ANTI_ALIAS_FLAG),
            beam = new Paint(Paint.ANTI_ALIAS_FLAG), floor = new Paint(Paint.ANTI_ALIAS_FLAG), artPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG),
            shades = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint titleP = new TextPaint(Paint.ANTI_ALIAS_FLAG), subP = new TextPaint(Paint.ANTI_ALIAS_FLAG), hintP = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path(), beamPath = new Path();
    private final RectF r = new RectF();
    private Bitmap glowBmp;
    private final Matrix glowM = new Matrix();

    PartyView(Context c, int w, int h) {
        super(c);
        this.w = w;
        this.h = h;
        this.u = h / 720f * 46f;
        setLayerType(LAYER_TYPE_NONE, null);
        bg.setColor(0xFF07040F);
        body.setStyle(Paint.Style.STROKE);
        body.setStrokeCap(Paint.Cap.ROUND);
        body.setStrokeJoin(Paint.Join.ROUND);
        body.setStrokeWidth(u * 0.2f);
        body.setColor(Color.WHITE);
        bodyGlow.set(body);
        bodyGlow.setStrokeWidth(u * 0.55f);
        floor.setStyle(Paint.Style.STROKE);
        floor.setStrokeWidth(Math.max(1, h / 360f));
        titleP.setColor(Color.WHITE);
        titleP.setTextSize(h / 720f * 30);
        titleP.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        subP.setColor(0xB3FFFFFF);
        subP.setTextSize(h / 720f * 20);
        hintP.setColor(0x66FFFFFF);
        hintP.setTextSize(h / 720f * 15);
        hintP.setTextAlign(Paint.Align.CENTER);
        hintP.setLetterSpacing(0.2f);
        setAccent(c1, c2, c3);
    }

    private int beamA = 0x2600E5FF, beamB = 0x26FF4FD8;

    // ------------------------------------------------------------------ 3D dancer + song colours

    private DancerFrames dancer;
    private String dancerName = "";
    private float animMs;
    private long lastStep;
    private float baseHue = 300, energySmooth;
    private long lastPalette;
    private final Paint sprite = new Paint(Paint.FILTER_BITMAP_FLAG), spriteGlow = new Paint(Paint.FILTER_BITMAP_FLAG),
            spriteReflect = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final android.graphics.Rect src = new android.graphics.Rect();
    private final RectF dst = new RectF(), halo = new RectF();
    private int c1 = 0xFFFF4FD8, c2 = 0xFF00E5FF, c3 = 0xFF7C4DFF;

    /**
     * Colour mood from the song: vibe words in the title/artist set the base hue (love = pink,
     * night/sad = deep blue, party/fire = hot orange, chill = teal, money/king = gold...);
     * otherwise the name itself picks a stable hue, so every song has its own look.
     */
    static float moodHue(String title, String artist) {
        String s = (" " + title + " " + artist + " ").toLowerCase(java.util.Locale.ROOT);
        if (s.matches(".*(love|dil|pyaar|pyar|ishq|heart|kiss|baby|jaan|mohabbat).*")) return 335;
        if (s.matches(".*(night|raat|sad|alone|tanha|blue|cry|dard|moon|chand|lonely).*")) return 232;
        if (s.matches(".*(fire|aag|party|dance|bass|hot|bajenge|nach|naach|dhol|loud|wild|pagal|bomb).*")) return 14;
        if (s.matches(".*(chill|sky|ocean|sea|rain|baarish|barish|wave|breeze|calm|summer).*")) return 186;
        if (s.matches(".*(gold|money|paisa|king|queen|boss|raja|rich|crown|shah).*")) return 44;
        if (s.matches(".*(asal|gully|street|gang|rap|maut|hood|real).*")) return 272;
        int h = (title + "|" + artist).hashCode();
        return Math.abs(h % 360);
    }

    /** Re-tints everything: bars, stage lights, glow and the dancer. Called a few times a second. */
    private void updatePalette(long now) {
        if (now - lastPalette < 250) return;
        lastPalette = now;
        energySmooth = energySmooth * 0.7f + Math.min(1f, energy * 1.6f) * 0.3f;
        float e = audioLive ? energySmooth : 0.5f;
        // drift slowly, warm up and brighten with loud/bassy parts
        float hue = baseHue + (float) Math.sin(now / 9000.0) * 18f + e * 22f;
        float[] hsv = {0, 0, 0};
        hsv[0] = (hue % 360 + 360) % 360; hsv[1] = 0.62f + 0.3f * e; hsv[2] = 0.95f;
        c1 = Color.HSVToColor(hsv);
        hsv[0] = (hue + (e > 0.55f ? 150 : 48)) % 360; hsv[1] = 0.75f;
        c2 = Color.HSVToColor(hsv);
        hsv[0] = (hue + 330) % 360; hsv[1] = 0.8f; hsv[2] = 0.9f;
        c3 = Color.HSVToColor(hsv);
        setAccent(c1, c2, c3);
    }

    // ------------------------------------------------------------------ cast: random character, random moves

    /** Character used last session, so the next party brings someone different. */
    private static String lastCharacter = "";
    private final java.util.Random rnd = new java.util.Random();
    private String character = "";
    private String[] moves;
    private String currentMove = "", nextMoveName;
    private DancerFrames nextDancer;
    private boolean loadingNext, stopped;

    /** Each party session: a random character (never the same as last time) and a random first move. */
    private void pickCharacter() {
        try {
            java.util.List<String> chars = new java.util.ArrayList<>();
            for (String c : getContext().getAssets().list("dancers")) {
                String[] m = getContext().getAssets().list("dancers/" + c);
                if (m != null && m.length > 0) chars.add(c);
            }
            if (chars.isEmpty()) return;
            if (chars.size() > 1) chars.remove(lastCharacter);
            character = chars.get(rnd.nextInt(chars.size()));
            lastCharacter = character;
            String[] files = getContext().getAssets().list("dancers/" + character);
            moves = new String[files.length];
            for (int i = 0; i < files.length; i++) moves[i] = files[i].replace(".bin.gz", "");
        } catch (Exception e) {
            return;
        }
        dancerName = character;
        loadMove(randomMove(""), true);
    }

    /** Any move except the one playing now, so the routine never repeats the same way. */
    private String randomMove(String except) {
        if (moves == null || moves.length == 0) return null;
        if (moves.length == 1) return moves[0];
        String m;
        do { m = moves[rnd.nextInt(moves.length)]; } while (m.equals(except));
        return m;
    }

    /** Loads a move off the main thread: either to show now, or as the next one (ready for the switch). */
    private void loadMove(String move, boolean showNow) {
        if (move == null) return;
        if (!showNow) { if (loadingNext) return; loadingNext = true; }
        final String path = "dancers/" + character + "/" + move + ".bin.gz";
        final Context ctx = getContext();
        new Thread(() -> {
            DancerFrames d = null;
            try { d = DancerFrames.load(ctx, path); } catch (Throwable ignored) { }
            final DancerFrames loaded = d;
            post(() -> {
                if (!showNow) loadingNext = false;
                if (loaded == null) return;
                if (stopped || !isAttachedToWindow()) { loaded.recycle(); return; }
                if (showNow) {
                    DancerFrames old = dancer;
                    dancer = loaded;
                    currentMove = move;
                    animMs = 0;
                    if (old != null) old.recycle();
                    loadMove(randomMove(move), false); // have the next move ready
                } else {
                    if (nextDancer != null) nextDancer.recycle();
                    nextDancer = loaded;
                    nextMoveName = move;
                }
            });
        }, "dancer-load").start();
    }

    /** Every 8 beats: switch to the preloaded next move and start loading another. */
    private void maybeSwitchMove() {
        if (nextDancer == null) return;
        DancerFrames old = dancer;
        dancer = nextDancer;
        currentMove = nextMoveName;
        nextDancer = null;
        animMs = 0;
        if (old != null) old.recycle();
        loadMove(randomMove(currentMove), false);
    }

    private void drawSprite(Canvas c, float cx, float ground) {
        DancerFrames d = dancer;
        int n = d.frames.length;
        float pos = (animMs % d.cycleMs) / d.cycleMs * n;
        int f = Math.min(n - 1, (int) pos);
        float scale = 1f + pulse * 0.03f;
        float hgt = h * 0.6f * scale, wid = d.width * (hgt / d.height);
        dst.set(cx - wid / 2, ground - hgt + u * 0.25f, cx + wid / 2, ground + u * 0.25f);
        src.set(0, 0, d.width, d.height);

        // the samba is a section of a longer dance: cross-fade its last frames into the first ones
        int fadeN = d.seamless ? 0 : Math.max(4, n / 10);
        int f2 = -1;
        float mix = 0;
        if (fadeN > 0 && f >= n - fadeN) { f2 = f - (n - fadeN); mix = (pos - (n - fadeN)) / fadeN; }

        // glow halo behind, main body, and a faint reflection on the dance floor
        // tight coloured outline (a slightly larger copy behind), brighter on the beat
        float g = u * 0.09f;
        halo.set(dst.left - g, dst.top - g, dst.right + g, dst.bottom + g * 0.3f);
        spriteGlow.setColor((Tile.lerp(c2, Color.WHITE, 0.2f) & 0x00FFFFFF) | ((int) (55 + 70 * pulse) << 24));
        drawFrame(c, d, f, f2, mix, halo, spriteGlow);
        sprite.setColor(Tile.lerp(c1, Color.WHITE, 0.25f));
        drawFrame(c, d, f, f2, mix, dst, sprite);
        c.save();
        c.scale(1, -1, cx, dst.bottom);
        spriteReflect.setColor((c1 & 0x00FFFFFF) | 0x2E000000);
        drawFrame(c, d, f, f2, mix, dst, spriteReflect);
        c.restore();
    }

    private void drawFrame(Canvas c, DancerFrames d, int f, int f2, float mix, RectF where, Paint p) {
        if (f2 < 0) { c.drawBitmap(d.frames[f], src, where, p); return; }
        int a = p.getAlpha();
        p.setAlpha(Math.round(a * (1 - mix)));
        c.drawBitmap(d.frames[f], src, where, p);
        p.setAlpha(Math.round(a * mix));
        c.drawBitmap(d.frames[f2], src, where, p);
        p.setAlpha(a);
    }

    void setSong(NowPlaying.Info i) {
        String nt = i.title == null ? "" : i.title, na = i.artist == null ? "" : i.artist;
        if (!nt.equals(title) || !na.equals(artist)) {
            baseHue = moodHue(nt, na);
            lastPalette = 0;
        }
        title = nt;
        artist = na;
        art = i.art;
        if (art != null) {
            BitmapShader sh = new BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            float size = h / 720f * 76, k = size / Math.min(art.getWidth(), art.getHeight());
            Matrix m = new Matrix();
            m.setScale(k, k);
            m.postTranslate(h / 720f * 48, h / 720f * 44);
            sh.setLocalMatrix(m);
            artPaint.setShader(sh);
        }
        updatePalette(SystemClock.uptimeMillis());
    }

    private void setAccent(int a, int b, int lo) {
        accent = a | 0xFF000000;
        barPaint.setShader(new LinearGradient(0, h, 0, h * 0.62f, new int[]{lo, accent, b},
                null, Shader.TileMode.CLAMP));
        beamA = (lo & 0x00FFFFFF) | 0x26000000;
        beamB = (b & 0x00FFFFFF) | 0x26000000;
        bg.setColor(Tile.lerp(0xFF05030A, accent, 0.06f));
        peakPaint.setColor(Color.WHITE);
        // glow behind the dancer: tiny bitmap stretched by the GPU (cheap)
        glowBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        Canvas gc = new Canvas(glowBmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int rgb = accent & 0x00FFFFFF;
        p.setShader(new RadialGradient(32, 32, 32, new int[]{rgb | 0x99000000, rgb | 0x33000000, rgb}, new float[]{0, .5f, 1}, Shader.TileMode.CLAMP));
        gc.drawRect(0, 0, 64, 64, p);
        glow.setShader(new BitmapShader(glowBmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        glow.setFilterBitmap(true);
        bodyGlow.setColor(rgb | 0x66000000);
        floor.setColor(rgb | 0x80000000);
    }

    // ------------------------------------------------------------------ lifecycle

    void start() {
        stopped = false;
        pickCharacter();
        try {
            vis = new Visualizer(0); // 0 = the TV's whole audio output
            vis.setEnabled(false);
            int[] range = Visualizer.getCaptureSizeRange();
            vis.setCaptureSize(Math.max(range[0], Math.min(512, range[1])));
            vis.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override public void onWaveFormDataCapture(Visualizer v, byte[] wave, int rate) { }
                @Override public void onFftDataCapture(Visualizer v, byte[] fft, int rate) { onFft(fft); }
            }, Math.min(Visualizer.getMaxCaptureRate(), 20000), false, true);
            vis.setEnabled(true);
        } catch (Throwable t) {
            vis = null; // no visualizer on this device: use the built-in groove
        }
        postOnAnimation(frame);
    }

    void stop() {
        mode = "off";
        removeCallbacks(frame);
        stopped = true;
        dancerName = "";
        if (dancer != null) { dancer.recycle(); dancer = null; } // free the frames right away
        if (nextDancer != null) { nextDancer.recycle(); nextDancer = null; }
        if (vis != null) { try { vis.setEnabled(false); vis.release(); } catch (Throwable ignored) { } vis = null; }
    }

    boolean usingRealAudio() { return audioLive; }

    private void onFft(byte[] fft) {
        int n = fft.length / 2;
        if (n < 8) return;
        float total = 0, low = 0;
        float lo = 1, hi = n * 0.7f;
        for (int b = 0; b < BARS; b++) {
            int k0 = (int) (lo * Math.pow(hi / lo, b / (float) BARS));
            int k1 = Math.max(k0 + 1, (int) (lo * Math.pow(hi / lo, (b + 1) / (float) BARS)));
            float m = 0;
            for (int k = k0; k < k1 && k < n; k++) {
                float re = fft[2 * k], im = fft[2 * k + 1];
                m = Math.max(m, (float) Math.hypot(re, im));
            }
            float v = (float) (Math.log10(1 + m) / 2.1); // ~0..1
            target[b] = Math.min(1f, v * (0.85f + b * 0.012f));
            total += target[b];
            if (b < 4) low += target[b];
        }
        energy = total / BARS;
        bass = low / 4f;
        if (total > 0.4f) { audioLive = true; lastAudio = SystemClock.uptimeMillis(); }
    }

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            long now = SystemClock.uptimeMillis();
            if (now - lastFrame >= 30) { // ~30 fps is plenty and kind to this TV
                lastFrame = now;
                step(now);
                invalidate();
            }
            postOnAnimation(this);
        }
    };

    private void step(long now) {
        if (audioLive && now - lastAudio > 2500) audioLive = false; // silence or not supported
        mode = (audioLive ? "music" : "groove") + " " + character + "/" + currentMove;
        // advance the 3D dance in time with the song: faster beat, faster dancing
        long dt = lastStep == 0 ? 0 : Math.min(100, now - lastStep);
        lastStep = now;
        if (dancer != null) {
            float bpm = 60000f / Math.max(300, beatInterval);
            float speed = Math.max(0.75f, Math.min(1.45f, bpm / dancer.baseBpm));
            animMs += dt * speed * (1f + pulse * 0.15f);
        }
        updatePalette(now);
        float b;
        if (audioLive) {
            b = bass;
            bassAvg = bassAvg * 0.96f + b * 0.04f;
            if (b > bassAvg * 1.25f + 0.04f && now - lastBeat > 280) beat(now);
        } else {
            // steady 120 BPM groove with generated bars
            long period = 500;
            if (now - lastBeat >= period) beat(now);
            float ph = (now - lastBeat) / (float) period;
            b = (float) Math.max(0, 1 - ph * 2.2);
            for (int i = 0; i < BARS; i++) {
                double n = Math.sin(now / 170.0 + i * 0.7) * 0.5 + Math.sin(now / 90.0 + i * 1.9) * 0.3;
                target[i] = (float) Math.max(0.05, Math.min(1, 0.35 + n * 0.35 + b * (1 - i / (float) BARS) * 0.6));
            }
        }
        for (int i = 0; i < BARS; i++) {
            level[i] += (target[i] - level[i]) * (target[i] > level[i] ? 0.6f : 0.18f);
            peak[i] = Math.max(level[i], peak[i] - 0.012f);
        }
        pulse *= 0.86f;
    }

    private void beat(long now) {
        if (lastBeat > 0) {
            long iv = now - lastBeat;
            if (iv > 280 && iv < 1100) beatInterval = (beatInterval * 3 + iv) / 4;
        }
        lastBeat = now;
        pulse = 1f;
        beats++;
        if (beats % 8 == 0) {
            move = (move + 1) % 4; // stick-figure fallback
            maybeSwitchMove();     // 3D cast: new random move every 8 beats
        }
    }

    // ------------------------------------------------------------------ drawing

    @Override protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float t = (now - t0) / 1000f;
        c.drawRect(0, 0, w, h, bg);

        // sweeping stage lights from the floor corners
        float sweep = (float) Math.sin(t * 0.9) * 0.35f;
        beamLight(c, w * 0.08f, h, -1.15f + sweep, beamA);
        beamLight(c, w * 0.92f, h, 1.15f - sweep, beamB);

        // glow behind the dancer, swelling on the beat
        float cx = w / 2f, groundY = h * 0.66f;
        float gs = u * (7.5f + pulse * 1.5f);
        glowM.setScale(gs * 2 / 64f, gs * 1.4f / 64f);
        glowM.postTranslate(cx - gs, groundY - u * 3.3f - gs * 0.7f);
        glow.getShader().setLocalMatrix(glowM);
        c.drawRect(cx - gs, groundY - u * 3.3f - gs * 0.7f, cx + gs, groundY - u * 3.3f + gs * 0.7f, glow);

        // dance floor line
        c.drawLine(w * 0.2f, groundY + u * 0.1f, w * 0.8f, groundY + u * 0.1f, floor);

        if (dancer != null) drawSprite(c, cx, groundY); else drawDancer(c, cx, groundY, now);

        // DJ equalizer bars rising from the bottom (mirrored around the centre)
        float barsTop = h * 0.74f, gap = w / 360f, bw = (w - gap * (BARS * 2 + 1)) / (BARS * 2f);
        float maxH = h - barsTop;
        for (int i = 0; i < BARS; i++) {
            float v = level[i], bh = Math.max(u * 0.08f, v * maxH);
            for (int side = 0; side < 2; side++) {
                int slot = side == 0 ? BARS - 1 - i : BARS + i;
                float x = gap + slot * (bw + gap);
                r.set(x, h - bh, x + bw, h);
                c.drawRoundRect(r, bw / 2, bw / 2, barPaint);
                float py = h - Math.max(u * 0.1f, peak[i] * maxH) - u * 0.12f;
                c.drawRect(x, py, x + bw, py + Math.max(2, u * 0.06f), peakPaint);
            }
        }

        // song info
        float s = h / 720f;
        if (artPaint.getShader() != null) {
            r.set(48 * s, 44 * s, 124 * s, 120 * s);
            c.drawRoundRect(r, 10 * s, 10 * s, artPaint);
        }
        float tx = artPaint.getShader() != null ? 142 * s : 48 * s;
        float maxText = w * 0.6f;
        c.drawText(TextUtils.ellipsize(title, titleP, maxText, TextUtils.TruncateAt.END).toString(), tx, 78 * s, titleP);
        c.drawText(TextUtils.ellipsize(artist, subP, maxText, TextUtils.TruncateAt.END).toString(), tx, 108 * s, subP);
        c.drawText("PRESS ANY BUTTON TO RETURN", w / 2f, h - maxH - 16 * s, hintP);
    }

    private void beamLight(Canvas c, float x, float y, float angle, int color) {
        float len = h * 1.25f, half = 0.16f;
        beamPath.reset();
        beamPath.moveTo(x, y);
        beamPath.lineTo(x + (float) Math.sin(angle - half) * len, y - (float) Math.cos(angle - half) * len);
        beamPath.lineTo(x + (float) Math.sin(angle + half) * len, y - (float) Math.cos(angle + half) * len);
        beamPath.close();
        beam.setColor(color);
        beam.setAlpha((int) (Color.alpha(color) * (0.7f + pulse * 0.6f)));
        c.drawPath(beamPath, beam);
    }

    /** Stick-figure doodle with sunglasses. Moves change every 8 beats. */
    private void drawDancer(Canvas c, float cx, float ground, long now) {
        float ph = Math.min(1f, (now - lastBeat) / (float) beatInterval); // 0..1 within the beat
        float sw = (float) Math.sin(2 * Math.PI * ph);
        float bounce = (float) Math.abs(Math.sin(Math.PI * ph)) * u * (0.35f + pulse * 0.35f);
        boolean even = beats % 2 == 0;

        float sway = 0;
        if (move == 2) sway = (even ? 1 : -1) * u * 0.6f * (float) Math.sin(Math.PI * ph);
        float hipX = cx + sway, hipY = ground - u * 2.6f + bounce;
        float neckX = hipX + sway * 0.15f, neckY = hipY - u * 2.1f;
        float headR = u * 0.62f;
        float headX = neckX, headY = neckY - headR * 1.15f + pulse * u * 0.12f;
        float shY = neckY + u * 0.25f;

        // arm angles: (upper, lower-relative) measured from straight down, outward positive
        float lu, ll, ru, rl;
        switch (move) {
            case 1: // disco point
                if (even) { ru = 2.65f; rl = 0.1f; lu = 0.55f; ll = 1.7f; }
                else { lu = 2.65f; ll = 0.1f; ru = 0.55f; rl = 1.7f; }
                break;
            case 2: // side step swing
                lu = 0.35f + 0.6f * sw; ll = 0.7f; ru = 0.35f - 0.6f * sw; rl = 0.7f;
                break;
            case 3: // raise the roof
                lu = ru = 2.5f - 0.35f * pulse; ll = rl = 0.35f + 0.6f * pulse;
                break;
            default: // bounce
                lu = ru = 0.7f + 0.55f * pulse; ll = rl = 1.3f;
        }
        path.reset();
        limb(neckX, shY, -1, lu, ll, u * 1.15f, u * 1.05f);
        limb(neckX, shY, 1, ru, rl, u * 1.15f, u * 1.05f);
        path.moveTo(neckX, neckY);
        path.lineTo(hipX, hipY);
        // legs: knees bend with the bounce; side-step lifts alternate feet
        float bend = bounce / u * 0.6f;
        float liftL = move == 2 && even ? 0.5f : 0, liftR = move == 2 && !even ? 0.5f : 0;
        if (move == 3 && pulse > 0.6f) { liftL = liftR = 0.25f; }
        leg(hipX, hipY, -1, 0.22f + bend * 0.4f + liftL, -0.4f - bend - liftL * 1.4f, ground);
        leg(hipX, hipY, 1, 0.22f + bend * 0.4f + liftR, -0.4f - bend - liftR * 1.4f, ground);

        c.drawPath(path, bodyGlow);
        c.drawCircle(headX, headY, headR, bodyGlow);
        c.drawPath(path, body);
        c.drawCircle(headX, headY, headR, body);
        // sunglasses
        shades.setColor(0xFF111111);
        float gy = headY - headR * 0.05f, lw = headR * 0.62f, lh = headR * 0.38f;
        r.set(headX - lw * 1.05f, gy - lh / 2, headX - lw * 0.05f, gy + lh / 2);
        c.drawRoundRect(r, lh / 2, lh / 2, shades);
        r.set(headX + lw * 0.05f, gy - lh / 2, headX + lw * 1.05f, gy + lh / 2);
        c.drawRoundRect(r, lh / 2, lh / 2, shades);
        shades.setColor(accent);
        c.drawRect(headX - lw * 0.9f, gy - lh * 0.3f, headX - lw * 0.55f, gy - lh * 0.1f, shades);
        c.drawRect(headX + lw * 0.2f, gy - lh * 0.3f, headX + lw * 0.55f, gy - lh * 0.1f, shades);
    }

    private void limb(float x, float y, int side, float a1, float a2, float l1, float l2) {
        float ex = x + side * (float) Math.sin(a1) * l1, ey = y + (float) Math.cos(a1) * l1;
        float a = a1 + a2;
        float hx = ex + side * (float) Math.sin(a) * l2, hy = ey + (float) Math.cos(a) * l2;
        path.moveTo(x, y);
        path.lineTo(ex, ey);
        path.lineTo(hx, hy);
    }

    private void leg(float x, float y, int side, float a1, float a2, float ground) {
        float l1 = u * 1.35f;
        float kx = x + side * (float) Math.sin(a1) * l1, ky = y + (float) Math.cos(a1) * l1;
        float a = a1 + a2;
        float fx = kx + side * (float) Math.sin(a) * l1, fy = Math.min(ground, ky + (float) Math.cos(a) * l1);
        path.moveTo(x, y);
        path.lineTo(kx, ky);
        path.lineTo(fx, fy);
        path.lineTo(fx + side * u * 0.35f, fy);
    }
}
