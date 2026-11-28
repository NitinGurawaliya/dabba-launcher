---
name: setup
description: Install and set up Dabba Launcher (a fast Android TV home screen with a phone-browser remote, themes, sleep button and party mode) on the user's Android TV over Wi-Fi with adb, then verify it works. Also handles updating, uninstalling, troubleshooting the remote, and optional debloating. Use when the user asks to set up, install, update, fix or remove Dabba Launcher or "the TV launcher", or to control their Android TV from their phone.
---

# Set up Dabba Launcher on an Android TV

The plugin's files are in `${CLAUDE_PLUGIN_ROOT}`:
- `${CLAUDE_PLUGIN_ROOT}/release/DabbaLauncher.apk`: the prebuilt, signed APK. Use this; don't build unless the user asks.
- `${CLAUDE_PLUGIN_ROOT}/install.ps1`: Windows installer (`-Ip <tv-ip>`). It does exactly the adb steps below.
- `${CLAUDE_PLUGIN_ROOT}/README.md` and `${CLAUDE_PLUGIN_ROOT}/docs/install.md`: user-facing docs (the manual install, troubleshooting and debloat notes are in docs/install.md).

Package: `com.dabba.launcher`. Accessibility service: `com.dabba.launcher/com.dabba.launcher.RemoteAccessibilityService`.
Remote: `http://<tv-ip>:8765`. The page loads without a PIN; every command needs the 6-digit PIN shown on the TV's home screen.

## Ground rules

- Ask before downloading anything. Say what it is, where it comes from and roughly how big it is.
- Never disable or uninstall apps on the TV unless the user explicitly picks them. Debloating is optional and per-package.
- Don't send key presses (`input keyevent`, HOME, etc.) to the TV while the user may be watching something. Check first with `adb shell dumpsys window | grep mCurrentFocus`, and ask.
- Don't type the user's passwords anywhere. Wi-Fi and Google sign-in are the user's job.
- The TV's IP and the PIN are the user's private details. Keep them out of anything sent off the local network.

## Steps

### 1. Get adb
Check, in order:
1. `adb version` (on PATH).
2. `${CLAUDE_PLUGIN_ROOT}/tools/sdk/platform-tools/adb(.exe)`.

If neither exists, offer to download Google's Android platform-tools (about 7 MB, from `dl.google.com/android/repository/`):
- Windows: `powershell -File "${CLAUDE_PLUGIN_ROOT}/setup-build-tools.ps1" -AdbOnly`
- macOS: `platform-tools-latest-darwin.zip`, or `brew install android-platform-tools`
- Linux: `platform-tools-latest-linux.zip`, or the distro's `android-tools` / `adb` package

Unzip into a folder of its own and use that `adb` by full path.

### 2. Turn on debugging on the TV (the user does this)
Walk the user through it, one step at a time:
1. *Settings → Device Preferences → About*. On some TVs it's *Settings → About* or *System → About*.
2. Click **Build** 7 times until the TV says they're a developer.
3. In *Developer options*, turn on **USB debugging**, and **Network debugging / ADB over network** if it exists.

Budget TVs often hide or rename these menus. If the user can't find them, ask for the TV brand and model and a photo of the settings screen. Some TVs only allow network ADB after a one-time USB connection running `adb tcpip 5555`.

### 3. Find the TV's IP
Ask the user to read it from *Settings → Network*. Or look for it yourself:
- `arp -a` lists devices on the LAN.
- Try `adb connect <ip>:5555` on likely hosts. A TV with network debugging on answers on port 5555.

The computer and the TV must be on the same Wi-Fi. Guest networks and "AP isolation" block this.

### 4. Connect
`adb connect <ip>:5555`, then `adb -s <ip>:5555 get-state`:
- `device`: good.
- `unauthorized`: the TV shows "Allow USB debugging?". The user ticks *Always allow* and presses OK. Then retry.
- `offline` or a timeout: wrong IP, debugging is off, or the TV is asleep. Have the user wake the TV and check again.

From here on, use `-s <ip>:5555` on every adb command.

### 5. Install and configure
On Windows, run `powershell -ExecutionPolicy Bypass -File "${CLAUDE_PLUGIN_ROOT}/install.ps1" -Ip <ip>` and read its output.

