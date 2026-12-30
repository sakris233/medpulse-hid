package com.bletyper.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

/**
 * Uniform 1.5dp monochrome linear vector icon set drawn via native Canvas/Path.
 * Zero third-party libraries and zero decorative emojis.
 */
public final class UiIcons {

    public enum Icon {
        HOME,
        DOC,
        LIBRARY,
        SETTINGS,
        USER_PLUS,
        MIC,
        CAMERA,
        TEMPLATE,
        BLUETOOTH,
        CPU,
        SEARCH,
        CHECK,
        CHECK_ALL,
        ALERT,
        EDIT,
        TRASH,
        PLUS,
        CLOSE,
        CHEVRON_RIGHT,
        CHEVRON_DOWN,
        EYE,
        EYE_OFF,
        PLAY,
        PAUSE,
        SKIP_FORWARD,
        SEND,
        STOP,
        SHIELD,
        ARCHIVE,
        UPLOAD,
        DOWNLOAD,
        REFRESH,
        CLOCK,
        IMAGE,
        SPLIT,
        COPY,
        PULSE,
        STAR,
        STAR_FILLED,
        GRID,
        LIST,
        CHEVRON_LEFT,
        CALENDAR
    }

    private UiIcons() {
    }

    public static Drawable create(Context context, Icon icon, int sizeDp, int color) {
        float density = context.getResources().getDisplayMetrics().density;
        int px = Math.round(sizeDp * density);
        VectorIconDrawable drawable = new VectorIconDrawable(icon, color, 1.5f * density, px);
        drawable.setBounds(0, 0, px, px);
        return drawable;
    }

    public static ImageView makeIconView(Context context, Icon icon, int sizeDp, int color) {
        ImageView iv = new ImageView(context);
        iv.setImageDrawable(create(context, icon, sizeDp, color));
        iv.setScaleType(ImageView.ScaleType.CENTER);
        return iv;
    }

    private static final class VectorIconDrawable extends Drawable {
        private final Icon icon;
        private final Paint paint;
        private final int intrinsicPx;

        VectorIconDrawable(Icon icon, int color, float strokePx, int intrinsicPx) {
            this.icon = icon;
            this.intrinsicPx = intrinsicPx;
            this.paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            this.paint.setStyle(Paint.Style.STROKE);
            this.paint.setStrokeCap(Paint.Cap.ROUND);
            this.paint.setStrokeJoin(Paint.Join.ROUND);
            this.paint.setStrokeWidth(strokePx);
            this.paint.setColor(color);
        }

        @Override
        public int getIntrinsicWidth() {
            return intrinsicPx;
        }

