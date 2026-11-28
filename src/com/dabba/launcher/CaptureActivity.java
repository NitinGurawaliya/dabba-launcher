package com.dabba.launcher;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;

/** Invisible activity that asks the TV for permission to show its screen on the laptop. */
public class CaptureActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        MediaProjectionManager m = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        try {
            startActivityForResult(m.createScreenCaptureIntent(), 1);
        } catch (Exception e) {
            finish();
        }
    }

    @Override protected void onActivityResult(int req, int code, Intent data) {
        if (code == RESULT_OK && data != null) {
            Intent s = new Intent(this, CaptureService.class)
                    .putExtra("code", code).putExtra("data", data);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(s); else startService(s);
        }
        finish();
    }
}
