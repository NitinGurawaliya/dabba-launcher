package com.dabba.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioManager;
import android.provider.Settings;
import android.view.KeyEvent;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.regex.Pattern;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tiny HTTP server on port 8765: serves the remote page and handles its commands.
 * Every command needs the 6-digit PIN shown on the TV's home screen.
 */
final class RemoteServer {

    static final int PORT = 8765;
    private static RemoteServer instance;

    private final Context ctx;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final ExecutorService actions = Executors.newSingleThreadExecutor();
    private int badPins;
    private long lockedUntil;
    /** Open phone connections, so the TV can tell them when a text field wants typing. */
    private final java.util.concurrent.CopyOnWriteArrayList<OutputStream> wsClients = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** What we last put in the focused field, so key-press typing can send only the difference. */
    private volatile String lastTyped = "";

    private RemoteServer(Context c) { ctx = c.getApplicationContext(); }

    // ------------------------------------------------------------------ phone keyboard

    /** Called by the accessibility service when a text field gains or loses focus on the TV. */
    static void keyboardChanged() {
        RemoteServer r = instance;
        if (r == null) return;
        r.lastTyped = RemoteAccessibilityService.kbText;
        String msg = "kb " + kbJson();
        for (OutputStream o : r.wsClients) r.pool.execute(() -> wsPush(o, msg));
    }

    private static String kbJson() {
        return "{\"on\":" + RemoteAccessibilityService.kbActive + ",\"pw\":" + RemoteAccessibilityService.kbPassword
                + ",\"hint\":" + json(RemoteAccessibilityService.kbHint) + ",\"text\":" + json(RemoteAccessibilityService.kbText) + "}";
    }

    /** One text frame from the TV to a phone (server frames are not masked). */
    private static void wsPush(OutputStream o, String text) {
        byte[] p = text.getBytes(StandardCharsets.UTF_8);
        try {
            synchronized (o) {
                if (p.length < 126) o.write(new byte[]{(byte) 0x81, (byte) p.length});
                else o.write(new byte[]{(byte) 0x81, 126, (byte) (p.length >> 8), (byte) p.length});
                o.write(p);
                o.flush();
            }
        } catch (IOException ignored) { }
    }

    /**
     * Makes the focused field on the TV hold exactly `full`. Real text fields get it in one go; search
     * boxes that aren't text fields (YouTube's, for one) get the difference as key presses.
     */
    private void typeText(String full) {
        RemoteAccessibilityService s = RemoteAccessibilityService.instance;
        if (s != null && s.setText(full)) { lastTyped = full; return; }
        String last = lastTyped;
        int same = 0;
        while (same < last.length() && same < full.length() && last.charAt(same) == full.charAt(same)) same++;
        KeySender k = KeySender.get(ctx);
        for (int i = last.length(); i > same; i--) k.press(KeyEvent.KEYCODE_DEL);
        if (same < full.length()) k.type(full.substring(same));
        lastTyped = full;
    }

    /**
     * The keyboard's Go / Search / Enter key. While the TV's own on-screen keyboard is up it takes a
     * normal Enter as "press the highlighted key", so send the number-pad Enter, which text fields
     * treat as Go but the on-screen keyboard lets through.
     */
    private boolean enterText() {
        RemoteAccessibilityService s = RemoteAccessibilityService.instance;
        if (s != null && s.enter()) return true;
        // No real text field (e.g. YouTube's own search keyboard, which shows results as you type):
        // Enter would press whatever button has focus there, such as voice search, so leave it alone.
        if (!RemoteAccessibilityService.kbActive) return false;
        int code = RemoteAccessibilityService.kbIme ? KeyEvent.KEYCODE_NUMPAD_ENTER : KeyEvent.KEYCODE_ENTER;
        return KeySender.get(ctx).press(code);
    }

    static synchronized void ensureStarted(Context c) {
        if (instance != null) return;
        instance = new RemoteServer(c);
        instance.start();
        // Start the key helper now, so the first button press from the phone is already instant.
        final Context app = c.getApplicationContext();
        instance.actions.execute(() -> KeySender.get(app).available());
    }

    // ------------------------------------------------------------------ PIN + address

