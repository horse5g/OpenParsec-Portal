using System.ComponentModel;
using System.Runtime.InteropServices;
using System.Text;
using static System.Buffers.Binary.BinaryPrimitives;

record Choice(string Id,string Name) {
    public override string ToString()=>Name;
}
record Layout(byte[] Paths,byte[] Modes);
record DisplayPlan(string Projection="",bool FullHd=false,bool Sdr=false) {
    public bool Active=>Projection!="" || FullHd || Sdr;
}

static class Displays
{
    // WinGDI DISPLAYCONFIG_PATH_INFO (20-byte source + 48-byte target + flags)
    // and DISPLAYCONFIG_MODE_INFO. Preserve the driver's complete timing data.
    const int PathSize=72, ModeSize=64, Target=20;
    const uint Active=2, Supplied=32, Validate=64, Apply=128;
    [DllImport("user32")] static extern int GetDisplayConfigBufferSizes(uint flags,out uint paths,out uint modes);
    [DllImport("user32")] static extern int QueryDisplayConfig(uint flags,ref uint paths,[Out] byte[] path,ref uint modes,[Out] byte[] mode,IntPtr topology);
    [DllImport("user32")] static extern int SetDisplayConfig(uint paths,byte[]? path,uint modes,byte[]? mode,uint flags);
    [DllImport("user32")] static extern int DisplayConfigGetDeviceInfo([In,Out]byte[] info);
    [DllImport("user32")] static extern int DisplayConfigSetDeviceInfo(byte[] info);
    [DllImport("user32",CharSet=CharSet.Unicode)] static extern bool EnumDisplaySettingsW(string? device,int mode,[In,Out] byte[] data);
    [DllImport("user32",CharSet=CharSet.Unicode)] static extern int ChangeDisplaySettingsExW(string? device,byte[] mode,IntPtr hwnd,uint flags,IntPtr arg);

    static void Check(int err) {
        if(err!=0)throw new Win32Exception(err);
    }
    public static Layout Capture() {
        for(int i=0;i<4;i++) {
            Check(GetDisplayConfigBufferSizes(Active,out uint n,out uint m));
            var paths=new byte[n*PathSize];
            var modes=new byte[m*ModeSize];
            int result=QueryDisplayConfig(Active,ref n,paths,ref m,modes,IntPtr.Zero);
            if(result==122)continue;
            Check(result);
            if(n==0 || m==0)break;
            return new(paths[..((int)n*PathSize)],modes[..((int)m*ModeSize)]);
        }
        throw new IOException("No stable active display layout.");
    }

