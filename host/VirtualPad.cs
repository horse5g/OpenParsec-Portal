using System.Runtime.InteropServices;
using System.Threading.Channels;

// ABI from libVIIPER v1.0.1, Windows x64. Keep the USB/IP endpoint loopback-only.
sealed class VirtualPad : IDisposable
{
    const string Lib = "libVIIPER.dll";
    [StructLayout(LayoutKind.Sequential)]
    struct Config {
        [MarshalAs(UnmanagedType.LPStr)] public string Address;
        public ulong Timeout, ConnectTimeout;
        public uint Flush;
    }

    delegate void Output(nuint handle, IntPtr data);
    delegate void Log(int level, IntPtr message);
    [DllImport(Lib)] static extern byte NewUSBServer(ref Config config, out nuint server, Log log);
    [DllImport(Lib)] static extern byte CloseUSBServer(nuint server);
    [DllImport(Lib)] static extern byte CreateUSBBus(nuint server, out uint bus);
    [DllImport(Lib)] static extern byte RemoveUSBBus(nuint server, uint bus);
    [DllImport(Lib)] static extern byte CreateDualSenseDevice(nuint server, out nuint device,
        uint bus, byte attach, ushort vid, ushort pid, IntPtr meta);
    [DllImport(Lib)] static extern byte RemoveDualSenseDevice(nuint device);
    [DllImport(Lib)] static extern byte SetDualSenseOutputCallback(nuint device, Output? cb);
    [DllImport(Lib)] static extern byte SetDualSenseRawInputReport(nuint device, byte[] data, nuint length);

    static readonly Log logger = (level, msg) => {
        if (level >= 4) Console.WriteLine(Marshal.PtrToStringUTF8(msg));
    };
    static readonly Output output = OnOutput;
    static volatile VirtualPad? current;
    nuint server, device;
    uint bus;
    readonly bool attachDriver;
    // Zero-ID frames are heartbeats for older clients. The PAD marker
    // advertises manual USB attachment control on the paired stream.
    public byte[] Status {
        get {
            byte[] frame=new byte[23];
            "PAD"u8.CopyTo(frame.AsSpan(1));
            frame[4]=device==0?(byte)2:(byte)1;
            return frame;
        }
    }
    // If a game floods the link with effects, keep the newest state for
    // both sides instead of disconnecting the entire USB controller.
    public readonly Channel<byte[]> Feedback = Channel.CreateBounded<byte[]>(
        new BoundedChannelOptions(8) { FullMode=BoundedChannelFullMode.DropOldest });
    readonly byte[] triggers = new byte[23];
    readonly object inputLock = new();
    long? lastInput;

    static void Check(byte result, string what) {
        if (result != 1) throw new IOException("Failed to " + what + ". Check usbip-win2 and port 3241.");
    }

    public VirtualPad(bool attach, bool initiallyAttached=true) {
        attachDriver=attach;
        var config = new Config { Address="127.0.0.1:3241", Timeout=30000, ConnectTimeout=5000, Flush=1 };
        try {
            Check(NewUSBServer(ref config, out server, logger), "open the local USB server");
            if (initiallyAttached) SetAttached(true);
        } catch { Dispose(); throw; }
    }

    void SetAttached(bool enabled) {
        lock (inputLock) {
            if (enabled==(device!=0)) return;
            if (enabled) {
                // VIIPER expires empty buses after five seconds. Allocate
                // a fresh bus even on a reconnect much later in the game.
                bus=0;
                Check(CreateUSBBus(server,out bus),"create the bus");
                try {
                    Check(CreateDualSenseDevice(server, out device, bus, (byte)(attachDriver ? 1 : 0), 0x054c, 0x0ce6,
                        IntPtr.Zero),"create DualSense");
                } catch {
                    RemoveUSBBus(server,bus);
                    bus=0;
                    throw;
                }
                current=this;
                Check(SetDualSenseOutputCallback(device,output),"listen for trigger effects");
                ReleaseInput();
            } else {
                ReleaseInput();
                Check(RemoveDualSenseDevice(device),"remove DualSense");
                current=null;
                device=0;
                RemoveUSBBus(server,bus);
                bus=0;
            }
            ClearFeedback();
        }
    }

