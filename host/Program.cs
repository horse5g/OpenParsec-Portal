global using System;
global using System.IO;
global using System.Linq;
global using System.Collections.Generic;
global using System.Threading;
global using System.Threading.Tasks;
using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;

static class Program
{
    internal static readonly string Home = Path.Combine(Environment.GetFolderPath(
        Environment.SpecialFolder.LocalApplicationData), "OpenParsecPortal");
    static readonly CancellationTokenSource Exit = new();

    internal static X509Certificate2 Identity(string dir) {
        string path = Path.Combine(dir, "pc.pfx");
        if (!File.Exists(path)) {
            using var key = ECDsa.Create(ECCurve.NamedCurves.nistP256);
            var req = new CertificateRequest("CN=Portal DualSense PC", key, HashAlgorithmName.SHA256);
            using var cert = req.CreateSelfSigned(DateTimeOffset.UtcNow.AddDays(-1), DateTimeOffset.UtcNow.AddYears(10));
            File.WriteAllBytes(path+".new", cert.Export(X509ContentType.Pkcs12));
            File.Move(path+".new",path);
        }
        return X509CertificateLoader.LoadPkcs12FromFile(path, null, X509KeyStorageFlags.UserKeySet);
    }

    static async Task Send(SslStream tls, VirtualPad pad, CancellationToken token,SessionTools.Link? tools) {
        var reader = pad.Feedback.Reader;
        var next = reader.WaitToReadAsync(token).AsTask();
        long lastBatch=0;
        while (true) {
            if(tools!=null && Environment.TickCount64-lastBatch>=300) {
                lastBatch=Environment.TickCount64;
                for(int i=0;i<64 && !reader.TryPeek(out _);i++) {
                    var chunk=tools.Next();
                    if(chunk==null)break;
                    await tls.WriteAsync(chunk,token);
                }
            }
            if (await Task.WhenAny(next, Task.Delay(400, token)) == next) {
                if (!await next) break;
                while (reader.TryRead(out var message)) await tls.WriteAsync(message, token);
                next = reader.WaitToReadAsync(token).AsTask();
            } else await tls.WriteAsync(pad.Status, token);
        }
    }

    static async Task WatchInput(VirtualPad pad, CancellationToken token) {
        using var timer=new PeriodicTimer(TimeSpan.FromMilliseconds(80));
        while (await timer.WaitForNextTickAsync(token)) pad.ReleaseInput(onlyIfStale:true);
    }

