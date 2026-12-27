using System.Windows;
using System.Windows.Controls;
using Microsoft.Win32;

public partial class ProfileWindow : Window {
    sealed class Row(Game game,bool chosen) {
        public Game Game {get;set;}=game;
        public string CoverButton=>Game.Artwork==null?"Cover…":"Reset cover";
        public string BackdropButton=>Game.Background==null?"Backdrop…":"Reset backdrop";
        public bool Chosen {get;set;}=chosen;
    }
    readonly List<Row> games=[];
    readonly Options options;
    readonly Profiles profiles;
    readonly bool preview;
    readonly Func<bool> live;
    TaskCompletionSource<bool>? confirm;
    bool testing;
    internal ProfileWindow(Options prefs,Profiles profiles,Func<bool> live,bool preview=false) {
        this.profiles=profiles;
        this.live=live;
        options=prefs;
        this.preview=preview;
        InitializeComponent();
        Hd.IsChecked=prefs.Display.FullHd;
        Sdr.IsChecked=prefs.Display.Sdr;
        Library.IsChecked=prefs.Library;
        BigPicture.IsChecked=prefs.BigPicture;
        foreach(var game in prefs.Approved)games.Add(new(game,true));
        Filter.TextChanged+=(_,_)=>ShowGames();
        ShowGames();
        Scan.Click+=async(_,_)=>{
            Scan.IsEnabled=false;
            Notice.Text="Reading launcher records…";
            try {
                var found=await Task.Run(Games.Scan);
                foreach(var game in found)AddGame(game,false);
                Notice.Text=$"Found {found.Count} launcher entries. Check the titles you want to allow.";
                ShowGames();
            } catch(Exception e){Notice.Text=e.Message;}
            finally {Scan.IsEnabled=true;}
        };
        Add.Click+=(_,_)=>{
            var pick=new OpenFileDialog {Filter="Game executable|*.exe",Multiselect=false};
            if(pick.ShowDialog(this)!=true)return;
            if(!Game.LocalExe(pick.FileName)){Notice.Text="Choose a local game executable.";return;}
            AddGame(new("PC",pick.FileName,Path.GetFileNameWithoutExtension(pick.FileName)),true);
            Filter.Clear();
            ShowGames();
        };
        Loaded+=async(_,_)=>await Devices();
        Refresh.Click+=async(_,_)=>await Devices();
        Cancel.Click+=(_,_)=>Close();
        Revert.Click+=(_,_)=>confirm?.TrySetResult(false);
        Keep.Click+=(_,_)=>confirm?.TrySetResult(true);
        Save.Click+=async(_,_)=>{
            try { await SaveProfile(); } catch(Exception e){Notice.Text=e.Message;}
        };
        Closing+=(_,e)=>{if(testing){e.Cancel=true;confirm?.TrySetResult(false);}};
    }
    void PickCover(object sender,RoutedEventArgs args) {
        if(sender is not Button {DataContext:Row row})return;
        string? path=null;
        bool wide=(sender as Button)?.Tag as string=="wide";
        if((wide?row.Game.Background:row.Game.Artwork)==null) {
            var pick=new OpenFileDialog {Title=wide?"Choose a landscape backdrop":"Choose a portrait cover",Filter="Image|*.png;*.jpg;*.jpeg;*.webp",Multiselect=false};
            if(pick.ShowDialog(this)!=true)return;
            path=pick.FileName;
            if(Artwork.Thumbnail(path,wide).Length==0){Notice.Text="Choose a supported local image up to 16 MB.";return;}
        }
        row.Game=wide?row.Game with {Background=path}:row.Game with {Artwork=path};
        Titles.Items.Refresh();
    }