        @Override
        public int getIntrinsicHeight() {
            return intrinsicPx;
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            c.save();
            float scale = Math.min(b.width(), b.height()) / 24f;
            float dx = b.left + (b.width() - 24f * scale) / 2f;
            float dy = b.top + (b.height() - 24f * scale) / 2f;
            c.translate(dx, dy);
            c.scale(scale, scale);
            // Keep stroke consistent in viewBox coordinates (~1.65 in 24px grid)
            paint.setStrokeWidth(1.65f);
            drawGlyph(c, paint, icon);
            c.restore();
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        private static void drawGlyph(Canvas c, Paint p, Icon icon) {
            Path path = new Path();
            switch (icon) {
                case HOME:
                    path.moveTo(3, 10.5f);
                    path.lineTo(12, 3.5f);
                    path.lineTo(21, 10.5f);
                    c.drawPath(path, p);
                    Path body = new Path();
                    body.moveTo(5.5f, 9.5f);
                    body.lineTo(5.5f, 20f);
                    body.lineTo(18.5f, 20f);
                    body.lineTo(18.5f, 9.5f);
                    c.drawPath(body, p);
                    c.drawLine(9.5f, 20f, 9.5f, 14f, p);
                    c.drawLine(9.5f, 14f, 14.5f, 14f, p);
                    c.drawLine(14.5f, 14f, 14.5f, 20f, p);
                    break;
                case DOC:
                    c.drawRoundRect(new RectF(5, 3, 19, 21), 2, 2, p);
                    c.drawLine(8.5f, 8.5f, 15.5f, 8.5f, p);
                    c.drawLine(8.5f, 12.5f, 15.5f, 12.5f, p);
                    c.drawLine(8.5f, 16.5f, 13f, 16.5f, p);
                    break;
                case LIBRARY:
                    c.drawRoundRect(new RectF(4, 4, 9.5f, 20), 1.5f, 1.5f, p);
                    c.drawRoundRect(new RectF(10, 4, 15.5f, 20), 1.5f, 1.5f, p);
                    path.moveTo(16.5f, 5f);
                    path.lineTo(20.5f, 19.5f);
                    c.drawPath(path, p);
                    break;
                case SETTINGS:
                    c.drawLine(4, 6.5f, 20, 6.5f, p);
                    c.drawCircle(9, 6.5f, 2f, p);
                    c.drawLine(4, 12f, 20, 12f, p);
                    c.drawCircle(15.5f, 12f, 2f, p);
                    c.drawLine(4, 17.5f, 20, 17.5f, p);
                    c.drawCircle(10.5f, 17.5f, 2f, p);
                    break;
                case USER_PLUS:
                    c.drawCircle(9.5f, 8f, 3.5f, p);
                    path.moveTo(3.5f, 19.5f);
                    path.quadTo(9.5f, 14.5f, 15.5f, 19.5f);
                    c.drawPath(path, p);
                    c.drawLine(18.5f, 8f, 18.5f, 14f, p);
                    c.drawLine(15.5f, 11f, 21.5f, 11f, p);
                    break;
                case MIC:
                    c.drawRoundRect(new RectF(9, 3.5f, 15, 13.5f), 3, 3, p);
                    c.drawArc(new RectF(6, 8, 18, 17), 0, 180, false, p);
                    c.drawLine(12, 17, 12, 20.5f, p);
                    c.drawLine(9, 20.5f, 15, 20.5f, p);
                    break;
                case CAMERA:
                    c.drawRoundRect(new RectF(3.5f, 6.5f, 20.5f, 19.5f), 2.5f, 2.5f, p);
                    path.moveTo(8, 6.5f);
                    path.lineTo(9.5f, 4.2f);
                    path.lineTo(14.5f, 4.2f);
                    path.lineTo(16, 6.5f);
                    c.drawPath(path, p);
                    c.drawCircle(12, 13, 3.2f, p);
                    break;
                case TEMPLATE:
                    c.drawRoundRect(new RectF(4, 4, 10.5f, 10.5f), 1.5f, 1.5f, p);
                    c.drawRoundRect(new RectF(13.5f, 4, 20, 10.5f), 1.5f, 1.5f, p);
                    c.drawRoundRect(new RectF(4, 13.5f, 10.5f, 20), 1.5f, 1.5f, p);
                    c.drawRoundRect(new RectF(13.5f, 13.5f, 20, 20), 1.5f, 1.5f, p);
                    break;
                case BLUETOOTH:
                    path.moveTo(7, 7.5f);
                    path.lineTo(16.5f, 16.5f);
                    path.lineTo(12, 20.5f);
                    path.lineTo(12, 3.5f);
                    path.lineTo(16.5f, 7.5f);
                    path.lineTo(7, 16.5f);
                    c.drawPath(path, p);
                    break;
                case CPU:
                    c.drawRoundRect(new RectF(6.5f, 6.5f, 17.5f, 17.5f), 2, 2, p);
                    c.drawRect(new RectF(10, 10, 14, 14), p);
                    c.drawLine(9.5f, 3.5f, 9.5f, 6.5f, p);
                    c.drawLine(14.5f, 3.5f, 14.5f, 6.5f, p);
                    c.drawLine(9.5f, 17.5f, 9.5f, 20.5f, p);
                    c.drawLine(14.5f, 17.5f, 14.5f, 20.5f, p);
                    c.drawLine(3.5f, 9.5f, 6.5f, 9.5f, p);
                    c.drawLine(3.5f, 14.5f, 6.5f, 14.5f, p);
                    c.drawLine(17.5f, 9.5f, 20.5f, 9.5f, p);
                    c.drawLine(17.5f, 14.5f, 20.5f, 14.5f, p);
                    break;
                case SEARCH:
                    c.drawCircle(10.8f, 10.8f, 6.2f, p);
                    c.drawLine(15.5f, 15.5f, 20f, 20f, p);
                    break;
                case CHECK:
                    path.moveTo(5, 12.5f);
                    path.lineTo(10, 17.5f);
                    path.lineTo(19, 7f);
                    c.drawPath(path, p);
                    break;
                case CHECK_ALL:
                    path.moveTo(3, 12.5f);
                    path.lineTo(7.5f, 17f);
                    path.lineTo(15.5f, 7.5f);
                    c.drawPath(path, p);
                    Path p2 = new Path();
                    p2.moveTo(10.5f, 17f);
                    p2.lineTo(20.5f, 7.5f);
                    c.drawPath(p2, p);
                    break;
                case ALERT:
                    c.drawCircle(12, 12, 8.5f, p);
                    c.drawLine(12, 7.8f, 12, 12.8f, p);
                    c.drawLine(12, 16f, 12, 16.3f, p);
                    break;
                case EDIT:
                    path.moveTo(4.5f, 19.5f);
                    path.lineTo(8.2f, 18.6f);
                    path.lineTo(18.8f, 8f);
                    path.lineTo(16f, 5.2f);
                    path.lineTo(5.4f, 15.8f);
                    path.close();
                    c.drawPath(path, p);
                    break;
                case TRASH:
                    c.drawLine(4.5f, 6.5f, 19.5f, 6.5f, p);
                    c.drawLine(9, 4f, 15, 4f, p);
                    path.moveTo(6.5f, 6.5f);
                    path.lineTo(7.5f, 19.5f);
                    path.lineTo(16.5f, 19.5f);
                    path.lineTo(17.5f, 6.5f);
                    c.drawPath(path, p);
                    c.drawLine(10.2f, 10.5f, 10.2f, 16f, p);
                    c.drawLine(13.8f, 10.5f, 13.8f, 16f, p);
                    break;
                case PLUS:
                    c.drawLine(12, 5, 12, 19, p);
                    c.drawLine(5, 12, 19, 12, p);
                    break;
                case CLOSE:
                    c.drawLine(6, 6, 18, 18, p);
                    c.drawLine(18, 6, 6, 18, p);
                    break;
                case CHEVRON_RIGHT:
                    path.moveTo(9, 6);
                    path.lineTo(15, 12);
                    path.lineTo(9, 18);
                    c.drawPath(path, p);
                    break;
                case CHEVRON_DOWN:
                    path.moveTo(6, 9);
                    path.lineTo(12, 15);
                    path.lineTo(18, 9);
                    c.drawPath(path, p);
                    break;
                case EYE:
                    path.moveTo(2.5f, 12f);
                    path.quadTo(12f, 4.5f, 21.5f, 12f);
                    path.quadTo(12f, 19.5f, 2.5f, 12f);
                    c.drawPath(path, p);
                    c.drawCircle(12f, 12f, 2.8f, p);
                    break;
                case EYE_OFF:
                    path.moveTo(3f, 12f);
                    path.quadTo(12f, 5f, 21f, 12f);
                    path.quadTo(12f, 19f, 3f, 12f);
                    c.drawPath(path, p);
                    c.drawCircle(12f, 12f, 2.6f, p);
                    c.drawLine(4.5f, 4.5f, 19.5f, 19.5f, p);
                    break;
                case PLAY:
                    path.moveTo(7.5f, 5.5f);
                    path.lineTo(18.5f, 12f);
                    path.lineTo(7.5f, 18.5f);
                    path.close();
                    c.drawPath(path, p);
                    break;
                case PAUSE:
                    c.drawRoundRect(new RectF(6.5f, 5.5f, 10.2f, 18.5f), 1f, 1f, p);
                    c.drawRoundRect(new RectF(13.8f, 5.5f, 17.5f, 18.5f), 1f, 1f, p);
                    break;
                case SKIP_FORWARD:
                    path.moveTo(5.5f, 6f);
                    path.lineTo(14.5f, 12f);
                    path.lineTo(5.5f, 18f);
                    path.close();
                    c.drawPath(path, p);
                    c.drawLine(18f, 6f, 18f, 18f, p);
                    break;
                case SEND:
                    path.moveTo(4, 12);
                    path.lineTo(19, 5);
                    path.lineTo(14.5f, 19);
                    path.lineTo(11, 13.5f);
                    path.close();
                    c.drawPath(path, p);
                    break;
                case STOP:
                    c.drawRoundRect(new RectF(6, 6, 18, 18), 2, 2, p);
                    break;
                case SHIELD:
                    path.moveTo(12, 3.5f);
                    path.lineTo(19, 6.5f);
                    path.lineTo(19, 12f);
                    path.quadTo(19, 17.5f, 12, 20.5f);
                    path.quadTo(5, 17.5f, 5, 12f);
                    path.lineTo(5, 6.5f);
                    path.close();
                    c.drawPath(path, p);
                    break;
                case ARCHIVE:
                    c.drawRoundRect(new RectF(3.5f, 4.5f, 20.5f, 8.5f), 1.5f, 1.5f, p);
                    c.drawRoundRect(new RectF(5, 8.5f, 19, 19.5f), 1.5f, 1.5f, p);
                    c.drawLine(9.5f, 13f, 14.5f, 13f, p);
                    break;
                case UPLOAD:
                    c.drawLine(12, 15.5f, 12, 5, p);
                    path.moveTo(8, 9);
                    path.lineTo(12, 5);
                    path.lineTo(16, 9);
                    c.drawPath(path, p);
                    Path uBox = new Path();
                    uBox.moveTo(5, 15.5f);
                    uBox.lineTo(5, 19.5f);
                    uBox.lineTo(19, 19.5f);
                    uBox.lineTo(19, 15.5f);
                    c.drawPath(uBox, p);
                    break;
                case DOWNLOAD:
                    c.drawLine(12, 4.5f, 12, 15, p);
                    path.moveTo(8, 11);
                    path.lineTo(12, 15);
                    path.lineTo(16, 11);
                    c.drawPath(path, p);
                    Path dBox = new Path();
                    dBox.moveTo(5, 15.5f);
                    dBox.lineTo(5, 19.5f);
                    dBox.lineTo(19, 19.5f);
                    dBox.lineTo(19, 15.5f);
                    c.drawPath(dBox, p);
                    break;
                case REFRESH:
                    c.drawArc(new RectF(4.5f, 4.5f, 19.5f, 19.5f), 30, 290, false, p);
                    path.moveTo(16.5f, 4.5f);
                    path.lineTo(19.5f, 7.5f);
                    path.lineTo(15.5f, 9f);
                    c.drawPath(path, p);
                    break;
                case CLOCK:
                    c.drawCircle(12, 12, 8.5f, p);
                    c.drawLine(12, 7.5f, 12, 12, p);
                    c.drawLine(12, 12, 15.5f, 14, p);
                    break;
                case IMAGE:
                    c.drawRoundRect(new RectF(4, 4.5f, 20, 19.5f), 2, 2, p);
                    c.drawCircle(9, 9.5f, 1.5f, p);
                    path.moveTo(5.5f, 17.5f);
                    path.lineTo(11, 12.5f);
                    path.lineTo(14.5f, 15.5f);
                    path.lineTo(16.5f, 13.5f);
                    path.lineTo(19, 16.5f);
                    c.drawPath(path, p);
                    break;
                case SPLIT:
                    c.drawRoundRect(new RectF(4, 4, 20, 9.5f), 1.5f, 1.5f, p);
                    c.drawRoundRect(new RectF(4, 14.5f, 20, 20), 1.5f, 1.5f, p);
                    break;
                case COPY:
                    c.drawRoundRect(new RectF(8, 8, 19.5f, 19.5f), 2, 2, p);
                    path.moveTo(16, 8);
                    path.lineTo(16, 5.5f);
                    path.lineTo(5.5f, 5.5f);
                    path.lineTo(5.5f, 16f);
                    path.lineTo(8, 16f);
                    c.drawPath(path, p);
                    break;
                case PULSE:
                    path.moveTo(3, 12.5f);
                    path.lineTo(7, 12.5f);
                    path.lineTo(9.5f, 6.5f);
                    path.lineTo(13, 17.5f);
                    path.lineTo(16, 11f);
                    path.lineTo(18, 12.5f);
                    path.lineTo(21, 12.5f);
                    c.drawPath(path, p);
                    break;
                case STAR:
                case STAR_FILLED:
                    path.moveTo(12f, 3.2f);
                    path.lineTo(14.7f, 8.7f);
                    path.lineTo(20.8f, 9.6f);
                    path.lineTo(16.4f, 13.8f);
                    path.lineTo(17.4f, 19.9f);
                    path.lineTo(12f, 17f);
                    path.lineTo(6.6f, 19.9f);
                    path.lineTo(7.6f, 13.8f);
                    path.lineTo(3.2f, 9.6f);
                    path.lineTo(9.3f, 8.7f);
                    path.close();
                    if (icon == Icon.STAR_FILLED) {
                        Paint.Style prev = p.getStyle();
                        p.setStyle(Paint.Style.FILL_AND_STROKE);
                        c.drawPath(path, p);
                        p.setStyle(prev);
                    } else {
                        c.drawPath(path, p);
                    }
                    break;
                case GRID:
                    c.drawRoundRect(new RectF(4, 4, 10.5f, 10.5f), 1.5f, 1.5f, p);
                    c.drawRoundRect(new RectF(13.5f, 4, 20, 10.5f), 1.5f, 1.5f, p);
                    c.drawRoundRect(new RectF(4, 13.5f, 10.5f, 20), 1.5f, 1.5f, p);
                    c.drawRoundRect(new RectF(13.5f, 13.5f, 20, 20), 1.5f, 1.5f, p);
                    break;
                case LIST:
                    c.drawLine(8, 6.5f, 20, 6.5f, p);
                    c.drawLine(8, 12f, 20, 12f, p);
                    c.drawLine(8, 17.5f, 20, 17.5f, p);
                    c.drawCircle(4.5f, 6.5f, 0.8f, p);
                    c.drawCircle(4.5f, 12f, 0.8f, p);
                    c.drawCircle(4.5f, 17.5f, 0.8f, p);
                    break;
                case CHEVRON_LEFT:
                    path.moveTo(15, 6);
                    path.lineTo(9, 12);
                    path.lineTo(15, 18);
                    c.drawPath(path, p);
                    break;
                case CALENDAR:
                    c.drawRoundRect(new RectF(4, 5.5f, 20, 20), 2, 2, p);
                    c.drawLine(4, 10, 20, 10, p);
                    c.drawLine(8.5f, 3.5f, 8.5f, 7, p);
                    c.drawLine(15.5f, 3.5f, 15.5f, 7, p);
                    break;
            }
        }
    }
}
