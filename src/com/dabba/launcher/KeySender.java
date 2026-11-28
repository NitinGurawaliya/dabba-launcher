package com.dabba.launcher;

import android.content.Context;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Sends real key presses (like the physical remote) by talking the ADB wire protocol to the
 * TV's own debug service on 127.0.0.1:5555 and running {@link Injector} there once. The helper
 * stays running, so each key press is just one small write (a few milliseconds).
 *
 * Works only while network debugging is on and the TV doesn't require approving new keys
 * (true on this TV). If it can't connect, callers fall back to the accessibility method.
 */
final class KeySender {

    private static final int CNXN = 0x4e584e43, OPEN = 0x4e45504f, OKAY = 0x59414b4f,
            WRTE = 0x45545257, CLSE = 0x45534c43, AUTH = 0x48545541;
    private static final int LOCAL_ID = 7;

    private static KeySender instance;
    private final String apk;
    private Socket socket;
    private OutputStream out;
    private DataInputStream in;
    private int remoteId;
    private long lastFail;

    private KeySender(Context c) { apk = c.getPackageCodePath(); }

    static synchronized KeySender get(Context c) {
        if (instance == null) instance = new KeySender(c.getApplicationContext());
        return instance;
    }

    /** Presses one Android keycode. Returns false if the helper couldn't be reached. */
    boolean press(int keyCode) { return send(String.valueOf(keyCode)); }

    boolean tap(int x, int y) { return send("t " + x + " " + y); }

    /** Types text as key presses (for search boxes that aren't real text fields, e.g. YouTube's). */
    boolean type(String text) {
        try { return send("w " + java.net.URLEncoder.encode(text, "UTF-8").replace("+", "%20")); }
        catch (java.io.UnsupportedEncodingException e) { return false; }
    }

    boolean longPress(int x, int y) { return send("l " + x + " " + y); }

    boolean scroll(int x, int y, float amount) { return send("s " + x + " " + y + " " + amount); }

    boolean drag(int x1, int y1, int x2, int y2, int ms) { return send("d " + x1 + " " + y1 + " " + x2 + " " + y2 + " " + ms); }

    /**
     * Sends a command and returns the first line the helper prints that starts with prefix
     * (or null if it couldn't be reached / didn't answer in time).
     */
    synchronized String query(String command, String prefix) {
        try {
            if (socket == null) connect();
            write(WRTE, LOCAL_ID, remoteId, (command + "\n").getBytes(StandardCharsets.US_ASCII));
            StringBuilder buf = new StringBuilder();
            long deadline = System.currentTimeMillis() + 3000;
            while (System.currentTimeMillis() < deadline) {
                int[] m = readMessage();
                if (m[0] == WRTE) {
                    write(OKAY, LOCAL_ID, m[1], new byte[0]);
                    buf.append(new String(lastData, StandardCharsets.UTF_8));
                    for (String line : buf.toString().split("\n")) {
                        if (line.startsWith(prefix) && buf.indexOf("\nok") >= 0) return line.replace("\r", "");
                    }
                } else if (m[0] == CLSE) {
                    throw new IOException("helper exited");
                }
            }
        } catch (Exception e) {
            close();
        }
        return null;
    }

    /** Sends one command line to the helper (see {@link Injector}). */
    synchronized boolean send(String command) {
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                if (socket == null) connect();
                write(WRTE, LOCAL_ID, remoteId, (command + "\n").getBytes(StandardCharsets.US_ASCII));
                awaitOkay();
                return true;
            } catch (Exception e) {
                close();
                if (attempt == 1) lastFail = System.currentTimeMillis();
            }
        }
        return false;
    }

    synchronized boolean available() {
        if (socket != null) return true;
        if (System.currentTimeMillis() - lastFail < 15_000) return false; // don't retry a dead port on every key
        try { connect(); return true; } catch (Exception e) { close(); lastFail = System.currentTimeMillis(); return false; }
    }

    private void connect() throws IOException {
        Socket s = new Socket();
        s.connect(new InetSocketAddress("127.0.0.1", 5555), 1500);
        s.setTcpNoDelay(true);
        s.setSoTimeout(4000);
        socket = s;
        out = s.getOutputStream();
        in = new DataInputStream(s.getInputStream());

        write(CNXN, 0x01000000, 256 * 1024, "host::dabba\0".getBytes(StandardCharsets.US_ASCII));
        int[] h = readMessage();
        if (h[0] == AUTH) throw new IOException("TV asks to approve this connection");
        if (h[0] != CNXN) throw new IOException("unexpected reply");

        String cmd = "exec:CLASSPATH=" + apk + " app_process /system/bin " + Injector.class.getName() + "\0";
        write(OPEN, LOCAL_ID, 0, cmd.getBytes(StandardCharsets.US_ASCII));
        // Expect OKAY (stream open), then the helper's "ready" line.
        long deadline = System.currentTimeMillis() + 6000;
        boolean opened = false, ready = false;
        while (!(opened && ready)) {
            if (System.currentTimeMillis() > deadline) throw new IOException("helper did not start");
            int[] m = readMessage();
            if (m[0] == OKAY) { remoteId = m[1]; opened = true; }
            else if (m[0] == WRTE) {
                write(OKAY, LOCAL_ID, m[1], new byte[0]);
                if (new String(lastData, StandardCharsets.US_ASCII).contains("ready")) ready = true;
            } else if (m[0] == CLSE) throw new IOException("helper exited");
        }
    }

    /** After our WRTE the device answers OKAY; the helper may also print a line (WRTE) we acknowledge. */
    private void awaitOkay() throws IOException {
        while (true) {
            int[] m = readMessage();
            if (m[0] == OKAY) return;
            if (m[0] == WRTE) { write(OKAY, LOCAL_ID, m[1], new byte[0]); continue; }
            if (m[0] == CLSE) throw new IOException("helper exited");
        }
    }

    private byte[] lastData = new byte[0];

    private int[] readMessage() throws IOException {
        byte[] head = new byte[24];
        in.readFully(head);
        ByteBuffer b = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
        int cmd = b.getInt(), a0 = b.getInt(), a1 = b.getInt(), len = b.getInt();
        lastData = new byte[len];
        if (len > 0) in.readFully(lastData);
        return new int[]{cmd, a0, a1};
    }

    private void write(int cmd, int a0, int a1, byte[] data) throws IOException {
        int sum = 0;
        for (byte x : data) sum += x & 0xFF;
        ByteBuffer b = ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(cmd).putInt(a0).putInt(a1).putInt(data.length).putInt(sum).putInt(~cmd);
        b.put(data);
        out.write(b.array());
        out.flush();
    }

    private void close() {
        try { if (socket != null) socket.close(); } catch (Exception ignored) { }
        socket = null;
        out = null;
        in = null;
    }
}
