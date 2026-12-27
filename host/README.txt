OpenParsec Portal  |  DualSense passthrough  |  Windows x64  |  HID only

Upgrading on a paired PC

Close the previous helper. Copy PortalDualSense.exe to a new folder and
double-click it under the same Windows account. It automatically reconnects
using your existing pairing and saved Portal address. No separate DLL is
needed. Keep the helper open while playing. Check for "HID only" in the
startup banner. This version exposes no Windows audio devices. If the old
helper changed your output, reselect your normal playback device in Windows.

One-time setup on the Windows gaming PC

1. Install the x64 USBip-0.9.8.1-x64.exe from the official usbip-win2 release.
   https://github.com/vadimgrn/usbip-win2/releases/tag/v.0.9.8.1
   Allow the Windows driver installation and restart if prompted. Keep the
   Parsec driver installed for standard gamepad mode.
2. Copy PortalDualSense.exe to your PC. The .NET runtime and libVIIPER
   are bundled. No ADB connection, VIIPER service, port
   forwarding or Parsec configuration change is needed.
3. Connect both devices to the same private network. The PC can use Ethernet.
   In OpenParsec Portal, open Settings > Controller > DualSense passthrough.
   You can also use Test controller > DualSense before login. Tap Pair PC.
4. Run PortalDualSense.exe on the gaming PC. Enter the Portal IP shown on
   that screen. Compare all three groups of characters. If identical, tap
   Codes match on the Portal, then type YES on the PC. If they differ,
   close both screens and retry on a trusted network.
5. Wait for DualSense connected. While that page is open, the PC receives
   live controller input. Run joy.cpl on Windows and look for a new Wireless
   Controller. Close the pairing page. The controller stays attached and
   idle until you enter a stream. Keep the helper running.

Playing

Leave Built-in controller and Use in games on. Connect to THIS PC in the
OpenParsec Portal app. Wait for DualSense connected before launching the
game. For games with native DualSense support, disable Steam Input for that
game if it is converting the pad to XInput. Enable adaptive triggers in the
game. Some games only detect controllers on startup. OpenParsec Portal
0.2.1-portal.6 keeps the controller attached with neutral inputs while
the shade or in-session settings take focus. Leaving the app disconnects it.

For games that only check for a controller at startup, start the paired
helper first. Wait for "Controller ready" and check joy.cpl before starting
the game. Keep the helper open even when you leave OpenParsec. The Windows
controller stays attached across stream restarts and Wi-Fi interruptions.
Held inputs release after a brief gap. Reconnecting reuses that same device.
Closing the helper or restarting the PC removes the device. Games without
hotplug support may then need a restart.

Ctrl+C exits. The helper retries when the Portal is unavailable and connects
when the DualSense page or a stream is in front. If the Portal IP changes,
run PortalDualSense.exe --address and enter the new IP shown on the Portal.
The helper remembers the new address once the Portal authenticates.
Passthrough is paired to this PC independently of Parsec's host selection.
Exit the helper or turn off Use in games before streaming another PC.

The helper relays the built-in controller's native USB input and game L2/R2
effects. Touch controls are suspended while linked. The Portal touchscreen,
speaker audio, HD haptics, lights and other outputs are not forwarded.
A missing helper falls back to normal Parsec gamepad input. When the PC
link drops, OpenParsec sends Off to both triggers. If the app is killed
abruptly and resistance remains, sleep and wake the Portal.

Troubleshooting

* Run PortalDualSense.exe --check from PowerShell or Command Prompt to
  verify the bundled library and local USB bus without a Portal or driver.
  The Windows USB driver is still required for games.

* If there is no controller, check that the driver installed successfully,
  that no other USB/IP server is listening on loopback TCP 3241, and that
  the Portal controller is available. Disable Wi-Fi client isolation on a
  trusted network or use a network that permits peer-to-peer connections.
  The helper connects to the Portal's Wi-Fi IPv4 address on TCP 48627.
  Do not expose this port on the Internet.
* A fresh Portal app installation has a new identity. Use PortalDualSense.exe
  --pair and Pair PC on the Portal. Forget PC removes the PC pin on the Portal.
  Keep %LOCALAPPDATA%\OpenParsecPortal private. It holds this PC's identity.
* The helper uses libVIIPER v1.0.1 under GPL-3.0 with a controller-only
  interface list. The original source archive and build-hid.ps1 in the
  package document the modification.
  https://github.com/DualSenseClient/VIIPER/tree/v1.0.1
  See LICENSE, licenses.txt and the included helper source. The --test-bus
  flag is a developer check that omits Windows driver attachment.
