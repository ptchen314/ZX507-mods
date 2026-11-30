package dev.walkman.zx507.modes;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** A battery outline filled to the level, with a bolt while charging. */
final class BatteryView extends View {
    private final Paint mLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mBolt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();
    private int mLevel = -1;
    private boolean mCharging;

    BatteryView(Context c) {
        super(c);
        mLine.setStyle(Paint.Style.STROKE);
        mLine.setStrokeWidth(Style.dp(c, 1.2f));
        mLine.setColor(Style.MUTED);
        mFill.setStyle(Paint.Style.FILL);
        mBolt.setStyle(Paint.Style.FILL);
        mBolt.setColor(Style.BLACK);
    }

    void set(int percent, boolean charging) {
        if (percent != mLevel || charging != mCharging) {
            mLevel = percent;
            mCharging = charging;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float sw = mLine.getStrokeWidth();
        float nub = getWidth() * 0.08f;
        RectF body = new RectF(sw, sw, getWidth() - nub - sw, getHeight() - sw);
        float r = getHeight() * 0.18f;
        canvas.drawRoundRect(body, r, r, mLine);
        mFill.setColor(Style.MUTED);
        canvas.drawRect(body.right + sw, getHeight() * 0.32f, getWidth(), getHeight() * 0.68f,
                mFill);
        if (mLevel < 0) {
            return;
        }
        float in = sw * 1.8f;
        RectF fill = new RectF(body.left + in, body.top + in, body.right - in, body.bottom - in);
        fill.right = fill.left + fill.width() * Math.max(0, Math.min(100, mLevel)) / 100f;
        mFill.setColor(mLevel <= 15 && !mCharging ? Style.WARN : Style.GOLD);
        canvas.drawRect(fill, mFill);
        if (mCharging) {
            float cx = body.centerX(), cy = body.centerY(), h = body.height() * 0.42f;
            mPath.reset();
            mPath.moveTo(cx + h * 0.25f, cy - h);
            mPath.lineTo(cx - h * 0.55f, cy + h * 0.12f);
            mPath.lineTo(cx - h * 0.02f, cy + h * 0.12f);
            mPath.lineTo(cx - h * 0.25f, cy + h);
            mPath.lineTo(cx + h * 0.55f, cy - h * 0.12f);
            mPath.lineTo(cx + h * 0.02f, cy - h * 0.12f);
            mPath.close();
            // Black on the gold fill, gold where the fill does not reach.
            mBolt.setColor(fill.right > cx ? Style.BLACK : Style.GOLD);
            canvas.drawPath(mPath, mBolt);
        }
    }
}