    static byte[] Query(Layout layout,int offset,int type,int size) {
        byte[] data=new byte[size];
        WriteInt32LittleEndian(data,type);
        WriteInt32LittleEndian(data.AsSpan(4),size);
        layout.Paths.AsSpan(offset+Target,12).CopyTo(data.AsSpan(8));
        return data;
    }
    static Choice Monitor(Layout layout,int offset) {
        var d=Query(layout,offset,2,420);
        Check(DisplayConfigGetDeviceInfo(d));
        string name=Encoding.Unicode.GetString(d,36,128).TrimEnd('\0');
        string path=Encoding.Unicode.GetString(d,164,256).TrimEnd('\0');
        if(path.Length==0)throw new IOException("Windows did not identify the monitor.");
        return new(path,$"Only {offset/PathSize+1} · {(name==""?"Display":name)}");
    }
    public static Choice[] Choices() {
        var layout=Capture();
        var list=new List<Choice> { new("","Keep current layout"),new("extend","Extend"),
            new("clone","Duplicate"),new("internal","PC screen only"),new("external","Second screen only") };
        for(int i=0;i<layout.Paths.Length;i+=PathSize) {
            try {list.Add(Monitor(layout,i));} catch(Exception e) when(e is Win32Exception or IOException) {}
        }
        return list.ToArray();
    }
    internal static void CheckLayout() {
        var snapshot=Capture();
        Check(SetDisplayConfig((uint)snapshot.Paths.Length/PathSize,snapshot.Paths,
            (uint)snapshot.Modes.Length/ModeSize,snapshot.Modes,Supplied|Validate));
    }
    static void Set(uint flags,byte[]? paths=null,byte[]? modes=null) {
        uint n=(uint)(paths?.Length??0)/PathSize,m=(uint)(modes?.Length??0)/ModeSize;
        Check(SetDisplayConfig(n,paths,m,modes,flags|Validate));
        Check(SetDisplayConfig(n,paths,m,modes,flags|Apply));
    }
    static void Project(string id) {
        if(id=="")return;
        uint preset=id switch {"internal"=>1u,"clone"=>2u,"extend"=>4u,"external"=>8u,_=>0u};
        if(preset!=0) { Set(preset);return; }
        var layout=Capture();
        for(int i=0;i<layout.Paths.Length;i+=PathSize) {
            if(Monitor(layout,i).Id!=id)continue;
            byte[] path=layout.Paths.AsSpan(i,PathSize).ToArray();
            // Let CCD choose valid modes for the single active target.
            WriteUInt32LittleEndian(path.AsSpan(12),uint.MaxValue);
            WriteUInt32LittleEndian(path.AsSpan(Target+12),uint.MaxValue);
            WriteUInt32LittleEndian(path.AsSpan(68),1);
            Set(Supplied|1024,path);
            return;
        }
        throw new IOException("The selected display is unavailable.");
    }
    internal static void FullHd() {
        // DEVMODEW, dmFields / dmPelsWidth / dmPelsHeight / dmDisplayFrequency.
        byte[] mode=new byte[220];
        WriteUInt16LittleEndian(mode.AsSpan(68),220);
        if(!EnumDisplaySettingsW(null,-1,mode))throw new IOException("Cannot read primary display.");
        WriteInt32LittleEndian(mode.AsSpan(72),0x580000);
        WriteInt32LittleEndian(mode.AsSpan(172),1920);
        WriteInt32LittleEndian(mode.AsSpan(176),1080);
        WriteInt32LittleEndian(mode.AsSpan(184),60);
        if(ChangeDisplaySettingsExW(null,mode,IntPtr.Zero,2,IntPtr.Zero)!=0 ||
           ChangeDisplaySettingsExW(null,mode,IntPtr.Zero,4,IntPtr.Zero)!=0)
            throw new IOException("Primary display rejected 1080p at 60 Hz.");
    }

    // Record only those targets whose HDR switch we actually change, including
    // any newly enabled by the projection. Re-resolve paths when restoring.
    public static void Configure(DisplayPlan plan,List<string> colors,Action checkpoint) {
        Project(plan.Projection);
        if(plan.FullHd)FullHd();
        if(!plan.Sdr)return;
        var layout=Capture();
        for(int i=0;i<layout.Paths.Length;i+=PathSize) {
            var d=Query(layout,i,15,36);
            bool modern=DisplayConfigGetDeviceInfo(d)==0;
            if(!modern) {
                d=Query(layout,i,9,32);
                if(DisplayConfigGetDeviceInfo(d)!=0)continue;
            }
            if((d[20] & (modern?32:2))==0)continue;
            colors.Add(Monitor(layout,i).Id);
            checkpoint();
            SetColor(layout,i,false);
        }
    }
    static void SetColor(Layout layout,int offset,bool on) {
        bool modern=DisplayConfigGetDeviceInfo(Query(layout,offset,15,36))==0;
        var cmd=Query(layout,offset,modern?16:10,24);
        cmd[20]=(byte)(on?1:0);
        Check(DisplayConfigSetDeviceInfo(cmd));
    }
    static void RestoreColors(List<string> pending) {
        if(pending.Count==0)return;
        var layout=Capture();
        for(int i=0;i<layout.Paths.Length;i+=PathSize) {
            string id=Monitor(layout,i).Id;
            if(!pending.Contains(id))continue;
            SetColor(layout,i,true);
            pending.Remove(id);
        }
    }
    public static void Restore(Layout old,List<string> colors) {
        if(old.Paths.Length==0 || old.Paths.Length%PathSize!=0 || old.Modes.Length==0 || old.Modes.Length%ModeSize!=0)
            throw new IOException("Invalid display backup.");
        try { RestoreColors(colors); } catch(Exception) { /* retry after restoring paths */ }
        Set(Supplied,old.Paths,old.Modes);
        RestoreColors(colors);
        if(colors.Count!=0)throw new IOException("Reconnect the HDR monitor and restore again.");
    }
}