Elsewhere, run these:
```sh
adb -s $TV install -r "${CLAUDE_PLUGIN_ROOT}/release/DabbaLauncher.apk"
adb -s $TV shell pm grant com.dabba.launcher android.permission.WRITE_SECURE_SETTINGS
adb -s $TV shell pm grant com.dabba.launcher android.permission.RECORD_AUDIO
adb -s $TV shell appops set com.dabba.launcher WRITE_SETTINGS allow
adb -s $TV shell settings get secure enabled_accessibility_services
# Append ":com.dabba.launcher/com.dabba.launcher.RemoteAccessibilityService" to the existing value
# (or use the service alone if it printed null). Never drop the TV's own services from the list.
adb -s $TV shell settings put secure enabled_accessibility_services "'<new value>'"
adb -s $TV shell settings put secure accessibility_enabled 1
adb -s $TV shell cmd package set-home-activity com.dabba.launcher/.MainActivity
adb -s $TV shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n com.dabba.launcher/.MainActivity
```

What each permission is for:
- `WRITE_SECURE_SETTINGS`: the launcher turns its remote service back on after reboots, because some vendors reset the list at boot.
- `RECORD_AUDIO`: the party-mode visualiser. It reads only the TV's audio output.
- `WRITE_SETTINGS`: the Sleep button, which sets screen brightness.

If the install fails with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, a build signed with a different key is installed. Uninstalling it resets the user's pinned apps and theme. Tell them that, and only uninstall with their OK: `adb -s $TV uninstall com.dabba.launcher`.

If `set-home-activity` isn't supported (Android 6 or some vendor builds), have the user press Home and pick Dabba Launcher → *Always*.

### 6. Verify
- `adb -s $TV shell dumpsys window | grep mCurrentFocus` should show `com.dabba.launcher/.MainActivity`.
- `adb -s $TV shell settings get secure enabled_accessibility_services` should include the Dabba service.
- `curl -s -o /dev/null -w "%{http_code}" http://<ip>:8765/` should return `200`.

Tell the user to open `http://<ip>:8765` on their phone and enter the PIN from the TV's home screen. Ask them to try the arrows and Home.

### 7. Explain the essentials
- Theme button: theme picker, the random-theme switch and the party-mode switch.
- Sleep button: dark screen, sound keeps playing. Any button wakes it.
- Party mode: after 20 s idle on Home with music playing. Any button exits.
- Network debugging must stay on for arrow keys to work inside YouTube.
- Reserve the TV's IP in the router so the remote address doesn't change.

## Troubleshooting

- **Remote page won't load.** The TV's IP changed (check `arp -a` or the TV's network settings), the phone is on another network, or the launcher was killed. Press Home on the TV.
- **"Accessibility off" warning in the remote.** Re-run step 5's accessibility commands. The launcher also re-adds itself on launch if `WRITE_SECURE_SETTINGS` was granted.
- **Arrows don't move inside YouTube.** The launcher injects real keys through the TV's local adbd at `127.0.0.1:5555`. Check that network debugging is still on with `adb -s $TV shell getprop service.adb.tcp.port`, which should print `5555`. TVs that demand an auth prompt for local ADB connections can't do this; the remote falls back to accessibility, which works in most other apps.
- **TV feels slow.** `adb -s $TV shell dumpsys meminfo | head -40`. The launcher's memory guard trims background apps under 120 MB free. Leftover Google sign-in screens and the Play Store are the usual culprits. Ask before force-stopping anything the user is using.
- **Update.** Run step 5's `install -r` with the newer APK. The settings are kept.
- **Uninstall.** `adb -s $TV uninstall com.dabba.launcher`. The TV's original home comes back.

## Optional: debloat
Only if the user asks. List the apps with `adb -s $TV shell pm list packages`. Explain what each candidate is, and let the user choose. Use `pm disable-user --user 0 <pkg>`, which is reversible with `pm enable <pkg>`. Never `uninstall`.

Never touch:
- settings apps
- `com.mediatek.*` and other HDMI / input apps
- the fallback home
- the vendor's remote-control apps
- `com.android.vending`
- GMS

`${CLAUDE_PLUGIN_ROOT}/debloat/packages.txt` is an example list for VSTV / MediaTek TVs only.
