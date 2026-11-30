package dev.walkman.zx507.modes;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The USB DAC page: whether the computer is playing, the rate it plays at (the gadget is
 * always 24-bit stereo PCM), and the Walkman's volume step, which the computer's volume
 * slider moves. All of it from UsbDac's properties.
 */
public class UsbDacActivity extends ModeScreen {
    private TextView mStatus;
    private View mDot;
    private TextView mRate;
    private TextView mUnit;
    private TextView mBits;
    private VolumeRing mVolume;
    private boolean mFailed;

    @Override
    CharSequence title() {
        return getString(R.string.usbdac_label);
    }

    @Override
    void buildBody(LinearLayout body) {
        body.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));

        LinearLayout status = new LinearLayout(this);
        status.setGravity(Gravity.CENTER_VERTICAL);
        mDot = new View(this);
        android.graphics.drawable.GradientDrawable dot =
                new android.graphics.drawable.GradientDrawable();
        dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        dot.setColor(Style.MUTED);
        mDot.setBackground(dot);
        int d = Style.dp(this, 8);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(d, d);
        lp.rightMargin = Style.dp(this, 10);
        status.addView(mDot, lp);
        mStatus = Style.text(this, 15, Style.TEXT, Style.MEDIUM);
        status.addView(mStatus);
        body.addView(status, new LinearLayout.LayoutParams(-2, -2));

        body.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));

        body.addView(Style.label(this, "PCM"), new LinearLayout.LayoutParams(-2, -2));
        LinearLayout rate = new LinearLayout(this);
        rate.setGravity(Gravity.BOTTOM);
        rate.setBaselineAligned(true);
        mRate = Style.text(this, 64, Style.TEXT, Style.LIGHT);
        rate.addView(mRate);
        mUnit = Style.text(this, 20, Style.MUTED, Style.LIGHT);
        mUnit.setText(" kHz");
        rate.addView(mUnit);
        lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Style.dp(this, 10);
        body.addView(rate, lp);
        mBits = Style.text(this, 16, Style.GOLD, Style.MEDIUM);
        mBits.setLetterSpacing(0.06f);
        lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Style.dp(this, 10);
        body.addView(mBits, lp);

        body.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));

        mVolume = new VolumeRing(this);
        int ring = Style.dp(this, 168);
        body.addView(mVolume, new LinearLayout.LayoutParams(ring, ring));

        TextView route = Style.text(this, 13, Style.MUTED, Style.MEDIUM);
        route.setText(R.string.screen_usbdac_route);
        lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Style.dp(this, 4);
        body.addView(route, lp);

        body.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
    }

    @Override
    boolean update() {
        String state = Props.get(UsbDac.STATE);
        String error = Props.get(UsbDac.ERROR);
        boolean requested = UsbDac.requested();
        boolean on = "on".equals(state);
        int[] info = on ? UsbDac.info() : new int[] {-1, -1, -1};
        boolean playing = on && info[0] > 0;

        int dot = Style.MUTED;
        if (on) {
            mStatus.setText(playing ? R.string.screen_usbdac_playing
                    : R.string.screen_usbdac_waiting);
            dot = playing ? Style.GOLD : Style.MUTED;
        } else if (requested || "stopping".equals(state)) {
            mStatus.setText(R.string.screen_switching);
        } else if ("stuck".equals(state)) {
            mStatus.setText(getString(R.string.screen_failed, "USB still bound"));
            dot = Style.WARN;
        } else if (!error.isEmpty()) {
            mStatus.setText(getString(R.string.screen_failed, error));
            dot = Style.WARN;
        } else {
            mStatus.setText(R.string.screen_usbdac_off);
        }
        ((android.graphics.drawable.GradientDrawable) mDot.getBackground()).setColor(dot);
        mFailed = !requested && ("stuck".equals(state) || !error.isEmpty());

        mRate.setText(playing ? Style.khz(info[0]) : "–");
        mRate.setTextColor(playing ? Style.TEXT : Style.MUTED);
        mUnit.setVisibility(playing ? View.VISIBLE : View.GONE);
        mBits.setText(playing ? getString(R.string.screen_bits, 24) : " ");
        mVolume.set(on ? info[1] : -1, on && info[2] == 1);

        boolean active = requested || on || "stopping".equals(state);
        setButton(active ? R.string.screen_usbdac_end : R.string.screen_usbdac_start);
        return active;
    }

    @Override
    boolean holdOpen() {
        return mFailed;
    }

    @Override
    void onButton() {
        UsbDac.request(!UsbDac.requested());
        refreshSoon();
    }
}
