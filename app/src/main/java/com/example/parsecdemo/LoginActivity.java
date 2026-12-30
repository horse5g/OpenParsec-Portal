package com.example.parsecdemo;

import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.AsyncTask;
import android.os.Bundle;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

public class LoginActivity extends AppCompatActivity {
    public static final String EXTRA_SESSION_ID = "session_id";

    private TextInputEditText emailField;
    private TextInputEditText passwordField;
    private TextView loginButton;
    private FrameLayout root;
    private FrameLayout loadingOverlay;
    private Settings settings;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = new Settings(this);

        root = ConsoleUi.scene(this,false);
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout outer=new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setGravity(Gravity.CENTER_VERTICAL);
        int width=getResources().getDisplayMetrics().widthPixels;
        int side=Math.min(dp(91),width/12);
        outer.setPadding(side,dp(42),side,dp(32));
        LinearLayout form=new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        LinearLayout logoLine=new LinearLayout(this);
        logoLine.setGravity(Gravity.CENTER_VERTICAL);
        logoLine.addView(ConsoleUi.icon(this,R.drawable.parsec_logo,0,"OpenParsec",null),dp(36),dp(36));
        TextView brand=ConsoleUi.text(this,"OpenParsec",18,ConsoleUi.WHITE);
        brand.setPadding(dp(10),0,0,0);
        logoLine.addView(brand);
        form.addView(logoLine);
        TextView title=ConsoleUi.text(this,"Sign in to Parsec",34,ConsoleUi.WHITE);
        title.setTypeface(Typeface.create("sans-serif-light",0));
        title.setPadding(0,dp(27),0,dp(12));
        form.addView(title);

