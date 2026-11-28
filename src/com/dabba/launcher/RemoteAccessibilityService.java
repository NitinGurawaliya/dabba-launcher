package com.dabba.launcher;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.content.ContentResolver;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayDeque;

/**
 * Lets the laptop remote act on whatever app is on screen: move focus (D-pad),
 * click, back/home, type text, tap and swipe. The user turns it on once in
 * Settings > Accessibility > Dabba Remote.
 */
public class RemoteAccessibilityService extends AccessibilityService {

    static volatile RemoteAccessibilityService instance;

    @Override protected void onServiceConnected() {
        instance = this;
        try { // also listen for focus changes (phone keyboard); set here too, since TVs can cache the old XML config
            android.accessibilityservice.AccessibilityServiceInfo info = getServiceInfo();
            info.eventTypes |= AccessibilityEvent.TYPE_VIEW_FOCUSED | AccessibilityEvent.TYPE_WINDOWS_CHANGED
                    | AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
            info.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            setServiceInfo(info);
        } catch (Exception ignored) { }
        RemoteServer.ensureStarted(this);
        // If we died while asleep, never leave the TV stuck at minimum brightness.
        restoreBrightness();
        main.removeCallbacks(guardTick);
        main.postDelayed(guardTick, 60_000);
        try { // learn what's on screen right away, not only at the next window change
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null && root.getPackageName() != null) foregroundPkg = root.getPackageName().toString();
        } catch (Exception ignored) { }
    }

    @Override public boolean onUnbind(android.content.Intent intent) {
        if (sleepView != null) wake();
        instance = null;
        return super.onUnbind(intent);
    }

    @Override public void onDestroy() {
        main.removeCallbacks(guardTick);
        guardThread.shutdownNow();
        if (sleepView != null) wake();
        instance = null;
        super.onDestroy();
    }

    // ------------------------------------------------------------------ memory guard

    /** App currently on screen (from window changes), so the memory guard never closes it. */
    static volatile String foregroundPkg = "";
    private final java.util.concurrent.ExecutorService guardThread = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final Runnable guardTick = new Runnable() {
        @Override public void run() {
            final String fg = foregroundPkg;
            guardThread.execute(() -> MemoryGuard.check(RemoteAccessibilityService.this, fg, false));
            main.postDelayed(this, 60_000);
        }
    };

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && event.getPackageName() != null) {
            String p = event.getPackageName().toString();
            if (!p.equals("com.android.systemui") && !p.equals(getPackageName() + ".overlay")) foregroundPkg = p;
        }
        if (type == AccessibilityEvent.TYPE_VIEW_FOCUSED || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            main.removeCallbacks(kbCheck); // events come in bursts: look once things settle
            main.postDelayed(kbCheck, 180);
        }
    }

    // ------------------------------------------------------------------ text fields -> phone keyboard

    /** True while the TV wants typing: a text field has focus, or the TV's own keyboard is up. */
    static volatile boolean kbActive;
    static volatile boolean kbPassword;
    /** The TV's own on-screen keyboard is showing (it grabs the normal Enter key for itself). */
    static volatile boolean kbIme;
    static volatile String kbHint = "", kbText = "";
    private String kbKey = "";
    private final Runnable kbCheck = this::checkKeyboard;

    /** Re-reads what has focus and tells the phone remote if typing started, stopped or moved field. */
    void checkKeyboard() {
        boolean ime = false;
        try {
            for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD) { ime = true; break; }
            }
        } catch (Exception ignored) { }
        AccessibilityNodeInfo f = null;
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null) f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        } catch (Exception ignored) { }
        boolean editable = f != null && f.isEditable();
        String hint = "", text = "", key = ime ? "ime" : "";
        boolean password = false;
        if (editable) {
            CharSequence h = Build.VERSION.SDK_INT >= 26 ? f.getHintText() : null;
            if (h == null || h.length() == 0) h = f.getContentDescription();
            hint = h == null ? "" : h.toString();
            boolean showingHint = Build.VERSION.SDK_INT >= 26 && f.isShowingHintText();
            CharSequence t = f.getText();
            text = showingHint || t == null ? "" : t.toString();
            if (!hint.isEmpty() && text.equals(hint)) text = ""; // older Android reports the hint as the text
            password = f.isPassword();
            if (password) text = "";
            key = f.getWindowId() + ":" + f.hashCode();
        }
        boolean active = editable || ime;
        kbIme = ime;
        if (active == kbActive && key.equals(kbKey)) return;
        kbKey = key;
        kbHint = hint; kbText = text; kbPassword = password;
        kbActive = active;
        RemoteServer.keyboardChanged();
    }
    @Override public void onInterrupt() { }

    // ------------------------------------------------------------------ mouse cursor

    private View cursor;
    private WindowManager.LayoutParams cursorLp;
    private float cx = -1, cy = -1, pendDx, pendDy;
    private boolean movePosted;
    private final Runnable hideCursor = () -> { if (cursor != null) cursor.setVisibility(View.INVISIBLE); };

    /** Cursor hotspot in screen pixels (shown at the centre the first time). */
    synchronized int[] cursorPos() {
        if (cx < 0) { int[] s = screen(); cx = s[0] / 2f; cy = s[1] / 2f; }
        return new int[]{Math.round(cx), Math.round(cy)};
    }

    /** Moves the cursor by (dx, dy) screen pixels. Many small moves are merged into one window update. */
    void moveCursor(float dx, float dy) {
        synchronized (this) {
            pendDx += dx;
            pendDy += dy;
            if (movePosted) return;
            movePosted = true;
        }
        main.post(() -> {
            float mx, my;
            synchronized (this) { mx = pendDx; my = pendDy; pendDx = pendDy = 0; movePosted = false; }
            showCursorAt(mx, my);
        });
    }

    /** Makes the cursor visible (e.g. before a click) without moving it. */
    void pokeCursor() { main.post(() -> showCursorAt(0, 0)); }

    private void showCursorAt(float dx, float dy) {
        int[] s = screen();
        int[] p = cursorPos();
        synchronized (this) {
            cx = Math.max(0, Math.min(s[0] - 1, p[0] + dx));
            cy = Math.max(0, Math.min(s[1] - 1, p[1] + dy));
        }
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (cursor == null) {
            cursor = new CursorView(this, Math.round(s[0] / 1280f * 30));
            cursorLp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            cursorLp.gravity = Gravity.TOP | Gravity.START;
            cursorLp.x = Math.round(cx);
            cursorLp.y = Math.round(cy);
            try { wm.addView(cursor, cursorLp); } catch (Exception e) { cursor = null; return; }
        } else {
            cursorLp.x = Math.round(cx);
            cursorLp.y = Math.round(cy);
            cursor.setVisibility(View.VISIBLE);
            try { wm.updateViewLayout(cursor, cursorLp); } catch (Exception ignored) { }
        }
        main.removeCallbacks(hideCursor);
        main.postDelayed(hideCursor, 8000); // fades away when you stop using the touchpad
    }

    /** Classic arrow pointer: white with a dark outline, hotspot at the top-left tip. */
    private static final class CursorView extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arrow = new Path();
        private final int size;

        CursorView(android.content.Context c, int size) {
            super(c);
            this.size = size;
            fill.setColor(Color.WHITE);
            line.setColor(0xE6000000);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(Math.max(1.5f, size / 14f));
            line.setStrokeJoin(Paint.Join.ROUND);
            float k = size / 24f, o = line.getStrokeWidth();
            arrow.moveTo(o, o);
            arrow.lineTo(o, o + 19 * k);
            arrow.lineTo(o + 5 * k, o + 14.5f * k);
            arrow.lineTo(o + 8.5f * k, o + 22 * k);
            arrow.lineTo(o + 11.5f * k, o + 20.5f * k);
            arrow.lineTo(o + 8f * k, o + 13.5f * k);
            arrow.lineTo(o + 14.5f * k, o + 13.5f * k);
            arrow.close();
        }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(size, size); }

        @Override protected void onDraw(Canvas c) {
            c.drawPath(arrow, fill);
            c.drawPath(arrow, line);
        }
    }

    // ------------------------------------------------------------------ sleep (screen off, sound on)

    private final Handler main = new Handler(Looper.getMainLooper());
    private View sleepView;

    boolean isSleeping() { return sleepView != null; }

    /** Black layer over everything + backlight to minimum. Audio and video keep playing underneath. */
    void sleep() {
        main.post(() -> {
            if (sleepView != null) return;
            FrameLayout v = new FrameLayout(this);
            v.setBackgroundColor(Color.BLACK);
            TextView hint = new TextView(this);
            hint.setText("Screen off  ·  sound still playing  ·  press any button to wake");
            hint.setTextColor(0xFF3A3A3A);
            hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            v.addView(hint, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            hint.animate().alpha(0f).setStartDelay(3000).setDuration(1500).start();
            v.setOnClickListener(x -> wake());

            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                            | WindowManager.LayoutParams.FLAG_FULLSCREEN,
                    PixelFormat.OPAQUE);
            lp.screenBrightness = 0f;
            try {
                ((WindowManager) getSystemService(WINDOW_SERVICE)).addView(v, lp);
                sleepView = v;
            } catch (Exception e) {
                return;
            }
            dimBacklight();
            setKeyFilter(true);
        });
    }

    /** Only intercept remote buttons while asleep, so normal key presses keep zero extra latency. */
    private void setKeyFilter(boolean on) {
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info == null) return;
            if (on) info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
            else info.flags &= ~AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
            setServiceInfo(info);
        } catch (Exception ignored) { }
    }

    void wake() {
        main.post(() -> {
            View v = sleepView;
            sleepView = null;
            if (v != null) {
                try { ((WindowManager) getSystemService(WINDOW_SERVICE)).removeView(v); } catch (Exception ignored) { }
            }
            restoreBrightness();
            setKeyFilter(false);
        });
    }

    private void dimBacklight() {
        if (!Settings.System.canWrite(this)) return;
        SharedPreferences p = getSharedPreferences("sleep", MODE_PRIVATE);
        try {
            ContentResolver cr = getContentResolver();
            int cur = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 102);
            if (!p.contains("brightness")) p.edit().putInt("brightness", cur).commit();
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 0);
        } catch (Exception ignored) { }
    }

    private void restoreBrightness() {
        SharedPreferences p = getSharedPreferences("sleep", MODE_PRIVATE);
        if (!p.contains("brightness")) return;
        int saved = p.getInt("brightness", 102);
        try {
            if (Settings.System.canWrite(this)) {
                Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, saved);
            }
        } catch (Exception ignored) { }
        p.edit().remove("brightness").apply();
    }

    /** While asleep, any button wakes the screen, except volume, so you can adjust it in the dark. */
    @Override protected boolean onKeyEvent(KeyEvent e) {
        if (sleepView == null) return false;
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN
                || k == KeyEvent.KEYCODE_VOLUME_MUTE || k == KeyEvent.KEYCODE_MUTE) return false;
        if (e.getAction() == KeyEvent.ACTION_UP) wake();
        return true; // swallow the press so it doesn't also pause or change the video
    }

    // ------------------------------------------------------------------ keys

    boolean key(String k) {
        switch (k) {
            case "back":          return performGlobalAction(GLOBAL_ACTION_BACK);
            case "home":          return performGlobalAction(GLOBAL_ACTION_HOME);
            case "recents":       return performGlobalAction(GLOBAL_ACTION_RECENTS);
            case "notifications": return performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);
            case "power":         return performGlobalAction(GLOBAL_ACTION_POWER_DIALOG);
            case "up":    return move(View.FOCUS_UP,    33 <= Build.VERSION.SDK_INT ? GLOBAL_ACTION_DPAD_UP : -1);
            case "down":  return move(View.FOCUS_DOWN,  33 <= Build.VERSION.SDK_INT ? GLOBAL_ACTION_DPAD_DOWN : -1);
            case "left":  return move(View.FOCUS_LEFT,  33 <= Build.VERSION.SDK_INT ? GLOBAL_ACTION_DPAD_LEFT : -1);
            case "right": return move(View.FOCUS_RIGHT, 33 <= Build.VERSION.SDK_INT ? GLOBAL_ACTION_DPAD_RIGHT : -1);
            case "ok":    return ok();
            default:      return false;
        }
    }

    private boolean move(int dir, int globalAction) {
        if (globalAction >= 0) return performGlobalAction(globalAction); // Android 13+: real D-pad
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (f == null) {
            AccessibilityNodeInfo first = find(root, n -> n.isFocusable() && n.isVisibleToUser());
            return first != null && first.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        }
        AccessibilityNodeInfo next = f.focusSearch(dir);
        if (next != null && !next.equals(f) && next.performAction(AccessibilityNodeInfo.ACTION_FOCUS)) return true;
        // Nothing focusable that way: scroll the nearest scrollable container instead.
        for (AccessibilityNodeInfo p = f; p != null; p = p.getParent()) {
            if (p.isScrollable()) {
                boolean fwd = dir == View.FOCUS_DOWN || dir == View.FOCUS_RIGHT;
                return p.performAction(fwd ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                                           : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
            }
        }
        return false;
    }

    private boolean ok() {
        if (Build.VERSION.SDK_INT >= 33 && performGlobalAction(GLOBAL_ACTION_DPAD_CENTER)) return true;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (f == null) f = root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
        if (f == null) return false;
        for (AccessibilityNodeInfo n = f; n != null; n = n.getParent()) {
            if (n.isClickable()) return n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
        Rect r = new Rect();
        f.getBoundsInScreen(r);
        return tapPx(r.centerX(), r.centerY());
    }

    // ------------------------------------------------------------------ text

    boolean setText(String text) {
        AccessibilityNodeInfo e = editable();
        if (e == null) return false;
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        return e.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
    }

    boolean enter() {
        AccessibilityNodeInfo e = editable();
        if (e == null || Build.VERSION.SDK_INT < 30) return false;
        return e.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId());
    }

    private AccessibilityNodeInfo editable() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        AccessibilityNodeInfo f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (f != null && f.isEditable()) return f;
        return find(root, n -> n.isEditable() && n.isVisibleToUser());
    }

    // ------------------------------------------------------------------ gestures

    /** x, y are fractions (0..1) of the screen. */
    boolean tap(float x, float y) {
        int[] s = screen();
        return tapPx(Math.round(x * s[0]), Math.round(y * s[1]));
    }

    boolean swipe(float x1, float y1, float x2, float y2) {
        int[] s = screen();
        Path p = new Path();
        p.moveTo(x1 * s[0], y1 * s[1]);
        p.lineTo(x2 * s[0], y2 * s[1]);
        return gesture(p, 250);
    }

    private boolean tapPx(int x, int y) {
        Path p = new Path();
        p.moveTo(x, y);
        return gesture(p, 60);
    }

    private boolean gesture(Path p, long ms) {
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, ms)).build();
        return dispatchGesture(g, null, null);
    }

    private int[] screen() {
        DisplayMetrics dm = new DisplayMetrics();
        ((WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
        return new int[]{dm.widthPixels, dm.heightPixels};
    }

    // ------------------------------------------------------------------ tree search

    interface Match { boolean test(AccessibilityNodeInfo n); }

    private static AccessibilityNodeInfo find(AccessibilityNodeInfo root, Match m) {
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        int budget = 2000;
        while (!q.isEmpty() && budget-- > 0) {
            AccessibilityNodeInfo n = q.poll();
            if (m.test(n)) return n;
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) q.add(c);
            }
        }
        return null;
    }
}
