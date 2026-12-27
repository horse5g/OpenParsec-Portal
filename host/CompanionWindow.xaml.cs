using System.Diagnostics;
using System.Drawing;
using System.Net;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using Microsoft.Win32;
using Forms = System.Windows.Forms;

public partial class CompanionWindow : Window
{
    const string RunKey=@"Software\Microsoft\Windows\CurrentVersion\Run";
    const string AppName="OpenParsec Companion";
    const string WakeName=@"Local\OpenParsecPortal.Show";
    readonly Options options;
    readonly Companion service;
    readonly Profiles profiles=new(new Desktop(),Path.Combine(Program.Home,"desktop-backup.json"));
    ProfileWindow? editor;
    bool activeProfile;
    int generation;
    Forms.ToolStripItem? trayRestore;
    Forms.NotifyIcon? tray;
    bool controlsReady,expandAddress;
    string lastError="";
    TaskCompletionSource<bool>? decision;
    Task worker=Task.CompletedTask;
    CancellationTokenSource? stop;
    LinkState state=new("Starting…","");
    bool exiting, replacing, waiting;
    IPAddress? manual;
    readonly bool preview;
    uint power=0x80000000;
    [DllImport("kernel32.dll")] static extern uint SetThreadExecutionState(uint flags);
    [DllImport("user32.dll")] static extern bool DestroyIcon(IntPtr icon);

    internal static int Start(string[] args) {
        bool check=args.Contains("--ui-check");
        using var single=new Mutex(true,check?null:@"Local\OpenParsecPortal.Helper",out bool first);
        using var wake=new EventWaitHandle(false,EventResetMode.AutoReset,check?null:WakeName);
        if(!first) { wake.Set(); return 0; }
        try {
            var app=new Application { ShutdownMode=ShutdownMode.OnExplicitShutdown };
            if(!check) Directory.CreateDirectory(Program.Home);
            var window=new CompanionWindow(check);
            if(check) {
                window.ValidateUi(args.Contains("--snapshots"));
                app.Shutdown();
                return 0;
            }
            var show=ThreadPool.RegisterWaitForSingleObject(wake,(_,_)=>app.Dispatcher.BeginInvoke(window.Reveal),
                null,Timeout.Infinite,false);
            app.SessionEnding+=(_,_)=>window.Cleanup();
            app.Exit+=(_,_)=>{show.Unregister(null);window.Cleanup();};
            window.replacing=args.Contains("--pair");
            window.manual=Discovery.Address(args.FirstOrDefault(a=>!a.StartsWith("--")));
            window.expandAddress=args.Contains("--address");
            bool background=args.Contains("--tray");
            window.Restart(opening:!background);
            if(background) window.EnsureTray();
            else {
                window.EnsureControls();
                window.Show();
                // Let WPF paint before constructing the WinForms context menu.
                window.Dispatcher.BeginInvoke(System.Windows.Threading.DispatcherPriority.ContextIdle,
                    new Action(window.EnsureTray));
            }
            return app.Run();
        } catch(Exception e) {
            if(check) File.WriteAllText(Path.Combine(AppContext.BaseDirectory,"ui-error.txt"),e.ToString());
            else MessageBox.Show(e.Message,AppName,MessageBoxButton.OK,MessageBoxImage.Warning);
            return 1;
        }
    }

    CompanionWindow(bool check) {
        preview=check;
        options=check?new():Options.Load();
        service=new Companion(Report,Approve);
        if(!check) {
            Publish();
            if(profiles.Pending)RestoreNow();
        }
    }