        emailField = new TextInputEditText(this);
        emailField.setText(settings.lastEmail());
        TextInputLayout emailLayout = MaterialUi.textField(this, "Email", emailField,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        styleInput(emailLayout,emailField);
        form.addView(emailLayout, stackLp());

        passwordField = new TextInputEditText(this);
        TextInputLayout passwordLayout = MaterialUi.textField(this, "Password", passwordField,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passwordLayout.setEndIconMode(TextInputLayout.END_ICON_PASSWORD_TOGGLE);
        styleInput(passwordLayout,passwordField);
        form.addView(passwordLayout, stackLp());

        passwordField.setOnEditorActionListener((v,id,e)->{
            if(id!=android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
            authenticate("");return true;
        });
        loginButton=ConsoleUi.pill(this,"Sign in",()->authenticate(""));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(194),dp(48));
        lp.topMargin=dp(25);
        form.addView(loginButton,lp);
        TextView credits=buildCreditsView();
        credits.setPadding(0,dp(34),0,dp(6));credits.setGravity(Gravity.START);
        form.addView(credits);
        form.addView(ConsoleUi.text(this,BuildConfig.VERSION_NAME,12,ConsoleUi.SOFT));
        outer.addView(form,Math.min(width-side*2,dp(365)),ViewGroup.LayoutParams.WRAP_CONTENT);
        scroll.addView(outer);
        root.addView(scroll,-1,-1);
        TextView test=ConsoleUi.text(this,"Test controller",15,ConsoleUi.WHITE);
        test.setGravity(Gravity.CENTER_VERTICAL);
        ConsoleUi.leading(test,R.drawable.ic_console_pad,22,ConsoleUi.WHITE,10);
        test.setPadding(dp(19),0,dp(12),0);
        test.setBackground(ConsoleUi.states(this,0x88324460,32));
        ConsoleUi.interactive(test);
        test.setOnClickListener(v -> startActivity(new Intent(this,ControllerCheckActivity.class)));
        FrameLayout.LayoutParams testLp=new FrameLayout.LayoutParams(dp(177),dp(46),Gravity.TOP|Gravity.END);
        testLp.topMargin=dp(18); testLp.rightMargin=side;
        if(getResources().getConfiguration().screenWidthDp>=800){
            FrameLayout.LayoutParams pos=new FrameLayout.LayoutParams(-2,dp(46),Gravity.TOP|Gravity.END);
            pos.rightMargin=side;pos.topMargin=testLp.topMargin;
            root.addView(new ConsoleStatus(this),pos);
            testLp.rightMargin+=dp(200);
        }
        root.addView(test,testLp);
        setContentView(root);
        ConsoleUi.intro(form);
    }

    private void styleInput(TextInputLayout layout,TextInputEditText field) {
        field.setTextColor(ConsoleUi.WHITE);
        field.setBackground(null);
        field.setPadding(dp(16),dp(17),dp(16),dp(15));
        layout.setBoxBackgroundColor(0x880e1c33);
        android.content.res.ColorStateList colors=new android.content.res.ColorStateList(
            new int[][]{{android.R.attr.state_focused},{}},new int[]{ConsoleUi.BLUE,ConsoleUi.SOFT});
        layout.setBoxStrokeColorStateList(colors);
        layout.setDefaultHintTextColor(colors);
        layout.setHintTextColor(colors);
        layout.setEndIconTintList(colors);
        layout.setBoxCornerRadii(dp(8),dp(8),dp(8),dp(8));
    }

    private TextView buildCreditsView() {
        final String openParsecUrl = "https://github.com/hugeBlack/OpenParsec";
        final String androidPortUrl = "https://github.com/NomadsGalaxy";

        String line1Prefix = "OpenParsec originally by ";
        String line1Author = "hugeBlack";
        String line2Prefix = "Android port by ";
        String line2Author = "NomadsGalaxy";
        String text = line1Prefix + line1Author + "\n" + line2Prefix + line2Author;

        SpannableString s = new SpannableString(text);
        int start1 = line1Prefix.length();
        int end1   = start1 + line1Author.length();
        int start2 = line1Prefix.length() + line1Author.length() + 1 /*\n*/ + line2Prefix.length();
        int end2   = start2 + line2Author.length();

        int linkColor = ConsoleUi.WHITE;
        s.setSpan(makeLink(openParsecUrl), start1, end1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new ForegroundColorSpan(linkColor), start1, end1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(makeLink(androidPortUrl), start2, end2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new ForegroundColorSpan(linkColor), start2, end2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        TextView t = new TextView(this);
        t.setText(s);
        t.setMovementMethod(LinkMovementMethod.getInstance());
        t.setGravity(Gravity.CENTER);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setTextColor(ConsoleUi.SOFT);
        t.setLineSpacing(dp(2), 1f);
        return t;
    }

    private ClickableSpan makeLink(final String url) {
        return new ClickableSpan() {
            @Override public void onClick(View widget) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception ignored) { /* no browser installed */ }
            }
        };
    }

    private LinearLayout.LayoutParams stackLp() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(8);
        return p;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void showLoading(String text) {
        hideLoading();
        loadingOverlay = new FrameLayout(this);
        loadingOverlay.setBackgroundColor(0xCC000000);
        loadingOverlay.setClickable(true);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackground(ConsoleUi.panel(this));
        int p = dp(28);
        box.setPadding(p, p, p, p);

        CircularProgressIndicator spin = new CircularProgressIndicator(this);
        spin.setIndeterminate(true);
        spin.setIndicatorSize(dp(40));
        spin.setIndicatorColor(ConsoleUi.BLUE);
        box.addView(spin, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(ConsoleUi.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(12), 0, 0);
        box.addView(t);

        FrameLayout.LayoutParams boxLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        loadingOverlay.addView(box, boxLp);
        root.addView(loadingOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void hideLoading() {
        if (loadingOverlay != null) {
            ConsoleUi.depart(root,loadingOverlay);
            loadingOverlay = null;
        }
    }

    private void showAlert(String title, String message) {
        new ConsoleUi.Sheet(this).prompt(title,message,null,"OK",null);
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        MenuFeedback.key(this,e);
        return ConsoleUi.Sheet.handle(this,e) || super.dispatchKeyEvent(e);
    }
    private void promptTfa() {
        final TextInputEditText tfaInput = new TextInputEditText(this);
        tfaInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        TextInputLayout layout = MaterialUi.textField(this, "Authenticator code", tfaInput,
                InputType.TYPE_CLASS_NUMBER);
        styleInput(layout,tfaInput);
        new ConsoleUi.Sheet(this).prompt("Two-factor authentication","Enter the code from your authenticator app.",
                layout,"Submit",()->authenticate(tfaInput.getText().toString().trim()));
        tfaInput.requestFocusFromTouch();
        tfaInput.post(() -> {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager)
                            getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(tfaInput,
                        android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }
        });
    }

    private void authenticate(final String tfa) {
        final String email = emailField.getText().toString().trim();
        final String pass = passwordField.getText().toString();
        if (email.isEmpty() || pass.isEmpty()) {
            showAlert("Login Failed", "Enter email and password.");
            return;
        }
        showLoading("Signing in…");

        new AsyncTask<Void, Void, ParsecApi.AuthResult>() {
            Exception error;
            @Override protected ParsecApi.AuthResult doInBackground(Void... v) {
                try { return ParsecApi.login(email, pass, tfa); }
                catch (Exception e) { error = e; return null; }
            }
            @Override protected void onPostExecute(ParsecApi.AuthResult r) {
                if(isDestroyed() || isFinishing())return;
                hideLoading();
                if (error != null) {
                    showAlert("Login Failed", "Network error: " + error.getMessage());
                    return;
                }
                if (r.info != null) {
                    // Persist the session token + email so the next launch can
                    // skip the login screen entirely.
                    settings.sessionId(r.info.sessionId);
                    settings.lastEmail(email);
                    Intent i = new Intent(LoginActivity.this, HostListActivity.class);
                    i.putExtra(EXTRA_SESSION_ID, r.info.sessionId);
                    startActivity(i,ConsoleUi.fadeOptions(LoginActivity.this));
                    finish();
                } else if (r.tfaRequired) {
                    promptTfa();
                } else {
                    showAlert("Login Failed", r.error == null ? "Unknown error" : r.error);
                }
            }
        }.execute();
    }
}
