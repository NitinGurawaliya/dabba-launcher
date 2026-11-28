# Manual install

[← Back to README](../README.md)

## 1. Turn on debugging on the TV

1. *Settings → Device Preferences → About*. On some TVs it's *Settings → About* or *System → About*.
2. Click **Build** 7 times until the TV says you're a developer.
3. In *Developer options*, turn on **USB debugging**, and **Network debugging / ADB over network** if you see it.
4. Note the TV's IP from *Settings → Network → Wi-Fi*.

Budget TVs love to hide these menus. If you can't find them, search for your TV model plus "developer options".

## 2. Install with adb (any OS)

Get [Android platform-tools](https://developer.android.com/tools/releases/platform-tools). Then run:

```sh
adb connect 192.168.1.50:5555            # TV asks "Allow USB debugging?" → Always allow
adb install -r release/DabbaLauncher.apk
adb shell pm grant com.dabba.launcher android.permission.WRITE_SECURE_SETTINGS
adb shell pm grant com.dabba.launcher android.permission.RECORD_AUDIO
adb shell appops set com.dabba.launcher WRITE_SETTINGS allow
adb shell cmd package set-home-activity com.dabba.launcher/.MainActivity
```

Turn on the remote-control service, keeping any services the TV already uses:

```sh
adb shell settings get secure enabled_accessibility_services
# put back what it printed, plus ours (if it printed "null", use only ours):
adb shell settings put secure enabled_accessibility_services "<what it printed>:com.dabba.launcher/com.dabba.launcher.RemoteAccessibilityService"
adb shell settings put secure accessibility_enabled 1
```

What each permission is for:

| Permission | Why |
|---|---|
| `WRITE_SECURE_SETTINGS` | Turns the remote service back on after a reboot. Some TVs reset it. |
| `RECORD_AUDIO` | The party-mode visualiser. It only reads the TV's own audio output. |
| `WRITE_SETTINGS` | The Sleep button, which sets screen brightness. |

If `set-home-activity` doesn't work on your TV, press Home and pick Dabba Launcher → *Always*.

## Update

Run `install.ps1` again, or `adb install -r` with the new APK. Your pinned apps and theme are kept.

## Uninstall

```sh
adb uninstall com.dabba.launcher
```

The TV goes back to its original home screen.

## Troubleshooting

**The remote page won't load.** The TV's IP probably changed, so check *Settings → Network*. Also make
sure your phone is on the same Wi-Fi and not a guest network.

**The remote says "accessibility off".** Re-run the accessibility commands above.

**The arrows don't move inside YouTube.** The launcher sends real key presses through the TV's own ADB
service at `127.0.0.1:5555`. Network debugging has to stay on, and the TV has to accept local connections
without a prompt. Most budget TVs do. If yours doesn't, the remote falls back to accessibility actions,
which work in most apps but not inside YouTube.

**`INSTALL_FAILED_UPDATE_INCOMPATIBLE`.** You have a copy signed with a different key installed.
Uninstall it first. This resets your pinned apps.

**The TV is slow.** The built-in memory guard closes background apps when free RAM drops under 120 MB. If
the TV is still slow, check `adb shell dumpsys meminfo`. Leftover Google sign-in screens are the usual
suspect.

**Security.** The remote is plain HTTP on your home network, protected by the 6-digit PIN. After 10 wrong
PINs it locks for a minute. Don't forward port 8765 on your router.

## Debloat (optional)

`debloat/packages.txt` was made for one VSTV / MediaTek TV. Check every line against your own TV with
`adb shell pm list packages`, or write your own list. Then:

```powershell
.\debloat\apply.ps1 -Tv 192.168.1.50:5555     # switch the listed apps off (pm disable-user)
.\debloat\restore.ps1 -Tv 192.168.1.50:5555   # switch them back on
```

Never disable your TV's settings app, its HDMI / input apps, or the system's fallback home app.
