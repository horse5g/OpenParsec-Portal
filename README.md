# OpenParsec Portal

An unofficial Android client for streaming a Parsec host to a **PlayStation Portal**. This fork of [OpenParsec for Android](https://github.com/nomadsgalaxy/OpenParsec) adds support for the Portal’s built-in controls, wired audio and optional DualSense adaptive triggers.

**Current source** · `0.2.1-portal.5` · Android ARM64 · `com.psportal.openparsec`

You’ll need a Portal that can already install Android apps and a PC set up as a Parsec host. The project includes the Android client and an optional Windows x64 helper. Portal Tools is a separate companion app.

## What changed

| Feature | How to use it |
| --- | --- |
| Built-in controller | Open **Test controller** before signing in, or go to **Settings → Controller → Test controller**. Check both sticks, the D-pad, buttons and analog triggers locally. |
| Combined touch and physical input | In standard mode both control the same player. Touch takes priority on an axis until you release it. |
| Adaptive triggers | Pair the [Windows helper](host/README.txt) under **Settings → Controller → DualSense passthrough**. Supported games can send L2 and R2 effects back to the Portal. |
| Hide UI | Open the floating session menu and tap **Hide UI**. Swipe inward from either side or press Back once to restore the controls. A four-finger tap also restores and resets the overlays. |
| Headphone routing | The client prefers the wired jack, then an external USB audio device, then Android’s default output. It skips the internal controller and PlayStation Link adapter when selecting USB headphones. |
| Audio recovery | The player uses Android’s regular mixer and a dedicated playback thread. It drops stale audio on output changes and reopens playback after repeated write timeouts. |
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

1. Build the helper below and follow the [driver and pairing instructions](host/README.txt).
2. On the Portal, open **Settings → Controller → DualSense passthrough → Pair PC**. Start `PortalDualSense.exe` on the gaming PC and enter the address shown on the Portal.
3. Compare all three code groups and confirm on both devices only if they match. Enable **Use in games** and leave the helper running. Later launches reconnect automatically. Use `--address` if the Portal’s IP changes.

While linked, the app suspends the standard gamepad and touch pad to prevent duplicate input. Standard input resumes if the helper disconnects. The helper stays paired to one PC independently of Parsec host selection. **Turn off passthrough before streaming another PC.** Keep the connection on a trusted LAN and do not forward TCP port 48627.

Adaptive triggers depend on game support. HD haptics, controller audio and light effects are outside the scope of this bridge. The simulated USB test exercises trigger feedback. Check driver attachment and game compatibility on your own host.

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

Use PowerShell 7 and the .NET 10 or 11 SDK on Windows x64.

```powershell
.\host\build.ps1
.\app\build\PC-single\PortalDualSense.exe --check
```

The build downloads and verifies libVIIPER, then bundles the library and .NET runtime into one executable. It also writes `PortalDualSense.exe` and `PortalDualSense-win-x64.zip` to the parent of the repository. The local check needs neither a driver nor a Portal.

## Testing and privacy

See [Portal implementation and test notes](PORTAL.md) for the controller, audio and overlay tests. Keep signing keys, local configuration, logs, pairing codes and the helper’s `%LOCALAPPDATA%\OpenParsecPortal` folder private.

The inherited Parsec SDK includes an older OpenSSL build. Connect only to trusted hosts. See [upstream’s limitations](https://github.com/nomadsgalaxy/OpenParsec#known-limitations) for details.

## Credits and license

Based on [NomadsGalaxy’s Android port](https://github.com/nomadsgalaxy/OpenParsec/tree/5f7ffc2e4d2bad5d595ff3114c523d5f172ac74a) of [hugeBlack’s OpenParsec](https://github.com/hugeBlack/OpenParsec). Streaming uses the [Parsec](https://parsec.app) SDK.

This fork retains the upstream [GPLv3 license](LICENSE). The bundled Parsec SDK binaries remain subject to their original terms. The Windows helper package includes libVIIPER’s license notices and the helper source.
