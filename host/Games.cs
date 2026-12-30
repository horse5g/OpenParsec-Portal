using System.Diagnostics;
using System.Text.Json;
using System.Text.RegularExpressions;
using Microsoft.Win32;

sealed record Game(string Source,string Id,string Title,string? Artwork=null,string? Background=null) {
    internal static readonly Game BigPicture=new("Steam","bigpicture","Steam Big Picture");
    public string Key=>Convert.ToHexString(System.Security.Cryptography.SHA256.HashData(
        System.Text.Encoding.UTF8.GetBytes(Source+"\0"+Id)).AsSpan(0,16));
    public string DisplayTitle=>Title[..Math.Min(64,Title.Length)];
    public string Label=>$"{Title}   ·   {Source}";
    static bool Valid(string s,string pattern)=>Regex.IsMatch(s,pattern,RegexOptions.CultureInvariant,TimeSpan.FromMilliseconds(100));
    internal ProcessStartInfo StartInfo() {
        if(Source=="Steam" && Id=="bigpicture")
            return new("steam://open/bigpicture"){UseShellExecute=true};
        if(Source=="Steam" && Valid(Id,@"\A[0-9]{1,10}\z"))
            return new("steam://rungameid/"+Id){UseShellExecute=true};
        if(Source=="Epic" && Valid(Id,@"\A[A-Za-z0-9_-]{1,120}\z"))
            return new("com.epicgames.launcher://apps/"+Id+"?action=launch&silent=true"){UseShellExecute=true};
        if(Source is "PC" or "GOG" && LocalExe(Id) && File.Exists(Id))
            return new(Id){UseShellExecute=false,WorkingDirectory=Path.GetDirectoryName(Id)!};
        throw new IOException("This game is no longer available.");
    }
    internal static bool LocalExe(string path)=>Valid(path,@"\A[A-Za-z]:\\[^:""\r\n]+[.][eE][xX][eE]\z");
    public void Launch() {
        using var process=Process.Start(StartInfo());
    }
}

static class Games {
    // Only read launcher indexes. No tree walks, process polling or watchers.
    static string Read(string path) {
        using var file=new FileStream(path,FileMode.Open,FileAccess.Read,FileShare.ReadWrite|FileShare.Delete);
        if(file.Length>1024*1024)throw new IOException("Oversized launcher manifest");
        using var reader=new StreamReader(file);
        return reader.ReadToEnd();
    }
    static IEnumerable<string> Fields(string text,string name) {
        foreach(Match m in Regex.Matches(text,"\""+name+"\"\\s*\"([^\"\\r\\n]{1,512})\"",
                RegexOptions.IgnoreCase,TimeSpan.FromMilliseconds(150)))
            yield return m.Groups[1].Value.Replace(@"\\",@"\");
    }
    static void Try(Action a) {
        try { a(); } catch(Exception e) when(e is IOException or UnauthorizedAccessException or
            ArgumentException or JsonException or InvalidOperationException or RegexMatchTimeoutException or
            System.Security.SecurityException or KeyNotFoundException) {}
    }
    internal static Game? ParseSteam(string manifest) {
        string? id=Fields(manifest,"appid").FirstOrDefault(),title=Fields(manifest,"name").FirstOrDefault();
        if(string.IsNullOrWhiteSpace(title) || !uint.TryParse(id,out uint app) || app==0 || app==228980)return null;
        return new("Steam",app.ToString(),title);
    }
    internal static Game? ParseEpic(string manifest) {
        using var doc=JsonDocument.Parse(manifest);
        var o=doc.RootElement;
        if(o.TryGetProperty("bIsIncompleteInstall",out var incomplete) && incomplete.ValueKind==JsonValueKind.True)return null;
        if(o.TryGetProperty("bIsApplication",out var app) && app.ValueKind==JsonValueKind.False)return null;
        if(!o.TryGetProperty("AppName",out var id) || !o.TryGetProperty("DisplayName",out var title))return null;
        string? name=title.GetString(),code=id.GetString();
        if(string.IsNullOrWhiteSpace(name)||code==null||!Regex.IsMatch(code,@"\A[A-Za-z0-9_-]{1,120}\z"))return null;
        return new("Epic",code,name);
    }
    private static IEnumerable<string> SteamFolders() {
        var folders=new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        Try(()=>{
            if(Registry.GetValue(@"HKEY_CURRENT_USER\Software\Valve\Steam","SteamPath",null) is not string root)return;
            folders.Add(root);
            Try(()=>{
                foreach(string f in Fields(Read(Path.Combine(root,"steamapps","libraryfolders.vdf")),"path").Take(32))
                    if(Path.IsPathFullyQualified(f) && !f.StartsWith(@"\",StringComparison.Ordinal))folders.Add(f);
            });
        });
        return folders;
    }

    internal static string? SteamManifest(string app) {
        if(!uint.TryParse(app,out var id) || id==0)return null;
        return SteamFolders().Select(f=>Path.Combine(f,"steamapps",$"appmanifest_{id}.acf")).FirstOrDefault(File.Exists);
    }

    internal static uint? SteamFlags(string app,string manifest) {
        if(Fields(manifest,"appid").FirstOrDefault()!=app)return null;
        return uint.TryParse(Fields(manifest,"StateFlags").FirstOrDefault(),out var flags)?flags:null;
    }

    internal static uint? ReadSteamFlags(string app,string? file) {
        if(file==null)return null;
        uint? flags=null;
        Try(()=>flags=SteamFlags(app,Read(file)));
        return flags;
    }
    internal static List<Game> Scan() {
        var games=new List<Game>();
        void Load(string dir,string pattern,Func<string,Game?> parse) {
            Try(()=>{
                foreach(var file in Directory.EnumerateFiles(dir,pattern,SearchOption.TopDirectoryOnly).Take(4096))
                    Try(()=>{if(parse(Read(file)) is Game g)games.Add(g);});
            });
        }
        foreach(string f in SteamFolders())Load(Path.Combine(f,"steamapps"),"appmanifest_*.acf",ParseSteam);
        Load(Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.CommonApplicationData),
            @"Epic\EpicGamesLauncher\Data\Manifests"),"*.item",ParseEpic);
        Try(()=>{
            using var store=Registry.LocalMachine.OpenSubKey(@"SOFTWARE\WOW6432Node\GOG.com\Games");
            if(store==null)return;
            foreach(var game in store.GetSubKeyNames().Take(4096))Try(()=>{
                using var key=store.OpenSubKey(game);
                if(key?.GetValue("exe") is string exe && key.GetValue("gameName") is string title
                    && Game.LocalExe(exe) && File.Exists(exe))games.Add(new("GOG",exe,title));
            });
        });
        return games.DistinctBy(g=>(g.Source,g.Id)).OrderBy(g=>g.Title,StringComparer.CurrentCultureIgnoreCase).ToList();
    }
}
