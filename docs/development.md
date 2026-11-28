# Development

[← Back to README](../README.md)

## Build (Windows)

```powershell
.\setup-build-tools.ps1     # JDK 17 + Android build-tools 34 into tools\ (~350 MB, nothing installed system-wide)
.\build.ps1                 # -> DabbaLauncher.apk
.\install.ps1 -Ip <tv-ip>   # installs your build (it prefers DabbaLauncher.apk over release\)
```

The build runs aapt2, javac, d8 and apksigner directly, with no Gradle. On the first run it makes its own
debug key, so if the prebuilt APK is already on the TV, uninstall that first. When you ship a new version,
bump `--version-code` / `--version-name` in `build.ps1` and copy the APK into `release/`.

## Layout

| Path | What's there |
|---|---|
| `src/com/dabba/launcher/` | The launcher: themes, home screens, remote server, accessibility service, party mode, memory guard |
| `assets/remote.html` | The phone remote, a single file served by the TV |
| `assets/dancers/<character>/<move>.bin.gz` | Party-mode frames |
| `tools/dance-render/` | Renders dancer moves with three.js in headless Edge |
| `scene3d/` | The three.js scene where Kiko and Bolt were designed (`npm install`, `npm run dev`) |
| `skills/setup/` | The Claude Code setup skill (this repo is also a plugin marketplace) |
| `debloat/` | Optional app-disabling scripts |
| `release/` | The prebuilt, signed APK |

## How the remote works

`RemoteServer` serves `remote.html` and a small HTTP + WebSocket API on port 8765. Every call needs the
PIN. Key presses go through `KeySender`. It speaks the ADB wire protocol to the TV's own adbd at
`127.0.0.1:5555` and runs `Injector` through `app_process` as the shell user, so the keys look like a real
remote. If that isn't available, it falls back to the accessibility service.

## Dancers

Each move is a DNC2 file: gzip of the `DNC2` magic, then `w, h, frames, cycleMs, flags, bpm` (int32 LE),
then `frames × w × h` bytes of light × coverage. The TV tints the frames with the current song's colours.
The launcher picks moves up from the file names, so you add one just by dropping in a file.

To render new ones:

```powershell
.\tools\dance-render\fetch-libs.ps1                                  # three.js r160 + example models
python -m http.server 8124 --bind 127.0.0.1 --directory tools\dance-render
.\tools\dance-render\cast.ps1 -Char bolt -Move disco -Query "move=disco"
```

New rigs go in `tools/dance-render/ext/<name>.js` and export
`build(THREE) → { root, torso, head, armL, armR, hipL, hipR, armRest }`. `scene3d/` builds these with
`npm run build:export`.
