package dev.walkman.zx507.modes;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** The screens' few icons, drawn as paths so the app carries no artwork. */
final class Glyph extends View {
    static final int PREV = 0;
    static final int PLAY = 1;
    static final int PAUSE = 2;
    static final int NEXT = 3;
    static final int NOTE = 4;
    static final int APPS = 5;  // four squares
    static final int GEAR = 6;
    static final int BACK = 7;  // a chevron pointing left

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();
    private int mKind;

    Glyph(Context c, int kind, int color) {
        super(c);
        mKind = kind;
        mPaint.setColor(color);
        mPaint.setStyle(Paint.Style.FILL);
    }

    void setKind(int kind) {
        if (kind != mKind) {
            mKind = kind;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float s = Math.min(w, h) * 0.42f; // half the drawn size
        float cx = w / 2, cy = h / 2;
        mPath.reset();
        switch (mKind) {
            case PLAY:
                mPath.moveTo(cx - s * 0.7f, cy - s);
                mPath.lineTo(cx + s, cy);
                mPath.lineTo(cx - s * 0.7f, cy + s);
                mPath.close();
                canvas.drawPath(mPath, mPaint);
                break;
            case PAUSE: {
                float bar = s * 0.55f, gap = s * 0.35f;
                canvas.drawRoundRect(new RectF(cx - gap - bar, cy - s, cx - gap, cy + s),
                        s * 0.1f, s * 0.1f, mPaint);
                canvas.drawRoundRect(new RectF(cx + gap, cy - s, cx + gap + bar, cy + s),
                        s * 0.1f, s * 0.1f, mPaint);
                break;
            }
            case PREV:
            case NEXT: {
                float d = mKind == NEXT ? 1 : -1;
                float k = s * 0.75f;
                // Two triangles pointing the same way, then the end bar.
                mPath.moveTo(cx - d * k * 1.2f, cy - k);
                mPath.lineTo(cx, cy);
                mPath.lineTo(cx - d * k * 1.2f, cy + k);
                mPath.close();
                mPath.moveTo(cx - d * k * 0.1f, cy - k);
                mPath.lineTo(cx + d * k * 1.1f, cy);
                mPath.lineTo(cx - d * k * 0.1f, cy + k);
                mPath.close();
                canvas.drawPath(mPath, mPaint);
                float x = cx + d * k * 1.1f;
                canvas.drawRect(Math.min(x, x + d * s * 0.22f), cy - k,
                        Math.max(x, x + d * s * 0.22f), cy + k, mPaint);
                break;
            }
            case NOTE: {
                // Two eighth notes on a beam.
                float r = s * 0.28f;
                float x1 = cx - s * 0.55f, x2 = cx + s * 0.55f, y = cy + s * 0.55f;
                canvas.drawOval(new RectF(x1 - r * 1.3f, y - r, x1 + r * 0.7f, y + r), mPaint);
                canvas.drawOval(new RectF(x2 - r * 1.3f, y - r * 1.4f, x2 + r * 0.7f,
                        y + r * 0.6f), mPaint);
                float stem = s * 0.12f;
                canvas.drawRect(x1 + r * 0.7f - stem, cy - s * 0.75f, x1 + r * 0.7f, y, mPaint);
                canvas.drawRect(x2 + r * 0.7f - stem, cy - s * 0.95f, x2 + r * 0.7f,
                        y - r * 0.4f, mPaint);
                mPath.moveTo(x1 + r * 0.7f - stem, cy - s * 0.75f);
                mPath.lineTo(x2 + r * 0.7f, cy - s * 0.95f);
                mPath.lineTo(x2 + r * 0.7f, cy - s * 0.95f + s * 0.25f);
                mPath.lineTo(x1 + r * 0.7f - stem, cy - s * 0.75f + s * 0.25f);
                mPath.close();
                canvas.drawPath(mPath, mPaint);
                break;
            }
            case APPS: {
                float g = s * 0.22f, side = (s * 1.7f - g) / 2, r = side * 0.2f;
                float left = cx - s * 0.85f, top = cy - s * 0.85f;
                for (int i = 0; i < 2; i++) {
                    for (int j = 0; j < 2; j++) {
                        float x = left + i * (side + g), y = top + j * (side + g);
                        canvas.drawRoundRect(x, y, x + side, y + side, r, r, mPaint);
                    }
                }
                break;
            }
            case GEAR: {
                // A ring with eight teeth.
                float ro = s * 0.72f, ri = s * 0.3f, tw = s * 0.34f, th = s * 0.3f;
                mPath.setFillType(Path.FillType.EVEN_ODD);
                mPath.addCircle(cx, cy, ro, Path.Direction.CW);
                mPath.addCircle(cx, cy, ri, Path.Direction.CW);
                canvas.drawPath(mPath, mPaint);
                mPath.setFillType(Path.FillType.WINDING);
                for (int i = 0; i < 8; i++) {
                    canvas.save();
                    canvas.rotate(i * 45f, cx, cy);
                    canvas.drawRoundRect(cx - tw / 2, cy - ro - th, cx + tw / 2, cy - ro + th / 2,
                            tw * 0.2f, tw * 0.2f, mPaint);
                    canvas.restore();
                }
                break;
            }
            case BACK: {
                mPaint.setStyle(Paint.Style.STROKE);
                mPaint.setStrokeWidth(s * 0.24f);
                mPaint.setStrokeCap(Paint.Cap.ROUND);
                mPaint.setStrokeJoin(Paint.Join.ROUND);
                mPath.moveTo(cx + s * 0.35f, cy - s * 0.8f);
                mPath.lineTo(cx - s * 0.45f, cy);
                mPath.lineTo(cx + s * 0.35f, cy + s * 0.8f);
                canvas.drawPath(mPath, mPaint);
                mPaint.setStyle(Paint.Style.FILL);
                break;
            }
            default:
                break;
        }
    }
}
