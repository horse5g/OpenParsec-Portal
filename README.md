# OpenParsec Portal

An unofficial Android client for streaming a Parsec host to a **PlayStation Portal**. This fork of [OpenParsec for Android](https://github.com/nomadsgalaxy/OpenParsec) adds support for the Portal’s built-in controls, wired audio and optional DualSense adaptive triggers.

**Current source** · `0.2.1-portal.37` · Android ARM64 · `com.psportal.openparsec`

You’ll need a Portal that can already install Android apps and a PC set up as a Parsec host. The project includes the Android client and an optional Windows x64 helper. Portal Tools is a separate companion app.

## Downloads

Get the [latest release](https://github.com/horse5g/OpenParsec-Portal/releases/latest).

- Install **OpenParsec-Portal.apk** on the Portal. It uses the same certificate as previous Portal builds.
- For optional DualSense passthrough, choose **one** Windows x64 helper. **PortalDualSense.exe** includes the runtime. **PortalDualSense-Lite.exe** uses your installed x64 .NET Desktop Runtime (10 or 11). Both include the same controller library and use the same pairing and settings. Each matching ZIP includes the executable, instructions, licenses and source.
- Compare the download with **SHA256SUMS** using `Get-FileHash .\OpenParsec-Portal.apk` or `sha256sum OpenParsec-Portal.apk`.

To check the APK signer with Android SDK Build Tools, run
`apksigner verify --print-certs OpenParsec-Portal.apk`. The Portal release
certificate has this SHA-256 fingerprint across versions.

```text
e2b651e6cba3ff403b4a39c061a78527e012fe7140488305e8754ac2fefb5364
```

## Navigate the launcher

Choose a computer in the horizontal row with the D-pad or touch. Press Cross
on the selected tile or choose **Connect** to start streaming. A PC with
a shared library offers **Browse games** instead. The **•••**
button shows the computer owner, last refresh time and stream settings.
Tapping a PC tile or starting a connection moves that PC to the front.
Browsing with the D-pad keeps the row still. The last 32 PC IDs stay on
this device across restarts and clear on sign-out. Unused PCs appear
after recent ones, with online PCs first.
The tiles after the divider open the controller test, DualSense pairing
and graphics settings. L1 and R1 move between Computers, Games and Friends.
Press Square to refresh or Triangle to open settings. The button symbols
show which shortcuts are active. Use Circle to back out of a panel.

The menu draws moving gradients and particles directly on the device.
The animated background stays out of the live video. Open **Settings**
to browse categories on the left and change their options on the right.

## Customize the home screen

Use L1 and R1 to switch tabs. Left and right move through your PCs or
games, keeping the selected tile near the left edge. Press down for the
actions and up to return to the same tile. Games without cover art get
a colorful tile based on their library ID.

In Settings, L1 and R1 change categories. Right or Cross enters a category,
and Left from a regular row returns to the categories. Left and right adjust a
focused slider or preview a theme. Cross saves a previewed color. Circle
dismisses a picker without changing its value or closes Settings.

Open **Settings → Appearance** and choose Ocean, Aurora, Iris, Rose, Ember,
Glacier or Graphite. The preview updates immediately. Use **Background
motion** to freeze the waves, particles and game artwork zoom. Turn off **Game artwork as
background** to keep the abstract theme behind your game covers. These
choices stay on this device and do not change the Windows helper theme
or the video stream.

Artwork changes after a 180 ms pause so you can scroll quickly. The launch
screen carries your selected artwork into the connection and fades away on
the first new video frame, with a 1.5 second fallback after connection.
The home screen shows requested display settings and decoder preference.
Check performance stats during a stream for live measurements.

Under **Appearance**, **Particles over artwork** is off by default and requires
both artwork and motion. **Fade idle controls** dims secondary text and
controller hints after eight seconds. **Navigation sounds** starts on at
32% menu volume. Change **Menu volume** or disable these sounds without
changing stream audio or device volume.

## Launch from Games

Use the .37 app with the .34 Windows helper or later. On the gaming PC, turn on
**Enable companion features → Display, audio and games → Game library**.
Discover or add titles, select the games you want, enable sharing and
save. Leave the helper running. Keep **Built-in controller** and
**Use in games** on. First-time users should connect once to pair.

1. Highlight your computer in **Computers**. Choose **Browse games** or
   press R1 for **Games**. The Portal checks the paired helper automatically.
   Older manual pairings can also link automatically when exactly one PC
   matches the Windows computer name. If the names differ or more than one
   PC matches, use **Link library** on the correct PC. Square refreshes the list.
2. Pick **Desktop** to connect normally, **Big Picture** for Steam's
   controller interface, or select a game. The PC button returns to Computers.
3. Cross or a tap connects the stream and requests the approved title once
   the live Companion link is ready. If sharing was revoked, the desktop
   stays open. Reconnecting will not replay the launch.

If Companion detects a Steam game update at launch, it waits up to 15
minutes while the session and permission stay active. Once Steam reports
the game ready for several checks, Companion requests it once more if it
hasn't started. Check Steam on the desktop if an update stalls or requires
input. Reconnecting does not resume an earlier request.

Desktop and Big Picture stay pinned. Games launched through the Portal
appear most recent first, followed by other games alphabetically. The
helper shares up to 64 approved titles plus the shortcuts. It checks Steam's
local cache for portrait covers and wide library artwork. Use **Cover…** or
**Backdrop…** to override either image for any title. Save and press Square
to refresh. The Portal shows the covers first, then fades the selected game's
backdrop across the screen. With no wide art it uses the cover, then the
animated background if neither is available. The .31 helper supplies covers
only. Browsing does not attach a controller or change the
host's audio and display settings.

## Switch between gamepad and keyboard input

Open the floating session menu or press mic mute. **Swap to KBM** uses
the Portal controls as keyboard and mouse. The left stick sends WASD,
the right stick moves the pointer, R2 clicks, L2 right-clicks and Cross
sends Space. Each new session starts in gamepad mode.

Open **KBM mappings** to browse the 25 bindings on the left. A blue line
connects the selected row to the matching control on the DualSense.
Tap a row or the control itself to open the key picker.
While **Listening** is active you can also press a button, pull a trigger or
move a stick to open its binding. Mic mute toggles detection.

Use L1 and R1 or tap a category to switch between the QWERTY **Keyboard**,
an interactive **Mouse**, **Navigation**, **Function keys** and **Shortcuts**.
Pick an action by touch or with the D-pad and Cross. **Unbind** clears it.
Circle or Back leaves the picker without changing the binding. The function
row covers F1–F24. The bundled SDK only names keys through F19, so F20–F24
use their numeric key codes and still need verification on the host.

- **Combo** assigns two or three actions to one control. Choose across tabs,
  tap an action again to remove it and choose **Apply**. Modifiers go down
  first. **Shortcuts** offers common combinations in one tap.
- **Preset 1** keeps your existing layout. Switch among three slots to edit
  them. **Reset** affects the selected slot. **Save** stores all three and
  activates the selected slot. **Cancel** discards edits and slot changes.
- **Preview** shows button presses, stick movement and trigger travel locally
  without sending them to the host. Press mic mute or tap **Done** to exit.

The controller diagram uses [Sony’s official DualSense line art](https://controller.dl.playstation.net/controller/lang/gb/2100001.html)
(front view, RGB sheet 3), © Sony Interactive Entertainment Inc. The artwork
remains the property of its owner. The selection indicator is drawn separately.

KBM keeps an attached gamepad idle so games that check only at launch keep
their controller. **Disconnect gamepad** explicitly unplugs it without ending
the stream. Use **Reconnect gamepad** to reconnect or **Swap to gamepad**
to return to controller input. Some games require a restart after unplugging.
DualSense USB removal needs the Windows helper with **Manual disconnect**
in its banner. Older helpers only pause input. The touch gamepad is available
during streaming under **Settings → Controller → Touch gamepad** in standard mode.

## When audio gets ahead of video

Low Latency Video checks for queued frames on both renderers, including
when a 24 or 30 fps stream leaves gaps between display refreshes. It skips
older frames when catching up. The SDK does not expose matching audio and
video timestamps, so this cannot measure lip sync directly.

If the same sound lead also occurs on another Parsec client, use the
in-session menu under **Settings → Stream controls → Audio delay**.
Start with the observed gap (500 ms for half a second) and adjust in
25 ms increments. The delay only affects audio in this session. It resets
to Off when you leave the session. Keep it off for low-latency play.

## Try the experimental renderer

In **Settings → Graphics**, turn on **Experimental Renderer** and leave
**Low Latency Video** on. Disconnect and start a new session to switch
renderers. The standard renderer remains the default. For comparison, play
the same scene with each renderer and enable **Show Performance Stats**.
The overlay identifies the standard path as GL and the experimental path
as EGL. An initialization failure returns to GL and clears the preference.

**EGL Presentation Timing** uses Android 13 display deadlines on the
experimental renderer. On the Portal, the timed renderer requests ordered
swaps and leaves buffer timestamps to Android. It uses measured display
timing to adjust when each draw starts. CPU deadlines and backlog recovery
take priority.
Disable the option and reconnect to compare the prior asynchronous EGL path.
**Detailed Performance Stats** adds frame and network graphs, draw and
presentation percentiles when available, and local mixer statistics.
See the [pipeline report](PIPELINE.md) for definitions and test results.

**Settings → Stream controls → Low Latency Wi-Fi** asks Android to
prioritize latency while streaming. It defaults to on from Android 10 and
may use more power. It releases the request on pause or disconnect.

## What changed

| Feature | How to use it |
| --- | --- |
| Low Latency Video | Under **Settings → Graphics**, the default mode times draws to the display refresh and catches up after a stall. Switch it off to compare continuous rendering. Audio polling runs independently in both modes. |
| Performance stats | FPS counts fresh video frames submitted by the client. Peak draw gap is the longest interval between draw calls during a sample. Ping, decode and encode times come from Parsec. |
| Built-in controller | Open **Test controller** before signing in, or go to **Settings → Controller → Test controller**. Check both sticks, the D-pad, buttons and analog triggers locally. |
| Combined touch and physical input | In standard mode both control the same player. Touch takes priority on an axis until you release it. |
| Adaptive triggers | Pair the [Windows helper](host/README.txt) under **Settings → Controller → DualSense passthrough**. Supported games can send L2 and R2 effects back to the Portal. |
| Session menu | Press the Portal’s **mic-mute** button during a session, even with the controls hidden. Navigate with the D-pad or left stick, select with Cross, and close with Circle or mic-mute. |
| Hide UI | Choose **Hide UI** in the session menu. Choose **Show UI**, swipe inward from either side or press Back once to restore the controls. A four-finger tap also restores and resets the overlays. |
| Headphone routing | The client prefers the wired jack, then an external USB audio device, then Android’s default output. It skips the internal controller and PlayStation Link adapter when selecting USB headphones. |
| Packet transitions | The mixer checks for unusually large amplitude jumps between audio packets and smooths the affected channel over 1 ms. Buffer capacity and playback rate are unchanged. |
| Audio recovery | The player uses Android’s regular mixer and a dedicated playback thread. It fades short gaps, discards stale catch-up samples when the mixer is full and reopens playback after repeated write timeouts. |
| Fine volume | With Portal Tools, use **Quick Controls → OpenParsec Volume** or the stream slider in the shade. There are 64 gain steps plus mute. Hardware buttons still change Android media volume. |

The client retains upstream’s touchpad and direct-touch modes, draggable mouse controls, keyboard shortcuts and display settings. It has a separate login and preferences from upstream. Upstream APK update prompts are disabled.

## Start with standard controller mode

1. Install the client, open **Test controller** and check that the buttons respond.
2. Leave **Built-in controller** enabled. Install Parsec’s virtual gamepad driver on the host for standard gamepad input.
3. Sign in, connect to your PC and press Cross. On Windows, run `joy.cpl` to check that the host sees input.
4. For diagnostics, enable **Graphics → Show Performance Stats**. The gamepad counter shows updates accepted by the local SDK. Check the host separately to confirm delivery.

Standard input and automatic headphone selection work without the Windows helper. To let Android choose the output instead, turn off **Auto Headphones** in Portal Tools. The client’s own routing only affects its stream.

## Optional DualSense passthrough

This mode needs a Windows x64 host, a private LAN and a compatible Portal with read/write access to `/dev/dualsense`. The helper uses [libVIIPER](https://github.com/DualSenseClient/VIIPER/tree/v1.0.1) and the [usbip-win2 driver](https://github.com/vadimgrn/usbip-win2/releases/tag/v.0.9.8.1).

1. Open **OpenParsec Companion** (`PortalDualSense.exe`) on the Windows 10/11 x64 gaming PC. See the [driver and setup guide](host/README.txt). Existing pairings carry over.
2. With the helper visible, start a stream from OpenParsec Portal on the same private network. The Portal offers pairing during the first two minutes.
3. Click **Pair Portal** on Windows. Compare the three groups of characters and tap **Codes match** on the Portal only if identical. Future sessions reconnect automatically.

Close or minimize to keep the helper in the tray. Click the controller icon to
reopen it or right-click → **Exit** to stop it. Appearance follows Windows by
default. Starting at sign-in is optional. **Enable companion features** is off
by default. Its power options apply during a real stream and release
on disable, disconnect or exit.

If discovery is blocked, use **Connection** to enter the IP shown under
**Settings → Controller → DualSense passthrough**. Manual **Pair PC**
also works without a stream. The desktop helper checks for a changed
address on private or domain-authenticated LANs. Keep TCP 48627 and
UDP 48628 local.

**Connect to the gaming PC before launching the game.** Check for **Wireless Controller**
in `joy.cpl` once the stream connects. The helper adds no Windows audio devices.
The controller stays attached with neutral input during menus, KBM mode and
temporary controller loss. A broken link gets 30 seconds to reconnect before
removal on the next retry. Ending the session normally, stopping the app,
manually disconnecting the pad or exiting the helper removes the device.

While linked, the app suspends the standard gamepad and touch pad to prevent duplicate input. Standard input resumes if the helper disconnects. New in-stream pairings apply to the selected Parsec host. Older or manual pairings are independent of the selected host. **Turn off passthrough before streaming another PC with those pairings.**

Adaptive triggers depend on game support. HD haptics, controller audio and light effects are outside the scope of this bridge. The simulated USB test exercises trigger feedback. Check driver attachment and game compatibility on your own host.

## Optional companion features

Open **PortalDualSense.exe → Enable companion features** on the gaming PC.
The helper starts in controller-only mode. Turning off the master switch
preserves preferences and restores the desktop. See the [setup and recovery guide](host/README.txt).

- **Display, audio and games → Display and audio** sets the next stream's
  projection, monitor, optional primary 1080p/60 Hz, SDR and playback device.
  New display plans require a preview with an 18-second rollback. The helper
  restores the previous layout and playback defaults on disconnect. Use
  **Restore desktop** from the tray to revert early. A pending recovery
  retries on the next helper launch.
- **Wake-on-LAN** shares the active network adapter address over the paired
  connection. Stream once, then use **Wake PC** on the offline host on the
  same LAN. Requires a wake-capable PC with network wake already configured.
- **Game library** reads Steam, Epic and GOG metadata on demand. Choose
  titles or add a local executable, enable sharing and save. The [Games tab](#launch-from-games)
  shows the approved titles. No extra port or background scanner is needed.

## Automated builds

[GitHub Actions](https://github.com/horse5g/OpenParsec-Portal/actions/workflows/release.yml)
runs the Android unit tests and Windows helper self-check on pull requests,
main and version tags. Download **portal-windows** for both helper builds.
Pull requests get the separate **android-testbuild** APK. Trusted main and
version tag runs also produce the signed **portal-android** artifact.

The signing job uses the `portal-signing` environment restricted to main
and `v*` tags. Only the signing step receives `PORTAL_KEYSTORE_B64` and
`PORTAL_KEYSTORE_PASSWORD`. It verifies the package ID and pinned certificate
before uploading the APK. Keep signing files out of the repository.
To publish, push a tag matching `v` followed by the Android version name
from a tested commit. Both platforms must pass before publication.

## Build from source

Clone this repository and run the following commands from its root.

```sh
git clone https://github.com/horse5g/OpenParsec-Portal.git
cd OpenParsec-Portal
```

### Android

Use JDK 17, Android SDK 35, NDK `27.1.12297006` and CMake `3.22.1`. Set `ANDROID_HOME` or configure `sdk.dir` in a local `local.properties` file.

```powershell
.\gradlew.bat :app:assembleDebug :app:testReleaseUnitTest :app:assembleRelease
```

On Linux or macOS, use `bash gradlew` in place of `.\gradlew.bat`.

- **Debug** builds to `app/build/outputs/apk/debug/app-debug.apk` and uses the separate `.testbuild` package. It can coexist with the release app. Portal Tools shares its audio settings only with the release package.
- **Release** builds to `app/build/outputs/apk/release/app-release-unsigned.apk`. Sign it with your own Android signing key before installing. Keep the same key for future in-place updates.

### Windows helper

Use PowerShell 7, Git, Go 1.27.1 or newer, LLVM-MinGW x64 and the .NET 10 or 11 SDK on Windows x64. Put the toolchains on your PATH.

```powershell
$env:CC = 'clang'
.\host\build.ps1
.\app\build\PC-single\PortalDualSense.exe --check
```

The build compiles the HID-only VIIPER library once and packages it in both executables. The default output includes both EXEs and both source ZIPs in the parent directory. Use **-Variant Standalone** or **-Variant Lite** to build just one. Lite prefers .NET Desktop 10 and can use the next installed major version if 10 is absent. The local check exercises the virtual USB device without a driver or Portal.

## Testing and privacy

See [Portal implementation and test notes](PORTAL.md) for the controller, audio and overlay tests. Keep signing keys, local configuration, logs, pairing codes and the helper’s `%LOCALAPPDATA%\OpenParsecPortal` folder private.

The inherited Parsec SDK includes an older OpenSSL build. Connect only to trusted hosts. See [upstream’s limitations](https://github.com/nomadsgalaxy/OpenParsec#known-limitations) for details.

## Credits and license

Based on [NomadsGalaxy’s Android port](https://github.com/nomadsgalaxy/OpenParsec/tree/5f7ffc2e4d2bad5d595ff3114c523d5f172ac74a) of [hugeBlack’s OpenParsec](https://github.com/hugeBlack/OpenParsec). Streaming uses the [Parsec](https://parsec.app) SDK.

This fork retains the upstream [GPLv3 license](LICENSE). The bundled Parsec SDK binaries remain subject to their original terms. The Windows helper package includes libVIIPER’s license notices and the helper source.
