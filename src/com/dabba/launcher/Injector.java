package com.dabba.launcher;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;

/**
 * Tiny helper process started through the TV's own debug service (shell user), which is
 * allowed to inject real input. It reads one command per line from stdin:
 *
 *   <keycode>                 press a key (like the physical remote)
 *   t x y                     tap at screen pixel (x, y)
 *   l x y                     long-press at (x, y)
 *   s x y amount              mouse-wheel scroll at (x, y); amount > 0 scrolls down
 *   d x1 y1 x2 y2 ms          drag from (x1, y1) to (x2, y2) over ms milliseconds
 *   x package                 fully close an app (memory guard; only used for the Play Store)
 *   b package                 close an app's background processes (memory guard)
 *   w text                    type text as key presses (URL-encoded, like `input text`)
 *
 * Run as: CLASSPATH=<this apk> app_process /system/bin com.dabba.launcher.Injector
 */
public final class Injector {

    private static Object manager;
    private static Method inject;

    public static void main(String[] args) throws Exception {
        Class<?> im = Class.forName("android.hardware.input.InputManager");
        manager = im.getMethod("getInstance").invoke(null);
        inject = im.getMethod("injectInputEvent", android.view.InputEvent.class, int.class);
        System.out.println("ready");
        System.out.flush();
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        String line;
        while ((line = in.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty()) continue;
            try {
                String[] p = line.split(" ");
                switch (p[0]) {
                    case "t": tap(f(p[1]), f(p[2]), 40); break;
                    case "l": tap(f(p[1]), f(p[2]), 650); break;
                    case "s": scroll(f(p[1]), f(p[2]), f(p[3])); break;
                    case "d": drag(f(p[1]), f(p[2]), f(p[3]), f(p[4]), (int) f(p[5])); break;
                    case "x": activityManager("forceStopPackage", p[1]); break;      // fully close an app
                    case "b": activityManager("killBackgroundProcesses", p[1]); break; // close only if in background
                    case "g": System.out.println("removed " + removeHiddenGoogleSignIn()); break;
                    case "n": System.out.println(nowPlaying()); break;
                    case "w": type(java.net.URLDecoder.decode(p.length > 1 ? p[1] : "", "UTF-8")); break;
                    default: key(Integer.parseInt(p[0]));
                }
                System.out.println("ok");
            } catch (Exception e) {
                System.out.println("err " + e);
            }
            System.out.flush();
        }
    }

    private static float f(String s) { return Float.parseFloat(s); }

    /**
     * What's playing, from the system's media-session report (this low-memory TV doesn't let apps
     * use notification listeners). One line: "np\tpackage\tstate\ttitle\tartist" (state 3 = playing).
     */
    private static String nowPlaying() throws Exception {
        Process p = Runtime.getRuntime().exec(new String[]{"dumpsys", "media_session"});
        BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
        String line, pkg = null, best = null, first = null;
        int state = -1;
        while ((line = r.readLine()) != null) {
            String s = line.trim();
            if (s.startsWith("package=")) { pkg = s.substring(8); state = -1; }
            else if (s.startsWith("state=PlaybackState {state=")) {
                try { state = Integer.parseInt(s.substring(27, s.indexOf(',', 27)).trim()); } catch (Exception ignored) { }
            } else if (s.startsWith("metadata:") && pkg != null) {
                int d = s.indexOf("description=");
                String desc = d < 0 ? "" : s.substring(d + 12);
                String[] parts = desc.split(", ");
                String title = parts.length > 0 ? parts[0] : "", artist = parts.length > 1 ? parts[1] : "";
                if (title.equals("null")) title = "";
                if (artist.equals("null")) artist = "";
                String out = "np\t" + pkg + "\t" + state + "\t" + title + "\t" + artist;
                if (first == null) first = out;
                if (state == 3 && best == null) best = out;
            }
        }
        p.waitFor();
        return best != null ? best : first != null ? first : "np\t\t0\t\t";
    }

