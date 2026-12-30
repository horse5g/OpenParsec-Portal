using System.Windows.Media.Imaging;
using Microsoft.Win32;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using static System.Buffers.Binary.BinaryPrimitives;

static class Artwork {
    static string? SteamPath()=>Registry.GetValue(@"HKEY_CURRENT_USER\Software\Valve\Steam","SteamPath",null) as string;
    public static bool SteamInstalled() {
        try {return SteamPath() is string path && File.Exists(Path.Combine(path,"steam.exe"));}
        catch(Exception) {return false;}
    }

    internal static string? SteamCover(string cache,string app,bool wide=false) {
        if(!uint.TryParse(app,out var n))return null;
        app=n.ToString();
        string folder=Path.Combine(cache,app);
        string[] names=wide?["library_hero.jpg","library_hero_2x.jpg","library_hero.png","library_hero.webp"]:
            ["library_600x900.jpg","library_capsule.jpg","library_600x900.png","library_capsule.png"];
        foreach(string name in names) {
            string old=Path.Combine(cache,app+"_"+name);
            if(File.Exists(old))return old;
        }
        if(!Directory.Exists(folder))return null;
        // Newer Steam builds put each image in a hash subfolder.
        foreach(string dir in Directory.EnumerateDirectories(folder).Take(32).Prepend(folder)) {
            foreach(string name in names) {
                string file=Path.Combine(dir,name);
                if(File.Exists(file))return file;
            }
        }
        return null;
    }

    internal static (string? path,string tag) Find(Game game,bool wide) {
        try {
            string? path=wide?game.Background:game.Artwork;
            if(path==null && game.Source=="Steam" && SteamPath() is string steam)
                path=SteamCover(Path.Combine(steam,"appcache","librarycache"),game.Id,wide);
            if(path!=null && Path.IsPathFullyQualified(path) && !path.StartsWith('\\')) {
                var info=new FileInfo(path);
                if(info.Exists && info.Length is >0 and <=16*1024*1024) {
                    var version=(wide?"hero|":"")+$"{game.Key}|{path}|{info.LastWriteTimeUtc.Ticks}|{info.Length}";
                    return (path,Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(version)).AsSpan(0,16)));
                }
            }
        } catch(Exception) { /* Missing artwork must not take down the controller. */ }
        return (null,"");
    }

    public static byte[] Thumbnail(string file,bool wide=false) {
        try {
            if(!Path.IsPathFullyQualified(file) || file.StartsWith('\\'))return [];
            using var data=new FileStream(file,FileMode.Open,FileAccess.Read,FileShare.ReadWrite|FileShare.Delete);
            if(data.Length is <=0 or >16*1024*1024)return [];
            var frame=BitmapFrame.Create(data,BitmapCreateOptions.DelayCreation|BitmapCreateOptions.IgnoreColorProfile,BitmapCacheOption.None);
            int w=frame.PixelWidth,h=frame.PixelHeight;
            if(w<1 || h<1 || (long)w*h>36000000)return [];
            data.Position=0;
            var image=new BitmapImage();
            image.BeginInit();
            image.CacheOption=BitmapCacheOption.OnLoad;
            image.CreateOptions=BitmapCreateOptions.IgnoreColorProfile;
            image.StreamSource=data;
            image.DecodePixelWidth=Math.Max(1,(int)(w*Math.Min(1d,wide?Math.Min(1920d/w,1080d/h):Math.Min(420d/w,630d/h))));
            image.EndInit();
            foreach(int quality in new[]{84,64}) {
                var jpg=new JpegBitmapEncoder {QualityLevel=quality};
                jpg.Frames.Add(BitmapFrame.Create(image));
                using var output=new MemoryStream();
                jpg.Save(output);
                if(output.Length<=(wide?491520:147456))return output.ToArray();
            }
        } catch(Exception) {}
        return [];
    }

    static async Task Block(Stream stream,byte[] data,CancellationToken token) {
        byte[] size=new byte[4];
        WriteInt32BigEndian(size,data.Length);
        await stream.WriteAsync(size,token);
        if(data.Length!=0)await stream.WriteAsync(data,token);
    }

    // A read-only, mutually authenticated launcher session. Only return images
    // from the approved list. The client sends a bit mask per game. Send all covers first so .31 clients
    // keep their original wire format and a slow backdrop never delays the shelf.
    public static async Task Send(Stream stream,Game[] games,bool big,Func<bool> active,CancellationToken token) {
        var art=games.Select(g=>Find(g,false)).ToArray();
        var heroes=games.Select(g=>Find(g,true)).ToArray();
        var entries=games.Select((g,i)=>new {key=g.Key,title=g.DisplayTitle,source=g.Source,cover=art[i].tag,hero=heroes[i].tag});
        if(!active())return;
        // Older manual pairings don't have a Parsec peer ID. Supply a name hint
        // only over this pinned connection, and only for a shared library.
        string computer=big || games.Length>0 ? Environment.MachineName : "";
        await Block(stream,JsonSerializer.SerializeToUtf8Bytes(new {big,entries,computer}),token);
        var requested=new byte[games.Length];
        await stream.ReadExactlyAsync(requested,token);
        foreach(bool wide in new[]{false,true})
        for(int i=0;i<requested.Length;i++) {
            if((requested[i] & (wide?2:1))==0)continue;
            if(!active() || token.IsCancellationRequested)return;
            var image=(wide?heroes:art)[i].path is string path?Thumbnail(path,wide):[];
            if(!active())return;
            await Block(stream,image,token);
        }
    }
}
