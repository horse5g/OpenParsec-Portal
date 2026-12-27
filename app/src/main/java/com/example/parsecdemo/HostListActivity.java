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
    private String sessionId;
    private Settings settings;
    private FrameLayout root, settingsOverlay;
    private FlowBackdrop backdrop;
    private LinearLayout lounge, rail, hero, people, top;
    private HorizontalScrollView shelf;
    private ScrollView social;
    private TextView computers, friends, state, name, detail, action, count;
    private TextView more, battery;
    private int batteryPercent;
    private final android.content.BroadcastReceiver power=new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context context,Intent intent) {
            int level=intent.getIntExtra(BatteryManager.EXTRA_LEVEL,-1);
            int scale=intent.getIntExtra(BatteryManager.EXTRA_SCALE,0);
            if(level<0 || scale<=0) return;
            int percent=Math.round(100f*level/scale);
            boolean charging=intent.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0;
            batteryPercent=percent;
            battery.setText(percent+"%");
            battery.setContentDescription("Battery "+percent+"%"+(charging?", plugged in":""));
            battery.setTextColor(charging?0xff8ef2c2:percent<=15?0xffffae99:WHITE);
            battery.invalidate();
        }
    };
    private ImageView refresh;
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
    private TextView tab(String title,boolean isSocial) {
        TextView v=new TextView(this) {
            final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                super.onDraw(canvas);
                if(socialOpen!=isSocial) return;
                float x=getWidth()/2f, y=getHeight()-d(4);
                paint.setColor(BLUE);
                canvas.drawRoundRect(x-d(15),y-d(1),x+d(15),y+d(1),d(1),d(1),paint);
            }
        };
        v.setText(title);
        v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,d(21));
        v.setGravity(Gravity.CENTER);
        interactive(v); v.setBackground(states(this,0,10));
        v.setOnClickListener(b->switchTab(isSocial));
        top.addView(v,d(isSocial?97:137),d(44));
        return v;
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        sessionId=getIntent().getStringExtra(LoginActivity.EXTRA_SESSION_ID);
        settings=new Settings(this);
        android.util.DisplayMetrics m=getResources().getDisplayMetrics();
        unit=Math.min(m.heightPixels/590f,m.widthPixels/670f);
        side=(int)(m.widthPixels*.066f);
        root=scene(this,false);
        backdrop=(FlowBackdrop)root.getChildAt(0);
        LinearLayout layout=column();
        root.addView(layout,F,F);
        gap(layout,19);
        top=row();
        top.setPadding(side-d(11),0,side,0);
        computers=tab("Computers",false);
        gap(top,9); friends=tab("Friends",true);
        spacer(top);
        refresh=icon(this,R.drawable.ic_refresh,10,"Refresh",this::reload);
        top.addView(refresh,d(44),d(44)); gap(top,10);
        top.addView(icon(this,R.drawable.ic_settings,10,"Settings",()->openSettings(0)),d(44),d(44));
        gap(top,10);
        top.addView(icon(this,R.drawable.ic_logout,11,"Log out",this::confirmLogout),d(44),d(44));
        if(m.widthPixels>=d(820)) {
            gap(top,14);
            View divider=new View(this);
            divider.setBackgroundColor(0x55ffffff);
            top.addView(divider,d(1),d(22));
            gap(top,24);
            battery=new TextView(this) {
                final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                @Override protected void onDraw(android.graphics.Canvas canvas) {
                    super.onDraw(canvas);
                    float y=getHeight()/2f;
                    paint.setColor(getCurrentTextColor());
                    paint.setStyle(android.graphics.Paint.Style.STROKE);
                    paint.setStrokeWidth(d(1.5f));
                    canvas.drawRoundRect(d(1),y-d(6),d(23),y+d(6),d(2),d(2),paint);
                    paint.setStyle(android.graphics.Paint.Style.FILL);
                    canvas.drawRect(d(25),y-d(2),d(27),y+d(2),paint);
                    canvas.drawRect(d(4),y-d(3),d(4)+d(16)*batteryPercent/100f,y+d(3),paint);
                }
            };
            battery.setPadding(d(35),0,0,0);
            battery.setGravity(Gravity.CENTER_VERTICAL);
            battery.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,d(16));
            top.addView(battery,W,d(44));
        }
        gap(top,22);
        TextClock clock=new TextClock(this);
        clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,d(19));
        clock.setTextColor(WHITE); clock.setFormat12Hour("h:mm a"); clock.setFormat24Hour("HH:mm");
        top.addView(clock,W,W);
        layout.addView(top,F,d(46));
        FrameLayout body=new FrameLayout(this);
        layout.addView(body,new LinearLayout.LayoutParams(F,0,1));
        lounge=column(); body.addView(lounge,F,F);
        gap(lounge,16);
        shelf=new HorizontalScrollView(this);
        shelf.setHorizontalScrollBarEnabled(false); shelf.setClipToPadding(false); shelf.setFocusable(false);
        shelf.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rail=row(); rail.setPadding(side-d(5),0,side,0); shelf.addView(rail,W,F);
        lounge.addView(shelf,F,d(123));
        spacer(lounge);
        hero=column(); hero.setPadding(side,0,side,0);
        state=label("",15,SOFT);
        state.setLetterSpacing(.045f);
        hero.addView(state,W,d(27));
        name=label("",50,WHITE); name.setSingleLine(); name.setEllipsize(TextUtils.TruncateAt.END);
        name.setTypeface(Typeface.create("sans-serif-light",0));
        name.setAutoSizeTextTypeUniformWithConfiguration(d(22),d(50),2,android.util.TypedValue.COMPLEX_UNIT_PX);
        name.setShadowLayer(d(8),0,d(2),0x66000614);
        hero.addView(name,Math.min(m.widthPixels-side*2,d(656)),d(74));
        detail=label("",16,0xffd3dff2); detail.setMaxLines(2);
        hero.addView(detail,Math.min(m.widthPixels-side*2,d(620)),d(40));
        gap(hero,24);
        LinearLayout buttons=row();
        action=pill(this,"Connect",()->{if(primary!=null) primary.run();});
        action.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,d(17));
        buttons.addView(action,d(205),d(50)); gap(buttons,15);
        more=label("•••",15,WHITE);
        more.setGravity(Gravity.CENTER);
        more.setLetterSpacing(.1f);
        more.setContentDescription("Computer details");
        interactive(more);
        more.setOnClickListener(v->hostDetails());
        more.setBackground(states(this,0x32ffffff,50));
        buttons.addView(more,d(50),d(50)); hero.addView(buttons,F,d(54));
        lounge.addView(hero,F,W);
        spacer(lounge);
        social=new ScrollView(this); social.setVisibility(View.GONE);
        social.setVerticalScrollBarEnabled(false);
        people=column(); people.setPadding(side,d(36),side,d(26));
        social.addView(people,F,W); body.addView(social,F,F);
        LinearLayout footer=row(); footer.setPadding(side,0,side,d(16));
        ImageView logo=icon(this,R.drawable.parsec_logo,0,"OpenParsec",null);
        footer.addView(logo,d(29),d(29)); gap(footer,7);
        footer.addView(label("OpenParsec",16,WHITE),W,W);
        gap(footer,19); count=label("",13,SOFT);
        footer.addView(count,W,W);
        spacer(footer);
        for(String key:new String[]{"L1","R1"}) {
            TextView hint=label(key,11,WHITE);
            hint.setGravity(Gravity.CENTER);
            hint.setBackground(shape(this,0x14ffffff,4,0x95ccd8f0));
            footer.addView(hint,d(26),d(17));gap(footer,5);
        }
        footer.addView(label(" Switch tabs",13,SOFT),W,W); gap(footer,24);
        footer.addView(label("✕   Select       ○   Back",14,WHITE),W,W);
        layout.addView(footer,F,d(56));
        setContentView(root);
        styleTabs();
        getOnBackPressedDispatcher().addCallback(this,new androidx.activity.OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if(Sheet.current(HostListActivity.this)!=null) Sheet.current(HostListActivity.this).dismiss();
                else if(settingsOverlay!=null) closeSettings();
                else if(socialOpen) switchTab(false);
                else if(!tiles.isEmpty() && !tiles.get(selected).isFocused()) tiles.get(selected).requestFocusFromTouch();
                else finish();
            }
        });
        if(sessionId!=null && !sessionId.isEmpty()) loadHosts();
        else showHosts(Collections.emptyList());
    }

    private void styleTabs() {
        computers.invalidate(); friends.invalidate();
        computers.setTextColor(socialOpen?0x99ffffff:WHITE);
        friends.setTextColor(socialOpen?WHITE:0x99ffffff);
        computers.setTypeface(Typeface.create(socialOpen?"sans-serif-light":"sans-serif-medium",0));
        friends.setTypeface(Typeface.create(socialOpen?"sans-serif-medium":"sans-serif-light",0));
    }
    private void switchTab(boolean toFriends) {
        socialOpen=toFriends; styleTabs();
        lounge.setVisibility(toFriends?View.GONE:View.VISIBLE);
        social.setVisibility(toFriends?View.VISIBLE:View.GONE);
        if(toFriends) {
            backdrop.tone(.88f);
            if(!loadedFriends) loadFriends();
            friends.requestFocusFromTouch();
        } else if(!tiles.isEmpty()) {
            tiles.get(selected).requestFocusFromTouch();
            present();
        }
        appear(toFriends?social:lounge);
    }
    private void addTile(int type,int index,boolean live,String title) {
        int pos=tiles.size();
        Tile tile=new Tile(this,type,index,live);
        tile.setContentDescription(title);
        tile.setOnFocusChangeListener((v,f)->{if(f) select(pos);});
        tile.setOnClickListener(v->{
            boolean activate=pos==selected;
            if(!activate) { select(pos); tile.requestFocusFromTouch(); }
            if(type==PC) promote(hosts.get(pos));
            if(activate && primary!=null) primary.run();
        });
        rail.addView(tile,d(111),d(111));
        tiles.add(tile);
    }
    private void select(int index) {
        if(index<0 || index>=tiles.size()) return;
        if(index!=selected) {
            tiles.get(selected).mark(false,true);
            selected=index;
            tiles.get(index).mark(true,true);
            present(); appear(hero);
        }
        Tile t=tiles.get(index);
        if(t.getLeft()<shelf.getScrollX()+side || t.getRight()>shelf.getScrollX()+shelf.getWidth()-side)
            shelf.smoothScrollTo(Math.max(0,t.getLeft()-side+d(5)),0);
    }
    private String title(ParsecApi.Host h) { return h.name.isEmpty()?"Unnamed PC":h.name; }

    private void promote(ParsecApi.Host host) {
        if(TextUtils.isEmpty(host.peerId)) return;
        settings.touchPeer(host.peerId);
        if(selected!=0) {
            showHosts(hosts);
            shelf.scrollTo(0,0);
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
        rail.removeAllViews(); tiles.clear();
        for(int i=0;i<hosts.size();i++) {
            ParsecApi.Host h=hosts.get(i);
            if(h.peerId.equals(previous)) selected=i;
            addTile(PC,i,h.online,title(h)+(h.online?", online":", offline"));
        }
        if(hosts.isEmpty()) addTile(RETRY,0,false,"Refresh computers");
        gap(rail,16);
        View line=new View(this); line.setBackgroundColor(0x42ffffff);rail.addView(line,d(1),d(57));
        gap(rail,16);
        addTile(PAD,0,false,"Test controller");
        addTile(LINK,0,false,"DualSense passthrough");
        addTile(GRAPHICS,0,false,"Stream settings");
        tiles.get(selected).mark(true,false);
        if(!socialOpen) {
            present(); appear(hero);
            if(settingsOverlay==null) tiles.get(selected).requestFocusFromTouch();
        }
        count.setText(hosts.isEmpty()?"":hosts.size()+(hosts.size()==1?" computer":" computers"));
    }
    private void present() {
        if(tiles.isEmpty()||socialOpen) return;
        Tile t=tiles.get(selected);
        backdrop.tone(t.kind==LINK?.15f:t.kind==GRAPHICS?1f:t.kind==PAD?.58f:
                t.kind==PC && selected%3!=0?.6f:0);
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
                if(ready) leading(detail,R.drawable.ic_console_display,19,BLUE,10);
                int fps=settings.configRefreshRate(),height=settings.configResolutionY();
                detail.setText(ready?(height==0?"Match client":height+"p")+"    ·    "+
                    (fps>0?fps+" Hz":"Auto refresh rate")+"    ·    "+
                    (settings.decoderCompatibility()?"Software decoding":"Hardware decoding"):
                    "Check that Parsec is running on this computer.");
                action.setText(ready?"Connect":"Refresh");
                primary=ready?()->connectTo(h):this::loadHosts;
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
        action.setEnabled(!busy || t.kind!=RETRY); action.setAlpha(action.isEnabled()?1:.5f);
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
        TextView edit=pill(this,"Stream settings",()->{dialog.dismiss();openSettings(2);});
        body.addView(edit,F,d(46));
        gap(body,8);
        TextView close=label("Close",16,WHITE);
        close.setGravity(Gravity.CENTER); close.setBackground(states(this,0x16ffffff,34));
        interactive(close);close.setOnClickListener(v->dialog.dismiss());
        body.addView(close,F,d(46));
        dialog.show(body,d(410),edit);
    }
    private void reload() { if(socialOpen) loadFriends(); else loadHosts(); }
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

    @Override protected void onStart() {
        super.onStart();
        if(battery!=null) registerReceiver(power,new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }
    @Override protected void onStop() {
        if(battery!=null) unregisterReceiver(power);
        super.onStop();
    }
    @Override protected void onResume() { super.onResume(); present(); }
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if(focus) immersive(this);
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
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
            if(k==KeyEvent.KEYCODE_BUTTON_L1 || k==KeyEvent.KEYCODE_BUTTON_R1) {
                if(down && e.getRepeatCount()==0) switchTab(k==KeyEvent.KEYCODE_BUTTON_R1);
                return true;
            }
            if(!socialOpen && !tiles.isEmpty() && down) {
                View f=getCurrentFocus();
                if(f==null) {tiles.get(selected).requestFocusFromTouch();return true;}
                if(f instanceof Tile) {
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
    private void openSettings(int section) {
        if(settingsOverlay!=null) return;
        beforeSettings=getCurrentFocus();
        settingsOverlay=SettingsPanel.build(this,settings,this::closeSettings,section);
        root.getChildAt(1).setVisibility(View.INVISIBLE);
        root.addView(settingsOverlay,F,F);
    }
    private void closeSettings() {
        if(settingsOverlay==null)return;
        root.removeView(settingsOverlay);settingsOverlay=null;
        root.getChildAt(1).setVisibility(View.VISIBLE);present();
        if(beforeSettings!=null && beforeSettings.isShown()) beforeSettings.requestFocusFromTouch();
        else if(!socialOpen && !tiles.isEmpty()) tiles.get(selected).requestFocusFromTouch();
    }
    private void connectTo(ParsecApi.Host h) {
        promote(h);
        Intent i = new Intent(this, ParsecActivity.class);
        i.putExtra(LoginActivity.EXTRA_SESSION_ID, sessionId);
        i.putExtra(EXTRA_PEER_ID, h.peerId);
        i.putExtra(EXTRA_HOST_NAME, h.name);
        startActivity(i);
    }

    private void confirmLogout() {
        new Sheet(this).prompt("Log out?","This ends your Parsec session on this device.",null,"Log out",this::doLogout);
    }

    private void doLogout() {
        // Clear the persisted session so the next launch lands on LoginActivity.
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