    // A sign-in launch needs the controller, tray and recovery logic only.
    void EnsureControls() {
        if(controlsReady)return;
        ApplyTheme();
        InitializeComponent();
        controlsReady=true;
        Advanced.IsExpanded=expandAddress;
        Error.Text=lastError;
        Theme.SelectedIndex=options.Theme switch { "Light"=>1, "Dark"=>2,_=>0 };
        Theme.SelectionChanged+=(_,_)=>{
            options.Theme=Theme.SelectedIndex switch {1=>"Light",2=>"Dark",_=>"System"};
            ApplyTheme(); Persist();
        };
        Extras.IsChecked=options.Extras;
        Awake.IsChecked=options.StayAwake;
        Screen.IsChecked=options.ScreenAwake;
        Wake.IsChecked=options.Wake;
        Configure.Click+=(_,_)=>{
            editor=new ProfileWindow(options,profiles,()=>state.Live,preview){Owner=this};
            if(editor.ShowDialog()==true) { Publish(); Persist(); }
            editor=null;
            RestoreButton();
        };
        Restore.Click+=(_,_)=>RestoreNow();
        foreach(var box in new[]{Extras,Awake,Screen,Wake}) box.Click+=(_,_)=>{
            options.Extras=Extras.IsChecked==true;
            options.StayAwake=Awake.IsChecked==true;
            options.ScreenAwake=Screen.IsChecked==true;
            options.Wake=Wake.IsChecked==true;
            if(!options.Extras && (activeProfile || profiles.Pending))RestoreNow();
            Publish(); ApplyExtras(); Persist();
        };
        RenderState();
        RestoreButton();
        ApplyExtras();
        StateChanged+=(_,_)=>{if(WindowState==WindowState.Minimized)ToTray();};
        Closing+=(_,e)=>{if(!exiting){e.Cancel=true;ToTray();}};
        HideButton.Click+=(_,_)=>ToTray();
        if(preview)return;
        using var key=Registry.CurrentUser.OpenSubKey(RunKey);
        Startup.IsChecked=key?.GetValue(AppName) is string;
        Startup.Click+=(_,_)=>{
            try {
                using var reg=Registry.CurrentUser.CreateSubKey(RunKey);
                if(Startup.IsChecked==true) reg.SetValue(AppName,$"\"{Environment.ProcessPath}\" --tray");
                else reg.DeleteValue(AppName,false);
            } catch(Exception e) { Error.Text=e.Message; Startup.IsChecked=Startup.IsChecked!=true; }
        };
        Retry.Click+=(_,_)=>{replacing=false;Restart();};
        Connect.Click+=(_,_)=>{
            var input=Address.Text.Trim();
            var target=Discovery.Address(input);
            if(input!="" && target==null) {Error.Text="Enter a private IPv4 address.";return;}
            manual=target;
            Advanced.IsExpanded=false;
            Restart();
        };
        Pair.Click+=(_,_)=>{
            if(MessageBox.Show(this,"On the Portal choose DualSense passthrough → Pair PC. Your existing pairing stays active until a new one is approved.",
                "Pair again",MessageBoxButton.OKCancel,MessageBoxImage.Information)!=MessageBoxResult.OK) return;
            replacing=true;
            Advanced.IsExpanded=false;
            Restart();
        };
        GetDriver.Click+=(_,_)=>{
            try { Process.Start(new ProcessStartInfo("https://github.com/vadimgrn/usbip-win2/releases/tag/v.0.9.8.1"){UseShellExecute=true}); }
            catch(Exception e) {Error.Text=e.Message;}
        };
        Accept.Click+=(_,_)=>{
            if(decision?.TrySetResult(true)==true) {
                Accept.IsEnabled=false;
                Detail.Text="Compare this code on your Portal and tap Codes match there.";
            }
        };
        Reject.Click+=(_,_)=>{replacing=false;Cancel();SetState(new("Pairing cancelled","Select Retry when ready."));};
    }

    void EnsureTray() {
        if(preview || exiting || tray!=null)return;
        var menu=new Forms.ContextMenuStrip();
        menu.Items.Add("Open Companion",null,(_,_)=>Reveal());
        trayRestore=menu.Items.Add("Restore desktop",null,(_,_)=>RestoreNow());
        RestoreButton();
        menu.Items.Add("Exit",null,(_,_)=>Quit());
        tray=new Forms.NotifyIcon { Icon=TrayIcon(), Text=AppName+" · "+state.Title, ContextMenuStrip=menu, Visible=true };
        tray.MouseClick+=(_,e)=>{if(e.Button==Forms.MouseButtons.Left)Reveal();};
        tray.BalloonTipClicked+=(_,_)=>Reveal();
        Icon=System.Windows.Interop.Imaging.CreateBitmapSourceFromHIcon(tray.Icon.Handle,Int32Rect.Empty,
            System.Windows.Media.Imaging.BitmapSizeOptions.FromEmptyOptions());
    }

