package com.shuto.happyvalley.niopowerswapassist.feature.vehicle.remote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * New guard-live icon set. Deliberately independent of the old remote-video
 * widgets/icons; paths are drawn from scratch for the HUD redesign.
 */
public class GuardIconView extends View {
    public static final int BACK = 0;
    public static final int ROTATE = 1;
    public static final int FULLSCREEN = 2;
    public static final int FRONT = 3;
    public static final int REAR = 4;
    public static final int LEFT = 5;
    public static final int RIGHT = 6;
    public static final int MIRROR_EXPAND = 7;
    public static final int MIRROR_FOLD = 8;
    public static final int QUALITY_SD = 9;
    public static final int QUALITY_HD = 10;
    public static final int SHIELD = 11;

    private final int kind;
    private final int color;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;

    public GuardIconView(Context context, int kind, int color) {
        super(context);
        this.kind = kind;
        this.color = color;
        density = context.getResources().getDisplayMetrics().density;
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.7f * density);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        float s = Math.min(w, h);
        float ox = (w - s) / 2f;
        float oy = (h - s) / 2f;
        c.save();
        c.translate(ox, oy);
        c.scale(s / 24f, s / 24f);
        Path p = new Path();
        RectF r = new RectF();
        switch (kind) {
            case BACK:
                p.moveTo(14.5f, 5.5f); p.lineTo(8f, 12f); p.lineTo(14.5f, 18.5f);
                c.drawPath(p, paint);
                break;
            case ROTATE:
                r.set(6.5f, 3.5f, 17.5f, 20.5f);
                c.drawRoundRect(r, 2.6f, 2.6f, paint);
                r.set(4.5f, 6f, 19.5f, 18f);
                c.drawArc(r, -62f, 124f, false, paint);
                p.moveTo(18.2f, 6.4f); p.lineTo(19.6f, 9.6f); p.lineTo(16.3f, 9.2f);
                c.drawPath(p, paint);
                break;
            case FULLSCREEN:
                p.moveTo(5f, 9f); p.lineTo(5f, 5f); p.lineTo(9f, 5f);
                p.moveTo(15f, 5f); p.lineTo(19f, 5f); p.lineTo(19f, 9f);
                p.moveTo(5f, 15f); p.lineTo(5f, 19f); p.lineTo(9f, 19f);
                p.moveTo(15f, 19f); p.lineTo(19f, 19f); p.lineTo(19f, 14.5f);
                c.drawPath(p, paint);
                break;
            case FRONT:
            case REAR:
                p.moveTo(5f, 14f); p.lineTo(6.4f, 8.4f);
                p.quadTo(7f, 6.4f, 9f, 6.4f); p.lineTo(15f, 6.4f);
                p.quadTo(17f, 6.4f, 17.6f, 8.4f); p.lineTo(19f, 14f);
                p.lineTo(19f, 18f); p.lineTo(5f, 18f); p.close();
                c.drawPath(p, paint);
                if (kind == FRONT) { p.reset(); p.moveTo(12f, 15f); p.lineTo(12f, 9f); p.moveTo(9.6f, 11.4f); p.lineTo(12f, 9f); p.lineTo(14.4f, 11.4f); }
                else { p.reset(); p.moveTo(12f, 9f); p.lineTo(12f, 15f); p.moveTo(9.6f, 12.6f); p.lineTo(12f, 15f); p.lineTo(14.4f, 12.6f); }
                c.drawPath(p, paint);
                break;
            case LEFT:
            case RIGHT:
                r.set(4f, 5f, 20f, 19f);
                c.drawRoundRect(r, 3f, 3f, paint);
                if (kind == LEFT) { p.moveTo(15f, 12f); p.lineTo(9f, 12f); p.moveTo(11.3f, 9.7f); p.lineTo(8.8f, 12f); p.lineTo(11.3f, 14.3f); }
                else { p.moveTo(9f, 12f); p.lineTo(15f, 12f); p.moveTo(12.7f, 9.7f); p.lineTo(15.2f, 12f); p.lineTo(12.7f, 14.3f); }
                c.drawPath(p, paint);
                break;
            case MIRROR_EXPAND:
                r.set(4.5f, 8f, 12.5f, 16f); c.drawRoundRect(r, 2f, 2f, paint);
                p.moveTo(14f, 12f); p.lineTo(20f, 12f); p.moveTo(17.6f, 9.6f); p.lineTo(20f, 12f); p.lineTo(17.6f, 14.4f);
                c.drawPath(p, paint);
                break;
            case MIRROR_FOLD:
                r.set(4.5f, 8f, 12.5f, 16f); c.drawRoundRect(r, 2f, 2f, paint);
                p.moveTo(20f, 12f); p.lineTo(14f, 12f); p.moveTo(16.4f, 9.6f); p.lineTo(14f, 12f); p.lineTo(16.4f, 14.4f);
                c.drawPath(p, paint);
                break;
            case QUALITY_SD:
                r.set(5f, 5f, 19f, 19f); c.drawRoundRect(r, 2.4f, 2.4f, paint);
                break;
            case QUALITY_HD:
                r.set(3.5f, 4.5f, 20.5f, 19.5f); c.drawRoundRect(r, 2.4f, 2.4f, paint);
                p.moveTo(8f, 15f); p.lineTo(8f, 9f); p.moveTo(12f, 15f); p.lineTo(12f, 9f); p.moveTo(16f, 15f); p.lineTo(16f, 9f);
                c.drawPath(p, paint);
                break;
            case SHIELD:
                p.moveTo(12f, 3.2f); p.lineTo(19f, 6f); p.lineTo(19f, 11.4f);
                p.quadTo(19f, 17.4f, 12f, 20.8f); p.quadTo(5f, 17.4f, 5f, 11.4f);
                p.lineTo(5f, 6f); p.close(); c.drawPath(p, paint);
                p.reset(); p.moveTo(8.8f, 12f); p.lineTo(11f, 14.2f); p.lineTo(15.4f, 9.8f); c.drawPath(p, paint);
                break;
            default:
                c.drawCircle(12f, 12f, 7f, paint);
        }
        c.restore();
    }
}
