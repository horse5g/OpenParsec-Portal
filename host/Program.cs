using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;

static class Program
{
    static readonly string Home = Path.Combine(Environment.GetFolderPath(
        Environment.SpecialFolder.LocalApplicationData), "OpenParsecPortal");
    static readonly CancellationTokenSource Exit = new();
    static readonly byte[] Beat = new byte[23];

    static X509Certificate2 Identity(string dir) {
        string path = Path.Combine(dir, "pc.pfx");
        if (!File.Exists(path)) {
            using var key = ECDsa.Create(ECCurve.NamedCurves.nistP256);
            var req = new CertificateRequest("CN=Portal DualSense PC", key, HashAlgorithmName.SHA256);
            using var cert = req.CreateSelfSigned(DateTimeOffset.UtcNow.AddDays(-1), DateTimeOffset.UtcNow.AddYears(10));
            File.WriteAllBytes(path, cert.Export(X509ContentType.Pkcs12));
        }
        return X509CertificateLoader.LoadPkcs12FromFile(path, null, X509KeyStorageFlags.UserKeySet);
    }

    static async Task Send(SslStream tls, VirtualPad pad, CancellationToken token) {
        var reader = pad.Feedback.Reader;
        var next = reader.WaitToReadAsync(token).AsTask();
        while (true) {
            if (await Task.WhenAny(next, Task.Delay(400, token)) == next) {
                if (!await next) break;
                while (reader.TryRead(out var message)) await tls.WriteAsync(message, token);
                next = reader.WaitToReadAsync(token).AsTask();
            } else await tls.WriteAsync(Beat, token);
        }
    }

    static async Task WatchInput(VirtualPad pad, CancellationToken token) {
        using var timer=new PeriodicTimer(TimeSpan.FromMilliseconds(80));
        while (await timer.WaitForNextTickAsync(token)) pad.ReleaseInput(onlyIfStale:true);
    }

    static async Task StreamPad(SslStream tls, VirtualPad pad, bool probe, CancellationToken token) {
        using var life = CancellationTokenSource.CreateLinkedTokenSource(token);
        await tls.WriteAsync(new byte[]{1}, token);
        pad.ClearFeedback();
        var watch = WatchInput(pad, life.Token);
        var effects = Send(tls, pad, life.Token);
        using var timeout = CancellationTokenSource.CreateLinkedTokenSource(life.Token);
        bool first = true;
        byte[] report = new byte[64];
        try {
            while (!effects.IsCompleted && !watch.IsCompleted) {
                timeout.CancelAfter(3000);
                await tls.ReadExactlyAsync(report, timeout.Token);
                pad.Report(report);
                if (first) {
                    Console.WriteLine(probe ? "Test bus ready. No Windows driver attached." :
                        "Receiving Portal input. Check Wireless Controller in joy.cpl.");
                    first = false;
                }
            }
            if (watch.IsCompleted) await watch;
            else await effects;
        } finally {
            life.Cancel();
            try { await Task.WhenAll(effects,watch); } catch (OperationCanceledException) {}
            finally { pad.ReleaseInput(); }
        }
    }

    static async Task Connect(IPAddress ip, X509Certificate2 pc, string? pin, string pinPath,
                              Action rememberAddress, VirtualPad? pad, bool probe, CancellationToken token) {
        using var socket = new TcpClient { NoDelay=true };
        using var handshake = CancellationTokenSource.CreateLinkedTokenSource(token);
        handshake.CancelAfter(5000);
        await socket.ConnectAsync(ip, 48627, handshake.Token);
        using var tls = new SslStream(socket.GetStream(), false, (_,cert,_,_) =>
            cert != null && (pin == null || pin == cert.GetCertHashString(HashAlgorithmName.SHA256)));
        await tls.AuthenticateAsClientAsync(new SslClientAuthenticationOptions {
            TargetHost = ip.ToString(),
            EnabledSslProtocols = SslProtocols.Tls12 | SslProtocols.Tls13,
            ClientCertificates = new X509CertificateCollection { pc },
            LocalCertificateSelectionCallback = (_,_,_,_,_) => pc,
            AllowTlsResume = false
        }, handshake.Token);
        byte[] hello = new byte[5];
        await tls.ReadExactlyAsync(hello, handshake.Token);
        if (!hello.AsSpan(0,4).SequenceEqual("OPD1"u8)) throw new InvalidDataException("Incorrect protocol");
        handshake.CancelAfter(Timeout.Infinite);
        if (hello[4] == 1) {
            byte[] portal = tls.RemoteCertificate!.GetRawCertData();
            string code = Convert.ToHexString(SHA256.HashData([..portal, ..pc.RawData]));
            Console.WriteLine($"Compare with Portal:  {code[..4]} {code[4..8]} {code[8..12]}");
            Console.Write("If identical, tap Codes match on Portal, then type YES here: ");
            if (!string.Equals(Console.ReadLine()?.Trim(), "YES", StringComparison.OrdinalIgnoreCase)) { Exit.Cancel(); return; }
            handshake.CancelAfter(60000);
            await tls.WriteAsync(new byte[]{1}, handshake.Token);
            await tls.ReadExactlyAsync(hello.AsMemory(0,1), handshake.Token);
            if (hello[0] != 1) throw new IOException("Pairing declined");
            File.WriteAllText(pinPath, Convert.ToHexString(SHA256.HashData(portal)));
            rememberAddress();
            Console.WriteLine("Paired. Keep this window open during play.");
            return;
        }
        if (pin == null || pad == null) throw new AuthenticationException("Tap Pair PC first.");
        rememberAddress();
        await StreamPad(tls, pad, probe, token);
    }