    // Only authenticated streaming traffic owns a controller. A lost socket
    // gets a bounded reconnect window. Explicit PAD detach bypasses it.
    const int GraceMs=30000;
    long? lostAt;
    bool manuallyDetached;

    public void BeginSession() {
        lock(inputLock) {
            lostAt=null;
            if(!manuallyDetached) SetAttached(true);
        }
    }

    public void LinkLost(long now) {
        lock(inputLock) {
            if(device==0) return;
            lostAt=now;
            ReleaseInput();
        }
    }

    public void Expire(long now) {
        lock(inputLock) {
            if(lostAt==null || now-lostAt.Value<GraceMs) return;
            SetAttached(false);
            lostAt=null;
            Console.WriteLine("Portal session expired. Controller removed.");
        }
    }

    public bool Control(byte[] report) {
        if (report.Length!=64 || report[0]!=0 || !report.AsSpan(1,3).SequenceEqual("PAD"u8)) return false;
        if (report[4] is not (1 or 2) || report.AsSpan(5).ContainsAnyExcept((byte)0))
            throw new IOException("Invalid controller state");
        lock(inputLock) {
            SetAttached(report[4]==1);
            manuallyDetached=report[4]==2;
            lostAt=null;
        }
        Feedback.Writer.TryWrite(Status);
        Console.WriteLine(device==0 ? "Controller disconnected by Portal." : "Controller reconnected by Portal.");
        return true;
    }

    public void Report(byte[] data) {
        if (data.Length != 64 || data[0] != 1) throw new IOException("Unexpected Portal input");
        lock (inputLock) {
            if (device==0) return;
            Check(SetDualSenseRawInputReport(device, data, 64), "send controller input");
            lastInput=Environment.TickCount64;
        }
    }

    // Keep the USB handle alive across network sessions, but never leave
    // a held button or analog trigger active while the Portal is absent.
    public void ReleaseInput(bool onlyIfStale=false) {
        lock (inputLock) {
            if (device==0) return;
            if (onlyIfStale && (lastInput==null || Environment.TickCount64-lastInput.Value<250)) return;
            byte[] idle=new byte[64];
            idle[0]=1;
            idle[1]=idle[2]=idle[3]=idle[4]=128;
            idle[8]=8;
            idle[33]=idle[37]=128;
            Check(SetDualSenseRawInputReport(device,idle,64),"release controller input");
            lastInput=null;
        }
    }

    public void ClearFeedback() {
        lock (triggers) {
            Array.Clear(triggers);
            while (Feedback.Reader.TryRead(out _)) {}
        }
    }

    // DSOutputState begins with flags0; the two 11-byte effects are at 10 and 21.
    // Never block a native callback on the network or silently drop a release.
    static void OnOutput(nuint handle, IntPtr state) {
        var pad = current;
        if (pad == null || handle != pad.device || state == IntPtr.Zero) return;
        byte mask = (byte)(Marshal.ReadByte(state) & 12);
        if (mask == 0) return;
        lock (pad.triggers) {
            pad.triggers[0] |= mask;
            if ((mask & 4)!=0) Marshal.Copy(state + 10, pad.triggers, 1, 11);
            if ((mask & 8)!=0) Marshal.Copy(state + 21, pad.triggers, 12, 11);
            pad.Feedback.Writer.TryWrite((byte[])pad.triggers.Clone());
        }
    }

    public void Dispose() {
        current = null;
        Feedback.Writer.TryComplete();
        if (device != 0) {
            SetDualSenseOutputCallback(device, null);
            RemoveDualSenseDevice(device);
        }
        if (bus != 0) RemoveUSBBus(server, bus);
        if (server != 0) CloseUSBServer(server);
        server = device = bus = 0;
    }
}
