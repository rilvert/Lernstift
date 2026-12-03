package de.lernstift;

import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.Region;
import android.graphics.RegionIterator;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;

import com.onyx.android.sdk.api.device.epd.EpdController;
import com.onyx.android.sdk.data.note.TouchPoint;
import com.onyx.android.sdk.device.BaseDevice;
import com.onyx.android.sdk.device.Device;
import com.onyx.android.sdk.device.SDMDevice;
import com.onyx.android.sdk.pen.RawInputCallback;
import com.onyx.android.sdk.pen.TouchHelper;
import com.onyx.android.sdk.pen.data.TouchPointList;
import com.onyx.android.sdk.rx.RxManager;

import org.lsposed.hiddenapibypass.HiddenApiBypass;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

final class BooxPen {
    private static final String TAG = "LernstiftBoox";
    private static final long RAW_INPUT_TIMEOUT_MS = 300;
    private static final long RAW_STROKE_IDLE_MS = 2500;
    private static final long PREVIEW_IDLE_MS = 200;

    private final InkView ink;
    private final Runnable onUnavailable;
    private final int[] inkPosition = new int[2];
    private final int[] toolbarPosition = new int[2];
    private final Rect limit = new Rect();
    private List<Rect> drawingRegions = Collections.emptyList();
    private TouchHelper helper;
    private StrokeCallbacks callbacks;
    private boolean initialized;
    private float previewWidth;
    private int previewColor;

    BooxPen(InkView ink, Runnable onUnavailable) {
        this.ink = ink;
        this.onUnavailable = onUnavailable;
        previewWidth = ink.getPenWidthPx();
        previewColor = ink.getPenColor();
    }

    static boolean isBoox() {
        String device = (Build.MANUFACTURER + " " + Build.BRAND + " " + Build.MODEL)
                .toLowerCase(Locale.ROOT);
        return device.contains("onyx") || device.contains("boox");
    }

    void updateBounds(View toolbar, View minimap, Rect newLimit) {
        if (!ink.isAttachedToWindow() || newLimit.isEmpty()
                || !toolbar.isAttachedToWindow() || !toolbar.isLaidOut()) {
            stop();
            return;
        }
        ink.getLocationOnScreen(inkPosition);
        List<Rect> excluded = new ArrayList<>();
        exclude(toolbar, newLimit, excluded);
        if (minimap != null && minimap.isShown() && minimap.isLaidOut()) {
            exclude(minimap, newLimit, excluded);
        }
        List<Rect> regions = drawingRegions(newLimit, excluded);
        if (regions.isEmpty()) {
            stop();
            return;
        }
        try {
            limit.set(newLimit);
            if (helper == null || !regions.equals(drawingRegions)) {
                drawingRegions = regions;
                if (helper == null) {
                    start(regions);
                } else {
                    helper.setLimitRect(regions);
                }
            }
            if (!isStrokeInProgress()) {
                float width = ink.getPenWidthPx();
                if (width != previewWidth) {
                    helper.setStrokeWidth(width);
                    previewWidth = width;
                }
                int color = ink.getPenColor();
                if (color != previewColor) {
                    helper.setStrokeColor(color);
                    previewColor = color;
                }
            }
        } catch (RuntimeException | LinkageError error) {
            Log.w(TAG, "Could not configure native pen input", error);
            onUnavailable.run();
        }
    }

    private void exclude(View view, Rect bounds, List<Rect> excluded) {
        view.getLocationOnScreen(toolbarPosition);
        int x = toolbarPosition[0] - inkPosition[0];
        int y = toolbarPosition[1] - inkPosition[1];
        Rect region = new Rect(x, y, x + view.getWidth(), y + view.getHeight());
        if (region.intersect(bounds)) {
            excluded.add(region);
        }
    }

    static List<Rect> drawingRegions(Rect bounds, List<Rect> excluded) {
        Region area = new Region(bounds);
        for (Rect region : excluded) {
            area.op(region, Region.Op.DIFFERENCE);
        }
        RegionIterator iterator = new RegionIterator(area);
        List<Rect> rectangles = new ArrayList<>();
        Rect rectangle = new Rect();
        while (iterator.next(rectangle)) {
            rectangles.add(new Rect(rectangle));
        }
        return rectangles;
    }

