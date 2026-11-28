<h1 align="center">Dabba Launcher</h1>

<p align="center"><b>Your cheap Android TV is a dabba. This makes it a nice one.</b><br>
A fast home screen, a remote in your phone's browser, and a little guy who dances when you play music.</p>

<p align="center"><img src="docs/screenshots/theme-glass.jpg" alt="Dabba Launcher, Liquid Glass theme" width="820"></p>

---

Budget TVs ship with a launcher that takes three seconds to open, ads you didn't ask for, and a remote
that stops working the day you lose it. Dabba Launcher replaces the home screen with something that runs
smoothly on **~440 MB of RAM**, and lets any phone on your Wi-Fi drive the TV.

## Six looks, one tap to switch

<table>
<tr>
<td><img src="docs/screenshots/theme-aurora.jpg" alt="Aurora Glass"><br><sub><b>Aurora Glass</b></sub></td>
<td><img src="docs/screenshots/theme-neon.jpg" alt="Neon Arcade"><br><sub><b>Neon Arcade</b>, with the Now Playing card</sub></td>
<td><img src="docs/screenshots/theme-cinema.jpg" alt="Cinema"><br><sub><b>Cinema</b></sub></td>
</tr>
<tr>
<td><img src="docs/screenshots/theme-paper.jpg" alt="Paper Dot"><br><sub><b>Paper Dot</b></sub></td>
<td><img src="docs/screenshots/theme-holo.jpg" alt="Holo Ring"><br><sub><b>Holo Ring</b></sub></td>
<td><img src="docs/screenshots/theme-glass.jpg" alt="Liquid Glass"><br><sub><b>Liquid Glass</b></sub></td>
</tr>
</table>

Pick one from the phone remote, or let it shuffle to a new theme every time you press Home.

## The remote is your phone

<table>
<tr>
<td width="300"><img src="docs/screenshots/remote-phone.jpg" alt="Phone remote" width="280"></td>
<td>

Open `http://<tv-ip>:8765` on any phone on the same Wi-Fi and type the PIN from the TV screen. No app to install.

- **App grid** to launch anything in one tap
- **Real key presses**, so the arrows work inside YouTube too
- **Phone keyboard**: select a text box on the TV and a keyboard pops up on your phone. For YouTube search, tap ⌨
- **Mouse mode**: a touchpad with tap, long-press and two-finger scroll
- **Sleep**: the screen goes black and the music keeps playing
- Volume, Back, Home, the theme picker and a party-mode switch

</td>
</tr>
</table>

## Party mode

Play music, leave the TV on Home for 20 seconds, and a dancer takes over. The visualiser reacts to the
beat, and the colours change with the song's mood. A new dancer and new moves come up every time. Press
any button to get your home screen back.

<table>
<tr>
<td><img src="docs/screenshots/party-pip.jpg" alt="Party mode with Pip"></td>
<td><img src="docs/screenshots/party-samba.jpg" alt="Party mode with the Samba dancer"></td>
</tr>
</table>

<p align="center">
<img src="docs/screenshots/dancer-bolt-disco.jpg" alt="Bolt doing the disco" width="49%">
<img src="docs/screenshots/dancer-kiko3d-wave.jpg" alt="Kiko waving" width="49%">
</p>

The cast is Pip, Kiko, Bolt, Robot and Samba. Don't like it? Turn it off from the remote.

## Install

You need an Android TV (Android 7+) with **USB debugging** turned on: *Settings → About → click Build 7
times → Developer options*. You also need a computer on the same Wi-Fi, but only for this one-time setup.

**With [Claude Code](https://claude.com/claude-code)** (any OS). It walks you through everything,
including finding the TV:

```
/plugin marketplace add NitinGurawaliya/dabba-launcher
/plugin install dabba-launcher@dabba-launcher
```

Then just say *"set up Dabba Launcher on my TV"*.

**On Windows, by script:**

```powershell
git clone https://github.com/NitinGurawaliya/dabba-launcher.git; cd dabba-launcher
.\setup-build-tools.ps1 -AdbOnly     # grabs adb (~7 MB) into tools\
.\install.ps1 -Ip 192.168.1.50       # your TV's IP
```

On a Mac or Linux, or to do it by hand, see the **[manual install guide](docs/install.md)**. It also covers
updating, uninstalling and troubleshooting.

## Good to know

- **The laptop can go home after setup.** The remote runs on the TV itself.
- **Keep network debugging on.** It's how the remote sends real key presses.
- **Reserve your TV's IP in the router**, so the remote's address never changes.
- **Optional debloat scripts** can switch off vendor junk; [read this first](docs/install.md#debloat-optional).

## Build it yourself

No Gradle, no Android Studio: just `.\setup-build-tools.ps1` and `.\build.ps1`. See
[docs/development.md](docs/development.md) for the project layout and how the dancers are rendered.

<sub>MIT licensed, see [LICENSE](LICENSE). Holo Ring and Liquid Glass are adapted from
[Unbloat-Your-TV](https://github.com/imsks/Unbloat-Your-TV); other credits are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).</sub>
