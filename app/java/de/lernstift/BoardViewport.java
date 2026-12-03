package de.lernstift;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

final class BoardViewport {
    enum Gesture { DRAW, PAN, SELECT }

    private static final int SIZE = BoardSession.SIZE;
    private static final int NO_POINTER = MotionEvent.INVALID_POINTER_ID;
    private static final float INITIAL_ZOOM = 2.8f;
    private final RectF paper = new RectF(0, 0, SIZE, SIZE);
    private final RectF visible = new RectF();
    private final RectF selection = new RectF();
    private final Rect clip = new Rect();
    private final Paint frame = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint markerPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final InkView view;
    private final Handler markerTiming = new Handler(Looper.getMainLooper());
    private final Runnable markerHold = this::requestMarker;
    private final int touchSlop;
    private float zoom = INITIAL_ZOOM;
    private float scale = 1f;
    private float centerX, centerY, offsetX, offsetY;
    private int pointer = NO_POINTER;
    private float startX, startY, lastX, lastY;
    private float lastSpan;
    private boolean panTracking;
    private int markerPointer = NO_POINTER;
    private float markerX, markerY;
    private Gesture gesture = Gesture.DRAW;

    BoardViewport(InkView view, float[] saved) {
        this.view = view;
        touchSlop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
        if (saved != null) {
            centerX = saved[0];
            centerY = saved[1];
            zoom = saved[2];
        }
    }

    void setGesture(Gesture gesture) {
        if (this.gesture != gesture) {
            pointer = NO_POINTER;
            panTracking = false;
            cancelMarkerPress();
            selection.setEmpty();
            this.gesture = gesture;
            view.invalidate();
        }
    }

    void resize() {
        pointer = NO_POINTER;
        panTracking = false;
        cancelMarkerPress();
        update();
    }

    void zoomBy(float factor) {
        zoom = clampZoom(zoom * factor);
        update();
    }

    void fit(Rect content) {
        if (content.isEmpty() || view.getWidth() == 0 || view.getHeight() == 0) {
            zoom = 1f;
            centerX = SIZE / 2f;
            centerY = SIZE / 2f;
        } else {
            int width = view.getWidth();
            int height = view.getHeight();
            float margin = Math.min(24f * view.getResources().getDisplayMetrics().density,
                    Math.min(width, height) / 8f);
            float fitScale = Math.min((width - 2 * margin) / content.width(),
                    (height - 2 * margin) / content.height());
            zoom = clampZoom(fitScale * SIZE / Math.min(width, height));
            centerX = content.exactCenterX();
            centerY = content.exactCenterY();
        }
        update();
    }

    private static float clampZoom(float value) {
        return Math.max(1f, Math.min(10f, value));
    }

    void centerOn(float x, float y) {
        centerX = x;
        centerY = y;
        update();
    }

    void goToMarker(BoardStore.Marker marker) {
        zoom = clampZoom(Math.max(INITIAL_ZOOM, marker.zoom));
        centerOn(marker.x, marker.y);
    }

    float[] position() {
        return new float[]{centerX, centerY, zoom};
    }

    float worldX(float x) {
        return (x - offsetX) / scale;
    }

    float worldY(float y) {
        return (y - offsetY) / scale;
    }

    float worldWidth(float width) {
        return width / scale;
    }

    boolean contains(float x, float y) {
        return paper.contains(worldX(x), worldY(y));
    }

    RectF visibleArea() {
        return visible;
    }

    Rect screenBounds() {
        return new Rect(Math.max(0, (int) Math.ceil(offsetX)), Math.max(0, (int) Math.ceil(offsetY)),
                Math.min(view.getWidth(), (int) Math.floor(offsetX + SIZE * scale)),
                Math.min(view.getHeight(), (int) Math.floor(offsetY + SIZE * scale)));
    }

    void toScreen(Rect dirty) {
        if (!dirty.isEmpty()) {
            dirty.set((int) Math.floor(dirty.left * scale + offsetX),
                    (int) Math.floor(dirty.top * scale + offsetY),
                    (int) Math.ceil(dirty.right * scale + offsetX),
                    (int) Math.ceil(dirty.bottom * scale + offsetY));
        }
    }

