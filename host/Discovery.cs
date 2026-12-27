using System.Net;
using System.Runtime.InteropServices;
using System.Net.Sockets;
using System.Net.NetworkInformation;
using System.Security.Cryptography;

// One small broadcast per private interface. No port forwarding, subnet scans,
// hostnames, keys or account data. A reply is only a hint for a pinned TLS connection.
static class Discovery
{
    const int Port = 48628;
    public static IPAddress? Address(string? value) =>
        IPAddress.TryParse(value,out var ip) && ip.GetAddressBytes().AsSpan().IsPrivateV4() ? ip : null;

    internal static IPAddress? Broadcast(IPAddress local, IPAddress mask) {
        var a=local.GetAddressBytes();
        var m=mask.GetAddressBytes();
        if (!a.AsSpan().IsPrivateV4() || m.Length!=4 || m[3]>=254) return null;
        for(int i=0;i<4;i++) a[i]|=(byte)~m[i];
        return a.AsSpan().IsPrivateV4()?new IPAddress(a):null;
    }

    internal static bool Valid(byte[] query, byte[] answer, IPAddress sender, IPAddress local, IPAddress mask) {
        if (query.Length!=20 || answer.Length!=20 || !answer.AsSpan(0,4).SequenceEqual("OPR1"u8)
            || !answer.AsSpan(4).SequenceEqual(query.AsSpan(4)) || sender.Equals(local)) return false;
        var destination=Broadcast(local,mask);
        return destination!=null && destination.Equals(Broadcast(sender,mask)) && !destination.Equals(sender);
    }

    // Network List Manager. Unknown and public networks stay manual-only.
    // GetAdapterId returns a GUID that cannot be marshalled through IDispatch.Invoke.
    [ComImport, Guid("DCB00005-570F-4A9B-8D69-199FDBA5723B"), InterfaceType(ComInterfaceType.InterfaceIsDual)]
    interface INetworkConnection {
        void GetNetwork(out IntPtr network);
        void GetInternet(out short connected);
        void GetConnected(out short connected);
        void GetConnectivity(out int connectivity);
        void GetConnectionId(out Guid id);
        void GetAdapterId(out Guid id);
    }
    internal static HashSet<Guid> PrivateAdapters() {
        var ids=new HashSet<Guid>();
        try {
            dynamic manager=Activator.CreateInstance(Type.GetTypeFromCLSID(new Guid("DCB00C01-570F-4A9B-8D69-199FDBA5723B"))!)!;
            foreach(dynamic network in manager.GetNetworks(1)) {
                if ((int)network.GetCategory() is not (1 or 2)) continue; // Private or domain authenticated
                foreach(object connection in network.GetNetworkConnections()) {
                    ((INetworkConnection)connection).GetAdapterId(out var id);
                    ids.Add(id);
                }
            }
        } catch (Exception) { ids.Clear(); }
        return ids;
    }

    public static async Task<IPAddress[]> Find(bool pairing,CancellationToken token) {
        var adapters=PrivateAdapters();
        var probes=new List<Task<IPAddress?>>();
        foreach(var n in NetworkInterface.GetAllNetworkInterfaces()) {
            if(n.OperationalStatus!=OperationalStatus.Up || !Guid.TryParse(n.Id,out var id) || !adapters.Contains(id)
               || n.NetworkInterfaceType is not (NetworkInterfaceType.Ethernet or NetworkInterfaceType.Wireless80211)) continue;
            foreach(var u in n.GetIPProperties().UnicastAddresses) {
                if(u.Address.AddressFamily!=AddressFamily.InterNetwork) continue;
                var b=Broadcast(u.Address,u.IPv4Mask);
                if(b!=null) probes.Add(Probe(u.Address,u.IPv4Mask,b,pairing,token));
            }
        }
        return (await Task.WhenAll(probes)).OfType<IPAddress>().Distinct().ToArray();
    }

    static async Task<IPAddress?> Probe(IPAddress local, IPAddress mask, IPAddress broadcast,
                                        bool pairing,CancellationToken token) {
        using var deadline=CancellationTokenSource.CreateLinkedTokenSource(token);
        deadline.CancelAfter(750);
        try {
            using var client=new UdpClient(new IPEndPoint(local,0)) { EnableBroadcast=true };
            var query=RandomNumberGenerator.GetBytes(20);
            (pairing?"OPP1"u8:"OPQ1"u8).CopyTo(query);
            await client.SendAsync(query,new IPEndPoint(broadcast,Port),deadline.Token);
            while(!deadline.IsCancellationRequested) {
                var packet=await client.ReceiveAsync(deadline.Token);
                if(packet.RemoteEndPoint.Port==Port && Valid(query,packet.Buffer,packet.RemoteEndPoint.Address,local,mask))
                    return packet.RemoteEndPoint.Address;
            }
        } catch (Exception e) when(e is SocketException or OperationCanceledException) { }
        return null;
    }
}
