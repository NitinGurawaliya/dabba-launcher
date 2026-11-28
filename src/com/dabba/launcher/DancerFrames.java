package com.dabba.launcher;

import android.content.Context;
import android.graphics.Bitmap;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.zip.GZIPInputStream;

/**
 * One dance move of one character, pre-rendered on the laptop from a 3D model and stored as
 * 1-byte-per-pixel light levels so it can be tinted with any colour on the TV.
 *
 * Characters (assets/dancers/<character>/<move>.bin.gz):
 *   samba - motion-captured samba (three.js examples, from Mixamo), 3 sections of the dance
 *   robot - "RobotExpressive" (CC0, three.js examples): dance, jump, wave, thumbs-up, yes, punch
 *   pip, kiko - original characters built for this launcher, 7 hand-made 4-beat moves each
 *
 * File (gzip): "DNC2", then int32 LE width, height, frames, cycleMillis, flags (1 = loops
 * seamlessly), bpm the move was made at; then frames * width * height bytes.
 */
final class DancerFrames {

    private static final int MAGIC = 0x32434E44; // "DNC2" read as little-endian int

    final String name;
    final Bitmap[] frames;
    final int width, height, cycleMs;
    final boolean seamless;
    final float baseBpm;

    private DancerFrames(String name, Bitmap[] f, int w, int h, int cycle, boolean seamless, float bpm) {
        this.name = name;
        frames = f;
        width = w;
        height = h;
        cycleMs = cycle;
        this.seamless = seamless;
        baseBpm = bpm;
    }

    static DancerFrames load(Context c, String assetPath) throws IOException {
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(
                new BufferedInputStream(c.getAssets().open(assetPath)), 65536))) {
            int first = Integer.reverseBytes(in.readInt());
            int w, h, n, ms, flags = 1, bpm = 120;
            if (first == MAGIC) {
                w = Integer.reverseBytes(in.readInt());
                h = Integer.reverseBytes(in.readInt());
                n = Integer.reverseBytes(in.readInt());
                ms = Integer.reverseBytes(in.readInt());
                flags = Integer.reverseBytes(in.readInt());
                bpm = Integer.reverseBytes(in.readInt());
            } else { // first version: no magic, no flags
                w = first;
                h = Integer.reverseBytes(in.readInt());
                n = Integer.reverseBytes(in.readInt());
                ms = Integer.reverseBytes(in.readInt());
            }
            byte[] buf = new byte[w * h];
            Bitmap[] frames = new Bitmap[n];
            for (int i = 0; i < n; i++) {
                in.readFully(buf);
                Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
                b.copyPixelsFromBuffer(ByteBuffer.wrap(buf));
                frames[i] = b;
            }
            return new DancerFrames(assetPath, frames, w, h, Math.max(200, ms), (flags & 1) != 0, Math.max(60, bpm));
        }
    }

    void recycle() {
        for (Bitmap b : frames) if (b != null) b.recycle();
    }
}