    Rect selectedArea() {
        Rect area = new Rect();
        float minimum = 6f * view.getResources().getDisplayMetrics().density;
        if (pointer == NO_POINTER && selection.width() * scale >= minimum
                && selection.height() * scale >= minimum) {
            selection.roundOut(area);
        }
        return area;
    }

    private void update() {
        int width = view.getWidth();
        int height = view.getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        scale = (float) Math.min(width, height) / SIZE * zoom;
        centerX = clampCenter(centerX, width);
        centerY = clampCenter(centerY, height);
        offsetX = width / 2f - centerX * scale;
        offsetY = height / 2f - centerY * scale;
        visible.set(worldX(0), worldY(0), worldX(width), worldY(height));
        visible.intersect(paper);
        visible.roundOut(clip);
        view.invalidate();
        view.onViewportChanged.run();
    }

    private float clampCenter(float value, int viewport) {
        float half = Math.min(SIZE / 2f, viewport / (2f * scale));
        return Math.max(half, Math.min(SIZE - half, value));
    }

    void draw(Canvas canvas, BoardSession board, boolean markersVisible) {
        canvas.save();
        canvas.translate(offsetX, offsetY);
        canvas.scale(scale, scale);
        canvas.clipRect(paper);
        view.drawPaper(canvas, clip.left, clip.top, clip.right, clip.bottom, true);
        board.layer.draw(canvas, clip);
        if (!selection.isEmpty()) {
            frame.setStyle(Paint.Style.FILL);
            frame.setColor(0x33ffffff);
            canvas.drawRect(selection, frame);
            frame.setStyle(Paint.Style.STROKE);
            frame.setColor(Color.WHITE);
            frame.setStrokeWidth(4f / scale);
            canvas.drawRect(selection, frame);
            frame.setColor(Color.BLACK);
            frame.setStrokeWidth(2f / scale);
            canvas.drawRect(selection, frame);
        }
        canvas.restore();
        if (markersVisible && !board.markers.isEmpty()) {
            drawMarkers(canvas, board);
        }
    }

    private void drawMarkers(Canvas canvas, BoardSession board) {
        float density = view.getResources().getDisplayMetrics().density;
        float radius = 4f * density;
        markerPaint.setTextSize(13f * density);
        canvas.save();
        canvas.clipRect(screenBounds());
        for (BoardStore.Marker marker : board.markers) {
            if (!visible.contains(marker.x, marker.y)) {
                continue;
            }
            float x = offsetX + marker.x * scale;
            float y = offsetY + marker.y * scale;
            markerPaint.setColor(Color.WHITE);
            canvas.drawCircle(x, y, radius + density, markerPaint);
            markerPaint.setColor(Color.BLACK);
            canvas.drawCircle(x, y, radius, markerPaint);
            String label = TextUtils.ellipsize(marker.name, markerPaint,
                    Math.min(140 * density, view.getWidth() / 2f), TextUtils.TruncateAt.END).toString();
            float textWidth = markerPaint.measureText(label);
            float padding = 4 * density;
            float left = Math.max(padding, Math.min(view.getWidth() - textWidth - 2 * padding,
                    x + radius + padding));
            float base = Math.max(markerPaint.getTextSize() + padding, y + density);
            markerPaint.setColor(Color.WHITE);
            canvas.drawRoundRect(left - padding, base + markerPaint.ascent() - padding / 2,
                    left + textWidth + padding, base + markerPaint.descent() + padding / 2,
                    radius, radius, markerPaint);
            markerPaint.setColor(Color.BLACK);
            canvas.drawText(label, left, base, markerPaint);
        }
        canvas.restore();
    }

