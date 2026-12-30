using Microsoft.Win32;

// Watch only the requested app, only while this controller session is live.
// Steam remains responsible for installing updates and launching the game.
internal static class SteamLaunch {
    internal enum State { Unknown, Updating, Ready, Running }
    internal const byte Requested=4, Failed=5, Waiting=6, TimedOut=7, Started=8;
    internal static State Classify(uint? flags,bool running) {
        if(running || (flags.GetValueOrDefault() & 8192)!=0)return State.Running;
        if(flags is not uint value)return State.Unknown;
        // Steam appmanifest StateFlags: required, queued, running, paused, started.
        if((value & (2|8|256|512|1024))!=0)return State.Updating;
        return value==4?State.Ready:State.Unknown;
    }
    private static State Inspect(Game game,string? manifest) {
        try {
            const string steam=@"HKEY_CURRENT_USER\Software\Valve\Steam";
            bool running=Registry.GetValue(steam+@"\Apps\"+game.Id,"Running",0) is 1 ||
                Registry.GetValue(steam,"RunningAppID",0)?.ToString()==game.Id;
            return Classify(Games.ReadSteamFlags(game.Id,manifest),running);
        } catch(Exception) {return State.Unknown;}
    }
    internal static Task<byte> Start(Game game,Action waiting,Func<bool> allowed,CancellationToken token) {
        var file=Games.SteamManifest(game.Id);
        return Run(()=>Inspect(game,file),game.Launch,waiting,allowed,
            ()=>Task.Delay(2000,token),450);
    }
    internal static async Task<byte> Run(Func<State> inspect,Action open,Action waiting,
            Func<bool> allowed,Func<Task> pause,int limit) {
        var before=inspect();
        if(!allowed())return Failed;
        if(before==State.Running)return Started;
        open(); // Also asks Steam to prioritize a queued update.
        bool updating=before==State.Updating;
        if(updating)waiting();
        int ready=0;
        for(int i=0;i<limit;i++) {
            await pause();
            if(!allowed())return Failed;
            var state=inspect();
            if(state==State.Running)return Started;
            if(state==State.Updating && !updating){updating=true;waiting();}
            if(!updating) {
                if(i>=2)return Requested;
                continue;
            }
            // Leave time for Steam's own automatic launch. A missing, partial or
            // still-updating manifest must never trigger another request.
            ready=state==State.Ready?ready+1:0;
            if(ready<4)continue;
            if(!allowed())return Failed;
            open();
            return Requested;
        }
        return TimedOut;
    }
}
