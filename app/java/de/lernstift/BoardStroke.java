package de.lernstift;

import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;

import java.nio.ByteBuffer;
import java.util.Arrays;

final class BoardStroke {
    static final float ORIGINAL_WIDTH = 4f;

    final InkLayer.Tool tool;
    final int color;
    final float width;
    private final float[] points;

    private BoardStroke(InkLayer.Tool tool, int color, float width, float[] points) {
        this.tool = tool;
        this.color = color;
        this.width = width;
        this.points = points;
    }

    void replay(InkLayer layer) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(color);
        paint.setStrokeWidth(width);
        paint.setStrokeCap(Paint.Cap.ROUND);
        if (tool == InkLayer.Tool.PIXEL_ERASER) {
            paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        }
        InkLayer.Stroke stroke = new InkLayer.Stroke(paint, tool);
        layer.apply(stroke, points[0], points[1], points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) {
            layer.apply(stroke, points[i - 2], points[i - 1], points[i], points[i + 1]);
        }
    }

    byte[] encode() {
        ByteBuffer data = ByteBuffer.allocate(points.length * Float.BYTES);
        data.asFloatBuffer().put(points);
        return data.array();
    }

    static BoardStroke decode(byte[] data, int tool, int color, float width) {
        if (data.length == 0 || data.length % (2 * Float.BYTES) != 0
                || tool < 0 || tool >= InkLayer.Tool.values().length
                || !Float.isFinite(width) || width <= 0f) {
            throw new IllegalArgumentException("Invalid board stroke");
        }
        float[] points = new float[data.length / Float.BYTES];
        ByteBuffer.wrap(data).asFloatBuffer().get(points);
        return new BoardStroke(InkLayer.Tool.values()[tool], color, width, points);
    }

    static final class Draft {
        private final InkLayer.Stroke stroke;
        private float[] points = new float[64];
        private int size;

        Draft(InkLayer.Stroke stroke, float x, float y) {
            this.stroke = stroke;
            add(x, y);
        }

        void add(float x, float y) {
            if (size == points.length) {
                points = Arrays.copyOf(points, size * 2);
            }
            points[size++] = x;
            points[size++] = y;
        }

        BoardStroke finish() {
            return new BoardStroke(stroke.tool, stroke.paint.getColor(), stroke.paint.getStrokeWidth(),
                    Arrays.copyOf(points, size));
        }
    }
}
