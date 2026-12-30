using System.Net;
using System.Net.NetworkInformation;
using System.Text.Json;
using System.Security.Cryptography;
using static System.Buffers.Binary.BinaryPrimitives;

// The controller link has one writer on each end. Metadata occupies zero-ID
// reports ignored by older clients. No new sockets, commands or paths from peers.
sealed class SessionTools {
    sealed record Grant(bool Wake,Game[] Games,bool Big=false);
    volatile Grant grant=new(false,[]);
    public void Update(bool wake, Game[] games,bool big=false)=>grant=new(wake,games.Take(64).ToArray(),big);
    public Task Library(Stream stream,CancellationToken token) {
        var snapshot=grant;
        return Artwork.Send(stream,snapshot.Games,snapshot.Big,()=>snapshot==grant,token);
    }
    public sealed class Link(SessionTools owner,IPAddress local,bool test=false) {
        Grant? current;
        int revision;
        byte[]? payload;
        int position;
        long nextLaunch;
        int launching;
        int status;

        static string? WakeAddress(IPAddress local) {
            if(!local.GetAddressBytes().AsSpan().IsPrivateV4())return null;
            foreach(var nic in NetworkInterface.GetAllNetworkInterfaces()) {
                if(nic.NetworkInterfaceType is not (NetworkInterfaceType.Ethernet or NetworkInterfaceType.Wireless80211)
                    || !nic.GetIPProperties().UnicastAddresses.Any(u=>u.Address.Equals(local)))continue;
                var bytes=nic.GetPhysicalAddress().GetAddressBytes();
                if(bytes.Length==6 && (bytes[0]&1)==0 && bytes.Any(b=>b!=0))return Convert.ToHexString(bytes);
            }
            return null;
        }

        public byte[]? Next() {
            if(current!=owner.grant) {
                var snapshot=owner.grant;
                int id=RandomNumberGenerator.GetInt32(1,int.MaxValue);
                string? mac=null;
                if(snapshot.Wake)try {mac=test?"020000000001":WakeAddress(local);} catch(Exception) {}
                var titles=snapshot.Games.Select(g=>g.DisplayTitle).ToArray();
                var keys=snapshot.Games.Select(g=>g.Key).ToArray();
                payload=JsonSerializer.SerializeToUtf8Bytes(new {id,mac,titles,keys,big=snapshot.Big});
                position=0;
                revision=id;
                Volatile.Write(ref current,snapshot);
            }
            if(payload==null) {
                byte result=(byte)Interlocked.Exchange(ref status,0);
                if(result==0)return null;
                var message=new byte[23];"OPX"u8.CopyTo(message.AsSpan(1));message[4]=result;
                return message;
            }
            byte[] frame=new byte[23];
            "OPX"u8.CopyTo(frame.AsSpan(1));
            if(position==0)frame[4]=1;
            int n=Math.Min(17,payload.Length-position);
            frame[5]=(byte)n;
            payload.AsSpan(position,n).CopyTo(frame.AsSpan(6));
            position+=n;
            if(position==payload.Length){frame[4]|=2;payload=null;}
            return frame;
        }

        internal Game? Resolve(byte[] input) {
            var snapshot=Volatile.Read(ref current);
            if(snapshot==null || snapshot!=owner.grant || input.Length!=64 || input[0]!=0 ||
                !input.AsSpan(1,3).SequenceEqual("OPX"u8) || ReadInt32BigEndian(input.AsSpan(4))!=revision ||
                input.AsSpan(9).ContainsAnyExcept((byte)0))return null;
            if(input[8]==64 && snapshot.Big)return Game.BigPicture;
            return input[8]<snapshot.Games.Length?snapshot.Games[input[8]]:null;
        }
        internal void Request(byte[] report,CancellationToken token) {
            var allowed=Volatile.Read(ref current);
            if(Environment.TickCount64<nextLaunch || Resolve(report) is not Game game ||
                    Interlocked.Exchange(ref launching,1)!=0)return;
            nextLaunch=Environment.TickCount64+3000;
            bool Active()=>!token.IsCancellationRequested && ReferenceEquals(allowed,owner.grant);
            void Report(byte value)=>Interlocked.Exchange(ref status,value);
            _=Task.Run(async()=>{
                try {
                    if(!Active())return;
                    if(!test && game.Source=="Steam" && game.Id!="bigpicture") {
                        Report(await SteamLaunch.Start(game,()=>Report(SteamLaunch.Waiting),Active,token));
                    } else {
                        if(!test)game.Launch();
                        else Console.WriteLine("Test game selection received.");
                        Report(SteamLaunch.Requested);
                    }
                } catch(OperationCanceledException) when(token.IsCancellationRequested) {}
                catch(Exception) {Report(SteamLaunch.Failed);}
                finally {Volatile.Write(ref launching,0);}
            });
        }
    }
}
