package com.dabba.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Dabba home screen with four themes (Aurora Glass, Neon Arcade, Cinema, Paper Dot).
 *  - No libraries, no network, no ads, no background services.
 *  - Backgrounds are painted once into a bitmap; app icons/banners are pre-rendered once.
 *  - Focus only animates scale/translation (GPU properties) and one small tile redraw.
 */
public class MainActivity extends Activity {

    private static final int HOME_COUNT = 6, MAX_PINNED = 12;

    /** Set while the home screen is in front, so the phone remote can send it real key presses. */
    static volatile MainActivity resumed;

    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final DecelerateInterpolator decel = new DecelerateInterpolator(1.6f);

    private SharedPreferences prefs, usage;
    private Theme t;
    private int sw, sh;
    private List<Apps.App> apps = new ArrayList<>();
    private int loadGen;
    private boolean receiverRegistered;

    // Views
    private FrameLayout root, drawer;
    private LinearLayout row, drawerGrid;
    private HorizontalScrollView rowScroll;
    private ScrollView drawerScroll;
    private TextView allBtn, greet, heroTitle, remoteLine;
    private ImageView backA, backB;
    private BitmapDrawable homeBg, drawerBg;
    private final Map<String, Bitmap> blurCache = new HashMap<>();
    private Runnable pendingBackdrop;
    private boolean drawerOpen;
    private String focusPkg;
    private HoloHome holo;
    private GlassHome glass;
    private View allAppsControl;

    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { reload(); }
    };

    // ================================================================== lifecycle

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("launcher", MODE_PRIVATE);
        usage = getSharedPreferences("usage", MODE_PRIVATE);
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        sw = dm.widthPixels;
        sh = dm.heightPixels;
        t = newTheme(prefs.getString("theme", Theme.AURORA));
        getWindow().setBackgroundDrawable(new ColorDrawable(t.dark() ? (Theme.CINEMA.equals(t.id) ? Color.BLACK : t.drawerBg) : 0xFFEFEEE9));

        buildUi();

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(pkgReceiver, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(pkgReceiver, f);
        receiverRegistered = true;

        reload();
        RemoteServer.ensureStarted(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = this;
        ensureRemoteEnabled();
        ui.postDelayed(this::ensureRemoteEnabled, 10_000);
        ui.postDelayed(this::ensureRemoteEnabled, 40_000);
        onResumeTexts();
    }

    private void onResumeTexts() {
        if (greet != null) greet.setText(greeting());
        if (glass != null) glass.refreshGreeting();
        if (remoteLine != null) {
            String addr = RemoteServer.address();
            remoteLine.setText(addr == null ? "" : "Phone remote: " + addr.replace("http://", "") + "   ·   PIN " + RemoteServer.pin(this));
        }
    }

    @Override
    protected void onPause() {
        if (resumed == this) resumed = null;
        super.onPause();
    }

    // ================================================================== theme shuffle

    private final java.util.Random random = new java.util.Random();
    private boolean shufflePending;
    private final Runnable shuffle = () -> {
        shufflePending = false;
        if (isFinishing() || isDestroyed() || resumed == this) return;
        String forced = prefs.getString("next_theme", null);
        if (forced != null) { prefs.edit().remove("next_theme").apply(); switchTheme(forced); return; }
        if (!shuffleOn()) return;
        // Pick any theme except the one you just saw.
        List<String> others = new ArrayList<>();
        for (String id : Theme.IDS) if (!id.equals(t.id)) others.add(id);
        switchTheme(others.get(random.nextInt(others.size())));
    };

    boolean shuffleOn() { return prefs.getBoolean("shuffle", true); }

    void setShuffle(boolean on) { prefs.edit().putBoolean("shuffle", on).apply(); }

    String themeId() { return t.id; }

    /**
     * Leaving home for an app: build the next theme while you're away, so coming back is instant.
     * Waits a moment first so it never competes with the app you just opened.
     */
    @Override
    protected void onStop() {
        super.onStop();
        exitParty();
        ui.removeCallbacks(idleTick);
        NowPlaying.get(this).removeListener(npListener);
        NowPlaying.get(this).pause();
        ui.removeCallbacks(shuffle);
        shufflePending = true;
        ui.postDelayed(shuffle, 2500);
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        // Back home: shortly after the screen is drawn, tidy up memory if it's running low.
        ui.postDelayed(() -> bg.execute(() -> MemoryGuard.check(this, getPackageName(), false)), 1500);
        // Came back before the delayed switch ran (e.g. a very quick app visit): switch now, still before drawing.
        if (shufflePending) { ui.removeCallbacks(shuffle); shuffle.run(); return; }
        // A theme picked on the phone while you were in another app.
        String forced = prefs.getString("next_theme", null);
        if (forced != null) { prefs.edit().remove("next_theme").apply(); switchTheme(forced); }
    }

    private Theme newTheme(String id) {
        boolean known = false;
        for (String x : Theme.IDS) if (x.equals(id)) known = true;
        Theme th = new Theme(known ? id : Theme.AURORA, sw);
        if (Theme.HOLO.equals(th.id)) { th.labelFace = Theme.mono(this); th.clockFace = Theme.orbitron(this); }
        return th;
    }

    /** Rebuilds the screen in another theme without restarting the app (icons are reused). */
    void switchTheme(String id) {
        boolean valid = false;
        for (String x : Theme.IDS) if (x.equals(id)) valid = true;
        if (!valid || id.equals(t.id)) return;
        prefs.edit().putString("theme", id).apply();
        t = newTheme(id);
        blurCache.clear();
        pendingBackdrop = null;
        drawerOpen = false;
        homeBg = drawerBg = null;
        greet = heroTitle = remoteLine = null;
        backA = backB = null;
        getWindow().setBackgroundDrawable(new ColorDrawable(Theme.CINEMA.equals(t.id) ? Color.BLACK : (t.dark() ? t.drawerBg : 0xFFEFEEE9)));
        buildUi();
        fillRow();
        fillDrawer();
        onResumeTexts();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Home pressed while already home: close the drawer and go back to the first app.
        exitParty();
        lastInput = SystemClock.uptimeMillis();
        if (drawerOpen) closeDrawer();
        focusHomeFirst();
    }

    /** Focus the first app on the home screen, whatever the theme. */
    private void focusHomeFirst() {
        if (holo != null) { holo.focusFirst(); return; }
        if (glass != null) { glass.focusFirst(); return; }
        if (rowScroll != null) rowScroll.smoothScrollTo(0, 0);
        if (row != null && row.getChildCount() > 0) row.getChildAt(0).requestFocus();
    }

    /** Sleep: screen off, sound keeps playing. */
    void sleepNow() {
        RemoteAccessibilityService s = RemoteAccessibilityService.instance;
        if (s != null) s.sleep();
        else toast("Turn on Dabba Remote first");
    }

    @Override
    public void onBackPressed() {
        if (drawerOpen) closeDrawer();
    }

    @Override
    protected void onDestroy() {
        if (receiverRegistered) unregisterReceiver(pkgReceiver);
        bg.shutdownNow();
        super.onDestroy();
    }

    // ================================================================== layout

    private void buildUi() {
        root = new FrameLayout(this);
        root.setClipChildren(false);
        int pad = t.s(64);

        // Background, painted once off the main thread.
        final Theme theme = t;
        bg.execute(() -> {
            Bitmap b = theme.paintBackground(sw, sh);
            ui.post(() -> {
                if (theme != t || isDestroyed()) return;
                homeBg = new BitmapDrawable(getResources(), b);
                // Cinema's backdrop is already opaque full-screen; drawing a black bitmap under it is wasted work.
                if (!Theme.CINEMA.equals(theme.id)) root.setBackground(homeBg);
                // The drawer's picture is painted the first time you open it (saves ~2 MB until then).
                drawerBg = null;
                drawer.setBackground(new ColorDrawable(theme.drawerBg));
                getWindow().setBackgroundDrawable(Theme.CINEMA.equals(theme.id) ? new ColorDrawable(Color.BLACK) : null);
            });
        });

        // Cinema: blurred backdrop of the focused app. The dark shading is baked into the small
        // backdrop bitmap itself, so the GPU draws one opaque full-screen image, not 4 blended ones.
        if (Theme.CINEMA.equals(t.id)) {
            backA = backdropView();
            backB = backdropView();
            root.addView(backA, match());
            root.addView(backB, match());
        }

        holo = null;
        glass = null;
        if (t.customHome()) {
            // Holo Ring and Liquid Glass have their own home layouts.
            row = null;
            rowScroll = null;
            allBtn = null;
            if (Theme.HOLO.equals(t.id)) { holo = new HoloHome(this, root, t); allAppsControl = holo.allChip; }
            else { glass = new GlassHome(this, root, t); allAppsControl = glass.allSlot; }
        } else {
            buildClassicHome(pad);
            allAppsControl = allBtn;
        }
        buildNowPlayingCard(pad);
        buildDrawer(pad);
        setContentView(root);
        onNowPlaying(NowPlaying.get(this).info());
    }

    // ================================================================== now playing + party mode

    private static final long IDLE_MS = 20_000;
    private LinearLayout npCard;
    private android.widget.ImageView npArt;
    private TextView npTitle, npArtist;
    private PartyView party;
    private long lastInput = SystemClock.uptimeMillis();
    private final NowPlaying.Listener npListener = this::onNowPlaying;
    private final Runnable idleTick = new Runnable() {
        @Override public void run() {
            maybeParty();
            ui.postDelayed(this, 3000);
        }
    };

    /** Small card (top-right, every theme) showing the song that's playing. Static: no animation cost. */
    private void buildNowPlayingCard(int pad) {
        boolean dark = t.dark();
        npCard = new LinearLayout(this);
        npCard.setGravity(Gravity.CENTER_VERTICAL);
        npCard.setPadding(t.s(10), t.s(10), t.s(18), t.s(10));
        GradientDrawable bgd = new GradientDrawable();
        bgd.setColor(dark ? 0x99000000 : 0xE6FFFFFF);
        bgd.setStroke(Math.max(1, t.s(1)), dark ? 0x33FFFFFF : 0x22141414);
        bgd.setCornerRadius(t.s(16));
        npCard.setBackground(bgd);
        npArt = new android.widget.ImageView(this);
        npArt.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        GradientDrawable artBg = new GradientDrawable();
        artBg.setColor(0xFF1DB954);
        artBg.setCornerRadius(t.s(10));
        npArt.setBackground(artBg);
        npArt.setClipToOutline(true);
        npCard.addView(npArt, new LinearLayout.LayoutParams(t.s(58), t.s(58)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(t.s(14), 0, 0, 0);
        TextView label = text("♪  NOW PLAYING", 11, dark ? 0xFF1ED760 : 0xFF0E8A3A);
        label.setLetterSpacing(0.2f);
        label.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
        npTitle = text("", 17, dark ? Color.WHITE : 0xFF141414);
        npTitle.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
        npTitle.setSingleLine(true);
        npTitle.setEllipsize(TextUtils.TruncateAt.END);
        npTitle.setMaxWidth(t.s(300));
        npTitle.setPadding(0, t.s(4), 0, t.s(2));
        npArtist = text("", 13, dark ? 0xB3FFFFFF : 0x99141414);
        npArtist.setSingleLine(true);
        npArtist.setEllipsize(TextUtils.TruncateAt.END);
        npArtist.setMaxWidth(t.s(300));
        texts.addView(label);
        texts.addView(npTitle);
        texts.addView(npArtist);
        npCard.addView(texts);
        npCard.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.TOP);
        lp.rightMargin = pad;
        lp.topMargin = t.s(Theme.HOLO.equals(t.id) ? 96 : Theme.GLASS.equals(t.id) ? 44 : 106);
        root.addView(npCard, lp);
    }

    private void onNowPlaying(NowPlaying.Info i) {
        boolean show = i.playing && !TextUtils.isEmpty(i.title);
        if (npCard != null) {
            npCard.setVisibility(show ? View.VISIBLE : View.GONE);
            if (show) {
                npTitle.setText(i.title);
                npArtist.setText(i.artist);
                if (i.art != null) npArt.setImageBitmap(i.art); else npArt.setImageDrawable(null);
            }
        }
        if (party != null) {
            if (!i.playing) exitParty(); else party.setSong(i);
        }
    }

    /** Party mode can be switched off from the remote ("party" pref, on by default). */
    boolean partyOn() { return prefs.getBoolean("party", true); }

    /** Called by the remote: save the setting and, when turning it off, end a party that is showing. */
    void setParty(boolean on) {
        prefs.edit().putBoolean("party", on).apply();
        if (!on) exitParty();
    }

    /** Idle on the home screen with music playing for a while: start the party. */
    private void maybeParty() {
        if (party != null || resumed != this || drawerOpen || !hasWindowFocus() || !partyOn()) return;
        NowPlaying.Info i = NowPlaying.get(this).info();
        if (!i.playing) return;
        RemoteAccessibilityService s = RemoteAccessibilityService.instance;
        if (s != null && s.isSleeping()) return;
        if (SystemClock.uptimeMillis() - lastInput < IDLE_MS) return;
        enterParty(i);
    }

    private void enterParty(NowPlaying.Info i) {
        party = new PartyView(this, sw, sh);
        party.setSong(i);
        party.setAlpha(0f);
        root.addView(party, match());
        party.start();
        party.animate().alpha(1f).setDuration(600).withEndAction(() -> {
            if (party == null) return;
            // The party covers everything: stop drawing the home screen underneath it.
            root.setBackground(null);
            setHomeContentVisible(false);
            party.setVisibility(View.VISIBLE);
        }).start();
    }

    private void exitParty() {
        final PartyView p = party;
        if (p == null) return;
        party = null;
        lastInput = SystemClock.uptimeMillis();
        restoreHomeBackground();
        // Hidden views lost focus while the party was on: put it back on your apps (never on Sleep).
        if (drawerOpen) { View first = drawerGrid.getChildCount() > 0 ? drawerGrid : null; if (first != null) first.requestFocus(); }
        else focusHomeFirst();
        p.stop();
        p.animate().cancel();
        p.animate().alpha(0f).setDuration(220).withEndAction(() -> root.removeView(p)).start();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        lastInput = SystemClock.uptimeMillis();
        if (party != null) {
            int k = e.getKeyCode();
            if (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_MUTE) {
                return super.dispatchKeyEvent(e); // change volume without leaving the party
            }
            if (e.getAction() == KeyEvent.ACTION_UP) exitParty();
            return true; // the press only wakes the home screen
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        lastInput = SystemClock.uptimeMillis();
        if (party != null) {
            if (e.getAction() == android.view.MotionEvent.ACTION_UP) exitParty();
            return true;
        }
        return super.dispatchTouchEvent(e);
    }

    @Override
    protected void onStart() {
        super.onStart();
        NowPlaying np = NowPlaying.get(this);
        np.start();
        np.addListener(npListener);
        lastInput = SystemClock.uptimeMillis();
        ui.removeCallbacks(idleTick);
        ui.postDelayed(idleTick, 3000);
    }

    /** Clock + chips + (Cinema hero) + app row + "All apps" button. */
    private void buildClassicHome(int pad) {
        // Clock, date, greeting
        LinearLayout clockBox = new LinearLayout(this);
        clockBox.setOrientation(LinearLayout.VERTICAL);
        if (Theme.PAPER.equals(t.id)) {
            clockBox.addView(new DotClock(this, t.s(9), t.ink));
        } else {
            TextClock clock = new TextClock(this);
            clock.setFormat12Hour("h:mm");
            clock.setFormat24Hour("H:mm");
            clock.setTypeface(t.clockFace);
            clock.setIncludeFontPadding(false);
            if (Theme.NEON.equals(t.id)) {
                clock.setTextColor(0xFF00F0FF);
                clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.s(68));
                clock.setLetterSpacing(0.06f);
                clock.setShadowLayer(t.s(14), 0, 0, 0xCC00F0FF);
            } else if (Theme.CINEMA.equals(t.id)) {
                clock.setTextColor(0xE6FFFFFF);
                clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.s(22));
            } else {
                clock.setTextColor(Color.WHITE);
                clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.s(84));
                clock.setLetterSpacing(-0.02f);
            }
            clockBox.addView(clock);
        }
        if (!Theme.CINEMA.equals(t.id)) {
            TextClock date = new TextClock(this);
            date.setFormat12Hour("EEEE, d MMMM");
            date.setFormat24Hour("EEEE, d MMMM");
            date.setPadding(0, t.s(Theme.PAPER.equals(t.id) ? 16 : 8), 0, 0);
            if (Theme.AURORA.equals(t.id)) {
                date.setTextColor(0xBFFFFFFF);
                date.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.s(20));
            } else {
                date.setAllCaps(true);
                date.setTypeface(t.labelFace);
                date.setLetterSpacing(Theme.NEON.equals(t.id) ? 0.35f : 0.25f);
                date.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.s(Theme.NEON.equals(t.id) ? 16 : 15));
                date.setTextColor(Theme.NEON.equals(t.id) ? t.accent : t.muted);
                if (Theme.NEON.equals(t.id)) date.setShadowLayer(t.s(8), 0, 0, 0xCCFF4FD8);
            }
            clockBox.addView(date);
        }
        if (Theme.AURORA.equals(t.id)) {
            greet = text(greeting(), 30, Color.WHITE);
            greet.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            greet.setPadding(0, t.s(28), 0, 0);
            clockBox.addView(greet);
        }
        root.addView(clockBox, at(pad, t.s(44)));

        // Top-right chips: Sleep + Settings
        LinearLayout chips = new LinearLayout(this);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        TextView sleep = chip("☾  Sleep", v -> {
            RemoteAccessibilityService s = RemoteAccessibilityService.instance;
            if (s != null) s.sleep();
            else toast("Turn on Dabba Remote first");
        });
        TextView settings = chip("⚙  Settings", v -> showSettings());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = t.s(12);
        chips.addView(sleep);
        chips.addView(settings, clp);
        FrameLayout.LayoutParams chipsLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.TOP);
        chipsLp.rightMargin = pad;
        chipsLp.topMargin = t.s(Theme.CINEMA.equals(t.id) ? 38 : 44);
        root.addView(chips, chipsLp);

        // Cinema hero text
        if (Theme.CINEMA.equals(t.id)) {
            LinearLayout hero = new LinearLayout(this);
            hero.setOrientation(LinearLayout.VERTICAL);
            TextView kicker = text("SELECTED", 14, t.accent);
            kicker.setLetterSpacing(0.3f);
            kicker.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
            heroTitle = text("", 72, Color.WHITE);
            // Fixed size: changing the title then only redraws it, instead of re-laying out the screen.
            heroTitle.setLayoutParams(new LinearLayout.LayoutParams(t.s(820), t.s(92)));
            heroTitle.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
            heroTitle.setLetterSpacing(-0.02f);
            heroTitle.setSingleLine(true);
            heroTitle.setEllipsize(TextUtils.TruncateAt.END);
            heroTitle.setPadding(0, t.s(8), 0, 0);
            TextView meta = text("Press OK to open", 18, 0xBFFFFFFF);
            meta.setPadding(0, t.s(10), 0, 0);
            hero.addView(kicker);
            hero.addView(heroTitle, heroTitle.getLayoutParams());
            hero.addView(meta);
            FrameLayout.LayoutParams hl = at(pad, t.s(150));
            hl.width = t.s(820);
            root.addView(hero, hl);
            root.addView(text("Your apps", 18, Color.WHITE), at(pad, t.s(478)));
        }

        // Home row
        int liftRoom = t.s(44);
        rowScroll = new HorizontalScrollView(this);
        rowScroll.setHorizontalScrollBarEnabled(false);
        rowScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rowScroll.setClipChildren(false);
        rowScroll.setClipToPadding(false);
        rowScroll.setSmoothScrollingEnabled(true);
        rowScroll.setFocusable(false);
        row = new LinearLayout(this);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(pad, liftRoom, pad, liftRoom);
        rowScroll.addView(row);
        FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = t.s(t.rowTop) - liftRoom;
        root.addView(rowScroll, rl);

        // "All apps" button, placed per theme
        allBtn = chip(allAppsLabel(0), v -> openDrawer());
        allBtn.setId(View.generateViewId());
        FrameLayout.LayoutParams al;
        switch (t.id) {
            case Theme.NEON:
                al = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
                al.topMargin = t.s(640);
                break;
            case Theme.CINEMA:
                al = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.TOP);
                al.topMargin = t.s(470);
                al.rightMargin = pad;
                break;
            case Theme.PAPER:
                al = at(pad, t.s(618));
                break;
            default:
                al = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
                al.topMargin = t.s(608);
        }
        root.addView(allBtn, al);
    }

    /** Full-screen "All apps" drawer that slides up over everything (shared by all themes). */
    private void buildDrawer(int pad) {
        drawer = new FrameLayout(this);
        drawer.setVisibility(View.GONE);
        drawer.setClickable(true);
        drawerScroll = new ScrollView(this);
        drawerScroll.setVerticalScrollBarEnabled(false);
        drawerScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        drawerScroll.setClipChildren(false);
        drawerScroll.setClipToPadding(false);
        drawerScroll.setFocusable(false);
        LinearLayout dcol = new LinearLayout(this);
        dcol.setOrientation(LinearLayout.VERTICAL);
        dcol.setClipChildren(false);
        dcol.setClipToPadding(false);
        dcol.setPadding(pad, t.s(48), pad, t.s(56));
        boolean spaced = Theme.NEON.equals(t.id) || Theme.PAPER.equals(t.id) || Theme.HOLO.equals(t.id);
        int titleColor = Theme.NEON.equals(t.id) ? 0xFF00F0FF : Theme.HOLO.equals(t.id) ? 0xFF7FE3FF : t.ink;
        TextView title = text(spaced ? "ALL APPS" : "All apps", spaced ? (Theme.PAPER.equals(t.id) ? 18 : 22) : 26, titleColor);
        if (spaced) { title.setTypeface(t.labelFace); title.setLetterSpacing(0.35f); }
        else title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        if (Theme.NEON.equals(t.id)) title.setShadowLayer(t.s(10), 0, 0, 0xCC00F0FF);
        if (Theme.HOLO.equals(t.id)) title.setShadowLayer(t.s(10), 0, 0, 0xAA7FE3FF);
        dcol.addView(title);
        drawerGrid = new LinearLayout(this);
        drawerGrid.setOrientation(LinearLayout.VERTICAL);
        drawerGrid.setClipChildren(false);
        drawerGrid.setClipToPadding(false);
        drawerGrid.setPadding(0, t.s(26), 0, 0);
        dcol.addView(drawerGrid);
        remoteLine = text("", 13, t.dark() ? 0x80FFFFFF : 0x99141414);
        remoteLine.setPadding(0, t.s(36), 0, 0);
        dcol.addView(remoteLine);
        drawerScroll.addView(dcol);
        drawer.addView(drawerScroll, match());
        root.addView(drawer, match());
    }

    private ImageView backdropView() {
        ImageView v = new ImageView(this);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setAlpha(0f);
        return v;
    }

    private FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private FrameLayout.LayoutParams at(int left, int top) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = left;
        lp.topMargin = top;
        return lp;
    }

    private TextView text(String s, float designSp, int color) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextColor(color);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.s(designSp));
        v.setIncludeFontPadding(false);
        return v;
    }

    /** Focusable pill/text button styled per theme (chips, "All apps"). */
    private TextView chip(String label, View.OnClickListener click) {
        TextView v = text(label, Theme.NEON.equals(t.id) || Theme.PAPER.equals(t.id) ? 13 : 16, t.ink);
        v.setFocusable(true);
        v.setClickable(true);
        v.setOnClickListener(click);
        v.setGravity(Gravity.CENTER);
        v.setPadding(t.s(18), t.s(10), t.s(18), t.s(10));
        int normalBg, normalStroke, focusBg, normalText, focusText;
        float r = t.s(99);
        switch (t.id) {
            case Theme.NEON:
                v.setTypeface(t.labelFace);
                v.setAllCaps(true);
                v.setLetterSpacing(0.25f);
                normalBg = 0x00000000; normalStroke = 0xFFB9A8FF; focusBg = 0xFFFF4FD8;
                normalText = 0xFFB9A8FF; focusText = 0xFF12051F; r = t.s(2);
                break;
            case Theme.CINEMA:
                normalBg = 0x1FFFFFFF; normalStroke = 0; focusBg = Color.WHITE;
                normalText = 0xCCFFFFFF; focusText = Color.BLACK; r = t.s(6);
                break;
            case Theme.PAPER:
                v.setTypeface(t.labelFace);
                v.setAllCaps(true);
                v.setLetterSpacing(0.25f);
                normalBg = 0x00000000; normalStroke = 0xFF141414; focusBg = 0xFF141414;
                normalText = 0xFF141414; focusText = Color.WHITE;
                break;
            default:
                normalBg = 0x1FFFFFFF; normalStroke = 0x33FFFFFF; focusBg = Color.WHITE;
                normalText = Color.WHITE; focusText = 0xFF0B1023;
        }
        GradientDrawable n = new GradientDrawable();
        n.setColor(normalBg);
        n.setCornerRadius(r);
        if (normalStroke != 0) n.setStroke(Math.max(1, t.s(1.5f)), normalStroke);
        GradientDrawable fcs = new GradientDrawable();
        fcs.setColor(focusBg);
        fcs.setCornerRadius(r);
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_focused}, fcs);
        sl.addState(new int[]{}, n);
        v.setBackground(sl);
        v.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_focused}, {}}, new int[]{focusText, normalText}));
        v.setOnFocusChangeListener((x, has) -> x.animate().scaleX(has ? 1.08f : 1f).scaleY(has ? 1.08f : 1f).setDuration(140).start());
        return v;
    }

    private String allAppsLabel(int n) {
        String c = n > 0 ? "  (" + n + ")" : "";
        switch (t.id) {
            case Theme.NEON: return "▼  All apps  ▼";
            case Theme.PAPER: return "▦  All apps" + c;
            default: return "▦  All apps" + c;
        }
    }

    private String greeting() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return h < 5 ? "Good night" : h < 12 ? "Good morning" : h < 17 ? "Good afternoon" : h < 22 ? "Good evening" : "Good night";
    }

    // ================================================================== data

    private void reload() {
        final int gen = ++loadGen;
        // Same sizes for every theme, so switching themes can reuse the icons without reloading.
        final int iconPx = t.s(110), bannerW = t.s(320);
        bg.execute(() -> {
            List<Apps.App> list = Apps.load(this, iconPx, bannerW);
            ui.post(() -> {
                if (gen != loadGen || isFinishing() || isDestroyed()) return;
                apps = list;
                fillRow();
                fillDrawer();
            });
        });
    }

    /** Home row: your pinned apps if you've arranged them, otherwise the 6 most used. */
    private List<Apps.App> homeApps() {
        Map<String, Apps.App> by = new HashMap<>();
        for (Apps.App a : apps) by.put(a.pkg, a);
        List<Apps.App> out = new ArrayList<>();
        if (prefs.getBoolean("home_manual", false)) {
            for (String p : prefs.getString("home", "").split(",")) {
                Apps.App a = by.get(p);
                if (a != null && !out.contains(a)) out.add(a);
            }
            if (!out.isEmpty()) return out;
        }
        for (Apps.App a : Apps.byUse(apps)) {
            if (out.size() >= HOME_COUNT) break;
            out.add(a);
        }
        return out;
    }

    private void saveHome(List<Apps.App> list) {
        StringBuilder sb = new StringBuilder();
        for (Apps.App a : list) { if (sb.length() > 0) sb.append(','); sb.append(a.pkg); }
        prefs.edit().putBoolean("home_manual", true).putString("home", sb.toString()).apply();
    }

    private void fillRow() {
        if (holo != null || glass != null) {
            String keep = holo != null && holo.focusedPkg() != null ? holo.focusedPkg() : focusPkg;
            if (holo != null) holo.render(homeApps(), keep); else glass.render(homeApps(), keep);
            if (!drawerOpen) focusHomeFirst();
            return;
        }
        View focused = getCurrentFocus();
        String keep = focused instanceof Tile && ((Tile) focused).app != null && !((Tile) focused).inDrawer ? ((Tile) focused).app.pkg : focusPkg;
        row.removeAllViews();
        List<Apps.App> home = homeApps();
        int w = t.s(t.tileW), h = t.s(t.tileH);
        Tile toFocus = null;
        for (int i = 0; i < home.size(); i++) {
            Apps.App a = home.get(i);
            Tile tile = new Tile(this, t, false, w, h);
            tile.bind(a);
            tile.setNextFocusDownId(allBtn.getId());
            tile.setOnClickListener(v -> launch(a));
            tile.setOnLongClickListener(v -> { homeMenu(a); return true; });
            tile.setOnFocusChangeListener((v, has) -> { if (has) onHomeFocus(a); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = t.s(t.gap);
            row.addView(tile, lp);
            if (a.pkg.equals(keep) || toFocus == null) { if (toFocus == null || a.pkg.equals(keep)) toFocus = tile; }
        }
        allBtn.setText(allAppsLabel(apps.size()));
        if (toFocus != null && !drawerOpen) toFocus.requestFocus();
    }

    private void fillDrawer() {
        drawerGrid.removeAllViews();
        List<Apps.App> list = Apps.byName(apps);
        int cols = t.drawerCols, gap = t.s(22);
        int avail = sw - 2 * t.s(64);
        int w = (avail - gap * (cols - 1)) / cols;
        int h = t.s(t.drawerTileH);
        LinearLayout line = null;
        for (int i = 0; i < list.size(); i++) {
            if (i % cols == 0) {
                line = new LinearLayout(this);
                line.setClipChildren(false);
                line.setClipToPadding(false);
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) ll.topMargin = t.s(22);
                drawerGrid.addView(line, ll);
            }
            Apps.App a = list.get(i);
            Tile tile = new Tile(this, t, true, w, h);
            tile.bind(a);
            tile.setOnClickListener(v -> { closeDrawerNow(); launch(a); });
            tile.setOnLongClickListener(v -> { drawerMenu(a); return true; });
            final boolean firstRow = i < cols;
            tile.setOnKeyListener((v, code, e) -> {
                if (firstRow && code == KeyEvent.KEYCODE_DPAD_UP && e.getAction() == KeyEvent.ACTION_DOWN) { closeDrawer(); return true; }
                return false;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i % cols > 0) lp.leftMargin = gap;
            line.addView(tile, lp);
        }
    }

    // ================================================================== focus + drawer

    private void onHomeFocus(Apps.App a) {
        focusPkg = a.pkg;
        if (heroTitle == null) return;
        heroTitle.setText(a.label);
        // Debounce the backdrop so scrolling fast through the row never does extra work.
        if (pendingBackdrop != null) ui.removeCallbacks(pendingBackdrop);
        pendingBackdrop = () -> showBackdrop(a);
        ui.postDelayed(pendingBackdrop, 120);
    }

    /**
     * Cheap "blur": shrink the art to a few pixels, stretch it to a small 16:9 canvas, and bake the
     * dark cinema shading into it. The GPU then just scales one opaque 160x90 image to full screen.
     */
    private Bitmap backdropFor(Apps.App a) {
        Bitmap b = blurCache.get(a.pkg);
        if (b != null) return b;
        Bitmap src = a.banner != null ? a.banner : a.icon;
        if (src == null) return null;
        int bw = 160, bh = 90;
        Bitmap tiny = Bitmap.createScaledBitmap(src, 20, Math.max(1, 20 * src.getHeight() / src.getWidth()), true);
        b = Bitmap.createBitmap(bw, bh, Bitmap.Config.RGB_565);
        android.graphics.Canvas c = new android.graphics.Canvas(b);
        c.drawColor(Color.BLACK);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
        p.setAlpha(205);
        float k = Math.max((float) bw / tiny.getWidth(), (float) bh / tiny.getHeight()) * 1.15f;
        float dw = tiny.getWidth() * k, dh = tiny.getHeight() * k;
        c.drawBitmap(tiny, null, new android.graphics.RectF(bw - dw * 0.9f, (bh - dh) / 2f, bw + dw * 0.1f, (bh + dh) / 2f), p);
        tiny.recycle();
        android.graphics.Paint s = new android.graphics.Paint();
        s.setShader(new android.graphics.LinearGradient(0, 0, bw, 0, new int[]{0xE6000000, 0x8C000000, 0x26000000}, null, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, bw, bh, s);
        s.setShader(new android.graphics.LinearGradient(0, bh, 0, 0, new int[]{0xF2000000, 0x99000000, 0x00000000}, null, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, bw, bh, s);
        blurCache.put(a.pkg, b);
        return b;
    }

    /**
     * Crossfade with two fixed layers: the old image is copied to the bottom layer, the new one fades
     * in on the top layer, then the bottom layer is hidden. At rest only one image is drawn.
     */
    private void showBackdrop(Apps.App a) {
        Bitmap b = backdropFor(a);
        if (b == null) return;
        backB.animate().cancel();
        android.graphics.drawable.Drawable current = backB.getDrawable();
        if (current != null && backB.getAlpha() > 0f) {
            backA.setImageDrawable(current);
            backA.setAlpha(1f);
            backA.setVisibility(View.VISIBLE);
        }
        backB.setImageBitmap(b);
        backB.setAlpha(0f);
        backB.setVisibility(View.VISIBLE);
        backB.animate().alpha(1f).setDuration(220)
                .withEndAction(() -> backA.setVisibility(View.INVISIBLE)).start();
    }

    /**
     * This TV has very little memory. When you leave the home screen, free what is easy to rebuild
     * (drawer picture, Cinema backdrops) so the app you're using gets that memory instead.
     */
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN && !drawerOpen) {
            blurCache.clear();
            drawerBg = null;
            if (drawer != null) drawer.setBackground(new ColorDrawable(t.drawerBg));
        }
    }

    void openDrawer() {
        if (drawerOpen) return;
        if (drawerBg == null) { // freed while you were away: repaint it off the main thread
            final Theme theme = t;
            bg.execute(() -> {
                Bitmap d = theme.paintDrawer(sw, sh);
                ui.post(() -> {
                    if (theme != t) return;
                    drawerBg = new BitmapDrawable(getResources(), d);
                    if (drawerOpen && drawer.getTranslationY() == 0f) { root.setBackground(drawerBg); drawer.setBackground(null); }
                    else drawer.setBackground(drawerBg);
                });
            });
        }
        drawerOpen = true;
        drawer.setVisibility(View.VISIBLE);
        drawer.setTranslationY(sh);
        drawerScroll.scrollTo(0, 0);
        drawer.animate().translationY(0).setDuration(260).setInterpolator(decel).withLayer()
                .withEndAction(() -> {
                    // Fully open: draw only the drawer (its picture becomes the screen background).
                    if (rowScroll != null) rowScroll.setVisibility(View.INVISIBLE);
                    if (drawerBg != null) { root.setBackground(drawerBg); drawer.setBackground(null); }
                    setHomeContentVisible(false);
                }).start();
        if (drawerGrid.getChildCount() > 0) {
            View first = ((ViewGroup) drawerGrid.getChildAt(0)).getChildAt(0);
            if (first != null) first.requestFocus();
        }
    }

    /** Hide/show everything except the drawer, so an open drawer costs a single full-screen draw. */
    private void setHomeContentVisible(boolean visible) {
        for (int i = 0; i < root.getChildCount(); i++) {
            View v = root.getChildAt(i);
            if (v == drawer || v == party) continue;
            if (v == npCard) { // only shown while a song is playing
                if (!visible) v.setVisibility(View.GONE);
                else onNowPlaying(NowPlaying.get(this).info());
                continue;
            }
            if (v == backA && !visible) { v.setVisibility(View.INVISIBLE); continue; }
            if (v == backA) continue; // backA is only shown during a crossfade
            v.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
        }
    }

    private void restoreHomeBackground() {
        drawer.setBackground(drawerBg != null ? drawerBg : new ColorDrawable(t.drawerBg));
        root.setBackground(Theme.CINEMA.equals(t.id) ? null : homeBg);
        setHomeContentVisible(true);
    }

    private void closeDrawer() {
        if (!drawerOpen) return;
        drawerOpen = false;
        restoreHomeBackground();
        if (rowScroll != null) rowScroll.setVisibility(View.VISIBLE);
        drawer.animate().translationY(sh).setDuration(220).setInterpolator(decel).withLayer()
                .withEndAction(() -> drawer.setVisibility(View.GONE)).start();
        if (allAppsControl != null) allAppsControl.requestFocus();
    }

    private void closeDrawerNow() {
        drawerOpen = false;
        drawer.animate().cancel();
        drawer.setVisibility(View.GONE);
        restoreHomeBackground();
        if (rowScroll != null) rowScroll.setVisibility(View.VISIBLE);
    }

    // ================================================================== menus

    void homeMenu(Apps.App a) {
        List<Apps.App> home = homeApps();
        int i = home.indexOf(a);
        String[] items = {"Move left", "Move right", "Remove from home", "App info"};
        new AlertDialog.Builder(this, dialogTheme()).setTitle(a.label).setItems(items, (d, which) -> {
            List<Apps.App> h = new ArrayList<>(home);
            if (which == 0 && i > 0) { h.remove(i); h.add(i - 1, a); }
            else if (which == 1 && i >= 0 && i < h.size() - 1) { h.remove(i); h.add(i + 1, a); }
            else if (which == 2) { if (h.size() <= 1) { toast("Keep at least one app on home"); return; } h.remove(a); }
            else if (which == 3) { openAppInfo(a); return; }
            else return;
            focusPkg = which == 2 ? null : a.pkg;
            saveHome(h);
            fillRow();
        }).show();
    }

    private void drawerMenu(Apps.App a) {
        List<Apps.App> home = homeApps();
        boolean onHome = home.contains(a);
        String[] items = {onHome ? "Remove from home" : "Add to home", "App info"};
        new AlertDialog.Builder(this, dialogTheme()).setTitle(a.label).setItems(items, (d, which) -> {
            if (which == 1) { openAppInfo(a); return; }
            List<Apps.App> h = new ArrayList<>(home);
            if (onHome) { if (h.size() <= 1) { toast("Keep at least one app on home"); return; } h.remove(a); }
            else {
                if (h.size() >= MAX_PINNED) { toast("Home row is full"); return; }
                h.add(a);
            }
            saveHome(h);
            fillRow();
            toast(onHome ? "Removed from home" : "Added to home");
        }).show();
    }

    void showSettings() {
        int n = Theme.IDS.length;
        String[] items = new String[n + 2];
        for (int i = 0; i < n; i++) {
            items[i] = "Theme: " + Theme.NAMES[i] + (Theme.IDS[i].equals(t.id) ? "   ✓" : "");
        }
        items[n] = "New random theme each time you come home:  " + (shuffleOn() ? "ON" : "OFF");
        items[n + 1] = "TV settings";
        String addr = RemoteServer.address();
        String title = addr == null ? "Settings" : "Phone remote: " + addr.replace("http://", "") + "  ·  PIN " + RemoteServer.pin(this);
        new AlertDialog.Builder(this, dialogTheme()).setTitle(title).setItems(items, (d, which) -> {
            if (which < n) switchTheme(Theme.IDS[which]);
            else if (which == n) { setShuffle(!shuffleOn()); toast(shuffleOn() ? "Random theme: on" : "Random theme: off"); }
            else openSettings();
        }).show();
    }

    /** From the phone remote: switch now if home is showing, otherwise when you next come home. */
    static void applyThemeFromRemote(Context c, String id) {
        MainActivity m = resumed;
        if (m != null) { m.runOnUiThread(() -> m.switchTheme(id)); return; }
        c.getSharedPreferences("launcher", MODE_PRIVATE).edit().putString("next_theme", id).apply();
    }

    private int dialogTheme() {
        return t.dark() ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
    }

    // ================================================================== actions

    void launch(Apps.App a) {
        Intent i = new Intent(Intent.ACTION_MAIN)
                .addCategory(a.leanback ? Intent.CATEGORY_LEANBACK_LAUNCHER : Intent.CATEGORY_LAUNCHER)
                .setComponent(new ComponentName(a.pkg, a.cls))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(i);
        } catch (Exception ex) {
            Intent fb = getPackageManager().getLeanbackLaunchIntentForPackage(a.pkg);
            if (fb == null) fb = getPackageManager().getLaunchIntentForPackage(a.pkg);
            try {
                if (fb == null) throw ex;
                startActivity(fb.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception ex2) {
                toast("Can't open " + a.label);
                return;
            }
        }
        usage.edit().putInt(a.pkg, usage.getInt(a.pkg, 0) + 1).apply();
        a.uses++;
    }

    private void openSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ex) {
            toast("Settings unavailable");
        }
    }

    private void openAppInfo(Apps.App a) {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.pkg, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) { }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    // ================================================================== remote support

    /** Called from the remote server thread: deliver a real key press to this window. */
    void injectKey(int keyCode) {
        ui.post(() -> {
            View focused = getCurrentFocus();
            if (focused == null) {
                if (drawerOpen) drawerGrid.requestFocus(); else focusHomeFirst();
                focused = getCurrentFocus();
                if (focused == null) return;
            }
            long now = SystemClock.uptimeMillis();
            boolean handled = dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
            dispatchKeyEvent(new KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, keyCode, 0));
            if (handled) return;
            // Injected keys skip the framework's own focus navigation, so do it here.
            int dir = keyCode == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP
                    : keyCode == KeyEvent.KEYCODE_DPAD_DOWN ? View.FOCUS_DOWN
                    : keyCode == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT
                    : keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ? View.FOCUS_RIGHT : 0;
            if (dir != 0) {
                View next = focused.focusSearch(dir);
                if (next != null) next.requestFocus(dir);
            }
        });
    }

    /** This TV's vendor service drops us from the accessibility list at boot; put ourselves back. */
    private void ensureRemoteEnabled() {
        if (checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED) return;
        NowPlaying.ensureEnabled(this);
        try {
            String ours = new ComponentName(this, RemoteAccessibilityService.class).flattenToString();
            String cur = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (cur != null && (":" + cur + ":").contains(":" + ours + ":")) return;
            String next = (cur == null || cur.isEmpty() || cur.equals("null")) ? ours : cur + ":" + ours;
            Settings.Secure.putString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next);
            Settings.Secure.putInt(getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 1);
        } catch (Exception ignored) { }
    }
}
