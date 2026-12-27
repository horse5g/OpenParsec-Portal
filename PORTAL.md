# OpenParsec Portal

Based on the Android v0.2.1 source, commit `5f7ffc2e4d2bad5d595ff3114c523d5f172ac74a`.
This build installs as **OpenParsec Portal** (`com.psportal.openparsec`).
It has its own login, preferences and local signing key. Upstream update
prompts are disabled because those releases target the original package.

## Experimental EGL and Wi-Fi (portal.12)

The optional renderer uses a dedicated display thread, a GLES 2 context
and a SurfaceView. Both renderers use the SDK for decoding and drawing.
Changing renderer takes effect when a new session creates its view.
Initialization failures revert to the standard view. An unrecoverable
context loss closes the session so the next connection can start cleanly.

The experimental path uses Choreographer on the render thread. With
Low Latency Video enabled, it adjusts the draw offset using the observed
draw and swap duration. It probes for fresher frames after a missed tick
and periodically during sustained motion. It caps a presentation at
three nonblocking SDK draws, checks the time budget before each extra
draw and swaps once. Repeated video does not cause new swaps unless
the window needs a redraw. The SDK provides no queue depth or guarantee
that an arbitrarily deep backlog can be drained in one tick.

The Wi-Fi request uses Android's low-latency Wi-Fi lock and the normal
WAKE_LOCK permission. It acquires no CPU wake lock and changes no saved
network settings. PortalTiming reports the held request, active renderer,
draw offset in microseconds, swaps and frames superseded before a swap.
The audio log counts repaired packet boundaries as edges. The input check
compares a packet boundary with eight neighboring slopes on each side
and smooths outliers in place, without waiting for the next packet.

Run DisplayTimingTest#compareRenderers on a Portal to compare synthetic
workloads. StreamPlaybackTest covers both renderer lifecycles and
StreamPacingTest covers adaptive timing and bounded catch-up. Use a live
stream for final verification. Display queue time is only one part of
controller-to-screen latency.

## Short audio gaps (portal.10–11)

The audio reader requests Android audio priority and polls every 2 ms.
The 48 kHz playback rate, 2,880-frame stereo ring and Android mixer
capacity are unchanged. The writer checks the playback head when input
stalls. If less than one mixer period remains, it waits until close
to the next mixer deadline and covers only the shortfall. Starting with
.11, the writer matches the last 2 ms against up to 24 ms of already
submitted stereo samples in RAM. A close match supplies a brief
continuation that fades to silence within 20 ms. A weak match fades out
over 2 ms. A returning packet crossfades back in. No extra audio is
queued in advance. The writer stops filling after 150 ms without input. The next 200 ms of catch-up can skip
stale samples only above three mixer periods, up to the amount replaced.

PortalPlayback logs the longest input gap in milliseconds, cumulative
underruns and interval totals in frames for overflow, gap coverage and
late samples removed. No sound is recorded. PortalAudioTest exercises
steady playback, an omitted block, a late burst, volume and route recovery
using silence on the wired output.

## Playback timing (portal.8–9)

On the Portal, .9 requests an EGL swap interval of zero only in paced
mode. Android's display callback still limits rendering. The audio mixer
blends up to 2 ms of samples when resuming after a reported underrun or
when skipping stale samples from a full ring. This cannot recover missing
audio packets. DisplayTimingTest compares swap intervals and draw offsets
with an isolated GL workload. Check timing on a live stream separately.

**Low Latency Video** paces GL requests with Android's display clock. After
missed refreshes on the 60 Hz Portal, the renderer can take up to two extra
nonblocking draws before swapping. It stops on the first repeat or once
4 ms of wall time has elapsed before the next draw. Turning the option off
restores continuous rendering. Neither mode changes the host display settings.

Audio polling runs on a separate session thread every 5 ms with at most
four nonblocking SDK polls per pass. The existing bounded stereo ring and
48 kHz mixer are unchanged. Pause and disconnect join the reader before
releasing native resources. The PortalTiming log contains numeric performance
samples and mode flags only. A frame counts toward FPS when the SDK reports
new video, at most once per swap. These measurements exclude host input and
panel scanout and cannot measure end-to-end latency.

Run StreamPacingTest for timing limits and StreamPlaybackTest for a simulated
180 ms video stall, pause/resume and detach on a real GL surface.

## Console interface (portal.7)

The launcher, sign-in and controller pages use a shared procedural backdrop.
On Android 13 and later a runtime shader draws the gradient ribbons. Earlier
versions use a linear gradient. Particle drawing pauses when hidden and
respects the system animation setting. The in-stream panel uses a static
scrim to keep menu animation off the streaming path.

During a session the Portal's mic-mute button toggles the menu, including
when the floating button is hidden. The shortcut accepts the controller's
Android mute key and the DualSense USB report. OpenParsec filters the mute
bit from passthrough and sends neutral reports while the menu is open.
Use the D-pad or left stick to move, Cross to select and Circle to close.
OpenParsec does not set Android's microphone state. Check the hardware
indicator before relying on mute.

Run `ConsoleTest` in the separate debug package to exercise launcher navigation,
computer details, graphics options, login and the controller preview. It uses
offline test data. `SessionUiTest` checks the floating menu and gesture controls.

## Controller continuity and host audio (portal.6)

Use the Windows helper with **HID only** in its banner. It creates one
gamepad interface and omits the USB speaker and microphone. The helper owns
the controller from pairing until exit. Temporary overlays and report gaps
send neutral controls. A disconnected client releases all controls while
Windows retains the same device. Start the helper before starting games
that enumerate controllers once. Use `--check` to test the USB descriptors,
input, release and resume cycles, and trigger feedback locally.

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
link is enabled on this page or in a resumed stream. Each end pins the other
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

See the [Windows build prerequisites](README.md#windows-helper) before running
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
