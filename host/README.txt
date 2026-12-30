OpenParsec Companion  |  PortalDualSense.exe  |  Windows 10/11 x64

Choose one build

PortalDualSense.exe includes the runtime. PortalDualSense-Lite.exe uses
the installed x64 .NET Desktop Runtime. Check dotnet --list-runtimes
for Microsoft.WindowsDesktop.App 10.x or 11.x in Program Files. The
base .NET runtime alone is insufficient. If unsure, use the standalone
EXE. Both include the same HID library and require the same driver.

Already paired?

Exit the previous helper and open this EXE under the same Windows account.
Start a stream from the paired Portal. The existing address and device
identities are reused. If you switch EXEs and use Start in the tray,
toggle that setting off and on again to update the sign-in path.
No additional audio devices are created.

The standalone EXE contains an uncompressed .NET desktop runtime to
reduce launch time. The ZIP is smaller for transfer. A paired sign-in
launch starts the controller service and tray first. The settings window
loads when you open it. Pairing a new device still requires the window.

First connection

1. Install usbip-win2 on the gaming PC if needed. The tested installer is
   USBip-0.9.8.1-x64.exe from the official release.
   https://github.com/vadimgrn/usbip-win2/releases/tag/v.0.9.8.1
   Keep the Parsec driver installed for standard gamepad mode.
2. Open PortalDualSense.exe and leave its window visible. Connect the
   Portal and PC to the same trusted LAN. The PC can use Ethernet.
3. In OpenParsec Portal .29 or later, start a stream to this PC with
   Built-in controller on. Discovery runs for the first two minutes of
   a new unpaired session when controller access is available.
4. Click Pair Portal on Windows. Compare all three code groups with the
   banner on the Portal. Tap Codes match only if they are identical.
   Cancel unexpected requests. The next connection uses the saved pairing.
5. Check for Wireless Controller in joy.cpl before launching your game.

Window and tray

Select System, Light or Dark. Close or minimize to keep the helper running.
Click the tray controller to reopen it, or right-click and choose Exit.
Launch the EXE again if the icon is hidden. The first tray notice depends
on Windows notification settings. Start in the tray when I sign in is
optional and uses the current Windows account. If moving the EXE, toggle
this setting off and back on at its new location.

Optional stream profile (.32)

Enable companion features is off by default. Disabling it leaves the
controller running, stops sharing games and restores the desktop. Choices
are remembered. Power requests expire on disconnect, disable or exit.
The controller test page never starts a profile.

Open Display, audio and games. Display and playback choices apply when
the next authenticated stream connects. You can keep the current layout,
extend, duplicate, choose a projection preset or select one active monitor.
The 1080p / 60 Hz setting targets the primary display. The HDR option uses
Windows display controls on compatible monitors. No EDID override, driver
installation or persistent resolution change is requested. Test a new
display plan before the stream. Confirm within 18 seconds to save it.
The preview reverts automatically even when confirmed.

Playback changes the Windows console and multimedia default output.
No volume or communications setting is requested. Apps that pin a
device may need their own output setting. Windows audio switching uses
the undocumented PolicyConfig interface and may fail on some PCs.

The helper saves a local backup before desktop changes. Disconnect,
disable companion features, exit or use Restore desktop in the tray.
If the helper crashes, reopen it to retry restoration. If a display or
endpoint is unavailable, reconnect it and retry Restore desktop now.
Monitor changes can interrupt video as the host reconfigures capture.

Wake-on-LAN

Enable wake support on your gaming PC and network adapter separately.
Check Share this network adapter for Wake-on-LAN, then stream once on
your home LAN. The Portal stores the adapter address for the paired
computer. Select the offline PC and choose Wake PC to send a local
wake packet. Network and hardware support determines whether it wakes.
No router forwarding is required. The helper does not change firmware
or adapter settings. Disabling sharing clears the saved address on the
next live sync. Use Computer details > Forget wake address to clear it
while offline. A future stream can share it again if still enabled.

Game library

Choose Game library > Discover games to read Steam, Epic and GOG
installation records. Add .exe lets you pick a local game manually.
Check Share selected games and choose up to 64 trusted titles. Leave
Include Steam Big Picture on for a pinned Steam shortcut when Steam is
installed. Steam covers and wide library artwork load from the local
cache. Choose Cover for a portrait tile or Backdrop for the full-screen
image. Reset either one to return to automatic artwork. Choose local
images up to 16 MB. Save and keep the helper running.