    static String pin(Context c) {
        SharedPreferences p = c.getSharedPreferences("remote", Context.MODE_PRIVATE);
        String pin = p.getString("pin", null);
        if (pin == null) {
            pin = String.format(Locale.US, "%06d", new SecureRandom().nextInt(1_000_000));
            p.edit().putString("pin", pin).apply();
        }
        return pin;
    }

    static String address() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                        return "http://" + a.getHostAddress() + ":" + PORT;
                    }
                }
            }
        } catch (Exception ignored) { }
        return null;
    }

    // ------------------------------------------------------------------ server loop

    private void start() {
        Thread t = new Thread(() -> {
            try (ServerSocket ss = new ServerSocket()) {
                ss.setReuseAddress(true);
                ss.bind(new InetSocketAddress(PORT));
                while (true) {
                    Socket s = ss.accept();
                    pool.execute(() -> handle(s));
                }
            } catch (IOException e) {
                synchronized (RemoteServer.class) { instance = null; }
            }
        }, "remote-http");
        t.setDaemon(true);
        t.start();
    }

    /**
     * One connection can carry many requests (keep-alive), so the phone doesn't pay for a new
     * connection on every button press. "/ws" upgrades to a WebSocket for the mouse and keys.
     */
    private void handle(Socket sock) {
        try (Socket s = sock) {
            s.setSoTimeout(15000);
            s.setTcpNoDelay(true);
            InputStream in = new java.io.BufferedInputStream(s.getInputStream(), 4096);
            OutputStream out = new java.io.BufferedOutputStream(s.getOutputStream(), 8192);
            while (true) {
                String request = readLine(in);
                if (request == null || request.isEmpty()) return;
                String wsKey = null, line;
                boolean close = false;
                while ((line = readLine(in)) != null && !line.isEmpty()) {
                    int c = line.indexOf(':');
                    if (c < 0) continue;
                    String h = line.substring(0, c).trim().toLowerCase(Locale.ROOT), v = line.substring(c + 1).trim();
                    if (h.equals("sec-websocket-key")) wsKey = v;
                    else if (h.equals("connection") && v.equalsIgnoreCase("close")) close = true;
                }

                String[] parts = request.split(" ");
                if (parts.length < 2) return;
                String target = parts[1];
                int qi = target.indexOf('?');
                String path = qi < 0 ? target : target.substring(0, qi);
                Map<String, String> q = parseQuery(qi < 0 ? "" : target.substring(qi + 1));

                if (path.equals("/")) {
                    send(out, 200, "text/html; charset=utf-8", asset("remote.html"));
                } else if (!checkPin(q.get("pin"))) {
                    send(out, 403, "text/plain", "bad-pin".getBytes(StandardCharsets.UTF_8));
                } else if (path.equals("/ws") && wsKey != null) {
                    webSocket(s, in, out, wsKey);
                    return;
                } else if (path.equals("/stream")) {
                    stream(out);
                    return;
                } else if (path.equals("/icon")) {
                    byte[] png = icon(q.get("pkg"));
                    if (png == null) send(out, 404, "text/plain", "no icon".getBytes(StandardCharsets.UTF_8));
                    else sendCached(out, "image/png", png);
                } else {
                    String result = command(path, q);
                    send(out, result == null ? 404 : 200, "application/json",
                            (result == null ? "{\"error\":\"unknown\"}" : result).getBytes(StandardCharsets.UTF_8));
                }
                if (close) return;
            }
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ WebSocket (mouse + keys)

    /** Minimal WebSocket: the phone streams small text commands; each is handled right away. */
    private void webSocket(Socket s, InputStream in, OutputStream out, String key) throws Exception {
        byte[] sha = java.security.MessageDigest.getInstance("SHA-1")
                .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII));
        String accept = android.util.Base64.encodeToString(sha, android.util.Base64.NO_WRAP);
        out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
        s.setSoTimeout(0);
        wsClients.add(out);
        wsPush(out, "kb " + kbJson()); // a phone that connects while a text field is open gets the keyboard
        try {
            while (true) {
                int b0 = in.read(), b1 = in.read();
                if (b0 < 0 || b1 < 0) return;
                int op = b0 & 0x0F;
                long len = b1 & 0x7F;
                if (len == 126) len = (in.read() << 8) | in.read();
                else if (len == 127) { len = 0; for (int i = 0; i < 8; i++) len = (len << 8) | in.read(); }
                if (len > 65536) return;
                byte[] mask = new byte[4];
                if ((b1 & 0x80) != 0) readFully(in, mask);
                byte[] p = new byte[(int) len];
                readFully(in, p);
                if ((b1 & 0x80) != 0) for (int i = 0; i < p.length; i++) p[i] ^= mask[i & 3];
                if (op == 8) { synchronized (out) { out.write(new byte[]{(byte) 0x88, 0}); out.flush(); } return; }
                if (op == 9) { synchronized (out) { out.write(new byte[]{(byte) 0x8A, 0}); out.flush(); } continue; }
                if (op == 1) for (String cmd : new String(p, StandardCharsets.UTF_8).split("\n")) wsCommand(cmd.trim());
            }
        } finally {
            wsClients.remove(out);
        }
    }

    private void wsCommand(String cmd) {
        if (cmd.isEmpty()) return;
        String[] a = cmd.split(" ");
        RemoteAccessibilityService s = RemoteAccessibilityService.instance;
        try {
            switch (a[0]) {
                case "m": // move cursor
                    if (s != null) s.moveCursor(Float.parseFloat(a[1]), Float.parseFloat(a[2]));
                    break;
                case "c":
                case "l": { // click / long-press at the cursor
                    if (s == null) break;
                    s.pokeCursor();
                    int[] pos = s.cursorPos();
                    boolean lp = a[0].equals("l");
                    actions.execute(() -> { if (lp) KeySender.get(ctx).longPress(pos[0], pos[1]); else KeySender.get(ctx).tap(pos[0], pos[1]); });
                    break;
                }
                case "s": { // wheel scroll at the cursor
                    if (s == null) break;
                    s.pokeCursor();
                    int[] pos = s.cursorPos();
                    float amount = Float.parseFloat(a[1]);
                    actions.execute(() -> KeySender.get(ctx).scroll(pos[0], pos[1], amount));
                    break;
                }
                case "k": { // real key press
                    int code = realKeyCode(a[1]);
                    if (code != 0) actions.execute(() -> KeySender.get(ctx).press(code));
                    break;
                }
                case "t": { // phone keyboard: the whole field's text, URL-encoded
                    String text = a.length > 1 ? URLDecoder.decode(a[1], "UTF-8") : "";
                    actions.execute(() -> typeText(text));
                    break;
                }
                case "e": // phone keyboard: Go / Search / Enter
                    actions.execute(this::enterText);
                    break;
                case "r": { // phone keyboard opened: this is what its box holds now (start point for key typing)
                    String text = a.length > 1 ? URLDecoder.decode(a[1], "UTF-8") : "";
                    actions.execute(() -> lastTyped = text);
                    break;
                }
                default:
            }
        } catch (Exception ignored) { }
    }

    private static void readFully(InputStream in, byte[] b) throws IOException {
        int off = 0;
        while (off < b.length) {
            int n = in.read(b, off, b.length - off);
            if (n < 0) throw new IOException("closed");
            off += n;
        }
    }

    private synchronized boolean checkPin(String given) {
        long now = System.currentTimeMillis();
        if (now < lockedUntil) return false;
        if (pin(ctx).equals(given)) { badPins = 0; return true; }
        if (++badPins >= 10) { badPins = 0; lockedUntil = now + 60_000; } // slow down guessing
        return false;
    }

    // ------------------------------------------------------------------ commands

    private String command(String path, Map<String, String> q) throws Exception {
        RemoteAccessibilityService a11y = RemoteAccessibilityService.instance;
        switch (path) {
            case "/status": {
                SharedPreferences lp = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE);
                String next = lp.getString("next_theme", null);
                String theme = next != null ? next : lp.getString("theme", Theme.AURORA);
                return "{\"a11y\":" + (a11y != null) + ",\"capture\":" + CaptureService.running
                        + ",\"sleeping\":" + (a11y != null && a11y.isSleeping())
                        + ",\"theme\":" + json(theme) + ",\"shuffle\":" + lp.getBoolean("shuffle", true)
                        + ",\"party\":" + json(PartyView.mode)
                        + ",\"partyOn\":" + lp.getBoolean("party", true)
                        + ",\"kb\":" + kbJson() + "}";
            }

            case "/sleep": {
                if (a11y == null) return "{\"ok\":false,\"error\":\"a11y-off\"}";
                String on = q.containsKey("on") ? q.get("on") : "toggle";
                boolean target = on.equals("toggle") ? !a11y.isSleeping() : on.equals("1");
                if (target) a11y.sleep(); else a11y.wake();
                return "{\"ok\":true,\"sleeping\":" + target + "}";
            }

            case "/key": {
                String k = q.get("k");
                if (k == null) return ok(false);
                // Best: a real key press, exactly like the physical remote (works in YouTube etc.).
                int real = realKeyCode(k);
                if (real != 0 && run(() -> KeySender.get(ctx).press(real))) return ok(true);
                // Our own home screen: inject real key presses directly (works even without accessibility).
                MainActivity home = MainActivity.resumed;
                int code = dpadCode(k);
                if (home != null && code != 0) { home.injectKey(code); return ok(true); }
                if (k.startsWith("vol")) return ok(volume(k));
                if (a11y == null) return "{\"ok\":false,\"error\":\"a11y-off\"}";
                return ok(run(() -> a11y.key(k)));
            }
            // ---- mouse / touchpad
            case "/mouse/move":
                if (a11y == null) return "{\"ok\":false,\"error\":\"a11y-off\"}";
                a11y.moveCursor(num(q, "dx"), num(q, "dy"));
                return ok(true);
            case "/mouse/click":
            case "/mouse/long": {
                if (a11y == null) return "{\"ok\":false,\"error\":\"a11y-off\"}";
                a11y.pokeCursor();
                int[] p = a11y.cursorPos();
                boolean longPress = path.endsWith("long");
                return ok(run(() -> longPress ? KeySender.get(ctx).longPress(p[0], p[1]) : KeySender.get(ctx).tap(p[0], p[1])));
            }
            case "/mouse/scroll": {
                if (a11y == null) return "{\"ok\":false,\"error\":\"a11y-off\"}";
                a11y.pokeCursor();
                int[] p = a11y.cursorPos();
                float amount = num(q, "dy");
                return ok(run(() -> KeySender.get(ctx).scroll(p[0], p[1], amount)));
            }
            case "/mouse/drag": { // press at the cursor, move by (dx, dy), release; the cursor follows
                if (a11y == null) return "{\"ok\":false,\"error\":\"a11y-off\"}";
                int[] p = a11y.cursorPos();
                int dx = Math.round(num(q, "dx")), dy = Math.round(num(q, "dy"));
                boolean done = run(() -> KeySender.get(ctx).drag(p[0], p[1], p[0] + dx, p[1] + dy, 260));
                a11y.moveCursor(dx, dy);
                return ok(done);
            }

            case "/text": { // phone keyboard over plain HTTP (when the WebSocket is down)
                String text = q.containsKey("s") ? q.get("s") : "";
                return ok(run(() -> { typeText(text); return true; }));
            }
            case "/enter":
                return ok(run(this::enterText));
            case "/kbreset": { // phone keyboard opened (HTTP fallback of the "r" command)
                String text = q.containsKey("s") ? q.get("s") : "";
                return ok(run(() -> { lastTyped = text; return true; }));
            }
            case "/tap":
                if (a11y == null) return "{\"ok\":false,\"error\":\"a11y-off\"}";
                return ok(a11y.tap(f(q, "x"), f(q, "y")));
            case "/swipe":
                if (a11y == null) return "{\"ok\":false,\"error\":\"a11y-off\"}";
                return ok(a11y.swipe(f(q, "x1"), f(q, "y1"), f(q, "x2"), f(q, "y2")));

            case "/theme": {
                String name = q.get("name");
                boolean valid = false;
                for (String id : Theme.IDS) if (id.equals(name)) valid = true;
                if (!valid) return ok(false);
                MainActivity.applyThemeFromRemote(ctx, name);
                return "{\"ok\":true,\"theme\":" + json(name) + "}";
            }
            case "/memory": { // free memory now; ?clean=1 runs the memory guard immediately
                if ("1".equals(q.get("clean"))) {
                    MemoryGuard.check(ctx, RemoteAccessibilityService.foregroundPkg, true);
                }
                return "{\"freeMb\":" + MemoryGuard.availMb(ctx) + ",\"last\":" + json(MemoryGuard.lastReport) + "}";
            }
            case "/shuffle": {
                boolean on = "1".equals(q.get("on"));
                ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().putBoolean("shuffle", on).apply();
                return "{\"ok\":true,\"shuffle\":" + on + "}";
            }
            case "/party": {
                boolean on = "1".equals(q.get("on"));
                ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().putBoolean("party", on).apply();
                final MainActivity a = MainActivity.resumed;
                if (a != null && !on) a.runOnUiThread(() -> a.setParty(false)); // close a party that is on screen
                return "{\"ok\":true,\"partyOn\":" + on + "}";
            }
            case "/apps":   return apps();
            case "/launch": return ok(launch(q.get("pkg")));

            case "/setup":
                return ok(openAccessibilitySettings(ctx));
            case "/probe":
                return probe(q.containsKey("q") ? q.get("q") : "ccessib|evelop|About|Device|Settings");
            case "/open": {
                String cmp = q.get("cmp");
                ComponentName cn = cmp == null ? null : ComponentName.unflattenFromString(cmp);
                if (cn == null) return ok(false);
                return ok(startActivity(new Intent(Intent.ACTION_MAIN).setComponent(cn)));
            }
            case "/capture/start":
                if (CaptureService.running) return ok(true);
                return ok(startActivity(new Intent(ctx, CaptureActivity.class)));
            case "/capture/stop":
                ctx.stopService(new Intent(ctx, CaptureService.class));
                return ok(true);
            default:
                return null;
        }
    }

    interface Action { boolean run(); }

    /** Accessibility actions are serialized on one thread so fast key presses arrive in order. */
    private boolean run(Action a) throws Exception {
        return actions.submit(a::run).get();
    }

    private static int realKeyCode(String k) {
        switch (k) {
            case "up":       return KeyEvent.KEYCODE_DPAD_UP;
            case "down":     return KeyEvent.KEYCODE_DPAD_DOWN;
            case "left":     return KeyEvent.KEYCODE_DPAD_LEFT;
            case "right":    return KeyEvent.KEYCODE_DPAD_RIGHT;
            case "ok":       return KeyEvent.KEYCODE_DPAD_CENTER;
            case "back":     return KeyEvent.KEYCODE_BACK;
            case "home":     return KeyEvent.KEYCODE_HOME;
            case "recents":  return KeyEvent.KEYCODE_APP_SWITCH;
            case "vol_up":   return KeyEvent.KEYCODE_VOLUME_UP;
            case "vol_down": return KeyEvent.KEYCODE_VOLUME_DOWN;
            case "vol_mute": return KeyEvent.KEYCODE_VOLUME_MUTE;
            default:         return 0;
        }
    }

    private static int dpadCode(String k) {
        switch (k) {
            case "up":    return KeyEvent.KEYCODE_DPAD_UP;
            case "down":  return KeyEvent.KEYCODE_DPAD_DOWN;
            case "left":  return KeyEvent.KEYCODE_DPAD_LEFT;
            case "right": return KeyEvent.KEYCODE_DPAD_RIGHT;
            case "ok":    return KeyEvent.KEYCODE_DPAD_CENTER;
            default:      return 0;
        }
    }

    private boolean volume(String k) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        int dir = k.equals("vol_up") ? AudioManager.ADJUST_RAISE
                : k.equals("vol_down") ? AudioManager.ADJUST_LOWER
                : AudioManager.ADJUST_TOGGLE_MUTE;
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI);
        return true;
    }

    /** Launchable apps, most-used first (same order as the home screen). */
    private String apps() {
        PackageManager pm = ctx.getPackageManager();
        Map<String, String> byPkg = new LinkedHashMap<>();
        java.util.Set<String> tvApps = new java.util.HashSet<>();
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            List<ResolveInfo> list = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0);
            for (ResolveInfo ri : list) {
                String pkg = ri.activityInfo.packageName;
                if (cat.equals(Intent.CATEGORY_LEANBACK_LAUNCHER)) tvApps.add(pkg);
                if (!byPkg.containsKey(pkg) && !pkg.equals(ctx.getPackageName())) {
                    byPkg.put(pkg, String.valueOf(ri.loadLabel(pm)));
                }
            }
        }
        SharedPreferences usage = ctx.getSharedPreferences("usage", Context.MODE_PRIVATE);
        List<Map.Entry<String, String>> sorted = new ArrayList<>(byPkg.entrySet());
        // Most used first; on a tie, real TV apps (YouTube, Netflix...) before utilities (Browser, Files...).
        Collections.sort(sorted, (a, b) -> {
            int ua = usage.getInt(a.getKey(), 0), ub = usage.getInt(b.getKey(), 0);
            if (ua != ub) return ub - ua;
            boolean ta = tvApps.contains(a.getKey()), tb = tvApps.contains(b.getKey());
            if (ta != tb) return ta ? -1 : 1;
            return a.getValue().compareToIgnoreCase(b.getValue());
        });
        StringBuilder sb = new StringBuilder("[");
        for (Map.Entry<String, String> e : sorted) {
            if (sb.length() > 1) sb.append(',');
            sb.append("{\"pkg\":").append(json(e.getKey())).append(",\"label\":").append(json(e.getValue())).append('}');
        }
        return sb.append(']').toString();
    }

    private final Map<String, byte[]> iconCache = new HashMap<>();

    /** App icon as a 128px PNG (wide TV banners are fitted into the square). Cached after first use. */
    private byte[] icon(String pkg) {
        if (pkg == null) return null;
        synchronized (iconCache) {
            if (iconCache.containsKey(pkg)) return iconCache.get(pkg);
        }
        byte[] png = null;
        try {
            PackageManager pm = ctx.getPackageManager();
            android.graphics.drawable.Drawable d = pm.getApplicationIcon(pkg);
            boolean generic = d == null || d.getIntrinsicWidth() <= 0;
            if (generic) d = pm.getApplicationBanner(pkg);
            if (d != null) {
                int s = 128;
                android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(s, s, android.graphics.Bitmap.Config.ARGB_8888);
                android.graphics.Canvas c = new android.graphics.Canvas(bm);
                int w = Math.max(1, d.getIntrinsicWidth()), h = Math.max(1, d.getIntrinsicHeight());
                float k = Math.min((float) s / w, (float) s / h);
                int dw = Math.round(w * k), dh = Math.round(h * k);
                d.setBounds((s - dw) / 2, (s - dh) / 2, (s + dw) / 2, (s + dh) / 2);
                d.draw(c);
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                bm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, bos);
                bm.recycle();
                png = bos.toByteArray();
            }
        } catch (Exception ignored) { }
        synchronized (iconCache) { iconCache.put(pkg, png); }
        return png;
    }

    private static void sendCached(OutputStream out, String type, byte[] body) throws IOException {
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
                + "\r\nCache-Control: max-age=86400\r\nConnection: keep-alive\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    private boolean launch(String pkg) {
        if (pkg == null) return false;
        PackageManager pm = ctx.getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        boolean ok = i != null && startActivity(i);
        if (ok) {
            SharedPreferences usage = ctx.getSharedPreferences("usage", Context.MODE_PRIVATE);
            usage.edit().putInt(pkg, usage.getInt(pkg, 0) + 1).apply();
        }
        return ok;
    }

    private boolean startActivity(Intent i) { return start(ctx, i); }

    private static boolean start(Context c, Intent i) {
        try {
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Many budget TVs replace Android's Settings app, so the standard "Accessibility settings"
     * shortcut goes nowhere. Try the standard shortcut, the known AOSP screens, then any
     * exported activity on the device whose name mentions accessibility.
     */
    static boolean openAccessibilitySettings(Context c) {
        if (start(c, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))) return true;
        String[] known = {
                "com.android.tv.settings/.accessibility.AccessibilityActivity",
                "com.android.tv.settings/.accessibility.AccessibilitySettingsActivity",
                "com.android.settings/.Settings$AccessibilitySettingsActivity",
                "com.android.settings/.accessibility.AccessibilitySettingsActivity",
        };
        for (String k : known) {
            ComponentName cn = ComponentName.unflattenFromString(k);
            if (cn != null && start(c, new Intent(Intent.ACTION_MAIN).setComponent(cn))) return true;
        }
        for (ActivityInfo ai : findActivities(c, "ccessibilitySettings|AccessibilityActivity")) {
            if (start(c, new Intent(Intent.ACTION_MAIN).setClassName(ai.packageName, ai.name))) return true;
        }
        return false;
    }

    /** Exported activities in settings-like packages whose class name matches the regex. */
    static List<ActivityInfo> findActivities(Context c, String regex) {
        List<ActivityInfo> out = new ArrayList<>();
        Pattern p = Pattern.compile(regex);
        PackageManager pm = c.getPackageManager();
        for (PackageInfo pi : pm.getInstalledPackages(0)) {
            String pkg = pi.packageName.toLowerCase(Locale.US);
            if (!pkg.contains("setting") && !pkg.contains("accessib")) continue;
            try {
                PackageInfo full = pm.getPackageInfo(pi.packageName, PackageManager.GET_ACTIVITIES);
                if (full.activities == null) continue;
                for (ActivityInfo ai : full.activities) {
                    if (ai.exported && ai.enabled && p.matcher(ai.name).find()) out.add(ai);
                }
            } catch (Exception ignored) { }
        }
        return out;
    }

    private String probe(String regex) {
        StringBuilder sb = new StringBuilder("[");
        for (ActivityInfo ai : findActivities(ctx, regex)) {
            if (sb.length() > 1) sb.append(',');
            sb.append(json(ai.packageName + "/" + ai.name));
        }
        return sb.append(']').toString();
    }

    // ------------------------------------------------------------------ screen stream (MJPEG)

    private void stream(OutputStream out) throws Exception {
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: multipart/x-mixed-replace; boundary=frame\r\n"
                + "Cache-Control: no-cache\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        long seen = -1;
        while (true) {
            byte[] f;
            synchronized (CaptureService.lock) {
                while (CaptureService.frameId == seen && CaptureService.running) CaptureService.lock.wait(5000);
                if (!CaptureService.running) return;
                f = CaptureService.frame;
                seen = CaptureService.frameId;
            }
            if (f == null) continue;
            out.write(("--frame\r\nContent-Type: image/jpeg\r\nContent-Length: " + f.length + "\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            out.write(f);
            out.write("\r\n".getBytes(StandardCharsets.US_ASCII));
            out.flush();
        }
    }

    // ------------------------------------------------------------------ helpers

    private static String ok(boolean b) { return "{\"ok\":" + b + "}"; }

    /** Unclamped number from the query (0 if missing/bad). */
    private static float num(Map<String, String> q, String k) {
        try { return Float.parseFloat(q.get(k)); } catch (Exception e) { return 0f; }
    }

    private static float f(Map<String, String> q, String k) {
        try { return Math.max(0f, Math.min(1f, Float.parseFloat(q.get(k)))); } catch (Exception e) { return 0.5f; }
    }

    private static String json(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c < 0x20) sb.append(String.format(Locale.US, "\\u%04x", (int) c));
            else sb.append(c);
        }
        return sb.append('"').toString();
    }

    private static Map<String, String> parseQuery(String qs) throws Exception {
        Map<String, String> m = new HashMap<>();
        for (String kv : qs.split("&")) {
            if (kv.isEmpty()) continue;
            int e = kv.indexOf('=');
            String k = URLDecoder.decode(e < 0 ? kv : kv.substring(0, e), "UTF-8");
            String v = e < 0 ? "" : URLDecoder.decode(kv.substring(e + 1), "UTF-8");
            m.put(k, v);
        }
        return m;
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 8192) throw new IOException("line too long");
        }
        if (c == -1 && b.size() == 0) return null;
        return b.toString("UTF-8");
    }

    private byte[] asset(String name) throws IOException {
        try (InputStream in = ctx.getAssets().open(name)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        }
    }

    private static void send(OutputStream out, int code, String type, byte[] body) throws IOException {
        String status = code == 200 ? "OK" : code == 403 ? "Forbidden" : "Not Found";
        out.write(("HTTP/1.1 " + code + " " + status + "\r\nContent-Type: " + type
                + "\r\nContent-Length: " + body.length
                + "\r\nCache-Control: no-store\r\nConnection: keep-alive\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }
}