    void AddGame(Game g,bool chosen) {
        if(!games.Any(row=>row.Game.Source==g.Source && row.Game.Id==g.Id)) games.Add(new(g,chosen));
    }
    void ShowGames() {
        Titles.ItemsSource=games.Where(r=>r.Game.Label.Contains(Filter.Text,StringComparison.OrdinalIgnoreCase))
            .OrderBy(r=>r.Game.Title).ToList();
    }
    static void Populate(ComboBox box,Choice[] devices,string selected) {
        if(!devices.Any(c=>c.Id==selected))devices=[..devices,new(selected,"Unavailable · saved device")];
        box.ItemsSource=devices;
        box.SelectedItem=devices.First(c=>c.Id==selected);
    }
    async Task Devices() {
        Save.IsEnabled=Refresh.IsEnabled=false;
        string monitor=(Projection.SelectedItem as Choice)?.Id??options.Display.Projection;
        string output=(Audio.SelectedItem as Choice)?.Id??options.Playback;
        var warnings=new List<string>();
        try {
            Choice[] monitors=[new("","Keep current layout")],sound=[new("","Keep current output")];
            if(!preview) {
                try {monitors=await Task.Run(Displays.Choices);}catch(Exception){warnings.Add("Display list unavailable.");}
                try {sound=await Task.Run(PlaybackDevices.Choices);}catch(Exception){warnings.Add("Audio list unavailable.");}
            }
            Populate(Projection,monitors,monitor);
            Populate(Audio,sound,output);
            Notice.Text=warnings.Count==0?"Display and sound settings apply at the next connection.":string.Join(" ",warnings);
        } finally {Save.IsEnabled=Refresh.IsEnabled=true;}
    }
    async Task SaveProfile() {
        var plan=new DisplayPlan(((Choice)Projection.SelectedItem).Id,Hd.IsChecked==true,Sdr.IsChecked==true);
        var approved=games.Where(g=>g.Chosen).Select(g=>g.Game).ToArray();
        if(approved.Length>64){Notice.Text="Select at most 64 games.";return;}
        if(plan.Active && plan!=options.Display) {
            if(live() || preview){Notice.Text="End the stream before testing a new display layout.";return;}
            if(MessageBox.Show(this,"Preview this display layout for up to 18 seconds? The original layout will return automatically.",
                "Test display",MessageBoxButton.OKCancel,MessageBoxImage.Information)!=MessageBoxResult.OK)return;
            if(live())return;
            if(!await Test(plan))return;
        }
        options.Display=plan;
        options.Playback=((Choice)Audio.SelectedItem).Id;
        options.Approved=approved;
        options.Library=Library.IsChecked==true;
        options.BigPicture=BigPicture.IsChecked==true;
        DialogResult=true;
    }

    internal bool IsTesting=>testing;
    internal void StopTest()=>confirm?.TrySetResult(false);
    async Task<bool> Test(DisplayPlan plan) {
        testing=true;
        Pages.IsEnabled=false;
        Actions.Visibility=Visibility.Collapsed;
        Testing.Visibility=Visibility.Visible;
        Keep.IsEnabled=false;
        var decision=confirm=new(TaskCreationOptions.RunContinuationsAsynchronously);
        bool ok=false;
        // The timer and rollback run independently of window focus and UI dispatch.
        async Task<string> Trial() {
            var change=profiles.Apply(plan,"");
            string error=await change.ConfigureAwait(false);
            if(error!="")return error;
            try {
                _=Dispatcher.InvokeAsync(()=>{Notice.Text="Can you see the display? Confirm within 18 seconds.";Keep.IsEnabled=true;Activate();});
                var result=await Task.WhenAny(decision.Task,Task.Delay(18000)).ConfigureAwait(false);
                ok=result==decision.Task && await decision.Task.ConfigureAwait(false);
            } finally {error=await profiles.Restore().ConfigureAwait(false);}
            return error;
        }
        try {
            var error=await Trial();
            Notice.Text=error!=""?error:"Display preview reverted.";
            return ok && error=="";
        } finally {
            testing=false;
            confirm=null;
            Pages.IsEnabled=true;
            Actions.Visibility=Visibility.Visible;
            Testing.Visibility=Visibility.Collapsed;
        }
    }
}