    /**
     * Google Play services keeps opening sign-in/consent screens in the background on this TV
     * (each holds 40-70 MB). Remove those tasks, unless one is the visible (front) screen.
     */
    private static int removeHiddenGoogleSignIn() throws Exception {
        Object svc = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
        java.util.List<?> stacks = (java.util.List<?>) svc.getClass().getMethod("getAllStackInfos").invoke(svc);
        // The stack with the remote's focus is what you're actually using: never touch it.
        // ("visible" can't be trusted: the sign-in screen reports itself visible while hidden.)
        int focused = -1;
        try {
            Object f = svc.getClass().getMethod("getFocusedStackInfo").invoke(svc);
            if (f != null) focused = f.getClass().getField("stackId").getInt(f);
        } catch (Exception ignored) { }
        int removed = 0;
        for (Object si : stacks) {
            if (si.getClass().getField("stackId").getInt(si) == focused) continue;
            String[] names = (String[]) si.getClass().getField("taskNames").get(si);
            boolean signIn = false;
            if (names != null) for (String n : names) {
                if (n.startsWith("com.google.android.gms/") && (n.contains(".auth.") || n.contains(".signin."))) signIn = true;
            }
            if (!signIn) continue;
            int stackId = si.getClass().getField("stackId").getInt(si);
            svc.getClass().getMethod("removeStack", int.class).invoke(svc, stackId);
            removed++;
        }
        return removed;
    }

    /** Calls IActivityManager.<method>(pkg, user 0) with shell privileges (used by the memory guard). */
    private static void activityManager(String method, String pkg) throws Exception {
        Object svc = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
        svc.getClass().getMethod(method, String.class, int.class).invoke(svc, pkg, 0);
    }

    private static void send(android.view.InputEvent e) throws Exception {
        inject.invoke(manager, e, 0); // async: never block on a busy app
    }

    /** Types text the way a hardware keyboard would (for search boxes that aren't real text fields). */
    private static void type(String text) throws Exception {
        if (text.isEmpty()) return;
        KeyEvent[] events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(text.toCharArray());
        if (events == null) { // characters the keymap can't produce: send them one by one as text events
            long now = SystemClock.uptimeMillis();
            send(new KeyEvent(now, text, KeyCharacterMap.VIRTUAL_KEYBOARD, 0));
            return;
        }
        for (KeyEvent e : events) send(KeyEvent.changeTimeRepeat(e, SystemClock.uptimeMillis(), 0));
    }

    private static void key(int code) throws Exception {
        long now = SystemClock.uptimeMillis();
        send(keyEvent(now, now, KeyEvent.ACTION_DOWN, code));
        send(keyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code));
    }

    private static KeyEvent keyEvent(long down, long time, int action, int code) {
        return new KeyEvent(down, time, action, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD | InputDevice.SOURCE_DPAD);
    }

    private static MotionEvent touch(long down, long time, int action, float x, float y) {
        MotionEvent e = MotionEvent.obtain(down, time, action, x, y, 0);
        e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        return e;
    }

    private static void tap(float x, float y, long holdMs) throws Exception {
        long down = SystemClock.uptimeMillis();
        send(touch(down, down, MotionEvent.ACTION_DOWN, x, y));
        Thread.sleep(holdMs);
        send(touch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y));
    }

    private static void drag(float x1, float y1, float x2, float y2, int ms) throws Exception {
        long down = SystemClock.uptimeMillis();
        send(touch(down, down, MotionEvent.ACTION_DOWN, x1, y1));
        int steps = Math.max(4, ms / 16);
        for (int i = 1; i <= steps; i++) {
            float k = i / (float) steps;
            Thread.sleep(Math.max(1, ms / steps));
            send(touch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, x1 + (x2 - x1) * k, y1 + (y2 - y1) * k));
        }
        send(touch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x2, y2));
    }

    /** Mouse-wheel style scroll (most lists and web pages understand it). */
    private static void scroll(float x, float y, float amount) throws Exception {
        MotionEvent.PointerProperties[] props = {new MotionEvent.PointerProperties()};
        props[0].id = 0;
        props[0].toolType = MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords[] coords = {new MotionEvent.PointerCoords()};
        coords[0].x = x;
        coords[0].y = y;
        coords[0].setAxisValue(MotionEvent.AXIS_VSCROLL, -amount); // wheel up is positive
        long now = SystemClock.uptimeMillis();
        MotionEvent e = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1, props, coords,
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0);
        send(e);
    }
}
