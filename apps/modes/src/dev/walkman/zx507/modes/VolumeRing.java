package dev.walkman.zx507.modes;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** The Walkman's volume step (0-120) as a large number in a 270-degree arc. */
final class VolumeRing extends View {
    static final int MAX = 120;

    private final Paint mTrack = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mArc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mNumber = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mCaption = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mOval = new RectF();
    private final String mLabel;
    private final String mMuteLabel;
    private int mStep = -1;
    private boolean mMuted;

    VolumeRing(Context c) {
        super(c);
        mLabel = c.getString(R.string.screen_volume);
        mMuteLabel = c.getString(R.string.screen_muted);
        float w = Style.dp(c, 3);
        mTrack.setStyle(Paint.Style.STROKE);
        mTrack.setStrokeWidth(w);
        mTrack.setStrokeCap(Paint.Cap.ROUND);
        mTrack.setColor(Style.LINE);
        mArc.set(mTrack);
        mArc.setColor(Style.GOLD);
        mNumber.setTypeface(Style.LIGHT);
        mNumber.setTextAlign(Paint.Align.CENTER);
        mCaption.setTypeface(Style.MEDIUM);
        mCaption.setTextAlign(Paint.Align.CENTER);
        mCaption.setColor(Style.MUTED);
        mCaption.setLetterSpacing(0.18f);
    }

    /** step -1: unknown. */
    void set(int step, boolean muted) {
        if (step != mStep || muted != mMuted) {
            mStep = step;
            mMuted = muted;
            invalidate();
        }
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int size = Math.min(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec));
        setMeasuredDimension(size, size);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float size = Math.min(getWidth(), getHeight());
        float pad = mTrack.getStrokeWidth() * 2;
        mOval.set(pad, pad, size - pad, size - pad);
        mOval.offset((getWidth() - size) / 2, (getHeight() - size) / 2);
        canvas.drawArc(mOval, 135, 270, false, mTrack);
        boolean known = mStep >= 0 && mStep <= MAX;
        if (known && mStep > 0) {
            mArc.setColor(mMuted ? Style.MUTED : Style.GOLD);
            canvas.drawArc(mOval, 135, 270f * mStep / MAX, false, mArc);
        }
        float cx = mOval.centerX(), cy = mOval.centerY();
        mNumber.setTextSize(size * 0.30f);
        mNumber.setColor(mMuted ? Style.MUTED : Style.TEXT);
        canvas.drawText(known ? Integer.toString(mStep) : "–", cx, cy + size * 0.10f, mNumber);
        mCaption.setTextSize(size * 0.065f);
        mCaption.setColor(mMuted ? Style.WARN : Style.MUTED);
        canvas.drawText(mMuted ? mMuteLabel : mLabel, cx, cy + size * 0.30f, mCaption);
    }
}