    boolean handleTouch(MotionEvent event) {
        if (gesture == Gesture.DRAW) {
            return false;
        }
        if (gesture == Gesture.PAN) {
            watchMarkerPress(event, true);
            pan(event);
            return true;
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL) {
            pointer = NO_POINTER;
            selection.setEmpty();
            view.invalidate();
            view.onViewportChanged.run();
            return true;
        }

        int index = event.getActionIndex();
        if (action == MotionEvent.ACTION_DOWN) {
            pointer = event.getPointerId(index);
            startX = event.getX(index);
            startY = event.getY(index);
            selection.setEmpty();
            view.invalidate();
            view.onViewportChanged.run();
        } else {
            int active = event.findPointerIndex(pointer);
            if (active >= 0 && action == MotionEvent.ACTION_MOVE) {
                selectTo(event.getX(active), event.getY(active));
            } else if (active == index && (action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_POINTER_UP)) {
                selectTo(event.getX(index), event.getY(index));
                pointer = NO_POINTER;
                view.onViewportChanged.run();
            }
        }
        return true;
    }

    private void pan(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL) {
            panTracking = false;
            return;
        }
        int lifted = action == MotionEvent.ACTION_POINTER_UP ? event.getActionIndex() : -1;
        int fingers = 0;
        float x = 0f;
        float y = 0f;
        float sumSquares = 0f;
        for (int index = 0; index < event.getPointerCount(); index++) {
            if (index != lifted && event.getToolType(index) == MotionEvent.TOOL_TYPE_FINGER) {
                fingers++;
                float fingerX = event.getX(index);
                float fingerY = event.getY(index);
                x += fingerX;
                y += fingerY;
                sumSquares += fingerX * fingerX + fingerY * fingerY;
            }
        }
        if (fingers == 0) {
            panTracking = false;
            return;
        }

        x /= fingers;
        y /= fingers;
        float span = fingers > 1 ? (float) Math.sqrt(Math.max(0, sumSquares / fingers - x * x - y * y)) : 0f;
        // Rebase when a finger lands or lifts so the board stays in place as the grip changes.
        if (panTracking && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)) {
            float nextZoom = span >= touchSlop && lastSpan >= touchSlop
                    ? clampZoom(zoom * span / lastSpan) : zoom;
            if (x != lastX || y != lastY || nextZoom != zoom) {
                float nextScale = scale * nextZoom / zoom;
                centerX = worldX(lastX) - (x - view.getWidth() / 2f) / nextScale;
                centerY = worldY(lastY) - (y - view.getHeight() / 2f) / nextScale;
                zoom = nextZoom;
                update();
            }
        }
        panTracking = action != MotionEvent.ACTION_UP;
        lastX = x;
        lastY = y;
        lastSpan = span;
    }

    void watchMarkerPress(MotionEvent event, boolean allowStylus) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            cancelMarkerPress();
            int tool = event.getToolType(0);
            if ((tool == MotionEvent.TOOL_TYPE_FINGER || allowStylus && tool == MotionEvent.TOOL_TYPE_STYLUS)
                    && contains(event.getX(), event.getY())) {
                markerPointer = event.getPointerId(0);
                markerX = event.getX();
                markerY = event.getY();
                markerTiming.postDelayed(markerHold, ViewConfiguration.getLongPressTimeout());
            }
        } else if (action == MotionEvent.ACTION_MOVE && markerPointer != NO_POINTER) {
            int index = event.findPointerIndex(markerPointer);
            if (index < 0 || Math.hypot(event.getX(index) - markerX, event.getY(index) - markerY) > touchSlop) {
                cancelMarkerPress();
            }
        } else if (action != MotionEvent.ACTION_MOVE) {
            cancelMarkerPress();
        }
    }

    void cancelMarkerPress() {
        markerTiming.removeCallbacks(markerHold);
        markerPointer = NO_POINTER;
    }

    private void requestMarker() {
        if (markerPointer != NO_POINTER) {
            markerPointer = NO_POINTER;
            view.onMarkerRequested.addMarker(clamp(worldX(markerX)), clamp(worldY(markerY)), zoom);
        }
    }

    private void selectTo(float x, float y) {
        selection.set(clamp(worldX(Math.min(startX, x))), clamp(worldY(Math.min(startY, y))),
                clamp(worldX(Math.max(startX, x))), clamp(worldY(Math.max(startY, y))));
        view.invalidate();
    }

    private static float clamp(float value) {
        return Math.max(0, Math.min(SIZE, value));
    }
}