    private boolean canDrawAt(int x, int y) {
        for (Rect region : drawingRegions) {
            if (region.contains(x, y)) {
                return true;
            }
        }
        return false;
    }

    private void start(List<Rect> regions) {
        if (!initialized) {
            // Limit reflection access to the SDK's board detection and BOOX drawing methods.
            HiddenApiBypass.addHiddenApiExemptions(
                    "Landroid/os/Build;->getString(Ljava/lang/String;)",
                    "Landroid/onyx/ViewUpdateHelper;",
                    "Landroid/onyx/handwriting/",
                    "Landroid/view/View;->setScreenHandWritingPenState",
                    "Landroid/view/View;->setScreenHandWritingRegion",
                    "Landroid/view/View;->setStroke");
            BaseDevice device = Device.currentDevice();
            if (device instanceof SDMDevice && !((SDMDevice) device).supportScreenHandWriting()) {
                throw new IllegalStateException("Firmware does not expose the BOOX handwriting API");
            }
            RxManager.Builder.initAppContext(ink.getContext().getApplicationContext());
            initialized = true;
        }
        callbacks = new StrokeCallbacks();
        helper = TouchHelper.create(ink, TouchHelper.FEATURE_SF_TOUCH_RENDER, callbacks);
        helper.setHostViewScrollListenerEnabled(false);
        helper.setMultiRegionMode();
        helper.setLimitRect(regions);
        helper.setPenUpRefreshEnabled(false);
        helper.enableSideBtnErase(true);
        helper.openRawDrawing();
        // Keep Android's normal input and screen updates available between pen contacts.
        helper.forceSetRawDrawingEnabled(false);
        helper.setStrokeStyle(TouchHelper.STROKE_STYLE_PENCIL);
        EpdController.setPainterStyle(true, Paint.Style.STROKE, Paint.Join.ROUND, Paint.Cap.ROUND);
        previewColor = ink.getPenColor();
        helper.setStrokeColor(previewColor);
        previewWidth = ink.getPenWidthPx();
        helper.setStrokeWidth(previewWidth);
        helper.setRawInputReaderEnable(true);
        StrokeCallbacks active = callbacks;
        ink.setNativeStylus(true);
        ink.setOnHoverListener((view, event) -> {
            if (event.getActionMasked() != MotionEvent.ACTION_HOVER_EXIT) {
                active.updateStylusTip(event.getToolType(0));
            }
            return false;
        });
        ink.setOnTouchListener((view, event) -> {
            active.captureAndroidStylus(event);
            return false;
        });
        Log.i(TAG, "BOOX pen session opened");
    }

    boolean isStrokeInProgress() {
        return callbacks != null && callbacks.strokeInProgress;
    }

    void releaseIdlePreview() {
        if (callbacks != null) {
            callbacks.handOffPreview();
        }
    }

    void stop() {
        StrokeCallbacks previous = callbacks;
        callbacks = null;
        if (previous != null) {
            ink.setNativeStylus(false);
            ink.setOnHoverListener(null);
            ink.setOnTouchListener(null);
            previous.clearAndroidEvents();
            ink.removeCallbacks(previous.previewHandoff);
            ink.removeCallbacks(previous.rawStrokeTimeout);
        }
        TouchHelper previousHelper = helper;
        helper = null;
        if (previousHelper != null) {
            try {
                try {
                    previousHelper.forceSetRawDrawingEnabled(false);
                } finally {
                    previousHelper.closeRawDrawing();
                }
            } catch (RuntimeException | LinkageError error) {
                Log.w(TAG, "Could not close native pen input", error);
            }
            if (previous != null && !previous.pendingRefresh.isEmpty()) {
                ink.invalidate();
            }
        }
    }

    // TouchHelper's SurfaceFlinger renderer delivers callbacks on the host View's UI thread.
    private final class StrokeCallbacks extends RawInputCallback {
        private final List<PointF> points = new ArrayList<>();
        private final List<MotionEvent> androidEvents = new ArrayList<>();
        private final Runnable androidFallback = this::fallBackToAndroid;
        private final Runnable rawStrokeTimeout = this::recoverRawStroke;
        private final Rect pendingRefresh = new Rect();
        private final Runnable previewHandoff = this::handOffPreview;
        private boolean strokeInProgress;
        private boolean eraserTip;
        private boolean androidEraser;
        private boolean rawErasing;
        private boolean rawUpPending;
        private int androidStylus = MotionEvent.INVALID_POINTER_ID;
        private long lastRawEnd = -1;
        private long rawDeadline;
        private float strokeWidth;
        private int strokeColor;