    static async Task<int> Main(string[] args) {
        Console.WriteLine("OpenParsec Portal  |  DualSense passthrough  |  HID only");
        try {
            if (args.Contains("--check")) {
                using var pad = new VirtualPad(false);
                await UsbCheck.Verify(pad);
                Console.WriteLine("OK. One HID interface, no USB audio. Input, idle, resume and trigger feedback passed.");
                Console.WriteLine("This test does not attach a Windows driver or connect to a Portal.");
                return 0;
            }
            return await Run(args);
        } catch (Exception e) when (e is DllNotFoundException or BadImageFormatException or EntryPointNotFoundException) {
            Console.Error.WriteLine("Windows could not load the bundled x64 controller library.");
            Console.Error.WriteLine("Check that Windows can write to your temporary folder and review Windows Security protection history.");
            Console.Error.WriteLine(e.Message);
        } catch (OperationCanceledException) when (args.Contains("--check")) {
            Console.Error.WriteLine("USB self-test timed out.");
        } catch (Exception e) when (e is IOException or UnauthorizedAccessException or CryptographicException or SocketException) {
            Console.Error.WriteLine(e.Message);
        }
        if (!Console.IsInputRedirected && !args.Contains("--check")) {
            Console.Error.WriteLine("Press Enter to close.");
            Console.ReadLine();
        }
        return 3;
    }

    static async Task<int> Run(string[] args) {
        bool probe = args.Contains("--test-bus");
        string dir = probe ? Path.Combine(AppContext.BaseDirectory, "test-pairing") : Home;
        Directory.CreateDirectory(dir);
        string pin = Path.Combine(dir, "portal.sha256"), address = Path.Combine(dir, "address.txt");
        if (!probe && OperatingSystem.IsWindows() && Microsoft.Win32.Registry.GetValue(
                @"HKEY_LOCAL_MACHINE\SYSTEM\CurrentControlSet\Services\usbip2_ude", "ImagePath", null) == null) {
            Console.WriteLine("Install usbip-win2 0.9.8.1 x64 first.");
            Console.WriteLine("https://github.com/vadimgrn/usbip-win2/releases/tag/v.0.9.8.1");
            if (!Console.IsInputRedirected) Console.ReadLine();
            return 2;
        }
        bool pair = args.Contains("--pair");
        string? savedPin = !pair && File.Exists(pin) ? File.ReadAllText(pin).Trim() : null;
        if (savedPin != null && (savedPin.Length != 64 || !savedPin.All(Uri.IsHexDigit) ||
                                !File.Exists(Path.Combine(dir, "pc.pfx")))) {
            Console.Error.WriteLine("Incomplete PC pairing. Restart with --pair and use Pair PC on the Portal.");
            return 1;
        }
        string? previous = File.Exists(address) ? File.ReadAllText(address).Trim() : null;
        if (!IPAddress.TryParse(previous, out var last) || !last.GetAddressBytes().AsSpan().IsPrivateV4())
            previous = null;
        string? input = args.FirstOrDefault(a => !a.StartsWith("--"));
        if (input == null && !args.Contains("--address") && previous != null && savedPin != null) {
            input = previous;
            Console.WriteLine($"Connecting to paired Portal at {input}. To change the IP, restart with --address.");
        }
        if (input == null) {
            Console.WriteLine("Open Settings > Controller > DualSense passthrough on the Portal.");
            Console.Write($"Portal Wi-Fi IP{(previous != null ? " ["+previous+"]" : "")}: ");
            input = Console.ReadLine()?.Trim();
        }
        if (!IPAddress.TryParse(string.IsNullOrEmpty(input) ? previous : input, out var ip)
            || !ip.GetAddressBytes().AsSpan().IsPrivateV4()) {
            Console.WriteLine("Enter a private IPv4 address."); return 1;
        }
        // Keep the working pairing and address until the new peer is confirmed.
        void RememberAddress() {
            if (previous == ip.ToString()) return;
            File.WriteAllText(address, ip.ToString());
            previous = ip.ToString();
        }
        using var pc = Identity(dir);
        Console.CancelKeyPress += (_,e) => { e.Cancel = true; Exit.Cancel(); };
        Console.WriteLine(savedPin != null ? "Waiting for Portal. Ctrl+C to exit." : "Tap Pair PC on the Portal.");
        string lastError = "";
        // USB lifetime belongs to the helper, not the TLS connection. Games
        // that enumerate devices at launch keep the same controller handle.
        VirtualPad? pad=null;
        try {
          while (!Exit.IsCancellationRequested) {
            if (savedPin!=null && pad==null) {
                pad=new VirtualPad(!probe);
                Console.WriteLine("Controller ready. Keep this window open for the entire game.");
            }
            try {
                await Connect(ip,pc,savedPin,pin,RememberAddress,pad,probe,Exit.Token);
                if (!Exit.IsCancellationRequested) savedPin = File.ReadAllText(pin).Trim();
                lastError = "";
            } catch (Exception e) when (e is IOException or SocketException or AuthenticationException or OperationCanceledException) {
                if (Exit.IsCancellationRequested) break;
                string status = e is SocketException ? "Waiting for Portal…" :
                    e is AuthenticationException ? "Check pairing. For a new Portal, restart with --pair." :
                    "Link closed. " + e.Message;
                if (lastError != status) Console.WriteLine(status);
                lastError = status;
            }
            await Task.Delay(900);
          }
        } finally { pad?.Dispose(); }
        return 0;
    }

    static bool IsPrivateV4(this Span<byte> b) => b.Length == 4 &&
        (b[0] == 10 || b[0] == 192 && b[1] == 168 || b[0] == 172 && b[1] >= 16 && b[1] <= 31);
}