    static Icon TrayIcon() {
        using var bitmap=new Bitmap(32,32);
        using var g=Graphics.FromImage(bitmap);
        g.SmoothingMode=System.Drawing.Drawing2D.SmoothingMode.AntiAlias;
        g.FillEllipse(System.Drawing.Brushes.RoyalBlue,0,0,32,32);
        using var pen=new System.Drawing.Pen(System.Drawing.Color.White,2);
        g.DrawBezier(pen,6,23,3,21,6,9,10,9);
        g.DrawLine(pen,10,9,22,9);
        g.DrawBezier(pen,22,9,26,9,29,21,26,23);
        g.DrawLines(pen,[new System.Drawing.Point(6,23),new(12,19),new(20,19),new(26,23)]);
        g.DrawLine(pen,8,14,14,14); g.DrawLine(pen,11,11,11,17);
        g.DrawLine(pen,19,15,21,15);g.DrawLine(pen,22,12,24,12);
        var raw=bitmap.GetHicon();
        try {return (Icon)System.Drawing.Icon.FromHandle(raw).Clone();} finally {DestroyIcon(raw);}
    }

#pragma warning disable WPF0001
    void ApplyTheme() => Application.Current.ThemeMode=options.Theme switch {
        "Light"=>System.Windows.ThemeMode.Light, "Dark"=>System.Windows.ThemeMode.Dark,
        _=>System.Windows.ThemeMode.System };
#pragma warning restore WPF0001

    void Persist() {
        if(preview) return;
        try { options.Save(); } catch(Exception e) {SetError("Preferences could not be saved. "+e.Message);}
    }

    // Execution state belongs to this dispatcher thread and expires with the process.
    void Publish() {
        bool share=options.Extras && options.Library;
        service.Tools.Update(options.Extras && options.Wake,share ? options.Approved : [],
            share && options.BigPicture && Artwork.SteamInstalled());
    }
    void RestoreButton() {
        bool enabled=activeProfile || (!preview && profiles.Pending);
        if(controlsReady)Restore.Visibility=enabled?Visibility.Visible:Visibility.Collapsed;
        if(trayRestore!=null)trayRestore.Enabled=enabled && editor?.IsTesting!=true;
    }
    async void RestoreNow() {
        if(preview)return;
        editor?.StopTest();
        activeProfile=false;
        generation++;
        var error=await profiles.Restore();
        SetError(error);
        RestoreButton();
    }
    async void StartProfile() {
        if(preview || !options.Extras)return;
        if(editor?.IsTesting==true) {editor.StopTest();return;}
        if(!options.Display.Active && options.Playback=="")return;
        int ticket=++generation;
        activeProfile=true;
        RestoreButton();
        var error=await profiles.Apply(options.Display,options.Playback);
        if(exiting || ticket!=generation)return;
        if(error!="") {
            activeProfile=false;
            SetError(error);
            tray?.ShowBalloonTip(6000,AppName,error,Forms.ToolTipIcon.Warning);
        }
        RestoreButton();
    }
    void ApplyExtras() {
        if(controlsReady) {
            Power.Visibility=options.Extras?Visibility.Visible:Visibility.Collapsed;
            ExtrasHelp.Text=!options.Extras ? "Controller only. Windows power settings stay unchanged."
                : state.Streaming ? "Active for this stream. Released on disconnect."
                : "Only while streaming from a paired Portal running .29 or newer.";
        }
        uint flags=options.PowerFlags(state.Streaming);
        if(!preview && power!=flags) {
            if(SetThreadExecutionState(flags)!=0) power=flags;
            else SetError("Windows could not apply the requested power state.");
        }
    }

    void SetError(string message) {
        lastError=message;
        if(controlsReady)Error.Text=message;
    }

