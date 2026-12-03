package de.lernstift;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.function.BooleanSupplier;

final class BoardMinimap extends View {
    private static final Rect BOARD = new Rect(0, 0, BoardSession.SIZE, BoardSession.SIZE);
    private final InkView ink;
    private final BooleanSupplier navigatingAllowed;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF map = new RectF();
    private final RectF viewport = new RectF();
    private Bitmap preview;
    private Canvas previewCanvas;
    private float scale;
    private boolean stale = true;

    BoardMinimap(Context context, InkView ink, BooleanSupplier navigatingAllowed) {
        super(context);
        this.ink = ink;
        this.navigatingAllowed = navigatingAllowed;
    }

    void boardChanged() {
        stale = true;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        float padding = 5 * getResources().getDisplayMetrics().density;
        map.set(padding, padding, width - padding, height - padding);
        scale = map.width() / BoardSession.SIZE;
        if (preview == null) {
            preview = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888);
            preview.setDensity(Bitmap.DENSITY_NONE);
            previewCanvas = new Canvas(preview);
            float ratio = (float) preview.getWidth() / BoardSession.SIZE;
            previewCanvas.scale(ratio, ratio);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        BoardSession board = ink.board();
        if (board == null || preview == null) {
            return;
        }
        if (stale) {
            preview.eraseColor(Color.WHITE);
            board.layer.draw(previewCanvas, BOARD);
            stale = false;
        }
        canvas.drawColor(Color.WHITE);
        canvas.drawBitmap(preview, null, map, paint);
        RectF shown = ink.viewport().visibleArea();
        viewport.set(map.left + shown.left * scale, map.top + shown.top * scale,
                map.left + shown.right * scale, map.top + shown.bottom * scale);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x22000000);
        canvas.drawRect(viewport, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2);
        paint.setColor(Color.BLACK);
        canvas.drawRect(viewport, paint);
        canvas.drawRect(1, 1, getWidth() - 1, getHeight() - 1, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (ink.viewport() == null || scale <= 0 || !navigatingAllowed.getAsBoolean()) {
            return true;
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE
                || action == MotionEvent.ACTION_UP) {
            ink.viewport().centerOn((event.getX() - map.left) / scale, (event.getY() - map.top) / scale);
        }
        if (action == MotionEvent.ACTION_UP) {
            performClick();
        }
        return true;
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }
}
