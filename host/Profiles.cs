using System.Text.Json;

sealed class Backup {
    public Layout? Display {get;set;}
    public List<string> Colors {get;set;}=new();
    public string[]? Audio {get;set;}
}

class Desktop {
    public virtual Layout Capture()=>Displays.Capture();
    public virtual string[] Defaults()=>PlaybackDevices.Defaults();
    public virtual void Audio(string[] ids)=>PlaybackDevices.Select(ids);
    public virtual void Change(DisplayPlan plan,List<string> colors,Action checkpoint)=>Displays.Configure(plan,colors,checkpoint);
    public virtual void Restore(Layout layout,List<string> colors)=>Displays.Restore(layout,colors);
}

// All desktop work runs serially, away from the controller and WPF dispatcher.
sealed class Profiles(Desktop desktop,string path) {
    readonly object gate=new();
    Task previous=Task.CompletedTask;
    public bool Pending=>File.Exists(path);
    Task<string> Queue(Action action) {
        lock(gate) {
            var next=previous.ContinueWith(_=>{
                try {action();return "";}
                catch(Exception e){return e.Message;}
            },CancellationToken.None,TaskContinuationOptions.None,TaskScheduler.Default);
            previous=next;
            return next;
        }
    }
    void Write(Backup b) {
        if(b.Audio==null && b.Display==null) {File.Delete(path);return;}
        Program.Save(path,JsonSerializer.Serialize(b));
    }
    void Recover() {
        if(!Pending)return;
        var b=JsonSerializer.Deserialize<Backup>(File.ReadAllText(path))??throw new IOException("Cannot read desktop backup.");
        var errors=new List<string>();
        if(b.Display!=null) {
            try {desktop.Restore(b.Display,b.Colors);b.Display=null;}
            catch(Exception e){errors.Add("Display: "+e.Message);}
        }
        if(b.Audio!=null) {
            try {desktop.Audio(b.Audio);b.Audio=null;}
            catch(Exception e){errors.Add("Audio: "+e.Message);}
        }
        Write(b);
        if(errors.Count!=0)throw new IOException("Restore pending. "+string.Join(" ",errors));
    }
    public Task<string> Restore()=>Queue(Recover);
    public Task<string> Apply(DisplayPlan plan,string audio)=>Queue(()=>{
        Recover();
        if(!plan.Active && audio=="")return;
        // Capture audio before display changes so an HDMI endpoint switch is reversible.
        string[]? priorAudio=null;
        try {priorAudio=desktop.Defaults();}
        catch(Exception) when(audio=="") { /* display-only host without audio */ }
        var backup=new Backup {
            Audio=priorAudio,
            Display=plan.Active?desktop.Capture():null
        };
        Write(backup);
        try {
            if(plan.Active)desktop.Change(plan,backup.Colors,()=>Write(backup));
            if(audio!="")desktop.Audio([audio,audio]);
        } catch {
            Recover();
            throw;
        }
    });
}
