package com.example.parsecdemo;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;


import java.util.List;

/**
 * Draggable in-session settings button. Built from the same primitives as
 * the {@link DebugGrid} tiles — a plain {@link FrameLayout} with a solid
 * {@link GradientDrawable} background — to guarantee it renders in the same
 * compositing layer as every other view and never clips against the
 * GLSurfaceView.
 */
public final class SessionFab {

    public interface MenuItemAction { void run(); }

    public static final class Item {
        public final int icon;
        public final String label;
        public final MenuItemAction action;
        public final boolean highlight;
        public Item(int icon, String label, boolean highlight, MenuItemAction action) {
            this.icon = icon;
            this.label = label;
            this.highlight = highlight;
            this.action = action;
        }
        public Item(int icon, String label, MenuItemAction action) { this(icon, label, false, action); }
    }

    private final Activity activity;
    private final FrameLayout root;
    private final FrameLayout fab;
    private List<Item> items;
    private FrameLayout menu;
    private View scrim;
    private boolean menuOpen = false;
    private LinearLayout menuRows;
    private Runnable onMenuChange;
    private int menuIndex;
    void onMenuChange(Runnable callback) { onMenuChange=callback; }

    void move(int delta) {
        if(menuRows==null)return;
        menuIndex=Math.max(0,Math.min(menuRows.getChildCount()-1,menuIndex+delta));
        menuRows.getChildAt(menuIndex).requestFocusFromTouch();
    }

