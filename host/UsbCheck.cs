using System.Net;
using System.Net.Sockets;
using static System.Buffers.Binary.BinaryPrimitives;

// Exercise the packaged DLL as a local USB/IP client, without attaching a
// Windows driver or connecting to a real Portal. No real effects are sent.
static class UsbCheck
{
    static void Require(bool ok, string step) {
        if (!ok) throw new IOException("USB self-test failed: " + step);
    }

    public static void VerifyLifetime(VirtualPad pad) {
        pad.BeginSession();
        pad.LinkLost(10);
        pad.Expire(30009);
        Require(pad.Status[4]==1,"brief gap must not unplug");
        pad.BeginSession();
        pad.Expire(40000);
        Require(pad.Status[4]==1,"reconnected session cancels expiry");
        pad.LinkLost(41000);
        pad.Expire(71000);
        Require(pad.Status[4]==2,"abandoned session expires");
        pad.BeginSession();
        Require(pad.Status[4]==1,"new session attaches");
        byte[] control=new byte[64];
        "PAD"u8.CopyTo(control.AsSpan(1));
        control[4]=2;
        pad.Control(control);
        pad.LinkLost(72000);
        pad.BeginSession();
        Require(pad.Status[4]==2,"manual detach survives reconnect");
        control[4]=1;
        pad.Control(control);
        Require(pad.Status[4]==1,"explicit reattach");
    }

    public static async Task VerifyAttachment(VirtualPad pad) {
        using var timer=new CancellationTokenSource(TimeSpan.FromSeconds(15));
        byte[] control=new byte[64];
        "PAD"u8.CopyTo(control.AsSpan(1));
        Require(!pad.Control(new byte[64]),"ignore non-control traffic");
        bool delayed=false;
        foreach (byte state in new byte[]{2,1,2,1}) {
            if (state==1 && !delayed) {
                await Task.Delay(5500,timer.Token);
                delayed=true;
            }
            control[4]=state;
            Require(pad.Control(control),"manual control");
            Require(pad.Status.Length==23 && pad.Status[4]==state,"status");
            var ack=await pad.Feedback.Reader.ReadAsync(timer.Token);
            Require(ack.SequenceEqual(pad.Status),"control response");
            using var list=new TcpClient();
            await list.ConnectAsync(IPAddress.Loopback,3241,timer.Token);
            var s=list.GetStream();
            await s.WriteAsync(Convert.FromHexString("0111800500000000"),timer.Token);
            byte[] header=new byte[12];
            await s.ReadExactlyAsync(header,timer.Token);
            Require(ReadUInt32BigEndian(header.AsSpan(8))==(state==1?1u:0u),"manual USB device count");
        }
        await Verify(pad);
    }

    public static async Task Verify(VirtualPad pad) {
        using var timer = new CancellationTokenSource(TimeSpan.FromSeconds(6));
        var token = timer.Token;
        byte[] device = new byte[312];
        using (var list = new TcpClient()) {
            await list.ConnectAsync(IPAddress.Loopback, 3241, token);
            var s = list.GetStream();
            await s.WriteAsync(Convert.FromHexString("0111800500000000"), token);
            byte[] header = new byte[12];
            await s.ReadExactlyAsync(header, token);
            Require(ReadUInt32BigEndian(header.AsSpan(8)) == 1, "device count");
            await s.ReadExactlyAsync(device, token);
            Require(device[311] == 1, "unexpected USB interfaces");
            byte[] iface = new byte[4];
            await s.ReadExactlyAsync(iface, token);
            Require(iface[0] == 3, "expected HID interface");
        }
        using var client = new TcpClient { NoDelay=true };
        await client.ConnectAsync(IPAddress.Loopback, 3241, token);
        var stream = client.GetStream();
        await stream.WriteAsync(Convert.FromHexString("0111800300000000"), token);
        await stream.WriteAsync(device.AsMemory(256,32), token);
        byte[] imported = new byte[320];
        await stream.ReadExactlyAsync(imported, token);
        Require(ReadUInt32BigEndian(imported.AsSpan(4)) == 0, "import");
        uint id = ReadUInt32BigEndian(device.AsSpan(288)) << 16 | ReadUInt32BigEndian(device.AsSpan(292));
        uint seq = 0;
        async Task<byte[]> Transfer(uint ep, int length, byte[]? payload, string? setup=null) {
            byte[] h = new byte[48];
            WriteUInt32BigEndian(h,1);
            WriteUInt32BigEndian(h.AsSpan(4),++seq);
            WriteUInt32BigEndian(h.AsSpan(8),id);
            WriteUInt32BigEndian(h.AsSpan(12),payload==null ? 1u : 0u);
            WriteUInt32BigEndian(h.AsSpan(16),ep);
            WriteInt32BigEndian(h.AsSpan(24),length);
            if (setup!=null) Convert.FromHexString(setup).CopyTo(h,40);
            await stream.WriteAsync(h,token);
            if (payload!=null) await stream.WriteAsync(payload,token);
            await stream.ReadExactlyAsync(h,token);
            Require(ReadUInt32BigEndian(h)==3 && ReadUInt32BigEndian(h.AsSpan(4))==seq
                && ReadInt32BigEndian(h.AsSpan(20))==0, "transfer " + seq);
            if (payload!=null) return [];
            int count=ReadInt32BigEndian(h.AsSpan(24));
            Require(count>=0 && count<=length, "transfer length");
            byte[] data=new byte[count];
            await stream.ReadExactlyAsync(data,token);
            return data;
        }
        byte[] config=await Transfer(0,255,null,"800600020000FF00");
        Require(config.Length>=18 && config[4]==1 && config[10]==4 && config[11]==0
            && config[13]==2 && config[14]==3, "HID-only configuration");
        await Transfer(0,0,[],"0009010000000000");
        byte[] input=new byte[64];
        input[0]=1;
        input[8]=0x28;
        pad.Report(input);
        byte[] read=await Transfer(4,64,null);
        Require(read.SequenceEqual(input),"controller report");
        await Task.Delay(350,token);
        pad.ReleaseInput(onlyIfStale:true);
        read=await Transfer(4,64,null);
        Require(read[8]==8 && read[1]==128 && read[4]==128 && read[5]==0 && read[6]==0,"idle on stalled connection");
        // Repeat a session handoff on the same simulated USB connection.
        for (int i=0;i<5;i++) {
            pad.Report(input);
            Require((await Transfer(4,64,null)).SequenceEqual(input),"resume");
            pad.ReleaseInput();
            Require((await Transfer(4,64,null))[8]==8,"release on disconnect");
        }
        byte[] output=new byte[48];
        output[0]=2;
        output[1]=12;
        output[11]=output[22]=5;
        await Transfer(3,48,output);
        byte[] feedback=await pad.Feedback.Reader.ReadAsync(token);
        Require(feedback[0]==12 && feedback[1]==5 && feedback[12]==5,"trigger release");
    }
}
