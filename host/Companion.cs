using System.Net;
using System.Net.Sockets;
using System.Net.NetworkInformation;
using System.Security.Authentication;
using System.Text.Json;
using Microsoft.Win32;

sealed class Options
{
    public string Theme {get;set;} = "System";
    public bool TrayHintShown {get;set;}
    public bool Extras {get;set;}
    public bool StayAwake {get;set;} = true;
    public DisplayPlan Display {get;set;}=new();
    public string Playback {get;set;}="";
    public bool Wake {get;set;}
    public bool Library {get;set;}
    public bool BigPicture {get;set;}=true;
    public Game[] Approved {get;set;}=[];
    public bool ScreenAwake {get;set;}
    static string FileName => Path.Combine(Program.Home,"preferences.json");
    internal static Options Load() {
        try { return JsonSerializer.Deserialize<Options>(File.ReadAllText(FileName)) ?? new(); }
        catch(Exception e) when(e is IOException or JsonException or UnauthorizedAccessException) { return new(); }
    }
    internal void Save() => Program.Save(FileName,JsonSerializer.Serialize(this));
    internal uint PowerFlags(bool streaming) =>
        0x80000000u | (streaming && Extras ? (StayAwake?1u:0u) | (ScreenAwake?2u:0u) : 0u);
}

record LinkEvents(Func<string,CancellationToken,Task<bool>> Approve, Func<VirtualPad> Device, Action<bool,bool> Connected,SessionTools Tools);
record LinkState(string Title, string Detail, bool Streaming=false, bool Live=false, bool Pending=false);

sealed class Companion
{
    readonly Action<LinkState> update;
    readonly Func<string,CancellationToken,Task<bool>> approve;
    internal readonly SessionTools Tools=new();
    readonly bool probe;
    readonly string dir, pin, address;
    internal bool Paired => File.Exists(pin);
    internal static bool Driver => Registry.GetValue(
        @"HKEY_LOCAL_MACHINE\SYSTEM\CurrentControlSet\Services\usbip2_ude","ImagePath",null)!=null;
    internal Companion(Action<LinkState> update,Func<string,CancellationToken,Task<bool>> approve,bool testBus=false) {
        probe=testBus;
        dir=probe?Path.Combine(AppContext.BaseDirectory,"test-pairing"):Program.Home;
        pin=Path.Combine(dir,"portal.sha256");
        address=Path.Combine(dir,"address.txt");
        this.update=update;
        this.approve=approve;
    }

    internal async Task Run(bool pairAgain, IPAddress? manual, CancellationToken token) {
        try { await Work(pairAgain,manual,token); }
        catch (OperationCanceledException) when(token.IsCancellationRequested) { }
        catch (Exception e) {
            if(!token.IsCancellationRequested) update(new("Check connection",e.Message+" Select Retry to try again."));
        }
    }

    async Task Work(bool pairAgain, IPAddress? manual,CancellationToken token) {
        if (!probe && !Driver) {
            update(new("Controller driver required","Install usbip-win2 on this PC, then select Retry."));
            return;
        }
        string? saved=!pairAgain && Paired ? File.ReadAllText(pin).Trim() : null;
        if(saved!=null && (saved.Length!=64 || !saved.All(Uri.IsHexDigit) || !File.Exists(Path.Combine(dir,"pc.pfx"))))
            throw new IOException("Incomplete pairing. Pair again from Connection.");
        IPAddress? known=saved!=null && File.Exists(address)?Discovery.Address(File.ReadAllText(address)):null;
        using var pc=Program.Identity(dir);
        VirtualPad? pad=null;
        long lastLink=0, nextDiscovery=0;
        int misses=0;
        bool seen=false;
        LinkState? prior=null;
        void Report(LinkState state) {
            if(prior!=state && !token.IsCancellationRequested) update(state);
            prior=state;
        }
        try {
            while(!token.IsCancellationRequested) {
                pad?.Expire(Environment.TickCount64);
                bool recent=lastLink!=0 && Environment.TickCount64-lastLink<30000;
                if(!recent && pad!=null) { pad.Dispose(); pad=null; }
                if (saved==null) Report(new("Looking for a Portal",manual!=null ? $"Waiting for {manual}" :
                    "Start a stream to this PC in OpenParsec. Both devices need the same private network."));
                else if(recent) Report(new("Reconnecting", "Waiting for the paired Portal to return."));
                else Report(new("Paired and ready","Connect to this PC in OpenParsec to use the controller."));
                var candidates=new List<IPAddress>();
                if(manual!=null) candidates.Add(manual);
                else {
                    if(known!=null) candidates.Add(known);
                    if(Environment.TickCount64>=nextDiscovery && (known==null || misses>0)) {
                        try { candidates.AddRange(await Discovery.Find(saved==null,token)); }
                        catch(NetworkInformationException) { /* interface changed mid-discovery */ }
                        nextDiscovery=Environment.TickCount64+(saved==null?2200:misses<10?9000:30000);
                    }
                }
                seen=false;
                foreach(var ip in candidates.Distinct()) {
                    token.ThrowIfCancellationRequested();
                    void Store() {
                        misses=0;
                        if(!ip.Equals(known)) {
                            try { Program.Save(address,ip.ToString()); }
                            catch(IOException) { /* The authenticated address can be rediscovered. */ }
                        }
                        known=ip;
                    }
                    var events=new LinkEvents((code,ct)=>{prior=null; return approve(code,ct);},()=>pad??=new VirtualPad(!probe,false),(stream,attached)=>{
                        seen=true;
                        Report(new(stream?"Streaming":"Controller connected",
                            attached?$"DualSense over USB/IP  ·  {ip}":"Gamepad disconnected on the Portal.",stream,true));
                    },Tools);
                    try {
                        await Program.Connect(ip,pc,saved,pin,Store,probe,token,events);
                        if(saved==null && File.Exists(pin) && known!=null) {
                            saved=File.ReadAllText(pin).Trim();
                            Report(new("Paired","Connecting the controller…"));
                            misses=0;
                            break;
                        }
                    } catch(Exception e) when(e is IOException or SocketException or AuthenticationException or OperationCanceledException) {
                        if(token.IsCancellationRequested) return;
                        if(e is AuthenticationException) Report(new("Pairing mismatch","Check the paired PC on the Portal. Use Pair again to replace it."));
                        else if(e is IOException && !seen && e is not EndOfStreamException) Report(new("Connection interrupted",e.Message));
                    } finally {
                        if(seen) {
                            lastLink=Environment.TickCount64;
                            misses=0;
                            Report(new("Reconnecting","Waiting for the paired Portal to return."));
                        }
                    }
                    if(seen) break;
                }
                int delay=seen || recent ? 650 : saved==null ? 1500 : Math.Min(5000,700*(1+Math.Min(misses,7)));
                if (!seen) misses++;
                await Task.Delay(delay,token);
            }
        } finally { pad?.Dispose(); }
    }
}
