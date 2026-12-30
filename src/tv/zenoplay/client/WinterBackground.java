package tv.zenoplay.client;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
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
        burst(canvas, 156, 79, 58, 0x445deec1);
        burst(canvas, 335, 32, 30, 0x55ffcc75);
        burst(canvas, 956, 488, 76, 0x425deec1);
        burst(canvas, 885, 527, 35, 0x55ffcc75);
        canvas.restore();
    }

    private void burst(Canvas canvas, float x, float y, float radius, int color) {
        paint.setStrokeWidth(1.3f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(color);
        for (int ray = 0; ray < 24; ray++) {
            double angle = ray * Math.PI / 12;
            float dx = (float)Math.cos(angle) * radius;
            float dy = (float)Math.sin(angle) * radius;
            float length = ray % 2 == 0 ? .9f : .62f;
            canvas.drawLine(x + dx*.24f, y + dy*.24f, x + dx*length, y + dy*length, paint);
            canvas.drawCircle(x + dx*(length+.1f), y + dy*(length+.1f), 1.4f, paint);
        }
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
