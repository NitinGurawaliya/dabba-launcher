# Dabba Launcher

A fast, lightweight home screen for cheap Android TVs, with a remote control that runs in your
phone's browser. It's built for low-RAM boxes (it runs well on a TV with about 440 MB of free RAM).

- **6 themes**: Aurora Glass, Neon Arcade, Cinema, Paper Dot, Holo Ring and Liquid Glass. You can
  get a random theme every time you go Home.
- **Phone / laptop remote** at `http://<tv-ip>:8765`. It has app icons, arrows, OK, Back and Home,
  plus volume, a mouse/touchpad mode, a theme picker and a party-mode switch. Arrow keys are real
  key presses, so they work in YouTube too (see [limits](#limits)).
- **Sleep button**: turns the screen fully dark while the sound keeps playing, which is handy for
  music and podcasts.
- **Now Playing card**: shows what Spotify, YouTube and other apps are playing.
- **Party mode**: when music plays and the TV sits idle on Home, a 3D dancer appears with a
  visualiser in the song's colours. There are 5 characters (Pip, Kiko, Bolt, Robot, Samba) with many
  moves. Any button press brings you back.
- **Memory guard**: closes leftover background apps when free RAM gets low, so the TV stays fast.
- **Optional debloat**: scripts to switch vendor junk apps off and back on.

## Screenshots

All of these were taken on a real budget Android TV (1280×720 output).

| Aurora Glass | Neon Arcade (with Now Playing) |
|---|---|
| ![Aurora Glass theme](docs/screenshots/theme-aurora.jpg) | ![Neon Arcade theme](docs/screenshots/theme-neon.jpg) |
| **Cinema** | **Paper Dot** |
| ![Cinema theme](docs/screenshots/theme-cinema.jpg) | ![Paper Dot theme](docs/screenshots/theme-paper.jpg) |
| **Holo Ring** | **Liquid Glass** |
| ![Holo Ring theme](docs/screenshots/theme-holo.jpg) | ![Liquid Glass theme](docs/screenshots/theme-glass.jpg) |

**Party mode**: the dancer and visualiser take their colours from the song that's playing.

| Pip | Samba |
|---|---|
| ![Party mode with Pip](docs/screenshots/party-pip.jpg) | ![Party mode with the Samba dancer](docs/screenshots/party-samba.jpg) |

Bolt and Kiko, two of the 3D dancers:

![Bolt dancing](docs/screenshots/dancer-bolt-disco.jpg)
![Kiko waving](docs/screenshots/dancer-kiko3d-wave.jpg)

**Phone remote** (open `http://<tv-ip>:8765` on any phone on the same Wi-Fi):

<img src="docs/screenshots/remote-phone.jpg" alt="Phone remote" width="300">

## What you need

- An Android TV or Android TV box running Android 7 or newer.
- A Windows, macOS or Linux computer on the **same Wi-Fi** as the TV. You only need it for setup;
  after that the remote runs from the TV itself and your phone talks to it directly.
- **ADB debugging** turned on on the TV:
  1. Open *Settings → Device Preferences → About* (on some TVs, *Settings → About* or *System → About*).
  2. Click **Build** 7 times until it says you're a developer.
  3. Open *Developer options* and turn on **USB debugging**. If you see it, turn on **Network
     debugging / ADB over network** too.
  4. Note the TV's IP address from *Settings → Network → Wi-Fi → (your network)*.

## Install

### Option A: let Claude Code do it

If you use [Claude Code](https://claude.com/claude-code), add this repo as a plugin and ask:

```
/plugin marketplace add NitinGurawaliya/tv-launcher
/plugin install tv-launcher@tv-launcher
```

Then say *"set up Dabba Launcher on my TV"*, or run `/tv-launcher:setup`. It finds the TV, gets
`adb` if you don't have it (it asks first), installs the APK, sets the permissions and checks that
the remote works.

### Option B: Windows script

```powershell
git clone https://github.com/NitinGurawaliya/tv-launcher.git
cd tv-launcher
.\setup-build-tools.ps1 -AdbOnly        # downloads Android platform-tools (adb, ~7 MB) into tools\
.\install.ps1 -Ip 192.168.1.50          # your TV's IP
```

If the TV shows **"Allow USB debugging?"**, tick *Always allow*, choose OK, then run `install.ps1` again.

### Option C: any OS, by hand

With [Android platform-tools](https://developer.android.com/tools/releases/platform-tools) installed:

```sh
adb connect 192.168.1.50:5555
adb install -r release/DabbaLauncher.apk
adb shell pm grant com.dabba.launcher android.permission.WRITE_SECURE_SETTINGS
adb shell pm grant com.dabba.launcher android.permission.RECORD_AUDIO
adb shell appops set com.dabba.launcher WRITE_SETTINGS allow
adb shell settings get secure enabled_accessibility_services   # note what's there
adb shell settings put secure enabled_accessibility_services "<what was there>:com.dabba.launcher/com.dabba.launcher.RemoteAccessibilityService"
adb shell settings put secure accessibility_enabled 1
adb shell cmd package set-home-activity com.dabba.launcher/.MainActivity
```

If `enabled_accessibility_services` printed `null`, put only the Dabba Launcher service.

## Using it

- Press **Home** on the TV. Dabba Launcher is now the home screen.
- On your phone, open **`http://<tv-ip>:8765`** and type the **6-digit PIN** shown on the TV's home
  screen. Use *Add to Home screen* in your phone's browser to make it feel like an app.
- In the remote, **Theme** opens the theme picker. It also has the *random theme* and *party mode* switches.
- Long-press an app on the TV to pin it to the home row or move it.

The TV's IP can change when the router restarts. To stop that, reserve the address for the TV in
your router's DHCP settings.

## Limits

- **Real key presses (YouTube arrows, typing, mouse).** The launcher sends them by connecting to the
  TV's own ADB service at `127.0.0.1:5555`. That only works if the TV accepts local ADB connections
  without a prompt; many budget TVs do. If yours doesn't, the remote falls back to Android
  accessibility actions. Those work in most apps, but not for moving around inside YouTube.
- **Network debugging must stay on**, both for the real key presses and for installing updates.
- **Now Playing** reads the TV's media sessions. Some apps don't publish one, and then nothing shows.
- **Security.** The remote is plain HTTP on your local network, protected by the PIN. After 10 wrong
  PINs it locks for a minute. Don't forward port 8765 on your router.

## Debloat (optional, review first)

`debloat/packages.txt` was made for one VSTV / MediaTek TV. Check every line against your own TV
(`adb shell pm list packages`), or write your own list. Then run:

```powershell
.\debloat\apply.ps1 -Tv 192.168.1.50:5555     # switch the listed apps off
.\debloat\restore.ps1 -Tv 192.168.1.50:5555   # switch them back on
```

Never disable your TV's settings app, its HDMI / input apps, or the system's fallback home app.

## Uninstall

```sh
adb uninstall com.dabba.launcher
```

The TV goes back to its original home screen.

## Build from source (Windows)

```powershell
.\setup-build-tools.ps1     # JDK 17 + Android build tools into tools\ (~350 MB, nothing installed system-wide)
.\build.ps1                 # -> DabbaLauncher.apk (install.ps1 picks this up instead of release\)
```

The build uses aapt2, javac, d8 and apksigner directly, with no Gradle. Your build is signed with
your own debug key. If the prebuilt APK is already installed, uninstall it first (the signatures
differ).

### Project layout

| Path | What it is |
|---|---|
| `src/com/dabba/launcher/` | The launcher, themes, remote server, accessibility service, party mode and memory guard |
| `assets/remote.html` | The phone / laptop remote (one file, served by the TV) |
| `assets/dancers/` | Party-mode dancer frames (DNC2: gzipped 8-bit alpha frames, tinted on the TV) |
| `tools/dance-render/` | Renders dancer moves with three.js in headless Edge (`fetch-libs.ps1`, then `cast.ps1`) |
| `scene3d/` | Three.js scene where the Kiko and Bolt 3D characters were designed (`npm install`, `npm run dev`) |
| `debloat/` | Optional app-disabling scripts |
| `skills/setup/` | The Claude Code setup skill |
| `release/` | Prebuilt, signed APK |

## Licence

MIT, see [LICENSE](LICENSE). Third-party parts are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