    static async Task StreamPad(SslStream tls, VirtualPad pad, bool probe, CancellationToken token, Action<bool> attachment,SessionTools.Link? tools) {
        using var life = CancellationTokenSource.CreateLinkedTokenSource(token);
        await tls.WriteAsync(new byte[]{1}, token);
        pad.ClearFeedback();
        await tls.WriteAsync(pad.Status, token);
        var watch = WatchInput(pad, life.Token);
        var effects = Task.Run(()=>Send(tls,pad,life.Token,tools));
        using var timeout = CancellationTokenSource.CreateLinkedTokenSource(life.Token);
        bool first = true;
        byte[] report = new byte[64];
        try {
            while (!effects.IsCompleted && !watch.IsCompleted) {
                timeout.CancelAfter(3000);
                await tls.ReadExactlyAsync(report, timeout.Token);
                if(report[0]==0 && report.AsSpan(1,3).SequenceEqual("OPX"u8)) {
                    tools?.Request(report,life.Token);
                    continue;
                }
                if (pad.Control(report)) { attachment(report[4]==1); continue; }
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

    internal static async Task Connect(IPAddress ip, X509Certificate2 pc, string? pin, string pinPath,
                              Action rememberAddress, bool probe, CancellationToken token, LinkEvents events) {
        using var socket = new TcpClient { NoDelay=true };
        using var handshake = CancellationTokenSource.CreateLinkedTokenSource(token);
        handshake.CancelAfter(5000);
        await socket.ConnectAsync(ip, 48627, handshake.Token);
        using var tls = new SslStream(socket.GetStream(), false, (_,cert,_,_) =>
            cert != null && (pin == null || pin == cert.GetCertHashString(HashAlgorithmName.SHA256)));
        await tls.AuthenticateAsClientAsync(new SslClientAuthenticationOptions {
            TargetHost = ip.ToString(),
            ApplicationProtocols=[new SslApplicationProtocol("openparsec-library-1")],
            EnabledSslProtocols = SslProtocols.Tls12 | SslProtocols.Tls13,
            ClientCertificates = new X509CertificateCollection { pc },
            LocalCertificateSelectionCallback = (_,_,_,_,_) => pc,
            AllowTlsResume = false
        }, handshake.Token);
        if(tls.NegotiatedApplicationProtocol==new SslApplicationProtocol("openparsec-library-1")) {
            if(pin==null)throw new AuthenticationException("Pair the Portal first.");
            handshake.CancelAfter(15000);
            rememberAddress();
            await events.Tools.Library(tls,handshake.Token);
            return;
        }
        byte[] hello = new byte[5];
        await tls.ReadExactlyAsync(hello, handshake.Token);
        if (!hello.AsSpan(0,4).SequenceEqual("OPD1"u8)) throw new InvalidDataException("Incorrect protocol");
        handshake.CancelAfter(Timeout.Infinite);
        if (hello[4] > 2) throw new InvalidDataException("Unsupported session");
        if (hello[4] == 1) {
            if (pin != null) throw new AuthenticationException("Choose Pair again on this PC first.");
            byte[] portal = tls.RemoteCertificate!.GetRawCertData();
            string code = Convert.ToHexString(SHA256.HashData([..portal, ..pc.RawData]));
            string match = $"{code[..4]} {code[4..8]} {code[8..12]}";
            handshake.CancelAfter(60000);
            if (!await events.Approve(match, handshake.Token)) return;
            handshake.CancelAfter(60000);
            await tls.WriteAsync(new byte[]{1}, handshake.Token);
            await tls.ReadExactlyAsync(hello.AsMemory(0,1), handshake.Token);
            if (hello[0] != 1) throw new IOException("Pairing declined");
            Save(pinPath, Convert.ToHexString(SHA256.HashData(portal)));
            rememberAddress();
            Console.WriteLine("Paired. Keep this window open during play.");
            return;
        }
        if (pin == null) throw new AuthenticationException("Use Pair PC on the Portal to change pairing.");
        var pad=events.Device();
        rememberAddress();
        pad.Expire(Environment.TickCount64);
        pad.BeginSession();
        try {
            events.Connected(hello[4] == 2, pad.Status[4]==1);
            await StreamPad(tls, pad, probe, token,attached=>events.Connected(hello[4]==2,attached),
                hello[4]==2 ? new SessionTools.Link(events.Tools,((IPEndPoint)socket.Client.LocalEndPoint!).Address.MapToIPv4(),probe) : null);
        }
        finally { pad.LinkLost(Environment.TickCount64); }
    }

    internal static void Save(string path, string data) {
        File.WriteAllText(path+".new",data);
        File.Move(path+".new",path,true);
    }

    [System.Runtime.InteropServices.DllImport("kernel32.dll")]
    static extern bool AttachConsole(uint process);
    [STAThread]
    static int Main(string[] args) {
        if(args.Contains("--check-devices")) {
            AttachConsole(uint.MaxValue);
            try {
                Displays.CheckLayout();
                PlaybackDevices.CheckPolicy();
                Console.WriteLine("Active layout validation and audio policy interface checks passed.");
                Console.WriteLine($"Display options: {Displays.Choices().Length}. Playback devices: {PlaybackDevices.Choices().Length-1}. Default roles: {PlaybackDevices.Defaults().Length}.");
                return 0;
            } catch(Exception e){Console.WriteLine(e.ToString());return 1;}
        }
        if (args.Contains("--check-discovery")) {
            AttachConsole(uint.MaxValue);
            Console.WriteLine($"Private interfaces: {Discovery.PrivateAdapters().Count}");
            var found=Discovery.Find(true,CancellationToken.None).GetAwaiter().GetResult();
            Console.WriteLine($"Pairing replies: {found.Length}");
            return found.Length>0?0:2;
        }
        if (args.Contains("--check") || args.Contains("--test-bus") || args.Contains("--console")) {
            AttachConsole(uint.MaxValue);
            return Command(args).GetAwaiter().GetResult();
        }
        return CompanionWindow.Start(args);
    }

    static async Task<int> Command(string[] args) {
        Console.WriteLine("OpenParsec Portal  |  DualSense passthrough  |  HID only  |  Manual disconnect  |  Session persistence");
        try {
            if (args.Contains("--check")) {
                using var pad = new VirtualPad(false);
                await CompanionCheck.Run();
                await UsbCheck.Verify(pad);
                await UsbCheck.VerifyAttachment(pad);
                UsbCheck.VerifyLifetime(pad);
                Console.WriteLine("OK. One HID interface, no USB audio. Input, idle, resume, session expiry, manual reconnect and trigger feedback passed.");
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
        bool probe=args.Contains("--test-bus");
        string dir=probe?Path.Combine(AppContext.BaseDirectory,"test-pairing"):Home;
        Directory.CreateDirectory(dir);
        var raw=args.FirstOrDefault(a=>!a.StartsWith("--"));
        if(args.Contains("--address")) {
            Console.Write("Portal Wi-Fi IP: ");
            raw=Console.ReadLine()?.Trim();
        }
        var manual=Discovery.Address(raw);
        if(!string.IsNullOrEmpty(raw) && manual==null) throw new IOException("Enter a private IPv4 address.");
        Console.CancelKeyPress+=(_,e)=>{e.Cancel=true;Exit.Cancel();};
        var companion=new Companion(state=>Console.WriteLine($"{state.Title} · {state.Detail}"),async(code,token)=>{
            Console.WriteLine($"Compare with Portal: {code}");
            Console.WriteLine("Type YES to pair, then verify the code on the Portal.");
            if(await Console.In.ReadLineAsync(token)=="YES") return true;
            Exit.Cancel();
            return false;
        },probe);
        if(probe && args.Contains("--test-tools"))companion.Tools.Update(true,[new("Fixture","1","Controller fixture",
            args.Contains("--test-cover")?Path.Combine(AppContext.BaseDirectory,"cover.png"):null,
            args.Contains("--test-cover")?Path.Combine(AppContext.BaseDirectory,"hero.jpg"):null)],true);
        await companion.Run(args.Contains("--pair"),manual,Exit.Token);
        return Exit.IsCancellationRequested?0:2;
    }

    internal static bool IsPrivateV4(this Span<byte> b) => b.Length == 4 &&
        (b[0] == 10 || b[0] == 192 && b[1] == 168 || b[0] == 172 && b[1] >= 16 && b[1] <= 31);
}
