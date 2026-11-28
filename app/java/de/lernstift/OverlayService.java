package de.lernstift;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.hardware.input.InputManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import de.lernstift.overlay.R;

public final class OverlayService extends Service {
    private static final String CHANNEL = "drawing";
    private static final String STOP = "de.lernstift.overlay.STOP";
    private static final int DRAWING_FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
    private static final int INK_FLAGS = DRAWING_FLAGS | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
    private static final int[][] BUTTON_STATES = {{android.R.attr.state_selected}, {}};
    private static final ColorStateList BUTTON_BACKGROUND =
            new ColorStateList(BUTTON_STATES, new int[]{Color.BLACK, Color.TRANSPARENT});
    private static final ColorStateList BUTTON_ICON =
            new ColorStateList(BUTTON_STATES, new int[]{Color.WHITE, Color.BLACK});

    private final SharedPreferences.OnSharedPreferenceChangeListener languageListener =
            (preferences, key) -> {
                if (AppLanguage.ENGLISH.equals(key)) {
                    updateLanguage();
                }
            };
    private final Runnable syncBooxPen = this::updateBooxPen;
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            screenAwake = Intent.ACTION_SCREEN_ON.equals(intent.getAction());
            updateBooxPen();
        }
    };
    private Context localized;
    private WindowManager windows;
    private InkView ink;
    private LinearLayout toolbar;
    private LinearLayout toolbarRows;
    private final List<ImageButton> toolbarButtons = new ArrayList<>();
    private PenSettingsView penSettings;
    private EraserSettingsView eraserSettings;
    private boolean toolbarAdded;
    private WindowManager.LayoutParams inkParams;
    private float passthroughOpacity;
    private ImageButton drawButton;
    private ImageButton eraseButton;
    private ImageButton useButton;
    private ImageButton penOnlyButton;
    private ImageButton booxButton;
    private ImageButton visibilityButton;
    private ImageButton paperButton;
    private boolean inkVisible = true;
    private boolean whitePaper;
    private boolean screenAwake;
    private boolean screenReceiverRegistered;
    private BooxPen booxPen;
    private boolean booxEnabled;
    private Mode mode;

    private enum Mode { DRAW, ERASE, USE, PEN_ONLY }

    @Override
    public void onCreate() {
        super.onCreate();
        localized = AppLanguage.localized(this);
        AppLanguage.preferences(this).registerOnSharedPreferenceChangeListener(languageListener);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if ((intent != null && STOP.equals(intent.getAction())) || !Settings.canDrawOverlays(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }

        if (toolbar == null) {
            showNotification();
            try {
                showOverlay();
            } catch (WindowManager.BadTokenException | SecurityException error) {
                Toast.makeText(this, localized.getText(R.string.overlay_unavailable),
                        Toast.LENGTH_LONG).show();
                stopSelf();
            }
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        AppLanguage.preferences(this).unregisterOnSharedPreferenceChangeListener(languageListener);
        if (screenReceiverRegistered) {
            unregisterReceiver(screenReceiver);
        }
        if (booxPen != null) {
            ink.removeCallbacks(syncBooxPen);
            booxPen.stop();
        }
        if (toolbarAdded) {
            windows.removeViewImmediate(toolbar);
        }
        if (ink != null) {
            windows.removeViewImmediate(ink);
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    private void showOverlay() {
        windows = getSystemService(WindowManager.class);
        InkView drawingSurface = new InkView(this);
        int full = WindowManager.LayoutParams.MATCH_PARENT;
        inkParams = overlayParams(full, full);
        // Android checks the opacity of the entire window, including clear pixels.
        passthroughOpacity = getSystemService(InputManager.class).getMaximumObscuringOpacityForTouch();
        inkParams.flags = INK_FLAGS | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        inkParams.alpha = passthroughOpacity;
        windows.addView(drawingSurface, inkParams);
        ink = drawingSurface;

        toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.VERTICAL);
        toolbar.setGravity(Gravity.CENTER_HORIZONTAL);
        toolbar.setPadding(dp(4), dp(2), dp(4), dp(2));
        GradientDrawable frame = new GradientDrawable();
        frame.setColor(Color.WHITE);
        frame.setStroke(dp(1), Color.BLACK);
        frame.setCornerRadius(dp(8));
        toolbar.setBackground(frame);

        toolbarRows = new LinearLayout(this);
        toolbarRows.setOrientation(LinearLayout.VERTICAL);
        toolbarRows.setGravity(Gravity.CENTER_HORIZONTAL);
        toolbar.addView(toolbarRows);
        penSettings = new PenSettingsView(this, ink, localized);
        penSettings.setVisibility(View.GONE);
        toolbar.addView(penSettings, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        eraserSettings = new EraserSettingsView(this, ink, localized);
        eraserSettings.setVisibility(View.GONE);
        toolbar.addView(eraserSettings, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        int wrap = WindowManager.LayoutParams.WRAP_CONTENT;
        WindowManager.LayoutParams barParams = overlayParams(wrap, wrap);
        barParams.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        barParams.y = dp(4);
        ImageButton handle = addButton(R.drawable.ic_move,
                R.string.collapse_toolbar, null);
        handle.setOnClickListener(view -> toggleToolbar(handle, barParams));
        int touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float startX;
            private float startY;
            private int left;
            private int top;
            private boolean dragging;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = event.getRawX();
                        startY = event.getRawY();
                        left = barParams.x;
                        top = barParams.y;
                        dragging = false;
                        view.setPressed(true);
                        break;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - startX;
                        float dy = event.getRawY() - startY;
                        if (!dragging && Math.hypot(dx, dy) > touchSlop) {
                            dragging = true;
                            view.setPressed(false);
                        }
                        if (dragging) {
                            moveToolbar(barParams, left + Math.round(dx), top + Math.round(dy),
                                    toolbar.getWidth(), toolbar.getHeight());
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                        view.setPressed(false);
                        if (!dragging && Math.hypot(event.getRawX() - startX,
                                event.getRawY() - startY) <= touchSlop) {
                            view.performClick();
                        }
                        break;
                    case MotionEvent.ACTION_CANCEL:
                        view.setPressed(false);
                        break;
                    default:
                        break;
                }
                return true;
            }
        });
        drawButton = addButton(R.drawable.ic_pen, R.string.draw, view -> setMode(Mode.DRAW));
        drawButton.setOnLongClickListener(view -> toggleToolSettings(penSettings));
        eraseButton = addButton(R.drawable.ic_eraser, R.string.erase, view -> setMode(Mode.ERASE));
        eraseButton.setOnLongClickListener(view -> toggleToolSettings(eraserSettings));
        useButton = addButton(R.drawable.ic_touch, R.string.interact, view -> setMode(Mode.USE));
        penOnlyButton = addButton(R.drawable.ic_pen_only, R.string.pen_only, view -> setMode(Mode.PEN_ONLY));
        if (BooxPen.isBoox()) {
            booxPen = new BooxPen(ink, () -> {
                setBooxEnabled(false);
                Toast.makeText(this, localized.getText(R.string.boox_pen_unavailable),
                        Toast.LENGTH_LONG).show();
            });
            booxButton = addButton(R.drawable.ic_boox_pen, R.string.boox_pen,
                    view -> setBooxEnabled(!booxEnabled));
            toolbar.getViewTreeObserver().addOnGlobalLayoutListener(this::updateBooxPen);
            ink.addOnLayoutChangeListener((view, left, top, right, bottom,
                    oldLeft, oldTop, oldRight, oldBottom) -> updateBooxPen());
        }
        visibilityButton = addButton(R.drawable.ic_eye, R.string.hide_ink,
                view -> setInkVisible(!inkVisible));
        paperButton = addButton(R.drawable.ic_paper, R.string.show_paper,
                view -> togglePaper());
        addButton(R.drawable.ic_clear, R.string.clear_canvas, view -> {
            if (booxEnabled) {
                booxPen.stop();
                scheduleBooxPen();
            }
            ink.clear();
        });
        addButton(R.drawable.ic_close, R.string.close_canvas, view -> stopSelf());

        layoutToolbar(getResources().getConfiguration());
        windows.addView(toolbar, barParams);
        toolbarAdded = true;
        if (booxPen != null) {
            screenAwake = getSystemService(PowerManager.class).isInteractive();
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            registerReceiver(screenReceiver, filter);
            screenReceiverRegistered = true;
        }
        setMode(Mode.USE);
    }

    private void toggleToolbar(ImageButton handle, WindowManager.LayoutParams barParams) {
        boolean collapsed = !handle.isSelected();
        int oldWidth = toolbar.getWidth();
        for (ImageButton button : toolbarButtons) {
            if (button != handle) {
                button.setVisibility(collapsed ? View.GONE : View.VISIBLE);
            }
        }
        if (collapsed) {
            hideToolSettings();
        }
        handle.setSelected(collapsed);
        labelButton(handle, collapsed ? R.string.expand_toolbar : R.string.collapse_toolbar);

        int unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        toolbar.measure(unspecified, unspecified);
        int width = toolbar.getMeasuredWidth();
        // Keep the left edge in place as the centered window changes width.
        int x = barParams.x + (width - oldWidth) / 2;
        moveToolbar(barParams, x, barParams.y, width, toolbar.getMeasuredHeight());
    }

    private void moveToolbar(WindowManager.LayoutParams params, int x, int y, int width, int height) {
        WindowMetrics metrics = windows.getCurrentWindowMetrics();
        Rect bounds = metrics.getBounds();
        Insets insets = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        int halfWidth = Math.max(0, (bounds.width() - insets.left - insets.right - width) / 2);
        int maxY = Math.max(0, bounds.height() - insets.top - insets.bottom - height);
        params.x = Math.max(-halfWidth, Math.min(halfWidth, x));
        params.y = Math.max(0, Math.min(maxY, y));
        windows.updateViewLayout(toolbar, params);
        scheduleBooxPen();
    }

    @Override
    public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (toolbarAdded) {
            if (booxEnabled) {
                booxPen.stop();
            }
            layoutToolbar(configuration);
            scheduleBooxPen();
        }
    }

    private void layoutToolbar(Configuration configuration) {
        for (int index = 0; index < toolbarRows.getChildCount(); index++) {
            ((LinearLayout) toolbarRows.getChildAt(index)).removeAllViews();
        }
        toolbarRows.removeAllViews();

        int count = toolbarButtons.size();
        int fit = Math.max(1, (configuration.screenWidthDp - 8) / 48);
        int columns = fit >= count ? count : Math.min(fit, (count + 1) / 2);
        for (int start = 0; start < count; start += columns) {
            LinearLayout row = new LinearLayout(this);
            for (int index = start; index < Math.min(start + columns, count); index++) {
                row.addView(toolbarButtons.get(index), new LinearLayout.LayoutParams(dp(48), dp(48)));
            }
            toolbarRows.addView(row);
        }
    }

    private void setMode(Mode mode) {
        this.mode = mode;
        if (mode != Mode.USE) {
            inkVisible = true;
        }
        hideToolSettings();
        updateCanvas();
        drawButton.setSelected(mode == Mode.DRAW);
        eraseButton.setSelected(mode == Mode.ERASE);
        useButton.setSelected(mode == Mode.USE);
        penOnlyButton.setSelected(mode == Mode.PEN_ONLY);
    }

    private boolean toggleToolSettings(View settings) {
        boolean open = settings.getVisibility() != View.VISIBLE;
        hideToolSettings();
        if (open) {
            settings.setVisibility(View.VISIBLE);
            updateBooxPen();
        } else {
            scheduleBooxPen();
        }
        return true;
    }

    private void hideToolSettings() {
        penSettings.setVisibility(View.GONE);
        eraserSettings.setVisibility(View.GONE);
    }

    private void setInkVisible(boolean visible) {
        if (inkVisible == visible) {
            return;
        }
        inkVisible = visible;
        updateCanvas();
    }

    private void togglePaper() {
        whitePaper = !(inkVisible && whitePaper);
        if (whitePaper && !inkVisible) {
            setInkVisible(true);
        } else {
            updateCanvas();
        }
    }

    private void updateCanvas() {
        boolean paperVisible = inkVisible && whitePaper;
        boolean drawing = mode != Mode.USE;
        boolean touchThrough = !inkVisible || (!paperVisible && !drawing);

        ink.endStroke();
        ink.setEraserSelected(mode == Mode.ERASE);
        ink.setTouchInput(inkVisible && drawing, mode == Mode.PEN_ONLY);
        if (booxPen != null && !canUseBooxPen()) {
            booxPen.stop();
        }
        ink.setBackgroundColor(paperVisible ? Color.WHITE : Color.TRANSPARENT);
        ink.setVisibility(inkVisible ? View.VISIBLE : View.INVISIBLE);
        inkParams.flags = INK_FLAGS;
        inkParams.alpha = 1f;
        if (touchThrough) {
            inkParams.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            inkParams.alpha = passthroughOpacity;
        }
        windows.updateViewLayout(ink, inkParams);
        scheduleBooxPen();

        visibilityButton.setImageResource(inkVisible ? R.drawable.ic_eye : R.drawable.ic_eye_off);
        visibilityButton.setSelected(!inkVisible);
        labelButton(visibilityButton, inkVisible ? R.string.hide_ink : R.string.show_ink);
        paperButton.setSelected(paperVisible);
        labelButton(paperButton, paperVisible ? R.string.hide_paper : R.string.show_paper);
    }

    private void setBooxEnabled(boolean enabled) {
        booxEnabled = enabled;
        booxButton.setSelected(enabled);
        if (enabled) {
            scheduleBooxPen();
        } else {
            ink.removeCallbacks(syncBooxPen);
            booxPen.stop();
        }
    }

    private boolean canUseBooxPen() {
        return booxEnabled && inkVisible && screenAwake
                && (mode == Mode.DRAW || mode == Mode.PEN_ONLY)
                && penSettings.getVisibility() != View.VISIBLE
                && eraserSettings.getVisibility() != View.VISIBLE;
    }

    private void scheduleBooxPen() {
        if (canUseBooxPen()) {
            ink.removeCallbacks(syncBooxPen);
            ink.post(syncBooxPen);
        }
    }

    private void updateBooxPen() {
        if (booxPen == null || !toolbarAdded) {
            return;
        }
        if (canUseBooxPen()) {
            booxPen.updateBounds(toolbar);
        } else {
            booxPen.stop();
        }
    }

    private WindowManager.LayoutParams overlayParams(int width, int height) {
        return new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                DRAWING_FLAGS, PixelFormat.TRANSLUCENT);
    }

    private ImageButton addButton(int icon, int label, View.OnClickListener listener) {
        ImageButton button = new ImageButton(this);
        button.setImageResource(icon);
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setImageTintList(BUTTON_ICON);
        labelButton(button, label);
        GradientDrawable background = new GradientDrawable();
        background.setColor(BUTTON_BACKGROUND);
        background.setCornerRadius(dp(6));
        button.setBackground(background);
        button.setPadding(0, 0, 0, 0);
        if (listener != null) {
            button.setOnClickListener(listener);
        }
        toolbarButtons.add(button);
        return button;
    }

    private void labelButton(ImageButton button, int label) {
        button.setTag(label);
        CharSequence text = localized.getText(label);
        button.setContentDescription(text);
        button.setTooltipText(text);
    }

    private void updateLanguage() {
        localized = AppLanguage.localized(this);
        if (toolbarAdded) {
            for (ImageButton button : toolbarButtons) {
                labelButton(button, (int) button.getTag());
            }
            penSettings.updateLanguage(localized);
            eraserSettings.updateLanguage(localized);
            showNotification();
        }
    }

    private void showNotification() {
        int type = Build.VERSION.SDK_INT >= 34 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE : 0;
        startForeground(1, createNotification(), type);
    }

    private Notification createNotification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(
                CHANNEL, localized.getText(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, OverlayService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(getApplicationInfo().icon)
                .setContentTitle(localized.getText(R.string.notification_title))
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(
                        null, localized.getText(R.string.notification_close), stop).build())
                .build();
    }

    private int dp(int units) {
        return Math.round(units * getResources().getDisplayMetrics().density);
    }
}
