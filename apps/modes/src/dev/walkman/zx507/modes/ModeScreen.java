package dev.walkman.zx507.modes;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.ColorDrawable;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

/**
 * A full-screen mode page in the Walkman's style: the mode's name, the time and the battery
 * along the top, the mode's own content, and one button at the bottom that ends (or starts)
 * the mode. The system bars are hidden (a swipe from the edge brings them back); the screen
 * times out as usual. The page reads its state twice a second while it is visible and
 * closes itself once the mode it showed is off again.
 */
abstract class ModeScreen extends Activity {
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mTick = new Runnable() {
        @Override
        public void run() {
            tick();
            mHandler.postDelayed(this, 500);
        }
    };
    private final BroadcastReceiver mBatteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            showBattery(intent);
        }
    };

    private BatteryView mBattery;
    private TextView mBatteryText;
    private TextView mButton;
    private boolean mSawActive;

    /** The mode's name along the top. */
    abstract CharSequence title();

    /** Fills the space between the top bar and the button. */
    abstract void buildBody(LinearLayout body);

    /** Updates the page; returns whether the mode is on or on its way. */
    abstract boolean update();

    /** Whether to stay open although the mode is off, e.g. to show why it failed. */
    boolean holdOpen() {
        return false;
    }

    /** The bottom button was pressed. */
    abstract void onButton();

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        AudioRoute.applyOnce(this);
        setShowWhenLocked(true);
        getWindow().setBackgroundDrawable(new ColorDrawable(Style.BLACK));
        getWindow().setStatusBarColor(Style.BLACK);
        getWindow().setNavigationBarColor(Style.BLACK);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Style.BLACK);
        int side = Style.dp(this, 20);
        root.setPadding(side, Style.dp(this, 12), side, Style.dp(this, 20));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = Style.text(this, 13, Style.GOLD, Style.MEDIUM);
        name.setLetterSpacing(0.16f);
        name.setAllCaps(true);
        name.setText(title());
        top.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        TextClock clock = new TextClock(this);
        clock.setTextSize(13);
        clock.setTextColor(Style.MUTED);
        clock.setTypeface(Style.MEDIUM);
        clock.setIncludeFontPadding(false);
        top.addView(clock, new LinearLayout.LayoutParams(-2, -2));
        mBatteryText = Style.text(this, 13, Style.TEXT, Style.MEDIUM);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = Style.dp(this, 14);
        top.addView(mBatteryText, lp);
        mBattery = new BatteryView(this);
        lp = new LinearLayout.LayoutParams(Style.dp(this, 24), Style.dp(this, 12));
        lp.leftMargin = Style.dp(this, 6);
        top.addView(mBattery, lp);
        root.addView(top, new LinearLayout.LayoutParams(-1, Style.dp(this, 28)));

        View rule = new View(this);
        rule.setBackgroundColor(Style.LINE);
        lp = new LinearLayout.LayoutParams(-1, Math.max(1, Style.dp(this, 0.7f)));
        lp.topMargin = Style.dp(this, 6);
        root.addView(rule, lp);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        buildBody(body);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));

        mButton = Style.button(this, "");
        mButton.setOnClickListener(v -> onButton());
        lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(mButton, lp);

        setContentView(root);
    }

    void setButton(int text) {
        mButton.setText(text);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.systemBars());
                c.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        showBattery(registerReceiver(mBatteryReceiver,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED)));
        mHandler.removeCallbacks(mTick);
        mTick.run();
    }

    @Override
    protected void onStop() {
        mHandler.removeCallbacks(mTick);
        unregisterReceiver(mBatteryReceiver);
        super.onStop();
    }

    /** Runs again right away, e.g. after a button. */
    void refreshSoon() {
        mHandler.removeCallbacks(mTick);
        mHandler.postDelayed(mTick, 100);
    }

    private void tick() {
        if (update()) {
            mSawActive = true;
        } else if (mSawActive && !holdOpen()) {
            finish();
        }
    }

    private void showBattery(Intent b) {
        if (b == null) {
            return;
        }
        int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int status = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        int pct = level < 0 || scale <= 0 ? -1 : Math.round(100f * level / scale);
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
        mBattery.set(pct, charging);
        mBatteryText.setText(pct < 0 ? "" : pct + "%");
    }
}
