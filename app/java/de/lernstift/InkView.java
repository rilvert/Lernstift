package de.lernstift;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;

final class InkView extends View {
    private static final int STYLUS_BUTTONS =
            MotionEvent.BUTTON_STYLUS_PRIMARY | MotionEvent.BUTTON_STYLUS_SECONDARY;

    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint eraser = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final InkLayer layer = new InkLayer();
    private InkLayer.Stroke stroke;
    private int pointerId = MotionEvent.INVALID_POINTER_ID;
    private boolean eraserSelected;
    private boolean touchInputEnabled;
    private boolean penOnly;
    private boolean wasErasing;
    private boolean eraseWholeStrokes;
    private boolean nativeStylus;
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

    int getPenColor() {
        return pen.getColor();
    }

    float getPenWidthPx() {
        return pen.getStrokeWidth();
    }

    void setEraserStyle(int widthDp, boolean eraseWholeStrokes) {
        eraser.setStrokeWidth(widthDp * getResources().getDisplayMetrics().density);
        this.eraseWholeStrokes = eraseWholeStrokes;
    }

    void setNativeStylus(boolean enabled) {
        nativeStylus = enabled;
    }

    Rect commitBooxStroke(List<PointF> points, boolean erasing) {
        if (points.isEmpty() || !layer.isReady()) {
            return null;
        }
        InkLayer.Stroke completed = startStroke(erasing);
        Rect dirty = erasing ? new Rect() : null;
        PointF previous = points.get(0);
        boolean changed = layer.apply(completed, previous.x, previous.y, previous.x, previous.y, dirty);
        for (int index = 1; index < points.size(); index++) {
            PointF point = points.get(index);
            if (point.x != previous.x || point.y != previous.y) {
                changed |= layer.apply(completed, previous.x, previous.y, point.x, point.y, dirty);
            }
            previous = point;
        }
        if (changed) {
            invalidate();
        }
        return dirty;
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
        stroke = null;
    }

    void clear() {
        endStroke();
        layer.clear();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        endStroke();
        layer.expandTo(width, height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        layer.draw(canvas, getWidth(), getHeight());
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (touchInputEnabled) {
            handleStroke(event, false);
        }
        return true;
    }

    void replayStylus(List<MotionEvent> events) {
        if (touchInputEnabled) {
            endStroke();
            for (MotionEvent event : events) {
                handleStroke(event, true);
            }
        }
    }

    private void handleStroke(MotionEvent event, boolean replayingStylus) {
        int action = event.getActionMasked();
        int index = event.getActionIndex();
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_DOWN) {
            endStroke();
        }

        if (!layer.isReady()) {
            return;
        }

        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            int tool = event.getToolType(index);
            boolean acceptsTool = tool == MotionEvent.TOOL_TYPE_ERASER
                    || (tool == MotionEvent.TOOL_TYPE_STYLUS && !nativeStylus)
                    || (!replayingStylus && !penOnly && tool == MotionEvent.TOOL_TYPE_FINGER);
            if (pointerId == MotionEvent.INVALID_POINTER_ID && acceptsTool) {
                requestUnbufferedDispatch(event);
                pointerId = event.getPointerId(index);
                lastX = event.getX(index);
                lastY = event.getY(index);
                wasErasing = isErasing(event, index);
                stroke = startStroke(wasErasing);
                if (layer.apply(stroke, lastX, lastY, lastX, lastY)) {
                    invalidate();
                }
            }
        } else if (pointerId != MotionEvent.INVALID_POINTER_ID) {
            int activeIndex = event.findPointerIndex(pointerId);
            if (action == MotionEvent.ACTION_MOVE && activeIndex >= 0) {
                boolean changed = false;
                for (int i = 0; i < event.getHistorySize(); i++) {
                    changed |= drawTo(event.getHistoricalX(activeIndex, i),
                            event.getHistoricalY(activeIndex, i), wasErasing);
                }
                changed |= drawTo(event.getX(activeIndex), event.getY(activeIndex),
                        isErasing(event, activeIndex));
                if (changed) {
                    invalidate();
                }
            } else if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)
                    && index == activeIndex) {
                // Android may already have released the stylus button in the up event.
                if (drawTo(event.getX(index), event.getY(index), wasErasing)) {
                    invalidate();
                }
                endStroke();
            }
        }
    }

    private boolean isErasing(MotionEvent event, int index) {
        return eraserSelected || event.getToolType(index) == MotionEvent.TOOL_TYPE_ERASER
                || (event.getButtonState() & STYLUS_BUTTONS) != 0;
    }

    private boolean drawTo(float x, float y, boolean erasing) {
        if (erasing == wasErasing && x == lastX && y == lastY) {
            return false;
        }
        boolean changed;
        if (erasing != wasErasing || stroke.deleted) {
            stroke = startStroke(erasing);
            changed = layer.apply(stroke, x, y, x, y);
        } else {
            changed = layer.apply(stroke, lastX, lastY, x, y);
        }
        lastX = x;
        lastY = y;
        wasErasing = erasing;
        return changed;
    }

    private InkLayer.Stroke startStroke(boolean erasing) {
        if (!erasing) {
            return new InkLayer.Stroke(pen, InkLayer.Tool.PEN);
        }
        return new InkLayer.Stroke(eraser, eraseWholeStrokes
                ? InkLayer.Tool.STROKE_ERASER : InkLayer.Tool.PIXEL_ERASER);
    }
}
