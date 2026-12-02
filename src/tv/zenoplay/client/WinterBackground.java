package tv.zenoplay.client;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

final class WinterBackground extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    @Override public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        canvas.drawColor(0xff101722);
        canvas.save();
        canvas.translate(bounds.left, bounds.top);
        canvas.scale(bounds.width() / 1000f, bounds.height() / 560f);
        paint.setColor(0x185deec1);
        for (int i = 0; i < 36; i++) {
            float x = 20 + i * 137 % 960;
            float y = 16 + i * 79 % 525;
            canvas.drawCircle(x, y, 0.8f + i % 3 * 0.55f, paint);
        }
        paint.setStrokeWidth(1);
        for (int i = 0; i < 9; i++) {
            float x = 20 + i * 119 % 970;
            float y = 22 + i * 171 % 520;
            for (int arm = 0; arm < 3; arm++) {
                double angle = arm * Math.PI / 3;
                float dx = (float) Math.cos(angle) * 5;
                float dy = (float) Math.sin(angle) * 5;
                canvas.drawLine(x - dx, y - dy, x + dx, y + dy, paint);
            }
        }
        paint.setColor(0x225deec1);
        for (int i = 0; i < 3; i++) {
            Path tree = new Path();
            tree.moveTo(970, 475 + i * 13);
            tree.lineTo(950 - i * 4, 506 + i * 13);
            tree.lineTo(990 + i * 4, 506 + i * 13);
            tree.close();
            canvas.drawPath(tree, paint);
        }
        paint.setColor(0x30f7cc85);
        canvas.drawCircle(970, 471, 3, paint);
        canvas.restore();
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
