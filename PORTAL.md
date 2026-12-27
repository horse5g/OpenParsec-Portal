# OpenParsec Portal

Based on the Android v0.2.1 source, commit `5f7ffc2e4d2bad5d595ff3114c523d5f172ac74a`.
This build installs as **OpenParsec Portal** (`com.psportal.openparsec`).
It has its own login, preferences and local signing key. Upstream update
prompts are disabled because those releases target the original package.

## Audio recovery (portal.5)

OpenParsec uses Android's regular media mixer. On the Portal the low-latency
MMAP stream sometimes stopped consuming frames even while marked active.
Audio now runs on a worker with at most 60 ms of pending stereo PCM.
Switching outputs discards pending samples for the old device. Three
consecutive write timeouts cause the worker to reopen the stream.

The debug `PortalAudioTest` checks gain and sustained playback with wired
headphones attached. It simulates three stalled writes, requests the
default output, then requests the headset again and verifies that Android's
playback position advances for at least eight seconds.

## Headphones and fine volume (portal.3)

Portal Tools 0.15 shares two saved settings from Quick Controls. Auto
Headphones requests the wired headset or an external USB output directly
from AAudio. The app monitors device changes, excludes the built-in USB
controller and Link adapter, and reopens the stream on an output change.
If no external device is selected, it uses Android's default route. The
settings provider only accepts calls from the installed OpenParsec Portal
package. Playback works without a PC-side audio helper or shell access.

OpenParsec Volume scales the stereo PCM before playback. 0 mutes, 1–64
sets −63 through 0 dB. The hardware buttons set Android's separate media
volume. Use the Portal Tools shade during streaming or Quick Controls.

The on-device debug test `PortalAudioTest` requires headphones. With the
system helper stopped and the global route set to speaker plus controller,
five silent playback tests opened port 708 and advanced 35,232 frames each.
The gain check covers mute, 1, 32, 63 and 64. A separate integration test
confirmed the signed player received live slider updates from Portal Tools.

## DualSense passthrough (portal.2)

See [Windows setup and pairing](host/README.txt). This build uses an optional,
separately paired Windows x64 helper for native controller input and adaptive
trigger feedback. Parsec's bundled SDK exposes ordinary motor rumble. The
[official Parsec gamepad guide](https://support.parsec.app/hc/en-us/articles/32381705301908-Setup-Gamepad)
describes the USB-connected Windows client requirements for its full feature set.

Open **Settings → Controller → DualSense passthrough** or open **DualSense**
from the controller checker. Pairing is off by default. The Portal listens
on its private wlan0 address on TCP 48627 only while pairing or while a paired
link is enabled on this page or in a focused stream. Each end pins the other
certificate after you compare the displayed codes and confirm on both devices.
The helper's USB/IP service listens only on the PC loopback address.

The helper maps 64-byte Portal HID inputs into the raw input API of
[libVIIPER 1.0.1](https://github.com/DualSenseClient/VIIPER/tree/v1.0.1).
The reverse channel carries only the trigger flags and two 11-byte effect
blocks. Missing heartbeats, disconnection and leaving the page release both
triggers. The ordinary SDK controller is unplugged during passthrough to avoid
double input and resumes on the next input after disconnection.

The Windows helper bundles libVIIPER and .NET in `PortalDualSense.exe`.
Run it under the same Windows user to reconnect to the saved Portal automatically.
Use `--address` to change the address without resetting pairing. Use `--check`
for a local library and virtual bus test without a Portal or Windows driver.

Build the Windows package with PowerShell 7 and the .NET 10 or 11 SDK using
`./host/build.ps1`. To check the transport without a Windows kernel driver,
run the helper with `--test-bus`, pair it on the controller page, then run
`python host/test_usb.py`. The test applies brief light resistance. On the
Portal the simulated USB host read R2/L2 status 09/09, 09/02, 02/09, 02/02,
then 09/09. Exiting with both active also returned to neutral. Windows driver
attachment and game-specific behavior still require a real game host.

## Hide the stream controls

Tap the floating session button and choose **Hide UI**. Swipe inward from
either side of the screen, or press Android Back once, to restore the controls.
The four-finger reset also restores them. This hides the session button,
keyboard and mouse controls, touch gamepad and stats for this session only.
The physical controller, DualSense link and remote mouse pointer remain available.
Your overlay preferences stay unchanged.

## Using the controller

1. Tap **Test controller** before signing in, or use **Settings → Controller → Test controller**.
   This local test shows the mapped inputs without sending them to a PC.
   Use the back arrow to return.
2. Leave **Built-in controller** enabled in Settings. Connect to the host and
   press Cross. The on-screen pad is optional.
3. For diagnostics, enable **Graphics → Show Performance Stats**. The gamepad
   line counts updates accepted by the local Parsec SDK, or shows a send error.
   Check the host's game controller panel to verify reception separately.

The touch controls and physical inputs use the same Parsec controller ID, 1.
They control one player. Button holds combine, and an active touch axis takes
priority until released. Disconnecting a device clears its inputs. Backgrounding
or reconnecting resets the shared controller. The Portal's right stick uses
Z/RZ, its triggers expose paired analog axes, and its D-pad can produce hat or
key events. A small dead zone filters stick drift.

## Local builds

Use JDK 17, Android SDK 35, NDK 27.1.12297006 and CMake 3.22.1.

```powershell
.\gradlew.bat :app:assembleRelease :app:testReleaseUnitTest
```

Sign the unsigned release with the same local key to update in place. Keep
`portal-release.p12` and `portal-signing.env` private and out of source control.
The debug build uses a separate application ID. To run the instrumentation
checks with the Portal awake and its controller connected, use

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.example.parsecdemo.PortalGamepadTest"
```

The device tests use the connected controller's actual motion ranges and
constructed input events. They do not require a host login.
