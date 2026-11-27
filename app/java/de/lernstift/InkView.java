package de.lernstift;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.view.MotionEvent;
import android.view.View;

final class InkView extends View {
    private static final int STYLUS_BUTTONS =
            MotionEvent.BUTTON_STYLUS_PRIMARY | MotionEvent.BUTTON_STYLUS_SECONDARY;

    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint eraser = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Bitmap bitmap;
    private Canvas ink;
    private int pointerId = MotionEvent.INVALID_POINTER_ID;
    private boolean eraserSelected;
    private boolean touchInputEnabled;
    private boolean penOnly;
    private boolean wasErasing;
    private float lastX;
    private float lastY;

    InkView(Context context) {
        super(context);
        float density = getResources().getDisplayMetrics().density;
        pen.setColor(Color.BLACK);
        pen.setStrokeWidth(2.5f * density);
        pen.setStrokeCap(Paint.Cap.ROUND);
        eraser.setStrokeWidth(24f * density);
        eraser.setStrokeCap(Paint.Cap.ROUND);
        eraser.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
    }

    void setPenStyle(int color, float widthDp) {
        pen.setColor(color);
        pen.setStrokeWidth(widthDp * getResources().getDisplayMetrics().density);
    }

    void setTouchInput(boolean enabled, boolean penOnly) {
        touchInputEnabled = enabled;
        this.penOnly = penOnly;
    }

    void setEraserSelected(boolean selected) {
        eraserSelected = selected;
    }

    void endStroke() {
        pointerId = MotionEvent.INVALID_POINTER_ID;
    }

    void clear() {
        endStroke();
        if (ink != null) {
            ink.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
            invalidate();
        }
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        endStroke();
        if (width <= 0 || height <= 0) {
            return;
        }
        if (bitmap != null && width <= bitmap.getWidth() && height <= bitmap.getHeight()) {
            return;
        }

        Bitmap previous = bitmap;
        int bufferWidth = previous == null ? width : Math.max(width, previous.getWidth());
        int bufferHeight = previous == null ? height : Math.max(height, previous.getHeight());
        bitmap = Bitmap.createBitmap(bufferWidth, bufferHeight, Bitmap.Config.ARGB_8888);
        ink = new Canvas(bitmap);
        if (previous != null) {
            ink.drawBitmap(previous, 0, 0, null);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (bitmap != null) {
            canvas.drawBitmap(bitmap, 0, 0, null);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (touchInputEnabled) {
            handleStroke(event);
        }
        return true;
    }

    private void handleStroke(MotionEvent event) {
        int action = event.getActionMasked();
        int index = event.getActionIndex();
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_DOWN) {
            endStroke();
        }

        if (ink == null) {
            return;
        }

        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            int tool = event.getToolType(index);
            if (pointerId == MotionEvent.INVALID_POINTER_ID
                    && (isPenTool(tool) || (!penOnly && tool == MotionEvent.TOOL_TYPE_FINGER))) {
                requestUnbufferedDispatch(event);
                pointerId = event.getPointerId(index);
                lastX = event.getX(index);
                lastY = event.getY(index);
                wasErasing = isErasing(event, index);
                drawPoint(lastX, lastY, wasErasing ? eraser : pen);
                invalidate();
            }
        } else if (pointerId != MotionEvent.INVALID_POINTER_ID) {
            int activeIndex = event.findPointerIndex(pointerId);
            if (action == MotionEvent.ACTION_MOVE && activeIndex >= 0) {
                for (int i = 0; i < event.getHistorySize(); i++) {
                    drawTo(event.getHistoricalX(activeIndex, i),
                            event.getHistoricalY(activeIndex, i), wasErasing);
                }
                drawTo(event.getX(activeIndex), event.getY(activeIndex), isErasing(event, activeIndex));
                invalidate();
            } else if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)
                    && index == activeIndex) {
                // Android may already have released the stylus button in the up event.
                drawTo(event.getX(index), event.getY(index), wasErasing);
                endStroke();
                invalidate();
            }
        }
    }

    private static boolean isPenTool(int tool) {
        return tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER;
    }

    private boolean isErasing(MotionEvent event, int index) {
        return eraserSelected || event.getToolType(index) == MotionEvent.TOOL_TYPE_ERASER
                || (event.getButtonState() & STYLUS_BUTTONS) != 0;
    }

    private void drawTo(float x, float y, boolean erasing) {
        Paint paint = erasing ? eraser : pen;
        if (erasing != wasErasing) {
            drawPoint(x, y, paint);
        } else if (x != lastX || y != lastY) {
            ink.drawLine(lastX, lastY, x, y, paint);
        }
        lastX = x;
        lastY = y;
        wasErasing = erasing;
    }

    private void drawPoint(float x, float y, Paint paint) {
        ink.drawCircle(x, y, paint.getStrokeWidth() / 2, paint);
    }
}
