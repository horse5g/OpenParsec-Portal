using System.Net;

static class CompanionCheck
{
    sealed class FakeDesktop : Desktop {
        internal bool changed, broken;
        internal string[] defaults=["speakers","headphones"];
        public override Layout Capture()=>new([2],[1]);
        public override string[] Defaults()=>defaults;
        public override void Audio(string[] ids) {
            defaults=ids;
            if(ids[0]=="bad")throw new IOException("No output");
        }
        public override void Change(DisplayPlan plan,List<string> colors,Action checkpoint) {
            changed=true;
            colors.Add("panel");
            checkpoint();
        }
        public override void Restore(Layout old,List<string> colors) {
            if(broken || old.Paths[0]!=2 || colors.Single()!="panel")throw new IOException("No monitor");
            changed=false;
        }
    }
    public static async Task Run() {
        void Check(bool condition) {if(!condition)throw new IOException("Companion self-test failed");}
        var local=IPAddress.Parse("192.168.1.10");
        var mask=IPAddress.Parse("255.255.255.0");
        var sender=IPAddress.Parse("192.168.1.2");
        Check(Discovery.Address("1.2.3.4")==null && Discovery.Address("::1")==null);
        Check(Discovery.Broadcast(local,mask)!.Equals(IPAddress.Parse("192.168.1.255")));
        byte[] query="OPP10123456789ABCDEF"u8.ToArray(), answer="OPR10123456789ABCDEF"u8.ToArray();
        Check(Discovery.Valid(query,answer,sender,local,mask));
        Check(!Discovery.Valid(query,answer,IPAddress.Parse("192.168.2.2"),local,mask));
        answer[10]^=1;
        Check(!Discovery.Valid(query,answer,sender,local,mask));
        var o=new Options {ScreenAwake=true};
        Check(o.PowerFlags(true)==0x80000000);
        o.Extras=true;
        Check(o.PowerFlags(false)==0x80000000 && o.PowerFlags(true)==0x80000003);
        Console.WriteLine("Discovery and companion switch checks passed.");
        string path=Path.Combine(Path.GetTempPath(),Guid.NewGuid()+".test");
        var fake=new FakeDesktop();
        var profiles=new Profiles(fake,path);
        var plan=new DisplayPlan("clone",true,true);
        Check(await profiles.Apply(plan,"usb")=="" && fake.changed && fake.defaults[0]=="usb" && profiles.Pending);
        // Simulate restart with a missing display. Audio restoration must still run.
        fake.broken=true;
        profiles=new Profiles(fake,path);
        Check(await profiles.Restore()!="" && profiles.Pending && fake.defaults.SequenceEqual(["speakers","headphones"]));
        fake.broken=false;
        Check(await profiles.Restore()=="" && !profiles.Pending && !fake.changed);
        Check(await profiles.Apply(plan,"bad")!="" && !profiles.Pending && !fake.changed && fake.defaults[1]=="headphones");
        Check(await profiles.Apply(new(),"")=="" && !profiles.Pending);
        var a=Games.ParseSteam("\"appid\" \"123\"\n\"name\" \"Example\"");
        var b=Games.ParseEpic("{\"AppName\":\"example2\",\"DisplayName\":\"Example 2\"}");
        Check(a?.StartInfo().FileName=="steam://rungameid/123");
        Check(b?.StartInfo().FileName=="com.epicgames.launcher://apps/example2?action=launch&silent=true");
        Check(Games.ParseEpic("{\"AppName\":\"a?b\",\"DisplayName\":\"Example\"}")==null);
        Check(!Game.LocalExe(@"\\server\game.exe") && !Game.LocalExe(@"C:\game.cmd") && Game.LocalExe(@"C:\Games\game.exe"));
        Check(Games.SteamFlags("123","\"appid\" \"123\" \"StateFlags\" \"260\"")==260);
        Check(Games.SteamFlags("123","\"appid\" \"124\" \"StateFlags\" \"4\"")==null);
        Check(SteamLaunch.Classify(260,false)==SteamLaunch.State.Updating);
        Check(SteamLaunch.Classify(4,true)==SteamLaunch.State.Running);
        async Task VerifyLaunch(uint[] states,int opens,int notices,byte result,int revoke=-1) {
            int sent=0,pending=0,step=0;
            byte final=await SteamLaunch.Run(()=>SteamLaunch.Classify(states[step],false),
                ()=>sent++,()=>pending++,()=>step!=revoke,()=>{step++;return Task.CompletedTask;},states.Length-1);
            Check(final==result && sent==opens && pending==notices);
        }
        await VerifyLaunch([4,4,4,4],1,0,SteamLaunch.Requested);
        await VerifyLaunch([4,260,4,4,4,4],2,1,SteamLaunch.Requested);
        await VerifyLaunch([260,4,4,8196],1,1,SteamLaunch.Started);
        await VerifyLaunch([260,260,260],1,1,SteamLaunch.TimedOut);
        await VerifyLaunch([260,4,4,4,4],1,1,SteamLaunch.Failed,4);
        await VerifyLaunch([8196],0,0,SteamLaunch.Started);
        var tools=new SessionTools();
        tools.Update(false,[a!,b!]);
        var link=new SessionTools.Link(tools,local,true);
        using var bytes=new MemoryStream();
        while(link.Next() is byte[] message) {
            Check(message.Length==23 && message[0]==0);
            bytes.Write(message,6,message[5]);
        }
        using var json=System.Text.Json.JsonDocument.Parse(bytes.ToArray());
        var root=json.RootElement;
        Check(root.GetProperty("titles").GetArrayLength()==2);
        var choice=new byte[64];"OPX"u8.CopyTo(choice.AsSpan(1));
        System.Buffers.Binary.BinaryPrimitives.WriteInt32BigEndian(choice.AsSpan(4),root.GetProperty("id").GetInt32());
        Check(link.Resolve(choice)==a);
        choice[8]=2;
        Check(link.Resolve(choice)==null);
        choice[8]=1;
        Check(link.Resolve(choice)==b);
        var cache=Path.Combine(Path.GetTempPath(),Guid.NewGuid().ToString("N"));
        string artDir=Path.Combine(cache,"123","hash");
        string cover=Path.Combine(artDir,"library_600x900.jpg");
        string hero=Path.Combine(artDir,"library_hero.jpg");
        Directory.CreateDirectory(artDir);
        try {
            File.WriteAllBytes(cover,[0]);
            File.WriteAllBytes(hero,[1]);
            Check(Artwork.SteamCover(cache,"123",true)==hero);
            Check(Artwork.SteamCover(cache,"123")==cover && Artwork.SteamCover(cache,"..")==null);
            Check(Artwork.Thumbnail(cover).Length==0);
        } finally {
            File.Delete(hero);
            File.Delete(cover);
            Directory.Delete(artDir);
            Directory.Delete(Path.Combine(cache,"123"));
            Directory.Delete(cache);
        }
        Check(Game.BigPicture.StartInfo().FileName=="steam://open/bigpicture");
        choice[8]=64;
        Check(link.Resolve(choice)==null);
        tools.Update(false,[b!,a!],true);
        Check(link.Resolve(choice)==null);
        bytes.SetLength(0);
        while(link.Next() is byte[] next)bytes.Write(next,6,next[5]);
        using var updated=System.Text.Json.JsonDocument.Parse(bytes.ToArray());
        var revised=updated.RootElement;
        Check(revised.GetProperty("keys")[1].GetString()==a!.Key && revised.GetProperty("big").GetBoolean());
        System.Buffers.Binary.BinaryPrimitives.WriteInt32BigEndian(choice.AsSpan(4),revised.GetProperty("id").GetInt32());
        Check(link.Resolve(choice)==Game.BigPicture);
        choice[8]=1;
        Check(link.Resolve(choice)==a);
        tools.Update(false,[]);
        Check(link.Resolve(choice)==null);
        Console.WriteLine("Display, audio rollback, restart recovery, manifest and game permission tests passed.");
    }
}
