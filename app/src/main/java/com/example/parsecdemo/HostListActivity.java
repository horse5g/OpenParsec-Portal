package com.example.parsecdemo;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import java.util.*;
import static com.example.parsecdemo.ConsoleUi.*;
import static com.example.parsecdemo.ConsoleUi.Tile.*;

public class HostListActivity extends AppCompatActivity {
    public static final String EXTRA_PEER_ID = "peer_id", EXTRA_HOST_NAME = "host_name";
    static final String EXTRA_GAME="launch_game";
    private static final int COMPUTERS=0,GAMES=1,FRIENDS=2;
    private int section;
    private TextView gamesTab;
    private GameLibraryPanel games;
    private HomeLibrary sync;
    private HomeLibrary.Shelf shelfData;
    private boolean foreground,checkedOnline;
    private String checkedPeer="",libraryNote="";
    private String sessionId;
    private Settings settings;
    private FrameLayout root, settingsOverlay;
    private FlowBackdrop backdrop;
    private LinearLayout layout, footer, lounge, rail, hero, people, top;
    private HomeRail shelf;
    private ScrollView social;
    private TextView computers, friends, state, name, detail, action, count;
    private TextView more;
    private View sweep;
    private boolean resting;
    private final Runnable idleTimer=this::rest;
    private void rest(){
        if(foreground && settingsOverlay==null && Sheet.current(this)==null && hasWindowFocus() && settings.idleFade()
                && !getSystemService(android.view.accessibility.AccessibilityManager.class).isEnabled()){
            resting=true;
            quiet(footer,true);
            if(section==COMPUTERS && selected<hosts.size() && hosts.get(selected).online && !hosts.get(selected).peerId.isEmpty()){
                quiet(detail,true);quiet(state,true);
            }
            if(section==GAMES)games.idle(true);
        }
    }
    private ImageView refresh;
    private final Map<String,Integer> pcColors=new HashMap<>();
    private final ArrayList<Tile> tiles=new ArrayList<>();
    private List<ParsecApi.Host> hosts=Collections.emptyList();
    private boolean socialOpen, loadedFriends, busy, loadingFriends;
    private String error, refreshed="";
    private int selected, side;
    private float unit;
    private Runnable primary;
    private View beforeSettings;