    void SetState(LinkState next) {
        bool before=state.Streaming;
        state=next;
        if(!before && state.Streaming)StartProfile();
        if(before && !state.Streaming && activeProfile)RestoreNow();
        if(controlsReady)RenderState();
        if(tray!=null) tray.Text=AppName+" · "+next.Title;
        if(next.Live || next.Title=="Paired") replacing=false;
        ApplyExtras();
    }

    void RenderState() {
        var next=state;
        Status.Text=next.Title;
        Detail.Text=next.Detail;
        Dot.Fill=new SolidColorBrush(next.Live?System.Windows.Media.Color.FromRgb(29,174,103):
            next.Pending?System.Windows.Media.Color.FromRgb(50,143,227):System.Windows.Media.Color.FromRgb(146,155,165));
        Match.Visibility=next.Pending?Visibility.Visible:Visibility.Collapsed;
        Advanced.IsEnabled=Retry.IsEnabled=!next.Live && !next.Pending;
        GetDriver.Visibility=next.Title=="Controller driver required"?Visibility.Visible:Visibility.Collapsed;
    }

    void Report(LinkState next) => Dispatcher.BeginInvoke(()=>{
        if(!exiting && stop!=null) SetState(next);
    });

    async Task<bool> Approve(string match,CancellationToken token) {
        var response=new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
        await Dispatcher.InvokeAsync(()=>{
            if(!IsVisible || exiting || token.IsCancellationRequested) {response.TrySetResult(false);return;}
            decision=response;
            Code.Text=match;
            Accept.IsEnabled=true;
            Advanced.IsExpanded=false;
            SetState(new("Pair this Portal?","Only pair if you just started a connection. Select Pair Portal, then verify this code on your Portal.",Pending:true));
            Reveal();
        });
        return await response.Task.WaitAsync(token);
    }

    void Cancel() {
        decision?.TrySetResult(false);
        decision=null;
        var source=stop;
        stop=null;
        if(source!=null) {
            source.Cancel();
            _=worker.ContinueWith(_=>source.Dispose(),TaskScheduler.Default);
        }
        waiting=false;
    }
    void Restart(bool opening=false) {
        Cancel();
        SetError("");
        if(!opening && !IsVisible && (replacing || !service.Paired)) { waiting=true; return; }
        SetState(new("Connecting…","Checking controller support."));
        var previous=worker;
        var session=stop=new CancellationTokenSource();
        bool replace=replacing;
        var target=manual;
        worker=Task.Run(async()=>{
            await previous;
            if(!session.IsCancellationRequested) await service.Run(replace,target,session.Token);
        });
    }
    void Reveal() {
        if(exiting) return;
        EnsureControls();
        Show();
        WindowState=WindowState.Normal;
        if(!preview) Activate();
        if(waiting) Restart();
    }
    void ToTray() {
        EnsureTray();
        Hide();
        if(!preview && (state.Pending || replacing || !service.Paired)) {Cancel();waiting=true;}
        if(!options.TrayHintShown && tray!=null) {
            tray.ShowBalloonTip(6000,AppName,"Running in the background. Click the controller icon to reopen, or right-click it to exit.",Forms.ToolTipIcon.Info);
            options.TrayHintShown=true;
            Persist();
        }
    }
    void Cleanup() {
        if(exiting) return;
        exiting=true;
        Cancel();
        editor?.StopTest();
        if(!preview && (activeProfile || profiles.Pending || editor?.IsTesting==true))profiles.Restore().Wait(4500);
        if(power!=0x80000000) SetThreadExecutionState(0x80000000);
        if(tray!=null) {tray.Visible=false;tray.ContextMenuStrip?.Dispose();tray.Icon?.Dispose();tray.Dispose();}
    }
    async void Quit() {
        Cleanup();
        Hide();
        await Task.WhenAny(worker,Task.Delay(2200));
        Application.Current.Shutdown();
    }

