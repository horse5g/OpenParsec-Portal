using System.Runtime.InteropServices;

static class PlaybackDevices
{
    [ComImport,Guid("A95664D2-9614-4F35-A746-DE8DB63617E6"),InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface Enumerator {
        void EnumAudioEndpoints(int flow,uint state,out Collection devices);
        void GetDefaultAudioEndpoint(int flow,int role,out Device device);
    }
    [ComImport,Guid("0BD7A1BE-7A1A-44DB-8397-CC5392387B5E"),InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface Collection {
        void GetCount(out uint count);
        void Item(uint index,out Device device);
    }
    [ComImport,Guid("D666063F-1587-4E43-81F1-B948E807363F"),InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface Device {
        void Activate();
        void OpenPropertyStore(int mode,out Props props);
        void GetId([MarshalAs(UnmanagedType.LPWStr)]out string id);
    }
    [StructLayout(LayoutKind.Sequential)] struct Key { public Guid fmt; public int pid; }
    [StructLayout(LayoutKind.Explicit,Size=24)] struct Value {
        [FieldOffset(0)] public ushort type;
        [FieldOffset(8)] public IntPtr text;
    }
    [DllImport("ole32.dll")] static extern int PropVariantClear(ref Value v);
    [ComImport,Guid("886D8EEB-8CF2-4446-8D02-CDBA1DBDCF99"),InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface Props {
        void GetCount(); void GetAt();
        void GetValue(ref Key key,out Value value);
    }
    // Optional Windows PolicyConfig interface. Only the default render roles
    // are touched. No per-app preferences, communications or volume changes.
    [ComImport,Guid("F8679F50-850A-41CF-9C72-430F290290C8"),InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface Policy {
        void GetMixFormat(); void GetDeviceFormat(); void ResetDeviceFormat(); void SetDeviceFormat();
        void GetProcessingPeriod(); void SetProcessingPeriod(); void GetShareMode(); void SetShareMode();
        void GetPropertyValue(); void SetPropertyValue();
        void SetDefaultEndpoint([MarshalAs(UnmanagedType.LPWStr)]string id,int role);
    }
    static Enumerator Audio()=> (Enumerator)Activator.CreateInstance(Type.GetTypeFromCLSID(
        new Guid("BCDE0395-E52F-467C-8E3D-C4579291692E"))!)!;
    public static Choice[] Choices() {
        var list=new List<Choice> {new("","Keep current output")};
        var audio=Audio();
        try {
            audio.EnumAudioEndpoints(0,1,out var devices);
            try {
                devices.GetCount(out uint count);
                for(uint i=0;i<count;i++) {
                    devices.Item(i,out var device);
                    try {
                        device.GetId(out string id);
                        device.OpenPropertyStore(0,out var props);
                        try {
                            Key k=new(){fmt=new Guid("A45C254E-DF1C-4EFD-8020-67D146A850E0"),pid=14};
                            props.GetValue(ref k,out Value value);
                            try {
                                if(value.type==31)list.Add(new(id,Marshal.PtrToStringUni(value.text)??id));
                            } finally {PropVariantClear(ref value);}
                        } finally {Marshal.ReleaseComObject(props);}
                    } finally {Marshal.ReleaseComObject(device);}
                }
            } finally {Marshal.ReleaseComObject(devices);}
        } finally {Marshal.ReleaseComObject(audio);}
        return list.ToArray();
    }
    public static string[] Defaults() {
        var audio=Audio();
        try {
            string[] ids=new string[2];
            for(int role=0;role<2;role++) {
                audio.GetDefaultAudioEndpoint(0,role,out var dev);
                try { dev.GetId(out ids[role]); } finally {Marshal.ReleaseComObject(dev);}
            }
            return ids;
        } finally {Marshal.ReleaseComObject(audio);}
    }
    static Policy PolicyClient()=>(Policy)Activator.CreateInstance(Type.GetTypeFromCLSID(
            new Guid("870AF99C-171D-4F9E-AF0D-E63DF40C2BC9"))!)!;
    internal static void CheckPolicy()=>Marshal.ReleaseComObject(PolicyClient());
    public static void Select(string[] ids) {
        if(ids.Length!=2 || ids.Any(string.IsNullOrWhiteSpace))throw new IOException("Invalid audio profile.");
        var current=Defaults();
        if(current.SequenceEqual(ids))return;
        var policy=PolicyClient();
        try {
            for(int i=0;i<2;i++) if(current[i]!=ids[i])policy.SetDefaultEndpoint(ids[i],i);
        } finally {Marshal.ReleaseComObject(policy);}
        if(!Defaults().SequenceEqual(ids))throw new IOException("Windows did not accept the playback device.");
    }
}