    private int d(float n) {return Math.round(n*unit);}
    private TextView label(String s,float size,int color) {
        TextView t=text(this,s,size,color);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,d(size));
        return t;
    }
    private LinearLayout row() {
        LinearLayout l=new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL); l.setClipChildren(false); l.setClipToPadding(false);
        return l;
    }
    private LinearLayout column() {
        LinearLayout l=row(); l.setOrientation(LinearLayout.VERTICAL); l.setGravity(Gravity.START);
        return l;
    }
    private void gap(LinearLayout l,float size) {
        l.addView(new Space(this),l.getOrientation()==LinearLayout.VERTICAL?1:d(size),
                l.getOrientation()==LinearLayout.VERTICAL?d(size):1);
    }
    private void spacer(LinearLayout l) { l.addView(new Space(this),new LinearLayout.LayoutParams(0,0,1)); }
    private void shoulder(int code) {
        View icon=new KbmButtonIcon(this,code);
        icon.setAlpha(.62f);
        top.addView(icon,d(24),d(24));
    }
    private ImageView topButton(int res,String label,Runnable action) {
        // The rail and header use the screen's proportions, even on high-density displays.
        ImageView v=icon(this,res,0,label,action);
        int p=d(11);
        v.setPadding(p,p,p,p);
        top.addView(v,d(44),d(44));
        return v;
    }
    private TextView tab(String title,int page) {
        TextView v=new TextView(this);
        v.setShadowLayer(d(3),0,d(1),0x99000000);
        v.setText(title);
        v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,d(19));
        v.setGravity(Gravity.CENTER);
        interactive(v); v.setBackground(states(this,0,10));
        v.setSoundEffectsEnabled(false);
        v.setOnClickListener(b->{MenuFeedback.play(this,MenuFeedback.Cue.PAGE);switchTab(page);});
        top.addView(v,d(page==COMPUTERS?128:page==GAMES?89:96),d(44));
        return v;
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        sessionId=getIntent().getStringExtra(LoginActivity.EXTRA_SESSION_ID);
        settings=new Settings(this);
        android.util.DisplayMetrics m=getResources().getDisplayMetrics();
        unit=Math.min(m.heightPixels/590f,m.widthPixels/670f);
        side=Math.round(m.widthPixels*.09f);
        root=scene(this,false);
        backdrop=(FlowBackdrop)root.getChildAt(0);
        layout=column();
        sweep=new View(this);
        sweep.setVisibility(View.INVISIBLE);
        sweep.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x00e4f2ff,0x15e4f2ff,0x00e4f2ff}));
        root.addView(sweep,m.widthPixels/2,F);
        root.addView(layout,F,F);
        gap(layout,11);
        top=row();
        int inset=Math.min(d(50),Math.round(m.widthPixels*.048f));
        top.setPadding(inset-d(33),0,inset,0);
        shoulder(KbmButtonIcon.L1);
        gap(top,5);
        computers=tab("Computers",COMPUTERS);
        gap(top,14); gamesTab=tab("Games",GAMES);
        gap(top,14); friends=tab("Friends",FRIENDS);
        gap(top,5);
        shoulder(KbmButtonIcon.R1);
        spacer(top);
        refresh=topButton(R.drawable.ic_refresh,"Refresh",this::reload);
        gap(top,10);
        topButton(R.drawable.ic_settings,"Settings",()->openSettings(0));
        gap(top,10);
        topButton(R.drawable.ic_logout,"Log out",this::confirmLogout);
        if(m.widthPixels>=d(850)){
            gap(top,18);
            top.addView(new ConsoleStatus(this,Math.min(unit,m.density)),W,d(44));
        }
        layout.addView(top,F,d(46));
        FrameLayout body=new FrameLayout(this);
        layout.addView(body,new LinearLayout.LayoutParams(F,0,1));
        lounge=column(); body.addView(lounge,F,F);
        shelf=new HomeRail(this,unit,side,false);
        rail=shelf.row;
        lounge.addView(shelf,F,shelf.railHeight());
        spacer(lounge);
        hero=column(); hero.setPadding(side,0,side,0);
        state=label("",15,SOFT);
        state.setLetterSpacing(.045f);
        hero.addView(state,W,d(27));
        name=label("",43,WHITE); name.setSingleLine(); name.setEllipsize(TextUtils.TruncateAt.END);
        name.setTypeface(Typeface.create("sans-serif-light",0));
        name.setAutoSizeTextTypeUniformWithConfiguration(d(22),d(43),2,android.util.TypedValue.COMPLEX_UNIT_PX);
        name.setShadowLayer(d(8),0,d(2),0x66000614);
        hero.addView(name,Math.min(m.widthPixels-side*2,d(656)),d(65));
        detail=label("",16,0xffd3dff2); detail.setMaxLines(2);
        hero.addView(detail,Math.min(m.widthPixels-side*2,d(620)),d(40));
        gap(hero,21);
        LinearLayout buttons=row();
        action=pill(this,"Connect",()->{if(primary!=null) primary.run();});
        action.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,d(17));
        homeButton(action);
        buttons.addView(action,d(202),d(46)); gap(buttons,12);
        more=label("•••",15,WHITE);
        more.setGravity(Gravity.CENTER);
        more.setLetterSpacing(.1f);
        more.setContentDescription("Computer details");
        interactive(more);
        MenuFeedback.click(more,this::hostDetails);
        more.setBackground(states(this,0x32ffffff,50));
        buttons.addView(more,d(46),d(46)); hero.addView(buttons,F,d(51));
        lounge.addView(hero,F,W);
        gap(lounge,85);
        games=new GameLibraryPanel(this,backdrop,unit,side,new GameLibraryPanel.Actions(){
            public void computers(){switchTab(COMPUTERS);}
            public void bind(){bindLibrary();}
            public void start(String key) {
                ParsecApi.Host h=chosenPc();
                if(h==null || shelfData==null || !shelfData.peer.equals(h.peerId))return;
                if(!h.online){wake(h.peerId);return;}
                if(HomeLibrary.DESKTOP.equals(key)) connectTo(h);
                else if(HomeLibrary.bound(HostListActivity.this,h.peerId) && settings.physicalController())
                    connectTo(h,key);
                else Toast.makeText(HostListActivity.this,"Enable Built-in controller and Companion for this PC.",Toast.LENGTH_LONG).show();
            }
        });
        games.setVisibility(View.GONE);
        root.addView(games.wall,1,new FrameLayout.LayoutParams(F,F));
        body.addView(games,F,F);
        social=new ScrollView(this); social.setVisibility(View.GONE);
        social.setVerticalScrollBarEnabled(false);
        people=column(); people.setPadding(side,d(36),side,d(70));
        social.addView(people,F,W); body.addView(social,F,F);
        footer=row(); footer.setPadding(side,0,side,d(16));
        ImageView logo=icon(this,R.drawable.parsec_logo,0,"OpenParsec",null);
        footer.addView(logo,d(29),d(29)); gap(footer,7);
        footer.addView(label("OpenParsec",16,WHITE),W,W);
        gap(footer,19); count=label("",13,SOFT);
        footer.addView(count,W,W);
        spacer(footer);
        if(m.widthPixels>=d(800)) {
            footer.addView(controlHint(this,"Refresh",KbmButtonIcon.SQUARE));
            footer.addView(controlHint(this,"Settings",KbmButtonIcon.TRIANGLE));
        }
        footer.addView(controlHint(this,"Select",KbmButtonIcon.CROSS));
        footer.addView(controlHint(this,"Back",KbmButtonIcon.CIRCLE));
        logo.setAlpha(.84f);
        body.addView(footer,new FrameLayout.LayoutParams(F,d(56),Gravity.BOTTOM));
        setContentView(root);
        intro(top);appear(footer);glide(shelf,1);
        styleTabs();
        getOnBackPressedDispatcher().addCallback(this,new androidx.activity.OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if(Sheet.current(HostListActivity.this)!=null) Sheet.current(HostListActivity.this).dismiss();
                else if(settingsOverlay!=null) closeSettings();
                else if(section!=COMPUTERS) switchTab(COMPUTERS);
                else if(!tiles.isEmpty() && !tiles.get(selected).isFocused()) tiles.get(selected).requestFocusFromTouch();
                else {finish();overridePendingTransition(android.R.anim.fade_in,android.R.anim.fade_out);}
            }
        });
        if(sessionId!=null && !sessionId.isEmpty()) loadHosts();
        else showHosts(Collections.emptyList());
    }

    private void styleTabs() {
        TextView[] tabs={computers,gamesTab,friends};
        for(int i=0;i<tabs.length;i++) {
            tabs[i].invalidate();
            tabs[i].setTextColor(WHITE);
            tabs[i].animate().alpha(section==i?1:.66f).setDuration(190).start();
            tabs[i].setTypeface(Typeface.create(section==i?"sans-serif-medium":"sans-serif-light",0));
        }
    }
    private void switchTab(int page) {
        if(page==GAMES && hosts.isEmpty()) {
            Toast.makeText(this,"Select a computer first.",Toast.LENGTH_SHORT).show();
            return;
        }
        if(page==GAMES && selected>=hosts.size())select(0);
        int direction=Integer.compare(page,section);
        if(direction!=0)leavePage(socialOpen?social:section==GAMES?games:lounge,direction);
        section=page;
        socialOpen=page==FRIENDS;
        styleTabs();
        View incoming=socialOpen?social:page==GAMES?games:lounge;
        incoming.clearAnimation();
        incoming.setVisibility(View.VISIBLE);
        if(page==GAMES)leavePage(footer,1);
        else if(footer.getVisibility()!=View.VISIBLE) {
            footer.clearAnimation();footer.setVisibility(View.VISIBLE);appear(footer);
        }
        games.setActive(page==GAMES);
        if(socialOpen) {
            backdrop.tone(.88f);
            if(!loadedFriends)loadFriends();
            friends.requestFocusFromTouch();
        } else if(page==GAMES) {
            backdrop.tone(.34f);
            refreshLibrary(sync==null && !libraryNote.isEmpty());
            renderGames(true);
        } else if(!tiles.isEmpty()) {
            tiles.get(selected).requestFocusFromTouch();
            present();
            computerCount();
        }
        if(direction!=0){
            backdrop.shift(direction);
            if(settings.menuMotion() && android.animation.ValueAnimator.areAnimatorsEnabled()){
                sweep.animate().cancel();
                sweep.setVisibility(View.VISIBLE);
                int distance=direction*root.getWidth()*2;
                sweep.setTranslationX(-distance);
                sweep.animate().translationX(distance).setDuration(710)
                        .setInterpolator(new android.view.animation.LinearInterpolator())
                        .withEndAction(()->sweep.setVisibility(View.INVISIBLE)).start();
            }
            if(socialOpen)enter(social,direction);
            else if(page==GAMES)games.arrive(direction);
            else {glide(shelf,direction);revealDetails(hero,direction);}
        }
    }
    private void computerCount(){
        count.setText(hosts.isEmpty()?"":hosts.size()+(hosts.size()==1?" computer":" computers"));
    }
    private ParsecApi.Host chosenPc(){return selected<hosts.size()?hosts.get(selected):null;}
    private void cancelSync() {
        if(sync!=null)sync.close();
        sync=null;
    }
    private void bindLibrary() {
        ParsecApi.Host h=chosenPc();
        if(h==null)return;
        new Sheet(this).prompt("Link "+title(h)+"?","Confirm that this is the PC running your paired Companion. Games will start on that PC.",null,
            "Link PC",()->{
                if(chosenPc()!=h || !DualSenseLink.permitted(this,h.peerId))return;
                android.content.SharedPreferences.Editor change=DualSenseLink.prefs(this).edit();
                HomeLibrary.reset(change);
                change.putString("libraryPeer",h.peerId).apply();
                refreshLibrary(true);
                renderGames(true);
            });
    }
    private void refreshLibrary(boolean force) {
        ParsecApi.Host h=chosenPc();
        if(h==null || !foreground) return;
        String id=h.peerId;
        if(!force && checkedPeer.equals(id) && shelfData!=null && checkedOnline==h.online)return;
        cancelSync();
        checkedPeer=id;
        checkedOnline=h.online;
        shelfData=HomeLibrary.cached(this,id);
        libraryNote="";
        String candidate=HomeLibrary.candidate(this,h,hosts);
        if(!HomeLibrary.bound(this,id) && candidate.isEmpty()) {
            libraryNote="Share games from OpenParsec Companion on your PC.";
            return;
        }
        if(!h.online || sessionId==null)return;
        libraryNote=shelfData.populated()?"":"Checking Companion…";
        HomeLibrary.Callback update=result->{
            if(!foreground || !id.equals(checkedPeer) || !HomeLibrary.bound(this,id))return;
            if(result!=null)shelfData=result;
            libraryNote=result==null?"Companion unavailable. Open it on this PC and refresh.":
                    shelfData.populated()?"":"Select games in Companion and enable sharing.";
            if(section==GAMES)renderGames(settingsOverlay==null && Sheet.current(this)==null && games.railFocused());
            else if(section==COMPUTERS)present();
        };
        sync=new HomeLibrary(this,id,candidate,result->{
            sync=null;
            if(result==null) {
                if(HomeLibrary.bound(this,id))update.done(null);
                else if(foreground && checkedPeer.equals(id)){
                    libraryNote="Confirm this PC to link the shared library.";
                    if(section==GAMES)renderGames(games.railFocused());
                }
            }
        },update,games::artReady);
    }
    private void renderGames(boolean focus) {
        ParsecApi.Host h=chosenPc();
        if(h==null || shelfData==null)return;
        int n=shelfData.titles.size();
        count.setText(n+(n==1?" game":" games"));
        games.show(shelfData,title(h),h.online,libraryNote,focus);
    }
    private void addTile(int type,int index,boolean live,String title) {
        int pos=tiles.size();
        int color=type==PC?pcColors.computeIfAbsent(hosts.get(index).peerId,key->pcColors.size()):index;
        Tile tile=new Tile(this,type,color,live);
        tile.accent=settings.palette().light;
        tile.setContentDescription(title);
        tile.setOnFocusChangeListener((v,f)->{if(f) select(pos);});
        MenuFeedback.click(tile,()->{
            boolean activate=pos==selected;
            if(!activate) { select(pos); tile.requestFocusFromTouch(); }
            if(type==PC) {
                promote(hosts.get(pos));
                if(!activate && sync==null && !libraryNote.isEmpty())refreshLibrary(true);
            }
            if(activate && primary!=null) primary.run();
        });
        shelf.addCard(tile);
        tiles.add(tile);
    }
    private void select(int index) {
        if(index<0 || index>=tiles.size()) return;
        if(index!=selected) {
            int direction=Integer.compare(index,selected);
            tiles.get(selected).setSelected(false);
            selected=index;
            tiles.get(index).setSelected(true);
            shelf.position(index,true);
            present();revealDetails(hero,direction);
        }
    }
    private String title(ParsecApi.Host h) { return h.name.isEmpty()?"Unnamed PC":h.name; }

    private void promote(ParsecApi.Host host) {
        if(TextUtils.isEmpty(host.peerId)) return;
        settings.touchPeer(host.peerId);
        if(selected!=0) {
            // Capture visual positions, including any move interrupted by a second tap.
            Map<String,HomeRail.Pose> previous=new HashMap<>();
            if(section==COMPUTERS && rail.isLaidOut() && android.animation.ValueAnimator.areAnimatorsEnabled()){
                for(int i=0;i<hosts.size();i++)
                    previous.put(hosts.get(i).peerId,shelf.pose(tiles.get(i)));
            }
            showHosts(hosts);
            if(previous.isEmpty())return;
            Tile promoted=tiles.get(0);
            androidx.core.view.OneShotPreDrawListener.add(rail,()->{
                if(section!=COMPUTERS || selected!=0 || promoted!=tiles.get(0))return;
                for(int i=0;i<hosts.size();i++){
                    HomeRail.Pose pose=previous.get(hosts.get(i).peerId);
                    if(pose!=null)shelf.restore(i,pose);
                }
                shelf.position(0,true);
                android.animation.ObjectAnimator.ofFloat(promoted,View.TRANSLATION_Y,0,-d(4),0)
                        .setDuration(330).start();
            });
        }
    }

    void showHosts(List<ParsecApi.Host> list) {
        String previous=selected<hosts.size()?hosts.get(selected).peerId:null;
        hosts=new ArrayList<>(list);
        List<String> recent=settings.recentPeers();
        hosts.sort(Comparator.comparingInt((ParsecApi.Host h)->{
            int rank=recent.indexOf(h.peerId);
            return rank<0?recent.size():rank;
        }).thenComparing(h->!h.online));
        selected=0;
        shelf.reset();tiles.clear();
        for(int i=0;i<hosts.size();i++) {
            ParsecApi.Host h=hosts.get(i);
            if(h.peerId.equals(previous)) selected=i;
            addTile(PC,i,h.online,title(h)+(h.online?", online":", offline"));
        }
        if(hosts.isEmpty()) addTile(RETRY,0,false,"Refresh computers");
        addTile(PAD,0,false,"Test controller");
        addTile(LINK,0,false,"DualSense passthrough");
        addTile(GRAPHICS,0,false,"Stream settings");
        Tile chosen=tiles.get(selected);
        chosen.setSelected(true);
        shelf.position(selected,false);
        androidx.core.view.OneShotPreDrawListener.add(rail,()->{
            if(tiles.get(selected)==chosen)shelf.position(selected,false);
        });
        if(section==GAMES && hosts.isEmpty())switchTab(COMPUTERS);
        if(section==COMPUTERS) {
            present();revealDetails(hero,0);
            if(settingsOverlay==null && Sheet.current(this)==null) {
                Tile target=tiles.get(selected);
                target.requestFocusFromTouch();
                // The old focused row may disappear during layout. Keep focus on the
                // replacement tile unless the user has already moved elsewhere.
                target.post(()->{
                    if(section==COMPUTERS && settingsOverlay==null && Sheet.current(this)==null &&
                            target.isShown() && target==tiles.get(selected) &&
                            (getCurrentFocus()==null || getCurrentFocus()==computers))target.requestFocusFromTouch();
                });
            }
        }
        if(section==GAMES) {refreshLibrary(false);renderGames(settingsOverlay==null);}
        else computerCount();
    }
    private void present() {
        if(tiles.isEmpty()||section!=COMPUTERS) return;
        Tile t=tiles.get(selected);
        backdrop.tone(t.kind==LINK?.15f:t.kind==GRAPHICS?1f:t.kind==PAD?.58f:
                t.kind==PC && t.variant%3!=0?.6f:0);
        more.setVisibility(t.kind==PC?View.VISIBLE:View.GONE);
        detail.setCompoundDrawablesRelative(null,null,null,null);
        state.setTextColor(SOFT);
        switch(t.kind) {
            case PC:
                ParsecApi.Host h=hosts.get(selected);
                boolean ready=h.online && !h.peerId.isEmpty();
                state.setTextColor(ready?0xff8ef2c2:SOFT);
                state.setText(ready?"●   Online":h.online?"●   Unavailable":"●   Offline");
                name.setText(title(h));
                if(ready)streamInfo(detail,settings);
                else detail.setText("Check that Parsec is running on this computer.");
                boolean canWake=!h.online && HostExtras.saved(this,h.peerId);
                if(canWake)detail.setText("Send a wake request over your local network.");
                refreshLibrary(false);
                boolean browse=ready && settings.physicalController() && shelfData!=null && shelfData.peer.equals(h.peerId) && shelfData.populated();
                action.setText(browse?"Browse games":ready?"Connect":canWake?"Wake PC":"Refresh");
                primary=browse?()->switchTab(GAMES):ready?()->connectTo(h):canWake?()->wake(h.peerId):this::loadHosts;
                break;
            case PAD:
                state.setText("Controller"); name.setText("Test controller");
                detail.setText("Check the buttons, sticks and triggers on this device.");
                action.setText("Start test");
                primary=()->startActivity(new Intent(this,ControllerCheckActivity.class));
                break;
            case LINK:
                state.setText(DualSenseLink.enabled(this)?"Paired":"Controller");
                name.setText("DualSense passthrough");
                detail.setText("Pair a Windows PC for adaptive triggers in supported games.");
                action.setText(DualSenseLink.enabled(this)?"Manage":"Pair PC");
                primary=()->startActivity(new Intent(this,DualSenseActivity.class));
                break;
            case GRAPHICS:
                state.setText("Settings"); name.setText("Stream settings");
                detail.setText("Adjust resolution, refresh rate and video decoding.");
                action.setText("Open settings"); primary=()->openSettings(2);break;
            default:
                state.setText("Computers");
                name.setText(busy?"Finding computers…":error!=null?"Couldn’t refresh":"No computers found");
                detail.setText(busy?"":error!=null?"Check your network connection and try again.":"Sign in to Parsec on your PC and enable hosting.");
                action.setText("Refresh"); primary=this::loadHosts;
        }
        shelf.caption(t.kind==PC?"PC":"",name.getText().toString());
        action.setEnabled(!busy || t.kind!=RETRY); action.setAlpha(action.isEnabled()?1:.5f);
    }
    private long lastWake=-10000;
    private void wake(String peer) {
        long now=SystemClock.elapsedRealtime();
        if(now-lastWake<5000)return;
        lastWake=now;
        Context app=getApplicationContext();
        new Thread(()->{
            boolean sent=HostExtras.wake(app,peer);
            runOnUiThread(()->{
                if(isDestroyed() || isFinishing())return;
                Toast.makeText(this,sent?"Wake request sent. Checking again shortly…":
                        "Check that the Portal is on your PC’s local network.",Toast.LENGTH_SHORT).show();
                if(sent)root.postDelayed(()->{
                    if(!isDestroyed() && !isFinishing() && hasWindowFocus() && !socialOpen)loadHosts();
                },8000);
            });
        },"PortalWake").start();
    }
    private void hostDetails() {
        if(selected>=hosts.size()) return;
        ParsecApi.Host h=hosts.get(selected);
        Sheet dialog=new Sheet(this);
        LinearLayout body=column();
        body.setPadding(d(32),d(28),d(32),d(28));
        body.setBackground(panel(this));
        TextView title=label(title(h),25,WHITE);
        title.setMaxLines(2); title.setEllipsize(TextUtils.TruncateAt.END);
        body.addView(title,F,W); gap(body,12);
        if(!h.userName.isEmpty()) {body.addView(label("Owner   "+h.userName,16,SOFT));gap(body,7);}
        if(!refreshed.isEmpty()) {body.addView(label("Last checked   "+refreshed,15,SOFT));gap(body,7);}
        gap(body,15);
        if(HostExtras.saved(this,h.peerId)) {
            TextView remove=pill(this,"Forget wake address",()->{
                HostExtras.forget(DualSenseLink.prefs(this));dialog.dismiss();present();
            });
            body.addView(remove,F,d(46));gap(body,8);
        }
        TextView edit=pill(this,"Stream settings",()->{dialog.dismiss();openSettings(2);});
        body.addView(edit,F,d(46));
        gap(body,8);
        TextView close=label("Close",16,WHITE);
        close.setGravity(Gravity.CENTER); close.setBackground(states(this,0x16ffffff,34));
        interactive(close);MenuFeedback.click(close,dialog::dismiss);
        body.addView(close,F,d(46));
        dialog.show(body,d(410),edit);
    }
    private void reload() {
        if(socialOpen)loadFriends();
        else {
            refreshLibrary(true);
            if(section==GAMES)renderGames(true);
            loadHosts();
        }
    }
    private void loadHosts() {
        if(busy || sessionId==null) return;
        busy=true; error=null;
        if(tiles.isEmpty()) showHosts(Collections.emptyList());
        else present();
        refresh.animate().rotationBy(360).setDuration(550).start();
        new AsyncTask<Void,Void,List<ParsecApi.Host>>() {
            Exception failure;
            protected List<ParsecApi.Host> doInBackground(Void... v) {
                try {return ParsecApi.listHosts(sessionId);}
                catch(Exception ex){failure=ex;return null;}
            }
            protected void onPostExecute(List<ParsecApi.Host> result) {
                if(isDestroyed() || isFinishing()) return;
                busy=false;
                if(looksLikeAuthFailure(failure)) {
                    clearLibrary();
                    HostExtras.forget(DualSenseLink.prefs(HostListActivity.this));
                    settings.clearSession();
                    startActivity(new Intent(HostListActivity.this,LoginActivity.class)
                        .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_NEW_TASK));
                    finish(); return;
                }
                if(result==null) {
                    error="Couldn’t refresh computers";
                    if(!hosts.isEmpty()) { Toast.makeText(HostListActivity.this,error,Toast.LENGTH_SHORT).show(); return; }
                    result=Collections.emptyList();
                } else refreshed=android.text.format.DateFormat.getTimeFormat(HostListActivity.this).format(new Date());
                showHosts(result);
                refresh.setContentDescription(refreshed.isEmpty()?"Refresh":"Refresh, last checked "+refreshed);
            }
        }.execute();
    }

    private void person(String display,int id,boolean self) {
        LinearLayout r=row(); r.setPadding(d(15),0,d(15),0);
        r.setFocusable(true); r.setBackground(states(this,0x350b162b,11));
        r.setDefaultFocusHighlightEnabled(false);
        ImageView avatar=new ImageView(this);
        avatar.setBackground(shape(this,0xff4c6288,50,0)); avatar.setClipToOutline(true);
        AvatarLoader.into(avatar,ParsecApi.avatarUrl(id),R.drawable.parsec_logo);
        r.addView(avatar,d(44),d(44)); gap(r,19);
        TextView n=label((display==null || display.isEmpty()?"User":display)+"  #"+id,17,WHITE);
        n.setSingleLine(); n.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(n,new LinearLayout.LayoutParams(0,W,1));
        if(self) r.addView(label("You",14,BLUE));
        people.addView(r,d(510),d(66)); gap(people,5);
    }
    private void loadFriends() {
        if(loadingFriends || sessionId==null)return;
        loadingFriends=true;
        people.removeAllViews();
        people.addView(label("Loading friends…",23,WHITE));
        new AsyncTask<Void,Void,Void>() {
            ParsecApi.SelfUser self;
            List<ParsecApi.Friend> list;
            protected Void doInBackground(Void... v) {
                try {self=ParsecApi.getSelfInfo(sessionId);} catch(Exception ignored){}
                try {list=ParsecApi.listFriends(sessionId);} catch(Exception ignored){}
                return null;
            }
            protected void onPostExecute(Void v) {
                if(isDestroyed()||isFinishing())return;
                loadingFriends=false;loadedFriends=list!=null;
                people.removeAllViews();social.scrollTo(0,0);
                people.addView(label(list==null?"Couldn’t load friends":"Friends  ·  "+list.size(),26,WHITE));
                gap(people,20);
                if(self!=null) person(self.name,self.id,true);
                if(list==null) people.addView(pill(HostListActivity.this,"Try again",HostListActivity.this::loadFriends),d(180),d(48));
                else for(ParsecApi.Friend f:list) person(f.userName,f.userId,false);
                appear(people);
            }
        }.execute();
    }

    @Override public void onUserInteraction(){
        super.onUserInteraction();
        resetIdle();
    }
    private void resetIdle(){
        if(root==null || !foreground)return;
        root.removeCallbacks(idleTimer);
        if(resting){
            resting=false;
            quiet(footer,false);quiet(state,false);quiet(detail,false);
            games.idle(false);
        }
        if(settingsOverlay==null)root.postDelayed(idleTimer,8000);
    }
    @Override protected void onResume() {
        super.onResume();
        foreground=true;resetIdle();
        refreshTheme();
        checkedPeer="";
        refreshLibrary(true);
        if(section==GAMES)renderGames(settingsOverlay==null);
        else present();
    }
    @Override protected void onPause() {
        foreground=false;
        if(root!=null)root.removeCallbacks(idleTimer);
        cancelSync();
        super.onPause();
    }
    @Override protected void onDestroy() {
        cancelSync();
        if(games!=null)games.release();
        super.onDestroy();
    }
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if(focus){immersive(this);resetIdle();}
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        // Home handles most controller keys before Activity.dispatchKeyEvent can report them.
        if(e.getAction()==KeyEvent.ACTION_DOWN)resetIdle();
        MenuFeedback.key(this,e);
        if(Sheet.handle(this,e))return true;
        int k=e.getKeyCode();
        boolean down=e.getAction()==KeyEvent.ACTION_DOWN;
        if(k==KeyEvent.KEYCODE_BUTTON_B) {
            if(down && e.getRepeatCount()==0) getOnBackPressedDispatcher().onBackPressed();
            return true;
        }
        if(k==KeyEvent.KEYCODE_BUTTON_A) {
            if(down && e.getRepeatCount()==0) {
                if(getCurrentFocus()!=null) getCurrentFocus().performClick();
                else if(settingsOverlay==null && !socialOpen && !tiles.isEmpty()) tiles.get(selected).requestFocusFromTouch();
            }
            return true;
        }
        if(settingsOverlay==null) {
            if(k==KeyEvent.KEYCODE_BUTTON_X || k==KeyEvent.KEYCODE_BUTTON_Y) {
                if(down && e.getRepeatCount()==0) {
                    if(k==KeyEvent.KEYCODE_BUTTON_Y)openSettings(0);
                    else if(!busy)reload();
                }
                return true;
            }
            if(k==KeyEvent.KEYCODE_BUTTON_L1 || k==KeyEvent.KEYCODE_BUTTON_R1) {
                if(down && e.getRepeatCount()==0) switchTab(Math.max(0,Math.min(2,section+(k==KeyEvent.KEYCODE_BUTTON_R1?1:-1))));
                return true;
            }
            if(section==GAMES && down && games.key(k,getCurrentFocus(),gamesTab))return true;
            if(section==COMPUTERS && !tiles.isEmpty() && down) {
                View f=getCurrentFocus();
                if(f==null) {tiles.get(selected).requestFocusFromTouch();return true;}
                if(f instanceof Tile) {
                    if(k==KeyEvent.KEYCODE_DPAD_LEFT || k==KeyEvent.KEYCODE_DPAD_RIGHT){
                        int next=selected+(k==KeyEvent.KEYCODE_DPAD_LEFT?-1:1);
                        if(next>=0 && next<tiles.size())tiles.get(next).requestFocusFromTouch();
                        return true;
                    }
                    if(k==KeyEvent.KEYCODE_DPAD_DOWN) {action.requestFocusFromTouch();return true;}
                    if(k==KeyEvent.KEYCODE_DPAD_UP) {computers.requestFocusFromTouch();return true;}
                } else if((f==action || f==more) && k==KeyEvent.KEYCODE_DPAD_UP
                        || f!=null && f.getParent()==top && k==KeyEvent.KEYCODE_DPAD_DOWN) {
                    tiles.get(selected).requestFocusFromTouch(); return true;
                }
            }
        }
        return super.dispatchKeyEvent(e);
    }
    void refreshTheme() {
        backdrop.refresh();
        for(Tile t:tiles){t.accent=settings.palette().light;t.invalidate();}
        games.refreshTheme();
    }
    private void openSettings(int section) {
        if(settingsOverlay!=null) return;
        beforeSettings=getCurrentFocus();
        settingsOverlay=SettingsPanel.build(this,settings,this::closeSettings,section);
        leavePage(layout,1);
        games.hideBackground();backdrop.setVisibility(View.VISIBLE);
        root.addView(settingsOverlay,F,F);
    }
    private void closeSettings() {
        if(settingsOverlay==null)return;
        depart(root,settingsOverlay);settingsOverlay=null;
        layout.clearAnimation();layout.setVisibility(View.VISIBLE);present();
        refreshTheme();
        games.restoreBackground();resetIdle();
        enter(layout,-1);
        if(beforeSettings!=null && beforeSettings.isShown()) beforeSettings.requestFocusFromTouch();
        else if(section==GAMES) games.focusSelection();
        else if(!socialOpen && !tiles.isEmpty()) tiles.get(selected).requestFocusFromTouch();
    }
    private void connectTo(ParsecApi.Host h) {connectTo(h,null);}
    private void connectTo(ParsecApi.Host h,String key) {
        cancelSync();
        promote(h);
        Intent i = new Intent(this, ParsecActivity.class);
        i.putExtra(LoginActivity.EXTRA_SESSION_ID, sessionId);
        i.putExtra(EXTRA_PEER_ID, h.peerId);
        i.putExtra(EXTRA_HOST_NAME, h.name);
        if(key!=null)i.putExtra(EXTRA_GAME,key);
        games.offerArt(h.peerId,key);
        startActivity(i,android.app.ActivityOptions.makeCustomAnimation(this,
                R.anim.stream_enter,android.R.anim.fade_out).toBundle());
    }

    private void confirmLogout() {
        new Sheet(this).prompt("Log out?","This ends your Parsec session on this device.",null,"Log out",this::doLogout);
    }

    private void clearLibrary() {
        cancelSync();
        android.content.SharedPreferences.Editor edit=DualSenseLink.prefs(this).edit();
        HomeLibrary.reset(edit);
        edit.apply();
    }
    private void doLogout() {
        // Clear the persisted session so the next launch lands on LoginActivity.
        HostExtras.forget(DualSenseLink.prefs(this));
        clearLibrary();
        settings.clearSession();
        final Context app = getApplicationContext();
        final String endedSession = sessionId;
        new Thread(() -> {
            try {
                ParsecApi.logout(endedSession);
            } catch (Exception e) {
                new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(app,
                        "Logged out here, but Parsec didn't confirm that the session ended.",
                        Toast.LENGTH_LONG).show());
            }
        }, "OpenParsec-Logout").start();
        Intent i = new Intent(this, LoginActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        finish();
    }

    /** If the saved session token has expired (e.g. the user logged out from
     *  another device), the very first listHosts call will fail. Treat that
     *  as a hint to clear the token and bounce back to the login screen. */
    private boolean looksLikeAuthFailure(Exception e) {
        if (e == null) return false;
        String m = e.getMessage();
        if (m == null) return false;
        String low = m.toLowerCase(Locale.US);
        return low.contains("401") || low.contains("403")
                || low.contains("unauthor") || low.contains("forbidden")
                || low.contains("invalid session") || low.contains("expired");
    }
}
