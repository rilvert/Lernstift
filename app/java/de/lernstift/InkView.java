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
    enum PaperPattern { GRID, RULED }

    interface MarkerListener {
        void addMarker(float x, float y, float zoom);
    }

    private static final int STYLUS_BUTTONS =
            MotionEvent.BUTTON_STYLUS_PRIMARY | MotionEvent.BUTTON_STYLUS_SECONDARY;

    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint eraser = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint();
    private final InkLayer scratch = new InkLayer();
    private BoardSession board;
    private BoardViewport viewport;
    private InkLayer.Stroke stroke;
    private BoardStroke.Draft draft;
    private boolean draftChanged;
    private int pointerId = MotionEvent.INVALID_POINTER_ID;
    private boolean eraserSelected;
    private boolean touchInputEnabled;
    private boolean penOnly;
    private boolean wasErasing;
    private boolean eraseWholeStrokes;
    private boolean nativeStylus;
    private boolean gridVisible;
    private boolean markersVisible;
    private PaperPattern paperPattern = PaperPattern.GRID;
    private int paperSpacing = 24;
    private float lastX;
    private float lastY;
    Runnable onBoardChanged = () -> {};
    Runnable onViewportChanged = () -> {};
    MarkerListener onMarkerRequested = (x, y, zoom) -> {};

    InkView(Context context) {
        super(context);
        float density = getResources().getDisplayMetrics().density;
        pen.setColor(Color.BLACK);
        pen.setStrokeWidth(2.5f * density);
        pen.setStrokeCap(Paint.Cap.ROUND);
        eraser.setStrokeWidth(24f * density);
        eraser.setStrokeCap(Paint.Cap.ROUND);
        eraser.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        grid.setColor(0x66000000);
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

    void setBoard(BoardSession next) {
        endStroke();
        if (viewport != null) {
            viewport.cancelMarkerPress();
        }
        board = next;
        viewport = next == null ? null : new BoardViewport(this, next.savedViewport);
        if (viewport != null) {
            viewport.resize();
        }
        invalidate();
    }

    BoardSession board() {
        return board;
    }

    BoardViewport viewport() {
        return viewport;
    }

    boolean isDrawing() {
        return pointerId != MotionEvent.INVALID_POINTER_ID;
    }

    private InkLayer layer() {
        return board == null ? scratch : board.layer;
    }

    private float inkX(float x) {
        return viewport == null ? x : viewport.worldX(x);
    }

    private float inkY(float y) {
        return viewport == null ? y : viewport.worldY(y);
    }

    void setNativeStylus(boolean enabled) {
        nativeStylus = enabled;
    }

    Rect commitBooxStroke(List<PointF> points, boolean erasing, float widthPx, int color) {
        InkLayer layer = layer();
        if (points.isEmpty() || !layer.isReady()) {
            return null;
        }
        if (board != null) {
            endStroke();
        }
        InkLayer.Stroke completed = startStroke(erasing, widthPx, color);
        Rect dirty = new Rect();
        PointF first = points.get(0);
        float previousX = inkX(first.x);
        float previousY = inkY(first.y);
        BoardStroke.Draft rawDraft = board == null ? null : new BoardStroke.Draft(completed, previousX, previousY);
        boolean changed = layer.apply(completed, previousX, previousY, previousX, previousY, dirty);
        for (int index = 1; index < points.size(); index++) {
            PointF point = points.get(index);
            float x = inkX(point.x);
            float y = inkY(point.y);
            if (x != previousX || y != previousY) {
                changed |= layer.apply(completed, previousX, previousY, x, y, dirty);
                if (rawDraft != null) {
                    rawDraft.add(x, y);
                }
            }
            previousX = x;
            previousY = y;
        }
        if (changed) {
            invalidate();
            if (rawDraft != null) {
                board.record(rawDraft.finish());
                onBoardChanged.run();
            }
        }
        if (viewport != null) {
            viewport.toScreen(dirty);
        }
        return dirty.isEmpty() ? null : dirty;
    }

    void setTouchInput(boolean enabled, boolean penOnly) {
        if (viewport != null && (!enabled || this.penOnly != penOnly)) {
            viewport.cancelMarkerPress();
        }
        touchInputEnabled = enabled;
        this.penOnly = penOnly;
    }

    void setEraserSelected(boolean selected) {
        eraserSelected = selected;
    }

    void setPaperPattern(boolean visible, PaperPattern pattern, int spacing) {
        if (gridVisible != visible || paperPattern != pattern || paperSpacing != spacing) {
            gridVisible = visible;
            paperPattern = pattern;
            paperSpacing = spacing;
            invalidate();
        }
    }

    void setMarkersVisible(boolean visible) {
        if (markersVisible != visible) {
            markersVisible = visible;
            invalidate();
        }
    }

    void endStroke() {
        finishDraft();
        pointerId = MotionEvent.INVALID_POINTER_ID;
        stroke = null;
    }

    void clear() {
        endStroke();
        if (board == null) {
            scratch.clear();
        } else {
            board.clear();
            onBoardChanged.run();
        }
        invalidate();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        endStroke();
        scratch.expandTo(width, height);
        if (viewport != null) {
            viewport.resize();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (viewport != null) {
            viewport.cancelMarkerPress();
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (viewport == null) {
            drawPaper(canvas, 0, 0, getWidth(), getHeight(), false);
            scratch.draw(canvas, getWidth(), getHeight());
        } else {
            viewport.draw(canvas, board, markersVisible);
        }
    }

    void drawPaper(Canvas canvas, int left, int top, int right, int bottom, boolean onBoard) {
        if (!gridVisible) {
            return;
        }
        float spacing = paperSpacing * (onBoard ? 64f / 24f : getResources().getDisplayMetrics().density);
        if (paperPattern == PaperPattern.GRID) {
            for (float x = (float) Math.ceil(left / spacing) * spacing; x < right; x += spacing) {
                canvas.drawLine(x, top, x, bottom, grid);
            }
        }
        for (float y = (float) Math.ceil(top / spacing) * spacing; y < bottom; y += spacing) {
            canvas.drawLine(left, y, right, y, grid);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (touchInputEnabled) {
            if (viewport != null && viewport.handleTouch(event)) {
                return true;
            }
            if (viewport != null && penOnly && !isDrawing()) {
                viewport.watchMarkerPress(event, false);
            }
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

        if (!layer().isReady()) {
            return;
        }

        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            int tool = event.getToolType(index);
            boolean acceptsTool = tool == MotionEvent.TOOL_TYPE_ERASER
                    || (tool == MotionEvent.TOOL_TYPE_STYLUS && !nativeStylus)
                    || (!replayingStylus && !penOnly && tool == MotionEvent.TOOL_TYPE_FINGER);
            float x = event.getX(index);
            float y = event.getY(index);
            if (pointerId == MotionEvent.INVALID_POINTER_ID && acceptsTool
                    && (viewport == null || viewport.contains(x, y))) {
                requestUnbufferedDispatch(event);
                pointerId = event.getPointerId(index);
                lastX = inkX(x);
                lastY = inkY(y);
                wasErasing = isErasing(event, index);
                if (beginStroke(lastX, lastY, wasErasing)) {
                    invalidate();
                }
            }
        } else if (pointerId != MotionEvent.INVALID_POINTER_ID) {
            int activeIndex = event.findPointerIndex(pointerId);
            if (activeIndex < 0) {
                endStroke();
            } else if (action == MotionEvent.ACTION_MOVE) {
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
        x = inkX(x);
        y = inkY(y);
        if (erasing == wasErasing && x == lastX && y == lastY) {
            return false;
        }
        boolean changed;
        if (erasing != wasErasing || stroke.deleted) {
            finishDraft();
            changed = beginStroke(x, y, erasing);
        } else {
            changed = layer().apply(stroke, lastX, lastY, x, y);
            if (draft != null) {
                draft.add(x, y);
                draftChanged |= changed;
            }
        }
        lastX = x;
        lastY = y;
        wasErasing = erasing;
        return changed;
    }

    private boolean beginStroke(float x, float y, boolean erasing) {
        stroke = startStroke(erasing);
        boolean changed = layer().apply(stroke, x, y, x, y);
        if (board != null) {
            draft = new BoardStroke.Draft(stroke, x, y);
            draftChanged = changed;
        }
        return changed;
    }

    private void finishDraft() {
        if (draft != null && draftChanged) {
            board.record(draft.finish());
            onBoardChanged.run();
        }
        draft = null;
        draftChanged = false;
    }

    private InkLayer.Stroke startStroke(boolean erasing) {
        return startStroke(erasing, pen.getStrokeWidth(), pen.getColor());
    }

    private InkLayer.Stroke startStroke(boolean erasing, float widthPx, int color) {
        InkLayer.Tool tool = InkLayer.Tool.PEN;
        if (erasing) {
            tool = eraseWholeStrokes ? InkLayer.Tool.STROKE_ERASER : InkLayer.Tool.PIXEL_ERASER;
        }
        InkLayer.Stroke next = new InkLayer.Stroke(erasing ? eraser : pen, tool);
        if (!erasing) {
            next.paint.setStrokeWidth(widthPx);
            next.paint.setColor(color);
        }
        if (viewport != null) {
            next.paint.setStrokeWidth(viewport.worldWidth(next.paint.getStrokeWidth()));
        }
        return next;
    }
}
