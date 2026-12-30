package com.example.parsecdemo;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.IOException;

public final class DualSenseActivity extends Activity {
    private SharedPreferences prefs;
    private DualSenseLink link;
    private TextView address, message, code;
    private Button action, forget;
    private Switch enabled, discover;
    private boolean pairing, updating;
    private final Runnable expire = () -> reset("Pairing expired");

    private int dp(int size) { return Math.round(size * getResources().getDisplayMetrics().density); }

    private TextView text(LinearLayout parent, String str, int size, int color) {
        TextView v = new TextView(this);
        v.setText(str);
        v.setTextColor(color);
        v.setTextSize(size);
        v.setGravity(Gravity.CENTER);
        v.setPadding(0,dp(4),0,dp(4));
        parent.addView(v,-1,-2);
        return v;
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = DualSenseLink.prefs(this);
        ScrollView root = new ScrollView(this);
        root.setFillViewport(true);
        FrameLayout scene=ConsoleUi.scene(this,true);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER);
        page.setPadding(dp(30),dp(18),dp(30),dp(18));
        root.addView(page,-1,-2);
        LinearLayout header=new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        page.addView(header,-1,dp(44));
        TextView back = text(header, "‹  Back", 18, 0xffa4daff);
        back.setLayoutParams(new LinearLayout.LayoutParams(dp(105),-2));
        header.addView(new android.widget.Space(this),new LinearLayout.LayoutParams(0,1,1));
        header.addView(new ConsoleStatus(this),-2,-2);
        back.setGravity(Gravity.START);
        ConsoleUi.interactive(back);
        back.setBackground(ConsoleUi.states(this,0,12));
        MenuFeedback.click(back,this::finish);
        text(page, "DualSense passthrough", 26, 0xffffffff);
        address = text(page, "", 19, 0xffa4daff);
        text(page, "Open OpenParsec Companion on your PC, then start a stream on the same private network.", 15, 0xffc8ddf3);
        message = text(page, "", 17, 0xffffffff);
        code = text(page, "", 30, 0xffa4daff);
        code.setTypeface(android.graphics.Typeface.create("sans-serif-medium",0));
        code.setLetterSpacing(.14f);
        code.setBackground(ConsoleUi.panel(this));
        enabled = new Switch(this);
        enabled.setText("Use in games    ");
        enabled.setTextColor(0xffffffff);
        enabled.setOnCheckedChangeListener((v,on) -> {
            if (!updating) {
                prefs.edit().putBoolean("enabled",on).apply();
                reset(null);
            }
        });
        page.addView(enabled,-2,dp(50));
        discover = new Switch(this);
        discover.setText("Offer pairing when a stream starts    ");
        discover.setTextColor(0xffffffff);
        discover.setChecked(prefs.getBoolean("discover",true));
        discover.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("discover",on).apply());
        page.addView(discover,-2,dp(50));
        LinearLayout buttons = new LinearLayout(this);
        action = new Button(this);
        MenuFeedback.click(action,() -> {
            if (!pairing) pair();
            else if (code.length() > 0) {
                link.confirm();
                action.setEnabled(false);
                message.setText("Approve on the PC to finish pairing.");
            } else reset(null);
        });
        style(action,true);
        buttons.addView(action,dp(200),dp(48));
        forget = new Button(this);
        forget.setText("Forget PC");style(forget,false);
        buttons.addView(new Space(this),dp(12),1);
        MenuFeedback.click(forget,() -> {
            HostExtras.forget(prefs);
            SharedPreferences.Editor change=prefs.edit().remove("host").remove("peer").remove("enabled");
            HomeLibrary.reset(change);
            change.apply();
            reset(null);
        });
        buttons.addView(forget,dp(148),dp(48));
        page.addView(buttons,-2,-2);
        text(page, "While connected, this page and your stream send controller input to the paired PC.\nThe game can control L2 and R2. Keep Built-in controller on in Settings.", 14, 0xffc8ddf3);
        scene.addView(root,-1,-1); setContentView(scene); ConsoleUi.appear(page);
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event){
        MenuFeedback.key(this,event);
        return super.dispatchKeyEvent(event);
    }
    private void style(Button b,boolean primary) {
        b.setAllCaps(false);
        b.setTextColor(primary?ConsoleUi.INK:ConsoleUi.WHITE);
        b.setBackgroundTintList(null);
        b.setBackground(primary?ConsoleUi.primaryStyle(this):ConsoleUi.states(this,0x24ffffff,32));
        ConsoleUi.interactive(b);
    }

    private final Runnable retry = () -> reset(null);

    private void stop() {
        action.removeCallbacks(retry);
        action.removeCallbacks(expire);
        if (link != null) link.close();
        link = null;
    }

    private void pair() {
        stop();
        pairing = true;
        enabled.setVisibility(View.GONE);
        discover.setVisibility(View.GONE);
        forget.setVisibility(View.GONE);
        action.setText("Cancel");
        message.setText("Starting…");
        link = new DualSenseLink(this,true,(up, status, match) -> {
            if (match != null) {
                code.setText(match);
                code.setVisibility(View.VISIBLE);
                action.setText("Codes match");
            } else if (!status.startsWith("Waiting")) {
                reset(status);
                return;
            }
            message.setText(status);
        });
        action.postDelayed(expire,120000);
    }

    private void reset(String reason) {
        stop();
        pairing = false;
        boolean paired = prefs.contains("host");
        updating = true;
        enabled.setChecked(DualSenseLink.enabled(this));
        updating = false;
        code.setText("");
        code.setVisibility(View.GONE);
        forget.setVisibility(paired ? View.VISIBLE : View.GONE);
        enabled.setVisibility(paired ? View.VISIBLE : View.GONE);
        discover.setVisibility(paired?View.GONE:View.VISIBLE);
        action.setText(paired ? "Pair another PC" : "Pair PC");
        boolean ready = DualSenseLink.available();
        try { address.setText("Portal IP   " + DualSenseLink.address().getHostAddress()); }
        catch (IOException e) { address.setText("Connect to private Wi-Fi"); ready = false; }
        if (!ready) action.postDelayed(retry, 1500);
        action.setEnabled(ready);
        enabled.setEnabled(ready);
        message.setText(!ready ? "Check Wi-Fi and controller access, then reopen this page."
                : reason != null ? reason : paired ? "Paired" : "For manual setup, select Pair PC below.");
        if (ready && enabled.isChecked()) {
            link = new DualSenseLink(this,false,(up, status, match) -> message.setText(status));
        }
    }

    @Override protected void onResume() { super.onResume(); reset(null); }
    @Override protected void onPause() { stop(); super.onPause(); }
}
