# OpenParsec Portal

An unofficial Android client for streaming a Parsec host to a **PlayStation Portal**. This fork of [OpenParsec for Android](https://github.com/nomadsgalaxy/OpenParsec) adds support for the Portal’s built-in controls, wired audio and optional DualSense adaptive triggers.

**Current source** · `0.2.1-portal.13` · Android ARM64 · `com.psportal.openparsec`

You’ll need a Portal that can already install Android apps and a PC set up as a Parsec host. The project includes the Android client and an optional Windows x64 helper. Portal Tools is a separate companion app.

## Downloads

Get the [latest release](https://github.com/horse5g/OpenParsec-Portal/releases/latest).

- Install **OpenParsec-Portal.apk** on the Portal. It uses the same certificate as previous Portal builds.
- For optional DualSense passthrough, run **PortalDualSense.exe** on the Windows x64 gaming PC. **PortalDualSense-win-x64.zip** includes the same executable, instructions, licenses and source.
- Compare the download with **SHA256SUMS** using `Get-FileHash .\OpenParsec-Portal.apk` or `sha256sum OpenParsec-Portal.apk`.

To check the APK signer with Android SDK Build Tools, run
`apksigner verify --print-certs OpenParsec-Portal.apk`. The Portal release
certificate has this SHA-256 fingerprint across versions.

```text
e2b651e6cba3ff403b4a39c061a78527e012fe7140488305e8754ac2fefb5364
```

## Navigate the launcher

Choose a computer in the horizontal row with the D-pad or touch. Press Cross
on the selected tile or choose **Connect** to start streaming. The **•••**
button shows the computer owner, last refresh time and stream settings.
Tapping a PC tile or starting a connection moves that PC to the front.
Browsing with the D-pad keeps the row still. The last 32 PC IDs stay on
this device across restarts and clear on sign-out. Unused PCs appear
after recent ones, with online PCs first.
The tiles after the divider open the controller test, DualSense pairing
and graphics settings. L1 and R1 switch between Computers and Friends.
Use Circle to back out of a panel.

The menu draws moving gradients and particles directly on the device.
The animated background stays out of the live video. Open **Settings**
to browse categories on the left and change their options on the right.

## Try the experimental renderer

In **Settings → Graphics**, turn on **Experimental Renderer** and leave
**Low Latency Video** on. Disconnect and start a new session to switch
renderers. The standard renderer remains the default. For comparison, play
the same scene with each renderer and enable **Show Performance Stats**.
The overlay identifies the standard path as GL and the experimental path
as EGL. An initialization failure returns to GL and clears the preference.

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

1. Download the helper from the release or build it below and follow the [driver and pairing instructions](host/README.txt).
2. On the Portal, open **Settings → Controller → DualSense passthrough → Pair PC**. Start `PortalDualSense.exe` on the gaming PC and enter the address shown on the Portal.
3. Compare all three code groups and confirm on both devices only if they match. Enable **Use in games** and leave the helper running. Later launches reconnect automatically. Use `--address` if the Portal’s IP changes.

**Start the paired helper before launching the game.** Wait for **Controller ready** and leave the helper open. It keeps the same virtual controller attached across streaming sessions and network interruptions. The shade and in-stream settings pause input. Closing the helper removes the controller. The new **HID only** build adds no Windows playback or recording devices.

While linked, the app suspends the standard gamepad and touch pad to prevent duplicate input. Standard input resumes if the helper disconnects. The helper stays paired to one PC independently of Parsec host selection. **Turn off passthrough before streaming another PC.** Keep the connection on a trusted LAN and do not forward TCP port 48627.

Adaptive triggers depend on game support. HD haptics, controller audio and light effects are outside the scope of this bridge. The simulated USB test exercises trigger feedback. Check driver attachment and game compatibility on your own host.

## Automated builds

[GitHub Actions](https://github.com/horse5g/OpenParsec-Portal/actions/workflows/release.yml)
runs the Android unit tests and Windows helper self-check on pull requests,
main and version tags. Download **portal-windows** for the helper.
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

The build compiles pinned VIIPER source with just the HID interface, then bundles the library and .NET runtime into one executable. It also writes `PortalDualSense.exe` and `PortalDualSense-win-x64.zip` to the parent of the repository. The local check exercises the virtual USB device without a driver or Portal.

## Testing and privacy

See [Portal implementation and test notes](PORTAL.md) for the controller, audio and overlay tests. Keep signing keys, local configuration, logs, pairing codes and the helper’s `%LOCALAPPDATA%\OpenParsecPortal` folder private.

The inherited Parsec SDK includes an older OpenSSL build. Connect only to trusted hosts. See [upstream’s limitations](https://github.com/nomadsgalaxy/OpenParsec#known-limitations) for details.

## Credits and license

Based on [NomadsGalaxy’s Android port](https://github.com/nomadsgalaxy/OpenParsec/tree/5f7ffc2e4d2bad5d595ff3114c523d5f172ac74a) of [hugeBlack’s OpenParsec](https://github.com/hugeBlack/OpenParsec). Streaming uses the [Parsec](https://parsec.app) SDK.

This fork retains the upstream [GPLv3 license](LICENSE). The bundled Parsec SDK binaries remain subject to their original terms. The Windows helper package includes libVIIPER’s license notices and the helper source.