    void ValidateUi(bool screenshots) {
        // Deliver background events before the first reveal, without a driver.
        SetState(new("Paired and ready","Waiting for a stream."));
        SetError("Test message");
        if(controlsReady || IsVisible)throw new InvalidOperationException("Unexpected tray UI load");
        EnsureControls();
        if(Status.Text!=state.Title || Error.Text!="Test message")throw new InvalidOperationException("Tray state");
        SetError("");
        WindowStartupLocation=WindowStartupLocation.Manual;
        WindowStyle=WindowStyle.None;
        Left=-30000;
        Top=-30000;
        ShowActivated=ShowInTaskbar=false;
        Height=599;
        Show();
        foreach(var theme in new[]{1,2}) {
            Theme.SelectedIndex=theme;
            // The system compositor normally supplies the backdrop.
            Background=new SolidColorBrush(theme==1?System.Windows.Media.Color.FromRgb(245,245,245):
                System.Windows.Media.Color.FromRgb(33,33,33));
            Extras.IsChecked=options.Extras=false;
            ApplyExtras();
            Code.Text="1234 ABCD 5678";
            SetState(new("Pair this Portal?","Check this code on your Portal.",Pending:true));
            void Snapshot(string page) {
                UpdateLayout();
                Dispatcher.Invoke(()=>{},System.Windows.Threading.DispatcherPriority.ContextIdle);
                if(!screenshots)return;
                var target=new System.Windows.Media.Imaging.RenderTargetBitmap(508,599,96,96,PixelFormats.Pbgra32);
                target.Render(this);
                var png=new System.Windows.Media.Imaging.PngBitmapEncoder();
                png.Frames.Add(System.Windows.Media.Imaging.BitmapFrame.Create(target));
                using var file=File.Create(Path.Combine(AppContext.BaseDirectory,$"ui-{page}-{theme}.png"));
                png.Save(file);
            }
            Snapshot("pair");
            if(Match.Visibility!=Visibility.Visible || Power.Visibility!=Visibility.Collapsed || Retry.IsEnabled)
                throw new InvalidOperationException("Pair page");
            Extras.IsChecked=options.Extras=true;
            SetState(new("Streaming","DualSense over USB/IP  ·  Connected",true,true));
            Snapshot("stream");
            if(Match.Visibility!=Visibility.Collapsed || Retry.IsEnabled) throw new InvalidOperationException("Live page");

            Extras.IsChecked=options.Extras=false;
            ApplyExtras();
            SetState(new("Looking for a Portal","Start a stream to this PC in OpenParsec. Both devices need the same private network."));
            Snapshot("ready");
        }
        options.Approved=[new("Steam","1","Drift Circuit"),new("Epic","2","Skyward"),new("GOG","3","The Lost Signal")];
        options.Library=true;
        var profile=new ProfileWindow(options,profiles,()=>false,true){
            ShowInTaskbar=false,ShowActivated=false,WindowStartupLocation=WindowStartupLocation.Manual,
            Left=-30000,Top=-30000};
        profile.Show();
        profile.UpdateLayout();
        if(profile.Projection.Items.Count==0 || profile.Audio.Items.Count==0)throw new Exception("Profile lists");
        if(screenshots) {
            profile.Background=Background;
            for(int i=0;i<2;i++) {
                profile.Pages.SelectedIndex=i;
                profile.UpdateLayout();
                Dispatcher.Invoke(()=>{},System.Windows.Threading.DispatcherPriority.ContextIdle);
                var target=new System.Windows.Media.Imaging.RenderTargetBitmap((int)profile.ActualWidth,(int)profile.ActualHeight,96,96,PixelFormats.Pbgra32);
                target.Render(profile);
                var png=new System.Windows.Media.Imaging.PngBitmapEncoder();
                png.Frames.Add(System.Windows.Media.Imaging.BitmapFrame.Create(target));
                using var file=File.Create(Path.Combine(AppContext.BaseDirectory,$"ui-profile-{i}.png"));
                png.Save(file);
            }
        }
        profile.Close();
        Close();
        if(IsVisible) throw new InvalidOperationException("Close to tray");
        Reveal();
        if(!IsVisible) throw new InvalidOperationException("Show from tray");
        WindowState=WindowState.Minimized;
        if(IsVisible) throw new InvalidOperationException("Minimize to tray");
        exiting=true;
    }
}
