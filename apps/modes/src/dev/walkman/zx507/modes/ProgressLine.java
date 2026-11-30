package dev.walkman.zx507.modes;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/**
 * How far the phone's track has played: a thin line, gold up to a small knob. Display only:
 * AVRCP gives the position but most phones ignore a seek from the receiver. With no position
 * known it is the bare line.
 */
final class ProgressLine extends View {
    private final Paint mLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mDone = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mKnob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float mFraction = -1;

    ProgressLine(Context c) {
        super(c);
        float w = Style.dp(c, 3);
        mLine.setColor(Style.LINE);
        mLine.setStrokeWidth(w);
        mLine.setStrokeCap(Paint.Cap.ROUND);
        mDone.setColor(Style.GOLD);
        mDone.setStrokeWidth(w);
        mDone.setStrokeCap(Paint.Cap.ROUND);
        mKnob.setColor(Style.TEXT);
    }

    /** 0..1, or below 0 when not known. */
    void set(float fraction) {
        if (fraction > 1) {
            fraction = 1;
        }
        if ((fraction < 0) != (mFraction < 0) || Math.abs(fraction - mFraction) > 0.0005f) {
            mFraction = fraction;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float r = Style.dp(getContext(), 5);
        float left = r, right = getWidth() - r, cy = getHeight() / 2f;
        canvas.drawLine(left, cy, right, cy, mLine);
        if (mFraction >= 0) {
            float x = left + (right - left) * mFraction;
            canvas.drawLine(left, cy, x, cy, mDone);
            canvas.drawCircle(x, cy, r, mKnob);
        }
    }
}