        void updateStylusTip(int tool) {
            if (callbacks != this || (tool != MotionEvent.TOOL_TYPE_STYLUS
                    && tool != MotionEvent.TOOL_TYPE_ERASER)) {
                return;
            }
            boolean inverted = tool == MotionEvent.TOOL_TYPE_ERASER;
            if (eraserTip == inverted) {
                return;
            }
            eraserTip = inverted;
            androidEraser = false;
            if (inverted) {
                handOffPreview();
            }
        }

        private void setStrokePreview(boolean enabled) {
            if (callbacks != this) {
                return;
            }
            try {
                helper.setRawDrawingRenderEnabled(enabled);
            } catch (RuntimeException | LinkageError error) {
                Log.w(TAG, "Could not switch the BOOX pen preview", error);
                onUnavailable.run();
            }
        }

        void captureAndroidStylus(MotionEvent event) {
            if (callbacks != this) {
                return;
            }
            int action = event.getActionMasked();
            int index = event.getActionIndex();
            boolean down = action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN;
            if (down) {
                int tool = event.getToolType(index);
                updateStylusTip(tool);
                if (tool == MotionEvent.TOOL_TYPE_ERASER) {
                    // Android already supplies this eraser gesture, so ignore its raw copy.
                    androidEraser = true;
                    strokeInProgress = false;
                    androidStylus = MotionEvent.INVALID_POINTER_ID;
                    points.clear();
                    clearAndroidEvents();
                    cancelRawStrokeWatch();
                    handOffPreview();
                    return;
                }
                if (tool == MotionEvent.TOOL_TYPE_STYLUS
                        && canDrawAt((int) event.getX(index), (int) event.getY(index))) {
                    if (strokeInProgress && rawUpPending) {
                        recoverRawStrokeNow();
                        return;
                    }
                    if (!androidEvents.isEmpty() && !strokeInProgress) {
                        fallBackToAndroid();
                        return;
                    }
                    androidStylus = event.getPointerId(index);
                    if (!strokeInProgress && event.getEventTime() > lastRawEnd) {
                        androidEvents.add(MotionEvent.obtain(event));
                        ink.postDelayed(androidFallback, RAW_INPUT_TIMEOUT_MS);
                    }
                    return;
                }
            }
            if (!androidEvents.isEmpty() && !down) {
                androidEvents.add(MotionEvent.obtain(event));
            }
            if (action == MotionEvent.ACTION_CANCEL
                    || ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)
                        && event.getPointerId(index) == androidStylus)) {
                androidStylus = MotionEvent.INVALID_POINTER_ID;
                if (strokeInProgress) {
                    rawUpPending = true;
                    watchRawStroke(RAW_INPUT_TIMEOUT_MS);
                }
            }
        }

        private void fallBackToAndroid() {
            if (callbacks != this || androidEvents.isEmpty()) {
                return;
            }
            List<MotionEvent> pending = new ArrayList<>(androidEvents);
            androidEvents.clear();
            Log.w(TAG, "Android stylus input arrived without a native pen callback");
            onUnavailable.run();
            try {
                ink.replayStylus(pending);
            } finally {
                for (MotionEvent event : pending) {
                    event.recycle();
                }
            }
        }

        private void clearAndroidEvents() {
            ink.removeCallbacks(androidFallback);
            for (MotionEvent event : androidEvents) {
                event.recycle();
            }
            androidEvents.clear();
        }

        private void append(TouchPoint point) {
            if (point != null && Float.isFinite(point.x) && Float.isFinite(point.y)) {
                points.add(new PointF(point.x, point.y));
            }
        }

        private void begin(TouchPoint point, boolean erasing) {
            if (callbacks != this || androidEraser || point == null
                    || !Float.isFinite(point.x) || !Float.isFinite(point.y)
                    || !canDrawAt((int) point.x, (int) point.y)) {
                return;
            }
            clearAndroidEvents();
            if (!strokeInProgress) {
                ink.removeCallbacks(previewHandoff);
                points.clear();
                rawErasing = false;
                rawUpPending = false;
                strokeWidth = previewWidth;
                strokeColor = previewColor;
            }
            rawErasing |= erasing || eraserTip;
            strokeInProgress = true;
            append(point);
            if (!rawUpPending) {
                watchRawStroke(RAW_STROKE_IDLE_MS);
            }
            setStrokePreview(!rawErasing);
        }

        private void move(TouchPoint point) {
            if (callbacks == this && strokeInProgress) {
                append(point);
                if (!rawUpPending) {
                    watchRawStroke(RAW_STROKE_IDLE_MS);
                }
            }
        }

        private void replacePoints(TouchPointList complete) {
            if (callbacks == this && strokeInProgress && complete != null && !complete.isEmpty()) {
                points.clear();
                for (TouchPoint point : complete.getPoints()) {
                    append(point);
                }
            }
        }

        private void end(TouchPoint point, boolean erasing) {
            if (callbacks != this || !strokeInProgress) {
                return;
            }
            strokeInProgress = false;
            lastRawEnd = SystemClock.uptimeMillis();
            cancelRawStrokeWatch();
            append(point);
            Rect dirty = ink.commitBooxStroke(points, erasing || rawErasing, strokeWidth, strokeColor);
            points.clear();
            if (dirty != null) {
                pendingRefresh.union(dirty);
            }
            if (callbacks == this) {
                ink.postDelayed(previewHandoff, PREVIEW_IDLE_MS);
            }
        }

        private void watchRawStroke(long timeout) {
            long deadline = SystemClock.uptimeMillis() + timeout;
            if (rawDeadline == 0 || deadline < rawDeadline) {
                ink.removeCallbacks(rawStrokeTimeout);
                ink.postDelayed(rawStrokeTimeout, timeout);
            }
            rawDeadline = deadline;
        }

        private void cancelRawStrokeWatch() {
            ink.removeCallbacks(rawStrokeTimeout);
            rawDeadline = 0;
            rawUpPending = false;
        }

        private void recoverRawStroke() {
            if (callbacks == this && strokeInProgress) {
                long remaining = rawDeadline - SystemClock.uptimeMillis();
                if (remaining > 0) {
                    ink.postDelayed(rawStrokeTimeout, remaining);
                } else {
                    recoverRawStrokeNow();
                }
            }
        }

        private void recoverRawStrokeNow() {
            Log.w(TAG, "Native pen stroke ended without a pen-up callback");
            end(null, rawErasing);
            if (callbacks == this) {
                onUnavailable.run();
            }
        }

        @Override
        public void onBeginRawDrawing(boolean inRegion, TouchPoint point) { begin(point, false); }

        @Override
        public void onEndRawDrawing(boolean inRegion, TouchPoint point) { end(point, false); }

        @Override
        public void onRawDrawingTouchPointMoveReceived(TouchPoint point) { move(point); }

        @Override
        public void onRawDrawingTouchPointListReceived(TouchPointList complete) { replacePoints(complete); }

        @Override
        public void onBeginRawErasing(boolean inRegion, TouchPoint point) { begin(point, true); }

        @Override
        public void onEndRawErasing(boolean inRegion, TouchPoint point) { end(point, true); }

        @Override
        public void onRawErasingTouchPointMoveReceived(TouchPoint point) { move(point); }

        @Override
        public void onRawErasingTouchPointListReceived(TouchPointList complete) { replacePoints(complete); }

        private void handOffPreview() {
            if (callbacks != this || strokeInProgress) {
                return;
            }
            ink.removeCallbacks(previewHandoff);
            setStrokePreview(false);
            if (callbacks == this && pendingRefresh.intersect(limit)) {
                try {
                    EpdController.handwritingRepaint(ink, pendingRefresh);
                } catch (RuntimeException | LinkageError error) {
                    Log.w(TAG, "Could not refresh the native ink region", error);
                    onUnavailable.run();
                }
            }
            pendingRefresh.setEmpty();
        }
    }
}