    boolean handleMenuKey(KeyEvent event) {
        if(!menuOpen)return false;
        int code=event.getKeyCode();
        boolean down=event.getAction()==KeyEvent.ACTION_DOWN;
        switch(code) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if(down)move(code==KeyEvent.KEYCODE_DPAD_UP?-1:1);
                return true;
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if(!down && !event.isCanceled())menuRows.getChildAt(menuIndex).performClick();
                return true;
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_BACK:
                if(!down)hideMenu();
                return true;
            default: return GamepadInputHandler.isPad(event.getDevice());
        }
    }

    private static final int FAB_SIZE_DP = 56;
    private static final int EDGE_PAD_DP = 16;
    private static final int TAP_SLOP_DP = 8;

    private float touchOffsetX, touchOffsetY;
    private float downRawX, downRawY;
    private boolean dragging = false;
    private long downTimeMs;

    public SessionFab(Activity activity, FrameLayout root, List<Item> items) {
        this.activity = activity;
        this.root = root;
        this.items = items;

        // Plain FrameLayout with an oval background — same primitives the
        // DebugGrid uses, which renders correctly at every screen position.
        FrameLayout container = new FrameLayout(activity);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0x8c152237);
        bg.setStroke(dp(1),0x40ffffff);
        bg.setSize(dp(42),dp(42));
        container.setBackground(new android.graphics.drawable.InsetDrawable(bg,dp(7)));
        container.setClickable(true);
        container.setFocusable(true);
        container.setContentDescription("Session controls");

        ImageView icon = new ImageView(activity);
        icon.setImageResource(R.drawable.ic_tune);
        icon.setImageTintList(ColorStateList.valueOf(ConsoleUi.WHITE));
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER);
        int p = dp(18);
        iconLp.setMargins(p, p, p, p);
        container.addView(icon, iconLp);

        this.fab = container;

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(FAB_SIZE_DP), dp(FAB_SIZE_DP));
        lp.gravity = Gravity.TOP | Gravity.START;
        root.addView(fab, lp);

        root.post(() -> {
            int rw = root.getWidth();
            fab.setX(rw - dp(FAB_SIZE_DP) - dp(EDGE_PAD_DP));
            fab.setY(root.getHeight() / 3f);
        });

        MenuFeedback.click(fab,this::toggleMenu);
        fab.setOnTouchListener((v, ev) -> onFabTouch(ev));
    }

    public void setVisible(boolean visible) {
        fab.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) hideMenu();
    }

    void updateItems(List<Item> items) {
        hideMenu();
        this.items = items;
        fab.bringToFront();
    }

    /** Snap the FAB back to a known-good visible position. Used as a recovery
     *  hatch (e.g. invoked by the activity's 4-finger tap) in case the FAB
     *  ends up offscreen after a rotation, fold, or other layout change. */
    public void resetPosition() {
        hideMenu();
        Runnable apply = () -> {
            int rw = root.getWidth();
            int rh = root.getHeight();
            if (rw <= 0 || rh <= 0) { root.post(this::resetPosition); return; }
            fab.setX(rw - dp(FAB_SIZE_DP) - dp(EDGE_PAD_DP));
            fab.setY(rh / 3f);
        };
        if (root.getWidth() == 0 || root.getHeight() == 0) root.post(apply);
        else apply.run();
    }

    public boolean isMenuOpen() { return menuOpen; }

    public void hideMenu() {
        if (menu != null) {
            ConsoleUi.depart(root,menu);
            ConsoleUi.depart(root,scrim);
            fab.setAlpha(1f);
            scrim = null;
            menu = null;
        }
        menuRows=null;
        if(menuOpen) {
            menuOpen=false;
            if(onMenuChange!=null)onMenuChange.run();
        }
    }

    private boolean onFabTouch(MotionEvent ev) {
        switch (ev.getAction()) {
            case MotionEvent.ACTION_DOWN:
                touchOffsetX = ev.getRawX() - fab.getX();
                touchOffsetY = ev.getRawY() - fab.getY();
                downRawX = ev.getRawX();
                downRawY = ev.getRawY();
                downTimeMs = System.currentTimeMillis();
                dragging = false;
                // Do NOT hideMenu() here. Hiding on every DOWN flipped
                // menuOpen to false so the toggleMenu() in ACTION_UP always
                // saw a closed menu and re-opened it, making a second FAB
                // tap fail to dismiss. We let ACTION_UP do the real toggle.
                return true;
            case MotionEvent.ACTION_MOVE: {
                float nx = ev.getRawX() - touchOffsetX;
                float ny = ev.getRawY() - touchOffsetY;
                float dragDist = Math.abs(ev.getRawX() - downRawX) + Math.abs(ev.getRawY() - downRawY);
                if (dragDist > dp(TAP_SLOP_DP)) {
                    if (!dragging) {
                        dragging = true;
                        // Dragging the FAB closes the menu; tapping just toggles.
                        hideMenu();
                    }
                }
                if (dragging) {
                    float maxX = root.getWidth() - fab.getWidth();
                    float maxY = root.getHeight() - fab.getHeight();
                    nx = Math.max(0, Math.min(nx, maxX));
                    ny = Math.max(0, Math.min(ny, maxY));
                    fab.setX(nx);
                    fab.setY(ny);
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                long dt = System.currentTimeMillis() - downTimeMs;
                if (!dragging && dt < 400) {
                    fab.performClick();
                } else {
                    snapToNearestEdge();
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                snapToNearestEdge();
                return true;
        }
        return false;
    }

    private void snapToNearestEdge() {
        float cx = fab.getX() + fab.getWidth() / 2f;
        float rw = root.getWidth();
        float target = (cx < rw / 2f) ? dp(EDGE_PAD_DP) : (rw - fab.getWidth() - dp(EDGE_PAD_DP));
        float y = Math.max(dp(EDGE_PAD_DP),
                Math.min(fab.getY(), root.getHeight() - fab.getHeight() - dp(EDGE_PAD_DP)));
        fab.setX(target);
        fab.setY(y);
    }

    void toggleMenu() {
        if (menuOpen) { hideMenu(); return; }
        showMenu();
    }

    private void showMenu() {
        if (items == null || items.isEmpty()) return;

        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(6);
        list.setPadding(pad, pad, pad, pad);

        MenuFeedback.bind(list);
        for (final Item it : items) {
            TextView t = new TextView(activity);
            t.setText(it.label);
            int color=it.highlight ? 0xffffada9 : ConsoleUi.WHITE;
            t.setBackground(ConsoleUi.states(activity,0,9));
            t.setDefaultFocusHighlightEnabled(false);
            t.setTextColor(color);
            ConsoleUi.leading(t,it.icon,17,it.highlight?color:0xc5d2e6fb,12);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setMinHeight(dp(46));
            t.setMinWidth(dp(226));
            int index=list.getChildCount();
            t.setOnFocusChangeListener((v,focused)->{if(focused) menuIndex=index;});
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            int ip = dp(9);
            int iph = dp(20);
            t.setPadding(iph, ip, iph, ip);
            t.setClickable(true);
            t.setFocusable(true);
            MenuFeedback.click(t,()->{
                hideMenu();
                if (it.action != null) it.action.run();
            });
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            list.addView(t, ilp);
        }

        android.widget.ScrollView menuContainer = new android.widget.ScrollView(activity);
        menuContainer.setBackground(ConsoleUi.panel(activity));
        menuContainer.setClipToOutline(true);
        LinearLayout panel=new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        ConsoleStatus indicators=new ConsoleStatus(activity);
        indicators.setPadding(dp(21),dp(10),dp(12),0);
        panel.addView(indicators,-1,dp(38));
        panel.addView(list,-1,-2);
        menuContainer.addView(panel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // Catch outside taps before the stream or virtual pad sees them.
        scrim = new View(activity);
        scrim.setBackgroundColor(0x38010713);
        scrim.setContentDescription("Close session menu");
        scrim.setSoundEffectsEnabled(false);
        scrim.setOnClickListener(v -> {MenuFeedback.play(activity,MenuFeedback.Cue.BACK);hideMenu();});
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        fab.setAlpha(0f); // keep the hit area for tapping again to close
        menuContainer.setClickable(true);
        menu = menuContainer;
        FrameLayout.LayoutParams bounds=new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bounds.bottomMargin=dp(24);
        root.addView(menu,bounds);

        menu.getViewTreeObserver().addOnGlobalLayoutListener(
            new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
            @Override public void onGlobalLayout() {
                menuContainer.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                if(menu!=menuContainer)return;
                positionMenuAdaptive();
            }
        });
        ConsoleUi.enter(list,fab.getX()>root.getWidth()/2f?1:-1);
        scrim.setAlpha(0);scrim.animate().alpha(1).setDuration(165).start();
        menuOpen = true;
        menuRows=list;
        menuIndex=0;
        move(0);
        if(onMenuChange!=null)onMenuChange.run();
    }

    private void positionMenuAdaptive() {
        int rw = root.getWidth();
        int rh = root.getHeight();
        int mw = menu.getWidth();
        int mh = menu.getHeight();
        if(fab.getVisibility()!=View.VISIBLE) {
            menu.setX(Math.max(dp(12),rw-mw-dp(30)));
            menu.setY(Math.max(dp(10),(rh-mh)/2f));
            return;
        }
        float fx = fab.getX();
        float fy = fab.getY();
        int fw = fab.getWidth();
        int fh = fab.getHeight();
        float fabCx = fx + fw / 2f;
        float fabCy = fy + fh / 2f;
        int gap = dp(12);

        float leftRoom = fx;
        float rightRoom = rw - (fx + fw);
        float menuX;
        boolean placedLaterally = false;
        if (rightRoom >= mw + gap && rightRoom >= leftRoom) {
            menuX = fx + fw + gap;
            placedLaterally = true;
        } else if (leftRoom >= mw + gap) {
            menuX = fx - mw - gap;
            placedLaterally = true;
        } else {
            menuX = Math.max(gap, Math.min(rw - mw - gap, fabCx - mw / 2f));
        }

        float menuY;
        if (placedLaterally) {
            menuY = fabCy - mh / 2f;
            menuY = Math.max(gap, Math.min(menuY, rh - mh - gap));
        } else {
            float topRoom = fy;
            float bottomRoom = rh - (fy + fh);
            if (bottomRoom >= mh + gap && bottomRoom >= topRoom) {
                menuY = fy + fh + gap;
            } else {
                menuY = fy - mh - gap;
            }
            menuY = Math.max(gap, Math.min(menuY, rh - mh - gap));
        }

        menu.setX(menuX);
        menu.setY(menuY);
    }

    private int dp(int v) {
        return Math.round(v * activity.getResources().getDisplayMetrics().density);
    }
}