On OpenParsec Portal .34, highlight this PC and choose Browse games or
press R1 for Games. The library links automatically. For manual pairings,
Companion shares this PC's name with the paired Portal when sharing is
enabled. If the name has no unique match, select Link library on the
correct PC. Square refreshes the list.
The Desktop shortcut opens a regular stream. Big Picture opens Steam's
controller interface. Tap a game or press Cross to connect and launch.
Recent launches appear first after the pinned shortcuts. Other games
are sorted by title. The PC name returns you to computer selection.

The launcher exchanges game IDs, titles, sources and missing artwork
in a read-only session on the same authenticated link. Browsing cannot
attach the controller, launch a title, or change the desktop. After Parsec
connects, the Portal finds the selected ID in the live list and requests
its slot for that specific revision. Windows checks the approval again.
Recent ordering tracks launch acknowledgements. The actual game may
still require login, updates or additional input.

If Steam is updating the selected game, Companion checks its status for up
to 15 minutes during the session. If Steam finishes without launching it,
Companion tries once more. Resolve stuck downloads or prompts in Steam.

Discovery runs only when clicked. No disk crawler, background library scan,
persistent file watcher, online metadata service or additional listener is used.
Launch paths stay in preferences.json on this PC. Keep your pairing
directory private. Only share with a Portal you trust.

Connection and manual fallback

Automatic discovery uses a short UDP query on port 48628 and a nonce
reply on local IPv4 subnets marked Private or Domain authenticated.
It never establishes trust. Only an approved TLS pairing allows input.
If discovery fails, open Connection and enter the Portal IP manually.
Leave it blank for discovery. The helper remembers authenticated addresses.
The Portal shows its IP under Settings > Controller > DualSense passthrough.

For an older app or for setup without a stream, select Pair PC on that
page. To replace a saved pairing, also use Connection > Pair again on the
PC. The old pairing stays in place until a replacement is approved.
The manual pairing page sends live input after approval and closes the
test when you leave it. To stop in-stream pairing offers before pairing,
turn off Offer pairing when a stream starts in DualSense passthrough.

New in-stream pairings are tied to the selected Parsec computer. Older
and manual pairings work independently of host selection. Turn off Use
in games before streaming another PC with an older or manual pairing.

Playing

Leave Built-in controller and Use in games on. Connect to THIS PC in the
OpenParsec Portal app. Wait for DualSense connected before launching the
game. For games with native DualSense support, disable Steam Input for that
game if it is converting the pad to XInput. Enable adaptive triggers in the
game. Some games only detect controllers on startup. The controller stays
attached with neutral inputs while the shade, KBM or settings are active.

In the Portal session menu, Swap to KBM maps the built-in controls to
keyboard and mouse while keeping the Windows controller idle. Disconnect
gamepad explicitly removes it. Reconnect gamepad restores it without
leaving the stream. Switching back to gamepad mode also restores it.
Older helpers can pause input but keep the virtual device attached.

The helper waits for an authenticated Portal session before attaching
the controller. Check joy.cpl before starting games without hotplug support.
Opening menus and temporary physical controller loss leave the USB device
attached. A broken link releases held buttons and gives the Portal 30 seconds
to reconnect before removal on the next retry. Ending the session normally,
stopping the app normally, choosing Disconnect gamepad or exiting the helper
removes the device. If the app crashes, the same reconnect timeout applies.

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
* A fresh Portal app installation has a new identity. Use Connection >
  Pair again and Pair PC on the Portal. Forget PC removes the PC pin on the Portal.
  Keep %LOCALAPPDATA%\OpenParsecPortal private. It holds this PC's identity.
* The helper uses libVIIPER v1.0.1 under GPL-3.0 with a controller-only
  interface list. The original source archive and build-hid.ps1 in the
  package document the modification.
  https://github.com/DualSenseClient/VIIPER/tree/v1.0.1
  See LICENSE, licenses.txt and the included helper source. The --test-bus
  flag is a developer check with a separate identity and no driver.
  --console runs the text interface. Use --ui-check to test WPF offscreen.
